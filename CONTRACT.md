# UniLogin 分支契约声明 — 26.4.1-Forge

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
| Minecraft / Loader | 26.4.1 / Forge 26.4.1-68.0.2 |
| Java / 字节码 | Java 25 / major 69 |
| 工具链 | Gradle 9.7.1 wrapper + ForgeGradle `[7.0.17,8)`；26.x 使用 Mojang 官方未混淆类名，无 mappings block |
| 产物 | 唯一 Universal Jar `UniLogin-1.0.0-26.4.1-Forge.jar`（Java 25；内含 SQLite/H2/MySQL/MariaDB/PostgreSQL/HikariCP/BCrypt 依赖，不 shade MC/Forge） |
| 协议通道 | `unilogin:auth`（Forge `EventNetworkChannel`，payload body 与 26.4.1-Fabric 同字节） |

本分支为独立 orphan（不 merge/rebase/cherry-pick 其他分支）；实现以 26.4.1-Fabric（同 MC 26.4.1 /
Mojang official 映射）的共享核心为基线，按 Forge 26.4.1 / EventBus 7 / ForgeGradle 7 / Java 25 适配
loader 层。**Shared core/protocol/schema/i18n/policy 与 26.4.1-Fabric 保持一致；Forge loader glue
为本分支自有实现。**

## 实现范围

- `api/`、`core/`：与 26.4.1-Fabric 相同的纯 Java 核心（协议/加密/DB/密码/i18n/策略/配置/审计）。
- `forge/`：26.4.1 Forge 适配 —— `@Mod` 入口 `UniLoginForge`、`ForgeNetwork`（`EventNetworkChannel`）、
  `ForgeCommands`、`ProtectionManager`、`LockedPacketFilter`、`ChatFx`、`TrueUuidBridge`、`AuthSession`、
  服务端 mixins（`forge/mixin/*`）、客户端类和 mixins（`forge/client/**`）。
- Forge 事件层（EventBus 7）：
  - 生命周期：`ServerStarting/Started/Stopping/StoppedEvent`、`PlayerLoggedIn/OutEvent`、
    `ServerTickEvent.Post`、`RegisterCommandsEvent`、`ServerChatEvent`。
  - 保护：`LivingDamageEvent`、`LivingChangeTargetEvent`（BEHAVIOR_TARGET + MOB_TARGET）、
    `PlayerInteractEvent.RightClickBlock/LeftClickBlock/RightClickItem`（可取消）与
    `RightClickEmpty/LeftClickEmpty`（**不可取消**，仅观察 + resync）、`AttackEntityEvent`、
    `BlockEvent.BreakEvent`。
  - 所有取消经 `CancellableEventBus` predicate 返回 true；**源码 0 处 `setCanceled`**。
- 隔离：默认 `isolationMode=void`（`data/unilogin/dimension/void.json` + `dimension_type/void.json`，
  纯 datapack，无 Java 维度注册）；`lockdown` 走 `safeAnchorY` 地面锚点（64 格向下扫描 full solid
  非液体 + 上方两格可通行；standing 不变；无安全列回退 posY）。
- UX：ACTIONBAR、TITLE/命令 SUBTITLE、迟到 locale、nohello、clear 顺序、三错踢、kick 先清 title 等，
  由共享 26.4.1 实现 + `core/client/*` 策略 + `i18n` 10 语种 167 keys 提供。
- 客户端：`UniLoginForgeClient` 用 Forge `ClientTickEvent.Post`、`ClientPlayerNetworkEvent.LoggingIn/Out`；
  客户端 GUI/输入冻结 mixins 位于单独 `unilogin.client.mixins.json`，dedicated server 不加载。

## 与 26.4.1-Fabric 的 Forge 侧差异（非契约修订）

1. 网络：`PayloadTypeRegistry`/`ServerPlayNetworking` → Forge `EventNetworkChannel` + `CustomPayloadEvent`；
   wire body 字节不变（`[u8 messageType] || appFrame`）。
2. 事件：Fabric callbacks → Forge EventBus 7 静态 `BUS.addListener`；伤害 `ALLOW_DAMAGE` →
   `LivingDamageEvent`（可取消 predicate）；新增 `LivingChangeTargetEvent` 清 target +
   `clearLockedTargets` 钩子（Fabric 原实现依赖 ALLOW_DAMAGE + tick）。
3. `FabricLoader.getInstance().getConfigDir()` → 工作目录 `config/`（`Paths.get("config")`）。
4. `ClientPlayConnectionEvents`/`ClientTickEvents` → Forge `ClientPlayerNetworkEvent.LoggingIn/LoggingOut`
   + `ClientTickEvent.Post`；`DistExecutor` 在 26.4.1 Forge 不存在 → 反射 + `FMLEnvironment.dist`
   判定，dedicated 不解析客户端类。
5. Mixin 0.8.7 `CompatibilityLevel` 最高 `JAVA_21`（不支持 `JAVA_25` 字样）：mixin JSON 使用
   `JAVA_21`；服务端启动成功且无 injection 错误（未做逐 Mixin 行为验证）。
