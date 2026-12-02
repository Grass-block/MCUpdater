package me.gb2022.mcupdater.client.network;

import me.gb2022.commons.math.SHA;
import me.gb2022.mcupdater.client.MCUpdaterClient;
import me.gb2022.mcupdater.client.util.ClientFilePath;
import me.gb2022.mcupdater.client.util.TaskBatch;
import me.gb2022.mcupdater.data.VersionAsset;
import me.gb2022.mcupdater.rtp.RTPClient;
import me.gb2022.mcupdater.rtp.protocol.P62_RTPBatchRequest;
import me.gb2022.mcupdater.rtp.protocol.P65_ResourceSizeRequest;
import org.atcgroup.mcupdater.network.RangeDownloader;
import org.atcgroup.mcupdater.util.FileDigest;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Resolves remote assets into verified local resources before applying an update.
 */
public interface AssetDownloadResolver {
    AssetDownloadResolver[] ITEMS = {new HttpDownloadResolver(), new RTPDownloadResolver()};

    static void resolveAsset(MCUpdaterClient client, Collection<VersionAsset> assets, TaskBatch batch) {
        var unresolved = new ArrayList<>(assets);
        for (var asset : unresolved) {
            if (asset.getResourceKey() == null || !asset.getResourceKey().matches("[0-9a-f]{40}")) {
                throw new IllegalArgumentException("Invalid resource SHA-1: " + asset.getResourceKey());
            }
        }
        for (var resolver : AssetDownloadResolver.ITEMS) {
            resolver.resolve(client, unresolved.iterator(), batch);
        }

        if (!unresolved.isEmpty()) {
            throw new IllegalArgumentException("Not resolved assets: " + unresolved);
        }
    }

    void resolve(MCUpdaterClient client, Iterator<VersionAsset> assets, TaskBatch processor);

    final class HttpDownloadResolver implements AssetDownloadResolver {
        public static final RangeDownloader DOWNLOADER = new RangeDownloader(12, 96, 8L * 1024 * 1024);

        @Override
        public void resolve(MCUpdaterClient client, Iterator<VersionAsset> assets, TaskBatch processor) {
            while (assets.hasNext()) {
                var asset = assets.next();

                if (!(asset instanceof VersionAsset.HttpAsset h)) {
                    continue;
                }

                processor.submitAsyncTask((t) -> {
                    try {
                        download(h, t);
                    } catch (Exception e) {
                        if (e instanceof InterruptedException) {
                            Thread.currentThread().interrupt();
                        }
                        throw new RuntimeException("Failed to download file: " + h.getUrl(), e);
                    }
                });

                assets.remove();
            }
        }

        public void download(VersionAsset.HttpAsset info, TaskBatch.Task context) throws Exception {
            var file = ClientFilePath.CACHE.append(info.getResourceKey()).file();

            if (file.exists()) {
                var sha1 = SHA.byteArrayToHexString(FileDigest.calculateSHA1(file));

                if (file.length() == info.getLength() && sha1.equals(info.getResourceKey())) {
                    return;
                }
            }

            for (int attempt = 0; attempt < 3; attempt++) {
                DOWNLOADER.download(info.getUrl(), file.toPath(), (downloaded, total) -> {
                    var title = "正在下载文件: %s (%s/%sKiB)".formatted(info.getResourceKey(), downloaded / 1024, total / 1024);
                    context.reportProgress(title, downloaded / 1024, total / 1024);
                });
                if (file.length() == info.getLength()
                        && SHA.byteArrayToHexString(FileDigest.calculateSHA1(file)).equals(info.getResourceKey())) {
                    return;
                }
                Files.deleteIfExists(file.toPath());
            }
            throw new IOException("Resource length or SHA-1 mismatch after 3 attempts: " + info.getResourceKey());
        }
    }

    final class RTPDownloadResolver implements AssetDownloadResolver {

