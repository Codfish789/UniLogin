# UniLogin — Minecraft 1.20.1 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，
只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256
哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是
`1.20.1-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar）。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `1.20.1-Fabric`（独立 orphan 分支） |
| Minecraft / 加载器 | `1.20.1` / Fabric Loader 0.16.14 + Fabric API 0.92.13+1.20.1 |
| Spec Version | 1.0 |
| Protocol Version | 1（通道 `unilogin:auth`，统一封套见 PROTOCOL.md） |
| Schema Version | 1（SQLite / MySQL / MariaDB / PostgreSQL / H2） |
| API Version | 1.0.0（`io.github.codfish789.unilogin.api`） |
| Mod Version | 1.0.0 |
| Mod ID / groupId | `unilogin` / `io.github.codfish789` |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.1-Fabric.jar`（唯一 Universal Jar，Java 17 / major 61） |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 构建

环境：JDK 17（编译 toolchain 17；Gradle 8.8 wrapper 随仓库提供）。首次构建需要访问 Maven Central 与
`https://maven.fabricmc.net/`。仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.20.1-Fabric.jar`（唯一交付 jar）。
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5：密码/BCrypt-SHA256 KAT、协议编解码与向量、RSA/AES
  加密/跨 JDK、nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置、i18n、命令与审计脱敏等）。
- Fabric API、Minecraft 与 Fabric Loader 由运行环境提供，不内嵌；SQLite JDBC、MySQL/MariaDB/
  PostgreSQL/H2 驱动、HikariCP 与 BCrypt 以 Fabric jar-in-jar（`META-INF/jars`）内嵌。

## 安装

- **服务端**：把 `UniLogin-1.0.0-1.20.1-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader 与
  Fabric API；服务端不需要任何客户端 Mod）。首次启动生成 `config/unilogin/config.json`、SQLite
  数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认
  弹出登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。
- **跨加载器互通（CONTRACT §3.4）**：同 MC 版本的 `1.20.1-Forge` / `1.20.1-NeoForge` / `1.20.1-Fabric`
  使用同一 `unilogin:auth` 原始 `CustomPayload` 字节（`[discriminator = messageType][appFrame]`，不依赖 Forge
  FML 通道握手）、同一 Schema v1 与相同 API 语义，可互连并共享账号数据库。本分支的收发均走原始自定义
  载荷（`ServerPlayNetworking`/`ClientPlayNetworking`）。跨加载器端到端实测状态与证据以
  `docs/VERIFICATION.md` 为准；未实测的组合不视为已验收。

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

## 未认证隔离模式（lockdown / void）

`protocol.isolationMode`：默认 `lockdown`（现有行为不变：原地锁定，禁止移动/操作/交互，仍能看到地图）；可选 `void`（未认证/未注册玩家被传送到独立空维度 `unilogin:void`，以旁观者模式待在虚空中，不接收其他世界数据）。大小写不敏感、忽略首尾空白；非法值回退 `lockdown` 并记录 WARN；写入生成的 `config.json`。`/unilogin reload` 只影响新会话与下一次重锁，已在线会话保持当前隔离直到重锁/重连。

- **`void` 模式**：新加入或 `/logout` 重锁的未认证玩家会保存返回锚点（原维度、坐标、朝向与原 gamemode），切换为 `SPECTATOR`，并传送到 `unilogin:void` 中按其 UUID 确定的网格点（间隔 512 格，y=100，位于世界边界内）——不同未认证玩家互不可见，附近无地形/方块/其他实体（只显示自己）。`unilogin:void` 由 jar 内 `data/unilogin/dimension/void.json` 与 `dimension_type/void.json` 定义（空 flat + `minecraft:the_void` 生物群系，无 layers/features/structures/生物）。服务端保护继续生效；常驻 title 提醒（含每秒倒计时）与聊天提醒在虚空中照常显示。
- **认证成功**（聊天 `/login`/`/register`、GUI 提交、auto 路径）恢复原 gamemode 并传回原维度坐标；`/login gui` 在虚空中打开登录 GUI，关闭未认证仍在虚空，登录成功后回原世界；`/logout` 仍只发一条短提示并立即显示常驻 `[ Login ]`（此时在虚空中）。
- **回传兜底**：踢出/超时/断开/停服前会先恢复 gamemode 与原位置，避免 playerdata 保存为虚空/旁观者；重连时若 playerdata 仍残留 `unilogin:void`（崩服/强杀遗留），会先回到主世界安全出生点并恢复默认非旁观者 gamemode，再按正常流程处理（void 模式下会重新进入虚空，返回锚点为主世界安全点）。
- **与 `protection.safeSpawn` / `protection.inventoryBackup` 不兼容**：这两个选项自行管理锚点/传送；同时开启时 `void` 自动回退为 `lockdown` 并 WARN（默认两者关闭，不影响默认路径）。不涉及数据库 schema/审计枚举变更。
- **已知边界**：`Tab` 玩家列表仍显示在线名字（虚空位置互不可见，但列表不隐藏）；kill -9 崩溃遗留虚空 playerdata 的救援路径由单元测试与代码覆盖，未做真实崩溃实验；safeSpawn/inventoryBackup 组合仅验证回退策略与告警；非英文/其他分辨率未逐一实机。实测证据见 `docs/VERIFICATION.md` §4.11。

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
- 10 语种 i18n：`unilogin.reminder.subtitle.register/login`（纯命令提示，无占位符）与 `unilogin.reminder.actionbar`（`{seconds}`、`{attempts}`）每语种齐全；标题/副标题/actionbar 使用 ASCII 与既有 `·`，无缺字风险。854x480（427 逻辑宽）下 title 约 272px、subtitle 约 388–402px、actionbar 更短，均在屏内不裁切（真客户端实测见 `docs/VERIFICATION.md` §4.10/§4.12；task-69 的 actionbar/新 subtitle 真客户端截图待 task-70 回填）。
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
