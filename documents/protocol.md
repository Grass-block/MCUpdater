# MCUpdater 网络协议定义

本文描述当前 `me.gb2022.mcupdater` 协议实现。它是面向实现者的当前协议参考；仓库中的 `org.atcgroup.mcupdater.network.MCUProtocolV2` 属于旧协议，包 ID 相同处也不代表兼容。更改线上字段顺序、ID、编码或语义时，必须同步升级所有互通端并更新兼容测试。

## 1. 传输和编码约定

### 1.1 TCP 与包帧

Client、Update Server、CDN 之间使用 TCP。公共连接通过 SimpNet `NettyChannelInitializer` 安装 length frame 和 packet registry；RTP/B-FTP 传输连接使用 `RTPProtocol` 的 packet registry。线上帧由 SimpNet length-frame 层界定，packet registry 用一个字节的 packet ID 分派，包类只编码 ID 后的 payload。本文的字段布局从 payload 第一个字节开始，不重复外层帧/ID。

主协议帧大小上限为 16 MiB；RTP 帧上限为 `65536 + 1024` 字节。发送端和接收端都必须使用相同 framing、packet registry 与协议版本。实现应拒绝不完整帧、非法长度、集合长度超出 payload，以及定义要求完整消费却残留的尾部字节。

### 1.2 基础类型

除特别注明，整数为 Netty `ByteBuf` 默认的**大端序**。`String` 使用 `BufferUtil` 格式：`int32 byteLength` + UTF-8 字节，不是字符数，也不带 NUL 结尾。`byte[]` 使用相同的 int32 长度前缀。集合通常是 `int32 count` 后逐项编码；具体包中可能使用 `int8 count`，以字段说明为准。`boolean` 为 1 字节。协议中的 SHA-1 为 40 个小写十六进制字符。

集合顺序只有在明确描述为 list 时才有意义。Java `Map`、`Set` 通过迭代编码，不承诺稳定顺序。解析端不可依赖字段顺序以外的集合顺序。

### 1.3 包目录

| ID | 包名 | 方向 | 用途 |
|---:|---|---|---|
| `0x00` | `P00_KeepAlive` | 双向/基础设施 | 旧有保活包，payload 无字段。 |
| `0x01` | `P01_ClientHandshake` | Client → Update Server | 客户端连接问候，携带 client ID。 |
| `0x02` | `P02_ServerHandshake` | Update Server → Client | 通告 CDN 可用性与地址。 |
| `0x10` | `P10_ChannelHeaderRequest` | Client → Update Server | 请求频道元数据；空 payload。 |
| `0x11` | `P11_ChannelHeaders` | Update Server → Client | 频道元数据列表。 |
| `0x12` | `P12_UpdateRequest` | Client → Update Server | 每频道已知时间戳。 |
| `0x13` | `P13_VersionHeaders` | Update Server → Client | 更新清单（`UpdateHeader`）。 |
| `0x30` | `P30_CDNAuthenticate` | 主服务 → CDN | CDN 上传认证。 |
| `0x31` | `P31_CDNAuthenticationResult` | CDN → 主服务 | 认证是否接受及说明。 |
| `0x32` | `P32_CASInventorySync` | 主服务 → CDN | 主服务待对账的 CAS 清单。 |
| `0x33` | `P33_CDNUploadProcessReport` | CDN → 主服务 | CDN 对账/接收进度。 |
| `0x3A` | `P3A_CDNAuthenticationChallenge` | CDN → 主服务 | 32 字节随机 nonce 挑战。 |
| `0x3B` | `P3B_CDNAuthenticationProof` | 主服务 → CDN | 对 nonce 的 HMAC-SHA-512 证明。 |
| `0x60`–`0x64` | RTP 控制包 | Client/CDN ↔ 资源服务器 | 初始化、请求资源批次、返回清单、释放批次。 |
| `0x70`–`0x75` | B-FTP 数据包 | 接收端 ↔ 发送端 | 请求数据块、载荷、取消和状态。 |

### 1.4 主服务握手与更新包

#### `0x01 P01_ClientHandshake`

Payload：`String clientId`。当前 Client 使用随机 UUID 字符串。此 ID 用于日志识别，不是认证凭据。

#### `0x02 P02_ServerHandshake`

Payload：`bool hasCDN`、`String cdnHost`、`int32 cdnPort`。无 CDN 时当前实现发送 `false`、`"_"`、`-1`。有 CDN 时客户端按通告地址连接 CDN。

#### `0x10 P10_ChannelHeaderRequest`

Payload 为空。首次安装需要先查询频道。

#### `0x11 P11_ChannelHeaders`

Payload：`int8 channelCount`，随后重复 `String mapKey` + `ChannelMetadata`。`ChannelMetadata` 依次为 `String channelId`、`bool enforced`、`TranslatableComponent name`、`TranslatableComponent description`。`TranslatableComponent` 为 `int8 translationCount`，随后重复 `String locale` + `String text`。当前实现以默认 locale 字符串查询，找不到时使用首个翻译。

