<a id="readme-top"></a>

<!-- PROJECT SHIELDS -->
[![Stars][stars-shield]][stars-url]
[![Forks][forks-shield]][forks-url]
[![Contributors][contributors-shield]][contributors-url]
[![Issues][issues-shield]][issues-url]
[![License: GPL-3.0][license-shield]][license-url]

<!-- PROJECT LOGO / TITLE -->
<br />
<div align="center">
  <img src="/logo-scaled.png" alt="logo" width="160">
  <h3 align="center">MCUpdater</h3>
  <p align="center">
    A modular auto-update & distribution system for Minecraft server / client resources.
    <br />
    <b>一个用于 Minecraft 服务端 / 客户端资源的模块化自动更新与分发系统。</b>
    <br />
    <br />
    <a href="#about-the-project"><strong>Explore the docs » / 查看文档 »</strong></a>
    <br />
    <br />
    <a href="#getting-started">Getting Started / 快速开始</a>
    &middot;
    <a href="#usage">Usage / 使用方法</a>
    &middot;
    <a href="#design">Design / 设计</a>
    &middot;
    <a href="https://github.com/ATCraft-Network/MCUpdater/issues/new?labels=bug">Report Bug / 反馈 Bug</a>
    &middot;
    <a href="https://github.com/ATCraft-Network/MCUpdater/issues/new?labels=enhancement">Request Feature / 建议功能</a>
  </p>
</div>

<!-- TABLE OF CONTENTS -->
<details>
  <summary>Table of Contents / 目录</summary>
  <ol>
    <li><a href="#about-the-project">About The Project · 项目简介</a></li>
    <li><a href="#built-with">Built With · 技术栈</a></li>
    <li><a href="#getting-started">Getting Started · 快速开始</a></li>
    <li><a href="#usage">Usage · 使用方法</a></li>
    <li><a href="#design">Design · 项目设计</a></li>
    <li><a href="#roadmap">Roadmap · 开发计划</a></li>
    <li><a href="#contributing">Contributing · 参与贡献</a></li>
    <li><a href="#license">License · 许可证</a></li>
    <li><a href="#contact">Contact · 联系方式</a></li>
    <li><a href="#acknowledgments">Acknowledgments · 致谢</a></li>
  </ol>
</details>

<!-- ABOUT THE PROJECT -->

## About The Project · 项目简介

**MCUpdater** keeps a Minecraft server and its players' clients in sync automatically. Instead of forcing every player
to manually download mods and resource packs, the server owner maintains one or more *update channels* — ordinary
folders (a modded server directory, a client assets folder, etc.). When files in those folders change, the server builds
a *version snapshot*, and every client then downloads **only what changed**, verifies it, and applies it **in place
inside the game instance** — no duplicated full packs, no missing pieces.

> **MCUpdater** 让 Minecraft 服务端与其玩家的客户端保持自动同步。服主不再需要让每个玩家手动下载 mod /
> 资源包：你只需维护一个或多个“更新频道”（普通的文件夹，例如某个整合包的服务端目录、客户端资源目录）。当其中的文件发生变更时，服务端会生成一份“版本快照”，随后每个客户端
**只下载变化的部分**，校验通过后**就地写入游戏实例目录**——既不用反复整包重下，也不会出现文件缺失。

Here's why it was built / 为什么要做这个项目：

* 整包更新往往体积巨大、全量重下浪费时间 — full-pack updates are huge and wasteful; MCUpdater only transfers changed
  files.
* 模组/服务端文件容易“缺一块、错一个版本” — manual distribution causes missing or mismatched files; checksums keep every
  client identical.
* 分发渠道单一、带宽紧张 — you can fan out via the update server, an optional **CDN**, and **Modrinth's own CDN** for
  mods.

Key features / 核心功能一览：

