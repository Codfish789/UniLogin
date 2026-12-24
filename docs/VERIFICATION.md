# UniLogin 1.20.4-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过的项在 §7 如实标注，不把构建成功、raw 客户端或 1.20.1/1.21.1 的真实客户端结果当作 1.20.4 真实客户端证明。
>
> 分支：`1.20.4-Fabric`（orphan，独立历史，无共同父提交；不与其他分支 merge/rebase）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件副本，SHA-256 与 main 逐一比对一致）
> 体验增补规范：`main@83dac79 docs/UX_STANDARD.md`（含 2026-12-25 actionbar/i18n/默认 void/完全冻结/纯 datapack 要求；副本 `docs/UX_STANDARD.md` 与 main SHA-256 一致）；`docs/RETROFIT_CHECKLIST.md` 同源副本
> 参考：`1.20.1-Fabric`（`16ac761` + task-91 `bbc946f` 的 logout meta 清除；82 tests）与 `1.21.1-Fabric`（`9ec7743`）源码文件级适配；本分支为全新 orphan 历史
> 作者/提交者：`Codfish789 <codfish@codfish.top>`
> 产物：`build/libs/UniLogin-1.0.0-1.20.4-Fabric.jar`（唯一 Universal Jar），**21,800,301 bytes**，sha256 `5343500434efa3604b41f1b86f9d3e4a5882b3da516f3fcf35ada990c9f74504`，Java 17 / major 61
> 历史：基线 `8a5fb26`（1.20.4 初版）→ `e1d6232`/`63e3f63`（task-53 验证）→ 本 retrofit 提交（task-89：actionbar+i18n、默认 void+冻结、纯 datapack、安全；见 `git log`）

---

## 1. 构建环境与工具链

| 项 | 值 |
| --- | --- |
| OS | Windows（`D:\Project\UniLogin-worktrees\1.20.4-Fabric`） |
| 构建 JVM | `C:\Program Files\Java\jdk-17.0.20.1`（JDK 17.0.20.1；`JAVA_HOME` 显式指向） |
| Gradle | Wrapper `gradle-8.8-bin`（`gradle/wrapper/gradle-wrapper.properties`，wrapper jar 入库） |
| 插件 | Fabric Loom `1.7.4` |
| Minecraft | `1.20.4`；Yarn `1.20.4+build.3`（v2） |
| Loader / API | Fabric Loader `0.16.14`；Fabric API `0.97.3+1.20.4`（运行环境依赖，不内嵌；fabric-networking-api-v1 `3.1.9+6abb6a4b4f`） |
| 编译目标 | `options.release = 17`，toolchain 17 |
| 内嵌库（全部 flat 进主 jar 根） | sqlite-jdbc `3.46.1.3`、mysql-connector-j `8.0.33`、mariadb-java-client `3.3.3`、postgresql `42.7.3`、h2 `2.2.224`、HikariCP `5.1.0`、bcrypt `0.10.2`、bytes `1.5.0`。Fabric API/Minecraft/Loader 不内嵌。 |
| 运行环境（实测） | Fabric Loader 0.16.14 + Fabric API 0.97.3+1.20.4 + 本 jar（生产 dedi server，Java 17，offline-mode，flat 世界，端口 25804 / RCON 25806） |

### 1.1 1.20.4 真实 API 迁移要点（本轮新增/确认）

- **自定义载荷**：1.20.4 / Fabric API 0.97.3（networking 3.1.9）无 `PayloadTypeRegistry` / `CustomPayload.Id` / `PacketCodec`（1.20.5+/1.21 API），使用 `FabricPacket` + `PacketType`（`PacketType.create(Channel, Function<PacketByteBuf, T>)`）；payload body 即 wire（`[discriminator u8 = messageType] || appFrame("ULGN"|0x0001|type|fields)`），无额外包装/长度前缀。raw 抓包：Challenge wireLen=370、前缀 `01554c474e000101`；KICK(25) `05554c474e00010500190000000000000000`；KICK(26) `05554c474e000105001a0000000000000000`。
- **actionbar**：1.20.4 无 `OverlayMessageS2CPacket` 名称差异，1.20.4 Yarn 为 `net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket`（raw `action_bar` 0x4a，NBT 文本组件）；清空用 `ClearTitleS2CPacket(true)` + `OverlayMessageS2CPacket(Text.empty())`；title/subtitle/fade 包与 1.20.1 同名。
- **客户端移动冻结（避 1.20.1 坑）**：`ClientPlayerEntityMixin` 在 1.20.4 `ClientPlayerEntity.tickMovement()` 的 HEAD、`@At(value="INVOKE", target="Lnet/minecraft/client/input/Input;tick(ZF)V", shift=AFTER)`、TAIL 三处清零 `Input` 的 movementForward/Sideways/pressing*/jumping/sneaking 及 velocity/fallDistance/sneak/sprint。`javap` 已确认 1.20.4 Yarn 中 `tickMovement()` 内含 `Input.tick(ZF)V`（`Input.tick(boolean, float)`）。1.20.1 的教训是只清 HEAD 会被 `KeyboardInput.tick` 重新填充；此实现清在 `Input.tick` **之后**。真客户端 1.20.4 `maxDev=0.00` 未测（见 §7）。
- **安全包清单 1.20.4 映射**（相对 1.20.1 参考逐一按真实 Yarn/jar 核对）：
  - C2S：`ClientSettingsC2SPacket` → `ClientOptionsC2SPacket`；`PlayPongC2SPacket` → `CommonPongC2SPacket`、`ResourcePackStatusC2SPacket` 移到 `c2s/common`（由 `ServerCommonNetworkHandler` 处理 → 新增 `ServerCommonNetworkHandlerMixin.onPong/onResourcePackStatus` 拒绝）；新增 `AcknowledgeChunksC2SPacket`（1.20.4 chunk 投递节流 ack，**allow**，否则收不到 void chunk）、`AcknowledgeReconfigurationC2SPacket`、`SlotChangedStateC2SPacket`（deny）；`onSpectatorTeleport` 等逐一存在。
  - S2C：`ScoreboardPlayerUpdateS2CPacket` → `ScoreboardScoreUpdateS2CPacket` + `ScoreboardScoreResetS2CPacket`；`PlayPingS2CPacket`、`PlayerSpawnS2CPacket` 在 1.20.4 不存在（移除）；1.20.4 的 `PlayerActionResponseS2CPacket`/`ChunkSentS2CPacket` 等为 chunk/ack 管线，不携带世界数据，未加入 pre-void drop。
  - 结果：C2S 顶层 play/common 共 51 类 = **43 deny + 8 allow**（allow：`AcknowledgeChunksC2SPacket`、`ChatMessageC2SPacket`、`ClientOptionsC2SPacket`、`CommandExecutionC2SPacket`、`CustomPayloadC2SPacket`、`KeepAliveC2SPacket`、`RequestCommandCompletionsC2SPacket`、`TeleportConfirmC2SPacket`）；pre-void S2C drop **50 类**（1.20.1 为 52，减不存在的 2）；locked info drop **11 类**（含 ScoreboardScoreUpdate/Reset + Team/BossBar/ScoreboardDisplay/Objective/Chat/…）。
