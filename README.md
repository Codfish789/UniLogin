# UniLogin — 1.20.4 NeoForge

UniLogin 是一个服务端权威的登录/注册 Mod：强制未登录保护、密码认证（BCrypt-SHA256）、
GUI 加密信封（RSA-2048 OAEP-SHA-256 + AES-128-GCM）与纯原版可用的聊天命令登录双模。
本分支是 **Minecraft 1.20.4 + NeoForge 20.4.x** 的 Universal Jar（服务端与可选客户端同一产物）。

## 版本四元组

| 项 | 值 |
| --- | --- |
| 分支 | `1.20.4-NeoForge`（orphan，独立历史） |
| 支撑版本 | MC 1.20.4 · NeoForge 20.4.253 · Java 17（major 61） |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 通道 | `unilogin:auth` |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.4-NeoForge.jar`（唯一 Universal Jar） |
| 许可证 | MITNC-1.0（`LICENSE` 全文） |

## 构建

要求：JDK 17（`JAVA_HOME` 指向 JDK 17，例如 `C:\Program Files\Java\jdk-17.0.20.1`）、Gradle Wrapper 8.14.9。
首次构建由 ModDevGradle 2.0.151 + NeoForm 下载/重编译 Minecraft 1.20.4 · NeoForge 20.4.253（约 3–5 分钟，
随后命中 Gradle/NFRT 缓存）。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build                 # 在线环境（首次由 NFRT 下载/重编译）
.\gradlew.bat --offline clean build       # 依赖缓存就绪后离线可复现（已验证）
```

产物：`build/libs/UniLogin-1.0.0-1.20.4-NeoForge.jar`（字节码 Java 17 / major 61；内含 SQLite/H2/MySQL/MariaDB/PostgreSQL
驱动与 JBCrypt，不打包任何 Minecraft/NeoForge 类）。自动化测试：`.\gradlew.bat test`。
`build.gradle` 将 NeoForge 20.4 NFRT classpath 经 `unsafe:0.2.0` 传递引入的动态 `log4j-api/core:2.11.+` 固定为
首次在线解析选中的 `2.19.0`，从而支持断网 / `--offline` 重构建。真实验证记录见 `docs/VERIFICATION.md`（110 项单测；
2026-12-25 新标准 retrofit 的真实 NeoForge 20.4.253 专用服 raw/命令 E2E 见 §12；未验证项如实列于该文件 §8 与 §12.6）。

## 安装与使用

1. 将 `UniLogin-1.0.0-1.20.4-NeoForge.jar` 放入服务端 `mods/` 并启动（需 NeoForge 20.4.x for 1.20.4）。
2. 首次启动生成 `config/unilogin/config.json`（默认安全值见契约 `RUNTIME.md` 与 `docs/UX_STANDARD.md`）；数据库默认
   `config/unilogin/unilogin.db`（SQLite，WAL）。
3. 纯原版/无客户端玩家可直接连接：收到本地化短指引后，用 `/register <密码> <确认密码>`、`/login <密码>` 完成认证；
   未认证期间默认为空维度 `unilogin:void` + hard freeze（见下）；屏幕上是常驻渐变标题 `[ Register ]`/`[ Login ]`、
   纯命令副标题（`/register <密码> <确认>` / `/login <密码>`）与每秒刷新的 actionbar
   `Time left: 59s · Attempts left: 3`（真实剩余次数，仅 LOGIN）；也可切到 `chat` 模式（10 秒单行短提醒）。
4. 可选：客户端同时安装本 jar。服务端在协商后的 `unilogin:auth` 通道下发 Challenge，客户端弹出模态登录/注册 GUI，
   提交 AES-GCM 加密信封；GUI 内可一键切回聊天命令登录。
5. 管理员命令：`/unilogin help`（`/ul` 别名），默认 OP4；见 `RUNTIME.md` §6。
6. 隔离模式：`protocol.isolationMode` 默认 **`void`**（进入 `unilogin:void` 空维度、SPECTATOR、按 UUID 网格点固定、
   禁止一切操作且**任何位置包立即回锚**、仅允许转头 look；认证成功/`/login` 回原位置与原 gamemode）；显式
   `lockdown` 仍可用（留在原地、不可移动/交互、可见地图），缺失/非法值回退 `void` —— 详见 `docs/VERIFICATION.md` §12。

