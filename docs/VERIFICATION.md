# UniLogin 1.19.4-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过项在 §7 如实标注，不把构建成功、
> raw 协议客户端、1.20.1/1.20.4 的结果或代码静态检查当作 1.19.4 真客户端实机通过。

- 分支：`1.19.4-Fabric`（独立 orphan，无共同历史；不与其他分支 merge/rebase）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件副本；与 main 一致性见 §2）
- 统一 UX 标准：`main@d44da74 docs/UX_STANDARD.md`（副本 `docs/UX_STANDARD.md`；不改变 Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0）
- 参考实现：`1.20.1-Fabric`（HEAD `21e64c2`，最终 UX/void 参考）与 `1.20.4-Fabric`（HEAD `63e3f63`，Fabric 版本适配参考）；本分支为独立源码适配，**未 merge/rebase/cherry-pick**
- 作者/提交者：`Codfish789 <codfish@codfish.top>`
- 产物：`build/libs/UniLogin-1.0.0-1.19.4-Fabric.jar`（唯一 Universal Jar，Java 17 / class major 61）
- 初始骨架提交：`ca91081`（后续 `git log` / `origin/1.19.4-Fabric`）

---

## 1. 构建环境、工具链与 1.19.4 适配

| 项 | 值 |
| --- | --- |
| OS / 工作树 | Windows；`D:\Project\UniLogin-worktrees\1.19.4-Fabric` |
| 构建 JVM | `C:\Program Files\Java\jdk-17.0.20.1`（JDK 17.0.20.1，`JAVA_HOME` 显式指向） |
| Gradle | Wrapper `gradle-8.8-bin`（`gradlew`/`gradlew.bat`/`gradle/wrapper/*` 入库） |
| 插件 | Fabric Loom `1.7.4` |
| Minecraft / 映射 | `1.19.4` / Yarn `1.19.4+build.2`（v2，protocol 762） |
| Loader / Fabric API | Fabric Loader `0.16.14` / Fabric API `0.87.2+1.19.4`（运行环境依赖，**不内嵌**） |
| 编译目标 | Java 17（toolchain 17 + `options.release = 17`；class major 61） |
| 内嵌运行库（全部扁平进主 jar 根） | sqlite-jdbc `3.46.1.3`、mysql-connector-j `8.0.33`、mariadb-java-client `3.3.3`、postgresql `42.7.3`、h2 `2.2.224`、HikariCP `5.1.0`、bcrypt `0.10.2`、bytes `1.5.0` |
| 网络说明 | 本机 `~/.gradle/gradle.properties` 的 `127.0.0.1:7897` 代理解析时不可用；本次构建由已预热 daemon 直连下载 Maven/Mojang 依赖（`maven.fabricmc.net` 偶发慢，属环境问题，不影响产物） |

### 1.19.4 源码级适配要点（相对 `1.20.1-Fabric` 参考实现，逐文件适配）

1. **构建/元数据**：`gradle.properties` → MC `1.19.4`、Yarn `1.19.4+build.2`、Fabric API `0.87.2+1.19.4`、
   `archives_base_name=UniLogin-1.0.0-1.19.4-Fabric`；`settings.gradle` rootProject 改名；
   `fabric.mod.json` → `"minecraft": "~1.19.4"`；保留 Loom 1.7.4 / Loader 0.16.14 / Gradle 8.8。
2. **网络（1.19.4 没有 1.20.2+ Configuration 阶段/typed payload）**：沿用 Fabric API 0.87.2 的
   `Identifier` 通道 API —— `ServerPlayNetworking.registerGlobalReceiver(UniLoginServer.CHANNEL, ...)`、
   `ServerPlayNetworking.send(player, CHANNEL, buf)`、`ClientPlayNetworking.registerGlobalReceiver/send`；
   通道 `unilogin:auth`；线缆字节保持协议 v1 `[discriminator u8 = messageType] || appFrame("ULGN"…)`，
   未引入 `FabricPacket`/`PayloadTypeRegistry`/Configuration 阶段代码。
3. **聊天签名合规（1.19.1+）**：沿用 `ServerMessageEvents.ALLOW_CHAT_MESSAGE` 在广播前取消；不改写已签名
   消息、不伪造签名。未认证聊天/非白名单命令由该事件 + `ServerPlayNetworkHandlerMixin#onCommandExecution`
   拦截；实测未出现 chat validation kick。
4. **GUI 渲染（1.19.4 无 `DrawContext`）**：`fabric/client/LoginScreen.java` 改为
   `MatrixStack` 渲染：`render(MatrixStack, int, int, float)`、`DrawableHelper.fill(MatrixStack, …)`、
   `FontRenderer.drawWithShadow(MatrixStack, Text, float, float, int)`；`EyeButton.renderButton` 在 1.19.4
   `ClickableWidget` 中为 `public`，改为 `public void renderButton(MatrixStack, …)`；`drawEye(MatrixStack, …)`
   用 `DrawableHelper.fill` 绘制瞳孔/眼睑/斜线。标题、眼睛按钮、Time/Attempts 位置与逻辑沿用参考实现。
5. **命令反馈**：1.19.4 `ServerCommandSource.sendFeedback(Text, boolean)`（无 1.20+ 的 `Supplier<Text>` 重载）；
   `FabricCommands.reply` 改为直接传 `Text`。
6. **服务端世界**：1.19.4 `ServerPlayerEntity.getWorld()` 已返回 `ServerWorld`（无 `getServerWorld()`）；
   `UniLoginServer.resyncBlock` 改用 `player.getWorld()` 直接取得 `ServerWorld`。
