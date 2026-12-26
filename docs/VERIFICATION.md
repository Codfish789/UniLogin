# UniLogin — 26.4.1-Forge 验证记录（2026-12-26）

> 结论先行：**clean build + 97 tests 通过；真实 Forge 26.4.1-68.0.2 `/runServer` 专服启动、
> 数据包 `unilogin:void` 载入、SQLite ready、RCON 命令/别名/reload/优雅停服通过。**
> **P0（void→overworld）：真 26.4.1 Forge dev client 全流程 PASS（task-177，§5.4）**：`/register` LoadingScreen
> **15 ticks** 消失、W40 maxDev **8.218**、FREEZE 0.00000、`/login`/`/login gui` maxDev 8.375、错密 3→2→1/重连通过。
> **task-196 Forge MoveGuard A 线程修复**（§8）：mixin handleMovePlayer HEAD 非 server 线程只 return，server 线程再
> cancel/snap；`UniLoginServer.onMovePacket/onLookPacket` 线程门控；`resyncBlock/resyncInventory` off-thread 改
> `server.execute`（P2）；97 tests + 真服启动/RCON 通过。**task-201 真 26.4.1 Forge dev client 回归 PASS（0b0f34b）**：
> `/register` screen=null **11 ticks** → W40 maxDev **8.218**；`/login`/`/login gui` 8.375；freeze 0；错密/重连；
> **moved+并发 relock ×3 PASS**（W15t→/logout→void 2/3/4 ticks→look delta 0→W+SPACE 0.00000→/login）；
> server `Invalid move`=0 / duplicate position=0 / kicked=0（§9）。**仍未验证**：协议 raw 独立脚本、安装器生产服。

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

- `BUILD SUCCESSFUL in 24s`；**19 个测试类  / 100 tests / 0 failures / 0 errors**（JUnit 5，非空壳）。
  测试为 26.4.1-Fabric 同源套件：ApiSignatureTest、I18nAuditApiTest、ClientResetPolicyTest、
  ClientViewPolicyTest、ReminderStyleTest、ConfigAndUtilTest、DatabaseTest、IsolationPolicyTest、
  IsolationSecurityPolicyTest、NonceLedgerTest、ProtocolVectorsTest、RestoreCodecTest、SecurityKATTest。
- 唯一产物 `build/libs/UniLogin-1.0.0-26.4.1-Forge.jar`：**21,714,679 bytes**，SHA-256
  **`c7dd6f1be731272ca849714ec12e5a4ee20fab76bea127920c21e2be3070616f`**。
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


## 5. P0（void→overworld）：task-169 回移 + 真客户端 PASS（task-177）；task-196 MoveGuard 线程修复

> 26.4.1-Fabric task-160（e28a09b / eb1fde6）已根因 + 修复 + 真客户端 PASS；本分支按 task-169 完整回移其两层修复。
> **task-177 真 26.4.1 Forge dev client 全流程 PASS**（3d8bf4f；§5.4）：register screen=null 15 ticks/W40 8.218；login/gui 8.375；freeze 0；错密/重连。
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
- clean build（task-196 最新）：**19 classes  / 100 tests / 0 failures**（83 共享 + 9 task-169 单测 + 5 task-196 MoveGuard 单测：`MoveGuardPolicyTest`、`MoveGuardWiringTest` 等）；jar SHA/size 见 §2。
- 真服（task-169 最终 build，log `scratch\impl-2641-forge\runserver-p0-full.log`）：启动 `chunk batch flow reset path: reflection (exact Fabric fields)` → Forge 模块路径下 `setAccessible` 对 `PlayerChunkSender` 三反射点**真实可用**；RCON/别名/reload/stop 全部通过；`BUILD SUCCESSFUL`。
- 26.4.1 字节码实查：`ServerGamePacketListenerImpl.chunkSender` 为 public final `net.minecraft.server.network.PlayerChunkSender`；`PlayerChunkSender` 字段 `int unacknowledgedBatches`/`float batchQuota`/`int maxUnacknowledgedBatches`/`LongSet pendingChunks`；`onChunkBatchReceivedByClient(float)` 公开；构造 `maxUnacknowledgedBatches=1`；`PlayerChunkSender.onChunkBatchReceivedByClient` bytecode 实查如 §5.2。`ChunkSender2641ContractTest` 对 class 文件字节做静态断言（避免测试类路径加载完整游戏）。
- **真 26.4.1 Forge dev client 全流程 PASS**（task-177，§5.4）+ **task-196 后回归 PASS（task-201，0b0f34b，§9）**：含 moved+并发 relock ×3；server `Invalid move`=0/duplicate=0/kicked=0。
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
7. **P0 见 §5/§8/§9**：void→overworld task-169 回移 + 真 26.4.1 Forge dev client 全流程 PASS（task-177，3d8bf4f）+ task-196 MoveGuard 修复后回归 PASS（task-201，0b0f34b）含 moved+并发 relock ×3（server Invalid move=0/duplicate=0/kicked=0）；仍未验证：协议 raw 独立脚本、安装器生产服。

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

