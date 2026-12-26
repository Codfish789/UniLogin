# UniLogin — 1.20.2 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.20.2-Forge`（orphan 独立分支，无共同历史）。与同 MC 版本 `1.20.2` 的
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
| Minecraft / 加载器 | 1.20.2 / Forge 48.1.0（Java 17，class major 61） |
| 构建工具链 | Gradle 8.8 wrapper + ForgeGradle 6.0.54（`[6.0.16,6.2)`）+ official 1.20.2 mappings |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.20.2-Forge.jar` |

## 构建

需要 JDK 17（Gradle 8.8 wrapper 运行于 JDK 17；`java.toolchain.languageVersion = 17`，`options.release = 17`）。
首次构建会下载 Minecraft 1.20.2 / Forge 48.1.0 userdev 依赖、反编译并映射，耗时数分钟；之后可增量构建。
若机器需要代理，请在 `~/.gradle/gradle.properties` 配置 `systemProp.http(s).proxyHost/Port`；仓库均为官方公开源。

```bash
export JAVA_HOME="C:/Program Files/Java/jdk-17.0.20.1"   # Windows Git Bash / PowerShell: $env:JAVA_HOME=...
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.20.2-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 47 个自动化测试（+ ChatAuthResultAcceptanceTest 4 / NetworkChannelOrderTest 1）
./gradlew runServer            # 开发环境专用服务端（可选）
./gradlew runClient            # 开发环境客户端（可选）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.20.2-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（sqlite-jdbc 不 relocate 以保留 JNI 原生加载）。
服务端与客户端安装的是同一个 jar；Dedicated Server 不加载客户端类（`DistExecutor` 门控）。
jar 不包含 `net/minecraft/**` 或 Forge 类。

**工具链说明**：本分支使用 **Gradle 8.8 wrapper + ForgeGradle 6.0.54 + JDK 17**（`java.toolchain 17` / `release 17`）；
2026-12-25/26 实测 Forge 1.20.2-48.1.0 的 setup、compile、39 tests、shadow/reobf 与真实专用服务端启动全部通过
（未用 Gradle 8.1.1 对 1.20.2 单独验收）。

当前基线（**2026-12-26 task-116 + task-122 最终 `clean build`**）：**44 个自动化测试（13 个测试类）全部通过（task-184 后）**；
产物 `UniLogin-1.0.0-1.20.2-Forge.jar`（字节数/SHA-256 见 [docs/VERIFICATION.md](docs/VERIFICATION.md) 文首与 §1，
与证据目录 `docs/evidence/` 的最终 jar 快照一致）。
真实 Forge 1.20.2-48.1.0 专用服务端 + 1.20.2(raw 764) 客户端上（最终 jar）：raw 协议 full **23/23**、
无客户端命令 **26/26**、**fail3 8/8**（第 3 次聊天错密 KICK25 + 断开）、**timeout 4/4**（KICK26 + 断开）、
**raw89-ux 30/30**（默认 void、actionbar 每秒递减+真实 Attempts 3→2→1、立即回拉/look-only、无 hello、register/logout/重连）、
**raw89-i18n 11/11**（zh/迟到 ClientSettings/ClientHello）、**raw89-sec 15/15**（join 0 泄漏、spectate 拒绝、同名顶号、
player_info 仅自己）、**raw89-meta 状态**：`raw91` **7/7**（Team/Scoreboard/BossBar 隐藏+认证恢复+logout 主动清除+
再登录恢复+二次 logout 清除）+ `raw82` **8/8**（player_info/Tab/聊天隐藏）、**raw89-alias 6/6**、
**raw89-lockdown 9/9**（显式 lockdown 回归）、`display=chat` **13/13**、`interval=0` **3/3**、`raw69-zh` **27/27**、
`raw73` **16/16**、`raw76` **17/17**、`raw81` **16/16**、**monster-safety 11/11**（task-122：默认 difficulty 僵尸在
lockdown 下/锁定前后/认证后 targeting 与清目标、无崩溃）。证据见 `docs/evidence/` 与
[docs/VERIFICATION.md](docs/VERIFICATION.md)。
**未验证**：真实 Minecraft 1.20.2 客户端 GUI / 客户端本地移动冻结 `maxDev=0.00` / void 视觉截图 / 真实客户端
metadata 渲染与清除画面、跨加载器实机互连、真实 TrueUUID/MySQL/MariaDB/PostgreSQL/代理链路——详见
[docs/VERIFICATION.md](docs/VERIFICATION.md) §6。

## 1.20.2 / Forge 48 适配要点

- **网络**：1.20.2+ 的 Forge 48 使用新的 `net.minecraftforge.network.ChannelBuilder` /
  `EventNetworkChannel` / `net.minecraftforge.event.network.CustomPayloadEvent`（与 1.20.1 的
  `SimpleChannel` 不同）。`unilogin:auth` 通过 `ChannelBuilder.named(...).optional()
  .networkProtocolVersion(1).eventNetworkChannel()` 注册；`optional()` 使纯原版/其他加载器客户端
  可正常登录并在宽限期后收到聊天指引。payload body 为 `[messageType u8] || appFrame`，
  无额外 wrapper 或长度前缀，与 `protocol-vectors.json` 和同版本 Fabric/NeoForge 约定一致。
