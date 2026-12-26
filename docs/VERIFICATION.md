# UniLogin 1.20.1-Forge — 验证记录（VERIFICATION）

本文件只记录**实际执行过**的命令、结果与证据路径；未执行或未确认的项目在 §6、§11.7、§13.6、§14.5 与 §15.4 明确列为未验证/限制。
验证日期：2026-12-23 至 2026-12-25（Asia/Shanghai）。§1–§8 为 2026-12-23 基线记录（代码 `7657182`，jar `4e8be72b…`）；§9 为 2026-12-24 03:15 加固增量（代码 `a807563`，jar `de37f46b…`）；§10 为 cross-loader raw 修复（代码 `fd5d0aa`，jar `24f684f9…`）；§11 为 2026-12-24 10:48 UX_STANDARD 移植（代码 `ef0aaf6`，jar `5f125037…`，50 tests）；§12 为 2026-12-25 01:15 task-64 第 3 次错密 KICK 25 修复（代码 `6f07472`，jar `1e4e70fe…`，51 tests）。
**§16/§17/§18 为 2026-12-26 task-199/202/210 历史状态**（jar `20BDF767…`，77 tests）；**§19 为 task-213（metadata restore 重复 ADD 修复）历史状态**（jar `296920EA…`，80 tests）；**§20 为 2026-12-27 vanilla UI 风格 v2 pilot 当前最终状态**（`d022b0a3`，90 tests，jar `792A62F4…`）。**§15 为 task-122 历史状态**（`c10f8f33…`，61 tests）。**§14 为 task-93 历史状态**（`adb67a8…`，`8e24bdb6…`，61 tests）；**§13 为 task-78 历史**（`1cd7959…`，`1a8db4df…`，60 tests）。
当前最终代码提交：`d022b0a3352a6e3c8bed83f4b904a0e32d082e7e`（`feat(1.20.1-Forge): vanilla UI style v2 pilot (native GUI/HUD/chat)`）；其上 `0df867c`（revert v1 自定义 UI）、`beed9cf`（task-217 docs）、`edb0f20`（task-122）等历史；均 push 至 `origin/1.20.1-Forge`；本文件随后以单独 `docs(verification)` 提交。
当前最终 clean build 产物：`build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`，`21,651,468` 字节，SHA-256 `792A62F429AD602DADEBD20D9320485F43A18493B84E0D75824DB9EE08468B62`（2026-12-27 vanilla UI v2 pilot clean build；Java 17 / major 61）。

## 1. 环境与产物

| 项 | 值 |
| --- | --- |
| 分支 / 工作树 | `1.20.1-Forge` / `D:\Project\UniLogin-worktrees\1.20.1-Forge` |
| 构建 JDK | JDK `17.0.20.1`（`JAVA_HOME` 显式指定；Gradle 8.1.1 在 JDK 26 下无法编译自身构建脚本——`Unsupported class file major version 70`，非源码问题） |
| Gradle / ForgeGradle | Gradle 8.1.1 wrapper；ForgeGradle `[6.0,6.2)`；Forge `1.20.1-47.4.32`；official `1.20.1` |
| 最终产物 | `build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`（`build/libs/` 唯一文件） |
| 字节码 | `UniLoginMod.class` major **61**（Java 17） |
| Jar 组成 | 3510+ entries；`org/sqlite/**` 187 条目保持原始包名（未 relocate）；`io/github/codfish789/unilogin/libs/sqlite/**` 为 0；h2/mysql/mariadb/postgresql/jbcrypt 仍 relocate 到 `io.github.codfish789.unilogin.libs.*` |

### 已修复的关键缺陷（均为实测定位）

1. **sqlite-jdbc 不能 relocate**：JNI 加载后按硬编码原始类名回查 `org.sqlite.core.NativeDB`；relocate 后独立 Java17 探针复现 `NoClassDefFoundError`。现仅取消 sqlite 的 `relocate`，flat 进主 jar 并保留 `META-INF/services/java.sql.Driver` 的 `org.sqlite.JDBC` 项。
2. **DDL Markdown 围栏**：抽取的 `sqlite.sql` 末行带 ```` ``` ````；`Storage.splitSql` 现跳过围栏行，且探针在 shadow jar 上执行 12 条 SQL（4 表 + 8 索引）成功。
3. **Dedicated 被误判 EXEMPT**：`DedicatedServer.isPublished()` 恒 true，旧逻辑把 LAN 默认值套到 dedicated；现仅 `!server.isDedicatedServer()` 才应用单人/LAN 豁免（dedicated 仅 `online-mode=true && !auth.enableInOnlineMode` 休眠）。
4. **密码数组别名 bug**：`AuthManager.handleOpened` 先 `op.wipe()` 再传 `op.password` 同一数组 → 校验到全 0；现 `op.password.clone()` 后再 wipe。
5. **Challenge.welcome 契约偏离**：曾误用本地化 `unilogin.gui.label.welcome`；现按 RUNTIME §2.1 / I18N_KEYS §4.4 = `language.serverAnnouncement` 的纯文本投影（`{player}` 替换、去 `&` 码、保留 `\n`、≤512B、空→0 字节）；`title` = 本地化 `unilogin.gui.title` 纯文本 ≤128B。默认配置 Challenge appFrameLen=**369**（与 Fabric/NeoForge 一致），scout 实测 `wireLen=370`。
6. **无客户端聊天指引每 tick 刷屏**（21:31 修复）：`tickSession` 的宽限降级条件缺 `!s.chatGuided`，宽限到期后每 tick 重发 `guide.register`（~20 条/秒）。现为首发一次 + `chatReminderIntervalSeconds`（默认 10s）重复提醒；`sendGuide` 置位 `chatGuided`。scout 命令 E2E 已验证 one-shot。
7. **聊天反馈字面 `{prefix}`**（21:35 修复）：`chat(s, key, args)` 现集中注入默认 `prefix`（及 `guiButton`）占位符；所有 `unilogin.chat.*` 成功/提示/错误反馈均正确渲染 `[UniLogin]`，E2E 与单测均断言无 `{prefix}`/`{guiButton}`/`{attempts}` 残留。
8. **自动登录永远返回 33**：`maybeAutoLogin` 的 PREMIUM_AUTO / IP_SESSION 分支从未设置 `o.code=0; o.authenticated=true`；已修并由 `PremiumFlowTest` 验证。
9. **relock 丢失兼容客户端状态**：`startEpisode` 曾无条件清空 `hello/clientCompatible/mode`，导致 `/logout`、`/unregister` 后无法按契约发 `MODE_STATE(GUI,REAUTH)+OPEN_GUI(REAUTH)`；现保留并在新 episode 后发送（`/logout` → form=LOGIN；`/unregister` → form=REGISTER），同时清除 `chatGuided` 避免重复引导。`/login gui` 的 `MODE_STATE.reason` 修正为 `3 COMMAND`（`OPEN_GUI.reason=1`），`MODE_SWITCH(GUI)` 为 `2`。
10. **`proxy.mode` / 未确认 IP Fail-Closed**：`ForgeBridge.isIpConfirmed` 对任何非 `NONE` 的代理模式一律返回 `false` 并 ERROR（`proxy.mode` 未实现，不把代理地址当真实 IP）；`AuthManager` 的 IP 封禁/IP 会话/IP 注册上限全部以 `ipConfirmed` 为前提（回环/未确认 IP 同样跳过 `maxAccountsPerIp`，并补 `{limit}` 占位符）。
11. **强可信正版首次自动建号**（SCHEMA §3.3.2）：强可信且无账号 → 自动创建 `PREMIUM_VERIFIED`（`password_hash=NULL`）；`PREMIUM_AUTO_PASS`/`PREMIUM_OPTIONAL` 直接免密 `AUTHENTICATED` 并派发 `Register(PREMIUM_AUTO_PROVISION)` + `AuthSuccess(PREMIUM_AUTO)`；`REQUIRE_ALL` 保持锁定走首次设密（不新建第二账号、不派发 Register）；无强可信证据时不自动建号/不放行；非强可信到达无密码的 `PREMIUM_VERIFIED` 行 → 拒绝（不能使用或设置密码）。`TrueUuidBridge` 支持 `getStatus(ServerPlayer)` 与 `getStatus(UUID)` 反射，`isPremium()` 为 true 才强可信。
12. `I18n.stripFormatting` 按钮标记 `[[label|/cmd]]` 正确剥离 label；`unilogin.cmd.gui.*` 等 `{prefix}` 补齐。

## 2. 构建命令与结果

```powershell
cd D:\Project\UniLogin-worktrees\1.20.1-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build      # 或 .\gradlew.bat build
```

结果：`BUILD SUCCESSFUL`；`compileJava`、`processResources`、`test`、`jar`、`shadowJar`、`reobfJar`、`reobfShadowJar` 全部执行；**21 个测试全部 PASSED**。日志：`D:\Project\UniLogin-scratch\forge-impl-build8.log`（最终构建）。产物：`build\libs\UniLogin-1.0.0-1.20.1-Forge.jar`（唯一，21,595,206 B，sha256 `4e8be72b…`）。

## 3. 自动化测试（`./gradlew test`，JUnit 5，21/21 PASSED）

- **`ProtocolVectorsTest`（3）**
  - `allVectorsRoundTripByteExactly`：`docs/contracts/protocol-vectors.json` 全部 **16** 条向量：`wire[0]==messageType`、`wire[1..]==appFrame`、头校验、按类型 parse 再 encode 与 appFrame **逐字节相同**。
  - `authSubmitVectorPlaintextAndAadMatchCrypto`：`buildPlaintext` 与向量 `plaintextHex` 逐字节一致；`Crypto.aad(rid)`==`aadHex`（24B）；`authSubmit` 重编码==向量；`parsePlaintext` 还原 action/username/password；`wipe()` 后缓冲清零。
  - `headerValidationDistinguishesVersionMismatchAndMalformed`：magic/type 错→MALFORMED；version≠1→VERSION_MISMATCH；已注册/未注册 type 判断。
- **`I18nAndPasswordTest`（4）**：10 语种 × 162 键键集合与占位符集合全等；locale 归一化/回退/格式化/按钮剥离；BCrypt-SHA256 契约 KAT（80 字符规范串、随机盐、错误密码）；策略顺序 4→5→6→7→8 与危险字符拒绝（空格/引号/非 ASCII）。
- **`StorageTest`（4）**：真实 SQLite 文件（WAL 文件存在、唯一约束、登录会话/epoch、失败计数 3 次封号+900s、IP 失败 2 次封禁/解封、改密、logout、unban、`pending_restore` 首写优先/回填/删除、close→reopen 持久化）；`firstPasswordBindAndPurge`；`failureWindowIsPureAndResetsAfterExpiry`；H2 建库/读写/失败计数。
- **`AuthFlowTest`（1）**：不依赖 MC 服务端的真实状态机测试（真实 SQLite + 真实 RSA-2048 OAEP-SHA-256 / AES-128-GCM 帧 + fake bridge + 主线程队列）：Challenge → ClientHello → REGISTER → `AR(action=2, code=0, authMethod=1, remaining=0xFF)` → AUTHENTICATED；重连错密码 → `AR(code=1, remaining=2)` + ROT；新 nonce 正确密码 → OK；审计含 REGISTER 且无密码/哈希；`failed_attempts=0`、`sessionEpoch=2`。
- **`PremiumFlowTest`（4）**：SPI 强可信自动建号+免密（`PREMIUM_VERIFIED`、hash NULL、`last_login`、epoch=1、无 IP 会话、无 Challenge、Register(PREMIUM_AUTO_PROVISION)+AuthSuccess(PREMIUM_AUTO)、API 查询；并验证无强可信时**不**自动建号/仍锁定）；非强可信到达无密码 premium 行 → 拒绝且不能设密，SPI 存在时自动免密且不派发 Register；`REQUIRE_ALL` 首次设密（单行更新、无重复账号、无 Register 事件、AuthSuccess(PASSWORD)）；TrueUUID 反射桥（`PREMIUM_VERIFIED`/`ONLINE_MODE`→true，`OFFLINE_FALLBACK`/`UNKNOWN`/null→false）对 test-only 上游 API stub。
- **`CommandFlowTest`（4）**：`welcomeProjectionFollowsContract`（空/`{player}`/`&` 去码/换行/512B UTF-8 码点截断）；`chatCommandLifecycleRegisterLoginChangeLogoutUnregister`（真实状态机：`/login` 未注册→`/register`→`/changepassword`→`/logout`（新 Challenge + GUI `REAUTH` ModeState/OpenGui(LOGIN,REAUTH)）→`/login` 新密码→`/unregister`；每条成功反馈 `[UniLogin]` 前缀且无 `{prefix}`；审计 REGISTER/PASSWORD_CHANGE/LOGOUT 且无密码/哈希；chat 反馈不回显密码）；`loginGuiReopensGuiAndAdminCommandsWorkWithAudit`（默认 challenge 369 B、welcome 空；`/login gui` → ModeState(GUI,1,reason=3)+OpenGui(form=REGISTER,reason=1) 及冷却抑制；非管理员拒绝；CONSOLE：`/unilogin register/info/changepassword/unban/binduuid/migrate/purge(prompt+confirm)/reload/help`；`info` 不输出 hash/密码；审计 ADMIN_CMD/DENIED 等且无密码/哈希）；`unconfirmedIpSkipsRegistrationLimitAndIpRiskControls`（`ipConfirmed=false` 时 4 个账号同 IP 均成功；`true` 时第 5 个被 22 拒绝）。
- **`ForgeBridgeProxyTest`（1）**：`VELOCITY`/`BUNGEE` 的 `proxy.mode` 永不确认 IP；`NONE` 无玩家/服务器时安全返回 false。

## 4. 存储/驱动独立探针（shadow jar，非测试 classpath）

`D:\Project\UniLogin-scratch\forge-impl-probe\`：`SqliteProbe`（`org.sqlite.JDBC` → WAL `wal`）；`DdlProbe`（shadow jar 驱动执行 `sqlite.sql` 12 条，4 表 + 8 索引）；`H2Probe`（relocated `io.github.codfish789.unilogin.libs.h2.Driver` 建表/插入/查询 `ok`）。

## 5. Dedicated Server / 协议 / 命令 E2E

harness：`cross-e2e\run-e2e.ps1 -Server forge -Jar <jar> -Scenario full`（真实 Forge 47.4.32、端口 25665、干净 world/config、online-mode=false、JDK17）。

| 运行目录（`cross-e2e\logs\runs\`） | jar | 结果 |
| --- | --- | --- |
| `forge-20261223-202916` | 20:27 | FAIL：sqlite JNI relocation `NoClassDefFoundError` |
| `forge-20261223-203624` / `-203729` | 20:36 | FAIL：DDL 尾围栏 `unrecognized token: "```"` |
| `forge-20261223-204008` | 20:39 | FAIL：dedicated 误判 EXEMPT（无 Challenge） |
| `forge-20261223-204937` | 20:48 | FAIL：`ERR_PASSWORD_CHARSET(6)`（密码数组被 wipe 清零） |
| `forge-20261223-205736` | 20:56 `d40c849b…` | **PASS：raw 协议 23/23** |
| `forge-20261223-210110` | 20:59 `58b73038…` | **PASS：raw 协议 23/23**；welcome 曾为该 jar 的 `Welcome, <player>!`（已按 verifier 契约定正，见下） |
| `forge-20261223-212724` | 21:22 `a6e3795` | FAIL（命令路径）：指引每 tick 刷屏 + 字面 `{prefix}` |
| `forge-20261223-213437` | 21:31 `af905295…` | 命令 25/25 PASS；仍有 `{prefix}`（已修） |
| **`forge-20261223-214219`** | **最终 `4e8be72b…`（`7657182`）** | **命令 E2E：26/26 checks PASS，含 "chat feedback contains no unreplaced placeholders" 检查；`/unilogin info` 非 OP 拒绝、`/login gui`、`/register`、`/login`、错密码、`/changepassword`、`/logout`、`/unregister`（默认禁用→正确拒绝）等** |
| **`forge-20261223-214425`** | **最终 `4e8be72b…`（`7657182`）** | **raw full E2E：23/23 steps PASS**（Challenge→Hello→ModeState→OpenGui→ModeSwitch→LOGIN unknown→AR(2)+ROT→REGISTER→OK→新连接 LOGIN→OK→错密码→AR(1,remaining 2)+ROT→正确密码→OK） |
| **`forge-20261223-214953`** | **最终 `4e8be72b…`（`7657182`）** | **命令 E2E 终跑 26/26 PASS + 审计/DB 快照**：无 ClientHello 宽限 ~2.0s 后仅 1 条 `/register` 指引（1s 窗 1 条）；未认证 `/logout` `/changepassword` `/unregister` `/unilogin info` 均被 "You cannot use this command before logging in." 拦截；`/register` mismatch→"The two passwords do not match."、成功→`[UniLogin] Registration successful...`（无 `{prefix}`）；`/logout`、错/对 `/login`、`/changepassword`、已认证重复 `/login`、`/register`、`/unilogin help`、非 OP `/unilogin info` 全部符合；`/unregister` 默认禁用→被拦截且账号/会话保留；审计：REGISTER self、LOGOUT×3、PASSWORD_CHANGE self、ADMIN_CMD info DENIED ERR_NO_PERMISSION；DB：OFFLINE、password_hash 80B、failed_attempts=0；日志/审计/客户端日志全文搜测试密码字面量 0 命中 |

最终 jar（sha `4e8be72b…`）两次 E2E：
- `forge-20261223-214219`：`client-result.json` `pass=True`, `checks=26`, `failedChecks=0`；transcript 含 `[UniLogin]` 正确前缀、无占位符。
- `forge-20261223-214425`：`client-result.json` `pass=True`，23 steps；`summary.json` `serverReady=True`, `jarSha256=4e8be72b…`。
- 该最终 jar 的 Challenge 默认 `appFrameLen=369`（welcome 为空、title=UniLogin），与 Fabric/NeoForge 一致；`wireLen=370`（scout 实测）；自定义 `serverAnnouncement` 投影由自测与单测验证（见下）。
- 服务端日志：`storage=SQLITE status=OK`、config+db/WAL 生成、无客户端类加载异常、无 tick 异常、正常 stop。

### 5.1 自建真实服务器聊天/命令/管理员/聊天取消 E2E（impl-forge2 私有副本，端口 25688）

为避免与 scout 的 25665 harness 相撞：复制 `cross-e2e\servers\forge` → `forge-impl-probe\server-chat`，装入最终 jar；`server.properties`: `server-port=25688`、`online-mode=false`、`enforce-secure-profile=false`、`eula=true`；`ops.json` 中 `OpAdmin` 为 OP4（offline UUID `dd472cbf…`）；`config/unilogin/config.json` 将 `commands.logout.enabled=true`、`commands.unregister.enabled=true`、`language.serverAnnouncement="&eWelcome {player}! &bHave fun"`（其余默认；`unregister` 默认 false 属契约默认，此处仅为覆盖该命令而显式启用）。
脚本：`D:\Project\UniLogin-scratch\forge-impl-probe\chat-e2e.js`（真实 minecraft-protocol 1.68.0 1.20.1 客户端，3 个连接：`ChatUser`、`OtherUser`、`OpAdmin`）；启动器 `run-chat-e2e.ps1`。结果：**`pass=true, total=35, failed=0`**（`chat-e2e-result.json`、`chat-e2e.log`；服务端 `server-chat-stdout.log`、`server-chat\logs\latest.log`、`unilogin-audit.log`）。

覆盖并通过的 35 项检查（摘要）：
- 自定义公告：Challenge `title="UniLogin"`、`welcome="Welcome ChatUser! Have fun"`（`&` 去码、`{player}` 替换）、`appFrameLen=369+24=393`。
- ClientHello(CHAT) → `guide.chatMode`（含 `[UniLogin]` 前缀与可点击按钮文本）。
- `/login gui` → `MODE_STATE(mode=1, guiOpen=1, reason=3 COMMAND, remaining>=1)` + `OPEN_GUI(form=2 REGISTER, reason=1 COMMAND_LOGIN_GUI)`（真实服务器验证）。
- `/login` 未注册 → 错误反馈 + 引导；`/register <pw> <pw>` → 自动登录；`/changepassword` → 成功；`/logout` → 成功 + 新 Challenge + `MODE_STATE(GUI, guiOpen=1, reason=5 REAUTH)` + `OPEN_GUI(form=1 LOGIN, reason=3 REAUTH)`（真实服务器验证 relock GUI 重开）；`/login` 新密码 → 成功；`/unregister` → 账号删除 + 重新锁定，**无**聊天指引/提醒刷屏（兼容 GUI 客户端走 GUI relock）。
- 聊天取消（1.19+ 安全签名路径）：未登录玩家发送纯聊天 `SecretChatText7788` → 仅本人收到 `missingSlash` 提示，**不回显输入、不广播**（`OtherUser` 未收到），服务端日志 0 命中；`/msg OtherUser SecretMsg7788` 与 `/help` 被白名单拦截（`You cannot use this command before logging in.`），未投递、未回显；未登录 `/unilogin info TargetOne` 同样被拦截且无信息泄露。
- OP4 玩家 `OpAdmin`：`/register` 后执行 `/unilogin register TargetOne <pw>`、`/unilogin info TargetOne`（输出 registered/source/UUID/注册时间/IP/失败次数/封禁/会话；不含 hash/密码）、`/unilogin changepassword`、`/unilogin unban`、`/unilogin binduuid … 12345678-1234-4123-8123-123456789abc`、`/unilogin purge 1`（prompt，不删）→ `/unilogin purge 1 confirm`、`/unilogin help`、`/unilogin reload` 均成功；非管理员未登录 `/unilogin info` 被拒。
- 占位符：全部 system 消息无 `{prefix}`/`{guiButton}`/`{attempts}`/`{limit}` 字面残留；所有成功反馈以 `[UniLogin]` 前缀开头。
- 指引速率：无 ClientHello 的 `OtherUser` 仅收到 1 条首指引（+10s 后才可能有 reminder，不再是每 tick）。
- **日志脱敏（真实 Forge 日志）**：对 `server-chat-stdout.log`、`server-chat-stderr.log`、`server-chat\logs\latest.log`、`server-chat\logs\debug.log`、`server-chat\logs\unilogin-audit.log`、`chat-e2e.log` grep `E2ePass!2345|NewPass!6789|OpPass!2345|TargetPass1!|NewTarget1!|SecretChatText7788|SecretMsg7788` → **0 命中**；grep `issued server command` → **0 命中**。`LogRedaction` 过滤器已安装在 8 个 appender（启动日志可见）。
- **审计**：`unilogin-audit.log` 16 行，含 `REGISTER`（self/admin）、`PASSWORD_CHANGE`、`LOGOUT`（COMMAND_LOGOUT/SELF_UNREGISTER）、`ADMIN_CMD`（register/info/changepassword/unban/binduuid/purge PROMPT+SUCCESS/reload）、`UNBAN`、`MIGRATION`（admin_binduuid）；均无密码/哈希/盐。

## 6. 未验证项与已知限制（诚实声明）

### 6.1 未实机验证

- **客户端 GUI 的真实渲染/交互**：`client/ClientState`、`UniLoginScreen`、`ClientEvents`、`ClientConfig` 已编译/打包/通过状态机设计审查，但 E2E 客户端是 headless 原始协议客户端，**未启动真实 Minecraft 客户端点击验证** GUI 布局、Tab/Enter/粘贴、掩码切换、`/login gui` 后实际弹窗、`Esc` 模态、其他模组弹窗不能顶掉登录界面、快捷键与 `client.json` 写入。GUI 逻辑仅编译级验证；`ClientState` 的挑战解析/提交/错误切换未做自动化 UI 测试。
- **TrueUUID 真机**：未安装真实 TrueUUID 模组；仅通过 `src/test/java/cn/alini/trueuuid/api` 的上游 API stub 验证反射路径（`getStatus(UUID)` → `AccountStatus.isPremium()`），并在 Forge 层保留 `getStatus(ServerPlayer)` 优先调用；未实机联调。SPI 路径由 `PremiumFlowTest` 的 `PremiumVerifier` 验证（`PREMIUM_VERIFIED`/`ONLINE_MODE`）。`trustNonOfflineUuidAsPremium` 启发式（UUIDv4 + textures 验签）**未实现**（默认 false，不安全方向保持关闭）；`PREMIUM_OPTIONAL` 已认证 `/register` 可选绑密代码存在但未 E2E；正版改名路径代码存在但未 E2E。
- **MySQL / MariaDB / PostgreSQL**：DDL（SCHEMA §4 抽取）与 relocated JDBC 驱动已打包、连接参数走 `storage.jdbc.*`；**未连接真实数据库实例验证**；H2 仅单测（非 relocate classpath）+ shadow jar 驱动基础探针。
- **未登录保护逐项实机**：Forge 事件处理器全部注册并编译（交互/攻击/伤害/破坏/放置/丢弃/拾取/容器/骑乘/跨维/睡觉/聊天/命令白名单；tick 拉回/清零移动/饥饿/氧气/火焰/关闭容器）；**未用真实客户端逐项实机验证**；`pending_restore` 的 safeSpawn/inventoryBackup 恢复路径默认关闭、未实机验证。Tab 补全限制、完全相同 UUID 顶号见 6.2。
- **代理转发**：`proxy.mode=BUNGEE/VELOCITY` 未实现 → 按 RUNTIME §3.7 Fail-Closed：`isIpConfirmed=false` 且 ERROR 日志，IP 封禁/IP 会话/IP 注册上限全部禁用（不把代理地址当真实 IP）。真实代理链路（转发头、Velocity 签名）未实现/未验证。
- **权限节点桥**：仅 OP 等级（`getProfilePermissions`）；未集成 LuckPerms 等 `unilogin.admin.*` 节点。
- **原版 `issued server command` 日志过滤**：真实聊天/命令 E2E 中该行 0 命中（过滤器已装入 8 appender；凭据 0 命中）；未单独构造“其他模组日志含凭据”的场景验证过滤器匹配范围。

### 6.2 已知功能边界

- **完全相同 UUID 的同名重复登录**：原版 `PlayerList.placeNewPlayer` 在 `PlayerLoggedInEvent` 之前即踢旧连接，纯 Forge 事件层无法阻止；本实现能拦截 `username_lower` 相同但 UUID 不同（大小写变体）及同 UUID 残留会话（拒绝新连接），但无法阻止原版对完全相同 UUID 的顶号。后续需 Mixin/核心修改（未做）。
- **Tab 补全限制**：未拦截未认证玩家的命令/玩家名补全（Forge 1.20.1 无公开补全事件；未做包拦截/Mixin）。
- **命令默认值**：`commands.logout.enabled` 默认 **true**、`commands.changepassword.enabled` 默认 true、`commands.unregister.enabled` 默认 **false**（RUNTIME 默认）；本自测为覆盖 `/unregister` 显式启用了它。`/unilogin` 根/别名在 server starting 注册，`reload` 改变别名根名需重启（多数配置热更新）。
- **`serverAnnouncement` 配置值禁止换行/控制字符（RUNTIME §2.1）**；`welcome` 的 `\n` 保留/截断逻辑由单元测试直接用投影函数验证（配置中含换行会被 ConfigLoader 置空并 WARN）。
- **`maxAccountsPerIp`**：仅对 `ipConfirmed=true` 生效；回环直连（127.0.0.1）视为未确认 → 不限制（符合 RUNTIME §3.8）；E2E 走回环，不覆盖 IP 限额场景，限额由 `CommandFlowTest.unconfirmedIpSkips...` 覆盖（fake bridge `ipConfirmed` 切换）。
- **`isIpConfirmed`**：非回环直连 IP 视为已确认；回环不签发/不校验 IP 会话与 IP 封禁。
- **Java 版本**：字节码 major 61；运行验证在 JDK 17。

## 7. 复现步骤（干净环境）

```powershell
cd D:\Project\UniLogin-worktrees\1.20.1-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build                       # 21 tests + Universal jar
# raw 协议 / 命令 E2E（scout harness；勿与其它 E2E 并发共用 servers\forge）
cd D:\Project\UniLogin-scratch\cross-e2e
powershell -NoProfile -ExecutionPolicy Bypass -File .\run-e2e.ps1 -Server forge `
  -Jar 'D:\Project\UniLogin-worktrees\1.20.1-Forge\build\libs\UniLogin-1.0.0-1.20.1-Forge.jar' -Scenario full
# 自有聊天/管理员/脱敏 E2E（私有复制服，端口 25688）
powershell -NoProfile -ExecutionPolicy Bypass -File D:\Project\UniLogin-scratch\forge-impl-probe\run-chat-e2e.ps1
```

