# UniLogin — 1.20.6-Fabric 验证记录（VERIFICATION）

> 分支：`1.20.6-Fabric`（独立 orphan，首个提交即代码+文档；无共享父提交，未 merge/rebase/cherry-pick 其他分支历史）；作者/提交者 `Codfish789 <codfish@codfish.top>`。
> 本文件只记录 **1.20.6-Fabric 实际执行** 的构建、测试与真实 1.20.6 Fabric 服 raw 766 E2E 证据；1.20.1/1.20.2/1.21.1 的结果仅作为移植参考，不冒充 1.20.6 实测。测试账号/世界/DB/日志均在 scratch `D:\Project\UniLogin-scratch\impl-1206-fabric\`，不入库。

## 1. 版本与工具链（实查）

| 项 | 值 |
| --- | --- |
| Minecraft | **1.20.6**（protocol **766**，dataVersion 3839） |
| Fabric Loader / Fabric API | 0.16.14 / **0.100.8+1.20.6**（查询 Fabric maven metadata 的 1.20.6 最新版；运行时 `mods/fabric-api-0.100.8+1.20.6.jar`） |
| Yarn mappings | `1.20.6+build.3`（v2） |
| Loom / Gradle / JDK | Fabric Loom **1.9.2** / Gradle **8.14.9** wrapper / **JDK 21.0.12.1**（MC 1.20.5+ 强制 Java 21；`options.release=21`，class major **65**） |
| 构建 | `./gradlew clean build`（`JAVA_HOME=C:\Program Files\Java\jdk-21.0.12.1`） |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.6-Fabric.jar`（唯一 Universal Jar） |
| 真服务端 | Fabric Installer 2.0.1 `server -mcversion 1.20.6 -loader 0.16.14 -downloadMinecraft` 生成（server.jar 51,420,480 B）；`mods/`：Fabric API 0.100.8+1.20.6 + 本 jar；scratch 服 `impl-1206-fabric\server`（port **25822**，RCON **25823**），JDK 21，offline-mode，`enforce-secure-profile=false`，flat 世界、peaceful、view/sim=4；fresh `config/unilogin` 默认 `isolationMode=void` |

## 2. 最终产物与测试

- **最终 jar**：`build/libs/UniLogin-1.0.0-1.20.6-Fabric.jar`，**21,805,119 bytes**，sha256 **`924567509aba888d898a8c1ecd470d094a8236b876b555c0053228dc733e072a`**，mtime 2026-12-26 06:47:01；快照 `impl-1206-fabric\artifacts\UniLogin-1.0.0-1.20.6-Fabric-92456750.jar`。
- **clean build**：`BUILD SUCCESSFUL`（compileJava/processResources/jar/remapJar/test 全执行）。
- **测试**：**84 tests / 0 failures / 0 errors / 13 个测试类**：`ProtocolVectorsTest 9, SecurityKATTest 6, NonceLedgerTest 5, ConfigAndUtilTest 10, DatabaseTest 11, I18nAuditApiTest 8, ApiSignatureTest 4, ClientResetPolicyTest 4, ClientViewPolicyTest 7, ReminderStyleTest 6, IsolationPolicyTest 7, IsolationSecurityPolicyTest 4, RestoreCodecTest 3`。相对 1.21.1 基线 83 tests，新增 **task-139 `IsolationPolicyTest.safeAnchorYFindsSolidGroundWithTwoPassableBlocksAbove`**（1 项）→ 84；`IsolationSecurityPolicyTest` 4 项含全部策略名→真实 1.20.6 `Packet` 类反射校验 + 已移除旧类不存在校验。
- **jar 形状**：`fabric.mod.json` → `minecraft: "~1.20.6"`, fabricloader `>=0.16.0`, java `>=21`, fabric-api `*`；mixins：`unilogin.mixins.json`（`MobEntityMixin`, `PlayerManagerMixin`, `ServerCommonNetworkHandlerMixin`, `ServerConfigurationNetworkHandlerMixin`, `ServerPlayNetworkHandlerMixin`, `ServerLoginNetworkHandlerMixin`，compatibilityLevel `JAVA_21`）+ `unilogin.client.mixins.json`（`ClientPlayerEntityMixin`, `ClientPlayerInteractionManagerMixin`, `MinecraftClientMixin`）；refmap `UniLogin-1.0.0-1.20.6-Fabric-refmap.json` 全量映射；`assets/unilogin/{i18n,lang}` 各 10 语种（167 keys，与 1.21.1 基线一致未改）；`data/unilogin/{dimension,dimension_type}/void.json` 纯 datapack JSON；`META-INF/LICENSE-UniLogin`；内嵌库 flat。
- **来源**：1.21.1-Fabric 最新（HEAD `07fa5f9`，代码 `c4eee38`，83 tests，jar `33656ba3…`）为最接近的 1.20.5+ 参考，其次 1.20.2-Fabric `5a35f0f/fe47aa4f` 与 1.20.1-Fabric `49cd4af/0b01bf92`。在 `1.20.6-Fabric` 空 orphan worktree 复制工作树文件后按 1.20.6 实查/编译/运行适配；**未复制/改写任何分支的 git 历史**。

