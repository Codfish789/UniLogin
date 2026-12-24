# UniLogin 1.21.11-Fabric — 验证记录（VERIFICATION）

> 本文只记录**实际执行**的命令、结果与证据；未执行/未通过/不可验证的项目在 §7 如实标注，不把构建成功、raw 客户端或旧版本结果当作 1.21.11 真客户端证明。
> 分支：`1.21.11-Fabric`（orphan，独立历史，无共同父提交；不与其他分支 merge/rebase）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件副本，SHA-256 与 main 一致）
> 体验增补规范：`main@d44da74 docs/UX_STANDARD.md`（副本 `docs/UX_STANDARD.md`，SHA-256 与 main 一致）
> 参考实现：`1.20.4-Fabric`（HEAD `63e3f63`，74 tests / 123 raw checks）与 `1.21.1-Fabric`（HEAD `9ec7743`）源码文件级适配；本分支为全新 orphan 历史
> 作者/提交者：`Codfish789 <codfish@codfish.top>`
> 交付物：`build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar`（唯一 Universal Jar）
> **最终候选 JAR：21,779,469 B，SHA-256 `00679fa8d77898c7c4ace7d5fdbf6857660c4528e48e412510248bea0a369827`**（2026-12-25 00:29 CST clean build；以下 §4 所有 E2E 均在**该字节**上执行）

---

## 1. 构建环境与工具链（真实版本，2026-12-25 实测）

| 项 | 值 |
| --- | --- |
| OS | Windows 11，工作树 `D:\Project\UniLogin-worktrees\1.21.11-Fabric` |
| Gradle | Wrapper **9.9.4**（`gradle/wrapper/gradle-wrapper.properties`；wrapper jar 入库） |
| 运行 Gradle 的 JVM | **JDK 25.0.4.1**（Loom 1.20.2 / Gradle 9.9.4 的 `org.gradle.plugin.api-version=9.9.0`、`jvm.version=25` 要求） |
| 编译 toolchain | **Java 21**（`java.toolchain.languageVersion=21`、`options.release=21`）→ class **major 65** |
| Fabric Loom | **1.20.2**（`fabric-loom` 插件；plugin marker 1.20.2 需 Gradle 9.9.0/JVM 25） |
| Minecraft | **1.21.11** |
| Yarn | **1.21.11+build.6**（v2；`maven.fabricmc.net` 上 stable 版本） |
| Fabric Loader | **0.20.1**（`meta.fabricmc.net` 当前最新 stable） |
| Fabric API | **0.141.7+1.21.11**（`fabric-networking-api-v1 5.1.6+6b6d71a53e`、`fabric-message-api-v1 6.1.12`、`fabric-events-interaction-v0 4.1.1`、`fabric-lifecycle-events-v1 2.6.15`、`fabric-command-api-v2 2.4.7` 等） |
| 生产服务端运行 JVM | **JDK 21.0.12.1**（`C:\Program Files\Java\jdk-21.0.12.1`；1.21.11 / Fabric API 要求 Java ≥21） |
| 代理 | `http://127.0.0.1:7897`（`~/.gradle/gradle.properties` 的 systemProp；installer 由 `HTTP(S)_PROXY` 环境变量使用） |
| 内嵌运行库（全部 **flat** 进主 jar 根） | sqlite-jdbc 3.46.1.3、mysql-connector-j 8.0.33、mariadb-java-client 3.3.3、postgresql 42.7.3、h2 2.2.224、HikariCP 5.1.0、bcrypt 0.10.2、bytes 1.5.0 |
| 不 shade | Minecraft、Fabric API、Fabric Loader 均不内嵌（JAR 内 `net/minecraft/*`=0、`net/fabricmc/*`=0、`com/mojang/*`=0 条目） |

### 1.1 1.21.11 真实 API 适配（相对 1.20.4/1.21.1 基线；均由编译器/服务端/raw 实测确认）

- **自定义载荷**：Fabric API 0.141.7（networking-api-v1 5.1.6）已无 `FabricPacket`/`PacketType`。`UniLoginPayload` 改为
  `record ... implements CustomPayload` + `CustomPayload.Id` + `PacketCodec<RegistryByteBuf, UniLoginPayload>`，
  在公共入口用 `PayloadTypeRegistry.playC2S()/playS2C().register(ID, CODEC)` 双向注册；收发用
  `ServerPlayNetworking.send(player, payload)` / `ClientPlayNetworking.send(payload)`、receiver 为新的 `(payload, context)` 回调。
  payload body 仍**逐字节**是 `[u8 messageType] || appFrame`，无长度前缀/额外封套（raw 实测见 §4）。
- **玩家/世界/服务端**：`ServerPlayerEntity.getWorld()`/`getServer()`/`getServerWorld()` 移除 → 统一 `getEntityWorld()`（`getServer()` 由 `getEntityWorld().getServer()` 取得）；
  `MinecraftServer.getRunDirectory()` 返回 `Path`；`ServerWorld.getSpawnPos()` → `getSpawnPoint().getPos()`；
  `ServerPlayerEntity.teleport(ServerWorld,x,y,z,Set<PositionFlag>,yaw,pitch,boolean resetCamera)` 多一个 `resetCamera` 参数（统一传 `true`，即 `setCameraEntity(this)`，在 void 返回/spectator 切换时确保镜头回到玩家）。
