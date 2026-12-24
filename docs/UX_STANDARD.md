# UniLogin 试玩反馈后的统一体验标准（UX Standard / Post-Preview Delta）

> 状态：2026-12-24 经用户两轮试玩反馈确定；**适用于所有分支（现有与后续版本/加载器）**。
> 本文件是 `docs/contracts/`（冻结基线 `406c08b`）之上的增补规范；不改变 Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 的线缆与数据库主契约，新增配置/界面/隔离行为以此处为准。各分支须在 `docs/VERIFICATION.md` 记录与冻结基线的偏差和本标准实现/验证情况。

> **2026-12-25 用户新要求（默认隔离）**：**未登录/未注册的玩家默认应看到一片虚空，处于观察者（SPECTATOR）模式，且完全无法做任何移动**，类似 **2b2t 等待服务器**。`protocol.isolationMode` 默认改为 **`void`**；`lockdown` 仅作显式可选旧模式。void 内位置冻结（服务端即时拉回 + 客户端移动锁；vanilla/无 Mod 也不能移动）、不能离开 void/交互；title/subtitle/actionbar/i18n 继续正常。**仅对支持 datapack 自定义维度的版本（1.16+ 等）默认 `void`；1.12.2、1.14.4、1.15.2 等无 datapack 维度机制者禁止用 Java 注册维度/ModDimension/原版维度等效冒充，默认回退 `lockdown` 并在 README/VERIFICATION 明确标注例外（显式 `void` → fail-closed lockdown + WARN），不得冒充默认 void。** 各版本按此实现，暂不可行必须如实标例外/未验。详见 §5.2 的数据包要求。

## 1. 新增/调整的配置项（`config/unilogin/config.json` → `protocol`）

| 键 | 默认 | 取值 | 说明 |
| --- | --- | --- | --- |
| `chatReminderIntervalSeconds` | **10** | 0–300 | 周期提醒间隔秒；恢复契约默认 10。`0` 仅禁用周期提醒（首次 chat guide 始终发送）。 |
| `chatReminderDisplay` | **`title`** | `title` / `chat`（大小写不敏感、trim） | 周期提醒位置：`title` = 屏幕常驻彩色标题+副标题；`chat` = 聊天一行短提醒。非法值回退 `title` + WARN。 |
| `isolationMode` | **`void`** | `void` / `lockdown`（大小写不敏感、trim） | 未认证隔离方式。**`void`（默认）** = 空维度隔离 + SPECTATOR + 移动完全冻结（见 §5.2；2b2t 等待服风格）；`lockdown` = 显式可选旧模式（可见地图、禁止操作）。非法值回退 **`void`** + WARN。 |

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
    - **i18n（用户 2026-12-25 再次强调）**：actionbar 必须新增独立本地化 key（参考 `unilogin.reminder.actionbar`），**10 语种齐全**且 key/占位符 parity（含 `{seconds}`、`{attempts}`；标签/中点灰、数字金色 bold；不得硬编码英文）；subtitle 的 10 语种同步去掉秒数。`ClientSettings` 语言包**迟到**或玩家切换语言时，已显示的 title **和** subtitle **和** actionbar 都要按新 locale 刷新（不能只有每秒刷新的 actionbar 换语言）；hello 携带 locale 时初始即为该语言。测试至少覆盖 en_us 与 zh_cn 实际文本（`剩余时间：N 秒 · 剩余次数：N`），其余语种做完整性与占位符/样式断言。
  - `display=chat`：每 10 秒在聊天发一条 **单行短提醒**，无 title：Register `[UniLogin] /register <password> <confirm> (49s)`；Login `[UniLogin] Please log in: /login <password> (50s)`（或等价本地化单行，`visibleDelta=1`）。
  - `interval=0`：不常驻 title、无周期 chat 提醒，仅初始 1 条 guide。
- 所有文案 key 集尽量复用；新增标题/副标题等 key 必须 10 语种齐全、key parity 一致；`title.*` 文案值去掉 `- UniLogin`；`{prefix}` 的受信彩色模板不得被转义；历史旧消息不得误导（成功确认一行）。
- 1.7.10/1.6.4 等无 Actionbar/Title 的版本按其可用 API 做等价提醒（标题/聊天），至少满足：默认短消息、单条 logout、默认 10s 周期可由配置控制。

