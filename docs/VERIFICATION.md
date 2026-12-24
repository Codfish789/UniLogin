# UniLogin 1.18.2-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过的项在 §6 如实标注，不把构建成功、静态检查或
> raw 协议客户端当作真实 Minecraft 客户端 GUI 证明。测试账号均为一次性本地账号，测试数据库/日志只存在于
> scratch，未入库；本文不记录任何密码、密钥或会话令牌。
>
> - 分支：`1.18.2-Fabric`（orphan，独立历史，无共同父提交；根提交 `54f5ff7`，`git log --oneline` 可查全部后续提交）
> - 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件复制，未改）
> - 统一 UX 基线：`docs/UX_STANDARD.md` 与 main 2026-12-25 更新版逐字节一致
>   （sha256 `80FFC1E5B1B0658C9E83A4FA63A0CF9081C2DEC0D5D3FAAA53A23FFBB41A6457`）；其中
>   “最小的标题”= 快捷栏上方 **actionbar / overlay message**，不是 subtitle；subtitle 只保留命令提示。
>   2026-12-25 追加口径：**迟到 ClientSettings / 语言变化**时 title + subtitle + actionbar 必须按新语言整组刷新
>   （不能只刷新 actionbar），10 语种本地化/占位符/翻译差异有测试，无 Mod/no-hello 路径同标准。
> - 作者/提交者：Codfish789 <codfish@codfish.top>
> - 交付产物：`build/libs/UniLogin-1.0.0-1.18.2-Fabric.jar`（Universal Jar，Java 17 / class major 61）
>   - 大小：**21,779,938 bytes**
>   - sha256：**`4C80DC3DA075762C0865B8FC9A857ED3CCEBDDA139491D1BF68EEDBB0E0F6E0D`**
>   - 构建于 2026-12-25 02:21:23（Asia/Shanghai）；构建日志 `D:\Project\UniLogin-scratch\impl-1182-fabric\build-final3.log`
>   - 下游全部 raw E2E 均针对此 jar（快照 `impl-1182-fabric\final-jar-4c80dc3d.jar`，与 `build/libs` 构建产物逐字节相同）。
> - 证据根目录（scratch，**不在仓库内**）：`D:\Project\UniLogin-scratch\impl-1182-fabric\`

---

## 1. 工具链与环境

| 项 | 实际值 |
| --- | --- |
| OS | Windows（本机 `D:\Project\UniLogin-worktrees\1.18.2-Fabric`） |
| 构建 JVM | `C:\Program Files\Java\jdk-17.0.20.1`（`JAVA_HOME` 显式指向；`java -version` 17.0.20.1） |
| Gradle | Wrapper `gradle-8.8-bin`（`gradle/wrapper/gradle-wrapper.properties`，wrapper jar/脚本入库） |
| Fabric Loom | `1.7.4` |
| Minecraft | `1.18.2`（Yarn `1.18.2+build.4`，v2） |
| Fabric Loader | `0.16.14` |
| Fabric API | `0.77.0+1.18.2`（1.18.2 末版；**运行环境依赖，不内嵌**；无 1.19+ 安全聊天签名 API） |
| 编译目标 | `options.release = 17`，toolchain 17 → class major **61** |
| 内嵌运行库（全部 flat 到主 jar 根） | sqlite-jdbc `3.46.1.3`、mysql-connector-j `8.0.33`、mariadb-java-client `3.3.3`、postgresql `42.7.3`、h2 `2.2.224`、HikariCP `5.1.0`、bcrypt `0.10.2`、bytes `1.5.0` |
| 网络备注 | 机器上 `~/.gradle/gradle.properties` 原配置代理 `127.0.0.1:7897`，本次代理未开（连接拒绝）；Gradle 直连 Maven 成功。首次构建曾因代理失败（`Failed to download ... 1.18.2.json`，`java.net.ConnectException`），移除用户级代理配置并重试后通过（备份 `impl-1182-fabric\..\gradle-user-properties.backup` 可回溯）。`git push` 首轮 `Failed to connect to github.com:443`，后续重试成功推送 `origin/1.18.2-Fabric`（见 §8）。 |

## 2. 真实构建与自动化测试

命令（PowerShell，工作目录为分支根）：

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build --console=plain
```

结果（`build-final3.log`）：

- **BUILD SUCCESSFUL in 32s**；任务：`clean → compileJava → processResources → classes → jar → processIncludeJars → remapSourcesJar(SKIPPED) → compileTestJava → testClasses → remapJar → test → assemble → build`。
- 仅有 2 条 deprecation warning（`ReminderStyleTest` 显式断言保留的旧常量别名 `SUBTITLE_REFRESH_TICKS/MS` 等于新的 `ACTIONBAR_REFRESH_*`，非错误）。
- 测试：**81 tests / 0 failures / 0 errors / 0 skipped**，13 个测试类（`build/test-results/test/TEST-*.xml`）：

| 测试类 | 数量 | 覆盖摘要 |
| --- | ---: | --- |
| `api.ApiSignatureTest` | 4 | API 1.0.0 公共签名/枚举/事件不可泄密 |
| `core.security.SecurityKATTest` | 6 | BCrypt-SHA256 KAT（75 字符）、cost、弱口令/白名单、不 trim |
| `core.protocol.ProtocolVectorsTest` | 9 | 读取 `docs/contracts/protocol-vectors.json`；16 条 wire 向量逐字节往返；AuthSubmit RSA-OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM KAT；篡改/畸形/未知类型分类；RSA-2048 SPKI 294B |
| `core.protocol.NonceLedgerTest` | 5 | nonce 一次性/重放/过期/轮换/上限 |
| `core.config.ConfigAndUtilTest` | 10 | 配置默认值（含 `authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`）、回退/WARN、reload 键、别名、IP/CIDR |
| `core.db.DatabaseTest` | 11 | SQLite 建表/schema=1/WAL/注册登录事务/并发/失败计数/封禁/改名/pending_restore/Consume 乐观版本/purge/H2 嵌入式冒烟/Fail-Closed |
| `core.I18nAuditApiTest` | 8 | 契约 162 键 + 5 个增补键（title×2、subtitle×2、**actionbar×1**）= 167 键 × 10 语种；占位符 parity；**subtitle 无倒计时/次数、actionbar 含 `&6&l{seconds}`/`&6&l{attempts}` 且 10 语种渲染**；非英文 actionbar/subtitle 必须为真实翻译、不得复用英文模板（pt_br 的短标题 "Login" 允许同形）；回退/前缀/审计脱敏/事件枚举/API 事件/SPI |
| `core.client.ClientResetPolicyTest` | 4 | 连接重入/reset 顺序、Challenge 接受/忽略 |
| `core.client.ClientViewPolicyTest` | 7 | GUI 标题/Attempts/真实 deadline、聊天指引、锁定态表、logout 文案、绿字 key、title 显示策略 |
| `core.client.ReminderStyleTest` | 5 | 常驻 title/渐变调色板/倒计时取整/`ACTIONBAR_REFRESH_TICKS=20`/`ACTIONBAR_REFRESH_MS=1000`（旧 subtitle 别名相等）/迟到语言变化时仅对活跃 title 提醒整组刷新（title+subtitle+actionbar）的策略表 |
| `core.isolation.IsolationPolicyTest` | 4 | `lockdown`/`void` 归一化、冲突回退、void 网格点（512 格分散）/返回维度合法化 |
| `core.restore.RestoreCodecTest` | 3 | pending_restore gzip/SHA-256/字段校验 |
| **`fabric.Fabric1182ResourcesTest`**（本分支新增） | 5 | 1.18.2 工具链坐标（MC/Yarn/Loader/API/jar 名/release 17）、`fabric.mod.json` 双入口与依赖、common/client mixin 环境隔离（`ServerPlayerEntityMixin` 在 common，客户端 mixin 只在 client）、void 维度两个 JSON 的空 flat/the_void 结构、契约/UX/VERIFICATION 文档与 LICENSE 存在；jar 名 `UniLogin-1.0.0-1.18.2-Fabric.jar` |

