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

## 登录提醒与显示位置

成功连接后首次聊天指引（含 `[Window login]` 可点击按钮）仍只发送一次。CHAT 模式未认证期间，`protocol.chatReminderIntervalSeconds` 默认 10 秒、`protocol.chatReminderDisplay` 默认 `title`：

- **`title`（默认）**：大标题（`[ Register ]` / `[ Login ]`，逐字青→紫渐变、加粗、彩色方括号）与副标题（如 `/register <password> <confirm> · 49s` / `/login <password> · 49s`，命令青色加粗、参数灰色、倒计时金色加粗）**常驻显示**；副标题按服务端 `authDeadline` **每秒更新**（`TitleFadeS2CPacket(0, 1_000_000, 0)` + Title + Subtitle，之后每秒仅重发 Subtitle，不闪断）。认证成功、打开 GUI（含 `/login gui`、REAUTH）、断开、切换到 `chat` 或把间隔设为 `0` 时清除；`/logout` 回 CHAT 后立即常驻 `[ Login ]`。`chatReminderIntervalSeconds` 在 title 模式下只控制“启用/关闭”（`>0` 常驻，刷新固定 1 秒；`0` 完全不显示）。
- **`chat`**：每 10 秒在聊天栏发送一条简短提醒（如 `/register <password> <confirm> (49s)` / `Please log in: /login <password> (50s)`），不显示 title；与 task-38 行为一致。
- **`protocol.chatReminderIntervalSeconds: 0`**：完全关闭周期提醒（首次聊天指引仍发送）。
- `protocol.chatReminderDisplay` 大小写不敏感（`title`/`chat`，非法值回退 `title` 并记录 WARN），写入生成的 `config.json`；`/unilogin reload` 后立即按新显示/间隔生效（清 title 或开始常驻 title / chat 周期）。
- 854x480（427 逻辑宽）下副标题宽度约 402px、标题约 272px，均在屏内不裁切（实测见 `docs/VERIFICATION.md` §4.10）。提醒标题/副标题使用 ASCII 与既有 `·`，无缺字风险。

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
