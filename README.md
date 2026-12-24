# UniLogin — Minecraft 1.19.4 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，
只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256
哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是
`1.19.4-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar），已按
`main/docs/RETROFIT_CHECKLIST.md` 与 `1.20.1-Fabric` 最终标准（`0b01bf92…`）/`1.21.1-Fabric`
（`33656ba3…`）完成 actionbar/i18n、默认 void + 完全冻结、纯 datapack 空维度与安全隔离加固。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `1.19.4-Fabric`（独立 orphan 分支，无共同历史） |
| Minecraft / 加载器 | `1.19.4` / Fabric Loader 0.16.14 + Fabric API 0.87.2+1.19.4 |
| 映射 / 构建 | Yarn `1.19.4+build.2`（v2） / Fabric Loom 1.7.4 / Gradle 8.8 wrapper / JDK 17 |
| Spec Version | 1.0 |
| Protocol Version | 1（通道 `unilogin:auth`，统一封套见 PROTOCOL.md） |
| Schema Version | 1（SQLite / MySQL / MariaDB / PostgreSQL / H2） |
| API Version | 1.0.0（`io.github.codfish789.unilogin.api`） |
| Mod Version | 1.0.0 |
| Mod ID / groupId | `unilogin` / `io.github.codfish789` |
| 产物 | `build/libs/UniLogin-1.0.0-1.19.4-Fabric.jar`（唯一 Universal Jar，Java 17 / major 61） |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 构建

环境：JDK 17（编译 toolchain 17 + `options.release = 17`；Gradle 8.8 wrapper 随仓库提供）。首次构建
需要访问 Maven Central、`https://maven.fabricmc.net/` 与 Mojang 版本元数据。仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.19.4-Fabric.jar`（`build/libs` 内唯一交付 jar）。
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5，**91 tests / 15 suites**：密码/BCrypt-SHA256 KAT、
  协议编解码与向量、RSA/AES 加密、nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置、10 语种
  i18n/167 键、提醒样式、隔离与安全策略表、API/审计脱敏，以及 1.19.4 专用适配/真实包清单反射校验）。
- Fabric API、Minecraft 与 Fabric Loader 由运行环境提供，**不内嵌**；SQLite JDBC、MySQL/MariaDB/
  PostgreSQL/H2 驱动、HikariCP 与 BCrypt 等以扁平方式内嵌进主 jar（见 `build.gradle`；`org/sqlite`
  native 资源不可 relocated）。`fabric.mod.json` 要求 `minecraft ~1.19.4`、`fabricloader >=0.15.0`、
  `java >=17`、`fabric-api`。

## 安装

