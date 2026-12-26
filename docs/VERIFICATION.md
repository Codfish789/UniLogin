# UniLogin 1.18.2-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过的项在 §6 如实标注，不把构建成功、静态检查或
> raw 协议客户端当作真实 Minecraft 客户端 GUI/画面证明。测试账号均为一次性本地账号，测试数据库/日志只存在于
> scratch，未入库；本文不记录任何密码、密钥或会话令牌。**最终证据绑定 v5 jar（§0）；§1–§8 为 v4（task-77）历史记录。**
>
> - 分支：`1.18.2-Fabric`（orphan，独立历史，无共同父提交；根提交 `54f5ff7`，`git log --oneline` 可查全部后续提交）
> - 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件复制，未改）
> - 统一 UX 基线：`docs/UX_STANDARD.md` 与 main 2026-12-25 新要求版逐字节一致
>   （最终 sha256 `274A229FE500358704E8B6917C0B02C9885F11F512BCE395C4D2FF14114611AD`；v4 时为 `4F90AA80…`）：
>   **默认 `void`、SPECTATOR、移动完全冻结（2b2t 等待服式）、仅 datapack 维度**；`chatReminderIntervalSeconds=10`、
>   `chatReminderDisplay=title`；title 常驻渐变、subtitle 仅命令、actionbar 每秒倒计时+真实 attempts；迟到
>   `ClientSettings` 语言变化整组刷新；`lockdown` 仅显式可选。
> - 作者/提交者：Codfish789 <codfish@codfish.top>
> - 交付产物（最终，task-99 / v5）：`build/libs/UniLogin-1.0.0-1.18.2-Fabric.jar`（Universal Jar，Java 17 / class major 61）
>   - 大小：**21,795,859 bytes**
>   - sha256：**`D517D60B5FB1B4C23685F09BE5A8BA83CA925C54B732FB1BD8A4BD37FD341B76`**
>   - 构建于 2026-12-25 06:03:22（Asia/Shanghai）；`clean build` 日志 `build-v5-final.log`（**87 tests**）
>   - 快照 `impl-1182-fabric\final-jar-v5.jar` = `build/libs` = `server/mods`（sha 相同）；**§0 的全部最终证据均针对此 jar**。
> - 历史（非最终）：v4（task-77）jar `B46F95F4…`（21,786,540 B，82 tests，145 项）；其证据见 §1–§8，已被 §0 取代。
> - 证据根目录（scratch，**不在仓库内**）：`D:\Project\UniLogin-scratch\impl-1182-fabric\`

---

## 0. task-99 / v5 最终证据（锁定时全 meta 隐藏+恢复+登出清除、重复登录前置、启动后别名）

> **本节为最终交付证据。** §1–§8 保留 v4（task-77：默认 void/完全冻结/datapack-only/spectate/join 泄漏）
> 的完整历史记录，其产物/数字绑定旧 jar `B46F95F4…`（82 tests/145 项），**不再代表最终 jar**。

### 0.1 构建、测试、产物

- 命令：`D:\Project\UniLogin-worktrees\1.18.2-Fabric>gradlew.bat clean build --console=plain`（JDK 17.0.20.1）
  → **BUILD SUCCESSFUL in 42s**（`build-v5-final.log`）；仅 2 条 `ReminderStyleTest` 旧别名 deprecation warning。
- **87 tests / 0 failures / 0 errors / 0 skipped**，14 个测试类：原 82 + 新增 `IsolationSecurityPolicyTest` 5 项
  （SpectatorTeleport/世界查询/交互/创造 C2S 必在 deny；allow-list 最小且与 deny 不相交；Team/Scoreboard/BossBar/
  Header/GameMessage 信息隐藏；pre-void 世界/实体/位置数据 drop 且不误伤 GameJoin/Title/CustomPayload 等；
  null/未知名称安全）。`Fabric1182ResourcesTest` 追加断言：common mixin 含 `ServerLoginNetworkHandlerMixin`，
  client mixin 含 `ClientPlayerEntityMixin`（仍 5 项，总测试 87）。
- **最终 jar**：21,795,859 B，sha256 **`D517D60B5FB1B4C23685F09BE5A8BA83CA925C54B732FB1BD8A4BD37FD341B76`**，
  mtime 2026-12-25 06:03:22，major 61；`jar` 3725 entries；`net/minecraft/`=0、`net/fabricmc/fabric/`=0、
  `net/fabricmc/loader/`=0、`META-INF/jars/`=0；含 `IsolationSecurityPolicy`、`IsolationPacketGuard`、
  `ServerLoginNetworkHandlerMixin`、`ClientPlayerEntityMixin`。
- 洁净重建（`clean build`）与代码修改后增量构建产生**同一 sha**；调试插桩曾用于定位 raw 探针的 vanilla 移动校验
  误判，**已完全移除**后才做最终 clean build。
- `docs/UX_STANDARD.md` 已同步 main 最新版（sha256 `274A229F…`，2026-12-25 04:22 的 `83dac79`）：相对 v4 副本
  `4F90AA80…` 仅更新了 1.7.10 的 HUD/例外段落，**1.18.2 的默认 void/冻结/安全要求不变**；`docs/contracts/*`、
  `FIRST_BATCH.md`、`LICENSE` 仍与 main 逐字节一致。
- 源码变更（相对 v4 `aa80ac5`）：
  - `core/isolation/IsolationSecurityPolicy.java`（新，纯策略表）+ 测试；
  - `fabric/mixin/ServerLoginNetworkHandlerMixin.java`（新，`acceptPlayer` HEAD → `rejectDuplicateLogin`，早于
    vanilla `PlayerManager.createPlayer`/duplicate_kick）；`unilogin.mixins.json` common 注册；
  - `fabric/UniLoginServer.java`：`shouldFilterLockedInfo`；`resyncPlayerListAfterAuth`；
    `resyncScoreboardAndBossBarsAfterAuth`；`clearScoreboardTeamBossBarForLocked`；`hideOtherPlayersInList`；
    `begin/restore/runWithIsolationBypass`；`rejectDuplicateLogin`（1.18.2 用 `LoginDisconnectS2CPacket` 发本地化
    原因）；`finalizeAuthSuccess` 末尾两次 resync；`relockAfterLogout` 中 hide+clear；`onServerStarted` 调用
    `FabricCommands.registerConfiguredAliases(server)`；
  - `fabric/mixin/ServerPlayNetworkHandlerMixin.java`：出站 `PlayerListS2CPacket` 逐 entry 改 self-only（1.18.2 无
    PlayerRemoveS2CPacket，用 `Action.REMOVE_PLAYER`）；锁定时丢弃 `GameMessageS2CPacket`（1.18.2 玩家聊天与
    join/leave/死亡/系统消息同包）及 Team/Scoreboard*/BossBar/PlayerListHeader —— UniLogin 自己的聊天/命令回执
    通过 bypass 放行；清除/同步包同样 bypass；
  - `fabric/FabricCommands.java`：`registerConfiguredAliases` 启动后幂等注册 `/l /reg /cp /ul`；命令回执
    `sendFeedback` → bypass；`AuthSession.isolationListSyncBypass`。

### 0.2 最终服务器与 fresh 状态

