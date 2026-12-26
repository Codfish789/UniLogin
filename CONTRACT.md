# UniLogin 分支契约声明 — 1.20.4-Forge

- 分支：`1.20.4-Forge`（orphan 独立分支，无共同历史；由 `main` 的文档与 1.21.1/1.20.1-Forge 源码文件级适配）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0；7 文件原样副本，哈希与 main 一致）
- 体验增补：`docs/UX_STANDARD.md`（已同步 main 最新，2026-12-25：actionbar 口径、默认 void+完全冻结）；
  执行 `main@8290abf` 的 `docs/RETROFIT_CHECKLIST.md`（task-90）、2026-12-26 **task-171** P0/P1 热修、
  **task-195** Forge MoveGuard A 修复（sec-auditor task-194 ADDENDUM14）与 **task-219** join-time 预置 meta pre-clear
  （同源 1.20.2/1.20.6 task-216）：
  Forge `ChannelBuilder` 顺序（`networkProtocolVersion` 必须早于 `optional()`，否则真实 Forge 客户端
  Configuration `mismatched mod channel list`）；`parseAuthResult` 接受契约主动 OK（`requestId==0 && action==0 &&
  code==OK && authMethod 1..4`）；`handleMovePlayer` HEAD 线程门禁（Netty 线程只 defer/不 cancel 不改状态，
  vanilla 重派 server 线程后再 `MoveGuardPolicy.HANDLE_NOW` cancel+snap；`MoveGuardPolicy` + guard `isSameThread`
  纵深防御）。真实 Forge 1.20.4 dev 客户端已验证连接→Challenge→chat register/GUI submit→AUTHENTICATED→可移动，
  以及 moved+并发 relock ×2 无 Invalid move（详见 `docs/VERIFICATION.md` §0 / §0.6）
  - `protocol.chatReminderDisplay` 默认 `title`；`protocol.chatReminderIntervalSeconds` 默认 10（0–300）；
    `protocol.isolationMode` 默认 **`void`**（缺失/非法→void+WARN；显式 `lockdown` 保留；`safeSpawn`/`inventoryBackup`
    同开回退 lockdown）
  - i18n **167 键**（新增 `unilogin.reminder.actionbar` 10 语种；subtitle 仅命令、去掉秒）；title 常驻彩色渐变；
    actionbar `Time left / Attempts left`（真实 attempts 3→2→1）；迟到 ClientSettings/ClientHello locale 三件套刷新
  - 纯 datapack `unilogin:void`（`data/unilogin/dimension/void.json`、`dimension_type/void.json`）+ SPECTATOR + 硬冻结
    （服务端立即回锚/每 tick/look-only；客户端 `MovementInputUpdateEvent` 本地锁）+ 回传/重连兜底
  - 安全：`placeNewPlayer` HEAD 提前建会话 + 出站 pre-void 过滤；C2S 中央 allow-list（8 项，含 ChunkBatch ACK）
    + spectate 显式拒绝 + 交互 ghost resync；同名顶号前置；锁定期 player_info 仅自己、Team/Scoreboard/BossBar/
    聊天/Tab 隐藏与认证恢复、`/logout` 主动清除；别名启动后注册；踢出先 ClearTitles+空 actionbar；
    `S2C_KICK` 应用帧仅发 ClientHello 客户端（vanilla 走本地化 disconnect）
  - Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变。偏差与验证详见 `docs/VERIFICATION.md`。
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 线缆封套：`[messageType u8 discriminator] || appFrame("ULGN" | protocol u16be=1 | messageType u8 | fields)`；
  承载于 Forge 49 的 `EventNetworkChannel`（`ChannelBuilder.named(unilogin:auth).optional()`），
  无额外 wrapper/长度前缀，与同 MC 版本 Fabric/NeoForge 1.20.4 的 payload body 逐字节一致