        @Override
        public void resolve(MCUpdaterClient client, Iterator<VersionAsset> assets, TaskBatch processor) {
            var generated = new HashSet<String>();
            var missing = new HashSet<String>();

            while (assets.hasNext()) {
                var asset = assets.next();
                if (!(asset instanceof VersionAsset.RTPAsset rtp)) {
                    continue;
                }
                generated.add(rtp.getResourceKey());
                assets.remove();
            }

            if (generated.isEmpty()) {
                return;
            }
            var cdn = client.getServerInfo().hasCDNServer();

            if (cdn) {
                processor.createMainTask((callback) -> {
                    var meta = client.getServerInfo();
                    var address = new InetSocketAddress(meta.getCdnHost(), meta.getCdnPort());
                    try (var c = new RTPClient(ClientFilePath.CACHE, true);
                         var ignored = RTPClient.runStandalone(c, address)) {
                        c.runInit().toCompletableFuture().get();

                        missing.addAll(downloadBatches(c, generated, callback, "正在下载文件(1/2)"));

                    } catch (Exception e) {
                        if (e instanceof InterruptedException) {
                            Thread.currentThread().interrupt();
                        }
                        throw new RuntimeException("CDN resource download failed", e);
                    }
                });
            } else {
                missing.addAll(generated);
            }

            processor.createMainTask((callback) -> {
                if (missing.isEmpty()) {
                    return;
                }
                var channel = client.getConnector().channel();
                var pipe = channel.pipeline();
                // Production listeners have no separate Worker-to-Master association protocol.
                // Reuse the established Master for both RTP control and B-FTP payloads.
                try (var c = new RTPClient(ClientFilePath.CACHE, true)) {
                    var handler = c.masterHandler();
                    try {
                        // handlerAdded must run on the EventLoop before runInit reads its Channel.
                        channel.eventLoop().submit(() -> pipe.addLast(handler)).sync();
                        c.runInit().toCompletableFuture().get();
                        var unavailable = downloadBatches(c, missing, callback,
                                cdn ? "正在下载文件(2/2)" : "正在下载文件");
                        if (!unavailable.isEmpty()) {
                            throw new IOException("Resources missing from origin: " + unavailable);
                        }
                    } finally {
                        // Remove on the EventLoop even if this waiting thread was interrupted.
                        channel.eventLoop().submit(() -> {
                            if (pipe.context(handler) != null) {
                                pipe.remove(handler);
                            }
                        }).syncUninterruptibly();
                    }
                } catch (Exception e) {
                    if (e instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    throw new RuntimeException("Origin resource download failed", e);
                }
            });
        }

        private static Set<String> downloadBatches(RTPClient client, Collection<String> resourceIds,
                                                   TaskBatch.Task callback, String title) throws Exception {
            var ids = List.copyOf(resourceIds);
            var missing = new HashSet<String>();
            long totalBytes = 0;
            for (int offset = 0; offset < ids.size(); ) {
                int end = offset + Math.min(P65_ResourceSizeRequest.MAX_FILES, ids.size() - offset);
                totalBytes = Math.addExact(totalBytes, client.requestResourceSize(ids.subList(offset, end)
                                                                                     .toArray(String[]::new)).get());
                offset = end;
            }
            long receivedBytes = 0;
            for (int offset = 0; offset < ids.size(); ) {
                int end = offset + Math.min(P62_RTPBatchRequest.MAX_FILES, ids.size() - offset);
                long previousBytes = receivedBytes;
                var batchReceived = new AtomicLong();
                long finalTotalBytes = totalBytes;
                var result = client.requestFiles(ids.subList(offset, end).toArray(String[]::new), progress -> {
                    batchReceived.set(progress.receivedBytes());
                    long received = Math.addExact(previousBytes, progress.receivedBytes());
                    var message = "%s [%.2f/%.2f MiB]".formatted(title, received / 1048576F, finalTotalBytes / 1048576F);
                    callback.reportProgress(message, received, finalTotalBytes);
                }).get();
                missing.addAll(result.missingIds());
                receivedBytes = Math.addExact(receivedBytes, batchReceived.get());
                offset = end;
            }
            return missing;
        }
    }
}
