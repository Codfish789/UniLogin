# UniLogin — Minecraft 1.18.2 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，
只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256
哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是
`1.18.2-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar）。

**默认隔离（2026-12-25 用户新标准）**：未登录/未注册玩家默认进入**纯 datapack JSON 定义**的空维度
`unilogin:void`，处于 **SPECTATOR** 且**位置完全冻结（2b2t 等待服风格；仅可环顾）**；`lockdown`
仅作为显式可选的旧模式保留。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `1.18.2-Fabric`（独立 orphan 分支，无共同父提交） |
| Minecraft / 加载器 | `1.18.2` / Fabric Loader 0.16.14 + Fabric API 0.77.0+1.18.2 |
| 映射 / 构建 | Yarn `1.18.2+build.4`；Gradle 8.8 wrapper；Fabric Loom 1.7.4；JDK 17 |
| Spec Version | 1.0 |
| Protocol Version | 1（通道 `unilogin:auth`，统一封套见 PROTOCOL.md） |
| Schema Version | 1（SQLite / MySQL / MariaDB / PostgreSQL / H2） |
| API Version | 1.0.0（`io.github.codfish789.unilogin.api`） |
| Mod Version | 1.0.0 |
| Mod ID / groupId | `unilogin` / `io.github.codfish789` |
| 产物 | `build/libs/UniLogin-1.0.0-1.18.2-Fabric.jar`（唯一 Universal Jar，Java 17 / major 61） |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 构建

环境：JDK 17（编译 toolchain/release 17）。首次构建需要访问 Maven Central 与
`https://maven.fabricmc.net/`（以及 Mojang piston-meta 下载 Minecraft 1.18.2）。仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.18.2-Fabric.jar`（唯一交付 jar；`remapJar` 产出）。
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5，**87 tests**：密码/BCrypt-SHA256 KAT、协议向量、
  RSA/AES/nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置默认 `isolationMode=void` 与回退、
  isolation 冻结策略、**锁定 C2S deny / 信息隐藏策略表（`IsolationSecurityPolicyTest` 5 项）**、i18n、审计脱敏、API 签名、title/actionbar 提醒与迟到语言刷新、1.18.2 资源/
  打包不变量等）。
- Fabric API、Minecraft 与 Fabric Loader 由运行环境提供，**不内嵌**；SQLite JDBC、MySQL/MariaDB/
  PostgreSQL/H2 驱动、HikariCP 与 BCrypt 等运行库全部 **flat** 内嵌进主 jar 根（`META-INF/jars`
  为空）。采用 flat 是因为 Fabric 嵌套 jar 在 Mod 自建工作线程上曾出现 `NoClassDefFoundError`。
- 1.18.2 适配要点：GUI 用 `MatrixStack`（1.18.2 无 `DrawContext`）与旧式 `ButtonWidget`/
  `renderTooltip`；聊天与斜杠命令都经 `ServerPlayNetworkHandler#onChatMessage`，由
  `ServerPlayNetworkHandlerMixin` 拦截；未认证免伤由 `ServerPlayerEntityMixin#damage` 实现
  （Fabric API 0.77.0+1.18.2 没有 `ServerMessageEvents` / `ServerLivingEntityEvents`）；
  命令通过 command-api-v1 注册；title 使用 1.18.2 拆分包（`set_title_text` / `set_title_subtitle` /
  `set_title_time` / `clear_titles`）与原生 `OverlayMessageS2CPacket`（actionbar）。

## 安装

- **服务端**：把 `UniLogin-1.0.0-1.18.2-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader 与
  Fabric API；服务端不需要任何客户端 Mod）。首次启动生成 `config/unilogin/config.json`、SQLite
  数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`。**不需要**任何外部数据包或
  额外模组：`unilogin:void` 的两个 JSON 随 jar 自动作为 datapack 加载。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认
  弹出登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。客户端模组还
  会在未认证时本地清零移动输入/速度（`ClientPlayerEntityMixin`，保留环顾与聊天/GUI 输入）。
- **跨加载器（CONTRACT §3.4）**：同 MC 版本分支共享 `unilogin:auth` 原始 `CustomPayload` 字节
  （`[discriminator = messageType][appFrame]`）、Schema v1 与 API 语义。本分支与 `1.18.2-Forge`
  （并行实现）的**跨加载器端到端实测未在本分支执行**，已实测范围与限制以 `docs/VERIFICATION.md`
  为准；未实测的组合不视为已验收。

## 统一 UX（AuthMe 风格 + 常驻 title / actionbar）