## 3. 1.20.6 适配点（实查 + 编译/运行结果）

1. **工具链**：MC 1.20.6 / Yarn `1.20.6+build.3` / Fabric API `0.100.8+1.20.6` / Loom 1.9.2 / Gradle 8.14.9 / JDK 21（class major 65）。
2. **与 1.21.1 基线的 API 差异**（仅两处编译不兼容，已适配）：
   - `ServerPlayNetworkHandler.onDisconnected` 在 1.20.6 为 `(Text reason)`（1.21.1 为 `DisconnectionInfo`）；`ServerPlayNetworkHandlerMixin` 注入签名改 `Text`。
   - `MinecraftServer.getRunDirectory()` 在 1.20.6 返回 `File`（1.21.1 返回 `Path`）；`UniLoginServer` 用 `.toPath()`。
   - 其余 1.21.1 适配代码在 1.20.6 原样编译并运行：Fabric Networking API v1 `CustomPayload`+`PayloadCodec`（`UniLoginPayload` id `unilogin:auth`，payload body 直接为 wire 字节）；`ServerCommonNetworkHandler.send(Packet, PacketCallbacks)` 统一出站过滤（覆盖 `sendMessageToClient` 绕过 `sendPacket` 的 join/leave 系统消息）；`PlayerManager.onPlayerConnect(ClientConnection, ServerPlayerEntity, ConnectedClientData)`；`ServerConfigurationNetworkHandler.onReady` + `ServerLoginNetworkHandler.onHello` 前置顶号；`onChatCommandSigned`/`onCommandExecution` 命令保护；`onPong`/`onResourcePackStatus`/`onClientOptions`；`ScoreboardDisplaySlot`、`ScoreboardScoreUpdate/Reset`、`ScoreboardEntry`；`NbtIo.readCompound`、`ItemStack.encode/fromNbt`；`ClickableWidget.renderWidget`；1.20.6 Yarn 同样有 `ChatCommandSignedC2SPacket`/`ClientOptionsC2SPacket`/`CommonPongC2SPacket` 等，`IsolationSecurityPolicyTest` 反射校验在当前 mappings 全过（C2S allow **8** / deny **41**；pre-void **50** 类；locked info **11** 类）。
3. **客户端移动冻结**：1.20.6 `ClientPlayerEntity.tickMovement()` 仍调用 `Input.tick(ZF)V`；`ClientPlayerEntityMixin` 保留 HEAD + **INVOKE `Input.tick(ZF)V` shift=AFTER** + TAIL 三处清 input/velocity/fall/潜行/疾跑；refmap：`Input.tick(ZF)V→class_744.method_3129(ZF)V`、`tickMovement→class_746.method_6007()V`。
4. **1.20.6 反馈/Kick**：1.21.1 基线的 `disconnect` 顺序（先 ClearTitle/空 overlay/`networkHandler.disconnect`，再同 tick `restoreFromVoid`；`onPreDisconnectRestore` 非 server 线程时 `server.execute` 延后）在 1.20.6 适用；raw69 稳定 `kick_disconnect` + ClearTitle/空 actionbar 28/28。
5. **raw 766 适配**：`minecraft-protocol 1.68.0` 支持 1.20.6（protocol 766）；`worldState.name/gamemode`；NBT 文本组件（translatable/with）解析；configuration `ping→pong`；`chunk_batch_finished→chunk_batch_received{chunksPerTick:9.0}`（否则 1.20.5+ 服务端不继续流式发送 `map_chunk`）；raw 脚本从 1.21.1 的 1.20.5+ 适配版（`impl-1211-fabric\client\*.js`）复制到 `impl-1206-fabric\raw\*-1206.js`，仅改 `version:'1.20.6'`、默认端口 25822/RCON 25823、RCON 口令；1.20.6 首次运行即全部通过（未改产品逻辑以迁就 raw）。

