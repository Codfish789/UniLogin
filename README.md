# UniLogin — Minecraft 1.20.4 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，
只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256
哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是
`1.20.4-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar）。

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
| 体验增补规范 | `main@d44da74 docs/UX_STANDARD.md`（Post-Preview Delta；副本见 `docs/UX_STANDARD.md`） |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.4-Fabric.jar`（唯一 Universal Jar，Java 17 / major 61） |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 工具链与构建

环境：JDK 17（`JAVA_HOME` 指向 JDK 17；编译 toolchain 17 / `--release 17`）、Gradle 8.8 wrapper
（随仓库提供 `gradlew`/`gradlew.bat`/`gradle/wrapper`）、Fabric Loom 1.7.4、Minecraft 1.20.4、
Yarn `1.20.4+build.3`（v2）、Fabric Loader 0.16.14、Fabric API `0.97.3+1.20.4`。首次构建需要访问
Maven Central 与 `https://maven.fabricmc.net/`（本机 `~/.gradle/gradle.properties` 已配置代理
`127.0.0.1:7897`）。仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.20.4-Fabric.jar`（唯一交付 jar；`remapJar` 为最终 Universal
  Jar）。字节码 major 61（Java 17），不 shade Minecraft / Fabric API / Fabric Loader。
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5，共 12 套 **74 tests**：密码/BCrypt-SHA256 KAT、协议
  编解码与向量、RSA/AES 加密、nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置、i18n、命令
  与审计脱敏、UX 策略 `ClientViewPolicy`/`ReminderStyle`、隔离策略 `IsolationPolicy` 等）。
- Fabric API、Minecraft 与 Fabric Loader 由运行环境提供，不内嵌；SQLite JDBC、MySQL/MariaDB/
  PostgreSQL/H2 驱动、HikariCP 与 BCrypt 全部 **flat** 进主 jar 根（见 `build.gradle` 与
  `docs/VERIFICATION.md` 的说明），不依赖 Fabric 嵌套 jar。
- 1.20.4 网络适配：1.20.2+ 引入 Configuration 阶段与新版自定义载荷 API。本分支使用 Minecraft
  1.20.4 / Fabric API 0.97.3 实际提供的 `FabricPacket` + `PacketType`（networking-api-v1 3.1.9）
  收发自定义载荷：payload body 直接是冻结的 Protocol v1 `wire` 字节
  （`[discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields)`），
  无长度前缀、无额外包装；通道标识 `unilogin:auth` 是原版自定义载荷包的 channel。与 1.20.1
  的旧 `PacketByteBuf` 通道 API 不同，此处为 1.20.4 真实 API 的载荷编解码。

## 安装

- **服务端**：把 `UniLogin-1.0.0-1.20.4-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader 0.16.x 与
  Fabric API 0.97.x；服务端不需要任何客户端 Mod）。首次启动生成 `config/unilogin/config.json`、
  SQLite 数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`；jar 内的
  `data/unilogin/{dimension,dimension_type}/void.json` 会由 Fabric 作为数据包自动加载，提供
  `unilogin:void` 空维度。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认
  弹出登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。
- **跨加载器互通（CONTRACT §3.4）**：同 MC 版本的 Forge / NeoForge / Fabric 使用同一
  `unilogin:auth` 自定义载荷字节（`[discriminator = messageType][appFrame]`）、同一 Schema v1 与
  相同 API 语义，可互连并共享账号数据库。本分支的线上字节以 `docs/VERIFICATION.md` 的实测证据
  为准；未实测的组合不视为已验收。

## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/login gui`（切回窗口登录）；默认别名 `/reg`、`/l`、`/cp`、`/ul`。
- 未认证玩家默认处于 `lockdown` 隔离（原地锁定、可看地图但一切操作/交互被拦截）；可把
  `protocol.isolationMode` 设为 `"void"` 让未认证玩家在空维度 `unilogin:void` 以 SPECTATOR 隔离，
  认证成功/登录后回原维度原位置与原游戏模式（`/logout` 重锁也进 void）。`void` 与
  `safeSpawn`/`inventoryBackup` 同时开启时不支持并回退 `lockdown`（WARN）。
