# UniLogin 1.20.6-Forge — 验证记录（VERIFICATION）

- 记录日期：2026-12-26（Asia/Shanghai）；worktree `D:\Project\UniLogin-worktrees\1.20.6-Forge`（orphan 独立分支，无共同历史）。
- 代码/首提交：`8caed4964aeaa4b2a8cacfb252ca034a620126a4`（`feat(ux,security): bootstrap 1.20.6-Forge ...`，含本文件与 `docs/evidence/`；其后 docs 提交仅记录本行哈希）。
- **本文件记录 task-143 当前最终状态**：MC **1.20.6** / Forge **50.1.51** / **Java 21**（class major 65）；最终 clean build 见 §1。
- 依据：`main` 契约（`docs/contracts/` 7 文件原样副本）、`docs/UX_STANDARD.md`（main 最新 `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`）、
  `docs/RETROFIT_CHECKLIST.md` 全标准；行为参考 1.20.2-Forge `2c5488b` / 1.20.4-Forge `84dd899` / 1.21.1-Forge `864c170`；
  并移植 1.20.6-Fabric WIP 的 task-139 新要求（safeAnchorY 锚点落地、hello reset、mob target/anger/brain 清理、mobTargetImmunity、netty 线程 logout 守卫）。
- 所有 raw E2E 均在 **真实 Forge 1.20.6-50.1.51 Dedicated Server**（Java 21.0.12.1，`online-mode=false`，超平坦世界 surface y=64、feet y=65，
  端口 25862 / RCON 25863，`enforce-secure-profile=false`）上用最终 clean jar 实测。**真实 1.20.6 客户端未启动 → GUI/本地移动冻结/渲染等
  一律 UNVERIFIED（§6）**。

## 1. 环境、构建与产物（最终 clean build）

- 工具链（来自官方 Forge 1.20.6-50.1.51 MDK 实查并实测通过）：
  - **JDK 21**（`C:\Program Files\Java\jdk-21.0.12.1`，java.version 21.0.12.1）；`java.toolchain.languageVersion = 21`，`options.release = 21`。
  - **Gradle 8.12.1 wrapper**（MDK 分发版本）；**ForgeGradle `[6.0.24,6.2)`**；Minecraft **1.20.6**；Forge **50.1.51**；official 1.20.6 mappings。
  - **`reobf = false`**（Forge 50 / 1.20.5+ 以 official Mojang 名运行：**无 SRG、无 `unilogin.refmap.json`**，从 `unilogin.mixins.json` 移除 refmap 并删除旧 refmap 文件）。
  - **GradleUp Shadow 8.3.8**（`com.gradleup.shadow`）：旧 `com.github.johnrengelman.shadow 8.1.1` 的 ASM 不能读 class major 65
    （实测 `Unsupported class file major version 65`），换 8.3.8 后 shadowJar 成功；`build`/`assemble` 直接依赖 `shadowJar`（无 reobf 任务）。
  - `unilogin.mixins.json` `"compatibilityLevel":"JAVA_17"`：Forge 50.1.51 内置 **Mixin 0.8.5** 不识别 `JAVA_21` 枚举（实测启动
    `MixinInitialisationError: ... JAVA_21 which is not recognised`），`JAVA_17` 可启动；mod 自身仍为 Java 21 / major 65（已用 `javap -verbose` 校验）。
  - 已移除 1.20.2 时代的 refmap 测试；`MixinWiringTest` 改为反射校验 1.20.6 official 目标和 no-refmap 契约。
- 命令：`$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'; .\gradlew.bat clean build --no-daemon --console=plain`
  （clean 构建时 `JAVA_TOOL_OPTIONS` 指向本机代理以访问 ForgeGradle mavenizer；仅构建环境）。
- **最终 clean build：BUILD SUCCESSFUL in 1m 26s；49/49 tests（14 个测试类）**；日志 `docs/evidence/clean-build-final.log`。
  - 测试类：AuthFlowTest 3、ClientResetPolicyTest 4、CommandFlowTest 4、ForgeBridgeProxyTest 1、ForgeEventCancelAuditTest 3、
    I18nAndPasswordTest 4、IsolationAnchorPolicyTest 2、IsolationSecurityPolicyTest 3、MixinWiringTest 2、PremiumFlowTest 4、
    ProtocolVectorsTest 3、StorageTest 4、UxConfigTest 5、UxPolicyTest 7 = **49**。
