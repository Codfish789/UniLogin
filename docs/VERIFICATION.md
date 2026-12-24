# UniLogin 1.17.1-Fabric 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过项在 §8 如实标注。本分支为独立 orphan
> `1.17.1-Fabric`，契约基线 `main@406c08b129661d6e4a100897a3e172309221819c`；UX 以 `docs/UX_STANDARD.md`
> 及用户/lead 2026-12-25 最新口径（actionbar 每秒倒计时/次数、10 语种、迟到 ClientSettings 全量刷新、
> **默认 `void` + 完全移动冻结**、void 仅为数据包维度、**task-80 安全加固：SpectatorTeleport/C2S
> allowlist + join→void 出站过滤**、**task-95 重锁元数据清除：Team/Scoreboard/BossBar 主动清除 +
> 锁定期他人信息过滤 + 认证后 resync**）为准。所有 raw 测试账号/口令均为一次性测试数据，仅存在于 scratch。

## 0. 结论摘要

| 项 | 结果 |
| --- | --- |
| 构建 | `./gradlew clean build --offline --no-daemon --console=plain`（JDK 17.0.20.1）**BUILD SUCCESSFUL**；`8 actionable tasks: 8 executed`（task-95 最终 clean build `t95-final-build.log`；task-80 时 `sec-build3.log`） |
| 产物 | `build/libs/UniLogin-1.0.0-1.17.1-Fabric.jar` 唯一 jar，**21,797,154 bytes**，sha256 `a9616a749a3827068b9b526e384a811f442bf1875f67c46bed32ac49236d15cb`；真实服务端实测使用**同一 sha** 的 jar（`t95-build3.log` 构建，最终 clean build 同 sha） |
| 字节码 | Java 17 / **major 61**（`UniLoginFabric.class`、`KeyboardInputMixin.class`、`IsolationPolicy.class` 等 `javap -verbose` 实测）；不 shade MC / Fabric API / Loader（`net/minecraft/*`、`net/fabricmc/fabric/*`、`net/fabricmc/loader/*` 类均为 0），`META-INF/jars` 嵌套 jar 为 0（运行库扁平并入主 jar） |
| 自动化测试 | **93 tests / 14 suites / 0 failures / 0 errors / 0 skipped**（`build/test-results/test/TEST-*.xml`；task-95 新增 `IsolationSecurityPolicyTest.lockedInfoDrop…` 1 项、`Fabric1171AdaptationTest.task95LockedMetadataFilterClearAndResyncApisExistIn1171` 1 项；task-80 新增 4 项） |
| 真实 Dedicated Server | Fabric Loader 0.16.14 + Fabric API 0.46.1+1.17（Modrinth 正式 fat jar，mod id `fabric`）+ MC 1.17.1；`Done (7.096s)!`、SQLite ready、`unilogin:void` 从数据包加载并保存；`server1.out` 473 行、**0 ERROR/Exception**，`server1.err` 0 B；优雅停服 exit |
| raw 协议 E2E（task-95 最终 jar） | **9 个场景 186/186 检查 PASS**：安全探针 26、**raw95 状态化元数据 21**、full 23、command main 26、fail3 8、timeout 4、title/actionbar/locale 32、void 默认冻结/回传/登出/次数 29、chat/0/lockdown/ghost 17 |
| **task-80 P0（SpectatorTeleport/C2S）** | 1.17.1 全部 45 个 C2S handler 包纳入：`LOCKED_C2S_ALLOW` 6 + `LOCKED_C2S_DENY` 39；`onSpectatorTeleport`、`onPlayerAbilities` 等 20 个此前无守卫的 handler 全部 HEAD 取消。raw：对 overworld 目标单发 + 30 连发 `spectate` → **0 new chunk / 0 spawn_entity / 0 respawn / 0 position / 0 camera**，RCON 3 次采样仍在 void 固定点 SPECTATOR(3)；abilities/NBT 查询/arm swing/close/advancement/recipe/resource-pack/pong 电池 0 响应、0 状态变化 |
| **task-80 P1（join→void 窗口）** | `sendPacket` 漏斗注入出站过滤（54 类 S2C）。新玩家与已注册玩家 rejoin 实测：void respawn 前 **0 map_chunk / 0 update_light / 0 spawn_entity / 0 clientbound position / 0 view-center**（join→void 312ms / 265ms），进入 void 后正常收到 81 个 void chunk、0 实体、仅 void 坐标；`/register`、`/login` 回主世界后 overworld chunk 重新下发（121 个）|
| **task-95 重锁元数据（P1）** | 锁定 void 全程过滤他人信息（Team/BossBar/Scoreboard/DeathMessage/Tab header + 他人聊天/join-leave；PlayerList 逐条重写为仅自己）；`/logout` 重锁**主动清除**客户端已收到的 Team（remove）/各 score remove/objective remove/**19 个 display 槽清空**/viewer 的 CommandBossBar remove（精确 UUID）；认证成功 resync PlayerList + Team + Scoreboard + CommandBossBar。raw95 状态化探针 **21/21 PASS**（初始 locked 0 meta、锁定中创建/改分/改色/他人聊天 0 新包、logout 全类清除且模型空、login 恢复含 score 9、二次 logout/login 再清再恢复；初始/重锁/恢复的 player list 为仅自己 / 移除 B / 重新包含 B） |
| 默认隔离 | fresh config `protocol.isolationMode="void"`；未认证玩家被送入数据包维度 `unilogin:void`（SPECTATOR），移动被即时纠正（无 250ms 节流），可看视角、不可离开/交互；认证后回原世界/原 gamemode 可动；`/logout` 重进 void 固定点 |
| chat `/login` 第 3 次错密 | **KICK(25) 帧 `05554c474e00010500190000000000000000` + 原版 disconnect `Too many failed password attempts. Connection closed.`**（fail3 8/8；actionbar 实测 Attempts 3→2→1） |
| 数据库/审计/脱敏 | SQLite WAL、停服后仅 `unilogin.db`（86,016 B）；36 个一次性账号、全部 `$unilogin$bcrypt-sha256$12$…` 80 字符、`uuid=NULL`、`failed_attempts=3` 命中错密账号；审计 121 行合法 JSON（REGISTER 36 / LOGOUT 28 / PASSWORD_CHANGE 4 / ADMIN_CMD 53，无 LOGIN、无敏感键）；22 个运行目录/输出文件扫描测试口令明文 **0 命中** |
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
| 最终命令 | `$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; .\gradlew.bat -p D:\Project\UniLogin-worktrees\1.17.1-Fabric clean build --offline --no-daemon --console=plain` → `BUILD SUCCESSFUL`（task-95 最终 clean build `t95-final-build.log`；代码构建 `t95-build3.log`；task-80 `sec-build3.log`；task-67 `final-build2.log`） |
| 产物 | `D:\Project\UniLogin-worktrees\1.17.1-Fabric\build\libs\UniLogin-1.0.0-1.17.1-Fabric.jar`（`build/libs` 内唯一文件）；大小 **21,797,154**；sha256 `a9616a749a3827068b9b526e384a811f442bf1875f67c46bed32ac49236d15cb`；与服务端运行过的 `server\mods\UniLogin-1.0.0-1.17.1-Fabric.jar` sha 一致（`t95-build3.log` 与最终 clean build 同 sha） |
| jar 条目 | 共 3726 项（新增安全策略/过滤类）；含 `fabric.mod.json`（`minecraft ~1.17.1`、`java >=17`、`fabricloader >=0.15.0`、`fabric *`、`jars: []`）、`unilogin.mixins.json`、`unilogin.client.mixins.json`、`UniLogin-1.0.0-1.17.1-Fabric-refmap.json`（含 `sendPacket`/`onSpectatorTeleport` 等全部安全注入映射）、`data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`、`META-INF/LICENSE-UniLogin`；`net/minecraft/*`=0、`net/fabricmc/fabric/*`=0、`net/fabricmc/loader/*`=0、`META-INF/jars/*.jar`=0 |
| Git | 分支 `1.17.1-Fabric`（orphan；根 `fc8fa6f`），作者/提交者 `Codfish789 <codfish@codfish.top>`，推送 `origin/1.17.1-Fabric`；`build/`、`.gradle/`、`run/`、`logs/`、DB、config 均被 `.gitignore` 排除 |