- **GUI（有客户端时）**：标题仅为表单名 `Register` / `Login`；每个密码输入框右侧紧贴代码绘制的
  眼睛图标按钮（独立切换明文/掩码，`getMessage()` 为 Show/Hide password，悬浮提示由屏幕绘制）；
  Time left / Attempts left 位于输入框下、主按钮上；倒计时取真实 `authDeadline`；Attempts 仅
  Login 表单显示且来自服务端真实 `remainingAttempts`；本地校验不扣次数；854×480 小窗自适应；
  Esc 不可关闭；`/logout` 在 GUI 模式直接重开 Login GUI；成功/失败内联显示。
- **聊天初始指引（始终只发 1 条短消息）**：未注册 `[UniLogin] Not registered. Use /register <password> <confirm>`；
  已注册 `[UniLogin] Please log in: /login <password>. [Window login]`（可点击）。
- **默认提醒（`protocol.chatReminderIntervalSeconds=10`，`protocol.chatReminderDisplay=title`）**：
  进入 / 切换到 CHAT 后显示
  - 大标题 `[ Register ]` / `[ Login ]`：常驻（`TitleFade(0, 1_000_000, 0)`），方括号与逐字渐变
    彩色、加粗；
  - 副标题 **只放命令提示**：`/register <password> <confirm>` 或 `/login <password>`（命令青色加粗、
    参数灰色；**不含倒计时/尝试次数**）；
  - **actionbar / overlay message（“最小的标题”）**：`Time left: {seconds}s · Attempts left: {attempts}`
    （本地化标签灰色、数字金色加粗；每秒按 `authDeadline` 递减；Attempts 为服务端真实值，Register 与
    Login 都显示，错误密码后 3→2→1，第 3 次错密后踢出并清空）。**不安装 Mod 的纯原版 / 未发
    ClientHello 的宽限降级路径同样收到 title + 副标题 + actionbar**（在 void 中同样正常）。
  - 认证成功、打开 GUI、切回 GUI、`/login gui`、切到 `chat` 显示、`interval=0`、踢出/超时/断开时
    同时清除 title 与 actionbar（发送空 overlay）；`/logout` 后重新显示（CHAT 模式一条
    `Logged out. [Window login]`）。
- **`chat` 显示模式**：每 10 秒一行短聊天提醒（如 `[UniLogin] /register <password> <confirm> (50s)`），
  无 title / 无 actionbar。**`interval=0`**：仅初始 1 条 guide，无周期提醒。`/unilogin reload` 立即
  应用显示/间隔/隔离模式的变化（在线的 CHAT 未认证会话按新设置切换，新会话直接生效）。
- 所有提醒文案 10 语种（de_de/en_us/es_es/fr_fr/ja_jp/ko_kr/pt_br/ru_ru/zh_cn/zh_tw）齐全、key parity
  一致；actionbar / subtitle 新 key 及占位符由 `I18nAuditApiTest` 逐语种校验，且非英文语种的
  actionbar/subtitle 必须为真实翻译（不复用英文模板）。
- **迟到 ClientSettings / 语言变化**：已在显示常驻提醒的未认证 CHAT 会话收到新的
  `ClientSettings(locale)` 时，服务端按新语言**整组刷新 title + 命令副标题 + actionbar**（不是只刷新
  actionbar），后续每秒 actionbar 与命令反馈/登出/登录文案也使用新语言；无 Mod/未发 ClientHello 的
  vanilla 宽限路径同样如此。`display=chat` / `interval=0` / GUI 模式不会因语言变化产生 title/actionbar。

## 未认证隔离模式（默认 `void`；显式 `lockdown` 可选）

`protocol.isolationMode`：默认/缺失/非法值 → **`void`**（非法值记录 WARN，不回显原值）；仅显式
`"lockdown"` 选择旧模式（大小写不敏感、trim）；写入生成的 `config.json`。`/unilogin reload`
对新会话与下一次重锁生效（已在线会话在重锁/重连时切换）。

### `void`（默认；2b2t 等待服式绝对隔离）

- **仅 datapack 定义维度**：`unilogin:void` 完全由 jar 内 `data/unilogin/dimension/void.json` +
  `data/unilogin/dimension_type/void.json` 定义（`minecraft:flat`、biome `minecraft:the_void`、
  `layers: []`、无 features/lakes/structures；`min_y=-64, height=384, logical_height=384`）。
  **Java 代码不注册维度/不创建世界**，也没有原版维度替代、传送门或命令入口；Java 只做
  `server.getWorld(key)` 查找、传送与权限控制。1.18.2 专用服务端实测自动加载成功。
- **进入**：首次加入或 `/logout` 重锁的未认证玩家保存返回锚点（原维度/坐标/朝向/原 gamemode），
  切换 `SPECTATOR`，传送到 `unilogin:void` 中按 UUID 确定、相互间隔 ≥512 格的点（y=100，世界边界内；
  不同未认证玩家互不可见、周围无地形/方块/其他实体）。
