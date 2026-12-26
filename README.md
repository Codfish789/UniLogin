# UniLogin — 1.20.4 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.20.4-Forge`（orphan 独立分支，无共同历史）。与同 MC 版本 `1.20.4` 的
Fabric / 其他加载器分支共享同一套 Protocol 1 线上字节、`schemaVersion=1` 数据库与 API 语义；
实际跨加载器互通证据见 `docs/VERIFICATION.md`。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 基础包 | `io.github.codfish789.unilogin` |
| API 包 | `io.github.codfish789.unilogin.api` |
| Minecraft / 加载器 | 1.20.4 / Forge 49.2.13（Java 17，class major 61） |
| 构建工具链 | Gradle 8.8 wrapper + ForgeGradle 6.0.54（`[6.0.16,6.2)`）+ official 1.20.4 mappings |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.20.4-Forge.jar` |

## 构建

需要 JDK 17（Gradle 8.8 wrapper 运行于 JDK 17；`java.toolchain.languageVersion = 17`，`options.release = 17`）。
首次构建会下载 Minecraft 1.20.4 / Forge 49.2.13 userdev 依赖、反编译并映射，耗时数分钟；之后可增量构建。
若机器需要代理，请在 `~/.gradle/gradle.properties` 配置 `systemProp.http(s).proxyHost/Port`；仓库均为官方公开源。

```bash
export JAVA_HOME="C:/Program Files/Java/jdk-17.0.20.1"   # Windows Git Bash / PowerShell: $env:JAVA_HOME=...
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.20.4-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 55 个自动化测试（协议向量、BCrypt KAT、配置、存储、i18n、UX/安全策略、MoveGuard、客户端验收……）
./gradlew runServer            # 开发环境专用服务端（可选）
./gradlew runClient            # 开发环境客户端（可选）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.20.4-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（sqlite-jdbc 不 relocate 以保留 JNI 原生加载）。
服务端与客户端安装的是同一个 jar；Dedicated Server 不加载客户端类（`DistExecutor` 门控）。
jar 不包含 `net/minecraft/**` 或 Forge 类。

**工具链备注（1.20.4 实测）**：Gradle 8.1.1 在 1.20.4 的 MCP `ExecuteFunction` 阶段会以
`DefaultToolchainSpec` / `ProjectScopeServices has been closed` 失败；改用 Gradle 8.8 后同一
ForgeGradle 6.0.54 正常完成 setup。详见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。

当前基线（**2026-12-26 task-219 meta pre-clear 最终 `clean build`**，代码 `dcbeaac`）：**57 个自动化测试（15 个测试类）全部通过**；
产物 `UniLogin-1.0.0-1.20.4-Forge.jar` **21,646,741 B**，SHA-256 `91335a61ed10f5c90b6c880ef68f7fb4c7a0abeca250ae2f0d7d991567916073`。
**此前 jar ≤ `50a1e8f3…` 对真实 Forge 客户端不可连；`7d576f1b…` 有 MoveGuard A（Netty 线程 teleport）风险；≤ `59696d13…` 缺 join-time 预置 meta pre-clear——均已作废。**

**task-219 join-time 预置 metadata pre-clear**（同源 1.20.2/1.20.6 task-216；详见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §0.7 与
`docs/evidence/real-client-1204-meta-preclear-evidence.md`）：
- `ForgeBridge.metadataRestore` 开头新增 metadata-only `clearClientMetadata(p)`（team `createRemovePacket`；objective
  `ClientboundResetScorePacket` + `METHOD_REMOVE`；全 display `(slot,null)`；viewer bossbar remove；不动 player list/Tab/
  server 状态/不 `beginMetadataSync`，`metadataClear` 未改）→ 再原 restore → 幂等，避免客户端已持有 join-time 预置对象时
  重复 ADD 的 `Requested creation of existing team`/Network Protocol Error。新增 `MetadataRestoreOrderTest` 2 tests。
- 同 commit 附带 `tickSession` anchor 自愈：early-join `finishJoin` 早于 player 可查询时 lockdown 无 snap 目标（raw89-lockdown
  `snapped_back=[]` 偶发）→ 从 live player 恢复 anchor；修复后 raw89-lockdown 9/9。
