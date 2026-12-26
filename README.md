# UniLogin — 1.21.1 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.21.1-Forge`（orphan 独立分支，无共同历史）。同 MC 版本 `1.21.1` 的
Forge / Fabric / NeoForge 三个加载器共享同一套 Protocol 1 线上字节、`schemaVersion=1`
数据库与 API 语义，可互连/共库（需实机/自动测试证据，见 `docs/VERIFICATION.md`）。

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
| Minecraft / 加载器 | 1.21.1 / Forge 52.1.22（Java 21，class major 65） |
| 构建工具链 | Gradle 9.3.1 wrapper + ForgeGradle 7（`[7.0.3,8)`）+ official 1.21.1 mappings |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.21.1-Forge.jar` |

## 构建

需要 JDK 21（ForgeGradle 7 通过 Gradle 9.3.1 wrapper 运行；`java.toolchain.languageVersion = 21`）。
首次构建会下载 Minecraft 1.21.1 / Forge 52.1.22 依赖、反编译并编译，耗时数分钟；之后可增量构建。
如果机器上配置了不可用的 HTTP 代理，可用 `-Dhttp.nonProxyHosts=* -Dhttps.nonProxyHosts=*`
或清除 `~/.gradle/gradle.properties` 中的代理设置后直连官方公开仓库。

```bash
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.21.1-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n……）
./gradlew runServer            # 开发环境专用服务端（可选）
./gradlew runClient            # 开发环境客户端（可选）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.21.1-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（sqlite-jdbc 不 relocate 以保留 JNI 原生加载）。
服务端与客户端安装的是同一个 jar；Dedicated Server 不加载客户端类（`DistExecutor` 门控）。
jar 不包含 `net/minecraft/**` 或 Forge 类。

当前基线（task-93 + task-122 + **task-184 ChannelBuilder 顺序 / 主动 AuthResult 接受修复** 后）：`./gradlew clean build` 通过 **47** 个自动化测试（13 个测试类）；
最终产物 `UniLogin-1.0.0-1.21.1-Forge.jar`（21,643,638 B，SHA-256 `12ACB334…`，Java 21 / major 65；task-184）。
最终 jar 真实 Forge 1.21.1-52.1.22 生产服 raw 实测：**有状态元数据探针 8/8**（初始 locked 无 meta→auth 恢复
Team/Scoreboard/BossBar→logout 主动 remove/reset/clear→locked 改分/改色无新包→login 恢复最新 score 9/blue→二次
logout/login）；task-85 回归：security primary **31/31**、command **26/26**、fail3 **8/8**、full **23/23**、
hardening 22/22（同名/大小写变体旧会话保留）；task-85 的显式 lockdown 6/6、迟到 locale 3/3、别名 3/3、timeout 4/4
在 task-85 jar 上通过（本轮 ForgeBridge 信息路径变更未影响其代码，未重跑）——详见
[docs/VERIFICATION.md](docs/VERIFICATION.md) **§9**（§8 为 task-85 历史记录）。

> task-64 安全修复：聊天命令 `/login` 连续第 3 次错密此前因通用 terminal 分支提前 `closeSession`
> 而不发 KICK/不断开；现于 terminal 分支前处理 `ERR_INVALID_PASSWORD && remainingAttempts==0`，
> 清 title/离 void → KICK 25 `ERR_TOO_MANY_ATTEMPTS` → 断开本地化提示；前 2 次仍 3→2→1 + 轮换
> Challenge，封禁 KICK 23/24 与 GUI 协议路径不变。

## UX 标准（2026-12-25 最新统一标准；`docs/UX_STANDARD.md` 原样副本）

按 `main` 的 [docs/UX_STANDARD.md](docs/UX_STANDARD.md) 实现（不改协议/Schema/API 主契约）：

- **GUI**：标题只显示表单名 Register / Login；每个密码框独立 20×20 眼睛图标按钮；Time left / Attempts left
  位于输入框下、主按钮上；倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满），Attempts 仅
  Login 表单显示服务端真实剩余次数；854×480（逻辑 427×240）自适应布局。
