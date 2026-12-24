# UniLogin 1.19.4-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过项在 §8 如实标注。真实 1.19.4 客户端
> 未启动，因此 GUI/视觉/客户端本地移动冻结输入等一律标注 **UNVERIFIED**，不把 1.20.1/1.20.4 的
> 真客户端结果、raw 协议客户端或静态字节码检查当作 1.19.4 真客户端通过。

- 分支：`1.19.4-Fabric`（独立 orphan，无共同历史；不与其他分支 merge/rebase）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件副本）
- UX 标准 / Retrofit 清单：`main` 最新 `docs/UX_STANDARD.md`（副本逐字节一致）与 `docs/RETROFIT_CHECKLIST.md`
- 参考实现：`1.20.1-Fabric` 最终 `0b01bf92…`（task-69/71/73/76/81/82/87/91）与 `1.21.1-Fabric` 最终 `33656ba3…`；
  本分支为 1.19.4 文件级独立适配，**未 merge/rebase/cherry-pick**
- 作者/提交者：`Codfish789 <codfish@codfish.top>`
- 当前交付：`build/libs/UniLogin-1.0.0-1.19.4-Fabric.jar`，**21,796,541 bytes**，sha256
  `ac896f94ea4f59e65be6dbb5d3fd60f91613aa10c31622ec55438c9d94c45646`（retrofit 后；旧 `6b413d0` 的
  `2564e0d7…` 记录保留为历史）
- 基线（本轮前）：`6b413d0`（78 tests；旧 subtitle 秒数、默认 lockdown、旧 raw 128/128）；本轮 retrofit
  已全部取代其默认/提醒/安全行为。

---

## 1. Retrofit 内容与 1.19.4 适配要点

相对 `6b413d0` 的变更（源码来自 1.20.1-Fabric 最终的独立文件级移植，非分支合并）：

1. **提醒 UX（task-69/71）**：subtitle 只留命令（10 语种去秒数/`·`）；新增 10 语种
   `unilogin.reminder.actionbar`（`{seconds}`/`{attempts}`，标签灰、数字金 bold、`·` 深灰；总 **167 keys**）；
   服务端用 1.19.4 原生 `OverlayMessageS2CPacket` 发 actionbar，每秒刷新并按真实 `remainingAttempts`
   （3→2→1，错密后立即变化）刷新；认证/GUI/切 chat/interval=0/踢出同时 `ClearTitleS2CPacket(true)` +
   空 `OverlayMessageS2CPacket(Text.empty())`；无 ClientHello（`s.hello=false`）也发送；迟到/切换
   `ClientSettings` locale 变化且处于未认证 CHAT 常驻 title 时重发三件套（不改 deadline/attempts，不重发 guide）。
2. **默认 void + 完全冻结（task-73）**：`protocol.isolationMode` 默认/缺失/非法/非字符串 → `"void"` + WARN；
   显式 `"lockdown"` 保留；`safeSpawn`/`inventoryBackup` 同开回退 lockdown + WARN。`unilogin:void` 仅
   `data/unilogin/{dimension,dimension_type}/void.json`（255B/505B；无 Java 注册/原版维度/传送门）。
   未认证/`/logout` 重锁：保存锚点 → SPECTATOR → 网格点；**服务端无 250ms 节流**，任何带位置移动包立即
   `requestTeleport` 回锚（清零速度/fall/onGround），tick 每 tick 检查并拉回；look-only 放行并同步朝向
   （拉回保持 yaw/pitch）；认证回原世界原位/原 gamemode；`/login gui`、重连救援沿用。
3. **客户端本地移动锁（task-73/84/87 的 1.19.4 适配）**：新增 `ClientPlayerEntityMixin`：锁定状态清空
   `Input` 全移动字段/速度/fall/疾跑/潜行；注入点为 `tickMovement` **HEAD + `Input.tick(ZF)V` AFTER +
   TAIL**。**1.19.4 字节码实查**（`javap -c`，输出存 `refit\cpe-bytecode.txt`）：
   `ClientPlayerEntity.tickMovement()` 在 offset **126** 调用
   `net/minecraft/client/input/Input.tick:(ZF)V`，随后（offset 129+）才被 tutorial/移动逻辑消费；
   refmap 生成 `Lnet/minecraft/client/input/Input;tick(ZF)V → Lnet/minecraft/class_744;method_3129(ZF)V`、
   `tickMovement → Lnet/minecraft/class_746;method_6007()V`。仅 HEAD 会被 `KeyboardInput.tick` 重填，所以
   采用 AFTER+TAIL。**运行时效果（真实客户端按住 W/A/S/D/SPACE/SHIFT/疾跑/飞行 maxDev）未实测（§8-1）**。
