# UniLogin 试玩反馈后的统一体验标准（UX Standard / Post-Preview Delta）

> 状态：2026-12-24 经用户两轮试玩反馈确定；**适用于所有分支（现有与后续版本/加载器）**。
> 本文件是 `docs/contracts/`（冻结基线 `406c08b`）之上的增补规范；不改变 Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 的线缆与数据库主契约，新增配置/界面/隔离行为以此处为准。各分支须在 `docs/VERIFICATION.md` 记录与冻结基线的偏差和本标准实现/验证情况。

## 1. 新增/调整的配置项（`config/unilogin/config.json` → `protocol`）

| 键 | 默认 | 取值 | 说明 |
| --- | --- | --- | --- |
| `chatReminderIntervalSeconds` | **10** | 0–300 | 周期提醒间隔秒；恢复契约默认 10。`0` 仅禁用周期提醒（首次 chat guide 始终发送）。 |
| `chatReminderDisplay` | **`title`** | `title` / `chat`（大小写不敏感、trim） | 周期提醒位置：`title` = 屏幕常驻彩色标题+副标题；`chat` = 聊天一行短提醒。非法值回退 `title` + WARN。 |
| `isolationMode` | **`void`**（task-73 起） | `void` / `lockdown`（大小写不敏感、trim） | 未认证隔离方式。`void` = 默认 2b2t 等待服风格空维度隔离（见 §5.1，位置完全锁死）；`lockdown` = 显式旧模式（可见地图、禁止操作，见 §5.2）。键缺失/非法/非字符串回退 `void` + WARN；显式 `lockdown` 仍支持。 |

以上字段写入生成配置、参与 reload（新会话/下一周期生效；已在 void 的会话按文档说明处理），并加入测试；保持既有键/默认（`authTimeoutSeconds` 默认 60，1.7.10-Forge 120 等）不变。

## 2. 登录 GUI（有客户端的版本统一采用；1.6.4 等老版本按可用控件能力适配）

- 顶部不显示 `UniLogin` 大标题，也不显示 "First time here? Create your login password" 副标题；标题只显示表单名：**Register / Login**（修改密码表单 `Set Password`），本地化。
- 每个密码输入框右侧紧贴一个小的**眼睛图标按钮**（20×20；代码绘制眼睛/斜线，不绘文字），独立切换该输入框明文/掩码；带 Show/Hide password tooltip（`getMessage`/无障碍名可保留文字）；不使用全宽 "Show password" 文本按钮。
- **Time left** 与 **Attempts left** 位于输入框正下方、主按钮上方。
  - 倒计时按认证总时限 `authDeadline`（Challenge 自动轮换/重发不会重置回满；服务器快照只可单调拉早，绝不放宽），到 0 真实踢出。
  - `Attempts left` 只在 **Login** 表单显示；来自服务端真实 `remainingAttempts`（错密 3→2→1，第 3 次错密被踢）；`0xFF`/未知隐藏；Register 表单不显示；两次密码不一致/长度不足等本地校验不扣次数。
- 小窗口 854×480（guiScale 2，逻辑 427×240）所有控件在屏内、不重叠、不裁切；正常 1280×720 保持美观。
- 注册/登录成功发一行绿色确认；GUI 模式 `/logout` 直接重开 Login GUI、不叠加聊天行。

> **2026-12-25 用户口径澄清（覆盖此前理解）**：用户说“最小的那个标题”指的是**快捷栏上方的 actionbar / overlay message**，不是 title 的 subtitle。倒计时与剩余次数必须显示在 actionbar；subtitle 只保留命令提示。该要求同时覆盖**切换到命令登录的客户端**与**不安装 Mod 的 vanilla 兼容路径**。此前把秒数放 subtitle 的实现必须迁移。

## 3. 聊天、按键与提醒

- 初始 chat guide 始终只发 **1 条**短消息：
  - Register 表单：`[UniLogin] Not registered. Use /register <password> <confirm>`（或等价本地化短句）；不再出现 `/login` 指引。
  - Login 表单：`[UniLogin] Please log in: /login <password>` + 可点击 `[Window login]`（点击执行 `/login gui`，单层方括号、可点击）。
