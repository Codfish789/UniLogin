# UniLogin 分支契约声明 — 1.20.2-Forge

- 分支：`1.20.2-Forge`（orphan 独立分支，无共同历史；由 `main` 文档、1.20.1-Forge 最终 `2d22720` 与 1.20.4-Forge 的 1.20.2+ 架构文件级适配；不 merge/rebase/cherry-pick 其他分支历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0；7 文件原样副本，哈希与 main 一致）
- 体验增补：`docs/UX_STANDARD.md`（已同步 main 最新，2026-12-25：actionbar 口径、默认 void+完全冻结）；
  执行 `main@8290abf` 的 `docs/RETROFIT_CHECKLIST.md`（task-116；2026-12-26）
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
    第 3 次聊天错密发 `S2C_KICK(25)`、超时发 `S2C_KICK(26)` 后本地化 disconnect（含无 ClientHello 的 vanilla 路径）
  - task-122 事件取消安全：`LivingChangeTargetEvent`（@Cancelable，Forge 47/48/52）阻止锁定目标；锁定转换清除已有
    `Mob.target`/`lastHurtByMob`；不可取消的 `PlayerContainerEvent.Open`/`PlayerSleepInBedEvent`/空点击事件改用
    closeContainer+resync / BedSleepingProblem / skip，绝不 setCanceled；默认难度 monster-safety raw 验证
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
  承载于 Forge 48 的 `EventNetworkChannel`（`ChannelBuilder.named(unilogin:auth).optional()`），
  无额外 wrapper/长度前缀，与同 MC 版本 Fabric/NeoForge 1.20.2 的 payload body 逐字节一致
- 字节码目标：Java 17（class major 61）
- Minecraft / 加载器：1.20.2 / Forge 48.1.0（ForgeGradle 6.0.54，official 1.20.2 mappings，Gradle 8.8 wrapper）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.2-Forge.jar`（唯一 Universal Jar；
  最终 2026-12-26 clean build：**21,645,097 B**，SHA-256 `7c3b6e9e4aef0e27300e39181e25836437621f150288f53dd87a5ee25502e833`，
  **39 tests** PASS）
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
   新增 server 目标用 official+SRG 双名 `remap=false`（1.20.2 TSRG 核对）。
4. `void` 隔离继续使用纯 datapack 空维度 `data/unilogin/dimension/void.json` + `dimension_type/void.json`；
   无 Java 维度注册/原版维度替代。
5. 2026-12-25 安全增补：出站 pre-void/metadata 过滤、C2S allow-list、spectate 拒绝、ghost resync、提前 join、
   同名顶号前置、metadata 隐藏/恢复/主动清除、别名补注册、踢出清 HUD。
6. 2026-12-25/26 工具链适配：Gradle 8.8 wrapper（实测；未以 8.1.1 验收 1.20.2）→ ForgeGradle 6.0.54 / Forge
   48.1.0 / official 1.20.2 mappings / JDK 17；Forge 48 SRG runtime → `unilogin.refmap.json`；Forge 48
   `ChannelBuilder`/`EventNetworkChannel`（`optional()`）；1.20.2 `ResourceLocation(ns,path)`、`getSharedSpawnPos` 等 API。
7. 2026-12-26 task-122（跨 Forge 分支事件取消审计）：本分支全部 `setCanceled(true)`/`cancel(event)` 事件经 Forge 48
   字节码核对；`LivingSetAttackTargetEvent` 在 47/48/52 不存在，改用 `@Cancelable` 的 `LivingChangeTargetEvent`；
   锁定转换主动清除 mob 既有目标并清 `lastHurtByMob`；认证后 target 恢复；详表见 `docs/VERIFICATION.md` §5。


- 2026-12-26 task-184：`Network.register()` 改为 `.networkProtocolVersion(Protocol.VERSION).optional()`；`ProtocolCodec.parseAuthResult` 放行主动 OK `rid=0/action=0/code=OK/authMethod1..4`，新增 `ClientViewPolicy.authResultAccepted` 并接入 `ClientState.onAuthResult`；`NetworkChannelOrderTest` + `ChatAuthResultAcceptanceTest`（44 tests）；clean jar SHA-256 `B2BD2182A310E568665D06011FC7D48350DE6F81C180AA620223BA67CBDF9C30`。

- 2026-12-26 task-198（MoveGuard A，sec-auditor task-194）：新增 `core/isolation/MoveGuardPolicy` + `MoveGuardPolicyTest` 3 tests；`ForgeIsolationGuard.handleLockedMove` 在 Netty 线程（`!player.getServer().isSameThread()`）只 return（不 cancel/teleport/改状态），vanilla `ensureRunningOnSameThread` 重派到 server 线程后再 cancel+snap。**当前最终产物：21,647,130 B，SHA-256 `503724cb83731bba552d23774466950b810db3c94e248ba7e09aeaf900e79b73`，47 tests / 14 类 PASS**（JDK17 / Gradle 8.8，clean build 1m41s）；raw 关键回归 raw69 **28/28**、raw91 meta **7/7**、full **23/23**、command main **26/26**。

- 2026-12-26 **task-203（返工，当前最终）**：task-198 的 gate 误置 `shouldDropOutbound` → 移入 `handleLockedMove` 开头（`isSameThread` 早退；Netty 线程不 cancel/teleport/改状态）；`MoveGuardPolicyTest` 加静态顺序断言（第 4 test）。**当前最终产物：21,647,132 B，SHA-256 `70948fbc935567027960b1a8b49d87e75413d6e16bba336a6f13bba5cd9dc4c5`，48 tests / 14 类 PASS**；raw 关键回归 raw69 **28/28**、raw91 meta **7/7**、full **23/23**、command main **26/26**；真客户端 moveguard 12/12 + main 44/44（新 jar）。1.21.1-Forge 未改（gate 自始正确）。

- 2026-12-26 **task-216（当前最终）**：join-time 预置 meta 兜底——`ForgeBridge.metadataRestore` 先同步 `clearClientMetadata(p)` 清除客户端已有 team/objective/score/display/bossbar 再发当前状态（幂等；`metadataClear`/logout 不改）；`MetadataRestoreOrderTest` 2 tests 静态序 pin。**当前最终产物：21,647,663 B，SHA-256 `75c4d4c535a0b9cb46e55e3d70ee13e3084cc3025dcb6d8044a76b60c870f5c6`，50 tests / 15 类 PASS**；raw 关键 raw69 **28/28**、raw91 meta **7/7**、full **23/23**、command main **26/26**；真客户端 metapre 15/15 + meta 15/15 + main 44/44。
