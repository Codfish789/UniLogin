# UniLogin 1.20.6-Forge — 验证记录（VERIFICATION）

- 记录日期：2026-12-26（Asia/Shanghai）；worktree `D:\Project\UniLogin-worktrees\1.20.6-Forge`（orphan 独立分支，无共同历史）。
- 代码/首提交：`8caed4964aeaa4b2a8cacfb252ca034a620126a4`（`feat(ux,security): bootstrap 1.20.6-Forge ...`，含本文件与 `docs/evidence/`；其后 docs 提交仅记录本行哈希）。
- **task-157 当前最终提交**：`482698cd19cff7f985fd6c1e79565003d5247e9a`（两处真客户端 P0 修复：ChannelBuilder 顺序 + proactive AuthResult 解析）；`gradlew build --no-daemon` **52 tests / 15 类**；**最终 jar `0de8d806…` 21,585,387 B**；旧 `f25bdf4e…` 真实 Forge 客户端无法握手，作废。详见 **§9**。
- **本文件记录 task-143 初始交付 + task-157 真客户端修复后的当前最终状态**（最终状态见 §9）：MC **1.20.6** / Forge **50.1.51** / **Java 21**（class major 65）；初始 clean build 见 §1。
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

---

## 9. task-157：真实 1.20.6-Forge 客户端验证 + 两处真客户端 P0 修复（当前最终状态）

> task-143 交付时真实 1.20.6 客户端为 UNVERIFIED。task-157 用 **Forge 50.1.51 `runClient`**（真实客户端，MDK/Gradle 8.12.1/FG `[6.0.24,6.2)`/JDK 21）+ test-only `ForgeAutoClient` harness 实跑，暴露并修复两处 **raw 766 完全无法发现** 的 P0：
> **(1)** `ChannelBuilder.optional().networkProtocolVersion(...)` 顺序 → Forge client/server channel 握手互拒；
> **(2)** `ProtocolCodec.parseAuthResult` 过度校验拒绝契约 §3.4 proactive chat-OK → 聊天 `/register` 成功后客户端 `ClientState` 卡 `CHAT_MODE/authPending=true/locked=true`（服务端已认证、玩家回 overworld，但客户端 `MovementInputUpdateEvent` 本地锁一直清 input，W 不动）。
> 修复前 **1.20.2/1.20.4/1.20.6/1.21.1/26.4.1-Forge 同构**（lead 全仓扫描确认；1.20.1-Forge/NeoForge 旧 SimpleChannel 不受影响）。

### 9.1 最终产物（task-157 修复后）

- 代码提交：**`482698cd19cff7f985fd6c1e79565003d5247e9a`**（`fix(client,protocol): fix real Forge client channel handshake and proactive AuthResult acceptance (task-157)`）；其上 `945d5c7`（task-143 docs）/`8caed49`（task-143 首提交）。
- 构建：`gradlew build --no-daemon`（本机 JDK 21.0.12.1 + 代理）→ **BUILD SUCCESSFUL in 56s，52/52 tests（15 个测试类）**；新增 `ChatAuthResultAcceptanceTest`（3 tests：proactive OK method 1..4 → parse 成功 + `authResultAccepted` true + `interactionLocked(false,true,...)`=false；request-based GUI 匹配 pendingId；非法形状仍拒）。
- **最终 jar**：`build/libs/UniLogin-1.0.0-1.20.6-Forge.jar`，**21,585,387 字节**，SHA-256 **`0de8d8067f174734e7ec7b79e39412302428fff69fd29bd45ef0907f2756ca30`**（覆盖旧 `f25bdf4e…`；旧 jar 真实 Forge 客户端无法握手，**作废**）。SHA 快照 `docs/evidence/final-jar.sha256.txt` 已更新。
- 修复后 raw 766 回归（新 jar + fresh world，`final3`）：见 §9.5（**229/229 PASS，final3**）。
- 说明：task-143 的 §1–§7 记录 `8caed49`/`f25bdf4e…`/49 tests 为历史（raw 229 全过仍成立，raw 无 Forge 通道握手与 Java parser）；真实客户端相关结论以本节 + §9.4/§9.5 为准。task-157 修复构建为 `gradlew build --no-daemon`（不是 clean；前一 clean build 在此 build 目录基础上，class 重新编译 52 tests 全过）。

### 9.2 P0-1：Forge client/server channel 握手互拒（ChannelBuilder 顺序）