4. **安全（对齐 task-76/81/82/91）**：
   - `IsolationSecurityPolicy` + `LockedPacketFilter`：C2S 最小 allow **7** + deny **41**（覆盖 1.19.4 实际
     48 个 play C2S packet；含 `SpectatorTeleportC2SPacket` 与 `onSpectatorTeleport` HEAD cancel）；
     pre-void S2C drop **52** 类；locked-info S2C drop **10** 类 + join/leave GameMessage。
   - 新增 `ServerLoginNetworkHandlerMixin`（`acceptPlayer` HEAD）在 vanilla `createPlayer` 顶号踢旧之前
     拒绝同名/同 UUID 新连接（旧会话保留）；`PlayerManagerMixin` 继续兜底。
   - `sendPacket(Packet)` Mixin 做 outbound 过滤：`PlayerListS2CPacket`/`PlayerRemoveS2CPacket` 改写为
     self-only；locked-info 丢弃；pre-void 世界数据丢弃；`isolationVoidDisconnecting` 在踢出/断开设位，
     保证 ClearTitle/空 actionbar/Kick 送达。
   - 认证成功：`resyncPlayerListAfterAuth` + `resyncScoreboardAndBossBarsAfterAuth`（Team
     `updateTeam`、全部显示槽 `createChangePackets`、命令 BossBar 直发 `BossBarS2CPacket.add`）。
   - `/logout` 重锁：`hideOtherPlayersInList` + 新增 `clearScoreboardTeamBossBarForLocked`（`TeamS2CPacket.
     updateRemovedTeam`；每个 objective 分数 `ScoreboardPlayerUpdateS2CPacket(REMOVE, …)`、目标
     `ScoreboardObjectiveUpdateS2CPacket(REMOVE_MODE)`；19 槽 `ScoreboardDisplayS2CPacket(slot, null)`；
     当前 viewer 命令 BossBar `BossBarS2CPacket.remove(uuid)`；`isolationListSyncBypass` 放行清除包；
     服务端状态不改，auth 时再恢复）。
   - `onServerStarted` 调 `FabricCommands.registerConfiguredAliases(server)`（`/l /reg /cp /ul` 启动后补注册）。
5. **1.19.4 API 适配**：`ServerPlayerEntity.getWorld()` 即 `ServerWorld`（无 `getServerWorld()`）；
   `ServerCommandSource.sendFeedback(Text, boolean)`；`PlayerListS2CPacket`/`Scoreboard*`/`TeamS2CPacket`/
   `BossBarS2CPacket`/`BossBarManager.getAll()`/`ServerBossBar.getPlayers()`/`OverlayMessageS2CPacket` 等
   均以 1.19.4 真实类编译（新增反射测试核对）。
6. **新增测试**：`ReminderStyleTest` 4→6、`I18nAuditApiTest` 7→8、`IsolationPolicyTest` 4→6、
   新 `IsolationSecurityPolicyTest` 3、新 `Fabric1194RetrofitSecurityTest` 5（另保留 `Fabric1194AdaptationTest` 4）。
   总 **91 tests / 15 suites**（78+2+1+2+3+5）。

---

## 2. 实际执行的构建命令与结果

| 项 | 结果 |
| --- | --- |
| `gradlew.bat -p <wt> --console=plain clean build`（JDK 17.0.20.1；`retro-build1.log`） | **BUILD SUCCESSFUL in 31s**（2026-12-25 05:41 CST）；`compileJava`/`processResources`/`jar`/`remapJar`/`test` 全通过 |
| 自动化测试 | **91 tests / 15 suites / 0 failures / 0 errors / 0 skipped**（`build/test-results/test/TEST-*.xml`） |
| 产物 | `build/libs/UniLogin-1.0.0-1.19.4-Fabric.jar`，**21,796,541 bytes**，sha256 `ac896f94ea4f59e65be6dbb5d3fd60f91613aa10c31622ec55438c9d94c45646`（实测服务端使用同一文件） |
| 字节码 | `javap -verbose`：`UniLoginFabric`/`LoginScreen` 仍 major **61**；全部 `options.release=17` |
| JAR 形状 | `net/minecraft/*`、`net/fabricmc/*`、`com/mojang/*`、`org/spongepowered/*` 条目 **0**；`org/sqlite/*`、`at/favre/*` 等扁平内嵌；含新增 mixin 配置/refmap、10 语种 i18n（167 键）、void data JSON |
| Mixin refmap | 6 个 mixin 类共 **62** 条映射：`ServerPlayNetworkHandlerMixin` 46、`ClientPlayerInteractionManagerMixin` 8、`MinecraftClientMixin` 4、`ClientPlayerEntityMixin` 2（`tickMovement` 与 `Input;tick(ZF)V`）、`PlayerManagerMixin` 1、`ServerLoginNetworkHandlerMixin` 1；`refit\refmap-retrofit.json` |
| i18n | 10 语种（de_de/en_us/es_es/fr_fr/ja_jp/ko_kr/pt_br/ru_ru/zh_cn/zh_tw），每语种 **167** 键，并集=交集；subtitle 无 `{seconds}`/`·`；actionbar 含 `{seconds}`+`{attempts}`；`zh_cn` 精确 `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}`；`I18nAuditApiTest` 通过 |
| 真实包清单反射校验 | `Fabric1194RetrofitSecurityTest` 从测试类路径的 Minecraft jar 扫描 1.19.4 `net/minecraft/network/packet/c2s/play` 实际 **48** 个类：41 deny + 7 allow 恰好无遗漏无重叠；policy 的 52 pre-void / 10 info / 41 deny / 7 allow 名称全部解析为真实 1.19.4 packet 类；`LockedPacketFilter` 计数 == policy 集合大小；全部通过 |
| 新 Mixin 目标/API 反射 | 22 个新增 deny 处理器（含 `onSpectatorTeleport`/`onPlayerSession`/`onPong`/`onUpdateDifficultyLock` 等）、`ServerLoginNetworkHandler#acceptPlayer` + `profile/server/connection` 字段、`OverlayMessageS2CPacket(Text)`、`PlayerListS2CPacket#entryFromPlayer`/`Entry#profileId`、`PlayerRemoveS2CPacket(List)`、`TeamS2CPacket.updateTeam/updateRemovedTeam`、`ScoreboardPlayerUpdateS2CPacket(UpdateMode, String, String, int)`、`ScoreboardObjectiveUpdateS2CPacket` `REMOVE_MODE`、`ScoreboardDisplayS2CPacket(int, ScoreboardObjective)`、`BossBarS2CPacket.add/remove`、`BossBarManager.getAll`、`ServerBossBar.getPlayers` 全部通过 |
| 空维度纯数据检查 | 源码 `Registry.register` / `DimensionType` / `FabricDimensions` / `DimensionOptions` / `WorldPreset` / `RegistryKeys.DIMENSION_TYPE` / `new ServerWorld` / `ModDimension` / `DeferredRegister` 命中 **0**；仅 `RegistryKey.of(RegistryKeys.WORLD, …)` 只读 `getWorld` 查找；数据 JSON 255B + 505B |
| `ClientPlayerEntity.tickMovement` 字节码 | `javap -c`（`refit\cpe-bytecode.txt`）：offset 126 `invokevirtual #1100 // Method net/minecraft/client/input/Input.tick:(ZF)V`；之后才读取 `Input` 字段/调用 tutorial/移动；`AbstractClientPlayerEntity.tickMovement` 在 1248。`Input` 8 个字段存在；AFTER 目标经 refmap 映射为 `class_744;method_3129(ZF)V` |
| docs 副本 | `docs/contracts/*` + `LICENSE` 的 git blob 与 main HEAD 逐文件相同；`docs/UX_STANDARD.md`、`docs/acceptance/FIRST_BATCH.md` blob 与 main 相同（UX_STANDARD 最新版 15,691B） |
| Git | `1.19.4-Fabric`（orphan）；作者/提交者 `Codfish789 <codfish@codfish.top>`；`origin/1.19.4-Fabric` 已推送（最终 HEAD/见 §11）；工作区干净，无构建产物/日志/数据库/测试口令入库 |