- 模式切换按钮文案中性：`Switch to chat commands`；`/logout`：CHAT 模式仅一条 `Logged out. [Window login]`；GUI 模式无聊天行直接重开 GUI。
- **周期提醒（默认每 10 秒，`chatReminderIntervalSeconds=10`）**：
  - `display=title`（默认）：进入/切到 CHAT 即显示 **常驻** 彩色 title/subtitle，直到认证成功、打开 GUI、切回 GUI、断开、切 `chat` 或 interval=0。
    - 大标题：`[ Register ]` / `[ Login ]`，彩色方括号 + 逐字/多色渐变（如 teal→cyan→indigo→violet），加粗、有设计；不得是纯白默认、不得有缺字/替换字符；不把 `UniLogin` 作为大标题。
    - 副标题（subtitle）：只放**命令提示** `/register <password> <confirm>` / `/login <password>`（多色：命令青 bold、参数灰）；**不再把倒计时/剩余次数放 subtitle**。
    - **最小号标题 = 快捷栏上方 actionbar（overlay message）**：显示**剩余倒计时 + 剩余尝试次数**，如 `Time left: 119s  ·  Attempts left: 3`（本地化标签；标签灰、数字金色 bold；每秒递减；Attempts 用服务端真实 remainingAttempts，3→2→1；第 3 次错密前显示 1，踢出后清空）。**无论 CHAT 切换还是无客户端/未装 Mod 的 vanilla 兼容路径都必须显示**；认证成功、打开 GUI、切回 GUI、`/logout` 进 GUI、切 `chat`、interval=0、断开时同时清空 title 与 actionbar（发送空 overlay）。
    - 实现要点（1.20.1 参考）：启动用 `TitleFade(0, 大 stay, 0)` + Title + Subtitle + `OverlayMessageS2CPacket(actionbar)`；之后每 ~20tick 重发 `OverlayMessageS2CPacket`（可按需同时重发静态 Subtitle，不得重置 title fade）；清理由 `ClearTitleS2CPacket(true)` + `OverlayMessageS2CPacket(Text.empty())`；无客户端路径同样走这些 vanilla 包，不能只在 `s.hello` 时发。旧版本若无原生 actionbar，用该版本可用方式等效实现并如实记录。
  - `display=chat`：每 10 秒在聊天发一条 **单行短提醒**，无 title：Register `[UniLogin] /register <password> <confirm> (49s)`；Login `[UniLogin] Please log in: /login <password> (50s)`（或等价本地化单行，`visibleDelta=1`）。
  - `interval=0`：不常驻 title、无周期 chat 提醒，仅初始 1 条 guide。
- 所有文案 key 集尽量复用；新增标题/副标题等 key 必须 10 语种齐全、key parity 一致；`title.*` 文案值去掉 `- UniLogin`；`{prefix}` 的受信彩色模板不得被转义；历史旧消息不得误导（成功确认一行）。
- 1.7.10/1.6.4 等无 Actionbar/Title 的版本按其可用 API 做等价提醒（标题/聊天），至少满足：默认短消息、单条 logout、默认 10s 周期可由配置控制。

## 4. 未认证行为保护（所有版本，AuthMe 级）

- **客户端本地封锁**（有客户端 Mod 的版本）：已接受 Challenge 且未认证时拦截攻击/挖方块/放置/使用物品/实体交互（如 `MinecraftClient.doAttack/handleBlockBreaking/doItemUse` + `ClientPlayerInteractionManager` 对应方法），不进行本地预测；认证成功解锁；豁免/自动登录/无 Challenge 会话不误锁。
- **服务端强制拦截**：移动、区块交互、容器/背包、伤害/仇恨、传送门、聊天/私聊、非白名单命令、Tab 补全等；未认证取消 `PlayerActionC2SPacket`/Interact 时向该客户端回发真实方块状态/背包（block resync），避免 ghost 坑/ghost 方块。认证后可正常挖/放且持久。
- 真实客户端验收：未注册 GUI+CHAT 挖/放/右键无效、无 ghost、客户端不发交互包、RCON/存档真值不变、重连不变；认证后正对照可挖可放并持久。旧版本（1.6.4/1.7.10 等）网络与预测机制不同，按版本实现等价保护与实测。

## 5. 两种隔离模式

> **task-73 用户更新（2026-12-25，覆盖此前默认）**：未登录/未注册默认看到一片虚空、观察者模式、**完全无法移动**，类似 2b2t 等待服务器。默认改为 `void`；`lockdown` 仅作为显式可选旧模式保留。

### 5.1 `void`（默认，2b2t 等待服风格）