- **现象**：真实 Forge 50 runClient 连接专用服（最终 task-143 jar）在 Configuration 阶段即被断开：
  客户端 `NetworkRegistry: Channels [unilogin:auth] rejected their server side version number` → `ForgePacketHandler: Terminating connection with server, mismatched channel list` → `Client disconnected with reason: Connection closed - mismatched mod channel list`。未进入 Play、未收到 Challenge。raw 客户端无 Forge channel 协商 → 不影响。
- **根因**：`Network.register()`：`ChannelBuilder.named(CHANNEL_ID).optional().networkProtocolVersion(Protocol.VERSION).eventNetworkChannel()`。Forge 50 的 `ChannelBuilder.optional()` = `optionalServer()` + `optionalClient()`：二者在**调用时**用当前 `networkProtocolVersion`（默认 **0**）构造并缓存 `acceptedVersions = exact(0).or(ACCEPT_VANILLA).or(ACCEPT_MISSING)`（javap `ChannelBuilder.optional/getClientAcceptedVersions` 确认）；随后 `.networkProtocolVersion(1)` 只改 advertised version=1，accepted 集仍 exact(0) → 双方 advertised 1 却只接受 0，互拒（服务端也可观察到对称报错 `rejected their client side version number`）。
- **修复（一行顺序）**：`ChannelBuilder.named(CHANNEL_ID).networkProtocolVersion(Protocol.VERSION).optional().eventNetworkChannel()`（`forge/Network.java`）。
- **验证**：修复后的 client（scratch）+ 同顺序修复的 server（scratch）→ 成功握手进 Play、进入 `unilogin:void`；含对角证据：仅修 client 时旧 server 报 `rejected their client side version number`（对称）。最终 0de8d806 服务端 + 同步源码的 scratch client 全套真实客户端场景通过。
- **影响范围**：1.20.2/1.20.4/1.20.6/1.21.1/26.4.1-Forge 同构（lead 全仓扫描）；本分支已修；其他分支由各自 owner 按 lead 调度同修。

### 9.3 P0-2：proactive chat-OK AuthResult 被 Java parser 拒绝 → 客户端本地锁不释放

- **现象**：P0-1 修后真实客户端可进 void & 显示 title/actionbar、9 键 maxDev=0.00、look/RCON tp 正常；chat `/register` 后服务端日志 `void isolation: ... returned to minecraft:overworld`、客户端收到 1 条绿色成功 chat、HUD 清空、位置回原位 SURVIVAL——但 **客户端 `ClientState.phase=CHAT_MODE, authPending=true, locked=true`**，`MovementInputUpdateEvent` 仍持续清 input，W 2s 位移 0.000（`forwardImpulse=0.0`）；且 `onAuthResult` 未执行（诊断：S2C type=4 len=32 `checkHeader=OK` 到达，但 `onAuthResult` 无日志 → `ProtocolCodec.parseAuthResult` 抛异常被 `onServerFrame` catch 吞掉）。
- **根因**：chat-command/auto-login 成功时 server 发契约 §3.4 的 **proactive OK**：`action=0, requestId=0, code=0(OK), remaining=0xFF, authMethod=1`；`ProtocolCodec.parseAuthResult` 旧逻辑：`if (code == OK && method != 0 && action != LOGIN && action != REGISTER) throw malformed("OK with authMethod requires login/register action")` → 抛 `ProtocolFormatException`。raw 766 用 Node parser，未走该 Java parser，故 229 全过也未暴露。
- **修复**：`ProtocolCodec.parseAuthResult` 放行 `requestId==0 && action==0` 的 OK+authMethod1..4（其它仍拒：`action=0+requestId!=0+method1`、`OK method0 action0`、`OK remaining!=0xFF`、`non-OK method!=0`、`action>2`、`method>4`）；新增 `ClientViewPolicy.authResultAccepted(action, requestId, code, authMethod, pendingId)`（proactive OK 或 requestId 匹配 pendingId；`requestId!=0` 时仍需 LOGIN/REGISTER 由 parser 保证）并在 `ClientState.onAuthResult` 使用；`ChatAuthResultAcceptanceTest` 3 tests 固化（含 `interactionLocked(false,true,...)`=false）。
- **验证**：修复后 `client-main` 场景：`phase=AUTHENTICATED authPending=false helloSent=false locked=false`，W 位移 **6.216 格**（`forwardImpulse=1.0`），`overworld_movement_allowed_after_register` PASS；后续 `/logout` REAUTH / Login / 错误密码全部正常。

### 9.4 真实 Forge 1.20.6 客户端验证结果（最终 jar `0de8d806…`，Forge 50.1.51 runClient，JDK 21）

