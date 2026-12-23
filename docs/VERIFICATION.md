# UniLogin 1.20.1-Forge — 验证记录（VERIFICATION）

本文件只记录**实际执行过**的命令、结果与证据路径；未执行或未确认的项目在 §6 明确列为本轮未验证/限制。
验证时间：2026-12-23（Asia/Shanghai）。源码提交：`3958386`（本文档随后单独提交）。

## 1. 环境与产物

| 项 | 值 |
| --- | --- |
| 分支 / 工作树 | `1.20.1-Forge` / `D:\Project\UniLogin-worktrees\1.20.1-Forge` |
| 构建 JDK | Eclipse Temurin/Oracle JDK `17.0.20.1`（`JAVA_HOME` 显式指向；默认 shell 的 JDK 26 会导致 Gradle 8.1.1 Groovy 脚本编译失败，不是源码问题） |
| Gradle | 8.1.1 wrapper |
| ForgeGradle | `[6.0,6.2)`；Forge `1.20.1-47.4.32`；official `1.20.1` mappings |
| 最终产物 | `build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`（`build/libs/` 唯一文件） |
| 产物大小 / SHA-256 | `21,591,802` 字节 / `58b73038fefa405fdd3ab9d0f98c8a864631525d65cb70b7b9462276aabc28d6`（`./gradlew clean build`，20:59:58） |
| 字节码 | `UniLoginMod.class` major **61**（Java 17）；`javap`/字节读取确认 |
| Jar 组成 | 3510 entries；`org/sqlite/**` 187 个条目保持原始包名（未 relocate），`io/github/codfish789/unilogin/libs/sqlite/**` 为 0；其余 h2/mysql/mariadb/postgresql/jbcrypt 仍 relocate 到 `io.github.codfish789.unilogin.libs.*` |

### 关键构建修复（均为实测定位，不是推测）

1. **sqlite-jdbc 不能 relocate**：`org.sqlite.core.NativeDB` 在 JNI `System.load` 后按硬编码原始类名回查；relocate 后独立 Java 17 探针复现 `NoClassDefFoundError: org/sqlite/core/NativeDB`（`SQLiteJDBCLoader.loadNativeLibrary`）。现 `build.gradle` 仅对 sqlite 取消 `relocate`，flat 进主 jar 并保留 `META-INF/services/java.sql.Driver` 中的 `org.sqlite.JDBC`。
2. **DDL Markdown 围栏**：从 `SCHEMA.md` 抽取的 `sqlite.sql` 末行带 ```` ``` ````，曾被当 SQL 执行导致 `SQLITE_ERROR unrecognized token: "```"`。现 `Storage.splitSql` 跳过围栏行，`sqlite.sql` 资源本身末行仍为围栏（运行时跳过）；独立探针在 shadow jar 上执行 12 条 SQL（4 表 + 8 索引）成功。
3. **dedicated 误判 EXEMPT**：`DedicatedServer.isPublished()` 恒 true，旧逻辑把 `LAN authEnabled=false` 套到 dedicated；现仅 `!server.isDedicatedServer()` 时才应用单人/LAN 豁免。
4. **密码数组别名 bug**：`AuthManager.handleOpened` 先 `op.wipe()` 再传 `op.password` 同一数组 → 传给校验的是全 0；现 `op.password.clone()` 后再 wipe，业务 `finally` 清零副本。
5. **`I18n.stripFormatting` 按钮标记**：`[[label|/cmd]]` 现正确提取 label（此前残留 `|/cmd|`）。

## 2. 构建命令与结果

```powershell
cd D:\Project\UniLogin-worktrees\1.20.1-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build
```

结果：`BUILD SUCCESSFUL`（clean build，含 `compileJava`、`processResources`、`test`、`jar`、`shadowJar`、`reobfJar`、`reobfShadowJar`）；12 个测试全部 PASSED。日志：`D:\Project\UniLogin-scratch\forge-impl-cleanbuild2.log`。
产物：`build\libs\UniLogin-1.0.0-1.20.1-Forge.jar`（`build/libs` 仅此一个文件，21,591,802 B，20:59:58）。

## 3. 自动化测试（`./gradlew test`，JUnit 5，12/12 PASSED）

真实输出（节选，`forge-impl-cleanbuild2.log`）：

- `I18nAndPasswordTest`
  - `tenLocalesHaveAll162KeysAndMatchingPlaceholders` PASSED：10 个内置语种各 162 键，键集合与 `en_us` 完全相同，`{placeholder}` 集合逐键一致。
  - `bcryptSha256KnownAnswerVector` PASSED：契约 KAT（prehash=`k9ELbt+gKAoi12aKP3q+xKB2EKStajFhkSepP29T1I4=`，salt16=`556e694c6f67696e53616c7430313621`，cost 12 → `$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.` 80 字符）；验证正确/错误密码；随机盐两次哈希不同；cost 10 下随机盐正常。
  - `passwordPolicyChecksInContractOrder` PASSED：4→5→6→7→8 顺序；空格、`"`、非 ASCII 被拒；`boB`/username 大小写比较；不 trim。
  - `localeNormalizationFallbackAndFormatting` PASSED：`zh-CN→zh_cn`、未知 locale → `en_us`、`&` 格式化与 `[[label|cmd]]` 按钮标记剥离。
