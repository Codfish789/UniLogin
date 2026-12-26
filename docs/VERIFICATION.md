# UniLogin 1.20.2-NeoForge — 验证记录（VERIFICATION）

> 分支：`1.20.2-NeoForge`（orphan）· MC 1.20.2 · NeoForge 20.2.93（FML 1.0.16）· Java 17
> 最终状态：2026-12-26 05:0x CST。本文件只记录**本分支实际执行**的命令、结果与证据；不复制其他分支数字。
> 所有真实服务端实验均在 scratch `D:\Project\UniLogin-scratch\impl-1202-neoforge\`（不入库）执行；
> 入库证据在 `docs/evidence/`。

## 1. 结论摘要

- 构建：`gradlew.bat --offline clean build` → **BUILD SUCCESSFUL in 6m 41s**；**113 tests / 13 suites / 0 failures / 0 errors / 0 skipped**。
- 最终 Jar：`build/libs/UniLogin-1.0.0-1.20.2-NeoForge.jar`，**23,866,339 B**，
  SHA-256 `8cffaa27e04a8c669d742cb18da923e2f3610d64d2daebb4eca630af183e49e4`（`docs/evidence/static-checks.txt`）。
- 真实 NeoForge 20.2.93 Dedicated Server（MC 1.20.2，JDK 17，offline-mode，flat，port 25942 / RCON 25943）以最终 Jar
  启动成功：`UniLogin 1.0.0 constructed`、`commands registered`、`storage ready`、`server core started`、`Done (5.686s)`；
  通用 3 个 + 客户端 3 个 Mixin 配置加载/应用零错误（`docs/evidence/server-startup.txt`）。
- 真实 raw 客户端 E2E（minecraft-protocol 1.68.0，协议 764）最终 Jar：**16 个套件首轮全过，245/245 checks 全过**
  （其中 `raw69-zh` 首轮因一个已知**时序竞态** 24/27，随后单跑复测 27/27；见 §6）。合计 245 checks / 17 套件，
  含 2026-12-26 新增 `target` 怪物 targeting 审计 9 项。
- 安全审计（2026-12-26，跨 1.20.1/1.20.2/1.20.4）：本分支 `setCanceled` 事件全部为 `ICancellableEvent`；
  修正 `LivingChangeTargetEvent` 的 `BEHAVIOR_TARGET` null-NPE 隐患；锁定时清除已获得目标；客户端无 `setCanceled`。
  1.20.1/1.20.4 的同类 hotfix 见 §7（已各自提交并推送）。

## 2. 工具链与最终构建

| 项 | 值 |
| --- | --- |
| JDK | `C:\Program Files\Java\jdk-17.0.20.1`（`JAVA_HOME`） |
| Gradle | Wrapper 8.14.9 |
| 构建插件 | **NeoGradle userdev 7.0.116**（`id 'net.neoforged.gradle.userdev' version '7.0.116'`，官方 1.20.2 MDK 组合） |
| 依赖 | `implementation "net.neoforged:neoforge:20.2.93"` |
| NeoForm | `neoFormJoined1.20.2-20231019.002635`（反编译/重编译 MC 1.20.2，官方 Mojang 名） |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.2-NeoForge.jar` 23,866,339 B，SHA-256 `8cffaa27…` |
| 测试 | `build/test-results/test`：113 tests / 13 suites / 0 failures / 0 errors / 0 skipped（`test-results.txt`） |

**为什么不是 ModDevGradle**：NeoForge 20.2.93 只发布 `universal / userdev / sources`，无 20.4+ 的
`moddev-config.json` / `neoforge-moddev-bundle`；ModDevGradle 2.x（本仓库 1.20.4 分支）无法解析。试过的 MDG
0.1.131/2.0.151 均失败；改用官方 1.20.2 MDK 的 NeoGradle userdev 7.0.116（NeoForm 注入、runs 为
`runs { configureEach { … } client{} server{ programArgument '--nogui' } }`）。`build.gradle`/`gradle.properties`/
`settings.gradle`/`pack.mcmeta`（pack_format 18）/`META-INF/mods.toml` 已随分支入库。
`--offline clean build` 在 Gradle 构建缓存/依赖缓存就绪后 6m41s 通过（首次在线运行会下载并重编译，约 6-7 分钟）。

### 2.1 Jar / 静态检查（`docs/evidence/static-checks.txt`）

- entries=4911，classes=4490；`io/github/codfish789/unilogin/**` 项目类 129 个，major **min=61 max=61**；
  打包第三方类 major 49..61；**禁止的 MC/NeoForge/ASM/Netty 类 = 0**（`net/minecraft`、`net/neoforged`、
  `com/mojang`、`net/minecraftforge`、`org/spongepowered`、`org/objectweb/asm`、`io/netty` 前缀均无）。
- `src/main/java` 无 `Thread.sleep`/`LockSupport.park`（0 命中）；`client/*.java` 无 `.setCanceled(`（0）。
- i18n：`assets/unilogin/i18n/` 10 语种，键并集 **167**，parity diffs **0**；`assets/unilogin/lang/` 10 语种 ×
  **85** 键，与 en_us 键集差异 **0**。
- `unilogin.mixins.json` 3 个通用（ServerGame/ServerLogin/ServerCommon）+ `unilogin.client.mixins.json` 3 个仅客户端
  （ClientPacketListener/Minecraft/MultiPlayerGameMode）；`mods.toml` 含 `mandatory=true`、`loaderVersion="[1,)"`
  与 2 个 `[[mixins]]` 条目。
- 文档/契约 parity：`docs/UX_STANDARD.md`、`docs/RETROFIT_CHECKLIST.md`、`LICENSE`、`docs/acceptance/FIRST_BATCH.md`
  与 main 逐字节一致；`docs/contracts/*` 7 文件与 main diff=0。

## 3. 1.20.2 / NeoForge 20.2 适配（与 1.20.4 的差异，均经编译/运行确认）

1. **网络**：NeoForge 20.2 无 20.4 的 payload 注册 API（`RegisterPayloadHandlerEvent`/`IPayloadRegistrar`/
   `PlayPayloadContext`/`NetworkRegistry.isConnected` 不存在）；只有旧式 `SimpleChannel`（会加 varint index 前缀，
   破坏线缆一致性）。本分支**不注册 NeoForge 通道**，改发原版 `ClientboundCustomPayloadPacket`/
   `ServerboundCustomPayloadPacket`（`UniLoginPayload implements CustomPacketPayload`，`write` 只写 wire 字节），
   入站由 `ServerCommonPacketListenerImplMixin.handleCustomPayload` 与仅客户端的
   `ClientPacketListenerMixin.handleCustomPayload` HEAD 拦截并从 NeoForge 的 `SimplePayload` 还原
   （`packetIndex()` = wire 首字节 messageType 1..7；`buffer()` = appFrame）。详见 §4。
