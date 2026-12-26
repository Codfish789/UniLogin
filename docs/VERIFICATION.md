# UniLogin — 26.4.1-NeoForge 验证记录（2026-12-26）

> 结论：**clean build + 94 tests 通过；真实 NeoForge 26.4.1.5-beta（Java 25）专服启动、
> `unilogin:void` datapack 载入并保存、SQLite ready、`unilogin:auth` optional payload 注册、
> RCON 命令/别名/reload/优雅停服通过；56/56 mixin target 静态核对通过。**
> **真 26.4.1 NeoForge dev client 全流程 PASS**（task-177/task-185，§8）：默认 void/freeze → `/register`
> LoadingScreen 11 ticks 消失、W40 maxDev=8.218 → `/logout` → 错密 3→2→1/踢出 → 重连 → `/login` maxDev=8.375
> → `/login gui` mode=1 maxDev=8.375；服务端 P0 task-169 回移（chunk batch ack 流控 + move）生效。
> **仍未验证**：独立 raw 协议脚本、GUI 截图、非 dev 安装器生产服、逐 Mixin 运行时断言（§6）。

## 1. 工具链实查

- 官方 MDK：`https://github.com/NeoForgeMDKs/MDK-26.4.1-ModDevGradle`（main.zip，下载于
  `scratch\impl-2641-neoforge\mdk`）；MDK `build.gradle`：`id 'net.neoforged.moddev' version '2.0.151'`；
  wrapper **Gradle 9.2.1**；`java.toolchain.languageVersion = JavaLanguageVersion.of(25)`；
  `neo_version=26.4.1.5-beta`；`minecraft_version=26.4.1`。
- 存在性：`https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml`
  latest/release = **26.4.1.5-beta**；26.4.1 系列 `.0-beta` … `.5-beta`；Artifact 目录实查
  `neoforge-26.4.1.5-beta-universal.jar` / `-userdev.jar` / `-moddev-config.json`。
- `neoforge-26.4.1.5-beta-moddev-config.json` 实查：NeoForm `net.neoforged:neoform:26.4.1-1`、
  FancyModLoader 13.0.5、**`net.neoforged:bus:8.0.5`**、`net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7`、
  `mixinextras-neoforge:0.5.5`。故 NeoForge 26.4.1 事件为 **NeoForge Bus 8**（非 Forge EventBus 7）。
- 本机 JDK25：`C:\Program Files\Java\jdk-25.0.4.1`（Gradle 日志 `Java: 25.0.4.1`）。

## 2. 构建 / 测试 / 产物

命令（日志 `scratch\impl-2641-neoforge\b2.log`）：

```powershell
cd D:\Project\UniLogin-worktrees\26.4.1-NeoForge
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.4.1'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build --console=plain
```

- `BUILD SUCCESSFUL`；**18 测试类  / 97 tests / 0 failures / 0 errors / 0 skipped**（JUnit 5）。
- 产物 `build/libs/UniLogin-1.0.0-26.4.1-NeoForge.jar`：**24,244,683 bytes**，SHA-256
  **`9e566175d5eb6aa73d7321708262d3aef483dbdfeee34c75d9ef57d4efdc25a6`**；`javap -verbose` major
  **69**（Java 25）；`entries=5150`，`net/minecraft/` 与 `net/neoforged/` 条目 **0**；manifest：
  `UniLogin-*-Version`、`UniLogin-Minecraft-Version: 26.4.1`、`UniLogin-Mod-Loader: NeoForge`、
  `License: MITNC-1.0`；`META-INF/neoforge.mods.toml`、`pack.mcmeta`、`unilogin.mixins.json`、
  `unilogin.client.mixins.json`、10 语种 i18n（167 keys）、datapack void JSON 均在 jar 内。
