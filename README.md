# UniLogin — Minecraft 1.13.2 Forge

UniLogin 是面向 Minecraft 服务端的权威登录保护 Mod：未认证玩家被锁定在全维度保护之下，提供 RFC 风格加密登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、`$unilogin$bcrypt-sha256$` 密码存储、账号/IP 维度临时封禁、IP 会话、SQLite WAL 持久化与多 JDBC 后端。当前任务（task-118）按 1.13.2-Forge 旧 MCP 工具链从零重建。

- 分支：`1.13.2-Forge`（**独立 orphan 分支**，与 main 及其他版本分支无共同历史；禁止跨分支 merge/rebase/cherry-pick）。
- 当前分支状态与完整实测证据见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。
- **本分支是 1.13.2（Forge 25.0.x）受限例外**：**`void` 隔离未实现**。1.13.2 不存在数据包自定义维度（`data/<ns>/dimension` 自 1.16.2 才存在），按用户要求不以 Java 注册维度/ModDimension/原版维度/远坐标冒充。默认 `isolationMode=lockdown`；显式 `void` 启动时只输出 **一条** WARN 并 fail-safe 回退 lockdown。
- **无 Mixin**：Forge 1.13.2-25.0.223 不携带 SpongePowered Mixin 运行时；本分支不含 Mixin 配置/类/refmap。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| groupId | `io.github.codfish789` |
| 基础包 | `io.github.codfish789.unilogin` |
| API 包 | `io.github.codfish789.unilogin.api` |
| Minecraft / 加载器 | 1.13.2 / Forge 25.0.223 |
| 协议通道 | `unilogin:auth` |
| 线缆封装 | `[discriminator u8 = messageType] \|\| appFrame`；`appFrame = "ULGN" \| u16be(1) \| u8 type \| fields` |
| Universal Jar | `build/libs/UniLogin-1.0.0-1.13.2-Forge.jar` |
| 字节码 | Java 8 / class major 52 |

契约基线：`main@406c08b` 的 `docs/contracts/`（原件逐字节副本在 `docs/contracts/`；`protocol-vectors.json` 一致），并叠加 `docs/UX_STANDARD.md`（main 最新副本，`docs/UX_STANDARD.md` 逐字节一致）。

## 构建（真实可复现）

工具链：**JDK 8**（本机 `C:\Program Files\Java\jdk1.8.0_503`）、Gradle **4.9** wrapper（已入库）、ForgeGradle **3.0.169**、Minecraft **1.13.2** + Forge **25.0.223**、MCP snapshot **20190530-1.13.2**。首次构建需联网下载 Forge/MCP；后续离线可复现。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk1.8.0_503'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.13.2-Forge.jar`（**唯一** Universal Jar；无独立 dev jar；`reobfJar` 后为 SRG 生产名）。
- 当前最终构建：`./gradlew clean build` **BUILD SUCCESSFUL**，**70 tests / 0 failures / 0 skipped**；jar `27483816` 字节，SHA-256 `FC3301266B913B51E0DCB29046428D0B350448148E7B2539EF82E03B2D668599`，major 52。
- ForgeGradle 版本说明：3.0.197 在 1.13.2 报 `MinecraftUserRepo ... Could not create task of type 'JavaExec'; ProjectScopeServices has been closed`；实测 3.0.169 可完整完成 FG 配置、编译、reobf 与产物生成。

## 功能与安全基线