## 4. 未认证行为保护（所有版本，AuthMe 级）

- **客户端本地封锁**（有客户端 Mod 的版本）：已接受 Challenge 且未认证时拦截攻击/挖方块/放置/使用物品/实体交互（如 `MinecraftClient.doAttack/handleBlockBreaking/doItemUse` + `ClientPlayerInteractionManager` 对应方法），不进行本地预测；认证成功解锁；豁免/自动登录/无 Challenge 会话不误锁。
- **服务端强制拦截**：移动、区块交互、容器/背包、伤害/仇恨、传送门、聊天/私聊、非白名单命令、Tab 补全等；未认证取消 `PlayerActionC2SPacket`/Interact 时向该客户端回发真实方块状态/背包（block resync），避免 ghost 坑/ghost 方块。认证后可正常挖/放且持久。
- 真实客户端验收：未注册 GUI+CHAT 挖/放/右键无效、无 ghost、客户端不发交互包、RCON/存档真值不变、重连不变；认证后正对照可挖可放并持久。旧版本（1.6.4/1.7.10 等）网络与预测机制不同，按版本实现等价保护与实测。

## 5. 两种隔离模式

### 5.1 `lockdown`（显式可选旧模式，不再是默认）
- 玩家留在主世界原位置；能看到地图；一切操作被 §4 拦截；认证后解锁。

### 5.2 `void`（默认；空维度隔离 + 完全冻结，2b2t 等待服风格）
- **只通过数据包（datapack）定义维度，绝不在服务端 Java 代码注册维度**（用户 2026-12-25 明确要求：“unilogin:void 空维度不应该是注册在服务端的维度，而是一个数据包，绝对保证安全”）：以 Fabric 1.20.1 为例，`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`（`minecraft:flat` generator、biome `minecraft:the_void`、`layers: []`；纯 JSON 内嵌 mod jar 自动作为数据包加载，无需玩家安装/单独数据包；客户端不会收到数据包文件）。Java 仅 `getWorld` 查找/传送/权限控制；**不得**在 Java 注册维度（`Registry.register`/`DimensionType`/`ModDimensions`/服务端 World 创建等），**不得**用原版维度（末地/下界/主世界远坐标等）或服务端代码创建的维度冒充 `unilogin:void`。没有数据包维度机制的旧版本（如 1.12.2）须如实标“void 不支持/未实现”，默认隔离回退 lockdown 或按用户裁决，不得虚报默认 void。不提供传送门/命令入口，只有服务端隔离逻辑会传送未认证玩家；认证后回原世界；该维度仅服务端加载，不传给客户端。
- 未认证玩家（首次加入、`/logout` 重锁、REAUTH）：
  - 保存返回锚点（维度+坐标+朝向）与原游戏模式；
  - 切换 **SPECTATOR**（不可挖放/交互/受伤；保留标题与聊天 UI）；
  - 传送到 `unilogin:void` 的专属空区域（建议按 UUID 分散 ≥512 格，互相不可见；玩家周围 17³ 应无任何非空气方块、无其他地形/结构/实体）；
  - **移动完全冻结（2b2t 等待服式）**：SPECTATOR 但位置锁死；W/A/S/D、space、shift、飞行、跳跃、末影珍珠、骑乘、传送门、`/tp`、`/execute` 等都不能移动/离开/切维；允许鼠标环顾（look-only 包可更新朝向，不得每 tick 重置视角）；服务端 **不能有 250ms 节流**——任何位置包/位置变化立即 `requestTeleport`/refresh 回 anchor，tick 每 tick 检查并立即拉回 + 零 velocity/onGround/no fall；客户端 Mod 本地清零移动输入/速度（保留攻击/交互锁与聊天 GUI 操作）；vanilla/无 Mod 路径靠服务端每 tick 拉回也不能移动；不能交互/拾取/开容器/攻击；认证成功回原世界原位/原 gamemode 后正常移动；CHAT `/logout` 重进 void 再冻结；`/login gui` 期间仍在 void 固定；
  - 保持 §4 的客户端/服务端保护作为纵深防御；
  - 原版/无客户端玩家也可用（spectator、title/chat 提醒、命令 `/register` `/login` 照常）。
