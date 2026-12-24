# UniLogin 1.21.11-Fabric — 验证记录（VERIFICATION）

> 本文只记录**实际执行**的命令、结果与证据；未执行/未验证项在 §7 如实标注，不把构建成功、raw 客户端或旧版本结果当作 1.21.11 真客户端证明。
> 分支：`1.21.11-Fabric`（orphan，独立历史，无共同父提交；不与其他分支 merge/rebase）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件副本，SHA-256 与 main 一致）
> 体验增补规范：`main` 最新 `docs/UX_STANDARD.md`（2026-12-25 默认 void/actionbar 版；副本 `docs/UX_STANDARD.md` 与 main 逐字节一致）；`docs/RETROFIT_CHECKLIST.md` 副本亦与 main 一致
> 参考实现：`1.20.1-Fabric`（最终候选 `0b01bf92`/文档 HEAD `49cd4af`，82 tests）与 `1.21.1-Fabric`（最终代码 `c4eee38`/验证 HEAD `07fa5f9`，83 tests）——按 1.21.11 真实 API 独立实现；本分支为全新 orphan 历史
> 作者/提交者：`Codfish789 <codfish@codfish.top>`
> 交付物：`build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar`（唯一 Universal Jar）
> **最终候选 JAR（task-109 retrofit）：21,801,944 B，SHA-256 `18fe5168cc7c956273d47353f543c7fde4889f36044dddc37a09798ac27f8ddd`**（2026-12-25 06:47 CST clean build；§5 全部 raw E2E 均在该字节上执行）
> 前序基线：`88f03f9`（旧候选 `00679fa8…`，默认 lockdown、无 actionbar/安全 retrofit；已被本文件取代）

---

## 1. 构建环境与工具链

| 项 | 值 |
| --- | --- |
| OS | Windows 11，工作树 `D:\Project\UniLogin-worktrees\1.21.11-Fabric` |
| Gradle | Wrapper **9.9.4**（`gradle/wrapper/*` 入库；wrapper jar 入库） |
| 运行 Gradle 的 JVM | **JDK 25.0.4.1**（Loom 1.20.2 / Gradle 9.9.4 要求 `org.gradle.plugin.api-version=9.9.0`、`jvm.version=25`） |
| 编译 toolchain | **Java 21**（`java.toolchain.languageVersion=21`、`options.release=21`）→ class **major 65** |
| Fabric Loom | **1.20.2** |
| Minecraft | **1.21.11** |
| Yarn | **1.21.11+build.6**（v2） |
| Fabric Loader | **0.20.1** |
| Fabric API | **0.141.7+1.21.11**（networking-api-v1 5.1.6、message-api-v1 6.1.12、events-interaction-v0 4.1.1、lifecycle-events-v1 2.6.15、command-api-v2 2.4.7 等） |
| 服务端运行 JVM | **JDK 21.0.12.1**（Minecraft 1.21.11 / Fabric API 需 Java ≥21） |
| 代理 | `http://127.0.0.1:7897`（`~/.gradle/gradle.properties` systemProp；installer 使用 `HTTP(S)_PROXY`） |
| 内嵌运行库（全部 **flat** 进主 jar 根） | sqlite-jdbc 3.46.1.3、mysql-connector-j 8.0.33、mariadb-java-client 3.3.3、postgresql 42.7.3、h2 2.2.224、HikariCP 5.1.0、bcrypt 0.10.2、bytes 1.5.0 |
| 不 shade | Minecraft、Fabric API、Fabric Loader 均不内嵌（JAR 内 `net/minecraft/*`=0、`net/fabricmc/*`=0、`com/mojang/*`=0 条目） |

### 1.1 前序 1.21.11 移植适配（已在 `88f03f9` 验证，仍有效）

- **自定义载荷**：Fabric API 0.141.7（networking-api-v1 5.1.6）无 `FabricPacket`/`PacketType`；`UniLoginPayload` 为 `record implements CustomPayload` + `CustomPayload.Id` + `PacketCodec<RegistryByteBuf, UniLoginPayload>`，公共入口 `PayloadTypeRegistry.playC2S()/playS2C().register(...)`；payload body 逐字节是 `[u8 messageType] || appFrame`，无长度前缀/额外封套。
- **实体/服务端/世界**：`ServerPlayerEntity.getWorld()/getServer()/getServerWorld()` → `getEntityWorld()`；`getRunDirectory()` 返回 `Path`；`getSpawnPos()` → `getSpawnPoint().getPos()`；`teleport(ServerWorld,x,y,z,Set<PositionFlag>,yaw,pitch,boolean resetCamera)`（统一 `resetCamera=true`）；GameProfile 为 record（`name()`/`id()`）。
- **NBT/背包恢复**：`NbtWriteView`/`NbtReadView` + `ReadView.getTypedListView("inventory", StackWithSlot.CODEC)` + `PlayerInventory.writeData/readData` + `ItemStack.CODEC`；`NbtList.getHeldType()` → `getType()`；`NbtIo.write(NbtElement, DataOutput)`。
- **权限**：`hasPermissionLevel(int)` → `PermissionLevel.fromLevel(level)` + `new Permission.Level(...)` + `getPermissions().hasPermission(...)`。
- **网络/事件**：`onDisconnected(DisconnectionInfo)`；`PickFromInventoryC2SPacket` 拆分为 `PickItemFromBlockC2SPacket` + `PickItemFromEntityC2SPacket`；`onChangeGameMode`/`onUpdatePlayerAbilities`/`onSpectatorTeleport` 守卫；`UseItemCallback` 返回 `ActionResult`；`ClickEvent.RunCommand`/`HoverEvent.ShowText`。
- **客户端 GUI API**：`Screen.keyPressed(KeyInput)`；`TextFieldWidget.addFormatter`；眼睛按钮继承 `ClickableWidget` 自绘；`MinecraftClient.disconnect(Text)`。
- **void 维度**：仅 `data/unilogin/dimension/void.json` + `dimension_type/void.json` 两个 JSON（`minecraft:flat` + `minecraft:the_void` + `layers: []`；1.21.11 新 schema：`attributes`、`timelines: "#minecraft:in_end"`、`skybox: "end"`、`has_fixed_time`、`min_y:-64`/`height/logical_height:384`）。**无任何 Java 维度注册**（无 `Registry.register`/`DimensionType`/`new ServerWorld`/`ModDimension`；Java 仅 `getWorld(RegistryKey)` 只读查找/传送）。

### 1.2 本次 task-109 retrofit 的 1.21.11 专项适配（相对 1.21.1 参考实现）

