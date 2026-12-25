# UniLogin 分支契约声明 — 1.7.10-Forge

- 分支：`1.7.10-Forge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0；文件级复制，未 merge）
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：`unilogin`
- groupId：`io.github.codfish789`
- 基础包：`io.github.codfish789.unilogin`
- API 包：`io.github.codfish789.unilogin.api`
- 协议通道：`unilogin:auth`（`1.6.4` 为 `unilogin`；本分支为 1.7.10）
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 字节码目标：Java 8（class major 52）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.7.10-Forge.jar`（唯一 Universal Jar；`build/devlibs/` 另存不交付的 `-dev` jar）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文，jar 内 `META-INF/LICENSE`
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无经 lead 批准的规范偏离。实现侧已知未完成项/与建议性条款的差异（只读连接池、`BEGIN IMMEDIATE`、pending_restore 流程、代理转发、TrueUUID 1.7.10 实机等）全部在 `docs/VERIFICATION.md` 的"未验证项 / 已知偏离与限制"逐条如实列出，不构成契约修订。
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

## 实现摘要

- 工具链：Gradle 9.5.0 wrapper + RFG 2.0.10 + JDK 25（Gradle launcher）+ JDK 8 toolchain；Forge 1.7.10-10.13.4.1614；MCP stable_12。
- 服务端：配置/热重载（`ConfigManager`）、i18n 10 语种（`I18n` + `assets/unilogin/i18n/*.json` + 1.7.10 `assets/unilogin/lang/*.lang`）、BCrypt-SHA256（`BCryptSha256`，KAT 通过）、协议 v1 编解码与 JCA 加解密（`Frames`/`Crypto`，全部 16 个契约向量 `wireHex` 逐字节一致）、SQLite WAL + H2 存储（SCHEMA v1 DDL 来自契约；SQLite/H2 已测）、异步有界 auth/crypto 池、审计 JSONL、命令/管理员命令、公共 API/事件/SPI、Netty 入站 guard + Forge/FML 事件保护。
- 传输：`NetworkRegistry.newEventDrivenChannel("unilogin:auth")` + `FMLProxyPacket` / `S3FPacketCustomPayload`；`wire = messageType || "ULGN" || 0001 || messageType || fields`，与 `protocol-vectors.json` 的 `wireHex` 同构（编解码单测逐字节校验）。
- 客户端（可选，`io.github.codfish789.unilogin.client.*`，仅经 `@SidedProxy` 在物理客户端加载）：`ClientRuntime`（Challenge/Hello/ModeSwitch/AuthSubmit/AuthResult/KICK/ERROR 状态机、client.json 仅 `configVersion/lastUiMode/keybind`、本地预检与清零）、`GuiUniLogin`（模态 GUI、Tab/Enter、密码掩码切换、内联错误、倒计时、切换聊天/断开按钮、Esc 不关闭、防弹窗）、`ClientEvents`。
- Universal Jar：dedicated server 只加载 `server`/`common`/`api`/核心类；客户端类仅由 `@SidedProxy` 在客户端引用（已验证 dedicated server 加载成功，无客户端类异常）。

## UX 标准增补（2026-12-24）

- 依据：`main` 的 `docs/UX_STANDARD.md`（副本 `docs/UX_STANDARD.md`），在冻结契约基线 `406c08b` 之上增补 `protocol.chatReminderIntervalSeconds`（默认 10）、`protocol.chatReminderDisplay`（默认 `title` / 可选 `chat`）、`protocol.isolationMode`（默认 `lockdown` / 可选 `void`）；不改变 Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 的线缆帧布局、库表主契约与 API 版本。
- 1.7.10 适配注记（已在 `docs/VERIFICATION.md` §11 详列）：title 提醒以客户端 HUD 覆盖层（`client/ClientHudOverlay`）+ 既有 `OpenGui` 在 CHAT 模式的 form 提示实现（不新增协议消息/不改线缆）；`isolationMode=void` 未实现，配置被接受但 fail-safe 保持 `lockdown`（void 验收项 UNVERIFIED）；GUI 不提供独立 `Set Password` 表单（`gui.title.setPassword` 仅保留 10 语种键）；其余 UX 标准核心（AuthMe 风 GUI/眼睛按钮/真实倒计时与次数、GUI 成功一行绿色确认、短文案与单行 logout、title/chat/0 提醒、未认证客户端本地封锁 + 服务端 block resync）已实现，实测状态见 §11 与 legacy-client 复测记录。