## 2. 自动化测试（93 / 14 suites，全过）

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
| `core.isolation.IsolationSecurityPolicyTest` | 3 | `PRE_VOID_S2C_DROP` ≥50 且含所有关键 chunk/实体/坐标类；登录/void/UI 必需包不被丢；`LOCKED_C2S_DENY` 39（含 **SpectatorTeleport**、`UpdatePlayerAbilities`、`QueryBlockNbt`、`QueryEntityNbt`、`CommandBlock/Structure/Jigsaw/Book/Difficulty` 等）与 `LOCKED_C2S_ALLOW` 6 无交集并集=45；**`LOCKED_INFO_S2C_DROP` 7 类（BossBar/DeathMessage/PlayerListHeader/ScoreboardDisplay/ScoreboardObjectiveUpdate/ScoreboardPlayerUpdate/Team）且不误丢 GameMessage/PlayerList/Title/Actionbar/提示反馈，未知/null 不误判** |
| `core.protocol.ProtocolVectorsTest` | 9 | 契约 `protocol-vectors.json` 全部向量字节级；wire `[u8 type]||appFrame` |
| `core.protocol.NonceLedgerTest` | 5 | nonce 一次性/原子消费/过期/重放 |
| `core.security.SecurityKATTest` | 6 | BCrypt-SHA256 75 字符策略、KAT、危险字符/不 trim/错误密码不套用新密码策略 |
| `core.restore.RestoreCodecTest` | 3 | pending_restore gzip/sha 校验/边界 |
| `fabric.Fabric1171AdaptationTest` | 12 | 1.17.1 工具链/元数据、Universal 入口与 mixin 环境隔离、**refmap 目标全部解析到 1.17.1 intermediary**（含 `onGameMessage`/`onSignUpdate`/`onMerchantTradeSelect`/`tickMovement`/`tick`/`onSpectatorTeleport`/`sendPacket(...)`；旧 1.18.2/1.19.4 名称不存在）、服务端/客户端 Mixin 目标精确描述符（`onGameMessage`、`getLanguage`、`getServerWorld`、`damage`、`doAttack/doItemUse/handleBlockBreaking/setScreen` void、`interactBlock(ClientPlayerEntity,ClientWorld,Hand,BlockHitResult)`、`interactItem(PlayerEntity,World,Hand)`、`ClientPlayerEntity#tickMovement`、`KeyboardInput#tick(boolean)`+`Input` 字段）、1.17.1 提醒包与 `LiteralText`、Gson 2.8.0 兼容扫描、void 数据包 1.17.1 codec 格式、文档/UX 副本；**task-80**：反射真实 1.17.1 全部 45 个 C2S handler ↔ 策略集合一致且每个非 allow handler 都有 `@Inject`，`sendPacket` 漏斗 hook，`PRE_VOID_S2C_DROP` 每个名字为真实 S2C 类、`LockedPacketFilter` 与之逐名相等（54 类）、真实包实例断言、`isolationVoidActive` 先于 `changeGameMode`；**task-95**：`LOCKED_INFO_S2C_DROP` 7 类为真实 1.17.1 S2C 类且与运行时 `LOCKED_INFO_DROP` 相等，`shouldDropLockedGameMessage`（他人 CHAT 丢弃 / 零 sender 反馈保留 / join-leave SYSTEM 丢弃 / GAME_INFO 保留），1.17.1 clear/resync API 全部反射查实（`TeamS2CPacket.updateRemovedTeam/updateTeam`、`ScoreboardObjectiveUpdateS2CPacket.REMOVE_MODE`、`ScoreboardPlayerUpdateS2CPacket(UpdateMode,String,String,int)` + `UpdateMode.REMOVE`、`ScoreboardDisplayS2CPacket(int,Objective)`、`BossBarS2CPacket.add/remove(UUID)`、`ServerBossBar.getPlayers`、`BossBarManager.getAll`、`PlayerListS2CPacket(Action,Collection)`+`ADD_PLAYER/REMOVE_PLAYER`、`Scoreboard.DISPLAY_SLOT_COUNT=19`、`createChangePackets`、`GameMessage/configs`、`TranslatableText.getKey`），并源码断言 relockAfterLogout 顺序 `onRelock→hide→clear`、finalizeAuthSuccess 顺序 `onUnlock→resyncPlayerList→resyncScoreboardAndBossBars`、clear 体内 19 槽/精确 bar UUID/`isolationListSyncBypass`、mixin 的自条重写与 filter 调用 |

