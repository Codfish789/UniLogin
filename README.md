# UniLogin — 1.20.2 NeoForge

UniLogin 是一个服务端权威的登录/注册 Mod：强制未登录保护、密码认证（BCrypt-SHA256）、
GUI 加密信封（RSA-2048 OAEP-SHA-256 + AES-128-GCM）与纯原版可用的聊天命令登录双模。
本分支是 **Minecraft 1.20.2 + NeoForge 20.2.93** 的 Universal Jar（服务端与可选客户端同一产物）。

## 版本四元组

| 项 | 值 |
| --- | --- |
| 分支 | `1.20.2-NeoForge`（orphan，独立历史） |
| 支撑版本 | MC 1.20.2 · NeoForge 20.2.93（FML 1.0.16）· Java 17（major 61） |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 通道 | `unilogin:auth` |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.2-NeoForge.jar`（唯一 Universal Jar） |
| 许可证 | MITNC-1.0（`LICENSE` 全文） |

## 构建

要求：JDK 17（`JAVA_HOME` 指向 JDK 17，例如 `C:\Program Files\Java\jdk-17.0.20.1`）、Gradle Wrapper 8.14.9。
NeoForge **20.2.93** 只发布 `universal / userdev / sources` 产物，没有 20.4+ 的 `moddev-config.json` /
`neoforge-moddev-bundle`；ModDevGradle 2.x（本仓库 1.20.4 分支所用）无法解析 20.2。本分支采用官方
1.20.2 MDK 的组合：**NeoGradle userdev `7.0.116`**（`id 'net.neoforged.gradle.userdev'`）+
`implementation "net.neoforged:neoforge:20.2.93"`，NeoForm `1.20.2-20231019.002635` 反编译/重编译
Minecraft 1.20.2（官方 Mojang 名）。首次构建在线下载并重编译（约 6 分钟），随后命中 Gradle 构建缓存。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build                 # 在线环境（首次由 NeoGradle/NeoForm 下载/重编译）
.\gradlew.bat --offline clean build       # 依赖与 NeoForm 缓存就绪后离线可复现（已验证）
```

产物：`build/libs/UniLogin-1.0.0-1.20.2-NeoForge.jar`（字节码 Java 17 / major 61；内含
SQLite/H2/MySQL/MariaDB/PostgreSQL 驱动与 JBCrypt，不打包任何 Minecraft/NeoForge 类）。
自动化测试：`.\gradlew.bat test`（**121 tests / 14 suites**）。真实验证记录见 `docs/VERIFICATION.md`
（含 final E2E、审计矩阵、未验证项）。

## 安装与使用

1. 将 `UniLogin-1.0.0-1.20.2-NeoForge.jar` 放入服务端 `mods/` 并启动（需 NeoForge 20.2.x for 1.20.2；
   实测 NeoForge 20.2.93）。
2. 首次启动生成 `config/unilogin/config.json`（默认 `isolationMode:"void"`、`chatReminderDisplay:"title"`、
   `chatReminderIntervalSeconds:10`、`authTimeoutSeconds:60` 等）；数据库默认 `config/unilogin/unilogin.db`
   （SQLite，WAL）。
3. 纯原版/无客户端玩家可直接连接：收到本地化短指引后，用 `/register <密码> <确认密码>`、`/login <密码>` 完成认证；
   未认证期间默认进入空维度 `unilogin:void` + SPECTATOR + 硬冻结（任何位置包立即回锚、仅 look 保留），屏幕上显示
   常驻渐变标题 `[ Register ]`/`[ Login ]`、纯命令副标题（`/register <密码> <确认密码>` / `/login <密码>`）与每秒
   刷新的 actionbar `Time left: 59s · Attempts left: 3`（真实剩余次数，仅 LOGIN）。认证成功后回原位置/原 gamemode。
4. 可选：客户端同时安装本 jar（NeoForge 客户端）。服务端在同一 `unilogin:auth` 通道下发 Challenge，客户端弹出
   模态登录/注册 GUI，提交 AES-GCM 加密信封；GUI 内可一键切回聊天命令登录。