## task-83 安全/标准补丁（2026-12-25）

- **负坐标 resync**：`InboundGuard.shouldResyncBlock` 只排除 `Integer.MIN_VALUE` 哨兵与 Y 不在 0..255；负 X/Z 正常回发 `S23PacketBlockChange`（修旧 `bx>=0&&by>=0&&bz>=0` 过滤）；单测 `ResyncFilterTest`。
- **HUD actionbar retrofit（UX_STANDARD 2026-12-25 口径）**：`unilogin.reminder.subtitle.*` 仅命令（10 语种去秒数）；新增 `unilogin.reminder.actionbar`（167 键 10 语种 parity）；`ClientHudOverlay` 在快捷栏上方绘制每帧/每秒刷新的 `Time left: Ns · Attempts left: N`（真实 `remainingAttempts`，chat `/login` 错密亦轮换 Challenge）；迟到 C15 locale 由 `onClientLocale` 更新 locale/重置提醒周期/重发 form hint，客户端每帧按本地 `.lang` 重取词。
- **隔离例外**：1.7.10 无 datapack 维度机制 → 不实现 void、不 Java 注册维度/不用原版维度等效；默认 `lockdown`；显式 `void` → 单条 WARN + fail-safe lockdown（文档化例外，不冒充默认 void）。
- **安全自查**：guard 安装失败 fail-closed；锁定玩家下坐骑；Tab/player_info 未隐藏列为已知限制；详细矩阵见 `docs/VERIFICATION.md` §12.5。Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 线缆与库表主契约未变。

## task-88 HUD 视觉/断线状态补丁（2026-12-25）

- **actionbar 位置**：`ReminderText.actionbarY(sh)=max(8, sh-59)`（原生 1.20.1 overlay-message 参考位；427×240→181、640×360→301），不与 vanilla 聊天末行重叠，仍在快捷栏上方；见 `docs/VERIFICATION.md` §12.7。
- **KICK/断开内部态**：`GuiDisconnected`/FML 断线事件/`!live` tick 调 `onDisconnectedScreen()` 清 `hudEnabled/challenge/...` 并置 `kickPending=true`（`isLocallyLocked()=false`）；`Frames.Kick` 分支更彻底清态；FML 新连接 `onNetworkConnected()` 复位旧 kickPending；正常 GUI/CHAT `/logout`、REAUTH 行为不变。

## task-92 P0 重连 guard 修复（2026-12-25）

- 移除 task-83 引入的 UUID `Set<UUID> guardInstalled`（同 UUID 重连后旧集合成员仍在 → 新 Netty channel 跳过安装 `unilogin_guard`，C07/C08/C02/C01/C0E 失拦、C15 不到 `onClientLocale`）。
- 新 `GuardChannelRegistry`（UUID→Channel，pipeline 驱动安装、旧 channel guard 惰性、channelInactive/离场条件清理）+ `InboundGuard` 绑定 channel + `AuthSession.guardChannel` 防旧连接迟到 `PlayerLoggedOut` 关闭新会话；安装失败仍 fail-closed kick ERR_SERVER_BUSY；ForgeEvents `isGuardInstalled` 动态查询 pipeline。
- 回归：`GuardReconnectProbeTest` 3 tests（EmbeddedChannel packet-level 重连探针）；69 tests / 0 fail；详见 `docs/VERIFICATION.md` §13。

## task-98 C08 相邻 placed 坐标 resync（2026-12-25）

