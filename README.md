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
首次在线解析选中的 `2.19.0`，从而支持断网 / `--offline` 重构建。真实验证记录见 `docs/VERIFICATION.md`（105 项单测；
真实 NeoForge 20.4.253 专用服 raw/命令 E2E 145/145；未验证项如实列于该文件 §8）。

## 安装与使用

1. 将 `UniLogin-1.0.0-1.20.4-NeoForge.jar` 放入服务端 `mods/` 并启动（需 NeoForge 20.4.x for 1.20.4）。
2. 首次启动生成 `config/unilogin/config.json`（默认安全值见契约 `RUNTIME.md` 与 `docs/UX_STANDARD.md`）；数据库默认
   `config/unilogin/unilogin.db`（SQLite，WAL）。
3. 纯原版/无客户端玩家可直接连接：收到本地化短指引后，用 `/register <密码> <确认密码>`、`/login <密码>` 完成认证；
   未认证期间可看到常驻彩色标题提醒（`chatReminderDisplay=title`，默认每 10 秒提醒并每秒倒计时）或切到 `chat` 单行提醒。
4. 可选：客户端同时安装本 jar。服务端在协商后的 `unilogin:auth` 通道下发 Challenge，客户端弹出模态登录/注册 GUI，
   提交 AES-GCM 加密信封；GUI 内可一键切回聊天命令登录。
5. 管理员命令：`/unilogin help`（`/ul` 别名），默认 OP4；见 `RUNTIME.md` §6。
6. 隔离模式：`protocol.isolationMode` 默认 `lockdown`（留在原地、禁止一切操作、可见地图）；可选 `void`
   （进入 `unilogin:void` 空维度、spectator、认证后回原位置/原模式）——详见 `docs/VERIFICATION.md`。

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
  - `unilogin.mixins.json`（**通用服务端守卫**）：`ServerGamePacketListenerImplMixin`（锁定态丢弃 Tab 补全请求，零响应
    防命令/在线玩家名泄漏）+ `ServerLoginPacketListenerImplMixin`（在 Play 之前、原版 `disconnectAllPlayersWithProfile`
    之前拒绝同名/同 UUID 的重复登录，旧会话不被踢；逻辑在 `core/LoginGuard`）；dedicated server 实测加载生效
    （hardening 22/22）。
  - `unilogin.client.mixins.json`（**仅客户端**）：`MinecraftMixin` / `MultiPlayerGameModeMixin` 未认证本地交互封锁；
    dedicated server 不应用 client 条目。
- **其他**：`ResourceLocation` 使用 1.20.4 的 `new ResourceLocation(ns, path)` / `ResourceLocation.tryParse`；
  `ServerLevel.getSharedSpawnPos()` 代替 1.21.1 的 world-data spawn API；维度 `data/unilogin/{dimension,dimension_type}/void.json`
  由 NeoForge 数据包自动加载（实测见 `docs/VERIFICATION.md`）。
- **元数据**：`META-INF/mods.toml`（`[[mixins]]`，依赖 `neoforge [20.4.0,20.5)` / `minecraft [1.20.4,1.20.5)`）、`pack.mcmeta`
  （pack_format 22）。

## 新 UX 标准（`docs/UX_STANDARD.md`）

- **配置**（`protocol.*`，默认值）：`chatReminderIntervalSeconds=10`（0 关闭周期提醒，仅初始 guide）、
  `chatReminderDisplay=title`（`title` 常驻彩色标题+每秒倒计时 / `chat` 单行短提醒 / 非法回退 title）、
  `isolationMode=lockdown`（`lockdown` / `void` / 非法回退 lockdown）。reload 后新会话/下一周期生效。
- **GUI**：标题只显示表单名 Register/Login；每个密码框右侧 20×20 眼睛图标独立切换明文/掩码；
  `Time left` 按认证总时限（Challenge 轮换不重置）每秒递减；`Attempts left` 仅 Login 表单显示服务端真实次数；
  854×480 紧凑布局；成功一行绿色确认；`/logout` GUI 模式直接重开 Login GUI、CHAT 模式单条 `Logged out. [Window login]`。