7. **数据驱动空维度**：1.19.3+ 格式 `data/unilogin/dimension/void.json` + `dimension_type/void.json`
   （flat + `minecraft:the_void` + `layers: []`）随 jar 自动加载；1.19.4 实测 `unilogin:void` 可用并被世界保存。
8. **版本标识**：bootstrap/initialized 日志与注释由 1.20.1 更新为 1.19.4；`TrueUuidBridge` 注释改为通用
   TrueUUID API 说明（反射软集成逻辑未变）。
9. **新增 1.19.4 适配回归测试** `Fabric1194AdaptationTest`（4 项）：反射核对客户端/服务端 Mixin 目标方法在
   Yarn 1.19.4 真实类上存在；核对 `ServerPlayerEntity#getWorld()`/`ServerCommandSource#sendFeedback`/
   `new Identifier`/`public renderButton(MatrixStack…)`/`LoginScreen#render(MatrixStack…)` 形状；核对元数据
   `~1.19.4`、`unilogin:auth` 通道与空维度资源。全部通过。

---

## 2. 实际执行的命令与结果

| 命令 | 结果 |
| --- | --- |
| `gradlew.bat -p <wt> --console=plain clean build`（JDK 17.0.20.1；最终 `build3.log`） | **BUILD SUCCESSFUL in 32s**（2026-12-25 01:27 CST）；`compileJava` / `processResources` / `jar` / `remapJar` / `test` 全通过；日志 `D:\Project\UniLogin-scratch\impl-1194-fabric\build3.log` |
| 自动化测试 | **78 tests / 13 suites / 0 failures / 0 errors / 0 skipped**（`build/test-results/test/TEST-*.xml`；74 项继承自参考实现 + 4 项 `Fabric1194AdaptationTest`） |
| 产物 | `build/libs/UniLogin-1.0.0-1.19.4-Fabric.jar`，**21,778,892 bytes**，sha256 `2564e0d754d20fb74c3157e48a2bd4d312878b6c109de6ed376cbcb135f578fb`（`build1` 与 `build3` 两次 clean build 字节一致，复现性一致；实测服务端使用同一 sha 的 jar） |
| 字节码 | `javap -verbose`：`UniLoginFabric` 与 `LoginScreen` 均 `minor 0 / major 61`（Java 17） |
| JAR 形状 | **3720 entries**；`net/minecraft/*`、`net/fabricmc/*`、`com/mojang/*`、`org/spongepowered/*` 条目 **0**（不 shade MC/Fabric API/Loader/Mixin）；`org/sqlite/*` 187 entries、`at/favre/*` 87 entries 等依赖扁平在根；含 `fabric.mod.json`、`unilogin.mixins.json`、`unilogin.client.mixins.json`、`UniLogin-1.0.0-1.19.4-Fabric-refmap.json`、`META-INF/LICENSE-UniLogin`、`data/unilogin/{dimension,dimension_type}/void.json`、10 语种 i18n |
| Mixin refmap | 4 个 mixin 类共 36 条映射：`ServerPlayNetworkHandlerMixin` 23、`ClientPlayerInteractionManagerMixin` 8、`MinecraftClientMixin` 4、`PlayerManagerMixin` 1（如 `doAttack→method_1536`、`onCommandExecution→method_43667`）；`refmap.json` 存 scratch |
| 客户端 Mixin 目标静态核对 | 对 Yarn 1.19.4 named jar 执行 `javap`：`MinecraftClient` 含 `setScreen/doAttack/handleBlockBreaking/doItemUse`；`ClientPlayerInteractionManager` 含 `attackBlock/updateBlockBreakingProgress/breakBlock/interactBlock/interactItem/attackEntity/interactEntity/interactEntityAtLocation`；`ServerPlayNetworkHandler` 全部 23 个注入目标与 `PlayerManager#onPlayerConnect` 均存在且形状匹配；由 `Fabric1194AdaptationTest` 持续守护 |
| i18n 校验 | 10 语种（de_de/en_us/es_es/fr_fr/ja_jp/ko_kr/pt_br/ru_ru/zh_cn/zh_tw），每语种 **166** 键，并集=交集，**key parity 全等**；6 个 reminder/guide 提醒键在 10 语种均存在 |
| `Thread.sleep` / `LockSupport.park` / `TimeUnit.sleep` 扫描 `src/main/java` | **0 命中** |
| 契约/UX 副本 | `docs/contracts/{CONTRACT,PROTOCOL,SCHEMA,API,RUNTIME,I18N_KEYS}.md`、`protocol-vectors.json`、`LICENSE` 的 git blob 与 main HEAD 逐文件相同；`docs/UX_STANDARD.md`、`docs/acceptance/FIRST_BATCH.md` SHA-256 与 main 相同；基线 `406c08b` |
| Git | 分支 `1.19.4-Fabric`（orphan，无共同历史）；`origin/1.19.4-Fabric` 已推送；作者/提交者 `Codfish789 <codfish@codfish.top>`；`build/`、`.gradle/`、`run/`、`logs/`、数据库等被 `.gitignore` 排除，工作区干净 |

