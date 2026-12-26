# 26.4.1-Fabric — 验证记录（真实执行证据）

> 分支：`26.4.1-Fabric`（独立 orphan）；契约基线：`main@406c08b`（`docs/contracts/` 逐文件副本，SHA-256 与 main 一致）；体验增补：`docs/UX_STANDARD.md`（main@83dac79，副本一致）+ `docs/RETROFIT_CHECKLIST.md`（main 副本）。
> 日期：2026-12-25（Asia/Shanghai）。作者/提交者：Codfish789 <codfish@codfish.top>。
> 所有命令都在本机真实执行；本文件只记录实际观察到的结果，未执行项明确列出。
>
> **2026-12-25 task-110 retrofit 更新**：§1–§10 为 task-61 初始移植记录（74 tests、默认 lockdown）；**§11 为 retrofit 最新状态**（83 tests、jar `82EE73F5…`、默认 void + 冻结、actionbar/167 键、安全加固）；**§12 为 task-152 真实 dev 客户端 + dedicated 服运行期验证**（2026-12-26；发现认证后 `LevelLoadingScreen` 缺陷，见 §12.4）；**§13 为 task-160 修复该 P0 并真客户端复测通过**（新 jar `B984F416…`，见 §13）；冲突处以 §11/§12/§13 为准。

## 1. 初始移植结论摘要（task-61；最新状态见 §11）

| 验证项 | 结果 | 证据 |
| --- | --- | --- |
| MC 26.4.1 / Fabric 工具链可用性 | **PASS**（26.4.1 为真实最新 release，Java 25；Fabric Loader 0.20.1 / Fabric API 0.170.1+26.4.1 / Loom 1.20.2；无 Yarn/intermediary，改 Mojang 官方名） | §2 |
| `./gradlew clean build`（wrapper 入库） | **PASS**（初始 74 tests；retrofit 后 83 tests，新 jar 见 §11） | §3、§11 |
| 字节码 / 打包 | **PASS**：`UniLoginFabric.class` major **69**（Java 25）；不 shade MC / Fabric API；SQLite/MySQL/MariaDB/PostgreSQL/H2/Hikari/BCrypt flat；含 `fabric.mod.json`、mixin 配置、10 语种、`unilogin:void` JSON | §3 |
| 自动化测试 | 初始 12 套 74 tests → retrofit 后 **13 套 83 tests**，0 failures / 0 errors / 0 skipped | §4、§11.2 |
| Mixin 目标静态校验 | 初始 41 checks → retrofit 后 **56 checks / 0 failures** | §5、§11.2 |
| 真实 Fabric 26.4.1 Dedicated Server（JDK 25） | **PASS**：mod 加载、bootstrap/hooks、SQLite ready、`Done`、`unilogin:void` 维度加载并保存、RCON 管理员命令、优雅停服、0 ERROR/Exception | §6、§11.3 |
| 配置/数据库/审计 | **PASS**：`config.json`、SQLite WAL、schema v1 四表、`unilogin-audit.log` | §6.4、§11.3 |
| **raw 协议 E2E / 真实客户端** | **UNVERIFIED**（见 §8、§11.4） | — |

## 2. 工具链侦察（2026-12-25，真实网络探针）

本机：Windows 11 x64；系统默认 `java` = 26.0.2.1；已安装 `C:\Program Files\Java\jdk-25.0.4.1`（另有 8/11/17/21/26）。Gradle 9.9.4 wrapper。`scratch/probe-2641` 为本次侦察目录（不提交）。

| 探测 | 结果（原始值摘要） |
| --- | --- |
| Mojang `version_manifest_v2.json` | `latest.release = 26.4.1`（2026-12-17T14:36:40Z）；有 `26.4`、`26.4.1-rc-1..4` 等版本 |
| Mojang `26.4.1.json` | `javaVersion = {component: java-runtime-epsilon, majorVersion: 25}`；`downloads` 仅 `client`、`server`（**无 `client_mappings`/`server_mappings`**）；client 42,629,497 B / sha1 `c51ee711a01fe08367403248f57ab6be85b372ac`；server 64,187,408 B |
| 下载 client.jar 检查 | 35,199 entries；含 `net/minecraft/server/level/ServerPlayer.class`、`net/minecraft/server/network/ServerGamePacketListenerImpl.class`、`net/minecraft/client/gui/screens/Screen.class` 等 **Mojang 官方名** → 26.4.1 jar 未混淆 |
| Fabric meta `/v2/versions/game` | 首位 `26.4.1 stable=True` |
| Fabric meta `/v2/versions/loader/26.4.1` | 首位 `loader=0.20.1 stable=True`（`intermediary=0.0.0`） |
| Fabric meta `/v2/versions/yarn/26.4.1` | **空**（无 Yarn）；Yarn maven metadata 最后版本 `1.21.11+build.6` |
| Fabric meta `/v2/versions/intermediary/26.4.1` | `0.0.0 stable=True` |
| Fabric API maven metadata | 含 `0.170.0+26.4.1`、`0.170.1+26.4.1`（选用 0.170.1）；networking-api-v1 6.4.11、command-api-v2 4.0.6、message-api-v1 7.1.5、lifecycle-events-v1 4.1.16 |
| Loom 插件 metadata | 旧 id `fabric-loom` 与新 id `net.fabricmc.fabric-loom` 均到 1.20.2；`1.20-SNAPSHOT` 亦存在 |
| 官方 Fabric 示例模组 HEAD（GitHub raw） | `minecraft_version=26.4.1`, `loader_version=0.20.1`, `loom_version=1.20-SNAPSHOT`, `fabric_api_version=0.170.0+26.4.1`；build.gradle 用 `id 'net.fabricmc.fabric-loom'`、无 `mappings` 行；`options.release = 25`；Gradle wrapper `9.9.4` |
| 构建实际选用 | Loom **1.20.2**（`net.fabricmc.fabric-loom` 发行版）、MC 26.4.1、loader 0.20.1、Fabric API 0.170.1+26.4.1、Gradle 9.9.4、JDK 25 toolchain / release 25 |

**网络说明**：任务给的代理 `http://127.0.0.1:7897` 在本次构建期间未监听；`~/.gradle/gradle.properties` 仍配置该代理，导致插件解析 `Connection refused`。构建时用命令行覆盖 `-Dhttps.proxyHost= -Dhttp.proxyHost= -Dhttps.proxyPort= -Dhttp.proxyPort= -Dhttp.nonProxyHosts=* -Dhttps.nonProxyHosts=*` 直连，未修改用户级/仓库代理配置。首次依赖解析约 7m42s，后续构建 15–46s。

## 3. 构建与产物（task-61 初始构建；retrofit 后见 §11.2）

```powershell
# cmd: JAVA_HOME=C:\Program Files\Java\jdk-25.0.4.1
gradlew clean build --console=plain
```

初始移植：`BUILD SUCCESSFUL`；产物 `build/libs/UniLogin-1.0.0-26.4.1-Fabric.jar`（21,701,295 B，sha256 `D9A9DA38…`，java major 69）。jar 检查：无 `net/minecraft/*`、无 `net/fabricmc/fabric/*`；SQLite/MySQL/MariaDB/PostgreSQL/H2/Hikari/BCrypt flat（`org/sqlite/` 187、`com/mysql/` 1108、`org/mariadb/` 331、`org/postgresql/` 534、`org/h2/` 1108、`com/zaxxer/` 84、`at/favre/` 87）；`fabric.mod.json`（mod_id 展开、minecraft 26.4.1、java >=25）、`unilogin.mixins.json`、`unilogin.client.mixins.json`、10 语种、`data/unilogin/dimension/void.json`、`dimension_type/void.json` 均在。
（retrofit 后 jar 大小/SHA 见 §11.2，当前为准。）

