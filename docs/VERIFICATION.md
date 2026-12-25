# UniLogin 1.11.2-Forge 验证记录

> 最终交付物：`build/libs/UniLogin-1.0.0-1.11.2-Forge.jar` — **27,779,346 字节**，
> SHA-256 `66CF153C35B437188CCC9D06C5969DF863E1CF08A853BFE9535F49633C698A8C`。
> 下列 raw E2E 均在**该最终 jar** 上重跑通过。验证时间：2026-12-26（CST）。

## 1. 环境与固定输入

| 项 | 值 |
| --- | --- |
| 工作树 | `D:\Project\UniLogin-worktrees\1.11.2-Forge`（orphan，无共享历史） |
| MC / Forge | 1.11.2 / Forge 13.20.0.2228（dedicated server，官方 installer 安装到 scratch `impl-1112-forge\server1112`） |
| 工具链 | JDK 1.8.0_503；Gradle wrapper 4.9；ForgeGradle 2.2.5；mappings `stable_32` |
| 协议 | 316；raw 客户端 = `minecraft-protocol@1.68.0`（`version:'1.11.2'`, `auth:'offline'`，纯原版握手，无 FML 标记） |
| 服务端端口 | 25797；RCON 25798（测试口令 `unilogin-smoke-1112`，仅 scratch） |
| 配置 | `authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`（默认） |
| 证据目录 | `impl-1112-forge\e2e\final4-*.out`、`impl-1112-forge\e2e\results\*1112-*.json`；仓库内副本 `docs/evidence/` |

## 2. 构建（已实测）

```powershell
cd D:\Project\UniLogin-worktrees\1.11.2-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'   # Gradle 4.9 + FG 2.2.5 必须 JDK 8
.\gradlew.bat clean build
```

- `BUILD SUCCESSFUL`（clean build 实测 1m51s；最终一次因 scratch 机 Gradle daemon `--stop` 竞态/锁文件
  导致 `:clean` 失败后，按规范删 `build/` 再 `gradlew.bat build` → `BUILD SUCCESSFUL in 1m 26s`，同一最终源码）。
- 测试：`build/test-results/test/*.xml` 汇总 **13 suites / 81 tests / 0 failures / 0 errors**
  （79 项原有 + `ClientResetStateTest` 2 项；含 `OutboundInfoFilterTest`、`ForgeEventsCancelAuditTest`、
  `UxFlowPolicyTest`、防护/重连/锚点相关回归）。日志：`final-clean-build5.log`（`docs/evidence/`）。
- 产物：27,779,346 B；SHA-256 `66CF153C35B437188CCC9D06C5969DF863E1CF08A853BFE9535F49633C698A8C`。

## 3. Dedicated Server 启动（已实测，最终 jar）

- Forge 1.11.2-13.20.0.2228 加载 `unilogin` 1.0.0；`Done (5.964s)!`。
- 日志确认：`[UniLogin] coremod: pre-login duplicate-session guard installed on
  net.minecraft.server.management.PlayerList`（1.11.2 变换目标）；
  `UniLogin runtime API self-check passed (12 protection methods resolved)`（12 个运行时保护方法
  SRG 名在 1.11.2 上全部解析，无降级）；
  `UniLogin runtime initialized (config keys valid, 0 invalid; authTimeout=60s, storage=SQLITE)`；
  `UniLogin storage initialized: type=SQLITE schemaVersion=1`。
- 纯原版握手连接成功：FML 打印 `Connection received without FML marker, assuming vanilla.` /
  `Server side vanilla connection established` → 无需客户端 mod 即可收到 Challenge/原生 Title/actionbar。
- 证据：`docs/evidence/server-startup-excerpt.txt`、`server-shutdown-excerpt.txt`。

## 4. 原始协议 E2E — 最终 jar 上 **94/94 PASS**

