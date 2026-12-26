# UniLogin 1.15.2-Forge — 验证记录（真实执行证据）

> 分支：`1.15.2-Forge`（orphan）；验证日期：2026-12-25（Asia/Shanghai）；task-138 P0/P1 hotfix 增量：2026-12-26（Asia/Shanghai）。
> 契约基线：`main@406c08b`（`docs/contracts/`，Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0）+ `docs/UX_STANDARD.md`
> （main `cfb350b`，含 2026-12-25 "最小标题 = actionbar" 澄清）。
> 本文只记录**实际执行**的命令与结果；未执行项在 §7 明确标为 UNVERIFIED。所有证据文件保存在
> 工作树之外的 scratch：`D:\Project\UniLogin-scratch\impl-1152-forge\`，不随仓库提交。

## 1. 验证环境与最终产物

| 项 | 值 |
| --- | --- |
| 最终源码提交 | 见本分支 `HEAD`（`feat(ux)` + `docs(verification)`；无未提交改动） |
| 最终产物 | `build/libs/UniLogin-1.0.0-1.15.2-Forge.jar`（`build/libs/` 仅此一个文件） |
| 大小 / SHA-256（task-138 hotfix 最终 clean build） | **21,288,697 B** / **`2A71C8B0523CDEFFE7CB86038BFC78566DA87B3BF2147F33017EE2EF428C1086`** |
| 上一基线（task-65 交付） | 21,281,459 B / `c0e03f4560155c0d39ad9193bb47a3198266ba6ce0b5cfbd1027a2a9a41da829`（54 tests；已被本 hotfix 取代） |
| 字节码 | Java 8，`javap -verbose` → `major version: 52` |
| 构建 JDK | `C:\Program Files\Java\jdk1.8.0_503`（`java version "1.8.0_503"`） |
| 工具链 | Gradle **4.9**（wrapper 入库）、ForgeGradle **3.0.197**、Forge **1.15.2-31.2.57**、MCP snapshot **20200514-1.15.1**、Mixin **0.8.2**（compileOnly）、无 Shadow（FG3 `jar` + `reobfJar`） |
| 服务端 | 官方 Forge 1.15.2-31.2.57 installer 安装的真实 dedicated server（`scratch\impl-1152-forge\server-1152`，非 `runServer`），JDK 8，`online-mode=false`，端口 `127.0.0.1:25615`，RCON `127.0.0.1:25616`，全新 world + fresh config |
| Raw 客户端 | Node v24.21.0 + `minecraft-protocol` 1.68.0，`version: '1.15.2'`，`auth: 'offline'`（客户端不装 Mod） |
| DB/审计检查 | Python 3.15 标准库 `sqlite3`（只读检查）+ 文本扫描 |

## 2. 构建与产物检查（最终 `clean build`）

实际执行：

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'
cd D:\Project\UniLogin-worktrees\1.15.2-Forge
.\gradlew.bat --console=plain clean build
```

结果：`BUILD SUCCESSFUL`；日志 `scratch\impl-1152-forge\final-clean-build2.log`。
`build/test-results/test/*.xml` 汇总：**73 tests / 19 test classes，0 failures / 0 errors / 0 skipped**（hotfix 前 54/14；
新增 `EventCancelabilityAuditTest` 4、`SafeLockAnchorTest` 4、`ClientStateReconnectTest` 3、`CommandFlowTest.airborneLogout…` 1）。

产物检查（真实读取最终 jar，`jarcheck`）：
- `entries = 3471`；`net/minecraft/* = 0`，`net/minecraftforge/* = 0`，`org/spongepowered/* = 0`（**未 shade MC/Forge/Mixin**）；
- 含 `META-INF/mods.toml`、`unilogin.mixins.json`、`unilogin.refmap.json`、`assets/unilogin/i18n/*.json`（10 个）、
  `assets/unilogin/ddl/*.sql`（4 个）、`org/sqlite/native/Windows/x86_64/sqlitejdbc.dll`；
- **无 `data/` 条目、无 dimension JSON**；无 `VoidDimension`/`VoidModDimension` 类；`io/github/codfish789/unilogin/**`
  中无任何 `ModDimension` 引用（只有核心策略 `IsolationPolicy$VoidSpot` 等纯 Java 类）；
- reobf 生效：`javap -c` 显示 MC 调用为 SRG 名（如 `MinecraftServer.func_213162_bc`、`func_184103_al`、
  `PlayerList.func_177451_a`、`func_145747_a`）；
- manifest 含 `UniLogin-Spec-Version: 1.0`、`UniLogin-Protocol-Version: 1`、`UniLogin-Schema-Version: 1`、
  `UniLogin-API-Version: 1.0.0`、`MixinConfigs: unilogin.mixins.json`、`MixinConnector: ...UniLoginMixinConnector`。
- 内嵌第三方库（6 个，扁平、不重定位、`transitive=false`）：jBCrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、
  MySQL Connector/J 8.0.33、MariaDB 3.3.3、PostgreSQL 42.7.3。**不含**旧 slf4j-api（避免 sqlite-jdbc 3.46 走
  SLF4J 2.x 分支失败）；sqlite-jdbc 保持 `org.sqlite` 包名（原生加载器硬编码）。
- 备注：`JavaCompile` 使用 `-proc:none`（Mixin AP 无法解析 FG3 snapshot 映射，会报 "No obfuscation mapping
  for @Inject target"）；手写 `unilogin.refmap.json` 为唯一映射源，`MixinWiringTest` 校验其与注解一致。

## 3. 自动化测试（69/69 PASSED；hotfix 前 54/54）

| 测试类 | 数量 | 覆盖要点 |
| --- | --- | --- |
| `I18nAndPasswordTest` | 5 | 10 语种 167 键 parity + 占位符；**新增 `reminderTextsPutCommandInSubtitleAndCountdownInActionbar`**（subtitle 无倒计时、actionbar 含 `{seconds}`/`{attempts}` 且数字金/粗、10 语种本地化标签）；BCrypt-SHA256 KAT；locale 回退；密码策略 |
| `CommandFlowTest` | 8 | 聊天命令全生命周期 / 管理命令 / 权限 / 审计 / 引导 / `login gui`；**`thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`**（chat `/login` 第 3 次错密 KICK 25 + 单次 disconnect，前两次不踢）；**`vanillaReminderUsesTitleStaticSubtitleAndActionbarWithRealAttempts`**（无 ClientHello 路径 title+静态 subtitle+actionbar、每秒递减、认证/踢出清除、`/logout` 重显、attempts 3→2→1）；**`lateClientSettingsLanguageChangeRefreshesTitleSubtitleAndActionbar`**（迟到语言切换 title+subtitle+actionbar 三者刷新并持续新语言、切回再刷新）；**`unsupportedVoidIsolationFallsBackToLockdownWithoutTeleport`**（bridge 不支持 void 时不传送、锚点保持主世界、无每 tick 重试、提醒/注册正常） |
| `AuthFlowTest` | 1 | 注册/登录/错密轮换/审计（真 SQLite） |
| `ProtocolVectorsTest` | 3 | 契约 `protocol-vectors.json` 字节向量（封套、AuthSubmit 加密、结果/Kick 等） |
| `UxStandardConfigTest` | 4 | 默认值（`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`）、非法值回退 + WARN、reload、生成配置 round-trip |
| `IsolationPolicyTest` | 4 | 模式解析/回退、strict 保护回退 lockdown、void 坐标确定性与间距、回传维度不返回 void |
| `ReminderStyleTest` | 4 | 常驻/刷新常量、渐变调色板、倒计时取整 |
| `ClientViewPolicyTest` | 7 | GUI 文案/Attempts 显示/倒计时单调拉早/logout 呈现/ghost 策略/提醒开关 |
| `StorageTest` | 4 | SQLite WAL/事务/持久化/失败窗口/首密绑定/purge、H2 后端 |
| `LoginGuardTest` | 2 | 防顶号 `preJoinReject`、旧会话不动、审计 |
| `PremiumFlowTest` | 4 | TrueUUID SPI/保守默认/冲突迁移 |
| `ForgeBridgeProxyTest` | 1 | 未实现 proxy.mode 时 IP 不确认（Fail-Closed） |
| `NetworkWireTest` | 3 | `[type u8] || appFrame` 信封；C2S 走 `mc.getConnection().sendPacket`、S2C 走 raw `SCustomPayloadPlayPacket`，均不使用 `SimpleChannel.send`（规避 class→index 0x13 覆盖） |
| `MixinWiringTest` | 4 | `unilogin.mixins.json`/refmap 与注解一致（`processLoginStart`→`func_147316_a`、`processTabComplete`→`func_195518_a`）、1.15.2 目标方法真实存在、dedicated-server-only 注册、guard 空安全；适配 1.15.2 名称（原 1.16.5 的 `handleHello`/`handleCustomCommandSuggestions` 断言被更新为 1.15.2 真实映射） |