- **最终 clean jar**：`build/libs/UniLogin-1.0.0-1.20.6-Forge.jar`，**21,585,227 字节**，
  SHA-256 **`f25bdf4e1c91170d8e7cb9c25a72bcbf8137c401643bf215e77d3c540a8f51ff`**；
  SHA 快照 `docs/evidence/final-jar.sha256.txt`；`javap -verbose UniLoginMod` → `major version: 65`；jar 内无 `unilogin.refmap.json`、无 `net/minecraft/**`；
  SQLite/MySQL/MariaDB/PostgreSQL/H2/BCrypt 依赖已 shade（sqlite-jdbc 不 relocate，保留 JNI 原生加载）。
- 服务端：官方 `forge-1.20.6-50.1.51-installer.jar --installServer` 安装（Java 21）→ `libraries/net/minecraftforge/forge/1.20.6-50.1.51/win_args.txt`
  启动；最终 clean jar 复制到 `mods/`，raw 全套在 fresh world（删 world/config/unilogin/logs 后重启）上重跑（`final2`）。

## 2. 1.20.6 / Forge 50 平台适配实查

- **Mixin/loading**：Mixin 0.8.5 + ModLauncher 10.2.4；server/client Mixin 列表拆分（server 4 个、client 2 个、common 空）；
  `ServerLoginPacketListenerImplMixin` 目标 `verifyLoginAndFinishConnectionSetup`（official，存在）；`PlayerListMixin` 目标 `placeNewPlayer`（3 参存在）；
  `ServerGamePacketListenerImplMixin` 目标 `shouldHandleMessage`、`handleTeleportToEntityPacket`、`handleMovePlayer`、`handleCustomCommandSuggestions`、`handleClientInformation`；
  `ServerCommonPacketListenerImplMixin` 目标 `send(Packet)` 与 `send(Packet,PacketSendListener)` 两重载；客户端 `Minecraft.setScreen/startAttack/continueAttack/startUseItem`、
  `MultiPlayerGameMode.startDestroyBlock/.../interactAt` 均存在（反射测试 `MixinWiringTest`）。真实 1.20.6 服务端启动 + 所有 raw 通过证明注入生效。
- **Forge 50 网络**：`ChannelBuilder.named(unilogin:auth).optional().networkProtocolVersion(1).eventNetworkChannel()` 存在并工作（编译+raw full/command 全过）；
  payload body 与 1.20.6-Fabric 约定一致，无额外 wrapper。
- **`ServerGamePacketListenerImpl` 1.20.6 实查：51 个 `handle*`**（javap 全列）：
  - 新增/改名：`handleEntityTagQuery(ServerboundEntityTagQueryPacket)`、`handleBlockEntityTagQuery(ServerboundBlockEntityTagQueryPacket)`（1.20.6 加 `Packet` 后缀）、
    `handleSignedChatCommand(ServerboundChatCommandSignedPacket)`、`handleDebugSampleSubscription(ServerboundDebugSampleSubscriptionPacket)`、
    `handleContainerSlotStateChanged(ServerboundContainerSlotStateChangedPacket)`、`handleConfigurationAcknowledged`、`handleChunkBatchReceived`、
    `handleCustomPayload` / `handleClientInformation` / `handlePingRequest` 在 SGL（ClientInformation 不再是 common handler）。
  - **C2S allow-list（9 项）**：`ServerboundAcceptTeleportationPacket`、`ServerboundKeepAlivePacket`、`ServerboundClientInformationPacket`、
    `ServerboundCustomPayloadPacket`、`ServerboundChatCommandPacket`、**`ServerboundChatCommandSignedPacket`**（1.20.5+ 真实客户端签名命令）、
    `ServerboundChatPacket`、`ServerboundCommandSuggestionPacket`、`ServerboundChunkBatchReceivedPacket`。
    其余 1.20.6 C2S 在 `shouldHandleMessage` 中央默认拒绝；`ServerboundTeleportToEntityPacket` 另在 `handleTeleportToEntityPacket` 显式拒绝；
    `ServerboundDebugSampleSubscriptionPacket` / `ServerboundContainerSlotStateChangedPacket` 默认拒绝；`ServerboundPongPacket`/`ResourcePackResponse`/`ConfigurationAcknowledged` 不在 allow-list（测试覆盖）。
  - `IsolationSecurityPolicyTest`：9 项 allow-list 类与 handler 存在性、危险包未允许（1.20.6 实际类名）均通过；`lockedInfoClassificationIsExplicit` 断言
    `ClientboundResetScorePacket` 属于 locked-info drop。