### 自动化测试覆盖（78 项，真实断言）

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `core.protocol.ProtocolVectorsTest` | 9 | 读取 `protocol-vectors.json` 逐字节往返（Challenge 389/390、AuthResult、Kick、Error、ClientHello、ModeSwitch、AuthSubmit 354/355）；AuthSubmit KAT（RSA-OAEP-SHA-256 + 显式 MGF1-SHA-256 + AES-128-GCM + AAD）；RSA KAT/负向（默认 MGF1-SHA1 必须失败）；篡改/重放/截断/尾随/坏魔数/超长/RSA-1024 拒绝 |
| `core.security.SecurityKATTest` | 6 | BCrypt-SHA256 KAT（`TestPass_123!@#` 规范存储 80 字符）、cost 自读/边界/自动升级、错误/大小写/空格（不 trim）/空/NULL → MISMATCH/CORRUPT Fail-Closed、75 字符白名单策略、长度/弱口令/与用户名相同；策略仅用于设置新密码（LOGIN 只验哈希） |
| `core.protocol.NonceLedgerTest` | 5 | 一次性消费、重放（REPLAYED 不扰动当前 nonce）、未知 nonce、TTL/认证截止、轮换、上限 64 |
| `core.config.ConfigAndUtilTest` | 10 | RUNTIME 默认值；UX 新配置 `chatReminderIntervalSeconds=10`（0–300/非法回退/WARN）、`chatReminderDisplay=title`（chat/大小写/trim/非法回退）、`isolationMode=lockdown`（void/非法回退）；reload 生效；别名冲突保留字；IP 归一化/CIDR/白名单清洗 |
| `core.db.DatabaseTest` | 11 | SQLite 四表 + meta/schema v1 + WAL；注册（OFFLINE/UNKNOWN/PREMIUM 自动建号）、唯一冲突、事务登录/会话签发/epoch、登出、失败计数与账号/IP 封禁、单 IP 注册上限、CHECK 约束、`pending_restore` 权限不覆盖/回填/乐观删除/FULL 同步路径、bindUuid/改名/改密竞态、并发 8 线程注册仅 1 成功、5 并发失败计数精确、purge、未托管/过新 schema/关库 Fail-Closed、H2 后端配置路径 |
| `core.I18nAuditApiTest` | 7 | 10 语种键集合 = 契约 162 + 新增 4 个 title/subtitle 提醒键 = 166；占位符逐键一致、无控制字符、GUI 键无 `[[`、按钮命令安全；回退/覆盖/坏 JSON；`&` 颜色与 legacy 展开；审计字段固定/脱敏/不泄漏/大小限制/轮转/事件枚举严格化；API 初始化/事件顺序/异常隔离/SPI 校验 |
| `api.ApiSignatureTest` | 4 | API 1.0.0 公共签名（`UniLoginAPI` 12 个 static 方法、枚举、事件类 final、getter、SPI）反射断言；无敏感 getter；不依赖 MC/加载器类型 |
| `core.client.ClientResetPolicyTest` | 4 | 真实客户端 INIT 重置策略、`shouldResetOnJoin`、FIFO 主线程任务顺序、`decideChallenge`（ACCEPT/ACCEPT_REAUTH/IGNORE） |
| `core.client.ClientViewPolicyTest` | 7 | 标题只显示表单名（Register/Login/Set Password）；`Attempts left` 仅 LOGIN 且真实计数（0..254；0xFF/255/-1 隐藏；REGISTER 恒隐藏）；倒计时用 `authDeadline`（Challenge 轮换不重置、只可单调收紧）；Register 指引不含 `/login`；客户端锁仅在受保护服务器认证中；默认提醒策略 `title` |
| `core.client.ReminderStyleTest` | 4 | 常驻 title 由 `title` + interval>0 控制；渐变色跨度/取色；倒计时向上取整边界；timing 常量（fade 0/1000000/0、每秒刷新 20 tick） |
| `core.isolation.IsolationPolicyTest` | 4 | `normalizeMode`/`isValidMode`（void/VOID/trim）；默认 lockdown；空/非法→lockdown；safeSpawn/inventoryBackup 开启时回退 lockdown；void 网格点确定性/±12 格间距/边界/多 UUID 分散；`returnDimension` 永不接受 `unilogin:void` |
| `core.restore.RestoreCodecTest` | 3 | gzip 上限/炸弹防护、sha256 校验、损坏/超长/格式拒绝 |
| `fabric.Fabric1194AdaptationTest` | 4 | **本分支新增**：1.19.4 客户端/服务端 Mixin 目标存在性；1.19.4 API 形状（`getWorld`、`sendFeedback(Text,boolean)`、`Identifier(String,String)`、public `renderButton(MatrixStack…)`、`LoginScreen#render(MatrixStack…)`）；`fabric.mod.json ~1.19.4`/`unilogin:auth` 通道/void 数据资源 |

---

## 3. 真实 Dedicated Server 环境与启动证据

- 服务端目录（scratch，不入库）：`D:\Project\UniLogin-scratch\impl-1194-fabric\server`
- 安装命令：`java -jar fabric-installer-2.0.1.jar server -dir <server> -mcversion 1.19.4 -loader 0.16.14 -downloadMinecraft`
  （`impl-1194-fabric\install.log`；安装器即时 meta 请求超时后重试成功）
- 版本：Minecraft **1.19.4**（`server.jar` 47,515,675 bytes）+ Fabric Loader **0.16.14** + Fabric API
  **0.87.2+1.19.4**（`mods/fabric-api-0.87.2+1.19.4.jar`）+ 本分支 `mods/UniLogin-1.0.0-1.19.4-Fabric.jar`
  （sha256 `2564e0d7…`，与最终产物一致）
- 运行：JDK 17.0.20.1，`java -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui`；`server.properties`：
  `online-mode=false`、`enforce-secure-profile=false`、`server-port=25914`、`server-ip=127.0.0.1`、
  `enable-rcon=true`、`rcon.port=25916`（RCON 口令为本地一次性测试值，仅存 scratch）、`level-type=minecraft\:flat`、
  `generate-structures=false`、`spawn-protection=0`、`view-distance=4`、`max-players=8`、`allow-flight=true`、
  `enforce-whitelist=false`、`difficulty=peaceful`。
