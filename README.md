# UniLogin — 1.20.6 NeoForge

UniLogin 是一个服务端权威的登录/注册 Mod：强制未登录保护、密码认证（BCrypt-SHA256）、
GUI 加密信封（RSA-2048 OAEP-SHA-256 + AES-128-GCM）与纯原版可用的聊天命令登录双模。
本分支是 **Minecraft 1.20.6 + NeoForge 20.6.144**（FML 3.0.45）的 Universal Jar（服务端与可选客户端同一产物）。

## 版本四元组

| 项 | 值 |
| --- | --- |
| 分支 | `1.20.6-NeoForge`（orphan，独立历史） |
| 支撑版本 | MC **1.20.6**（protocol 766）· NeoForge **20.6.144**（FML 3.0.45 / Mixin 0.8.5 + MixinExtras 0.4.1）· **Java 21**（class major **65**） |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 通道 | `unilogin:auth` |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.6-NeoForge.jar`（唯一 Universal Jar） |
| 许可证 | MITNC-1.0（`LICENSE` 全文） |

## 构建

要求：**JDK 21**（`JAVA_HOME` 指向 JDK 21，例如 `C:\Program Files\Java\jdk-21.0.12.1`）、Gradle Wrapper 8.14.9。
NeoForge 20.6.144 提供 `moddev-config.json`（spec 2）/ userdev / universal，使用 **ModDevGradle `2.0.151`**
（`id 'net.neoforged.moddev' version '2.0.151'`，`neoForge { version = project.neo_version }`，NeoForm
`1.20.6-20240627.102356`，官方 Mojang 名）。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat build            # 编译 + 121 tests + Universal Jar（首次在线拉取 MC/NeoForge 元数据）
.\gradlew.bat clean build      # clean 构建（证据见 docs/VERIFICATION.md）
```

产物：`build/libs/UniLogin-1.0.0-1.20.6-NeoForge.jar`（Java 21 / major 65；内含 SQLite/H2/MySQL/MariaDB/PostgreSQL/JBCrypt，
不打包任何 Minecraft/NeoForge 类）。自动化测试：**121 tests / 15 suites**（新增 `AnchorLandingPolicyTest` 5 项、`ClientResetPolicyTest` 2 项、`MoveGuardPolicyTest` 4 项；`EventCancelabilityTest` 在 MDG test classpath 不含 MC/NeoForge 类，故本分支用 javap 审计）。
真实验证记录见 `docs/VERIFICATION.md`（含 final E2E、审计矩阵、未验证项）。

## 安装与使用

1. 将 `UniLogin-1.0.0-1.20.6-NeoForge.jar` 放入服务端 `mods/` 并启动（NeoForge 20.6.x for 1.20.6；实测 20.6.144）。
2. 首次启动生成 `config/unilogin/config.json`（默认 `isolationMode:"void"`、`chatReminderDisplay:"title"`、
   `chatReminderIntervalSeconds:10`、`authTimeoutSeconds:60`、`protection.mobTargetImmunity:true` 等）；
   数据库默认 `config/unilogin/unilogin.db`（SQLite，WAL）。
3. 纯原版/无客户端玩家直接连接即可使用：收到本地化短指引后用 `/register <密码> <确认密码>`、`/login <密码>` 认证；
   未认证期间默认进入空维度 `unilogin:void` + SPECTATOR + 硬冻结（位置包立即回锚、仅 look 保留），屏幕显示常驻渐变标题
   `[ Register ]`/`[ Login ]`、纯命令副标题与每秒刷新的 actionbar `Time left: 59s · Attempts left: 3`
   （真实剩余次数，仅 LOGIN）；认证成功后回原位置/原 gamemode。
4. 可选：客户端同时安装本 jar **且为完整 NeoForge 客户端**时，服务端在同一 `unilogin:auth` 通道下发 Challenge，
   客户端弹出模态登录/注册 GUI，提交 AES-GCM 加密信封；GUI 内可一键切回聊天命令登录。
   （**平台约束**：NeoForge 20.6 的新 payload 系统禁止向未完成 configuration 阶段通道协商的客户端发送任何 modded
   payload；raw/vanilla/其他加载器客户端只能走原版聊天命令 + title/actionbar 路径，详见「网络传输」与 VERIFICATION。）
5. 管理员命令：`/unilogin help`（`/ul` 别名），默认 OP4；见 `docs/contracts/RUNTIME.md` §6。
6. 隔离模式：`protocol.isolationMode` 默认 **`void`**（显式 `lockdown` 仍可用）；`/logout` 重锁回 void 同锚点并再次冻结；
   `/login` 回登出前位置；重锁时 air→地面锚定（见下）。

