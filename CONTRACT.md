# UniLogin 分支契约声明 — 1.12.2-Forge

- 分支：`1.12.2-Forge`（orphan 独立分支，无共同历史；未 merge/rebase 任何其他分支）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 文件级复制，未 merge）
- UX 增补规范：`docs/UX_STANDARD.md`（main `d44da74`，文件级复制）；在不改变线缆/数据库/API
  主契约的前提下新增配置键/界面/提醒/隔离语义，以此为准
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：`unilogin`
- groupId：`io.github.codfish789`
- 基础包：`io.github.codfish789.unilogin`；API 包：`io.github.codfish789.unilogin.api`
- 协议通道：`unilogin:auth`
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 字节码目标：Java 8（class major 52）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.12.2-Forge.jar`（`build/libs/`
  唯一 Universal Jar；不产出第二份交付物）
- 许可：MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文，Jar 内 `META-INF/LICENSE`
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无经 lead 批准的规范偏离。实现侧已知未完成项/与建议性条款的差异（`void` 隔离、
  pending_restore/safeSpawn/inventoryBackup、真实客户端 E2E 等）全部在 `docs/VERIFICATION.md`
  的「未验证项 / 已知限制 / 偏离」逐条如实列出，不构成契约修订。
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

## 实现摘要

- **工具链**：Gradle 4.9 wrapper（入库）+ JDK 8 运行 Gradle/编译/测试 + ForgeGradle
  **3.0.197** + Forge **1.12.2-14.23.5.2860** + MCP `stable_39`（官方 2860 MDK 配方）。
  与 1.7.10-Forge（RFG 2.0.10，硬编码 Forge 2847）不同，本分支使用官方 FG3 配方精确命中
  2860。`reobfJar` 将全部 MC 调用重映射到 SRG（已用 `javap` 核对 `func_`/`field_` 名称）。
- **服务端**：配置/热重载（`ConfigManager`，含 UX 新键与非法值回退 WARN）、10 语种 i18n
  （`assets/unilogin/i18n/*.json` + 1.12.2 `.lang`）、BCrypt-SHA256（`$unilogin$bcrypt-sha256$12$…`，
  自动升级/KAT）、协议 v1 编解码与 JCA 加解密（`Frames`/`Crypto`，对
  `protocol-vectors.json` 16 向量 `wireHex` 逐字节一致）、nonce 账本/一次性原子消费、单在途锁、
  冷却、有界 auth/crypto 池、注册/登录/改密/登出/注销、管理员命令/别名/OP4+权限、账号/IP 封禁
  与解封、单 IP 注册限制、IP 会话（默认关）、代理 fail-closed、SQLite WAL + `BEGIN IMMEDIATE`
  写队列 + 只读池 + 停服排空/checkpoint、H2/MySQL/MariaDB/PostgreSQL 配置与 DDL、审计 JSONL
  脱敏、公共 API/事件/SPI、TrueUUID 反射软集成。
- **UX 标准（`docs/UX_STANDARD.md`）**：
  - 配置：`protocol.chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、
    `isolationMode="lockdown"`；trim/大小写归一，非法值回退默认并 WARN/进入 `invalidKeys`；
    reload 对新会话/下一周期生效。
  - 登录 GUI（1.12.2 `GuiUniLogin`，AuthMe 风格）：仅表单名标题；密码框右侧独立 20×20 代码绘制
    眼睛按钮（独立切换明文/掩码，`displayString`/tooltip 保留 Show/Hide password）；`Time left`
    基于服务器真实 `authDeadline`（`UxPolicy.adoptOrClampDeadline`：首次/REAUTH 采用，轮换只可
    拉早，永不放宽）；`Attempts left` 仅 Login 表单且真实次数（0xFF/未知隐藏）；密码规则提示；
    854×480（427×240 逻辑）自适应布局；Esc 不关闭；登录/注册成功一行绿色确认；GUI 模式
    `/logout` 直接重开 Login GUI、不叠加聊天行。
  - 聊天/提醒（2026-12 retrofit，actionbar 标准）：首次指引单条短消息；Register 表单切换聊天仍
    指引 `/register`；CHAT 模式 `/logout` 仅一条 `Logged out. [Window login]`（可点击 `/login gui`；
    无客户端为一条 + `/login` 用法）；默认 title 模式常驻彩色标题（方括号 + 逐字 aqua→blue→violet
    渐变、加粗、本地化 Register/Login）+ **仅命令的 SUBTITLE**（无秒数）+ **原生 ACTIONBAR**
    （`SPacketTitle.Type.ACTIONBAR`，`Time left: Ns · Attempts left: N` / `剩余时间：N 秒 · 剩余次数：N`），
    每秒只重发 actionbar、不重置 fade；错密 attempts 即时 3→2→1；认证成功/打开 GUI/切回 GUI/断开/
    `interval=0` 发 CLEAR + 空 actionbar；`display=chat` 每 N 秒短行；`interval=0` 仅首次指引；
    迟到 `ClientSettings`/hello 后 en↔zh 三件套刷新；10 语种 167 keys；纯原版（无 `ClientHello`）
    同样经 `noClientGraceTicks` 宽限后收到。客户端同 JVM 重连：`ClientEvents` FML
    ClientConnected/Disconnection + tick `needsResetWhenLeavingWorld()` 重置
    helloSent/kickPending/challenge/authenticated/GUI/mode/pendingAction/errorPh 等，same-connection
    `/logout` 保留 hello 不重发（`ClientRuntimeReconnectTest` 5 tests）。
  - 未登录保护：Netty 入站 **fail-closed allowlist**（chat→UniLogin 命令、unilogin:auth 含
    `FMLProxyPacket`、keepalive/confirm-teleport/client-settings、移动；spectate/挖放/use/容器/背包/
    动画/技能/tab 等默认丢弃）+ 丢弃挖掘/使用包时回发方块（目标+六邻）与完整背包槽位（ghost 修复）+
    出站 `OutboundGuard`（Tab 仅自己、Team/Scoreboard(sidebar)/BossBar/header/chat/join-leave/death 隐藏
    → auth 恢复 → `/logout` 主动清除 → login 再恢复）；Forge 事件兜底（交互/攻击/伤害/击退/丢物/
    拾取/死亡掉落/睡眠/传送/聊天/命令；所有取消经 `Event.isCancelable()` + catch；不可取消的
    `LivingSetAttackTargetEvent` 改 `setAttackTarget(null)`+清既有 target/revenge、`PlayerSleepInBedEvent`
    用 `NOT_POSSIBLE_NOW`；`PlayerInteractEvent.RightClickEmpty/LeftClickEmpty` 不可取消被 guard 跳过；
    审计矩阵见 VERIFICATION §9.4）+ tick 锚点/回血/饥饿/氧气/关闭容器 + 聊天命令在任何原版日志前拦截。
  - 安全锚点（task-141 追加）：`safeAnchorY` 向下最多 64 格找 full solid 非液体 + 上方两格可通行 →
    ground top（blockY+1）；standing 原 feet Y 不变、无安全列/chunk 未加载回退 posY；锁定每 tick
    清 motion/fall/onGround；修复认证中半空/击退 `/logout` 后锚在半空触发 vanilla floating kick。
  - 重复登录前置（coremod 在 `tryAcceptPlayer` HEAD 拒绝同名/大小写/UUID，旧会话保留）、chat 三错
    KICK25+本地化 disconnect、timeout、别名启动注册、负坐标 resync/认证后持久（VERIFICATION §9）。
  - 隔离：默认 `lockdown`；`void` **未实现**（见下）。
- **传输**：`NetworkRegistry.INSTANCE.newEventDrivenChannel("unilogin:auth")` 原始
  `FMLEventChannel` + 自构造 `FMLProxyPacket(new PacketBuffer(Unpooled.wrappedBuffer(wire)), NAME)`；
  **不使用** `SimpleNetworkWrapper`（避免按消息 class 映射 discriminator 导致同版 Forge/Fabric
  互通问题）。payload 即完整 wire：`[u8 discriminator=messageType] || "ULGN" || 0x0001 || type ||
  fields`；`protocol-vectors.json` 的 wireHex 即此格式。客户端仅由 `@SidedProxy` 在物理客户端
  加载 `io.github.codfish789.unilogin.client.*`；dedicated server 不加载任何客户端类。
- **Universal Jar**：dedicated server 日志实测仅加载公共/服务端类；Jar 内无 MC/Forge 类。

## 实现侧已知未完成/偏离（不构成契约修订，详见 VERIFICATION）

1. **`protocol.isolationMode=void` 未实现**：1.12.2 自定义空维度（`WorldProvider`/
   `DimensionManager` + 传送/恢复/崩溃兜底）未在本轮时间盒内落地。为避免静默无效，配置校验把
   `void` 作为不支持值：启动/重载 WARN，`invalidKeys` 记录 `protocol.isolationMode`，有效值回退
   `lockdown`。默认 `lockdown` 已实现。
2. `protection.inventoryBackup.enabled`、`protection.safeSpawn.enabled`、
   `protection.blindness.enabled` 未实现：与 1.7.10-Forge 同策略，开启会在启动/重载被明确拒绝
   （WARN + `invalidKeys` + 回退 false），不会被静默忽略；`pending_restore` 运行时未接入。
3. `proxy.mode` 非 `NONE`：1.12.2 构建未实现 Bungee/Velocity 转发；同 1.7.10 策略保守回退
   `NONE` 语义并禁用 IP 维度功能（ERROR 记录），fail-closed。
4. TrueUUID：使用反射软集成（`cn.alini.trueuuid.api.TrueuuidApi`），无编译/运行强依赖；未与真实
   TrueUUID 1.12.2 联测。默认策略保守（非强可信不自动放行）。
5. **raw 1.12.2 协议 E2E 已完成（task-141 clean Jar `748104b3…`，72 tests）**：真实 1.12.2
   protocol 340 raw 客户端，无 FML marker 的 vanilla 兼容入服 + 真实 `unilogin:auth` 通道。
   task-112 的 14 个 scenario **174/174 PASS**（§9.2–9.4）；task-141 最终 Jar 上 **121/121 PASS**
   （reconnect 13、anchor 11、full 61、meta 27、locale 9；§10.3），含 actionbar/i18n、迟到
   ClientSettings、meta/Team/Scoreboard/BossBar 隐藏→auth 恢复→logout 主动清除→login 恢复、
   dup/alias/fail3/timeout/负坐标、safeAnchorY 两轮 13.5s air 包无 floating kick。
   **未执行**：FML|HS 握手本身、带 FML marker 的真实 Forge 1.12.2 客户端、真实客户端 GUI 画面/点击
   与物品栏 ghost 的目视验收、真实客户端同 JVM 重连/击退物理（客户端 reset 由
   `ClientRuntimeReconnectTest` 单测覆盖，raw 做服务端等价验证）。真实 2860 dedicated server +
   RCON + SQLite 已实测。
6. 非 SQLite JDBC 后端仅代码与单测覆盖，未连真实 MySQL/MariaDB/PostgreSQL 服务实例。

## 验证入口

- 构建/测试/服务端证据：`docs/VERIFICATION.md`
- 统一 UX 标准：`docs/UX_STANDARD.md`
- 合同原文副本：`docs/contracts/{CONTRACT,PROTOCOL,SCHEMA,API,RUNTIME,I18N_KEYS}.md`、
  `docs/contracts/protocol-vectors.json`