- **聊天与提醒**：首次 guide 仅 1 条短消息；周期提醒默认每 10s（`protocol.chatReminderIntervalSeconds`），
  `protocol.chatReminderDisplay` 默认 `title` —— 常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题 + **仅命令提示**
  的 subtitle（不再含秒数）+ **快捷栏上方 actionbar**（最小号标题）`Time left: Ns · Attempts left: N`：每秒只重发
  actionbar（不重置 title fade），Attempts 为服务端真实 `remainingAttempts`（Register/Login 均显示，3→2→1，
  错误后下一 tick 即时刷新）；迟到 `ClientSettings` 改语言立即整组重发 title+subtitle+actionbar（10 语种 167 键，
  no-hello/无 Mod 同样生效）；认证/GUI/切 chat/interval=0/踢出/`/logout` 均清空或重显。`chat` 为每 10s 单行短提醒；
  `0` 仅首次 guide。`/logout` 单条（GUI 模式直接重开 GUI 不叠加聊天行；兼容 CHAT 客户端带可点击 `[Window login]`）；
  认证成功一行绿色确认。
- **未登录保护**：客户端本地交互锁 + 弹窗守卫（`MinecraftMixin` / `MultiPlayerGameModeMixin`），服务端取消
  交互/破坏/放置后回发真实方块与背包（ghost 保护）；登录阶段拒绝同 UUID/同名/大小写变体新连接（旧会话
  不被踢），未登录 Tab 补全直接丢弃、认证后正常。
- **隔离模式（默认 void）**：`protocol.isolationMode` 默认 **`void`**（显式 `lockdown` 保留；缺失/非法→void+WARN）。
  未认证玩家切 SPECTATOR 进入 **仅 datapack JSON 定义**的 `unilogin:void`（每 UUID 512 格分散）并**完全冻结**：
  服务端位置包即时（1e-4）回锚 + 每 tick 强制拉回 + look-only 允许且保视角；客户端 Mod 通过
  `MovementInputUpdateEvent` 在 Forge `Input.tick` 之后、`travel` 之前清零全部移动输入（WASD/空格/潜行/飞行），
  tick 内清零速度/fall/sprint；未装 Mod 由服务端拉回。`/register` 回原锚点/原游戏模式并可动；`/logout` 重进 void
  冻结；重连/崩溃遗留 void 兜底回 overworld。与 `safeSpawn`/`inventoryBackup` 同时启用时回退 lockdown+WARN。
- **安全（task-76/81/82/85）**：锁定玩家 C2S 最小 allow-list（auth payload、聊天命令/聊天、KeepAlive、
  TeleportConfirm、ClientSettings、Tab 守卫、chunk-batch ack）；`ServerboundTeleportToEntityPacket`（vanilla
  spectate P0）及 41 个移动/交互/创造/查询/配方/命令方块/结构/载具等处理器在 HEAD 拒绝。join→void 前过滤
  52 类世界数据包并在 `PlayerList.placeNewPlayer` HEAD 提前建会话（含 inline storage-completion 延迟修复）：
  raw 实测进入 void 前 **0 overworld chunk / 0 spawn_entity / 0 position**，spectate 单发+30 连发 **0 泄漏**。
  锁定期间其他玩家信息隐藏：`player_info` 仅自己、Team/Scoreboard/BossBar/其他聊天/Tab 头/进出服消息丢弃并
  缓存，认证后整组重放+完整玩家列表，`/logout` 再把其他玩家从 Tab 移除并重新过滤；自定义配别名启动后注册。
- **logout 主动清除（task-93，对齐 Fabric task-91）**：`/logout` 重锁在 hide others 后，于 `listSyncBypass` 内主动发送
  **team remove、每个 objective 的 `ClientboundResetScorePacket`+objective remove、全部 19 DisplaySlot 置空、
  对该玩家可见命令 BossBar remove（不改 server viewers/scoreboard 状态）**；清除包不被锁定过滤器吞掉/缓冲；锁定
  期间新 meta 更新继续过滤/缓冲；认证成功 `onAuthInfoResync` 除重放缓冲+玩家列表外，**全量重发当前
  Team/Scoreboard(startTracking+19 display slot)/可见 BossBar 状态**；显式 lockdown 下 hide/clear no-op。
  二次 logout/login 反复成立（raw 8/8）。
- **task-122 事件取消审计/hotfix**：`LivingChangeTargetEvent` 为 `@Cancelable`（`LivingSetAttackTargetEvent` 不存在）；`cancel()` 先判 `isCancelable()`；非可取消 `PlayerContainerEvent.Open`/`PlayerSleepInBedEvent` 走 closeContainer/resync 与 BedSleepingProblem；锁定转换清已有 `Mob.target`/`lastHurtByMob`，认证恢复 targeting；raw **monster-safety 11/11 PASS**（显式 lockdown、默认 difficulty），primary 31/31、raw93 8/8 回归；详表见 `docs/VERIFICATION.md` **§10**。
- 未验证项（真实客户端 GUI/actionbar 渲染与本地输入锁、跨加载器本轮互连、logout 清除包是否在真实客户端画面
  完全消失、真实客户端空点击/怪物场景未实测等）如实列于 [docs/VERIFICATION.md](docs/VERIFICATION.md) §10.4（历史 §9.5）。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.21.1-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击"切换为聊天框命令登录"或输入 `/login gui` 在 GUI 与聊天模式间切换。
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