测试总数：`4+8+6+7+4+10+11+5+3+9+5+6+3+12 = 93`；`<testsuite failures="0" errors="0" skipped="0">` 全通过（无删除失败测试/跳过核心断言）。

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

环境：`D:\Project\UniLogin-scratch\impl-1171-fabric\server`（Fabric installer 2.0.1 生成 `fabric-server-launch.jar`；`mods/` = Modrinth `fabric-api-0.46.1+1.17.jar` + 本分支 task-95 最终 jar `a9616a74…`（task-80 时为 `3f8a84c7…`）；`server.properties`: `online-mode=false, level-type=minecraft\:flat, enable-rcon=true, rcon.port=25942` 等；RCON 口令/测试账号为一次性本地数据，不入库）。task-95 服务端启动：`[05:17:37] [UniLogin] Fabric 1.17.1 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)` → `[05:17:46] Done (7.096s)!` → `isolationMode=void …`；`server1.out` 473 行、**0 ERROR/Exception**。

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
| 4.7 | **chat 显示 / interval=0 / 显式 lockdown / ghost 保护** | **17/17 PASS**：`chat` → 无 title/actionbar；初始 1 条 `/register` guide；~10.06s 后首条单行 `[UniLogin] /register <password> <confirm> (48s)`、再 ~9.9s `(38s)`，无 `/login`；认证后停止；`interval=0` → 仅初始 guide，11.5s 内 0 title/0 actionbar/0 chat reminder；显式 `lockdown` → 无 void respawn、留在 overworld 出生点，title+actionbar 仍显示；RCON 放石头 → 未认证 `block_dig` 被取消并收到 3 次 `block_change(stone,type=1)` resync、RCON 石头仍在；`/register` 后切 creative 同包 → `block_change(air,type=0)` + RCON air；认证清 title/actionbar | task-95 重跑 `ux1171-chat-zero-lockdown-ghost-2026-12-24T21-20-58-054Z.json`；`logs/t95-ux-modes.out`（task-80 轮：`…19-29-38-831Z.json`） |
| 4.8 | **raw95 状态化元数据探针 task-95**（默认 void；B 已认证 overworld；A 锁定/认证/重锁/再认证两轮；RCON 改分/改色 + 他人聊天） | **21/21 PASS**（详见 §5.1）：初始 locked 0 Team/Objective/Display/Score/BossBar 包、他人 B 不在 A 的 player list（仅自己）；锁定中 RCON 创建 team/objective(7)/sidebar/bossbar → A 0 新包；`/register` 后恢复 team add/obj add/sidebar/score 7/bossbar add + B 出现在 player list；`/logout` 收到 team remove(mode=1)、objective remove(action=1)、**score remove（item=T95B…, obj=t95o…, action=1）**、19 个 display clear、精确 bar UUID 的 BossBar remove(action=1)、B 的 player_info remove_player；随后锁定中 B 分数 7→9/bossbar 蓝/team 蓝/发聊天 → A 0 新 meta 包、0 聊天；`/login` 恢复 team/obj/display/score 9/bossbar add/B 重新入 list；二次 logout 再清（19 display + 各 remove + 移除 B），二次 login 再恢复（score 9 + B） | `raw95-1171-meta-clear-resync-2026-12-24T21-18-24-355Z.json`；`logs/raw95c.out` |

**task-95 最终 jar 有效场景合计：26 + 21 + 23 + 26 + 8 + 4 + 32 + 29 + 17 = 186 项 PASS / 0 FAIL。**
（task-95 修改后全部旧场景在 `21-19…/21-20…/21-21…` 文件上重跑通过，另有 timeout 4 通过；task-80 轮在 `3f8a84c7…` 上为 165/165；task-67 未加固 jar `974895e3…` 上为 139/139。本文件仅把 task-95 jar 的 186 项计为最终结果；旧轮文件名保留于 §10。）

> 调试/重跑记录（保留，不冒充通过；非产品缺陷）：
> - 加固前 1.20.1 审计背景：sec-auditor 在 1.20.1-Fabric 发现 ① `SpectatorTeleportC2SPacket` 未拦 → 30 连发 spectate 拉取 752 overworld chunk/205 entity/9 respawn；② join→void 窗口泄漏 109 overworld chunk/17 spawn_entity。本分支同源实现存在同一风险面，已按 task-76 原则修复并用 `audit-sec1171.js` 在 1.17.1 实测 0 泄漏。
> - 1.17.1 raw harness 适配：`system_chat`→`chat`（position 0/1/2）；ClientHello 需在收到 Challenge 后发送（服务端 RSA 异步生成；1.17.1 字符串为 u8 长度前缀）；`/logout` vanilla 无 hello 提示为 `/login <password> or /login gui`；无 hello 第 3 次错密只 disconnect（KICK25 帧需 hello，fail3 覆盖）；认证后移动方向可能撞地形触发原版 `moved wrongly!`（非模组拉回），四向小步至少一向接受。详见 task-67 阶段保留的失败结果 JSON（`…18-46-59…`、`…18-49-57…`、`…18-55-38…`、`…18-58-49…`）。
> - 加固后首次增补安全探针为 23/23（`audit-sec1171-isolation-2026-12-24T19-27-19-890Z.json`）；随后加入“返回后 overworld chunk 重发”“正对照 authenticated spectator 成功 spectate”两项检查后最终 26/26（`…19-30-53-006Z.json`）。同一 `ux-void1171.js` 在加固后因 P1-2 过滤不再收到进入 void 前的 overworld `position`，初测等待 `positions>=2` 超时 → 按新安全语义改为 `positions>=1`（仅 void 位置）后 29/29；非产品回归。
> - task-95 首轮 raw95 为 19/21（`raw95-1171-meta-clear-resync-2026-12-24T21-12-41-006Z.json`、`…21-14-07-285Z.json`）：**1.17.1 `ScoreboardPlayerUpdateS2CPacket` 构造器是 `(UpdateMode, objectiveName, playerName, score)`（与 1.20.1 相反）**，照搬参考导致 remove 包的 item/objective 字段互换、minecraft-protocol 解析为 `item=objective, obj=player`。按 1.17.1 字节码修正参数顺序后 raw95 **21/21 PASS**（`…21-18-24-355Z.json`）；已在 `clearScoreboardTeamBossBarForLocked` 加注释，单测以反射锁定构造器签名为 `(UpdateMode,String,String,int)`。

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

