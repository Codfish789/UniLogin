# REPORT — 真实 1.20.6-Forge 客户端验证（task-157）

- 日期：2026-12-26（Asia/Shanghai）
- 分支/worktree：`1.20.6-Forge`（`D:\Project\UniLogin-worktrees\1.20.6-Forge`）
- **当前最终代码/构建**：HEAD **`482698cd19cff7f985fd6c1e79565003d5247e9a`**（`fix(client,protocol): fix real Forge client channel handshake and proactive AuthResult acceptance (task-157)`）；`gradlew build --no-daemon` → 56s，**52/52 tests（15 类）**；jar **`UniLogin-1.0.0-1.20.6-Forge.jar`，21,585,387 B，SHA-256 `0de8d8067f174734e7ec7b79e39412302428fff69fd29bd45ef0907f2756ca30`**。
- 旧 task-143 候选（HEAD `945d5c7`/`8caed49`，jar `f25bdf4e…`，49 tests）**作废**：真实 Forge 客户端在 Channel 握手阶段即被断开（见 §2）。`f25bdf4e` 的 raw 229/229 仍为真实记录（raw 无 Forge channel 握手）。
- 环境：Windows 11；JDK 21.0.12.1；Forge **50.1.51**（官方 MDK/Gradle **8.12.1**、FG `[6.0.24,6.2)`）；真实 `runClient` 客户端 + 本机 dedicated server 127.0.0.1:25864 / RCON 25866（`online-mode=false`，new/fresh world，默认 config `void/title/10s/60s`）；最终 jar 为 scratch 修复服务端验证后、与 final 提交一致的同 jar。

## 1. 结论

**通过（真实 Forge 50.1.51 客户端，6 场景 93/93 检查 PASS）**；过程中发现并修复两处**仅真实 Forge 客户端暴露**的 P0（raw 766 无 Forge 通道握手/不走 Java parser，229 全过不会发现）：

1. **P0-1 ChannelBuilder 顺序** → Forge client/server channel 握手互拒，进不了 Play（`mismatched mod channel list`）。
2. **P0-2 proactive AuthResult 解析过度校验** → chat `/register` 成功后客户端 `ClientState` 卡 `CHAT_MODE/authPending=true/locked=true`（服务端已认证回 overworld，但客户端本地移动锁不释放、W 不动）。

修复 + 真实客户端全部 93 检查通过；修复后新 jar 的 raw 766 全套重跑：****229/229 PASS****。

## 2. 两处 P0 修复

### 2.1 P0-1 — `ChannelBuilder.optional().networkProtocolVersion(...)` 顺序

**现象**（task-143 旧 jar f25bdf4e + Forge 50.1.51 runClient）：客户端启动成功、登录配置阶段：
```
[Netty Client IO #0/ERROR] [NetworkRegistry/NETREGISTRY]: Channels [unilogin:auth] rejected their server side version number
[Netty Client IO #0/ERROR] [ForgePacketHandler/FORGE_PACKET_HANDLER]: Terminating connection with server, mismatched channel list
[Render thread/WARN] [ClientCommonPacketListenerImpl/]: Client disconnected with reason: Connection closed - mismatched mod channel list
```
未进入 Play、无 Challenge/hello/GUI；服务端日志 `ServerConfigurationPacketListenerImpl ... lost connection: Disconnected`。raw 客户端无 Forge 通道协商 → 229 全过未发现。

**根因**：`forge/Network.java` `Network.register()`：
```java
ChannelBuilder.named(CHANNEL_ID).optional().networkProtocolVersion(Protocol.VERSION).eventNetworkChannel();
```
Forge 50 的 `ChannelBuilder.optional()` = `optionalServer()` + `optionalClient()`；二者在调用时用**当时**的 `networkProtocolVersion`（默认 0）生成并缓存 `acceptedVersions = exact(0).or(ACCEPT_VANILLA).or(ACCEPT_MISSING)`（javap `ChannelBuilder.optional/getClientAcceptedVersions` 确认）。随后 `.networkProtocolVersion(1)` 仅改 advertised=1，accepted 仍 exact(0) → 双方都 advertised=1 但只接受 0，互拒。仅修 client 时旧 server 报对称错误 `rejected their client side version number`。