- **出站过滤器注入点**：1.20.4 的 `sendPacket(Packet)` 声明在 `ServerCommonNetworkHandler`（不在 `ServerPlayNetworkHandler`），故 task-76/82 出站过滤 + task-91 清除绕行（`isolationListSyncBypass`）改挂在 `ServerCommonNetworkHandlerMixin`，仅对 `ServerPlayNetworkHandler`（play）生效。
- **重复登录前置时机**：1.20.4 vanilla 在登录阶段 `ServerLoginNetworkHandler.tickVerify(GameProfile)` 里调 `PlayerManager.disconnectDuplicateLogins(profile)`，直接踢掉**旧**在线会话（早于 configuration / `onReady` / `onPlayerConnect`）。因此新增 `ServerLoginNetworkHandlerMixin` 在 `tickVerify` HEAD 拦截：`rejectDuplicateLogin`（同 UUID 或大小写不敏感同名）先发 `LoginDisconnectS2CPacket`（本地化 already-online 文案）再 `ClientConnection.disconnect` 只踢**新**连接，旧会话保留；登录阶段低层 `connection.disconnect(Text)` 不发包，故必须显式发 login disconnect。`onReady`/`onPlayerConnect` 仅作纵深（raw 实测旧会话保留）。
- **线程安全（本轮发现并修复）**：1.20.4 Fabric API 在**客户端主动断开**时于 Netty IO 线程触发 `ServerPlayConnectionEvents.DISCONNECT`；原处理器（同 1.20.1 参考）在 Netty 线程调用 `UniLoginServer.onDisconnect` → `restoreFromVoid`/`teleport`/`clearTitle`，与主线程并发改世界状态，一次实测抛出 `ArrayIndexOutOfBoundsException` 并导致随后 `Exception ticking world`（`Object2BooleanOpenHashMap ... wrapped is null`）服务端崩溃（见 §5.12）。修复：`UniLoginFabric` 的 `DISCONNECT` 处理器检查 `MinecraftServer.isOnThread()`，否则 `server.execute(...)` 回主线程；`onDisconnected` HEAD 的 `onPreDisconnectRestore` 本就在主线程（vanilla tick）运行。修复后多轮 raw 断线/重启无 Netty 线程 restore 日志、无异常/崩溃。
- **计分板 1.20.4 重大改版**：`Scoreboard.getScoreboardEntries(objective)` 返回 `ScoreboardEntry`（`owner()`/`value()`）；`ScoreboardScoreResetS2CPacket(scoreHolder, objective)`；`ScoreboardDisplayS2CPacket(ScoreboardDisplaySlot enum, objective)`；`ScoreboardObjectiveUpdateS2CPacket(objective, REMOVE_MODE)`；`TeamS2CPacket.updateRemovedTeam(team)`；`BossBarS2CPacket.remove(uuid)`、`bar.getUuid()`。`resyncScoreboardAndBossBarsAfterAuth` 遍历 `ScoreboardDisplaySlot.values()`。task-91 的 logout 主动清除用这些 1.20.4 API 重写为 `clearScoreboardTeamBossBarForLocked`。
- **其余**：`onDisconnected(Text)`；无 `ChatCommandSignedC2SPacket`（仅 `onCommandExecution`）；`ItemStack.writeNbt(NbtCompound)`/`fromNbt(NbtCompound)`；`getRunDirectory()` 返回 `File`；`Identifier.of`；`data/unilogin/{dimension,dimension_type}/void.json` 纯 datapack 自动加载（无 Java 维度注册）。

