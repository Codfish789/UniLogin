# UniLogin 1.20.1-NeoForge — 验证记录（VERIFICATION）

> 分支：`1.20.1-NeoForge`（orphan，独立历史）  
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0，含勘误 E-001…E-003）  
> 记录时间：2026-12-23 至 2026-12-25（Asia/Shanghai）。§1–§10 为 2026-12-23 基线（jar `565B9100…`，84 tests）；§11 为 2026-12-24 加固增量；§12 为 2026-12-24 第一轮统一 UX 标准移植（`0288377`+`deca4e9`，109 tests，jar `27f57a8a…`）；§13 为 2026-12-25 新标准 retrofit（`218fb37`+`02ab7ed`，115 tests，jar `1531d768…`）；**§14 为 2026-12-25 `/logout` 重锁元数据清除（task-94，对齐 Fabric task-91）与当前最终状态**（`bcaa6f6`，115 tests，jar `5f238b36…`）。本文只记录**实际执行**的命令与结果；未执行项在 §6/§7/§11.4/§12.5/§13.5/§14.4 明确列为未验证或限制，不虚报实机结果。

> **当前最终状态（§14，优先于 §1/§11/§12/§13 的“最终”表述）**：`./gradlew clean build --offline` 17s、**115 tests / 0 failed**；最终 jar `build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar`，**23,960,778 B，SHA-256 `5f238b36387ebeb9c0a7299468112e18787ed8e0840662ed0d7fdc7c7ef90173`**（mtime 2026-12-25 05:14:29）。在 §13（默认 void/actionbar/硬冻结/防 spectate+join 泄漏）基础上，task-94 实现 locked-info 过滤 + `/logout` 主动清除 Team/Scoreboard(sidebar)/BossBar/他人 player-list + auth 后完整 resync；最终 jar 上实测 meta 21/21、ux2 join 32/32、spectate 8/8、hardening 28/28、raw 23/23、command 26/26 全 PASS（§14.2–§14.3）。

## 1. 结论摘要

| 项 | 结果 |
| --- | --- |
| `./gradlew clean build`（JDK 17.0.20.1） | **BUILD SUCCESSFUL in 34s**（最终 clean build 2026-12-23 22:21；含 84 个自动化测试） |
| 冷构建（缓存/产物缺失时） | 实测 **33–57s**（NFRT `createMinecraftArtifacts` 用 JDK 21 javac 重编译 Minecraft 源；见 §2） |
| 自动化测试 | **84 passed / 0 failed / 0 skipped**（9 个测试类） |
| Universal Jar | `build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar` 唯一产物；**23,903,052 B，mtime 2026-12-23 22:21:00，SHA-256 `565B91004B7257A180BA4135075242826EDC1669E3CF480878C589F4A7B40027`**（**最终 `gradlew clean build`（34s，84/84 tests）产物**；含 REGISTER 审计、13 固定键 null 序列化、`AuditLog.ALLOWED_EVENTS` 11 事件白名单；仅 RUNTIME §8 枚举事件可写入） |
| 字节码 | `major version: 61`（Java 17），`javap -verbose io.github.codfish789.unilogin.UniLoginMod` |
| Jar 内容 | 4887 entries；项目类 129；`net/minecraft`、`net/minecraftforge`、`net/neoforged`、`com/mojang`、`it/unimi`、`org/lwjgl`、JNA/slf4j/checkerframework/errorprone 条目 **0**；`org/sqlite/JDBC.class` 保留原包名，native 55 项；`assets/unilogin/**` 23 项 |
| 正式 NeoForge dedicated server E2E | 协议 **PASS 23/23**（`ab91dde2…`/`ec5584ec…`/`04470d76…`/`27BEAF72…`/`5F67E72C…`）；命令 main **26/26**、fail3 **8/8**、raw **23/23**（`neoforge-20261223-220553` / `-220744` / `-220922`，jar `5F67E72C…`，audit 13 固定键 + `REGISTER self` 已核对）；timeout **4/4**（`neoforge-20261223-214031`，jar `04470d76…`；其后仅审计改动未重跑）；该轮 fail3 暴露非枚举事件 `LOGIN_FAILED` → 已移除并加白名单；**最终 jar `565B9100…`（84 测试）已由 scout 复跑全部 PASS**：main 26/26（`neoforge-20261223-222420`，audit 6 行、无 LOGIN_FAILED）、fail3 8/8（`neoforge-20261223-222612`，audit 仅 2 行 `REGISTER self` + `LOGOUT`、无 LOGIN_FAILED）、raw 23/23（`neoforge-20261223-222747`）；13 固定键逐行核对通过、测试密码字面量在 audit/server/client 日志 0 命中（§5.1） |
| 构建差异说明 | `04470D76…`（21:20）与 `ec5584ec…`（21:12）仅差 8 语种真实翻译；`27BEAF72…`（21:52）新增 `REGISTER` 审计；`5F67E72C…`（22:04）加 `serializeNulls()` 补全 null 固定键（已由 scout 220553/220744/220922 复跑通过）；`565B9100…`（22:21 clean build，**最终 FINAL**）仅再移除枚举外审计事件（`LOGIN_FAILED`/`PURGE`/`STORAGE_ERROR`）并加 `ALLOWED_EVENTS` 白名单 + 测试，协议/命令/审计允许事件语义不变；已由 scout 在本人机器复跑 main 26/26 + fail3 8/8 + raw 23/23 全部 PASS 并核对 13 键 |
| 独立复核（verifier，a966ddf/b77934e） | **PASS，无必须修项**：源码移除 LOGIN_FAILED/PURGE/STORAGE_ERROR 审计写入且 ALLOWED_EVENTS=11 白名单；a966ddf 快照 clean build **84 tests / 0 fail**（AuditLogTest 6、AuthLogicFlow 15）；其独立构建 jar 与 `565B9100…` 4480 个类 CRC 0 差异（同 23,903,052 B）；E2E `565b9100`：main 26/26（`222420`，audit 6 行全合法无 LOGIN_FAILED）、fail3 8/8（`222612`，audit 仅 REGISTER+LOGOUT）、raw 23/23（`222747`）；worktree clean、已 push。结论：维持不打 tag、保留候选 |
| 已知缺口（详见 §7） | 客户端 GUI 未经真实客户端实机操作验证；命令/保护未用真实玩家客户端逐项实机；TrueUUID 未实机联调；MySQL/MariaDB/PostgreSQL 未连真实库；proxy BUNGEE/VELOCITY 未实现（NONE fail-closed）；Tab 补全与防顶号已由 §11 的 Mixin 加固（同 tick 背包点击/交换包仍非包层拦截） |

## 2. 构建工具链与可复现配方