- 启动日志（`D:\Project\UniLogin-scratch\impl-1194-fabric\logs\server1.out`，222 行）关键行：

```
[01:11:49] [main/INFO]: [UniLogin] Fabric 1.19.4 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)
[01:11:50] [main/INFO]: [UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)
[01:11:50] [main/ERROR]: No key layers in MapLike[{}]
[01:11:52] [Server thread/INFO]: [UniLogin] Fabric 1.19.4 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)
[01:11:50] [main/INFO]: Loading 4 mods: ... minecraft 1.19.4, unilogin 1.0.0, fabricloader 0.16.14
[01:11:52] [Server thread/INFO]: Starting minecraft server version 1.19.4
[01:11:52] [Server thread/INFO]: Starting Minecraft server on 127.0.0.1:25914
[01:11:57] [Server thread/INFO]: Done (4.425s)! For help, type "help"
[01:11:57] [Server thread/INFO]: RCON running on 127.0.0.1:25916
```

- `No key layers in MapLike[{}]` 是空 flat 维度（`layers: []`）在 1.19.4 的既有良性日志，仅出现一次，
  服务端继续启动并成功创建/保存 `unilogin:void`（1.20.1/1.20.4/1.21.1 同源行为）；无崩溃、无 Mixin 应用失败、
  无 ClassNotFound/NoClassDefFound；日志中无 `Mixin apply failed`/异常栈。
- 停止证据（RCON `stop`，`server1.out` 尾部）：`[UniLogin] stopped; sessions cleared=0`，
  `Saving chunks for level 'ServerLevel[world]'/unilogin:void`，`ThreadedAnvilChunkStorage: All dimensions are saved`，
  `Thread RCON Listener stopped`；进程退出。SQLite 在停服后只剩 `unilogin.db`（77,824 bytes，`-wal`/`-shm` 已 checkpoint 清除）。