- 自定义空维度 `unilogin:void` **以纯数据包实现**：jar 内只有 `data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`（`minecraft:flat` generator、biome `minecraft:the_void`、`layers: []`、无 features/lakes/structures；`fixed_time 6000`、`ambient_light 0`）；**不写 Java 维度注册**（无 `Registry.register`/`DimensionType`/`FabricDimensions`/`DimensionOptions`/`WorldPreset`，无服务端 World 注册；只有只读 `server.getWorld(...)` 查询）；无传送门/命令入口；数据包仅服务端载入动态注册表，客户端不接自定义维度数据（原版 login/respawn 即可）；不借用原版维度/末地等效。
- 未认证玩家（首次加入、`/logout` 重锁、REAUTH）：
  - 保存返回锚点（维度+坐标+朝向）与原游戏模式；切换 **SPECTATOR**；传送到 `unilogin:void` 的 UUID 确定性网格点（512 格间隔、y=100，互相不可见；17³ nonAir=0、无其他实体）；
  - **位置完全锁死**：W/A/S/D、空格、Shift、跳跃、飞行、末影珍珠/传送/传送门等均不可移动；**允许鼠标环顾**（look-only 包通过，锚点朝向随视角更新，拉回不重置视角）；
  - 服务端：任何带位置移动包**立即** `requestTeleport` 回 void 锚点（void 无 250ms 节流），清零速度/fall/onGround；`ProtectionManager` 每 tick 检查并立即拉回任何漂移/错误维度（外部传送/控制台 `/tp` 下一 tick 拉回）；交互/攻击/使用/容器/聊天/命令仍按 §4 锁定；
  - 客户端 Mod：锁定状态（已接受 Challenge、未认证）在 `ClientPlayerEntityMixin.tickMovement` HEAD 清零移动输入/速度/疾跑/潜行，保留鼠标视角、GUI/聊天/命令键盘与既有攻击/交互锁；认证成功后恢复正常移动；
  - 原版/无 Mod（`s.hello=false`）靠服务端每包/每 tick 拉回同样无法移动；
  - 常驻彩色 title、纯命令 subtitle、actionbar `Time left / Attempts left` 每秒刷新/i18n 迟到刷新在 void 中照常工作；`/login gui` 在 void 打开 GUI，成功后回原世界原位/原 gamemode 并恢复移动；`/logout` 单条后回 void 同 spot 重新冻结。
- 认证成功：回原维度/原位/原 gamemode，可正常移动；`/logout` 重锁回 void 固定。
- 回传兜底：超时/kick/正常断开前尽量回原位置/原模式；重连若检测到 `unilogin:void` 残留（崩服/强杀），先回主世界安全出生点并恢复默认非旁观者 gamemode，再按正常流程进入 void；不得永久困在 void。
- 认证后的正常玩家不受 void 影响、不在 void 停留；主世界生成/数据正常；与 `safeSpawn`/`inventoryBackup` 同时开启时 void 回退 lockdown + WARN（组合未实测）。

### 5.2 `lockdown`（显式可选，旧模式）

- 仅当配置显式 `"isolationMode": "lockdown"` 时使用：玩家留在主世界原位置；能看到地图；一切操作被 §4 拦截；服务端移动拉回沿用 250ms 节流；客户端 Mod 同样本地冻结移动（task-73 起）；认证后解锁。不进入虚空。

## 6. 版本/加载器适配指引

- **Fabric 1.20.1**：本标准的参考实现（HEAD 见 `BATCH_STATUS.md`）。
- **1.20.1 Forge / NeoForge**：同步 GUI/文案/提醒/时间次数/ghost 保护/隔离模式；Forge 真实客户端需处理 server-only Mixin 不能进通用配置；NeoForge 注意事件/网络差异。
- **1.21.1 Forge / Fabric / NeoForge**：在既有可构建/已验证基础上补齐本标准；1.21.x Configuration 阶段/自定义载荷/数据包维度差异需实测；NeoForge 1.21.1 自定义载荷协商限制如实记录。
- **1.7.10-Forge（RFG/GTNH/Java8）**：保留 GTNH 兼容；GUI/标题/提醒默认按本标准；`void` 自定义维度在 1.7.10 的成本/风险单独评估，若暂不可行须明确标 UNVERIFIED 并至少保留 `lockdown` 默认。
- **1.6.4-Forge（无 UUID、Packet250、无 Netty）**：按该版本能力适配 GUI/提醒/隔离；主键/通道等旧契约不变；不可行项如实记录。
- **1.12.2 及更早/其他版本**：先保证核心（协议/账号/命令/SQLite/安全/构建），再按本标准补齐 GUI/提醒/隔离/保护；不要只交脚手架。

## 7. 统一验收证据（每个分支/批次）

1. `./gradlew clean build` 全 tests（含新配置/提醒/隔离策略/纯 Java 测试）；
2. raw 协议 full + command 回归（默认配置不变时 23/23、26/26 等基线）；新提醒 raw 证据（title/chat/0）；
3. 真实客户端（至少目标版本的一个加载器；有 capability 时多加载器）：GUI 标题/眼睛/状态行/计时/次数、title 常驻彩色+每秒倒计时、chat 显示/0、logout 单条、认证清除、ghost 保护、lockdown/void、回传兜底；截图留存；
4. 未验证/不可行项如实写入 `VERIFICATION.md`；不把“旧版本”/“无真实客户端”说成已通过。

---

## 8. Fabric 1.20.1 实现与验收记录（task-69，2026-12-25；本分支副本追加）

