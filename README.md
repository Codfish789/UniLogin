# UniLogin — 26.4.1-Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护（26.4.1 默认
`unilogin:void` 隔离）、加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256
密码存储、账号/IP 临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API 与可选客户端
GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天 `/register`、`/login` 即可。

本仓库是 `26.4.1-Forge` **orphan 独立分支**（无跨分支共同历史）。同 MC 26.4.1 的 Fabric 实现
（`26.4.1-Fabric`，commit `6e0ed8c`）提供了同版本 Mojang 官方映射下的完整共享核心；本分支将其
loader 无关核心（`api`/`core` 与 26.4.1-Fabric 相同）移植到 **Forge 26.4.1-68.0.2 / ForgeGradle 7 /
Java 25 / EventBus 7**，并补齐 Forge 侧生命周期、网络、事件与安全适配。**见
[docs/VERIFICATION.md](docs/VERIFICATION.md) 的实测范围与未验证项。**

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 基础包 | `io.github.codfish789.unilogin` |
| API 包 | `io.github.codfish789.unilogin.api` |
| Minecraft / 加载器 | 26.4.1 / Forge 26.4.1-68.0.2（Java 25，class major 69） |
| 构建工具链 | Gradle 9.7.1 wrapper + ForgeGradle `[7.0.17,8)` + Java 25 toolchain（26.x 无混淆，无 mappings block） |
| 协议通道 | `unilogin:auth`（Forge `EventNetworkChannel` 原始字节，body = `[u8 type] || appFrame`） |
| Universal Jar | `UniLogin-1.0.0-26.4.1-Forge.jar` |

## 构建

需要 JDK 25（本机实测 `C:\Program Files\Java\jdk-25.0.4.1`）；ForgeGradle 7 通过 Gradle 9.7.1 wrapper
运行，`java.toolchain.languageVersion = 25`。

```powershell
cd D:\Project\UniLogin-worktrees\26.4.1-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.4.1'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build --console=plain
```

产物唯一：`build/libs/UniLogin-1.0.0-26.4.1-Forge.jar`（`jar` 中间产物在 `build/devlibs`）。
最终 clean build：**21,714,679 bytes**，SHA-256
`c7dd6f1be731272ca849714ec12e5a4ee20fab76bea127920c21e2be3070616f`，**19 测试类  / 100 tests / 0 failures**。
Jar 内无 `net/minecraft`/`net/minecraftforge` 类；Java 25（major 69）；manifest 带
`MixinConfigs: unilogin.mixins.json,unilogin.client.mixins.json`。

## 运行（开发实测）

```powershell
# run/eula.txt = eula=true; run/server.properties: online-mode=false, server-port=25842,
# enable-rcon=true, rcon.port=25843, rcon.password=<throw-away>, level-type=flat
.\gradlew.bat runServer --console=plain
# RCON: list / unilogin / l / reg / cp / ul / unilogin reload / stop
```

实测：真实 26.4.1-Forge 专服（JDK 25）启动到 `Done`，mod 加载，`storage=SQLITE (ready)`，
`isolationMode=void`（`unilogin:void` 数据包维度成功载入并保存），命令与别名注册成功，
RCON `list` / `unilogin` / `/l` / `/reg` / `/cp` / `/ul` / `unilogin reload` / `stop` 正常。
生产部署：把 `build/libs/UniLogin-1.0.0-26.4.1-Forge.jar` 放入 26.4.1 Forge 服务端 `mods/` 即可；
配置位于工作目录 `config/unilogin/config.json`。**本分支未做协议级/客户端级实机验证（见下）。**

## 功能与 26.4.1 标准

共享实现移植自 26.4.1-Fabric（commit `6e0ed8c`，83 tests），包含：

- **UX / i18n**：原生 ACTIONBAR（`Time left: Ns · Attempts left: N` / `剩余时间：N 秒 · 剩余次数：N`）；
  TITLE 常驻彩色渐变、SUBTITLE 仅命令无秒数；错密 attempts 即时 3→2→1；auth/GUI/chat/interval0/
  kick 先 CLEAR + 空 actionbar 再断开；`/logout` 重显；迟到 ClientSettings 三件套 en↔zh；nohello 同等；
  display=chat/off；10 语种 167 keys。
- **隔离**：默认 `isolationMode=void`（纯 datapack JSON `data/unilogin/dimension*/void.json`，无 Java
  维度注册）：未认证玩家 SPECTATOR 传到每人独立 void 点，服务端即时回锚 + 每 tick 冻结 + look-only；
  客户端通过 `LocalPlayerInputMixin`（Input.tick AFTER+TAIL）等本地输入冻结；auth/logout/重连救援/
  `/login gui`。显式 `isolationMode=lockdown` 走 `safeAnchorY` 地面锚点。