- **密码**：白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`，默认长度 6–64（可配上限 128、下限不低于 6），**不静默 trim**；拒绝与用户名相同/弱密码；`$unilogin$bcrypt-sha256$12$...` 存储，cost 12，预哈希 Base64(SHA-256(UTF-8))，恒定时间校验。
- **协议**：Spec 1.0 / Protocol 1；RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM（AAD `unilogin:auth:v1`）；nonce 轮换、重放保护、限速；`ProtocolVectorsTest` 全过。
- **认证后行为**：登录成功清 title/subtitle/actionbar、解除锁定；`/logout` / `/unregister` 重新进入锁定；`/login`、`/register`、`/changepassword`、`/logout`、`/unregister`、`/unilogin` 与别名 `l`、`reg`、`cp`、`ul` 均经真实 1.13.2 服务端 raw 验证（command main 26/26、alias 7/7、fail3 8/8、timeout 4/4：10s 超时 KICK26 + disconnect；final clean jar 复跑 raw full 23/23、alias 7/7、timeout 4/4）。
- **失败策略**：连续 3 次密码错误 → `S2C_KICK` reason 25 (`ERR_TOO_MANY_ATTEMPTS`) + 原版 disconnect（raw fail3 8/8）。
- **存储**：SQLite WAL 真实服务端持久化；H2/MySQL/MariaDB/PostgreSQL 驱动打包但远程 JDBC 未实机验证（见 VERIFICATION）。存储故障 fail-closed。
- **i18n**：10 语种、167 keys（`en_us` / `zh_cn` / `de_de` / `es_es` / `fr_fr` / `ja_jp` / `ko_kr` / `pt_br` / `ru_ru` / `tr_tr`）；默认 `en_us` 回退。

## 统一 UX 标准（actionbar 最终口径）

- **AuthMe 风格 GUI（可选客户端，代码已按 1.13.2 `GuiScreen`/`GuiTextField` 重写）**：标题仅 `Register` / `Login` / `Set Password`，无产品大标题与 `First time` 副标题；每个密码框右侧 20×20 代码绘制眼睛按钮（独立显隐 + Show/Hide tooltip）；`Time left` / `Attempts left` 位于输入框下方、主按钮上方（`Attempts` 仅 Login 且用服务端真实剩余次数）。**真 1.13.2 客户端 GUI 渲染/交互 UNVERIFIED**（无 1.13.2 客户端实机）。
- **提醒（默认 `chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`）**：常驻彩色渐变标题（`SPacketTitle.TIMES(0,1_000_000,0)` + `TITLE` + `SUBTITLE`）+ 原生 `SPacketTitle.Type.ACTIONBAR` 每秒刷新（`Time left: Ns · Attempts left: K`）；subtitle 只含命令不含秒数；`CLEAR` + 空 ACTIONBAR 清除；迟到 `ClientSettings(locale)` 即时刷新 title+subtitle+actionbar（`zh_CN` 实测中文三件套）；`display=chat` 每 10s 单行短提醒；`interval=0` 仅首条 guide；无 ClientHello（无 Mod/原版）路径同样生效；raw 已实测 title/actionbar/10 语种刷新（见 VERIFICATION）。
- **首次引导与 /logout**：恰好一条短 guide；`/logout` 单行成功提示（GUI 模式无聊天行）；成功提示绿字，错误红字，无未替换占位符。

## 隔离模式（重要：平台受限例外）

| `protocol.isolationMode` | 行为 |
| --- | --- |
| `lockdown`（**1.13.2 默认且唯一真实生效模式**） | 玩家留在主世界原位置（保留原游戏模式/地图可见）；全部移动/交互由服务端每 tick 拉回锚点（无节流）、C2S 交互/移动写入守卫拦截，未认证挖放/容器/交互受保护；负坐标 resync；认证成功解锁并可正常挖放/持久化。 |
| `void`（仅显式配置） | **1.13.2 未实现**：1.13.2 原生不支持数据包自定义维度（无 `data/<ns>/dimension` / `dimension_type` 加载；1.13.2 仅有 `ModDimension`/Java API，而用户明确禁止 Java 注册维度并要求纯数据包 JSON）。本分支**不注册**任何 Java 维度/`ModDimension`/`VoidDimension`；`ForgeBridge.supportsVoidIsolation()==false`，启动时输出**一条** WARN 并 fail-safe 使用 lockdown，不重试/不每 tick 切换。 |

1.13.2 无 `VoidDimension`、无 Java 维度注册、无原版维度/远坐标替代、无 `data/unilogin` 数据包文件；不提供通过 `enterVoidIsolation` 的路径。

## 锁定期安全与元数据隐私（task-118 新增）

Forge 1.13.2 无 Mixin，因此采用纯 Forge/Netty 机制：

1. **C2S allowlist/deny（Netty 入站守卫，`UniLoginChannelGuard.Inbound`，安装在 `packet_handler` 之前）**：锁定玩家只放行 `CPacketKeepAlive`、`CPacketChatMessage`（交给 `ServerChatEvent`/`CommandEvent` 做命令白名单/聊天过滤/三错踢）、`CPacketPlayer` 及其子类（由 tick 拉回锚点，保留视角）、`CPacketConfirmTeleport`、`CPacketClientSettings`（先刷新 locale 再转发）、`CPacketCustomPayload` 且 channel 必须为 `unilogin:auth`。其余一律丢弃：`CPacketSpectate`、`CPacketPlayerDigging`、`CPacketPlayerTryUseItemOnBlock`、`CPacketPlayerTryUseItem`、`CPacketUseEntity`、`CPacketClickWindow`、`CPacketCreativeInventoryAction`、`CPacketPlayerAbilities`、`CPacketTabComplete`、`CPacketEntityAction`、窗口/附魔/信标/告示牌/命令方块/配方/载具/资源包状态/ClientStatus 及未知未来包。被丢弃的挖/放/使用/容器包会调度权威区块与背包 resync（含负坐标，`SPacketBlockChange` / `SPacketSetSlot`），避免客户端预测残影。
2. **锁定期出站元数据隐私（`UniLoginChannelGuard.Outbound`，安装在 `encoder` 之后）**：锁定玩家仅看到自己的 PlayerList 条目；他人的 `SPacketPlayerListItem`、`SPacketTeams`、`SPacketScoreboardObjective`、`SPacketDisplayObjective`、`SPacketUpdateScore`、`SPacketUpdateBossInfo`、`SPacketPlayerListHeaderFooter`、`SPacketCombatEvent`（死亡消息）以及非 UniLogin 的 `SPacketChat`（他人聊天、join/leave/RCON say）全部丢弃；`SPacketTitle`（title/subtitle/actionbar）与 UniLogin 自有聊天始终放行（自有聊天以精确 SPacketChat 实例身份标记，跨 NetworkManager 异步 Netty 写线程可靠）。
3. **加入即隐藏**：`PlayerLoggedInEvent` 安装守卫后调用 `bridge().onRelockInfoHide(uuid)`，主动清除登录首包阶段已送达客户端元数据（他人 Tab、Team/Scoreboard/display/BossBar、Tab header/footer）；后续广播由出站守卫持续拦截。
4. **认证恢复**：`applyOutcome` 成功 / 无密码自动登录 / 管理员 `forcelogin` 成功后 `bridge.onAuthInfoResync(uuid)` 重放真实状态：在线玩家 PlayerList、Tab header/footer、全部 Team、全部 Objective + 分数、19 个 display slot、可视角 BossBar。
5. **`/logout` / `/unregister` 主动清除**：`relockAfterLogout` 调用 `bridge.onRelockInfoHide(uuid)`，在 `listSyncBypass` 放行窗口内主动发送：其他在线玩家 `REMOVE_PLAYER`、空 header/footer、全部 display 清空、全部分数 REMOVE、全部 Objective REMOVE、全部 Team REMOVE、可视角 BossBar REMOVE；之后守卫恢复过滤；`/login` 再次恢复。
6. **防顶号（dup）**：`UniLoginPlayerList extends DedicatedPlayerList` 在 `FMLServerStartingEvent` 通过官方 `MinecraftServer#setPlayerList` 安装；覆写 `canPlayerLogin(SocketAddress, GameProfile)`，在 `super` 白名单/封禁检查后调用 `AuthManager.preJoinReject`。1.13.2 `NetHandlerLoginServer.tryAcceptPlayer` 先调用 `canPlayerLogin`，非空即断开**新连接**，早于 `getPlayerByUUID` / `createPlayerForUser` 的 vanilla duplicate 踢旧，因此旧会话（认证中或锁定中）保持在线，新连接收到 already-online 拒绝；大小写变体同样拒绝；旧会话正常退出后可重连。**无需 Mixin/ASM 转换**。
7. **Tab 补全**：锁定玩家 `CPacketTabComplete` 被入站守卫拒绝（不发响应）；认证后恢复原版行为。

