# 26.4.1-Fabric �?验证记录（真实执行证据）

> 分支：`26.4.1-Fabric`（独�?orphan）；契约基线：`main@406c08b`（`docs/contracts/` 逐文件副本，
> SHA-256 �?main 一致）；UX 增补：`main@d44da74 docs/UX_STANDARD.md`（副本一致）�?> 日期�?026-12-25（Asia/Shanghai）。作�?提交者：Codfish789 <codfish@codfish.top>�?> 所有命令都在本机真实执行；本文件只记录实际观察到的结果，未执行项明确列�?§8�?
## 1. 结论摘要

| 验证�?| 结果 | 证据 |
| --- | --- | --- |
| MC 26.4.1 / Fabric 工具链可用�?| **PASS**�?6.4.1 为真实最�?release，Java 25；Fabric Loader 0.20.1 / Fabric API 0.170.1+26.4.1 / Loom 1.20.2；无 Yarn/intermediary，改 Mojang 官方名） | §2；`scratch/probe-2641` 探针 |
| `./gradlew clean build`（wrapper 入库�?| **PASS**，`BUILD SUCCESSFUL`；唯一产物 `build/libs/UniLogin-1.0.0-26.4.1-Fabric.jar`�?*21,701,295 bytes**，SHA-256 `D9A9DA38241F23F1C6A167017595F3E72270E7035CD65FB098723E9AC4B7FE38` | §3；`scratch/probe-2641/evidence/final-clean-build.log` |
| 字节�?/ 打包 | **PASS**：`UniLoginFabric.class` major **69**（Java 25）；jar 3720 entries；不 shade MC�?�? Fabric API�?）；SQLite/MySQL/MariaDB/PostgreSQL/H2/Hikari/BCrypt flat；含 `fabric.mod.json`、两�?mixin 配置�?0 语种、`unilogin:void` 数据 JSON | §3 |
| 自动化测�?| **PASS**�?2 �?**74 tests**�? failures / 0 errors / 0 skipped（`test --rerun-tasks` 真实重跑�?| §4 |
| Mixin 目标静态校�?| **PASS**：`tools/verify_mixin_targets.py` �?41 checks / 0 failures（`@Inject`、`@Shadow`�?| §5 |
| 真实 Fabric 26.4.1 Dedicated Server（JDK 25�?| **PASS**：mod 加载�?4 mods �?unilogin 1.0.0 / Fabric API 0.170.1+26.4.1）、bootstrap/hooks、SQLite ready、`Done`、`unilogin:void` 维度加载并保存、RCON 管理员命令（help/reload/info/list）、优雅停服；最终日�?0 ERROR/Exception | §6；`evidence/final-server.log` |
| 配置/数据�?审计 | **PASS**：首次启动生�?`config/unilogin/config.json`（默�?`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`、`authTimeoutSeconds=60`、`adminOpLevel=4`）、SQLite WAL、schema v1 四表、`unilogin-audit.log` | §6.4 |
| �?Java 单元测试（密�?协议/加密/DB/配置/i18n/策略�?| **PASS**�?4/74，见 §4 列表�?| §4 |
| **原始协议 raw E2E（Challenge→AuthSubmit�?* | **UNVERIFIED**：未完成（无 26.4.1 协议数据支持；见 §8.1�?| �?|
| **真实 26.4.1 客户�?GUI/标题/ghost/void 实机** | **UNVERIFIED**：未完成（本轮未启动真实客户端；�?§8.2�?| �?|
| **跨加载器 26.4.1（Forge/NeoForge�?* | **UNVERIFIED / N/A**�?6.4.1 目前无其他加载器分支（见 §8.3�?| �?|
| TrueUUID / �?JDBC 后端 / 非默认隔离模式实�?| **UNVERIFIED**（代码路径沿用并编译通过；见 §8.4�?| �?|

> 本分支的**功能与标准移�?*以源码级完成并通过编译/单测为准�?*真实玩家路径**（raw/真客户端�?> 未验证的部分没有虚报，见 §8�?
## 2. 工具链侦察（2026-12-25，真实网络探针）

