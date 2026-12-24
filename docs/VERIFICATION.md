# UniLogin 1.17.1-Fabric 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过项在 §8 如实标注。本分支为独立 orphan
> `1.17.1-Fabric`，契约基线 `main@406c08b129661d6e4a100897a3e172309221819c`；UX 以 `docs/UX_STANDARD.md`
> 及用户/lead 2026-12-25 最新口径（actionbar 每秒倒计时/次数、10 语种、迟到 ClientSettings 全量刷新、
> **默认 `void` + 完全移动冻结**、void 仅为数据包维度、**task-80 安全加固：SpectatorTeleport/C2S
> allowlist + join→void 出站过滤**）为准。所有 raw 测试账号/口令均为一次性测试数据，仅存在于 scratch。

## 0. 结论摘要

| 项 | 结果 |
| --- | --- |
| 构建 | `./gradlew clean build --offline --no-daemon --console=plain`（JDK 17.0.20.1）**BUILD SUCCESSFUL**；`8 actionable tasks: 8 executed`（`sec-build3.log`，security 修复后最终 clean build） |
| 产物 | `build/libs/UniLogin-1.0.0-1.17.1-Fabric.jar` 唯一 jar，**21,792,296 bytes**，sha256 `3f8a84c76facaff38054f62b2adb8d3596c91f8067d86c3021db301083e80e68`；真实服务端实测使用**同一 sha** 的 jar |
| 字节码 | Java 17 / **major 61**（`UniLoginFabric.class`、`KeyboardInputMixin.class`、`IsolationPolicy.class` 等 `javap -verbose` 实测）；不 shade MC / Fabric API / Loader（`net/minecraft/*`、`net/fabricmc/fabric/*`、`net/fabricmc/loader/*` 类均为 0），`META-INF/jars` 嵌套 jar 为 0（运行库扁平并入主 jar） |
| 自动化测试 | **91 tests / 14 suites / 0 failures / 0 errors / 0 skipped**（`build/test-results/test/TEST-*.xml`；新增 `IsolationSecurityPolicyTest` 2 项、`IsolationPolicyTest` pre-void gating 1 项、`Fabric1171AdaptationTest` 安全覆盖 1 项） |
| 真实 Dedicated Server | Fabric Loader 0.16.14 + Fabric API 0.46.1+1.17（Modrinth 正式 fat jar，mod id `fabric`）+ MC 1.17.1；`Done (9.527s)!`、SQLite ready、`unilogin:void` 从数据包加载并保存；`server1.out` 535 行、**0 ERROR/Exception**，`server1.err` 0 B；优雅停服 exit |
| raw 协议 E2E（最终加固 jar） | **8 个场景 165/165 检查 PASS**：安全探针 26、full 23、command main 26、fail3 8、timeout 4、title/actionbar/locale 32、void 默认冻结/回传/登出/次数 29、chat/0/lockdown/ghost 17 |
| **task-80 P0（SpectatorTeleport/C2S）** | 1.17.1 全部 45 个 C2S handler 包纳入：`LOCKED_C2S_ALLOW` 6 + `LOCKED_C2S_DENY` 39；`onSpectatorTeleport`、`onPlayerAbilities` 等 20 个此前无守卫的 handler 全部 HEAD 取消。raw：对 overworld 目标单发 + 30 连发 `spectate` → **0 new chunk / 0 spawn_entity / 0 respawn / 0 position / 0 camera**，RCON 3 次采样仍在 void 固定点 SPECTATOR(3)；abilities/NBT 查询/arm swing/close/advancement/recipe/resource-pack/pong 电池 0 响应、0 状态变化 |
| **task-80 P1（join→void 窗口）** | `sendPacket` 漏斗注入出站过滤（54 类 S2C）。新玩家与已注册玩家 rejoin 实测：void respawn 前 **0 map_chunk / 0 update_light / 0 spawn_entity / 0 clientbound position / 0 view-center**（join→void 312ms / 265ms），进入 void 后正常收到 81 个 void chunk、0 实体、仅 void 坐标；`/register`、`/login` 回主世界后 overworld chunk 重新下发（121 个）|
| 默认隔离 | fresh config `protocol.isolationMode="void"`；未认证玩家被送入数据包维度 `unilogin:void`（SPECTATOR），移动被即时纠正（无 250ms 节流），可看视角、不可离开/交互；认证后回原世界/原 gamemode 可动；`/logout` 重进 void 固定点 |
| chat `/login` 第 3 次错密 | **KICK(25) 帧 `05554c474e00010500190000000000000000` + 原版 disconnect `Too many failed password attempts. Connection closed.`**（fail3 8/8；actionbar 实测 Attempts 3→2→1） |
| 数据库/审计/脱敏 | SQLite WAL、停服后仅 `unilogin.db`（86,016 B）；21 个一次性账号、全部 `$unilogin$bcrypt-sha256$12$…` 80 字符、`uuid=NULL`、`failed_attempts=3` 命中错密账号；审计 73 行合法 JSON（REGISTER 21 / LOGOUT 16 / PASSWORD_CHANGE 3 / ADMIN_CMD 33，无 LOGIN、无敏感键）；19 个运行目录/输出文件扫描测试口令明文 **0 命中** |
| 真实 1.17.1 客户端 GUI/视觉/本地移动锁 | **UNVERIFIED**（无真实 1.17.1 客户端运行；仅编译、refmap 目标解析、`Fabric1171AdaptationTest` 与纯 JVM 策略测试；raw 为协议级客户端，见 §8） |

---

## 1. 构建环境、工具链与产物

| 项 | 值 |
| --- | --- |
| 构建 JVM | `C:\Program Files\Java\jdk-17.0.20.1`（JDK 17.0.20.1，`JAVA_HOME` 显式指向） |
| Gradle | wrapper `gradle-8.8-bin`（`gradlew`/`gradlew.bat`/`gradle/wrapper/*` 入库） |
| Minecraft / 映射 | `1.17.1` / Yarn `1.17.1+build.65`（v2，protocol 756） |
| Loader / Fabric API | Fabric Loader `0.16.14`；Fabric API `0.46.1+1.17`（umbrella mod id 在 1.17.1 为 **`fabric`**，`fabric.mod.json` 依赖 `"fabric": "*"`；服务端实测安装 Modrinth 正式 fat jar `fabric-api-0.46.1+1.17.jar` 1,207,739B，内含 46 个嵌套模块） |
| Loom / Java | Fabric Loom `1.7.4`，`options.release = 17`，toolchain 17 |
| 网络说明 | 首次依赖解析时 `maven.fabricmc.net` 直连超时，临时经本机代理 `127.0.0.1:7897` 下载（仅本机临时设置，**未提交**；`gradle.properties` 无 `systemProp.*`）；最终 clean build 使用 `--offline`（依赖已缓存）完成，`Fabric1171AdaptationTest.gradlePropertiesPin1171FabricToolchain` 守护不提交本地代理/系统属性 |
| 最终命令 | `$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; .\gradlew.bat -p D:\Project\UniLogin-worktrees\1.17.1-Fabric clean build --offline --no-daemon --console=plain` → `BUILD SUCCESSFUL in 1m 1s`（`sec-build3.log`；此前 task-67 最终 `final-build2.log` 49s） |
| 产物 | `D:\Project\UniLogin-worktrees\1.17.1-Fabric\build\libs\UniLogin-1.0.0-1.17.1-Fabric.jar`（`build/libs` 内唯一文件）；大小 **21,792,296**；sha256 `3f8a84c76facaff38054f62b2adb8d3596c91f8067d86c3021db301083e80e68`；与服务端运行过的 `server\mods\UniLogin-1.0.0-1.17.1-Fabric.jar` sha 一致 |
| jar 条目 | 共 3726 项（新增安全策略/过滤类）；含 `fabric.mod.json`（`minecraft ~1.17.1`、`java >=17`、`fabricloader >=0.15.0`、`fabric *`、`jars: []`）、`unilogin.mixins.json`、`unilogin.client.mixins.json`、`UniLogin-1.0.0-1.17.1-Fabric-refmap.json`（含 `sendPacket`/`onSpectatorTeleport` 等全部安全注入映射）、`data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`、`META-INF/LICENSE-UniLogin`；`net/minecraft/*`=0、`net/fabricmc/fabric/*`=0、`net/fabricmc/loader/*`=0、`META-INF/jars/*.jar`=0 |
| Git | 分支 `1.17.1-Fabric`（orphan；根 `fc8fa6f`），作者/提交者 `Codfish789 <codfish@codfish.top>`，推送 `origin/1.17.1-Fabric`；`build/`、`.gradle/`、`run/`、`logs/`、DB、config 均被 `.gitignore` 排除 |