## 5.4 task-177 真 26.4.1 Forge dev client 全流程 PASS（impl-2641-fabric harness，代码 3d8bf4f）

- 日志 `scratch\runtime-2641\evidence\task-177\forge\`（`forge-autoclient.log`、`forge-runclient.log`、`forge-server.log`；报告 `REPORT-26.4.1-Forge-NeoForge-client.md`）：ForgeGradle 7 `runClient`（JDK25/Slime Launcher）。
- t=26 connect → t=177 JOINED → t=185 `dim=unilogin:void gm=SPECTATOR locked=true`；FREEZE `heldW+SPACE 50ticks maxDev=0.00000`；look `delta 0.00`；
  `/register` t=297 `REGISTERED screen=LevelLoadingScreen` → **t=312 screen=null（15 ticks）** → t=352 `POSITIVE_RESULT heldW 40ticks xdirs maxDev=8.218`；
  `/logout` void；错密 attempts 2/1 → `DisconnectedScreen`；同 JVM 重连；`/login` `LOGIN_OK`→`maxDev=8.375`；`/login gui` `gui_submit true`→`mode=1`→`maxDev=8.375`；`RESULT done_all`。
- **限制**：dev `runClient`（非生产安装客户端）、单客户端一轮、无 GUI 截图；task-196 之后未重跑。

## 8. task-196（2026-12-26）：Forge MoveGuard A 线程修复（Netty 线程 teleport）+ P2 resync 线程安全

- **根因（task-194 ADDENDUM14）**：`handleMovePlayer` HEAD 在 Netty 线程、vanilla `ensureRunningOnSameThread` 之前；旧 `UniLoginServer.onMovePacket` 在 moved 时直接改 anchorYaw/Pitch 并 `player.connection.teleport`（`++awaitingTeleport`/position id），与 server 线程 relock teleport 并发可重复 id → 真客户端 `Invalid move player packet received` 踢；其它 HEAD（handleContainerClick/SetCreativeModeSlot/PlayerAction/UseItemOn/UseItem）→ `onBlocked*`→`resyncBlock`/`resyncInventory` 也在 Netty 线程直接 `connection.send`/`inventoryMenu.sendAllDataToRemote()`。
- **修复**：新增 `core/isolation/MoveGuardPolicy`（纯线程矩阵）：
  - `ServerPlayNetworkHandlerMixin` `unilogin$onPlayerMove` (HEAD)：先 `player.level().getServer().isSameThread()`；非 server 线程 **只 return（不 cancel/不 teleport/不改状态）** → vanilla `ensureRunningOnSameThread` 重派 server 线程后再次进入，`ci.cancel()` 走 `MoveGuardPolicy.shouldCancel(onServerThread, true)`。
  - `UniLoginServer.onMovePacket` / `onLookPacket` 入口再次 `MoveGuardPolicy.mayHandleOnCurrentThread` 拒绝 off-thread（早于任何 anchorYaw/Pitch 或 teleport）；`onBlocked*` 只做 resync，现经线程安全 resync。
  - `resyncBlock` / `resyncInventory`：`server.isSameThread()` 判断，off-thread 用 `server.execute(...)` 延后（`MoveGuardPolicy.shouldDeferResync`，P2）；server 线程内联。
- **单测**：`MoveGuardPolicyTest`（2：netty 从不 handle/cancel/snap/resync-inline；server 线程按 guardHandled/moved 执行并 inline resync）+ `MoveGuardWiringTest`（3：mixin 门控/return 先于 guard/cancel；resync 两方法含 shouldDeferResync+execute；onMovePacket/onLookPacket 内部线程门控先于 anchor/teleport）。
- **clean build**：**19 classes  / 100 tests / 0 failures**；jar `UniLogin-1.0.0-26.4.1-Forge.jar` **21,714,679 bytes** SHA-256 `c7dd6f1be731272ca849714ec12e5a4ee20fab76bea127920c21e2be3070616f`。
- **真服回归**：`gradlew runServer`（25842/25843）：`Done (0.420s)`、`storage=SQLITE (ready)`、`isolationMode=void`、`chunk batch flow reset path: reflection (exact Fabric fields)`；RCON `/list`、`/unilogin`、`unilogin reload`、`stop` 通过（log `scratch\impl-1212-forge\t179\t196-2641-runserver.log`）。
- **真客户端回归 PASS（task-201，0b0f34b）**：基线 + moved+并发 relock ×3（见 §9）；仍 UNVERIFIED：协议 raw 独立脚本；A 风险动态已由 task-201 覆盖（server Invalid move/duplicate/kicked=0）。其它 HEAD 仅 `ci.cancel()` + 已线程安全 resync；`handleClientInformation` TAIL 在 vanilla ensureRunningOnSameThread 之后（server 线程）。

## 9. task-201（2026-12-26）：task-196 后真 26.4.1 Forge dev client 回归 + moved+并发 relock ×3 PASS

- 来源：impl-2641-fabric（task-201，harness 同 task-177；scratch 同步 `MoveGuardPolicy.java` + `UniLoginServer.java` + `ServerPlayNetworkHandlerMixin.java`，产品 worktree 未动，clean @ `0b0f34b` / jar `cc438825…` / 97 tests）。证据 `scratch\runtime-2641\evidence\task-201\`（报告 §10）。
- 基线：FREEZE 0.00000、look 0.00；`/register` t=222 REGISTERED → **t=233 screen=null（11 ticks）** → **W40 maxDev=8.218**；`/logout`→void [Login] HUD；错密 3→2→1→DisconnectedScreen；重连 hello=true；`/login` 8.375；`/login gui` submit=true→mode=1→8.375。
- **moved+并发 relock ×3 全 PASS**：持 W 15t（maxDev 3.120/1.601/1.601，仍按住 W）→ `/logout` → void 2/3/4 ticks locked → 重锁后 look 30°/−10° 20t delta 0.00 → W+SPACE 20t **0.00000** → `/login` 回 overworld → 下一轮。
- 服务端：`Invalid move`=0、`moved wrongly`=0、`moved too quickly`=0、duplicate position=0、kicked=0；`chunk batch flow reset path: reflection (exact Fabric fields)` 仍在；无 UniLogin ERROR（9 条 ERROR 为 Forge-dev 固有 `No key layers`/netty kqueue-epoll appender）；`Done (0.471s)`、RCON 25976。
- 结论：task-196 A 线程修复在真客户端 moved+并发 relock 场景 **PASS**；26.4.1-Forge P0/P1 真客户端回归关闭（dev `runClient`、单客户端一轮；生产安装器客户端/多客户端仍 UNVERIFIED）。

## task-231（2026-12-26）：join-time 预置 metadata 泄漏 + auth resync 无 pre-clear（task-222 RISK-B / task-227 metapre P1 真客户端实证）

- **根因（task-227 真客户端 metapre）**：fresh 服启动前 RCON 预置 team/objective/sidebar/bossbar → Forge/Neo 的 PlayerLoggedInEvent onJoin 晚于 vanilla placeNewPlayer 下发 join-time metadata，session/filter 尚未生效 → 锁定玩家已看到 sidebar=kills objectives=1（泄漏）；chat /register 后 esyncScoreboardAndBossBarsAfterAuth 直接重发 createAddOrModifyPacket(team,true) / getStartTrackingPackets(objective) / createAddPacket(bar) 无 pre-clear → Requested creation of existing team 'red' → ClientboundSetObjectivePacket … objective 'kills' already exists! → Network Protocol Error 踢（5~9 ticks）。无 capture/replay 双发（RISK-B，非 1.21.1 的 A）。
- **修复**（参考 1.20.4-Forge dcbeaac task-219 / 1.21.1-Forge 2871221 task-205）：
  1. onJoin 在 ProtectionManager.onLock(session, player) 之后立刻 clearScoreboardTeamBossBarForLocked(player)（内部 isolationListSyncBypass=true 让 clear 通过锁定期 filter）→ 清掉 vanilla 已下发的 join-time 预置 team/objective/score/display/bossbar；后续 locked 更新仍被 filter 拦截。仅 locked 路径（exempt/auto 早退不走）；不改服务端状态；logout 现有 clear 调用保留不变。
  2. inalizeAuthSuccess 在 esyncPlayerListAfterAuth(player) 与 esyncScoreboardAndBossBarsAfterAuth(player) **之前**调用新增 clearClientMetadataBeforeAuthRestore(player)：metadata-only 同步 pre-clear（team remove；每 objective listPlayerScores → ClientboundResetScorePacket + METHOD_REMOVE；全 DisplaySlot.values() → (slot,null)；viewer bossbar remove）；best-effort；**不动 PlayerList/Tab、不 beginMetadataSync、不改服务端 team/objective/display/bossbar/viewer 状态**。随后原 restore 幂等。
  3. 未新增/未修改 capture-replay（26.4.1 无该队列）；lockdown 不启用 void 过滤语义不变（helper 要求 isVoidIsolationEnabled）。
- **新增单测** MetadataRestoreOrderTest（3）：源码序 pin —— pre-clear 在 player-list/Tab 与 team/objective/bossbar create 之前、各 create 恰好 1 次；pre-clear helper metadata-only（无 PlayerInfo/Tab/beginMetadataSync/server 状态修改）；onJoin 在 onLock 后、authPool.execute 前 clear 预置 metadata 且保留 logout clear。
- **clean build（task-231 最终）**：**20 classes / 100 tests / 0 failures**；jar **21,714,679 B**，SHA-256 `c7dd6f1be731272ca849714ec12e5a4ee20fab76bea127920c21e2be3070616f`（HEAD `192a959`）。
- **runServer/RCON 回归**：gradlew runServer：Done (0.985s)、SQLite ready、isolationMode=void、/list、/unilogin、unilogin reload、stop 通过（log scratch\impl-1212-forge\t179\t231-2641-runserver.log / 231-2641-neo-runserver.log）。
- **真客户端 metapre/meta**：task-227 在修复前实测 metapre **FAIL**（上述根因）、meta PASS；本修复已交 impl-2641-fabric 用同一 26.4.1 dev harness 复测 metapre（+meta 不回归）→ **PASS（impl-2641-fabric task-231retest，HEAD 与本修复一致）**：metapre + meta 两场景 locked 全 0（team=null/sidebar=null/objectives=0/bossbars=0）→ chat `/register` 不断线 → META_RESTORED `team=red sidebar=kills objectives=1 sidebarScores=1 bossbars=1` → logout 全清 → login 复；无 `already exists`/`Requested creation of existing team`/Network Protocol；证据 `scratch\runtime-2641\evidence\task-231retest\forge\`、`runtime-2641\forge-231-*.log）。。1.20.4-Forge task-219 同法真客户端 metapre/meta 已 PASS；1.21.1-Forge task-205 亦 PASS 可作同源参照。