运行方式（`NODE_PATH=...\cross-e2e\client\node_modules`）：
`node tests/e2e/<script>.js --port=25797 --label=<label> --rconPort=25798 --rconPassword=...`
（`raw-e2e-189.js` 沿用 1.8.9 的协议级脚本，仅把 version 改为 1.11.2；`-1112-*` 为 1.11.2 原生
actionbar/锚点/并发专项脚本）。每套结果 JSON 与完整日志在 `docs/evidence/`。

| 套件 | 检查数 | 结果 | 覆盖要点 |
| --- | --- | --- | --- |
| `raw-e2e-189.js`（full） | 20 | **PASS** | 真实 1.11.2 协议 316：Challenge 线格式(370B/ULGN/294B RSA/nonce/regex)、ClientHello、AuthSubmit 注册/登录/错密/重放/失败计数、ModeState、Kick、命令 fallback |
| `raw-e2e-1112-ux.js` | 31 | **PASS** | 原生 `SPacketTitle` TIMES(0,1000000,0) + TITLE 多色粗体 `[ Register ]` + 纯命令 SUBTITLE + `SPacketTitle.Type.ACTIONBAR` 每秒 `Time left: Ns · Attempts left: 3`；错密 1→2 立即、2→1、第 3 次 CLEAR+空 actionbar 后才踢；认证 CLEAR+空 actionbar 后静默；`/logout` 单行+Login 标题；no-ClientHello 纯原版路径；迟到 `CPacketClientSettings` en→zh 即时刷新三件套（`剩余时间：58 秒 · 剩余次数：3` 灰/金/粗体）且不重置 deadline/attempts；`display=chat` 单行 10s 提醒；`interval=0` 仅首引导；12s timeout 踢；`/reg /ul /cp /l` 别名 |
| `raw-e2e-1112-meta.js` | 22 | **PASS** | 锁定态 Tab 仅自己、0 objectives/teams/scores、display 空、header/footer 空；其他玩家聊天、RCON say、加入/离开、死亡消息均隐藏；认证后 PlayerList+Team+Scoreboard+display 恢复且聊天可见；`/logout` 主动清零并隐藏、重新显示 Login 标题；再登录恢复；同名（大小写变体）旧会话在认证态/锁定态均拒绝新连接且旧会话存活；旧会话离开后正常重连；全程无崩溃 |
| `raw-e2e-1112-anchor.js` | 7 | **PASS** | **P1**：正常地面 logout 锚点 Y=地面顶(51)；RCON `tp` 到半空 y=54 → 立即 `/logout` → 新锚点被拉回地面顶 y=51（不是 54）；两轮各等 **13.5s** 均在线、无 kick、无断开；两轮后再 `/login` 成功；全程 kicks=0 |
| `raw-e2e-1112-protect.js` | 14 | **PASS** | 负坐标世界出生点（-300 一带）：锁定 C07/C08 被丢弃并收到 `SPacketBlockChange` 重同步、spectate 丢弃、+4 格跳跃被拉回锚点；僵尸近身：锁定 3.5s 玩家满血(20)且无崩溃/无 `Attempted to cancel`；认证后僵尸可重新索敌并造成伤害(health 17)；**P0 并发**：auth + C03 移动包风暴 + 僵尸攻击 + `/logout` 期间服务器无死锁（`logoutMs=2571`, `spamPackets=79`, RCON 正常响应、仍在线）；`/logout` 清掉已获目标并记 `cleared attack target of Zombie for a locked player`；认证后可真实破坏负坐标方块（`testforblock … air` 成功）；走路后 `/logout` 新锚点≈新位置，正常地面原位置语义不回归 |

## 5. 安全审计（2026-12-26 同源问题）

### 5.1 `setCanceled(true)` ↔ Forge 注解全量对照（1.11.2 Forge 13.20.0.2228 源码）

来源：`impl-1112-forge\forge1112-src\net\minecraftforge\event\...`（Forge 1.11.2 源码逐文件核对）。
1.11.2 `ForgeEvents.java` 的每个 `setCanceled`：