2. **记分板**：1.20.2 无 `ClientboundResetScorePacket`；`AuthManager` 用
   `ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE, objectiveName, owner, 0)`（1.20.2 构造器参数序为
   `(method, objectiveName, owner, score)`，与本分支最初误用的 `(method, owner, objectiveName, 0)` 不同——已由
   raw97 发现并修正，10/10 通过）；读分数用 `Scoreboard.getPlayerScores(objective)`（返回 `Collection<Score>`）。
3. **C2S 危险 handler**：1.20.2 无 `ServerboundContainerSlotStateChangedPacket`（1.20.3+）→ DENY 集 **41** 项
   （`IsolationSecurityPolicy.DENY`）、ALLOW 8 项；`ServerGamePacketListenerImplMixin` 46 处注入。
4. **NBT**：`NbtIo.readCompressed(InputStream)`（1.20.2 无 `NbtAccounter` 重载）。
5. **mods.toml**：FML 1.0.16 依赖项需 `mandatory=true`（非 20.4 `type="required"`）；`loaderVersion="[1,)"`（javafml 1.x）；
   `[[mixins]]` 在 FML 1.0.16 已支持（`ModFileParser.getMixinConfigs`）。
6. **事件**：NeoForge 20.2/20.4 同为 `ICancellableEvent` 标记接口；`MovementInputUpdateEvent` 位于
   `net.neoforged.neoforge.client.event`。
7. **chunk batch**：1.20.2 引入 `ClientboundChunkBatchStart/Finished`（`ClientboundChunkBatchFinishedPacket`）；
   pre-void S2C 闸门放行流控帧，避免 `PlayerChunkSender` 批次 ack 死锁（`raw76` 17/17 通过）。

## 4. 线缆与传输（1.20.2 特有，需重点回归）

- 应用层 wire 与 1.20.2-Fabric/Forge 同字节：`unilogin:auth` 通道 id 后直接是
  `[messageType u8] || "ULGN" | u16be version | u16be type | fields`，无长度前缀/varint 序号。
- 入站：raw 客户端先发 `minecraft:register`（channel `unilogin:auth`）宣告通道；服务端 `NetworkHandler.sendToPlayer`
  直接 `player.connection.send(new ClientboundCustomPayloadPacket(payload))`，若在玩家尚未进入 PLAY（状态切换瞬间）
  抛出则把 S2C_AUTH_CHALLENGE 暂存 `PENDING_CHALLENGES`（TTL 5s），`flushPending(server)` 每秒重试，`clearPending(uuid)`
  清理。**没有** `NetworkRegistry.isConnected` 协商门控（20.2 不存在）——纯原版/未装本 Mod 的 NeoForge 客户端会忽略
  未知 custom payload 并走聊天命令路径。
- 出站（客户端 GUI 信封/hello）经 `UniLoginPayload` + `ServerboundCustomPayloadPacket`；`NetworkHandler.handleServerPayload`
  把 `SimplePayload` 还原成 (type, appFrame, oversized) 后交 `UniLoginRuntime.onClientFrame`；
  `handleClientPayload` 同理交 `clientSink`。线缆长度上限 `HARD_FRAME_LIMIT` 截断并置 oversized。
- 实测（raw 探针）：`raw73`（默认 void 加入→标题/actionbar→防幽灵）、`raw76`（join 0 泄漏/batch ack）、
  `raw69`/`raw69-zh`（actionbar/title/attempts/迟到 locale/ClientHello 中文首屏）、`raw81`（别名/防顶号）、
  `raw82`（锁定态信息）、`raw97`（有状态元数据清除）、`ghost`、`target` 全部通过；无 inbound 解码错误。
- **已知 harness 事项**：scratch 共享的 `minecraft-protocol 1.68.0` 副本已被打上本地 E2E 补丁，会在 configuration
  阶段**自动回 `pong`**；raw 探针若再手工回一次 config ping 会产生**重复 pong**，NeoForge 20.4 会因此
  `EncoderException: Can't serialize unregistered packet`（20.2 服务端容忍但无必要）。本分支探针已移除手工 config pong。
  **首次 JVM 启动后的前 1-2 次 raw 登录偶发偏慢/失败**（冷启动 grace 时序）：最终套件在服务器就绪后先跑 `warm.js`
  warm-up 连接（成功后才开始计分），并保留每个探针的真实结果。
- **raw 客户端限制**：不模拟真实客户端渲染/键鼠/UI；GUI 画布、眼睛图标、本地移动冻结等只能由静态接线测试与编译
  保障（见 §10）。

## 5. E2E 结果（最终 Jar，`docs/evidence/final-suite-summary.txt` 与 17 个 JSON）

| # | 套件 / 探针 | checks | 结果 | 证据 JSON |
| --- | --- | --- | --- | --- |
| 1 | raw73 默认 void 加入/冻结/标题/actionbar | 16 | 16/16 | `raw73-default-void-16of16.json` |
| 2 | raw76 join/spectate 0 泄漏 + chunk batch | 17 | 17/17 | `raw76-join-leak-17of17.json` |
| 3 | raw69 actionbar/title/真实 attempts/多轮 | 28 | 28/28 | `raw69-actionbar-title-28of28.json` |
| 4 | raw69-zh 迟到 locale + ClientHello 中文首屏 | 27 | 首轮 24/27（§6 时序竞态），复测 27/27 | `raw69-zh-firstrun-24of27-timing.json` / `raw69-zh-rerun-27of27.json` |
| 5 | raw81 防顶号 + 别名 | 16 | 16/16 | `raw81-dup-alias-16of16.json` |
| 6 | raw82 锁定态信息过滤 | 8 | 8/8 | `raw82-stateful-meta-8of8.json` |
| 7 | raw97 `/logout` 清除 Team/Score/Objective/BossBar | 10 | 10/10 | `raw97-logout-metadata-10of10.json` |
| 8 | ghost / resync | 5 | 5/5 | `ghost-resync-5of5.json` |
| 9 | **target 怪物 targeting 审计**（lockdown，difficulty normal） | 9 | 9/9 | `target-mob-audit-9of9.json` |
| 10 | full（注册/登录/失败/退出/UX 全流程） | 23 | 23/23 | `raw-full-23of23.json` |
| 11 | command main 26 | 26 | 26/26 | `command-main-26of26.json` |
| 12 | command fail3（3 次失败→KICK 25） | 8 | 8/8 | `command-fail3-8of8.json` |
| 13 | timeout（authTimeoutSeconds=10 + reload） | 4 | 4/4 | `command-timeout-4of4.json` |
| 14 | chat 提醒（display=chat，difficulty peaceful 临时） | 13 | 13/13 | `raw38-chat-display-13of13.json` |
| 15 | interval 0（仅初始 guide） | 4 | 4/4 | `raw0-interval0-4of4.json` |
| 16 | hardening / 配置/安全边界 | 22 | 22/22 | `hardening-22of22.json` |
| 17 | lockdown 显式模式 | 9 | 9/9 | `lockdown-probe-9of9.json` |