**修复（一行顺序）**：
```java
ChannelBuilder.named(CHANNEL_ID).networkProtocolVersion(Protocol.VERSION).optional().eventNetworkChannel();
```
**影响**：lead 全仓扫描确认 1.20.2/1.20.4/1.20.6/1.21.1/26.4.1-Forge 同构（1.20.1-Forge/NeoForge 旧 SimpleChannel 不受影响）。本分支已修；其他分支由 lead 调度 owner 同修（1.20.2/1.21.1 → impl-1211-neoforge task-184；1.20.4 → impl-1204-forge；26.4.1 → impl-1212-forge）。

### 2.2 P0-2 — `ProtocolCodec.parseAuthResult` 拒绝契约 §3.4 proactive chat-OK

**现象**（P0-1 修后）：客户端可进 void，title/actionbar 正常、9 键 maxDev=0.00、look、RCON tp 正常；chat `/register` 后：
- 服务端日志：`void isolation: Forge157C returned to minecraft:overworld ... SURVIVAL`；客户端实际收到 `[UniLogin] Registration successful...`、HUD 清空、回原位；**但** `ClientState.phase=CHAT_MODE, authPending=true, locked=true`；`MovementInputUpdateEvent` 持续清 input，W 2s 位移 **0.000**（`forwardImpulse=0.0`）。
- 客户端诊断：S2C type=4（AuthResult）len=32 `checkHeader=OK` 已到达，但 `onAuthResult` 未执行 → `ProtocolCodec.parseAuthResult` 抛异常被 `onServerFrame` catch 吞掉。

**根因**：chat 命令/auto-login 成功时 server 发契约 §3.4 的 **proactive OK**：`action=0, requestId=0, code=0(OK), remaining=0xFF, authMethod=1..4`。旧 `parseAuthResult`：
```java
if (code == ResultCode.OK) {
  ...
  } else if (action != ACTION_LOGIN && action != ACTION_REGISTER) {
      throw malformed("OK with authMethod requires login/register action");
  }
```
→ 抛 `ProtocolFormatException`。raw 766 用 Node parser，未覆盖该 Java parser 路径；真实 Forge 客户端首次暴露（与 1.13.2-Forge task-175 同源）。

**修复**：
- `ProtocolCodec.parseAuthResult`：放行 `requestId==0 && action==0` 的 OK+authMethod 1..4；request-based GUI 仍要求 `action=LOGIN/REGISTER`；其它非法形状仍拒（`action0+rid!=0+method1`、`OK method0 action0`、`OK remaining!=0xFF`、`non-OK method!=0`、`action>2`、`method>4`）。
- `ClientViewPolicy.authResultAccepted(action, requestId, code, authMethod, pendingId)`（proactive OK 或 requestId 匹配 pendingId；非零 rid 仍须 parser 保证 LOGIN/REGISTER）并在 `ClientState.onAuthResult` 使用。
- 新增 `ChatAuthResultAcceptanceTest`（3 tests）：proactive OK method 1..4 parse→`authResultAccepted` true→`interactionLocked(false,true,...)`=false；request-based 匹配 pendingId / 不匹配拒绝；非法形状抛 `ProtocolFormatException`。
- 真客户端验证：修复后 `client-main`：`phase=AUTHENTICATED, authPending=false, helloSent=false, locked=false`，W 30 tick **moved=6.216**（`forwardImpulse=1.0`）；`/logout`→`/login` REAUTH 及错密 2→1→DisconnectedScreen 正常。

## 3. Harness（仅 scratch，不入产品）