注意：频道数量和翻译数量目前以有符号 `readByte()` 读取且未完整验证；部署配置应限制在 127 以下。更新 `P11` 格式应新增严格长度检查。

#### `0x12 P12_UpdateRequest`

Payload：`int32 count`，随后重复 `String channelId` + `int64 currentTimestampMillis`。值为该频道最后应用时间；Client 也用负数标记频道未启用，服务端编译差异前会按当前实现接收整张映射。空映射不表示“请求全部频道”。

#### `0x13 P13_VersionHeaders`

Payload 直接为 `UpdateHeader`：

1. `int32 versionCount`，重复编码 `CompiledVersionData`。
2. `int32 assetCount`，重复编码 `VersionAsset`。
3. `int32 extractCount`，重复 `String` 路径。
4. `int32 updateCount`，重复 `String targetPath` + `String resourceSha1`。
5. `int32 deleteCount`，重复 `String` 路径。

`CompiledVersionData`：`String channelId`、多语言频道名（同上 `int8 count` + locale/text）、`int64 headTimestampMillis`、`int32 logCount`，随后每条更新日志为 `String versionId` + `String logText`。

`VersionAsset` 的共同字段是 `String resourceKey` + `String provider`。`provider="rtp"` 无额外字段；`provider="http"` 后跟 `String url` + `int64 length`。未知 provider 为协议错误。

清单语义：

- `update` 将缓存中资源 SHA-1 对应的内容复制到实例相对路径。
- `delete` 指定旧实例相对路径。
- `extract` 指定缓存中需要展开的资源。
- 每一个 `update` 中使用的资源键都必须在 `assets` 中出现并成功下载，才可提交更新。
- 服务端合并多版本时后续操作覆盖同一路径的旧操作；更新会取消同路径删除，删除会取消同路径更新。

### 1.5 CDN 对账包

#### `0x30 P30_CDNAuthenticate`

Payload：`String serverId`。server ID 非空且不超过 128 个 Java 字符。token 不再在线传送；该包启动 nonce 挑战认证。

#### `0x3A P3A_CDNAuthenticationChallenge`

CDN → 主服务。Payload 是固定长度的 32 个随机字节，无长度前缀。每次认证由 `SecureRandom` 生成新的 nonce；挑战保存在当前连接状态中，15 秒过期且只接受一次。

#### `0x3B P3B_CDNAuthenticationProof`

主服务 → CDN。Payload 是固定长度的 64 字节 HMAC-SHA-512：

```text
HMAC-SHA-512(
  key = UTF-8(token),
  message = UTF-8("MCUpdater CDN nonce authentication v1\0")
            || UTF-8(serverId)
            || nonce
)
```

CDN 使用配置 token 计算预期值，并通过恒定时间比较验证；错误 serverId/token/proof 都得到拒绝结果。校验后立即消费 nonce。

#### `0x31 P31_CDNAuthenticationResult`

Payload：`bool accepted` + `String message`。message 最长 1024 个 Java 字符。拒绝后 CDN 关闭连接。

#### `0x32 P32_CASInventorySync`

Payload：`int32 objectCount`，随后每对象为 `String sha1` + `int64 size`。最多 200,000 项；SHA-1 必须小写 40 位且无重复，size 不得为负。此包表示主服务本地期望有的对象，不承载对象内容。

#### `0x33 P33_CDNUploadProcessReport`

Payload：`int64 receivedBytes`、`int64 totalBytes`、`int32 completedFiles`、`int32 totalFiles`、`bool completed`。字节/文件计数必须非负且 completed 不大于 total；完成时两组计数必须相等。CDN 每 5 秒发送一次阶段进度，最终报告完成后关闭连接。

### 1.6 RTP 控制协议

Client 当前在同一个 Master TCP 连接上承载 RTP 控制和 B-FTP 内容；CDN 上传反向连接亦复用已认证连接。协议包方向按通信角色描述，不能假定所有场景都单独开 Worker socket。

#### `0x60 P60_RTPProtocolInit`

客户端 → 资源服务器，payload 为空。每条 Master 连接先初始化再发批次请求。连接断开后重新初始化。

#### `0x61 P61_RTPProtocolInfo`

资源服务器 → 客户端，字段依次为 `int32 maxWorker`、`int32 transportMTU`、`bool supportsHTTP`、`String httpEndpoint`。HTTP 能力为真时 endpoint 必须是有 host 的 HTTP(S) URL，不能含 userinfo、query 或 fragment。当前 B-FTP 必须满足 MTU `65536`；支持 HTTP 时客户端走 HTTP，可忽略 B-FTP MTU。

#### `0x62 P62_RTPBatchRequest`