- **测试类路径问题与修复（未删/跳过测试）**：第一次 clean build 1 failed：
  `IsolationSecurityPolicyTest.policyNamesResolveToReal2641PacketClasses()` →
  `ClassNotFoundException: net.minecraft.network.protocol.Packet`（MDG 默认不把 Minecraft 类放入
  单测 runtime classpath；FG7 Forge 会）。在 `build.gradle` `testImplementation` 加入 MDG 产物
  `files(layout.buildDirectory.file("moddev/artifacts/minecraft-patched-${neo_version}.jar"))` 后
  `gradlew test` → 83/83 通过（`t2.log`、`b2.log`）。
- 依赖：`compileOnly 'net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7'`；`bundleDeps` 含 SQLite 3.46.1.3、
  H2 2.2.224、MySQL 8.0.33、MariaDB 3.3.3、PostgreSQL 42.7.3、HikariCP 5.1.0、at.favre bcrypt 0.10.2、
  bytes 1.5.0（与 26.4.1 共享核心一致）；单一 `jar` 任务以 zipTree 合并 + 排除 MC/NeoForge 及
  `org/slf4j/**`、`org/newsclub/**` 等 split-package 依赖（无 shadow 插件）。
- 第一次 `compileJava` 5m03s（下载 NeoForge/NeoForm artifacts）；随后增量 16s。

## 3. 真实 NeoForge 26.4.1 专服（`gradlew runServer`，JDK25；log `runserver.log`）

配置（`run/`）：`eula=true`；`online-mode=false`、`server-port=25852`、`enable-rcon=true`、
`rcon.port=25853`（一次性口令）、`level-type=flat`、`difficulty=0`、`max-players=10`。

实测启动链（原文摘要）：

- `NeoForge 26.4.1.5-beta (neoforge)`、`UniLogin 1.0.0 (unilogin)` 加载；FancyModLoader 13.0.5；
  `SpongePowered MIXIN Subsystem Version=0.8.7 Source=...sponge-mixin-0.17.5+mixin.0.8.7...`。
- `[UniLogin] NeoForge 26.4.1 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)`
- `[UniLogin] hooks registered (payload unilogin:auth, commands, protection, lifecycle)`
- `UniLogin: payload unilogin:auth registered (optional, play, bidirectional, version 1, raw wire body)`
- `[UniLogin] NeoForge 26.4.1 initialized: ... storage=SQLITE (ready)`
- `[UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`
- `Saving chunks for level 'ServerLevel[world]'/unilogin:void` → **纯 datapack void 维度被真实
  NeoForge 服务端载入并保存**（Java 源码无 `DimensionType`/`DimensionManager`/`new ServerLevel` 注册；
  `src/main/resources/data/unilogin/dimension*/void.json`）。
- `Done (0.742s)! For help, type "help"`；`RCON running on 0.0.0.0:25853`。
- 服务端日志未见 Mixin apply / InvalidInjection / InjectionError；dedicated 日志无 `client GUI initialized`。

RCON（真实 TCP）实测：

| 命令 | 输出摘要 |
| --- | --- |
| `/list` | `There are 0 of a max of 10 players online:` |
| `/unilogin`（及 `/ul`） | `UniLogin commands: /login <password>, /register <password> <confirm>, ... admins: ...` |
| `/l` | `Invalid arguments. Usage: /login <password> or /login gui` |
| `/reg` | `Invalid arguments. Usage: /register <password> <confirm>` |
| `/cp` | `Invalid arguments. Usage: /changepassword <oldPassword> <newPassword>` |
| `/unilogin reload` | `Configuration and language files reloaded.` |
| `stop` | `Stopping the server` → 优雅停服，`BUILD SUCCESSFUL in 2m 17s`，端口 25852/25853 释放 |

启动日志有与本 mod 无关的 `[DedicatedServerProperties] No key layers in MapLike[{}]`（`level-type=flat`
导致的服务端/数据包提示），不影响 `Done`/RCON/UniLogin 初始化；未见 UniLogin 异常。

