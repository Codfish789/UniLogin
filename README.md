# UniLogin — 1.18.2 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.18.2-Forge`（独立 orphan 分支，无共同历史；从 `1.20.1-Forge` 基线
文件级适配，不使用 merge/rebase）。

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
| Minecraft / 加载器 | 1.18.2 / Forge 40.2.34（Java 17，class major 61） |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.18.2-Forge.jar` |

## 构建

需要 JDK 17（本分支实测 `17.0.20.1`）。构建使用入库的 Gradle `8.1.1` wrapper、钉死的
ForgeGradle `6.0.54`、Forge `40.2.34` 与 official `1.18.2` 映射。首次构建会下载
Minecraft/Forge 依赖，耗时数分钟；之后可增量构建。

```bash
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.18.2-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n……）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.18.2-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（H2/MySQL/MariaDB/PostgreSQL/jBCrypt 重定位，
sqlite-jdbc 不重定位以保留其原生加载器，均不 shade Minecraft/Forge/Mojang 类）。服务端与
客户端安装的是同一个 jar。

最终基线：`./gradlew clean build --console=plain` 通过 **51** 个自动化测试（14 个测试类，
0 failed / 0 skipped）；最终产物 `UniLogin-1.0.0-1.18.2-Forge.jar`
（21,621,135 B，SHA-256 `8c996e6569bbf95985dcb50fc53d21a792ba8e4c91cd29dd368c40ec91eea0e1`，
Java 17 / major 61）。

## 真实 1.18.2 服务端验证摘要

使用真实 Forge `1.18.2-40.2.34` dedicated server（官方 installer 安装，`online-mode=false`，
本分支最终 jar 放入 `mods/`，全新世界/数据库）与 `minecraft-protocol 1.68.0` 的真实 1.18.2
无 Mod 原始客户端（协议 758）完成：

| 场景 | 结果 |
| --- | --- |
| raw 加密协议全流程（Challenge/ClientHello/ModeSwitch/LOGIN/REGISTER/错密轮换/重放防护） | 23/23 PASS |
| 无客户端聊天命令 `/register`、`/login`、`/changepassword`、`/logout`、`/unregister`、`/unilogin help` 等 | 26/26 PASS |
| 聊天 `/login` 连续 3 次错密：前 2 次 3→2→1 轮换，第 3 次 KICK(25)+断开 | 8/8 PASS |
| 认证超时 10s：KICK(26) 帧 + 断开 + 本地化原因 | 4/4 PASS |
| 默认 `chatReminderDisplay=title` 常驻彩色渐变 `[ Register ]`/`[ Login ]` + 每秒倒计时副标题 | 24/24 PASS |
| `chatReminderDisplay=chat` 每 10s 单行短提醒、无 title | 13/13 PASS |
| `chatReminderIntervalSeconds=0` 仅首次 1 条 guide | 3/3 PASS |
| `isolationMode=void`：`unilogin:void` 空维度 + SPECTATOR + 512 格网格 + 认证回原位/原模式 + `/logout` 重进 + 断线重连兜底 | 22/22 PASS |
| 防顶号/大小写变体拒绝（旧会话不被踢）+ 未认证 Tab 补全拦截 + 认证后补全恢复 | 22/22 PASS |
| 服务端未认证交互取消与方块回发纠正（ghost resync）；认证后可真实破坏方块；`/logout` 重锁后再次纠正 | 9/9 PASS |
| 普通聊天拦截（1.18.2 无安全签名）：未认证/`/logout` 后取消 + 提示、不广播、不踢；认证后正常广播 | 11/11 PASS |

最终 jar 上共 **165/165** raw 检查通过。全部命令、日志路径、限制与**未验证项**（真实 Forge 1.18.2 客户端 GUI/眼睛按钮/本地预测锁定/
title 渲染、代理模式、TrueUUID 真实上游、MySQL/PostgreSQL/MariaDB 实库等）见
[docs/VERIFICATION.md](docs/VERIFICATION.md)。

## UX 标准（2026-12-24 增补，`docs/UX_STANDARD.md` 原样副本）

在不改变 Protocol 1 线上字节、Schema 1、API 1.0.0 的前提下，按 main 增补标准实现：

- **配置**：`protocol.chatReminderDisplay`（默认 `title`，可 `chat`）、`protocol.isolationMode`（默认
  `lockdown`，可 `void`）、`protocol.chatReminderIntervalSeconds` 默认 10（0 仅首次 guide）；非法值回退
  默认 + WARN，生成配置并支持 `/unilogin reload` 热重载。
- **GUI**：标题只显示表单名 Register / Login / Set Password；每个密码框独立 20×20 眼睛图标按钮；Time left
  与 Attempts left 位于输入框下、主按钮上；倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满）；
  Attempts 仅 LOGIN 表单显示真实剩余次数；854×480（逻辑 427×240）自适应布局。1.18.2 上改用
  `PoseStack`/`GuiComponent`/`TextComponent`/`Button(...OnTooltip)` 等真实 API 实现（见 §1.18.2 适配）。