- 默认配置生成（`config-default.json` 快照，权限字段来自生成文件）：`authTimeoutSeconds=60`、
  `chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`isolationMode="lockdown"`、
  `minSubmitIntervalMs=750`、`ui.defaultUiMode="GUI"`、`auth.maxFailuresPerConnection=3`、`security.hash.bcryptCost=12`、
  `security.password.minLength=6` / `maxLength=64`。测试中通过修改 `server/config/unilogin/config.json` + RCON
  `unilogin reload` 临时切换 `chat` / `0` / `void` / `authTimeoutSeconds=10`，测后全部恢复默认并再次 reload
  （最终配置：60 / 10 / title / lockdown）。

---

## 4. 真实 Dedicated Server + raw 协议 E2E（1.19.4 / protocol 762）

raw 客户端：`minecraft-protocol 1.68.0`（Node v24.21.0；`minecraft-data` 解析 1.19.4 → protocol **762**）；
测试脚本**仅保存在 scratch**（`D:\Project\UniLogin-scratch\impl-1194-fabric\client\`），从 `cross-e2e` 的 1.20.1
raw 脚本与 `1.20.4-Fabric` 的 title/chat/void 脚本复制后把 `version` 改为 `'1.19.4'`；不修改产品代码或主仓库。
1.19.4 无 Configuration 阶段；raw 握手为 `handshaking → login → play`。

| # | 场景 / 配置 | 结果 | 证据（`impl-1194-fabric\results\` 与 `logs\`） |
| --- | --- | --- | --- |
| 4.1 | **raw full**（默认配置；无 Mod 兼容客户端：Challenge→ClientHello→ModeState/OpenGui→ModeSwitch(CHAT)→LOGIN unknown→REGISTER→LOGIN→wrong pw→LOGOUT→correct LOGIN） | **23/23 PASS**；Challenge wireLen=370，前缀 `01554c474e000101`；ClientHello 前缀 `11554c474e000111`；AuthSubmit 经 RSA-2048 OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM；`ERR_INVALID_PASSWORD(1)` 带 `remainingAttempts` 3→2 与 `retryAfterMs`；新 Challenge 新 nonce；REGISTER OK / LOGIN OK `authMethod=1` | `raw1194-full-2026-12-24T17-12-41-762Z.json`、`logs/client-raw1194-full-…log` |
| 4.2 | **command main**（无 ClientHello 原版路径，纯聊天命令） | **26/26 PASS**：初始单条短 guide（未注册只有 `/register <password> <confirm>`）；未认证命令白名单/非命令拦截；`/register` 校验与成功；`/logout`；`/login` 错/对；`/changepassword`；`/unregister` 默认禁用拒绝且账号保留；已认证拒绝重复注册；`/unilogin help`；非 OP 权限拒绝；无未替换占位符 | `command-cmd1194-main-main-2026-12-24T17-13-09-083Z.json`、`logs/command-cmd1194-main-…log` |
| 4.3 | **raw40 常驻彩色 title**（默认 `title` / 10s；无 Mod raw 客户端） | **24/24 PASS**：`[ Register ]` 多色渐变+加粗彩色方括号（raw JSON 颜色 `#38BDF8`/`#5EEAD4`/`#65E9F0`/`#74BAF9`/`#918AF9`/`#C084FC`/`#A78BFA` 实见，非纯白）；副标题 `/register <password> <confirm> · Ns` 多色（aqua/gray/dark_gray/gold）且倒计时金色加粗，每秒递减（24s 采样 25 次，avgGap≈1.0s，仅降不升）；`TitleFade(0, 1000000, 0)` 仅 1 次、24s 内不重发 title/不清除，跨 10s/20s 边界仍持续；`/register` → `ClearTitle(reset=true)` + 绿色单行；`/logout` → 单条短行 + 立即常驻 `[ Login ]`（fade 0/1000000/0、`/login <password> · Ns` 每秒刷新）；`/login` → Clear + 绿字，之后无 title | `raw40-result-2026-12-24T17-14-57-375Z.json`、`logs/raw40b.out`、`logs/raw40-…17-14-57…log` |
| 4.4 | **raw38 chat 模式**（`chatReminderDisplay:"chat"`，interval=10） | **13/13 PASS**：无 title/subtitle；初始单条短 guide；~10s 一条单行短提醒 `[UniLogin] /register <password> <confirm> (48s)`、`(38s)`（含剩余秒数）；`/register` 绿字；认证后停止；`/logout` 单条短行、不叠加；`/logout` 后 ~10s `[UniLogin] Please log in: /login <password> (50s)`、无 title | `raw38-chat-result-2026-12-24T17-17-14-526Z.json`、`logs/raw38b.out`、`logs/raw38-chat-…log` |
| 4.5 | **raw0 interval=0**（`chatReminderIntervalSeconds:0`，title 默认） | **3/3 PASS**：仅初始 1 条 `/register` guide；~12s 内 0 title/0 subtitle/0 周期 chat | `raw0-result-2026-12-24T17-18-17-631Z.json`、`logs/raw0.out` |
| 4.6 | **raw43 void 隔离**（`isolationMode:"void"`，默认 title/10） | **22/22 PASS**：新加入 → `RESPAWN dim=unilogin:void gamemode=3(SPECTATOR)` 于按 UUID 网格点（示例 `184832.50, 100.00, 347648.50`）；void 中常驻 `[ Register ]`/每秒倒计时 + 单条 guide；`/register` → ClearTitle + 绿字 + `GAME_STATE change_game_mode 0` + `RESPAWN minecraft:overworld gamemode=0` + 回到入服前原坐标（`8.50,-60.00,9.50`）；`/logout` → 单条行 + 重新 `RESPAWN unilogin:void gamemode=3` 同点 + 常驻 `[ Login ]`；`/login` → 回原主世界坐标/原 gamemode；再次 `/logout` 进 void 后 **abrupt close** → 重连 `LOGIN world=minecraft:overworld gameMode=0`，先回到主世界安全点（playerdata 未停在 void），随后自动再进 void/SPECTATOR 同点并显示 `[ Login ]`/倒计时，`/login` 回原锚点 + 绿字 | `raw43-result-2026-12-24T17-18-40-500Z.json`、`logs/raw43.out`、`logs/raw43-…log` |
| 4.7 | **fail3**（带 ClientHello，`preferredUiMode=CHAT`；3 次错密） | **8/8 PASS**：第 1/2 次 `Incorrect password.` + 新 Challenge；第 3 次收到协议 `KICK(25)` 帧 `05554c474e00010500190000000000000000` + 原版 disconnect `Too many failed password attempts. Connection closed.`；账号 `failed_attempts=3` | `command-cmd1194-fail3-hello-fail3-2026-12-24T17-19-22-845Z.json`、`logs/cmd-fail3.out` |
| 4.8 | **timeout**（`authTimeoutSeconds=10`；带 ClientHello 后不认证） | **4/4 PASS**：~10.0s 后收到协议 `KICK(26)` 帧 `05554c474e000105001a0000000000000000` + disconnect `Login timed out (10s). Please reconnect and log in.` | `command-cmd1194-timeout-hello-timeout-2026-12-24T17-19-28-941Z.json`、`logs/cmd-timeout.out` |
| 4.9 | **ghost 保护 raw 探针**（默认 lockdown；无 Mod raw 客户端直接发真实 `block_dig` 包） | **5/5 PASS**：未认证时对脚下石头（`-8,-61,5`）发 `START_DESTROY_BLOCK`+`STOP_DESTROY_BLOCK` → 服务端取消并回发 `block_change` 真实石头（state=1，收到 2 次 resync）；RCON `execute if block … stone` = **Test passed**（世界未被破坏）；`/register` 后 RCON 切 creative，再对相邻石头（`-7,-61,5`）发同样包 → `block_change` 变为空气（state=0），RCON `execute if block … air` = **Test passed**（正对照可正常挖掘并持久化） | `ghost-2026-12-24T17-22-29-581Z.json`、`logs/ghost.out`、`logs/ghost-…log` |

**有效场景合计：23 + 26 + 24 + 13 + 3 + 22 + 8 + 4 + 5 = 128 项 PASS / 0 FAIL。**

> 测试过程记录（不掩盖）：
> - `raw40` 首次运行（`raw40-result-2026-12-24T17-14-57-375Z.json`）有 4 项 CHECK_FAIL（`title_multi_color_gradient_brackets`、
>   `subtitle_multi_color_*`、`logout_starts_persistent_login_title`），原因是 1.19.4 的 `set_title_text`/`set_title_subtitle`
>   在 minecraft-protocol 中把组件以 **JSON 字符串**投递（1.20.4 为对象），旧 harness 的 `comps()` 未 `parse()`，导致
>   颜色提取为空；服务端 wire 原始 JSON 实见多色渐变与 `gold`+`bold` 倒计时。仅修改 scratch harness 的 `comps()` 入口
>   增加 `x = parse(x)` 后重跑 → 24/24 PASS。非产品缺陷。
> - `raw38` 首次误以默认 `--expect title` 运行于 `chat` 配置（`raw38-title-…`），10 项失败均为“未出现 title”，系 harness
>   用法错误；加 `--expect chat`（与 1.20.4 验证命令一致）后 13/13 PASS。不计为通过也不计为产品失败。
> - `fail3`/`timeout` 为带 ClientHello 的 raw 变体（`command-e2e-1194-hello.js`）；无 ClientHello 的玩家超时/失败
>   只会收到原版 disconnect（协议 KICK 帧仅面向兼容客户端，与契约一致；command main 中已验证无 ClientHello 的错误口令与命令）。
> - 所有测试使用一次性测试账号/口令，仅存在于 scratch harness；`ghost` 测试中 RCON 切换 creative 仅用于正对照，随后
>   服务端随测试结束停止，未改产品代码或默认配置。