本机：Windows 11 x64；系统默�?`java` = 26.0.2.1；已安装 `C:\Program Files\Java\jdk-25.0.4.1`
（另�?8/11/17/21/26）。Gradle 9.9.4 wrapper（`~/.gradle/wrapper/dists` 已有缓存）�?`scratch/probe-2641` 为本次侦察目录（不提交）�?
| 探测 | 结果（原始值摘要） |
| --- | --- |
| Mojang `version_manifest_v2.json` | `latest.release = 26.4.1`�?026-12-17T14:36:40Z）；`latest.snapshot` 同为 `26.4.1`；有 `26.4`、`26.4.1-rc-1..4` 等版�?|
| Mojang `26.4.1.json` | `javaVersion = {component: java-runtime-epsilon, majorVersion: 25}`；`downloads` �?`client`、`server`�?*�?`client_mappings`/`server_mappings`**）；client 42,629,497 B / sha1 `c51ee711a01fe08367403248f57ab6be85b372ac`；server 64,187,408 B |
| 下载 client.jar 检�?| 35,199 entries；含 `net/minecraft/server/level/ServerPlayer.class`、`net/minecraft/server/network/ServerGamePacketListenerImpl.class`、`net/minecraft/client/gui/screens/Screen.class`、`net/minecraft/network/protocol/game/ClientboundSetTitleTextPacket.class` �?**Mojang 官方�?* �?26.4.1 jar 未混�?|
| Fabric meta `/v2/versions/game` | 首位 `26.4.1 stable=True` |
| Fabric meta `/v2/versions/loader/26.4.1` | 首位 `loader=0.20.1 stable=True`（`intermediary=0.0.0`�?|
| Fabric meta `/v2/versions/yarn/26.4.1` | **�?*（无 Yarn）；Yarn maven metadata 最后版�?`1.21.11+build.6` |
| Fabric meta `/v2/versions/intermediary/26.4.1` | `0.0.0 stable=True` |
| Fabric API maven metadata | 最新含 `0.170.0+26.4.1`、`0.170.1+26.4.1`（选用 0.170.1）；networking-api-v1 6.4.11、command-api-v2 4.0.6、message-api-v1 7.1.5、lifecycle-events-v1 4.1.16 |
| Loom 插件 metadata | �?id `fabric-loom` 与新 id `net.fabricmc.fabric-loom` 均到 1.20.2；`1.20-SNAPSHOT` 亦存�?|
| 官方 Fabric 示例模组 HEAD（GitHub raw�?| `minecraft_version=26.4.1`, `loader_version=0.20.1`, `loom_version=1.20-SNAPSHOT`, `fabric_api_version=0.170.0+26.4.1`；build.gradle �?`id 'net.fabricmc.fabric-loom'`、`minecraft "com.mojang:minecraft:..."`�?*�?`mappings` �?*；`options.release = 25`；Gradle wrapper `9.9.4` |
| 构建实际选用 | Loom **1.20.2**（`net.fabricmc.fabric-loom`，发行版而非 SNAPSHOT）、MC 26.4.1、loader 0.20.1、Fabric API 0.170.1+26.4.1、Gradle 9.9.4、JDK 25 toolchain / release 25 |

**网络说明**：任务给的代�?`http://127.0.0.1:7897` 在本次构建期间未监听（`Test-NetConnection`
�?False；`~/.gradle/gradle.properties` 仍配置了该代理，导致首次 Gradle 插件解析 3 秒即
`Connection refused`）。本�?*直连** maven.fabricmc.net / Mojang / GitHub 可用但偶发超时；构建�?用命令行覆盖 `-Dhttps.proxyHost= -Dhttp.proxyHost= -Dhttps.proxyPort= -Dhttp.proxyPort=
-Dhttp.nonProxyHosts=* -Dhttps.nonProxyHosts=*` 绕过失效代理，未修改用户�?仓库代理配置�?（`scratch/probe-2641/g.cmd` 记录了该调用方式。）首次依赖解析�?7m42s（含 Fabric API 模块下载），
后续构建 15�?2s�?
## 3. 构建与产物（PASS�?
```powershell
# cmd: JAVA_HOME=C:\Program Files\Java\jdk-25.0.4.1
gradlew clean build --console=plain
```