1. **actionbar + i18n（1.21.11 API）**：使用原版 `OverlayMessageS2CPacket(actionbar)`；`subtitle` 仅命令（10 语种去秒），新增 `unilogin.reminder.actionbar`（10 语种，共 **167 keys**）；`ReminderStyle.remainingAttemptsForDisplay` 用真实 `remainingAttempts`（Register/Login 初值 3；错密 3→2→1；踢出前 1）；每秒 `sendTitleActionbarRefresh` 只重发 overlay（不重发 title/fade）；错密结果立即刷新；`onClientLocale` 在有效 locale 变化且 `UNAUTHENTICATED && UI_CHAT && titleShown && display=title && interval>0` 时整组重发 title+subtitle+actionbar（不重置 deadline/attempts、不重复 guide、不 clear）；无 ClientHello 迟到 `ClientOptionsC2SPacket` 同样刷新；`hello=true` 首帧即该语言；踢出前 `ClearTitles` + 空 overlay 再 Disconnect（先 disconnect 再同 tick `restoreFromVoid`，`isolationVoidDisconnecting` 临时关闭 outbound 过滤）。
2. **默认 void + 硬冻结**：`protocol.isolationMode` 默认/缺失/非法/非字符串 → `void` + WARN；显式 `lockdown` 保留；`safeSpawn`/`inventoryBackup` 同开回退 lockdown+WARN；`IsolationPolicy.movementFrozen`/`movedBeyond(1e-4)`；`onMovePacket` **无 250ms 节流**（位置变化立即 `requestTeleport` 回锚）；tick **每 tick** 以 `1e-4` 查位置/维度并拉回；look-only 包放行并同步锚点朝向（不重置视角）；`lastCorrectionAt` 只用于诊断/不参与节流；void 维度仅 datapack JSON；SPECTATOR + 每 UUID 512 格网格 y=100。
   - **1.21.11 客户端 Input 机制（编译/字节码已核对，未真机）**：`ClientPlayerEntity.tickMovement()` 在字节码 offset 158 调用 `Input.tick()V`；之后 `super.tickMovement()` → `LivingEntity.tickMovement()` 再调用 `tickMovementInput()`。1.21.11 `Input` 已改为 `PlayerInput playerInput`（record）+ `Vec2f movementVector`（protected，`tick()` 被 `KeyboardInput.tick()` 重填）。新增 `ClientPlayerEntityMixin`：HEAD + **`@At(value="INVOKE", target="Lnet/minecraft/client/input/Input;tick()V")` `shift=AFTER`** + TAIL 三处清零（`playerInput` 置全 false、`movementVector` 经 `InputAccessor` 置 `Vec2f.ZERO`、velocity=0、sneak/sprint=false）；`InputAccessor` 为独立 `@Mixin(Input.class)` `@Accessor("movementVector")`，注册进 `unilogin.client.mixins.json`。修改只影响本地输入；服务端每 tick 拉回为 vanilla/无 Mod 兜底。
   - **1.21.11 服务端拉回 API**：`refreshPositionAndAngles`/`networkHandler.requestTeleport` 未变；`teleport` 统一 8 参 `resetCamera=true`。
3. **安全（1.21.11 真实包清单）**：
   - **C2S allowlist-deny**：`IsolationSecurityPolicy.LOCKED_C2S_DENY=50`（46 play + 4 common）、`LOCKED_C2S_ALLOW=12`，并集为**真实 1.21.11 全部 62 个 play-phase C2S handler 包**（`ServerPlayNetworkHandler`/`ServerCommonNetworkHandler` 的 `onXxx(Packet)` 方法反射枚举，测试断言相等、互斥、无遗漏）；每个 deny 包均有对应 `@Inject(method="<真实 handler>")` 守卫（测试反射 handler + 源码文本核对）。
   - **1.21.11 包重命名/新增**：`PickFromInventoryC2SPacket` 不存在 → `PickItemFromBlockC2SPacket` + `PickItemFromEntityC2SPacket`；新增守卫 `BundleItemSelected`、`ChangeGameMode`、`DebugSubscriptionRequest`、`SetTestBlock`、`SlotChangedState`、`TestInstanceBlockAction`；common 新增 `onCustomClickAction`、`onCookieResponse` 守卫；`SpectatorTeleportC2SPacket` 原有守卫保留。**allow-list 新增**：`AcknowledgeChunks`、`AcknowledgeReconfiguration`、`ClientTickEnd`、`PlayerLoaded`（1.21.11 连接/chunk 流水线/加载状态，不能读世界或移动；确保 void chunk 正常与流量不卡），另 `TeleportConfirm`/`KeepAlive`/`ClientOptions`/`CustomPayload`/`CommandExecution`/`ChatCommandSigned`/`ChatMessage`/`RequestCommandCompletions` 沿用。
   - **出站过滤 1.21.11 API**：`ServerCommonNetworkHandler.send(Packet, ChannelFutureListener)`（旧 `PacketCallbacks` 已改为 Netty `ChannelFutureListener`）HEAD 过滤，覆盖 `sendPacket` 与 `sendMessageToClient` 两条路径；`onPong`/`onResourcePackStatus` 同处。
   - **pre-void 过滤**：`PRE_VOID_S2C_DROP=60` 类（比 1.21.1 增补 1.21.11 新包 `EntityPositionSync`、`MoveMinecartAlongTrack`、`ProjectilePower`、`GameTestHighlightPos`、`Waypoint`、`WorldTimeUpdate`、`BlockValueDebug`/`ChunkValueDebug`/`EntityValueDebug`/`EventDebug`/`DebugSample`；移除不存在的 `ExperienceOrbSpawnS2CPacket`）。
   - **locked info 过滤**：`LOCKED_INFO_S2C_DROP=12` 类（BossBar/ChatMessage/ChatSuggestions/DeathMessage/PlayerListHeader/ProfilelessChatMessage/Scoreboard* 4 个/Team + 1.21.11 `WaypointS2CPacket`），另有 `PlayerListS2CPacket` 逐条只留自己、`PlayerRemoveS2CPacket` 只留自己、`GameMessageS2CPacket` 的 `multiplayer.player.joined/left/joined.renamed` 抑制（`TranslatableTextContent`）。
   - **顶号**：`ServerLoginNetworkHandler.onHello` HEAD 用 `rejectDuplicateLoginIdentity(name, profileId)`（1.21.11 `LoginHelloC2SPacket.name()/profileId()`）拦同名（忽略大小写）/同 UUID；`ServerConfigurationNetworkHandler.onReady` HEAD（`profile` 字段）与 `PlayerManager.onPlayerConnect` 为二/三层；旧会话保留。
   - **信息恢复/清除（1.21.11 真实 scoreboard API）**：`PlayerListS2CPacket`（`getEntries()`/`profileId()`/`getActions()`）自条目重建；`resyncScoreboardAndBossBarsAfterAuth` 在认证后重发 teams/objectives/scoreboard slots/CommandBossBar；`clearScoreboardTeamBossBarForLocked` 在 `/logout` 重锁时主动发 `TeamS2CPacket.updateRemovedTeam`、`ScoreboardScoreResetS2CPacket`、`ScoreboardObjectiveUpdateS2CPacket(..., REMOVE_MODE)`、19 个 `ScoreboardDisplaySlot.values()` 的 `ScoreboardDisplayS2CPacket(slot, null)`、`BossBarS2CPacket.remove(bar.getUuid())`；清除包经 `isolationListSyncBypass` 放行；服务端 teams/scores/viewers 不变（`/login` 恢复）。
   - **别名**：`FabricCommands.registerConfiguredAliases(server)` 在 `SERVER_STARTED` 注册 `/l /reg /cp /ul`（日志 `[UniLogin] registered configured command aliases after server start`）。
   - **1.21.11 线程修正（本轮实测发现并修复）**：Fabric `DISCONNECT` 事件/`onPreDisconnectRestore` 可在 Netty 线程运行；初版同时在 server 线程 `disconnect()` 中恢复并在 Netty 线程 `onDisconnect()` 再恢复，1.21.11 产生 `CHANGED_DIMENSION`/`Force-added player with duplicate UUID`/`Fetching packet for removed entity` 警告（raw 仍 28/28 通过）。已将 `onDisconnect` 在非 server 线程时 `server.execute` 延后（与 `onPreDisconnectRestore` 一致）；最终日志不再出现上述警告（仅一次 vanilla `handleDisconnection() called twice`，无害）。踢出顺序仍为 `networkHandler.disconnect(...)` 先发 Disconnect/clear，再同 tick `restoreFromVoid`。