**Harness（test-only，scratch）**：`impl-1206-forge\clientprobe\worktree` = 1.20.6-Forge 源码拷贝 + test-only `e2e/harness/ForgeAutoClient.java`（**不进产品 jar/worktree**）。
- Forge 50 dev runClient 适配（均为 scratch）：`sourceSets.main.output.resourcesDir = build/classes/java/main`（Forge 50 runClient 只把 resourcesDir 当 mod 文件扫描；不合并会 `constructed 0 mods`）；dev 目录加 `META-INF/MANIFEST.MF`（`MixinConfigs: unilogin.mixins.json`）以让 `MinecraftMixin`/`MultiPlayerGameModeMixin` 早加载（否则 dev 无 manifest → `MixinTargetAlreadyLoadedException`；生产 jar manifest 已有 MixinConfigs，server manifest 路径已由专用服使用验证）；runtimeClasspath 排除重复 `commons-logging:1.2`（Forge 50 runClient module `org.apache.commons.logging`/`commons.logging` 冲突，mod 无关）；`-DignoreList=commons-logging-1.1.3.jar`；`--no-daemon`；`-PclientUser=<user>` 覆盖 `--username`；`--args=--quickPlayMultiplayer 127.0.0.1:25864 --width W --height H`。
- Harness 能力：真实 client 逻辑（自动 quickPlay；`KeyMapping.setDown` 真按键；`mc.player.getYRot/setYRot` 模拟鼠标 look；`Screenshot.grab` 真实 framebuffer 截图；`ClientState` / `Gui` 字段经反射读真实状态；ChatComponent `allMessages` 读真实聊天；`Screenshot` PNG 存 `run/screenshots`）；RCON（node helper）做 `/tp` 与 team/objective/bossbar 建态；输出 `run/e2e-harness.log` → `logs/client-*-harness.log`。
- 场景由 runner 驱动（`run-forge-client.ps1`, `run-client-suite2.ps1`）；client 用 CHAT 模式（`run/config/unilogin/client.json` lastUiMode=CHAT）测 chat/title/actionbar/冻结；`/login gui` 场景亦然（默认 GUI 客户端自动开屏另行在 GUI 场景说明）。

| 场景（user 示例） | 结果 | 关键实测（真实 client 状态/截图） |
| --- | --- | --- |
| **client-main**（Forge157N, 1280×720, CHAT） | **44/44 PASS** | void=unilogin:void, SPECTATOR, nonAir17=0, entities=1, worldPlayers=1, tab=[仅自己]；title `[ Register ]` colors=10, subtitle `/register <password> <confirm>`, actionbar `Time left: 59s · Attempts left: 3`；**9 键全 maxDev=0.00**（W 2s / S,A,D 1s / SPACE 1.5s / SHIFT 1s / W+SPACE 1.75s / W+SPACE+SPRINT 1.5s / W+SPACE+SHIFT 1.5s；anchor/pos 不变）；look yaw 65.0/pitch -22.0 保持且 dev 0.00；RCON `tp 10 90 10` → 1 tick 回 void anchor dev 0.00；`/register` → overworld SURVIVAL at server return anchor (2.50,65.00,6.50)（RCON 原锚点）title/subtitle/actionbar 空；1 条绿色 `Registration successful.`；W 30 ticks **moved=6.216**（AUTHENTICATED/locked=false）；`/logout` → void SPECTATOR、`[ Login ]` colors=7、`/login <password>`、Attempts 3、1 条 `Logged out. [Window login]`；logout 后 W 2s **maxDev=0.00**；错密 1→attempts 2（303ms）/错密 2→attempts 1（296ms）/第 3 次→**DisconnectedScreen `Connection Lost`**（558ms，KICK25）。 |
| **client-zh**（Forge157Zh2, 854×480, zh_cn, CHAT） | **12/12 PASS** | WINDOW 854×480 / logical 427×240；`unilogin:void` SPECTATOR nonAir0；title `[ 注册 ]` 彩色（4 个渐变色，较英文短标题少）、subtitle `/register <密码> <确认密码>`、actionbar `剩余时间：60 秒 · 剩余次数：3`；三件套 `font.width` 均 ≤427-8；约 3s 内 2+ 次逐秒递减；截图。 |
| **client-late**（Forge157Late2, en_us→迟到 zh_cn, CHAT） | ****8/8 PASS**** | 初始 en_us 三件套 → 游戏内发 `ServerboundClientInformationPacket(language=zh_cn)` → title/subtitle/actionbar 全部切 zh（three refreshed at **74ms**; titleMs=74, subMs=74, abMs=74），倒计时继续递减（未重置）、仍 void SPECTATOR；截图。 |
| **client-gui**（Forge157Gui2, CHAT→`/login gui`） | **4/4 PASS** | CHAT 模式下 register→logout 回 void 显示 Login；发送 `/login gui` → 打开 `UniLoginScreen`（真实 GUI 屏），`title/subtitle/actionbar` 文本为空、titleTime=0，仍 `unilogin:void` SPECTATOR；截图 `client-gui-01-login-gui-void-cleared.png`。 |
| **client-meta**（Forge157Meta2, 单客户端 A，CHAT） | ****15/15 PASS**** | RCON 建 `t157team`(A)+`t157obj`(sidebar, score A=7)+`t157bar`（viewers @a）：locked 时 sidebar=null/bossBars=0/team=null；`/register` 后 sidebar=t157obj / **bossBars=1** / team=t157team；`/logout` 后全清（null/0/null）；再次 `/login` 后全部恢复；截图 4 张。（本轮只 A 在线；B 未上线 → 单客户端 A 的 meta 状态化；服务端 A/B 双人 raw97 10/10 已另测。） |
| **client-lockdown**（Forge157Lock2, 显式 lockdown，CHAT） | ****10/10 PASS**** | 进服 `minecraft:overworld` SURVIVAL（非 void）、nonAir=324、title `[ Register ]` colors=10、subtitle `/register <password> <confirm>`、actionbar Attempts 3、nonAir17=2312；W 2s **maxDev=0.00**；`/register` 后 HUD 清空、1 条成功 chat、overworld 可动 **moved=6.216**；截图。 |

