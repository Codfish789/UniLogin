# UniLogin 1.21.1-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过的项在 §7 如实标注，不把构建成功、raw 客户端或 1.20.1 的真实客户端结果当作 1.21.1 真实客户端证明。
>
> 分支：`1.21.1-Fabric`（orphan，独立历史，无共同父提交）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件副本）
> 体验增补规范：`main@d44da74 docs/UX_STANDARD.md`（Post-Preview Delta；不改变 Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0，新增配置/界面/隔离行为以其为准）
> 最终记录对应提交：`58c21be`（UX 标准 + lockdown/void 移植）；其前 `4ff245f`（PlayerManagerMixin 修复 + pending_restore）、`dacddf2`（1.21.1 基线迁移）
> 作者/提交者：`Codfish789 <codfish@codfish.top>`
> 产物：`build/libs/UniLogin-1.0.0-1.21.1-Fabric.jar`（唯一 Universal Jar，Java 21 / class major 65）

---

## 1. 构建环境与工具链

| 项 | 值 |
| --- | --- |
| OS | Windows（`D:\Project\UniLogin-worktrees\1.21.1-Fabric`） |
| 构建 JVM | `C:\Program Files\Java\jdk-21.0.12.1`（JDK 21.0.12.1；`JAVA_HOME` 显式指向） |
| Gradle | Wrapper `gradle-8.14.9-bin`（`gradle/wrapper/gradle-wrapper.properties`，wrapper jar 入库） |
| 插件 | Fabric Loom `1.9.2`（经实测可用；1.20.1 的 Loom 1.7.4 未用于 1.21.1） |
| Minecraft | `1.21.1`；Yarn `1.21.1+build.3`（v2） |
| Loader / API | Fabric Loader `0.16.14`；Fabric API `0.116.19+1.21.1`（运行环境依赖，不内嵌） |
| 编译目标 | `options.release = 21`，toolchain 21 |
| 内嵌库（全部 flat 进主 jar 根） | sqlite-jdbc `3.46.1.3`、mysql-connector-j `8.0.33`、mariadb-java-client `3.3.3`、postgresql `42.7.3`、h2 `2.2.224`、HikariCP `5.1.0`、bcrypt `0.10.2`、bytes `1.5.0`。Fabric API/Minecraft/Loader 不内嵌。 |
| 运行环境（实测） | Fabric Loader 0.16.14 + Fabric API 0.116.19+1.21.1 + 本 jar（生产 dedi server，Java 21，offline-mode，flat 世界，端口 25791/RCON 25792） |

### 1.21.1 迁移要点（相对 1.20.1-Fabric 参考实现）

- **网络**：Fabric 1.21.1 Networking API v1 改用 `CustomPayload` + `PacketCodec`。`UniLoginPayload`（`CustomPayload.Id` = `unilogin:auth`，`PacketCodec<RegistryByteBuf, UniLoginPayload>`）直接 `writeBytes(wire)`/`readBytes`；`PayloadTypeRegistry.playC2S()/playS2C()` 注册；`ServerPlayNetworking.send(player, payload)` / `ClientPlayNetworking.send(payload)`。**payload body 即 wire** = `[messageType u8] || appFrame("ULGN"|0x0001|type|fields)`，无额外 wrapper/长度前缀；线上抓包见 §5。
- **命令保护**：1.21.1 原版斜杠命令还会走 `ChatCommandSignedC2SPacket`（`onChatCommandSigned`）；mixin 同时拦截 `onCommandExecution` 与 `onChatCommandSigned` 并复用同一 `onCommandExecution` 白名单。`onClientSettings` → `onClientOptions` + `packet.options().language()`；`ClientSettingsC2SPacket` 已被 `ClientOptionsC2SPacket` 取代。
- **Mixin 目标适配**：`PlayerManager.onPlayerConnect` 新增 `ConnectedClientData` 参数（`PlayerManagerMixin` 已适配；旧描述符会导致生产服启动 `MixinApplyError`）；`ServerPlayNetworkHandler.onDisconnected` 参数为 `DisconnectionInfo`（非 1.20.1 的 `Text`）。客户端 `MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin` 的目标方法已用 1.21.1 Yarn jar `javap` 核对存在：`doAttack()Z`、`handleBlockBreaking(Z)V`、`doItemUse()V`、`setScreen`、`attackBlock`、`updateBlockBreakingProgress`、`breakBlock`、`interactBlock`、`interactItem`、`attackEntity`、`interactEntity`、`interactEntityAtLocation`；1.21.1 `ClickableWidget` 的渲染钩子为 `renderWidget`（眼睛按钮已改名）。
- **NBT / 物品组件**：`NbtIo.read` → `NbtIo.readCompound`；`ItemStack.writeNbt(NbtCompound)` → `ItemStack.encode(WrapperLookup)`；`ItemStack.fromNbt(tag)` → `ItemStack.fromNbt(WrapperLookup, NbtElement)`；`ItemStack.fromNbt` 在 1.21.1 返回 `Optional<ItemStack>`（pending_restore 的背包快照往返使用）。
- **Identifier**：`new Identifier(ns, path)` 构造已私有 → `Identifier.of(...)`。
- **数据维度**：`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json` 的 1.20.1 JSON 在 1.21.1 **直接可用**；服务端启动日志 `Found new data pack unilogin, loading it automatically`，RCON `execute in unilogin:void run time query gametime` 成功（见 §5）。
- **UI 文本**：1.21.1 `set_title_text`/`set_title_subtitle`/`set_title_time`/`clear_titles` 包已收发验证；`system_chat`/title 的 Text 为 NBT 组件（非 JSON 字符串）。server 端构建组件使用 `Text.literal/translatable` 等 API，编译通过；raw 解析显示颜色/X（见 §5）。

