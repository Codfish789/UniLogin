# UniLogin — 26.4.1-Forge 验证记录（2026-12-26）

> 结论先行：**clean build + 92 tests 通过；真实 Forge 26.4.1-68.0.2 `/runServer` 专服启动、
> 数据包 `unilogin:void` 载入、SQLite ready、RCON 命令/别名/reload/优雅停服通过。**
> **协议 raw E2E、游戏内玩家路径、客户端 GUI/输入冻结与战斗/void 行为未验证（UNVERIFIED）**——
> 本机无 26.4.1 协议/客户端库，不虚报。共享行为实现移植自 26.4.1-Fabric（6e0ed8c，83 tests；本分支 92 tests）。
> **P0（void→overworld）：26.4.1-Fabric task-160 已根因 + 真客户端 PASS；本分支 task-169 已完整回移
> （chunk batch ack 流控重置 + 仅 onUnlock 的 chunkSource.move + 线程守卫），但 Forge 真客户端未复测 → UNVERIFIED（§5）。**

## 1. 工具链实查

- 官方 MDK：`https://maven.minecraftforge.net/net/minecraftforge/forge/26.4.1-68.0.2/forge-26.4.1-68.0.2-mdk.zip`
  （65,670 B；下载于 scratch `impl-2641-forge\mdk`）。
  MDK 配置：ForgeGradle `id 'net.minecraftforge.gradle' version '[7.0.17,8)'`，Gradle **9.7.1**
  wrapper，Java toolchain **25**，`net.minecraftforge.gradle.merge-source-sets=true`；
  **26.x 无 mappings block**（Mojang official 未混淆名，同 26.4.1-Fabric）；`pack.mcmeta`
  min/max format **129**；`mods.toml` `loaderVersion="[68,)"`、`minecraft [26.4.1,27.1,)`。
- 本机 JDK25：`C:\Program Files\Java\jdk-25.0.4.1`（Gradle 日志 `Java: 25.0.4.1`）。
- 依赖：`implementation minecraft.dependency('net.minecraftforge:forge:26.4.1-68.0.2')`；
  Forge 26.4.1 依赖 `net.minecraftforge:eventbus:7.0.6`、`mixin:0.8.7`、`mixinextras-forge:0.5.4`。
- Maven 版本序列证据：`forge/maven-metadata.xml` latest/release = `26.4.1-68.0.2`（1.21.8 之后
  直接进入 26.4.1；不存在 1.21.9–1.21.11 Forge 构建；1.21.11-Forge 不做）。

## 2. 构建 / 测试 / 产物

命令（`scratch\impl-2641-forge\final-build.log`）：

```powershell
cd D:\Project\UniLogin-worktrees\26.4.1-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.4.1'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build --console=plain
```

- `BUILD SUCCESSFUL in 24s`；**17 个测试类 / 92 tests / 0 failures / 0 errors**（JUnit 5，非空壳）。
  测试为 26.4.1-Fabric 同源套件：ApiSignatureTest、I18nAuditApiTest、ClientResetPolicyTest、
  ClientViewPolicyTest、ReminderStyleTest、ConfigAndUtilTest、DatabaseTest、IsolationPolicyTest、
  IsolationSecurityPolicyTest、NonceLedgerTest、ProtocolVectorsTest、RestoreCodecTest、SecurityKATTest。
- 唯一产物 `build/libs/UniLogin-1.0.0-26.4.1-Forge.jar`：**21,712,842 bytes**，SHA-256
  **`74518897a2f77dbbaed60279ef07bac059f97bcbe6040e5802ee6ceb77bba573`**。
  `javap -verbose` major **69**（Java 25）。Jar 无 `net/minecraft/`、`net/minecraftforge/` 条目；
  含 `mods.toml`、`pack.mcmeta`、`unilogin.mixins.json`、`unilogin.client.mixins.json`、10 语种
  `assets/unilogin/i18n/*.json`（167 keys）与 `assets/unilogin/lang/*.json`、数据包 void 维度 JSON；
  manifest：`MixinConfigs: unilogin.mixins.json,unilogin.client.mixins.json`、`UniLogin-*-Version`、
  `UniLogin-Minecraft-Version: 26.4.1`、`UniLogin-Mod-Loader: Forge`。
- `jar` 中间产物被 FG7 放到 `build/devlibs/UniLogin-...-dev.jar`，`build/libs` 仅上述唯一 Universal Jar。
- 构建日志第一次 `runServer` 曾因 `compatibilityLevel: JAVA_25` 被 Mixin 0.8.7 拒绝
  （`MixinInitialisationError: ... JAVA_25 which is not recognised`）；实查 Mixin 0.8.7
  `CompatibilityLevel` 枚举最高 `JAVA_21`，改为 `JAVA_21` 后启动成功。此为工具链实查结论。