注意：`JAVA_HOME` 若为 JDK 26，Gradle 8.1.1 在构建脚本编译阶段报 `Unsupported class file major version 70`。

## 8. 证据索引

- 构建/测试日志：`D:\Project\UniLogin-scratch\forge-impl-build8.log`（最终，21/21 PASSED）；测试报告 `build/reports/tests/test/index.html`、`build/test-results/test/*.xml`（工作树内生成，不入库）。
- 探针：`D:\Project\UniLogin-scratch\forge-impl-probe\{SqliteProbe,DdlProbe,H2Probe}.java`。
- 最终 jar E2E：
  - raw full 23/23：`cross-e2e\logs\runs\forge-20261223-214425\`（`summary.json` sha `4e8be72b…`）
  - 命令 26/26（含 placeholder 检查）：`cross-e2e\logs\runs\forge-20261223-214219\`
  - 命令 26/26 终跑 + 审计/DB 快照：`cross-e2e\logs\runs\forge-20261223-214953\`（含 `unilogin-audit.log`、`unilogin.db`；scout `cross-e2e\REPORT.md` §10）
  - 历史失败→修复：`forge-20261223-212724`（刷屏+prefix）、`-213437`（25/25 但 prefix 残留）、`-204937`（密码 wipe）、`-204008`（EXEMPT）、`-203624`（DDL）、`-202916`（JNI）
- 自有真实服务器聊天/管理员/脱敏 E2E：`D:\Project\UniLogin-scratch\forge-impl-probe\{chat-e2e.js,run-chat-e2e.ps1,chat-e2e-result.json,chat-e2e.log,server-chat-stdout.log,server-chat-stderr.log}` 与 `server-chat\logs\{latest.log,debug.log,unilogin-audit.log}`。
- 契约与向量：`docs/contracts/protocol-vectors.json`、`docs/contracts/{PROTOCOL,RUNTIME,SCHEMA,API,I18N_KEYS}.md`。

## 9. 2026-12-24 加固：Pre-Play 防顶号与未登录 Tab 补全拦截

> 本节是当前最终状态；§1–§8 保留 2026-12-23 基线（代码 `7657182`、jar `4e8be72b…`）原文。
> 加固代码提交：`a807563`（`fix(forge): reject duplicate logins pre-Play and block locked Tab completion`；已 push `origin/1.20.1-Forge`）。
> 加固后 clean build 产物：`build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`，`21,601,598` 字节，SHA-256 `de37f46b9061728c2b8c6bd157e83481fefa12b0537831aadf5e16a7e744243a`（2026-12-24 03:15:40）。

### 9.1 关闭的缺口与实现（Forge 47.4.32 上 Mixin 真实生效）

- **防顶号（Pre-Play 拒绝，旧连接不被踢）**：核对 Forge 47.4.32 字节码发现 vanilla 重复登录踢旧发生在 `PlayerList.getPlayerForLogin(GameProfile)`（由 `ServerLoginPacketListenerImpl.handleAcceptedLogin` 调用，**早于** `placeNewPlayer`），所以只在 `placeNewPlayer` HEAD 拦截会太晚。改为在 `ServerLoginPacketListenerImpl.handleAcceptedLogin` **HEAD** 注入（早于 login success 包与 `getPlayerForLogin`）：
  - `AuthManager.preJoinReject(UUID playerId, String name, UUID incomingUuid)`：只读内存 `sessions`；同 UUID（锁定或已认证会话均算）、同 `username_lower`（大小写不敏感）、或同非离线 incoming UUID → 返回本地化 `unilogin.kick.alreadyOnline`，否则 `null`。不修改会话/不写库/不发协议帧。每次拒绝写 1 条 `ALREADY_ONLINE` 审计（`level=WARN`、`action=deny_online`、`result=DENIED`、`reason=ERR_ALREADY_ONLINE`、`detail.incomingUuid`；pre-Play 时新连接尚非玩家，`actorIp` 为 `null`，避免把旧玩家 IP 误记为攻击者）。
  - `ForgeEvents.isExemptJoin(MinecraftServer, String playerName, Config)`：从 `PlayerLoggedInEvent` 原样抽出 online-mode 休眠/单机/LAN 豁免逻辑，登录阶段路径复用同一判定（RUNTIME §3.6：豁免时不做防顶号拦截）。
  - `ServerLoginPacketListenerImplMixin` → `ForgeLoginGuard.rejectDuplicateLogin(...)`：命中时调用 `ServerLoginPacketListenerImpl.disconnect(Components.fromLegacy(message))`（登录态 vanilla disconnect，**不发 S2C_KICK**）并 `ci.cancel()`；旧会话、旧连接、玩家列表完全不动。`onPlayerJoin` 原有同名/UUID 冲突检查保留为纵深防御。
- **未登录 Tab 补全拦截**：`ServerGamePacketListenerImplMixin` 注入 `ServerGamePacketListenerImpl.handleCustomCommandSuggestions` HEAD；`AuthManager.isLocked(player)` 为真时 `ci.cancel()` 静默丢弃（不计算/不返回任何补全，不泄露命令/在线玩家名）；已认证/EXEMPT 不拦截；异常时 fail-closed（取消 + ERROR 日志）。聊天命令解析（`chat_command`）不经过此方法，未受影响。
- **Mixin 接线（实测生效）**：
  - `src/main/resources/unilogin.mixins.json`：`required=true`、`compatibilityLevel=JAVA_17`、`package=io.github.codfish789.unilogin.forge.mixin`、`refmap=unilogin.refmap.json`、`defaultRequire=1`、两个 mixin。
  - `src/main/resources/unilogin.refmap.json`：`mappings` 与 `data.searge` 均含 official→SRG：`ServerLoginPacketListenerImplMixin.handleAcceptedLogin → m_10055_`、`ServerGamePacketListenerImplMixin.handleCustomCommandSuggestions → m_7741_`（对照 `build/createMcpToSrg/output.tsrg` 核对）。
  - 注册双路径：shadowJar manifest 的 `MixinConnector: io.github.codfish789.unilogin.forge.mixin.UniLoginMixinConnector`（日志 `Successfully loaded Mixin Connector [...]`）与 `UniLoginMod` 构造器的 `Mixins.addConfiguration("unilogin.mixins.json")`；manifest 另含 `MixinConfigs: unilogin.mixins.json`。`compileOnly`/`testImplementation org.spongepowered:mixin:0.8.5`，不 shade（Forge 自带 0.8.5；jar 中无 `org/spongepowered`）。
  - 实测日志：`Mixing ServerGamePacketListenerImplMixin from unilogin.mixins.json into net.minecraft.server.network.ServerGamePacketListenerImpl`；首个连接到达加载 `ServerLoginPacketListenerImpl` 时 `Mixing ServerLoginPacketListenerImplMixin ...`。`.mixin.out` 导出类 `javap -p` 可见注入 handler：`handler$zza000$unilogin$rejectDuplicateLogin(...)`、`handler$zzb000$unilogin$blockLockedCommandSuggestions(...)`。
  - 已知非致命警告：Mixin 0.8.5 打印 `Compatibility level JAVA_17 specified by unilogin.mixins.json is higher than the maximum level supported by this version of mixin (JAVA_13)` 后 `Compatibility level set to JAVA_17`；两个 mixin 均正常应用。

### 9.2 构建与自动化测试（实际执行）

```powershell
cd D:\Project\UniLogin-worktrees\1.20.1-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build --offline
```

结果：`BUILD SUCCESSFUL`（35s，`compileJava`/`processResources`/`test`/`jar`/`shadowJar`/`reobfJar`/`reobfShadowJar` 全执行）。**26 tests / 0 failed**：原 21 个全部保留通过 + 新增 5 个（`LoginGuardTest` 2、`MixinWiringTest` 3）。日志：`D:\Project\UniLogin-scratch\hardening-wip\build-forge-5.log`。
- 最终 jar：`build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`（`build/libs/` 唯一），21,601,598 B，sha256 `de37f46b…`；manifest 含 `MixinConfigs`/`MixinConnector`；jar 内含 `unilogin.mixins.json`、`unilogin.refmap.json`、`.../forge/mixin/{ServerLoginPacketListenerImplMixin,ServerGamePacketListenerImplMixin,UniLoginMixinConnector}.class`；无 Mixin 运行时被打入；`UniLoginMod.class` major 61；dedicated 启动无客户端类加载错误。
- `LoginGuardTest.duplicateIdentityIsRejectedBeforeAnySessionMutationAndExistingSessionStays`：同 UUID、大小写变体、同 incoming UUID 异名均拒绝并返回精确本地化文案；无关玩家/null/空名放行；旧会话保持锁定、无 disconnect 调用；审计恰 3 条 `ALREADY_ONLINE`（WARN/deny_online/DENIED/ERR_ALREADY_ONLINE/actorIp null/detail.incomingUuid，无密码）；quit 后身份立即可复用。
- `LoginGuardTest.exemptSessionIsNotLocked`：EXEMPT 会话 `isLocked=false`（Tab 拦截不适用于豁免）。
- `MixinWiringTest` ×3：config/refmap 与注解/目标类一致（含 official→SRG）、两个 handler 均 `@Inject` at HEAD + cancellable、无客户端类型、无 runtime 时 guard 安全返回 false。

### 9.3 真实 Forge 47.4.32 Dedicated Server + raw 客户端 E2E（28/28 PASS）

harness：`D:\Project\UniLogin-scratch\hardening-e2e\`（私有服务器副本 `server-forge`、端口 25695、每轮清空 world/config/db；`run-forge.ps1` + `client\hardening-e2e.js`，真实 minecraft-protocol 1.68.0 1.20.1 raw 客户端，online-mode=false，无 UniLogin 客户端 Mod；用户名 `DupA`/`dupa`/`Bystander`/`TabUser`，仅一次性测试密码且不落日志）。
- 被测 jar：sha256 `de37f46b9061728c2b8c6bd157e83481fefa12b0537831aadf5e16a7e744243a`（21,601,598 B）；`Done (2.374s)!`，`storage=SQLITE status=OK`，`uncaughtException=false`，`clientClassLoadError=false`。
- 证据目录：`hardening-e2e\logs\hardening-forge-3-20261224-031604\`（`summary.json`、`server-stdout.log`、`server-latest.log`、`unilogin-audit.log`、`unilogin.db`、`client-result.json`、`client\*.log`、`runner.log`）。`client-result.json`：`pass=true, checks=28, failed=0`。
- 关键结果（均来自真实服务器/raw 客户端）：
  1. A(`DupA`) 收到无客户端引导 → `/register` 成功并已认证 → `/unilogin help` 有响应。
  2. B1 用完全相同用户名 `DupA`（离线模式 ⇒ 相同 UUID）再连：**170ms 内在登录阶段收到 vanilla `disconnect`**，文案 `This account is already online on another connection. This connection was refused.`；`loginOk=false`、从未进入 Play；A 无 disconnect、仍在线。
  3. B2 用大小写变体 `dupa`（同 `username_lower`、不同离线 UUID）再连：90ms 内同样被登录阶段拒绝、同文案；A 仍在线。
  4. A 在两次顶号尝试后仍可执行已认证命令：`/changepassword <old> <new>` → `[UniLogin] Password changed. All previous sessions have been revoked.`；A 全程未断线。
  5. 无关玩家 `Bystander` 仍可正常入服并收到未登录注册引导。
  6. `TabUser` 未登录（收到注册引导、未注册）时发送 4 个真实 `tab_complete` 包：`/reg`、`/log`、`/msg Dup`（在线玩家名泄露向量）、纯文本 `Dup` → 各 1.7s 窗口内**均无 `tab_complete` 响应**（锁定态共收到 0 个补全包）。
  7. 随后 `TabUser` 用聊天命令 `/register` 成功（被丢弃的 Tab 请求不影响认证状态机/命令解析），`/unilogin help` 有响应。
  8. 已认证后同一类请求即时得到正常答案：`/reg` → `["register"]`；`/log` → `["login","logout"]`；`/chang` → `["changepassword"]`；`/msg Dup` → `["DupA"]`（在线玩家名正常补全）；A 结束时仍在线。
- 服务端日志佐证（`server-stdout.log`）：
  - `DupA joined the game` 仅 1 次（03:16:35）；`DupA left the game` 仅在其被动结束 E2E 的 03:16:52 出现一次（`Disconnected`），此前无 A 的断线；
  - 两次 `UniLogin refused duplicate connection before login success: DupA` / `: dupa`，对应两条 `ServerLoginPacketListenerImpl ... lost connection: This account is already online ...`（均为**新**连接）；
  - `Bystander`/`TabUser` 正常 `joined the game`；`stop` 后 `UniLogin stopped`、exit 0。
- 审计（`unilogin-audit.log`，5 行）：`REGISTER`×2（DupA、TabUser）、`ALREADY_ONLINE`×2（WARN/`deny_online`/target=DupA/actorIp=null/incomingUuid 分别 exact 与 variant UUID）、`PASSWORD_CHANGE`×1；无密码/哈希/盐/凭据。
- 说明：`/unilogin` 根命令只注册一个 greedy `args` 参数（无子命令 literal，见 `UniLoginCommands.registerAdmin`），Brigadier 对 `/unilogin ` 本就没有补全项，故未用作“已认证仍可补全”的判据；判据为 `/reg`、`/log`、`/chang`、`/msg Dup`。1.20.1 纯文本玩家名补全由客户端本地处理，服务端侧玩家名泄露向量是 `/msg <target>` 的实体参数补全（已测）。
- 复现：
```powershell
$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
powershell -NoProfile -ExecutionPolicy Bypass -File D:\Project\UniLogin-scratch\hardening-e2e\run-forge.ps1 `
  -Jar 'D:\Project\UniLogin-worktrees\1.20.1-Forge\build\libs\UniLogin-1.0.0-1.20.1-Forge.jar' `
  -Port 25695 -Label hardening-forge -ClientScript 'D:\Project\UniLogin-scratch\hardening-e2e\client\hardening-e2e.js'