## 2. 自动化测试（91 / 14 suites，全过）

`./gradlew test` 由 `clean build` 执行；JUnit XML 位于 `build/test-results/test/TEST-*.xml`。

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `api.ApiSignatureTest` | 4 | 公共 API 方法集与契约一致 |
| `core.I18nAuditApiTest` | 8 | 10 语种 ×167 键 parity；`unilogin.reminder.actionbar` 10 语种本地化（`{seconds}`/`{attempts}` 金色加粗、标签灰、`&8·`、非英文语种无硬编码英文标签）；en_us 与 zh_cn 实际文案（`Time left: 49s`、`Attempts left: 2`；`剩余时间：N 秒 · 剩余次数：N`）；subtitle 仅命令、无占位符/倒计时/次数/`Use `；审计脱敏与事件枚举 |
| `core.client.ReminderStyleTest` | 6 | 常驻 title 策略、渐变、倒计时取整/边界、`remainingAttemptsForDisplay`（3/2/1/0/254，0xFF/255/-1→0）、迟到 locale 刷新策略（仅未认证 CHAT + 已显示 title + title 模式 + interval>0 才重发）、actionbar 1s 刷新常量 |
| `core.client.ClientViewPolicyTest` | 7 | 表单标题、attempts 仅 LOGIN 且真实值、deadline 只可拉早、未注册只 `/register` 指引、本地 ghost 锁状态、logout 单条/按钮策略等 |
| `core.client.ClientResetPolicyTest` | 4 | 重连/reset 竞态策略 |
| `core.config.ConfigAndUtilTest` | 10 | 配置默认值/解析/写回/非法回退/reload、CIDR/IP；`isolationMode` 默认 `void`、显式 `lockdown`、非法/非字符串/缺失→`void`+WARN、reload 切换；reminder 默认 10/title |
| `core.db.DatabaseTest` | 11 | SQLite WAL/只读池/写串行/并发、FAIL-CLOSED、BCrypt-SHA256 存储、失败计数/临时封禁、pending_restore、多后端选择路径 |
| `core.isolation.IsolationPolicyTest` | 5 | **默认 `void`**、非法→`void`、显式 `lockdown` 保留、`safeSpawn`/`inventoryBackup` 同时开启→回退 lockdown、UUID 网格分散/有界、返回维度永不接受 void、**`shouldFilterPreVoidOutbound` 8 种 gating 组合（仅锁定+未进 void+void 可用/已加载才过滤；已进 void/认证/关闭/失败/lockdown/在 void 维度均不过滤）** |
| `core.isolation.IsolationSecurityPolicyTest` | 2 | `PRE_VOID_S2C_DROP` ≥50 且含所有关键 chunk/实体/坐标类；登录/void/UI 必需包（GameJoin/Respawn/CustomPayload/KeepAlive/Title/Subtitle/Actionbar/Chat/CommandTree/Recipe/Inventory/Abilities/GameState/Difficulty 等）不被丢；`LOCKED_C2S_DENY` 39（含 **SpectatorTeleport**、`UpdatePlayerAbilities`、`QueryBlockNbt`、`QueryEntityNbt`、`CommandBlock/Structure/Jigsaw/Book/Difficulty` 等）与 `LOCKED_C2S_ALLOW` 6（ChatMessage/ClientSettings/CustomPayload/KeepAlive/RequestCommandCompletions/TeleportConfirm）无交集并集=45，未知包不误判 |
| `core.protocol.ProtocolVectorsTest` | 9 | 契约 `protocol-vectors.json` 全部向量字节级；wire `[u8 type]||appFrame` |
| `core.protocol.NonceLedgerTest` | 5 | nonce 一次性/原子消费/过期/重放 |
| `core.security.SecurityKATTest` | 6 | BCrypt-SHA256 75 字符策略、KAT、危险字符/不 trim/错误密码不套用新密码策略 |
| `core.restore.RestoreCodecTest` | 3 | pending_restore gzip/sha 校验/边界 |
| `fabric.Fabric1171AdaptationTest` | 11 | 1.17.1 工具链/元数据、Universal 入口与 mixin 环境隔离、**refmap 目标全部解析到 1.17.1 intermediary**（含 `onGameMessage`/`onSignUpdate`/`onMerchantTradeSelect`/`tickMovement`/`tick`/`onSpectatorTeleport`/`sendPacket(...)`；旧 1.18.2/1.19.4 名称不存在）、服务端/客户端 Mixin 目标精确描述符（`onGameMessage`、`getLanguage`、`getServerWorld`、`damage`、`doAttack/doItemUse/handleBlockBreaking/setScreen` void、`interactBlock(ClientPlayerEntity,ClientWorld,Hand,BlockHitResult)`、`interactItem(PlayerEntity,World,Hand)`、`ClientPlayerEntity#tickMovement`、`KeyboardInput#tick(boolean)`+`Input` 字段）、1.17.1 提醒包（`OverlayMessageS2CPacket(Text)` 等）与 `LiteralText`、Gson 2.8.0 兼容扫描、void 数据包 1.17.1 codec 格式、文档/UX 副本，**以及安全覆盖：反射真实 1.17.1 `ServerPlayNetworkHandler` 全部 45 个 C2S handler → 与 `LOCKED_C2S_DENY∪LOCKED_C2S_ALLOW` 完全一致；每个非 allow handler 在 mixin 中都有 `@Inject`；`sendPacket(Packet, GenericFutureListener)` 漏斗被 hook；`PRE_VOID_S2C_DROP` 每个名字都是真实 1.17.1 S2C 类；`LockedPacketFilter` 运行时集合与策略表完全一致（54 类）；真实包实例断言；`isolationVoidActive` 先于 `changeGameMode(SPECTATOR)` 置位** |

测试总数：`4+8+6+7+4+10+11+5+2+9+5+6+3+11 = 91`；`<testsuite failures="0" errors="0" skipped="0">` 全通过（无删除失败测试/跳过核心断言）。

## 3. 1.17.1 平台适配与安全加固实现（已验证事实与守护）