## 防原版 floating 踢与重锁落地锚点（P1 同源审计，1.7.10 发现）

- **锁定/认证后 floating 计数清零**：1.13.2 原版 `NetHandlerPlayServer` 用私有 `floating` + `floatingTickCount`（80 tick → `kicked for floating too long! / Flying is not enabled on this server`）。`ForgeEvents.enforceLock` 每 tick 在 `onGround=true / motion=0 / fallDistance=0` 之外反射重置两字段（dev 名 `floating`/`floatingTickCount`，SRG 生产名 `field_184345_D`/`field_147365_f`，均实测）；`onAuthInfoResync` / `onRelockInfoHide` 也即时清零；`onServerTick` 对**所有仍有 UniLogin 会话的在线玩家**（认证后、锁定中）每 tick 保持计数清零，避免最后一个 move 包在认证瞬间把 stale floating 留在 true 而在 4 秒后被踢。锁定玩家仍由每 tick 拉回+入站 allowlist 约束移动；这是对 UniLogin 托管玩家的原版反 fly 计数豁免（已如实披露）。
- **`/logout` 空中锚点落地**：`AuthManager.relockAfterLogout` 使用 `RuntimeBridge.safeAnchorY(uuid,x,y,z)`；`ForgeBridge` 从当前 y 向下扫描到 y=0，取最高“实心地面且上方两格可通过”的 feet Y（提示日志 `UniLogin relock anchor grounded: y <old> -> <feet> at (x,y,z)`）；没有地面则保留原 y（fail-safe，不强制传送到未知位置）。同时 `onGround=true`、清 `motion/fallDistance`。
- **raw 实测**：`float-e2e-1132.js` 12/12 PASS——注册→RCON tp 到空中(y=86)→`/logout` 重锁到平台 y=81→13.5s 不被 kick→再登录成功→第二轮(y=90)→同样落地/13.5s 无 kick→再登录成功→地面(103.5,81,100.5) `/logout` 保持原位置；日志 2 条 grounded 扫描、无 floating/flying kick。`protect-e2e-1132.js` 认证→受击→`/logout` 无 floating 踢、`/logout` 清僵尸目标并重新锚定行走后位置，13/13 PASS。