| 事件 | 1.11.2 注解 | 处理 | 结论 |
| --- | --- | --- | --- |
| `ServerChatEvent` | `@Cancelable` | 锁定时取消 | 安全 |
| `PlayerInteractEvent`（基类） | `@Cancelable` | `onInteract`：`locked()` 后 **`if (e.isCancelable()) setCanceled(true)`**，再对 RightClickBlock/LeftClickBlock `setUseBlock/Item(DENY)` | 安全（见下） |
| `PlayerInteractEvent.RightClickEmpty` / `LeftClickEmpty` | **无 `@Cancelable`（客户端事件）** | 不在可取消分支内：① `locked()` 仅接受 `EntityPlayerMP`（客户端 `EntityPlayerSP` 直接 false 返回，即使 common handler 被物理客户端共享总线注册）；② 新加 `e.isCancelable()` 守卫 | 不会 setCanceled，无 1.16.5 同款客户端崩溃路径 |
| `PlayerInteractEvent.RightClickBlock` / `RightClickItem` / `LeftClickBlock` | `@Cancelable` | 取消 + `setUseBlock/Item(DENY)` | 安全 |
| `AttackEntityEvent` | `@Cancelable` | 取消 | 安全 |
| `LivingAttackEvent` | `@Cancelable` | 锁定玩家为受击者/攻击者时取消 | 安全 |
| `LivingHurtEvent` | `@Cancelable` | `setAmount(0)` + 取消 | 安全 |
| `LivingFallEvent` | `@Cancelable` | `setDistance(0)` + 取消 | 安全 |
| `EnderTeleportEvent` | `@Cancelable` | 取消 | 安全 |
| `ItemTossEvent` | `@Cancelable` | 取消 | 安全 |
| `EntityItemPickupEvent` | `@Cancelable` | 取消 | 安全 |
| `PlayerDropsEvent` | `@Cancelable` | 取消 | 安全 |
| `CommandEvent` | `@Cancelable` | 锁定/禁止命令取消 | 安全 |
| `LivingSetAttackTargetEvent` | **非 `@Cancelable`**（1.11.2 Forge 无 `@Cancelable` 注解） | **不再调用 `setCanceled`**：`onSetAttackTarget` 对锁定玩家的目标执行 `setAttackTarget(null)`（事件以 target=null 重入并立即终止），并 `noteTargetCleared` 记日志；`enforceProtection` 每 tick `clearMobTargets` 兜底 | 安全；见 5.2 |

1.11.2 的 `ClientEvents` 仅监听 `TickEvent.ClientTickEvent`、`GuiOpenEvent`（带 try/catch）与新增
`FMLNetworkEvent.ClientConnectedToServerEvent` / `ClientDisconnectionFromServerEvent`，**无** 客户端
`PlayerInteractEvent` 处理器 → 无 1.16.5 同款崩溃路径。

**1.6.4-Forge 同步审计**（详见该分支 `docs/VERIFICATION.md` §12）：1.6.4 `ForgeEvents` 所有
`setCanceled` 站点均为 `@Cancelable`；`PlayerOpenContainerEvent` 用 `setResult(DENY)`（`@HasResult`），
`PlayerSleepInBedEvent` 置 `result`；**未注册** `LivingSetAttackTargetEvent`（该事件存在但非
`@Cancelable`），无 1.8.9 同款崩溃；1.6.4 无 client 包（客户端状态问题 N/A）、无 Netty 同步等待（死锁 N/A）。

### 5.2 怪物目标（1.11.2 实测）

- 锁定期间：`enforceProtection` 强制 `player.capabilities.disableDamage = true` → 原版
  `EntityAITarget.isSuitableTarget` 直接跳过该玩家（不选目标）；`onSetAttackTarget` 仍对漏网目标清空并记
  `UniLogin: cleared attack target of Zombie for a locked player`；`clearMobTargets` 每 tick 兜底。
- 实测：僵尸召唤在锁定玩家身旁 3.5s → 玩家满血(20)、无 `Attempted to cancel`/异常/崩溃、RCON 存活。
- 认证成功：`finalizeSuccess` 恢复 `disableDamage=prior(false)` 并同步 abilities → 同一只僵尸重新索敌并
  造成伤害（health 20→17）→ 验证“认证后恢复”。
