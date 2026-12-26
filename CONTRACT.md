# UniLogin 分支契约声明 — 26.4.1-NeoForge

## 版本声明

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 基础包 / API 包 | `io.github.codfish789.unilogin` / `...unilogin.api` |
| Minecraft / Loader | 26.4.1 / **NeoForge 26.4.1.5-beta** |
| Java / 字节码 | Java 25 / major 69 |
| 工具链 | 官方 `MDK-26.4.1-ModDevGradle`：ModDevGradle 2.0.151、Gradle 9.2.1 wrapper、NeoForm 26.4.1、无 mappings block（Mojang official names） |
| 产物 | 唯一 Universal Jar `UniLogin-1.0.0-26.4.1-NeoForge.jar`（Java 25；内含 SQLite/H2/MySQL/MariaDB/PostgreSQL/HikariCP/BCrypt 依赖；不 shade MC/NeoForge） |
| 协议通道 | `unilogin:auth`（NeoForge optional play 双向 payload；body 与 26.4.1-Forge/Fabric 同字节） |

本分支为独立 orphan（不 merge/rebase/cherry-pick 其他分支）；共享核心/协议/Schema/i18n 与
26.4.1-Fabric（6e0ed8c）/26.4.1-Forge（67d75a9）一致；NeoForge loader 适配为本分支实现。作者
`Codfish789 <codfish@codfish.top>`。

## 实现范围

- `api/`、`core/`：26.4.1 共享纯 Java 核心（协议/加密/DB/密码/i18n/策略/配置/审计）；83 单测通过。
- `neoforge/`：`UniLoginNeoForge`（`@Mod` + `@SubscribeEvent`）、`NeoForgeNetwork` + `UniLoginPayload`
  （`PayloadRegistrar`/`IPayloadContext`）、`NeoForgeCommands`、`ProtectionManager`、
  `LockedPacketFilter`、`ChatFx`、`TrueUuidBridge`、`AuthSession`、服务端 mixins、`client/**`（GUI、
  客户端 mixins、`UniLoginNeoForgeClient`）。
- 事件（NeoForge 26.4.1 **Bus 8**，`net.neoforged:bus:8.0.5`）：
  - 生命周期：ServerStarting/Started/Stopping/Stopped、PlayerLoggedIn/Out、ServerTickEvent.Post、
    RegisterCommandsEvent、ServerChatEvent。
  - 保护：`LivingIncomingDamageEvent`（可取消）、`LivingChangeTargetEvent`（`ICancellableEvent`；
    MOB_TARGET/BEHAVIOR_TARGET 同一事件；`setNewAboutToBeSetTarget(null)`+`setCanceled(true)`；
    `clearLockedTargets` sweep）、`PlayerInteractEvent.RightClickBlock/LeftClickBlock/RightClickItem/
    EntityInteract`、`AttackEntityEvent`、`BreakBlockEvent`（26.4.1 新事件名）、`PlayerSetSpawnEvent`。
  - **非可取消兜底**：`RightClickEmpty`/`LeftClickEmpty`（无 `ICancellableEvent`）→ 只观察 + inventory
    resync；`CanPlayerSleepEvent` → `setProblem(OTHER_PROBLEM)`；`PlayerContainerEvent.Open` →
    立即 `closeContainer()`；`PlayerContainerEvent`、空点击从不调用 setCanceled。
  - 逐类 `javap` 实查：10 处 `setCanceled` 均在可取消事件；4 类不可取消事件确认无 `ICancellableEvent`。
- 隔离：默认 `isolationMode=void`，纯 datapack `data/unilogin/dimension/void.json` +
  `dimension_type/void.json`（无 Java 维度注册）；spectator 冻结、`safeAnchorY`、`/logout` 重锁、
  重连救援、`/login gui`。
- 别名真 root、chat 三错踢、踢出先清 title；meta 隐藏→auth 恢复→logout 主动清除→login 恢复；
  C2S allowlist、outbound 过滤、pre-void 0 泄漏、dup 前置（26.4.1 共享实现）。
- 客户端：`FMLEnvironment.getDist() == Dist.CLIENT` 才反射加载；`ClientTickEvent.Post`、
  `ClientPlayerNetworkEvent.LoggingIn/LoggingOut`（reset+onConnectionJoin / clearForDisconnect）；
  `unilogin.client.mixins.json` 客户端专用；dedicated 不加载。
- Mixin：`sponge-mixin 0.17.5+mixin 0.8.7`，`compatibilityLevel: JAVA_25`；`neoforge.mods.toml`
  两个 `[[mixins]]`；56/56 静态 target 检查；真实专服无 injection 错误。

## 与 26.4.1-Forge 的差异（loader 适配，非契约修订）

1. 事件：Forge 26.4.1 `EventBus 7` 静态 `Event.BUS.addListener`/predicate 返回 true → NeoForge
   **Bus 8** `@SubscribeEvent` + `ICancellableEvent.setCanceled(true)`；`NeoForge.EVENT_BUS.register(this)`。