- scratch：`D:\Project\UniLogin-scratch\impl-1206-forge\clientprobe\`；`worktree\` = 1.20.6-Forge 源码拷贝 + test-only `e2e/harness/ForgeAutoClient.java`（`@Mod.EventBusSubscriber(value=Dist.CLIENT)`；不修改产品源码；产品 worktree 只含两处产品修复）。
- **Forge 50 dev runClient 适配（仅 scratch build.gradle/资源，不属于产品）**：
  - `sourceSets.main.output.resourcesDir = $buildDir/classes/java/main`（Forge 50 runClient 只把 `resourcesDir` 当 dev mod 文件；不合并会 `constructed 0 mods: [], but had 1 mods specified: [unilogin]`）。
  - 在 scratch `src/main/resources/META-INF/MANIFEST.MF` 写 `MixinConfigs: unilogin.mixins.json`（dev 目录无 jar manifest → 否则 `MinecraftMixin` `MixinTargetAlreadyLoadedException`；生产 shadowJar manifest 已有该属性，server 端同 jar 路径已验证）。
  - `configurations.all { exclude group: 'commons-logging', module: 'commons-logging' }`（Forge 50 runClient module path 上重复 `commons-logging` 导致 `ResolutionException: Modules org.apache.commons.logging and commons.logging export package ...`）+ `jvmArgs '-DignoreList=commons-logging-1.1.3.jar'`。
  - `runs.client args '--username', (findProperty('clientUser') ?: 'DevPlayer')`；`--no-daemon`；`--args=--quickPlayMultiplayer 127.0.0.1:25864 --width W --height H`。
  - 这些都不改产品；**生产 jar + 正式启动器**的真实客户端加载未单独跑（见 §6）。
- Harness：quickPlay 自动进服；真实 `KeyMapping.setDown` 9 项按键；`setYRot/setXRot` 模拟 look；`Screenshot.grab` 真实 framebuffer 截图；反射读 `ClientState`/`Gui`/`ChatComponent`/`BossHealthOverlay`/Scoreboard 真实客户端状态；RCON（`clientprobe\rconstdin.js`，stdin 传 JSON 防 Windows 引号丢失）做 `/tp` 与 team/objective/bossbar 建态。
- 运行：`run-forge-client.ps1 -Scenario <s> -User <u> -W -H -Lang -Tag -Preferred CHAT`；`run-client-suite2.ps1` / `run-client-suite3.ps1` 批量 + 进程中断重试。每次 runClient 约 50–70s（真实客户端启动 + 场景）。
- 截图：`clientprobe\screenshots\preview14b-1.20.6-Forge-f25bdf4e\`（保留 lead 要求的目录名）；副本 `D:\Project\UniLogin-scratch\client-e2e\screenshots\preview14b-1.20.6-Forge-f25bdf4e\` 与 `docs/evidence/client/screenshots/`。**01 截图是在 title 到达但 terrain 仍 loading 时抓的（Load terrain 画面）；02 起为真实渲染画面**（见 §4 截图说明）。

## 4. 真实客户端结果（93/93 PASS）

| 场景 | 用户/配置 | 结果 | 要点 |
| --- | --- | --- | --- |
| **client-main** | Forge157N, 1280×720, CHAT | **44/44** | void=unilogin:void/SPECTATOR/nonAir17=0/entities=1/worldPlayers=1/tab 仅自己；title `[ Register ]` 彩色（10 色）+ subtitle `/register <password> <confirm>` + actionbar `Time left: 59s · Attempts left: 3`；**9 键 maxDev 全 0.00**（W 2s / S,A,D 1s / SPACE 1.5s / SHIFT 1s / W+SPACE 1.75s / W+SPACE+SPRINT 1.5s / W+SPACE+SHIFT 1.5s）；look yaw 65.0/pitch -22.0 保持、dev 0.00；RCON tp 10 90 10 回锚 dev=0.0000；/register → overworld SURVIVAL at RCON return anchor (2.50,65.00,6.50)；HUD 清空；1 条 `Registration successful.`；W 30 tick **moved=6.216**（AUTHENTICATED/locked=false）；/logout → void `[ Login ]`（7 色）/`/login <password>`/Attempts 3 + 单条 `Logged out. [Window login]`；logout 后 W 2s **maxDev=0.00**；错密1→Attempts2（303ms），错密2→Attempts1（296ms），错密3→**DisconnectedScreen `Connection Lost`**（558ms，KICK25）。 |
| **client-zh** | Forge157Zh2, 854×480, zh_cn | **12/12** | window 854×480 / logical 427×240；`[ 注册 ]` 彩色（4 色；短标题较英文少）+ `/register <密码> <确认密码>` + `剩余时间：60 秒 · 剩余次数：3`；三件套宽度 ≤427-8；约 3s 内逐秒递减；截图 `client-zh-02-zh-after-countdown.png`（`01` 为切屏前天空）。 |
| **client-late** | Forge157Late2, en_us→zh_cn in-game | **8/8** | 初始 en_us `[ Register ]`；发送 `ServerboundClientInformationPacket(language=zh_cn)` → **74ms** 内 title/subtitle/actionbar 全切 zh；倒计时 60→58 不重置；仍 void SPECTATOR；截图 `client-late-01-late-zh-refreshed-void.png`。 |
| **client-gui** | Forge157Gui2, CHAT→`/login gui` | **4/4** | register→logout→void Login；`/login gui` 打开真实 `UniLoginScreen`（标题 Login、密码框+眼睛、Time left/Attempts left、Login/Switch to chat commands/Disconnect）；title/subtitle/actionbar 清空、titleTime=0；仍 void SPECTATOR；截图 `client-gui-01-login-gui-void-cleared.png`。 |
| **client-meta** | Forge157Meta3, 单客户端 A | **15/15** | RCON 建 `t157team`(A)+`t157obj`(sidebar, score A=7)+`t157bar`(Task157 Bar, viewers @a)：locked 时 sidebar=null/bossBars=0/team=null；/register 后 sidebar=t157obj/**bossBars=1**/team=t157team；/logout 后全清；/login 后恢复；截图 4 张。单 A 在线（B 未上线）；A/B 双人服务端行为由 raw97 10/10 覆盖。 |
| **client-lockdown** | Forge157Lock2, 显式 lockdown | **10/10** | overworld SURVIVAL（非 void）、nonAir17=2312、title `[ Register ]` colors=10、subtitle/actionbar 正常；W 2s **maxDev=0.00**；/register 后 HUD 清空、1 条成功行、overworld 可动 **moved=6.216**；截图 3 张。 |
| **合计** | | **93/93** | 6 场景；真实 Forge 50.1.51 客户端；最终 jar 0de8d806 |

**截图说明**：`client-main-01-default-void-register.png` / `client-zh-01...` / 其他 `-01` 捕获时客户端刚收到 title/actionbar 而 terrain 仍显示 `Loading terrain...`（harness 条件满足即抓帧）；**`client-main-02-default-void-frozen-after-inputs.png`** 清晰显示真实 void 天空 + 彩色 `[ Register ]` / `/register <password> <confirm>` / `Time left: 47s · Attempts left: 3`（还有原版移动提示 toast）；`client-zh-02`、`client-main-05/06/11`、`client-gui-01`、`client-meta-01..04`、`client-lockdown-01..03`、`client-late-01` 均为真实渲染画面。已查看确认：main-02、zh-02、gui-01 内容正确。

## 5. raw 766 回归（新 jar `0de8d806…`，fresh world，`final3`）

- **最终修复 jar（0de8d806…）在 fresh world 上重跑 raw 766 全套 17 套件：229/229 PASS**（与 task-143 旧 jar 的 229/229 完全一致；`final3`）：
  raw69 28/28、raw69-zh 27/27、raw73 16/16、raw76 17/17、raw81 16/16、raw82 8/8、raw97 10/10、raw-anchor-void 5/5、raw38-chat 13/13、raw0 4/4、
  raw89-lockdown 9/9、raw-anchor-lockdown 4/4、monster 11/11、full 23/23、command main 26/26、fail3 8/8、timeout 4/4。
- 证据：`docs/evidence/*.json` 全部已替换为 final3 结果；`final-run.log`（final3 runner 输出）、`server-console-final.log`（新 jar 专服日志）、`build-task157-fix.log`（`gradlew build --no-daemon`，56s，52 tests）。scratch `impl-1206-forge\final3\` 为原始结果。
- 运行：final3 runner 按客户端验证端口 25864/25866 传参（raw 脚本本身与端口无关），fresh world（删除 world/config/unilogin/logs 后重启），最终配置恢复 `void/title/10/60/mob=true`。
- 未出现 CHECK_FAIL；raw97 在 fresh world（含 A/B 双人 meta）10/10，证明两处客户端修复不影响服务端协议/元数据路径（client/server channel 顺序与 Java parser 均只在真实 Forge 客户端路径生效）。

## 6. 未验证 / 限制

- **GUI 控件逐一点击**：`/login gui` 验证了真实 GUI 屏出现、布局可见、HUD 清空；没有点击文本框/眼睛/Login 按钮（真实 GUI 提交流程本轮未走；Fabric 真客户端已另测同类 UI；本分支仅源码/单测级）。
- **交互锁 mixin 的攻击/挖掘/放置/使用物品**：`MinecraftMixin` + `MultiPlayerGameModeMixin` 随真实客户端加载并通过 mixin 阶段（同源 1.20.2/1.21.1 行为），但本轮场景只实测了**移动冻结**（9 键 maxDev=0.00）；攻击/破坏/放置的本地锁未在真实客户端逐项触发。
- **双人真实客户端**：meta 为单客户端 A 在线（A 的 team/sidebar/bossbar 状态）；B 在线时的 Tab/他人渲染/另一玩家视角未测（B 在线 meta 由 raw97 服务端 10/10）。
- **真实键鼠**：harness 用 `KeyMapping.setDown` 与 `setYRot/setXRot` 注入（等价于真实 keymap 状态/look 值，但不是 OS 级 Raw Input 事件）；物理键盘、鼠标加速度、其它键位未测。
- **生产 jar 正式启动器**：真客户端跑的是 ForgeGradle `runClient`（源码 class dir + dev manifest 补丁）；没有用官方启动器/第三方启动器加载 shadowJar。shadowJar manifest `MixinConfigs` 与 server 端同 jar 使用已验证；dev 环境对 manifest 的依赖已单独处理。
- **其它 locale/分辨率/窗口缩放**：en_us 1280×720、zh_cn 854×480 与迟到 zh；其余 8 语种、其它分辨率/窗口大小未真机测（i18n/raw 已覆盖）。
- 原有未验项（跨加载器、TrueUUID/online-mode/MySQL/MariaDB/PostgreSQL/代理、真实高延迟/多玩家并发、非平坦世界 anchor、怪物类型/第三方 mob 等）沿用 VERIFICATION §6。
- 测试中 main/zh/late 等个别尝试曾因**外部进程被中断**（exit -1，无 harness 结果）未计入；已通过重试得到完整结果（`client-*-harness.log` 为最终成功 run）。非产品失败。

## 7. 证据

- `D:\Project\UniLogin-worktrees\1.20.6-Forge\docs\evidence\client\`：`client-{main,zh,late,gui,meta,lockdown}-harness.log`、`client-*-client-latest.log`、`screenshots/client-*.png`（23→22 张，已剔除旧失败 late-timeout 截图）、`REPORT-1.20.6-Forge-client.md`。
- scratch：`D:\Project\UniLogin-scratch\impl-1206-forge\clientprobe\`（`worktree\`、`logs\`、`screenshots\preview14b-1.20.6-Forge-f25bdf4e\`、`run-forge-client.ps1`、`run-client-suite2.ps1`、`run-client-suite3.ps1`、`rconstdin.js`）；`D:\Project\UniLogin-scratch\client-e2e\screenshots\preview14b-1.20.6-Forge-f25bdf4e\` 副本；`client-e2e\REPORT-1.20.6-Forge-client.md` 副本。
- 产品：`1.20.6-Forge` 提交 `482698c`；`docs/VERIFICATION.md` §9；`docs/evidence/final-jar.sha256.txt`、raw `final3` 结果 JSON、`final3-runner.log`、`clientprobe-server-rawfinal-console.log`（在 scratch；证据副本更新见 VERIFICATION §9.5）。
- 服务端/清理：`impl-1206-forge\server`（0de8d806）在 raw final3 完成后停止；端口 25864/25866 已释放；clientprobe 无残留 Java/脚本进程。