### 测试覆盖（91 项 / 15 类）

| 测试类 | 数量 | 本轮关注点 |
| --- | --- | --- |
| `core.protocol.ProtocolVectorsTest` | 9 | 协议 23 场景所依赖的逐字节向量/KAT/负向不变 |
| `core.security.SecurityKATTest` | 6 | BCrypt-SHA256 KAT/策略/不 trim/Fail-Closed |
| `core.protocol.NonceLedgerTest` | 5 | 一次性 nonce/重放/TTL/上限 |
| `core.config.ConfigAndUtilTest` | 10 | 默认 `isolationMode=void`、非法/缺失/non-string→void、显式 lockdown、safeSpawn/inventoryBackup 回退；本轮通过 |
| `core.db.DatabaseTest` | 11 | SQLite WAL/四表/meta/pending_restore/并发/事务；H2 配置路径 |
| `core.I18nAuditApiTest` | 8 | 167 键 parity、subtitle 去秒、actionbar 模板/占位符/颜色/本地化、zh 精确文案、审计脱敏/API |
| `api.ApiSignatureTest` | 4 | API 1.0.0 签名/无敏感 getter |
| `core.client.ClientResetPolicyTest` | 4 | 客户端 INIT 重置/Challenge 决策 |
| `core.client.ClientViewPolicyTest` | 7 | 标题/ Attempts/真实 deadline/Register 指引/默认提醒 |
| `core.client.ReminderStyleTest` | 6 | `remainingAttemptsForDisplay`（3→2→1/0xFF→0）；`refreshTitleOnLocaleChange` 真值表（GUI/认证/chat/interval0 不误发）；actionbar 刷新常量；title 渐变 |
| `core.isolation.IsolationPolicyTest` | 6 | 默认 void/显式 lockdown/`effectiveMode` 回退/void 网格/`movementFrozen`/`movedBeyond`/`shouldFilterPreVoidOutbound` 真值表 |
| `core.isolation.IsolationSecurityPolicyTest` | 3 | 52 pre-void、41 deny、7 allow、10 info 内容与边界（必要包不在 drop 中） |
| `core.restore.RestoreCodecTest` | 3 | gzip/炸弹防护/sha256 |
| `fabric.Fabric1194AdaptationTest` | 4 | 1.19.4 GUI/API/旧 mixin 目标/元数据/void 资源/通道 |
| `fabric.Fabric1194RetrofitSecurityTest` | 5 | **本轮新增** 真实 48 C2S 划分；52/10/41/7 类存在与 filter 计数；22 新 handler + login 前置；`tickMovement`/`Input.tick` 字节码形状 + client mixin 配置；meta 恢复/清理 1.19.4 API |

---

## 3. 真实 Dedicated Server 环境与启动/停止证据

- 目录（scratch）：`D:\Project\UniLogin-scratch\impl-1194-fabric\server-retro`（fresh world/config；从 1.19.4 安装剪辑
  `libraries`/`versions`/`server.jar`，mods = Fabric API **0.87.2+1.19.4** + 本分支 retrofit jar `ac896f94…`）。
- 启动：JDK 17.0.20.1，`java -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui`；`server.properties`：
  `server-port=25934`、`rcon.port=25936`、`enable-rcon=true`、`online-mode=false`、
  `enforce-secure-profile=false`、`level-type=minecraft\:flat`、`generate-structures=false`、`spawn-protection=0`、
  `allow-flight=true`、`view-distance=4`、`max-players=8`；RCON 口令仅本地一次性（scratch）。
- 启动日志（`retro-logs\retro-server1.out`，508 行）关键行：

```
[05:44:47] [main/INFO]: [UniLogin] Fabric 1.19.4 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)
[05:44:47] [main/INFO]: [UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)
[05:44:51] [Server thread/INFO]: [UniLogin] Fabric 1.19.4 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)
[05:44:52] [Server thread/INFO]: Starting Minecraft server on 127.0.0.1:25934
[05:44:58] [Server thread/INFO]: Done (6.187s)! For help, type "help"
[05:44:58] [Server thread/INFO]: RCON running on 127.0.0.1:25936
[05:44:58] [Server thread/INFO]: [UniLogin] registered configured command aliases after server start
[05:44:58] [Server thread/INFO]: [UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)
```