## 4. 真实 1.20.6 Fabric 服 raw 766 E2E

证据根：`D:\Project\UniLogin-scratch\impl-1206-fabric\logs\`；全套运行日志 `final-suite.log`，每个场景目录 `final-*`（结果 JSON + client 日志）；服务端 `server-stdout.log`。最终 jar `92456750…` 上的运行如下（默认 void/title/10s/60s，除非注明）：

| 场景 | 证据目录 | 结果 |
| --- | --- | --- |
| raw full（Challenge→Hello→ModeState/OpenGui→AuthSubmit LOGIN/REGISTER/错密/正确密码；RSA+AEAD） | `final-full` | **23/23 PASS** |
| command main（无 ClientHello 聊天命令：/register /login /changepassword /logout /unilogin help/权限/预认证拦截/单条 logout） | `final-main` | **26/26 PASS** |
| command fail3（**带 ClientHello**，3 次错密 → KICK(25)） | `final-hello-fail3` | **8/8 PASS**；KICK(25) wireHex `05554c474e00010500190000000000000000`；第 3 次 `kick_disconnect` + 本地化 reason |
| command timeout（**带 ClientHello**，`authTimeoutSeconds=10`） | `final-hello-timeout` | **4/4 PASS**；KICK(26) wireHex `05554c474e000105001a0000000000000000`、9859ms、reason `Login timed out (10s)…` |
| raw69（nohello 三错踢/actionbar/attempts/清空） | `final-raw69` | **28/28 PASS** |
| raw69-zh（zh_cn/迟到 locale 三件套 + 错密/重连） | `final-raw69-zh` | **27/27 PASS** |
| raw73（默认 void/网格/即时回锚/look 保持/`/register` 回原位/`/logout` 再冻/`/login` 回 moved 位置） | `final-raw73` | **16/16 PASS** |
| raw76（join→void 前 0 泄漏 + Spectate 单发/30 连发 + C2S deny + 重连） | `final-raw76` | **17/17 PASS**（`overworldChunksBeforeVoid=0, overworldSpawns=0, overworldPositions=0, overworldRespawns=0`；void chunks 正常） |
| raw81（同名/大小写/UUID 顶号 + `/l /reg /cp /ul` 别名） | `final-raw81` | **16/16 PASS** |
| raw82（player_info 仅自己 → auth 恢复 → logout 再隐 → login 恢复） | `final-raw82` | **8/8 PASS** |
| raw97（有状态 Team/Scoreboard sidebar/BossBar 生命周期） | `final-raw97` | **10/10 PASS**（见 §4.2） |
| default void chat display（`chatReminderDisplay=chat, interval=10`，reload） | `final-chat` | **13/13 PASS** |
| default void interval 0（`chatReminderIntervalSeconds=0`，reload） | `final-interval0` | **4/4 PASS** |
| **anchor landing — default void** | `final-anchor-void` | **5/5 PASS**（airborne y=-40 → /logout → /login 回 y=-60；见 §4.3） |
| **anchor landing — explicit lockdown** | `final-anchor-lockdown` | **4/4 PASS**（y=-40 → /logout 拉回 grounded y=-60；/login 仍 y=-60） |
| **mob target protection — explicit lockdown** | `final-mob` | **3/3 PASS**（blocked setTarget 9 次、health 20、zombie 停在 5 格外；auth 后 zombie 接近并造成伤害 health 20→0；见 §4.4） |
| explicit lockdown 回归 | `final-lockdown-full` / `final-lockdown-main` / `final-lockdown-raw69` | **raw full 23/23**、**command main 26/26**、**raw69 28/28 PASS** |
| 真实 1.20.6 客户端（画面/本地移动锁/GUI/Tab/重连） | — | **UNVERIFIED（本轮未测）** |

### 4.1 安全/UX 细节

- **raw76（17/17）**：新玩家 A：void respawn 前 `overworldSpawnsBeforeVoid=0, overworldPositionsBeforeVoid=0, overworldRespawnsBeforeVoid=0`；void 后 chunk 正常（批量 ack 后收到 109 个 `map_chunk`）、`[ Register ]` title/actionbar/guide；`spectate(B UUID)` 单发 + 30 连发 0 泄漏、仍 void；abilities/query_block_nbt/query_entity_nbt/recipe_book/advancement_tab/pong/steer_boat/arm_animation 等 C2S 全拒且不泄漏/不踢；`/register` 回 overworld 原位/gm0、清空+绿字；认证后移动 ok；`/logout` 回 void 固定；`/login` 回 moved 位置；已注册重连 A2 同样 0 overworld 泄漏并正常进 void。
- **raw81（16/16）**：`ServerLoginNetworkHandler.onHello` HEAD 先于 `tickVerify→disconnectDuplicateLogins` 拒绝新连接（旧 void/认证会话保留、旧仍可动）；`ServerConfigurationNetworkHandler.onReady` 与 `PlayerManager.onPlayerConnect` 二/三层；大小写变体被拒；正常关闭后同名重连成功；`/l /cp /ul` locked gate、`/reg` 注册、`/l` 登录、`/cp` 改密、`/ul` 非 OP help 全通过。
- **raw82（8/8）**：A locked 时 player_info 仅自己（无 B/C/D）；C 加入/离开无 player_info/join/leave 消息；`/register` 后收到全量 `player_info` 含 B；`/logout` 收到 `player_remove` 移除 B，新 D 加入不泄漏；`/login` 再恢复全量含 B。outbound 过滤挂 `ServerCommonNetworkHandler.send(Packet, PacketCallbacks)`，因此 `sendMessageToClient` 路径的 join/leave GameMessage 也被抑制。
- **raw97（10/10，RCON 建 team `t97t…` 红色+玩家 B / objective `t97o…`+score B=7+sidebar / bossbar `t97…:bar` color+viewers `@a`）**：① locked 初始/建元数据期间 team/scoreboard/display/score/boss_bar 包 0；② `/register` 后收到 team add(mode0)、objective add、sidebar display(pos1,name=OBJ)、score B=7、bossbar add(UUID 记录)；③ `/logout` 收到 team remove(mode1)、`reset_score`(B,OBJ)、objective remove(action1)、display clear(pos1,name='')、boss_bar remove(action1 同 UUID)；④ locked 后 RCON 改 score 9/改色/改 team 无任何新 meta 包；⑤ `/login` 恢复 team/objective/display/score **9**/bossbar add 同 UUID；⑥ 第二轮 logout 再清、login 再恢复；⑦ 第三轮 logout 再清 + 连续改分 20..24/改色/改 team 0 新包；服务端 viewers/teams/scores 未被移除（由恢复证明）。`clearScoreboardTeamBossBarForLocked` 用 `ScoreboardDisplaySlot.values()` 全槽置空、`ScoreboardScoreResetS2CPacket(owner, objective)`、`BossBarS2CPacket.remove(bar.getUuid())`，经 `isolationListSyncBypass` 放行。
- **raw69（28/28）/ raw69-zh（27/27）**：3 次错密 attempts 3→2→1、attempts1 快速刷新、title/subtitle 保持、第 3 次 `kick_disconnect` + ClearTitle+空 actionbar；重连 Login 状态、`/login` 清空+绿字；zh 迟到 `ClientOptions` 整组刷新三件套、无重复 guide、秒数/attempts 保持。
- **raw73（16/16）**：默认 void、SPECTATOR、y=100 网格、look-only 不 snap 且保留 yaw/pitch、位置包立即回锚无 250ms 节流（6 连移动全部 snap）、大位移 snap、无 idle 校正刷屏、void actionbar 每秒走；`/register` 回原位置/gm0/cleared+green、认证后可移动；`/logout` 回同 void 点冻结+`[ Login ]`；`/login` 回 moved 位置；再移动可持久。
- **chat/zero**：chat 模式 10s 单行短提醒、无 title/subtitle/actionbar；interval=0 仅初始 guide、late zh/en 不误发、无 title/actionbar；均默认 void 下验证。

### 4.2 Chunk 流控说明

1.20.5+ 服务端在客户端未确认 `chunk_batch_received` 时不会继续流式发送 `map_chunk`；raw 客户端在 `chunk_batch_finished` 后发送 `chunk_batch_received{chunksPerTick:9.0}`（与 vanilla 客户端一致）后，raw76 观察到 void 批次 109 个 `map_chunk`。1.20.5+ `map_chunk` 可被 `minecraft-protocol 1.68` 正常解码（1.20.2 的 raw 库解码限制在 1.20.6 不存在）。pre-void 阶段服务端过滤仍按 1.20.6 实际包表（50 类）丢弃 world/entity/position；raw76 的 `overworldChunksBeforeVoid=0/spawns=0/positions=0/respawns=0` 即来自 raw 包计数。

### 4.3 锚点落地（task-139）

- **纯逻辑**：`IsolationPolicy.safeAnchorY(currentY,minY,maxY,solidGroundAt,passableAt)` 从 `floor(Y)` 向下最多 24 格找最高 solid non-liquid 且上方 2 格可通行 → `groundY+1`；找不到回退 currentY。`IsolationPolicyTest.safeAnchorYFindsSolidGroundWithTwoPassableBlocksAbove`（84th test）：平地 -60 不变、-59.6→-60、-55→-60、仅在 1 格上方有阻挡/无安全列回退、深度超 24 忽略、平台 70.37→70、NaN/null 安全等 10 断言。
- **实现**：`ProtectionManager.groundedAnchorY` 用 1.20.6 `BlockState.isSolidBlock(world,pos)` + 非空/非液体 + 上方 `getCollisionShape(world,pos).isEmpty()`；`onLock`（lockdown 锚点）、`refreshAnchor`（lockdown 初始锚点）、`enterVoidIsolation` 保存的 `/logout` return Y 均用 grounded Y。void 自身 anchor 仍为 `voidSpot` 的固定 y=100 网格点（未改变）。
- **raw 实测**：
  - `raw-anchor-1206 --mode void` **5/5**：`/register` 后 RCON `tp <user> 7 -40 7` → 120ms 内 `/logout` 时玩家在 y=-40（airborne）→ void 重锁 → `/login` 后 S2C Respawn/Position 为 **(7.5,-60,7.5)**（grounded）、RCON `Pos` y=-60；不是 -40。
  - `--mode lockdown` **4/4**：同上 airborne y=-40 `/logout` → 锁定 tick 拉回（S2C position）(7.5,-60,7.5)；`/login` 后 RCON y=-60。
  - `raw73` 仍 16/16（地面移动/返回原位无回归）；`raw69` 等返回位置无回归。

### 4.4 怪物目标保护（task-139）

- **实现**：Fabric 无 Forge 可取消 `LivingChangeTargetEvent`；`MobEntityMixin` 在 `MobEntity.setTarget(LivingEntity)` HEAD 检查 target 是 `ServerPlayerEntity` 且 `ProtectionManager.isLocked(sp)` 且 `config.protection.mobTargetImmunity`（默认 true）→ `ci.cancel()`。`ProtectionManager.clearMobTargetsForLocked` 遍历玩家 64 格内 `MobEntity`：清 `getTarget()==player`→`setTarget(null)`、`getAttacker()==player`→`setAttacker(null)`、`Brain.getOptionalMemory(ATTACK_TARGET)==player`→`forget(ATTACK_TARGET)`、`ANGRY_AT==player.uuid`→`forget(ANGRY_AT)`；在 `onLock`（初始+relock）与 `enforce` 每 8 tick 调用（覆盖 brain 直接写记忆绕过 setTarget 的路径）。`ServerLivingEntityEvents.ALLOW_DAMAGE` 伤害免疫继续独立生效；认证后不再阻止，mob 正常重选目标。
- **raw 实测（lockdown，server `-Dunilogin.debug.mobs=true`；`raw-mob-1206.js`）3/3 PASS**：`/register` 前 locked 玩家在 spawn，RCON `difficulty hard` + `summon minecraft:zombie` 于玩家旁 5 格（`PersistenceRequired`）；4s 后 debug 日志 `blocked setTarget for locked <user>` **9 次**、zombie 未接近玩家（停在 5 格生成点）、`Health=20.0`；`/register` 认证后等待 2.8s：zombie 接近（距玩家 ~1.4 格）且 `Health` 20→**0.0**（玩家被僵尸击杀；证明认证后目标选择/伤害恢复）。测试后 `kill` zombie、`difficulty peaceful`。debug 日志默认静默（仅 `-Dunilogin.debug.mobs=true` 开启）。
- **边界**：不逐个移除远程 mob 的投射物；伤害免疫仍拦截所有锁定伤害；brain mob 的目标清除最迟 8 tick 内完成（标准 `setTarget` 立即拦截）；不影响 auth 后 mob AI；真实客户端视觉未验。

### 4.5 重连 hello reset（task-139）

- **实现（1.20.6/1.21.1 基线已有，本轮核对保留）**：`UniLoginFabricClient` 注册 `ClientPlayConnectionEvents.INIT → runOnMain(ClientAuthState::reset)`（每个新 play handler 在 Challenge 处理前清空 `helloSent/authenticated/rsaKey/nonce/...`）、`DISCONNECT → clearForDisconnect() → reset()`；`JOIN → onConnectionJoin()` 仅在 `ClientResetPolicy.shouldResetOnJoin(authenticated=false, helloSent=false, rsaKey=null)` 为真时防御性 reset（避免清掉已排队处理的 Challenge/ClientHello）。因此 kick/断开→同 JVM 重连会重新进入 Challenge→hello 流程，不复用上次 `helloSent/authenticated`。`ClientResetPolicyTest` 4/4 通过（`shouldResetOnJoin` 真值表、FIFO 主线程顺序、`decideChallenge`）。
- **未验**：真实 1.20.6 客户端 kick→主菜单→同 JVM 重连的实际画面未测（raw 客户端每次新连接天然 `helloSent=false`，不能替代客户端状态机）；静态代码/单测覆盖。1.20.6 无独立真客户端复测 → **UNVERIFIED**。

## 5. 标准逐项对照

| 标准 | 1.20.6 状态/证据 |
| --- | --- |
| actionbar + 10 语种 167 keys、subtitle 仅命令、真实 attempts 3→2→1、迟到 ClientOptions 三件套、nohello、display=chat/interval=0 | i18n 167 keys/`I18nAuditApiTest` 8/8；raw69 28/28、raw69-zh 27/27、raw38 chat 13/13、zero 4/4、raw full 23/23、raw73 title/actionbar — **PASS（raw）**；1.20.6 真客户端视觉 **UNVERIFIED** |
| 默认 void + 纯 datapack + SPECTATOR + 网格 + 完全锁移动（服务端即时回锚/tick 拉回/look 保持；客户端 Input.tick AFTER+TAIL） | 纯 JSON `data/unilogin/{dimension,dimension_type}/void.json`；`IsolationPolicyTest` 7/7；raw73 16/16、raw76 17/17；客户端类/refmap 已验，真客户端位移 **UNVERIFIED**（1.20.1 参考 47/47、1.20.2 157/157 仅属各自版本） |
| C2S allowlist/deny（spectate + 移动/读世界/交互/创造/查询） | 8 allow/41 deny + 反射校验；raw76 Spectate 单发/30 连发 + abilities/query×2/recipe/advancement/pong/boat/handswing 全拒 0 泄漏 — **PASS（raw）** |
| common/game send 过滤、pre-void 0 泄漏、chunk batch 放行防死锁 | `ServerCommonNetworkHandler.send(Packet, PacketCallbacks)` 过滤；raw82 join/leave 无泄漏；raw76 0 overworld spawn/pos/respawn + ack 后 109 void chunks — **PASS（raw）** |
| dup 同名/大小写/同 UUID 前置（旧会话保留） | `onHello` 前置 + config `onReady` + `PlayerManager.onPlayerConnect` 三层；raw81 16/16 — **PASS** |
| player_info 仅自己 + Team/Scoreboard/BossBar/chat/join-leave/header/death 隐藏；初始 0 meta；auth 恢复；`/logout` 主动清除；再 login 恢复；反复 | raw82 8/8；raw97 10/10（含 3 轮循环）；`clearScoreboardTeamBossBarForLocked` 全槽/score reset/team remove/BossBar remove — **PASS（raw）** |
| 别名 `/l /reg /cp /ul` 启动后注册（真实 root 命令） | raw81 16/16 — **PASS** |
| chat `/login` 三错踢 KICK25+disconnect；timeout；踢出先清 title/actionbar 再 restore | raw69 28/28（`kick_disconnect`+clears）；hello fail3 8/8（KICK25）、hello timeout 4/4（KICK26）；raw69 locked 重连正常 — **PASS** |
| 重锁锚点落地 / 重连 hello reset / 怪物目标保护 | anchor void 5/5 + lockdown 4/4；raw mob 3/3（blocked=7, health20→20 before auth, →0 after）；hello reset 静态+`ClientResetPolicyTest` 4/4；真实客户端重连画面 **UNVERIFIED** |
| 完整工程/交付 | README/CONTRACT/VERIFICATION/UX_STANDARD（与 main 最新逐字节一致 `274a229f…`）/LICENSE/contracts 副本/FIRST_BATCH（逐字节一致）/Gradle wrapper/clean build/唯一 jar 名 — 见 §6 |
| 真 1.20.6 客户端 | **UNVERIFIED（本轮无真实 1.20.6 客户端测试）**；客户端类/refmap 编译通过，1.20.2 真客户端 157/157 与 1.20.1 167/167 为各自版本证据，不代替 1.20.6 |

## 6. 文档、契约与未验证项

- `README.md`/`CONTRACT.md` 版本、工具链、实测证据已改 1.20.6；README 明确区分 1.20.6 实测与 1.20.1/1.20.2/1.21.1 参考证据；`docs/UX_STANDARD.md` 与 main 最新逐字节一致（sha256 `274a229f…`）；`docs/contracts/*`、`docs/acceptance/FIRST_BATCH.md`、`LICENSE` 与 main 逐字节一致；`docs/VERIFICATION.md` 为本文件。
- 契约：主契约 Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0、wire 字节、Schema 表、API 签名不变；ux 增补（默认 void、actionbar、167 keys、C2S/meta/锚点/mob/hello reset）记录于 CONTRACT §契约偏离/增补与 UX_STANDARD。未发现需偏离契约之处。

**未验证项 / 已如实声明**：

1. **真实 1.20.6 客户端全部实机项 UNVERIFIED**：客户端本地移动冻结（按住 W/A/S/D/SPACE/SHIFT/冲刺/飞行 `maxDev=0`）、look、void 视觉、title/subtitle/actionbar 像素/10 语种字形、GUI、Tab/Team/Scoreboard/BossBar 实机清除渲染、kick→同 JVM 重连 hello/GUI reset、mob 实机追击视觉。1.20.2 真客户端 157/157 不能当作 1.20.6 结果；需 client-e2e 后续用真实 1.20.6 客户端补测。
2. **1.20.6 无独立 sec-auditor/sec-redteam 复测**：C2S/join/dup/meta 等由本轮 raw 自测（raw76/81/82/97）覆盖；1.20.1/1.20.2 的独立审计不自动等于 1.20.6（1.20.5+ Networking/Payload/Configuration 阶段差异已适配，需独立复查）。
3. **raw 766 适配边界**：配置阶段 `ping→pong`、chunk batch ack 为 vanilla 客户端行为，已写入 scratch 1.20.6 raw 脚本；`command-e2e-1206`（nohello）fail3/timeout 的“自定义 KICK 帧”硬断言不适用（nohello 按协议收本地化 Disconnect），故用 `command-e2e-hello-1206`（合成 ClientHello）得到 8/8、4/4；nohello main 26/26 覆盖聊天/本地化路径。
4. **其它边界**：`GameJoin` 仍带维度名 `minecraft:overworld`（无坐标/数据）；非 join/leave 类自定义 GameMessage 未逐条过滤；非 `BossBarManager` 自定义 BossBar 不重发；显式 lockdown 不隐藏地图/Tab；`CustomPayload` 对 locked 全通道放行（其它服务端模组责任）；raw 未逐一构造全部 41 deny C2S（代表集 + 策略名反射校验）；跨加载器/其它 1.20.6 加载器未测；`pending_restore/safeSpawn/inventoryBackup` 等非本轮重点路径仅继承单测（未重跑实服）；真实在线模式/TrueUUID/高 ping 等未专项测。
5. **环境**：真服为 flat 世界（与 1.20.2 E2E 对齐，避免 raw 大位移被普通地形碰撞触发 vanilla `moved wrongly`）；`generator-settings={}` 启动有 `No key layers` 日志但仍生成 flat 世界，生产建议完整 generator-settings；JDK 21.0.12.1 实跑；仅 SQLite 实机。
6. **1.20.2 已知的“真实客户端 157/157”**：为 1.20.2-Fabric 证据（`5a35f0f` 分支）；1.20.6 本轮未替其宣称通过。