### 2.1 最终 JAR 形状与字节码检查（真实读取 `build/libs/UniLogin-1.0.0-1.18.2-Fabric.jar`）

| 项 | 实测 |
| --- | --- |
| 条目总数 | 3721 |
| `net/minecraft/`、`net/fabricmc/fabric/`、`net/fabricmc/loader/` 类 | **0 / 0 / 0**（未 shade Minecraft/Fabric API/Loader） |
| `META-INF/jars/`（Fabric JiJ） | **0 项**；`fabric.mod.json` 的 `jars` 为 `[]`；所有运行库 flat 在主 jar 根 |
| 内嵌库证据（条目数） | `org/sqlite/JDBC.class` 1、`at/favre/lib/crypto/bcrypt/` 24、`com/zaxxer/hikari/` 83、`org/postgresql/` 534、`com/mysql/` 1108、`org/mariadb/` 331、`org/h2/` 1108 |
| UniLogin 类 | `io/github/codfish789/unilogin/fabric/UniLoginServer.class`、`.../client/LoginScreen.class` 等均在；`javap -verbose` 抽查 `UniLoginServer`、`LoginScreen`、`UniLoginAPI` → **major version: 61** |
| 资源 | `data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`；`assets/unilogin/i18n/` 目录+10 语种（11 项）；`assets/unilogin/lang/` 同样 10 语种；`unilogin.mixins.json`、`unilogin.client.mixins.json`、`UniLogin-1.0.0-1.18.2-Fabric-refmap.json` |
| 清单 | `Implementation-Title: UniLogin`、`Implementation-Version: 1.0.0`、Spec 1.0、Protocol 1、Schema 1、API 1.0.0、`UniLogin-Minecraft-Version: 1.18.2`、`UniLogin-Mod-Loader: Fabric`；内嵌 `META-INF/LICENSE-UniLogin` |
| `fabric.mod.json`（processResources 展开后） | `id=unilogin`、`version=1.0.0`、`environment=*`、main=`...fabric.UniLoginFabric`、client=`...fabric.client.UniLoginFabricClient`、`depends: fabricloader >=0.15.0 / minecraft ~1.18.2 / java >=17 / fabric-api *`；common mixins environment `*`，client mixins environment `client` |
| 源码级 actionbar 证据 | 最终 jar 中 `UniLoginServer` 常量池/字节码含字符串 `unilogin.reminder.actionbar` 与 `reminderActionbarComponent`、`sendTitleActionbarRefresh`，以及 `OverlayMessageS2CPacket` 的中间名引用 `net/minecraft/class_2653`（经 javap 核对）；jar 内 `en_us.json`：subtitle 为 `&b&l/register&r &7<password> <confirm>` / `&b&l/login&r &7<password>`，actionbar 为 `&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}` |

## 3. 真实 Dedicated Server 测试环境

- 目录：`D:\Project\UniLogin-scratch\impl-1182-fabric\server`（独立 scratch，非公共预览目录）。
- 安装：Fabric Installer 1.0.1（`fabric-installer.jar`）：
  `java -jar fabric-installer.jar server -mcversion 1.18.2 -loader 0.16.14 -downloadMinecraft -dir <server>`；
  产出 `fabric-server-launch.jar`（635 B）+ `server.jar`（MC 1.18.2，46,592,587 B）+ `libraries/`。
- `mods/`（48 个 jar）：`UniLogin-1.0.0-1.18.2-Fabric.jar`（最终 jar）+ Fabric API 聚合 jar `fabric-api-0.77.0+1.18.2.jar`
  + POM 解析出的 46 个 Fabric API 模块 jar（`fabric-api-base`、`fabric-networking-api-v1`、`fabric-command-api-v1`、
  `fabric-lifecycle-events-v1`、`fabric-key-binding-api-v1` 等，来自 Maven Central 缓存原版 intermediary 构件；Fabric API 未打进 UniLogin jar）。
- `server.properties` 关键项：`online-mode=false`、`server-ip=127.0.0.1`、`server-port=25590`、`rcon.port=25591`、
  `enable-rcon=true`（一次性本地测试口令，不写入仓库）、`level-seed=1182`、`view-distance=4`、`simulation-distance=4`、
  `allow-flight=true`、`spawn-protection=0`、`sync-chunk-writes=true`、`motd=UniLogin 1.18.2 Fabric E2E`、`max-tick-time=120000`。
- 启动：`java -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui`（JDK 17）。
- 首次全新世界启动（早期基线构建）：`Done (23.203s)! For help, type "help"`；最终 v3 jar 运行日志：
  `[02:22:07] [UniLogin] Fabric 1.18.2 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)`
  `[02:22:19] [UniLogin] Fabric 1.18.2 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)`
  `[02:22:24] Done (4.733s)!`；`Thread RCON Listener started` / `RCON running on 127.0.0.1:25591`；
  `timeout`/强杀重连后重启 `[02:27:03] Done (4.108s)!`。