- 真 Forge 1.20.4 dev 客户端：**metapre**（启动前 RCON 预置 team/objective/sidebar/bossbar）与 **meta**（join 后 RCON 创建）均：
  锁定 `null/null/null/0` → chat `/register` 不断线/`Requested creation|already exists|Network Protocol|Invalid` 0 匹配 →
  after-auth `team=t219team sidebar=t219obj score=E2EChat8=7 bossbars=1`（另一轮 `t219b*`）→ `/logout` 全清 → `/login` 全恢复。

**task-195 MoveGuard A 修复**（sec-auditor task-194 ADDENDUM14；详见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §0.6 与
`docs/evidence/real-client-1204-moveguard-evidence.md`）：
- `handleMovePlayer` HEAD 注入在 **Netty 线程**（早于 vanilla `ensureRunningOnSameThread`）直接
  `handleLockedMove→snap→connection.teleport`，与 server 线程 relock teleport 并发 `++awaitingTeleport` 可 lost update →
  重复 position id → 真客户端 `Invalid move player packet received` 踢出。修复：新增 `MoveGuardPolicy`；
  **非 server 线程只 return（不 cancel/不 teleport/不改状态）**，vanilla 重派 server 线程后再 `HANDLE_NOW` cancel+snap；
  `ForgeIsolationGuard.handleLockedMove` 加 `isSameThread` 纵深防御；`onDeniedPacket` 三支 resync 已确认走
  `schedule→server.execute`。`MoveGuardPolicyTest` 11 tests（决策矩阵 + 源码顺序 + resync 断言）。
- 真 Forge 1.20.4 dev 客户端复测：**moved+并发 relock ×2**（按住 W 中 `/logout`→锁定期持续发位置包→`/login`→再按 W 再
  `/logout`→`/login`）两轮均无 `Invalid move`/无踢出/无重复 teleport、回世界与再认证正常；`real12` GUI submit 回归、
  `real13` chat register 回归 PASS。look 的 real11 微调结果不采信（共享桌面前台/鼠标干扰），look 以 raw89-ux 30/30
  （`snap_preserves_look_yaw` yaw=90/pitch=12）为准。

**task-171 P0/P1**（详见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §0 与 `docs/evidence/real-client-1204-*`）：
- **P0 通道顺序**：`ChannelBuilder.named(...).networkProtocolVersion(Protocol.VERSION).optional().eventNetworkChannel()`
  —— `optional()` 会用**当时**的 version（默认 0）缓存 acceptedVersions，之前在 `optional()` 之后设 1 只改 advertised，
  真实 Forge 客户端在 Configuration 阶段 `mismatched mod channel list` 断线（raw 不协商 Forge 通道所以未暴露）。新增
  `NetworkChannelOrderTest`。
- **P1 主动 OK 被过度校验**：`ProtocolCodec.parseAuthResult` 放行契约的主动 OK（`requestId==0 && action==0 && code==OK
  && authMethod 1..4`，chat/自动登录/forcelogin 用）；其余非法形状仍拒。之前 chat `/register` 服务端成功但客户端把
  AuthResult 抛掉 → 仍 `CHAT_MODE`/本地锁死。新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- **真实 Forge 1.20.4 客户端**（dev `runClient`，真实客户端/通道协商）实测：Configuration 成功→Play→Challenge→
  GUI open；chat `/register`→proactive OK→`AUTHENTICATED locked=false`→W 移动 dz=1.2；GUI submit→request-based OK
  →AUTHENTICATED→W dz=2.2；未认证 60s 超时踢出。证据见 `docs/evidence/real-client-1204-evidence.md`。

真实 Forge 1.20.4-49.2.13 专用服务端上（最终 jar `91335a61…`）：raw 协议 full **23/23**、无客户端命令 **26/26**、
**raw89-ux 30/30**、**raw89-i18n 11/11**、**raw89-sec 15/15**、**raw89-meta 9/9**、**raw89-alias 6/6**、
**raw89-lockdown 9/9**、`display=chat` **13/13**、`interval=0` **3/3**（已用最终 jar 重跑；证据 `docs/evidence/`）。
**未验证**：真实客户端截图/视觉渲染（子代理 CUA 审批不可用；metapre/meta 的 team/sidebar/score/bossbars 客户端状态已用
scratch 探针验证）、全套逐键 `maxDev=0.00`、官方 installer 生产客户端、void 视觉截图、真实客户端 look 微调（不采信；以 raw 为准）、MoveGuard A 修复前动态复现
（静态线程分析 + 单测/源码 + real11 moved+logout 通过）、跨加载器实机互连、raw timeout 脚本、真实
TrueUUID/MySQL/MariaDB/PostgreSQL/代理链路——详见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §0.5 / §0.6 / §6。