客户端 → 资源服务器：`String batchId` + `int32 resourceCount` + 每个 `String resourceId`。ID 是小写 SHA-1。单批最多 32 个且不允许重复。batch ID 非空，最大 128 个字符。

#### `0x63 P63_RTPBatchResponse`

资源服务器 → 客户端：`String batchId`、`int32 fileCount`、每个可用文件 `String resourceId` + `String taskId` + `int64 size` + `String sha1`、`int32 missingCount` + 每个缺失资源 `String resourceId`、`bool rejected`。

`files` 与 `missingIds` 必须是不相交集合，且完整划分请求的所有资源 ID。`resourceId` 必须等于 `sha1`。拒绝响应必须没有 files/missing 条目。批次清单在任何文件载荷之前发送；未列在 files 中的资源不能传输。

#### `0x64 P64_RTPBatchRelease`

客户端 → 资源服务器：`String batchId`。传输完成或失败时释放该批次文件句柄。服务端还会在连接关闭、空闲两分钟或关闭过程中清理。

#### `0x65 P65_ResourceSizeRequest` / `0x66 P66_ResourceSizeResult`

客户端以 `P65_ResourceSizeRequest` 发送 `int32 resourceCount` 和每个 `String resourceId`；最多 32 个且不允许重复。服务端以 `P66_ResourceSizeResult` 返回 `int64 totalSize`，表示请求中当前可用资源的总字节数，缺失资源不计入。客户端可在下载前按批次查询大小，以稳定总量估算跨批次进度。

### 1.7 B-FTP 资源载荷

常量：固定 MTU 为 65,536 字节；不超过 16 KiB 的内容（含空文件）使用 INLINE；更大的文件使用固定范围分块。最大分块数为 1,048,576。不同传输实现可协商 HTTP，避免 B-FTP。

#### `0x70 P70_FTPRangeRequest`

接收端 → 发送端：`String taskId` + `int32 partId`。仅用于大文件。偏移为 `partId × 65,536`，有效载荷长度为 `min(65,536, size - offset)`。负 partId 非法。

#### `0x71 P71_FTPInlineRequest`

接收端 → 发送端：`String taskId`。表示已登记接收任务并请求整个小文件。空文件仍使用 INLINE，发送 0 字节的 P72。

#### `0x72 P72_FTPPayload`

发送端 → 接收端：`String taskId` + `int32 partId` + `int32 dataLength` + `byte[dataLength] data`。最大数据长度 65,536 字节。INLINE 必须 partId=0 且数据长度与清单 size 一致；RANGED 每块必须与固定范围长度一致，可乱序到达。

#### `0x73 P73_FTPCancel`

接收端 → 发送端：`String taskId`。取消对应传输任务。当前服务端对收到的取消包不发送响应。

#### `0x74 P74_FTPStatusRequest`

请求接收端查询 task 状态：`String taskId`。接收端 FileReceiver 查询本地 TransferManager 并发送 P75；处理中还会订阅最终状态。

#### `0x75 P75_FTPStatusResult`

`String taskId` + `uint8 status`，枚举序号如下：`0 RECEIVING`、`1 VERIFYING`、`2 COMMITTING`、`3 COMPLETED`、`4 CANCELLED`、`5 TIMED_OUT`、`6 FAILED`、`7 UNKNOWN`。仅完成 SHA-1 验证并提交临时文件后才报告 COMPLETED。

### 1.8 操作序列与超时

常规 RTP 下载：

```text
Client -> Server: P60 init
Client <- Server: P61 capabilities
Client -> Server: P62 batch request (<= 32 IDs)
Client <- Server: P63 complete manifest
Client: register destination and expected size/SHA-1 before requesting payload
Client -> Server: P71 inline request OR P70 range requests
Client <- Server: P72 payload(s)
Client -> Server: P64 batch release
```

当前客户端 Master 初始化等待 10 秒；清单等待最多 2 分钟，接收任务也有空闲超时。收到文件后在本地 staging 中写入，验证完整 SHA-1 并原子提交缓存。失配、未知 task、非法 part、长度错误等必须失败而不能把部分文件当作完成。

### 1.9 兼容与扩展规则

1. 不重用已发布的包 ID，不在原包后追加“可选尾字段”而不做版本协商。
2. 新包必须在 `MCUProtocol`/`RTPProtocol` 注册，并加入协议往返、非法输入、边界长度测试。
3. 改动 P63/P72 的长度、任务关联或分片大小时，同时更新服务端、客户端、CDN、代理配置、测试及本文。
4. 当前没有通用协议版本协商字段；不能以“忽略未知尾部”的方式假定旧端安全兼容。
5. CDN nonce 握手只避免 token 直接发送及旧证明重放；它不加密或认证后续 P32、P33、RTP 内容，也不能阻止实时中继型中间人。公网部署仍应使用经证书校验的 TLS 隧道/VPN。