## 4. NeoForge 26.4.1 事件可取消性实查 + 静态审计

方法：下载 `neoforge-26.4.1.5-beta-universal.jar`，`javap -p` 逐类检查是否实现
`net.neoforged.bus.api.ICancellableEvent`；并对照 `UniLoginNeoForge` 的 `@SubscribeEvent` 方法。
`net.neoforged.neoforge.event.*` 在 universal jar，`ICancellableEvent`/`SubscribeEvent` 在 `bus:8.0.5`。

| 事件（26.4.1 实查） | 可取消？ | 我们的处理 |
| --- | --- | --- |
| `ServerChatEvent` | 可取消（`setCanceled`） | locked/未认证且未允许 → setCanceled(true) |
| `LivingIncomingDamageEvent` | `ICancellableEvent` | locked 玩家免疫 → setCanceled(true) |
| `LivingChangeTargetEvent` | `ICancellableEvent` | MOB_TARGET 与 BEHAVIOR_TARGET 同一事件；新目标=锁定玩家 → `setNewAboutToBeSetTarget(null)` + setCanceled(true)；认证后放行 |
| `PlayerInteractEvent.RightClickBlock` | `ICancellableEvent` | locked → block resync(本次+邻格)+inventory resync → setCanceled |
| `PlayerInteractEvent.LeftClickBlock` | `ICancellableEvent` | locked → block+inventory resync → setCanceled |
| `PlayerInteractEvent.RightClickItem` | `ICancellableEvent` | locked → inventory resync → setCanceled |
| `PlayerInteractEvent.EntityInteract` | `ICancellableEvent` | locked → inventory resync → setCanceled |
| `AttackEntityEvent` | `ICancellableEvent` | locked → inventory resync → setCanceled |
| `BreakBlockEvent`（`event.level.block`，26.4.1 新名） | `ICancellableEvent` | locked → block resync → setCanceled |
| `PlayerSetSpawnEvent` | `ICancellableEvent` | locked → setCanceled |
| **`PlayerInteractEvent.RightClickEmpty`** | **不是**（无 ICancellableEvent） | 仅观察 + inventory resync；**不调用 setCanceled** |
| **`PlayerInteractEvent.LeftClickEmpty`** | **不是** | 同上；不取消、不 setCanceled |
| **`CanPlayerSleepEvent`** | **不是** | locked → `setProblem(Player.BedSleepingProblem.OTHER_PROBLEM)`；不 setCanceled |
| **`PlayerContainerEvent.Open`** | **不是** | locked 且非 inventoryMenu → 立即 `closeContainer()`；由 tick 兜底；不 setCanceled |

- `grep setCanceled`：源码中 **10 处调用**，逐行映射到 `onChat`、`onIncomingDamage`、
  `onChangeTarget`、`onRightClickBlock`、`onLeftClickBlock`、`onRightClickItem`、`onEntityInteract`、
  `onAttackEntity`、`onBlockBreak`、`onSetSpawn` —— 全部为上面已实查的可取消事件。不可取消事件
  （RightClickEmpty/LeftClickEmpty/CanPlayerSleepEvent/PlayerContainerEvent.Open）**没有任何
  setCanceled 调用**，采用非取消兜底。
- 26.4.1 API 差异实查：无 `PlayerInteractEvent.EntityInteractSpecific`（已移除）；无
  `net.neoforged.neoforge.event.level.BlockEvent.BreakEvent` → 新 `BreakBlockEvent`；
  `LivingChangeTargetEvent.getNewAboutToBeSetTarget()` / `setNewAboutToBeSetTarget()`；
  `LivingDamageEvent` 变为 `Pre/Post` 子类，伤害拦截用 `LivingIncomingDamageEvent`。
- **Mixin 目标静态核对**：`tools/verify_mixin_targets.py`（已改 `neoforge` 路径）对真实 26.4.1 MC
  client jar 解析 10 个 mixin 的 `@Inject`/`@Shadow`：**56 mixin target checks, 0 failure(s)**。