环境：Windows 11，Oracle JDK 17.0.20.1（`C:\Program Files\Java\jdk-17.0.20.1`，Gradle 自身 JVM 与 Java toolchain 均 17），Gradle wrapper **8.14.9**，ModDevGradle **legacyforge 2.0.91**，NeoForge **47.1.106**（artifact `net.neoforged:forge:1.20.1-47.1.106`，仍使用 `net.minecraftforge.*` 包与 `SimpleChannel`），Minecraft 1.20.1。仓库：Maven Central + `https://maven.neoforged.net/releases`（未使用 BMCLAPI）。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.20.1-NeoForge
.\gradlew.bat clean build      # 测试 + Jar + reobfJar；产物 build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar
.\gradlew.bat test             # 仅 78 个测试（外网不参与测试）
```

`gradle.properties` 固定 `org.gradle.java.home=C:/Program Files/Java/jdk-17.0.20.1`（本机路径；换机可删改并用 `JAVA_HOME` 指向 JDK 17）与 `org.gradle.jvmargs=-Xmx3G`。

### 2.1 NFRT 编译器实证（重要，影响可复现性）

- NFRT（`neoform-runtime 1.0.24`）的 `recompile` 固定使用自身 Java 21 工具链（`JavaLanguageVersion.of(21)`），不受 `JAVA_HOME` 影响。
- 本机 **ECJ 路径失败教训**：设置 `neoForge.neoFormRuntime.useEclipseCompiler=true` 后 NFRT 的 ECJ 确实能在约 22s 完成重编译、`gradlew build` 40s 成功（探针/早期骨架验证过），但 **ECJ 生成的 Minecraft 类文件被 JDK 17 javac 消费者读取时报 `bad class file`/`invalid class file`（如 `ChatFormatting`、`Certificate`、`Brigadier RootCommandNode` 的 `RuntimeInvisibleParameterAnnotations`）**，无法用于正式实现编译；探针阶段能过仅因其引用面小。**因此本分支最终不使用 ECJ**。
- **最终采用**：移除 ECJ 属性，清除 `build/` 后让 NFRT 原生 JDK 21 javac 重编译（首次在本机曾报 `exit -1073741819`（0xC0000005）崩溃，重试即成功；最终 `clean build` 在 NFRT 缓存存在时 17s）。产物为正常 class 文件，JDK 17 javac/Gradle 可编译、版本 61。
- 本机试验（非最终路径，已弃）：MDG 开发任务 `runServer` 的 run classpath 未包含 `implementation` 的第三方库 → 开发运行下 `Class.forName("org.sqlite.JDBC")` 抛 `ClassNotFoundException`（Fail-Closed 生效：`storage unavailable`、不认证）。生产 Universal Jar 自带驱动，正式 NeoForge 服务器 E2E 正常（见 §5）。本分支未把 `runServer` 作为验收路径。

### 2.2 产物内容与 JPMS split-package

- 早期 fat jar 曾误打入整个 Forge 开发 runtime（`net/minecraft` 等，121MB）与传递依赖 JNA/slf4j/checkerframework/errorprone/commons-logging/waffle；正式 NeoForge 47.1.106 服务器在模块解析期报 `ResolutionException: Module unilogin contains package com.sun.jna.platform.unix ...`（E2E run `neoforge-20261223-203512`，已修复验证）。
- 修复：`configurations.bundleDeps` 只放 6 个第三方依赖（sqlite-jdbc 3.46.1.3、H2 2.1.214、jbcrypt 0.4、mysql-connector-j 8.0.33、mariadb-java-client 3.1.4、postgresql 42.6.0，及其传递库 protobuf/caffeine 等），`jar` 只 shade `bundleDeps`；`exclude` 掉与服务器 libraries 精确包冲突的 `com/sun/jna/**`、`org/slf4j/**`、`org/checkerframework/**`、`com/google/errorprone/**`、`org/apache/commons/logging/**`、`waffle/**` 及 `module-info.class`、签名文件；`org/sqlite/**` 保持原包名（JNI 依赖），未 relocate。
- 以 `cross-e2e/servers/neoforge/libraries` 全部 jar 做**精确 package 集合**比对：collision = **0**（脚本 `D:\Project\UniLogin-scratch\analyze_exact.py`，对本分支最终 jar）。`reobfJar` 后处理由 MDG 完成，产名固定 `UniLogin-1.0.0-1.20.1-NeoForge.jar`（`archiveVersion=''`，不出现双版本）。

## 3. 自动化测试（`gradlew test`：78/78 PASS）

| 测试类 | 数量 | 覆盖内容 |
| --- | --- | --- |
| `ProtocolVectorTest` | 13 | `docs/contracts/protocol-vectors.json` 全部 16 向量：按 `decoded` 构造 → `appFrameHex`/`wireHex` 逐字节一致、长度口径（appFrameLen/wireLen=+1、discriminator=messageType）、反解字段一致；AuthResult 允许集勘误（`{0..8,10..24,27..29,33,36,37}`，25/26 仅 KICK，共 30 码）；malformed AuthSubmit 向量（ciphertextLen 不符、rsaCiphertextLen=255）→ `MALFORMED` 且保留可读 clear requestId；版本不符分类 `VERSION_MISMATCH`；尾随字节拒绝；常量（ULGN/AAD/75 字符集/ResultCode 名称） |
| `CryptoKatTest` | 12 | RSA-OAEP-SHA-256 显式 MGF1-SHA-256 KAT 解出 16B AES key；默认 `OAEPWithSHA-256AndMGF1Padding`（MGF1-SHA1）解同一 KAT 必须失败；RSA 2048/65537/SPKI 294B 校验与错误密钥拒绝；AES-128-GCM KAT 逐字节一致、解密；AAD/密文/tag/IV 篡改全部拒绝；AAD=`unilogin:auth:v1`‖requestId；完整 AuthSubmit 向量解密→`TestUser`/`TestPass_123!@#`、固定 key/IV 重加密逐字节等于向量、重编码明文一致；16/29..204 明文边界、非法 UTF-8 拒绝 |
| `PasswordHasherTest` | 7 | `Base64(SHA-256(UTF-8(pw)))`=44 字符 KAT；`hashWithSalt22(...,12,"TU3nRE7lYU3RWUvyKBC0GO")` 逐字符等于 SCHEMA KAT；verify 成功/错误密码/空/前导尾随空格/NUL；随机盐独立；>72 字节密码不截断；畸形/外源哈希一律拒绝不抛异常；cost 10/14 往返；成本范围校验 |
| `ConfigI18nTest` | 11 | 内置默认 JSON 解析无非法键且默认值逐项匹配 RUNTIME §1.4；默认配置文件生成/重读；白名单正则校验（只可收紧：拒绝 `.+`、空格、`/`、非 ASCII、引号、不可编译、可匹配空串）；非法值回退默认并报告键名；别名冲突确定性禁用；reload 保留非法键旧值、storage/threads 重启生效（`restartRequired` 列键名不含值）、坏 JSON/错 configVersion 保留旧配置；i18n 10 语种键/占位符完备、locale 归一化与三级回退、单遍占位符、`&` 颜色剥离、按钮白名单/不安全命令按字面、`serverAnnouncement`/`{player}` 投影与 512/128 字节截断、自定义语言文件按 key 合并与非法文件忽略 |
| `StorageTest` | 10 | SQLite `init` 幂等、WAL 实际生效、四表与 meta（`schema_version=1`、`registration_gate=0`）；`write` 事务使用 `transaction_mode=IMMEDIATE`（双连接验证写锁立即占用，第二写者 busy 失败）；账号 CRUD、`username_lower`/`uuid`/`offline_uuid` 唯一、CHECK（OFFLINE 必 NULL uuid、UNKNOWN 必有密码、PREMIUM_VERIFIED 可 NULL 密码）；失败计数窗口/阈值/封禁算法与事务、unban；`pending_restore` 以 `writeFull`（SQLite `synchronous=FULL`）保存、已有行不被覆盖、回填 account_id、三列同 NULL 性 CHECK；purge 批（删不活跃账号+其 pending_restore、保留在线/封禁/近期）；schema_version=2、非法文本、未托管表 → init 失败、`deterministicFailure`、不可读写（Fail-Closed）；6 线程×8 并发写无丢失、close/reopen 持久；H2 嵌入式 init + CRUD |
| `AuthLogicFlowTest` | 15 | 真实 SQLite 上：离线注册（OFfline/null uuid/offline_uuid/BCrypt/Bcrypt 自动登录字段/epoch）→ 登录、错密码计数与剩余次数、成功后清零；NOT_REGISTERED(2)/ALREADY_REGISTERED(3) 及 newForm；新密码策略顺序 4/5/6/7/8（含空格/斜杠/引号/非 ASCII/128 字符上限/129 越界），LOGIN 完全不套当前策略（收紧 min/白名单后旧密码仍可登录；空密码按错密码计数）；账号封禁（阈值→23 终结、下次 join 拒绝、正确密码也拒绝、unban 恢复）；第 3 次失败 AR(1, remaining=0)+`kickTooMany`（随后 KICK 25）；IP 维度未注册计数→24、join 拒绝、其他 IP 不受影响；单 IP 注册上限 22、白名单/回环/未确认绕过；DENY_CONFLICT→pending→REQUIRE_MIGRATION 旧密码迁移（uuid/source=UNKNOWN/保留密码/移除 pending）及迁移后离线到达被拒（PREMIUM_BOUND_OFFLINE）；UNKNOWN 注册与同名不同 UUID 冲突；PREMIUM_AUTO_PASS/OPTIONAL/REQUIRE_ALL、首次设密（含已自动建档 premium NULL 密码）、UNKNOWN→PREMIUM_VERIFIED 升级；PreAuth 取消→36 且不计失败/不建档；IP 会话默认不签发、仅 OFFLINE+PASSWORD 签发、仅同 IP 且启用时生成 plan；空密码注册策略失败 |
| `DeadlinePolicyTest` | 3 | 回归：未 arm 的 0 deadline 永不超时；`arm(now,60)` 精确在第 60s 到期；join 异步解析窗口（0–5s）不会误超时（NeoForge E2E 曾因 `authDeadline=0` 在 resolve 前被 KICK 26，已修） |
| `AuditLogTest` | 6 | RUNTIME §8 审计 JSONL：REGISTER self 行字段（event/level/actor/actorUuid/actorIp/action=self/target/targetUuid/result=SUCCESS/reason=null/detail.authSource/detail.registerIp）与固定 13 键齐全（null 也必须存在，`serializeNulls`）；REGISTER premium_auto（actor=SYSTEM、actorUuid=null、detail=PREMIUM_VERIFIED）、REGISTER admin；TEMP_BAN/ADMIN_CMD 安全元数据且无 password/hash/salt/nonce/secret 字样；`audit.enabled=false` 不落盘；SIZE 轮转生成带时间戳备份、`maxBackupFiles=2` 限制生效、活跃文件不超限；**事件白名单**：`ALLOWED_EVENTS` 精确等于 RUNTIME §8 的 11 个事件，`LOGIN_FAILED`/`PURGE`/`STORAGE_ERROR`/`AUTH`/`HASH_UPGRADE`/`IDLE_TIMEOUT`/空/null 全部拒绝写入，落盘仅含 11 个允许事件 |
| `ApiContractTest` | 7 | `getApiVersion()=="1.0.0"`；未初始化→`UniLoginApiException`；全部 null 参数→NPE；`UniLoginAPI` 12 个 public static 方法集合精确匹配、签名不含平台/内部类型；枚举常量；事件类 final/不可变 getter/`toString` 不泄密；Fake Backend 验证委托、非法用户名、`isRegistered` 主线程 `IllegalStateException`、async；监听器幂等/注册顺序/异常隔离/派发期快照；PreAuth 取消不可逆；SPI 验证器 id 校验、替换、注销 |

命令与结果：`./gradlew.bat test` → `BUILD SUCCESSFUL`，`84 tests completed, 0 failed`（`build/test-results/test/TEST-*.xml`，9 个测试类）。`./gradlew.bat clean build` 同样 84/84。

## 4. 协议/加密向量与 KAT 符合性

- 16 条线缆向量（`s2c_auth_challenge`、`s2c_mode_state`、`s2c_open_gui`、4×`s2c_auth_result_*`、`s2c_kick_*`、3×`s2c_error_*`、`c2s_client_hello`、`c2s_mode_switch_chat`、`c2s_auth_submit_login` 355B）全部通过 appFrame 与 wire 双口径逐字节测试。向量文件 SHA-256 `3f89b249…27eab1e`（与 main@406c08b 一致，仅读取不修改）。
- 传输：`wire = [messageType u8] || appFrame`；NeoForge `SimpleChannel`：`new ResourceLocation("unilogin","auth")`，版本谓词 `v -> true, v -> true`，9 个 messageType 分 9 个独立消息类注册、无固定 direction（`registerMessage(id, cls, encoder, decoder, consumer)`）；encoder 只写 appFrame、SimpleChannel 自动写 index 字节；decoder 有界读取（≤4096，超限置 oversized 标记不分配未校验大数组）。未注册 discriminator 由 Forge 传输层丢弃（无法回 ERROR 34）。
- 与官方向量前缀的线上实测见 §5（`wire[0..8)=01554c474e000101` 等）。

## 5. 正式 NeoForge 47.1.106 dedicated server E2E（真实服务器 + raw 协议客户端）

工具：`D:\Project\UniLogin-scratch\cross-e2e\`（scout-modern 驱动；Java 17 官方 NeoForge 47.1.106 安装服；raw 协议客户端直连 TCP 完成 Forge 握手后按 `SimpleChannel` 9 类型收发；干净 `config/` 与 `world/`）。服务端日志/客户端逐帧日志/结果 JSON 均在证据目录。

| E2E run | 被测 jar | SHA-256 | 结果 |
| --- | --- | --- | --- |
| `neoforge-20261223-204209` | 20:28 旧 jar | — | **FAIL**：JPMS split package，模块解析崩溃（已修） |
| `neoforge-20261223-204209` 后 | 20:40 jar | `73852ea2…` | 启动/SQLite ready 成功，但 join 约 2s 被 `KICK(26)`（`authDeadline=0` 在异步 resolve 前误超时，已修） |
| `neoforge-20260323-210301`（实为 `neoforge-20261223-210301`） | 21:01 jar | `ab91dde27429d367bd22ad63113523222f99c2ded2ce1b6830740028b2a35a3b` | **PASS 23/23，exit 0**：Challenge(0x01 wireLen 370/appFrame 369/pub294/ttl30/timeout60/attempts3/min6/max64/默认 regex/title=UniLogin) → ClientHello(AUTO) → MODE_STATE(GUI,1,reason=4) → OPEN_GUI(REGISTER) → MODE_SWITCH(CHAT) → MODE_STATE(CHAT,0,2) → 指引 → LOGIN 未注册→AR(2, remaining=3)+ROT → REGISTER→AR(OK, action=2, 0xFF, authMethod=1) → 新连接 B LOGIN→AR(OK, action=1, authMethod=1) → 新连接 C 错密码→AR(1, remaining=2, retryAfterMs≈735, ban=0)+ROT(新 nonce) → 正确密码→OK |
| `neoforge-20261223-211410` | 21:12 jar（含 GUI 源码 + AuthLogic AR 字段修复等，Java 代码 = 最终 jar） | `ec5584ec4b41da2f660168ddcbe428d631a7129634eb92f11a40a79d7f0ddc2e` | **PASS 23/23，serverReady=true，0 class/load errors**（同流程；`C: wrong password => ERR_INVALID_PASSWORD(1)`、`remainingAttempts=2`、`retryAfterMs=748`、`ROT: new S2C_AUTH_CHALLENGE with fresh nonce`、`correct password after 1 failure => OK`） |

服务端日志（两次 PASS）：
```
UniLogin: SimpleChannel unilogin:auth registered 9 message types (no fixed direction, accept-all version predicates)
UniLogin: commands registered
UniLogin: created default config at config/unilogin/config.json
UniLogin: storage ready (backend=SQLITE, schemaVersion=1, writeQueueCapacity=1024)
UniLogin: server core started (protocolVersion=1, apiVersion=1.0.0, modVersion=1.0.0, backend=SQLITE, schemaVersion=1)
Done (3.400s)! / Done (7.458s)!
UniLogin: sqlite wal_checkpoint(TRUNCATE) ok (busy=0, log=0, checkpointed=0)
UniLogin: storage closed
```
`serverReady=true`、`clientClassLoadError=false`、`uncaughtException=false`；无 `net/minecraft` 客户端类加载异常、无 ERROR。

限制：E2E 客户端是 raw 协议客户端（非真实 Minecraft 客户端/GUI），所以验证的是服务端线缆/状态机/存储/启动；不覆盖 GUI 屏幕、Forge 客户端事件、真实玩家保护交互。GUI 与客户端源码（`AuthScreen` 等）编译通过且随 21:12 jar 加载启动（服务端未加载客户端类），但 **客户端界面未经真实客户端操作验证**。

### 5.1 命令路径 / 负向 / 超时 E2E 与审计修复（scout task-13，jar `04470d76…`）

- `neoforge-20261223-214425` 命令 main：**26/26 PASS**（`/login`、`/register`、`/logout`、`/changepassword` 等聊天命令路径；raw 客户端，无 GUI）。
- `neoforge-20261223-213715` fail3：**8/8 PASS**（3 次错误 `/login` 各回 Incorrect password；第 3 次后 `KICK(25)` wire `05554c474e00010500190000000000000000` + disconnect "Too many failed password attempts. Connection closed."）。
- `neoforge-20261223-214031` timeout：**4/4 PASS**（临时 `protocol.authTimeoutSeconds=10`；Challenge 后约 10.25s 收 `KICK(26)` wire `05554c474e000105001a0000000000000000` + disconnect "Login timed out (10s)..."）。
- `neoforge-20261223-214216` 协议回归：**23/23 PASS**。
- **`neoforge-20261223-215846`（jar `27BEAF72…`，含 REGISTER 修复）**：协议 **23/23 PASS**；服务端 `logs/unilogin-audit.log` 实测出现 `REGISTER` 行（自注册审计修复生效）；该行暴露 `reason`/`targetUuid` 两个 null 固定键被 Gson 默认省略，已由 `AuditLogTest` 捕获并修 `serializeNulls()`。
- **缺陷与修复（审计 REGISTER）**：命令 main run 的 `logs/unilogin-audit.log` 当时仅有 5 条（LOGOUT×3 / PASSWORD_CHANGE self / ADMIN_CMD info DENIED），缺自注册 `REGISTER`。根因：成功自注册的 `SubmitResult` 未带 `auditEvent`，`AuthManager.onSubmitResult`/`applyCommandResult` 只对 `auditEvent != null` 写审计；管理员 register 的 `REGISTER admin` 已有。**修复**：新增 `AuthManager.auditRegisterSelf(...)`，在协议/命令自注册成功（`result.registerEvent=true`，含 REGISTERED_ONLY）时写 `REGISTER`：actor=玩家名、actorUuid=连接 UUID、actorIp=生效 IP、action=`self`、target=canonical 名、targetUuid=绑定 UUID（OFFLINE 为 null）、result=SUCCESS、detail.authSource/registerIp；正版自动建号在 `applyAutoResult` 写 `REGISTER` action=`premium_auto`（actor=SYSTEM、detail.authSource=PREMIUM_VERIFIED、registerIp）；首次设密/登录成功不写 REGISTER；管理员 register 仍为 `REGISTER admin` + `ADMIN_CMD`。修复后 `gradlew build` 78/78 通过，产出 `27BEAF72…`；scout 将复跑命令 main（核对 audit REGISTER self）与 fail3（核对 TEMP_BAN 审计）。
- **`5F67E72C…` 最终候选复跑（scout，全部 PASS）**：① `neoforge-20261223-220553` **command main 26/26 PASS**，audit 6 行：`REGISTER(self, actor=CMMY07IBHS, actorUuid=d3caf3d5-…, actorIp=127.0.0.1, targetUuid=null, reason=null, result=SUCCESS, detail={authSource:OFFLINE, registerIp:127.0.0.1})`、`LOGOUT(COMMAND_LOGOUT)×3`、`PASSWORD_CHANGE(self)`、`ADMIN_CMD(info, DENIED, NO_PERMISSION)`；**每行恰含 13 个固定键**（`targetUuid`/`reason` 等显式 null）；DB：OFFLINE、password_hash 80B、failed_attempts=0。② `neoforge-20261223-220744` **fail3 8/8 PASS**：3× `Incorrect password.`，第 3 次 `KICK(25)` wire `05554c474e00010500190000000000000000` + disconnect；DB failed_attempts=3；默认阈值 5 未触发 `TEMP_BAN`（符合预期）；该 audit 当时 3 行 = `REGISTER self`、`LOGOUT`、`LOGIN_FAILED`。③ `neoforge-20261223-220922` **raw full 23/23 PASS**，audit 1 行 `REGISTER self`（13 键齐）。timeout 4/4 为 `04470d76…` 时期证据（其后仅审计改动，未重跑）。
- **缺陷与修复（枚举外审计事件，commit `a966ddf`）**：scout 在 fail3 观察到 `LOGIN_FAILED` 不在 RUNTIME §8 的 11 事件枚举内，且其 `result=SUCCESS` 语义不当；按 lead 裁定（与 Fabric 移除枚举外事件一致）**移除 `LOGIN_FAILED` 审计写入**（认证失败只记普通服务端日志；触发封禁时仍写 `TEMP_BAN`）。同时排查并移除本分支另两处枚举外事件：`PURGE`（`/unilogin purge` 只保留 `ADMIN_CMD(action=purge)`）与 `STORAGE_ERROR`（到达解析存储/内部异常只记服务端 ERROR 日志，不写审计）。`AuditLog` 新增 `ALLOWED_EVENTS` 白名单（精确 11 个 RUNTIME §8 事件），非枚举事件一律拒绝写入并记 ERROR 防回归；`AuditLogTest` 增第 6 项（精确集合 + 拒绝 `LOGIN_FAILED`/`PURGE`/`STORAGE_ERROR`/`AUTH`/`HASH_UPGRADE`/`IDLE_TIMEOUT`）；`AuthLogicFlowTest` 断言普通密码失败/KICK25 无 auditEvent、达到阈值时 `TEMP_BAN(account/ip)`。总测试 **84/84**。**scout 在最终 `565B9100…`（22:21:00，源码 `a966ddf`，HEAD `b77934e`）复跑确认**：main（`neoforge-20261223-222420`）**PASS 26/26**，audit 6 行（`REGISTER self`、`LOGOUT×3`、`PASSWORD_CHANGE`、`ADMIN_CMD(info,DENIED,NO_PERMISSION)`），**无 `LOGIN_FAILED`**，DB OFFLINE/hash 80B/failed_attempts=0；fail3（`neoforge-20261223-222612`）**PASS 8/8**（3× Incorrect password → `KICK(25)` wire `05554c474e00010500190000000000000000` + disconnect），audit **仅 2 行** `REGISTER self`、`LOGOUT(COMMAND_LOGOUT)`（默认阈值 5 未触发 `TEMP_BAN`，符合预期），DB failed_attempts=3；raw full（`neoforge-20261223-222747`）**PASS 23/23**，audit 1 行 `REGISTER self`。全部审计行 13 固定键核对通过（`targetUuid`/`reason` 显式 null）；测试密码字面量在 audit/server/client 日志 0 命中；REPORT.md §10.11 记录 FINAL 结论（`565B9100` 为 FINAL NeoForge 哈希）。
- 说明：本分支审计事件严格限定为 RUNTIME §8 枚举（`ADMIN_CMD`、`TEMP_BAN`、`UNBAN`、`IDENTITY_CONFLICT`、`MIGRATION`、`PREMIUM_RENAME`、`PASSWORD_CHANGE`、`LOGOUT`、`REGISTER`、`RESTORE_FAILURE`、`SCHEMA_FAILURE`）；`SCHEMA_FAILURE` 属可选事件（本分支 schema 失败走启动 ERROR 日志与 Fail-Closed，不写该审计）；常规密码失败/超时/KICK25 只记服务端日志，账号或 IP 临时封禁触发时写 `TEMP_BAN`。

## 6. 功能实现对照（代码位置）

| 领域 | 实现 | 验证级别 |
| --- | --- | --- |
| 9 条协议消息编解码 + 通用头/方向/版本/长度校验 | `protocol/{Protocol,Wire,Messages,NetworkHandler}.java` | 16 向量单测 + E2E 线上帧 |
| RSA-OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM + AAD | `crypto/CryptoUtil.java` | KAT/负向单测 + E2E AuthSubmit 注册/登录成功 |
| nonce ledger/TTL 轮换/一次性消费/防重放；单在途；冷却；宽限/提醒/超时 | `core/AuthManager.java`（`onSubmitDecrypted`、`issueChallenge`、`tickSession`） | E2E：ROT、remainingAttempts、错密码/正确密码；重放(16)/过期(15)/未知(14)/冷却(11)/在途(12)/忙(13) 分支**仅代码实现，未在 E2E 逐一触发**（部分由单元/结构测试间接覆盖） |
| 注册/登录/失败计数/账号封禁/IP 封禁/单 IP 注册上限/白名单/PreAuth/迁移/首次设密/premium 策略/IP 会话 | `core/AuthLogic.java` + `AuthManager` | AuthLogic 15 项单测（真实 SQLite）；E2E 覆盖注册/登录/错密码/ROT；其余未 E2E |
| 自动 premium/IP 会话路径（AUTO_PREMIUM/AUTO_IP_SESSION 的 AuthManager 执行段、事件、审计） | `AuthManager` | 仅编译+resolve 单测；执行段未运行测试（需 TrueUUID/强可信或 IP 会话开启的实机） |
| 聊天命令（/login /login gui /register /logout /changepassword /unregister /unilogin 全部子命令 + 别名 reload） | `core/UniLoginCommands.java`、`AuthManager.command*` | 编译通过；命令包装/管理员流程**未 E2E/控制台实测**；核心业务经 AuthLogic 单测 |
| 未登录保护 | `core/Protection.java`（`ServerChatEvent`/`CommandEvent`/`PlayerInteractEvent`/`AttackEntityEvent`/`LivingAttackEvent`/`LivingHurtEvent`/`LivingDamageEvent`/`LivingChangeTargetEvent`/`EntityMountEvent`/`BlockEvent.BreakEvent`/`EntityPlaceEvent`/`ItemTossEvent`/`EntityItemPickupEvent`/`PlayerContainerEvent.Open`/`PlayerSleepInBedEvent`/`PlayerSetSpawnEvent`/`PlayerChangedDimensionEvent` + 每 tick 锚点/容器/生存状态强制） | 编译通过；**未用真实玩家客户端逐事件实测**（无自动化玩家输入框架）；限制见 §7 |
| 可选 pending_restore（inventoryBackup/safeSpawn，默认关） | `Protection.onLockStarted/restoreBeforeAuthenticated`、`PendingRestoreDao`、`Storage.writeFull` | DB 层/FULL 写入/不覆盖/回填/失败保留行：Storage 单测；**玩家 NBT 存档/还原的实机流程未验证**；非法格式/sha 不匹配/save 失败/删行失败 → 返回 false 走 `ERR_RESTORE_FAILED(37)`+KICK（代码路径，未实机） |
| 审计 JSONL | `core/AuditLog.java`（独立线程+有界队列、每条 flush+force、DAILY/SIZE/NONE 轮转、备份上限；记录管理/失败/封禁/迁移等） | 编译；E2E 生成 `logs/unilogin-audit.log`；**轮转/备份裁剪/写失败路径未自动化测试**；未做完整敏感词扫描（见 §8） |
| i18n | `core/I18n.java`、`assets/unilogin/i18n/<10>.json`（162 键×10）、`assets/unilogin/lang/<10>.json`（gui.*+error.* 85 键） | 10 语种键/占位符完备单测；8 语种**真实翻译**（de/fr/es/pt/ja/ko/ru/zh_tw；与英文逐值比对仅 3–5 条有意相同：品牌/前缀/UUID 等）；翻译未经母语者审校；GUI 渲染使用同一字典 |
| 公共 API/事件/SPI | `api/**`、`core/ApiBridge.java` | ApiContractTest 7 项；Javadoc 已写（未单独跑 `javadoc` 任务） |
| TrueUUID 软集成 | `core/PremiumProbe.java`（反射 `cn.alini.trueuuid.api.TrueuuidApi.getStatus(ServerPlayer|UUID)` + `AccountStatus.isPremium()`，异常→非 premium） | 编译；**未安装真实 TrueUUID 联调**；SPI 注册/查询由 ApiContractTest 覆盖注册表语义 |
| SQLite/H2/MySQL/MariaDB/PostgreSQL | `storage/Storage.java`、`Ddl.java`、`AccountDao.java`、`PendingRestoreDao.java`；每后端 DDL（前缀替换）与 `FOR UPDATE`/注册 gate 行锁分支 | SQLite：WAL/NORMAL、`transaction_mode=IMMEDIATE`、写串行队列、FULL pending、并发、崩溃后重开、fail-closed 均单测；H2：嵌入式 init+CRUD 单测；**MySQL/MariaDB/PostgreSQL 无真实库可连 → 仅编译/DDL 代码，未实测** |
| 客户端 GUI + client.json + 模式切换 | `client/{ClientBootstrap,AuthScreen,ClientConfig}.java` | 编译通过；仅客户端加载（`DistExecutor`）；client.json 仅写 `configVersion/lastUiMode/keybind`；**未经真实客户端运行/截图验证**；E2E 证明服务端不加载客户端类 |
| 生产 `online-mode=true` 休眠、单机/LAN 豁免 | `AuthManager.handleJoin` | 代码实现；未实机验证（E2E 为离线 dedicated server） |
| 防顶号/大小写变体 | `handleJoin` 扫描在线会话 + `username_lower` 索引 | 代码；未 E2E |

## 7. 已知限制、未验证项与契约偏离（如实声明）

1. **客户端 GUI 未实机验证**：`AuthScreen`/`ClientBootstrap` 已实现并编译（登录/注册双框、掩码/显示切换、内联错误、剩余次数/倒计时、断开、切聊天、Esc 拦截、tick 重开、client.json 仅存 UI 偏好、模式切换/ROT 等待逻辑），但本次没有带显示的客户端自动化，未做真实客户端点击/截图/配对测试。按契约"客户端仅体验、服务端权威"，服务端路径已由 E2E 验证。
2. **命令与保护未经真实玩家客户端实测**：所有命令与保护事件/每 tick 锚点均编译并通过核心逻辑单测，但没有自动化玩家输入回放；以下属实现层边界：
   - 1.20.1 NeoForge 本分支原未引入 Mixin；**2026-12-24 §11 加固已新增服务端 Mixin**：`ServerGamePacketListenerImplMixin` 拦截未认证/锁定态 Tab 补全（§11.3 E2E 验证），`ServerLoginPacketListenerImplMixin` 在登录成功前拒绝重复 UUID/同名连接（旧玩家不被踢）。仍未包层拦截的是**同 tick 内背包点击/交换包**（`ServerboundContainerClickPacket` 等）：命令执行被 `CommandEvent` 白名单取消、聊天被 `ServerChatEvent` 取消（不修改签名消息）、容器界面用 `PlayerContainerEvent.Open` 取消 + 每 tick 检测 `containerMenu != inventoryMenu` 关闭；同一 tick 内的理论窗口未实机验证其影响。
   - 移动/传送/骑乘/跳跃/跨维/传送门通过每 tick 拉回锚点（位置/维度 `teleportTo`、速度清零、`fallDistance`/火焰/氧气/饱食恢复、`invulnerable`）+ 事件取消实现，非网络包层；未用真实客户端验证穿门/长距离传送/模组载具等极端场景。
   - 未登录伤害/饥饿/氧气/怪物目标等通过事件取消 + tick 强制实现；未验证 GTNH 类模组环境（本分支非 GTNH）。
3. **proxy**：`proxy.mode=BUNGEE/VELOCITY` 未实现；启动时记录 ERROR 并按 `NONE` Fail-Closed 处理（**不信任任何转发头/不读取 velocitySecret**）；默认 `NONE` 正常。依赖代理真实 IP 的 IP 封禁/IP 会话/单 IP 注册在代理场景不生效（回环/未确认连接同样禁用 IP 维度）。
4. **TrueUUID / `trustNonOfflineUuidAsPremium` 启发式**：TrueUUID 反射与 SPI 已实现但未实机联调；`requireSignedTextures=true` 时 Mojang 纹理签名校验未实现 → 视为校验失败（启发式不生效，Fail-Closed），仅 `trustNonOfflineUuidAsPremium` 默认 `false` 的默认路径安全。`PremiumVerifier` 注册仅经单元测试。
5. **数据库**：仅 SQLite 与 H2（嵌入式）实跑；MySQL/MariaDB/PostgreSQL 连接/DDL/行锁/FOR UPDATE/`synchronous_commit` 预检未实机；重连指数退避路径未实机（代码在 `Storage.init/attemptReconnect` + `tick`）；只读/断连后恢复未测。SQLite `synchronous=FULL` 的断电持久性无法在本环境断电验证，仅验证 PRAGMA 切换与事务提交失败时不删除行/不释放（代码）与写失败 fail-closed 单元路径。
6. **审计**：E2E 已核对 `logs/unilogin-audit.log` 实际记录（**最终 `565B9100…`**：main 6 行含 `REGISTER self`、fail3 仅 2 行 `REGISTER self`+`LOGOUT` 无 `LOGIN_FAILED`、raw 1 行 `REGISTER self`；每行 13 固定键、密码字面量在 audit/server/client 日志 0 命中；5F67E72C 时期 fail3 曾现枚举外 `LOGIN_FAILED` → 已移除并加白名单）；`AuditLogTest` 覆盖固定 13 键（含 null）、REGISTER self/premium_auto/admin、TEMP_BAN/ADMIN_CMD 字段、禁用不落盘、SIZE 轮转/备份上限、无敏感词、11 事件白名单拒绝枚举外事件；`AuthLogicFlowTest` 断言普通失败无 auditEvent、阈值封禁为 `TEMP_BAN`。DAILY/NONE 轮转、写失败重试与日志脱敏全量 grep 未自动化；代码每条记录后 `force(false)`、队列有界。密码/哈希/盐/nonce/私钥从未传入日志或事件（代码审查 + `toString` 单测）。
7. **1.20.1 客户端语言迟到刷新**：`AuthManager.tickSession` 每 20 tick 读取 `ServerPlayer.getLanguage()` 并更新 locale（ClientSettings 迟到），未实机。
8. **自动路径执行段**（AUTO_PREMIUM/AUTO_IP_SESSION 的 DB 写入与事件）与 **forcelogin/adminkick** 的在线执行未在真实服务器触发；其底层写 SQL 与单测覆盖的 DAO 一致。
9. **1.20.1 三加载器互通**：本分支与 `1.20.1-Forge`、`1.20.1-Fabric` 共用同一向量；协议 E2E 为 raw 客户端对 NeoForge 服务端。与真实 Forge/Fabric Mod 客户端之间的跨加载器互连（含 Forge 客户端 SimpleChannel 对 Fabric 服务端的 raw fallback）在本分支未实机；网络层 `sendToPlayer` 在 SimpleChannel 发送异常时回退 raw `ClientboundCustomPayloadPacket(wire)`，`sendToServer` 有客户端 raw 回退（`ClientSendSink`，仅在客户端初始化后可用）。
10. **契约基线遵守**：`docs/contracts/` 与 `LICENSE` 为 main@406c08b 文件级副本，未私改；CONTRACT 声明基线 SHA 已更新；勘误（AR 允许集、明文长度 `28+L_user+L_pw`、`chatReminderIntervalSeconds=0` 仅禁重复提醒）均已落实到代码/测试。无已知与契约冲突但被静默忽略的项；上述未实现/未验证项（proxy 非 NONE 模式、纹理签名校验、Mixin 级拦截）属契约覆盖范围内的已知缺口，在此如实列出。

## 8. 安全红线自查

- 源码 grep：`src/main/java` 无 `Thread.sleep`/`LockSupport.park`（`Select-String` 无命中）；服务端主线程不做 BCrypt/JDBC（哈希/DB 在 `authPool`/`cryptoPool` 有界队列线程执行，SQLite 写在 `UniLogin-Write` 单线程 + 有界队列，队列饱和拒绝并报 13/28）。
- 密码只以 `char[]`/`byte[]`/局部 `String` 存在于认证任务内，任务结束/表单提交后清空字节；不写磁盘/日志/事件；`Account.toString()`、事件 `toString`、`StorageException` 消息不含密码/哈希/盐/密钥/连接串；`/unilogin info` 不输出 hash/盐。
- 测试使用一次性账号/临时 SQLite 文件（JUnit `@TempDir`）；仓库内无 `.db`/日志/配置/凭据（`.gitignore` 排除 `build/`、`.gradle/`、`run/`、`config/unilogin/`、`logs/`、`*.db` 等；E2E 证据保存在 scratch，不入库）。
- `LICENSE` 与 main 一致：SHA-256 `2090f6c6012b88de074e5c60de0a0fcd54bccae4b6250be747ebe0e90c9dfb71`。

## 9. 仓库与提交

- 分支：`1.20.1-NeoForge`（orphan），远端 `origin/1.20.1-NeoForge` 已推送；作者/提交者 `Codfish789 <codfish@codfish.top>`。
- 关键提交：`fbbe9f7` scaffold → `74d8023` config/i18n/storage → `45b6345` API/protocol/crypto → `2d8f53a` 契约基线 406c08b → `5be261f` runtime（状态机/网络/命令/保护/审计/DB）→ `eb84389` split-package 修复 → `f275334` 78 测试 + deadline/AR/kick 修复 → `6651c5a` 客户端 GUI/client.json → `b42dc98` 8 语种真实翻译 → `2d6bcc4` VERIFICATION 初版 → `e51a6a2` 自注册 `REGISTER` 审计修复 → `cc938ef` 审计固定 null 键 `serializeNulls` + `AuditLogTest`（83 测试）→ `c2d35c1` VERIFICATION 固定 `5F67E72C…` → `a966ddf` 审计事件仅限 RUNTIME §8 枚举（移除 `LOGIN_FAILED`/`PURGE`/`STORAGE_ERROR` + `ALLOWED_EVENTS` 白名单 + 测试 84/84）→ 最终 `docs(verification)` 提交（固定 clean-build 产物 `565B9100…`，84 测试；scout 复跑 222420/222612/222747 全部 PASS）→ `docs(verification)` 终稿确认（补记最终 `565B9100…` 复跑 PASS 与 13 键/无 LOGIN_FAILED 证据）。
- 根文件：`LICENSE`、`README.md`、`CONTRACT.md`（基线 `406c08b…`）、`docs/contracts/*`（7 文件副本）、`docs/acceptance/FIRST_BATCH.md`、`docs/VERIFICATION.md`、`.gitignore`、`.gitattributes`、Gradle wrapper（8.14.9）、`build.gradle`/`settings.gradle`/`gradle.properties`。
- 最终工作区：`git status` clean；`build/`、`run/`、`logs/` 等未入库。

## 10. 复现清单

```powershell
# 构建 + 测试（需 JDK 17 与网络访问 Maven/NeoForged）
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.20.1-NeoForge
.\gradlew.bat clean build
Get-FileHash .\build\libs\UniLogin-1.0.0-1.20.1-NeoForge.jar -Algorithm SHA256   # 本次 clean build 实测 565B9100…（size 23,903,052；zip 时间戳随构建时刻变化，同内容重建 hash 可能不同；以 size/内容检查为准）
# 内容检查（PowerShell）
#   entries=4887, projectClasses=129, bad=0, sqliteJDBC=1, major=61
# 向量/KAT/单测
.\gradlew.bat test
# 正式服务器 E2E（由 scout-modern 工具驱动，证据在 scratch，不入库）
#   D:\Project\UniLogin-scratch\cross-e2e\logs\runs\neoforge-20261223-210301  (jar ab91dde2…, 23/23 PASS)
#   D:\Project\UniLogin-scratch\cross-e2e\logs\runs\neoforge-20261223-211410  (jar ec5584ec…, 23/23 PASS)
```

## 11. 2026-12-24 加固：Pre-Play 防顶号与未登录 Tab 补全拦截（当前最终状态）

> §1–§10 为 2026-12-23 基线（代码至 `37f90bd`，jar `565B9100…`，84 tests）；本节为 2026-12-24 加固增量与当前最终状态。
> 加固代码提交：`27a39fb`（`fix(neoforge): reject duplicate logins pre-Play and block locked Tab completion`；已 push `origin/1.20.1-NeoForge`）；本文件随后以单独 `docs(verification)` 提交。
> 加固后 clean build 产物：`build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar`，`23,911,270` 字节，SHA-256 `e7371dd0b36745d3f6d2905ce1d7a0732470ca87b42178c28f24decd95ec5936`（2026-12-24 03:25:48）。

### 11.1 实现（Mixin 0.8.5，NeoForge 47.1.106 真实生效）

- **防顶号（Pre-Play 拒绝，旧连接不被踢）**：对 NeoForge 47.1.106 的运行时字节码核对：`ServerLoginPacketListenerImpl.m_10055_`（`handleAcceptedLogin`）调用 `PlayerList.m_215624_`（`getPlayerForLogin`），而后者会向所有同 UUID 在线玩家发送 `multiplayer.disconnect.duplicate_login` 并踢出（在 `placeNewPlayer` 之前）。因此在 **`ServerLoginPacketListenerImpl.handleAcceptedLogin` HEAD** 注入（早于 login success 包与 `getPlayerForLogin`）：
  - `core/LoginGuard`（Mixin→runtime 桥）+ `core/LoginGuardLogic`（纯逻辑、无 MC 依赖、可单测）+ `AuthManager.preJoinReject(GameProfile)`：只读内存 `sessions`。effective UUID = `profile.getId() != null ? profile.getId() : ApiBridge.offlineUuid(name)`（离线登录在 `createFakeProfile` 之前 UUID 为 null；`ApiBridge.offlineUuid` = `UUID.nameUUIDFromBytes("OfflinePlayer:"+name)`，与 vanilla `UUIDUtil.createOfflinePlayerUUID` 一致）。同 UUID（任何非 CLOSED 状态）或同 `username_lower`（大小写不敏感）→ 返回 true；不修改会话/不写库/不发协议帧。
  - `AuthManager.isExemptLogin(MinecraftServer, GameProfile)` 从 `handleJoin` 抽出 online-mode 休眠/单机/LAN 宿主豁免并复用（`handleJoin` 改为调用它；RUNTIME §3.6：豁免时不做防顶号拦截）。
  - 命中后 `LoginGuard.rejectDuplicateLogin` 调 `ServerLoginPacketListenerImpl.disconnect(McText.kick(i18n, defaultLocale, "unilogin.kick.alreadyOnline", {}))`（**登录态 vanilla disconnect，不发 S2C_KICK**）并 `ci.cancel()`；旧会话、旧连接、玩家列表完全不动。`onPlayerJoin` 原有同 UUID/同名冲突检查保留为纵深防御。
  - 审计：本分支 `AuditLog` 严格限制 RUNTIME §8 的 11 个事件（`ALLOWED_EVENTS`），`ALREADY_ONLINE` 不在枚举内，故**不写审计记录**（不发明枚举外事件），以 `[UniLogin]` WARN 日志作追踪：`UniLogin: refused duplicate login before Play for <name> (conflicts with online session <name> [<uuid>])`，不含凭据。
- **未登录 Tab 补全拦截**：`ServerGamePacketListenerImplMixin` 注入 `ServerGamePacketListenerImpl.handleCustomCommandSuggestions`（SRG `m_7741_`）HEAD；`AuthManager.isLockedPlayer(player)` 为真时 `ci.cancel()` 静默丢弃（不计算/不返回任何补全，不泄露命令/在线玩家名）；已认证/EXEMPT 不拦截；异常 fail-closed（取消 + ERROR 日志）。`chat_command` 不经过此法，认证命令解析不受影响。
- **Mixin 接线（实测生效）**：
  - `src/main/resources/unilogin.mixins.json`：`required=true`、`compatibilityLevel=JAVA_17`、`package=io.github.codfish789.unilogin.mixin`、`refmap=unilogin.refmap.json`、`defaultRequire=1`、2 个 mixin。
  - `src/main/resources/unilogin.refmap.json`：`mappings` 与 `data.searge` 双份 official→SRG：`ServerLoginPacketListenerImplMixin.handleAcceptedLogin → m_10055_`、`ServerGamePacketListenerImplMixin.handleCustomCommandSuggestions → m_7741_`（对照 NeoForge 47.1.106 运行时 jar `javap` 核对）。
  - manifest `MixinConnector: io.github.codfish789.unilogin.mixin.UniLoginMixinConnector` + `MixinConfigs: unilogin.mixins.json`；`UniLoginMod` 构造器亦调用 `Mixins.addConfiguration("unilogin.mixins.json")`（幂等）；`compileOnly 'org.spongepowered:mixin:0.8.5'`，不 shade（jar 内 `org/spongepowered/**` 条目 0，运行时由 NeoForge 自带 Mixin 0.8.5 提供）。
  - 混合类直接强转取 public 字段（`ServerLoginPacketListenerImpl.gameProfile` / `ServerGamePacketListenerImpl.player`；reobfJar 已把引用重映射到 `f_10021_`/`f_9743_`），无需字段 refmap。
  - 实测日志：`Mixing ServerGamePacketListenerImplMixin from unilogin.mixins.json into net.minecraft.server.network.ServerGamePacketListenerImpl`；`Mixing ServerLoginPacketListenerImplMixin ... into net.minecraft.server.network.ServerLoginPacketListenerImpl`；`.mixin.out` 导出类 `javap -p` 可见 `handler$zza000$unilogin$rejectDuplicateLogin(...)`、`handler$zzb000$unilogin$blockLockedCommandSuggestions(...)`。
  - 非致命警告（同 Forge）：Mixin 0.8.5 打印 `Compatibility level JAVA_17 ... higher than maximum ... (JAVA_13)` 后 `Compatibility level set to JAVA_17`；两 mixin 正常应用、无 MixinApplyError。

### 11.2 构建与自动化测试（实际执行）

```powershell
cd D:\Project\UniLogin-worktrees\1.20.1-NeoForge
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build --offline
```

结果：`BUILD SUCCESSFUL in 1m 19s`（`createMinecraftArtifacts`/`compileJava`/`processResources`/`jar`/`reobfJar`/`test` 全执行）；**90 tests / 0 failed**：原 84 个全部保留通过 + 新增 6 个（`LoginGuardLogicTest` 4、`MixinWiringTest` 2）。日志：`D:\Project\UniLogin-scratch\hardening-wip\build-neoforge-1.log`。
- 最终 jar：`build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar`（唯一），23,911,270 B，sha256 `e7371dd0…`；`UniLoginMod.class` major 61；manifest 含 `MixinConfigs`/`MixinConnector`；jar 含 `unilogin.mixins.json`、`unilogin.refmap.json`、`io/github/codfish789/unilogin/mixin/*.class`、`core/LoginGuard*.class`；无 Mixin 运行时被打入。
- `LoginGuardLogicTest`：effective UUID（正版 UUID 保留；null → OfflinePlayer UUID 且与 `ApiBridge.offlineUuid` 一致）；同 UUID / 大小写变体命中；CLOSED 不阻塞重连；无关身份放行；null/空输入不阻塞；同 UUID 命中优先于同名。
- `MixinWiringTest`：mixins.json/refmap 的 official→SRG 断言（`m_10055_`/`m_7741_`）、两个 mixin 字节码含目标类/方法、`@Mixin`/`@Inject`/`HEAD`/`cancellable`、无 `net/minecraft/client/` 引用、`UniLoginMixinConnector` 实现与 config 名。

### 11.3 真实 NeoForge 47.1.106 Dedicated Server + raw 客户端 E2E（28/28 PASS）

harness：`D:\Project\UniLogin-scratch\hardening-e2e\`（私有副本 `server-neoforge`、端口 25696、每轮清空 world/config/db；`run-neoforge.ps1` + `client\hardening-e2e.js`，真实 minecraft-protocol 1.68.0 1.20.1 raw 客户端，online-mode=false，无 UniLogin 客户端 Mod；用户名 `DupA`/`dupa`/`Bystander`/`TabUser`，仅一次性测试密码且不落日志）。
- 被测 jar：sha256 `e7371dd0b36745d3f6d2905ce1d7a0732470ca87b42178c28f24decd95ec5936`（23,911,270 B）；`Done (2.533s)!`；`uncaughtException=false`、`clientClassLoadError=false`。
- 证据目录：`hardening-e2e\logs\hardening-neoforge-1-20261224-032709\`（`summary.json`、`server-stdout.log`、`server-latest.log`、`unilogin-audit.log`、`client-result.json`、`client\*.log`、`runner.log`）；`client-result.json`：`pass=true, checks=28, failed=0`。
- 关键结果：
  1. A(`DupA`) 无客户端引导 → `/register` 成功并已认证 → `/unilogin help` 有响应（`UniLogin commands: ...`）。
  2. B1 同用户名 `DupA`（离线模式 ⇒ 同 UUID）再连：**234ms 内在登录阶段收到 vanilla `disconnect`**，文案 `This account is already online on another connection. This connection was refused.`；`loginOk=false`、未进入 Play；A 无断线。
  3. B2 大小写变体 `dupa`（同 `username_lower`、不同离线 UUID）再连：141ms 内同文案登录阶段拒绝；A 无断线。
  4. A 在两次顶号尝试后仍可执行已认证命令：`/changepassword <old> <new>` → `Password changed. All previous sessions have been revoked.`；A 全程在线。
  5. 无关玩家 `Bystander` 正常入服并收到注册引导；`TabUser` 正常入服。
  6. `TabUser` 未登录时发 4 个真实 `tab_complete` 包（`/reg`、`/log`、`/msg Dup`、纯文本 `Dup`）→ 各 1.7s 窗口内均无 `tab_complete` 响应（锁定态收到 0 个补全包）；随后 `/register` 成功（认证状态机/命令解析不受影响）。
  7. 已认证后：`/reg` → `["register"]`；`/log` → `["login","logout"]`；`/chang` → `["changepassword"]`；`/msg Dup` → `["DupA"]`；A 结束时仍在线。
- 服务器日志佐证（`server-stdout.log`）：`Mixing ServerGamePacketListenerImplMixin ...`、`Mixing ServerLoginPacketListenerImplMixin ...`；`DupA joined the game` 仅 1 次（03:27:44），`DupA left the game` 仅在其结束 E2E 时出现（03:28:01，`Disconnected`）；两次 WARN `UniLogin: refused duplicate login before Play for DupA/dupa (conflicts with online session DupA [4688a3d4-…])`，对应两条 `ServerLoginPacketListenerImpl ... lost connection: This account is already online ...`（均为**新**连接）；`Bystander`/`TabUser` 正常 `joined the game`；`stop` 后 `storage closed`、exit 0。
- 审计（`unilogin-audit.log`，3 行）：`REGISTER`×2（DupA self、TabUser self）、`PASSWORD_CHANGE`×1（DupA self）；**无** `ALREADY_ONLINE`/枚举外事件；无密码/哈希/盐/凭据（防顶号仅 WARN 日志，见 §11.1）。
- 说明：`/unilogin` 根命令仅一个 greedy `args` 参数（无子命令 literal，见 `UniLoginCommands.registerAdmin`），`/unilogin ` 本无补全项；1.20.1 纯文本玩家名补全由客户端本地处理，服务端侧玩家名泄露向量是 `/msg <target>` 的实体参数补全（已测）。
- 复现：
```powershell
$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
powershell -NoProfile -ExecutionPolicy Bypass -File D:\Project\UniLogin-scratch\hardening-e2e\run-neoforge.ps1 `
  -Jar 'D:\Project\UniLogin-worktrees\1.20.1-NeoForge\build\libs\UniLogin-1.0.0-1.20.1-NeoForge.jar' `
  -Port 25696 -Label hardening-neoforge -ClientScript 'D:\Project\UniLogin-scratch\hardening-e2e\client\hardening-e2e.js'
```

### 11.4 未验证 / 限制（加固范围，诚实标注）

- 真实 Minecraft 客户端中按 Tab 的 GUI 视觉行为未由本任务验证（raw `tab_complete` 包层已验证；`client-e2e` 另行用候选 jar 快照验证真实客户端）。
- online-mode=true（正版 UUID）下同 UUID 拒绝未实机（与离线共用 `effectiveUuid`/`findConflict`；离线同 UUID 与大小写变体已实测）；正版改名/跨服/代理未验证。
- EXEMPT（online-mode 休眠/单机/LAN 豁免）的防顶号跳过与 Tab 放行仅代码逻辑（`isExemptLogin`/`isLockedPlayer`；`isLocked` 对 EXEMPT=false）与既有单测覆盖，未实机 LAN；热改配置使旧 EXEMPT 会话变受管的边界未验证/未处理（同 Forge）。
- 同 tick 内背包点击/交换等网络包仍非包层拦截（本次只补 Tab 补全与防顶号；既有 `Protection` 每 tick 清理 + `PlayerContainerEvent.Open` 取消保留）。
- 未重跑 scout 的旧 main/fail3/raw 全套 E2E（本次仅新增 hardening E2E；原 84 测试保留通过；旧快照为 `565B9100…`）；已请 scout-modern/verifier 用新 jar `e7371dd0…` 复测回归。

## 12. 2026-12-24 统一 UX 标准移植（当前最终状态）

> 依据 `main` 的 `docs/UX_STANDARD.md`（参考实现 `1.20.1-Fabric` HEAD `21e64c2`）；只移植设计/文案/交互，不改协议字节、表结构、API 语义与审计事件白名单，只改本 worktree `1.20.1-NeoForge`。
> 代码提交：`0288377` `feat(ux): port unified UX standard (reminders, AuthMe GUI, lock+resync, void isolation)`、`deca4e9` `fix(ux): avoid MixinTargetAlreadyLoaded on physical client (keep MultiPlayerGameModeMixin only)`（均已 push `origin/1.20.1-NeoForge`；本文档随后单独提交）。
> 最终 clean build 日志：`D:\Project\UniLogin-scratch\hardening-wip\build-neoforge-final-ux.log`（`BUILD SUCCESSFUL in 22s`）。最终 jar 23,942,427 B，SHA-256 `27f57a8a6e999ffa366b7a1f75643561013a351787d523beadbec59a9ae818dc`，4914 entries（含 `data/unilogin/dimension/void.json`、`dimension_type/void.json`、`client/mixin/MultiPlayerGameModeMixin.class`、两份 mixin 配置；**无** `MinecraftMixin.class`）；manifest `MixinConfigs: unilogin.mixins.json,unilogin.client.mixins.json` + `MixinConnector`。

### 12.1 实现对照（代码位置）

- **配置（`core/Config.java`、`ConfigLoader.java`）**：`protocol.chatReminderDisplay` 默认 `title`（`title`/`chat`）；`protocol.chatReminderIntervalSeconds` 沿用（默认 10；`0` 关闭周期提醒，仅保留首条引导）；`protocol.isolationMode` 默认 `lockdown`（`lockdown`/`void`）。三者 trim+小写归一化；非法值回退默认并记 `p.bad`（WARN；reload 时保留旧值）。`DEFAULT_JSON` 与生成配置均含两新键；reload 时 `AuthManager.onReminderConfigChanged` 重新 arm 提醒、`Protection.onConfigReloaded` 重评隔离模式（仅新/重锁回合生效，已在会话不迁移）。
- **纯逻辑类（新，无 MC 依赖，可单测）**：`core/client/ClientViewPolicy`（表单标题/Attempts 显示/截止时间只拉早/聊天引导键/交互锁/提醒显示/持久标题/登出聊天策略）、`core/client/ReminderStyle`（`0/1_000_000/0` 持久标题、20 tick 副标题刷新、10 色 teal→violet 渐变、剩余秒数）、`core/isolation/IsolationPolicy`（模式归一化、`effectiveMode` 与 safeSpawn/inventoryBackup 冲突回退、`voidSpot` 512 格网格 y=100、`returnDimension` 永不回 void）。对应 4 个测试类共 18 tests。
- **提醒（`AuthManager.sendChatGuide/sendReminder/reminderTitleComponent/...`）**：`title` 显示下发 `SetTitlesAnimation(0, 1_000_000, 0)` + 带粗体方括号 `[ Register ]`/`[ Login ]` 的逐字渐变标题 + 含命令与剩余秒数的副标题（每 20 tick 只刷副标题、不重发标题；秒数只减不重置）；认证成功/打开 GUI/踢出/清理时 `clearTitle`。`chat` 显示不发任何 title 包，按 interval 发单行提醒（`/register ... (Ns)` 或 `Please log in: /login <password> (Ns)`）；`interval=0` 仅首条引导。引导文案统一为 UTF/UX 标准短句（`Not registered. Use /register <password> <confirm>`；登录 `Please log in: /login <password>. [Window login]`；`missingSlash` 缩短）。`{guiButton}` 在兼容 CHAT 会话为可点击 `[Window login]`（`run_command=/login gui`），不兼容/纯原版为纯文本命令提示。所有成功提示由服务端 `finalizeAuthenticated` 统一发一条绿色（`&a`）确认（注册/登录/自动登录各一条），去掉重复/旧长句。
- **`/logout` 与重锁（`AuthManager.relockAfterLogout`）**：兼容 CHAT 会话只发**一条**单行消息 `Logged out. [Window login]`（点击 `/login gui`），不再叠加提醒/引导；不兼容会话发 `Logged out. /login <password> or /login gui`；GUI 模式不补聊天行（由 `OpenGui` 直接重开）。重锁时把 `s.form` 切回 `LOGIN`（**修复**：此前 `/logout` 后仍用 REGISTER 的标题/命令/表单；`/unregister` 仍回 REGISTER），按提醒配置重新 arm 持久 `[ Login ]` 标题或聊天提醒；`/login gui` 在 CHAT 重锁后立即 `clearTitle` 并下发 `ModeState(GUI,guiOpen=1)` + `OpenGui(LOGIN)`（携带实时剩余秒数，不重置截止时间）。
- **AuthMe 风格 GUI（`client/AuthScreen.java` 重写，约 650 行）**：标题仅为本地化表单名（Register/Login，无产品名/副标题）；两个密码框各配独立代码绘制的 20×20 眼睛图标按钮（`EyeButton extends Button`，无文字；消息/tooltip/朗读为本地化 Show/Hide password，状态各自独立）；Time left（整体 `authDeadline`）与 Attempts left（仅 LOGIN、真实服务端计数；`0xFF` 未知时隐藏）位于输入行下方、按钮上方；自适应布局包含 427×240（854×480 @ guiScale 2）紧凑档与 1280×720 宽松档；Esc 被吞掉（`shouldCloseOnEsc=false`）、Enter 提交、注册 Tab 切换、提交后清空密码、本地校验不扣次数。`ClientBootstrap`：Challenge 接受即 `authPending=true`，认证成功/踢出/不兼容/重置清除；`adoptOrClampDeadline` 只在首次 Challenge 采纳，旋转 Challenge/ModeState/OpenGui 的剩余秒只把截止拉早；`remainingAttempts` 用真实 `AuthResult`/Challenge 值更新；服务端失败 `onServerError` 清空并同步表单。
- **服务端交互锁 + 重同步（`mixin/ServerGamePacketListenerImplMixin`、`core/BlockResync`）**：锁定玩家在包层 HEAD 取消 `handlePlayerAction`（挖/放 START/ABORT/STOP/DROP/…）、`handleUseItemOn`、`handleUseItem`、`handleMovePlayer`、`handleInteract`、`handleContainerClick`、`handleContainerButtonClick`、`handleSetCreativeModeSlot`、`handlePickItem`、`handlePlayerCommand`；异常 fail-closed（记 ERROR + cancel）。被取消的方块动作对**动作玩家客户端**回发权威 `ClientboundBlockUpdatePacket`（action: 目标+上+下；UseItemOn: 点击块+点击面邻块+其六邻；容器/创造槽：`inventoryMenu.sendAllDataToRemote()+broadcastChanges()`），消除客户端预测 ghost 洞/幽灵方块。`onDisconnect` HEAD 调用 `AuthManager.onPreDisconnectRestore` 先恢复 void 隔离（见下）再让 vanilla 保存。
- **客户端交互锁（`client/mixin/MultiPlayerGameModeMixin`、`ClientBootstrap.isInteractionLocked`）**：`MultiPlayerGameMode` 的 `startDestroyBlock/continueDestroyBlock/destroyBlock/stopDestroyBlock/useItemOn/useItem/attack/interact/interactAt` 在 `ClientViewPolicy.interactionLocked(authPending, authenticated, incompatible, kickPending)` 为真时 HEAD 返回 false/`InteractionResult.FAIL`/取消，不触碰本地世界、不发 C2S 预测包；单机/其它服务器/EXEMPT/自动登录会话从不接受 Challenge，`authPending` 恒 false，完全不受影响。**真实客户端 dev 启动暴露**：`MinecraftMixin` 目标 `net.minecraft.client.Minecraft` 在 mod 构造注册 config 前已被加载 → `MixinTargetAlreadyLoadedException`（见 §12.4）；已删除该 mixin，仅保留覆盖全部本地交互入口的 `MultiPlayerGameModeMixin`（`destroyBlock` 等仍覆盖 `Minecraft.startAttack/startUseItem/continueAttack` 路径）。
- **void 隔离（`Protection.java`、`AuthManager.java`、`data/unilogin/dimension{,_type}/void.json`）**：`isolationMode=void` 时未认证回合在 `onLockStarted` 记录原维度/坐标/朝向/游戏模式，切 SPECTATOR 并传送至 `unilogin:void` 每 UUID 512 格网格、y=100 的空区域；认证成功、超时/踢出、`disconnect()`、管理踢出、关服、`onCleanup` 与 `onDisconnect` HEAD 均恢复原维度/锚点/非 spectator 游戏模式（`restoreFromVoid` 幂等）；`/logout` 重新进入同一点位；`onJoin` 对 playerdata 残留 void 的玩家 `rescueStaleVoid` 回主世界安全点。**修复**：`PlayerChangedDimensionEvent` 在 NeoForge 47.1.106 不可取消（旧 `onChangedDimension` 调 `setCanceled` 抛 `UnsupportedOperationException`，导致跨维 teleport 失败），改为可取消的 `EntityTravelToDimensionEvent` 门禁 + 本方传送 `allowTravel` 放行；`onChangedDimension` 仅作通知拉回锚点。`void` 与 `protection.safeSpawn`/`inventoryBackup` 同时开启时 `effectiveMode` 回退 `lockdown` 并 WARN（`IsolationPolicyTest` 覆盖）。`onServerStarting` 打印 `isolationMode=void: ...` 生效日志。
- **Mixin 分侧与门禁（`unilogin.mixins.json` / `unilogin.client.mixins.json` / `UniLoginMod` / `UniLoginMixinConnector` / `build.gradle`）**：`unilogin.mixins.json` 的 `mixins` 置空、两 server mixin 放 `"server"` 列表；新 `unilogin.client.mixins.json` 仅 `"client": ["MultiPlayerGameModeMixin"]`；构造函数与 connector 均按 `FMLLoader.getDist()` 门控（DEDICATED_SERVER 才注册 server 配置，CLIENT 才注册 client 配置）；manifest `MixinConfigs` 两份都列；`unilogin.refmap.json` 的 `mappings` 与 `data.searge` 补全所有 server 新 handler + client 9 个方法 SRG（`m_7502_` 等，来自 NeoForge 47.1.106 运行时 `.tsrg`/`javap` 核对）。
- **i18n**：10 语种 `assets/unilogin/i18n/*.json`（166 keys/语种）与 `lang/*.json`（97 keys/语种）按 UX 标准同步 14 个改稿 + 4 个新提醒 key；`ConfigI18nTest` 更新 key 数与 `chat.button.gui` 纯文本断言（`[Window login]`），全语种 key/占位符 parity 检查通过；`UxConfigTest` 锁定默认/大小写/非法回退/reload 语义。**注**：i18n 文件按原 1 空格缩进格式化，便于审阅。

### 12.2 自动化测试（实际执行）

```powershell
cd D:\Project\UniLogin-worktrees\1.20.1-NeoForge
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build --offline
```

结果：`BUILD SUCCESSFUL in 22s`；**109 tests / 0 failed / 0 errors**（15 个测试类）：原 84 个保留 + `LoginGuardLogicTest` 4 + `MixinWiringTest` 3（改写：server/client 分侧、common 为空、refmap 全部新 SRG、client 仅 `MultiPlayerGameModeMixin`、无 `MinecraftMixin`、connector 含 `getDist` 门禁）+ `ClientViewPolicyTest` 7 + `ReminderStyleTest` 4 + `IsolationPolicyTest` 4 + `UxConfigTest` 3。最终 jar `27f57a8a…`、23,942,427 B；`MixinConfigs` 含两份配置；jar 内 `data/unilogin/dimension`/`dimension_type` 与 `MultiPlayerGameModeMixin.class` 存在、无 `MinecraftMixin.class`。

### 12.3 最终 jar（`27f57a8a…`）上的 E2E（全部 `pass`，证据在 `D:\Project\UniLogin-scratch\hardening-e2e\logs\`）

| 套件 | 结果 | 证据目录 | 关键断言 |
| --- | --- | --- | --- |
| hardening（§11 防顶号+Tab） | **28/28** | `final-ux-hardening-20261224-110521` | 旧连接不被踢、两形态顶号登录阶段拒绝、锁定期 Tab 4 请求 0 响应、认证后 Tab 正常 |
| raw 协议 full（cross-e2e） | **23/23** | `runs\neoforge-20261224-110618` | Challenge/Hello/AuthSubmit 加解密、注册/登录/错误密码/旋转 nonce/Attempts 递减、向量/长度 |
| command main（cross-e2e） | **26/26** | `runs\neoforge-20261224-110706` | 聊天命令全流程（register/login/changepassword/logout/help/权限/占位符），含新 logout 文案仍通过 |
| UX `title`（默认配置） | **27/27** | `final-ux-title-20261224-110809` | 见下 |
| UX `chat`（`chatReminderDisplay=chat`, interval=2） | **10/10** | `final-ux-chat-20261224-110936` | 首条单行引导、2s 间隔单行提醒（gaps `[2000]`）、无任何 title 包、认证后停止、`/logout` 单行+按钮、登出后恢复提醒且仍无 title |
| UX `zero`（interval=0） | **3/3** | `final-ux-zero-20261224-111033` | 仅 1 条首引导、无 title/subtitle、`/logout` 后仅 1 行且无提醒/标题 |
| UX `ghost`（lockdown, interval=0, OP 观察者） | **14/14** | `final-ux-ghost-20261224-111128` | 见下 |
| UX `void`（`isolationMode=void`, 默认 title） | **12/12** | `final-ux-void-20261224-111220` | 见下 |
| UX `voidtimeout`（void + `authTimeoutSeconds=10`） | **4/4** | `final-ux-voidtimeout-20261224-111321` | 10s 超时踢出前先从 void 回主世界（客户端先收 `respawn overworld gm=0` 再收 `Login timed out (10s)`）；重连重新入 void 并正常注册返回主世界（不卡 void） |

- **title 证据**：首条 title 仅 `[ Register ]`（无 `UniLogin`、无 Login）、10 个不同 hex 渐变色（`#38bdf8`…`#a78bfa`）、`SetTitlesAnimation(fadeIn=0,stay=1000000,fadeOut=0)`、副标题 `/register <password> <confirm> · 60s` → 59 → 58 …（每秒递减、title 仅 1 次不重发）；注册成功仅 1 条绿色（`§a`）确认 + 立即 `clear_titles` 且之后 1.4s 无 title/subtitle；`/logout` 仅 1 条 `§aLogged out. §b[Window login]§r`（clickEvent `run_command:/login gui`）、无重复引导，随后 `[ Login ]` 标题与 `/login <password>` 副标题；`/login gui` → `ModeState(GUI,guiOpen=1)` + `OpenGui(form=1 LOGIN, remaining=53)` + `clear_titles`；错误密码 3 次：`remainingAttempts` 2→1→0、旋转 Challenge 的 `authTimeoutSeconds` 60→57→56（不重置）且 attempts 2→1、第 3 次 `KICK reason=25(ERR_TOO_MANY_ATTEMPTS)` + 断线文案 `Too many failed password attempts...`；GUI 打开期间无 title/subtitle 泄露。
- **ghost 证据**（OP 观察者 `OpGhost` 用 `/execute if block ... run tellraw` 独立读取世界真值；`/give GhostUser dirt 16` 在锁定期完成）：锁定期 `block_dig`/`block_place` 被服务端取消，客户端收到目标块+邻块权威 `block_change` 重同步；世界真值仍为 `grass_block`、上方仍 `air`（无幽灵方块/无掉落/无消耗）；认证后 `block_place` 成功（`OpGhost` 收到 `block_change`、`/execute if block ... dirt` 为真），生存模式 START+STOP 挖掉原 `grass_block`（世界真值 air、`OpGhost` 收到 block_change），GhostUser 断开重连 `/login` 后两处改动仍在（air + dirt 持久）。
- **void 证据**：入服后收到 `respawn(unilogin:void, gamemode=3 SPECTATOR)`，定位 `(224768.5, 100, 523264.5)`（y=100、x/z 落在 512 网格 +0.5）；void 内 title/subtitle 正常（`[ Register ]` 10 色、60s 倒计时）；`/register` 后回 `respawn(minecraft:overworld, gamemode=0)` + 锚点 `(4.5,-60,6.5)` 并清标题；`/logout` 单行+`[Window login]`、重新进入同一 `unilogin:void` 点位（spectator）且出现 `[ Login ]` 标题；`/login` 后再次回主世界锚点（gm=0）。服务端日志：`void isolation: VoidUser -> unilogin:void at (...) [return minecraft:overworld (4.5,-60.0,6.5) gamemode=SURVIVAL]`、`... returned to minecraft:overworld ...` 成对，无 `UnsupportedOperationException`/事件异常。`voidtimeout` 另见上表（含 `void isolation: VoidT returned to ...` 在 `lost connection: Login timed out` 之前）。

harness 说明：新 `hardening-e2e\client\ux-e2e.js`（6 场景，raw `minecraft-protocol` 1.68.0 + 真实 UniLogin 协议帧/加密提交；不依赖客户端 mod）；配置预设 `hardening-e2e\configs\{chat,zero,ghost,voi,timeoutvoid}\config.json`；`run-neoforge.ps1` 增 `-ConfigSource`、`-Scenario`、`-WriteOps`；为免与共享 `cross-e2e\servers\neoforge` 冲突，私有复制 `run-cross-private.ps1` 指向 `server-neoforge`/25696（raw 23、command 26 用它的输出）。ghost 场景需要 OP 观察者（`ops.json` 写 `OpGhost` 离线 UUID level 4，仅测试 scratch 服务器）。`ux-e2e.js` 像原版客户端一样对每个 `position` 包回复 `teleport_confirm`（否则服务端 `awaitingPositionFromClient != null` 会合法拒绝 `UseItemOn`——这是 1.20.1 原版行为，不是本 mod 回归）。所有配置预设仅改 `protocol` 的三两键，其余为默认；`title`/`hardening`/raw/command 用自动生成的默认配置。

### 12.4 真实 NeoForge 客户端启动/入服 smoke（dev `runClient`；无 GUI 截图）

证据目录：`D:\Project\UniLogin-scratch\hardening-e2e\logs\client-smoke-real-20261224-1102\`（`client-latest.log`、`client-console.log`、`server-stdout.log`、`first-run-console.log`、`first-run-crash-MinecraftMixin-fml.txt`）。

1. **首次尝试暴露 P0**：以 dev `gradle runClient --quickPlayMultiplayer 127.0.0.1:25696 --username UxClient --width 854 --height 480`（临时在本地 build.gradle 加 program args，未提交，已还原）启动 1.20.1 NeoForge 物理客户端；`UniLogin` 为 `ERROR` 状态并崩溃：`MixinTargetAlreadyLoadedException: Critical problem: unilogin.client.mixins.json:MinecraftMixin target net.minecraft.client.Minecraft was loaded too early`（Minecraft 在 mod 构造注册 client config 之前已加载；服务器日志同类属 `Mixing Server...` 正常）。`Minecraft` 级 `startAttack/continueAttack/startUseItem` 守卫因此不可用。
2. **修复**：删除 `client/mixin/MinecraftMixin.java`，client config/refmap/`MixinWiringTest` 同步为仅 `MultiPlayerGameModeMixin`（9 个交互方法仍覆盖全部本地预测入口）；重新构建后再次 `runClient`。
3. **修复后成功证据**：客户端 log `Selecting config unilogin.client.mixins.json` → `Preparing unilogin.client.mixins.json (1)` → **`Mixing MultiPlayerGameModeMixin from unilogin.client.mixins.json into net.minecraft.client.multiplayer.MultiPlayerGameMode`** → `UniLogin client 1.0.0 initialized (GUI + chat-command fallback)` → `Connecting to 127.0.0.1, 25696`；server log `UxClient[/127.0.0.1:62008] logged in with entity id 13 at (1.5, -60.0, 3.5)`、`UxClient joined the game`；客户端在未认证状态停留 60s 后由服务端正常 `Login timed out (60s)` 踢出，期间 client log 无 `ERROR/FATAL`/异常栈（仅正常资源/shader 警告）。这证明：物理客户端（dev）能加载 client mixin 配置并完成注入、客户端 mod 初始化、真实入服并保持未认证锁定/倒计时，且无 Mixin 崩溃。
4. **未验证**：CUA 读取 Minecraft 窗口在委派会话被拒（`APP_APPROVAL_UNAVAILABLE`；lead 确认审批不可用），故**没有 GUI 截图/点击**：AuthScreen 实际渲染、854×480 小窗布局、眼睛按钮点击、Time left/Attempts left 显示、键盘输入、`/login gui` 后 re-open 等未在真实客户端视觉/交互验证；真实客户端的交互锁（`MultiPlayerGameModeMixin` 生效）只以“mixin 已应用 + 无异常”佐证，未做“锁定期点击无效/认证后生效”的实机行为断言；生产 jar（非 dev）客户端也未启动（dev 用构造器注册，生产由 manifest `MixinConfigs` 加载两份配置；manifest 已核对，但未实机）。

### 12.5 未验证 / 限制（UX 范围，诚实标注）

- 真实客户端 GUI 的视觉/交互（上述 §12.4）；`ClientViewPolicy`/`ReminderStyle`/布局计算有单测，AuthScreen 仅编译 + dev 客户端启动（未点开验证）；854×480 不能截图证明无重叠/截断。
- `isolationMode=void` 的冲突回退（void + safeSpawn/inventoryBackup → lockdown + WARN）只有 `IsolationPolicyTest` 单测，未做 E2E；`void` 与 `inventoryBackup`/`safeSpawn` 同开时的真实运行未测。
- 崩溃/强杀遗留 `unilogin:void` playerdata 的 `rescueStaleVoid` 路径未做 E2E（已实测的是超时踢出与绑定 `onDisconnect` 的恢复；`onJoin` rescue 仅代码 + 单测覆盖 `returnDimension`，未强杀服务器验 playerdata）；管理员 `/unilogin` 踢人/封禁/关服路径的 void 恢复未逐条 E2E。
- 方块 resync 已由 ghost E2E 观察 `block_change`；`BlockResync.inventory`（容器/创造槽/背包菜单 `sendAllDataToRemote+broadcastChanges`）未在 ghost 场景直接断言物品/槽位同步（容器点击包仍由 Mixin 取消 + 周期 `closeContainer` 兜底）。
- `chatReminderDisplay=chat` 以 2s 间隔预设实测；默认 10s 间隔的聊天提醒未等满 10s（默认 `title` 模式已实测）；`chatReminderIntervalSeconds=0` 已实测不提醒。
- 真实客户端上的交互锁行为、真实客户端 `/logout`→GUI 重开、真实客户端 title 显示、void 维度中的真实客户端渲染均未实机（raw 层已验证包与逻辑；dev 客户端 only reach login screen/auth timeout）。
- 本次只改 `1.20.1-NeoForge`；未改协议/表/API/审计白名单/其他分支；UX 标准里的多语言文案按 10 语种同步，未新增语种。

### 12.6 复现（最终 jar）

```powershell
$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
$jar='D:\Project\UniLogin-worktrees\1.20.1-NeoForge\build\libs\UniLogin-1.0.0-1.20.1-NeoForge.jar'
$h='D:\Project\UniLogin-scratch\hardening-e2e'
# 旧 hardening 28
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label final-ux-hardening -ClientScript "$h\client\hardening-e2e.js"
# UX 各场景（title 默认；其余用预设）
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label final-ux-title -ClientScript "$h\client\ux-e2e.js" -Scenario title
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label final-ux-chat -ConfigSource "$h\configs\chat" -ClientScript "$h\client\ux-e2e.js" -Scenario chat
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label final-ux-zero -ConfigSource "$h\configs\zero" -ClientScript "$h\client\ux-e2e.js" -Scenario zero
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label final-ux-ghost -ConfigSource "$h\configs\ghost" -WriteOps -ClientScript "$h\client\ux-e2e.js" -Scenario ghost
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label final-ux-void -ConfigSource "$h\configs\voi" -ClientScript "$h\client\ux-e2e.js" -Scenario void
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label final-ux-voidtimeout -ConfigSource "$h\configs\timeoutvoid" -ClientScript "$h\client\ux-e2e.js" -Scenario voidtimeout
# raw 23 / command 26（私有 runner，不碰共享 cross-e2e servers）
powershell -File "$h\run-cross-private.ps1" -Server neoforge -Jar $jar -Scenario full -ClientScript 'D:\Project\UniLogin-scratch\cross-e2e\client\unilogin-e2e.js'
powershell -File "$h\run-cross-private.ps1" -Server neoforge -Jar $jar -Scenario main -ClientScript 'D:\Project\UniLogin-scratch\cross-e2e\client\command-e2e.js'
```

## 13. 2026-12-25 新标准 retrofit：actionbar、默认 void+硬冻结、防 spectate / join 泄漏（当前最终状态）

> 依据 `main` 最新 `docs/UX_STANDARD.md`（2026-12-25 修订，副本见 `docs/UX_STANDARD.md`，含“最小标题=actionbar”“默认 void / 完全锁移动 / 仅 datapack 维度”）；参考 `1.20.1-Fabric` task-69/71/73/76（actionbar、late locale、默认 void + 硬冻结、P0 SpectatorTeleport / P1 join→void 泄漏修复）。只改本 worktree `1.20.1-NeoForge`；协议字节/表/Schema/API/审计白名单不变。
> 提交：`218fb37`（actionbar/默认 void/硬冻结/安全）、`02ab7ed`（客户端本地冻结改用 `MovementInputUpdateEvent`，在 `Input.tick` 之后清零）；文档随后单独 commit 并 push。最终 clean build 日志 `D:\Project\UniLogin-scratch\hardening-wip\build-task79-final2.log`。
> **最终 jar**：`build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar`，23,955,847 B，SHA-256 `1531d7681d4596bfc646c830a54f49f4b1c17d2d2c034613cf7827f60a8d8502`（mtime 2026-12-25 04:31:28）；**115 tests / 0 failed**（`BUILD SUCCESSFUL in 12s`）。

### 13.1 实现

- **默认 `isolationMode=void`（`Config.java`/`ConfigLoader.java`/`IsolationPolicy.java`）**：`Config.isolationMode` 与 `DEFAULT_JSON` 默认 `"void"`；`normalizeMode` 仅显式 `"lockdown"` 保留 lockdown，缺失/空/非法/其它值归一化为 `void`；非法值 `p.bad("protocol.isolationMode")` → WARN/回退 void（reload 保留旧值规则不变）。显式 `lockdown` 完整保留（见 13.3 lockdown/ghost）。`IsolationPolicy.DEFAULT_MODE=void`。`void` 仍只由 datapack JSON（`data/unilogin/dimension/void.json` + `dimension_type/void.json`）声明，**没有 Java 维度注册/原版维度替代**；`void` 与 `safeSpawn`/`inventoryBackup` 冲突仍回退 lockdown+WARN。
- **actionbar（`AuthManager`、`ReminderStyle`）**：新增 `ClientboundSetActionBarTextPacket` 发送 `unilogin.reminder.actionbar`（`&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}`；zh `剩余时间：N 秒 · 剩余次数：N`）；`sendPersistentTitleStart` 发 `TitleFade(0,1_000_000,0)+Title+命令 Subtitle+Actionbar`，之后每秒**只**重发 actionbar（`ACTIONBAR_REFRESH_MS=1000`，`titleSeconds/titleAttempts` 去重）；副标题**仅命令**（`/register <password> <confirm>`、`/login <password>`，无秒数/次数）；`sendReminder`/`tickSession` 在秒数或真实 `remainingAttempts` 变化时**立即**刷新（不等 1s 定时器；实测错密 278ms/275ms 内 actions 2→1）；`clearTitle` = `ClearTitle(true)` + 空 overlay（auth/GUI/`/logout`→GUI/display=chat/interval=0/踢出）；`remainingAttemptsForDisplay` 把 0xFF/越界显示为 0；`titleSeconds/titleAttempts` 清理；Start 时 `attempts` 用真实 `s.remainingAttempts`（Register 也显示 3）。`display=chat`/`interval=0` 路径不变（不 title/actionbar）。
- **i18n（167 keys）**：10 语种 `i18n/*.json` 从 Fabric 同步为 167 keys（新增 `unilogin.reminder.actionbar`；`subtitle.register/login` 去秒数），`lang/*.json` 同步这 3 个 key（98 keys）；`ConfigI18nTest` 更新计数并断言 en/zh actionbar 精确值、en plain `Time left: 59s · Attempts left: 3`、所有 10 语种 subtitle 不含 `{seconds}`。
- **迟到 ClientSettings / 语言切换（`AuthManager.refreshLocale`、Mixin `handleClientInformation` RETURN）**：更新 `s.locale` 后若为未认证 CHAT + title 显示 + 已显示标题 + 提醒启用，则 `sendPersistentTitleStart` **整组**重发 title+subtitle+actionbar（新 locale），不重置 `authDeadline`/attempts，不重发 guide/聊天；nohello 客户端在 grace 前收到 settings 时，随后首次 title 直接用新 locale。`/logout` 重锁、认证成功清理等同时清/重显 actionbar；nohello 在 `/logout` 后不再多发第二条初始 guide（修复：tick 的 grace 分支尊重 `suppressNextChatGuide`、relock 置 `graceDelivered=true`）。
- **默认 void 的完全锁移动（服务端）**：`Protection.enforce` 每 tick 对 void 冻结用 `IsolationPolicy.movedBeyond(..., 1e-4)`（任何轴 >0.0001 立即 `teleportToAnchor`，无 250ms 节流）；新 `onLockedLook`（look-only 包放行并同步 anchor yaw/pitch，不重置视角）与 `onLockedMove`（位置包在 Mixin 取消后，void 模式立即 `connection.teleport(anchor, yaw, pitch)` + 零 velocity/fall/onGround，保留来包朝向；lockdown 仍走旧 tick 路径）；`handleMovePlayer` 改为：`hasPosition()` 才取消并回锚，否则让 look-only 过 vanilla；`MovementFrozen` 逻辑入 `IsolationPolicy.movementFrozen`。`allowTravel` 门禁、void 恢复/救援、`/logout` 重进同 UUID 点、`/login gui` 留在 void、auth 回原锚点/gm 等沿用并复验。
- **安全：join→void 0 泄漏（`AuthManager.onConnectionCreated/shouldFilterPreVoidOutbound`、`core/isolation/LockedPacketFilter`、Mixin 构造器 RETURN + `send(Packet)` HEAD）**：`ServerGamePacketListenerImpl` 构造器返回时（`placeNewPlayer` 发送 login/world 包之前）为「非 exempt + void 实际可用 + void 维度已加载」的新连接加 pre-void gate；`send(Packet)` HEAD 对该 gate 玩家丢弃**除明确 allow-list 外的所有 `net.minecraft.network.protocol.game.*` outbound**（`LockedPacketFilter`：allow login/custom payload/keepalive/ping/chat/title/subtitle/actionbar/inventory/recipe/tags/command tree/abilities/health/experience/player-info/time/tab/effects 等；drop 全部 chunk/light/block/entity/particle/sound/map/sign/camera/**position**/**respawn**/spawn-position/chunk-center/world-border/bundle/combat 等）。进入 void 时在 `setGameMode/teleportTo` 之前置 `isolationVoidActive=true`+anchor，filter 立即放行 Respawn/Position/void chunk；episode 开始（或 exempt/拒绝/断开/auth）消费 gate，之后永不再过滤。显式 lockdown 或 void 缺失/失败不加 gate（no filter）。**实测：void 前 0 chunk、0 spawn、0 position；void 本身正常收到 109 chunks（join 正常）**；login 包仍为 `minecraft:overworld`（login dimension 名不是坐标/地形泄漏）。
- **安全：C2S deny-by-default（`ServerGamePacketListenerImplMixin` 新增 31 个 `@Inject`、`IsolationSecurityPolicy` 纯策略表）**：P0 `handleTeleportToEntityPacket`（`ServerboundTeleportToEntityPacket` = Fabric `SpectatorTeleportC2SPacket`）已 HEAD 取消；并拒绝 `handlePlayerInput`、`handleMoveVehicle`、`handlePlayerAbilities`、recipe book seen/settings、seen advancements、command block/minecart、rename item、beacon、structure block、jigsaw block/generate、select trade、edit book、entity/block NBT query、resource-pack response、paddle boat、pong、set carried item、chat ack、animate/swing、client command、container close、place recipe、sign update、change/lock difficulty、chat session update；原有 Tab/action/use/interact/container/creative/pick/player-command 守卫保留。最小 allow：`AcceptTeleportation`、`KeepAlive`、`ClientInformation`（locale 刷新）、`CustomPayload`（UniLogin auth/握手，按 Fabric 参考保留）、`ChatCommand`（白名单命令守卫）、`Chat`（`ServerChatEvent` 守卫）、`CommandSuggestions`（Tab 守卫）。`onDisconnect` HEAD 仍先恢复 void。`IsolationSecurityPolicy` 用 NeoForge 类名列出 deny/allow 与 pre-void allow/drop 样本，3 个单测断言 spectate 在 deny、allow/deny 不相交、pre-void 集合不相交。
- **客户端本地移动冻结（`ClientBootstrap.Events.onMovementInput`，Forge `MovementInputUpdateEvent`）**：**没有**用 `LocalPlayer`/`Minecraft` Mixin（真实 dev 启动发现这两类在 mod 构造前已加载 → `MixinTargetAlreadyLoadedException`；见 13.4）。改为监听 Forge `MovementInputUpdateEvent`——该事件在 `LocalPlayer.aiStep()` 内、`this.input.tick(...)` **之后**、`travel()/super.aiStep()` 消耗输入之前触发（源码 1.20.1：`input.tick(...)` → `ForgeHooksClient.onMovementInputUpdate(this, input)`）。事件中当 `ClientBootstrap.isInteractionLocked()` 为真时清零 `Input` 的 `leftImpulse/forwardImpulse/up/down/left/right/jumping/shiftKeyDown`、`setDeltaMovement(0)`、`resetFallDistance`、`setSprinting(false)`；因此 KeyboardInput 不会在清除后重新填充输入（规避 lead 提醒的 Fabric HEAD-of-tick 失效模式）。鼠标 look 不经过 aiStep input；GUI/chat 不受影响；认证/EXEMPT/单机/其它服不锁。客户端 Mixin 仍仅 `MultiPlayerGameModeMixin`（9 交互入口）。**实测 dev 客户端日志打印 `UniLogin client: local movement freeze active (input cleared after Input.tick)`；按住 W 2s 的实际位移未用机器人测（§13.5）。**
- **构建/Mixin 配置**：client config `client` = `[MultiPlayerGameModeMixin]`（refmap 去掉 LocalPlayer）；server refmap 共 45 个 handler（原 12 + 新增 31 + `send`/`handleClientInformation`），`send` 用无描述符 `method="send"` 以便 refmap 重映射到 `m_9829_`（带描述符时 Mixin 未重映射导致启动失败，已修）；`MixinWiringTest` 同步断言。