结果：`BUILD SUCCESSFUL in 15s`（`compileJava`/`test` 命中 Gradle 本地缓存；随后用
`test --rerun-tasks` 强制重跑，见 §4）。完整日志：`scratch/probe-2641/evidence/final-clean-build.log`�?
产物（唯一 `build/libs` 文件）：

```
UniLogin-1.0.0-26.4.1-Fabric.jar   21,701,295 bytes
sha256 D9A9DA38241F23F1C6A167017595F3E72270E7035CD65FB098723E9AC4B7FE38
```

注：连续两次构建（`build5` 与最�?`clean build`）产出的 SHA-256 完全一致（可复现）�?`build.gradle` �?`jar.archiveFileName = "${archives_base_name}.jar"`�?6.4.1 无混�?�?remap�?故没�?`remapJar` 任务，`build/libs` 只有�?jar�?
jar 检查（Python zipfile）：3720 entries；`net/minecraft/*` = 0、`net/fabricmc/fabric/*` = 0�?`org/sqlite/*` = 187（flat）；`fabric.mod.json`、`unilogin.mixins.json`�?`unilogin.client.mixins.json`、`assets/unilogin/i18n/` 10 �?json�?`data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json` 均在�?`UniLoginFabric.class` �?class major = **69**（Java 25；`struct.unpack(">H", b[6:8])`）�?
`fabric.mod.json`：`depends` �?`fabricloader >=0.20.0`、`minecraft 26.4.1`、`java >=25`�?`fabric-api *`；`environment *`；main/client entrypoint 与两�?mixin 配置
（`compatibilityLevel: JAVA_25`）�?
## 4. 自动化测试（PASS�?4/74�?
`gradlew test --rerun-tasks --console=plain` �?`BUILD SUCCESSFUL in 16s`，Gradle 报告
`4 actionable tasks: 4 executed`（非缓存）。JUnit XML 汇总：12 suites�?*74 tests�? failures�?0 errors�? skipped**（日志：`evidence/final-test-rerun.log`）�?
| 测试�?| tests |
| --- | --- |
| `api.ApiSignatureTest` | 4 |
| `core.I18nAuditApiTest` | 7 |
| `core.client.ClientResetPolicyTest` | 4 |
| `core.client.ClientViewPolicyTest` | 7 |
| `core.client.ReminderStyleTest` | 4 |
| `core.config.ConfigAndUtilTest` | 10 |
| `core.db.DatabaseTest` | 11 |
| `core.isolation.IsolationPolicyTest` | 4 |
| `core.protocol.NonceLedgerTest` | 5 |
| `core.protocol.ProtocolVectorsTest` | 9 |
| `core.restore.RestoreCodecTest` | 3 |
| `core.security.SecurityKATTest` | 6 |

这些�?*�?JVM** 测试（不加载 Minecraft）：覆盖 BCrypt-SHA256 KAT/密码策略、RSA-OAEP-SHA-256+
AES-128-GCM 协议向量（含负向）、nonce 一次�?防重放、配�?UX 策略/隔离策略/恢复编码�?SQLite 存储（WAL、迁移、写队列、并发、Fail-Closed）、i18n/审计脱敏/API 签名等�?它们**不能**替代 Minecraft 内玩家路径的实机验证�?
## 5. Mixin 目标静态校验（PASS�?1/41�?
26.4.1 �?Mojang 官方名与 1.21.11 Yarn 名不同，Mixin �?`@Inject(method="...")` �?`@Shadow`
是字符串/字段，javac 不会校验。新增开发工�?`tools/verify_mixin_targets.py`：解�?5 �?mixin
类并通过 `javap` 对照 26.4.1 client jar 检查每个注入方法的名称、参数表（去�?CallbackInfo/CallbackInfoReturnable）以�?@Shadow 成员�?
```
$ python tools/verify_mixin_targets.py
41 mixin target checks, 0 failure(s), jar=...\fabric-loom\26.4.1\minecraft-client.jar
```