与原 1.16.5 套件（49）差异：+5（fail3、actionbar i18n、vanilla 提醒/actionbar、迟到 locale、void 回退）。
`-proc:none`、测试源码用 `testutil/J8.java` 兼容 Java 8；JUnit 5（Jupiter 5.10.2）在 Gradle 4.9 上实测可用。

## 4. 真实 Dedicated Server 启动（Forge 1.15.2-31.2.57，最终 jar + 全新 world/config）

安装（scratch，未入库）：`java -jar forge-1.15.2-31.2.57-installer.jar --installServer server-1152`
（经 JVM 代理重试后 `The server installed successfully`）；`eula=true`、`online-mode=false`、
`server-port=25615`、`enable-rcon=true`、`rcon.port=25616`、`level-name=world`、`max-tick-time=-1`、
`view-distance=4`、`difficulty=peaceful`。最终 jar 放入 `server-1152/mods/`，删除旧 world/config/DB/日志后
以 JDK 8 启动：`java -Xmx2G -jar forge-1.15.2-31.2.57.jar nogui`。

最终运行日志 `scratch\impl-1152-forge\server-1152-run10.log` 关键行：

```
[mixin/]: SpongePowered MIXIN Subsystem Version=0.8.2 ... Env=SERVER
[mixin/]: Successfully loaded Mixin Connector [io.github.codfish789.unilogin.forge.mixin.UniLoginMixinConnector]
[UniLogin/]: UniLogin log redaction filter installed on 8 appender(s)
[DedicatedServer]: Done (11.385s)! For help, type "help"
[UniLogin/]: UniLogin config: config: created default configuration at config.json
[UniLogin/]: UniLogin 1.0.0 started: storage=SQLITE status=OK
```