- **Scoreboard/1.20.4+ 风格**：`ServerScoreboard.listPlayerScores(Objective)` 返回 `PlayerScoreEntry`（`owner()`）；`/logout` 主动发
  `ClientboundResetScorePacket(owner, objective)` + Objective remove + 19 display 槽置空 + Team remove + BossBar remove + PlayerInfoRemove(others)；
  `ClientboundSetScorePacket` 与 `ClientboundResetScorePacket` 均在 locked-info 过滤集合中（1.20.2 曾移除 ResetScore，1.20.6 恢复）。
- **其它 API**：`ServerPlayer.level()` 在 1.20.6 返回 `Level`（`groundedAnchorY` 显式转 `ServerLevel`）；`NeutralMob` 只有
  `get/setPersistentAngerTarget` + `get/setRemainingPersistentAngerTime`（无 `setTimeToReachTarget`）；`Mob` 无 `getLastHurtByPlayer()`；
  `ResourceLocation` 构造/`FMLJavaModLoadingContext.get()` 仅 deprecation 警告。编译/测试全部通过（见 §1）。
- **Mixin compatibilityLevel**：`JAVA_17` 仅为 Mixin 枚举上限；这不是字节码目标（§1 的 major 65 校验）。

## 3. 真实服 raw 766 E2E（最终 clean jar，`final2`，fresh world）