- 默认配置生成（fresh，`server-retro\config\unilogin\config.json`）：`isolationMode="void"`、
  `chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`authTimeoutSeconds=60`、
  `minSubmitIntervalMs=750`、`ui.defaultUiMode="GUI"`、`auth.maxFailuresPerConnection=3`、
  `security.hash.bcryptCost=12`、`security.password.minLength=6` / `maxLength=64`。
- 测试中通过编辑 `server-retro\config\unilogin\config.json` + RCON `unilogin reload` 切换：`chatReminderDisplay=chat`、
  `chatReminderIntervalSeconds=0`、`authTimeoutSeconds=10`、`isolationMode=lockdown`（及逐一恢复）；最终配置已恢复
  `void / title / 10 / 60`。`/unilogin reload` 返回 `Configuration and language files reloaded.`；`ADMIN_CMD reload` 审计 15 行。
- 停止（RCON `stop`）：`[UniLogin] stopped; sessions cleared=0`、`Saving chunks .../unilogin:void`、
  `All dimensions are saved`、`Thread RCON Listener stopped`；停服后 `config/unilogin/` 仅 `config.json`（4426B）与
  `unilogin.db`（86,016B），`-wal`/`-shm` 已 checkpoint 清除。
- 日志异常审查：无 Mixin apply/加载错误、无异常栈、无 `ClassNotFound`/`NoClassDefFound`；仅见良性
  `No key layers in MapLike[{}]`（空 flat 维度，同 1.20.1 基线）、offline-mode 提示、loopback proxy 提示，以及 3 条
  原版 `handleDisconnection() called twice` WARN（raw76/raw81 中 abrupt close/重复断开触发，非产品异常）。

---

## 4. 真实服务器 + raw 协议 E2E（1.19.4 / protocol 762）

raw 客户端：`minecraft-protocol 1.68.0` + Node 24.21.0（`minecraft-data` 1.19.4 → protocol 762）。
脚本保存在 scratch `impl-1194-fabric\retro-client\`（1.20.1 retrofit 脚本仅替换 `version: '1.19.4'` 与端口；1.19.4 包名
`action_bar`/`spectate`/`player_info`/`teams`/`scoreboard_score`/`boss_bar` 等经 minecraft-data 核对）。
**有效场景 19 次运行 / 302 项检查 PASS / 0 FAIL**（default void 13 次 = 200 项；显式 lockdown 6 次 = 102 项）。
证据：`impl-1194-fabric\retro-results\*.json`、`retro-logs\*.log`、`logs\retro-*.out`。

### 4.1 默认 `void`（13 次 / 200 PASS）

| 场景 | 结果 | 要点 / 证据文件（`retro-results\`） |
| --- | --- | --- |
| **raw full**（无 Mod；Challenge→Hello→ModeState/ModeSwitch→LOGIN unknown→REGISTER→LOGIN→wrong→LOGOUT→LOGIN） | **23/23 PASS** | 370B Challenge/前缀不变；RSA+AEAD 全流程；错密 remaining 3→2 + retry；默认 void 下正常运行 `retro-raw-full-2026-12-24T21-45-30-305Z.json` |
| **command main**（无 ClientHello；26 项命令/权限/占位符） | **26/26 PASS** | 短 guide、`/register /login /logout /changepassword /unregister /unilogin help`、非 OP 拒绝；`command-retro-cmd-main-main-2026-12-24T21-45-53-514Z.json` |
| **raw69 actionbar + no-hello**（默认 title/10s；无 ClientHello） | **28/28 PASS** | `[ Register ]` ≥5 色 + subtitle 精确 `/register <password> <confirm>`（无秒/无 `·`）+ actionbar `Time left: 58s · Attempts left: 3`（灰/金 bold/深灰）；>24s title/sub 各 1 次、actionbar ≥1 次/秒、秒数单调递减；错密 1：`Incorrect password.` → **4ms** 后 `Attempts left: 2`；错密 2：**45ms** 后 `Attempts left: 1`；错密 3 → ClearTitle + 空 Overlay + kick；重连 `[ Login ]`/`/login`/attempts 3；`/login` 清空 + 绿字无残留 `raw69-result-2026-12-24T21-47-12-975Z.json` |
| **raw69-zh i18n**（无 hello 晚到 `settings zh_cn`；hello zh 首屏；错密切换） | **27/27 PASS** | 英文 → 晚到 zh_cn 后 title `[ 注册 ]`（4 色）、subtitle `/register <密码> <确认密码>`、actionbar `剩余时间：N 秒 · 剩余次数：3`（灰/金 bold/深灰）且秒数接续；zh↔en 切换保留真实 attempts=2；`hello(locale=zh_cn)` 首屏即中文（无英文闪现，6 次更新 60→55）；`/login` 清空中文绿字；无重复 guide/无 clear `raw69-zh-result-2026-12-24T21-48-18-870Z.json` |
| **raw73 默认 void 冻结/立即回锚/look/恢复** | **16/16 PASS** | 新加入 `RESPAWN dim=unilogin:void gm=3` 于网格点；look-only（yaw 120/pitch 20）通过且不拉回；`position_look` 偏移 6-7 格 → **立即**收到 POSITION 回锚（同 yaw/pitch 120/20 保留），tick 空闲无纠正 spam；`/register` → RESPAWN overworld gm0 + 原坐标 + ClearTitle/绿字；认证后可移动（无纠正）；`/logout` → 回 void 同 spot、冻结、`[ Login ]`；`/login` → 回已移动位置；`raw73-result-2026-12-24T21-49-05-458Z.json`（最终重跑 `…21-59-32-326Z.json` 16/16） |
| **raw76 C2S spectate/deny + join 0 泄漏** | **17/17 PASS** | 新玩家 A：进入 void 前 `overworldChunks=0 / overworldSpawns=0 / overworldPositions=0 / overworldRespawns=0 / totalChunks=0 / totalPositions=0`；void 后收到 109 个 void chunks；`spectate(target=B UUID)` 单发 + 30 连发（40ms）→ **0 overworld chunk/spawn/position/respawn**，仍 void 且未踢；abilities/query_block_nbt/query_entity_nbt/recipe_book/advancement_tab/pong/steer_boat/arm_animation 全拒无泄漏/不踢；`/register` 回原位置 gm0；`/logout` 回 void；`/login` 回已移动位置；已注册重连 A2：void 前 `0` 全部，void 后 109 chunks、`[ Login ]` + actionbar；`/login` 回保存点 `raw76-result-2026-12-24T21-49-33-937Z.json` |
| **raw81 同名顶号 + 别名** | **16/16 PASS** | 未认证 void 旧会话：同名 exact/大小写变体新连接被拒（新连接 `loggedIn=false/ended=true`，旧会话保持、仍被拉回、仍收 actionbar）；已认证旧会话被同名新连接尝试 → 旧保留且仍可移动；旧连接正常关闭后同名重连正常；`/l` locked → usage；`/cp`、`/ul` locked → “You cannot use this command before logging in.”；`/reg` 注册回 overworld；`/l <pw>` 登录；`/cp old new` 改密；`/l new` 再登；`/ul` 已认证非 OP → help。审计含 3 条 `IDENTITY_CONFLICT … already_online` `raw81-result-2026-12-24T21-50-13-758Z.json` |
| **raw82 Tab/player_info 隐藏→恢复→再隐→再恢复** | **8/8 PASS** | A locked：player_info 2 包仅自身、无 B 姓名/聊天；C 加入/离开 A 无 player_info/无 joined/left；`/register` 后收到全量 player_info 含 B；`/logout` 后 PlayerRemove(B) 且后续 B 更新不进；新 D 加入不泄漏；`/login` 后再全量含 B `raw82-result-2026-12-24T21-51-08-725Z.json` |
| **raw91 有状态 Team/Scoreboard(sidebar)/BossBar（RCON 建态）** | **7/7 PASS** | A locked 初始：0 team/0 objective/0 display/0 score/0 bossbar；B 注册后 A 收到 team add、obj add、sidebar display、score B=7、BossBar add(UUID)；`/logout` 收到 team remove(mode1)、obj remove(action1)、display clear(pos1 name'')、score remove(action1)、BossBar remove(同 UUID)；locked 后 B 改 score 9/颜色 → A 无新包（计数不变）；`/login` 恢复 team/obj/display/score B=9/BossBar add 同 UUID；第二次 logout 再清、login 再恢复 `raw91-result.json`；`logs\retro-raw91.out` |
| **fail3**（带 ClientHello，3 次错密） | **8/8 PASS** | 第 3 次 `KICK(25)` 帧 `05554c474e00010500190000000000000000` + disconnect；`command-retro-fail3-hello-fail3-…21-52-12-619Z.json` |
| **timeout**（`authTimeoutSeconds=10`；带 ClientHello） | **4/4 PASS** | ~10.2s 后 `KICK(26)` 帧 + `Login timed out (10s)…`；`command-retro-timeout-hello-timeout-…21-52-50-484Z.json` |
| **display=chat**（`chatReminderDisplay=chat`） | **13/13 PASS** | 无 title/actionbar；10s 单行短聊天提醒（register 48s/38s；logout 后 login 50s）；single logout；认证后停；`raw38-chat-result-…21-53-22-896Z.json` |
| **interval=0**（`chatReminderIntervalSeconds=0`；含晚到 zh_cn、register/logout） | **7/7 PASS** | 仅 1 条初始 guide；0 title/sub/actionbar/fade；晚到 zh_cn 不误发；`/register` 中文绿字后仍静默；`/logout` 单条后无 title/actionbar；`raw0-retro-result-…21-55-39-941Z.json` |

> 不掩盖的 harness 修正：① timeout 首次运行忘记把 `authTimeoutSeconds` 设为 10（仍 60），自然未在 16s 内踢 →
> 改 10 + reload 后 4/4 PASS；② raw0 首次运行在晚到 zh_cn 后检查 `/Logged out/` 英文，实际返回中文“已登出”；
> 仅修 harness 正则为 `/(Logged out|已登出)/` 后 7/7 PASS。两次均非产品缺陷，失败结果留存在 scratch（不计入 302）。

### 4.2 显式 `lockdown` 回归（6 次 / 102 PASS）

| 场景 | 结果 | 证据（`retro-results\`） |
| --- | --- | --- |
| raw full | **23/23 PASS** | `lock-raw-full-…21-56-06-605Z.json` |
| command main | **26/26 PASS** | `command-lock-cmd-main-main-…21-56-18-653Z.json` |
| raw69（actionbar、no-hello、attempts/kick 清空） | **28/28 PASS** | `raw69-result-…21-57-06-375Z.json` |
| raw38 `display=chat` | **13/13 PASS** | `raw38-chat-result-…21-58-08-674Z.json` |
| raw0 `interval=0` | **7/7 PASS** | `raw0-retro-result-…21-58-59-467Z.json` |
| ghost（未认证 `block_dig` 取消 + `block_change` resync + 认证后可破坏正对照） | **5/5 PASS** | 未认证对脚下石头 START/STOP → 收到 2 次 `block_change` 石头 state=1；RCON `execute if block … stone` = Test passed；`/register` + creative 后同客户端破石 → `block_change` air state=0、RCON air Test passed；`ghost-2026-12-24T21-56-45-225Z.json` |

> 显式 lockdown 保留旧语义（不隐藏地图/Tab、250ms 移动纠偏节流）；`chat`/`zero`/`actionbar` 同样正常。
> 显式 lockdown 下没有跑 raw76/81/82/91（这些安全场景只对 void 生效，符合 1.20.1 设计；`isolationMode=lockdown`
> 分支的 `shouldFilter*` 返回 false 由 `IsolationPolicyTest`/`IsolationSecurityPolicyTest` 与代码覆盖）。

---

## 5. 安全 / 元数据关键证据摘要

- **C2S 清单**：`Fabric1194RetrofitSecurityTest.actual1194C2SPlayPacketListIsExactlyPartitionedByAllowAndDeny`
  从真实 Minecraft jar 扫描 48 个 play C2S 类，断言 `LOCKED_C2S_ALLOW`（7）与 `LOCKED_C2S_DENY`（41）互斥且并集等于
  实际集合；`spectate` 等 22 个新 handler 与 `onSpectatorTeleport` 目标经反射确认存在。deny 由
  `ServerPlayNetworkHandlerMixin` 的 HEAD `@Inject` 逐一 cancel；`spectate` 另由 `onSpectatorTeleport` 守卫。
- **join 0 泄漏**：raw76 实测 `overworldChunksBeforeVoid=0, overworldSpawnsBeforeVoid=0,
  overworldPositionsBeforeVoid=0, overworldRespawnsBeforeVoid=0, totalChunksBeforeVoid=0,
  totalPositionsBeforeVoid=0`；`voidChunksAfterVoid=109`；新玩家与已注册重连均验证。`GameJoin` 仅带维度名
  `minecraft:overworld`（无坐标/世界数据；1.20.1 同源残余，已列 §8）。
- **spectate**：单发 + 30 连发（40ms）→ 0 overworld chunk/spawn/position/respawn，仍在 void、未踢（raw76）。
- **同名顶号**：`ServerLoginNetworkHandlerMixin` 在 `acceptPlayer` HEAD 拦截；raw81 16/16；审计 3 条
  `IDENTITY_CONFLICT`（新连接被拒，旧会话保留并可移动/仍冻结）。
- **别名**：启动日志 `registered configured command aliases after server start`；raw81 实测 `/l /reg /cp /ul`
  在 locked/auth 下均识别且受 gate/权限约束。
- **元数据隐藏/恢复/重锁清除**：raw82 8/8（player_info/join-leave/聊天）；raw91 7/7（有状态 Team +
  sidebar Scoreboard + 命令 BossBar：locked 0 meta → auth 全恢复 → logout 主动 remove/clear → locked 新 meta 被过滤
  → login 恢复 → 再清 → 再恢复）。清除包实际到达（team mode1；objective action1；display pos1 name''；score
  action1；BossBar action1 同 UUID）；服务端状态未改，login 后 score 变 9、BossBar 同 UUID 恢复。
- **踢出 drain**：raw69 第 3 次错密在 disconnect 前收到 `CLEAR_TITLES reset=true` 与空 overlay；raw69 与
  timeout 均收到协议 KICK 帧（KICK25/KICK26）并正常断开。
- **冻结/朝向**：raw73 16/16、raw76 17/17：position 包立即拉回（无 250ms 等待）、tick 持续拉回、look-only 通过并保留
  yaw/pitch；认证后可移动；`/logout` 重新冻结。

---

## 6. 数据库、审计与脱敏（retrofit 运行后）

检查脚本 `impl-1194-fabric\dbcheck-retro.py`（只读 SQLite + 扫描 `server-retro` 运行目录）：

- WAL 模式；停服后仅 `unilogin.db` 86,016B（checkpoint/truncate）。表：`unilogin_accounts`、`unilogin_ip_bans`、
  `unilogin_meta`、`unilogin_pending_restore`（+ `sqlite_sequence`）；meta `schema_version=1`/
  `registration_gate=0`。
- **25** 个一次性测试账号（OFFLINE；uuid NULL、offline_uuid 稳定派生、auth_source=OFFLINE）；`password_hash`
  全部 **80** 字符、`$unilogin$bcrypt-sha256$12$…`（bad=0）；fail3 账号 `failed_attempts=3`，其余 0；`ip_bans=0`、
  `pending_restore=0`。
- 审计 `server-retro/logs/unilogin-audit.log`：**73** 行合法 JSON；事件 `REGISTER=25`、`LOGOUT=25`、
  `PASSWORD_CHANGE=3`、`ADMIN_CMD=17`（含 `reload` 15、`info` DENIED 2）、`IDENTITY_CONFLICT=3`；无
  `password`/`password_hash`/`salt`/`token`/`secret` 字段（forbidden=0）。
- 明文扫描：对 `server-retro` 的 logs/config/db（排除 `libraries/versions/world/mods/.fabric`）搜索本次一次性
  测试口令明文（T69/T71/T73/AuditPass/ZeroRetro/E2e/Wrong 等）→ **0 命中**；`server-retro\logs\latest.log` 无
  玩家命令明文口令；`retro-server1.err` 为空。
- 版本向量/KAT 等在纯 JVM 测试覆盖；DB 不存明文/可逆密文；密钥/盐/令牌不下发客户端。

---

## 7. 功能对照（`docs/RETROFIT_CHECKLIST.md`）

| 清单项 | 状态与证据 |
| --- | --- |
| actionbar + 10 语种 167 键；subtitle 只命令；每秒递减；真实 Attempts 3→2→1（Register/Login，错密即时）；迟到 ClientSettings 三件套（en↔zh）；hello zh 首屏；nohello；认证/GUI/chat/interval0/踢出清空；logout 重显；display=chat/0 不变 | ✅ 实现 + `I18nAuditApiTest`(8)/`ReminderStyleTest`(6)；raw69 28/28、raw69-zh 27/27、raw0 7/7、raw38 13/13、fail3 8/8、timeout 4/4；`OverlayMessageS2CPacket` 1.19.4 实测（actionbar 颜色/秒数/attempts/清空）；**真客户端视觉未实测** |
| 默认 void（缺失/非法→void+WARN；显式 lockdown；safeSpawn/inventoryBackup 回退）；纯 datapack 空维度；SPECTATOR 固定点；无 250ms 节流即时回锚 + 每 tick + look-only；客户端移动锁 AFTER+TAIL；认证/登出/救援/`/login gui`；void 中提醒正常 | ✅ 默认配置生成 `void`；`ConfigAndUtilTest`/`IsolationPolicyTest`；源码零 Java 维度注册 + data JSON 255B/505B；raw73 16/16（即时回锚/look/恢复）、raw76 17/17（join 0 泄漏、重连）、raw69/69-zh 在 void 通过；`ClientPlayerEntityMixin` AFTER+TAIL + refmap + 1.19.4 `javap -c` offset 126 实证；**客户端本地冻结运行时/`/login gui` 真客户端未实测** |
| 安全：spectate + C2S allow/deny；join 0 泄漏；dup；别名；player_info 仅自己 + Team/Scoreboard/BossBar/聊天/join-leave 隐藏；auth 恢复；`/logout` 主动清 meta + PlayerRemove；再 login 恢复；踢出 clear | ✅ raw76 17/17、raw81 16/16、raw82 8/8、raw91 7/7、raw69 28/28（kick clear）；`Fabric1194RetrofitSecurityTest` 5 项（48 C2S 实测划分 + policy 类解析 + 22 新 handler + login guard + meta APIs）；**未请独立 sec-auditor 复测；未对全部 41 deny 逐一发包（仅代表项 + 静态清单划分）** |
| clean build 全 tests（78+）；真实 1.19.4 服 + raw E2E（full 23/command 26/fail3 8/timeout/actionbar/i18n/default void/security/dup/alias/meta/register-logout/lockdown/chat/zero/ghost）；docs | ✅ 91 tests / 15 suites；19 次有效 raw 运行 302 PASS / 0 FAIL；文档/commit/push 见 §11；**真客户端 UNVERIFIED** |

---

## 8. 未验证项、已知限制与风险（如实声明）

1. **真实 Minecraft 1.19.4 Fabric 客户端：UNVERIFIED（本轮未启动任何客户端）。**
   - `ClientPlayerEntityMixin` 的本地移动冻结运行时效果（按住 W/A/S/D/SPACE/SHIFT/疾跑/飞行 `maxDev`）**未实测**；
     现有证据仅：编译、`javap -c` 确认 `tickMovement` offset 126 调用 `Input.tick(ZF)V`、refmap 目标
     `class_744;method_3129(ZF)V`、`Fabric1194RetrofitSecurityTest` 的类/字段/字节码形状断言。1.20.1 真客户端
     `maxDev=0.00` 的结果不能替代 1.19.4 真客户端。
   - GUI（`LoginScreen` 的 `MatrixStack` 渲染、眼睛按钮、tooltip、Time/Attempts 位置、854×480、Esc/弹窗抑制、
     `/logout` 重开 GUI、绿字）、title 渐变/常驻视觉、actionbar 视觉、`/login gui`、鼠标视角保持、真实键盘/输入法
     均未截图/目视；仅策略单测 + 编译 + raw 包级验证。
   - 既有 `MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin` 本地交互锁运行时同样未实测。
2. **跨加载器（1.19.4-Fabric ↔ 1.19.4-Forge）未互连实测。** 本分支只运行 Fabric 服务端 + 版本级 raw 客户端；wire
   协议与 Schema 同参考实现。并行 Forge 分支已有 jar 时建议由 lead/`cross-e2e` 补同一 raw 客户端矩阵互连；
   不凭本报告声称已通过。
3. **online-mode / 真实签名聊天未实测**：服务端用 `online-mode=false`、`enforce-secure-profile=false` 运行 raw
   客户端；未在 `online-mode=true` + 真签名客户端上验证 `ServerMessageEvents.ALLOW_CHAT_MESSAGE` 拦截后的
   chat validation 行为、`PREMIUM_VERIFIED`/自动登录与 TrueUUID 反射（无真实 TrueUUID 安装）。
4. **安全探针覆盖范围**：raw76 实际发了 spectate、abilities、query_block_nbt、query_entity_nbt、recipe_book、
   advancement_tab、pong、steer_boat、arm_animation 等代表包；其余 deny 由反射清单+静态划分核对（48=41+7），
   未逐一构造 41 个包；未做对抗性红队/独立 sec-auditor 复测；`CustomPayloadC2S` 对所有通道放行（仅本模组
   通道被处理，其他模组责任）为继承边界。
5. **DB 后端**：SQLite 真实运行 + 单测；H2 仅配置/驱动路径单测；MySQL/MariaDB/PostgreSQL 仅依赖打包与代码路径，
   未连接真实实例；未测试连接池保活/多后端迁移实机。
6. **void/元数据边界**：`kill -9` 崩服遗留 `unilogin:void` playerdata 的救援仍只由 `IsolationPolicyTest` + 代码
   覆盖，未做真实 kill -9 实验；`safeSpawn`/`inventoryBackup` 冲突回退仅单测；多个**同时未认证** void 玩家的
   互不可见/距离未用双 locked 客户端直接观测（raw81 中 D1 为 locked、E1 为已认证；网格分散由单测 + raw73/76
   单玩家位置佐证）；未做末影珍珠/传送门/骑乘 raw 注入（保护层拒交互/使用，外部 `/tp` 由 tick 拉回，raw76 有
   position_look 立即拉回证据）；非 join/leave 类服务器自定义系统公告不逐条过滤；外部模组自定义
   `ServerBossBar`（非 `BossBarManager`）不在重发范围；`GameJoin` 仍带维度名 `minecraft:overworld`（无坐标/
   世界数据）；`handleDisconnection() called twice` 为原版 WARN。
7. **管理/OP/其他**：OP4 全命令矩阵、`/login gui` 真客户端、binduuid/migrate/forcelogin 等未逐项实机（继承
   1.20.1 实现 + 单测）；`/unilogin reload` 后别名刷新/DB 重连仅在 1.20.1 逻辑中，未在 1.19.4 逐项验证（启动
   注册已实测）。
8. **环境**：未在完全空 Gradle 缓存从零重下（本轮复用已有 Loom 缓存/依赖）；`maven.fabricmc.net` 首次可能慢；
   wrapper 已入库。未运行真实 1.19.4 客户端（`runClient`/client-e2e）。
9. **记录更正**：本次不修改历史提交；旧 `6b413d0` 验证记录（78 tests、旧 subtitle 秒数、默认 lockdown、raw
   128/128）已被本轮 91 tests / 302 raw 取代；旧默认/文案不再适用。

---

## 9. 复现步骤（scratch，均不入库）

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
$w='D:\Project\UniLogin-worktrees\1.19.4-Fabric'
& "$w\gradlew.bat" -p $w clean build --console=plain     # 91 tests / jar ac896f94…
# 服务端：D:\Project\UniLogin-scratch\impl-1194-fabric\server-retro
#   mods = fabric-api-0.87.2+1.19.4.jar + UniLogin-1.0.0-1.19.4-Fabric.jar
#   server-port=25934, rcon.port=25936, online-mode=false, enforce-secure-profile=false,
#   level-type=minecraft\:flat; config fresh -> isolationMode=void / title / 10 / 60
& 'C:\Program Files\Java\jdk-17.0.20.1\bin\java.exe' -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui

$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
$c='D:\Project\UniLogin-scratch\impl-1194-fabric\retro-client'
node "$c\..\client\unilogin-e2e.js" --port 25934 --label retro-raw-full
node "$c\..\client\command-e2e.js" --port 25934 --label retro-cmd-main --scenario main
node "$c\raw69.js" --port 25934 --user T69RETRO1
node "$c\raw69-zh.js" --port 25934 --user T71RETRO1
node "$c\raw73.js" --port 25934 --user T73RETRO1
node "$c\raw76.js" --port 25934
node "$c\raw81.js" --port 25934
node "$c\raw82.js" --port 25934
# raw91: env TASK91_PORT=25934 TASK91_RCON_PORT=25936 TASK91_RCON_PASS=<local one-shot> TASK91_OUT=<retro-results>
node "$c\raw91.js"
# 改 config + RCON reload（rcon 助手：impl-1194-fabric\rcon\Rcon.java）后：
#   chatReminderDisplay=chat -> node client\raw38-1194.js --expect chat
#   chatReminderIntervalSeconds=0 -> node retro-client\raw0-retro.js
#   authTimeoutSeconds=10 -> node client\command-e2e-1194-hello.js --scenario timeout
#   isolationMode=lockdown -> raw full / command / raw69 / raw38 / raw0 / ghost-retro（RCON stop 前）
# 测后恢复 void/title/10/60；RCON stop；python dbcheck-retro.py
```

