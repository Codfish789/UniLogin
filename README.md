# UniLogin — 1.20.1 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.20.1-Forge`（orphan 独立分支，无共同历史）。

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
| Minecraft / 加载器 | 1.20.1 / Forge 47.4.32（Java 17，class major 61） |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.20.1-Forge.jar` |

## 构建

需要 JDK 17（构建通过 Gradle 8.1.1 wrapper、ForgeGradle 6.x、Forge 47.4.32 与 official 1.20.1 映射）。
首次构建会下载 Minecraft/Forge 依赖，耗时数分钟；之后可增量构建。

```bash
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.20.1-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n……）
./gradlew runServer            # 开发环境专用服务端（可选）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.20.1-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar。服务端与客户端安装的是同一个 jar。

当前基线（task-93 + **task-122 事件取消安全审计/目标清理/客户端空点击 hotfix** 后）：`./gradlew clean build --no-daemon` 通过 **61** 个自动化测试
（15 个测试类）；最终产物 `UniLogin-1.0.0-1.20.1-Forge.jar`（21,644,288 B，SHA-256 `c10f8f33…`，
Java 17 / major 61）。真实 Forge 1.20.1-47.4.32 服务端最终 jar raw：**有状态元数据探针 7/7**（初始 locked 无 meta→auth 恢复 Team/Scoreboard/BossBar→logout 主动 clear→locked 改分/改色无新包→login 恢复最新值→二次 logout/login）+ security primary 29/29 + full 23/23 + command 26/26 + fail3 8/8；task-78 的默认 void/nohello/actionbar/i18n/zh/迟到 ClientSettings、移动硬冻结、spectate 0 泄漏、join 0 overworld chunk/entity/position、register 回原位、logout 重进、显式 lockdown 回归等证据与未验证项见 [docs/VERIFICATION.md](docs/VERIFICATION.md) **§14**（§13 为 task-78 历史）。
历史任务证据：§11（UX 移植）、§12（task-64 第 3 次错密 KICK 25，保留 8/8 与 command 26/26 复跑）。

> task-64 安全修复：聊天命令 `/login` 连续第 3 次错密此前因通用 terminal 分支提前 `closeSession`
> 而不发 KICK/不断开；现于 terminal 分支前处理 `ERR_INVALID_PASSWORD && remainingAttempts==0`，
> 清 title/离 void → KICK 25 `ERR_TOO_MANY_ATTEMPTS` → 断开本地化提示；前 2 次仍 3→2→1 + 轮换
> Challenge，封禁 KICK 23/24 与 GUI 协议路径不变。

## UX 标准（2026-12-25 最新统一标准，`docs/UX_STANDARD.md` 原样副本）

在不改变 Protocol 1 线上字节、Schema 1、API 1.0.0 的前提下，按 main 增补标准实现：

- **配置**：`protocol.chatReminderDisplay`（默认 `title`，可 `chat`）、`protocol.isolationMode`（默认
  **`void`**，显式 `lockdown` 保留旧模式；非法值回退 `void` + WARN）、
  `protocol.chatReminderIntervalSeconds` 默认 10（0 仅首次 guide）；生成配置并支持 `/unilogin reload` 热重载。
- **GUI**：标题只显示表单名 Register / Login / Set Password；每个密码框独立 20×20 眼睛图标按钮；Time left
  与 Attempts left 位于输入框下、主按钮上；倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满）；
  Attempts 仅 LOGIN 表单显示真实剩余次数；854×480（逻辑 427×240）自适应布局。
- **聊天/提醒**：首次 guide 仅 1 条短消息（REGISTER 表单不再提示 `/login`）；默认每 10s 的 title 模式为
  常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题 + **仅命令提示**的 subtitle（不再含秒数）+ **快捷栏上方
  actionbar**（最小号标题）`Time left: Ns · Attempts left: N`：每秒只重发 actionbar（不重置 title fade），
  Attempts 用服务端真实 `remainingAttempts`（3→2→1，Register/Login 均显示，错误后下一 tick 即时刷新）。
  迟到 ClientSettings 改语言立即整组重发 title+subtitle+actionbar（zh_cn 等 10 语种，167 键）；no-hello/无 Mod
  同样收到；认证/GUI/切 chat/interval=0/踢出/`/logout` 均按标准清空或重显。`chat` 模式每 10s 单行短提醒；
  `0` 仅首次 guide。
- **未登录保护**：客户端本地交互锁 + 弹窗守卫（Mixin），服务端取消交互/破坏/放置后回发真实方块与背包
  （ghost 保护）；登录阶段拒绝同 UUID/同名/大小写变体的新连接（旧会话不被踢）；未登录 Tab 补全直接丢弃。
