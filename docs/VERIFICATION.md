# UniLogin 1.12.2-Forge — 验证记录（真实执行证据）

> 记录时间：2026-12-24（Asia/Shanghai）。本文件只记录实际执行过的命令与观察到的结果；
> 未执行/失败/不可行项在 §7 明确列出，不把“未测”写成“通过”。证据文件位于
> `D:\Project\UniLogin-scratch\impl-1212-forge\`（scratch，不入库）；分支提交与产物哈希见 §1。

## 1. 交付物与 HEAD

| 项 | 值 |
| --- | --- |
| 分支 | `1.12.2-Forge`（orphan；首个实现提交见 git log） |
| 交付 Jar | `build/libs/UniLogin-1.0.0-1.12.2-Forge.jar` |
| Jar 大小 | 27,614,869 bytes |
| Jar SHA-256 | `8f13773c20613ef8fec0d1eb01573f822fd5d0b14372eb9c914623fe4f0e9d59` |
| 字节码 | class major **52**（Java 8） |
| `build/libs/` 文件数 | 1（仅上述 Jar；无 `-dev`/sources 等附带 jar） |
| 来源 | `./gradlew build`（clean 后重建，无手工后处理；见 §2/§3.1） |

> **交付/验证对象只认最终 Jar `8f13773c…`（27,614,869B）**。修复前候选 `879ab47f…` 存在
> §3.2 的 Forge 不可取消事件崩溃（P0），**已废弃、不得用于部署或复验**；本文档中仅作为迭代历史
> 与崩溃发现背景保留。raw E2E、提醒模式与最终服务端复跑均使用 `8f13773c…`。

Jar 结构核对（真实命令，结果摘要）：

- `jar tf UniLogin-1.0.0-1.12.2-Forge.jar`：7,059 entries；**无** `net/minecraft/`、
  `net/minecraftforge/`、`cpw/` 条目（未 shade 任何 MC/Forge 类）。
- `io/github/codfish789/unilogin/**` 248 个 class；`assets/unilogin/i18n/` 10 个 JSON；
  `assets/unilogin/lang/` 10 个 `.lang`（小写 locale 文件名，1.12.2 规范）；`mcmod.info`；
  `assets/unilogin/sql/` 4 个 DDL；`META-INF/LICENSE`。
- `javap -verbose -cp build/libs/... io.github.codfish789.unilogin.UniLoginMod` → `major version: 52`。
- `javap -c -p ... NetworkChannel$ServerListener`：MC 调用为 SRG 名（如
  `NetHandlerPlayServer.field_147369_b`、`EntityPlayerMP.func_110124_au:()Ljava/util/UUID;`），
  证明 `reobfJar` 生效。
- `META-INF/MANIFEST.MF`：`Implementation-Title: UniLogin`、`Implementation-Version: 1.0.0`、
  `UniLogin-Spec-Version: 1.0`、`UniLogin-Protocol-Version: 1`、`UniLogin-Schema-Version: 1`、
  `UniLogin-API-Version: 1.0.0`。

## 2. 构建（真实执行）

环境：Windows；JDK 8 `C:\Program Files\Java\jdk1.8.0_503`；Gradle 4.9 wrapper；ForgeGradle
3.0.197；Forge 1.12.2-14.23.5.2860；MCP stable_39；代理 `127.0.0.1:7897`。

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
cd D:\Project\UniLogin-worktrees\1.12.2-Forge
.\gradlew.bat clean build --console=plain
```

结果（最终一次，日志 `scratch/impl-1212-forge/build3.log`；在 `build2` 之后修复了 raw E2E 发现的
Forge 1.12.2 不可取消事件崩溃，见 §3.2）：

```
> Task :clean ... :compileJava :processResources :classes :jar :downloadMcpConfig
> Task :extractSrg :createMcpToSrg :reobfJar :assemble :compileTestJava :testClasses
> Task :test :check :build
BUILD SUCCESSFUL in 42s
```

- 同一次 `clean build` 运行全部测试：**63 tests, 0 failures, 0 skipped**
  （`build/test-results/test/TEST-*.xml` 汇总）。
- 迭代记录：`build1.log`（53s，27,614,719B，`build/libs` 唯一产物）→ `build2.log`（32s，
  27,614,803B `879ab47f…`，含 `isolationMode=void` 显式回退）→ raw E2E 暴露并修复
  `ForgeEvents` 对不可取消事件调用 `setCanceled` 导致的服务端 tick 崩溃后，`build3.log`
  （42s，27,614,869B `8f13773c…`，本文件 §1 的最终产物；63 tests / 0 failures）。
- 工具链侦察：`probe-rfg`（RFG 2.0.10，1.12.2 默认 Forge 被硬编码为 14.23.5.2847）成功但
  无法满足 2860；改用官方 2860 MDK 配方（FG 3.0.197 + Gradle 4.9 + JDK 8）实测成功
  （`probe-fg3-build.log`、`probe-fg3/`，scratch）。

### 自动化测试明细（8 个测试类，63 个测试）

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `protocol.ProtocolVectorsTest` | 7 | `protocol-vectors.json` 16 向量 wireHex 逐字节、负向用例、RSA-OAEP-SHA-256/AES-128-GCM 全流程、nonce/请求 id |
| `core.BCryptSha256Test` | 9 | `$unilogin$bcrypt-sha256$12$…` 格式/KAT/预哈希/verify/参数 |
| `core.PasswordPolicyTest` | 12 | 6–64 白名单/75 字符上限/危险字符拒绝/不 trim/弱密码/用户名相同 |
| `core.UxPolicyTest` | 6 | 新标准：title/chat/0 提醒显示选择、Register 表单切聊天仍 `/register`、logout 单行类型、authDeadline 只收紧不放宽、倒计时 ceil、Attempts 行仅在 Login 且有真实次数 |
| `db.StorageTest` | 15 | Schema v1/SQLite/H2、账户/封禁/会话/迁移/注销、WAL、`BEGIN IMMEDIATE`、只读池、Fail-Closed |
| `i18n.I18nAndConfigTest` | 6 | 10 语种键一致性/回退/注入转义/自定义词典；默认配置（含 `chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`、`authTimeoutSeconds=60`）；非法值回退 + `invalidKeys`；**`void` 显式拒绝并回退 lockdown**；reload 原子性 |
| `api.ApiTest` | 4 | 公共 API/事件/取消/异常隔离/无泄密字段 |
| `server.AuthSessionPrecheckTest` | 4 | 入服到 precheck 完成前的 deadline/锁定 tick 门控回归（1.7.10 P0 的同类防护） |

## 3. 真实 Dedicated Server smoke（Forge 1.12.2-14.23.5.2860 + Java 8 + 最终 Jar）

环境：`scratch/impl-1212-forge/server-1.12.2/`，真实 Forge 2860 installer `--installServer`
（`install-server.log`：`The server installed successfully`），Java 8 `1.8.0_503`，
`online-mode=false`、端口 25812（RCON 25813）、`level-type=FLAT`、`mods/UniLogin-1.0.0-1.12.2-Forge.jar`。
本节最初两轮（RCON/持久化/`void` 回退）使用修复前候选 `879ab47f…`；修复 Forge 事件崩溃后，
最终 Jar `8f13773c…` 在**同一真实 2860 安装**上复跑（raw E2E 轮，§3.1），DB 跨轮持久化。

启动命令：

```powershell
java -Xms512M -Xmx1536M -Dfile.encoding=UTF-8 -jar forge-1.12.2-14.23.5.2860.jar nogui
```

实际日志（`server-stdout.log`；前两轮候选 `879ab47f…`：全新 DB + 持久化/void 回退复跑；
最终 Jar `8f13773c…` 的复跑与 raw E2E 见 §3.1/§3.2）：

```
[FML]: Forge Mod Loader version 14.23.5.2860 for Minecraft 1.12.2 loading
[FML]: Java is Java HotSpot(TM) 64-Bit Server VM, version 1.8.0_503 ...
[UniLogin]: UniLogin 1.0.0 pre-initialising (mc=1.12.2, forge 14.23.5.2860; spec=1.0 protocol=1 schema=1 api=1.0.0)
[UniLogin]: UniLogin network channel registered: unilogin:auth
[UniLogin]: UniLogin 1.0.0 initialised
[DedicatedServer]: Done (1.699s)! For help, type "help" or "?"
[UniLogin]: UniLogin storage initialized: type=SQLITE schemaVersion=1 (fresh database)
[UniLogin]: UniLogin storage read pool ready: 4 read-only connection(s) (query_only=ON, busy_timeout=5000ms)
[UniLogin]: UniLogin storage online (SQLITE)
[UniLogin]: UniLogin runtime API self-check passed (1.12.2 core classes resolved; calls reobf-mapped by ForgeGradle 3.0.197)
[UniLogin]: UniLogin runtime initialized (config keys valid, 0 invalid; authTimeout=60s, storage=SQLITE)
[UniLogin]: UniLogin 1.0.0 server runtime ready
```

- 全程 grep `ERROR|Exception|tick error|NoSuchMethod|NoClassDef|ClassNotFound` = **0 条**
  （`server-stdout.log`）；无客户端类加载异常（dedicated server 路径正常）。
- 首次启动生成 `config/unilogin/config.json`（4,428B），默认键实测包含：
  `"authTimeoutSeconds": 60`、`"chatReminderIntervalSeconds": 10`、
  `"chatReminderDisplay": "title"`、`"isolationMode": "lockdown"`、`"defaultUiMode": "GUI"`、
  `"type": "SQLITE"`。
- 停服（RCON `stop`）日志：`UniLogin storage: WAL checkpoint complete (pages=0)` →
  `UniLogin runtime stopped`；停服后 `unilogin.db` 77,824B，`-wal/-shm` 已消失（checkpoint 生效），
  无端口残留（25812/25813 无监听）。第二次启动日志为 `UniLogin storage ready: type=SQLITE
  schemaVersion=1`（非 fresh），且上一轮账号仍在 → **SQLite 持久化/重启恢复实测通过**。

### RCON 真实管理命令与审计（`MiniRcon` 客户端，`Rcon.cs`）

| 命令 | 响应/结果 | 证据 |
| --- | --- | --- |
| `list` | `There are 0/10 players online:` | RCON 输出 |
| `unilogin` | `UniLogin commands: /login <password>, /register <password> <confirm>, /logout, /changepassword <old> <new>, /unilogin gui; admins: /unilogin register|unregister|changepassword|forcelogin|unban|info|binduuid|migrate|reload|purge` | RCON 输出 |
| `unilogin reload` | `Configuration and language files reloaded.` | RCON 输出 + audit `ADMIN_CMD/reload/SUCCESS` |
| `unilogin register SmokeUser SmokePass123!` | 异步成功；audit `REGISTER/SUCCESS`（`registerIp=ADMIN`, `authSource=OFFLINE`）+ `ADMIN_CMD register SUCCESS` | `logs/unilogin-audit.log` |
| `unilogin info SmokeUser` | audit `ADMIN_CMD/info/SUCCESS`（`registered=true, source=OFFLINE, banned=false`） | `logs/unilogin-audit.log` |
| `unilogin info Notch` | audit `DENIED / ERR_TARGET_NOT_FOUND`，无账号泄漏 | `logs/unilogin-audit.log` |
| `stop` | 正常关服 + WAL checkpoint + runtime stopped | `server-stdout.log` |

说明：1.12.2 的 RCON 控制台对部分带组件的 `reply` 不回显（如 `info` 的详情），以服务端
`unilogin-audit.log` 的 `SUCCESS/DENIED` 与详情字段为准；`reload`/`unilogin` 帮助可在 RCON 回显。

### 数据库实测（Python `sqlite3` 只读查询 `query_db.py`）

- 表：`unilogin_accounts`、`unilogin_ip_bans`、`unilogin_meta`、`unilogin_pending_restore`
  （+ `sqlite_sequence`）；`pragma journal_mode` = **`wal`**。
- `unilogin_accounts` 行：`username_lower=smokeuser`、`username_canonical=SmokeUser`、
  `auth_source=OFFLINE`、`password_hash` 前缀 `$unilogin$bcrypt-sha256$12$…`（80 字符，
  非明文、非裸 SHA）、`uuid=NULL`、`offline_uuid=80749657-…`。
- 泄漏检查：`SmokePass123` 在 `server-stdout.log`、`logs/latest.log`、`logs/debug.log`、
  `logs/unilogin-audit.log` 中 grep 命中 **0**（管理命令密码未入日志/审计）。
- 审计 JSONL 8 行，含 `ADMIN_CMD`（reload/info/register）与 `REGISTER`，字段无密码/哈希/盐。

### `isolationMode=void` 显式回退实测（最终 Jar，第二次启动）

把 `config/unilogin/config.json` 的 `"isolationMode"` 改为 `"void"` 后启动最终 Jar，真实日志：

```
[WARN] [UniLogin]: UniLogin config: protocol.isolationMode=void is not supported by the 1.12.2-Forge build; falling back to 'lockdown'
[WARN] [UniLogin]: UniLogin config: 1 invalid key(s) fell back to defaults: protocol.isolationMode
[INFO] [UniLogin]: UniLogin runtime initialized (config keys valid, 1 invalid; authTimeout=60s, storage=SQLITE)
```

`unilogin reload` 亦返回 `1 invalid configuration key(s) ignored: protocol.isolationMode`。
即：`void` 不静默假装生效，明确 WARN + `invalidKeys` + 回退 `lockdown`。

## 3.1 真实 1.12.2 raw 协议 E2E（最终 Jar `8f13773c…`，**56/56 + 8/8 + 5/5 + 5/5 全 PASS**）

真实 1.12.2 网络路径验证（脚本 `scratch/impl-1212-forge/raw-e2e/unilogin-1212-e2e.js`，
使用已安装的 `minecraft-protocol 1.68.0`、`version: '1.12.2'`、protocol 340 作为真实 1.12.2
客户端传输：真实 Login/压缩/KeepAlive/PLAY 状态、custom payload、chat、title 包）。

**传输方式与边界**：连线的 Handshake 未附加 FML marker，Forge 1.12.2 因本 Mod
`acceptableRemoteVersions="*"`（`NetworkRegistry.isVanillaAccepted(CLIENT)==true`）允许入服，
`NetworkDispatcher` 走 vanilla 连接；随后 UniLogin 全部经真实 `unilogin:auth` 自定义载荷通道
收发。因此本 E2E 验证的是 **真实 1.12.2 服务端网络栈上的 Protocol 1 帧、认证/命令/保护/提醒**
（含 raw 客户端主动发送 `ClientHello`/`ModeSwitch`/`AuthSubmit` 模拟兼容客户端），**未单独执行
FML|HS 握手本身**（不虚报为 FML 握手实测；见 §7）。

服务端：Forge 2860 + 最终 Jar `8f13773c…` + Java 8；`difficulty=0`（peaceful，避免挂机时被
僵尸击杀干扰断言；上一轮非 peaceful 运行暴露的崩溃见 §3.2 并已修复）；`maxAccountsPerIp`
临时置 10（测试用配置覆盖，非契约默认）。脚本与结果/日志均在 scratch（不提交测试口令）：
`raw-e2e/run-full5.log`、`results/raw1212-full5-2026-12-24T02-03-48-292Z.json`、
`run-rem-title.log`、`run-rem-chat.log`、`run-rem-off.log` 及对应 `results/*.json`。

| 场景 | 结果 | 关键实测证据 |
| --- | --- | --- |
| `full`（vanilla 路径 + ClientHello/GUI 路径 + 保护） | **56/56 PASS** | 见下 |
| `reminder title`（默认间隔 10） | **8/8 PASS** | TITLE `[ Register ]`、TIMES `(0, 1000000, 0)`、SUBTITLE `/register <password> <confirm> · 58s/57s/56s/55s` 单调递减（4 次/秒级）、无 chat 周期提醒 |
| `reminder chat`（`interval=3, display=chat` 测试覆盖） | **5/5 PASS** | `[UniLogin] /register <password> <confirm> (55s)` → `(52s)`（3s 间隔）；无 TITLE/SUBTITLE |
| `reminder off`（`interval=0, display=title`） | **5/5 PASS** | 4.5s 内仅 1 条初始 guide，无 TITLE/SUBTITLE、无周期 chat 提醒 |

`full` 场景逐项（`run-full5.log`）：

- **握手/协议帧**：Challenge wire 370B，前缀 `01554c474e000101`，严格解析 magic/`u16 1`/
  `type==discriminator`/字段长度；RSA SPKI DER 294B（2048-bit），nonce 16B，`ttl=30`、
  `authTimeout=60`、`remainingAttempts=3`、`min=6/max=64`、`defaultUiMode=1`。所有 S2C 帧均由
  独立解析器（非实现代码）按 `protocol-vectors.json` 布局校验通过。
- **兼容客户端 GUI 路径**：C2S `ClientHello` 21B（`11554c474e000111 05 "en_us" 01 05 "1.0.0"`）→
  `ModeState(mode=1,guiOpen=1,reason=1,remaining=60)` + `OpenGui(form=2 Register,reason=0)`；
  AuthSubmit REGISTER（RSA-2048 OAEP-SHA-256 + AES-128-GCM，密文 348B）→
  `AuthResult(action=2, code=0 OK, remainingAttempts=255, authMethod=1)` + 一行绿色
  `Registration successful. You are now logged in.`；此后移动不再被拉回。
- **错误密码/次数/轮换**：错误密码 AuthSubmit → `AuthResult(action=1, code=1 ERR_INVALID_PASSWORD,
  remainingAttempts=2, retryAfterMs=296..501)`，随后 **新 Challenge（nonce 不同，remainingAttempts=2）**；
  正确密码 → `OK action=1 authMethod=1 remainingAttempts=255` + 绿色 `Login successful. Welcome back!`。
  `/changepassword` 后旧密码被拒（`code=1`, `remaining=2`）、新密码 `OK`。
- **`/logout` 语义**：GUI 模式 → 无聊天行，直接收到新 Challenge + `ModeState(GUI,1,reason=5 REAUTH)` +
  `OpenGui(form=1)`；CHAT 模式 → 恰好一条 `[UniLogin] Logged out. [Window login]`，保持 `mode=2`，
  title 重启；`/login gui` → `ModeState(GUI,1)` + `OpenGui(form=1)` 后 AuthSubmit 登录成功。
- **ModeSwitch/CHAT 提醒**：GUI 锁定态发 `ModeSwitch(2)` → `ModeState(2,0)` +
  `[UniLogin] Please log in: /login <password>. [Window login]` + TITLE `[ Login ]` +
  SUBTITLE `/login <password> · 59s/58s/57s`（每秒刷新）；CHAT `/login <password>` 成功 →
  绿色确认 + `title action=4 CLEAR`；CHAT `/logout` 后 title 重新出现。
- **纯原版（无 ClientHello）聊天路径**：2s 宽限后单条 `[UniLogin] Not registered. Use /register
  <password> <confirm>`；默认 title 显示 `[ Register ]` + 副标题 `58s/57s/56s`；`/register` →
  绿色成功 + CLEAR；`/changepassword` → 成功；`/logout` → 恰好一条
  `[UniLogin] Logged out. /login <password> or /login gui`；重锁后 title `[ Login ]` 重启；
  `/login` 错密 → `Incorrect password.`；正确 → `Login successful. Welcome back!` + CLEAR。
- **未登录保护（真实网络路径）**：锁定态发送 serverbound `position` 移动 +3 格 → 收到服务器
  `position` 校正回锚点（`anchor=(982.5,-834.5)`，correction 相同坐标）；锁定态 `block_dig` 挖
  `(982,3,-835)` → 被丢弃且收到 `block_change` 回发该位置（`type=32`）；锁定态 `tab_complete` →
  0 个响应（丢弃）；认证后再次移动 → 无拉回包（解锁）。

**服务端日志核对**：`server-stdout.log` 中 `[UniLogin]` ERROR/Exception = **0**；`crash-reports/`
为空；仅有 4 次 FML Netty `NetworkDispatcher exception: java.io.IOException: An existing
connection was forcibly closed by the remote host`（raw 客户端 `end()` 强关 TCP 的正常断连噪声，
8 条 `forcibly closed / lost connection` 行对应脚本关闭连接）。密码 grep（`RawE2e!23456`、
`RawE2e#78901`、`WrongRaw!9876`）在 `server-stdout.log`、`logs/latest.log`、`logs/debug.log`、
`logs/unilogin-audit.log` = **0 命中**；audit 记录 `RVN5/RGN5` 的 `REGISTER`、
`PASSWORD_CHANGE`、`LOGOUT`、`LOGIN_FAILURE/SUCCESS` 等且无密码/哈希/盐。停服仍为
`WAL checkpoint complete` → `runtime stopped`。

### 3.2 Raw E2E 发现并修复的崩溃（重要）

第一次 raw E2E（`raw1212-full`，非 peaceful、有僵尸）期间服务端在 09:53:33 崩溃
（`crash-reports/crash-2026-12-24_09.53.33-server.txt`，已随修复移除）：

```
java.lang.UnsupportedOperationException: Attempted to call Event#setCanceled() on a non-cancelable event of type:
  net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent
	at io.github.codfish789.unilogin.server.ForgeEvents.onTarget(ForgeEvents.java:92)
```

根因：Forge 1.12.2 中 `LivingSetAttackTargetEvent` 与 `PlayerSleepInBedEvent` **没有 `@Cancelable`**，
调用 `setCanceled(true)` 会被事件总线抛 `UnsupportedOperationException` 并让服务端 tick 崩溃
（僵尸一锁定目标即触发；锁定玩家上床同样会崩）。修复（commit 见 §1 提交历史）：

- `ForgeEvents` 新增 `cancel(Event)`：仅在 `e.isCancelable()` 时调用 `setCanceled(true)`（对
  `RightClickEmpty`/`LeftClickEmpty` 等非取消子类也不会再崩）；
- 移除不可取消的 `LivingSetAttackTargetEvent` 监听（mob 可能仍注视锁定玩家，但
  `LivingAttackEvent`/`LivingHurtEvent` 已取消其伤害；不再崩溃）；
- `PlayerSleepInBedEvent` 改为 `setResult(EntityPlayer.SleepResult.NOT_POSSIBLE_NOW)`（1.12.2 的
  受支持阻止方式；该枚举无 `DENY`）。

修复后 `clean build` 63 tests 通过，最终 Jar `8f13773c…` 的 `raw1212-full5` 56 步全过、无崩溃、
无 UniLogin 异常。**复测限制**：修复后的完整 E2E 在 `difficulty=0` 下运行，僵尸目标/上床路径
未在修复后再用真实怪物/床复测；代码层已消除所有对非 `@Cancelable` 事件的 `setCanceled` 调用
（静态 grep `setCanceled` 仅存在于 `cancel()` 的 `isCancelable()` 分支内）。

## 4. 协议 / 加密 / 安全基线（自动化证据）

- `ProtocolVectorsTest`（7 tests）：读取 `docs/contracts/protocol-vectors.json`，验证 16 个正向
  向量的 `wireHex` 与本实现 `Frames.toWire(...)` 逐字节一致、负向向量被拒绝、RSA-2048
  OAEP-SHA-256（MGF1-SHA-256 显式参数）+ AES-128-GCM 固定 key/IV/nonce 的完整轮转、AAD、
  nonce 重放/过期/请求 id 不匹配等。全部通过。
- `BCryptSha256Test`（9）：`$unilogin$bcrypt-sha256$12$…` 75+ 约束/KAT/验证/自动升级入口。
- `PasswordPolicyTest`（12）：白名单、长度 6–64（上限可配至 128）、禁止静默 trim、危险字符拒绝。
- `StorageTest`（15）：SCHEMA v1 幂等迁移、SQLite WAL、`BEGIN IMMEDIATE`、只读池、封禁/会话/
  迁移语义、Fail-Closed、H2 后端。
- `ApiTest`（4）：公共 API/事件、取消、异常隔离、禁止泄密字段。
- 1.12.2 传输实现（`NetworkChannel`）：raw `FMLEventChannel` + `FMLProxyPacket(new PacketBuffer(
  Unpooled.wrappedBuffer(wire)), "unilogin:auth")`；线上字节即 `wire`（无 SimpleNetworkWrapper
  class 映射），与向量文件同一 `Frames.toWire` 输出。**真实 1.12.2 服务端网络路径 E2E 已通过**
  （§3.1：56/56 + 三种提醒模式；客户端实际收到 `unilogin:auth` 帧并完成注册/登录/改密/登出/
  模式切换/保护/标题提醒）。未单独执行的是 FML|HS 握手本身与真实 Forge 客户端 GUI 渲染（§7）。

## 5. UX 标准实现与验证边界

已实现（代码 + `UxPolicyTest`/`I18nAndConfigTest` 纯 Java 证据；服务端提醒/单行 logout/绿色
确认/标题 CLEAR/重锁重启已由 §3.1 raw E2E 在真实 1.12.2 网络路径逐项验证；1.12.2 GUI 画面
渲染仍未真客户端目视验收）：

- 配置新键与默认/归一/非法值回退（`ConfigManager` + `I18nAndConfigTest.uxStandardKeysValidateNormalizeAndReload`）。
- `UxPolicy`：提醒显示（title/chat/0）、Register 表单 guide、logout chat 类型、authDeadline
  `adoptOrClampDeadline`（首次/REAUTH 采用、轮换只收紧不放宽、封顶 3600s）、`remainingSeconds`
  ceil、`showAttempts`（Login + 真实次数，0xFF 隐藏）。6 个测试全过。
- 服务端：`beginChatReminders`/`tickChatReminders`/`sendPersistentTitleStart`/
  `sendTitleSubtitleRefresh`/`clearTitle`（`SPacketTitle` TIMES/TITLE/SUBTITLE/CLEAR）；
  短 guide；单行 logout（GUI 无聊天行、CHAT 模式 `Logged out.` + `[Window login]`、纯原版一行 +
  `/login` 用法）；成功绿色确认；`/logout` 后 CHAT 模式保持聊天并重启提醒、GUI 模式直接重开；
  reload 生效（`refreshReminderMode`）。
- 客户端：`GuiUniLogin` 新布局（表单名标题、独立眼睛按钮、Time left/Attempts left、自适应
  854×480、Esc 不可关、密码清空）；`ClientRuntime` 用 `UxPolicy` 计算真实 deadline 与次数、
  处理 Challenge 轮换/OpenGui 收紧；1.12.2 `.lang` 10 语种与 JSON 10 语种已同步新文案
  （`unilogin.reminder.*` 等 4 个新键，166 键）。
- 保护：见 §6；`isolationMode=lockdown` 默认行为；`void` 未实现（§7）。

**raw E2E 已验证（§3.1）**：title TITLE/SUBTITLE/TIMES/CLEAR、每秒倒计时（58→57→56…）、
`display=chat` 周期行、`interval=0` 仅首条、Register 表单短 guide、GUI/CHAT 两种 `/logout`
单行/无行语义、绿色成功确认、错误密码真实 `remainingAttempts`（3→2）、Challenge 轮换新 nonce、
`/changepassword`、`/login gui` 重开（ModeState+OpenGui）、移动拉回、`block_dig` 丢弃 +
`block_change` resync、Tab 补全丢弃、认证后移动不再被拉回。
**仍未实测**：真实 Forge 1.12.2 客户端 GUI 渲染（AuthMe 布局、眼睛图标绘制、427×240 坐标、
超长文案裁剪、内联错误红字、Attempts 行是否只出现在 Login 且 0xFF 隐藏）、真实客户端的
点击/眼睛/输入交互、物品栏 ghost resync（`set_slot`）与容器/伤害/掉落/上床等事件的实际客户端
表现；这些只经过编译、纯 Java 策略测试、raw 协议验证与代码审查，不能宣称真实客户端通过。

## 6. 保护/安全实现核对（代码 + 测试）

- `InboundGuard`（1.12.2 `CPacket*`）：锁定期间丢弃 `CPacketUseEntity`、`CPacketPlayerDigging`、
  `CPacketPlayerTryUseItemOnBlock`、`CPacketPlayerTryUseItem`、`CPacketHeldItemChange`、
  `CPacketAnimation`、`CPacketEntityAction`、`CPacketInput`、`CPacketClickWindow`、
  `CPacketConfirmTransaction`、`CPacketCreativeInventoryAction`、`CPacketEnchantItem`、
  `CPacketUpdateSign`、`CPacketPlayerAbilities`、`CPacketCloseWindow`、`CPacketPlaceRecipe`、
  `CPacketSpectate`、`CPacketTabComplete`；聊天/命令（`CPacketChatMessage`）对锁定与已认证玩家
  都先经 `onInboundChat`（own-root 命令被截获，不进入原版日志）；`CPacketClientSettings` 立即
  刷新 locale。
- Ghost resync：丢弃 dig/use 后主线程 `resyncBlockAndNeighbors`（目标 + 六邻 `SPacketBlockChange`）
  与 `resyncInventory`（`SPacketSetSlot` 全槽位）。
- `ForgeEvents`：1.12.2 事件名/取值器重写（见 README 列表）；**所有取消都经 `cancel(Event)` 的
  `isCancelable()` 守卫**；`LivingSetAttackTargetEvent`（不可取消）监听已移除（伤害仍由
  `LivingAttackEvent`/`LivingHurtEvent` 取消）；`PlayerSleepInBedEvent` 用
  `setResult(EntityPlayer.SleepResult.NOT_POSSIBLE_NOW)` 阻止锁定时睡觉；`ServerChatEvent`/
  `CommandEvent` 在 guard 缺失时兜底。
- `enforceProtection`：锚点拉回（`connection.setPlayerLocation`）/跨维度 `changeDimension`、
  清 motion/fallDistance/onGround/火/hurtTime/deathTime、回血、饥饿 `addStats(20,1)`、氧气
  `setAir(300)`、`resetActiveHand`、关闭非默认容器。
- Fail-Closed：存储错误/队列饱和/启动校验失败拒绝未认证玩家（`StorageTest`/`AuthSessionPrecheckTest`
  覆盖）；`AuthSessionPrecheckTest` 覆盖入服异步 precheck 窗口不被误踢（防 1.7.10 P0 同类问题）。
- **raw E2E 已实测（§3.1）**：锁定移动拉回、`block_dig` 丢弃并 `block_change` resync、
  `tab_complete` 丢弃、认证后移动不拉回。**未实测**：`set_slot` 物品栏 resync、攻击/实体交互/
  容器/伤害/掉落/上床/传送事件在真实客户端中的表现，及"客户端本地预测不产生 ghost"的视觉验收。

## 7. 未验证项 / 已知限制 / 偏离（不虚报）

1. **真实 Forge 1.12.2 客户端（GUI 画面/交互）E2E 未执行**：未启动真实 Forge 1.12.2 客户端连接
   本服目视/截图验证 AuthMe 风格 GUI（标题、眼睛按钮绘制、427×240 布局、内联错误、Attempts 行）、
   真实点击/输入、物品栏 ghost resync/伤害/容器/上床等客户端表现。本分支无真实客户端截图/日志
   证据 → 这些 GUI/客户端项标 UNVERIFIED；服务端网络协议、提醒、保护已有 §3.1 raw E2E 证据。
2. **FML|HS 握手本身与 modded 客户端封套未单独实测**：§3.1 的 raw 客户端以真实 1.12.2 protocol
   340 连接，但 Handshake 不带 FML marker（Forge 因 `acceptableRemoteVersions="*"` 走 vanilla
   兼容路径），然后经真实 `unilogin:auth` 自定义载荷通道完成全流程（含 raw 客户端主动发
   `ClientHello`/`ModeSwitch`/`AuthSubmit`）。因此 **FML|HS 的 ServerHello/ModList/Registry 握手、
   带 FML marker 的 Forge 客户端、以及 Forge 客户端 `ClientCustomPacketEvent` 收包分支未实机
   验证**；`NetworkChannel` 的 FMLProxyPacket 发送路径在服务端已实际发送并被真实 1.12.2 客户端
   传输栈接收（raw 客户端看到全部 S2C 帧），但 FML 客户端侧的拦截/分发未测。vanilla 兼容
   raw 路径已证明线上帧与保护/提醒在真实网络路径生效。
3. **`protocol.isolationMode=void` 未实现**：无自定义空维度/传送/恢复/崩溃兜底；配置显式拒绝
   （WARN + `invalidKeys`）并回退 `lockdown`（已实测，见 §3）。`lockdown` 已实现（未真客户端验收）。
4. **`protection.inventoryBackup` / `protection.safeSpawn` / `protection.blindness` 未实现**：
   开启会被明确拒绝并回退 false（`I18nAndConfigTest.unsupportedProtectionTogglesAreRejectedNotSilentlyIgnored`
   通过）；`pending_restore` 运行时未接入（表/DDL 存在）。
5. **`proxy.mode` 非 `NONE` 未实现**：保守回退 `NONE` 并禁用 IP 维度（fail-closed，与 1.7.10 同策略）。
6. **TrueUUID**：仅反射软集成（`cn.alini.trueuuid.api.TrueuuidApi`），未与真实 TrueUUID 1.12.2
   模组联测；`trustNonOfflineUuidAsPremium` 默认 false，`UNKNOWN` 默认需密码。
7. **非 SQLite JDBC 后端**：H2 由 `StorageTest` 覆盖；MySQL/MariaDB/PostgreSQL 仅代码/DDL/驱动
   打包，未连真实数据库实例验证。SQLite 已在真实 2860 服务端实测（§3）。
8. **多玩家/并发/封禁/会话实机路径**：raw E2E 已实测错误密码计数 3→2、Challenge 轮换、绿色确认、
   单行 logout、`/changepassword` 旧密失效等；但封禁触发/解封、IP 会话免密、单 IP 注册限制拒绝、
   防顶号、并发多玩家仅由单元测试（`StorageTest`、`AuthSessionPrecheckTest`）与代码审查覆盖，
   未在 1.12.2 实机用 raw 玩家触发。
9. **GUI 文案 10 语种**：`.lang` 与 `i18n` JSON 从 1.20.1-Fabric 新标准词典同步（166 键），
   `I18nAndConfigTest` 校验 10 语种键一致与关键翻译；未逐语种真客户端目视检查。
10. **1.12.2 `authTimeoutSeconds` 默认 60**（RUNTIME 通用默认）；1.7.10-Forge 仍为 120。
11. 1.12.2 客户端 `.lang` 文件由 Fabric JSON 生成并改小写文件名（1.12.2 要求）；未使用
    `assets/unilogin/lang/en_US.lang` 大小写旧名。

## 8. 复现步骤（scratch 路径）

```powershell
# 1) build + 63 tests + single jar
cd D:\Project\UniLogin-worktrees\1.12.2-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build

# 2) dedicated server (existing install used for evidence)
cd D:\Project\UniLogin-scratch\impl-1212-forge\server-1.12.2
# copy build/libs/UniLogin-1.0.0-1.12.2-Forge.jar to mods\
java -Xms512M -Xmx1536M -Dfile.encoding=UTF-8 -jar forge-1.12.2-14.23.5.2860.jar nogui
# RCON 25813 password unilogin-smoke-rcon (throw-away local test only)

# 3) raw 1.12.2 protocol E2E (needs minecraft-protocol 1.68.0 in NODE_PATH)
cd D:\Project\UniLogin-scratch\impl-1212-forge\raw-e2e
$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
# full: vanilla chat path + ClientHello/GUI/AuthSubmit + ModeSwitch + protection
node unilogin-1212-e2e.js --scenario=full --label raw1212-full5 --suffix=N5 --port=25812
# reminder modes: server config protocol.chatReminderDisplay/Interval via RCON `unilogin reload`
node unilogin-1212-e2e.js --scenario=reminder --expect=title --label raw1212-rem-title --suffix=M5 --port=25812
node unilogin-1212-e2e.js --scenario=reminder --expect=chat  --label raw1212-rem-chat  --suffix=M6 --port=25812
node unilogin-1212-e2e.js --scenario=reminder --expect=off   --label raw1212-rem-off   --suffix=M7 --port=25812

# 4) evidence files
scratch\impl-1212-forge\build3.log                  # final build + 63 tests (jar 8f13773c…)
scratch\impl-1212-forge\raw-e2e\run-full5.log       # 56/56 PASS raw E2E (also run-rem-*.log)
scratch\impl-1212-forge\results\raw1212-full5-2026-12-24T02-03-48-292Z.json
scratch\impl-1212-forge\results\raw1212-rem-{title,chat,off}-*.json
scratch\impl-1212-forge\raw-e2e\unilogin-1212-e2e.js # raw E2E harness (scratch only; no test secrets committed)
scratch\impl-1212-forge\install-server.log          # Forge 2860 installServer
scratch\impl-1212-forge\server-1.12.2\server-stdout.log
scratch\impl-1212-forge\server-1.12.2\logs\unilogin-audit.log
scratch\impl-1212-forge\query_db.py                 # SQLite read-only inspection
scratch\impl-1212-forge\Rcon.cs                     # throw-away RCON client
scratch\impl-1212-forge\probe-fg3-build.log         # toolchain probe (FG 3.0.197 + 2860)
```

测试账号/密码（`SmokeUser`、`Raw*` 系列）与 RCON 口令均为一次性本地 scratch 数据，不写入
仓库；raw 脚本日志对密码命令做脱敏（`/login ***` 等），密码 grep 0 命中；服务已停止、端口已释放。

## 9. task-112 1.12.2-Forge retrofit（2026-12-26；最终 Jar `39f9ab3b…`）

### 9.1 最终 clean build 与产物

- `gradlew.bat clean build` → `BUILD SUCCESSFUL in 2m 0s`；`build/test-results/test` 共
  **9 个测试类 / 67 tests / 0 failures / 0 errors**（`UxPolicyTest` 8、`ReminderCopyTest` 2 为本轮新增）。
  证据：`scratch\impl-1212-forge\r4-clean-build.log`。
- 本轮（2026-12-26 环境恢复后）Node 子进程写 scratch `results\*.json` 被本机 EPERM 拒绝
  （raw 日志末尾 `result json write skipped: EPERM`），因此 **`r5-*.log` 是完整 PASS/FAIL 步骤
  的权威记录**（每行含 step 名与 detail，`=== RESULT ... PASS steps=N failed=0`）；不虚报 JSON 产物。
- 唯一产物 `build/libs/UniLogin-1.0.0-1.12.2-Forge.jar`：**27,633,809 bytes**，
  SHA-256 **`39f9ab3b9c2208c39eb91d437041fe0cacdf3dec723eaf3310dceabb474b57ed`**；
  字节码 Java 8（major 52），含 coremod manifest：`FMLCorePlugin` /
  `FMLCorePluginContainsFMLMod` / `ForceLoadAsMod`。
- 说明：相同源码的 `gradlew build` 归档因时间戳不同为 `698685b1…`；§9.2 的 **全部 14 个
  scenario 均在 clean-built `39f9ab3b…` Jar 上重跑**，其后源码未再改动。工作区测试配置仅
  `maxAccountsPerIp` 临时放大到 60（默认仍 3），已被 `unilogin reload` 验证并恢复。

### 9.2 最终 raw 有状态 E2E（**174/174 PASS，0 FAIL**；14 次运行，均为 `39f9ab3b…`）

| scenario（日志） | PASS | 覆盖 |
| --- | ---: | --- |
| `full`（`r5-full1.log`） | 61/61 | 无 hello 纯原版聊天路径 + ClientHello GUI/AuthSubmit/ModeSwitch/REAUTH/changepassword/保护；**actionbar**：首帧 `Time left: 58s · Attempts left: 3`、每秒 58→57→56、SUBTITLE 静态且无秒数、成功 CLEAR+空 actionbar、logout 重启 attempts=3、错密即时 3→2、`/login gui` CLEAR |
| `meta`（`r5-meta1.log`） | 27/27 | 有状态 Tab/Team/Scoreboard(sidebar)/BossBar/Header 隐藏→auth 恢复→**logout 主动清除**→login 再恢复（见 §9.3） |
| `mobs`（`r5-mobs1.log`） | 10/10 | NORMAL 难度僵尸+骷髅近锁定玩家：不崩/无伤害/无 AttackTarget；认证后 20→16；logout 清已有 target；login 后 20→17（§9.4） |
| `locale`（`r5-locale1.log`） | 9/9 | 迟到 `CPacketClientSettings` en→zh→en 三件套刷新；`剩余时间：58 秒 · 剩余次数：3`（zh 精确）；hello `locale=zh_cn` 后中文三件套刷新到达 |
| `fail3-hello`（`r5-fail3-hello1.log`） | 7/7 | CHAT 三错踢：attempts 3→2→1 即时刷新、倒计时 60→59→58 不回满、第 3 次 **KICK25 帧**（reason=25）+ KICK25 本地化 disconnect、CLEAR+空 actionbar 先于 disconnect |
| `fail3-vanilla`（`r5-fail3-vanilla1.log`） | 7/7 | 无 hello 同样三错踢/本地化 disconnect（“Too many failed password attempts. Connection closed.”）、CLEAR+空 actionbar 在 disconnect 前 |
| `dup-locked` / `dup-auth`（`r5-dup-*.log`） | 5+5 | 同名与大小写变体都在**登录阶段**（vanilla duplicate kick 前）被拒；旧 locked/auth 会话保持连接且可继续 register / logout；服务端日志 `refused duplicate login … existing session preserved` |
| `alias`（`r5-alias1.log`） | 10/10 | 启动时注册 `/l /reg /cp /ul`（RCON 非 unknown，`/ul` 返回帮助）；聊天 `/reg`→`/cp`→`/logout`→`/l` 全流程 |
| `negprotect`（`r5-neg1.log`） | 10/10 | spawn `(-1236.5,-1231.5)`；锁定拉回、`block_dig (-1237,3,-1232)` resync+RCON grass 未变；认证后挖掉→RCON air；断线重连仍 air |
| `timeout`（`r5-timeout1.log`） | 4/4 | 临时 `authTimeoutSeconds=12`：10→1s、本地化 “Login timed out (12s)…”；CLEAR+空 actionbar 先于 disconnect（随后恢复 60） |
| `reminder` title/chat/off（`r5-rem-*.log`） | 9+5+5 | title：TITLE+命令型 SUBTITLE+每秒 ACTIONBAR（attempts=3，无秒级 subtitle/chat 泄露）；chat：短行+无 title/actionbar；off：仅首条 guide |

### 9.3 Retrofit 行为证据摘要

- **actionbar 原生**：1.12.2 使用 `SPacketTitle(Type.ACTIONBAR)`（0x48 action=2）；格式来自 1.20.1-Fabric
  规范（en `Time left: Ns · Attempts left: N` / zh `剩余时间：N 秒 · 剩余次数：N`）。`subtitle` 仅命令；
  `UxPolicy.titleNeedsRestart` 处理 locale/attempts 变化即时重发（错密 3→2 不需等下一秒）。
  10 语种 167 keys（`i18n/*.json` 与标准一致），`ReminderCopyTest` 校验占位符/样式/无秒数在 subtitle。
- **迟到 locale**：`CPacketClientSettings` 在锁定态也放行并立即刷新 TITLE/SUBTITLE/ACTIONBAR 三件套，
  不重复 guide、不清 title、不重置倒计时；en↔zh 双向；hello 的 `locale=zh_cn` 后中文三件套刷新到达
  （`r5-locale1.log`: `[ 注册 ]` / `/register <密码> <确认密码>` / `剩余时间：58 秒 · 剩余次数：3`）。
- **默认 lockdown / 显式 void fail-safe**：scratch 配置默认 `isolationMode=lockdown`；临时改
  `void` + `unilogin reload` 得到
  `UniLogin config: protocol.isolationMode=void is not supported by the 1.12.2-Forge build; falling back to 'lockdown'`
  （单条专项 WARN + `invalid key(s)` 汇总；保持 lockdown），随后恢复 lockdown。
- **C2S fail-closed allowlist**：锁定态仅放行 `CPacketChatMessage`（先经 `onInboundChat`，非
  UniLogin 命令/普通聊天不进原版日志）、`CPacketCustomPayload`/`FMLProxyPacket` 且 channel 必须
  `unilogin:auth`、`CPacketKeepAlive`、`CPacketConfirmTeleport`、`CPacketClientSettings`、
  `CPacketPlayer` 移动族（tick 锚点拉回）；其余（spectate/dig/place/use/use-item/held/click/creative/
  confirm-transaction/chat-window/sign/recipe/resource-pack/vehicle/abilities/entity-action/tab-complete…）
  默认丢弃。Forge 的 `NetworkDispatcher` 会把 `unilogin:auth` payload 重发为 **`FMLProxyPacket`**
  （不是 `CPacketCustomPayload`），guard 已同时放行二者（修复 raw GUI hello 超时）。deny 的 dig/use
  触发目标+六邻 `SPacketBlockChange` 与全槽位 `SPacketSetSlot` resync（负坐标同样经 `BlockPos`）。
  原 `guardInstalled` UUID 集合只作 fallback，是否安装以**当前 channel pipeline** `unilogin_guard` 为准，
  同 UUID 重连不会误判（P0 幂等修复）；guard 在 `ServerConnectionFromClientEvent` 早于 JoinGame 安装。
- **outbound 元数据过滤（`OutboundGuard`，Netty outbound handler，JoinGame 前安装）**：
  锁定态丢弃 `SPacketChat`（仅放行本 mod 精确实例 bypass：guide/title 相关聊天、logout 行）、
  `SPacketTeams`、`SPacketScoreboardObjective`/`SPacketDisplayObjective`/`SPacketUpdateScore`、
  `SPacketUpdateBossInfo`（仍跟踪状态供恢复）、`SPacketPlayerListHeaderFooter`、`SPacketCombatEvent`、
  `SPacketTabComplete`；`SPacketPlayerListItem`（ADD/UPDATE/REMOVE）过滤为**仅自己**（含 self 则重建
  self-only，不含则丢弃）。锁定初始：`tab=["RMAT3"]`、teams/objectives/display/scores/boss=0、header
  空、guide 仅 1 条（A/B join 消息、RCON say/tellraw、死亡+combat_event、B rejoin 全 0 泄露）。
  **auth 恢复**：全量 PlayerList（含 B）、Team（成员恢复）、objective、sidebar display slot 1、
  score、BossBar（NoAI Wither 实测）re-ADD、空 header；认证后 RCON say / death / join 恢复正常。
  **logout 主动清除**：Team remove、score REMOVE、objective remove、19 个 display slot 清空
  （sidebar=1）、每个 tracked BossBar 发 REMOVE、对他人发 PlayerList REMOVE、header 空；
  stateful client model 归零（Tab 仅自己）；随后 `/login` 再次完整恢复（`r5-meta1` 27/27）。
  关键修正：restore/clear 的 bypass 包不参与 tracked 模型（否则 logout 的 REMOVE 会把下一轮恢复所需
  BossBar 状态删掉）。
- **1.12.2 runtime API 实查（避免 dev-jar-only 方法）**：`SPacketPlayerListItem` 与
  `SPacketUpdateBossInfo` 在真实 2860 服务端运行时**没有** `getEntries/getAction/getUniqueId/...`
  getter（仅 MCP dev jar 有）；读取改为反射私有字段（`players`/`action`/`profile`；bossbar
  `field_186911_a…`），`SPacketPlayerListHeaderFooter` 同样反射空 header/footer。修复前 raw 观测到
  `NoSuchMethodError` 泄露（Tab 出现他人 / boss=0），修复后 §9.2 全绿。
- **重复登录前置（Forge 1.12.2 无 Mixin）**：新增 coremod（`FMLCorePlugin`）ASM 在
  `NetHandlerLoginServer.tryAcceptPlayer` HEAD 注入；真实运行时 class 名为 obf `pc`、方法为 `b()V`
  （joined mapping），已匹配 `pc.b()V`/`func_147326_c`/`tryAcceptPlayer` 三形态；hook 读
  `loginGameProfile`（按类型反射）— 在 vanilla `createPlayerForUser` 之前检查同名（忽略大小写）/UUID
  的活跃 session/在线玩家 → 给**新连接**发本地化 `unilogin.kick.alreadyOnline` 并抛轻量
  `DuplicateLoginAbort`（`fillInStackTrace` 关闭）中止 `tryAcceptPlayer`；旧 session/connection 未动。
  被拒日志 `[Netty] refused duplicate login … preserved`；raw 覆盖 exact-name 与大小写变体、旧
  locked 可继续 register、旧 authenticated 可 logout；`dup` 日志 5/5+5/5。
- **别名**：`ServerProxy.serverStarting` 在 runtime/config 起来后注册 6 canonical + 4 aliases
  （`reg, ul, l, cp`）；聊天路径仍经 guard 的 `aliasToRoot`；RCON `/l`,`/reg`,`/cp` 返回
  “This command can only be used by a player.”（不是 unknown），`/ul` 返回帮助。raw alias 全流程 10/10。
- **chat `/login` 三错踢**（在旧代码路径复核后未缺）与 timeout 均“先清提醒再踢”：CLEAR + 空
  ACTIONBAR 索引在 disconnect 之前（raw 记录 index 顺序），hello 有 `KICK25` appFrame；无 hello
  也收到 KICK25 帧但断言以本地化 disconnect 为准；attempts 每次错密立即 3→2→1，剩余秒继续递减
  （不重置 authDeadline）。

### 9.4 `setCanceled` / 事件取消审计矩阵（lead 1.8.9-Forge P0 跨分支审计）

依据：Forge 14.23.5.2860 源码（`scratch\impl-1212-forge\forge-src`）**+** 服务端 `forge-…2860.jar`
  `javap -v` 的 `RuntimeVisibleAnnotations` 实查；Forge `EventSubscriptionTransformer` 只为带
  `@Cancelable` 的类注入 `isCancelable()->true`，`Event.setCanceled` 对非可取消事件抛
  `UnsupportedOperationException`。本分支所有 `setCanceled` 都经 `ForgeEvents.cancel(Event)`：
  先 `e.isCancelable()`，且再包 `try/catch UnsupportedOperationException` 防御；`ClientEvents` 仅
  取消 `GuiOpenEvent`（bytecode 确认 `@Cancelable`），**没有**对 `PlayerInteractEvent` 的客户端调用。

| 事件（监听位置） | 实查可取消？ | 处理 |
| --- | --- | --- |
| `PlayerInteractEvent.RightClickBlock` | 是（子类注解，bytecode 有 `Cancelable`） | `cancel(e)` + `setUseBlock/setUseItem=DENY` |
| `PlayerInteractEvent.RightClickItem` | 是 | `cancel(e)` |
| `PlayerInteractEvent.LeftClickBlock` | 是 | `cancel(e)` |
| `PlayerInteractEvent.RightClickEmpty` / `LeftClickEmpty` | **否**（子类无注解；基类也无） | `isCancelable()` 为 false → **不调用 setCanceled**（另有 catch 防御；且锁定态 C2S allowlist 先丢 `CPacketPlayerTryUseItem`，正常到不了 Forge） |
| `AttackEntityEvent` | 是 | `cancel(e)` |
| `LivingAttackEvent` | 是 | `cancel(e)`（锁定玩家受击或锁定玩家攻击源） |
| `LivingHurtEvent` | 是 | `setAmount(0)` + `cancel(e)` |
| `LivingFallEvent` | 是 | `setDistance(0)` + `cancel(e)` |
| `EnderTeleportEvent` | 是 | `cancel(e)` |
| `ItemTossEvent` | 是 | `cancel(e)` |
| `EntityItemPickupEvent` | 是 | `cancel(e)` |
| `PlayerDropsEvent` | 是 | `cancel(e)` |
| `ServerChatEvent` / `CommandEvent` | 是 | `cancel(e)`（guard 缺失 fallback） |
| `PlayerSleepInBedEvent` | **否** | **不调用 setCanceled**；`setResult(EntityPlayer.SleepResult.NOT_POSSIBLE_NOW)` |
| `LivingSetAttackTargetEvent` | **否**（源码/bytecode 均无 `@Cancelable`；Forge 在 `EntityLiving.setAttackTarget` 末尾 post） | **不调用 setCanceled**。`ForgeEvents.onSetAttackTarget` 调 `EntityLiving.setAttackTarget(null)`（嵌套事件 target=null 立即返回；外层赋值在其后完成→清空），并清 `getRevengeTarget()`；新 lock/join & `/logout` 时 `UniLoginRuntime.clearMobTargets` 扫 loadedEntity 清既有 target/revenge；认证后该 handler 直接放行 |
| `GuiOpenEvent`（客户端 `ClientEvents`） | 是（bytecode 确认） | `setCanceled(true)`（仅防 GUI 被弹窗替换；非 PlayerInteractEvent） |

**1.8.9 P0 同类模式在本分支不存在**：无 `onTarget` 监听；旧版 target 取消监听已在 commit `82ff1d5`
移除并改为上述清 target 方案；全局 grep `setCanceled` 仅剩 `ForgeEvents.cancel()`（受守卫）与
`ClientEvents` 的 `GuiOpenEvent`。

**真实 NORMAL 难度 raw 证据（`r5-mobs1.log` 10/10）**：
1. `difficulty 2`（NORMAL）+ `doMobSpawning false`（只控随机生成，不削弱测试怪）+ 锁定玩家旁
   summon zombie（+2格）与 skeleton（+4格）；5s 后 RCON `list` 正常、raw 未断线、`healthEvents=[]`
   （满血 20，无任何掉血），无 crash-report / 无 tick 异常。
2. 锁定态 `entitydata @e[type=zombie,c=1] {}` 返回的 NBT **无 `AttackTarget`**（新 target 被立刻清）。
3. 认证后 4s 内 `health=16`（`healthEvents=[16]`，僵尸/骷髅重新 target + 伤害正常）；`/logout` 后 350ms
   `entitydata` 仍无 `AttackTarget`（既有 target 被 `clearMobTargets` 清掉，服务端日志
   `cleared 2 mob target(s) of locked player RMOBV2`），随后 3.5s 无进一步掉血；
   `/login` 后 `hurt2=17`（再次正常被攻击）。
4. 上述全程无 `crash-reports`；服务端 tick 与 RCON 一直响应。

### 9.5 保持 UNVERIFIED（不虚报）

- 真实 Forge 1.12.2 客户端 GUI 渲染/点击、眼睛按钮、物品栏 ghost 视觉、`RightClickEmpty/LeftClickEmpty`
  的客户端/服务端真实触发（已按源码+bytecode审计并用 `isCancelable`+try/catch+C2S allowlist 三重防护，
  但 raw 无法生成该 Forge 事件；列为 UNVERIFIED）。
- `FML|HS` 握手（raw 走无 marker 的 vanilla 兼容连接后真实走 `unilogin:auth`）；真实 Forge modded
  客户端 `ClientCustomPacketEvent` 分支。coremod 已在真实 2860 服务端启动/拒绝路径验证。
- `isolationMode=void` 自定义空维度（本构建明确拒绝并 lockdown 回退，已测）；`protection.inventoryBackup`
  /`safeSpawn`/`blindness` 未实现；非 SQLite 后端未连真实 DB；TrueUUID 未实机联测。

## 10. task-141 P1 hotfix：同 JVM 重连状态 reset + safeAnchorY 锚点落地（2026-12-26；最终 Jar `748104b3…`）

### 10.1 缺陷与修复

sec-auditor 二轮静态确认的 P1：`ClientRuntime` 只在 tick 离场时以
`challenge != null || authenticated` 判断是否 reset。CHAT 三错踢的 `Frames.Kick` 清掉
`challenge`、把 `kickPending=true`（`authenticated=false`）；GUI Disconnect / 普通离场同样可能留下
`helloSent=true`/`kickPending=true`。于是同 JVM 重连后的首个 Challenge 被 `if (kickPending) return`
忽略，`if (!helloSent) sendHello()` 不再发送 ClientHello → 服务端 `s.hello=false` → `/login gui`
不可用、hello locale 失效、本地锁/GUI 失效，直到重启客户端。

修复（只改客户端文件，服务端行为未变）：

- `ClientEvents` 新增 `@SubscribeEvent onClientConnected(FMLNetworkEvent.ClientConnectedToServerEvent)`
  与 `onClientDisconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent)`，均调用
  `ClientRuntime.resetForNewSession()`（与 1.11.2 参考实现同构；ClientEvents 仍注册在
  `MinecraftForge.EVENT_BUS` + `FMLCommonHandler.bus()`）。
- `ClientRuntime.onClientTick()` 离场条件改为 `if (needsResetWhenLeavingWorld()) resetForNewSession();`。
  `needsResetWhenLeavingWorld()` 覆盖：`challenge/authDeadlineAt/helloSent/authenticated/kickPending/
  incompatible/mode/guiOpen/guiShown/form/pendingRequestId/pendingAction/retryUntil/guiOpenedAt/
  errorKey/errorPh/remainingAttempts/!holding`。
- `resetForNewSession()` 清 `helloSent=false`、`kickPending=false`、`challenge=null`、
  `authenticated=false`、`incompatible=false`、`mode=0`、`guiOpen=false`、`guiShown=false`、
  `form=FORM_LOGIN`、`pendingRequestId=0`、`pendingAction=0`、`retryUntil=0`、`errorKey=null`、
  `errorPh=empty`、`holding=true`、`guiOpenedAt=0`、`authDeadlineAt=0`、`remainingAttempts=0xFF`。
  **保留 `lastUiMode`**：它是 `client.json` 持久化的客户端偏好（非每连接状态），重连 ClientHello
  仍按偏好携带 GUI/CHAT；也保留 `lastLanguage`。
- GUI Disconnect 按钮：`disconnect()` 抽出 `beginLocalDisconnect()`（本地状态部分：holding/guiShown/
  kickPending/challenge/pendingRequestId/closeGui），随后照旧发 quit packet；FML disconnection 事件
  与 tick 离场路径负责 reset。same-connection `/logout` 走 `handleChallenge` 的 `wasAuthenticated`
  分支，不触碰 `helloSent`，因此不会重发 ClientHello。
- 测试缝（package-private，生产为 null）：`ClientRuntime.helloWireSink` 在测试中捕获
  `sendHello()` 的 wire bytes；`handleChallenge` 放宽为 package-private；`beginLocalDisconnect()`
  供单元测试走 GUI Disconnect 状态路径（不依赖 Minecraft 实例）。
- **追加 P1（sec-auditor：anchor 落地）**：`enforceProtection` 的首次锚点由 `s.anchorY = p.posY`
  改为 `s.anchorY = safeAnchorY(p)`。`safeAnchorY` 从当前 feet Y 向下最多 64 格扫描：要求下方为
  **full solid 非液体**块，且其上方两格（feet/head）均 `!isSolid() && !isLiquid()`（可通行）；命中则返回
  ground top = blockY+1。正常站在地面时返回原 feet Y（原地不变）；chunk 未加载或无安全列时回退
  当前 posY（不把玩家丢进虚空、不远传）。锚定后照旧每 tick 清 `motionX/Y/Z=0`、`fallDistance=0`、
  `onGround=true` 并 `setPlayerLocation(anchor)`。修复前：认证中玩家被击退/位于半空时 `/logout`，
  锚点取半空 Y，服务端每 tick 把玩家按在 `onGround=true/motion=0` 的半空，而客户端看到脚下是空气
  并持续发送 air 移动包 → vanilla floating check（80 个移动包且 0.55 扩张碰撞盒下方无方块）→
  “Flying is not enabled on this server” 踢出。1.12.2 复用 1.10.2/1.11.2 的 `safeAnchorY` 思路 +
  1.9.4 的两格净空规则。

### 10.2 单元测试（新增 `ClientRuntimeReconnectTest`，5 tests）

`gradlew test --tests io.github.codfish789.unilogin.client.ClientRuntimeReconnectTest` →
**5/5 PASSED**（`scratch\impl-1212-forge\r6-reconnect-test1.log`）：

1. `kickedChatThenLeaveResetsAndFirstChallengeResendsHello`：CHAT kick 后的 `helloSent=true,
   kickPending=true, challenge=null` 状态被 `needsResetWhenLeavingWorld` 捕获→reset→首个 Challenge
   恰好产出 1 个 `ClientHello`（`Frames.decodeWire` 解码验证，preferredUiMode 来自 lastUiMode）；
   同一 episode 的 Challenge 轮换不重发。
2. `fmlClientConnectedEventResetsWithoutWaitingForTick`：dirty 状态经
   `ClientEvents.onClientConnected(null)` 直接清空，随后首 Challenge 重发 hello。
3. `sameConnectionLogoutKeepsHelloAndDoesNotResendClientHello`：`authenticated=true, helloSent=true`
   的同一连接收到 `/logout` 的新 Challenge → `authenticated=false` 但 `helloSent` 仍 true、
   0 个 ClientHello；再轮换仍 0；只有真实离场 reset 后首 Challenge 才重发（1 个）。
4. `guiDisconnectThenReconnectResetsAndResendsHello`：`beginLocalDisconnect()`（GUI Disconnect 本地
   状态）→ `kickPending=true, challenge=null, helloSent` 保留 → `onClientDisconnected(null)` reset →
   `onClientConnected(null)` 幂等 reset → 首 Challenge 重发 1 个 hello（preferredUiMode=GUI）。
5. `resetClearsEveryPerConnectionFieldAndNeedsResetDetectsEach`：18 个 per-connection 字段逐一验证
   `needsResetWhenLeavingWorld()` 能检测、reset 后全清（含显式值断言），`lastUiMode` 不被清。

### 10.3 task-141 最终 clean build 与 raw 验证

- `gradlew clean build`（含 anchor 修复后的最终源码）→ `BUILD SUCCESSFUL in 40s`；
  **10 test classes / 72 tests / 0 failures / 0 errors**（原 67 + 新
  `ClientRuntimeReconnectTest` 5）；`r6-clean-build2.log`。此前仅含客户端 reset 的同源构建
  `0a44f975…` 也是 72 tests（`r6-clean-build.log`），其 raw 结果作为过程记录保留。
- 唯一产物 `UniLogin-1.0.0-1.12.2-Forge.jar`：**27,635,501 bytes**，SHA-256
  **`748104b3f33052df882441dbea9adb09de985b3b7d4082d35e8d4b90f09050db`**（取代 §9 的
  `39f9ab3b…` 与中间构建 `0a44f975…`；含 task-112 全部内容 + 客户端重连 reset + safeAnchorY）。
- **raw reconnect（最终 Jar，`r6-reconnect2.log`）13/13 PASS**（Java 8 真 2860 服；因 25822/25823 被
  别的任务占用，本服改 25832/25833；`maxAccountsPerIp` scratch 临时 30）：
  1. no-hello CHAT：注册→`/logout`→3 次错密（attempts 3→2→1）→ **KICK25 帧**
     (`reason=25`) + 本地化 disconnect（“Too many failed password attempts. Connection closed.”）；
  2. 同用户名重连并发送 **ClientHello `zh_cn`, preferred CHAT** → ModeState CHAT + 中文 guide
     `[UniLogin] 请登录：/login <密码>。[窗口登录]` + TITLE `[ 登录 ]` +
     ACTIONBAR `剩余时间：60 秒 · 剩余次数：3`（hello 被接受，`s.hello=true`，locale=zh）；无 error/kick；
  3. 同一 CHAT 会话发 `/login gui` → **ModeState GUI (guiOpen=1) + OpenGui(LOGIN, form=1,
     remaining=60)**，无 unavailable/error；
  4. 模拟 GUI Disconnect（GUI 打开时断开连接）→ 重连发 **ClientHello `zh_cn`, preferred GUI** →
     ModeState GUI + OpenGui(LOGIN) 再次到达；随后 ModeSwitch CHAT 仍见中文 guide/TITLE
     （hello locale zh 在第二次重连仍生效）；无 error。
- **raw anchor（最终 Jar，`r6-anchor1.log`）11/11 PASS**（同一 Java 8 2860 服，`difficulty 0`、
  scratch DB；spawn `(5.5,4,0.5)`，groundY=4）：
  1. 初始 grounding 锚点日志 `anchor ground scan posY=4.0 -> feet Y=4 at (5,0)`（standing 原地不变）；
  2. round 1：认证后用 RCON `tp RANX5 5.5 12 0.5` 把玩家置于半空（y=12；等价“受击击退中/半空”），
     随即 `/logout` → 服务端锚到 **y=4**（ground top，x/z 不变；日志
     `anchor ground scan posY=12.0 -> feet Y=4 at (5,0)`），raw 收到 position anchor=(5.5,4,0.5)；
  3. 随后 **13.5s** 按 50ms 间隔发 `position onGround=false` 空气移动包（220 个）→ **无 disconnect/
     无 floating kick**，RCON `list` 仍见玩家；`/login` 正常成功；
  4. round 2：再次 tp 半空 y=12 → `/logout` → 锚到 y=4（日志同上）→ 13.5s 空气包（221 个）→
     仍无 kick，`/login` 正常成功。
  说明：修复前同样的半空 `/logout` 会把 anchor 置于 y≈12，0.55 扩张碰撞盒下方是空气，
  vanilla floating check 会在 80 个 air 移动包后踢出；本轮 raw 以 air 包 + 真实 ground anchor
  等价验证。未用真实 1.12.2 客户端做僵尸真实击退物理（见 §10.4）。
- **既有 raw 回归（最终 Jar）**：`full` **61/61** (`r6-full2.log`)、`meta` **27/27**
  (`r6-meta2.log`)、`locale` **9/9** (`r6-locale3.log`)，无回归。最终 Jar 的 raw 合计
  **121/121 PASS**（reconnect 13 + anchor 11 + full 61 + meta 27 + locale 9）。
  注：`locale` 曾出现一次 harness 时序性 FAIL（hello 发送与预检默认 en 帧竞争，等了 en 帧）；
  已把 hello 子用例改为等待 zh 专属帧（不放松断言），重跑 9/9 PASS；默认 en 帧可能先于 hello 处理到达，
  随后立即刷新为 zh 三件套。

### 10.4 UNVERIFIED（task-141）

- 真实 Forge 1.12.2 客户端（含真实 MainMenu 点击、GUI Disconnect 按钮点击、同 JVM 内真实网络重连）
  未运行：本分支无 1.12.2 客户端自动化 harness。已用 `ClientRuntimeReconnectTest` 覆盖状态机与
  `ClientEvents` 两个 FML 钩子（直接调用 handler），并用 raw reconnect 等价验证服务端在重连
  `ClientHello` 后的 hello/locale/`/login gui`/ModeState/OpenGui 行为；真实客户端目视项保持
  UNVERIFIED。
- raw 客户端不加载 `ClientRuntime`，因此 raw 不能直接证明客户端 tick 重置；该部分由上述单测证明。
- anchor 的 raw 等价测试用 RCON `tp` 进入半空 + 手工 `onGround=false` 空气包，不是真实 1.12.2 客户端
  的僵尸击退物理/真实漂浮检测；真实客户端击退后 `/logout` 视觉与 13s 体验未实测（UNVERIFIED）。
  真实 vanilla floating check 只在 0.55 扩张碰撞盒下方无方块且移动包满足条件时计数；本测试通过
  `anchor=(5.5,4,0.5)` 与日志 `feet Y=4` 证明脚下有实心地面，并实测 220/221 个 air 包无 kick。
