# UniLogin — Minecraft 1.20.4 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被隔离
（默认 `void`：空维度 + SPECTATOR + 位置完全冻结），只能通过聊天命令（纯原版玩家可用）或可选客户端
GUI 完成注册/登录；密码只以 BCrypt-SHA256 哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 +
AES-128-GCM 的一次性信封。本分支是 `1.20.4-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar）。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `1.20.4-Fabric`（独立 orphan 分支，无共同历史） |
| Minecraft / 加载器 | `1.20.4` / Fabric Loader 0.16.14 + Fabric API 0.97.3+1.20.4 |
| Spec Version | 1.0 |
| Protocol Version | 1（通道 `unilogin:auth`，统一封套见 PROTOCOL.md） |
| Schema Version | 1（SQLite / MySQL / MariaDB / PostgreSQL / H2） |
| API Version | 1.0.0（`io.github.codfish789.unilogin.api`） |
| Mod Version | 1.0.0 |
| Mod ID / groupId | `unilogin` / `io.github.codfish789` |
| 体验增补规范 | `main@83dac79 docs/UX_STANDARD.md`（含 actionbar/i18n、默认 void+完全冻结、纯 datapack、安全；副本见 `docs/UX_STANDARD.md`）；`docs/RETROFIT_CHECKLIST.md` 副本 |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.4-Fabric.jar`（唯一 Universal Jar，21,800,301 bytes，sha256 `5343500434efa3604b41f1b86f9d3e4a5882b3da516f3fcf35ada990c9f74504`，Java 17 / major 61） |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 工具链与构建

环境：JDK 17（`JAVA_HOME` 指向 JDK 17；toolchain 17 / `--release 17`）、Gradle 8.8 wrapper（随仓库提供）、
Fabric Loom 1.7.4、Minecraft 1.20.4、Yarn `1.20.4+build.3`（v2）、Fabric Loader 0.16.14、Fabric API
`0.97.3+1.20.4`（networking 3.1.9）。首次构建需要访问 Maven Central 与 `https://maven.fabricmc.net/`
（本机 `~/.gradle/gradle.properties` 已配置代理 `127.0.0.1:7897`）。仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.20.4-Fabric.jar`（唯一交付 jar；`remapJar` 为最终 Universal Jar）。
  字节码 major 61（Java 17），不 shade Minecraft / Fabric API / Fabric Loader。
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5，13 套 **82 tests**：密码/BCrypt-SHA256 KAT、协议向量、
  RSA/AES 加密、nonce 防重放、SQLite WAL/写队列/并发/恢复、配置（默认 void、actionbar、i18n 167 键）、
  命令/审计脱敏、UX 策略（actionbar 计时/标题设计/迟到 locale 刷新）、隔离策略、1.20.4 真实安全包清单
  （C2S 43 deny + 8 allow、pre-void 50 类、info 11 类）等）。
- Fabric API、Minecraft 与 Fabric Loader 由运行环境提供，不内嵌；SQLite JDBC、MySQL/MariaDB/
  PostgreSQL/H2 驱动、HikariCP 与 BCrypt 全部 **flat** 进主 jar 根，不依赖 Fabric 嵌套 jar。
- 1.20.4 网络适配：1.20.4 / Fabric API 0.97.3 的 networking 3.1.9 尚无 1.21 的 `PayloadTypeRegistry`/
  `PacketCodec`，本分支使用 1.20.4 实际提供的 `FabricPacket` + `PacketType` 收发自定义载荷；payload body
  直接是冻结的 Protocol v1 `wire` 字节（`[discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | type | fields)`），
  通道 `unilogin:auth`，无长度前缀/额外包装。

## 安装

- **服务端**：把 `UniLogin-1.0.0-1.20.4-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader 0.16.x 与
  Fabric API 0.97.x；服务端不需要任何客户端 Mod）。首次启动生成 `config/unilogin/config.json`（默认
  `protocol.isolationMode="void"`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`）、
  SQLite 数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`；jar 内的
  `data/unilogin/{dimension,dimension_type}/void.json` 作为 datapack 被 Fabric 自动加载，提供
  `unilogin:void` 空维度（**纯数据包，无 Java 维度注册、无原版维度替代**）。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认弹出
  登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。
- **跨加载器互通（CONTRACT §3.4）**：同 MC 版本的 Forge / NeoForge / Fabric 使用同一
  `unilogin:auth` 自定义载荷字节（`[discriminator = messageType][appFrame]`）、同一 Schema v1 与相同
  API 语义。本分支线上字节以 `docs/VERIFICATION.md` 的实测证据为准；1.20.4 跨加载器端到端未实测。

## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/login gui`（切回窗口登录）；默认别名 `/reg`、`/l`、`/cp`、`/ul`（启动后即注册）。
- **默认隔离 `void`**：未认证/未注册玩家（首次加入、`/logout` 重锁、REAUTH）被切到 SPECTATOR 并传送到
  `unilogin:void` 的每玩家独立点位（按 UUID 512 格网格、y=100），**位置完全冻结**：任何位置包立即拉回
  （无 250ms 节流）、每 tick 兜底、look 可自由环顾；无法移动/交互/挖放/开容器/攻击，纯原版客户端同样被
  服务端拉回；客户端 Mod 另有本地输入冻结（在 `Input.tick` 之后清输入）。认证成功回原维度/原位置/原游戏
  模式；显式 `protocol.isolationMode:"lockdown"` 仍可用（主世界原地锁定、可看地图）。`void` 与
  `safeSpawn`/`inventoryBackup` 同开会回退 `lockdown` + WARN。