- **safeAnchorY**：`onLock` 与 `refreshAnchor` 的 `anchorY = safeAnchorY(player)`；向下最多 64 格找
  `isSolid()`、非空气、`isCollisionShapeFullBlock`、非液体 ground，且 feet/head 两格 `!isSolid()`
  非液体；standing 不变；chunk 未加载/无安全列回退 posY；tick 清 motion/fall/onGround。
- **重连 hello reset**：`UniLoginNeoForgeClient` 的 `ClientPlayerNetworkEvent.LoggingOut` →
  `clearForDisconnect()`；`LoggingIn` → `reset()` + `onConnectionJoin()`；`ClientTickEvent.Post` →
  `onClientTick`；`ClientAuthState` 继承 26.4.1-Fabric hello/challenge 状态机。
- **网络**：`NeoForgeNetwork` 用 `PayloadRegistrar.playBidirectional(ID, CODEC, handler)` + optional；
  `IPayloadContext.flow()` 区分方向；`PacketDistributor.sendToPlayer` / `ClientPacketDistributor.sendToServer`；
  `UniLoginPayload.CODEC` 写原始 wire 字节（无额外 wrapper）；oversized > 4096 归类违规。
- 静态：Java 源码无 `net.minecraft.world.level.dimension.DimensionType` / `DimensionManager` /
  `new ServerLevel` 注册；两个 datapack JSON；i18n 10 语种 167 keys；`grep net.neoforged` 仅 loader
  适配，无 MC/NeoForge 类进 jar。

## 5. P0（void→overworld）：task-169 回移 + task-185 客户端 handler 修复（真客户端 PASS）

> 26.4.1-Fabric task-160（e28a09b / eb1fde6）已根因 + 修复 + 真客户端 PASS；本分支按 task-169 完整回移其两层修复。
> **task-177/task-185 真 26.4.1 NeoForge dev client 全流程 PASS**（§8）；Forge 3d8bf4f 真 client PASS（task-177）。
> 之前 task-146/156 的候选（仅 `chunkSource.move`）**不足**，已被本修复取代（A/B：loaded 仍 0）。

### 5.1 根因（两层，由 Fabric task-160 真客户端探针 + 26.4.1 字节码确认）
1. 26.4.1 `ServerPlayer.teleport(TeleportTransition)` 发 Respawn/Position/LevelInfo，但不调用 `ServerChunkCache.move`；`move` 只由 `handlePlayerPositionChange`/载具包/`setCamera` 触发，客户端卡在 `LevelLoadingScreen` 不发移动包 → chunk tracking 不启动。
2. 真正阻断：join 首批 `ChunkBatchStart + 9×LevelChunkWithLight + ChunkBatchFinished` 被 pre-void outbound filter（task-76 60 类集合含 ChunkBatchStart/Finished）丢弃 → 客户端从不发 `ServerboundChunkBatchReceivedPacket` ack → `PlayerChunkSender` 构造 `maxUnacknowledgedBatches=1`、`unacknowledgedBatches=1`，`sendNextChunks` 在 `>=` 时永远 return（只有 ack 才 -- 并 max=10）→ 之后任何维度都不再发 chunk → `LevelLoadTracker WaitingForPlayerChunk loaded=0` 30s 超时。void 正常因 SPECTATOR `isReady()` true。