## setCanceled 审计（2026-12-25 P0 同源检查）

Forge 1.13.2 事件 API 实测（`javap`/反射校验 `@Cancelable`）后，`ForgeEvents.cancel(Event)` 统一先判 `event.isCancelable()` 再 `setCanceled(true)`，并对不可取消事件改正确方式：

| 事件 | `@Cancelable` (1.13.2) | 处理 |
| --- | --- | --- |
| `ServerChatEvent` / `CommandEvent` | 是 | 取消（聊天缺失 `/` 提示、未授权命令拒绝） |
| `PlayerInteractEvent` 基类 / `LeftClickEmpty` / `RightClickEmpty` | **否** | 不调用 setCanceled；仅 `setCancellationResult(FAIL)`；空点击本就不改变服务端状态 |
| `PlayerInteractEvent.LeftClickBlock` / `RightClickBlock` / `RightClickItem` / `EntityInteract` / `EntityInteractSpecific` | 是 | 取消 + resync |
| `AttackEntityEvent`、`LivingAttackEvent`、`LivingHurtEvent`、`LivingDamageEvent` | 是 | 取消 |
| `LivingEntityUseItemEvent.Start` / `.Tick` | 是 | 取消 |
| `BlockEvent.BreakEvent` / `EntityPlaceEvent` | 是 | 取消 + resync |
| `ItemTossEvent` / `EntityItemPickupEvent` | 是 | 取消 + resync 背包 |
| `EntityMountEvent` / `EntityTravelToDimensionEvent` | 是 | 取消 |
| `LivingSetAttackTargetEvent` | **否** | **不调用 setCanceled**；清 `EntityLiving.setAttackTarget(null)` + `setRevengeTarget(null)` + `attackingPlayer=null` + `navigator.clearPath()`；`onTarget` 当次 + 下一 tick 再清；`enforceLock` 每 tick 对 24 格内敌对实体做 target 清扫；清到目标时记录 `UniLogin cleared attack target of <mob> ...` 审计行；认证后不再清，怪物可正常选敌/伤害（raw protect 实测） |
| `PlayerContainerEvent.Open` | **否** | 不调用 setCanceled；resync 背包并安排下一 tick `closeContainer()` |
| `PlayerSleepInBedEvent` | **否** | 不调用 setCanceled；`setResult(ENTITY_PLAYER.SleepResult.OTHER_PROBLEM)` |

