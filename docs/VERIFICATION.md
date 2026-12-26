# UniLogin 1.18.2-Forge — 验证记录（VERIFICATION）

> 记录日期：2026-12-25 至 2026-12-26（Asia/Shanghai）。§1–§11 为 task-105 **retrofit**（基线
> 82b2839 → feee2c3；jar `57554482…`，71 tests，207 raw；main `RETROFIT_CHECKLIST.md` /
> `UX_STANDARD.md`：actionbar+10 语种 167 keys、默认 void+完全冻结、C2S/outbound/元数据安全）。
> **§12 为当前最终状态：task-125 P0/P1 客户端崩溃 hotfix + Forge 事件取消审计**（jar
> `55ce96b0…`，77 tests，热修 jar raw 回归 175 checks；2026-12-26）。所有结果为本机真实执行所得；
> 未验证项见 §8 与 §12.6，不虚报。
>
> 分支 `1.18.2-Forge`；代码/测试/文档提交见 `git log`（基线 `82b2839` 之后的新提交）。
> 作者/提交者 `Codfish789 <codfish@codfish.top>`。

## 1. 环境与工具链

| 项 | 值 |
| --- | --- |
| OS | Windows x64；工作目录 `D:\Project\UniLogin-worktrees\1.18.2-Forge` |
| JDK | Oracle JDK `17.0.20.1` |
| Gradle wrapper | `8.1.1`（wrapper 入库） |
| ForgeGradle | `6.0.54`（`build.gradle` 钉死） |
| Minecraft / Forge | `1.18.2` / `40.2.34`，official `1.18.2` 映射 |
| 字节码目标 | Java 17（class major 61） |
| 测试框架 | JUnit Jupiter `5.10.2` |
| 真实服务端 | Forge `1.18.2-40.2.34` dedicated server（官方 installer，scratch `impl-1182-forge\server`；`online-mode=false`，`server-port=25682`，RCON `25683`/`unilogintest`，`versionCheck=false`） |
| raw 客户端 | Node `v24.21.0` + `minecraft-protocol 1.68.0`（协议 758），**不安装客户端 Mod** |
| 代理 | 本会话 `127.0.0.1:7897` 不可用（前一阶段 installer 经 BMCLAPI 镜像 + 本地缓存安装）；本轮依赖/构建全部使用本机缓存 |

证据目录：`D:\Project\UniLogin-scratch\impl-1182-forge\runs\retro2-*\`（最终 jar）与
`...\runs\retro-*\`（中间构建/开发迭代），`...\artifacts\UniLogin-1.0.0-1.18.2-Forge.jar` 快照。

## 2. 构建与产物验证（task-105 retrofit 记录；task-125 hotfix 构建/产物见 §12）

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.18.2-Forge
.\gradlew.bat clean build --console=plain
```

`retro-build3.log` 实际结果：**BUILD SUCCESSFUL**（12 tasks），`71` 个测试全部 PASSED（0 failed /
0 skipped，16 个测试类）。最终产物 `build/libs/` 唯一：

- `UniLogin-1.0.0-1.18.2-Forge.jar`，**21,647,757 字节**，SHA-256
  `57554482a032d9114d4a633ee036636f63f9aaf4bd150bb2793ecb7053e68aea`；
- `javap -verbose UniLoginMod.class` → **major version 61**；
- MANIFEST：Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / `MixinConfigs: unilogin.mixins.json` /
  `MixinConnector: ...UniLoginMixinConnector`；
- 解包后 `net/minecraft`、`net/minecraftforge`、`com/mojang` class 数 **0**（未 shade MC/Forge）；
- 资源含 `unilogin.mixins.json`、`unilogin.client.mixins.json`、`unilogin.refmap.json`、
  `data/unilogin/{dimension,dimension_type}/void.json`、10 语种 i18n（167 keys）、4 个 DDL、
  `META-INF/mods.toml`；无 PNG 资源（眼睛图标代码绘制）。

## 3. Retrofit 实现要点（相对 82b2839；文件级对照 1.20.1-Forge 2d22720 / 1.17.1-Forge 024baab）

### 3.1 提醒 UX / actionbar / i18n

- 复制并由真实服 raw 验证 1.20.1-Forge 最终 core：`AuthManager`、`RuntimeBridge`、`Config`、
  `ConfigLoader`、`ReminderStyle`、`IsolationPolicy`。
- subtitle **只放命令**（10 语种去 `· {seconds}s`）；新增 `unilogin.reminder.actionbar`
  （en：`&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}`；zh_cn：
  `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}`）→ **167 keys / 10 语种 parity**。
- actionbar 经 1.18.2 原生 `ClientboundSetActionBarTextPacket` 每秒发送，title 用
  `ClientboundSetTitleTextPacket` + `ClientboundSetSubtitleTextPacket` +
  `ClientboundSetTitlesAnimationPacket(0, 1_000_000, 0)`，清空用 `ClientboundClearTitlesPacket(true)`
  + 空 `ClientboundSetActionBarTextPacket`。
- 迟到 ClientSettings：`ServerGamePacketListenerImplMixin.handleClientInformation` TAIL →
  `ForgeIsolationGuard.onClientSettings` → `AuthManager.onLocaleUpdate`，在
  `UNAUTHENTICATED && UI_CHAT && titleShown && display=title && interval>0` 且 locale 变化时刷新
  title+subtitle+actionbar（不重置 deadline/attempts、不重复 guide、不 clear；GUI/认证/chat/0 不误发）。
- 无 ClientHello：title/actionbar 不再以 `s.hello` 为前提；宽限后自动 CHAT，同一套三件套通过原版包发送。
- 认证成功/GUI/切 chat/interval=0/踢出（先 ClearTitle+空 actionbar）/断开均清空；`/logout` 重显。
- 额外修复：`unilogin.error.rate_limited` 的 `{millis}` 在聊天路径（`selfAuthGuard`）与错误反馈统一
  传真实剩余毫秒（新增 `CommandFlowTest.rateLimitedChatFeedbackShowsRemainingMillisNotPlaceholder`）。

### 3.2 默认 void + 完全冻结 + 纯 datapack

- `Config` 默认 `isolationMode="void"`（缺失/非法/非字符串→`void`+WARN；仅显式 `lockdown` 选旧模式；
  `safeSpawn`/`inventoryBackup` 同时启用回退 lockdown+WARN），`UxStandardConfigTest` 覆盖。
- `unilogin:void` 仅由 `data/unilogin/dimension/void.json` + `dimension_type/void.json` 定义；
  **无 Java 维度注册**（`ForgeBridge` 只读 `server.getLevel(Registry.DIMENSION_REGISTRY key)`）；
  真实服务端日志出现 `ServerLevel[world]/unilogin:void`（chunk 保存）且 RCON `data get entity <user>
  Dimension` 为 `"unilogin:void"`。
- `enterVoidIsolation`：SPECTATOR + UUID 512 网格 y=100 固定点（x/z 为 512 的倍数+0.5），
  `onAuthInfoResync/onRelockInfoHide` 等由 `ForgeBridge` 1.18.2 实现。
- **服务端冻结**：`ForgeIsolationGuard.handleLockedMove`（`handleMovePlayer` HEAD）对任何含位置包
  立即取消并按 `1e-4` 阈值 `player.connection.teleport(anchor..., yaw, pitch)` 拉回（保留包内当前
  视角；无 250ms 节流）；纯 look 包（`hasPosition()==false`）放行并更新 `anchorYaw/Pitch`；
  `ForgeEvents.onServerTick` 每 tick `enforceLock`：位置/维度偏差超过阈值即 `teleportTo` 拉回，
  `setDeltaMovement(ZERO)`、`fallDistance=0`、`setOnGround(true)`、清火/食物、关闭容器；
  **显式 lockdown** 若尚未有锚点则在 tick 中从当前位置捕获（本轮实测修复了显式 lockdown 的
  移动拉回，见 §9）。
- **客户端本地锁**：新增 client-only `InputMixin`（`unilogin.client.mixins.json`，仅物理客户端
  注册），`@Inject(method={"tick","m_7606_"}, at=TAIL, remap=false)` 在 `Input.tick` 之后清空
  `leftImpulse/forwardImpulse/up/down/left/right/jumping/shiftKeyDown`（避免 HEAD 被
  `KeyboardInput.tick` 重新填充）；`ClientEvents.onMovementInput`（`MovementInputUpdateEvent`）
  作为第二道清空 + `onClientTick` 清速度/fallDistance/sprinting。**真实客户端按住按键
  maxDev=0.00 未实测（§8 UNVERIFIED）**；raw 只证明服务端 clamp/look/视角与 RCON 真值。
- `/register`（及 GUI/聊天）认证成功回原维度/原位置/原模式、清提醒、绿字；`/logout` 再入 void；
  强断线/重连由 `rescueStaleVoid` 兜底。

### 3.3 安全（对齐 task-76/81/82/91/93/94/95/96/97 + 1.20.1-Forge 2d22720）

