package me.gb2022.mcupdater.server.version;

import me.gb2022.mcupdater.UpdateHeader;
import me.gb2022.mcupdater.data.VersionAsset;
import me.gb2022.mcupdater.server.CDNClient;
import me.gb2022.mcupdater.server.MCUpdaterServer;
import me.gb2022.mcupdater.server.ServerRegistry;
import me.gb2022.mcupdater.storage.CASObjectMeta;
import me.gb2022.mcupdater.storage.CASResourceStorage;
import me.gb2022.simpnet.packet.DeserializedConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.atcgroup.mcupdater.util.Pipeline;
import org.bukkit.configuration.ConfigurationSection;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.multipart.ParallelConfiguration;
import software.amazon.awssdk.transfer.s3.S3TransferManager;
import software.amazon.awssdk.transfer.s3.model.FileUpload;
import software.amazon.awssdk.transfer.s3.model.UploadFileRequest;
import software.amazon.awssdk.transfer.s3.progress.TransferListener;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public interface StorageAppender {
    void handle(MCUpdaterServer server, UpdateHeader data);

    default void sync(CASResourceStorage storage) {
    }

    static void create(Pipeline<StorageAppender> pipeline, ConfigurationSection config) {
        var ids = config.getStringList("order");

        for (var id : ids) {
            var dom = config.getConfigurationSection(id);
            pipeline.addLast(id, ServerRegistry.STORAGE_APPENDER.create(id, dom));
        }
    }

    final class S3_CDNAppender implements StorageAppender {
        public static final Logger LOGGER = LogManager.getLogger("S3-StorageHandler");

        public static final AtomicBoolean WORKING = new AtomicBoolean(false);
        private final S3Client client;
        private final AwsCredentialsProvider credentialsProvider;
        private final String endpoint;
        private final String bucket;
        private final String downloadEndpoint;
        private final String resourcePrefix;
        private final Region region;

        @DeserializedConstructor
        public S3_CDNAppender(ConfigurationSection config) {
            this.endpoint = config.getString("endpoint");
            this.bucket = config.getString("bucket");
            this.downloadEndpoint = config.getString("download-endpoint");
            this.resourcePrefix = config.getString("resource-prefix");
            this.region = Region.of(config.getString("region"));

            this.credentialsProvider = () -> new AwsCredentials() {
                @Override
                public String accessKeyId() {
                    return config.getString("access-key-id");
                }

                @Override
                public String secretAccessKey() {
                    return config.getString("access-key-secret");
                }
            };

            var b = S3Client.builder();

            b.endpointOverride(URI.create(this.endpoint));
            b.credentialsProvider(this.credentialsProvider);
            b.region(this.region);
            b.requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED);

            this.client = b.build();
        }

        @Override
        public void handle(MCUpdaterServer server, UpdateHeader data) {
            var executor = Executors.newFixedThreadPool(6);
            var results = new HashSet<Future<?>>();

            for (var resId : new HashSet<>(data.getAssets().keySet())) {
                results.add(executor.submit(() -> {
                    var remote = checkRemote(resId);
                    var local = server.storage().getResourceInfo(resId).orElseThrow();

                    if (remote.isEmpty()) {
                        return;
                    }

                    var d = remote.get();

                    if (d.getLength() != local.getLength() || !Objects.equals(d.getSha1(), local.getSha1())) {
                        return;
                    }

                    var url = this.downloadEndpoint + this.resourcePrefix + "/" + resId;
                    var size = server.storage().getResource(resId).orElseThrow().length();
                    data.getAssets().put(resId, new VersionAsset.HttpAsset(resId, url, size));
                }));
            }

            for (var future : results) {
                try {
                    future.get();
                } catch (InterruptedException | ExecutionException e) {
                    throw new RuntimeException(e);
                }
            }

            executor.shutdown();
            executor.close();
        }

        //todo
        @Override
        public void sync(CASResourceStorage storage) {
            if (WORKING.get()) {
                return;
            }

            new Thread(() -> {
                WORKING.set(true);

                try (var asyncClient = S3AsyncClient.builder()
                                                    .overrideConfiguration(c -> c.retryStrategy(b -> b.maxAttempts(6))
                                                                                 .apiCallAttemptTimeout(Duration.ofSeconds(15))
                                                                                 .apiCallTimeout(Duration.ofSeconds(100)))
                                                    .multipartConfiguration(b -> b.parallelConfiguration(ParallelConfiguration.builder()
                                                                                                                              .maxInFlightParts(1)
                                                                                                                              .build()))
                                                    .endpointOverride(URI.create(this.endpoint))
                                                    .credentialsProvider(this.credentialsProvider)
                                                    .region(this.region)
                                                    .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                                                    .multipartEnabled(true)
                                                    .build();

                     var transferManager = S3TransferManager.builder().s3Client(asyncClient).build()) {
                    var files = storage.listResources();
                    var pending = new ArrayList<Map.Entry<FileUpload, CASObjectMeta>>();

                    for (var fi : files) {
                        if (fi == null) {
                            return;
                        }

                        var remote = checkRemote(fi.getSha1());
                        if (remote.isPresent() && fi.equals(remote.get())) {
                            continue;
                        }

                        pending.add(new AbstractMap.SimpleEntry<>(upload(transferManager, storage.getResource(fi.getSha1())
                                                                                                 .orElseThrow()), fi));
                    }

                    for (var entry : pending) {
                        try {
                            entry.getKey().completionFuture().join();
                            uploadMeta(entry.getValue());
                        } catch (Exception e) {
                            LOGGER.warn("Failed to upload {}, meta skipped.", entry.getValue().getSha1(), e);
                        }
                    }
                } finally {
                    WORKING.set(false);
                }
            }).start();
        }

        private FileUpload upload(S3TransferManager transferManager, File file) {
            var listener = new TransferListener() {
                @Override
                public void transferInitiated(Context.TransferInitiated context) {
                    LOGGER.info("TransferInitiated: {}", file.getName());
                }

                @Override
                public void bytesTransferred(Context.BytesTransferred context) {
                    var p = context.progressSnapshot().transferredBytes() / 1024;
                    var a = context.progressSnapshot().totalBytes().orElse(1) / 1024;
                    LOGGER.info("TransferProgress: {} {}/{}KiB", file.getName(), p, a);
                }

                @Override
                public void transferComplete(Context.TransferComplete context) {
                    LOGGER.info("TransferComplete: {}", file.getName());
                }
            };

            var b = UploadFileRequest.builder();

            b.putObjectRequest(bb -> bb.bucket(this.bucket).key(this.resourcePrefix + "/" + file.getName()));
            b.addTransferListener(listener);
            b.source(file.toPath());

            return transferManager.uploadFile(b.build());
        }

        private void uploadMeta(CASObjectMeta info) {
            var content = info.getLength() + "/" + info.getSha1() + "/" + info.getSha512();
            var req = PutObjectRequest.builder()
                                      .bucket(this.bucket)
                                      .key(this.resourcePrefix + "/" + info.getSha1() + ".meta")
                                      .build();

            this.client.putObject(req, RequestBody.fromString((content)));
        }

        private Optional<CASObjectMeta> checkRemote(String name) {
            try {
                var meta = this.client.getObjectAsBytes(GetObjectRequest.builder()
                                                                        .bucket(this.bucket)
                                                                        .key(this.resourcePrefix + "/" + name + ".meta")
                                                                        .build()).asUtf8String();

                var dom = meta.split("/");
                var len = Long.parseLong(dom[0]);
                var sha1 = dom[1];
                var sha256 = dom[2];

                return Optional.of(new CASObjectMeta(len, sha1, sha256));
            } catch (S3Exception e) {
                if (e.statusCode() != 404) {
                    System.out.println("status = " + e.statusCode());
                    System.out.println("code   = " + e.awsErrorDetails().errorCode());
                    System.out.println("msg    = " + e.awsErrorDetails().errorMessage());
                    System.out.println("reqId  = " + e.requestId());
                    throw e;
                }
                return Optional.empty();
            }
        }
    }

    final class MCU_CDNAppender implements StorageAppender {
        private final InetSocketAddress address;
        private final String account;
        private final String token;

        @DeserializedConstructor
        public MCU_CDNAppender(ConfigurationSection config) {
            var ip = config.getString("address");
            var port = config.getInt("port");
            this.address = new InetSocketAddress(ip, port);
            this.account = config.getString("account");
            this.token = config.getString("token");
        }


        @Override
        public void handle(MCUpdaterServer server, UpdateHeader data) {
        }

        @Override
        public void sync(CASResourceStorage storage) {
            CDNClient.start(storage, this.address, this.account, this.token);
        }
    }
}