覆盖�?- `PlayerManagerMixin` �?`PlayerList.placeNewPlayer(Connection, ServerPlayer, CommonListenerCookie)`（防顶号）；
- `ServerPlayNetworkHandlerMixin` �?`ServerGamePacketListenerImpl` �?27 个包处理方法
  （`handleMovePlayer`、`handleChatCommand`、`handleCustomCommandSuggestions`、`handleClientInformation`�?  `handlePlayerAction`、`handleUseItemOn`、`handleUseItem`、`handleInteract`、`handleContainerClick`�?  `handleSetCreativeModeSlot`、`handlePickItemFromBlock/Entity`、`handleChangeGameMode`�?  `handlePlayerAbilities`、`handleTeleportToEntityPacket`、`handleSetCarriedItem`�?  `handleContainerButtonClick`、`handlePlaceRecipe`、`handleSignUpdate`、`handleSetBeaconPacket`�?  `handleRenameItem`、`handleSelectTrade`、`handlePlayerCommand`、`handleClientCommand`�?  `handleMoveVehicle`、`handlePlayerInput`、`onDisconnect`）以�?`@Shadow public ServerPlayer player`�?- `MinecraftClientMixin` �?`Minecraft.startAttack()`、`continueAttack(boolean)`、`startUseItem()`�?- `ClientPlayerInteractionManagerMixin` �?`MultiPlayerGameMode.startDestroyBlock` /
  `continueDestroyBlock` / `destroyBlock` / `useItemOn` / `useItem` / `attack` / `interact`�?- `GuiMixin` �?`Gui.screen()`、`Gui.setScreen(Screen)`�?- `@Mixin` 目标类本身均通过 javac 编译（`@Mixin(X.class)` 强类型）�?
真实服务端启动时 `PlayerManagerMixin` 目标�?`PlayerList` 必定已加载且 Mixin 报告未报�?（`defaultRequire: 1`，若目标缺失会启动失败）；客户端 mixin 因未启动真实客户端，仅静态校验�?
## 6. 真实 Fabric 26.4.1 Dedicated Server（PASS；无真实玩家连接�?
测试服：`scratch/probe-2641/server`（dedicated，端�?25791，RCON 25792，`online-mode=false`�?世界 `world`，mods = �?jar + Fabric API 0.170.1+26.4.1；JDK 25.0.4.1；EULA 已在本地接受）�?最终一次运行使�?*最�?SHA �?jar**（`D9A9DA38…`）与全新 `world`/`config`/`logs`�?
### 6.1 启动日志（摘录；完整 `evidence/final-server.log`�?
```
[main/INFO]: Loading Minecraft 26.4.1 with Fabric Loader 0.20.1
[main/INFO]: Loading 44 mods:
    - unilogin 1.0.0
[main/INFO]: [UniLogin] Fabric 26.4.1 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)
[main/INFO]: [UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)
[Server thread/INFO]: [UniLogin] Fabric 26.4.1 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)
[Server thread/INFO]: Starting minecraft server version 26.4.1
[Server thread/INFO]: Starting Minecraft server on 127.0.0.1:25791
[Server thread/INFO]: Done (2.634s)! For help, type "help"
[Server thread/INFO]: RCON running on 127.0.0.1:25792
[Server thread/INFO]: Saving chunks for level 'ServerLevel[world]'/unilogin:void
```

- Mixin 子系统为 `0.8.7`（Fabric Loader 0.20.1 自带 `sponge-mixin 0.17.5+mixin.0.8.7`），
  server 启动无任�?mixin 报错；最终日志中 `ERROR|Exception|Caused by|Failed` 计数 = **0**�?- `unilogin:void` �?26.4.1 数据包加载器成功注册并随启动/停服保存；`world/dimensions/unilogin/void/`
  目录实际生成（`data/minecraft/{chunk_tickets,raids,world_border}.dat`）�?- 修复过程（真实失�?�?修复 �?通过，证据保留）�?  1. 首启失败：`Registry loading errors �?unilogin:void: No key has_ender_dragon_fight` —�?26.4.1
     dimension_type schema 新增必需字段；更�?`void.json`（加 `default_clock: "minecraft:the_end"`�?     `has_ender_dragon_fight: false`，bed_rule 改为新格式）后通过�?  2. 二启失败：`UnsupportedOperationException: Invalid argument type: string()` �?     `Commands.argument(StringArgumentType.greedyString())` —�?26.4.1 命令参数改成
     `SerializableArgument`，改�?`net.minecraft.commands.arguments.StringArgument.greedyString()`
     后通过（日�?`build2.log`→`build4.log`）�?- 说明：未发生玩家加入，因此与玩家相关的运行路径（网络包往返、保护、GUI、标题、void 传送）
  未在本次服务�?smoke 中触发，�?§8�?