- **提醒**：默认 `title` 模式发送 `fade(0,1000000,0)` 常驻彩色 `[ Register ]`/`[ Login ]` 大标题（渐变）+
  真实 `Style`/`TextColor` 多色副标题（命令青 bold、参数灰、`·` 深灰、倒计时金 bold，无 legacy `§` 字面）与每秒倒计时；
  进入/切 CHAT 显示，认证/GUI/断开清除；`chat` 模式每 10 秒一条单行短提醒；`interval=0` 仅初始 1 条短 guide。10 语种（166 键）。
- **未认证保护**：服务端事件 + 每 tick 锚点/容器/伤害/交互全维度锁定；取消破坏/左右键交互后向客户端回发真实方块状态
  （`ClientboundBlockUpdatePacket`，服务端 ghost 缓解）。**客户端本地 ghost 封锁**由 client-only Mixin 实现
  （`unilogin.client.mixins.json` → `MinecraftMixin` 取消 `startAttack`/`startUseItem`/`continueAttack`；
  `MultiPlayerGameModeMixin` 短路 `startDestroyBlock`/`continueDestroyBlock`/`destroyBlock`/`stopDestroyBlock`/
  `useItemOn`/`useItem`/`attack`/`interact`/`interactAt`），仅在已接受 Challenge 且未认证时锁（豁免/自动登录/其他服务器不锁）；
  认证后解锁。**锁定态 Tab 补全**由通用 `ServerGamePacketListenerImplMixin` 丢弃（认证后恢复正常）；**防顶号**由
  `ServerLoginPacketListenerImplMixin` + `LoginGuard` 在 Play 之前拒绝新连接（不踢旧会话）。
- **void 隔离**：`data/unilogin/dimension/void.json` + `dimension_type/void.json` 空维度（flat + `minecraft:the_void` +
  `layers: []`）；未认证玩家切 SPECTATOR、按 UUID 分布到 ≥512 格间隔的专属 void 坐标；认证成功或 `/logout`→`/login`
  恢复原 gamemode 并回原位置；断开/超时回传；重连检测 stale void 先回主世界出生点。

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

- `--offline clean build` 成功；**105 tests / 11 suites / 0 failures**；产物 23,840,148 B、SHA-256
  `b431bbaea34e028bfd0437099ac7cfd26e2614e33ad6584361c8493cdab5c633`；Java 17 / major 61；JAR 4906 entries，
  无 `net/minecraft`、`net/neoforged`、`com/mojang`、`org/spongepowered` 类；10 语种 × 166 键 0 差异。
- 真实 **NeoForge 20.4.253 Dedicated Server**（JDK 17、offline-mode、flat、port 25924）启动成功（`Done (5.517s)`），
  SQLite schema 1 / WAL / 21 个一次性测试账号哈希格式全部正确；无客户端类加载/Mixin 异常。
- 真实服务端 raw E2E（minecraft-protocol 1.68.0，协议 765）：**145/145 PASS** —— raw full 23、无客户端命令 26、
  常驻 title 24、chat 13、interval0 3、fail3 8、timeout 4、void 22、hardening（防顶号 + 锁定 Tab）22；证据入库 `docs/evidence/`。
- **未验证**：真实 Minecraft 1.20.4 NeoForge 客户端 GUI / 本地 ghost / title 画面（最终验证时网络不可达，未跑 `runClient`；
  客户端 mixin 仅编译 + 静态接线测试）；跨加载器实机互连；外部 MySQL/MariaDB/PostgreSQL、TrueUUID/正版、非回环 IP 功能、
  `pending_restore`/`safeSpawn`/`inventoryBackup` 实机、服务端强杀后的 stale-void 恢复；详见 `docs/VERIFICATION.md` §8。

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