### 13.2 自动化测试（实际执行）

`cd D:\Project\UniLogin-worktrees\1.20.1-NeoForge; $env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; .\gradlew.bat clean build --offline` → `BUILD SUCCESSFUL in 12s`；**115 tests / 0 failed**（109 + 新增 6：`IsolationPolicyTest` 5（原 4 + hardFreeze/preVoid 1）、`ReminderStyleTest` 6（原 4 + actionbar attempts/late locale 2）、`IsolationSecurityPolicyTest` 3）。`UxConfigTest` 3 更新为默认 void/显式 lockdown/非法回退 void/缺省 void/生成与 reload；`ConfigI18nTest` 更新 167 keys + actionbar/subtitle 断言；`MixinWiringTest` 3 更新为 client 1 个 mixin + server 45 项 refmap + 新 handler 字节码。最终 jar 见上（23,955,847 B，`1531d768…`）。

### 13.3 E2E（真实 NeoForge 47.1.106 服 + raw 1.20.1（protocol 763）客户端；`minecraft-protocol 1.68.0`，无 UniLogin 客户端 Mod；RCON 25697 读服务端真值）

> jar `87ce4bce31485f2c0d1a78de157e5d488b57f159d86a51d4a15833996d12ba92` 是 commit `218fb37` 的 clean build（server 逻辑与最终 `02ab7ed` 相同；仅客户端本地冻结实现、client mixin/refmap/测试不同）；下列 13.3 表除特别注明外均在该 jar 上实测。随后最终 jar `1531d768…` 另复验 `f2-*`（join/spectate/hardening）见下。