- 启动生成：`config/unilogin/config.json`（`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、
  `isolationMode="lockdown"`、`authTimeoutSeconds=60` 等）、`config/unilogin/unilogin.db`（SQLite WAL，有 `-wal/-shm`）、
  `logs/unilogin-audit.log`（JSONL）。全程无 Mixin apply 失败、无 `NoSuchMethodError`、无 void 维度加载错误
  （`execute in unilogin:void run summon ...` 成功，说明 1.18.2 直接加载 datapack 维度）。
- 最终 jar 运行期间日志：`server-v3-console.log`（02:22 启动）、`server-v3-after-crash.log`（02:27 硬杀后重启）；
  更早迁移前/基线运行 `server-console.log`、`server-final-console.log`、`server-final-after-crash.log`、`server-v2-*` 等仅作历史，不作为最终证据。
- `grep` 扫描 `src/main/java`：无 `Thread.sleep`/`LockSupport.park`；无测试凭据、数据库或日志进入 git。

## 4. Raw 协议 / 命令端到端（真实 TCP、独立协议客户端，**非真实 Minecraft 客户端**）

工具：`minecraft-protocol 1.68.0`（Node 24）作为无头 1.18.2 客户端（协议 758，`version:'1.18.2'`, `auth:'offline'`），
不安装 UniLogin 客户端 Mod；自定义载荷按 `wire = [u8 messageType] || "ULGN" || u16be(1) || u8 messageType || fields`
直接构造/解析；`AuthSubmit` 使用 Node `crypto` 按 PROTOCOL.md 做 RSA-OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM；
1.18.2 的拆分 title 包（`set_title_text`/`set_title_subtitle`/`set_title_time`/`clear_titles`）与
`action_bar` 包被分别解析；RCON 用真实 RCON 协议查询服务端真值。
测试脚本（scratch，**不入库**）：`fabric-1182-e2e.js`（lockdown / chat / nohello / void / negative）、
`extra-1182.js`（multi / interval0）、`protect-1182.js`（保护与 resync，本地副本修正了 1.18.2 `chat`→`system_chat`
兼容层与 `multi_block_change` 解码）、`hold-void.js` + `reconnect-check.js`（强杀重连兜底）、`rcon.js`。

**在最终 jar `4C80DC3D…` 上，2026-12-25 02:22–02:27（Asia/Shanghai）执行的 11 组 122 项检查全部 PASS：**

| # | 套件 | 命令（参数省略公共 host/port/rcon 开关） | 结果 | 证据（`impl-1182-fabric\`） |
| --- | --- | --- | --- | --- |
| 1 | `lockdown`（默认 title 提醒+协议+命令+权限） | `node fabric-1182-e2e.js --phase lockdown --user V3Lock1` | **35/35 PASS** | `v3-raw-lockdown.log/.json` |
| 2 | `nohello`（**不发送 ClientHello 的 vanilla 路径** + 迟到语言 en→zh→en） | `node fabric-1182-e2e.js --phase nohello --user V3NoHello1` | **15/15 PASS** | `v3-raw-nohello.log/.json` |
| 3 | `locale`（**迟到 ClientSettings 语言变化** en→zh_cn→de_de + 命令反馈/登出/登录本地化） | `node fabric-1182-e2e.js --phase locale --user V3Locale2` | **13/13 PASS** | `v3-raw-locale.log/.json` |
| 4 | `negative`（真实剩余次数/错密踢出） | `node fabric-1182-e2e.js --phase negative --user V3Neg1` | **7/7 PASS** | `v3-raw-negative.log/.json` |
| 5 | `chat`（`chatReminderDisplay=chat`） | 改配置 + `unilogin reload` 后 `--phase chat --user V3Chat1` | **7/7 PASS** | `v3-raw-chat.log/.json` |
| 6 | `interval0`（`chatReminderIntervalSeconds=0`） | 改配置 + `unilogin reload` 后 `node extra-1182.js --phase interval0 --user V3Int0` | **2/2 PASS** | `v3-raw-interval0.log/.json` |
| 7 | `protect`（未认证挖/放拦截+resync+认证后可破坏+重锁） | `node protect-1182.js --user V3Prot1` | **9/9 PASS** | `v3-raw-protect.log/.json` |
| 8 | `void`（`isolationMode=void` 空维度隔离） | 改配置 + reload 后 `--phase void --user V3Void1` | **17/17 PASS** | `v3-raw-void.log/.json` |
| 9 | `multi`（双玩家 void 隔离/回归/actionbar） | `node extra-1182.js --phase multi --userA V3MultiA --userB V3MultiB` | **8/8 PASS** | `v3-raw-multi.log/.json` |
| 10 | `reconnect`（save-all → `Stop-Process -Force` 强杀 → 重启→重连兜底） | `hold-void.js --user V3Crash1` + RCON + 强杀 + `reconnect-check.js --user V3Crash1` | **4/4 PASS** | `v3-raw-reconnect.log/.json`、`v3-stale-void-playerdata.dat`、`server-v3-after-crash.log` |
| 11 | `timeout`（短 `authTimeoutSeconds=10` 夹具：超时清 title/actionbar → Kick 26 → 断开） | 改配置 + reload 后 `node fabric-1182-e2e.js --phase timeout --user V3Timeout1` | **5/5 PASS** | `v3-raw-timeout.log/.json` |

> 说明：最终证据全部在 v3 构建 `4C80DC3D…`（81 tests，含迟到 ClientSettings 整组刷新）上重跑；更早构建
> `C9514C5C…`（107 项，actionbar 迁移后、locale 刷新前）与 `437CE7E4…`（74 项，迁移前）的 raw 记录仅作开发历史，
> **不作为最终交付证据**。`multi` 曾出现一次 raw 脚本自身断言错误（紧凑 Inbox 无 `seq`；跨连接用 A 的 `seq` 过滤 B
> 的 actionbar），改为统计 B 未消费的非空 actionbar 后通过；非服务端缺陷。`locale` 首跑因紧邻 `/register` 后 144ms
> 发 `/login` 被服务端限流（"Too many attempts. Please wait 340 ms"）——限流正常生效，raw 脚本加 1s 冷却后 13/13。

### 4.1 握手、加密与认证基线

- S2C Challenge：1.18.2 实测 `wireLen=370`、首字节/`wireHex` 前缀 `01 55 4c 47 4e 00 01 01 …`（discriminator=messageType=0x01，
  魔数 `ULGN`，协议版本 1），16B nonce、294B RSA-2048 SPKI 公钥（`crypto.createPublicKey` 确认 `modulusLength=2048`）、
  `defaultUiMode=1`、`remainingAttempts=3`、`min=6/max=64`、`challengeTtl=30s`、`authTimeout=60s`。
- C2S ClientHello `wireLen=21`、前缀 `11554c474e000111` → S2C ModeState (`mode=1,guiOpen=1`) + OpenGui (`form=2`，未注册)；
  C2S ModeSwitch `wireLen=9`、前缀 `…0x12` → ModeState CHAT。
- AuthSubmit：实际发出 `wireLen≈352–357`（RSA 密文 256B + IV 12B + AES-GCM 密文+tag），服务端成功解密并校验
  `requestId`、username、nonce；注册/登录/改密后重登录均返回 `AuthResult code=0(OK) authMethod=1(PASSWORD)`；
  命令路径 `/register`、`/login`、`/changepassword`、`/logout`、`/login gui` 均成功；同连接/跨连接的 nonce、重放、
  畸形包由 `ProtocolVectorsTest`/`NonceLedgerTest` 覆盖（纯 JVM）。
- 错误密码：第 1 次 `AuthResult code=1 remainingAttempts=2`；第 2 次 `code=1 remainingAttempts=1`；第 3 次
  `code=1 remainingAttempts=0` 后立即收到 `S2C kick reason=25`（`ERR_TOO_MANY_ATTEMPTS`）；随后同账号再连仍按服务端
  封禁/失败策略处理（账号临时封禁默认 5 次/10 分钟/15 分钟由 `DatabaseTest` 覆盖；本 raw 场景仅验证第 3 次踢出与真实计数）。
- 真实 SQLite 审计日志出现 `REGISTER`、`PASSWORD_CHANGE`、`LOGOUT` 等 JSONL 记录，字段固定且无密码/哈希/盐/令牌。

### 4.2 统一 UX：subtitle 命令化 + actionbar 倒计时/次数（2026-12-25 口径）

`lockdown` 35/35（`v3-raw-lockdown.log`）逐项摘要：

- 初始 CHAT guide 仅 1 条：`[UniLogin] Not registered. Use /register <password> <confirm>`（无 `/login`）。
- Title：`[ Register ]`（`TitleFade` `fadeIn=0 stay=1000000 fadeOut=0` → 常驻；JSON 文本解码后含方括号/单词）；
  切换/登出后 `[ Login ]`。
- **Subtitle 只放命令**：`/register <password> <confirm>` / `/login <password>`（实际包文本：`"&b&l/register&r &7<password> <confirm>"` 解析后的纯文本 `"/register <password> <confirm>"`；`"&b&l/login&r &7<password>"` → `"/login <password>"`）；
  raw 断言 `!/\d+\s*s/` 且不含 `Time left|Attempts left`。**subtitle 不再承载倒计时**。
- **Actionbar（overlay message）**：由 `action_bar` 包每秒到达（新式 `OverlayMessageS2CPacket`）：
  - `Time left: 60s · Attempts left: 3` → `59s` → `58s` … → `49s`（每 ~1.0s 一条；10.5s 窗口内 actionbar 2→12 条，
    chat 仍只有 1 条；subtitle 仅 1 次静态包，不闪烁/不重置 title fade）。
  - Register 表单也显示 `Attempts left: 3`（服务端真实 `remainingAttempts`，来自 Challenge/会话值 3）。
  - 认证成功后：收到 `ClearTitle(true)`（`clear_titles`）**和空 actionbar `""`**；等待 1.3s 后无任何 title/subtitle 或非空 actionbar。
  - `/logout`：CHAT 模式仅一条 `[UniLogin] Logged out. [Window login]`；随即重新收到 `[ Login ]`、`/login <password>`、
    `Time left: 60s · Attempts left: 3`。
  - `/login gui`：打开 Login GUI（`OpenGui form=1`）并清除 title + 空 actionbar；随后 `ModeSwitch → CHAT` 再次出现
    Login title/subtitle/actionbar；AuthSubmit 登录 OK 后再次空 actionbar。
- 其他命令/权限：`/changepassword` 成功、旧会话吊销、新密码重登成功；`/unilogin help` 为公开帮助列表（任何玩家可见，
  设计如此）；非 OP 执行 `/unilogin info <user>` → `You do not have permission to use this command.`；默认禁用
  `/unregister` → `unilogin.error.command_not_allowed` 文案；普通聊天被取消并回 `Use commands...`；`/help` 等非白名单
  命令被取消并回 `You cannot use this command before logging in.`。控制台经 RCON 执行 `/unilogin info V3Lock1` 返回账号
  摘要（Registered/Auth source/UUID/注册时间与 IP/最后登录/失败次数/封禁/IP 会话），`/unilogin gui` 返回 `player_only`，
  `/unilogin reload` 返回 `Configuration and language files reloaded.`（`v3-rcon-admin.log`）。
- `chatReminderDisplay=chat`（7/7）：初始 guide 1 条；约 10s 后 `[UniLogin] /register <password> <confirm> (50s)`，
  20s 后 `(40s)`（单行短提醒，带秒数）；**无任何 title 包、无任何 actionbar 包**；聊天 `/register` 仍成功。
- `chatReminderIntervalSeconds=0`（2/2）：仅初始 1 条 guide；12.5s 内 `titlePackets=0 actionbars=0 chatCount=1`。
- 未安装 Mod/无 ClientHello 路径（`nohello` 15/15，`v3-raw-nohello.log`）：客户端**从不发送 ClientHello**；宽限后（约 2s）
 服务端降级 CHAT 并发送同一条 guide + `[ Register ]` + `/register <password> <confirm>` + actionbar
  `Time left: 58s · Attempts left: 3`（每秒 58→57→56→55，共 4 条，无聊天刷屏）；`/register` 成功后
  `clear_titles` + 空 actionbar、无后续 title/actionbar；`/logout` 单条 `[UniLogin] Logged out. /login <password> or /login gui`
  （无客户端路径为 usage 提示、无点击按钮），重新显示 `[ Login ]` + `/login <password>` + `Time left: 60s · Attempts left: 3`；
  `/login` 经聊天成功后再次清除 title + actionbar。这证明 **title + subtitle + actionbar 不依赖客户端 Mod/hello**。
- **迟到 ClientSettings / 语言变化（i18n 兼容，`locale` 13/13 + `nohello` 15/15）**：
  - `locale`（有 ClientHello；V3Locale2，`v3-raw-locale.log`）：初始 en_us 收到 `[ Register ]` /
    `/register <password> <confirm>` / `Time left: 60s · Attempts left: 3`。随后发送 1.18.2 `settings{locale:"zh_cn"}`：
    服务端立即整组重发 **TitleFade(0,1_000_000,0) → Title `[ 注册 ]` → Subtitle `/register <密码> <确认密码>` →
    Actionbar `剩余时间：60秒 · 剩余尝试次数：3`**（三个都换成 zh_cn，不是只有 actionbar）；下一秒 actionbar
    `剩余时间：59秒…` 继续中文递减。命令反馈也随新语言：`/help` 被拒 `未登录时不允许使用该命令。`；`/register`
    成功 `注册成功，已自动登录。` + 空 actionbar；`/logout` 单条 `[UniLogin] 已登出。 [窗口登录]` 并重显
    `[ 登录 ]` / `/login <密码>` / `剩余时间：60秒 · 剩余尝试次数：3`。再发 `settings{locale:"de_de"}`：整组刷新为
    `[ Anmelden ]` / `/login <Passwort>` / `Verbleibende Zeit: 60s · Verbleibende Versuche: 3`；`/login` 成功
    `[UniLogin] Anmeldung erfolgreich. Willkommen zurück!` 并清空 title + actionbar（empty overlay）。
  - `nohello`（不发 ClientHello）：英文提醒显示中发送迟到 `settings zh_cn` → 整组刷新为
    `[ 注册 ]` / `/register <密码> <确认密码>` / `剩余时间：55秒 · 剩余尝试次数：3`；再发 `settings en_us` → 整组刷新回
    `[ Register ]` / `/register <password> <confirm>` / `Time left: 55s · Attempts left: 3`。随后英文指令流程照常通过。
  - 实现：`ServerPlayNetworkHandlerMixin#onClientSettings`（TAIL）→ `UniLoginServer#onClientLocale` 对比规范化后的
    新旧 locale；仅当“当前确实显示常驻 title 提醒”时调用 `sendPersistentTitleStart` 整组重发（
    `ReminderStyle.shouldRefreshTitleOnLocaleChange`: titleShown && UNAUTHENTICATED && CHAT && display=title && interval>0）。
    display=chat / interval=0 / GUI / 已认证不因语言变化启动 title/actionbar；chat 提醒与命令反馈本身由 `localeFor` 即时取新语言。
  - 10 语种保障（`I18nAuditApiTest` 8 项）：`unilogin.reminder.actionbar` 在全部 10 语种均存在、占位符
    `{seconds}`+`{attempts}` 一致、`&6&l{seconds}`/`&6&l{attempts}` 金色加粗、灰标签 `&7` + `&8·` 分隔、单行且
    ≤160 字符；`subtitle.register/login` 10 语种全部为静态命令提示（无 `{...}`、无 `&6` 倒计时、无 `Use `）；
    非英文语种的 actionbar 与 subtitle 必须与 en_us 模板不同（真实翻译；pt_br 的短标题 “Login” 例外允许同形）。
    `ReminderStyleTest`（5 项）覆盖语言变化刷新策略真值表。其余 7 种非英文（es/fr/ja/ko/pt/ru/zh_tw）为单测，
    raw 语言切换实测覆盖 zh_cn / de_de / en_us；真客户端字体渲染仍未验证（§6）。