合计 **245 checks / 17 套件**（首轮 242/245：仅 raw69-zh 3 项；复测后 245/245）。
运行环境：NeoForge 20.2.93 Dedicated Server（offline-mode=false、flat、difficulty normal、view/sim distance 4、
spawn-protection 0、allow-flight true、online-mode=false、`enforce-secure-profile=false`）；RCON 25943
（`unilogin-1202-rcon`）作服务端真值；raw 客户端 `minecraft-protocol 1.68.0`（协议 764）。
服务器：`logs/final/server.out`（最终 Jar 启动，无 ERROR/Exception）；套件摘要 `logs/final/summary.txt`（入库副本
`final-suite-summary.txt`，含 §6 说明）。
配置切换均经 `protocol.*` 写回 + `unilogin reload` + 等 900ms 后执行，结束后恢复默认（void/title/10/60/正常难度）。
`raw38` 的临时 `difficulty peaceful` 与 `display=chat` 已恢复；`hardening` 使用独立 `results/ux` 输出。

### 5.1 已验证的能力点（来自上述 E2E）

- 默认 `isolationMode=void`：未认证玩家 SPECTATOR 进入 `unilogin:void` 专属坐标（y=100，≥512 格间隔）；hard freeze
  （位置包取消并立即回锚、保留 look）；`raw73` 16/16；`/logout` 重锁回 void 同锚点并再冻结；`/login` 回登出前位置。
- 首次加入 0 泄漏（`raw76` 17/17）：锁定态无 overworld chunk/position/实体/其他玩家信息；chunk batch 流控已放行。
- Title 模式（默认）：常驻渐变标题 `[ Register ]`/`[ Login ]` + 纯命令副标题 + 每秒 actionbar 倒计时与真实 attempts；
  10 语种、迟到 locale 刷新（`raw69-zh`）；`interval=0` 仅初始 guide；`display=chat` 单行提醒（`raw38` 13/13）。
- C2S 41 项危险 handler deny-by-default、`ServerLoginPacketListenerImpl` 防顶号（`raw81`）、锁定态其他玩家信息过滤
  （`raw82`）、`/logout` 清除 Team/Scoreboard/Objective/BossBar 并认证 resync（`raw97`）、ghost/BlockResync（`ghost`）。
- 命令路径注册/登录/失败计数/封禁/超时/别名/错误文案（full/command/fail3/timeout/hardening）。
- 2026-12-26 新目标：lockdown 下（玩家留主世界 SURVIVAL、difficulty normal）锁定玩家不被僵尸/猪灵兽（zoglin，Brain
  `StartAttacking` 路径）选为目标；认证后恢复可被选为目标；`/logout` 重锁清除已获得目标；`/login` 再认证重新获取
  （`target` 9/9，见 §7.3）。

## 6. 已知时序竞态：raw69-zh scenario C 首轮 24/27（重要；如实记录）

- 首轮（20:55:44）登录后 **0.69s** 才发出 `ClientHello(zh_cn, preferredUiMode=CHAT)`（adhoc 注册改为 login 事件 +
  250ms 后才发生）：服务器处理 Hello 后 **同一 tick 内连续发了两次完整常驻 title 组**
  （`20:55:44.573/.577/.580` 与 `20:55:44.584/.588/.590`，两次都是中文 `[ 登录 ]` + 中文副标题 + `剩余时间：60 秒…`）。
  `c1` 断言 `titles.length===1`、`c2` `subs.length===1`、`c4` bars 去重后不满足 → 24/27。
- 复测（21:02，Hello 到达时机略不同）：只发一次，**27/27 PASS**；此前 03:43 与 1.20.4 分支同探针也均 27/27。
- 判定：**纯外观时序竞态**（内容/语言/倒计时/attempts/清除全部正确；无安全、持久化或功能影响），由
  `handleClientHello` 在 grace 提醒尚未投递时触发（Hello 的 `sendGuide → startReminderAfterGuide` 与
  `tickReminders` 的 title 起始在极窄窗口内重复）。**本分支未在本轮修复**（不在 2026-12-26 安全 hotfix 范围；
  修改 title 去重会影响多条 UX 断言，需单独任务/完整回归）；已列 §10 未决项与 §12。
- 影响面：仅当 ClientHello 恰在加入后极短窗口到达（本测试为 0.69s）；正常 GUI 客户端会在 hello 前不显示 title，
  纯原版/no-hello 客户端不走 hello 路径（A/B 两组 27 项含迟到 locale 与切回 en_us 全部通过）。
- 用户可见影响：极少数情况下初始 title 组在 11ms 内重发一次（渐变 fadeIn=0/stay 极大，视觉几乎无感）。

## 7. 安全审计矩阵（2026-12-26，task-122 同类；跨 1.20.1 / 1.20.2 / 1.20.4 NeoForge）

> 起因：lead 通知 1.8.9-Forge 真客户端 P0——`ForgeEvents.onTarget` 对**非 `@Cancelable`** 的
> `LivingSetAttackTargetEvent` 调 `setCanceled(true)` → `IllegalArgumentException: Attempted to cancel a
> uncancelable event` → 整服崩溃；1.16.5-Forge 另有客户端对非 `@Cancelable` 的 `PlayerInteractEvent$LeftClickEmpty/
> $RightClickEmpty` 取消的同类问题。要求审计 1.20.1/1.20.2/1.20.4 NeoForge 全部 `setCanceled(true)` 并修。

### 7.1 方法

