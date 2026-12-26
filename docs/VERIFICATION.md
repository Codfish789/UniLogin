# UniLogin — 26.4.1-NeoForge 验证记录（2026-12-26）

> 结论：**clean build + 92 tests 通过；真实 NeoForge 26.4.1.5-beta（Java 25）专服启动、
> `unilogin:void` datapack 载入并保存、SQLite ready、`unilogin:auth` optional payload 注册、
> RCON 命令/别名/reload/优雅停服通过；56/56 mixin target 静态核对通过。**
> **raw 协议/游戏内玩家/客户端 GUI 未验证（UNVERIFIED）**；**P0（void→overworld 真客户端）**：
> 26.4.1-Fabric task-160 已根因 + 真客户端 PASS；本分支 task-169 已完整回移（chunk batch ack 流控重置 +
> 仅 onUnlock 的 chunkSource.move + 线程守卫），**NeoForge 真客户端未复测 → UNVERIFIED**（§5）。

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

- `BUILD SUCCESSFUL`；**17 测试类 / 92 tests / 0 failures / 0 errors / 0 skipped**（JUnit 5）。
- 产物 `build/libs/UniLogin-1.0.0-26.4.1-NeoForge.jar`：**24,244,075 bytes**，SHA-256
  **`df477bdfc54b830edf539e00fb66dd160df4cabf9e6aa2f7b119b310ab3b7cfe`**；`javap -verbose` major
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

## 5. 已知 P0（真客户端 void→overworld）：task-169 完整回移（Forge/Neo 真客户端 UNVERIFIED）

> 26.4.1-Fabric task-160（e28a09b / eb1fde6）已根因 + 修复 + 真客户端 PASS；本分支按 task-169 完整回移其两层修复。
> **Forge/NeoForge 尚未搭真客户端复测 → 两分支的 void→overworld 真客户端行为仍标 UNVERIFIED，不声称 PASS。**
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
- clean build：**17 classes / 92 tests / 0 failures**（83 共享 + 9 新单测：`VoidReturnPolicyTest`、`ChunkBatchFlowResetTest`、`ChunkSender2641ContractTest`、`VoidReturnWiringTest`）；jar SHA/size 见 §2。
- 真服（task-169 最终 build，log `scratch\impl-2641-neoforge\runserver-p0-full.log`）：启动 `chunk batch flow reset path: reflection (exact Fabric fields)` → NeoForge 模块路径下 `setAccessible` 对 `PlayerChunkSender` 三反射点**真实可用**；RCON/别名/reload/stop 全部通过；`BUILD SUCCESSFUL`。
- 26.4.1 字节码实查：`ServerGamePacketListenerImpl.chunkSender` 为 public final `net.minecraft.server.network.PlayerChunkSender`；`PlayerChunkSender` 字段 `int unacknowledgedBatches`/`float batchQuota`/`int maxUnacknowledgedBatches`/`LongSet pendingChunks`；`onChunkBatchReceivedByClient(float)` 公开；构造 `maxUnacknowledgedBatches=1`；`PlayerChunkSender.onChunkBatchReceivedByClient` bytecode 实查如 §5.2。`ChunkSender2641ContractTest` 对 class 文件字节做静态断言（避免测试类路径加载完整游戏）。
- **未做真 Forge/Neo 客户端复测**（未搭 ForgeGradle/MDG AutoClient harness）；因此 Forge/Neo void→overworld 仍 **UNVERIFIED**；真客户端 PASS 仅 26.4.1-Fabric（e28a09b/eb1fde6，evidence `scratch\runtime-2641\evidence\task-160\`）。
- 残余风险：字段名未来变更（contract test + 启动 probe 可发现；若反射失败则公共 ack fallback，语义为首个真实 ack，但仅 bytecode 推导未真客户端）；`LevelLoadingScreen` 在 Fabric 约 28 ticks 消失（约 1.4s），Forge/Neo 未实测。

## 6. 未验证项（UNVERIFIED，不虚报）


1. raw 协议 E2E（无 26.4.1 协议库）、游戏内聊天 `/register` `/login` 路径、actionbar/title 实包、
   GUI AuthSubmit。
2. 玩家 join→void、SPECTATOR 冻结、C2S allowlist、outbound meta 隐藏/auth 恢复/logout 主动清除、
   dup 前置、三错踢等行为；仅 26.4.1 共享核心单测策略 + 源码 + 静态审计。
3. 客户端 GUI、`LocalPlayerInputMixin`/`Input.tick`、客户端 mixins、重连 hello reset 的运行行为；
   `ClientPlayerNetworkEvent.LoggingIn/Out` 时序未验证。
4. 逐 Mixin 运行时变换/行为（只有 56/56 静态 target 检查 + 启动无 injection 错误）。
5. `runServer` 是 MDG 开发运行，未单独执行安装器式生产服；NeoForge 26.4.1.5 是 beta。
6. 非 SQLite JDBC 后端仅单测/代码覆盖；未连真实服务器。
7. **P0 见 §5**：void→overworld 完整 task-169 修复已回移（chunk batch ack 流控 + chunkSource.move），但 Forge/Neo 真客户端未复测 → **UNVERIFIED**；真客户端 PASS 仅 26.4.1-Fabric。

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