## 5.1 task-95：重锁 /logout 主动清除 Team/Scoreboard/BossBar + 锁定他人信息过滤 + 认证 resync

**背景**：`client-e2e` 真客户端发现（已由 1.20.1-Fabric task-91 `bbc946f` 修复）：`/logout` 重锁只移除
player list / drop 新包不会清除客户端**已收到**的 Team / Scoreboard(sidebar) / BossBar（残留可见）。
核查 1.17.1-Fabric（task-80 `e0896b3`）不仅缺主动清除，也尚未移植 1.20.1-Fabric task-82 的锁定他人
信息过滤/认证 resync（我当时只做了 task-80 限定的 SpectatorTeleport/C2S 与 pre-void 过滤）。本任务
按 1.20.1-Fabric `bbc946f` + 同源 task-82 实现完整补齐（1.17.1 包名/构造器实查）：

| 层 | 1.17.1 实现（已实测/测试） |
| --- | --- |
| 锁定他人信息过滤（全程，含 pre-void 与 void） | `IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP`（7）：**BossBar / DeathMessage / PlayerListHeader(Tab header/footer) / ScoreboardDisplay / ScoreboardObjectiveUpdate / ScoreboardPlayerUpdate / Team**；`LockedPacketFilter.LOCKED_INFO_DROP` 运行时按 `Class` 镜像（测试逐名一致）。`ServerPlayNetworkHandlerMixin` 的 `sendPacket(Packet, GenericFutureListener)` 漏斗在 `shouldFilterLockedInfo(player) && !isIsolationListSyncBypass(player)` 时取消这些包（先于 task-80 pre-void 过滤；pre-void 部分独立保留）。`shouldFilterLockedInfo` 仅默认 void 有效、void 维度已加载、会话未关闭/未失败、状态 UNAUTHENTICATED/AUTHENTICATING；显式 lockdown、认证/EXEMPT/回退不过滤。 |
| 玩家列表（自条目 only / 隐藏 / 恢复） | 1.17.1 无 `PlayerRemoveS2CPacket`、无 `PlayerListS2CPacket.entryFromPlayer`，统一为 `PlayerListS2CPacket(Action, Collection<ServerPlayerEntity>)`。锁定时 mixin 将任何含他人条目的 `PlayerListS2CPacket`（ADD/UPDATE_*/REMOVE_PLAYER）取消并（若含自己）以相同 Action 重发**仅自己**的条目；`/logout` 重锁 `hideOtherPlayersInList` 以 `Action.REMOVE_PLAYER` + `isolationListSyncBypass` 显式移除所有其他在线玩家；认证成功 `resyncPlayerListAfterAuth` 以 `Action.ADD_PLAYER` 重发全部在线玩家。 |
| 1.17.1 他人聊天 / join-leave（无独立 clientbound ChatMessageS2C / Profileless / ChatSuggestions） | 全部走 `GameMessageS2CPacket`：`shouldDropLockedGameMessage(packet,self)` 丢弃 **`MessageType.CHAT` 且 sender UUID ≠ 0**（玩家聊天 / `/me`）与 **`MessageType.SYSTEM` 的 `TranslatableText` key `multiplayer.player.joined` / `.left` / `.joined.renamed`**；保留零 sender CHAT（UniLogin 自己的 guide/错误/绿字/logout 提示，实测 sender=00000000-…）与 GAME_INFO；单测以真实包实例断言。 |
| `/logout` 主动清除 | `clearScoreboardTeamBossBarForLocked`（`relockAfterLogout` 在 `ProtectionManager.onRelock` + `hideOtherPlayersInList` 后调用；`isolationListSyncBypass` 保护）：① 所有 Team → `TeamS2CPacket.updateRemovedTeam(team)`（raw 捕获 `teams {mode:1}`）；② 所有 Objective 的每个 score → `ScoreboardPlayerUpdateS2CPacket(UpdateMode.REMOVE, objectiveName, playerName, 0)`（raw 捕获 `item=T95B…, obj=t95o…, action=1`），随后 `ScoreboardObjectiveUpdateS2CPacket(objective, REMOVE_MODE)`（raw `action=1`）；③ 全部 **19** 个 display 槽（`Scoreboard.DISPLAY_SLOT_COUNT=19`）→ `ScoreboardDisplayS2CPacket(slot, null)`（raw 19 条 `position 0..18, name=""`）；④ `server.getBossBarManager().getAll()` 中 `getPlayers().contains(player)` 的每个 `CommandBossBar` → `BossBarS2CPacket.remove(bar.getUuid())`（raw `action=1` 且 UUID 精确匹配；**不移除 server viewers / 不改 scoreboard/team 服务端状态**）。 |
| 认证后恢复 | `finalizeAuthSuccess` 在 `ProtectionManager.onUnlock` 后调 `resyncPlayerListAfterAuth` + `resyncScoreboardAndBossBarsAfterAuth`：所有 Team → `TeamS2CPacket.updateTeam(team,true)`；每个被显示槽引用的 Objective（去重）→ `ServerScoreboard.createChangePackets(objective)`（objective add/score/display）；BossBar 先 `bbm.onPlayerConnect` 再对每个 viewer 的 bar 显式 `BossBarS2CPacket.add(bar)`（仅靠 onPlayerConnect 对已在 viewers 集合的锁定玩家是 no-op）。 |
| `isolationListSyncBypass` | `AuthSession` 字段（`closeSession` 复位）；只在服务端主动 clear/hide/resync 的 try/finally 中置 true，使这些包通过锁定过滤，之后的普通新包仍被过滤。客户端输入无法设置。 |

