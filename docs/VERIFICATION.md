# UniLogin 1.20.1-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过的项在 §5、§6 如实标注，不把构建成功或共享字节当作跨加载器/客户端实机证明。
>
> 分支：`1.20.1-Fabric`（orphan，独立历史，无共同父提交）  
> 最终记录对应提交：`0b2ae44`（P0 真客户端修复：INIT reset / `/logout` REAUTH / LoginScreen 自适应布局 / anchor 复采；文档提交紧随其后，其前为 `90b0053`/`ade8d22`）；契约基线 `main@406c08b129661d6e4a100897a3e172309221819c`  
> 作者/提交者：`Codfish789 <codfish@codfish.top>`  
> 产物：`build/libs/UniLogin-1.0.0-1.20.1-Fabric.jar`（Universal Jar，Java 17 / class major 61）

---

## 1. 构建环境与工具链

| 项 | 值 |
| --- | --- |
| OS | Windows（本机 `D:\Project\UniLogin-worktrees\1.20.1-Fabric`） |
| 构建 JVM | `C:\Program Files\Java\jdk-17.0.20.1`（JDK 17.0.20.1；`JAVA_HOME` 显式指向） |
| Gradle | Wrapper `gradle-8.8-bin`（`gradle/wrapper/gradle-wrapper.properties`，wrapper jar 入库） |
| 插件 | Fabric Loom `1.7.4` |
| Minecraft | `1.20.1`；Yarn `1.20.1+build.10`（v2） |
| Loader / API | Fabric Loader `0.16.14`；Fabric API `0.92.13+1.20.1`（运行环境依赖，不内嵌） |
| 编译目标 | `options.release = 17`，toolchain 17 |
| 内嵌库（全部 flat 进主 jar 根） | sqlite-jdbc `3.46.1.3`、mysql-connector-j `8.0.33`、mariadb-java-client `3.3.3`、postgresql `42.7.3`、h2 `2.2.224`、HikariCP `5.1.0`、bcrypt `0.10.2`、bytes `1.5.0`。初始尝试 JiJ，但 E2E 证明嵌套 jar 在 Fabric 工作线程不可靠（SQLite 驱动、BCrypt 先后 `NoClassDefFoundError`），故 `0aae38c` 起全部 flat；Fabric API/Minecraft/Loader 仍为运行环境依赖，不内嵌 |

## 2. 实际执行的命令与结果

| 命令 | 结果 |
| --- | --- |
| `.\gradlew.bat clean build`（JDK17；P0 修复后 jar 构建于 **2026-12-24 03:07:41**；raw/命令/真实客户端 E2E 均使用该产物 `09901ad1…`） | **BUILD SUCCESSFUL**；`compileJava`、`processResources`、`jar`、`remapJar`、`test` 全通过；**53 tests** / 0 failures / 0 errors / 0 skipped |
| 测试结果 XML（`build/test-results/test/TEST-*.xml`） | `ProtocolVectorsTest` 9、`SecurityKATTest` 6、`NonceLedgerTest` 5、`ConfigAndUtilTest` 8、`DatabaseTest` 10、`I18nAuditApiTest` 7、`ApiSignatureTest` 4、**`ClientResetPolicyTest` 4** → **53**（原 49 项未删改） |
| 产物（最新，P0 修复后） | `build/libs/UniLogin-1.0.0-1.20.1-Fabric.jar`，**21,742,147 bytes**，sha256 `09901ad18c0cd929a5660595c390fdce4f937060ca697d210c4ad4888583e38f`（2026-12-24 03:07:41，提交 `0b2ae44`；构建输出不入库；快照 `impl-fabric-snapshots\UniLogin-1.0.0-1.20.1-Fabric-p0-09901ad1.jar`）。相对前一候选 `186e9ee1…`（21,736,358B，21:57:48）差异：客户端 INIT 重置+JOIN 防御式 `onConnectionJoin`、`/logout` REAUTH（服务端 ModeState/OpenGui + 客户端 ACCEPT_REAUTH）、LoginScreen 自适应布局、`onPrepared` anchor 复采、诊断日志降 DEBUG + `sendWire` 失败 WARN、`ClientResetPolicy` 及 4 个回归测试；协议 wire/Schema/默认配置未改。 |
| 字节码 | 抽查 `UniLoginServer.class` 头：major **61**（Java 17）；全部类由 `options.release=17` 编译 |
| JAR 形状 | `fabric.mod.json`（id `unilogin`、version `1.0.0`、`environment "*"`、depends fabricloader/minecraft ~1.20.1/java>=17/fabric-api、main+client entrypoints、2 个 mixin 配置 + `UniLogin-1.0.0-1.20.1-Fabric-refmap.json`）；**全部内嵌运行库 flat 在主 jar 根**（`org/sqlite/JDBC.class` + `org/sqlite/native/{Linux,Linux-Android,Linux-Musl,Windows}/x86_64/*`、`at/favre/lib/crypto/bcrypt/*`、`at/favre/lib/bytes/*`、`com/zaxxer/hikari/*`、`org/h2/*`、`com/mysql/cj/*`、`org/mariadb/*`、`org/postgresql/*`）；`META-INF/jars/` 为空、`fabric.mod.json` `jars: []`（Fabric 嵌套 jar 在 mod 自建工作线程上出现 NoClassDefFoundError，E2E 复测后改为全 flat）；`META-INF/LICENSE-UniLogin`；`assets/unilogin/i18n/{10 locales}.json`、`assets/unilogin/lang/{10 locales}.json` |
| `Thread.sleep` / `LockSupport.park` 扫描（`src/main/java`） | 0 处（`Database.shutdown()` 使用 `Object.wait`/`notifyAll` 带超时排空；所有超时/宽限/提醒均由服务端 tick 驱动） |
| `git rev-list --count HEAD` / 状态 | 15 个提交（P0 修复 `0b2ae44`，本记录文档提交前）；工作区干净；`LICENSE` 与 main 逐字节一致（复制自 main@406c08b） |
| 依赖许可 | 内嵌第三方库均为公开 Maven Central 构件（sqlite-jdbc Apache-2.0、MySQL Connector/J GPL-2.0-with-classpath-exception、MariaDB LGPL-2.1、PostgreSQL BSD-2-Clause、H2 MPL-2.0/EPL-1.0、HikariCP Apache-2.0、bcrypt/bytes Apache-2.0）；不包含 Mojang 资产、不 shade Fabric API/Minecraft |

> 说明：`clean build` 在 2026-12-23 20:23 首次全绿，随后多次在代码修复后重跑（最近一次 2026-12-24 03:07:41 产出 `09901ad1…`，53 tests）。之后仅有文档提交，不改变代码/产物。若重新构建，产物 sha256 可能因 zip 时间戳不同而不同但功能字节一致。

## 3. 自动化测试覆盖（真实断言）

