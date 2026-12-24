# UniLogin 1.6.4-Forge 验证记录

> 分支：`1.6.4-Forge`（orphan 独立分支）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c` + `docs/UX_STANDARD.md`（main `d44da74`）
> 记录日期：2026-12-24（Asia/Shanghai）
> 结论一句话：**可复现构建、Java 8 上 Forge 1.6.4 dedicated server 真实启动、纯原版聊天命令路径与 Protocol 1 `unilogin` 通道 E2E、SQLite 持久化、审计、干净停服均已实测通过；客户端 GUI、Title 提醒、`void` 隔离、强可信正版等 1.6.4 不可行/未实现项在 §8–§9 如实列明，不宣称通过。**

本文只记录**实际执行过**的命令与结果。证据文件位于 scratch
`D:\Project\UniLogin-scratch\impl-164-forge\evidence\`（不属于产品分支，也不入库）；
`docs/` 下为冻结契约副本。

---

## 1. 环境与固定输入

| 项 | 值 |
| --- | --- |
| OS | Windows 11 10.0 amd64 |
| 编译/测试/运行 JDK | **JDK 8**：`C:\Program Files\Java\jdk1.8.0_503`（`java -version` 1.8.0_503） |
| Gradle wrapper | Gradle **9.5.0**（`./gradlew.bat --version`；launcher JVM JDK 26.0.2.1；只负责编排构建，编译/测试/运行全部用 JDK 8 可执行文件） |
| Minecraft | 1.6.4 vanilla server（Mojang `050f93c1f3fe9e2052398f7bd6aca10c63d64a87/server.jar`，6,146,738 B） |
| Forge | **1.6.4-9.11.1.1345** universal（官方 maven，2,014,260 B；含 “Fix for java8 u20”） |
| 映射 | `mcp-1.6.4-srg.zip` 的 `joined.srg`（notch → `net/minecraft/...`）+ Forge `-src.zip` 的 `methods.csv`/`fields.csv` |
| 反混淆 / 重混淆 | SpecialSource 1.11.0-shaded（`net.md-5:SpecialSource:1.11.0:shaded`，1,839,786 B） |
| 运行时（scratch） | Forge `libraries/`：launchwrapper 1.8、asm-all 4.1、lzma 0.0.1、jopt-simple 4.5、scala-library 2.10.2、scala-compiler 2.10.2；`eula=true`；`online-mode=false`；端口 25795 / RCON 25796 |
| 第三方 | jbcrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、mysql-connector-j 8.0.33、mariadb-java-client 3.3.3、postgresql 42.7.3、slf4j-api 1.7.36（与 1.7.10 分支同一组） |

**为什么不是 ForgeGradle / RFG**（探针结论，见 scratch `PROBE-NOTES.md`）：

- `ForgeGradle 1.2-SNAPSHOT` 与 `1.1-SNAPSHOT` 都是 userdev 插件，需要 `net.minecraftforge:forge:1.6.4-9.11.1.965:userdev`；
  1.6.4 从未发布 userdev / -sources / -mdk（逐项 HEAD 404）。1.6.4 的 `-src.zip` 是 2013 年 Python 2 / MCP 9 安装脚本（`install.py`/`forge.py`/`astyle`），不可现代化复现。
- `RetroFuturaGradle` 支持 1.7.10 / 1.12.2，不支持 1.6.4。
- Forge 1.6.4-9.11.1.965 在 Java 8 上启动时，FML tweak 排序在 `Launch.launch` 触发 `ConcurrentModificationException`；**1345 是带 Java 8 修复的最后 1.6.4 构建**，实测可启动。
- 因此 `build.gradle` 自行实现等价三步：下载固定输入 → `tools/SrgTool.java` 生成 SRG 映射并用 SpecialSource 反混淆编译 classpath → JDK 8 编译 → SpecialSource 反向重混淆 → 合入依赖。

**字节码目标为什么是 major 51（而不是 52）**：FML 6.4（Forge 1.6.4）仍随 ASM 4.1；其 `ASMModParser` 读取 mod 类时拒绝 major 52（实测日志 `Unable to read a class file correctly`，`IllegalArgumentException`）。因此主类用 JDK 8 `-source 8 -target 8` 编译后，由 `downgradeClasses` 任务把 major 统一规范为 **51**（Java 7 class 文件，Java 8+ 可运行；代码不使用 default interface method 等需 major 52 的类文件构造）。运行期全部在 JDK 8 实测，故本分支的运行时承诺是 **Java 8 兼容**；class major 51 是 FML 6.4 的硬约束，属于契约允许的「若 Forge 9.11 运行时需更低，按实际最小兼容并说明」。

**依赖为何嵌套在 `unilogin-libs.jar`**：FML 6.4 的 `JarDiscoverer` 用 ASM 4.1 扫描 mod jar 中所有 `.class`；sqlite-jdbc/H2/MySQL/MariaDB 等为 major 52 且含 64 个带 default method 的接口，无法降级到 51。若平铺进顶层 jar，FML 会报 `SEVERE ... probably a corrupt zip` 并中止扫描（探针实测）。因此最终 jar 顶层只含本 mod 的 major-51 类，第三方库以嵌套 `unilogin-libs.jar` 保存；`BundledLibs` 在 `preInit` 最先执行时把它解压到
`<gameDir>/config/unilogin/lib/unilogin-deps-1.0.0.jar` 并加入 FML `ModClassLoader`；`Storage` 用隔离 `URLClassLoader` 指向该文件加载 JDBC 驱动。解压文件每次启动重写（约 27 MB，幂等、可删除）。

---

## 2. 构建（已实测）

```text
D:\Project\UniLogin-worktrees\1.6.4-Forge> gradlew.bat clean build --console=plain
> Task :clean
> Task :compileTools
> Task :downloadToolchain
Toolchain ready in ...\build\toolchain
> Task :extractMappingSources
> Task :generateMappings
SrgTool hierarchy: classes=4910 supers=4910 interfaceOwners=1317 (inheritance expanded for reobf of subclass-typed calls)
SrgTool: classes=1572 fields=6012 methods=11209 inheritedFields=50074 inheritedMethods=39632 -> ...\build\toolchain\mappings
> Task :deobfForge
> Task :deobfMcServer
> Task :compileMod
> Task :downgradeClasses
Normalised 208 class files to major 51 (Java 7 class file, Java 8 runtime).
> Task :processResources
> Task :jarDev
> Task :reobfJar
> Task :bundleJar
> Task :assemble
> Task :compileTest
> Task :test
OK (57 tests)
> Task :check
> Task :build
BUILD SUCCESSFUL in 35s
```

- 实耗：**35 s**（冷 `clean` 含下载约 25 MB；本机直连 Mojang/Forge/Central 可用）。若网络需代理：`./gradlew clean build -Pproxy=http://127.0.0.1:7897`（不写入仓库）。JDK 8 不在标准路径时 `-Pjdk8Home=...`。
- 产物：`build/libs/UniLogin-1.0.0-1.6.4-Forge.jar` — **26,430,110 B**，`build/libs/` 中唯一 jar。
  - SHA-256：`8F410DFD5DC8DA7B91F4509480D0FB85126D6EDD38F10C9895F02CB07EDC8497`
