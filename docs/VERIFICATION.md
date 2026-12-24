# UniLogin 1.20.4-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过的项在 §7 如实标注，不把构建成功、raw 客户端或 1.20.1/1.21.1 的真实客户端结果当作 1.20.4 真实客户端证明。
>
> 分支：`1.20.4-Fabric`（orphan，独立历史，无共同父提交；不与其他分支 merge/rebase）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件副本，SHA-256 与 main 逐一比对一致）
> 体验增补规范：`main@d44da74 docs/UX_STANDARD.md`（Post-Preview Delta；副本 `docs/UX_STANDARD.md`；不改变 Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0，新增配置/界面/隔离行为以其为准）
> 参考实现：`1.21.1-Fabric`（HEAD `9ec7743`，代码 `58c21be`）与 `1.20.1-Fabric`（HEAD `21e64c2`）源码文件级适配；本分支为全新 orphan 历史
> 作者/提交者：`Codfish789 <codfish@codfish.top>`
> 产物：`build/libs/UniLogin-1.0.0-1.20.4-Fabric.jar`（唯一 Universal Jar，Java 17 / class major 61）
> 初始基线提交：`8a5fb26`（后续 docs/验证提交见 `git log`）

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
| 代理 | `http://127.0.0.1:7897`（`~/.gradle/gradle.properties` 的 systemProp；Fabric installer 以 `-Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7897` 运行） |

### 1.20.4 迁移要点（相对 1.21.1-Fabric 基线，按 1.20.4 真实 API）

- **自定义载荷 API**：Fabric API `0.97.3+1.20.4` 的 `fabric-networking-api-v1 3.1.9` **没有** `PayloadTypeRegistry` / `CustomPayload.Id` / `PacketCodec` / `RegistryByteBuf`（这些是 1.20.5+/1.21 的 API；1.20.4 原版 `CustomPayload` 仍是 `void write(PacketByteBuf)` + `Identifier id()`）。本分支改用 1.20.4 实际提供的 **`FabricPacket` + `PacketType`**：
  - `UniLoginPayload implements FabricPacket`：`PacketType.create(CHANNEL, UniLoginPayload::read)`、`write(PacketByteBuf)` 直接 `writeBytes(data)`、`getType()`；
  - `ServerPlayNetworking.registerGlobalReceiver(UniLoginPayload.TYPE, (payload, player, responseSender) -> …)` / `ServerPlayNetworking.send(player, new UniLoginPayload(wire))`；
  - `ClientPlayNetworking.registerGlobalReceiver(UniLoginPayload.TYPE, (payload, player, responseSender) -> …)` / `ClientPlayNetworking.send(new UniLoginPayload(wire))`。
  - **payload body 即 wire** = `[discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields)`，无长度前缀、无额外 wrapper；`unilogin:auth` 是原版自定义载荷包的 channel。线上实测 Challenge wireLen=370、前缀 `01554c474e000101`，与契约向量/1.21.1 实测同型（§5）。
  - 超过 4096 字节的入站帧在 codec 内 `skipBytes` 并标记 oversized，交由服务端按协议违规处理（不分片、不无界分配）。
- **Mixin / 事件签名**：`ServerPlayNetworkHandler.onDisconnected(Text reason)`（1.20.4 尚无 `DisconnectionInfo`）；1.20.4 无 `ChatCommandSignedC2SPacket`，斜杠命令只走 `onCommandExecution(CommandExecutionC2SPacket)`（包内已含 `ArgumentSignatureDataMap`），故仅拦截 `onCommandExecution` 白名单；`onClientOptions(ClientOptionsC2SPacket)` + `packet.options().language()` 与 1.21.1 相同；`PlayerManager.onPlayerConnect(ClientConnection, ServerPlayerEntity, ConnectedClientData)` 3 参描述符编译通过；`ClickableWidget.renderWidget`（`LoginScreen` 眼睛按钮）编译通过；客户端 `MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin` 目标方法用 Yarn 1.20.4 映射编译通过。
- **NBT / 物品**：`ItemStack.writeNbt(new NbtCompound())`、`ItemStack.fromNbt(NbtCompound)`（1.20.4 不是 1.21 的 `encode`/`fromNbt(registry, tag)`）；`MinecraftServer.getRunDirectory()` 在 1.20.4 返回 `File`（`.toPath()`）。
- **数据维度**：`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`（flat + `minecraft:the_void` + `layers: []`）在 1.20.4 **自动加载**（日志 `Found new data pack unilogin, loading it automatically`；RCON `execute in unilogin:void run time query gametime` → `The time is 13427`；raw 实测进入 `unilogin:void`，§5.6）。启动时 `No key layers in MapLike[{}]` 是该空层 flat 维度的既有良性日志（1.21.1 同样存在），服务端不崩溃。
- **其余**：`Identifier.of(...)`、`ClientOptionsC2SPacket`、`ServerMessageEvents.ALLOW_CHAT_MESSAGE`、Title/Subtitle/ClearTitle/Fade 包、`BlockUpdateS2CPacket`、`PlayerActionC2SPacket`、`RespawnS2CPacket` 等 1.21.1 代码在 1.20.4 编译通过（仅本文件所列差异需改）。
- **客户端入口**：`fabric.mod.json` 的 `client` entrypoint 与 `unilogin.client.mixins.json` 仅客户端加载；dedicated server 启动日志无客户端类加载异常（§4）。通用 `unilogin.mixins.json` 只含 server 保护 mixin；`unilogin.client.mixins.json` 为 `environment: client`。

