# UniLogin 分支契约声明 — 1.20.6-Forge

- 分支：`1.20.6-Forge`（orphan 独立分支，无共同历史；由 `main` 文档与既有 1.20.2-Forge `2c5488b`、1.20.4-Forge `84dd899`、1.21.1-Forge `864c170` 及 1.20.6-Fabric WIP 的公开行为/文件级适配；不 merge/rebase/cherry-pick 其他分支历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0；7 文件原样副本）
- 体验增补：`docs/UX_STANDARD.md`（main 最新 `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad` 原样副本）；
  执行 `docs/RETROFIT_CHECKLIST.md` 全标准（task-143）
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
  承载于 Forge 50 的 `EventNetworkChannel`（`ChannelBuilder.named(unilogin:auth).optional()`），无额外 wrapper/长度前缀；
  与同 MC 版本 1.20.6-Fabric 的 payload body 逐字节一致；Protocol 1 线缆字节与 1.20.2/1.20.4/1.21.1 相同（MC 版本不同不承诺跨版本互通）
- 字节码目标：**Java 21（class major 65）**；`options.release = 21`，`java.toolchain.languageVersion = 21`
- Minecraft / 加载器：**1.20.6 / Forge 50.1.51**（ForgeGradle `[6.0.24,6.2)`，official 1.20.6 mappings，Gradle **8.12.1** wrapper，JDK 21）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.6-Forge.jar`（唯一 Universal Jar；无 MC/Forge shade）
- **当前最终产物（task-157 真客户端 P0 修复后，提交 `482698c`）**：**21,585,387 B**，SHA-256
  `0de8d8067f174734e7ec7b79e39412302428fff69fd29bd45ef0907f2756ca30`，**52 tests / 15 类** PASS
  （`gradlew build --no-daemon`，56s；新增 `ChatAuthResultAcceptanceTest` 3 tests）。task-143 初始 clean build
  49 tests / `f25bdf4e…`（21,585,227 B）作废：旧 jar 真实 Forge 客户端无法完成 channel 握手。
- 许可证：MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 &lt;codfish@codfish.top&gt;
- 契约偏离：无
- 验证入口：`docs/VERIFICATION.md` 与 `docs/evidence/`

## 与冻结基线的已知增补/差异（均来自 UX_STANDARD / RETROFIT_CHECKLIST / 1.20.6 平台适配，非契约修订）

1. `protocol`：`chatReminderDisplay` 默认 `title`；`chatReminderIntervalSeconds` 默认 10（0–300）；
   `isolationMode` 默认 **`void`**（缺失/非法→void+WARN；显式 `lockdown` 保留；`safeSpawn`/`inventoryBackup` 同开回退 lockdown）。
   `protection.mobTargetImmunity` 默认 **true**（task-139：锁定玩家不被 mob 选为目标；显式 false 可关闭取消/清理）。
2. i18n 10 语种 **167 键** parity（`unilogin.reminder.actionbar`；subtitle 仅命令去秒；title 常驻彩色渐变；
   actionbar 每秒/真实 attempts 3→2→1；迟到 ClientSettings/ClientHello locale 三件套刷新；nohello 同）。
3. **Forge 50 official runtime**：`reobf = false`，Forge 50 直接以 official Mojang 名运行，**无 SRG、无 `unilogin.refmap.json`**。
   Mixin 目标全部使用 1.20.6 official 名（`verifyLoginAndFinishConnectionSetup`、`shouldHandleMessage`、
   `placeNewPlayer`、`ServerCommonPacketListenerImpl.send` 双重重载、`Minecraft.setScreen/startAttack/...` 等）。
   由于 Forge 50.1.51 内置 Mixin 0.8.5 只识别到 `JAVA_17` 的 compatibilityLevel enum（`JAVA_21` 启动即拒绝），
   `unilogin.mixins.json` 写 `"compatibilityLevel":"JAVA_17"`（仅 Mixin 注解兼容枚举；mod 字节码仍是 major 65）。
   `unilogin.mixins.json` 拆分 server/client（`ServerLogin...`、`ServerGame...`、`ServerCommon...`、`PlayerList`；
   `MinecraftMixin`、`MultiPlayerGameModeMixin`）。
4. `void` 隔离：纯 datapack 空维度 `data/unilogin/dimension/void.json` + `dimension_type/void.json`（无 Java 维度注册）；
   SPECTATOR + 固定 per-UUID grid 点；服务端无 250ms 节流即时回锚 + 每 tick 回锚 + look-only 保留；
   客户端本地移动冻结使用 Forge 50 `MovementInputUpdateEvent`（在 1.20.6 `Input.tick` 之后 → 清 input 后本 tick 不再重采样；
   1.20.6 `LocalPlayer` / `Input.tick` 映射实查见 VERIFICATION）。
5. **1.20.6 API 适配（实查 1.20.6-50.1.51 mapped jar）**：
   - `ServerGamePacketListenerImpl` 有 51 个 `handle*`；`ServerboundEntityTagQueryPacket` / `ServerboundBlockEntityTagQueryPacket`
     （1.20.6 改名，加 `Packet` 后缀）；`ServerboundChatCommandSignedPacket`（1.20.5+ 真实客户端签名命令）加入 C2S allow-list；
     `ServerboundDebugSampleSubscriptionPacket`、`ServerboundContainerSlotStateChangedPacket` 默认拒绝；`handleChunkBatchReceived` 放行防死锁。
   - `ServerboundClientInformationPacket` / `ServerboundChatCommandPacket` / `ServerboundChatCommandSignedPacket` / `ServerboundChatPacket` /
     `ServerboundCommandSuggestionPacket` / `ServerboundChunkBatchReceivedPacket` / `ServerboundAcceptTeleportationPacket` /
     `ServerboundKeepAlivePacket` / `ServerboundCustomPayloadPacket` = 9 项 allow-list；其余 1.20.6 C2S 全部在
     `ServerGamePacketListenerImpl.shouldHandleMessage` 中央默认拒绝（含 spectate 显式拒绝）。
   - Scoreboard 1.20.4+ 风格：`ServerScoreboard.listPlayerScores(objective)` + `PlayerScoreEntry.owner()`；
     `ClientboundResetScorePacket` 加入锁定期 info 过滤与 `/logout` 主动清除（`/logout` 同时 Team remove / Objective remove /
     全 19 display 槽置空 / BossBar remove / PlayerInfoRemove(others)）。
   - `ServerPlayer.level()` 返回 `Level`（groundedAnchorY 转 `ServerLevel`）；`NeutralMob` 仅 `get/setPersistentAngerTarget` +
     `get/setRemainingPersistentAngerTime`（1.20.6 无 `setTimeToReachTarget`）；`Mob` 无 `getLastHurtByPlayer()`（只用
     `getLastHurtByMob/setLastHurtByMob` + `getTarget/setTarget`）。
   - `ServerCommonPacketListenerImpl.send(Packet)` 与 `send(Packet,PacketSendListener)` 双重重载均过滤；`PlayerList.placeNewPlayer` 3 参。
6. **task-139/143 新增强**：
   - `IsolationPolicy.safeAnchorY(currentY,minY,maxY,solid,p passable)`：从 `floor(Y)` 向下最多 24 格找最高全 solid 非液体方块且上方
     2 格可通行 → `groundY+1`；找不到保持 currentY。`RuntimeBridge.groundedAnchorY` 由 `ForgeBridge` 用真实世界方块扫描实现；
     用于 join 锚点、respawn 锚点、`/logout` 重锁锚点与 void 返回锚点（void grid y=100 自身锚点不受影响）。
   - **hello reset / 同 JVM 重连**：新增 `core.client.ClientResetPolicy`（纯逻辑+4 tests）；Forge `ClientEvents` 的 LoggingIn 改为
     防御式 JOIN 重置（仅当本连接尚无 Challenge/hello 时才 reset）；断开/空闲 tick 时重置 `helloSent`/challenge/phase，
     保证下一次连接首个 Challenge 会重新发送 ClientHello（不抹掉已接受的 Challenge）。
   - **重锁锚点落地**：lockdown `/logout` 时若玩家在空中，锚点取地面 Y，防止 `/login` 后原地悬空被判 floating kick。
   - **mob 目标保护（task-122 扩展）**：`LivingChangeTargetEvent` 在 Forge 50 为 `@Cancelable`，覆盖 `MOB_TARGET` 与
     `BEHAVIOR_TARGET` 两种 `ILivingTargetType`；`LivingSetAttackTargetEvent` 不存在。`onTarget` 门控 `protection.mobTargetImmunity`
     并取消锁定玩家为目标的新 target；锁定转换 + 每 8 tick 的 `clearMobTargetsForLocked` 处理 64 格内 mob：`target=null`、
     `lastHurtByMob=null`、NeutralMob persistent anger 清空、brain `ATTACK_TARGET`/`ANGRY_AT` 记忆擦除；认证后自动恢复。
   - **不可取消事件**（Forge 50 实测）：`PlayerContainerEvent.Open`、`PlayerSleepInBedEvent`、`PlayerInteractEvent.RightClickEmpty`/
     `LeftClickEmpty` 非 `@Cancelable` → `cancel()` 先 `isCancelable()` 跳过，保持 closeContainer+resync / BedSleepingProblem / skip 的
     fallback；`LivingSetAttackTargetEvent` 不存在。
   - **netty 线程 logout 守卫**：1.20.6 `ServerGamePacketListenerImpl.onDisconnect` 在服务端主动 kick/timeout 时于 netty 线程调用
     `PlayerList.remove` → 触发 `PlayerLoggedOutEvent`。`ForgeEvents.onPlayerLoggedOut` 检测 `MinecraftServer.isSameThread()`；
     非 server 线程时仅 `server.execute(...)` 异步延后 `prepareDisconnect`+`onPlayerQuit`（绝不 `.join()`/`get()` 同步等待）。
     全代码审计：无 server/client 事件循环同步等待；仅 `AuditLog.close()` 关闭时 join、`Storage.open()` 启动/迁移期 use，均在启动/停机路径。
7. 安全/元数据：`placeNewPlayer` HEAD 提前建会话 + pre-void 出站过滤；pre-void 0 overworld chunk/spawn/position；
   C2S allow-list + spectate 显式拒绝 + ghost resync；同名/大小写/同 UUID 前置（旧会话保留）；锁定期 player_info 仅自己、
   Team/Scoreboard/BossBar/聊天/Tab/join-leave/死亡消息隐藏，认证后 PlayerList+Team+Scoreboard+BossBar 全量 resync；
   `/logout` 主动清除（Team/Score/Objective/display/BossBar/PlayerInfoRemove(others)，清除包放行，服务端状态不改），再次 login 恢复；
   别名启动后注册（真实 root 命令）；chat 三错踢 KICK25 + 本地化 disconnect、超时 KICK26（含无 ClientHello vanilla 路径）；
   踢出/超时先 ClearTitle + 空 actionbar 再 disconnect（1.20.6 disconnect 顺序适用）。
8. 构建工具链适配：Forge 50.1.51 MDK 指定 Gradle 8.12.1 / ForgeGradle `[6.0.24,6.2)` / Java 21 / `reobf=false`；
   旧 Shadow 8.1.1 的 ASM 不支持 class major 65 → 使用 GradleUp Shadow **8.3.8**（`com.gradleup.shadow`）；jar = `shadowJar`（无 reobf 任务）。
9. **task-157 真实 1.20.6-Forge 客户端验证（Forge 50.1.51 runClient 实测）**：两处 raw 766 无法发现的真客户端 P0 修复：
   - `forge/Network.java`：`ChannelBuilder.named(...).networkProtocolVersion(Protocol.VERSION).optional().eventNetworkChannel()`
     （`optional()` 必须在 `networkProtocolVersion` 之后：Forge 50 `optional()` 当场缓存 `acceptedVersions=exact(当前版本)`；旧顺序缓存 exact(0)，
     真实 Forge client/server channel 互拒 `mismatched channel list`、进不了 Play）。1.20.2/1.20.4/1.21.1/26.4.1-Forge 同构（其他 owner 同修；1.20.1 旧 SimpleChannel 不受影响）。
   - `ProtocolCodec.parseAuthResult` 放行契约 §3.4 proactive OK（`action=0 requestId=0 code=OK remaining=0xFF authMethod=1..4`；chat `/register`/auto-login 成功），
     其余非法形状仍拒；新增 `ClientViewPolicy.authResultAccepted(...)` 并在 `ClientState.onAuthResult` 使用，防止成功后卡 `CHAT_MODE/authPending/locked`（本地移动锁不释放）。
   - 真实客户端 6 场景 **93/93**：main 44（默认 void/颜色 title/纯命令 subtitle/actionbar/9 键 maxDev=0.00/look/RCON tp/register 回原位 SURVIVAL
     +1 行绿/可动/logout 单条+Login/W freeze/错密 2→1→DisconnectedScreen）、zh 12（854×480）、late 8（迟到 zh 74ms）、gui 4（`/login gui` 开屏+HUD 清空）、
     meta 15（sidebar/bossbar/team hidden→auth 恢复→logout 清→login 恢复；单 A）、lockdown 10。证据 `docs/evidence/client/`；详表 VERIFICATION §9。
   - 未验：交互锁 mixin 攻击/使用真实逐键、GUI 控件逐点击、双人真实客户端、其它 locale/分辨率、OS 真实启动器生产 jar、真实键鼠事件；见 VERIFICATION §9.6。

- 2026-12-26 task-198（MoveGuard A，sec-auditor task-194）：新增 `core/isolation/MoveGuardPolicy` + `MoveGuardPolicyTest` 3 tests；`ForgeIsolationGuard.handleLockedMove` 在 Netty 线程（`!player.getServer().isSameThread()`）只 return（不 cancel/teleport/改状态），vanilla `ensureRunningOnSameThread` 重派到 server 线程后再 cancel+snap。**当前最终产物：21,587,255 B，SHA-256 `2496ef7691f4165d2e7fbc5bcb98174c6fd509f208097893b8287b4f0bee737e`，55 tests / 16 类 PASS**（JDK21 / Gradle 8.12.1，clean build 1m41s）；raw 关键回归 raw69 **28/28**、raw97 有状态 meta **10/10**、full **23/23**。

- 2026-12-26 **task-203（返工，当前最终）**：task-198 的 gate 误置 `shouldDropOutbound` → 移入 `handleLockedMove` 开头（`isSameThread` 早退；Netty 线程不 cancel/teleport/改状态）；`MoveGuardPolicyTest` 加静态顺序断言（第 4 test）。**当前最终产物：21,587,260 B，SHA-256 `b573e35e14c9efda01f537b24f31cf5e2240faec05d3209e8552957ce4dd0c52`，56 tests / 16 类 PASS**；raw 关键回归 raw69 **28/28**、raw97 **10/10**、full **23/23**；真客户端 moveguard 12/12 + main 44/44（新 jar）。1.21.1-Forge 未改（gate 自始正确）。

- 2026-12-26 **task-216（当前最终）**：join-time 预置 meta 兜底——`ForgeBridge.metadataRestore` 先同步 `clearClientMetadata(p)` 清除客户端已有 team/objective/score/display/bossbar 再发当前状态（幂等；`metadataClear`/logout 不改）；`MetadataRestoreOrderTest` 2 tests 静态序 pin。**当前最终产物：21,587,787 B，SHA-256 `f3dcee4ccf704bb836b68a87f0fbb0d93851cfc4bbadfccee85bb663eca1c444`，58 tests / 17 类 PASS**；raw 关键 raw69 **28/28**、raw97 **10/10**、full **23/23**；真客户端 metapre 15/15 + meta 15/15 + main 44/44。