> 本节仅记录 Fabric 1.20.1 分支对 §2 口径澄清与 §3 提醒层级的实现/证据/边界；上文 §1–§7 为 main `docs/UX_STANDARD.md` 的逐字副本。

### 8.1 实现（代码 `77774f5`；jar `56837ddbd4fb4bee1770693c5959cb0277eada1eed710c9ea04b4b7e1a4c7456`；75 tests）

- **层级**：`sendPersistentTitleStart` 发送 `TitleFadeS2CPacket(0, 1_000_000, 0)` + `TitleS2CPacket([ Register ]/[ Login ] 渐变)` + `SubtitleS2CPacket(纯命令)` + `OverlayMessageS2CPacket(Time left / Attempts left)`；之后每秒只重发 `OverlayMessageS2CPacket`（`onTick` 按 `authDeadline` 计算 `remainingAuthSeconds(s)`；当秒数或真实 `s.remainingAttempts` 变化时也立即重发，约 1 tick），不再重发 subtitle（仅表单切换/重锁时随完整启动重发）；因此不会重置 title fade、不会闪断。
- **真实次数**：actionbar 的 `{attempts}` = `ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts)`（0..254 原值；0xFF/越界→0，仅在认证后已清除时可达）；Register/Login 都显示，登录表单初始 3，错密 3→2→1，第 3 次失败踢出前显示 1。**无 Mod 路径不判断 `s.hello`**：`sendChatGuide`（宽限后 `s.hello=false` 自动进 CHAT）与 `Switch to chat commands` 都走同一 `sendPersistentTitleStart`，向 vanilla 客户端直接发原版包。
- **清除**：`clearTitle` 在 `titleShown` 时发送 `ClearTitleS2CPacket(true)` + `OverlayMessageS2CPacket(Text.empty())`，重置 `titleShown/form/seconds/attempts`；调用点覆盖认证成功（`finalizeAuthSuccess`）、`sendOpenGui`/`handleModeSwitch`/`cmdLoginGui`/REAUTH、打开 GUI、`display=chat`、`interval=0`、`/unilogin reload`、以及 `disconnect()` 包装器（kick/timeout/shutdown）与 `onDisconnected` HEAD / `onDisconnect`（断开）；`/logout` CHAT 经 `sendPersistentTitleStart` 重新常驻 `[ Login ]` + actionbar。
- **i18n**：`unilogin.reminder.subtitle.register/login` 10 语种改为纯命令（去 `· {seconds}s`、无占位符）；新增 `unilogin.reminder.actionbar` 10 语种（`{seconds}`/`{attempts}`；`&7` 标签灰、`&6&l` 数字金色加粗、`&8·` 分隔）；每语种 166→167 键。`I18nAuditApiTest` 断言 167 键、占位符一致、subtitle 无 `{`/`&6`/`·`、actionbar 含 `&6&l{seconds}`/`&6&l{attempts}`/`&7`/`&8·`；`ReminderStyleTest` 5 项（+`remainingAttemptsForDisplay`/`ACTIONBAR_REFRESH_MS`）。

### 8.2 验收证据（raw，无 Mod）

- **raw69 `fabric-20261225-015557`：28/28 PASS**（`impl-fabric\task69-e2e\raw69.js`，no ClientHello / `s.hello=false`）：初始 1 条 guide；`[ Register ]` 彩色（≥5 色）+ 静态副标题 **精确** `/register <password> <confirm>`（无数字/无 `·`）+ actionbar `Time left: 58s · Attempts left: 3`（标签灰/数字金 bold/`·` 深灰）；>24s 内 title/subtitle 各仅 1 次、无 clear，actionbar **≥21 次更新**、秒数单调递减（下降 ≥18）、Attempts 恒 3；`/register` → ClearTitle+空 Overlay+绿字，之后 2.6s 无 title/subtitle/actionbar；`/logout` → 单条 + `[ Login ]` + `/login <password>` + `Time left~59s · Attempts left: 3` 且倒计时继续；错密 1 → **221ms** 后 actionbar `Attempts left: 2`；错密 2 → **210ms** 后 `Attempts left: 1`；错密 3 → kick（`DisconnectedScreen`/kick 包）且 ClearTitle+空 Overlay（共 2 次 clear），最后非空 actionbar 为 `Attempts left: 1`；重连同用户 → 新 `[ Login ]`/`/login <password>`/`Attempts left: 3`；`/login` 成功 → clear+空 Overlay+绿字，之后无残留。
- **raw69-zero `fabric-20261224180202-zero69`：5/5 PASS**（`run-zero69.js`，`chatReminderIntervalSeconds=0`）：仅 1 条 guide；无 title/subtitle/actionbar/fade/clear；`/register` 绿字后无提醒；`/logout` 单条后 2s 仍无 title/subtitle/actionbar。
- **回归（同 jar `56837ddb…`）**：raw full `fabric-20261225-015750` **23/23**；command main `fabric-20261225-015832` **26/26**；raw43 void（新断言：subtitle 无秒数 + actionbar，`fabric-20261224175914-void`）**22/22**；raw38 `display=chat`（`fabric-20261224175950-chatdisplay`）**13/13**（聊天短提醒不变、无 title 路径）。
- **真实客户端（task-70+，client-e2e）**：待回填——需验证 actionbar 在快捷栏上方可见、每秒变化、Attempts 3→2→1、subtitle 仅命令、无 Mod/vanilla 与 GUI/CHAT 切换、`/logout` 重显、`/login gui` 与认证/踢出清空、854×480 布局、非 en_us；截图后补 `docs/VERIFICATION.md` §4.12。