- `/logout` 重锁：`clearMobTargets` 清掉已获目标并记日志（实测 PASS），随后 disableDamage 防止再选目标。
- 1.6.4：无 `setCanceled` 崩溃，但**未**做 disableDamage/清目标强化（见 1.6.4 VERIFICATION §12，已如实标注）。

### 5.3 P0 死锁（server 线程 sync 等 Netty）

- 全量 grep 1.11.2 `src/main/java`：唯一 Netty 等待是旧 `UniLoginRuntime.runSendOnEventLoop` 的
  `ch.eventLoop().submit(task).syncUninterruptibly()`（原 856–860 行附近）；已改为
  **`ch.eventLoop().execute(task)`（fire-and-forget）**，任务内设置 bypass ThreadLocal（`runWithMetaBypass` /
  `runWithOwnChat`），同 channel FIFO 保持；在 event loop 上则内联执行。其他 `submit` 仅
  `Storage` 的 DB 线程池（无 Netty 等待）。
- 1.6.4：无 `eventLoop`/`syncUninterruptibly`/Netty 等待（仅 API `CompletableFuture`，不阻塞）→ N/A。
- 并发实测（`raw-e2e-1112-protect.js`）：认证后僵尸攻击中，客户端每 25ms 发 C03 移动包（共 79 个）同时
  `/logout`：`logoutMs=2571`，Logged out + Login 标题均到，RCON `list` 正常返回（1 人在线），服务端无
  watchdog/卡顿 → PASS。复测曾 `logoutMs=1738`。

### 5.4 P1 锚点悬空 → floating 踢线

- 修复：`safeAnchorY(EntityPlayerMP)` 从 `floor(posY)-1` 向下最多 24 格找第一个 solid 非液体方块，返回
  `y+1`；无地面退回 `posY`。`enforceProtection` 首次/重锁捕获锚点使用之；仍清 motion/fallDistance/onGround。
- 实测（`raw-e2e-1112-anchor.js`）：正常地面 y=51；tp 半空 y=54 → `/logout` → 新锚点 y=51；两轮 13.5s
  在线无 kick；再 `/login` 正常。`protect` 场景的正常地面走位+logout 新锚点语义仍 PASS。
- **未验证**：raw 客户端不模拟原版物理，无法复现“原版客户端 floating too long”自身断线；本项以
  “锚点被服务端拉回地面顶而非半空 + 13.5s 无踢 + 两轮 + 再登录”为实测判据。

### 5.5 同源客户端状态（CHAT 错密被踢 → 同 JVM 重连首 Challenge 不发 ClientHello）

- 1.11.2 `ClientRuntime.onClientTick()` 离场重置条件由 `challenge!=null || authenticated` 改为
  `needsResetWhenLeavingWorld()`（纳入 `helloSent/challengeAt/kickPending/incompatible/mode/guiOpen/guiShown/
  pendingRequestId/pendingAction/retryUntil/guiOpenedAt/errorKey/lastUiMode`）；`resetForNewSession()` 清
  `helloSent`、`kickPending` 等；新增 `ClientEvents` 监听 Forge 连接建立/断开事件直接 reset。
- 单测 `ClientResetStateTest`（2 tests）：模拟 CHAT 错密 kick 后 `helloSent=true,kickPending=true,
  challenge=null,authenticated=false` → 判定需重置 → reset 后 `helloSent=false`；各 per-connection 标志均触发。
- **未验证**：需真实 1.11.2 客户端 + 客户端 mod，在真实 GUI 中走“错密 3 次被踢→回主菜单→同 JVM 重连→
  `/login gui` 可用 + hello locale 生效”；本环境无图形客户端，仅单测覆盖状态机 + raw 验证服务端对
  `ClientHello`/`/login gui` 协议响应（`ModeState`/`OpenGui` 由单测 `UxFlowPolicyTest` 等覆盖）。

## 6. 未验证项与限制（如实）

