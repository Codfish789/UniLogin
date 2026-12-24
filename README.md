# UniLogin — Minecraft 1.18.2 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，
只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256
哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是
`1.18.2-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar）。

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
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5，**81 tests**：密码/BCrypt-SHA256 KAT、协议向量、
  RSA/AES/nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置、i18n、审计脱敏、API 签名、
  title/actionbar 提醒策略与迟到语言刷新、1.18.2 资源与打包不变量等）。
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
  数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认
  弹出登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。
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
    参数灰色；**不再含倒计时/尝试次数**）；
  - **actionbar / overlay message（“最小的标题”）**：`Time left: {seconds}s · Attempts left: {attempts}`
    （本地化标签灰色、数字金色加粗；每秒按 `authDeadline` 递减；Attempts 为服务端真实值，Register 与
    Login 都显示，错误密码后 3→2→1，第 3 次错密后踢出并清空）。**不安装 Mod 的纯原版 / 未发
    ClientHello 的宽限降级路径同样收到 title + 副标题 + actionbar**。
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

## 未认证隔离模式（`lockdown` / `void`）

`protocol.isolationMode` 默认 `lockdown`（原地锁定，禁止移动/操作/交互，仍能看到地图）；可选
`void`（未认证/未注册玩家被传送到独立空维度 `unilogin:void`，旁观者模式，不接收其他世界数据）。
大小写不敏感、trim；非法值回退默认并记录 WARN；写入生成的 `config.json`。`/unilogin reload`
影响新会话与下一次重锁（已在线会话在重锁/重连时切换）。

- **`void` 模式**：首次加入或 `/logout` 重锁的未认证玩家保存返回锚点（原维度/坐标/朝向/原
  gamemode），切换 `SPECTATOR`，传送到 `unilogin:void` 中按 UUID 确定的网格点（间隔 512 格、y=100、
  世界边界内）——不同未认证玩家互不可见，周围无地形/方块/其他实体。`unilogin:void` 由 jar 内
  `data/unilogin/dimension/void.json` 与 `dimension_type/void.json` 定义（`minecraft:flat` generator、
  `minecraft:the_void` biome、`layers: []`、无 features/lakes/structures）。保护与提醒（title/
  subtitle/actionbar）在虚空中照常生效。
- **认证成功**（聊天 `/login`/`/register`、GUI 提交、自动路径）恢复原 gamemode 并传回原维度/坐标；
  `/login gui` 在虚空中打开 GUI，关闭未认证仍留虚空，成功后回原世界。
- **回传兜底**：踢出/超时/断开前恢复 gamemode 与原位置，避免 playerdata 停在虚空；重连时若存档仍
  残留 `unilogin:void`（崩服/强杀），先回主世界安全出生点并恢复默认非旁观者 gamemode，再按正常
  流程进入虚空（返回锚点为主世界安全点）。
- **与 `protection.safeSpawn` / `protection.inventoryBackup` 不同时启用**：同时开启时 `void` 自动
  回退 `lockdown` 并 WARN（默认两者关闭）。
- **未验证边界**：真实 1.18.2 客户端 GUI/画面（非空气方块数、实体数、截图）与真实客户端本地
  ghost 封锁未在本分支实测；`void` + safeSpawn/inventoryBackup 仅做策略单元测试；详见
  `docs/VERIFICATION.md`。

## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/unregister <密码>`（默认禁用）、`/login gui`；默认别名 `/reg`、`/l`、`/cp`、`/ul`。
- 管理员（OP4 或 `unilogin.admin.*` 权限节点）：`/unilogin register|unregister|changepassword|
  forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。`/unilogin help` 为公开帮助；
  管理子命令需 OP/权限，非 OP 返回 `no_permission`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`，不 trim）；账号
  临时封禁开（5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认
  休眠；LAN 默认不认证；`inventoryBackup`/`safeSpawn` 默认关。全部键以 `docs/contracts/RUNTIME.md`
  为唯一权威（UX 增补见 `docs/UX_STANDARD.md`）。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（由服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。

## 契约与文档

- 分支声明与基线：[CONTRACT.md](CONTRACT.md)
- 统一 UX 增补：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)（与 main 2026-12-25 版逐字节一致）
- 冻结契约基线副本（不得在分支内私改）：[CONTRACT.md](docs/contracts/CONTRACT.md) ·
  [PROTOCOL.md](docs/contracts/PROTOCOL.md) · [SCHEMA.md](docs/contracts/SCHEMA.md) ·
  [API.md](docs/contracts/API.md) · [RUNTIME.md](docs/contracts/RUNTIME.md) ·
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md) · [protocol-vectors.json](docs/contracts/protocol-vectors.json) ·
  [FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)
- 真实验证记录、未验证项与限制：[docs/VERIFICATION.md](docs/VERIFICATION.md)

## 许可证

MITNC-1.0；完整原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