命令：`impl-1206-forge\run-final2-1206.ps1`（raw 脚本来自 1.20.6-Fabric WIP 的 1.20.6 raw 测试，复制到 `impl-1206-forge\raw\`；全 raw 客户端 version=1.20.6，
无 Mod、不答 ClientHello；`NODE_PATH` 指向 `cross-e2e\client\node_modules` 供 full/command 脚本 require；raw-anchor 的着陆高度按本服超平坦 feet y=65 适配；
raw89-lockdown 由 1.20.2 脚本改 version 1.20.6；monster 用通用 `monster-probe.js --version=1.20.6`）。

| 套件 | 结果 | 证据（`docs/evidence/`） |
| --- | --- | --- |
| raw full（Challenge→Hello→ModeState/OpenGui→AuthSubmit LOGIN/REGISTER/错密/正确密码；RSA+AEAD） | **23/23 PASS** | `full23-23of23.json` |
| command main（无 hello 聊天命令：/register /login /changepassword /logout /unilogin help/权限/预认证拦截/单条 logout） | **26/26 PASS** | `command-main-26of26.json` |
| command fail3（带 ClientHello 3 次错密→KICK25+disconnect） | **8/8 PASS**（KICK25 wire `05554c474e00010500190000000000000000`） | `command-fail3-8of8.json` |
| command timeout（带 ClientHello，authTimeoutSeconds=10→KICK26+disconnect） | **4/4 PASS** | `command-timeout-4of4.json` |
| raw69（nohello：actionbar 每秒/真实 attempts 3→2→1、三错踢 KICK25+ClearTitles+空 actionbar+重连） | **28/28 PASS** | `raw69-28of28.json` |
| raw69-zh（zh_cn/迟到 ClientSettings 三件套刷新/重连/错密） | **27/27 PASS** | `raw69-zh-27of27.json` |
| raw73（默认 void 完全冻结/即时回锚/look-only/title 正常） | **16/16 PASS** | `raw73-16of16.json` |
| raw76（join→void 前 0 overworld chunk/spawn/position/respawn；spectate 拒绝；重连救援） | **17/17 PASS** | `raw76-17of17.json` |
| raw81（同名/大小写/同 UUID 前置拒绝，旧会话保留，正常重连） | **16/16 PASS** | `raw81-16of16.json` |
| raw82（player_info 仅自己、Tab/聊天隐藏、PlayerInfoRemove 过滤） | **8/8 PASS** | `raw82-8of8.json` |
| **raw97 有状态 meta**（1.20.6 替代 raw91；10 检查，含第三次 logout 与 5s locked spam） | **10/10 PASS** | `raw97-stateful-meta-10of10.json` |
| **raw-anchor void**（空中 y=85 `/logout` → 重锁 void → `/login` 回 grounded y=65） | **5/5 PASS** | `raw-anchor-void-5of5.json` |
| **raw-anchor lockdown**（显式 lockdown 空中 `/logout` 拉回 grounded y=65；`/login` 仍 grounded） | **4/4 PASS** | `raw-anchor-lockdown-4of4.json` |
| **raw89-lockdown**（显式 lockdown 回归：不切 void、锁定动作/可见性守卫、auth/logout/login） | **9/9 PASS** | `raw89-lockdown-9of9.json` |
| raw38-chat（`chatReminderDisplay=chat`，10s 单行） | **13/13 PASS** | `raw38-chat-13of13.json` |
| raw0-interval0（`chatReminderIntervalSeconds=0`，仅首次 guide） | **4/4 PASS** | `raw0-interval0-4of4.json` |
| **monster-safety**（显式 lockdown、默认 difficulty normal、真实僵尸） | **11/11 PASS** | `monster-safety-11of11.json` |
| **合计** | **229/229 PASS**（17 个套件；不含 49 单测） | `final-run.log`、`server-console-final.log` |

- 运行环境：本机 `impl-1206-forge\server`（Forge 50.1.51 + 最终 clean jar）；`final2` 为最终 clean jar（f25bdf4e…）在 fresh world 上的完整重跑；
  `final1` 为 logout 线程守卫加入前的中间 jar（95e9c655…）首轮记录（raw 全套通过；full/command 首跑因 runner 未设 `NODE_PATH` 未能 require
  `minecraft-protocol`，补设后全部通过）——**不作为最终证据**，仅在 scratch 保留。最终 clean jar 上的 229/229 全部来自 `final2`。
- **raw97（10/10）**：RCON 建 team `t97t…` 红 + B、objective `t97o…` dummy + score B=7 + sidebar、bossbar `t97…` 红 + viewers `@a`；A 为 raw 无 Mod 无 hello：
  ① 锁定初始/建元数据期间 team/scoreboard/display/score/boss_bar 包 0；② `/register` 后收到 team add(mode0)、objective add、display sidebar、
  score 7、boss_bar add；③ `/logout` 后收到 Team remove、score reset（`ClientboundResetScorePacket`）、objective remove、display clear(name='')、bossbar remove；
  ④ 锁定期 RCON 改分/改色/Tab 更新被过滤无新包；⑤ `/login` 恢复最新值（score9/蓝）；⑥ 二次 logout 清除；⑦ 二次 login 恢复；⑧ 第三次 logout 清除并 5 秒 RCON 持续更新无泄漏。
- **raw76（17/17）**：新玩家 A 在 void respawn 前 `overworldChunksBeforeVoid=0, overworldSpawns=0, overworldPositions=0, overworldRespawns=0`；
  void chunks 正常；spectate（单发与 30 连发）0 泄漏、仍在 void；C2S deny 列表无泄漏；重连救援。
- **raw-anchor（void 5/5、lockdown 4/4）**：`/register` 后 RCON `tp <user> 7 85 7`（20 格空中，ground feet=65）→ 120ms 内 `/logout` → void 重锁 →
  `/login` 后 S2C Respawn/Position 为 **(7.5,65,7.5)**、RCON Pos y=65（不是 85）；lockdown 下 `/logout` 后 tick 强制拉回 y=65；`/login` 仍 65。
  证实 `safeAnchorY` / `groundedAnchorY` 在 1.20.6 真实世界生效（join/respawn/logout 锚点与 void 返回锚点均取 grounded Y；void grid y=100 不受影响）。
- **lockdown（raw89 9/9 + anchor 4/4 + monster 11/11）**：`protocol.isolationMode=lockdown` 并在运行中 `unilogin reload`；无 void respawn、锁定动作/可见性守卫、auth/logout/login 正常；
  monster 见 §5.3。
- **raw69/69-zh**：28/27 全过（第 3 次错密 KICK25 + ClearTitle + 空 actionbar + disconnect、重连 Login 三件套、迟到 ClientSettings zh_cn 刷新等）。

## 4. Forge 50 事件可取消性审计（2026-12-26，真字节码）

方法：对 Forge 50.1.51 mapped jar 中 `ForgeEvents`/`ClientEvents` 实际引用的事件类逐个 `javap -v`（`RuntimeVisibleAnnotations` 查 `net.minecraftforge.eventbus.api.Cancelable`），
并把结论固化为 `ForgeEventCancelAuditTest`（3 tests，49 套件内）。

| 事件（handler） | Forge 50 @Cancelable | 结论/处理 |
| --- | --- | --- |
| `ServerChatEvent` / `CommandEvent` | **true / true** | `onServerChat`/`onCommand` 直接 setCanceled（锁定聊天/命令拦截） |
| `LivingChangeTargetEvent`（`onTarget`） | **true** | 新 target 为锁定玩家即 `cancel(event)`（经 `isCancelable()` 守卫）；枚举 `LivingTargetType` 实有 **`MOB_TARGET`** 与 **`BEHAVIOR_TARGET`**，同一事件统一取消（不按类型过滤） |
| `LivingSetAttackTargetEvent` | **class 不存在** | 1.8.9 P0 事件在 Forge 50 无同源；`ForgeEventCancelAuditTest` 断言 `ClassNotFoundException`；本分支不引用 |
| `LivingAttackEvent` / `LivingHurtEvent` / `LivingDamageEvent` | true | 锁定受害者取消（纵深防御） |
| `AttackEntityEvent` | true | 锁定攻击者取消 |
| `LivingEntityUseItemEvent.Start` / `.Tick` | true / true | 锁定使用物品取消 |
| `PlayerInteractEvent` 基类 | **false**（基类不直接触发） | `onInteract` 调 `cancel(event)` → 守卫 `!event.isCancelable()` 直接 return，不会 setCanceled |
| ├ `RightClickBlock` / `RightClickItem` / `LeftClickBlock` / `EntityInteract` / `EntityInteractSpecific` | **true** | 取消 + ghost resync（1.20.6） |
| ├ `RightClickEmpty` / `LeftClickEmpty` | **false** | 仅客户端空点击；1.20.6-Forge 客户端交互锁走 `MinecraftMixin`/`MultiPlayerGameModeMixin`（`ci.cancel()`），**ClientEvents 不调用 Forge 交互事件 setCanceled**；服务端 `cancel()` 自动跳过 |
| `BlockEvent.BreakEvent` / `BlockEvent.EntityPlaceEvent` | true / true | 锁定破坏/放置取消 |
| `ItemTossEvent` / `EntityItemPickupEvent` | true / true | 锁定丢物/拾取取消 |
| `PlayerContainerEvent.Open` | **false** | `cancel()` 跳过；fallback `server.execute(() -> { p.closeContainer(); resyncInventory(p); })`（下一 tick 关容器+背包 resync） |
| `EntityMountEvent` / `EntityTravelToDimensionEvent` | true / true | 锁定骑乘/跨维度取消 |
| `PlayerSleepInBedEvent` | **false** | `cancel()` 跳过；fallback `event.setResult(Player.BedSleepingProblem.OTHER_PROBLEM)` |
| 客户端 `ClientEvents` | — | 无 `setCanceled`；`MovementInputUpdateEvent` 仅清 Input（不取消事件）；`InputEvent`/`AttackEntityEvent` 客户端路径在 1.20.6-Forge 未用（客户端锁由 mixin `ci.cancel()`） |
| 未调用 cancel 的 handler | — | `onServerStarting`/`onServerStopping`/`onRegisterCommands`/`onPlayerLoggedIn`/`onPlayerLoggedOut`/`onRespawn`/`onServerTick` 仅生命周期，无取消 |

- **`cancel(Event)` 实现**：`if (event == null || !event.isCancelable()) return;` 再 `event.setCanceled(true)`（保留 UOE 防御 catch）。
- 不可取消事件全部有非 cancel fallback 或（空点击）客户端无操作；绝不依赖 setCanceled 达成保护。
- 与 1.20.1(Forge 47)/1.20.2(Forge 48)/1.21.1(Forge 52) 的 task-122 审计表一致；本分支为 Forge 50 实查 + 1.20.6 专属 `MOB_TARGET`/`BEHAVIOR_TARGET` 与生效事件验证。
- 1.8.9 客户端空点击 setCanceled 崩溃在 1.20.6-Forge 不存在（客户端不通过 Forge 互动事件解锁，且无 1.20.1 `ClientEvents` 旧代码）。

## 5. task-139 / task-143 新增强与验证

### 5.1 锚点落地 `safeAnchorY`（lockdown relock 空中不 floating kick）
- 纯逻辑：`IsolationPolicy.safeAnchorY(currentY,minY,maxY,solidGroundAt,passableAt)` 从 `floor(Y)` 向下最多 24 格找最高 **solid 非液体** 且上方 2 格可通行 → `groundY+1`；
  24 格内无安全列回退 currentY；不抛异常（tests `IsolationAnchorPolicyTest` 2 个：平地 y=65 不变、65.4/75/74.8→65、平台、24 格上限、低天花板、无地面、NaN/Infinity/null/抛异常谓词）。
- Forge 实现：`RuntimeBridge.groundedAnchorY` 默认返回当前 Y（测试/older bridges 兼容）；`ForgeBridge.groundedAnchorY` 用 `ServerLevel.getBlockState` +
  `isSolidRender` + `isAir`/fluid empty + `getCollisionShape().isEmpty()` 实现 `safeAnchorY`；`AuthManager` 在 `onRespawn`、`enterVoidIfEnabled`（返回锚点）、
  `setupAnchorAndRestore`（join/respawn 锚点）、`relockAfterLogout`（`/logout` 锚点）统一使用 `groundedAnchorY`；void 自身 spot anchor（grid y=100）仍 `spot.y()` 不经过它。
- 实测：**raw-anchor void 5/5**（空中 y=85 `/logout` → `/login` 回到 y=65，非 85），**raw-anchor lockdown 4/4**（`/logout` 拉回 y=65；`/login` 仍 65）。证据 §3。

### 5.2 hello reset / 同 JVM 重连
- 新增 `core.client.ClientResetPolicy`：`shouldResetOnJoin(authenticated, helloSent, hasChallengeKey)` 仅当无已接受 Challenge/hello 才允许 join 防御性 reset；
  `decideChallenge` 区分 fresh/REAUTH（`/logout` 后新 Challenge 必须接受）与 IGNORE；`ClientResetPolicyTest` 4 tests（含 FIFO 任务队列复现旧 JOIN 顺序缺陷与新顺序保住 Challenge/hello）。
- `ClientEvents`：
  - `onLoggingIn` 不再无条件 `ClientState.reset()`（Fabric JOIN 回归的同源坑：Challenge 已接受时会被抹掉 → 不再发 ClientHello）；改为仅
    `shouldResetOnJoin(isAuthenticated, helloSent, challenge != null)` 时 reset。
  - `onLoggingOut` 仍立即 reset；`onClientTick` 在 `getConnection()==null || player==null` 且仍有残留 phase/hello/challenge 时 reset（幂等），
    确保 kick/disconnect→同 JVM 再连的第一个 Challenge 时 `helloSent=false` → 重新发送 ClientHello（不重复、不丢）。
  - 首次连接/正常重连的 Challenge 均被保留；ClientState 的 `onChallenge` 已支持 authenticated 后收到新 Challenge 的 REAUTH 语义。
- 说明：本项为纯逻辑 tests + 服务端 raw 重连（raw69 三错踢后重连、raw69-zh 重连、raw76 重连救援、raw81 正常重连）实证；**真实客户端 GUI 的 JOIN/Challenge 时序未实机验证**（UNVERIFIED）。

### 5.3 mob 目标保护（task-122 扩展 + task-139）
- 配置 `protection.mobTargetImmunity`：默认 **true**（`UxConfigTest` 5th test：默认 true、fresh config 写入、显式 false reload 生效）。
- `ForgeEvents.onTarget`：`mobTargetImmunity` 为 true 时，`LivingChangeTargetEvent` 新 target 为锁定玩家 → `cancel(event)`；覆盖 `MOB_TARGET` 与 `BEHAVIOR_TARGET`。
- `clearMobTargetsForLocked(player)`：锁定转换（`LAST_LOCKED` 迁移/首次 join/`/logout` 重锁）+ 每 **8 tick**（`(player.tickCount & 7)==0`）在 64 格 AABB 内、跨全部维度：
  - `Mob.getTarget()==player → setTarget(null)`；`getLastHurtByMob()==player → setLastHurtByMob(null)`；
  - `NeutralMob`：`getPersistentAngerTarget()==player UUID → setPersistentAngerTarget(null)`；`getRemainingPersistentAngerTime()>0 → setRemainingPersistentAngerTime(0)`；
  - `Brain`：`MemoryModuleType.ATTACK_TARGET` 或 `ANGRY_AT` 指向该玩家 → `eraseMemory(...)`（覆盖不调 setTarget 的 brain mob，如猪灵等）；
  - 受 `protection.mobTargetImmunity` 门控；best-effort per mob；认证后 `locked=false` → 新 target 与伤害恢复。
- 实测：**monster-safety 11/11 PASS**（`monster-probe.js --version=1.20.6`，显式 lockdown，默认 `difficulty normal`，真实僵尸）：
  认证玩家在 lockdown 中可被僵尸 targeting/伤害；`/logout` 后已有 target 被清（僵尸 tp 10 格外不返回、health 不再下降、不崩、RCON 正常）；`/login` 后重新 targeting/接近/伤害；
  新 locked join 附近僵尸不选中/不伤害（tp 远离不返回）；`/register` 后恢复 targeting。证据 `monster-safety-11of11.json`。
- 未验证：真实 1.20.6 客户端观感；猪灵等 brain/NeutralMob 的真实场景（机制已实现但 raw 仅僵尸）；其它 mob 类型/高延迟/多玩家同时 logout 未逐项压测。

### 5.4 1.20.6 netty 线程 logout 守卫 + server 线程同步审计
- 1.20.6 实查：`ServerGamePacketListenerImpl.onDisconnect`（bytecode）在调用线程执行 `removePlayerFromWorld → PlayerList.remove → ForgeEventFactory.firePlayerLoggedOut`；
  服务端主动 kick/timeout 时该调用可在 **netty 线程**（`ServerGamePacketListenerImpl.onDisconnect` 不在 server thread）。旧代码在此直接 `prepareDisconnect`（void 传回主世界/清 title）
  会在非 server 线程做世界/模式修改（1.20.6-Fabric 实测 `IllegalStateException` 警告来源）。
- 修复：`ForgeEvents.onPlayerLoggedOut` 用 `MinecraftServer.isSameThread()`；非 server 线程仅 `srv.execute(() -> prepareDisconnect + onPlayerQuit)` 异步延后（**绝不 join/get 等待**）；
  server 线程直接执行；`prepareDisconnect`/`onPlayerQuit` 各自 try/catch 记日志，不让异常传播到 vanilla disconnect。服务端停机/任务拒绝时回退 `onPlayerQuit`（重连救援兜底）。
- 实测：clean jar 上 raw69（三错踢+重连）、raw69-zh、fail3、timeout、raw76（重连救援）、raw81、raw97 等全部通过；server 日志无 `disconnect restore failed`/`IllegalStateException`（`server-console-final.log`）。
- **server 线程同步审计**：全源码 grep `.join(/.get(/.await(/Thread.sleep/synchronized`:
  - 仅 `AuditLog.close()` 在停机关闭 writer 时 `join(3000)`；`Storage.open()` 在启动时 `submit(...).get(20s)`（启动路径，非 tick）及 `Storage.now(f)`（async worker 内等待 DB 结果的设计）；
  无任何 `server.execute(...).join()` / `client.execute(...).get()` / 等待事件循环的同步调用；无 `Thread.sleep`；`synchronized` 仅短临界区（pendingMigrations/pendingPurges 等内存集合）。
  - `server.execute(...)` 仅用于异步调度（onContainerOpen 的 closeContainer+resync、onPlayerLoggedOut netty 线程延迟），从不等待其完成。
  - 本项为源码审计 + 实测不崩/日志无异常；未做 JFR/线程 dump 级延迟测量。

## 6. 未验证项与限制

1. **真实 Minecraft 1.20.6 客户端：UNVERIFIED（本轮未启动）**。GUI/眼睛按钮/title 彩色/actionbar 视觉、客户端本地移动冻结
   （`MovementInputUpdateEvent` 在 1.20.6 的 `Input.tick` 之后清 Input 是否达到 WASD/jump 0 位移 / `maxDev=0.00`）、客户端交互锁/ghost、
   真实客户端 void 画面与 metadata 渲染/`/logout` 画面清除、真实客户端 JOIN/Challenge/重连 hello 时序、真实客户端控制台/键位等，均未实机验证。
   仅：1.20.6 字节码/事件 API 审阅 + 编译 + 49 单测 + raw 服务端模型验证。
2. **默认 void 怪物目标**：monster raw 在显式 lockdown（玩家在真实世界）上验证；默认 void 下锁定玩家在 void 无怪，pre-void 窗口/重连进入期间由同一 `LivingChangeTargetEvent` 守卫与 periodic sweep 覆盖，未单独 raw 复验。
   仅僵尸（未覆盖骷髅/苦力怕/末影人/猪灵等逐个、未覆盖第三方 mod 直接写 Brain/自定义目标）。
3. **玩家/网络/代理边界**：raw 仅 loopback、本机 SQLite、online-mode=false；跨加载器实机互连（1.20.6-Fabric WIP 未完成/未连）、TrueUUID、online-mode=true、MySQL/MariaDB/PostgreSQL/H2、Velocity/代理、
   真实高延迟/多玩家并发、真实旧客户端/其他版本客户端不兼容提示等未验证。
4. **`safeAnchorY` 边界**：仅平地/平台/24 格/无地面等纯逻辑用例 + 真实超平坦 y=65 空中 20 格 raw；水域、半砖/楼梯/可穿液体、下界/末地、世界高度边界、其它方块形状未实机逐项；
   `isSolidRender` 选择可能导致极少数方块上锚点取更下方固体（best-effort，不发明位置）。
5. **事件审计**：`ForgeEventCancelAuditTest` 覆盖关键事件类；其余 handler 只经同一个 `cancel()` 守卫。`LivingChangeTargetEvent` setNewTarget 等边界/其他 mod 在 HIGHEST 阶段再次 setTarget、直接 `brain.setMemory` 且不经过事件的第三方路径未逐一对抗测试；
   periodic sweep 为 64 格内 8 tick 一次，不是逐 tick 全图。
6. **netty 线程守卫**：raw 中 kick/timeout 未观察到 `disconnect restore failed` 警告，但未注入线程断言/断点验证每个断开路径；startup shutdown join 等旧设计未改。
7. **raw 测试来源**：1.20.6-Fabric WIP 的 raw 脚本（task-84/97/139 演进而非独立第三方）；`raw-anchor` 高度按本服 feet y=65 适配；`raw89-lockdown` 由 1.20.2 脚本改 version 1.20.6；
   `raw97` 替代 1.20.2 `raw91`（10 检查含第三次 logout/5s spam）；未照搬 1.20.2 的 raw89-ux/i18n/sec/alias 独立脚本（其行为由 raw69/69-zh/73/76/81/82/97 等覆盖），因此总检查数 229（与 1.20.2 的 250 不同）。
8. **构建提示**：ForgeGradle 首次 setup 需网络/代理；本机 `clean build` 1m26s（依赖已缓存）；对无缓存环境的耗时未测。`clean build` 时 ForgeGradle 重新映射产物可能发出 deprecation 警告（不影响通过）。
### 6.1 证据与复现

- 最终（clean jar `f25bdf4e…`）结果：`docs/evidence/` 下 17 个结果 JSON、`final-run.log`（final2 runner 输出/摘要）、`server-console-final.log`、`clean-build-final.log`、`final-jar.sha256.txt`。
- scratch：`D:\Project\UniLogin-scratch\impl-1206-forge\final2\`（原始结果/日志）、`run-final2-1206.ps1`、`monster-probe.js` 来自 `impl-1202-forge`（通用 --version=1.20.6）、`raw\` 脚本副本；`final1` 仅中间 jar 记录（非最终证据）。
- 关键命令：
  - `$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'; .\gradlew.bat clean build --no-daemon`
  - 服务端：`java -Xms1G -Xmx3G @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.20.6-50.1.51/win_args.txt nogui`（`impl-1206-forge\server`）
  - 套件：`powershell.exe -NoProfile -ExecutionPolicy Bypass -File D:\Project\UniLogin-scratch\impl-1206-forge\run-final2-1206.ps1`
- 未验证/限制如上；任何未实际执行的客户端/跨加载器/数据库断言不得视为已验证。