- **安全**：C2S allowlist / 真实 26.4.1 包与 handler；common/game outbound 过滤（含 chunk batch 放行）；
  join→void 前 0 overworld chunk/spawn/position；登录阶段前置 dup（同名/大小写/同 UUID，旧会话保留）；
  Tab 仅自己 / Team / Scoreboard(sidebar) / BossBar / 他人聊天 / join-leave / header-footer / 死亡消息
  隐藏 → auth 恢复 → `/logout` 主动清除 → login 恢复；别名真 root；chat 三错踢/踢出先清 title；
  `safeAnchorY`；重连 hello reset；怪物 target 清理。
- **Forge 事件适配（26.4.1 EventBus 7，`net.minecraftforge.eventbus.api.bus.*`）**：
  - 全部监听以 `Event.BUS.addListener(...)` 注册；可取消事件使用 `CancellableEventBus` 的
    `Predicate`/`Consumer` 返回语义（**predicate 返回 true 即取消**）。源码 **无任何 `setCanceled` 调用**。
  - `LivingChangeTargetEvent`（`CancellableEventBus`，BEHAVIOR_TARGET 与 MOB_TARGET 同一总线）：
    新目标为锁定玩家 → `setNewTarget(null)` + 返回 true；`ProtectionManager.clearLockedTargets` 在
    `onLock`/`onRelock` 清既有 mob target 与 revenge；认证后不拦截（恢复）。
  - `PlayerInteractEvent.RightClickBlock` / `LeftClickBlock` / `RightClickItem`：`CancellableEventBus`
    → 锁定则 resync 方块/背包并返回 true。`PlayerInteractEvent.RightClickEmpty` / `LeftClickEmpty`：
    **非可取消**（普通 `EventBus`），只注册观察者做背包 resync，不取消、不调用 setCanceled。
  - `LivingDamageEvent`（可取消 predicate）→ 锁定玩家免疫全部伤害；`AttackEntityEvent`、
    `BlockEvent.BreakEvent` 同样经可取消总线拦截并 resync。
- **safeAnchorY**（`ProtectionManager`）：向下最多 64 格找 full solid、非液体、`isCollisionShapeFullBlock`
  的方块，且其上方 feet/head 两格 `!isSolid() && fluidState.isEmpty()` → ground top；standing 原 feet Y
  不变，无安全列/chunk 未加载回退当前 Y；锁定每 tick 清 motion/fall/onGround。
- **网络**：`ForgeNetwork` 使用 `ChannelBuilder.named(unilogin:auth).optional().networkProtocolVersion(1)
  .eventNetworkChannel()`；`CustomPayloadEvent` 读取 `FriendlyByteBuf` 全量字节交给 `UniLoginServer.handleInbound`；
  C2S `PacketDistributor.SERVER.noArg()`，S2C `PacketDistributor.PLAYER.with(player)`。未授权客户端
  不会因 Forge 通道缺失被拒绝（optional）。
- **客户端**：客户端类仅在物理客户端加载（`FMLEnvironment.dist == CLIENT` 反射 + `Dist.CLIENT` 判定；
  dedicated server 日志无 `client GUI initialized`）。`UniLoginForgeClient` 用 Forge 的
  `TickEvent.ClientTickEvent.Post`、`ClientPlayerNetworkEvent.LoggingIn/LoggingOut`
  （reset + onConnectionJoin / clearForDisconnect，重连重发 ClientHello）替代 Fabric 回调。
  GUI 与 26.4.1 客户端 mixins（`unilogin.client.mixins.json`）保留在 Universal Jar 中，
  仅客户端加载。

## 文档

- [CONTRACT.md](CONTRACT.md)：本分支契约声明、实现边界与偏离。
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md)、[docs/RETROFIT_CHECKLIST.md](docs/RETROFIT_CHECKLIST.md)：
  统一标准副本（main 文件级）。
- [docs/VERIFICATION.md](docs/VERIFICATION.md)：真实构建/测试/服务端证据、Forge 审计矩阵、未验证项。
- [LICENSE](LICENSE)。

## 已知限制（摘要）

- **未验证（UNVERIFIED）**：协议 raw E2E、游戏内玩家/聊天命令路径、客户端 GUI/输入冻结、战斗/void
  传输行为、每个 Mixin 注入的行为级验证。目前真实证据只到 **clean build + 97 单测 + 26.4.1 Forge
  专服启动/配置/self-check/RCON 命令与别名/优雅停机**。
