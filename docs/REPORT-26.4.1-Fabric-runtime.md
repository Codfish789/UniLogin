# 26.4.1-Fabric 运行期验证报告（task-152）

- 分支：`26.4.1-Fabric`，HEAD `6e0ed8c`，jar `build/libs/UniLogin-1.0.0-26.4.1-Fabric.jar` = `82EE73F525FF61A0CAD8A178F2BB731351866E61A3D8CFAA98FEE4A99B656A35`（21,724,113 B；83 tests）。
- 日期：2026-12-26（Asia/Shanghai）。作者/提交者：Codfish789 <codfish@codfish.top>。
- 全部证据在 `D:\Project\UniLogin-scratch\runtime-2641\evidence\`（AutoClient、client latest.log、server.log、config、audit、runclient 日志）；测试 harness（AutoClient）仅存在于 scratch `runtime-2641\client`，未提交到产品分支。
- **重要结论：真实 dev 客户端已跑通默认 void / SPECTATOR / title+subtitle+actionbar / 冻结 maxDev=0.00 / look 保持 / 错密 3→2→1 与踢出 / `/logout` 重锁 / 同 JVM 重连；但 `/register` 成功返回主世界后客户端停留在 `LevelLoadingScreen`（“Loading terrain”）≥13s，认证后移动正对照 `maxDev=0.000` 失败。** 该缺陷导致“认证后回原位可动”未通过，见 §4。

## 1. 环境

| 项 | 值 |
| --- | --- |
| 服务端 | 真 Java 25.0.4.1 + Fabric Loader 0.20.1 + Fabric API 0.170.1+26.4.1 + UniLogin jar `82EE73F5…`（mods 只有 UniLogin + 必需的 Fabric API；`online-mode=false`）；端口 **25944** / RCON **25946**（25934/25936 被其它任务进程占用，按任务“自选端口”改用）；fresh world/config；`pause-when-empty-seconds=0`, `white-list=false` |
| 客户端 | **真实 Minecraft 26.4.1 dev client**：Loom 1.20.2 `runClient`（KnotClient，JDK 25，Vulkan/SDL 窗口 854×480，`--username Auto2641`）；源码 = 本分支 worktree 的 scratch 拷贝 + test-only `e2e/harness/AutoClient`（`fabric.mod.json` client entrypoint 加入；产品 jar 未改） |
| 网络/资产 | 26.4.1 资产索引 `26.4.1-36.json` 由 Loom 缓存；客户端成功加载 vanilla 资源包与全部 Fabric API 模块（44 mods 含 unilogin 1.0.0） |
| CUA | `cua.getCapabilities()` 可用，但 `cua.getApp(java.exe)` 返回 `APP_APPROVAL_UNAVAILABLE`（子代理无法请求批准）→ **无 GUI 截图**；所有断言来自真实客户端进程内 HUD 字段反射 + `ClientAuthState` 反射 + 服务端日志 |
| AutoClient | `ClientTickEvents.END_CLIENT_TICK` 驱动：`ConnectScreen.startConnecting(...)`（quickPlay 参数在 dev 客户端未自动连接；改用 API 连接）→ 反射读取 `Hud.title/subtitle/overlayMessageString`、`ClientAuthState.*`、玩家坐标/维度/gamemode/Screen → 用 `options.keyUp/keyJump.setDown(true)` 强制按键 → `ClientPacketListener.sendCommand(...)` 发命令 → 日志 `[AUTO]` |

## 2. Dedicated 服运行期（PASS）

`runtime-2641/server`（fresh）启动日志：`[UniLogin] Fabric 26.4.1 bootstrap`、`hooks registered`、
`initialized … storage=SQLITE (ready)`、`Done (2.697s)`、`RCON running on 127.0.0.1:25946`、
`Saving chunks … unilogin:void`、`[UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void`；
日志无 `ERROR`/`Exception`/mixin apply failed。生成的 `config/unilogin/config.json`：
`"isolationMode": "void"`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`authTimeoutSeconds=60`。
（`unilogin:void` 仍仅来自 jar 内 datapack JSON，无 Java 维度注册。）
RCON（端口 25946）：`whitelist off` 等可用；停服 `stop` → 四维度保存 → `EXITCODE=0`。

## 3. 真实 dev 客户端结果（AutoClient，`autoclient-run2.log`）

| # | 检查 | 结果 | 证据（`[AUTO]` / server log） |
| --- | --- | --- | --- |
| 1 | 客户端 mod 加载 / 无 mixin 注入失败 | **PASS** | client latest.log：`[UniLogin] Fabric 26.4.1 bootstrap`、`hooks registered`、`client GUI initialized`；无 mixin 报错；`Minecraft 26.4.1` 正常启动到屏 |
| 2 | 自动连接 + 进入默认 void | **PASS** | `t=113 JOINED`；`t=128 pre-switch dim=unilogin:void gm=SPECTATOR spect=true … hello=true locked=true`；server：`void isolation: Auto2641 -> unilogin:void at (-457215.5,100.0,292352.5) [return minecraft:overworld (6.5,73.0,4.5) gamemode=SURVIVAL]` |
| 3 | void 中 title / subtitle / actionbar | **PASS（文本断言；未截图）** | `void_hud: title=[[ Register ]] subtitle=[/register <password> <confirm>] actionbar=[Time left: 59s · Attempts left: 3]`（`·` 为 U+00B7；终端的 `路` 是 PowerShell 按 GBK 显示 UTF-8 的假象） |
| 4 | **本地移动锁：W+SPACE 50 ticks maxDev≈0** | **PASS** | `FREEZE_RESULT heldW+SPACE 50ticks maxDev=0.00000`；10/20/30/40/50 tick 采样均 `dev=0.00000 y=100.000`（原点 -457215.5,100,292352.5 不变）→ 26.4.1 `LocalPlayerInputMixin`（`aiStep` HEAD + AFTER `ClientInput.tick()` + TAIL）实测生效 |
| 5 | look 保持（旋转不被回锚重置） | **PASS** | `look_set yaw 0.0->35.0 pitch 0.0->-10.0` → 20 ticks 后 `LOOK_RESULT yaw=35.0 … delta 0.00 pitch=-10.0 delta 0.00`；玩家仍在 void 固定点、SPECTATOR |
| 6 | `/register` 生效 + 返回主世界状态 | **PASS（状态）** | `t=228 register_send`；client chat：`[UniLogin] Registration successful. You are now logged in.`；`REGISTERED dim=minecraft:overworld gm=SURVIVAL spect=false auth=true locked=false`；server：`returned to minecraft:overworld at (6.5,73.0,4.5) gamemode=SURVIVAL` + `authenticated (action=2, method=PASSWORD)`；audit `REGISTER` |
| 7 | **认证后正对照可移动（40 ticks W）** | **FAIL** | `post_auth_wait screen=LevelLoadingScreen dim=minecraft:overworld` 持续 260 ticks（~13s）→ `positive_skipped`；`POSITIVE_RESULT heldW 40ticks maxDev=0.000 pos=6.50,73.00,4.50`，客户端始终停在 **LevelLoadingScreen**（`screen=LevelLoadingScreen`，不渲染世界、不接受移动）→ 见 §4 |
| 8 | `/logout` 重锁回 void | **PASS** | `t=541 logout_send` → `t=545 RELOGGED_VOID dim=unilogin:void gm=SPECTATOR spect=true … locked=true`；client chat `[UniLogin] Logged out. [Window login]`；server `void isolation: Auto2641 -> unilogin:void at (-457215.5,100.0,292352.5)`；audit `LOGOUT` |
| 9 | 重锁后 title/actionbar 重显 | **PASS（文本）** | `relock_hud: title=[[ Login ]] subtitle=[/login <password>] actionbar=[Time left: 59s · Attempts left: 3]` |
| 10 | 错密 3→2→1（真实 `remainingAttempts` + HUD 刷新） | **PASS** | `after_wrong_1 attempts=2 … actionbar=[Time left: 57s · Attempts left: 2]`；`after_wrong_2 attempts=1 … actionbar=[Time left: 56s · Attempts left: 1]`；累计 3 次 |
| 11 | 第 3 次错密被踢（KICK25 + disconnect） | **PASS** | `after_wrong_3 … screen=DisconnectedScreen`；`AFTER_3_WRONG … screenTitle=[Connection Lost]`；server：`Auto2641 lost connection: Too many failed password attempts. Connection closed.`；client latest.log：`Client disconnected with reason: Too many failed password attempts. Connection closed.` |
| 12 | 同 JVM 重连 + 新 hello | **PASS** | `t=671 connect attempt #2` → `t=679 RECONNECTED_VOID dim=unilogin:void gm=SPECTATOR … hello=true auth=false locked=true`；25 ticks 后 `reconnect_settled … mode=2 … attempts=3 secs=59 locked=true`、`title=[[ Login ]] subtitle=[/login <password>] actionbar=[Time left: 59s · Attempts left: 3]`；server：`Auto2641 logged in with entity id 249 … void isolation: Auto2641 -> unilogin:void` |
| 13 | 未测（本轮） | — | `/login gui` 清屏、`display=chat`/`interval=0`、超时踢、显式 lockdown 回归、双客户端、GUI 画面截图（CUA 不可用）、“控制台/消息颜色”视觉；`register` 时 chat 有两行 `Not registered…`（初始 guide + 切换 chat 后的 guide，见 §4.2） |

## 4. 发现

### 4.1 P0/P1 缺陷：认证后从 void 返回主世界，客户端停在 `LevelLoadingScreen`

- 现象（真实 26.4.1 dev 客户端，两次独立运行一致）：`/register` 成功后客户端状态立即变为
  `dim=minecraft:overworld gm=SURVIVAL spect=false auth=true locked=false`，收到绿色成功聊天，
  但 `Minecraft.gui.screen()` 一直是 **`LevelLoadingScreen`**（“Loading terrain”），持续 260 ticks
  （13s）以上仍未消失；`W` 40 ticks 位移 `maxDev=0.000`（正对照失败）。客户端在此期间仍能收到聊天
  与 HUD 消息，`/logout` 后重新进入 void 时加载屏立刻消失（`screen=null`），说明 void 方向的
  chunk/加载流程正常，只有 **void → overworld** 方向卡在加载屏。
- 服务端日志确认返回动作已执行：`[UniLogin] void isolation: Auto2641 returned to minecraft:overworld at
  (6.5,73.0,4.5) gamemode=SURVIVAL` + `authenticated (action=2, method=PASSWORD)`；玩家数据也回到
  overworld（后续 audit/重连位置为原锚点）。因此问题在 **客户端加载完成信号 / overworld chunk 下发**，
  而不是回传坐标或状态本身。
- 推测原因（待修，未在本次时间盒内修复）：`ProtectionManager.restoreFromVoid` 在 26.4.1 用
  `player.setGameMode(SURVIVAL)` + `player.teleportTo(back, x,y,z, Set.of(), yaw,pitch,true)`。
  与进入 void（`setGameMode(SPECTATOR)` + `teleportTo(void,…)`）不同，`ServerPlayer.teleportTo(ServerLevel,…)`
  在 26.4.1 可能不完整地重启跨维度 chunk 跟踪/客户端 “player loaded” 握手（26.4.1 有
  `ServerboundPlayerLoadedPacket`/`handleAcceptPlayerLoad` 与 chunk batch 流程）；或客户端在返回
  overworld 时需要的某个包被本分支的 filter/allowlist 丢弃（认证后 state 已 AUTHENTICATED，两个
  filter 函数都应返回 false，需打点确认）。下一步：对照 1.21.1/1.20.1 的 `restoreFromVoid` 调用差异，
  比较 26.4.1 `teleport(TeleportTransition)` vs `teleportTo`，在 26.4.1 真实客户端上 A/B
  （例如管理员 `/execute in minecraft:overworld run tp …` 对 void 玩家是否也卡加载屏）。
- 影响：默认 `isolationMode=void` 下玩家注册/登录成功后很可能卡在 “Loading terrain”（无法正常游玩），
  属于**发布阻断级缺陷**；本轮**未修复、未验证修复**，`/register` 后“回原位可动”维持 **FAIL/UNVERIFIED**。

### 4.2 次要观察

- 切换聊天后客户端聊天出现两条 `[UniLogin] Not registered. Use /register <password> <confirm>`（初始
  宽限/事件 + 切换 CHAT 重新 guide，26.4.1 探测序列中观察到两条；是否属于标准允许的“首次 guide”需
  对照 1.21.1 实机行为确认）。
- 首次连接曾返回 `You are not white-listed on this server!`（当时 `server.properties white-list=false`；
  RCON `whitelist off` 后正常），非 UniLogin 逻辑，原因未深究。
- 断开后 HUD 的旧 actionbar 文本仍驻留在客户端（`overlayMessageString` 保留最后值），属客户端显示
  残留（已断开），不作为缺陷。

## 5. 未验证 / 未做

- `/login gui` 在 void 中打开 GUI 并成功后返回、GUI 画面（CUA APP_APPROVAL_UNAVAILABLE 无截图）。
- `display=chat`、`interval=0`、超时踢、显式 `lockdown` 回归、双客户端隔离（只测单客户端）。
- 认证后正对照移动（**FAIL**，见 §4.1）；修复后必须复测 `maxDev > 0.5`。
- 修复尝试（本轮仅定位，未修改产品代码 → jar SHA 仍 `82EE73F5…`、HEAD 仍 `6e0ed8c`，本报告+VERIFICATION 更新另行 commit）。

## 6. 复现

1. 准备 scratch server（`runtime-2641\server`：Fabric Loader 0.20.1 + Fabric API 0.170.1 + 本 jar；
   `online-mode=false`，端口 25944/RCON 25946，fresh world/config，`white-list=false`，
   `pause-when-empty-seconds=0`）；`run-server.cmd`（JDK 25）。
2. 复制本分支为 scratch client（`runtime-2641\client`），加入 test-only `e2e/harness/AutoClient.java`、
   在 `fabric.mod.json` client entrypoints 加 `e2e.harness.AutoClient`，`build.gradle` 追加
   `tasks.matching { it.name == 'runClient' }.configureEach { args('--username','Auto2641','--width','854','--height','480') }`；
   `gradlew runClient`（JDK 25，Loom 1.20.2；直连代理覆盖 `-Dhttps.proxyHost=…`）。
3. AutoClient 首次 tick 后等待可交互，调用 `ConnectScreen.startConnecting(new TitleScreen(), …)` 连接
   `127.0.0.1:25944`（quickPlay CLI 在本环境未自动触发），然后按 §3 顺序断言并写入
   `runtime-2641\autoclient.log`；结束后 `Minecraft.stop()`。
4. 结果：`evidence/autoclient-run2.log`、`client-latest-run2.log`、`server-run2.log`、
   `config-run2.json`、`audit-run2.log`、`runclient-run2.log`。


---

## 7. task-160 修复（2026-12-26）：§4.1 的 P0 已修复并真客户端复测通过

- **根因（双层）**：① 26.4.1 `ServerPlayer.teleport` 不再触发 `ServerChunkCache.move`，回到 overworld 时客户端在 LevelLoadingScreen 不发移动包 → chunk tracking 没启动；② 真正阻断点：join 时首批 `ChunkBatchStart/ChunkFinished/LevelChunkWithLight` 被 task-76 pre-void outbound filter 丢弃 → 客户端从未发 `ServerboundChunkBatchReceivedPacket` ack → `PlayerChunkSender.unacknowledgedBatches(1) == maxUnacknowledgedBatches(1)` 永久不降 → `sendNextChunks` 永远提前返回（`PlayerChunkSender` 只在收到首个 ack 后把 max 提到 10）。反射 `LevelLoadTracker.clientState` 实测停在 `WaitingForPlayerChunk`；30 s 后客户端才 `Timed out while waiting for the client to load chunks, letting the player into the world anyway`。void 正常是因为 `WaitingForPlayerChunk.isReady()` 对 SPECTATOR 立即 true。
- **修复（仅 `ProtectionManager.java`，+70/-1）**：`restoreFromVoid(s, player, boolean resumeChunkTracking)`；仅 `onUnlock`（认证成功，含 admin force-login）传 `true`，`disconnect()`/`onPreDisconnectRestore`/`onRelock`/rescue 仍 `false`（不改断开/踢出/重锁语义，线程守卫沿用既有 `!isSameThread → server.execute`）；仅 `moved && player.level() == back && !isolationVoidDisconnecting` 时：先 `resetSuppressedChunkBatchFlow`（反射 `chunkSender.unacknowledgedBatches=0`、`batchQuota=1.0`，不清 pending），再 `back.getChunkSource().move(player)`；全 try/catch，best-effort。
- **真客户端复测（最终 jar，`clean build` 27s，83 tests，SHA `B984F41628ED9EB6D0A27152761C14A13C23783F2DAB4FCC5FBF5FF2EB5E2FE5`，21,724,814 B）**：`/register` → 28 ticks（~1.4 s）后 `screen=null`（`loaded=35`），W 40 ticks `maxDev=8.035`（修复前 ≥260 ticks/30 s 超时、maxDev=0）；`/logout`→void 6 ticks；错密 3→2→1、第 3 次 DisconnectedScreen；同 JVM 重连；`/login` 正确密码 → 15 ticks `screen=null` → W 40 ticks `maxDev=10.656`；再 `/logout` → void；`/login gui` → LoginScreen → `submit=true` → `GUI_LOGIN_OK mode=1` → W 40 ticks `maxDev=10.875`；冻结仍 `0.00000`、look delta 0.00、HUD/actionbar/attempts 不回归；server.log 0 ERROR/Exception。证据：`runtime-2641\evidence\task-160\`；详见 VERIFICATION §13。
- **给 26.4.1-Forge/NeoForge**：单独加 `chunkSource.move` 不够——必须同时重置被 pre-void 过滤打死的 `PlayerChunkSender` 流控（unacknowledgedBatches/batchQuota），且只在 auth 成功路径调用（断开/踢出/logout 不 move）。
- 未变：纯 datapack `unilogin:void`、167 keys、83 tests、mixin 56/0。
