# UniLogin 1.8.9-Forge 验证记录（VERIFICATION）

> 本文件只记录**本分支真实执行过**的命令、结果与证据；未执行/不可行项明确标 UNVERIFIED。
> 最终产物：`UniLogin-1.0.0-1.8.9-Forge.jar`，27,745,739 字节，SHA-256 `17d053055611e6e7683bc9b4ce57533bab9483dddd7ef5dad12abf7a309177f4`。
> 证据文件在 [`docs/evidence/`](evidence/)；测试数据全部为一次性本地测试账号，数据库/日志/运行目录不入库。

## 1. 环境

| 项 | 值 |
| --- | --- |
| 工作树 | `D:\Project\UniLogin-worktrees\1.8.9-Forge`（orphan 分支 `1.8.9-Forge`） |
| 构建 JVM | JDK 8u503（`C:\Program Files\Java\jdk1.8.0_503`） |
| 构建工具 | Gradle 4.9（wrapper 入库） + ForgeGradle `2.1-SNAPSHOT`（运行期解析 `2.1.3-g6a7c715`） |
| MC/Forge | `1.8.9-11.15.1.2318-1.8.9`；MCP `stable_22`（`mcp_stable:22-1.8.9`） |
| 网络 | 本地代理 `127.0.0.1:7897` 用于下载 Maven/Forge 依赖 |
| 真实服务端 | Forge 1.8.9 官方 installer 安装的 dedicated server（`run/server-kit/`，JDK 8，`online-mode=false`，端口 25589） |
| raw 客户端 | Node.js + `minecraft-protocol` 1.68.0（`version: '1.8.9'`，offline，vanilla-style、不加载 UniLogin Mod） |

说明：ForgeGradle **2.3.10 明确拒绝 1.8.9**（`does not support Minecraft 1.8.9. MIN: 1.12`），因此使用 1.8.9 的经典配方 FG `2.1-SNAPSHOT` + Gradle 4.9；RFG 未用于本分支。FG `runServer` 会触发旧资产下载（`resources.download.minecraft.net` 返回 HTTP 400），故改用官方 installer 安装的真实 dedicated server，未把 `runServer` 当作验证。

## 2. 构建与产物