## 1.20.4 / Forge 49 适配要点

- **网络**：1.20.2+ 的 Forge 49 使用新的 `net.minecraftforge.network.ChannelBuilder` /
  `EventNetworkChannel` / `net.minecraftforge.event.network.CustomPayloadEvent`（与 1.20.1 的
  `SimpleChannel` 不同）。`unilogin:auth` 通过 `ChannelBuilder.named(...)
  .networkProtocolVersion(Protocol.VERSION).optional().eventNetworkChannel()` 注册；**顺序必须是 version 先于
  `optional()`**（2026-12-26 P0：`optional()`/`optionalServer()`/`optionalClient()` 在调用时把当前 version
  （默认 0）的 acceptedVersions 缓存为 `exact(0)|ACCEPT_VANILLA|ACCEPT_MISSING`，之后再设 1 只改 advertised，
  真实 Forge 客户端会在 Configuration 报 `mismatched mod channel list`/`rejected their server side version number`；
  raw 客户端不经过 Forge 通道协商，故 raw 测试发现不了）。`optional()` 使纯原版/其他加载器客户端
  可正常登录并在宽限期后收到聊天指引。payload body 为 `[messageType u8] || appFrame`，
  无额外 wrapper 或长度前缀，与 `protocol-vectors.json` 和同版本 Fabric/NeoForge 约定一致。
- **Mixin**：Forge 49.2.13 运行时自带 Mixin 0.8.5；`unilogin.mixins.json` 将
  `ServerLoginPacketListenerImplMixin` / `ServerGamePacketListenerImplMixin` /
  `ServerCommonPacketListenerImplMixin` / `PlayerListMixin` 放在 `"server"` 列表，
  将 `MinecraftMixin` / `MultiPlayerGameModeMixin` 放在 `"client"` 列表；客户端不会加载服务端
  Mixin（`ServerGamePacketListenerImpl` 在客户端已加载，避免 `MixinTargetAlreadyLoadedException`）。
  jar 通过 manifest `MixinConfigs` 加载，并在 `UniLoginMod` 构造函数中显式
  `Mixins.addConfiguration(...)`（幂等）。2026-12-25 新增的 server Mixin 目标使用
  official+SRG 双名（`remap=false`，SRG 由 1.20.4 TSRG 核对）：`placeNewPlayer` `m_11261_`、
  `shouldHandleMessage` `m_294638_`、`handleMovePlayer` `m_7185_`、`handleClientInformation` `m_9844_`、
  `handleTeleportToEntityPacket` `m_6936_`、`send` `m_141995_`/`m_295553_`；既有 Mixin 仍走 `unilogin.refmap.json`。
- **实体/世界 API**：`ResourceLocation` 使用 1.20.4 的 `new ResourceLocation(ns, path)`；
  共享出生点通过 `ServerLevel.getSharedSpawnPos()` + 高度图求安全 y；
  `ServerPlayer.teleportTo(ServerLevel, x, y, z, Set<RelativeMovement>, yaw, pitch)`。
- **Configuration 阶段**：1.20.4 客户端登录先经过 Configuration 阶段（`ping`/`pong` 等）。
  UniLogin 的频道与自定义载荷只在 Play 阶段收发（同 1.21.1 方案），不影响 1.20.2+ 的
  configuration 流程；纯原版/无 Mod 的 1.20.4 客户端可正常进入并走聊天命令路径。

## UX / 安全 retrofit（2026-12-25，task-90）

按 `main` 的 [docs/UX_STANDARD.md](docs/UX_STANDARD.md) 与 `docs/RETROFIT_CHECKLIST.md` 实现（不改协议/Schema/API 主契约）：

- **GUI（客户端可选）**：标题只显示表单名 Register / Login；每个密码框独立 20×20 眼睛图标按钮；Time left /
  Attempts left 位于输入框下、主按钮上；倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满），
  Attempts 仅 Login 表单显示服务端真实剩余次数；854×480（逻辑 427×240）自适应布局。**仅编译/策略单测，
  未真实 1.20.4 客户端截图验证**。