## 4. 自动化测试（task-61：12 套 74；retrofit：13 套 83，见 §11.2）

`gradlew test --rerun-tasks --console=plain` 真实执行通过；JUnit XML 汇总。初始 12 套：`ApiSignatureTest` 4、`I18nAuditApiTest` 7、`ClientResetPolicyTest` 4、`ClientViewPolicyTest` 7、`ReminderStyleTest` 4、`ConfigAndUtilTest` 10、`DatabaseTest` 11、`IsolationPolicyTest` 4、`NonceLedgerTest` 5、`ProtocolVectorsTest` 9、`RestoreCodecTest` 3、`SecurityKATTest` 6 = 74。这些是纯 JVM 测试（不加载 Minecraft），不能替代 Minecraft 内玩家路径实机验证。

## 5. Mixin 目标静态校验（初始 41/41；retrofit 后 56/56，见 §11.2）

`tools/verify_mixin_targets.py` 解析 `@Mixin` / `@Inject(method=...)` / `@Shadow`，用 `javap` 对照 26.4.1 client jar 校验目标方法存在且参数表匹配。
初始覆盖：`PlayerManagerMixin`（`placeNewPlayer`）、`ServerPlayNetworkHandlerMixin` 27 个处理器、`MinecraftClientMixin`（`startAttack/continueAttack/startUseItem`）、`ClientPlayerInteractionManagerMixin`（`startDestroyBlock/continueDestroyBlock/destroyBlock/useItemOn/useItem/attack/interact`）、`GuiMixin`（`Gui.screen()/setScreen(Screen)`）→ 41 checks / 0 failures。

## 6. 真实 Fabric 26.4.1 Dedicated Server（task-61 初始 smoke；retrofit 后见 §11.3）

### 6.1 启动日志（task-61）

`Loading 44 mods`（含 `unilogin 1.0.0`、Fabric API 0.170.1+26.4.1）；`[UniLogin] Fabric 26.4.1 bootstrap`、`hooks registered`、`initialized … storage=SQLITE (ready)`、`Starting minecraft server version 26.4.1`、`Done (2.634s)`、`Saving chunks … unilogin:void`；`ERROR|Exception|Caused by|Failed` = 0；Mixins 0.8.7（sponge-mixin 0.17.5）。

修复过程（真实失败→修复→通过）：① 首启 `Registry loading errors … unilogin:void: No key has_ender_dragon_fight` → 更新 dimension_type JSON（`default_clock`、`has_ender_dragon_fight:false`、新 `bed_rule`）后通过；② 二启 `UnsupportedOperationException: Invalid argument type: string()` 于 `Commands.argument(StringArgumentType.greedyString())` → 26.4.1 改用 `net.minecraft.commands.arguments.StringArgument.greedyString()/getString()` 后通过。

### 6.2 RCON 管理员命令（task-61）

`unilogin help` → 帮助文本；`unilogin reload` → `Configuration and language files reloaded.`；`list` → 0 players；`unilogin info Notch` → `Target player or account not found.`（写审计 WARN/DENIED/ERR_TARGET_NOT_FOUND）。

### 6.3 优雅停服（task-61）

RCON `stop` → `[UniLogin] stopped; sessions cleared=0` → 保存 → `EXITCODE=0`。

### 6.4 落盘文件（task-61）