- **Mixin**：Forge 48.1.0 运行时自带 Mixin 0.8.5；`unilogin.mixins.json` 将
  `ServerLoginPacketListenerImplMixin` / `ServerGamePacketListenerImplMixin` /
  `ServerCommonPacketListenerImplMixin` / `PlayerListMixin` 放在 `"server"` 列表，
  将 `MinecraftMixin` / `MultiPlayerGameModeMixin` 放在 `"client"` 列表；客户端不会加载服务端
  Mixin（`ServerGamePacketListenerImpl` 在客户端已加载，避免 `MixinTargetAlreadyLoadedException`）。
  jar 通过 manifest `MixinConfigs` 加载，并在 `UniLoginMod` 构造函数中显式
  `Mixins.addConfiguration(...)`（幂等）。2026-12-25 新增的 server Mixin 目标使用
  official+SRG 双名（`remap=false`，SRG 由 1.20.2 TSRG 核对）：`placeNewPlayer` `m_11261_`、
  `shouldHandleMessage` `m_294638_`、`handleMovePlayer` `m_7185_`、`handleClientInformation` `m_9844_`、
  `handleTeleportToEntityPacket` `m_6936_`、`send` `m_141995_`/`m_295553_`；既有 Mixin 仍走 `unilogin.refmap.json`。
- **实体/世界 API**：`ResourceLocation` 使用 1.20.2 的 `new ResourceLocation(ns, path)`；
  共享出生点通过 `ServerLevel.getSharedSpawnPos()` + 高度图求安全 y；
  `ServerPlayer.teleportTo(ServerLevel, x, y, z, Set<RelativeMovement>, yaw, pitch)`。
- **Configuration 阶段**：1.20.2 客户端登录先经过 Configuration 阶段（`ping`/`pong` 等）。
  UniLogin 的频道与自定义载荷只在 Play 阶段收发（同 1.21.1 方案），不影响 1.20.2+ 的
  configuration 流程；纯原版/无 Mod 的 1.20.2 客户端可正常进入并走聊天命令路径。

## UX / 安全 retrofit（2026-12-25，task-116）

按 `main` 的 [docs/UX_STANDARD.md](docs/UX_STANDARD.md) 与 `docs/RETROFIT_CHECKLIST.md` 实现（不改协议/Schema/API 主契约）：

- **GUI（客户端可选）**：标题只显示表单名 Register / Login；每个密码框独立 20×20 眼睛图标按钮；Time left /
  Attempts left 位于输入框下、主按钮上；倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满），
  Attempts 仅 Login 表单显示服务端真实剩余次数；854×480（逻辑 427×240）自适应布局。**仅编译/策略单测，
  未真实 1.20.2 客户端截图验证**。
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
  actionbar 再断开；第 3 次聊天错密先发 `S2C_KICK(25)`，`/login` 超时发 `S2C_KICK(26)`，随后发送本地化
  disconnect（无 ClientHello 的纯原版客户端同样收到 KICK 应用帧 + 本地化断开）。
- **task-122 事件取消安全**：审计全部 `setCanceled(true)`/`cancel(event)`：`LivingChangeTargetEvent`（非 1.8.9 的
  `LivingSetAttackTargetEvent`，后者在 Forge 47/48/52 已不存在）为 `@Cancelable`；`PlayerContainerEvent.Open` /
  `PlayerSleepInBedEvent` / `PlayerInteractEvent.RightClickEmpty/LeftClickEmpty` 不可取消，改用
  `closeContainer()+resync`、`setResult(OTHER_PROBLEM)` 或跳过（绝不调用 setCanceled）；锁定转换时清除已有
  `Mob.target`/`lastHurtByMob`，认证后恢复正常 targeting；`monster-safety` raw 11/11 实证不崩、不选中、目标清除与恢复。
