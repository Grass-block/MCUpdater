# 文件源配置

## FileSource（文件源配置）

每个 `config.sources.<id>` 定义一个文件源，`path` 是扫描根目录，`name`、`desc` 是多语言名称和描述，`required` 表示客户端是否必须接受此源。

`filters` 是按配置顺序执行的过滤器列表，每项只配置一种过滤器。返回 `ALLOW`（直接允许）或 `DENY`（直接拒绝）即停止后续检查；
`NO_OP` 向后传递，所有过滤器都未决定时默认允许。过滤只作用于文件，不会因为目录被拒绝就停止递归。

| 配置项                      | 描述                                                                         |
|--------------------------|----------------------------------------------------------------------------|
| `whitelist: [路径前缀, ...]` | 白名单：匹配任一前缀立即允许，否则向后传递。别名 `add`。未匹配不代表拒绝；若仅收录白名单，需在最后添加 `blacklist: ['/']`。 |
| `blacklist: [路径前缀, ...]` | 黑名单：匹配任一前缀立即拒绝，否则向后传递。别名 `reject`。                                         |
| `server-only-mods: true` | 可选的仅服务端 Mod 过滤器。扫描 JAR 内的元数据，明确声明仅服务端时拒绝，其余向后传递。`false` 或省略表示禁用。           |

路径相对于源根目录，统一使用 `/`；开头的 `/` 可省略，也接受 Windows 的 `\` 分隔符。规则是**字面字符串前缀**，不支持 glob 或正则；
`/mods/` 匹配该目录下的文件，`/mods` 还会匹配 `/mods-backup/...`。`/` 匹配所有文件，`[S]` 是普通文本。

```yaml
config:
  sources:
    server:
      path: './instance'
      name: { zh_cn: '核心资源' }
      desc: { zh_cn: '从服务端同步客户端资源' }
      required: true
      filters:
        - server-only-mods: true
        - blacklist: [ '/mods/[S]' ]
        - whitelist: [ '/mods/', '/config/' ]
        - blacklist: [ '/' ]
```

顺序决定优先级：仅服务端过滤器应放在允许 Mod 的白名单之前，否则白名单会提前允许这些文件。以上示例仅收录 `mods` 和 `config`
中未被前面规则拒绝的文件。

仅服务端检测支持 `fabric.mod.json` 顶层 `environment: "server"` 和 `quilt.mod.json` 的 `minecraft.environment: "server"`
。两份描述同时存在时优先使用 Fabric 描述。非 JAR、没有相应元数据、客户端或通用环境均向后传递；不会加载或执行 Mod
代码。Forge/NeoForge 没有可通用依赖的仅服务端声明，不能仅凭 `displayTest` 或服务端入口点断言，因此不会自动拒绝这些包，可用黑名单补充。此过滤器不能保证识别所有仅服务端
Mod。

开启后每次扫描候选 JAR 都会读取描述文件，不缓存结果；损坏的 JAR、无法读取的文件或非法元数据会抛出异常并中止本次扫描，避免静默生成错误快照。

旧配置 `filter-block`、`filter-add`、`filter-reject` 仍按原有逻辑先执行；通过旧规则的文件才进入 `filters`。建议新配置统一使用
`filters`。