- 脚本 `D:\Project\UniLogin-scratch\impl-1202-neoforge\audit-cancelable.js`：读取三分支 `core/Protection.java`
  全部 `.setCanceled(` **代码行**（去 `//` 注释；避免注释中的 `setCanceled(` 误报），按 handler→事件类映射，
  对**已发布 universal jar**（1.20.2 `neoforge-20.2.93-universal.jar`、1.20.4 `neoforge-20.4.253-universal.jar`、
  1.20.1 `forge-1.20.1-47.1.106-universal.jar`）执行 `javap -v` 判定：
  - NeoForge 20.2/20.4：类实现 `net.neoforged.bus.api.ICancellableEvent`；
  - Forge 1.20.1：类级 `@net.minecraftforge.eventbus.api.Cancelable` 注解（注意 javap 先打印成员注解，脚本按
    全输出匹配 `net.minecraftforge.eventbus.api.Cancelable`；已修正 `LeftClickBlock` 误判）。
- 另做**不可取消事件 pin 断言**（`PlayerContainerEvent$Open` 必为不可取消；1.20.1 还有 `LeftClickEmpty/
  RightClickEmpty`）、客户端包 `.setCanceled(` 计数，以及 `MemoryAccessor#set`/`StartAttacking` 补丁源码核对。
- 结果文件：`docs/evidence/event-cancelability-audit.txt`（三分支合并输出，RESULT:
  `ALL CANCELLED EVENTS CANCELABLE / PINS OK`）；1.20.1/1.20.4 各自 `docs/evidence/hotfix-120*-event-cancelability-audit.txt`。

### 7.2 审计矩阵

| 分支 | `setCanceled` 点 | 可取消性 | 客户端 `setCanceled` | 发现/修复 | 结果 |
| --- | --- | --- | --- | --- | --- |
| **1.20.2-NeoForge**（本分支） | 19 代码点（18 事件类型） | 全部 `ICancellableEvent` | 0（`ClientBootstrap` 仅输入清零/状态；`Protection` 仅服务端） | ① `onTarget`：`BEHAVIOR_TARGET`→`setCanceled(true)`，`MOB_TARGET`→`setNewTarget(null)`；② 新增 `clearLockedTargets`（`onLockStarted`）；③ `EventCancelabilityTest`（3 tests） | 审计脚本 ALL OK；`target` 9/9 |
| **1.20.4-NeoForge**（hotfix） | 19 代码点（18 事件类型） | 全部 `ICancellableEvent` | 0 | 同上 ①②（该分支原 `onTarget` 对所有 type `setNewTarget(null)` → BEHAVIOR_TARGET 潜在 NPE） | `b7a2752`；110 tests；jar 23,866,294 B / `96d9b1ae…`；`target` 9/9；`lockdown` 9/9 |
| **1.20.1-NeoForge**（hotfix） | 21 检查点（通用 onInteract 展开 5 子类） | 全部 `@Cancelable`（其余 pin OK） | 0 | ① `PlayerContainerEvent$Open` **非 `@Cancelable`** → 删 `setCanceled(true)` 仅 `closeContainer()`；② `LeftClickEmpty`/`RightClickEmpty` **非 `@Cancelable`** → `onInteract` 开头 guard；③ 同 ①② target | `23593c3`；115 tests；jar 23,961,783 B / `11c824ad…`；`target` 9/9 |

> 1.8.9-Forge 的 `LivingSetAttackTargetEvent` 与 1.16.5-Forge 的客户端 `PlayerInteractEvent` 不在本分支
> 代码范围内（由 lead/对应分支处理）；本矩阵显示 1.20.x NeoForge 三支**没有**「对不可取消事件直接 setCanceled」的
> 同类缺陷，审计额外发现的是 **BEHAVIOR_TARGET null-NPE 隐患** 与 **1.20.1 两处不可取消事件 setCanceled 隐患**。

### 7.3 修复内容（本分支已包含；1.20.1/1.20.4 同步 hotfix）

1. **`LivingChangeTargetEvent` 的 BEHAVIOR_TARGET 安全处理**（`core/Protection.java#onTarget`）：
   - NeoForge 20.2/20.4（及 Forge 1.20.1）对 `StartAttacking` 的补丁在事件后执行
     `if (ev.isCanceled()) return false; p_258778_.set(ev.getNewTarget());`，而 `MemoryAccessor#set` 是
     `brain.setMemory(type, Optional.of(value))`（`src-20.2/src-20.4 .../behavior/declarative/MemoryAccessor.java` 实读；
     `Optional.of(null)` → NPE）。旧实现一律 `setNewTarget(null)`，若 `BEHAVIOR_TARGET` 事件（Brain 怪物如 zoglin/hoglin
     的 `StartAttacking`）命中锁定玩家即潜在服务端线程 NPE。
   - 修复：`event.getTargetType() == BEHAVIOR_TARGET` → `event.setCanceled(true)`（`StartAttacking` 见 `isCanceled()`
     即 `return false`，不写 memory）；其余 `MOB_TARGET`（`Mob#setTarget`）→ `setNewTarget(null)` 清空。
   - 两种 target type 均在 `EventCancelabilityTest.targetEventPathsArePinnedForSafeHandling` 与 `target` 探针覆盖。
2. **`clearLockedTargets(ServerPlayer)`**（`onLockStarted` 调用，join + `/logout` 重锁）：遍历
   `srv.getAllLevels()`→`getAllEntities()`，对 `Mob`：`getTarget()==player` → `setTarget(null)`；
   `Brain.getMemory(ATTACK_TARGET)` == player → `eraseMemory`；`getLastHurtByMob()==player` → `setLastHurtByMob(null)`；
   逐实体 best-effort（`catch Throwable`），绝不向事件外抛出。认证后守卫随 `auth.isLocked==false` 失效 → 怪物可正常
   重新选目标（无显式恢复步骤）。
3. **客户端审计**：三 NeoForge 分支 `client/*.java` 无 `.setCanceled(`；`ClientBootstrap` 的 4 个 `@SubscribeEvent`
   是 `MovementInputUpdateEvent`（清零 Input/速度/疾跑）、`ClientTickEvent`（状态/输入冻结）、
   `ClientPlayerNetworkEvent.LoggingOut/LoggingIn`（重置本地状态）；`Protection` 仅注册在服务端事件总线
   （`UniLoginMod` 服务端构造），因此无 1.16.5 的客户端 empty-click `setCanceled` 崩溃面。