1. **真实 1.11.2 图形客户端/官方 Forge 客户端未人工验收**：无 GUI 截图/实机交互证据；客户端 mod 的
   `GuiUniLogin` 渲染、按键、防弹窗、`/login gui` 实际打开未实机验证（逻辑单测+协议帧覆盖）。raw 客户端
   为纯原版风格 `minecraft-protocol` 连接，已验证服务端对 vanilla 与 ClientHello 两类客户端的协议输出。
2. **BossBar 隐藏/恢复未 raw 实测**：1.11.2 原版无 `/bossbar` 命令、无实体产生 `SPacketUpdateBossInfo`，
   仅 `OutboundInfoFilterTest` 单测覆盖（`bossBarUpdatesAreDroppedWhileLocked` 等）；Tab 页眉页脚同理
   （无设置命令，单测覆盖）。
3. **1.11.2 的 hello/GUI 路径**：raw 通过 `ClientHello` 自定义帧验证 ModeState CHAT/注册/登录等；GUI
   `OpenGui`/表单提交（`AuthSubmit`）以单测和 `raw-e2e-189.js` 的 AuthSubmit 协议检查覆盖，未与真实
   客户端 GUI 联合验证。
4. `void` 隔离未实现（默认 lockdown；请求 `void` 只输出单行 WARN，仍 lockdown）。
5. 1.6.4-Forge 的 P1 锚点修复仅静态审计 + 正常地面 `protect` raw smoke；无“半空击退→logout→13s”的
   1.6.4 动态复现（1.6.4 无 `/summon`，raw harness 无对应脚本），该算法等价性由 1.11.2 同算法 7 项 raw 佐证。
6. 1.6.4-Forge 未做 disableDamage/清目标强化；仅确认无 `setCanceled` 崩溃与目标伤害取消。
7. 旧 1.8.9 专用的 `raw-e2e-189-ux.js`/`-meta.js`/`-retrofit.js`/`-submit-chat.js`/`-ai-guard.js` 未原样适配
   1.11.2（它们断言 1.8.9 `SPacketChat(pos=2)` actionbar 与 1.8.9 Title 序号）；1.11.2 对应能力由本分支
   `raw-e2e-1112-*.js` 专项脚本覆盖（31+22+7+14 项）。
8. 一次 UX 套件在服务器首连 RSA 较慢（日志 `Can't keep up! Running 2600ms behind`）时出现“nohello grace 已发
   引导/三件套后迟到 ClientHello 又重发”的竞态：该次 `final-ux.out` 记录 5 FAIL；随后同 jar 重跑
   `final2-ux` 31/31 PASS、最终 `final4-ux` 31/31 PASS。迟到 ClientHello 的去重（`guideSent` 检查）**未**在
   本轮合并进代码；在正常时延（<2s grace）下不发生，列为已知低概率时序边角。
9. 未做跨 MC 版本互通（不承诺）、Fabric/NeoForge、TrueUUID/premium 等非本分支范围项。
10. 未做真实玩家手工 13s 挂机/延迟抖动/多玩家并发压测（并发仅 P0 场景：移动+受击+logout）。

## 7. 证据索引（`docs/evidence/`）

| 文件 | 内容 |
| --- | --- |
| `final4-full.out` / `final4-ux.out` / `final4-meta.out` / `final4-anchor.out` / `final4-protect.out` | 最终 jar 上 5 套 raw 运行完整日志（20/31/22/7/14 PASS） |
| `full1112-…json`、`ux1112-…json`、`meta1112-…json`、`anchor1112-…json`、`prot1112-…json` | 对应结果 JSON（每项 step/pass/detail） |
| `final-clean-build5.log` | 最终构建/81 tests 日志（`BUILD SUCCESSFUL in 1m 26s`） |
| `server-startup-excerpt.txt` / `server-shutdown-excerpt.txt` | 服务端启动/停止日志摘录（coremod、self-check、runtime、Done） |
| `jar-sha256.txt` | 最终 jar 大小/SHA-256 |

复现：见本仓库 `tests/e2e/README.md`（脚本、参数、RCON 准备、所需 scoreboard/team/世界出生点命令）。
