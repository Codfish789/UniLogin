# UniLogin 1.16.5-Fabric — 验证记录（VERIFICATION）

> 分支：`1.16.5-Fabric`（独立 orphan） · 日期：2026-12-24（2026-12-25 复验更新） · 作者：Codfish789 <codfish@codfish.top>
> 本文件只记录**实际执行并观察到**的构建/测试/服务端/raw E2E 证据；未执行的项明确标为 **UNVERIFIED**。
> 冻结契约副本 `docs/contracts/` 与主分支 `docs/contracts/`（基线 `406c08b`）逐文件 SHA-256 一致（无差异）；`docs/UX_STANDARD.md` 为主分支副本。

## 1. 交付摘要

| 项 | 值 |
| --- | --- |
| 唯一产物 | `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar`（21,809,029 bytes） |
| 产物 SHA-256 | `9932AF1D2C952F30D9CE806CE2202B986799C177F223C08CD06AB8F31E02733D` |
| 产物构成 | 137 个 `io.github.codfish789.unilogin.*` 类全部 **major 52（Java 8）**；扁平化打入第三方库（SQLite JDBC 3.46.1.3、MySQL Connector/J 8.0.33、MariaDB 3.3.3、PostgreSQL 42.7.3、H2 2.2.224、HikariCP **4.0.3**、BCrypt 0.10.2、bytes 1.5.0、slf4j-api 1.7.36）；**不含**任何 `net/minecraft` 或 `net/fabricmc/fabric/api` 类。 |
| 工具链 | MC `1.16.5`、Fabric Loader `0.16.14`、Fabric API `0.42.0+1.16`、Yarn `1.16.5+build.10`、Fabric Loom `1.7.4`、Gradle wrapper `8.8`、构建 JDK 17；`options.release = 8`。 |
| `./gradlew clean build` | **BUILD SUCCESSFUL**；13 个测试套件 / **78 tests / 0 failures / 0 errors / 0 skipped**。 |
| Dedicated server | Fabric Loader 0.16.14 + Fabric API 0.42.0+1.16 模块，1.16.5 服务端成功启动；`unilogin:void` 维度加载并可用。 |
| Raw 协议/命令 E2E | 4 个阶段共 **52/52 检查 PASS**（lockdown/title 27、chat 7、void 13、negative 5）。 |
| 真实 Minecraft 1.16.5 客户端 | **UNVERIFIED（本轮未运行）** — 详见 §7。 |

## 2. 构建与自动化测试（实际执行）

环境：Windows；`JAVA_HOME=C:\Program Files\Java\jdk-17.0.20.1`；代理 `http://127.0.0.1:7897`（`~/.gradle/gradle.properties` 的 `systemProp.http(s).proxy*`）。

```powershell
cd D:\Project\UniLogin-worktrees\1.16.5-Fabric
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat --no-daemon --console=plain clean build
```

- 结果：`BUILD SUCCESSFUL in 54s`；`build/test-results/test/TEST-*.xml`：13 suites / 78 tests / 0 failures / 0 errors / 0 skipped。
- 套件：`ApiSignatureTest`(4)、`ClientResetPolicyTest`(4)、`ClientViewPolicyTest`(7)、`ReminderStyleTest`(4)、`ConfigAndUtilTest`(10)、`DatabaseTest`(11)、`I18nAuditApiTest`(7)、`IsolationPolicyTest`(4)、`NonceLedgerTest`(5)、`ProtocolVectorsTest`(9)、`RestoreCodecTest`(3)、`SecurityKATTest`(6)、**`ChatFx1165Test`(4)**。
- `ChatFx1165Test` 为 1.16.5 专属回归：`&` 色码表、`&n/&m` 在专用服务端安全格式化、未知码保留、`plain()` 脱色；运行在真实重映射 MC 类上。
- 构建日志与测试结果可由上述命令重现；产物只存在 `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar` 一个 jar（`clean build` 后）。构建产物、`.gradle`、`run/`、日志、数据库均未入库（`.gitignore`）。

### 2.0 2026-12-25 复验（最终产物）