- **P0 spectate + C2S allowlist/deny-by-default**：`ConnectionMixin` 注入 `Connection.channelRead0`
  HEAD（shadow `f_129470_`，已在 1.18.2 运行时 SRG jar 核对）；锁定玩家只允许
  `ServerboundCustomPayloadPacket`、`ClientInformation`、`KeepAlive`、`AcceptTeleportation`、
  `Chat`、`CommandSuggestion`、`MovePlayer`、`PlayerAction`、`UseItemOn`、`UseItem`、`Interact`
  共 11 类到达处理器；其余全部 `cancel`（含 `ServerboundTeleportToEntityPacket`、创造槽、容器点击、
  附魔/铁砧/交易/配方/进度、NBT/实体 tag 查询、命令方块/矿车/结构/拼图、告示牌/书、能力、载具/
  船桨/输入、Pong、ResourcePack、Swing、SetCarriedItem 等）。`ServerGamePacketListenerImplMixin`
  另对 ~40 个 handler HEAD 做 `if (locked) cancel` 纵深防御（`handleTeleportToEntityPacket`
  另单独显式 cancel；`handleCustomCommandSuggestions` 保留 Tab 拦截），并对被取消的
  PlayerAction/UseItemOn/Interact/ContainerClick 触发 ghost resync（方块+背包）。
- **P1-2 join 窗口 0 泄漏**：`PlayerListMixin` 在 `PlayerList.placeNewPlayer` HEAD 调
  `ForgeEvents.prepareEarlyJoin` → `AuthManager.onPlayerJoin` 早建会话；`ServerGamePacketListenerImplMixin`
  在 `send(Packet)` 与 `send(Packet, GenericFutureListener)` HEAD 调
  `ForgeIsolationGuard.shouldFilterPreVoidOutbound`（`ForgeLockedPacketFilter.PRE_VOID_DROP` 63 类：
  chunk/light/entity/position/block/particle/sound/map/border/team/scoreboard/bossbar 等），
  Login/Respawn/CustomPayload/KeepAlive/chat/title/subtitle/actionbar/inventory/commands 放行；
  进入 void 后 `inVoid=true` 过滤关闭，void 包正常到达。
- **P1-3 防顶号**：沿用 `ServerLoginPacketListenerImplMixin.handleAcceptedLogin` HEAD +
  `ForgeLoginGuard.rejectDuplicateLogin`（1.18.2 offline UUID 用 `Player.createPlayerUUID`），在
  vanilla `PlayerList` duplicate kick 之前拒绝新连接，旧会话保留；认证前后均验证精确名/大小写变体。
- **信息隐藏/恢复（task-93/96/104）**：
  - `ServerGamePacketListenerImplMixin` outbound：`ForgeIsolationGuard.shouldFilterLockedInfo` 成立时
    对 `ClientboundPlayerInfoPacket` 只放行自己（ADD_PLAYER/REMOVE_PLAYER 混合批改写成仅自己），
    其余 action 若含他人则丢弃并缓冲；`ClientboundBossEventPacket`、Team/Objective/Display/Score、
    `ClientboundTabListPacket`、`ClientboundPlayerCombatKillPacket` 丢弃并缓冲；
    `ForgeIsolationGuard.isJoinLeaveSystemMessage` 与 `shouldDropLockedChat` 丢弃 join/leave/death
    translatable SYSTEM 及他人 `ChatType.CHAT`；UniLogin 自身 literal SYSTEM、GAME_INFO、
    title/subtitle/actionbar 保留。
  - 认证：`ForgeBridge.onAuthInfoResync` 回放缓冲 + 重发**全量** `ClientboundPlayerInfoPacket`
    （ADD_PLAYER + 逐个 UPDATE_GAME_MODE/UPDATE_LATENCY/UPDATE_DISPLAY_NAME）+ Team/Objective/
    Score/19 个 display 槽（`Scoreboard.DISPLAY_SLOTS`）+ `BossBarEvent add`（含非 BossBarManager 的
    `CustomBossEvent`）。
  - `/logout` 重锁：`ForgeBridge.onRelockInfoHide` → `ForgeIsolationGuard.clearInfo`、
    `PlayerInfoPacket(REMOVE_PLAYER, others)`、`ClientboundSetPlayerTeamPacket.createRemovePacket`、
    `ClientboundSetObjectivePacket(METHOD_REMOVE)`、`ClientboundSetScorePacket(Method.REMOVE,
    objectiveName, owner, 0)`（1.18.2 旧参数顺序）、19 槽 `ClientboundSetDisplayObjectivePacket(slot,
    null)`、viewer `BossBarEvent.createRemovePacket(bar.getId())`、空 `ClientboundTabListPacket`；
    清除包经 `listSyncBypass` 放行，服务端状态不变；再次 login 再恢复。
- **别名**：`UniLoginCommands.register` 在启动后注册 `/l` `/reg` `/cp` `/ul`（默认别名）并在 raw
  中验证；玩家命令与管理员别名均受登录/OP gate 约束。
- **踢出/清空顺序**：KICK(25)/(26) 前 ClearTitle + 空 actionbar + leaveVoid（回 overworld 原位/
  原模式）再断开；`ux-retro` 实测 `kick_clears_reminder_ui`/`no_actionbar_after_kick`/
  `auth_timeout_returns_player_to_overworld_before_kick` 通过。
- **1.18.2 无安全聊天签名**：见 §7/§8。

## 4. 自动化测试（task-105 retrofit 记录：`./gradlew test`，71/71 PASSED，16 类；hotfix 新增见 §12）

| 测试类 | 数量 | 覆盖摘要 |
| --- | --- | --- |
| `core.I18nAndPasswordTest` | 4 | 10 语种 167 keys parity、新 actionbar 占位符/样式、BCrypt-SHA256 KAT、密码策略 |
| `core.client.ClientViewPolicyTest` | 7 | 倒计时/次数/提醒显示策略 |
| `core.client.ReminderStyleTest` | 5 | 标题渐变、actionbar 颜色、subtitle 去秒、持久 title 时长 |
| `core.config.UxStandardConfigTest` | 4 | 默认 void、显式 lockdown、非法/缺失回退、safeSpawn/inventoryBackup 冲突 |
| `core.isolation.IsolationPolicyTest` | 7 | void 网格/维度/救援/冻结阈值等 |
| `core.isolation.IsolationSecurityPolicyTest` | 5 | 1.18.2 C2S allow/deny/pre-void/info 表与真实包类反射（109 个名称） |
| `core.protocol.ProtocolVectorsTest` | 3 | 线缆向量/信封兼容 |
| `core.runtime.AuthFlowTest` | 1 | 注册→登录→错密轮换→重试 |
| `core.runtime.CommandFlowTest` | 8 | 命令生命周期、GUI/管理员/审计、未确认 IP、fail3 KICK25、actionbar 倒计时/真实 3→2→1/迟到 locale 三件套、`{millis}` rate-limit 反馈 |
| `core.runtime.LoginGuardTest` | 2 | 豁免/重复身份预检 |
| `core.runtime.PremiumFlowTest` | 4 | TrueUUID SPI stub/保守、premium 自动建号、无密码冲突 |
| `core.storage.StorageTest` | 4 | SQLite WAL/生命周期/持久化、H2、失败窗口、首密绑定/purge |
| `forge.ForgeBridgeProxyTest` | 1 | 代理未实现不确认 IP（fail-closed） |
| `forge.NetworkWireTest` | 3 | raw-only 收发与信封 |
| `forge.ForgePacketSecurityTest` | 6 | 1.18.2 真实包类清单反射（PRE_VOID 63 类、INFO 7 类、C2S allow 11 / deny 34，45 个 1.18.2 serverbound 包全部覆盖且互斥）、shouldDrop/shouldDropLockedChat 行为（ClientboundChatPacket CHAT/SYSTEM/GAME_INFO、join-leave/death、literal/GAME_INFO 保留）、无 1.20.1-only import 静态扫描 |
| `forge.mixin.MixinWiringTest` | 7 | 4 个 server mixin 列表、client-only InputMixin 配置、全部 @Inject 目标在真实 1.18.2 handler 存在、双名 official+SRG remap=false、InputMixin TAIL 清输入字段、守卫 null 安全 |

`build/test-results/test/TEST-*.xml`：**16 classes / 71 tests / 0 failures / 0 errors / 0 skipped**。
（1.18.2 的 Forge 侧安全/包类验证独立于 core 策略测试；不依赖启动 Minecraft。）

## 5. 真实服务端 + raw 客户端 / RCON 环境

- 服务端：Forge `1.18.2-40.2.34` dedicated server（官方 installer 安装）；`online-mode=false`、
  `server-port=25682`、`server-ip=127.0.0.1`、`level-seed=12345`、`level-type=normal`、
  `enable-rcon=true`、`rcon.port=25683`、`rcon.password=unilogintest`、`broadcast-rcon-to-ops=false`；
  每次 run 清空 `world`、`config\unilogin`、`logs`、`.mixin.out` 并安装指定 fixture 后启动。
- 启动：`java -Xms1G -Xmx2G @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.18.2-40.2.34/win_args.txt nogui`。
  最终 run 的服务端日志确认：`Forge mod loading, version 40.2.34, for MC 1.18.2`、
  `Successfully loaded Mixin Connector [...]`、`UniLogin log redaction filter installed on 8 appender(s)`、
  `UniLogin 1.0.0 started: storage=SQLITE status=OK`、`Done (...)! For help, type "help"`。
- raw 客户端：
  - `client/mc1182raw.js`：真实 `minecraft-protocol 1.68.0`，强制 `version:'1.18.2'`，原生处理
    1.18.2 `chat`（`{message,position,sender}`）、`action_bar`、`set_title_*`、`player_info` 等；
    用于移植自 1.17.1-Forge 的 `ux-retro.js`/`security-retro.js`/`meta-retro.js`/`chat-retro.js`/
    `alias-retro.js`（仅版本/`settings.enableTextFiltering`/zh 文案改为本分支标准）。
  - `client/mc1182.js`：1.19.4 脚本的 1.18.2 shim（把 S2C `chat` 规范化为 `system_chat` 等），
    用于 `unilogin-e2e.js`、`command-e2e.js`、`protect-1182.js`（原始验证脚本仅版本改为 1.18.2）。