客户端 `ClientEvents.onLocalInteract` / `onLocalAttack` 也统一走 `safeCancel(Event)`（先 `isCancelable()` 再 try/catch），因此右键/左键空气触发的不可取消 `LeftClickEmpty`/`RightClickEmpty` 不会使客户端崩溃（1.8.9 真客户端 P0 同源；1.16.5 审计同源）。1.14.4-Forge 交付分支存在同类问题，已单独审计并报告 lead（见交接/VERIFICATION）。

## 客户端重连状态修复（同源 1.8.9 审计）

`ClientEvents` 在每次 client tick 检测本地玩家/连接对象/世界变化：玩家变 `null`、`world`/`getConnection()` 为空或连接对象（`NetHandlerPlayClient`）变化时调用 `ClientState.reset()` 并重新 `ClientConfig.load()`；`reset()` 清空 `helloSent`、`phase`、`challenge`、`form`、`serverMode`、`deadline`、`remainingAttempts`、`retryUntil`、`pending*`、`errorKey`、`noticeKey`、`serverTitle`、`serverWelcome` 并递增 `pendingToken`。因此第三次错密被踢回主菜单后同 JVM 重连，首个 Challenge 会重新发送 ClientHello，`hello`/locale/`/login gui` 路径恢复正常。`ClientStateResetTest` 证明 reset 不变量；**真实 1.13.2 客户端重连链路 UNVERIFIED**（无真实客户端；服务端 raw 重连/GUI 流程已实测）。

## 2026-12-26 task-159：真客户端首连 ClientState 被首 tick reset 清空修复

legacy-client task-155 真 1.13.2 客户端实证（旧 jar `A1C694FB…` / `bc89d98`）：首连 tick171 `PHASE_CHANGE 0→4 CHAT_MODE`（hello=true, ch=true, locked=true, attempts=3）→ tick172 `4→0 DISCONNECTED`（无操作）；首连 `/login gui` 因 `challenge==null` 永不打开；chat `/login` 成功但 state 仍 CHALLENGE_READY/hello=false/locked=false，直到 `/logout` 新 Challenge 才恢复。根因：`ClientEvents.onClientTick` 用 `lastClientPlayer==null → !uuid.equals(null)` 判“首 tick 新会话”→ `ClientState.reset()`，而该 tick END 之前 Challenge/ModeState 已处理完。