- **隔离（默认 void）**：未登录/未注册玩家切 SPECTATOR 送入仅 datapack JSON 定义的空维度 `unilogin:void`
  （每 UUID 512 格分散），位置**完全冻结**：服务端位置包即时（1e-4）回锚、每 tick 强制拉回、look-only 可转且
  不丢视角；客户端 Mod 本地清空 WASD/跳跃/潜行/飞行输入与速度；vanilla/无 Mod 同样被服务端拉回。
  `/register`/`/login` 回原位原游戏模式并可正常移动；`/logout` 重进 void 固定；重连/崩溃兜底回 overworld。
  与 `safeSpawn`/`inventoryBackup` 同时启用时回退 lockdown+WARN；显式 `lockdown` 保留（可见世界、冻结）。
- **安全（task-78）**：锁定玩家 C2S 最小 allow-list（认证 custom payload、聊天命令/聊天、KeepAlive、
  TeleportConfirm、ClientSettings、Tab 守卫）；**spectate/teleport-to-entity、全部移动/交互/容器/创造/查询/
  配方/告示牌/命令方块/结构/拼图/载具/进阶/资源包/pong 等包在 HEAD 拒绝**（`ServerboundTeleportToEntityPacket`
P0 已拦）。join→void 前对锁定玩家过滤世界数据/实体/位置 S2C 并在 `PlayerList.placeNewPlayer` HEAD 提前建会话：
  raw 实测进入 void 前 **0 overworld chunk / 0 entity / 0 position**；spectate 单发+30 连发 **0 泄漏**。
- **信息隐藏 + logout 主动清除（task-93，对齐 Fabric task-91）**：锁定 void 期间其他玩家 `player_info` 仅自己，
  Team/Scoreboard(sidebar)/BossBar/其他聊天/Tab 头/join-leave 系统消息丢弃并缓存，认证后缓冲重放+完整玩家
  列表+**当前服务器 Team/Scoreboard/BossBar 全量 resync**；`/logout` 重锁时除把其他玩家移出 Tab 外，**主动发**
  team remove、每个 objective 的 score remove(`ClientboundSetScorePacket(Method.REMOVE)`) + objective remove、
  0..18 全部 display slot 置空、对玩家可见的命令 BossBar remove（不改 server viewers/scoreboard 状态），
  清除/remove 包走 `listSyncBypass` 放行且不入缓冲；初始 locked 仍无 meta；二次 logout/login 反复成立。
  显式 lockdown 下 hide/clear 为 no-op（锁定信息过滤仅 void 模式生效）。
- 真实 Forge 客户端 GUI/ghost/弹窗与 logout 后客户端画面实际清除效果仍未实测（raw 仅证明清除包/模型事件），详细未验项见 `docs/VERIFICATION.md` §14.5。
- **task-122 事件取消审计/hotfix**：`LivingChangeTargetEvent` 在 Forge 47 为 `@Cancelable`（`LivingSetAttackTargetEvent` 不存在，与 1.8.9 P0 无关）；`cancel(event)` 先判 `isCancelable()`；`PlayerContainerEvent.Open`/`PlayerSleepInBedEvent`/空点击事件不可取消，走 `closeContainer`+resync / `BedSleepingProblem` / skip；**1.20.1 客户端 `ClientEvents` 曾直接对 `PlayerInteractEvent` 基类 `setCanceled(true)`（空点击子类不可取消可崩客户端），已 hotfix 为仅取消可取消子类+UOE 保护**。锁定转换清已有 `Mob.target`/`lastHurtByMob`，认证后恢复 targeting；raw **monster-safety 11/11 PASS**（显式 lockdown、默认 difficulty），security primary 29/29、raw93 7/7 回归；详见 `docs/VERIFICATION.md` **§15**。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.20.1-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击"切换为聊天框命令登录"或输入 `/login gui` 在 GUI 与聊天模式间切换。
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
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 本分支真实验证记录、命令、证据与未验证项（§15 为 task-122 当前最终状态；§14 为 task-93 历史）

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

## task-179 更新（2026-12-26）

- 修复 `ProtocolCodec.parseAuthResult` 对契约 §3.4 chat 命令主动 OK（action=0/requestId=0/authMethod 1..4）的过度校验：
  放行 proactive OK，GUI request-based 语义不变，其它非法形状仍拒；新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- 当前 clean build：16 classes / **65 tests**；jar `UniLogin-1.0.0-1.20.1-Forge.jar` SHA-256 `86b40ce46d72aba835ac6c7a73ffc08c7d8f1a3fcdd2d118401e821666ca86f9`。
- raw：cross-e2e full 23/23 PASS；command main 26/26 PASS；`impl-forge3\raw43.js`（-ConfigSource void.json）22 项：18 PASS / 4 FAIL（同上 4 项旧 title/reconnect-rescue 期望漂移；reconnect_login_* 关键步骤 PASS；与 task-179 无关）。真 Forge 客户端未复测（UNVERIFIED；根因/修法与 1.13.2/1.20.6-Forge 真客户端实证同构）。
- 详见 `docs/VERIFICATION.md` 的 task-179 节。