---

## 5. 数据库、审计与脱敏证据（真实服务端数据）

检查脚本 `D:\Project\UniLogin-scratch\impl-1194-fabric\dbcheck.py`（只读 SQLite + 扫描 server 运行目录，输出摘要）：

- 表：`unilogin_accounts`、`unilogin_ip_bans`、`unilogin_meta`、`unilogin_pending_restore`（+ `sqlite_sequence`）；
  运行时 `journal_mode = wal`；停服后仅 `unilogin.db`（77,824 bytes），无 `-wal`/`-shm`（checkpoint/truncate）。
- `unilogin_meta`：`schema_version=1`、`schema_updated_at`、`registration_gate=0`。
- `unilogin_accounts`：**9** 个一次性测试账号（OFFLINE；`uuid=NULL`、`offline_uuid` 为稳定离线派生 UUID、`auth_source=OFFLINE`）；
  `password_hash` 全部 80 字符、`$unilogin$bcrypt-sha256$12$…` 前缀（`bad_hash_format=0`）；fail3 账号 `failed_attempts=3`，
  其余 0；`unilogin_ip_bans=0`、`unilogin_pending_restore=0`。
- 审计日志 `server/logs/unilogin-audit.log`：29 行合法 JSON，事件 `REGISTER=9`、`LOGOUT=10`、`PASSWORD_CHANGE=1`、
  `ADMIN_CMD=9`（含 `reload`）；无 `password`/`password_hash`/`salt`/`token`/`secret` 字段；字段固定（ts/time/event/level/
  actor/actorUuid/actorIp/action/target/targetUuid/result/reason/detail）。
- 脱敏扫描：对 server 运行目录（`logs/`、`config/`、`unilogin.db`、审计日志；排除原版 `libraries/versions/world/mods`）搜索
  本次一次性测试口令明文 → **0 命中**；`server1.out`/`server1.err` 无口令、无哈希/盐/私钥。
- 版本向量/协议 KAT 等在纯 JVM 测试中覆盖，DB 中不存明文/可逆密文；密钥/盐/会话令牌不下发客户端。

---

## 6. 功能对照（任务书 / 契约 / UX 标准）

| 要求 | 实现与验证状态 |
| --- | --- |
| 构建/产物/字节码/Universal | ✅ 真实 `clean build`；唯一 `UniLogin-1.0.0-1.19.4-Fabric.jar`；major 61；不 shade MC/Fabric API；flat 依赖；真实 dedicated server 加载运行 |
| BCrypt-SHA256（75 字符策略、cost 12 自读、不 trim、Fail-Closed） | ✅ 继承实现 + `SecurityKATTest`/`ProtocolVectorsTest` 通过；真实 DB 80 字符 `$unilogin$bcrypt-sha256$12$` |
| RSA-2048 OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM、nonce 一次性/防重放、单在途/冷却/有界池、不计时阻塞 | ✅ 继承实现 + KAT/协议向量/nonce 测试；真实 raw full/fail3/timeout 走完整加密提交；`Thread.sleep` 0 命中 |
| 注册/登录/改密/登出/注销/管理命令/别名/权限 | ✅ 核心路径真实 raw `command main` 26/26；fail3 8/8；timeout 4/4；`unilogin reload` 经 RCON 实测；OP4 全命令矩阵与别名继承单元测试/未逐条实机（§7） |
| 账号临时封禁/IP 注册上限/IP 会话/代理护栏/Fail-Closed | ✅ 继承实现 + `DatabaseTest`/`ConfigAndUtilTest` 通过；真实服务端回环 proxy 告警出现（IP 维度功能对回环/未确认代理禁用）；未做真实 IP 封禁/代理 E2E（§7） |
| SQLite WAL/只读池/写串行/停服排空/Fail-Closed/多 JDBC | ✅ SQLite 单测 + 真实服务端（WAL、停服排空、checkpoint）；H2 仅配置/驱动路径单测；MySQL/MariaDB/PostgreSQL 未实机（§7） |
| 审计日志/脱敏/控制台无明文 | ✅ 29 行 JSON 审计、明文扫描 0 命中、字段校验 |
| 10 语种 / key parity / 短文案 | ✅ 10 语种 ×166 键 parity；raw 实测未注册只 `/register`、登录引导、单条 logout、绿字、无占位符残留 |
| AuthMe GUI（Register/Login、眼睛图标按钮、Time/Attempts 下方、真实 deadline/attempts、小窗） | ⚠️ 代码已适配 1.19.4（MatrixStack、public renderButton、独立眼睛按钮、布局沿用）；`ClientViewPolicyTest`/`ClientResetPolicyTest` 通过；**真实 1.19.4 客户端渲染/交互/854×480 未实测（§7-1）** |
| 提醒 `title`（常驻彩色渐变 `[ Register ]`/`[ Login ]` + 副标题命令/每秒倒计时）；`chat` 单行；interval=0 仅 guide | ✅ 协议层真实 raw：raw40 24/24、raw38 13/13、raw0 3/3、raw43 中 void 内同样生效；**真客户端视觉渲染未实测（§7-3）** |
| 客户端本地封锁 + 服务端 cancel/BlockUpdate resync ghost 保护 | ✅ 服务端 cancel + resync：ghost raw 5/5；客户端本地封锁 Mixin 静态目标核对 + 编译通过；**客户端运行时本地封锁未实测（§7-2）** |
| `lockdown` 默认 / `void` 可选（空维度、SPECTATOR、UUID 分散、回锚点、gamemode、logout 重进、重连兜底） | ✅ 默认 `lockdown` 全量 raw 回归；`void` raw43 22/22（含空维度加载/回传/abrupt close 重连兜底）；与 safeSpawn/inventoryBackup 组合仅单测回退；kill -9 崩服遗留救援仅单测/代码（§7-8） |
| 1.19.1+ 安全聊天签名合规拦截 | ✅ 使用官方 `ServerMessageEvents.ALLOW_CHAT_MESSAGE`，不改签名消息；raw 无签名命令/聊天路径实测不误踢；**online-mode/签名聊天消息真实客户端未实测（§7-4）** |
| API/事件 / TrueUUID 保守 SPI / 在线模式 / LAN / 防顶号 / 大小写 | ✅ 继承实现 + `ApiSignatureTest`/`I18nAuditApiTest`/DB 单测通过；TrueUUID/online-mode 实机未测（§7-6）；防顶号 Mixin `PlayerManagerMixin` 已编译/目标存在/随服务端加载，未双开实机（§7） |