- 环境变化：空闲约 13 小时后本机代理 `127.0.0.1:7897` 未监听；直连外网可用。使用 `--offline` 失败（Loom 缓存被判定需重建），改以命令行为 Gradle 覆盖失效代理后 `clean build` 成功：`.\gradlew.bat --no-daemon --console=plain -Dhttp.proxyHost= -Dhttps.proxyHost= -Dhttp.proxyPort= -Dhttps.proxyPort= clean build`；日志 `1165fabric-recheck-cleanbuild2/3.log`（scratch）。
- 复验发现并修复一个**客户端 Mixin 目标名**问题：`MinecraftClientMixin` 仍写 1.20.1 Yarn 的 `@Inject(method = "setScreen")`，1.16.5 为 `openScreen(Screen)`；编译器给出 Mixin AP 警告 `Unable to determine descriptor for @Inject target method`。改为 `openScreen` 后干净构建**零警告**。
- 修复后再次 `clean build`：`BUILD SUCCESSFUL in 47s`；13 suites / **78 tests / 0 failures / 0 errors / 0 skipped**；最终产物 `21,809,029 bytes` / SHA-256 `9932AF1D…2733D`。
- `clean build` 复现性：同一源码两次构建（含一次重映射重建）得到**逐字节相同**的 jar（修复前两次均为 `9E80540F…`；修复后最终为 `9932AF1D…`），说明产物哈希由源码确定而非时间戳。
- 在最终产物（`9932AF1D…`）上重新执行 §3 启动、§4 四阶段 raw E2E（`recheck-*-result.json`，**52/52 PASS**）与 §5 两套字节码审计（均通过）；§4.1–4.4 的包级数值取证与最终复验一致，正文引用复验或首次最终构建的日志均标注来源。

### 2.1 字节码与打包检查（实际执行）

对最终 jar 解包统计（脚本思路上同 `e2e/audit_bytecode_links.py`；统计命令见交付消息/日志）：

- `io/github/codfish789/unilogin/**`：`{major 52: 137}`，非 52 为 `[]`。
- 第三方扁平库：major 52 = 3016、major 51 = 153（BCrypt/bytes、PostgreSQL shaded）、major 49 = 36（MySQL package-info 等）；**无 major > 52**（HikariCP 由 5.1.0 降为 4.0.3 后消除 Java 11 class）。
- `net/minecraft` 类：无；`net/fabricmc/fabric/api` 类：无（由 Fabric 运行环境提供）。
- 说明：HikariCP 4.x 依赖 slf4j-api；Fabric Loader 0.16.14 的 libraries 未提供 slf4j，因此 `slf4j-api:1.7.36` 一并扁平打入（无绑定文件时 slf4j 走 NOP，不影响默认 SQLite 路径）。

## 3. 1.16.5 dedicated-server 运行实测

独立 scratch 环境（不在仓库内）：`D:\Project\UniLogin-scratch\1165fabric-server`。由 fabric-installer 1.0.1 安装 `server -mcversion 1.16.5 -loader 0.16.14`，JDK 17 运行；`eula=true`；`server.properties`：`online-mode=false`、`server-port=25580`、`server-ip=127.0.0.1`、`enable-rcon=true`、`rcon.port=25581`（仅本地一次性测试）。

Fabric API 安装说明（1.16.5 实测要点）：`fabric-api-0.42.0+1.16.jar`（Maven 上仅 2,351 bytes 的核心壳，mod id `fabric`）**加上** 45 个模块 jar（`fabric-api-base`、`fabric-command-api-v1`、`fabric-networking-api-v1`、`fabric-lifecycle-events-v1`、`fabric-entity-events-v1`、`fabric-events-interaction-v0`、`fabric-resource-loader-v0` 等，均为 `0.42.0+1.16` 的对应模块），全部放入 `mods/`；本分支 jar 一并放入。若只放核心壳会报 `HARD_DEP_NO_CANDIDATE unilogin ... depends fabric-api`（修正前）或缺少模块。

最终 jar 启动日志（`logs/final-boot.log` 摘录）：

```
[11:35:25] [main/INFO]: Loading Minecraft 1.16.5 with Fabric Loader 0.16.14
[11:35:33] [main/INFO]: [UniLogin] Fabric 1.16.5 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)
[11:35:33] [main/INFO]: [UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)
[11:35:38] [Server thread/INFO]: [UniLogin] Fabric 1.16.5 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)
[11:35:46] [Server thread/INFO]: Done (6.990s)! For help, type "help"
[11:35:46] [Server thread/INFO]: RCON running on 127.0.0.1:25581
```