- **Fabric API 依赖 id**：1.17.1 的 Fabric API 0.46.1+1.17 umbrella mod id 为 `fabric`（Maven 产物仅 2,350B 元数据 jar；正式 Modrinth fat jar 1,207,739B 含 46 嵌套模块，`fabric.mod.json` id=`fabric`）。本分支 `fabric.mod.json` 依赖 `"fabric": "*"`；最初误写 `"fabric-api"` 导致真实服务端 Mod resolution failed（`HARD_DEP_NO_CANDIDATE`），已修复并真实启动验证；`Fabric1171AdaptationTest` 断言该 id。
- **网络**：Fabric API 0.46.1+1.17 的 `ServerPlayNetworking.registerGlobalReceiver(Identifier, …)` / `ClientPlayNetworking` 通道 API；无 Configuration 阶段、无 `FabricPacket`；wire 仍为 `[discriminator u8 = messageType] || appFrame`。raw full 23/23 实际跑通 Challenge/ClientHello/ModeState/OpenGui/ModeSwitch/AuthSubmit(LOGIN/REGISTER/wrong password)/AuthResult/KICK。
- **聊天/命令**：Yarn 1.17.1 无 `CommandExecutionC2SPacket`/`onChatMessage`/`onCommandExecution`；聊天与 `/` 命令都经 `ServerPlayNetworkHandler#onGameMessage(ChatMessageC2SPacket)`。`ServerPlayNetworkHandlerMixin` 在 `onGameMessage`（同时含 `onSignUpdate`/`onMerchantTradeSelect`）拦截；`ServerPlayerEntityMixin#damage` 实现锁定伤害免疫（1.17.1 无 `ServerLivingEntityEvents`/`ServerMessageEvents`）。
- **客户端移动锁（P0 2026-12-25）**：`ClientPlayerEntityMixin`（`@Inject tickMovement HEAD cancellable` → `ClientAuthState.isInteractionLocked()` 时取消，本地不模拟移动/重力/速度/预测）与 `KeyboardInputMixin`（`@Inject tick(boolean) TAIL` → 锁定期间清零 `movementForward/movementSideways/jumping/sneaking`）；仅客户端 mixin 配置加载（`environment: client`），dedicated server 不加载。鼠标视角/相机旋转不经 `tickMovement`，保持可用。服务端另做权威冻结（§5）。
- **GUI**：`MatrixStack` + `DrawableHelper.fill` + `FontRenderer.drawWithShadow`；`new LiteralText(…)`（无 `Text.literal`）、`new ButtonWidget(x,y,w,h,Text,PressAction)`（无 `builder`/`Tooltip`/`setTooltip`）；屏幕内自行绘制 hover tooltip；modal 关闭钩子为 `onClose()`（1.17.1 无 `Screen.close()`）；`MinecraftClient#doAttack/doItemUse/handleBlockBreaking` 均 void（Mixin 用 `ci.cancel()`）；`ClientPlayerInteractionManager#interactBlock` 4 参（含 `ClientWorld`）、`interactItem` 3 参（含 `World`）。
- **服务端 API**：`ServerPlayerEntity#getServerWorld()`（1.17.1 无协变 `getWorld()`）；命令注册为 `command.v1`（`(dispatcher, dedicated)`）；维度查找 `RegistryKey.of(Registry.WORLD_KEY, id)` + `server.getWorld(...)`（`net.minecraft.util.registry`）；`ServerCommandSource#getPlayer()` 受检异常适配。
- **Gson 2.8.0**（MC 1.17.1 自带）：无 `JsonParser.parseString/parseReader`、无 `JsonObject.keySet`、`deepCopy` 非 public。`UniLoginConfig`/`I18n`/`ClientConfig`/`ClientLang` 全部改为 `new JsonParser().parse(...)` + `core.util.J8`（`deepCopy`/`keys`）；`Fabric1171AdaptationTest.gson280CompatibilityShimsStayInPlace` 扫描主源码并断言；`ConfigAndUtilTest`/`I18nAuditApiTest` 真实解析通过。
- **1.17.1 提醒包**：`TitleFadeS2CPacket(0,1_000_000,0)`、`TitleS2CPacket`、`SubtitleS2CPacket`、`OverlayMessageS2CPacket(Text)`、`ClearTitleS2CPacket(true)` 均存在（反射 + raw 实测收到 `set_title_time`/`set_title_text`/`set_title_subtitle`/`action_bar`/`clear_titles`）。
- **task-80 安全实现（1.17.1 实际类名）**：
  - `core.isolation.IsolationSecurityPolicy`（纯表）+ `fabric.LockedPacketFilter`（运行时 `Class` 集合，54 个 1.17.1 S2C 包）。
  - `ServerPlayNetworkHandlerMixin`：
    - `@Inject(method = "sendPacket(Lnet/minecraft/network/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V", at = HEAD, cancellable)`：1.17.1 的 `sendPacket(Packet)` 委派到该 2 参漏斗，故所有出站（含 `ThreadedAnvilChunkStorage` 的 `ChunkDataS2CPacket`/`LightUpdateS2CPacket`/`ChunkRenderDistanceCenterS2CPacket`、实体追踪、`PlayerManager` 的初始 teleport 等）都经过过滤；`s.shouldFilterPreVoidOutbound(player) && LockedPacketFilter.shouldDropPreVoid(packet)` → 取消。
    - `@Inject` HEAD 取消：`onSpectatorTeleport`（**P0**）、`onPlayerAbilities`、`onRecipeBookData`、`onRecipeCategoryOptions`、`onAdvancementTab`、`onUpdateCommandBlock`、`onUpdateCommandBlockMinecart`、`onStructureBlockUpdate`、`onJigsawUpdate`、`onJigsawGenerating`、`onBookUpdate`、`onQueryEntityNbt`、`onQueryBlockNbt`、`onResourcePackStatus`、`onBoatPaddleState`、`onPong`、`onHandSwing`、`onCloseHandledScreen`、`onUpdateDifficulty`、`onUpdateDifficultyLock`；连同既有 21 个守卫 handler 覆盖除 allow-list 外的全部 39 个 C2S handler。
  - `IsolationPolicy.shouldFilterPreVoidOutbound(...)` gating；`UniLoginServer.shouldFilterPreVoidOutbound(player)`（void 可用 + void 维度实际已加载 + 会话存在 + 未关闭 + 未进 void + 未失败回退 + 锁定态 + 当前不在 void 维度）；`closeSession` 重置 `isolationVoidFailed`；`AuthSession.isolationVoidFailed`。
  - `ProtectionManager`：`enterVoidIsolation` 先置 `isolationVoidActive=true`+更新锚点，再 `changeGameMode(SPECTATOR)`+`teleport`（保证 void Respawn/PositionLook/chunk 不被过滤）；void 维度缺失或进入异常 → `isolationVoidFailed=true`，恢复原 gamemode 并回退 lockdown；`restoreFromVoid`/`rescueFromVoid` 清理失败标志。

## 4. 真实 Dedicated Server + raw 协议 E2E（1.17.1 / protocol 756，最终加固 jar）

环境：`D:\Project\UniLogin-scratch\impl-1171-fabric\server`（Fabric installer 2.0.1 生成 `fabric-server-launch.jar`；`mods/` = Modrinth `fabric-api-0.46.1+1.17.jar` + 本分支最终 jar `3f8a84c7…`；`server.properties`: `online-mode=false, level-type=minecraft\:flat, enable-rcon=true, rcon.port=25942` 等；RCON 口令/测试账号为一次性本地数据，不入库）。服务端启动：`[03:24:48] [UniLogin] Fabric 1.17.1 bootstrap` → `[03:24:57] [UniLogin] Fabric 1.17.1 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)` → `[03:25:09] Done (9.527s)!` → `[03:25:09] [UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`；`server1.out` 535 行、**0 ERROR/Exception**。