5. 管理员命令：`/unilogin help`（`/ul` 别名），默认 OP4；见 `docs/contracts/RUNTIME.md` §6。
6. 隔离模式：`protocol.isolationMode` 默认 **`void`**（显式 `lockdown` 仍可用）；`/logout` 重锁回 void 同锚点并
   再次冻结；`/login` 回登出前位置。详见 `docs/VERIFICATION.md`。

## 网络传输（1.20.2 NeoForge 实查要点）

- **线缆与同版本 Fabric/Forge 逐字节一致**：通道 id `unilogin:auth` 之后直接是
  `wire = [messageType u8] || appFrame("ULGN"|version u16be|type u16be|fields)`，没有额外长度前缀或序号。
- **NeoForge 20.2 没有 20.4 的 payload 注册 API**（`RegisterPayloadHandlerEvent` / `IPayloadRegistrar` /
  `PlayPayloadContext` / `NetworkRegistry.isConnected` 均不存在），只有旧式 Forge `SimpleChannel`。`SimpleChannel`
  在线上额外带 varint 消息序号前缀，会破坏线缆一致性，因此本分支**不注册 NeoForge 通道**：
  - 出站：直接发送原版 `ClientboundCustomPayloadPacket` / `ServerboundCustomPayloadPacket`，携带本 Mod 的
    `CustomPacketPayload`（`write` 只写 `wire` 字节）；
  - 入站：NeoForge 20.2 的 `readUnknownPayload` 把未注册通道包装成 `SimplePayload`（先读 varint 作为
    `packetIndex`，剩余字节为 `buffer()`）。本线缆首字节正好是 messageType（1..7，单字节 varint），因此
    `packetIndex()` 即 messageType、`buffer()` 即 appFrame；`ServerCommonPacketListenerImplMixin.handleCustomPayload`
    与仅客户端的 `ClientPacketListenerMixin.handleCustomPayload` 在 HEAD 还原并分发，绕过 NeoForge 的
    unknown-payload 处理。
  - 因为 20.2 没有 optional-payload 协商，初始 Challenge 会直接发给所有加入的客户端；纯原版/其他加载器客户端
    忽略未知 custom payload 走聊天命令路径（NeoForge 客户端未装本 Mod 时，每收到一个 payload 可能打印一条
    `Unknown custom packet payload: unilogin:auth` WARN，不影响连接/游戏）。raw 探针发送的 `minecraft:register`
    adhoc 由 NeoForge 自己的 `minecraft:register` 通道处理，无副作用。

## 1.20.2 / NeoForge 20.2 适配要点

- **1.20.2 与 1.20.4 的 API 差异（本分支实查/编译/运行确认）**：
  - 记分板：1.20.2 **没有** `ClientboundResetScorePacket`（1.20.3+ 引入）；移除 score 用
    `ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE, objectiveName, owner, 0)`，且 1.20.2 构造器参数序为
    `(method, objectiveName, owner, score)`（与 1.20.4 record 的 owner/objectiveName 顺序不同！）；读取分数用
    `Scoreboard.getPlayerScores(Objective)` 返回 `Collection<Score>`（无 `listPlayerScores` / `PlayerScoreEntry`）。
  - 1.20.2 **没有** `ServerboundContainerSlotStateChangedPacket`（1.20.3+ 引入）→ 锁定 C2S deny 集为 **41 项**
    （仍含 `ServerboundConfigurationAcknowledgedPacket`、`ServerboundPingRequestPacket`、`ServerboundTeleportToEntityPacket`、
    `ServerboundMovePlayerPacket` 等全部 1.20.2 危险处理器）；`ServerboundChunkBatchReceivedPacket` 等 8 项 allow 不变。
  - NBT：1.20.2 只有 `NbtIo.readCompressed(InputStream)`（`NbtAccounter` 重载为 1.20.3+）。
  - 模组元数据：FML 1.0.16 的 `mods.toml` 依赖项要求 `mandatory=true`（不是 20.4 的 `type="required"`），
    `loaderVersion` 为 javafml 1.x（`[1,)`）；`[[mixins]]` 在 FML 1.0.16 已支持（`ModFileParser.getMixinConfigs`），
    `unilogin.mixins.json`（3 个 server mixin）与仅客户端的 `unilogin.client.mixins.json`（3 个 client mixin）
    均经 `META-INF/mods.toml` 注册。
  - 事件：NeoForge 20.2 与 20.4 同用 `ICancellableEvent` 标记接口（非 Forge 的 `@Cancelable` 注解）；
    `MovementInputUpdateEvent` 位于 `net.neoforged.neoforge.client.event`，在 `LocalPlayer.aiStep` 的 `Input.tick`
    之后触发（客户端本地移动冻结放在此事件中，清零 Input/速度/疾跑）。