## 2. 实际执行的命令与结果

| 命令 | 结果 |
| --- | --- |
| `.\gradlew.bat clean build`（JDK21，`JAVA_HOME` 指向 jdk-21.0.12.1；直连参数见注） | **BUILD SUCCESSFUL**（2026-12-24 09:00:46）；`compileJava`、`processResources`、`jar`、`remapJar`、`test` 全通过；**74 tests / 12 suites / 0 failures / 0 errors / 0 skipped** |
| `.\gradlew.bat test`（同上） | **BUILD SUCCESSFUL**；74 tests 全过（测试套件见 §3） |
| 产物 | `build/libs/UniLogin-1.0.0-1.21.1-Fabric.jar`，**21,779,666 bytes**，sha256 `7fb67c24b8f4a4085bc1852122b6fe6611ba415ff532727932d0a216b01af548`（构建输出不入库） |
| 字节码 | `UniLoginFabric.class` `javap -verbose`：major **65**（Java 21）；全部类由 `options.release=21` 编译 |
| JAR 形状 | `fabric.mod.json`（id `unilogin`、version `1.0.0`、`environment "*"`、depends fabricloader>=0.16.0 / minecraft ~1.21.1 / java >=21 / fabric-api、main+client entrypoints、2 个 mixin 配置 + `UniLogin-1.0.0-1.21.1-Fabric-refmap.json`）；**无 `net/minecraft/*`、无 `net/fabricmc/*`、无 Fabric API 类**；内嵌驱动/BCrypt/HikariCP flat 在 jar 根；`META-INF/LICENSE-UniLogin`；`assets/unilogin/{i18n,lang}/*.json` 各 10 语种；`data/unilogin/{dimension,dimension_type}/void.json` |
| 测试结果 XML（`build/test-results/test/TEST-*.xml`） | `ProtocolVectorsTest` 9、`SecurityKATTest` 6、`NonceLedgerTest` 5、`ConfigAndUtilTest` 10、`DatabaseTest` 11、`I18nAuditApiTest` 7、`ApiSignatureTest` 4、`ClientResetPolicyTest` 4、`ClientViewPolicyTest` 7、`ReminderStyleTest` 4、`IsolationPolicyTest` 4、`RestoreCodecTest` 3 → **74** |
| `Thread.sleep` / `LockSupport.park` 扫描（`src/main/java`） | 0 处（异步/超时/提醒全由 tick/线程池驱动；`Database.shutdown` 使用带超时 wait/notify 排空） |
| `git rev-list --count HEAD` / 工作区 | 3 个提交（`dacddf2`、`4ff245f`、`58c21be`）；`git status` 干净；`origin/1.21.1-Fabric` 已推送（`58c21be`）；`LICENSE` 与 main 逐字节一致（main@406c08b 复制） |

> 注：本机 `~/.gradle/gradle.properties` 的 7897 代理在部分时段失效，构建时若代理不可用可加 `-Dhttps.proxyHost= -Dhttp.proxyHost= -Dhttps.nonProxyHosts=* -Dhttp.nonProxyHosts=*` 直连 Maven Central / maven.fabricmc.net；`git push` 在 09:01 后经 `-c http.proxy=http://127.0.0.1:7897 -c https.proxy=http://127.0.0.1:7897` 成功。

## 3. 自动化测试覆盖（真实断言）