- **2026-12-25 复验（最终产物 `9932AF1D…`）**：`logs/recheck-boot.log` — `Loading Minecraft 1.16.5 with Fabric Loader 0.16.14`、`[UniLogin] Fabric 1.16.5 bootstrap`、`initialized ... storage=SQLITE (ready)`、`Done (8.259s)! For help, type "help"`、`RCON running on 127.0.0.1:25581`；无 ERROR/Exception。复验后已停止 scratch 服务端并释放 25580/25581。
- 无 `WorldGenSettings` / No key structures 错误（首次 boot 日志曾出现 `[UniLogin] ... No key structures in MapLike[...]`，为 flat `settings` 缺 `"structures": {"structures": {}}`；补齐后消失，见 `logs/boot4.log` 之后日志）。
- 配置生成：`config/unilogin/config.json` 包含 `protocol.chatReminderIntervalSeconds=10`、`chatReminderIntervalSeconds` 对应 `chatReminderDisplay="title"`、`isolationMode="lockdown"`；`security.password.minLength=6,maxLength=64`、白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`；`bans.account={enabled:true,threshold:5,windowSeconds:600,banSeconds:900}`、`bans.ip.enabled=false`；`commands.unregister.enabled=false`、`aliases={login:l,register:reg,changepassword:cp,unilogin:ul}` 等（`ConfigAndUtilTest` 固化默认值）。
- SQLite 数据库 `config/unilogin/unilogin.db`（WAL）、审计 `logs/unilogin-audit.log` 正常创建（由服务端启动/操作日志佐证）。
- 空维度 `unilogin:void` 实测（RCON，默认数据包资源加载；无需额外模块）：
  - `execute in unilogin:void run forceload add 0 0` → `Marked chunk [0, 0] in unilogin:void to be force loaded`；
  - `execute in unilogin:void run setblock 5 100 5 minecraft:stone` → `Changed the block at 5, 100, 5`；`execute in unilogin:void if block 5 100 5 minecraft:stone run say VOID_DIM_OK` → 服务器控制台输出 `[Rcon] VOID_DIM_OK`；随后复原为 air 并 `forceload remove`。
  - 该证据在 `logs/boot5.log`（10:47:00 行）；最终 void E2E 另行通过真实玩家传送再次验证（§4.3）。

## 4. Raw 协议 / 命令 / UX E2E（真实 1.16.5 服务端 + minecraft-protocol 1.68 raw 客户端）

- 客户端：`e2e/fabric-1165-e2e.js`（基于 `minecraft-protocol@1.68`、`version:'1.16.5'`、协议 754；**不是** Mojang 官方客户端，也没有 UniLogin 客户端 Mod；通过原始 `custom_payload`、`chat`、`title` 包收发）。运行环境 Node v24.21.0，依赖位于 `D:\Project\UniLogin-scratch\cross-e2e\client\node_modules`（脚本顶部为绝对 require 路径，复现时按本机调整）。
- 目标：最终 jar（§1 SHA-256）启动的 1.16.5 Fabric 服务端，`online-mode=false`（离线测试），`config` 按阶段切换并 `RCON unilogin reload`；每阶段使用一次性 `Final*` 测试账号与一次性密码（不涉及真实凭据）。
- RCON：`e2e/rcon.py`（Python）与 `e2e/fabric-1165-e2e.js` 内置 RCON（仅用于 `data get entity`/`unilogin reload` 真值读取）。

| 阶段 | 配置 | 结果 | 原始结果文件（scratch） |
| --- | --- | --- | --- |
| `--phase=lockdown` | 默认 `isolationMode=lockdown`、`chatReminderDisplay=title` | **27/27 PASS** | `D:\Project\UniLogin-scratch\1165fabric-e2e\final-lockdown-result.json` |
| `--phase=chat` | `chatReminderDisplay=chat`（reload） | **7/7 PASS** | `...\final-chat-result.json` |
| `--phase=void` | `isolationMode=void`、`title`（reload） | **13/13 PASS** | `...\final-void-result.json` |
| `--phase=negative` | 恢复 `lockdown`、`title`（reload） | **5/5 PASS** | `...\final-negative-result.json` |

**2026-12-25 复验（最终产物 `9932AF1D…`，客户端 Mixin 目标修正后重建）**：重新启动 scratch 服务端并执行同一脚本四阶段，结果 **lockdown 27/27、chat 7/7、void 13/13、negative 5/5（共 52/52 PASS）**；原始文件 `recheck-lockdown-result.json`、`recheck-chat-result.json`、`recheck-void-result.json`、`recheck-negative-result.json` 与对应 `recheck-*-run.log`（`D:\Project\UniLogin-scratch\1165fabric-e2e\`），使用一次性用户名 `ReLock2025`/`ReChat7927`/`ReVoid5424`/`ReNeg3425`。阶段间配置切换后均以 `RCON unilogin reload` 生效；测试后配置已恢复默认（`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`isolationMode="lockdown"`）。§4.1–4.4 的包级数值与两次运行一致（下文的日志行号/用户名取自首次最终构建 `9E80540F…` 的 `final-*-run.log`；复验对应物为 `recheck-*-run.log`）。