### 8.3 边界

- 真客户端视觉/布局/非 en_us 未在本分支 raw 中实测（raw 仅验证协议包与文本/样式 JSON）；actionbar 宽度与像素布局由 task-70 真客户端回填。
- `OverlayMessageS2CPacket` 为 1.20.1 原版 actionbar 包；无 Mod/vanilla 客户端显示为快捷栏上方文字（不依赖客户端 Mod）；1.20.1 `display=chat` 不发送 actionbar/title（与旧 `display=chat` 行为一致，每 10s 仅一条含秒数 chat）。
- 旧 jar（≤ `d89513dc`）的 subtitle 秒数/task-40/41/44 证据保留为历史；task-69 起现行口径以本节与 VERIFICATION §4.12 为准。

### 8.4 task-71 i18n 兼容加固（2026-12-25；用户提醒“记得兼容 i18n”）

- **问题**：`onClientLocale` 原先只更新 `s.clientLocale`；迟到 `ClientSettings`（无 Mod/vanilla 常见）时每秒 actionbar 会用新语言，但已显示的 title/subtitle 仍是旧语言 → 中英混杂。
- **修复（代码提交 `fd4edbd`；jar `8a9e03db3bb26e229fe2be4ba23df4800fb8ed13ec84dfb1fa8608dbaff593b4`；77 tests）**：`onClientLocale` 计算**有效显示 locale**（`localeFor`，未支持语言回退 default；规范化相同/有效显示未变直接返回），仅当 `ReminderStyle.refreshTitleOnLocaleChange(...)` 为真时立即 `sendPersistentTitleStart` 重发 title+subtitle+actionbar：要求 `UNAUTHENTICATED && UI_CHAT && titleShown && persistentTitleEnabled(display, interval) && reminderEnabled(interval)`。重发不重复 guide、不调用 clear、不改 `authDeadline`/`remainingAttempts`（倒计时/实际次数延续；错密后切语言仍显示实际 2→1）；GUI/已认证/`display=chat`/`interval=0` 不误发。locale 在首次 title 前到 → 首次即新语言；`handleClientHello` 已先设 locale 再 guide/title → `hello=true` + locale=zh_cn 首个 title 即中文。纯策略 +2 tests：`ReminderStyleTest`（gating 真值表）、`I18nAuditApiTest.actionbarTemplatesAreLocalizedAcrossAllTenLocales`（10 语种 `{seconds}`/`{attempts}`/`&6&l` 数字×2/灰标签/深灰 `·`、非英文无硬编码英文标签、subtitle 非英文无 password/confirm 英文词、zh 精确 `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`/`[ 注册 ]`/`[ 登录 ]`）。
- **raw69-zh `fabric-20261225-022444`：27/27 PASS**（`task71-e2e/raw69-zh.js`；no-ClientHello 默认英文 → 晚到 `ClientSettings zh_cn`）：
  - 英文默认：`[ Register ]` / `/register <password> <confirm>` / `Time left: 57s · Attempts left: 3`、guide 1。
  - 晚到 zh_cn：**4ms** 内同步 `[ 注册 ]`（4 色渐变、无替换字符）、`/register <密码> <确认密码>`、`剩余时间：57 秒 · 剩余次数：3`（灰标签/金 bold 数字/深灰 `·`）；无重复 guide（仍 1）、无 clear、秒数 57 接续不重置；随后每秒 `剩余时间：57→56→55→54 秒`、剩余次数 3。
  - zh_cn→en_us：**3ms** 内 `[ Register ]` / `/register <password> <confirm>` / `Time left: 54s`（秒数 54 接续）；继续每秒递减，全程仅 1 guide。
  - `/register` 清空+绿字；`/logout` 单条 + `[ Login ]`/`/login <password>`/`Time left: 60s · Attempts left: 3`；晚到 zh_cn：**2ms** 内 `[ 登录 ]`/`/login <密码>`/`剩余时间：58 秒 · 剩余次数：3`，guide 仍 3 条（仅 guide+绿字+logout，不重复）；错密 → **201ms** 后 `剩余次数：2`（title/subtitle 保持中文）；再切 en_us → **3ms** 内 `[ Login ]`/`/login <password>`/`Time left: 54s · Attempts left: 2`（**真实次数 2 保留，未重置为 3**）；`/login` 清空+绿字，之后无残留。
  - `hello=true + ClientHello locale=zh_cn + CHAT` 新连接：**首个** title 即 `[ 登录 ]`（4 色）、subtitle `/login <密码>`、actionbar `剩余时间：60 秒 · 剩余次数：3`，全程只有中文（无英文闪现）；6 次更新 60→55 秒；guide 1 条（中文）；`/login` → Clear+空 Overlay+中文绿字，之后无残留。