6. Forge 26.4.1 的 `EventBus 7` 没有 `setCanceled`；可取消语义由 predicate/listener 返回值表达，
   本分支不使用 `setCanceled`/`isCancelable` 旧 API。

## 未验证项 / 偏离（如实）

- **未执行协议 raw E2E、游戏内玩家路径、客户端 GUI/输入冻结、战斗/void 行为验证**：本机没有可用的
  26.4.1 协议/客户端库；真实证据为 clean build + 97 tests + Forge 26.4.1 专服 `runServer` 启动 /
  `isolationMode=void` 数据包装载 / SQLite ready / RCON 命令、别名、reload / 优雅停止。
- `runServer` 为开发式 26.4.1 Forge 运行（`forge_userdev_server`）；未单独执行安装器生产服。
- 逐 Mixin 注入结果与客户端 mixins 未做运行断言；`JAVA_21` compatibility level 是 0.8.7 限制下的
  可用选择（Forge 26.4.1 启动成功）。
- 共享实现/文档中保留的少量 "Fabric" 历史注释不改变 Forge 行为；本分支契约以本文件为准。
- **P0（void→overworld）— 真客户端 PASS（task-177）**：task-169 回移（`restoreFromVoid(..., resumeChunkTracking)` 仅 `onUnlock`、`moved`/disconnect 守卫、`PlayerChunkSender` 流控重置 + `chunkSource.move`、`PlayerLoggedOutEvent` 线程守卫）+ `ForgeNetwork` `.networkProtocolVersion(1).optional()` 顺序。真 26.4.1 Forge dev client（3d8bf4f）：`/register` screen=null 15 ticks、W40 maxDev 8.218；freeze 0；`/login`/`/login gui` 8.375；错密/重连 PASS。**task-196**：Forge MoveGuard A 线程修复（mixin HEAD 非 server 线程只 return、server 线程再 cancel/snap；`onMovePacket/onLookPacket` 线程门控；`resyncBlock/resyncInventory` off-thread→`server.execute`）；97 tests；task-196 后真客户端未重跑 → moved+并发 relock UNVERIFIED。见 VERIFICATION §5/§8。

## 验证入口

- 构建/测试/服务端证据与审计：`docs/VERIFICATION.md`
- 统一 UX 标准：`docs/UX_STANDARD.md`；retrofit 清单：`docs/RETROFIT_CHECKLIST.md`
- [LICENSE](LICENSE)、[README.md](README.md)

## task-196 更新（2026-12-26）
- Forge MoveGuard A 线程修复（task-194 ADDENDUM14）：ServerPlayNetworkHandlerMixin handleMovePlayer HEAD 非 server 线程只 return（不 cancel/teleport/改状态），server 线程再 guard cancel/snap；UniLoginServer.onMovePacket/onLookPacket 内部线程门控；esyncBlock/resyncInventory off-thread 改 server.execute（P2）；MoveGuardPolicyTest + MoveGuardWiringTest。
- clean build：19 classes / **100 tests**；jar SHA-256 c7dd6f1be731272ca849714ec12e5a4ee20fab76bea127920c21e2be3070616f；真服启动/RCON 通过；task-201 真 Forge dev client 回归 PASS（0b0f34b，含 moved+并发 relock ×3；§9）。
- 详见 docs/VERIFICATION.md §5.4/§8。

## task-201 更新（2026-12-26）
- task-196 后真 26.4.1 Forge dev client 回归 **PASS**（0b0f34b/jar cc438825…/97 tests，impl-2641-fabric harness）：/register 11 ticks screen=null→W40 maxDev=8.218；freeze 0；/login//login gui 8.375；错密/重连；**moved+并发 relock ×3 PASS**（server Invalid move=0/duplicate position=0/kicked=0）；证据 untime-2641\evidence\task-201\。详见 docs/VERIFICATION.md §9。

## task-231 更新（2026-12-26）
- join-time 预置 metadata 泄漏 + auth resync 无 pre-clear 修复（task-222 RISK-B / task-227 metapre 真客户实证）：onJoin \onLock\ 后 \clearScoreboardTeamBossBarForLocked\（bypass）清 join-time 预置 metadata；\inalizeAuthSuccess\ 在 player-list/Tab + scoreboard restore 前新增 metadata-only \clearClientMetadataBeforeAuthRestore\（team remove/score reset+objective remove/全 DisplaySlot null/viewer bossbar remove；不动 PlayerList/Tab/beginMetadataSync/server）。新增 \MetadataRestoreOrderTest\ 3。
- clean build：20 classes / **100 tests**；jar 21,714,679 B SHA-256 `c7dd6f1be731272ca849714ec12e5a4ee20fab76bea127920c21e2be3070616f`（HEAD `46273a7`）；runServer Done (0.985s)+RCON reload/stop PASS。真客户端 metapre+meta 复测 PASS（impl-2641-fabric task-231retest；locked 全 0→restore→logout 0→login 复，Forge t=422/400；无 already exists/Network Protocol）。详见 docs/VERIFICATION.md task-231 节。