| 测试类 | 覆盖 |
| --- | --- |
| `core.protocol.ProtocolVectorsTest` (9) | 读取 `docs/contracts/protocol-vectors.json`：**16 条 wire 向量** 逐字节 `appFrameHex`/`wireHex` 双口径编解码往返（含 Challenge 389/390、AuthResult 多组、Kick、Error、ClientHello、ModeSwitch、AuthSubmit 354/355）；AuthSubmit KAT 用测试私钥 + 显式 `OAEPParameterSpec(SHA-256, MGF1-SHA-256)` 解出 `TestUser`/`TestPass_123!@#`；RSA KAT（默认 MGF1-SHA1 必须失败）；AES-GCM KAT + AAD 构造；AAD/密文/tag/IV/RSA 篡改 → `AEADBadTagException`/code 17；未知 discriminator→UNREGISTERED（不违规）、版本不符→VERSION_MISMATCH（不违规）、截断/尾随/错 magic/错 type/坏枚举/超长→VIOLATION；AuthSubmit 帧级畸形（ciphertextLen/rsaLen 不等、尾随）→VIOLATION 且可提取 clear requestId；出站枚举约束（25/26 不允许作为 AuthResult、Kick 非子集、ModeState CHAT+guiOpen 等 → IllegalArgumentException）；RSA 1024-bit 拒绝；294B SPKI 生成 |
| `core.security.SecurityKATTest` (6) | BCrypt-SHA256 KAT：`TestPass_123!@#` → prehash `k9ELbt+…` → 规范存储串 `$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.`（80 字符）验证 OK、cost 自读取；错误/大小写/空/带空格（不 trim）→ MISMATCH；null/旧前缀/坏 cost/非字母表/截断/追加 → CORRUPT（Fail-Closed）；随机盐两次不同；cost 10；75 字符硬白名单；白名单正则校验（默认通过、`.*`/含空格/`|.*`/过长/`[` 拒绝、缺硬字符的收紧正则拒绝）；密码策略顺序（4→5→6→7→8；LOGIN 不调用策略）+ 全部禁用字符样本（空格/引号/反斜杠/斜杠/§/括号/分隔符/非 ASCII/Emoji/零宽/控制符）；边界 6/64/128；弱口令列表/用户名相等；弱口令条目白名单过滤 |
| `core.protocol.NonceLedgerTest` (5) | 一次性消费/重放（REPLAYED，不扰动当前 Challenge）、未知 nonce（INVALID，不消费）、TTL 边界与认证截止（EXPIRED）、轮换使旧 nonce 立即过期、清除、账本上限 64 |
| `core.config.ConfigAndUtilTest` (8) | 全部 RUNTIME §1.4 默认值逐项断言（协议/线程/密码/hash/auth/lan/premium/registration/bans/session/proxy/protection/ui/commands/audit/storage）；缺失文件生成默认 config 且可重读；JSON 语法错/版本错 → 默认或保留旧值；非法/越界回退默认并只记录键名；min>max 成对回退 6/64；`.*` 白名单被拒；弱口令过滤；reload：合法键生效、非法键保留旧值、`storage.*` 不生效且 `restartRequired` 仅列键名（含 `storage.jdbc.password` 键名，不含值）；别名冲突/保留字/重复 → 全部禁用；IP 归一化（IPv4/IPv6 压缩/v4-mapped/非法/zone id 拒绝）；CIDR 匹配；`ipWhitelist`/`preAuthWhitelist` 清洗 |
| `api.ApiSignatureTest` (4) | API.md 1.0.0 公共签名反射断言：`UniLoginAPI` 12 个 public static 方法名/返回类型/参数类型逐一匹配、无敏感/写方法；枚举常量集合与 `AuthMethod` 协议值/`AuthFailureReason.fromProtocolCode`；事件类 final、getter 齐全、无敏感 getter/非预期 setter、取消不可撤销、toString 不含敏感词；`UniLoginEventListener` 单抽象方法；SPI 方法签名与 `PremiumStatus` 语义；公共签名不出现 Minecraft/Fabric/Forge/内部类型 |
| `core.db.DatabaseTest` (10) | SQLite：建表四表+meta+schema_version=1+WAL 校验；注册（OFFLINE/UNKNOWN/PREMIUM 自动建号）、唯一冲突（大小写变体 ALREADY_REGISTERED）、密码登录事务（last_login/清失败计数/会话签发/epoch）、旧哈希并发失效（HASH_CHANGED）、登出清 session/epoch、重开库持久化；失败计数：账号 3 次封禁 / IP 5 次（同事务）/ 成功只清账号不清 IP / IP 阈值/`ERR_NOT_REGISTERED` 仅 IP / unban 清零与删 IP 行幂等 / IP 维度关闭不写表；单 IP 注册上限（白名单/ADMIN/PREMIUM 自动建号/未确认 IP 豁免）；CHECK 约束（OFFLINE+uuid、UNKNOWN 无 hash 被拒且不落半成品）；`pending_restore` 权威不覆盖、注册回填 account_id、乐观删除、unregister 保留、三列同 NULL 性 CHECK、SQLite `synchronous=FULL` 写入路径；bindUuid 冲突分支、重命名、改名冲突、改密（自助/管理员清零）、竞态；8 线程并发注册仅 1 成功、8×5 并发失败计数精确=40；purge（不活跃/在线/生效封禁/快照同事务/幂等）；未纳管库/过新 schema/缺表/关库 → Fail-Closed 且不改库；H2 嵌入式后端注册/登录/pending/清理冒烟；`nextFailure` 纯函数窗口/封禁/过期 |
| `core.I18nAuditApiTest` (7) | 解析 `I18N_KEYS.md` 目录：10 语种 key 集合=162、占位符集合逐键=en_us、按钮语法只在 chat 且命令安全、无控制字符、GUI 键无 `[[`；10 语种 `title` 纯文本投影 ≤128B；回退链/自定义覆写按 key 合并/坏 JSON 忽略/非法值忽略/`useClientLocale=false`/reload 生效/`{prefix}` 自动填充/未知占位符保留/插入值不递归替换；`&` 颜色剥离、`toLegacy`、`expandButtons` 1.6.4 退化、`welcomeFor` 投影、未知 key 不裸露；AuditLog：13 固定字段齐全（含 null）、时间 ISO、`password` detail 键被丢弃、不泄密；SIZE 轮转（1MiB，2000 条 → 备份存在且 ≤maxBackupFiles、总行数不丢）、disabled 不写；**事件枚举严格化**：`ALLOWED_EVENTS` = RUNTIME §8 的 11 个事件、`LOGIN`/`HASH_UPGRADE`/`IDLE_TIMEOUT` 被拒绝并报告、仅枚举事件落盘；API：未初始化异常、NPE、`isRegisteredAsync` 失败 future、后端查询、事件顺序/异常隔离/去重/不可撤销取消、SPI 注册校验/替换/注销、`PremiumStatus` 语义 |
| `core.client.ClientResetPolicyTest` (4) | P0 真客户端回归：`shouldResetOnJoin` 真值表（clean 才 reset；helloSent/hasKey/authenticated 不清）；FIFO 主线程队列模型重现旧 bug 顺序（Challenge 任务先入队、JOIN 的 reset 后入队 → key/helloSent 被清）与新顺序（INIT reset 先入队 + JOIN 防御式检查 → 已接受 Challenge 与 ClientHello 状态保留）；`decideChallenge`：初始 ACCEPT、authenticated 下新 Challenge = ACCEPT_REAUTH（`/logout` REAUTH）、kickPending/incompatible = IGNORE |

未做的自动化：真实网络 socket 级集成测试（由 scout-modern 的 raw 客户端 E2E 承担，见 §4）；真实 Fabric 客户端 GUI 自动化由 client-e2e 的 Loom `runClient` + 真实 Screen/控件 harness 承担（§4.4；不在 JUnit 内）。

