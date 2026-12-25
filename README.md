# UniLogin — Minecraft 1.20.2 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，
只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256
哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是
`1.20.2-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar）。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `1.20.2-Fabric`（独立 orphan 分支） |
| Minecraft / 加载器 | `1.20.2` / Fabric Loader 0.16.14 + Fabric API 0.91.6+1.20.2 |
| Spec Version | 1.0 |
| Protocol Version | 1（通道 `unilogin:auth`，统一封套见 PROTOCOL.md） |
| Schema Version | 1（SQLite / MySQL / MariaDB / PostgreSQL / H2） |
| API Version | 1.0.0（`io.github.codfish789.unilogin.api`） |
| Mod Version | 1.0.0 |
| Mod ID / groupId | `unilogin` / `io.github.codfish789` |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.2-Fabric.jar`（唯一 Universal Jar，Java 17 / major 61） |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 构建

环境：JDK 17（编译 toolchain 17；Gradle 8.8 wrapper 随仓库提供）。首次构建需要访问 Maven Central 与
`https://maven.fabricmc.net/`。仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.20.2-Fabric.jar`（唯一交付 jar）。
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5：密码/BCrypt-SHA256 KAT、协议编解码与向量、RSA/AES
  加密/跨 JDK、nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置、i18n、命令与审计脱敏等）。
- Fabric API、Minecraft 与 Fabric Loader 由运行环境提供，不内嵌；SQLite JDBC、MySQL/MariaDB/
  PostgreSQL/H2 驱动、HikariCP 与 BCrypt 以 Fabric jar-in-jar（`META-INF/jars`）内嵌。

## 安装

- **服务端**：把 `UniLogin-1.0.0-1.20.2-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader 与
  Fabric API；服务端不需要任何客户端 Mod）。首次启动生成 `config/unilogin/config.json`、SQLite
  数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认
  弹出登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。
- **跨加载器互通（CONTRACT §3.4）**：同 MC 版本的加载器（若存在其它 1.20.2 分支，如 Forge/NeoForge）
  使用同一 `unilogin:auth` 原始 `CustomPayload` 字节（`[discriminator = messageType][appFrame]`，不依赖
  Forge FML 通道握手）、同一 Schema v1 与相同 API 语义，协议上可互连并共享账号数据库。本分支的收发
  走原始自定义载荷。**本分支为独立 orphan 移植，尚未与其它 1.20.2 加载器做互连实测；跨加载器实测
  状态与证据以 `docs/VERIFICATION.md` 为准；未实测的组合不视为已验收。**

## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/login gui`（切回窗口登录）；默认别名 `/reg`、`/l`、`/cp`、`/ul`。
- 管理员（OP4 或 `unilogin.admin.*` 权限节点）：`/unilogin register|unregister|changepassword|
  forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）；账号临时封禁开
  （5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认休眠；LAN
  默认不认证；`inventoryBackup`/`safeSpawn` 默认关。全部键与默认值以 `docs/contracts/RUNTIME.md`
  为唯一权威。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（由服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。

## 未认证隔离模式（默认 `void` / 显式旧 `lockdown`；2b2t 等待服风格）

`protocol.isolationMode`：**默认 `void`**（新生成的 `config.json` 写 `"isolationMode": "void"`；键缺失 / 非法 / 非字符串回退 `void` 并 WARN）；显式 `"lockdown"` 仍支持（旧原地保护模式）；大小写不敏感、忽略首尾空白。`/unilogin reload` 只影响新会话与下一次重锁，已在线会话保持当前隔离直到重锁/重连。

- **`void`（默认，2b2t 等待服风格）**：新加入的未认证/未注册玩家或 `/logout` 重锁玩家：保存返回锚点（原维度、坐标、朝向与原 gamemode）→ 切换 `SPECTATOR` → 传送到 `unilogin:void` 中按其 UUID 确定的网格点（512 格间隔、y=100、±524288 内）——不同未认证玩家互不可见，附近无地形/方块/其他实体（只显示自己）。**位置完全锁死、无法移动**（W/A/S/D、空格、Shift、跳跃、飞行、末影珍珠等位移全部无效；只保留鼠标环顾）：
  - **服务端**：void 锁定玩家的任何带位置移动包（`PlayerMoveC2SPacket`）**不再有 250ms 节流，立即** `requestTeleport` 拉回 void 锚点，并清零速度/fall/onGround；`ProtectionManager` 每个 tick 对 void 锚点与维度做检查并立即拉回（即使被外部传送/传送门/控制台 `/tp` 带出，下一 tick 也拉回 void）；look-only 包允许通过并同步锚点朝向，拉回时保持当前 yaw/pitch，**不重置视角**；交互/攻击/使用/容器/聊天/命令仍按锁定保护。当前分支没有独立的 `allowTravel` 事件钩子，安全由“每包立即拉回 + 每 tick 位置/维度强制 + 玩家命令白名单”保证。
  - **客户端 Mod**：`ClientPlayerEntityMixin` 在锁定状态（已接受 Challenge、未认证，含 void / lockdown / GUI / CHAT）清零全部移动输入（前进/后退/左右/跳跃/潜行）与速度/fall、取消疾跑——**在 1.20.2 `tickMovement` 内的 `Input.tick(ZF)V`（KeyboardInput 按仍按住的键重填 input）之后立即清除，并在 tickMovement 末尾再清一次**（1.20.2 字节码调用在 offset 146，refmap 已核对 `Input.tick(ZF)V→class_744.method_3129(ZF)V`、`tickMovement→class_746.method_6007()V`）。不碰鼠标视角；不拦截 GUI/聊天/命令的键盘输入；既有攻击/挖放/交互本地锁不变。认证成功锁清除后立即恢复正常移动。**真实 1.20.2 客户端本轮未测（UNVERIFIED）**；1.20.1-Fabric 真客户端曾以同一设计实测 `p8-void-freeze` 47/47（9 项按键/组合 maxDev=0.00、logout 后 W 0.00），那是 1.20.1 证据（`client-e2e\logs\p8-p8-void-freeze-harness.log`），不冒充 1.20.2 实测。
  - **原版/无 Mod（`s.hello=false`）**：不加载 Mixin，靠服务端每包/每 tick 立即拉回同样无法移动（raw73 用原生移动包验证）。
  - 常驻彩色 title `[ Register ]`/`[ Login ]`、纯命令 subtitle、actionbar `Time left / Attempts left` 每秒刷新与 i18n 迟到刷新在 void 中照常工作；`/login gui` 在 void 中打开 GUI，认证成功回原世界原位/原 gamemode 并恢复移动；`/logout` 单条后回 void 同 spot 重新冻结。
- **`lockdown`（显式可选，旧行为）**：原地保护（禁止交互/攻击/使用/容器/聊天/命令；服务端移动拉回沿用 250ms 节流；客户端 Mod 同样本地冻结移动）；不进入虚空、不隐藏地图；返回/重锁逻辑沿用原行为。显式 `"isolationMode": "lockdown"` 的既有配置保持 lockdown。
- **`unilogin:void` 维度是纯数据包（不注册 Java 维度）**：jar 内只有 `data/unilogin/dimension/void.json`（242B，type `unilogin:void`、`minecraft:flat` + `minecraft:the_void`、layers `[]`、无 features/lakes/structures）与 `data/unilogin/dimension_type/void.json`（485B）；Java 源码**零** `Registry.register` / `DimensionType` / `FabricDimensions` / `DimensionOptions` / `WorldPreset` / `RegistryKeys.DIMENSION_TYPE` 注册；`unilogin:void` 在 Java 中只是字符串常量与注释；世界注册表只有只读查询 `server.getWorld(RegistryKey.of(RegistryKeys.WORLD, id))` / `player.getWorld().getRegistryKey()`；无 Java 维度/世界生成/传送门或命令入口（没有 `/unilogin ... void`，未认证玩家 `/tp` 等命令被白名单拒绝）。数据包由服务端在启动时从 mod jar 的 `data/` 载入动态注册表；客户端不接收/不注册自定义维度数据（只收到原版 login/respawn 的维度 id/资源 codec 与文本包），所以无 Mod 的原版客户端也能进入并由服务端拉回。不借用原版维度/末地等效；`effects: minecraft:overworld` 仅客户端天空渲染效果。若未来实现需要 Java 注册维度，属于禁止变更，须停下报告。
- **回传兜底**：踢出/超时/断开/停服前会先恢复 gamemode 与原位置，避免 playerdata 保存为虚空/旁观者；重连时若 playerdata 仍残留 `unilogin:void`（崩服/强杀遗留），会先回到主世界安全出生点并恢复默认非旁观者 gamemode，再按正常流程处理（void 模式下重新进入虚空，返回锚点为主世界安全点）。
- **与 `protection.safeSpawn` / `protection.inventoryBackup` 不兼容**：这两个选项自行管理锚点/传送；同时开启时 effective mode 自动回退 `lockdown` 并 WARN（默认两者关闭，不影响默认路径）。不涉及数据库 schema/审计枚举变更。
- **安全隔离加固（1.20.1 task-76/81/82 设计；2026-12-26 1.20.2 移植核验）**：
  - **C2S 允许列表**：锁定玩家只放行认证/聊天命令/连接保活所需的最小集合（`TeleportConfirm`、`KeepAlive`、`ClientOptions`（1.20.1 `ClientSettings`）、`CustomPayload`、`CommandExecution`（走既有命令白名单）、`RequestCommandCompletions`（既有空结果守卫）、`ChatMessage`（既有 Fabric 拒绝非命令守卫））。其余全部拒绝，特别是原版 `SpectatorTeleportC2S` 以及 abilities / query NBT / recipe / advancement / command-block / structure / jigsaw / book / boat / pong（1.20.2 `CommonPong`）/ hand-swing / close-screen / difficulty / chat-session / resource-pack-status 等。1.20.2 上 `sendPacket`/`onPong`/`onResourcePackStatus` 已移至 `ServerCommonNetworkHandler`，由新增 `ServerCommonNetworkHandlerMixin` 承接；`onClientOptions` 留在 `ServerPlayNetworkHandler`；纯策略表 `IsolationSecurityPolicy` 与 `IsolationSecurityPolicyTest` 已同步 1.20.2 名称（41 deny / 7 allow）。
  - **进入 void 前 0 泄漏**：在 `isolationVoidActive` 置位前的 join 窗口，出站过滤丢弃世界数据/实体/方块/粒子/声音/地图/世界边界/**位置**包（`LockedPacketFilter` 1.20.2 运行时 **51 类**；1.20.2 将 `PlayerSpawn` 并入 `EntitySpawn`、`PlayPing` 并入 `CommonPing`）；`JoinGame`/`Respawn`/`CustomPayload`/`KeepAlive`/聊天引导/title/subtitle/actionbar/`PlayerList`/背包/命令树等必要包保留。进入 void 的传送先置位活动标记再发送，因此 void 区块/位置/标题/actionbar/i18n 正常到达。1.20.2 raw76：新玩家与已注册重连 void respawn 前 **0 overworld spawn_entity / 0 position / 0 respawn**；raw 库 1.68 无法解码 1.20.2 `map_chunk`，故 chunk 由服务端只读诊断（`-Dunilogin.debug.outbound=true`）证明：进入 void 前 9 个 overworld `ChunkData` 均 `preFilter=true` 被丢弃，进入 void 后（客户端按 1.20.2 batch 协议 ack）`ChunkData` 均 `dim=unilogin:void, preFilter=false` 正常下发；详见 `docs/VERIFICATION.md`。登录包仍只带维度名 `minecraft:overworld`（无坐标或世界数据）。
  - **同名顶号**：1.20.2 登录改为 Configuration 阶段，无 `acceptPlayer`；在 `ServerLoginNetworkHandler.startVerify(GameProfile)` HEAD（离线 `onHello` 与在线模式认证回调都经过；早于 `PlayerManager.disconnectDuplicateLogins` 踢旧）拒绝同名（大小写不敏感）/同 UUID 的新连接，旧会话（void 锁定或已认证）保持不变；正常重连不受影响。`PlayerManager.onPlayerConnect(ClientConnection, ServerPlayerEntity, ConnectedClientData)` 的既有 guard 保留为第二层。
  - **命令别名**：`/l`、`/reg`、`/cp`、`/ul` 等在服务器启动后补注册；锁定态仍按既有命令白名单/权限拦截。
  - **他人信息**：锁定 void 玩家 Tab 仅自己（`PlayerList`/`PlayerRemove` 逐条重写为仅自己；他人 ADD/UPDATE/REMOVE/延迟/显示名全部丢弃）；同时屏蔽 Team、BossBar、Scoreboard、其他玩家聊天/聊天建议、死亡消息、Tab 页眉页脚及“X joined/left the game”系统消息。认证成功后（`/register`、`/login`、GUI、自动登录）重新下发完整玩家列表、当前 Team、已显示 Scoreboard 目标/分数/显示槽（1.20.2 `ScoreboardDisplaySlot.values()` 枚举）与命令 BossBar（直接重发 `BossBarS2CPacket.add`）；`/logout` 重新隐藏并从 Tab 移除他人，再登录再恢复。
  - **独立安全审计状态**：1.20.1 最终 jar `dcb59d79` 曾由 sec-auditor 独立复测 t76 18/18、t81 8/8、t82 5/5、t82chat、显式 lockdown 4/4 全绿（结论在 `security-audit\REPORT.md`，属 **1.20.1** 证据）。**1.20.2 本轮尚无独立安全审计/red-team 复测**；本分支以 raw76 17/17、raw81 16/16、raw82 8/8、raw91 7/7 自测通过，独立复审待后续。
  - **重锁清理（task-91 设计）**：`/logout`（或任何认证→锁定）时，除从 Tab 移除他人外，服务端主动下发清理包：移除全部 Team、每个 Scoreboard objective 的分数/目标、19 个显示槽置空、对当前 viewer 的命令 BossBar 发 remove；客户端不再残留认证期间的 sidebar/team/bossbar。清除包走专用 bypass 放行，锁定后的新 Team/Scoreboard/BossBar 包仍被过滤；初始锁定仍无这些 meta；`/register`、`/login`、GUI、自动登录后全量恢复；反复 logout/login 均清除/恢复。1.20.2 **raw91 有状态 7/7 PASS**（含 auth 后 BossBar `boss_bar:1`、logout 后同 UUID remove、再 login 同 UUID 恢复）；真实 1.20.2 客户端版 `p8-tab` 19/19 为 1.20.1 证据，**1.20.2 真客户端未测**。
  - **踢出/超时 drain（1.20.2 适配）**：`isolationVoidDisconnecting` 期间先 `clearTitle` 再恢复；1.20.2 恢复传送产生的 `PlayerRespawn/PositionLook/ChunkData` 不再发给即将被踢的客户端（pre-void 过滤继续生效，并额外抑制 Respawn，避免客户端回 `TeleportConfirm` 造成 RST 丢 Kick）；延迟一 server task 发送 Kick；`disconnect` 使用 1.20.2 common `DisconnectS2CPacket`。raw69 **28/28 PASS**（重复运行稳定收到 `kick_disconnect` 与 ClearTitle/空 actionbar）；无 hello 客户端按协议收本地化 disconnect（非自定义 KICK 帧）。
  - **边界**：外部模组通过自定义 `ServerBossBar` 而非 `BossBarManager` 管理的 BossBar 不在此重发范围（命令 BossBar 已覆盖）；非加入/离开类的服务器自定义系统公告（GameMessage）不逐条过滤；显式 `lockdown` 模式保持可见地图/Tab（不套用 void 的隐藏）。详见 VERIFICATION。
- **已知边界（1.20.2）**：`Tab` 仅自己/隐藏他人信息（task-82/91）；外部控制台/RCON 强制传送在 void 中由下一 tick 拉回（≤1 tick），玩家命令 `/tp` 被白名单拒绝；锁定后新 Team/Scoreboard/BossBar 包仍过滤；真客户端移动冻结/鼠标视角/actionbar 视觉 1.20.2 **未测**（需 client-e2e 用真实 1.20.2 客户端复验；1.20.1 真客户端证据见 `docs/VERIFICATION.md`）；非 en_us 真客户端 1.20.2 未逐语种目检。实测证据见 `docs/VERIFICATION.md`。
## 登录提醒与显示位置

成功连接后首次聊天指引（含 `[Window login]` 可点击按钮）仍只发送一次。CHAT 模式未认证期间，`protocol.chatReminderIntervalSeconds` 默认 10 秒、`protocol.chatReminderDisplay` 默认 `title`：

- **`title`（默认）**：三层常驻提醒，**所有无 Mod / 原版（vanilla）玩家同样收到**（`s.hello=false` 路径不依赖 ClientHello / GUI 模式）：
  - **大标题（title）**：`[ Register ]` / `[ Login ]`，逐字青→紫渐变、加粗、彩色方括号。
  - **副标题（subtitle）**：**只保留命令提示**：`/register <password> <confirm>` / `/login <password>`（命令青色加粗、参数灰色；**不再含秒数/剩余次数**）。
  - **最小号标题 = 快捷栏上方 actionbar（overlay message）**：`Time left: 59s · Attempts left: 3`（10 语种本地化标签；标签灰色、数字金色加粗、中间点深灰）。倒计时按服务端 `authDeadline` **每秒刷新**（`OverlayMessageS2CPacket`；启动时 `TitleFade(0, 1_000_000, 0)`+Title+Subtitle+actionbar，之后每秒只重发 actionbar，不重置 title fade、不闪断）；`Attempts left` 取服务端真实 `s.remainingAttempts`（3→2→1；错密/轮换后检测到变化在约 1 tick 内立即刷新，不等下一整秒）；Register 与 Login 表单都显示（Register 初始 3）。
  - **清除**：认证成功、打开 GUI（含 `/login gui`、REAUTH）、切回 GUI、断开、踢出/超时、切 `chat` 或 `interval=0` 时同时清 title+subtitle+actionbar（`ClearTitleS2CPacket(true)` + `OverlayMessageS2CPacket(Text.empty())`）；第 3 次错密前 actionbar 显示 `Attempts left: 1`，第 3 次失败踢出时同时清空。`/logout` 回 CHAT 后立即常驻 `[ Login ]` + `/login <password>` + 新的 `Time left` / `Attempts left: 3`。`chatReminderIntervalSeconds` 在 title 模式下只控制“启用/关闭”（`>0` 常驻，刷新固定 1 秒；`0` 完全不显示 title/subtitle/actionbar）。
- **`chat`**：每 10 秒在聊天栏发送一条简短提醒（如 `/register <password> <confirm> (49s)` / `Please log in: /login <password> (50s)`），**不显示 title/actionbar**；与 task-38 行为一致。
- **`protocol.chatReminderIntervalSeconds: 0`**：完全关闭周期提醒（首次聊天指引仍发送；不显示 title/subtitle/actionbar）。
- `protocol.chatReminderDisplay` 大小写不敏感（`title`/`chat`，非法值回退 `title` 并记录 WARN），写入生成的 `config.json`；`/unilogin reload` 后立即按新显示/间隔生效（清 title/actionbar 或开始常驻 title+actionbar / chat 周期）。
- 10 语种 i18n：`unilogin.reminder.subtitle.register/login`（纯命令提示，无占位符）与 `unilogin.reminder.actionbar`（`{seconds}`、`{attempts}`）每语种齐全；标题/副标题/actionbar 使用 ASCII 与既有 `·`，无缺字风险。854x480（427 逻辑宽）下 title 约 272px、subtitle 约 388–402px、actionbar 更短，均在屏内不裁切（这些像素实测来自 1.20.1-Fabric 真客户端；1.20.2 布局代码相同但本轮未做真实 1.20.2 客户端目检，详见 `docs/VERIFICATION.md`）。
- **i18n 兼容（task-71）**：客户端 `ClientSettings` 的语言（locale）可能晚到（无 Mod/vanilla 常见），或在运行中切换语言。若**有效显示 locale 确实变化**且当前是未认证 + CHAT + 常驻 title 已激活（`display=title`、`interval>0`），服务端会立即按新 locale 重发 **title + subtitle + actionbar**（不重复 chat guide、不改 `authDeadline`/真实 `remainingAttempts`、不 clear；每秒 actionbar 继续）。若 locale 在首次 title 前到达则首次即用该语言；`ClientHello` 带 `locale=zh_cn` 时初始即中文。GUI / 已认证 / `display=chat` / `interval=0` / title 未激活时收到 locale 变化不会误发 title/actionbar。
- 旧 jar（≤ `d89513dc`）把倒计时放在 subtitle；task-69 起按用户澄清迁移到 actionbar，证据与旧证据边界见 `docs/VERIFICATION.md` §4.12。

## 契约与文档

- 分支声明与基线：[CONTRACT.md](CONTRACT.md)
- 契约基线副本（不得在分支内私改）：
  [CONTRACT.md](docs/contracts/CONTRACT.md) ·
  [PROTOCOL.md](docs/contracts/PROTOCOL.md) ·
  [SCHEMA.md](docs/contracts/SCHEMA.md) ·
  [API.md](docs/contracts/API.md) ·
  [RUNTIME.md](docs/contracts/RUNTIME.md) ·
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md) ·
  [FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)
- 真实验证记录、未验证项与限制：[docs/VERIFICATION.md](docs/VERIFICATION.md)

## 许可证

MITNC-1.0；完整原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