`config/unilogin/config.json`（默认 `authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`isolationMode` 初始为 `"lockdown"`，retrofit 后改为 `"void"` 见 §11.3）；SQLite `journal_mode=wal`、四表（`unilogin_accounts/unilogin_ip_bans/unilogin_meta/unilogin_pending_restore`）、`schema_version=1`、`integrity_check=ok`；`logs/unilogin-audit.log` JSONL。

## 7. 26.4.1 API 迁移清单（相对 1.21.11-Fabric 参考实现，task-61）

源码由 `1.21.11-Fabric` HEAD 做文件级移植（无 merge/rebase；独立 orphan），按 26.4.1 jar 的 `javap` 与编译错误逐项修正：

- **映射**：Yarn → Mojang 官方名（`ServerPlayerEntity→ServerPlayer`、`ServerWorld→ServerLevel`、`MinecraftClient→Minecraft`、`Text→Component`、`Identifier`、`GameMode→GameType`、`NbtCompound→CompoundTag`、`PlayerScreenHandler→InventoryMenu` 等 90+ 导入）。
- **网络**：`CustomPayload.Id→CustomPacketPayload.Type<T>` + `type()`；`PacketCodec→StreamCodec.ofMember`；`PayloadTypeRegistry.playC2S()/playS2C()→serverboundPlay()/clientboundPlay()`；`RegistryByteBuf→RegistryFriendlyByteBuf`；`ServerPlayNetworking.registerGlobalReceiver(ID, (payload, context) -> …)` 的 `context.player()/server()`。
- **命令/权限**：`CommandSourceStack.sendFeedback→sendSuccess`；`Commands.getDispatcher()` 移除 → 缓存 callback 的 dispatcher；权限改 `net.minecraft.server.permissions.PermissionSet`/`Permissions.COMMANDS_*`/`CommandSourceStack.permissions()`/`ServerPlayer.permissions()`；`StringArgumentType→StringArgument`（26.4.1 `SerializableArgument` 体系）。
- **玩家/世界**：`getUuid→getUUID`、`getEntityWorld→level()`、`getIp→getIpAddress`、`getYaw/getPitch→getYRot/getXRot`、`getRegistryKey→dimension()`、`ResourceKey.getValue→identifier()`、`getOverworld→overworld()`、`getRespawnData().pos()`、`getHeight(Heightmap.Types,…)`、`getMinY()`；`teleport(ServerLevel,…)→teleportTo(...)`；`requestTeleport→teleport`、`sendPacket→send`；`setVelocity→setDeltaMovement`。
- **容器/背包**：`playerScreenHandler→inventoryMenu`、`currentScreenHandler→containerMenu`、`networkHandler→connection`、`closeHandledScreen→closeContainer`、`getCursorStack/setCursorStack→getCarried/setCarried`、`syncState→sendAllDataToRemote`、`sendContentUpdates→broadcastChanges`、`Inventory.clear→clearContent`、`markDirty→setChanged`、`readData/writeData→load/save`（新 `TypedInputList/TypedOutputList`）。
- **NBT/存储**：`NbtIo.readCompound→NbtIo.read`、`TagValueOutput.create→createWithContext` + `buildResult()`、`put→store`、`getListAppender→list`、`TagValueInput.create(...)` + `read/listOrEmpty`、`ProblemReporter.EMPTY→DISCARDING`、`getRegistryManager→registryAccess()`；`Tag.COMPOUND_TYPE`→`instanceof CompoundTag`。
- **实体状态**：`Abilities.allowFlying→mayfly`、`sendAbilitiesUpdate→onUpdateAbilities`、`getHungerManager→getFoodData`、`setSaturationLevel→setSaturation`、`getFireTicks/setFireTicks→getRemainingFireTicks/setRemainingFireTicks`、`getAir/getMaxAir/setAir→getAirSupply/getMaxAirSupply/setAirSupply`、`getAttacker/setAttacker→getLastHurtByMob/setLastHurtByMob`、`interactionManager→gameMode`、`player.gameMode.getGameMode()→player.gameMode()`、`changeGameMode→setGameMode`、`getDefaultGameMode→getDefaultGameType`。
- **聊天**：`ChatFormatting.byCode→getByCode`、`isColor()` 移除（以 ordinal < OBFUSCATED 判定）、`Style.withUnderline→withUnderlined`、`Text.asOrderedText→Component.getVisualOrderText`；`PlayerChatMessage.getContent()→signedContent()`；`ClickEvent.RunCommand`/`HoverEvent.ShowText` 不变。
- **GUI**：`Screen.render(DrawContext,mouseX,mouseY,delta)→extractRenderState(GuiGraphicsExtractor)`；`GuiGraphics→GuiGraphicsExtractor`；`AbstractWidget.renderWidget→extractWidgetRenderState`；`appendClickableNarrations→updateWidgetNarration`；`fill/drawCenteredTextWithShadow→GuiGraphicsExtractor.fill/centeredText`；`Screen.client/textRenderer→minecraft/font`；`close()→onClose()`、去掉 `getNarratedTitle()`；`Button.Builder.dimensions→bounds`、`Tooltip.of→Tooltip.create`、`EditBox.setText/getText→setValue/getValue`、`addDrawableChild→addRenderableWidget`、`visible→setVisible`；`KeyInput→KeyEvent`、`Click→MouseButtonEvent`、`InputWithModifiers.isEscape()/isConfirmation()/isCycleFocus()`；去除 `org.lwjgl.glfw.GLFW` 编译依赖（仅 Space 用 keycode 32）。
- **客户端会话/屏幕**：`Minecraft.currentScreen→gui.screen()`、`Minecraft.setScreen→gui.setScreen()`；`getNetworkHandler→getConnection()`；`options.language→options.languageCode`；`isOnThread→isSameThread`；`disconnect(Component)`→`Connection.disconnect(Component)`/`Minecraft.disconnect(Screen, boolean)`；弹窗守卫改为 `GuiMixin`（`Gui.setScreen`）；`doAttack→startAttack`、`handleBlockBreaking→continueAttack`、`doItemUse→startUseItem`；`ClientPlayerInteractionManager→MultiPlayerGameMode`（`attackBlock→startDestroyBlock`、`updateBlockBreakingProgress→continueDestroyBlock`、`breakBlock→destroyBlock`、`interactBlock→useItemOn`、`interactItem→useItem`、`attackEntity→attack`、`interactEntity(AtLocation)→interact`）。
- **数据包**：`ServerboundMovePlayerPacket.changesPosition→hasPosition`、`ServerboundCommandSuggestionPacket.getCompletionId→id()`、`ServerboundClientInformationPacket.options().language()→information().language()`、`ServerboundUseItemOnPacket.getBlockHitResult→hitResult()`；Mixin `@Inject` 目标方法名全部改为 26.4.1 名称。
- **维度数据**：`data/unilogin/dimension_type/void.json` 适配 26.4.1 schema；`data/unilogin/dimension/void.json`（flat + `minecraft:the_void` + `layers: []`）不变。

## 8. 未验证项与限制（task-61 视角；retrofit 更新见 §11.4）

- **raw 协议 E2E**：未执行。现有 `minecraft-protocol@1.68.0`/`minecraft-data` 仅支持到 26.1，无 26.4.1 协议数据。
- **真实 26.4.1 客户端**：未启动；GUI/标题/提醒/ghost 本地锁/lockdown+void/玩家命令/防顶号均未实机验证（仅编译+单测/静态校验）。
- **跨加载器 26.4.1**：无 Forge/NeoForge 26.4.1 分支，未验证。
- **TrueUUID / 多 JDBC 后端实机**：未验证（代码与纯 Java 测试覆盖；默认 SQLite 已实机验证）。
- **void 玩家行为**：数据维度已由真实服务端加载/保存，但未实际传送玩家；`lockdown` 与 `void` 玩家行为未实机验证。
- **pending_restore/inventoryBackup/safeSpawn、防顶号、IP 会话/代理/TL**：纯 Java/策略测试；真实玩家连接未验证。

## 9. 复现命令

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.4.1'
.\gradlew.bat clean build --console=plain
.\gradlew.bat test --rerun-tasks --console=plain
Get-FileHash build\libs\UniLogin-1.0.0-26.4.1-Fabric.jar -Algorithm SHA256
python tools\verify_mixin_targets.py
# Dedicated server smoke: scratch/probe-2641/server（Fabric Loader 0.20.1 + Fabric API 0.170.1；JDK 25）
```

## 10. 与契约/UX 标准的偏差（task-61 视角）

主契约无偏离；按 UX_STANDARD 增补 `isolationMode`/`chatReminderIntervalSeconds`/`chatReminderDisplay`、void 数据 JSON、title/subtitle/actionbar 键（167 键/语种）；26.4.1 特有适配见 §7。retrofit 更新见 §11.5。

---

## 11. Retrofit（task-110，2026-12-25）— 最新状态

> 按 main `docs/RETROFIT_CHECKLIST.md` 与 1.20.1-Fabric / 1.21.1-Fabric 最终标准（含 task-71/73/76/81/82/84/91/97）对 26.4.1-Fabric 做 retrofit。**以下为当前状态，与上文冲突处以本节为准**。

### 11.1 变更摘要