## 1.20.4 / NeoForge 20.4 适配要点

- **网络 API（与 1.21.1 不同）**：NeoForge 20.4 使用旧一代 payload API ——
  `RegisterPayloadHandlerEvent` / `IPayloadRegistrar.play(...)` / `CustomPacketPayload#write(FriendlyByteBuf)` /
  `FriendlyByteBuf.Reader` / `IPlayPayloadHandler` + `PlayPayloadContext.workHandler()`（1.20.5+/1.21.1 的
  `StreamCodec`/`PayloadRegistrar`/`RegisterPayloadHandlersEvent` 在 20.4 不存在）。本分支按 20.4 真实 API 重写传输层；
  payload body 仍是 `[messageType u8] || appFrame`，通道 id 之后无额外 wrapper/长度前缀，与 `1.20.4-Fabric` 线缆一致。
- **协商/兼容**：payload 以 `optional()` + play 双向注册。NeoForge 客户端在 configuration 阶段完成协商；纯原版/raw 客户端
  协商为空 setup，仅走聊天命令路径（`NetworkRegistry.isConnected` 闸门避免每 tick 刷 WARN）。raw 客户端可在 play 阶段发送
  `minecraft:register`（NUL 结尾通道名）把 `unilogin:auth` 声明为 ad-hoc 通道，之后即可收发 Challenge/AuthSubmit；
  `minecraft:register` 的伪造通道无实际收益（仍需通过认证），服务端所有校验照常。详见 `docs/VERIFICATION.md`。
- **事件**：1.20.4 NeoForge 仍使用旧 tick 事件（`TickEvent.ServerTickEvent` / `TickEvent.PlayerTickEvent`，仅处理 `Phase.END`）；
  伤害用 `LivingAttackEvent`（取消）/`LivingHurtEvent`（归零）；拾取用 `EntityItemPickupEvent`；睡眠用 `PlayerSleepInBedEvent`；
  目标选择 `LivingChangeTargetEvent#getNewTarget/setNewTarget`。其余事件（`ServerChatEvent`、`CommandEvent`、
  `PlayerInteractEvent`、`BlockEvent`、`PlayerContainerEvent`、`EntityTravelToDimensionEvent` 等）与 1.21.1 同名。
- **Mixin**：NeoForge 20.4.253 运行时为官方 Mojang 名（`sponge-mixin 0.13.4+mixin 0.8.5`），两个配置均
  `compatibilityLevel: JAVA_17`、无 refmap，经 `META-INF/mods.toml` 的 `[[mixins]]` 加载（FML 2.0.17 支持；1.20.4 的
  元数据文件仍是 `mods.toml` 而非 `neoforge.mods.toml`）：
  - `unilogin.mixins.json`（**通用服务端守卫**，3 个）：`ServerGamePacketListenerImplMixin`（锁定态 42 个危险 C2S handler
    deny-by-default，含 spectators 传送 `handleTeleportToEntityPacket`、Tab 补全静默丢弃、move 立即回锚 / look-only 同步、
    连接创建时布防 pre-void 闸门、断开前恢复、`handleClientInformation` 迟到 locale 刷新）；`ServerLoginPacketListenerImplMixin`
    （在 Play 之前、原版 `disconnectAllPlayersWithProfile` 之前拒绝同名/同 UUID 的重复登录，旧会话不被踢；逻辑在
    `core/LoginGuard`）；`ServerCommonPacketListenerImplMixin`（1.20.4 的 `send` 在公共父类：pre-void 出站闸门 +
    锁定态其他玩家信息过滤/player list 仅自己 + 加入离开消息抑制）。dedicated server 实测加载生效（hardening 22/22）。
  - `unilogin.client.mixins.json`（**仅客户端**）：`MinecraftMixin` / `MultiPlayerGameModeMixin` 未认证本地交互封锁；
    `ClientBootstrap` 另监听 `MovementInputUpdateEvent`（`LocalPlayer.aiStep` 的 `Input.tick` 之后）做本地移动冻结；
    dedicated server 不应用 client 条目。