- 认证成功（GUI/聊天/自动）：恢复原游戏模式并传回原维度/位置；`/login gui` 时仍在 void 打开 GUI，成功后返回；未认证关 GUI 仍在 void。
- 回传兜底：超时/kick/正常断开前尽量回原位置/原模式，避免 playerdata 停在 void；若重连检测到玩家在 `unilogin:void`（崩服/强杀遗留），先回主世界安全出生点并恢复模式，再按正常流程进入 void；不得永久困在 void。
- 认证后的正常玩家不受 void 影响、不在 void 停留；主世界生成/数据正常。
- 与 `pending_restore`/`safeSpawn`/`inventoryBackup` 的组合默认关闭；void 模式下同时开启须明确标注不支持或安全处理，VERIFICATION 记录未测边界。
- 默认 **`void`**（fresh config 写入 `"isolationMode":"void"`；显式 `"lockdown"` 仍可用；非法回退 `void`+WARN）。真客户端验收：void 干净天空截图（无 GUI 遮挡）、nonAir=0/entityCount=1、**默认配置下按住 W/A/S/D/space/shift 1–2s 位置 0 位移/不动**、look 可环顾、RCON/存档真值、认证后回原位/原模式并可移动、`/logout` 进 void 再冻结、重连兜底、多玩家互不可见；`lockdown` 显式配置回归无退化。

## 6. 版本/加载器适配指引

- **Fabric 1.20.1**：本标准的参考实现（HEAD 见 `BATCH_STATUS.md`）。
- **1.20.1 Forge / NeoForge**：同步 GUI/文案/提醒/时间次数/ghost 保护/隔离模式；Forge 真实客户端需处理 server-only Mixin 不能进通用配置；NeoForge 注意事件/网络差异。
- **1.21.1 Forge / Fabric / NeoForge**：在既有可构建/已验证基础上补齐本标准；1.21.x Configuration 阶段/自定义载荷/数据包维度差异需实测；NeoForge 1.21.1 自定义载荷协商限制如实记录。
- **1.7.10-Forge（RFG/GTNH/Java8）**：保留 GTNH 兼容；GUI/标题/提醒默认按本标准（1.7.10 无原生 actionbar 时用客户端 HUD 在快捷栏上方等效绘制；无 Mod/无 hello 保持单行 chat）；1.7.10 无 datapack 维度机制 → 按 §5.2 **不实现 void、不 Java 注册维度、不用原版维度/远坐标等效**；默认 lockdown、显式 void 单条 WARN fail-safe，README/VERIFICATION 如实标例外。真客户端需验 HUD 不与聊天末行重叠（actionbarY 取原生 actionbar 参考位，如 `scaledHeight-59`）、负坐标 resync、迟到 locale 三件套与安全项。
- **1.6.4-Forge（无 UUID、Packet250、无 Netty）**：按该版本能力适配 GUI/提醒/隔离；主键/通道等旧契约不变；不可行项如实记录。
- **1.12.2 及更早/其他版本**：先保证核心（协议/账号/命令/SQLite/安全/构建），再按本标准补齐 GUI/提醒/隔离/保护；不要只交脚手架。

## 7. 统一验收证据（每个分支/批次）

1. `./gradlew clean build` 全 tests（含新配置/提醒/隔离策略/纯 Java 测试）；
2. raw 协议 full + command 回归（默认配置不变时 23/23、26/26 等基线）；新提醒 raw 证据（title/chat/0）；
3. 真实客户端（至少目标版本的一个加载器；有 capability 时多加载器）：GUI 标题/眼睛/状态行/计时/次数、title 常驻彩色+每秒倒计时、chat 显示/0、logout 单条、认证清除、ghost 保护、lockdown/void、回传兜底；截图留存；
4. 未验证/不可行项如实写入 `VERIFICATION.md`；不把“旧版本”/“无真实客户端”说成已通过。