| 项 | 状态 |
| --- | --- |
| actionbar + 10 语种 167 keys | 已实现；`unilogin.reminder.actionbar`（灰标签 `&7`、金粗数字 `&6&l`、深灰 `&8` 分隔），subtitle 10 语种去掉秒数；zh：`剩余时间：{seconds} 秒 · 剩余次数：{attempts}`；`ReminderStyle.remainingAttemptsForDisplay` 取真实 `remainingAttempts`（Register/Login 均显示，初始 3=config.auth.maxFailuresPerConnection；错密后立即刷新）；颜色/字体走 `ChatFx`（26.4.1 `Component`/`Style` 编译通过）。 |
| 迟到 locale 三件套 / no-hello | `onClientLocale` 比较有效显示 locale；仅在 `UNAUTHENTICATED && UI_CHAT && titleShown && persistent && reminderOn` 时 `sendPersistentTitleStart` 重发 title+subtitle+actionbar（不重置 authDeadline/attempts、不重发 guide）；no-ClientHello 宽限后走同一 `sendPersistentTitleStart`（不依赖 `s.hello`）。 |
| 默认 void + 纯 datapack | `UniLoginConfig`/`IsolationPolicy` 来自 1.21.1 最终版：默认/缺失/非法→`void`（显式 lockdown 保留；safeSpawn/inventoryBackup 回退 lockdown+WARN）；`unilogin:void` 仍仅 `data/unilogin/{dimension,dimension_type}/void.json`（无 Java 注册/无原版维度）；真实 26.4.1 启动与停服日志证明该维度被数据包加载器加载并保存。 |
| 移动完全冻结 | 服务端：`ProtectionManager.enforce` 每 tick `voidLock` 分支（`1e-4`、不节流、保留 look 并更新 anchor 朝向，`snapTo`+`connection.teleport`，清速度/fall/onGround）；`UniLoginServer.onMovePacket` void 下无 250ms 节流即时回锚，look-only 放行（`onLookPacket` 同步锚点朝向）；显式 lockdown 保留旧 250ms 节流。客户端：`LocalPlayerInputMixin` 在 `aiStep` HEAD、`ClientInput.tick()` 之后（`INVOKE ... shift=AFTER`）、TAIL 三处清 `keyPresses=Input.EMPTY`、`moveVector=Vec2.ZERO`（`ClientInputAccessor`）、`xxa/zza=0`、速度=0、`setShiftKeyDown(false)`、取消 sprint；鼠标视角、GUI/聊天键盘不动（`ClientPlayerInteractionManagerMixin` 的交互锁保留）。 |
| spectate / C2S allowlist | **deny-by-default**：`ServerPlayNetworkHandlerMixin.shouldHandleMessage`（RETURN 注入，保留 vanilla 阶段检查）对 locked 玩家只放行 `LOCKED_C2S_ALLOW`（8：AcceptTeleportation、ChatCommand、ChatCommandSigned、Chat、ClientInformation、CommandSuggestion、CustomPayload、KeepAlive）∪ `LOCKED_C2S_PLUMBING`（6：ChunkBatchReceived、ClientTickEnd、ConfigurationAcknowledged、CookieResponse、PingRequest、PlayerLoaded）；其余一律 `false`（不进入处理器）。`LOCKED_C2S_DENY` 52 项（含 26.4.1 新增 Attack/Punch/SpectatorAction/SetGameRule/SetTestBlock/TestInstanceBlockAction/CustomClickAction/ContainerSlotStateChanged/SelectBundleItem/DebugSubscription 等）保留为策略表 + 逐处理器显式拦截（`handleSpectatorAction`、`handleTeleportToEntityPacket` 等）作纵深。`ServerCommonPacketListenerMixin` 另对 `handlePong`/`handleResourcePackResponse`/`handleCustomClickAction`/`handleCookieResponse` 显式 cancel。 |
| pre-void 0 泄漏 | `LockedPacketFilter`（26.4.1 类字面量，60 类世界数据：chunk/light/entity/block/particle/sound/map/border/position/level-event/tracked-waypoint/debug 等）+ `shouldFilterPreVoidOutbound` 注入到 `ServerCommonPacketListenerImpl.send(Packet, ChannelFutureListener)`（`send(Packet)` 委托于此）；会话自 `onJoin` 起存在 → 过滤覆盖 join→void 窗口；`enterVoidIsolation` 在 `changeGameMode+teleport` **之前**把 `isolationVoidActive=true`（`isolationVoidFailed` 回退时停止过滤）；踢出/断开 drain 期间 `isolationVoidDisconnecting=true` 先清 title/actionbar 再 disconnect；`disconnect()` 先发 Disconnect 包再 `restoreFromVoid`（同日 1.21.1 的 ECONNRESET 修复）。 |
| 他人信息隐藏/恢复/清除 | 过滤 11 类 `LOCKED_INFO_S2C_DROP`（BossEvent、PlayerChat、CustomChatCompletions、PlayerCombatKill、TabList、DisguisedChat、SetDisplayObjective、SetObjective、SetScore、ResetScore、SetPlayerTeam）；`ClientboundPlayerInfoUpdatePacket`/`PlayerInfoRemovePacket` 逐项过滤为 self-only（保留 self 项）；`ClientboundSystemChatPacket` 的 join/leave 可翻译 key 丢弃（`multiplayer.player.joined/left/joined.renamed`）；`resyncPlayerListAfterAuth`（`ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(online)`）+ `resyncScoreboardAndBossBarsAfterAuth`（`getPlayerTeams`→`createAddOrModifyPacket(team,true)`、`ServerScoreboard.getStartTrackingPackets(objective)`、`getDisplayObjective(slot)`→`SetDisplayObjectivePacket`、`CustomBossEvents` + 直接 `ClientboundBossEventPacket.createAddPacket(bar)`）在 `finalizeAuthSuccess` 调用；`/logout` 重锁：`hideOtherPlayersInList`（`PlayerInfoRemovePacket(others)`）+ `clearScoreboardTeamBossBarForLocked`（每 team `createRemovePacket`、每 objective 先 `ResetScorePacket(owner,obj)` 再 `SetObjectivePacket(METHOD_REMOVE)`、19 个 `DisplaySlot` 全部 `SetDisplayObjectivePacket(slot,null)`、viewer `BossEvent createRemovePacket(uuid)`），全部在 `isolationListSyncBypass=true` 下发送以通过过滤，服务端 Scoreboard/Team/BossBar 状态不改。 |
| dup 登录拦截 | `ServerLoginPacketListenerMixin.handleHello` HEAD：`rejectDuplicateLoginIdentity(name, profileId)`（大小写不敏感同名或同 UUID → 仅断开新连接 + `unilogin.kick.alreadyOnline` 本地化消息 + 审计，旧会话不动）；`ServerConfigurationPacketListenerMixin.handleConfigurationFinished` HEAD：`rejectDuplicateLogin(null, profile, server)` 第二层（vanilla `getPlayer(uuid)` duplicate 检查之前）；`PlayerList.placeNewPlayer` 现有 guard 保留为第三层。 |
| 启动别名 | 26.4.1 的 `Commands` 把命令树快照进 `ParseBox`（启动时冻结；`getDispatcher()` 已移除），因此改为在 `CommandRegistrationCallback` 的 `FabricCommands.register` 中**早读** `config/unilogin/config.json`（只读，不存在则用默认）注册别名 `/l /reg /cp /ul`；`onServerStarted` 的 `registerConfiguredAliases` 仅兜底；`/unilogin reload` 若改别名，日志明确 WARN 需重启（因 ParseBox 已冻结）。 |
| 三错踢 / 清空顺序 | `disconnect()` 先 `isolationVoidDisconnecting=true` + `clearTitle`（`ClientboundClearTitlesPacket(true)` + `ClientboundSetActionBarTextPacket(Component.empty())`）再发 Disconnect 包，再 `restoreFromVoid`（同 tick，玩家数据回主世界）；`onPreDisconnectRestore` 若在非 server 线程（Netty）则 `server.execute` 延迟（避免 IllegalStateException），重连救援/`refreshAnchor` 兜底仍在。 |

### 11.2 构建与测试（真实执行）

- `gradlew clean build --rerun-tasks --console=plain` → **BUILD SUCCESSFUL in 34s**（7 actionable tasks:
  7 executed，compile + test 全部真实重跑、非缓存；`r7-final-build.log`）。唯一产物：
  `build/libs/UniLogin-1.0.0-26.4.1-Fabric.jar`，**21,724,113 bytes**，SHA-256
  `82EE73F525FF61A0CAD8A178F2BB731351866E61A3D8CFAA98FEE4A99B656A35`；`UniLoginFabric.class` major **69**；无 MC/Fabric API shade（打包检查见 §3）；JUnit XML：13 suites / 83 tests / 0 failures / 0 skipped。
