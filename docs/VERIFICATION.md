# UniLogin — 26.4.1-NeoForge 验证记录（2026-12-26）

> 结论：**clean build + 83 tests 通过；真实 NeoForge 26.4.1.5-beta（Java 25）专服启动、
> `unilogin:void` datapack 载入并保存、SQLite ready、`unilogin:auth` optional payload 注册、
> RCON 命令/别名/reload/优雅停服通过；56/56 mixin target 静态核对通过。**
> **raw 协议/游戏内玩家/客户端 GUI 未验证（UNVERIFIED）**；**已知 P0：共享 26.4.1
> `restoreFromVoid` 的 void→overworld 真客户端问题（26.4.1-Fabric 真客户端实测），本分支已加候选修复（未验证），
> 等待 task-160 root cause。**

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

- `BUILD SUCCESSFUL`；**13 测试类 / 83 tests / 0 failures / 0 errors / 0 skipped**（JUnit 5）。
- 产物 `build/libs/UniLogin-1.0.0-26.4.1-NeoForge.jar`：**24,240,984 bytes**，SHA-256
  **`f63cef322a2c90881e642d70fbbf1d7e98af3f1738349be623b88958b7f782ba`**；`javap -verbose` major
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

## 5. 已知 P0（真客户端 void→overworld；候选修复已加，未验证）

lead 通报的 26.4.1-Fabric 真客户端实测：默认 void，`/register` 成功后 server 已 returned overworld /
SURVIVAL / auth=true，但**客户端卡 `LevelLoadingScreen` ≥13s，认证后强制 W 40 ticks maxDev=0.000
不能动**；`/logout` 回 void 正常；仅 void→overworld 方向。推测 `restoreFromVoid` 的
`player.teleportTo(...)` 在 26.4.1 未触发跨维度 chunk 跟踪 / PlayerLoaded / chunk batch 握手，或认证后
outbound filter 仍拦维度切换/StartChunkSend/ChunkBatch/PlayerLoaded。

本分支代码检查（26.4.1-Forge 与 26.4.1-NeoForge 同源 `ProtectionManager.restoreFromVoid`）：
- `restoreFromVoid` 先 `player.setGameMode(gm)`，再 `player.teleportTo(back, x,y,z, Set.of(), yaw,
  pitch, true)`；`s.isolationVoidActive=false` 在 teleport **之后**才清（`s.state` 已在
  `finalizeAuthSuccess` 先设为 AUTHENTICATED）。
- `shouldFilterPreVoidOutbound` 实查需 `locked && !inVoidDim && !isolationVoidActive`；
  `shouldFilterLockedInfo` 需 `locked`；即认证后两过滤器按当前代码均返回 false（未发现 filter 仍拦的
  直接证据）——因此更可能根因在 26.4.1 `player.teleportTo` 跨维度后的 chunk/player-loaded 握手，而非
  outbound filter（待 task-160 实测确认）。
- **候选修复已加入（未验证）**：`restoreFromVoid` 末尾（anchor 更新后、log 前）新增 `back.getChunkSource().move(player)`；依据是 26.4.1 bytecode 实查：`ServerPlayer.teleportTo`→`Entity.teleportTo`→`ServerPlayer.teleport(TeleportTransition)` 会发 Respawn/LevelInfo，但 chunk tracking 只由 `ServerChunkCache.move`（客户端移动包/载具/相机）触发；在客户端仍在 LevelLoadingScreen 时显式 move 一次以启动目标维度 chunk/chunk-batch。**未经过真客户端验证**，需 task-160 root cause 确认后保留/调整并复验；在此之前不得声称 void→overworld 真客户端行为已验收。

## 6. 未验证项（UNVERIFIED）

1. raw 协议 E2E（无 26.4.1 协议库）、游戏内聊天 `/register` `/login` 路径、actionbar/title 实包、
   GUI AuthSubmit。
2. 玩家 join→void、SPECTATOR 冻结、C2S allowlist、outbound meta 隐藏/auth 恢复/logout 主动清除、
   dup 前置、三错踢等行为；仅 26.4.1 共享核心单测策略 + 源码 + 静态审计。
3. 客户端 GUI、`LocalPlayerInputMixin`/`Input.tick`、客户端 mixins、重连 hello reset 的运行行为；
   `ClientPlayerNetworkEvent.LoggingIn/Out` 时序未验证。
4. 逐 Mixin 运行时变换/行为（只有 56/56 静态 target 检查 + 启动无 injection 错误）。
5. `runServer` 是 MDG 开发运行，未单独执行安装器式生产服；NeoForge 26.4.1.5 是 beta。
6. 非 SQLite JDBC 后端仅单测/代码覆盖；未连真实服务器。
7. **P0 见 §5**：void→overworld 真客户端恢复未通过，候选修复已加但未经真客户端验证。

## 7. 复现证据路径（scratch，不入库）

```
scratch\impl-2641-neoforge\mdk\                  官方 MDK-26.4.1-ModDevGradle 解压
scratch\impl-2641-neoforge\moddev-config.json   NeoForge 26.4.1.5-beta moddev-config（bus 8.0.5 等）
scratch\impl-2641-neoforge\neoforge-26.4.1.5-beta-universal.jar   API 实查用
scratch\impl-2641-neoforge\c2.log/c3.log         首次 compile（c2: 2 errors；c3: SUCCESS）
scratch\impl-2641-neoforge\b1.log                首次 clean build（1 test failed: MC test classpath）
scratch\impl-2641-neoforge\t2.log                MC artifact 加入 test classpath 后 83/83 PASS
scratch\impl-2641-neoforge\b2.log                最终 clean build SUCCESS + jar SHA
scratch\impl-2641-neoforge\runserver.log         真实 NeoForge 26.4.1.5-beta 专服（启动/RCON/停服）
```

`run/`（eula、世界、配置、日志）不入库（`.gitignore` 排除 `run/`、`build/`、`.gradle/`、`logs/` 等）。