### 6.2 RCON 管理员命令（真实响应�?
```
unilogin help �?UniLogin commands: /login <password>, /register <password> <confirm>, /logout,
  /changepassword <old> <new>, /unilogin gui; admins: /unilogin
  register|unregister|changepassword|forcelogin|unban|info|binduuid|migrate|reload|purge
unilogin reload �?Configuration and language files reloaded.
list �?There are 0 of a max of 5 players online:
unilogin info Notch �?Target player or account not found.
```

（RCON 客户端为 `scratch/probe-2641/rcon.py`，本地一次性密码，不写入仓库。）
管理员命令注�?派发、权限分支（控制台放行）、i18n 渲染、reload 都真实执行成功；
`unilogin info Notch` 失败路径返回本地化文本并写审计（�?6.4）�?
### 6.3 优雅停服

RCON `stop` �?`Stopping the server` �?`[UniLogin] stopped; sessions cleared=0` �?`Saving players` �?四维�?chunks 保存 �?`Thread RCON Listener stopped`，进�?`EXITCODE=0`�?（`evidence/final-server.log` 末尾；`server.log` 中记录了 `EXITCODE=0`。）

### 6.4 落盘文件与配�?数据�?审计

- `config/unilogin/config.json`�?430 B 首次生成）：`protocol.chatReminderIntervalSeconds=10`�?  `chatReminderDisplay="title"`、`isolationMode="lockdown"`、`authTimeoutSeconds=60`�?  `commands.adminOpLevel=4` —�?�?`docs/UX_STANDARD.md` / RUNTIME 默认一致�?- `config/unilogin/unilogin.db`（停服后 77,824 B）：SQLite `journal_mode=wal` 初始�?  （停�?checkpoint 后为单文件）、`pragma integrity_check = ok`；表
  `unilogin_accounts`、`unilogin_ip_bans`、`unilogin_meta`、`unilogin_pending_restore`
  �? `sqlite_sequence`）；`unilogin_meta` �?`schema_version=1`、`schema_updated_at`、`registration_gate=0`�?- `logs/unilogin-audit.log`：JSONL；含 `ADMIN_CMD` `reload` `INFO` `SUCCESS` �?  `info Notch` `WARN` `DENIED`/`ERR_TARGET_NOT_FOUND`（真�?RCON 动作产生）�?- 证据文件（scratch，不提交）：`scratch/probe-2641/evidence/{final-clean-build.log,
  final-test-rerun.log, final-server.log, final-config.json, final-audit.log}`�?
## 7. 26.4.1 API 迁移清单（相�?1.21.11-Fabric 参考实现）