| 测试类 | 覆盖 |
| --- | --- |
| `core.protocol.ProtocolVectorsTest` (9) | 读取 `docs/contracts/protocol-vectors.json`：16 条 wire 向量逐字节往返（`appFrameHex`/`wireHex`，Challenge 389/390、AuthResult 多组、Kick、Error、ClientHello、ModeSwitch、AuthSubmit 354/355）；AuthSubmit KAT（RSA-OAEP-SHA-256 + 显式 MGF1-SHA-256 + AES-128-GCM + AAD）；RSA KAT（默认 MGF1-SHA1 必须失败）；篡改/重放/负向向量；未知判别/版本不符/截断/尾随/坏枚举/超长；RSA 1024 拒绝、294B SPKI |
| `core.security.SecurityKATTest` (6) | BCrypt-SHA256 KAT（`TestPass_123!@#` 规范存储串 80 字符）、cost 自读取/自动升级边界、错误/大小写/空格（不 trim）/空/NULL → MISMATCH/CORRUPT Fail-Closed；75 字符白名单策略；密码字符集/长度/弱口令/用户名相等；策略只用于设置新密码（LOGIN 只验哈希） |
| `core.protocol.NonceLedgerTest` (5) | 一次性消费/重放（REPLAYED 不扰动当前 nonce）、未知 nonce、TTL/认证截止、轮换、上限 64 |
| `core.config.ConfigAndUtilTest` (10) | 全部 RUNTIME 默认值；**UX 新增**：`protocol.chatReminderIntervalSeconds` 默认 10（0–300、非法回退/告警）、`chatReminderDisplay` 默认 `title`（`chat`/大小写/trim/非法回退）、`isolationMode` 默认 `lockdown`（`void`/非法回退）、reload 生效；别名冲突/保留字、IP 归一化/CIDR/白名单清洗等 |
| `core.db.DatabaseTest` (11) | SQLite 四表 + meta/schema v1 + WAL；注册（OFFLINE/UNKNOWN/PREMIUM 自动建号）、唯一冲突、事务登录/会话签发/epoch、登出、失败计数与账号/IP 封禁、单 IP 注册上限、CHECK 约束、`pending_restore` 权威不覆盖/回填/乐观删除/FULL 同步路径、bindUuid/改名/改密竞态、并发 8 线程注册仅 1 成功、8×5 并发失败计数精确、purge、未纳管/过新 schema/关库 Fail-Closed、H2 后端冒烟等 |
| `core.I18nAuditApiTest` (7) | 10 语种 key 集合 = 契约 162 + task-38/task-40 新增 4 个 title/subtitle 提醒 key = **每语种 166 键**（占位符逐键一致、无控制字符、GUI 键无 `[[`、按钮命令安全）；回退/覆写/坏 JSON；`&` 颜色与 legacy 展开；AuditLog 固定字段/脱敏/不泄密/SIZE 轮转/事件枚举严格化；API 初始化/事件顺序/异常隔离/SPI 校验 |
| `api.ApiSignatureTest` (4) | API 1.0.0 公共签名（`UniLoginAPI` 12 个 static 方法、枚举、事件类 final、getter、SPI）反射断言；无敏感 getter；不含 MC/加载器类型 |
| `core.client.ClientResetPolicyTest` (4) | 真实客户端 P0 回归：`shouldResetOnJoin` 真值表、FIFO 主线程任务顺序模拟、`decideChallenge`（ACCEPT/ACCEPT_REAUTH/IGNORE） |
| `core.client.ClientViewPolicyTest` (7) | **UX 标准**：标题只显示表单名（Register/Login/Set Password，不返回产品标题）；`Attempts left` 仅 LOGIN 且有真实服务端计数（0..254；0xFF/255/-1 隐藏；REGISTER 恒隐藏）；倒计时用 `authDeadline`（Challenge 轮换不重置回满，只可单调收紧）；Register 指引不含 `/login`；客户端锁仅在有保护服务器的认证中；默认 reminder 策略与默认 `title` 显示 |
| `core.client.ReminderStyleTest` (4) | **UX 标准**：常驻 title 仅 `title` 且 interval>0；渐变色跨度/夹取（`#5EEAD4`→`#C084FC` 等）；倒计时向上取整/边界；timing 常量（fade 0/1000000/0、每秒副标题刷新） |
| `core.isolation.IsolationPolicyTest` (4) | **隔离两模式**：`normalizeMode`/`isValidMode`（void/VOID/trim；默认 lockdown；空/非法→lockdown）；safeSpawn/inventoryBackup 开启时 `effectiveMode` 回退 lockdown；void 网格点确定性、512 格间距、边界、多 UUID 分散；`returnDimension` 永不接受 `unilogin:void`、缺失/非法回退 overworld |
| `core.restore.RestoreCodecTest` (3) | gzip 上限/炸弹防护、sha256 校验、损坏/超长/格式拒绝（pending_restore 快照编解码） |

未做的自动化：真实网络 socket 级集成在 JUnit 之外由 raw 客户端 E2E 承担（§5）；真实客户端 GUI 自动化本轮未在 1.21.1 执行（见 §7）。

## 4. 真实 Dedicated Server 环境