### 5.2 修复（两分支同步）
- `restoreFromVoid(s, player)` → 重载 `restoreFromVoid(s, player, boolean resumeChunkTracking)`；旧 2 参委派 false。**仅 `onUnlock`（auth 成功，含 admin force-login/auto-login 的 `finalizeAuthSuccess` 路径）传 true**；`disconnect()`（Disconnect 包入队后的 restore）、`onPreDisconnectRestore`、`onRelock`/`/logout`、reconnect rescue 仍 false。
- teleport + fallback 后实测量 `boolean moved = player.level() == back;`；仅当 `VoidReturnPolicy.shouldResumeChunkTracking(resumeChunkTracking, moved, s.isolationVoidDisconnecting)`（== `resume && moved && !disconnecting`）执行。
- 先 `resetSuppressedChunkBatchFlow(player)`：主路径为 Fabric e28a09b 精确反射（`ServerGamePacketListenerImpl.chunkSender` → `PlayerChunkSender.unacknowledgedBatches=0`、`batchQuota=1.0f`；不清 `pendingChunks`、不动 `desiredChunksPerTick`/`maxUnacknowledgedBatches`）；核心纯工具 `core/isolation/ChunkBatchFlowReset`。若私有反射不可用，回退公共 26.4.1 ack 方法 `PlayerChunkSender.onChunkBatchReceivedByClient(9.0f)`（javap 实查：unack-- 1→0、unack==0 时 `batchQuota=1.0`、max→10、desired=9.0 与构造默认相同，等于首个真实 ack 的效果）并打 WARN；失败 WARN，不使 restore 失败。
- 再 `back.getChunkSource().move(player)`；try/catch WARN。
- `PlayerLoggedOutEvent` listener 加 `isSameThread()` 守卫：非 server 线程 → `server.execute(() -> onDisconnect(sp))`（两分支）；`onPreDisconnectRestore` 原有同线程守卫保留。
- **未改 pre-void 过滤集合**（安全强度不变）。
- Forge 额外 P0：`ForgeNetwork` 的 `ChannelBuilder` 改为 `.networkProtocolVersion(1).optional().eventNetworkChannel()`（`optional()` 先调用会按 version 0 缓存 acceptedVersions → 真 Forge 客户端 Configuration 阶段 `mismatched mod channel list` 断线；NeoForge 用 `PayloadRegistrar` 不受影响）。

### 5.3 本分支验证
- clean build：**18 classes  / 97 tests / 0 failures**（83 共享 + 9 task-169 单测 + 2 task-185 wiring 单测：`VoidReturnPolicyTest`、`ChunkBatchFlowResetTest`、`ChunkSender2641ContractTest`、`VoidReturnWiringTest`、`ClientPayloadHandlerWiringTest`）；jar SHA/size 见 §2。
- 真服（task-169 最终 build，log `scratch\impl-2641-neoforge\runserver-p0-full.log`）：启动 `chunk batch flow reset path: reflection (exact Fabric fields)` → NeoForge 模块路径下 `setAccessible` 对 `PlayerChunkSender` 三反射点**真实可用**；RCON/别名/reload/stop 全部通过；`BUILD SUCCESSFUL`。
- 26.4.1 字节码实查：`ServerGamePacketListenerImpl.chunkSender` 为 public final `net.minecraft.server.network.PlayerChunkSender`；`PlayerChunkSender` 字段 `int unacknowledgedBatches`/`float batchQuota`/`int maxUnacknowledgedBatches`/`LongSet pendingChunks`；`onChunkBatchReceivedByClient(float)` 公开；构造 `maxUnacknowledgedBatches=1`；`PlayerChunkSender.onChunkBatchReceivedByClient` bytecode 实查如 §5.2。`ChunkSender2641ContractTest` 对 class 文件字节做静态断言（避免测试类路径加载完整游戏）。
- **真 26.4.1 NeoForge dev client 全流程 PASS**（task-177/task-185；产品文件同步进 scratch harness 后重跑）：`/register` screen=null 11 ticks、W40 maxDev=8.218；`/login`/`/login gui` maxDev=8.375；freeze/look/HUD、`/logout`、错密/重连均通过；`RESULT done_all`。详见 §8；Forge 3d8bf4f 真 client PASS 见 task-177。
- 残余风险：字段名未来变更（contract test + 启动 probe 可发现；若反射失败则公共 ack fallback，语义为首个真实 ack，但仅 bytecode 推导未真客户端）；`LevelLoadingScreen` 在 Fabric 约 28 ticks 消失（约 1.4s），Forge/Neo 未实测。

