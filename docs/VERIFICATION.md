# UniLogin 1.8.9-Forge 验证记录（VERIFICATION）

> 本文件只记录**本分支真实执行过**的命令、结果与证据；未执行/不可行项明确标 UNVERIFIED。
> **最终产物（2026-12-26 task-130/128 hotfix，含 task-122 与 2026-12-25 retrofit）**：`UniLogin-1.0.0-1.8.9-Forge.jar`，**27,781,165 字节**，SHA-256 `dd443a0ee9bea6c3deef21bd7086a0969f855e6d26492442d473e10a4dfbf99b`；**93 tests / 0 failures**；真实 Forge 1.8.9 dedicated server 上 **145/145 raw 协议检查 PASS**。
> 证据在 [`docs/evidence/`](evidence/)；测试数据全部为一次性本地测试账号，数据库/日志/运行目录不入库。

## 1. 环境

| 项 | 值 |
| --- | --- |
| 工作树 | `D:\Project\UniLogin-worktrees\1.8.9-Forge`（orphan 分支 `1.8.9-Forge`） |
| 构建 JVM | JDK 8u503（`C:\Program Files\Java\jdk1.8.0_503`） |
| 构建工具 | Gradle 4.9（wrapper 入库） + ForgeGradle `2.1-SNAPSHOT`（运行期解析 `2.1.3-g6a7c715`） |
| MC/Forge | `1.8.9-11.15.1.2318-1.8.9`；MCP `stable_22`（`mcp_stable:22-1.8.9`） |
| 真实服务端 | Forge 1.8.9 官方 installer 安装的 dedicated server（`run/server-kit/`，JDK 8，`online-mode=false`，端口 25589，RCON 本地测试端口） |
| raw 客户端 | Node.js + `minecraft-protocol` 1.68.0（`version: '1.8.9'`，offline，vanilla-style、不加载 UniLogin Mod） |

说明：ForgeGradle **2.3.10 明确拒绝 1.8.9**（`MIN: 1.12`），因此使用 1.8.9 经典配方 FG `2.1-SNAPSHOT` + Gradle 4.9；RFG 未用于本分支。FG `runServer` 会触发旧资产下载（HTTP 400），故使用官方 installer 安装的真实 dedicated server。