- jar 检查：247 entries；顶层 `.class` 208 个（全为 major 51）；`net/minecraft/`、`cpw/mods/`、`net/minecraftforge/`、`org/sqlite/`、`org/h2/`、`com/mysql/` 等**顶层条目 0**；`unilogin-libs.jar` 嵌套存在（27,023,954 B）。
- Manifest：`Implementation-Title: UniLogin` / `Implementation-Version: 1.0.0` / `UniLogin-Spec-Version: 1.0` / `UniLogin-Protocol-Version: 1` / `UniLogin-Schema-Version: 1` / `UniLogin-API-Version: 1.0.0` / `UniLogin-Minecraft-Version: 1.6.4` / `UniLogin-Forge-Version: 1.6.4-9.11.1.1345` / `UniLogin-Bundled-Libraries: unilogin-libs.jar`。
- 清单与 `mcmod.info`：`modid=unilogin`、`name=UniLogin`、`version=1.0.0`、`mcversion=1.6.4`、`authorList=[Codfish789]`。
- 说明：`.gitignore` 排除 `build/`、`.gradle/`、`run/`、`logs/`、`*.db` 等；jar 不入库。

### 重混淆的继承展开（重要工程结论）

第一版映射只把成员映射到其**声明类**。真实服务端启动后，`UniLoginRuntime.pollOnlinePlayers()` 抛
`NoSuchMethodError: net.minecraft.entity.player.EntityPlayerMP.getCommandSenderName()`——javac 对
`EntityPlayerMP` 接收者的继承方法调用发出的 owner 是 `EntityPlayerMP`，而普通反混淆映射没有该键。
`tools/SrgTool.java` 因此读取原始 MC server jar 的类层级，在**反向** `mcp-notch.srg` 中为每个子类补齐
继承成员映射（最派生者优先）：`inheritedFields=50074`、`inheritedMethods=39632`；正向 `notch-mcp.srg`
不展开（SRG 的 FD 无描述符，继承展开会与子类同名 notch 字段冲突，SpecialSource 报
`Duplicate field mapping`）。修复后启动、玩家入服、tick 全部正常。