## 4. 真实 Dedicated Server + raw 协议客户端 E2E（scout-modern 执行）

证据目录：`D:\Project\UniLogin-scratch\cross-e2e\logs\runs\`（外部临时材料，不入库）。

| 时间（run） | 环境 | 结果 |
| --- | --- | --- |
| 2026-12-23 20:18:21 `fabric-20261223-201821` | Fabric dedicated server（loader 0.16.14 + Fabric API 0.92.13+1.20.1，Java 17）+ raw 1.20.1 客户端；jar 为 `e461932`（21,199,089B，20:16:23） | **失败**：服务端成功加载 `unilogin 1.0.0`、两个 mixin 配置应用、`hooks registered`；但 `storage initialization failed (Fail-Closed): storage init failed: SQLException` → 玩家被 `unilogin.kick.storageUnavailable` 拒绝，未收到 Challenge。日志：`...\fabric-20261223-201821\server-latest.log` L73-74、L100。根因：sqlite-jdbc 仅在 `META-INF/jars` 嵌套包内，Fabric Knot/`DriverManager` 未能发现 JDBC 驱动（`org.sqlite.JDBC`），`Database.initSqlite()` 抛受控 SQLException → 按设计 Fail-Closed。 |
| 修复 `0b3fde6`（20:23:25，21,241,862B） | `./gradlew clean build` 成功；44 tests | sqlite-jdbc 全部类/native/服务文件 flat 进主 jar 根；`Class.forName("org.sqlite.JDBC")` 显式注册；启动失败打印脱敏 cause 链。 |
| 2026-12-23 20:28:52 `fabric-20261223-202852` | 同环境，jar `0b3fde6` | **部分通过、最终失败**：`[UniLogin] storage=SQLITE (ready)`；`Challenge→ClientHello→ModeState→OpenGui→ModeSwitch(CHAT)→ModeState(CHAT)` 及未注册账号 `LOGIN→S2C_AUTH_RESULT(action=1, code=2, remainingAttempts=3)` 逐字节 PASS（wireHex 与向量前缀一致、requestId 回显正确）。A 的 `REGISTER` 收到 `AUTH_RESULT(action=2, code=28, retryAfterMs=1000)`；服务端 `[UniLogin-Auth-5/ERROR] stage2 error ...: NoClassDefFoundError`（`...\fabric-20261223-202852\server-stdout.log`）。根因：`at.favre.lib:bcrypt`/`bytes` 仅位于 `META-INF/jars` 嵌套 jar，认证工作线程 stage2 首次使用 BCrypt 时无法加载（NoClassDefFoundError）→ 按 Fail-Closed 返回 28。随后 B/C 连接因账号未创建而得到 `ERR_NOT_REGISTERED(2)`。 |
| 修复 `0aae38c`（20:34:08，21,736,201B，sha256 `17f0134d…20dd`） | `./gradlew clean build` 成功；44 tests | **全部**内嵌库 flat 进主 jar 根（bcrypt/bytes/HikariCP/h2/mysql/mariadb/postgresql/sqlite-jdbc+native），`META-INF/jars` 为空、`fabric.mod.json` `jars=[]`；JDBC 驱动全部显式注册；stage1/stage2/prepare 异常日志补充缺失类名与 message。 |
| 复测 `fabric-20261223-203537`（20:36:40–20:36:53） | 同环境（Fabric dedicated server + raw 1.20.1 客户端），jar `0aae38c` | **PASS — 23 steps / 0 failed**（`...\fabric-20261223-203537\results\fabric-e2e-2026-12-23T12-36-40-223Z.json`；`client-stdout.log` `=== RESULT label=fabric-e2e PASS steps=23 failed=0`）。服务端：`storage=SQLITE (ready)`；`[UniLogin] E2EY04A4DB authenticated (action=2, method=PASSWORD)`（REGISTER 自动登录）、`(action=1, method=PASSWORD)`（B 新连接 LOGIN）、`(action=1, method=PASSWORD)`（C 错密码后正确登录）。详见 §4.1。 |
| 审计枚举修复后复测 `fabric-20261223-220026`（命令路径，21:57–22:01）与 `fabric-20261223-220201`（协议场景，22:02–22:03） | 同环境；jar **`186e9ee1…`**（21,736,358B，21:57:48，`ade8d22`） | 命令路径 **PASS 26/26（checks=26 failed=0）**；协议场景 **PASS 23/23**。详见 §4.3 与 §4.1 补记。 |
| **P0 修复后** `fabric-20261224-030854`（raw full）与 `fabric-20261224-030937`（command main） | 同环境；jar **`09901ad1…`**（21,742,147B，2026-12-24 03:07:41，`0b2ae44`） | raw full **PASS 23/23 steps / 0 failed**；command main **PASS 26/26 checks / 0 failed**（无 hello 路径 S2C 仅 Challenge×6，无 MODE_STATE/OPEN_GUI；audit 6 行无 LOGIN）。详见 §4.4。 |
| **P0 修复后** 真实 Minecraft 1.20.1 Fabric 客户端 GUI（client-e2e task-20）`fix1` / `fix-small1` | 真实 Loom `runClient`（Fabric Loader 0.16.14 + Fabric API 0.92.13+1.20.1，JDK17）+ Fabric 服务端（25765）；jar **`09901ad1…`** | `fix1`：**40/40 checks PASS / 0 fail**（1280x720@2，含 `/logout` REAUTH GUI 重开+重登、13 张真实截图）；`fix-small1`：**3/3 PASS**（854x480@2=427x240，inside=6 outside=0）。详见 §4.4。 |

### 4.1 复测结果（PASS）

- **状态：通过**。`fabric-20261223-203537`：Fabric dedicated server（loader 0.16.14 + Fabric API 0.92.13+1.20.1，Java 17，jar `0aae38c` 21,736,201B）+ raw 1.20.1 客户端（无客户端 Mod），**23 步全部 PASS，0 failed**。
- 证据：`D:\Project\UniLogin-scratch\cross-e2e\logs\runs\fabric-20261223-203537\`：
  - `results/fabric-e2e-2026-12-23T12-36-40-223Z.json`（`pass: true`，23 steps，`failedSteps: []`）
  - `client-stdout.log`：末行 `=== RESULT label=fabric-e2e PASS steps=23 failed=0`
  - `server-stdout.log`：`[UniLogin] Fabric 1.20.1 initialized ... storage=SQLITE (ready)`；三次 `[UniLogin] … authenticated (action=2, method=PASSWORD)` / `(action=1, method=PASSWORD)` / `(action=1, method=PASSWORD)`；`stopped; sessions cleared=0` 正常停服。
- 通过的具体步骤（全部 23 项）：
  1. `S2C_AUTH_CHALLENGE(0x01) received & validated`（wireLen 370，appFrameLen 369，pubLen 294，ttl=30s，authTimeout=60s，remaining=3，min=6，max=64，defaultUiMode=1，regex=默认白名单，title=`UniLogin`，welcome 空）；
  2. `Challenge wire prefix matches vector s2c_auth_challenge prefix`（`wire[0..8) = 01554c474e000101`）；
  3. `C2S_CLIENT_HELLO(0x11) wire prefix`（wireLen 21，`11554c474e000111…`）；
  4. `S2C_MODE_STATE(0x02) after ClientHello`（mode=GUI，guiOpen=1）与 `S2C_OPEN_GUI(0x03)`（form=2 REGISTER，60s）；
  5. `C2S_MODE_SWITCH(0x12 CHAT)`（`12554c474e00011202`，wireLen 9）→ `MODE_STATE(CHAT)`（13B，mode=2，guiOpen=0，reason=2）；
  6. `A: LOGIN unknown account => ERR_NOT_REGISTERED(2)`：`AUTH_RESULT action=1, requestId 回显, remainingAttempts=3, retry=0`；
  7. `ROT: new S2C_AUTH_CHALLENGE with fresh nonce`（旧 nonce → 新 nonce，wireLen 370）；
  8. `A: REGISTER => OK authenticated`：`action=2, code=0, remainingAttempts=0xFF, authMethod=1`（默认 `autoLoginOnRegister=true`）；
  9. B 新连接：Challenge→Hello(CHAT)→ModeState(CHAT) → `B: LOGIN registered account => OK (authMethod=PASSWORD)`（`action=1, code=0, authMethod=1`）；
  10. C 新连接：`C: wrong password => ERR_INVALID_PASSWORD(1)`（`action=1, code=1, remainingAttempts=2, retryAfterMs=96`）→ `remainingAttempts decreased` → `ROT` 新 Challenge → `C: correct password after 1 failure => OK`（`action=1, code=0, authMethod=1`）。
- 该 run 覆盖：真实 Fabric 专用服务端加载 Universal Jar（mixin 应用成功、无客户端类加载异常）、显式 discriminator raw CustomPayload 双向收发、Challenge 字段与公钥解析、ClientHello、ModeState/OpenGui、ModeSwitch(CHAT)、未注册 LOGIN、REGISTER 自动登录、新连接密码登录、错密码失败计数/remainingAttempts 递减/新 Challenge 轮换/正确密码成功。**未覆盖**：ip_session、封禁阈值、premium/TrueUUID、管理员命令、GUI 客户端、跨加载器互连、超时/无客户端宽限等（见 §6）。
- **新 jar 复测（审计枚举修复后）**：`fabric-20261223-220201`（jar `186e9ee1…`，21,736,358B，21:57:48）以同一协议场景复跑：`=== RESULT label=fabric-e2e PASS steps=23 failed=0`；服务端 `storage=SQLITE (ready)`、正常启停；审计 1 行 `REGISTER | self | SUCCESS`（无 `LOGIN`）。证据：`...\fabric-20261223-220201\`（`summary.json` `storageFailClosed=False`、`clientClassLoadError=False`、`uncaughtException=False`、`uniLoginLogLines` 10 行）。
- 跨加载器（与 1.20.1-Forge / 1.20.1-NeoForge 互连，CONTRACT §3.4）：**本分支未独立实测**；协议字节一致性由 16 条向量保证，Fabric 侧收发使用原始 `unilogin:auth` CustomPayload（无 FML 握手依赖），可被 Forge/NeoForge 的 raw fallback 收发。互通结论以 lead/scout 的跨加载器实测记录为准，本文件不宣称已互通。

### 4.2 跨加载器互操作分析（源码/协议级证据；**非**实机端到端）

> 结论：Fabric 客户端/服务端使用的线上字节与 raw 客户端完全一致，收发路径不依赖 Forge FML 通道握手；**真实 Fabric 客户端 ↔ Fabric 服务端**已由 §4.4 实测（fix1 40/40、fix-small1 3/3），但**跨加载器真实客户端**（Fabric 客户端 ↔ Forge/NeoForge 服务端）与 Forge/NeoForge 客户端 GUI 仍未实测，仍以 lead/scout 的实测记录为准，本节只做代码路径层面的确认，不宣称“跨加载器已互通验收”。

1. **Fabric 客户端发出 C2S（与 Forge/NeoForge 服务端）**：`ClientAuthState.submit()` 调 `ProtocolCrypto.createAuthSubmit(...)` → `WireCodec.encodeWire(...)`（`[discriminator=messageType] || appFrame`）→ `PacketByteBufs.create(); buf.writeBytes(wire)` → `ClientPlayNetworking.send(Identifier("unilogin","auth"), buf)`。Fabric API 0.92.13 源码 `ClientNetworkingImpl.createC2SPacket(Identifier, PacketByteBuf)` 为 `return new CustomPayloadC2SPacket(channelName, buf)`（`...fabric-src\fabric-networking-api-v1\...\impl\networking\client\ClientNetworkingImpl.java` L61）——buf 原样作为 vanilla `ServerboundCustomPayloadPacket` 的 data，无隐式前缀。该字节与 scout raw 客户端发出的 `0x11||appFrame`/`0x13||appFrame` 相同（raw 客户端已由 scout 验证可与 Forge/NeoForge 服务端握手/登录；且本分支 E2E 已验证 Fabric 服务端能解析同一 raw 字节）。
2. **Fabric 客户端接收 S2C（来自 Forge/NeoForge 服务端）**：`UniLoginFabricClient` 用 `ClientPlayNetworking.registerGlobalReceiver(Identifier("unilogin","auth"), ...)` 注册；Fabric API 的 `ClientPlayNetworkHandlerMixin.handleCustomPayload(CustomPayloadS2CPacket)` 对任意到达的该通道原始自定义载荷调用 `addon.handle(packet)`（源码 L58-62），不依赖 Forge 通道注册握手。我们的 handler 复制 `buf` 字节后 `client.execute(() -> ClientAuthState.handleWire(data))`，`WireCodec.decodeWire` 期望 `discriminator||appFrame`——与 Forge `Network.sendToPlayer()` 的回退格式 `buf.writeByte(type); buf.writeBytes(appFrame); new ClientboundCustomPayloadPacket(CHANNEL_ID, buf)`（`1.20.1-Forge` worktree `...forge\Network.java` L126-147）与 NeoForge `NetworkHandler` 的回退（`...protocol\NetworkHandler.java` L75-90）逐字节一致；其 SimpleChannel 正常路径由 `IndexedMessageCodec` 自动写 1 字节 index=messageType，等价于同一 wire。
3. **Forge/NeoForge 侧现状**（只读查看，不在本分支修改）：`1.20.1-Forge@4c19378` 与 `1.20.1-NeoForge@5be261f` 均采用 per-message index=messageType、`v -> true` 版本谓词、encoder 只写 appFrame、S2C 在 SimpleChannel 不可用/异常时回退 raw `ClientboundCustomPayloadPacket`。scout 早前报告 raw 客户端可与 Forge 47.4.32 / NeoForge 47.1.106 服务端握手登录；但截至本记录时这两个 worktree 的最新 E2E run（`forge-20261223-204008`、`neoforge-20261223-204209` 等）仍由各自负责人调试（此前 `forge-20261223-203054` 为超时未收到 Challenge），**跨加载器端到端 PASS 证据尚未闭环**，应以 lead 汇总的最终三加载器 E2E 记录为准。
4. **未验证**：真实 Minecraft 客户端（安装本 Mod 的 Fabric 客户端）连接 Forge/NeoForge 服务端；Forge/NeoForge 服务端向 Fabric 客户端发送 Challenge 的实机抓包（其 S2C 是否走 SimpleChannel 或 raw 回退取决于 `isRemotePresent`，两条路径的 wire 字节相同）；客户端 GUI 实机表现。

### 4.3 无客户端 / 纯原版聊天命令路径 E2E（task-13，scout-modern）

- **状态：通过（26/26 steps）**，run `fabric-20261223-213715`，jar 为 20:34:08 产物（21,736,201B，sha256 `17f0134d…`，运行代码同 `0aae38c`/`b1d1b7e`）；raw 1.20.1 客户端 **不发 ClientHello**（模拟无 Mod 的纯原版玩家）。证据：`D:\Project\UniLogin-scratch\cross-e2e\logs\runs\fabric-20261223-213715\`（client/server 日志、DB 快照、`REPORT.md` §10）。
- 通过项：宽限后收到 1 条 `/register` 聊天指引（1s 内 one-shot、不刷屏）；未认证 `/logout`、`/changepassword`、`/unregister`、`/unilogin info` 全部被拦截为 `"You cannot use this command before logging in."`；`/register` 两次不一致 → `"The two passwords do not match."`，随后正确 `/register` 成功并自动登录；`/logout` 成功并重锁；错误 `/login` 被拒、正确 `/login` 成功；`/changepassword` 成功、旧密码立即失效、新密码可登录；`/unregister` 默认禁用被拒且账号保留；已认证重复 `/login` → `"You are already logged in."`，已认证 `/register` → 同；`/unilogin help` 正常；非 OP `/unilogin info` → 无权限；系统反馈无未替换占位符；快速连续命令无异常。
- 该 run 的审计（9 行）：`REGISTER`(self)、`LOGOUT`(COMMAND_LOGOUT)×3、`PASSWORD_CHANGE`(self)、`ADMIN_CMD`(info, DENIED, NO_PERMISSION) 符合 RUNTIME §8；**另多出 3 条 `LOGIN`(action=password) 事件**——`LOGIN` 不在 RUNTIME §8 的事件枚举表内。已按 lead 裁定修复（`ade8d22`）：移除 `LOGIN` 写入，同时移除同样不在枚举内的 `HASH_UPGRADE`、`IDLE_TIMEOUT` 写入；`AuditLog` 增加事件枚举白名单校验（枚举外事件丢弃并报告），新增回归测试。新 jar：21,736,358B，21:57:48，sha256 `186e9ee1…f67f`。
- **修复后复测（PASS）**：`fabric-20261223-220026`（jar `186e9ee1…`，21:57:48，`candidates\fabric-220026.jar`）命令路径场景 **`=== RESULT label=fabric-e2e scenario=main PASS checks=26 failed=0`**；`summary.json`：`serverReady=True`、`storageFailClosed=False`、`clientClassLoadError=False`、`uncaughtException=False`、`linkOrClassErrors=[]`。`unilogin-audit.log` 现为 **6 行**：`REGISTER|self|SUCCESS`、`LOGOUT|COMMAND_LOGOUT|SUCCESS`×3、`PASSWORD_CHANGE|self|SUCCESS`、`ADMIN_CMD|info|DENIED|NO_PERMISSION`；**不再出现 `LOGIN`（也无 HASH_UPGRADE/IDLE_TIMEOUT）**。证据：`D:\Project\UniLogin-scratch\cross-e2e\logs\runs\fabric-20261223-220026\`（`client-stdout.log`、`summary.json`、`unilogin-audit.log`）。
- 该 run 未覆盖：KICK(25) 真踢出（错密码计数仅到 2 次即用正确密码）、超时踢出（KICK 26）、封禁阈值 23/24、IP 会话、`/unilogin` 其他管理员子命令、`/unregister` 启用后的自助注销、`/login gui` 无客户端提示（部分覆盖）、聊天签名实机验证（无客户端 Mod）。密码字面量在 audit、服务端、客户端日志中 **0 命中**。

### 4.4 真实 Minecraft 1.20.1 Fabric 客户端 GUI E2E 与 P0 缺陷修复（task-19 / task-20，client-e2e）

- **旧候选缺陷（P0，已修复）**：旧候选 `186e9ee1…`（HEAD `90b0053`）+ 真实 Fabric 1.20.1 开发客户端（Loom `runClient`，Fabric Loader 0.16.14 / Fabric API 0.92.13+1.20.1，JDK17）+ Fabric 服务端：客户端能进世界（`Loaded 2 advancements`）、服务端 `joined the game`，但客户端 `helloSent=false, mode=0, authenticated=false`，从未出现 `LoginScreen`，60s 后服务端按 `unilogin.kick.timeout` 踢出；同一服务端二进制 raw 客户端 23/23 PASS。
- **根因（client-e2e 最小 instrumentation 实测，非猜测）**：`D:\Project\UniLogin-scratch\client-e2e\logs\diag1-runclient.log` 证明：Challenge 370B 到达 Netty → `receiver` 进入 → `handleWire` 解码为 Challenge → `onChallenge accepted` → `sendClientHello`/ClientHello 21B 已发；但 `ClientPlayConnectionEvents.JOIN` 触发的 `client.execute(reset)` 入队排在更早的 Netty `client.execute(handleWire)` 之后，reset 清掉刚接受的 Challenge（`helloSent=true→false, rsaKey/nonce→null`），随后到达的 `OPEN_GUI` 因 `!helloSent` 被忽略。**非服务端/协议/receiver/decode 问题**。
- **修复（`0b2ae44`，jar `09901ad1…`，53 tests）**：
  1. reset 移至 `ClientPlayConnectionEvents.INIT`（play handler 构造时由 Netty 入队，早于任何 play 包任务）；`JOIN` 改为防御性 `onConnectionJoin()`（仅当 `!authenticated && !helloSent && rsaKey==null` 才 reset，已在主线程时同步）；`DISCONNECT` 保留；`core.client.ClientResetPolicy` 抽出纯策略 + `ClientResetPolicyTest` 4 项（含旧 bug 顺序的 FIFO 队列模型）。
  2. `/logout` REAUTH（PROTOCOL §6.8）：服务端 `relockAfterLogout` 对兼容客户端保留 `hello/clientCompatible`，新 Challenge 后按模式发 `MODE_STATE(GUI,1,reason=5 REAUTH,remaining)` → `OPEN_GUI(form, remaining, reason=3 REAUTH)`（CHAT 模式发聊天指引）；客户端 `onChallenge` 对已认证连接的新 Challenge 走 `ACCEPT_REAUTH`（清 `authenticated/pending/error/notice`、`form=LOGIN`，保持 `helloSent=true` 不重发 ClientHello）；`/login gui` 在重锁后仍可用（`guiReopenCooldownMs=1000`）。
  3. `LoginScreen` 自适应布局：逻辑高度 ≥300 保留原布局；240–299 紧凑居中（标题 y=9…countdown y=213，全部控件在 240 内）；<240 等比压缩；宽度 `min(220, width-24)`。覆盖 854x480@2 → 427x240。
  4. `ProtectionManager.refreshAnchor` 在 `onPrepared`（join 完成、发 Challenge 前）重新采集玩家位置为锚点（Fabric JOIN 早于 vanilla 定位完成）；`s.anchored=false` 的临时解除不涉及（task-18 WIP 未合并）。
  5. 诊断日志全部降为 DEBUG（`-Dfabric.log.level=debug` 可见）；客户端 `sendWire` 失败改为 WARN 不静默。
- **真实客户端修复后复测（PASS）**：
  - `fix1`（`client-e2e\logs\fix1-harness.log`）：`SCENARIO_RESULT scenario=full tag=fix1 checksPass=40 checksFail=0 failures=[]`，窗口 1280x720@2（逻辑 640x360 guiScale=2），13 张真实 framebuffer 截图（`client-e2e\screenshots\fabric-p0-09901ad1\fix1-01…13-*.png`）。覆盖并通过：初始 GUI（form=2 REGISTER）→ Esc 被消费且不关 → 密码掩码/Show-Hide 明文切换 → mismatch 本地红字+字段清空（未发请求）→ 短密码(5) 本地错误 → Switch to chat（GUI 关、mode=2、lastUiMode=CHAT、聊天指引）→ 未登录移动 dist=0.00 → `/login gui` 重开 GUI（reason=1, form=2）→ 输入并点 Register → 服务端 `[UniLogin] Player451 authenticated (action=2, method=PASSWORD)`、authenticated=true、GUI 关闭 → 认证后移动 dist=10.79 格 → audit `REGISTER self`、DB 1 账号 → `/logout` 后 **REAUTH**：新 Challenge + `MODE_STATE(GUI,1,5)` + `OPEN_GUI(form=1,3)` 于 4 ticks 内重开 GUI、`logout_client_authenticated_reset`(authenticated=false) → 错密码内联错误 + `remainingAttempts=2` + 字段清空 → 正确重登 → authenticated=true、GUI 关闭（截图 11-13）。
  - `fix-small1`（`client-e2e\logs\fix-small1-harness.log`）：854x480@2（逻辑 427x240）真实客户端，`SCENARIO_RESULT scenario=small tag=fix-small1 checksPass=3 checksFail=0`；`small_layout window=854x480 logical=427x240 inside=6 outside=0`、`small_all_visible_controls_inside_logical_screen` PASS；截图 `screenshots\fabric-p0-09901ad1\fix-small1-01-small-854x480-gui.png`。对照旧代码 `small1` 为 2/3（`Disconnect@y=242..262` 出屏）→ 修复有效。
  - 根因对照（不当作产品通过）：`diag1-runclient.log`（旧候选诊断）；`hypo1`（仅 scratch 快照同步 reset）29/30，唯一失败正是 `/logout` REAUTH（已在产品 `0b2ae44` 修复）；`small1`（旧代码小窗）。
- **新 jar raw/command 回归（scout-modern，PASS）**：`fabric-20261224-030854` raw full **23/23 steps, failed=0**（Challenge→Hello→MODE_STATE(GUI)+OPEN_GUI→MODE_SWITCH→MODE_STATE(CHAT)→LOGIN 未注册 AR(2)+ROT→REGISTER OK→B LOGIN OK→C 错密码 AR(1)+ROT→正确 OK；`clientClassLoadError=False`；audit 1 行 `REGISTER self`）；`fabric-20261224-030937` command main **26/26 checks, failed=0**（无 hello：宽限后 1 条 `/register` 指引；S2C 仅 `0x01` Challenge×6，无 `0x02/0x03`；audit 6 行 13 键：REGISTER/LOGOUT×3/PASSWORD_CHANGE/ADMIN_CMD，无 LOGIN）。证据：`cross-e2e\logs\runs\fabric-20261224-030854\`、`...\fabric-20261224-030937\`；`downloads\candidates\fabric-030838.jar`（= `09901ad1…`）。
- **本轮未覆盖**：CHAT 模式下的 `/logout` REAUTH（仅测 GUI 模式 `/logout`）；跨加载器真实客户端（Fabric 客户端→Forge/NeoForge 服务端）；Forge/NeoForge 客户端 GUI；真实物理键鼠（harness 通过真实 Screen 回调/控件点击 + 真实 framebuffer）；`/login gui` 聊天点击事件实机点击；`/unilogin` 管理员命令在真客户端的 GUI；多玩家并发。

## 5. 已实现功能（与 task-9 / 契约对照）

- **协议**：`unilogin:auth` 原始 CustomPayload；`wire = discriminator(messageType) || appFrame`；9 条消息编解码；`WireCodec` 单点实现字节布局；向量 KAT 全过。状态机：JOIN→UNAUTHENTICATED→AUTHENTICATING→AUTHENTICATED/EXEMPT/CLOSED；Challenge/ClientHello/ModeSwitch/OpenGui/AuthResult/Kick/Error；RSA-2048 OAEP-SHA-256/MGF1-SHA-256 + AES-128-GCM + AAD；每连接 episode 临时 RSA；nonce ledger 一次性原子消费、重放/过期/未知分类、TTL 30s 轮换、失败/错误后 ROT、冷却 750ms、在途 1、单连接失败 3 次 Kick(25)、超时 KICK(26)、宽限 40 ticks、聊天提醒 10s（0=仅禁重复提醒，首次指引仍发）、`/login gui` 冷却 1000ms、协议版本不兼容 ERROR(30)+聊天降级、违规 8 次 KICK(31)、未注册 discriminator 静默丢弃。
- **密码/账号**：白名单 75 硬安全集 ∩ 可收紧 regex；长度 6–64（上限可配 128）；不 trim；LOGIN 只验哈希（空→INVALID_PASSWORD 计失败），REGISTER 4→5→6→7→8；BCrypt-SHA256 KAT、自动升级（cost 读存储串）、并发改密复核；注册/登录/改密/登出/注销；单 IP 注册上限+CIDR 白名单（仅可确认直连 IP）；账号失败计数/临时封禁 5/10min/15min（默认开）、IP 维度 10/10min/15min（默认关）、unban；IP 会话默认关（OFFLINE+PASSWORD+同 IP+可确认才签发/续期/吊销）；premium：PREMIUM_AUTO_PASS/PREMIUM_OPTIONAL/REQUIRE_ALL、自动建号、改名、DENY_CONFLICT/REQUIRE_MIGRATION、binduuid/migrate、UNKNOWN 永不自动免密；TrueUUID 反射 + PremiumVerifier SPI（只信 `isPremium()`，离线 UUID 不采信）；online-mode 默认休眠、LAN 默认不认证（房主按首个加入者近似豁免）。
- **存储**：SQLite（默认，WAL 校验+synchronous NORMAL/busy_timeout/写串行单线程队列/有界 offer 超时/停服排空/`wal_checkpoint(TRUNCATE)`）、H2 嵌入式、MySQL/MariaDB/PostgreSQL（HikariCP 代码路径）；四表 DDL/索引/CHECK；schema_version 幂等初始化/过新/未纳管/缺表 Fail-Closed；pending_restore 插入不覆盖、FULL 同步事务、乐观删除、backfill；purge 分批同事务删快照；过期 ip_bans 清理；Fail-Closed 到 `ERR_STORAGE_UNAVAILABLE`。
- **命令**：`/login [gui]`、`/register`、`/logout`、`/changepassword`、`/unregister`（默认关）；管理员 `/unilogin register|unregister|changepassword|forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`；别名 `l/reg/cp/ul` 及冲突处理；未认证命令白名单（仅 login/register/unilogin gui + preAuthWhitelist）；控制台直通；OP≥`adminOpLevel`(4)；`purge` 二次确认；reload 原子应用/storage restartRequired 键名；别名 reload 重建（best-effort）。
- **保护（未登录）**：网络包 Mixin（移动/动作/交互/容器点击/创造背包/选取/切槽/按钮/合成/告示牌/信标/铁砧/交易/客户端命令/状态/载具/输入/命令执行/补全/客户端设置）；Fabric 交互事件兜底；tick 拉回锚点+清零速度/fall/火/氧气/饥饿/饱和/关闭非默认容器/下坐骑/清攻击者；`ServerLivingEntityEvents.ALLOW_DAMAGE` 全伤害免疫；聊天只取消不改签名（`ServerMessageEvents.ALLOW_CHAT_MESSAGE`；提示系统消息），漏 `/` 提示不回显；Tab 补全返回空；未认证命令白名单；`PlayerManagerMixin` 反顶号（同名/同 UUID 拒绝新连接，不踢旧）；FakePlayer/非真实连接不进入 sessions（仅真实 `ServerPlayerEntity` JOIN 才锁定；假人凭无网络连接不作为玩家会话）。
- **审计/i18n**：`logs/unilogin-audit.log` JSONL 13 字段、异步单线程、flush/轮转 DAILY/SIZE/NONE + 备份保留、敏感键丢弃；日志/聊天/命令不回显密码（命令参数从不记录；原生 1.20.1 无 `issued server command` 日志字符串，已查 MC jar 类确认）；10 语种 162 键/占位符一致、`&` 颜色→Component、`[[label|/cmd]]` 可点击（仅 `/login gui`、`/unilogin gui` 及其别名安全白名单）、1.6.4 退化函数；自定义覆写/新增 locale/热重载；`title`/`welcome` 纯文本投影。
- **客户端可选 GUI**：`LoginScreen`（登录/注册/首次设密表单、密码掩码切换、Tab/Enter、内联红字、规则/剩余次数/倒计时、切换聊天、断开、Esc 不可关闭、成功后关闭并清空、**按逻辑高度自适应布局**（≥300 原布局 / 240–299 紧凑 / <240 等比；854x480@2 已验证））；`ClientAuthState`（Challenge 校验、加密 AuthSubmit 每次新 key/IV/requestId、pending/requestId 匹配、ModeState/OpenGui/Kick/Error 处理、15s 等待超时恢复、新 Challenge 替换、**REAUTH：已认证连接收到新 Challenge 进入新 episode 清 pending/error 不重发 hello**）；`UniLoginFabricClient`（**INIT 重置 + JOIN 防御式 `onConnectionJoin` + DISCONNECT 清理**，接收线程复制字节后主线程 decode，失败 WARN 非静默）；**`core.client.ClientResetPolicy`**（纯策略+测试）；`ClientConfig`（只写 `configVersion`/`lastUiMode`/`keybind`）；`MinecraftClientMixin` 弹窗抑制（仅放行登录屏/断开屏/标题屏）；诊断日志 DEBUG。**真实 Fabric 1.20.1 客户端实机验证见 §4.4（fix1 40/40、fix-small1 3/3）。**
- **API**：`io.github.codfish789.unilogin.api` 全部类型/枚举/事件/`UniLoginAPI`/SPI 与 API.md 1.0.0 对齐；只读查询 + 事件 + PreAuth 可取消 + SPI；事件主线程同步派发、异常隔离、去重；`isRegistered` 主线程检测；`isRegisteredAsync` 认证池执行。

## 6. 未验证项、已知限制与契约缺口（如实声明）

1. **E2E 已通过（最新候选 `09901ad1…` / `0b2ae44`）**：真实 Minecraft 1.20.1 Fabric 客户端 GUI `fix1` **40/40 PASS**、854x480@2 布局 `fix-small1` **3/3 PASS**（§4.4）；raw full `fabric-20261224-030854` **23/23 PASS**；无客户端命令路径 `fabric-20261224-030937` **26/26 PASS**（audit 6 行无 LOGIN）。旧候选 `186e9ee1…` 的真实客户端 P0 缺陷（JOIN 的异步 reset 排在早到 Challenge 之后，清掉已接受 Challenge/ClientHello；见 §4.4）已由 `0b2ae44` 修复（INIT reset + 防御式 JOIN + `ClientResetPolicy` 回归测试），`fix1`/`fix-small1` 复测通过。历史证据：`fabric-20261223-203537`（23/23）、`fabric-20261223-220201`（23/23）、`fabric-20261223-213715`/`220026`（26/26）、审计枚举修复 `ade8d22`（`186e9ee1…` 上 raw/command PASS）；两次早期失败（SQLite 嵌套驱动→`0b3fde6`、BCrypt 嵌套类→`0aae38c`）已复测通过。仍存在的覆盖边界见 §4.4 末尾与下列各项。
2. **跨加载器端到端（Fabric ↔ Forge/NeoForge）未由本分支实测**：本分支真实客户端仅实测 **Fabric 客户端 ↔ Fabric 服务端**（§4.4 fix1/fix-small1）；Fabric 客户端 ↔ Forge/NeoForge 服务端及反向的真实客户端互连仍由 task-20/lead 组织复测，未在本记录宣称通过。本分支已证明协议向量逐字节一致、raw CustomPayload 收发实现与源码/协议级路径分析（§4.2：Fabric API `ClientNetworkingImpl.createC2SPacket` 原样 `CustomPayloadC2SPacket`、`ClientPlayNetworkHandlerMixin` 接收任意 raw S2C；Forge/NeoForge 侧 raw 回退与 SimpleChannel index 字节等价）。真实客户端跨加载器 PASS 证据以 lead 汇总记录为准。共享数据库跨加载器读写同样未实测（Schema 相同）。
3. **MySQL / MariaDB / PostgreSQL 未实机验证**：HikariCP 连接池与 SQL 为代码路径，仅经编译；无可用数据库实例。H2 仅 JUnit 中经 classpath 实测（注册/登录/pending/清理）；H2 在 Fabric 下经 JiJ 嵌套的加载未实测。`storage.type` 切换与 Fail-Closed 行为未实机验证。
4. **真实 Minecraft 客户端 GUI 已实机验证（Fabric 1.20.1，§4.4），但仍有边界**：真实 Loom `runClient`（Fabric Loader 0.16.14/Fabric API 0.92.13+1.20.1/JDK17）+ Fabric 服务端，`fix1` 40/40、`fix-small1` 3/3（真实 framebuffer 截图 13+1 张）；涵盖 GUI 弹出/表单/Esc/掩码/mismatch/short 本地校验/切聊天/`/login gui`/注册自动登录/解锁移动/`/logout` REAUTH 重开 GUI/错密码内联/正确重登/854x480 布局。**未验证**：物理键盘鼠标手操（harness 走真实 Screen 控件回调/点击 + 真实渲染截屏）、输入法/缩放其他分辨率、`ClientSettings` 延迟语言刷新、`MinecraftClientMixin` 弹窗抑制与其他模组冲突、`client.json` 读写（代码只写 `configVersion`/`lastUiMode`/`keybind` 白名单 3 键）、聊天点击 `/login gui` 的实机点击、CHAT 模式 `/logout` REAUTH、`/unilogin` 管理员命令在真客户端的 GUI、多玩家并发；Forge/NeoForge 客户端 GUI 与跨加载器真客户端不在本分支验证范围。
5. **`protection.inventoryBackup` 与 `protection.safeSpawn` 未实现运行逻辑**：配置键/默认值（均 false）与 `pending_restore` 表的 DB 原语（含 FULL 写入、不覆盖、乐观删除、backfill、purge）已实现并测试，但“未登录暂存背包/安全出生点/恢复状态机”的运行时流程（序列化背包→写行→清空→传送→认证成功恢复→强存→删行）**尚未接入**；开启这两个开关目前不会产生暂存/恢复效果。`pending_restore` 仅通过数据库测试与命令/purge 覆盖。这是与 SCHEMA §9 / RUNTIME §2.9 的已知实现缺口。
6. **`/unregister` 自助命令**在默认 `commands.unregister.enabled=false` 下被拒；实现路径已写但未 E2E 验证。
7. **权限节点桥**未实现（仅 OP 等级 + 控制台）；`unilogin.admin.*` 节点桥（LuckPerms/FTB Ranks 等）未接入。命令方块来源未显式拒绝（依赖 Brigadier 源权限检查；未实测）。
8. **代理模式** `BUNGEE`/`VELOCITY` 未实现：配置为非 NONE 时记 WARN 并按 NONE 运行（Fail-Closed，不信任转发头）；`trustedProxies` 命中的直连对端按 `ipConfirmed=false` 处理。`X-Forwarded-For` 从不读取。
9. **TrueUUID 实机联调未做**（未安装 TrueUUID 1.3.0 jar）：反射代码路径（`getStatus(player)` / `getStatus(UUID)` + `isPremium()`）未在真实 TrueUUID 环境验证；SPI 注册/信任判定有 JUnit 覆盖。`premium.requireSignedTextures=true` 时因无法验证 Mojang 纹理签名而按 Fail-Closed 禁用启发式（即使 `trustNonOfflineUuidAsPremium=true`）。
10. **在线模式/LAN 实机未验证**：online-mode=true 休眠逻辑按代码实现；集成服务器（`!isRemote()`）LAN 默认关闭认证；`lan.hostBypass` 以“首个进入集成服务器的玩家”近似房主（非真实宿主档案比对）。
11. **主线程阻塞的已知偏差**：部分路径仍在服务端主线程执行短 JDBC 调用（加入阶段 IP 封禁查询、`ERR_NOT_REGISTERED` 的 IP 失败计数、`/unilogin info|unban|binduuid|migrate` 及 reload 的同步读取）；RSA/BCrypt/AuthSubmit 解密与所有认证写事务、purge、forcelogin、admin register/changepassword、pending_restore 写入均已在有界池/写队列异步执行。上述短查询在 SQLite 下为毫秒级，但严格按 RUNTIME §11 属未完全达标项。
12. **i18n 语种完整度**：`en_us` 与 `zh_cn` 逐字取自契约键表；其余 8 语种 162 键齐全、占位符一致，其中约 45 个高频键（聊天指引/踢出/主要 GUI 与错误）已本地化，其余长尾回退为英文文案（仍为同键同占位符，不裸露键名）。非英文长尾的翻译质量未达“全部人工母语化”标准，如实声明。
13. **`/unilogin info` 的 `IP session` 值在英文下由模板 `active until {time}` 二次替换实现**（`strip()`），其他语种占位符文本一致；未逐语种验证该嵌套替换。`banRemaining` 的分钟数同样嵌套替换。
14. **管理员命令审计/失败提示细节**：多数成功/失败路径写 `ADMIN_CMD` 审计；少数前置拒绝（无权限已写 DENIED；参数个数错误仅回复 usage）不写审计；`/unilogin help`/`gui` 不写审计（按契约 gui 除外）。
15. **聊天日志过滤**：未安装 Log4j 过滤器；依据为 1.20.1 原版 `CommandManager`/`ServerPlayNetworkHandler` 字节码中不存在 `issued server command` 字符串、我们的命令处理器从不记录参数、未认证聊天经 `ALLOW_CHAT_MESSAGE` 取消不广播；不排除其他模组自行记录聊天原文的可能（未装其他聊天记录模组测试）。`latest.log` 的 grep 断言未在真实服务端跑（E2E 客户端日志中密码值未记录；服务端日志未包含密码）。
16. **`previous` 的 `5d44cf6` 提交 subject 为 82 字符**（超出 72 上限）：该提交在收到 verifier 提醒前已推送；按 CONTRACT §6.1 不对已推送提交 force push/amend，保留原历史；后续提交均 ≤72 字符。lead 已接受在 VERIFICATION 记录。
17. **`pending_restore` 的 FULL 语义验证**：JUnit 覆盖插入/不覆盖/删除/回填与同步切换不抛错；未做 kill -9/断电级注入测试；`synchronous=FULL` 的临时切换仅代码审查（`PRAGMA synchronous=FULL` → 写 → 恢复配置值）。
18. **保护细节边界**：网络层 Mixin 覆盖主要交互/移动/容器/补全/命令；未拦截的路径（如 `onUpdateCommandBlock`/`onUpdateStructureBlock`/`onQueryBlockNbt`/`onQueryEntityNbt`/`onUpdateJigsaw`/`onJigsawGenerating`/`onBookUpdate`/`onSpectatorTeleport`/`onRecipeBookData`/`onAdvancementTab`/`onHandSwing`）依赖未登录者无权限/无容器/被拉回等手段；未实机逐项验证。实体目标选择仅清 `attacker` + 伤害免疫兜底（未逐一取消 mob target AI）。
19. **`/login gui` 聊天点击**：服务端下发 Component 带 `ClickEvent.RunCommand`（`/login gui`/`/unilogin gui`/别名），1.20.1 原版客户端可点击；未实机点击验证。
20. **`/unilogin reload` 的别名重建** 为 best-effort（反射式修改 Brigadier 根子节点）；可能在某些环境失败并需重启；日志 WARN。

## 7. 复现步骤

```powershell
cd D:\Project\UniLogin-worktrees\1.20.1-Fabric
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build
# 产物
Get-ChildItem build\libs\UniLogin-1.0.0-1.20.1-Fabric.jar
# 测试（53：8 个测试类）
Get-ChildItem build\test-results\test\TEST-*.xml
# 诊断日志为 DEBUG 级：客户端/服务端 JVM 加 -Dfabric.log.level=debug 可看 [UniLogin][diag]/client rx/decode 等（默认 INFO 不刷屏）
# 服务端：Fabric Loader 0.16.14 + Fabric API 0.92.13+1.20.1（Java 17），把 jar 与 fabric-api 放入 mods/；
# 默认生成 config/unilogin/config.json、config/unilogin/unilogin.db、logs/unilogin-audit.log。
```

外部 E2E harness 与运行日志由 scout-modern / client-e2e 维护（`D:\Project\UniLogin-scratch\cross-e2e\`、`D:\Project\UniLogin-scratch\client-e2e\`，不在本分支仓库内；真实客户端证据见 §4.4：`client-e2e\logs\fix1-harness.log`、`fix-small1-harness.log`、`screenshots\fabric-p0-09901ad1\`）。客户端 `runClient` 的 harness 位于 client-e2e scratch 快照（`tools\AutoClient.java` + test-only `fabric.mod.json` 入口），产品分支不含 harness。