- **GameProfile**：authlib 7.0.61 中为 record → `getName()` → `name()`、`getId()` → `id()`。
- **NBT/背包恢复**：`PlayerInventory.writeNbt/readNbt`、`ItemStack.writeNbt/fromNbt` 移除 → 1.21.11 的
  `NbtWriteView.create(ErrorReporter.EMPTY, registryManager)` + `PlayerInventory.writeData(view.getListAppender("inventory", StackWithSlot.CODEC))`、
  `NbtReadView.create(...)` → `ReadView.getTypedListView("inventory", StackWithSlot.CODEC)` + `PlayerInventory.readData(...)` + `inventory.clear()`；
  cursor 使用 `ItemStack.CODEC`；`NbtList.getHeldType()` → `getType()`；`NbtCompound.contains(key, type)` → `contains(key)`；`NbtIo.write(NbtElement, DataOutput)`。
- **权限**：`hasPermissionLevel(int)` 移除 → `PermissionLevel.fromLevel(level)` + `new Permission.Level(...)` + `getPermissions().hasPermission(...)`（`/unilogin reload` 经 RCON 控制台权限执行成功；非 OP 拒绝路径 raw 命令 E2E 覆盖）。
- **网络包/事件**：`onDisconnected(Text)` → `onDisconnected(DisconnectionInfo)`；`PickFromInventoryC2SPacket` → `PickItemFromBlockC2SPacket` + `PickItemFromEntityC2SPacket`（两个 `onPickItemFrom*` 守卫）；
  新增 1.21.11 包守卫 `onChangeGameMode`、`onUpdatePlayerAbilities`、`onSpectatorTeleport`；`UseItemCallback` 返回值由 `TypedActionResult<ItemStack>` → `ActionResult`；
  `ClickEvent`/`HoverEvent` 为 sealed 接口 → `new ClickEvent.RunCommand(cmd)` / `new HoverEvent.ShowText(text)`。
- **客户端 GUI API**：`Screen.keyPressed(int,int,int)` → `Screen.keyPressed(KeyInput)`；`TextFieldWidget.setRenderTextProvider` 移除 → `addFormatter(Formatter)`；
  `PressableWidget.renderWidget` 为 final → 眼睛按钮改继承 `ClickableWidget`（实现 `onClick(Click,boolean)`、`renderWidget`、`appendClickableNarrations`、`keyPressed(KeyInput)`），仍自绘 20×20 眼睛/斜线；
  `ButtonWidget.builder(Text, PressAction)`、`ButtonWidget.Builder.dimensions(...)` 可用；`ClientPlayNetworkHandler` 的 `MinecraftClient.disconnect(Text)` 替代无参 `client.disconnect()`。
  `MinecraftClient.setScreen/doAttack/handleBlockBreaking/doItemUse` 与 `ClientPlayerInteractionManager` 8 个 mixin 目标方法均用 `javap` 确认为 1.21.11 Yarn 真实存在。
- **void 维度**：1.21.11 的 `dimension_type` schema 已改为 `attributes`（`minecraft:visual/*` 等）+ `timelines` + `skybox` 等（旧 `effects`/`natural`/`piglin_safe`/`fixed_time` 字段不再是该版本 schema）。
  `data/unilogin/dimension_type/void.json` 按 1.21.11 重写为合法 schema（`skybox:"end"`、`timelines:"#minecraft:in_end"`、`has_fixed_time:true`、`min_y:-64`、`height:384`、`logical_height:384`、`attributes.visual` 黑天空/黑雾），
  `dimension/void.json` 保留 `minecraft:flat` + `minecraft:the_void` + `layers: []`。服务端日志确认 `Found new data pack unilogin, loading it automatically`，
  RCON `execute in unilogin:void run time query gametime` → `The time is 1179`，存档维度列表中出现 `void`（`ThreadedAnvilChunkStorage (void)`），raw43 真进入该维度。
- 说明：`onServerStarting` 旧日志字符串 `Fabric 1.20.4` 已改为 `Fabric 1.21.11`；当前构建仅剩正常的 Loom/Mixin 启动日志。
- 1.21.11 服务端/客户端目标版本读取的协议号为 **774**（minecraft-data `1.21.11:774`）；本分支 `wire` 是 mod 自有 `unilogin:auth` 通道，不随原版协议号变化（Protocol Version 仍为 1）。

---

## 2. 实际执行的构建 / 测试命令与结果

