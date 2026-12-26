# UniLogin — 1.20.1 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.20.1-Forge`（orphan 独立分支，无共同历史）。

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
| Minecraft / 加载器 | 1.20.1 / Forge 47.4.32（Java 17，class major 61） |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.20.1-Forge.jar` |

## 构建

需要 JDK 17（构建通过 Gradle 8.1.1 wrapper、ForgeGradle 6.x、Forge 47.4.32 与 official 1.20.1 映射）。
首次构建会下载 Minecraft/Forge 依赖，耗时数分钟；之后可增量构建。

```bash
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.20.1-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n……）
./gradlew runServer            # 开发环境专用服务端（可选）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.20.1-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar。服务端与客户端安装的是同一个 jar。

当前基线（**2026-12-27 vanilla UI 风格 v2 pilot** 后）：`./gradlew clean build --no-daemon` 通过 **87** 个自动化测试
（21 个测试类）；最终产物 `UniLogin-1.0.0-1.20.1-Forge.jar`（21,651,468 B，SHA-256 `792A62F429AD602DADEBD20D9320485F43A18493B84E0D75824DB9EE08468B62`，
Java 17 / major 61）。真实 Forge 1.20.1-47.4.32 服务端最终 jar raw：**有状态元数据探针 7/7**（初始 locked 无 meta→auth 恢复 Team/Scoreboard/BossBar→logout 主动 clear→locked 改分/改色无新包→login 恢复最新值→二次 logout/login）+ security primary 29/29 + full 23/23 + command 26/26 + fail3 8/8；task-78 的默认 void/nohello/actionbar/i18n/zh/迟到 ClientSettings、移动硬冻结、spectate 0 泄漏、join 0 overworld chunk/entity/position、register 回原位、logout 重进、显式 lockdown 回归等证据与未验证项见 [docs/VERIFICATION.md](docs/VERIFICATION.md) **§14**（§13 为 task-78 历史）。
历史任务证据：§11（UX 移植）、§12（task-64 第 3 次错密 KICK 25，保留 8/8 与 command 26/26 复跑）；**§20 为 2026-12-27 vanilla UI v2 pilot 当前最终状态**（`d022b0a3`，90 tests，jar `792A62F4…`）。

> task-64 安全修复：聊天命令 `/login` 连续第 3 次错密此前因通用 terminal 分支提前 `closeSession`
> 而不发 KICK/不断开；现于 terminal 分支前处理 `ERR_INVALID_PASSWORD && remainingAttempts==0`，
> 清 title/离 void → KICK 25 `ERR_TOO_MANY_ATTEMPTS` → 断开本地化提示；前 2 次仍 3→2→1 + 轮换
> Challenge，封禁 KICK 23/24 与 GUI 协议路径不变。

## UX 标准（2026-12-25 最新统一标准，`docs/UX_STANDARD.md` 原样副本）

在不改变 Protocol 1 线上字节、Schema 1、API 1.0.0 的前提下，按 main 增补标准实现：

- **配置**：`protocol.chatReminderDisplay`（默认 `title`，可 `chat`）、`protocol.isolationMode`（默认
  **`void`**，显式 `lockdown` 保留旧模式；非法值回退 `void` + WARN）、
  `protocol.chatReminderIntervalSeconds` 默认 10（0 仅首次 guide）；生成配置并支持 `/unilogin reload` 热重载。
- **GUI**：标题只显示表单名 Register / Login / Set Password；每个密码框独立 20×20 眼睛图标按钮；Time left
  与 Attempts left 位于输入框下、主按钮上；倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满）；
  Attempts 仅 LOGIN 表单显示真实剩余次数；854×480（逻辑 427×240）自适应布局。
- **聊天/提醒**：首次 guide 仅 1 条短消息（REGISTER 表单不再提示 `/login`）；默认每 10s 的 title 模式为
  常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题 + **仅命令提示**的 subtitle（不再含秒数）+ **快捷栏上方
  actionbar**（最小号标题）`Time left: Ns · Attempts left: N`：每秒只重发 actionbar（不重置 title fade），
  Attempts 用服务端真实 `remainingAttempts`（3→2→1，Register/Login 均显示，错误后下一 tick 即时刷新）。
  迟到 ClientSettings 改语言立即整组重发 title+subtitle+actionbar（zh_cn 等 10 语种，167 键）；no-hello/无 Mod
  同样收到；认证/GUI/切 chat/interval=0/踢出/`/logout` 均按标准清空或重显。`chat` 模式每 10s 单行短提醒；
  `0` 仅首次 guide。