- **其余 1.20.4 retrofitted 能力原样适配**：默认 void + 硬冻结/look-only；actionbar + 命令副标题 + i18n 10 语种（167 键并集，0 差异）+ lang 10 语种 × 85 键（0 差异）；
  pre-void 出站闸门（含 1.20.2 引入的 `ClientboundChunkBatchStart/Finished` 流控帧放行；1.20.2 同样存在
  `PlayerChunkSender` 批次 ack 死锁问题，实测返回玩家 void chunks 正常）；锁定态其他玩家信息过滤 + 认证 resync +
  `/logout` 主动清除 Team/Scoreboard/BossBar；42→41 危险 C2S handler deny-by-default；真实根命令别名
  `/l /reg /cp /ul` + 首 tick/reload 同步；locale 事件驱动刷新；`BlockResync`；`ServerGamePacketListenerImplMixin`
  / `ServerLoginPacketListenerImplMixin` / `ServerCommonPacketListenerImplMixin`（1.20.2 `send` 同样在
  `ServerCommonPacketListenerImpl`）。
- **安全审计修复（2026-12-26，跨 1.20.1/1.20.2/1.20.4 NeoForge）**：
  - 逐一实查 `core/Protection.java` 中每个 `setCanceled(true)` 的事件在对应 NeoForge/Forge 版本是否真正可取消
    （NeoForge 20.2/20.4: `ICancellableEvent`；Forge 1.20.1: `@Cancelable`），并将 `LivingChangeTargetEvent`
    的 `BEHAVIOR_TARGET`（`StartAttacking` → `MemoryAccessor.set(Optional.of(...))`，null 会 NPE）改为 cancel，
    仅 `MOB_TARGET` 用 `setNewTarget(null)`；锁定时新增 `clearLockedTargets` 清除已存在的 Mob target / Brain
    ATTACK_TARGET 记忆 / last-hurt 记忆；认证后自动恢复可被选为目标。详见 `docs/VERIFICATION.md` 审计矩阵与
    `target-mob-audit` raw/RCON 证据。
  - 1.20.1-NeoForge 旧版另有 Forge 1.20.1 非 `@Cancelable` 的 `PlayerContainerEvent.Open` 与
    `PlayerInteractEvent.LeftClickEmpty/RightClickEmpty` 上的 `setCanceled` 隐患，已在 `1.20.1-NeoForge` 分支
    hotfix（`11C824AD…`，见该分支 VERIFICATION）；1.20.4-NeoForge 同步补 `clearLockedTargets` + target-type 分支
    （hotfix `96D9B1AE…`）。本分支源码已包含同等修复，不涉及旧 jar。

**2026-12-26 task-232**：auth 元数据恢复前加 **metadata-only pre-clear**（team remove / 每 objective score reset + remove / 全 display slot null / viewer bossbar remove），join-time 预置同名 team/objective 时恢复幂等、不再可能 "existing team"/"objective already exists"；新增 `MetadataRestoreOrderTest`；**123 tests**；raw 73/69/97 + full 23/23 + command main 26/26；join-time 预置 meta 锁定可见性静态核查未发现泄漏；**follow-up E：同源 `graceDelivered` / `nv_login_gui_clears_hud` 缺陷已修（同 1.20.4/1.20.6，仅 `!clientCompatible` 置 graceDelivered；+`LoginGuiHudClearTest`；124 tests；jar `20b99d24…`；raw 69/97/full/cmd 全过）**；详见 `docs/VERIFICATION.md` §14.4。
**2026-12-26 task-182**：MoveGuard 双重加固——`guardMovePlayer` HEAD 注入在 Netty 线程只 return（`MoveGuardPolicy`，让 vanilla 重调度到服务线程后才 cancel+回锚，杜绝与 relock teleport 并发 `++awaitingTeleport` 的重复 position id 竞态）；仅位置真正 movedBeyond 锚点才 cancel+snap，未变 PosRot/look-only 交 vanilla（防 teleport↔PosRot 循环重置 look）；5 个 BlockResync HEAD handler 同时改为服务线程 defer。121 tests；raw 16/28/10 + full 23/23 + command main 26/26；详见 `docs/VERIFICATION.md` §13。