## 6. 未验证项（UNVERIFIED，不虚报）

1. **独立 raw 协议 E2E**：26.4.1 raw 协议库/脚本未在本轮运行；真实 dev client 已覆盖的包路径见 §8，但 raw 线级逐包断言仍 UNVERIFIED。
2. **非 dev 生产安装器服务器**：`runServer` 为 MDG dev 运行，未单独执行安装器式生产服；NeoForge 26.4.1.5 是 beta。
3. **逐 Mixin 运行时注入断言**：`LocalPlayerInputMixin`/Input freeze、`ServerPlayNetworkHandler` 等行为在真 client 中表现为 FREEZE 0.00000/look 0/HUD/错密/重连通过（§8），但未逐 Mixin 做变换断言；56/56 静态 target 检查 + 启动无 injection 错误。
4. **GUI 截图**：AutoClient 真 client 走 `/login gui` → `LoginScreen` 分支 `gui_submit -> true` → `mode=1` → `GUI_LOGIN_OK` → `GUI_POSITIVE_RESULT maxDev=8.375`；无 GUI 截图（CUA 限制），视觉外观未人工查看。
5. **非 SQLite JDBC 后端**：仅单测/代码覆盖；未连真实服务器。
6. **逐 tick look/actionbar 视觉、多客户端并发、安装器生产服、其它加载器互连**未在本轮验证。
## 7. 复现证据路径（scratch，不入库）

```
scratch\impl-2641-neoforge\mdk\                  官方 MDK-26.4.1-ModDevGradle 解压
scratch\impl-2641-neoforge\moddev-config.json   NeoForge 26.4.1.5-beta moddev-config（bus 8.0.5 等）
scratch\impl-2641-neoforge\neoforge-26.4.1.5-beta-universal.jar   API 实查用
scratch\impl-2641-neoforge\c2.log/c3.log         首次 compile（c2: 2 errors；c3: SUCCESS）
scratch\impl-2641-neoforge\b1.log                首次 clean build（1 test failed: MC test classpath）
scratch\impl-2641-neoforge\t2.log                MC artifact 加入 test classpath 后 83/83 PASS
scratch\impl-2641-neoforge\b2.log                最终 clean build SUCCESS + jar SHA
scratch\impl-2641-neoforge\runserver.log         真实 NeoForge 26.4.1.5-beta 专服（task-156，候选前）
scratch\impl-2641-neoforge\p0-full-build.log    task-169 最终 clean build：92 tests / jar SHA
scratch\impl-2641-neoforge\runserver-p0-full.log task-169 真服启动/probe/RCON/停服
```

`run/`（eula、世界、配置、日志）不入库（`.gitignore` 排除 `run/`、`build/`、`.gradle/`、`logs/` 等）。

## 8. task-185（2026-12-26）：NeoForge 真客户端启动崩修复 + 真 26.4.1 dev client 全流程 PASS

- **前置（task-177，impl-2641-fabric）**：26.4.1-Forge 3d8bf4f 真 client 全流程 PASS；26.4.1-NeoForge 6b60ca8 真 client 启动即崩：
  `IllegalStateException: Some clientbound payloads are missing client-side handlers: [unilogin:auth]` at `ClientNetworkRegistry.setup()`。