raw 客户端：Node v24.21.0 + `minecraft-protocol 1.68.0`（`minecraft-data 1.17.1`，protocol 756），仅存 scratch `impl-1171-fabric\client\`；不含真实客户端 Mod 代码。1.17.1 包名/字段实测适配：`chat`（含 `message` JSON、`position` 0/1/2）、`block_dig` 无 `sequence`、`respawn.worldName`、`action_bar`/`set_title_*`/`clear_titles`、`spectate {target: UUID}`、`abilities`、`query_block_nbt`/`query_entity_nbt` 等。

| # | 场景 / 配置 | 结果 | 证据（`impl-1171-fabric\results\` / `logs\`） |
| --- | --- | --- | --- |
| 4.0 | **安全探针 task-80**（默认 void；raw vanilla 客户端 + RCON 真值） | **26/26 PASS**（详见 §5）：新玩家 join `preChunks=0 preLights=0 preSpawns=0 prePositions=0 preCenters=0`（join→void 312ms），void 后 81 chunk/0 spawn/仅 void 坐标；`/register` 回 overworld 后重发 121 个 overworld chunk；已注册玩家 rejoin 同样 5 项=0（join→void 265ms）、`/login` 回原锚点并重发 121 chunk；**`spectate` 单发 0/0/0/0/0、30 连发 0/0/0/0/0**、RCON 3 采样恒为 void 固定点 SPECTATOR(3)；abilities/query block+entity NBT/arm swing/close/advancement/recipe/resource-pack/pong 电池 0 NBT 响应/0 数据/仍存活；**正对照**：已认证 A 经 RCON 切 spectator 后同一 `spectate` 包成功传送至 overworld B（`newPositions=1`，RCON pos=B 坐标），证明包/UUID 有效、仅锁定态拒绝 | `audit-sec1171-isolation-2026-12-24T19-30-53-006Z.json`；`logs/audit-sec2.out` |
| 4.1 | **raw full**（默认 config void/10/title；Challenge→ClientHello→ModeState/OpenGui→ModeSwitch(CHAT)→LOGIN unknown→REGISTER→LOGIN→wrong pw→LOGOUT→correct LOGIN） | **23/23 PASS**：Challenge wireLen 370 前缀 `01554c474e000101`；ClientHello 21B 前缀 `11554c474e000111`；`ERR_INVALID_PASSWORD(1)` 带 remainingAttempts 3→2；新 Challenge 新 nonce；REGISTER OK / LOGIN OK `authMethod=1`；无解密/协议错误 | `raw1171-full-2026-12-24T19-27-39-650Z.json`；`logs/regress-raw-full.out` |
| 4.2 | **command main**（纯原版/无 ClientHello 聊天命令路径，默认 void） | **26/26 PASS**：初始单条短 `/register` guide；未认证命令拦截；`/register` 不一致拒绝→成功；`/logout`；`/login` 错/对；`/changepassword`；`/unregister` 默认禁用拒绝且保留；已认证拒绝重复注册；`/unilogin help`；非 OP 拒绝；无占位符残留 | `command-cmd1171-main-main-2026-12-24T19-27-49-268Z.json`；`logs/regress-cmd-main.out` |
| 4.3 | **fail3**（ClientHello `preferredUiMode=CHAT`；`/register`→`/logout`→3 次错 `/login`） | **8/8 PASS**：前 2 次 `Incorrect password.`+新 Challenge、不踢；第 3 次聊天仍回 `Incorrect password.`，同时**协议 KICK(25) 帧 `05554c474e00010500190000000000000000`** + 原版 disconnect `Too many failed password attempts. Connection closed.`；账号 `failed_attempts=3` | `command-cmd1171-fail3-hello-fail3-2026-12-24T19-28-04-697Z.json`；`logs/regress-fail3.out` |
| 4.4 | **timeout**（`protocol.authTimeoutSeconds=10` 经 reload；hello CHAT 后不认证） | **4/4 PASS**：`KICK(26)` 帧 `05554c474e000105001a0000000000000000`；disconnect `Login timed out (10s). Please reconnect and log in.` | `command-cmd1171-timeout-hello-timeout-2026-12-24T19-28-43-463Z.json`；`logs/regress-timeout.out` |
| 4.5 | **title/actionbar/locale**（默认 void/10/title；**无 ClientHello 的 vanilla 客户端**） | **32/32 PASS**：`[ Register ]` 多色渐变（≥4 色）+ 加粗彩色方括号；subtitle 仅 `/register <password> <confirm>`（无数字/次数/Time left）；actionbar `Time left: 58s · Attempts left: 3`（金色加粗数字、灰标签、单行）；fade `0/1000000/0` 仅 1 次不重发；每秒 actionbar 递减（58→57→56）且 title 不重发；**迟到 `settings(zh_cn)` 一次性刷新 title `[ 注册 ]` + subtitle `/register <密码> <确认密码>` + actionbar `剩余时间：56 秒 · 剩余次数：3`**，后续仍中文按秒递减；`/register` 后 `clear_titles(reset=true)` + 空 actionbar + 单行绿字 `注册成功，已自动登录。` + 回 overworld/SURVIVAL，之后 2.3s 无 title/actionbar；**ClientHello `locale=zh_cn` 初始即中文**，随后迟到 `settings(en_us)` 三项一起刷新回英文 | `ux1171-title-actionbar-locale-2026-12-24T19-28-19-929Z.json`；`logs/regress-ux-title.out` |
| 4.6 | **void 默认 + 完全冻结 + 回传 + /logout + attempts/踢出**（默认 config，无 ClientHello vanilla 客户端，RCON 真值） | **29/29 PASS**：进入 `unilogin:void` SPECTATOR(3) 于 UUID 网格点；`position_look(+4,+3)` 被**即时**纠正回 spot（回复 44ms，保留 yaw=77/pitch=-12）；紧接第二次移动（旧 250ms 窗口内）47ms 内再纠正；3 个连发移动包各得 1 次即时纠正；旋转-only `look(135,-22)` 允许且 RCON `Rotation=[135,-22]`、无纠正；随后移动仍被纠正且回显新视角；RCON `Pos` 始终=spot、`playerGameType=3`；title 不因纠正重发；`/register` → overworld/SURVIVAL、RCON `Pos` 回主世界、`playerGameType=0`，随后小步移动被服务端接受（RCON Pos 变化，无拉回）；`/logout` → 恰 1 条短行（vanilla `/login` 提示；点击式 `[Window login]` 属 ClientHello-CHAT 路径）→ 重进 void 同 spot/SPECTATOR、常驻 `[ Login ]` + `/login <password>` + `Time left: 59s · Attempts left: 3`；错 `/login` #1 → actionbar `Attempts left: 2`、#2 → `1`、#3 → 原版 disconnect（vanilla 无 KICK 帧；带 hello 的 KICK25 由 4.3 覆盖） | `ux1171-void-freeze-actionbar-attempts-2026-12-24T19-28-30-935Z.json`；`logs/regress-ux-void.out` |
| 4.7 | **chat 显示 / interval=0 / 显式 lockdown / ghost 保护** | **17/17 PASS**：`chat` → 无 title/actionbar；初始 1 条 `/register` guide；~10.06s 后首条单行 `[UniLogin] /register <password> <confirm> (48s)`、再 ~9.9s `(38s)`，无 `/login`；认证后停止；`interval=0` → 仅初始 guide，11.5s 内 0 title/0 actionbar/0 chat reminder；显式 `lockdown` → 无 void respawn、留在 overworld 出生点，title+actionbar 仍显示；RCON 放石头 → 未认证 `block_dig` 被取消并收到 3 次 `block_change(stone,type=1)` resync、RCON 石头仍在；`/register` 后切 creative 同包 → `block_change(air,type=0)` + RCON air；认证清 title/actionbar | `ux1171-chat-zero-lockdown-ghost-2026-12-24T19-29-38-831Z.json`；`logs/regress-modes.out` |

**最终（加固后 jar）有效场景合计：26 + 23 + 26 + 8 + 4 + 32 + 29 + 17 = 165 项 PASS / 0 FAIL。**
（task-67 未加固 jar `974895e3…` 上另跑过 139/139；本文件仅把加固 jar 的 165 项计为最终结果。）

> 调试/重跑记录（保留，不冒充通过；非产品缺陷）：
> - 加固前 1.20.1 审计背景：sec-auditor 在 1.20.1-Fabric 发现 ① `SpectatorTeleportC2SPacket` 未拦 → 30 连发 spectate 拉取 752 overworld chunk/205 entity/9 respawn；② join→void 窗口泄漏 109 overworld chunk/17 spawn_entity。本分支同源实现存在同一风险面，已按 task-76 原则修复并用 `audit-sec1171.js` 在 1.17.1 实测 0 泄漏。
> - 1.17.1 raw harness 适配：`system_chat`→`chat`（position 0/1/2）；ClientHello 需在收到 Challenge 后发送（服务端 RSA 异步生成；1.17.1 字符串为 u8 长度前缀）；`/logout` vanilla 无 hello 提示为 `/login <password> or /login gui`；无 hello 第 3 次错密只 disconnect（KICK25 帧需 hello，fail3 覆盖）；认证后移动方向可能撞地形触发原版 `moved wrongly!`（非模组拉回），四向小步至少一向接受。详见 task-67 阶段保留的失败结果 JSON（`…18-46-59…`、`…18-49-57…`、`…18-55-38…`、`…18-58-49…`）。
> - 加固后首次增补安全探针为 23/23（`audit-sec1171-isolation-2026-12-24T19-27-19-890Z.json`）；随后加入“返回后 overworld chunk 重发”“正对照 authenticated spectator 成功 spectate”两项检查后最终 26/26（`…19-30-53-006Z.json`）。同一 `ux-void1171.js` 在加固后因 P1-2 过滤不再收到进入 void 前的 overworld `position`，初测等待 `positions>=2` 超时 → 按新安全语义改为 `positions>=1`（仅 void 位置）后 29/29；非产品回归。

## 5. 安全加固验证（task-80：P0 SpectatorTeleport / C2S 审计 + P1 join→void 泄漏）

**威胁 1（P0-1）**：1.17.1 未认证 void 玩家处于 SPECTATOR；原版 `ServerPlayNetworkHandler#onSpectatorTeleport(SpectatorTeleportC2SPacket)` 此前未拦截，恶意客户端可发送 `spectate`（目标为已认证主世界玩家的 UUID）让服务端把自己传送到主世界目标处，随后收到大量 overworld `map_chunk`、`spawn_entity`、respawn/position，泄露主世界地形、实体与坐标。