## 3. 真实 Forge 26.4.1 专服（`gradlew runServer`，JDK25，最终 clean build）

配置（`run/`）：`eula=true`；`online-mode=false`、`server-port=25842`、`enable-rcon=true`、
`rcon.port=25843`（一次性口令）、`level-type=flat`、`difficulty=0`、`max-players=10`。
日志：`scratch\impl-2641-forge\runserver-final.log`（task-146 最终 clean build；前次 `runserver2.log` 同样通过）。**task-169 最终 build 复跑**：`scratch\impl-2641-forge\runserver-p0-full.log`（`Done (0.395s)`、`chunk batch flow reset path: reflection (exact Fabric fields)`、RCON 25843 别名/reload/stop 全部通过、`BUILD SUCCESSFUL`）。

- 启动链路：ModLauncher 10.2.6 / Forge 26.4.1-68.0.2 / Java 25 → 加载 `unilogin`：
  - `[UniLogin] Forge 26.4.1 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)`
  - `[UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)`
  - `FORGE` mod loaded；`[UniLogin] Forge 26.4.1 initialized: ... storage=SQLITE (ready)`
  - `[UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`
  - 世界保存日志出现 `Saving chunks for level 'ServerLevel[world]'/unilogin:void` →
    **纯 datapack void 维度（`data/unilogin/dimension/void.json` + `dimension_type/void.json`）
    被真实服务端载入并保存**；Java 源码无 `DimensionType`/`DimensionManager`/`new ServerLevel` 注册。
  - `Done (0.448s)!`；`RCON running on 0.0.0.0:25843`。
- 启动时 Mixin：`Compatibility level set to JAVA_21`，`unilogin.mixins.json` + `unilogin.client.mixins.json`
  传入；服务端日志 **无 Mixin apply / InvalidInjection / InjectionError**（defaultRequire=1）。
  客户端 mixins 配置在 dedicated server 未产生客户端类加载/`client GUI initialized` 日志。
- RCON（真实 TCP RCON，`MiniRcon`）实测输出：
  - `/list` → `There are 0 of a max of 10 players online:`
  - `/unilogin`（及 `/ul`）→ `UniLogin commands: /login <password>, /register <password> <confirm>, ...`
  - `/l` → `Invalid arguments. Usage: /login <password> or /login gui`
  - `/reg` → `Invalid arguments. Usage: /register <password> <confirm>`
  - `/cp` → `Invalid arguments. Usage: /changepassword <oldPassword> <newPassword>`
  - `/unilogin reload` → `Configuration and language files reloaded.`
  - `/unilogin` 别名真 root（不是 unknown）；`/ul`、`/l`、`/reg`、`/cp` 均在 dispatcher 注册，
    服务端启动时读配置别名生效。
  - `stop` → `Stopping the server`；进程优雅退出，`BUILD SUCCESSFUL`；端口 25842/25843 释放。
- 说明：26.4.1 服务端日志有与本 mod 无关的启动噪音（Windows 上 Netty epoll/kqueue native、
  oshi SystemInfoProvider 警告），不影响 `Done`/RCON/UniLogin 初始化；未观察到 UniLogin 异常。

## 4. 静态/结构审计

- **`setCanceled` 0 处**（grep `src/main/java` 仅注释提到 EventBus 7 不用 setCanceled）。
  Forge 26.4.1 是 EventBus 7：`net.minecraftforge.eventbus.api.bus.CancellableEventBus`
  以 **listener/predicate 返回 true** 表示取消（反编译 `eventbus-7.0.6` 源码确认）。