## 网络传输（1.20.6 NeoForge 实查要点）

- **线缆不变**：通道 id `unilogin:auth` 之后直接是 `wire = [messageType u8] || appFrame("ULGN"|version u16be|type u16be|fields)`，
  与 1.20.6 Fabric/Forge（及 1.20.1–1.20.4 同版本系）的应用层字节相同；无长度前缀、无 varint 序号。
- **20.6 新 payload API**：`RegisterPayloadHandlersEvent` → `event.registrar("1").optional()` →
  `registrar.playBidirectional(PAYLOAD_TYPE, UniLoginPayload.STREAM_CODEC, NetworkHandler::handle)`；
  类型 `CustomPacketPayload.Type<UniLoginPayload>`（`unilogin:auth`）；`StreamCodec<RegistryFriendlyByteBuf, UniLoginPayload>`
  直接 `writeBytes(wire)` 并做 HARD_FRAME_LIMIT 有界读取；`IPayloadContext.player()/flow()` 分发；
  出站 `PacketDistributor.sendToPlayer` / `sendToServer`。
- **平台约束（实测）**：一旦连接没有经过 NeoForge 配置阶段协商（未安装本 Mod / 原版 / raw 客户端 / 其他加载器客户端），
  NeoForge 20.6 会拒绝任何 modded payload 出站——`PacketDistributor.sendToPlayer` **以及**直接
  `player.connection.send(new ClientboundCustomPayloadPacket(payload))` 都抛
  `UnsupportedOperationException: Payload {} may not be sent to the client!`（`NetworkRegistry.checkPacket` 拦截）。
  因此本分支对这类客户端**只走原版聊天命令 + title/actionbar 路径**（`NetworkHandler.sendToPlayer` 捕获该异常、
  debug 记录后跳过 payload；引导/倒计时/保护/隔离全功能可用）；`unilogin:auth` 的 Challenge→ClientHello→ModeState/OpenGui→
  AuthSubmit→AuthResult 协议路径只对真实 NeoForge 客户端可用（本轮 **UNVERIFIED**；同 1.21.1-NeoForge 分支的实测结论）。
- 1.20.6 的入站 payload 由 NeoForge 解包后进入 `NetworkHandler.handle(payload, ctx)`（主线程），**不再**需要 20.2 的
  `ServerCommonPacketListenerImplMixin.handleCustomPayload` 拦截（该 mixin 仍保留通用发送守卫/入站无关逻辑）。
  客户端 `ClientPacketListenerMixin` 为 20.2 遗留的 client-only mixin 配置项，见 VERIFICATION 未验证项。
- `minecraft:register` adhoc 由 NeoForge 自己的通道注册/`ModdedNetwork` 系统处理；raw 探针按 1.20.6 协议自动应答
  configuration ping（库自动 pong；手工再回一次 pong 会触发 `ServerConfigurationPacketListenerImpl.handlePong` 重复
  `runConfiguration` → `IllegalStateException: Task synchronize_registries has not finished yet`，已从全部 1.20.6 探针移除手工 pong）。

## 1.20.6 / NeoForge 20.6 适配要点（与 1.20.4/1.20.2 的差异，均经编译/运行确认）

- **Java 21 / major 65**；`META-INF/mods.toml` → **`META-INF/neoforge.mods.toml`**（NeoForge 20.5+ 改名）；FML 3.0.45
  的 `loaderVersion="[3,)"`；`[[dependencies]]` 的 `modId="neoforge"` `versionRange="[20.6.0,20.7)"`（`type="required"` 仍适用）；
  两个 `[[mixins]]` 配置；`compatibilityLevel: JAVA_21`；`pack.mcmeta` `pack_format: 34`；`pack.mcmeta`/mods 资源展开路径已更新。
- **事件 API 变化**：`TickEvent` 拆分为 `net.neoforged.neoforge.event.tick.ServerTickEvent.Post`（`getServer()`）与
  `PlayerTickEvent.Post`（`getEntity()`）；客户端 `net.neoforged.neoforge.client.event.ClientTickEvent.Post`。
  `EntityItemPickupEvent` → `ItemEntityPickupEvent.Pre`（`setCanPickup(TriState.FALSE)`）；`PlayerSleepInBedEvent` →
  `CanPlayerSleepEvent`（`setProblem(Player.BedSleepingProblem.OTHER_PROBLEM)`）。`LivingAttackEvent`/`LivingHurtEvent`/
  `LivingDamageEvent`/`LivingChangeTargetEvent`/`PlayerContainerEvent.Open` 等仍存在（`ICancellableEvent` 判定见审计）。
