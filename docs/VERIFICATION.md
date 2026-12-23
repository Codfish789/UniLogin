# UniLogin 1.20.1-Forge — 验证记录（VERIFICATION）

本文件只记录**实际执行过**的命令、结果与证据路径；未执行或未确认的项目在 §6 明确列为未验证/限制。
验证日期：2026-12-23（Asia/Shanghai）。
最终代码提交：`7657182`（`fix(runtime): prefix all chat feedback, one-shot grace guide, preserve compatible client across relock; extend tests`；已 push `origin/1.20.1-Forge`）；本文件随后以单独 `docs(verification)` 提交。
最终 clean build 产物：`build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`，`21,595,206` 字节，SHA-256 `4e8be72b409877978342078c1235a2f8e62a2d53f936383a66c5c2dd4a861092`（21:44:30；与 scout E2E 使用的 21:40:50 构建 SHA 相同，构建可复现）。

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
