# UniLogin 1.16.5-Fabric — 验证记录（VERIFICATION）

> 分支：`1.16.5-Fabric`（独立 orphan） · 作者：Codfish789 <codfish@codfish.top>
> 最新：2026-12-25 **retrofit task-107**（默认 void + 完全冻结、actionbar/i18n 167 keys、安全/有状态 meta、别名、dup、踢出顺序等）已实测；最新证据见 **§0 / §1**。§2–§7 为 retrofit 前基线（HEAD `99ac22b`，78 tests，旧 UX/默认 lockdown，旧脚本 52/52 raw）的历史记录，保留原文，其数值不代表最新产物。
> 本文件只记录**实际执行并观察到**的构建/测试/服务端/raw E2E 证据；未执行项明确标为 **UNVERIFIED**。`docs/contracts/` 与主分支逐文件逐字节一致；`docs/UX_STANDARD.md` 与主分支最新逐字节一致（SHA-256 `274A229FE500358704E8B6917C0B02C9885F11F512BCE395C4D2FF14114611AD`）。

## 1. 交付摘要（最新 retrofit 最终产物）

| 项 | 值 |
| --- | --- |
| 唯一产物 | `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar`（**21,829,134 bytes**） |
| 产物 SHA-256 | `D2872AEBB630D663760A83A68DA607DDAC6E536C1025011D3FA9AF7279CED5A2` |
| 产物构成 | 143 个 `io.github.codfish789.unilogin.*` 类全部 **major 52（Java 8）**；不含任何 `net/minecraft` 或 `net/fabricmc/fabric/api` 类；第三方依赖扁平化同旧基线（SQLite JDBC、MySQL/MariaDB/PostgreSQL/H2、HikariCP 4.0.3、BCrypt、bytes、slf4j-api 1.7.36）。 |
| 工具链 | MC `1.16.5`、Fabric Loader `0.16.14`、Fabric API `0.42.0+1.16`、Yarn `1.16.5+build.10`、Fabric Loom `1.7.4`、Gradle wrapper `8.8`、构建 JDK 17；`options.release = 8`。 |
| `./gradlew clean build` | **BUILD SUCCESSFUL in 54s**；**15 个测试套件 / 90 tests / 0 failures / 0 errors / 0 skipped**；0 编译警告（Mixin AP 全部目标解析）。 |
| Dedicated server | Fabric Loader 0.16.14 + Fabric API 0.42.0+1.16（核心壳 + 45 模块）1.16.5 服务端启动成功；fresh `config.json` 生成 `isolationMode="void"`；`unilogin:void` 加载且 17³ 全空；别名注册成功。 |
| Raw 协议/UX/安全 E2E（新套件） | **14 阶段 / 142 步全部 PASS（0 failed）**：`actionbar`19、`nohello`7、`fail3`12、`fail3nohello`12、`defaultvoid`23、`rejoin`6、`spectate`5、`dup`7、`alias`6、`meta`19、`lockdown`12、`chat`6、`zero`3、`timeout`5。 |
| 真实 Minecraft 1.16.5 客户端 | **UNVERIFIED（本轮未运行）** — 详见 §0.6；客户端本地移动锁仅编译/Mixin AP/字节码目标核对，raw 验证了服务端 clamp。 |

## 0. 2026-12-25 retrofit（task-107）最新验证

> 基线：`99ac22b`（78 tests；旧 4 阶段 raw 52/52；旧 subtitle 带秒数、默认 lockdown）。本轮改动在其上完成；最终 retrofit 提交见 `git log`（父提交 `99ac22b`）。以下全部在**最终产物 SHA `D2872AEB…`**（与最终 `clean build` 产物逐字节相同）上实测。

### 0.1 变更范围

- **core**：`ReminderStyle`（参考 1.20.1 移植：`ACTIONBAR_REFRESH_MS`、`remainingAttemptsForDisplay`、`refreshTitleOnLocaleChange`）；10 个 `assets/unilogin/i18n/*.json`（**167 keys**，新增 `unilogin.reminder.actionbar`；subtitle 去秒数）；`IsolationPolicy`（默认 `void`、`VOID_MOVE_EPSILON=1e-4`、`movementFrozen`/`movedBeyond`/`shouldFilterPreVoidOutbound`）；`UniLoginConfig`（缺失/非法 `isolationMode` → `void`+WARN）；新增 `IsolationSecurityPolicy`（PRE_VOID 46 类、LOCKED_C2S_DENY 39、LOCKED_C2S_ALLOW 6、LOCKED_INFO 8 = 含 1.16.5 晚到的 `PlayerSpawnPositionS2CPacket`/`WorldBorderS2CPacket`）。
- **fabric**：`AuthSession`（`titleSeconds`/`titleAttempts`/`isolationVoidFailed`/`isolationVoidDisconnecting`/`isolationListSyncBypass`）；`ProtectionManager`（默认 void、无 250ms 节流的即时回锚/tick 拉回/清速度与 fall）；`UniLoginServer`（actionbar 三件套、迟到/切换 locale 三件套、`onLookPacket`、安全过滤 helpers、认证后 PlayerList/Team/Scoreboard/BossBar/spawn_position/world_border 重发、`/logout` 主动清除、dup 登录前置拒绝、踢出 drain/Clear 顺序）；`FabricCommands.registerConfiguredAliases`；新增 `LockedPacketFilter`（字段/accessor 版）；`ServerPlayNetworkHandlerMixin`（出站过滤 + 45 个 C2S handler 全覆盖 + look-only 放行 + stale `floating` 清理）；新增 `ServerLoginNetworkHandlerMixin`；新增 `GameMessageS2CPacketAccessor`、`PlayerListS2CPacketAccessor`；新增客户端 `ClientPlayerEntityMixin`（`tickMovement` 的 HEAD + `Input.tick(Z)V` AFTER + TAIL）；mixin JSON 注册。
- **datapack**：保持已有纯数据 `data/unilogin/dimension/void.json` + `dimension_type/void.json`（无 Java 维度注册；本轮未改维度资源，仅改为默认启用并实测）。
- **tests**：新增 `IsolationSecurityPolicyTest`(3)、`IsolationSecurityReflectionTest`(4)；替换/扩展参考测试 `ConfigAndUtilTest`(10)、`I18nAuditApiTest`(8，167 keys/actionbar)、`IsolationPolicyTest`(6)、`ReminderStyleTest`(6)。

### 0.2 构建、测试与静态审计（实际执行）

