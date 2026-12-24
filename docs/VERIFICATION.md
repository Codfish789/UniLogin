# UniLogin 1.15.2-Forge — 验证记录（真实执行证据）

> 分支：`1.15.2-Forge`（orphan）；验证日期：2026-12-25（Asia/Shanghai）。
> 契约基线：`main@406c08b`（`docs/contracts/`，Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0）+ `docs/UX_STANDARD.md`
> （main `cfb350b`，含 2026-12-25 "最小标题 = actionbar" 澄清）。
> 本文只记录**实际执行**的命令与结果；未执行项在 §7 明确标为 UNVERIFIED。所有证据文件保存在
> 工作树之外的 scratch：`D:\Project\UniLogin-scratch\impl-1152-forge\`，不随仓库提交。

## 1. 验证环境与最终产物

| 项 | 值 |
| --- | --- |
| 最终源码提交 | 见本分支 `HEAD`（`feat(ux)` + `docs(verification)`；无未提交改动） |
| 最终产物 | `build/libs/UniLogin-1.0.0-1.15.2-Forge.jar`（`build/libs/` 仅此一个文件） |
| 大小 / SHA-256 | **21,281,459 B** / **`c0e03f4560155c0d39ad9193bb47a3198266ba6ce0b5cfbd1027a2a9a41da829`** |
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
`build/test-results/test/*.xml` 汇总：**54 tests / 14 test classes，0 failures / 0 errors / 0 skipped**。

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

## 3. 自动化测试（54/54 PASSED）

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
    `SUBTITLE "/register <密码> <确认密码>"`、`ACTIONBAR "剩余时间：55 秒 · 剩余尝试次数：3"` 三者同时切换；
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

- **构建**：真实 `./gradlew clean build`（JDK8）通过 **54/54 tests**，产出唯一 Universal Jar
  `UniLogin-1.0.0-1.15.2-Forge.jar`（21,281,459 B，SHA-256 `c0e03f45…`，major 52，无 MC/Forge/Mixin shade）。
- **真服**：Forge 1.15.2-31.2.57 dedicated server 正常启动/停服，Mixin connector、日志脱敏、SQLite WAL、
  fresh 默认配置、RCON help/reload 均实测。
- **核心/安全/UX**：raw full 23/23、command 26/26、fail3 8/8（KICK25+disconnect）、防顶号 4/4、
  title/静态 subtitle/actionbar + 迟到 ClientSettings 三件套刷新 + chat/0 提醒 26/26、void 显式回退 8/8；
  数据库全为 BCrypt-SHA256 cost12，日志/审计无密码/哈希泄漏。
- **未实现/受限**：`isolationMode=void`（1.15.2 无 datapack 自定义维度；禁止 Java 注册维度；默认 lockdown，
  显式 void → fail-closed lockdown + WARN）；真实 1.15.2 客户端 GUI/渲染/ghost/本地封锁未实机验证 —— 均已在
  §5.6/§7 如实列出，不宣称通过。