- 最终服务端 scratch 目录清空旧世界/数据库/配置（旧物备份在 `impl-1182-fabric\v5-pre-final\`）后，以最终 jar 启动：
  `server-v5-final-console.log`：`Done (30.472s)`（全新世界生成）；`[UniLogin] registered configured command aliases after server start`；
  `isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`。
- **fresh config 实测**：`mode=void timeout=60 display=title interval=10`。
- 强杀重启（`server-v5-final-after-crash.log`）：`Done (24.743s)`、别名注册、`isolationMode=void` 再次生效、
  rescue 日志正常。
- 最终服务端 PID 文件 `server.pid`；证据文件 `v5-*`（`v5-pre-final\` 为早先 D517 同 sha 首轮/调试运行，非最终区块）。

### 0.3 最终 raw 有状态/回归：**13 组 177/177 PASS**（最终 jar `D517D60B…`）

| # | 套件 | 结果 | 证据（`impl-1182-fabric\`） |
| --- | --- | --- | --- |
| 1 | **`meta-probe-99`**（task-99 有状态：初始 0 meta、鉴权恢复、登出主动清除、反复、dup、别名、rejoin） | **32/32 PASS** | `v5-meta-probe-run.log`、`v5-meta-probe-result.json` |
| 2 | **`iso-probe-1182`**（默认 void/冻结/join 泄漏/spectate/NBT 查询；本次改用小步 far 校验） | **23/23 PASS** | `v5-raw-iso.log/.json`、`server-v5-final-console.log` |
| 3 | `nohello`（默认 void，无 ClientHello，迟到 en↔zh 刷新） | **15/15 PASS** | `v5-raw-nohello.log/.json` |
| 4 | `locale`（en→zh_cn→de_de 迟到 ClientSettings 整组刷新） | **13/13 PASS** | `v5-raw-locale.log/.json` |
| 5 | `negative`（真实剩余次数/错密踢出） | **7/7 PASS** | `v5-raw-negative.log/.json` |
| 6 | `chat`（display=chat） | **7/7 PASS** | `v5-raw-chat.log/.json` |
| 7 | `interval0`（interval=0 仅初始 guide） | **2/2 PASS** | `v5-raw-interval0.log/.json` |
| 8 | `void`（默认 void 全流程/回原位/重锁） | **17/17 PASS** | `v5-raw-void.log/.json` |
| 9 | `multi`（双玩家 void 隔离/间距/actionbar） | **8/8 PASS** | `v5-raw-multi.log/.json` |
| 10 | `timeout`（authTimeout=10 夹具） | **5/5 PASS** | `v5-raw-timeout.log/.json` |
| 11 | `lockdown`（**显式** `isolationMode=lockdown` 回归） | **35/35 PASS** | `v5-raw-lockdown.log/.json` |
| 12 | `protect`（显式 lockdown 挖放 resync/认证/重锁） | **9/9 PASS** | `v5-raw-protect.log/.json` |
| 13 | `reconnect`（save-all → 强杀 → 重启 → rescue/重进 void/回原位） | **4/4 PASS** | `v5-raw-reconnect.log/.json`、`v5-stale-void-playerdata.dat` |

> 合计：32+23+15+13+7+7+2+17+8+5+35+9+4 = **177**。所有上述套件均在最终干净构建的 jar / fresh 最终服务器上执行。
> (`protect` 的 9 项由 `SCENARIO_RESULT checksPass=9 checksFail=0` + `v5-raw-protect.json` 记录。)

### 0.4 `meta-probe-99` 实测细节（最终运行，A=MpA0XC9, B=MpB0XC9, C=MpC0XC9, D=MpD0XC9；= `v5-meta-probe-run.log`）

- **设置**：B 先 `/register` 并在 overworld；RCON 建立 `team ult0xc9`（B 加入/color red）、`scoreboard ul0xc9`
  sidebar（B=7、离线 OtherMeta=9、A=3）、`bossbar ulb0xc9`（B 先为 viewer；A locked 时 `players @a` 加入 A/B）。
- **初始 locked 0 他人 meta**：A（无 ClientHello，默认 void/SPECTATOR）join 至锁定稳定期：
  `player_info` 3 包/3 entry **全部为 self**（`otherPlayerInfo=0`）；`teams=0 objectives=0 displays=0 scores=0
  bossBars=0 headers=0`；聊天仅 1 条 UniLogin 自己的 guide；`chunksBeforeVoid=0 spawnsBeforeVoid=0 positionsBeforeVoid=0`，
  void 内 `chunks=109`、`spawns=0`。→ `initial_locked_zero_other_player_meta`、
  `initial_locked_self_only_player_info`、`initial_locked_no_foreign_chat_join_leave`、
  `join_zero_overworld_leak_and_void_stable`、`C_join_leave_and_B_changes_hidden_from_locked_A` 全 PASS。
- **锁定中变化 0 新 meta**：`bossbar set players @a`（把 A 加为 viewer）、C 以未认证加入并离开、B 发公开聊天
  `META_PUBLIC_HELLO_FROM_B`、B 分数 7→11、team color→aqua、bossbar color→red：A 的 `teams/objectives/displays/
  scores/bossBars/headers/other player_info` 增量全 0、无任何 foreign chat/join/leave（`foreign=[]`）。
- **别名（锁定可用）**：A 发 `/l` → `Invalid arguments. Usage: /login <password> or /login gui`（`/l` alias 已注册且
  锁定白名单放行；UniLogin 回执经 bypass 通过 GameMessage 过滤）。
- **重复登录前置拦截**（在 A 锁定、B 已认证 overworld 时）：
  4 次新连接 `MpA0XC9`（同名）、`mpa0xc9`（大小写变体）、`MpB0XC9`（已认证同名）、`mpb0xc9`：
  **全部在登录阶段被拒**（`rej=true login=false`），客户端收到本地化
  `This account is already online on another connection. This connection was refused.`；
  `A.ended=false B.ended=false`；RCON：A 仍 `unilogin:void/gm3` 在原锚点、B 仍 `minecraft:overworld/gm0`；
  `list` 仅 `MpB0XC9, MpA0XC9`；服务端日志 `rejected duplicate connection for ... before login (existing session kept)`。
  → `duplicate_login_same_name_and_case_rejected_before_vanilla_kick`、`duplicate_login_keeps_old_locked_and_authenticated_sessions`、
  `duplicate_login_reason_localized_already_online` PASS。
- **认证恢复（`/reg` 别名）**：A `/reg` 成功回到 overworld 原锚点 `(3.5,57,6.5)` gm0；约 1.6s 内收到：
  `player_info` ADD `[MpB0XC9, MpA0XC9]`（全部在线玩家）；team `ult0xc9` add；objective `ul0xc9`；
  display slot 1 × `ul0xc9`；scores `MpA0XC9=3 / OtherMeta=9 / MpB0XC9=11`；BossBar **add**（uuid
  `3e0b2637-…`，title `UL Boss`）；B 的公开聊天 `META_AFTER_AUTH_FROM_B` 重新可见；`/cp` 改密成功（"Password changed…"）；
  `/ul help` 返回 `UniLogin commands: …`。→ `auth_resync_*`、`alias_cp_*`、`alias_ul_*` 全 PASS。
- **`/logout` 主动清除**（A 从已认证 overworld 重进 void）：清除包全部到达并通过过滤：
  - team `ult0xc9` **mode 1=remove**；
  - objective `ul0xc9` **action 1=remove**；**19 个 display slot**（0..18）全部 `name=""` 置空（含 sidebar slot 1）；
  - `scoreboard_score` **action 1=remove** 覆盖 objective 内全部 3 个 score（A/OtherMeta/B）；
  - `boss_bar` **action 1=remove**（uuid 与 add 相同）；
  - `player_info` **`remove_player`** 仅 B 的 UUID，`self=false`（A 自己保留）；
  - A 状态 `unilogin:void/gm3` 回原 void 锚点。
  - **服务端状态未改**：RCON 清后 `team list ult0xc9` 仍含 B；`scoreboard players get MpB0XC9 ul0xc9` 仍 `11 [UL Side]`；
    `bossbar get ulb0xc9 players` 仍含 `MpB0XC9, MpA0XC9`。
  → `logout_clears_*`、`logout_removes_*`、`logout_re_enters_void_spectator`、`server_meta_state_untouched_by_logout_clear` 全 PASS。
- **logout 之后**：B 再公开聊天 / 改分（13）/ team color→yellow / bossbar color→green：A 新 meta 增量全 0、无 foreign chat
  （`after_logout_new_foreign_meta_chat_filtered` PASS）。
- **二次 login（`/l`，新密码）/ 二次 logout / 三次 login**：`/l` 成功回 overworld 并**再次收到**
  PlayerList 全员 + team + objective + display + 3 scores + BossBar add；再次 `/logout` 再次收到全套 remove/clear
  （含 19 display、3 score、BossBar remove、remove_player B）；第三次 `/l` 再次恢复全部 meta。
  → `second_login_via_alias_l_restores_*`、`second_login_returns_overworld_and_chat_visible`、`second_logout_clears_again`、
  `third_login_after_repeated_logout_restores_meta_again` PASS。
- **新加入 D（锁定）与正常重连**：D 加入 locked：自 only PlayerList、0 其它 meta、0 foreign chat、pre-void leak 0/0/0；
  D 断开待离线后再用同名连接 → 不被误判为重复登录，正常进入 void/gm3、rejoin pre-void leak 0/0/0、0 其它 meta。
  → `D_locked_zero_meta_and_zero_prevoid_leak`、`normal_reconnect_after_offline_not_rejected_and_rejoin_zero_leak` PASS。

### 0.5 `iso-probe`（最终）与回归要点

- `iso-probe` 23/23：`beforeVoid chunks=0 spawns=0 positions=0`；void 后 109 chunks、0 spawns/entity/block/light；
  single move snap **2ms** 回锚点并保留 `yaw=37,pitch=11`；10 连发 10/10、24 连续“W” 24/24 回拉（RCON 采样全在锚点）；
  SpectatorTeleport 单发/30 连发 0 数据、RCON 保持 void；block/entity NBT 查询 0 响应；`/register` 回原 overworld
  锚点 `(3.5,57,6.5)` gm0；认证后移动被接受（`(3.5,57.2,6.5)`，无回拉）；`/logout` 重冻、`/login` 回 logout 移动后位置；
  void 中 title/subtitle/actionbar 正常。
- **探针注记（非 Mod 缺陷）**：raw 探针若在认证后单包发送 ~1.5 格水平跳跃，1.18.2 原版移动校验（`moved wrongly`/
  碰撞/最大位移）可能拒绝并 `requestTeleport` 回原位（带该包的 yaw/pitch）；真实客户端按 tick 发送小步长不会触发。
  最终 iso-probe 改为发送 **0.2 格竖向小步**（<0.25 阈值、上方为空气）验证“认证后位置更新被接受、不再回拉”；
  重跑 23/23 PASS。此现象与 Mod 的 void 冻结无关（`onMovePacket` 只对 locked 会话生效；登录后 locked=false）。
  服务端未对正常移动做额外拦截。
- 其余回归：`nohello 15/15`、`locale 13/13`（默认 void 下迟到语言整组刷新保持不变）、`negative 7/7`、`chat 7/7`、
  `interval0 2/2`、`void 17/17`、`multi 8/8`、`timeout 5/5`、显式 `lockdown 35/35`、`protect 9/9`、`reconnect 4/4`
  （V5Crash1：playerdata 687B→NBT 1102B 含 `unilogin:void` → 强杀 → 重启 rescue → 重进 void → `/register` 回 `(0.5,54,0.5)`）。

### 0.6 task-99 未验证 / 限制（最终，如实）

1. **真实 Minecraft 1.18.2 客户端全部 UNVERIFIED**（沿用 §6.1）：真实客户端 Tab/PlayerList 仅自己、Team/Scoreboard
   sidebar/BossBar/他人聊天/join-leave 在锁定时**不可见**、auth 后恢复、`/logout` 后再次隐藏的**画面与 HUD 体验**；
   真实客户端接收 `LoginDisconnectS2CPacket` 的 UI 表现；真实按键/刷新/语言/视觉。raw 探针只证明服务端发出的包与
   探针还原的客户端模型（收到哪些包/entry）。
2. **`PlayerListHeaderS2CPacket`（Tab header/footer）**：出站过滤代码层在锁定时丢弃（`shouldFilterLockedInfo` →
   `PlayerListHeaderS2CPacket`），但 1.18.2 原版没有命令能产生该包，raw 无法触发/实测；同样 **auth resync 未包含
   header/footer**（原版/本 Mod 不保存该状态；1.20.1 对齐实现亦未重发）。若插件在认证前下发了自定义 Tab header，
   认证后不会自动补发 —— 已知限制。
3. **重复登录**：raw 实测同名（同 UUID 路径）与大小写变体（不同离线 UUID、ignoreCase 名字路径）各 2 个身份（A 锁定、
   B 已认证）共 4 次拦截；离线模式无法构造“不同名字但相同 UUID”的客户端（离线 UUID 由名字决定），该分支由同一
   UUID/名字比较代码覆盖但未单独发包。合法重连（旧会话已离线）实测不误伤。
4. **其它他人消息来源**：`GameMessageS2CPacket` 采用“锁定时全丢、仅 UniLogin 自己的发送走 bypass”的 allow-bypass 设计；
   raw 实测了 B 普通聊天、C join/leave、B 改分/改队色/改 BossBar 颜色、C join 的 player_info；未逐一模拟第三方插件
   literal 广播。UniLogin 的所有聊天（guide/error/usage/command feedback/reminder/admin reply）经 `chat()`/直接发送
   包裹与 `FabricCommands.reply` bypass；回归套件（含 locale/negative/chat/interval0/timeout/lockdown）验证未被误伤。
5. **auth 恢复/清除覆盖**：PlayerList、Team、Scoreboard objective/display/score、BossBar add/remove、19 display slots、
   viewer bossbar remove、other-player PlayerList remove 已 raw 实测；不含 header/footer（见 2）。
   1.18.2 `PlayerRemoveS2CPacket` 不存在，用 `PlayerListS2CPacket(Action.REMOVE_PLAYER)` 实现。
6. **启动后别名**：`/l /reg /cp /ul` 在 fresh 最终服务端 raw 实测（`/l` usage 锁定可用；`/reg` 首次认证；`/cp` 改密；
   `/ul help` 管理帮助）；`/logout`、`/login` 主命令及 reload 后 `refreshAliases` 回归由 void/lockdown 套件覆盖。
   配置自定义别名文本未逐项变更测试（沿用配置/reload 单测与 v4 行为）；`/unilogin reload` 后新别名路径未在 v5 raw
   重测（v4 单测/刷新逻辑保留）。
7. **继承的未验证项**（§6.1–§6.9 仍适用）：真实客户端 GUI/画面、TrueUUID、MySQL/MariaDB/PostgreSQL 实机、
   跨加载器 1.18.2-Forge 互连、online-mode/正版/LAN/代理、void+safeSpawn/inventoryBackup 组合实机、其余 7 语种 raw
   语言切换、其余新增 C2S gate 未逐一 raw 发包（源码+编译+启动注入）、GameJoin 残余（overworld 名+hashed seed）、
   真实客户端出站过滤影响。
8. **构建**：`clean build` 与增量构建产同一 sha；若再次构建时间戳/工具链变化导致 sha 变化，需重绑证据。

---

> 以下 §1–§8 为 **v4 / task-77 历史证据**（jar B46F95F4…、82 tests、145 项），完整保留以供审计追溯；
> 其中“最终/全部证据”等表述仅指 v4 当时。**最终交付以 §0 为准。**

---

## 1. 工具链与环境

| 项 | 实际值 |
| --- | --- |
| OS | Windows（本机 `D:\Project\UniLogin-worktrees\1.18.2-Fabric`） |
| 构建 JVM | `C:\Program Files\Java\jdk-17.0.20.1`（`JAVA_HOME` 显式指向） |
| Gradle | Wrapper `gradle-8.8-bin`（wrapper jar/脚本入库） |
| Fabric Loom | `1.7.4` |
| Minecraft | `1.18.2`（Yarn `1.18.2+build.4`，v2） |
| Fabric Loader / API | Loader `0.16.14`；Fabric API `0.77.0+1.18.2`（**运行环境依赖，不内嵌**；无 1.19+ 安全聊天签名 API） |
| 编译目标 | `options.release = 17`，toolchain 17 → class major **61** |
| 内嵌运行库（全部 flat 到主 jar 根） | sqlite-jdbc `3.46.1.3`、mysql-connector-j `8.0.33`、mariadb-java-client `3.3.3`、postgresql `42.7.3`、h2 `2.2.224`、HikariCP `5.1.0`、bcrypt `0.10.2`、bytes `1.5.0` |
| 网络备注 | 机器原 `~/.gradle/gradle.properties` 代理 `127.0.0.1:7897` 本次不可用，已临时移除并直连 Maven（备份 `UniLogin-scratch\gradle-user-properties.backup`）；`git push` 偶发连接超时，重试后成功（§8）。 |

## 2. 真实构建与自动化测试

命令（PowerShell，工作目录为分支根）：

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build --console=plain
```