**raw 状态化探针 `raw95-1171.js`（21/21 PASS，`raw95-1171-meta-clear-resync-2026-12-24T21-18-24-355Z.json`，`logs/raw95c.out`）**：
- 初始 locked A：`teams=0 objs=0 displays=0 scores=0 bars=0`；A 的 `player_info` 仅出现自己（`addedNames=["T95A…","T95A…"]`，无 B）；零 sender 的 guide 仍到达（证明选择性 chat 过滤不误伤自己的提示）。
- 锁定中 RCON 创建 team/objective(score 7)/sidebar/bossbar → A 的 5 类计数全不变（0 新包）；`player_info` 仍无 B。
- `/register` 认证 #1 → A 收到 `teams` add、objective add、sidebar display、`scoreboard_score {item:B, obj:OBJ, action:0, value:7}`、`boss_bar {action:0}`（UUID `f5cc…`），`player_info add_player` 含 B 与 A。
- `/logout` #1 → 收到 `teams {team, mode:1}`、`scoreboard_objective {action:1}`、`scoreboard_score {item:B, obj:OBJ, action:1}`、19 条 `scoreboard_display_objective {name:""}`（pos 0..18）、`boss_bar {uuid=同 bar, action:1}`、`player_info remove_player` 含 B UUID；所有清除与模型置空对应。
- 锁定中 B 分数 7→9、bossbar 蓝、team 蓝、B 发聊天 → A 的 5 类计数全部不变、聊天未出现 `hello-from-B-while-A-locked`。
- `/login` → team/objective/sidebar/bossbar add 恢复、`scoreboard_score` **value=9**、`player_info add` 含 B。
- **二次 `/logout`** → 再次全类清除（team 1、obj 1、score 1、19 display、bar remove 同 UUID、player_info remove B）；**二次 `/login`** → 再次恢复（team/obj/display/score 9/bar add/player list B）。
- 测试/实现要点：1.17.1 `ScoreboardPlayerUpdateS2CPacket(UpdateMode, String, String, int)` 的 String 顺序为 **(objectiveName, playerName)**（与 1.20.1 相反）；按 1.17.1 字节码 + 首轮 raw 发现并修正（见 §4 调试记录），`Fabric1171AdaptationTest` 反射锁定签名并要求源码清除体含 `ServerScoreboard.UpdateMode.REMOVE`。
- 过滤/清除/恢复相关源码顺序与包名由 `Fabric1171AdaptationTest.task95LockedMetadataFilterClearAndResyncApisExistIn1171` 与 `IsolationSecurityPolicyTest` 守护（真实 1.17.1 类反射：Team/BossBar/Scoreboard/PlayerList/GameMessage/TranslatableText API、`DISPLAY_SLOT_COUNT=19` 等）。

## 6. 默认 void 隔离：仅数据包维度、无 Java 注册、完全冻结（P0 2026-12-25）

- **仅数据包 JSON**：jar 内 `data/unilogin/dimension/void.json`（`type: unilogin:void`，`generator.type: minecraft:flat`，`biome: minecraft:the_void`，`layers: []`，1.17.1 codec 用 `"structures": {"structures": {}}`）与 `data/unilogin/dimension_type/void.json`（1.17.1 codec：`natural:false`、`has_skylight:true`、`min_y:-64`、`height:384`、`logical_height:384`、`infiniburn:"minecraft:infiniburn_overworld"`、`effects:"minecraft:overworld"`，无 1.18+ `monster_spawn_*` 字段）。`grep -n 'Registry.register|DimensionType|DimensionOptions|WorldDimensions' src/main/java` → **无匹配**；Java 中仅用 `RegistryKey.of(Registry.WORLD_KEY, id)` + `server.getWorld(...)`/`getOverworld()` **查找**已由数据包加载的维度（`ProtectionManager.java:126/272/395`、`UniLoginServer.java:1418` 附近），无任何维度/World 注册代码；Java 源码不引用 `void.json`（自动加载）。`Fabric1171AdaptationTest.voidDimensionDatapackUses1171CodecFormat` 守护 JSON 格式。
- **真实服务端加载证据**：启动 `isolationMode=void … isolated in unilogin:void`；raw 实测 `login.worldNames` 含 `["minecraft:overworld","minecraft:the_nether","minecraft:the_end","unilogin:void"]`；join 后 `respawn worldName=unilogin:void gamemode=3`、`position y=100` 网格远点；停服日志 `Saving chunks for level 'ServerLevel[world]'/unilogin:void`、`ThreadedAnvilChunkStorage (void): All chunks are saved`、`ThreadedAnvilChunkStorage: All dimensions are saved`；`server1.out` 0 ERROR / 0 Exception、无 `void-dimension-missing`、无回退 lockdown。
- **默认配置**：fresh `config/unilogin/config.json` 实测 `isolationMode="void"`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`authTimeoutSeconds=60`、`minSubmitIntervalMs=750`、`bcryptCost=12`、密码 6–64；`ConfigAndUtilTest` 覆盖默认 void、显式 lockdown、非法/非字符串/缺失→void+WARN、reload 切换；`IsolationPolicyTest` 覆盖默认/回退。
- **完全冻结（服务端权威）**：`ProtectionManager.enforce` 对 `isolationVoidActive` 会话：任何位置偏差（>0.001）或维度逃离（wrongDimension）**同一 tick 立即纠正**（无 250ms 节流；`voidFrozen` 分支直接 `refreshPositionAndAngles` + `requestTeleport`/跨维 `teleport`），并保持 SPECTATOR（非 SPECTATOR 即强制改回）；`UniLoginServer.onMovePacket` 对 void 会话每个改变位置的包**立即** `requestTeleport(anchor, yaw, pitch)`（不回退 250ms 节流）；`ServerPlayNetworkHandlerMixin#onPlayerMove` 取消所有改变位置的包，**旋转-only 包放行**（允许看视角）；速度/摔落/火/氧气/饥饿/容器/载具/伤害持续清零/拦截；挖掘、放置、使用、攻击、交互、容器、创造背包、丢物品、Tab 补全、非白名单命令、**spectate/abilities/NBT 查询等全部 C2S 拒绝**（§5）。raw 4.6 实测：移动回复 44ms/47ms、连续 3 包 3 纠正、look-only 更新服务端 Rotation、RCON Pos 恒为 spot、gamemode=3、title 不闪断。
- **客户端本地锁移动输入**：`ClientPlayerEntityMixin#tickMovement HEAD cancel` + `KeyboardInputMixin#tick TAIL` 清零四轴/跳/潜行（`ClientAuthState.isInteractionLocked()`），与既有 `MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin` 本地交互锁共同作用；仅 `environment: client` 配置。真实客户端运行时未实测（§8）；目标方法与 refmap 已由 `Fabric1171AdaptationTest` 对 1.17.1 Yarn 类验证。
- **认证后/登出/兜底**：`/register`、`/login` 成功 → `restoreFromVoid` 恢复原 gamemode 并传回保存的原维度/坐标（4.0/4.6：overworld/SURVIVAL，RCON Pos 回主世界，小步移动被接受，overworld chunk 重发）；`/logout` 重锁 → 重新保存当前主世界点、进 void 同 spot/SPECTATOR（4.0/4.6）；超时/kick/disconnect/停服前 `disconnect`/`onPreDisconnectRestore` 先 `restoreFromVoid` 再清 title/actionbar（timeout 4.4、踢出 4.3/4.6 日志 `void isolation: … returned to minecraft:overworld …` 后 `lost connection`）；崩服遗留 void playerdata → `refreshAnchor` 检测 `joinedInVoid` 先 `rescueFromVoid`（overworld 安全出生点 + 非旁观默认 gamemode）再进 void（`IsolationPolicyTest`/代码路径；真实 kill -9 崩服实验未做）。
- **与 `safeSpawn`/`inventoryBackup`**：任一开启时 `effectiveMode` 回退 `lockdown` + WARN（单测覆盖；默认两者关闭，未做组合实机）；对应 pre-void 过滤 `shouldFilterPreVoidOutbound` 返回 false（`voidUsable=false`），不误丢 lockdown 数据。