- 服务端目录（scratch，不入库）：`D:\Project\UniLogin-scratch\impl-1211-fabric\server`
- 安装：`fabric-installer-2.0.1.jar server -dir ... -mcversion 1.21.1 -loader 0.16.14 -downloadMinecraft`；`mods/` 仅 `UniLogin-1.0.0-1.21.1-Fabric.jar` + `fabric-api-0.116.19+1.21.1.jar`；`eula=true`；`online-mode=false`；`server-port=25791`；`rcon.port=25792`（密码仅本地一次性，不入库）；`level-type=minecraft\:flat`；`spawn-protection=0`；`enforce-secure-profile=false`。
- 启动命令：`java -Xms1G -Xmx2G -Dfile.encoding=UTF-8 -jar fabric-server-launch.jar nogui`（JDK 21.0.12.1）；`Done (0.609s)! For help, type "help"`，`[UniLogin] Fabric 1.21.1 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)`；停止使用 RCON `stop` 优雅退出（保存世界/WAL checkpoint）。
- 生成配置（新 jar，默认）：`protocol.{authTimeoutSeconds:60, chatReminderIntervalSeconds:10, chatReminderDisplay:"title", isolationMode:"lockdown"}`、`ui.defaultUiMode:"GUI"`、`registration.autoLoginOnRegister:true`、`auth.maxFailuresPerConnection:3`。测试中经 `unilogin reload` 临时改配置后均恢复默认。

## 5. 真实 Dedicated Server + raw 协议客户端 E2E（1.21.1 / protocol 767）

raw 客户端：`minecraft-protocol 1.68.0`（Node 24.21.0，`minecraft-data` 1.21.1）；脚本在 `D:\Project\UniLogin-scratch\impl-1211-fabric\client\`（scratch）；1.21.1 适配：`version:'1.21.1'`、configuration 阶段 `ping`→`pong` 应答、`system_chat`/title NBT 组件解析（`flat()` 兼容 NBT 标签、`{ "": " " }` 空键文本）；结论文件在 `...\results\`，日志在 `...\logs\`。

| 场景 / 配置 | 结果 | 证据（`impl-1211-fabric\results\`） |
| --- | --- | --- |
| **最终 jar `7fb67c24…`**，默认（lockdown/title/10s/60s）：raw full（Challenge→ClientHello→ModeState/OpenGui→ModeSwitch→LOGIN unknown→REGISTER OK→LOGIN OK→wrong pw→OK；RSA-OAEP-SHA-256 + AES-128-GCM） | **23/23 PASS**；Challenge wireLen=370、wire 前缀 `01554c474e000101`；AuthResult `04554c474e000104…` | `fabric1211-ux-2026-12-24T01-09-34-359Z.json` |
| 最终 jar，默认：无客户端聊天命令 main（无 ClientHello；/register /login /changepassword /logout /unilogin help /权限拒绝 /pre-auth 拦截；单条 logout） | **26/26 PASS** | `command-fabric1211-ux-main-2026-12-24T01-09-43-854Z.json` |
| 最终 jar，默认：连续 3 次错密 → 失败计数递减 → 第 3 次 KICK(25)（带 ClientHello） | **8/8 PASS**；KICK(25) wire=`05554c474e00010500190000000000000000` | `command-fabric1211-final-fail3-2026-12-24T01-13-53-417Z.json` |
| 最终 jar，`protocol.authTimeoutSeconds=10`（reload，测后恢复 60）：超时（带 ClientHello） | **4/4 PASS**；~10.0s 后 KICK(26) wire=`05554c474e000105001a0000000000000000`，断开原因 "Login timed out (10s). Please reconnect and log in." | `command-fabric1211-final-timeout-2026-12-24T01-14-15-170Z.json` |
| 最终 jar，默认（title/10s）：**raw40 常驻彩色 title**（无 Mod raw 客户端，grace 后 CHAT；初始 1 条短 guide；title `[ Register ]` 多色渐变+方括号加粗；subtitle `/register <password> <confirm> · Ns` 每秒递减；>24s 内 title 只发 1 次不重发/fade 不重置/不清除；`/register`→绿字确认+ClearTitle；`/logout`→单行 `Logged out. /login <password> or /login gui`+常驻 `[ Login ]`；`/login`→清 title） | **24/24 PASS**；fade `0/1000000/0`；24s 内 25 次 subtitle 更新（avg gap 1019ms，max 1062ms），秒数 58→34 每秒递减；title 颜色 `#38bdf8…→#c084fc`；subtitle 颜色含 aqua/gray/gold 且 gold bold | `raw40-result-2026-12-24T01-07-25-178Z.json`、`logs\raw40-e2e-2.out` |
| 最终 jar，`protocol.chatReminderDisplay=chat`（reload，测后恢复 title）：**raw38 chat 模式**（无 title/subtitle；初始 guide 后每 10s 一条单行短提醒含 `(Ns)`；`/logout` 单行，随后每 10s `/login <password> (Ns)`；认证后停止） | **13/13 PASS** | `raw38-chat-result-2026-12-24T01-10-33-399Z.json` |
| 最终 jar，`protocol.chatReminderIntervalSeconds=0`（reload，测后恢复 10）：**raw0 interval=0**（仅初始 1 条 guide；13.5s 内 0 title、0 subtitle、0 周期 chat） | **3/3 PASS** | `raw0-result-2026-12-24T01-11-31-659Z.json` |
| 最终 jar，`protocol.isolationMode=void`（reload，测后恢复 lockdown）：**raw43 void 隔离**（无 Mod raw 客户端；1.21.1 数据维度自动加载；进入 `unilogin:void`、SPECTATOR、per-UUID 512 格网格 y=100；常驻 `[ Register ]` 彩色 title+每秒倒计时；单条 guide；`/register`→回主世界原位置/SURVIVAL/绿字/清 title；`/logout`→单行+同 void 点+SPECTATOR+`[ Login ]` title；`/login`→回原位置；`/logout`→void 后突然断开→重连：playerdata 不在 void（login 世界=minecraft:overworld）→重新进 void→`/login` 回原锚点） | **22/22 PASS** | `raw43-result-2026-12-24T01-08-23-567Z.json`、`logs\raw43-e2e.out` |