命令（工作树根）：

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon clean build --console=plain
```

结果：`BUILD SUCCESSFUL`（见 `docs/evidence/build-summary.txt`）。

- `build/libs/` **唯一文件**：`UniLogin-1.0.0-1.8.9-Forge.jar`，27,745,739 B；未 reobf 的 sources jar 被移到 `build/devlibs/`，不交付。
- 字节码：`javap -verbose` → `major version: 52`（Java 8）。
- 内容核对（zip 条目）：`UniLoginMod.class`、客户端 `GuiUniLogin.class`、`mcmod.info`、`META-INF/LICENSE`、`THIRD_PARTY_NOTICES.md`、jBCrypt/sqlite-jdbc/H2/MySQL/MariaDB/PostgreSQL 驱动类均在 jar 内。
- 清单声明：Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0；`mcmod.info` mcversion 1.8.9。
- 依赖：jBCrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、mysql-connector-j 8.0.33、mariadb-java-client 3.3.3、postgresql 42.7.3、slf4j-api 1.7.36。
- 仓库：`docs/contracts/`（7 文件）与 `docs/UX_STANDARD.md`、`LICENSE` 与 `main` 副本逐字节一致（SHA-256 比对）；`docs/contracts/` 最后修改于契约基线 `main@406c08b`。

## 3. 自动化测试（`./gradlew test` / `clean build`）

最终 `clean build`：**64 tests，0 failures/errors**（2026-12-25 GUI 成功确认补丁后）。测试类（JUnit 4）：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `core.BCryptSha256Test` | 9 | BCrypt-SHA256 KAT、固定盐、75 字符策略/前缀、错误密码拒绝、损坏哈希 fail-closed |
| `core.PasswordPolicyTest` | 12 | 白名单/危险字符拒绝、6–64 边界、不 trim、登录不套策略、策略只能收紧 |
| `protocol.ProtocolVectorsTest` | 7 | 全部 16 个契约向量的 `wireHex` 逐字节一致、RSA/OAEP-SHA-256+AES-128-GCM、AAD、nonce、错误帧 |
| `db.StorageTest` | 15 | SQLite WAL/只读池/写串行/排空、H2、DDL、封禁窗口、IP 会话、pending_restore、purge、fail-closed |
| `i18n.I18nAndConfigTest` | 6 | 10 语种 key parity、默认值（`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`）、大小写/trim/非法回退、新 i18n key |
| `api.ApiTest` | 4 | API 版本/初始化前 fail-closed、PreAuth 可取消、事件顺序与隔离、SPI 注册 |
| `server.AuthSessionPrecheckTest` | 4 | precheck 前不放行/不误踢、锚点/超时、exempt/已认证/关闭跳过 |
| `core.ReminderStyleTest`（新增） | 4 | 1.8.9 title 开关（title+interval>0 才常驻）、TIMES/1s 刷新常量、色板渐变两端/中文/夹取、倒计时 ceil 单调（1..3600） |
| `server.UxFlowPolicyTest`（2026-12-25 新增） | 3 | GUI AuthSubmit 成功确认键选择：LOGIN→`login.success`、REGISTER 新账号→`register.success`、既有正版首次设密→`bindpassword.success`；REAUTH/action 0/未知→`null`（不误发）；三键互异且不与失败/提示键冲突 |

## 4. 真实 Forge 1.8.9 dedicated server

安装：`forge-1.8.9-11.15.1.2318-1.8.9-installer.jar --installServer`（官方 Maven 安装器）→ `forge-1.8.9-11.15.1.2318-1.8.9-universal.jar`；最终 `UniLogin-1.0.0-1.8.9-Forge.jar` 放入 `mods/`；JDK 8 启动 `java -Xmx1G -jar forge-...-universal.jar nogui`。

启动日志证据（`docs/evidence/server-startup-excerpt.txt`，原始 `run/server-kit/server-final.log`）：

```text
Starting minecraft server version 1.8.9
MinecraftForge v11.15.1.2318 Initialized
UniLogin 1.0.0 pre-initialising (mc=1.8.9, forge; spec=1.0 protocol=1 schema=1 api=1.0.0)
UniLogin network channel registered: unilogin:auth
Done (3.928s)! ...
UniLogin storage initialized: type=SQLITE schemaVersion=1 (fresh database)
UniLogin storage read pool ready: 4 read-only connection(s) (query_only=ON, busy_timeout=5000ms)
UniLogin storage online (SQLITE)
UniLogin runtime API self-check passed (12 protection methods resolved)
UniLogin runtime initialized (config keys valid, 0 invalid; authTimeout=120s, storage=SQLITE)
UniLogin 1.0.0 server runtime ready
```

- dedicated server 加载了真实 reobf 产物、FML mod（`@Mod` modid=`unilogin`，acceptedMinecraftVersions `[1.8.9]`）、网络通道与 SQLite，无客户端类加载异常；首次启动生成 `config/unilogin/config.json`（默认值核对：`chatReminderIntervalSeconds:10`、`chatReminderDisplay:"title"`、`isolationMode:"lockdown"`、`authTimeoutSeconds:120`、`maxFailuresPerConnection:3`、SQLite+WAL 等）与全新 schema v1 数据库。
- 未把 Forge 自身的 `FML appears to be missing any signature data` / 缺失 `banned-players.json` 等离线测试环境日志当作本 Mod 错误；本 Mod 无 ERROR/WARN。

## 5. raw 协议 E2E（真实服务端，最终 jar）

三个脚本均为 **原始 1.8.9 vanilla-style 协议客户端**（`minecraft-protocol` 1.68.0，不加载本 Mod）：完成 1.8.9 登录/Play 握手，等待 Forge 按 vanilla 连接放行，在真实 FML 通道 `unilogin:auth` 上收发完整 `wire`。脚本在 `tests/e2e/`（运行需 Node.js 与 `minecraft-protocol` 1.68.0；见该目录 README）；结果 JSON 在 `docs/evidence/`。

### 5.1 协议/加密/账号流程（`raw-e2e-189.js`）

运行：`node tests/e2e/raw-e2e-189.js --port=25589 --user=<新一次性账号> --password=<一次性测试密码> --outDir=...`

最终 jar 结果：**PASS 20/20**（`docs/evidence/raw-e2e-189-baseline.json`）：

- S2C Challenge：`wireLen=370`、`appFrameLen=369`、RSA 公钥 DER 294 B（RSA-2048 SPKI）、默认 UI 1、TTL 30s、timeout 120s、attempts 3、密码长度 6–64、白名单 regex；`wire[0..8) = 01 55 4c 47 4e 00 01 01`（`discriminator=0x01 || "ULGN" || version 1 || type 1`）。
- C2S ClientHello（21 B）→ ModeState（13 B，CHAT）；AuthSubmit 经 RSA-OAEP-SHA-256 + AES-128-GCM 加密提交成功。
- 连接 A：LOGIN 未注册 → `ERR_NOT_REGISTERED(2)` + 新 nonce Challenge；REGISTER → `OK(0)`、`action=2`、`authMethod=1`、`remainingAttempts=0xFF`（默认自动登录）。
- 连接 B：新连接 LOGIN → `OK(0)`、`authMethod=1`。
- 连接 C：错误密码 → `ERR_INVALID_PASSWORD(1)`、`remainingAttempts=2` + 新 Challenge；随后正确密码 → `OK`。

### 5.2 UX / 原版命令 / 保护 / 踢出（`raw-e2e-189-ux.js`）

最终 jar 结果：**PASS 23/23**（`docs/evidence/raw-e2e-189-ux.json`）：

- **CHAT 进入**：ClientHello preferred CHAT → `ModeState(CHAT, guiOpen=0)`；聊天栏仅 1 条 `[UniLogin] Not registered. Use /register <password> <confirm>`（无 `/login` 指引）。
- **原生 1.8.9 常驻彩色 Title**：收到 `S45PacketTitle` `TIMES(0,1_000_000,0)` + `TITLE "[ Register ]"` + `SUBTITLE "/register <password> <confirm> · 119s"`。
  - TITLE 原始 JSON：`"bold":true`，`extra` 逐字符含 `dark_aqua`、`aqua`、`blue`、`light_purple` 四种颜色（teal→cyan→blue→violet 渐变）+ 彩色括号/空格；
  - SUBTITLE 多色（命令 aqua bold、参数 gray、倒计时 gold bold）。
  - 等待 2.5s：SUBTITLE 每秒刷新（`119s → 117s`，`subtitlePackets=3`），`TITLE` 仍只发 1 次、`TIMES` 仍只发 1 次、聊天仍只有 1 条 → **常驻、无空档、无聊天刷屏**。
- **锁定态方块保护（服务端 resync）**：向脚下实心方块发 `C07 block_dig`；服务端丢弃该包并回发 `S23 block_change`（示例 `pos=(191,63,251) blockState=32`），证明未认证操作被拦截并触发真实方块状态回发（消除 ghost 预测）。客户端本地 `UniLoginPlayerController` 封锁在真实客户端上另行待验（§7）。
- **原版聊天命令**（不装 Mod 的玩家路径，经 Netty guard 拦截，不进入原版命令日志/聊天广播）：
  - `/register <pw> <pw>` → 一行绿色 `[UniLogin] Registration successful. You are now logged in.`；随后收到 `S45PacketTitle CLEAR(3)`；之后 2.4s 内无新增聊天/title（提醒停止）。
  - `/changepassword <old> <new>` → `[UniLogin] Password changed. All previous sessions have been revoked.`
  - `/logout`（CHAT 模式）→ **仅一条** `[UniLogin] Logged out. [Window login]`；随后重新出现常驻 `[ Login ]` title（带色/加粗）与 `SUBTITLE "/login <password> · 120s"`；2.4s 内聊天 0 新增、subtitle 继续每秒刷新。
  - `/login <newpw>` → 一行绿色 `[UniLogin] Login successful. Welcome back!`，随后 `CLEAR(3)` 清除标题。
- **失败计数与踢出**：新连接连续 3 次错误密码：
  - 第 1 次 `ERR_INVALID_PASSWORD`、`remainingAttempts=2`、rotated Challenge；第 2 次 `remainingAttempts=1`；第 3 次 `remainingAttempts=0`；
  - 第 3 次后收到 `S2C Kick` 帧 `reason=25 (ERR_TOO_MANY_ATTEMPTS)` + `CLEAR` + 原版 `kick_disconnect`（`Too many failed password attempts. Connection closed.`），连接关闭；尝试计数实际 3→2→1→0。

> 说明：`subtitle` 的秒数由服务端 `authDeadline` 向下取整（ceil），每次刷新都重新计算；`authDeadline` 在 Challenge 轮换时不重置（错误密码后的刷新示例标题仍按原 120s 剩余倒计时，例如 `· 118s`）。
> 早先一次调查性运行中 raw 客户端自身 `requestId` 比较类型写错（Buffer vs BigInt）导致等待超时；修正**测试脚本**后重跑 20/20 与 23/23；与服务端实现无关，最终证据为修正后的最终 jar 运行结果。

### 5.3 GUI（AuthSubmit）成功确认与负向（`raw-e2e-189-submit-chat.js`，2026-12-25 补丁新增）

最终 jar 结果：**PASS 9/9**（`docs/evidence/raw-e2e-189-submit-chat.json`），针对 1.7.10 裁决 `c19aaa1`/`fab25615`（GUI AuthSubmit 成功也发一行绿色确认）：

- **A（GUI 注册）**：ClientHello preferred GUI → `ModeState(GUI, guiOpen=1)` + `OpenGui(form=2)`；AuthSubmit REGISTER（无聊天命令）→ `AuthResult OK(action=2, authMethod=1)`，**恰 1 条**绿色 `[UniLogin] Registration successful. You are now logged in.`（等待 1.6s 无重复）。
- **B（GUI 登录）**：错密 → `ERR_INVALID_PASSWORD(1), remaining=2`，**0 条**绿色成功消息；轮换 Challenge 后正确密码 → `AuthResult OK(action=1, authMethod=1)`，**恰 1 条**绿色 `[UniLogin] Login successful. Welcome back!`。
- **C（负向）**：AuthSubmit `action=0`（REAUTH/非提交）→ `ERR_UNSUPPORTED_ACTION(19)`，**0 条**绿色成功消息（`submitSuccessChatKey` 对非 LOGIN/REGISTER 返回 null）。
- 其他不得误发路径：错密/第 3 次错密踢出/封禁走 failure 分支；`out.method==null`（非自动登录提示）只发 `register.successLoginRequired`；GUI 静默 `/logout` 不经 `applySubmitOutcome`；聊天命令路径由各自命令发一次（不经过新调用）——见 §10 与 `raw-e2e-189-ux.js` 回归（聊天命令 `/register` 仍只 1 条绿字，`chatsAdded=0` 于认证后 2.4s）。

## 6. 数据库 / 审计 / 停服排空

`run/e2e/db-final-check.txt` → `docs/evidence/db-and-audit-summary.txt`（停服后检查）：

- `PRAGMA integrity_check = ok`；`journal_mode = wal`；停服后仅剩 `unilogin.db`（WAL/SHM 已 checkpoint/清理）。
- 3 个一次性测试账号（`GUI189B`、`FIN189D`、`FNUX189D`）：`auth_source=OFFLINE`，`password_hash` 以 `$unilogin$bcrypt-sha256$` 开头、长度 80 字符；无明文密码；`FNUX189D` 的 `failed_attempts=3`。
- `unilogin_ip_bans=0`（默认 IP 封禁关闭，未误伤）。
- 审计 `logs/unilogin-audit.log` 记录 5 条：`REGISTER` ×3、`PASSWORD_CHANGE`、`LOGOUT`；JSONL 含时间/事件/actor/target/result/detail，无密码、哈希、盐、密钥或 nonce。
- 通过 RCON 发送 `stop`：日志依次出现 `UniLogin storage: WAL checkpoint complete (pages=0)` → `UniLogin runtime stopped` → 原版保存世界；进程正常退出（exit 0）。摘录见 `docs/evidence/server-shutdown-excerpt.txt`。

## 7. UX 标准逐项状态

| 标准项 | 状态 | 证据/说明 |
| --- | --- | --- |
| 新配置默认值/大小写/非法回退/reload | **PASS（单测）** | `I18nAndConfigTest`；真实启动生成 config 核对默认值 |
| 原生常驻彩色 title + 彩色括号/渐变 + 每秒副标题倒计时 | **PASS（协议层）** | raw UX E2E 断言 TIMES/TITLE/SUBTITLE、4 色 bold、119→117、仅 SUBTITLE 刷新、无空档；真实客户端画面渲染未测（1.8.9 原版客户端会按标准 `S45PacketTitle` 渲染） |
| 初始 guide 单条、未注册只 `/register`、`/logout` 单条 `[Window login]`、GUI 成功绿字 | **PASS（raw 协议层，2026-12-25 补丁后）**；真客户端画面见 §8.1 | `raw-e2e-189-submit-chat.js` 9/9：GUI AuthSubmit REGISTER/LOGIN 成功各恰 1 条绿色确认、错密/action 0 为 0 条；`raw-e2e-189-ux.js` 23/23 验证聊天命令仍只 1 条；`UxFlowPolicyTest` 3 项纯逻辑 + `I18nAndConfigTest` 三键 10 语种 parity/绿色/单行/`{prefix}` |
| 认证/切换 GUI/踢出清 title；`chat` 每 10s 单行无 title；`interval=0` 仅 guide | **PASS（协议/单测）**；reload 未实机 | CLEAR 在 `/register`、`/login`、kick 已验证；`chat`/0 由 `ReminderStyleTest` 与 `I18nAndConfigTest` 覆盖；`chat` 模式实机未跑（可配） |
| AuthMe GUI：标题 Register/Login、无 UniLogin/first-time、眼睛图标按钮、Time/Attempts 位置、真实倒计时/次数、小窗 | **代码已适配 + 编译通过；真实客户端 UNVERIFIED** | `GuiUniLogin` 由 1.7.10 已验证实现按 1.8.9 API 适配（`GuiTextField(id,font,...)`、`isMouseOver`/`hovered`、`throws IOException`）；本轮未启动真实 1.8.9 客户端，不能声称视觉通过 |
| 客户端本地封锁（ghost 预测） | **服务端 resync PASS；客户端本地封锁 UNVERIFIED（真客户端）** | `UniLoginPlayerController` 已适配 1.8.9 并编译；raw 客户端不是 Mod 客户端，不能验证客户端拦截分支；服务端丢弃 + S23 已实测 |
| `lockdown`（默认） | **PASS（部分）** | 默认配置/行为、聊天/命令仍可用、锁定方块操作被丢弃并 resync；移动/伤害等 tick 锚点保护由 1.7.10 已验证实现移植 + 单测/自检，raw 未逐项复测 |
| `void` 隔离 | **未实现 / UNVERIFIED** | 自定义空维度未实现；配置 `void` 时 ERROR 并 fail-safe 运行 `lockdown`（不静默冒充）。`void` 全部验收项（空维度、spectator、回传、重连兜底）UNVERIFIED |
| `isolationMode` 非法值回退 | PASS（单测） | `I18nAndConfigTest` |

## 8. 偏差、限制与未验证项

1. **真实 Minecraft 1.8.9 客户端（本分支未自行执行）**：据 lead 转述，`client-e2e` 已用真实 Java 8 1.8.9 客户端完成 7 组 **95/95 PASS**（补丁前 jar `3e7ba870…`），并发现 GUI AuthSubmit 成功未发绿色确认（UX L24，本补丁已修，见 §10）；该真客户端证据在 `client-e2e`/lead 处，不在本分支 `docs/evidence/`，本文件不把它当作自身证据。补丁后 jar（`17d05305…`）的真客户端 GUI 注册/登录 `newChats=1` 最小复测由 `client-e2e` 执行并由 lead 记录；本分支实测为 §5.3 raw AuthSubmit 9/9 与 64 项单测。未在 1.8.9 真机逐项复测的继承保护见 §8.7。
2. **`isolationMode=void` 未实现**：1.8.9 需要自定义 `WorldProvider`/`DimensionManager` 注册与空区块生成、spectator/锚点/回传兜底及客户端维度同步，超出本轮时间盒且风险高；按 lead 指引 fail-safe 保持 `lockdown` 并在启动/重载记 ERROR；`void` 相关全部 UNVERIFIED。与 `pending_restore`/`safeSpawn`/`inventoryBackup` 的组合亦未测。
3. **多 JDBC**：SQLite（含 WAL/只读池/排空）与 H2 由单测真实执行；MySQL/MariaDB/PostgreSQL 驱动已打包、代码路径存在但未连接真实服务器验证。
4. **TrueUUID**：反射软集成（`cn.alini.trueuuid.api.TrueuuidApi.getStatus`）+ 保守默认（`trustNonOfflineUuidAsPremium=false`、`PREMIUM_AUTO_PASS`、`DENY_CONFLICT`）已保留；无 1.8.9 真实 TrueUUID 环境，未实测。
5. **代理/Bungee/Velocity**：`proxy.mode != NONE` 未实现，按契约 fail-closed 回退 NONE 并禁用 IP 维度功能 + ERROR；raw IP 均来自回环 127.0.0.1，IP 维度仅对可确认非回环直连生效。
6. **可选保护** `inventoryBackup`、`safeSpawn`、`blindness`：不支持，开启时拒绝并回退 false + ERROR（与 1.7.10 基线一致）。`LAN` 默认关闭认证（`lan.authEnabled=false`）；online-mode 默认不启用认证；均仅代码/静态，未在真实 LAN/正版环境实测。
7. **未复测的继承保护**：移动锚点拉回（tick）、伤害/饥饿/氧气/实体目标、传送门、容器/背包、Tab 补全、命令白名单、防顶号大小写、失败窗口/临时封禁、IP 注册限制、网页/IP 会话等从 1.7.10 完整移植并由 64 个单测/自检覆盖配置与逻辑；本分支 raw 实测为上述 20+23+9 项（auth、加密、Challenge 轮换、失败计数/踢出、C07 resync、title/chat/logout/commands、GUI AuthSubmit 成功确认）。其余行为未在本分支逐项复测，不宣称全部通过（真客户端覆盖以 `client-e2e` 报告为准）。
8. **`chat` 显示模式与 `interval=0` 实机**：仅单测（`ReminderStyleTest`/`I18nAndConfigTest`）与代码路径；未单独起 raw 运行（默认 `title` 已实测）。`/unilogin reload` 对在线会话的 UX 应用未实机执行，由代码路径 + 配置单测覆盖。
9. **`Set Password` 独立表单**未提供（沿用 1.7.10 实现；`gui.title.setPassword` 仅保留 10 语种键）。
10. **审计/DB 证据**为一次性本地测试数据；`unilogin-audit.log` 停在停服前已 flush 的 5 条事件。RCON 仅作为本地停服验证手段，测试配置不入库。

## 9. 复现

```powershell
# 1) 构建 + 单测
cd D:\Project\UniLogin-worktrees\1.8.9-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon clean build
# 2) 真实服务端（示例；需先安装 Forge 1.8.9 dedicated server 并把唯一 jar 放进 mods/）
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; & "$env:JAVA_HOME\bin\java.exe" -Xmx1G -jar forge-1.8.9-11.15.1.2318-1.8.9-universal.jar nogui
# 3) raw E2E（Node + minecraft-protocol 1.68.0；见 tests/e2e/README.md）
node tests/e2e/raw-e2e-189.js --port=25589 --user=TESTUSER1 --password='<one-time-test-password>' --outDir=run/e2e/results --logDir=run/e2e/logs
node tests/e2e/raw-e2e-189-ux.js --port=25589 --user=TESTUSER2 --outDir=run/e2e/results --logDir=run/e2e/logs
node tests/e2e/raw-e2e-189-submit-chat.js --port=25589 --user=TESTUSER3 --outDir=run/e2e/results --logDir=run/e2e/logs
```

`tests/e2e/rcon.js` 可用于本地 RCON 停服（需显式传 `--password`；测试配置/数据库/日志均位于被 `.gitignore` 忽略的 `run/` 下）。

## 10. 2026-12-25 补丁：GUI（AuthSubmit）成功确认 + 负坐标 resync

**触发**：`client-e2e` 真实 Java 8 1.8.9 客户端 95/95 PASS 后报告 UX L24：仅 CHAT `/register` `/login` 发绿字，GUI 表单 AuthSubmit 成功路径完全不发绿色确认（`finalizeSuccess` 仅处理 AuthResult/事件，无聊天行）。按 1.7.10 裁决 `c19aaa1`/`fab25615` 移植。

**改动（仅服务端聊天反馈 + 一处 resync 过滤修复；不改线缆/表结构/客户端/配置）**：

1. `UniLoginRuntime`：新增包级纯逻辑 `submitSuccessChatKey(action, newAccount)`：`ACTION_REGISTER`→新账号 `unilogin.chat.register.success` / 既有正版首次设密 `unilogin.chat.bindpassword.success`；`ACTION_LOGIN`→`unilogin.chat.login.success`；其他（REAUTH/action 0/未知）→`null`。
2. `applySubmitOutcome` 的 `out.code==OK && out.method!=null` 分支：在 `finalizeSuccess(...)`、重命名/迁移审计之后调用 `sendChat(s, successKey, prefixPh(s))`（含 `{prefix}` 绿字单行）。`out.method==null` 的非自动登录提示、所有 failure/踢出/封禁分支、聊天命令路径（各自已有一次确认）、GUI 静默 `/logout`、REAUTH action 0 均不经过该调用；`I18nAndConfigTest` 断言三键 10 语种齐全/`&a` 绿色/单行/无按钮/`{prefix}` 渲染后无字面量码。
3. `UxFlowPolicyTest`（3 tests）：四组 action/newAccount 组合；action 0/3/-1 → null；三键互异且不与 `register.successLoginRequired`/guide/error/kick 键冲突。
4. **附带修复（回归中暴露）**：`InboundGuard` 对 C07/C08 丢弃后的 `S23PacketBlockChange` resync 使用了 `bx >= 0 && by >= 0 && bz >= 0` 过滤。1.8.9 世界合法含负 X/Z；一次新世界（出生点 x=-15.5）raw UX 回归在 `dig=(-16,68,251)` 步骤失败（未回发 resync）。改为仅拒绝哨兵 `Integer.MIN_VALUE` 与非法 Y（`0..255`），X/Z 交由 `resyncBlock` 的 `isBlockLoaded` 判定；负 X/Z 方块与正坐标一样回发真实方块状态。该修复覆盖了 1.8.9 僵尸/坑洞保护在负坐标区的真实缺陷；随后新世界最终 E2E 23/23 通过（`pos=(191,63,251)`）。

**验证（最终 jar `17d053055611e6e7683bc9b4ce57533bab9483dddd7ef5dad12abf7a309177f4`，27,745,739 B）**：

- `./gradlew --no-daemon clean build`：BUILD SUCCESSFUL，**64 tests / 0 failures**，class major 52，`build/libs/` 仅唯一 jar。
- 真实 Forge 1.8.9 dedicated（final jar，fresh world/DB）：`raw-e2e-189-submit-chat.js` **9/9 PASS**、`raw-e2e-189.js` **20/20 PASS**、`raw-e2e-189-ux.js` **23/23 PASS**（合计 52 项 raw 检查）。证据：`docs/evidence/raw-e2e-189-*.json`；DB 3 账号（hash 前缀 `$unilogin$bcrypt-sha256$`、len80、无明文）、`integrity=ok`/`journal_mode=wal`、审计 5 条；RCON stop → `WAL checkpoint complete` → `UniLogin runtime stopped` → exit 0。
- 真客户端：补丁前 `client-e2e` 7 组 95/95（lead 转述）；补丁后 GUI 注册/登录 `newChats=1` 的最小真客户端复测由 `client-e2e` 执行，结果由 lead 记录。