- **1.20.6 包变化**：`ServerboundEntityTagQueryPacket` / `ServerboundBlockEntityTagQueryPacket` 更名（+`Packet` 后缀）；
  `ServerboundPingRequestPacket` 移到 `net.minecraft.network.protocol.ping`；**新增** `ServerboundDebugSampleSubscriptionPacket`
  → `handleDebugSampleSubscription` 已加入锁定 C2S deny（**42 项** deny 集 + 8 项 allow；`IsolationSecurityPolicy` /
  `ServerGamePacketListenerImplMixin` 同步）。`ServerboundContainerSlotStateChangedPacket` 在 1.20.6 仍存在（已 deny）。
  `ClientboundResetScorePacket`（1.20.3+）可用 → `/logout` 清除分数用 `ClientboundResetScorePacket(owner, objectiveName)`
  （1.20.2 则为 SetScore REMOVE 的旧参数序；本分支不再需要该兼容）。
- **`ResourceLocation`**：1.20.6 仍用 `new ResourceLocation(ns, path)`（`fromNamespaceAndPath` 为 1.21+）。
- **`ItemStack`/NBT**：沿用 1.20.4 的 data-component 时代的 `ItemStack.save(RegistryAccess)`/`NbtIo`（已在 1.20.6 编译并通过）。
- **task-139/143 新增修复**（与 1.20.6-Forge/Fabric WIP 对齐）：
  - **锚点落地 `safeAnchorY`**（`IsolationPolicy.safeAnchorY`：从当前 Y 向下最多 24 格找最高的“实心非液体 + 上方 2 格可通行”方块，
    返回地面+1；无安全列回退原 Y）。用于 `Protection.snapshotAnchor`（join/relock/respawn 的 lockdown 锚点）与
    `enterVoidIsolation` 保存的 void 返回锚点（`isolationReturnY`）→ 空中 `/logout` / 空中登录不会悬空被 vanilla
    “moved wrongly” 踢；虚空 grid 固定点（y=100）不受影响。`AnchorLandingPolicyTest` 5 项。
  - **`protection.mobTargetImmunity`（默认 true）** 现在真正门控 `onTarget` 与 `clearLockedTargets`（该键在 1.20.4 已有但未使用）；
    锁定时每 **8 tick** 再扫一次（`onPlayerTick`，`(tickCount & 7)==0`），范围 64 格；除 `Mob.getTarget`/Brain `ATTACK_TARGET`/
    `getLastHurtByMob` 外，还清 `NeutralMob` 的 persistent anger（`getPersistentAngerTarget`/`setPersistentAngerTarget(null)`、
    `setRemainingPersistentAngerTime(0)`）与 Brain `ANGRY_AT`（UUID）记忆。
  - **同 JVM 重连 hello reset**（客户端状态机）：`core/client/ClientResetPolicy.shouldResetOnJoin(authenticated, helloSent,
    hasChallenge)`；`ClientBootstrap.onLoggingIn` 改为**只在尚无 Challenge/hello 状态时**防御性 `resetState()`（修复
    “play-packet Challenge 已被处理，JOIN 回调无条件 reset 把已接受 Challenge/ClientHello 冲掉”的时序缺陷）；
    `tickClient` 在无 connection/player 时重置 stale 的 helloSent/challenge/authenticated/kickPending/pendingRequestId，
    使同 JVM 内 kick/断开后的下一次连接首个 Challenge 能重新触发 ClientHello。`ClientResetPolicyTest` 2 项。