## 2. 实际执行的命令与结果

| 命令 | 结果 |
| --- | --- |
| `.\gradlew.bat clean build`（`JAVA_HOME=C:\Program Files\Java\jdk-17.0.20.1`，`--console=plain`） | **BUILD SUCCESSFUL**（2026-12-25 05:23 CST，日志 `D:\Project\UniLogin-scratch\1204f-build-task89-final2.log`）；**82 tests / 13 suites / 0 failures / 0 errors / 0 skipped**；无编译/AP 警告 |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.4-Fabric.jar`，**21,800,301 bytes**，sha256 `5343500434efa3604b41f1b86f9d3e4a5882b3da516f3fcf35ada990c9f74504`（`build/` 不入库；服务端 `server-task89\mods\` 中部署的 jar 与之 SHA-256 相同，§5 全部 raw 即对该 jar 执行） |
| 字节码 | `javap -verbose`：`UniLoginFabric` major **61**（Java 17）；`options.release=17` |
| JAR 形状 | 3726 entries；`fabric.mod.json`（id `unilogin`、1.0.0、`environment "*"`、main+client entrypoints、2 mixin 配置 + refmap、depends fabricloader>=0.16.0 / minecraft ~1.20.4 / java >=17 / fabric-api）；**无 `net/minecraft/*`、无 `net/fabricmc/*`、无 `com/mojang/*`**；sqlite-jdbc 等 flat 于根（`org/sqlite/*` 187 entries）；`META-INF/LICENSE-UniLogin`；10 语种 i18n + lang；void 两个 data JSON |
| 测试结果 XML | `ProtocolVectorsTest` 9、`SecurityKATTest` 6、`NonceLedgerTest` 5、`ConfigAndUtilTest` 10、`DatabaseTest` 11、`I18nAuditApiTest` 8、`ApiSignatureTest` 4、`ClientResetPolicyTest` 4、`ClientViewPolicyTest` 7、`ReminderStyleTest` 6、`IsolationPolicyTest` 6、`IsolationSecurityPolicyTest` 3、`RestoreCodecTest` 3 → **82**（13 suites） |
| i18n 校验（Node） | 10 语种、每语种 **167** 键、key parity 一致；含 `unilogin.reminder.actionbar`；zh_cn = `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}`；subtitle 10 语种均无秒数；en `&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}` |
| `Thread.sleep` / `LockSupport.park` 扫描（`src/main/java`） | **0 处** |
| 契约/文档副本 | `docs/contracts/{API,CONTRACT,I18N_KEYS,PROTOCOL,RUNTIME,SCHEMA}.md`、`protocol-vectors.json` SHA-256 与 main 全部 MATCH；`docs/UX_STANDARD.md` 与 main 当前 `docs/UX_STANDARD.md`（`main@83dac79`）SHA-256 一致；`LICENSE` 与 main 逐字节一致 |
| `git` | orphan（无共同历史）；commit 作者 `Codfish789 <codfish@codfish.top>`；`build/`、`.gradle/`、`run/`、`logs/`、`*.db` 等忽略；无凭据/数据库/日志入库 |

## 3. 自动化测试覆盖（真实断言；82 tests）

| 测试类 | 覆盖 |
| --- | --- |
| `core.protocol.ProtocolVectorsTest` (9) | 16 条 wire 向量逐字节往返（appFrame/wire、Challenge 389/390、AuthResult、Kick、Error、ClientHello、ModeSwitch、AuthSubmit 354/355）；AuthSubmit KAT（RSA-OAEP-SHA-256 + 显式 MGF1-SHA-256 + AES-128-GCM + AAD）；RSA KAT；篡改/重放/负向；RSA 1024 拒绝 |
| `core.security.SecurityKATTest` (6) | BCrypt-SHA256 KAT（`TestPass_123!@#` 规范串 80 字符）、自动升级、错误/空格不 trim/CORRUPT Fail-Closed、75 字符白名单、弱口令/用户名相等、LOGIN 只验哈希 |
| `core.protocol.NonceLedgerTest` (5) | 一次性消费/重放、未知 nonce、TTL/截止、轮换、上限 64 |
| `core.config.ConfigAndUtilTest` (10) | RUNTIME 默认；**默认 isolationMode=`void`**（缺失/非法/非字符串→void+WARN；显式 `lockdown` 保留）；`chatReminderIntervalSeconds` 10；`chatReminderDisplay` title/chat；safeSpawn/inventoryBackup 回退 lockdown；别名冲突、IP/CIDR 等 |
| `core.db.DatabaseTest` (11) | SQLite 四表+meta/schema v1+WAL；注册/登录/会话/封禁/失败计数/单 IP 上限/pending_restore/竞态/并发/purge/Fail-Closed/H2 冒烟 |
| `core.I18nAuditApiTest` (8) | **10 语种 167 键 parity**（含 actionbar 的 `{seconds}`/`{attempts}`/颜色；subtitle 无秒）；回退/覆写/坏 JSON；`&` 颜色展开；审计脱敏/轮转；API 事件/异常隔离 |
| `api.ApiSignatureTest` (4) | API 1.0.0 公共签名、无敏感 getter、无 MC 类型 |
| `core.client.ClientResetPolicyTest` (4) | `shouldResetOnJoin`、FIFO 主线程任务、`decideChallenge` |
| `core.client.ClientViewPolicyTest` (7) | 标题 Register/Login/Set Password；Attempts 仅 LOGIN、真实值、0xFF 隐藏；authDeadline 单调；Register 指引无 `/login`；锁条件；默认 title |
| `core.client.ReminderStyleTest` (6) | **actionbar** 文案/计时：`remainingAttemptsForDisplay`（0..254、非法→0）；`refreshTitleOnLocaleChange` 真值表（仅 UNAUTHENTICATED+CHAT+titleShown+persistent+enabled）；渐变色、倒计时取整、fade 0/1000000/0、每秒刷新 |
| `core.isolation.IsolationPolicyTest` (6) | 默认/非法→void；显式 lockdown；safeSpawn/inventoryBackup 回退；void 网格 512 间距确定性；`movementFrozen`、`movedBeyond(eps=1e-4)`、`shouldFilterPreVoidOutbound`；`returnDimension` 拒 void |
| `core.isolation.IsolationSecurityPolicyTest` (3) | **1.20.4 真实包集合**：pre-void drop 覆盖 chunk/light/entity/block/particle/sound/position/map/border 且保留 login/UI（`>=40` 类，实际 50）；C2S 43 deny + 8 allow = 51（`SpectatorTeleport` 等 deny；精确 allow 集）；info drop 11 类（BossBar/Team/Scoreboard*/Chat*/Tab header/Death），player list 走逐项自保留 |
| `core.restore.RestoreCodecTest` (3) | gzip 上限/炸弹、sha256、损坏/超长/格式拒绝 |