- Forge 事件接线（`forge/UniLoginForge.java`）：
  | 事件 | 类型（26.4.1 实查） | 处理 |
  | --- | --- | --- |
  | `ServerStarting/Started/Stopping/StoppedEvent` | `EventBus` | 生命周期 → `UniLoginServer` |
  | `PlayerLoggedIn/OutEvent` | `EventBus` | onJoin/onDisconnect |
  | `TickEvent.ServerTickEvent.Post` | `EventBus` | onTick |
  | `RegisterCommandsEvent` | `EventBus` | `ForgeCommands.register(dispatcher)` |
  | `ServerChatEvent` | `CancellableEventBus` | predicate：`!onChatMessage(...)` → 取消原版广播 |
  | `LivingDamageEvent` | `CancellableEventBus` | locked 玩家免疫（`!allowDamage`） |
  | `LivingChangeTargetEvent` | `CancellableEventBus` | BEHAVIOR_TARGET/MOB_TARGET 同一总线；`setNewTarget(null)` + return true；`clearLockedTargets`（`onLock`/`onRelock`）清既有 mob target/revenge |
  | `PlayerInteractEvent.RightClickBlock` / `LeftClickBlock` / `RightClickItem` | `CancellableEventBus` | locked → 方块/背包 resync，return true |
  | `PlayerInteractEvent.RightClickEmpty` / `LeftClickEmpty` | **普通 `EventBus`（不可取消）** | 只注册观察者，locked → resyncInventory；不取消、不调 setCanceled |
  | `AttackEntityEvent`、`BlockEvent.BreakEvent` | `CancellableEventBus` | locked → resync + return true |
- 26.4.1 实查（Forge universal jar `javap`）：`PlayerInteractEvent.RightClickEmpty/LeftClickEmpty`
  无 `Cancellable`/无 `CancellableEventBus.BUS`；RightClickBlock/LeftClickBlock/RightClickItem/
  AttackEntityEvent/LivingDamageEvent/LivingChangeTargetEvent 均为 `CancellableEventBus` 并提供
  `setNewTarget` 等。
- **Mixin 目标静态核对**：`tools/verify_mixin_targets.py`（已把 26.4.1-Fabric 的包路径改为 `forge`）
  对真实 26.4.1 MC client jar 逐条解析 10 个 mixin 的 `@Inject`/`@Shadow`：**56 mixin target checks,
  0 failure(s)**（含 `LocalPlayerInputMixin.aiStep()`、`ServerPlayNetworkHandlerMixin` 的
  handleMovePlayer/handleChatCommand/handleCustomCommandSuggestions/handlePlayerAction/…、
  `ServerLoginPacketListenerMixin.handleHello`、`PlayerManagerMixin.placeNewPlayer` 等）。
  这是静态目标签名验证；实际注入后的行为未在客户端/玩家连接中运行验证。
- **`safeAnchorY`**（`ProtectionManager`）：`onLock` 与 `refreshAnchor` 的 `anchorY` 改为
  `safeAnchorY(player)`；64 格向下扫描，下方 full solid + 非液体（`isSolid`、
  `isCollisionShapeFullBlock`、`fluidState.isEmpty`）+ 上方 feet/head 两格 `!isSolid` 且非液体；
  返回 ground top；standing 原 feet Y 不变；chunk 未加载/无安全列回退 posY；tick 清
  `setDeltaMovement(0)`/`fallDistance=0`/`setOnGround(true)`。
- **重连 hello reset（客户端）**：`UniLoginForgeClient` 注册 `ClientPlayerNetworkEvent.LoggingOut`
  → `ClientAuthState.clearForDisconnect()`；`LoggingIn` → `reset()` + `onConnectionJoin()`；
  `TickEvent.ClientTickEvent.Post` → `onClientTick`；`ForgeNetwork` 客户端分支反射调用
  `UniLoginForgeClient.handleWire`。客户端 `ClientAuthState` 继承 26.4.1-Fabric 的 hello/challenge
  状态机（含 same-connection `/logout` 保留 hello）。
- **datapack void**：`src/main/resources/data/unilogin/dimension/void.json`、
  `dimension_type/void.json`；无 Java 维度注册；默认 `isolationMode=void`（服务端启动日志确认）。
- **i18n**：10 语种 × 167 keys（en_us 167；10 个 `assets/unilogin/i18n/*.json`）；
  另有 `assets/unilogin/lang/*.json`；`I18nAuditApiTest` / `ReminderStyleTest` 等覆盖策略。
