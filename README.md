# UniLogin — 1.21.1 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.21.1-Forge`（orphan 独立分支，无共同历史）。同 MC 版本 `1.21.1` 的
Forge / Fabric / NeoForge 三个加载器共享同一套 Protocol 1 线上字节、`schemaVersion=1`
数据库与 API 语义，可互连/共库（需实机/自动测试证据，见 `docs/VERIFICATION.md`）。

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
| Minecraft / 加载器 | 1.21.1 / Forge 52.1.22（Java 21，class major 65） |
| 构建工具链 | Gradle 9.3.1 wrapper + ForgeGradle 7（`[7.0.3,8)`）+ official 1.21.1 mappings |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.21.1-Forge.jar` |

## 构建

需要 JDK 21（ForgeGradle 7 通过 Gradle 9.3.1 wrapper 运行；`java.toolchain.languageVersion = 21`）。
首次构建会下载 Minecraft 1.21.1 / Forge 52.1.22 依赖、反编译并编译，耗时数分钟；之后可增量构建。
如果机器上配置了不可用的 HTTP 代理，可用 `-Dhttp.nonProxyHosts=* -Dhttps.nonProxyHosts=*`
或清除 `~/.gradle/gradle.properties` 中的代理设置后直连官方公开仓库。

```bash
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.21.1-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n……）
./gradlew runServer            # 开发环境专用服务端（可选）
./gradlew runClient            # 开发环境客户端（可选）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.21.1-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（sqlite-jdbc 不 relocate 以保留 JNI 原生加载）。
服务端与客户端安装的是同一个 jar；Dedicated Server 不加载客户端类（`DistExecutor` 门控）。
jar 不包含 `net/minecraft/**` 或 Forge 类。

当前基线（task-64 修复后）：`./gradlew clean build` 通过 **34** 个自动化测试（15 个测试类，含
`CommandFlowTest.thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`）；最终产物
`UniLogin-1.0.0-1.21.1-Forge.jar`（21,618,287 B，SHA-256 `8ec466f6…`）；真实 Forge 1.21.1-52.1.22
生产服启动、raw 协议 23/23、无客户端命令 26/26、title 24/24、chat 13/13、zero 3/3、void 22/22、
防顶号/Tab 22/22 均通过；task-64 后重跑 raw **fail3 8/8**（第 3 次错密 KICK 25 帧
`05554c474e00010500190000000000000000` + 断开）与 command **26/26** 不回归——详见
[docs/VERIFICATION.md](docs/VERIFICATION.md)（§7 为当前最终状态）。

> task-64 安全修复：聊天命令 `/login` 连续第 3 次错密此前因通用 terminal 分支提前 `closeSession`
> 而不发 KICK/不断开；现于 terminal 分支前处理 `ERR_INVALID_PASSWORD && remainingAttempts==0`，
> 清 title/离 void → KICK 25 `ERR_TOO_MANY_ATTEMPTS` → 断开本地化提示；前 2 次仍 3→2→1 + 轮换
> Challenge，封禁 KICK 23/24 与 GUI 协议路径不变。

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
- 未验证项（真实客户端 GUI/ghost、跨加载器本轮互连等）如实列于 [docs/VERIFICATION.md](docs/VERIFICATION.md) §5。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.21.1-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击"切换为聊天框命令登录"或输入 `/login gui` 在 GUI 与聊天模式间切换。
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