---

## 3. 自动化测试（已实测：57 tests, 0 failures）

`gradlew.bat test`（JDK 8 运行）：**57 tests, OK**。组成：

- 复用/适配自 1.7.10 的纯 Java 测试 52 项：
  `protocol.ProtocolVectorsTest`（Protocol 1 全部向量，含 `wireHex`/`appFrame` 逐字节）、
  `core.BCryptSha256Test`、`core.PasswordPolicyTest`（75 字符 BCrypt-SHA256 存储、6–64/128 长度、白名单/危险字符）、
  `db.StorageTest`（SQLite WAL/H2、schema/meta、注册/登录/失败窗口/封禁/迁移/purge/只读池/Fail-Closed）、
  `i18n.I18nAndConfigTest`（10 语种 parity、配置生成/校验/reload、默认值）、
  `api.ApiTest`（API/事件/线程/SPI 隔离）。
  其中 `authTimeoutSeconds` 默认断言由 120（1.7.10）改为 **60**（1.6.4 契约默认）；i18n 断言按 1.6.4
  “guideline 不再含可点击按钮 / 保持点击模板解析能力” 调整（见 `I18nAndConfigTest` 注释）。
- 新增 `server.Legacy164Test` 5 项：
  1. `virtualUuidIsStableCaseInsensitiveAndNeverStored`：`UUID.nameUUIDFromBytes("OfflinePlayer:" + lower)`，大小写同键、非法输入 null、与 mixed-case 派生不同；
  2. `channelIsUniloginOnly`：`NetworkChannel.CHANNEL == "unilogin"`（8 字节，非 `unilogin:auth`）、`MAX_CUSTOM_PAYLOAD == 32767`；
  3. `wirePrefixIsDiscriminatorThenAppFrame`：`wire = [u8 0x02] || "ULGN" || 0x0001 || 0x02 || fields`（13 B ModeState），往返解码一致；
  4. `defaultConfigCarries164UxKeysAndInvalidValuesFallBack`：`authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`；非法/大写带空格值处理（`"  CHAT "`→`chat`、`" Void "`→`void` 且非法值回退并进入 `invalidKeys`）；
  5. `guideWordingIsShortAndHasNoFakeClickableButton`：10 语种都不残留 `[[...]]`/`{guiButton}`、register guide 不提 `/login`、reminder 含 `{seconds}`、英文短句与 `/login gui` 不可用提示存在。

---

## 4. Dedicated Server 启动（已实测）

scratch 服务器目录 `D:\Project\UniLogin-scratch\impl-164-forge\server164`；
`java -Xmx1G -jar forge-1.6.4-9.11.1.1345-universal.jar nogui`（JDK 8，`online-mode=false`，端口 25795，RCON 25796）。
启动脚本 `start-server.ps1`（scratch）。最终 jar 实测日志（`evidence/server-final-admin-run.log`）：

```text
[ForgeModLoader] Forge Mod Loader has identified 4 mods to load      # mcp, FML, Forge, unilogin
[unilogin] Activating mod unilogin
[STDOUT] [UniLogin] [INFO] UniLogin 1.0.0 pre-initialising (mc=1.6.4, forge=9.11.1.1345; spec=1.0 protocol=1 schema=1 api=1.0.0)
[STDOUT] [UniLogin] [INFO] UniLogin bundled libraries ready: ...\config\unilogin\lib\unilogin-deps-1.0.0.jar (27023954 bytes)
[STDOUT] [UniLogin] [INFO] UniLogin init: Forge event bus handlers, server tick handler and channel 'unilogin' registered
[STDOUT] [UniLogin] [INFO] UniLogin storage initialized: type=SQLITE schemaVersion=1 (fresh database)
[STDOUT] [UniLogin] [INFO] UniLogin storage read pool ready: 4 read-only connection(s) (query_only=ON, busy_timeout=5000ms)
[STDOUT] [UniLogin] [INFO] UniLogin storage online (SQLITE)
[STDOUT] [UniLogin] [INFO] UniLogin 1.6.4 runtime initialized (config keys invalid: 0; authTimeout=60s, storage=SQLITE, ui=CHAT-only, reminderDisplay=title -> chat fallback)
[STDOUT] [UniLogin] [INFO] UniLogin: protocol.chatReminderDisplay=title is not available on Minecraft 1.6.4 (no Title packet); using chat reminders every 10s
[STDOUT] [UniLogin] [INFO] UniLogin registered 10 command root(s) with FML: [changepassword, cp, l, login, logout, reg, register, ul, unilogin, unregister]
[STDOUT] [UniLogin] [INFO] UniLogin command manager hook installed (pre-auth command interception + tab filter active)
[Minecraft-Server] Done (0.557s)! For help, type "help" or "?"
```