---

## 2. 实际执行的构建 / 测试命令与结果

| 命令 | 结果 |
| --- | --- |
| `JAVA_HOME=C:\Program Files\Java\jdk-25.0.4.1 cmd /c "cd /d <wt> && gradlew.bat clean build --console=plain"` | **BUILD SUCCESSFUL in 28s**（2026-12-25 06:47 CST，日志 `D:\Project\UniLogin-scratch\impl-12111-fabric\logs\retro-build2.log`）；`clean`/`compileJava`/`processResources`/`jar`/`remapJar`/`test`/`build` 全通过 |
| 自动测试（由 `build` 执行；结果 XML `build/test-results/test/TEST-*.xml`） | **13 suites / 85 tests / 0 failures / 0 errors / 0 skipped** |
| 产物 | `build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar`（唯一），**21,801,944 B**，SHA-256 `18fe5168cc7c956273d47353f543c7fde4889f36044dddc37a09798ac27f8ddd` |
| 字节码 | `javap -verbose`：`UniLoginFabric`、`LoginScreen`、`ClientPlayerEntityMixin` 均 `major version: 65`（Java 21） |
| JAR 形状 | **3726 entries**；`net/minecraft/*`=0、`net/fabricmc/*`=0、`com/mojang/*`=0；含 `fabric.mod.json`（id `unilogin` 1.0.0、`environment:"*"`、main+client entrypoints、mixin 配置、depends `fabricloader>=0.20.0 / minecraft ~1.21.11 / java>=21 / fabric-api`）、`unilogin.mixins.json`、`unilogin.client.mixins.json`、5 个新 mixin/accessor 类（`ServerLogin`/`ServerConfiguration`/`ServerCommon`/`ClientPlayerEntity`/`InputAccessor`）与 `LockedPacketFilter`/`IsolationSecurityPolicy`；`META-INF/LICENSE-UniLogin`；10 语种 i18n/lang 各 **167 keys**；`data/unilogin/{dimension,dimension_type}/void.json` |
| Mixin 重映射 | manifest `Fabric-Loom-Mixin-Remap-Type: static`；Loom 1.20.2 静态重映射 mixin 注解目标，无 refmap 文件（该模式正常） |
| 内嵌库 | flat：`org/sqlite/*`、`com/mysql/*`、`org/mariadb/*`、`org/postgresql/*`、`org/h2/*`、`com/zaxxer/*`、`at/favre/*`；`META-INF/jars/` 无嵌套 |
| `Thread.sleep` / `LockSupport.park` 扫描（`src/main/java`） | **0 处** |
| `docs/` 与 main 一致性 | `LICENSE`、`.gitattributes`、`docs/UX_STANDARD.md`、`docs/RETROFIT_CHECKLIST.md`、`docs/acceptance/FIRST_BATCH.md`、`docs/contracts/{API,CONTRACT,I18N_KEYS,PROTOCOL,RUNTIME,SCHEMA}.md`、`protocol-vectors.json` SHA-256 与 main **全部 MATCH** |
| `git` | orphan 分支；`origin/1.21.11-Fabric` 推送；工作区干净；`build/`、`.gradle/`、`run/`、`logs/`、`*.db` 等由 `.gitignore` 排除 |

`85 tests` 分套：`ProtocolVectorsTest` 9、`SecurityKATTest` 6、`NonceLedgerTest` 5、`ConfigAndUtilTest` 10、`DatabaseTest` 11、`I18nAuditApiTest` 8、`ApiSignatureTest` 4、`ClientResetPolicyTest` 4、`ClientViewPolicyTest` 7、`ReminderStyleTest` 6、`IsolationPolicyTest` 6、`IsolationSecurityPolicyTest` 6、`RestoreCodecTest` 3。

---

## 3. 自动化测试覆盖（retrofit 新增/更新，真实断言）