- **title + subtitle + actionbar**：默认 `display=title` 常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题；
  **subtitle 只放命令**（`/register <password> <confirm>` / `/login <password>`，10 语种无秒数）；**最小号标题 =
  actionbar（`ClientboundSetActionBarTextPacket`）** 每秒显示 `Time left: {seconds}s · Attempts left: {attempts}`
  （标签灰/数字金 bold/圆点深灰；zh_cn `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`）。Attempts 为服务端真实
  `remainingAttempts`（3→2→1，错密立即刷新）；`hello` 与无 ClientHello 的 vanilla 路径同样显示。认证成功/GUI/
  `/login gui`/切 chat/interval=0/踢出→`ClearTitles` + 空 actionbar；`/logout` 单条后重显 Login 三件套。
  迟到 ClientSettings 或 ClientHello `zh_cn` 刷新整组三件套（不改 deadline/attempts、不重复 guide）。
  `display=chat` 仍为 10s 单行 chat；`interval=0` 仅首次 guide。
- **默认 void + 硬冻结**：`protocol.isolationMode` 默认 **`void`**（缺失/非法→void+WARN；显式 `lockdown` 保留）。
  `unilogin:void` 纯 datapack JSON，SPECTATOR 固定点（每 UUID 512 格）；未认证期间移动完全冻结：服务端任意位置包
  立即回锚（1e-4，无 250ms 节流；tick 每 tick 再拉回），look-only 放行并同步锚点视角；客户端通过
  `MovementInputUpdateEvent`（KeyboardInput.tick 之后）与速度清零本地冻结；`/register`/`/login` 回原世界锚点与
  模式，`/logout` 重进 void，断线重连救援/兜底。
- **安全**：join 在 `PlayerList.placeNewPlayer` HEAD 提前建会话 + 出站 pre-void 过滤（0 overworld chunk/实体/位置）；
  锁定玩家 C2S 中央 allow-list（认证载荷/聊天命令/聊天/补全/Tab 设置/KeepAlive/TeleportAck/ChunkBatchAck），
  其余全部拒绝并回发方块/背包含 ghost 保护；原版 spectate 包显式拒绝；同 UUID/同名/大小写变体在创建玩家前拒绝
  （旧会话保留）；锁定期 player_info 仅自己、Team/Scoreboard/BossBar/他人聊天/Tab 隐藏，认证后完整恢复
  （Command BossBar 直接 add），`/logout` 主动清除；配置别名在服务端启动后补注册；所有踢出先 ClearTitles+空
  actionbar 再断开（`S2C_KICK` 应用帧仅发 ClientHello 客户端，vanilla 受本地化 disconnect）。
- 未验证项（真实客户端屏幕/本地冻结 `maxDev=0.00`、void 视觉、metadata 渲染、跨加载器互连、raw timeout、
  真实 TrueUUID/JDBC/代理等）如实列于 [docs/VERIFICATION.md](docs/VERIFICATION.md) §6。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.20.4-Forge.jar` 放入 Forge 1.20.4-49.2.13 服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击"Switch to chat commands"或输入 `/login gui` 在 GUI 与聊天模式间切换。
  GUI 不保存任何凭据；`config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；宽限到期后服务端发送本地化聊天指引与可点击按钮。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明与契约基线
- [docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md) — 项目级契约（版本、分支、产物）
- [docs/contracts/PROTOCOL.md](docs/contracts/PROTOCOL.md) + [protocol-vectors.json](docs/contracts/protocol-vectors.json) — 线缆协议与测试向量
- [docs/contracts/RUNTIME.md](docs/contracts/RUNTIME.md) — 配置默认值、命令/权限、保护、审计、i18n
- [docs/contracts/SCHEMA.md](docs/contracts/SCHEMA.md) — 数据库 DDL、事务与恢复语义
- [docs/contracts/API.md](docs/contracts/API.md) — 公共 Java API 与事件
- [docs/contracts/I18N_KEYS.md](docs/contracts/I18N_KEYS.md) — 10 语种键表与渲染规则
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — 试玩反馈后的统一体验标准（增补，不改变主契约）
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 本分支真实验证记录、命令、证据与未验证项

## 安全边界

- 协议信封保护 GUI 提交的凭据不被被动窃听/重放/篡改；**不防御主动 MITM**（v1 不认证服务端
  公钥，需要外层 TLS/可信网络）。
- 聊天命令路径（`/login <密码>`）是原版明文命令，依赖服务端日志脱敏与传输层（如有）保护；
  不得宣称其防窃听。推荐使用 GUI 路径。
- 服务器存储故障时 **Fail-Closed**：未认证玩家保持锁定或被拒绝，绝不放行。
- 本项目仅借鉴其他登录方案的公开行为与架构，不复制受限源码，详见 `docs/contracts/RUNTIME.md` §13。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。