- **回归（同 jar `8a9e03db…`）**：raw69 en `fabric-20261225-022728` **28/28**；raw69-zero（含晚到 zh_cn/en_us 不误发，`interval=0`）`fabric-20261224182654-zero69` **7/7**；raw full `fabric-20261225-022855` **23/23**；command `fabric-20261225-022932` **26/26**；raw43 void `fabric-20261224183012-void` **22/22**；raw38 chat `fabric-20261224183046-chatdisplay` **13/13**。
- **边界**：10 语种只做模板/占位符/样式/无硬编码英文的自动化断言（非母语人工校对）；raw 验证协议层文本与颜色 JSON；真客户端 actionbar/subtitle 的本地化视觉（中文渲染宽度、切语言体验、GUI/display=chat/interval=0 晚到 locale 不误发）由 client-e2e task-70+ 复验（本记录留待回填）。

### 8.5 task-73 默认 void + 移动冻结 + 纯数据包维度（2026-12-25）

- **用户要求**：未登录/未注册默认看到一片虚空、观察者模式、完全无法移动（2b2t 等待服）；且 `unilogin:void` 必须保持**纯数据包**、绝不 Java 注册服务端维度，绝对保证安全。
- **实现（代码 `b347ae1`；jar `f954247b…`；78 tests）**：
  - 默认 `protocol.isolationMode=void`（missing/非法/非字符串→void+WARN；显式 `lockdown` 仍支持；`safeSpawn`/`inventoryBackup` 同时开启→回退 lockdown+WARN）。
  - 服务端：`onMovePacket` void 分支无 250ms 节流，任何位置变化立即 `requestTeleport` 回 anchor+清速度；`ProtectionManager.enforce` void 分支每 tick 用 `VOID_MOVE_EPSILON=1e-4` 检查并立即拉回（错维度也拉回）、保持当前 yaw/pitch；look-only 包在 `ServerPlayNetworkHandlerMixin` 放行并 `onLookPacket` 同步 anchor 朝向（不重置视角）；非 void 分支保留 250ms；`/tp` 等玩家命令白名单拒绝；无独立 `allowTravel` 钩子，由每包+每 tick 强制兜底。
  - 客户端：新增 `ClientPlayerEntityMixin`（`tickMovement` HEAD 清零 input 各方向/跳跃/潜行 + velocity/fall + 取消疾跑/潜行；保留鼠标视角/GUI 输入；`isInteractionLocked()` gating），已注册 `unilogin.client.mixins.json`。
  - 单测：`ConfigAndUtilTest` 默认 void/missing/非法+WARN/显式 lockdown/回退/reload；`IsolationPolicyTest` 默认解析 void、strict options 回退、`movementFrozen`/`movedBeyond`（1e-4、x/y/z、jump/飞/大位移）→ 78 tests。