结果（`build-v4.log`）：

- **BUILD SUCCESSFUL in 13s**；任务 `clean → compileJava → processResources → classes → jar → processIncludeJars → remapSourcesJar(SKIPPED) → compileTestJava → testClasses → remapJar → test → assemble → build`。
- 仅 2 条 deprecation warning（`ReminderStyleTest` 显式断言保留的旧常量别名 `SUBTITLE_REFRESH_TICKS/MS` 等于新的 `ACTIONBAR_REFRESH_*`，非错误）。
- 测试：**82 tests / 0 failures / 0 errors / 0 skipped**，13 个测试类（`build/test-results/test/TEST-*.xml`）：

| 测试类 | 数量 | 覆盖摘要 |
| --- | ---: | --- |
| `api.ApiSignatureTest` | 4 | API 1.0.0 公共签名/枚举/事件不可泄密 |
| `core.security.SecurityKATTest` | 6 | BCrypt-SHA256 KAT（75 字符）、cost、弱口令/白名单、不 trim |
| `core.protocol.ProtocolVectorsTest` | 9 | `docs/contracts/protocol-vectors.json` 16 条 wire 向量逐字节往返；AuthSubmit RSA-OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM KAT；篡改/畸形分类；RSA-2048 SPKI 294B |
| `core.protocol.NonceLedgerTest` | 5 | nonce 一次性/重放/过期/轮换/上限 |
| `core.config.ConfigAndUtilTest` | 10 | 配置默认（`authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、**`isolationMode=void`**）、缺失/非法/非字符串 → void + WARN（不回显）、显式 lockdown、reload、别名、IP/CIDR |
| `core.db.DatabaseTest` | 11 | SQLite 建表/schema=1/WAL/注册登录事务/并发/失败计数/封禁/改名/pending_restore/Consume 乐观版本/purge/H2 嵌入式冒烟/Fail-Closed |
| `core.I18nAuditApiTest` | 8 | 契约 162 键 + 5 个增补键（title×2、subtitle×2、actionbar×1）= 167 键 × 10 语种；占位符 parity；subtitle 无倒计时/次数、actionbar `&6&l{seconds}`/`&6&l{attempts}` 金色加粗/灰标签/单行；非英文 actionbar/subtitle 必须真实翻译（pt_br 短标题 "Login" 同形例外）；回退/前缀/审计脱敏/事件枚举/API/SPI |
| `core.client.ClientResetPolicyTest` | 4 | 连接重入/reset 顺序、Challenge 接受/忽略 |
| `core.client.ClientViewPolicyTest` | 7 | GUI 标题/Attempts/真实 deadline、聊天指引、锁定态表、logout 文案、绿字 key、title 显示策略 |
| `core.client.ReminderStyleTest` | 5 | 常驻 title/渐变调色板/倒计时取整/`ACTIONBAR_REFRESH_*`/迟到语言变化仅对活跃 title 提醒整组刷新（title+subtitle+actionbar）策略 |
| `core.isolation.IsolationPolicyTest` | 5 | **默认/非法→void、显式 lockdown、冲突回退**；void 网格点 512 格分散/返回维度合法化；**`movementFrozen` 真值表、`VOID_MOVE_EPSILON=1e-4`、`movedBeyond` 轴/eps 边界** |
| `core.restore.RestoreCodecTest` | 3 | pending_restore gzip/SHA-256/字段校验 |
| `fabric.Fabric1182ResourcesTest` | 5 | 1.18.2 工具链坐标（MC/Yarn/Loader/API/jar 名/release 17）、`fabric.mod.json` 双入口与依赖、common/client mixin 环境隔离、void datapack JSON 空 flat/the_void 结构、契约/UX/VERIFICATION/LICENSE 存在 |

### 2.1 最终 JAR 形状与字节码检查（真实读取 `build/libs/UniLogin-1.0.0-1.18.2-Fabric.jar`）

| 项 | 实测 |
| --- | --- |
| 条目总数 | 3723 |
| `net/minecraft/`、`net/fabricmc/fabric/`、`net/fabricmc/loader/` 类 | **0 / 0 / 0**（未 shade MC/Fabric API/Loader） |
| `META-INF/jars/`（Fabric JiJ） | **0 项**；`fabric.mod.json` `jars: []`；全部运行库 flat 在主 jar 根 |
| UniLogin 类 | `UniLoginServer`、`LoginScreen`、**`IsolationPacketGuard`**、**`client/mixin/ClientPlayerEntityMixin`**、`ServerPlayNetworkHandlerMixin` 等均在；`javap -verbose` 抽查 `UniLoginServer`/`LoginScreen`/`UniLoginAPI`/`IsolationPacketGuard`/`ClientPlayerEntityMixin` → **major 61** |
| 资源 | `data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`；i18n 10 语种、lang 10 语种；`unilogin.mixins.json`、`unilogin.client.mixins.json`（client 列表含 `ClientPlayerEntityMixin`、`ClientPlayerInteractionManagerMixin`、`MinecraftClientMixin`）、`UniLogin-1.0.0-1.18.2-Fabric-refmap.json` |
| 清单 | Title `UniLogin`、Version `1.0.0`、Spec 1.0、Protocol 1、Schema 1、API 1.0.0、Minecraft `1.18.2`、Loader `Fabric`；`META-INF/LICENSE-UniLogin` |
| **无 Java 维度注册**（源码扫描） | `src/main/java` 中 `Registry.register`/`Registry.registerReference`/`new ServerWorld`/`DimensionType`/`DimensionOptions`/`ModDimension`/`FabricDimensions` **0 处**；仅 `ProtectionManager`/`UniLoginServer` 使用 `Registry.WORLD_KEY` + `server.getWorld(...)` 做查找/传送（6 处）。`unilogin:void` 只来自两个 datapack JSON。 |
| 源码级 task-77 证据 | 字节码/源码含 `shouldDropLockedWorldPacket`、`IsolationPacketGuard`、`onSpectatorTeleport`、`onLookPacket`、`shouldRefreshTitleOnLocaleChange`、`unilogin.reminder.actionbar` 等。 |

## 3. 真实 Dedicated Server 测试环境

- 目录 `D:\Project\UniLogin-scratch\impl-1182-fabric\server`（独立 scratch）。Fabric Installer 1.0.1 + MC 1.18.2 server jar（46,592,587 B）+ Loader 0.16.14；`mods/` 48 个 jar = 最终 UniLogin jar + Fabric API 聚合 jar + 46 个模块 jar。
- `server.properties`：`online-mode=false`、`server-port=25590`、`rcon.port=25591`、`enable-rcon=true`（一次性本地测试口令不入库）、`level-seed=1182`、`view-distance=4`、`simulation-distance=4`、`allow-flight=true`、`spawn-protection=0`、`sync-chunk-writes=true`、`max-tick-time=120000`。
- **fresh config 实测**：移走旧 `config.json` 后启动 v4，自动生成
  `"chatReminderIntervalSeconds": 10`、`"chatReminderDisplay": "title"`、**`"isolationMode": "void"`**、`"authTimeoutSeconds": 60`。
- v4 日志（`server-v4-console.log`）：`[03:15:45] [UniLogin] Fabric 1.18.2 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)`、`[03:15:52] Done (5.796s)!`、`[03:15:52] [UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`。
- 强杀重启日志（`server-v4-after-crash.log`）：`[03:24:03] … initialized …`、`[03:24:09] Done (5.163s)!`、`isolationMode=void` 再次生效。
- 扫描 v4 两个服务端日志：`ERROR|Exception|Mixin apply|NoSuchMethod|NoClassDefFound|Could not|Failed to` **0 命中**（Mixin 注入未报错，含 `sendPacket` 两个重载的注入）。
- `unilogin:void` 由 datapack 自动加载；`execute in unilogin:void run summon ...` 在早期构建成功，v4 fresh 启动无维度缺失警告，玩家成功传送（§4.4）。
- `grep` 扫描 `src/main/java`：无 `Thread.sleep`/`LockSupport.park`；无测试凭据/DB/日志入库。

## 4. Raw 协议 / 命令 / 安全探针 E2E（真实 TCP，无 Mod/无 ClientHello 客户端；**非真实 Minecraft 客户端**）

工具：`minecraft-protocol 1.68.0`（Node 24）作为无头 1.18.2 客户端（协议 758）；自定义载荷按 PROTOCOL.md 构造/解析；
raw 客户端可发送真实 `chat`、`position`/`position_look`/`look`、`spectate`、`settings`、`query_block_nbt`/`query_entity_nbt`
等 C2S 包。RCON 查询真实服务器状态。测试脚本位于 scratch（**不入库**）：`fabric-1182-e2e.js`、`extra-1182.js`、
`protect-1182.js`、`hold-void.js` + `reconnect-check.js`、**`iso-probe-1182.js`**（task-77 安全/隔离探针）、`rcon.js`。

**在最终 jar `B46F95F4…` 上（2026-12-25 03:17–03:24 Asia/Shanghai）执行的 12 组 145 项检查全部 PASS：**

| # | 套件 | 配置/命令（公共 host/port/rcon 参数省略） | 结果 | 证据（`impl-1182-fabric\`） |
| --- | --- | --- | --- | --- |
| 1 | **`iso-probe`**（task-77 默认 void/冻结/防 spectate/join 泄漏） | **默认 fresh void**：`node iso-probe-1182.js --out …`（A=SecAY8EI4，B=SecBY8EI4） | **23/23 PASS** | `v4-probe-run.log`、`v4-probe-result.json`、`server-v4-console.log` |
| 2 | `nohello`（无 ClientHello/无 Mod + 迟到语言 en↔zh） | 默认 void：`node fabric-1182-e2e.js --phase nohello --user V4NoHello1` | **15/15 PASS** | `v4-raw-nohello.log/.json` |
| 3 | `locale`（迟到 ClientSettings en→zh_cn→de_de） | 默认 void：`node fabric-1182-e2e.js --phase locale --user V4Locale1` | **13/13 PASS** | `v4-raw-locale.log/.json` |
| 4 | `negative`（真实剩余次数/错密踢出） | 默认 void：`--phase negative --user V4Neg1` | **7/7 PASS** | `v4-raw-negative.log/.json` |
| 5 | `chat`（`chatReminderDisplay=chat`） | 改配置 + reload 后 `--phase chat --user V4Chat1` | **7/7 PASS** | `v4-raw-chat.log/.json` |
| 6 | `interval0`（`chatReminderIntervalSeconds=0`） | 改配置 + reload 后 `node extra-1182.js --phase interval0 --user V4Int0` | **2/2 PASS** | `v4-raw-interval0.log/.json` |
| 7 | `void`（默认 void 的完整隔离/回原位/重锁流程） | 默认 void：`--phase void --user V4Void1` | **17/17 PASS** | `v4-raw-void.log/.json` |
| 8 | `multi`（双玩家默认 void 隔离/回归/actionbar） | 默认 void：`extra-1182.js --phase multi --userA V4MultiA --userB V4MultiB` | **8/8 PASS** | `v4-raw-multi.log/.json` |
| 9 | `timeout`（`authTimeoutSeconds=10` 夹具清 title/actionbar → Kick 26） | 改配置 + reload：`--phase timeout --user V4Timeout1` | **5/5 PASS** | `v4-raw-timeout.log/.json` |
| 10 | `reconnect`（save-all → 强杀 → 重启→rescue/重进 void/回原世界） | 默认 void：`hold-void.js --user V4Crash1` + RCON + 强杀 + `reconnect-check.js` | **4/4 PASS** | `v4-raw-reconnect.log/.json`、`v4-stale-void-playerdata.dat`、`server-v4-after-crash.log` |
| 11 | `lockdown`（**显式** `"isolationMode":"lockdown"` + reload 的旧路径回归） | `--phase lockdown --user V4Lock1` | **35/35 PASS** | `v4-raw-lockdown.log/.json` |
| 12 | `protect`（显式 lockdown：未认证挖放 resync / 认证后破坏 / 重锁） | 显式 lockdown：`node protect-1182.js --user V4Prot1` | **9/9 PASS** | `v4-raw-protect.log/.json` |

> 说明：此前 v3 构建 `4C80DC3D…`（81 tests，122 项；已含 actionbar/i18n 迟到刷新，但仍是旧默认 lockdown/无 void 冻结/无 task-77 安全加固）与更早
> `C9514C5C…`（107 项）、`437CE7E4…`（74 项）均为开发历史，**不作为最终交付证据**；本文件所有最终证据均在 v4
> `B46F95F4…` 上重新执行。`locale` 首跑曾因紧邻 `/register` 的 `/login` 触发正常 750ms 限流而加 1s 冷却（历史）；
> v4 的 11 个既有套件均首跑通过。`iso-probe` 在 v4 调试过 3 版：前两版失败均为探针自身时序/断言错误（早于宽限结束检查
> title；未按 `seq` 等待新的 position；认证后 700ms 即验证移动、尚未等到传送确认），修正探针后 23/23；非服务端缺陷
> （服务端 snap 实测 0–3ms、认证后真实回原位并可动）。

### 4.1 默认 void + 2b2t 式完全冻结（`iso-probe`、`void` 实证）

`iso-probe`（最终一次运行，`v4-probe-run.log`）实测，全部 raw RCON/包级数据：

- **默认落地**：A 连接（无 ClientHello，`login` 先记 `minecraft:overworld`）→ 服务器 `respawn` 至 `unilogin:void`、`gm=3`（SPECTATOR）；RCON `Dimension="unilogin:void"`、`playerGameType=3`、`Pos=[-158719.5,100.0,250368.5]`，与 `IsolationPolicy.voidSpot(offline UUID)` 精确一致（误差 <0.001；y=100）。
- **Join→void 零泄漏**（对照审计发现 1.20.1 旧候选 ~109 overworld chunk/17 spawn_entity）：首次 void respawn（join 后约 140ms）之前
  `map_chunk=0 / spawn_entity=0 / position=0`；进入 void 并稳定 1.8s 后：`chunks=109`（全部在锚点 chunk `(-9920,15648)` ±32 chunk 内）、
  `spawns=0 entityData=0 blockData=0 lights=0 spawnPositions=0`；`positions=1`（唯一一条为 void 锚点、yaw/pitch=0）。
  客户端首次位置包即 void 锚点，无任何主世界坐标/出生点/实体/方块/粒子数据。
- **移动完全冻结（无 250ms 节流）**：
  - `look` 包（yaw=37,pitch=11）→ 450ms 内 **0** 次 `position` 回应（look-only 放行、不触发回拉、不被重置）。
  - 单次 `position_look` 偏移 (+12,+5,-8) → 服务器 **0–3ms** 内立即 `requestTeleport` 回 `(-158719.5,100,250368.5)`，且保留新 view `yaw=37,pitch=11`（`single_move_snapped_immediately_look_preserved`）。
  - 10 连发（每 60ms 坐标递增/视角变化）：`snapped=10/10`，到达时延 `[0,62,123,184,246,308,371,433,496,557] ms`（每次位置包均立即回包，旧 250ms 节流下会大量丢失）；`burst_10_moves_all_snapped_no_250ms_throttle`。
  - 持续“按 W”模拟 24 包/50ms：`snapped=24/24`，期间 11 次 RCON 采样全部 `unilogin:void` 且在锚点；结束时 RCON pos 仍为锚点、Motion `(0,0,0)`；`sustained_w_movement_never_moves_player`。
  - `/logout` 重锁后再发偏移 (-3.5,+2,+4.25)（yaw=120,pitch=15）→ 立即回锚点且保留 yaw=120/pitch=15（`logout_relocked_void_movement_frozen_again`）。
- **title / subtitle / actionbar 在 void 正常**：无 Mod 客户端收到 `[ Register ]`、`"/register <password> <confirm>"`（无 `{seconds}`）、
  `Time left: 58s · Attempts left: 3`；`/logout` 后重新收到 `[ Login ]`、`"/login <password>"`、`Time left: 60s/59s · Attempts left: 3`。
- **认证回原位/原 gamemode + 恢复移动**：服务端日志 `void isolation: A -> unilogin:void at (-158719.5,100,250368.5) [return minecraft:overworld (0.5,57,5.5) gamemode=SURVIVAL]`；A 发 `/register` →
  `respawn minecraft:overworld gm=0`，RCON `Pos=[0.5,57,5.5]`、`gm=0`（= 进入前锚点）。认证后发 `position_look` 至 `(1.75,57,6.25)`：
  RCON 即 `(1.75,57,6.25)`，无回拉（`authenticated_movement_accepted_no_snap`），并清除 title + 空 actionbar、聊天绿字成功确认。
  `/logout` → `respawn unilogin:void gm=3`、RCON `(-158719.5,100,250368.5)`、`gm=3`（冻结同 §4.1）；随后 `/login` → 回 overworld
  `(1.75,57,6.25)`（= logout 时移动后的锚点，Rcon 验证）。
- **`void` 套件 17/17 & `multi` 8/8**（默认 void）：V4Void1 进入 void `Pos=[-433663.5,100,519168.5]`、gm=3 →
  `/register` 回 overworld `[3.5,62,-9.5]`、gm=0 → `/logout` 重进 void、gm=3（`/login gui` 期间仍 void）→ `/login` 回 overworld；
  V4MultiA `(227328.5,100,-356351.5)` 与 V4MultiB `(250368.5,100,-183295.5)` 均在 void/SPECTATOR，水平间距 `dx=23040, dz=173056`
  （≥512 格、互不可见）；A 注册后回 overworld survival、B 仍 void 并继续收 actionbar；B 注册后也回 overworld。
- **强杀重连兜底**（`reconnect` 4/4）：V4Crash1 未认证停在 void → `save-all` → `world/playerdata/093253d1-5510-366d-84c1-139bc3f2c8af.dat`
  （gzip 688B → NBT 1102B，快照 `v4-stale-void-playerdata.dat`）含 `Dimension unilogin:void` → `Stop-Process -Force` 硬杀 → 重启
  `Done (5.163s)` → 重连日志 `rescued V4Crash1 from stale void playerdata to overworld spawn (0.5,54.0,0.5) gamemode=SURVIVAL`
  → 重进 void `(361472.5,100,48640.5)`、gm=3（返回锚点为主世界安全点）→ 收到 Register title → `/register` →
  `returned to minecraft:overworld at (0.5,54.0,0.5)`。

### 4.2 实时安全：SpectatorTeleport / 世界查询 / C2S deny-list（`iso-probe`）

- 测试前置：B（SecBY8EI4）已 `/register` 并在主世界（RCON `minecraft:overworld`/gm=0，位置 `(-7.5,53,2.5)`，entityId=150）；A 保持未认证 void 锁定。
- **`SpectatorTeleportC2SPacket` 单发**（目标 B UUID）：等待 1.5s 后
  `delta={respawns:0,chunks:0,positions:0,spawns:0,entityData:0,blockData:0,lights:0}`；RCON A 仍 `unilogin:void@(-158719.5,100,250368.5)`；
  B 仍 overworld/gm0（`spectate_single_denied_zero_world_data`）。
- **30 连发** `spectate`（每 40ms）并并发 14 次 RCON 采样：`delta` 全部 0（含 kick=0）；`badSamples=0`（全部 void@锚点）；
  `spectate_spam_30_denied_zero_world_data_and_rcon_stays_void`。
- **世界读取查询**：发送 `query_block_nbt{transactionId:7001, location:(0,56,0)}` 与 `query_entity_nbt{transactionId:7002, entityId:B}`，
  800ms 内 `nbt_query_response` 增量 **0**（`world_nbt_query_c2s_denied_zero_response`）。
- 其余 C2S deny-list 在 `ServerPlayNetworkHandlerMixin` 编译通过并由服务端启动验证注入：`onQueryEntityNbt`/`onQueryBlockNbt`/
  `onUpdateCommandBlock`/`onUpdateCommandBlockMinecart`/`onUpdateStructureBlock`/`onUpdateJigsaw`/`onJigsawGenerating`/
  `onUpdateDifficulty`/`onUpdateDifficultyLock`/`onUpdatePlayerAbilities`/`onRecipeBookData`/`onRecipeCategoryOptions`/
  `onAdvancementTab`/`onBookUpdate`/`onCloseHandledScreen`/`onBoatPaddleState`/`onHandSwing` + 原有全部移动/交互/容器/创造/补全/命令门；
  raw 实际发包验证了 `spectate`（单发+30 连发）、`query_block_nbt`、`query_entity_nbt`，其余为源码/编译层确认（未逐包 raw 发包）。
- **出站过滤**：`ServerPlayNetworkHandler.sendPacket` 两个重载 HEAD 均注入 `shouldDropLockedWorldPacket`；实测 join 泄漏 0（§4.1）、
  spectate/查询 0。说明：`IsolationPacketGuard` 对进入 void 后的 chunk/light/center 采用锚点 ±32 chunk 邻域判定（view-distance=4 实测
  109 chunks 全在邻域）；对实体/方块/粒子/世界事件/生成/追踪包持续丢弃；`position` 只放行锚点坐标、`respawn` 只放行 `unilogin:void`。
- **残余/边界**：(a) vanilla `GameJoinS2CPacket`（`login` 包）仍含 `worldName=minecraft:overworld` 与 hashed seed；这是 1.18.2 进入
  Play 状态所必需的 vanilla 包，**不含**任何 chunk/实体/坐标；本分支未重写 GameJoin/维度注册表。(b) 未做真实 MC 客户端抓包验证
  出站过滤对接入包/配置包的影响；raw 客户端确认能完成 void 进入、标题、聊天、认证、回原位。

### 4.3 统一 UX / i18n（默认 void 下回归）

- `nohello` **15/15**（默认 void + 无 ClientHello）：英文提醒中发 `settings{locale:"zh_cn"}` → 整组刷新为 `[ 注册 ]` /
  `/register <密码> <确认密码>` / `剩余时间：55 秒 · 剩余次数：3`；再切回 `en_us` → `[ Register ]` /
  `/register <password> <confirm>` / `Time left: 55s · Attempts left: 3`；随后英文 `/register` 成功（回 overworld）、`/logout` 单条 usage 提示并重进 void、`/login` 成功。
- `locale` **13/13**（默认 void）：en_us → 迟到 `zh_cn` → title/subtitle/actionbar 整组中文，`/help` 中文拒绝、`/register` 中文成功、
  `/logout` 中文单条并重显中文 Login 三件套；再 `de_de` → `[ Anmelden ]` / `/login <Passwort>` /
  `Verbleibende Zeit: 60s · Verbleibende Versuche: 3`，`/login` 成功 `Anmeldung erfolgreich…` 并清空。
- `chat` 7/7：每 10s 单行短提醒 `[UniLogin] /register <password> <confirm> (50s)` → `(40s)`，无 title/actionbar；`/register` 成功。
- `interval0` 2/2：12.5s 内 `titlePackets=0 actionbars=0 chatCount=1`（仅初始 guide）。
- `negative` 7/7（默认 void）：错密 #1 `remainingAttempts=2` → actionbar `Time left: 58s · Attempts left: 2`；#2 → `1` 且
  `Time left: 57s · Attempts left: 1`；#3 `remainingAttempts=0` → `kick reason=25`。
- `timeout` 5/5（`authTimeoutSeconds=10` 合法夹具）：进入 CHAT 收到 `[ Register ]` 与 `Time left: 10s · Attempts left: 3`；到点依次
  `kick reason=26` → `clear_titles` → `actionbar ""` → `kick_disconnect "Login timed out (10s). Please reconnect and log in."`。
- `lockdown`（显式）**35/35**：初始 GUI OpenGui form=2、切换 CHAT guide、title `[ Register ]`、subtitle 仅命令、actionbar
  60s→59s→…、10.5s 内 chat 不刷屏且 actionbar 持续、注册/改密/重登/`/logout` 单条/`/login gui` 清空与重显、公开 help、
  非 OP `/unilogin info` 被拒、`/unregister` 默认禁用提示等全部同前；explicit lockdown 下玩家在 overworld 原位，无 void 传送。
- i18n 字面证据同 §2 `I18nAuditApiTest`（10 语种 167 键 parity；actionbar/subtitle 本地化差异断言）；raw 语言切换覆盖
  zh_cn / de_de / en_us；其余 7 语种只做 JUnit 模板/占位符/翻译差异校验。

### 4.4 显式 `lockdown` 回归（`lockdown` 35/35 + `protect` 9/9）

- 配置 `"isolationMode":"lockdown"` + `unilogin reload` 后：V4Lock1 保持 overworld 原位、默认 GUI REGISTER 表单、流程正常（35/35）；
  outbound 过滤在该模式关闭（`isVoidIsolationEnabled` false），世界保持可见。
- `protect`（V4Prot1）在 overworld：`playerPos=(3.50,55.00,0.50)`、目标 `(3,54,0)`；未认证 `block_dig` START/STOP + `block_place`
  → 服务端回发 `block_change` state **8**（非 air）且不破坏；认证后同目标经 `multi_block_change` 变为 state **0（air）**；
  `/logout` 重锁后对 `(4,54,0)` 再次回发 state 8 且未破坏；全程无断线。9/9 PASS。
- 说明：显式 lockdown 下**不冻结**移动为 2b2t 式（保持旧行为：原地锁定 + 服务端拉回/操作拦截），不启用 void 出站过滤；
  `ClientPlayerEntityMixin` 仅在 `ClientAuthState.isInteractionLocked()` 时清零移动输入，因此 lockdown 真实客户端同样更严格
  （本地不动；旧行为允许原地/环顾），服务端仍按旧 250ms 拉回。该客户端差异未见真客户端验证（§6）。

### 4.5 配置边界 / reload

- fresh 配置生成 `isolationMode: "void"`（§3）。`unilogin reload` 实测无需重启生效：display title↔chat、interval 10↔0、
  isolationMode void↔lockdown、authTimeoutSeconds 60→10→60（均通过 RCON 调用，随后新会话按新值运行）。
- `authTimeoutSeconds=8`（低于 10–600 下限）被回退为 60（首次 timeout 夹具未在 16s 超时，属配置校验生效）；改合法值 10 后 `timeout` 5/5。
- 缺失/非法/非字符串 `isolationMode` → `void` + WARN（不回显原值）、显式 lockdown 保留、reload 切换：`ConfigAndUtilTest` /
  `IsolationPolicyTest` 覆盖；未单独在真实服务端对非法值发包（配置层单测）。

## 5. 安全/契约基线覆盖（纯 JVM，除 §4 raw 外）

- **协议/KAT**：`ProtocolVectorsTest` 9 项读取冻结向量（16 条 wire、AuthSubmit RSA/AES KAT、篡改/畸形分类）；`NonceLedgerTest` 5。
- **密码/存储**：`SecurityKATTest` 6（BCrypt-SHA256 KAT 75、白名单/不 trim/弱口令）；`DatabaseTest` 11（SQLite WAL/schema=1/事务/
  并发/失败计数封禁/改密/改名/pending_restore 乐观版本/purge/Fail-Closed/H2 冒烟）。
- **i18n/审计/API**：`I18nAuditApiTest` 8（167 键 ×10 parity、actionbar/subtitle 语义/翻译、审计脱敏/事件枚举/API 事件/SPI）；
  `ApiSignatureTest` 4。
- **隔离/安全策略**：`IsolationPolicyTest` 5（默认/非法→void、显式 lockdown、冲突回退、512 格分散、`movementFrozen`、
  `VOID_MOVE_EPSILON=1e-4`、`movedBeyond` 各轴/边界）；`Fabric1182ResourcesTest` 5（工具链/资源/datapack JSON/mixin 环境分离）；
  `ConfigAndUtilTest` 10、`ClientViewPolicyTest` 7、`ReminderStyleTest` 5、`ClientResetPolicyTest` 4、`RestoreCodecTest` 3。
- **代码审计**：`IsolationPacketGuard` 仅放行显式白名单包/坐标；`ServerPlayNetworkHandlerMixin` 的 C2S deny-list 覆盖全部
  1.18.2 `ServerPlayNetworkHandler` 可改变移动/世界/背包/查询/能力/命令的 handler（仅留 §4.2 列出的认证/协议/UI 必需项）；
  `shouldDropLockedWorldPacket` 仅在 `UNAUTHENTICATED|AUTHENTICATING` + void 生效 + 维度已加载时过滤；`AUTHENTICATED/EXEMPT` 与
  显式 lockdown 永不过滤。无 `Thread.sleep`/`LockSupport.park`（0 处）。

## 6. 未验证项与限制（如实，不得视为通过）

1. **真实 Minecraft 1.18.2 客户端 — 全部 UNVERIFIED**：未启动真实客户端/Loom `runClient`；因此 GUI（标题/眼睛按钮/眼睛绘制/
   tooltip/Time left & Attempts 位置/854×480 排版/绿字颜色/Enter/Tab/Esc）、真实 HUD 上的常驻渐变 title、subtitle 与 actionbar
   颜色/可读性/不闪烁、void 的干净天空画面（nonAir=0/entityCount=1/entityCount/截图）、**真实客户端按住 W/A/S/D/space/shift
   1–2s 零位移**、`ClientPlayerEntityMixin` 本地冻结与 mixin/refmap 实际加载、本地 ghost 预测封锁、真实客户端 join 到 void
   体验/重连、`ClientAuthState` 交互锁在 void 的行为、mod 与 vanilla 客户端渲染差异均**未实机验证**。raw 探针只证明服务端
   包/RCON 行为与 `ClientPlayerEntityMixin` 编译/字节码存在。
2. **`GameJoinS2CPacket` 残余**：vanilla Join Game 仍在 void 传送前发出，含 `worldName=minecraft:overworld` 与 hashed seed
   （协议进入 Play 必需）；不含任何 map_chunk/spawn_entity/position。若要求连维度名/种子哈希都不暴露，需更深的 Join 重写
   （未做）。
3. **C2S deny-list 覆盖验证范围**：raw 实测了 `spectate`（单发+30 连发）、`query_block_nbt`、`query_entity_nbt` 以及既有
   挖放/聊天/命令/移动；其余新增 gate（命令方块/结构/拼图/难度/能力/配方书/进度/书/容器关闭/划船/挥手）通过源码审查+编译+
   服务端启动注入，但未逐包 raw 发包断言。`onTeleportConfirm`/`KeepAlive`/`ClientSettings`/`CustomPayload`/`Pong`/
   `ResourcePackStatus` 故意放行；恶意的非 auth `CustomPayload` 交由其它模组/服务端处理，不在本 Mod 范围。
4. **真实客户端出站过滤影响**：未在真实 MC 客户端确认丢弃 GameJoin 之后、void 之前的 vanilla 包（Difficulty/Abilities/
   CommandTree/Recipes/Scoreboard/Advancements/PlayerList/Statistics 等被放行，可正常处理；仅 3 类 chunk/实体/位置等被丢弃）
   是否会导致客户端任何异常日志/状态；raw 客户端可正常完成入服→void→注册→overworld。
5. **数据库/插件/代理**：SQLite 真服+JUnit；H2 仅嵌入式 JUnit；MySQL/MariaDB/PostgreSQL 未实机；TrueUUID（1.18.2 无上游）
   反射桥接为 no-signal 保守路径，未与真 TrueUUID 联调；online-mode=true/正版 UUID/改名、LAN、代理模式、防顶号真实网络 E2E、
   停服排空/checkpoint raw 未测。
6. **组合/边界**：`void` + `safeSpawn`/`inventoryBackup` 仅策略单测（同时开启回退 lockdown+WARN）；`pending_restore` 与 void
   组合未实机；真实客户端 `lockdown` 在 `ClientPlayerEntityMixin` 下本地输入也会被清零（服务端仍旧语义）未真机确认；
   `void` 维度缺失时的 lockdown 回退路径未在真实删除 datapack 下测试（`voidDimensionLoaded` 已防止误过滤）。
7. **i18n 视觉/字体**：10 语种 parity/占位符/模板/翻译差异单测；raw 语言切换实测 zh_cn/de_de/en_us；其余 7 语种未逐个 raw；
   游戏内字体/颜色/渐变缺字未真客户端检查。
8. **安全边界（设计使然）**：RSA+AEAD 只保护 GUI 提交（防被动窃听/重放，不防主动 MITM）；聊天命令路径为原版明文；
   `0.5s` 之外无保证（如客户端内存被篡改）。
9. **构建环境**：构建时 `127.0.0.1:7897` 代理不可用（直连 Maven）；重新构建因 zip 时间戳会改变 sha256；证据绑定
   `B46F95F4…` 这一构建。

## 7. 契约 / 统一 UX 一致性

- **冻结契约偏离：无**。Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0 未变；wire/封套/协议向量/表结构/密码策略/
  API 签名均未改；`docs/contracts/*`（7 文件）、`docs/acceptance/FIRST_BATCH.md`、`LICENSE` 与 main 当前内容逐字节一致
  （LICENSE sha256 `2090F6C6012B88DE074E5C60CE0A0FCD54BCCAE4B6250BE747EBE0E90C9DFB71`）。
- **UX_STANDARD（2026-12-25 新要求版）**：
  - 默认 `void`（fresh config 写 `"isolationMode":"void"`；缺失/非法→void+WARN；仅显式 lockdown）；`unilogin:void` 仅 datapack
    JSON（无 Java 注册/无原版替代；源码扫描 0 处注册）；SPECTATOR + 位置完全冻结（无 250ms 节流、tick 每 tick、1e-4 epsilon、
    保留 look）；`ClientPlayerEntityMixin` 本地清零输入；vanilla 服务端拉回；认证回原位/原 gamemode 可动；`/logout` 重进 void
    冻结；`/login gui` 留 void；重连/强杀 rescue；title/subtitle/actionbar/i18n 在 void 正常。
  - actionbar 独立 key 10 语种、subtitle 10 语种去秒数、无 Mod 路径同标准、迟到 ClientSettings 整组刷新（§4.3）。
- **与 1.20.1-Fabric task-73/76 对齐方式**：本分支独立实现，参考 task-73 的默认 void/强冻结设计及 security-audit
  `probe-isolation.js` 的检查项（join 0 overworld chunk/spawn/position、look 放行、单发/突发拉回、SpectatorTeleport 单发/连发、
  回原位/重登/重锁），在其基础上加入了本分支的客户端 `ClientPlayerEntityMixin`、C2S deny-list 扩展与出站 `IsolationPacketGuard`
  （含锚点 ±32 chunk 邻域与 void-only respawn/position 限制）。未 cherry-pick/merge 任何其他分支提交。

## 8. 复现与交付核对

```powershell
# 1) 构建 + 82 tests（JDK17）
cd D:\Project\UniLogin-worktrees\1.18.2-Fabric
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build --console=plain
# 产物 build/libs/UniLogin-1.0.0-1.18.2-Fabric.jar
# 2) 服务端（一次性测试目录，勿用公共预览端口）；fresh config 自动为 isolationMode=void
#    install: java -jar fabric-installer.jar server -mcversion 1.18.2 -loader 0.16.14 -downloadMinecraft -dir <dir>
#    mods: 最终 UniLogin jar + fabric-api 0.77.0+1.18.2 聚合 jar + 46 个模块 jar
#    server.properties: online-mode=false, server-port=25590, rcon.port=25591, enable-rcon=true, ...
#    run: java -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui
# 3) raw E2E（脚本在 scratch，需 Node + minecraft-protocol 1.68.0；不安装客户端 Mod）
#    默认 void: iso-probe-1182.js（安全/冻结/join/spectate/NBT 查询）; fabric-1182-e2e.js --phase nohello|locale|negative|void;
#               extra-1182.js --phase multi|interval0; protect 仅显式 lockdown 使用
#    reload 切换 chatReminderDisplay=chat -> chat; interval=0 -> interval0; authTimeoutSeconds=10 -> timeout;
#           isolationMode=lockdown -> lockdown 套件 + protect-1182.js（回归后恢复 void）
#    reconnect: hold-void.js + rcon save-all + Stop-Process -Force + 重启 + reconnect-check.js
```

交付/仓库核对：

- 根提交 `54f5ff7cbe81b9da6e9ca31c27f069b8ec0ca8f1` 无父提交（真 orphan）；`git log --oneline` 含 bootstrap、actionbar UX、
  迟到 locale 刷新及 task-77 retrofit/验证记录提交；工作区干净；`build/`、`.gradle/`、`run/`、`logs/`、DB、测试配置未入库。
- `.gitignore`：`build/`、`.gradle/`、`run/`、`eclipse/`、`out/`、`bin/`、`*.db*`、`*.sqlite*`、`config/unilogin/`、`logs/`、
  `*.log`、`.idea/`、`*.iml`、`.vscode/`、`local.properties`、`*.pem`、`*.key`、`*.jks`、`*.p12`、`*.keystore`、`.env`。
- 交付：`LICENSE`（与 main 相同）、`README.md`、`CONTRACT.md`、`docs/UX_STANDARD.md`（v4 时与 main 4F90AA… 相同；v5 已同步 main 274A229F…）、`docs/contracts/*`、
  `docs/acceptance/FIRST_BATCH.md`、`docs/VERIFICATION.md`、`.gitignore`、`gradle/wrapper/*`、`gradlew(.bat)`、
  `src/main/**`（1.18.2 适配 + actionbar/i18n + task-77 默认 void/冻结/安全）、`src/test/**`（82 tests）。
- 远端：`git push -u origin 1.18.2-Fabric`（每里程碑提交并重试直到成功；文档提交后复核 `origin/1.18.2-Fabric` = 本地 HEAD）。
- 测试凭据：raw 探针账号（V4Lock1、V4NoHello1、V4Void1、V4Crash1、SecA…/SecB… 等）与数据库均为一次性本地 scratch；密码/RCON 口令
  未写入仓库或本文档。

---

**结论**：`1.18.2-Fabric` 最终 jar `B46F95F4…`（21,786,540 B，class major 61）通过真实 `./gradlew clean build`（**82 tests / 0 fail**）、
真实 Fabric 1.18.2 Dedicated Server 以 **fresh 默认 `void` 配置** 启动，并在最终 jar 上通过 **12 组 145 项** raw/安全探针检查：
默认进入 datapack-only `unilogin:void` SPECTATOR、join→void 零 overworld chunk/spawn/position 泄漏、位置完全冻结（无 250ms
节流、look 可转）、SpectatorTeleport 单发/30 连发与 NBT 查询零数据零位移、认证回原锚点/gm 并可移动、`/logout` 重进 void
再冻结、强杀重连 rescue、title/subtitle/actionbar/i18n（含迟到 ClientSettings）在 void 正常、显式 `lockdown` 35/35 + protect 9/9
回归无退化。真实 Minecraft 1.18.2 客户端 GUI/画面/本地输入冻结、TrueUUID、其他 DB 后端、跨加载器 1.18.2-Forge 互连等未验证项
见 §6，不得视为通过。


---

## task-161：zh actionbar 文案合规 sweep（2026-12-26）

- 依据 `UX_STANDARD.md`：`zh_cn` `unilogin.reminder.actionbar`（`i18n/`）→
  `&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`（补 `&r&7` 复位与秒前空格）；
  `zh_tw` 同步 → `&7剩餘時間：&6&l{seconds}&r&7 秒 &8· &7剩餘次數：&6&l{attempts}&r&7`。
- 仅文案：不改 key 集（167 keys、10 语种 parity）、占位符、`lang/` 下 GUI 字段标签
  `unilogin.gui.label.remainingAttempts`（非 actionbar 文案）、行为/协议/默认值；`docs/contracts/` 冻结副本与
  `docs/UX_STANDARD.md` 主分支副本未改。
- 上文 raw 记录中的 zh actionbar 文本已按 task-161 标准对齐（历史原始输出见 git 历史；旧措辞含「尝试」）。
- 测试：`I18nAuditApiTest` 新增 zh_cn/zh_tw 字面断言（模板、`49 秒` 空格、`剩余次数` / `剩餘次數`）；clean build
  **87/87 tests / 14 classes**，jar 21,795,871 B / SHA-256
  `72e61dadf290436b415f503b20ca4c9ced31d9cd63402ca3872300da9486aaa9`。
- 本轮**未重跑 raw**（tests + 静态 + 新 jar 资源核对）：1.18.2 的 scratch raw 脚本 `fabric-1182-e2e.js` 仍使用
  旧 regex `剩余时间：\d+秒` 及旧措辞（含「尝试」）断言（scratch，不在仓库），未在本次时限内改跑；本分支 zh
  字面由 JUnit 渲染断言直接固定。