4. **1.20.1 额外**（已在其分支 hotfix）：`onContainerOpen` 删 `setCanceled(true)` 只 `closeContainer()`（旧代码对
   非 `@Cancelable` 的 `PlayerContainerEvent$Open` 取消 → 锁定玩家容器一开即 `IllegalArgumentException`）；
   `onInteract` 对 `LeftClickEmpty`/`RightClickEmpty` 提前 return（旧代码统一 `setCanceled`）。

### 7.4 `target` 探针设计（`client/retro/probe-target.js`；RCON 服务端真值）

- 环境：`protocol.isolationMode=lockdown`（锁定玩家留主世界 SURVIVAL，可被怪物真实威胁；默认 void 下玩家在空维度
  本就不可达）、`difficulty normal`、`gamerule doMobSpawning false`（干净环境）、RCON 25943；
  测试玩家先 `/register` 认证（同连接）→ 认证后 `/logout` 重锁 → `/login` 再认证。
- 每次用 `execute at <player> run summon minecraft:<zombie|zoglin> ~d ~ ~ {Tags:["ul_*"],PersistenceRequired:1b}`，
  `data get entity @e[type=...,tag=...,limit=1] Pos` 采样 8×400ms，算与玩家锚点的距离；`data get entity <player> Health`。
- 安全检查：locked 玩家全程 Health=20；服务端日志无 ERROR/Exception/NPE；`execute if entity @e[type=minecraft:zoglin,tag=ul_zg]`
  证明 zoglin 存活（用于区分「被取消」与「实体消失」）。
- 对照：同一探针在认证后验证僵尸 +3 格（minDist≈0.59）与 zoglin +5 格（minDist≈1.3）会正常获取/接近，证明确实
  在经过目标事件；探针另给玩家 `resistance 120 4`（80% 减伤，防止 zoglin 对照把玩家打死导致后续阶段失效）。
- 结果（本分支最终 Jar，`target-mob-audit-9of9.json`）：
  - locked：僵尸 +5 格 minDist=5.0 不靠近；zoglin +5 格 minDist 5.2→14.8（远离）、health=20、entityAlive=true；
  - auth：僵尸 minDist=0.59（接近并攻击）；zoglin minDist=1.31；
  - 已获得目标清除：僵尸追至 4.59 格时 `/logout` → 3s 后距离 **8.45**（不再接近），locked health=20；
  - `/login` 再次认证：新僵尸 +5 → minDist=0.53。
- **旧 jar 对照（如实）**：1.20.4 旧 `71bff7fc…` 在修好 harness 重复 pong 后同样通过该行为探针（`target-old1204d.out` 9/9；
  旧 jar 无 `clearLockedTargets`，但 `/logout` 后僵尸也停在 ~4.4 格）；因此 BEHAVIOR_TARGET null-NPE 的判定是
  **静态证据**（补丁源码 + `Optional.of` 字节码），本轮未在旧 jar 上动态复现崩溃；修复为对已知不安全路径的加固 +
  确定性清除。1.20.1 旧 jar 未做动态对照。**不夸大为「已复现旧版崩溃」。**
- 1.20.1/1.20.4 hotfix 的 `target` 结果见各自 VERIFICATION §13/§15 与 `docs/evidence/hotfix-120*-target-mob-9of9.json`。

### 7.5 `EventCancelabilityTest`（本分支新增，3 tests）

`src/test/java/io/github/codfish789/unilogin/EventCancelabilityTest.java`（本分支 NeoGradle 的 test classpath 含
NeoForge 类，故可反射此测试；1.20.1/1.20.4 的 MDG test classpath 不含 MC/NeoForge 类，未能加同款 JUnit，改用
javap 审计 + E2E 证据）：
1. `everyEventCancelledByProtectionIsActuallyCancelable`：列出 `Protection` 取消的所有事件，断言 `ICancellableEvent`；
2. `nonCancelableContainerOpenAndEmptyClickEventsAreNeverCancelled`：pin `PlayerContainerEvent.Open` 非
   `ICancellableEvent`（本分支用 `closeContainer`）等；
3. `targetEventPathsArePinnedForSafeHandling`：pin `LivingChangeTargetEvent` 可取消、`MOB_TARGET`/
   `BEHAVIOR_TARGET` 存在、`setNewTarget/getNewTarget/getTargetType` 存在。

## 8. 配置、数据库与日志检查（`docs/evidence/config-default.json` / `db-check.txt`）

- 默认配置（最终重启载入值，测试后已恢复）：`protocol.isolationMode="void"`、`chatReminderDisplay="title"`、
  `chatReminderIntervalSeconds=10`、`authTimeoutSeconds=60`、`noClientGraceTicks=40`、`defaultUiMode="GUI"`、
  `language.defaultLocale="en_us"`、`language.useClientLocale=true`、`auth.maxFailuresPerConnection=3`、
  `security.hash.algorithm="bcrypt-sha256"`、`bcryptCost=12`。首次生成默认配置的逻辑在更早启动日志中可见
  （`created default config`；默认值由 fresh 实例测试与 `ConfigTest` 覆盖）。
- 测试 DB：SQLite `server/config/unilogin/unilogin.db` 86,016 B；表 `unilogin_accounts`（50 行，全部为
  `$unilogin$bcrypt-sha256$…` 前缀，非符合/过短 0）、`unilogin_ip_bans` 0、`unilogin_pending_restore` 0、
  `unilogin_meta` 3、`sqlite_sequence` 1。原始 DB 字节不含任何测试明文密码（AuditPass/MobPass/password123/changeme）。
- 日志：`logs/` 96 个 .log/.out/.err 中，只有客户端探针 stdout `logs/final/raw81-dup-alias.out` 含测试密码
  （`raw81` 把 `/register`/`/login` 命令行回显到自己的 stdout；**scratch 私有、未入库**）；**服务端** `server.out`/
  `server.err` 及审计日志不含明文密码（服务器日志脱敏断言也在 full/hardening 套件中）。
- 审计/安全：完整 E2E 期间服务端日志无 `ERROR`/`Exception`（仅最后启动日志检查；历史测试阶段在 §9 记录）。
  卡方/其它见 `hardening-22of22.json`、`full` 23/23、`fail3` 8/8、`timeout` 4/4。

## 9. 构建/测试过程中的问题与修复（1.20.2 专属，供复现参考）

- **mods.toml 格式**：FML 1.0.16 报 `Missing required field mandatory in dependency` → 依赖用 `mandatory=true`；
  又报 `needs language provider javafml:2 or above, found 1.0` → `loaderVersion="[1,)"`（javafml 1.x）。