测试插件/助手均位于 `impl-1194-fabric\`（`rcon\Rcon.java`、`dbcheck-retro.py`、`retro-client\*.js`、
`retro-results\*`、`retro-logs\*`、`logs\retro-*.out`、`refit\*`）；本地 RCON 口令/一次性账号只在 scratch，
不提交、不复用。

---

## 10. 证据清单（scratch，不入库）

- 构建/测试：`retro-build1.log`；`worktree\build\test-results\test\TEST-*.xml`（15 suites / 91 tests）；`test` 日志
  `retro-test1/2/3.log`；`refit\compare_packets.py`、`refit\cpe-bytecode.txt`、`refit\refmap-retrofit.json`
- 服务端：`retro-logs\retro-server1.out`（508 行）、`retro-server1.err`（空）、`server-retro\logs\latest.log`、
  `server-retro\logs\unilogin-audit.log`（73 行）、`server-retro\config\unilogin\config.json`、`unilogin.db`（86,016B）
- raw 结果：`retro-results\*.json`（23 个文件，含有效 19 个 + 2 次修正前 0-retro + timeout 首跑 + raw73 末次重跑）
  与 `retro-logs\*.log`；命令行输出 `logs\retro-*.out`、`logs\lock-*.out`
- 策略/字节码：`Fabric1194RetrofitSecurityTest`、`IsolationSecurityPolicyTest`、`I18nAuditApiTest`、`ReminderStyleTest`、
  `ConfigAndUtilTest`、`IsolationPolicyTest`、`Fabric1194AdaptationTest`
- 未验证项：见 §8（真实 1.19.4 客户端 GUI/视觉/输入冻结、跨加载器互连、online-mode/签名聊天、TrueUUID、非 SQLite
  后端、kill -9 崩服救援、多 locked 玩家互不可见、OP 全命令矩阵、全部 41 C2S 逐包注入）。