- 未验证项（真实客户端屏幕/本地冻结 `maxDev=0.00`、void 视觉、metadata 渲染、跨加载器互连、raw timeout、
  真实 TrueUUID/JDBC/代理等）如实列于 [docs/VERIFICATION.md](docs/VERIFICATION.md) §6。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.20.2-Forge.jar` 放入 Forge 1.20.2-48.1.0 服务端 `mods/`，启动一次生成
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


> **task-184（2026-12-26）**：修复 P0 ChannelBuilder 顺序（`.networkProtocolVersion(Protocol.VERSION).optional()`）与 P1 chat 命令主动 OK AuthResult 被拒；新增 `NetworkChannelOrderTest`+`ChatAuthResultAcceptanceTest`（39→44 tests）；clean build jar SHA-256 `B2BD2182A310E568665D06011FC7D48350DE6F81C180AA620223BA67CBDF9C30`（21645258 B）。真实 Forge 专服 raw 回归通过（raw69 28/28、meta、full 23/23、command main 26/26、fail3 8/8）；**真实 Forge 客户端本轮 UNVERIFIED**。详见 docs/VERIFICATION.md §7。

## task-198 MoveGuard A（初次提交；gate 误置，已由 task-203 更正）

- sec-auditor task-194 A：`handleMovePlayer` HEAD 注入在 vanilla `ensureRunningOnSameThread` 前运行于 Netty 线程；旧 guard 的 `snap()→connection.teleport()` 与 server 线程 relock teleport 竞争 `++awaitingTeleport`，可致重复 position id → 客户端 `Invalid move player packet received`。
- 修复：新增 `core/isolation/MoveGuardPolicy`（`decide(locked,onServerThread)=PASS/DEFER_TO_SERVER_THREAD/HANDLE_NOW`）；`ForgeIsolationGuard.handleLockedMove` 入口按 `player.getServer().isSameThread()` 门控：**Netty 线程只 return（不 cancel/不 teleport/不改 yaw/pitch/delta/onGround/anchor）**，vanilla ensureRunningOnSameThread 重派 server 线程后才 cancel+snap；look-only 交 vanilla。
- **当前最终 clean build**：47 tests（14 类，新增 `MoveGuardPolicyTest` 3）；jar 21,647,130 B，SHA-256 `503724cb83731bba552d23774466950b810db3c94e248ba7e09aeaf900e79b73`（JDK17 / Gradle 8.8，1m41s）。raw 关键回归：raw69 **28/28**、raw91 meta **7/7**、full **23/23**、command main **26/26**。真客户端 moved+并发 relock（`moveguard`）12/12 PASS（moved=9.253）+ post-fix main 44/44 PASS。 详见 VERIFICATION §8。

## task-203 MoveGuard A 返工（task-203；后由 task-216 加 meta pre-clear）

- sec-auditor 复核：task-198 的 gate 误落在 `shouldDropOutbound`，`handleLockedMove` 仍无 isSameThread（A 仍 OPEN；moveguard 12/12 不能清）。已把 gate 移入 `handleLockedMove` 开头（`rm` 后、`rm.isLocked`/yaw/onLookPacket/setYRot/setXRot/movedBeyond/snap/teleport 之前）：`onServerThread=player.getServer()!=null && player.getServer().isSameThread(); if (MoveGuardPolicy.decide(rm.isLocked(id),onServerThread)!=HANDLE_NOW) return false;`；`shouldDropOutbound` 还原。静态顺序测试 `gateIsInHandleLockedMoveBeforeAnyStateChangeAndNotOnlyInOutboundFilter` 读源码 pin（`shouldDropOutbound` 无 gate；`handleLockedMove` gate 在 onLookPacket/setYRot/setXRot/snap/teleport/movedBeyond/hasPosition 前）。
- **当前最终 clean build**：**48 tests（14 类）**；jar **21,647,132 B**，SHA-256 `70948fbc935567027960b1a8b49d87e75413d6e16bba336a6f13bba5cd9dc4c5`。raw 关键回归：raw69 **28/28**、raw91 meta **7/7**、full **23/23**、command main **26/26** 全 PASS；真客户端（新 jar）**moveguard 12/12 + main 44/44 PASS**（1.20.6 最终 W moved=2.372，server moved-too-quickly=5；1.20.2 moved=2.372）。1.21.1 未改（其 gate 正确）。详见 VERIFICATION §8 的 task-203 更正。

## task-216 join-time 预置 meta pre-clear 兜底（当前最终）

- 背景：本支无 INFO_BUFFER metadata capture，认证 `metadataRestore` 仅一次 create；但 join 前预置 team/objective/sidebar/bossbar 未真客户端覆盖。按 task-205 同思路加幂等兜底：`metadataRestore` 开头新增同步 `clearClientMetadata(p)`（仅 remove 客户端已有 team/objective/score/display/bossbar；不动 player list/Tab/server 状态）再发当前状态；`metadataClear`（logout 清 player list+Tab+metadata）保持原样。
- `MetadataRestoreOrderTest` 2 tests（源码静态序 pin：clear 在 create/ADD 前；helper metadata-only；logout clear 行为保留）→ **50 tests（15 类）**。clean build 1m32s；jar **21,647,663 B / `75c4d4c535a0b9cb46e55e3d70ee13e3084cc3025dcb6d8044a76b60c870f5c6`**。
- 真客户端（新 jar，fresh）：**metapre 15/15 + meta 15/15 + main 44/44 PASS**；raw 关键 raw69 **28/28**、raw91 meta **7/7**、full **23/23**、command main **26/26**。1.20.4-Forge 静态同源 gap 已报 lead+impl-1204-forge。详见 VERIFICATION §8 task-216。