- 取消未认证 C08（block place）时，除 clicked 坐标外，按 `face`（1.7.10 `EnumFacing.getFront`：D 0/U 1/N 2/S 3/E 4/W 5）计算相邻 placed 坐标并回发真实 `S23PacketBlockChange`；`face 255`（use item）/未知 face 仅 clicked；相邻 Y 须 0..255（越界只 clicked）；负/正 X/Z 同规则；`C07` 仍仅目标、`C02`/已认证放置不变。`InboundGuard.adjacentPlacement` 纯函数 + `GuardReconnectProbeTest` 4 tests（70 tests 总）。真客户端 task-83/88/92 结果见 `docs/VERIFICATION.md` §13.3，task-98 复测见 §14。

## task-98 真客户端复测结果（2026-12-25 05:34，docs-only 补记）

- jar `cb29624b…` / HEAD `1f100b7`（70 tests）由 legacy-client 真实 Java8 Forge 1.7.10 客户端 + raw 探针聚焦复测全项 PASS（`REPORT-TASK98.md`）：raw C08 双 ghost（clicked support + 相邻 placed，face UP）197ms/159ms 两坐标均恢复 RCON 真值；C07 159ms、raw C02 攻击无伤、controller 无 ghost；认证后挖放+重启持久；GUI 锁定 resync；guardcheck×2、HUD step18、blockcheck 均 checkFail=0、tick error 0。非 UP face 2..5 仅单测覆盖。task-83/88/92/98 全部完成；本分支最终产物仍为该 jar（docs-only 收尾）。

## task-123 P0 事件可取消性审计 / 目标清理（2026-12-26）

- 1.7.10 `LivingSetAttackTargetEvent` 实查**非 @Cancelable**（javadoc 明示）；`ForgeEvents.onTarget` 原 `setCanceled(true)` 必抛 `IllegalArgumentException`（与 1.8.9 同源崩服，僵尸等选锁定玩家为目标）。改为清目标（`EntityLiving.setAttackTarget(null)`；`getAITarget()` 为 locked 时 `setRevengeTarget(null)`；ThreadLocal 防递归），并新增 `LivingEvent.LivingUpdateEvent` 每 tick 清已有 locked 目标（不 cancel）；认证后恢复；全部其它 `setCanceled` 事件审计 12 项均 @Cancelable，`ForgeEventCancelabilityTest` 锁定。
- 客户端补充：`resetForNewSession` 增清 `errorPh/form`；同 JVM kick→主菜单重连经 `ClientConnectedToServerEvent → onNetworkConnected()` 重置 `helloSent` 等全部 UI 状态（`ClientDisconnectStateTest` 第 2 测试）。
- 验证：73 tests / 0 fail；jar 27,625,654 B SHA-256 `f808e4ccd1820830d6a3d4ff016db1cbc922c63b9be552beb860450c9091d8b7`；`difficulty=1` Java8 smoke 通过；真实默认难度怪/重连真客户端复测见 `docs/VERIFICATION.md` §15。

## task-131 P1 重锁锚点落地（2026-12-26）

- `enforceProtection` 首次捕获锚点改用 `safeLockAnchorY(p)`：当前 x,z 向下扫描最高 full collision cube、非液体、上方 2 格可通行 → `groundY+1.0`；无安全列回退旧 `posY`（1.8.9 task-130 hotfix 的 1.7.10 适配）。修复受击击退中 `/logout` 导致锚点悬空 → 客户端持续 air → vanilla `floating too long` ~8s 踢线；地面 logout anchorY 与旧 posY 相同（不变），空中重锁落到最高安全地面（行为变化记录于 VERIFICATION §16）。
- anchor 捕获点审计：仅 `enforceProtection` 赋值；初始 join/`doLogout`/`onRespawn` 均经此；认证无传送/无锚点捕获；`forcelogin` 后直接 AUTHENTICATED，后续 logout 再捕获。
- 验证：`SafeLockAnchorTest` 4 tests；77 tests/0 fail；jar 27,628,795 B SHA-256 `4fd83b7dab4f08f31dd01cb718079f00009d9adeb74bb398ae3378287f1dca53`；difficulty=1 Java8 smoke 通过；真客户端两轮受击 logout 复测见 VERIFICATION §16。