### 4.1 lockdown / title / 命令 / 协议（27/27）

实测要点（`final-lockdown-run.log`）：

- Challenge：`wireLen=370`，前缀 `01554c474e000101`（discriminator 0x01 + `ULGN` + 0x0001 + type 0x01）；`rsaPublicKeyDer` 294 bytes；`crypto.createPublicKey` 得 modulus 2048；`defaultUiMode=1`、`min=6/max=64`、`attempts=3`、`nonce` 16 bytes。
- C2S ClientHello：21 bytes，前缀 `11554c474e000111`；随后 `ModeState(mode=1,guiOpen=1,remaining=60)` 与 `OpenGui(form=2, reason=0)`（未注册 → Register 表单）；新账号 `ModeSwitch(2 CHAT)`。
- 初始 chat guide 仅 1 条：`[UniLogin] Not registered. Use /register <password> <confirm>`（不含 `/login`）；`title` 常驻：`Title TIMES fadeIn=0 stay=1000000 fadeOut=0`，`Title="[ Register ]"`，`Subtitle="/register <password> <confirm> · 60s"`；每秒副标题递减（`60s → 59s → …`，10.5s 窗口内无新增 chat 提醒、subtitle 持续到达 12 次）；`>` 之后实测截图/视觉由真实客户端负责（本轮 UNVERIFIED）。
- 未认证保护（raw）：普通聊天 `hello world` → 被取消并回 `[UniLogin] Use commands. To log in: /login <password>`；`/help` → `You cannot use this command before logging in.`（未被服务端执行）。
- `/register <pw> <confirm>` → `Registration successful. You are now logged in.` + `Title CLEAR(action=4)` + `AuthResult(action=0,code=0,authMethod=1,remainingAttempts=255)`；认证后 1.3s 内无 title/subtitle。
- CHAT `/logout` → **仅一条** `[UniLogin] Logged out. [Window login]`（可点击按钮文本；chat 目标 JSON 内为 `ClickEvent/RUN_COMMAND` 结构）；回到 `[ Login ]` 常驻 title + `/login <password> · 60s` + 新 Challenge。
- `/login gui` → `Title CLEAR` + `ModeState(mode=1,guiOpen=1,reason=3)` + `OpenGui(form=1,reason=1)`；再 `ModeSwitch(2)` 回 CHAT。
- `AuthSubmit`（RSA-OAEP-SHA-256 + AES-128-GCM，`wireLen=356`；请求 0x13、`AuthResult` 33 bytes）：`action=1 code=0 authMethod=1`；随后 `/changepassword <old> <new>` → `Password changed. All previous sessions have been revoked.`；`/logout` 后以**新密码**再次 AuthSubmit LOGIN 成功（旧密码不再使用）。
- `/unilogin help` 对普通玩家返回公开帮助（管理子命令仍需 OP；脚本步骤名沿用“denied”措辞，实际验证的是**公开 help 可用且不泄露敏感信息**）；`/unregister` 默认配置禁用 → `You cannot use this command before logging in.`（`cmdUnregister` 对 `unregisterEnabled=false` 的统一拒绝文案）。

### 4.2 `chat` 提醒显示（7/7）

`final-chat-run.log`：

- 初始 guide 仍为 1 条短 `/register` 文案；`chatReminderDisplay=chat` 下**零 title 包**（`titlePackets=0`）。
- 首次提醒 `[UniLogin] /register <password> <confirm> (50s)` 于 ~10s 到达；第二次 `(40s)` 于再 ~10s 到达；`visibleDelta=1` 单行。
- `/register` 仍可成功（`Registration successful. You are now logged in.`）。

### 4.3 `void` 空维度隔离（13/13，RCON 服务端真值）

`final-void-run.log`（玩家 `FinalVoid7062`）：