- 管理员（OP4 或 `unilogin.admin.*` 权限节点）：`/unilogin register|unregister|changepassword|
  forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）；账号临时封禁开
  （5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认休眠；LAN
  默认不认证；`inventoryBackup`/`safeSpawn` 默认关；`protocol.isolationMode` 默认 `"void"`；
  `protocol.chatReminderIntervalSeconds` 默认 `10`、`protocol.chatReminderDisplay` 默认 `"title"`。
  其余键与默认值以 `docs/contracts/RUNTIME.md` 为唯一权威，UX 增补以 `docs/UX_STANDARD.md` 为准。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（由服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。

## 新体验与安全标准（`docs/UX_STANDARD.md` + `docs/RETROFIT_CHECKLIST.md`）

- **登录 GUI（可选客户端）**：标题只显示表单名 `Register` / `Login` / `Set Password`；每个密码框右侧紧贴
  20×20 眼睛图标按钮独立切换明文/掩码；`Time left` 与 `Attempts left` 位于输入框下、主按钮上；倒计时取
  认证总时限 `authDeadline`（Challenge 轮换不重置回满），`Attempts left` 仅 Login 显示且来自服务端真实
  剩余次数（0xFF 隐藏）；854×480 适配；成功一行绿色确认；GUI 模式 `/logout` 直接重开 Login GUI；Esc 不关。
- **提醒（10 语种 167 键）**：初始 chat guide 只 1 条短消息（Register 仅 `/register <password> <confirm>`；
  Login 为 `/login <password>` + 可点击 `[Window login]`）；`/logout` 单条 `Logged out.`（chat 模式）。
  `display=title`（默认）：常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题 + **仅命令**的 subtitle +
  快捷栏上方 **actionbar** `Time left: Ns · Attempts left: N`（灰标签 / 金粗数字 / 深灰中点，每秒递减，
  错密 attempts 3→2→1 即时刷新；Register 与 Login 均显示，**无客户端/无 ClientHello 同样发送**）；
  `display=chat`：每 10 秒单行短 chat reminder（含 `(Ns)`，无 title/actionbar）；`interval=0`：仅初始 guide。
  认证/GUI/切 chat/interval=0/踢出断开 → `ClearTitle` + 空 actionbar；`/logout` 重显 `[ Login ]`。
  `ClientSettings`（`ClientOptionsC2SPacket`）迟到或切换语言时三件套（title+subtitle+actionbar）立即按新
  locale 重发，不重置倒计时/次数、不重发 guide；`ClientHello` 带 locale 时首帧即该语言。zh_cn：
  `[ 注册 ]` / `/register <密码> <确认密码>` / `剩余时间：N 秒 · 剩余次数：N`。
- **未认证保护（ghost 防坑 + 完全冻结）**：服务端取消未认证玩家的移动/挖放/使用/攻击/实体交互/容器/
  背包/创造/命令/Tab 补全并回发真实方块状态/背包（resync）；客户端 Mod 本地封锁交互并在 `Input.tick`
  之后清空移动输入（W/A/S/D/SPACE/SHIFT/疾跑/飞行不产生位移，look 保留）；认证后解锁。
- **安全（1.20.4 真实包清单）**：锁定玩家 C2S 仅放行 8 类（ChatMessage、ClientOptions、CommandExecution、
  CustomPayload、KeepAlive、RequestCommandCompletions、TeleportConfirm、AcknowledgeChunks），其余 43 类
  （含 `SpectatorTeleportC2SPacket`、abilities、move、interact、creative、query NBT、recipe、结构/命令方块、
  `CommonPong`/`ResourcePackStatus` 等）一律取消；join→void 前 outbound 过滤 50 类世界数据（实测 0 overworld
  chunk/spawn/position）；同名/大小写重复登录在 `tickVerify` 即拒新保旧并返回本地化 already-online；别名
  启动后注册；锁定期间 `player_info` 仅自己、Team/Scoreboard/BossBar/他人聊天/join-leave 隐藏；认证后恢复
  完整 player list + Team + Scoreboard + BossBar；`/logout` 重锁**主动清除**客户端已有的 Team/Scoreboard/
  BossBar（objective remove、display 清空、score reset、team remove、bossbar remove、player_remove）并继续
  过滤新包；`/login` 再次恢复。
- **1.20.4 实测覆盖**（2026-12-25，真实 Dedicated Server + raw 协议客户端，最终 jar）：协议全流程 **23/23**、
  聊天命令 **26/26**、fail3 KICK(25) **8/8**、timeout KICK(26) **4/4**、actionbar/冻结/注册/登出/错密 **30/30**、
  i18n 迟到 locale/zh **11/11**、安全 join/spectate/dup **15/15**、别名 **6/6**、Team/Scoreboard/BossBar
  状态化 **9/9**、显式 lockdown **9/9**、chat 模式 **13/13**、interval=0 **3/3** → 合计 **157 项 PASS / 0 FAIL**。
  **真实 1.20.4 客户端 GUI/视觉/按住键 maxDev=0.00 的本地冻结/void 画面未实测（UNVERIFIED）**；未验证项与
  限制详见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §5/§7。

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
- 体验增补规范副本（main@83dac79）：[docs/UX_STANDARD.md](docs/UX_STANDARD.md) ·
  [docs/RETROFIT_CHECKLIST.md](docs/RETROFIT_CHECKLIST.md)
- 真实验证记录、未验证项与限制：[docs/VERIFICATION.md](docs/VERIFICATION.md)

## 许可证

MITNC-1.0；完整原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