- **移动完全冻结**：位置**无 250ms 节流**——任何位置变化由 `onMovePacket` 立即
  `requestTeleport` 回锚点，tick 每 tick 再检查并以 1e-4 epsilon 强制拉回、清零 velocity/fall/
  onGround/火焰/氧气/饥饿；只读视角包（look-only）放行并同步锚点朝向（环顾不被重置）；客户端
  Mod 的 `ClientPlayerEntityMixin` 在本地清零 W/A/S/D、space、shift、sprint、velocity（保留环顾与
  聊天/GUI 输入）；vanilla/无 Mod 客户端由服务端每 tick 拉回，同样无法移动/离开 void/交互。
- **实时安全**（task-77，与 1.20.1-Fabric task-76 原则一致）：
  - 未认证/未注册锁定玩家被拒绝所有可移动/读世界/交互/创造/查询 C2S：`SpectatorTeleport`、
    `QueryEntityNbt`、`QueryBlockNbt`、命令方块/矿车/结构方块/拼图/难度/能力更新、配方书/进度页、
    书编辑、容器关闭、划船、挥手，以及原有移动/挖放/交互/容器/创造/命令补全/命令白名单；
    仅保留 `KeepAlive`、`TeleportConfirm`、`ClientSettings`（语言刷新）、`CustomPayload`
    （`unilogin:auth`）、`Pong`、`ResourcePackStatus`、`Disconnected`。
  - **join→void 泄漏修复**：`ServerPlayNetworkHandler.sendPacket` 出站过滤在锁定会话进入 void 前丢弃
    所有 `map_chunk`/`unload_chunk`/`update_light`/实体生成与追踪/方块/粒子/世界事件/位置/出生点/
    重生包；进入 void 后仅允许锚点坐标的 `position`、`unilogin:void` 的 `respawn`、锚点邻域
    （±32 chunk）的 chunk/light/center 数据，其余（含排队中的旧主世界 chunk、任何实体/方块数据）
    继续丢弃。实测 join 到首次 void respawn 前 `map_chunk=0 / spawn_entity=0 / position=0`，
    进入后 109 个 chunk 全在 void 锚点邻域；`SpectatorTeleport` 单发与 30 连发 0 新数据、RCON 仍在
    void 锚点。说明：原版 `GameJoinS2CPacket` 仍由 vanilla 先行发出（含主世界维度名与 hashed seed，
    协议进入 Play 所必需；不含任何地形/实体/坐标）。
  - **锁定期信息隐藏 / 认证恢复 / 登出主动清除**（task-99，与 1.20.1-Fabric 最终安全口径一致）：
    - 锁定 void 时 **PlayerList/Player info 逐 entry 仅自己**（混合包改写为 self-only；1.18.2 无
      `PlayerRemoveS2CPacket`，移除他人用 `PlayerListS2CPacket(Action.REMOVE_PLAYER)`）；**Team、Scoreboard
      （objective/display/score）、BossBar、Tab header/footer、他人聊天、join/leave/死亡/系统消息全部隐藏**
      （1.18.2 玩家聊天与系统消息共用 `GameMessageS2CPacket`：锁定时除 UniLogin 自己的 guide/错误/命令回执
      外全部丢弃；UniLogin 自己的发送走 per-session bypass）；**初始 locked 0 他人 meta**（含 placeNewPlayer 之后
      的 vanilla 首轮 sync）。实测：锁定中另一玩家改分/改队色/改 bossbar 颜色、加入/离开、公开发言 → A 收到 0 新
      meta、0 foreign chat；`player_info` 仅 3 条 self entry。
    - **认证成功**（命令 `/register` `/login`、GUI、自动路径）后重新下发完整 **PlayerList（所有在线玩家）+ Team +
      Scoreboard objective/display/全部 scores + 该玩家为 viewer 的 CommandBossBar add**；认证后他人聊天重新可见。
    - **`/logout` 主动清除**已下发的客户端 meta：所有 team `updateRemovedTeam`；所有 objective 的全部 score
      `REMOVE` + objective `REMOVE_MODE`；**19 个 display slot 全部置空**；viewer 的 bossbar 逐个
      `BossBarS2CPacket.remove(uuid)`（**不移除服务端 viewer 集合**）；从 Tab 移除其他在线玩家（仅他人，绝不自删）。
      清除包经 bypass 放行；服务端 team/scoreboard/bossbar 状态**不变**（清后 RCON 验证仍在）→ 再登录可再次恢复；
      **再 logout 再清、再登录再恢复**（raw 反复 3 轮实测）。
  - **重复登录前置拦截**（task-99）：新增 `ServerLoginNetworkHandlerMixin` 在 `acceptPlayer` HEAD（**早于**
    vanilla `PlayerManager.createPlayer` 的 duplicate_kick）调用 `rejectDuplicateLogin`：同名（忽略大小写）或同 UUID
    已有在线会话时，仅拒绝**新连接**并发送本地化 `already online` 的 `LoginDisconnectS2CPacket`；旧会话（void 锁定
    或已认证 overworld）完全保留、不被打断。正常重连（旧会话已离线）不误伤；保留原 `PlayerManager.onPlayerConnect`
    HEAD 的二次守卫；dormant online-mode / LAN 不启用。
  - **启动后命令别名**（task-99）：`onServerStarted` 后由 `FabricCommands.registerConfiguredAliases(server)` 对
    dispatcher 幂等注册 `commands.aliases`（默认 `/l /reg /cp /ul`；此前可能在配置加载前的回调中漏注册）。
    raw 实测：锁定中 `/l` usage 可回、`/reg` 首次注册成功、认证后 `/cp` 改密、`/ul help` 管理帮助；`/unilogin reload`
    后的别名刷新逻辑保留。
