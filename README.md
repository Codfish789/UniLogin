# UniLogin — 1.19.4 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版 1.19.4 玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.19.4-Forge`（orphan 独立分支，无共同历史）。以 `1.20.1-Forge` 完成态为基准
做 **1.19.4 真实 API 适配**（不是 merge/rebase，也不是简单改版本号）。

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
| Minecraft / 加载器 | 1.19.4 / Forge 45.2.16（Java 17，class major 61） |
| 协议通道 | `unilogin:auth`（唯一通道） |
| Universal Jar | `UniLogin-1.0.0-1.19.4-Forge.jar` |

## 构建

需要 **JDK 17**（本分支实测 `jdk-17.0.20.1`）；构建使用 Gradle **8.1.1** wrapper（已入库）、
ForgeGradle **6.0.54**（已 pin，离线可复现）、Forge **45.2.16** 与 `official` 1.19.4 映射。
首次构建需要 access 网络下载 Minecraft/Forge 依赖；Gradle cache 预热后可用 `--offline`。

```bash
export JAVA_HOME='C:/Program Files/Java/jdk-17.0.20.1'
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.19.4-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n……）
./gradlew runServer            # 开发环境专用服务端（可选；正式验证用 installer dedicated server）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.19.4-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（sqlite-jdbc 保持原包名并 shades 其原生库）。
服务端与客户端安装的是同一个 jar。

当前基线（UX 标准并入 + 三错踢修复后）：`./gradlew clean build --no-daemon --offline` 通过
**51** 个自动化测试（14 个测试类）；最终产物 `UniLogin-1.0.0-1.19.4-Forge.jar`（21,621,410 B，
SHA-256 `fef3b8f83ea7e53f3a893a2414eb8384d10a9ecf9bfddbc0318d6533e2eac71e`，Java 17 / major 61）。
真实 Forge 1.19.4-45.2.16 Dedicated Server + raw 1.19.4 客户端共 **10 个场景 158/158 checks PASS**：
raw full 23/23、无客户端命令 26/26、三错踢 8/8、认证超时 4/4、1.19.4 安全聊天合规 13/13、
常驻 title 24/24、`display=chat` 13/13、`interval=0` 3/3、`isolationMode=void` 22/22、
防顶号 + 未登录 Tab 22/22。证据与未验证项见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。

## 1.19.4 适配要点（相对 1.20.1-Forge 基线）

- 构建：MC **1.19.4**、Forge **45.2.16**、`official` 1.19.4 映射、Gradle 8.1.1、ForgeGradle 6.0.54；
  `pack.mcmeta` `pack_format` **13**（1.19.4 资源包格式）；`mods.toml` 依赖范围 `[1.19.4,1.20)` / `[45,)`。
- 1.19.4 API：服务端 `ServerPlayer.level()` → `getLevel()`；客户端 Screen 渲染使用
  `PoseStack` + `GuiComponent`（1.19.4 尚无 `GuiGraphics`），AuthMe 布局/眼睛按钮/倒计时/次数逻辑保持不变。
- 1.19.1+ 安全聊天：仅**取消** `ServerChatEvent`（Forge 45.2.16 中由 `ChatDecorator` 异步触发；
  取消后 `lambda$handleChat$9` 直接 return，不广播、不改写签名、不会触发聊天验证踢出）；
  斜杠命令走真实 `ServerboundChatCommandPacket` → Forge `CommandEvent`；不重写/伪造任何签名消息。
- `unilogin:void` 数据维度（`data/unilogin/dimension/void.json` + `dimension_type/void.json`）在
  1.19.4 Dedicated Server 自动加载并保存（日志 `Saving chunks for level 'ServerLevel[world]'/unilogin:void`）。
- 真实缺陷修复：聊天命令 `/login` 第 3 次错密原先落入通用 terminal 分支只关闭会话、未 KICK(25)/
  未断开；已在 `AuthManager` 中先处理“最后允许失败”并加 `CommandFlowTest` 回归与 raw fail3 8/8 复测。
- 源码中少量 javadoc 仍以 1.20.1（Forge 47.4.32）为原始发现版本说明 SimpleChannel 类→index 冲突；
  1.19.4 同样采用双向 raw `type||appFrame` 发送（`NetworkWireTest` + raw full/command 实测）。

## UX 标准（2026-12-24 增补，`docs/UX_STANDARD.md` 原样副本）

在不改变 Protocol 1 线上字节、Schema 1、API 1.0.0 的前提下，按 main 增补标准实现：

- **配置**：`protocol.chatReminderDisplay`（默认 `title`，可 `chat`）、`protocol.isolationMode`（默认
  `lockdown`，可 `void`）、`protocol.chatReminderIntervalSeconds` 默认 10（0 仅首次 guide）；非法值回退
  默认 + WARN，生成配置并支持 `/unilogin reload` 热重载（配置代码/单测；reload 本身本轮未 raw 实测）。
- **GUI**：标题只显示表单名 Register / Login / Set Password；每个密码框独立 20×20 眼睛图标按钮；Time left
  与 Attempts left 位于输入框下、主按钮上；倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满）；
  Attempts 仅 LOGIN 表单显示真实剩余次数；854×480（逻辑 427×240）自适应布局；Esc 不关。
- **聊天/提醒**：首次 guide 仅 1 条短消息（REGISTER 表单不再提示 `/login`）；默认每 10s 的 title 模式为
  常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题 + 每秒递减的彩色副标题倒计时（只重发 subtitle，不重置
  fade）；`chat` 模式每 10s 单行短提醒；`0` 仅首次 guide。`/logout` 只 1 条（GUI 模式直接重开 GUI 且无聊天行、
  CHAT 客户端带可点击 `[Window login]`、无客户端带 `/login` usage）；GUI/聊天认证成功一行绿色确认。
- **未登录保护**：客户端本地交互锁（`InputEvent.InteractionKeyMappingTriggered` + 本地 `PlayerInteractEvent`/
  `AttackEntityEvent` 取消，不预测）；服务端取消交互/破坏/放置/丢弃/拾取/容器/攻击/伤害/移动等并回发真实
  方块与背包（ghost 保护）；登录阶段拒绝同 UUID/同名/大小写变体的新连接（旧会话不被踢）；未登录 Tab 补全直接丢弃。
- **隔离**：`lockdown` 默认不变；`void` 将未认证玩家切 SPECTATOR 送入纯数据空维度 `unilogin:void`（每 UUID
  512 格分散、认证/登出/断线回传与重连兜底）；与 `safeSpawn`/`inventoryBackup` 同时启用时回退 lockdown+WARN。
- **真实 1.19.4 Forge 客户端 GUI/眼睛/标题视觉/客户端本地锁/ghost 画面/void 画面本轮未实测**（raw 仅验证服务端
  协议/文案/维度状态）；详细未验项见 `docs/VERIFICATION.md` §6。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.19.4-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击“切换为聊天框命令登录”或输入 `/login gui` 在 GUI 与聊天模式间切换。
  GUI 不保存任何凭据；`config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；2 秒宽限后服务端发送本地化聊天指引与可点击按钮。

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
- 1.19.1+ 安全聊天：未认证聊天仅取消事件（不改写签名）；已认证玩家聊天正常广播。真实正版
  签名客户端 + `enforce-secure-profile=true` 场景未实测（见 VERIFICATION §6）。
- 本项目仅借鉴其他登录方案的公开行为与架构，不复制受限源码，详见 `docs/contracts/RUNTIME.md` §13。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。