| 测试类 | 覆盖 |
| --- | --- |
| `core.config.ConfigAndUtilTest` (10) | 全部 RUNTIME 默认值；**`protocol.isolationMode` 默认/missing/非法/非字符串 → `void` + WARN、显式 `lockdown` 保留**；`safeSpawn`/`inventoryBackup` 冲突 → 回退 lockdown + WARN；`chatReminderIntervalSeconds` 默认 10 / 0–300 / 非法回退；`chatReminderDisplay` 默认 `title` / `chat` / 大小写/trim/非法回退；reload 生效；别名冲突/保留字、IP 归一化/CIDR/白名单清洗等 |
| `core.I18nAuditApiTest` (8) | 10 语种每语种 **167 keys**（162 契约 + 4 提醒旧键 + 1 `unilogin.reminder.actionbar`）key 集合/占位符 parity；**subtitle 仅命令**（无 `{`/`&6`/`·`/`Use `、无秒数）；**actionbar** 含 `{seconds}`/`{attempts}`、`&6&l` 金色数字、`&7` 标签、`&8·`、无 `&b&l`/无 `UniLogin`；zh_cn 精确 `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`；回退/覆写/坏 JSON；`&` 颜色/legacy 展开；AuditLog 脱敏/不泄密/SIZE 轮转/事件枚举；API 事件顺序/异常隔离/SPI 校验 |
| `core.client.ReminderStyleTest` (6) | 常驻 title 仅 `title` 且 interval>0；渐变色跨度/夹取；倒计时向上取整/边界；timing 常量（fade 0/1000000/0、actionbar 每 1000ms）；`remainingAttemptsForDisplay`（3/2/1/0/254 原值；0xFF/255/-1 隐藏）；`refreshTitleOnLocaleChange` 真值表（有效 locale 变化 && UNAUTHENTICATED && CHAT && titleShown && title 模式 && interval>0） |
| `core.isolation.IsolationPolicyTest` (6) | **默认 void**：`normalizeMode`/`isValidMode`（void/VOID/trim/空/非法→void；显式 lockdown 保留）；`effectiveMode` 回退；void 网格点确定性、512 格间距、边界、多 UUID 分散；`returnDimension` 永不接受 `unilogin:void`；**`movementFrozen`/`movedBeyond(1e-4)`**（lockdown 仅 anchored 冻结；void 需 isolationVoidActive；look-only 不触发） |
| `core.isolation.IsolationSecurityPolicyTest` (6) | pre-void 60 类覆盖全部世界数据并保留登录/UI；C2S deny **50** / allow **12** 互斥，并集=**反射枚举的真实 1.21.11 62 个 play C2S handler 包**；每个 deny 包对应真实 handler 方法存在且感知 mixin 源码中 `@Inject(method="<handler>")` 存在；`SpectatorTeleportC2SPacket` 显式 deny；info drop 12 类含 1.21.11 `WaypointS2CPacket`；全部策略名反射核对真实 1.21.11 `Packet` 类，确认旧名 `PickFromInventoryC2SPacket`/`ExperienceOrbSpawnS2CPacket` 等不存在；**`LockedPacketFilter` 运行时 `Class` 集合与策略表反射比对一致** |
| `core.client.ClientViewPolicyTest` (7) | 标题仅表单名；Attempts 仅 Login 真实计数（0xFF/未知隐藏；Register 恒隐藏）；`authDeadline` 倒计时（Challenge 轮换不重置、只收紧）；Register 指引不含 `/login`；客户端锁仅在受保护认证会话；默认 reminder 策略/title |
| `core.protocol.ProtocolVectorsTest` (9)、`SecurityKATTest` (6)、`NonceLedgerTest` (5) | 16 wire 向量逐字节往返、AuthSubmit KAT（RSA-OAEP-SHA-256 MGF1-SHA-256 + AES-GCM + AAD）、篡改/重放/负向；BCrypt-SHA256 KAT/策略；一次性 nonce/重放/TTL；**wire 未改** |
| `core.db.DatabaseTest` (11)、`RestoreCodecTest` (3)、`ApiSignatureTest` (4)、`ClientResetPolicyTest` (4) | SQLite 四表/WAL/并发/恢复状态机/pending_restore 语义；恢复快照编解码；API 1.0.0 签名；客户端 reset 策略（同前序） |

---

## 4. 真实 Dedicated Server 环境（最终 JAR `18fe5168…`）

- scratch 服务端目录：`D:\Project\UniLogin-scratch\impl-12111-fabric\server`（不入库）。
- 安装：`fabric-installer-2.0.1.jar server -dir <server> -mcversion 1.21.11 -loader 0.20.1 -downloadMinecraft`；`mods/` = `UniLogin-1.0.0-1.21.11-Fabric.jar`（最终 SHA）+ `fabric-api-0.141.7+1.21.11.jar`；**无客户端 Mod**。
- `server.properties`：`online-mode=false`、`enforce-secure-profile=false`、`server-port=25811`、`rcon.port=25812`、`enable-rcon=true`、`level-type=minecraft\:flat`、`allow-flight=true`、`spawn-protection=0`、`view-distance=4`、`max-players=8`、`difficulty=peaceful`；`eula=true`。为 headless raw 长测把 scratch `pause-when-empty-seconds` 设为 0（1.21.x 空置暂停会令未经完整配置的 headless 探针等待；非产品默认/代码改动）。
- 启动（JDK 21.0.12.1，`-Xms512M -Xmx2G -jar fabric-server-launch.jar nogui`，日志 `impl-12111-fabric\logs\retro-server2.log`，全新 world/DB）：
  - `SpongePowered MIXIN Subsystem Version=0.8.7 ... Env=SERVER`；`- unilogin 1.0.0`、`- fabricloader 0.20.1`、`- java 21`、`- minecraft 1.21.11`
  - `[UniLogin] Fabric 1.21.11 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)`；`hooks registered (network channel unilogin:auth, commands, protection, lifecycle)`
  - `Found new data pack unilogin, loading it automatically`；`No key layers in MapLike[{}]`（空 layers flat 维度已知良性 ERROR 日志，不崩溃；1.20.1/1.20.4/1.21.1 均同）
  - `[UniLogin] Fabric 1.21.11 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)`
  - `Done (0.981s)! For help, type "help"`；`RCON running on 127.0.0.1:25812`
  - `[UniLogin] registered configured command aliases after server start`
  - `[UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`
  - **无 MixinApplyError/ClassNotFound/NoClassDefFound/客户端类加载异常**；server mixins + common/login/config mixins 全部成功应用（raw 实测行为对应）。
- 全新生成 `config/unilogin/config.json`（快照 `impl-12111-fabric\final\config-default-retro.json`）默认值实测：`protocol.{authTimeoutSeconds:60, chatReminderIntervalSeconds:10, chatReminderDisplay:"title", isolationMode:"void"}`；`security.hash.bcryptCost:12`、密码 6–64；测试中经 `unilogin reload` 临时改 `chatReminderDisplay=chat`、`chatReminderIntervalSeconds=0`、`authTimeoutSeconds=10`、`isolationMode=lockdown` 后均恢复默认（最终 `void`/`title`/`10`/`60`）。
- RCON 验证空维度（前序 + 本轮）：`execute in unilogin:void run time query gametime` → `The time is 1179`；存档写入 `ThreadedAnvilChunkStorage (void)`；正常停止：`Stopping the server` → `All dimensions are saved` → RCON 停止；`server/config/unilogin` 停服后仅 `config.json`+`unilogin.db`（WAL checkpoint 完成，无 `-wal`/`-shm`）。
- 最终服务端日志扫描：仅 `No key layers`(良性)、offline-mode 警告、loopback 代理 fail-closed 警告、一次 `handleDisconnection() called twice`（vanilla，无害）；**无 `CHANGED_DIMENSION`/duplicate UUID/`Fetching packet for removed entity` 警告**（初版曾出现，已在 §1.2.3 修复）。