- 测试：`gradlew test`（r4 真实执行，非缓存）→ **13 suites / 83 tests / 0 failures / 0 skipped**；
  新增/变化：`I18nAuditApiTest` 8（167 键 parity、actionbar 文案、subtitle 无秒、`ReminderStyle.refreshTitleOnLocaleChange` 等）、`ReminderStyleTest` 6（`remainingAttemptsForDisplay`）、`ConfigAndUtilTest` 10（默认 void / 显式 lockdown / 冲突回退）、`IsolationPolicyTest` 6（`movementFrozen`/`movedBeyond(1e-4)`/`shouldFilterPreVoidOutbound`）、**新增 `IsolationSecurityPolicyTest` 4**（26.4.1 真实包名反射：PRE_VOID 60、DENY 52、INFO 11、ALLOW 8、PLUMBING 6；旧 1.21.1 包名（BossBarS2CPacket/TeamS2CPacket/GameJoinS2CPacket 等 9 个）必须不存在）；其余 8 套沿用（4+4+7+11+5+9+3+6=49）。
- `tools/verify_mixin_targets.py` → **56 mixin target checks, 0 failure(s)**（新增 `ServerCommonPacketListenerMixin` 6 个注入、`ServerLoginPacketListenerMixin.handleHello`、`ServerConfigurationPacketListenerMixin.handleConfigurationFinished`、`ServerPlayNetworkHandlerMixin` 增 `shouldHandleMessage`/`handleSignedChatCommand`/`handleSpectatorAction`、`LocalPlayerInputMixin.aiStep`×3（含 `ClientInput.tick()` AFTER 目标字符串）、`ClientInputAccessor`、`@Shadow input` 等）。

### 11.3 真实 Fabric 26.4.1 Dedicated Server smoke（JDK 25，PASS）

- 测试服：`scratch/probe-2641/server`（Fabric Loader 0.20.1 + Fabric API 0.170.1+26.4.1 + 本 jar；端口 25791/RCON 25792；online-mode=false；fresh `world`/`config`/`logs`）。
- 启动（`evidence-retrofit/server-retrofit.log`）：`[UniLogin] Fabric 26.4.1 bootstrap`、`hooks registered`、`initialized … storage=SQLITE (ready)`、`Done (4.413s)`；最终 jar（82EE73F5…）以全新 world/config 复跑 `Done (2.980s)`、同样默认 `isolationMode=void` 且别名/`reload`/`list`/`stop` 正常、`Saving chunks … unilogin:void`、`[UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`；全程 `ERROR|Exception|Caused by|Failed` 计数 **0**。生成的 `config/unilogin/config.json` 中 **`"isolationMode": "void"`**、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`authTimeoutSeconds=60`（见 `evidence-retrofit/config-retrofit.json`）。
- RCON 实测（同一轮，重启后 alias 修复已生效）：
  - `l` → `Invalid arguments. Usage: /login <password> or /login gui`；`reg` → `/register <password> <confirm>` 用法；`cp` → `/changepassword <oldPassword> <newPassword>` 用法；`ul` → `/unilogin` help 文本（**启动别名已注册并可派发**）；
  - `login`、`unilogin help` → 帮助文本；`unilogin reload` → `Configuration and language files reloaded.`；`list` → 0 players；`unilogin gui` 控制台 → `This command can only be used by a player.`
  - 首次（alias 修复前）RCON `l` 报 unknown，原因定位为 26.4.1 `Commands.ParseBox` 启动时冻结命令树、晚注册无效；改为 `CommandRegistrationCallback` 早读配置注册后上述 `l/reg/cp/ul` 全部生效。
- 停服：RCON `stop` → `[UniLogin] stopped; sessions cleared=0` → 世界保存 → `EXITCODE=0`，无异常。
- 注意：本次 smoke **没有任何玩家/客户端连接**。`ServerLoginPacketListenerMixin`、`ServerConfigurationPacketListenerMixin`、`LocalPlayerInputMixin`、`ClientInputAccessor`、`ServerCommonPacketListenerMixin` 的玩家侧注入只在类加载时应用，**未在真实连接中触发**；仅由编译 + 56 项静态目标校验 + 单元测试覆盖。

### 11.4 未验证项（如实；不虚报）

- **raw 协议 E2E / 真实 26.4.1 客户端**：**UNVERIFIED**。`minecraft-protocol@1.68.0`/`minecraft-data` 仅支持到 26.1，无 26.4.1 协议数据；本轮时间盒内未搭起真实 26.4.1 客户端或 dev 客户端 harness。因此以下仅有编译/单测/静态/服务端启动证据，**未实机验证**：
  - actionbar 实际渲染（每秒倒计时、Attempts 3→2→1、Register/Login、迟到 locale 三件套）、title 常驻彩色渐变、`display=chat`/`interval=0`、`/logout` 重显；
  - 默认 void 画面（17³ nonAir=0、仅自己）、**真实客户端按 W/A/S/D/SPACE/SHIFT/疾跑/飞行 maxDev=0.00**（`LocalPlayerInputMixin` 的 AFTER `ClientInput.tick()` 注入已静态核对目标存在，但未真客户端实测）、服务端 look-only/即时回锚、`/register` 回原位可动、`/logout` 再冻、重连救援；
  - **join→void 前 0 overworld chunk / 0 spawn / 0 position** 的抓包断言（过滤已接入 send 链路，且会话自 `onJoin` 生效；但 26.4.1 Fabric JOIN 事件相对 `placeNewPlayer` 发包的时序未实测，无法宣称 raw 0 泄漏）；
  - C2S allowlist/deny、spectate 拦截、dup hello/config 拦截、`player_info` self-only、Team/Scoreboard/BossBar 隐藏→认证恢复→`/logout` 清除→再 login 恢复（有状态客户端模型）的线上字节断言；三错踢（KICK25+Disconnect）与清空顺序；显式 lockdown 回归；
  - `ChatFx`/`ReminderStyle` 在 26.4.1 客户端字体下的颜色渲染观感。
- **跨加载器 26.4.1**：无 Forge/NeoForge 26.4.1 分支，未验证；线缆字节未改（协议向量单测通过）。
- **TrueUUID / 多 JDBC 后端实机**：同 §8。
- 结论：本次 retrofit 为**源码级实现 + 83 单测 + 56 项 Mixin 静态校验 + 真实服务端启动/RCON 验证**；所有真实玩家路径保持 UNVERIFIED，需待客户端/协议 harness 补齐后验收。

### 11.5 26.4.1 适配偏差/备注