- **认证成功**（聊天 `/login`/`/register`、GUI 提交、自动路径）恢复原 gamemode 并传回原维度/原坐标，
  之后正常移动；`/login gui` 在虚空中打开 GUI，关闭未认证仍留虚空，成功后返回。
- **回传兜底**：踢出/超时/断开前恢复 gamemode 与原位置，避免 playerdata 停在虚空；重连时若存档仍
  残留 `unilogin:void`（崩服/强杀），先回主世界安全出生点并恢复默认非旁观者 gamemode，再按正常
  流程进入虚空（返回锚点为主世界安全点），不会永久困在 void。
- **与 `protection.safeSpawn` / `protection.inventoryBackup` 不同时启用**：同时开启时 `void` 自动
  回退 `lockdown` 并 WARN（默认两者关闭）。
- **未验证边界**：真实 1.18.2 客户端的 void 画面（nonAir=0/entityCount=1/截图）、真实客户端按住
  W/A/S/D 的本地冻结、客户端 Mod 加载/refmap 未实机验证；`void` + safeSpawn/inventoryBackup 仅策略
  单测；Tab/Team/Scoreboard/BossBar 隐藏与恢复的真实客户端 HUD 画面、`LoginDisconnect` UI、Tab header/footer
  （原版无命令可触发，仅代码层丢弃且 auth 不重发 header）未实机/未 raw 触发；详见 `docs/VERIFICATION.md` §0.6。

### `lockdown`（显式可选的旧模式）

`"isolationMode":"lockdown"` 时保持旧行为：玩家留在主世界/原位置，可见地图，但移动/挖放/交互/
容器/命令等被拦截（服务端 + 客户端本地封锁 + resync）；不执行 void 传送与出站世界数据过滤。
`/logout` 仍在原地重锁。

## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/unregister <密码>`（默认禁用）、`/login gui`；默认别名 `/reg`、`/l`、`/cp`、`/ul`。
- 管理员（OP4 或 `unilogin.admin.*` 权限节点）：`/unilogin register|unregister|changepassword|
  forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。`/unilogin help` 为公开帮助；
  管理子命令需 OP/权限，非 OP 返回 `no_permission`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`，不 trim）；账号
  临时封禁开（5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认
  休眠；LAN 默认不认证；`inventoryBackup`/`safeSpawn` 默认关；`isolationMode` 默认 `void`。全部键以
  `docs/contracts/RUNTIME.md` 为唯一权威，UX 增补（含默认 void/冻结）见 `docs/UX_STANDARD.md`。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（由服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。

## 契约与文档

- 分支声明与基线：[CONTRACT.md](CONTRACT.md)
- 统一 UX 增补：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)（与 main 2026-12-25 新要求版逐字节一致）
- 冻结契约基线副本（不得在分支内私改）：[CONTRACT.md](docs/contracts/CONTRACT.md) ·
  [PROTOCOL.md](docs/contracts/PROTOCOL.md) · [SCHEMA.md](docs/contracts/SCHEMA.md) ·
  [API.md](docs/contracts/API.md) · [RUNTIME.md](docs/contracts/RUNTIME.md) ·
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md) · [protocol-vectors.json](docs/contracts/protocol-vectors.json) ·
  [FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)
- 真实验证记录、未验证项与限制：[docs/VERIFICATION.md](docs/VERIFICATION.md)

## 许可证

MITNC-1.0；完整原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