**修复**：`ServerPlayNetworkHandlerMixin` 对所有未守卫 C2S handler 在 HEAD 注入取消（含 `onSpectatorTeleport`、`onPlayerAbilities`）；纯策略 `IsolationSecurityPolicy` 将 1.17.1 全部 45 个 C2S handler 分类为 `LOCKED_C2S_ALLOW`(6) / `LOCKED_C2S_DENY`(39)，`Fabric1171AdaptationTest` 反射真实 handler 集合并逐个检查 mixin `@Inject` 存在，另检查 refmap 中 `onSpectatorTeleport`/`sendPacket` 等解析为 intermediary。

**实测（`audit-sec1171.js`，26/26 PASS）**：
- 目标 B（`SecB…`）已 `/register`，RCON 实测在 `minecraft:overworld`、SURVIVAL(0)、有真实实体（`login.entityId` 有效；A 的 `player_info` 中 uuid 与 offline UUID 一致）。
- A（`SecA…`）`/logout` 后锁定在 `unilogin:void`、SPECTATOR(3)、固定点 `(-388095.5,100,499200.5)`。
- **单发 `spectate {target: B.uuid}`** → 1.5s 后：`chunks Δ0, spawns Δ0, respawns Δ0, positions Δ0, viewCenters Δ0, camera Δ0`；RCON `dim=unilogin:void gm=3 pos=固定点`。
- **30 连发 `spectate`（40ms 间隔）** → 1.5s 后同样全部 Δ0；RCON 连续 3 次采样均为 void 固定点 SPECTATOR(3)（从未传送）。
- **C2S 电池**：从锁定 A 发送 `abilities {flags:0x0f}`、`query_block_nbt`、`query_entity_nbt`、`arm_animation`、`close_window`、`advancement_tab`、`recipe_book`、`resource_pack_receive`、`pong` → 1.3s 后 `nbtResponses Δ0`、`chunks/spawns/respawns/positions Δ0`、未断线、RCON 仍 void spot/SPECTATOR(3)。
- **正对照**：同一连接随后 `/login` 回 overworld、RCON `gamemode spectator SecA…`，再发同一 `spectate` 包 → RCON 位置变为 B 的 exact pos `(-219.5,73,-152.5)`、overworld、`newPositions=1`。证明攻击包与目标 UUID 有效；锁定态下仅因 HEAD 取消而无效。

**威胁 2（P1-2）**：玩家加入时原版 `PlayerManager.onPlayerConnect` 先发送 `GameJoin`→(Fabric JOIN 钩子=brand 包)→Difficulty/Abilities/初始 `requestTeleport`→`ServerWorld.onPlayerConnected` 建立 chunk ticket；随后 `ThreadedAnvilChunkStorage` 通过 `ServerPlayNetworkHandler.sendPacket` 下发 overworld `ChunkDataS2CPacket`/`LightUpdateS2CPacket`/`ChunkRenderDistanceCenterS2CPacket` 及实体跟踪包。在服务端异步准备（RSA/DB）并 `enterVoidIsolation` 之前，这些包会先到达客户端。

**修复**：`sendPacket(Packet, GenericFutureListener)`（1.17.1 唯一发送漏斗，`sendPacket(Packet)` 委派至此）HEAD 取消 `LockedPacketFilter.shouldDropPreVoid(packet)`；`UniLoginServer.shouldFilterPreVoidOutbound(player)` 仅在默认 void 有效、void 维度已加载、会话存在未关闭、未进 void（`isolationVoidActive=false`）、未失败回退、状态 UNAUTHENTICATED/AUTHENTICATING、当前不在 void 维度时返回 true。`enterVoidIsolation` 先置 `isolationVoidActive=true` 与锚点，再 `changeGameMode(SPECTATOR)`/`teleport`，因此 void 的 `PlayerRespawn`/`PlayerPositionLook`/void chunk 不被过滤；进入 void 后过滤立即关闭。`Fabric1171AdaptationTest` 断言 `isolationVoidActive` 在 `changeGameMode` 之前。`LockedPacketFilter` 的 54 个 1.17.1 类与 `IsolationSecurityPolicy.PRE_VOID_S2C_DROP` 逐名相等（测试断言），每个策略名都解析为真实 `net.minecraft.network.packet.s2c.play.*` 类。

**实测（`audit-sec1171.js`）**：
| 场景 | pre-void overworld 数据 | void 后 | 认证/返回 |
| --- | --- | --- | --- |
| 新玩家（`SecA…`）join | `preChunks=0, preLights=0, preSpawns=0, prePositions=0, preCenters=0`；join→void 312ms；join `worldName=minecraft:overworld`（GameJoin 固有字段，不含坐标/地形；客户端仅收到 void 坐标） | 81 个 void `map_chunk`、0 `spawn_entity`、仅 void 位置 `(-388095.5,100,499200.5)`；title/actionbar/guide 正常；RCON void/SPECTATOR(3)/spot | `/register` → overworld SURVIVAL 原锚点 `(-218.5,80,-133.5)`；返回后重发 **121** 个 overworld chunk |
| 已注册玩家 rejoin（同账号重连） | 同上 5 项均 0；join→void 265ms；保存的 overworld 锚点未泄露（客户端仅收到 void spot） | 81 void chunk、0 spawn、仅 void 坐标 | `/login` → overworld SURVIVAL 原锚点；重发 **121** overworld chunk；随后 `/logout` 重进 void 固定点（供 P0 攻击） |
| 所有 P0 攻击后 | — | 仍 void spot/SPECTATOR、alive | `/login` → 回原锚点 SURVIVAL；正对照成功 spectate B |

- **默认 void、数据包维度、移动冻结等既有能力在加固后回归全部通过**（§4 4.1–4.7）；`unilogin:void` 仍仅由 `data/unilogin/{dimension,dimension_type}/void.json` 自动加载，Java 无任何维度注册（§5 下节/§7）。
- **残余**：`CustomPayloadC2SPacket` 保留在 allow-list（`unilogin:auth` 鉴权 + Fabric 通道注册需要）；其他 Mod 的自定义通道处理器由对应 Mod 负责，不属于原版世界数据面。`ClientSettings`、`KeepAlive`、`TeleportConfirm` 仅连接/设置/传送确认用途，不读世界。

## 6. 默认 void 隔离：仅数据包维度、无 Java 注册、完全冻结（P0 2026-12-25）