- **NeoGradle runs 配置**：NeoGradle 7 用 `runs { configureEach { ... } client{} server{ programArgument '--nogui' } }`；
  `systemProperty` 在 configureEach 内；`modSource project.sourceSets.main`。
- **Jar 名/manifest**：`archiveFileName = "UniLogin-1.0.0-1.20.2-NeoForge.jar"`，manifest 含 `UniLogin-Branch: 1.20.2-NeoForge`。
- **`ClientboundSetScorePacket` 构造器参数序**：1.20.2 为 `(method, objectiveName, owner, score)`；最初从 20.4 抄成
  `(method, owner, objectiveName, 0)` → raw97 的 `scoreReset` 为空（服务端把 owner/objective 对调）；修正后 10/10。
  该 bug 只在 `/logout` 清除 score 时出现，不易被普通屏幕断言发现。
- **EventCancelabilityTest 可用性**：20.2 的 NeoGradle test classpath 含 NeoForge → 反射测试可编译运行；1.20.4/1.20.1
  的 MDG test classpath 不含 MC/NeoForge 类（`compileTestJava` 失败，包不存在）→ 未加入 JUnit，用 javap 审计。
- **raw 探针冷启动**：首次 JVM 启动后第一次 raw 登录偶发慢/失败（20.2 为 `ServerLoginPacketListenerImpl` 解码
  `DecoderException`；20.4 在重复 pong 时为 EncoderException）；最终套件加 `warm.js`（重试至成功）和探针前置
  warm-up 连接；每探针独立重连无问题。不属于 Mod 代码路径（登录阶段早于本 Mod 的会话/play 逻辑）。
- **raw69-zh timing**：见 §6（已知未决）。

## 10. 未验证 / 限制（诚实清单）

1. **真实 Minecraft 1.20.2 NeoForge 客户端**：未启动 `runClient`/未进入图形界面。GUI 画布（854×480、眼睛图标、
   密码框、`Time left`/`Attempts left` 文案）、客户端 `MovementInputUpdateEvent` 本地移动冻结、`MinecraftMixin`/
   `MultiPlayerGameModeMixin` 本地 ghost/交互封锁、`ClientPacketListenerMixin` 入站分发的**运行时**行为仅由编译、
   静态接线测试（`MixinWiringTest` 等）、服务端对称断言与 `raw` 协议级证据覆盖；客户端事件是否实际触发未实机验证。
2. **真实玩家的 title/actionbar 渲染**（字体宽度、颜色、fade、GUI 重叠）未截图/实机验证；raw 客户端只验证了
   发到线上的组件 JSON/颜色/文案/秒数。
3. 跨加载器实机互连（1.20.2 Fabric/Forge 客户端连本 NeoForge 服务端）未跑；wire 一致性由 PROTOCOL 向量与同字节
   设计保证；`SimplePayload` 依赖 NeoForge 20.2 对未知 payload 的包装行为（已实测 raw/vanilla 路径；其他加载器
   客户端发来的 custom payload 会按原版 `ServerboundCustomPayloadPacket` 进入同一 mixin 分支，理论一致但未实机）。
4. `pending_restore`/`safeSpawn`/`inventoryBackup` 的实机跨重启恢复、非回环 IP 功能（IP 封禁/每 IP 注册限流）、
   TrueUUID/PREMIUM 正版路径、MySQL/MariaDB/PostgreSQL 外部数据库、`/logout` GUI 模式补偿、`runClient` 全流程、
   服务端强杀后的 stale-void 恢复：未在本轮独立验证（部分有单元测试/旧任务证据，见本轮之外的记录；本轮未重跑）。
5. 实体目标清理只覆盖 `Mob`（`getTarget`）、Brain `ATTACK_TARGET`、`lastHurtByMob`；不覆盖其它 Mod 自定义 AI/记忆。
6. 1.20.2 的 `raw69-zh` 首轮时序竞态（§6）为已知未修外观问题。
7. BEHAVIOR_TARGET null-NPE 的旧版动态复现未成功（静态证据）；1.20.1 旧版非 `@Cancelable` 崩溃未动态复现。
8. `raw69-zh`/`raw97` 等探针基于 minecraft-protocol 1.68.0 的较新协议实现（1.20.2 映射已适配），与官方客户端
   逐包实现可能有细节差异；结论以本分支实测为准。

## 11. 证据清单（`docs/evidence/`）

- `final-suite-summary.txt`（首轮 17 套件逐行结果 + §6 注意）、17 个结果 JSON（表见 §5）、
  `raw69-zh-firstrun-24of27-timing.json`、`raw69-zh-rerun-27of27.json`；
- `static-checks.txt`、`test-results.txt`、`build-clean.txt`、`server-startup.txt`、`config-default.json`、`db-check.txt`；
- `event-cancelability-audit.txt`（三分支 javap 审计全文）；
- `target-mob-audit-9of9.json`（本分支 lockdown/difficulty normal 目标审计）；
- 1.20.1/1.20.4 的 hotfix 证据不在本目录（在各自分支 `docs/evidence/`）。
- 原始逐帧日志/结果与 scratch 服务器日志在 `D:\Project\UniLogin-scratch\impl-1202-neoforge\logs\final\`（不入库）。

## 12. 复现命令（scratch）与提交状态

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.20.2-NeoForge
.\gradlew.bat --offline clean build      # 113 tests; build/libs/UniLogin-1.0.0-1.20.2-NeoForge.jar
# 真实服（NeoForge 20.2.93 20.2 安装服位于 scratch\impl-1202-neoforge\server；port 25942 / RCON 25943）
# 套件： scratch\impl-1202-neoforge\run-final-suite.ps1  （warm.js → 17 套件；日志 logs\final\）
# 单探针： cd scratch\impl-1202-neoforge\client\retro ; node neo-raw73.js --port 25942 等
# 目标审计： 配置 protocol.isolationMode=lockdown + unilogin reload 后 node probe-target.js
# 审计：     node scratch\impl-1202-neoforge\audit-cancelable.js
```

- 分支：`1.20.2-NeoForge`（orphan，首个提交为本 retrofit）；作者/提交者 Codfish789 <codfish@codfish.top>。
- 1.20.1/1.20.4 hotfix：`23593c3`（1.20.1，jar `11C824AD…`）、`b7a2752`（1.20.4，jar `96D9B1AE…`）均已推送；
  本分支同源修复已包含在最终 Jar `8cffaa27…` 中。