## 7. 数据库、审计、脱敏与停服（真实服务端数据，最终加固 run）

检查脚本：`D:\Project\UniLogin-scratch\impl-1171-fabric\dbcheck.py`（bundled Python 3，只读 `unilogin.db` + 扫描运行目录；task-95 最终输出 `dbcheck3.out`）。

- 数据库：`config/unilogin/unilogin.db` **86,016 B**；停服后无 `-wal`/`-shm`（WAL checkpoint 完成）；`pragma integrity_check=ok`、`journal_mode=wal`（运行期）；表：`unilogin_accounts`、`unilogin_ip_bans`、`unilogin_meta`、`unilogin_pending_restore`（+ `sqlite_sequence`）；`schema_version=1`、`registration_gate=0`；`ip_bans=0`、`pending_restore=0`。
- 账号（**36** 个一次性账号，含 task-67/task-80/task-95 轮）：全部 `auth_source=OFFLINE`、`uuid=NULL`、`offline_uuid` 已填；`password_hash` **全部 80 字符、`$unilogin$bcrypt-sha256$12$…` 前缀（bad_hash_format=0）**；`failed_attempts=3` 命中错密踢出账号（如 `CMMY1X44FQ`/`UV8D944F51`/`UVAD58E1C5`/`UV1187A7AF` 等），其余 0。
- 审计：`server/logs/unilogin-audit.log` **121 行**合法 JSON；事件 `REGISTER=36, LOGOUT=28, PASSWORD_CHANGE=4, ADMIN_CMD=53`；**无 `LOGIN`、无 `HASH_UPGRADE`/`IDLE_TIMEOUT`**；字段固定（`ts/time/event/level/actor/actorUuid/actorIp/action/target/targetUuid/result/reason/detail`）；敏感键（password/hash/salt/token/secret/key…）出现 **0** 次。
- 明文扫描：对 `server` 运行目录（`config/`、`logs/`、`unilogin.db`、`unilogin-audit.log`、`server1.out/err` 等 22 个文件；排除 `libraries/world/mods/versions/.fabric`）搜索本次所有一次性测试口令（含 `MetaPass!2345`）→ **0 命中**；`server1.out`/`server1.err` 无口令/哈希/盐/私钥。
- 配置：fresh 首启生成 `config.json` 4,425 B；task-95 timeout fixture 用 PowerShell `ConvertTo-Json` 改写 `authTimeoutSeconds` 10→60 后格式变为 10,184 B（仅缩进/序列化差异）；`dbcheck` 读回值仍为 `isolationMode=void`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`authTimeoutSeconds=60`、`minSubmitIntervalMs=750`、`bcryptCost=12`、密码 6–64；无任何测试口令或密钥。
- 停服：RCON `unilogin reload` + `stop` → `[UniLogin] stopped; sessions cleared=0` → 保存 `unilogin:void` → `Thread RCON Listener stopped`；JVM 退出，`server1.err` 0 B；`server1.out` 473 行、0 ERROR/Exception。

## 8. 功能对照（任务书 / 契约 / UX 标准 / 用户 2026-12-25 新口径 / task-80 + task-95 安全）

| 要求 | 状态与证据 |
| --- | --- |
| 1.17.1 + Fabric Loader 0.16.x + Fabric API 真实版本 + Loom/Yarn + Java17/major61；唯一命名 jar；不 shade MC/Fabric API；flat 依赖 | ✅ 真实 clean build + 服务端启动；major 61；jar 条目统计；运行库扁平 |
| BCrypt-SHA256（75 字符策略、cost12、不 trim、LOGIN 不套新密码策略、Fail-Closed） | ✅ `SecurityKATTest`；真实 DB 80 字符 `$unilogin$bcrypt-sha256$12$`；fail3/command 错密路径 |
| RSA-2048 OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM、nonce 一次性/防重放、单在途/冷却/有界池、无 `Thread.sleep` | ✅ `ProtocolVectorsTest`/`NonceLedgerTest`/安全 KAT；raw full 真实加密提交 |
| 注册/登录/改密/登出/注销/管理员/别名/权限 | ✅ command main 26/26（`/unregister` 默认禁用拒绝）；管理命令/别名矩阵与 OP4 权限由 JUnit 覆盖，未逐条实机 |
| 账号临时封禁/IP 注册限制/IP 会话/代理护栏/Fail-Closed | ✅ 单测 + DB 路径 + 真实回环告警；未做真实 IP 封禁/代理转发 E2E（§9） |
| SQLite WAL/只读池/写串行/停服排空/多 JDBC | ✅ SQLite 真实服务端 + `DatabaseTest`；H2/MySQL/MariaDB/PostgreSQL 仅依赖打包与单测路径（§9） |
| 审计日志/脱敏/控制台无明文 | ✅ 121 行审计、敏感键 0、明文扫描 0 |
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
| **task-95：`/logout` 重锁主动清除 Team/Scoreboard(sidebar)/BossBar；锁定期他人元数据过滤；认证 resync；反复** | ✅ §5.1：raw95 **21/21**（初始 locked 0 meta、他人 B 不进 player list；锁定中创建/改分/改色/他人聊天 0 新包；logout 收到 Team remove/objective remove/score remove/19 display clear/精确 UUID BossBar remove/移除 B；login 恢复含 score 9 + B；二次 logout/login 再清再恢复）；`Fabric1171AdaptationTest`（12 项）反射 1.17.1 Team/BossBar/Scoreboard/PlayerList/GameMessage API + 源码顺序/内容断言；`IsolationSecurityPolicyTest` 3 项覆盖 LOCKED_INFO 表 |
| **chat `/login` 第 3 次错密必须 KICK25 + disconnect** | ✅ fail3 8/8：`KICK(25)` 帧 `05554c474e00010500190000000000000000` + disconnect `Too many failed password attempts…`；vanilla 无 hello 路径按契约只 disconnect；actionbar 真实 attempts 3→2→1（4.6） |
| 默认 `isolationMode=void`（lockdown 显式可选）/`chatReminderDisplay=title`/`chatReminderIntervalSeconds=10` 写入生成 config 并参与 reload | ✅ 生成文件实测；reload 实测（timeout、display=chat/0、lockdown 切换）；`ConfigAndUtilTest` |
| API/事件、TrueUUID 保守 SPI、在线模式/LAN 默认、防顶号/大小写、资源清理 | ✅ 继承核心 + `ApiSignatureTest`/`I18nAuditApiTest`/DB 单测；TrueUUID 反射桥（1.17.1 无上游构建，默认保守）；**未实机（§9）**；`unilogin reload` 实测；停服 sessions cleared |

