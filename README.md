# UniLogin — 1.20.4 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.20.4-Forge`（orphan 独立分支，无共同历史）。与同 MC 版本 `1.20.4` 的
Fabric / 其他加载器分支共享同一套 Protocol 1 线上字节、`schemaVersion=1` 数据库与 API 语义；
实际跨加载器互通证据见 `docs/VERIFICATION.md`。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 基础包 | `io.github.codfish789.unilogin` |
| API 包 | `io.github.codfish789.unilogin.api` |
| Minecraft / 加载器 | 1.20.4 / Forge 49.2.13（Java 17，class major 61） |
| 构建工具链 | Gradle 8.8 wrapper + ForgeGradle 6.0.54（`[6.0.16,6.2)`）+ official 1.20.4 mappings |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.20.4-Forge.jar` |

## 构建

需要 JDK 17（Gradle 8.8 wrapper 运行于 JDK 17；`java.toolchain.languageVersion = 17`，`options.release = 17`）。
首次构建会下载 Minecraft 1.20.4 / Forge 49.2.13 userdev 依赖、反编译并映射，耗时数分钟；之后可增量构建。
若机器需要代理，请在 `~/.gradle/gradle.properties` 配置 `systemProp.http(s).proxyHost/Port`；仓库均为官方公开源。

```bash
export JAVA_HOME="C:/Program Files/Java/jdk-17.0.20.1"   # Windows Git Bash / PowerShell: $env:JAVA_HOME=...
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.20.4-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 33 个自动化测试（协议向量、BCrypt KAT、配置、存储、i18n、UX 策略……）
./gradlew runServer            # 开发环境专用服务端（可选）
./gradlew runClient            # 开发环境客户端（可选）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.20.4-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（sqlite-jdbc 不 relocate 以保留 JNI 原生加载）。
服务端与客户端安装的是同一个 jar；Dedicated Server 不加载客户端类（`DistExecutor` 门控）。
jar 不包含 `net/minecraft/**` 或 Forge 类。

**工具链备注（1.20.4 实测）**：Gradle 8.1.1 在 1.20.4 的 MCP `ExecuteFunction` 阶段会以
`DefaultToolchainSpec` / `ProjectScopeServices has been closed` 失败；改用 Gradle 8.8 后同一
ForgeGradle 6.0.54 正常完成 setup。详见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。

当前基线（2026-12-24 最终 `clean build`，提交 `e6355c6`）：**36 个自动化测试（10 个测试类）全部通过**；
产物 `UniLogin-1.0.0-1.20.4-Forge.jar` **21,623,788 B**，SHA-256 `ff00ef94870ffc5db947ca3c4ca9bfadfcf4ea5ecb9de60a8a213c57a2d842b4`。
真实 Forge 1.20.4-49.2.13 专用服务端上：raw 协议 full **23/23**、无客户端命令 **26/26**
（含第 3 次错密 KICK 25 的 fail3 **8/8**）、常驻彩色 title/每秒倒计时 **24/24**、`display=chat` **13/13**、
`interval=0` **3/3**、`isolationMode=void` **22/22**、防顶号 + 未认证 Tab 封锁 **22/22**。
**未验证**：真实 Minecraft 1.20.4 客户端 GUI / 客户端本地 ghost 拦截 / void 视觉截图、跨加载器实机互连、
真实 TrueUUID/MySQL/MariaDB/PostgreSQL/代理链路——详见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §7。

## 1.20.4 / Forge 49 适配要点

- **网络**：1.20.2+ 的 Forge 49 使用新的 `net.minecraftforge.network.ChannelBuilder` /
  `EventNetworkChannel` / `net.minecraftforge.event.network.CustomPayloadEvent`（与 1.20.1 的
  `SimpleChannel` 不同）。`unilogin:auth` 通过 `ChannelBuilder.named(...).optional()
  .networkProtocolVersion(1).eventNetworkChannel()` 注册；`optional()` 使纯原版/其他加载器客户端
  可正常登录并在宽限期后收到聊天指引。payload body 为 `[messageType u8] || appFrame`，
  无额外 wrapper 或长度前缀，与 `protocol-vectors.json` 和同版本 Fabric/NeoForge 约定一致。
- **Mixin**：Forge 49.2.13 运行时自带 Mixin 0.8.5；`unilogin.mixins.json` 将
  `ServerLoginPacketListenerImplMixin` / `ServerGamePacketListenerImplMixin` 放在 `"server"` 列表，
  将 `MinecraftMixin` / `MultiPlayerGameModeMixin` 放在 `"client"` 列表；客户端不会加载服务端
  Mixin（`ServerGamePacketListenerImpl` 在客户端已加载，避免 `MixinTargetAlreadyLoadedException`）。
  jar 通过 manifest `MixinConfigs` 加载，并在 `UniLoginMod` 构造函数中显式
  `Mixins.addConfiguration(...)`（幂等）。