- **仅数据包 JSON**：jar 内 `data/unilogin/dimension/void.json`（`type: unilogin:void`，`generator.type: minecraft:flat`，`biome: minecraft:the_void`，`layers: []`，1.17.1 codec 用 `"structures": {"structures": {}}`）与 `data/unilogin/dimension_type/void.json`（1.17.1 codec：`natural:false`、`has_skylight:true`、`min_y:-64`、`height:384`、`logical_height:384`、`infiniburn:"minecraft:infiniburn_overworld"`、`effects:"minecraft:overworld"`，无 1.18+ `monster_spawn_*` 字段）。`grep -n 'Registry.register|DimensionType|DimensionOptions|WorldDimensions' src/main/java` → **无匹配**；Java 中仅用 `RegistryKey.of(Registry.WORLD_KEY, id)` + `server.getWorld(...)`/`getOverworld()` **查找**已由数据包加载的维度（`ProtectionManager.java:126/272/395`、`UniLoginServer.java:1418` 附近），无任何维度/World 注册代码；Java 源码不引用 `void.json`（自动加载）。`Fabric1171AdaptationTest.voidDimensionDatapackUses1171CodecFormat` 守护 JSON 格式。
- **真实服务端加载证据**：启动 `isolationMode=void … isolated in unilogin:void`；raw 实测 `login.worldNames` 含 `["minecraft:overworld","minecraft:the_nether","minecraft:the_end","unilogin:void"]`；join 后 `respawn worldName=unilogin:void gamemode=3`、`position y=100` 网格远点；停服日志 `Saving chunks for level 'ServerLevel[world]'/unilogin:void`、`ThreadedAnvilChunkStorage (void): All chunks are saved`、`ThreadedAnvilChunkStorage: All dimensions are saved`；`server1.out` 0 ERROR / 0 Exception、无 `void-dimension-missing`、无回退 lockdown。
- **默认配置**：fresh `config/unilogin/config.json` 实测 `isolationMode="void"`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`authTimeoutSeconds=60`、`minSubmitIntervalMs=750`、`bcryptCost=12`、密码 6–64；`ConfigAndUtilTest` 覆盖默认 void、显式 lockdown、非法/非字符串/缺失→void+WARN、reload 切换；`IsolationPolicyTest` 覆盖默认/回退。
- **完全冻结（服务端权威）**：`ProtectionManager.enforce` 对 `isolationVoidActive` 会话：任何位置偏差（>0.001）或维度逃离（wrongDimension）**同一 tick 立即纠正**（无 250ms 节流；`voidFrozen` 分支直接 `refreshPositionAndAngles` + `requestTeleport`/跨维 `teleport`），并保持 SPECTATOR（非 SPECTATOR 即强制改回）；`UniLoginServer.onMovePacket` 对 void 会话每个改变位置的包**立即** `requestTeleport(anchor, yaw, pitch)`（不回退 250ms 节流）；`ServerPlayNetworkHandlerMixin#onPlayerMove` 取消所有改变位置的包，**旋转-only 包放行**（允许看视角）；速度/摔落/火/氧气/饥饿/容器/载具/伤害持续清零/拦截；挖掘、放置、使用、攻击、交互、容器、创造背包、丢物品、Tab 补全、非白名单命令、**spectate/abilities/NBT 查询等全部 C2S 拒绝**（§5）。raw 4.6 实测：移动回复 44ms/47ms、连续 3 包 3 纠正、look-only 更新服务端 Rotation、RCON Pos 恒为 spot、gamemode=3、title 不闪断。
- **客户端本地锁移动输入**：`ClientPlayerEntityMixin#tickMovement HEAD cancel` + `KeyboardInputMixin#tick TAIL` 清零四轴/跳/潜行（`ClientAuthState.isInteractionLocked()`），与既有 `MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin` 本地交互锁共同作用；仅 `environment: client` 配置。真实客户端运行时未实测（§8）；目标方法与 refmap 已由 `Fabric1171AdaptationTest` 对 1.17.1 Yarn 类验证。
- **认证后/登出/兜底**：`/register`、`/login` 成功 → `restoreFromVoid` 恢复原 gamemode 并传回保存的原维度/坐标（4.0/4.6：overworld/SURVIVAL，RCON Pos 回主世界，小步移动被接受，overworld chunk 重发）；`/logout` 重锁 → 重新保存当前主世界点、进 void 同 spot/SPECTATOR（4.0/4.6）；超时/kick/disconnect/停服前 `disconnect`/`onPreDisconnectRestore` 先 `restoreFromVoid` 再清 title/actionbar（timeout 4.4、踢出 4.3/4.6 日志 `void isolation: … returned to minecraft:overworld …` 后 `lost connection`）；崩服遗留 void playerdata → `refreshAnchor` 检测 `joinedInVoid` 先 `rescueFromVoid`（overworld 安全出生点 + 非旁观默认 gamemode）再进 void（`IsolationPolicyTest`/代码路径；真实 kill -9 崩服实验未做）。
- **与 `safeSpawn`/`inventoryBackup`**：任一开启时 `effectiveMode` 回退 `lockdown` + WARN（单测覆盖；默认两者关闭，未做组合实机）；对应 pre-void 过滤 `shouldFilterPreVoidOutbound` 返回 false（`voidUsable=false`），不误丢 lockdown 数据。

## 7. 数据库、审计、脱敏与停服（真实服务端数据，最终加固 run）

检查脚本：`D:\Project\UniLogin-scratch\impl-1171-fabric\dbcheck.py`（bundled Python 3，只读 `unilogin.db` + 扫描运行目录；输出 `dbcheck2.out`）。

- 数据库：`config/unilogin/unilogin.db` **86,016 B**；停服后无 `-wal`/`-shm`（WAL checkpoint 完成）；`pragma integrity_check=ok`、`journal_mode=wal`（运行期）；表：`unilogin_accounts`、`unilogin_ip_bans`、`unilogin_meta`、`unilogin_pending_restore`（+ `sqlite_sequence`）；`schema_version=1`、`registration_gate=0`；`ip_bans=0`、`pending_restore=0`。
- 账号（**21** 个一次性账号，含 task-67 与加固轮）：全部 `auth_source=OFFLINE`、`uuid=NULL`、`offline_uuid` 已填；`password_hash` **全部 80 字符、`$unilogin$bcrypt-sha256$12$…` 前缀（bad_hash_format=0）**；`failed_attempts=3` 命中错密踢出账号（如 `CMMY1X44FQ`/`UV8D944F51`/`UVAD58E1C5`/`UV1187A7AF` 等），其余 0。
- 审计：`server/logs/unilogin-audit.log` **73 行**合法 JSON；事件 `REGISTER=21, LOGOUT=16, PASSWORD_CHANGE=3, ADMIN_CMD=33`；**无 `LOGIN`、无 `HASH_UPGRADE`/`IDLE_TIMEOUT`**；字段固定（`ts/time/event/level/actor/actorUuid/actorIp/action/target/targetUuid/result/reason/detail`）；敏感键（password/hash/salt/token/secret/key…）出现 **0** 次。
- 明文扫描：对 `server` 运行目录（`config/`、`logs/`、`unilogin.db`、`unilogin-audit.log`、`server1.out/err` 等 19 个文件；排除 `libraries/world/mods/versions/.fabric`）搜索本次所有一次性测试口令 → **0 命中**；`server1.out`/`server1.err` 无口令/哈希/盐/私钥。
- 停服：RCON `unilogin reload` + `stop` → `[UniLogin] stopped; sessions cleared=0` → 保存 `unilogin:void` → `Thread RCON Listener stopped`；JVM 退出，`server1.err` 0 B；`server1.out` 535 行、0 ERROR/Exception。

## 8. 功能对照（任务书 / 契约 / UX 标准 / 用户 2026-12-25 新口径 / task-80 安全）