- **task-167 P0 热修（真实 1.20.6 NeoForge 客户端 overworld `/logout` → `Invalid move player packet received` 被踢）**：
  - 根因：`ServerGamePacketListenerImplMixin.unilogin$guardMovePlayer` 的 `@Inject(HEAD)` 在 **Netty 线程**（vanilla
    `PacketUtils.ensureRunningOnSameThread` 之前）执行；真客户端 `/logout`→void 时有一个在途旧位置 MOVE 包，守卫在 Netty 线程
    调用 `onLockedMove`→`connection.teleport`，与服务线程 relock 的 `teleport()` 并发 `++awaitingTeleport`（丢失更新），
    发出两个 **同 id** 的 `ClientboundPlayerPositionPacket`（实测 id=9 ×2）→ 客户端两次 `accept_teleportation(9)`；
    第一次清空 `awaitingPositionFromClient`，第二次命中 vanilla `handleAcceptTeleportPacket` 的
    `id==awaitingTeleport && awaitingPositionFromClient==null` → `disconnect("Invalid move player packet received")`。
    日志里的 `returned to overworld` 是断开后 `onDisconnect → onPreDisconnectRestore → restoreFromVoid` 的预断开恢复（栈已证）。
  - 修复：新增纯策略 `core/isolation/MoveGuardPolicy`（`PASS` / `DEFER_TO_SERVER_THREAD` / `HANDLE_NOW`）+ `MoveGuardPolicyTest` 4 项；
    `guardMovePlayer` 只在**服务线程**才 cancel + `onLockedMove`；Netty 线程直接返回，让 vanilla `ensureRunningOnSameThread`
    重新调度到服务线程（届时守卫再执行）→ 所有连接/传送状态只在服务线程变动。`unilogin.debug.move` 可开诊断日志。
  - 次生（同一真客户端跑出的第 2 个失败）：`/logout`（CHAT 兼容客户端）→ `issueChallenge` 为抑制 no-client grace guide 把
    `graceDelivered=true`，而 `tickReminders.chatActive = graceDelivered || mode==CHAT` → `/login gui` 切 GUI 并 `clearTitle`
    后，`tickReminders` 又因 `!titleShown` 重发整组持久 title → `nv_login_gui_clears_hud` 失败。修复：`suppressNextGuide`
    分支只在 `!clientCompatible`（no-hello/vanilla）时置 `graceDelivered=true`；`graceStartTick=-1` 已足以抑制延迟 guide。
  - 真客户端复测（client-e2e harness `neoforge-preview14c-1206`，`nv_void_main`）：**50/50 PASS, 0 fail**（修复前 29/1 在
    `/logout` 处 Invalid move 被踢；同线程修复后 49/1 仅剩 login-gui-HUD；graceDelivered 修复后 50/50）；含：`/logout`→void+Login
    title/actionbar、错密 2→1、`/login gui` 打开并清 HUD、GUI 登录→overworld 可动（moved=4.92）、GUI `/logout` 重开 AuthScreen、
    第 3 次错密 DisconnectedScreen/KICK。证据 `docs/evidence/realclient-p17-*`。
- 其余 1.20.4 retrofitted 能力原样保留：默认 void + 硬冻结/look-only；actionbar + 命令副标题 + i18n 10 语种 167 键并集
  + lang 10×85；pre-void 出站闸门（含 chunk batch 流控放行）；锁定态其他玩家信息过滤 + 认证 resync + `/logout`
  主动清除 Team/Score/Objective/display/BossBar/PlayerRemove；42→ 危险 C2S 处理器 deny-by-default；真实 root 别名；locale
  事件驱动刷新；`BlockResync`；客户端本地 ghost/移动冻结（`MovementInputUpdateEvent` 在 1.20.6 仍为 `LocalPlayer.aiStep`
  输入更新后的客户端事件；真实客户端未验，见 UNVERIFIED）。

## 安全审计（2026-12-26，跨 1.20.1 / 1.20.2 / 1.20.4 / 1.20.6 NeoForge）

- 全部 `Protection` 的 `setCanceled(true)` 代码点逐一 javap 实查——**1.20.6 共 18 个取消点，全部实现 `ICancellableEvent`**
  （`EntityTravelToDimensionEvent`、`ServerChatEvent`、`CommandEvent`、`PlayerInteractEvent$RightClickBlock/$RightClickItem/
  $LeftClickBlock/$EntityInteract/$EntityInteractSpecific`、`AttackEntityEvent`、`LivingAttackEvent`、`LivingHurtEvent`、
  `LivingDamageEvent`、`LivingChangeTargetEvent`（BEHAVIOR_TARGET 分支）、`EntityMountEvent`、`BlockEvent$BreakEvent`、
  `BlockEvent$EntityPlaceEvent`、`ItemTossEvent`、`PlayerSetSpawnEvent`）；`PlayerContainerEvent$Open` 非可取消（用
  `closeContainer()`）；客户端包 `.setCanceled(` 0 处；`onPickup`/`onSleep` 已改用非取消 API（`setCanPickup(TriState.FALSE)`、
  `setProblem`）。
- `LivingChangeTargetEvent`：`BEHAVIOR_TARGET`（`StartAttacking` → `MemoryAccessor.set(Optional.of(null))` 会 NPE）→
  `setCanceled(true)`；`MOB_TARGET`（`Mob#setTarget`）→ `setNewTarget(null)`。
- `clearLockedTargets`（join/`/logout` + 每 8 tick）清 Mob target、Brain ATTACK_TARGET、lastHurtByMob、NeutralMob anger、
  ANGRY_AT；认证后自动恢复目标获取。