命令（本机代理 7897 未监听，直接覆盖失效代理）：

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.16.5-Fabric
.\gradlew.bat --no-daemon --console=plain -Dhttp.proxyHost= -Dhttps.proxyHost= -Dhttp.proxyPort= -Dhttps.proxyPort= clean build
```

- 最终 `clean build`：`BUILD SUCCESSFUL in 54s`（日志 `D:\Project\UniLogin-scratch\1165fabric-retrofit-cleanbuild-final2.log`）；15 suites / **90 tests / 0 failures / 0 errors / 0 skipped**；无 warning/error。构建后仅 `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar` 一个产物（21,829,134 B，SHA-256 `D2872AEBB630D663760A83A68DA607DDAC6E536C1025011D3FA9AF7279CED5A2`）。
- 复现性：同一源码的增量 `build`（`1165fabric-retrofit-build8.log`）与随后 `clean build` 产出**逐字节相同**的 jar（同 SHA）；143 个自有类全部 major 52；jar 内 `net/minecraft` 与 `net/fabricmc/fabric/api` 类数均为 0。
- 套件清单：`ApiSignatureTest`4、`ClientResetPolicyTest`4、`ClientViewPolicyTest`7、`ReminderStyleTest`6、`ConfigAndUtilTest`10、`DatabaseTest`11、`I18nAuditApiTest`8、`IsolationPolicyTest`6、**`IsolationSecurityPolicyTest`3**、`NonceLedgerTest`5、`ProtocolVectorsTest`9、`RestoreCodecTest`3、`SecurityKATTest`6、`ChatFx1165Test`4、**`IsolationSecurityReflectionTest`4**。
  - `IsolationSecurityReflectionTest`：反射真实 1.16.5 `ServerPlayNetworkHandler` 的 **45 个 C2S Play handler**，断言每个包类 ∈ allow(6) ∪ deny(39) 且非 allow 者 mixin 源码含对应 `@Inject(method="on*"`；断言 `SpectatorTeleportC2SPacket ∈ DENY`、`onSpectatorTeleport` 有守卫；断言 46 个 PRE_VOID、8 个 LOCKED_INFO 名称都是真实 `s2c.play` 类，且 `LockedPacketFilter` 类字面量集合数量与策略一致；断言 `GameMessageS2CPacket`/`PlayerListS2CPacket` 字段存在、`Input.tick(boolean)`/`tickMovement`/`openScreen(Screen)`/`acceptPlayer`/`onPlayerConnect` 等目标存在；对构造的 `GameMessageS2CPacket` 验证聊天/join-leave/death 隐藏与 UniLogin 自有 NIL/LiteralText 消息放行。
- 字节码链接审计（最终 jar）：
  - `python e2e/audit_bytecode_links.py`（合并 client+server intermediary 运行时）：`own classes: 143 | mc owners ref'd: 67 | closure: 122 | resolved: 122 | unresolved: [] | missing runtime links: 0 | OK`。
  - `python e2e/audit_server_links.py`（专用服务端 `server-intermediary.jar`，排除客户端类）：未解析 owner 仅 8 个 **client-only** 类（`MinecraftClient`/`KeyboardInput`/`FontRenderer`/`TextFieldWidget`/`ButtonWidget`/`Screen`/`ClientPlayerEntity` 等，专用服务端本就不含，属预期）；自有 **server** 类引用的 `net.minecraft` 类/字段/方法均解析（含 `class_2635` 字段 `field_12112/12113/25133`、`class_2703` 字段 `field_12368/12369`）。
- 文档一致性：`docs/contracts/` 7 个文件与 main 逐字节一致；`docs/UX_STANDARD.md` 已覆盖为 main 最新（SHA `274A229F…`，`cmp` 相等）。

### 0.3 Dedicated server 启动 / fresh 默认配置 / void 空域

- scratch：`D:\Project\UniLogin-scratch\1165fabric-server`（JDK 17：`C:\Program Files\Java\jdk-17.0.20.1\bin\java.exe -Xmx1G -Xms512M -Dfile.encoding=UTF-8 -jar fabric-server-launch.jar nogui`；端口 25580/RCON 25581；`online-mode=false`）。最终 boot 日志 `logs/retrofit-final-boot.log`：`Loading Minecraft 1.16.5 with Fabric Loader 0.16.14`、`[UniLogin] Fabric 1.16.5 bootstrap`、`hooks registered`、`initialized ... storage=SQLITE (ready)`、`Done (12.358s)! For help, type "help"`、`registered configured command aliases after server start`、`isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`；无 ERROR/Exception。
- 删除 `config/unilogin/config.json` 后 fresh 启动生成默认 `protocol`：`isolationMode="void"`、`chatReminderDisplay="title"`、`chatReminderIntervalSeconds=10`、`authTimeoutSeconds=60`（rcopy 佐证）；`bans.account.enabled=true`、`bans.ip.enabled=false`、`unregister.enabled=false`、默认别名 `login=l, register=reg, changepassword=cp, unilogin=ul` 由测试与 raw alias 阶段验证。
- `unilogin:void` 17³ 空域（RCON，最终 jar 运行中的服务端）：`execute in unilogin:void run forceload add 96 96 112 112` → Marked 4 chunks [6,6]..[7,7]；`execute in unilogin:void run fill 100 92 100 116 108 116 minecraft:stone replace minecraft:air` → **Successfully filled 4913 blocks**（17³=4913 全为空气，无任何非空气方块）；随后 `fill ... minecraft:air` 还原（4913 blocks）并 `forceload remove`；该维度为纯数据包 flat + empty layers/structures，无 Java 注册（`data/unilogin/` 内 JSON；代码仅 `server.getWorld(RegistryKey)`/`teleport` 只读查找）。

### 0.4 Raw E2E（新套件 `e2e/retrofit-1165-e2e.js`，最终 jar：14 阶段 / 142 步全 PASS）

- 客户端：Node v24 + `minecraft-protocol@1.68`、`version:'1.16.5'`（协议 754），无 UniLogin 客户端 Mod；原始 `custom_payload`（`unilogin:auth` 封套、ClientHello/ModeSwitch/AuthSubmit，RSA-2048 OAEP-SHA-256 + AES-128-GCM）、`chat`、`title`、`settings`、`look`、`position`/`position_look`、`spectate`、`block_dig`/`block_place`/`use_item`、`teleport_confirm`（raw 客户端按真实客户端行为自动回复服务端 `position` 的 teleportId）。RCON 用于服务器真值（Dimension/Pos/Rotation/GameType/block/scoreboard/team/bossbar）与造景。
- 运行（每阶段全新用户后缀，结果 JSON/日志在 `D:\Project\UniLogin-scratch\1165fabric-e2e\final2-<phase>.json/.log`；`final2-*` 为最终 jar 上的一次完整通过运行）：

| 阶段 | 步数 | 结果 | 关键实际证据（来自 final2 日志/断言） |
| --- | --- | --- | --- |
| `actionbar` | 19 | PASS | hello CHAT en_us：title `[ Register ]`（含 `color` + `bold:true` 渐变实心 JSON）、subtitle `/register <password> <confirm>`（无秒数/无 `·`）、actionbar `Time left: 60s · Attempts left: 3`；下一秒 `59s` 且 title/subtitle 不重发；迟到 `settings(zh_cn)` 立即重发 title `[ 注册 ]` + subtitle `/register <密码> <确认密码>` + actionbar `剩余时间：59 秒 · 剩余次数：3`，countdown 不重置、chat guide 不重复；切回 en_us 再刷新；`/register` 绿字 → `ClearTitle`+空 actionbar → 无残留；`/logout` 单条 `[UniLogin] Logged out. [Window login]` → `[ Login ]` + `/login <password>` + `Time left: 60s · Attempts left: 3`；`/login gui` 清 title/actionbar + OpenGui(form=1)；切 CHAT 后 AuthSubmit（RSA/AES 加密）`action=1 code=0 authMethod=1` + `Login successful. Welcome back!`。 |
| `nohello` | 7 | PASS | 不发 ClientHello：宽限 ~2.3s 后单条 `/register` guide，随后原生包 title/subtitle/actionbar（`Time left: 58s · Attempts left: 3`）；迟到 `settings(zh_cn)` 刷新三件套为 `[ 注册 ]` / `/register <密码> <确认密码>` / `剩余时间：58 秒 · 剩余次数：3` 且无重复 guide；zh 注册成功 `[UniLogin] 注册成功，已自动登录。`；`/logout` 单条 `已登出。 /login <密码> 或 /login gui`（无自定义按钮，no-hello 单行本地化）；随后 zh `[ 登录 ]` + `剩余时间：60 秒 · 剩余次数：3`。 |
| `fail3` | 12 | PASS | 注册→`/logout` 后 actionbar attempts 3；chat `/login` 错密 #1：`Incorrect password.`、新 Challenge `attempts=2`、actionbar 即时 `Attempts left: 2`、秒数不回满；#2（间隔 ≥750ms）：新 Challenge `attempts=1`、`Attempts left: 1`、倒计时继续；#3：`ClearTitle`(seq 284) + 空 actionbar(285) + `Kick(25)`(286) + 本地化 `kick_disconnect` `Too many failed password attempts. Connection closed.`（287），顺序 Clear/empty < Kick < disconnect。 |
| `fail3nohello` | 12 | PASS | 无 hello 同流程：attempts 3→2→1、Challenge 轮换（attempts 2/1）、倒计时不回满；第 3 次错密：`ClearTitle`(278)+空 actionbar(279) 后直接本地化 `disconnect`(280)（无自定义 KICK 帧，hello=false 按设计只发文本）；修正踢出顺序后 raw 每次均收到 disconnect 而非 ECONNRESET（修复前本阶段曾出现 ECONNRESET 吞文本，见 §0.5）。 |
| `defaultvoid` | 23 | PASS | **fresh 默认配置**（void/title/10/60）：`respawn world=unilogin:void gamemode=3` 在 213ms 发生，**之前** `preChunks=0 preLights=0 preSpawns=0 prePositions=0`；respawn 后 `spawnPos=0 border=0`、仅自己 player_info、无 join/other 聊天；共收到 25 个 chunk 全部在 void 区域（`chunks=25 nearVoid=25`）、锁定期间所有 position 均为 void spot；RCON Dimension=`unilogin:void`、GameType=3、Pos=由 offline UUID 计算的确定性 spot（±0.02）；`look(37.5,-12.5)` 后 RCON `Rotation=[37.5,-12.5]`（look-only 放行、视角可转）；`position_look` 偏离 anchor 立即收到回锚 `position`（实测 1ms，无 250ms 节流，保留 yaw 37.5/pitch -12.5），RCON 仍 anchor；4 个 12ms 间隔位置包全部回锚；RCON `tp` 与 `execute in minecraft:overworld run tp` 后 tick 每 tick 拉回 void anchor（最终 Dimension=void、Pos=anchor）；`/register` → overworld SURVIVAL 原 anchor（113.5,89,-120.5→RCON 同）、Clear/空 actionbar、小步 position +0.25 被服务端接受（x 113.5→113.75，可动）；`/logout` 单条 `[Window login]`、立刻 unilogin:void SPECTATOR 原 spot、title/actionbar attempts 3、位置包再被立即回锚冻结；`/login gui` 打开 GUI 时 RCON 仍 void；切 CHAT 后 `/login` 回 overworld SURVIVAL 且位置为登出前 anchor（113.75,89,-120.5，移动后的真实记录点）。 |
| `rejoin` | 6 | PASS | 已注册用户断开后同账号正常重连（不被 dup 拒绝）：join→void respawn 前 **0 chunk/0 light/0 spawn/0 position**、无 overworld spawn_position/border、others=0；respawn 为 void SPECTATOR；title 为 `[ Login ]`（非 Register）+ `/login <password>` + actionbar attempts 3；RCON void SPECTATOR；`/login` 后回 overworld SURVIVAL，位置=断开前保存点（±0.8）。 |
| `spectate` | 5 | PASS | B 已认证在 overworld；A 锁定 void 发送 6× `spectate(B offline UUID)`（P0 原版 SpectatorTeleport 路径）：A 仍 Dimension=`unilogin:void`、SPECTATOR、Pos=自己 void spot、未断开；期间新增 position 全在 void、chunk 全在 void 区域、0 `spawn_entity`；B 仍在 overworld。C2S deny（`onSpectatorTeleport` HEAD cancel）+ 出站过滤双层生效。 |
| `dup` | 7 | PASS | A 已认证时新连接同名：`TRY-CONNECT rejected (login): "This account is already online on another connection. This connection was refused."`（登录阶段 `LoginDisconnectS2CPacket` 真实文本），A 未被踢、`list` 仍在线；A `/logout` 锁定期间同名与大小写变体 `dupab…` 均被拒绝且 A 保持连接；A 可继续 `/login` 成功；认证后再次 dup 仍拒绝，A 未受影响。 |
| `alias` | 6 | PASS | 启动后补注册生效：锁定态 `/ul help` 被命令白名单拒绝；`/reg <pw> <pw>` 注册成功；`/logout`→`/l <pw>` 登录成功；`/cp <old> <new>` 改密成功；`/logout`→`/l <new>` 新密码登录成功；认证后 `/ul help` 返回 `UniLogin commands: /login ... /unilogin gui ...`。 |
| `meta` | 19 | PASS | B 已认证 + RCON 在 A 加入前造好 Team(`color blue`, B 成员)、Objective(score Dummy=7, sidebar display)、CommandBossBar(`Boss`, color blue)、B 在线。A 锁定加入：stateful 客户端模型 `others=[] teams=[] objectives=[] displays=[] scores=[] bossbars=[]`；B 聊天 `locked-secret-msg-1` 未到达 A；RCON `bossbar set players @a` 与 score 7→9 时 A 无任何包/模型变化。A `/register` 后 resync：`player_info add n=2`（含 B）、teams `mt*` mode 0 players=B、objective/display(slot 1)/score `Dummy=9`、boss_bar ADD 1 个；认证后 B 聊天到达、score 7→11 实时到达。A `/logout`：单条 `Logged out. [Window login]`；收到 team remove(mode1)、objective remove、19 个 display null、score remove、bossbar remove、PlayerList remove(others)；模型全空。再次锁定期间 B 聊天 `locked-secret-msg-2`、score→13、team color→red 全部隐藏（模型保持空）。A `/login`：PlayerList+B、Team、Objective+sidebar、score `Dummy=13`、BossBar 恢复；Team color 当前态=red（formatting 12）。第二轮 `/logout`→清空、`/login`→再恢复全部通过；测试后 RCON 清理 objective/team/bossbar。 |
| `lockdown` | 12 | PASS | 显式 `isolationMode=lockdown` + title：玩家始终 overworld SURVIVAL（无 void 传送），title/actionbar 正常。ghost：RCON `setblock` 地面 stone + `give stone`；锁定态发 `block_dig START`：目标仍 stone 且收到对应 `block_change` resync；发 `block_place`：目标上方仍 air 且收到 BlockUpdate resync；`use_item`：取消、服务端 inventory NBT 前后一致、无踢出；`/register` 后 RCON `gamemode creative`：再挖目标 → 变 air（正控，持久）；放置 → 变 stone（正控，持久）；`/logout`：仍在 overworld（不进入 void），单条+Login title/actionbar；再位置包 +1.0 被旧 lockdown 250ms 校正回 anchor；`/login` 成功。 |
| `chat` | 6 | PASS | 显式 `chatReminderDisplay=chat`：初始一条短 guide（仅 `/register`），~10s 一条聊天提醒 `/register <password> <confirm> (Ns)`（含剩余秒），第二条再 ~10s 且秒数递减；**全程 0 title 包**；注册成功。 |
| `zero` | 3 | PASS | `chatReminderIntervalSeconds=0`：仅初始 guide；等待 4.5s 后 title 包数=0、chat 包数=1（无周期提醒）；注册成功。 |
| `timeout` | 5 | PASS | `authTimeoutSeconds=10`：title/actionbar 显示后约 10s（实测 disconnect 在 9–13s 窗口）收到 `ClearTitle` + 空 actionbar + `Kick(26)` + 本地化 `kick_disconnect` `Login timed out (10s). Please reconnect and log in.`；顺序 Clear/empty < Kick < disconnect；阶段后恢复 `authTimeoutSeconds=60`。 |

- 运行方式（可复现，每阶段新用户；脚本自行改 `--cfg` 并 RCON `unilogin reload`/恢复）：
  ```powershell
  cd D:\Project\UniLogin-scratch\1165fabric-e2e   # 仓库 e2e/ 为同步副本
  foreach ($ph in 'actionbar','nohello','fail3','fail3nohello','defaultvoid','rejoin','spectate','dup','alias','meta','lockdown','chat','zero','timeout') {
    node retrofit-1165-e2e.js --phase=$ph --user="h$ph$(Get-Random -Minimum 100 -Maximum 999)" --out="final2-$ph.json"
  }
  ```
  最终一次运行汇总：`TOTAL phases_pass=14/14 steps=142 failed=0`。旧脚本 `e2e/fabric-1165-e2e.js` 的 4 阶段 52/52 属 retrofit 前历史（§4–§6），本轮未重跑（其旧 subtitle 期望与新 UX 不同，已由新套件取代并留档）。
- 说明：最终 14/14 之前的一次全量运行暴露两个问题并已修复重跑：① `fail3nohello` 第三次错密恢复包先于 Disconnect 造成 raw `ECONNRESET` 吞掉本地化踢出文本 → 服务端踢出顺序调整（§0.5）；② `defaultvoid` 移动正控 +1.5 格目标恰撞地形触发 vanilla “moved wrongly” 回拉 → 改为当前方块内 +0.25 格小步（仅测试步进修正；服务端认证后移动本身正常）。修正后 14 阶段全部一次通过（`final2-*`）。

### 0.5 本轮 1.16.5 平台发现与修复（均在最终产物中）

1. **1.16.5 专用服务端精简 getter（关键，曾被过滤器 catch 吞掉导致真实泄漏）**：`GameMessageS2CPacket.getMessage()/getLocation()/getSender()` 与 `PlayerListS2CPacket.getEntries()/getAction()` 只存在于合并/客户端 named jar，专用服务端 intermediary 运行时 jar 中不存在（`javap` 实查 `class_2635` 无 `method_11388`，`class_2703` 无 getter）。直接调用能编译、单测（合并 named 运行时）也通过，但生产 remapped jar 抛 `NoSuchMethodError`，被出站过滤外层 `catch(Throwable)` 吞掉 → 修复前 raw `meta` 探针实际观察到锁定 A 收到 B 的 `PlayerInfo` + 两条 B 聊天；`debug` 日志显示 `NoSuchMethodError: class_2635.method_11388()`。修复：新增 `GameMessageS2CPacketAccessor`（`message/location/sender` 字段）与 `PlayerListS2CPacketAccessor`（`action/entries` 字段），过滤改用字段；单测环境无 Mixin 时 `LockedPacketFilter` 回退 named getter；`IsolationSecurityReflectionTest` 断言字段存在。修复后 `meta` 19/19（初始 `others=[]`、B 聊天隐藏、认证/登出状态机通过）。
2. **login 阶段 Disconnect 包类型**：`ClientConnection.disconnect(Text)` 在 1.16.5 总是发送 play 的 `DisconnectS2CPacket`；dup 在 `acceptPlayer` HEAD 用它会令登录客户端收不到消息（raw 仅 socketClosed）。改用 `ServerLoginNetworkHandler.disconnect(Text)`（先 `LoginDisconnectS2CPacket` 再关连接），`dup` raw 收到本地化 `alreadyOnline` 文本 7/7。
3. **SPECTATOR void 中 “floating too long” 误踢**：`ServerPlayNetworkHandler.tick()` 使用上次 `onPlayerMove` 计算的 `floating` 标志；锁定玩家移动包被 HEAD cancel 后该标志不更新，若锁定前/移动至空中为 true（如 `/logout` 时跳起或 raw 位置包越过空气），约 80 ticks 后在 void 也会被 `multiplayer.disconnect.flying` 踢。`ServerPlayNetworkHandlerMixin` 注入 `tick()` HEAD：`s.isLockedPlayer(player)` 时清 `floating/floatingTicks`（认证后停止清理，vanilla 恢复）。raw `defaultvoid` 在修复前观察到该踢（真实 `kick_disconnect` `[multiplayer.disconnect.flying]`），修复后 23/23。
4. **踢出顺序（Clear/Kick/Disconnect 先于 restore 传输）**：`disconnect()` 先 `isolationVoidDisconnecting=true` + `clearTitle`（ClearTitle + 空 actionbar），再发本地化 `Disconnect` 文本，最后服务端 `ProtectionManager.restoreFromVoid`（在 vanilla 保存/移除前恢复 gamemode/位置，playerdata 不落 void）。旧顺序先 restore 会发 Respawn/PositionLook，raw 客户端自动 `teleport_confirm` 与关闭中的连接竞争 → `ECONNRESET`，no-hello 第 3 次错密时本地化踢出文本丢失（hello 模式因有 KICK 自定义帧未被误判）。修复后 `fail3`/`fail3nohello`/`timeout` 均稳定收到 Clear<空<Kick<disconnect（nohello 无 Kick 帧）。
5. **1.16.5 晚到的 overworld `spawn_position`/`world_border`**：probe 实测 `respawn unilogin:void` 之后、`PlayerManager.onPlayerConnect` 末尾仍会给新玩家发 overworld 的 `PlayerSpawnPositionS2CPacket`（世界出生点）与 `WorldBorderS2CPacket`；仅靠 pre-void 过滤会漏。将两类加入 `LOCKED_INFO_DROP`（锁定全程 drop），认证后 `resyncScoreboardAndBossBarsAfterAuth` 内重发当前 `postAuthWorld` 的 `PlayerSpawnPositionS2CPacket(spawnPos,0)` + `WorldBorderS2CPacket(..., INITIALIZE)`；raw 断言锁定期间 `spawnPos=0 border=0`。
6. **`PlayerList` 自过滤/重发 API 差异**：1.16.5 无 `PlayerRemoveS2CPacket`/`PlayerListS2CPacket(Action, Entry...)` 读取入口；混包（自己+他人）改为 cancel 原包后重发 `new PlayerListS2CPacket(action, player)`（仅自己），他人-only 直接 cancel；`onLogout` 用 `new PlayerListS2CPacket(Action.REMOVE_PLAYER, others)`，重发全员用 `Action.ADD_PLAYER, List<ServerPlayerEntity>`。BossBar 无 `BossBarS2CPacket.add` 静态工厂：`new BossBarS2CPacket(Type.ADD/REMOVE, CommandBossBar)` 直发（`BossBarManager.onPlayerConnect` 对已在 players 集合中的 viewer 是 no-op，不能依赖）；`/logout` 主动清除含 Team/Scoreboard/19 display/BossBar/PlayerList。
7. **Actionbar 1.16.5 原生实现**：无 `OverlayMessageS2CPacket`，用 `new TitleS2CPacket(TitleS2CPacket.Action.ACTIONBAR, Text)`；`ClearTitle` 用 `Action.CLEAR` + 空 ACTIONBAR；`TitleS2CPacket.Action.TIMES` 常驻 1,000,000 ticks；10 语种 167 keys（新增 `unilogin.reminder.actionbar`；zh `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}`）；迟到 locale 三件套刷新且不重置 deadline/attempts/不重复 guide。
8. **客户端本地锁目标**：1.16.5 `ClientPlayerEntity.tickMovement()` 内调用 `Input.tick(Z)V`；新增 `ClientPlayerEntityMixin` 在 HEAD、`Input.tick(Z)V` 之后（`shift=AFTER`）、TAIL 三处清 `movementForward/movementSideways/pressing*/jumping/sneaking` 并清速度/fall/sneak/sprint；Mixin AP 零警告且字节码目标在 1.16.5 命名/运行时核对。

### 0.6 未验证 / 限制 / 残余风险

- **真实 Minecraft 1.16.5 客户端：UNVERIFIED（本轮无真实客户端环境）**：GUI 视觉（标题/眼图标按钮/小窗 854×480/10 语种真实字体渲染）、客户端本地键盘/鼠标移动锁 `maxDev=0.00`（`ClientPlayerEntityMixin` 仅编译、Mixin AP 零警告、字节码目标与静态逻辑核对；raw 只能证明服务端 clamp 与 look-only 放行）、真实客户端 `/logout` 后 Team/Scoreboard/BossBar 视觉清除（本轮用有状态 raw 模型验证服务端清除包与状态）、真实客户端收到登录阶段 `alreadyOnline` 的显示、认证后正常移动手感。**10 语种**：en_us/zh_cn 做了实际文本断言；其余 8 语种为 167 keys parity/占位符/样式测试（`I18nAuditApiTest`），未逐一真机渲染。
- 管理员/命令级传送（`/tp`、`/execute in overworld run tp`）在默认 void 中被 tick 拉回 anchor 已实测，但该 1 tick 内服务端可能短暂发出 overworld Respawn/位置包（本轮未对该滥用路径做“零出站泄漏”断言；join/spectate 路径已断言 0 泄漏）。
- `void` 与 `pending_restore`/`safeSpawn`/`inventoryBackup` 组合、非 SQLite 后端实机、1.16.5 跨加载器互通、Java 8 运行时（仅 JDK 17 实测，字节码 major 52）仍 **UNVERIFIED**；`safeSpawn`/`inventoryBackup` 与 void 同开回退 lockdown+WARN 仅单元/静态验证（默认两者关闭）。
- 残余（沿用参考清单）：RT-06 AuthSubmit `action∈{3,99,255}` WARN 不回 AR19；RT-07 DB/WAL/config 继承父目录 ACL；`GameJoin` 仍含 `minecraft:overworld` 维度名（无坐标/世界数据；raw 证明无 overworld chunk/spawn/position）；非 `BossBarManager` 管理的自定义 `ServerBossBar` 不在重发范围；旧 `e2e/fabric-1165-e2e.js` 脚本未按新 UX 更新（已由新套件取代留档）。

---

> **以下 §2–§7 为 retrofit 前历史记录**（HEAD `99ac22b`：78 tests、jar `9932AF1D…`、旧 subtitle 带秒数、默认 `lockdown`、旧 4 阶段 52/52 raw）；保留原文以供追溯，最新结果以 §0/§1 为准。

## 2. 构建与自动化测试（实际执行）

环境：Windows；`JAVA_HOME=C:\Program Files\Java\jdk-17.0.20.1`；代理 `http://127.0.0.1:7897`（`~/.gradle/gradle.properties` 的 `systemProp.http(s).proxy*`）。

```powershell
cd D:\Project\UniLogin-worktrees\1.16.5-Fabric
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat --no-daemon --console=plain clean build
```

- 结果：`BUILD SUCCESSFUL in 54s`；`build/test-results/test/TEST-*.xml`：13 suites / 78 tests / 0 failures / 0 errors / 0 skipped。
- 套件：`ApiSignatureTest`(4)、`ClientResetPolicyTest`(4)、`ClientViewPolicyTest`(7)、`ReminderStyleTest`(4)、`ConfigAndUtilTest`(10)、`DatabaseTest`(11)、`I18nAuditApiTest`(7)、`IsolationPolicyTest`(4)、`NonceLedgerTest`(5)、`ProtocolVectorsTest`(9)、`RestoreCodecTest`(3)、`SecurityKATTest`(6)、**`ChatFx1165Test`(4)**。
- `ChatFx1165Test` 为 1.16.5 专属回归：`&` 色码表、`&n/&m` 在专用服务端安全格式化、未知码保留、`plain()` 脱色；运行在真实重映射 MC 类上。
- 构建日志与测试结果可由上述命令重现；产物只存在 `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar` 一个 jar（`clean build` 后）。构建产物、`.gradle`、`run/`、日志、数据库均未入库（`.gitignore`）。

### 2.0 2026-12-25 复验（最终产物）

- 环境变化：空闲约 13 小时后本机代理 `127.0.0.1:7897` 未监听；直连外网可用。使用 `--offline` 失败（Loom 缓存被判定需重建），改以命令行为 Gradle 覆盖失效代理后 `clean build` 成功：`.\gradlew.bat --no-daemon --console=plain -Dhttp.proxyHost= -Dhttps.proxyHost= -Dhttp.proxyPort= -Dhttps.proxyPort= clean build`；日志 `1165fabric-recheck-cleanbuild2/3.log`（scratch）。
- 复验发现并修复一个**客户端 Mixin 目标名**问题：`MinecraftClientMixin` 仍写 1.20.1 Yarn 的 `@Inject(method = "setScreen")`，1.16.5 为 `openScreen(Screen)`；编译器给出 Mixin AP 警告 `Unable to determine descriptor for @Inject target method`。改为 `openScreen` 后干净构建**零警告**。
- 修复后再次 `clean build`：`BUILD SUCCESSFUL in 47s`；13 suites / **78 tests / 0 failures / 0 errors / 0 skipped**；最终产物 `21,809,029 bytes` / SHA-256 `9932AF1D…2733D`。
- `clean build` 复现性：同一源码两次构建（含一次重映射重建）得到**逐字节相同**的 jar（修复前两次均为 `9E80540F…`；修复后最终为 `9932AF1D…`），说明产物哈希由源码确定而非时间戳。
- 在最终产物（`9932AF1D…`）上重新执行 §3 启动、§4 四阶段 raw E2E（`recheck-*-result.json`，**52/52 PASS**）与 §5 两套字节码审计（均通过）；§4.1–4.4 的包级数值取证与最终复验一致，正文引用复验或首次最终构建的日志均标注来源。

### 2.1 字节码与打包检查（实际执行）

对最终 jar 解包统计（脚本思路上同 `e2e/audit_bytecode_links.py`；统计命令见交付消息/日志）：

- `io/github/codfish789/unilogin/**`：`{major 52: 137}`，非 52 为 `[]`。
- 第三方扁平库：major 52 = 3016、major 51 = 153（BCrypt/bytes、PostgreSQL shaded）、major 49 = 36（MySQL package-info 等）；**无 major > 52**（HikariCP 由 5.1.0 降为 4.0.3 后消除 Java 11 class）。
- `net/minecraft` 类：无；`net/fabricmc/fabric/api` 类：无（由 Fabric 运行环境提供）。
- 说明：HikariCP 4.x 依赖 slf4j-api；Fabric Loader 0.16.14 的 libraries 未提供 slf4j，因此 `slf4j-api:1.7.36` 一并扁平打入（无绑定文件时 slf4j 走 NOP，不影响默认 SQLite 路径）。

## 3. 1.16.5 dedicated-server 运行实测

独立 scratch 环境（不在仓库内）：`D:\Project\UniLogin-scratch\1165fabric-server`。由 fabric-installer 1.0.1 安装 `server -mcversion 1.16.5 -loader 0.16.14`，JDK 17 运行；`eula=true`；`server.properties`：`online-mode=false`、`server-port=25580`、`server-ip=127.0.0.1`、`enable-rcon=true`、`rcon.port=25581`（仅本地一次性测试）。

Fabric API 安装说明（1.16.5 实测要点）：`fabric-api-0.42.0+1.16.jar`（Maven 上仅 2,351 bytes 的核心壳，mod id `fabric`）**加上** 45 个模块 jar（`fabric-api-base`、`fabric-command-api-v1`、`fabric-networking-api-v1`、`fabric-lifecycle-events-v1`、`fabric-entity-events-v1`、`fabric-events-interaction-v0`、`fabric-resource-loader-v0` 等，均为 `0.42.0+1.16` 的对应模块），全部放入 `mods/`；本分支 jar 一并放入。若只放核心壳会报 `HARD_DEP_NO_CANDIDATE unilogin ... depends fabric-api`（修正前）或缺少模块。

最终 jar 启动日志（`logs/final-boot.log` 摘录）：

```
[11:35:25] [main/INFO]: Loading Minecraft 1.16.5 with Fabric Loader 0.16.14
[11:35:33] [main/INFO]: [UniLogin] Fabric 1.16.5 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)
[11:35:33] [main/INFO]: [UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)
[11:35:38] [Server thread/INFO]: [UniLogin] Fabric 1.16.5 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)
[11:35:46] [Server thread/INFO]: Done (6.990s)! For help, type "help"
[11:35:46] [Server thread/INFO]: RCON running on 127.0.0.1:25581
```

- **2026-12-25 复验（最终产物 `9932AF1D…`）**：`logs/recheck-boot.log` — `Loading Minecraft 1.16.5 with Fabric Loader 0.16.14`、`[UniLogin] Fabric 1.16.5 bootstrap`、`initialized ... storage=SQLITE (ready)`、`Done (8.259s)! For help, type "help"`、`RCON running on 127.0.0.1:25581`；无 ERROR/Exception。复验后已停止 scratch 服务端并释放 25580/25581。
- 无 `WorldGenSettings` / No key structures 错误（首次 boot 日志曾出现 `[UniLogin] ... No key structures in MapLike[...]`，为 flat `settings` 缺 `"structures": {"structures": {}}`；补齐后消失，见 `logs/boot4.log` 之后日志）。
- 配置生成：`config/unilogin/config.json` 包含 `protocol.chatReminderIntervalSeconds=10`、`chatReminderIntervalSeconds` 对应 `chatReminderDisplay="title"`、`isolationMode="lockdown"`；`security.password.minLength=6,maxLength=64`、白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`；`bans.account={enabled:true,threshold:5,windowSeconds:600,banSeconds:900}`、`bans.ip.enabled=false`；`commands.unregister.enabled=false`、`aliases={login:l,register:reg,changepassword:cp,unilogin:ul}` 等（`ConfigAndUtilTest` 固化默认值）。
- SQLite 数据库 `config/unilogin/unilogin.db`（WAL）、审计 `logs/unilogin-audit.log` 正常创建（由服务端启动/操作日志佐证）。
- 空维度 `unilogin:void` 实测（RCON，默认数据包资源加载；无需额外模块）：
  - `execute in unilogin:void run forceload add 0 0` → `Marked chunk [0, 0] in unilogin:void to be force loaded`；
  - `execute in unilogin:void run setblock 5 100 5 minecraft:stone` → `Changed the block at 5, 100, 5`；`execute in unilogin:void if block 5 100 5 minecraft:stone run say VOID_DIM_OK` → 服务器控制台输出 `[Rcon] VOID_DIM_OK`；随后复原为 air 并 `forceload remove`。
  - 该证据在 `logs/boot5.log`（10:47:00 行）；最终 void E2E 另行通过真实玩家传送再次验证（§4.3）。

## 4. Raw 协议 / 命令 / UX E2E（真实 1.16.5 服务端 + minecraft-protocol 1.68 raw 客户端）

- 客户端：`e2e/fabric-1165-e2e.js`（基于 `minecraft-protocol@1.68`、`version:'1.16.5'`、协议 754；**不是** Mojang 官方客户端，也没有 UniLogin 客户端 Mod；通过原始 `custom_payload`、`chat`、`title` 包收发）。运行环境 Node v24.21.0，依赖位于 `D:\Project\UniLogin-scratch\cross-e2e\client\node_modules`（脚本顶部为绝对 require 路径，复现时按本机调整）。
- 目标：最终 jar（§1 SHA-256）启动的 1.16.5 Fabric 服务端，`online-mode=false`（离线测试），`config` 按阶段切换并 `RCON unilogin reload`；每阶段使用一次性 `Final*` 测试账号与一次性密码（不涉及真实凭据）。
- RCON：`e2e/rcon.py`（Python）与 `e2e/fabric-1165-e2e.js` 内置 RCON（仅用于 `data get entity`/`unilogin reload` 真值读取）。

| 阶段 | 配置 | 结果 | 原始结果文件（scratch） |
| --- | --- | --- | --- |
| `--phase=lockdown` | 默认 `isolationMode=lockdown`、`chatReminderDisplay=title` | **27/27 PASS** | `D:\Project\UniLogin-scratch\1165fabric-e2e\final-lockdown-result.json` |
| `--phase=chat` | `chatReminderDisplay=chat`（reload） | **7/7 PASS** | `...\final-chat-result.json` |
| `--phase=void` | `isolationMode=void`、`title`（reload） | **13/13 PASS** | `...\final-void-result.json` |
| `--phase=negative` | 恢复 `lockdown`、`title`（reload） | **5/5 PASS** | `...\final-negative-result.json` |

**2026-12-25 复验（最终产物 `9932AF1D…`，客户端 Mixin 目标修正后重建）**：重新启动 scratch 服务端并执行同一脚本四阶段，结果 **lockdown 27/27、chat 7/7、void 13/13、negative 5/5（共 52/52 PASS）**；原始文件 `recheck-lockdown-result.json`、`recheck-chat-result.json`、`recheck-void-result.json`、`recheck-negative-result.json` 与对应 `recheck-*-run.log`（`D:\Project\UniLogin-scratch\1165fabric-e2e\`），使用一次性用户名 `ReLock2025`/`ReChat7927`/`ReVoid5424`/`ReNeg3425`。阶段间配置切换后均以 `RCON unilogin reload` 生效；测试后配置已恢复默认（`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`isolationMode="lockdown"`）。§4.1–4.4 的包级数值与两次运行一致（下文的日志行号/用户名取自首次最终构建 `9E80540F…` 的 `final-*-run.log`；复验对应物为 `recheck-*-run.log`）。

### 4.1 lockdown / title / 命令 / 协议（27/27）

实测要点（`final-lockdown-run.log`）：

- Challenge：`wireLen=370`，前缀 `01554c474e000101`（discriminator 0x01 + `ULGN` + 0x0001 + type 0x01）；`rsaPublicKeyDer` 294 bytes；`crypto.createPublicKey` 得 modulus 2048；`defaultUiMode=1`、`min=6/max=64`、`attempts=3`、`nonce` 16 bytes。
- C2S ClientHello：21 bytes，前缀 `11554c474e000111`；随后 `ModeState(mode=1,guiOpen=1,remaining=60)` 与 `OpenGui(form=2, reason=0)`（未注册 → Register 表单）；新账号 `ModeSwitch(2 CHAT)`。
- 初始 chat guide 仅 1 条：`[UniLogin] Not registered. Use /register <password> <confirm>`（不含 `/login`）；`title` 常驻：`Title TIMES fadeIn=0 stay=1000000 fadeOut=0`，`Title="[ Register ]"`，`Subtitle="/register <password> <confirm> · 60s"`；每秒副标题递减（`60s → 59s → …`，10.5s 窗口内无新增 chat 提醒、subtitle 持续到达 12 次）；`>` 之后实测截图/视觉由真实客户端负责（本轮 UNVERIFIED）。
- 未认证保护（raw）：普通聊天 `hello world` → 被取消并回 `[UniLogin] Use commands. To log in: /login <password>`；`/help` → `You cannot use this command before logging in.`（未被服务端执行）。
- `/register <pw> <confirm>` → `Registration successful. You are now logged in.` + `Title CLEAR(action=4)` + `AuthResult(action=0,code=0,authMethod=1,remainingAttempts=255)`；认证后 1.3s 内无 title/subtitle。
- CHAT `/logout` → **仅一条** `[UniLogin] Logged out. [Window login]`（可点击按钮文本；chat 目标 JSON 内为 `ClickEvent/RUN_COMMAND` 结构）；回到 `[ Login ]` 常驻 title + `/login <password> · 60s` + 新 Challenge。
- `/login gui` → `Title CLEAR` + `ModeState(mode=1,guiOpen=1,reason=3)` + `OpenGui(form=1,reason=1)`；再 `ModeSwitch(2)` 回 CHAT。
- `AuthSubmit`（RSA-OAEP-SHA-256 + AES-128-GCM，`wireLen=356`；请求 0x13、`AuthResult` 33 bytes）：`action=1 code=0 authMethod=1`；随后 `/changepassword <old> <new>` → `Password changed. All previous sessions have been revoked.`；`/logout` 后以**新密码**再次 AuthSubmit LOGIN 成功（旧密码不再使用）。
- `/unilogin help` 对普通玩家返回公开帮助（管理子命令仍需 OP；脚本步骤名沿用“denied”措辞，实际验证的是**公开 help 可用且不泄露敏感信息**）；`/unregister` 默认配置禁用 → `You cannot use this command before logging in.`（`cmdUnregister` 对 `unregisterEnabled=false` 的统一拒绝文案）。

### 4.2 `chat` 提醒显示（7/7）

`final-chat-run.log`：

- 初始 guide 仍为 1 条短 `/register` 文案；`chatReminderDisplay=chat` 下**零 title 包**（`titlePackets=0`）。
- 首次提醒 `[UniLogin] /register <password> <confirm> (50s)` 于 ~10s 到达；第二次 `(40s)` 于再 ~10s 到达；`visibleDelta=1` 单行。
- `/register` 仍可成功（`Registration successful. You are now logged in.`）。

### 4.3 `void` 空维度隔离（13/13，RCON 服务端真值）

`final-void-run.log`（玩家 `FinalVoid7062`）：

- 未认证加入后：RCON `data get entity FinalVoid7062 Dimension` → `"unilogin:void"`；`playerGameType` → `3`（SPECTATOR）；`Pos` → `[311808.5d, 100.0d, 24576.5d]`（按 UUID 确定性分散的虚空点）；同时 title 仍显示 `[ Register ]` + 副标题倒计时。
- `/register` 成功后：`Dimension="minecraft:overworld"`、`playerGameType=0`、`Pos=[121.5d, 69.0d, -101.5d]`（回到原主世界位置/模式）；收到 `Title CLEAR`。
- `/logout` 后：重新 `Dimension="unilogin:void"`、`playerGameType=3`；`[ Login ]` 常驻 title 显示；`/login gui` 后 RCON 仍为 `unilogin:void`（GUI 打开期间保持隔离）；`ModeSwitch` 回 CHAT 后 `/login <pw>` → `Login successful`，RCON `Dimension="minecraft:overworld"`、`playerGameType=0`。
- `lockdown` 回归：§4.1 在 `isolationMode=lockdown` 下全部 27 项通过（玩家始终在主世界）。

### 4.4 错密 / 次数 / 踢出（5/5）

`final-negative-run.log`（玩家 `FinalNeg8531`，标题模式）：

- 错误密码 #1 → `AuthResult(code=1 ERR_INVALID_PASSWORD, remainingAttempts=2, authMethod=0)`，并下发新 Challenge（nonce 轮换）。
- #2 → `code=1, remainingAttempts=1`，新 Challenge。
- #3 → `code=1, remainingAttempts=0`，紧跟 `Kick(reason=25 ERR_TOO_MANY_ATTEMPTS, banRemainingMs=0)`，客户端收到 `kick_disconnect: "Too many failed password attempts. Connection closed."`。
- 说明：单次登录周期 3 次错密即踢；账号跨周期临时封禁默认阈值 5 次/10 分钟（本轮未触发，属 `ConfigAndUtilTest`/契约默认，未在 E2E 中验证封禁时长）。

## 5. 字节码链接审计（1.16.5 专用服务端特有）

- 工具：`e2e/audit_bytecode_links.py`（对合并 client+server intermediary）与 `e2e/audit_server_links.py`（对 Fabric Loader 运行时生成的 `server-intermediary.jar`）；脚本读取最终 jar 的 `javap -c` 引用并与运行时 jar 的类/方法/字段（含继承链）比对。
- **发现并修复的真实缺陷**（`e2e/audit_server_links.py` 报告；修复前非 client 缺失项）：
  1. `ChatFx` 调用 `Formatting.byCode(char)` → 专用服务端无 `class_124.method_544(C)`；运行时实测 `NoSuchMethodError`（`logs/boot6.log` 的 DIAG 栈），导致初始 guide 与 title 副标题发送失败。修复：本地 22 项 `&` 色码表（`ChatFx.code`）。
  2. `ChatFx` 调用 `Style.withUnderline(Boolean)` → 专用服务端无 `class_2583.method_30938`；修复：改用 `Style.withFormatting(Formatting.UNDERLINE)`（`method_27706`，服务端存在）。
  3. `ProtectionManager` 调用 `HungerManager.setSaturationLevel(float)` → 专用服务端 `class_1702` 无 `method_7581(F)`（client-only）；修复：移除饱和值强制，仅保持饱食度 20（`setFoodLevel` 存在）。
- 修复后（最终产物复验）：`audit_server_links.py` 报告 `missing runtime links: 32`，**全部**位于 `fabric.client` 类（server jar 不含客户端类，属预期）；**非 `fabric.client` 类缺失链接 = 0**。`audit_bytecode_links.py` 对合并 client+server intermediary：`own classes: 137 ... resolved: 102 ... missing runtime links: 0` — 全部 137 个 mod 类的 `net.minecraft` 方法/字段引用均解析。
- **客户端 Mixin 目标审计**：编译器 Mixin AP 警告 `MinecraftClientMixin.java:36: Unable to determine descriptor for @Inject target method` 暴露 `setScreen`（1.20.1 Yarn 名）在 1.16.5 不存在 → 改为 `openScreen(Screen)`；修复后 `clean build` **无任何警告**，其余 `@Inject`/`@Accessor` 目标均由 AP 成功解析（`openScreen` 存在性已由 1.16.5 `MinecraftClient` 类签名核对）。这只证明 Mixin 目标可解析，不等于真实客户端运行验证（§7）。
- 注意：`fabric.client` 类仅在客户端加载，客户端侧引用已对合并 intermediary 审计为 0 缺失；真实客户端加载仍未实测（§7）。

## 6. 与冻结基线 / 参考实现的偏差与 1.16.5 适配

1. **Java 8 降级**：`core`/`api`/测试自 1.20.1-Fabric 参考实现降级（`J8` 工具类、Gson 2.8.0 兼容、`Messages` 记录类改为 final 类等）；API 签名/字节布局/错误码/表结构未变。
2. **Fabric 网络/事件**：`ServerPlayNetworking`/`ClientPlayNetworking` 原始 `PacketByteBuf`；`CommandRegistrationCallback` v1（`(dispatcher, dedicated)`）；`fabric.mod.json` 依赖 `"fabric": "*"`（1.16.5 Fabric API 核心 mod id）。
3. **1.16.5 专用服务端类差异**：见 §5（本地色码表、`withFormatting`、不强制饱和值）。
4. **void 隔离**：`data/unilogin/dimension/void.json` + `dimension_type/void.json`（1.16.5 字段集：`ultrawarm/natural/coordinate_scale/has_skylight/has_ceiling/ambient_light/fixed_time/piglin_safe/bed_works/respawn_anchor_works/has_raids/logical_height/infiniburn/effects`；flat `settings` 含 `"structures":{"structures":{}}`）。不新增 DB 表/列/协议字段；`pending_restore`/`safeSpawn`/`inventoryBackup` 默认关闭，与 void 的组合未实测。
5. **标题/聊天**：`title` 模式用原生 `TitleS2CPacket`（Action.TIMES/TITLE/SUBTITLE/CLEAR）实现常驻（stay=1,000,000 ticks）+ 每秒副标题刷新；1.16.5 无签名聊天，聊天/命令共用 `onGameMessage` 入口，未认证时对应取消，不修改任何消息。
6. **构建依赖**：HikariCP 4.0.3 + slf4j-api 1.7.36（保证扁平依赖无 >Java 8 字节码）；BCrypt/bytes 1.5.0、JDBC 驱动版本见 `gradle.properties`（与 1.20.1 分支一致，除 Hikari/slf4j）。
7. **客户端 Mixin 目标（复验修正）**：`MinecraftClientMixin` 的 `@Inject` 目标由 1.20.1 的 `setScreen` 改为 1.16.5 的 `openScreen(Screen)`（由 Mixin AP 警告发现）；`ClientPlayerInteractionManagerMixin`、`ServerPlayNetworkHandlerMixin`、`PlayerManagerMixin`、`ClientSettingsC2SPacketAccessor` 目标经 AP 解析无警告。
8. **未变**：Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0 / Mod ID / groupId / jar 命名规则 / 10 语种 key 集（`I18nAuditApiTest` 通过）。

## 7. UNVERIFIED（未执行 / 不能声称通过）

- **真实 Minecraft 1.16.5 客户端**（原版/Fabric + 本 jar）：本轮**未启动**真实客户端（2026-12-25 复验亦未运行）；仅完成 `clean build` 零警告 + Mixin AP 目标解析 + 客户端类字节码引用审计（§5），因此以下均 **UNVERIFIED**：
  - AuthMe GUI 的视觉呈现（标题 Register/Login、每密码框右侧眼睛按钮绘制/切换/提示、Time left/Attempts left 位置、854×480 小窗布局、Esc/关闭行为、成功绿字、GUI 模式 `/logout` 重开 GUI）；
  - 客户端本地封锁（`MinecraftClientMixin` / `ClientPlayerInteractionManagerMixin` 阻止挖/放/攻击/使用/交互、不预测）与 `void` 中真实客户端画面（无地形/无实体/仅自己）、多玩家互不可见；
  - 服务端 ghost 保护在真实客户端上的端到端表现（未认证挖/放/右键无效、无 ghost、认证后可挖放并持久）——服务端 cancel + `BlockUpdateS2CPacket` + 背包同步代码与 mixin 已编译并做静态审计，但本轮 raw 客户端未发送挖/放包验证，真实客户端亦未验证；
  - 10 语种的客户端渲染/字形、客户端语言切换（`ClientSettingsC2SPacket` 读取挂接已实现，未在真实客户端验证）；
  - 移动包/传送门/伤害/容器/命令补全/聊天等保护在真实客户端上的完整交互（raw 客户端仅验证了普通聊天与 `/help` 被拦、title/chat 提醒、隔离与认证返回）。
- **重连兜底 / 崩服恢复**：void 模式下超时/kick/断开前恢复与“playerdata 停在 void 时重连回主世界安全出生点”的逻辑已实现（`ProtectionManager.onPreDisconnectRestore/refreshAnchor/rescueFromVoid`），本轮只验证了正常 `/logout`、`/login`、`/register`、`/login gui` 往返；强制杀进程/崩服后的重连救援 **未实测**。
- **账号临时封禁（5 次/10 分钟→15 分钟）** 与 **IP 维度封禁/单 IP 注册限制/IP 免密会话/代理信任**：代码与单元测试/默认值测试有覆盖，但未在 E2E 中逐一触发；真实代理头（Bungee/Velocity）与回环外地址未测。
- **非 SQLite JDBC 后端**（MySQL/MariaDB/PostgreSQL/H2）：驱动与 HikariCP 已扁平打包，`Database` 代码路径存在，但本轮**未连接真实数据库实例**；`DatabaseTest` 仅 SQLite 实机测试。
- **跨加载器互通**：本分支只验证 Fabric 1.16.5；同版本 Forge 1.16.5 分支是否存在/互连、共享数据库与线上字节一致性 **未验证**。
- **1.16.5 实机 Java 8 运行时**：字节码全部为 major 52（第三方库无 >52），Gradle 以 JDK 17 编译、服务端以 JDK 17 启动通过；**未在 JRE 8 进程上启动**服务端。
- **`void` + `pending_restore`/`safeSpawn`/`inventoryBackup` 组合**：未实测（默认关闭）；`void` 模式下这些功能的交互未验证。
- **管理员命令**（`/unilogin register|unregister|changepassword|forcelogin|unban|info|binduuid|migrate|reload|purge`）：仅通过 RCON 使用 `unilogin reload` 与 `help` 公开路径；OP4/Brigadier 管理子命令的逐项行为与权限节点未在 E2E 中全量测试（`ApiSignatureTest`/`ConfigAndUtilTest` 覆盖 API 签名与别名默认值）。
- **TrueUUID 软集成**：仅代码/反射路径存在，未装 TrueUUID 实测；SPI `PremiumVerifier` 未实机注入测试。
- 本轮 raw E2E 的 `title` 仅为协议包断言（`packet_title` action/text/times/clear），不替代真实客户端视觉验收；截图/录像无。

## 8. 复现指引

1. 构建/测试：见 §2。若本机 `~/.gradle/gradle.properties` 仍配置失效代理，可像复验时一样在命令行覆盖：`.\gradlew.bat --no-daemon --console=plain -Dhttp.proxyHost= -Dhttps.proxyHost= -Dhttp.proxyPort= -Dhttps.proxyPort= clean build`（需直连外网首次解析依赖；依赖已缓存时直接 `clean build` 亦可）。运行 `clean build` 需 JDK 17（`JAVA_HOME`），产物为 Java 8 字节码。
2. 服务端：`e2e/fabric-1165-e2e.js` 的注释与 `README.md`（本目录）说明；在 scratch 安装 Fabric 1.16.5 + Loader 0.16.14 + Fabric API 0.42.0+1.16 全部模块，放入本分支 jar，设置 `online-mode=false`（仅测试）、RCON（仅本地）。
3. 运行：`node e2e/fabric-1165-e2e.js --phase=lockdown|chat|void|negative --user=<一次性名> --port=25580 --out=<结果.json>`；阶段间用 `python e2e/rcon.py 25581 "unilogin reload"`（配合修改 scratch 服务端 `config/unilogin/config.json` 的 `protocol.chatReminderDisplay`/`isolationMode`）。
4. 审计：`python e2e/audit_server_links.py`、`python e2e/audit_bytecode_links.py`（脚本内 `OUR_JAR`/`RUNTIME` 为当时 scratch 绝对路径，按本机调整）。

### 测试数据与安全说明

- 全部测试账号为一次性 `Final*`/`Raw*`/`Re*` 名称与一次性密码，仅存在于 scratch 服务端临时 SQLite 数据库；未使用或收集任何真实玩家凭据；仓库未提交数据库、配置、日志或密钥。
- E2E 日志不打印明文密码（只打印 action/requestId/length 与 `（password not logged）`）；`AuthPlaintext.toString()` 保持脱敏。