- 未决：§6 的 raw69-zh 初始 title 重复时序竞态（外观，未修）；§10 未验证清单。

---

## 13. 2026-12-26 task-182：MoveGuard Netty 线程 + 未变 PosRot 双重加固（当前最终状态）

> **当前最终状态（以 §13 为准）**：clean build **121 tests / 14 suites / 0 failures**；最终 jar **23,868,515 B**，
> SHA-256 `df7e229616710c31abc0997413e413b2847f1dc4bf4b13b29437465b1d13732e`。§1–§12 为 12-26 05:0x 初次交付记录（113 tests、jar `8cffaa27…`），保留历史。

### 13.1 背景（P0 同源 sweep）

1.20.6-NeoForge task-167 真客户端根因：`ServerGamePacketListenerImplMixin.guardMovePlayer` 的 `@Inject(HEAD)` 在 **Netty 线程**
（vanilla `PacketUtils.ensureRunningOnSameThread` 之前）执行；`/logout`→void 时在途旧位置 MOVE 触发 `onLockedMove`→
`connection.teleport`，与服务线程 relock teleport 并发 `++awaitingTeleport`（lost update）→ 两个同 id
`ClientboundPlayerPositionPacket` → 客户端两次 `accept_teleportation` → 第二个命中 vanilla `handleAcceptTeleportPacket`
（`id==awaitingTeleport && awaitingPositionFromClient==null`）→ `Invalid move player packet received` 被踢。
1.21.11-NeoForge task-178 另发现同源第二缺陷：`onLockedMovePacket` 对**未变位置**的 PosRot 也 cancel+teleport →
teleport↔PosRot 紧密循环（18,832 move/60s）重置 yaw/pitch → 真鼠标 look 恒 0。本分支与 1.20.1/1.20.4/1.21.1 一并加固。

### 13.2 修复

- 新增纯策略 `core/isolation/MoveGuardPolicy`：`decide(locked, onServerThread)` → PASS / DEFER_TO_SERVER_THREAD / HANDLE_NOW；
  `shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`。`MoveGuardPolicyTest` **8 项**（线程矩阵 4 + 未变 PosRot / look-only /
  移动 / 锚点 eps 边界 4，并直接断言 `IsolationPolicy.movedBeyond` 的 eps 语义）。
- `guardMovePlayer`：`MoveGuardPolicy.decide(true, player.serverLevel().getServer().isSameThread()) != HANDLE_NOW` 时直接 return
  （Netty 线程不 cancel 不 teleport；vanilla `ensureRunningOnSameThread` 重调度到服务线程后守卫再执行才 cancel）。
  **仅当 `auth.onLockedMove(...)` 返回 true（位置真正 movedBeyond anchor）才 `ci.cancel()` + 回锚**；未变 PosRot / look-only：
  `onLockedMove` 先同步 anchor look 并返回 false → 不 cancel → 交 vanilla 应用 rotation。
- `Protection.onLockedMove` 改为 `boolean`（movedBeyond → teleport 返回 true；未变 → false；锚点缺失/session 关闭 → false）。
  `AuthManager.onLockedMove` 透传 boolean；异常 fail-closed 返回 true（取消）。
- 其它 HEAD 注入线程审计：`handlePlayerAction` / `handleUseItemOn` / `handleUseItem` / `handleContainerClick` /
  `handleSetCreativeModeSlot` 这 5 个调用 `BlockResync.*`（读世界/发 resync）的 handler 加 same-thread defer（Netty 线程
  return 让 vanilla 重调度；服务线程再 cancel+resync）；其余 HEAD handler 仅 `ci.cancel()`（纯取消，Netty 线程安全）；
  `onClientInformation` @RETURN、`onDisconnect` HEAD、构造器均在服务线程。未改 wire/协议/Schema，无新增配置键。

### 13.3 验证

- `gradlew.bat build` → BUILD SUCCESSFUL；**121 tests / 14 suites / 0 fail**（原 113 + 8）。clean build 后仅清理了 task-182 新 javadoc 的重复/缩进（无逻辑改动），jar SHA 由 `0faf7ed7…` 变为 `df7e2296…`，**下列 raw 回归在最终 jar `df7e2296…` 上重跑**。
- 真 Java NeoForge 20.2.93 服 raw 回归（新 jar，25942/25943）：`neo-raw73.js` **16/16**、`neo-raw69.js` **28/28**、
  `neo-raw97.js` **10/10**、`neo-unilogin-e2e-1204.js` **23/23**、`neo-command-e2e-1204.js --scenario main` **26/26**。
  证据 `docs/evidence/task182-1202-*.json` / `task182-1202-summary.txt`。
- **真 NeoForge 1.20.2 客户端 `/logout` + 真鼠标 look：UNVERIFIED**（本轮无 1.20.2 真客户端 harness；1.20.6 真客户端
  task-167 50/50、87/87 与 1.21.11 真客户端 task-178 look 保持 52/0 仅作同源对照，不计本分支实测）。静态 + 单测 + raw 已验。

---

## 14. 2026-12-26 task-232：join-time pre-existing metadata pre-clear（sec-auditor task-222 RISK-B；当前最终状态）

> **当前最终状态（以 §14 为准）**：clean build **123 tests / 15 suites / 0 failures**；最终 jar **23,869,023 B**，SHA-256 `d56e55bd8b6e3eb5dbbde7318a771a1d5e3486cf0793bd9f78144ac48fad396d`；HEAD `TBD1202`。产品代码仅 `AuthManager`（pre-clear helper + auth resync 入口调用）+ 新测试 `MetadataRestoreOrderTest`。

### 14.1 背景
sec-auditor task-222 静态 RISK-B：`AuthManager.resyncScoreboardAndBossBarsAfterAuth` 的 auth 恢复**只发一次 create**（team `createAddOrModifyPacket`、objective `getStartTrackingPackets`（含 ADD）、bossbar `createAddPacket`/`bbm.onPlayerConnect`），无 pre-clear：join-time 预置/残留的同名 team/objective 会使客户端（vanilla）在重复 create 时抛 `Requested creation of existing team` / `objective already exists` → Network Protocol Error。参照 1.20.2/1.20.4/1.20.6-Forge task-216/219/205 的 `clearClientMetadata` 模板。