- `ProtocolVectorsTest`
  - `allVectorsRoundTripByteExactly` PASSED：`docs/contracts/protocol-vectors.json` 全部 **16** 条向量：`wire[0]==messageType`、`wire[1..]==appFrame`、头校验 OK、按类型 parse 后再 encode 与 appFrame **逐字节相同**。
  - `authSubmitVectorPlaintextAndAadMatchCrypto` PASSED：`buildPlaintext` 与向量 `plaintextHex` 逐字节一致；`Crypto.aad(rid)` 与 `aadHex` 一致（24 B）；`ProtocolCodec.authSubmit` 重编码与向量 appFrame 一致；`parsePlaintext` 还原 action/username/password，`wipe()` 后密码缓冲为零。
  - `headerValidationDistinguishesVersionMismatchAndMalformed` PASSED：magic 错/type 错 → MALFORMED；version≠1 → VERSION_MISMATCH；0x13 已注册、0x00/0x14 未注册。
- `StorageTest`（真实 SQLite 文件 + 真实 H2 文件；临时目录）
  - `sqliteLifecycleAccountsFailuresSessionsAndPersistence` PASSED：建库/WAL 文件存在；插入 OFFLINE 账号；唯一约束（重复 `username_lower` → `uniqueViolation`）；`countAccountsByIp`；登录成功签发 IP 会话并 bump epoch；失败计数 3 次触发账号封禁（`banUntil=now+900s`）、IP 失败 2 次触发 IP 封禁并可解封；改密清会话；logout bump epoch；unban 清零；`pending_restore` 首次写入优先（空快照不覆盖）、回填 account、删除；close 后重开数据仍在。
  - `firstPasswordBindAndPurge` PASSED：PREMIUM_VERIFIED 无密码仅首次设密成功；OFFLINE 账号 `bindUuid` 保留密码；purge 删除不活跃账号、保留活跃账号并统计。
  - `failureWindowIsPureAndResetsAfterExpiry` PASSED：`Storage.nextFailure` 窗口/触发/过期/封禁期不变。
  - `h2BackendInitializesAndPersists` PASSED：H2 建表、插入、按名查询、失败计数、`unilogin-h2.mv.db` 生成。
- `AuthFlowTest`
  - `registerThenLoginWrongPasswordRotationAndRetry` PASSED：**不依赖 Minecraft 服务端**的真实端到端状态机测试（真实 SQLite + 真实 RSA-2048 OAEP-SHA-256 / AES-128-GCM 帧 + 实现 `RuntimeBridge` 的 fake bridge，在测试线程 pump 主线程任务）：
    Challenge → ClientHello → `AuthSubmit(REGISTER)` → AR(`action=2, code=0, authMethod=1, remaining=0xFF`) → `AUTHENTICATED`；账号 `OFFLINE`、`offlineUuid` 正确、hash 为 80 字符 `$unilogin$bcrypt-sha256$12$…`；审计文件出现 `"event":"REGISTER"` 且**不含密码、不含 hash**；随后同 UUID 重连 → 错密码 `LOGIN` → AR(`code=1, remaining=2`)+ROT 新 Challenge → 用新 nonce 正确密码 → AR(`code=0, action=1, authMethod=1, remaining=0xFF`) → `AUTHENTICATED`；账号 `failed_attempts=0`、`lastLoginTime>0`、`lastLoginIp=203.0.113.50`、`sessionEpoch=2`（注册自动登录 1 次 + 密码登录 1 次）。

## 4. 存储/驱动的独立探针（shadow jar，非测试 classpath）

