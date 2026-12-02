# 数据存储与 CAS 规范

本文定义当前实现使用的磁盘布局、版本记录、内容寻址存储（CAS）、客户端缓存及 CDN 对象格式。它是当前代码行为的文档，不代表旧 `org.atcgroup` 数据目录能直接用于新实现。

## 1. 术语和标识

- **Source / Channel**：服务端配置中的 `source.<id>`。源目录扫描后成为客户端可选/必选更新频道。
- **Version**：频道在某个毫秒时间戳上的差异记录；不是完整文件副本。
- **Resource**：被哈希的字节内容。资源标识为 SHA-1，小写 40 位十六进制字符串。
- **CAS**：按内容摘要寻址并去重的对象存储。相同字节只保存一个对象，可被多个版本路径引用。
- **Asset**：清单中描述资源如何下载的记录；可通过 RTP/CAS 获取，或由外部 HTTP URL 获取。

SHA-1 是当前线上/路径兼容标识。CAS 同时计算 SHA-512 元数据摘要，但它不替换线上 SHA-1 key。不可把“摘要相同”当作授权或来源认证；对象内容的信任需通过清单来源和传输安全保证。

## 2. 工作目录与磁盘布局

所有路径相对于对应 Java 进程的 `user.dir`。推荐客户端、Update Server、CDN 使用独立工作目录。

### Update Server

| 路径 | 内容 | 权威性/恢复说明 |
|---|---|---|
| `server-config.yml` | 服务端 YAML 配置，根节点为 `config` | 必须与部署配置备份。 |
| `version/<channel>/<version>.json` | 频道版本的 JSON 差异记录 | 客户端更新的版本元数据。 |
| `version-log/<channel>_<version>.txt` | 该版本展示给玩家的更新日志 | 可在构建后编辑；缺失/空日志显示默认文本。 |
| `diff/<channel>.snapshot` | 源扫描快照，用于识别后续增删改 | 必须和已发布版本历史一起备份；丢失会重新建立基线。 |
| `resource/<prefix>/<sha1>` | 本机 CAS 字节对象，`prefix` 为 SHA-1 前两位 | fallback analyzer 登记；RTP 按清单 key 读取。 |
| `resource/_metadata/` | LevelDB CAS 元数据 | 数据库目录，不可在运行时手工改写。 |
| `resource/_index.json` | 旧实现的 JSON 索引（迁移输入） | 若存在，在 LevelDB 首次打开时迁移；迁移完成后不再作为当前索引。 |

版本 JSON 的文件夹当前为单数 `version/`，不要依照旧 README 的 `versions/` 布局操作。

### Client

| 路径 | 内容 |
|---|---|
| `.updater/mcu-client.properties` | Java Properties 配置。 |
| `.updater/versions.dat` | Properties：频道 ID → 最近应用时间戳；负数表示停用。 |
| `.updater/cache/<sha1>` | 已验证的资源缓存，update/extract 从这里取字节。 |
| `.updater/cache/.http-*` | HTTP 传输中的 staging 临时文件，失败后清理。 |
| `<instance>/<target>` | 根据版本清单提交的文件。 |

Client 首先下载/接收资源到 `.updater/cache`。RTP file receiver 在完成内容哈希验证前不将临时文件视为最终资源；提交使用同目录 staging/原子替换语义。

### CDN

| 路径 | 内容 |
|---|---|
| `cdn-config.yml` | CDN 配置，根节点 `config`。 |
| `storage/<prefix>/<sha1>` | CDN CAS 对象。 |
| `storage/_metadata/` | LevelDB 元数据索引。 |
| `.cdn-transfer/<uuid>/` | 主服务对 CDN 同步期间，CDN 接收 RTP 资源的临时目录。 |

同步完成后，CDN 会把接收的临时对象注册到自己的 CAS，再移除临时副本。

## 3. CAS 对象规范

### 3.1 Key 与对象路径

SHA-1 以 UTF-8 文件字节计算，使用小写 hex：

```text
sha1 = lowercase_hex(SHA1(content))
object_path = <root>/<sha1[0:2]>/<sha1>
```

空文件也是对象，SHA-1 为标准 SHA-1 空输入摘要。不得仅依赖路径前缀判断对象有效；读取索引和文件后应检查文件可读、长度正确，以及下载完成后的 SHA-1。

### 3.2 元数据模型

CAS 元数据字段：

| 字段 | 类型 | 规则 |
|---|---|---|
| `length` | int64 | 字节数，不可为负。 |
| `sha1` | string | 当前 key 的小写 40 位 SHA-1。 |
| `sha512` | string | 对象字节的 SHA-512 小写 hex（128 字符）。 |

`CASMetadataStorage` 使用 LevelDB；逻辑 key 为 UTF-8 `resource:<sha1>`，value 为 UTF-8 JSON，例如：

```json
{"length":12345,"sha1":"0123456789abcdef0123456789abcdef01234567","sha512":"...128 lowercase hex characters..."}
```

写入采用同步 LevelDB write。`getResourceInfo` 查元数据；`getResource` 还要求对应对象文件存在。`listResources` 遍历对象文件，再以元数据存在的项目组成清单。孤儿文件或缺失元数据不会作为可用对象返回。

### 3.3 导入流程和一致性

1. 对输入文件计算 SHA-1，派生对象路径。
2. 若索引已有该 SHA-1 且对象文件存在，当前实现将其视为已导入并跳过复制。
3. 否则复制文件到对象路径，再重新计算对象 SHA-1，拒绝导入期间源文件发生变化的情况。
4. 计算 SHA-512，刷新对象文件，再同步写入 LevelDB 元数据。