## 2. 实际执行的命令与结果

| 命令 | 结果 |
| --- | --- |
| `.\gradlew.bat clean build`（`JAVA_HOME=C:\Program Files\Java\jdk-17.0.20.1`，`--console=plain`） | **BUILD SUCCESSFUL**（2026-12-24 10:28 CST，日志 `D:\Project\UniLogin-scratch\1204f-build1.log`）；`compileJava`、`processResources`、`jar`、`remapJar`、`test` 全通过；**74 tests / 12 suites / 0 failures / 0 errors / 0 skipped** |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.4-Fabric.jar`，**21,780,465 bytes**，sha256 `cff6f0d92e9c3c39cbefb00545dbcf1e0ee996db7d71607b33b0131fa38f0aff`（构建输出不入库） |
| 字节码 | `javap -verbose`：`UniLoginFabric` minor 0 / major **61**（Java 17）；`LoginScreen` major 61；全部类由 `options.release=17` 编译 |
| JAR 形状 | 3721 entries；`fabric.mod.json`（id `unilogin`、version `1.0.0`、`environment "*"`、depends fabricloader>=0.16.0 / minecraft ~1.20.4 / java >=17 / fabric-api、main+client entrypoints、2 个 mixin 配置 + `UniLogin-1.0.0-1.20.4-Fabric-refmap.json`）；**无 `net/minecraft/*`、无 `net/fabricmc/*`、无 `com/mojang/*`**；内嵌 sqlite-jdbc 等 flat 在 jar 根（`org/sqlite/*` 187 entries）；`META-INF/LICENSE-UniLogin`；`assets/unilogin/{i18n,lang}/*.json` 各 10 语种；`data/unilogin/{dimension,dimension_type}/void.json` |
| 测试结果 XML（`build/test-results/test/TEST-*.xml`） | `ProtocolVectorsTest` 9、`SecurityKATTest` 6、`NonceLedgerTest` 5、`ConfigAndUtilTest` 10、`DatabaseTest` 11、`I18nAuditApiTest` 7、`ApiSignatureTest` 4、`ClientResetPolicyTest` 4、`ClientViewPolicyTest` 7、`ReminderStyleTest` 4、`IsolationPolicyTest` 4、`RestoreCodecTest` 3 → **74** |
| `Thread.sleep` / `LockSupport.park` 扫描（`src/main/java` 全部 `.java`） | **0 处**（异步/超时/提醒全由 tick/线程池驱动；`Database.shutdown` 用带超时 wait/notify 排空） |
| i18n 键 parity（Node 校验 `assets/unilogin/i18n/*.json`） | 10 语种、每语种 **166** 键、key 集合完全一致；含 4 个 title/subtitle 提醒 key + 2 个 chat reminder key |
| 契约/UX 副本与 main 比对 | `docs/contracts/{API,CONTRACT,I18N_KEYS,PROTOCOL,RUNTIME,SCHEMA}.md`、`protocol-vectors.json`、`docs/UX_STANDARD.md`、`docs/acceptance/FIRST_BATCH.md` SHA-256 与 main 全部 **MATCH** |
| `git` 状态 | orphan 分支（无共同历史）；`origin/1.20.4-Fabric` 已推送；工作区干净；`build/`、`.gradle/`、`run/`、`logs/`、`*.db` 等由 `.gitignore` 排除；无凭据/日志/数据库入库 |

## 3. 自动化测试覆盖（真实断言，继承自 1.21.1-Fabric 基线且 1.20.4 全过）

| 测试类 | 覆盖 |
| --- | --- |
| `core.protocol.ProtocolVectorsTest` (9) | 读取 `docs/contracts/protocol-vectors.json`：16 条 wire 向量逐字节往返（`appFrameHex`/`wireHex`，Challenge 389/390、AuthResult 多组、Kick、Error、ClientHello、ModeSwitch、AuthSubmit 354/355）；AuthSubmit KAT（RSA-OAEP-SHA-256 + 显式 MGF1-SHA-256 + AES-128-GCM + AAD）；RSA KAT（默认 MGF1-SHA1 必须失败）；篡改/重放/负向向量；未知判别/版本不符/截断/尾随/坏枚举/超长；RSA 1024 拒绝、294B SPKI |
| `core.security.SecurityKATTest` (6) | BCrypt-SHA256 KAT（`TestPass_123!@#` 规范存储串 80 字符）、cost 自读取/自动升级边界、错误/大小写/空格（不 trim）/空/NULL → MISMATCH/CORRUPT Fail-Closed；75 字符白名单策略；密码字符集/长度/弱口令/用户名相等；策略只用于设置新密码（LOGIN 只验哈希） |
| `core.protocol.NonceLedgerTest` (5) | 一次性消费/重放（REPLAYED 不扰动当前 nonce）、未知 nonce、TTL/认证截止、轮换、上限 64 |
| `core.config.ConfigAndUtilTest` (10) | 全部 RUNTIME 默认值；**UX 新增**：`protocol.chatReminderIntervalSeconds` 默认 10（0–300、非法回退/告警）、`chatReminderDisplay` 默认 `title`（`chat`/大小写/trim/非法回退）、`isolationMode` 默认 `lockdown`（`void`/非法回退）、reload 生效；别名冲突/保留字、IP 归一化/CIDR/白名单清洗等 |
| `core.db.DatabaseTest` (11) | SQLite 四表 + meta/schema v1 + WAL；注册（OFFLINE/UNKNOWN/PREMIUM 自动建号）、唯一冲突、事务登录/会话签发/epoch、登出、失败计数与账号/IP 封禁、单 IP 注册上限、CHECK 约束、`pending_restore` 权威不覆盖/回填/乐观删除/FULL 同步路径、bindUuid/改名/改密竞态、并发 8 线程注册仅 1 成功、8×5 并发失败计数精确、purge、未纳管/过新 schema/关库 Fail-Closed、H2 后端冒烟等 |
| `core.I18nAuditApiTest` (7) | 10 语种 key 集合 = 契约 162 + 新增 4 个 title/subtitle 提醒 key = **每语种 166 键**（占位符逐键一致、无控制字符、GUI 键无 `[[`、按钮命令安全）；回退/覆写/坏 JSON；`&` 颜色与 legacy 展开；AuditLog 固定字段/脱敏/不泄密/SIZE 轮转/事件枚举严格化；API 初始化/事件顺序/异常隔离/SPI 校验 |
| `api.ApiSignatureTest` (4) | API 1.0.0 公共签名（`UniLoginAPI` 12 个 static 方法、枚举、事件类 final、getter、SPI）反射断言；无敏感 getter；不含 MC/加载器类型 |
| `core.client.ClientResetPolicyTest` (4) | 真实客户端 P0 回归：`shouldResetOnJoin` 真值表、FIFO 主线程任务顺序模拟、`decideChallenge`（ACCEPT/ACCEPT_REAUTH/IGNORE） |
| `core.client.ClientViewPolicyTest` (7) | **UX 标准**：标题只显示表单名（Register/Login/Set Password，不返回产品标题）；`Attempts left` 仅 LOGIN 且有真实服务端计数（0..254；0xFF/255/-1 隐藏；REGISTER 恒隐藏）；倒计时用 `authDeadline`（Challenge 轮换不重置回满，只可单调收紧）；Register 指引不含 `/login`；客户端锁仅在有保护服务器的认证中；默认 reminder 策略与默认 `title` 显示 |
| `core.client.ReminderStyleTest` (4) | **UX 标准**：常驻 title 仅 `title` 且 interval>0；渐变色跨度/夹取（`#5EEAD4`→`#C084FC` 等）；倒计时向上取整/边界；timing 常量（fade 0/1000000/0、每秒副标题刷新） |
| `core.isolation.IsolationPolicyTest` (4) | **隔离两模式**：`normalizeMode`/`isValidMode`（void/VOID/trim；默认 lockdown；空/非法→lockdown）；safeSpawn/inventoryBackup 开启时 `effectiveMode` 回退 lockdown；void 网格点确定性、512 格间距、边界、多 UUID 分散；`returnDimension` 永不接受 `unilogin:void`、缺失/非法回退 overworld |
| `core.restore.RestoreCodecTest` (3) | gzip 上限/炸弹防护、sha256 校验、损坏/超长/格式拒绝（pending_restore 快照编解码） |

未做的自动化：真实网络 socket 级集成在 JUnit 之外由 raw 客户端 E2E 承担（§5）；真实客户端 GUI 自动化本轮未在 1.20.4 执行（见 §7）。

## 4. 真实 Dedicated Server 环境

- 服务端目录（scratch，不入库）：`D:\Project\UniLogin-scratch\impl-1204-fabric\server`
- 安装：`fabric-installer-2.0.1.jar server -dir ... -mcversion 1.20.4 -loader 0.16.14 -downloadMinecraft`（经代理 7897）；`mods/` 仅 `UniLogin-1.0.0-1.20.4-Fabric.jar` + `fabric-api-0.97.3+1.20.4.jar`；`eula=true`；`online-mode=false`；`server-port=25804`；`rcon.port=25806`（密码仅本地一次性，不入库）；`level-type=minecraft\:flat`；`spawn-protection=0`；`enforce-secure-profile=false`；`allow-flight=true`；`view-distance=4`；`max-players=8`。
- 启动：`java -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui`（JDK 17.0.20.1），首次启动 2026-12-24 10:32:51 CST：
  - `[UniLogin] Fabric 1.20.4 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)`
  - `[UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)`
  - `Found new data pack unilogin, loading it automatically`
  - `[UniLogin] Fabric 1.20.4 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)`
  - `Done (1.943s)! For help, type "help"`；`Starting remote control listener`；`RCON running on 127.0.0.1:25806`
  - 客户端类未在 dedicated server 加载（无 ClassNotFound/NoClassDefFound/MixinApplyError）。
- 生成配置（新 jar，默认）：`protocol.{authTimeoutSeconds:60, chatReminderIntervalSeconds:10, chatReminderDisplay:"title", isolationMode:"lockdown", minSubmitIntervalMs:750, challengeTtlMs:30000}`、`ui.defaultUiMode:"GUI"`、`registration.autoLoginOnRegister:true`、`auth.maxFailuresPerConnection:3`、`security.hash.bcryptCost:12`、`security.password.minLength:6 / maxLength:64`。测试中经 RCON `unilogin reload` 临时改配置（`chat` / `0` / `void` / `authTimeoutSeconds=10`）后均恢复默认（`title` / `10` / `lockdown` / `60`），恢复后再次 `unilogin reload` 返回 `Configuration and language files reloaded.`（证据配置快照 `D:\Project\UniLogin-scratch\impl-1204-fabric\config-default.json`）。
- RCON：`java -cp ...\rcon Rcon 127.0.0.1 25806 unilogin-e2e "<cmd>"`（test-only `Rcon.java` 在 scratch）；`execute in unilogin:void run time query gametime` → `The time is 13427`（空维度已加载可执行）。
- 数据库（SQLite，测试后检查）：4 张契约表 + `sqlite_sequence`；`unilogin_meta` → `schema_version=1`；7 个一次性测试账号；`password_hash` 长度 80、前缀 `$unilogin$bcrypt-sha256$12$`；`pending_restore` 0 行；在 DB / 服务端日志 / 审计 / raw 日志中搜索测试明文密码 → **0 命中**。

## 5. 真实 Dedicated Server + raw 协议客户端 E2E（1.20.4 / protocol 765）

raw 客户端：`minecraft-protocol 1.68.0`（Node 24.21.0；`minecraft-data` 对 `1.20.4` 解析为 protocol 765，含 configuration 阶段）；脚本位于 `D:\Project\UniLogin-scratch\impl-1204-fabric\client\*1204*.js`（从 1.21.1 raw 脚本仅改 `version:'1.20.4'` 与端口/标签）；结果 JSON 在 `...\results\`，日志在 `...\logs\`。

1.20.4 连接建立：`handshaking→login→configuration→play`；configuration 阶段对服务端 `ping` 回 `pong`；`custom_payload(brand)`、`feature_flags`、`registry_data`、`tags`、`finish_configuration` 由 minecraft-protocol 库自动处理；play 阶段收到 `custom_payload channel=unilogin:auth`（本次首帧 370 字节）。无需模拟 known packs（1.20.4 尚无该包）。

| # | 场景 / 配置 | 结果 | 证据 |
| --- | --- | --- |
| 5.1 | **raw full**（默认配置；无 Mod 兼容客户端：Challenge→ClientHello→ModeState/OpenGui→ModeSwitch(CHAT)→LOGIN unknown→REGISTER→LOGIN→wrong pw→ROT→correct LOGIN） | **23/23 PASS**；Challenge wireLen=370、前缀 `01554c474e000101`；ClientHello prefix `11554c474e000111`；AuthSubmit 经 RSA-2048 OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM 加密；`ERR_INVALID_PASSWORD(1)` 后 `remainingAttempts` 3→2、`retryAfterMs`、新 Challenge 新 nonce；REGISTER OK / LOGIN OK `authMethod=1` | `results\raw1204-full-2026-12-24T02-36-08-558Z.json`、`logs\raw-full.out` |
| 5.2 | **chat command main**（无 ClientHello 原版路径，纯聊天命令） | **26/26 PASS**：40 tick 宽限后单条短 guide（Register 仅 `/register <password> <confirm>`）；未认证命令白名单/非命令阻断、`/register` 校验与成功、`/logout`、`/login` 错/对、`/changepassword`、`/unregister` 默认禁用被拒且账号保留、已认证拒绝重复注册、`/unilogin help`、非 OP 权限拒绝、无未替换占位符 | `results\command-cmd1204-main-main-2026-12-24T02-36-43-455Z.json`、`logs\cmd-main.out` |
| 5.3 | **raw40 常驻彩色 title**（默认 `title`/10s，无 Mod raw 客户端） | **24/24 PASS**：`[ Register ]` 多色渐变+加粗方括号；副标题 `/register <password> <confirm> · Ns` 每秒递减；fade `0/1000000/0`、>24s 内 title 仅发 1 次不重发/不清除、25 次副标题更新（约 1s）；`/register`→绿字+ClearTitle；`/logout`→单条短行+常驻 `[ Login ]`，`/login`→清 title；无 title 残留 | `results\raw40-result-2026-12-24T02-37-06-597Z.json`、`logs\raw40.out` |
| 5.4 | **raw38 chat 模式**（`unilogin reload` → `chatReminderDisplay:"chat"`；测后恢复 `title`） | **13/13 PASS**：无 title/subtitle；初始 guide 后每 ~10s 一条单行短提醒（含 `(Ns)`）；注册绿字；认证后停止；`/logout` 单条后每 10s `/login <password> (Ns)` | `results\raw38-chat-result-2026-12-24T02-38-11-083Z.json`、`logs\raw38-chat.out` |
| 5.5 | **raw0 interval=0**（reload → `chatReminderIntervalSeconds:0`；测后恢复 10） | **3/3 PASS**：仅初始 1 条短 guide；13.5s 内 0 title / 0 subtitle / 0 周期 chat | `results\raw0-result-2026-12-24T02-39-07-766Z.json`、`logs\raw0.out` |
| 5.6 | **raw43 void 隔离**（reload → `isolationMode:"void"`；测后恢复 `lockdown`） | **22/22 PASS**：进入 `unilogin:void` + SPECTATOR（RESPAWN dim/gm=3）+ 每 UUID 512 网格点位 y=100；void 中常驻彩色 `[ Register ]`/每秒倒计时 + 单条 guide；`/register`→回主世界原位置/原 gamemode + 绿字 + 清 title；`/logout`→单条 + 同 void 点 SPECTATOR + 常驻 `[ Login ]`；`/login`→回原位置；`/logout` 后突然断开→重连：登录世界=`minecraft:overworld`（playerdata 不在 void）、先救回再重进 void、`/login` 回原锚点 | `results\raw43-result-2026-12-24T02-39-38-143Z.json`、`logs\raw43-void.out` |
| 5.7 | **fail3 三次错密踢出**（合成 ClientHello，`preferredUiMode=CHAT`） | **8/8 PASS**：第 1/2 次错误回 `Incorrect password.` + 新 Challenge；第 3 次回错误后收到协议 `KICK(25)` `05554c474e00010500190000000000000000` + 原版 disconnect `Too many failed password attempts. Connection closed.` | `results\command-cmd1204-fail3-hello-fail3-2026-12-24T02-45-46-900Z.json`、`logs\cmd-fail3-hello.out` |
| 5.8 | **timeout 认证超时**（reload → `authTimeoutSeconds:10`，合成 ClientHello；测后恢复 60） | **4/4 PASS**：约 9.96s 后收到 `KICK(26)` `05554c474e000105001a0000000000000000` + 原版 disconnect `Login timed out (10s). Please reconnect and log in.` | `results\command-cmd1204-timeout-hello-timeout-2026-12-24T02-46-04-459Z.json`、`logs\cmd-timeout-hello.out` |

- 说明（无 ClientHello 原版路径的终态）：不带 ClientHello 的纯原版客户端超次/超时只收原版本地化 disconnect，不发协议 `KICK` 帧（代码 `if (s.hello)`，与契约“协议帧仅面向兼容客户端”一致）。本分支也跑了无 ClientHello 的 fail3 变体：7/8，唯一未过是 harness 仍断言“协议 KICK 帧”，实际 disconnect 原因为 `Too many failed password attempts. Connection closed.`，符合设计；兼容客户端（带 ClientHello）的 fail3 为 8/8、timeout 为 4/4（上表）。该 7/8 结果保留在 `results\command-cmd1204-fail3-fail3-...json`，不计为通过。
- 合计：raw 协议 **23 + 26 + 24 + 13 + 3 + 22 + 8 + 4 = 123 项 PASS / 0 FAIL**（8 个场景；无 ClientHello fail3 变体另记，不计入）。
- 安全卫生：在 `server-stdout*.log`、`unilogin-audit.log`、raw 日志中搜索测试明文密码 → 0 命中；DB 中为 `$unilogin$bcrypt-sha256$12$…` 80 字符哈希；审计事件含 `ADMIN_CMD reload`、`REGISTER`、`LOGOUT` 等脱敏事件（无密码/哈希/盐）。

## 6. 已实现功能对照（任务书 / 契约 / UX 标准）

- **构建/产物/双端 Universal**：`UniLogin-1.0.0-1.20.4-Fabric.jar` 唯一；Java 17 major 61；不 shade MC/Fabric API；flat 内嵌 JDBC/BCrypt/HikariCP；client entrypoint 与 client mixin 配置分离；dedicated server 真实启动加载成功。
- **安全核心**（继承并经 74 项单测）：75 字符白名单 + 6–64 长度（不 trim）、BCrypt-SHA256 cost 12 80 字符存储与自动升级、RSA-2048 OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM/AAD/一次性 nonce/原子消费/重放防护、单在途锁/750ms 冷却/有界线程池、注册/登录/改密/登出/注销、账号临时封禁（默认开 5/10min/15min）、IP 封禁（默认关）、单 IP 注册上限 3、IP 会话（默认关，代理护栏）、SQLite WAL + 写串行队列 + 停服排空 + Fail-Closed、MySQL/MariaDB/PostgreSQL/H2 后端（H2 单测冒烟）、管理员命令/别名/OP4/权限、独立审计 + 脱敏、10 语种 i18n、API/事件、TrueUUID 保守 SPI、在线模式/LAN 默认、防顶号/大小写、`pending_restore`（默认关）等。
- **统一 UX 标准**：AuthMe GUI（Register/Login 标题、每密码框右 20×20 眼睛图标、Time+Attempts 在输入框下方、真实 `authDeadline` 与 `remainingAttempts`、854×480 布局、成功绿字、Esc 不关、GUI `/logout` 重开 GUI、第三方弹窗抑制）；短 guide / 未注册只 `/register` / 单条 logout；`chatReminderIntervalSeconds=10` + `chatReminderDisplay=title|chat`（title 常驻彩色渐变 `[ Register ]`/`[ Login ]` + 每秒副标题倒计时；chat 10s 单行短提醒；0 仅 guide）；服务端 cancel + `BlockUpdate`/inventory resync ghost 保护 + 客户端本地锁（`MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin`）；`isolationMode=lockdown`（默认）/`void`（空维度 + SPECTATOR + 锚点恢复 + 断开/重连兜底）。
- **1.20.4 实测覆盖**：§5 的 8 个 raw/真实服务端场景全部通过（协议、命令、title/chat/0、void、fail3、timeout）；构建/单测/DB/审计/i18n 证据见 §2–§4。

## 7. 未验证项、已知限制与风险（如实声明）

1. **真实 Minecraft 1.20.4 客户端 GUI/视觉/交互：UNVERIFIED（已做启动 smoke，未取得 GUI/图片证据）**。本分支实际用 Loom `runClient`（JDK17、Loom 1.7.4、真实 1.20.4 dev 客户端、Fabric Loader 0.16.14 + Fabric API 0.97.3+1.20.4 + 本 jar，`--args="--username T1204Client --quickPlayMultiplayer 127.0.0.1:25804 --width 1280 --height 720"`）启动两次：客户端日志确认 `Loading Minecraft 1.20.4 with Fabric Loader 0.16.14`、57 mods（含 `unilogin 1.0.0`）、`Setting user: T1204Client`、`[UniLogin] Fabric 1.20.4 bootstrap`、`[UniLogin] hooks registered`、`[UniLogin] client GUI initialized`、LWJGL 3.3.2/OpenAL/资源加载，**启动阶段无 MixinApplyError/客户端类加载异常**（日志存 `D:\Project\UniLogin-scratch\impl-1204-fabric\logs\runclient2-latest.log`、`runclient1.out`）；但 `--quickPlayMultiplayer` 在观察窗口内未触发入服（两次日志均停在资源重载 `gui.png-atlas` 后，窗口 `Minecraft* 1.20.4` 响应但未出现 `Connecting to ...`；`Failed to fetch user properties 401` 为 dev 离线会话的既有噪声），未取得真实客户端 GUI 截图/输入证据，也未加载至世界（客户端 `MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin` 的运行时应用、客户端本地 ghost 锁、void 画面 17³ nonAir=0 因此未实测）。因此 GUI 标题、眼睛按钮绘制、Time/Attempts 布局与 854×480、title 常驻彩色与倒计时在真实客户端渲染、chat 提醒视觉、客户端本地 ghost 锁、void 画面均只有编译、静态检查、策略单测与 raw 协议层证据，**没有 1.20.4 实机截图**。1.20.1-Fabric 的实机结果不能替代 1.20.4 实机；建议由 `client-e2e` 或后续用 1.20.4 Loom `runClient` + 测试用 AutoClient 真客户端复测上述项。
2. **跨加载器互通**：本分支与 1.20.4 的 Forge/NeoForge 分支未做端到端互连实测（写作时本机未见 1.20.4-Forge/NeoForge 产物可测）；线上字节布局依契约（`[discriminator=type]||appFrame`，raw 抓包前缀 `01554c474e000101`、KICK 帧 `05554c474e000105...` 与 1.21.1 三加载器同型）。不宣称已跨端验证。
3. **online-mode=true / 正版 / TrueUUID / premium 策略**：仅单测与代码路径，未有真实正版/TrueUUID 环境实跑；`PREMIUM_AUTO_PASS` 默认在 offline-mode 不生效。Signed chat（真实在线客户端的签名命令/签名聊天）路径未实测（raw 走 `CommandExecutionC2SPacket`/无签名路径，1.20.4 无 1.21.1 的 `ChatCommandSignedC2SPacket`）。
4. **其他数据库**：SQLite 实测（单测 + 真实服务端）；H2 仅 `DatabaseTest` 冒烟；MySQL/MariaDB/PostgreSQL 仅代码路径与依赖打包，未连真实外部数据库。
5. **`pending_restore` / `safeSpawn` / `inventoryBackup`**：从 1.21.1-Fabric 基线移植（单测 `RestoreCodecTest` 通过）；**未在 1.20.4 真实服务端重跑 task-18 那一类 E2E**，默认关闭。与 `void` 同开按要求回退 `lockdown` + WARN（单测），未实机组合验证。`NbtIo.readCompound` 等 1.20.4 NBT API 编译通过、但未在真实服上跑恢复流程。
6. **void 的边界**：重连兜底测的是“突然断开→服务端 HEAD 回传后重连”（playerdata 不在 void）；`save-all` + 强杀留下的 stale-void playerdata 救援仅在 1.21.1/1.20.1 有实测，本分支只有策略单测，未在 1.20.4 强杀复现。`reload` 对已在 void 的会话不迁移（新会话/下次重锁生效），未专门实测。
7. **客户端配置/按键/语言切换**：未做真实客户端验证（`lastUiMode`、`keybind` 默认 NONE、locale 刷新等依赖客户端运行时）。
8. **其他**：raw 脚本对 `system_chat`/title NBT 的解析复用了 1.21.1 的 `flat()` harness，属测试工具而非产品；`minecraft-data` 1.20.4 的 block 数据不完整但 raw 未依赖；`No key layers in MapLike[{}]` 为良性基线日志。

## 8. 复现步骤（本地 scratch 路径，均不入库）

```powershell
# 构建（JDK 17；本机 ~/.gradle/gradle.properties 已配 127.0.0.1:7897 代理）
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
$w='D:\Project\UniLogin-worktrees\1.20.4-Fabric'
& "$w\gradlew.bat" -p $w clean build --console=plain
# 产物：$w\build\libs\UniLogin-1.0.0-1.20.4-Fabric.jar（sha256 cff6f0d9…）

# 服务端（D:\Project\UniLogin-scratch\impl-1204-fabric\server）
#   mods/ = UniLogin-1.0.0-1.20.4-Fabric.jar + fabric-api-0.97.3+1.20.4.jar
#   eula=true; online-mode=false; server-port=25804; rcon.port=25806; rcon.password=<本地一次性>; level-type=minecraft\:flat
& 'C:\Program Files\Java\jdk-17.0.20.1\bin\java.exe' -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui

# raw E2E（Node 24；NODE_PATH 指向 1.21.1 scratch 的 minecraft-protocol 1.68.0 node_modules）
$env:NODE_PATH='D:\Project\UniLogin-scratch\impl-1211-fabric\client\node_modules'
cd D:\Project\UniLogin-scratch\impl-1204-fabric\client
node unilogin-e2e-1204.js     --port 25804 --label raw1204-full
node command-e2e-1204.js      --port 25804 --label cmd1204-main --scenario main
node raw40-1204.js            --port 25804 --label raw40-1204
# 以下先改 server\config\unilogin\config.json 并用 RCON `unilogin reload`，测后恢复：
node raw38-1204.js            --port 25804 --label raw38-1204-chat --expect chat        # chatReminderDisplay:"chat"
node raw-interval0-1204.js    --port 25804 --label raw0-1204                          # chatReminderIntervalSeconds:0
node raw43-1204.js            --port 25804 --label raw43-1204-void                    # isolationMode:"void"
node command-e2e-1204-hello.js --port 25804 --label cmd1204-fail3-hello --scenario fail3
node command-e2e-1204-hello.js --port 25804 --label cmd1204-timeout-hello --scenario timeout  # authTimeoutSeconds:10
```

## 9. 证据清单（scratch，均不入库）

- 构建日志：`D:\Project\UniLogin-scratch\1204f-compile1.log`、`1204f-compile2.log`、`1204f-compile3.log`、`1204f-build1.log`
- 服务端日志：`impl-1204-fabric\logs\server-stdout.log`（首启，含 data pack 自动加载/初始化/Done）、`server-stdout2.log`、`server-stderr*.log`；`server\logs\latest.log`、`server\logs\unilogin-audit.log`
- 配置快照：`impl-1204-fabric\config-default.json`（fresh 生成默认值：10 / title / lockdown / 60）
- raw 结果：`results\raw1204-full-*.json`、`command-cmd1204-main-main-*.json`、`raw40-result-*.json`、`raw38-chat-result-*.json`、`raw0-result-*.json`、`raw43-result-*.json`、`command-cmd1204-fail3-hello-fail3-*.json`、`command-cmd1204-timeout-hello-timeout-*.json`、`command-cmd1204-fail3-fail3-*.json`（无 hello 变体，不计通过）
- raw 日志：`logs\raw-full.out`、`cmd-main.out`、`raw40.out`、`raw38-chat.out`、`raw0.out`、`raw43-void.out`、`cmd-fail3-hello.out`、`cmd-timeout-hello.out`、`cmd-fail3.out`
- 真实客户端启动 smoke（未入服/GUI UNVERIFIED）：`logs\runclient1.out`、`logs\runclient2-latest.log`
- 脚本：`impl-1204-fabric\client\{probe,unilogin-e2e,command-e2e,command-e2e-hello,raw40,raw38,raw-interval0,raw43}-1204.js`；`impl-1204-fabric\dbcheck.py`、`Rcon.java`、`rcon\`
- 脚本/结果均只保存在 scratch；仓库只包含产品源码、契约/UX 副本、测试与本 VERIFICATION。