- 管理员（OP4 或 `unilogin.admin.*` 权限节点）：`/unilogin register|unregister|changepassword|
  forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）；账号临时封禁开
  （5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认休眠；LAN
  默认不认证；`inventoryBackup`/`safeSpawn` 默认关；`protocol.isolationMode` 默认 `"lockdown"`；
  `protocol.chatReminderIntervalSeconds` 默认 `10`、`protocol.chatReminderDisplay` 默认 `"title"`。
  其余键与默认值以 `docs/contracts/RUNTIME.md` 为唯一权威，UX 增补以 `docs/UX_STANDARD.md` 为准。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（由服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。

## 新体验（`docs/UX_STANDARD.md` 增补）

- **登录 GUI（可选客户端）**：标题只显示表单名 `Register` / `Login` / `Set Password`（不再显示
  `UniLogin` 大标题/“First time here”副标题）；每个密码框右侧紧贴 20×20 眼睛图标按钮独立切换
  明文/掩码（tooltip 可读）；`Time left` 与 `Attempts left` 位于输入框下、主按钮上；倒计时取认证
  总时限 `authDeadline`（Challenge 轮换不重置回满），`Attempts left` 仅 Login 显示且来自服务端真实
  剩余次数（0xFF 隐藏）；854×480 小窗自适应；成功显示一行绿色确认；GUI 模式 `/logout` 直接重开
  Login GUI 不叠加聊天行；Esc 不关闭、第三方弹窗被抑制。
- **聊天/提醒**：初始 guide 只 1 条短消息（Register 仅 `/register <password> <confirm>`；Login 为
  `/login <password>` + 可点击 `[Window login]`）；`/logout` 单条 `Logged out.`（聊天模式）。
  默认每 10 秒周期提醒 `chatReminderDisplay=title`：常驻彩色渐变 `[ Register ]` / `[ Login ]`
  标题（fade 0 / stay 1000000 / fade 0）+ 每秒刷新的多色副标题（命令 + 剩余秒数，倒计时高亮加粗），
  认证/开 GUI/切 `chat`/断开/`interval=0` 时 `ClearTitle`；`chat` 模式改为每 10 秒一条单行短提醒
  `(Ns)`、不显示 title；`0` 仅保留初始 guide。
- **未认证保护（ghost 防坑）**：服务端取消未认证玩家的挖/放/使用/攻击/实体交互/容器/背包/命令/
  Tab 补全并在取消后回发真实方块状态与背包（`resyncBlock`/`resyncInventory`），事件层同样兜底；
  客户端有可选本地锁（`MinecraftClient.doAttack/handleBlockBreaking/doItemUse` 与
  `ClientPlayerInteractionManager` 挖/放/交互/攻击）不做本地预测；认证后解锁、不误伤豁免/离线。
- **隔离模式**：默认 `lockdown`；`void` 使用纯数据空维度 `unilogin:void`（`minecraft:flat` +
  `minecraft:the_void` + `layers: []`，无地形/结构/实体；按玩家 UUID 分散在 ≥512 格网格、y=100，
  互相不可见）、SPECTATOR、保存返回锚点（维度/坐标/朝向/gamemode）；认证成功或 `/login gui` 成功
  后回原维度原位置并恢复游戏模式；超时/踢出/断开前会尽量回传，重连发现 playerdata 在 void 时先
  救回主世界安全出生点再走正常流程（不会永久困在 void）。主世界/其他维度不受影响。
- 1.20.4 实测覆盖（2026-12-24，真实 Dedicated Server + raw 协议客户端）：协议全流程 **23/23**、聊天命令 **26/26**、title 常驻彩色+每秒倒计时 **24/24**、chat 模式 **13/13**、interval=0 **3/3**、void **22/22**、fail3 KICK(25) **8/8**、auth timeout KICK(26) **4/4**（合计 **123 项 PASS / 0 FAIL**）。**真实 1.20.4 客户端 GUI/眼睛按钮/视觉/本地 ghost 锁/void 画面未实测（UNVERIFIED）**；未验证项与限制详见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §5/§7。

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
- 体验增补规范副本（main@d44da74）：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)
- 真实验证记录、未验证项与限制：[docs/VERIFICATION.md](docs/VERIFICATION.md)

## 许可证

MITNC-1.0；完整原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