- **其他**：`ResourceLocation` 使用 1.20.4 的 `new ResourceLocation(ns, path)` / `ResourceLocation.tryParse`；
  `ServerLevel.getSharedSpawnPos()` 代替 1.21.1 的 world-data spawn API；维度 `data/unilogin/{dimension,dimension_type}/void.json`
  由 NeoForge 数据包自动加载（实测见 `docs/VERIFICATION.md`）。
- **元数据**：`META-INF/mods.toml`（`[[mixins]]`，依赖 `neoforge [20.4.0,20.5)` / `minecraft [1.20.4,1.20.5)`）、`pack.mcmeta`
  （pack_format 22）。

## 新 UX 标准（`docs/UX_STANDARD.md`）

- **配置**（`protocol.*`，默认值）：`chatReminderIntervalSeconds=10`（0 关闭周期提醒，仅初始 guide）、
  `chatReminderDisplay=title`（`title` 常驻彩色标题+命令副标题+actionbar 倒计时 / `chat` 单行短提醒 / 非法回退 title）、
  `isolationMode=void`（默认 `void`；显式 `lockdown` 保留；缺失/空/非字符串/非法值归一为 `void` 并报告非法键）。reload 后新会话/下一周期生效。
- **GUI**：标题只显示表单名 Register/Login；每个密码框右侧 20×20 眼睛图标独立切换明文/掩码；
  `Time left` 按认证总时限（Challenge 轮换不重置）每秒递减；`Attempts left` 仅 Login 表单显示服务端真实次数；
  854×480 紧凑布局；成功一行绿色确认；`/logout` GUI 模式直接重开 Login GUI、CHAT 模式单条 `Logged out. [Window login]`。
- **提醒**：默认 `title` 模式发送 `fade(0,1000000,0)` 常驻彩色 `[ Register ]`/`[ Login ]` 大标题（渐变）+
  **仅命令**副标题（`/register <密码> <确认密码>` / `/login <密码>`；命令青 bold、参数灰，**不含倒计时**）+
  每秒刷新的 **actionbar** `Time left: 59s · Attempts left: 3`（label 灰、数字金 bold、`·` 深灰；attempts 为服务端真实
  剩余次数，仅 LOGIN 显示真实值；无 legacy `§` 字面）。进入/切 CHAT 显示；认证/GUI/断开发送 ClearTitles +
  空 actionbar 清除；`chat` 模式每 10 秒一条单行短提醒；`interval=0` 仅初始 1 条短 guide；聊天命令认证不再发
  "Verifying..." 中间行。10 语种（167 键）。
- **未认证保护**：服务端事件 + 每 tick 锚点/容器/伤害/交互全维度锁定 + 42 个危险 C2S handler deny-by-default
  （含 `ServerboundTeleportToEntityPacket` spectate 传送、移动/交互/容器/创造槽/指令方块/查询/聊天会话更新等）
  + 连接创建到 void respawn 之间的 pre-void 出站闸门（零 overworld chunk/spawn/position 泄漏）+ 锁定态其他玩家
  信息过滤（player list 仅自己、BossBar/Scoreboard/Team/Tab 头/他人聊天与加入离开消息）；
  取消破坏/左右键交互后向客户端回发真实方块状态（`ClientboundBlockUpdatePacket`，服务端 ghost 缓解）。
  **客户端本地 ghost 封锁**由 client-only Mixin 实现
  （`unilogin.client.mixins.json` → `MinecraftMixin` 取消 `startAttack`/`startUseItem`/`continueAttack`；
  `MultiPlayerGameModeMixin` 短路 `startDestroyBlock`/`continueDestroyBlock`/`destroyBlock`/`stopDestroyBlock`/
  `useItemOn`/`useItem`/`attack`/`interact`/`interactAt`），仅在已接受 Challenge 且未认证时锁（豁免/自动登录/其他服务器不锁）；
  认证后解锁。**锁定态 Tab 补全**由通用 `ServerGamePacketListenerImplMixin` 丢弃（认证后恢复正常）；**防顶号**由
  `ServerLoginPacketListenerImplMixin` + `LoginGuard` 在 Play 之前拒绝新连接（不踢旧会话）。