- 唯一 `SEVERE` 是 FML 对未签名测试环境的固定提示 `FML appears to be missing any signature data`（不是本 mod 的问题）；本 mod 无 SEVERE/Exception。
- 首次启动生成：`config/unilogin/config.json`（4428 B，`evidence/config-generated.json`）、`config/unilogin/unilogin.db`（WAL）、`config/unilogin/lib/unilogin-deps-1.0.0.jar`、`logs/unilogin-audit.log`。
- **最终 jar 的干净构建后**再次用 `start-server.ps1 -Clean` 启动并跑完整 chat 场景（`evidence/rawclient-logs/run-final-smoke.log`）：全部 `EXPECT` 命中，随后 RCON `stop` 干净退出（见 §7）。

---

## 5. 真实 1.6.4 协议 E2E（独立 raw client，已实测）

没有可自动化的 1.6.4 图形客户端，因此编写了**独立的 1.6.4 协议客户端**（scratch
`rawclient/Raw164Client.java`，归档于 `evidence/Raw164Client.java`；只 `import` 官方 1.6.4 包类做事
实上的 line-protocol 编解码 + 加密，业务帧用产品 `Frames`/`Crypto` 构造并校验）。它真实完成：

1. `Packet2ClientProtocol`（协议 78）→ 服务端 `Packet253ServerAuthData`（serverId `-`）→ 客户端 `Packet252SharedKey`（RSA 加密共享密钥/令牌）→ 服务端空 `Packet252SharedKey` → **AES/CFB8 双向加密**；
2. **FML 6.4 / Forge 握手**：发送 fake `Packet1Login`（`murmur3_32("FML") = 1405675035`（Guava 14 `hashString` 的 UTF-16LE 变体）+ FML 协议 2）与 `Packet205ClientCommand(0)`；响应 `FML` 通道 `MOD_LIST_REQUEST` 的空 `MOD_LIST_RESPONSE`；接收 `MOD_IDENTIFIERS`/`MOD_IDMAP`；解析 FML 补丁后的 `Packet1Login`（dimension 为 int）；
3. 应答 KeepAlive，走原生 `Packet3Chat` 命令/消息，并在 `Packet250CustomPayload("unilogin", data)` 上构造/发送 `ClientHello`、`AuthSubmit`（RSA-OAEP-SHA-256 + AES-128-GCM；`Frames.encodeAuthPlaintext` / `Crypto.*`），解析 `Challenge` / `ModeState` / `AuthResult` / `Kick`。

### 5.1 `proto-register`（新用户 E2E164A；`evidence/rawclient-logs/run-proto-register.log`）

```text
CHALLENGE min=6 max=64 attempts=3 ttl=30 authTimeout=60 defaultUi=2 nonceLen=16 rsaKeyDerLen=294
MODE_STATE mode=2 guiOpen=false reason=1 remaining=60
EXPECT mode-chat: true
AUTH_RESULT action=2 requestId=... code=OK remaining=255 retryAfterMs=0 banRemainingMs=0 authMethod=1
EXPECT register-ok: true code=OK
AUTH_RESULT action=0 requestId=... code=ERR_ALREADY_AUTHENTICATED remaining=255 retryAfterMs=0 banRemainingMs=0 authMethod=0
EXPECT already-authenticated: true code=ERR_ALREADY_AUTHENTICATED
SCENARIO_DONE proto-register user=E2E164A
```

（第二次重发同一 `AuthSubmit` 被 `ERR_ALREADY_AUTHENTICATED` 拒绝；说明成功后的状态机正确。）

### 5.2 `proto` 登录 + 错密 + 重放（E2E164A；`evidence/rawclient-logs/run-proto-login-replay.log`）

```text
CHALLENGE ... attempts=3 ...
MODE_STATE mode=2 guiOpen=false reason=1 remaining=60
AUTH_RESULT action=1 requestId=... code=ERR_INVALID_PASSWORD remaining=2 retryAfterMs=400 ...
EXPECT invalid-password: true
CHALLENGE ... attempts=2 ...
AUTH_RESULT action=0 requestId=... code=ERR_NONCE_REPLAYED remaining=2 ...
EXPECT nonce-replayed: true
AUTH_RESULT action=1 requestId=... code=OK remaining=255 ... authMethod=1
EXPECT login-ok: true
SCENARIO_DONE proto user=E2E164A
```