## 9. 未验证项、已知限制与偏差（如实声明）

1. **真实 Minecraft 1.17.1 Fabric 客户端：未执行/UNVERIFIED。** 只验证了 dedicated server + raw 协议客户端；`LoginScreen` GUI 渲染（标题/眼睛图标/独立显隐/tooltip/Time+Attempts 位置/854×480/Esc 不可关/绿字外观）、客户端 title/subtitle/actionbar 的视觉观感、本地移动锁（`ClientPlayerEntityMixin`/`KeyboardInputMixin`）与既有本地交互锁的运行时行为均**没有真实客户端截图或实机证据**。task-95 的 Team/Scoreboard/BossBar 清除与恢复由 raw 状态化探针在协议模型层验证（收到 remove/空 display/score remove/bar remove 且新包被过滤、auth 重新收到 add/score/display/bar/player_info），**未在真实 1.17.1 客户端目视确认 sidebar/队伍颜色/BossBar 消失与恢复**；真实客户端是否在收到 remove 后残留 UI 属客户端实现（与 1.20.1 真客户端已验证的 `bbc946f` 同协议语义），建议 `client-e2e` 用 1.17.1 客户端复测。已做：1.17.1 真实 Yarn 类反射目标/描述符/refmap（`Fabric1171AdaptationTest` 12 项）、策略测试、服务端权威侧 raw 全流程（含安全探针与正对照）。特别关注 pre-void 过滤后真实客户端进入 void 的加载过渡、返回主世界 chunk 重发（raw 81/121 chunk）与 task-95 的 Tab/sidebar/BossBar 视觉。
2. **客户端本地移动锁运行时**：仅编译+refmap+target 反射；`tickMovement` 取消在真实客户端与 GUI 键入/传送动画的兼容性未实测。服务端冻结已由 raw+RCON 证明，即使本地锁失效也不会移动。
3. **C2S 全量守卫的 raw 覆盖范围**：raw 实测了 SpectatorTeleport（单发/30 连发/正对照）与 9 类其它被拒包（abilities、query block/entity NBT、arm swing、close window、advancement tab、recipe book、resource pack status、pong）；其余 39 个 deny/guarded handler 的覆盖由 `Fabric1171AdaptationTest` 反射真实 1.17.1 handler 集合 + 源码 `@Inject` 存在性 + 策略表精确断言证明，未对每个包逐个 raw 发送。`CustomPayloadC2SPacket` 保留允许（鉴权通道/通道注册需要）；其他 Mod 自定义通道由对应 Mod 负责。
4. **void 组合与崩服**：`safeSpawn`/`inventoryBackup` 与 void 同时开启仅单测回退 lockdown + WARN，未在 void 模式组合实机；kill -9 / 强杀遗留 `unilogin:void` playerdata 的救援只有单测/代码路径，**未做真实 kill -9 实验**；真实客户端断开路径未验（raw 断开/踢出/超时已验）；多未认证玩家同时在 void 的互不可见性未双开实机（UUID 网格 512 格由 `IsolationPolicyTest` + log 坐标佐证）。Tab 在锁定 void 时仅发送自己的 `player_info`（raw95：addedNames 仅 A，/logout 后 remove_player B，/login 后重新 add B）；显式 lockdown 不隐藏他人（旧行为）。
5. **在线模式/签名/TrueUUID**：服务端以 `online-mode=false` 运行；1.17.1 无签名聊天；`PREMIUM_VERIFIED`/自动登录/正版改名/TrueUUID 反射仅代码与单测路径，未实机。自动/豁免玩家在 pre-void 过滤中的 gating 有单测（EXEMPT/未锁定不过滤），但无真实 auto-login 实机。
6. **跨加载器（1.17.1 Fabric ↔ 1.17.1 Forge）**：本分支未端到端实测；同版本共用协议 v1 字节/Schema v1；1.17.1-Forge 由并行子代理实施，不声称已互通或对方已含同等安全修复。
7. **数据库后端**：SQLite 实机；H2/MySQL/MariaDB/PostgreSQL 仅打包与代码/单测路径（无真实实例）；未测试连接池保活/多后端迁移。IP 维度封禁、真实代理转发、LAN、防顶号双开、OP4 全命令矩阵未逐条实机（单测/静态覆盖）。
8. **raw 客户端非真实客户端**：由 `minecraft-protocol` 构建，不渲染画面、不运行原版 GUI；其 `settings` 语言包需脚本显式发送（1.17.1 库不自动发）；`hello locale` 初始中文与迟到刷新的 raw 证据有效，但真实客户端何时发送 `ClientSettings` 由真实客户端决定，逻辑已覆盖两种到达时机。
9. **标准副本状态**：`docs/UX_STANDARD.md` 已同步 main `02e2c49`（含默认 `void` + 数据包维度 + 移动完全冻结 + actionbar/10 语种/迟到 locale 口径）；`docs/contracts/` 为冻结基线 `406c08b` 原文副本（未私改）。main 的安全审计结论见 `main@0dc4501`（本分支未改 main）。版本号/环境差异均已在 README 说明。
10. **构建网络**：首次依赖经临时本机代理下载；最终 clean build 用 `--offline`（缓存已热）；未在全新空 Gradle 缓存上从零重下全部依赖。`gradlew`/wrapper jar 已入库。
11. **1.17.1 与 1.18.2/1.19.4 的已知版本差异**：`natural:false`、`min_y:-64`、`height:384`、`infiniburn` 无 `#`、`structures` 对象格式均经 1.17.1 codec 核对并在真实服务端加载成功；`level-type=minecraft\:flat` 的世界在本机实际生成看起来像普通地形（spawn y≈72–81），与 void 无关；void 为空 flat 维度，raw 验证了 81 个 void chunk 下发、0 spawn_entity、RCON void 坐标，但未用真实客户端做 17³ 方块/实体目视计数。
12. **P1-2 的极端回退**：若 void 维度缺失或进入失败（`isolationVoidFailed`），过滤立即停止并回退 lockdown；但若在该失败发生前已有包被丢弃，理论上该异常回退会话可能缺少部分初始地图数据（正常部署的 `unilogin:void` 数据包已实测加载；维度缺失由 `warnOnce` 明确告警）。未做该异常路径的真实客户端实测。
13. **task-95 边界**：锁定 void 时仅过滤其他玩家的 Team/Scoreboard/BossBar/DeathMessage/Tab header/聊天/join-leave 与 player list 条目；服务端全局聊天（零 sender，如控制台 `/say`）与 `GAME_INFO`/UniLogin 自身消息保留（避免误伤 guide/错误/绿字）；`CustomPayload` 与非原版其它 Mod 通道仍放行（见第 3 条）。`hideOtherPlayersInList`/clear/resync 仅 void 生效；显式 lockdown 无此隐藏（旧行为）。raw95 用 RCON `team/scoreboard/bossbar` 命令构造真实状态；未测试多于 2 名玩家/多队伍/多 BossBar 的复杂组合（逻辑遍历全部 `getTeams()/getObjectives()/getAll()`，单测仅断言 19 槽与 API 形状）。初始 locked 时玩家列表只有自己（raw95 仅断言 B 不出现、自身出现；未另外用真实客户端目视 Tab）。`resync…AfterAuth` 对 auto/EXEMPT 路径不触发（`finalizeAuthSuccess` 仅认证成功路径；auto 路径也走 finalizeAuthSuccess，见源码）。