- **void 隔离（默认）**：`data/unilogin/dimension/void.json` + `dimension_type/void.json` 空维度（flat + `minecraft:the_void` +
  `layers: []`）；未认证玩家切 SPECTATOR、按 UUID 分布到 ≥512 格间隔的专属 void 坐标（y=100）；**hard freeze**：
  任何带位置的移动包被取消并立即 `connection.teleport` 回锚（保留包内 yaw/pitch，无 250ms 节流），仅 look 包放行并
  同步相机锚；认证成功或 `/logout`→`/login` 恢复原 gamemode/位置；断开/超时回传；重连检测 stale void 先回主世界出生点；
  `/logout` 重锁时主动清除已下发的 Team/Scoreboard/Objective/Sidebar/BossBar，认证后重新 resync。

## 2026-12-25 新标准 retrofit（当前最终状态）

- **默认 void + 硬冻结**：`isolationMode` 默认 `void`（缺失/非法 → void，显式 `lockdown` 保留）。未认证玩家进入
  `unilogin:void`（SPECTATOR、grid 锚点 y=100）；任何带位置移动包取消并**立即回锚**（保留 yaw/pitch），look-only 放行；
  认证后回原位置/原 gamemode；`/logout` 回 void 同锚点并再次冻结。
- **actionbar + 命令副标题**：倒计时与真实 `Attempts left` 移到 actionbar（每秒刷新）；副标题仅命令文本；10 语种 167 键。
  迟到 ClientSettings 语言变化经 `handleClientInformation` 触发 title/subtitle/actionbar 全组刷新（不重发 guide）。
- **信息泄漏防线**：加入→void 前出站闸门（0 overworld chunk/spawn/position；0 泄漏；1.20.4 `chunk_batch` 流控帧放行避免
  返回玩家无 void chunk）；锁定态 player list 仅自己、BossBar/Scoreboard/Team/Tab/他人聊天与 join/leave 消息过滤；
  认证后全员与元数据 resync；`/logout` 主动清除已下发元数据；42 个 C2S handler deny-by-default（含 P0 spectate 传送）。
- **别名**：`/l` `/reg` `/cp` `/ul` 为真实根命令（非 Brigadier redirect，无参 `/l` 可给出 usage）；首 tick 与 reload 时同步，
  非 OP 的 `/ul` 有权限提示；不覆盖 vanilla/其它 mod 命令。
- **1.20.4 适配修复记录**：chunk batch 流控放行、发送过滤移到 `ServerCommonPacketListenerImpl.send`、别名真实节点、
  locale 事件化、聊天命令认证去掉 "Verifying..." 行、显式 lockdown 也立即修正移动。详见 `docs/VERIFICATION.md` §12。

## 安全边界（摘要）

- 密码只存于服务端：`Base64(SHA-256(UTF-8(password)))` 预哈希后做 BCrypt（cost 默认 12），存储串带
  `$unilogin$bcrypt-sha256$` 前缀；日志/审计/API 永不包含明文、预哈希、哈希、盐、nonce 或私钥。
- GUI 提交信封：RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM；AAD = `unilogin:auth:v1` ‖ requestId；
  nonce 一次性原子消费；单在途锁 + 750ms 提交冷却 + 每连接失败上限。
- 该协议防被动窃听、重放与篡改，**不认证服务端身份、不防主动 MITM**；需要时请配合外层 TLS/隧道。
- 聊天命令路径（`/login <密码>`）为原版明文命令，服务端做控制台/日志脱敏，但不提供传输加密。
- 未登录玩家全维度锁定：移动/传送/交互/容器/背包/伤害/饥饿/氧气/聊天/命令与 Tab 补全；数据库
  存储故障 Fail-Closed。平台能力边界与未验证项诚实记录在 `docs/VERIFICATION.md`。

## 当前验证状态（摘要，详见 `docs/VERIFICATION.md`）

- `--offline clean build --no-build-cache` 成功；**118 tests / 13 suites / 0 failures**；最终产物 **23,868,467 B**、SHA-256
  `cc72109fd93f6733b616d7ebaf40af013583400a9fbdca1739caf2fcc7257246`；Java 17 / major 61；JAR 4910 entries，
  无 `net/minecraft`、`net/neoforged`、`com/mojang`、`org/spongepowered` 类；10 语种 × 167 键 0 差异（lang 10×85）。