- **未登录保护**：客户端本地交互锁 + 弹窗守卫（Mixin），服务端取消交互/破坏/放置后回发真实方块与背包
  （ghost 保护）；登录阶段拒绝同 UUID/同名/大小写变体的新连接（旧会话不被踢）；未登录 Tab 补全直接丢弃。
- **隔离（默认 void）**：未登录/未注册玩家切 SPECTATOR 送入仅 datapack JSON 定义的空维度 `unilogin:void`
  （每 UUID 512 格分散），位置**完全冻结**：服务端位置包即时（1e-4）回锚、每 tick 强制拉回、look-only 可转且
  不丢视角；客户端 Mod 本地清空 WASD/跳跃/潜行/飞行输入与速度；vanilla/无 Mod 同样被服务端拉回。
  `/register`/`/login` 回原位原游戏模式并可正常移动；`/logout` 重进 void 固定；重连/崩溃兜底回 overworld。
  与 `safeSpawn`/`inventoryBackup` 同时启用时回退 lockdown+WARN；显式 `lockdown` 保留（可见世界、冻结）。
- **安全（task-78）**：锁定玩家 C2S 最小 allow-list（认证 custom payload、聊天命令/聊天、KeepAlive、
  TeleportConfirm、ClientSettings、Tab 守卫）；**spectate/teleport-to-entity、全部移动/交互/容器/创造/查询/
  配方/告示牌/命令方块/结构/拼图/载具/进阶/资源包/pong 等包在 HEAD 拒绝**（`ServerboundTeleportToEntityPacket`
P0 已拦）。join→void 前对锁定玩家过滤世界数据/实体/位置 S2C 并在 `PlayerList.placeNewPlayer` HEAD 提前建会话：
  raw 实测进入 void 前 **0 overworld chunk / 0 entity / 0 position**；spectate 单发+30 连发 **0 泄漏**。
- **信息隐藏 + logout 主动清除（task-93，对齐 Fabric task-91）**：锁定 void 期间其他玩家 `player_info` 仅自己，
  Team/Scoreboard(sidebar)/BossBar/其他聊天/Tab 头/join-leave 系统消息丢弃并缓存，认证后缓冲重放+完整玩家
  列表+**当前服务器 Team/Scoreboard/BossBar 全量 resync**；`/logout` 重锁时除把其他玩家移出 Tab 外，**主动发**
  team remove、每个 objective 的 score remove(`ClientboundSetScorePacket(Method.REMOVE)`) + objective remove、
  0..18 全部 display slot 置空、对玩家可见的命令 BossBar remove（不改 server viewers/scoreboard 状态），
  清除/remove 包走 `listSyncBypass` 放行且不入缓冲；初始 locked 仍无 meta；二次 logout/login 反复成立。
  显式 lockdown 下 hide/clear 为 no-op（锁定信息过滤仅 void 模式生效）。