- 合计真实客户端检查 **93 项**（44+12+8+4+15+10）**全 PASS**（最终 har log 在 `docs/evidence/client/`；截图 `docs/evidence/client/screenshots/` 与 scratch `clientprobe\screenshots\preview14b-1.20.6-Forge-f25bdf4e`）。
- 截图说明：`*-01` 在标题刚到但客户端 terrain 仍在 loading 时捕获（`Loading terrain...` 画面；harness 条件在 title/actionbar 到达即满足）；`*-02` 起（以及各场景后续截图）是真实 void/overworld 渲染画面：`client-main-02-default-void-frozen-after-inputs.png` 清晰显示 void 背景 + 彩色 `[ Register ]` + 纯命令 subtitle + `Time left: 47s · Attempts left: 3`；`client-main-05-overworld-after-register.png`/`06` 为 overworld SURVIVAL 可动；`client-main-11-wrong3-disconnected-screen.png` 为 DisconnectedScreen。
- Chat 计数说明：respawn/维度切换后 `ChatComponent.allMessages` 会把进入时旧 guide 行重新纳入快照（如 `main_register_chat count=2` = 成功行 + 旧 `Not registered` guide；`main_logout_chat count=3` = `Logged out.` + 旧 success + 旧 guide）；**新增的成功行恰 1 条、`Logged out. [Window login]` 恰 1 条**（client-latest.log 中每条系统聊天只记录一次）；harness 以「包含成功/登出文本的行数 == 1」判定「1 行绿/单条 logout」，而不把历史重放当新消息。
- 时区/时间：所有 harness 日志为本地 09:xx。

### 9.5 修复后 raw 766 回归（新 jar `0de8d806…`，fresh world，`final3`）

- **最终修复 jar（0de8d806…）在 fresh world 上重跑 raw 766 全套 17 套件：229/229 PASS**（与 task-143 旧 jar 的 229/229 完全一致；`final3`）：
  raw69 28/28、raw69-zh 27/27、raw73 16/16、raw76 17/17、raw81 16/16、raw82 8/8、raw97 10/10、raw-anchor-void 5/5、raw38-chat 13/13、raw0 4/4、
  raw89-lockdown 9/9、raw-anchor-lockdown 4/4、monster 11/11、full 23/23、command main 26/26、fail3 8/8、timeout 4/4。