- 26.4.1 的 Mixin 0.8.7 的 `CompatibilityLevel` 枚举最高为 `JAVA_21`（无 `JAVA_25`）；本分支
  mixin 配置使用 `JAVA_21`（Forge/ModLauncher 26.4.1 接受，服务端启动无 injection 错误），
  但未做逐 Mixin 的变换断言/客户端验证。
- `runServer` 为 ForgeGradle 开发运行方式（`forge_userdev_server`），未单独执行安装器式生产服；
  两者使用同一 Forge 26.4.1-68.0.2 jar。
- 共享实现中保留少量 "Fabric" 历史注释/文案（协议/行为不变）；本文件与 CONTRACT/VERIFICATION
  按 Forge 实况描述。
- **P0（void→overworld）— 真客户端 PASS（task-177）**：task-169 回移（`PlayerChunkSender` 流控重置 + 仅 `onUnlock` 的 `chunkSource.move` + logout 线程守卫 + channel version 顺序）后，真 26.4.1 Forge dev client（ForgeGradle 7 runClient，3d8bf4f）：`/register` LoadingScreen **15 ticks** 消失 → W40 maxDev **8.218**；`/logout`/错密 3→2→1/重连/`/login` maxDev 8.375/`/login gui` mode=1 maxDev 8.375；FREEZE 0.00000（task-177）。**task-196**：Forge MoveGuard A 线程修复 — `ServerPlayNetworkHandlerMixin` handleMovePlayer HEAD 非 server 线程只 return（不 cancel/不 teleport/不改状态），server 线程再 cancel/snap；`UniLoginServer.onMovePacket/onLookPacket` 内部线程门控；`resyncBlock/resyncInventory` off-thread 改 `server.execute`（P2）；新增 `MoveGuardPolicyTest`+`MoveGuardWiringTest`。97 tests；真服启动/RCON 通过；task-196 后真客户端未重跑，**moved+并发 relock UNVERIFIED**（§5/§8）。

## task-196 更新（2026-12-26）
- Forge MoveGuard A 线程修复（task-194 ADDENDUM14）：ServerPlayNetworkHandlerMixin handleMovePlayer HEAD 非 server 线程只 return（不 cancel/teleport/改状态），server 线程再 guard cancel/snap；UniLoginServer.onMovePacket/onLookPacket 内部线程门控；esyncBlock/resyncInventory off-thread 改 server.execute（P2）；MoveGuardPolicyTest + MoveGuardWiringTest。
- clean build：19 classes / **100 tests**；jar SHA-256 c7dd6f1be731272ca849714ec12e5a4ee20fab76bea127920c21e2be3070616f；真服启动/RCON 通过；task-201 真 Forge dev client 回归 PASS（0b0f34b，含 moved+并发 relock ×3；§9）。
- 详见 docs/VERIFICATION.md §5.4/§8。

## task-201 更新（2026-12-26）
- task-196 后真 26.4.1 Forge dev client 回归 **PASS**（0b0f34b/jar cc438825…/97 tests，impl-2641-fabric harness）：/register 11 ticks screen=null→W40 maxDev=8.218；freeze 0；/login//login gui 8.375；错密/重连；**moved+并发 relock ×3 PASS**（server Invalid move=0/duplicate position=0/kicked=0）；证据 untime-2641\evidence\task-201\。详见 docs/VERIFICATION.md §9。

## task-231 更新（2026-12-26）
- join-time 预置 metadata 泄漏 + auth resync 无 pre-clear 修复（task-222 RISK-B / task-227 metapre 真客户实证）：onJoin \onLock\ 后 \clearScoreboardTeamBossBarForLocked\（bypass）清 join-time 预置 metadata；\inalizeAuthSuccess\ 在 player-list/Tab + scoreboard restore 前新增 metadata-only \clearClientMetadataBeforeAuthRestore\（team remove/score reset+objective remove/全 DisplaySlot null/viewer bossbar remove；不动 PlayerList/Tab/beginMetadataSync/server）。新增 \MetadataRestoreOrderTest\ 3。
- clean build：20 classes / **100 tests**；jar 21,714,679 B SHA-256 `c7dd6f1be731272ca849714ec12e5a4ee20fab76bea127920c21e2be3070616f`（HEAD `46273a7`）；runServer Done (0.985s)+RCON reload/stop PASS。真客户端 metapre+meta 复测 PASS（impl-2641-fabric task-231retest；locked 全 0→restore→logout 0→login 复，Forge t=422/400；无 already exists/Network Protocol）。详见 docs/VERIFICATION.md task-231 节。