## 新 UX 标准（`docs/UX_STANDARD.md`）

- **配置**（`protocol.*`，默认值）：`chatReminderIntervalSeconds=10`（0 关闭周期提醒，仅初始 guide）、
  `chatReminderDisplay=title`（`title` 常驻彩色标题+命令副标题+actionbar 倒计时 / `chat` 单行短提醒 / 非法回退 title）、
  `isolationMode=void`（默认 `void`；显式 `lockdown` 保留；缺失/空/非字符串/非法值归一为 `void` 并报告非法键）。
- **GUI**：标题只显示表单名 Register/Login；每个密码框右侧 20×20 眼睛图标独立切换明文/掩码；
  `Time left` 按认证总时限（Challenge 轮换不重置）每秒递减；`Attempts left` 仅 Login 表单显示服务端真实次数；
  854×480 紧凑布局；成功一行绿色确认；`/logout` GUI 模式直接重开 Login GUI、CHAT 模式单条 `Logged out. [Window login]`。
- **提醒**：默认 `title` 模式：常驻 `fade(0,1000000,0)` 渐变标题 `[ Register ]`/`[ Login ]` + **仅命令**副标题
  （命令青 bold、参数灰，不含倒计时）+ 每秒刷新的 **actionbar** `Time left: 59s · Attempts left: 3`（label 灰、数字
  金 bold、`·` 深灰；attempts 为服务端真实剩余次数，仅 LOGIN 显示真实值）；进入/切 CHAT 显示；认证/GUI/断开清除
  （ClearTitles + 空 actionbar）；`chat` 模式 10 秒一条单行短提醒；`interval=0` 仅初始 1 条短 guide；聊天命令认证
  不再发 "Verifying..." 中间行。i18n 10 语种（167 键并集，0 差异）+ lang 10 × 85 键（0 差异）；迟到 ClientSettings 语言变化经 `handleClientInformation` 事件
  驱动全组刷新（不重发 guide）。
- **未认证保护**：服务端事件 + 每 tick 锚点/容器/伤害/交互全维度锁定 + 41 个危险 C2S handler deny-by-default
  （含 `ServerboundTeleportToEntityPacket` spectate 传送、移动/交互/容器/创造槽/指令方块/查询/聊天会话更新等）
  + pre-void 出站闸门（0 overworld chunk/spawn/position 泄漏，含 chunk batch 流控帧放行）+ 锁定态其他玩家信息过滤
  + `BlockResync` 方块/背包回同步；客户端本地 ghost/移动冻结由 client-only Mixin + `MovementInputUpdateEvent` 实现。
- **void 隔离（默认）**：`data/unilogin/dimension/void.json` + `dimension_type/void.json` 纯 datapack 空维度；
  未认证玩家 SPECTATOR、按 UUID 分布到 ≥512 格间隔的专属 void 坐标（y=100）；**hard freeze**：任何带位置移动包
  取消并立即 `connection.teleport` 回锚（保留包内 yaw/pitch，无 250ms 节流），仅 look 包放行并同步相机锚；
  认证成功或 `/logout`→`/login` 恢复原 gamemode/位置；断开/超时回传；重连检测 stale void 先回主世界出生点；
  `/logout` 重锁主动清除已下发的 Team/Scoreboard/Objective/Sidebar/BossBar，认证后重新 resync。

## 安全边界（摘要）

- 密码只存于服务端：`Base64(SHA-256(UTF-8(password)))` 预哈希后做 BCrypt（cost 默认 12），存储串带
  `$unilogin$bcrypt-sha256$` 前缀；日志/审计/API 永不包含明文、预哈希、哈希、盐、nonce 或私钥。