- 错误密码场景（`negative` 7/7）的 actionbar 真实计数：第 1 次错密 `remainingAttempts=2` 后约 1s 的 actionbar 为
  `Time left: 58s · Attempts left: 2`；第 2 次错密 `remainingAttempts=1` 后为 `Time left: 57s · Attempts left: 1`；
  第 3 次错密 `remainingAttempts=0` → `kick reason=25`（actionbar 由连接终止清空）。
- 超时路径（`timeout` 5/5，V3Timeout1；`authTimeoutSeconds=10` 合法夹具经 reload 生效，测后恢复 60）：进入 CHAT 后
  收到 `[ Register ]` 与 `Time left: 10s · Attempts left: 3`；到点约 10s 时依次收到 `S2C kick reason=26`
  （ERR_IDLE_TIMEOUT）、`clear_titles`、空 actionbar `""`、`kick_disconnect "Login timed out (10s). Please reconnect and log in."`。
  证明超时踢出同样清除 title + actionbar（空 overlay）后再断开。
- 本机能验证的“绿色确认”仅限服务端成功文案键（`unilogin.chat.register.success` / `login.success` 的绿色 `&a` 模板）；
  raw 客户端只看到纯文本 `Registration successful` / `Login successful`，**颜色/视觉渲染未经真实客户端确认**。