探针源码在 `D:\Project\UniLogin-scratch\forge-impl-probe\`，classpath 仅最终 `UniLogin-1.0.0-1.20.1-Forge.jar`：

- `SqliteProbe`：`Class.forName("org.sqlite.JDBC")` → `DriverManager.getConnection("jdbc:sqlite:…")` → `PRAGMA journal_mode=WAL` 返回 `wal`（修复 relocation 后）。
- `DdlProbe`：读取 `assets/unilogin/ddl/sqlite.sql` 文本（相同 split 规则，跳过围栏/注释）在 SQLite 文件上执行 **12** 条语句 → 表 `unilogin_accounts`/`unilogin_ip_bans`/`unilogin_meta`/`unilogin_pending_restore` + 唯一/普通索引全部创建成功。
- `H2Probe`：`Class.forName("io.github.codfish789.unilogin.libs.h2.Driver")`（relocated）→ 连接、建表、插入、查询成功（`h2 select=ok`）。

## 5. Dedicated Server / 协议 E2E（scout-modern 的 `cross-e2e` harness，真实 Forge 47.4.32 服务端 + raw 协议客户端）

harness：`D:\Project\UniLogin-scratch\cross-e2e\run-e2e.ps1 -Server forge -Jar <jar> -Scenario full`，端口 25665，干净 world/config，`online-mode=false`，JDK 17。

| 运行目录（`cross-e2e\logs\runs\`） | jar | 结果与定位 |
| --- | --- | --- |
| `forge-20261223-202916` | 20:27 | 失败：`NoClassDefFoundError`（sqlite relocation / JNI）→ 取消 sqlite relocate |
| `forge-20261223-203624` / `-203729` | 20:36 | 失败：`SQLITE_ERROR unrecognized token: "```"` → DDL 围栏修复 |
| `forge-20261223-204008` | 20:39 | 失败：dedicated 被误判 EXEMPT、无 Challenge → `isDedicatedServer()` 修复 |
| `forge-20261223-204937` | 20:48 | 协议走到 REGISTER；`ERR_PASSWORD_CHARSET(6)`（密码数组被 wipe 清零）→ `clone()` 修复 |
| **`forge-20261223-205736`** | **20:56:28**（sha256 `d40c849b…`，commit `00bcfd7`） | **PASS：raw 协议全流程 23/23 steps，failed=0，exit 0** |
| **`forge-20261223-210110`（最终 jar）** | **20:59:58**（sha256 `58b73038…`，commit `3958386`，最终 clean build 产物） | **PASS：23/23 steps，failed=0**；同时确认 `welcome="Welcome, E2EY056IWN!"`（`{player}` 已替换）、`logs/unilogin-audit.log` 生成且含 `event=REGISTER` 记录（366 B，无密码/哈希）；日志 grep 密码/命令 0 命中 |

`forge-20261223-205736`（PASS）覆盖并逐项断言：
- 启动：`Done (…)!`、`UniLogin 1.0.0 started: storage=SQLITE status=OK`、`config/unilogin/config.json` 与 `config/unilogin/unilogin.db`+WAL 生成；无客户端类加载异常、无 `Exception in server tick loop`；`stop` 正常退出。
- Challenge(0x01) 388 B wire / 387 B appFrame / RSA 公钥 294 B / ttl 30 / timeout 60 / attempts 3 / min 6 / max 64 / 默认 regex / title `UniLogin` / welcome（该 jar 为字面 `{player}`，见下）；wire 前缀与向量 `s2c_auth_challenge` 一致。
- ClientHello(AUTO) → `MODE_STATE(mode=1 GUI, guiOpen=1, reason=4, remaining=59)` → `OPEN_GUI(form=2 REGISTER, 59, reason=0)` → `MODE_SWITCH(CHAT)` → `MODE_STATE(mode=2 CHAT, guiOpen=0, reason=2)` → 聊天指引（含可点击 `[[…|/login gui]]`）。
- LOGIN 未注册 → `AR(action=1, code=2 ERR_NOT_REGISTERED, remaining=3, requestId 回显)` + ROT 新 Challenge。
- REGISTER → `AR(action=2, code=0, remaining=0xFF, authMethod=1)` 自动登录。
- 新连接 B LOGIN → `AR(action=1, code=0, authMethod=1)`。
- 新连接 C 错密码 → `AR(action=1, code=1 ERR_INVALID_PASSWORD, remaining=2, retryAfterMs=0)` + ROT → 新 Challenge 正确密码 → `AR(OK)`。
- 日志脱敏抽检：在该 run 的 `server-stdout.log` / `server-latest.log` / `client-stdout.log` / `client-result.json` 中 grep `E2ePass|WrongPass|issued server command` → **0 命中**（客户端本身不打印密码；`UniLogin log redaction filter installed on 8 appender(s)` 已安装）。
- 证据文件：`cross-e2e\logs\runs\forge-20261223-205736\{client-result.json, client\*.log, server-stdout.log, server-latest.log, summary.json}`；候选 jar 快照 `cross-e2e\downloads\candidates\forge-205735.jar`。

**最终 jar（`58b73038…`，commit `3958386`，20:59:58 clean build）已由 scout-modern 在同一正式 Forge 47.4.32 环境重跑并通过**：`cross-e2e\logs\runs\forge-20261223-210110\`（`client-result.json`：`pass=True, steps=23, failed=0`；`summary.json`：`jarSha256=58b73038…`、`serverReady=True`）。该 run 相对 `d40c849b…` 额外确认：
1. `logs/unilogin-audit.log` 已生成：首行 `{"ts":…,"event":"REGISTER","level":"INFO","actor":"E2EY056IWN",…,"action":"self","result":"SUCCESS","detail":{"authSource":"OFFLINE","registerIp":"127.0.0.1"}}`（366 B；无密码/hash/盐）；
2. Challenge `welcome="Welcome, E2EY056IWN!"`（`{player}` 已替换为玩家名）；
3. 该 run 的 `server-stdout.log` / `server-latest.log` / `client-stdout.log` / `client-result.json` grep `E2ePass|WrongPass|issued server command` 仍为 **0 命中**；服务端日志：`UniLogin log redaction filter installed on 8 appender(s)`、`storage=SQLITE status=OK`、`UniLogin stopped`。
`AuthFlowTest` 已在测试内断言审计记录存在且不含密码/hash；`welcome` 替换由上述真实 E2E run 的 Challenge 解码值直接验证。

## 6. 未验证项与已知限制（诚实声明）

### 6.1 未实机验证

- **客户端 GUI**：`client/ClientState`、`UniLoginScreen`、`ClientEvents`、`ClientConfig` 已随 Universal Jar 编译打包；raw 客户端 harness 不会启动真实 Minecraft 客户端，因此**未做真实客户端点击/GUI 渲染/Tab/Enter/掩码切换/`/login gui` 回切/快捷键的实机验证**，也未验证其他模组弹窗（NEI 等）不能顶掉登录界面的范围。仅确认 dedicated server 不加载客户端类、客户端代码 compile 通过。
- **TrueUUID**：`TrueUuidBridge` 只在类存在时反射调用 `getStatus`/`isPremium`；本机未安装真实 TrueUUID 模组，**未做真实 TrueUUID 联调**。SPI `registerPremiumVerifier` 已实现但未与真实第三方验证器联调。**强可信正版首次进服自动建号（PREMIUM_VERIFIED auto-provision）本轮未实现**：强可信且无账号时当前走注册/设密流程（不会错误放行；但与 SCHEMA §3.3.2 的自动建号/免密存在差距）。正版改名/`REQUIRE_MIGRATION` 分支代码存在但未 E2E 验证。
- **MySQL / MariaDB / PostgreSQL**：DDL 已从 SCHEMA §4 原样抽取为资源，JDBC 驱动已 shade+relocate（MySQL/MariaDB/PG），连接参数走 `storage.jdbc.*`；**未连接真实数据库实例验证**。H2 仅单测（未 relocate classpath）+ shadow jar 驱动基础探针，未做 H2 全量 E2E。
- **聊天/命令路径的实机 E2E**：raw 协议 harness 不发送 `/login`、`/register`、`/logout`、`/changepassword`、`/unregister`、`/unilogin …` 等原版命令；这些路径由代码实现+编译+部分逻辑测试覆盖，**未经真实客户端/控制台命令 E2E**。同理，原版 `issued server command: /login …` 日志行的 Log4j 过滤未在实机上抓取验证（过滤器已安装到 8 个 appender；E2E 日志中无密码命中）。
- **未登录保护的实机行为**：Forge 事件处理器全部注册且编译通过（交互/攻击/伤害/破坏/放置/丢弃/拾取/打开容器/骑乘/跨维/睡觉/聊天/命令白名单），但**未用真实玩家客户端逐项实机验证**；`pending_restore` 的 safeSpawn/inventoryBackup 恢复路径默认关闭，未实机验证。
- **权限节点桥**：仅按 OP 等级（`getProfilePermissions`）判定管理员；未集成 LuckPerms 等权限节点桥（`unilogin.admin.*` 节点未查询）。
- **代理 / Velocity / 真实 IP**：`proxy.mode/trustedProxies/velocitySecret` 配置被解析但不生效：生效 IP 目前仅取连接直连远端地址（`ServerPlayer.getIpAddress()`），不解析转发头/代理协议；经代理时 IP 封禁/IP 会话/注册上限基于代理地址 → 属已知限制，未验证代理场景。

### 6.2 已知功能边界

- **同名同 UUID 精确重复登录**：原版 `PlayerList.placeNewPlayer` 在 `PlayerLoggedInEvent` 之前就会踢掉旧连接；无 Mixin 的 Forge 事件层无法阻止“新连接顶掉旧连接”。本实现的事件层检查可拦截大小写变体（`username_lower` 相同、UUID 不同）与同 UUID 的重复会话，但**无法在纯事件层阻止原版对完全相同 UUID 旧连接的顶号**（需 Mixin/核心修改，未做）。
- **Tab 补全限制**：未拦截未认证玩家的命令/玩家名补全（Forge 1.20.1 无公开补全事件，未写包拦截/Mixin）。
- **`/unilogin` 别名热改**：命令根/别名在 server starting 时注册；`reload` 可热更新多数运行时配置与语言/审计设置，但别名根名更名需重启（`ConfigLoader` 对 `threads.*`/`storage.*` 已列 restartRequired）。
- **`isIpConfirmed`**：以非回环直连 IP 视为可确认；回环（127.0.0.0/8、::1）不签发/不校验 IP 会话与 IP 封禁（与契约一致），但代理确认逻辑未实现（见上）。
- **`challenge` 的 `defaultUiMode`**：使用 `ui.defaultUiMode`（默认 GUI=1）；`welcome` 已替换 `{player}`；`title/welcome` 为纯文本（剥格式码）。
- **Java 版本**：字节码 major 61；运行验证仅在 JDK 17（Forge 1.20.1 要求）。

## 7. 复现步骤（干净环境）

```powershell
cd D:\Project\UniLogin-worktrees\1.20.1-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build                       # 12 tests + Universal jar
# 可选：raw 协议 E2E（需要 scout-modern 的 cross-e2e harness；不要与其他 E2E 并发占用同一 servers\forge 目录）
cd D:\Project\UniLogin-scratch\cross-e2e
powershell -NoProfile -ExecutionPolicy Bypass -File .\run-e2e.ps1 -Server forge `
  -Jar 'D:\Project\UniLogin-worktrees\1.20.1-Forge\build\libs\UniLogin-1.0.0-1.20.1-Forge.jar' -Scenario full
```