| 命令 | 结果 |
| --- | --- |
| `JAVA_HOME=C:\Program Files\Java\jdk-25.0.4.1 cmd /c "cd /d <wt> && gradlew.bat clean build --console=plain"` | **BUILD SUCCESSFUL in 29s**（2026-12-25 00:29 CST，日志 `D:\Project\UniLogin-scratch\impl-12111-fabric\logs\build2.log`）；`clean`、`compileJava`、`processResources`、`jar`、`remapJar`、`test`、`build` 全通过 |
| 自动测试（由 `build` 执行；结果 XML `build/test-results/test/TEST-*.xml`） | **12 suites / 74 tests / 0 failures / 0 errors / 0 skipped** |
| 产物 | `build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar`，**21,779,469 B**，SHA-256 `00679fa8d77898c7c4ace7d5fdbf6857660c4528e48e412510248bea0a369827`（唯一 jar；`libs/` 无其他产物） |
| 字节码 | `javap -verbose`：`UniLoginFabric`、`LoginScreen` 均 `major version: 65`（Java 21），`minor 0` |
| JAR 形状 | 3719 entries；`net/minecraft/*`=**0**、`net/fabricmc/*`=**0**、`com/mojang/*`=**0**；含 `fabric.mod.json`（id `unilogin`、version `1.0.0`、`environment:"*"`、main+client entrypoints、2 个 mixin 配置、`depends fabricloader>=0.20.0 / minecraft ~1.21.11 / java>=21 / fabric-api`）、`unilogin.mixins.json`、`unilogin.client.mixins.json`、`META-INF/LICENSE-UniLogin`、10 语种 i18n/lang、`data/unilogin/{dimension,dimension_type}/void.json` |
| 内嵌库 | flat：`org/sqlite/*` 192 entries、`com/mysql/*` 1108、`org/mariadb/*` 335、`org/postgresql/*` 534、`org/h2/*` 1108、`com/zaxxer/*` 84、`at/favre/*` 87；`META-INF/jars/`=0（无嵌套 JiJ 依赖） |
| Mixin 重映射 | manifest `Fabric-Loom-Mixin-Remap-Type: static`，Loom 在 remapJar 阶段静态重映射 mixin 注解目标，**无需 refmap 文件**（jar 中无 `unilogin-refmap.json` 属该模式正常行为） |
| `Thread.sleep` / `LockSupport.park` 扫描（`src/main/java` 全部 `.java`） | **0 处**（超时/提醒均为 tick/异步池；DB 停服排空用带超时 wait/notify） |
| `docs/` 与 main 一致性 | `LICENSE`、`.gitattributes`、`docs/UX_STANDARD.md`、`docs/acceptance/FIRST_BATCH.md`、`docs/contracts/{API,CONTRACT,I18N_KEYS,PROTOCOL,RUNTIME,SCHEMA}.md`、`docs/contracts/protocol-vectors.json` SHA-256 与 main **全部 MATCH** |

`74 tests` 分套（全绿）：`ProtocolVectorsTest` 9、`SecurityKATTest` 6、`NonceLedgerTest` 5、`ConfigAndUtilTest` 10、`DatabaseTest` 11、`I18nAuditApiTest` 7、`ApiSignatureTest` 4、`ClientResetPolicyTest` 4、`ClientViewPolicyTest` 7、`ReminderStyleTest` 4、`IsolationPolicyTest` 4、`RestoreCodecTest` 3。

---

## 3. 真实 Dedicated Server 启动（Minecraft 1.21.11 + Fabric Loader 0.20.1 + Fabric API 0.141.7）

- scratch 服务端目录：`D:\Project\UniLogin-scratch\impl-12111-fabric\server`（不入库）。
- 安装：`fabric-installer-2.0.1.jar server -dir <server> -mcversion 1.21.11 -loader 0.20.1 -downloadMinecraft`（经代理 7897；Fabric API 使用 Gradle 缓存中的同一 `fabric-api-0.141.7+1.21.11.jar`，2,426,111 B，放入 `mods/`）。
- `mods/`：`UniLogin-1.0.0-1.21.11-Fabric.jar`（最终 SHA `00679fa8…`）+ `fabric-api-0.141.7+1.21.11.jar`；**无任何客户端 Mod**。
- `server.properties`：`online-mode=false`、`enforce-secure-profile=false`、`server-port=25811`、`rcon.port=25812`、`enable-rcon=true`、`level-type=minecraft\:flat`、`allow-flight=true`、`spawn-protection=0`、`view-distance=4`、`max-players=8`、`gamemode=survival`、`difficulty=peaceful`；`eula=true`。scratch 测试为 headless raw 连接把 `pause-when-empty-seconds` 设为 0（见 §4.4 说明）。
- 启动：`"C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe" -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui`；日志 `logs\server2.log`（§4 全部场景）与 `logs\server3.log`（raw-protect）。
- 启动日志关键行（`server2.log`，全新 world/DB，最终 JAR）：
  - `SpongePowered MIXIN Subsystem Version=0.8.7 ... Env=SERVER`；`- unilogin 1.0.0`、`- fabricloader 0.20.1`、`- java 21`、`- minecraft 1.21.11`
  - `[UniLogin] Fabric 1.21.11 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)`
  - `[UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)`
  - `Found new data pack unilogin, loading it automatically`
  - `[UniLogin] Fabric 1.21.11 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)`
  - `Done (0.606s)! For help, type "help"`；`RCON running on 127.0.0.1:25812`
  - **无** `MixinApplyError` / `ClassNotFound` / `NoClassDefFound` / 客户端类加载异常；两个服务端 mixin（`PlayerManagerMixin`、`ServerPlayNetworkHandlerMixin`）在专用服务端成功应用（移动取消/回拉、防顶号等实测生效）。
  - 唯一 `ERROR` 行是 `No key layers in MapLike[{}]`（空 layers flat 维度的已知良性日志；1.20.1/1.20.4/1.21.1 均相同，服务端不崩溃，维度正常生成）。