- **实体/世界 API**：`ResourceLocation` 使用 1.20.4 的 `new ResourceLocation(ns, path)`；
  共享出生点通过 `ServerLevel.getSharedSpawnPos()` + 高度图求安全 y；
  `ServerPlayer.teleportTo(ServerLevel, x, y, z, Set<RelativeMovement>, yaw, pitch)`。
- **Configuration 阶段**：1.20.4 客户端登录先经过 Configuration 阶段（`ping`/`pong` 等）。
  UniLogin 的频道与自定义载荷只在 Play 阶段收发（同 1.21.1 方案），不影响 1.20.2+ 的
  configuration 流程；纯原版/无 Mod 的 1.20.4 客户端可正常进入并走聊天命令路径。

## UX 标准（2026-12-24 增补）

按 `main` 的 [docs/UX_STANDARD.md](docs/UX_STANDARD.md) 实现（不改协议/Schema/API 主契约）：

- **GUI**：标题只显示表单名 Register / Login；每个密码框独立 20×20 眼睛图标按钮；Time left / Attempts left
  位于输入框下、主按钮上；倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满），Attempts 仅
  Login 表单显示服务端真实剩余次数；854×480（逻辑 427×240）自适应布局。
- **聊天与提醒**：首次 guide 仅 1 条短消息；周期提醒默认每 10s（`protocol.chatReminderIntervalSeconds`），
  `protocol.chatReminderDisplay` 默认 `title` —— 常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题 + 每秒
  递减的彩色副标题倒计时；`chat` 为每 10s 单行短提醒；`0` 仅首次 guide。`/logout` 单条（GUI 模式直接重开
  GUI 不叠加聊天行；兼容 CHAT 客户端带可点击 `[Window login]`）；认证成功一行绿色确认。
- **未登录保护**：客户端本地交互锁 + 弹窗守卫（`MinecraftMixin` / `MultiPlayerGameModeMixin`），服务端取消
  交互/破坏/放置后回发真实方块与背包（ghost 保护）；登录阶段拒绝同 UUID/同名/大小写变体新连接（旧会话
  不被踢），未登录 Tab 补全直接丢弃、认证后正常。
- **隔离模式**：`protocol.isolationMode` 默认 `lockdown`；`void` 时未认证玩家切 SPECTATOR 进入纯数据空维度
  `unilogin:void`（每 UUID 512 格分散、认证/登出/断线回传与重连兜底）。与 `safeSpawn`/`inventoryBackup`
  同时启用时回退 lockdown + WARN。
- 未验证项（真实客户端 GUI/ghost、跨加载器互连等）如实列于 [docs/VERIFICATION.md](docs/VERIFICATION.md)。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.20.4-Forge.jar` 放入 Forge 1.20.4-49.2.13 服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击"Switch to chat commands"或输入 `/login gui` 在 GUI 与聊天模式间切换。
  GUI 不保存任何凭据；`config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；宽限到期后服务端发送本地化聊天指引与可点击按钮。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明与契约基线
- [docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md) — 项目级契约（版本、分支、产物）
- [docs/contracts/PROTOCOL.md](docs/contracts/PROTOCOL.md) + [protocol-vectors.json](docs/contracts/protocol-vectors.json) — 线缆协议与测试向量
- [docs/contracts/RUNTIME.md](docs/contracts/RUNTIME.md) — 配置默认值、命令/权限、保护、审计、i18n
- [docs/contracts/SCHEMA.md](docs/contracts/SCHEMA.md) — 数据库 DDL、事务与恢复语义
- [docs/contracts/API.md](docs/contracts/API.md) — 公共 Java API 与事件
- [docs/contracts/I18N_KEYS.md](docs/contracts/I18N_KEYS.md) — 10 语种键表与渲染规则
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — 试玩反馈后的统一体验标准（增补，不改变主契约）
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 本分支真实验证记录、命令、证据与未验证项

## 安全边界

- 协议信封保护 GUI 提交的凭据不被被动窃听/重放/篡改；**不防御主动 MITM**（v1 不认证服务端
  公钥，需要外层 TLS/可信网络）。
- 聊天命令路径（`/login <密码>`）是原版明文命令，依赖服务端日志脱敏与传输层（如有）保护；
  不得宣称其防窃听。推荐使用 GUI 路径。
- 服务器存储故障时 **Fail-Closed**：未认证玩家保持锁定或被拒绝，绝不放行。
- 本项目仅借鉴其他登录方案的公开行为与架构，不复制受限源码，详见 `docs/contracts/RUNTIME.md` §13。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。