## 10. 复现步骤与证据清单

```powershell
# 1) 构建（JDK 17；依赖缓存已热时可加 --offline）
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
$w = 'D:\Project\UniLogin-worktrees\1.17.1-Fabric'
& "$w\gradlew.bat" -p $w clean build --offline --no-daemon --console=plain
# 产物：$w\build\libs\UniLogin-1.0.0-1.17.1-Fabric.jar
#       sha256 a9616a749a3827068b9b526e384a811f442bf1875f67c46bed32ac49236d15cb（21,797,154 B）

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
node "$sc\client\raw95-1171.js"                                           # 21/21（task-95 状态化 Team/Scoreboard/BossBar/PlayerList）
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

- 构建：`impl-1171-fabric\t95-final-build.log`（task-95 最终 clean build / 93 tests）、`t95-build3.log`（服务端实测 jar 构建）、`t95-build1/2.log`、`t95-compile1.log`、`t95-test1.log`；task-80 `sec-build1–4.log`；task-67 `final-build2.log`、`build1.log`–`build4.log`
- 测试 XML：`worktree\build\test-results\test\TEST-*.xml`（14 suites / 93 tests）
- 服务端：`impl-1171-fabric\server1.out`（473 行；0 ERROR/Exception；48 行 void isolation）、`server1.err`（0 B）、`server\logs\latest.log`、`server\logs\unilogin-audit.log`（121 行）、`server\config\unilogin\config.json`、`server\config\unilogin\unilogin.db`（停服后 86,016 B）
- **task-95 最终 PASS 结果 JSON（`results\`，21-18…21-21）**：`raw95-1171-meta-clear-resync-2026-12-24T21-18-24-355Z.json`（21）、`audit-sec1171-isolation-2026-12-24T21-19-08-966Z.json`（26）、`raw1171-full-2026-12-24T21-19-09-432Z.json`（23）、`command-cmd1171-main-main-2026-12-24T21-19-20-822Z.json`（26）、`command-cmd1171-fail3-hello-fail3-2026-12-24T21-19-38-627Z.json`（8）、`ux1171-title-actionbar-locale-2026-12-24T21-19-57-752Z.json`（32）、`ux1171-void-freeze-actionbar-attempts-2026-12-24T21-20-11-323Z.json`（29）、`ux1171-chat-zero-lockdown-ghost-2026-12-24T21-20-58-054Z.json`（17）、`command-cmd1171-timeout-hello-timeout-2026-12-24T21-21-12-856Z.json`（4）
- task-80 轮 PASS 结果（旧 jar `3f8a84c7…`，保留）：`…19-27…`、`…19-28…`、`…19-29…`、`…19-30-53-006Z.json`；task-67 轮：`…18-46…` 等；失败/调试 JSON 保留：`raw95-…21-12-41-006Z.json`、`…21-14-07-285Z.json`（1.17.1 score 构造器参数序 19/21 的首轮）
- task-95 最终 raw 日志（`logs\`）：`raw95c.out`、`t95-audit-sec.out`、`t95-raw-full.out`、`t95-cmd-main.out`、`t95-fail3.out`、`t95-timeout.out`、`t95-ux-title.out`、`t95-ux-void.out`、`t95-ux-modes.out`；`raw95.out`/`raw95b.out`（首轮 19/21 调试）、task-80 的 `audit-sec2.out`/`regress-*.out`、task-67 的 `ux-*.out` 保留在同目录
- 工具：`client\lib1171.js`、`client\raw95-1171.js`、`client\audit-sec1171.js`、`client\ux-{title,void,modes}1171.js`、`rcon\Rcon.java|class`、`dbcheck.py`、`dbcheck3.out`、`fabric-api-modrinth-0.46.1+1.17.jar`
- 未执行/未通过项：见 §9（真实 1.17.1 客户端 GUI/视觉/本地移动锁/void 画面/Task-95 元数据清除目视、kill -9 崩服救援、void 组合、真实数据库后端、在线模式/TrueUUID、跨加载器 1.17.1、真库/代理/OP 全矩阵、逐包 raw C2S 发送等）。