- **纯数据包证据（2026-12-25 实查 `f954247b…`）**：`jar tf` 的 `data/` 仅有 `data/unilogin/dimension/void.json`（242B）+ `data/unilogin/dimension_type/void.json`（485B）；`src/main/java` 全文无 `Registry.register`/`DimensionType`/`FabricDimensions`/`DimensionOptions`/`WorldPreset`/`RegistryKeys.DIMENSION_TYPE` 匹配；`unilogin:void` 只出现在 `IsolationPolicy` 字符串常量与注释；`RegistryKeys.WORLD` 只用于 `server.getWorld(RegistryKey.of(...))` 只读查询/`player.getWorld().getRegistryKey()`；无 Java 维度注册/World 创建；无传送门方块、无 `/unilogin ... void` 或玩家命令入口；`fabric.mod.json` 的 `data/` 随 mod jar 作为服务端数据包自动载入，客户端不接收/不注册维度数据（原版 login/respawn 的 dimension id/codec 即可），无 Mod 的 raw 客户端已验证可进入/被拉回。不借用原版维度/末地等效（`effects: minecraft:overworld` 仅天空效果）。**未来若需 Java 注册维度或把 JSON 改成代码 → 禁止，须停下报告。**
- **raw73 `fabric-20261225-024024`：16/16 PASS**（`impl-fabric\task73-e2e\raw73.js`，fresh 默认配置；服务端日志 `isolationMode=void`）：新玩家无 ClientHello → `respawn unilogin:void gm3` + 网格 anchor `(-147967.50,100.00,54272.50)` + title/subtitle/actionbar；look-only (37,11) 无位置回包；移动 +12/+5/-8 → 立即 S2C `position` 回 anchor 且 yaw/pitch=37/11；6 次连续移动全部回 anchor（无 250ms 节流、无漂移）且保留最后视角；大跳 +500/+50/-500 回 anchor 且视角 90/-45；空闲 2.4s 无多余纠偏、actionbar 继续每秒；`/register` → overworld 原位 `(5.50,-60.00,2.50)` gm0 + 清空+绿字；认证后发移动包 `(13.50,-60.00,8.50)` yaw10 **0 次纠偏**（可动）；`/logout` → void 同 spot gm3 `[ Login ]`/`/login <password>`/actionbar；look 120/20 无回包，移动 -7/+2/+9 回 anchor 且保持 120/20；`/login` → overworld **`(13.50,-60.00,8.50)`**（证明认证后移动落盘，logout 锚点=移动后位置）gm0；再移 `(17.50,-60.00,11.50)`、`(19.50,-59.00,9.50)` 均 0 纠偏。
- **默认 void 回归（同 jar）**：raw69 `fabric-20261225-024128` **28/28**（void 中 title/subtitle/actionbar/3→2→1/清空照常）；raw69-zh `fabric-20261225-024259` **27/27**（void 中 late locale/i18n 照常）；raw full `fabric-20261225-024421` **23/23**（默认 void）；command `fabric-20261225-024513` **26/26**（默认 void）；raw43 显式 void `fabric-20261224184606-void` **22/22**；raw38 显式 lockdown chat `fabric-20261224184651-chatdisplay` **13/13**；zero69 显式 lockdown interval=0 `fabric-20261224184802-zero69` **7/7**。
- **真客户端（client-e2e）**：**进行中/待回填**——默认 void 视觉（纯虚空无地形/实体、仅自己）、W/A/S/D/space/shift/飞行/跳跃/末影珍珠/传送/传送门/控制台 `/tp` 位移=0、鼠标视角可动且不被拉回、客户端 Mod 输入冻结（GUI/聊天仍可操作）、认证后回原位可动、`/logout` 回 void 固定、lockdown 显式配置回归、title/actionbar/i18n 在 void 正常、854×480 zh_cn 等。
- **边界**：raw 只验证协议层位置回包/视角保留/认证移动持久化；真客户端输入冻结与视觉待 task-74+；末影珍珠/传送门/外部 `/tp` 未做 raw 专项注入（分别由锁定物品/交互保护、玩家命令白名单与每 tick 维度/位置拉回覆盖，真客户端可验 `/tp` 后回 void）；`allowTravel` 无独立 Fabric 事件钩子（本分支现状），以每包+每 tick 强制为安全边界；显式 lockdown 全量真客户端回归待 client-e2e；默认 void 已使 `safeSpawn`/`inventoryBackup` 同时开启的配置回退 lockdown。

### 8.6 task-76/81/82 安全隔离加固（2026-12-25；用户“绝对保证安全”，sec-auditor/sec-redteam 独立审计）