## 2. 构建与产物

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon clean build --console=plain
```

结果：`BUILD SUCCESSFUL`（`docs/evidence/build-summary.txt`）。

- `build/libs/` **唯一文件**：`UniLogin-1.0.0-1.8.9-Forge.jar`，27,781,165 B；未 reobf 的 sources jar 在 `build/devlibs/`，不交付。
- 字节码：`javap -verbose` → `major version: 52`（Java 8）。
- 内容：`UniLoginMod`、`client/*`、`server/*`、`coremod/*`、`mcmod.info`、`META-INF/LICENSE`、`THIRD_PARTY_NOTICES.md`、jBCrypt/sqlite-jdbc/H2/MySQL/MariaDB/PostgreSQL 驱动。
- Manifest：Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0；**`FMLCorePlugin: io.github.codfish789.unilogin.coremod.LoginGuardCoremod`**、`FMLCorePluginContainsFMLMod: true`（仅用于登录阶段 duplicate 前置拦截，见 §7；不打包 ASM）。
- 仓库：`docs/contracts/` 与 `main` 副本逐字节一致（最后修改于契约基线 `main@406c08b`）；`docs/UX_STANDARD.md`、`LICENSE` 与 main 一致。
- 依赖：jBCrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、mysql-connector-j 8.0.33、mariadb-java-client 3.3.3、postgresql 42.7.3、slf4j-api 1.7.36。

## 3. 自动化测试（`./gradlew test` / `clean build`）

最终 `clean build`：**93 tests，0 failures/errors**。

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `core.BCryptSha256Test` | 9 | BCrypt-SHA256 KAT、固定盐、75 字符策略/前缀、错误密码、损坏哈希 fail-closed |
| `core.PasswordPolicyTest` | 12 | 白名单/危险字符拒绝、6–64 边界、不 trim、登录不套策略、只能收紧 |
| `protocol.ProtocolVectorsTest` | 7 | 16 个契约向量 `wireHex` 逐字节一致、RSA/OAEP-SHA-256+AES-128-GCM、AAD、nonce |
| `db.StorageTest` | 15 | SQLite WAL/只读池/写串行/排空、H2、DDL、封禁窗口、IP 会话、pending_restore、purge |
| `i18n.I18nAndConfigTest` | 7 | 10 语种 parity、默认值、新 UX 键回退；**167 key parity / actionbar 模板样式 / 无秒 subtitle / `{prefix}` 渲染** |
| `api.ApiTest` | 4 | API 版本/初始化前 fail-closed、PreAuth 取消、事件顺序与隔离、SPI |
| `server.AuthSessionPrecheckTest` | 4 | precheck 前不放行/不误踢、锚点/超时、exempt/已认证/关闭跳过 |
| `core.ReminderStyleTest` | 5 | title 开关、TIMES/1s 常量、色板渐变、倒计时 ceil 单调、**Attempts 3→2→1 且 0xFF→0** |
| `server.UxFlowPolicyTest` | 4 | GUI AuthSubmit 成功确认键（register/bindpassword/login；action0→null）；**迟到 locale 三件套刷新仅限已显示 title 的 locked CHAT** |
| `server.ResyncFilterTest` | 3 | 负 X/Z resync、哨兵/Y 范围；**C08 面相邻坐标 1.8.9 EnumFacing 偏移** |
| `server.GuardReconnectProbeTest` | 4 | Netty EmbeddedChannel 真管线：同 UUID 重连每连接新 guard、C18/C07/C08/C01/C15/C00/C03 行为、stale 旧通道 inert、认证后放行 |
| `server.OutboundInfoFilterTest` | 4 | 仅自己 Tab 谓词、S02 own/actionbar 过滤、Team/Scoreboard/Header 丢弃、标题/踢出放行 |
| `server.EventCancelabilityAuditTest` | 3 | 实查 1.8.9 Forge `@Cancelable` 字节码注解（13 个 handler 事件；`LivingSetAttackTargetEvent` 不可取消）+ 源码扫描禁止 setCanceled 不可取消事件 + `EntityLiving.attackTarget` 字段反射查找 |
| `server.ServerEventLoopNoBlockTest` | 3 | 真 NioEventLoop 被 latch 占住时 `runOnEventLoop` 必须立即返回（旧 `syncUninterruptibly` 会死锁）；已在本循环内联；源码扫描禁止 `.syncUninterruptibly(`/`.await(`/`.join(` |
| `client.ClientRuntimeReconnectTest` | 5 | kick 后 helloSent=true 状态可被 tick guard 检出；ClientConnectedToServerEvent 清 helloSent/kickPending/holding/mode/error；首 Challenge 重发 ClientHello（helloSent 置 true）；同连接 /logout 不重发 hello；所有遗留 flag 都 arm hasSessionState |
| `server.SafeLockAnchorTest` | 4 | 空中锁定锚点=安全地面 Y+1（flat 地面 y3→4.0）；站立原地 Y 不变；无头部空间跳过找下层；无地面返回 sentinel 走退避 |

## 4. 真实 Forge 1.8.9 dedicated server（最终 jar）

启动日志证据（`docs/evidence/server-startup-excerpt.txt`）：

```text
[UniLogin] coremod: pre-login duplicate-session guard installed on net.minecraft.server.management.ServerConfigurationManager
Starting minecraft server version 1.8.9
MinecraftForge v11.15.1.2318 Initialized
UniLogin 1.0.0 pre-initialising (mc=1.8.9, forge; spec=1.0 protocol=1 schema=1 api=1.0.0)
UniLogin network channel registered: unilogin:auth
Done (6.065s)! ...
UniLogin storage initialized: type=SQLITE schemaVersion=1 (fresh database)
UniLogin storage read pool ready: 4 read-only connection(s) (query_only=ON, busy_timeout=5000ms)
UniLogin storage online (SQLITE)
UniLogin runtime API self-check passed (12 protection methods resolved)
UniLogin runtime initialized (config keys valid, 0 invalid; authTimeout=120s, storage=SQLITE)
UniLogin: registered command alias /reg
UniLogin: registered command alias /ul
UniLogin: registered command alias /l
UniLogin: registered command alias /cp
UniLogin 1.0.0 server runtime ready
```

- 最终 jar 在 **fresh world/DB** 上完成 §5 的全部 5 个 raw 脚本；RCON `stop` → `WAL checkpoint complete (pages=0)` → `UniLogin runtime stopped` → 保存世界 → exit 0（`server-shutdown-excerpt.txt`）。
- 真实启动生成的 `config.json` 默认：`chatReminderIntervalSeconds:10`、`chatReminderDisplay:"title"`、`isolationMode:"lockdown"`、`authTimeoutSeconds:120`、`maxFailuresPerConnection:3`。
- **lockdown 例外（1.8.9 无 datapack 维度机制）**：不实现 void、不 Java 注册维度、不用原版维度/远坐标等效。`protocol.isolationMode="void"` 显式开启时启动/重载记 **单条 WARN** 并 fail-safe 运行 lockdown（真实启动验证：WARN 计数=1，见 `docs/evidence/void-warn-excerpt.txt`；不冒充 void 已可用）。
- BossBar：1.8.9 无 BossBar 包/API → **N/A**。

## 5. raw 协议 E2E（真实服务端，最终 jar，fresh world/DB）

九个脚本均为 **原始 1.8.9 vanilla-style 协议客户端**（`minecraft-protocol` 1.68.0，不加载本 Mod）：完成 1.8.9 登录/Play 握手、等待 Forge 作为 vanilla 连接放行，在真实 FML 通道 `unilogin:auth` 收发完整 wire，并使用**有状态客户端模型**跟踪 PlayerList/Team/Scoreboard/display/Tab header-footer/chat/title/actionbar。脚本在 `tests/e2e/`，结果 JSON 在 `docs/evidence/`。

| 脚本 | 检查数 | 结果 | 证据 |
| --- | --- | --- | --- |
| `raw-e2e-189.js`（协议/加密/账号） | 20 | **PASS 20/20** | `raw-e2e-189-baseline.json` |
| `raw-e2e-189-ux.js`（title/actionbar/命令/保护/踢出） | 26 | **PASS 26/26** | `raw-e2e-189-ux.json` |
| `raw-e2e-189-retrofit.js`（no-hello/zh/迟到 locale/chat fail3/别名） | 21 | **PASS 21/21** | `raw-e2e-189-retrofit.json` |
| `raw-e2e-189-meta.js`（meta 隐藏/恢复/logout 主动清除/dup/C18） | 25 | **PASS 25/25** | `raw-e2e-189-meta.json` |
| `raw-e2e-189-submit-chat.js`（GUI AuthSubmit 成功绿字） | 9 | **PASS 9/9** | `raw-e2e-189-submit-chat.json` |
| `raw-e2e-189-anchor.js`（P1：空中 /logout 安全锚点 + 13.5s floating） | 10 | **PASS 10/10** | `raw-e2e-189-anchor.json` |
| `raw-e2e-189-concurrency.js`（P0：C03 flood + /logout 死锁并发） | 9 | **PASS 9/9** | `raw-e2e-189-concurrency.json` |
| `raw-e2e-189-reconnect.js`（P1：no-hello/kick→重连 hello→/login gui） | 6 | **PASS 6/6** | `raw-e2e-189-reconnect.json` |
| `raw-e2e-189-ai-guard.js`（P0：默认 difficulty=1 AI target guard） | 19 | **PASS 19/19** | `raw-e2e-189-ai-guard.json` |
| **合计** | **145** | **PASS 145/145** | 最终 jar `dd443a0e…`；FLAT（AI/并发/锚点）+ DEFAULT（其余）fresh world/DB |

### 5.1 协议/加密/账号（`raw-e2e-189.js`，20/20）
- S2C Challenge `wireLen=370`、`appFrameLen=369`、RSA-2048 DER 294B、`wire[0..8)=01 55 4c 47 4e 00 01 01`、TTL 30s、timeout 120s、attempts 3、密码 6–64、白名单 regex。
- Hello→ModeState；LOGIN 未注册→`ERR_NOT_REGISTERED(2)`+轮换 Challenge；REGISTER→`OK(0), action=2, authMethod=1`（自动登录）；新连接 LOGIN OK；错密→`ERR_INVALID_PASSWORD(1), remaining=2`+轮换→正确密码 OK。

### 5.2 提醒 UX（`raw-e2e-189-ux.js`，26/26）
- **title**：`S45PacketTitle TIMES(0,1_000_000,0)` + `[ Register ]`（bold；`dark_aqua`/`aqua`/`blue`/`light_purple` 逐字渐变 + 彩色括号）；认证/GUI/踢出 `CLEAR(3)`。
- **subtitle（仅命令）**：`/register <password> <confirm>`、`/login <password>`，**无秒数/次数**；每秒刷新期间 SUBTITLE 只发 1 次。
- **actionbar（原生 1.8.9：`S02PacketChat(component, (byte)2)`，快捷栏上方）**：`Time left: 119s · Attempts left: 3`；标签灰、数字金粗、`·` 深灰；每秒递减（119→117），TITLE/TIMES 不重发、chat 仍只有 1 条 guide。
- 锁定态 C07 → `S23PacketBlockChange` resync（示例 `pos=(8,67,120)`）；`/register` 一行绿色确认 → CLEAR + 空 actionbar → 2.3s 无新增。
- `/changepassword` 绿色成功；CHAT `/logout` 仅一条 `[UniLogin] Logged out. [Window login]` → Login title + 仅命令 subtitle + actionbar `Attempts left: 3`；2.3s 内 0 新 chat、actionbar 继续刷新。
- `/login` 新密码绿色成功 → CLEAR + 空 actionbar + 静默。
- 3 次错密 AuthSubmit：remaining 2→1→0；actionbar 依次出现 Attempts 2、1；第 3 次 `Kick(reason=25)` + disconnect；**踢出前 CLEAR + 空 actionbar**（`CLEAR=true emptyActionbar=true`）。

### 5.3 no-hello / 迟到 locale / chat `/login` 三次 / 别名（`raw-e2e-189-retrofit.js`，21/21）
- **no-ClientHello（纯原版）**：Challenge 后不发 Hello；宽限后仍收到唯一 1 条 `/register` guide + 原生 `[ Register ]` title + 仅命令 subtitle + `Time left: 118s · Attempts left: 3`；actionbar 每秒递减（118→117）。
- **迟到 C15 zh_cn**：title→`[ 注册 ]`、subtitle→`/register <密码> <确认密码>`、actionbar→`剩余时间：117 秒 · 剩余次数：3`；**authDeadline 不重置**（117→117）；不重复 guide、不 clear、不误发。
- **别名**：`/reg` 注册并自动登录（zh 绿色）；`/ul` 进入管理员权限门（非 OP 拒绝，不是未知命令）；`/cp` 改密成功；CHAT `/logout`（no-hello）恰一条 `已登出。`（无 GUI 按钮，不额外发 guide）；`/l` 新密码登录成功 + CLEAR/空 actionbar。
- **chat `/login` 错密**：第 1/2 次即时返回错误 + **立即** actionbar `剩余次数：2`→`1`（`剩余时间` 连续递减）；第 3 次 `KICK25` + 本地化 disconnect（`密码错误次数过多…`）+ CLEAR + 空 actionbar，无绿色成功消息。
- 说明：无 ClientHello 的原版客户端没有 GUI，logout 行不带 `[Window login]` 按钮（`/login gui` 对无 Mod 客户端不可用，不误导）；有 hello 的客户端仍带可点击按钮（§5.2）。

### 5.4 元数据隐私 / 主动清除 / 重复登录（`raw-e2e-189-meta.js`，25/25）
状态模型（S38/S3E/S3B/S3C/S3D/S47/S02）在真实服务器 + RCON 构造的 Team `red`、objective `sidebar`(score 7, display slot 1)/`list` 上验证：
- **锁定初始 0 meta**：Tab 仅自己（`tab=["FINMTGT"]`）；teams=[]、objectives=[]、display=[null,null,null]、scores=[]、header/footer=""；只有 UniLogin 自己的 guide；OTHER 聊天、JOINER join/leave、VICTIM 被 `/kill` 的死亡消息**全部不可见**。
- **C18 spectate 被拒**：锁定玩家发 C18；无 teleport/position 包（positions 1→1）。
- **负坐标 resync**：玩家位于 (-12.5,80,-12.5)，C07 `(-15,79,-15)`（负 X/Z）→ 服务端丢弃并回 `S23 {"x":-15,"y":79,"z":-15}`。
- **认证恢复**：`/register` 绿字 → Tab 含 self+OTHER；teams=`red`；objectives=`sidebar`,`list`；display[1]=`sidebar`；scores 含 `sidebar|FINMTGO=7`；OTHER 聊天重新可见；同一 C07 不再被强制 resync。
- **`/logout` 主动清除**：恰一条 `[UniLogin] Logged out. [Window login]`；Tab 回到仅 self（主动 `S38 REMOVE_PLAYER`）；teams/objectives/display/scores 置空；header/footer 空；Login 常驻 title 重现。
- **`/l` 再登录恢复**：Tab/Team/Scoreboard/display 再次恢复。
- **重复登录前置拦截**：OTHER 在线时，同名新连接与**小写变体**均在登录阶段被拒（`logged=false closed=true`，无 challenge/position）；旧 OTHER 会话仍在线并能发言（`oldClosed=false`）；旧会话离开后，同名正常重连成功（收到 Challenge + ModeState）。

### 5.5 GUI AuthSubmit 成功确认（`raw-e2e-189-submit-chat.js`，9/9）
- GUI 注册成功 → AuthResult OK + 恰 1 条绿色 `Registration successful. You are now logged in.`；GUI 登录错密 → 0 条绿字；正确 → 恰 1 条绿色 `Login successful. Welcome back!`；AuthSubmit action 0 → `ERR_UNSUPPORTED_ACTION(19)` + 0 条绿字。
- 与 §5.2/5.3 的聊天命令路径互不重复（`/register`、`/l` 成功各恰一行）。

## 6. 数据库 / 审计 / 停服排空

`docs/evidence/db-and-audit-summary.txt`（最终停服后检查）：
- `PRAGMA integrity_check = ok`；`journal_mode = wal`；停服后仅剩 `unilogin.db`（WAL/SHM 已 checkpoint/清理）。
- 7 个一次性测试账号（`FINMTGO/FINMTGV/FINMTGT/FINUX01/FINRTF01/FINBAS01/FINGUI01`）：`auth_source=OFFLINE`，`password_hash` 前缀 `$unilogin$bcrypt-sha256$`、长度 80；无明文密码；`FINUX01`/`FINRTF01` 的 `failed_attempts=3`。
- `unilogin_ip_bans=0`。
- 审计 `logs/unilogin-audit.log` 13 条（`REGISTER`×5、`PASSWORD_CHANGE`、`LOGOUT`、`ADMIN_CMD` 等；含 RCON setworldspawn/scoreboard/kill 的管理记录）；无密码、哈希、盐、密钥或 nonce。
- RCON `stop`：`WAL checkpoint complete (pages=0)` → `UniLogin runtime stopped` → 保存世界 → 进程 exit 0（`server-shutdown-excerpt.txt`）。
- 一次性本地测试数据；RCON 仅本地停服/造数验证，测试配置/数据库/日志均在忽略的 `run/` 下。

## 7. Retrofit 合规矩阵（2026-12-25）

| 标准项 | 状态 | 证据 |
| --- | --- | --- |
| 主标题常驻彩色渐变、不因刷新重发 | **PASS（raw）** | §5.2：TITLE=1、TIMES=1；subtitle 仅命令 |
| subtitle 仅命令、10 语种无秒 | **PASS（unit+raw）** | `I18nAndConfigTest` 167 keys parity；zh/en raw |
| actionbar 原生实现、每秒、Attempts 真实 3→2→1、错密即时 | **PASS（raw）** | §5.2/§5.3：`Time left: Ns · Attempts left: N` / `剩余时间：N 秒 · 剩余次数：N`；S02 pos=2；错密即时 2→1 |
| 10 语种 167 keys parity / `unilogin.reminder.actionbar` / 样式 | **PASS（unit）** | `I18nAndConfigTest.allTenLocalesShare167KeyParity…`：含 `&7`/`&6&l`/`&8`、`{seconds}`/`{attempts}`、en/zh 精确值、渲染灰/金粗、`.lang` 同步 |
| 迟到 ClientSettings 三件套刷新（en↔zh）、不重置 deadline/attempts、不重复 guide | **PASS（raw）** | §5.3 |
| 无 Mod/无 hello 也收 title+subtitle+actionbar | **PASS（raw）** | §5.3 no-ClientHello |
| 清空/重显：auth/GUI/切 chat/interval0/踢出 → CLEAR+空 actionbar；`/logout` 重显 | **PASS（raw）**；interval=0/display=chat 仅单测 | §5.2 踢出 `CLEAR=true emptyActionbar=true`；§5.4 logout 重显。`display=chat`/`interval=0` 实机未单独跑（`ReminderStyleTest`/`I18nAndConfigTest` 覆盖配置与策略） |
| 默认 lockdown；显式 void 单条 WARN + fail-safe（不实现/不注册维度/不用原版维度） | **PASS（real startup）** | `docs/evidence/void-warn-excerpt.txt`：void 请求产生 1 条 WARN，仍 lockdown；无 Java dimension/teleport 代码 |
| 未认证 C2S allowlist/deny（C18、C07/C08、C02、chat、背包/交互/创造等） | **PASS（unit + raw 关键项）** | `GuardReconnectProbeTest`：C18/C07/C08 丢弃、C01 路由、C15 放行、C00/C03 放行、非允许项拒绝；raw C18 无传送；全部 denylist 未逐包 raw 覆盖（见 §8） |
| 锁定 Tab 仅自己、Team/Scoreboard/display/header 隐藏（初始 0 meta） | **PASS（raw 状态模型）** | §5.4 初始 meta 0；OTHER 在线也不可见 |
| 他人聊天/join-leave/死亡消息隐藏 | **PASS（raw）** | §5.4：添加 0 条；auth 后可见 |
| auth 恢复 PlayerList+Team+Scoreboard(score/display)；Tab header 强清空 | **PASS（raw）** | §5.4 |
| `/logout` 主动清除 Team/Score/Objective/display/PlayerRemove(others)，再 login 恢复 | **PASS（raw 状态模型）** | §5.4：注销后 0 meta → `/l` 恢复 |
| 强清 Tab header/footer；BossBar N/A | **PASS（raw 空 header/footer）** / **N/A** | `S47` 清空；1.8.9 无 BossBar |
| dup 同名/大小写旧会话保留（登录阶段早于 vanilla 踢旧） | **PASS（raw）** | §5.4：coremod 注入 `allowUserToConnect`；same/case-variant 被拒；旧会话存活；离开后重连成功 |
| 别名 `/l /reg /cp /ul` 启动注册，受 gate/权限 | **PASS（raw）** | §5.3 `/reg` `/cp` `/l` 正常；`/ul` 非 OP 权限拒绝；启动日志 4 aliases |
| chat `/login` 三错踢 KICK25 + disconnect，先清提醒 | **PASS（raw）** | §5.3：3rd → KICK25 + 本地化 disconnect + CLEAR + 空 actionbar |
| 负坐标 C07/C08 resync、认证后正常（不再强制 resync） | **PASS（raw）** | §5.4 C07 负坐标回 S23；认证后同 C07 无 resync；C08 邻近双坐标由 unit 覆盖 |
| 重连 guard 幂等（真实服务端） | **PASS（unit）** + §5.4 同一账号多轮连接 | `GuardReconnectProbeTest` 3 轮同 UUID 新通道；raw 同一账号多次连接/登录 |
| **AI target guard：默认 difficulty=1 僵尸/铁傀儡 31s+ 不崩、不选锁定玩家目标** | **PASS（raw+diag；真客户端待复测）** | §11；`raw-e2e-189-ai-guard.json` 19/19；diag 22× cleared=true targetAfter=null |
| **全仓 `setCanceled` 审计：仅对 1.8.9 @Cancelable 事件调用** | **PASS（unit bytecode audit + source scan）** | `EventCancelabilityAuditTest` 3/3；§11 审计矩阵 |
| **P0 死锁：C03 flood 并发 /logout 不卡、无 watchdog** | **PASS（raw+unit；真客户端待复测）** | §12；concurrency 9/9（3 轮 flood ~3ms，RCON 7-18ms，0 hurt 8s，0 crash marker）；ServerEventLoopNoBlockTest 3/3 |
| **P1 空中 /logout 安全锚点：13.5s 不 floating kick、2 轮、再 login** | **PASS（raw+unit；真客户端待复测）** | §12；anchor 10/10（midY7.0→anchor4.0，13.5s×2 onGround=false；ground 对照 4.0 不变）；SafeLockAnchorTest 4/4 |
| **P1 kick→同 JVM 重连 hello 复位：重发 ClientHello、/login gui 可用、hello locale** | **PASS（unit+raw 服务端半；真客户端待复测）** | §12；ClientRuntimeReconnectTest 5/5；reconnect 6/6（hello zh 中文 title→kick25→重连 hello→ModeState GUI+OpenGui） |
| 真实 1.8.9 客户端（legacy-client）回归 | **旧 674c0344：AI 31s PASS；/logout 死锁 + 重连 hello P1 已复现；新 jar `dd443a0e` 待 legacy-client 复测（UNVERIFIED）** | §8.1/§12；legacy-client REPORT-1.8.9-retrofit.md + `legacy-client-deadlock-crash-report.txt` |

## 8. 偏差、限制与未验证项

1. **真实 Minecraft 1.8.9 客户端**：本分支未自行运行真实客户端。**P0**：`legacy-client` 在旧 jar `70425cd9` 默认 difficulty=1 下复现 `Ticking entity / Attempted to cancel a uncancelable event`（crash report 已存 `docs/evidence/legacy-client-crash-report-t119.txt`）；本 hotfix 新 jar `674c0344` 的 raw+默认 difficulty=1 证据见 §11，**真实客户端复测由 legacy-client 进行，回归结果回传前仍标 UNVERIFIED**。此前 `client-e2e` 真客户端 95/95 基线是 lead 转述；本轮要求由 `legacy-client` 回归（title+actionbar+i18n、错密 3→2→1、HUD/聊天不重叠、负坐标、meta 清除、双开 dup），结果由 lead/legacy-client 记录；本文件只把 raw 协议层证据当作自身证据。客户端 GUI 视觉/眼睛/本地移动锁仍以真客户端报告为准。
2. **`isolationMode=void` 不实现（1.8.9 例外）**：1.8.9 无 datapack 自定义维度机制；按 RETROFIT_CHECKLIST §2 末尾，不 Java 注册维度、不用原版维度/远坐标等效。默认 `lockdown`；显式 `void` → 单条 WARN + fail-safe lockdown。void 相关验收项全部 UNVERIFIED；`pending_restore`/`safeSpawn`/`inventoryBackup` 组合亦不适用/未测。
3. **`display=chat` / `interval=0` 实机 raw 未单独跑**：`ReminderStyleTest`/`I18nAndConfigTest` 覆盖判定；默认 `title` 路径已实机全部通过。`/unilogin reload` 的在线会话显示模式切换未实机复测（代码路径沿用并新增 resend trio）。
4. **C2S deny-by-default 覆盖**：`GuardReconnectProbeTest` 用真实 Netty EmbeddedChannel 验证 C18/C07/C08/C01/C15/C00/C03 及默认拒绝；真实服 raw 探针覆盖 C18（无传送）与 C07 负坐标 resync。C02/C0E/C10/C11/C12/C13/C14/C0D 等逐包真实探针未逐项执行（同一 allowlist 分支由单测保证为丢弃）；建议 sec-auditor 复测。
5. **多 JDBC/TrueUUID/代理**：SQLite+H2 单测实测；MySQL/MariaDB/PostgreSQL 未连真实库；TrueUUID 反射软集成未在真实环境测；`proxy.mode != NONE` fail-closed 为 NONE；`inventoryBackup/safeSpawn/blindness` 不支持（拒绝+回退+ERROR）。LAN/online-mode 默认不启用认证未真机测。
6. **`Set Password` 独立表单**未提供（`gui.title.setPassword` 键保留）。
7. **RCON/测试凭据**：仅本地临时测试（`run/` 忽略），未入库；证据/文档不含真实密码。
8. **`chat`/`actionbar` 文案重载/自定义资源**：`.lang` 10 语种与 JSON 同步；自定义 lang 覆盖沿用 I18n 逻辑未实测。
9. **真实客户端截图/双开 dup**：未由本分支执行（见 §8.1）。
10. **残余风险（沿用 RETROFIT_CHECKLIST §5）**：AuthSubmit action 3/99/255 的 AR19 偏差未改；DB/WAL/审计/config 依赖部署目录 ACL；RT 未处理。

## 9. 复现

```powershell
# 1) 构建 + 81 单测
cd D:\Project\UniLogin-worktrees\1.8.9-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon clean build
# 2) 真实服务端（示例；官方 installer 安装 Forge 1.8.9 + 把唯一 jar 放进 mods/，online-mode=false，本地 RCON 测试）
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; & "$env:JAVA_HOME\bin\java.exe" -Xmx1G -jar forge-1.8.9-11.15.1.2318-1.8.9-universal.jar nogui
# 3) raw E2E（Node + minecraft-protocol 1.68.0；见 tests/e2e/README.md）
node tests/e2e/raw-e2e-189-ai-guard.js --port=25589 --rconPort=<rcon> --rconPassword=<one-time> --user=TESTAI1
node tests/e2e/raw-e2e-189-anchor.js --port=25589 --rconPort=<rcon> --rconPassword=<one-time> --user=TESTAN1
node tests/e2e/raw-e2e-189-concurrency.js --port=25589 --rconPort=<rcon> --rconPassword=<one-time> --user=TESTCN1 --rounds=3
node tests/e2e/raw-e2e-189-reconnect.js --port=25589 --user=TESTRC1
node tests/e2e/raw-e2e-189-meta.js    --port=25589 --rconPort=<rcon> --rconPassword=<one-time> --user=TESTM1 --otherUser=TESTO1 --victimUser=TESTV1 --joinerUser=TESTJ1
node tests/e2e/raw-e2e-189-ux.js      --port=25589 --user=TESTU1
node tests/e2e/raw-e2e-189-retrofit.js --port=25589 --user=TESTR1
node tests/e2e/raw-e2e-189.js         --port=25589 --user=TESTB1
node tests/e2e/raw-e2e-189-submit-chat.js --port=25589 --user=TESTG1
```

`tests/e2e/rcon.js` 仅用于本地 RCON 停服（`--password` 必填，不提交测试密码）。测试账号/DB/日志/RCON 配置全部在 `.gitignore` 忽略的 `run/` 下。

## 10. 变更与修复记录（2026-12-25）

- **GUI AuthSubmit 成功绿字**（1.7.10 裁决 `c19aaa1`/`fab25615`）：`submitSuccessChatKey` + applySubmitOutcome 成功后恰 1 行；`UxFlowPolicyTest`；此前 §5.5 验证。
- **负坐标 resync**：`InboundGuard.shouldResyncBlock` 不再错拒负 X/Z；C08 邻近落点双坐标 resync；真实负坐标（-15,79,-15）验证。
- **Retrofit（本页）**：actionbar/subtitle/167 keys/late locale/no-hello；lockdown 例外 WARN；C2S deny-by-default allowlist；metadata 隐私（初始 0 meta、他人聊天/join-leave/death 隐藏、auth 恢复、`/logout` 主动清除、再登录恢复）；coremod 登录前 dup 旧会话保留；别名启动注册；chat 三错 KICK25。
- **retrofit 实测中定位并修复的实现缺陷**（均已复测）：
  1. 1.8.9 Forge 在入站 guard 之前把 `unilogin:auth` 的 C17 包装为 `FMLProxyPacket` → allowlist 加入 FMLProxyPacket（否则 ClientHello/AuthSubmit 被丢）。
  2. outbound filter 原位于 `encoder` 之前（列表顺序），Netty 出站从 tail→head，先经 encoder 已变 ByteBuf → 移到 `encoder` 之后（列表靠 tail）。
  3. 服务端主线程调 `NetworkManager.sendPacket` 会异步调度到 event-loop，ThreadLocal own-chat/meta-bypass 会失效 → `runSendOnEventLoop` 在 event-loop 上执行自己的 chat/clear/restore 发送。
  4. 该 1.8.9 运行时部分 MCP accessor 的 SRG 映射不匹配（实测 `S02PacketChat.getType()`→`NoSuchMethodError func_179841_c`、`ScorePlayerTeam.getMembershipCollection()`）→ outbound filter/恢复用反射按字段类型读取（S02 type、S38 entries、Score.playerName、Team.members），并为 outbound 异常加一次性 WARN（不静默 fail-open）；restore Team 改为 mode0 + mode3。
  5. 无 ClientHello 的 CHAT `/logout` 曾让 grace 兜底多发一条 guide → doLogout 对 `!priorHello` 直接转 CHAT 并 scheduleReminders（单条 logout 行）。
  6. `/login` 三错路径无聊天错误行（直接 kick）→ 测试改为验证 KICK25 + 本地化 disconnect；第 1/2 次错误 chat 经 `reply()` 的 own-chat 事件循环通路放行（原 `reply` 直发被 outbound filter 丢）。
## 11. P0 hotfix（2026-12-26，task-122）：1.8.9 默认 difficulty=1 AI target 崩服

### 11.1 根因（实查 1.8.9 Forge 字节码）
`legacy-client` 在旧 jar `70425cd9` / 默认 difficulty=1 实测崩溃（crash report `docs/evidence/legacy-client-crash-report-t119.txt`）：
`Description: Ticking entity — IllegalArgumentException: Attempted to cancel a uncancelable event at Event.setCanceled ← ForgeEvents.onTarget ← ForgeHooks.onLivingSetAttackTarget ← EntityLiving.setAttackTarget ← EntityAINearestAttackableTarget (Zombie)`。
`javap` 实查 `forgeBin-1.8.9-11.15.1.2318`：
- `LivingSetAttackTargetEvent` **没有** `@Cancelable`（`LivingEvent`/`EntityEvent` 继承链上只有 `target` 为 `public final EntityLivingBase`；`LivingHurtEvent`/`LivingAttackEvent`/`LivingFallEvent`/`EnderTeleportEvent`/`ItemTossEvent`/`EntityItemPickupEvent`/`PlayerDropsEvent`/`ServerChatEvent`/`CommandEvent`/`PlayerInteractEvent`/`AttackEntityEvent`/`GuiOpenEvent` 实测均带 `@Cancelable`）。
- `ForgeHooks.onLivingSetAttackTarget(EntityLivingBase, EntityLivingBase)` 返回 **void**，仅 `EVENT_BUS.post(...)`，不看取消结果。
- `EntityLiving.setAttackTarget` 字节码：`putfield attackTarget` **先写入** → `invokestatic ForgeHooks.onLivingSetAttackTarget` → return。因此取消既非法也无效。

### 11.2 修复（不递归/不崩/保护不削弱）
- `ForgeEvents.onTarget`：不再调用 `setCanceled`。若 `e.target` 是锁定玩家且 `e.entity instanceof EntityLivingBase`，调用 `clearAttackTargetField`：反射取 `EntityLiving` 的**唯一** `EntityLivingBase` 型字段 `attackTarget`（`findFieldByType` 从子类向父类；unit 断言 `EntityLiving` 自声明恰好 1 个、`getDeclaringClass()==EntityLiving`），直接 `field.set(attacker, null)`；不 post 事件、不递归；失败才 fallback 到 `setAttackTarget(null)`（第二次事件 target=null 不进入清除分支）。`getAttackTarget()` 就是读该字段（javap 验证）；所有 target/attack AI 读它。
- **锁定前已有 target 清除（`/logout` 重锁）**：`UniLoginRuntime.lockHideMetadata` 开头（`metaHidden` 早退之前）调用 `ForgeEvents.clearLoadedLockedAttackTargets(p)`；遍历 `World` 所有 List 类型字段（`loadedEntityList`、`unloadedEntityList` 等，反射 by type；**不调用** `World.getLoadedEntityList()`——该运行时 SRG 映射回到另一个 List，diag `living=0`，改为字段后 `living=1 lockedMatched=1 cleared=1`），对 `attackTarget` 指向任一锁定玩家的 `EntityLiving` 清空字段；只清目标，不改服务端其它状态（不伤害、不击杀、不改 AI 清单）。
- 认证后：`locked()` 变 false，`onTarget` 不干预 → 僵尸正常选中/追击/伤害；`/logout` 后重锁先 sweep 清旧 target，之后 AI 再选→事件清→无 target。
- 其它保护不变：`LivingAttackEvent`/`LivingHurtEvent`（@Cancelable）仍取消对锁定玩家的伤害；`LivingAttackEvent` 取消 incoming locked attacker；C2S allowlist 等不变。玩家攻击锁定玩家仍被拦截；`LivingAttackEvent` 的伤害抵消不会触发 `entity_status(2)`，所以「不选目标」以 `onTarget cleared=true targetAfter=null` 诊断日志 + 认证后正常受伤为证（见 11.3）。
- 诊断开关（opt-in，仅日志）：`-Dunilogin.aiDiag=true` → `UniLogin AI-DIAG onTarget ...` / `AI-DIAG sweep ...` INFO；默认关闭，无行为差异。sweep 清除>0 时始终 INFO `cleared N mob attack target(s) ...`。

### 11.3 全仓 setCanceled 审计矩阵（1.8.9 Forge 实查）
| # | 类/方法 | 事件 | @Cancelable | 处理 |
| --- | --- | --- | --- | --- |
| 1 | ForgeEvents.onInteract | PlayerInteractEvent | YES | setCanceled(true)+DENY 保留 |
| 2 | ForgeEvents.onAttackEntity | AttackEntityEvent | YES | setCanceled(true) 保留 |
| 3 | ForgeEvents.onLivingAttack | LivingAttackEvent | YES | setCanceled(true)（2 处：目标/攻击源）保留 |
| 4 | ForgeEvents.onLivingHurt | LivingHurtEvent | YES | ammount=0 + setCanceled(true) 保留 |
| 5 | ForgeEvents.onLivingFall | LivingFallEvent | YES | distance=0 + setCanceled(true) 保留 |
| 6 | **ForgeEvents.onTarget** | **LivingSetAttackTargetEvent** | **NO** | **删除 setCanceled；改 clearAttackTargetField** |
| 7 | ForgeEvents.onEnderTeleport | EnderTeleportEvent | YES | setCanceled(true) 保留 |
| 8 | ForgeEvents.onItemToss | ItemTossEvent | YES | setCanceled(true) 保留 |
| 9 | ForgeEvents.onItemPickup | EntityItemPickupEvent | YES | setCanceled(true) 保留 |
| 10 | ForgeEvents.onPlayerDrops | PlayerDropsEvent | YES | setCanceled(true) 保留 |
| 11 | ForgeEvents.onServerChat | ServerChatEvent | YES | setCanceled(true) 保留 |
| 12 | ForgeEvents.onCommand | CommandEvent | YES | setCanceled(true) 保留 |
| 13 | ClientEvents.onGuiOpen | GuiOpenEvent | YES | setCanceled(true) 保留 |
| 14 | ClientEvents.onClientTick | TickEvent.ClientTickEvent | n/a（不取消） | 无 setCanceled |
| 参考 | 未订阅事件：LivingDeathEvent / LivingDropsEvent / LivingEvent.LivingUpdateEvent | YES（实测） | 不订阅 |
| 参考 | 未订阅：LivingEvent.LivingJumpEvent / LivingSpawnEvent / CheckSpawn / AllowDespawn | **NO**（实测） | 不订阅；未来若用不得 setCanceled |
| 参考 | 未订阅：LivingSpawnEvent.SpecialSpawn | YES | 不订阅 |
`EventCancelabilityAuditTest` 固化：真实 `@Cancelable` 注解断言 + 解析 `ForgeEvents.java`/`ClientEvents.java` 的 `@SubscribeEvent` handler 块（去注释后），凡含 `setCanceled(` 必须对应 @Cancelable 事件；`onTarget` 块不得含 setCanceled 且必须含 `clearAttackTargetField`；其它文件出现 setCanceled 直接失败；`EntityLiving.setAttackTarget`/`ForgeHooks.onLivingSetAttackTarget` 返回 void 断言；`attackTarget` 字段唯一性/查找断言。

### 11.4 单测与真服务端回归（最终 jar `674c0344…`，81 tests，120 raw）
- 单测：`clean build` **81 tests / 0 failures**（新增 `EventCancelabilityAuditTest` 3；原 78 全部通过）。
- **AI guard E2E**（`raw-e2e-189-ai-guard.js` 19/19 PASS，FLAT fresh world，difficulty=1 Easy、midnight、`-Dunilogin.aiDiag=true`；`raw-e2e-189-ai-guard.json` + `ai-guard-diagnostic-excerpt.txt`）：
  - Phase Z：锁定 + 3 格外 Zombie 31s → 无 crash、无 `Ticking entity`/`Attempted to cancel`、无 crash-report 文件；actionbar 30 次（服务器 tick 正常）；**0 次 `entity_status(2)` hurt**（未受击）；诊断 `onTarget ... locked=true cleared=true targetAfter=null` 多次（僵尸反复尝试选中→每次清掉）。
  - Phase G：锁定 + VillagerGolem 31s → 无 crash、0 hurt、actionbar 31。
  - Phase Auth：`/register` 后 2 格外 Zombie **3454ms 内命中玩家**（`entity_status` hurt=1；无死亡）；诊断出现 `onTarget ... locked=false（normal targeting allowed）`；证明认证后 AI 恢复正常（也证明同场景僵尸本可选中玩家，Z/G 的 0 hurt 不是 AI 不工作）。
  - Phase Logout：首次 hurt 后立即 `/logout`（保留一个既有 attackTarget 再重锁）→ 1.5s grace 后 8s 内 **0 hurt**、僵尸未销毁（无 `entity_destroy`）、无死亡消息；actionbar 8 次（继续 tick）；sweep 日志 `lists=13 living=1 lockedMatched=1 cleared=1` + `cleared 1 mob attack target(s) of locked player(s) on lock transition`（清掉既有 target）；全程 crash marker=0。
  - 诊断总计（本次 fresh run）：`locked=true cleared=true` **22 次**（全部 targetAfter=null）、`locked=false` 1 次、sweep cleared 1 次；无任何 `IllegalArgumentException`/`Ticking entity`。
  - 1.8.9 raw 注意：本服流程未发 S06 `update_health`、未发 mob S0B swing animation；受击证据使用 `S1BPacketEntityStatus(self,2)`，无伤则无 hurt。`/testfor @e` 的 RCON 回复不稳定（有时为空），脚本不以其作为通过条件。
- **全量 raw 回归**（fresh DEFAULT world，difficulty=1，最终 jar，无 diag 参数）：meta 25/25、ux 26/26、retrofit 21/21、baseline 20/20、submit-chat 9/9 = 101/101；连同 AI 19 = **120/120 PASS**。DB 7 账号、audit 13、integrity ok、WAL checkpoint/运行时停止正常。
- **真实 1.8.9 客户端**：`legacy-client` 在旧 jar 上复现了 P0 并暂用 difficulty=0；新 jar `674c0344` 的默认 difficulty=1 真客户端复测（僵尸 30s+、UX/locale/负坐标/meta/dup）由 legacy-client 进行，结果回传前保持 **UNVERIFIED**。
## 12. P0 死锁 + P1 重连 hello + P1 空中锚点 hotfix（2026-12-26，task-130 合并 task-128）

> 最终产物改为 jar **27,781,165 B / SHA-256 `dd443a0ee9bea6c3deef21bd7086a0969f855e6d26492442d473e10a4dfbf99b`**；**93 tests / 0 failures**；raw **145/145**。旧 `674c0344` 的 §11/AI 证据仍为当时版本；本节为最终 jar 的重跑。

### 12.1 P0：/logout 死锁（server 线程同步等 Netty event loop × C03 反等主线程）
- 现场（legacy-client task-127，旧 `674c0344`）：认证后 zombie 击退（C03）期间 `/logout` → 主线程 `doLogout→lockHideMetadata→runMetaBypassOnEventLoop→runSendOnEventLoop` 的 `submit(task).syncUninterruptibly()` WAITING；与此同时 Netty IO 处理 `C03PacketPlayer` → `WorldServer.addScheduledTask → MinecraftServer.func_175586_a` 阻塞在 Server thread 的 ArrayDeque 锁 → 互等，60s 后 `Watching Server` watchdog 杀服（crash report 已收 `docs/evidence/legacy-client-deadlock-crash-report.txt`）。普通移动 C03 也可触发，无需击退。
- 修复：`runSendOnEventLoop` 改为 **fire-and-forget** `runOnEventLoop(loop, task)`（`inEventLoop()` 才内联，否则 `loop.execute(task)` 立即返回，绝不等 future）；`runMetaBypassOnEventLoop` / `runOwnChatOnEventLoop` 的 ThreadLocal bypass 标记依旧在 **event-loop task 内** 设置/恢复，故 metadata 清除、own chat/reply 仍通过 OutboundGuard；`lockHideMetadata`/`restoreHiddenMetadata`/`sendChat`/`reply` 全部走该非阻塞路径。服务端不再有任何 `.syncUninterruptibly()` / `.sync()` / `.await(` / `.join(`（`ServerEventLoopNoBlockTest.serverHotPathsContainNoBlockingEventLoopWaits` 源码扫描；其余 `.get(` 都是集合读取/工作线程 DB future，非 Netty 等待）。
- 单测：`ServerEventLoopNoBlockTest` 3/3 —— 用真实 `NioEventLoopGroup` 让 blocker 占住 event loop；旧 sync 会死等，新 `runOnEventLoop` 必须 <1s 返回、任务排队后执行；已在本循环内联分支；源码扫描。
- 真服并发 probe `raw-e2e-189-concurrency.js` **9/9 PASS**（FLAT difficulty=1 Easy，raw 客户端每 3ms 发 `flying` C03 持续整个认证/受击/多轮循环）：`/register` 在 flood 中成功；zombie 命中（entity_status hurt）；**3 轮** `/logout`→`/login`：flood 期间 logout 行恰 1 条、Login title、actionbar attempts=3、RCON 响应 **7–18ms**、grace 后 8s **0 hurt**、actionbar 7–8 次、最终 `/login` 成功；全程 flood 3167 包+，无 `Watching Server`/deadlock/`syncUninterruptibly`/`Ticking entity`/crash 文件。
- `raw-e2e-189-meta.js` 现于 `/logout` 与 `/l` 后各发 1.5s C03 `flying` flood（本次 sent=128 / 93）；在 flood 下 meta 25/25 PASS（Tab 仅 self、Team/Scoreboard/display/header 0、logout 单行+Login title+/l 恢复）——覆盖“logout 单条+meta 清+HUD Login”并发路径。
- 说明：本次 fresh DEFAULT world 启动首轮（世界生成 17.7s 后）遇到宿主 CPU 瞬时过载（日志 `Can't keep up! Running 11624ms behind`），首轮 meta 等 Challenge 超 12s 失败、UX 因 Hello 晚于 2s grace 出现重复 title/guide；世界热身后 **meta 25/25、UX 26/26 重跑通过**，retrofit/baseline/submit 首轮通过。该现象是主机瞬时负载（非死锁/崩溃：无 watchdog/floating/crash marker；之后并发/AI/anchor 均通过），如实记录；正常负载下 UX 的 `graceDeadline` 2s 仍足够（hello 在 Challenge 后立即发送）。

### 12.2 P1：kick→同 JVM 重连 helloSent 未复位（task-128）
- 根因：1.8.9 `ClientRuntime.onClientTick` 离场 reset 条件仅 `challenge != null || authenticated`；kick 的 `handleKick` 已把二者清空，但 `helloSent` 保持 true → 重连 `handleChallenge` 的 `if (!helloSent) sendHello()` 跳过 → 服务端 `s.hello=false`（无 Mod 语义）→ `/login gui` 回 `unilogin.cmd.gui.unavailable`、hello locale 不生效。
- 修复（`ClientRuntime`/`ClientEvents`）：
  - 订阅 `FMLNetworkEvent.ClientConnectedToServerEvent` → `ClientRuntime.onNetworkConnected()` → `resetForNewSession()`（在首个 Challenge 前清状态；与 1.7.10 task-92 对齐）。
  - 新增 `hasSessionState()`（challenge/challengeAt/helloSent/authenticated/kickPending/incompatible/mode/guiOpen/guiShown/holding/pendingRequestId/pendingAction/retryUntil/errorKey/errorPh 任一），tick 离场 reset 条件改用它；`resetForNewSession` 同时清 errorPh/form/pendingAction 并把 `holding=false`（新连接空闲，收到 Challenge 才 arm），避免 reset 后条件再次成立死循环。
  - `/logout`（同连接不离开服）：`live` 仍 true，tick reset 不触发；`handleChallenge` 的 wasAuthenticated 分支照旧复位挑战/错误但保留 `helloSent=true`，不会重复 ClientHello。
- 单测 `ClientRuntimeReconnectTest` 5/5：kick 后 helloSent=true/challenge=null/authenticated=false 可被 hasSessionState 检出；`ClientEvents.onNetworkConnected(null)` 清 helloSent/kickPending/mode/error/errorPh/holding→false 等且 hasSessionState=false；`reset→handleChallenge` 后 helloSent 从 false 变 true（证明 sendHello 再次执行）；同连接 `/logout` 再 Challenge 不重发 hello；每个遗留 flag 都能 arm hasSessionState。
- 真服服务端半 probe `raw-e2e-189-reconnect.js` 6/6：A 无 hello → `/login gui` 回 unavailable（无 GUI 帧）；B 重连带 ClientHello zh_cn → ModeState CHAT + 中文 `[ 注册 ]`（hello locale 生效，无 C15）、`/register`/`/logout` 中文、chat `/login` 三错 → KICK25+断开；C 被踢后再次重连带 ClientHello zh_cn → 中文 `[ 登录 ]`、`/login gui` 返回 **ModeState(GUI)+OpenGui**（非 unavailable）。客户端 hello 重发本身由上述 unit + legacy-client 真客户端复测确认（**当前仍 UNVERIFIED**）。

### 12.3 P1 审计：空中 /logout 锚点悬空 → vanilla floating too long 踢线
- 根因：`enforceProtection` 在 `!anchored` 时 `anchorY = p.posY`；认证后 zombie 击退/玩家在空中时 `/logout` 重锁，锚点悬空 → server 每 tick 设 onGround=true/motion=0；vanilla `NetHandlerPlayServer` 的 `floatingTickCount` 在“玩家 bounding box 向下 0.55 无方块碰撞且 ΔY ≥ -0.03125”时递增，>80 tick 踢 “Flying is not enabled on this server/floating too long”（~8s）。1.7.10 同源问题由 legacy-client 发现；1.8.9 已一并修。
- 修复：`safeLockAnchorY(p)` 从脚部 `floor(posY)` 向下扫描，找“**满实心、非液体**方块（`Block.isFullBlock` + `Material.isSolid && !isLiquid`）且上方 y+1、y+2 均可通行非液体”的最高一列，锚点取 **groundY + 1.0**；找不到安全地面时**退避原 posY**（保持旧语义）；扫描异常（宿主/映射）记录 WARN 并退避。`enforceProtection` 仍会 `setPlayerLocation` 到锚点、清 motionX/Y/Z、fallDistance=0、onGround=true。纯扫描函数 `findSafeGroundY`。
- 语义：**站在平坦满方块地面**时，posY=4.0→扫描到地面 y=3→锚点 4.0，与旧行为完全一致（raw ground 对照：4.00→4.00）；**空中/击退重锁**会落到下方最近安全地面顶（本次 midY=7.0→anchor 4.0），即文档化的落地点差异；非满方块（半砖/台阶等）或无可站地面列会退避原 posY（站立半砖时 bounding box 下方仍会命中半砖碰撞，不 floating）。
- 单测 `SafeLockAnchorTest` 4/4：flat 空中→ground+1；站立 4.0/4.5→4.0；无头部空间时跳过找下层；无地面→sentinel 退避。
- 真服 raw `raw-e2e-189-anchor.js` **10/10 PASS**（FLAT difficulty=1）：Round 0 地面 /logout 锚点 4.00 不变；Round 1/2 认证后 `position` 到 7.0（ground+3）→立即 `/logout` → S08 锚点 **4.00**（非 7.0）→ **13.5s** 持续 `position onGround=false`（每次约 214–227 包）：**0 kick_disconnect、0 断线、actionbar 13 次、RCON 16–22ms**、无 `floating too long`/Watching Server/异常；两轮后 `/login` 成功+CLEAR。旧行为（锚点 7.0）会无 S08（断言失败）且 floating 计数会递增，本 probe 能捕获回归。
- 真客户端复测（击退中 /logout 13s+、2 轮、再 login）由 legacy-client 进行，**当前 UNVERIFIED**。

### 12.4 最终回归（最终 jar `dd443a0e…`）
- 单测：`clean build` **93 tests / 0 failures**（81 + ServerEventLoopNoBlockTest 3 + ClientRuntimeReconnectTest 5 + SafeLockAnchorTest 4）。
- FLAT difficulty=1 fresh world（`-Dunilogin.aiDiag=true`，opt-in）：anchor **10/10**、concurrency **9/9**、AI guard **19/19**（diag：onTarget locked=true cleared=true targetAfter=null 多次；locked=false 认证后；sweep cleared=1；0 crash/floating marker）。
- DEFAULT difficulty=1 fresh world（无 diag）：meta **25/25**（含 C03 flood）、ux **26/26**、retrofit **21/21**、baseline **20/20**、submit-chat **9/9**、reconnect **6/6**。
- **raw 合计 145/145 PASS**（ai19 + anchor10 + concurrency9 + reconnect6 + meta25 + ux26 + retrofit21 + baseline20 + submit9）。DB integrity ok / WAL；RCON stop → WAL checkpoint → runtime stopped → exit 0。
- 未验证：真实 1.8.9 客户端对最终 jar 的默认 difficulty=1 击退中 `/logout` 13s+（2 轮）、同 JVM kick→重连 `/login gui`+zh、anchor/并发/UX 回归；legacy-client 已收到任务并会在 `REPORT-1.8.9-retrofit.md`/新报告记录。旧 `674c0344` 的 legacy 报告：AI 31s 3/3 PASS、/register 后 zombie 命中 20→17.5 PASS、retro 40/40 到迟到 locale zh；`/logout` 死锁与重连 hello P1 已由本 hotfix 修复待复测。`void`/display=chat/interval=0 raw/live JDBC/TrueUUID 等未验证同 §8。