源码�?`1.21.11-Fabric` HEAD �?*文件�?*移植（无 merge/rebase/cherry-pick；独�?orphan 历史），
全部�?26.4.1 jar �?`javap` 与编译错误逐项修正�?
- **映射**：Yarn �?Mojang 官方名（`ServerPlayerEntity→ServerPlayer`、`ServerWorld→ServerLevel`�?  `MinecraftClient→Minecraft`、`Text→Component`、`Identifier→Identifier`�?.21.11 起官方名已为
  Identifier）、`GameMode→GameType`、`NbtCompound→CompoundTag`�?  `PlayerScreenHandler→InventoryMenu` �?90+ 导入；具体类映射�?1.21.11 Yarn↔Mojmap 联表辅助�?  �?26.4.1 jar 实际存在为准）�?- **网络**：`CustomPayload.Id`→`CustomPacketPayload.Type<T>` + `type()`�?  `PacketCodec`→`StreamCodec.ofMember`；`PayloadTypeRegistry.playC2S()/playS2C()`�?  `serverboundPlay()/clientboundPlay()`；`RegistryByteBuf`→`RegistryFriendlyByteBuf`�?  `ServerPlayNetworking.registerGlobalReceiver(ID, (payload, context) -> �?` �?`context.player()`/`server()`�?- **命令/权限**：`CommandSourceStack.sendFeedback`→`sendSuccess`；`Commands.getDispatcher()` 移除
  �?�?`CommandRegistrationCallback` 中缓�?dispatcher（用�?reload 别名刷新）；权限改为
  `net.minecraft.server.permissions.PermissionSet` / `Permissions.COMMANDS_*` /
  `CommandSourceStack.permissions()` / `ServerPlayer.permissions()`�?  `StringArgumentType`→`net.minecraft.commands.arguments.StringArgument`�?6.4.1 �?  `SerializableArgument` 体系；`StringArgument.greedyString()`/`getString()`）�?- **玩家/世界**：`getUuid→getUUID`、`getEntityWorld→level()`、`getIp→getIpAddress`�?  `getYaw/getPitch→getYRot/getXRot`、`getRegistryKey→dimension()`、`ResourceKey.getValue→identifier()`�?  `getOverworld→overworld()`、`getRespawnData().pos()`、`getHeight(Heightmap.Types,�?`�?  `getMinY()`；`ServerPlayer.teleport(ServerLevel,�?Set<Relative>,�?`→`teleportTo(...)`�?  `ServerGamePacketListenerImpl.requestTeleport`→`teleport`、`sendPacket`→`send`�?  `setVelocity→setDeltaMovement`、`addVelocity` 等（由编译错误逐项确认）；
  `getSpawnPoint`/`getTopY`/`getBottomY` 移除�?- **容器/背包**：`playerScreenHandler→inventoryMenu`、`currentScreenHandler→containerMenu`�?  `networkHandler→connection`、`closeHandledScreen→closeContainer`、`getCursorStack/setCursorStack�?  getCarried/setCarried`、`syncState→sendAllDataToRemote`、`sendContentUpdates→broadcastChanges`�?  `Inventory.clear→clearContent`、`markDirty→setChanged`、`readData/writeData→load/save`（新
  `TypedInputList/TypedOutputList`）�?- **NBT/存储**：`NbtIo.readCompound→NbtIo.read`、`TagValueOutput.create(ProblemReporter, �?�?  createWithContext(...)` �?`buildResult()`、`put→store`、`getListAppender→list`�?  `TagValueInput.create(...)` + `read/listOrEmpty`、`ProblemReporter.EMPTY→DISCARDING`�?  `getRegistryManager→registryAccess()`；`Tag.COMPOUND_TYPE` �?`instanceof CompoundTag`�?- **实体状�?*：`Abilities.allowFlying→mayfly`、`sendAbilitiesUpdate→onUpdateAbilities`�?  `getHungerManager→getFoodData`、`setSaturationLevel→setSaturation`、`getFireTicks/
  setFireTicks→getRemainingFireTicks/setRemainingFireTicks`、`getAir/getMaxAir/setAir�?  getAirSupply/getMaxAirSupply/setAirSupply`、`getAttacker/setAttacker�?  getLastHurtByMob/setLastHurtByMob`、`interactionManager→gameMode`�?  `player.gameMode.getGameMode()→player.gameMode()`、`changeGameMode→setGameMode`�?  `getDefaultGameMode→getDefaultGameType`�?- **聊天**：`ChatFormatting.byCode→getByCode`、`isColor()` 移除（以 ordinal < OBFUSCATED 判定）�?  `Style.withUnderline→withUnderlined`、`Text.asOrderedText→Component.getVisualOrderText`�?  `ServerPlayMessage.getContent()` 等适应 `PlayerChatMessage.signedContent()`�?  `ClickEvent.RunCommand`/`HoverEvent.ShowText` 不变�?- **GUI**�?6.4.1 渲染/输入重做）：`Screen.render(DrawContext,mouseX,mouseY,delta)` �?  `extractRenderState(GuiGraphicsExtractor)`；`GuiGraphics`→`GuiGraphicsExtractor`�?  `AbstractWidget.renderWidget→extractWidgetRenderState`；`appendClickableNarrations�?  updateWidgetNarration`；`DrawContext.fill/drawCenteredTextWithShadow` �?  `GuiGraphicsExtractor.fill/centeredText`；`Screen.client/textRenderer` �?`minecraft/font`�?  `close()→onClose()`、去�?`getNarratedTitle()`；`Button.Builder.dimensions→bounds`�?  `Tooltip.of→Tooltip.create`、`EditBox.setText/getText→setValue/getValue`�?  `addDrawableChild→addRenderableWidget`、`visible`→`setVisible`；`KeyInput→KeyEvent`�?  `Click→MouseButtonEvent`、`InputWithModifiers.isEscape()/isConfirmation()/isCycleFocus()`�?  LWJGL 不在 26.4.1 编译类路�?�?去除 `org.lwjgl.glfw.GLFW` 依赖（仅 EyeButton �?Space �?keycode 32）�?- **客户端会�?屏幕**：`Minecraft.currentScreen→gui.screen()`、`Minecraft.setScreen→gui.setScreen()`�?  `getNetworkHandler→getConnection()`（`ClientPacketListener.getConnection()` 返回 `Connection`）；
  `options.language→options.languageCode`；`isOnThread→isSameThread`�?  `disconnect(Component)` �?`Connection.disconnect(Component)` / `Minecraft.disconnect(Screen, boolean)`�?  弹窗守卫改为新的 `GuiMixin`（`Gui.setScreen`）；`doAttack→startAttack`�?  `handleBlockBreaking→continueAttack`、`doItemUse→startUseItem`�?  `ClientPlayerInteractionManager`→`MultiPlayerGameMode`（`attackBlock→startDestroyBlock`�?  `updateBlockBreakingProgress→continueDestroyBlock`、`breakBlock→destroyBlock`�?  `interactBlock→useItemOn`、`interactItem→useItem`、`attackEntity→attack`�?  `interactEntity(AtLocation)→interact`）�?- **数据�?*：`ServerboundMovePlayerPacket.changesPosition→hasPosition`�?  `ServerboundCommandSuggestionPacket.getCompletionId→id()`�?  `ServerboundClientInformationPacket.options().language()→information().language()`�?  `ServerboundUseItemOnPacket.getBlockHitResult→hitResult()`�?  Mixin `@Inject` 目标方法名全部改�?26.4.1 名称（见 §5）�?- **维度数据**：`data/unilogin/dimension_type/void.json` 适配 26.4.1 schema
  （`has_ender_dragon_fight:false`、`default_clock:"minecraft:the_end"`�?  `bed_rule.destroy_on_use`、`straw_bed_rule` 可省略）；`data/unilogin/dimension/void.json`
  （flat + `minecraft:the_void` + `layers: []`）不变�?