**void 维度与隔离补充证据（最终 jar 真实服务器）**
- 启动日志：`Found new data pack unilogin, loading it automatically`；无 `unilogin:void` 解析/加载 ERROR；服务器正常 `Done (0.609s)`。
- RCON：`execute in unilogin:void run time query gametime` → `The time is 2257`（维度存在且可执行）；`execute in unilogin:void run locate structure #minecraft:village` → `Could not find a structure ... nearby`（无结构；与空 flat 层一致）。
- raw43 抓包：`RESPAWN dim=unilogin:void gamemode=3`、`GAME_STATE reason=change_game_mode gameMode=3`、`RESPAWN dim=minecraft:overworld gamemode=0` 等与断言逐一对应；服务端日志 `pending_restore` 无关；void 模式下 `isolationMode=void` 日志与 `return`/`rescue` 行见 `server\logs\server-console.log`（含 `void isolation: UX1211V -> unilogin:void at (8704.5,100,-478207.5)` 等）。
- 组合边界：按 `IsolationPolicy.effectiveMode`，`void` 配置与 `protection.safeSpawn.enabled=true` 或 `protection.inventoryBackup.enabled=true` 同时开启时**回退 lockdown 并 WARN**（单测覆盖；未实机组合 void+pending_restore）。

**跨加载器互通**
- 同 MC 1.21.1 三加载器约定同一线上字节：`wire = [messageType u8] || appFrame("ULGN"|0x0001|type|fields)`，Fabric `CustomPayload` id=`unilogin:auth` 的 payload body 直接为该 wire（无长度前缀/额外封套）。实测 Challenge `01554c474e000101…`（wireLen 370）、ModeState/OpenGui/AuthResult/Kick 与 `protocol-vectors.json` 的 type/前缀一致；1.21.1-Forge 使用 `EventNetworkChannel`（channel id 后直接 wire）字节一致。
- **Fabric 格式 raw 客户端 → 1.21.1-Forge 生产 Dedicated Server**（impl-1211-forge 的 Forge 1.21.1-52.1.22 服，端口 25821，jar `UniLogin-1.0.0-1.21.1-Forge.jar` sha `1f6ebd88…`）：**23/23 PASS**（2026-12-24 03:44 CST，证据 `results\forge-from-fabric-2026-12-23T19-44-09-668Z.json`；当时使用 `4ff245f` WIP 构建，wire 层此后未变；该 Forge 服现已停，未在最终 `58c21be` 重跑，如实标注）。
- **Fabric 格式 raw 聊天命令客户端 → 1.21.1-NeoForge 生产服**（impl-1211-neoforge 的 NeoForge 21.1.268 服，127.0.0.1:25801，jar sha 前缀 `4457BF3A…`，默认 lockdown/title/10s）：`command-e2e-1211.js`（无 ClientHello、只发 vanilla `chat_command`、无 Mod）**25/26 PASS**；**唯一失败为预期项** `no-client: S2C Challenge(0x01) was sent on unilogin:auth but client never answered :: no 0x01 frame`（NeoForge 强制配置阶段 modded channel negotiation，不向未协商客户端发送 `unilogin:auth` payload）；其余 25 项全部 PASS：短 guide 单条、pre-auth 拦截、/register 校验与成功、/login 错误与成功、/changepassword、/logout 单行、/unilogin help、非 OP 权限拒绝等。证据：`results\command-neoforge-from-fabric-main-2026-12-24T01-27-47-310Z.json`、`logs\cmd-neoforge-cross.out`。即 **Fabric 格式 raw/原版聊天路径 → NeoForge 1.21.1 可用**（与 impl-1211-neoforge 结论一致）。
- **NeoForge 21.1 限制**（来自 impl-1211-neoforge 实测 + 本分支复测）：NeoForge 1.21.1 服务端强制配置阶段 modded channel negotiation；raw/原版/Fabric 客户端不完成协商时收不到/不能发 `unilogin:auth` payload（`Payload unilogin:auth may not be sent...` / `No Payload Setup`），但无客户端 CHAT 的 guide/命令路径可用（25/26 如上）。因此 Fabric/原版 → NeoForge 当前仅聊天命令路径可用；Fabric 端基于 payload 的 GUI/自动加密信封无法用于直连 NeoForge（除非客户端也完成 NeoForge 协商）；反向 NeoForge 客户端 → Fabric 服务端未测。
- 未在最终 jar 重跑：Forge 客户端→Fabric、NeoForge 客户端→Fabric 等真实客户端跨端（见 §7）。