- 证据：`docs/evidence/*.json` 全部已替换为 final3 结果；`final-run.log`（final3 runner 输出）、`server-console-final.log`（新 jar 专服日志）、`build-task157-fix.log`（`gradlew build --no-daemon`，56s，52 tests）。scratch `impl-1206-forge\final3\` 为原始结果。
- 运行：final3 runner 按客户端验证端口 25864/25866 传参（raw 脚本本身与端口无关），fresh world（删除 world/config/unilogin/logs 后重启），最终配置恢复 `void/title/10/60/mob=true`。
- 未出现 CHECK_FAIL；raw97 在 fresh world（含 A/B 双人 meta）10/10，证明两处客户端修复不影响服务端协议/元数据路径（client/server channel 顺序与 Java parser 均只在真实 Forge 客户端路径生效）。

### 9.6 未验证项 / 限制（task-157 后）

1. **交互锁 mixin 的真实客户端逐键验证**：已实测 **移动冻结**（9 键 maxDev=0.00，真正通过 `MovementInputUpdateEvent` 路径）与 look/回锚；但 `MinecraftMixin`/`MultiPlayerGameModeMixin` 的**攻击/挖掘/放置/使用物品**本地锁没有在真实客户端逐项触发（仅启动时成功加载 & 之前 raw/单测）；`/login gui` 只验证打开屏+HUD 清空，未逐一点击 GUI 文本框/眼睛/按钮（Fabric 真客户端已另行验证 UI 结构，本分支 GUI 布局为同源移植但本轮未逐控件点）。
2. **双人真实客户端**：meta 场景只 A 在线（team/objective/bossbar 均为 A 自身）；B 在线的真客户端 Tab/他人玩家渲染未测（B 在线 meta 由 raw97 服务端 10/10 覆盖）。`/logout` 后 sidebar 空/bossBars=0/team null 已实测。
3. **真实键鼠**：harness 用 `KeyMapping.setDown` 与 `setYRot/setXRot` 注入，不是 OS 级键盘/鼠标事件；物理输入延迟/按键冲突/其他键位未测；`pauseOnLostFocus:false`。截图 01 为 loading 画面（见上）；未做逐像素视觉比对。
4. **其它 locale/分辨率**：只测 en_us 1280×720、zh_cn 854×480 与迟到 zh；其他 8 语种真实渲染/其他分辨率/小窗口缩放未测（i18n keys 单测 + raw 覆盖）。
5. 真实客户端仅 Forge **dev runClient**（源码 + 手工 dev manifest 补丁）；**生产 Universal Jar 在真实 Forge 客户端上的 GUI 加载**尚未单独用正式启动器验证（server 端同 jar 已跑；manifest MixinConfigs 已在 shadowJar 中）。`runClient` 为 scratch 环境，manifest/resourcesDir/commons-logging 排除等不进入产品。
6. 其它原有未验项（跨加载器、TrueUUID/online-mode/JDBC 多库/代理、真实高延迟/多玩家并发、非平坦世界 anchor、怪物类型）沿用 §6。

### 9.7 证据

- `docs/evidence/client/`：`client-main-harness.log`、`client-zh-harness.log`、`client-late-harness.log`、`client-gui-harness.log`、`client-meta-harness.log`、`client-lockdown-harness.log`、对应 `client-*-client-latest.log`（含 ChatComponent/连接日志）、`screenshots/client-*.png`。
- scratch：`impl-1206-forge\clientprobe\`（`worktree\` harness 源码与 run、`logs\`、`screenshots\preview14b-1.20.6-Forge-f25bdf4e\`、`run-forge-client.ps1`、`run-client-suite2.ps1`、`REPORT-1.20.6-Forge-client.md`）；`D:\Project\UniLogin-scratch\client-e2e\screenshots\preview14b-1.20.6-Forge-f25bdf4e\` 副本。
- 复现：`java`/gradle 见 §9.1；服务端 `impl-1206-forge\server`（端口 25864/RCON 25866，最终 jar 0de8d806）→ `powershell -File clientprobe\run-forge-client.ps1 -Scenario main -User Forge157N -W 1280 -H 720 -Tag client-main -Preferred CHAT`。

---

## 10. task-198：MoveGuard A 初次提交（2026-12-26；gate 误置 shouldDropOutbound，已由 task-203 更正）

- 依据：sec-auditor task-194 `REPORT-ADDENDUM14-forge-moveguard.md`（A 风险）：`ServerGamePacketListenerImplMixin` 的 `handleMovePlayer` `@Inject(HEAD)` 在 vanilla `PacketUtils.ensureRunningOnSameThread(...)` **之前**运行于 Netty 线程；旧 `ForgeIsolationGuard.handleLockedMove` 在该线程上直接 `setYRot/setXRot`（look-only）或 `snap()` → `connection.teleport(...)`+`setDeltaMovement/setOnGround`（moved），与 server 线程 relock teleport 并发对 `++awaitingTeleport` 的 lost update → 两个相同 position id → 真实客户端 `Invalid move player packet received` 被踢（与 Neo 1.20.6 task-167 / 1.21.1 task-178 / 20.1 task-182 同源）。
- 修复：
  - 新增 `io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy`：`decide(locked, onServerThread)` → `PASS`（unlocked）/ `DEFER_TO_SERVER_THREAD`（locked+非 server 线程）/ `HANDLE_NOW`（locked+server 线程）；`shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`。
  - `ForgeIsolationGuard.handleLockedMove()` 在读取 lock 后、任何 player state 变更前：`onServerThread = player.getServer()!=null && player.getServer().isSameThread(); if (MoveGuardPolicy.decide(rm.isLocked(id), onServerThread) != MoveGuardPolicy.Decision.HANDLE_NOW) return false;`。**Netty 线程只 return：不 cancel、不 teleport、不改 yaw/pitch/delta/onGround/anchor，连 look-only 的 setYRot/setXRot 也不在 Netty 做**；vanilla `ensureRunningOnSameThread` 把 `handleMovePlayer` 重派到 server 线程后 HEAD 再次进入，locked 才 cancel+snap，look-only 交 vanilla 应用 rotation。未改 movedBeyond 语义（B：仅 moved 才 snap；unchanged position 仍 cancel 但 rotation 保留）。
  - 审查其它 HEAD 注入：`shouldHandleMessage`→`onDeniedPacket`→`schedule`（`server.execute`）已 defer；`handleTeleportToEntityPacket`/`handleCustomCommandSuggestions` 仅 cancel、不 teleport/不改状态；`handleClientInformation` TAIL 在 server 线程（ensure 之后）；无其它 Netty teleport。
- 测试：新增 `MoveGuardPolicyTest` **3 tests**（线程矩阵：locked+netty→DEFER（不 cancel/snap）、locked+server→HANDLE_NOW、unlocked→PASS；`shouldCancelAndSnap` 仅 hasPosition+moved；`IsolationPolicy.movedBeyond` void eps 1e-4 / lockdown 0.001 三轴边界）。**55 tests（16 类）PASS**（52+3）。
- 构建/产物：`./gradlew clean build --no-daemon`（JDK21 / Gradle 8.12.1）→ `BUILD SUCCESSFUL in 1m41s`；jar **21,587,255 B**，SHA-256 **`2496ef7691f4165d2e7fbc5bcb98174c6fd509f208097893b8287b4f0bee737e`**（覆盖 0de8d806…（task-157））。
- raw 关键回归（新 jar、fresh world）：raw69 **28/28**、raw97 有状态 meta **10/10**、full **23/23** — 全部 PASS（结果/日志见 `docs/evidence/moveguard-task198/` 与 scratch）。
- 真实 Forge 客户端 moved+并发 relock 回归（新 jar；task-193 的 `clientprobe` harness 新增 `moveguard` 场景）：**12/12 PASS** —— 锁定 void 中强制发送 `ServerboundMovePlayerPacket.PosRot`×12（anchor+2.5,+1.5）→ 无断开、位置回锚 **dev=0.0000**、look **yaw=37.0/pitch=-15.0 保留**（look-only/PosRot 的 look 不重置）；register→overworld；**3 轮**「W 移动中（第 10 tick）发 `/logout`，随后 15 tick 连续强制 PosRot（overworld 坐标+0.25）」→ 每轮均 **无 DisconnectedScreen / 无 Invalid move / 无 duplicate position id**（screen=null；phase CHALLENGE_READY/CHAT_MODE→chat `/login` 成功）；最终 W 30 tick **moved=7.357**。client-latest 无 `Invalid move`；server log 仅有刻意伪造大坐标触发的 vanilla `moved too quickly!` WARN（非 disconnect，harness 强制包所致）。修复后另重跑 `main` 场景 **44/44 PASS**（post-fix）。
- 未验/限制沿用 §9.6 / §7.6：生产 SRG/正式启动器加载生产 jar（真客户端为 dev runClient）；交互锁 mixin 攻击/挖掘/放置/使用逐键；GUI 真实坐标点击；双人真客户端；其它 locale/分辨率；OS 物理键鼠。1.20.6/1.20.2 的 task-157/task-193 全量场景为修复前通过；修复后已重跑 main（44/44）+ 新增 moveguard（12/12）+ raw 关键回归。
- 证据：`docs/evidence/moveguard-task198/`（moveguard harness、post-fix main harness、client-latest、raw runner 日志、jar sha）；scratch `impl-1206-forge\clientprobe\logs\client-moveguard-harness.log`、`client-main198-harness.log`、`impl-1202-forge\clientprobe\logs\...`、`final198\`、`task198-raw-*-runner.log`、`impl-1206-forge\task198-build-1.20.6-Forge.log`。

### task-203 返工更正（2026-12-26；gate 修复，后由 task-216 加 meta pre-clear）

> **更正声明**：sec-auditor 10:40 复核发现 task-198 的 `onServerThread` / `MoveGuardPolicy.decide(...) != HANDLE_NOW` gate 被误放入 **`shouldDropOutbound`（出站过滤）** 而非 `handleLockedMove`：当时 `handleLockedMove` 仍直接 `rm.isLocked(id)`→读 yaw/pitch→`onLookPacket`/`setYRot`/`setXRot`→`movedBeyond`→`snap()→connection.teleport`，**A 仍 OPEN**；真客户端 `moveguard` 12/12 PASS 是 timing-dependent，不能清 A。**已返工，以下为当前最终状态；上文 task-198 的 gate 位置、旧 HEAD/jar/测试数作废（保留历史）。**

- **正确位置（gate 在 `handleLockedMove` 开头）**：`ForgeIsolationGuard.handleLockedMove()` 在 `rm`/null 检查后、`rm.isLocked(id)` 与任何 `setYRot/setXRot/onLookPacket/movedBeyond/snap/teleport` 之前：
  `UUID id = player.getUUID(); boolean onServerThread = player.getServer()!=null && player.getServer().isSameThread(); if (MoveGuardPolicy.decide(rm.isLocked(id), onServerThread) != MoveGuardPolicy.Decision.HANDLE_NOW) return false;`
  → **Netty 线程只 return false（不 cancel、不 teleport、不改 yaw/pitch/delta/onGround/anchor）**；vanilla `ensureRunningOnSameThread` 重派到 server 线程后 HEAD 再入 → locked 才 cancel+snap，look-only 交 vanilla；unlocked PASS。`shouldDropOutbound` 已还原原逻辑（不再含 `MoveGuardPolicy`/`onServerThread`）。
- **静态顺序测试**：`MoveGuardPolicyTest` 新增第 4 test `gateIsInHandleLockedMoveBeforeAnyStateChangeAndNotOnlyInOutboundFilter`（读 `ForgeIsolationGuard.java` 源码）：断言 `shouldDropOutbound` 无 gate；`handleLockedMove` 内 `isSameThread()`/`onServerThread` 与 `MoveGuardPolicy.decide(...)` 位于 `onLookPacket(`/`setYRot(`/`setXRot(`/`snap(`/`teleport(`/`movedBeyond(`/`hasPosition` 分支之前，且含 `HANDLE_NOW` + `return false`。**56 tests（16 类）PASS**（47+1 / 55+1）。
- **构建/产物**：`gradlew clean build --no-daemon` → `BUILD SUCCESSFUL in 48s`；jar **21,587,260 B**，SHA-256 **`b573e35e14c9efda01f537b24f31cf5e2240faec05d3209e8552957ce4dd0c52`**（新 HEAD 见文首/README；覆盖 task-198 旧 jar）。
- **raw 关键回归（新 jar，fresh world）**：raw69 **28/28**、raw97 **10/10**、full **23/23** — 全 PASS。
- **真客户端复测（新 jar；task-198 的 `moveguard` + `main` 重跑）**：**moveguard 12/12 PASS + main 44/44 PASS**。moveguard 关键：锁定强制 PosRot×12 → 回锚 **dev=0.0000**、look **yaw37/pitch-15 保留**；3 轮 W 移动中 `/logout`+连续 PosRot → 无 DisconnectedScreen、无 `Invalid move player packet received`/duplicate id、`/login` 成功；最终 W **moved=7.850**（>0.3）。client-latest 无 Invalid move/duplicate；server 日志 `moved too quickly!` **0 次**（1.20.6 gate 位置正确后为 0；1.20.2 仍 0 次，系 harness 刻意伪造大坐标造成 vanilla WARN，无 Invalid move/kick、无 DisconnectedScreen）。**1.20.6：此前 task-198 误置版同场景曾出现 5 次 `moved too quickly!` WARN，正是 Netty 线程先于 ensure 处理的特征；修正后 0 次。**
- **1.21.1-Forge 未改**（task-198 起 gate 即在 `handleLockedMove` 正确位置；保持 `4969409` / `16840fe5…` / 47 tests）。
- **证据**：`docs/evidence/moveguard-task203/`（moveguard+main harness、client-latest、build log、raw runner、jar sha、server warn 摘要）；scratch `clientprobe\logs\client-moveguard203-*`、`client-main203-*`、`task203-raw-*-runner.log`、`task203-build-*-Forge.log`、`clientprobe-server-203.log`。

### task-216：join-time 预置 meta pre-clear 兜底（2026-12-26，当前最终）

- 背景：本支无 `INFO_BUFFER`/metadata capture（1.20.2/1.20.6 均 `captureInfo` 0 处），认证后 `ForgeBridge.metadataRestore(UUID)` 只发一次 create/add；join 后 RCON 创建 meta 15/15 PASS。但 **join 前已存在 team/objective/sidebar/bossbar**（fresh 世界在客户端 join 前预置）真客户端未覆盖 → sec-auditor task-204 §6 风险：若客户端在该情形已持有对象/再次 ADD 会 already exists。task-205 在 1.21.1 用 pre-clear 修复后，本任务给 1.20.2/1.20.6 加同款兜底（P2/可能 P1）。
- 修复：`ForgeBridge.metadataRestore` 在其 `runOnMain` 的 try 开头调用新增私有 **`clearClientMetadata(ServerPlayer p)`**（同步、仅 metadata）：按 server scoreboard 对客户端已有 team → `createRemovePacket(team)`、objective → `ClientboundSetScorePacket(Method.REMOVE, owner, obj, 0)`（1.20.2）/ `ClientboundResetScorePacket`（1.20.6）+ `ClientboundSetObjectivePacket(METHOD_REMOVE)`、全部 `DisplaySlot` → `ClientboundSetDisplayObjectivePacket(slot, null)`；对本玩家 viewer 的 BossBar → `createRemovePacket(bar.getId())`。**随后**才发原 metadataRestore 内容（player list 初始化、permission、team `createAddOrModifyPacket(team,true)`、objective `getStartTrackingPackets`（ADD）、display 设置、bossbar `createAddPacket`、Tab header/footer）→ restore 幂等，覆盖 join 前预置/任何已持有对象。`clearClientMetadata` **不动** player list/Tab、不 beginMetadataSync、不改 server 状态；原 `metadataClear(UUID)`（/logout 清 player list+Tab+metadata）保持原样未改；locked 隐藏/auth 恢复/logout 清/login 复全保留。
- 测试：新增 `MetadataRestoreOrderTest` **2 tests**（读 `ForgeBridge.java` 源码 pin）：① `metadataRestore` 内 `clearClientMetadata(p)` 在 team create / objective start-tracking ADD / bossbar add 之前且各恰 1 处；player-list/permission/Tab 恢复仍在 clear 之后；helper 含 team remove、objective METHOD_REMOVE、score clear（1.20.2 SetScorePacket.REMOVE / 1.20.6 ResetScorePacket）、display null、bossbar remove。② helper metadata-only（无 PlayerInfoRemove/TabList/beginMetadataSync）；`metadataClear`（/logout）仍含 player-list remove/team remove/METHOD_REMOVE/bossbar remove/Tab 清空。**58 tests（17 类）PASS**（48+2 / 56+2）。
- 构建/产物：`gradlew clean build --no-daemon` → 1m16s；jar **21,587,787 B**，SHA-256 **`f3dcee4ccf704bb836b68a87f0fbb0d93851cfc4bbadfccee85bb663eca1c444`**（覆盖 b573e35e…（task-203）；新 HEAD 见 README/CONTRACT/提交）。
- raw 关键回归（新 jar，fresh world）：raw69 **28/28**、raw97 **10/10**、full **23/23** — 全 PASS。
- **真客户端**（新 jar；harness scratch `clientprobe`，新 `metapre` 场景 = join 前外部 RCON 预置 team t157team:red/objective t157obj/sidebar/bossbar t157bar + fresh 世界；日志在第 11:35–11:42 时段）：
  - **metapre**：**15/15 PASS** — 锁定隐藏 6/6（初始 sidebar=null/bossBars=0/team=null + 设置后仍 null/0/null）→ chat `/register` **不断线、无 already exists/Network Protocol Error** → sidebar=t157obj/bossBars=1/team=t157team → `/logout` 全清（null/0/null）→ `/login` 全恢复。
  - **meta**（join 后 RCON 创建，fresh 世界）：**15/15 PASS**（同前，不回归）。
  - **main**：**44/44 PASS**（默认 void/9 键 maxDev 0.00/look/RCON tp/register→AUTHENTICATED+moved 6.216/logout/错密→DisconnectedScreen，不回归）。
- 1.20.4-Forge：静态同结构（`metadataRestore` L444，无 `clearClientMetadata` pre-clear、无 INFO_BUFFER）→ 同样 join-time 预置 gap，已报 lead+impl-1204-forge（本任务未改）。
- 证据：`docs/evidence/meta-restore-task216/`（metapre/meta/main harness、raw runner、build log、jar sha）；scratch `impl-1202-forge\clientprobe`、`impl-1206-forge\clientprobe`（harness metapre + 修复源同步）。
