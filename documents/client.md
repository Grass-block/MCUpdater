# Client：安装、配置与使用

Client 是放在游戏实例内运行的 Swing 更新器，也可以由游戏 JVM 通过 Java Agent 启动。它连接 Update Server 获取频道和更新头，下载缺失内容、校验 SHA-1，再按清单变更实例文件。

## 环境与文件位置

- Java 21 或更高版本。
- 必须能访问配置中的更新服务器地址和端口；启用 CDN 时还需访问 CDN 地址/端口。使用 HTTP 资源服务时，客户端还需能访问服务端通告的 HTTP endpoint。
- 以游戏实例根目录作为进程工作目录。客户端配置文件为 `.updater/mcu-client.properties`，下载缓存位于 `.updater/cache/`，频道状态位于 `.updater/versions.dat`。
- 版本记录文件保存各频道的时间戳；负数值表示该频道未启用。首次运行或状态文件为空时会进入频道选择流程。

## 配置

使用 Java Properties 格式，而不是 YAML：

```properties
# <实例目录>/.updater/mcu-client.properties
brand=Example Server
service=update.example.net:7891
```

| 属性 | 必需 | 说明 |
|---|---|---|
| `service` | 是 | 更新服务端 `host:port`。当前解析器按冒号分隔，不支持用此格式配置 IPv6 字面地址。 |
| `brand` | 否 | 展示用品牌名。 |
| `waiting` | 否 | GUI 等待选项的开关；缺省时读取默认值 `true`。 |

配置目录不存在或文件为空时，Client 不会自动补全配置，而会报告配置加载失败。请先创建目录与属性文件，并确保 `service` 有端口。

## 启动

独立启动：

```sh
cd /path/to/game-instance
java -jar /path/to/mc-updater-client.jar
```

作为 Java Agent：

```sh
java -javaagent:/path/to/mc-updater-client.jar -jar minecraft-launcher-target.jar
```

最终以发布 JAR manifest 和启动器传参为准；Java Agent 参数当前不改变配置位置，仍取游戏 JVM 的工作目录。

## 更新流程

1. Client 连接 `service`，发送随机客户端 ID。
2. 服务端返回是否配置 CDN 及 CDN 主机/端口。
3. 已有频道状态时，Client 发送频道时间戳；首次安装时先获取频道元信息并由用户选择。
4. Client 下载更新头：HTTP 类型资源从其 URL 下载，RTP 类型资源从 CDN（如服务端通告 CDN）尝试，缺失项再从主更新服务端获取。
5. 文件下载到 `.updater/cache/`，验证资源 SHA-1 和长度后才应用。`update` 项复制到实例相对路径，`delete` 项移除旧文件，`extract` 项作为归档解压。
6. 更新完成后写回频道版本时间戳。

## 运行与排障

- `Connection refused`：核对 `service`、服务端监听端口、主机防火墙和 NAT 转发。
- 首次运行直接报配置错误：确认进程工作目录以及 `.updater/mcu-client.properties` 的实际路径。
- 文件落入错误游戏目录：启动器的工作目录不正确；把工作目录设为包含 `mods/` 等目录的实例根目录。
- RTP 下载失败：核对主服务端 CAS 对象是否存在，以及客户端到服务端端口的 TCP 连通性；协议字段和传输流程见 [协议定义](protocol.md)。
- CDN 下载失败：确认握手中的 CDN host/port 是客户端可达地址，并确认 CDN 同步已完成；服务端会把缺少的 RTP 资源回源到主服务端。
- HTTP 资源下载失败：该版本不会自动把失败的 HTTP URL 改为 RTP；先确认 URL 可由客户端访问且返回正确内容。

客户端只对内容验证和资源路径执行自身实现的检查；不要将不可信频道配置当作安全沙箱。