- **C2S 强制方式**：参考实现在每个危险处理器上 `@Inject`；26.4.1 改为 **`shouldHandleMessage` deny-by-default allowlist**（同一个 `PacketProcessor` 分发前置点）+ 现有逐处理器注入（`onPlayerMove` 等）纵深。好处是覆盖 26.4.1 新增/未来新增 C2S 包；风险是若玩家合法流程需要的包不在 `ALLOW∪PLUMBING` 会被拦（已放行 AcceptTeleportation/Chat*/ClientInformation/CommandSuggestion/CustomPayload/KeepAlive + PlayerLoaded/ClientTickEnd/ChunkBatchReceived/ConfigurationAcknowledged/CookieResponse/PingRequest；未实测）。
- **别名**：26.4.1 `Commands.ParseBox` 冻结命令树 → 别名改为 `CommandRegistrationCallback` 早读配置注册；`/unilogin reload` 修改别名不会热生效，日志 WARN 需重启（与旧分支“reload 热刷新别名”不同）。`/unilogin reload` 其余配置/语言热重载正常。
- **其他 26.4.1 API 适配**：`BossBarManager` 已不存在 → `server.getCustomBossEvents()`（`CustomBossEvents`，`getEvents()` / `onPlayerConnect()` / `CustomBossEvent.getPlayers()/getId()`）与 `ClientboundBossEventPacket.createAddPacket/createRemovePacket`；`Scoreboard.getPlayerTeams()/getObjectives()/getDisplayObjective(DisplaySlot)/listPlayerScores(objective)`、`PlayerScoreEntry.owner()`、`ServerScoreboard.getStartTrackingPackets(objective)`、`DisplaySlot.values()`（19 槽）；`ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team,true)` / `createRemovePacket`；`ClientboundSetObjectivePacket.METHOD_REMOVE`；`ClientboundSystemChatPacket.content()` + `TranslatableContents.getKey()`；`ClientboundPlayerInfoUpdatePacket.entries()/Entry.profileId()/createPlayerInitializing(Collection<ServerPlayer>)`；`ClientboundPlayerInfoRemovePacket.profileIds()`；`ServerPlayer.setYRot/setXRot`；`MinecraftServer.isDedicatedServer()/isSameThread()/getCustomBossEvents()`；`Connection.getRemoteAddress()`；`LocalPlayer.input` 类型为 `ClientInput`（`keyPresses`/`moveVector`），`ClientInput.tick()` 在 `LocalPlayer.aiStep()` 中调用，`applyInput` 由 `LivingEntity.tick` 虚调用；`isSneaking/setSneaking` 已移除 → `isShiftKeyDown/setShiftKeyDown`。
- 残余风险：`shouldHandleMessage` allowlist 可能拦掉未预料的 26.4.1 合法 C2S 流量；pre-void 过滤依赖 Fabric JOIN 时序；真实客户端 `LocalPlayerInputMixin` 注入顺序（AFTER `ClientInput.tick()`）未真机验证；上述均待 raw/真客户端测试确认。


---

## 12. 运行期验证（task-152，2026-12-26）— 真实 dev 客户端 + dedicated 服

> 完整报告：[docs/REPORT-26.4.1-Fabric-runtime.md](REPORT-26.4.1-Fabric-runtime.md)。证据：`D:\Project\UniLogin-scratch\runtime-2641\evidence\`（`autoclient-run2.log`、`client-latest-run2.log`、`server-run2.log`、`config-run2.json`、`audit-run2.log`、`runclient-run2.log`）。harness（AutoClient）仅在 scratch；产品代码未改 → jar SHA 仍 `82EE73F525FF61A0CAD8A178F2BB731351866E61A3D8CFAA98FEE4A99B656A35`，HEAD 仍 `6e0ed8c`。

### 12.1 环境（真实执行）

- 服务端：真 **JDK 25.0.4.1** + Fabric Loader 0.20.1 + Fabric API 0.170.1+26.4.1 + 本 jar（mods 仅 UniLogin + 必需 Fabric API）；`online-mode=false`；端口 **25944 / RCON 25946**（25934/25936 被其它任务进程占用，按“自选端口”改用）；fresh world/config；`pause-when-empty-seconds=0`、`white-list=false`。
- 客户端：**真实 Minecraft 26.4.1 dev client**（Loom 1.20.2 `runClient` → KnotClient，JDK 25，Vulkan/SDL，854×480，`--username Auto2641`）；scratch 拷贝本分支 + test-only `e2e/harness/AutoClient`（`fabric.mod.json` 加 client entrypoint；未提交）。资源包/全部 44 mods 正常加载；无 mixin 注入失败；`[UniLogin] client GUI initialized`。
- CUA：`cua.getApp(java.exe)` 返回 `APP_APPROVAL_UNAVAILABLE`（子代理不可请求批准）→ **无截图**；断言来自真实客户端 HUD 反射（`Hud.title/subtitle/overlayMessageString`）、`ClientAuthState` 字段/方法反射、玩家位置/维度/gamemode/Screen 与服务端日志。
- quickPlay CLI 在本环境未自动连接 → AutoClient 用 `ConnectScreen.startConnecting(...)` 连接；fresh run 先出现 `AccessibilityOnboardingScreen`，按其 parent 直接连接成功。首次连接曾遇 vanilla `You are not white-listed`，RCON `whitelist off` 后正常（非 UniLogin 逻辑）。

### 12.2 dedicated 服运行期（PASS）

fresh 启动：`bootstrap` → `hooks registered` → `storage=SQLITE (ready)` → `Done (2.697s)` → `RCON running` → `unilogin:void` 保存 → `isolationMode=void` 日志；无 `ERROR/Exception`/mixin apply failed。生成 `config.json`：`isolationMode="void"`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`authTimeoutSeconds=60`。RCON 正常；`stop` → 四维度保存 → `EXITCODE=0`。`unilogin:void` 仍仅 datapack JSON。

### 12.3 真实 dev 客户端实测（`[AUTO]` 日志；两轮一致）

| 检查 | 结果 | 证据 |
| --- | --- | --- |
| 客户端加载 + 无 mixin 失败 | **PASS** | client latest.log：bootstrap / hooks / client GUI initialized；无 mixin 报错 |
| 自动连接 → 默认 void + SPECTATOR | **PASS** | `t=128 pre-switch dim=unilogin:void gm=SPECTATOR spect=true hello=true locked=true`；server `void isolation: Auto2641 -> unilogin:void at (-457215.5,100.0,292352.5) [return minecraft:overworld (6.5,73.0,4.5) gamemode=SURVIVAL]` |
| title / subtitle / actionbar 文本 | **PASS（未截图）** | `void_hud: title=[[ Register ]] subtitle=[/register <password> <confirm>] actionbar=[Time left: 59s · Attempts left: 3]`（`·` U+00B7） |
| **W+SPACE 50 ticks 本地冻结** | **PASS** | `FREEZE_RESULT heldW+SPACE 50ticks maxDev=0.00000`（每 10 tick `dev=0.00000 y=100.000`）→ 26.4.1 `LocalPlayerInputMixin`（HEAD + AFTER `ClientInput.tick()` + TAIL）实测生效 |
| look 保持 | **PASS** | `look_set yaw 0.0->35.0 pitch 0.0->-10.0` → 20 ticks 后 `LOOK_RESULT yaw=35.0 delta 0.00 pitch=-10.0 delta 0.00` |
| `/register` 结果状态 + 成功绿字 | **PASS（状态）** | chat `[UniLogin] Registration successful. You are now logged in.`；`REGISTERED dim=minecraft:overworld gm=SURVIVAL spect=false auth=true locked=false`；server `returned to minecraft:overworld at (6.5,73.0,4.5) gamemode=SURVIVAL` + `authenticated (action=2, method=PASSWORD)`；audit REGISTER |
| **认证后正对照：W 40 ticks 可移动** | **FAIL** | 客户端一直停在 **`LevelLoadingScreen`** 260 ticks（~13s）→ `positive_skipped`；`POSITIVE_RESULT heldW 40ticks maxDev=0.000`。认证后“回原位可动”**未通过**，见 §12.4 |
| `/logout` 重锁回 void | **PASS** | `t=541 logout_send` → `t=545 RELOGGED_VOID dim=unilogin:void gm=SPECTATOR … locked=true`；chat `[UniLogin] Logged out. [Window login]`；server `void isolation: … -> unilogin:void` |
| 重锁后 `[ Login ]` + Attempts 3 | **PASS（文本）** | `relock_hud: title=[[ Login ]] subtitle=[/login <password>] actionbar=[Time left: 59s · Attempts left: 3]` |
| 错密真实 Attempts 3→2→1 + HUD 刷新 | **PASS** | `after_wrong_1 attempts=2 … actionbar=[Time left: 57s · Attempts left: 2]`；`after_wrong_2 attempts=1 … actionbar=[Time left: 56s · Attempts left: 1]` |
| 第 3 次错密踢出 | **PASS** | `after_wrong_3 screen=DisconnectedScreen`；`screenTitle=[Connection Lost]`；server `lost connection: Too many failed password attempts. Connection closed.`；client latest.log 同句 |
| 同 JVM 重连（新 hello） | **PASS** | `t=671 connect attempt #2` → `t=679 RECONNECTED_VOID dim=unilogin:void gm=SPECTATOR hello=true auth=false locked=true`；25 ticks 后 `reconnect_settled … mode=2 attempts=3 secs=59`、`title=[[ Login ]] subtitle=[/login <password>] actionbar=[Time left: 59s · Attempts left: 3]`；server 新一轮 `void isolation` |