- **聊天/提醒**：首次 guide 仅 1 条短消息（REGISTER 表单不再提示 `/login`）；默认每 10s 的 title 模式为
  常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题 + 每秒递减的彩色副标题倒计时（只重发 subtitle，不重置
  fade，使用 1.18.2 原生 `ClientboundSetTitleTextPacket`/`ClientboundSetSubtitleTextPacket`/
  `ClientboundSetTitlesAnimationPacket`/`ClientboundClearTitlesPacket`）；`chat` 模式每 10s 单行短提醒；
  `0` 仅首次 guide。`/logout` 只 1 条（GUI 模式直接重开 GUI 且无聊天行、CHAT 客户端带可点击
  `[Window login]`、无客户端带 `/login` usage）；GUI/聊天认证成功一行绿色确认。
- **未登录保护**：客户端本地交互锁（`InputEvent.ClickInputEvent` + 本地交互/攻击事件）；服务端取消交互/
  破坏/放置后回发真实方块与背包（ghost 保护）；登录阶段拒绝同 UUID/同名/大小写变体的新连接（旧会话不被踢）；
  未登录 Tab 补全直接丢弃（Mixin 注入 `ServerLoginPacketListenerImpl.handleAcceptedLogin` 与
  `ServerGamePacketListenerImpl.handleCustomCommandSuggestions`，已验证真实 1.18.2 运行时生效）。
- **隔离**：`lockdown` 默认不变；`void` 将未认证玩家切 SPECTATOR 送入 `unilogin:void` 数据包空维度
  （`data/unilogin/dimension/void.json` + `dimension_type/void.json`，在 1.18.2-Forge 40.2.34 真实服
  加载成功；每 UUID 512 格分散、认证/登出/断线回传与重连兜底）；与 `safeSpawn`/`inventoryBackup`
  同时启用时回退 lockdown+WARN。
- **安全修复**：纳入 1.19.4-Forge 发现的聊天 `/login` 第 3 次错密 KICK(25)+断开修复（原 1.20.1 基线
  terminal 分支顺序缺陷），新增 `CommandFlowTest.thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`
  回归测试并用真实服 raw fail3 验证（`05554c474e0001050019...` + disconnect）。

### 1.18.2 真实 API 适配要点（相对 1.20.1 基线）

- **网络/聊天**：1.18.2 无 1.19+ 安全聊天签名体系——所有聊天/命令是普通 `ServerboundChatPacket`
  （无签名/会话校验），`ServerChatEvent.getMessage()` 而非 `getRawText()`；未认证聊天/命令拦截直接
  取消事件即可，不存在聊天签名验证踢出风险。线上仍为 `[discriminator u8=messageType] || appFrame`，
  收发均为 raw `custom_payload`（`buildWire`/`sendToPlayer` 未变），真实 raw E2E 验证。
- **客户端 GUI**：1.18.2 无 `GuiGraphics`/`Tooltip`/`Button.builder`/`Component.literal`/
  `Screen.rebuildWidgets`；已改为 `PoseStack` + `GuiComponent.fill/drawCenteredString/drawString`、
  `new TextComponent(...)`、`new Button(x,y,w,h,Component,OnPress,OnTooltip)`（眼睛按钮 tooltip 通过
  OnTooltip 回调 `renderTooltip`）、`Screen.init(minecraft,width,height)` 重建控件、`EditBox.setFocus`。
- **事件/反射**：`net.minecraftforge.event.world.BlockEvent`（1.18.2 尚未迁移到 `event.level`）、
  `PlayerEvent.getPlayer()`/`LivingEvent.getEntityLiving()` 取代 1.20.1 协变 getEntity；
  `ServerPlayer.getLevel()`、`teleportTo(ServerLevel,x,y,z,yaw,pitch)`（void，经 Forge
  `onTravelToDimension` 触发 respawn 流程）；离线 UUID 用 `Player.createPlayerUUID`；
  `MinecraftServer.getSingleplayerName()`；`CommandSourceStack.hasPermission(4)` + 无实体判定控制台/RCON；
  `InputEvent.ClickInputEvent`、`ClientPlayerNetworkEvent.LoggedInEvent/LoggedOutEvent`、
  `ClientRegistry.registerKeyBinding`（无 `RegisterKeyMappingsEvent`）；标题/聊天/字体等均按 1.18.2
  official 映射编译并在真实服 raw E2E 验证。
- **Mixin**：Mixin `0.8.5` 随 Forge 40.2.34 提供；本分支保留 server-only 配置 + refmap
  （`m_10055_` / `m_7741_`），真实服务端日志确认 `Mixin Connector` 加载成功，hardening E2E 验证
  重复登录拒绝与 Tab 补全拦截生效；`handleAcceptedLogin`/`handleCustomCommandSuggestions` 名称与 SRG
  在 1.18.2 映射中一致。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.18.2-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击“切换为聊天框命令登录”或输入 `/login gui` 在 GUI 与聊天模式间切换。
  GUI 不保存任何凭据；`config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；宽限期后服务端发送本地化聊天指引与可点击按钮。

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
- 聊天命令路径（`/login <密码>`）是 1.18.2 原版明文命令，依赖服务端日志脱敏与传输层（如有）保护；
  不得宣称其防窃听。推荐使用 GUI 路径。
- 服务器存储故障时 **Fail-Closed**：未认证玩家保持锁定或被拒绝，绝不放行。
- 本项目仅借鉴其他登录方案的公开行为与架构，不复制受限源码，详见 `docs/contracts/RUNTIME.md` §13。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。