**真实 1.21.1 Fabric 客户端尝试（未完成，不计通过）**

- 启动：`./gradlew runClient --args="--quickPlayMultiplayer 127.0.0.1:25791"`（Loom 1.9.2，JDK 21；真实 Minecraft 1.21.1 客户端 dev 环境）。客户端日志确认 mod 在真实客户端加载并完成客户端初始化：`[UniLogin] Fabric 1.21.1 bootstrap`、`[UniLogin] hooks registered`、`[UniLogin] client GUI initialized`、`Setting user: Player682`、`Backend library: LWJGL version 3.3.3-snapshot`；启动阶段无 Mixin 报错（`MinecraftClientMixin` 已随类加载应用）。
- 阻塞：CUA 窗口审批在委派会话不可用（`APP_APPROVAL_UNAVAILABLE`），无法获取窗口/截图或做窗口输入；`--quickPlayMultiplayer` 在观察窗口内未触发入服（客户端停在资源加载后状态，服务端 `list` 0 人、无 join/握手日志），无法确认是否到达标题/登录界面。等待约 6 分钟后强制结束该客户端并清理 `run/`；未获得任何 GUI/title/ghost/void 真实客户端画面或断言。
- 结论：真实 1.21.1 客户端仅完成“可启动并加载本 mod/客户端入口”的 smoke；**GUI/眼睛按钮/倒计时/title 常驻彩色/聊天模式/logout/GUI、ghost 保护、void 画面与交互均 UNVERIFIED**（以 §5 raw/RCON 证据为限）。

**历史构建（`4ff245f`，jar `2f299b3e…`，UX 之前）**：raw full 23/23、command main 26/26、fail3 8/8、timeout 4/4 均 PASS；`pending_restore`/`safeSpawn`/`inventoryBackup` 移植后唯一一次 task18 raw 实服 E2E 为 15/24，9 项失败经定位为 harness 适配问题（服务端控制台日志被 PowerShell `*>` 写成 UTF-16LE 致 5 个 log 正则不匹配；新服 `ops.json` 未给 T18* OP4 致 `/give` 被拒、3 项背包断言无物品），服务端日志实际出现 `pending_restore persisted/recovered and cleared`、corrupt sha→Fail-Closed kick+`RESTORE_FAILURE` audit+row retained、修复 sha 后恢复。**该 E2E 不计通过，最终 74-test 构建未重跑 task18**（见 §7）。

## 6. 已实现功能对照（任务书 / 契约 / UX 标准）