- 错密：`remainingAttempts 3→2`、`retryAfterMs=400`（minSubmitIntervalMs=750 的剩余量）、随即轮换 Challenge（TTL 30 s、`attempts=2`）。
- 旧 nonce 重放：`ERR_NONCE_REPLAYED`（一次性 nonce 账本生效），不消耗剩余次数、不轮换当前 Challenge。
- 在 `minSubmitIntervalMs` 之外使用当前 Challenge 正确登录 → `OK` / `authMethod=1(PASSWORD)`；客户端成功得到 `AuthResult`。
- 中间有一次未等待 750 ms 的正确提交，被正确返回 `ERR_RATE_LIMITED retryAfterMs=650`；raw client 等待后重试成功（说明限流语义生效）。

### 5.3 `badpw`（E2E164D；`evidence/rawclient-logs/run-badpw.log`）

- 新用户先经 `proto-register` 建号（`AUTH_RESULT ... OK`）。
- 随后 `/login` 错密 2 次 → `Incorrect password.`；第 3 次 → `FRAME Kick ERR_TOO_MANY_ATTEMPTS` + `KICK Too many failed password attempts. Connection closed.`（`maxFailuresPerConnection=3`）→ `SCENARIO_DONE`。
- 账号 `failed_attempts` 更新为 3（见早期 DB 检查；最终 evidence DB 已由干净 smoke 覆盖，见 §6）。

### 5.4 `chat`（纯原版命令路径，新用户 E2E164F 与最终 jar 的 Final164；`run-chat.log`、`run-final-smoke.log`）

关键输出（JSON 为 1.6.4 `Packet3Chat` 的实际线上文本；`§` 为 legacy 颜色码）：

```text
CHAT {"text":"§8[§r§bUniLogin§r§8]§r §eNot registered. Use §r§a/register <password> <confirm>§r"}
EXPECT register-success: ... §aRegistration successful. You are now logged in.§r
EXPECT logout: ... §eLogged out. Use §r§a/login <password>§r             # 单条
EXPECT login-success: ... §aLogin successful.§r
EXPECT invalid-password: {"text":"Incorrect password."}
EXPECT login-after-failed-attempt: ... §aLogin successful.§r
EXPECT changepassword: ... §aPassword changed. All previous sessions have been revoked.§r
EXPECT logout2: ... §eLogged out. Use §r§a/login <password>§r
EXPECT login-new-password: ... §aLogin successful.§r
EXPECT missing-slash: ... §cUse commands. To log in: §r§a/login <password>§r
EXPECT gui-unavailable: ... §eNo client window is available on Minecraft 1.6.4. Please use §r§a/login <password>§r§e.§r
EXPECT command-denied: {"text":"You cannot use this command before logging in."}
SCENARIO_DONE chat ...
```

- 注册自动登录（`autoLoginOnRegister=true` 默认）；`/logout` 只发一条；错密计数；`/changepassword` 后旧密码失效、新密码可登录；未认证时的非白名单命令 `/time set day` 被命令管理器拦截；未带 `/` 的 `login <password>` 被 `ServerChatEvent` 拦截并回 missingSlash 提示（未广播、未入聊天日志）；`/login gui` 明确提示 1.6.4 无窗口登录。
- 周期提醒：10 s 间隔的短 chat 提醒实测出现（`… Please log in: /login <password> (50s)`、`(40s)`、`(30s)`）；`chatReminderDisplay=title` 在 1.6.4 明确 WARN 后走 chat。
- **视觉留白**：颜色/粗体通过 `§` 码下发（wire 已验证含 `§8§b§a…`）；**真实 1.6.4 图形客户端的实际渲染（字体、§ 解析、可读性）未实测——UNVERIFIED**。

---

## 6. 管理命令、审计、数据库（最终 jar，已实测）

证据：`evidence/audit-final-admin-run.log`、`evidence/unilogin-final.db`、`evidence/config-generated.json`。

