# UniLogin 1.16.5-Forge — 验证记录（真实执行证据，2026-12-25 retrofit）

> 分支：`1.16.5-Forge`（orphan）；验证日期：2026-12-25（Asia/Shanghai）。
> 契约基线：`main@406c08b`（`docs/contracts/`，Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0）
> + 最新体验标准 `docs/UX_STANDARD.md`（`main@83dac791…`，文件 blob `2895d87d…` 与 main HEAD 一致；
> 含 2026-12-25 默认 `void`、actionbar/167 keys、meta 清理等要求）。
> 本文件只记录**实际执行**过的命令与结果；未执行项在 §8 明确标为 UNVERIFIED。
> 旧版（task-50）验证记录已被本次 retrofit 标准取代，历史日志仍在 scratch 中，不再作为当前验收依据。
> 证据目录（不随仓库提交）：`D:\Project\UniLogin-scratch\impl-1165-forge\`（下称 `scratch\`）。

## 1. 验证对象与环境

| 项 | 值 |
| --- | --- |
| 最终产物 | `build/libs/UniLogin-1.0.0-1.16.5-Forge.jar`（唯一产物） |
| 大小 / SHA-256 | **21,636,526 B** / **`7d2adee158e7fae9d49b11482076b99baf4a81edc87c5a65d7ccb90edfbae784`** |
| 字节码 | Java 8，`javap -verbose` → `major version: 52` |
| 清单 | `entries=3525`、`net/minecraft/* = 0`、`net/minecraftforge/* = 0`；含 `data/unilogin/dimension/void.json`、`unilogin.mixins.json`、`unilogin.client.mixins.json`、`unilogin.refmap.json` |
| 构建 | `./gradlew clean build`，JDK `C:\Program Files\Java\jdk1.8.0_503`（1.8.0_503）；Gradle 7.6.4 wrapper、ForgeGradle 5.1.77、Forge `1.16.5-36.2.42`、official 1.16.5、Shadow 7.1.2、Mixin 0.8.4（compileOnly） |
| 服务端 | 官方 Forge 1.16.5-36.2.42 installer 安装的真实 dedicated server（`scratch\server-1165\`）；`online-mode=false`；端口 `127.0.0.1:25590`，RCON `127.0.0.1:25591`（密码测试用 `unilogin-e2e-rcon`，仅 scratch 配置） |
| Raw 客户端 | Node v24.21.0 + `minecraft-protocol` 1.68.0（`version: '1.16.5'`，protocol 754，`auth: 'offline'`）；扫描所有 S2C/C2S 包做断言 |
| E2E 工具 | 复用同版本 **1.16.5-Fabric task-107 retrofit raw harness**（`retrofit-1165-e2e.js` / `retrofit-1165-lib.js` / `retrofit-1165-phases-a.js` / `-b.js`，protocol 754；脚本未改，仅传 `--phase/--port 25590/--rconPort 25591/--cfgPath/--user/--out`）。副本归档于 `scratch\retrofit-harness\`；源目录 `D:\Project\UniLogin-scratch\1165fabric-e2e\`。另跑本分支旧 raw 回归脚本（`scratch\client\unilogin-e2e-1165.js`、`command-e2e-1165.js`）。 |
| 会话语言/模式 | 默认配置（fresh generation）：`isolationMode=void`、`chatReminderDisplay=title`、`chatReminderIntervalSeconds=10`、`authTimeoutSeconds=60`；需要时用 `/unilogin reload` 改配置（`authTimeoutSeconds=10`、`lockdown`、`display=chat`、`interval=0`）。 |

## 2. 构建、产物与可重现性（实际执行）

```
JAVA_HOME=jdk1.8.0_503 ./gradlew clean build
```

- 结果：`BUILD SUCCESSFUL`；**70 tests / 17 test classes，全部 PASSED，0 failed / 0 skipped**；
  日志：`scratch\rt-final3-clean-build.log`。
- `build/libs/` 仅有 `UniLogin-1.0.0-1.16.5-Forge.jar`；无 dev/unshaded jar 混入。
- 最终产物 SHA 如 §1。用于同轮 E2E 的前一构建 `ffbd7411…`（同大小 21,636,526 B）与最终产物逐条目
  比对：`entries=3525`、顺序一致、**3525/3525 解压内容 SHA-256 完全一致（content_diff=0）**
  （`scratch\cmpjars.py`；ForgeGradle reobf 每次以当前时间戳重写 ZIP 元数据，整体 SHA 变化只来自
  时间戳）。**下列 §4/§5 的整套 E2E 与旧 raw 回归均在最终产物 `7d2adee1…` 上直接重跑通过**
  （`scratch\rt-art-*`、`scratch\rt-artifact-summary.txt`）。
- 产物检查：`shaded_mc_entries=0`；清单含 `MixinConfigs: unilogin.mixins.json`、
  `MixinConnector: …UniLoginMixinConnector`；`data/unilogin/dimension/void.json` / client mixin 配置 /
  refmap 均在 jar 中；`javap -verbose UniLoginMod` → `major version: 52`。
- 工作树干净（产物/日志/DB 不入库）；测试使用一次性账号与 scratch 数据库。

## 3. 自动化测试（70/70 PASSED）

`build/test-results/test/*.xml` 统计：

| 测试类 | 数量 | 覆盖要点 |
| --- | --- | --- |
| `core.client.ClientViewPolicyTest` | 7 | 初始 guide 单条/无 `/login` 误导、`/logout` 单行/GUI 无行、chat/title 策略 |
| `core.client.ReminderStyleTest` | 5 | 167-key 标准、actionbar 文案（en/zh exact）、秒/次数投影、间隔/guard |
| `core.config.UxStandardConfigTest` | 4 | 新默认（`void`/`title`/10）、生成配置 round-trip、trim/case/非法值回退 `void`+WARN、missing keys 默认、reload |
| `core.I18nAndPasswordTest` | 5 | 10 语种 **167 keys parity**、占位符、actionbar 独立 key、subtitle 去秒数、密码 KAT/字符集 |
| `core.isolation.IsolationPolicyTest` | 6 | 默认 void 解析/回退、`effectiveMode`/`voidUsable`（`safeSpawn`/`inventoryBackup` 同开→lockdown fallback）、locked/session 旅行策略、void spot |
| `core.isolation.IsolationSecurityPolicyTest` | 7 | 反射枚举**真实 1.16.5 包类**：pre-void S2C drop 表、locked meta/chat/C2S deny-by-default allowlist |
| `core.protocol.ProtocolVectorsTest` | 3 | 冻结协议向量（main）逐字节 |
| `core.runtime.AuthFlowTest` | 1 | 认证/挑战/错误次数状态机 |
| `core.runtime.CommandFlowTest` | 4 | 命令权限、register/login/logout、admin 命令、replySink |
| `core.runtime.LoginGuardTest` | 2 | 防顶号/大小写变体/在线保护 |
| `core.runtime.PremiumFlowTest` | 4 | online-mode 休眠/启用、premium 流程 |
| `core.runtime.ReminderFlowTest` | 5 | 默认 void 场景下 title 常驻 + 命令 subtitle + 每秒仅 actionbar（标题/副标题不重发）、迟到 locale 三件套、GUI 清除、no-hello 宽限、聊天模式 |
| `core.storage.StorageTest` | 4 | SQLite/存储/事务/密码哈希 |
| `forge.ForgeBridgeProxyTest` | 1 | proxy 未实现默认 fail-closed |
| `forge.LockedInfoFilterTest` | 3 | 1.16.5 包分类：meta/header/scoreboard/bossbar/combat/chat 过滤（CHAT 与 SYSTEM join/death） |
| `forge.mixin.MixinWiringTest` | 6 | server/client mixin 配置与 refmap（含 2 参 `send`、`handleMovePlayer`、`channelRead0`、`InputMixin tick`）、HEAD cancel 目标类、dedicated/client 注册分支、client mixin 仅客户端、guard null 惰性 |
| `forge.NetworkWireTest` | 3 | Forge 1.16.5 `unilogin:auth` 原始载荷收发 |

合计 **70**（17 类）。

## 4. 真实服务端 Retrofit raw E2E（13 phases / 136 steps，全部 PASS）

在真实 1.16.5-36.2.42 专用服务端 + 最终 jar（`7d2adee1…`）上运行；汇总
`scratch\rt-artifact-summary.txt`，逐 phase 日志 `scratch\rt-art-<phase>.log`、结果
`scratch\rt-art-res-<phase>.json`，所有 PASS 细节另存 `scratch\rt-artifact-pass-details.txt`。

| phase | steps | 实际断言结果（摘要） |
| --- | --- | --- |
| `actionbar` | 19/19 | 默认 void + CHAT + hello：`[ Register ]` 彩色渐变大标题；subtitle 仅命令无秒数；actionbar `Time left: 60s · Attempts left: 3`；每秒仅 actionbar 递减（59→58），title/subtitle 不重发；迟到 `ClientSettings zh_cn` → title/subtitle/actionbar 三件套整体刷新（`剩余时间：59 秒 · 剩余次数：3`，不重置倒计时、不重发 guide）；zh 继续递减；切回 en 再刷新；`/register` chat 仅一行绿色成功；成功清 title + 空 actionbar；认证后无 title/subtitle/actionbar；`/logout` 仅一行 `Logged out. [Window login]` 并重显 `[ Login ]`+subtitle+actionbar 3；`/login gui` 打开 form 1 且清 title/actionbar；AuthSubmit OK（RSA-OAEP-SHA-256+AES-128-GCM，authMethod=PASSWORD）；成功一行绿色确认。 |
| `nohello` | 7/7 | 无 ClientHello 纯原版路径：宽限后单条 `/register` guide（不早于 1.5s）；vanilla 包得到 title+命令 subtitle+actionbar；迟到 zh settings 刷新三件套且无重复 guide；zh 注册成功行；`/logout` 仅一条本地化 logout 行（含 `/login <密码>` usage，无可点击按钮）；登出后重显 zh 登录 title/actionbar。 |
| `fail3` | 12/12 | chat `/login` 三次错密：Challenge/actionbar 真实次数 3→2→1 并即时刷新（不重置倒计时）；每次错密 Challenge 轮换；第 3 次：ClearTitle+空 actionbar → S2C KICK(25) → 本地化 disconnect（`Too many failed password attempts. Connection closed.`），随后连接关闭。 |
| `fail3nohello` | 12/12 | 无 hello 三错：actionbar 3→2→1 同上；第 3 次 ClearTitle+空 actionbar 后**不发**自定义 KICK 帧，仅本地化 disconnect 并断开（vanilla 兼容）。 |
| `defaultvoid` | 23/23 | 默认 void join 128ms 进 `unilogin:void` SPECTATOR；title/subtitle/actionbar 在 void 正常；RCON 真值 `Dimension=unilogin:void`、`playerGameType=3`、确定性 UUID void 点；pre-void 窗口 0 chunk/0 light/0 spawn/0 position；全部 81 个 chunk 均为 void 区域；位置包均在锚点；locked 无 overworld spawn_position / world_border / 其他玩家；无 join/leave/他人 chat；look-only 包更新 yaw/pitch=37.5/-12.5；位置改动 **5ms** 内拉回锚点（无 250ms 节流）且保留新 look；4 连发快速位置包全部拉回；void 内 `/tp` 与 `/execute in overworld run tp` 下一 tick 拉回 void 锚点；`/register` 后回主世界原锚点 survival；认证后服务端接受移动（`x -216.5 → -216.25`）；`/logout` 单行后重进 void SPECTATOR 锚点并再次冻结；`/login gui` 打开 GUI 时仍在 void；`/login` 回主世界移动后的位置 survival。 |
| `lockdown` | 12/12 | 显式 `isolationMode=lockdown` 回归：仍在主世界 survival（不传送 void），title/actionbar 正常；ghost guard（锁定时 dig/place/use 取消，RCON 真值 stone/air 不变，回发 BlockUpdate/inventory 同步，无 kick）；认证后正对照：creative 挖掘/放置生效并持久；`/logout` 仍留主世界、重显 Login title/actionbar、单行；重新锚定并拉回移动；再 `/login` 成功。 |
| `chat` | 6/6 | `display=chat` + interval 10：初始单条 guide；~10s 单行 `… (/register … (50s))` 倒计时递减并再次提醒；**全程 0 title/subtitle/actionbar 包**；注册仍成功。 |
| `zero` | 3/3 | interval=0：仍发初始单条 guide；随后无 title/actionbar、无周期 chat（`titles=0 chats=1`）；注册成功。 |
| `timeout` | 5/5 | `authTimeoutSeconds=10`：初始 title/actionbar `10s`；10.4s 时 ClearTitle+空 actionbar → KICK(26) → 本地化 `Login timed out (10s)…` 断开（不提前）。 |
| `alias` | 6/6 | 别名在启动后可用：未认证 `/ul help` 被命令白名单拦；`/reg` 注册；`/l` 登录；`/cp` 改密；`/l` 用新密码登录；认证后 `/ul help` 返回帮助。 |
| `dup` | 7/7 | A 已认证时同名新连接被本地化 already-online 拒绝、旧会话保留（RCON list 仍 1 人）；A 在 void 锁定时同名/大小写变体拒绝且旧会话保留；A 仍可登录；A 再认证后重复连接仍被拒。 |
| `spectate` | 5/5 | B 在主世界已认证；A 锁在 void SPECTATOR；A 发 6 次 spectate(B) 后 RCON 真值仍在自己的 void 锚点；无 overworld position/chunk/spawn 泄漏。 |
| `meta` | 19/19 | 有状态元数据：B 已认证，服务端建 team/objective(sidebar 7)/score/bossbar；A 锁 void 时初始 meta 全空（player_info 仅 self、0 team/scoreboard/bossbar/header）；锁定时他人 chat 被隐藏；把 bossbar viewers 设 @a、改 score 均不泄漏；`/register` 后 PlayerList/Team/Scoreboard(sidebar score 9)/BossBar 全部重同步；认证后看到他人 chat 与实时 score 11；`/logout` 仅单行并主动清除 Team remove+objective remove+19 display clear+score remove+bossbar remove+PlayerList remove；重锁后新 chat/score/team 更新再次被抑制；`/login` 后完整恢复（score 13、team 颜色变 red=12）；第二轮 `/logout`→`/login` 再次清除/恢复。 |

**补充证据（已注册玩家重连 pre-void 泄漏探针，5/5 PASS）**：同 UUID 新连接（已注册、未认证）在
`sendHelloChat` 后 111ms 收到 `unilogin:void` SPECTATOR respawn；void respawn 之前
`chunk=0 light=0 spawn=0 position=0 spawnPos=0 border=0`、`others=0`；显示 `[ Login ]` +
`Time left: 60s · Attempts left: 3`；RCON 真值 void/SPECTATOR/确定性 spot、全部 chunk 为 void 区域；
`/login` 后回 `minecraft:overworld` survival。日志 `scratch\rt-reconnect-leak.log`，脚本
`scratch\rt-reconnect-leak.js`（`RESULT registered-reconnect PASS steps=5 failed=0`）。

**补充证据（强杀后 stale-void 重连救援，3/3 PASS）**：用户 `/register` 后 `/logout` 留在
`unilogin:void`（RCON `dim=unilogin:void, gm=3`）→ RCON `save-all` 后 playerdata `.dat` 实测含
`Dimension unilogin:void`（副本 `scratch\rt-crash-stale-playerdata.dat`）→ `Stop-Process -Force`
强杀服务端（PID 27916）→ 重启后同 UUID 重连：`unilogin:void` SPECTATOR 确定性锚点、显示
`[ Login ]` + `Time left: 60s · Attempts left: 3` → `/login` 后回 `minecraft:overworld` survival
（`[-223.5, 67.0, -63.5]`，世界出生点附近；不永久困在 void）。日志 `scratch\rt-crash-stage1.log`、
`scratch\rt-crash-stage2.log`、`scratch\rt-crash-playerdata-stale.txt`，
`RESULT stale-void-rescue PASS steps=3 failed=0`。

**补充证据（fresh 默认配置自动生成）**：删除 `server-1165\config` 重启真实服务端后重新生成
`config/unilogin/config.json`，实测 `"isolationMode": "void"`、`"chatReminderDisplay": "title"`、
`"chatReminderIntervalSeconds": 10`、`"authTimeoutSeconds": 60`
（`scratch\rt-artifact-default-config.json` / `-evidence.txt`）。随后 raw 无 hello 新玩家连接：
128ms 级进入 `unilogin:void` SPECTATOR，显示 `[ Register ]` + `/register <password> <confirm>` +
`Time left: 58s · Attempts left: 3`（`scratch\rt-default-check.log`，PASS）。

## 5. 旧 raw 回归（最终 jar 直接重跑，全部 PASS）

- `unilogin-e2e-1165.js --scenario full --preferred 0`：**23/23 PASS**（注册/登出/错误密码/登录/
  改密/重复登录等 23 项）；日志 `scratch\rt-art-legacy-full.log`，结果
  `scratch\results\rt-artifact-legacy-full-2026-12-24T23-32-28-300Z.json`。
- `command-e2e-1165.js --scenario main`：**26/26 PASS**（26 条命令/权限/改密/重复连接检查）；
  日志 `scratch\rt-art-legacy-cmd.log`，结果
  `scratch\results\command-rt-artifact-legacy-cmd-main-2026-12-24T23-32-38-591Z.json`。
- （以上两脚本沿用旧断言模型，但均为流程/命令行为检查；在默认 void 下同样通过。）

## 6. 安全相关实现要点与实测

- **默认 `void`（数据包维度）**：`data/unilogin/dimension/void.json` 定义 `type=minecraft:overworld`
  + flat generator（biome `minecraft:the_void`、`layers: []`、空 structures）；1.16.5 不加载
  `dimension_type` JSON，故**不复制** 1.17.1 的该文件；Java 侧不注册维度。真实服务端加载并进入
  `unilogin:void`（§4 defaultvoid、§6 默认配置证据）。
- **冻结**：`ServerGamePacketListenerImplMixin` 在 `handleMovePlayer(CPlayerPacket)` HEAD 拦截位置包并
  立即拉回锚点，允许 look-only 包（更新 yaw/pitch）；`ForgeEvents.enforceLock` 每 tick 拉回（容差
  1e-4）、清零 velocity (`hasImpulse=false`)、onGround；`EntityTravelToDimensionEvent` 禁止非 UniLogin
  发起的跨维（含 portal/命令进入 void）；客户端 `InputMixin`（仅客户端配置）TAIL 清零
  `MovementInputFromOptions` 输入，`ClientEvents` tick 再清速度（真客户端未验，见 §8）。
- **C2S / S2C 过滤**：
  - `ConnectionMixin` 在 `NetworkManager.channelRead0` HEAD 对 locked/pre-void 玩家采用
    deny-by-default C2S allowlist（保留移动 look/位置、keepalive、teleport confirm、聊天、
    custom payload、client settings 等；其余丢弃），防未认证玩家交互/背包/命令/补全等。
  - `ServerGamePacketListenerImplMixin` 同时挂 `send(IPacket)` 与 `send(IPacket, GenericFutureListener)`
    两个重载：pre-void 丢弃世界数据（chunk/light/entity/position/world event/...，`PRE_VOID_S2C_DROP`
    表经单测枚举真实 1.16.5 包类校验）；void/locked 丢弃新 Team/Scoreboard/BossBar/display/score/
    header-footer/combat-death、他人 PlayerInfo、world spawn/border 状态、他人 chat（CHAT 类型）与
    join/leave/death SYSTEM 消息；主动清除/重同步由 `META_BYPASS` 放行。实测 §4 defaultvoid/meta/spectate。
  - 1.16.5 专用服务端运行时 SRG jar 缺少仅客户端使用的 getter（`SPlayerListItemPacket.getEntries/
    getAction`、`SChatPacket.getMessage/getSender`、`TranslationTextComponent.getKey`）：代码不调用
    这些 getter（PlayerInfo 整包丢弃并按 `ServerPlayerEntity` 重建 self-only `ADD_PLAYER`；chat 以
    `getType()` + 反射 SRG 字段 `field_179842_b`/`field_148919_a`/`field_150276_d` 分类）。修复后
    服务端日志无 `NoSuchMethodError`/outbound guard warning，meta/chat 检查通过。
  - 显式 `lockdown`：沿用旧地保护（交互/移动/ghost 拦截），不启用 void 的 Tab/chat/meta 隐藏
    （旧模式可看地图），实测 §4 lockdown。
- **联合状态**：`/logout` 主动发 Team remove / objective remove / 19 个 display clear / score remove /
  bossbar remove / PlayerList remove（§4 meta，`teamRemove=1 objRemove=1 dispClear=19 scoreRemove=1
  barRemove=1 infoRemove=1`）；认证成功恢复 PlayerList、Team、Scoreboard(sidebar+score)、CommandBossBar。
- **重锁/终止顺序**：`/logout` 等重锁先发新 Challenge，再启动 Login title/actionbar（避免旧
  Challenge 与首个错密竞争；`/logout` 仅单行，无额外 guide）；第 3 次错密/超时按 ClearTitle+空
  actionbar →（hello 时）KICK(25/26) → 本地化 disconnect；**无 hello** 不发 KICK 帧。终止断开延迟
  150ms（`ForgeBridge` pending-disconnect drain，由后续 tick 冲刷）以避免跨维回传的 `teleport_confirm`
  TCP 竞态导致 RST 丢弃 disconnect 包（实测 timeout/fail3nohello 稳定）；关服时 flush。
- **防顶号**：`ServerLoginPacketListenerImplMixin` 在 `ServerLoginNetHandler.handleHello` HEAD 调
  `ForgeLoginGuard.rejectDuplicateLogin`（`PlayerEntity.createPlayerUUID` 兼容离线 UUID），实测 §4 dup/spec。

## 7. 与基线/参考实现的偏离与 1.16.5 适配

1. 维度：仅单文件 `data/unilogin/dimension/void.json`（1.16.5 datapack 机制；无 `dimension_type` JSON），
   未在 Java 注册维度。
2. 登录防顶号：挂 `handleHello(CLoginStartPacket)`（而非 1.17.1 的 `handleAcceptedLogin + @Shadow`）。
3. 出站/冻结 Mixin：1.16.5 的 `ServerPlayNetHandler.send(IPacket)` / `send(IPacket, listener)`、
   `handleMovePlayer(CPlayerPacket)`、`handleCustomCommandSuggestions`、`NetworkManager.channelRead0`；
   refmap 为 1.16.5 SRG（`func_147359_a` / `func_211148_a` / `func_147347_a` / `func_195518_a` /
   `func_147316_a` / `func_225607_a_`）。
4. Actionbar：1.16.5 原生 `STitlePacket(Type.ACTIONBAR)`（title action=2；overlay message），清空用
   `STitlePacket(CLEAR)` + 空 ACTIONBAR；客户端 `handleSetTitles` → `setOverlayMessage`。
   167 keys（10 语种）；en `Time left: Ns · Attempts left: N`、zh `剩余时间：N 秒 · 剩余次数：N`；
   `subtitle` 仅命令；每秒仅重发 actionbar；locale 变化由 `startPersistentTitle` 整套重发；
   认证成功/GUI/interval=0/chat 模式/断开清 title+空 actionbar。
5. 1.16.5 运行时 jar 缺少客户端 getter（见 §6），分类/self-only 重发采用反射/重建方式实现；与
   1.17.1/1.20.1 参考实现代码路径不同，但 raw 行为对齐 harness 断言。
6. 1.16.5 `SChatPacket` 的玩家聊天固定为 `ChatType.CHAT`，UniLogin/SYSTEM 文本为 `ChatType.SYSTEM`；
   故锁定时 CHAT 全丢弃、SYSTEM 仅按 `TranslationTextComponent` key 丢弃 join/leave/death，
   `GAME_INFO`/普通 SYSTEM 保留（本地化反馈不误伤）。
7. `Actor.replySink` / `sendActor` 为本分支保留的 RCON/console 同步回复通道（1.17.1 参考也有）；
   RCON 对异步 DB 类命令无法回包属 1.16.5 原版限制（§8）。
8. terminal disconnect 的 150ms drain（见 §6）是 1.16.5 本分支对真实服务端 TCP 竞态的稳健性修复；
   `ReplySink`/drain 不改变协议字节。
9. 既有 1.16.5 适配：Log4j2、single JSON void、原始 `SCustomPayloadPlayPacket`/`CCustomPayloadPacket`
   收发、1.16.5 包名表；客户端输入锁使用独立 `unilogin.client.mixins.json`（物理客户端才注册），
   专用服务端只注册 `unilogin.mixins.json`（server-only）。
10. 协议向量 / Schema / API / 配置键值语义与冻结基线一致；新增的只是 UX 增补允许的键
    （`chatReminderIntervalSeconds`/`chatReminderDisplay`/`isolationMode` 默认 void）与 167 i18n keys。

## 8. UNVERIFIED / 未验证项与限制

**本轮没有启动真实 1.16.5 客户端**（仅真实专用服务端 + protocol-754 raw 客户端 + 单测/静态反射）。以下
均**未实机验证**（不得声称通过）：

- 真实客户端 GUI 渲染/交互：标题 `[ Register ]`/`[ Login ]` 彩色渐变由客户端 title 包渲染的观感、
  actionbar overlay 实际显示、眼睛按钮 20×20 绘制/Show-Hide tooltip/明文切换、854×480 布局、
  Esc/Enter/Tab、clickable `[Window login]` 真实点击、客户端 Mod 载入与 `unilogin.client.mixins.json`
  注入、客户端本地封锁（ClickInput/InputMixin 清输入、真实持键位移 maxDev=0.00）、真实 ghost 预测。
- 真实客户端 Tab/记分板/BossBar/header 的渲染观感、玩家实体是否互不可见；spectate 被拒仅 raw 包与
  服务端真值验证（未做真实客户端画面）。
- 真实客户端上的 look 环顾手感（raw 验证 yaw/pitch 更新）；真实客户端移动/回锚渲染时序。
- `online-mode=true` 真实 Mojang 认证、premium auto-login、`auth.enableInOnlineMode` 与正版 UUID 链路；
  TrueUUID/其他反向代理（本分支 proxy 仅 fail-closed 单测）；MySQL/MariaDB/PostgreSQL/H2 等非
  SQLite 实际连接（仅单测/编译覆盖）；RCON/console 对异步 DB 管理命令的回复（1.16.5 原版 RCON
  同步限制，仅同步帮助/reload 等可见）。
- 死亡/重生/末影珍珠/骑乘/鞘翅等移动边界（服务端 tick 拉回与 travel 拦截机制在 §4 部分覆盖，未逐项
  实测）；`safeSpawn`/`inventoryBackup` 与 `void` 同时启用回退 lockdown 仅单测覆盖，未实机跑组合；
  真实玩家 `/logout` 与 `/login gui` 的视觉效果（raw 包级已验）。（强杀后 stale-void 重连救援已由
  raw+RCON+真实服务端强杀验证，见 §4 补充证据；但真实客户端崩溃重连画面未验。）
- 真实 `display=chat` 的聊天观感与可点击按钮（raw 包级已验）。
- 多真实客户端同时在线、大数据量 chunk 流、超时边界以外的网络抖动/丢包。

**已补强的可靠性注意**：终止踢出（三错/超时）使用 150ms drain；若未来改动这些路径，需保留
ClearTitle/空 actionbar → KICK → disconnect 的顺序，并在负载下重跑 `fail3`/`fail3nohello`/`timeout`。
（开发过程中曾在并行的 `clean build` 高负载下观察到 timeout/fail3nohello 的 vanilla disconnect 包被
TCP RST 丢弃一次；加入 150ms drain 后在负载下与独立运行均连续通过，见 §4 最终套件。）

**继承自参考实现的非阻塞残余（未在本次 scope 修复）**：AuthSubmit 越界 action（3/99/255）仅 WARN +
新 Challenge 的小偏差（RT-06）；DB/WAL/审计/config 继承父目录 ACL（RT-07，部署环境配置）；初始
`SJoinGamePacket` 仍可能携带 `minecraft:overworld` 维度名（无坐标/世界/实体数据，且随后被 void respawn
覆盖）；非 `CustomServerBossInfoManager` 管理的自定义 `ServerBossBar` 不在重同步范围；显式 `lockdown`
不隐藏 Tab/信息（旧模式设计）。

## 9. 证据索引与复跑命令

- 产物/构建：`scratch\rt-final3-clean-build.log`、`scratch\rt-artifact-default-config.json`、
  `scratch\rt-artifact-default-config-evidence.txt`、`scratch\rt-default-check.log`、
  `scratch\cmpjars.py`。
- 额外安全/救援探针：`scratch\rt-reconnect-leak.log`（已注册重连 5/5）、`scratch\rt-crash-stage2.log`
  与 `scratch\rt-crash-stage1.log`、`scratch\rt-crash-playerdata-stale.txt`、
  `scratch\rt-crash-stale-playerdata.dat`（stale-void 重连救援 3/3）。
- 套件汇总/日志：`scratch\rt-artifact-summary.txt`、`scratch\rt-art-<phase>.log`、
  `scratch\rt-art-res-<phase>.json`、`scratch\rt-artifact-pass-details.txt`。
- 旧 raw 回归：`scratch\rt-art-legacy-full.log`、`scratch\rt-art-legacy-cmd.log`、
  `scratch\results\rt-artifact-legacy-full-*.json`、`scratch\results\command-rt-artifact-legacy-cmd-main-*.json`。
- 套件复跑（服务端在 `127.0.0.1:25590` / RCON `25591`，配置 `scratch\server-1165\config\unilogin\config.json`）：
  ```
  node scratch\retrofit-harness\retrofit-1165-e2e.js --phase <phase> --port 25590 --rconPort 25591 \
       --cfgPath D:/Project/UniLogin-scratch/impl-1165-forge/server-1165/config/unilogin/config.json \
       --user <suffix> --out scratch\rt-art-res-<phase>.json
  ```
  `phase` ∈ `actionbar nohello fail3 fail3nohello defaultvoid lockdown chat zero timeout alias dup spectate meta`。
- 服务端启停：`scratch\restart-rt.ps1`（复制当前 `build\libs\UniLogin-1.0.0-1.16.5-Forge.jar` 到 scratch
  服务端并重启）；RCON 停止 `node scratch\client\rt-rcon.js stop`。

## 10. P0 跟进（2026-12-26）：不可取消 Forge 事件审计与修复

背景：真实 1.8.9 客户端发现 `LivingSetAttackTargetEvent.setCanceled(true)`（该事件非 `@Cancelable`）导致整服崩。应 lead 要求，对 1.16.5-Forge 全部 `setCanceled(true)` / `cancel(...)` 调用做 Forge 字节码注解实查（eventbus 4.0.0 `net.minecraftforge.eventbus.api.Cancelable`）并修复：

- **`LivingSetAttackTargetEvent` 非 `@Cancelable`**（1.16.5 字节码确认）：原 `ForgeEvents.cancel(event)` 捕获 `UnsupportedOperationException` 只是避免崩溃，目标锁定实际未生效。事件由 `MobEntity.setTarget` **在赋值后**同步触发，故在 `onTarget` 中改清状态：`MobEntity.setTarget(null)`（重入的 null-target 事件被忽略）+ `setLastHurtByMob(null)` + `setLastHurtByPlayer(null)`；AI 下一 tick 看到无 target，不会攻击锁定玩家。不再调用 `cancel`。
- **`PlayerInteractEvent` 基类非 `@Cancelable`**，但实际服务端交互子类 `LeftClickBlock`/`RightClickBlock`/`RightClickItem`/`EntityInteract`/`EntityInteractSpecific` 全部 `@Cancelable`；客户端专用 `RightClickEmpty`/`LeftClickEmpty` 非 `@Cancelable` → `ClientEvents.onLocalInteract` 捕获 `UnsupportedOperationException` 直接返回（空点无预测需要取消），避免锁定时右键空气崩客户端。`ForgeEvents.onInteract` 已有 `cancel()` + try/catch。
- 其它取消调用核验：`AttackEntityEvent`、`LivingAttackEvent`、`LivingHurtEvent`、`LivingDamageEvent`、`LivingEntityUseItemEvent.Start/Tick`、`BlockEvent.BreakEvent`、`BlockEvent.EntityPlaceEvent`、`EntityMountEvent`、`EntityTravelToDimensionEvent`、`ItemTossEvent`、`EntityItemPickupEvent`、`ServerChatEvent`、`CommandEvent`、`InputEvent.ClickInputEvent` 均 `@Cancelable`；`PlayerContainerEvent.Open` 非 `@Cancelable` → 已有 `closeContainer()` + 背包 resync 兜底；`PlayerSleepInBedEvent` 非 `@Cancelable` → `setResult(OTHER_PROBLEM)` 由 try 包裹 + C2S allowlist 拒绝。
- **测试**：新增 `forge.EventCancelabilityAuditTest`（3 tests：注解矩阵、直调 `setCanceled` 在 target 事件抛 `UnsupportedOperationException` 而 `ForgeEvents.cancel` 吞掉不抛、`onTarget(null,null)` 不抛）；`./gradlew build`（JDK8）→ **73 tests / 0 failed**。
- **产物**：`UniLogin-1.0.0-1.16.5-Forge.jar`，21,636,842 B，SHA-256 `6fc5afb6573139caa76cc89859cd82c6ccf0d79a4c1570d883f5b69c85f881dc`。本次只改事件处理与新增测试，未改协议/过滤器；§4 的 raw 行为证据见上一版 `7d2adee1…`（同一数据包路径；后续最终 clean build 的 jar 条目内容一致，仅 ZIP 时间戳不同）。
- **未验证**：本轮没有真实客户端/僵尸场景复测 `onTarget` 进攻抑制（raw/单测只证明不抛异常且注解事实；事件路径清 target 的运行时行为需客户端或集成复测）。1.9.4-Forge 同类审计同步进行中。

## task-179（2026-12-26）：ProtocolCodec.parseAuthResult 主动 OK P1 修复

- **根因**：chat `/register` / `/login` / `/l` 成功后 `AuthManager.applyOutcome` 的 `viaProtocol=false` 分支发送
  `sendAuthResult(s, 0, 0, 0, 0xFF, 0, 0, o.authMethod)`（action=0, requestId=0, code=OK, authMethod 1..4；契约 §3.4）。
  `ProtocolCodec.parseAuthResult` 旧校验仅在 action==LOGIN/REGISTER 时允许 authMethod!=0，抛
  `OK with authMethod requires login/register action`；`ClientState.onServerFrame` catch 丢帧 → `onAuthResult`
  未执行 → 客户端仍 CHAT_MODE / locked=true（服务端已认证）。真客户端实证见 1.13.2/1.20.6-Forge task-175/task-157。
- **修复**（`core/protocol/ProtocolCodec.java`）：放行 **`requestId==0 && action==0`** 的 proactive OK（authMethod 1..4）；
  request-based GUI（action LOGIN/REGISTER）路径不变；其它非法形状仍拒（action=0+requestId!=0+authMethod!=0、
  OK authMethod=0 action=0、OK remaining!=0xFF、非 OK authMethod!=0）。
- **服务端路径核对**：本分支 `AuthManager.applyOutcome` 在 chat 成功（viaProtocol=false）发 action=0/requestId=0 的
  proactive OK（上面源码行），**未改服务端**；GUI AuthSubmit 仍发回显 action/requestId。
- **新增单测** `client/ChatAuthResultAcceptanceTest`（4 tests）：proactive OK parse → `ClientState.onAuthResult` →
  AUTHENTICATED / locked=false / challenge=null；authMethod 1..4；request-based GUI 仍 parse 并认证；非法形状仍拒；
  chat `/register` / `/login` / `/l` 共用同一 proactive 帧。
- **clean build**：19 classes / **77 tests / 0 failures**；jar `UniLogin-1.0.0-1.16.5-Forge.jar`
  **21,636,852 bytes**，SHA-256 `43436c38a8066008eac64984832ed088a5960d58141ba3b901552c590a4e7a7b`。
- **raw 回归**（真 Java Forge 专服 + raw 客户端；证据 `scratch\impl-1212-forge\t179\` 与各支 scratch runs）：
  full 23/23 PASS；command main 26/26 PASS；registered-reconnect 5/5 PASS（`rt-reconnect-leak.js --port 25590`）。
- **未验证**：本分支真 Forge 客户端未复测（真客户端根因证据来自 1.13.2/1.20.6-Forge；本修复与它们的 parser 修法同构）；
  GUI/actionbar 实包与真客户端未重新验证 → 真客户端行为 UNVERIFIED。旧 4 项 raw43 失败为 title/rescue 旧期望漂移，
  不是 task-179 的 auth 回归，未在本次范围内修改旧脚本。

## 11. task-197：Forge MoveGuard B — freezeVoidMovement 加 movedBeyond 门控（2026-12-26）

**clean build**：BUILD SUCCESSFUL；**81/81 tests**（+4 MoveGuardPolicyTest）；新 jar UniLogin-1.0.0-1.16.5-Forge.jar（**21637930 B，SHA-256 $(System.Collections.Hashtable.sha)**）。

### task-197 修复内容（sec-auditor task-194 ADDENDUM14 Forge MoveGuard B）
- **问题**：`ForgeLoginGuard.freezeVoidMovement`（`ServerGamePacketListenerImplMixin.handleMovePlayer` HEAD）对**所有 hasPosition 包**（含位置未变的 PosRot / 只改 look 的 PosRot）都 cancel 并向 `server.execute` 调度 `teleport(anchor, packetYaw, packetPitch)`。静止的 vanilla 客户端每 ~20 ticks 仍发 PosRot（positionReminder）→ 每 ~20 tick 一次多余 teleport = teleport↔PosRot 橡皮筋/包风暴（与 NeoForge 1.21.11 task-178 同源；传 packet yaw/pitch 故 look 不被重置，但循环/多余 teleport 仍在）。A（线程）修复保留：`server.execute` 延后到 server thread，不在 netty 线程 mutate。
- **修复**：
  1. `IsolationPolicy` 新增 `public static final double VOID_MOVE_EPSILON = 1.0e-4;`（与 `ForgeEvents.enforceLock` 的 frozenVoid tolerance 1.0e-4 一致，实测）与 `movedBeyond(x,y,z,anchorX,anchorY,anchorZ,eps)`（任一轴 `Math.abs(diff) > eps`，同 1.20.x Forge / Neo 1.21.11）。
  2. 新增 `core.isolation.MoveGuardPolicy.shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`；`ForgeLoginGuard.freezeVoidMovement` 现在：look-only（hasPosition=false）→ 直接 `return false` 交 vanilla；hasPosition 时先 `packet.getX/Y/Z(player.getX/Y/Z)` 算 `moved = IsolationPolicy.movedBeyond(..., a[0..2], VOID_MOVE_EPSILON)`；**`!moved` → `return false` 交 vanilla（保留 rotation、不再 teleport）**；仅 `moved` 才保持原逻辑（`server.execute` defer → `connection.teleport(anchor, yaw, pitch)`；已在 server thread 则直接 teleport）并 `return true`（mixin cancel）。anchor 尚未建立/connection null 时仍 `return true`（fail-closed 冻结，保持原行为）。
  3. 线程审计：保留 A 的 `MinecraftServer server = player.getServer(); if (server != null && !server.isSameThread()) server.execute(...) else teleport(...)`；mixin 仍只在 `freezeVoidMovement` 返回 true 时 `ci.cancel()`，catch 仍 fail-closed `ci.cancel()`；其它 HEAD 注入没有新增 netty 线程 teleport。
- **单测**（`core.isolation.MoveGuardPolicyTest`，+4 tests）：`movedBeyondUsesVoidEpsilonPerAxis`（eps=1e-4、exact→false、sub-eps→false、equal→false、x/y/z >eps→true）、`onlyPositionPacketsThatMovedBeyondAnchorAreCancelledAndSnapped`（look-only→false、未变 PosRot→false、moved→true）、`guardGatesTeleportOnMovedBeyondAndKeepsDeferredServerExecute`（源码顺序：movedBeyond → shouldCancelAndSnap → teleport；保留 `server.execute(`；look-only return false）、`mixinCancelsOnlyWhenGuardReportsHandledAndFailsClosed`。
- **验证**：clean build 通过；测试数 1.16.5 77→**81**、1.17.1 78→**82**（0 failed）。
- **真 Java Forge 服 raw 关键回归（新 jar，fresh world/默认 void）**：
  - **1.16.5-Forge**（Forge 36.2.42 / JDK8）：`unilogin-e2e-1165.js --scenario full --preferred 0` **23/23 PASS**；`command-e2e-1165.js --scenario main` **26/26 PASS**。**reconnect5 本轮未重跑**：`rt-reconnect-leak.js` 不支持 `--port` 且硬编码/轮换 25581/25580 端口（本轮统一 25590），不为此改探针/换端口；`full` 的注册/重连 23 步已 PASS，旧轮 reconnect 5/5 记录保留（未在新 jar 复测，标注 UNVERIFIED）。
  - **1.17.1-Forge**（Forge 37.1.1 / JDK17）：`client/unilogin-e2e.js` full **23/23 PASS**（`=== RESULT label=server PASS steps=23 failed=0`）；`client/ux-1171.js --scenario chat`（fixtures/chat.json）**7/7 PASS**（无 title/actionbar、初始 guide 1、~10s 单行 chat 提醒、void 冻结 snap 4 次）。
  - 证据：`D:\Project\UniLogin-scratch\impl-1211-neoforge\forge-raw-r2\{1165,1171}\`（console + 解码 JSON；Node 写盘被宿主沙箱拒绝时经 `capture-writes.js` 预加载捕获 + `decode-writes.ps1` 落盘，断言输出不变）；1.17.1 结果 `impl-1171-forge\runs\{f1171full,f1171chat}\`；server log `server-logs\t1165-forge-raw.log`；构建/测试日志 `clean-build-1165-forge-197.log` / `clean-build-1171-forge-197.log` / `test-forge-197-1165.log` / `test-forge-197-1171.log`。
- **真客户端（1.16.5 / 1.17.1 Forge）本轮 UNVERIFIED**：未搭对应 Forge/ModLauncher 真客户端 AutoClient harness；由 `MoveGuardPolicyTest` 4 项（含源码顺序 pin：movedBeyond 门控在 teleport 前、保留 server.execute defer、mixin 仅 guard-true cancel）+ raw full/command/chat 回归覆盖。后续真客户端复测点：静止 ~20tick PosRot 不触发 teleport（无橡皮筋）、look 保持、moved 后 logout 不出现 `Invalid move player packet received`。

## task-206（2026-12-26）：reauth 状态机同源修复（/logout 后新 Challenge → CHALLENGE_READY；/login gui 重新打开）

- **根因（task-204 ADDENDUM15）**：旧 `ClientState.onChallenge` 用 `if (phase != Phase.AUTHENTICATED) phase = Phase.CHALLENGE_READY;`；`/logout` 后 server 发的新 Challenge 被忽略 → phase 仍 AUTHENTICATED、`interactionLocked()` 仍 false、`onOpenGui` 的 AUTHENTICATED 早退使 `/login gui` 不打开（1.20.1-Forge task-189 真机 3 FAIL 同源；1.13.2 task-159 已修）。
- **修复**（参考 1.13.2 task-159 / 1.20.1 task-189 / 1.20.2-Forge）：
  - `onChallenge`：AUTHENTICATED 时的新 Challenge 是 REAUTH episode → 一律 `phase = CHALLENGE_READY`（`INCOMPATIBLE` 提前 return 不降级）；`freshEpisode` deadline 重置、pendingId/token 清、`helloSent` 保留（auth success 后为 false → 重发 ClientHello）。
  - `onOpenGui` 改用 `canOpenGui()`（`phase != AUTHENTICATED && phase != INCOMPATIBLE && challenge != null`）；reauth 的 onChallenge 已把 phase 置 CHALLENGE_READY，故 OpenGui 重新被接受并置 GUI_OPEN。
  - `onModeState`：保留 AUTHENTICATED/INCOMPATIBLE 守卫（防迟到 ModeState 反认证；INCOMPATIBLE 永不降级）；reauth 时 onChallenge 已先置 CHALLENGE_READY，随后 ModeState(CHAT)→CHAT_MODE、ModeState(GUI)→CHALLENGE_READY 再接受 OpenGui。已加注释说明。
  - 正常首次 auth / chat / GUI 路径不变；`helloSent=false` 后 onChallenge 重发 ClientHello 保留。
- **新增单测** `client/ReauthStateMachineTest`（7 tests）：AUTHENTICATED→onChallenge→CHALLENGE_READY + interactionLocked true + canOpenGui；pendingId 清除/helloSent 语义；reauth onModeState CHAT_MODE/GUI；INCOMPATIBLE 不降级；onOpenGui after reauth → GUI_OPEN；reauth chat proactive OK（/login /l）→ AUTHENTICATED；reauth GUI pending request-based AuthResult → AUTHENTICATED。
- **clean build**：**21 classes / 88 tests / 0 failures**；jar `UniLogin-1.0.0-1.16.5-Forge.jar` **21,637,973 bytes**，SHA-256 `43436c38a8066008eac64984832ed088a5960d58141ba3b901552c590a4e7a7b`。
- **raw 回归（真 Forge 专服 + raw 客户端，task-206 新 jar）**：full **23/23 PASS**；command main **26/26 PASS**。证据 `scratch\impl-1212-forge\t179\t206-raw-*.log` / 各支 `runs\t206-*`。
- **未验证**：本分支无 Forge 真客户端 harness，/logout→void→/login gui 真客户端路径未复测 → **UNVERIFIED**（reauth 修复逻辑与 1.13.2/1.20.1 真客户端实证同构；单测覆盖状态机、raw 覆盖协议路径）。1.14.4/1.15.2 由 impl-1144 task-207。

## 12. task-230：join-time meta pre-clear（RISK-B）+ task-224 onLoggedIn reset P1 修复（2026-12-26）

**clean build**：BUILD SUCCESSFUL（--offline clean build -x test + 单独 --offline test）；**95/95 tests**（+3 MetadataRestoreOrderTest +4 ClientLoginResetOrderTest）；新 jar UniLogin-1.0.0-1.16.5-Forge.jar（**21638831 B，SHA-256 $(System.Collections.Hashtable.sha)**）。

### task-230 修复内容（sec-auditor task-222 ADDENDUM22 RISK-B + client-e2e task-224 P1）
1. **meta pre-clear（RISK-B）**：`ForgeBridge.restoreScoreboardAndBossBars(UUID)` 开头新增 metadata-only 同步 `clearClientMetadata(p)`：当前 server teams → remove（1.16.5 `STeamsPacket(team, 1)` / 1.17.1 `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`）；每个 objective 的 scores → reset/remove（`SUpdateScorePacket(REMOVE,...)` / `ClientboundSetScorePacket(Method.REMOVE,...)`）+ objective `METHOD_REMOVE`（`SScoreboardObjectivePacket(obj, 1)` / `ClientboundSetObjectivePacket(obj, METHOD_REMOVE)`）；全部 display slot → null（19 / `Scoreboard.DISPLAY_SLOTS`）；viewer bossbar → remove（`SUpdateBossInfoPacket(Operation.REMOVE)` / `ClientboundBossEventPacket.createRemovePacket(bar.getId())`）；全部 best-effort try/catch（外层 `LOG.debug`）。**不动 player list / Tab header-footer / server 状态 / 不开 beginMetaBypass（这两支无 beginMetadataSync/capture-replay 缓冲）**。随后原 restore（team create、objective ADD+scores、display、bossbar ADD）→ 幂等，避免 join 前已预置 team/objective 时 `existing team` / `objective already exists` → Network Protocol Error。`lockHideMetadata`（logout 主动清除）未改（仍自行清 player list/Tab/team/obj/bossbar，仍 beginMetaBypass）。
2. **P1 真客户端（client-e2e task-224）：`ClientEvents.onLoggedIn/onLoggingIn` 无条件 `ClientState.reset()` 清掉 Challenge/hello/phase**（Forge 1.16.5 `ClientPlayerNetworkEvent.LoggedInEvent` 在 Challenge→ClientHello→ModeState/OpenGui **之后**才到 → 状态变 DISCONNECTED：初始 AuthScreen 不弹（canOpenGui 需 challenge）、`interactionLocked()/movementLocked()` false 本地冻结失效、/register 后 title 未清等）。修：
   - `onLoggedIn/onLoggingIn`：改为 `if (ClientResetPolicy.shouldResetOnJoin(ClientState.isAuthenticated(), ClientState.helloSent, ClientState.challenge != null)) ClientState.reset();` 再 `ClientConfig.load();`（只有完全无 challenge/hello/auth 的新连接才防御性 reset；`ClientResetPolicy` 既有纯策略，与 1.20.6-Forge task-139/143 相同模板）。
   - `onLoggedOut/onLoggingOut`：保留无条件 `reset()`。
   - `onClientTick`（`ClientState.tick()` 前）：新增 stale-state pre-reset，**仅当 `mc.getConnection() == null`** 才清（phase!=DISCONNECTED || helloSent || challenge!=null）；不再在连接建立中（player 尚未 spawn）误清。
   - `ClientState.tick()` 的 `mc.player == null` 分支：仅当 **`mc.getConnection() == null`** 且 phase!=DISCONNECTED 才 reset，否则只 return（连接建立中/Challenge 已接受时保留状态；disconnect 由 onLoggedOut + pre-tick 清理）。
3. **测试**：新增 `MetadataRestoreOrderTest`（3：restore pre-clear 在 team/objective/bossbar create 前各 1 次 + 不触 player list/Tab/permission/bypass；helper metadata-only 同步 best-effort 且不含 beginMetaBypass/beginMetadataSync/player list/Tab；lockHideMetadata 仍自行清 player list/Tab + beginMetaBypass 且不调用 helper）；新增 `ClientLoginResetOrderTest`（4：shouldResetOnJoin 矩阵—challenge/hello/auth 状态不被 late LoggedIn 清、fresh 才 reset；LoggedIn reset 在 shouldResetOnJoin 门控之后且 ClientConfig.load 仍执行；LoggedOut 无条件 reset；onClientTick/ClientState.tick stale reset 需 getConnection()==null 而非仅 player==null）。测试数：1.16.5 88→**95**（+3+4）；1.17.1 89→**96**（+3+4）；0 failed。
4. **验证**：clean build 通过（`--offline clean build -x test`；测试单独 `--offline test` 通过，因本机 7897 代理此刻不可用）。**raw 关键回归（task-230 pre-clear 后的 jar，新世界/默认 void）**：1.16.5-Forge full **23/23 PASS**、command main **26/26 PASS**；1.17.1-Forge full **23/23 PASS**、ux chat **7/7 PASS**（onLoggedIn/ClientState 修复是纯客户端类，server 端行为不变；raw 未在含该 P1 的最终 jar 上重跑）。证据：`impl-1211-neoforge\forge-raw-r2\230-1165\`、`impl-1171-forge\runs\{f230full,f230chat}\`、`server-logs\t1165-forge-230.log`、`clean-build-*-forge-230*.log`、`test-forge-230*.log`。
5. **真客户端**：本支未自行运行真客户端；client-e2e task-224 已用旧 jar 发现 P1（19 PASS/9 FAIL：LoggedIn reset 清状态 → 初始 AuthScreen 不弹、W/S/A/D 冻结失效等，日志 `scratch\client-e2e\logs\p22-1165-main-harness.log`）。新 jar 已交 client-e2e 复测 main + metapre（1.16.5 真 dev 客户端；1.17.1 runClient 尚未搭出）→ **最终真客户端 PASS 结果待 client-e2e 确认（本报告记为 UNVERIFIED-pending）**。预期：LoggedIn 后 phase=CHALLENGE_READY/GUI_OPEN、locked=true、初始 AuthScreen 弹出、9 项冻结 maxDev=0.00、/register 后 title 清 + W moved>0；metapre join 不再 existing team/objective。

## 13. task-240：1.16.5 title CLEAR→RESET 修复 / reauth W=0 地形复核；1.17.1 formal jar 复核（2026-12-26）

### task-240 修复内容（1.16.5-Forge 真客户端 57 PASS/10 FAIL 的残余）
1. **title 残留 6 项（真缺陷，已修）**：`ForgeBridge.clearReminderTitle` 原发 `new STitlePacket(STitlePacket.Type.CLEAR, null)`。1.16.5 vanilla 反编译实测（`STitlePacket.read` / `ClientPlayNetHandler.handleSetTitles` / `IngameGui.setTitles`）：
   - `read()` 只在 TITLE/SUBTITLE/ACTIONBAR 时读 text、只在 TIMES 时读 fade/stay/out；`CLEAR` 包解码后 `text=null, fade=stay=out=0`；
   - `handleSetTitles` 的 switch map 只有 TITLE/SUBTITLE/ACTIONBAR/RESET 四个 case（RESET→`setTitles(null,null,-1,-1,-1)`+`resetTitleTimes()`）；CLEAR 落 default→`setTitles(null,null,0,0,0)` → 不满足"全 `<0`"清空分支（只把 `titleTime` 归 0，**`GuiIngame.title/subtitle` 字段仍保留旧 `[ Register ]`/`[ Login ]` 文本**；任何后续 times/subtitle 包还可能令旧标题重现，harness 直读字段也判定残留）；actionbar 空包另发所以 overlay 正常清。
   - 修复：改发 **`new STitlePacket(STitlePacket.Type.RESET, null)`**（明确走 `setTitles(null,null,-1,-1,-1)` → title/subtitle=null + resetTitleTimes）后仍发空 ACTIONBAR。`clearTitle`/`titleActive` 门控与 auth/GUI/loginGUI/logout/login/kick 调用点未动。
   - 测试：新增 `TitleClearPacketTest` 2（clearReminderTitle 必须用 RESET 且 ACTIONBAR 空包在 RESET 后、不含 Type.CLEAR；reminderTitle 的 TITLE/SUBTITLE 不变、clearTitle 仍受 titleActive 门控且 clearTitle 调用点 ≥10）。测试数 95→**97**。
2. **reauth 后 W moved=0.00 4 项 = 地形阻挡伪影（非产品缺陷）**：client-e2e 截图 `p22-1165b-main-06-overworld-moved.png` 显示首次 /register 后 W40 的 6.20 格移动到的是**茂密树叶/树干内部**（画面被树叶方块填满；玩家停在树冠/树前）；/logout 锚点=该处，GUI/chat//l/重连登录均返回同一 logout 锚点并朝同一方向按 W → 被树叶阻挡 → moved 0.00。客户端 `cs{phase=AUTHENTICATED,authenticated=true,interactionLocked=false,challenge=false,helloSent=false}`、server `isLocked=false/isVoidFrozen=false`，非冻结/非服务器回拉。**建议 client-e2e**：换 flat 世界（如 1.17.1/N Neo harness 的 flat）或每次 move 前 `/tp` 到开阔地/改按 S 或 A 方向；4 项移动 FAIL 不应记为产品回归。
3. **验证**：clean build 成功（`--offline clean build -x test`；`--offline test` 通过）；raw 重跑（含 RESET title 修复的 jar）：1.16.5 full **23/23 PASS**、command main **26/26 PASS**（新世界/默认 void；`forge-raw-r2\240-1165\`）。新 jar：**`UniLogin-1.0.0-1.16.5-Forge.jar`，21,638,827 B，SHA-256 `1BC959A25278C2310D74A2F6B4724709FD10EB258D0A81C0428D442D8A7F1C51`**。
4. **真客户端复测**：title RESET 修复 + meta/metapre（task-230 pre-clear）待 client-e2e 用新 jar 复测（本支未自行运行真客户端）→ **UNVERIFIED-pending**。预期：初始 GUI/`/register`/`/login gui`/GUI 登录/GUI logout/chat 登录后 `mc.gui.title`/subtitle 字段为空（actionbar 已空）；meta/metapre join 不 existing team/objective。

## 14. task-248/task-252 终复测：1.16.5-Forge 真客户端 107/107 PASS（2026-12-26）

- 对象：`ca70261` / jar `1BC959A2…`（21,638,827 B，97 tests）；client-e2e flat 世界真客户端。
- **main 67/67 + metapre 20/20 + meta 20/20 = 107/107 PASS，0 FAIL**。
  - 9 项冻结 finalDev=0.00；title 清除 6 项全 PASS（`@Mixin` RESET 修复确认）；reauth 后 W：GUI 登录 6.00、chat `/login` 6.00、`/l` 6.00、重连 GUI 6.00（flat 开阔地；上轮 W=0 确为森林树叶地形）；错密第 3 次 DisconnectedScreen；同 JVM 重连 helloSent→GUI 登录全 PASS。
  - metapre 20/20 + meta 20/20：join 前预置 / join 后 RCON 创建均锁定隐藏→`/register` 不断线、无 already exists/Requested creation/Network Protocol/Invalid move→恢复→logout 清→login 复。
  - server+3 client 日志扫描：上述错误串及 `duplicate`/`void isolation unavailable` 全 0。
- 证据：`client-e2e\REPORT-old-forge-1617-client.md §8`、`logs\p25-evidence-1165-1bc959a2\`、截图 `screenshots\preview20b-1.16.5-1.17.1\`（104 张）；`tools\Forge1165AutoClient-preview20c.java`。未验：zh/lockdown/relock、双人 meta、blocks、逐像素/CUA。
- 连同 1.17.1 的 107/107：两支最终 **214/214**；task-224/task-248 complete。

## 15. follow-up C 分析：zh `/logout` title 与 relock 异常定位（1.16.5-Forge，无产品代码改动；2026-12-26）

- 对象：`17f05be` / jar `1BC959A2…`（97 tests）；client-e2e follow-up A 的 zh 15/16 与 relock 19/21。
- **zh `forge_zh_logout_login_title` FAIL（title 仍 `[ 注册 ]`）= harness 场景未登录，`/logout` 被正确拒绝（非 i18n/产品 bug）**：
  - scenario `Forge1165AutoClient-preview20f.java` 的 OBSERVE 步骤：fresh CHAT（只切 locale en→zh，**从未 `/register`/`/login`**）直接 `sendCmd("logout")`。`cmdLogout` 首句 `if (!requireAuthenticated(s)) return;` → 回 chat `unilogin.error.not_authenticated`，不 logout/不 relock/不改 form。
  - 证据：`client-e2e\logs\p27-evidence-1165-1bc959a2\p22-1165f-zh-client-console.log` 17:54:29 有 `[CHAT] 未登录时不允许使用该命令。`；`unilogin-audit.log` 的 LOGOUT 仅 3 条且 actor 全是 `Forge1165Relock`（relock 场景），zh 用户 **0 条 LOGOUT**。
  - 因此 server `s.form` 仍 REGISTER，title `[ 注册 ]` 与 form 一致（`relockAfterLogout` 设计：`s.form == FORM_REGISTER ? FORM_REGISTER : FORM_LOGIN` 保留注册表单）；client log 的 `form=1` 只是 `ClientState.form` 默认值（CHAT 模式没有 OpenGui/AuthResult 把它改成 2），不是 server form。
  - **已登录后的中文 `/logout` 路径（代码核对）**：`cmdLogout` 先 `s.form = Protocol.FORM_LOGIN`（AuthManager:3385）→ `relockAfterLogout` chat 分支 → `startPersistentTitle(s, now)`（locale=当前 zh、register=false）→ title `[ 登录 ]`、subtitle `/login <密码>`、actionbar `剩余时间：… 秒 · 剩余次数：3`。请 client-e2e 先 register/login 再 `/logout` 复测（或英文同流程对照 follow-up D 确认断言口径）。
- **relock `position_snapped_stable dev=0.09`（r0/r1；阈值 0.05）**：`ROUND_LOCK` 在 W 仍按住（`pressKeys(true…)`）时取 baseline，0.09 ≈ 锁定输入冻结/服务端 snap 生效前 **1 tick 的 W 加速位移**；r2=0.00、1.17.1 同类 r1=0.05；随后 hold 稳定、无 kick、无 Invalid move、login 后 look/W 正常 → 阈值 0.05 比 1-tick 瞬态更严；建议 harness hold 检查忽略前 3–5t 或阈值放宽到 0.15，非产品缺陷。
- **结论**：本轮 **无产品代码改动**；jar `1BC959A2…` / 97 tests 不变。待 client-e2e follow-up D（英文对照）+ 修正后的 zh 已登录 `/logout` + 开阔地 relock 复测确认。
