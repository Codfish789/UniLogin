# UniLogin 分支契约声明 — 1.8.9-Forge

- 分支：`1.8.9-Forge`（orphan 独立分支，无共同历史；不与其他分支 merge/rebase）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0；文件级复制，未 merge；与 `main` 副本逐字节一致）
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：`unilogin`
- groupId：`io.github.codfish789`
- 基础包：`io.github.codfish789.unilogin`
- API 包：`io.github.codfish789.unilogin.api`
- 协议通道：`unilogin:auth`（1.8.9 为 `unilogin:auth`；1.6.4 为 `unilogin`）
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 线上封套：`wire = [u8 messageType] || appFrame`，`appFrame = "ULGN" || u16 1 || u8 type || fields`（`Frames.toWire` 直出；1.8.9 FML payload 即完整 wire，无额外前缀/无按类 discriminator）
- 字节码目标：Java 8（class major 52）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.8.9-Forge.jar`（唯一 Universal Jar；`build/devlibs/` 另存不交付的 sources jar）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文，jar 内 `META-INF/LICENSE`
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

## 实现摘要

- 工具链：Gradle 4.9 wrapper + ForgeGradle 2.1-SNAPSHOT（2.1.3-g6a7c715）+ JDK 8；Forge `1.8.9-11.15.1.2318-1.8.9`；MCP `stable_22`；不依赖 RFG/GTNH，不在其他分支之间共享历史。
- 服务端：配置/热重载（`ConfigManager`，含新 UX 键）、i18n 10 语种（`I18n` + `assets/unilogin/i18n/*.json` + `assets/unilogin/lang/*.lang`）、BCrypt-SHA256（`BCryptSha256`，KAT 通过）、协议 v1 编解码与 JCA 加解密（`Frames`/`Crypto`，16 个契约向量 `wireHex` 逐字节一致）、SQLite WAL + H2 存储（SCHEMA v1 DDL；SQLite/H2 已测）、异步有界 auth/crypto 池、审计 JSONL、命令/管理员命令、公共 API/事件/SPI、Netty 入站 guard + Forge/FML 事件保护、TrueUUID 反射软集成。
- 传输（1.8.9 FML）：`NetworkRegistry.INSTANCE.newEventDrivenChannel("unilogin:auth")` + 原始 `FMLProxyPacket(new PacketBuffer(Unpooled.wrappedBuffer(wire)), CHANNEL)` / `FMLEventChannel.sendTo/sendToServer`；读取 `FMLNetworkEvent.Server/ClientCustomPacketEvent` 的 payload 原始字节。有效载荷与 `protocol-vectors.json` 的 `wireHex` 同构（`[discriminator=messageType] || ULGN...`）。
- 客户端（可选，`io.github.codfish789.unilogin.client.*`，仅经 `@SidedProxy` 在物理客户端加载）：`ClientRuntime`（Challenge/ClientHello/ModeSwitch/AuthSubmit/AuthResult/KICK/ERROR 状态机；`client.json` 仅 `configVersion/lastUiMode/keybind`；本地预检与清零）、`GuiUniLogin`（AuthMe 风模态 GUI、Tab/Enter、每密码框独立 20×20 眼睛图标按钮、内联错误、基于服务端 `authDeadline` 的真实倒计时、Login 真实 `remainingAttempts`、切换聊天/断开、Esc 不关闭、防弹窗、854×480 小窗）、`UniLoginPlayerController`（1.8.9 `PlayerControllerMP` 子类本地封锁）、`ClientEvents`。
- 1.8.9 UX 适配：**标题提醒改用原生 `S45PacketTitle`**（不再需要 1.7.10 的 `ClientHudOverlay` 自定义覆盖层，也不在 CHAT 模式复用 `OpenGui` 作 HUD 提示）；`[ Register ]`/`[ Login ]` 加粗多色色板渐变 + 副标题命令/每秒倒计时；`TIMES(0,1_000_000,0)` 起始后只重发 `SUBTITLE`，`CLEAR` 清除。行为符合 `docs/UX_STANDARD.md` 且不改变冻结协议帧布局。
- Universal Jar：dedicated server 只加载 `server`/common/核心类；客户端类仅由 `@SidedProxy` 在客户端引用（已在真实 Forge 1.8.9 dedicated server 上加载成功，无客户端类异常）。

## UX 标准增补（2026-12-24）

- 依据：`main` 的 `docs/UX_STANDARD.md`（副本 `docs/UX_STANDARD.md`）。
- 新增配置键（线缆与表结构不变）：`protocol.chatReminderIntervalSeconds`（默认 **10**；0–300）、`protocol.chatReminderDisplay`（默认 **`title`**；`title|chat`，trim/大小写不敏感，非法回退 `title` + WARN 并列入 invalidKeys）、`protocol.isolationMode`（默认 **`lockdown`**；`lockdown|void`，非法回退 `lockdown` + WARN）。写入生成的 `config.json`，`/unilogin reload` 立即作用于在线 CHAT 会话。
- 与 1.7.10 实现的已知差异（属于版本适配，不修改契约）：
- **提醒 UX（2026-12-25 retrofit）**：主标题常驻彩色渐变；**subtitle 只放命令**（10 语种无秒）；**actionbar 为原生 1.8.9 `S02PacketChat(component,(byte)2)`**（快捷栏上方）`Time left: Ns · Attempts left: N`（zh `剩余时间：N 秒 · 剩余次数：N`），每秒递减、真实 attempts 3→2→1、chat 错密即时刷新；10 语种 **167 keys** parity（`unilogin.reminder.actionbar`）；迟到 C15 locale 重发 title+subtitle+actionbar 三件套（不重置 deadline/attempts）；no-hello/no-Mod 同样收到原生 trio；auth/GUI/切 chat/interval=0/踢出先 CLEAR+空 actionbar 再断开；`display=chat` 10s 单行/`interval=0` 仅 guide。因此不再使用 1.7.10 的客户端 HUD 覆盖层，也不在 CHAT 模式复用 `OpenGui` 作为 HUD 提示。
- **隔离（1.8.9 例外）**：1.8.9 无 datapack 自定义维度机制 → **不实现 void、不 Java 注册维度、不用原版维度/远坐标等效**；默认 `lockdown`；显式 `void` 单条 WARN + fail-safe lockdown（真实启动验证 WARN=1）；void 全部验收项 UNVERIFIED。
  - `protection.inventoryBackup/safeSpawn/blindness` 仍不支持：开启会被配置校验拒绝并回退 false + ERROR。
  - `proxy.mode` 非 `NONE`（Bungee/Velocity）不考虑实现：fail-closed 回退 NONE 语义并禁用 IP 维度功能 + ERROR。
  - 未提供独立的 `Set Password` 表单（`gui.title.setPassword` 键保留，10 语种齐全）。
- 其余 UX 核心（AuthMe 风 GUI/眼睛按钮/真实倒计时与次数、短文案与单行 logout、title/chat/0 提醒、未认证客户端本地封锁 + 服务端 block resync）已从 1.7.10 基线移植并适配 1.8.9；实测与未实测项见 `docs/VERIFICATION.md`。
- **安全/元数据（2026-12-25 retrofit）**：锁定玩家 C2S deny-by-default allowlist（KeepAlive/Chat 路由/移动锚点/ClientSettings/CustomPayload/FMLProxyPacket；C18 spectate、C02、C07/C08、C09–C14、创造/窗口等丢弃；C07/C08→S23 resync 含负坐标与 C08 邻近落点）；locked 期间 outbound 过滤 Tab 仅自己 + Team/Scoreboard/display/Tab header-footer + 他人聊天/join-leave/death 隐藏（初始 0 meta）；认证恢复 PlayerList+Team+Scoreboard；`/logout` 主动清除 Team/Score/Objective/display/PlayerRemove(others) 后再隐藏、`/l` 再恢复；登录阶段 coremod 钩子 `ServerConfigurationManager.allowUserToConnect` 对同名/大小写/同 UUID 在线旧会话拒绝新连接且保留旧会话（正常重连/离开后重连不受影响）；别名 `/l /reg /cp /ul` 启动注册；chat `/login` 三错 KICK25+本地化 disconnect，断开前 CLEAR+空 actionbar；`/login gui`、认证、interval=0 等清提醒。
- **2026-12-25 补丁（task-48 恢复）**：按 1.7.10 裁决 `c19aaa1`/`fab25615`，GUI 表单 AuthSubmit 成功（`out.code==OK && out.method!=null`）在 `finalizeSuccess`/审计后恰发 1 行绿色确认：新账号→`unilogin.chat.register.success`、既有正版首次设密→`unilogin.chat.bindpassword.success`、登录→`unilogin.chat.login.success`；纯逻辑 `submitSuccessChatKey(action,newAccount)` + `UxFlowPolicyTest` + `I18nAndConfigTest`（3 键 10 语种/绿色/单行/`{prefix}`），错密/踢出/封禁/非自动登录提示/REAUTH action 0/GUI 静默 logout/聊天命令路径不误发不重复。附带修复 `InboundGuard` resync 曾以 `bx,bz>=0` 误过滤负 X/Z 坐标（1.8.9 世界合法负坐标；现仅校验哨兵与 Y 范围，加载判定交给 `isBlockLoaded`）。不改线缆/表结构/客户端/配置默认值；最终 jar 与证据见 `docs/VERIFICATION.md` §5.3、§10。

## 已知未验证/限制（详见 docs/VERIFICATION.md）

- **真实 Minecraft 1.8.9 客户端**：本分支自身只完成编译/适配/单测/真实 dedicated server + vanilla-style raw 客户端协议 E2E（93 tests、145 raw 检查）。据 lead 转述，`client-e2e` 真客户端 95/95 基线（补丁前）与 GUI 成功绿字补丁的最小复测由 lead/client-e2e 记录；2026-12-25 retrofit 的 actionbar/i18n/no-hello/meta 清除/dup 真客户端回归由 `legacy-client` 执行并由 lead 记录，证据不在本分支 `docs/evidence/`，本分支如实标 UNVERIFIED。
- 多 JDBC：SQLite/H2 已由单测实测；MySQL/MariaDB/PostgreSQL 仅编译与代码路径，未连接真实数据库。代理转发（Bungee/Velocity）未实现（fail-closed）；LAN/online-mode 默认不启用；TrueUUID 软集成未在真 TrueUUID 环境实测。
- 其余未验证项见 `docs/VERIFICATION.md` §7。
- **P0 hotfix（2026-12-26，task-122）**：实查 1.8.9 Forge `LivingSetAttackTargetEvent` **非 @Cancelable**、`ForgeHooks.onLivingSetAttackTarget` 返回 void、`EntityLiving.setAttackTarget` 先写字段后 post。`ForgeEvents.onTarget` 删除 `setCanceled(true)`，改反射清 `EntityLiving.attackTarget` 字段（`findFieldByType`；无递归/无事件重投）；锁定转换（join `/logout`）由 `clearLoadedLockedAttackTargets` sweep 清既有 target（反射 World List 字段，不依赖 `getLoadedEntityList` 映射）；认证后 `onTarget` 放行，僵尸可正常选中/伤害。全仓 `setCanceled` 审计见 VERIFICATION §11（其它 12 处 handler + `ClientEvents.onGuiOpen` 均 @Cancelable；参考未订阅事件表）。新增 `EventCancelabilityAuditTest` 3 tests → 81 tests；默认 difficulty=1 AI E2E 19/19（含 `-Dunilogin.aiDiag=true` 诊断：22× cleared=true targetAfter=null、sweep cleared=1）；全量 raw 120/120。真客户端默认 difficulty=1 复测由 legacy-client 执行（UNVERIFIED）。

- **P0/P1 hotfix（2026-12-26，task-130 + task-128）**：① 死锁：`runSendOnEventLoop` 删除 `submit(task).syncUninterruptibly()`，改 fire-and-forget `eventLoop.execute()`（ThreadLocal own-chat/meta-bypass 仍在 event-loop task 内）；server 线程不得等 Netty（C03 PacketThreadUtil 反等主线程 ArrayDeque 锁→watchdog）；该路径无 `.syncUninterruptibly`/`.await`/`.join`。② 重连 hello：`ClientEvents` 订阅 FML `ClientConnectedToServerEvent` → `ClientRuntime.onNetworkConnected()`→`resetForNewSession()`；tick 离场 reset 使用 `hasSessionState()`（含 helloSent/kickPending/holding/mode/gui/error/challenge/authenticated 等）；`resetForNewSession` 清 errorPh/form/pendingAction 且 holding=false（Challenge 才 arm）；同连接 `/logout` 不重发 hello。③ 锚点：`enforceProtection` 的 `!anchored` 改 `safeLockAnchorY`：脚部向下扫描最高“满实心非液体 + 上方 2 格可通行非液体”方块取 **groundY+1**；无安全地面退避原 posY；平地站立 Y 不变，空中/击退 /logout 落至地面顶；仍清 motion/fallDistance/onGround。新增 3 测试类→93 tests；raw 145/145（anchor 10、concurrency 9、reconnect 6、meta 含 C03 flood、AI 19、其余 UX 26/retrofit 21/baseline 20/submit 9）；真客户端复测待 legacy-client（UNVERIFIED）。