- 字节码目标：Java 17（class major 61）
- Minecraft / 加载器：1.20.4 / Forge 49.2.13（ForgeGradle 6.0.54，official 1.20.4 mappings，Gradle 8.8 wrapper）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.4-Forge.jar`（唯一 Universal Jar；
  最终 2026-12-26 task-219 clean build：**21,646,741 B**，SHA-256 `91335a61ed10f5c90b6c880ef68f7fb4c7a0abeca250ae2f0d7d991567916073`，
  **57 tests** PASS；此前 ≤`50a1e8f3…` 的 jar 对真实 Forge 客户端不可连、`7d576f1b…` 有 MoveGuard A 风险、
  ≤`59696d13…` 缺 join-time 预置 meta pre-clear，均已作废）
- 许可证：MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 &lt;codfish@codfish.top&gt;
- 契约偏离：无（如有，必须逐条列出 lead 批准的修订编号与影响；未批准偏离禁止合入）
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）与 `docs/evidence/`

## 与冻结基线的已知增补/差异（均来自 UX_STANDARD / RETROFIT_CHECKLIST，非契约修订）

1. `protocol` 新增/调整：`chatReminderDisplay`（默认 `title`）、`chatReminderIntervalSeconds`（默认 10）、
   `isolationMode`（默认 **void**，显式 lockdown 可选）；写入生成配置、参与 reload。
2. i18n 10 语种 **167 键** parity：新增 `unilogin.reminder.actionbar`，subtitle 改为仅命令（去秒）；
   title 字面量去掉 `- UniLogin` 等 UX 文案调整。
3. Mixin：`unilogin.mixins.json` 拆分 `"server"`（登录/包守卫/出站过滤/提前 join：`ServerLoginPacketListenerImplMixin`、
   `ServerGamePacketListenerImplMixin`、`ServerCommonPacketListenerImplMixin`、`PlayerListMixin`）与
   `"client"`（`MinecraftMixin`、`MultiPlayerGameModeMixin`）；既有 named 目标用 `unilogin.refmap.json`，
   新增 server 目标用 official+SRG 双名 `remap=false`（1.20.4 TSRG 核对）。
4. `void` 隔离继续使用纯 datapack 空维度 `data/unilogin/dimension/void.json` + `dimension_type/void.json`；
   无 Java 维度注册/原版维度替代。
5. 2026-12-25 安全增补：出站 pre-void/metadata 过滤、C2S allow-list、spectate 拒绝、ghost resync、提前 join、
   同名顶号前置、metadata 隐藏/恢复/主动清除、别名补注册、踢出清 HUD。
6. 2026-12-24 工具链适配：Gradle 8.8（8.1.1 在 1.20.4 MCP `ExecuteFunction` 失败）；Forge 49 SRG runtime →
   refmap；Forge 49 `ChannelBuilder`/`EventNetworkChannel`；1.20.4 `ResourceLocation`/`getSharedSpawnPos` 等 API。
7. 2026-12-26 task-171（契约不变，修正实现）：`ChannelBuilder.networkProtocolVersion(...)` 先于 `optional()`
   （真实 Forge 客户端 Configuration 通道协商）；`ProtocolCodec.parseAuthResult` 按 PROTOCOL.md §3.4/§6.8 接受
   服务端主动 OK（`requestId==0 && action==0 && code==OK && authMethod 1..4`），其余非法形状仍拒。旧 jar
   （≤`50a1e8f3…`）作废。
8. 2026-12-26 task-195（契约不变，线程安全修正）：`handleMovePlayer` Mixin HEAD 增加 `MoveGuardPolicy` 线程门禁
   —— Netty 线程只 return（不 cancel/不 teleport/不改状态），vanilla `ensureRunningOnSameThread` 重派 server 线程后
   再 cancel+snap；`ForgeIsolationGuard.handleLockedMove` 加 `isSameThread` 纵深防御；`onDeniedPacket` 三支 resync
   已确认走 `schedule→server.execute`。旧 jar `7d576f1b…` 作废。
9. 2026-12-26 task-219（契约不变，幂等 meta 恢复兜底）：`ForgeBridge.metadataRestore` 开头 metadata-only
   `clearClientMetadata(p)`（team remove；objective ResetScore+remove；display null；viewer bossbar remove；不动
   player list/Tab/server/不 beginMetadataSync）后原 restore；`metadataClear`（/logout）未改；`tickSession` 增加
   anchor 自愈（early-join 未取到 position 时 lockdown 无 snap 目标）。旧 jar ≤`59696d13…` 作废。