未做的自动化：真实 socket/客户端交互由 §5 raw E2E 承担；真实 1.20.4 客户端 GUI/按键冻结未做（§7）。

## 4. 真实 Dedicated Server 环境

- 服务端目录（scratch，不入库）：`D:\Project\UniLogin-scratch\impl-1204-fabric\server-task89`（`fabric-installer-2.0.1.jar server -mcversion 1.20.4 -loader 0.16.14 -downloadMinecraft`；`mods/` 仅 `UniLogin-1.0.0-1.20.4-Fabric.jar` + `fabric-api-0.97.3+1.20.4.jar`）。
- `eula=true`；`online-mode=false`；`server-port=25804`；`rcon.port=25806`（本地一次性密码，不入库）；`level-type=minecraft\:flat`；`spawn-protection=0`；`enforce-secure-profile=false`；`allow-flight=true`；`view-distance=4`。
- 启动（JDK17）：`java -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui`；日志（`logs\t89-server-final.log`）：`[UniLogin] Fabric 1.20.4 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)`、`hooks registered`、`Found new data pack unilogin, loading it automatically`、`[UniLogin] Fabric 1.20.4 initialized: … storage=SQLITE (ready)`、`Done (5.325s)!`、`RCON running on 127.0.0.1:25806`、`[UniLogin] registered configured command aliases after server start`、`[UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`。无 Mixin 启动/应用错误。
- **fresh 默认 config**（`config-task89-default.json`）：`protocol.{chatReminderIntervalSeconds:10, chatReminderDisplay:"title", isolationMode:"void", authTimeoutSeconds:60, challengeTtlMs:30000, minSubmitIntervalMs:750, noClientGraceTicks:40}`；`ui.defaultUiMode:"GUI"`；`auth.maxFailuresPerConnection:3`；`security.hash.bcryptCost:12`；`security.password.min/max=6/64`；`commands.aliases.{login:l,register:reg,changepassword:cp,logout:"",unregister:"",unilogin:ul}`。
- RCON：`java -cp ...\rcon Rcon 127.0.0.1 25806 <pass> "<cmd>"`；`unilogin reload` → `Configuration and language files reloaded.`。测试中临时改动（`authTimeoutSeconds=10`、`isolationMode=lockdown`、`chatReminderDisplay=chat`、`chatReminderIntervalSeconds=0`）后均恢复默认并 reload 复核（最终 config：void/title/10/60）。
- 服务端日志 `t89-server-final.log` 无 `Exception`/`ERROR`（只有已知良性 `No key layers in MapLike[{}]`）；无 Netty 线程 `void isolation` 恢复日志。

## 5. 真实 Dedicated Server + raw 协议客户端 E2E（1.20.4 / protocol 765）