> **task-184（2026-12-26）**：修复 P0 ChannelBuilder 顺序（`.networkProtocolVersion(Protocol.VERSION).optional()`）与 P1 chat 命令主动 OK AuthResult 被拒；新增 `NetworkChannelOrderTest`+`ChatAuthResultAcceptanceTest`（39→44 tests）；clean build jar SHA-256 `12ACB33467537DC13BAE5B1AC8240ACEDE7B29B8AAD91677BBA7FDEAC5DF8C64`（21643638 B）。真实 Forge 专服 raw 回归通过（raw69 28/28、meta、full 23/23、command main 26/26、fail3 8/8）；**真实 Forge 客户端本轮 UNVERIFIED**。详见 docs/VERIFICATION.md §11。

## task-198 MoveGuard A（历史；jar 已被 task-205 覆盖）

- sec-auditor task-194 A：`handleMovePlayer` HEAD 注入在 vanilla `ensureRunningOnSameThread` 前运行于 Netty 线程；旧 guard 的 `snap()→connection.teleport()` 与 server 线程 relock teleport 竞争 `++awaitingTeleport`，可致重复 position id → 客户端 `Invalid move player packet received`。
- 修复：新增 `core/isolation/MoveGuardPolicy`（`decide(locked,onServerThread)=PASS/DEFER_TO_SERVER_THREAD/HANDLE_NOW`）；`ForgeIsolationGuard.handleLockedMove` 入口按 `player.getServer().isSameThread()` 门控：**Netty 线程只 return（不 cancel/不 teleport/不改 yaw/pitch/delta/onGround/anchor）**，vanilla ensureRunningOnSameThread 重派 server 线程后才 cancel+snap；look-only 交 vanilla。
- **当前最终 clean build**：47 tests（13 类，新增 `MoveGuardPolicyTest` 3）；jar 21,645,582 B，SHA-256 `16840fe58a10cc9841e6e914bdf5669a742e5b8ceb48a12b1efc1c7f8c19b596`（JDK21 / Gradle 9.3.1，55s）。raw 关键回归：raw93 有状态元数据 **8/8**、raw69 **28/28**、full **23/23**、command main **26/26**。真客户端 moved+relock UNVERIFIED（task-192 修复前 main PASS；本支仅静态+单测+raw）。 详见 VERIFICATION §12。

## task-205 1.21.1-Forge meta 恢复重复 ADD 修复（当前最终）

- legacy-client task-200 P1：锁定期间 team/objective/sidebar/bossbar 在 chat `/register` 认证成功瞬间重复 create → `already exists` / Network Protocol Error 断线。根因：1.21.1 独有 locked-info capture/replay 队列把 metadata 也缓冲重放，随后 `resyncMetadataAfterAuth` 再发一次 create/add。
- 修复：新增 `core/isolation/MetadataRestorePolicy`（metadata 不缓冲 replay；restore=CLEAR_EXISTING→SEND_CURRENT_STATE）；`ForgeLockedPacketFilter.isLockedMetadataPacket`；`ServerCommonPacketListenerImplMixin` metadata 不 capture；`onAuthInfoResync` 跳过 buffered metadata；`resyncMetadataAfterAuth` 开头 `clearMetadataForLocked(p)` 先清客户端已有对象再发当前状态（幂等）。新增 `MetadataRestorePolicyTest` 3 tests（含源码静态顺序 pin）→ **50 tests（14 类）**。
- **当前最终 clean build**：jar **21,646,964 B**，SHA-256 `001df916de2c3219fff8e3eaa102bfa818a35d52509388353dc5b4eeef8107e7`（`1m5s`）。raw 关键：raw93 8/8、raw69 28/28、full 23/23、command 26/26。真客户端：**meta 15/15**（join 后 RCON）、**metapre 15/15**（join 前预置）、**gui 4/4**（regex→logout→`/login gui` 打开 UniLoginScreen）全 PASS，无 `already exists`/断线。
- 同源静态风险：1.18.2/1.19.4/1.20.1-Forge 有同款 captureInfo+resync 无 pre-clear（已报 lead/impl-1212-forge，未改）；1.20.2/1.20.4/1.20.6 无 metadata buffer；join-time 预置 1.20.2/1.20.6 未测。详见 VERIFICATION §13。