**修复（无 Mixin，2026-12-26）**：新增纯策略 `ClientSessionResetTracker`（`NONE`/`REMEMBER_ONLY`/`RESET`）：首次观察只记 identity + `ClientConfig.load()` **不 reset**；握手已开始（helloSent||challenge!=null||phase!=DISCONNECTED）不 reset；同 UUID+连接不 reset；新 identity 且握手已开始只记 identity；新 identity 且无握手才 reset；真正断开 tick reset+清 refs（重复菜单 tick 不重复 reset）。`ClientState.onChallenge` 在 `AUTHENTICATED` 收到 reauth Challenge（同连接 `/logout`）→ `CHALLENGE_READY`（原代码保持 AUTHENTICATED → 本地锁/GUI 失效）；`helloSent` 改为连接级（认证成功保留 true → same-conn `/logout` 不重发 ClientHello；服务端 `pendingPostChallenge` 发 ModeState(GUI)+OpenGui 重开 GUI）；`canOpenGui()` + onOpenGui 调度 try/catch；tick 防御分支 `AUTHENTICATED && challenge!=null` → CHALLENGE_READY。单测 `ClientSessionResetPolicyTest` 8 条（首 tick 已收 Challenge/ModeState 不 reset、先 tick 后 Challenge 保留、disconnect reset+清 refs、重连首 tick 保留、无 null gap 重连保留新 Challenge、无握手新连接 reset、首连 GUI 前置条件/`onOpenGui`→GUI_OPEN、同连接 `/logout` 不重发 hello+GUI 重开）。

**zh-CN 文案合规**：`zh_cn.json` 的 `unilogin.reminder.actionbar` 由 `剩余尝试次数` 改为 `&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`（样式/占位符保留；`I18nAndPasswordTest` 加精确断言、`ReminderFlowTest` 同步）；raw reminder 实测 `剩余时间：57 秒 · 剩余次数：3`。

