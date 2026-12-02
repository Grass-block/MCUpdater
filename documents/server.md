# Update Server：部署、配置与控制台

Update Server 是更新系统的权威清单端：它扫描一个或多个源目录，计算文件变化，记录版本 JSON 和更新日志，并通过 RTP 提供 CAS 资源。一个服务可以发布多个频道。

## 环境与启动

- Java 21 或更高版本，与客户端和 CDN 使用同一版本构建。
- 工作目录为服务数据目录。`Main.loadConfig("server-config.yml", ...)` 从工作目录加载配置；首次运行会复制默认模板 `server-config.yml` 并提示配置后重启。
- `MCUpdaterServer` 使用配置根节点 `config`，默认网络端口为模板中的 `7891`。网络监听当前绑定通配地址；通过防火墙控制外部可达性。

```sh
mkdir updater-server && cd updater-server
java -jar /path/to/mc-updater-server.jar --server
```

无参数时当前入口默认进入 server 模式。启动前检查工作目录中的 `server-config.yml`，避免意外使用另一份配置。

## 最小配置

```yaml
config:
  server-port: 7891

  resource-server:
    http-enable: false
    http-port: 9178
    http-endpoint: "resources.example.net"
    bftp-max-worker: 4

  resource-analyzer:
    order: [ "modrinth", "fallback" ]
    modrinth:
      base-url: "api.modrinth.com/v2"
      detect-ext-name: [ "jar", "zip" ]
    fallback: {}

  storage-appender:
    order: []

  source:
    client:
      path: "./instance"
      required: true
      name: { zh_cn: "客户端资源", en_us: "Client resources" }
      desc: { zh_cn: "需要同步到客户端的文件" }
      filters: []
```

字段说明：

| 字段 | 说明 |
|---|---|
| `config.server-port` | 主服务的 RTP/更新 TCP 监听端口。 |
| `resource-server.http-enable` | 是否启动同一 CAS 上的 HTTP 资源服务。**读取代码当前使用单数 `http-enable`**；资源模板中的 `http-enabled` 不生效。 |
| `resource-server.http-port` | HTTP 监听端口。 |
| `resource-server.http-endpoint` | 当前 `ResourceServer` 将此值直接作为 host 传给 URI 构造器，必须填纯主机名/IP（例如 `resources.example.net`），不要填 `http://...` URL。客户端收到的通告地址由此 host 与 `http-port` 组装成 `http://<host>:<port>/`。模板中的 URL 写法与读取代码不兼容。 |
| `resource-server.bftp-max-worker` | 通告给客户端的最大 Worker 能力值；客户端当前复用 Master TCP 连接传输。 |
| `resource-analyzer.order` | 对新增/变更文件依次应用的分析器；`fallback` 将文件登记到本机 CAS。 |
| `storage-appender.order` | 下载头资源重写/存储同步处理器顺序。空列表关闭可选 CDN/S3。 |
| `source.<id>.path` | 被扫描的资源目录。相对路径以进程工作目录为基准。 |
| `source.<id>.required` | 是否将该频道标为必需。 |
| `source.<id>.name`, `desc` | 至少包含一个语言条目的翻译映射；例如 `zh_cn`、`en_us`。 |
| `source.<id>.filters` | 有序文件过滤器列表；匹配语义详见[文件源说明](../document/file-source.md)。 |

## 建立与发布版本

服务启动时，首次扫描源会建立 `[initial]` 基线版本；版本记录和差异快照保存在工作目录。之后将源目录更新到希望发布的状态，在控制台创建唯一版本 ID：

```text
>> sources
>> build client v1.2.0
>> versions client
>> version client v1.2.0
>> changelog client v1.2.0
```

`build` 会扫描源目录、计算新增/修改/删除、分析资源并写出版本记录。版本 ID 会作为文件名的一部分，避免路径分隔符、Windows 保留名、内部保留的 `__*` 和 `[initial]`；同频道版本 ID 不可重复。之后可在 `version-log/` 对应文本文件中填写更新日志。

当前控制台命令：

| 命令 | 用途 |
|---|---|
| `help [command]` | 列出命令或查询用法 |
| `credits` | 显示鸣谢 |
| `sources` | 显示频道 ID、源目录和 required 状态 |
| `versions <source>` | 按时间列出版本 |
| `version <source> <version>` | 显示变更统计 |
| `changelog <source> <version>` | 查看版本日志 |
| `build <source> <version>` | 生成新版本 |
| `cdn-upload` | 请求所有已配置 storage appender 同步资源 |

版本目录在代码中名为 `version/<channel>/<id>.json`（单数）；日志为 `version-log/<channel>_<id>.txt`；扫描差异基线为 `diff/<channel>.snapshot`；本机 CAS 根目录为 `resource/`。这些均相对于工作目录。

## CDN 与 HTTP 分发

- 使用 MCU CDN 时，`storage-appender.order` 必须包含 `mcu-cdn`。当前 `MCU_CDNAppender` 读取 `address`、`port`、`account`、`token`。资源模板中的 `cdn-account`/`cdn-access-token` 与代码键名不符，需要使用 `account`/`token`。
- 当前 `mcu-cdn` appender 的 `handle()` 不会把下载清单改成 CDN URL；客户端优先访问 CDN 会依赖握手通告和其 CAS 内容，缺失内容仍从主服务端取回。
- S3 appender 会检查远端对象与元数据，匹配时可在更新头中替换资源 URL；实际对象访问策略需由对象存储/CDN 配置保证。
- 启用内置 HTTP 时，修正模板开关为 `http-enable: true`，并将 `http-endpoint` 设置成纯 host（不要 scheme 或路径）；确保此主机名从客户端可达且代理能正确提供 Range。主 RTP 协议端口和 HTTP 端口应分别开放。

## 安全与运维

- 当前主服务器协议本身未定义用户认证。不要将管理/资源端口暴露给不可信网络，除非外层网络已隔离或配置访问控制。
- CDN 上传 token 目前通过共享 MCU 协议凭据验证；使用高熵随机值，通过受控通道传递，并限制配置文件读取权限。
- 备份配置、版本 JSON、版本日志、快照和 CAS 数据。恢复时保留它们之间的一致性。
- 文件源路径中的过滤器是字面前缀规则，不是 glob/正则；顺序会改变匹配结果。