```

### 9.4 未验证 / 限制（加固范围，诚实标注）

- 真实 Minecraft 客户端中按 Tab 的 GUI 视觉行为未由本任务验证（raw `tab_complete` 包层已验证；真实客户端由 `client-e2e` 另行用候选 jar 快照验证）。
- online-mode=true（正版 UUID）下同 UUID 拒绝未实机跑（与离线路径共用同一 `UUIDUtil.getOrCreatePlayerUUID` + `preJoinReject` 代码；离线同 UUID/大小写变体已实测）；正版改名/跨服/代理场景未验证。
- EXEMPT（online-mode 休眠/LAN 豁免）的防顶号跳过与 Tab 放行仅代码+单测（`isLocked` EXEMPT=false），未实机 LAN；若运行中热改配置使原本 EXEMPT 的旧会话变为受管，可能短暂被视为同名占用（未验证/未处理）。
- 与其他 Mod 的补全覆盖/联调未做；“不破坏其他模组补全”体现为已认证/EXEMPT 完全不拦截（不改写 vanilla 流程）。
- 未重跑 scout 的旧 raw/命令/聊天全套 E2E（本次只新增 hardening E2E；原 21 测试保留通过；旧 E2E 快照仍对应 `4e8be72b…`）；已请 scout-modern/verifier 用新 jar `de37f46b…` 复测回归。

## 10. 2026-12-24 跨加载器 discriminator P0 修复（task-26，最终状态）

> 本节为当前最终状态，覆盖 §1–§9 的 jar/sha（代码基线保留全部加固与测试）。
> 代码提交：`fd5d0aa`（`fix(network): send raw custom payloads on both sides so discriminator always equals message type`；已 push `origin/1.20.1-Forge`）；本文件随后以 `docs(verification)` 提交。
> 最终 clean build 产物：`build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`，**21,601,495** 字节，mtime 2026-12-24 03:59:27，SHA-256 **`24f684f914dff8a92861c63ecbb0c24f003c69cec1d7ee3ecfae2674cc5dd442`**；`./gradlew clean build --offline`（JDK17）→ BUILD SUCCESSFUL，**29/29 tests PASS**。

### 10.1 缺陷与根因（真实 Fabric 客户端→Forge 服务端，旧 jar `de37f46b`）

- 现象：Fabric 客户端发起 `minecraft:register`（含 `unilogin:auth`）后，Forge 服务端 `SimpleChannel.isRemotePresent` 变 true；旧 `Network.sendToPlayer` 分支走 `SimpleChannel.send(...)`，所有 S2C 帧首字节 discriminator 全为 **0x13**（appFrame 头部 type 正确 0x02/0x03…），Fabric 客户端以 `VIOLATION header type does not match discriminator` 拒绝 → GUI 不弹、60s 超时。raw 客户端不注册 channel，总走 raw fallback，故旧 raw E2E 未暴露。
- 根因：Forge 47.4.32 `IndexedMessageCodec` 的 `types` 为 `Object2ObjectArrayMap<Class<?>, MessageHandler<?>>`，`findMessageType(msg)` 按 **class** 查 index；9 个 type 全注册为同一 `WireMessage.class`，最后注册的 0x13 覆盖全部，SimpleChannel 编码出的 discriminator 恒为 0x13。`decode/consume` 则按 `indicies`（discriminator u8→handler）分派，不受 class 冲突影响（已对 Forge 源码核实）。

### 10.2 修复（`forge/Network.java`、`client/ClientState.java`）

- **S2C 一律 raw**：`Network.sendToPlayer` 删除 `CHANNEL.send`/`isRemotePresent`/`PacketDistributor` 分支，始终 `FriendlyByteBuf(wire)` + `player.connection.send(new ClientboundCustomPayloadPacket(CHANNEL_ID, buf))`，`wire = [type u8] || appFrame`。
- **C2S 一律 raw**：`ClientState.send` 改用 `Network.buildWire(type, appFrame)` + `ServerboundCustomPayloadPacket(Network.CHANNEL_ID, buf)`（不再 `SimpleChannel.sendToServer`；原实现虽已是 raw，本次统一到同一个 wire builder 并加源码守卫）。
- 新增 `Network.buildWire(int type, byte[] appFrame)`：显式 `[type] || appFrame`（长度/类型范围校验），双向共用，discriminator 不可能再与 messageType 失配。
- **接收路径保留**：`NetworkRegistry.newSimpleChannel(CHANNEL_ID, () -> "1", v -> true, v -> true)` + 9 条无方向 `registerMessage(type, WireMessage.class, …)` 不变。Forge 已 patch `ServerGamePacketListenerImpl.handleCustomPayload` 与 `ClientPacketListener.handleCustomPayload` → `NetworkHooks.onCustomPayload` → `NetworkRegistry.findTarget(channel)` → SimpleChannel `consume`（按 discriminator 索引）→ 原 decoder/handler；故 Forge 服务端接收 raw（Fabric/Forge 客户端）与 Forge 客户端接收 raw（Fabric 服务端/Forge 服务端）均走同一解码路径。
- 防顶号（`ServerLoginPacketListenerImplMixin`/`ForgeLoginGuard`）、Tab 补全拦截（`ServerGamePacketListenerImplMixin`）、聊天/命令/审计/i18n 逻辑未改动，全部加固测试与 E2E 回归通过（见 10.4）。
- 新增 `NetworkWireTest`（3 tests）：① `wireEnvelopeIsTypeThenAppFrameForEveryMessageType`（9 个 type 的 `[type]||appFrame` 布局、唯一性、范围校验）；② `serverSendPathIsRawOnlyNotSimpleChannel`（源码断言 `CHANNEL.send(`/`isRemotePresent`/`PacketDistributor` 不存在，`ClientboundCustomPayloadPacket` + `buildWire` 存在，9 条接收注册与 accept-all 谓词保留）；③ `clientSendPathIsRawOnlyWithExplicitDiscriminator`（`ServerboundCustomPayloadPacket` + `buildWire`，无 `sendToServer`）。测试由 26 → **29**。

### 10.3 合成复现（不依赖真实 Fabric 客户端；`forge-impl-probe/register-channel-e2e.js`）

真实 1.20.1 raw 客户端（minecraft-protocol 1.68.0）先收 Challenge（raw fallback，disc=0x01），随后发送 `minecraft:register` 负载 `unilogin:auth\0`（NUL 结尾，Forge `MCRegisterPacketHandler` 格式）使 `isRemotePresent=true`，再发 ClientHello / ModeSwitch，检查每个 S2C 帧的 discriminator 与 appFrame.type：

- **旧 jar `de37f46b`**（`register-channel-old-de37f46b.json`）：ModeState/OpenGui 收到 `discriminator=0x13, appFrame.type=0x02/0x03`，ModeSwitch 后 ModeState 仍 0x13 → **3 FAIL**（复现线上 P0）。
- **最终 jar `24f684f9`**（`register-channel-final-24f684f9.json`）：Challenge disc 0x01；ModeState disc **0x02** / OpenGui disc **0x03** / ModeSwitch→ModeState disc 0x02，appFrame type 对应一致（mode=1,guiOpen=1,reason=1 CLIENT_HELLO；OpenGui form=2,reason=0；切 CHAT 后 mode=2,guiOpen=0,reason=2）→ **9/9 PASS**。
- 过程日志：`forge-impl-probe/rc-run-dbg-refl.log`、`rc-server-*.log`（仅调试期间；正式源码无调试输出，`UNILOGIN-DBG` 已移除，`NetworkWireTest` 守卫）。

### 10.4 最终 jar（`24f684f9…`，`fd5d0aa`）回归结果

| 测试 | 结果 | 证据目录 |
| --- | --- | --- |
| `./gradlew clean build --offline`（JDK17） | BUILD SUCCESSFUL，**29/29 tests PASS** | `forge-impl-build-cross3.log` |
| raw 协议 full（cross-e2e，端口 25665） | **23/23 PASS**；`summary.json` sha=`24f684f9…`、`serverReady=true` | `cross-e2e\logs\runs\forge-20261224-040012\`（增量构建 99551e18 同源亦 23/23：`forge-20261224-035438`） |
| 命令路径 main（command-e2e.js，26 checks，含 placeholder 检查） | **26/26 PASS** | `cross-e2e\logs\runs\forge-20261224-040057\`（99551e18：`forge-20261224-035732`） |
| 加固：Pre-Play 防顶号 + 未登录 Tab 拦截（hardening-e2e，28 checks） | **28/28 PASS**；mixin 导出 2 个类；A 全程在线 | `hardening-e2e\logs\hardening-forge-final-20261224-040154\`（99551e18：`hardening-forge-cross-20261224-035820`） |
| 合成 registered-channel discriminator（10.3） | **9/9 PASS**（旧 jar 3 FAIL） | `forge-impl-probe\register-channel-final-24f684f9.json` |
| **真实 Fabric 客户端→Forge 服务端 GUI 注册闭环**（client-e2e `register` 场景，29 checks） | **29/29 PASS**（xforge4，最终 jar `24f684f9…`，commit `fd5d0aa`，玩家 Player386，tick 404） | `client-e2e\logs\xforge4-*.log`、`xforge4-unilogin.db`、`client-e2e\screenshots\cross-forge-24f684f9\xforge4-*.png`；`REPORT.md` §4.7 |
| 同上，增量构建 `99551e18…`（同源码） | **29/29 PASS**（xforge3，Player388） | `client-e2e\logs\xforge3-*.log`、`screenshots\cross-forge-99551e18\` |
| 旧 jar 失败证据（复现） | 0x13 拒绝：`xforge1`（4e8be72b）、`xforge2`（de37f46b） | `client-e2e\logs\xforge{1,2}-*`、`FORGE-CROSSLOADER-FINDING.md` |
| **scout-modern 独立复跑（最终 jar `24f684f9…`，快照 `cross-e2e\downloads\candidates\forge-040449.jar`）** | raw full **23/23 PASS**（`forge-20261224-040501`，exit 0，audit 1 行 REGISTER self）；command main **26/26 PASS**（`forge-20261224-040548`，exit 0，audit 6 行：REGISTER self、LOGOUT×3、PASSWORD_CHANGE、ADMIN_CMD info DENIED；DB OFFLINE/80B hash/failed_attempts=0） | `cross-e2e\logs\runs\forge-20261224-040501\`、`forge-20261224-040548\`；scout `REPORT.md` §0/§10.13 |

xforge4 关键时间线（来自 client-e2e）：`Player386 joined` → `Challenge accepted` → `rx readable=13 head=02554c474e000102`（discriminator 0x02 正确）→ OpenGui → **LoginScreen 弹出**（tick 147）→ 注册成功/GUI 关闭（audit `REGISTER self SUCCESS`、`authenticated`）→ 登录后移动 `dist=10.79` → DONE。29 项含 Esc/掩码显隐/mismatch/短密码/切聊天+指引/未登录移动 0.00/`/login gui` 重开/注册成功/移动解锁；11 张真实 framebuffer 截图。

### 10.5 剩余未验证 / 限制

- **Forge 客户端→Fabric 服务端**：本轮**未测**——未构建 Forge 客户端 E2E harness（无真实 Forge 客户端启动；`client/UniLoginScreen` 仍仅编译/打包）。C2S 修复由源码/单测（`ClientState.send` 用 `Network.buildWire` + `ServerboundCustomPayloadPacket`）与 raw 协议客户端 C2S 帧（`wire=[0x11]||appFrame`、`[0x13]||appFrame` 在全套 raw E2E 中正确被 Forge 服务端解码）间接证明；真实 Forge GUI 客户端发送 ClientHello/AuthSubmit 的端到端链路未实机。
- **真实 Forge 客户端 GUI（Forge→Forge）在 S2C 改 raw 后的接包路径未实测**：S2C 改 raw 后，Forge 客户端需经 `ClientPacketListener.handleCustomPayload` → `NetworkHooks.onCustomPayload` → `NetworkRegistry.findTarget(unilogin:auth)` → SimpleChannel `consume`（按 discriminator）回到原 decoder/handler。该路径仅由 Forge 字节码/源码核实（`ClientPacketListener.handleCustomPayload` 与 `ServerGamePacketListenerImpl.handleCustomPayload` 均调用 `NetworkHooks.onCustomPayload`），并有合成 registered-channel 的 raw 接收（服务端）与真实 Fabric 客户端 xforge4 为证；**未启动真实 Forge 客户端**做 Forge→Forge 或 Forge→Fabric 的 GUI 实测。
- 旧 §9.4 的其余限制仍有效（online-mode 正版 UUID 防顶号未实机、代理真实转发未实现 Fail-Closed、GUI 其他模组弹窗、真实 TrueUUID 模组等）。
- 本节后不再有代码改动；任何后续改动应重新做 raw/command/hardening/client-e2e 四类回归。
- 说明：scout 的 raw/command 客户端不发送 `minecraft:register`/FML 频道注册，因此其两次独立复跑只确认最终 jar 在 raw fallback 路径无回归与审计正常；P0 具体触发路径（registered-channel）以 client-e2e 真实 Fabric 客户端 xforge4 29/29、hardening 28/28 与合成 register 9/9 为证据（scout REPORT §10.13 标注为“impl 自测/未独立触发”）。

---

## 11. UX_STANDARD 移植与 task-46 / task-52 收尾（2026-12-24 10:48；当前最终状态）

> 本节覆盖前文旧 jar 数字（`4e8be72b…` / `de37f46b…` / `24f684f9…` 均为历史证据）；当前最终产物以本节为准。

### 11.1 提交与产物

- 代码提交：`f3415cb`（`feat(ux): port unified UX standard to Forge 1.20.1 (AuthMe GUI, title/chat reminders, ghost resync, void isolation)`，31 文件 +3431/-121）+ `ef0aaf6`（`fix(forge): restore void travel and logout prefix for UX round`，5 文件未提交修复的审阅/提交）；本文件随后以 `docs(verification)` 提交。均已 push 至 `origin/1.20.1-Forge`。
- 契约：`docs/contracts/` 7 文件与 main@`406c08b` 一致未改；新增 `docs/UX_STANDARD.md` 原样副本（main@`d44da74…`，文件 SHA-256 `0b846c6a68a57237c42b7d42eb0cdd1cbe05d06b5dda6acf9033a17e99007612`）。
- 最终 clean build（`JAVA_HOME=JDK 17.0.20.1`，Gradle 8.1.1 wrapper，ForgeGradle 6.x，Forge 47.4.32）：`./gradlew clean build --no-daemon` → **BUILD SUCCESSFUL in 49s**（日志 `D:\Project\UniLogin-scratch\impl-forge3\clean-build-takeover.log`）。
- 最终产物：`build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`，**21,621,425 字节**，SHA-256 **`5f125037fe5239790355ff5af586e9a18e614185feeef24b7bdb24b9bd9cbe93`**（2026-12-24 10:48:14），Java 17 / major **61**；`META-INF/MANIFEST.MF` 含 `MixinConfigs: unilogin.mixins.json`；`net/minecraft/**`、`net/minecraftforge/**`、`com/mojang/**` 类条目 **0**；含 `unilogin.mixins.json` 与 `data/unilogin/dimension/void.json`、`dimension_type/void.json`；sqlite-jdbc 不 relocate，其余驱动/BCrypt relocate，同前。
- 自动化测试：**50 tests / 14 个测试类，0 failed / 0 errors**（`build/test-results/test/TEST-*.xml`，sum=50）：
  - 既有保留/加固：I18nAndPasswordTest 4、ProtocolVectorsTest 3、AuthFlowTest 1、CommandFlowTest 4、PremiumFlowTest 4、StorageTest 4、ForgeBridgeProxyTest 1、LoginGuardTest 2、MixinWiringTest 4、NetworkWireTest 3；
  - UX 新增：ClientViewPolicyTest 7、ReminderStyleTest 4、UxStandardConfigTest 4、IsolationPolicyTest 5（含 task-52 的 `allowLockedTravel` 用例）。
- `git status` 干净（仅本 docs 提交）；未改动 main、其他分支或预览包。

### 11.2 实现范围（UX_STANDARD）

- **配置**（`core/config/Config.java`、`ConfigLoader.java`）：`protocol.chatReminderDisplay` 默认 `title`（`chat` 可选；非法值回退 `title` + WARN）、`protocol.isolationMode` 默认 `lockdown`（`void` 可选；非法值回退 `lockdown` + WARN）、`protocol.chatReminderIntervalSeconds` 默认 **10**（0–300；0 只保留首次 guide）；写入生成配置、缺键兼容旧配置、大小写/空白归一化、`/unilogin reload` 热重载（测试 `UxStandardConfigTest`）。
- **GUI**（`client/UniLoginScreen.java`、`ClientState.java`、`ClientEvents.java`、`core/client/ClientViewPolicy.java`）：标题仅为表单名 Register / Login / Set Password；每密码框右侧 20×20 代码绘制眼睛图标按钮（独立切换明文/掩码、Show/Hide tooltip/无障碍名）；Time left 与 Attempts left 位于输入框下、主按钮上；倒计时按整体 `authDeadline` 单调 clamp（Challenge 轮换只可拉早、不回满）；Attempts 仅 LOGIN 表单且仅真实 `remainingAttempts`（0xFF/未知隐藏）；854×480（逻辑 427×240）自适应布局；Esc 不关闭。
- **文案/提醒**（`AuthManager`、`ForgeBridge`、`core/client/ReminderStyle.java`、10 语种 i18n）：每语种 **166 键**（162 冻结键 + 4 个新 `unilogin.reminder.title.*` / `subtitle.*`），`{placeholder}` 集合逐语种一致；初始 guide 仅 1 条短消息（REGISTER 不提示 `/login`）；默认 title 模式为常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题 + 每秒递减的彩色副标题倒计时（`TitleFade(0,1000000,0)`，之后仅重发 Subtitle、不重发 title/fade）；`chat` 模式每 10s 一条单行短提醒（无 title）；`interval=0` 无 title/周期提醒；`/logout` 仅 1 条（GUI 模式直接重开 GUI 无聊天行；兼容 CHAT 带可点击 `[Window login]`；无客户端带 `/login` usage）；认证成功绿色一行确认；10s 提醒/`chat`/`0` 均由真实热 reload 切换验证。
- **保护**（`ForgeEvents`、`MinecraftMixin`/`MultiPlayerGameModeMixin` 等）：客户端本地交互锁（攻击/破坏/使用/放置/实体交互在等待认证期间不预测；认证/豁免/无 Challenge 不锁）+ 弹窗守卫（未认证 GUI 打开期间其他 Screen 不能替换）；服务端取消交互/破坏/放置/丢弃/拾取/容器后回发真实方块状态（含上下邻块）与背包（`ClientboundBlockUpdatePacket` + `inventoryMenu.broadcastChanges()`）作 ghost 兜底。
- **隔离**（`IsolationPolicy`、`AuthManager`、`ForgeBridge`、`ForgeEvents`、纯数据维度）：`lockdown` 保持原锁定保护；`void` 将未认证玩家（首次入服、`/logout` 重锁、REAUTH）保存锚点/原模式 → SPECTATOR → 传送到 `unilogin:void` 的确定性 UUID 网格点（512 格间隔、y=100、空 flat/the_void 维度），认证成功回原维度/位置/游戏模式；断线/kick 前回传；重连若 playerdata 仍在 void 则先救援回主世界安全出生点/原模式再进入正常流程；`void` 与 `safeSpawn`/`inventoryBackup` 同时启用时回退 `lockdown` + WARN（单测）。
- **加固回归**：原防顶号（`ServerLoginPacketListenerImplMixin`/`ForgeLoginGuard`）与未登录 Tab 补全拦截（`ServerGamePacketListenerImplMixin`）保留并重测通过。

### 11.3 task-52 审阅并提交的修复（均为真实缺陷/测试）

1. `IsolationPolicy.allowLockedTravel(from,to)` + `ForgeEvents.onTravelDimension`：Forge 对 `ServerPlayer.teleportTo` 跨维度同样触发 `EntityTravelToDimensionEvent`，原逻辑把 UniLogin 自己的 overworld↔void 传送取消（玩家变 spectator 却滞留主世界）；现仅当起/止任一为 `unilogin:void` 时放行，其余传送门/维度移动仍封锁。`IsolationPolicyTest` 新增 5 组断言。
2. `ForgeBridge.teleport`：传送后校验 `player.level()` 实际维度与目标一致，取消时不再虚假返回成功（调用方回退 lockdown 而不是误认已隔离）。
3. `AuthManager` logout 行：`unilogin.chat.logout.success` 模板的 `{prefix}` 未被传入（字面泄漏），现显式注入本地化 prefix；raw40 的 `logout_single_short_line` / `logout_chat_still_single_line` 及全 E2E 的占位符断言通过。

### 11.4 最终 jar（`5f125037…`，21,621,425 B）真实 E2E 复跑

全部在真实 Forge 1.20.1-47.4.32 Dedicated Server（JDK 17，离线模式，独立 scratch 服务端目录/端口）上运行；每个 run 目录含 `server-stdout.log`、`server-latest.log`、`runner.log`/`summary.json`、`client-result.json`、审计/DB 快照。

| 场景 | 结果 | 证据（`D:\Project\UniLogin-scratch\`） |
| --- | --- | --- |
| raw 协议 full 23 步（cross-e2e，端口 25665） | **23/23 PASS**（`steps=23 failed=0`） | `cross-e2e\logs\runs\forge-20261224-105458\`；摘要 `impl-forge3\takeover-full-console.log` |
| 无客户端聊天命令 main（command-e2e，26 checks） | **26/26 PASS** | `cross-e2e\logs\runs\forge-20261224-105628\`；`impl-forge3\takeover-command-console.log` |
| 常驻 title + 每秒倒计时 raw40（fixture `title`） | **24/24 PASS** | `impl-forge3\runs\takeover-title-20261224-104915\`（`results\raw40-result-…json`） |
| `display=chat` raw38（fixture `chat`，`--expect=chat`） | **13/13 PASS** | `impl-forge3\runs\takeover-chat2-20261224-105458\` |
| `interval=0` raw0（fixture `zero`） | **3/3 PASS** | `impl-forge3\runs\takeover-zero-20261224-105209\` |
| `isolationMode=void` raw43（fixture `void`） | **22/22 PASS** | `impl-forge3\runs\takeover-void-20261224-105318\` |
| 防顶号 + 未登录 Tab（新式 22 checks，fixture `default`） | **22/22 PASS** | `impl-forge3\runs\takeover-hardening22-20261224-105706\`（脚本 `impl-forge3\hardening-1201.js`，自 1.21.1 raw 检查适配 `version:1.20.1`） |
| 既有加固回归（原 hardening-e2e，28 checks） | **28/28 PASS** | `hardening-e2e\logs\hardening-forge-takeover-20261224-105458\` |
| 既有 discriminator/线缆与 mixin 守卫单测 | PASS（`NetworkWireTest` 3、`MixinWiringTest` 4、`LoginGuardTest` 2） | `build\test-results\test\`（50 tests 全过） |

- 说明 1（脚本调用）：`takeover-chat` 首跑漏传 `--expect=chat`，raw38 以默认 title 断言校验 chat 配置，必然 10 项失败（非产品回归；`impl-forge3` 原 `final-chat` 带 `--expect=chat` 为 13/13）；补传参数后 `takeover-chat2` 13/13。上表只采用正确调用结果。
- 说明 2（历史候选 jar）：`impl-forge3` 在候选 jar `faa6d20…`（21,621,425 B，10:34）上已有 full **23/23**（`cross-e2e\logs\runs\forge-20261224-103558`）、command **26/26**（`forge-20261224-103649`）、title **24/24**、chat **13/13**、zero **3/3**、void-fix **22/22** 记录；10:42 的 hardening 旧脚本 run 因 Node 模块瞬时解析失败未执行到客户端（`hardening-e2e\logs\hardening-forge-final-20261224-104201\` 无结果；稍后 `require('minecraft-protocol')` 正常），已在最终 jar 上重跑 28/28 + 22/22。
- 说明 3：`raw43` 为 1.20.1 原脚本（`impl-forge3\raw43.js`，未改断言）；void-fix run 与最终 jar takeover run 均 22/22。`run-ux.ps1` 每次清空独立服务端 world/config/db/logs 并仅安装被测 jar；`run-e2e.ps1`/`run-forge.ps1` 同理（`cross-e2e\servers\forge`、`hardening-e2e\server-forge`）。
- 说明 4：`takeover-full` 与 `takeover-command` 日志中 jar 行显示 `sha256=5f125037…`、`size=21621425`；`takeover-title/chat2/zero/void/hardening22` 的 jar 行同样为该哈希。

### 11.5 UX_STANDARD 对齐与契约偏差

- 偏差仅来自 main `docs/UX_STANDARD.md` 增补：新增 2 个配置键、`chatReminderIntervalSeconds` 默认 10、新增 4 个 i18n 键与 13 个文案值调整、GUI 重排、提醒/确认/保护/隔离行为；Protocol 1 线缆与向量、Schema 1 DDL、API 1.0.0 签名/语义未改（16 向量+11 负向、`AuthFlowTest`、`CommandFlowTest` 等全部通过）。
- 对齐状态：配置/回退/热重载（实测 reload 切换 chat/zero/title 后 raw 通过）、10 语种 166 键（单测）、短 guide/单条 logout/绿字/三类提醒（raw40/raw38/raw0 + 单测）、防顶号/Tab（hardening 22 + 28）、void（raw43 22/22）、lockdown 默认回归（full/command/title/chat/zero 全部默认/lockdown 或指定 fixture）、客户端封锁/ghost（见 11.6 未验）。

### 11.6 未验证 / 限制（本轮如实声明）

1. **真实 Forge 1.20.1 客户端 GUI/ghost/弹窗/客户端 Mixin 实机**：本轮未启动真实 Forge 客户端；`UniLoginScreen` 新布局/眼睛图标/状态行/倒计时/弹窗守卫/客户端本地交互锁与 ghost resync 的真实客户端视觉与操作验收**未执行**（仅源码/单测/打包级）。`client-e2e` 的 29/29 真实客户端记录是 UX 标准合入**之前** jar `24f684f9…`（`fd5d0aa`）上的历史证据；UX 改动后未重跑。
2. **跨加载器**：UX 改动后未重跑 Fabric 客户端→Forge（历史 29/29 仅旧 jar）、Forge 客户端→Fabric 从未实测；raw 协议字节未变（full 23/23，Challenge 前缀 `01554c474e000101`），但同版本三加载器实测互通仍按 UNVERIFIED 记录。
3. **`void` 组合**：`void` 与 `safeSpawn`/`inventoryBackup` 同时启用仅单测回退 lockdown；未实机组合。`void` 的崩溃/强杀重连兜底由 raw43 的 abrupt-close/重连场景覆盖；真实进程 kill -9 未测。
4. 其他沿用 §6/§9/§10：MySQL/MariaDB/PostgreSQL 未真机（SQLite/H2 已测）、代理真实转发未实现（非 NONE Fail-Closed）、TrueUUID 仅 mock、online-mode 正版 UUID 自动建号/防顶号未实机、`pending_restore`/`inventoryBackup` 运行时未实机、1.20.1 聊天安全签名实机未回归、其他模组弹窗/GTNH 等未测。
5. 本轮 `hardening-1201.js` 为 1.21.1 通用 raw 检查的 1.20.1 适配版（仅 version 与 node_modules 路径）；既有 28-check 脚本原样重跑，两者均通过。

### 11.7 收尾状态

- 所有本轮启动的服务端均已通过 stdin `stop` 优雅停止（`UniLogin stopped`、exit 0），端口 25665/25689/25695 无监听；测试数据仅位于 scratch（`impl-forge3\runs\`、`cross-e2e\logs\runs\`、`hardening-e2e\logs\`）。
- 最终 `git status` clean（docs 提交后）；不修改 main/其他分支；由 lead/verifier 复核后决定 tag。

---

## 12. task-64：聊天 `/login` 第 3 次错密不 KICK/不断开修复（2026-12-25 01:15；当前最终状态）

> 本节覆盖 §11 的 50 tests / `5f125037…`；当前最终为 **51 tests / `1e4e70fe…`**。UX/协议/Schema/API 行为与 `docs/contracts/` 均未变。

### 12.1 缺陷与根因

- 现象（1.19.4-Forge 真 raw 实测首先发现，本分支同构）：无客户端玩家用聊天命令 `/login <错误密码>` 连续错 3 次，前两次收到本地化错误并轮换 Challenge；**第 3 次不发送 KICK(25)，连接也不断开**（仅服务端会话被静默关闭）。
- 根因：`AuthManager.handleLoginFailure` 在 `remainingAttempts <= 0` 时置 `o.terminal = true`（若未触发账号/IP 临时封禁）。`applyOutcome` 的 chat-command 错误路径先进入通用 `if (terminal)` 块；该块只对 `ERR_ACCOUNT_TEMP_BANNED`/`ERR_IP_TEMP_BANNED`/`ERR_IDENTITY_CONFLICT`/`ERR_STORAGE_UNAVAILABLE` 发 KICK/断开，对 `ERR_INVALID_PASSWORD` 没有任何分支，于是直接 `closeSession(s); return;`，使原本在 terminal 之后的 `if (o.code == ERR_INVALID_PASSWORD && s.remainingAttempts == 0)`（KICK 25）**不可达**。
- 影响范围：仅 chat-command 路径的最后一次错密（`viaProtocol=false`）；`/register` 的 terminal 错误分别走 23/24/identity/storage 分支不受影响；账号/IP 封禁命中时 `o.code` 分别是 `ERR_ACCOUNT_TEMP_BANNED`/`ERR_IP_TEMP_BANNED`，仍走原 KICK 23/24 分支；GUI/protocol 路径（`viaProtocol=true`）本来就在 terminal 前有对应分支，未改动。

### 12.2 修复（commit `6f074727b2f6a6276f8a54968e532b8f964f989a`）

`src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java` chat-command 错误路径：在通用 `if (terminal)` 之前先处理最后允许的错密：

```java
if (o.code == ResultCode.ERR_INVALID_PASSWORD && s.remainingAttempts == 0) {
    clearTitle(s);
    if (s.inVoid) {
        leaveVoidIsolation(s, true);
    }
    send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L));
    closeSession(s);
    bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.tooManyAttempts"));
    return;
}
```

- 保留 `clearTitle`、`leaveVoidIsolation(s, true)`（void 隔离下先回锚点/原模式再断开，不把 playerdata 留在 void）。
- 顺序与 GUI/protocol 路径一致：KICK 25 `ERR_TOO_MANY_ATTEMPTS` 帧（`05 554c474e 0001 05 0019 0000000000000000`，18 B）→ 关闭会话 → 本地化 disconnect `Too many failed password attempts. Connection closed.`。
- 第 1、2 次错密不变：本地化 `Incorrect password.`、不 KICK、Challenge 轮换且 `remainingAttempts` 3→2→1；`/logout` 后新 episode 的 Challenge 仍为 3。
- 回归测试：`core.runtime.CommandFlowTest.thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`（新增，1 个）验证前两次无 KICK/无 disconnect、状态 UNAUTHENTICATED、第三次恰 1 个 KICK reason=25 + 恰 1 次 disconnect 且含 "Too many"、不认证、聊天不泄漏口令。

### 12.3 构建 / 测试 / 产物

- `JAVA_HOME=JDK 17.0.20.1`、Gradle 8.1.1 wrapper、ForgeGradle 6.x、Forge 47.4.32：`./gradlew clean build --no-daemon --console=plain` → **BUILD SUCCESSFUL in 1m 24s**（日志 `D:\Project\UniLogin-scratch\impl-forge3\task64-clean-build-1201.log`）。
- 测试：**51 tests / 14 类，0 failed / 0 errors**（`CommandFlowTest` 由 4→**5**；原 50 个全部通过）。
- 最终产物：`build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`，**21,621,430 字节**，SHA-256 **`1e4e70feb6075e7fee6f1f5cff037e76630bd3711298578febbb34fb203af6ef`**（2026-12-25 01:10:16），Java 17 / major **61**；无 MC/Forge 类条目，含 MixinConfigs、void 维度（同 §11.1）。
- 提交：`6f074727b2f6a6276f8a54968e532b8f964f989a`（`fix(runtime): kick 25 on third failed chat login (task-64)`）；本 docs 提交随后。

### 12.4 真 Forge 1.20.1 服 raw fail3 8/8 与 command 26/26

服务端：`cross-e2e\servers\forge`（真实 Forge 1.20.1-47.4.32 Dedicated Server，JDK 17，离线模式，端口 25665；`run-e2e.ps1` 每轮重置 world/config/db/logs 并仅安装最终 jar；默认生成配置 `title/10/lockdown`）。

- **raw 协议 fail3：8/8 PASS**（`cross-e2e\client\command-e2e.js --scenario fail3`，经 scratch 包装 `forge-impl-probe\command-fail3-wrapper.js` 把 run-e2e 的 `--scenario full` 改写为 `fail3`，无客户端 Mod）：
  - 结果 JSON：`cross-e2e\logs\runs\forge-20261225-011415\results\command-forge-e2e-fail3-2026-12-24T17-15-00-041Z.json`（快照 `1211-forge-e2e\evidence-ux\task64-1201-fail3-result.json`）；控制台 `impl-forge3\task64-fail3-console.log`；帧解析摘要 `1211-forge-e2e\task64-fail3-evidence-1201.txt`（脚本 `impl-forge3\parse-fail3-evidence.js`，scratch）。
  - 事件顺序（解析自结果 `frames`）：Challenge(remainingAttempts=**3**) → `/register` → `/logout`（REAUTH 新 episode Challenge **3**）→ 错密 #1 → 轮换 Challenge **2** → 错密 #2 → 轮换 Challenge **1** → 错密 #3 → **KICK 帧 type=0x05 wireLen=18 `05554c474e00010500190000000000000000`（reason=25 ERR_TOO_MANY_ATTEMPTS, banRemainingMs=0）** → `kick_disconnect`（reason JSON 文本 `Too many failed password attempts. Connection closed.`）→ `end socketClosed` → `disconnected=true`；帧时间：KICK 比 Challenge(1) 晚约 958ms，紧随第 3 次错密响应。
  - 8 checks：`/register` 成功、`/logout` 成功、3 次错密均有 `Incorrect password.` 失败反馈、第 3 次后服务器 KICK/断开、观察到 KICK(25) 帧、无未替换 `{placeholder}`；均 PASS。运行输出 `client result: pass=True steps=8 failed=0`；服务端 `sent 'stop' → server exited after stop, exitCode=0`。
- **command main 不回归：26/26 PASS**（同最终 jar）：结果 `cross-e2e\logs\runs\forge-20261225-011547\results\command-forge-e2e-main-2026-12-24T17-16-31-455Z.json`（快照 `evidence-ux\task64-1201-command-result.json`）；控制台 `impl-forge3\task64-command-console.log`；`client result: pass=True steps=26 failed=0`。
- 未重跑项：本轮未再跑 raw full 23/23 / title / chat / zero / void / hardening（更改仅限 `ERR_INVALID_PASSWORD` 且 `remaining==0` 的 chat 错误分支；其余路径由 51 tests、fail3 与 command 26/26 覆盖）；这些场景在 task-46/52 的最终 UX jar `5f125037…` 上已通过（§11.4）。真实 Forge 客户端 GUI/ghost、跨加载器等未验项沿用 §11.6。

### 12.5 收尾

- 两个跨域 raw run 的服务端均已通过 stdin `stop` 优雅停止（exit 0），25665 无监听；1.21.1 分支由同一执行者按 task-64 同步修复并验证（见该分支 VERIFICATION §7）。证据保存：`cross-e2e\logs\runs\forge-20261225-011415\`、`forge-20261225-011547\`、`impl-forge3\{task64-fail3-console.log,task64-command-console.log,task64-clean-build-1201.log}`、`1211-forge-e2e\{results\task64,logs\task64,evidence-ux}`。
- 未改 main/其他分支/预览包；未打 tag；待 lead/verifier 复核。

---

## 13. task-78：最新统一标准 retrofit（actionbar、默认 void 硬冻结、锁定玩家 C2S/S2C 安全；2026-12-25 03:51，当前最终状态）

> 本节覆盖 §11/§12 的旧默认（lockdown）、旧 subtitle 秒数、旧 50/51 tests 与旧 jar；当前最终为 **60 tests / `1a8db4df…` / 默认 `void`**。UX 行为与配置变化以 main 最新 `docs/UX_STANDARD.md` 为准；Protocol 1 线缆字节、Schema 1、API 1.0.0 未改，`docs/contracts/` 7 文件仍未动。

### 13.1 提交、构建、产物

- 代码提交：`1cd7959671e969df0c915b4f169255f7a5a2d962`（`feat(ux): actionbar countdown, default void hard-freeze and locked packet security (task-78)`）；docs 提交随后。仅修改 `D:\Project\UniLogin-worktrees\1.20.1-Forge`。
- `docs/UX_STANDARD.md` 更新为 main 最新原样副本（15,489 B，SHA-256 `4f90aa80a5ba2f716102c50ba8e5b8e12609d48e25dbd68401d7bd9ccfa65ef0`，2026-12-25 02:49 版）；README/CONTRACT 增补最新标准声明。`docs/contracts/` 未改。
- 构建：`JAVA_HOME=JDK 17.0.20.1 ./gradlew clean build --no-daemon --console=plain` → **BUILD SUCCESSFUL in 1m 32s**（日志 `D:\Project\UniLogin-scratch\impl-forge3\task78-clean-build-final.log`）。
- **60 tests / 15 个测试类，0 failed / 0 errors**：ClientViewPolicyTest 7、ReminderStyleTest 5、UxStandardConfigTest 4、I18nAndPasswordTest 4、IsolationPolicyTest 7、**IsolationSecurityPolicyTest 4（新）**、ProtocolVectorsTest 3、AuthFlowTest 1、CommandFlowTest 7、LoginGuardTest 2、PremiumFlowTest 4、StorageTest 4、ForgeBridgeProxyTest 1、MixinWiringTest 4、NetworkWireTest 3。
- 最终产物：`build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`，**21,636,451 字节**，SHA-256 **`1a8db4df9cc3ad3196d1afbea45e0d5a8b565d657e46f773ad82a76917816320`**（2026-12-25 03:51:33），Java 17 / major 61；无 `net/minecraft/**`、`net/minecraftforge/**`、`com/mojang/**` 类条目；含 `MixinConfigs`、`unilogin.mixins.json`、`unilogin:void` 纯数据维度 JSON、10 语种 i18n。
- Mixin 配置：`server` 列表 3 个（`ServerLoginPacketListenerImplMixin`、`ServerGamePacketListenerImplMixin`、**`PlayerListMixin` 新**），common/client 列表仍为空（物理客户端不加载 server Mixins）；新增注入采用 official+SRG 双方法名 + `remap=false`（dev/生产均可解析，不依赖生成 refmap），既有 2 条 refmap 保留。

### 13.2 实现

**A. actionbar（最小号标题）+ i18n**
- 10 语种 i18n 由 166→**167** 键：新增 `unilogin.reminder.actionbar`（如 en `&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}`、zh_cn `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}`）；`reminder.subtitle.register/login` 改为仅命令提示（`/register <password> <confirm>` / `/login <password>`，**无秒数**）。键表/占位符逐语种一致由 I18nAndPasswordTest 校验。
- `RuntimeBridge.reminderActionbar` / `ForgeBridge.reminderActionbar`：发送 `ClientboundSetActionBarTextPacket(Components.fromLegacy(...))`；`ClientboundSetTitlesAnimationPacket(0, 1_000_000, 0)` + Title（渐变 `[ Register ]`/`[ Login ]`）+ 命令 Subtitle + actionbar 为整组启动；每秒只重发 actionbar（不重置 title fade）。`ForgeBridge.clearReminderTitle` 现在同时发 `ClientboundClearTitlesPacket(true)` + 空 `ClientboundSetActionBarTextPacket`。
- `AuthManager`：`startPersistentTitle` 记录 `titleSeconds/titleAttempts` 并先发整组；`tickSession` 在 `now>=nextTitleRefreshAt` **或** `seconds/attempts` 变化时立即重发 actionbar（错误后下一 tick 即时刷新真实 3→2→1；不重发 title）；auth/GUI/切 chat/interval=0/kick/logout-to-GUI/`/logout` 清空整组。
- **迟到 ClientSettings**：`handleClientInformation` TAIL 调 `ForgeIsolationGuard.onClientSettings` → `AuthManager.onLocaleUpdate`；locale 实际变化且 `titleActive`（非 GUI）时当场 `startPersistentTitle`，用新语言整组重发 title+subtitle+actionbar，**不重置** authDeadline/remainingAttempts/guide/Challenge。no-hello vanilla 客户端也生效；`display=chat`/interval=0/GUI/已认证不会收到标题/actionbar。
- 修复调试中发现的真实边界：no-hello 客户端 `/logout` 后 `relockAfterLogout` 把 `s.mode` 复位为 0（未知）而非 `UI_MODE_CHAT(2)`，原 `onLocaleUpdate` 条件要求 mode==CHAT 导致**只刷新 actionbar 而 title/subtitle 留旧语言**；现仅排除 GUI/已认证/未激活 title，`CommandFlowTest.noHelloLogoutLateLocaleRefreshesWholeReminderGroup` 回归，raw `A_logout_late_locale_refreshes_login_form_en` 通过。

**B. 默认 `isolationMode=void` + 完全移动冻结**
- 默认：`Config.defaults().protocol.isolationMode = "void"`；ConfigLoader 缺失键/非法值回退 `void` + WARN；`IsolationPolicy.normalizeMode` 仅显式 `lockdown` 为旧模式，其余→`void`；显式 `"lockdown"` 保留（可见世界/原地冻结）。`safeSpawn`/`inventoryBackup` 组合仍回退 lockdown+WARN（单测）。
- 硬冻结（服务端）：`ServerboundMovePlayerPacket` 在 `ServerGamePacketListenerImplMixin.handleMovePlayer` HEAD 由 `ForgeIsolationGuard.handleLockedMove` 处理——**任何带位置**的锁定玩家移动包被取消；位移超过 `1e-4`（void）立即 `connection.teleport(anchor, 当前 yaw/pitch)` 回锚（无 250ms 节流）；**look-only 包放行**给 vanilla 且同步 anchor rotation；半秒内 10 连发移动包全部逐一即时回锚（实测 10/10 快照，间隔 15–278ms，视角保持）。每 tick `ForgeEvents.enforceLock` 再强制检查并 `teleportTo` 回锚（当前视角不重置），清零速度/fall/fire/air/food/container/flying。`look-only` 实测无位置包（0 snap）。
- 硬冻结（客户端 Mod）：`ClientEvents.onMovementInput(MovementInputUpdateEvent)` 在本机玩家锁定期间清零 `forwardImpulse/leftImpulse/up/down/left/right/jumping/shiftKeyDown`；`onClientTick` 清零速度/fall 并取消 sprinting；鼠标视角不触碰；屏幕/聊天/命令输入不经过该路径。vanilla/无 Mod 客户端由服务端拉回（本轮全部 raw 探针均为无 Mod 原版协议客户端，不发送 UniLogin hello）。
- 行为：首次加入进 `unilogin:void` SPECTATOR（每 UUID 512 格网格锚点 y=100）；`/register`/`/login` 回原维度原位原游戏模式并可移动；`/logout` 回 void 同锚点重新冻结并重显 `[登录]`/actionbar attempts 3；断线/崩溃遗留 void 的会话认证时回 overworld 共享出生点 SURVIVAL（`enterVoidIsolation` 已补 return anchor，避免 returnAnchorSet=false 滞留 void）；`unilogin:void` 仍仅 `data/unilogin/dimension/void.json` + `dimension_type/void.json` 纯 datapack JSON，无 Java 注册/原版维度替代。

**C. 锁定玩家安全（C2S allow-list / 预 void S2C 过滤 / P0）**
- 纯策略表 `core/isolation/IsolationSecurityPolicy`：`LOCKED_C2S_ALLOW`（7：`ServerboundAcceptTeleportationPacket`、`ServerboundKeepAlivePacket`、`ServerboundClientInformationPacket`、`ServerboundCustomPayloadPacket`、`ServerboundChatCommandPacket`、`ServerboundChatPacket`、`ServerboundCommandSuggestionPacket`）；`LOCKED_C2S_DENY` 覆盖所有其它交互/移动/创造/查询/配方/告示牌/命令方块/结构/拼图/载具/进阶/资源包/pong/聊天 ack/session 等；`PRE_VOID_S2C_DROP` 覆盖 chunk/light/block/entity/position/particle/sound/map/worldborder 等。
- `ServerGamePacketListenerImplMixin`（由 D 中补全）：**`handleTeleportToEntityPacket`（`ServerboundTeleportToEntityPacket`，vanilla spectator-teleport-to-entity，P0）HEAD 对锁定玩家取消**；另外 `handleMovePlayer` 专用回锚（look-only 放行）、`handleClientInformation` TAIL locale 刷新；其余 39 个拒绝处理器（加上 `handleTeleportToEntityPacket` 与 Tab 守卫共 41 个拒绝处理器）全部 HEAD cancel（含 `handlePlayerAction/handleUseItemOn/handleUseItem/handleInteract/handleSetCreativeModeSlot/handleContainerClick/handleBlockEntityTagQuery/handleEntityTagQuery/handleSetCommandBlock/handleSetCommandMinecart/handleSetStructureBlock/handleSetJigsawBlock/handleJigsawGenerate/handlePlayerAbilities/handlePlayerInput/handlePlayerCommand/handleClientCommand/handleResourcePackResponse/handlePong/handleChatAck/handleChatSessionUpdate` 等）；被取消的方块/物品交互调用 `ForgeEvents.resyncBlock/resyncInventory` 回发真实方块+邻块+背包（ghost 保护）。
- **P1-2 join→void 泄漏修复**：首轮 raw 探针在默认 void 下仍测到进入 void 前 **109 个 overworld chunk + 1 spawn_entity + 1 position**（首轮 24/29，2 项失败）。根因：Forge `PlayerLoggedInEvent` 在 vanilla `PlayerList.placeNewPlayer` 发送登录世界数据之后才触发，预 void 过滤器尚无可识别会话。修复：新增 **`PlayerListMixin`** 在 `placeNewPlayer` HEAD 调 `ForgeEvents.prepareEarlyJoin` → 同步创建锁定会话，`ForgeEvents.onPlayerLoggedIn` 见已有会话则不重复 join；`ServerGamePacketListenerImplMixin.send(Packet)`（及带 listener 重载）HEAD 调 `ForgeIsolationGuard.shouldFilterPreVoidOutbound`，在 `inVoid` 置位（`enterVoidIsolation` 在切换游戏模式/传送**之前**置 `inVoid=true`）前丢弃 `ForgeLockedPacketFilter.shouldDrop(packet)` 列出的 52 类世界数据包；认证返回期间 `returningFromVoid` 暂时关过滤，`voidIsolationFailed`/显式 lockdown/已认证时不启用。**复测最终 jar：进入 void 前 overworld chunk 0、spawn_entity 0、position 0（chunkCountByDim 仅 `unilogin:void`: 93/109，首包即 void）**。

### 13.3 最终 jar（`1a8db4df…`，21,636,451 B）真实 Forge 1.20.1 服 raw E2E

全部在真实 Forge 1.20.1-47.4.32 Dedicated Server（JDK 17，离线模式，独立 scratch 服务端）执行；最终 clean build jar 验证；无客户端 Mod、raw `minecraft-protocol` 1.20.1 客户端（session 仅普通 vanilla 协议）。

| 场景 | 结果 | 证据（`D:\Project\UniLogin-scratch\`） |
| --- | --- | --- |
| 默认 void primary probe（无 hello；含 join0、title/subtitle/actionbar、每秒倒计时、zh 迟到 locale、look-only、即时回锚、10 连发、单发/30 连发 spectate 0 泄漏、register 回原位+可移动、logout 重进/冻结、迟到 en 刷新） | **29/29 PASS** | `impl-forge3\task78\logs\task78-void-2026-12-24T19-53-12-188Z.json`（快照 `1211-forge-e2e\evidence-ux\task78-task78-void-2026-12-24T19-53-12-188Z.json`、控制台 `task78-final-primary-console.log`） |
| 显式 `isolationMode=lockdown`（配置+`/unilogin reload`；不传送 void、overworld 可见、title/actionbar 正常、移动冻结、register 原地可动） | **6/6 PASS** | `impl-forge3\task78\logs\task78-lockdown-2026-12-24T19-53-35-906Z.json`（控制台 `task78-final-lockdown-console.log`） |
| raw 协议 full（默认 config，GUI 协议路径；23 步） | **23/23 PASS** | `cross-e2e\logs\runs\forge-20261225-035227\results\forge-e2e-2026-12-24T19-53-10-113Z.json`（快照 `task78-full23-result.json`） |
| 无客户端聊天命令 main（默认 void；26 checks） | **26/26 PASS** | `cross-e2e\logs\runs\forge-20261225-035327\results\command-forge-e2e-main-2026-12-24T19-53-57-253Z.json`（快照 `task78-command26-result.json`） |
| 聊天 `/login` 第 3 次错密 fail3（默认 void；8 checks） | **8/8 PASS** | `cross-e2e\logs\runs\forge-20261225-035418\results\command-forge-e2e-fail3-2026-12-24T19-54-52-856Z.json`（快照 `task78-fail3-result.json`） |
| 自动化测试 | **60/60 PASS**（15 类） | `build\test-results\test\TEST-*.xml` |
| 首轮诊断（修复前，保留为发现记录） | 24/29（join 泄漏 2 项失败） | `impl-forge3\task78\logs\task78-void-2026-12-24T19-35-18-170Z.log`；后由 `PlayerListMixin` 修复并在最终 jar 29/29 |

关键原始观测（最终 primary 探针，来自结果 JSON/日志）：
- 无 hello 的 A 加入：`chunksByDim={"unilogin:void":…}`，进入 void 前 chunk/spawn/position 均 0；`respawns=[["unilogin:void",3]]`，rcon `Dimension=unilogin:void`、`playerGameType=3`，落点 = 策略 UUID 网格锚点。
- `set_title_text` = `[ Register ]`；`set_title_subtitle` = `/register <password> <confirm>`（无 `\d+s`）；actionbar 文本示例 `Time left: 58s · Attempts left: 3`，随后序列 `[58,57,56,55,54]`、attempts `[3,3,3,3,3]`（真实初始 3）。
- 迟到 zh_cn `ClientSettings`：整组刷新 `[ 注册 ]` + `/register <密码> <确认密码>` + `剩余时间：54 秒 · 剩余次数：3`（attempts 仍 3、秒数单调未回满）；`/logout` 后 `[ 登录 ]` + 中文 attempts 3；再发 en_us 后无 hello 会话仍整组刷新为 `[ Login ]` + `Time left … Attempts left: 3`（修复后）。
- look-only `sendLook(37,22.5)` 后无新 position 包（0 snap）；`sendMove(anchor+3, …, yaw=37,pitch=22.5)` 首包 7–12ms 内回锚，yaw 37/pitch 22.5 保留；10 连发移动包全部 10/10 回锚（deltas ≈15–278ms，无 250ms 节流）；rcon 服务端位置始终等于锚点。
- **spectate P0**：单发 `sendSpectate(B_uuid)` 后 `chunks+0, spawns+0, respawns+0, positions+0, overworldChunks+0`，仍 `unilogin:void`/gm3；间隔 40ms 连发 30 次后再等待，仍全部 +0，rcon 位置锚点不变。
- `/register`：`respawns` 出现 `minecraft:overworld, gm=0`，rcon 回原 overworld 锚点（同世界 B 的回归锚点 ±24 格内、即 vanilla 出生散布内）；收到 `clear_titles` 与空 actionbar；确认行本地化绿色文本（zh 下 `注册成功，已自动登录。`）；认证后发送移动 (+2,+1) 被服务端接受（rcon 位置改变、无回拉）。
- `/logout`：重新 `unilogin:void` gm3 于同一锚点，`[ 登录 ]` + 中文 actionbar attempts 3；`sendMove(anchor-2.5,+2.5, yaw120,pitch-10)` 回锚且视角保留（yaw 120/pitch -10）。
- 显式 lockdown：无 void respawn；`chunks={"minecraft:overworld":109}`；`[ Register ]` + 英文 actionbar；移动包回锚并保持视角（33/11）；`/register` 在锚点原地成功，认证后移动被接受；actionbar 清除。

### 13.4 对齐/偏差与说明

- 对齐 main 最新 `UX_STANDARD.md`（2026-12-25）：`isolationMode` 默认 `void`（仅显式 `lockdown` 保留）；actionbar 为最小号标题承载 `Time left` + 真实 `Attempts left`（Register/Login 均显示），subtitle 仅命令、无秒数；10 语种 167 键；迟到 ClientSettings 整组刷新；no-hello 同；未认证 void SPECTATOR 完全无法移动（服务端即时/tick + 客户端输入锁，允许看视角）；`unilogin:void` 仅 datapack JSON。1.20.1 支持 datapack 自定义维度，因此不适用旧版本 lockdown 例外。
- 契约偏差仅来自 UX 增补 + 新默认值/安全收包；Protocol 1 帧字节（Challenge 370、AuthResult 等）、Schema 1、API 1.0.0 未改（ProtocolVectors/NetworkWire/AuthFlow 等单测通过；full 23/23 与 command 26/26 回归）。
- 未新增注册命令/配置路径；新增 C2S/S2C 过滤只影响锁定会话，认证/豁免玩家网络行为不变（full 协议、command、fail3 均通过）。`ForgeBridge.voidDimensionLoaded` 用于过滤门控；`ForgeIsolationGuard` 仅经 Mixin/事件进入服务端线程。
- 探针中 `/unilogin reload` 的 RCON 响应偶发超时（audit-lib 等待），但服务端日志 `Configuration and language files reloaded.` 且 lockdown 行为实测生效（脚本 1.2s 后继续）；不是产品功能失败。

### 13.5 未验证 / 限制（task-78 如实声明）

1. **真实 Forge 1.20.1 客户端**：本轮仍**未启动**真实 Forge 客户端（无 `runClient`/正式客户端）；GUI（标题/眼睛/布局）、actionbar/title 的实际屏幕渲染、客户端 `MovementInputUpdateEvent` 本地输入清零、`ClientEvents` 攻击/交互锁、弹窗守卫、ghost 画面、客户端 Mod 在真实 void 中的行为均仅到源码/单测/编译打包级；**无截图**。raw 探针只证明服务端发出的包（ActionBar/Title/Position/Respawn/ClearTitles 等）与 vanilla/no-mod 行为，不证明真实客户端渲染/输入。
2. **跨加载器**：本轮未重跑 Fabric/NeoForge ↔ 1.20.1-Forge 互连；线缆字节未改（full/command/fail3 通过），但跨端实测 UNVERIFIED；沿用历史记录（非本轮）。NeoForge/加载器其他限制同旧文。
3. **安全过滤覆盖**：对所有已知 vanilla C2S handler 做了显式拒绝/白名单与单测策略表，但未逐一用 raw 客户端对 40+ 拒绝包做逐包实发（实发验证 P0 spectator-teleport 单发+30 连发、移动包/视角包、认证/命令/聊天/设置/teleport-confirm 等主路径，以及 join 泄漏 0）；未测恶意伪造/其它模组自定义载荷绕过（Forge 通道自定义包仍经 `ServerboundCustomPayloadPacket` → 允许 UniLogin 通道；其它 mod payload 由 `CustomPayload` 事件/Network 处理，未审计）。
4. **`void` + `safeSpawn`/`inventoryBackup`**：仅单测回退 lockdown；未实机组合。
5. **stale-void 崩溃/重连**：本轮未重跑“崩溃后重连先救援回 overworld 再进流程”的旧 raw43 场景；因 early join 改为在认证时回 overworld 共享出生点 SURVIVAL（`enterVoidIsolation` 的 return anchor 修复），旧 Rescue 在 join 时是否触发未再验证；仅单测/代码级 + 本轮正常 join/register/logout 已验。旧 raw43 22/22 是旧默认 lockdown/旧 subtitle 时代历史证据，不适用于新标准。
6. **旧关注项**：既有 hardening-e2e（28 checks 防顶号/Tab）、旧 title/chat/zero raw40/raw38/raw0、`raw43` 未在本轮新默认/新 subtitle/actionbar 下重跑（脚本期望旧文案/旧默认）；本轮用 primary+lockdown+full+command+fail3 覆盖新标准关键路径，防顶号/Tab 的 Mixin 代码只增未删但未重跑其 E2E。
7. 多 JDBC 后端（MySQL/MariaDB/PostgreSQL）、真实 TrueUUID、online-mode/LAN、`pending_restore` 运行时、真实聊天签名等沿用 §11.6 的未验清单；本轮未改变这些路径。
8. `/unilogin reload` RCON 响应超时见 §13.4；配置热重载本身已由 lockdown 探针和日志验证。

### 13.6 收尾状态

- 最终探针服（`forge-impl-probe\server-chat`，端口 25689/25690）已由 RCON `stop` 优雅停止（exit 0）；cross-e2e 服每轮 `stop` 后 exit 0；25665/25689/25690 无监听；无残留 java 进程（本任务启动的）。
- 证据快照：`D:\Project\UniLogin-scratch\1211-forge-e2e\evidence-ux\task78-*`（primary 29/29、lockdown 6/6、full 23/23、command 26/26、fail3 8/8 的结果 JSON/控制台日志/最终服务端日志/UX_STANDARD 副本）；原始：`impl-forge3\task78\{logs,*.js,audit-lib.js,final-*-console.log}`、`cross-e2e\logs\runs\forge-20261225-035227|035327|035418`。
- 未打 tag；待 lead/verifier 独立复核。真实客户端与跨加载器等未验项须保持 UNVERIFIED。

---

## 14. task-93：`/logout` 重锁主动清除 Team/Scoreboard/BossBar + 锁定信息过滤（对齐 Fabric task-91；2026-12-25 05:30，当前最终状态）

> 起因：client-e2e 真客户端在 Fabric 发现 `/logout` 重锁仅 PlayerRemove(others)+丢弃新包，客户端**已收到的** Team/Scoreboard(sidebar)/BossBar 仍残留；Fabric 由 `bbc946f` + `UniLoginServer.clearScoreboardTeamBossBarForLocked` 修复。1.21.1-Forge 在 task-85 已注明同局限；1.20.1-Forge task-78 尚未包含锁定信息过滤/缓冲层。本轮两个分支统一补齐：登出主动清除 + 认证后全量恢复 + 初始 locked 无 meta + 重锁再清 + 反复；本轮只改 `1.20.1-Forge` 与 `1.21.1-Forge`。

### 14.1 提交、构建、产物（1.20.1-Forge）

- 代码提交：`adb67a8f7b3aef747a7cd521ed7231aa45d671e4`（`fix(security): actively clear scoreboard, teams and bossbars on void relock (task-93)`）；docs 提交随后；仅改 `D:\Project\UniLogin-worktrees\1.20.1-Forge`（与 1.21.1-Forge `7c1661c`）。
- 构建：`JAVA_HOME=C:\Program Files\Java\jdk-17.0.20.1 ./gradlew clean build --no-daemon --console=plain` → **BUILD SUCCESSFUL in 2m 4s**（日志 `impl-forge3\task93-clean-build-1201.log`）。
- **61 tests / 15 个测试类，0 failed / 0 errors**（60→61：`IsolationSecurityPolicyTest` 新增 `lockedInfoFilterCoversBossBarTeamScoreboardOtherChatAndHeader`，反射检查 `LOCKED_INFO_S2C_DROP` 10 个真实 1.20.1 包类名）。
- 最终产物：`build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`，**21,643,172 字节**，SHA-256 **`8e24bdb6aae033a08cb23e0758192923bc294c1afa038c41874bedf66de83b36`**（2026-12-25 05:16:51；构建字节码 major 61 / Java 17，唯一 Universal Jar，无 MC/Forge 类）。注意 build 中间产物 jar（`264ba154…`）被 clean build 替代，全部最终 raw 证据均在 clean jar `8e24bdb6…` 上重跑。
- `docs/UX_STANDARD.md` 同步为 main 最新原样副本（SHA-256 `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`）；README/CONTRACT 更新；`docs/contracts/` 未改。

### 14.2 实现

**A. `/logout` 重锁主动清除（Fabric `clearScoreboardTeamBossBarForLocked` 对等；1.20.1-Forge `ForgeBridge.clearMetadataForLocked`）**
- `AuthManager.relockAfterLogout` 在 `enterVoidIsolation` 后调用 `RuntimeBridge.onRelockInfoHide(s.key)`（本轮为 1.20.1-Forge 新默认方法，1.21.1-Forge 复用已有钩子）。`ForgeBridge.onRelockInfoHide` 先 `shouldFilterLockedInfo(playerId)` 门控（**显式 lockdown 为 no-op**，对齐 Fabric；void 模式生效），清空该玩家 info 缓冲、发 `ClientboundPlayerInfoRemovePacket(其他在线玩家)`，然后 `clearMetadataForLocked(p)`：
  1. **Team**：`server.getScoreboard().getPlayerTeams()` 每个 → `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；
  2. **Score**：每个 objective 的 `getPlayerScores(objective)` → `new ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE, score.getOwner(), objective.getName(), 0)`；
  3. **Objective**：每个 objective → `new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_REMOVE)`（1.20.1 客户端按 action=1 移除）；
  4. **Display**：slot `0..18`（`Scoreboard.DISPLAY_SLOTS`=19）全部 → `new ClientboundSetDisplayObjectivePacket(slot, null)`；
  5. **BossBar**：`server.getCustomBossEvents().getEvents()` 中 `bar.getPlayers().contains(p)` 的每个命令 BossBar → `ClientboundBossEventPacket.createRemovePacket(bar.getId())`（**不调用 removePlayer/setPlayers，不改 server viewers/进度/颜色/名称**；auth resync 会 `createAddPacket(bar)` 按当前状态恢复）。
- 全程在 `AuthManager.setListSyncBypass(playerId,true)` 中发送：`ServerGamePacketListenerImplMixin` 的 info 过滤 `shouldFilterLockedInfo` 先看 bypass，故这些 remove/clear 包**放行且不入缓冲**；任何锁定期间新的 Team/Scoreboard/BossBar 更新仍被丢弃并缓冲（不会重放旧 add/旧值覆盖）；服务端 scoreboard/team/bossbar 状态完全未改，只清客户端显示。
- 顺序：hide others → clear team/score/objective/display/bossbar →（随后 AuthManager 发 Challenge/guide/title/actionbar）；实测同一 logged-out tick 内 remove 全部到达。

**B. 认证后恢复（本轮改为全量 server-state resync）**
- `AuthManager` 自动建号成功（premium）与 `applyOutcome` 成功路径（`state=AUTHENTICATED`、已 `leaveVoidOnAuth`）调用 `RuntimeBridge.onAuthInfoResync(s.key)`（1.20.1-Forge 新增；1.21.1-Forge 已有并扩展）。
- `ForgeBridge.onAuthInfoResync`：① 先 `drainInfo` 按原序重放锁定期间缓冲的 packet（player_list/team/scoreboard/bossbar 更新等）；② `ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(online)` 恢复完整 Tab；③ **全量 resync 当前服务器状态**：所有 team `createAddOrModifyPacket(team, true)`、每个 objective `ServerScoreboard.getStartTrackingPackets(objective)`（objective + score 当前值，按 objective 去重）、slot 0..18 `new ClientboundSetDisplayObjectivePacket(slot, sb.getDisplayObjective(slot))`、对该 viewer 可见的每个 `CustomBossEvent` `createAddPacket(bar)`。因此 logout 清掉客户端模型后，auth 仍能恢复 team/score/sidebar/bossbar（包括 locked 期间被改的 score 9/blue 颜色）。服务端状态只读。
- 反复：每次 `/logout` 再清、每次 `/login`/`/register` 恢复；`onInfoDisconnect` 在 `onPlayerQuit` 开头清缓冲。

**C. 1.20.1-Forge 补齐锁定信息过滤/缓冲（对齐 1.21.1-Forge task-85 / Fabric task-82）**
- 此前 1.20.1-Forge 只有 pre-void 世界数据过滤与 early join，没有 locked-info 过滤：本轮新增 `IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP`（10 类：BossEvent、PlayerChat、CustomChatCompletions、PlayerCombatKill、TabList、DisguisedChat、SetDisplayObjective、SetObjective、SetScore、SetPlayerTeam）与 `isLockedInfoDrop`、`ForgeLockedPacketFilter.shouldDropLockedInfo`。1.20.1 无 `ClientboundResetScorePacket`，score remove 走 `ClientboundSetScorePacket(Method.REMOVE)`。
- `AuthManager` 新增 `Session.listSyncBypass`、`shouldFilterLockedInfo(UUID)`（仅 void 模式，state UNAUTH/AUTHENTICATING、非 closed/exempt/failed/returning）、`isListSyncBypass/setListSyncBypass`。
- `ForgeIsolationGuard` 新增 `shouldFilterLockedInfo(ServerPlayer)`、有界 per-player 缓冲（512，`captureInfo/drainInfo/clearInfo`）、`isJoinLeaveSystemMessage`（`multiplayer.player.joined/left/joined.renamed`）。
- `ServerGamePacketListenerImplMixin.send` 两个重载统一 `unilogin$filterOutbound`：① pre-void 世界数据 drop（原样保留）；② locked-info 时 `ClientboundPlayerInfoUpdatePacket` 按 entry 重写为**仅 self**（无 self 则丢），原包缓冲；`ClientboundPlayerInfoRemovePacket` 只保留 self；join/leave system chat 丢；10 类 info 包丢弃并缓冲；bypass 时全部放行不捕获。**初始 locked 仍无 Team/Scoreboard/BossBar/meta 包**，auth 前 player_info 仅自己。
- 新增 `RuntimeBridge` 默认钩子 `onAuthInfoResync/onRelockInfoHide/onInfoDisconnect`（测试 bridge 默认 no-op）。

**D. 1.21.1-Forge 对应实现**
- 复用 task-85 已有的 `onAuthInfoResync`/`onRelockInfoHide`/缓冲/自建 `LOCKED_INFO_S2C_DROP` 与 bypass；本轮 `ForgeBridge` 新增 `resyncMetadataAfterAuth`（1.21.1 API：`DisplaySlot.values()`、`listPlayerScores`→`ClientboundResetScorePacket(owner, objective)`、`ClientboundSetObjectivePacket.METHOD_REMOVE`、`getStartTrackingPackets`、`CustomBossEvents.getEvents()`、`createAddPacket`）与 `clearMetadataForLocked`（同 Fabric：team remove、reset_score+objective remove、全 19 DisplaySlot null、viewer 可见 BossBar remove），在 `onRelockInfoHide` 中调用；`onRelockInfoHide` 加 `shouldFilterLockedInfo` 门控（**显式 lockdown 下 hide/clear 不再执行**，对齐 Fabric；task-85 之前未门控且 raw lockdown 未验 info）。`onAuthInfoResync` 重放缓冲+玩家列表后调用全量 metadata resync。

### 14.3 最终 clean jar（`8e24bdb6…`，21,643,172 B）raw **有状态** 探针（1.20.1-Forge）

脚本：`impl-forge3\task93\raw93-1201.js`（由 Fabric task-91 `raw91.js` 适配：端口 25689/25690、RCON pass、输出目录；1.20.1 vanilla raw client + RCON，无 Mod；`server-chat` 全新 world/config 默认 void）。
结果：`impl-forge3\task93\1201-final\raw93-result.json`（快照 `task93-evidence\1201\raw93-result.json`；控制台 `raw93-1201-final-console.log`）；**7/7 PASS**（A=`T91A05137`、B=`T91B05137`）：
1. `locked_initial_no_meta_packets` — A 首次 nohello 进 void 后 teams/objs/displays/scores/bars 全空（初始 locked 无 meta）。
2. `auth1_register_restores_team_scoreboard_bossbar` — `/register` 后收到 team add（mode 0/2/3）、objective add（action 0）、sidebar display（obj）、score（B=7）、bossbar add（action 0）。
3. `logout_actively_clears_team_objective_display_score_bossbar` — `/logout` 后同一时刻收到：team remove（`teams mode=1`）、objective remove（`action=1`）、display clear（`pos=1, name=""`）、score remove（`scoreboard_score action=1 item=t91obj obj=T91B…`）、bossbar remove（`action=1`，同 bar UUID）。
4. `locked_after_logout_new_metadata_stays_filtered` — locked 期间 RCON `scoreboard players set B t91obj 9` / `bossbar color blue` / `team color blue` 后计数零变化：teams `[6,6]`、objs `[3,3]`、displays `[40,40]`、scores `[3,3]`、bars `[3,3]`。
5. `login_restores_team_scoreboard_bossbar_again` — `/login` 后 team/obj/display/score（value=**9**）/bossbar add 再次到达。
6. `second_logout_clears_again` — 二次 `/logout` 再收到全套 remove/clear（team mode1、obj action1、display `''`、score action1、bar action1 同 UUID）。
7. `second_login_restores_again` — 二次 `/login` 再恢复 team/obj/display/score/bar。

### 14.4 回归（最终 clean jar `8e24bdb6…`）

- **security primary 29/29 PASS**：`impl-forge3\task78\logs\task78-void-2026-12-24T21-22-38-675Z.json`（快照 `task93-evidence\1201\primary-1201-final.json`；控制台 `primary-1201-final-console2.log`）。覆盖 nohello 0 overworld chunk/spawn/position、actionbar/冻结/look-only/即时回锚、spectate 单发+30 连发 0 泄漏、dup（同名/大小写变体旧会话保留）、register 回原位、logout 重进、信息锁等。
  - 首轮 primary 28/29 仅 `B_register_clears_reminder` 失败：探针在 B join 后固定等 1300ms 就发 `/register`，本次 B 的 reminder 尚未开始（clears=0、barsTail=[]），并非产品回退；把探针 B 注册前等待改为 2800ms（让 nohello grace title/actionbar 先开始）后重跑 **29/29**。
- **raw full 23/23**：`cross-e2e\logs\runs\forge-20261225-052141\results\forge-e2e-2026-12-24T21-22-34-160Z.json`（快照 `1201\full23-result.json`）。
- **raw command main 26/26**：`cross-e2e\logs\runs\forge-20261225-052306\results\command-forge-e2e-main-...json`（快照 `1201\command26-result.json`）。
- **raw fail3 8/8**：`cross-e2e\logs\runs\forge-20261225-052406\results\command-forge-e2e-fail3-...json`（快照 `1201\fail3-result.json`）。
- 自动化 tests 61/61（见 14.1）。
- 未重跑：旧 hardening 28/28（本轮 security primary 覆盖 dup/Tab/spectate/信息锁等核心；hardening 脚本未在 task-93 jar 上重跑）；显式 lockdown raw（task-78 曾在旧 jar 通过；本轮仅把 hide/clear 加 `shouldFilterLockedInfo` 门控使其在 lockdown 下 no-op，未在最终 jar 重跑 lockdown）；title/chat/zero/旧 actionbar 与跨加载器 raw 未重跑（本轮改动仅在锁定信息/清除路径，不影响这些路径；task-78/1.21.1 上轮证据保留）。

### 14.5 未验证 / 限制（task-93 如实声明）

1. **真实 Forge 1.20.1 客户端画面未实测**：raw 证明客户端收到了 team remove / objective remove / display clear(null) / score remove / bossbar remove 事件且之后新 meta 无包；但真实客户端屏幕上的 sidebar/nametag/BossBar 是否在同一帧完全消失、旧 BossBar 是否无残留、auth 后重绘顺序，仍属 **UNVERIFIED（需真实客户端复核）**。本轮未启动 Forge 客户端、无截图。
2. **显式 lockdown 下 info hide/clear no-op**：按 Fabric 语义本轮 `onRelockInfoHide` 用 `shouldFilterLockedInfo` 门控（lockdown 不隐藏/不清除）；但**未在最终 jar 上 raw 重跑显式 lockdown**；上一轮 task-78 lockdown 6/6 只验可见/冻结/注册，未验锁定信息。lockdown 下其他玩家/聊天/Tab 仍可见（与 Fabric 一致）。
3. **部分旧回归未重跑**：旧 hardening 28/28、旧 `task78` raw 的 title/chat/zero/旧 actionbar、显式 lockdown raw、跨加载器/真实客户端 GUI/ghost/输入锁（task-78/1.21.1 既有未验）未在本轮最终 jar 重跑；仅 security primary 29/29 + full/command/fail3 + raw93 有状态探针 + 61 tests 在本轮最终 jar 实跑。
4. **边界**：BossBar 仅处理 `CustomBossEvents.getEvents()` 中 `getPlayers().contains(p)` 的命令 BossBar（vanilla `/bossbar`）；其他 Mod 自定义 bossbar/scoreboard 不属于本契约；`getStartTrackingPackets` 在 auth 时发送当前 tracked 状态；若 Mod 绕过 `ServerScoreboard` 直接发自定义 scoreboard 包，不在保证范围。锁定期间若管理员删除 objective/team/bar，auth resync 读取当前状态（删除后不会恢复），这是期望语义。
5. **多 JDBC/TrueUUID/online-mode/聊天签名等**沿用 §6/§13 未验清单；`onPlayerQuit` 清理缓冲未在真实断线并发下压力测试。

### 14.6 收尾

- 1.20.1-Forge 最终服（`forge-impl-probe\server-chat`，25689/25690）与 1.21.1-Forge 最终服（`1211-forge-server`，25821/25822）均 RCON `stop`、exit 0、端口无监听；无残留 java 进程；scratch world/config fresh 后默认 void/默认别名/authTimeout 60。
- 证据快照：`D:\Project\UniLogin-scratch\task93-evidence\1201\` 与 `...\1211\`（结果 JSON、console、server log）。未打 tag；待 lead/verifier 复核；真实客户端清除效果按用户要求在 `client-e2e` 复测最佳。

---

## 15. task-122：Forge 事件取消安全审计 + 锁定目标清理 + 客户端空点击 hotfix（2026-12-26，当前最终状态）

> 触发：1.8.9-Forge 真客户端 P0——`ForgeEvents.onTarget` 对 `LivingSetAttackTargetEvent` 调 `setCanceled(true)`，但 1.8.9 该事件非 `@Cancelable` → 僵尸选中锁定玩家时抛 `IllegalArgumentException` 整服崩。lead 要求跨 1.20.1/1.21.1/1.20.2-Forge 审计全部 `setCanceled(true)`；随后 1.16.5 又发现**客户端 `ClientEvents` 直接对 `PlayerInteractEvent` 基类 setCanceled，空点击（RightClickEmpty/LeftClickEmpty）非 @Cancelable 可崩客户端**。本轮对 1.20.1-Forge 审计并 hotfix（1.21.1-Forge `0e969c6`、1.20.2-Forge `2c5488b` 同步）。

### 15.1 代码提交 / 构建 / 产物

- 代码提交：`edb0f2068d0b1f26f40c0253dba1e66965f465bc`（`fix(security): audit cancellable Forge events and clear mob targets on lock (task-122)`）；docs 提交随后；只改本 worktree。
- clean build：**BUILD SUCCESSFUL in 2m 51s，61/61 tests（15 类）**（`impl-forge3\task122-clean-build-1201.log`）。
- 最终 jar：`UniLogin-1.0.0-1.20.1-Forge.jar` **21,644,288 B**，SHA-256 **`c10f8f33990e899acd5eca188ed3c32c7bb4469a6a445e27a3e33cab01da8ecb`**（2026-12-26 clean build）。上一版 `8e24bdb6…` 作废（task-122 新增代码）。
- `docs/UX_STANDARD.md` 仍为 main 最新副本 `274a229f…`。

### 15.2 审计矩阵（Forge 47 字节码实查）

方法：`javap -v` 检查 `forge-1.20.1-47.4.32_mapped_official_1.20.1.jar` 中每个事件类注解；同时审计 `ClientEvents` 的 3 处客户端取消。**结果（1.21.1/1.20.2 同表，分别对 Forge 52/48 验证，三者一致）**：

| 事件 (handler) | @Cancelable | 处理/结论 |
| --- | --- | --- |
| `ServerChatEvent` / `CommandEvent`（直接 setCanceled） | **true / true** | 安全（锁定聊天/非白名单命令） |
| `LivingChangeTargetEvent`（`onTarget`） | **true** | 安全；**`LivingSetAttackTargetEvent` 在 Forge 47/48/52 均不存在（class not found）**，本分支未监听/未使用，1.8.9 P0 无同源 |
| `LivingAttackEvent` / `LivingHurtEvent` / `LivingDamageEvent` | true | 锁定受害者取消（纵深防御） |
| `AttackEntityEvent` / `LivingEntityUseItemEvent.Start` / `.Tick` | true | 安全 |
| `PlayerInteractEvent` 基类 | false（基类不直接触发） | `onInteract` 走 `cancel()`（先判 isCancelable） |
| ├ `RightClickBlock` / `RightClickItem` / `LeftClickBlock` / `EntityInteract` / `EntityInteractSpecific` | **true** | 取消 + ghost resync |
| ├ `RightClickEmpty` / `LeftClickEmpty` | **false** | 客户端-only 空点击：**旧 1.20.1 `ClientEvents.onLocalInteract` 直接对基类 setCanceled(true) → 可抛 UOE 崩客户端；本轮 hotfix 改为 `isCancelable()`+UOE 保护，仅可取消子类才 cancel/setCancellationResult**；服务端 onInteract 走 cancel() 自动跳过 |
| `BlockEvent.BreakEvent` / `EntityPlaceEvent` | true | 安全 |
| `ItemTossEvent` / `EntityItemPickupEvent` | true | 安全 |
| `PlayerContainerEvent.Open` | **false** | `cancel()` 跳过；fallback 下一 tick `closeContainer()`+inventory resync（已有） |
| `EntityMountEvent` / `EntityTravelToDimensionEvent` | true | 安全 |
| `PlayerSleepInBedEvent` | **false** | `cancel()` 跳过；fallback `setResult(Player.BedSleepingProblem.OTHER_PROBLEM)`（已有） |
| 客户端 `InputEvent.InteractionKeyMappingTriggered` / `AttackEntityEvent`（ClientEvents） | **true / true** | `onInteractionKey` / `onLocalAttack` 加 `isCancelable()`+UOE 保护；`onLocalInteract` 见上 |

- **`cancel(Event)` 改造**：`if (event == null || !event.isCancelable()) return;` 才 `setCanceled(true)`（保留 UOE catch）。直接 `setCanceled(true)` 仅在已确认可取消的 `ServerChatEvent`/`CommandEvent`；客户端旧 `PlayerInteractEvent` 直接调用已移除。
- **已有目标清理**：`onServerTick` 增 `LAST_LOCKED` 迁移跟踪；玩家未锁定→锁定（首次 join、`/logout` 重锁、lockdown 重锁）同一 tick 调 `clearMobTargetsForLocked(player)`：遍历全部维度实体，`Mob.getTarget()==player → setTarget(null)`、`getLastHurtByMob()==player → setLastHurtByMob(null)`；新目标获取由可取消的 `LivingChangeTargetEvent` 阻止 + LivingAttack/Hurt/Damage 取消；认证后 `locked=false` 不再阻止/清理，targeting 恢复。`clearMobTargetsForLocked` 为一次性迁移扫描（每玩家一次，非每 tick）；异常 best-effort catch。
- **1.20.1 特有客户端 hotfix**：`ClientEvents.onLocalInteract`（旧代码无条件 `event.setCanceled(true)`）改为仅 `isCancelable()` 时取消并 setCancellationResult(FAIL)；`onInteractionKey`/`onLocalAttack` 同样加 guard/UOE 保护。1.21.1/1.20.2 客户端交互锁走 `MinecraftMixin`/`MultiPlayerGameModeMixin`，无此 Forge 事件路径。

### 15.3 验证（hotfix jar `c10f8f33…`，flat world + raw 1.20.1，`online-mode=false`）

- **monster-safety（task-122）**：`impl-forge3\task122\monster1201\monster-1.20.1-result.json`（console `impl-forge3\task122\monster1201-console.log`）→ **11/11 PASS**：显式 `isolationMode=lockdown` + reload；默认 `difficulty normal`；认证玩家在 lockdown 中可被僵尸 targeting/伤害；`/logout` 后已有目标被清（僵尸 tp 10 格外不返回、玩家 health 不再下降、服务器不崩、RCON 响应）；`/login` 后僵尸重新 targeting/接近/伤害；新 locked join 附近僵尸不伤害/不选中（tp 远离不返回）；`/register` 后 targeting 恢复。
- **回归**：security primary **29/29 PASS**（`impl-forge3\task122\primary-1201-console.log`；`task78\logs\task78-void-*.log`）；有状态 meta raw93 **7/7 PASS**（`impl-forge3\task122\raw93-1201b\raw93-result.json`，console `raw93-1201b-console.log`）。首轮 raw93 在 lockdown→void reload 后首跑出现 A 未进 void 而 5/7；同一服务端重跑 7/7（记录为测试编排/reload 时序 flake，非本次代码改动路径）。
- 自动化 **61/61 tests**；clean build 2m51s。
- 未重跑：full23/command26/fail3/timeout/lockdown/raw69 等（本轮代码改动仅 ForgeEvents 取消守卫/目标清理 + 1.20.1 ClientEvents 空点击保护，未动网络/认证/隔离/元数据清除；其 task-93 最终 jar 证据仍见 §14 与 `task93-evidence`）。宣称为 hotfix 增量验证而非重跑全套。

### 15.4 未验证/限制

- **真实客户端未实测**：1.20.1 客户端空点击（右/左键空气）不再崩的修复由 Forge 47 注解字节码 + 代码路径审阅确认，**没有真实 1.20.1/1.21.1/1.20.2 客户端实机验证**（无客户端运行/截图）；raw monster-safety 用 raw 客户端 + RCON 真实僵尸验证服务端不崩/targeting/清除/恢复，但真实客户端渲染/延迟 tick 下行为仍未验。
- monster 探针场景为超平坦世界显式 lockdown（玩家留主世界）；默认 void 下锁定玩家在 void 无怪物，但其 pre-void 窗口/重连进入期间的目标取消由同一 `LivingChangeTargetEvent` 守卫覆盖，未专门 raw 复验。默认 world 地形/其他 mob（骷髅、苦力怕、末影人）未逐个测，机制相同（Mob target 清理 + LivingAttack/Hurt/Damage 取消）。
- 未测：mod 直接 `mob.setTarget()` 绕过 Forge 事件 / 使用其他目标内存（如 Brain memory）的第三方 mob；`Mob.getLastHurtByPlayer` 独立路径未单独清（`setLastHurtByMob(null)` 会连带清，源码审阅）；真实高延迟/多玩家同时 logout 的 tick 开销未压测。
- 原有未验项（真实客户端 GUI/ghost/输入锁、跨加载器、JDBC/TrueUUID/online-mode、stale-void 等）沿用 §14.5。

### 15.5 证据

- `impl-forge3\task122\`：`monster1201\monster-1.20.1-result.json`、`monster1201-console.log`、`raw93-1201b\raw93-result.json`、`raw93-1201b-console.log`、`primary-1201-console.log`、`raw93-1201-console.log`（首跑 5/7 记录）；`task122-clean-build-1201.log`。
- 最终 jar 快照由 `build/libs` 对应 SHA c10f8f33…；服务端验证后已 stop。

## task-179（2026-12-26）：ProtocolCodec.parseAuthResult 主动 OK P1 修复

- **根因**：chat `/register` / `/login` / `/l` 成功后 `AuthManager.applyOutcome` 的 `viaProtocol=false` 分支发送
  `sendAuthResult(s, 0, 0, 0, 0xFF, 0, 0, o.authMethod)`（action=0, requestId=0, code=OK, authMethod 1..4；契约 §3.4）。
  `ProtocolCodec.parseAuthResult` 旧校验仅在 action==LOGIN/REGISTER 时允许 authMethod!=0，抛
  `OK with authMethod requires login/register action`；`ClientState.onServerFrame` catch 丢帧 → `onAuthResult`
  未执行 → 客户端仍 CHAT_MODE / locked=true（服务端已认证）。真客户端实证见 1.13.2/1.20.6-Forge task-175/task-157。
- **修复**（`core/protocol/ProtocolCodec.java`）：放行 **`requestId==0 && action==0`** 的 proactive OK（authMethod 1..4）；
  request-based GUI（action LOGIN/REGISTER）路径不变；其它非法形状仍拒（action=0+requestId!=0+authMethod!=0、
  OK authMethod=0 action=0、OK remaining!=0xFF、非 OK authMethod!=0）。
- **服务端路径核对**：本分支 `AuthManager.applyOutcome` 在 chat 成功（viaProtocol=false）发 action=0/requestId=0 的
  proactive OK（上面源码行），**未改服务端**；GUI AuthSubmit 仍发回显 action/requestId。
- **新增单测** `client/ChatAuthResultAcceptanceTest`（4 tests）：proactive OK parse → `ClientState.onAuthResult` →
  AUTHENTICATED / locked=false / challenge=null；authMethod 1..4；request-based GUI 仍 parse 并认证；非法形状仍拒；
  chat `/register` / `/login` / `/l` 共用同一 proactive 帧。
- **clean build**：16 classes / **65 tests / 0 failures**；jar `UniLogin-1.0.0-1.20.1-Forge.jar`
  **21,644,294 bytes**，SHA-256 `86b40ce46d72aba835ac6c7a73ffc08c7d8f1a3fcdd2d118401e821666ca86f9`。
- **raw 回归**（真 Java Forge 专服 + raw 客户端；证据 `scratch\impl-1212-forge\t179\` 与各支 scratch runs）：
  cross-e2e full 23/23 PASS；command main 26/26 PASS；`impl-forge3\raw43.js`（-ConfigSource void.json）22 项：18 PASS / 4 FAIL（同上 4 项旧 title/reconnect-rescue 期望漂移；reconnect_login_* 关键步骤 PASS；与 task-179 无关）。
- **未验证**：本分支真 Forge 客户端未复测（真客户端根因证据来自 1.13.2/1.20.6-Forge；本修复与它们的 parser 修法同构）；
  GUI/actionbar 实包与真客户端未重新验证 → 真客户端行为 UNVERIFIED。旧 4 项 raw43 失败为 title/rescue 旧期望漂移，
  不是 task-179 的 auth 回归，未在本次范围内修改旧脚本。


## 16. task-199：1.20.1-Forge MoveGuard A（P0/P1 线程竞态）+ P2 off-thread resync 修复（2026-12-26）

- **A 根因**：`ServerGamePacketListenerImplMixin.unilogin$handleLockedMove` 在 `handleMovePlayer` HEAD（Netty 线程，vanilla `PacketUtils.ensureRunningOnSameThread` 之前）调用 `ForgeIsolationGuard.handleLockedMove`；`movedBeyond` 时直接 `snap` → `connection.teleport(...)` + `setYRot/setXRot/setDeltaMovement/setOnGround`，无线程判断 → 与 server 线程 relock teleport 并发 `++awaitingTeleport` lost update → 重复 position id → 真客户端 `Invalid move player packet received` 踢线（同 Neo task-167/182；1.20.1 静止 `/logout` moved=false 未覆盖）。
- **P2 根因**：`handleContainerClick`/`handleSetCreativeModeSlot`/`handlePlayerAction`（及 `handleUseItemOn`/`handleUseItem`/`handleInteract`）HEAD 在 Netty 线程调用 `onBlockedInventory`/`onBlockedPlayerAction`/`onBlockedUseItemOn` → `ForgeEvents.resyncInventory`（`inventoryMenu.sendAllDataToRemote()`）/`resyncBlock`（`connection.send`）非线程安全。
- **修复**：新增 `core/isolation/MoveGuardPolicy`（`decide(locked,onServerThread)` PASS/DEFER_TO_SERVER_THREAD/HANDLE_NOW；`shouldCancelPosition`；`shouldSnap(hasPosition,movedBeyondAnchor)`）；Mixin 新增 `unilogin$onServerThread()`（`player.getServer()!=null && isSameThread()`）。
  - `handleMovePlayer` HEAD：`if (!unilogin$onServerThread()) return;` → Netty 线程不 cancel/不 teleport/不改状态，vanilla ensure 重派到 server 线程 → 再次进入并 cancel+snap；`handleLockedMove` 内部也先 `MoveGuardPolicy.decide(true, onServerThread)`，先于 `AuthManager` 读取；snap 仅当 movedBeyond（look-only/unchanged 不 teleport，B 保持）；异常回退 `onServerThread && isLocked`。
  - 6 个有副作用（inventory/block resync）handler：`if (!unilogin$onServerThread()) return;` 后再 `ci.cancel()` + guard；`ForgeIsolationGuard.onBlocked*` 经 `runOnServerThread(player, action)`（server 线程直接运行，否则 `server.execute` 兜底）。
  - 其余 35 个简单 HEAD 取消守卫改为 `if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();`（Netty 线程不 cancel → vanilla ensure 重派）。
  - **javap 审计例外**：vanilla 1.20.1 `ServerGamePacketListenerImpl` 49 个 handle* 中 9 个不调用 `ensureRunningOnSameThread`（handleEditBook/handleChatAck/handlePong/handleSignUpdate/handleChat/handleChatCommand/handleMessageDecodeFailure/handleKeepAlive/handleCustomPayload）；其中本 Mixin 注入的 4 个（editBook/chatAck/pong/signUpdate）是 cancel-only 守卫，保持 Netty 线程 `if (unilogin$locked()) ci.cancel();`（无外部状态写入；若也 defer 将因无重派而失效）。其余 40 个 ensure handler 全部覆盖；outbound `send` 过滤不 defer（按发送线程即时过滤）。
- **测试**：`core/isolation/MoveGuardPolicyTest` 7 tests（线程决策矩阵 PASS/DEFER/HANDLE_NOW；look-only/unchanged/moved；void eps 1e-4 与 lockdown eps 0.001 边界）；`forge/mixin/MoveGuardThreadingTest` 2 tests（源码审计全部 inbound HEAD 守卫、4 no-ensure 例外、guard 使用 policy 且线程判定先于 AuthManager、snap 只在 movedBeyond、resync 经 runOnServerThread/server.execute）。
- **clean build**：**19 classes / 77 tests / 0 failures**；jar `UniLogin-1.0.0-1.20.1-Forge.jar`，**21,647,054 bytes**，SHA-256 `20BDF76783460CFC18A619B2EDFB3FA7243D5DB942DD207C4EE7F2D10DE662D5`，major 61。
- **raw 回归**（独立 task-199 1.20.1 Forge 服：`impl-forge3\server-1201-task199`，从 cross-e2e kit 复制，port 25695 / RCON 25696 / pass t199rcon，fresh world+config 默认 void；final jar 实跑）：
  - raw full **23/23 PASS**（`task199-final-full.txt`；早先 `task199-raw-full.txt`）；
  - command main **26/26 PASS**（`task199-final-main.txt`）；command fail3 **8/8 PASS**（`task199-cmd-fail3.txt`）；
  - raw93 有状态元数据 **7/7 PASS**（`task199-final-meta.txt`、`task199-meta-final/raw93-result.json`）：locked 初始无 meta → auth 恢复 Team/Scoreboard/BossBar → logout 主动清 → locked 新 meta 过滤 → login 恢复 → 二次 logout 清/login 恢复；首次 meta 因复制 kit 的 `enable-rcon=false` ECONNREFUSED，开启 RCON + fresh world 后 7/7。
  - `raw43.js`（task-43 旧脚本）：18 PASS / 4 FAIL（`void_title_persistent_register`、`logout_login_title_persistent`、`reconnect_rescued_to_overworld_before_void`、`reconnect_void_title_login_form`），与本文件 task-179 记录的旧 title/reconnect-rescue 期望漂移一致，非 task-199 回归；`raw69` 无 1.20.1-Forge 脚本。
  - 另：raw/first join 偶见 `void isolation unavailable … falling back to lockdown` WARN：根因见 §18/task-210（early-join `placeNewPlayer` HEAD 内 DB future 若在 `whenComplete` 前完成，回调在 server 线程同步 → `curDim=null`；非 teleport 失败、无状态副作用、下 tick 重试成功）；raw full/command 仍 23/23、26/26。
- **真客户端 moved+并发 relock**：**PASS（3 轮）** — client-e2e task-189 用 jar `20BDF767…` 复测 **111/111 PASS**（main 70/70、relock 21/21、zh 15/15、lock 5/5；fresh 服 25984/25986、默认 void、新用户；证据 `scratch\client-e2e\logs\p20-evidence-20bdf767\`、`REPORT-1.20.1-Forge-client.md`）：3 轮 W 25t/8t/15t 移动中即 `/logout`，锁定期继续注入 W 45t → 无踢/无 Disconnected、phase=CHAT_MODE/locked=true/challenge=true/helloSent=true、void anchor dev=0.00、锁定期 look 稳定、`/login` 后 look 恢复 65/-22、W20 moved=3.84×3；server+client 日志 `Invalid move`=0、`duplicate`=0（`moved too quickly` 18 次为 RCON tp/锚点预期 warn）。
- **说明（B）**：保留 1.20.1-Forge 原有移动硬冻结语义（look-only 透传 vanilla；position 包取消；只有 movedBeyond 才 snap），未改变 movement 边界语义。

## 17. task-202：1.20.1-Forge 真客户端 reauth 状态机修复（2026-12-26）

- **真客户端实证（client-e2e task-189，旧 jar 9768f2b/86b40ce4）**：37 PASS / 5 FAIL；3 个真实产品 FAIL：`forge_logout_challenge_ready`、`forge_logout2_challenge_ready`、`forge_login_gui_opens_in_void`。`/logout` 后 void/Login HUD 正常但 `ClientState.phase=AUTHENTICATED`、`interactionLocked()==false`；第二次 logout 后 `challenge=true helloSent=true attempts=3 serverMode=2` 但 phase 仍 AUTHENTICATED；`/login gui` 140 tick 超时 `screen=null`（`onOpenGui` 早退）。
- **根因**：`client/ClientState.java`：`onChallenge` `if (phase != Phase.AUTHENTICATED) phase = CHALLENGE_READY;`；`onModeState` 同样跳过 AUTHENTICATED；`onOpenGui` 对 AUTHENTICATED 直接 return；但 `freshEpisode = phase == AUTHENTICATED || challenge == null` 已把 AUTHENTICATED 视作 reauth → 降级守卫遗漏。
- **修复**：`onChallenge` 非 INCOMPATIBLE 时总是 → `CHALLENGE_READY`（AUTHENTICATED + 新 Challenge → reauth；`helloSent` 保持设计：auth 成功后 false，reauth 重发 ClientHello → helloSent=true）；`onModeState` 随后可设 CHAT_MODE/CHALLENGE_READY（GUI 时 onOpenGui → GUI_OPEN）；`canOpenGui()` helper + `onOpenGui` 调度 try/catch；tick 防御分支 `phase==AUTHENTICATED && challenge!=null → CHALLENGE_READY`。`onAuthResult` 的 `helloSent=false` 不改（设计）。
- **单测**：`ClientReauthStateTest` 3 tests（AUTHENTICATED→onChallenge→CHALLENGE_READY/locked true/attempts=3/canOpenGui；reauth ModeState GUI+onOpenGui→GUI_OPEN；reauth ModeState CHAT→CHAT_MODE 且 /login gui 可开）；`ChatAuthResultAcceptanceTest` 4 tests 保留；总 **77 tests / 19 classes**。
- **任务书期望偏差（记录）**：task-199/202 的“hello 保留”按 1.13.2 task-159 写法不适用于 1.20.1-Forge；本分支认证成功后 `helloSent` 重置 false 为设计（client-e2e task-189 确认），reauth 时 onChallenge 重新发送 ClientHello（helloSent→true）；task-189 的 2 个 helloSent==true 断言 FAIL 是 harness 语义偏差，非产品缺陷（client-e2e 已调整）。
- **真客户端复测（client-e2e task-189，jar 20BDF767，111/111 PASS）**：chat `/logout`→CHAT_MODE pre-auth（isAuth=false、locked=true、challenge=true、helloSent=true）；GUI `/logout`→CHALLENGE_READY + UniLoginScreen 重开；`/login gui` 打开、EyeButton showPassword false→true→false、submit→AUTHENTICATED→overworld→W moved 6.00；GUI 登录后 `/logout` GUI 重开；chat `/login`、`/l` 均 AUTHENTICATED/overworld/W 6.00；错密 2→1→第3次 DisconnectedScreen（252/253/448ms）；同 JVM 重连→helloSent=true 重发 ClientHello→CHAT_MODE Login HUD→`/login gui`→submit→overworld→W 6.00；默认 void/9 项冻结 maxDev=0.00/look 65/-22/RCON tp dev=0/register W40 moved=8.16 均 PASS；zh 854×480+late en→zh 15/15、lockdown 5/5。残余 2 次 void WARN 见 §18（benign）。未验证：双人 meta（仅单客户端 A）、blocks、GUI 逐像素/眼睛 tooltip、真实 CUA 鼠标。


## 18. task-210：`void isolation unavailable … falling back to lockdown` WARN 根因分析（2026-12-26，benign/P3，无代码改动）

- **现象**：client-e2e task-189 新 jar（20BDF767 / 2e4cf55）111/111 PASS；服务端仅首次 join（`10:48:56 Forge2Main`，`p20-server-stdout.log` L58）与重连（`10:53:40 Forge2MainB`，L110）各 1 次 WARN；无 `teleport ... did not complete`/`teleport failed`/`enter void isolation failed`，客户端实际 `unilogin:void`/SPECTATOR/nonAir17=0 全 PASS。
- **直接根因（临时诊断栈，未入库，已还原）**：`ForgeEvents.prepareEarlyJoin`（`PlayerListMixin` HEAD `placeNewPlayer`，在 vanilla `playersByUUID.put` 之前）→ `onPlayerJoin`（async DB）；若 DB `findByName/findByUuid` 在 `whenComplete` 挂上之前已完成，`whenComplete` 在 **Server thread 同步**执行 → `ForgeBridge.runOnMain` 直接 run → `finishJoin` → `beginLockIsolation` 在 `prepareEarlyJoin` 内同步执行（debug 栈：`beginLockIsolation 1756 ← finishJoin 911 ← lambda$onPlayerJoin$1 789 ← runOnMain 80 ← whenComplete ← onPlayerJoin 776 ← joinSession 144 ← prepareEarlyJoin 124 ← PlayerListMixin ← PlayerList.m_11261_`）。此时 `bridge.dimension(s.key)`/`position` 返回 **null**（玩家尚未入 `playersByUUID`）；`enterVoidIsolation` 在 `curDim == null` 处 `return false` —— **未调用 `bridge.teleport`、未 `setGameMode(3)`、未置 `s.voidIsolationFailed`**（该字段仍是 false）。`beginLockIsolation` 打出笼统 WARN；`setupAnchorAndRestore` 因 pos=null 且默认 `safeSpawn/inventoryBackup=false` 无副作用；`startEpisode` 的 RSA keygen 异步 → Challenge 在玩家已注册后发送（不会丢）；`AuthManager.tick` 下一 tick `wantVoid != s.inVoid` 再次 `enterVoidIsolation`，debug 显示 `curDim=minecraft:overworld, pos=[…]` → 成功进 void。
- **不是 task-199/202 引入**：旧 jar 86b40ce4 在 `impl-forge3\server-1201-oldjar`（fresh kit，25697）复现同样 WARN 2 次（`server-oldjar3.log` 11:14:15/11:14:19；raw full 23/23 PASS）；旧/新 jar 的 `PlayerListMixin`/`ForgeEvents`/`AuthManager`/`ForgeBridge` class 哈希相同（`b4119960…`/`891b0ddb…`/`f4e3eecd…`/`c38dd818…`），`PlayerListMixin.java` diff=0；仅 task-199 的 `ServerGamePacketListenerImplMixin` 不同。旧 p19 0 次只是 DB 时序（回调落在 auth 线程 → `server.execute` 在 `placeNewPlayer` 之后）。
- **安全/状态**：该 WARN 路径 `voidIsolationFailed=false`、`inVoid=false`、锁定未变 → `shouldFilterPreVoidOutbound` 仍为 true（pre-void 过滤与 locked-info 过滤保持生效，无 overworld 泄漏窗口）；无额外 attempts/deadline/踢线/状态残留；下 tick void 成功 → **良性 P3 仅日志**。
- **处置**：仅 docs，无产品代码改动；`AuthManager`/`ForgeEvents`/`PlayerListMixin`/`ForgeBridge`/`ForgeIsolationGuard` 代码与 jar 20BDF767 不变；临时 debug 已 `git checkout -- AuthManager.java` 还原，`build/libs` 恢复 20BDF jar，worktree 干净。完整报告 `docs/TASK210-ANALYSIS.md`。
- **可选清理（未做）**：`beginLockIsolation` 在 `bridge.dimension(s.key)==null` 时直接 return（让 tick 重试；不 WARN/不 fallback），或细分 `curDim==null`（可重试 debug）与真实 teleport 失败（WARN）；如后续要做，加纯策略/日志断言并 clean build。


## 19. task-213：1.20.1-Forge metadata restore 重复 ADD / already exists 修复（2026-12-26；真客户端 task-217 110/110 PASS）

- **根因（同 1.21.1-Forge task-205 / legacy-client task-200 P1）**：`ForgeIsolationGuard.INFO_BUFFER` 的 locked-info capture 覆盖 `ForgeLockedPacketFilter.shouldDropLockedInfo` 的**全部**包（含 BossEvent/DisplayObjective/Objective/Score/PlayerTeam metadata）。认证后 `ForgeBridge.onAuthInfoResync` 先重放这些 create，随后 `resyncMetadataAfterAuth` 再发当前 Team/Objective/Display/BossBar → 客户端第二次 objective ADD 抛 `An objective with the name '...' already exists!`、team `Requested creation of existing team` → Network Protocol Error 断线；`resyncMetadataAfterAuth` 无 pre-clear，join-time 预置 metadata 也会撞。
- **修复**：新增 `core/isolation/MetadataRestorePolicy`（metadata 6 类：ClientboundBossEventPacket/SetDisplayObjectivePacket/SetObjectivePacket/SetScorePacket/ResetScorePacket/SetPlayerTeamPacket；`shouldBufferForReplay=false`；`requiresClearBeforeRestore=true`；`restoreSteps=[CLEAR_EXISTING, SEND_CURRENT_STATE]`）；`ForgeLockedPacketFilter.isLockedMetadataPacket(Packet)`；`ServerGamePacketListenerImplMixin` `shouldDropLockedInfo` 分支 metadata 直接 drop、不 `captureInfo`（非 metadata 继续 buffer）；`ForgeIsolationGuard.captureInfo` 入口也拒绝 metadata（防御 in depth）；`ForgeBridge.onAuthInfoResync` 重放前 `isLockedMetadataPacket → continue`；`ForgeBridge.resyncMetadataAfterAuth` 开头 `if (requiresClearBeforeRestore()) clearMetadataForLocked(p);` 先清再发。锁定隐藏/auth 恢复/logout 清/login 复语义不变；Protocol/Schema/API 字节不变。
- **单测**：新增 `core/isolation/MetadataRestorePolicyTest` 3 tests（`metadataIsRecognizedAndNeverBufferedForReplay`；`restoreAlwaysClearsExistingClientModelBeforeSendingCurrentState`；`sourcePinsClearBeforeCreateAndNoMetadataBuffering` 源码序 pin：resync clear 先于 createAddOrModifyPacket/getStartTrackingPackets/createAddPacket 且各一次、onAuthInfoResync 跳过 metadata 先于 send、Mixin meta guard 早于 captureInfo、captureInfo 入口拒绝 metadata 早于 INFO_BUFFER）。总 **80 tests / 20 classes / 0 failures**。
- **clean build**：jar `UniLogin-1.0.0-1.20.1-Forge.jar` **21,648,481 bytes**，SHA-256 **`296920EA08BE751BE90A8C52BC23C96670277F50A9240E108AE35972047E9D19`**，major 61。代码 HEAD `ffe5ace059a2ea618bddc227af6520aa9f1becaf`。
- **raw 回归**（task-199 server kit，fresh world/config 默认 void，port 25695/RCON 25696，final jar）：
  - raw93 有状态元数据 **7/7 PASS**（`task213-meta.txt` / `task213-meta\raw93-result.json`：锁定无 meta → auth 恢复 → logout 主动清 → locked 新 meta 过滤 → login 恢复 → 再次 logout/login；clear-before-restore 的额外 remove 不影响 `>=` 断言）；
  - raw full **23/23 PASS**（`task213-full.txt`）、command main **26/26 PASS**（`task213-main.txt`）、fail3 **8/8 PASS**（`task213-fail3.txt`）；
  - `raw43.js`（旧 task-43 脚本）：18 PASS / 4 FAIL（与 task-179 记录的旧 subtitle/reconnect-rescue 期望漂移一致，非 task-213 回归）；
  - server-213.log：0 `already exists` / `Requested creation` / `Network Protocol` / 业务 Exception；仅首次 join benign void WARN（§18）。
- **真客户端 meta（client-e2e task-217，jar 296920EA…，110/110 PASS，0 FAIL）**：**meta（join 后 RCON 创建）20/20** + **metapre（fresh 世界、启动客户端前 RCON 预置）20/20** + **main 70/70**（带 metadata 的 metapre 世界）。meta：初始 locked 无 meta；RCON `team add t157team`(red+成员)+`scoreboard objectives add t157obj`(score7, sidebar)+`bossbar add t157bar`(red, players@a, max100, value42) → 45t 仍 `sidebar=- bossBars=0 team=missing userTeam=-`（锁定隐藏）；chat `/register` → 不断线/overworld/AUTHENTICATED/locked=false/helloSent=false；client latest.log + server 日志 `already exists`=0、`Requested creation`=0、`Network Protocol`=0、`Invalid move`=0；恢复 `sidebar=t157obj bossBars=1 team=present userTeam=t157team`；`/logout` 全清（sidebar=-/bossBars=0/team=missing/userTeam=-）；chat `/login` 全复。metapre：fresh 世界先 RCON 建 team/objective/sidebar/bossbar → 客户端 join → 初始 locked 全隐藏；join 后 RCON `team join`+score7+`bossbar set players @a` → 45t 仍全隐藏；`/register` 不断线、无重复 create/Protocol Error → 恢复 → logout 清 → login 复。main 70/70：reauth（`/logout`→void Login HUD/CHAT_MODE locked/CHALLENGE_READY）、`/login gui` 打开+EyeButton submit→overworld W moved、GUI logout→AuthScreen 重开、chat `/login`、`/l`、错密 2→1→第3次 DisconnectedScreen、同 JVM 重连→helloSent 重发→`/login gui`→submit→overworld→W moved 全 PASS；9 项冻结 maxDev=0.00、look 65/-22、RCON tp dev=0、`/register` W40 moved=8.16。备注：`void isolation unavailable` 1 次（Forge213Pre fresh 首进，task-210 benign/P3）；`lost connection` 3=错密第3次 kick+正常结束；`Too many failed` 1；harness 首跑 meta 18/20 仅尾部空格断言 bug，已修 fresh 重跑 20/20（非产品）。证据：`scratch\client-e2e\REPORT-1.20.1-Forge-client.md` task-217（32.1KB）、`REPORT.md §0.15`、`logs\p21-evidence-296920ea\`（19）、`tools\ForgeAutoClient-preview18c-1201.java`、截图 `preview18c-1.20.1-Forge-296920EA` 28 张。**UNVERIFIED**：双人 meta（单客户端 A）、blocks、GUI 逐像素/眼睛 tooltip、真实 CUA 鼠标。


## 20. 2026-12-27 vanilla UI 风格 v2 pilot（原版风格统一；1.20.1-Forge）

用户明确“要求使用原版风格！”并确认 `scratch/ui-style-example-v2-vanilla/`（VANILLA_PILOT_BRIEF.md、v2-01..05 图、make_vanilla_mockups.py）。此前 v1 深色/aurora 方案作废，lead 已 revert 到 `0df867c`；本分支未恢复任何 v1 皮肤代码（`UiStyle`/hex/渐变前缀全部不存在）。仅 1.20.1-Forge；1.13.2-Forge 由 impl-1212-forge 负责。

### 20.1 代码/构建
- 代码 HEAD **`d022b0a3352a6e3c8bed83f4b904a0e32d082e7e`**（父 `0df867c`）；clean build **90 tests / 22 classes / 0 fail**（原 80 + `VanillaUiPilotTest` 7）；jar `UniLogin-1.0.0-1.20.1-Forge.jar` **21,651,468 B**，SHA-256 **`792A62F429AD602DADEBD20D9320485F43A18493B84E0D75824DB9EE08468B62`**，major 61；日志 `impl-forge3/v2-clean-build.log`。
- 变更：`client/UniLoginScreen.java`、新 `core/client/VanillaUiLayout.java`、`core/i18n/I18n.java`、`core/runtime/AuthManager.java`、`forge/ForgeBridge.java`、10 个 i18n JSON；新测试 `VanillaUiPilotTest`。
- **GUI**：`renderDirtBackground` 原版菜单 dirt（`renderBackground` 在已进世界时是透明暗色渐变，已修正为 dirt）；白 1x 非粗标题带阴影；白 labels 带阴影；`EditBox` `setBordered(true)` + 白字 + `setHint`/`setSuggestion` #808080 placeholder；原版灰 `Button` 主按钮 240×20、次按钮 `font.width(label)+16` 实测（`VanillaUiLayout.secondaryWidths` 158:78、gap4、不足则扩宽不截断）；20×20 原版灰眼睛按钮+浅灰眼+红斜线；Y 布局按 v2 brief（heading 22；Register 62/72/97/107/131/154/182；Login 88/98/124/136/164；status 207；大画布垂直居中）；底部状态行 Register 仅 Time left、Login Time left + Attempts left（标签 #AAAAAA/数字 #FFAA00/中点 #555555，非粗、本地化模板拆数）；Register info 替换 rules、Login info 在 input/primary 之间；error #FF5555/notice #FFFF55 带阴影；超 240 自动略缩不换行；默认 60s/3。保留 Enter/Tab/Esc/校验/Eye 独立/清密码/rebuild/onServerForm/关闭清空。
- **HUD**：`ForgeBridge.gradientTitle` 整串 `[ Register ]`/`[ Login ]` 单色 gold **#FFAA00 + bold**（无 aurora 渐变）；10 语种 subtitle/actionbar 去 `&l`（非粗）；subtitle `&b` 命令 + `&7` args；actionbar `&7` 标签 + `&6` 数字 + `&8` 中点；默认 60s/3。
- **Chat**：原版前缀 `&8[&bUniLogin&8]&r `（灰括号+青）；legacy 色板（黄 guide、绿 command/success、红 error、灰 args、金数字、青 clickable；无 hex/渐变）；en/zh 6 样例按 v2 图（guide register/login、reminder register/login、error、success、logout；`[Window login]`/`[窗口登录]` clickable 保留）；`error.invalid_password` 全语种 `{attempts}` 红/金，`AuthManager.chat` 自动补缺省 attempts；其它 8 语种保留原语义并同步 args 灰/数字金/句末标点；`I18n.stripFormatting` 支持 `[Window login]` 嵌套 clickable。
- **单测**：`VanillaUiPilotTest` 7（palette/layout、按钮宽度公式+158:78、GUI 源码 pin 无 scrim/aurora/hex+保留行为、HUD 字重/legacy 色板、en/zh 六样例+无 hex、AuthManager attempts 补参/登出双空格、默认 60/3）。总 **90 tests / 22 classes**。

### 20.2 raw 回归（final jar）
- fresh world/config，真 1.20.1-47.4.32 服 25695/25696：cross-e2e raw full **23/23**（`impl-forge3/v2-raw-full.txt`）；command main **26/26**（`v2-raw-main.txt`）；command fail3 **8/8**（`v2-raw-fail3.txt`）；server `server-1201-task199/server-v2-raw.log`。均 PASS。

### 20.3 真客户端截图（已回填：854×480 + 1280×720，2026-12-27）
- client-e2e 使用修好 lockdown 条件的 `uishot`/`uishot_login` 在 `scratch/ui-style-pilot/1.20.1-Forge/` 生成 **854×480 + 1280×720**：Register GUI、Login GUI（60s/3）、HUD `[ Register ]`/`[ Login ]`、chat guide/error/success/logout；能中文则附 zh。
- 同步要求：fg1201 必须回 `0df867c` 基线覆盖 v2 的 `UniLoginScreen`+新 `VanillaUiLayout`+`I18n`+`AuthManager`+`ForgeBridge`+全部 i18n，删除 v1 `UiStyle`/旧 i18n；`compileJava` 非 UP-TO-DATE。v1 dry/中间截图不用于 v2 验收。

### 20.4 真客户端截图回填 + chat 前缀补丁（2026-12-27）

- **代码**：`724c00f`（vanilla UI v2 pilot）→ `9407c75`（renderDirtBackground 原版 dirt 修正）→ **`d022b0a`**（chat 缺前缀自动补 + `VanillaChatPrefixTest` 3）→ 本 docs commit；clean build **90 tests / 22 classes / 0 fail**；jar **21,651,468 B / 792A62F4…**。
- **截图**（client-e2e uishot，真实 1.20.1-Forge dev client；`scratch/ui-style-pilot/1.20.1-Forge/`）：
  - 854×480：`p19-v2-en-854-register-gui.png`、`p19-v2-en-854-register-gui-early.png`、`p19-v2-en-854-login-gui-after-error.png`、`p19-v2-en-854-hud-register.png`、`p19-v2-en-854-hud-login.png`、`p19-v2-en-854-chat-success.png`、`p19-v2b-en-854-chat-error.png`（修复后重拍：`[UniLogin] Incorrect password. 2 attempts left.` 灰括号/青前缀 + 红/金均已显示）、`p19-v2b-en-854-hud-*`、`p19-v2b-en-854-register-gui-early.png`。
  - 1280×720：`p19-v2-en-1280-register-gui.png`、`p19-v2-en-1280-login-gui-after-error.png`、`p19-v2-en-1280-hud-{register,login}.png`、`p19-v2-en-1280-chat-{success,error}.png`。
  - harness 证据：`client-e2e/logs/p30-v2-en-1280-harness.log`（`uishot_register_gui countdownSeconds=60 remainingAttempts=3`、`uishot_hud_register title=[[ Register ]]`、`uishot_hud_login title=[[ Login ]]`、`chat_guide_register`/`chat_error_wrong_password` 等）、`p30-v2b-en-854-harness.log`（prefix 修复后）、各 `*-client-console.log`。截图右上角有 Minecraft 自带 toasts（聊天不可验证/社交界面），非 UI；可见控件/文本正常。
- **chat 前缀修复**：`ForgeBridge.chat` 原版 `invalid_password` 模板无 `{prefix}`，首次截图显示 `Incorrect password...` 无前缀；新增 `ForgeBridge.withChatPrefix`（仅玩家发送路径；console/log 不加；已有前缀不重复；clickable 原样） + `VanillaChatPrefixTest` 3（总 90 tests）。修复后 `p19-v2b-en-854-chat-error.png` 确认前缀。`p19-v2-en-854-login-gui-after-error.png` 无内联红字是 chat 模式错误已过去、重新 `/login gui` 属新屏幕（不保留 error），非缺陷。
- **1280×720 布局**：`uishot_register_gui` 日志 buttons `Register@200,214 240x20`、`Switch@200,242 158x20`、`Disconnect@362,242 78x20`；854 同；按钮文字完整、无裁切。