- **账号与安全**：BCrypt-SHA256（cost 12、`$unilogin$bcrypt-sha256$12$…`、预哈希 SHA-256 44B Base64、自动升级）、75 字符白名单与 6–64 策略（不静默 trim、惰性校验）、RSA-2048 OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM/一次性 nonce/防重放/单在途锁/冷却/有界异步池、注册/登录/改密/登出/注销/管理员命令/别名/OP4 权限、账号+IP 临时封禁（默认账号开/IP关）、单 IP 注册上限、IP 免密默认关、代理 fail-closed、SQLite WAL+只读池+写队列+停服排空+Fail-Closed、多 JDBC 后端配置（MySQL/MariaDB/PostgreSQL/H2，H2 有单测，其他仅代码路径）、审计 JSONL 脱敏、10 语种、API/事件、TrueUUID 反射、在线/LAN 默认。
- **pending_restore / safeSpawn / inventoryBackup**（`4ff245f` 移植）：按 SCHEMA §9 的持久化锚点/背包 gzip NBT 快照（sha256/format）、FULL 同步、失败 Fail-Closed（KICK 37 + RESTORE_FAILURE audit + 保留行）、成功恢复并乐观删除；与 void 互斥回退 lockdown。
- **UX 标准（`58c21be`，与 `docs/UX_STANDARD.md` 对照）**：
  - GUI：`Register`/`Login`/`Set Password` 标题（无 UniLogin 大标题/副标题）；每个密码框右侧 20×20 眼睛图标按钮（独立切换明文/掩码，tooltip/无障碍名保留），已用 1.21.1 `renderWidget`；`Time left`/`Attempts left` 位于输入框下、主按钮上；倒计时用 `authDeadline`（Challenge 轮换不重置、只可单调收紧）；`Attempts left` 仅 Login 且有真实服务端计数（0xFF 隐藏）；854×480 布局（源自 1.20.1 实现，未在 1.21.1 真实客户端截图验证）；成功绿色确认；GUI 模式 `/logout` 直接重开 Login GUI 不叠加聊天行；Esc/弹窗防误关逻辑沿用。
  - 提醒：`protocol.chatReminderIntervalSeconds` 默认 10、`protocol.chatReminderDisplay` 默认 `title`（`title`/`chat`，大小写/trim，非法回退 `title`+WARN）；title 模式常驻彩色 title（`[ Register ]`/`[ Login ]` 多色渐变+加粗方括号）+ 每秒更新副标题（命令+剩余秒数，gold bold，fade 0/1000000/0，不重发 title）；认证/切 GUI/断开/`chat`/interval=0 清 title 并停止；chat 模式每 10s 单行短提醒含 `(Ns)`、无 title；interval=0 仅初始 1 条短 guide；初始 Register guide 只提示 `/register <password> <confirm>`（无 `/login`），Login guide 含 `/login <password>` 与可点击 `[Window login]`；`/logout` 单条 `Logged out. /login <password> or /login gui`。**raw40/raw38/raw0 实测通过（§5）**。
  - 保护：服务端 Mixin（移动/动作/交互/容器/背包/命令/Tab 补全等）+ `ServerPlayNetworkHandlerMixin` 对 `onPlayerAction`/`onPlayerInteractBlock`/`onPlayerInteractItem`/`onClickSlot`/`onCreativeInventoryAction` 取消后调用 `resyncBlock/resyncInventory` + Fabric 事件层 resync（`useBlock/attackBlock/attackEntity/useEntity/useItem/blockBreak`）+ 客户端本地锁（`MinecraftClientMixin.doAttack/handleBlockBreaking/doItemUse` + `ClientPlayerInteractionManagerMixin` 的挖/放/交互/攻击/实体交互；`ClientPlayerInteractionManagerMixin` 为新文件，已加入 `unilogin.client.mixins.json`）；认证/豁免/离线不误锁。**这些代码编译通过且目标方法已对 1.21.1 Yarn 核对；ghost 保护的真实客户端行为未在 1.21.1 实测（§7）**。
  - 隔离：`protocol.isolationMode` 默认 `lockdown`（现有行为不变）；`void`：数据包维度 `unilogin:void`（`data/unilogin/dimension/void.json`、`dimension_type/void.json`，flat + `minecraft:the_void` + layers []）、进入时保存返回锚点（维度/坐标/朝向/gamemode）、切 SPECTATOR+per-UUID 512 网格点（y=100）、认证回原维度/位置/gamemode、`/logout` 重锁保存新锚点再进 void、`onDisconnected` HEAD 回传兜底、重连若 playerdata 在 void 先救回 overworld spawn 再走流程；void 下 title/chat 提醒照常（raw43 实测）。
  - **与冻结基线的增补/偏差**：新增 `protocol.isolationMode`、`protocol.chatReminderIntervalSeconds`（默认 10）、`protocol.chatReminderDisplay`（默认 title）；新增 `data/unilogin/{dimension,dimension_type}/void.json`；`config.json` 新增键与生成默认；10 语种新增 4 个 title/subtitle 提醒 key（每语种 166 键）。其余 Spec/Protocol/Schema/API 主契约与 wire 字节不变。

## 7. 未验证项、已知限制与风险（如实声明）