|             |                                                                                                                                                                                                                                 |
|-------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 🔁 增量更新     | Only the files changed since the client's last version are transferred. 只同步客户端上次更新以来发生变化的文件                                                                                                                                     |
| 📦 更新频道     | Multiple channels (`server`, `client-enforced`, `client-optional`...), each `required` or optional, toggleable by the player on first install. 多频道管理，可设“必装 / 选装”，首次安装由玩家按需勾选                                                    |
| ✅ 完整性校验     | Resources are addressed by **SHA-1**; downloaded data is verified before it is accepted or installed. 资源以 SHA-1 内容寻址，下载后校验再接收或安装                                                                                                |
| 🌐 多渠道分发    | RTP resources can come from the main server or an optional MCU CDN; missing CDN objects fall back to the main server. External HTTP resources use their configured URL. RTP 资源可从主服务器或 MCU CDN 获取，CDN 缺失项回源；外部 HTTP 资源按配置 URL 下载 |
| 🧩 自动识别 Mod | During version build, mods are recognized (via Modrinth API) and fetched directly from the mod's own CDN. 构建版本时自动识别 mod（Modrinth API），让玩家从 mod 官方 CDN 下载                                                                        |
| 🖥 就地安装     | The updater lives in the game instance and writes results straight into `mods/`, `config/`, etc. 更新器运行在游戏实例目录内，直接在原目录中更新资源                                                                                                      |
| 🪟 图形更新器    | A lightweight Swing client with start/install/process/log/error screens; can be launched standalone or as a `-javaagent` of the game JVM. 提供简洁的图形更新器（安装/进度/更新日志等界面），可独立运行也可作为游戏 JVM 的 agent                                     |
| ⌨ 控制台管理     | A simple console (`build`, `versions`, `changelog`, `cdn-upload`) manages publishing and resource sync. 通过控制台命令构建版本、查看更新日志并同步资源                                                                                                 |

> MCUpdater 由 Client（更新器）、Server（更新服务器）、CDN（可选资源节点）与 Common（公共协议/模型）四个模块组成，Java
> 17+，无需外部数据库。资源服务可选启用内置 HTTP。详见 <a href="#design">Design · 设计</a>。

### Built With · 技术栈