- 未认证加入后：RCON `data get entity FinalVoid7062 Dimension` → `"unilogin:void"`；`playerGameType` → `3`（SPECTATOR）；`Pos` → `[311808.5d, 100.0d, 24576.5d]`（按 UUID 确定性分散的虚空点）；同时 title 仍显示 `[ Register ]` + 副标题倒计时。
- `/register` 成功后：`Dimension="minecraft:overworld"`、`playerGameType=0`、`Pos=[121.5d, 69.0d, -101.5d]`（回到原主世界位置/模式）；收到 `Title CLEAR`。
- `/logout` 后：重新 `Dimension="unilogin:void"`、`playerGameType=3`；`[ Login ]` 常驻 title 显示；`/login gui` 后 RCON 仍为 `unilogin:void`（GUI 打开期间保持隔离）；`ModeSwitch` 回 CHAT 后 `/login <pw>` → `Login successful`，RCON `Dimension="minecraft:overworld"`、`playerGameType=0`。
- `lockdown` 回归：§4.1 在 `isolationMode=lockdown` 下全部 27 项通过（玩家始终在主世界）。

### 4.4 错密 / 次数 / 踢出（5/5）

`final-negative-run.log`（玩家 `FinalNeg8531`，标题模式）：

- 错误密码 #1 → `AuthResult(code=1 ERR_INVALID_PASSWORD, remainingAttempts=2, authMethod=0)`，并下发新 Challenge（nonce 轮换）。
- #2 → `code=1, remainingAttempts=1`，新 Challenge。
- #3 → `code=1, remainingAttempts=0`，紧跟 `Kick(reason=25 ERR_TOO_MANY_ATTEMPTS, banRemainingMs=0)`，客户端收到 `kick_disconnect: "Too many failed password attempts. Connection closed."`。
- 说明：单次登录周期 3 次错密即踢；账号跨周期临时封禁默认阈值 5 次/10 分钟（本轮未触发，属 `ConfigAndUtilTest`/契约默认，未在 E2E 中验证封禁时长）。

## 5. 字节码链接审计（1.16.5 专用服务端特有）

- 工具：`e2e/audit_bytecode_links.py`（对合并 client+server intermediary）与 `e2e/audit_server_links.py`（对 Fabric Loader 运行时生成的 `server-intermediary.jar`）；脚本读取最终 jar 的 `javap -c` 引用并与运行时 jar 的类/方法/字段（含继承链）比对。
- **发现并修复的真实缺陷**（`e2e/audit_server_links.py` 报告；修复前非 client 缺失项）：
  1. `ChatFx` 调用 `Formatting.byCode(char)` → 专用服务端无 `class_124.method_544(C)`；运行时实测 `NoSuchMethodError`（`logs/boot6.log` 的 DIAG 栈），导致初始 guide 与 title 副标题发送失败。修复：本地 22 项 `&` 色码表（`ChatFx.code`）。
  2. `ChatFx` 调用 `Style.withUnderline(Boolean)` → 专用服务端无 `class_2583.method_30938`；修复：改用 `Style.withFormatting(Formatting.UNDERLINE)`（`method_27706`，服务端存在）。
  3. `ProtectionManager` 调用 `HungerManager.setSaturationLevel(float)` → 专用服务端 `class_1702` 无 `method_7581(F)`（client-only）；修复：移除饱和值强制，仅保持饱食度 20（`setFoodLevel` 存在）。
- 修复后（最终产物复验）：`audit_server_links.py` 报告 `missing runtime links: 32`，**全部**位于 `fabric.client` 类（server jar 不含客户端类，属预期）；**非 `fabric.client` 类缺失链接 = 0**。`audit_bytecode_links.py` 对合并 client+server intermediary：`own classes: 137 ... resolved: 102 ... missing runtime links: 0` — 全部 137 个 mod 类的 `net.minecraft` 方法/字段引用均解析。
- **客户端 Mixin 目标审计**：编译器 Mixin AP 警告 `MinecraftClientMixin.java:36: Unable to determine descriptor for @Inject target method` 暴露 `setScreen`（1.20.1 Yarn 名）在 1.16.5 不存在 → 改为 `openScreen(Screen)`；修复后 `clean build` **无任何警告**，其余 `@Inject`/`@Accessor` 目标均由 AP 成功解析（`openScreen` 存在性已由 1.16.5 `MinecraftClient` 类签名核对）。这只证明 Mixin 目标可解析，不等于真实客户端运行验证（§7）。
- 注意：`fabric.client` 类仅在客户端加载，客户端侧引用已对合并 intermediary 审计为 0 缺失；真实客户端加载仍未实测（§7）。