`CASResourceStorage.close()` 关闭 LevelDB。必须先停止资源服务器和正在进行的 CDN 同步，再关闭共享 storage；不要让并发读写跨越关闭过程。

### 3.4 旧索引迁移

如果 LevelDB 中不存在迁移标记 `migration:json-v1`，打开存储时检查 `<root>/_index.json`。JSON 对象 key 为 SHA-1，值包含 `length`、`sha1`、`sha512`；通过校验的记录以单个 LevelDB batch 写入，并在同一事务写迁移标记。已存在的 LevelDB resource key 优先保留。旧 JSON 文件不自动删除。

迁移成功后不要再把 `_index.json` 当作活跃索引。升级前备份整个 CAS 根目录并停掉写入方。

## 4. 版本记录与清单模型

版本文件 JSON 的字段：

```json
{
  "channel": "client",
  "version": "1.2.0",
  "timestamp": 1790000000000,
  "assets": {
    "<resource-sha1>": { "provider": "rtp" },
    "<http-resource-sha1>": { "provider": "http", "url": "https://cdn.example/file", "length": 12345 }
  },
  "extract": [],
  "update": { "/mods/example.jar": "<resource-sha1>" },
  "delete": [ "/mods/old.jar" ]
}
```

- `channel`、`version`、`timestamp` 标识差异记录；时间戳是 epoch 毫秒。
- `assets` key 是资源 SHA-1；provider 当前支持 `rtp` 和 `http`。HTTP 资产另带 URL 和长度。
- `update` 是实例相对路径到资源 SHA-1 的映射。
- `delete` 是应移除的实例相对路径列表。
- `extract` 是缓存资源 SHA-1 列表，按归档展开。
- 空集合仍会写入 JSON；旧记录缺少 `update`、`extract` 或 `delete` 时读取逻辑将其当为空集合。`assets` 在当前读取器中是必需字段。

`[initial]` 是首次扫描的基线版本 ID；`__install` 是安装快照内部记录。控制台构建时应避免这些 ID。新版本 JSON 只记录相对前一源快照的差异；创建版本后应保留对应 CAS 对象和日志。版本快照不会自动复制源目录的完整内容。

## 5. 资源分析器与 provider

分析器按 `resource-analyzer.order` 顺序消费变更文件：

- `modrinth`：对配置扩展名的文件按 SHA-1 查询 Modrinth；命中时生成 HTTP 资产。
- `fallback`：把剩余资源写入本地 CAS，并生成 RTP 资产。

HTTP 资源必须在其外部 URL 保持可用且字节长度/SHA-1 与版本引用相符。当前 Client 下载 HTTP 资产后验证长度和 key；下载失败不会自动转成 RTP。RTP 资产必须存在于所连接的主服务或 CDN CAS。

S3 appender 当前会校验对象的元数据；匹配时可在响应更新头中把 RTP 资产替换为 HTTP URL。MCU CDN appender 当前提供反向同步入口，但 `handle()` 不重写资产类型。

## 6. S3 CDN 对象/元数据布局

当前 S3 appender 使用配置的 `bucket`、`resource-prefix` 存储对象：

```text
<resource-prefix>/<sha1>       原始 CAS 对象字节
<resource-prefix>/<sha1>.meta  UTF-8 文本：<length>/<sha1>/<sha512>
```

客户端下载 URL 为 `<download-endpoint><resource-prefix>/<sha1>`。端点拼接由配置/实现负责，部署时需检查斜线和对象存储的公开读取规则。远端元数据存在、长度相等且 SHA-1 相等时才把相应资产变为 HTTP。远端缺失时回退为原始 RTP 资产。

注意：实现变量名中历史上把 metadata 第三段称为 `sha256`，但对象写入的是 `CASObjectMeta.sha512`；实际格式第三段为 SHA-512。部署自建兼容器时应按 SHA-512 解析，不要按变量名误判。

## 7. MCU CDN 对账清单语义

主服务先通过 P30/P3A/P3B/P31 完成基于 nonce 的共享 token 认证，然后发送 `sha1 + size` 的对象清单。CDN 对每项检查本地索引长度及对象文件；本地缺失或长度不符时，由 CDN 在反向 TCP Master RTP 会话中向主服务请求该 SHA-1。接收文件经 SHA-1 验证后重新注册本地 CAS。

inventory 没有携带 SHA-512；主服务和 CDN 通过 SHA-1 key 及 RTP 接收时的 SHA-1 检查数据一致性。同步完成报告代表这轮缺失对象已全部导入，不表示后续主服务新写入的对象会自动推送；新增资源需再次执行同步。

## 8. 备份、恢复与垃圾回收

- 备份时停止构建版本、上传、HTTP/RTP 资源读取和 CAS 写入；至少一致地备份 `version/`、`version-log/`、`diff/`、`resource/` 与配置。
- Client 缓存可重建；`versions.dat` 决定客户端从哪个时间戳增量更新。删除它会进入首次安装/频道选择流程。
- CDN `storage/` 可由主服务清单重新对账，但前提是主服务的全部引用对象仍存在。
- 当前实现没有可安全删除“未被版本引用对象”的通用 GC。手工清理 CAS 文件可能使历史客户端无法安装或回滚。需要 GC 时应先枚举所有保留版本的资产引用，留出运行/备份窗口，并在离线快照上验证。
- 恢复 LevelDB 请整体恢复 `_metadata`，不要单独把 JSON 元数据文件写入 LevelDB 目录；若使用旧 `_index.json` 迁移，先在副本上验证迁移结果。
