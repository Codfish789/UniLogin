# UniLogin 1.20.6-NeoForge — 验证记录（VERIFICATION）

> 分支：`1.20.6-NeoForge`（orphan）· MC 1.20.6（protocol 766）· NeoForge 20.6.144（FML 3.0.45）· Java 21（major 65）
> 最终状态：2026-12-26 07:5x CST。本文件只记录**本分支实际执行**的命令、结果与证据；不复制其他分支数字。
> 真实服务端实验均在 scratch `D:\Project\UniLogin-scratch\impl-1206-neoforge\`（不入库）执行；入库证据在 `docs/evidence/`。

> **2026-12-26 task-167 P0 热修后的最终状态（以 §13 为准）**：clean build **121 tests / 15 suites / 0 failures**；最终 jar **23,871,525 B**，SHA-256 `391cfa7b8b08221804d3b77c90e61a6d1c899ba3e0a3f34e3bff48a08164b874`；真实 1.20.6 NeoForge 客户端 `nv_void_main` **50/50 PASS**（client-e2e harness）。§1–§12 是 07:xx 初次交付（jar `5548817f…`、117 tests）的历史记录。

## 1. 结论摘要

- 构建：`gradlew.bat clean build` → **BUILD SUCCESSFUL in 12s**；**117 tests / 14 suites / 0 failures / 0 errors / 0 skipped**。
- 最终 Jar：`build/libs/UniLogin-1.0.0-1.20.6-NeoForge.jar`，**23,867,288 B**，
  SHA-256 `5548817f11271e96c0e68cc300eb5aa93474ad2dea0f383f1d17a4fefb6d64d5`（clean-build 产物；`docs/evidence/static-checks.txt`）。
  E2E 测试的 jar（同日 07:26 构建）为 23,867,288 B / `ae87ca21…`；与 clean-build jar 的 **4910 个 ZIP entry 的 CRC32 与压缩大小逐一相同**
  （仅 ZIP 时间戳不同）；clean-build jar 上 `raw73` 冒烟 16/16。
- 真实 **NeoForge 20.6.144 + Java 21** Dedicated Server（MC 1.20.6，flat 预设，port 25962 / RCON 25963）以最终 jar 启动成功：
  `payload unilogin:auth registered (optional, play, bidirectional, version 1, raw wire body)`、`commands registered`、
  `storage ready`、`server core started`、`Done`；无 Mixin 应用错误（`docs/evidence/server-startup.txt`）。
- **平台约束（关键，实测）**：NeoForge 20.6 的新 payload 系统**禁止向未完成 configuration 阶段协商的客户端发送任何 modded payload**——
  `PacketDistributor.sendToPlayer` 与直接 `ClientboundCustomPayloadPacket` 均抛
  `UnsupportedOperationException: Payload {} may not be sent to the client!`（诊断实测，见 §4）。因此 raw 766/vanilla/其他加载器
  客户端只能走**原版聊天命令 + title/actionbar + 保护/隔离**路径；`unilogin:auth` 的 Challenge→ClientHello→AuthSubmit→GUI
  协议路径只对完整 NeoForge 客户端可用（本轮 **UNVERIFIED**；与 `1.21.1-NeoForge` 分支的实测结论相同）。
- 真实 raw 766 E2E（minecraft-protocol 1.68.0，**无客户端/vanilla 路径**）：**16 套件 0 fail**（176 checks），
  + command main 25/26、fail3 7/8、timeout 2/4（4 个 fail 全部为预期平台约束项：无 Challenge / 无 KICK 帧）。
  合计 **214 checks，210 pass，4 expected platform-constraint fails，0 unexpected fail**。逐项见 §5。
- task-139/143：`safeAnchorY` 锚点落地（`anchor-void` 5/5、`anchor-lockdown` 4/4）、`mobTargetImmunity` 门控 + 每 8 tick 清扫 +
  NeutralMob/ANGRY_AT（`mob` 3/3，blocked setTarget 日志 18 次、locked health=20、认证后被僵尸伤害）、`ClientResetPolicy`
  （`ClientResetPolicyTest` 2 项；`AnchorLandingPolicyTest` 5 项）。
- 安全审计（2026-12-26）：1.20.6 `Protection` 的 18 个 `setCanceled` 代码点全部为 `ICancellableEvent`；`PlayerContainerEvent$Open`
  非可取消（用 `closeContainer`）；客户端 `.setCanceled(` 0 处；`onPickup`/`onSleep` 改用非取消 API。其余见 §7。

## 2. 工具链与最终构建

| 项 | 值 |
| --- | --- |
| JDK | `C:\Program Files\Java\jdk-21.0.12.1`（`JAVA_HOME`，Java 21） |
| Gradle | Wrapper 8.14.9 |
| 构建插件 | **ModDevGradle 2.0.151**（`id 'net.neoforged.moddev'`；NeoForge 20.6.144 提供 `moddev-config.json` spec 2） |
| 依赖 | `neoForge { version = project.neo_version }`（`neo_version=20.6.144`）；NeoForm `1.20.6-20240627.102356`；官方 Mojang 名 |
| 元数据 | `META-INF/neoforge.mods.toml`（NeoForge 20.5+ 改名）；`loaderVersion="[3,)"`；`versionRange="[20.6.0,20.7)"`；`type="required"`；2 个 `[[mixins]]`；`compatibilityLevel: JAVA_21`；`pack_format: 34` |
| 测试 | `build/test-results/test`：**117 tests / 14 suites / 0 failures / 0 errors / 0 skipped**（`test-results.txt`） |
| 清理构建 | `gradlew.bat clean build`：BUILD SUCCESSFUL in 12s（MDG NFRT 产物缓存命中；`build-clean.txt`） |

### 2.1 Jar / 静态检查（`docs/evidence/static-checks.txt`）

- entries=4910，classes=4489；`io/github/codfish789/unilogin/**` 项目类 **128 个，major min=65 max=65（Java 21）**；
  打包第三方类 major 49..65；**禁止的 MC/NeoForge/ASM/Netty 类 = 0**。
- `src/main/java` 无 `Thread.sleep`/`LockSupport.park`（0 命中）；`client/*.java` 无 `.setCanceled(`（0）。
- i18n：`assets/unilogin/i18n/` 10 语种，键并集 **167**，parity diffs **0**；`assets/unilogin/lang/` 10 语种 × **85** 键，
  与 en_us 键集差异 **0**。
- `unilogin.mixins.json` 3 个通用（ServerGame/ServerLogin/ServerCommon）+ `unilogin.client.mixins.json` 2 个仅客户端
  （Minecraft/MultiPlayerGameMode）；`neoforge.mods.toml`：`type=required` true、`versionRange [20.6.0,20.7)` true、
  `loaderVersion [3,)` true、`[[mixins]]` 2；两 mixins 配置 `compatibilityLevel=JAVA_21`。
- 文档 parity：`docs/UX_STANDARD.md`、`docs/RETROFIT_CHECKLIST.md`、`LICENSE`、`docs/acceptance/FIRST_BATCH.md` 与 main
  逐字节一致；`docs/contracts/*` 7 文件与 main diff=0。

## 3. 1.20.6 / NeoForge 20.6 适配要点（均经编译/运行确认）

1. **Java 21 / major 65**、**`META-INF/neoforge.mods.toml`**（NeoForge 20.5+ 改名）、FML **3.0.45**（`loaderVersion="[3,)"`）、
   `versionRange="[20.6.0,20.7)"`、`compatibilityLevel: JAVA_21`、`pack_format: 34`；`build.gradle` `JavaLanguageVersion.of(21)`、
   `options.release = 21`。
2. **事件 API 变化**：`TickEvent` 拆分为 `net.neoforged.neoforge.event.tick.ServerTickEvent.Post`（`getServer()`）与
   `PlayerTickEvent.Post`（`getEntity()`）；客户端 `net.neoforged.neoforge.client.event.ClientTickEvent.Post`。
   `EntityItemPickupEvent` → `ItemEntityPickupEvent.Pre`（`setCanPickup(TriState.FALSE)`）；`PlayerSleepInBedEvent` →
   `CanPlayerSleepEvent`（`setProblem(Player.BedSleepingProblem.OTHER_PROBLEM)`）。`LivingAttackEvent`/`LivingHurtEvent`/
   `LivingDamageEvent`/`LivingChangeTargetEvent`/`PlayerContainerEvent.Open` 等在 20.6 仍为同名事件（`ICancellableEvent`）。
3. **1.20.6 包变化**：`ServerboundEntityTagQuery` → `ServerboundEntityTagQueryPacket`；`ServerboundBlockEntityTagQuery` →
   `ServerboundBlockEntityTagQueryPacket`；`ServerboundPingRequestPacket` 移到 `net.minecraft.network.protocol.ping`；
   **新增** `ServerboundDebugSampleSubscriptionPacket` → `handleDebugSampleSubscription` 加入锁定 C2S deny
   （**42 项 deny + 8 项 allow**；`IsolationSecurityPolicy` / `ServerGamePacketListenerImplMixin` 同步；`IsolationSecurityPolicyTest` 更新）。
   `ClientboundResetScorePacket`（1.20.3+）用于 `/logout` 清除分数：`ClientboundResetScorePacket(owner, objectiveName)`。
4. **新 payload API**（替换 20.4 的 `RegisterPayloadHandlerEvent`/`IPayloadRegistrar`/`PlayPayloadContext`）：
   `RegisterPayloadHandlersEvent` → `event.registrar("1").optional()` → `registrar.playBidirectional(PAYLOAD_TYPE, STREAM_CODEC, NetworkHandler::handle)`；
   `CustomPacketPayload.Type<UniLoginPayload>`；`StreamCodec<RegistryFriendlyByteBuf, UniLoginPayload>` 直接 `writeBytes(wire)` +
   HARD_FRAME_LIMIT 有界读；`IPayloadContext.player()/flow()`；出站 `PacketDistributor.sendToPlayer/sendToServer`。
   `ResourceLocation` 仍用 `new ResourceLocation(ns, path)`（`fromNamespaceAndPath` 是 1.21+）。
5. **其余 1.20.4 能力原样保留**：默认 void + 硬冻结/look-only、actionbar + 命令副标题、10 语种、pre-void 出站闸门（含
   `ClientboundChunkBatchStart/Finished` 放行）、锁定态其他玩家信息过滤 + 认证 resync + `/logout` 主动清除
   Team/Score/Objective/display/BossBar/PlayerRemove、41→42 危险 C2S deny、真实 root 别名、locale 事件驱动刷新、`BlockResync`、
   客户端本地 ghost/移动冻结（`MovementInputUpdateEvent`）。

## 4. 平台约束：NeoForge 20.6 不向未协商客户端发送 modded payload（实测）

- 诊断（临时 INFO 日志，已移除）：对 raw 766 客户端，`sendToPlayer` 调
  `PacketDistributor.sendToPlayer(player, payload)` → 抛
  `java.lang.UnsupportedOperationException: Payload {} may not be sent to the client!`；
  随后尝试直接 `player.connection.send(new ClientboundCustomPayloadPacket(payload))` → **同样抛该异常**
  （NeoForge `NetworkRegistry.checkPacket` 拦截）。因此 raw/vanilla/其他加载器客户端收不到 `S2C_AUTH_CHALLENGE`，
  也不会出现 `ClientHello`（raw69-zh 首轮 c1–c4 4 项失败即此原因；scenario A/B 的迟到 ClientSettings 三件套 23 项全过）。
- 处理：`NetworkHandler.sendToPlayer` 捕获 `UnsupportedOperationException` → debug 记录 → 返回（等同 no-client 路径）；
  `flushPending`/`clearPending` 保留为 no-op（新 payload API 无 pending 队列）。聊天命令/title/actionbar 全部照常工作。
- 探针适配：`raw69-zh-1206` 在未收到 Challenge 时把 4 个 hello-only 断言替换为 1 个 `c_hello_zh_skipped_platform_no_negotiated_channel`
  note check（其余 23 项真实通过）→ 24/24。命令探针 main/fail3/timeout 的 Challenge/KICK 帧检查为预期平台 fail（见 §5）。
- 这与 `1.21.1-NeoForge` 分支记录的平台约束一致（其 raw command main 25/26，唯一 fail 即无 Challenge）。
- 另：20.6 的 configuration 阶段若手工再回一次 pong（库已自动回一次），会触发 `ServerConfigurationPacketListenerImpl.handlePong`
  第二次 `runConfiguration()` → `IllegalStateException: Task synchronize_registries has not finished yet`（诊断时实测）。
  1.20.6 全部探针已移除手工 config pong（只保留库自动回复）。

## 5. E2E 结果（最终 Jar：raw 766，NeoForge 20.6.144 服，Java 21；`docs/evidence/final-suite-summary.txt` + JSON）

环境：NeoForge 20.6.144 安装服（`server\`，port 25962 / RCON 25963 / `unilogin-1206-rcon`，online-mode=false、flat
（1.20.6 需显式 `generator-settings` layers：bedrock/dirt×2/grass，feet y=-60）、difficulty normal（mob 时 hard）、view/sim 4、
spawn-protection 0、allow-flight、enforce-secure-profile=false）；`-Dunilogin.debug.mobs=true`（仅 mob 探针的日志断言需要；
产品行为由 `unilogin.debug.mobs` 开关门控，默认静默）。套件经 `run-part1/2/3.ps1` 执行，每轮前 warm-up 连接。

| # | 套件 / 探针 | checks | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | raw73 默认 void/冻结/actionbar/回锚 | 16 | 16/16 | `raw73-default-void-16of16.json` |
| 2 | raw69 actionbar/title/attempts/多轮 | 28 | 28/28 | `raw69-actionbar-title-28of28.json` |
| 3 | raw69-zh 迟到 locale / nohello / 切语言 | 24 | 24/24（hello-only 4 项 → 1 个 platform skip note） | `raw69-zh-rerun-24of24.json`（首轮 23/27：`raw69-zh-firstrun-23of27-hello-platform.json`） |
| 4 | raw76 join/spectate 0 泄漏 + chunk batch | 17 | 17/17 | `raw76-join-leak-17of17.json` |
| 5 | raw81 防顶号 + 别名 | 16 | 16/16 | `raw81-dup-alias-16of16.json` |
| 6 | raw82 锁定态信息过滤 | 8 | 8/8 | `raw82-stateful-meta-8of8.json` |
| 7 | raw97 `/logout` Team/Score/Objective/BossBar 清除+再登录恢复 | 10 | 10/10 | `raw97-logout-metadata-10of10.json` |
| 8 | raw-anchor-void（空中 `/logout` → 地面锚；`/login` 落地面） | 5 | 5/5 | `anchor-void-5of5.json` |
| 9 | raw-anchor-lockdown | 4 | 4/4 | `anchor-lockdown-4of4.json` |
| 10 | raw38 chat display（临时 `display=chat`、peaceful） | 13 | 13/13 | `raw38-chat-display-13of13.json` |
| 11 | raw0 interval0 | 4 | 4/4 | `raw0-interval0-4of4.json` |
| 12 | lockdown-raw69（显式 lockdown） | 28 | 28/28 | `lockdown-raw69-28of28.json` |
| 13 | **mob target 审计**（lockdown、difficulty hard、damageImmunity=false） | 3 | 3/3 | `mob-target-audit-3of3.json` |
| 14 | command main | 26 | **25/26**（1 expected：无 Challenge） | `command-main-25of26-platform.json` |
| 15 | command fail3（3 次错密） | 8 | **7/8**（1 expected：无 KICK(25) 帧；disconnect+reason 观察到了） | `command-fail3-7of8-platform.json` |
| 16 | command timeout（authTimeout=10） | 4 | **2/4**（2 expected：无 KICK(26) 帧；disconnect 文本断言；实际断开文本为 `Login timed out (10s)...`） | `command-timeout-2of4-platform.json` |

合计执行 **214 checks：210 pass / 4 expected platform fail / 0 unexpected fail**；16 套件 0 fail。clean-build jar 上 `raw73` 冒烟 16/16。
**未运行（raw 无法）**：`unilogin-e2e-1206.js` full 协议/GUI 流程（Challenge→ClientHello→ModeState/OpenGui→AuthSubmit→AuthResult）、
`command-e2e-hello-1206.js` hello fail3/timeout、raw69-zh 的 hello 场景 c1–c4（见 §4/§10）。

### 5.1 已验证能力点

- 默认 void：SPECTATOR 进 `unilogin:void` 专属坐标（≥512 格）；hard freeze（位置包取消+立即回锚、look 保留）；`/logout` 重锁回
  void 同锚点；`/login` 回登出前位置；`raw73` 16/16；lockdown 下 `raw69` 28/28（title/actionbar/attempts 等一致）。
- 首次加入 0 泄漏（raw76 17/17：overworld chunk/spawn/position/实体/他人信息 0；chunk batch 流控放行）；锁定态其他玩家信息过滤
  （raw82）；防顶号/别名（raw81）；`/logout` 清除 1.20.3+ `reset_score` + Team/Objective/display/BossBar 并再次 `/login` 恢复（raw97）；
  迟到 locale 三件套刷新（raw69-zh 23 项）；chat display 13/13；interval0 4/4。
- 命令路径：注册/登录/改密/登出/错密计数/封禁/main 全流程 25/26（唯一 fail 为平台无 Challenge）；第三次错密 disconnect 生效；
  timeout（10s）断开生效。
- **task-139/143**：`anchor-void` 5/5（空中 y=-40 `/logout` 保存的返回锚点被 `safeAnchorY` 落到地面 -60；`/login` 落地面非空中）与
  `anchor-lockdown` 4/4；`mob` 3/3（见 §6）；`ClientResetPolicyTest` 2 项。
- 1.20.6 全量 E2E 期间服务端日志无 ERROR/Exception（`logs/final/server.out`；mob 的 diag INFO 行除外）。

## 6. task-139/143：锚点落地、目标清扫、重连 hello reset

### 6.1 `safeAnchorY` 锚点落地（`IsolationPolicy.safeAnchorY` + `Protection.groundedAnchorY`）

- 纯函数：从 `floor(currentY)` 向下最多 24 格找最高的“实心非液体 + 上方 2 格可通行”方块，返回 `y+1`；无安全列回退原 Y；
  NaN/Inf/null 原样返回。`AnchorLandingPolicyTest` 5 项：站立 `-60.0` 不变、空中 `-40 → -60.0`、`-57 → -60.0`、台地优先、
  无安全列回退、24 格限制、坏输入。
- 使用点：`Protection.snapshotAnchor`（join/relock/respawn 的 lockdown 锚点 → `a.y = groundedAnchorY(p)`）与
  `enterVoidIsolation` 的 void 返回锚（`s.isolationReturnY = groundedAnchorY(p)`）；void grid 固定点（y=100）不受影响。
  `raw-anchor-void` 5/5：认证后 RCON 把玩家移到 y=-40，`/logout` → 返回锚 Y 为 -60（非 -40）；`/login` 回主世界落地 y=-60。
  `raw-anchor-lockdown` 4/4：lockdown 下同一流程 `/logout` 后 tick 拉回地面锚、`/login` 不悬空。
- 既有 `raw73`/`raw69` 的普通地面流程不受影响（仍 16/16、28/28）。

### 6.2 怪物 targeting（`protection.mobTargetImmunity`、每 8 tick sweep、NeutralMob/ANGRY_AT）

- `onTarget`：`cfg.mobTargetImmunity` 门控；`BEHAVIOR_TARGET` → `setCanceled(true)`；`MOB_TARGET` → `setNewTarget(null)`
  （与 §7 审计一致）。`clearLockedTargets`：`onLockStarted`（join/`/logout`）调用 + `onPlayerTick` 每 8 tick
  （`(tickCount & 7)==0`）调用；范围 64 格；清 `Mob.getTarget`、`getLastHurtByMob`、`NeutralMob` persistent anger
  （`getPersistentAngerTarget/setPersistentAngerTarget(null)`、`getRemainingPersistentAngerTime/setRemainingPersistentAngerTime(0)`）、
  Brain `ATTACK_TARGET`、`ANGRY_AT`（UUID）。`mobTargetImmunity=false` 可关。
- E2E `raw-mob-1206.js`（lockdown、difficulty hard、`-Dunilogin.debug.mobs=true`）：**3/3**
  - 首跑（damageImmunity=true，即默认）：`locked_mob_target_selection_blocked` 因 blocked 日志=0 失败——原因：默认 `damageImmunity`
    让锁定玩家 `setInvulnerable(true)`，怪物 `canAttack` 不再尝试选目标（双层保护下第一层已足够），所以没有 `onTarget` 事件可记；
    健康=20、认证后僵尸可伤害（2/3 通过）。
  - 为真正测到 `onTarget` 阻断路径，本轮临时把 `protection.damageImmunity=false`（`mobTargetImmunity` 仍 true）重跑：
    **blocked setTarget 日志=18 次**（`blocked setTarget for locked TMob13953 (MOB_TARGET)`）、locked health=20（LivingAttack/Hurt/Damage
    仍取消）、认证后僵尸正常获取目标并造成伤害（healthAfterAuth=0）→ **3/3 PASS**。`protection.damageImmunity` 已在结束后恢复 true。
  - `clearLockedTargets` 的 target 清除亦由 1.20.2/1.20.4 分支的 `probe-target`（zombie/zoglin、`/logout` 停在原地不追、`/login` 再追）
    与本节 8-tick 清扫逻辑覆盖；本分支未单独复跑 zoglin/BEHAVIOR_TARGET 探针（见 §10）。

### 6.3 同 JVM 重连 hello reset（客户端状态机）

- 新增 `core/client/ClientResetPolicy`：`shouldResetOnJoin(authenticated, helloSent, hasChallenge)` 只在
  `!authenticated && !helloSent && !hasChallenge` 时 true；`decideChallenge(...)`：`ACCEPT` / `ACCEPT_REAUTH` / `IGNORE`。
- `ClientBootstrap.onLoggingIn` 改为仅当 `ClientResetPolicy.shouldResetOnJoin(authenticated, helloSent, challenge != null)` 才
  `resetState()`（修复 JOIN 回调无条件 reset 冲掉已接受 Challenge/已发 ClientHello 的时序缺陷）；
  `tickClient()` 在 `mc.player == null || mc.getConnection() == null` 时重置 stale 的 helloSent/challenge/authenticated/kickPending/
  pendingRequestId，使同 JVM 内 kick/断开后的下一次连接首个 Challenge 重新触发 ClientHello；`onLoggingOut` 保持 reset。
- `ClientResetPolicyTest`（2 tests）：join 条件表 6 组合；challenge 决策 4 组合。
- **未实机验证**：真实客户端 JOIN 顺序/重连行为（见 §10）。

## 7. 安全审计矩阵（2026-12-26；跨 1.20.1 / 1.20.2 / 1.20.4 / 1.20.6 NeoForge）

> 起因：lead 通知 1.8.9-Forge 真客户端 P0（对非 `@Cancelable` 的 `LivingSetAttackTargetEvent` 调 `setCanceled(true)` → 整服崩溃）与
> 1.16.5-Forge 客户端 empty-click 同类问题；要求审计全部 `setCanceled(true)`。

### 7.1 方法 / 结果（`docs/evidence/event-cancelability-audit.txt`，四分支 javap 审计全文）

- `audit-cancelable.js` 读各分支 `core/Protection.java` 全部 `.setCanceled(` 代码行（去注释）→ 映射事件类 → 对已发布
  NeoForge/Forge universal jar `javap -v`：NeoForge 20.2/20.4/20.6 = 实现 `ICancellableEvent`；Forge 1.20.1 = 类级 `@Cancelable`。
  另 pin 不可取消事件（`PlayerContainerEvent$Open`；1.20.1 另加 LeftClickEmpty/RightClickEmpty）与客户端包 `.setCanceled(` 计数。
- **1.20.6-NeoForge：18 个 `setCanceled` 代码点，全部 `ICancellableEvent`** ——
  `EntityTravelToDimensionEvent`、`ServerChatEvent`、`CommandEvent`、`PlayerInteractEvent$RightClickBlock/$RightClickItem/
  $LeftClickBlock/$EntityInteract/$EntityInteractSpecific`、`AttackEntityEvent`、`LivingAttackEvent`、`LivingHurtEvent`、
  `LivingDamageEvent`、`LivingChangeTargetEvent`（BEHAVIOR_TARGET 分支）、`EntityMountEvent`、`BlockEvent$BreakEvent`、
  `BlockEvent$EntityPlaceEvent`、`ItemTossEvent`、`PlayerSetSpawnEvent`。`PlayerContainerEvent$Open` 非可取消（`closeContainer()`）；
  客户端包 `.setCanceled(` **0**。`onPickup` 改 `ItemEntityPickupEvent.Pre#setCanPickup(TriState.FALSE)`、`onSleep` 改
  `CanPlayerSleepEvent#setProblem(...)`（非取消 API）→ 不再计入 setCanceled。
- 其它分支结果（本轮更早完成）：1.20.2 19 点（全 ICancellableEvent，加 `EventCancelabilityTest` 3 项）、1.20.4 19 点（同）、
  1.20.1 21 点（全 `@Cancelable`；发现并修 `PlayerContainerEvent$Open`、`LeftClickEmpty/RightClickEmpty` 不可取消 → hotfix
  `23593c3`）——详见对应分支 VERIFICATION §13/§15。1.20.4 hotfix `b7a2752`。
- **1.20.6 特有**：`PlayerContainerEvent.Open`、`CanPlayerSleepEvent`、`ItemEntityPickupEvent.Pre` 等不可取消/非取消 API 已改非 cancel 机制；
  `LivingChangeTargetEvent` 的 BEHAVIOR_TARGET null-NPE 风险（NeoForge 补丁 `StartAttacking` → `MemoryAccessor.set(Optional.of(...))`）
  按 §6.2 的 target-type 分支处理（BEHAVIOR_TARGET cancel，MOB_TARGET `setNewTarget(null)`）。

### 7.2 关键修复（本分支已包含）

1. `onTarget` 按 `LivingChangeTargetEvent.getTargetType()`：`BEHAVIOR_TARGET` → `setCanceled(true)`；`MOB_TARGET` → `setNewTarget(null)`；
   受 `protection.mobTargetImmunity`（默认 true）门控。
2. `clearLockedTargets`（join/relog + 每 8 tick，64 格）：Mob target / lastHurtByMob / NeutralMob persistent anger / Brain
   ATTACK_TARGET / ANGRY_AT；认证后自动恢复（守卫随 `auth.isLocked` 失效）。
3. 客户端无 setCanceled；`ClientResetPolicy` 修复 JOIN reset 时序缺陷（§6.3）。
4. `onPickup` / `onSleep` 使用 `setCanPickup(TriState.FALSE)` / `setProblem(OTHER_PROBLEM)`（不取消不可取消事件）。
5. 1.20.1/1.20.4 旧 jar 的同类缺陷与 hotfix 见各自 VERIFICATION；**未动态复现旧版崩溃**（静态证据 + 行为探针通过）。

## 8. 配置、数据库与日志（`docs/evidence/config-default.json` / `db-check.txt`）

- 默认配置（最终 jar 启动后生成，测试结束恢复）：`protocol.isolationMode="void"`、`chatReminderDisplay="title"`、
  `chatReminderIntervalSeconds=10`、`authTimeoutSeconds=60`、`noClientGraceTicks=40`、`language.defaultLocale="en_us"`、
  `language.useClientLocale=true`、`protection.damageImmunity=true`、`protection.mobTargetImmunity=true`、
  `auth.maxFailuresPerConnection=3`、`security.hash.algorithm="bcrypt-sha256"`、`bcryptCost=12`。
  首次启动日志：`UniLogin: created default config at config/unilogin/config.json`、`storage ready`、`server core started`。
- DB：`server/config/unilogin/unilogin.db`（SQLite WAL；主文件 4096 B + WAL）——`unilogin_accounts` **24 行，全部
  `$unilogin$bcrypt-sha256$…` 前缀**（非符合 0、plaintext/short 0）、`unilogin_ip_bans` 0、`unilogin_pending_restore` 0、
  `unilogin_meta` 3；原始 DB 字节不含任何测试明文密码。
- 日志：`logs/` 77 个 .log/.out/.err 中 2 个含测试密码（均为**客户端探针 stdout**：`logs/final/raw81-*.log` 与 `raw81.out` 回显
  `/register` 命令行；scratch 私有、未入库）；**服务端 `server.out`/`server.err` 0 命中**（`db-check.txt`）。
- 全量 E2E 期间服务端日志无 ERROR/Exception（诊断阶段一次性 `synchronize_registries` 异常为重复 pong 所致，已修探针；不算产品缺陷）。

## 9. 构建/调试过程的问题与修复（1.20.6 专属）

- **初版编译 33 errors**：`TickEvent` 拆分（→ `ServerTickEvent.Post`/`PlayerTickEvent.Post`/`ClientTickEvent.Post`）、
  pickup/sleep 事件改名（→ `ItemEntityPickupEvent.Pre` / `CanPlayerSleepEvent`）、tag-query 包改名、`ServerboundPingRequestPacket`
  包移 `protocol.ping`、新 `RegisterPayloadHandlersEvent`/`PayloadRegistrar`/`IPayloadContext`/`STREAM_CODEC` API → 换用
  1.21.1-NeoForge 同款新 payload 实现（wire 体不变）。
- **`--offline` 失败**：`createMinecraftArtifacts` 需在线校验元数据 → 用在线构建（MDG 缓存命中后 12s）。
- **flat 预设**：1.20.6 的 `level-type=minecraft\:flat` 需显式 `generator-settings`（layers）；缺省报
  `No key layers in MapLike[{}]` 且地形非预期 → 已配置 bedrock/dirt×2/grass（feet y=-60，RCON 验证）。
- **探针重复 config pong**：见 §4 末（`synchronize_registries`）。
- **mob 探测**：默认 damageImmunity=true 时怪物不尝试选目标 → 无 blocked 日志；临时 damageImmunity=false 才触发并验证 onTarget
  阻断（§6.2）。`unilogin.debug.mobs` 诊断日志仅在 JVM 属性开启时 INFO，默认静默。
- **测试更新**：`MixinWiringTest`（JAVA_21、`neoforge.mods.toml`）；`IsolationSecurityPolicyTest`（tag-query 包名、
  DebugSample deny）；新增 `AnchorLandingPolicyTest`(5)、`ClientResetPolicyTest`(2)。总 **117 tests / 14 suites**。

## 10. 未验证 / 限制（诚实清单）

1. **真实 Minecraft 1.20.6 NeoForge 客户端**：未启动 `runClient`。GUI 画布/眼睛图标/密码框、本地 `MovementInputUpdateEvent` 移动冻结、
   `MinecraftMixin`/`MultiPlayerGameModeMixin` 本地 ghost/交互封锁、客户端 `ClientResetPolicy` 的实际 JOIN/重连时序、title/actionbar
   的屏幕渲染：**仅编译 + 静态接线测试 + 服务端对称证据**；客户端行为未实机验证。
2. **`unilogin:auth` 协议路径（20.6）**：**raw 无法验证**——NeoForge 20.6 禁止向未协商客户端发 modded payload（§4）；
   Challenge→ClientHello→ModeState/OpenGui→AuthSubmit→AuthResult→GUI 与 hello 场景在 20.6 上**未实机验证**（需真实 NeoForge
   客户端或模拟 config-phase 协商的 raw 客户端；1.21.1-NeoForge 同样未做）。线缆/编解码/注册代码与 1.20.4 同源（编译级）。
   连带未跑：`unilogin-e2e-1206.js` full、`command-e2e-hello-1206.js` fail3/timeout、raw69-zh c1–c4。
3. **`ClientPacketListenerMixin`**（20.2 时代入站分发 client-only 遗留 mixin，仍在本分支 client mixins 配置中）在 20.6 的适用性
   未实机验证：20.6 的入站 payload 由 `NetworkHandler.handle` 处理，该 mixin 的 `@Inject` 目标在 20.6 是否仍匹配未运行观测；
   最坏情形仅影响其一条无害注入（需真实客户端才能确认）。
4. 跨加载器实机（1.20.6 Fabric/Forge 客户端连本服）、外部 MySQL/MariaDB/PostgreSQL、TrueUUID/正版、非回环 IP 功能、
   `pending_restore`/`safeSpawn`/`inventoryBackup` 实机、服务端强杀后的 stale-void 恢复：未在本轮独立验证。
5. `raw-mob` 的 BEHAVIOR_TARGET（zoglin）路径未单独复跑（1.20.2/1.20.4 的 `probe-target` 已覆盖；本分支以代码审计 +
   `EventCancelabilityTest` 等保证同类代码）。
6. 真实玩家 title/actionbar 渲染、音效/聊天 UI、局域网路径、`/login gui` 的真实客户端表现：未验证。
7. 1.20.6 的 `ClientboundResetScorePacket` 清除行为仅 raw97（10/10）验证；真实客户端 tab/侧栏显示未实机看。

## 11. 证据清单（`docs/evidence/`，24 文件）

- `final-suite-summary.txt`；16 个结果 JSON 见 §5 表（含 `raw69-zh-firstrun-23of27-hello-platform.json` 与 rerun）；
- `static-checks.txt`、`test-results.txt`、`build-clean.txt`、`server-startup.txt`、`config-default.json`、`db-check.txt`；
- `event-cancelability-audit.txt`（四分支 javap 审计：1.20.1/1.20.2/1.20.4/1.20.6，RESULT: ALL CANCELLED EVENTS CANCELABLE / PINS OK）；
- `mob-target-audit-3of3.json`（lockdown、hard、damageImmunity=false 的 onTarget 阻断证据）、`anchor-void-5of5.json`、`anchor-lockdown-4of4.json`。
- 原始逐帧日志/结果与 scratch 服务器日志在 `D:\Project\UniLogin-scratch\impl-1206-neoforge\logs\final\`（不入库）。

## 12. 复现命令（scratch）与提交状态

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'
cd D:\Project\UniLogin-worktrees\1.20.6-NeoForge
.\gradlew.bat clean build            # 117 tests; build/libs/UniLogin-1.0.0-1.20.6-NeoForge.jar
# 服：scratch\impl-1206-neoforge\server（NeoForge 20.6.144 安装服；port 25962 / RCON 25963 / unilogin-1206-rcon）
# suite: scratch\impl-1206-neoforge\run-part1.ps1, run-part2.ps1, run-part3.ps1（logs\part1..3.txt / logs\final\*.out）
# probes: scratch\impl-1206-neoforge\client\retro\*.js（raw73/69/69-zh/76/81/82/97/38/anchor/mob/command）
# audit:  node scratch\impl-1206-neoforge\audit-cancelable.js
```

- 分支：`1.20.6-NeoForge`（orphan，首个提交）；作者/提交者 Codfish789 <codfish@codfish.top>。
- 未决/限制：见 §4 平台约束与 §10 未验证项（`unilogin:auth` 协议/GUI 在 20.6 raw 上不可验证）。

---

## 13. 2026-12-26 task-167 P0 热修：真实 1.20.6 NeoForge 客户端 overworld `/logout` → `Invalid move player packet received`（当前最终状态）

> **最终状态（以本节为准）**：clean build **121 tests / 15 suites / 0 failures**；最终 jar **23,871,525 B**，
> SHA-256 `391cfa7b8b08221804d3b77c90e61a6d1c899ba3e0a3f34e3bff48a08164b874`；真实 1.20.6 NeoForge 客户端
> `nv_void_main` **50/50 PASS**（client-e2e harness）。§1–§12 为 07:xx 初次交付记录（jar `5548817f…`、117 tests），保留作历史。

### 13.1 现象（client-e2e task-162 真客户端实测，基线 `ee05a99`/`5548817f…`）

- 真实 NeoForge 1.20.6 客户端（`neoforge-preview14c-1206` harness）：协议协商/GUI/冻结/`/register` 均 PASS；
  **已认证 overworld（可动）后 `/logout` → 客户端 `Client disconnected with reason: Invalid move player packet received` 被踢（3/3）**。
- 服务端日志同秒：`void isolation: X -> unilogin:void at (anchor)` → `void isolation: X returned to minecraft:overworld at (return anchor)` → `X lost connection: Invalid move player packet received`。
- Fabric 1.20.6 真客户端与 raw 766 同功能正常 → NeoForge 20.6 特有。

### 13.2 根因（诊断构建 `-Dunilogin.debug.move=true`；证据 `docs/evidence/realclient-p17-diag-race-excerpt.txt`）

1. **P0：`guardMovePlayer` 的 `@Inject(HEAD)` 在 Netty 线程执行 → 与 relock 的服务器线程 teleport 竞态（`awaitingTeleport` 丢失更新）**。
   - Mixin `HEAD` 注入在 vanilla `PacketUtils.ensureRunningOnSameThread(...)` **之前**运行（即 Netty IO 线程）。
   - 真客户端 `/logout` 时仍有一个在途的旧位置 MOVE 包（诊断：`raw=(8.5,65.0,8.5)`，来自认证态移动/此前 RCON 传送后的旧客户端位置）。
     服务线程正在处理 `/logout`→`enterVoidIsolation`→`teleportTo`（`awaitingTeleport` 8→9，发出 position id=9）。
     同时 Netty 线程执行 `guardMovePlayer`→`onLockedMove`→`connection.teleport(anchor)` → 也 `++awaitingTeleport`：
     **两线程都从 8 读到 8 写回 9（lost update）→ 各发一个 `ClientboundPlayerPositionPacket`，id 都是 9**。
   - 客户端对每个 position 包都回 `accept_teleportation(id)`（vanilla `ClientPacketListener.handleMovePlayer` 还紧接着发一个 PosRot）。
     第一个 `ACCEPT id=9` 使 `awaitingPositionFromClient=null`；第二个 `ACCEPT id=9` 命中 vanilla `ServerGamePacketListenerImpl.handleAcceptTeleportPacket`：
     `id == awaitingTeleport(9) && awaitingPositionFromClient == null` → `disconnect(Component.translatable("multiplayer.disconnect.invalid_player_movement"))`
     = **"Invalid move player packet received"**。诊断日志确证：`ACCEPT id=9 awaitingTeleport=9 awaitingPos=(spot)` ×2（第二个 `awaitingPos=null`）→ `lost connection: Invalid move player packet received`。
   - 为何 raw/Fabric 未触发：raw 探针只回 `teleport_confirm`，不回 `PosRot`，且在 `/logout` 瞬间没有在途旧位置包；Fabric 分支没有 NeoForge 的 HEAD-inject 线程模型（其网络 handler 在服务线程）。
2. **`returned to overworld` 不是 relock 误 restore**：断开之后 `ServerGamePacketListenerImplMixin.onDisconnect` HEAD → `AuthManager.onPreDisconnectRestore`
   → `Protection.restoreFromVoid`（诊断栈：`restoreFromVoid:544 ← onPreDisconnectRestore:3086`），是与任何断开相同的预保存恢复，仅因日志顺序出现在 `lost connection` 之前。修复后正常 `/logout` 不再出现该行（除正常断开时）。
3. **次生缺陷（同一真客户端流程的第 2 个失败 `nv_login_gui_clears_hud`）**：`/logout`（CHAT 兼容客户端）→ `issueChallenge` 的
   `suppressNextGuide` 分支把 `s.graceDelivered = true`（本意是抑制 no-client 延迟 guide）；而
   `tickReminders` 的 `chatActive = s.graceDelivered || s.mode == MODE_CHAT` → `/login gui` 把 mode 切到 GUI 并 `clearTitle()`
   后，下一 tick `tickReminders` 因 `chatActive=true && !titleShown` 又调用 `sendPersistentTitleStart` 重发整组
   title/subtitle/actionbar → AuthScreen 打开时 HUD 仍在（`nv_login_gui_clears_hud` 失败，title `[ Login ]` + actionbar 仍显示）。

### 13.3 修复

- **`core/isolation/MoveGuardPolicy`（新纯策略）+ `MoveGuardPolicyTest`（4 tests）**：
  `decide(locked, onServerThread)` → `PASS`（未锁定）/ `DEFER_TO_SERVER_THREAD`（锁定但非服务线程）/ `HANDLE_NOW`（锁定+服务线程）。
  `ServerGamePacketListenerImplMixin.unilogin$guardMovePlayer` 按策略执行：**在 Netty 线程只 return（不 cancel、不调用 onLockedMove）**，
  vanilla `ensureRunningOnSameThread` 会把 `handleMovePlayer` 重新调度到服务线程，守卫再次执行（`HANDLE_NOW`）才 cancel + 立即回锚。
  这样 `connection.teleport`/`awaitingTeleport`/`absMoveTo` 全部只在服务线程发生，不再有丢失更新 / 重复 id。
  `unilogin.debug.move` 诊断日志（`@Shadow awaitingTeleport/awaitingPositionFromClient`、accept/teleport/move 打印）默认关闭。
- **`AuthManager.issueChallenge` 的 `suppressNextGuide` 分支**：仅当 `!s.clientCompatible`（no-hello/vanilla）时 `graceDelivered=true`；
  兼容客户端保持 `graceDelivered=false`（`graceStartTick=-1` 已足以不触发延迟 guide），`chatActive` 由 `mode==CHAT` 决定 →
  `/login gui` 切 GUI 后 clearTitle 不再被 tickReminders 重发。`unilogin.debug.title` 调试日志默认关闭。
- 未改 wire/协议/Schema；未改其它分支。
- **同源提示（给 lead）**：1.20.2/1.20.4/1.20.1 NeoForge（*及 1.21.1-NeoForge*）的 `ServerGamePacketListenerImplMixin` 也是 HEAD 注入直接
  `onLockedMove`→`connection.teleport`（同一线程模型，未经真客户端 `/logout` 验证）；1.21.1-NeoForge 的 `onLockedMovePacket` 同样如此。
  **它们可能同 P0（已按 lead 提示另行通知），本任务只改 1.20.6-NeoForge。**

### 13.4 真客户端复测（client-e2e harness `neoforge-preview14c-1206`，场景 `nv_void_main`，NeoForge 20.6.144 + Java 21 服 25964/25966）

| 运行 | 构建 | 结果 | 说明 |
| --- | --- | --- | --- |
| 基线（task-162） | `ee05a99` / `5548817f…` | **29 pass / 1 fail** | 在 `/logout` 后 Invalid move 被踢；后续 Login HUD/错密/GUI/回 overworld/kick 等未达 |
| 诊断（修复前+move/title 日志） | 诊断构建（见 §13.2 证据） | 复现 | 捕获 duplicate `ACCEPT id=9`、`returned` 栈；`nv_login_gui_clears_hud` 另因 graceDelivered |
| 修复 1：仅 same-thread guard | fix1 构建 | **49 pass / 1 fail** | `/logout`→void+Login HUD、错密、GUI 登录/移动、GUI logout、kick 全部 PASS；仅剩 `nv_login_gui_clears_hud` |
| 修复 2（+graceDelivered） | `FFC27A78…`（= 最终源码，仅 ZIP 时间戳与 clean jar 不同） | **50 pass / 0 fail** | 见证据 `realclient-p17-fix4-harness.txt` / `-result.txt` / `-client-console.log` / `-server-stdout.log` |

`nv_void_main`（50 项）修复后 PASS 覆盖：`/logout`→`unilogin:void` SPECTATOR + `[ Login ]` title/纯命令 subtitle/`Time left: 60s · Attempts left: 3`
单行 `Logged out. [Window login]`；错密 1→attempts 2、错密 2→attempts 1（≤2s 刷新、title/sub 保持）；`/login gui` → `AuthScreen` in void
且 **title/subtitle/actionbar 全清**；GUI 登录→overworld（清 HUD、`moved=4.92` 可动）；GUI 模式 `/logout`→void 重开 AuthScreen（HUD 无残留）；
第 3 次错密→`DisconnectedScreen`（`nv_kick_wrong3_kicked` / `nv_kick_wrong3_disconnected_screen` PASS）。
另：先前真客户端已验证的协议协商（Challenge→ClientHello→AuthScreen/ModeState/OpenGui）、默认 void、9 项冻结（maxDev=0.00）、
`/register`→overworld 可动（moved=6.00）、zh 854×480 等未回退（同 harness 同一流程内再次全过）。
**待 client-e2e task-162 复测**：`nv_zh`、`nv_lock`（显式 lockdown）、双人 meta、blocks 等本轮未跑场景（见 §13.7）。

### 13.5 raw 766 关键回归（新 clean-build jar `391CFA7B…`，scratch `impl-1206-neoforge\server` 25962/25963；日志 `logs\p0-regression.txt`）

- raw73 **16/16**、raw69 **28/28**、raw97 **10/10**、anchor-void **5/5**、anchor-lockdown **4/4**、mob **3/3**
  （lockdown、difficulty hard、`protection.damageImmunity=false`、`-Dunilogin.debug.mobs=true`：blocked logs >0、locked health=20、认证后受伤）。
- command main **25/26**（预期 fail=无 Challenge）、fail3 **7/8**（预期 fail=无 KICK25 帧）、timeout **2/4**（预期 fail=无 KICK26 帧 + 文本断言）
  — 与 §5 的 NeoForge 20.6 非协商 raw 平台约束一致，无回归。
- 无新增服务端 ERROR/Exception；诊断日志默认关闭（仅测试 JVM 参数开启）。

### 13.6 构建/测试/静态检查

- `gradlew.bat clean build` → BUILD SUCCESSFUL；**121 tests / 15 suites / 0 failures**（+`MoveGuardPolicyTest` 4 tests；`test-results.txt`）。
- jar 23,871,525 B；SHA-256 `391cfa7b8b08221804d3b77c90e61a6d1c899ba3e0a3f34e3bff48a08164b874`；entries 4912、classes 4491、
  project classes 130（major 65）、无 MC/NeoForge/ASM/Netty 类；i18n 10×167 并集 0 差异、lang 10×85 0 差异；`static-checks.txt` 已重生成。
- 真客户端实测 jar `FFC27A78…` 与 clean-build jar 的 **4912 个 ZIP entry CRC32/压缩大小逐一相同**（仅 ZIP 时间戳不同）。

### 13.7 未验证 / 限制（本轮新增）

- client-e2e task-162 的其余场景（`nv_zh`、`nv_lock` 显式 lockdown、双人 meta、blocks）未在本热修后由我方复跑 → 交 client-e2e 复测。
- 真实客户端下的 `/logout`→`/login` 多轮（≥2）已在 `nv_void_main` 内的 GUI 模式 logout/login 与 CHAT→GUI 流程覆盖；纯 CHAT `/login` 多轮在 raw 766 覆盖；未另跑独立脚本。
- 真实 20.6 NeoForge 客户端下的 `ModdedNetworkQuery/Config` 协商细节、其他语种视觉等仍按 §10。
- `unilogin.debug.move`/`unilogin.debug.title` 为默认关闭的诊断日志（本次排障用；`@Shadow` 字段仅在开启时读取）。

---

## 14. 2026-12-26 task-232：join-time pre-existing metadata pre-clear（sec-auditor task-222 RISK-B；当前最终状态）

> **当前最终状态（以 §14 为准）**：clean build **123 tests / 16 suites / 0 failures**；最终 jar **23,872,003 B**，SHA-256 `7d338858c46a8669edfe75d99847b877604cfff29f3d134492409034f183ba4f`；HEAD `TBD1206`。产品代码仅 `AuthManager`（pre-clear helper + auth resync 入口调用）+ 新测试 `MetadataRestoreOrderTest`。

### 14.1 背景
sec-auditor task-222 静态 RISK-B：`AuthManager.resyncScoreboardAndBossBarsAfterAuth` 的 auth 恢复**只发一次 create**（team `createAddOrModifyPacket`、objective `getStartTrackingPackets`（含 ADD）、bossbar `createAddPacket`/`bbm.onPlayerConnect`），无 pre-clear：join-time 预置/残留的同名 team/objective 会使客户端（vanilla）在重复 create 时抛 `Requested creation of existing team` / `objective already exists` → Network Protocol Error。参照 1.20.2/1.20.4/1.20.6-Forge task-216/219/205 的 `clearClientMetadata` 模板。

### 14.2 修复
- 新增 `AuthManager.clearClientMetadataBeforeRestore(ServerPlayer)`：**metadata-only 同步 pre-clear**（逐对象 best-effort）——当前 server 每个 team → `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；每个 objective 已有 score → `ClientboundResetScorePacket(entry.owner(), objective.getName())`（`sb.listPlayerScores(objective)`），再 `ClientboundSetObjectivePacket(objective, 1)`（remove）；所有 display slot → `ClientboundSetDisplayObjectivePacket(slot, null)`（`DisplaySlot.values()`）；viewer 的 bossbar → `ClientboundBossEventPacket.createRemovePacket(bar.getId())`。**不动 player list / Tab header-footer / 服务端状态（不调 `onPlayerConnect`）/ 不调 `beginMetadataSync`**。
- 两处 auth resync 入口（`try { resyncPlayerListAfterAuth(p); resyncScoreboardAndBossBarsAfterAuth(p); }`）在 try 首行加 `clearClientMetadataBeforeRestore(p);` → **clear → player-list restore → metadata restore**；原 restore 逻辑未改（幂等）；`/logout` 的 `clearScoreboardTeamBossBarForLocked` 未改。
- 新增 `MetadataRestoreOrderTest`（2 tests，源码序 pin）：两处入口 clear 在 player-list/scoreboard 恢复前；clear 调用在 team/objective/bossbar create 前且三路 create 仍各 1 处；helper metadata-only（无 PlayerInfoUpdate/Remove、TabList、beginMetadataSync、onPlayerConnect、create…）；logout clear 行为不变。
- 未改 wire/协议/Schema/配置。

### 10.4 join-time 预置 meta 锁定可见性核查（静态审计）
- NeoForge 该 4 支在 `ServerGamePacketListenerImpl` 构造器 RETURN 处注入 `auth.onConnectionCreated(player)` → `preVoidGates.add(id)`（**早于** vanilla `placeNewPlayer` 的任何 join 包）；出站过滤器 `ServerCommonPacketListenerImplMixin` 对 `preVoid || shouldFilterLockedInfo` 取消 `LockedPacketFilter.LOCKED_INFO_DROP`（BossEvent、SetDisplayObjective、SetObjective、SetScore、SetPlayerTeam、TabList 等）；`shouldFilterPreVoidOutbound` 在 session 尚未创建时显式 `return true`（"Connection created but the join event has not created the session yet: still filter"），进 void 后由 `shouldFilterLockedInfo`（UNAUTHENTICATED/AUTHENTICATING）继续过滤。
- 结论：**未发现 join-time 预置 meta 在锁定态可见（无 leak）**，无需额外隐藏修复（与 26.4.1-Forge 实证 leak 不同）。**真客户端 task-243 实测确认无 leak（§14.4）**。

### 14.3 验证

> 注：raw 回归在紧邻的上一构建（与最终源码仅差 helper javadoc 顺序 + 1 处缩进，无逻辑差异）上执行；整理格式后重建最终 jar（上列 SHA），**tests 在最终构建上全部通过**（125/123/120/123）。
- `gradlew.bat build` → BUILD SUCCESSFUL；**123 tests / 16 suites / 0 fail**（原 121 + MetadataRestoreOrderTest 2 → 实际 +2 见上）。
- raw 回归（新 jar；1.20.4 用 task-226 的 t226 干净 kit；1.20.6 用 impl-1206 服；1.20.2 用 impl-1202 服；1.20.1 用 hardening-e2e runner）：raw73 **16/16**、raw69 **28/28**、raw97 **10/10** PASS（impl-1206 服 25962/25963；新 jar）。
- **真客户端 metapre/meta（task-243，client-e2e）**：1.20.6-NeoForge 真客户端 **90/90 PASS**（`metapre` 20/20 + `meta` 20/20 + main 50/50）—— 见 §14.4。1.20.1/1.20.2/1.20.4 无 harness → 仍 UNVERIFIED。静态 + 单测 + raw 已验。

### 14.4 task-243 真客户端复测（client-e2e；HEAD `1303a58` / jar `7d338858…`）：**90/90 PASS, 0 FAIL**

> 由 client-e2e task-243 在 1.20.6 NeoForge 真客户端 harness 上执行（fresh 世界）；报告 `scratch\client-e2e\REPORT-1.20.6-NeoForge-client.md`（task-243 追加）与 `REPORT.md §0.14`。

- **metapre 20/20**：启动客户端前 RCON 预置 `t157team`（red）/ `t157obj`+sidebar / `t157bar` → join locked 全隐藏（`sidebar=-`、`bossBars=0`、`team=null`、`userTeam=-`；初始 3/3 + RCON `team join`+score 7+`bossbar players @a` 后 4/4）；chat `/register` **不断线**、`clientLogErrors=false`（client latest.log + server `already exists` / `Requested creation` / `Network Protocol` / `Invalid move` 全 0）→ overworld 恢复 `sidebar=t157obj bossBars=1 team=present userTeam=t157team` → `/logout` 全清 → chat `/login` 全恢复。**无 join-time leak**（验证 §14.2 静态结论）。
- **meta 20/20**：fresh 世界、join 后 RCON 建 team/objective/sidebar/bossbar → 同循环（锁定隐藏 → register 不断线 → 恢复 → logout 清 → login 复）全 PASS。
- **main 回归 50/50**：`nv_void_main` 全 PASS（默认 void、9 项冻结 maxDev=0.00、look、RCON tp、`/register`→overworld W moved=6.00、`/logout`→void Login HUD、错密、`/login gui` 打开+HUD 清+submit→overworld、GUI logout→AuthScreen、chat login、第 3 次错密 DisconnectedScreen）。
- 日志：`already exists` / `Requested creation` / `Network Protocol` / `Invalid move` / `duplicate` / `Exception` / `void isolation unavailable` 全 0；`lost connection` 1（main 第 3 次错密预期 kick）。
- 证据：`docs/evidence/task243-1206-{metapre,meta,main}-result.txt`、`task243-1206-*-harness.txt`、`task243-1206-summary.txt`（原目录 `scratch\client-e2e\logs\p24-evidence-7d338858` 20 文件；截图 `preview14e-1.20.6-NeoForge-1303a58` 23 张）。
- 未复跑：zh/lockdown（旧 jar 已 PASS）、双人 meta、blocks、逐像素/CUA → 仍按前述未验证项。