### 4.3 未认证保护、ghost resync 与认证后对照（`protect` 9/9）

`protect-1182.js`（raw 不含客户端 Mod）对 V3Prot1 发送真实 `block_dig` START/STOP 与 `block_place`：

| 检查 | 结果 | 服务端/客户端证据 |
| --- | --- | --- |
| 未认证挖/放收到权威方块回发 | PASS | 目标 `(-6,52,0)` 收到多条 `block_change`，block state **8**（grass block，非 air）；`locked_block_action_gets_authoritative_resync` |
| 未认证挖掘不破坏方块 | PASS | 上述回发全部非 0 / 非 air；`locked_dig_does_not_break_block` |
| 未认证期间仍有 Register 提醒且未断线 | PASS | title `[ Register ]` + 1 条 guide，连接保持；`locked_still_title/guide_only`、`locked_no_disconnect` |
| 聊天 `/register` 认证 | PASS | `Registration successful`，`register_authenticates` |
| 认证后真实破坏方块 | PASS | 原目标被破坏后，服务端通过 1.18.2 分组方块更新 `multi_block_change` 发送 state **0（air）**；`authenticated_block_break_changes_block_to_air`（varlong：低 12 位 local、高位 state，section 坐标×16 → world `(-6,52,0)` type 0） |
| 认证后无多余 resync | PASS | 目标变化最后一条即 state 0，无再次非 air 覆盖；`no_resync_after_auth_break` |
| `/logout` 重锁后再挖/放 | PASS | 对另一实体方块 `(-5,52,0)` 再次收到 `block_change` state **8**；`relocked_block_action_gets_authoritative_resync` / `relocked_dig_does_not_break_block` |
| 全程无异常断线 | PASS | 日志无 kick/exception |

补充真值：早期迁移前构建的 raw 探针曾用 RCON `execute if block -7 51 0 minecraft:air` 得到 `Test passed` 作为
历史旁证；**最终 v3 构建**的证据以 `v3-raw-protect.*` 为准：未认证 START/STOP/place 目标 `(-6,52,0)` 仅收到
state 8 非 air 回发，认证后同一目标收到 `multi_block_change` 解码的 state 0（air），重锁后 `(-5,52,0)` 再次回发
state 8 且未被破坏。
未认证移动拦截（`onMovePacket` 拉回）、伤害免疫（`ServerPlayerEntityMixin`）、容器/背包/交互限制的 raw 断言未在本轮
逐一单独发送；移动拦截在保护测试中表现为玩家保持在服务端锚点/未掉出；其余由代码路径与 1.20.1 基线同源逻辑承担，
真实客户端本地预测封锁见 §6。