## 6. 与冻结基线 / 参考实现的偏差与 1.16.5 适配

1. **Java 8 降级**：`core`/`api`/测试自 1.20.1-Fabric 参考实现降级（`J8` 工具类、Gson 2.8.0 兼容、`Messages` 记录类改为 final 类等）；API 签名/字节布局/错误码/表结构未变。
2. **Fabric 网络/事件**：`ServerPlayNetworking`/`ClientPlayNetworking` 原始 `PacketByteBuf`；`CommandRegistrationCallback` v1（`(dispatcher, dedicated)`）；`fabric.mod.json` 依赖 `"fabric": "*"`（1.16.5 Fabric API 核心 mod id）。
3. **1.16.5 专用服务端类差异**：见 §5（本地色码表、`withFormatting`、不强制饱和值）。
4. **void 隔离**：`data/unilogin/dimension/void.json` + `dimension_type/void.json`（1.16.5 字段集：`ultrawarm/natural/coordinate_scale/has_skylight/has_ceiling/ambient_light/fixed_time/piglin_safe/bed_works/respawn_anchor_works/has_raids/logical_height/infiniburn/effects`；flat `settings` 含 `"structures":{"structures":{}}`）。不新增 DB 表/列/协议字段；`pending_restore`/`safeSpawn`/`inventoryBackup` 默认关闭，与 void 的组合未实测。
5. **标题/聊天**：`title` 模式用原生 `TitleS2CPacket`（Action.TIMES/TITLE/SUBTITLE/CLEAR）实现常驻（stay=1,000,000 ticks）+ 每秒副标题刷新；1.16.5 无签名聊天，聊天/命令共用 `onGameMessage` 入口，未认证时对应取消，不修改任何消息。
6. **构建依赖**：HikariCP 4.0.3 + slf4j-api 1.7.36（保证扁平依赖无 >Java 8 字节码）；BCrypt/bytes 1.5.0、JDBC 驱动版本见 `gradle.properties`（与 1.20.1 分支一致，除 Hikari/slf4j）。
7. **客户端 Mixin 目标（复验修正）**：`MinecraftClientMixin` 的 `@Inject` 目标由 1.20.1 的 `setScreen` 改为 1.16.5 的 `openScreen(Screen)`（由 Mixin AP 警告发现）；`ClientPlayerInteractionManagerMixin`、`ServerPlayNetworkHandlerMixin`、`PlayerManagerMixin`、`ClientSettingsC2SPacketAccessor` 目标经 AP 解析无警告。
8. **未变**：Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0 / Mod ID / groupId / jar 命名规则 / 10 语种 key 集（`I18nAuditApiTest` 通过）。

## 7. UNVERIFIED（未执行 / 不能声称通过）

- **真实 Minecraft 1.16.5 客户端**（原版/Fabric + 本 jar）：本轮**未启动**真实客户端（2026-12-25 复验亦未运行）；仅完成 `clean build` 零警告 + Mixin AP 目标解析 + 客户端类字节码引用审计（§5），因此以下均 **UNVERIFIED**：
  - AuthMe GUI 的视觉呈现（标题 Register/Login、每密码框右侧眼睛按钮绘制/切换/提示、Time left/Attempts left 位置、854×480 小窗布局、Esc/关闭行为、成功绿字、GUI 模式 `/logout` 重开 GUI）；
  - 客户端本地封锁（`MinecraftClientMixin` / `ClientPlayerInteractionManagerMixin` 阻止挖/放/攻击/使用/交互、不预测）与 `void` 中真实客户端画面（无地形/无实体/仅自己）、多玩家互不可见；
  - 服务端 ghost 保护在真实客户端上的端到端表现（未认证挖/放/右键无效、无 ghost、认证后可挖放并持久）——服务端 cancel + `BlockUpdateS2CPacket` + 背包同步代码与 mixin 已编译并做静态审计，但本轮 raw 客户端未发送挖/放包验证，真实客户端亦未验证；
  - 10 语种的客户端渲染/字形、客户端语言切换（`ClientSettingsC2SPacket` 读取挂接已实现，未在真实客户端验证）；
  - 移动包/传送门/伤害/容器/命令补全/聊天等保护在真实客户端上的完整交互（raw 客户端仅验证了普通聊天与 `/help` 被拦、title/chat 提醒、隔离与认证返回）。