* [![Java 17](https://img.shields.io/badge/Java-17-blue?style=for-the-badge&logo=java&logoColor=white)](https://www.oracle.com/java/technologies/javase/jdk17-archive-downloads.html) /
  Java 17
* [![Gradle](https://img.shields.io/badge/Build-Gradle-green?style=for-the-badge&logo=gradle&logoColor=white)](https://gradle.org/) /
  Gradle multi-module build
* [![Netty](https://img.shields.io/badge/Networking-Netty-orange?style=for-the-badge)](https://netty.io/) · [gb2022 simpnet](https://github.com/Grass-Block) —
  custom binary packet protocol / 自定义二进制 TCP 协议
* [![Swing](https://img.shields.io/badge/UI-Swing%20%2B%20FlatLaf-yellow?style=for-the-badge)](https://www.formdev.com/flatlaf/) —
  client GUI / 客户端图形界面
* Gson / Log4j2 / (modified) Bukkit `YamlConfiguration` / Velocity API (optional CDN plugin mode)
* Minecraft-related APIs: Modrinth, CurseForge (mod recognition) / Modrinth、CurseForge mod 识别

<!-- GETTING STARTED -->

## Getting Started · 快速开始

This section walks you through the three deployable components. Every component reads/writes data **relative to its own
working directory** (`user.dir`) — you can drop a jar anywhere and it will manage files next to itself. /
下面分别介绍三个可部署组件。所有组件都以**自身工作目录（`user.dir`）**为数据根目录，把 jar 放到哪，它就在哪管理文件。

### Prerequisites · 环境要求

* **JDK 17+** for the server, CDN and client. / 服务端、CDN 与客户端均需 JDK 17+。
* No external database or web server is required. An embedded HTTP resource endpoint is optional. / 无需外部数据库或 Web
  服务；可选启用内置 HTTP 资源端点。

### 1. Update Server · 更新服务器

1. Put the jar in a folder and start it once to generate `server-config.yml` (the process asks you to configure it and
   restart):
   将 jar 放入工作目录并启动一次，生成 `server-config.yml` 后按提示配置并重启：

   ```sh
   java -jar mc-updater-server.jar
   # generated: server-config.yml
   ```

2. Edit `server-config.yml` and point each `source.<id>.path` at the folder you want to version and distribute.
   See [Usage](#usage) for an example.
   编辑 `server-config.yml`，把各 `source.<id>.path` 指向需要版本化和分发的文件夹。示例见[使用方法](#usage)。

3. Start it again and manage it from the console / 再次启动，并在控制台管理：

   ```sh
   java -jar mc-updater-server.jar
   ```

### 2. Client Updater · 客户端更新器

1. Create the client config inside the game instance (the folder that contains `mods/` etc.) / 在游戏实例目录（含 `mods/`
   等子目录的文件夹）下创建客户端配置：

   ```properties
   # .updater/mcu-client.properties
   brand=My Server            # 显示在更新器标题/欢迎页的品牌名
   service=update.example.com:65321   # 更新服务器 host:port
   ```

2. Ship `mc-updater-client.jar` into the instance. The updater runs either standalone or as a `-javaagent` of the game
   JVM (entry: `org.atcgroup.mcupdater.client.Main`, which provides both `main` and `premain`).
   将 `mc-updater-client.jar` 放进实例。更新器既可独立运行，也可作为游戏 JVM 的 `-javaagent` 注入运行（入口
   `org.atcgroup.mcupdater.client.Main`，同时提供 `main` 与 `premain`）。

3. On first launch players pick which channels to install; afterwards it just updates. 玩家首次启动时选择安装的频道，之后每次启动自动完成增量更新。

### 3. CDN Server · CDN 加速服务器 (optional / 可选)

Serve CAS resources from a separate machine to relieve the update server. Control, synchronization, and RTP transfers
use the binary protocol; an embedded HTTP resource endpoint is optional. The CDN module can also run as a **Velocity**
plugin.
用独立机器提供 CAS 资源以减轻主服务压力。控制、同步和 RTP 传输使用二进制协议，也可选启用内置 HTTP 资源端点；

<del>CDN 模块还可作为**Velocity** 插件运行。</del>

1. Configure `cdn-config.yml` in its working directory / 在其工作目录配置 `cdn-config.yml`：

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

2. Start the server bundle with `--cdn`. Configure the update server's `storage-appender.mcu-cdn` with the matching
   `account` and `token`, and advertise a client-reachable CDN address. Run `cdn-upload` to synchronize resources. 启动时使用
   `--cdn`；主服务配置 `storage-appender.mcu-cdn`，其 `account` 和 `token` 必须与 CDN 的 `cdn-access` 对应，并填写客户端可访问的地址。执行
   `cdn-upload` 同步资源。

<!-- USAGE -->

## Usage · 使用方法

### Typical workflow for a server owner · 服主典型工作流

1. **Maintain the channel folders** — change/remove files in the directory that a channel points to (add a mod, bump a
   config...).
   **维护频道目录** — 在频道指向的目录中增删改文件（如加入一个 mod、改动配置）。
2. **Build a version** — in the server console / 在服务端控制台执行：

   ```sh
   build <source> <version>
   ```

   MCUpdater compares the source folder with its previous snapshot, analyzes changed files (including Modrinth lookup),
   stores fallback resources in CAS, and writes a new version record.
   系统会将资源源目录与上次快照对比，分析变更文件（包括 Modrinth 查询），把 fallback 资源写入 CAS，并生成版本记录。
3. **Write the changelog** — fill `version-log/<source>_<version>.txt` with the update notes players will see.
   **填写更新日志** — 编辑 `version-log/<source>_<version>.txt`，内容会展示给玩家。
4. **Optional: sync the CDN** — run `cdn-upload` so the CDN also holds the new resource packs.
   **（可选）同步 CDN** — 执行 `cdn-upload`，把新资源包同步到 CDN。
5. **Players update automatically** — next time a client connects it fetches only the changes since its last version,
   verifies, installs in place, and shows the changelog.
   **玩家自动更新** — 客户端下次连接时只拉取自其上次版本以来的变更，校验后就地安装并展示更新日志。

### Console commands · 控制台命令

| Command · 命令                   | Description · 说明                                                                  |
|--------------------------------|-----------------------------------------------------------------------------------|
| `build <source> <version>`     | Create a version snapshot for a source · 为资源源生成版本快照                               |
| `cdn-upload`                   | Request synchronization for configured storage appenders · 请求已配置的存储 appender 同步资源 |
| `sources`                      | List configured sources · 列出资源源                                                   |
| `versions <source>`            | List versions · 列出资源源的版本                                                          |
| `version <source> <version>`   | Show version details · 查看版本详情                                                     |
| `changelog <source> <version>` | Show the update log · 查看更新日志                                                      |
| `help [command]`               | Show help · 查看帮助                                                                  |

### Server config · 服务端配置示例 <a id="server-config"></a>

```yaml
config:
  server-port: 7891            # 更新服务器与 RTP 端口
  resource-server:
    http-enable: false
    http-port: 9178
    http-endpoint: "resources.example.net" # 纯 host，不要写 scheme 或路径
    bftp-max-worker: 4

  resource-analyzer:
    order: [ "modrinth", "fallback" ]
    modrinth:
      base-url: "api.modrinth.com/v2"
      detect-ext-name: [ "jar", "zip" ]
    fallback: { }

  storage-appender:
    order: [ "mcu-cdn" ] # 不使用 CDN 时设为 []
    mcu-cdn:
      address: cdn.example.com
      port: 63000
      account: production-server
      token: "REPLACE_WITH_LONG_RANDOM_TOKEN"

  source:
    client:
      path: "/data/mcu/client"
      required: true
      name: { zh_cn: "客户端资源", en_us: "Client resources" }
      desc: { zh_cn: "需要同步到客户端的文件" }
      filters: [ ]
```

* **Filters** are configured under each `source.<id>.filters`; see the current [server guide](documents/server.md) for
  the supported filter format. 过滤器配置在各 `source.<id>.filters` 下，格式见[服务端文档](documents/server.md)。
* Setting a source's `path` to a Minecraft server directory lets you version selected files from that directory. 将资源源的
  `path` 指向 Minecraft 服务端目录，即可对其中选定的文件做版本管理。

### Client behavior · 客户端行为

* **First run** — after connecting, the player sees the source list on the `InstallConfigScreen` and enables the
  resources they want; `required` sources cannot be turned off. 首次运行连接后，玩家在安装配置界面勾选要安装的资源源；
  `required` 必装资源源无法取消。
* **Existing install** — an update starts automatically after a short countdown; press **K** to change the config, *
  *Space** to skip waiting. 已安装过的客户端倒计时后自动更新；倒计时内按 **K** 可修改配置，按 **Space** 跳过等待。
* **Done** — the client shows per-channel update logs on the `UpdateLogScreen`, then the game can start. 完成后展示各频道更新日志（
  `UpdateLogScreen`），随后即可启动游戏。
* Errors (config missing, network failure...) land on a friendly `ErrorScreen`. 配置缺失、网络异常等错误会进入友好的错误界面。

<!-- DESIGN -->

## Design · 项目设计

### Repository layout · 仓库结构

| Module · 模块  | Archive · 产物            | Role · 职责                                                                                                                                                              |
|--------------|-------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `mcu-client` | `mc-updater-client.jar` | Swing launcher-updater shipped into the game instance; downloads, verifies and applies updates, shows logs. 随游戏实例分发的图形更新器：下载、校验并就地应用更新，展示更新日志                          |
| `mcu-server` | `mc-updater-server.jar` | Authoring & serving: tracks channel folders, builds versions, serves files (or hands off to the CDN), console management. 版本构建与分发服务端：跟踪频道目录、构建版本、提供文件下载（或交给 CDN）、控制台管理 |
| `mcu-cdn`    | `mc-updater-cdn.jar`    | Optional download-acceleration server (standalone or Velocity plugin). 可选的下载加速服务器（可独立运行或作为 Velocity 插件）                                                                |
| `mcu-common` | `[编译中间件]mcu-common.jar` | Shared data model, wire protocol & utilities shared by all modules. 各模块共享的数据模型、网络协议与工具                                                                                 |

### How it works · 工作原理

```mermaid
flowchart LR
    subgraph 服主端 / Server Owner
        dir[(频道目录<br/>mods / config / …)]
        srv[MCUpdater Server]
    end
    cdn[MCUpdater CDN · 可选]
    dir -->|build 生成版本| srv
    srv -->|cdn-upload 同步| cdn
    ext[(Modrinth 官方 CDN)]

    inst[(玩家游戏实例<br/>.updater + 游戏本体)]
    inst -->|① 连接·握手 hello| srv
    inst -->|② 获取频道/版本元数据| srv
    srv -->|③ 需要更新的文件清单| inst
    inst -->|④a 从主服下载| srv
    inst -->|④b 从 CDN 下载·失败回源| cdn
    inst -->|④c 直接下载 mod 本体| ext
    inst -->|⑤ 校验 → 就地安装 → 展示更新日志| inst
```

**Publishing (server side) · 发布（服务端）** — source folders are scanned and changed files pass through the configured
analyzer pipeline (currently `modrinth` and `fallback` are provided). Resources are addressed by SHA-1; version
snapshots record file changes and reference content in CAS or external HTTP URLs.
资源源目录被扫描后，变更文件经过配置的分析流水线（当前提供 `modrinth` 和 `fallback`）。资源以 SHA-1 内容寻址；版本快照记录文件变更，并引用
CAS 内容或外部 HTTP URL。

**Updating (client side) · 更新（客户端）** — the client reports its known version per source and receives the required
update header. RTP resources are attempted from the advertised CDN first, then missing resources are fetched from the
main server; HTTP resources use their configured URLs and do not automatically fall back to RTP. Downloads are verified
before update operations are applied **in place**. RTP uses length-framed binary TCP packets; B-FTP requests fixed **64
KiB** ranges.
客户端上报各资源源的已知版本并接收更新头。RTP 资源优先尝试通告的 CDN，缺失项再从主服务获取；HTTP 资源使用配置
URL，失败时不会自动回退到 RTP。下载内容校验通过后才会**就地应用**更新操作。RTP 使用长度分帧的二进制 TCP 包；B-FTP 按固定 *
*64 KiB** 请求文件范围。

### Server working directory · 服务端数据目录

| Path · 路径                       | Content · 内容                               |
|---------------------------------|--------------------------------------------|
| `server-config.yml`             | Server configuration · 服务端配置               |
| `version/<source>/<id>.json`    | Version records · 版本记录                     |
| `version-log/<source>_<id>.txt` | Changelogs shown to players · 展示给玩家的更新日志   |
| `resource/`                     | Content-addressed CAS resources · 内容寻址资源对象 |
| `diff/<source>.snapshot`        | Source file snapshot · 资源源文件快照             |

The client applies update operations to paths in the game instance and keeps its configuration, `versions.dat` state,
and download cache under `.updater/`.
客户端按更新头中的操作修改游戏实例文件，并在 `.updater/` 下保存配置、`versions.dat` 状态和下载缓存。



<!-- ROADMAP -->

## Roadmap · 开发计划

The project is under active development (currently a **V3 architecture rewrite**). Status below reflects the current
code. 项目处于活跃开发期（目前是 **V3 架构重写**），下方状态对应当前代码。

- [x] V3 architecture rewrite (client / server / CDN on a shared protocol) · V3 架构重写（客户端 / 服务端 / CDN 共享协议）
- [x] Incremental per-channel update & change detection · 增量更新与频道文件变更检测
- [x] Optional CDN distribution with fallback · 可选 CDN 分发与失败回源
- [x] Modrinth external mod downloads · Modrinth 外链 mod 下载
- [x] Update changelog screen · 更新日志界面
- [ ] CurseForge mod recognition (API key pending) · CurseForge 识别支持（需 API Key，暂缓）
- [x] Authenticate CDN uploads with nonce-based HMAC challenge-response · 使用 nonce + HMAC 挑战响应认证 CDN 上传
- [ ] Refine client-side "remove old files" semantics · 完善客户端“移除旧文件”语义
- [ ] Unify version numbers & stale entries across modules · 统一各模块版本号与过期入口

See the [open issues](https://github.com/ATCraft-Network/MCUpdater/issues) for a full list of proposed features / known
issues. 更多功能与已知问题请见 [Issues](https://github.com/ATCraft-Network/MCUpdater/issues)。



<!-- CONTRIBUTING -->

## Contributing · 参与贡献

Contributions are welcome! If you have an idea, fork the repo and open a pull request, or file an issue.
欢迎任何形式的贡献！如有建议，请 Fork 本仓库并提交 Pull Request，或直接开 Issue。

1. Fork the Project · Fork 项目
2. Create your Feature Branch · 创建功能分支 (`git checkout -b feature/AmazingFeature`)
3. Commit your Changes · 提交改动 (`git commit -m 'Add some AmazingFeature'`)
4. Push to the Branch · 推送分支 (`git push origin feature/AmazingFeature`)
5. Open a Pull Request · 打开 Pull Request

> Note: the current build depends on the author's local GBuild toolchain (see `gbuild.gradle`); a fully standalone build
> script is part of the ongoing cleanup. 注意：当前构建依赖作者本地的 GBuild 工具链（见 `gbuild.gradle`
> ），可独立运行的构建脚本属于持续整理中的一部分。



<!-- LICENSE -->

## License · 许可证

Distributed under the **GNU General Public License v3.0 (GPL-3.0)**. See `LICENCE` for more information.
本项目基于 **GNU General Public License v3.0 (GPL-3.0)** 发布，详见根目录 `LICENCE` 文件。



<!-- CONTACT -->

## Contact · 联系方式

Author · 作者: **GrassBlock2022**

<!-- ACKNOWLEDGMENTS -->

## Acknowledgments · 致谢

* [Best-README-Template](https://github.com/othneildrew/Best-README-Template) — README structure inspiration
* [Netty](https://netty.io/) · gb2022 `simpnet` (custom packet/TCP layer) — networking stack · 网络层
* [FlatLaf](https://www.formdev.com/flatlaf/) · Swing — client GUI · 客户端界面
* [Gson](https://github.com/google/gson) / [Log4j 2](https://logging.apache.org/log4j/2.x/) — JSON & logging · JSON 与日志
* [Modrinth API](https://docs.modrinth.com/) · CurseForge API — mod recognition & downloads (Modrinth API requests use
  the request id / User-Agent `org/atcgroup/mcupdater-server`)
* [Velocity](https://papermc.io/software/velocity) — optional CDN plugin mode
* Bukkit / Spigot `YamlConfiguration` — configuration parsing (bundled locally, modified)

<!-- MARKDOWN LINKS & IMAGES -->

[contributors-shield]: https://img.shields.io/github/contributors/ATCraft-Network/MCUpdater.svg?style=for-the-badge

[contributors-url]: https://github.com/ATCraft-Network/MCUpdater/graphs/contributors

[forks-shield]: https://img.shields.io/github/forks/ATCraft-Network/MCUpdater.svg?style=for-the-badge

[forks-url]: https://github.com/ATCraft-Network/MCUpdater/network/members

[stars-shield]: https://img.shields.io/github/stars/ATCraft-Network/MCUpdater.svg?style=for-the-badge

[stars-url]: https://github.com/ATCraft-Network/MCUpdater/stargazers

[issues-shield]: https://img.shields.io/github/issues/ATCraft-Network/MCUpdater.svg?style=for-the-badge

[issues-url]: https://github.com/ATCraft-Network/MCUpdater/issues

[license-shield]: https://img.shields.io/github/license/ATCraft-Network/MCUpdater.svg?style=for-the-badge

[license-url]: https://github.com/ATCraft-Network/MCUpdater/blob/master/LICENCE
