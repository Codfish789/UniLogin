# UniLogin 1.10.2-Forge 验证记录

> 最终交付物：`build/libs/UniLogin-1.0.0-1.10.2-Forge.jar` — **27,779,453 字节**，
> SHA-256 `37CB4E37620A36699BB1B3076BA9491F868BC741FAD3F5B0967C2492C27D5819`。
> 下列 raw E2E 均在**该最终 jar**（clean build 后）上重跑通过。验证时间：2026-12-26（CST）。

## 1. 环境与固定输入

| 项 | 值 |
| --- | --- |
| 工作树 | `D:\Project\UniLogin-worktrees\1.10.2-Forge`（orphan，无共享历史；由 1.11.2 完整实现文件级复制后做 1.10.2 适配，不 merge） |
| MC / Forge | 1.10.2 / Forge **12.18.0.2008**（官方 installer 安装到 scratch `impl-1102-forge\server1102`） |
| 工具链 | JDK 1.8.0_503；Gradle wrapper 4.9；ForgeGradle 2.2.5；MCP `snapshot_20161117` |
| 协议 | **210**；raw 客户端 = `minecraft-protocol@1.68.0`（`version:'1.10.2'`, `auth:'offline'`，纯原版握手） |
| 服务端端口 | 25793；RCON 25794（测试口令 `unilogin-smoke-1102`，仅 scratch） |
| server.properties | `difficulty=1`（默认 Easy）、`online-mode=false`、`spawn-monsters=true`、`spawn-protection=0`、`view-distance=4`、`level-name=world1102` |
| 配置 | `authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`（默认） |
| 证据目录 | `impl-1102-forge\evidence-final\`（与仓库 `docs/evidence/` 同步） |

## 2. 构建（已实测）

```powershell
cd D:\Project\UniLogin-worktrees\1.10.2-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'   # Gradle 4.9 + FG 2.2.5 必须 JDK 8
.\gradlew.bat clean build
```

- `BUILD SUCCESSFUL in 3m 30s`；日志 `final-clean-build.log`（仓库 `docs/evidence/final-build.txt`）。
- 测试：**13 suites / 81 tests / 0 failures / 0 errors**（JUnit XML 汇总；含 `ClientResetStateTest` 2 项、
  `OutboundInfoFilterTest`、`UxFlowPolicyTest`、`GuardReconnectProbeTest` 等）。
- 产物：27,779,453 B；SHA-256 `37CB4E37620A36699BB1B3076BA9491F868BC741FAD3F5B0967C2492C27D5819`。
  （1.10.2 工具链只需一次增量编译：`compileJava` 41s、`build` 26s；clean 全量 3m30s。）

## 3. Dedicated Server 启动（已实测，最终 jar）

- Forge 1.10.2-12.18.0.2008 加载 `unilogin` 1.0.0；`Done (20.175s)!`（本机首次 1.10.2 启动含区块/世界生成）。
- 日志确认：`[UniLogin] coremod: pre-login duplicate-session guard installed on
  net.minecraft.server.management.PlayerList`；`UniLogin network channel registered: unilogin:auth`；
  `UniLogin runtime API self-check passed (12 protection methods resolved)`（12 个 SRG 保护方法在 1.10.2
  全部解析通过，无降级）；`UniLogin runtime initialized (config keys valid, 0 invalid; authTimeout=60s,
  storage=SQLITE)`；`UniLogin storage initialized: type=SQLITE schemaVersion=1 (fresh database)`；
  别名 `/reg /ul /l /cp` 注册；纯原版握手 `Server side vanilla connection established`。
- 证据：`docs/evidence/server-startup-excerpt.txt`、`server-shutdown-excerpt.txt`。

## 4. 原始协议 E2E — 最终 jar **96/96 PASS**（协议 210）

运行：`NODE_PATH=...\cross-e2e\client\node_modules node tests/e2e/<script>.js --port=25793 --label=... --rconPort=25794 --rconPassword=...`
（`raw-e2e-189.js` 协议级基线仅改 `version:'1.10.2'`；`-1102-*` 为 1.10.2 专项）。

| 套件 | 检查 | 结果 | 要点 |
| --- | --- | --- | --- |
| `raw-e2e-189.js`（full） | 20 | **PASS** | 协议 210：Challenge 370B/ULGN/294B RSA/nonce/regex、ClientHello、AuthSubmit 注册登录错密重放、ModeState、Kick、命令 fallback |
| `raw-e2e-1102-ux.js` | **33** | **PASS** | `SPacketTitle` TITLE=0/SUB=1/TIMES=2/CLEAR=3 + `SPacketChat(type=2)` GAME_INFO actionbar：`Time left: 60s · Attempts left: 3` 每秒递减至 57；TITLE `[ Register ]` 多色粗体；纯命令 SUBTITLE；CLEAR(3)+空 actionbar 后静默；错密 3→2→1 即时、第 3 次先 CLEAR+空 bar 再踢；`/logout` 单行+Login 三件套；nohello 与 ClientHello 均收；迟到 `CPacketClientSettings` en→zh 即时刷新（`剩余时间：58 秒 · 剩余次数：3`）不重置 deadline；`display=chat` 单行、`interval=0` 仅引导；12s timeout；`/reg /ul /cp /l` 别名；**D2 重连**：错密 3 次被踢后同用户名重连发 `ClientHello(preferred GUI=1)` → `ModeState(UI_GUI)`+`OpenGui` → `AuthSubmit(LOGIN)` OK+成功行（服务端首 Challenge 即认新 hello，`/login gui` 路径可用） |
| `raw-e2e-1102-meta.js` | 22 | **PASS** | 锁定 Tab 仅自己 / 0 objectives / 0 teams / 0 scores / 空 display / header-footer 空；其他聊天、RCON say、join/leave、死亡隐藏；auth 恢复 PlayerList+Team+Scoreboard+display；`/logout` 主动清零+单行+Login 标题；再登录恢复；同名大小写重复登录在认证态与锁定态均被拒且旧会话存活；旧会话离开后正常重连 |
| `raw-e2e-1102-anchor.js` | 7 | **PASS** | **P1**：正常地面 y=50；`tp` 半空 y=53→立即 `/logout`→新锚点 y=50（非 53）；两轮各等 **13.5s** 在线无 kick；两轮后再 `/login` 成功；全程 kicks=0 |
| `raw-e2e-1102-protect.js` | 14 | **PASS** | 负坐标 worldspawn -300：锁定 C07/C08 丢弃+`SPacketBlockChange` 重同步、spectate 丢、+4 格拉回；**默认 difficulty=1** 下僵尸近身：锁定 3.5s 满血(20)、无 `Attempted to cancel`/崩溃；auth 后同僵尸重新造成伤害（health **17.5**）；`/logout` 清目标并记 `cleared attack target of Zombie for a locked player`；**P0 并发**：auth+C03 移动风暴(58 包)+僵尸攻击+`/logout`：`logoutMs=1837`、RCON 正常响应、无 watchdog；auth 后真实破坏负坐标方块（`testforblock air` 成功）；走位后 logout 新锚点≈新位置 |

## 5. 安全审计（2026-12-26 同源问题，1.10.2 实查）

### 5.1 `setCanceled(true)` ↔ Forge 1.10.2 注解（`javap -v` 实查 forgeBin 12.18.0.2008）

| 事件 | 1.10.2 注解实查 | 代码处理 | 结论 |
| --- | --- | --- | --- |
| `PlayerInteractEvent`（基类） | **无 `@Cancelable`**（1.10.2 与 1.11.2 不同！） | `onInteract`：`if (e.isCancelable()) setCanceled(true)`；基类实例跳过取消 | 不会 IllegalArgumentException；vanilla 服务端不触发裸基类 |
| `PlayerInteractEvent.RightClickBlock` / `RightClickItem` / `LeftClickBlock` | `@Cancelable` | 取消 + `setUseBlock/Item(DENY)` | 安全 |
| `PlayerInteractEvent.RightClickEmpty` / `LeftClickEmpty` | **无 `@Cancelable`**（客户端事件） | `locked()` 仅接受 `EntityPlayerMP`（客户端 `EntityPlayerSP` 直接返回）；即使被共同处理器见到也有 `isCancelable()` 守卫 | 不会 setCanceled，无客户端崩溃路径 |
| `ServerChatEvent` / `CommandEvent` | `@Cancelable` | 取消 | 安全 |
| `AttackEntityEvent` | `@Cancelable` | 取消 | 安全 |
| `LivingAttackEvent` / `LivingHurtEvent` / `LivingFallEvent` / `EnderTeleportEvent` | `@Cancelable` | `setAmount(0)`/`setDistance(0)` + 取消 | 安全 |
| `ItemTossEvent` / `EntityItemPickupEvent` / `PlayerDropsEvent` | `@Cancelable` | 取消 | 安全 |
| `BlockEvent.BreakEvent` | `@Cancelable` | （未在 ForgeEvents 注册；挖放由入站 C2S 守卫拦截） | 无风险 |
| `LivingSetAttackTargetEvent` | **无 `@Cancelable`** | **不调用 cancel**；`onSetAttackTarget` → `setAttackTarget(null)` + `noteTargetCleared`；`enforceProtection` 设 `capabilities.disableDamage=true`（`EntityAITarget.isSuitableTarget` 跳过），auth 恢复 false + `SPacketPlayerAbilities`，每 tick `clearMobTargets` 兜底 | 安全（实测见 §4） |
| `PlayerSleepInBedEvent` | **无 `@Cancelable`** | 1.10.2 分支无该处理器；`PlayerOpenContainerEvent` 在 1.10.2 Forge 不存在（未注册），运行时直接关闭 `openContainer` | 无风险 |

`ClientEvents` 仅 `ClientTickEvent`/`GuiOpenEvent`（try/catch）与新增 Forge 连接/断开事件，无客户端
`PlayerInteractEvent` 处理器。1.10.2 实测：锁定僵尸 3.5s 无伤害无崩；auth 后正常被伤害；`/logout` 清目标。

### 5.2 P0 死锁（server 线程 sync 等 Netty）

- 全量 grep `src/main/java`：唯一 Netty 等待 `UniLoginRuntime.runSendOnEventLoop` 的
  `submit(...).syncUninterruptibly()` 已改为 **`eventLoop().execute(task)` fire-and-forget**（bypass
  ThreadLocal 均在 task 内设置；同 channel FIFO；event loop 内则内联）。其他 `submit` 仅 Storage DB 线程池。
- 实测（`raw-e2e-1102-protect.js`）：auth + C03 移动风暴(每 25ms，共 58 包) + 僵尸攻击 + `/logout`：
  `logoutMs=1837`，Logged out + Login 标题到达，RCON `list` 正常（1 人在线），无卡顿/无 watchdog。

### 5.3 P1 锚点悬空

- `safeAnchorY(EntityPlayerMP)`：从 `floor(posY)-1` 向下最多 24 格找第一个 solid 非液体方块返回 `y+1`；
  无地面退回当前 Y；`enforceProtection` 捕获/重锁使用之，并清 motion/fallDistance/onGround。
- 实测（`raw-e2e-1102-anchor.js`）：y=50 地面；tp 到 y=53 后立即 `/logout` → 锚点 y=50；两轮 13.5s 在线
  无 kick；之后 `/login` 成功。`protect` 场景正常地面走位+logout 新锚点语义 PASS。
- **未验证**：raw 客户端不模拟物理，无法复现原版客户端 floating too long 自身踢线；以“锚点落地面顶 +
  13.5s 无踢 + 两轮 + 再登录”为判据。

### 5.4 客户端同 JVM 重连 reset（hello/locale/GUI）

- 1.10.2 复制了 1.11.2 的 `ClientRuntime.needsResetWhenLeavingWorld()`（含 `helloSent/kickPending/...`）、
  `resetForNewSession()`、`ClientEvents` 的 `FMLNetworkEvent.ClientConnectedToServerEvent` /
  `ClientDisconnectionFromServerEvent` reset；`ClientResetStateTest` 2 项通过。
- raw 服务端侧（UX D2）：错密 3 次被踢后同用户名新连接 + `ClientHello(preferred GUI)` → ModeState GUI+
  OpenGui+AuthSubmit OK+绿色成功行，证明新连接 `s.hello` 被正确重新接受、GUI 表单路径可用。
- **未验证**：真实 1.10.2 图形客户端 + 客户端 Mod 的同 JVM 重连实机交互（无图形客户端）。

## 6. 未验证项与限制（如实）

1. **真实 1.10.2 图形客户端/官方 Forge 客户端未人工验收**：无 GUI 截图/实机交互；`GuiUniLogin` 渲染、按键、
   防弹窗、`/login gui` 实开仅单测+协议帧（D2）覆盖。raw 为纯原版风格 `minecraft-protocol` 连接。
2. **BossBar / Tab 页眉页脚 raw 无法构造**：1.10.2 原版无 `/bossbar` 命令、无实体产生 `SPacketUpdateBossInfo`，
   Tab header 亦无命令设置；仅 `OutboundInfoFilterTest` 单测覆盖（含 `SPacketChat(type2)` 放行、BossBar 丢弃）。
3. `void` 未实现（默认 lockdown；显式 void 单行 WARN）。
4. 迟到 ClientHello 与 nohello grace 的极端慢启动重复标题竞态（见 1.11.2 VERIFICATION §6.8）沿用同源代码，
   未在 1.10.2 加去重；正常时延与最终 33/33 UX 运行均不触发。
5. 未做真实玩家手工 13s 挂机/延迟抖动/大规模并发；并发仅 P0 场景（移动+受击+logout）。
6. 跨 MC 版本不承诺互通；无 Fabric/NeoForge/1.11+ 原生 ACTIONBAR（本分支按 1.10.2 能力用 S02 GAME_INFO）。

## 7. 证据索引（`docs/evidence/`）

| 文件 | 内容 |
| --- | --- |
| `final-full.out` / `final-ux.out` / `final-meta.out` / `final-anchor.out` / `final-protect.out` | 最终 jar 5 套 raw 完整日志（20/33/22/7/14 PASS） |
| `full1102-…json`、`ux1102-…json`、`meta1102-…json`、`anchor1102-…json`、`prot1102-…json` | 结果 JSON（每 step name/pass/detail） |
| `final-build.txt` | 最终 clean build 日志（`BUILD SUCCESSFUL in 3m 30s`） |
| `server-startup-excerpt.txt` / `server-shutdown-excerpt.txt` | 服务端启动/停止日志摘录 |
| `jar-sha256.txt` | 最终 jar 大小/SHA-256 |

复现：见 `tests/e2e/README.md`（脚本、参数、RCON 准备、scoreboard/team/世界出生点/僵尸命令）。