### 14.2 修复
- 新增 `AuthManager.clearClientMetadataBeforeRestore(ServerPlayer)`：**metadata-only 同步 pre-clear**（逐对象 best-effort）——当前 server 每个 team → `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；每个 objective 已有 score → `ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE, objective.getName(), score.getOwner(), 0)`（1.20.2 无 ClientboundResetScorePacket），再 `ClientboundSetObjectivePacket(objective, 1)`（remove）；所有 display slot → `ClientboundSetDisplayObjectivePacket(slot, null)`（`DisplaySlot.values()`）；viewer 的 bossbar → `ClientboundBossEventPacket.createRemovePacket(bar.getId())`。**不动 player list / Tab header-footer / 服务端状态（不调 `onPlayerConnect`）/ 不调 `beginMetadataSync`**。
- 两处 auth resync 入口（`try { resyncPlayerListAfterAuth(p); resyncScoreboardAndBossBarsAfterAuth(p); }`）在 try 首行加 `clearClientMetadataBeforeRestore(p);` → **clear → player-list restore → metadata restore**；原 restore 逻辑未改（幂等）；`/logout` 的 `clearScoreboardTeamBossBarForLocked` 未改。
- 新增 `MetadataRestoreOrderTest`（2 tests，源码序 pin）：两处入口 clear 在 player-list/scoreboard 恢复前；clear 调用在 team/objective/bossbar create 前且三路 create 仍各 1 处；helper metadata-only（无 PlayerInfoUpdate/Remove、TabList、beginMetadataSync、onPlayerConnect、create…）；logout clear 行为不变。
- 未改 wire/协议/Schema/配置。

### 10.4 join-time 预置 meta 锁定可见性核查（静态审计）
- NeoForge 该 4 支在 `ServerGamePacketListenerImpl` 构造器 RETURN 处注入 `auth.onConnectionCreated(player)` → `preVoidGates.add(id)`（**早于** vanilla `placeNewPlayer` 的任何 join 包）；出站过滤器 `ServerCommonPacketListenerImplMixin` 对 `preVoid || shouldFilterLockedInfo` 取消 `LockedPacketFilter.LOCKED_INFO_DROP`（BossEvent、SetDisplayObjective、SetObjective、SetScore、SetPlayerTeam、TabList 等）；`shouldFilterPreVoidOutbound` 在 session 尚未创建时显式 `return true`（"Connection created but the join event has not created the session yet: still filter"），进 void 后由 `shouldFilterLockedInfo`（UNAUTHENTICATED/AUTHENTICATING）继续过滤。
- 结论：**未发现 join-time 预置 meta 在锁定态可见（无 leak）**，无需额外隐藏修复（与 26.4.1-Forge 实证 leak 不同）。**未做真客户端预置 meta 实测 → UNVERIFIED**（静态 + raw 为证）。

### 14.3 验证

> 注：raw 回归在紧邻的上一构建（与最终源码仅差 helper javadoc 顺序 + 1 处缩进，无逻辑差异）上执行；整理格式后重建最终 jar（上列 SHA），**tests 在最终构建上全部通过**（125/123/120/123）。
- `gradlew.bat build` → BUILD SUCCESSFUL；**123 tests / 15 suites / 0 fail**（原 121 + MetadataRestoreOrderTest 2 → 实际 +2 见上）。
- raw 回归（新 jar；1.20.4 用 task-226 的 t226 干净 kit；1.20.6 用 impl-1206 服；1.20.2 用 impl-1202 服；1.20.1 用 hardening-e2e runner）：raw73 **16/16**（重跑通过；首次 15/16 为探针时序 flake：RESPAWN 与紧随 0.5ms 的 POSITION 包采样竞态）、raw69 **28/28**、raw97 **10/10**、full **23/23**、command main **26/26**（重跑通过；首次因服务器 "Can't keep up!" 过载 connect timeout）。
- 真客户端 metapre/meta：**UNVERIFIED**（1.20.6 有 harness 但本轮未跑真客户端 metapre；1.20.1/1.20.2/1.20.4 无 harness）。静态 + 单测 + raw 已验。

### 14.4 2026-12-26 follow-up E：同源 `graceDelivered` / `nv_login_gui_clears_hud` 缺陷修复 + 1.20.1 核查

> **发现**：1.20.4-NeoForge 真客户端 `nv_void_main` 修复前 49/50，唯一 fail `nv_login_gui_clears_hud` → 定位到 `AuthManager.issueChallenge` 的 `suppressNextGuide` 分支（本分支 L1826–1834）对**兼容客户端**也置 `s.graceDelivered = true`（同 1.20.6 task-167 的次生缺陷）；`tickReminders` 的 `chatActive = s.graceDelivered || s.mode == Protocol.MODE_CHAT`（L1101）→ `/logout`(CHAT)→`/login gui` 切 GUI + `clearTitle` 后又重发整组持久 title/subtitle/actionbar。
> **修复**：同 1.20.6 task-167 / 1.20.4 `76f60c5` —— 仅 `!s.clientCompatible`（no-hello/vanilla）时置 `graceDelivered=true`；`graceStartTick=-1` 已足够抑制延迟 guide。新增 `LoginGuiHudClearTest`（源码 pin：suppressNextGuide 分支含 `if (!s.clientCompatible) { s.graceDelivered = true; }`、无 `graceStartTick=-1; graceDelivered=true` 无条件段、chatActive 定义保留、sendOpenGui 仍 clearTitle）。
> **验证**：clean build **124 tests / 16 suites / 0 fail**（原 123/15 + LoginGuiHudClearTest 1）；**新 jar 23,869,024 B / SHA-256 `20b99d24b3af85e7bda199cdd40f42c94bf6da62da03a116e3a41003d6fa632b`**；raw（新 jar）raw69 **28/28**、raw97 **10/10**、full **23/23**、command main **26/26**、raw73 **16/16** 全 PASS。证据 `docs/evidence/task232-followupE-1202-*`。
> **真 1.20.2 客户端：UNVERIFIED**（无 1.20.2 harness；缺陷由源码同一性 + 1.20.4 真客户端复现确认）。
> **1.20.1-NeoForge 核查（静态，无代码改动）**：无 `suppressNextGuide`；`issueChallenge` 在 `!rotation` 时置 `graceDelivered=false`；CHAT /logout 虽在 relock 设 `graceDelivered=true`（L3905），但随后 `requestRsa→issueChallenge(false)` 会复位为 false → 正常 `/login gui` 路径不触发重发 → **未发现同缺陷**（无真客户端确认，UNVERIFIED；jar/HEAD 不变 `505f8db`/`6fb98fc6…`，task-232 raw hardening 28 + ux-title 32 仍适用）。