| 要求 | 状态与证据 |
| --- | --- |
| 1.17.1 + Fabric Loader 0.16.x + Fabric API 真实版本 + Loom/Yarn + Java17/major61；唯一命名 jar；不 shade MC/Fabric API；flat 依赖 | ✅ 真实 clean build + 服务端启动；major 61；jar 条目统计；运行库扁平 |
| BCrypt-SHA256（75 字符策略、cost12、不 trim、LOGIN 不套新密码策略、Fail-Closed） | ✅ `SecurityKATTest`；真实 DB 80 字符 `$unilogin$bcrypt-sha256$12$`；fail3/command 错密路径 |
| RSA-2048 OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM、nonce 一次性/防重放、单在途/冷却/有界池、无 `Thread.sleep` | ✅ `ProtocolVectorsTest`/`NonceLedgerTest`/安全 KAT；raw full 真实加密提交 |
| 注册/登录/改密/登出/注销/管理员/别名/权限 | ✅ command main 26/26（`/unregister` 默认禁用拒绝）；管理命令/别名矩阵与 OP4 权限由 JUnit 覆盖，未逐条实机 |
| 账号临时封禁/IP 注册限制/IP 会话/代理护栏/Fail-Closed | ✅ 单测 + DB 路径 + 真实回环告警；未做真实 IP 封禁/代理转发 E2E（§9） |
| SQLite WAL/只读池/写串行/停服排空/多 JDBC | ✅ SQLite 真实服务端 + `DatabaseTest`；H2/MySQL/MariaDB/PostgreSQL 仅依赖打包与单测路径（§9） |
| 审计日志/脱敏/控制台无明文 | ✅ 73 行审计、敏感键 0、明文扫描 0 |
| 10 语种/key parity/短文案 | ✅ `I18nAuditApiTest`（167 键 ×10、actionbar/subtitle 本地化）；raw 实测 en_us / zh_cn、未注册仅 `/register`、单条 logout 文案、绿字、无占位符 |
| AuthMe GUI（Register/Login 标题、无 UniLogin/first-time、每密码框右眼睛图标、Time/Attempts 输入框下、真实 authDeadline/attempts、小窗 854×480、绿字） | ⚠️ 代码已按 1.17.1 适配并编译/静态目标核对；`ClientViewPolicyTest`/`ClientResetPolicyTest` 通过；**真实 1.17.1 客户端渲染/点击/眼睛/小窗未实测（§9）** |
| 默认 10s `chatReminderIntervalSeconds`、`chatReminderDisplay=title|chat`、0 仅 guide | ✅ 配置测试 + raw 4.5/4.7：title 常驻 title+command subtitle+每秒 actionbar；chat 每 10s 单行 `(48s)/(38s)`；0 仅 guide；非法回退/WARN 在 `ConfigAndUtilTest` |
| 常驻彩色渐变主标题 + subtitle 仅命令 + actionbar `Time left: Ns · Attempts left: N`（秒递减、Attempts 真实 3→2→1、Register/Login 都显示） | ✅ raw 4.5/4.6（en/zh 实际文本、颜色、渐变色数、每秒递减、fade 不重发、/logout 重显与踢出）；10 语种 `I18nAuditApiTest` |
| 无 Mod/no-hello 也收到 title+subtitle+actionbar；认证/GUI/切 chat/interval=0/断开清 title+actionbar | ✅ raw 4.5/4.6/4.7 均为无 ClientHello vanilla raw 客户端；清除实测 `clear_titles(reset=true)` + 空 action_bar；timeout/kick 前 restore+clear；chat/0 时无 title/actionbar |
| 迟到 ClientSettings 刷新 title+subtitle+actionbar（非只 actionbar）；hello locale 初始生效 | ✅ raw 4.5：迟到 `settings(zh_cn)` 三项齐变中文；hello `locale=zh_cn` 首帧即中文；`ReminderStyleTest` 6 项策略覆盖 |
| 客户端本地封锁（交互 + 移动）+ 服务端 cancel/BlockUpdate resync，无 ghost | ✅ 服务端 raw 4.7（石头未认证取消+3 次 block_change(stone)+RCON 不变；认证后 creative 破坏 air+RCON air）；客户端本地：既有交互锁 + 新增移动锁 mixin，编译/目标/refmap 通过；**真实客户端运行时未实测（§9）** |
| 默认 `void` 空维度（仅数据包）/SPECTATOR/UUID 分散/移动完全冻结（无 250ms 节流、允许看视角）/认证回原位可动/`/logout` 重进/回传兜底 | ✅ §6 + raw 4.0/4.6 + RCON 真值；停服保存 `unilogin:void`；真客户端画面/本地移动锁与 kill -9 救援未实测（§9） |
| **P0-1：未认证 void 不能 spectate 主世界实体 / 不泄露 overworld 数据；全部 C2S allowlist/deny** | ✅ §5：45/45 handler 分类+逐个 `@Inject` 守护；`onSpectatorTeleport`/`onPlayerAbilities` 等 20 个新增拒绝；raw 单发+30 连发 spectate → 0 chunk/0 spawn/0 respawn/0 position/0 camera；C2S 电池 0 响应；正对照证明攻击包有效、仅锁定拒绝 |
| **P1-2：join→void 窗口 0 overworld chunk / 0 spawn_entity / 0 overworld position** | ✅ §5：新玩家 + 已注册 rejoin 均 5 项=0（312ms/265ms 窗口）；void 后 81 chunk/0 spawn/仅 void 坐标；认证返回后重发 121 overworld chunk；`sendPacket` 54 类出站过滤 + gating 单测 + 真实包实例断言 |
| **chat `/login` 第 3 次错密必须 KICK25 + disconnect** | ✅ fail3 8/8：`KICK(25)` 帧 `05554c474e00010500190000000000000000` + disconnect `Too many failed password attempts…`；vanilla 无 hello 路径按契约只 disconnect；actionbar 真实 attempts 3→2→1（4.6） |
| 默认 `isolationMode=void`（lockdown 显式可选）/`chatReminderDisplay=title`/`chatReminderIntervalSeconds=10` 写入生成 config 并参与 reload | ✅ 生成文件实测；reload 实测（timeout、display=chat/0、lockdown 切换）；`ConfigAndUtilTest` |
| API/事件、TrueUUID 保守 SPI、在线模式/LAN 默认、防顶号/大小写、资源清理 | ✅ 继承核心 + `ApiSignatureTest`/`I18nAuditApiTest`/DB 单测；TrueUUID 反射桥（1.17.1 无上游构建，默认保守）；**未实机（§9）**；`unilogin reload` 实测；停服 sessions cleared |

## 9. 未验证项、已知限制与偏差（如实声明）

1. **真实 Minecraft 1.17.1 Fabric 客户端：未执行/UNVERIFIED。** 只验证了 dedicated server + raw 协议客户端；`LoginScreen` GUI 渲染（标题/眼睛图标/独立显隐/tooltip/Time+Attempts 位置/854×480/Esc 不可关/绿字外观）、客户端 title/subtitle/actionbar 的视觉观感、本地移动锁（`ClientPlayerEntityMixin`/`KeyboardInputMixin`）与既有本地交互锁的运行时行为均**没有真实客户端截图或实机证据**。已做：1.17.1 真实 Yarn 类反射目标/描述符/refmap（`Fabric1171AdaptationTest` 11 项）、策略测试、服务端权威侧 raw 全流程（含安全探针与正对照：正对照用 raw + RCON 真机级验证了 spectate 行为）。建议 `client-e2e` 用 1.17.1 Fabric 客户端（Loader 0.16.14 + Fabric API 0.46.1+1.17）复测；特别关注 pre-void 过滤后真实客户端进入 void 的加载过渡与返回主世界 chunk 重发（raw 已证实 81/121 chunk 下发顺序与数量，但未目视）。
2. **客户端本地移动锁运行时**：仅编译+refmap+target 反射；`tickMovement` 取消在真实客户端与 GUI 键入/传送动画的兼容性未实测。服务端冻结已由 raw+RCON 证明，即使本地锁失效也不会移动。
3. **C2S 全量守卫的 raw 覆盖范围**：raw 实测了 SpectatorTeleport（单发/30 连发/正对照）与 9 类其它被拒包（abilities、query block/entity NBT、arm swing、close window、advancement tab、recipe book、resource pack status、pong）；其余 39 个 deny/guarded handler 的覆盖由 `Fabric1171AdaptationTest` 反射真实 1.17.1 handler 集合 + 源码 `@Inject` 存在性 + 策略表精确断言证明，未对每个包逐个 raw 发送。`CustomPayloadC2SPacket` 保留允许（鉴权通道/通道注册需要）；其他 Mod 自定义通道由对应 Mod 负责。
4. **void 组合与崩服**：`safeSpawn`/`inventoryBackup` 与 void 同时开启仅单测回退 lockdown + WARN，未在 void 模式组合实机；kill -9 / 强杀遗留 `unilogin:void` playerdata 的救援只有单测/代码路径，**未做真实 kill -9 实验**；真实客户端断开路径未验（raw 断开/踢出/超时已验）；多未认证玩家同时在 void 的互不可见性未双开实机（UUID 网格 512 格由 `IsolationPolicyTest` + log 坐标佐证）；Tab 列表不隐藏在线名。
5. **在线模式/签名/TrueUUID**：服务端以 `online-mode=false` 运行；1.17.1 无签名聊天；`PREMIUM_VERIFIED`/自动登录/正版改名/TrueUUID 反射仅代码与单测路径，未实机。自动/豁免玩家在 pre-void 过滤中的 gating 有单测（EXEMPT/未锁定不过滤），但无真实 auto-login 实机。
6. **跨加载器（1.17.1 Fabric ↔ 1.17.1 Forge）**：本分支未端到端实测；同版本共用协议 v1 字节/Schema v1；1.17.1-Forge 由并行子代理实施，不声称已互通或对方已含同等安全修复。
7. **数据库后端**：SQLite 实机；H2/MySQL/MariaDB/PostgreSQL 仅打包与代码/单测路径（无真实实例）；未测试连接池保活/多后端迁移。IP 维度封禁、真实代理转发、LAN、防顶号双开、OP4 全命令矩阵未逐条实机（单测/静态覆盖）。
8. **raw 客户端非真实客户端**：由 `minecraft-protocol` 构建，不渲染画面、不运行原版 GUI；其 `settings` 语言包需脚本显式发送（1.17.1 库不自动发）；`hello locale` 初始中文与迟到刷新的 raw 证据有效，但真实客户端何时发送 `ClientSettings` 由真实客户端决定，逻辑已覆盖两种到达时机。
9. **标准副本状态**：`docs/UX_STANDARD.md` 已同步 main `02e2c49`（含默认 `void` + 数据包维度 + 移动完全冻结 + actionbar/10 语种/迟到 locale 口径）；`docs/contracts/` 为冻结基线 `406c08b` 原文副本（未私改）。main 的安全审计结论见 `main@0dc4501`（本分支未改 main）。版本号/环境差异均已在 README 说明。
10. **构建网络**：首次依赖经临时本机代理下载；最终 clean build 用 `--offline`（缓存已热）；未在全新空 Gradle 缓存上从零重下全部依赖。`gradlew`/wrapper jar 已入库。
11. **1.17.1 与 1.18.2/1.19.4 的已知版本差异**：`natural:false`、`min_y:-64`、`height:384`、`infiniburn` 无 `#`、`structures` 对象格式均经 1.17.1 codec 核对并在真实服务端加载成功；`level-type=minecraft\:flat` 的世界在本机实际生成看起来像普通地形（spawn y≈72–81），与 void 无关；void 为空 flat 维度，raw 验证了 81 个 void chunk 下发、0 spawn_entity、RCON void 坐标，但未用真实客户端做 17³ 方块/实体目视计数。
12. **P1-2 的极端回退**：若 void 维度缺失或进入失败（`isolationVoidFailed`），过滤立即停止并回退 lockdown；但若在该失败发生前已有包被丢弃，理论上该异常回退会话可能缺少部分初始地图数据（正常部署的 `unilogin:void` 数据包已实测加载；维度缺失由 `warnOnce` 明确告警）。未做该异常路径的真实客户端实测。