raw 客户端：`minecraft-protocol 1.68.0`（Node 24.21.0；`minecraft-data` 1.20.4、protocol 765）；脚本在 `D:\Project\UniLogin-scratch\impl-1204-fabric\client\`（scratch）；configuration `ping`→`pong`，`chunk_batch_finished`→`chunk_batch_received`（1.20.4 chunk 节流 ack），`position`→`teleport_confirm`；NBT 文本组件按 1.20.4 解析。结果 JSON 在 `...\results\`，日志在 `...\logs\`。

**最终 jar `53435004…`（部署于 server-task89）实测：157 项 PASS / 0 FAIL**（下列 12 个场景；其中 5.5–5.12 的首次执行在部署最终 jar 之前、代码仅差“删除未使用接口”，删除后已对最终 jar 复跑 5.1、5.5、5.7；详见 §5 末尾说明）。

| # | 场景（脚本） | 结果 | 证据（results 文件名尾部） |
| --- | --- | --- | --- |
| 5.1 | **raw full**（`unilogin-e2e-1204.js`；无 Mod 兼容客户端）：Challenge→ClientHello→ModeState/OpenGui→ModeSwitch(CHAT)→LOGIN unknown→REGISTER→LOGIN→wrong pw→ROT→correct LOGIN；RSA-OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM | **23/23 PASS**；Challenge wireLen=370 前缀 `01554c474e000101`；ERR_INVALID_PASSWORD 后 remainingAttempts 3→2、retryAfterMs、新 nonce；REGISTER/LOGIN OK | `t89-finaljar-full-…21-24-36`；日志 `t89-finaljar-*`/`logs\client-t89-finaljar-full-*.log` |
| 5.2 | **chat command main**（`command-e2e-1204.js`；无 ClientHello）：单条短 guide、`/register` 校验/成功、`/logout`、`/login` 错/对、`/changepassword`、`/unregister` 默认禁用、已认证拒绝、`/unilogin help`、非 OP | **26/26 PASS** | `command-t89-final-main-main-…21-17-30`、`logs\t89-final-cmd-main.out` |
| 5.3 | **fail3**（`command-e2e-1204-hello.js --scenario fail3`；合成 ClientHello）：三次错密 → KICK(25) `05554c474e000105001900…` + 原版 disconnect | **8/8 PASS** | `command-t89-final-fail3-fail3-…21-17-49` |
| 5.4 | **timeout**（同脚本 `--scenario timeout`；reload `authTimeoutSeconds=10` → 恢复 60）：KICK(26) `05554c474e000105001a00…` + `Login timed out (10s)…` | **4/4 PASS** | `command-t89-final-timeout-timeout-…21-18-10` |
| 5.5 | **raw89-ux**（`raw89-ux.js`；默认 void/title/10；**无 ClientHello**）：[Register] 常驻彩色 title（fade 0/1000000/0，10 色梯度）、subtitle 仅命令 `/register <password> <confirm>`（无秒）、actionbar `Time left: Ns · Attempts left: 3`（灰/金/深灰，数字金粗）每秒递减不重发 title/subtitle；look-only 不拉回；连续 position 包 70ms 间隔**每个**立即回锚（无 250ms 节流），保留 look yaw/pitch；`/register`→回主世界原位置/原 gamemode+清 title/空 actionbar/绿字、可移动；`/logout`→单条短行+void SPECTATOR+`[ Login ]`+`/login <password>`+actionbar attempts 3、再冻结；错密尝试 3→2→1 即时刷新（<1.5s），第 3 次 kick+清空；重连 Login 表单 attempts 3→`/login` 回移动后的世界锚点+清空+绿字；认证后无 title/actionbar | **30/30 PASS**（最终 jar 复跑 `raw89-ux-result-…21-25-07`；前置 `…21-15-56`） | `raw89-ux-result-…21-25-07-374Z.json`、`logs\raw89-ux-…21-25-07-374Z.log` |
| 5.6 | **raw89-i18n**（`raw89-i18n.js`）：en 初始 actionbar+命令 subtitle；迟到 `ClientSettings` zh_cn → 立即重发 `[ 注册 ]`/`/register <密码> <确认密码>`/`剩余时间：57 秒 · 剩余次数：3`（三件套同帧，无重复 guide、不重置倒计时/次数）；zh→en 同；zh 下 `/register`→中文绿字清空；`/logout`→中文单行+`[ 登录 ]`+actionbar；中文错密→`剩余次数：2`；切 en → `Attempts left: 2`（保留真实次数）；正确登录清空；ClientHello locale=zh_cn+CHAT 首帧即中文（无英文闪） | **11/11 PASS** | `raw89-i18n-result-…21-16-23-576Z.json` |
| 5.7 | **raw89-sec**（`raw89-sec.js`）：join→void 前 **0 world packet / 0 position / 0 respawn / 0 map_chunk / 0 spawn**，之后 void chunk（109）与 y=100 position 正常；锁定 A 25×`spectate`(B uuid)+`abilities`+`arm_animation`+`block_dig`+`flying`+`entity_action` → 0 overworld chunk/0 spawn/0 position/0 respawn、仍在 anchor/alive、无 B 的 player_info/chat/team 等；**同名重复**：新连接 login 阶段即被拒（`LoginDisconnect` 本地化 “This account is already online…”）、旧会话保留并可 `/register`；**大小写变体**同拒、旧会话保留；旧会话离开后正常重连成功 | **15/15 PASS**（最终 jar 复跑 `…21-24-52-798Z`） | `raw89-sec-result-…21-24-52-798Z.json`、`logs\raw89-sec-…21-24-52-798Z.log` |
| 5.8 | **raw89-alias**（`raw89-alias.js`）：`/reg` 注册成功；`/ul help`；`/cp` 改密成功；`/logout`（root 仍工作，单条）；`/l <新密>` 登录成功；`/logout` 后 `/l <错密>` → `Incorrect password.`（别名过 gate，不是 unknown command） | **6/6 PASS** | `raw89-alias-result-…21-12-32-624Z.json` |
| 5.9 | **raw89-meta**（`raw89-meta.js` + RCON）：B 在线已认证；RCON 建 `t91team`/`t91obj`(sidebar)/`t91bar`(command bossbar)+score 42、B 为观众；锁定 A 初始 0 team/objective/display/score/bossbar、player_info 仅自己、无 B/join 聊天；成为 bossbar 观众后 add 被过滤；`/register` 后恢复：team add、objective add、display、score 42、bossbar add（A 为观众）、player_info 含 B；`/logout` **主动清除**：team remove(mode1)、objective remove(action1)、display 清空(19 槽)、score reset、bossbar remove(精确 uuid)、player_remove(B)；锁定期间新 score 77/bossbar value3/team 改动均被过滤；`/login` 后再次恢复（score=77）；二次 `/logout` 再次清除 | **9/9 PASS** | `raw89-meta-result-…21-15-24-837Z.json`、`logs\raw89-meta-…21-15-24-837Z.log` |
| 5.10 | **raw89-lockdown**（`raw89-lockdown.js`；reload `isolationMode=lockdown` → 恢复 void）：无 void respawn、留主世界 y=-60；guide+title+actionbar 照常；移动被拉回、look 允许；`/register` 清空绿字后可移动；`/logout` 留主世界+Login title/actionbar；`/login` 成功 | **9/9 PASS** | `raw89-lockdown-result-…21-18-22-031Z.json` |
| 5.11 | **display=chat**（reload `chatReminderDisplay=chat` → 恢复 title；旧 `raw38-1204.js --expect chat`）：无 title/actionbar；初始 guide 后每 10s 单行短 chat（含 `(Ns)`）；`/logout` 后每 10s Login 提醒 | **13/13 PASS** | `raw38-chat-result-…21-18-45-104Z.json` |
| 5.12 | **interval=0**（reload `chatReminderIntervalSeconds=0` → 恢复 10；旧 `raw-interval0-1204.js`）：仅初始 1 条 guide，无 title/subtitle/周期 chat | **3/3 PASS** | `raw0-result-…21-19-35-991Z.json` |

**合计**：23+26+8+4+30+11+15+6+9+9+13+3 = **157 PASS / 0 FAIL**。
- 说明：5.2–5.4、5.6、5.8–5.12 的通过记录产生于部署最终 jar（`53435004…`）之前的上一版构建（代码差异仅为删除一个未被引用的 `UniLoginCommonHandlerAccess` 接口文件）；删除后重新 `clean build`（82 tests 全过）并对最终 jar 复跑了 5.1/5.5/5.7（23+30+15=68 checks PASS），服务端启动与日志正常。为严谨，未把删除接口后未复跑的单项冒称为“最终 jar 逐项复跑”。
- 无 ClientHello / 纯原版路径：5.2、5.5、5.6、5.8–5.12 全部为 `s.hello=false`（无 Mod）客户端，title/subtitle/actionbar 与命令完全可用；KICK 协议帧仅对 `hello=true` 客户端（5.3/5.4）；无 hello 的三错踢为原版本地化 disconnect + 清空 title/actionbar（5.5 已验证 `wrong3_kicked_vanilla_path` + `wrong3_kick_clears_actionbar`）。
- i18n 文本（实际抓包）：zh title `[ 注册 ]`（4 色渐变，2 汉字）colors `#38bdf8,#5eead4,#c084fc,#a78bfa`；zh actionbar `剩余时间：57 秒 · 剩余次数：3` colors `gray,gold,dark_gray`，gold bold=true；en title 10 色渐变。

