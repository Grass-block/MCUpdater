# MCUpdater 文档

MCUpdater 用更新频道管理 Minecraft 实例资源。服务端从目录生成版本差异，客户端按版本下载变更并写入游戏实例；可选 CDN 用于分担资源流量。协议、版本清单和 CAS 内容存储由公共模块实现。

## 先从这里开始

- [客户端：安装、配置与启动](client.md)
- [更新服务器：配置、版本构建与控制台](server.md)
- [CDN：部署、鉴权与资源同步](cdn.md)
- [网络协议定义](protocol.md)
- [数据存储与 CAS 规范](storage-cas.md)
- [文件源过滤器说明](../document/file-source.md)

## 组件关系

```text
游戏实例中的 Client ──TCP 更新协议 / RTP──> Update Server ──CAS 同步──> CDN（可选）
                                             │                         │
                                             └────资源回源下载──────────┘
```

Client、Update Server 和 CDN 是三个可部署组件；Common 是它们共享的数据模型、包定义与传输实现，不单独部署。

| 组件 | 主要用途 | 必需性 |
|---|---|---|
| Client | 连接更新服务器、下载和应用更新 | 玩家端必需 |
| Update Server | 管理频道、生成版本清单、提供资源 | 必需 |
| CDN | 从主服务器接收 CAS 资源副本并提供下载 | 可选 |

## 版本提示

文档按仓库当前 `me.gb2022.mcupdater` 协议和实现编写。仓库仍包含旧版 `org.atcgroup.mcupdater` 协议代码；它与本文中的当前协议不是线兼容的服务端/客户端组合。部署时使用同一版本构建出的 Client、Update Server 与 CDN。

当前代码使用 Java 21 及以上语言/API 特性。启动路径相对于 Java 进程的工作目录（`user.dir`），所以建议为每个服务配置固定的工作目录。示例配置以仓库当前资源模板为基准，并标注了模板和读取代码不一致的字段。
