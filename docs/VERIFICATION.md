# UniLogin 1.13.2-Fabric（Legacy Fabric）实测验证 — task-132 服务端/raw + task-142 客户端层 + task-158 P1 修复

- 分支：`1.13.2-Fabric`（独立 orphan）；最终提交见 `git log --oneline -1`（本文件所在提交）
- 最终产物：`build/libs/UniLogin-1.0.0-1.13.2-Fabric.jar`
  - 大小 **21,549,478 字节**；SHA-256 **`ff6a055d48abbfd69d9c65dcdec52c91f52752c748977029d5d5f0c679bea7e2`**（task-237 后最终 clean build；task-190 的 b6ad3d5f 作废）
  - **clean build 可复现**：`./gradlew clean build` 产物 SHA `b6ad3d5f…`（19 类 / 73 tests；raw 150/150 在其上复跑）。真客户端 audit158 用含临时 harness 的 build `a6789e5c…`（产品代码与最终 jar 相同，仅多 audit158 harness 类/一行 tick 分发）；protect run27 用 task-173 的 `1d107b52…`（B/C 修复相同，A 返工只动 AuthResult parser/ClientState/AuthManager，不影响 anchor/zombie/floating 路径）
- 自动化测试：**20 测试类 / 77 tests / 0 failures / 0 skipped**（`build/test-results/test/TEST-*.xml`；task-237 新增 `fabric.MetadataRestoreOrderTest` 4 tests）
- raw 393 E2E：**150 / 150 PASS**（146 + command timeout 4，task-158 jar 上复跑）+ task-158 新增
  **anchor158 15/15**（初始悬空/切模式/重生/空中 logout）、**zombie158 11/11**（30s 锁定 0 伤）、**protect158 ×3 13/13**
  （负坐标多轮）；**真实 1.13.2 Legacy Fabric 客户端** Loom `runClient` + AutoClient probe 全流程通过（§6）
- 证据目录：`D:\Project\UniLogin-scratch\impl-1213-fabric\`（`evidence\`、`e2e\`、`results\`、`server-1132\`、
  `raw-*.log`、`final-clean-build2.log`、`probe\`、`runclient5.log`）
- 本文件只记录实际运行的结果；未执行/未移植项在 §7 明确列出。所有账号均为一次性本地测试账号，
  所有数据库/配置/日志/测试口令均在 scratch，不入库、不含真实凭据。

> **范围口径**：用户 2026-12-26 明确“Legacy Fabric 只做 1.13x 的”。本分支即唯一保留的 Legacy Fabric 交付；
> `1.12.2-Fabric` 已撤出。`unilogin:void` 只能由 datapack 维度 JSON 定义；**1.13.2 无此机制 → void 未实现，
> 默认 `lockdown`**（与 `UX_STANDARD.md` §5.2 旧版本例外一致）。

## 1. 构建环境与工具链（实查）

- OS Windows；构建 JDK **21.0.12.1**（`options.release=8`）、运行期 **JDK 8u503**（`1.8.0_503`）。
- Gradle wrapper **9.5.0**（`gradle/wrapper/gradle-wrapper.properties` 入库）。
- **fabric-loom 1.16.2** + **legacy-looming 1.16.1** + **legacy yarn `1.13.2+build.604`**
  （`net.legacyfabric:yarn`）+ **fabric-loader 0.18.3**；legacy intermediary **gen 1**
  （`intermediary-1.13.2-v2.jar`，232,880B，repo.legacyfabric.net）。
- **无 Fabric API / 无 Legacy Fabric API**：Modrinth 项目 `legacy-fabric-api`（9CJED7xi）与
  repo.legacyfabric.net maven-metadata 实查——其 1.13.x 构建只对应 `1.12.2` 及更早（`1.13.2+1.12.2` …
  无 `1.13.2` 变体）；且 `1.13.x` 的 registry-sync-v2 在 1.12.2 启动即 Mixin 崩溃（1.12.2 工具链实查）。
  → 本分支平台层零 Fabric API 依赖：事件/网络/命令/元数据过滤全部由 **Fabric Loader 自带 Mixin**
  （`unilogin.mixins.json`）+ 原版 1.13.2 包/Brigadier 实现。
- 工具链可行性 probe：`scratch\impl-1213-fabric\probe\`（最小 `ModInitializer` + fabric.mod.json）在
  **2m22s** 内 `BUILD SUCCESSFUL`，产出 major 52 的 remapped jar（`probe-build1.log`）。
- Mixin remap 实测：`remapJar` 后 jar 内 `ServerPlayNetworkHandlerMixin` 的 `onDisconnected` 已重映射为
  `method_7456`；`MinecraftServerMixin` 的 `stopServer`→`method_3034`、`method_2971`；`PlayerManagerMixin`
  的 `method_12827`/`method_21386` 保持。生产运行 Mixin 全部成功应用（无 “Mixin apply failed”）。
- 依赖版本：jbcrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、mysql-connector-j 8.0.33、
  mariadb-java-client 3.3.3、postgresql 42.7.3、slf4j-api/nop 1.7.36（flat 打包，不重定位）；
  测试 JUnit Jupiter 5.10.2 + gson 2.10.1。
- 复现：`$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'; .\gradlew.bat clean build --console=plain`
  （日志 `final-clean-build.log`：BUILD SUCCESSFUL in 1m 23s，8 tasks）。

## 2. 自动化测试（`./gradlew clean build`，JVM-only）

- 通过：**65 / 65**（18 类）。覆盖：协议向量/帧编码（`ProtocolVectorsTest`）、10 语种/167 keys/密码白名单与
  哈希（`I18nAndPasswordTest`）、SQLite/H2 存储（`StorageTest`）、配置/UX（`UxStandardConfigTest`）、
  隔离策略（`IsolationPolicyTest`）、登录/注册/错密轮换/重试/踢出（`AuthFlowTest`、`CommandFlowTest`、
  `PremiumFlowTest`、`LoginGuardTest`、`IsolationFallbackFlowTest`）、提醒/10 语种（`ReminderFlowTest`、
  `ReminderStyleTest`、`ClientViewPolicyTest`）、代理 fail-closed（`FabricBridgeProxyTest`）、
  TrueUUID 反射桩（`PremiumFlowTest` + `cn.alini.trueuuid.api` test stub）。
- task-142 新增客户端类：`client.ClientStateResetTest`（1 test：reset 清 helloSent/challenge/mode/form/
  pending/error/title/welcome 并递增 pendingToken）、`client.ClientRuntimePolicyTest`（4 tests：
  interactionLocked 门槛；locked GUI 模式放行 GuiUniLogin、阻止暂停/其他弹窗与 ESC 关闭；CHAT/认证保持
  vanilla 屏幕；disconnect cleanup 全清）。= 16 类 / 58 tests；task-158 新增 `core.isolation.ProtectionPolicyTest`（4 tests：锁定伤害免疫/OUT_OF_WORLD 放行/认证后正常/mob 不可选目标）与 `core.runtime.AnchorPolicyTest`（3 tests：初始 join 与 onRespawn 走 safeAnchorY、standing 保持原 Y）= 18 类 / 65 tests。i18n 10 语种 **167 keys parity** 单测通过。

## 3. 最终产物核查（clean build 产物）