- RCON（`CONSOLE` 身份）同步命令实测：`unilogin help`、`unilogin reload`（回 `§aConfiguration and language files reloaded.`）、`unilogin purge 1`（回 60 s 确认提示，audit `ADMIN_CMD purge PROMPT {days:1}`）；`unilogin unregister AdminMade2`、`unilogin register AdminMade2`、`unilogin changepassword Final164 …`、`unilogin info Final164`、`unilogin unban NoSuchPlayer` 等**异步**命令通过 audit 证实执行成功/拒绝（RCON 原版协议在命令返回后关闭连接，异步成功回复看不到，属预期；控制台可见）。
- audit 事件实测：`ADMIN_CMD`（reload/purge prompt/register/changepassword/info/unban/unregister）、`REGISTER`（self 与 admin；无密码/hash/盐/IP 以外敏感字段）、`PASSWORD_CHANGE`（actorSelf true/false）、`LOGOUT`（COMMAND_LOGOUT）、`TEMP_BAN`（早期运行错密导致）、`UNBAN`（早期运行）；`IDENTITY_CONFLICT/MIGRATION/PREMIUM_RENAME/RESTORE_FAILURE/SCHEMA_FAILURE` 在本 1.6.4 分支对应能力不存在或未触发（代码保留事件路径，未实测）。
- DB（`evidence/unilogin-final.db`）：`unilogin_accounts`（Final164）与 `unilogin_meta`（`schema_version=1`）；`uuid` 与 `offline_uuid` **均为 NULL**；`auth_source='OFFLINE'`；`password_hash` 形如 `$unilogin$bcrypt-sha256$12$…`（75 字符存储，cost 12；不记录明文）；admin `unregister` 后 `AdminMade2` 行已删除；`changepassword` 后 hash 变化。早期运行还验证：`unilogin register` 建号、`unilogin unregister` 删除在线/离线账号、`unilogin unban` 对账号/IP 分支、`unilogin info` 字段输出、`unilogin reload` 后配置重载（见本次会话记录）。
- 审计文件仅 1 行 1 JSON（UTF-8，无缩进），无密码/哈希/密钥字段。

---

## 7. 干净停服（已实测）

RCON `stop` → 服务端 `Stopping server`；随后日志：

```text
[STDOUT] [UniLogin] [INFO] UniLogin storage: WAL checkpoint complete (pages=0)
[STDOUT] [UniLogin] [INFO] UniLogin runtime stopped
[Minecraft-Server] Stopping server
```

- 退出后：25795/25796 监听为 0；`config/unilogin/` 只剩 `config.json` 与 `unilogin.db`（77,824 B；**无 `-wal`/`-shm`**，WAL 已 checkpoint）；最终 admin run 与 final smoke run 均如此。

---

## 8. UX_STANDARD 在 1.6.4 的适配状态

| 标准项 | 1.6.4-Forge 状态 |
| --- | --- |
| 新增配置 `protocol.chatReminderIntervalSeconds=10` / `chatReminderDisplay=title` / `isolationMode=lockdown` | **已实现**（生成、校验、reload 生效；非法值回退+`invalidKeys`；见 `Legacy164Test`） |
| GUI 标题/眼睛图标/Attempts/Time left/小窗口布局 | **未实现**：本分支不提供客户端 GUI（无 client-only 类） |
| 聊天短文案（register guide 仅 `/register`；login guide `/login`；`/logout` 单条；错密/成功短句） | **已实现并 E2E 实测**（en_us；其余 9 语种保留含义等价的既有译文，不含新建的 `guiButton` 占位） |
| 可点击 `[Window login]` | **不可行**：1.6.4 无 ClickEvent；纯文本提示 `/login <password>`；`/login gui` 提示无窗口可用 |
| 常驻彩色 title + 每秒倒计时（默认） | **不可行**：1.6.4 无 Title/Actionbar 包；`chatReminderDisplay=title` 明确 WARN 后降级为每 10 s 聊天短提醒（`(Ns)` 倒计时）；`chat` 同效；`0` 关闭周期提醒（初始 guide 仍发 1 条，未单独 E2E 0 值） |
| GUI 模式 success 绿字 | 不适用（无 GUI）；聊天成功行为绿字 `§a…` |
| 客户端本地封锁 / ghost 修正 | 无客户端模块 → 无本地预测封锁；**服务端**：`BreakEvent`/`InteractEvent` 取消 + `Packet53BlockChange` 回写、移动锚点回拉、伤害/饥饿/氧气/拾取/丢物/开容器/睡觉等 Forge 事件取消（见 §9 限制）；**未用真实客户端验证** |
| `lockdown` | **默认，已实现**：锚点位置回拉（tick + `setPlayerLocation`）、事件取消；E2E 已验证未认证命令/聊天拦截；移动/挖放/ghost 回写仅代码级，**未 E2E/真客户端验证** |
| `void` 隔离 | **未实现**：`protocol.isolationMode=void` 被配置校验接受，但 runtime 启动时 WARN 并**退回 lockdown**（不声称 void 可用） |
| 10 语种 | 资源 10 份、key parity 163/163，单元测试验证；E2E 只跑 en_us |
| 默认 `authTimeoutSeconds` | 60（契约/UX 默认；已单元测试）；超时踢出路径代码存在但**未等 60 s E2E**（UNVERIFIED） |

---

## 9. 已知限制、未验证项与偏差（务必如实阅读）

**未实现（UI/能力断代）：**