| 套件 | 结果 | 证据目录（`hardening-e2e\logs\`） | 关键断言 |
| --- | --- | --- | --- |
| UX2 `join`（默认 void、nohello） | **32/32** | `t79f-join-20261225-041522` | 见下 |
| UX2 `attempts`（默认 void、CHAT） | **5/5** | `t79f-attempts-20261225-041616` | 见下 |
| UX2 `spectate`（默认 void、P0 攻击） | **8/8** | `t79f-spectate-20261225-041715` | 见下 |
| UX2 `lockdown`（显式 lockdown） | **5/5** | `t79f-lockdown-20261225-041817` | 见下 |
| UX `title`（hello CHAT、默认 void、GUI 重开） | **32/32** | `t79f-uxtitle-20261225-042138` | 见下 |
| UX `ghost`（显式 lockdown，OP 观察者） | **14/14** | `t79f-ghost-20261225-042249` | 旧 ghost 保护回归：锁定期挖/放取消+resync、真值不变、认证后可挖放+重连持久 |
| hardening（防顶号+Tab） | **28/28** | `t79f-hardening-20261225-041359` | 旧 28 项全保留（默认 void 下） |
| raw 协议 full | **23/23** | `runs\neoforge-20261225-041931` | 旧协议/加密/Attempts/旋转/注册登录全流程 |
| command main | **26/26** | `runs\neoforge-20261225-042035` | 旧聊天命令全流程（含中文/英文 logout 文案仍过） |
| UX `chat`/`zero`/`void`/`voidtimeout`（旧套件） | **10/10, 3/3, 12/12, 4/4** | `t79-chat-1-20261225-040851`、`t79-zero-1-20261225-040952`、`t79-void-1-20261225-041111`、`t79-voidtimeout-1-20261225-041213` | 跑在 `da69b94b…`（同一源码 `218fb37` 的 incremental 产物；仅 jar 时间戳不同）；chat/0/title/void/超时重连回归 |

- **UX2 join 32/32 细节**：默认（无 preset）nohello 客户端：`respawn(unilogin:void, gamemode=3)`；**void respawn 前 chunks=0、spawns=0、positions=0**；全程（认证前）overworld chunks=0/spawns=0/positions=0；首（也是唯一）position 即期望网格点 `(-274431.5,100,110592.5)`；void 自身收到 `109` chunks（join 正常）；RCON `dim=unilogin:void, gm=3, pos=expected, motion=0`。title `[ Register ]`；subtitle 精确 `/register <password> <confirm>`（无 seconds）；actionbar `Time left: 59s · Attempts left: 3`，raw 含 `§7`/`§6§l`（灰标签/金色粗体数字）；actionbar 秒数 59→58 递减；look-only（`look` 37/11）不产生 position/不重置；位置包（+12,+5,-8, yaw37 pitch11）**立即**回包 anchor 且 yaw=37/pitch=11 保留；burst 10×60ms → 10 个 immediate snap 全回 anchor；RCON motion=0。迟到 `settings locale=zh_cn`：title 刷新 `[ 注册 ]`、subtitle `/register <密码> <确认密码>`、actionbar `剩余时间：56 秒 · 剩余次数：3`，秒数从 58→56 继续（未回 60）；随后 `/register` 成功 → overworld gm0、返回**原始锚点** `(0.5,-60,-3.5)`（server log `[return minecraft:overworld (0.5,-60.0,-3.5) gamemode=SURVIVAL]`，不是 void 点），`clear_titles` + 空 actionbar；认证后移动 (+1.5,+1) 被服务端接受（RCON 到 (2,-60,-2.5)，无 snap）；`/logout` → 回同 UUID void 点 `(-274431.5,100,110592.5)` gm3、仅一条 `已登出。 /login <密码>` 行（无重复 guide）、`[ 登录 ]` + `/login <密码>` + `剩余时间：60 秒 · 剩余次数：3`；`/login` 从冻结 void 回 overworld 到 logout 位置并解锁；再次清空 title/actionbar。
- **attempts 5/5 细节**：注册→`/logout`（Login 表单）后 actionbar `Attempts left: 3`；三次错密（CHAT 命令）分别在 278ms / 275ms 内出现 `Attempts left: 2` / `Attempts left: 1`（不等 1s 定时器）；第三次错密前显示 1，随后收到 `KICK` reason=25 `ERR_TOO_MANY_ATTEMPTS` + `Too many failed password attempts...` 断线；无 attempt=0 的 actionbar（标准：踢出后清空）。
- **spectate 8/8 细节**（A 未认证 void SPECTATOR；B 已认证 overworld 目标）：单发 `spectate(B.uuid)` 后 1.6s：新增 chunks=0/spawns=0/respawns=0/positions=0、overworld chunks=0，RCON A 仍 `unilogin:void` gm3 在 anchor。30 连发（40ms 间隔）+ 并发 RCON 采样：新增 chunk/spawn/respawn/position 全 0、overworld chunk 0、所有 RCON 样本 dim=void/gm=3；A 仍 anchor。`abilities` C2S 被拒：位置/状态不变。之后 `/register` 仍成功回 overworld gm0；B 保持 online overworld 不变。=> 审计 P0 `SpectatorTeleport` 已在 NeoForge 阻断，0 泄漏。
- **lockdown 5/5 细节**（preset `isolationMode=lockdown`）：无 void respawn、chunks+position 正常（overworld）、RCON overworld；title/actionbar 正常（attempts=3）；`/register` 后保持 overworld gm0 且移动被接受（RCON 到 moved）；`/logout` 仍 overworld（无 void respawn）并重显 Login title。旧 `ghost` 14/14 同配置下完整通过。
- **UX title 32/32 细节**（hello CHAT、默认 void）：title `[ Register ]` 10 色渐变 + fade 0/1e6/0；副标题仅命令；actionbar `Time left: 60s · Attempts left: 3` 秒数递减、title 仅 1 次不重发；注册成功 1 条 `§a` 确认 + clear_titles + 空 actionbar，之后 1.4s 无 title/subtitle/非空 actionbar；`/logout` 1 条带 `[Window login]` clickable（`/login gui`）行、无重复 guide、`[ Login ]` 标题 + `/login <password>` 副标题 + actionbar attempts 3；`/login gui`（void 中）→ `ModeState(GUI,guiOpen=1)+OpenGui(LOGIN)`、`clear_titles`+空 overlay、GUI 打开期间无非空 actionbar/无新 title；随后 AuthSubmit 错密 3→2→1→kick25（AuthResult attempts 2,1,0 + kick reason 25）且旋转 Challenge 的 `authTimeoutSeconds` 60→57→56 不重置；全程 title 计数不增。

**最终 jar `1531d768…` 复验**（`02ab7ed` clean build，客户端本地冻结改为事件；server 代码同 `87ce4bce`）：`f2-join-20261225-043141` **32/32**、`f2-spectate-20261225-043251` **8/8**、`f2-hardening-20261225-043404` **28/28**（汇总 `D:\Project\UniLogin-scratch\hardening-e2e\logs\final2-summary.log`）——最终 jar 的默认 void/actionbar/zh/冻结/0 泄漏/spectate/防顶号+Tab 均再次全过。

### 13.4 真实 NeoForge 客户端 smoke（dev `runClient`；无 GUI 机器人）

证据：`hardening-e2e\logs\client79-smoke-real-20261225-0430\`（`client-latest.log`、`client-console.log`、`server-stdout.log`）；更早的失败证据：`client79-smoke-server.log` / `client79-smoke-console.log`（04:25，LocalPlayerMixin 崩溃）。

1. **LocalPlayerMixin 不可用（真客户端 P0）**：给客户端本地移动冻结加 `LocalPlayerMixin(@Mixin(LocalPlayer.class), aiStep HEAD)` 后，dev `runClient` 崩溃：`MixinTargetAlreadyLoadedException: Critical problem: unilogin.client.mixins.json:LocalPlayerMixin target net.minecraft.client.player.LocalPlayer was loaded too early`（`Setting user` 在 mod 构造/配置准备之前加载了 LocalPlayer；与此前 MinecraftMixin 同类；生产 jar 的 manifest `MixinConfigs` 会提前准备配置，但 dev 客户端不能）。⇒ 已**删除** `LocalPlayerMixin`（未提交最终保留），client mixin 仍只有 `MultiPlayerGameModeMixin`。
2. **替代实现**：`MovementInputUpdateEvent`（`ClientBootstrap.Events.onMovementInput`，见 13.1）——Forge 在 `LocalPlayer.aiStep()` 的 `input.tick(...)` 之后调用它；我们在事件里清零 input/速度。故不存在「HEAD 清除 → KeyboardInput.tick 重新填充」问题（lead 提醒的 Fabric 失效模式）；代码路径已由真实 dev 客户端日志确认触发（下一项）。
3. **最终实现 dev 客户端证据**：`runClient --quickPlayMultiplayer 127.0.0.1:25696`（临时 build.gradle programArgument，未提交，已还原）：客户端日志 `Mixing MultiPlayerGameModeMixin from unilogin.client.mixins.json into net.minecraft.client.multiplayer.MultiPlayerGameMode`、`UniLogin client 1.0.0 initialized`、`Connecting to 127.0.0.1, 25696`、**`UniLogin client: local movement freeze active (input cleared after Input.tick)`**（说明锁定态 `MovementInputUpdateEvent` 在真实客户端被调用并执行清零）；无 Mixin 崩溃/ERROR。服务端：`UxDev joined the game`，`void isolation: UxDev -> unilogin:void at (-111103.5,100.0,495616.5)`（默认 void 在真实客户端入服即生效）。GUI 视觉/点击仍未验证（CUA 不可用）。
4. **未实测的客户端行为**：未装机器人/无按键注入，**没有实测按住 W/A/S/D/SPACE/SHIFT/疾跑 1–2s 的真实客户端位置位移**（本地预测冻结由事件调用时机 + 日志证明，服务端回锚/冻结由 raw 证明）；生产 jar（非 dev）客户端未启动；真实客户端 GUI/挖放/`/login gui` 点击未验证。

### 13.5 未验证 / 限制（task-79，诚实标注）

- 真实客户端按键位移（按住 W 等）未实测（无 NeoForge AutoClient/机器人、CUA `APP_APPROVAL_UNAVAILABLE`）；本地冻结依 `MovementInputUpdateEvent` 在 `Input.tick` 后触发 + 日志确认，属机制+日志证据，非位移计量。若后续真客户端机器人复测发现异常，应先检查该事件监听是否被其它 mod 取消/绕过。
- 生产 jar 客户端未启动（dev 用构造器/初始化注册 client mixin；生产由 manifest `MixinConfigs` 加载；manifest 已核对）。`LocalPlayer`/`Minecraft` 类不可作为物理客户端 Mixin 目标（dev 过早加载）；`MultiPlayerGameModeMixin` + `MovementInputUpdateEvent` 是当前两条客户端防线。
- `send` outbound filter 仅覆盖 1 参 `send(Packet)`（`teleport`/chunk/entity 等所有 1 参调用；2 参 `send(Packet, PacketSendListener)` 只用于带 listener 的聊天/断线路径，不携带世界数据；`Connection.send` 直接调用若存在未覆盖）；filter 期间 `ClientboundBundlePacket` 整体丢弃（其内层不会到达客户端）。`ClientboundLoginPacket` 仍显示 `minecraft:overworld` 维度名（非地形/坐标/实体泄漏）。
- `CustomPayload` C2S 对锁定玩家按 Fabric 参考**放行**（`unilogin:auth` 需要；其它 mod 通道不在本服测试范围）；`KeepAlive`/`AcceptTeleportation`/`ClientSettings`/`ChatCommand`(白名单)/`Chat`(ServerChatEvent 守卫)/`CommandSuggestions`(Tab 守卫) 放行。其它未列出的 C2S 未逐个注入（1.20.1 `ServerGamePacketListenerImpl` 共 53 个 handle，本分支覆盖/放行如上；`handleCustomPayload` 为设计放行）。
- `isolationMode=void` + `safeSpawn`/`inventoryBackup` 冲突回退 lockdown+WARN 只有 `IsolationPolicyTest` 单测，未 E2E；`safeSpawn`/`inventoryBackup` 开启时 pre-void gate 不加（走 lockdown 原行为），未实测该组合。
- 崩溃/强杀遗留 `unilogin:void` playerdata 的 `onJoin rescueStaleVoid` 未 E2E（超时踢出的 void 恢复链已测；`voidtimeout` 4/4）；管理员 kick/ban/关服路径的 void 恢复未逐条 E2E；`BlockResync` 容器/背包菜单同步未逐包断言（ghost 14/14 验证方块 resync）；`display=chat` 默认 10s 间隔未等满（2s preset 测）；i18n 只覆盖 10 语种（新增 key 全语种）；`/login gui` 仅 hello 兼容客户端（`ux title` 32/32），nohello/vanilla 不打开 GUI（预期）。
- 真实客户端 `/login gui`、title/actionbar 渲染、void 画面清洁度/实体数（raw 证 chunks/entities 为 0 泄漏 + RCON 位置，未截图）；CUA 不可用。
- 本轮只改 `1.20.1-NeoForge`；未改协议/表/API/审计/其它分支；`docs/UX_STANDARD.md` 为 main 最新副本（不改原文）。

### 13.6 复现（task-79）

```powershell
$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
$h='D:\Project\UniLogin-scratch\hardening-e2e'; $jar='D:\Project\UniLogin-worktrees\1.20.1-NeoForge\build\libs\UniLogin-1.0.0-1.20.1-NeoForge.jar'
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t79f-join -Scenario join -ClientScript "$h\client\ux2-e2e.js"
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t79f-attempts -Scenario attempts -ClientScript "$h\client\ux2-e2e.js"
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t79f-spectate -Scenario spectate -ClientScript "$h\client\ux2-e2e.js"
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t79f-lockdown -ConfigSource "$h\configs\lockdown" -Scenario lockdown -ClientScript "$h\client\ux2-e2e.js"
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t79f-uxtitle -Scenario title -ClientScript "$h\client\ux-e2e.js"
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t79f-ghost -ConfigSource "$h\configs\ghost" -WriteOps -Scenario ghost -ClientScript "$h\client\ux-e2e.js"
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t79f-hardening -ClientScript "$h\client\hardening-e2e.js"
powershell -File "$h\run-cross-private.ps1" -Server neoforge -Jar $jar -Scenario full -ClientScript 'D:\Project\UniLogin-scratch\cross-e2e\client\unilogin-e2e.js'
powershell -File "$h\run-cross-private.ps1" -Server neoforge -Jar $jar -Scenario main -ClientScript 'D:\Project\UniLogin-scratch\cross-e2e\client\command-e2e.js'
```

> runner 现对 scratch `server-neoforge` 启用本地 RCON（25697/临时密码，仅测试）；`ux2-e2e.js` 用 `audit-lib.js`（复制自 security-audit）读客户端包 + RCON 服务端真值；所有测试账号/密码均为一次性 scratch 数据，不入库。

## 14. 2026-12-25 task-94：`/logout` 重锁主动清除 Team / Scoreboard / BossBar，对齐 Fabric task-91

> 背景：`client-e2e` 真客户端在 1.20.1-Fabric 发现，`/logout` 重锁只移除他人 player list、过滤新包并不会清除客户端**已收到**的 Team/Scoreboard(sidebar)/BossBar 元数据；Fabric `bbc946f` 的 `clearScoreboardTeamBossBarForLocked` 已修复。本分支按同一模型补齐（并同时移植 Fabric task-82 的 locked-info 过滤 + auth resync，否则“初始 locked 无 meta / locked 时 B 改分改色无新包 / login 恢复”无法成立）。
> 代码提交：`bcaa6f6` `fix(security): clear team/scoreboard/bossbar metadata on relock and filter locked info`（已 push）；文档随后提交。
> **最终 clean build jar**：`build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar`，23,960,778 B，**SHA-256 `5f238b36387ebeb9c0a7299468112e18787ed8e0840662ed0d7fdc7c7ef90173`**（mtime 2026-12-25 05:14:29）；`BUILD SUCCESSFUL in 17s`，**115 tests / 0 failed**（`build-task94-final.log`）。

### 14.1 实现（`AuthManager`、`Protection`、`LockedPacketFilter`、`ServerGamePacketListenerImplMixin`）

- **locked-info 过滤（Fabric task-82）**：`AuthManager.shouldFilterLockedInfo(player)` 在 void 可用/维度加载、会话存在、未 CLOSED、未 `isolationVoidFailed`、状态 UNAUTHENTICATED/AUTHENTICATING 时为真（整个锁定 void 回合：pre-void 加入窗口 + void 内；显式 lockdown/EXEMPT/auth 后不启用）。`send(Packet)` HEAD：`lockedInfo = shouldFilterLockedInfo || shouldFilterPreVoidOutbound`（后者覆盖 session 创建前的构造器早 gate，故 `placeNewPlayer` 在 `PlayerLoggedInEvent` 前发出的 player-list / scoreboard / team / bossbar 也全部被处理——**初始 locked 无 meta**）。
  - `ClientboundPlayerInfoUpdatePacket` 逐 entry 改为 **self-only**（混合 self+other 时取消原包并重发 `new ClientboundPlayerInfoUpdatePacket(EnumSet.copyOf(actions), List.of(player))`；仅 others 时整包取消）；`ClientboundPlayerInfoRemovePacket` 同理只保留 self。
  - 丢弃 `LockedPacketFilter.LOCKED_INFO_DROP`：`ClientboundBossEventPacket`、`ClientboundPlayerChatPacket`、`ClientboundDisguisedChatPacket`、`ClientboundCustomChatCompletionsPacket`、`ClientboundPlayerCombatKillPacket`、`ClientboundTabListPacket`、`ClientboundSetDisplayObjectivePacket`、`ClientboundSetObjectivePacket`、`ClientboundSetScorePacket`、`ClientboundSetPlayerTeamPacket`。
  - `LockedPacketFilter.isOtherPlayerJoinLeaveMessage`：`ClientboundSystemChatPacket` 的 `TranslatableContents` key 为 `multiplayer.player.joined/left/joined.renamed` 时丢弃（UniLogin 自己的 system chat 不受影响）。
  - `Session.isolationListSyncBypass` + `isIsolationListSyncBypass`：仅服务端主动发送 hide/clear/resync 时绕过 locked-info 检查；其余时间新元数据仍被丢弃。
- **`/logout` 主动清除（Fabric task-91 `clearScoreboardTeamBossBarForLocked`）**：`relockAfterLogout` 在 `protection.onLockStarted` 之后调用 `hideOtherPlayersInList(p)`（`ClientboundPlayerInfoRemovePacket(others)`）与 `clearScoreboardTeamBossBarForLocked(p)`（服务端状态不改、仅向该客户端发清除包；全程 bypass）：
  - 所有 team：`ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；
  - 所有 objective：对 `scoreboard.getPlayerScores(obj)` 每个 `Score` 发 `new ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE, obj.getName(), score.getOwner(), 0)`（**Mojmap 构造参数顺序 = method, objectiveName, owner, score**，已对照源码 `ClientboundSetScorePacket` 核对并修正），随后 `new ClientboundSetObjectivePacket(objective, 1)`；
  - 全部 19 个 display slot：`new ClientboundSetDisplayObjectivePacket(slot, null)`；
  - viewer 可见的 CommandBossBar（`server.getCustomBossEvents().getEvents()` 且 `bar.getPlayers().contains(player)`）：`ClientboundBossEventPacket.createRemovePacket(bar.getId())`——**不移除 server viewers/服务端状态**，auth 时 resync 重新 `createAddPacket` 恢复。