- 真实 **NeoForge 20.4.253 Dedicated Server**（JDK 17、offline-mode、flat、port 25924、RCON 25925）启动成功，
  Mixin 应用零错误（`unilogin.mixins.json` 3 个 server mixin）；fresh 配置默认 `isolationMode=void`、
  `chatReminderDisplay=title`、`chatReminderIntervalSeconds=10`、`authTimeoutSeconds=60`；SQLite schema 1 / WAL，
  48 个一次性测试账号哈希格式全部正确、无明文口令。
- 真实服务端 raw E2E（minecraft-protocol 1.68.0，协议 765；最终 jar）：**236/236 checks，16 suites，0 failures** ——
  raw73 default-void 16、raw76 join/spectate 0 泄漏 17、raw69 actionbar/title/attempts 28、raw69-zh late-locale/hello-zh 27、
  raw81 防顶号+别名 16、raw82 锁定态信息 8、raw97 有状态元数据 10、ghost/resync 5、full 23、command main 26、fail3 8、
  timeout 4、chat 13、interval0 4、hardening 22、lockdown 9；证据入库 `docs/evidence/`，汇总见 `docs/VERIFICATION.md` §12。
- **2026-12-26 task-182**：MoveGuard 双重加固——`guardMovePlayer` HEAD 注入在 Netty 线程只 return（`MoveGuardPolicy`，让 vanilla 重调度到服务线程后才 cancel+回锚，杜绝与 relock teleport 并发 `++awaitingTeleport` 的重复 position id 竞态）；仅位置真正 movedBeyond 锚点才 cancel+snap，未变 PosRot/look-only 交 vanilla；5 个 BlockResync HEAD handler 同时改为服务线程 defer。118 tests；最终 jar raw73 16/16、raw69 28/28、raw97 10/10；**raw full / command main 当时在 config-phase `EncoderException` 上失败（旧基线 jar 同样复现，非本改动引入）**；**task-226 干净环境已解除：full 23/23、command main 26/26、fail3 8/8、hardening 22/22、interval0 3/3 全过**（根因=共享 node_modules 的 minecraft-protocol 被 patch 自动 pong + 探针手动 pong 双重应答）；详见 `docs/VERIFICATION.md` §15。
- **2026-12-26 task-232**：auth 元数据恢复前加 **metadata-only pre-clear**（team remove / 每 objective score reset + remove / 全 display slot null / viewer bossbar remove），join-time 预置同名 team/objective 时恢复幂等；新增 `MetadataRestoreOrderTest`；**120 tests**；raw 69/97/73 全过；join-time 预置 meta 锁定可见性静态核查未发现泄漏；详见 `docs/VERIFICATION.md` §16。
- **未验证**：真实 Minecraft 1.20.4 NeoForge 客户端 GUI / 本地移动冻结（`MovementInputUpdateEvent`）/ 本地 ghost / title+actionbar
  画面（未跑 `runClient`；客户端 mixin 仅编译 + 静态接线测试）；跨加载器实机互连；外部 MySQL/MariaDB/PostgreSQL、
  TrueUUID/正版、非回环 IP 功能、`pending_restore`/`safeSpawn`/`inventoryBackup` 实机、服务端强杀后的 stale-void 恢复；
  详见 `docs/VERIFICATION.md` §8 与 §12.6。

## 契约与文档

- 契约副本：[docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md)、[PROTOCOL.md](docs/contracts/PROTOCOL.md)、
  [SCHEMA.md](docs/contracts/SCHEMA.md)、[API.md](docs/contracts/API.md)、[RUNTIME.md](docs/contracts/RUNTIME.md)、
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md)、[protocol-vectors.json](docs/contracts/protocol-vectors.json)。
- 增补体验标准：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)（main 文件级副本；GUI/提醒/保护/隔离）。
- 分支契约声明：[CONTRACT.md](CONTRACT.md)；验收基线：[docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)。
- 真实验证记录：[docs/VERIFICATION.md](docs/VERIFICATION.md)。
- 公共 API 包：`io.github.codfish789.unilogin.api`（`UniLoginAPI`、枚举、事件、`spi.PremiumVerifier`）。

## 许可证

MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），完整原文见 [LICENSE](LICENSE)。作者：Codfish789 &lt;codfish@codfish.top&gt;。