## 8. 未验证项与限制（如实标注�?
### 8.1 原始协议 raw E2E �?UNVERIFIED
未执�?Challenge→ClientHello→AuthSubmit→AuthResult �?26.4.1 真实连接。原因：现有 raw/协议
测试栈（`cross-e2e` �?`minecraft-protocol@1.68.0` + `minecraft-data`�?*仅支持到 26.1**，无
26.4.1 的协议数�?包表；自�?26.4.1 握手+Configuration+Play 客户端超出本轮时间盒。服务端启动�?自定义载荷注册代码、命令注册真实执行；协议编解�?加密/向量�?74 项纯 Java 测试覆盖（�?）�?**不能据此声称 26.4.1 实机注册/登录通过�?*

### 8.2 真实 26.4.1 客户�?�?UNVERIFIED
未启动真�?Minecraft 26.4.1 客户端，因此下列**仅编�?+ 单测/静态检�?*，无实机截图/行为证据�?GUI（AuthMe 标题/眼睛按钮/Time+Attempts/小窗 854×480/新渲�?API）、常驻彩色渐�?title 与每�?副标题倒计时、`chat` 模式短提醒、`interval=0`、单�?logout、绿色确认、客户端本地 ghost 封锁
（`MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin` �?26.4.1 目标名已静态校验）�?`lockdown`/`void` 实机隔离与回传、`/register` `/login` 等玩家聊天命令路径、防顶号 Mixin �?玩家连接行为�?*客户端代码按 26.4.1 API 编译通过，但未经客户端运行验证�?*

