# UniLogin — 26.4.1-Forge 验证记录（2026-12-26）

> 结论先行：**clean build + 83 tests 通过；真实 Forge 26.4.1-68.0.2 `/runServer` 专服启动、
> 数据包 `unilogin:void` 载入、SQLite ready、RCON 命令/别名/reload/优雅停服通过。**
> **协议 raw E2E、游戏内玩家路径、客户端 GUI/输入冻结与战斗/void 行为未验证（UNVERIFIED）**——
> 本机无 26.4.1 协议/客户端库，不虚报。共享行为实现移植自 26.4.1-Fabric（6e0ed8c，83 tests）。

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

- `BUILD SUCCESSFUL in 24s`；**13 个测试类 / 83 tests / 0 failures / 0 errors**（JUnit 5，非空壳）。
  测试为 26.4.1-Fabric 同源套件：ApiSignatureTest、I18nAuditApiTest、ClientResetPolicyTest、
  ClientViewPolicyTest、ReminderStyleTest、ConfigAndUtilTest、DatabaseTest、IsolationPolicyTest、
  IsolationSecurityPolicyTest、NonceLedgerTest、ProtocolVectorsTest、RestoreCodecTest、SecurityKATTest。
- 唯一产物 `build/libs/UniLogin-1.0.0-26.4.1-Forge.jar`：**21,709,727 bytes**，SHA-256
  **`3020eb15a36a9fd83cb3c8434283075b51248462677f82687a5f410328b821ce`**。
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
日志：`scratch\impl-2641-forge\runserver-final.log`（最终 clean build；前次 `runserver2.log` 同样通过）。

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


## 5. 已知 P0（真客户端 void→overworld；候选修复已加，未验证）

lead 通报的 26.4.1-Fabric 真客户端实测：默认 void，`/register` 成功后 server 已 returned overworld /
SURVIVAL / auth=true，但**客户端卡 `LevelLoadingScreen` ≥13s，认证后强制 W 40 ticks maxDev=0.000
不能动**；`/logout` 回 void 正常；仅 void→overworld 方向。

26.4.1-Fabric 与 26.4.1-Forge/NeoForge 共享同一 `ProtectionManager.restoreFromVoid`。本分支代码检查：
- `restoreFromVoid` 先 `player.setGameMode(gm)` 再 `player.teleportTo(back, x,y,z, Set.of(), yaw,pitch,true)`；
  `s.isolationVoidActive=false` 在 teleport 之后才清（`s.state` 在 `finalizeAuthSuccess` 开头已设为
  AUTHENTICATED）。
- outbound filter 实查：`shouldFilterPreVoidOutbound` 需 `locked && !inVoidDim && !isolationVoidActive`，
  `shouldFilterLockedInfo` 需 `locked`；认证后两者按当前代码均 false，**未发现 filter 在 restore 中仍拦
  的直接证据**。
- 26.4.1 bytecode 实查（`javap -c -p`）：`ServerPlayer.teleportTo(ServerLevel,...)` → `Entity.teleportTo`
  → `ServerPlayer.teleport(TeleportTransition)`，后者发送 `ClientboundRespawnPacket`、改难度/权限/
  `sendLevelInfo`/`sendAllPlayerInfo`、`addDuringTeleport`；但 **chunk tracking 的
  `ServerChunkCache.move(ServerPlayer)` 只在 `handlePlayerPositionChange`（客户端移动/载具包）与
  `setCamera` 时调用**，`ServerPlayer.teleport` 内没有调用。客户端在 `LevelLoadingScreen` 期间若不发
  移动包，目标维度的 chunk 追踪/发送可能无法启动 → 卡加载/不能动（与现象一致）。
- **候选修复（已加入，未验证）**：`restoreFromVoid` 末尾 `back.getChunkSource().move(player)`（幂等、
  try/catch，失败不影响 restore）。此修复仅基于上述 bytecode 推导，**没有真客户端验证**；需 task-160
  root cause 实测确认后保留/调整，不能声称已修复 void→overworld 真客户端行为。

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
7. **P0 见 §5**：void→overworld 真客户端候选修复（`ServerChunkCache.move`）未验证。

## 7. 复现证据路径（scratch，不入库）

```
scratch\impl-2641-forge\mdk\                  官方 MDK 解压
scratch\impl-2641-forge\final-build.log       clean build：BUILD SUCCESSFUL / 83 tests / jar SHA
scratch\impl-2641-forge\runserver-final.log   最终 clean build 的真实 26.4.1 Forge 专服（启动/RCON/停服）
scratch\impl-2641-forge\runserver2.log        首次 JAVA_21 兼容层级启动成功记录
scratch\impl-2641-forge\c2.log                 compileJava 成功
scratch\impl-2641-forge\t1.log                 gradlew test：13 classes / 83 tests PASS
scratch\impl-2641-forge\forge-26.4.1-68.0.2-universal.jar  （API 实查用）
scratch\impl-2641-forge\eventbus-7.0.6.jar / eventbus-src   （EventBus 7 predicate 取消语义实查）
```

测试/RCON 口令均为一次性本地 scratch 数据；`run/`（eula、世界、配置、日志）不入库（`.gitignore`
排除 `run/`、`build/`、`.gradle/`、`logs/`、`*.db` 等）。