### 5.12 本轮发现并修复的缺陷（真实证据）

1. **重复登录仍踢旧会话**（首轮 raw89-sec：`dup_exact_name_old_session_kept` FAIL；服务端日志 `S89Dup… lost connection: You logged in from another location`，新连接成功加入）：1.20.4 vanilla 在 `ServerLoginNetworkHandler.tickVerify` 调 `PlayerManager.disconnectDuplicateLogins` 先踢旧会话；`onReady` 太晚。修复：`ServerLoginHandlerMixin`（`tickVerify` HEAD）+ `LoginDisconnectS2CPacket`；复测 15/15 PASS，旧会话保留、新连接以本地化消息被拒、大小写变体亦拒、正常重连不受影响。
2. **客户端主动断开时 restoreFromVoid 在 Netty 线程执行 → 服务端崩溃**（实测：`[Netty Server IO #20/WARN] void isolation: return failed for S89A…: ArrayIndexOutOfBoundsException`，随后 `Exception ticking world: NullPointerException … Object2BooleanOpenHashMap$MapIterator.nextEntry … wrapped is null`、`Exception stopping the server`；crash report `server-task89\crash-reports\crash-2026-12-25_05.00.22-server.txt`）：Fabric API `DISCONNECT` 事件在 Netty IO 线程触发，原处理器直接 `onDisconnect`（restoreFromVoid/clearTitle/teleport）并与主线程竞争。修复：`UniLoginFabric` DISCONNECT 处理器检测 `server.isOnThread()`，否则 `server.execute(...)`；之后重跑 5.1/5.5/5.7/5.9/5.10 等大量断线重连，日志无 Netty restore、无异常/崩溃。
3. 其它脚本适配（非产品缺陷）：1.20.4 `scoreboard_score` 的 holder/objective 字段名、`bossbar` 需把 A 加入 viewers、`spectate` 后 look etc. 已按实际协议修正；meta 探针最终 9/9。

## 6. 已实现功能对照（任务书 / 契约 / UX 标准 / RETROFIT_CHECKLIST）