- **P0-1 C2S 绕过**：锁定玩家仅白名单放行 TeleportConfirm/KeepAlive/ClientSettings/CustomPayload/CommandExecution/RequestCommandCompletions/ChatMessage（后三者带既有 guard）；`onSpectatorTeleport` 及 abilities/query/recipe/advancement/commandblock/structure/jigsaw/book/boat/pong/handswing/close/difficulty/session 等全部 HEAD cancel；`IsolationSecurityPolicy.LOCKED_C2S_DENY/ALLOW` + 单测。
- **P1-2 join 窗口**：`LockedPacketFilter` 在 locked 且未 `isolationVoidActive` 时丢弃 52 类 world/entity/block/particle/sound/map/border/position 包；`isolationVoidActive` 先于 changeGameMode+teleport 置位（void 包放行）；`refreshAnchor`/`onPreLock` 等不变；raw76：新玩家+重连 void respawn 前 0 overworld chunk/spawn/position/respawn。
- **P1 同名顶号**：`ServerLoginNetworkHandlerMixin.acceptPlayer` HEAD → `rejectDuplicateLogin`（旧 void/认证会话保留、新连接拒；大小写/UUID 同拒；正常重连不误伤）；raw81。
- **P2 别名**：`onServerStarted` 调 `FabricCommands.registerConfiguredAliases`；`/l /reg /cp /ul` 注册且 locked gate/权限正常；raw81。
- **P2 他人信息**：`shouldFilterLockedInfo` 覆盖整个 locked 周期；PlayerList/PlayerRemove 重写为 self-only；Team/BossBar/Scoreboard/其他 chat/chat suggestions/death/header/join-leave 系统消息丢弃；auth 后 `finalizeAuthSuccess` 重发全量 PlayerList + TeamS2C + 显示槽 Scoreboard change packets + 命令 BossBar（直发 `BossBarS2CPacket.add`，修复 `onPlayerConnect` no-op）；`/logout` 移除他人并重隐；再 login 再恢复；raw82 8/8，sec-auditor t82 待最终 jar 复测。
- **独立安全审计（sec-auditor，最终 jar `dcb59d79…`）**：t76 18/18、t81 8/8、t82 5/5（BossBar auth 恢复 1）、t82chat PASS、lockdown 回归 4/4 全部 PASS；`security-audit\REPORT.md` §0/§1/§2.4/§9。
- **踢出/超时**：`isolationVoidDisconnecting` 在 `disconnect()`/`onDisconnected`/`onDisconnect` 期间关闭过滤，clearTitle 先于 restore，确保 ClearTitle/Overlay/Respawn/position/Kick 全交付，raw69 28/28。

### 8.7 task-87 真客户端移动冻结修复（2026-12-25，client-e2e 实测）

- **问题**：`ClientPlayerEntityMixin` HEAD 清 input/velocity 被 1.20.1 `ClientPlayerEntity.tickMovement()` 后段 `Input.tick(ZF)V`（KeyboardInput.tick 按仍按住的键重填 movementForward/Sideways/jumping/sneaking）覆盖；真客户端按住 W/A/S/D/SPACE/SHIFT/疾跑/飞行 1–2s 出现 0.10–0.36 格客户端预测漂移（服务端 RCON 始终锚点、clamp 正常）。
- **修复（`f3976b5`；jar `0aa3fa81…`）**：保留 HEAD 清除，新增 `@Inject(tickMovement, @At(value="INVOKE", target="Lnet/minecraft/client/input/Input;tick(ZF)V", shift=AFTER))` 立即清空全部 input 按键/movement + velocity/fall + 取消潜行/疾跑，并 `tickMovement` TAIL 再清；refmap 核对（Input.tick→class_744.method_3129(ZF)V；tickMovement→class_746.method_6007()V）；未改其他客户端 mixin/服务端。
- **真客户端 p8-void-freeze：47/47 PASS**：9 项输入（W 2s、S、A、D、SPACE 1.5s、SHIFT、W+SPACE 飞行、+SPRINT、+SHIFT）maxDev=0.00/finalDev=0.00；`/logout` 后 W 2s maxDev=0.00；look yaw65/pitch−22 保持、posDev=0.00；`/register` 回原位/清空/绿字/可动；`/login gui`、错密 2→1 等 PASS。raw73 新 jar `fabric-20261225-040942` 16/16。

### 8.8 task-91 重锁清理社交元数据（2026-12-25，client-e2e p8-tab 实测；用户确认设计）

- **问题**：`/logout` 重锁后 Tab 他人已移除（task-82），但认证期间客户端已收到的 sidebar/team/bossbar 仍保留（`0aa3fa81` p8-tab：`sidebar=t74`、`bossBars=1`、`team=present/BTeam=present` 3 FAIL）。
- **修复（`bbc946f`；jar `0b01bf92…`）**：`relockAfterLogout` 调 `clearScoreboardTeamBossBarForLocked`（`isolationListSyncBypass`）：Team `updateRemovedTeam`；每个 objective 的 `ScoreboardPlayerUpdate(REMOVE)` + `ScoreboardObjectiveUpdate(REMOVE_MODE)` + 19 槽 `ScoreboardDisplayS2CPacket(slot,null)`；viewer 命令 BossBar `BossBarS2CPacket.remove(uuid)`（server viewers 保留，auth 直发 `BossBarS2CPacket.add` 恢复）；初始 locked 仍无 meta、锁定后新包仍过滤、显式 lockdown 不变；反复 logout/login 清/恢复。
- **验证**：raw91 有状态 7/7（`fabric-20261224204425-task91`：locked 0 meta→auth add→logout remove/clear→locked 新 meta 被过滤→login restore→再 logout clear→再 login restore）；真客户端 **p8-tab 19/19 PASS**（`0b01bf92`，sidebar null/bossBars=0/team absent）、p8-void-freeze 47/47；最终 jar raw82 8/8、raw69 28/28、raw69-zh 27/27、raw73 16/16、raw76 17/17、raw81 16/16；82 tests 不变。
