# CDN：部署、配置与同步

CDN 是可选的独立资源节点。MCU CDN 存储 CAS 对象，并由主更新服务器在客户端握手时通告连接地址。同步由主服务器主动建立到 CDN 的 TCP 连接，完成凭据校验后推送缺失的 CAS 对象。

## 环境和启动

- Java 21 或更高版本；CDN 和主服务使用兼容的同版协议。
- 使用独立工作目录。启动时加载该目录的 `cdn-config.yml`，本地对象放在 `storage/`。
- `Main.loadConfig` 会在配置缺失或为空时生成模板并返回失败；本次进程不会继续监听，补好配置后重启。

```sh
mkdir updater-cdn && cd updater-cdn
java -jar /path/to/mc-updater-server.jar --cdn
```

## 配置

```yaml
config:
  server-port: 63000
  resource-server:
    http-enable: false
    http-port: 9178
    http-endpoint: "cdn.example.net"
    bftp-max-worker: 4
  cdn-access:
    production-server: "REPLACE_WITH_LONG_RANDOM_TOKEN"
```

| 字段 | 说明 |
|---|---|
| `server-port` | CDN 控制、反向资源传输和 RTP 服务监听的 TCP 端口。主服务端配置的 CDN 地址和端口必须指向此处。 |
| `cdn-access.<serverId>` | 主服务 ID 到共享 token 的映射。ID/token 必须与主服务 `storage-appender.mcu-cdn.account`、`token` 相同。 |
| `resource-server.http-enable` | 可选 HTTP 服务的开关。当前资源服务读取 `http-enable`；模板里的 `http-enabled` 拼法不会生效。 |
| `resource-server.http-endpoint` | 当前实现要求纯 host（例如 `cdn.example.net`），再和 `http-port` 组成 `http://cdn.example.net:9178/` 通告给客户端。不要填写完整 URL；仓库模板中的 URL 写法与读取代码不一致。 |
| `resource-server.bftp-max-worker` | 通告的传输能力字段。 |

主更新服务器对应配置示例：

```yaml
config:
  storage-appender:
    order: [ "mcu-cdn" ]
    mcu-cdn:
      address: cdn.example.net
      port: 63000
      account: production-server
      token: "REPLACE_WITH_LONG_RANDOM_TOKEN"
```

确保主服务到 CDN 的出站连接可达、CDN 的入站端口开放，并保证握手广播给客户端的 CDN 地址也是客户端可达地址。当前主配置中 `mcu-cdn` 的字段名必须是 `account` 与 `token`；仓库配置模板中的 `cdn-account`、`cdn-access-token` 尚未与构造器字段同步。

## 同步方式

在主服务控制台执行：

```text
>> cdn-upload
```

主服务先发送仅含 server ID 的 `P30_CDNAuthenticate`。CDN 返回 32 字节随机 nonce（`P3A`），主服务使用共享 token 计算 HMAC-SHA-512 并以 `P3B` 回复；CDN 校验成功后通过 `P31` 确认认证。token 不再直接出现在网络包中，nonce 15 秒有效且每个连接只使用一次。随后主服务用 `P32_CASInventorySync` 提交本地对象清单。CDN 比较本地对象元信息，按需通过主服务既有 TCP 连接上的 RTP 批次拉取缺失内容，验证后写入 CDN CAS。CDN 每 5 秒报告一次同步进度，完成时关闭上传连接。同步期间检查两端日志；命令返回只表示同步请求已启动，不表示同步已经完成。

`P32_CASInventorySync` 有 200,000 对象上限。单次 RTP 批次最多 32 个资源。CDN HTTP/资源服务与主服务使用相同的 CAS / RTP 服务代码。

## 排障

- CDN 日志提示认证失败：确认 server ID 和 token 精确匹配，注意配置字段名和空白字符。
- Client 握手报告无 CDN：确认主服务 `storage-appender.order` 包含 `mcu-cdn`，并且 `storage-appender.mcu-cdn` 存在。
- Client 连接 CDN 超时：核对主服务公布的 `address`/`port` 是客户端可路由地址，而不只是服务端内网地址。
- CDN 有连接但清单不同步：在主服务执行 `cdn-upload` 并观察同步报告；同时确认两端 CAS 可用空间、TCP 稳定性和对象 SHA-1。
- CDN 缺少对象：Client 会把未命中的对象回源到主更新服务器；先确保主服务仍持有对应 CAS 对象。

`cdn-access` token 应使用至少 32 个随机字节生成的高熵秘密，并限制配置文件权限。P3A/P3B 防止 token 直接以明文传送，也让旧挑战证明无法用于新连接。但后续 CAS 清单和资源数据仍未加密或做消息认证；主动中间人仍可能中继挑战或篡改后续流量。公网部署仍应使用证书校验的 TLS 隧道/VPN，并保护配置文件中的共享 token。旧版主服务/CDN 使用直接明文 token 握手，与此协议不兼容；升级时两端必须一起部署，不能自动回退旧握手。