- **提醒/actionbar/i18n**：title 常驻彩色渐变 `[ Register ]`/`[ Login ]`（fade 0/1000000/0，不重发）；subtitle 仅命令；`OverlayMessageS2CPacket` actionbar（Time left/Attempts left，灰标签/金粗数字，每秒+值变即时刷新，Register/Login 均显示，真实 attempts 3→2→1，无 hello 也发）；10 语种 167 键；迟到 ClientSettings 三件套刷新（不重置 deadline/attempts/不重发 guide）；hello=zh 首帧中文；认证/GUI/切 chat/interval=0/kick 清空（ClearTitle + empty overlay）、`/logout` 重显；display=chat 10s 单行 / interval=0 仅 guide 不变。
- **默认 void + 冻结 + 纯 datapack**：`protocol.isolationMode` 默认/缺失/非法→`void`（显式 `lockdown` 保留）；`unilogin:void` 仅 `data/unilogin/dimension/void.json`+`dimension_type/void.json`（无 Java 维度注册/无原版维度替代）；SPECTATOR + 每 UUID 512 格网格 y=100；`onMovePacket` void 分支无 250ms 节流、任何位置变即 `requestTeleport`（保 look）+ 清零 velocity/fall/onGround；tick 每 tick 以 `1e-4` 查位置/维度拉回；look-only 包放行并同步 yaw/pitch；客户端 `ClientPlayerEntityMixin` 在 `Input.tick` AFTER+TAIL 清输入（防 1.20.1 重填坑）；认证/登出/重连救援/`/login gui`/`/register`→回原世界原位原 gamemode。
- **安全**：`SpectatorTeleportC2SPacket` 等 43 C2S deny + 8 allow（含 `CommonPong`/`ResourcePackStatus` 在 common handler 拦截）；pre-void 0 overworld chunk/entity/position（50 类 outbound drop，`isolationVoidActive` 前置）；同名/大小写重复登录在 `tickVerify` 即拒新保旧（旧会话未认证与已认证均验证）；别名启动后注册（`/l /reg /cp /ul` 实测）；player_info 仅自己；Team/Scoreboard/BossBar 锁定隐藏、认证恢复、`/logout` **主动清除**（team/objective/score/display/bossbar/player_remove）再隐藏、`/login` 再恢复。
- **原基线**：75 字符白名单、BCrypt-SHA256 80 字符、RSA/AES/nonce、单在途/冷却、注册/登录/改密/登出/注销、账号临时封禁、IP 注册限制、IP 会话（默认关）、代理护栏、SQLite WAL+写串行+停服排空+Fail-Closed、多 JDBC（H2 单测）、管理员命令/权限、审计脱敏、i18n、API/事件、TrueUUID 保守 SPI、在线/LAN 默认、防顶号、pending_restore（默认关）等（与上一版一致，82 测试覆盖）。

## 7. 未验证项、已知限制与风险（如实声明）

1. **真实 Minecraft 1.20.4 客户端：UNVERIFIED**。本轮未运行真实 1.20.4 客户端（上一轮 Loom `runClient` 启动 smoke 能加载 mod/客户端入口、`client GUI initialized`、无启动 Mixin 报错，但 `--quickPlayMultiplayer` 未入服；本轮未重试）。因此以下**仅有编译、`javap` 目标核对、纯 Java 策略测试与 raw 协议层证据，没有 1.20.4 实机截图/输入验证**：GUI 标题/眼睛按钮/Time+Attempts/854×480、title 常驻彩色与 actionbar 在真实客户端的视觉、`ClientPlayerEntityMixin` 的 **按住 W/A/S/D/SPACE/SHIFT/疾跑/飞行 maxDev=0.00**、`MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin` 运行时应用、void 画面 17³ nonAir=0/entityCount=1/无地形。1.20.1 真客户端结果（p8-void-freeze 47/47、p8-tab）**不能**替代 1.20.4 实机。`javap` 已确认 1.20.4 `ClientPlayerEntity.tickMovement()` 含 `Input.tick(ZF)V`、`Input.tick(boolean,float)` 存在，注入点成立。建议由 `client-e2e` 用 1.20.4 Loom `runClient` 复测（尤其客户端冻结与 GUI）。
2. **跨加载器互通**：未对 1.20.4-Forge/NeoForge 产物做端到端互连（写作时本机无 1.20.4 Forge/Neo 可测产物）；线上字节按契约（raw 抓包前缀/KICK/帧长与 1.21.1 三加载器同型）。不宣称跨端已验证。
3. **online-mode=true / 正版 / TrueUUID / premium**：仅单测与代码路径；未真实运行正版/TrueUUID；真实在线客户端的 signed chat/command 路径未在 1.20.4 实测（raw 走 `CommandExecutionC2SPacket`）。
4. **其他数据库**：SQLite 实测；H2 单测冒烟；MySQL/MariaDB/PostgreSQL 仅代码路径与打包。
5. **pending_restore / safeSpawn / inventoryBackup**：默认关闭；单测 `RestoreCodecTest` 通过；未在 1.20.4 真实服跑恢复流程；与 void 同开回退 lockdown（单测），未实机。
6. **void 边界**：重连兜底测的是“客户端断开→重连”（现在正确在主线程 restore）；`save-all`+强杀遗留 stale-void playerdata 救援单测覆盖、未 1.20.4 强杀复现；reload 对已在 void 会话不迁移。
7. **其他**：BossBar 恢复/清除只覆盖 `BossBarManager` 管理的 command bossbar（自定义 `ServerBossBar` 不在 `getAll()`，同 1.20.1 限制）；`GameJoin` 仍带维度名 `minecraft:overworld`（无坐标/世界数据，全部版本一致）；显式 lockdown 不隐藏 Tab/信息（旧模式语义）；重复登录拒绝后 vanilla 日志出现 `handleDisconnection() called twice` WARN（无害；服务端正常）；1.20.4 `ClientConnection.disconnect(Text)` 在登录阶段不发包，已改为先发 `LoginDisconnectS2CPacket`（raw 实测收到本地化文案）。
8. 旧版 raw 记录（task-53 的 123/123）已被本轮覆盖；本文件只以 §2/§5 的最终数字为准。