1. **真实 Minecraft 1.21.1 客户端 GUI/标题/ghost 保护/void 画面：UNVERIFIED**。已尝试 Loom `runClient`（真实 1.21.1 dev 客户端）：mod 加载、客户端初始化日志正常、无启动 Mixin 报错，但 CUA 审批不可用（`APP_APPROVAL_UNAVAILABLE`）且 `--quickPlayMultiplayer` 未在观察窗口内入服，未取得 GUI/截图/输入证据（详见 §5 末尾）；`ClientPlayerInteractionManagerMixin`/`MinecraftClientMixin`/`LoginScreen` 除静态编译与目标方法 `javap` 核对外，没有真实交互验证。1.20.1-Fabric 真客户端通过结果不能替代 1.21.1 实机。void 的 1.21.1 证据来自 raw 客户端（维度/SPECTATOR/位置/返回/重连）+ RCON 真值，不含客户端渲染画面/`client` 侧 17³ nonAir 采样。
2. **void 崩服遗留 playerdata 救援（stale-void）未在 1.21.1 实机执行**（1.20.1 用 save-all+强杀+重启验证；本分支逻辑同源且有 `IsolationPolicyTest`，但无 1.21.1 强杀实跑）；本分支 raw43 验证的是“突然断开→重连前服务端已回传”的路径（playerdata 未落 void，22/22 包含该项）。
3. **跨加载器**：Fabric 格式 raw → Forge 1.21.1 生产服 23/23（WIP 构建时，Forge 服现已停、最终 jar 未重跑）；Fabric 格式 raw 无 Mod 聊天路径 → NeoForge 1.21.1 生产服 **25/26**（唯一失败为 NeoForge negotiation 下预期的“无 Challenge 帧”；其余命令/登录/改密/登出/权限 25 项全过，见 §5）；Fabric/原版 → NeoForge 的 `unilogin:auth` payload 路径受其 channel negotiation 限制不可用（仅聊天/命令路径）；Forge/NeoForge 客户端 → Fabric 服务端未测；真实客户端跨加载器未测。三端线上字节约定一致（`[type]||appFrame`、前缀 `01554c474e000101`、KICK 帧与 vectors 同型）。
4. **pending_restore/safeSpawn/inventoryBackup**：移植自 1.20.1-Fabric `44ca5e4` 并按 1.21.1 NBT API 适配（编译/单测通过：57 tests 阶段）；唯一 task18 raw 实服 E2E 在 `4ff245f` 为 15/24，9 项经定位是 harness 问题（UTF-16 日志、未设 OP），未修复重跑；最终 74-test 构建未重跑 task18。因此该项**不宣称通过**；如启用请按 1.20.1 已验证行为参考并自行复测。
5. **真实服仅 SQLite 实测**；MySQL/MariaDB/PostgreSQL/H2 仅代码路径与 H2 单测，未连接真实 MySQL/MariaDB/PostgreSQL 实例。TrueUUID 反射、在线模式/代理 IP、LAN 等仅有单测/代码路径，未在 1.21.1 真实环境联调。
6. **1.21.1 平台注意**：configuration 阶段 `ping`→`pong` 是 vanilla 协议要求（raw 客户端必须应答，否则卡在 configuration 20s、未进入 play；这不是产品问题）；`system_chat`/title 使用 NBT 组件；`enforce-secure-profile=false` 的 offline 服实测；`online-mode=true` 未测；`ChatCommandSignedC2SPacket` 路径的 mixin 已在编译/服务端加载时 apply，但 raw 客户端走的是无签名 `chat_command`（`onCommandExecution`），真实在线客户端签名命令路径未在 1.21.1 实测。
7. **`void` 与 `pending_restore`/`safeSpawn`/`inventoryBackup` 同开**：仅实现“回退 lockdown + WARN”与单测，未实机组合；`void` 下玩家原位置若在主世界外维度/异常 playerdata 的恢复边界未穷举。

## 8. 复现步骤（本地 scratch 路径，均不入库）

```powershell
# 构建
$w='D:\Project\UniLogin-worktrees\1.21.1-Fabric'
$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'
& "$w\gradlew.bat" -p $w clean build "-Dhttps.proxyHost=" "-Dhttp.proxyHost=" "-Dhttps.nonProxyHosts=*" "-Dhttp.nonProxyHosts=*"
# 产物：$w\build\libs\UniLogin-1.0.0-1.21.1-Fabric.jar（sha256 7fb67c24…）
```

- 服务端：`D:\Project\UniLogin-scratch\impl-1211-fabric\server`（Fabric server launch jar + libraries + mods），RCON 25792；raw 脚本在 `...\client\`（`unilogin-e2e-1211.js`、`command-e2e-1211.js`、`command-e2e-1211-hello.js`、`raw40-1211.js`、`raw38-1211.js`、`raw-interval0-1211.js`、`raw43-1211.js`）；结果/日志 `...\results\`、`...\logs\`。fixture 配置 `config-ux-default.json`（默认）、测试时临时改 `server\config\unilogin\config.json` 后 `RCON unilogin reload`，测后已恢复默认；`void` 与 `chat`/`interval=0`/`timeout=10` 均按各表所列执行。
- 证据路径为外部 scratch（不随分支入库）；产物不入库。

## 9. 证据清单（脚本/结果/日志）

- 构建：`scratch\1211f-ux-build1.log`、`scratch\1211f-ux-compile*.log`、`scratch\1211f-build*.log`
- 服务端：`scratch\impl-1211-fabric\server\logs\server-console.log`（最终 jar 默认配置启动/Done/void 日志）、`...\server\config\unilogin\config.json`
- raw/E2E：`scratch\impl-1211-fabric\results\`（文件名见 §5）、`...\logs\raw40-e2e-2.out`、`raw43-e2e.out`、`raw38-chat.out`、`raw38-interval0.out`、`raw-full-ux.out`、`cmd-main-ux.out`、`cmd-fail3-final.out`、`cmd-timeout-final.out`
- 脚本：`scratch\impl-1211-fabric\client\*.js`
- 旧 WIP/证据（历史）：`scratch\impl-1211-fabric\WIP-NOTES.md`、`wip-1211-fabric.patch`、`artifacts\UniLogin-1.0.0-1.21.1-Fabric-wip-2f299b3e.jar`、`task18-e2e.out`