---

## 5. 真实 Dedicated Server + raw 1.21.11 协议客户端 E2E（最终 JAR `18fe5168…`，2026-12-25 06:48–06:57 CST）

### 5.1 工具与 harness 适配

- raw 客户端：Node **24.21.0** + `minecraft-protocol 1.68.0` + `minecraft-data` 的 **`1.21.11`（protocol 774）**；真实 TCP 登录（handshake→login→configuration→play），configuration 阶段应答 `ping`→`pong`，按 vanilla 行为在 `chunk_batch_finished` 后回 `chunk_batch_received{chunksPerTick:9.0}`（1.21.11 raw 探针需要以收到 void chunks）。
- 脚本：由 1.21.1 retrofit 套件（`impl-1211-fabric\client`）复制到 `impl-12111-fabric\retro-client`，**仅改 `version:'1.21.11'` 与端口 25811/25812**；`raw97` 用 env 指向本轮 `final\results`/`final\logs`；`raw-protect-12111.js` 为前序自写探针。
- **仅 harness 适配（非产品代码）**：
  - 1.21.11 的 `position`/`look`/`position_look` 的 `onGround` 字段改为 `flags`（`MovementFlags` bitflag，`onGround`=bit0）；raw73/raw76/raw81 由 `onGround:true` 改为 `flags:1` 后移动包才真正发出。初版 raw73 = 8/16（未发移动包导致无 snap、register 失败），修复 harness 后 **16/16**。
  - 1.21.11 minecraft-data 的 `teams.mode` 是 mapper 字符串（`add/remove/change/join/leave`），raw97 初版按数字 `1` 过滤 `remove` 导致 7/10；把 harness 归一化为数字后 **10/10**（团队 remove 包实际已正确收到）。
  - raw-protect 初版未在 configuration 应答 `ping` 且空置暂停；修复后 10/10（见前序记录）；本轮在显式 lockdown 下复跑 10/10。