### 4.4 `void` 空维度隔离（`void` 17/17 + `multi` 8/8 + `reconnect` 4/4）

`void`（V3Void1，`v3-raw-void.log`；`isolationMode=void` 由配置 + `unilogin reload` 生效，无需重启）：

- 未注册连接后 RCON 真值：`Dimension="unilogin:void"`、`playerGameType=3`（SPECTATOR）、
  `Pos=[-487423.5d, 100.0d, 347648.5d]`；同时收到 Register title、命令副标题 `/register <password> <confirm>` 与
  actionbar `Time left: 60s · Attempts left: 3`（虚空里的常驻提醒照常）。
- 聊天 `/register` 成功 → `AuthResult OK` + 清 title + 空 actionbar；1.2s 后 RCON 真值：
  `Dimension="minecraft:overworld"`、`playerGameType=0`（SURVIVAL）、`Pos=[-7.5d, 57.0d, -5.5d]`（进入前记录的原位置/原 gamemode）。
- `/logout` → 单条 `Logged out. [Window login]` → RCON：重新进入 `unilogin:void`、`playerGameType=3`；
  收到 `[ Login ]`、`/login <password>`、`Time left: 60s · Attempts left: 3`。
- `/login gui` → `OpenGui form=1`，RCON 仍为 `unilogin:void`（未认证留虚空）；`ModeSwitch → CHAT` 后 `/login` 成功 →
  回 `minecraft:overworld`、`playerGameType=0`；空 actionbar 且之后无非空 actionbar。
- 多玩家（`multi` 8/8，V3MultiA/B）：两未认证玩家同时处于 `unilogin:void` + `playerGameType=3`，位置
  `(200704.5,100,-395263.5)` 与 `(228864.5,100,265216.5)`，水平间距 `dx=28160, dz=660480`（≥512 格；逐 UUID 分散，
  彼此不渲染/不可见）；两者均收到 actionbar（attempts=3）。A `/register` 后回 overworld survival，B 仍留 void spectator
  且继续收到非空 actionbar；B 随后 `/register` 也回 overworld survival。
- 强杀重连兜底（`reconnect` 4/4，V3Crash1）：raw 客户端未认证停在 void → RCON `save-all` → 检查
  `world/playerdata/0798415d-6a4c-332a-b81a-ce6ab74cb294.dat`（gzip 687B → NBT 1102B）**含 `Dimension unilogin:void`**
  （快照 `v3-stale-void-playerdata.dat`）→ `Stop-Process -Force` 硬杀服务端与客户端 → 重启（`[02:27:03] Done (4.108s)!`）→ 重连：
  服务端日志 `void isolation: rescued V3Crash1 from stale void playerdata to overworld spawn (0.5,54.0,0.5) gamemode=SURVIVAL`
  → `V3Crash1 -> unilogin:void at (-295935.5,100.0,-516095.5) [return minecraft:overworld (0.5,54.0,0.5) gamemode=SURVIVAL]`
  → 重连客户端先处于 void spectator 且收到 Register title（`titlePackets=2`），`/register` 成功后
  `returned to minecraft:overworld at (0.5,54.0,0.5) gamemode=SURVIVAL`；RCON 确认 `Dimension=minecraft:overworld`、
  `GameType=0`、`Pos=[0.5,54.0,0.5]`。未永久困在 void。
- `void` 维度本身由 jar 内两个 JSON 定义并在 1.18.2 服务端直接加载；未认证玩家为 spectator（无掉落/伤害/交互），
  认证后回到正常玩法；其他世界/正常玩家不受影响（B 仍能正常留在 void，A 返回后正常）。

### 4.5 配置与 reload