- **重连兜底 / 崩服恢复**：void 模式下超时/kick/断开前恢复与“playerdata 停在 void 时重连回主世界安全出生点”的逻辑已实现（`ProtectionManager.onPreDisconnectRestore/refreshAnchor/rescueFromVoid`），本轮只验证了正常 `/logout`、`/login`、`/register`、`/login gui` 往返；强制杀进程/崩服后的重连救援 **未实测**。
- **账号临时封禁（5 次/10 分钟→15 分钟）** 与 **IP 维度封禁/单 IP 注册限制/IP 免密会话/代理信任**：代码与单元测试/默认值测试有覆盖，但未在 E2E 中逐一触发；真实代理头（Bungee/Velocity）与回环外地址未测。
- **非 SQLite JDBC 后端**（MySQL/MariaDB/PostgreSQL/H2）：驱动与 HikariCP 已扁平打包，`Database` 代码路径存在，但本轮**未连接真实数据库实例**；`DatabaseTest` 仅 SQLite 实机测试。
- **跨加载器互通**：本分支只验证 Fabric 1.16.5；同版本 Forge 1.16.5 分支是否存在/互连、共享数据库与线上字节一致性 **未验证**。
- **1.16.5 实机 Java 8 运行时**：字节码全部为 major 52（第三方库无 >52），Gradle 以 JDK 17 编译、服务端以 JDK 17 启动通过；**未在 JRE 8 进程上启动**服务端。
- **`void` + `pending_restore`/`safeSpawn`/`inventoryBackup` 组合**：未实测（默认关闭）；`void` 模式下这些功能的交互未验证。
- **管理员命令**（`/unilogin register|unregister|changepassword|forcelogin|unban|info|binduuid|migrate|reload|purge`）：仅通过 RCON 使用 `unilogin reload` 与 `help` 公开路径；OP4/Brigadier 管理子命令的逐项行为与权限节点未在 E2E 中全量测试（`ApiSignatureTest`/`ConfigAndUtilTest` 覆盖 API 签名与别名默认值）。
- **TrueUUID 软集成**：仅代码/反射路径存在，未装 TrueUUID 实测；SPI `PremiumVerifier` 未实机注入测试。
- 本轮 raw E2E 的 `title` 仅为协议包断言（`packet_title` action/text/times/clear），不替代真实客户端视觉验收；截图/录像无。

## 8. 复现指引

1. 构建/测试：见 §2。若本机 `~/.gradle/gradle.properties` 仍配置失效代理，可像复验时一样在命令行覆盖：`.\gradlew.bat --no-daemon --console=plain -Dhttp.proxyHost= -Dhttps.proxyHost= -Dhttp.proxyPort= -Dhttps.proxyPort= clean build`（需直连外网首次解析依赖；依赖已缓存时直接 `clean build` 亦可）。运行 `clean build` 需 JDK 17（`JAVA_HOME`），产物为 Java 8 字节码。
2. 服务端：`e2e/fabric-1165-e2e.js` 的注释与 `README.md`（本目录）说明；在 scratch 安装 Fabric 1.16.5 + Loader 0.16.14 + Fabric API 0.42.0+1.16 全部模块，放入本分支 jar，设置 `online-mode=false`（仅测试）、RCON（仅本地）。
3. 运行：`node e2e/fabric-1165-e2e.js --phase=lockdown|chat|void|negative --user=<一次性名> --port=25580 --out=<结果.json>`；阶段间用 `python e2e/rcon.py 25581 "unilogin reload"`（配合修改 scratch 服务端 `config/unilogin/config.json` 的 `protocol.chatReminderDisplay`/`isolationMode`）。
4. 审计：`python e2e/audit_server_links.py`、`python e2e/audit_bytecode_links.py`（脚本内 `OUR_JAR`/`RUNTIME` 为当时 scratch 绝对路径，按本机调整）。

### 测试数据与安全说明

- 全部测试账号为一次性 `Final*`/`Raw*`/`Re*` 名称与一次性密码，仅存在于 scratch 服务端临时 SQLite 数据库；未使用或收集任何真实玩家凭据；仓库未提交数据库、配置、日志或密钥。
- E2E 日志不打印明文密码（只打印 action/requestId/length 与 `（password not logged）`）；`AuthPlaintext.toString()` 保持脱敏。