最终 clean build **70 tests / 18 classes / 0 fail**；raw 回归见 VERIFICATION §5.9。**真客户端复测（legacy-client task-164，最终 jar E3D5D595… / HEAD 6201b4f）PASS**：首连 17/17 —— `PHASE_CHANGE` 仅 0→4 CHAT_MODE（tick=173），30 tick 保持 CHAT_MODE/mode2/hello=true/ch=true/locked=true/attempts=3；首连 W 50tick dist=0.0196≈0（本地锁生效）、auth 后 W 40tick dist=1.2；首连 `/login gui`→GUI_OPEN→UniLoginScreen(registerForm=true)→eye→submit→AUTHENTICATED 单绿字/HUD清；同连接 `/logout`→GUI_OPEN form=1→重新登录 AUTHENTICATED；三错 kick→同 JVM 重连→CHAT_MODE/hello=true/ch=true/locked=true/attempts=3→`/login gui` GUI 登录 PASS；中文 overlay `剩余时间：56 秒 · 剩余次数：3`。`recon_hello_locale_zh` 因 harness `-x downloadAssets` 致 LanguageManager 空→locale() 回落 en_us，属 harness 限制（raw reconnect 5/5 验证 hello zh_CN 服务端 PASS）；hello zh 真客户端仍 UNVERIFIED。报告 `scratch\client-e2e-legacy1132\REPORT-1.13.2-Forge.md` §task-164、证据 `logs\evidence-t164\`、截图 `screenshots\preview15c-1.13.2-Forge-E3D5D595\`。

## 2026-12-26 task-175：chat 命令认证成功 ClientState 不转 AUTHENTICATED（主动 OK AuthResult 被 parser 拒绝）修复

legacy-client task-174 真客户端实证（旧 jar E3D5D595… / HEAD 7cec938）：chat `/register` 绿字成功、server 已认证（新僵尸 41tick 命中 health 20→17.5），但 `ClientState` 仍 `CHALLENGE_READY`/`CHAT_MODE`、hello=true/ch=true/auth=false/locked=true/attempts=3，`PHASE_CHANGE` 从未到 6 AUTHENTICATED；仅 GUI `submit()` 能转 AUTHENTICATED → chat 成功后本地锁不释放/GUI 状态错，直到 `/logout` 新 Challenge。

**根因**：server 对 chat 成功按 PROTOCOL §3.4 发**主动 OK** `S2C_AUTH_RESULT(action=0, requestId=0, code=0, remaining=0xFF, authMethod=1)`（raw 抓包 wire `04554c474e0001040000000000000000000000ff00000000000000000000000001`；`/register` `/login` `/l` 均同）。`ProtocolCodec.parseAuthResult` 原先对 `code==OK && authMethod 1..4` 强制 `action∈{1,2}`，把契约明确允许的主动 OK（`requestId==0 && action==0`）抛 `ProtocolFormatException("OK with authMethod requires login/register action")` → `ClientState.onServerFrame` catch 丢弃 → `onAuthResult` 从未执行。**1.14.4 同源代码同修**。

**修复**：parser 放行 `code==OK && authMethod 1..4 && requestId==0 && action==0` 的主动 OK；其它非法形状仍拒绝（`action=0 + requestId!=0 + authMethod`、`OK method=0 action=0`、`OK remaining!=0xFF`、非 OK `method!=0`）。server 不改（帧符合契约）。新增 `ChatAuthResultAcceptanceTest` 4 tests：主动 OK `parseAuthResult → onAuthResult → AUTHENTICATED`、`isAuthenticated()=true`、`challenge=null`、`interactionLocked()=false`、attempts=0xFF；method 1..4 均可解析；GUI request-based `rid==pendingId` 路径仍认证；非法形状仍拒绝。总 **70 tests / 18 classes**。

**真客户端复测（legacy-client task-181，最终 jar FC330126… / HEAD dfbf544，fresh DB/world、difficulty=1、snooper=true）— PASS**：`chatauth` **27/27** —— 锁定态 W 50tick dist=0.0196≈0；chat `/register` → `PHASE_CHANGE 6 AUTHENTICATED`、`auth=true/locked=false/ch=false/hello=true/attempts=255`、绿字恰1、HUD清；**W 40tick moved=3.200**（T181A 8.08）；zombie 正常伤害 **20→18.33**（+1 tick；T181A 20→17.5）；`/logout`→CHANGED/locked→chat `/login` → AUTHENTICATED、W **8.344**；`/l` → AUTHENTICATED、W **2.716**；`/logout`→`/login gui`→GUI submit→AUTHENTICATED；GUI 模式 `/logout`→UniLoginScreen(registerForm=false) 重开→submit→AUTHENTICATED。三错踢→同 JVM 重连→CHAT_MODE/hello/ch/locked/attempts 正常→`/login gui`→submit→AUTHENTICATED、1绿字、closed：**recon 12/13**（唯一 false = 已知 harness `-x downloadAssets` LanguageManager 空 `recon_hello_locale_zh`；hello zh 真客户端仍 UNVERIFIED）。`/reg` 别名字符串本轮未单列（chat `/register` 同路径 PASS；task-164 `/reg` 已 PASS）。报告 `REPORT-1.13.2-Forge.md` §task-175/181、证据 `logs\evidence-t181\`、截图 `screenshots\preview15e-1.13.2-Forge-FC330126\`（17 张）。

## 1.13.2 平台偏差摘要（必须阅读）

1. **无 Mixin 运行时**：所有拦截用 Netty pipeline 守卫（C2S 入站 allowlist、出站元数据隐私）与官方 `PlayerList#canPlayerLogin`/`setPlayerList` 完成；无 Mixin/ASM/refmap 类。
2. **`void` 未实现**、默认 `lockdown`、显式 `void` 单条 WARN + fail-safe lockdown（见上）；无任何 Java 维度注册/原版维度/远坐标替代/数据包维度文件。
3. **Tab 补全**：锁定期间整包拒绝（raw 验证无响应）；认证后原版恢复。
4. **GUI 真客户端未验证**：代码已按 1.13.2 GUI API 重写（`GuiScreen`/`GuiTextField`/`drawRect`/`drawHoveringText`/`addScheduledTask` 等），但无 1.13.2 客户端实机，渲染/点击/eye 切换仅静态+编译验证。
5. **真实 1.13.2 服务端 raw 393 已实测**：raw full 23/23、command main 26/26、fail3 8/8、meta/dup、negative-coordinate protect/mob-target、reminder/i18n、void fallback 等（数字见 VERIFICATION）。
6. 远程 JDBC（MySQL/MariaDB/PostgreSQL/H2）、真 TrueUUID 插件、真实客户端 GUI/语音/渲染未实机；SQLite 真服务端实测。SLF4J 固定 1.7.36（1.13.2 Forge 运行环境带 log4j-slf4j18-impl 无 slf4j-api，同 1.14.4 处理）。