- **依赖/Universal**：`build.gradle` 将 sqlite/H2/MySQL/MariaDB/PostgreSQL/HikariCP/BCrypt 依赖
  shade 入唯一 jar（shadowJar，非 relocate；MC/Forge 不打包）；详见 `build.gradle`。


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
- 真服（task-169 最终 build，log `scratch\impl-2641-forge\runserver-p0-full.log`）：启动 `chunk batch flow reset path: reflection (exact Fabric fields)` → Forge 模块路径下 `setAccessible` 对 `PlayerChunkSender` 三反射点**真实可用**；RCON/别名/reload/stop 全部通过；`BUILD SUCCESSFUL`。
- 26.4.1 字节码实查：`ServerGamePacketListenerImpl.chunkSender` 为 public final `net.minecraft.server.network.PlayerChunkSender`；`PlayerChunkSender` 字段 `int unacknowledgedBatches`/`float batchQuota`/`int maxUnacknowledgedBatches`/`LongSet pendingChunks`；`onChunkBatchReceivedByClient(float)` 公开；构造 `maxUnacknowledgedBatches=1`；`PlayerChunkSender.onChunkBatchReceivedByClient` bytecode 实查如 §5.2。`ChunkSender2641ContractTest` 对 class 文件字节做静态断言（避免测试类路径加载完整游戏）。
- **未做真 Forge/Neo 客户端复测**（未搭 ForgeGradle/MDG AutoClient harness）；因此 Forge/Neo void→overworld 仍 **UNVERIFIED**；真客户端 PASS 仅 26.4.1-Fabric（e28a09b/eb1fde6，evidence `scratch\runtime-2641\evidence\task-160\`）。
- 残余风险：字段名未来变更（contract test + 启动 probe 可发现；若反射失败则公共 ack fallback，语义为首个真实 ack，但仅 bytecode 推导未真客户端）；`LevelLoadingScreen` 在 Fabric 约 28 ticks 消失（约 1.4s），Forge/Neo 未实测。

## 6. 未验证项（UNVERIFIED，不虚报）


1. **协议级 raw E2E / 无客户端聊天登录 / GUI AuthSubmit / mode 切换 / actionbar 实包**：无可用
   26.4.1 协议库或客户端；本轮仅编译/单测/静态审计/服务端启动/RCON。
2. **游戏内玩家路径**：join→void、SPECTATOR 冻结、C2S allowlist、outbound meta 隐藏/auth 恢复/
   logout 主动清除、dup 前置、三错踢等行为只在源码（沿用 26.4.1-Fabric 实现 + 单测策略）层面成立，
   未被真实连接验证；Forge 事件层/网络层也未在玩家连接下验证。
3. **客户端**：GUI、客户端输入冻结（`unilogin.client.mixins.json`）、`LocalPlayerInputMixin`、
   重连 hello reset 的真实行为未运行；`ClientPlayerNetworkEvent.LoggingIn/Out` 的事件时序未验证。
4. **逐 Mixin 注入**：服务端启动无 injection 错误，但未逐项断言 mixin 生效；`JAVA_21`
   compatibilityLevel 为 Mixin 0.8.7 上限下的选择。
5. `runServer` 使用 ForgeGradle 开发运行（`forge_userdev_server`），未单独安装生产式专服；
   未测 `isolationMode=lockdown`、`safeAnchorY` 的半空 `/logout` 行为、僵尸 targeting 等。
6. 非 SQLite JDBC 后端仅单测/代码覆盖，未连真实服务器。
7. **P0 见 §5**：void→overworld 完整 task-169 修复已回移（chunk batch ack 流控 + chunkSource.move），但 Forge/Neo 真客户端未复测 → **UNVERIFIED**；真客户端 PASS 仅 26.4.1-Fabric。

## 7. 复现证据路径（scratch，不入库）

```
scratch\impl-2641-forge\mdk\                  官方 MDK 解压
scratch\impl-2641-forge\final-build.log       clean build：BUILD SUCCESSFUL / 83 tests / jar SHA
scratch\impl-2641-forge\runserver-final.log   最终 clean build 的真实 26.4.1 Forge 专服（启动/RCON/停服）
scratch\impl-2641-forge\runserver2.log        首次 JAVA_21 兼容层级启动成功记录
scratch\impl-2641-forge\c2.log                 compileJava 成功
scratch\impl-2641-forge\t1.log                 gradlew test：13 classes / 83 tests PASS
scratch\impl-2641-forge\p0-full-build.log    task-169 最终 clean build：92 tests / jar SHA
scratch\impl-2641-forge\runserver-p0-full.log task-169 真服启动/probe/RCON/停服
scratch\impl-2641-neoforge\p0-full-build.log task-169 NeoForge clean build：92 tests / jar SHA
scratch\impl-2641-neoforge\runserver-p0-full.log task-169 NeoForge 真服启动/probe/RCON/停服
scratch\impl-2641-forge\forge-26.4.1-68.0.2-universal.jar  （API 实查用）
scratch\impl-2641-forge\eventbus-7.0.6.jar / eventbus-src   （EventBus 7 predicate 取消语义实查）
```

测试/RCON 口令均为一次性本地 scratch 数据；`run/`（eula、世界、配置、日志）不入库（`.gitignore`
排除 `run/`、`build/`、`.gradle/`、`logs/`、`*.db` 等）。