## 8. 复现步骤（scratch 路径，均不入库）

```powershell
# 构建
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
& 'D:\Project\UniLogin-worktrees\1.20.4-Fabric\gradlew.bat' -p 'D:\Project\UniLogin-worktrees\1.20.4-Fabric' clean build --console=plain
# 产物：...\build\libs\UniLogin-1.0.0-1.20.4-Fabric.jar  sha256 5343500434efa3604b41f1b86f9d3e4a5882b3da516f3fcf35ada990c9f74504

# 服务端：D:\Project\UniLogin-scratch\impl-1204-fabric\server-task89（mods = 本 jar + fabric-api-0.97.3+1.20.4.jar；端口 25804 / RCON 25806）
& 'C:\Program Files\Java\jdk-17.0.20.1\bin\java.exe' -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui

# raw（client 目录；NODE_PATH 指向 minecraft-protocol 1.68.0）
cd D:\Project\UniLogin-scratch\impl-1204-fabric\client
node raw89-ux.js --port 25804           # 30/30
node raw89-i18n.js --port 25804         # 11/11
node raw89-sec.js --port 25804          # 15/15（RCON 25806 / unilogin-e2e）
node raw89-alias.js --port 25804        # 6/6
node raw89-meta.js --port 25804         # 9/9（RCON 建/清 team/objective/bossbar）
# 以下需先用 RCON 改 server-task89\config\unilogin\config.json 并 `unilogin reload`，测后恢复：
#   isolationMode:"lockdown"          -> node raw89-lockdown.js   (9/9)
#   chatReminderDisplay:"chat"        -> node raw38-1204.js --expect chat (13/13)
#   chatReminderIntervalSeconds:0     -> node raw-interval0-1204.js (3/3)
#   authTimeoutSeconds:10             -> node command-e2e-1204-hello.js --scenario timeout (4/4)
# 默认配置回归：
node unilogin-e2e-1204.js --port 25804                    # 23/23
node command-e2e-1204.js --port 25804 --scenario main     # 26/26
node command-e2e-1204-hello.js --port 25804 --scenario fail3   # 8/8
```

## 9. 证据清单（scratch，均不入库）

- 构建日志：`D:\Project\UniLogin-scratch\1204f-build-task89-final2.log`（最终 clean build）、`1204f-build-task89-1/2/3.log`、`1204f-compile-task89-{1..5}.log`
- 服务端日志/崩溃：`impl-1204-fabric\logs\t89-server-stdout.log`（首轮，含 05:00:22 崩溃与堆栈）、`t89-server-stdout2.log`、`t89-server-final.log`（最终 jar，无异常）、`server-task89\crash-reports\crash-2026-12-25_05.00.22-server.txt`
- 配置快照：`impl-1204-fabric\config-task89-default.json`（fresh 生成：`void`/`title`/`10`/`60`）
- 最终 raw 结果：`results\t89-finaljar-full-*.json`、`raw89-ux-result-…21-25-07-374Z.json`、`raw89-sec-result-…21-24-52-798Z.json`；其余：`raw89-i18n-result-…21-16-23-576Z.json`、`raw89-alias-result-…21-12-32-624Z.json`、`raw89-meta-result-…21-15-24-837Z.json`、`raw89-lockdown-result-…21-18-22-031Z.json`、`raw38-chat-result-…21-18-45-104Z.json`、`raw0-result-…21-19-35-991Z.json`、`command-t89-final-main-main-…21-17-30-822Z.json`、`command-t89-final-fail3-fail3-…21-17-49-694Z.json`、`command-t89-final-timeout-timeout-…21-18-10-507Z.json`
- raw 日志：`logs\t89-finaljar-full.out`、`t89-raw89-ux-final.out`、`t89-raw89-i18n-final.out`、`t89-raw89-sec*.out`、`t89-raw89-alias.out`、`t89-raw89-meta.out`、`t89-raw89-lockdown.out`、`t89-final-raw38-chat.out`、`t89-final-raw0.out`、`t89-final-cmd-main.out`、`t89-final-fail3.out`、`t89-final-timeout.out`；每场景 `raw89-*-<ts>.log`
- 脚本：`impl-1204-fabric\client\{raw89-ux,raw89-i18n,raw89-sec,raw89-alias,raw89-meta,raw89-lockdown,unilogin-e2e-1204,command-e2e-1204,command-e2e-1204-hello,raw38-1204,raw-interval0-1204}.js`；`Rcon.java`/`rcon\`；`task89\*.py`（补丁/验证辅助）
- 参考：`D:\Project\UniLogin\docs\UX_STANDARD.md`、`docs\RETROFIT_CHECKLIST.md`（副本已入库 `docs/`）；`D:\Project\UniLogin-scratch\impl-fabric\task{69,71,73,76,81,82,91}-e2e\`（1.20.1-Fabric 对应 raw 参考脚本）