### 12.4 发现（发布阻断级，未修复）

**认证成功从 void 返回主世界后，真实 26.4.1 客户端停在 `LevelLoadingScreen`（Loading terrain）≥13s 不消失**，`heldW 40 ticks` 位移 `maxDev=0.000`（正对照失败）。客户端状态为 `dim=minecraft:overworld gm=SURVIVAL spect=false auth=true locked=false` 且已收到绿色确认；服务端日志确认 `returned to minecraft:overworld …` + `authenticated`；`/logout` 回 void 后加载屏立即消失（`screen=null`），即只有 void→overworld 方向异常。
推测：`restoreFromVoid` 在 26.4.1 使用 `player.setGameMode(gm)` + `player.teleportTo(back, x,y,z, Set.of(), yaw,pitch,true)`，跨维度回主世界时未触发 26.4.1 的 chunk 跟踪/客户端加载完成握手（26.4.1 有 `ServerboundPlayerLoadedPacket`/chunk batch）；或某包被认证后本应关闭的过滤误拦（理论应已关闭，需打点）。需下一轮 A/B：`teleport(TeleportTransition)` vs `teleportTo`、对 void 玩家执行 `/execute in minecraft:overworld run tp` 对照、抓包确认 chunk 下发。**本轮未修改产品代码、未验证修复**（→ 已由 §13 task-160 修复并真客户端复测通过，以 §13 为准）；默认 void 模式下“认证后可动”必须按 FAIL 记录。

### 12.5 未验证（本轮）

`/login gui` 开 GUI 成功返回；GUI 截图（CUA APP_APPROVAL_UNAVAILABLE）；`display=chat`/`interval=0`/超时踢/显式 lockdown 回归/双客户端；颜色视觉；修复后正对照移动。另观察到切 chat 后出现两条 `Not registered…` guide、断开后 HUD 旧 actionbar 文本残留（客户端显示残留），已记入报告 §4.2。


---

## 13. task-160：P0 修复 — 默认 void 认证返回主世界后卡 `LevelLoadingScreen`（2026-12-26）