- 真实 Forge 客户端 GUI/ghost/弹窗与 logout 后客户端画面实际清除效果仍未实测（raw 仅证明清除包/模型事件），详细未验项见 `docs/VERIFICATION.md` §14.5。
- **task-122 事件取消审计/hotfix**：`LivingChangeTargetEvent` 在 Forge 47 为 `@Cancelable`（`LivingSetAttackTargetEvent` 不存在，与 1.8.9 P0 无关）；`cancel(event)` 先判 `isCancelable()`；`PlayerContainerEvent.Open`/`PlayerSleepInBedEvent`/空点击事件不可取消，走 `closeContainer`+resync / `BedSleepingProblem` / skip；**1.20.1 客户端 `ClientEvents` 曾直接对 `PlayerInteractEvent` 基类 `setCanceled(true)`（空点击子类不可取消可崩客户端），已 hotfix 为仅取消可取消子类+UOE 保护**。锁定转换清已有 `Mob.target`/`lastHurtByMob`，认证后恢复 targeting；raw **monster-safety 11/11 PASS**（显式 lockdown、默认 difficulty），security primary 29/29、raw93 7/7 回归；详见 `docs/VERIFICATION.md` **§15**。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.20.1-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击"切换为聊天框命令登录"或输入 `/login gui` 在 GUI 与聊天模式间切换。
  GUI 不保存任何凭据；`config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；2 秒宽限后服务端发送本地化聊天指引与可点击按钮。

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
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 本分支真实验证记录、命令、证据与未验证项（§15 为 task-122 当前最终状态；§14 为 task-93 历史）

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

## task-179 更新（2026-12-26）

- 修复 `ProtocolCodec.parseAuthResult` 对契约 §3.4 chat 命令主动 OK（action=0/requestId=0/authMethod 1..4）的过度校验：
  放行 proactive OK，GUI request-based 语义不变，其它非法形状仍拒；新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- 当前 clean build：20 classes / **80 tests**；jar `UniLogin-1.0.0-1.20.1-Forge.jar` SHA-256 `296920EA08BE751BE90A8C52BC23C96670277F50A9240E108AE35972047E9D19`。
- raw：cross-e2e full 23/23 PASS；command main 26/26 PASS；`impl-forge3\raw43.js`（-ConfigSource void.json）22 项：18 PASS / 4 FAIL（同上 4 项旧 title/reconnect-rescue 期望漂移；reconnect_login_* 关键步骤 PASS；与 task-179 无关）。真 Forge 客户端未复测（UNVERIFIED；根因/修法与 1.13.2/1.20.6-Forge 真客户端实证同构）。
- 详见 `docs/VERIFICATION.md` 的 task-179 节。


## task-199 + task-202 更新（2026-12-26）

### task-199 MoveGuard A（P0/P1）+ P2 线程安全

- **A**：`ServerGamePacketListenerImplMixin` 的 `handleMovePlayer` HEAD 在 Netty 线程（vanilla `PacketUtils.ensureRunningOnSameThread` 之前）调用 `ForgeIsolationGuard.handleLockedMove`；`movedBeyond` 时直接 `snap` → `connection.teleport` + 旋转/速度/onGround 写入，无 `isSameThread` 判断 → 与 server 线程 relock teleport 并发 `++awaitingTeleport` 可能 lost update → 重复 position id → 真客户端 `Invalid move player packet received` 被踢（同 Neo task-167/182；1.20.1 静止 `/logout` moved=false 未覆盖）。**修复**：`MoveGuardPolicy`（纯策略 `PASS`/`DEFER_TO_SERVER_THREAD`/`HANDLE_NOW`）；Mixin 新增 `unilogin$onServerThread()`（`player.getServer()!=null && isSameThread()`），**Netty 线程只 return，不 cancel/不 teleport/不改状态**，vanilla `ensureRunningOnSameThread` 重派到 server 线程后再次进入 HEAD → cancel+snap；`handleLockedMove` 自身也在读 AuthManager 之前先做线程判定，异常回退 `onServerThread && isLocked`；只对 `movedBeyond` 调 `snap`，look-only 仍透传 vanilla（B 保持）。**审计发现并处理**：`handleEditBook`/`handleChatAck`/`handlePong`/`handleSignUpdate` 的 vanilla handler **不调用** `ensureRunningOnSameThread`（javap 实查 49 个 handle* 中 9 个无 ensure），这 4 个注入点保持 Netty 线程直接 `if (unilogin$locked()) ci.cancel();`（仅取消、无外部状态写入），其余 35 个简单 HEAD 取消守卫与 6 个有副作用 handler 全部先 `unilogin$onServerThread()`/`if (!...) return`。
- **P2**：`handleContainerClick`/`handleSetCreativeModeSlot`/`handlePlayerAction`/`handleUseItemOn`/`handleUseItem`/`handleInteract` 的 HEAD 先 `if (!unilogin$onServerThread()) return;`（vanilla 重派），再 cancel + resync；`ForgeIsolationGuard.onBlocked*` 全部经 `runOnServerThread(player, action)`（server 线程直接执行；其它线程 `server.execute` 兜底），不再在 Netty 线程 `sendAllDataToRemote()`/`connection.send`。
- **测试**：`MoveGuardPolicyTest`（7：`decide` 线程矩阵/PASS/DEFER/HANDLE_NOW；`shouldCancelPosition`/`shouldSnap` moved/look-only/unchanged；void 1e-4 与 lockdown 0.001 eps 边界）+ `MoveGuardThreadingTest`（2：源码审计全部 inbound HEAD 守卫；4 个 no-ensure 例外；guard 使用 policy、线程判定先于 AuthManager、`server.execute` 兜底）。
- **raw**：1.20.1-Forge 独立服（从 cross-e2e kit 复制 → `impl-forge3\server-1201-task199`，port 25695/RCON 25696，fresh world/config default void；启用 RCON 后）final jar：full **23/23**、command main **26/26**、fail3 **8/8**、raw93 有状态元数据 **7/7**。`raw43.js` 为 task-43 旧脚本（期望旧 subtitle 带秒/reconnect-rescue），本轮 18 PASS/4 FAIL 与 task-179 记录的旧期望漂移一致（非 task-199 回归）；`raw69` 无 1.20.1-Forge 脚本（不适用）。详见 VERIFICATION §16。
- **真客户端 moved+并发 relock**：**PASS（3 轮）** — client-e2e task-189 用 jar `20BDF767…` 复测 **111/111 PASS**（main 70/70、relock 21/21、zh 15/15、lock 5/5；fresh 服 25984/25986、默认 void、JDK17/Forge 47.4.32、新用户）：3 轮（W 25t/8t/15t 移动中即 `/logout`，锁定期继续注入 W 45t）无踢/无 Disconnected；phase=CHAT_MODE、locked=true、challenge=true、helloSent=true；void anchor dev=0.00、锁定期 look 稳定、`/login` 后 look 恢复 65/-22、W20 moved=3.84×3；server+client 日志 `Invalid move`=0、`duplicate`=0（`moved too quickly` 18 次为 RCON tp/锚点预期 warn）。

### task-202 真客户端 reauth 状态机（client-e2e task-189）

- **实证**（旧 jar 9768f2b/86b40ce4，真 1.20.1-Forge 客户端 37 PASS/5 FAIL）：`/logout` 后 void/Login HUD 正常但 `ClientState.phase=AUTHENTICATED`、`interactionLocked()=false`；第二次 `/logout` 后 challenge=true/helloSent=true/attempts=3/serverMode=2 但 phase 仍 AUTHENTICATED；`/login gui` 140 tick 超时 screen=null（`onOpenGui` 早退）。
- **根因**：`ClientState.onChallenge` `if (phase != Phase.AUTHENTICATED) phase=CHALLENGE_READY;`、`onModeState` 同样跳过 AUTHENTICATED、`onOpenGui` `phase == AUTHENTICATED` 直接 return。`freshEpisode` 已把 AUTHENTICATED 视为 reauth，但状态降级守卫遗漏。
- **修复**：`onChallenge` 在非 INCOMPATIBLE 时**总是** `phase=CHALLENGE_READY`（AUTHENTICATED + 新 Challenge → reauth；`helloSent` 保持设计：auth 成功后为 false，故 reauth 重发 ClientHello → helloSent=true）；`onModeState` 随后（phase 已 CHALLENGE_READY）设置 CHAT_MODE/CHALLENGE_READY，`onOpenGui` → GUI_OPEN；新增 `canOpenGui()` helper + `onOpenGui` 调度 try/catch；tick 防御分支 `AUTHENTICATED && challenge!=null → CHALLENGE_READY`。不改 `onAuthResult` 的 helloSent=false（设计）。
- **单测**：`ClientReauthStateTest` 3（AUTHENTICATED→onChallenge→CHALLENGE_READY/locked true/attempts 3/canOpenGui；reauth GUI ModeState + onOpenGui→GUI_OPEN；reauth CHAT ModeState→CHAT_MODE 且 /login gui 可开）；`ChatAuthResultAcceptanceTest` 4 保留；总 **77 tests / 19 classes**。
- **任务书期望偏差**：task-202 原文“helloSent 保留”按 1.13.2 task-159 写法不适用于 1.20.1-Forge 设计；本分支认证成功 `helloSent=false`（client-e2e 确认的设计，非产品缺陷），reauth Challenge 重新发送 hello；task-189 的 2 个 helloSent==true 断言 FAIL 是 harness 语义，已由 client-e2e 调整，不计产品失败。
- **真客户端复测（client-e2e task-189，jar 20BDF767，111/111 PASS）**：chat `/logout`→CHAT_MODE pre-auth（isAuth=false、locked=true、challenge=true、helloSent=true，不再 AUTHENTICATED）；GUI `/logout`→CHALLENGE_READY + UniLoginScreen 重开；`/login gui` 打开、EyeButton showPassword false→true→false、submit→AUTHENTICATED→overworld→W moved 6.00；GUI 登录后 `/logout` GUI 重开；chat `/login`、`/l` 均 AUTHENTICATED/overworld/W 6.00；错密 2→1→第 3 次 DisconnectedScreen（252/253/448ms）；同 JVM 重连→helloSent=true 重发 ClientHello→CHAT_MODE Login HUD→`/login gui`→submit→overworld→W 6.00；默认 void/9 项冻结 maxDev=0.00/look 65/-22/RCON tp dev=0/register W40 moved=8.16 均 PASS；zh 854×480+late en→zh 15/15、显式 lockdown 5/5。


### task-210 残余 WARN 根因（benign / P3，仅日志）

- client-e2e 新 jar 复测在首次 join（10:48:56 Forge2Main）与重连（10:53:40 Forge2MainB）各出现 1 次 `UniLogin void isolation unavailable … falling back to lockdown` WARN（旧 9768f2b p19 恰巧 0 次），但客户端均实际 `unilogin:void`/SPECTATOR/nonAir17=0、111/111 PASS。
- **根因（临时诊断栈，未入库，随后已还原）**：`PlayerListMixin` 在 `placeNewPlayer` HEAD 调 `prepareEarlyJoin` → `onPlayerJoin`；当 DB `findByName/findByUuid` 很快完成、在 `whenComplete` 挂上前已完成后，回调在 **Server thread 同步**执行 → `runOnMain` 直接 run → `finishJoin` → `beginLockIsolation` 发生在 `placeNewPlayer` 内、`playersByUUID.put` 之前。此时 `bridge.dimension/position` 返回 null → `enterVoidIsolation` 在 `curDim==null` 处 `return false`（**未调用 `bridge.teleport`，未 setGameMode，未置 `voidIsolationFailed`**）→ 打出笼统 WARN；`setupAnchorAndRestore` 因 pos null + 默认 `safeSpawn/inventoryBackup=false` 无副作用；`startEpisode` 的 RSA keygen 异步 → Challenge 不会丢；`AuthManager.tick` 下一 tick `wantVoid != inVoid` 重试成功进入 void。
- **pre-existing 实证**：旧 jar 86b40ce4 在 fresh kit 复现同样 2 次 WARN（`server-1201-oldjar\server-oldjar3.log` 11:14:15/11:14:19，raw full 23/23 PASS）；旧/新 jar 的 `PlayerListMixin`/`ForgeEvents`/`AuthManager`/`ForgeBridge` 类哈希相同，`PlayerListMixin.java` diff=0；仅 task-199 的 Mixin 不同。故与 task-199/task-202 无关；旧 p19 0 次只是 DB 时序。
- **影响**：该路径过滤仍生效（`voidIsolationFailed=false`、`inVoid=false`、locked → `shouldFilterPreVoidOutbound=true`）、无泄密/放行/额外 attempts/状态残留；下 tick 重试成功 → **良性，无产品代码改动**。报告 `docs/TASK210-ANALYSIS.md`；可选清理：`beginLockIsolation` 在 `bridge.dimension==null` 时直接 return（不 WARN/不 fallback），由 tick 重试，或仅对真实 teleport 失败 WARN。
- 未验证（client-e2e）：双人 meta（仅单客户端 A）、blocks、GUI 逐像素/眼睛 tooltip、真实 CUA 鼠标。


## task-213 1.20.1-Forge meta 恢复重复 ADD 修复（2026-12-26，当前最终）

- **同源 P1（1.21.1-Forge task-205 / legacy-client task-200）**：1.20.1-Forge 的 locked-info capture/replay 队列（`ForgeIsolationGuard.captureInfo`）会把 Team/Objective/Score/Display/BossBar metadata 也缓冲；认证后 `onAuthInfoResync` 重放 create，随后 `resyncMetadataAfterAuth` 再发 create → 客户端第二次 objective ADD 抛 `An objective with the name '...' already exists!` / team `Requested creation of existing team` → **Network Protocol Error** 断线；join-time 预置 metadata 也因无 pre-clear 可撞。
- **修复**：新增 `core/isolation/MetadataRestorePolicy`（metadata 6 类：BossEvent/DisplayObjective/Objective/Score/ResetScore/PlayerTeam；`shouldBufferForReplay=false`；`requiresClearBeforeRestore=true`；`restoreSteps=[CLEAR_EXISTING, SEND_CURRENT_STATE]`）；`ForgeLockedPacketFilter.isLockedMetadataPacket(Packet)`；`ServerGamePacketListenerImplMixin` `shouldDropLockedInfo` 分支 metadata 直接 drop（不 `captureInfo`）；`ForgeIsolationGuard.captureInfo` 入口也拒绝 metadata（防御）；`ForgeBridge.onAuthInfoResync` 重放前跳过 metadata；`ForgeBridge.resyncMetadataAfterAuth` 开头 `clearMetadataForLocked(p)` 先清再发当前 team/objective/display/bossbar。locked 隐藏、auth 恢复、logout 清、login 复语义不变；协议/Schema/API 未改。
- 单测 `MetadataRestorePolicyTest` 3（metadata 不缓冲/非 metadata 可缓冲；CLEAR 先于 SEND；源码序 pin：resync clear 先于 team/objective/bossbar 发包各一次、onAuthInfoResync 跳过 metadata 先于 send、Mixin metadata 早于 captureInfo、captureInfo 入口拒绝 metadata）→ **80 tests / 20 classes**。
- clean build jar **`21,648,481 B`**，SHA-256 **`296920EA08BE751BE90A8C52BC23C96670277F50A9240E108AE35972047E9D19`**；代码 HEAD `ffe5ace`。
- raw（fresh world，final jar）：raw93 meta **7/7**、full **23/23**、command main **26/26**、fail3 **8/8**、raw43 **18/22**（旧 4 项 subtitle/reconnect-rescue 漂移，与 task-179 记录一致）；server 日志 0 `already exists`/`Requested creation`/`Network Protocol`/异常；raw93 锁定隐藏→auth 恢复→logout 清→login 复通过。
- **真客户端 meta（client-e2e task-217，jar 296920EA，110/110 PASS，0 FAIL）**：**meta（join 后 RCON 创建）20/20** + **metapre（fresh 世界、启动客户端前 RCON 预置）20/20** + **main 回归 70/70**（带 metadata 的 metapre 世界）。meta：初始 locked 无 meta → RCON team/objective/sidebar/bossbar → 45t 仍隐藏 → chat `/register` 不断线/overworld/AUTHENTICATED → 无 `already exists`/`Requested creation`/`Network Protocol`/`Invalid move` → 全恢复（sidebar=t157obj、bossBars=1、team=present、userTeam=t157team）→ `/logout` 全清 → chat `/login` 全复。metapre：fresh 世界先预置 → join 初始 locked 全隐藏 → join 后 RCON team join/score/bossbar → 45t 仍隐藏 → `/register` 不断线/无重复 create→恢复→logout 清→login 复。main 70/70：reauth/GUI/EyeButton submit/GUI logout 重开/chat `/login`/`/l`/错密 2→1→Disconnected/同 JVM 重连/9 项冻结/look 65/-22/RCON tp dev=0/register W40 moved=8.16 全 PASS。证据 `scratch\client-e2e\REPORT-1.20.1-Forge-client.md` task-217、`logs\p21-evidence-296920ea\`（19）、`tools\ForgeAutoClient-preview18c-1201.java`、截图 `preview18c-1.20.1-Forge-296920EA` 28 张。残余 1 次 void WARN 为 task-210 benign/P3；**UNVERIFIED**：双人 meta（单客户端 A）、blocks、GUI 逐像素/眼睛 tooltip、真实 CUA 鼠标。详见 VERIFICATION §19。


## 2026-12-27 vanilla UI 风格 v2 pilot（原版风格统一；1.20.1-Forge，仅此分支）

用户明确“要求使用原版风格！”并确认 `scratch/ui-style-example-v2-vanilla/` 的 v2 示例；此前深色卡片/aurora 方案（v1，6f42487）已由 lead revert 到 `0df867c`，本分支未恢复任何 v1 皮肤代码。

- **代码 HEAD `d022b0a3352a6e3c8bed83f4b904a0e32d082e7e`**（父 `0df867c`）；clean build **90 tests / 22 classes / 0 fail**（原 80 + `VanillaUiPilotTest` 7）；jar `UniLogin-1.0.0-1.20.1-Forge.jar` **21,651,468 B**，SHA-256 **`792A62F429AD602DADEBD20D9320485F43A18493B84E0D75824DB9EE08468B62`**，major 61；worktree clean。
- **GUI（原版风）**：使用 `Screen.renderDirtBackground` 原版菜单 dirt 背景（`renderBackground` 在已进世界时只是暗色渐变，已修正）（无 scrim/卡片/aurora/hex）；标题仅本地化表单名、纯白 1x 非粗带阴影；labels 白带阴影；**原版 `EditBox`**（`setBordered(true)`、黑底灰边、白字、`setHint`+`setSuggestion` #808080 placeholder）；**原版灰 `Button`**（主按钮 240×20；次按钮宽度 `font.width(label)+16` 实测，`VanillaUiLayout.secondaryWidths` 158:78 样例、gap4、最小不足则扩宽不截断；20×20 原版灰眼睛按钮+浅灰眼+红斜线+tooltip）；布局按 v2 brief：heading 22，Register label1 62/input1 72/label2 97/input2 107/rules 131/primary 154/secondary 182，Login label 88/input 98/info 124/primary 136/secondary 164，**底部状态行 207**（Register 仅 Time left；Login `Time left: 60s  ·  Attempts left: 3`；标签 #AAAAAA/数字 #FFAA00/中点 #555555，非粗，数字从本地化模板拆出）；Register info 替换 rules 行、Login info 位于 input 与 primary 间；错误 #FF5555/notice #FFFF55、居中带阴影、超 240 自动略缩不换行；默认 60s/3 未改。保留 Enter/Tab/Esc/校验/Eye 独立/清密码/rebuild/onServerForm/关闭清空。
- **HUD**：`ForgeBridge.gradientTitle` 改为整串 `[ Register ]`/`[ Login ]`（含括号）单色 **gold #FFAA00 + bold**（无 aurora 渐变，方法名保留）；10 语种 `unilogin.reminder.subtitle.*`/`actionbar` 全部去 `&l`（非粗）；subtitle 命令 `&b` aqua、参数 `&7` gray；actionbar 标签 `&7` gray、数字 `&6` gold、中点 `&8` dark gray；默认 60s/3。
- **Chat**：回原版前缀 `&8[&bUniLogin&8]&r `（灰括号+青）；legacy 色板（无 hex/渐变）：黄 guide、绿 command/success、红 error、灰 args、金数字、青 clickable；en_us/zh_cn 6 样例按 v2 图统一句式/标点（guide register/login、reminder register/login、error、success、logout；`[Window login]`/`[窗口登录]` 可点击保留）；`unilogin.error.invalid_password` 全语种加 `{attempts}` 并红/金着色，`AuthManager.chat` 自动用 session 真实 remainingAttempts 补缺省参数（其他调用点不泄漏 placeholder）；其它 8 语种保留原语义并同步 args 灰/数字金/句末标点/前缀（不重译英文）；`I18n.stripFormatting` 支持 `[Window login]` 嵌套 clickable 纯文本。
- **单测**：新增 `VanillaUiPilotTest` 7 tests（vanilla 色板/布局常量与 427×240 不重叠、按钮宽度实测+158:78+不截断、`UniLoginScreen` 无 scrim/aurora/hex 且保留行为源码 pin、HUD gold bold + subtitle/actionbar 非粗/legacy 色板、en/zh 六样例文案+色板无 hex、AuthManager attempts 自动补/登出双空格、默认 60s/3）。总 **90 tests / 22 classes**。
- **raw**（final jar fresh world/config，真 1.20.1-47.4.32 服 25695/25696）：cross-e2e full **23/23**、command main **26/26**、command fail3 **8/8** PASS（`impl-forge3/v2-raw-full.txt`、`v2-raw-main.txt`、`v2-raw-fail3.txt`；日志 `server-v2-raw.log`）。
- **真客户端截图**：client-e2e 在 `scratch/ui-style-pilot/1.20.1-Forge/` 生成 **854×480 + 1280×720** 的 Register/Login GUI、HUD Register/Login、chat guide/error/success/logout；**当前待 client-e2e 回填**（fg1201 必须回到 0df867c 基线覆盖 v2 的 `UniLoginScreen`+`VanillaUiLayout`+`I18n`+`AuthManager`+`ForgeBridge`+全部 i18n，删 v1 `UiStyle`；stale-client 无效）。真客户端当前 **UNVERIFIED-pending**，以 client-e2e 报告为准。