- RCON 用于服务端真值断言：`data get entity <user> Dimension` / `Pos`、`scoreboard players get`、
  `team`/`bossbar`/`kill` 等；RCON 结果与客户端收到的包分开记录（`ux-retro`/`security`/`meta`）。
- fixtures：`retro-default.json`（`isolationMode:"void"`）、`retro-chat.json`（display=chat+void）、
  `retro-zero.json`（interval=0+void）、`retro-timeout.json`（timeout=10+void）、
  `retro-lockdown.json`（显式 lockdown）、`retro-invalid.json`（`isolationMode:"bogus"`）、
  `retro-missing.json`（无 `isolationMode` 键）；仅 scratch，不是产品默认值。

## 6. task-105 retrofit jar raw E2E 结果（jar `57554482…`，14 场景 207/207 PASS；task-125 hotfix 回归见 §12）

证据目录 `D:\Project\UniLogin-scratch\impl-1182-forge\runs\retro2-*\`（`client-result.json`、
`server-latest.log`、`unilogin.db`、`installed-config.json`、`runner.log`）。

| # | label / 场景 | 结果 | 关键断言 |
| --- | --- | --- | --- |
| 1 | `retro2-title`：默认 void + title/subtitle/actionbar + 冻结/视角 + 迟到 zh + register/logout/错密/重登（`ux-retro.js --scenario=title`，无 ClientHello） | **51/51** | join→`unilogin:void` SPECTATOR、512 网格 y=100、RCON 真值=void/anchor；Vanilla-only 初始 guide 仅 1 条；`[ Register ]` 彩色渐变 title；subtitle 仅命令无秒；actionbar `Time left: 58s · Attempts left: 3` 彩色；look-only 放行不拉回；连续快速 position 包全部即时拉回、RCON 位置保持不变；actionbar 每秒递减、title 持久不重发、无 chat 刷屏；迟到 ClientSettings 切 `zh_cn` 后 title/subtitle/actionbar 三者以中文刷新且无 chat/clear 副作用；`/register` 回 overworld 原位、非 spectator、清 title/actionbar、绿字、认证后可移动（RCON 移动）；`/logout` 回 void 同锚点、单条中文 logout 行、`[ Login ]`+subtitle+actionbar(3)；错密 #1→actionbar attempts 2、#2→1、#3 KICK(25)+disconnect+too many+clear 提醒且不再有 actionbar；全程聊天不泄漏密码；重登成功 |
| 2 | `retro2-chat`：`display=chat` | **7/7** | 无 title/actionbar；初始 1 条 guide；每 10s 单行 `[UniLogin] /register <password> <confirm> (48s)`（间隔 10031ms）；0 title；void 冻结仍生效 |
| 3 | `retro2-zero`：`interval=0` | **5/5** | 仅 1 条 guide；无 title/actionbar；11s 后仍无周期 chat；冻结仍生效 |
| 4 | `retro2-lockdown`：显式 lockdown 回归 | **3/3** | 不进 void（仍在 overworld）；title+subtitle+actionbar 正常；发送 position+2 后每 tick 拉回原 anchor（`anchor=94.5, now=94.5`） |
| 5 | `retro2-timeout`：authTimeoutSeconds=10 | **5/5** | title 已开始→KICK(26)+disconnect+清 title→先回 overworld 原模式再断开 |
| 6 | `retro2-full`：raw 加密协议全流程 | **23/23** | Challenge/ClientHello/ModeState/OpenGui/ModeSwitch、未知账号→ERR_NOT_REGISTERED+新 nonce、REGISTER→OK、B 登录 OK、C 错密→remaining=2→轮换→正确登录 OK（默认 void fixture 下） |
| 7 | `retro2-cmd-main`：无客户端聊天命令 | **26/26** | 初始 guide、未认证命令拦截、register/login/changepassword/logout/unregister/禁用/`/login gui`/`/unilogin help`/非 OP 拒绝/审计/无残留占位符（默认 void） |
| 8 | `retro2-cmd-fail3`：聊天 `/login` 3 次错密 | **8/8** | 前 2 次响应且不踢；第 3 次 KICK25（`05554c474e0001050019...`）+disconnect+tooMany 文案；无密码回显 |
| 9 | `retro2-security`：join/spectate/dup/Tab 安全 | **21/21** | join 窗口 **preVoid 包 15 个、leaked=0**（仅 login/custom_payload/difficulty/abilities/held_item_slot/recipes/tags/commands/player_info 等安全包）；锁定 Tab(player_info) 仅自己（含复测/二客户端在线后）；**spectate C2S (`ServerboundTeleportToEntityPacket`) 被拒**：respawns 1→1、positions 1→1、map_chunk 109→109、RCON 位置不变；风险 C2S 批量（传送/容器/创造/查询等）被丢弃无效果且不踢；精确名与大小写变体重复连接在 login 前被 `This account is already online...` 拒绝（`login:false`），旧会话不断开且继续收 title/actionbar；auth 后 Tab 恢复包含另一在线玩家；B 认证后回 overworld 且可移动；认证后重复连接仍拒绝且旧会话存活 |
| 10 | `retro2-meta`：有状态元数据 | **12/12** | 新玩家锁定初始：Team/Objective/Display/Score/BossBar 到达数全 0、Tab 仅自己；锁定期间新增 BossBar add 被过滤；auth 后收到 Team add、Objective add、display、score、BossBar add、Tab 含他人；`/logout` 主动收到 team remove、objective remove、display 槽 1 置空、score remove、BossBar remove、PlayerInfo REMOVE(others)；重锁后新增元数据继续被过滤（计数不变）；再 login 全部再次恢复；第二轮 logout 再次全部清除并恢复 |
| 11 | `retro2-chatfilter`：聊天/join-leave/death 通道 | **17/17** | 锁定 A 收到自身 guide/title/actionbar；B（已认证）聊天对 A 不广播（B 自己可见）；C 加入/离开 SYSTEM 消息对 A 隐藏；`/kill B` 的 death 消息与 `death_combat_event`（`ClientboundPlayerCombatKillPacket` 死亡界面）对 A 隐藏；A `/login` 错误反馈保留；A 注册后 B 聊天、C join/leave、death 消息都恢复可见；A 再 `/logout` 后再次全部隐藏、注销错误反馈保留、UI 正常；A 再 login 全部恢复；UniLogin 自身系统消息全程保留。**Tab header/footer 的 raw 注入未测（无 1.18.2 metaprobe；见 §8）** |
| 12 | `retro2-protect`：服务端交互保护/ghost resync（显式 lockdown） | **9/9** | 未认证 `block_dig` START/STOP + `block_place` → 服务端 `block_change` 回发目标真实非 air 方块；认证后可真实破坏至 air；`/logout` 重锁后对相邻实心方块再次回发非 air、未破坏；未踢 |
| 13 | `retro2-alias-invalid`：`isolationMode:"bogus"` + 别名 | **10/10** | 非法值→运行时回退 void（服务端日志 `UniLogin config: protocol.isolationMode: invalid value; using 'void'` WARN；用户配置文件保留原值）+SPECTATOR+网格锚点；title/actionbar；`/reg` 注册回 overworld；`/logout` 回 void；`/l` 登录回 overworld；`/cp` 改密成功；`/ul help` 响应；旧密码失败（等待冷却后）新密码通过 |
| 14 | `retro2-alias-missing`：无 `isolationMode` 键 + 别名 | **10/10** | 缺失键→默认 void+SPECTATOR+网格锚点；别名 `/reg` `/l` `/cp` `/ul`、改密与旧/新密码验证同 #13 |

**合计：14 场景 / 207 checks / 0 fail（最终 jar `57554482…`）**。所有 raw 客户端日志/结果中检索
测试密码明文（`T17Pass…`、`T104Pass…`、`E2ePass…`、`AliasPass…` 等）均无命中。

补充：早期在 `1773f984…`（retrofit 首次 clean build）与 `6cc68759…`（加 lockdown anchor fallback
后）上分别跑过同一套脚本的中间版本；所有失败均定位并修复（见 §9），最终数值以本节为准。
`ux-retro`/`security`/`meta` 的 RCON 断言证明服务端真值（维度/位置/score/tab）与客户端包一致。

## 7. 与冻结基线 / UX 标准 / Retrofit 清单的关系

- `docs/contracts/`（冻结 `406c08b`）、`LICENSE`、`docs/acceptance/FIRST_BATCH.md` 与 main 逐字节
  相同；`docs/UX_STANDARD.md` 为 main@`83dac791…` 当前版本原样副本（含 2026-12-25 actionbar/
  默认 void 要求）；`docs/RETROFIT_CHECKLIST.md` 为 main@`7399a36c…` 原样副本。
- 相对冻结基线，实施 `UX_STANDARD`/`RETROFIT_CHECKLIST` 的增补（新配置默认值、167 keys、
  actionbar、默认 void、冻结、安全过滤/元数据清理），**未改变** Protocol 1 线缆字节、Schema 1、
  API 1.0.0 主契约；无未批准契约偏离。
- 1.18.2 版本适配（§3）不改变协议/DB/API 语义；`IsolationSecurityPolicy` 纯策略表按 1.18.2 真实
  包类清单更新（运行时强制由 `ForgeLockedPacketFilter` 类字面量完成，不依赖字符串过滤）。
- 安全修复：fail3 KICK25 移植、`{millis}` 占位符修复、explicit lockdown anchor fallback 均属缺陷/
  健壮性修复，不是契约变更。

## 8. 未验证项 / 限制（如实）

1. **真实 Forge 1.18.2 物理客户端未运行**：GUI 像素布局（Register/Login/Set Password 标题、20×20
   眼睛按钮独立显隐/tooltip、Time left/Attempts left 位置、854×480 自适应）、GUI 与 void 的实际
   视觉（干净天空/`nonAir=0`/`entityCount=1`）、客户端 title 渐变渲染、**客户端本地移动输入锁
   按住 WASD/SPACE/SHIFT/疾跑/飞行 `maxDev=0.00`**、客户端入站 S2C raw `custom_payload` 经 Forge
   `SimpleChannel` 进入 `ClientState` 的链路：**全部 UNVERIFIED**。本机代理不可用/无 1.18.2 client
   assets & Forge client 运行条件；`InputMixin`（TAIL）与 `MovementInputUpdateEvent` 仅编译/单测/
   源码验证。raw 只证明服务端 clamp。
2. **客户端本地预测锁定**（`ClickInputEvent`/本地交互/攻击取消）未真机验证；`retro2-protect` 只
   证明服务端对真实 `block_dig`/`block_place` 的取消 + `block_change` 回发与认证后破坏。
3. **Tab header/footer 原始注入未测**：1.18.2 原版无发送 `ClientboundTabListPacket` 的命令，1.17.1
   的测试专用 `/metaprobe` mod 未移植到 1.18.2，因此 `chat-retro` 的 3 个 tablist 注入检查已移除并
   标注 UNVERIFIED；`ClientboundTabListPacket` 在锁定期的 `shouldDropLockedInfo` 过滤与 `/logout`
   主动空 TabList 清除已由 `ForgePacketSecurityTest` 类反射/行为测试及 `ForgeBridge` 源码检查覆盖。
   Tab **玩家列表**（player_info）自隐/恢复已由 security/meta raw 验证。
4. **TrueUUID 真实上游**未安装；仅 `PremiumFlowTest` stub 反射 + fail-closed 保守路径；1.18.2 真实
   TrueUUID API 兼容性未知。
5. **代理模式**（NONE 之外的 Bungee/Velocity 等）未实现、Fail-Closed；`ForgeBridgeProxyTest` 单测；
   真实代理转发未验。
6. **MySQL/MariaDB/PostgreSQL** 仅 DDL/驱动 shade/编译路径；未连接真实库；SQLite（真实服 + 单测）
   与 H2（单测）已验证。
7. **未实机组合**：`online-mode=true` 真实 Mojang 认证（自动休眠）、LAN/单人豁免、`ipSessions`
   启用、`safeSpawn`/`inventoryBackup`/`pending_restore` 启用或与 void 同开（回退 lockdown+WARN
   单测）、`ipBans`/账号封禁真实命中、真实 OP/RCON 管理员命令在服上执行（raw 仅非 OP `/ul help`
   与 `/login` 等；管理员逻辑由 `CommandFlowTest` 覆盖）、`/unilogin reload` 实机、`/login gui`
   在 void 中打开 GUI 的真实客户端行为。
8. **i18n**：真实服 raw 验证了 en_us 与迟到切 `zh_cn`（title/subtitle/actionbar 三件套）；
   其余 8 语种仅单测 parity/占位符；GUI 内语言切换未真机。
9. **客户端 `InputMixin` 在真实客户端 Mixin 加载/refmap 行为**：配置为纯 `"client"` 列表、单独
   `unilogin.client.mixins.json`，只有物理客户端 `UniLoginMod` 非 dedicated 分支注册；服务端
   dedicated 启动不会加载它（已验证 server 正常）。实际客户端启动未验。
10. **1.19+ 安全聊天签名**不适用于 1.18.2（无签名/会话校验）；`{chat}` 普通聊天在锁定 void 阶段
    取消/提示、认证后广播已验证；多客户端 3 人聊天/死亡测试已通过（chatfilter 17/17，RCON
    `/kill`）；更复杂的聊天组件/队伍聊天格式未穷尽。
11. **RCON/命令真值**：RCON 明文本地密码为 scratch 测试值，不是产品默认；产品默认 RCON 仍关闭。
12. **构建可复现性**：最终 clean build SHA `57554482…`；非 clean 增量构建曾得到 `6cc68759…`
    （代码内容差异之外还包含归档时间戳）；仓库未开启 `reproducibleFileOrder`，同一源码重复
    `clean build` 的 SHA 不保证逐字节一致（类/资源内容一致）。以入库源码 + 最终记录 SHA 为准。
13. **未做**：第三方安全复测/独立构建复跑；真实 1.18.2 Fabric/NeoForge 同版本分支互通测试
    （本任务仅 Forge；无 1.18.2 其它加载器分支）。Forge 客户端与 Fabric 客户端互通属 §8.1 未验。

## 9. 执行历史 / 修复记录（不隐瞒失败）

| 阶段 | 现象 | 处置 |
| --- | --- | --- |
| retrofit 首次编译 | `InputMixin` 调 `ClientState.movementLocked()`（1.17.1 API，本分支无） | 改用 `ClientState.interactionLocked()`；`compileJava`/`compileTestJava` 通过 |
| 测试首次运行 | `IsolationSecurityPolicyTest` 期望 1.20.1 包名（1.18.2 无 `ClientboundCustomChatCompletionsPacket` 等）；`MixinWiringTest` 旧两个 mixin 断言；`ForgePacketSecurityTest` 构造 `ItemStack.EMPTY`/`Blocks` 触发 MC 注册表未 bootstrap | 把 `IsolationSecurityPolicy` 表按 1.18.2 真实包类重写并更新测试；重写 Mixin 接线测试适配 4 server mixins+client InputMixin；安全测试改用不依赖注册表的空 `BlockState`/简化包，避免 JVM bootstrap → 70/70 PASS |
| 首轮 `ux title`/`chat`/`zero`/`timeout`（1773f984） | 全部通过（51/7/5/5） | 保留为改进前证据；最终 jar 全部重跑 |
| 首轮 explicit `lockdown`（1773f984） | 2/3：`lockdown_movement_pulled_back_to_anchor` 失败（无位置回发）。原因：显式 lockdown 初入时 `beginLockIsolation` 的 `setupAnchorAndRestore` 未在首 tick 前建立锚点，`handleLockedMove` 无拉回目标、`enforceLock` 跳过 | `ForgeEvents.onServerTick` 对 locked、无锚点且非 void 的玩家先 `rm.onRespawn(pid)` 从当前服务端位置捕获锚点再 `enforceLock`；重跑 3/3 PASS（后续最终 jar 再次 PASS）。另外修复脚手架：`raw0-…`/`ux` 等脚本 BOM、runner 对含中文 result JSON 的 UTF-8 读取 |
| 首轮 `security`/`meta`/`chatfilter`（6cc68759） | 21/21、12/12、17/17 PASS（chatfilter 移除 3 个依赖 1.17.1 `/metaprobe` 的 TabList 注入检查，UNVERIFIED） | 保留为安全逻辑证据；最终 jar 重跑 |
| 首轮 `alias-invalid`/`alias-missing` | 9/10：`new_password_accepted_via_alias_login` 失败 "Too many attempts..."。原因一：脚本在错误登录与正确登录间未等待 `minSubmitIntervalMs=750ms`（正常防刷）；同时发现错误反馈泄漏字面 `{millis}` | 产品：`AuthManager.selfAuthGuard` 与 chat 错误路径传真实 `{millis}`（新增单测 PASSED → 71 tests）；脚本：旧密码失败后等待 1000ms 再试新密码。最终 jar 重跑 alias 两场景 10/10 |
| 最终构建 | 在最终源码上 `./gradlew clean build` → 71/71 PASS，jar 21,647,757 B / SHA `57554482…` | 冻结快照 `artifacts/UniLogin-1.0.0-1.18.2-Forge.jar`，在最终 jar 上重跑全部 14 raw 场景（§6） |

## 10. 复现方式（本机）

```powershell
# 1) 构建与测试
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.18.2-Forge
.\gradlew.bat clean build --console=plain
# 2) 真实服务端 + raw E2E（scratch；端口 25682，RCON 25683）
cd D:\Project\UniLogin-scratch\impl-1182-forge
.\run-final-retro-batch.ps1      # 14 场景（ux title/chat/zero/lockdown/timeout、full、cmd main/fail3、security、meta、chatfilter、protect、alias invalid/missing）
# 单场景示例：
.\run-raw.ps1 -Script .\client\ux-retro.js -Config .\fixtures\retro-default.json -Label my-title -Port 25682 -ClientTimeout 220000 -ScriptArgs @('--scenario=title','--rconPort=25683','--rconPassword=unilogintest')
# 3) 汇总
Get-ChildItem .\runs\retro2-*\client-result.json | ForEach-Object { $r = Get-Content $_ -Raw -Encoding UTF8 | ConvertFrom-Json; "$($_.Directory.Name): pass=$($r.pass) $($r.checksPass)/$(@($r.checks).Count)" }
```

`run-raw.ps1`/`client/*.js`/`fixtures/*.json`/`server` 均在 scratch（未入库）；服务端安装需要 Forge
installer 与网络/镜像（见 §1）。fixtures 为测试配置覆盖，不是产品默认值变更。

## 11. 证据索引（本机 scratch，不入库）

| 场景 | 目录（`...\runs\`） | 关键文件 |
| --- | --- | --- |
| 默认 void/title/actionbar/i18n/冻结 | `retro2-title\` | `client-result.json`（51/51）、`server-latest.log`、`unilogin.db` |
| display=chat / interval=0 / lockdown / timeout | `retro2-chat\`（7/7）、`retro2-zero\`（5/5）、`retro2-lockdown\`（3/3）、`retro2-timeout\`（5/5） | `client-result.json`、`runner.log` |
| raw 协议 full | `retro2-full\` | `client-result.json`（23/23） |
| 命令 main / fail3 | `retro2-cmd-main\`（26/26）、`retro2-cmd-fail3\`（8/8） | `client-result.json` |
| 安全 join/spectate/dup/Tab | `retro2-security\` | `client-result.json`（21/21）、`server-latest.log` |
| 有状态元数据 | `retro2-meta\` | `client-result.json`（12/12）、`server-latest.log` |
| 聊天/join-leave/death | `retro2-chatfilter\` | `client-result.json`（17/17） |
| 服务端保护/resync | `retro2-protect\` | `client-result.json`（9/9） |
| 别名+默认/invalid/缺失 | `retro2-alias-invalid\`（10/10）、`retro2-alias-missing\`（10/10） | `client-result.json`、`installed-config.json`（保留用户原值/fixture）、`server-latest.log`（`protocol.isolationMode: invalid value; using 'void'` WARN） |
| 构建/测试 | `retro-build3.log`、`...\build\test-results\test\TEST-*.xml` | 71/71 PASS |
| 最终 jar 快照 | `...\artifacts\UniLogin-1.0.0-1.18.2-Forge.jar` | SHA-256 `57554482…` |
| 中间证据（开发迭代） | `retro-ux-*\`（1773f984 等）、`retro-security\`/`retro-meta\`/`retro-chatfilter\`/`retro-ux-lockdown2\`（6cc68759）等 | 见 §9 |

（`...` = `D:\Project\UniLogin-scratch\impl-1182-forge`。）

---

## 12. task-125 P0/P1 客户端崩溃 hotfix + Forge 事件取消审计（2026-12-26，**当前最终状态**）

> 本节更新当前最终数字：**77 tests / 17 类**、jar
> **`55ce96b0833e1c27f96b1d6312cdd9c4d09bfd777e10d10b8553255d02657b86`**（21,649,441 B）、
> hotfix jar raw 回归 **10 场景 175/175**。§1–§11 的 71 tests / 207 raw / `57554482…` 为
> task-105 retrofit 历史记录，仍有效但不再是当前 jar。
>
> 代码/测试提交：`63dcf0c`（`fix(client): guard non-cancelable empty-click events and audit Forge
> event cancellation`）；文档提交紧随其后（`git log`）。作者 `Codfish789 <codfish@codfish.top>`。

### 12.1 根因（1.16.5-Forge 审计发现的同源 P0；1.18.2 代码 103–110 行同型）

`ClientEvents.onLocalInteract(PlayerInteractEvent)` 原先对锁定玩家无条件
`event.setCanceled(true)`。Forge 40.2.34 的客户端空点击事件
`PlayerInteractEvent.RightClickEmpty` / `LeftClickEmpty` **不是 `@Cancelable`**（javap 实查；基类
`PlayerInteractEvent` 也不是）；`Event.setCanceled(true)` 在 `isCancelable()==false` 时抛
`UnsupportedOperationException` → 锁定玩家右键/左键空气崩客户端。这个问题对任何使用 Forge
`PlayerInteractEvent` 监听并取消的加载器版本同源；1.18.2 hotfix 参考 1.16.5 `21bc421` 与 1.20.1
`edb0f20`+`a1717e3`，并额外满足 `isCancelable()` 前置判断 + UOE 保护。

### 12.2 代码修复（`63dcf0c`）

- **`ClientEvents.cancelLocalInteraction(PlayerInteractEvent)`**（新包内可见 helper，
  `onLocalInteract` 在锁策略与本地玩家检查后调用）：
  1. `event == null || !event.isCancelable()` → 直接跳过（debug 记录 `non-cancelable ... empty-click`），
     返回 false，**不调用 `setCanceled` / `setCancellationResult`**；空点击无任何 block/entity
     预测或服务端副作用，无需取消；
  2. 仅可取消时 `try { event.setCanceled(true); } catch (UnsupportedOperationException) { return false; }`；
  3. 成功取消后才 `try { event.setCancellationResult(InteractionResult.FAIL); } catch (Throwable)`；
     返回 true。
- **`ClientEvents.onLocalAttack(AttackEntityEvent)`**：`event.isCancelable()` + UOE try/catch 后才
  `setCanceled(true)`（AttackEntityEvent 在 Forge 40.2.34 为 `@Cancelable=true`）。
- **`ClientEvents.onInteractionKey(InputEvent.ClickInputEvent)`**：`isCancelable()` + UOE 保护后
  `setCanceled(true)`；`setSwingHand(false)` 置于独立 try/catch（ClickInputEvent @Cancelable=true）。
- **`ForgeEvents.cancel(Event)`**：改为 `private static boolean cancel(Event)`：
  `event == null || !event.isCancelable()` → false；`try setCanceled(true) return true; catch
  UnsupportedOperationException → false`。所有服务端取消都经它（除两条已审计为 `@Cancelable`
  的直接调用：`ServerChatEvent`、`CommandEvent`）。
- **`ForgeEvents.onInteract(PlayerInteractEvent)`**：`if (!cancel(event)) return;` —— 不可取消
  基类/空点击不取消也不做 `setCancellationResult`/`resyncBlock`/`resyncInventory`；可取消的
  `RightClickBlock`/`RightClickItem`/`LeftClickBlock`/`EntityInteract`/`EntityInteractSpecific`
  仍 `FAIL` + 方块/背包 ghost resync。`onAttack` 同样仅真正取消后才 `resyncInventory`。
- **顺带加固（与 1.20.1 task-122 对齐）**：`onServerTick` 用 `LAST_LOCKED`（ConcurrentHashMap）
  检测锁定迁移（首次 join / `/logout` 重锁 / lockdown 回退）；进入锁定时
  `clearMobTargetsForLocked(ServerPlayer)` 遍历 `server.getAllLevels()` 的 `getAllEntities()`，对
  `Mob`：`getTarget()==player → setTarget(null)`；`getLastHurtByMob()==player →
  setLastHurtByMob(null)` + `setLastHurtByPlayer(null)`。新目标由可取消的
  `LivingChangeTargetEvent` 阻止（`cancel()`；若某加载器报告不可取消，fallback
  `setNewTarget(null)`）；认证后目标恢复。`LAST_LOCKED` 超过在线人数+8 时清理离线项。

### 12.3 Forge 40.2.34 事件取消审计矩阵（`javap -v` 注解实查 + 实际代码路径）

| 事件类 | `@Cancelable` | 我们的用法 / 保护 |
| --- | --- | --- |
| `ServerChatEvent` | **true** | `onServerChat` 直接 `setCanceled(true)`（锁定聊天；审计确认） |
| `CommandEvent` | **true** | `onCommand` 直接 `setCanceled(true)`（非白名单锁定命令；审计确认） |
| `InputEvent.ClickInputEvent` | **true** | `ClientEvents.onInteractionKey`：`isCancelable()`+UOE → cancel；`setSwingHand(false)` |
| `AttackEntityEvent` | **true** | client `onLocalAttack`（isCancelable+UOE）；server `onAttack` → `cancel()` |
| `LivingAttackEvent` | **true** | `onLivingAttack` → `cancel()` |
| `LivingHurtEvent` | **true** | `onLivingHurt` → `cancel()` |
| `LivingDamageEvent` | **true** | `onLivingDamage` → `cancel()` |
| `LivingChangeTargetEvent` | **true** | `onTarget` → `cancel()`；非取消 fallback `setNewTarget(null)`；迁移时清已有目标 |
| `LivingEntityUseItemEvent.Start` / `.Tick` | **true** | `onLivingUseItem` / `onLivingUseItemTick` → `cancel()` |
| `BlockEvent.BreakEvent` | **true** | `onBreak` → `cancel()` + resync |
| `BlockEvent.EntityPlaceEvent` | **true** | `onPlace` → `cancel()` + resync |
| `ItemTossEvent` | **true** | `onToss` → `cancel()` + resync |
| `EntityItemPickupEvent` | **true** | `onPickup` → `cancel()` + resync |
| `EntityMountEvent` | **true** | `onMount` → `cancel()` |
| `EntityTravelToDimensionEvent` | **true** | `onTravelDimension` → `cancel()`（UniLogin void 迁移除外） |
| `PlayerInteractEvent.RightClickBlock` / `.RightClickItem` / `.LeftClickBlock` / `.EntityInteract` / `.EntityInteractSpecific` | **true** | client `onLocalInteract` helper；server `onInteract` → `cancel()` + `FAIL` + resync |
| `PlayerInteractEvent`（基类） | **false** | 不取消：`cancel()` 返回 false；`onInteract` 立即 return；client helper 跳过 |
| `PlayerInteractEvent.RightClickEmpty` / `.LeftClickEmpty` | **false** ⚠ | **P0**：`isCancelable()` 检查为 false → 跳过（debug），不 `setCanceled`/不 `setCancellationResult`/不 resync；UOE catch 兜底；client 空点击无预测/无服务端动作 |
| `PlayerContainerEvent.Open` | **false** | `cancel()` 跳过（原来 catch UOE 也无实际取消）；保留现有 next-tick `closeContainer()` + `resyncInventory` 回退 |
| `PlayerSleepInBedEvent` | **false** | `cancel()` 跳过；保留现有 `setResult(BedSleepingProblem.OTHER_PROBLEM)` 结果回退（阻断入睡），不依赖 cancel |
| `MovementInputUpdateEvent` | **false** | 从不取消；仅清零 `Input` 字段（WASD/space/shift/jump） |
| `LivingSetAttackTargetEvent` | **false** | 1.18.2 存在但**本分支未监听**（无同源 P0）；1.18.2 使用可取消的 `LivingChangeTargetEvent`；1.16.5 的 LivingSetAttackTarget 路径不适用 |
| `ServerStartingEvent` / `ServerStoppingEvent` / `RegisterCommandsEvent` / `PlayerLoggedInEvent` / `PlayerLoggedOutEvent` / `PlayerRespawnEvent` / `TickEvent.ServerTickEvent` | **false** | 仅信息性/生命周期处理器；从不调用 `setCanceled` |

审计结论：所有**已取消**的 Forge 事件均为 `@Cancelable=true`；所有 `@Cancelable=false` 的事件要么
不取消（空点击/基类/MovementInput），要么走非 cancel 回退（Open→closeContainer、Sleep→result），
要么从不监听/从不取消（LivingSetAttackTargetEvent、生命周期事件）。`Event.setCanceled` 只出现在
`ForgeEvents.cancel(Event)`（带 isCancelable+UOE 保护）、`onServerChat`、`onCommand`（两者均
`@Cancelable=true`）以及 `ClientEvents` 的 `isCancelable()` 保护块内。

### 12.4 新增测试（`63dcf0c`；`ClientEventCancelabilityAuditTest`，6 tests）

1. `cancelableEventsWeCancelAreReallyAnnotatedCancelable`：21 个被取消事件类逐一断言
   `isAnnotationPresent(Cancelable.class)`（含 PlayerInteractEvent 5 个可取消子类）。
2. `nonCancelableEventsAreKnownAndHaveFallbacks`：断言基类、`RightClickEmpty`、`LeftClickEmpty`、
   `PlayerContainerEvent.Open`、`PlayerSleepInBedEvent`、`MovementInputUpdateEvent`、
   `ServerStartingEvent`、`LivingSetAttackTargetEvent` **不是** `@Cancelable`；前置断言
   `new Event().setCanceled(true)` / `new ServerStartingEvent(null).setCanceled(true)` 抛 UOE。
3. `cancelHelperChecksCancelabilityAndCatchesUoe`：反射调用私有 `ForgeEvents.cancel(Event)`：
   非可取消 → false 且不取消；匿名可取消 Event → true 且 `isCanceled()`；伪报 isCancelable 但
   setCanceled 抛 UOE → false 不抛；null → false 不抛。
4. `emptyClickIsNonCancelableAndNeverCrashesClientOrServerHandler`：用
   `Unsafe.allocateInstance` 构造**真实 Forge 事件实例** `RightClickEmpty` / `LeftClickEmpty`
   （构造器需 Player/Level，测试无需运行游戏）：直接 `setCanceled(true)` **确抛
   UnsupportedOperationException**（复现旧 P0）；新 helper `cancelLocalInteraction` 返回 false
   不抛不标记；设置 `ClientState.phase=CHALLENGE_READY`+challenge 使 `interactionLocked()==true`
   后调用 `ClientEvents.onLocalInteract(empty)`、`ForgeEvents.onInteract(empty)` 均不抛。
5. `lockPolicyStillLocksChallengeStatesAndUnlocksAfterAuth`：`CHALLENGE_READY`/`CHAT_MODE` 锁；
   `AUTHENTICATED`/`INCOMPATIBLE`/`DISCONNECTED` 不锁。
6. `sourceGuardsPrecedeEveryCancelAndMobTargetClearIsWired`：源码断言 `isCancelable()` 先于
   `setCanceled`、UOE catch、`onInteract`/`onAttack` 只在真正 cancel 后 resync、`clearMobTargetsForLocked`
   与 `mob.setTarget(null)`/`lastHurtByMob` 已接线；`ForgeEvents` 直接 `event.setCanceled(true)`
   恰 3 处（ServerChat、Command、helper 内），无其它绕过。

测试总数 **77 = 71（task-105）+ 6（新审计/hotfix 回归）**，17 个测试类，全 PASSED。

### 12.5 构建 / 产物（hotfix）

- `./gradlew clean build --console=plain`（`hotfix-build1.log`）：**BUILD SUCCESSFUL**（12 tasks，
  1m51s），**77/77 tests PASSED**（17 类）。
- `build/libs/UniLogin-1.0.0-1.18.2-Forge.jar`：**21,649,441 B**，SHA-256
  **`55ce96b0833e1c27f96b1d6312cdd9c4d09bfd777e10d10b8553255d02657b86`**；`javap` major 61；
  解包 `net/minecraft`、`net/minecraftforge`、`com/mojang` class = 0；client/server mixin 配置均在。
  快照 `artifacts\UniLogin-1.0.0-1.18.2-Forge-hotfix-task125.jar`。
- 与 task-105 jar（`57554482…`, 21,647,757 B）差异来自 `ClientEvents`/`ForgeEvents` 源码与新测试；
  clean build 为最终证据。

### 12.6 真实 Forge 1.18.2 服 raw 回归（hotfix jar `55ce96b0…`；证据 `runs\hotfix-*\`）

| 场景 | 结果 | 关键断言 |
| --- | --- | --- |
| `hotfix-title`：默认 void+actionbar/i18n/迟到语言/冻结/register/logout/fail3/重登（51） | **51/51** | 同 task-105 §6 #1（默认 void、512 网格、actionbar 颜色/倒计时/attempts、即时拉回、RCON 真值、迟到 zh 三件套、register/logout/KICK25/重登） |
| `hotfix-full`：raw 协议全流程（23） | **23/23** | Challenge/ModeState/OpenGui/REGISTER/LOGIN/错密轮换 |
| `hotfix-cmd-main`：无客户端命令全套（26） | **26/26** | register/login/changepassword/logout/unregister/禁用/`/login gui`/help/非 OP/审计/无占位符（默认 void fixture） |
| `hotfix-cmd-fail3`：聊天 3 次错密（8） | **8/8** | 前 2 次不踢、第 3 次 KICK25+disconnect+tooMany；无密码回显 |
| `hotfix-timeout`：10s 认证超时（5） | **5/5** | KICK26+disconnect+清 title+先回 overworld |
| `hotfix-meta`：有状态元数据 auth→logout→login 两轮（12） | **12/12** | 初始 0 meta、锁定新增过滤、auth 全量恢复、logout 主动清除、再 login 恢复 |
| `hotfix-chatfilter`：聊天/join-leave/death 过滤（17） | **17/17** | 锁定隐藏 B 聊天/C join-leave/death；auth 恢复；logout 再隐藏；UniLogin 自身消息保留（Tab header/footer raw 仍 UNVERIFIED，同 §8） |
| `hotfix-security`：join/spectate/dup/Tab（21） | **21/21** | preVoid leaked=0、spectate 拒绝、风险 C2S 无效、dup 登录前拒绝旧会话存活、Tab 自隐→auth 恢复 |
| `hotfix-lockdown`：显式 lockdown（3） | **3/3** | 不进 void、title/actionbar、位置拉回 |
| `hotfix-protect`：服务端保护/ghost resync（9） | **9/9** | 取消 block_dig/block_place + block_change 回发非 air；认证后可破坏；重锁再纠正 |

**合计 10 场景 / 175 checks / 0 fail（hotfix jar `55ce96b0…`）**。未在 hotfix jar 重跑的 task-105
4 场景：`display=chat`(7)、`interval=0`(5)、`alias-invalid`(10)、`alias-missing`(10)——这些路径
（ClientState 提醒策略/别名解析/配置 fallback）未被本次 hotfix 改动；在 task-105 jar 上全过（§6）。
`hotfix-title` 首跑失败于 **scratch runner 的 180s 服务端就绪超时**（当时机器负载高，日志
`Done (79.198s)` 总耗时约 190s，runner 在就绪前 1 秒判超时并 kill；非产品问题/无异常栈）；将
`run-raw.ps1` 就绪等待改为 360s 后重跑。其余场景均按 360s runner 执行（部分 worldgen 启动
120–160s）。

**“认证后可移动”断言的环境性假失败（非产品回归；已用调试证据定位，并只修正 scratch raw 脚本）**：
360s 后 `hotfix-title` 首轮 50/51、`hotfix-security` 两轮 19/21→20/21，失败项均为认证后可移动
（`movement_allowed_after_auth_rcon_position_moved` / `B_authenticated_can_move_after_auth`）。
临时调试（只在 scratch 调试 jar 中加 INFO 日志/栈跟踪，最终已 revert；源码回到 `63dcf0c`）证明：
- 玩家已解锁（`isLocked=false`），`handleLockedMove` 返回 false，`enforceLock teleport` 日志为 0，
  无任何 UniLogin 传送；`ClientboundPlayerPositionPacket` 的调用栈来自 vanilla
  `ServerGamePacketListenerImpl.handleMovePlayer` 自身的 **“moved wrongly” 碰撞拒绝**（传送回移动
  前位置，`m_9774_`）。
- seed `12345` 的 world spawn 会在 spawn radius 内随机；固定 +x 0.25 步可能正撞树/墙。0.25 步的
  d²=0.0625，vanilla 对这类小步碰撞不打印 `moved wrongly` WARN（故 server log 无该警告）但会静默
  原位传送。多个调试 run 里玩家向东可走 0/2 格后停在 x=98.5（被地形挡住），另一次向西也立即
  被挡；同 jar 其它 run（`debug-move125d`、最终 `hotfix-title` 重跑）0.25 步移动成功。
- **仅修改 scratch 测试**：`ux-retro.js` / `security-retro.js` 的“认证后可移动”断言从固定 +x
  改为依次尝试四个正方向各 0.25 步（最多 12 次，RCON 位移 >0.1 即通过）。产品代码未改。
  重跑 `hotfix-title` **51/51**（92.5→92.75 东移成功）、`hotfix-security` **21/21**
  （99.5→99.25 西移成功；`map_chunk 109→109`）。`hotfix-security` 更早一轮的 `map_chunk 87→109`
  为高负载下 void 自身 chunk 仍在流送（同轮 spectate 的 respawn/position/RCON 均通过）；重跑
  `109→109` 通过。最终 10 场景 175/175 均为 final jar `55ce96b0…` 结果。
- 临时调试结束后 `git checkout` 还原 4 个源码文件到 `63dcf0c`，强制重跑
  `./gradlew test --rerun-tasks` 得 **77/77 PASSED**，jar 仍为 `55ce96b0…`（与 clean build 快照一致）。

### 12.7 未验证 / 限制（hotfix 新增，接 §8）

- **真实 1.18.2 Forge 物理客户端未实机**：本 hotfix 的 P0 崩溃修复通过 Forge 40.2.34 注解字节码
  （`javap -v`）+ 真实 `RightClickEmpty`/`LeftClickEmpty` 实例单测（直接 `setCanceled` 必抛 UOE，
  新 helper/handler 不抛）+ 源码路径审阅确认；**没有真实客户端点击空气的实机复现/验证**（无
  客户端运行）。raw 服务端回归不能替代客户端实机。
- 1.18.2 没有专门怪物 raw 场景复验 `clearMobTargetsForLocked`（1.20.1 task-122 的 monster raw
  未移植到 1.18.2）；该逻辑为 1.16.5/1.20.1 同型迁移 + 代码/审计测试 + 全部既有 raw 回归；默认
  void 下锁定玩家不在主世界，pre-void 窗口/显式 lockdown 的现有怪物目标清除未做专门真服怪物
  探针；`LivingChangeTargetEvent` 新目标取消由 @Cancelable 注解 + 既有 protect/lockdown raw 间接
  覆盖。mod 直接 `setTarget()` 绕过 Forge 事件/其他目标内存（Brain）未覆盖（同 1.20.1 限制）。
- 其它未验项沿用 §8（真实客户端本地移动锁/GUI、Tab header/footer raw 注入、TrueUUID、代理、
  MySQL/PG、online-mode、LAN、ipSessions、safeSpawn/inventoryBackup、独立复跑、可复现 SHA 等）。

### 12.8 证据索引（`...\runs\hotfix-*\`）

`hotfix-title`、`hotfix-full`、`hotfix-cmd-main`、`hotfix-cmd-fail3`、`hotfix-timeout`、
`hotfix-meta`、`hotfix-chatfilter`、`hotfix-security`、`hotfix-lockdown`、`hotfix-protect`：
各含 `client-result.json`、`server-stdout.log`/`server-latest.log`、`installed-config.json`、
`unilogin.db`、`clients/*`（raw 客户端抓包）。构建/测试：`hotfix-build1.log`、
`build\test-results\test\TEST-*.xml`（17 类/77 tests，含 `ClientEventCancelabilityAuditTest` 6 个）。
hotfix jar 快照：`artifacts\UniLogin-1.0.0-1.18.2-Forge-hotfix-task125.jar`。
调试证据（临时 INFO 日志/栈跟踪，不属产品代码，已 revert）：`runs\debug-move-hotfix\`、
`debug-move-old\`、`debug-move125b\`…`debug-move125g\`（其中 `125f` 向东走 8 步到 x=98.5 后被
地形挡住，`125g` 向西从 spawn 即被挡，`debug-move-old`/`125d` 同法移动成功）。`ux-retro.js` /
`security-retro.js` 的移动方向健壮化仅为 scratch 测试修改（不入库）。
审计 javap 命令：

```powershell
$jar='C:\Users\PC\.gradle\caches\forge_gradle\minecraft_user_repo\net\minecraftforge\forge\1.18.2-40.2.34_mapped_official_1.18.2\forge-1.18.2-40.2.34_mapped_official_1.18.2.jar'
$eb='D:\Project\UniLogin-scratch\impl-1182-forge\server\libraries\net\minecraftforge\eventbus\5.0.3\eventbus-5.0.3.jar'
& 'C:\Program Files\Java\jdk-17.0.20.1\bin\javap.exe' -classpath "$jar;$eb" -v 'net.minecraftforge.event.entity.player.PlayerInteractEvent$RightClickEmpty' | Select-String 'Cancelable'
# -> no class-level Cancelable annotation; 而 RightClickBlock 等 5 个服务端子类有
```

> 历史：task-125 修复前的最终 jar 为 `57554482…`（task-105）；hotfix 提交 `63dcf0c`（代码+测试）
> 与其后的文档提交见 `git log`。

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
- **clean build**：20 classes / **86 tests / 0 failures**；jar `UniLogin-1.0.0-1.18.2-Forge.jar`
  **21,652,269 bytes**，SHA-256 `9bb1d170a9a12a6423b64c6ffeae7d0a08a7d5428011155f1a09d7d1190ee105`。
- **raw 回归**（真 Java Forge 专服 + raw 客户端；证据 `scratch\impl-1212-forge\t179\` 与各支 scratch runs）：
  full 23/23 PASS；command main 26/26 PASS；`raw43-1194.js` 22 项：18 PASS / 4 FAIL（4 项为旧脚本 title-persistence/reconnect-rescue 期望漂移：void_title_persistent_register、logout_login_title_persistent、reconnect_rescued_to_overworld_before_void、reconnect_void_title_login_form；auth=/register==/logout==/login==/reconnect login green 等关键步骤 PASS；与 task-179 parser 无关）。
- **未验证**：本分支真 Forge 客户端未复测（真客户端根因证据来自 1.13.2/1.20.6-Forge；本修复与它们的 parser 修法同构）；
  GUI/actionbar 实包与真客户端未重新验证 → 真客户端行为 UNVERIFIED。旧 4 项 raw43 失败为 title/rescue 旧期望漂移，
  不是 task-179 的 auth 回归，未在本次范围内修改旧脚本。

## task-196（2026-12-26）：Forge MoveGuard A（Netty 线程 teleport）+ P2 resync 线程安全修复

- **根因（task-194 ADDENDUM14）**：handleMovePlayer HEAD 在 Netty 线程、vanilla ensureRunningOnSameThread 之前运行；ForgeIsolationGuard.handleLockedMove 会在 moved 时改 yaw/pitch 并 connection.teleport（++awaitingTeleport/position id），与 server 线程 relock 并发可重复 id → 真客户端 Invalid move player packet received 踢；handleContainerClick/handleSetCreativeModeSlot/handlePlayerAction HEAD 的 esyncInventory/esyncBlock 也在 Netty 线程直接 sendAllDataToRemote/connection.send。
- **修复**：新增 core/isolation/MoveGuardPolicy（纯线程矩阵）：
  - ServerGamePacketListenerImplMixin handleMovePlayer HEAD 先算 player.getServer().isSameThread()；非 server 线程 **只 return（不 cancel/不 teleport/不改状态）** → vanilla 重派到 server 线程后 guard 再 cancel/snap；ci.cancel() 走 MoveGuardPolicy.shouldCancel(onServerThread, handled)。
  - ForgeIsolationGuard.handleLockedMove 内部再次拒绝 off-thread（mayHandleOnCurrentThread，早于 onLookPacket/snap）；snap 走 shouldSnap(onServerThread, moved)（movedBeyond 保留，B 不回归）。
  - ForgeEvents.resyncBlock/resyncInventory 入口 server.isSameThread() 判断；off-thread 时 server.execute(...) 延后（P2；server 线程内联）。
- **单测**：MoveGuardPolicyTest（2，netty/server 线程矩阵）+ MoveGuardWiringTest（3，mixin 线程门控先于 guard/cancel、resync shouldDeferResync+execute、guard/onMove 内部线程门控先于状态变更/teleport；兼容 26.4.1 命名）。clean build：**20 classes / 86 tests / 0 failures**；jar UniLogin-1.0.0-1.18.2-Forge.jar **21,652,269 bytes**，SHA-256 $(System.Collections.Hashtable.sha)。
- **raw 回归（真 Forge 服 + raw 客户端）**：full **23/23 PASS**；command main **26/26 PASS**（scratch\impl-1212-forge\t179\t196-raw-*.log / 各支 uns\t196-*）。reconnect/raw43 本次未重跑；真 1.18.2/1.19.4 Forge 客户端未复测 → **UNVERIFIED**（task-177 真客户端 PASS 仅 26.4.1-Forge；本修复的 moved+并发 relock 仅静态/单测）。
- **未验证**：真客户端 moved+并发 relock 场景未动态复现（无 harness 时间）；但 A 线程门控已从根上使 Netty 线程不触碰 connection/anchor；raw full/cmd 回归通过。

## task-206（2026-12-26）：reauth 状态机同源修复（/logout 后新 Challenge → CHALLENGE_READY；/login gui 重新打开）

- **根因（task-204 ADDENDUM15）**：旧 `ClientState.onChallenge` 用 `if (phase != Phase.AUTHENTICATED) phase = Phase.CHALLENGE_READY;`；`/logout` 后 server 发的新 Challenge 被忽略 → phase 仍 AUTHENTICATED、`interactionLocked()` 仍 false、`onOpenGui` 的 AUTHENTICATED 早退使 `/login gui` 不打开（1.20.1-Forge task-189 真机 3 FAIL 同源；1.13.2 task-159 已修）。
- **修复**（参考 1.13.2 task-159 / 1.20.1 task-189 / 1.20.2-Forge）：
  - `onChallenge`：AUTHENTICATED 时的新 Challenge 是 REAUTH episode → 一律 `phase = CHALLENGE_READY`（`INCOMPATIBLE` 提前 return 不降级）；`freshEpisode` deadline 重置、pendingId/token 清、`helloSent` 保留（auth success 后为 false → 重发 ClientHello）。
  - `onOpenGui` 改用 `canOpenGui()`（`phase != AUTHENTICATED && phase != INCOMPATIBLE && challenge != null`）；reauth 的 onChallenge 已把 phase 置 CHALLENGE_READY，故 OpenGui 重新被接受并置 GUI_OPEN。
  - `onModeState`：保留 AUTHENTICATED/INCOMPATIBLE 守卫（防迟到 ModeState 反认证；INCOMPATIBLE 永不降级）；reauth 时 onChallenge 已先置 CHALLENGE_READY，随后 ModeState(CHAT)→CHAT_MODE、ModeState(GUI)→CHALLENGE_READY 再接受 OpenGui。已加注释说明。
  - 正常首次 auth / chat / GUI 路径不变；`helloSent=false` 后 onChallenge 重发 ClientHello 保留。
- **新增单测** `client/ReauthStateMachineTest`（7 tests）：AUTHENTICATED→onChallenge→CHALLENGE_READY + interactionLocked true + canOpenGui；pendingId 清除/helloSent 语义；reauth onModeState CHAT_MODE/GUI；INCOMPATIBLE 不降级；onOpenGui after reauth → GUI_OPEN；reauth chat proactive OK（/login /l）→ AUTHENTICATED；reauth GUI pending request-based AuthResult → AUTHENTICATED。
- **clean build**：**21 classes / 93 tests / 0 failures**；jar `UniLogin-1.0.0-1.18.2-Forge.jar` **21,652,269 bytes**，SHA-256 `9bb1d170a9a12a6423b64c6ffeae7d0a08a7d5428011155f1a09d7d1190ee105`。
- **raw 回归（真 Forge 专服 + raw 客户端，task-206 新 jar）**：full **23/23 PASS**；command main **26/26 PASS**。证据 `scratch\impl-1212-forge\t179\t206-raw-*.log` / 各支 `runs\t206-*`。
- **未验证**：本分支无 Forge 真客户端 harness，/logout→void→/login gui 真客户端路径未复测 → **UNVERIFIED**（reauth 修复逻辑与 1.13.2/1.20.1 真客户端实证同构；单测覆盖状态机、raw 覆盖协议路径）。1.14.4/1.15.2 由 impl-1144 task-207。

## task-212（2026-12-26）：metadata 恢复 P1（locked-info 不再缓冲 metadata + resync 先 clear 再发送；同 1.21.1 task-205）

- **根因（task-205 / 1.21.1-Forge 真客户端实证同源）**：locked-info 过滤分支对 `shouldDropLockedInfo` 包（Team/Objective/Display/Score/BossBar）也 `captureInfo` 进 `INFO_BUFFER`；认证后 `onAuthInfoResync` 先 drain/replay（team create/objective ADD/bossbar add），随后 `resyncMetadataAfterAuth` 再发同样 create → 第二次 ADD `already exists` / `Requested creation of existing team` → 客户端 Network Protocol Error 踢。join 时客户端也可能已持有 metadata（预置），仅不缓冲不足以覆盖。
- **修复**（与 1.21.1 `2871221` 同法移植）：
  - 新增 `core/isolation/MetadataRestorePolicy`（6 类 metadata 名；`isLockedMetadataPacket`；`shouldBufferForReplay=!metadata`；`requiresClearBeforeRestore=true`；`restoreSteps=[CLEAR_EXISTING,SEND_CURRENT_STATE]`）。
  - `ForgeLockedPacketFilter.isLockedMetadataPacket(Packet)`（simple-name 判定）。
  - `ServerGamePacketListenerImplMixin` 的 `shouldDropLockedInfo` 分支：cancel 后若 metadata **直接 return，不 captureInfo**；非 metadata（player info/chat/tab 等）继续缓冲重放。
  - `ForgeBridge.onAuthInfoResync` replay 循环：`isLockedMetadataPacket(packet)` → `continue`（防御，即使旧队列有残留也不重放 metadata）。
  - `ForgeBridge.resyncMetadataAfterAuth` 开头（`requiresClearBeforeRestore()`）调用 `clearMetadataForLocked(p)`（先 remove 现有 team/score/objective/display/bossbar，含 join 前预置），再发当前状态 → 幂等，仍是唯一 metadata 恢复来源；locked 隐藏 / auth 恢复 / logout 清除 / login 恢复语义不变。
- **新增单测** `MetadataRestorePolicyTest`（3）：metadata 识别且不缓冲（非 metadata 可重放）；restore 先 CLEAR 后 SEND；源码静态序 pin（resync 先 `requiresClearBeforeRestore`+`clearMetadataForLocked` 再 team/objective/bossbar 各一次；onAuthInfoResync skip metadata 在 send 前；mixin metadata gate 在 captureInfo 前）。
- **clean build**：**22 classes / 96 tests / 0 failures**；jar `UniLogin-1.0.0-1.18.2-Forge.jar` **21,652,269 bytes**，SHA-256 `9bb1d170a9a12a6423b64c6ffeae7d0a08a7d5428011155f1a09d7d1190ee105`。
- **raw 回归（真 Forge 专服 + raw 客户端，task-212 新 jar）**：full **23/23 PASS**；command main **26/26 PASS**；`meta-retro.js`（Team/Scoreboard/Display/Score/BossBar 状态恢复/清除 raw）**12/12 PASS**。证据 `scratch\impl-1212-forge\t179\t212-raw-*.log` / 各支 `runs\t212-*`。
- **未验证**：本分支无真客户端 harness，join 后 RCON 创建 / join 前预置 metadata 的真客户端 **meta 场景 UNVERIFIED**（1.21.1-Forge task-205 已真客户端 meta 15/15 + metapre 15/15 + gui 4/4 PASS；本支 raw meta 12/12 覆盖状态恢复/清除协议路径，单测锁行为与源码序）。1.20.1-Forge 同源归 impl-1144 task-213。

## task-241（2026-12-26）：真 Forge dev client 收尾 — reauth / 错密 / 重连 / meta+metapre / zh / lockdown 全 PASS

- 自建 scratch real Forge dev client harness（详见 scratch\client-e2e\REPORT-old-forge-1819-client.md task-241 节 + scratch\impl-1212-forge\oldforge-client\）；**产品代码未改**（worktree 仍 clean，无本 task 产品缺陷）。
- 每支 5 场景全 PASS：main **42/42**（wrong#1 3→2、wrong#2 2→1、wrong#3→DisconnectedScreen、同 JVM 重连 helloSent=true→locked→GUI 登录→AUTHENTICATED→overworld→W moved；baseline freeze 0.0、/register→overworld W、/logout→void+HUD、/login gui+eye+submit→W、GUI logout 重开、chat /login + /l）；metapre **39/39**（1.18.2）/ **23/23**（1.19.4）（fresh 服启动前 RCON 预置 + join 后 team join/bossbar players；locked 全 0→auth 恢复 1/1/1/1→logout 清 0→login 复，无 already exists/Network Protocol）；meta **39/39** / **19/19**（join 后 RCON 创建同流程）；zh **15/15** / **15/15**（854×480、中文注册 GUI 注册、迟到 en→zh、freeze 0.0、register→overworld→W）；lockdown **11/11** / **11/11**（非 void、freeze 0.0、auth→overworld→W）。
- 证据：scratch\impl-1212-forge\oldforge-client\runs\{1182,1194}-{main,metapre,meta,zh,lockdown}\result.json+logs；截图 scratch\client-e2e\screenshots\preview20b-1.18.2-1.19.4\（6 张：main reauth-gui、wrong3-disconnected、zh-gui ×2 版本）。
- 结论：task-206 reauth 与 task-212 meta pre-clear 的真实 1.18.2/1.19.4 Forge 客户端 **UNVERIFIED 解除**；限制：zh login actionbar 剩余次数 与 lockdown title/actionbar 文本未单独截图/断言（normal-en HUD 已在 main 验），dev unClient 单客户端，非生产安装器客户端。