---

## 7. 未验证项、已知限制与风险（如实声明）

1. **真实 Minecraft 1.19.4 Fabric 客户端 GUI/视觉/交互：UNVERIFIED。** 本分支未启动真实 1.19.4 客户端，
   因此登录 GUI 的标题、眼睛按钮绘制/tooltip/独立显隐、Time/Attempts 位于输入框下方、854×480（427×240）布局不重叠不裁切、
   Esc 不可关、第三方弹窗抑制、`/logout` 重开 GUI、成功绿字外观均只有编译、`ClientViewPolicyTest`/`ClientResetPolicyTest`
   与静态 `javap` 证据；`LoginScreen` 从 `DrawContext` 改为 `MatrixStack` 的渲染是本次 1.19.4 新增手写适配，**没有截图**。
   1.20.1/1.20.4 的实机结果不能替代 1.19.4 实机；建议 `client-e2e` 用 1.19.4 Fabric 客户端复测。
2. **客户端本地 ghost 封锁：运行时 UNVERIFIED。** `MinecraftClientMixin` / `ClientPlayerInteractionManagerMixin` 的
   目标方法在 1.19.4 named jar 中存在（`Fabric1194AdaptationTest` 守护 + `javap`），refmap 已映射；但未在真实客户端验证
   “不预测/不发交互包”。服务端 cancel + `block_change` resync 已由 ghost raw 探针实测通过。
3. **真客户端 title/chat 视觉：UNVERIFIED（协议层已实测）。** raw 已证明 `title` 常驻 fade(0/1000000/0)、仅 1 次 title、
   subtitle 每秒更新且多色/金色加粗、ClearTitle 时序、854 宽副标题字符串长度（~402px 估算来自参考实现，1.19.4 未截图目视）。
   真客户端在 1.19.4 上对 `TitleFade(0,1000000,0)` 的渲染、颜色观感与 854×480 裁切需复测。
4. **在线模式/签名聊天路径：UNVERIFIED。** 真实服务端使用 `online-mode=false`、`enforce-secure-profile=false` 以适配
   raw 客户端；`chat_message`（带签名聊天）在 1.19.4 的取消依赖官方事件与不变更签名消息，但未在 `online-mode=true` +
   真实签名客户端上 E2E；`PREMIUM_VERIFIED`/自动登录/online-mode 策略、预留 `TrueUUID` 反射仅代码/单测路径。
5. **跨加载器（1.19.4-Fabric ↔ 1.19.4-Forge）：本分支未端到端实测。** 同 MC 版本共用协议 v1 字节与 Schema v1；
   并行 `1.19.4-Forge` 已产出 `UniLogin-1.0.0-1.19.4-Forge.jar`（本分支撰写时）；本分支仅验证 Fabric 服务端 + raw
   客户端（raw 为版本级客户端，不区分加载器）。建议由 lead/`cross-e2e` 用同一 raw 客户端矩阵互连确认；不得仅凭本报告声称已通过。
6. **数据库后端**：SQLite 真实运行 + 单测；H2 仅配置/驱动路径单测（未真实连接 H2 服务端）；MySQL/MariaDB/PostgreSQL
   仅依赖打包与代码路径，未在真实数据库实例验证。未测试连接池保活/多后端迁移实机。
7. **代理/IP 维度/封禁 E2E**：真实服务端只出现回环代理 WARN；单 IP 注册上限、IP 临时封禁、账号临时封禁（真实封禁踢出）、
   IP 会话免密、可信代理白名单、防顶号双开、LAN 行为未逐一实机（单测覆盖策略/DB 路径）。`online-mode=false` 下离线账号正常。
8. **void 边界**：`raw43` 覆盖正常断开/abrupt close 重连兜底（服务端 `onDisconnected` 前先回传）；**kill -9 崩服遗留
   `unilogin:void` playerdata 的救援仅由 `IsolationPolicyTest` + 代码路径覆盖，未做真实 kill -9 实验**。
   `safeSpawn`/`inventoryBackup` 同时开启时回退 `lockdown` 仅单测，未在 void 模式组合实机；多未认证玩家同时在 void 的
   互不可见性未用双 raw 客户端实测（网格按 UUID 512 格分散由单测 + raw43 位置示例佐证）；Tab 列表仍显示在线名字；
   `unilogin reload` 对已在 void 的在线会话不迁移（新会话/下次重锁生效；raw 测试在切换模式后新连接）。