- **auth 后恢复（Fabric task-82/94 resync）**：`finalizeAuthenticated` 与 `completeNonSubmitSuccess` 在 `protection.onAuthenticated` 后调用：
  - `resyncPlayerListAfterAuth`：`ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(server.getPlayerList().getPlayers())`（全部在线玩家，Tab 恢复）；
  - `resyncScoreboardAndBossBarsAfterAuth`：所有 team `createAddOrModifyPacket(team, true)`；每个 display slot 的去重 objective 用 `ServerScoreboard.getStartTrackingPackets(objective)`（含 objective create + display slot + 每个 score 的 CHANGE 包，等价 Fabric `createChangePackets`），只对已显示 objective 发一次；`CustomBossEvents.onPlayerConnect(player)` + 对每个 viewer 的 `CustomBossEvent` 显式 `ClientboundBossEventPacket.createAddPacket(bar)`（修复 onPlayerConnect 对已在 viewers 中的玩家 no-op 的情况）。
- **状态**：`Session.isolationVoidFailed`（`Protection.enterVoidIsolation` 失败/维度缺失时 true，成功/reset 时 false）使 failed→lockdown 回退不启用 locked-info；`isolationListSyncBypass` 在 begin/cleanup/relock 重置；`/logout` 反复循环每次 hide+clear 再 auth resync，可重复。