1. **无客户端 GUI**（`client` 包不存在）：1.6.4 只提供服务器侧 + 纯原版聊天命令路径；同一 jar 可放客户端但不加载任何客户端类（无 LWJGL/GuiScreen 依赖），因此“Universal”表现为“纯服务端逻辑的单一 jar，客户端无副作用”。UX 标准中 GUI 相关项 **UNVERIFIED/未实现**。
2. 无 Title/Actionbar、无点击聊天/悬浮文本；`chatReminderDisplay=title` 降级 chat（明确日志）。
3. 无 `void` 维度隔离；`isolationMode=void` 接受但不生效并 WARN 退回 lockdown。
4. 无 TrueUUID / premium / `binduuid` / `migrate` / `AuthSource.PREMIUM_VERIFIED`；`AuthSource` 仅 `OFFLINE`/`UNKNOWN`；`uuid`/`offline_uuid` 恒 NULL（API 用稳定虚拟 UUID，见 `Legacy164Test`）。`/unilogin binduuid|migrate` 回 `unilogin.error.unsupported_1_6_4` 并 audit DENIED。
5. `pending_restore` / `inventoryBackup` / `safeSpawn` / `blindness` 未实现：`ConfigManager` 沿用 1.7.10 的拒绝逻辑（非默认值 → `invalidKeys` + 回退，日志说明），`Legacy164Test` 的默认配置只含默认 false。
6. 无客户端语言自动探测（`Packet204ClientInfo` 未接入）：使用 `language.defaultLocale`（默认 `en_us`）或 reload 后配置的 locale；10 个语种资源可通过默认语种/自定义语言文件切换，但 E2E 只验证 en_us。
7. 无 Netty inbound 包级 guard；1.6.4 命令拦截通过运行时替换 `MinecraftServer.commandManager`（`UniLoginCommandManager`，反射可写 private final 字段，**Java 8 实测成功**；若 JVM 安全设置禁止则 WARN 并仅保留 FML 命令 fallback——在 Java 17+ 强封装 JVM 上未测试也不承诺）；tab 补全过滤同 wrapper 实现（未 E2E 驱动）。
8. 保护层：`LivingSetAttackTargetEvent` 与 `PlayerOpenContainerEvent`/`PlayerSleepInBedEvent` 在 1.6.4 **不可 cancel**（前者的 setCanceled 会抛 `IllegalArgumentException`，已实测并修正）：攻击目标选择无法取消（依赖 `LivingAttackEvent`/`LivingHurtEvent` 取消伤害）；开容器用 `@HasResult` DENY，睡觉设 `EnumStatus.OTHER_PROBLEM`。**除聊天/命令拦截外，挖放/攻击/移动/容器/ghost 回写等保护仅完成代码与编译，未做真实客户端 E2E**，请按 UNVERIFIED 对待。
9. 账号临时封禁（`bans.account.threshold=5` → `ERR_ACCOUNT_TEMP_BANNED` + `TEMP_BAN` audit）逻辑与存储路径沿用 1.7.10 测试覆盖，但 1.6.4 E2E 只验证了单连接 3 次错密踢出；未单独 E2E 触发账号封禁阈值。IP 维默认关闭；`proxy.mode != NONE` 明确 WARN 并禁用 IP 维度功能（fail-closed），未实现代理头解析；`bans.ip.enabled` 仅对 `ipConfirmed`（非回环、非 trustedProxies）生效，本地 E2E 因此不触发。
10. `pendingRestore`/IP session 未 E2E；本地回环 `ipConfirmed=false`，IP 会话默认 `enabled=false`。`session.ipSession.*` 配置校验保留。
11. 超时（60 s）踢出、非白名单命令主动拒绝（已实测 `/time`）、`/unregister`、`/unilogin forcelogin`、`/unilogin purge confirm` 等分支未全部 E2E；`/unregister`/`forcelogin`/`purge confirm` 代码存在并由共享单元测试（Storage）覆盖存储部分，但 1.6.4 运行时未逐一实跑——UNVERIFIED。`unilogin forcelogin` 需要在线玩家，E2E 未覆盖。
12. RCON 异步命令（register/unregister/changepassword/info/unban/purge confirm）的结果回复在 RCON 连接关闭后不可见（原版行为）；已用 audit + DB 证实其效果。控制台实机输入未单独测试（代码路径相同）。
13. 真实 1.6.4 **图形客户端**入服、视觉渲染（`§` 颜色/粗体/多语种字形）、LAN、正版 online-mode 均未测；在线模式（`online-mode=true`）下 1.6.4 无强可信验证，本分支按离线/未知处理（不提供 premium 断言），未实机验证。
14. `void`/GTNH 等跨版本/整合包场景不适用于 1.6.4；跨加载器互通不适用（1.6.4 仅 Forge 由本分支覆盖；Legacy Fabric 1.6.4 未实现，任务书明确“首轮不实现”）。
15. 依赖版本按 1.7.10 组（sqlite-jdbc 3.46.1.3 / H2 2.1.214 等，Java 8 可用）嵌套打包；H2 之外的 MySQL/MariaDB/PostgreSQL 驱动只做了 **类加载路径/打包** 验证（H2 由 `StorageTest` 实测），未有真实 MySQL/MariaDB/PostgreSQL 服务器 E2E——UNVERIFIED。
16. 已知构建环境要求：JDK 8 自动发现失败时必须 `-Pjdk8Home`；首次构建需网络（或 `-Pproxy`）；构建会把约 25 MB 输入与解压/生成产物放 `build/`（clean 后重下）；运行时需要可写 `<gameDir>/config/unilogin/lib`（不可写则尝试系统临时目录，仍失败则依赖包不可用 → 认证 Fail-Closed 并 ERROR）。
17. 字节码 major 51（见 §1）；主代码用 `-source 8 -target 8` 编写但仍受 major 51 的类文件限制（无 default/static interface method 等）。实测 JDK 8 运行通过；Java 17+ 上 Forge 1.6.4 本身不受支持，未承诺。