- GUI 提交信封：RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM；AAD = `unilogin:auth:v1` ‖ requestId；
  nonce 一次性原子消费；单在途锁 + 750ms 提交冷却 + 每连接失败上限。该协议防被动窃听、重放与篡改，
  **不认证服务端身份、不防主动 MITM**；需要时请配合外层 TLS/隧道。
- 聊天命令路径（`/login <密码>`）为原版明文命令，服务端做控制台/日志脱敏，但不提供传输加密。
- 未登录玩家全维度锁定；数据库存储故障 Fail-Closed。平台能力边界与未验证项诚实记录在 `docs/VERIFICATION.md`。

## 当前验证状态（摘要，详见 `docs/VERIFICATION.md`）

- `--offline clean build` 成功；**113 tests / 13 suites / 0 failures**；最终产物见 `docs/VERIFICATION.md`
  与 `docs/evidence/static-checks.txt`（含 23,866,xxx B / SHA-256、Java 17 / major 61、JAR entries、无
  Minecraft/NeoForge 类、10 语种 × 167 键 0 差异）。
- 真实 **NeoForge 20.2.93 Dedicated Server**（JDK 17、offline-mode、flat、port 25942、RCON 25943）启动成功，
  Mixin 加载/应用零错误；fresh 配置默认 `isolationMode=void`、`chatReminderDisplay=title`、
  `chatReminderIntervalSeconds=10`、`authTimeoutSeconds=60`。
- 真实服务端 raw E2E（minecraft-protocol 1.68.0，协议 764；最终 jar）：**17 套件 / 245 checks；首轮 242/245（仅 raw69-zh 24/27：ClientHello 极早到达时初始 title 组重发一次的已知外观时序竞态，未修），复测 raw69-zh 27/27 → 全量 245/245** ——
  raw73 default-void 16、raw76 join/spectate 0 泄漏 17、raw69 actionbar/title/attempts 28、raw69-zh late-locale/hello-zh 27、
  raw81 防顶号+别名 16、raw82 锁定态信息 8、raw97 有状态元数据 10、ghost/resync 5、target 怪物选目标 9、full 23、
  command main 26、fail3 8、timeout 4、chat 13、interval0 4、hardening 22、lockdown 9；证据入库 `docs/evidence/`。
- **未验证**：真实 Minecraft 1.20.2 NeoForge 客户端 GUI / 本地移动冻结（`MovementInputUpdateEvent`）/ 本地 ghost /
  title+actionbar 画面（未跑 `runClient`；客户端事件/客户端 Mixin 仅编译 + 静态接线测试）；raw69-zh 极早 ClientHello 的初始 title 组重复时序竞态（外观，未修，见 VERIFICATION §6）；跨加载器实机互连；
  外部 MySQL/MariaDB/PostgreSQL、TrueUUID/正版、非回环 IP 功能、`pending_restore`/`safeSpawn`/`inventoryBackup` 实机、
  服务端强杀后的 stale-void 恢复；详见 `docs/VERIFICATION.md` §12/§13。

## 契约与文档

- 契约副本：[docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md)、[PROTOCOL.md](docs/contracts/PROTOCOL.md)、
  [SCHEMA.md](docs/contracts/SCHEMA.md)、[API.md](docs/contracts/API.md)、[RUNTIME.md](docs/contracts/RUNTIME.md)、
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md)、[protocol-vectors.json](docs/contracts/protocol-vectors.json)。
- 增补体验标准：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)（main 文件级副本；GUI/提醒/保护/隔离）；retrofit 清单：
  [docs/RETROFIT_CHECKLIST.md](docs/RETROFIT_CHECKLIST.md)。
- 分支契约声明：[CONTRACT.md](CONTRACT.md)；验收基线：[docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)。
- 真实验证记录：[docs/VERIFICATION.md](docs/VERIFICATION.md)（含 2026-12-26 事件可取消性/怪物 targeting 审计矩阵）。
- 公共 API 包：`io.github.codfish789.unilogin.api`（`UniLoginAPI`、枚举、事件、`spi.PremiumVerifier`）。

## 许可证

MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），完整原文见 [LICENSE](LICENSE)。作者：Codfish789 &lt;codfish@codfish.top&gt;。