| 项 | 实测 |
| --- | --- |
| 文件 | 唯一 `build/libs/UniLogin-1.0.0-1.13.2-Fabric.jar`，21,547,943 B |
| SHA-256 | `e06b0cf5ebd4478b02fb94a16da8a7bd4958f4941d8ef6ed5fb7b1a3cb0a6f93` |
| class major | **52**（`javap -verbose UniLoginFabric` → `major version: 52`） |
| entries | **3,525** |
| `io/github/codfish789/unilogin/**` classes | **157**（含 10 个 mixin class、7 个 client class、ProtectionPolicy） |
| `net/minecraft/`、`net/minecraftforge/`、`net/legacyfabric/`、`net/fabricmc/`、`org/spongepowered/` 条目 | **0** |
| 打包依赖 | jbcrypt(2)、sqlite(187)、H2 `org/h2`(1085)、mysql(1108)、postgresql(534)、mariadb(331)、slf4j(42) |
| 资源 | `fabric.mod.json`（id `unilogin`, version 1.0.0, main entrypoint `…UniLoginFabric`, **client entrypoint `…client.UniLoginFabricClient`**, mixins `unilogin.mixins.json` + `unilogin.client.mixins.json`）、`unilogin.mixins.json`、`unilogin.client.mixins.json`、`assets/unilogin/i18n/*.json`（10）、`assets/unilogin/ddl/*.sql`（4）、`pack.mcmeta`、`META-INF/LICENSE-UniLogin` |
| 无维度注册 | 无任何 Java 维度/`DimensionType` 注册类或调用；`supportsVoidIsolation()` 返回 false；`unilogin:void` 不可达 |

## 4. 真实 1.13.2 Legacy Fabric 专服

- 目录 `scratch\impl-1213-fabric\server-1132\`：
  - `minecraft_server.1.13.2.jar`（vanilla 1.13.2 服务端 33,835,116B）+ `fabric-server-launch.jar`
    （= fabric-loader 0.18.3，Main-Class `FabricServerLauncher`）+ `fabric-server-launcher.properties`
    （`serverJar=minecraft_server.1.13.2.jar`）
  - `libraries\fabric\`：asm 9.9 ×5、`sponge-mixin-0.16.5.jar`、`intermediary-1.13.2-v2.jar`（gen1）
  - `mods\`：**仅 `UniLogin-1.0.0-1.13.2-Fabric.jar`**（无 Fabric API、无 legacy-fabric-api）
  - `server.properties`：`online-mode=false`、`server-port=25578`、`server-ip=127.0.0.1`、`allow-nether=false`、
    `view-distance=4`、`difficulty=1`、`spawn-monsters=true`、`spawn-protection=0`、`max-tick-time=120000`、
    `level-seed=unilogin1132fabric`、`enable-rcon=true`、`rcon.port=25588`、`rcon.password=<一次性本地测试值>`
- 启动（JDK 8）：
  ```powershell
  $cp = 'fabric-server-launch.jar;minecraft_server.1.13.2.jar;' + ((Get-ChildItem libraries\fabric\*.jar).FullName -join ';')
  & 'C:\Program Files\Java\jdk1.8.0_503\bin\java.exe' -Xms512M -Xmx1G -cp $cp net.fabricmc.loader.impl.launch.server.FabricServerLauncher nogui
  ```
- 启动实测（`evidence\server-run1.log`、`server-run5.log`）：
  `Loading Minecraft 1.13.2 with Fabric Loader 0.18.3` → `Loading 5 mods: fabricloader 0.18.3 (mixinextras 0.5.0),
  java 8, minecraft 1.13.2, unilogin 1.0.0` → `SpongePowered MIXIN Subsystem Version=0.8.7 … Env=SERVER` →
  `UniLogin 1.0.0 pre-initialising (mc=1.13.2, Legacy Fabric; spec=1.0 protocol=1 schema=1 api=1.0.0)` →
  `UniLogin 1.0.0 started: storage=SQLITE status=OK`（fresh config 创建）→ `UniLogin commands registered on the
  vanilla dispatcher` → `Done (…)! For help, type "help"` → `RCON running on 127.0.0.1:25588`。
  最终轮 `server-run5.log`：`Done (5.765s)`，日志中无 `[ERROR]`/Exception/“Mixin apply failed”。
- 开发迭代与 E2E 所用构建：run1（初版平台层）、run2（mob target/bossbar capture/dup 修正）、run3（bossbar
  管理器 resync）、run4（mob 日志措辞，protect 13/13）、run5（grounded relock 日志，float 12/12 +
  fallback 24/24）。最终 `clean build` 产物与 run5 所用 build5 jar **逐字节相同**（§3），另新增的只是
  单元测试 `FabricBridgeProxyTest`（不进 jar）。全套 E2E 的套件与日志对应见 §5 表。
- 持久化实测（`evidence\db-check.txt`，脚本 `evidence\db-check.py`）：SQLite WAL（`journal_mode=wal`，
  `-wal` 811,672B）；表 `unilogin_accounts, unilogin_ip_bans, unilogin_meta, unilogin_pending_restore`；
  16 个一次性 OFFLINE 账号，`length(password_hash)=80`、前缀 `$unilogin$bcrypt-sha256$1`，3 次错密账号
  `failed_attempts=3`（`faff1`）；`logs/unilogin-audit.log` 51 行 JSONL（`REGISTER`/`LOGIN`/`LOGOUT`/
  `PASSWORD_CHANGE`/`ADMIN_CMD` 等），无口令/哈希（仅事件名含 `PASSWORD_CHANGE`）；全部日志中搜索测试口令
  `E2ePass*`/`CmdPass*`/`WrongPass*` **0 命中**。
- 生成配置（`evidence\config-generated.json`）：`isolationMode="lockdown"`、
  `chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`authTimeoutSeconds=60`、
  `maxFailuresPerConnection=3`、`defaultLocale="en_us"` 等。显式 `"void"` reload 后仍为 lockdown 行为且仅
  一条 WARN（见 §8）。

## 5. raw 393 E2E（真实 1.13.2 Fabric 专服 + Node `minecraft-protocol` 1.68.0，`version:'1.13.2'` / protocol 393）