## 10. 复现步骤与证据清单

```powershell
# 1) 构建（JDK 17；依赖缓存已热时可加 --offline）
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
$w = 'D:\Project\UniLogin-worktrees\1.17.1-Fabric'
& "$w\gradlew.bat" -p $w clean build --offline --no-daemon --console=plain
# 产物：$w\build\libs\UniLogin-1.0.0-1.17.1-Fabric.jar
#       sha256 3f8a84c76facaff38054f62b2adb8d3596c91f8067d86c3021db301083e80e68（21,792,296 B）

# 2) 真实服务端（scratch；Fabric Loader 0.16.14 + Fabric API 0.46.1+1.17 Modrinth fat jar）
$sc  = 'D:\Project\UniLogin-scratch\impl-1171-fabric'
$srv = "$sc\server"
# fabric-installer-2.0.1.jar server -dir $srv -mcversion 1.17.1 -loader 0.16.14 -downloadMinecraft
# mods/：fabric-api-0.46.1+1.17.jar + UniLogin-1.0.0-1.17.1-Fabric.jar
# server.properties：online-mode=false, server-port=25941, enable-rcon=true, rcon.port=25942,
#   level-type=minecraft\:flat, generate-structures=false, spawn-protection=0, allow-flight=true
& 'C:\Program Files\Java\jdk-17.0.20.1\bin\java.exe' -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui

# 3) raw E2E（Node 24；NODE_PATH 指向 cross-e2e client node_modules；脚本在 $sc\client）
$env:NODE_PATH = 'D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
node "$sc\client\audit-sec1171.js"                                        # 26/26（P0/P1 安全探针 + 正对照）
node "$sc\client\unilogin-e2e.js"            --port 25941 --label raw1171-full --outDir "$sc\results" --logDir "$sc\logs"
node "$sc\client\command-e2e-1194.js"        --port 25941 --label cmd1171-main --scenario main --outDir "$sc\results" --logDir "$sc\logs"
node "$sc\client\command-e2e-1194-hello.js"  --port 25941 --label cmd1171-fail3-hello --scenario fail3 --outDir "$sc\results" --logDir "$sc\logs"
# timeout：临时 config protocol.authTimeoutSeconds=10 + RCON `unilogin reload` → 同脚本 --scenario timeout；测后恢复 60 + reload
node "$sc\client\ux-title1171.js"            # 32/32（actionbar/10 语种/迟到 ClientSettings/无 hello）
node "$sc\client\ux-void1171.js"             # 29/29（默认 void/冻结/回传/logout/attempts/踢出）
node "$sc\client\ux-modes1171.js"            # 17/17（chat/0/显式 lockdown/ghost）
# 停服：RCON `unilogin reload`、`stop`；运行 dbcheck.py
& 'C:\Users\PC\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe' "$sc\dbcheck.py"
```

**证据清单（scratch，不入库）**

- 构建：`impl-1171-fabric\sec-build3.log`（加固后最终 clean build / 91 tests）、`final-build2.log`（task-67）、`build1.log`–`build4.log`（演进）、`sec-build1/2.log`（安全测试先失败后通过）
- 测试 XML：`worktree\build\test-results\test\TEST-*.xml`（14 suites / 91 tests）
- 服务端：`impl-1171-fabric\server1.out`（535 行；0 ERROR/Exception；48 行 void isolation）、`server1.err`（0 B）、`server\logs\latest.log`、`server\logs\unilogin-audit.log`（73 行）、`server\config\unilogin\config.json`、`server\config\unilogin\unilogin.db`（停服后 86,016 B）
- 最终 PASS 结果 JSON（`results\`）：`audit-sec1171-isolation-2026-12-24T19-30-53-006Z.json`（26）、`raw1171-full-2026-12-24T19-27-39-650Z.json`（23）、`command-cmd1171-main-main-2026-12-24T19-27-49-268Z.json`（26）、`command-cmd1171-fail3-hello-fail3-2026-12-24T19-28-04-697Z.json`（8）、`ux1171-title-actionbar-locale-2026-12-24T19-28-19-929Z.json`（32）、`ux1171-void-freeze-actionbar-attempts-2026-12-24T19-28-30-935Z.json`（29）、`command-cmd1171-timeout-hello-timeout-2026-12-24T19-28-43-463Z.json`（4）、`ux1171-chat-zero-lockdown-ghost-2026-12-24T19-29-38-831Z.json`（17）
- 最终 raw 日志（`logs\`）：`audit-sec2.out`、`regress-raw-full.out`、`regress-cmd-main.out`、`regress-fail3.out`、`regress-timeout.out`、`regress-ux-title.out`、`regress-ux-void.out`、`regress-modes.out`；`audit-sec.out`（23 项旧安全探针）与 task-67 的 `ux-*.out`、失败记录保留在同目录
- 工具：`client\lib1171.js`、`client\audit-sec1171.js`、`client\ux-{title,void,modes}1171.js`、`rcon\Rcon.java|class`、`dbcheck.py`、`dbcheck2.out`、`fabric-api-modrinth-0.46.1+1.17.jar`
- 未执行/未通过项：见 §9（真实 1.17.1 客户端 GUI/视觉/本地移动锁/void 画面、kill -9 崩服救援、void 组合、真实数据库后端、在线模式/TrueUUID、跨加载器 1.17.1、真库/代理/OP 全矩阵、逐包 raw C2S 发送等）。