- 结果 JSON/日志：`impl-12111-fabric\results\`（full/command/fail3/timeout/lockdown-full/lockdown-cmd）与 `impl-12111-fabric\final\{results,logs}\`（raw69/69-zh/73/76/81/82/97/38/0/protect）；完整文件清单见 §9。

### 5.2 结果总表（最终 JAR；默认 `void` / `title` / 10s / 60s，除非注明）

| 场景 / 配置 | 结果 | 证据（结果 JSON / 日志） |
| --- | --- | --- |
| **默认 void** raw full（Challenge→Hello→ModeState/OpenGui→ModeSwitch→LOGIN unknown→REGISTER OK→LOGIN OK→错密→正确） | **23/23 PASS**（Challenge wireLen 370，前缀 `01554c474e000101`；AuthSubmit/AuthResult/KICK 同前序） | `results\final-raw-full-2026-12-24T22-48-33-540Z.json` |
| **默认 void** command main（无 ClientHello 原版路径；/register /login /logout /changepassword /unregister 默认拒 /unilogin help /权限拒 /pre-auth 拦截 /单条 logout） | **26/26 PASS** | `results\command-final-cmd-main-main-2026-12-24T22-48-47-160Z.json` |
| **默认 void** `raw69` 无 hello actionbar+i18n（en）：初始 1 条短 guide；`[ Register ]` 多色渐变，fade 0/1000000/0；**subtitle 精确 `/register <password> <confirm>`（无数字/`·`）**；**actionbar `Time left: Ns · Attempts left: N`**（gray/gold/dark_gray，秒数/次数金粗体）；24s 内 title/sub 各 1 次、无 clear、actionbar 每秒更新且单调递减、attempts=3；/register→ClearTitle+空 overlay+绿字、无残留；/logout→单条+`[ Login ]`+`/login <password>`+actionbar attempts 3；错密 1→`Attempts left: 2`、错密 2→`Attempts left: 1`（title/sub 保持、即时刷新）；第 3 次错密→**收到 `kick_disconnect`** + ClearTitle+空 overlay（2 次 clear/2 次空 overlay）、最后非空 actionbar attempts=1；重连→`[ Login ]`/attempts 3；/login→clear+绿字 | **28/28 PASS** | `final\results\raw69-result-2026-12-24T22-49-05-255Z.json`、`final\logs\raw69-*.log` |
| **默认 void** `raw69-zh`：zh guide/title `[ 注册 ]`/subtitle `/login <密码>`/actionbar 精确 **`剩余时间：N 秒 · 剩余次数：N`**（灰标签/金粗数字）；迟到 ClientSettings `zh_cn` 使 title+subtitle+actionbar **三件套**整组刷新（不重置 deadline/attempts、不重复 guide/不 clear）；en_us↔zh_cn 切换；错密中文 attempts；`/logout`→`[ 登录 ]`；hello=true 首帧即 zh；`/login` 恢复 | **27/27 PASS** | `final\results\raw69-zh-result-2026-12-24T22-49-58-541Z.json`、`.log` |
| **默认 void** `raw73` 冻结：默认 SPECTATOR+`unilogin:void` 网格；look-only 不 snap 且保留视角；位置包**无 250ms 节流立即回锚**（6 连发全部 snap、大位移 snap）、锚点保持最新 look；无 idle 校正刷屏；void 中 actionbar 每秒走；/register→主世界原位/gm0/clear/绿字；认证后可移动；/logout→同 void 点冻结+`[ Login ]`；/login→回移动后位置；再移动持久 | **16/16 PASS** | `final\results\raw73-result-2026-12-24T22-50-48-981Z.json` |
| **默认 void** `raw76` 安全：join→void 前 **`overworldChunksBeforeVoid=0, overworldSpawnsBeforeVoid=0, overworldPositionsBeforeVoid=0, overworldRespawnsBeforeVoid=0`**；进入 void 后收到 **117 个 void chunk**；`spectate` 单发/30 连发被拦→0 chunk/0 spawn/0 position/0 respawn 泄漏、A 不被传送；abilities/query_block_nbt/query_entity_nbt/recipe_book/advancement_tab/pong/steer_boat/arm_animation 等 denied 探针无泄漏不踢；/register→回主世界锚点 gm0/clear/绿字；认证后移动允许；/logout→void 同锚点冻结+`[ Login ]`；/login 回移动后位置；已注册玩家重连 **0 overworld 泄漏**+正常进 void（117 void chunks） | **17/17 PASS** | `final\results\raw76-result-2026-12-24T22-51-08-645Z.json` |
| **默认 void** `raw81` 顶号/别名：锁定 void 精确同名新连接被拒且旧会话保持功能；大小写变体被拒；已认证旧会话同名新连接被拒且旧仍可移动；正常关闭后重连成功；`/l /cp /ul` 锁定态识别；`/reg` 注册、`/l` 登录、`/cp` 改密后新旧密码；`/ul` 认证非 OP；服务端启动后别名注册生效 | **16/16 PASS** | `final\results\raw81-result-2026-12-24T22-51-44-151Z.json` |
| **默认 void** `raw82` 他人信息/玩家列表：A 锁定 player_info 仅自身（无 B）；B 加入/离开无 player_info/join/leave 聊天泄漏；`/register` 后恢复完整 player list（含 B）；`/logout` 移除 B 且再锁后不显示新玩家信息/join；`/login` 再恢复 | **8/8 PASS** | `final\results\raw82-result-2026-12-24T22-52-33-984Z.json` |
| **默认 void** `raw97` **有状态元数据探针**：RCON 建立 team（红+玩家 B）、objective（dummy+score B=7+sidebar）、bossbar（红+viewers @a）；①锁定初始/建元数据期间 **0** Team/Scoreboard/BossBar 包；②`/register` 后收到 team add、objective add、sidebar display、score=7、bossbar add（UUID）；③`/logout` 重锁收到 **team remove(mode 1)、reset_score(B,OBJ)、objective remove(action 1)、display clear(pos 1, name="")、boss_bar remove(action 1, 精确 UUID)**；④锁定期间 RCON 改分 9/改色/改 team **无新元数据包**且旧模型已清空；⑤`/login` 恢复 team/objective/display/score=9/bossbar add（同 UUID）；⑥第二轮 `/logout` 再清、`/login` 再恢复；⑦第三轮 `/logout` 再清 + 5s 内 5 轮改分(20..24)/改色/改 team 仍 0 新包；server 端 viewers/teams/scores 全程保持（由后续 auth 恢复证明） | **10/10 PASS** | `final\results\raw97-result-2026-12-24T22-53-05-028Z.json`、`final\logs\raw97-*.log` |
| **默认 void** `chatReminderDisplay=chat`（reload）`raw38`：无 title/subtitle/actionbar；每 ~10s 单行短 chat 含 `(Ns)`；初始 guide 1 条；`/logout` 单条后 `/login <password> (Ns)`；认证后停止 | **13/13 PASS** | `final\results\raw38-chat-result-2026-12-24T22-53-51-634Z.json` |
| **默认 void** `chatReminderIntervalSeconds=0`（reload）`raw0`：仅 1 条初始 guide；无 title/subtitle/actionbar/周期 chat | **4/4 PASS** | `final\results\raw0-result-2026-12-24T22-54-43-060Z.json` |
| **默认 void** `authTimeoutSeconds=10`（reload，测后恢复 60）timeout：约 10.0s 后 `KICK(26)` + `Login timed out (10s). Please reconnect and log in.` | **4/4 PASS** | `results\command-final-timeout-timeout-2026-12-24T22-54-58-967Z.json` |
| **默认 void** fail3（带 ClientHello）：第 1/2 次 `Incorrect password.`+新 Challenge；第 3 次 `KICK(25)`=`05554c474e00010500190000000000000000` + `Too many failed password attempts. Connection closed.` | **8/8 PASS** | `results\command-final-fail3-fail3-2026-12-24T22-55-14-676Z.json` |
| **显式 `isolationMode=lockdown`**（reload，测后恢复 void）raw full / command main / raw69 / raw-protect | **23/23 / 26/26 / 28/28 / 10/10 PASS**（旧 lockdown 无退化；raw69 在 lockdown 同样 28/28，含 KICK 25 后 `kick_disconnect`） | `results\final-lockdown-full-…json`、`results\command-final-lockdown-cmd-main-…json`、`final\results\raw69-result-…22-56-11…json`、`final\results\raw-protect-final-lockdown-protect-…json` |

**合计：默认 void 套件 200/200 PASS（13 场景/探针）；显式 lockdown 87/87 PASS（4 场景）；总计 287/287 PASS / 0 FAIL。**

- raw-protect（显式 lockdown）10 项：未认证移动取消并回发修正到锚点、RCON 位置不变；未认证挖方块取消+收到 `BlockUpdate` resync、草方块仍在、位置不变；`/register` 成功；认证后移动被接受。**服务端 ghost/预测纠正的证据**；客户端本地预测封锁仍 UNVERIFIED（§7）。
- 关键 wire 证据：Challenge wireLen 370/前缀 `01554c474e000101`（与 1.21.1/1.20.4 及冻结向量一致）；AuthSubmit `=288+ciphertextLen`（实测 351–354）；AuthResult OK wireLen 33；KICK(25)=`05554c474e00010500190000000000000000`；KICK(26)=`05554c474e000105001a0000000000000000`。**Protocol/Schema/API 未变**。

### 5.3 数据库 / 审计 / 日志脱敏实测（最终服）

- `server/config/unilogin/unilogin.db`（停服后）：表 `unilogin_accounts`/`unilogin_ip_bans`/`unilogin_pending_restore`/`unilogin_meta`/`sqlite_sequence`；`schema_version=1`；accounts **19** 行（全部一次性测试账号，OFFLINE，uuid NULL）；**19/19** `password_hash` 长度 80、前缀 `$unilogin$bcrypt-sha256$12$`（bad=0）；`ip_bans=0`、`pending_restore=0`；停服后无残留 WAL。
- `server/logs/unilogin-audit.log`：**53 行 JSONL**；事件 `ADMIN_CMD` 8、`IDENTITY_CONFLICT` 3、`LOGOUT` 20、`PASSWORD_CHANGE` 3、`REGISTER` 19；无密码/哈希/盐/密钥（sensitive hits=0）。
- 对 `server/logs/*.log`、`impl-12111-fabric\logs\*.log`、`final\logs\*.log` 全文扫描 `Pass!`/已知测试密码/`$unilogin$bcrypt-sha256$12$`：**服务端日志与审计 0 命中**（仅 scratch harness 自己的 `raw81-*.log` 记录了 harness 发出的测试命令参数，不是服务端输出/审计，不入库）。

---

## 6. 实现功能对照（RETROFIT_CHECKLIST / UX_STANDARD / 冻结契约）

- **提醒 UX**：title 常驻彩色渐变 `[ Register ]`/`[ Login ]`（fade 0/1000000/0，不因刷新/actionbar 重发）；subtitle 仅命令；**actionbar（原版 `OverlayMessageS2CPacket`）`Time left: Ns · Attempts left: N`**（10 语种独立 key，灰标签/金粗数字/深灰点；每秒；Register/Login 均显示；真实 attempts 3→2→1，错密即时；认证/GUI/切 chat/interval=0/踢出断开先 `ClearTitle`+空 actionbar 再断开；`/logout` 单条后重显；无 Mod/无 hello 同；迟到 locale 三件套刷新）；`display=chat` 10s 单行短 chat 无 title/actionbar；`interval=0` 仅 guide。**10 语种 167 keys parity**；subtitle 10 语种去秒（zh/en 连续文案；zh actionbar 精确 `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`）。
- **默认 void / 冻结**：`isolationMode` 默认/缺失/非法→`void`+WARN；显式 `lockdown` 保留；冲突回退 lockdown+WARN；`unilogin:void` **仅 datapack JSON**（无 Java 注册）；SPECTATOR + 每 UUID 512 格固定点（y=100）；`onMovePacket` 无 250ms 节流立即回锚；tick 每 tick `1e-4` 拉回；look-only 保留；客户端 `ClientPlayerEntityMixin`（Input.tick 之后 + HEAD + TAIL；`InputAccessor` 清 movementVector）本地冻结；认证/`/logout`/`/login gui`/重连救援/回锚点/gamemode；title/actionbar/i18n 在 void 正常。
- **安全**：C2S allow 12 / deny 50（真实 1.21.11 62 handler 反射 + 每 deny `@Inject` 存在性校验）；spectate 拦截；`send(Packet, ChannelFutureListener)` 统一出站过滤；pre-void 60 类 → join/已注册重连 **0 overworld chunk/0 spawn/0 position**（void 117 chunks 正常）；同名/大小写/同 UUID 顶号在 login hello 即拦（旧会话保留），config `onReady`/`onPlayerConnect` 二三层；player_info 仅自己、PlayerRemove 过滤、join/leave 系统消息抑制、Team/Scoreboard(sidebar)/BossBar/Chat/Death/Tab header-footer/Waypoint 隐藏；认证后恢复 PlayerList+Team+Scoreboard+CommandBossBar；`/logout` 重锁主动发 team remove/score reset/objective remove/全部 display 槽置空/viewer BossBar remove（服务端状态不变；清除包放行；再 login 恢复；可反复）；别名 server started 后注册；chat `/login` 三错踢（KICK25+disconnect，先清 title/actionbar）；`isolationVoidDisconnecting` 放行 ClearTitle/Overlay/Kick；`onDisconnect` 非主线程延后修复重复恢复警告。
- **前序基线**：BCrypt-SHA256/OAEP/AES-GCM/nonce/限流/命令/封禁/IP 会话/代理 fail-closed/SQLite WAL/多 JDBC/审计/10 语种/API/TrueUUID 保守/在线/LAN 等保持不变（85 tests 全绿）。
- **与冻结基线的偏差**：主契约无偏离；`protocol.isolationMode` 默认改为 `void`（UX_STANDARD 2026-12-25）；新增 actionbar key（每语种 167 keys）与 4 个提醒 key 文案去秒；`data/unilogin/*void*.json` 为 1.21.11 新 schema；新增 4 个 server mixin + `ClientPlayerEntityMixin`+`InputAccessor`、`LockedPacketFilter`、`IsolationSecurityPolicy` 纯 Java 策略；wire/Schema/API 未改。`docs/verifications` 记录所有未验项。

---

## 7. 未验证项、已知限制与风险（如实）

1. **真实 Minecraft 1.21.11 客户端：UNVERIFIED（本轮未运行）**。GUI 标题/眼睛/Time+Attempts/854×480、title 常驻彩色渐变/actionbar 的**屏幕视觉**、`ClientPlayerEntityMixin` 本地冻结是否达到按住 W/A/S/D/space/shift/sprint 位移 0.00、客户端本地 ghost 预测封锁、void 干净天空截图/Z 轴画面、Tab/Team/Scoreboard/BossBar 的真实 HUD 视觉（含 `/logout` 后 sidebar/bossbar 消失）均未真机验收。已做的仅是：1.21.11 字节码核对 `ClientPlayerEntity.tickMovement` 含 `Input.tick()V`（offset 158），`InputAccessor`/`ClientPlayerEntityMixin` 编译通过，mixin 配置为 `client`；raw 协议层验证；1.20.1-Fabric 真客户端证据不能替代 1.21.11 实机。**建议由 client-e2e 用 1.21.11 Loom runClient 复测。**
2. **跨加载器 1.21.11**：无 1.21.11 Forge/NeoForge 分支产物，未做三加载器互连；wire 字节未改且 raw Challenge/KICK 前缀与 1.21.1 实测/冻结向量一致，但 1.21.11 跨加载器互连标 UNVERIFIED。
3. **`pending_restore`/`safeSpawn`/`inventoryBackup`**：沿用前序 1.21.11 NBT/storage 适配（`NbtWriteView`/`NbtReadView`+`StackWithSlot.CODEC`），仅编译 + `RestoreCodecTest`/`DatabaseTest` 单测；**本轮未在 1.21.11 实服重跑 pending_restore E2E**，默认关闭；与 void 同开回退 lockdown 为策略单测，未实机组合。
4. **数据库后端**：实机仅 SQLite；H2 仅 `DatabaseTest` 烟测；MySQL/MariaDB/PostgreSQL 未连真实库。
5. **TrueUUID / 正版 / 在线模式**：未装真实 TrueUUID、未做 online-mode=true 实机；offline 服 raw 无签名命令路径（`ChatCommandSignedC2SPacket` 已编译/守卫；签名聊天未实机）。
6. **代理**：Bungee/Velocity/Geyser 未实现；非 NONE proxy 配置 fail-closed；loopback 下 IP 维度功能按设计禁用（日志 WARN 已观察）。
7. **raw 探针边界**：C2S 62 handler 由反射/源码策略核对，raw76 只注入代表集（spectate 单发/30 连发、abilities、query block/entity NBT、recipe、advancement、pong、steer boat、arm animation）；未逐个构造全部 50 个 deny 包；`AcknowledgeChunks`/`AcknowledgeReconfiguration`/`ClientTickEnd`/`PlayerLoaded` 为 allow-list，未做恶意载荷测试（纯连接/加载状态）。pre-void 集合 60 类，raw76 观测 0 overworld 泄漏；未穷举所有 S2C 包类型。
8. **元数据清除边界**：raw97 用 vanilla `/team` `/scoreboard` `/bossbar` 建立状态并验证 raw 有状态模型；BossBar 仅 `/bossbar`（CommandBossBar）viewer，不含第三方 mod 自定义 `ServerBossBar`/直接广播；Team/Scoreboard 清除逐项 try/catch 尽力而为；真实客户端对 team remove 后名牌/颜色、sidebar 清空、bossbar HUD 的渲染未实机；显式 lockdown 下主动清除为空操作（lockdown 回归通过）。
9. **stale-void 崩服强杀救援**：本轮未做 save-all + kill -9 实机；`refreshAnchor` 救援逻辑保留；raw69 第 3 次错密踢出后重连已是主世界锚点（无 stale rescue 路径）；`onDisconnect`/`onPreDisconnectRestore` 线程延后为本轮 1.21.11 新修，仅失败→重连日志验证。
10. **客户端 Input 细节**：1.21.11 `Input.playerInput` 公共字段清零 + `movementVector` 通过 `InputAccessor` 清零；`tickMovementInput` 之后是否还有别处读取旧 `playerInput`、或 `KeyboardInput.tick` 与 `Input.tick()` 调用顺序在真实客户端的表现，需要真客户端按住键验证（UNVERIFIED）。
11. **i18n**：仅 en_us 与 zh_cn 做 raw 实际文本/颜色/刷新验证；其余 8 语种由 167-key parity/占位符/样式模板单测验证，未逐语种真机/人工审校。
12. **已知日志/边界**：`No key layers in MapLike[{}]` 为空 layers flat 维度良性日志；最终日志有一次 vanilla `handleDisconnection() called twice`（无害）；玩家加入时 `GameJoin` 仍带维度名 `minecraft:overworld`（无坐标/世界数据；显式 lockdown 不隐藏 Tab/信息——旧模式可看地图）。
13. 未创建发布 tag；由 lead 决定。

---

## 8. 复现步骤（本地 scratch，均不入库）

```powershell
# 1) 构建（Gradle 需 JDK 25；编译 toolchain 21）
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.4.1'
$w='D:\Project\UniLogin-worktrees\1.21.11-Fabric'
& "$w\gradlew.bat" -p $w clean build --console=plain
# -> build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar, sha256 18fe5168… (21,801,944 B), 85 tests

# 2) 服务端（scratch）
$s='D:\Project\UniLogin-scratch\impl-12111-fabric\server'
# fabric-installer-2.0.1.jar server -dir $s -mcversion 1.21.11 -loader 0.20.1 -downloadMinecraft
# mods/ = UniLogin-1.0.0-1.21.11-Fabric.jar + fabric-api-0.141.7+1.21.11.jar
# server.properties: online-mode=false; server-port=25811; rcon.port=25812; rcon.password=unilogin-e2e;
#   level-type=minecraft\:flat; allow-flight=true; spawn-protection=0; pause-when-empty-seconds=0 (scratch only)
& 'C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe' -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui

# 3) raw 套件（Node 24；NODE_PATH 指向 minecraft-protocol 1.68.0 的 node_modules；脚本在 impl-12111-fabric\retro-client）
$env:NODE_PATH='D:\Project\UniLogin-scratch\impl-1211-fabric\client\node_modules'
cd 'D:\Project\UniLogin-scratch\impl-12111-fabric\retro-client'
node unilogin-e2e-1211.js --port 25811 --label final-raw-full --user TF121Full        # 23/23
node command-e2e-1211.js --port 25811 --label final-cmd-main --scenario main --user TF121Cmd  # 26/26
node raw69-1211.js --port 25811 --outDir ..\final\results --logDir ..\final\logs      # 28/28 (default void)
node raw69-zh-1211.js --port 25811 --outDir ..\final\results --logDir ..\final\logs   # 27/27
node raw73-1211.js --port 25811 --outDir ..\final\results --logDir ..\final\logs      # 16/16
node raw76-1211.js --port 25811 --outDir ..\final\results --logDir ..\final\logs      # 17/17
node raw81-1211.js --port 25811 --outDir ..\final\results --logDir ..\final\logs      # 16/16
node raw82-1211.js --port 25811 --outDir ..\final\results --logDir ..\final\logs      # 8/8
$env:TASK97_OUT='D:\Project\UniLogin-scratch\impl-12111-fabric\final\results'; $env:TASK97_LOG='D:\Project\UniLogin-scratch\impl-12111-fabric\final\logs'
node raw97-1211.js                                                                 # 10/10
# RCON: java -cp ..\rcon Rcon 127.0.0.1 25812 unilogin-e2e "unilogin reload"/"stop"
# 改 config → reload: chatReminderDisplay=chat → raw38-1211.js --expect chat (13/13)
#                    chatReminderIntervalSeconds=0 → raw-interval0-1211.js (4/4)
#                    authTimeoutSeconds=10 → command-e2e-1211-hello.js --scenario timeout (4/4), 恢复60
#                    fail3: command-e2e-1211-hello.js --scenario fail3 (8/8)
#                    isolationMode=lockdown → unilogin-e2e/command-e2e/raw69 (23/26/28) + client\raw-protect-12111.js (10/10)
# 测后恢复默认 void/title/10/60 并 reload
```

---

## 9. 证据清单（scratch，不入库）

- 构建：`impl-12111-fabric\logs\retro-build2.log`（最终 85-test jar）、`retro-build1.log`（中间 85-test）；测试 XML：`worktree\build\test-results\test\TEST-*.xml`。
- 服务端日志：`impl-12111-fabric\logs\retro-server2.log`（最终全套 + 停服）、`retro-server1.log`（前一轮，含 duplicate-restore 警告的对照）、`retro-server2.err`（空）。
- 默认配置快照：`impl-12111-fabric\final\config-default-retro.json`（void/title/10/60）。
- 最终结果：`impl-12111-fabric\results\`（`final-raw-full-…json`、`command-final-cmd-main-…json`、`command-final-timeout-…json`、`command-final-fail3-…json`、`final-lockdown-full-…json`、`command-final-lockdown-cmd-main-…json`）；`impl-12111-fabric\final\results\`（raw69/69-zh/73/76/81/82/97/38/0、lockdown raw69、raw-protect）；对应日志 `impl-12111-fabric\final\logs\` 及 `impl-12111-fabric\logs\client-final-*`。
- raw 脚本：`impl-12111-fabric\retro-client\*.js`（1.21.1 套件仅改 version/port + 上述 harness 字段适配）；`impl-12111-fabric\client\raw-protect-12111.js`；RCON `impl-12111-fabric\rcon\Rcon.class`。
- 数据库/审计检查：`impl-12111-fabric\final\dbcheck-final.py`、`i18ncount.py`、`countsets.py`、`sum-final2.py`。
- 服务端 scratch：`impl-12111-fabric\server`（`mods/`、`config/unilogin/unilogin.db`、`logs/unilogin-audit.log`、`world` 含 void 维度；已正常停服，端口 25811/25812 已释放）。
- 中间失败留档（不计通过，仅过程）：`results\retro-full-…`（初版 1.21.111 版本串错误）、`retro-client\raw73-…`（初版 harness onGround 8/16）、`raw97-…`（初版 harness team mode 7/10）、`logs\retro-server1.log`（初版 duplicate-restore 警告）；修复 harness/线程后结果见 §5。