- 1.20.1/1.20.4 hotfix 见各自 VERIFICATION §15/§13；本分支审计证据 `docs/evidence/event-cancelability-audit.txt`。

## 当前验证状态（摘要，详见 `docs/VERIFICATION.md`）

- **2026-12-26 task-232**：auth 元数据恢复前加 **metadata-only pre-clear**（team remove / 每 objective score reset + remove / 全 display slot null / viewer bossbar remove），join-time 预置同名 team/objective 时恢复幂等；新增 `MetadataRestoreOrderTest`；**123 tests**；raw 73/69/97 全过；join-time 预置 meta 锁定可见性静态核查未发现泄漏；**真客户端 task-243：90/90 PASS（metapre 20/20 + meta 20/20 + main 50/50，无 join-time leak、register 不断线、恢复/清/复全过）**；详见 `docs/VERIFICATION.md` §14/§14.4。

- `gradlew clean build`（task-167 后）：BUILD SUCCESSFUL；**121 tests / 15 suites / 0 failures**；最终产物 23,871,525 B / SHA-256 `391CFA7B8B08221804D3B77C90E61A6D1C899BA3E0A3F34E3BFF48A08164B874`（E2E/真客户端实测 jar `FFC27A78…` 与其 4912 个 ZIP entry 的 CRC/大小逐一相同）；详见 VERIFICATION §13 与
  `docs/evidence/static-checks.txt`（major 65、无 MC/NeoForge 类、i18n 10 语种 167 键并集 0 差异 + lang 10×85 0 差异）。
- 真实 **NeoForge 20.6.144 + Java 21 Dedicated Server**（MC 1.20.6、flat 预设带 layers、port 25962、RCON 25963）以最终 jar 启动成功：
  `payload unilogin:auth registered (optional, play, bidirectional, version 1, raw wire body)`、`commands registered`、
  `storage ready`、`server core started`、`Done`；无 mixin 应用错误。
- 真实 raw 766 E2E（minecraft-protocol 1.68.0；**无客户端/vanilla 路径**）：raw73 16、raw69 28、raw69-zh 24（hello-only
  4 项因平台约束 SKIP 并单列 note）、raw76 17、raw81 16、raw82 8、raw97 10、raw38 chat 13、interval0 4、anchor-void 5、
  anchor-lockdown 4、mob 3、lockdown-raw69 28、command main/fail3/timeout …（逐项数字见 VERIFICATION §5 表）。
- **真实 1.20.6 NeoForge 客户端（task-167）**：client-e2e harness 的 `nv_void_main` **50/50 PASS**（协议协商→AuthScreen、void 冻结 9 项、`/register`→overworld 可动、`/logout`→void+Login HUD（P0 修复）、错密 2→1、`/login gui` 打开+清 HUD、GUI 登录→overworld 可动、GUI `/logout` 重开 AuthScreen、第 3 次错密 DisconnectedScreen/KICK）。证据 `docs/evidence/realclient-p17-fix4-*`。
  **仍未实机验证**：`nv_zh` / `nv_lock`（lockdown）/ 双人 meta / blocks 场景的本轮复测（client-e2e task-162 后续复测）、其他语种视觉、跨加载器实机、外部 DB/正版/非回环 IP 等；raw 客户端仍无法走 `unilogin:auth`（NeoForge 20.6 平台禁止向未协商客户端发 modded payload）→ 该协议路径现由真实 NeoForge 客户端 `nv_void_main` 实测覆盖。详见 VERIFICATION §10/§13。

## 契约与文档

- 契约副本：[docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md)、[PROTOCOL.md](docs/contracts/PROTOCOL.md)、
  [SCHEMA.md](docs/contracts/SCHEMA.md)、[API.md](docs/contracts/API.md)、[RUNTIME.md](docs/contracts/RUNTIME.md)、
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md)、[protocol-vectors.json](docs/contracts/protocol-vectors.json)。
- 增补体验标准：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)（main 文件级副本）；retrofit 清单：[docs/RETROFIT_CHECKLIST.md](docs/RETROFIT_CHECKLIST.md)。
- 分支契约声明：[CONTRACT.md](CONTRACT.md)；验收基线：[docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)。
- 真实验证记录：[docs/VERIFICATION.md](docs/VERIFICATION.md)。
- 公共 API 包：`io.github.codfish789.unilogin.api`（`UniLoginAPI`、枚举、事件、`spi.PremiumVerifier`）。

## 许可证

MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），完整原文见 [LICENSE](LICENSE)。作者：Codfish789 &lt;codfish@codfish.top&gt;。