- 默认生成配置（首次启动）：`protocol.chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、
  `isolationMode="lockdown"`、`authTimeoutSeconds=60` 等；最终 jar 启动时再次确认。
- `unilogin reload`（控制台/RCON）在不重启的情况下使 `chatReminderDisplay`（title↔chat）、
  `chatReminderIntervalSeconds`（10↔0）、`isolationMode`（lockdown↔void）对新会话/下一周期生效（本轮 §4.2–4.4 全部通过
  reload 切换配置后得到对应 raw 证据）；在线未认证会话在 reload 时的 title/chat 切换由 `onReminderConfigChanged` 处理，
  void 切换以“新会话/下一次重锁”生效（重锁 `relockAfterLogout` 走当前模式，已在测试中覆盖 `/logout` 进 void）。
- 非法值（`isolationMode`/`chatReminderDisplay`）回退默认并 WARN、大小写/trim 归一化由 `ConfigAndUtilTest` 纯 JVM 覆盖，
  未在真实服务端逐项做非法配置 raw 测试。
- 配置边界实测：`authTimeoutSeconds=8` 低于文档下限（10–600）时被回退为 60（首次 timeout 夹具因此未在 16s 内超时，
  属于配置校验生效）；改用合法值 `10` 后 `timeout` 5/5 通过。`authTimeoutSeconds` 仅影响新会话，已在 reload 后新连接上验证。

## 5. 自动化测试与安全/契约基线覆盖（纯 JVM）

- **协议/KAT**：`ProtocolVectorsTest` 9 项读取冻结向量；BCrypt-SHA256 KAT 75 字符；RSA-OAEP-SHA-256(MGF1-SHA-256)
  显式参数、AES-128-GCM 固定 key/IV/nonce 轮转；默认 MGF1-SHA1 必须失败；AAD 篡改/坏 tag/截断/尾随/错误类型/
  未知 discriminator/超长均按契约分类；nonce 防重放/过期/轮换。
- **密码策略/存储**：75 字符硬白名单（不可放开）、不静默 trim、危险字符拒绝、min≥6/可配到 128、BCrypt cost 12、
  自动升级迁移、旧哈希并发失效；数据库 `DatabaseTest` 11 项覆盖 SQLite WAL/schema=1/事务/唯一冲突/并发注册仅 1 成功/
  失败计数封禁/解封/pending_restore 乐观版本/改名/purge/Fail-Closed/H2 嵌入式冒烟。
- **i18n/审计/API**：10 语种 167 键 parity；actionbar 新键在 10 语种均含 `&6&l{seconds}`/`&6&l{attempts}`、单行、旧
  subtitle 不再含 `{seconds}`/倒计时；非英文 actionbar/subtitle 必须为真实翻译（不得复用英文模板；pt_br 短标题
  “Login” 同形例外）；迟到 ClientSettings 的整组刷新策略（`ReminderStyle` 5 项真值表）；`{prefix}` 不递归；
  AuditLog 事件枚举/脱敏/轮转；API 1.0.0 签名与事件隔离；
  SPI/TrueUUID 保守默认（`PremiumStatus`/`PremiumVerifier` 语义）。
- **UX 策略**：`ClientViewPolicyTest` 7、`ReminderStyleTest` 5、`IsolationPolicyTest` 4、`RestoreCodecTest` 3、
  `ClientResetPolicyTest` 4、`Fabric1182ResourcesTest` 5。

## 6. 未验证项与限制（如实）

以下项目**未在本分支实测**，不得视为通过；需真实 1.18.2 客户端/其他环境或跨分支协作补齐：

1. **真实 Minecraft 1.18.2 客户端（GUI 及全部视觉/客户端行为）— UNVERIFIED**
   - 未启动真实 1.18.2 客户端或 Loom `runClient` 连接本服务端；因此以下均未经实机/截图验证：GUI 的 Register/Login
     标题、去 UniLogin/First-time 文案、眼睛按钮的显示/斜线绘制/独立切换/悬浮 tooltip、Time left/Attempts left 的
     位置与排版（输入框下/按钮上）、854×480（GUI scale 2）下不重叠/不裁切、1280×720 美观度、Esc 锁定、Enter/Tab、
     `/logout` 重开 GUI、成功绿字颜色、客户端资源本地化渲染。
   - 常驻 title 的**视觉**效果（渐变颜色、加粗、是否闪烁、缺字）、actionbar 在真实 HUD 上的位置/可读性/颜色（灰标签、
     金色加粗数字）只通过 raw 协议文本/包序验证；**未用真实 framebuffer 或截图确认**。raw 客户端的 title/subtitle/
     actionbar 事件解析证明服务端发出正确包与内容，不等同于真实客户端渲染验证。
   - 客户端本地 ghost 封锁（`MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin`：未认证时不预测挖/放/攻击/
     使用实体）只通过编译、Yarn 1.18.2 目标方法/签名核对、mixin refmap 生成与策略单测覆盖；**未在真实客户端验证
     客户端不发交互包/无 ghost**。本轮 raw `protect` 9/9 只证明**服务端**取消 + 权威 resync + 认证后破坏。
   - 真实客户端加载 `fabric.mod.json` 双入口/两个 mixin 配置/refmap（尤其 client mixins 与 LoginScreen 的 1.18.2
     `MatrixStack`/旧 `ButtonWidget` 工具提示实现）未实机启动验证；仅服务端启动（common mixins 实际 apply）与源码/
     jar 静态核对通过。
2. **TrueUUID**：1.18.2 无上游 TrueUUID 构建；`TrueUuidBridge` 为反射软集成，类不存在时解析为 no-signal（保守：不自动
   放行、要求密码）；未与真正 TrueUUID 1.20.1+ 类联调。强可信正版/自动建号/改名/冲突路径的真实插件联调未测（SPI/
   `PremiumStatus` 语义由 JUnit 与 `TrueUuidBridge` 静态逻辑覆盖）。
3. **其他数据库后端**：SQLite 经真实服务端 + JUnit 实测；H2 仅嵌入式 JUnit 冒烟；MySQL/MariaDB/PostgreSQL 的驱动
   已 flat 内嵌并有代码路径/JUnit 之外未做真实服务器联调 — **未实测**。
4. **跨加载器互通**：`1.18.2-Forge` 为并行实现分支；本分支未对其最终 jar 做 raw 客户端互通/共享数据库 E2E，也
   未执行 Forge 端交叉验证。已保证同一 `unilogin:auth` wire（`[u8 messageType]||appFrame`）与同一 `protocol-vectors.json`
   测试；**互通结论待 lead/verifier 跨端验证**，不宣称已通过。
5. **真实服务端覆盖边界**：移动/伤害/容器/实体交互/Tab 补全拦截未全部逐包 raw 断言（部分由 mixin 目标验证 + 基线同源
   单测）；`online-mode=true`、正版 UUID/改名/皮肤、LAN、代理模式（NONE/ trusted proxies/Bungee/Velocity）、防顶号
   在真实网络下的 E2E 未逐一实测（策略/单测覆盖）；停服排空/checkpoint 的 raw 观测未单独记录（超时踢出与清
   title/actionbar 已在 `timeout` 套件验证：Kick 26 + 空 overlay）；`safeSpawn`/`inventoryBackup`/`pending_restore` 与 `void` 组合仅策略单测（同时开启回退 lockdown
   + WARN），未实机组合测试。
6. **i18n 视觉/字体**：10 语种键 parity、占位符、actionbar 模板、`&` 颜色码解析均由 JUnit/`I18n.stripColors` 验证；
   raw 迟到 ClientSettings 语言切换实测 zh_cn / de_de / en_us（含整组刷新、命令反馈、登出/登录、no-hello 路径）；
   其余 7 种非英文（es/fr/ja/ko/pt/ru/zh_tw）只有单测模板/翻译差异校验，未逐个 raw 连接；游戏内字体对
   `·`/中日韩假名/西里尔/阿拉伯数字的渲染未真客户端检查（en_us/zh_cn/de_de raw 仅解码文本）。
7. **安全边界（设计使然）**：RSA+AEAD 信封只保护 GUI 提交（防被动窃听/重放，不防主动 MITM）；聊天命令路径为
   原版明文（服务端日志脱敏/白名单管理），未宣称为加密通道。
8. **构建环境**：本次构建时 `127.0.0.1:7897` 代理不可用，走直连 Maven；如需代理环境请确保代理可用或直连。重新
   构建会改变 jar 内 zip 时间戳从而改变 sha256；功能等价，但本记录的证据绑定 `4C80DC3D…` 这一构建。

## 7. 与冻结契约 / 统一 UX 标准的一致性说明

- **冻结契约偏离：无**。`Spec 1.0 / protocolVersion 1 / schemaVersion 1 / API 1.0.0 / Mod 1.0.0` 未变；`wire` 仍为
  `[u8 messageType] || "ULGN" || u16be(1) || u8 messageType || fields`；补充配置键/默认值、Schema/API/事件未改。
  `docs/contracts/*`（7 文件）与 main 当前内容逐文件 sha256 相同；`LICENSE` sha256 与 main 相同
  （`2090F6C6012B88DE074E5C60CE0A0FCD54BCCAE4B6250BE747EBE0E90C9DFB71`）；`docs/acceptance/FIRST_BATCH.md` 相同。
- **UX_STANDARD（含 2026-12-25 澄清）实现**：
  - title：`TitleFadeS2CPacket(0, 1_000_000, 0)` + `TitleS2CPacket`（彩色方括号+逐字渐变 bold，`[ Register ]`/`[ Login ]`）；
  - subtitle：仅命令提示（10 语种已去掉 `· {seconds}s`），静态保持，无需每秒重发；
  - actionbar：`OverlayMessageS2CPacket`，`Time left: {seconds}s · Attempts left: {attempts}`，本地化标签/数字金色加粗，
    每秒按 `authDeadline` 刷新；Attempts 为服务端 `s.remainingAttempts`（Register/Login 均显示，3→2→1，第 3 次后踢出）；
  - 清除：`ClearTitleS2CPacket(true)` + `OverlayMessageS2CPacket("")`，在认证成功、打开/切回 GUI、`/login gui`、切 chat 显示、
    interval=0、踢出/超时/断开（`disconnect()` 与 `onPreDisconnectRestore` HEAD）、`/logout` 重锁（随后按需重新显示）时执行；
  - **无 ClientHello / 无 Mod vanilla 路径**同样收到 title + subtitle + actionbar（raw `nohello` 13/13 实证；代码不依赖 `s.hello`）；
  - display=chat / interval=0 行为不变（raw `chat` 7/7、`interval0` 2/2：无 title/无 actionbar）。
- **1.18.2 适配差异（实现层，不改变契约/UX 语义）**：聊天/命令经 `onChatMessage` 单一入口拦截（无 1.19+ 签名）；
  免伤经 `ServerPlayerEntityMixin#damage`（Fabric API 0.77.0 无对应事件）；GUI 用 `MatrixStack`/旧式 `ButtonWidget`
  （无 `DrawContext`/`Tooltip.of`，悬浮提示由 Screen 绘制）；title 拆分包 + `OverlayMessageS2CPacket`；命令注册用
  command-api-v1；void 维度用 `net.minecraft.util.registry.Registry.WORLD_KEY` 与 1.18.2 datapack 格式（`min_y=-64`,
  `height=384`, `logical_height=384`）；运行库全部 flat 入 jar 根（Fabric JiJ 在工作线程上的 `NoClassDefFoundError`
  教训来自 1.20.1 参考分支；本分支未再使用 JiJ）。

## 8. 复现与交付核对

```powershell
# 1) 构建 + 81 tests（JDK17）
cd D:\Project\UniLogin-worktrees\1.18.2-Fabric
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build --console=plain
# 产物 build/libs/UniLogin-1.0.0-1.18.2-Fabric.jar
# 2) 服务端（一次性测试目录，勿用公共预览端口）
#    install: java -jar fabric-installer.jar server -mcversion 1.18.2 -loader 0.16.14 -downloadMinecraft -dir <dir>
#    mods: 最终 UniLogin jar + fabric-api 0.77.0+1.18.2 聚合 jar + 46 个模块 jar
#    server.properties: online-mode=false, server-port=25590, rcon.port=25591, enable-rcon=true, ...
#    run: java -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui
# 3) raw E2E（脚本在 scratch，见上；需 Node + minecraft-protocol 1.68.0；不安装客户端 Mod）
#    服务器默认 config: lockdown/title/10 -> lockdown / nohello / locale / negative / protect
#    reload 切换 display=chat -> chat ; interval=0 -> interval0 ; isolationMode=void -> void / multi / reconnect
#    authTimeoutSeconds=10 夹具 -> timeout（测后恢复 60）；locale 套件用 settings 包发迟到语言（zh_cn/de_de）
```

交付/仓库核对（本记录提交前）：

- `git rev-list --max-parents=0 HEAD` 唯一根提交 = `54f5ff7cbe81b9da6e9ca31c27f069b8ec0ca8f1`（bootstrap）；`git log --oneline`
  显示 `54f5ff7` bootstrap、`35ffdcf` actionbar UX 以及后续验证记录提交；根提交无父提交 → 真 orphan，无 main/其他
  分支共同父提交；工作区干净；`build/`、`.gradle/`、`run/`、`logs/`、DB、测试配置未入库。
- `.gitignore`：`build/`、`.gradle/`、`run/`、`eclipse/`、`out/`、`bin/`、`*.db*`、`*.sqlite*`、`config/unilogin/`、`logs/`、
  `*.log`、`.idea/`、`*.iml`、`.vscode/`、`local.properties`、`*.pem`、`*.key`、`*.jks`、`*.p12`、`*.keystore`、`.env`。
- 交付文件：`LICENSE`（与 main 相同）、`README.md`、`CONTRACT.md`、`docs/UX_STANDARD.md`（与 main 更新版相同）、
  `docs/contracts/*`、`docs/acceptance/FIRST_BATCH.md`、`docs/VERIFICATION.md`（本文件）、`.gitignore`、`gradle/wrapper/*`、
  `gradlew`/`gradlew.bat`、`src/main/**`（1.18.2 适配 + actionbar + 迟到语言整组刷新）、`src/test/**`（81 tests）。
- 远端：`git push -u origin 1.18.2-Fabric`（首轮因代理/网络失败，重试成功；最终 docs 提交后再次 push 并核对
  `origin/1.18.2-Fabric` = 本地 HEAD）。
- 测试凭据：raw E2E 的账号（如 `V3Lock1`、`V3NoHello1`、`V3Void1` 等）与数据库均为一次性本地 scratch；密码未写入仓库或本文档。

---

**结论**：`1.18.2-Fabric` 在最终 jar `4C80DC3D…` 上完成了真实 `./gradlew clean build`（81 tests 全通过，class major 61）、
真实 Fabric 1.18.2 Dedicated Server 启动、以及 11 组 122 项 raw 协议/命令/保护/void/重连/超时/迟到语言 E2E（全部 PASS），并按
2026-12-25 UX 口径把倒计时与剩余次数迁移到 **actionbar overlay**（subtitle 仅命令，含 no-ClientHello vanilla 路径）；
迟到 `ClientSettings`/语言变化会把 title + command subtitle + actionbar **整组**刷新为新语言（含 no-hello 路径，
10 语种 key parity/翻译/占位符单测与 zh_cn/de_de/en_us raw 实测）。
真实 Minecraft 1.18.2 客户端的 GUI/视觉/客户端本地封锁、TrueUUID、其他 DB 后端、跨加载器 1.18.2-Forge 互连等
未验证项在 §6 如实列出，不得视为通过。