9. **管理命令/OP 行为**：`/unilogin help` 非 OP 拒绝、reload（RCON）与基础命令已实测；`/unilogin register/unregister/
   forcelogin/binduuid/migrate/purge/unban/info` 的 OP 实机矩阵、别名冲突 `reload`、`/login gui` 在真实客户端的行为未逐项 E2E。
10. **环境/复现**：本次未在完全空的 Gradle 缓存上从零重下全部依赖（首次下载受 `maven.fabricmc.net` 波动影响，最终
    两次 clean build 字节一致）；`gradlew`/wrapper jar 已入库。真实 1.19.4 客户端（runClient/AutoClient）未执行。
11. **断言/测试说明**：所有 78 项 JUnit 与 128 项 raw 检查为真实执行；`I18nAuditApiTest` 等的详情见测试类；raw 测试
    脚本与证据只在 scratch，不入库；未删改失败测试或跳过断言；两份 harness 适配记录见 §4 备注。

---

## 8. 复现步骤（scratch 路径，均不入库）

```powershell
# 1) 构建（JDK 17）
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
$w = 'D:\Project\UniLogin-worktrees\1.19.4-Fabric'
& "$w\gradlew.bat" -p $w clean build --console=plain
# 产物：$w\build\libs\UniLogin-1.0.0-1.19.4-Fabric.jar
#       sha256 2564e0d754d20fb74c3157e48a2bd4d312878b6c109de6ed376cbcb135f578fb

# 2) 真实服务端（scratch；Fabric 1.19.4 + Loader 0.16.14 + Fabric API 0.87.2+1.19.4）
$srv = 'D:\Project\UniLogin-scratch\impl-1194-fabric\server'
# 安装：fabric-installer-2.0.1.jar server -dir $srv -mcversion 1.19.4 -loader 0.16.14 -downloadMinecraft
# mods/：UniLogin-1.0.0-1.19.4-Fabric.jar + fabric-api-0.87.2+1.19.4.jar
# server.properties：online-mode=false, enforce-secure-profile=false, server-port=25914,
#   enable-rcon=true, rcon.port=25916（本地一次性口令）, level-type=minecraft\:flat,
#   generate-structures=false, spawn-protection=0, allow-flight=true, view-distance=4
& 'C:\Program Files\Java\jdk-17.0.20.1\bin\java.exe' -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui

# 3) raw E2E（Node 24；NODE_PATH 指向 cross-e2e client node_modules）
$env:NODE_PATH = 'D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
$c = 'D:\Project\UniLogin-scratch\impl-1194-fabric\client'
node "$c\unilogin-e2e.js" --port 25914 --label raw1194-full
node "$c\command-e2e.js" --port 25914 --label cmd1194-main --scenario main
node "$c\raw40-1194.js" --port 25914 --user T40U1194C
# 改 server\config\unilogin\config.json 后经 RCON `unilogin reload`（rcon/ Rcon.java 编译的测试助手）：
#   chatReminderDisplay:"chat"  -> node raw38-1194.js --expect chat
#   chatReminderIntervalSeconds:0 -> node raw-interval0-1194.js
#   isolationMode:"void"        -> node raw43-1194.js
#   测后恢复 title / 10 / lockdown 并 reload
node "$c\command-e2e-1194-hello.js" --port 25914 --label cmd1194-fail3-hello --scenario fail3
# authTimeoutSeconds=10 + reload -> --scenario timeout；测后恢复 60 + reload
node "$c\ghost-1194.js" --port 25914 --user TGHOST1194A
# 停服：RCON `stop`；检查 server\logs\unilogin-audit.log、config\unilogin\unilogin.db、dbcheck.py
```

测试插件/助手均位于 `D:\Project\UniLogin-scratch\impl-1194-fabric\`：`rcon/Rcon.java`、`dbcheck.py`、`i18ncheck.py`、
`client\*.js`、`config-default.json`、`refmap.json`、`logs\*`、`results\*`。scratch 中的本地 RCON 口令/测试账号仅为
一次性测试数据，**不提交到任何分支，也不得复用**。

---

## 9. 证据清单（scratch，不入库）

- 构建：`impl-1194-fabric\build1.log`（首次 clean build）、`build3.log`（含新增适配测试后的最终 clean build，78 tests）
- 测试 XML：`worktree\build\test-results\test\TEST-*.xml`（13 suites / 78 tests）
- 服务端：`logs\server1.out`（启动/全部 E2E/停服日志，stderr 为空）、`server\logs\latest.log`、`server\logs\unilogin-audit.log`、`server\config\unilogin\config.json`、`server\config\unilogin\unilogin.db`、`config-default.json`
- 结果 JSON：`results\raw1194-full-*.json`、`command-cmd1194-main-*.json`、`raw40-result-*.json`、`raw38-chat-result-*.json`、`raw0-result-*.json`、`raw43-result-*.json`、`command-cmd1194-fail3-hello-*.json`、`command-cmd1194-timeout-hello-*.json`、`ghost-*.json`
- raw 日志：`logs\raw40b.out`、`logs\raw38b.out`、`logs\raw0.out`、`logs\raw43.out`、`logs\cmd-fail3.out`、`logs\cmd-timeout.out`、`logs\ghost.out` 及对应 `client-*.log`
- 适配/静态：`refmap.json`、`dbcheck.py`、`i18ncheck.py`、`client\*.js`、`rcon\Rcon.java`
- 未执行/未通过项：见 §7（真实 1.19.4 客户端 GUI/视觉/本地封锁、在线模式/签名聊天、跨加载器 1.19.4-Forge 互连、MySQL/MariaDB/PostgreSQL/H2 实机、kill -9 崩服救援、OP 命令全矩阵等）。