### 14.2 自动化测试

`cd D:\Project\UniLogin-worktrees\1.20.1-NeoForge; $env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; .\gradlew.bat clean build --offline` → `BUILD SUCCESSFUL in 17s`；**115 tests / 0 failed**（与 task-79 相同 115：本轮为 MC 依赖的元数据清除/重同步逻辑，由 raw 有状态 E2E 覆盖；纯策略表未变）。最终 jar 23,960,778 B / `5f238b36…`。

### 14.3 最终 jar 上的 raw 有状态 E2E（真实 NeoForge 47.1.106 服 + raw 1.20.1 协议 763 + RCON 25697；无客户端 Mod）

新探针：`hardening-e2e\client\meta-e2e.js`（在客户端按真实 `teams`/`scoreboard_objective`/`scoreboard_score`/`scoreboard_display_objective`/`boss_bar`/`player_info`/`player_remove`/`system_chat` 包维护 Team/Score/Objective/Sidebar/BossBar/PlayerList 模型，并用 RCON 在服务端制造状态变化）。`audit-lib` 负责 raw 协议与 RCON。

| 套件 | 结果 | 证据目录（`hardening-e2e\logs\`） |
| --- | --- | --- |
| meta（有状态清除/resync 探针） | **21/21** | `t94f-meta-20261225-051443`（另 `t94-meta-2-20261225-051254` 21/21） |
| ux2 `join`（默认 void/actionbar/zh/join 0 泄漏/冻结/register/logout/login） | **32/32** | `t94f-join-20261225-051549` |
| ux2 `spectate`（P0 单发+30 连发 0 泄漏） | **8/8** | `t94f-spectate-20261225-051702` |
| hardening（防顶号+Tab） | **28/28** | `t94f-hardening-20261225-051819` |
| raw 协议 full | **23/23** | `runs\neoforge-20261225-051921` |
| command main | **26/26** | `runs\neoforge-20261225-052025` |

**meta 21/21 状态机实测**（A/B/C 均为 raw nohello 客户端；服务端先在 A 加入前用 RCON 建 `team red`、objective `kills`、`sidebar`、`bossbar uxbar`）：
1. **初始 locked 无 meta**：A 加入后（void）+2.3s：team/scoreboard/bossbar 事件 **0**，模型全空，player list 仅 `[A]`；B/C 后续 locked 初始同样 0 meta、仅 self（B 加入时 A 已在线）。这正是 `placeNewPlayer` 在 session 创建前发出的 packet 被 `shouldFilterPreVoidOutbound` 早 gate + locked-info 路径拦下的结果。
2. A locked 时 RCON `team join red A` / `scoreboard players set A kills 5` / `bossbar set uxbar players @a`：A 仍 0 元数据事件（B 加入后 locked 期间同理）。
3. **A `/register` → auth resync**：收到 `team red`（`teams` mode 0，color=12=RED）、objective `kills`、sidebar slot 1=`kills`（`scoreboard_display_objective`）、score A=5（`scoreboard_score` action 0）、bossbar `Boss Bar`（color=2=RED，progress=0.4=40/100）、player list 为自己。
4. B 加入（locked）→ 初始 0 meta/self-only；RCON 加 `team join red B`、`scoreboard players set B kills 9`、bossbar players @a → B `/register`：resync team red、objective、sidebar、scores A=5+B=9、bossbar、player list 含 A+B。
5. **A `/logout` → 主动清除**：客户端模型变空——`teams` mode=1 remove(red)；`scoreboard_score` action=1 remove（objective=kills，owner=A/B）；`scoreboard_objective` action=1 remove(kills)；全部 19 个 `scoreboard_display_objective` 槽（position 0..18，name=""）→ sidebar null；`boss_bar` action=1 remove(bar UUID)；`player_remove` 含 B；player list 仅 A；`otherPlayers(A)=[]`。
6. **locked 时 B 改分/改色无新包**：A locked 后 RCON `team modify red color blue`、`scoreboard players set B kills 20`、`scoreboard players set A kills 7`、`bossbar set uxbar color blue`、`bossbar set uxbar value 10` → 900ms 内 A 收到 **0 个元数据事件**，模型保持空。
7. **locked 时 C 加入并认证**：A 收到 **0 个 player_info/player_remove 元数据事件**、0 条 join/leave 系统消息；A 的 player list 仍仅自己（C 自己的 locked 初始 0 meta；其 auth resync 正常拿到 team/objective）。
8. **A `/login` → 恢复**：team red（color=9=BLUE）、objective `kills`、sidebar `kills`、scores B=20 & A=7、bossbar（color=1=BLUE，progress=0.1=10/100）、player list 含 A,B,C 三人；objective display text 存在。
9. **二次 `/logout` → 再清空**（team remove / objective remove / bossbar remove 再次收到，模型空）→ **二次 `/login` → 再恢复**（同上最新状态，player list 3 人）→ 可重复。

**回归**：ux2 join 32/32（默认 void、nohello actionbar/zh、join 0 chunk/entity/position 泄漏、look-only/即时回锚、register 原锚点、logout/login）；spectate 8/8（单发+30 连发 0 泄漏）；hardening 28/28；raw full 23/23；command main 26/26；全部通过 → 本轮 locked-info/元数据改动未破坏 §13 的安全/UX 基线。

> 说明：首次 `t94-meta-1`（21 checks, 10 fail）是探针脚本假设问题：RCON 下 `scoreboard objectives add kills dummy Kills` 的 display name 需 JSON 组件（导致 objective 未创建），以及 team color 枚举（RED=12/BLUE=9）与 bossbar progress（0.4）期望写错；修正探针为 `scoreboard objectives add kills dummy` 等后 `t94-meta-2` 21/21。期间仅修正了一处实现错误：`ClientboundSetScorePacket` 构造参数顺序（源码确认为 method, objectiveName, owner, score）。

### 14.4 未验证 / 限制（task-94）

- 本探针是 **raw 状态机**验证（客户端模型来自真实包），**不是真实客户端视觉/截图**：真实 NeoForge 客户端 sidebar/team 颜色/bossbar 消失与恢复的画面未用 CUA/机器人断言（CUA 不可用；真实客户端视觉/按键位移限制同 §13.5）。
- 测试了 1 个 team、1 个 sidebar objective（2 个 score 的 A/B）、1 个 command bossbar；多个 team/objective/score/bossbar、玩家离线 fake score owner、team prefix/suffix 格式等未逐一枚举（循环按集合遍历，逻辑同 Fabric task-91）。其他 mod 注册的非 CommandBossBar `ServerBossEvent` 未覆盖（只清 `CustomBossEvents`，与 Fabric 相同）。
- `player_info` 仅验证初始 add 的 self-only 重写与 `player_remove` 对他人过滤；`update_game_mode`/`update_latency`/`update_display_name` 等纯 self 更新与 mixed action 未逐一 E2E。locked 期间“其他玩家离开”的 `player_remove` 过滤未单独时序验证（在 `LOCKED_INFO` 之外但同路径；C 加入验证了反向）。
- locked 期间未测试 tab header（`ClientboundTabListPacket`）已有内容的主动清除（只过滤新包；Fabric task-91 同样不主动清 tab header）；other chat 的 `player_chat`/`disguised_chat`/`custom_chat_completions`/`player_combat_kill` 已加入 drop 集但未逐类发包 E2E（`system_chat` join/leave 与 player_info/team/scoreboard/bossbar 已实测）。
- 显式 lockdown 下 locked-info 不过滤（Fabric 参考行为；metadata 仍可见），未变更；void 失败→lockdown 回退的 `isolationVoidFailed` 只代码路径，未 E2E（§13.5 既有边界）。生产 jar 客户端/真实客户端未复测（纯服务端变更；dev client smoke 见 §13.4 仍有效）。
- 复用 §13.5 的其余未验项（真实客户端持键位移、安全边界等）。

### 14.5 复现（task-94）

```powershell
$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
$h='D:\Project\UniLogin-scratch\hardening-e2e'; $jar='D:\Project\UniLogin-worktrees\1.20.1-NeoForge\build\libs\UniLogin-1.0.0-1.20.1-NeoForge.jar'
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t94f-meta -Scenario meta -ClientScript "$h\client\meta-e2e.js"
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t94f-join -Scenario join -ClientScript "$h\client\ux2-e2e.js"
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t94f-spectate -Scenario spectate -ClientScript "$h\client\ux2-e2e.js"
powershell -File "$h\run-neoforge.ps1" -Jar $jar -Port 25696 -Label t94f-hardening -ClientScript "$h\client\hardening-e2e.js"
powershell -File "$h\run-cross-private.ps1" -Server neoforge -Jar $jar -Scenario full -ClientScript 'D:\Project\UniLogin-scratch\cross-e2e\client\unilogin-e2e.js'
powershell -File "$h\run-cross-private.ps1" -Server neoforge -Jar $jar -Scenario main -ClientScript 'D:\Project\UniLogin-scratch\cross-e2e\client\command-e2e.js'
```

---

## 15. 2026-12-26 hotfix：非 `@Cancelable` 事件 `setCanceled`（1.8.9/1.16.5 P0 同类）+ 怪物 targeting 审计（当前最终状态）

> 起因：1.8.9-Forge 真客户端 P0——`ForgeEvents.onTarget` 对非 `@Cancelable` 的 `LivingSetAttackTargetEvent` 调 `setCanceled(true)` 抛 `IllegalArgumentException: Attempted to cancel a uncancelable event` 导致整服崩溃；1.16.5-Forge 另有客户端对非 `@Cancelable` 的 `PlayerInteractEvent$LeftClickEmpty/$RightClickEmpty` 取消的同类问题（lead 通知）。按要求对 Forge 1.20.1（本分支）全量审计并出 hotfix。

### 15.1 审计矩阵（`docs/evidence/hotfix-1201-event-cancelability-audit.txt`）

- 工具：`audit-cancelable.js` 读取 `core/Protection.java` 全部 `.setCanceled(` 代码行（去注释），映射事件类并对**已发布 Forge 1.20.1-47.1.106 universal jar** 执行 `javap -v`；Forge 1.20.1 的可取消判据为类级 `@net.minecraftforge.eventbus.api.Cancelable` 注解（javap 输出中会出现该注解类型；注意成员注解会先于类注解打印，审计脚本已按全输出匹配）。
- **21 个取消点全部落在 `@Cancelable` 事件上**：`EntityTravelToDimensionEvent`、`ServerChatEvent`、`CommandEvent`、`PlayerInteractEvent$RightClickBlock`/`$RightClickItem`/`$LeftClickBlock`/`$EntityInteract`/`$EntityInteractSpecific`（经通用 `onInteract` 与专门 handler）、`AttackEntityEvent`、`LivingAttackEvent`、`LivingHurtEvent`、`LivingDamageEvent`、`LivingChangeTargetEvent`（BEHAVIOR_TARGET 分支）、`EntityMountEvent`、`BlockEvent$BreakEvent`、`BlockEvent$EntityPlaceEvent`、`ItemTossEvent`、`EntityItemPickupEvent`、`PlayerSetSpawnEvent`。
- **发现并修复 3 类缺陷**（均为「对不可取消事件/路径调 setCanceled 或置 null」的 P0 同类）：
  1. **`PlayerContainerEvent$Open` 不是 `@Cancelable`**（javap：无注解），旧 `onContainerOpen` 锁定时 `event.setCanceled(true)` + `closeContainer()` → 一旦锁定玩家打开容器即抛 `IllegalArgumentException: Attempted to cancel a uncancelable event`（服务端线程异常/整服崩溃风险）。修复：删除 `setCanceled(true)`，仅 `p.closeContainer()`（与 1.20.2/1.20.4 同构）。
  2. **`PlayerInteractEvent$LeftClickEmpty` / `$RightClickEmpty` 不是 `@Cancelable`**（javap 无注解；客户端本地事件），通用 `onInteract(PlayerInteractEvent)` 旧代码对所有子类 `setCanceled(true)`。它们只在客户端触发且 Protection 是服务端监听器，但仍加固：`onInteract` 开头对这两个子类直接 `return`；其余 5 个可取消子类照常取消。
  3. **`LivingChangeTargetEvent` 的 `BEHAVIOR_TARGET` null-NPE 隐患**：Forge 1.20.1 的 `StartAttacking` 补丁同样调用 `p_258778_.set(changeTargetEvent.getNewTarget())`，`MemoryAccessor#set` 使用 `Optional.of(...)`；旧 `onTarget` 对所有 target type `setNewTarget(null)`，对 `BEHAVIOR_TARGET`（zoglin/hoglin 等 Brain 怪物）会 NPE。修复：`BEHAVIOR_TARGET` → `event.setCanceled(true)`（`StartAttacking` 检查 `isCanceled` 后返回 false）；`MOB_TARGET` → `setNewTarget(null)`。
  4. 新增 `clearLockedTargets(ServerPlayer)`（`onLockStarted` 调用）：清除 `Mob.getTarget()==player`（`setTarget(null)`）、Brain `ATTACK_TARGET` memory、`getLastHurtByMob()==player`；认证后守卫失效，怪物可重新选目标。
- 客户端包：`client/*.java` `.setCanceled(` **0 处**（`ClientBootstrap` 仅 `MovementInputUpdateEvent` 输入清零、`ClientTickEvent`/`ClientPlayerNetworkEvent` 状态维护）；`Protection` 仅服务端注册，故不存在 1.16.5 的客户端 empty-click 崩溃面。

### 15.2 hotfix 产物与测试

- `gradlew.bat --offline build` → `BUILD SUCCESSFUL in 51s`；**115 tests / 16 suites / 0 failures / 0 errors / 0 skipped**（原测试集全部通过；本分支 test compile classpath 不含 Forge 类，EventCancelabilityTest 反射类未加入，可取消性以 javap 审计 + E2E 实证）。
- hotfix jar：`build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar` **23,961,783 B**，SHA-256 `11c824adc44fb2bd03a0af63fb5eff4c66c75f2ae0d4ff312977712ac1da8535`（旧 `5f238b36…`）。

### 15.3 E2E（真实 NeoForge 47.1.106 服，`isolationMode=lockdown`、`difficulty normal`、RCON 25697 真值；`probe-target.js` 1.20.1 适配）

证据：`docs/evidence/hotfix-1201-target-mob-9of9.json`（9/9 PASS；`D:\Project\UniLogin-scratch\impl-1201-neoforge\logs\target-new1201.out`）。

| 检查 | 结果（hotfix jar） |
| --- | --- |
| locked 玩家留主世界 SURVIVAL、无 respawn | PASS |
| locked 僵尸 +5 格 | 不追不攻击：minDist=5.0、health=20 |
| locked zoglin +5 格（Brain 路径） | 不崩溃/不获取目标：entityAlive=true、minDist 4.93、health=20；服务端无 ERROR/Exception |
| 认证后僵尸 +3 格 | 获取并追击：minDist=0.59 |
| 认证后 zoglin +5 格 | 获取目标：minDist=2.42（5→2.42） |
| 认证中僵尸追至 4.42 格 `/logout` | 已获得目标清除：distAfter3s=**8.59**（远离），health=20 |
| `/login` 再认证 + 新僵尸 | 再次获取：minDist=0.66 |

- **如实说明**：旧 1.20.1 jar 在替换前未做动态对照（`PlayerContainerEvent.Open` 崩溃需有路径在锁定时打开容器——vanilla 锁定交互先被取消，故通常不可由纯原版客户端触发；`LeftClickEmpty/RightClickEmpty` 为客户端事件且本分支 Protection 仅服务端）。这三项判定依据 `javap -v` 注解实查 + 源码调用点，修复为删除/加 guard；`BEHAVIOR_TARGET` NPE 依据 Forge 1.20.1 源码/字节码静态判定。hotfix 后 9/9 行为探针通过（lockdown 玩家保持 SURVIVAL，因此怪物确实能选其为目标；认证后恢复与重锁清除均实测）。
- **未验证**：上述不可取消路径的真实旧 jar 崩溃复现；真实 1.20.1 客户端渲染/目标 HUD。

---

## 16. 2026-12-26 task-182：MoveGuard Netty 线程 + 未变 PosRot 双重加固（当前最终状态）

> **当前最终状态（以 §16 为准）**：clean build **123 tests / 17 suites / 0 failures**；最终 jar **23,964,004 B**，
> SHA-256 `41cb4a96eacd67b2964d3a229f20a92733c69121e683c0a7a00866edcfb1e9f3`。§15 为 12-26 早前 hotfix，保留历史。

### 16.1 背景（P0 同源 sweep）

1.20.6-NeoForge task-167 真客户端根因：`ServerGamePacketListenerImplMixin.guardMovePlayer` 的 `@Inject(HEAD)` 在
**Netty 线程**（vanilla `PacketUtils.ensureRunningOnSameThread` 之前）执行；`/logout`→void 时在途旧位置 MOVE 触发
`onLockedMove`→`connection.teleport`，与服务线程 relock teleport 并发 `++awaitingTeleport`（lost update）→ 两个同 id
`ClientboundPlayerPositionPacket` → 客户端两次 `accept_teleportation` → 第二个命中 vanilla `handleAcceptTeleportPacket`
（`id==awaitingTeleport && awaitingPositionFromClient==null`）→ `Invalid move player packet received` 被踢。
1.21.11-NeoForge task-178 另发现同源第二缺陷：`onLockedMovePacket` 对**未变位置**的 PosRot 也 cancel+teleport →
teleport↔PosRot 紧密循环（18,832 move/60s）重置 yaw/pitch → 真鼠标 look 恒 0。本分支与 1.20.2/1.20.4/1.21.1 一并加固。

### 16.2 修复

- 新增纯策略 `core/isolation/MoveGuardPolicy`：`decide(locked, onServerThread)` → PASS / DEFER_TO_SERVER_THREAD / HANDLE_NOW；
  `shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`。`MoveGuardPolicyTest` **8 项**（线程矩阵 4 + 未变 PosRot / look-only /
  移动 / 锚点 eps 边界 4，并直接断言 `IsolationPolicy.movedBeyond` 的 eps 语义）。
- `guardMovePlayer`：`MoveGuardPolicy.decide(true, player.serverLevel().getServer().isSameThread()) != HANDLE_NOW` 时直接 return
  （Netty 线程不 cancel 不 teleport；vanilla `ensureRunningOnSameThread` 重调度到服务线程，守卫再执行才 cancel）。
  **仅当 `auth.onLockedMove(...)` 返回 true（位置真正 movedBeyond anchor）才 `ci.cancel()` + 回锚**；未变 PosRot / look-only：
  `onLockedMove` 先同步 anchor look 并返回 false → 不 cancel → 交 vanilla 应用 rotation。
- `Protection.onLockedMove` 改为 `boolean`：void 硬冻结下 movedBeyond→teleport 返回 true，未变→false；**显式 lockdown** 下仅
  moved 包 cancel（legacy tick 拉回，不即时 teleport），未变/look-only 交 vanilla。`AuthManager.onLockedMove` 透传 boolean；
  异常 fail-closed 返回 true（取消）。
- 其它 HEAD 注入线程审计：`handlePlayerAction` / `handleUseItemOn` / `handleUseItem` / `handleContainerClick` /
  `handleSetCreativeModeSlot` 这 5 个调用 `BlockResync.*`（读世界/发 resync）的 handler 加 same-thread defer（Netty 线程
  return 让 vanilla 重调度；服务线程再 cancel+resync）；其余 HEAD handler 仅 `ci.cancel()`（纯取消，Netty 线程安全）；
  `onClientInformation` @RETURN、`onDisconnect` HEAD、构造器均在服务线程。未改 wire/协议/Schema，无新增配置键。

### 16.3 验证

- `gradlew.bat build` → BUILD SUCCESSFUL；**123 tests / 17 suites / 0 fail**（原 115 + 8）。
- 真 Java NeoForge 47.1.106 服 raw 回归（新 jar，`hardening-e2e/run-neoforge.ps1 -Port 25696`，fresh world/config/db）：
  `hardening-e2e.js` **28/28 PASS**；`ux-e2e.js --scenario title` **32/32 PASS**（含 title/actionbar/真实 attempts、guide、
  register/login/logout 单行 `[Window login]`、认证清 HUD、重新锁定提醒等）。证据 `docs/evidence/task182-1201-*.json/summary.txt`。
- **真 NeoForge 1.20.1 客户端 `/logout` + 真鼠标 look：UNVERIFIED**（本轮无 1.20.1 真客户端 harness；1.20.6 真客户端
  task-167 50/50、87/87 与 1.21.11 真客户端 task-178 look 65/-22 保持 52/0 仅作同源对照，不计本分支实测）。静态 + 单测 + raw 已验。

---

## 17. 2026-12-26 task-232：join-time pre-existing metadata pre-clear（sec-auditor task-222 RISK-B；当前最终状态）

> **当前最终状态（以 §17 为准）**：clean build **125 tests / 18 suites / 0 failures**；最终 jar **23,964,524 B**，SHA-256 `6fb98fc6c59aacc64697e96b547760af60fd47a0e2aa6ec31dc4106495a9eebb`；HEAD `TBD1201`。产品代码仅 `AuthManager`（pre-clear helper + auth resync 入口调用）+ 新测试 `MetadataRestoreOrderTest`。

### 17.1 背景
sec-auditor task-222 静态 RISK-B：`AuthManager.resyncScoreboardAndBossBarsAfterAuth` 的 auth 恢复**只发一次 create**（team `createAddOrModifyPacket`、objective `getStartTrackingPackets`（含 ADD）、bossbar `createAddPacket`/`bbm.onPlayerConnect`），无 pre-clear：join-time 预置/残留的同名 team/objective 会使客户端（vanilla）在重复 create 时抛 `Requested creation of existing team` / `objective already exists` → Network Protocol Error。参照 1.20.2/1.20.4/1.20.6-Forge task-216/219/205 的 `clearClientMetadata` 模板。

### 17.2 修复
- 新增 `AuthManager.clearClientMetadataBeforeRestore(ServerPlayer)`：**metadata-only 同步 pre-clear**（逐对象 best-effort）——当前 server 每个 team → `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；每个 objective 已有 score → `ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE, objective.getName(), score.getOwner(), 0)`（Mojmap 参数序 method, objectiveName, owner, score），再 `ClientboundSetObjectivePacket(objective, 1)`（remove）；所有 display slot → `ClientboundSetDisplayObjectivePacket(slot, null)`（1.20.1 用 `for (int slot = 0; slot < 19; slot++)` 循环）；viewer 的 bossbar → `ClientboundBossEventPacket.createRemovePacket(bar.getId())`。**不动 player list / Tab header-footer / 服务端状态（不调 `onPlayerConnect`）/ 不调 `beginMetadataSync`**。
- 两处 auth resync 入口（`try { resyncPlayerListAfterAuth(p); resyncScoreboardAndBossBarsAfterAuth(p); }`）在 try 首行加 `clearClientMetadataBeforeRestore(p);` → **clear → player-list restore → metadata restore**；原 restore 逻辑未改（幂等）；`/logout` 的 `clearScoreboardTeamBossBarForLocked` 未改。
- 新增 `MetadataRestoreOrderTest`（2 tests，源码序 pin）：两处入口 clear 在 player-list/scoreboard 恢复前；clear 调用在 team/objective/bossbar create 前且三路 create 仍各 1 处；helper metadata-only（无 PlayerInfoUpdate/Remove、TabList、beginMetadataSync、onPlayerConnect、create…）；logout clear 行为不变。
- 未改 wire/协议/Schema/配置。

### 10.4 join-time 预置 meta 锁定可见性核查（静态审计）
- NeoForge 该 4 支在 `ServerGamePacketListenerImpl` 构造器 RETURN 处注入 `auth.onConnectionCreated(player)` → `preVoidGates.add(id)`（**早于** vanilla `placeNewPlayer` 的任何 join 包）；出站过滤器 `ServerCommonPacketListenerImplMixin` 对 `preVoid || shouldFilterLockedInfo` 取消 `LockedPacketFilter.LOCKED_INFO_DROP`（BossEvent、SetDisplayObjective、SetObjective、SetScore、SetPlayerTeam、TabList 等）；`shouldFilterPreVoidOutbound` 在 session 尚未创建时显式 `return true`（"Connection created but the join event has not created the session yet: still filter"），进 void 后由 `shouldFilterLockedInfo`（UNAUTHENTICATED/AUTHENTICATING）继续过滤。
- 结论：**未发现 join-time 预置 meta 在锁定态可见（无 leak）**，无需额外隐藏修复（与 26.4.1-Forge 实证 leak 不同）。**未做真客户端预置 meta 实测 → UNVERIFIED**（静态 + raw 为证）。

### 17.3 验证

> 注：raw 回归在紧邻的上一构建（与最终源码仅差 helper javadoc 顺序 + 1 处缩进，无逻辑差异）上执行；整理格式后重建最终 jar（上列 SHA），**tests 在最终构建上全部通过**（125/123/120/123）。
- `gradlew.bat build` → BUILD SUCCESSFUL；**125 tests / 18 suites / 0 fail**（原 123 + MetadataRestoreOrderTest 2 → 实际 +2 见上）。
- raw 回归（新 jar；1.20.4 用 task-226 的 t226 干净 kit；1.20.6 用 impl-1206 服；1.20.2 用 impl-1202 服；1.20.1 用 hardening-e2e runner）：`hardening-e2e.js` **28/28 PASS**、`ux-e2e.js --scenario title` **32/32 PASS**（`t232-hardening-*` / `t232-ux-title-*`）；raw 证据 `docs/evidence/task232-1201-*.json`。
- 真客户端 metapre/meta：**UNVERIFIED**（1.20.6 有 harness 但本轮未跑真客户端 metapre；1.20.1/1.20.2/1.20.4 无 harness）。静态 + 单测 + raw 已验。