## 已知环境观察（1.13.2 Forge 实测）

- **Snooper 崩溃（2026-12-26 已根因并修复）**：原默认 `snooper-enabled=true` 约 5 分钟崩服已定位到 Forge 1.13.2 的 overworld 自动卸载路径，**不是 `UniLoginPlayerList` 替换本身不兼容**：正常 Snooper tick6000 时 `getAvailablePlayerDat()` 成功（jar16 日志 `UniLogin Snooper-safe getAvailablePlayerDat ok (n=51)`，同一替换/同一世界）。Forge 的 `ChunkProviderServer.func_73156_b` 在 loaded-chunk map 为空时会 `DimensionManager.unloadWorld(world)`；`/setworldspawn` 改到新区域且玩家全部离开后，OVERWORLD 可被排队 → `DimensionManager.unloadWorlds` 关闭并从 `server.worlds` 移除 → 下一 tick6000 `MinecraftServer.fillSnooper → PlayerList.getAvailablePlayerDat → server.getWorld(OVERWORLD)` 走 `initWorld` 抛 `Can not hotload overworld`（原 crash 栈 + 同时段新登录 `Internal server error` 一致）。**修复**：`onServerStarting` 调 `DimensionManager.keepLoaded(DimensionType.OVERWORLD, true)`（overworld 不再被排队卸载）＋ `UniLoginPlayerList.getAvailablePlayerDat()` 的 Snooper-only try/catch 空数组兜底（只影响 `players_seen` 统计）。**默认 `snooper-enabled=true` 可直接运行，无需关闭 snooper**。详见 VERIFICATION §5.8 / §7。
- **密集 RCON `setblock`**：一次 75 连发 `setblock` 搭建测试平台时出现 `PlayerChunkMap.func_72693_b` 的 `ConcurrentModificationException`（tick world）；改为 2 条 `/fill` 后 protect 连续 13/13 稳定。未在正常登录/聊天/元数据/挖放中复现；如实记录为 1.13.2 测试环境稳定性观察。

## 目录

- `src/main/java/io/github/codfish789/unilogin/` — `UniLoginMod`、`api/`、`client/`（可选 GUI/客户端状态机）、`core/`（协议/加密/存储/运行时/配置/i18n/隔离策略）、`forge/`（事件、命令、网络、桥、Netty 守卫、`UniLoginPlayerList`）。
- `src/main/resources/` — `META-INF/mods.toml`、`pack.mcmeta`、`assets/unilogin/{i18n,ddl}`。
- `src/test/java/` — JUnit 5 测试（core 状态机/协议向量/存储/配置/隔离/提醒/登录守卫 + Forge 桥/线缆 + client reset 等）。
- `docs/` — `VERIFICATION.md`、`UX_STANDARD.md`、`contracts/`、`acceptance/`。

## 许可与作者

许可证：MITNC-1.0（SPDX: `LicenseRef-MITNC-1.0`），全文见 `LICENSE`。作者/提交者：`Codfish789 <codfish@codfish.top>`。

## 2026-12-27 vanilla UI 风格 v2 pilot（原版风格）

- 按用户确认的 vanilla v2 改写 GUI/HUD/Chat：原版 dirt 背景、原版灰按钮/黑输入框、纯白 1x 标题；HUD 大标题 gold bold（无渐变）、subtitle/actionbar 非 bold；Chat 原版前缀/色板；默认 60s / 3 attempts；Time left 底部；次按钮宽度按文本实测（158/78 逻辑）。
- 最终 HEAD `ab634c0`（`6125a5c` UI + dirt 修复）；clean build **76 tests / 20 classes**；jar 27,488,229 B SHA-256 `BFA27102249F1CA4F7EE936D0A2CEB1672E7B5872999703DADC7F4A3F53A34F7`；真客户端 854×480 first 17/17 PASS（`client-v2b-first-854.log`）；截图/详情见 `docs/VERIFICATION.md` §11。