- 全新生成 `config/unilogin/config.json`（快照 `D:\Project\UniLogin-scratch\impl-12111-fabric\config-default.json`）默认值实测：
  `protocol.chatReminderIntervalSeconds=10`、`protocol.chatReminderDisplay="title"`、`protocol.isolationMode="lockdown"`、`protocol.authTimeoutSeconds=60`、`security.hash.bcryptCost=12`、`security.password.minLength=6 / maxLength=64`。
- RCON 验证空维度：`execute in unilogin:void run time query gametime` → `The time is 1179`；正常停服日志 `Stopping the server` → `ThreadedAnvilChunkStorage (void): All chunks are saved` → `All dimensions are saved`；RCON `stop` 后进程正常退出（exit 0），`server/config/unilogin/unilogin.db` 完成 WAL checkpoint（停服后仅 `unilogin.db`，无残留 `-wal`/`-shm`）。
- 日志中 loopback 地址按设计触发 `loopback or unconfirmed proxy address detected; IP-dimension features are disabled for such connections`（代理 fail-closed 的实测表现）。

---

## 4. 真实 Dedicated Server + raw 1.21.11 协议客户端 E2E（全部在最终 JAR `00679fa8…` 上）

### 4.1 工具与配置

- raw 客户端：Node **24.21.0** + `minecraft-protocol 1.68.0` + `minecraft-data` 的 **`1.21.11`: protocol 774**（`auth:'offline'` 真实 TCP 登录：handshake → login → configuration → play；configuration 阶段应答 `ping`→`pong`）；脚本由 1.20.4 的 raw 套件**仅改 `version:'1.20.4'`→`'1.21.11'` 与端口**（位于 `D:\Project\UniLogin-scratch\impl-12111-fabric\client\*1204.js`），另有自写 `raw-protect-12111.js`（见 §4.4）。
- RCON：scratch `Rcon.java`（Source RCON 本地控制台）用于读玩家位置/方块真值、`unilogin reload`、`stop`。
- 每个场景使用一次性测试账号/密码（仅本地 scratch）；结果 JSON 在 `...\impl-12111-fabric\results\`，客户端日志在 `...\logs\client-*.log`，服务端日志 `logs\server2.log`/`server3.log`。
- 场景间通过修改 scratch `server/config/unilogin/config.json` + RCON `unilogin reload` 切换 `chatReminderDisplay` / `chatReminderIntervalSeconds` / `isolationMode` / `authTimeoutSeconds`；**测后恢复默认**（当前 config：`10` / `title` / `lockdown` / `60`）。

### 4.2 结果总表（最终 JAR，2026-12-25 00:30–00:42 CST）

| # | 场景 / 配置 | 结果 | 证据文件（`results\`） |
| --- | --- | --- | --- |
| 4.2.1 | **raw full**（默认配置；Challenge→ClientHello→ModeState/OpenGui→ModeSwitch CHAT→LOGIN unknown→REGISTER→LOGIN→错密+ROT→正确 LOGIN） | **23/23 PASS** | `raw-full-final-2026-12-24T16-30-39-993Z.json` |
| 4.2.2 | **chat command main**（无 ClientHello 的原版路径；40 tick 宽限后单条短 guide、未认证命令白名单/非命令拦截、`/register`、`/login`、`/logout`、`/changepassword`、禁用 `/unregister`、已认证拒绝重复、`/unilogin help`、非 OP 拒绝、占位符无残留） | **26/26 PASS** | `command-cmd-main-final-main-2026-12-24T16-31-03-996Z.json` |
| 4.2.3 | **raw40 常驻彩色 title**（默认 `title`/10s；`[ Register ]` 多色渐变+加粗方括号、副标题多色+金色加粗倒计时每秒递减、24s 不消失/只发 1 次 fade、`/register`→绿字+ClearTitle、`/logout`→单条+常驻 `[ Login ]`、`/login`→清 title） | **24/24 PASS** | `raw40-result-2026-12-24T16-31-27-902Z.json`、`raw40-...log` |
| 4.2.4 | **raw38 chat 模式**（`chatReminderDisplay="chat"`；无 title；每 ~10s 单行短提醒含 `(Ns)`；初始 guide 仅 1 条；注册后停止；`/logout` 单条 + 10s `/login` 短提醒） | **13/13 PASS** | `raw38-chat-result-2026-12-24T16-32-21-756Z.json`、`.log` |
| 4.2.5 | **raw0 interval=0**（`display=title`+`chatReminderIntervalSeconds=0`；仅初始 1 条 guide；无 title/subtitle、无周期 chat） | **3/3 PASS** | `raw0-result-2026-12-24T16-33-26-569Z.json`、`.log` |
| 4.2.6 | **raw43 void 隔离**（`isolationMode="void"`；进 `unilogin:void`+SPECTATOR、UUID 网格点 y=100、常驻 `[ Register ]`/每秒倒计时、`/register` 回主世界原位置/原 gamemode/绿字/清 title、`/logout` 进 void+单条+常驻 `[ Login ]`、`/login` 回原位、`/logout` 后突断→重连先回主世界安全点再进 void→登录回原位） | **22/22 PASS** | `raw43-result-2026-12-24T16-33-52-864Z.json`、`.log` |
| 4.2.7 | **fail3 三次错密踢出**（带 ClientHello；第 1/2 次回 `Incorrect password.`+新 Challenge；第 3 次 `S2C_KICK(25)`+原版 `Too many failed password attempts. Connection closed.`） | **8/8 PASS** | `command-cmd-fail3-final-fail3-2026-12-24T16-34-27-591Z.json` |
| 4.2.8 | **auth timeout 踢出**（`authTimeoutSeconds=10` 临时配置，测后恢复 60；约 9.9s 后 `S2C_KICK(26)` + `Login timed out (10s). Please reconnect and log in.`） | **4/4 PASS** | `command-cmd-timeout-final-timeout-2026-12-24T16-34-45-355Z.json` |
| 4.2.9 | **raw server-side protection（默认 lockdown）**（自写 raw 探针 + RCON 真值，见 §4.4） | **10/10 PASS** | `raw-protect-raw-protect-2026-12-24T16-41-54-949Z.json`、`.log` |

**合计：8 个协议/UX/命令场景 123/123 + raw 保护探针 10/10 = 133 项 PASS / 0 FAIL**（另有 00:38/00:40 两次失败的 raw-protect 准备性运行，是 headless 探针未应答 1.21.x configuration `ping` 且服务器空置暂停所致；已在探针中修复/禁用空置暂停后重跑 10/10，**不计入通过**，失败 JSON 保留在 results 中）。

### 4.3 线缆字节实测（1.21.11，与冻结向量/1.20.4/1.21.1 一致）

- Challenge：`wireLen=370`、`appLen=369`、`wireHex` 前缀 `01 55 4c 47 4e 00 01 01`（`type=0x01` + `"ULGN"` + ver `0x0001` + type），nonce 16B，RSA 公钥 SPKI 294B；TTL 30s、auth timeout 60s、attempts=3、密码 6..64、默认 UI `1`（GUI）、title `UniLogin`。
- ClientHello：`wireLen=21`，前缀 `11 55 4c 47 4e 00 01 11`（`0x11` + appFrame）。ModeState：`wireLen=13`，如 `02 55 4c 47 4e 00 01 02 02 00 01 00 3c`。
- AuthSubmit：`wireLen=351`（随用户名/密码长度变化；`= 288 + ciphertextLen`；RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM 128-bit tag/AAD `unilogin:auth:v1`）。
- AuthResult（成功）：`wireLen=33`，`04 55 4c 47 4e 00 01 04 01 <requestId 8B> 00 00 ff ... 01`（action=1、code=0、remaining=0xFF、authMethod=1）。
- AuthResult（错密）：`code=1 (ERR_INVALID_PASSWORD)`、`remainingAttempts=2`、`retryAfterMs≈543–750` + 紧随的新 Challenge（新 nonce）。
- KICK(25)：`05554c474e00010500190000000000000000`；KICK(26)：`05554c474e000105001a0000000000000000`（与 1.20.4/1.21.1 实测及 `protocol-vectors.json` 相同）。
- context：在 `asOrderedText()` 中使用默认 `OrderedText` 渲染；chat title 颜色为 `aqua/gray/dark_gray/gold`、金色秒数 `bold=true`。

### 4.4 raw server-side 保护探针（10/10 PASS；默认 `lockdown`）

脚本 `D:\Project\UniLogin-scratch\impl-12111-fabric\client\raw-protect-12111.js`（真实 1.21.11 raw 连接，无客户端 Mod；RCON 读服务端真值；一次性账号 `T21Prot514949`，锚点 `(5.5,-60.0,6.5)`，地面草方块 `(5,-61,6)`）：

1. `login_play_state`：进入 play；40 tick 宽限后只收到 1 条注册短 guide `[UniLogin] Not registered. Use /register <password> <confirm>`。
2. `rcon_anchor_position` / `ground_block_present_before`：RCON `data get entity <user> Pos` = `[5.5, -60.0, 6.5]`；`execute if block 5 -61 6 minecraft:grass_block run time query gametime` 返回 `The time is ...`（真值）。
3. `unauth_move_corrected_to_anchor`：未认证发送 `position` 到 `(35.5,-40,36.5)`；服务端**取消移动包并回发 `position` 修正包到锚点**（捕获到修正包）。
4. `unauth_move_server_position_unchanged`：随后 RCON `Pos` 仍 ≈ 锚点（<0.05 格）。
5. `unauth_block_dig_resynced`：未认证发送 `block_dig(status=START_DESTROY_BLOCK, loc=5,-61,6)`；服务端取消并向该客户端发送该位置的 `block_change`（服务端 resync，防 ghost 坑）。
6. `unauth_block_dig_world_unchanged`：RCON 条件查询草方块**仍存在**（世界真值未变）。
7. `unauth_block_dig_position_unchanged`：玩家位置仍为锚点。
8. `register_command_success_chat`：`/register` 命令成功，聊天返回 `[UniLogin] Registration successful. You are now logged in.`。
9. `post_auth_movement_accepted`：认证后发送 `position` 到锚点 +2 格；RCON `Pos` 更新到新位置（服务端已解锁移动）。
- 说明：该探针只验证**服务端强制拦截/回拉/resync/解锁**（免客户端 Mod 路径）。**客户端本地预测封锁（`MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin`）、真实客户端 ghost 视觉、认证后真实挖掘时序**不在本探针范围；真实客户端未运行（§7）→ UNVERIFIED。
- 说明：第 1 次 raw-protect（00:38）与第 2 次（00:40）失败于 headless 客户端未应答 configuration `ping` 且 1.21.11 服务器已因空置 60s 暂停；`pause-when-empty-seconds=0` 仅写入 scratch 服务端属性并重启后重跑通过（**产品代码/默认配置未改**；`server.properties` 不属于仓库）。raw-protect 的 10 项通过结果对应 `server3.log`。

### 4.5 数据库 / 审计 / 日志脱敏实测

- `server/config/unilogin/unilogin.db`（停服后）：表 `unilogin_accounts`、`unilogin_ip_bans`、`unilogin_pending_restore`、`unilogin_meta`、`sqlite_sequence`；`unilogin_meta.schema_version=1`；accounts 7 行（全部一次性测试账号，OFFLINE，uuid NULL）；**7/7** `password_hash` 长度 80、前缀 `$unilogin$bcrypt-sha256$12$`；`ip_bans=0`；`pending_restore=0`。
- `server/logs/unilogin-audit.log`：23 行 JSONL；事件 `ADMIN_CMD` 7、`LOGOUT` 8、`PASSWORD_CHANGE` 1、`REGISTER` 7；无密码/哈希/盐/密钥泄漏（sensitive hits=0）。
- 对 `server/logs/*.log` 与 scratch `server*.log` 全文扫描测试密码字面量（`E2ePass!2345`、`WrongPass!2345`、`T43Pass!2345`、`T40Pass!2345`、`T21Protect!2345`）与哈希前缀 `$unilogin$bcrypt-sha256$12$`：**0 命中**。
- RCON `unilogin reload` 实测可用（返回 `Configuration and language files reloaded.`）；`server3.log` 停服 `exit 0`。

---

## 5. 实现功能对照（任务书 / 冻结契约 / UX 标准）

- **构建/交付**：唯一 `UniLogin-1.0.0-1.21.11-Fabric.jar`、Java 21/major 65、Universal（client entrypoint + client mixin 仅客户端；dedicated server 实测不加载客户端类）；不 shade MC/Fabric API/Loader；flat 依赖；wrapper 入库；`LICENSE`/`CONTRACT.md`/`README.md`/`docs/{contracts,acceptance,UX_STANDARD.md,VERIFICATION.md}`/.gitignore/.gitattributes 齐全。
- **安全核心（继承 1.20.4/1.21.1 经 KAT 的实现）**：75 字符白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`、6–64 不 trim；BCrypt-SHA256 cost 12 `$unilogin$bcrypt-sha256$12$`；RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM 一次性 nonce/原子消费/防重放；单在途锁/750ms 冷却/有界线程池；注册/登录/改密/登出/注销；账号临时封禁(默认开 5 次/10 分/15 分)、IP 封禁(默认关)、单 IP 注册、IP 会话(默认关)、代理 fail-closed；SQLite WAL+只读池+写串行队列+停服排空+Fail-Closed；MySQL/MariaDB/PostgreSQL/H2；管理命令/别名/OP4+权限谓词；独立审计 JSONL+日志脱敏；10 语种（166 键 parity）；API 1.0.0/事件/SPI；TrueUUID 保守（默认 UNKNOWN 需密码，SPI 反射）；online-mode/LAN 默认休眠。
- **UX 标准**：AuthMe GUI（Register/Login 标题、无 UniLogin/First-time、每密码框独立 20×20 眼睛图标按钮、Time/Attempts 在输入框下、真实 `authDeadline` 倒计时与 `remainingAttempts` 3→2→1→踢、854×480 自适应、Esc 不可关、第三方弹窗抑制、绿色成功行）；短 guide（未注册只 `/register`）、单条 logout、`/login gui`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title|chat`（默认 title：常驻渐变彩色 `[ Register ]`/`[ Login ]` + 多色副标题每秒倒计时，认证/GUI/切 chat/断开/0 清除；chat：10s 单行短提醒；0 仅 guide）；客户端本地封锁 + 服务端 cancel + BlockUpdate/inventory resync；`isolationMode=lockdown`（默认）/`void`（1.21.11 `dimension_type` 新 schema；spectator、UUID 网格 y=100、返回锚点/gamemode、logout 重进、认证回原位、超时/踢出/断开前回传、stale-void 重连救回、void 标题/聊天正常；与 safeSpawn/inventoryBackup 同开回退 lockdown WARN）。
- **1.21.11 实测覆盖**：§3 专用服务端启动；§4 raw 协议/命令/title/chat/0/void/fail3/timeout/protection 133 项；§4.5 DB/审计/脱敏；§2 74 单测。
- **测试所证**：`ProtocolVectorsTest`（16 向量逐字节 appFrame/wire，RSA/AES/GCM/AAD KAT，负向）、`SecurityKATTest`（BCrypt-SHA256 KAT/策略）、`NonceLedgerTest`、`DatabaseTest`（SQLite 四表/WAL/并发/恢复状态机/pending_restore 语义/H2 驱动烟测）、`I18nAuditApiTest`、`ApiSignatureTest`、`ClientResetPolicyTest`、`ClientViewPolicyTest`、`ReminderStyleTest`、`IsolationPolicyTest`、`RestoreCodecTest`。

---

## 6. 与冻结契约 / UX 标准的偏差

- **主契约无偏离**：Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0；`wire` 字节、表结构、API 签名不变；`docs/contracts/` 与 main 逐字节一致。
- **按 `docs/UX_STANDARD.md` 的增补**：`config.json → protocol` 新增 `isolationMode`（默认 `lockdown`）、`chatReminderIntervalSeconds`（默认 10）、`chatReminderDisplay`（默认 `title`）；10 语种各新增 4 个 title/subtitle 提醒 key（每语种 166 键）；新增 `data/unilogin/dimension/{void.json}` 与 `dimension_type/void.json`；`void` 维度类型按 **1.21.11** 新 schema（`attributes`/`timelines`/`skybox`/`has_fixed_time`）重写，非旧版字段直搬。
- **工具链偏差（版本要求所致）**：Gradle 9.9.4 + Loom 1.20.2 运行在 JDK 25；编译目标与运行时为 Java 21（major 65）；Yarn `1.21.11+build.6`、Loader 0.20.1、Fabric API 0.141.7+1.21.11。
- **未改契约/任务书**：未修改 main、其他 worktree、契约或任务书；未创建发布 tag（由 lead 决定）。

---

## 7. 未验证项、限制与风险（如实）

1. **真实 Minecraft 1.21.11 客户端：UNVERIFIED。** 未运行 Loom `runClient` 真实客户端，未取得 GUI 截图/输入证据。因此以下仅经**编译 + 纯 Java 策略单测 + 针对 1.21.11 的 API 目标检查（javap）+ raw 协议层**验证，**不是真客户端通过**：GUI 标题/眼睛按钮/输入掩码/Time 与 Attempts 显示/854×480 布局/Esc/弹窗抑制、title 常驻彩色渐变与副标题的屏幕视觉、chat 模式视觉、客户端本地 ghost 封锁（两个 client mixin 在 1.21.11 的运行时应用）、void 画面 `17³ nonAir=0/entityCount=1` 及截图。raw40/raw38/raw43 已从协议组件/NBT 层验证颜色、文案、倒计时与维度/位置/游戏模式切换，但不能替代画面验收。
2. **跨加载器互通**：本机无 1.21.11 Forge/NeoForge 分支产物；未做 1.21.11 三加载器互连实测。线上载荷字节按冻结 `PROTOCOL.md` 构造并与 1.20.4/1.21.1 实测/向量一致（raw 已过），但 1.21.11 跨加载器互连标 **UNVERIFIED**。
3. **`pending_restore` / `safeSpawn` / `inventoryBackup`**：为 1.21.11 重写了背包 NBT 序列化（`NbtWriteView`/`NbtReadView` + `StackWithSlot.CODEC`）；编译通过，`RestoreCodecTest` / `DatabaseTest` 通过，但**未在 1.21.11 真实服务端重跑 pending_restore E2E**，运行时组合与恢复流程未实测；默认关闭。与 `void` 同开回退 `lockdown` 仅策略单测，未实机。**不要视为已验收**。
4. **数据库后端**：实机仅 SQLite（§4.5）；H2 仅 `DatabaseTest` 单测烟测；MySQL/MariaDB/PostgreSQL 只做代码路径/驱动打包，未连接真实数据库。连接池保活等高级参数未实机。
5. **TrueUUID / 正版 / 在线模式**：未安装真实 TrueUUID 模组，未做 premium/online-mode=true 实机；仅 SPI/反射相关单测。`PREMIUM_AUTO_PASS` 在 offline-mode 不生效。聊天签名（`ServerMessageEvents.ALLOW_CHAT_MESSAGE`）的签名消息路径未用真实在线客户端实测。
6. **代理 / IP 维度**：BungeeCord/Velocity/Geyser 转发未实现；非 NONE 的 proxy 配置 fail-closed；loopback 下 IP 维度功能按设计禁用（日志 WARN 已观察）。
7. **权限正路径**：OP4/权限谓词的管理员正路径（玩家而非控制台）未在 1.21.11 实机；控制台 RCON `/unilogin reload` 成功、非 OP 拒绝路径已实测。`/unilogin info` 等管理子命令的完整正路径未逐项实机。
8. **10 语种渲染**：仅默认 `en_us` 在 raw 场景中渲染；其余 9 语种通过 key parity/JSON/回退单测验证，未逐语种真机显示。
9. **真实网络/长时间运行/压力**：未做长期挂机、DDoS/极限并发、多玩家同服压力；`DatabaseTest` 有 8 线程并发注册/5×5 并发失败计数等单元级并发测试。
10. **已知良性日志**：`No key layers in MapLike[{}]` 为空 layers flat 维度的启动日志，不是功能失败。
11. **1.21.11 空置暂停**：原版 `pause-when-empty-seconds` 在服务器空置 60s 后暂停；headless raw 探针在暂停状态下登录握手停住（见 §4.2 脚注），scratch 通过设 0 规避。真实客户端不受此测试路径影响/未验证；产品默认不修改服务器属性。
12. 未创建发布 tag；最终打标/发布由 lead 负责。

---

## 8. 复现步骤（scratch，均不入库）

```powershell
# 1) 构建（Gradle 需 JDK 25；编译 toolchain 21）
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.4.1'
$w='D:\Project\UniLogin-worktrees\1.21.11-Fabric'
& "$w\gradlew.bat" -p $w clean build --console=plain
# -> build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar, sha256 00679fa8… (21,779,469 B)

# 2) 服务端（scratch）
$s='D:\Project\UniLogin-scratch\impl-12111-fabric\server'
# fabric-installer-2.0.1.jar server -dir $s -mcversion 1.21.11 -loader 0.20.1 -downloadMinecraft
# mods/ = UniLogin-1.0.0-1.21.11-Fabric.jar + fabric-api-0.141.7+1.21.11.jar
# server.properties: online-mode=false; enforce-secure-profile=false; server-port=25811; rcon.port=25812;
#   rcon.password=unilogin-e2e; enable-rcon=true; level-type=minecraft\:flat; allow-flight=true; spawn-protection=0; /eula true
& 'C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe' -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui

# 3) raw E2E（Node 24；NODE_PATH 指向 minecraft-protocol 1.68.0 的 node_modules）
$env:NODE_PATH='D:\Project\UniLogin-scratch\impl-1211-fabric\client\node_modules'
cd 'D:\Project\UniLogin-scratch\impl-12111-fabric\client'
node unilogin-e2e-1204.js --port 25811 --label raw-full-final --user T21FullF        # 23/23
node command-e2e-1204.js --port 25811 --label cmd-main-final --scenario main --user T21CmdF  # 26/26
node raw40-1204.js --port 25811 --outDir ..\results --logDir ..\results            # 24/24 (default title/10s)
#   改 config: chatReminderDisplay="chat"; RCON `unilogin reload`
node raw38-1204.js --port 25811 --label raw38-chat-final --expect chat --outDir ..\results --logDir ..\results  # 13/13
#   改 config: chatReminderDisplay="title"; chatReminderIntervalSeconds=0; reload
node raw-interval0-1204.js --port 25811 --label raw0-final --outDir ..\results --logDir ..\results  # 3/3
#   改 config: 10/title; isolationMode="void"; reload
node raw43-1204.js --port 25811 --label raw43-void-final --outDir ..\results --logDir ..\results   # 22/22
#   改 config: isolationMode="lockdown"; authTimeoutSeconds=60; reload
node command-e2e-1204-hello.js --port 25811 --label cmd-fail3-final --scenario fail3 --user T21FailF   # 8/8
#   改 config: authTimeoutSeconds=10; reload; 测后恢复 60 + reload
node command-e2e-1204-hello.js --port 25811 --label cmd-timeout-final --scenario timeout --user T21TimeF # 4/4
node raw-protect-12111.js --port 25811 --label raw-protect                            # 10/10
# RCON: java -cp ..\rcon Rcon 127.0.0.1 25812 unilogin-e2e "unilogin reload" / "stop"
```

---

## 9. 证据清单（scratch，不入库）

- 构建：`D:\Project\UniLogin-scratch\impl-12111-fabric\logs\build2.log`；测试 XML：`D:\Project\UniLogin-worktrees\1.21.11-Fabric\build\test-results\test\TEST-*.xml`。
- 服务端日志：`impl-12111-fabric\logs\server2.log`（最终 JAR 全套场景 + 停服）、`server3.log`（raw-protect）、`server1.log`（首启/旧字节探索）；`server3.err`（空）。
- 默认配置快照：`impl-12111-fabric\config-default.json`（10/title/lockdown/60）。
- 结果 JSON + 日志：`impl-12111-fabric\results\`（§4.2 表列出的 9 个最终结果 + 对应 log；以及 2 个失败探针 JSON 留档）。
- raw 脚本：`impl-12111-fabric\client\{unilogin-e2e,command-e2e,command-e2e-hello,raw40,raw38,raw-interval0,raw43}-1204.js`（仅版本/端口改为 1.21.11/25811）、`raw-protect-12111.js`；RCON：`impl-12111-fabric\rcon\Rcon.class`（源 `impl-1211-fabric\Rcon.java`）。
- 数据库/审计检查脚本：`impl-12111-fabric\dbcheck.py`；结果见 §4.5。
- 服务端 scratch：`impl-12111-fabric\server`（`mods/`、`config/unilogin/unilogin.db`、`logs/unilogin-audit.log`、`world` 含 `void` 维度；已正常停服、端口 25811/25812 已释放）。