- **服务端**：把 `UniLogin-1.0.0-1.19.4-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader 与
  Fabric API；服务端不需要任何客户端 Mod）。首次启动生成 `config/unilogin/config.json`、SQLite
  数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认
  弹出登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。
- **跨加载器互通（CONTRACT §3.4）**：同 MC 版本（1.19.4）的 Fabric/Forge 实现使用同一 `unilogin:auth`
  原始载荷字节（`[discriminator = messageType] || appFrame`，不依赖 FML 通道握手）、同一 Schema v1
  与相同 API 语义，设计上可互连并共享账号数据库。本分支收发走 Fabric API 0.87.2 的 `Identifier` 通道
  API（1.19.4 没有 1.20.2+ 的 Configuration 阶段/typed payload）。跨加载器端到端实测状态以
  `docs/VERIFICATION.md` 为准；未实测的组合不视为已验收。

## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/login gui`（切回窗口登录）；默认别名 `/reg`、`/l`、`/cp`、`/ul`。
- 管理员（OP4 或 `unilogin.admin.*` 权限节点）：`/unilogin register|unregister|changepassword|
  forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）；账号临时封禁开
  （5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认休眠；LAN
  默认不认证；`inventoryBackup`/`safeSpawn` 默认关；`isolationMode` 默认 `void`。全部键与默认值以
  `docs/contracts/RUNTIME.md` 为唯一权威（UX 增补见 `docs/UX_STANDARD.md`）。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（由服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。
- **1.19.1+ 聊天签名合规**：未认证聊天/命令拦截通过官方 Fabric `ServerMessageEvents.ALLOW_CHAT_MESSAGE`
  在广播前取消，**不修改已签名消息**、不伪造签名；不会因改写签名触发 chat validation kick。

## 未认证隔离模式（默认 `void` / 显式旧 `lockdown`；2b2t 等待服风格）

`protocol.isolationMode`：**默认 `void`**（新生成 `config.json` 写 `"isolationMode": "void"`；键缺失 /
非法 / 非字符串回退 `void` 并 WARN，不回显非法值）；显式 `"lockdown"` 仍支持（旧原地保护模式）；
大小写不敏感、忽略首尾空白。`/unilogin reload` 只影响新会话与下一次重锁，已在线会话保持当前隔离
直到重锁/重连。

- **`void`（默认，2b2t 等待服风格）**：新加入的未认证/未注册玩家或 `/logout` 重锁玩家：保存返回锚点
  （原维度、坐标、朝向与原 gamemode）→ 切换 `SPECTATOR` → 传送到 `unilogin:void` 中按其 UUID 确定的
  网格点（512 格间隔、y=100、±524288 内）——不同未认证玩家互不可见，附近无地形/方块/其他实体（只显示
  自己）。**位置完全锁死、无法移动**（W/A/S/D、空格、Shift、跳跃、飞行等位移全部无效；只保留鼠标环顾）：
  - **服务端**：void 锁定玩家的任何带位置移动包（`PlayerMoveC2SPacket`）**不再有 250ms 节流，立即**
    `requestTeleport` 拉回 void 锚点，并清零速度/fall/onGround；`ProtectionManager` 每个 tick 对 void
    锚点与维度做检查并立即拉回；look-only 包允许通过并同步锚点朝向，拉回时保持当前 yaw/pitch，
    **不重置视角**；交互/攻击/使用/容器/聊天/命令仍按锁定保护。当前分支无独立 `allowTravel` 钩子，
    安全由“每包立即拉回 + 每 tick 位置/维度强制 + 命令白名单”保证（raw73/raw76 实测）。
  - **客户端 Mod**：`ClientPlayerEntityMixin` 在锁定状态（已接受 Challenge、未认证，含 void / lockdown /
    GUI / CHAT）清零全部移动输入（前进/后退/左右/跳跃/潜行）与速度/fall、取消疾跑——在 1.19.4
    `ClientPlayerEntity.tickMovement()` 内 `Input.tick(ZF)V` 调用**之后（AFTER）并在 TAIL 再清一次**。
    1.19.4 字节码实查（`javap -c`）：`tickMovement` 在 offset 126 调用
    `net.minecraft.client.input.Input.tick:(ZF)V`，随后才消费移动输入；refmap 已将目标映射为
    `Lnet/minecraft/class_744;method_3129(ZF)V`。只清 HEAD 会被 `KeyboardInput.tick` 重新填充，本分支
    按 1.20.1 真客户端回归教训采用 AFTER+TAIL 双保险。不碰鼠标视角；不拦截 GUI/聊天/命令键盘；
    既有攻击/挖放/交互本地锁不变；认证成功后立即恢复正常移动。**1.19.4 真客户端按住键
    最大位移未实测（UNVERIFIED，见 VERIFICATION §7）**；服务端冻结已由 raw73 实测。
  - **原版/无 Mod（`s.hello=false`）**：不加载 Mixin，靠服务端每包/每 tick 立即拉回同样无法移动
    （raw73 用原生移动包验证；raw76 验证 look-only 保留）。
  - 常驻彩色 title `[ Register ]`/`[ Login ]`、纯命令 subtitle、actionbar `Time left / Attempts left`
    每秒刷新与 i18n 迟到刷新在 void 中照常工作；`/login gui` 在 void 中打开 GUI，认证成功回原世界原位/
    原 gamemode 并恢复移动；`/logout` 单条后回 void 同 spot 重新冻结。
- **`lockdown`（显式可选，旧行为）**：原地保护（禁止交互/攻击/使用/容器/聊天/命令；服务端移动拉回沿用
  250ms 节流）；不进入虚空、不隐藏地图/Tab；返回/重锁逻辑沿用原行为。显式
  `"isolationMode": "lockdown"` 的既有配置保持 lockdown；safeSpawn/inventoryBackup 同开时回退
  lockdown + WARN。
- **`unilogin:void` 维度是纯数据包（不注册 Java 维度）**：jar 内只有
  `data/unilogin/dimension/void.json`（255B，type `unilogin:void`、`minecraft:flat` +
  `minecraft:the_void`、layers `[]`、无 features/lakes/structures）与
  `data/unilogin/dimension_type/void.json`（505B）；Java 源码**零** `Registry.register` /
  `DimensionType` / `FabricDimensions` / `DimensionOptions` / `WorldPreset` /
  `RegistryKeys.DIMENSION_TYPE` 注册；`unilogin:void` 在 Java 中只是字符串常量与注释；世界注册表只有
  只读查询 `server.getWorld(RegistryKey.of(RegistryKeys.WORLD, id))` / `player.getWorld().getRegistryKey()`；
  无 Java 维度/世界生成/传送门或命令入口；数据包由服务端启动时从 mod jar 的 `data/` 载入动态注册表。
  不借用原版维度/末地等效；`effects: minecraft:overworld` 仅客户端天空渲染效果。若未来实现需要 Java
  注册维度，属于禁止变更，须停下报告。
- **回传兜底**：踢出/超时/断开/停服前会先恢复 gamemode 与原位置，避免 playerdata 保存为虚空/旁观者；
  重连时若 playerdata 仍残留 `unilogin:void`（崩服/强杀遗留），会先回到主世界安全出生点并恢复默认
  非旁观者 gamemode，再按正常流程处理（void 模式下重新进入虚空，返回锚点为主世界安全点）。
- **与 `protection.safeSpawn` / `protection.inventoryBackup` 不兼容**：这两个选项自行管理锚点/传送；
  同时开启时 effective mode 自动回退 `lockdown` 并 WARN（默认两者关闭）。不涉及数据库 schema/审计枚举
  变更。
- **安全隔离加固（对齐 1.20.1-Fabric task-76/81/82/91）**：
  - **C2S 允许列表**：锁定玩家只放行认证/聊天命令/连接保活所需的最小 7 项（`TeleportConfirm`、
    `KeepAlive`、`ClientSettings`、`CustomPayload`、`CommandExecution`（既有命令白名单）、
    `RequestCommandCompletions`（既有空结果守卫）、`ChatMessage`（既有 Fabric 拒绝非命令守卫））。
    其余 41 项全部拒绝，特别是原版 `SpectatorTeleportC2S`（未认证观察者传送到在线玩家，曾可借 Tab UUID
    反复抓取主世界地形/实体），以及 abilities / query NBT / recipe / advancement / command-block /
    structure / jigsaw / book / boat / pong / hand-swing / close-screen / difficulty / chat-session 等。
    `IsolationSecurityPolicy` 与 `LockedPacketFilter` 按 1.19.4 真实 packet 类逐一核对：本分支新增
    `Fabric1194RetrofitSecurityTest` 从测试类路径的 Minecraft jar 扫描出 1.19.4 play C2S 实际的 **48** 个
    packet 类，断言 41 deny + 7 allow 恰好无遗漏无重叠划分（且全部为真实 Yarn 类名）。
  - **进入 void 前 0 泄漏**：在 `isolationVoidActive` 置位前的 join 窗口，出站过滤丢弃所有世界数据/
    实体/方块/粒子/声音/地图/世界边界/**位置**包（`LockedPacketFilter` 52 类）；`JoinGame`/`Respawn`/
    `CustomPayload`/`KeepAlive`/聊天引导/title/subtitle/actionbar/`PlayerList`/背包/命令树等必要包保留。
    进入 void 的传送先置位活动标记再发送，因此 void 区块/位置/标题/actionbar/i18n 正常到达。新玩家与
    已注册玩家重连在 void respawn 前 **0 overworld chunk / 0 spawn_entity / 0 position / 0 respawn**
    （登录包仍带维度名 `minecraft:overworld`，不含坐标/世界数据；raw76 实测）。
  - **同名顶号**：在 `ServerLoginNetworkHandler.acceptPlayer` 之前（早于原版 `createPlayer` 的
    `duplicate_login` 踢旧逻辑）拒绝同名（大小写不敏感）/同 UUID 的新连接，旧会话（void 锁定或已认证）
    保持不变；正常重连不受影响（raw81 实测）。
  - **命令别名**：`/l`、`/reg`、`/cp`、`/ul` 等在服务器启动后补注册（修复回调早于配置加载导致别名
    缺失）；锁定态仍按既有命令白名单/权限拦截（raw81 实测 + 启动日志）。
  - **他人信息**：锁定 void 玩家 Tab 仅自己（`PlayerList`/`PlayerRemove` 逐条重写为仅自己；他人
    ADD/UPDATE/REMOVE/延迟/显示名全部丢弃）；同时屏蔽 Team、BossBar、Scoreboard、其他玩家聊天/聊天
    建议、死亡消息、Tab 页眉页脚及“X joined/left the game”系统消息。认证成功后（`/register`、`/login`、
    GUI、自动登录）重新下发完整玩家列表、当前 Team、已显示 Scoreboard 目标/分数/显示槽与命令 BossBar
    （直接重发 `BossBarS2CPacket.add`，修复 `onPlayerConnect` 对已在 viewers 集合的玩家 no-op）；
    `/logout` 重新隐藏并从 Tab 移除他人，再登录再恢复（raw82 8/8 实测）。
  - **重锁清理（task-91）**：`/logout`（或任何认证→锁定）时，除从 Tab 移除他人外，服务端主动下发清理
    包：移除全部 Team、每个 Scoreboard objective 的分数/目标、19 个显示槽置空、对当前 viewer 的命令
    BossBar 发 remove；客户端不再残留认证期间的 sidebar/team/bossbar。清除包走专用 bypass 放行，
    锁定后的新 Team/Scoreboard/BossBar 包仍被过滤；初始锁定仍无这些 meta；`/register`、`/login`、GUI、
    自动登录后全量恢复（含 Team/Scoreboard/命令 BossBar / 完整 PlayerList）；反复 logout/login 均
    清除/恢复。1.19.4 使用 `ScoreboardPlayerScore`/`ScoreboardPlayerUpdateS2CPacket`/
    `ScoreboardDisplayS2CPacket`/`TeamS2CPacket`/`BossBarS2CPacket` 等 1.19.4 真实 API（编译 + 反射测试）；
    raw91 有状态 7/7（RCON 建 team/objective/sidebar/BossBar，raw 无 RCON 观测）。
  - **踢出 drain**：断开/踢出前先 `ClearTitles` + 空 `OverlayMessageS2CPacket` 再 Kick；raw69 第 3 次错密
    实测 clear 后 disconnect，`ClearTitle` 与空 actionbar 均到达。
  - **独立审计**：本分支未另请 sec-auditor 独立审计；按 1.20.1 的 raw76/81/82/91 场景在本分支逐项实测
    （raw76 17/17、raw81 16/16、raw82 8/8、raw91 7/7）。显式 `lockdown` 不套用 void 的隐藏/中央冻结
    语义（保留旧行为）。
- **已知边界**：`Tab` 玩家列表在 void 锁定期间仅自己（见上）——与旧 lockdown 不同，显式 lockdown 仍
  可看地图/Tab；外部模组通过自定义 `ServerBossBar` 而非 `BossBarManager` 管理的 BossBar 不在重发范围；
  非加入/离开类的服务器自定义系统公告（GameMessage）不逐条过滤；外部控制台/RCON 强制传送在 void 中
  由下一 tick 拉回；未做末影珍珠/传送门 raw 专项注入；**真实 1.19.4 客户端未测试**（移动冻结输入、
  actionbar 视觉、GUI/眼睛/小窗等均 UNVERIFIED，见 `docs/VERIFICATION.md` §7）。

## 登录提醒与显示位置

成功连接后首次聊天指引（含 `[Window login]` 可点击按钮）仍只发送一次。CHAT 模式未认证期间，
`protocol.chatReminderIntervalSeconds` 默认 10 秒、`protocol.chatReminderDisplay` 默认 `title`：

- **`title`（默认）**：三层常驻提醒，**所有无 Mod / 原版（vanilla）玩家同样收到**（`s.hello=false`
  路径不依赖 ClientHello / GUI 模式）：
  - **大标题（title）**：`[ Register ]` / `[ Login ]`，逐字青→紫渐变、加粗、彩色方括号
    （`TitleFade(0, 1_000_000, 0)` + `TitleS2CPacket` + `SubtitleS2CPacket`；不因刷新重发/重置）。
  - **副标题（subtitle）**：**只保留命令提示**：`/register <password> <confirm>` / `/login <password>`
    （命令青色加粗、参数灰色；**不再含秒数/剩余次数**）。
  - **最小号标题 = 快捷栏上方 actionbar（`OverlayMessageS2CPacket`）**：`Time left: 59s · Attempts left: 3`
    （10 语种本地化标签；标签灰色、数字金色加粗、中间点深灰）。倒计时按服务端 `authDeadline`
    **每秒刷新**；启动时发 TitleFade+Title+Subtitle+actionbar，之后每秒只重发 actionbar（不重置 title
    fade、不闪断）；`Attempts left` 取服务端真实 `s.remainingAttempts`（3→2→1；错密后检测到变化即时
    刷新，不等下一整秒）；Register 与 Login 表单都显示（Register 初始 3）。
  - **清除**：认证成功、打开 GUI（含 `/login gui`、REAUTH）、切回 GUI、断开、踢出/超时、切 `chat` 或
    `interval=0` 时同时清 title+subtitle+actionbar（`ClearTitleS2CPacket(true)` +
    `OverlayMessageS2CPacket(Text.empty())`）；第 3 次错密前 actionbar 为 `Attempts left: 1`，第 3 次失败
    踢出时同时清空。`/logout` 回 CHAT 后立即常驻 `[ Login ]` + `/login <password>` + 新的
    `Time left` / `Attempts left: 3`。`chatReminderIntervalSeconds` 在 title 模式下只控制“启用/关闭”
    （`>0` 常驻，刷新固定 1 秒；`0` 完全不显示 title/subtitle/actionbar）。
- **`chat`**：每 10 秒在聊天栏发送一条简短提醒（含剩余秒数，如 `/register <password> <confirm> (49s)` /
  `Please log in: /login <password> (50s)`），**不显示 title/actionbar**。
- **`protocol.chatReminderIntervalSeconds: 0`**：完全关闭周期提醒（首次聊天指引仍发送；不显示
  title/subtitle/actionbar）。
- `protocol.chatReminderDisplay` 大小写不敏感（`title`/`chat`，非法值回退 `title` 并记录 WARN），写入
  生成的 `config.json`；`/unilogin reload` 后立即按新显示/间隔生效。
- 10 语种 i18n：`unilogin.reminder.subtitle.register/login`（纯命令提示，无占位符）与
  `unilogin.reminder.actionbar`（`{seconds}`、`{attempts}`）每语种齐全，总 **167 keys** parity；
  `zh_cn` 精确 `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`；标题/副标题/actionbar 使用 ASCII 与
  既有 `·`，无缺字风险。
- **i18n 兼容（task-71）**：客户端 `ClientSettings` 的语言可能晚到（无 Mod/vanilla 常见），或在运行中
  切换。若**有效显示 locale 确实变化**且当前未认证 + CHAT + 常驻 title 已激活（`display=title`、
  `interval>0`），服务端立即按新 locale 重发 **title + subtitle + actionbar**（不重复 guide、不改
  `authDeadline`/真实 `remainingAttempts`、不 clear；每秒 actionbar 继续）。`ClientHello` 带
  `locale=zh_cn` 时初始即中文；GUI / 已认证 / `display=chat` / `interval=0` / title 未激活时不会误发。
  raw69-zh 实测 27/27（晚到 zh_cn↔en_us、hello zh 初始、错密 attempts 保留中文/英文切换）。
- 1.19.4 使用原生 `TitleS2CPacket`/`SubtitleS2CPacket`/`TitleFadeS2CPacket`/`ClearTitleS2CPacket`/
  `OverlayMessageS2CPacket`；无自定义字体依赖。**真实客户端视觉（渐变/布局/854×480）未实测**。

## 1.19.4 适配要点

- **网络**：1.19.4 没有 1.20.2+ Configuration 阶段与 `PayloadTypeRegistry`/`FabricPacket`。使用 Fabric API
  0.87.2 的 `Identifier` 通道 API（`ServerPlayNetworking`/`ClientPlayNetworking`），载荷即协议 wire 字节；
  1.19.4 的 `ServerPlayNetworkHandler.sendPacket(Packet)` 被 Mixin 用于出站过滤。
- **聊天签名**：`ServerMessageEvents.ALLOW_CHAT_MESSAGE`（1.19.1+）；不改签名消息。
- **GUI**：1.19.4 无 `DrawContext`，`LoginScreen`/`EyeButton` 用 `MatrixStack` + `DrawableHelper.fill` +
  `FontRenderer.drawWithShadow`；`ClickableWidget.renderButton` 为 public。
- **空维度**：1.19.3+ 数据驱动维度 JSON 自动加载；`player.getWorld()` 即 `ServerWorld`（无
  `getServerWorld()`）；`ServerCommandSource.sendFeedback(Text, boolean)`（无 Supplier 重载）。
- **1.19.4 包清单**：`IsolationSecurityPolicy` 的 52 pre-void / 10 other-info S2C 与 41 deny + 7 allow
  C2S 名称全部在 1.19.4 真实类上解析通过；实际 play C2S 类恰为 48（由 `Fabric1194RetrofitSecurityTest`
  从 Minecraft jar 扫描断言）。
- **客户端移动锁字节码**：1.19.4 `ClientPlayerEntity.tickMovement()` 在 offset 126 调用
  `Input.tick(ZF)V`（`javap -c` 实查）；refmap 生成 `Input;tick(ZF)V → class_744;method_3129(ZF)V`。
  `ClientPlayerEntityMixin` 的 HEAD + AFTER + TAIL 三处注入；AFTER 目标在编译期已由 Mixin AP 映射。
- **未使用**：Configuration 阶段网络、`FabricPacket`、`DrawContext`、`Identifier.of`、`getServerWorld()`。

## 契约与文档

- 分支声明与基线：[CONTRACT.md](CONTRACT.md)
- 统一 UX 标准副本（与 main 最新逐字节一致）：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)
- Retrofit 统一清单（main）：`docs/RETROFIT_CHECKLIST.md`（本分支未复制，以 main 为准）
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