- fresh `config/unilogin/config.json` 实测默认值：`protocol.isolationMode="lockdown"`、
  `chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`authTimeoutSeconds=60`。
- 无 `unilogin:void` 维度注册/创建/报错日志（`Registered dimension` / `Preparing start region ... unilogin:void` /
  `unilogin:void` 出现次数均为 0）。
- RCON 实测：`unilogin help` → 完整帮助文本；`unilogin reload` → `Configuration and language files reloaded.`
  （配置改写后 reload 实际改变新会话行为）。1.15.2 RCON `CommandSource` 名为 `Recon`，已在命令控制台判定中处理。
- 已知噪声：登录时 Forge 自身 `ArgumentTypes` 报 `Could not serialize ModIdArgument/EnumArgument`（Forge 1.15.2
  内置命令参数类型未同步客户端；非 UniLogin 代码路径，不影响功能）。
- 正常停服（RCON `stop`）日志：`UniLogin stopped`、`All chunks are saved`。

## 5. 真实服务端 Raw E2E（最终 jar + fresh world/config）

所有脚本位于 `scratch\impl-1152-forge\client\`（由 1.16.5 脚本适配 `version:'1.15.2'`/端口；不安装客户端 Mod）。
结果 JSON 在 `scratch\impl-1152-forge\results\` 与 `scratch\impl-1152-forge\*.json`，日志在
`scratch\impl-1152-forge\logs\`。

### 5.1 加密协议全流程（raw full）— **23/23 PASS**

`node unilogin-e2e-1152.js --port 25615 --user RawFinal1152A --password <一次性测试密码> --scenario full --preferred 0 --label final-full`
→ `=== RESULT label=final-full PASS steps=23 failed=0`；证据：`results\final-full-2026-12-24T18-54-58-337Z.json`、
`logs\client-final-full-2026-12-24T18-54-58-337Z.log`。
覆盖：S2C Challenge（`wire 01 554c474e 0001 01`，RSA 公钥 294 B、nonce、ttl/timeout/attempts/密码规则/标题/welcome）、
C2S ClientHello（`11 554c474e 0001 11`）、ModeState/OpenGui、ModeSwitch(CHAT)、AuthSubmit LOGIN（未知账号→
ERR_NOT_REGISTERED(2)+轮换）、REGISTER→OK(PASSWORD)、正确/错误密码（ERR_INVALID_PASSWORD(1)+remaining=2+
轮换）、重试正确→OK；`title CLEAR` + 空 `ACTIONBAR` 与绿色确认行。

### 5.2 无客户端聊天命令路径 — **26/26 PASS**

`node command-e2e-1152.js --port 25615 --user CmdFinal1152A --label final-cmd` →
`=== RESULT label=final-cmd scenario=main PASS checks=26 failed=0`；证据：
`results\command-final-cmd-main-2026-12-24T18-55-11-525Z.json`、`logs\command-final-cmd-main-*.log`。
覆盖：原版客户端 1 条短 guide（未注册只 `/register`）、`/register`、`/login`、`/changepassword`、`/logout`
（单条 `[UniLogin] Logged out. /login <password> or /login gui`）、`/unregister` 默认禁用拒绝、已登录重复
`/login`/`/register` 拒绝、`/unilogin help`、非 OP `/unilogin info` 无权限、无占位符泄露。

### 5.3 聊天 `/login` 第 3 次错密 → KICK 25 + disconnect — **8/8 PASS**

`node command-e2e-1152.js --port 25615 --user FailFinal1152A --scenario fail3 --label final-fail3` →
`=== RESULT label=final-fail3 scenario=fail3 PASS checks=8 failed=0`；证据：
`results\command-final-fail3-fail3-2026-12-24T18-55-28-110Z.json`、`logs\command-final-fail3-*.log`。
- 第 1/2 次错密：`Incorrect password.` + 新 Challenge（`remainingAttempts=2/1`），无 KICK、无断开；
- 第 3 次错密：`S2C unilogin:auth` 收到 **`05 554c474e 0001 05 0019 0000000000000000`**（KICK，reason=0x19=25
  `ERR_TOO_MANY_ATTEMPTS`）+ `kick_disconnect` 本地化原因 `Too many failed password attempts. Connection closed.`；
  连接关闭。修复位于 `AuthManager` chat 错误路径：`ERR_INVALID_PASSWORD && s.remainingAttempts == 0` 在通用
  `terminal` 分支之前处理（参考 1.19.4-Forge `ec3442f`；不复制 1.20.1-Forge 的不可达分支缺陷）。

### 5.4 防顶号（Mixin `processLoginStart` HEAD + `preJoinReject`）— **4/4 PASS**

`node probe-dup-1152.js` → `RESULT PASS steps=4`；`scratch\impl-1152-forge\dup-probe-result.json`。
A 到达 Play 后同用户名 B 登录：B 未到 Play，登录阶段 disconnect
`This account is already online on another connection. This connection was refused.`；A 保持在线未被踢。
（同时证明 dedicated server 上 Mixin 连接器/refmap 实际生效。）

### 5.5 新 UX 标准：title / 静态 subtitle / actionbar / 迟到 locale / chat / interval=0 — **26/26 PASS**

`node reminder-probe-1152.js` → `=== RESULT PASS checks=26 failed=0`；`scratch\impl-1152-forge\reminder-probe-result.json`。
脚本逐包记录 `title`（action 0=TITLE,1=SUBTITLE,2=ACTIONBAR,3=TIMES,4=CLEAR）与 chat；默认配置（title/10/lockdown）：

- **无 Mod / 无 ClientHello 的 vanilla 路径**（等待 2s 宽限后）：
  - 初始 chat guide 恰好 1 条：`[UniLogin] Not registered. Use /register <password> <confirm>`（无 `/login`、无周期 chat 提醒）；
  - `TIMES fadeIn=0 stay=1000000 fadeOut=0`；`TITLE "[ Register ]"`；`SUBTITLE "/register <password> <confirm>"`（无秒数/无 `·`）；
  - `ACTIONBAR "Time left: 58s · Attempts left: 3"`，每秒刷新 58→57→56→55（4 次/约 4s），attempts 真实=3；
  - **迟到 ClientSettings（真实 1.15.2 `settings` 包切换语言）**：`zh_cn` → `TITLE "[ 注册 ]"`、
    `SUBTITLE "/register <密码> <确认密码>"`、`ACTIONBAR "剩余时间：55 秒 · 剩余次数：3"` 三者同时切换；
    再切 `en_us` → 三者同时回英文（`[ Register ]` / `/register <password> <confirm>` / `Time left: 55s · Attempts left: 3`）；
  - `/register` 成功 → `CLEAR` + 空 `ACTIONBAR`，绿色确认；之后无 title/非空 actionbar 刷新；
  - `/logout` → 单条 `[UniLogin] Logged out. /login <password> or /login gui` + 重新显示 `TITLE "[ Login ]"`、
    `SUBTITLE "/login <password>"`、`ACTIONBAR "Time left: 60s · Attempts left: 3"`。
- **兼容客户端（ClientHello CHAT）**：同上 title/静态 subtitle/actionbar；`/register`→清除；`/logout`→Login
  title/actionbar(3)；错密 #1 → actionbar `Attempts left: 2`；错密 #2 → `Attempts left: 1`；正确 `/login` →
  清除 + `[UniLogin] Login successful. Welcome back!`；第二次 `/logout` → Login title + actionbar(3)；
  `/login gui` → `CLEAR` + 空 actionbar + 之后 GUI 打开期间无非空 actionbar 刷新（`empty bars=3`）。
- **`display=chat`（10s）**：仅初始 guide + 每 10s 单行短提醒，如
  `[UniLogin] /register <password> <confirm> (48s)`（`dt≈12040ms`）；全程 **0** 个 title/subtitle/actionbar 帧。
- **`chatReminderIntervalSeconds=0`**：仅 1 条初始 guide，全程 0 个 title/subtitle/actionbar 帧。
- 运行后脚本恢复 `title`/`10`/`lockdown` 并 reload。

说明：1.15.2 无 RGB 文本色，title 渐变为确定性多色 `TextFormatting` 调色板（DARK_AQUA→AQUA→BLUE→LIGHT_PURPLE，
括号 AQUA/LIGHT_PURPLE，全部加粗），符合"彩色渐变、加粗、非纯白"；subtitle/actionbar 用 legacy `&` 色码由
`Components.fromLegacy` 转 Component（数字 `&6&l` 金色加粗、标签 `&7` 灰）。**真实 1.15.2 客户端中的渲染
观感未实机验证（UNVERIFIED，见 §7）**。

### 5.6 `isolationMode=void`：1.15.2 未实现（受限例外）+ 显式配置 fail-safe 回退 — **8/8 PASS**

**结论**：Minecraft 1.15.2 **不支持数据包自定义维度**——`data/<ns>/dimension/*.json` + `dimension_type` 是
1.16+ 的 data-driven 格式；1.15.2 原版只认识写死的三个维度（`overworld/the_nether/the_end`），Forge 1.15.2 只有
Java `ModDimension` API。按"void 必须纯数据包、禁止 Java 注册服务端维度/禁止原版维度或远坐标冒充"的安全要求：
- 最终 jar **不包含** dimension JSON、`VoidDimension`/`VoidModDimension` 或任何 `ModDimension`/`DeferredRegister`/
  `DimensionManager` 注册代码；未使用原版维度或远坐标方案；
- `protocol.isolationMode` 默认恢复 **`lockdown`**；
- 显式 `isolationMode="void"` 被配置校验接受，但运行时 `RuntimeBridge.supportsVoidIsolation()=false` →
  **fail-closed 回退 lockdown + 单条 WARN**；不传送、不每 tick 重试、不刷屏。

真服证据（最终 jar + fresh world；`node void-probe-1152.js` → `PASS checks=8 failed=0`；
`scratch\impl-1152-forge\void-probe-result.json`、`server-1152-run10.log`）：
- fresh 默认配置 `isolationMode="lockdown"`；
- 写 `isolationMode="void"` + `/unilogin reload` → `Configuration and language files reloaded.`；
- 玩家加入后与宽限后：`data get entity <user> Dimension` = `0`（overworld）、`playerGameType` = `0`、位置
  `[240.5, 63, 222.5]` 与登录时完全一致（**未传送、未改成 spectator**）；
- lockdown 提醒照常：`TITLE "[ Register ]"`、`SUBTITLE "/register <password> <confirm>"`、
  `ACTIONBAR "Time left: 58s · Attempts left: 3"`；guide 恰好 1 条；
- 日志恰有 **1 条** `isolationMode=void is not available on Minecraft 1.15.2 ... falling back to lockdown`，
  无 `teleport target dimension unilogin:void` 重试、无 `Registered dimension unilogin:void` /
  `Preparing start region for dimension unilogin:void`；
- `/register` 成功、位置/模式不变、`CLEAR` + 空 actionbar；随后恢复 `lockdown` 并 reload。

**Timebox 记录（未进入最终代码）**：在确认 1.15.2 无 datapack 维度之前，曾原型验证 Forge 1.15.2 `ModDimension`
路线（`DeferredRegister<ModDimension>` + `RegisterDimensionsEvent` 中 `DimensionManager.registerOrGetDimension`
+ 自研 `VoidDimension` 空 `FlatChunkGenerator`）。该原型在 scratch 真服上 22/22 通过（真实进入 `unilogin:void`
id 2、SPECTATOR、UUID 确定性格点、17³ 全空气 4913 格、位置包每 tick 拉回且视角保留、双人 ≥512 格、`/register`
回原位/原模式、`/logout` 重进、`/login` 返回；日志见 `server-1152-run7.log` 与旧 `void-probe-result.json` 历史）。
**但按 2026-12-25 最新安全口径（void 必须纯数据包、禁止 Java 注册服务端维度），该实现已全部移除，不在最终
jar/提交中**；其 scratch 世界存档中遗留的 `unilogin:void` 维度登记已通过全新 world 清除（最终 run10 无相关日志）。

## 6. 停服、数据库与审计脱敏实测（最终 run10）

RCON `stop` 后：进程退出；日志 `UniLogin stopped`、`All chunks are saved`；
- `config/unilogin/` 仅剩 `unilogin.db`（77,824 B；`-wal`/`-shm` 已在正常停服 checkpoint 后消失）与 `config.json`；
- SQLite 表：`unilogin_accounts`、`unilogin_ip_bans`、`unilogin_meta`、`unilogin_pending_restore`（+ `sqlite_sequence`）；
  6 个一次性测试账号（`auth_source=OFFLINE`）、`pending_restore=0`、`ip_bans=0`；
  所有 `password_hash` 均为 `$unilogin$bcrypt-sha256$12$...`（无明文/无空密码）；
- `logs/unilogin-audit.log`：24 行 JSONL；`server-1152-run10.log` 与 `logs/latest.log` 均**不含**测试密码明文与
  `$unilogin$` 哈希；审计日志不含密码/哈希/盐/密钥/令牌；
- 审计含 `ADMIN_CMD`（reload 等）、`LOGOUT`、`LOAD` 等事件；测试账号/密码均为一次性测试数据，仅在 scratch。

## 7. 未验证项 / 已知限制（UNVERIFIED，不得据本文宣称通过）

1. **真实 Minecraft 1.15.2 客户端未启动**：GUI 标题/眼睛图标绘制/tooltip/Time+Attempts 位置/854×480 布局/
   Esc 与 Tab/Enter/断线按钮；title 的 `TextFormatting` 多色渐变观感；actionbar 实际 overlay 渲染；聊天
   `[Window login]` 可点击性；客户端本地交互封锁（`ClickInputEvent` 等）与本地移动封锁（`FrozenMovementInput`）
   的真实输入行为；REAUTH GUI 等 —— 本分支 1.15.2 环境无真实客户端/无显示会话可用，仅完成编译、静态 wiring 与
   服务端 raw 包级验证（title/subtitle/actionbar 字节内容均已在真实服务端抓包确认）。
2. **Tab 补全 Mixin 运行时**：仅静态 wiring/目标方法/refmap/启动加载无报错；未用 raw 客户端发送真实
   `tab_complete` 包验证（防顶号 4/4 已证明 Mixin 管线在 dedicated server 生效）。
3. **真实客户端 ghost 保护/方块 resync 行为**：服务端 resync（`SChangeBlockPacket` 目标+六邻、
   `SSetSlotPacket`）与取消逻辑已编译并有策略测试；未在真实 1.15.2 客户端观测挖掘/放置预测与 ghost。
4. **authTimeout 超时踢出、`/unilogin register|info|...` 异步管理命令 RCON 回复、`pending_restore`/
   `safeSpawn`/`inventoryBackup` 运行时路径、自动升级旧 bcrypt、`binduuid/migrate/purge` 真服副作用**：
   core 单测覆盖（如适用），未在 1.15.2 真服逐项操作；RCON 仅实测同步 `help`/`reload`（1.15.2 RCON 在命令
   返回后立刻取缓冲，异步命令回复不保证随响应返回）。
5. **`online-mode=true` 真实正版认证、TrueUUID 真实上游、Bungee/Velocity 代理、LAN/单人世界**：未联调；
   代理模式按代码 fail-closed（IP 功能禁用，单测覆盖 `ForgeBridgeProxyTest`）；TrueUUID 反射 SPI 仅单测。
6. **MySQL / MariaDB / PostgreSQL 真实连接**：仅 SQLite 真服实测 + H2 单测；其余 JDBC 代码/DDL 随包，
   **UNVERIFIED**。
7. **`isolationMode=void`**：**未实现（受限例外）**——1.15.2 无 datapack 自定义维度，且不允许 Java 注册维度/
   原版维度冒充；默认 `lockdown`，显式 `void` 安全回退 `lockdown` + WARN。故 void 的 spectator/空维度/回传/
   重连兜底等在最终产品中**不提供**，仅保留 defensive 代码与 core 策略单测；`lockdown` 为 1.15.2 实际隔离方式。
8. **跨版本/跨加载器互连**：按契约不承诺；本分支只验证自身 1.15.2 Forge 服务端 + raw 1.15.2 协议客户端。
9. **字体缺字**：actionbar/subtitle 的 10 语种本地化标签在 1.15.2 默认字体下的实际字形未在真实客户端核对
   （如中文/日文/韩文/俄文；1.15.2 默认字体含 Unicode 页，理论可显示，但未实机确认）；未使用 emoji/特殊符号
   （分隔符统一 `·`，中文全角冒号），降低缺字风险。

## 8. 1.15.2 特有适配与偏差（相对冻结契约与 1.16.5 参考）

1. **工具链**：Gradle 4.9 + FG 3.0.197 + JDK 8 + Forge 1.15.2-31.2.57 + snapshot `20200514-1.15.1`（1.16.5 为
   Gradle 7.6.4 + FG 5.1.77 + official）。Gradle 4.9 无 `tasks.named`，`javadoc` 配置改用 `tasks.withType(Javadoc)`。
2. **Mixin**：1.15.2 Forge 自带 Mixin 0.8.2；目标为 `ServerLoginNetHandler.processLoginStart` /
   `ServerPlayNetHandler.processTabComplete`，手写 refmap 映射到 SRG `func_147316_a` / `func_195518_a`；
   `-proc:none`；manifest `MixinConnector` 实测被 Forge 1.15.2 加载（日志 `Successfully loaded Mixin Connector`）。
3. **网络**：SimpleChannel 仅接收；发送用原生 `SCustomPayloadPlayPacket`/`CCustomPayloadPacket`；
   客户端 `ClientPlayNetHandler.sendPacket` + `getNetworkManager().closeChannel`。
4. **命令**：`FMLServerStartingEvent#getCommandDispatcher` 注册；`CommandSource.sendFeedback/sendErrorMessage`；
   1.15.2 RCON 源名称 `Recon`；控制台/RCON 判定要求无实体、主世界、位于出生点角落或原点（命令方块 +0.5 被排除）。
5. **文本/UI**：`appendSibling`；`Style` 可变 + 仅 `TextFormatting`（无 RGB → 多色 `TextFormatting` 渐变）；
   `Screen`/`TextFieldWidget`/`Button`/`renderTooltip` 无 MatrixStack；`IReorderingProcessor` 不存在，改为
   `setTextFormatter` 字符串掩码；`Minecraft.currentScreen/displayGuiScreen`、`sendStatusMessage`。
6. **服务端 API**：`DimensionType.byName/getKey`（替代 `RegistryKey`）；`getServerWorld/teleport/setGameType、
   interactionManager.getGameType`；`getPlayerIP/getUniqueID`；`PlayerInventory.write/read`；
   `openContainer/container`；`Vec3d/setMotion`；`isServerInOnlineMode/getPublic/getServerOwner`；
   `STitlePacket.Type.ACTIONBAR` 实现 actionbar；`getLanguage()` 无公开访问器 → 反射读 `language`/SRG
   `field_71148_cg` 供 `onLocaleUpdate`（迟到语言刷新）。
7. **日志**：全部用 Log4j2 API（Forge 1.15.2 运行时 log4j2 2.15.0）；`LogRedaction` 在真服安装 8 个 appender。
8. **打包**：FG3 原生 `jar` + `reobfJar`（无 Shadow）；扁平合并且 `transitive=false`；不带入旧 slf4j-api；
   不重定位（sqlite native 依赖固定包名）。实测 SQLite 驱动在 1.15.2 模块/类加载器下工作。
9. **`authDeadline`/提醒刷新**：`ReminderStyle` 采用 wall-clock 毫秒到期（每秒刷新），Challenge 轮换不重置
   截止时间；迟到语言切换触发整组 title 重发（`titleLocale` 跟踪），非仅 actionbar。
10. **客户端本地移动封锁**：1.15.2 无 `MovementInputUpdateEvent`，采用替换 `movementInput` 为冻结
    `MovementInput`（`func_225607_a_` 清零 WASD/jump/sneak），解锁恢复原对象；服务端另在每 tick 对
    `unilogin:void` 锚点做位置拉回（保留 yaw/pitch）；lockdown 仍为原位置锚点（0.08 容差）。
11. **toml 元数据**：`mods.toml` 使用 `${loader_version_range}` 等占位符（`[31,)`、forge `[31.2,)`、
    minecraft `[1.15.2,1.16)`），pack_format 5。
12. **未修改**：`docs/contracts/*` 原样副本；Protocol 1 线缆字节、Schema 1 DDL、API 1.0.0 签名、配置既有默认值
    （`authTimeoutSeconds=60` 等）未改；仅新增 1 个 i18n 键（`unilogin.reminder.actionbar`，共 167 键），
    更新 subtitle 两键文案（10 语种）。

## 9. 复现步骤（scratch 全路径）

```powershell
# 构建 + 测试
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'
cd D:\Project\UniLogin-worktrees\1.15.2-Forge
.\gradlew.bat --console=plain clean build

# 服务端（已安装于 scratch；全新 state 时删除 world/config/logs 后启动）
cd D:\Project\UniLogin-scratch\impl-1152-forge\server-1152
Copy-Item ..\..\..\UniLogin-worktrees\1.15.2-Forge\build\libs\UniLogin-1.0.0-1.15.2-Forge.jar mods\ -Force
& 'C:\Program Files\Java\jdk1.8.0_503\bin\java.exe' -Xmx2G -jar forge-1.15.2-31.2.57.jar nogui

# Raw E2E（另一终端；一次性用户名/密码）
cd D:\Project\UniLogin-scratch\impl-1152-forge\client
node unilogin-e2e-1152.js   --port 25615 --user RawFinal1152A  --password <test-pw> --scenario full --preferred 0 --label final-full
node command-e2e-1152.js    --port 25615 --user CmdFinal1152A  --label final-cmd
node command-e2e-1152.js    --port 25615 --user FailFinal1152A --scenario fail3 --label final-fail3
node probe-dup-1152.js
node reminder-probe-1152.js
node void-probe-1152.js
node rcon-1152.js "unilogin help"
node rcon-1152.js "unilogin reload"
node rcon-1152.js "stop"
```

关键证据：`scratch\impl-1152-forge\final-clean-build2.log`、`server-1152-run10.log`、`server-1152-run10.err.log`、
`reminder-probe-result.json`、`void-probe-result.json`、`dup-probe-result.json`、
`results\final-full-*.json`、`results\command-final-cmd-main-*.json`、`results\command-final-fail3-*.json`、
`logs\client-final-*.log`、`logs\command-final-*.log`。

## 10. 结论

- **构建**：真实 `./gradlew clean build`（JDK8）通过 **66/66 tests**，产出唯一 Universal Jar
  `UniLogin-1.0.0-1.15.2-Forge.jar`（21,288,662 B，SHA-256 `0b81811d…`，major 52，无 MC/Forge/Mixin shade）。
- **真服**：Forge 1.15.2-31.2.57 dedicated server 正常启动/停服，Mixin connector、日志脱敏、SQLite WAL、
  fresh 默认配置、RCON help/reload 均实测。
- **核心/安全/UX**：raw full 23/23、command 26/26、fail3 8/8（KICK25+disconnect）、防顶号 4/4、
  title/静态 subtitle/actionbar + 迟到 ClientSettings 三件套刷新 + chat/0 提醒 26/26、void 显式回退 8/8；
  数据库全为 BCrypt-SHA256 cost12，日志/审计无密码/哈希泄漏。
- **未实现/受限**：`isolationMode=void`（1.15.2 无 datapack 自定义维度；禁止 Java 注册维度；默认 lockdown，
  显式 void → fail-closed lockdown + WARN）；真实 1.15.2 客户端 GUI/渲染/ghost/本地封锁未实机验证 —— 均已在
  §5.6/§7 如实列出，不宣称通过。
- **task-138 P0/P1 hotfix（2026-12-26，§11）**：事件可取消性审计与安全兜底（onTarget 清 target + 每 tick 全维度
  清扫、空点击/容器/睡眠 fallback、客户端 isCancelable 守卫）、锚点落地 `safeLockAnchorY`、重连 reset 核实、
  Netty/主线程同步审计；66/66 tests；真服 hotfix probe **37/37** 与回归 23/23+26/26+8/8+4/4+26/26+8/8 全通过。
  真实 1.15.2 客户端仍未实机验证（见 §11.9）。


## 11. task-138 P0/P1 hotfix（2026-12-26，最终 clean build + 真服 raw）

触发：1.13.2/1.8.9/1.16.5/1.7.10 真客户端与审计暴露同源缺陷；lead 扫描本分支 `ForgeEvents.onTarget`、
`ClientEvents.onLocalInteract` 等。基线 commit `43e227f`（54 tests，lockdown-only）。hotfix 提交即本文件所在
commit（父 `43e227f`）。最终 clean build：**66 tests / 17 classes，0 fail/error/skip**；
jar `UniLogin-1.0.0-1.15.2-Forge.jar` **21,288,697 B**，SHA-256
**`2A71C8B0523CDEFFE7CB86038BFC78566DA87B3BF2147F33017EE2EF428C1086`**（证据 `hotfix-cleanbuild1.log`）；
jar 新增 `core/protection/SafeLockAnchor.class`（纯 Java），仍无 `net/minecraft*`/`net/minecraftforge*`/
`org/spongepowered*`、无 `data/`/dimension JSON、无任何 `ModDimension` 注册代码。

### 11.1 Forge 31.2.57 事件 `@Cancelable` 实测（`javap -v`，mapped jar + `eventbus-2.2.1-service.jar`）

说明：Forge 1.15.2 的 `eventbus-2.2.1-service` 中 `Event.isCancelable()` 基类返回 false，
`EventSubclassTransformer`（ModLauncher plugin）在真实运行时为 `@Cancelable` 类覆写 `isCancelable()=true`；
`Event.setCanceled(true)` 对非可取消事件抛 `UnsupportedOperationException`（已反编译确认）。
普通 JUnit JVM 没有该 transformer，因此单测矩阵断言的是 **注解**（`@Cancelable` 存在性）；真服 E2E 证明运行时
取消确实生效（锁定玩家 torch-break/stone-place 被取消 + resync；`/logout`/`/login` 正常）。

| 事件 | @Cancelable | 我们的处理（task-138 后） |
| --- | --- | --- |
| `LivingSetAttackTargetEvent` | **否** | 不再 cancel；`onTarget` 清 `attackTarget`/`revengeTarget`/`attackingPlayer`/`lastAttackedEntity` + 寻路；`onServerTick` 每 tick 对**所有维度已加载 Mob** 清指向 locked 玩家的引用；认证后不处理 |
| `PlayerInteractEvent` 基类 / `RightClickEmpty` / `LeftClickEmpty` | **否**（Empty 仅客户端） | 不 cancel、不设 cancellationResult（无预测可取消）；`onInteract` 在 `cancel(event)==false` 时直接 return |
| `PlayerInteractEvent.LeftClickBlock` / `RightClickBlock` / `RightClickItem` / `EntityInteract` / `EntityInteractSpecific` | 是 | `cancel(event)`（先 `isCancelable()`）→ `setCancellationResult(FAIL)` + block resync（pos!=null）+ inventory resync |
| `PlayerContainerEvent` / `Open` / `Close` | **否** | `Open`：不再 cancel；立即 `closeContainer()` + `resyncInventory`，并 `server.execute` 下一 tick 再关一次 + resync；`enforceLock` 每 tick 也关闭非 `container` 的 `openContainer` |
| `PlayerSleepInBedEvent` | **否** | 仅 `setResult(PlayerEntity.SleepResult.OTHER_PROBLEM)`；不调用 setCanceled |
| `LivingAttackEvent` / `LivingHurtEvent` / `LivingDamageEvent` | 是 | `cancel(event)`（存在性由审计单测固定） |
| `LivingEntityUseItemEvent.Start` / `Tick` | 是（`Stop` 是，基类/`Finish` 否） | 仅注册并 cancel Start/Tick |
| `BlockEvent.BreakEvent` / `EntityPlaceEvent` | 是 | cancel + block resync + inventory resync |
| `ItemTossEvent` / `EntityItemPickupEvent` / `EntityMountEvent` / `EntityTravelToDimensionEvent` / `AttackEntityEvent` | 是 | cancel（+ inventory resync / internal-teleport bypass） |
| `ServerChatEvent` / `CommandEvent` | 是 | cancel（未认证聊天/非白名单命令） |
| `InputEvent.ClickInputEvent`（客户端） | 是 | 经 `cancelLocal`（`isCancelable()` + catch UOE），并 `setSwingHand(false)` |
| `TickEvent.*` / `PlayerEvent.*` / `ClientPlayerNetworkEvent.*` | 否（不取消） | 只读/驱动；`onServerTick` 内做 mob sweep 与 locale 读取 |

`ForgeEvents.cancel(Event)` 改为 `private static boolean`：`!event.isCancelable()` → false；try
`setCanceled(true)` catch `UnsupportedOperationException` → false；所有服务端取消均走它。
`ClientEvents.cancelLocal(Event)` 同构；`onLocalInteract` 仅当 `cancelLocal(event)` 为 true 才
`setCancellationResult(ActionResultType.FAIL)`；`onInteractionKey`/`onLocalAttack` 改走 `cancelLocal`。
`EventCancelabilityAuditTest`（4 tests）固定：可取消/不可取消注解矩阵、`LivingSetAttackTargetEvent.setCanceled`
抛 UOE 的前提、`cancel()` 对非可取消返回 false 不抛、对 `isCancelable()=true` 的（模拟运行时 transformed）事件
真正取消、`onTarget(null,null)` 不抛、以及源码级断言（onTarget 不含 `cancel(` 且清 target/anger/寻路；
sweep 覆盖 `server.getWorlds()`+`getEntities()`；Open/Sleep 无 cancel 调用、有 closeContainer/resync 与
OTHER_PROBLEM；`onInteract` 在 `!cancel` 时 return；客户端仅 `cancelLocal` 调用 setCanceled；LoggedIn/Out 调
`ClientState.reset()`）。

`LivingSetAttackTargetEvent` 的 1.15.2 对应字段：`MobEntity.attackTarget`（`getAttackTarget/setAttackTarget`）、
`LivingEntity.revengeTarget`（`getRevengeTarget/setRevengeTarget`，≈lastHurtByMob）、`LivingEntity.attackingPlayer`
（protected；dev `attackingPlayer` / SRG `field_70717_bb`，反射清空，≈lastHurtByPlayer）、
`LivingEntity.lastAttackedEntity`（`getLastAttackedEntity/setLastAttackedEntity`）；`onTarget` 还会
`PathNavigator.clearPath()`。1.15.2 无通用 `Angerable`（蜜蜂用 `BeeEntity.setRevengeTarget` 维护 anger，清 revenge
即清其目标）。`noteTargetClear` 日志限速 1 条/秒，内容不含玩家敏感信息。

### 11.2 P0 真服 raw 证据（`hotfix-probe-1152.js` A 段；最终 jar，`server-1152-hotfix-run3.log`）

测试环境：Forge 1.15.2-31.2.57 dedicated、JDK8、`difficulty=normal`、`allow-flight=false`、
`spawn-monsters=true`、`online-mode=false`；世界出生点 `setworldspawn -128 72 -160`（负坐标）；因该种子
出生列在树内，E2E 用 RCON `fill -132 73 -164 -124 80 -156 air` + `fill ... 72 ... stone` 铺出 9×9 石平台
（清出 647 个方块）；`gamerule doMobSpawning false` 避免自然刷怪干扰，RSON `summon` 显式造怪。玩家无 ClientHello
（纯原版路径，lockdown）。

- 锁定玩家旁 `summon zombie ~2`、`skeleton ~-2`、`iron_golem ~3`；**6.5s 后 Health=20.0f**（无伤害）、未断线、
  无异常；服务端日志出现 **5 条** `UniLogin cleared AI/retaliation target of Zombie/Skeleton pointing at a locked
  player (LivingSetAttackTargetEvent is not cancelable)`；title `[ Register ]` / actionbar 正常。
- `/register` 认证后（清掉 iron golem，另召唤 zombie/skeleton 到身边）：**Health 20→17**（正常索敌/伤害）。
- 立刻 `/logout`：settle 1.2s 后 Health=19，再等 5.2s **Health=20**（期间无下降；回血），target-clear 日志
  7→8 条（重锁清掉了已有 target）；未断线/无异常。
- 再 `/login`：Health 20→17 再次受伤（正常索敌/伤害恢复）。
- 全程无 `UnsupportedOperationException`/`Exception ticking`/unexpected exception；玩家存活、RCON 正常。
（`hotfix-probe-result.json` A 段 10/10 PASS。）

### 11.3 P1 锚点落地（`safeLockAnchorY`）

实现：`core/protection/SafeLockAnchor.findSafeGroundY(startY,minY,ground,open)`（纯 Java，向下扫
`min(255,startY)..minY`，要求 `ground(y)` 且 `open(y+1)` 且 `open(y+2)`；返回 groundY 或 `NO_GROUND`）。
`RuntimeBridge.safeLockAnchorY` 默认返回原 y；`ForgeBridge` 用 1.15.2 真实方块 API 实现谓词：
`world.isBlockPresent` + `getBlockState`；ground = `Material.isSolid() && !isLiquid()` 且
`getCollisionShape(w,pos).getBoundingBox()` 精确为 [0,0,0]–[1,1,1] 全立方；open = 非 solid、非 liquid 且
碰撞形状为空（空气/草等）。`AuthManager.safeAnchorY` 在 4 处锚点捕获（`onRespawn`、`setupAnchorAndRestore`
初次 join、`relockAfterLogout`、leaveVoid）替换 `pos[1]`；无安全列/异常回退原 y。站立于完整地面时结果与旧
`posY` 相同（groundY+1==posY）；半空则落到 groundY+1。`enforceLock` 仍每 tick 清 motion/fallDistance/air/fire/
food、关容器；lockdown 位置拉回阈值保持 0.08。

单测 `SafeLockAnchorTest`（4 tests）：平地站立 Y 不变；半空/平台向下取最高安全面；需上方 2 格可通行且不向上扫；
无安全列/越界/null 回退哨兵；256+ 截断；脚在方块顶时 groundY+1==posY。
`CommandFlowTest.airborneLogoutAnchorsAtSafeGroundYTwoRoundsAndLoginRestores`：join/首轮/二轮 airborne（y=67.3/
68.4/70.2；FakeBridge safeAnchorY=64.0）`/logout` 后 `anchorY==64.0`（不是 67.3/68.4/70.2），x/z 保留；两次
`/login` 正常；锚点捕获不触发 teleport。

真服 raw（`hotfix-probe-1152.js` B 段，`server-1152-hotfix-run3.log`）：
- 地面基线 `Pos=[-127.5, 73.0, -159.5]`（平台 groundY=72 → anchor 73.0）。
- Round 1：认证后发送 `position` 包到 `y=77.0, onGround=false` → RCON 确认 airborne；`/logout` → 800ms 内
  RCON Pos 变为 **`[-127.5, 73.0, -159.5]`**（锚点=地面，不是 77）；随后 **13.5s** 每 60ms 发送锚点坐标
  `onGround=false` 包：未断线、无 kick、无 `was kicked for floating too long`、位置保持 73.0；
  actionbar 刷新 1→15 次（提醒持续）；`/login` → 回到 `[-127.5, 73.0, -159.5]`。
- Round 2：再次击退至 `y=77.5` → `/logout` → 锚点仍为 73.0；13.5s 同样不踢、位置不变、actionbar 15→29；
  `/login` 回 73.0。
- **负对照**：同一服、已认证（非锁定）玩家在半空 `y=+6` 连续 6.5s 发送 `onGround=false`（`dbg-float.js`）→
  收到 `kick_disconnect {"translate":"multiplayer.disconnect.flying"}`（约 66 包/3.5s 后被踢）——证明该服
  `allow-flight=false` 的 floating 检查确实生效，B 段 13.5s×2 不踢是锚点落地的真实效果。
（B 段 12/12 PASS。）

### 11.4 负坐标 lockdown 保护 / 认证后持久（C 段）

玩家 `Pos=(-127.5,73.0,-159.5)`；RCON `setblock -126 73 -160 minecraft:torch`（负 x/z 列，眼睛高度）；目标放置位
`(-125,73,-160)`（下方为石平台）。
- 锁定：`block_dig` START+STOP → 600ms 后 RCON `execute if block -126 73 -160 torch run seed` 仍返回 Seed（**火把还在**）；
  期间客户端收到 `block_change` 包 1→17（**resync**）；`give stone` + `block_place` → 目标格仍为空气（**未放置**）；
  玩家仍锁定、无断线、提醒继续。
- `/register` 认证后：`block_dig` → RCON 火把消失（**可挖**）；`block_place` → RCON 目标石出现（**可放**）。
- 断开→重连同用户名（锁定重连）：石仍在（**持久**，chunk 重新加载后 RCON 仍见 stone）；`/login` 成功、石仍在。
（C 段 11/11 PASS。）

### 11.5 重连 reset 审计与 hello/GUI/locale（D 段 + `ClientStateReconnectTest`）

客户端状态机核实结果（无需改逻辑，补测试固定）：`ClientState.reset()` 清 `phase/challenge/form/serverMode/
helloSent/deadline/remainingAttempts/retryUntil/errorKey/noticeKey/pendingId/pendingSince/pendingToken/
serverTitle/serverWelcome`；`onKick` 清 `helloSent=false, challenge=null, pendingId=0`、`phase=INCOMPATIBLE`、
`closeScreen()`；`ClientPlayerNetworkEvent.LoggedInEvent` → `reset()+ClientConfig.load()`；
`LoggedOutEvent` → `reset()`；`tick()` 在 `mc.player == null` 时若 phase!=DISCONNECTED 也 reset（兜底）。
`onChallenge` 在 `!helloSent` 时 `locale()` 现读当前语言 → `ProtocolCodec.clientHello(loc,
ClientConfig.preferredUiMode(), UniLoginMod.MOD_VERSION)` 并 `helloSent=true`（无缓存 locale 字段）。
`ClientStateReconnectTest`（3 tests）：reset 清全部字段；`onChallenge→helloSent=true` → `onKick` 清 hello/challenge
→ reset → 新连接首 Challenge **重发 hello**（helloSent 再次 true、phase CHALLENGE_READY、adopt 新 challenge/
remainingAttempts）；同连接后续旋转 Challenge 不重发/不丢 hello；源码断言 LoggedIn/Out/tick 兜底/onKick/首
Challenge fresh locale hello。
真服 raw（D 段）：`ClientHello(zh_cn, CHAT)` → title `[ 注册 ]`、subtitle `/register <密码> <确认密码>`、
actionbar `剩余时间：60 秒 · 剩余次数：3`；`/login gui` → 收到 `ModeState(0x02)` + `OpenGui(0x03)` + CLEAR +
空 actionbar；断开后第二次连接（同用户名）同样本地化 + `/login gui` 可用（服务端无残留状态）；无 ClientHello
客户端 `/login gui` → `[UniLogin] Window login is unavailable (no UniLogin client or incompatible protocol)...`，
不产生 OpenGui。（D 段 6/6 PASS。）
**真实 1.15.2 客户端（同 JVM kick→主菜单→重连）未实机验证**，见 §11.9；客户端 reset 由纯状态单测 + 源码审计
+ 服务端重连 raw 佐证。

### 11.6 线程 / Netty 同步审计

- 主源码 grep（`\.sync\(|\.await\(|\.join\(|Thread\.sleep|syncUninterruptibly|awaitTermination|CountDownLatch`）：
  仅停服路径有界阻塞 —— `AuditLog.close()` 的 `writer.join(3000)`、`AuthManager.shutdown` 的
  `authPool/cryptoPool.awaitTermination(3s)`、`Storage.close()` 的 `executor.awaitTermination(timeout)`；
  **主 tick / Netty 事件循环路径无任何 `.sync/.await/.join/Thread.sleep`**。
- `ForgeBridge.runOnMain`：`server.isOnExecutionThread()` 时内联，否则 `server.execute(task)`（非阻塞入队，
  不等待）。`AuthManager` 的异步存储/哈希回调统一 `bridge.runOnMain(...)` 回主线程；无 `CompletableFuture.get()`
  阻塞（grep 到的 `Optional.get()` 非 future）。
- `Network.handle`：`ctx.setPacketHandled(true)` 后全部逻辑在 `ctx.enqueueWork(...)`（主线程）执行，无 Netty
  IO 线程上同步等待主线程的调用。
- 1.15.2 分支不存在 1.8.9/1.13.2 的 `runSendOnEventLoop` 死锁模式；`/logout` 流程（storage 异步 → runOnMain →
  relock → 下一 tick）在真服 hotfix probe 中连续多轮 `/logout`→`/login`（含 D 段两次连接）全部成功，无卡顿。
- 未使用/替换 snooper、PlayerList；无相关兼容问题。
- 说明：`enforceLock`+mob sweep 每 tick 遍历所有世界已加载实体（仅在至少一个锁定玩家时）；大服负载未压测，已列
  为未验证/风险（§11.9）。

### 11.7 回归（最终 clean jar `0b81811d…`，真服 `server-1152-hotfix-run3.log`）

| 回归 | 结果 | 证据 |
| --- | --- | --- |
| hotfix probe（A/B/C/D + server） | **37/37 PASS** | `hotfix-probe-result.json`、`server-1152-hotfix-run3.log` |
| raw full（协议 23 步） | **23/23 PASS** | `results\hotfix-full-*.json` |
| command main（无客户端聊天 26 步） | **26/26 PASS** | `results\command-hotfix-cmd-main-*.json` |
| fail3（chat 第 3 错密 KICK25+disconnect） | **8/8 PASS** | `results\command-hotfix-fail3-*.json` |
| 防顶号 | **4/4 PASS** | `dup-probe-result.json` |
| reminder/title/locale/chat/zero | **26/26 PASS** | `reminder-probe-result.json` |
| void fallback | **8/8 PASS** | `void-probe-result.json` |

`hotfix-probe-1152.js` 也覆盖了：锁定玩家无 ClientHello 路径的 title/actionbar、`/logout` 重显 Login、
`/login` 清除；`/login gui` hello 路径与 no-hello 不可用提示。既有回归（full/command/fail3/dup/reminder/void）
在 hotfix 后重新实跑全部通过。

### 11.8 测试清单增量（66 = 54 + 12）

- `EventCancelabilityAuditTest`（forge，4）：注解矩阵（可取消/不可取消）、不可取消事件直接 setCanceled 抛 UOE、
  `cancel()` 安全返回、`onTarget` 不 cancel、清 target/revenge/attackingPlayer/lastAttacked/寻路、sweep 全维度、
  Open/Sleep/Interact 源码级安全、客户端 `cancelLocal` 守卫与 LoggedIn/Out reset 钩子。
- `SafeLockAnchorTest`（core.protection，4）。
- `ClientStateReconnectTest`（client，3）。
- `CommandFlowTest.airborneLogoutAnchorsAtSafeGroundYTwoRoundsAndLoginRestores`（1）。
- `CommandFlowTest` 原有 8、`AuthFlowTest`、`MixinWiringTest` 等 54 个既有测试全部保持通过。

### 11.9 task-138 新增未验证项 / 风险（仍如实标 UNVERIFIED）

1. **真实 1.15.2 客户端**：本次仍无真实客户端（无显示会话）；以下仅 raw/单测/源码级证据，**未实机**：
   客户端本地空点击事件不崩（`cancelLocal` isCancelable 守卫）、客户端本地移动封锁/交互封锁与重连后
   `helloSent` reset 的真实表现（`ClientStateReconnectTest` 纯状态 + 源码；服务端 raw 重连已过）、title/actionbar
   渲染、GUI 等（沿续 §7 第 1 条）。
2. **mob sweep 性能**：每 tick 遍历所有世界已加载实体（仅当有锁定玩家时）；未在大规模实体/玩家服压测；典型
   生存服可接受，但如实体极多可能增加 tick 成本（后续可改为仅附近 AABB 扫描或按需缓存）。
3. **铁傀儡**：空闲铁傀儡不会主动target玩家（未挑衅），本 E2E 仅验证其不造成伤害；未测试“玩家攻击铁傀儡后
   `/logout`” 的 anger 路径（1.15.2 铁傀儡无持久 anger 字段，依赖 revengeTarget；`onTarget`/sweep 清 revenge
   应覆盖）。
4. **1.15.2 蜜蜂 anger**：通过 `BeeEntity.setRevengeTarget` 覆盖清 revenge；未单独 summon 蜜蜂做 E2E。
5. **`attackingPlayer` 反射**：dev 名 `attackingPlayer` 与生产 SRG `field_70717_bb` 均覆盖；真服（SRG）E2E 的
   target 清理由 `getRevengeTarget`/`attackTarget` 主路径保证，`attackingPlayer` 清空为纵深；未单独构造
   “mob 只记 attackingPlayer 不记 revenge” 的场景。
6. **floating 检查**：raw 负对照（§11.3）已确认在本服 `allow-flight=false` 下会踢；真实客户端击退→`/logout`
   的精确时序（客户端发 onGround=true/false 的真实包流）未实机验证；B 段用 `onGround=false` 的锚点包做了更强
   压力（13.5s×2）。
7. **重连 reset 的客户端真机**：见第 1 条；raw 只验证服务端对同用户名第二次 hello/`/login gui` 的响应。


---

## task-161：zh actionbar 文案合规 sweep（2026-12-26）

- 依据 `UX_STANDARD.md`（zh actionbar 实际文本 `剩余时间：N 秒 · 剩余次数：N`）：
  - `zh_cn` `unilogin.reminder.actionbar` → `&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`；
  - `zh_tw` 同步 → `&7剩餘時間：&6&l{seconds}&r&7 秒 &8· &7剩餘次數：&6&l{attempts}&r&7`。
- 仅文案：不动 key 集/占位符/10 语种 parity（167 keys 不变）、GUI 字段标签
  `unilogin.gui.label.remainingAttempts`（不是 actionbar 文案）、行为/协议/默认值；`docs/contracts/` 冻结副本与
  `docs/UX_STANDARD.md` 主分支副本未改。
- 上文 task-65/task-138 记录里的 zh actionbar 文本已按 task-161 标准对齐（历史原始输出见 git 历史；旧措辞含「尝试」）。
- 测试：`I18nAndPasswordTest` 新增 zh_cn/zh_tw 模板+渲染字面断言（`剩余时间：49 秒 · 剩余次数：3` /
  `剩餘時間：49 秒 · 剩餘次數：3`）；`CommandFlowTest` 两处 zh 迟到 locale 断言改为 UX_STANDARD 措辞+空格正则；
  clean build **66/66 tests / 17 classes**，jar 21,288,662 B / SHA-256
  `2A71C8B0523CDEFFE7CB86038BFC78566DA87B3BF2147F33017EE2EF428C1086`。
- 真服 raw 重跑（`server-1152-hotfix-run4.log`，task-138 同平台/difficulty normal）：`reminder-probe-1152.js`
  **26/26 PASS**（vanilla 迟到 `settings zh_cn` 后 title+subtitle+actionbar 三件套刷新，实际 actionbar
  `剩余时间：55 秒 · 剩余次数：3`）；`hotfix-probe-1152.js` **37/37 PASS**（zh_cn hello 首帧
  `剩余时间：60 秒 · 剩余次数：3`）；旧 zh actionbar 文案已不在测试/文档期望中（GUI 标签、冻结契约、标准副本除外）。


## 12. task-207：1.15.2-Forge reauth 状态机同源修复（2026-12-26）

- **同源审计（sec-auditor task-204）**：`ClientState.onChallenge` 旧 `if (phase != Phase.AUTHENTICATED) phase=CHALLENGE_READY;`、`onModeState` 旧 AUTHENTICATED 守卫、`onOpenGui` 早退；与 1.20.1-Forge task-189 真客户端实证 / 1.13.2 task-159 同源。本分支无真客户端 harness，按同模板修复。
- **修复**：`onChallenge` 非 INCOMPATIBLE 总是 → `CHALLENGE_READY`；新增 `canOpenGui()` helper；`onOpenGui` 调度 try/catch；tick 防御分支 `AUTHENTICATED && challenge!=null → CHALLENGE_READY`；`onAuthResult` 的 `helloSent=false` 保持设计（auth 成功后 false，reauth 重发 hello → helloSent=true）；`onModeState` 在 CHALLENGE_READY 后设 CHAT_MODE/CHALLENGE_READY，reauth GUI → onOpenGui → GUI_OPEN。正常 auth/chat/GUI 不变。
- **单测**：新增 `ClientReauthStateTest` 3 tests（AUTHENTICATED→onChallenge→CHALLENGE_READY/locked true/attempts 3/canOpenGui；reauth GUI ModeState+onOpenGui→GUI_OPEN；CHAT ModeState→CHAT_MODE 且 `/login gui` 可开）；总计 **69 tests / 18 classes / 0 fail**。
- **clean build**：jar `UniLogin-1.0.0-1.15.2-Forge.jar` **21,288,697 B**，SHA-256 **`2A71C8B0523CDEFFE7CB86038BFC78566DA87B3BF2147F33017EE2EF428C1086`**，major 52；日志 `scratch\impl-1152-forge\final-clean-build-207.log`。
- **raw 回归**（最终 clean jar，真服 server-1152 port 25615/RCON 25616）：raw full **23/23**（`raw-full-207.txt`）、command main **26/26**（`cmd-main-207.txt`）、reminder **26/26**（`reminder-out-207.txt`）。真实客户端 **UNVERIFIED**（1.15.2 无 harness；静态/单测/raw 自证）。


## 13. task-233：1.15.2-Forge chat proactive-OK parser 补齐（2026-12-26）

- **真客户端实证（legacy-client task-223，旧 jar E0838AE6/9c1e630）**：1.15.2 chat `/register` 绿字、HUD 清、zombie hurt 17.0（server AUTHENTICATED），但客户端 `phase=CHAT_MODE/auth=false/locked=true/attempts=3/challenge=true`、W 40tick dist=0.0；`/logout`→Login HUD/CHALLENGE_READY locked；chat `/login`、`/l` 绿字但客户端仍 auth=false；GUI `/login gui` submit 路径 PASS。1.14.4 真客户端同路径 PASS（chatauth 26/27，唯一 l_alias 地形卡住）。
- **root cause**：1.15.2 `ProtocolCodec.parseAuthResult` 仍 `else if (action != LOGIN && action != REGISTER) throw malformed("OK with authMethod requires login/register action")`，无 `requestId==0 && action==0` 主动 OK（PROTOCOL §3.4/6，chat viaProtocol=false）放行 → 帧被 parser 拒/吞，`ClientState.onAuthResult` 不执行；1.14.4 已在 task-175/181 修，1.15.2 被 task-179 sweep 遗漏。
- **修复**：移植 1.14.4 放行：OK + authMethod 1..4 且 `requestId==0L && action==0` 接受；其它非法形状仍拒（action0+rid!=0+method1、OK method0 action0、OK remaining!=0xFF、非 OK method!=0、method>4）。新增 `ChatAuthResultAcceptanceTest` 4 tests（proactive parse→onAuthResult→AUTHENTICATED/locked=false/challenge=null；method1..4；GUI request-based 不回归；非法拒）。`ClientState.onAuthResult` 既有 proactiveOk 不改。
- **clean build**：**73 tests / 19 classes / 0 failures**；jar `UniLogin-1.0.0-1.15.2-Forge.jar` **21,288,697 B**，SHA-256 **`2A71C8B0523CDEFFE7CB86038BFC78566DA87B3BF2147F33017EE2EF428C1086`**，major 52。
- **raw 回归**（final jar，fresh world/config，真 1.15.2-31.2.57 服 port 25615/RCON 25616）：raw full **23/23**、command main **26/26**、reminder **26/26** PASS（`task233-full.txt`/`task233-main.txt`/`task233-reminder.txt`）。
- **真客户端复测（legacy-client task-234，新 jar ffd36e2 / 2A71C8B0…，1.15.2 harness）— PASS**：`chatauth 27/27 PASS`：chat `/register`→`AUTHENTICATED/auth=true/locked=false/ch=false/hello=false/attempts=255`，W 40tick **moved=7.939**；`/logout`→CHAT_MODE/auth=false/locked=true/challenge=true/hello=true/attempts=3 + Login HUD；chat `/login`→AUTHENTICATED，W **7.679**；`/l`→AUTHENTICATED，W **7.549**；旧 jar 的 `/login` 绿字后 +12tick 仍 CHALLENGE_READY/W=1.65 消失（立即 AUTHENTICATED）；`/login gui`→UniLoginScreen(registerForm=false)→submit→AUTHENTICATED，GUI logout→重开→submit PASS。`recon 12/13`：wrong1→2、wrong2→1、wrong3→DisconnectedScreen；同 JVM 重连→CHAT_MODE/hello=true/challenge=true/locked/attempts=3→`/login gui`→submit→AUTHENTICATED PASS；唯一 FAIL=`recon_hello_locale_zh`（harness LanguageManager 空，非产品）。**复测注意**：换 jar 时必须同时同步客户端源码（`ffd36e2` 的 `core/protocol/ProtocolCodec.java` → fg1152 client scratch 并 compile）；仅换 server jar 时客户端仍跑旧 parser，会复现旧 6 FAIL（非产品回归）。1.14.4 同轮仍 PASS（chatauth 26/27，唯一 `l_alias` 地形卡住；recon 12/13 同 locale harness）。证据 `client-e2e-legacy-oldforge\logs\evidence-task234\`（chatauth2 27/27、旧端源码失败轮 chatauth、recon、server stdout、ProtocolCodec-ffd36e2.java）、`REPORT-old-forge-1144-1152-client.md` task-234 节、`client-e2e\REPORT.md §0.16b`、截图 `preview20b-1.15.2` 17 张。UNVERIFIED 沿用：两版 zh/late、lockdown、9键/W+SPACE；meta 1.15.2 N/A。