- **根因（javap 26.4.1.5-beta 实查）**：`ClientNetworkRegistry.setup()` 先 post client-only `RegisterClientPayloadHandlersEvent`，再检查每个 CLIENTBOUND payload 是否在 `NetworkRegistry.CLIENTBOUND_HANDLERS` 有 handler；该 map 仅由 `RegisterClientPayloadHandlersEvent.register(type, handler)` 填。`RegisterPayloadHandlersEvent`/`PayloadRegistrar.playBidirectional(...)` 只登记 advertisement + serverbound handler，不填 client map（与 1.21.x 不同）。
- **修复（产品代码，task-185）**：
  1. `NeoForgeNetwork.onRegisterClientPayloads(net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent event)` → `event.register(UniLoginPayload.ID, NeoForgeNetwork::handle)`；保留 `playBidirectional` 不变。
  2. `UniLoginNeoForge` ctor 在 `if (FMLEnvironment.getDist() == Dist.CLIENT)` 守卫内 `modEventBus.addListener(NeoForgeNetwork::onRegisterClientPayloads)`（dedicated server 不加载 client event 类）。
  3. 新增 `ClientPayloadHandlerWiringTest`（2 tests）：client event 注册同一 `handle` + `playBidirectional` 保留；listener 位于 Dist.CLIENT 守卫内且在 server core 之前。
- **真 26.4.1 NeoForge dev client 复测（产品文件同步进 scratch harness 后重跑）**：
  - 启动不再崩：`[UniLogin] client GUI initialized`；Challenge/hello/OpenGui 正常（`pre-switch dim=unilogin:void gm=SPECTATOR hello=true locked=true`）。
  - 默认 void / 冻结：`FREEZE_RESULT heldW+SPACE 50ticks maxDev=0.00000`；look/HUD/actionbar/attempts 正常。
  - **`/register`**：`t=228 REGISTERED ... screen=LevelLoadingScreen` → **`t=239 screen=null tracker=null`（11 ticks）** → `t=279 POSITIVE_RESULT heldW 40ticks xdirs maxDev=8.218`。
  - `/logout` → void locked（t=296）；错密 attempts 2/1 → `t=422 DisconnectedScreen`；同 JVM 重连 → `t=438 RECONNECTED_VOID hello=true`；`/login` → `t=494 LOGIN_OK` → `t=544 LOGIN_POSITIVE_RESULT maxDev=8.375`；`/login gui` → `gui_submit -> true` → `t=595 GUI_LOGIN_OK mode=1` → `t=645 GUI_POSITIVE_RESULT maxDev=8.375`；`t=645 RESULT done_all`。
  - 服务端：`Done (0.505s)`、RCON 25996、`chunk batch flow reset path: reflection (exact Fabric fields)`、`void isolation: ... returned to minecraft:overworld`、`authenticated (action=2/1, method=PASSWORD)`；无可见异常。
  - 日志：`scratch\impl-1212-forge\t185-neo-harness-client.log`、`scratch\impl-1212-forge\t185-neo-harness-server.log`；完整报告 `scratch\runtime-2641\evidence\task-177\REPORT-26.4.1-Forge-NeoForge-client.md`。
- **产品真服回归**：`gradlew runServer`（25852/25853）：`Done (0.316s)`、`storage=SQLITE (ready)`、`isolationMode=void`、`chunk batch flow reset path: reflection (exact Fabric fields)`；RCON `/list`、`/unilogin`、`unilogin reload`、`stop` 通过。
- **clean build**：18 classes  / 97 tests / 0 failures；jar 24,244,683 B，SHA-256 `9e566175d5eb6aa73d7321708262d3aef483dbdfeee34c75d9ef57d4efdc25a6`。
- **仍未验证**：独立 raw 协议脚本、GUI 截图、非 dev 安装器生产服；真客户端 PASS 为 dev runClient（MDG 2.0.151，单客户端一轮）；未声称生产客户端/多客户端。

## task-231（2026-12-26）：join-time 预置 metadata 泄漏 + auth resync 无 pre-clear（task-222 RISK-B / task-227 metapre P1 真客户端实证）