注意：以 JDK 26 作为 `JAVA_HOME` 运行 Gradle 8.1.1 会报 `Unsupported class file major version 70`（构建脚本编译阶段），必须显式使用 JDK 17。

## 8. 证据索引

- 构建日志：`D:\Project\UniLogin-scratch\forge-impl-cleanbuild2.log`（最终 clean build，12/12 PASSED，BUILD SUCCESSFUL）
- 测试报告：`build/reports/tests/test/index.html`、`build/test-results/test/*.xml`（工作树内生成，不入库）
- 探针：`D:\Project\UniLogin-scratch\forge-impl-probe\{SqliteProbe,DdlProbe,H2Probe}.java`
- E2E PASS（最终 jar `58b73038…`）：`D:\Project\UniLogin-scratch\cross-e2e\logs\runs\forge-20261223-210110\`（含 `server-stdout.log`、`client-result.json`、`summary.json`；服务端审计文件 `cross-e2e\servers\forge\logs\unilogin-audit.log`）
- E2E PASS（前一 jar `d40c849b…`）：`D:\Project\UniLogin-scratch\cross-e2e\logs\runs\forge-20261223-205736\`
- 失败→修复历史运行：`forge-20261223-202916`、`-203624`、`-203729`、`-204008`、`-204937`
- 契约与向量：`docs/contracts/protocol-vectors.json`、`docs/contracts/{PROTOCOL,RUNTIME,SCHEMA,API,I18N_KEYS}.md`