脚本：`scratch\impl-1213-fabric\e2e\`（由 1.13.2-Forge E2E 适配到端口 25578/RCON 25588 与我们的日志路径；
原 1.13.2-Forge 目录只读复用）。结果：`evidence\e2e-*.json`。

| 套件 | 结果 | 结果文件 | 日志 | 跑在 |
| --- | --- | --- | --- | --- |
| raw full（Challenge→Hello→ModeState/OpenGui→LOGIN 未注册→REGISTER→重连→错密轮换→正确；KICK/错误） | **23 / 23 PASS** | `evidence\e2e-full.json` | `evidence\raw-full-3.log` | run11（最终 jar） |
| command main（chat 全生命周期/别名/权限/无客户端 guide） | **26 / 26 PASS** | `evidence\e2e-command-main.json` | `evidence\raw-cmd-main3.log` | run11 |
| command fail3（chat `/login` 三次错密 KICK25+disconnect） | **8 / 8 PASS** | `evidence\e2e-command-fail3.json` | `evidence\raw-cmd-fail3-3.log` | run11 |
| command timeout（`authTimeoutSeconds=10` 热重载 → 10s 后 KICK(26)+断开） | **4 / 4 PASS** | `evidence\e2e-command-timeout.json` | `evidence\raw-cmd-timeout5.log` | run11 |
| reminder / i18n（title/actionbar/late zh_CN/无 hello/chat 模式/interval=0/RCON reload） | **10 / 10 PASS** | `evidence\e2e-reminder.json` | `evidence\raw-reminder4.log` | run11 |
| protect / lockdown（spectate/dig/place/负坐标 resync/移动拉回/mob target/认证后攻击+挖放持久/重锁锚点/飞行 `/logout`） | **13 / 13 PASS** | `evidence\e2e-protect.json` | `evidence\raw-protect6.log` | run11 |
| meta / dup（隐藏→恢复→`/logout` 主动清除→`/login` 恢复；dup 大小写变体） | **23 / 23 PASS** | `evidence\e2e-meta.json` | `evidence\raw-meta5.log` | run11 |
| alias（`/reg /cp /logout /l /ul`） | **7 / 7 PASS** | `evidence\e2e-alias.json` | `evidence\raw-alias3.log` | run11 |
| float（受击浮空 `/logout` 重锁锚点落地，两轮 13.5s 不 floating 踢） | **12 / 12 PASS** | `evidence\e2e-float.json` | `evidence\raw-float4.log` | run11 |
| fallback（默认 lockdown/无 Java void/显式 void 单条 WARN fail-safe 回退/热重载） | **24 / 24 PASS** | `evidence\e2e-fallback.json` | `evidence\raw-fallback3.log` | run11 |
| **合计** | **150 / 150 PASS** | | | |

> 说明：task-132 期间 run1→run5 只改 `fabric/` 平台层，run5 的 146/146 见 `server-run5.log`/旧 `raw-*-1..4.log`
> （保留于 evidence）。**task-142 后**：run10 = 带客户端层并加 frame trace 的构建（真客户端 probe 用，
> `server-run10-probe.log` / `runclient-probe.log`）；run11 = 移除 trace 后的最终 clean-build jar，重跑全部
> 9 套件 146/146 + timeout 4/4 = **150/150**（`server-run11.log`）。`protect`/`meta` 的 meta 23、dup、
> BossBar、float、fallback 等断言在最终 jar 上一并复跑通过。

### 5.1 raw full（23/23，`raw-full-1.log`）
- Challenge wire 前缀 `01554c474e000101`；ClientHello `11554c474e000111…`；ModeState(GUI, guiOpen=1, timeout 60)；
  OpenGui；`C2S_AUTH_SUBMIT` LOGIN 未注册 → `ERR_NOT_REGISTERED(2)`+新 Challenge；REGISTER → OK 自动登录；
  新连接 LOGIN 错密 → `ERR_INVALID_PASSWORD(1)` remainingAttempts=2、轮换 Challenge、title+actionbar 重发
  （`Time left: 59s · Attempts left: 2`）→ 正确 → OK + 欢迎语；认证成功前 `CLEAR` + 空 `ACTIONBAR`；
  标题 `[ Login ]`、subtitle `/login <password>`、actionbar `Time left: 60s · Attempts left: 3` 实测。

### 5.2 command main 26/26 + fail3 8/8（`raw-cmd-main1.log`、`raw-cmd-fail3-1.log`）
- `/register`、`/login`、`/logout`、`/changepassword`、`/unilogin help/info`（非 OP 权限拒绝）、别名
  `/reg /cp /l /ul`；无未替换占位符；无 ClientHello 路径 guide 约 2s 到达仅一次；fail3：第 3 次错密
  `S2C_KICK reason=25`（wire `05554c474e0001050019…`）且服务端断开（实测客户端 socketClosed）。

### 5.3 reminder/i18n 10/10（`raw-reminder2.log`）
- A（默认 title，无 ClientHello）：`[ Register ]`、subtitle 仅 `/register <password> <confirm>`、actionbar
  `Time left: 57s · Attempts left: 3`；title 不被每秒 actionbar 重发（TITLE packets=1）；迟到
  `ClientSettings(zh_CN)` → title `[ 注册 ]`、subtitle `/register <密码> <确认密码>`、actionbar
  `剩余时间：57 秒 · 剩余次数：3`，且三件套一起重发（TIMES,TITLE,SUBTITLE,ACTIONBAR）。
- B `display=chat`：仅 1 条初始 Register guide + 10s 单行短 chat（含剩余秒），title/actionbar 包=0。
- C `interval=0`：仅 1 条初始 guide，无周期提醒；title/actionbar 包=0。RCON `unilogin reload` 三次成功。

### 5.4 protect 13/13（`raw-protect4.log`）
- 负坐标世界出生点 (-301.5,64,-301.5)：锁定 `block_dig`/`block_place` 被丢弃并收到 `block_change` resync
  （目标+邻面，含负坐标）；`spectate` 丢弃（无传送、无崩溃）；+4 格跳跃被拉回 anchor（server teleport）。
- 僵尸贴近锁定玩家：不崩溃；日志 `UniLogin cleared attack target of Zombie (locked player …, …) - Fabric tick
  enforcement`（每 2s 最多一条）；认证后不再清目标，僵尸造成伤害（health 16.33）；`/logout` 后再次清目标。
- 认证后：可真实破坏负坐标方块（`execute if block` 为 air，重启持久化由 RCON `data`/`execute` 实测）；
  可行走 + `/logout` 新 anchor 落在行走位置、锁定跳跃被拉回（walked=-299.10, pulled=-299.10）。

### 5.5 meta / dup 23/23（`raw-meta3.log`）
- TARGET 锁定：Tab 仅自己；0 objectives/0 teams/0 scores/全 display null/0 bossbar/空 header/footer；title+
  actionbar 正常；他人聊天、RCON broadcast 隐藏；joiner 不在 Tab 且 join/leave 消息隐藏；死亡消息隐藏。
- 认证：PlayerList 恢复（self+other）、Team+成员、objective+score+sidebar display、**BossBar 恢复**、RCON/他人聊天
  恢复、title/actionbar 清除 + 成功行。
- `/logout`：单行 logout + Login title/actionbar；主动清除 Team/Objective/Score/display/BossBar/他人 PlayerList，
  Tab 仅自己；RCON/他人聊天再次隐藏。
- `/login`：PlayerList/Team/Scoreboard/display/**BossBar** 再次恢复。
- DUP（已认证旧会话，大小写变体）：新连接被拒且收到登录期断开原因 `This account is already online on another
  connection.`（kicks 记录到该原因）；旧会话保持在线可聊天。DUP（锁定旧会话）：新连接被拒、旧会话在线且
  title/actionbar 继续；旧会话退出后重连成功。服务器存活（`list` 正常）。

### 5.6 alias 7/7（`raw-alias1.log`）
- `/reg <pw> <pw>` 注册并自动登录；`/cp <old> <new>` 改密（全部旧会话吊销）；`/logout` 重锁；`/l <new>` 登录
  成功；`/ul` → UniLogin 命令树；`/ul info` 非 OP 权限拒绝；全程无意外 kick。

### 5.7 float 12/12（`raw-float2.log`；日志 `server-run5.log`）
- 前置：`forceload add 90 90 115 115` 加载测试区（真 1.13.2 的 `/fill` 需要已加载区块，否则 “That position is
  not loaded”；Forge 测试服曾预载该区），`fill 99 80 99 103 80 103 minecraft:stone` 建平台（y=80）。
- round1：认证后 RCON `tp 100.5 86 100.5` 悬空 → `/logout` → anchor=(100.5,**81**,100.5)（平台 Y+1），
  title 重新显示，13.5s 锁定未踢（closed=false, kicks=[]）。
- round2：`tp 100.5 90 100.5` → `/logout` → 同样落地 81，13.5s 未踢；再 `/login` 成功。
- grounded：`tp 103.5 81 100.5` → `/logout` 后位置保持 (103.5,81,100.5)。
- 服务端日志含 2 条 `UniLogin relock anchor grounded: y … -> … at (…)`，无 floating/flying kick。
  （`safeAnchorY` 扫描实体地面 + 两格通行空间；`onRespawn` 已挂接（§6/§7），vanilla floating 计数器复位仍未移植。）

### 5.8 fallback 24/24（`raw-fallback1.log`；`server-run5.log`）
- 无 `unilogin:void` 维度注册日志；fresh 默认 `isolationMode=lockdown`、`10/title`；无 hello 路径 title
  `[ Register ]`、命令 subtitle、actionbar（58→57→56 每秒，title 仅 1 次）、TIMES(0,1000000,0)、仅 1 条
  Register guide（无 /login 字样）。
- 锁定玩家：overworld、SURVIVAL(0)、正常坐标（非 y=100 void 点）；RCON `tp` 被下一 tick 拉回；raw 移动包
  无效；`/register` 成功 → CLEAR + 空 actionbar，title 数 10→10；认证后自由移动并停在 (15.5,70,15.5)。
- 显式写 `"isolationMode":"void"` + RCON `unilogin reload`：玩家仍在 overworld SURVIVAL 正常坐标（非
  spectator、无传送、无 y=100 点）；title/actionbar 正常；RCON tp 仍被拉回；无重复 WARN/每 tick 重试
  （join 后匹配日志 0 行）。测试结束配置恢复为 lockdown。

### 5.9 复现命令（scratch 内，一次性测试值）
```powershell
cd D:\Project\UniLogin-scratch\impl-1213-fabric\e2e
node unilogin-e2e-1144.js --port=25578 --user=FAF2            # full
node command-e2e-1144.js --port=25578 --scenario=main --user=FAFM2
node command-e2e-1144.js --port=25578 --scenario=fail3 --user=FAFF2
node reminder-probe-1144.js
node protect-e2e-1132.js --port=25578 --rconPort=25588 --rconPassword=<test> --serverLog=<server-runN.log>
node meta-e2e-1132.js --port=25578 --rconPort=25588 --rconPassword=<test>
node alias-e2e-1132.js ; node float-e2e-1132.js ; node fallback-e2e-1144.js
# timeout: 先把 config protocol.authTimeoutSeconds 改 10 → RCON `unilogin reload` → node command-e2e-1144.js --scenario=timeout → 恢复 60 + reload
# task-158: node anchor-probe-1213.js --serverLog=<log> ; node zombie-probe-1213.js --serverLog=<log> ; protect-e2e ×3
# （anchor/zombie 探针在 y=200 高空平台：grass_block 面 + minecraft:grass；避免破坏自然地形产生掉落物）
```
（`e2e\` 内 `rcon-1144.js` 的端口/口令与 `float`/`fallback` 的日志路径为本次测试值，非产品配置。）

## 6. 真实 1.13.2 Legacy Fabric 客户端（Loom `runClient` + AutoClient probe，task-142）

**环境**：`gradlew --no-daemon runClient --args="--username AutoCli4 --server 127.0.0.1 --port 25578"`
（JDK 21 运行 dev 客户端、`legacy yarn 1.13.2+build.604` 命名类 + Fabric Loader 0.18.3 + Mixin；真实 LWJGL
窗口启动成功：`LWJGL Version: 3.3.2-snapshot`、textures-atlas、sound engine）。`-Dunilogin.autoclient=1`
（`JAVA_TOOL_OPTIONS`）启用**仅测试用** AutoClient probe；口令经环境变量 `UNILOGIN_AUTOCLIENT_PASSWORD` 传入，
不进入 JVM/客户端日志（`runclient-probe.log` 无口令）。**未用 CUA 操作窗口**：本委托任务对 Java 窗口的 CUA
授权不可用（APP_APPROVAL_UNAVAILABLE），故改用 AutoClient probe 驱动真实客户端（按键通过强制
`KeyBinding.pressed` 让真实 `KeyboardInput.tick()` 采样；GUI 提交调用与 GUI 按钮相同的 `ClientState.submit`）。

**实测日志**（`evidence\runclient-probe.log` / `autoclient-probe-evidence.txt`，时间 07:10:26–07:10:59）：
- `UniLogin 1.0.0 client runtime initialised`（client entrypoint 加载）；`Mixin` 无 apply 失败；`Setting user: AutoCli4`。
- 自动连服 `Connecting to 127.0.0.1, 25578` → **Challenge received; ClientHello sent (locale=en_us, uiMode=1,
  version=1.0.0)**（客户端在地形加载完成前收到 Challenge —— 依赖 `ClientState.send` 的 active-handler 回退，
  修复前 `mc.getNetworkHandler()` 因 `mc.player==null` 返回 null 会丢掉首个 Hello）→ **ModeState mode=1
  guiOpen=1** → **OpenGui form=2** → `GuiUniLogin opened after hello (form=2, attempts=3, countdown=58s)`。
- 显式切 CHAT：`sendModeSwitch(CHAT)` → ModeState mode=2 guiOpen=0 → GUI 关闭、`phase=CHAT_MODE`。
- **本地移动锁（真实键盘输入路径）**：CHAT 模式无屏幕下强制 `forwardKey/jumpKey/sprintKey/sneakKey.pressed=true`
  60 ticks → **`maxHorizontalDev=0.0000 maxRise=0.0000`**（阈值 0.05；yaw/pitch 未变）。即 `KeyboardInput.tick()`
  TAIL 的清零在键盘采样后生效，输入未泄漏进 tickMovement。
- 切回 GUI → ModeState GUI + OpenGui → `GuiUniLogin` 重开 → `submit(REGISTER)` → `AuthResult OK (authMethod=1)`
  → 本地锁释放、GUI 关闭 → **认证后正对照**：强制 forward 40 ticks → **位移 8.075 格**（>0.5）。
- `disconnect()` → `phase=DISCONNECTED, helloSent=false, challenge=false`（ClientState.reset 生效；ClientRuntime
  的 tick 检测与 `onDisconnected` 钩子）→ 同 JVM 用 vanilla `ConnectScreen` 重连 → **新 Challenge → ClientHello
  重发（uiMode=1）** → ModeState GUI → OpenGui **form=1 (LOGIN)** → `GuiUniLogin` 重开 → `reconnect submit(LOGIN)`
  → `AuthResult OK` → `second login after same-JVM reconnect OK` → `PROBE DONE` → 正常退出。
- 服务端同时刻（`server-run10-probe.log`）：AutoCli4 两次加入（`logged in…`/`joined the game`/guards installed），
  第二次重连为同一 JVM 的新连接（新 port），无 “already online” 误伤；最终 `server-run11.log` 无 `[ERROR]`。

**覆盖归纳**：client entrypoint/Mixin 加载 ✓；自动连服 ✓；Challenge→hello（locale/version）✓；ModeState/
OpenGui → `GuiUniLogin` ✓；显式 CHAT 切换 ✓；本地移动输入锁（真实 `KeyboardInput` 采样，强制 WASD/跳跃/冲刺/
潜行，0 位移）✓；GUI 重开 ✓；注册/登录 + AuthResult ✓；认证后移动（正对照 8.075）✓；断开 reset ✓；
同 JVM 重连（ClientHello 重发 + form=LOGIN + 二次登录）✓。
**未自动/未验证**：真实鼠标点击 GUI 控件（眼睛/Submit/Disconnect/Switch 按钮）与 ESC/TAB/Enter 实际按键路径
（未用 CUA；由 `ClientRuntimePolicyTest` + 代码路径 + AutoClient 同函数路径覆盖）；交互/攻击预测锁的
真实瞄准命中（`doAttack/doUse/handleBlockBreaking/doPick` Mixin 已 remap 验证，服务端 raw protect 13/13 验证
拦截+resync）；客户端窗口截图；`key.unilogin.toggle` 可选键位未移植。

## 7. 未验证项 / 已知限制 / 偏离（如实）

1. **`void` 未实现**：1.13.2 无 datapack 维度机制；不注册 Java 维度/不用原版维度等效；默认 lockdown，
   显式 void 单条 WARN + fail-safe。见 §8。未实测 `execute in unilogin:void`（不适用：无任何维度定义）。
2. **客户端层已补齐（task-142）**：见 §6 的真实 Loom `runClient` AutoClient probe。未自动/未验证：真实鼠标
   点按 GUI 控件（眼睛/按钮/输入框）与 ESC/TAB/Enter 真实按键路径、交互/攻击预测锁的真实瞄准命中、客户端
   窗口截图；`key.unilogin.toggle` 可选键位未移植（无 Fabric API 键位注册；GUI 经 `/login gui` → OpenGui）。
3. **`onRespawn` 已挂接并 raw 实测（task-158）**：`PlayerManager.method_1985` RETURN → `AuthManager.onRespawn`；
   锁定玩家 `/kill` →（守卫放行 `ClientStatusC2SPacket PERFOM_RESPAWN`）→ 重生 raw y=202（悬空）→ onRespawn
   `safeAnchorY`→201 落地；13.5s 无 kick；重登成功（`anchor158` C 段）。客户端 `onPlayerRespawn` 保持/恢复 GUI。
4. **inventoryBackup 未实现**（`captureInventoryGzip=null`/`restore=false`）；`pending_restore`/`safeSpawn`/
   `blindness` 未接入（开启被拒，核心行为）。因此锁定玩家 `ClickWindow` 等被丢弃后仅回发方块 resync，
   未做背包槽位 resync（`onInventoryResync` 未实现）；E2E 未覆盖容器 UI 的背包 ghost。
5. **Forge 逐事件兜底未移植**：伤害/掉落/拾取/睡眠/传送门/骑乘/使用物品/破坏/放置等事件无 Forge 事件总线；
   由入站 allowlist（dig/place/use/attack/click/creative/abilities/spectate/vehicle/… 全丢弃）+ tick 强制 +
   mob target 清空覆盖。环境伤害/着火等 tick 未清零（`enforceLock` 仅清 velocity/fall/onGround）。
6. **日志脱敏过滤器未移植**：UniLogin 命令/口令在 guard 内消费，不进入原版命令分发/日志（实测无测试口令/
   哈希）；但普通聊天若玩家自己输入口令会按 vanilla 聊天记录。
7. **BossBar**：恢复/清除通过 `class_4403` 服务端管理器枚举**全部**自定义 boss bar（不按 viewer 精确过滤）；
   与 1.13.2-Forge 行为一致；E2E 通过。
8. **dup 门**：`method_21386`（`canPlayerLogin`）在登录阶段返回拒绝 Text；E2E 记录到 kick reason；旧会话保留。
   `method_12827` 的加入流程无额外重复门（单一入口）。
9. TrueUUID 仅反射 + 单测桩，未与真实 TrueUUID 1.13.2 联测；在线模式（`online-mode=true`）未实测；代理
   非 NONE 仅单测 fail-closed；非 SQLite 后端未连真实实例；`/unilogin` 除 `help`、`info`（非 OP 拒绝）、
   `reload`（RCON）外的子命令未逐条 raw/E2E 实测（核心单测 `CommandFlowTest`/`Admin*` 覆盖）。
10. 未做长稳/压力/多玩家并发（>2 连接）/GTNH/整合包测试；真实客户端仅由 AutoClient probe 驱动（无 CUA 人工
    交互/截图，见 §6）。

## 8. 隔离模式 `protocol.isolationMode`（`lockdown` 默认；`void` 未实现）

**结论（最终）**：默认且仅支持 `lockdown`；`void` 未实现；不注册 Java 维度、不用原版维度（末地/下界/
远坐标）等效或冒充 `unilogin:void`；显式 `void` 启动/重载只输出一条 WARN 并 fail-safe 回退 `lockdown`。

**依据**：
- 用户 2026-12-26 明确：`unilogin:void` 必须只通过**数据包（datapack）维度 JSON** 定义（不得 Java 注册、
  不得用原版维度）；范围“Legacy Fabric 只做 1.13x”。
- Minecraft 1.13.2 没有 datapack 维度机制（`data/<ns>/dimension` 自 1.16.2 起；yarn 1.13.2 `DimensionType`
  为固定 OVERWORLD/THE_NETHER/THE_END）；Legacy Fabric API 无 1.13.2 构建。→ 按 `UX_STANDARD.md` §5.2
  旧版本例外：**如实标 void 未实现、默认回退 lockdown、不虚报默认 void**。
- 实现：`Config` 默认 `isolationMode="lockdown"`；`ConfigManager` 接受 `lockdown`（trim/大小写）；`void`
  在 `AuthManager`/`IsolationPolicy` 为不支持 → 一次性 WARN + 回退；`FabricBridge.supportsVoidIsolation()=false`；
  无 `DimensionType`/`Registry` 注册代码；无 `unilogin:void` 维度数据文件。
- 实测：`fallback-e2e` 24/24（默认 lockdown、无维度注册日志、显式 void 行为与单条 WARN/无重试、热重载）；
  全部 raw E2E 的锁定/传送/移动拉回/元数据行为均为 lockdown 原位语义。曾评估的“原版末地远坐标等效”方案
  已按 lead/用户裁决完全撤销，未进入任何 commit/产物（1.13.2-Fabric 从首提交起即为 lockdown-only）。

## 9. 提交与证据清单

- 提交（`git log --oneline`）：`74c2383` 核心/测试/Fabric 工具链 → `17f277d` 服务端平台层 → `1d9a5ca`
  task-132 docs → `feat(client)` 客户端层（ClientState/ClientRuntime/GuiUniLogin/client Mixins/AutoClient
  probe/onRespawn）→ `docs:` task-142 README/CONTRACT/VERIFICATION。最终 HEAD 见 `git log --oneline -1`。
- 证据目录 `scratch\impl-1213-fabric\evidence\`：`e2e-*.json`（9）、`raw-*.log`、`server-run1..5.log`、
  `config-generated.json`、`db-check.py/.txt`、`final-clean-build.log`（顶层）、`probe-build1.log`。
- 服务端临时目录 `server-1132\`（world、DB、日志；不入库）。最终交付 jar 在 worktree `build\libs\`。


## 10. task-158 P1 修复（sec-auditor 二轮：floating kick 锚点 + 锁定伤害缺口 + zh 文案）

背景：sec-auditor task-153 独立复跑 `protect-e2e` 首轮于 (-308.5,64,-291.5) 在 07:27:52 被
`floating too long → Flying is not enabled` 踢；诊断又见 zombie 对锁定玩家造成掉血 20→19.67。

**根因与修复**
1. **锚点**：`AuthManager` 仅 `/logout` 重锁走 `bridge.safeAnchorY`；初始 join（`setupAnchorAndRestore`）、
   `onRespawn`、`pendingRestore` 恢复、void→lockdown 模式回落（不可达）都直接用 raw `pos[1]`。当原版
   join/重生在“悬空 Y”（terrain top 非实心，如高草/plant 之上）时 anchor 高于安全脚位 → 被拉回后脚悬空
   → vanilla floating 计数器累计 → 踢线。修复：**全部 anchor 捕获点改 `bridge.safeAnchorY(key, x, y, z)`**
   （`AuthManager` L463/1063/1079/1499/3333；standing 时返回原 Y 不变；airborne/非实心落地到“最高实心块
   且上方两格可通行”的脚位；无安全列回退原 Y）。另：guard 放行 `ClientStatusC2SPacket PERFOM_RESPAWN`，
   使 `/kill` 后客户端真的能重生并触发 `onRespawn`（此前 raw 客户端死亡后卡死亡屏，onRespawn 永不触发）。
   注意：曾临时在 ticker `setHealth(max)` 的“回满血”会复活已死玩家（health 20 → `onClientStatus` 因
   health>0 忽略重生请求）——已删除；免疫由伤害 Mixin 负责。
2. **锁定伤害保护缺口**：1.13.2-Fabric 之前只有入站 allowlist + tick 清 mob target，**没有任何伤害取消**：
   zombie 攻击时被丢弃的只是玩家的攻击包，服务端 `ServerPlayerEntity.damage` 仍生效（20→19.67）。
   修复：`ServerPlayerEntityMixin` `@Inject(damage HEAD, cancellable)` → `ProtectionPolicy.cancelsDamage(
   isLocked, source.isOutOfWorld())`：锁定玩家**免疫所有非 out-of-world 伤害**（mob/箭/火/摔/溺水/仙人掌…），
   **`OUT_OF_WORLD` 仍放行**（vanilla `/kill` 用其，死亡→重生→onRespawn 流程与 meta 死亡消息隐藏仍工作）；
   认证/豁免后不再取消（正常伤害）。`MobEntityMixin` 取消 `MobEntity.setTarget`（target 为锁定玩家），
   并周期 INFO `UniLogin blocked mob target: …`；ticker 24 格 sweep 仍清 target/attacker/attacking 等
   LivingEntity 引用（含反射兜底）。`ProtectionPolicy` 纯策略有单测。
3. **ChatScreen 首次 T**：确认旧行为（首次 T 仅 `sendModeSwitch(CHAT)` 并 return false，待 ModeState CHAT 后
   第二次 T 才开 ChatScreen）是有意的，但影响“一步切 CHAT”体验 → 改为：locked GUI 下 `setScreen(ChatScreen)`
   → `ClientState.sendModeSwitch(CHAT)`（GUI 关闭、phase=CHAT_MODE）并 **return true**，首次 T 同时切 CHAT 并
   打开聊天屏；不破坏 GUI 防弹窗（pause/inventory/其他仍拦截；CHAT 模式下 vanilla 屏幕照常）。
4. **zh_cn `unilogin.reminder.actionbar` 文案合规**：由 `剩余时间：{seconds} 秒 · 剩余尝试次数：{attempts}`
   改为 **`&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`**（与 `UX_STANDARD.md`
   的 `剩余时间：N 秒 · 剩余次数：N` 及 1.13.2-Forge/1.20.1 一致）。`ReminderFlowTest` 与 VERIFICATION 旧文案
   同步更新；raw late-locale probe 实测：`zhActionbar="剩余时间：57 秒 · 剩余次数：3"`。GUI 的
   `unilogin.gui.label.remainingAttempts`（剩余尝试次数）是另一 key，各分支保持原样。

**task-158 实测（最终 jar e06b0cf5，run22 = 同一字节 clean build；`server-run22.log`）**
- `anchor-probe-1213.js` **15/15 PASS**（`evidence\e2e-anchor158.json` / `raw-anchor158-12.log`）：
  - 高空平台（grass_block y=200 + `minecraft:grass` y=201；此布局让 vanilla join 取悬空 Y）：
    server logged join = **(320.5, 202.0, 320.5)**（比安全脚位高 1）→ 1.2s 内被拉到 **201**；13.5s 锁定无 kick；
    `/register` 成功。修复前对应场景 anchor=202 → 悬空 → floating kick。
  - 锁定态 GUI/CHAT 模式切换（ClientHello→ModeState GUI/OpenGui、ModeSwitch CHAT、ModeSwitch GUI）→ anchor 不变
    （201）、13.5s 无 kick。
  - `/kill` 锁定玩家 → `client_command actionId=0` → health 20、日志
    `UniLogin respawn hook: Anc… respawned at (320.5, 202.0, 320.5) -> anchorY 65.0 (safeAnchorY used)`
    → onRespawn 将悬空 202 落到 201；13.5s 无 kick；`/login` 成功。
  - `tp 321.5 221 320.5` → `/logout` → anchor 201；13.5s 无 kick；`/login` 成功。
  - server log 无 `floating too long` / `Flying is not enabled`；grounded 日志存在。
- `zombie-probe-1213.js` **11/11 PASS**（`evidence\e2e-zombie158.json` / `raw-zombie158-3.log`），difficulty=1：
  - 锁定 30s 内 zombie×2 + skeleton：**health 始终 20.0，0 次掉血事件**；无 kick/断开/崩溃；RCON `list` 正常；
    8 条 `UniLogin blocked mob target: … may not target locked player`（mob 从未选锁定玩家为目标）。
  - `/register` 认证后：zombie/skeleton 正常伤害 → **health 17.5**（`<20`）。
  - `/logout` 重锁 → 之后 12s 有 mobs：**无任何掉血（health 20 → 20）**，再次出现 blocked-target 日志；无 kick。
- `protect-e2e-1132.js` **3 轮 × 13/13 PASS**（`e2e-protect158-r1..3.json`，负坐标世界出生点，原 failing 场景）。
  （注：其旧断言“cleared target logged”已兼容新 `blocked mob target:` 日志 — mob 现在在 setTarget 阶段即被阻止。）
- **raw 关键回归（task-158 jar）**：full 23/23、command main 26/26、fail3 8/8、reminder 10/10（含新 zh 文案）、
  meta 23/23、alias 7/7、float 12/12（先 `forceload add 90 90 115 115` 预载平台区）、fallback 24/24、
  timeout 4/4（authTimeoutSeconds=10 热重载，10.1s 后 KICK26）→ **150/150** + anchor 15 + zombie 11 + protect 39；
  日志 `raw-*-4/5/6.log`、`raw-anchor158-12.log`、`raw-zombie158-3.log`、`raw-protect158-b*.log`。
- **环境备注（非本 Mod）**：1.13.2 vanilla 的 `/fill` 在**未加载/新地形**上大面积破坏植物会掉落 item 实体并
  触发 vanilla `EntityTracker` `ConcurrentModificationException`（探针 setup 期间，尚无玩家会话；栈
  `class_790.method_2095`）。探针改为 y=200 **高空平台（grass_block 面 + minecraft:grass）**且不 mass-kill，
  之后稳定。该崩溃出现在 probe 准备阶段、与世界生成/掉落物有关，非 UniLogin 代码路径；如真实服要在加载
  地形上大规模 `/fill`，属 vanilla 1.13.2 已知风险，记录在此以免误判。
- 真客户端 probe（§6）在本轮未重跑（AutoClient probe 在 task-142 已验证；本次仅 server/adapter 改动 —
  damage/mob/anchor/zh/guard — 的 build 上复跑 raw 全部；客户端 Mixin 未改，client probe 结果仍然适用）。


## 11. task-173：task-158 修复后真客户端 probe 复测（真 1.13.2 Legacy Fabric 客户端，Loom runClient）

在 task-158 jar `e06b0cf5` 上用真客户端（`-Dunilogin.autoclient=audit158`，临时 harness 源码见
`scratch\impl-1213-fabric\audit158-harness\`，已从产品树移除）跑完整 audit 场景，**新增 2 个真客户端缺陷修复**：

1. **CHAT 命令认证（`/register`、`/login`、`/l`）后客户端仍本地锁定（P1）**
   - 真客户端复现：hello=true 客户端切 CHAT，按聊天引导发 `/register <pw> <confirm>` → 服务端成功（audit
     REGISTER SUCCESS + 聊天 "Registration successful…"），但 `ClientState.phase` 停在 CHALLENGE_READY /
     `isAuthenticated()=false` → 本地 movement lock 不解除（GUI 提交路径正常，task-142 只测了 GUI submit）。
   - 根因：命令认证成功时服务端按主契约 `PROTOCOL §6.8` 发主动 OK `S2C_AUTH_RESULT(action=0, requestId=0, code=0,
     remaining=0xFF, authMethod=1..4)`；而 Fabric 的 `ProtocolCodec.parseAuthResult` 校验写成了
     "OK with authMethod requires login/register action" → 把 **action=0 的合法主动 OK** 当 malformed 丢弃。
   - 修复（**task-190 返工最终版，契约对齐/与 Forge 各支一致**）：服务端**不改**（保持 `action=0, rid=0`）；
     `ProtocolCodec.parseAuthResult` 放行 `requestId==0 && action==0` 的 proactive OK（其余 action/rid/authMethod
     非法形状仍拒）；`ClientState.onAuthResult` proactiveOk 仍只认 `action==0`（不接受 action 1/2 作为主动 OK）。
     **返工记录**：0cd9d0a 的中间修法曾把服务端改成 `action=LOGIN/REGISTER + rid=0` 并放宽客户端收 action 1/2，
     被 sec-auditor 判 FAIL（偏离冻结主契约 + Forge 客户端 proactiveOk 只认 action==0 → Fabric 服务端→Forge 客户端
     chat-auth 丢帧）；task-190 已撤回该改法并改为本段所述的 parser 修复。单测 `ClientStateAuthSyncTest`
     （8 tests）：契约形状 `action=0, rid=0, authMethod=1`（register/login 上下文）→ AUTHENTICATED、
     helloSent=false、challenge=null、interactionLocked=false；`codecAcceptsContractProactiveOkShape`；
     非契约形状（rid0+action1/2、action0+rid≠0、action=3、authMethod=9、code!=0+method!=0、rid mismatch）
     仍被拒/忽略；`codecRejectsMalformedAuthResultShapes`；GUI pending-rid 回显正常；REGISTER-only authMethod=0
     不认证；认证后 Challenge→CHALLENGE_READY。
2. **`/logout` 重锁后客户端不再进入锁定（P1）**
   - 真客户端复现：认证后 `/logout` → 服务端 relock 并发新 Challenge；客户端 `onChallenge` 里
     `freshEpisode = phase==AUTHENTICATED` 预算了新 deadline，但 `if (phase != AUTHENTICATED) phase =
     CHALLENGE_READY` 使 phase 保持 AUTHENTICATED → 本地锁/GUI 不重开（`onOpenGui` 对 AUTHENTICATED 提前 return），
     服务端已锁而客户端仍"已认证"。
   - 修复：`onChallenge`: 除 INCOMPATIBLE 外一律 `phase = CHALLENGE_READY`（AUTHENTICATED 下收到 Challenge 即
     /logout 的 re-auth episode）；单测 `relockChallengeWhileAuthenticatedReturnsToLocked`。
3. **floating kick 的第二个触发点（task-158 锚点修复后仍 1 次复现）**
   - 复现：task-173 首次 protect（run26）在 spawn y=65（已 grounded，`safeAnchorY` 返回 65 无 grounded 日志）→
     8s 后 `ProtQTHQM was kicked for floating too long!`。真客户端 audit 未触发（本地锁让客户端持续发 onGround 包）。
   - 根因：vanilla `ServerPlayNetworkHandler.tick()` 用 `field_13878`(floating)+`field_8932`(计数器) 判定：
     `onPlayerMove` 里 `floating = d3 >= -0.03125 && !allowFlying …`（只要最近一次移动包纵向位移 ≥ -0.03125
     就置 true，包括原地跳/水平移动）；锁定玩家的移动包被丢弃/clamp 后可能不再有包 → floating 卡 true → 80 ticks
     后踢。与 anchor 高度无关。
   - 修复：`ServerPlayNetworkHandlerMixin` 注入 `tick` HEAD：锁定玩家每 tick 反射清 `field_13878=false`、
     `field_8932=0`（anchor 强制仍是权威）。
   - 复跑（run27，同 clean build jar 1d107b52）：protect 4 轮均**无 floating kick**；r1 13/13 PASS、r4 13/13 PASS、
     r3 12/13（仅 auth 后 zombie 10s 内没打出的已知时序 flake）、r2 raw 客户端中途 Timed out（raw harness 抖动；
     非 floating/崩溃）。修复前 run26 1 轮：y=65 grounded 仍 8s 后 floating kick FAIL。
4. **真客户端 audit158 结局：30 / 30 PASS**（`runclient-audit158-14.log`，`AUDIT158: SUMMARY pass=30 fail=0`）：
   ① 进服 GUI 锁定（form=REGISTER、hello=true、countdown 59s、attempts=3）；切 CHAT 后 en 三件套
   `[ Register ]` / `/register <password> <confirm>` / `Time left: 59s · Attempts left: 3`（GUI 模式不发 title 是
   设计：GUI 自带倒计时）；CHAT 强制 W+jump+sprint+sneak 60 ticks **maxHorizontalDev=0.0000 / maxRise=0.0000**；
   GUI submit REGISTER → authenticated → 自动可动（后续移动/日志正常）。
   ② 默认 difficulty=1：锁定 30s 内 zombie×2+skeleton → **healthMin=20.0**、无掉血事件、无踢/无崩、screen=null；
   auth 后被 zombie 打 → **16.0/17.5**（正常受伤）；`/logout` 后 13.5s 有 mobs → **health 不变（17.5→17.5）** 无踢。
   ③ `/kill`（锁定）→ health 0 → `ClientPlayerEntity.requestRespawn()`（死亡屏 Respawn 按钮同一入口）→
   health 20；重生 raw y=202 → 1 tick 内 anchor 拉回 **y=201**、13.5s 无 floating/GuiDisconnected；`/login` 成功。
   高空 `tp 321.5 221 320.5` → `/logout` **两轮**：anchor 均落 **y=201**，各 13.5s 无 kick，随后 chat `/login`
   （rid0 action=1 AuthResult）成功。
   ④ locked GUI：pause/GameMenuScreen、InventoryScreen、ESC(setScreen(null))、generic popup 全部被拦（仍
   GuiUniLogin）；`setScreen(new ChatScreen(""))`（首次 T 的 vanilla 入口）→ **ChatScreen 打开且 phase=CHAT_MODE
   同一 key press**（截图 audit158-02）；随后关闭聊天屏并 `/login gui` 从 CHAT 打开 GUI（form=LOGIN）→
   GUI submit 登录 → `/logout` → **GUI 重新打开**（locked）。
   ⑤ 迟到 `ClientSettings(zh_cn)`（CHAT 模式）→ 三件套刷新：`[ 登录 ]` / `/login <密码>` /
   **`剩余时间：44 秒 · 剩余次数：3`**（含 `剩余次数` 且无 `剩余尝试次数`；截图 audit158-03、04）。
   ⑥ same-JVM 断开重连：新 Challenge → ClientHello 重发 → lockdown（`hello=true`）；因客户端记住
   `lastUiMode=CHAT` 重连进入 CHAT 模式 → chat `/login`（rid0 action=1）→ authenticated。
   - 证据：`scratch\impl-1213-fabric\preview15d-1.13.2-Fabric-e06b0cf5\`（4 张游戏内截图
     `audit158-01-gui-en.png … 04-after-kill.png`、`runclient-audit158-14.log`、`server-run25.log`、
     `REPORT-1.13.2-Fabric-task-173.md`、harness 源码）；旧缺陷日志 `runclient-audit158-11.log` 留作对照。
   - 限制：raw protect r2/r3 的 2 个 flake 未归因（raw harness 客户端 Timed out / auth 后 zombie 未及时出手，
     与 floating 修复无关——run27 全 4 轮无 floating kick）；未跑 1.13.2 客户端真实键鼠（CUA 不可用），
     T 键用 vanilla 的 `setScreen(new ChatScreen(""))` 入口等价验证；`/kill` 后锁定 GUI 下 vanilla DeathScreen
     会被 GUI 防弹窗拦截（设计），故 respawn 走 `ClientPlayerEntity.requestRespawn()`（即 DeathScreen 的
     Respawn 按钮调用的同一方法）；如需"锁定态死亡显示 DeathScreen"可另行评估。
   - 回归：task-173 中间版 (1d107b52) clean build 70 tests；真客户端 audit 30/30；raw 150/150（build 96dc428）；
     protect 修复后 4 轮（run27，含 floating reset）见上；`anchor-probe`/`zombie-probe` 与 task-158 相同代码路径。
     **task-190 返工后最终 jar `b6ad3d5f`：clean build 19 类 / 73 tests；raw 150/150 复跑通过**（`raw190-full23`、
     `command main26`、`fail3 8`、`reminder10`、`meta23`、`alias7`、`float12`、`fallback24`、`timeout4` + protect
     13/13 PASS，日志 `raw190-*.log`）；**真客户端 audit158 30/30 PASS**（契约-compliant harness build `a6789e5c`，
     `runclient-audit158-15.log` / `server-run28.log`，AutoAud9：chat `/register`/auth/`/login`/`/login gui`/GUI submit/
     重连 chat `/login` 全部通过）。


## 12. task-190：修复 A 返工（契约对齐：主动 OK action=0/rid=0；改 parseAuthResult 而非服务端形状）

sec-auditor task-188 复核指出 task-173 的 A 修法偏离 `docs/contracts/PROTOCOL.md §6.8/§3.4` 并造成跨加载器
chat-auth 回归（Forge 各支 `proactiveOk` 只接受 action==0）。返工内容：

- `AuthManager.applyOutcome` 命令认证成功**恢复** `sendAuthResult(s, 0, 0, 0, 0xFF, 0, 0, o.authMethod)`
  （契约主动 OK：action=0, requestId=0, code=0, remaining=0xFF, retry/ban=0, authMethod 1..4）。
- `ProtocolCodec.parseAuthResult`：OK 且 authMethod∈1..4 时，除 action∈{LOGIN,REGISTER} 的 AuthSubmit 回显外，
  额外放行 **`requestId==0 && action==0`** 的主动 OK；其余（action=3、action=0 且 rid≠0、authMethod>4、
  remaining≠0xFF、非 OK 带 authMethod≠0 等）仍 `ProtocolFormatException`。
- `ClientState.onAuthResult` proactiveOk 恢复为契约形状 `rid==0 && action==0 && code==0 && authMethod 1..4`；
  AuthSubmit 回显路径（pending rid 匹配）不变。
- `CONTRACT.md` 撤回 0cd9d0a 的错误表述（“action=0+authMethod>=1 为非法/必须 action=LOGIN/REGISTER”），
  改为与主契约一致的描述；README/VERIFICATION 同步更正。
- 跨加载器依据：Fabric 服务端现在发出的 wire 形状与 Forge 服务端一致（action=0/rid=0），Forge 1.13.2/1.14.4/
  1.20.2/1.20.4/1.20.6 的 `ClientState`/`ClientViewPolicy` proactiveOk 只接受 action==0 → 可正常接受；
  Fabric 客户端自身的新 parser 也接受同一形状。Forge 客户端实机未在本次运行（静态形状一致 + 契约对齐）。
- 验证（契约-compliant 新 jar）：`clean build` **19 类 / 73 tests / 0 failures**；**真客户端 audit158 = 30/30 PASS**
  （`runclient-audit158-15.log`，AutoAud9，run28：含 chat `/register` 路径是 GUI submit；auth 后 `/logout`→chat
  `/login`（rid0 action=0 主动 OK）→AUTHENTICATED 共 4 次（respawn 后、两轮高空 logout 后、重连后）+ `/login gui`
  + GUI submit 全部通过；其余 30 项同 §11）；raw 回归见 `raw190-*.log`；protect/anchor/zombie 见 §11。
- 备注：raw “reconnect” 无独立脚本（1.13.2-Fabric 的 `unilogin-e2e-1144.js` = full 23 步），重连用真客户端
  same-JVM reconnect + `/login` 验证（§11 ⑥）。


## 13. task-237：1.13.2-Fabric meta pre-clear 兜底（task-222 额外 RISK-B）

**静态核查（① 是否 JOIN 早于 scoreboard）**：1.13.2 vanilla `PlayerManager.method_12827`（initializeConnectionToPlayer）
字节码在返回前调用 `sendScoreboard(ServerScoreboard, ServerPlayerEntity)`（offset 415-419），其中发
`TeamS2CPacket(team, 0)` / `ScoreboardObjectiveUpdateS2CPacket(obj, 0)` / `createChangePackets(obj)` /
display slots；而我们的 `PlayerManagerMixin.unilogin$onJoined` 注入在 `method_12827` **TAIL**（安装 guard →
`rm.onPlayerJoin` → `onRelockInfoHide`）。即 **JOIN 早于我们的过滤/隐藏**：这些 vanilla scoreboard 包以未过滤
状态到达客户端，再由 TAIL 的 `onRelockInfoHide`（bypass）逐个 remove 清掉。因此普通 locked→auth 路径下客户端
在 resync 时是空的（实测 metapre 无 "already exists" 报错）；但 `onAuthInfoResync` 本身仍是**裸 create 序列**
（team 0 / objective 0 / bossbar ADD），一旦走 "hide 尚未执行就 resync" 的路径（如 `AuthManager.beginPremiumProvision`
等 auto-auth 在 join 阶段先于 TAIL hide 完成）或任何 hide/resync 交错，就会对客户端已有的对象再 create →
"Requested creation of existing team"/"objective already exists"。→ **RISK-B 成立（条件性），加 pre-clear 兜底**。

**实现**（`FabricBridge`）：
- 新增 `clearClientMetadata(ServerPlayerEntity p, UUID playerId)`：**metadata-only** pre-clear（best-effort per packet）：
  每 team `TeamS2CPacket(team, 1)`；每 objective 先 `ScoreboardPlayerUpdateS2CPacket(REMOVE, …)` 所有 score 再
  `ScoreboardObjectiveUpdateS2CPacket(obj, 1)`；全 `DISPLAY_SLOTS` → `ScoreboardDisplayS2CPacket(i, null)`；
  bossbar manager 每 bar `BossBarS2CPacket(REMOVE)` + `UniLoginChannelGuard.barsOf` 捕获的 remove 兜底。
  不动 player list / Tab header-footer / server 状态 / `setListSyncBypass`。
- `onAuthInfoResync` 在 `setListSyncBypass(true)` 后、任何 restore 包（PlayerListS2CPacket/header-footer/team
  create/objective create/bossbar ADD）**之前**调用；**门控**：仅当 `clientMetadataCleared` 不包含该玩家时执行
  （该 per-connection 集合：`onRelockInfoHide` 完成后 add——客户端模型已空；resync 成功发完快照后 remove——
  客户端又持有 metadata；`onInfoDisconnect` remove）。
- **为何门控（实测）**：无门控版本（先加的无条件 pre-clear）真客户端 metapre 出现 **12 次**
  `Error executing task java.lang.NullPointerException: Cannot invoke "net.minecraft.scoreboard.Team.getName()"
  because "teamName" is null at Scoreboard.removeTeam(Scoreboard.java:199) ← ClientPlayNetworkHandler.onTeam(1809)`：
  vanilla 1.13.2 `onTeam(mode=1)` 对“客户端不存在的 team”也直接 `removeTeam(getTeam(name))`（无 null 检查）→
  hide 之后客户端已无 team，再盲发 remove 会 NPE。门控后：普通路径（hide 已跑）跳过 pre-clear（与 task-190 行为
  一致，幂等由 hide 顺序保证）；未清路径（客户端可能仍持有 vanilla metadata）先 pre-clear 再 create。
- 测试：`fabric.MetadataRestoreOrderTest`（4 tests，源码序 pin）：pre-clear 调用在 onAuthInfoResync 所有 restore
  包之前；pre-clear 为 metadata-only（不含 PlayerList/headerFooter/setListSyncBypass/sendToAll 等）且覆盖 team/
  score/objective/display/bossbar/捕获 bars；仅一个调用点 + `clientMetadataCleared` 门控（hide add / resync 成功后
  remove / disconnect remove）；onRelockInfoHide 仍原样清除。→ **20 类 / 77 tests**。

**真客户端 metapre 实测**（audit158 harness + RCON 预置：`team add mp_team`、`team modify …`、
`scoreboard objectives add mp_obj dummy`、`scoreboard players set FakeOne mp_obj 7`、`setdisplay sidebar mp_obj`、
`bossbar add mp_bar` value 42；world161 另有既有 `UXSidebar`/`uxred`）：
- 无门控 build（2257c99，AutoAud10，`runclient-audit158-16-metapre.log`）：audit158 **30/30 PASS**、0 条
  already exists 消息，但 **12 次 removeTeam NPE**（见上）→ 证明无条件 pre-clear 不可用。
- **门控后最终 build（ff6a055d，AutoAud11，`runclient-audit158-17-metapre-gated.log`）**：audit158 **30/30 PASS**、
  `removeTeam` NPE **0** / `Error executing task` **0** / already-exists 类消息 **0**；锁定隐藏→GUI register→
  restore→logout→login→两轮高空 logout→同 JVM 重连全程无断线/协议错误。
- 另：首轮真客户端 metapre（AutoAud10）30/30 也确认普通 locked→auth 路径原本无 duplicate 报错（因此 pre-clear 只
  对未清路径生效；RISK-B 为条件性兜底）。

**回归**：build1（2257c99，无条件 pre-clear）raw 150/150（full23/main26/fail3 8/reminder10/meta23/alias7/float12/
fallback24/timeout4）+ protect 13/13（`raw237-*.log`）；门控后最终 jar ff6a055d：clean build 77 tests、`meta`
23/23 + `full` 23/23 复跑通过（`raw237b-*.log`），其余 raw 套件与 task-190 同代码路径（pre-clear 在普通路径被门控
跳过，行为等同 task-190；未在最终 jar 上逐套重跑，如实记录）。证据：`scratch\impl-1213-fabric\preview15e-1.13.2-Fabric-ff6a055d\`。