**与冻结契约的偏差**：协议字节/AAD/消息格式/错误码、Schema/DB 语义、API 签名/虚拟 UUID 策略未改；1.6.4 适配差异（major 51、嵌套依赖、无 GUI/premium、UX 降级）均记录于此及 `CONTRACT.md`。未修改 main/契约/任务书/其他分支。

---

## 10. 证据文件与复现入口（scratch）

`D:\Project\UniLogin-scratch\impl-164-forge\`：

| 文件 | 内容 |
| --- | --- |
| `evidence/final-clean-build.log` | 最终 `./gradlew clean build` 全输出（57 tests OK, 35 s） |
| `evidence/server-final-admin-run.log` | 最终 jar 启动 + 管理命令运行 + 停服日志 |
| `evidence/audit-final-admin-run.log` | 最终 jar 的 `logs/unilogin-audit.log`（REGISTER/LOGOUT/PASSWORD_CHANGE/ADMIN_CMD 等） |
| `evidence/unilogin-final.db` | 最终 SQLite（Final164 行，uuid/offline_uuid NULL；meta schema_version=1） |
| `evidence/config-generated.json` | 默认生成配置（含 1.6.4 UX 键） |
| `evidence/rawclient-logs/*.log` | raw 1.6.4 客户端五次场景日志（proto-register / proto login+replay / badpw / chat / final smoke） |
| `evidence/Raw164Client.java` | raw 1.6.4 客户端源码（独立 E2E harness；手动实现 FML 6.4 握手与 FML 补丁的 Packet1Login 解析） |
| `probe/` | 工具链探针：官方 jar、MCP zip、`mappings/`、`gen_mappings.py`、SpecialSource、FG 1.2/1.1 源码等 |
| `PROBE-NOTES.md` | 工具链侦察笔记 |
| `server164/` | 可复跑 scratch 服务器（含 `server.properties`、`mods/`、world、DB） |
| `start-server.ps1`, `rcon.py`, `rawclient/Raw164Client.java` | 启动/RCON/E2E 脚本 |

**复现步骤（简版）**：

```powershell
cd D:\Project\UniLogin-worktrees\1.6.4-Forge
.\gradlew.bat clean build                      # → build/libs/UniLogin-1.0.0-1.6.4-Forge.jar (57 tests OK)
# 在 scratch server164 中（已有 Forge 1345 + MC 1.6.4 + libraries + eula + online-mode=false）
D:\Project\UniLogin-scratch\impl-164-forge\start-server.ps1 -Clean
# raw client（classpath: 反混淆 client jar、反混淆 server jar、build/classes/main、rawclient/classes）
java -cp "<上述>" Raw164Client 127.0.0.1 25795 <Username> chat|proto-register|proto|badpw <Password> out.log
python D:\Project\UniLogin-scratch\impl-164-forge\rcon.py 127.0.0.1 25796 unilogin-smoke-164 "unilogin help"
python D:\Project\UniLogin-scratch\impl-164-forge\rcon.py 127.0.0.1 25796 unilogin-smoke-164 "stop"
```

> raw client 所需 `mc-client-deobf.jar` 为 scratch 探针产物（构建只反混淆 server jar）；产品构建/测试不依赖它，也不随分支交付。原始 raw client 依赖 `Frames`/`Crypto` 源码构造线缆，属 transport/E2E 验证，不替代协议向量单元测试。