### 8.3 跨加载器 �?UNVERIFIED / N/A
26.4.1 暂无 Forge/NeoForge 分支产物；`unilogin:auth` 线上字节�?Protocol v1 冻结实现与向量测�?约束，未�?26.4.1 跨加载器互连实测�?
### 8.4 其他
- **TrueUUID**：反射桥（`TrueUuidBridge`）按编译；无 26.4.1 上游 TrueUUID 插件可测�?- **�?JDBC 后端**（MySQL/MariaDB/PostgreSQL/H2）：代码与单元测试覆盖配�?驱动路径（H2 �?  �?Java 测试），未接真实数据库服务；默认 SQLite 已实机验证�?- **void 隔离实机**：数据维�?`unilogin:void` 已被真实服务端加载并保存（�?.1），但未实际把玩�?  传送进�?回传；`lockdown` �?`void` 的玩家行为未实机验证。`void` �?`safeSpawn`/`inventoryBackup`
  同开回退 `lockdown` + WARN（策略测�?代码路径）�?- **pending_restore/inventoryBackup/safeSpawn**�?*防顶�?*�?*IP 会话/代理/TL** 等安全路径：
  �?Java/策略测试覆盖；真实玩家连接未验证�?- **GTNH/旧版**：不适用本分支（26.4.1 �?Fabric / Java 25）�?- **title 渐变颜色实现**沿用�?1.21.11 �?`ReminderStyle`/`ChatFx` 组件构建代码�?6.4.1 �?  `Component`/`Style` API 编译通过），未真机查看颜�?渐变渲染�?
## 9. 复现命令

```powershell
# 1) 构建（确�?JAVA_HOME �?JDK 25；若代理不可用则命令行覆盖为空）
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.4.1'
.\gradlew.bat clean build --console=plain
.\gradlew.bat test --rerun-tasks --console=plain

# 2) 产物
Get-ChildItem build\libs
Get-FileHash build\libs\UniLogin-1.0.0-26.4.1-Fabric.jar -Algorithm SHA256

# 3) Mixin 目标校验（需�?26.4.1 client jar，可传路径；默认�?~/.gradle/caches/fabric-loom/26.4.1�?python tools\verify_mixin_targets.py

# 4) Dedicated server smoke（scratch/probe-2641/server：Fabric Loader 0.20.1 + Fabric API 0.170.1�?#    放入�?jar；JDK 25 运行 fabric-server-launch.jar nogui；见 evidence/final-server.log�?```

环境限制说明：本次没有可用的 RCON/命令行端口之外的真实玩家客户端；因此 §6 的“真实服务端�?证据止于启动、加载、管理员命令与落盘。所有临时世�?配置/日志/RCON 密码均在
`D:\Project\UniLogin-scratch\probe-2641\`，未提交到仓库�?
## 10. 与契�?UX 标准的偏�?
- **主契约（Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0�?*：无偏离；线缆格式、加密�?  表结构、API 签名沿用冻结实现与测试�?- **�?UX_STANDARD 增补**：新增配�?`protocol.isolationMode`（默�?lockdown / �?void）�?  `chatReminderIntervalSeconds`（默�?10）、`chatReminderDisplay`（默�?title / �?chat）；
  新增 `data/unilogin/{dimension,dimension_type}/void.json`�?0 语种新增 title/subtitle 提醒�?  （总键�?166/语言；key parity 测试通过）。默认值与 main `docs/UX_STANDARD.md` 一致�?- **26.4.1 特有适配/偏差**：无 Yarn 映射，源码使�?Mojang 官方名（非契约偏离，属版本现实）�?  26.4.1 �?GUI 渲染/输入 API �?1.21.11 不同（见 §7），GUI 交互实现�?26.4.1 API 重写而非照搬�?  26.4.1 客户端屏幕由 `Gui` 管理（`GuiMixin` 代替�?`MinecraftClientMixin` 的弹窗守卫）�?  `void` 数据 JSON �?dimension_type 使用 26.4.1 schema（`has_ender_dragon_fight`、`default_clock`）�?- **未验证项**：�? 所列均为未验证，不是已通过�?