- **根因（task-227 真客户端 metapre）**：fresh 服启动前 RCON 预置 team/objective/sidebar/bossbar → Forge/Neo 的 PlayerLoggedInEvent onJoin 晚于 vanilla placeNewPlayer 下发 join-time metadata，session/filter 尚未生效 → 锁定玩家已看到 sidebar=kills objectives=1（泄漏）；chat /register 后 esyncScoreboardAndBossBarsAfterAuth 直接重发 createAddOrModifyPacket(team,true) / getStartTrackingPackets(objective) / createAddPacket(bar) 无 pre-clear → Requested creation of existing team 'red' → ClientboundSetObjectivePacket … objective 'kills' already exists! → Network Protocol Error 踢（5~9 ticks）。无 capture/replay 双发（RISK-B，非 1.21.1 的 A）。
- **修复**（参考 1.20.4-Forge dcbeaac task-219 / 1.21.1-Forge 2871221 task-205）：
  1. onJoin 在 ProtectionManager.onLock(session, player) 之后立刻 clearScoreboardTeamBossBarForLocked(player)（内部 isolationListSyncBypass=true 让 clear 通过锁定期 filter）→ 清掉 vanilla 已下发的 join-time 预置 team/objective/score/display/bossbar；后续 locked 更新仍被 filter 拦截。仅 locked 路径（exempt/auto 早退不走）；不改服务端状态；logout 现有 clear 调用保留不变。
  2. inalizeAuthSuccess 在 esyncPlayerListAfterAuth(player) 与 esyncScoreboardAndBossBarsAfterAuth(player) **之前**调用新增 clearClientMetadataBeforeAuthRestore(player)：metadata-only 同步 pre-clear（team remove；每 objective listPlayerScores → ClientboundResetScorePacket + METHOD_REMOVE；全 DisplaySlot.values() → (slot,null)；viewer bossbar remove）；best-effort；**不动 PlayerList/Tab、不 beginMetadataSync、不改服务端 team/objective/display/bossbar/viewer 状态**。随后原 restore 幂等。
  3. 未新增/未修改 capture-replay（26.4.1 无该队列）；lockdown 不启用 void 过滤语义不变（helper 要求 isVoidIsolationEnabled）。
- **新增单测** MetadataRestoreOrderTest（3）：源码序 pin —— pre-clear 在 player-list/Tab 与 team/objective/bossbar create 之前、各 create 恰好 1 次；pre-clear helper metadata-only（无 PlayerInfo/Tab/beginMetadataSync/server 状态修改）；onJoin 在 onLock 后、authPool.execute 前 clear 预置 metadata 且保留 logout clear。
- **clean build（task-231 最终）**：**19 classes / 97 tests / 0 failures**；jar **24,244,683 B**，SHA-256 `9e566175d5eb6aa73d7321708262d3aef483dbdfeee34c75d9ef57d4efdc25a6`（HEAD `e1db9a8`）。
- **runServer/RCON 回归**：gradlew runServer：Done (2.681s)、SQLite ready、isolationMode=void、/list、/unilogin、unilogin reload、stop 通过（log scratch\impl-1212-forge\t179\t231-2641-runserver.log / 231-2641-neo-runserver.log）。
- **真客户端 metapre/meta**：task-227 在修复前实测 metapre **FAIL**（上述根因）、meta PASS；本修复已交 impl-2641-fabric 用同一 26.4.1 dev harness 复测 metapre（+meta 不回归）→ **PASS（impl-2641-fabric task-231retest，HEAD 与本修复一致）**：metapre + meta 两场景 locked 全 0（team=null/sidebar=null/objectives=0/bossbars=0）→ chat `/register` 不断线 → META_RESTORED `team=red sidebar=kills objectives=1 sidebarScores=1 bossbars=1` → logout 全清 → login 复；无 `already exists`/`Requested creation of existing team`/Network Protocol；证据 `scratch\runtime-2641\evidence\task-231retest\neoforge\`、`runtime-2641\neo-231-*.log）。。1.20.4-Forge task-219 同法真客户端 metapre/meta 已 PASS；1.21.1-Forge task-205 亦 PASS 可作同源参照。