2. 网络：Forge `ChannelBuilder`/`EventNetworkChannel`/`FriendlyByteBuf` → NeoForge
   `RegisterPayloadHandlersEvent`/`PayloadRegistrar.playBidirectional(optional)`/`UniLoginPayload` +
   `StreamCodec<RegistryFriendlyByteBuf,...>`；`PacketDistributor.sendToPlayer` /
   `ClientPacketDistributor.sendToServer`。
3. 事件类名：NeoForge 26.4.1 `BreakBlockEvent`（`event.level.block`）、`LivingIncomingDamageEvent`、
   `LivingChangeTargetEvent.getNewAboutToBeSetTarget()/setNewAboutToBeSetTarget()`、
   `CanPlayerSleepEvent`、`PlayerSetSpawnEvent`、`PlayerContainerEvent.Open`；无
   `PlayerInteractEvent.EntityInteractSpecific`（已移除）、无 Forge `BlockEvent.BreakEvent`。
4. 构建：FG7/shadow → MDG 2.0.151 + Gradle 9.2.1 + `bundleDeps` zipTree 进唯一 `jar`（非 shadow 插件）；
   NeoForge 26.4.1 对应 MC 26.4.1 / Java 25 / official names。
5. 客户端加载：Forge `FMLEnvironment.dist` 字段 → NeoForge `FMLEnvironment.getDist()`；同样反射加载
   client 类，dedicated 不解析。
6. `setCanceled` 语义：Forge 分支源码 0 处；NeoForge 分支按 Bus 8 正常使用 10 处且均在可取消事件。

## 未验证项 / 已知问题

- **未验证**：raw 协议 E2E、游戏内玩家/聊天命令路径、客户端 GUI/输入冻结、战斗/void 行为、逐 Mixin
  运行时行为、客户端 mixins 运行、lockdown/safeAnchorY 实机；本机无 26.4.1 协议/客户端库。
- 真服证据：`gradlew runServer`（MDG dev）真实 NeoForge 26.4.1.5-beta 启动、`unilogin:void` datapack
  载入/保存、SQLite ready、RCON 别名/reload/优雅停服；未单独安装生产式 server。
- **P0（task-169 + task-185）— 真客户端 PASS**：task-169 回移（`playerChunkSender` 流控重置 + 仅 `onUnlock` 的 `chunkSource.move` + 线程守卫）；task-185 修 26.4.1 NeoForge 真客户端启动崩（client-only `RegisterClientPayloadHandlersEvent.register(UniLoginPayload.ID, NeoForgeNetwork::handle)`，`Dist.CLIENT` 守卫，`playBidirectional` 保留）。真 26.4.1 NeoForge dev client 全流程 PASS（task-177/task-185，见 VERIFICATION §5/§8）。NeoForge 用 PayloadRegistrar，不受 Forge channel 顺序 bug 影响。
- `IsolationSecurityPolicyTest.policyNamesResolveToReal2641PacketClasses` 依赖真实 MC packet 类：
  MDG 默认测试类路径没有 MC → 第一次 clean build 1 failed；在 `testImplementation` 加入
  `build/moddev/artifacts/minecraft-patched-26.4.1.5-beta.jar` 后 94/94 通过（未删/跳过测试）。
- NeoForge 26.4.1.5 是 beta；`runServer` 日志存在与 mod 无关的 `No key layers` 等噪音。

## 验证入口

- `docs/VERIFICATION.md`（实测命令/证据/P0/未验项）；`docs/UX_STANDARD.md`、
  `docs/RETROFIT_CHECKLIST.md`（统一标准副本）；`README.md`；`LICENSE`。

## task-231 更新（2026-12-26）
- join-time 预置 metadata 泄漏 + auth resync 无 pre-clear 修复（task-222 RISK-B / task-227 metapre 真客户实证）：onJoin \onLock\ 后 \clearScoreboardTeamBossBarForLocked\（bypass）清 join-time 预置 metadata；\inalizeAuthSuccess\ 在 player-list/Tab + scoreboard restore 前新增 metadata-only \clearClientMetadataBeforeAuthRestore\（team remove/score reset+objective remove/全 DisplaySlot null/viewer bossbar remove；不动 PlayerList/Tab/beginMetadataSync/server）。新增 \MetadataRestoreOrderTest\ 3。
- clean build：19 classes / **97 tests**；jar 24,244,683 B SHA-256 `9e566175d5eb6aa73d7321708262d3aef483dbdfeee34c75d9ef57d4efdc25a6`（HEAD `f370d47`）；runServer Done (2.681s)+RCON reload/stop PASS。真客户端 metapre+meta 复测 PASS（impl-2641-fabric task-231retest；locked 全 0→restore→logout 0→login 复，Neo t=404/413；无 already exists/Network Protocol）。详见 docs/VERIFICATION.md task-231 节。