> 状态：**已修复并真客户端复测通过**（26.4.1-Fabric 单分支；仅改 `fabric/ProtectionManager.java`）。证据：`D:\Project\UniLogin-scratch\runtime-2641\evidence\task-160\`（`autoclient-task160-final.log`、`client-latest-task160-final.log`、`server-task160-final.log`、`config-task160-final.json`、`audit-task160-final.log`、`runclient-task160-final.log`、`clean-build-task160.log`）。§12.4 的 FAIL 记录保留为修复前实证；以本节为当前状态。

### 13.1 根因（真实客户端探针 + 26.4.1 字节码定位）

1. **客户端停在 `LevelLoadTracker = WaitingForPlayerChunk`**：修复前 `/register` 成功、状态已是 `overworld/SURVIVAL/auth=true/locked=false`，但 `Minecraft.gui.screen()` 一直为 `LevelLoadingScreen`；反射 `ClientPacketListener.levelLoadTracker.clientState` 显示 `WaitingForPlayerChunk`（不是 `WaitingForServer`），(a) 客户端确实收到了 `ClientboundGameEventPacket(LEVEL_CHUNKS_LOAD_START)`（来自 `PlayerList.sendLevelInfo`）；(b) 等待的是“玩家脚下 chunk section 完成编译”（`playerCompiledSectionCallback` → `WaitingForPlayerChunk.playerSectionReady`）。客户端 chunk 计数 `getLoadedChunksCount()`=0；30 s 后客户端打印 `Timed out while waiting for the client to load chunks, letting the player into the world anyway` 才放行（此时才能移动一点点）。`/logout` 回 void 正常，因为 `WaitingForPlayerChunk.isReady()` 对 **SPECTATOR** 立即返回 true。
2. **`ServerChunkCache.move` 不在 teleport 里**：26.4.1 `ServerPlayer.teleport(TeleportTransition)`（`teleportTo` → `Entity.teleportTo` → `teleport`）发 Respawn/Position/LevelInfo 等，但不再调用 `ServerChunkCache.move(player)`；`move` 只由 `handleMovePlayer`/`handleMoveVehicle`/`setCamera` 驱动。回传时客户端在 LevelLoadingScreen 不发移动包 ⇒ overworld chunk tracking 从未启动（修复前 trace：return 后只有 SetChunkCacheCenter，无 batch/chunk）。
3. **根因（真正阻断点）：`PlayerChunkSender` 流控被 pre-void 过滤打成永久死锁**。26.4.1 `PlayerChunkSender` 构造时 `maxUnacknowledgedBatches=1`；`sendNextChunks` 在 `unacknowledgedBatches >= maxUnacknowledgedBatches` 时直接 return；只有收到客户端 `ServerboundChunkBatchReceivedPacket`（`onChunkBatchReceivedByClient`）才会 `unacknowledgedBatches--` 并把 max 提到 10。而 join 时的第一批 `ChunkBatchStart + 9×LevelChunkWithLight + ChunkBatchFinished`（trace 实测发送）被 task-76 **PRE_VOID_S2C_DROP** 拦截（该 60 类集合包含 `ClientboundChunkBatchStartPacket`/`ClientboundChunkBatchFinishedPacket` 及 chunk 包）；客户端从未收到学到的 `ChunkBatchFinished`，因此 **从不发送 ChunkBatchReceived ack**（服务端 TRACE-IN 只见 AcceptTeleportation/PlayerLoaded/ClientTickEnd，无 ChunkBatchReceived）。`unacknowledgedBatches` 永远 =1=max ⇒ `sendNextChunks` 永远提前返回 ⇒ 之后任何维度都不再发 chunk。即使补 `move(player)`，也因为没有 batch 而收不到 chunk（实测：补 move 后 loaded 仍 0、仍 WaitingForPlayerChunk）。

### 13.2 修复（仅 `src/main/java/.../fabric/ProtectionManager.java`，+70/-1 行）

- 重载 `restoreFromVoid(AuthSession, ServerPlayer, boolean resumeChunkTracking)`；旧 2 参重载委派 `false`。
  - **仅认证成功路径** `onUnlock()` 传 `true`（含 `FabricCommands` 的 admin force-login）；`disconnect()`（Disconnect 包已入队后的 restore）、`onPreDisconnectRestore`、`onRelock`/`/logout`、reconnect rescue 仍 `false` → 不在断开/踢出/重锁时重启 chunk 流（保留“先发包再 restore”的 ECONNRESET/KICK 语义）。
  - 线程守卫沿用既有实现：`onPreDisconnectRestore` 仍在 `!server.isSameThread()` 时 `server.execute` 递归；认证成功经命令/`server.execute` 回调在 server 线程；`move`/reset 仅在 server 线程。
  - 仅当 `resumeChunkTracking && moved && !s.isolationVoidDisconnecting`（`moved = player.level() == back`，teleport 及 fallback 之后实测）才执行；全部包在 try/catch 内，幂等，失败退回 vanilla（下一次移动包会重试 move）。
- 新增 `resetSuppressedChunkBatchFlow(player)`：反射 `ServerGamePacketListenerImpl.chunkSender` → `unacknowledgedBatches=0`、`batchQuota=1.0f`（不动 `pendingChunks`，overworld 排队 chunk 仍有效；不动 desired/max）。随后 `back.getChunkSource().move(player)` 启动目标维度 tracking。
- 说明：未改动 pre-void 过滤集合（安全强度不变）；未引入新依赖/新 API；唯一反射点为 26.4.1 javap 确认的 `PlayerChunkSender` 私有字段（best-effort，失败静默）。

### 13.3 真客户端复测（最终 jar；`autoclient-task160-final.log`）

构建：`clean build` → BUILD SUCCESSFUL in 27s，7 tasks executed；13 suites / **83 tests** / 0 fail / 0 skipped；`verify_mixin_targets.py` 56/0；jar **21,724,814 B**，SHA-256 `B984F41628ED9EB6D0A27152761C14A13C23783F2DAB4FCC5FBF5FF2EB5E2FE5`。环境同 §12.1（真 26.4.1 dev client + 真 Fabric 26.4.1 服，fresh world/config，端口 25944/25946）；AutoClient 为 directional walk（yaw 0/90/180/270 逐向 W 40 ticks，取最大位移；避免出生点/朝向被地形挡住导致假阴性）与旧断言全部保留。

| 检查 | 结果 | 证据（`[AUTO]` tick） |
| --- | --- | --- |
| `/register` 后 LoadingScreen 消失 | **PASS** | `t=290 REGISTERED … screen=LevelLoadingScreen` → `t=310 post_auth_wait … tracker=WaitingForPlayerChunk loaded=35` → `t=318 screen=null tracker=null`（约 28 ticks≈1.4 s 内消失；修复前 ≥260 ticks/30 s 超时） |
| **/register → overworld 可动（正对照）** | **PASS** | `t=318 positive_start` → `t=358 POSITIVE_RESULT heldW 40ticks xdirs maxDev=8.035`（y 78→76，实际走动） |
| `/logout` → void 重锁 | **PASS** | `t=364 RELOGGED_VOID dim=unilogin:void gm=SPECTATOR locked=true`（6 ticks）；HUD `[ Login ]`/actionbar 正常（t≈371） |
| 错密 3→2→1 → 第 3 次踢出 | **PASS** | `after_wrong_1 attempts=2 …`、`after_wrong_2 attempts=1`；`t=489 DisconnectedScreen`、`AFTER_3_WRONG screenTitle=[Connection Lost]` |
| 同 JVM 重连 | **PASS** | `t=504 RECONNECTED_VOID … hello=true locked=true`；`t=529 reconnect_settled … mode=2 attempts=3` HUD `[ Login ]` |
| **`/login` 正确密码 → overworld 可动** | **PASS** | `t=549 login_send` → `t=564 LOGIN_OK dim=overworld gm=SURVIVAL screen=null locked=false`（15 ticks）→ `t=614 LOGIN_POSITIVE_RESULT heldW 40ticks xdirs maxDev=10.656` |
| `/logout` 再次回 void | **PASS** | `t=619 RELOGGED_VOID_2 dim=unilogin:void gm=SPECTATOR locked=true`（5 ticks） |
| **`/login gui` → GUI 打开 → 提交 → overworld 可动** | **PASS** | `t=649 login_gui_send` → LoginScreen 分支（`ClientAuthState.submit(1,PASS,"")` 返回 `true`，t=654）→ `t=662 GUI_LOGIN_OK dim=overworld gm=SURVIVAL mode=1 screen=null locked=false` → `t=712 GUI_POSITIVE_RESULT heldW 40ticks xdirs maxDev=10.875`；提交时 `screen` 为 `LoginScreen`（branch 条件） |
| void 冻结 / look / HUD / actionbar / attempts | **PASS（不回归）** | `FREEZE_RESULT heldW+SPACE 50ticks maxDev=0.00000`；look `delta 0.00`；`void_hud: [[ Register ]] / /register <password> <confirm> / Time left: 59s · Attempts left: 3`；`after_wrong_1/2` actionbar 同步 `57s·2`、`56s·1` |
| 服务端 | **PASS** | server.log 全程 `ERROR/Exception/Caused by` 计数 **0**；`authenticated (action=2)`、`authenticated (action=1)` ×2、`returned to minecraft:overworld at (…)`；无异常 |
| 修复前 vs 修复后 trace | 已核对 | 修复前 TRACE-IN 无 ChunkBatchReceived、return 后无 chunk；修复后 TRACE-IN 有 `ServerboundChunkBatchReceivedPacket locked=true vanilla=true`，return 后 `ChunkBatchStart + 9×LevelChunkWithLight + ChunkBatchFinished` 正常下发（临时 trace 已从最终代码移除） |

（注：本最终轮 `GUI_SCREEN` 那行日志因 `waitTicks` 被前一阶段占用未打印，但 `gui_submit -> true` 只在 `s17` 为 `LoginScreen` 分支内发生，且 `mode=1` 证明 GUI 模式会话；GUI 画面截图仍因 CUA `APP_APPROVAL_UNAVAILABLE` 未做。）

### 13.4 残余风险 / 未验证

- `PlayerChunkSender` 字段名为 26.4.1 javap 实查；若未来 26.x 改名，`resetSuppressedChunkBatchFlow` 静默失效 → 很可能回到 30 s LoadingScreen 超时（无编译期保护）。建议在升级时用单测/反射断言字段存在。
- `move(player)` 依赖 26.4.1 `ServerChunkCache.move` 语义；仅 auth 成功路径调用；`/logout`→void 方向的 `move` 未加（该方向 spectator 即可、且已有测试正常）。
- 断开/踢出路径未重新做 raw ECONNRESET 抓包（本轮无 raw harness）；但 `resumeChunkTracking=false` 使其行为与修复前完全一致（trace 未再验证这些路径的新差异）。
- `LevelLoadingScreen` 消失耗时 ~28 ticks（约 1.4 s，chunk 编译）；不是“几 tick”，但远小于 30 s 超时，且期内不再卡死。
- 26.4.1-Forge / NeoForge 候选（impl-1212-forge 的 `chunkSource.move`）**仅补 move 不够**：必须先重置被 pre-void 过滤打死的 `PlayerChunkSender` 流控（unacknowledgedBatches），并只在 auth 成功路径 move；请见 §13.2 同步。
