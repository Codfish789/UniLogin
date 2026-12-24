# UniLogin 1.12.2-Forge — 验证记录（真实执行证据）

> 记录时间：2026-12-24（Asia/Shanghai）。本文件只记录实际执行过的命令与观察到的结果；
> 未执行/失败/不可行项在 §7 明确列出，不把“未测”写成“通过”。证据文件位于
> `D:\Project\UniLogin-scratch\impl-1212-forge\`（scratch，不入库）；分支提交与产物哈希见 §1。

## 1. 交付物与 HEAD

| 项 | 值 |
| --- | --- |
| 分支 | `1.12.2-Forge`（orphan；首个实现提交见 git log） |
| 交付 Jar | `build/libs/UniLogin-1.0.0-1.12.2-Forge.jar` |
| Jar 大小 | 27,614,803 bytes |
| Jar SHA-256 | `879ab47f7b298f6f10fd5c72c491828bcbfb71e9b379f30137598b3984e23c38` |
| 字节码 | class major **52**（Java 8） |
| `build/libs/` 文件数 | 1（仅上述 Jar；无 `-dev`/sources 等附带 jar） |
| 来源 | `./gradlew clean build`（无手工后处理） |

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

结果（最终一次，日志 `scratch/impl-1212-forge/build2.log`）：

```
> Task :clean ... :compileJava :processResources :classes :jar :downloadMcpConfig
> Task :extractSrg :createMcpToSrg :reobfJar :assemble :compileTestJava :testClasses
> Task :test :check :build
BUILD SUCCESSFUL in 32s
```

- 同一次 `clean build` 运行全部测试：**63 tests, 0 failures, 0 skipped**
  （`build/test-results/test/TEST-*.xml` 汇总）。
- 早前一次同配方构建（`build1.log`）：`BUILD SUCCESSFUL in 53s`，产物 27,614,719B；
  其后仅改动 `ConfigManager` 对 `isolationMode=void` 的显式回退与对应测试，最终产物为 §1 的
  27,614,803B / `879ab47f…`。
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
`online-mode=false`、端口 25812（RCON 25813）、`level-type=FLAT`、`mods/UniLogin-1.0.0-1.12.2-Forge.jar`
（最终 sha `879ab47f…`）。

启动命令：

```powershell
java -Xms512M -Xmx1536M -Dfile.encoding=UTF-8 -jar forge-1.12.2-14.23.5.2860.jar nogui
```

实际日志（`server-stdout.log`，两次运行：首次全新 DB + 最终 Jar 持久化/void 回退复跑）：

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
  class 映射），与向量文件同一 `Frames.toWire` 输出。**未在本轮做真实 FML 握手/客户端收包 E2E**
  （见 §7）。

## 5. UX 标准实现与验证边界

已实现（代码 + `UxPolicyTest`/`I18nAndConfigTest` 纯 Java 证据；1.12.2 专用渲染/网络层仅编译
与静态核对，未真客户端验收）：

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

**未实测**：GUI 实际渲染（眼睛图标绘制、427×240 坐标）、真实客户端收到 title 的常驻/每秒刷新
效果、错误密码内联错误/次数、logout 单行/绿色确认、ghost 方块/物品 resync、未登录 Tab 补全拦截、
`/login gui` 重开等；这些只经过编译、纯 Java 策略测试与代码审查，不能宣称实机通过。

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
- `ForgeEvents`：1.12.2 事件名/取值器重写（见 README 列表）；`ServerChatEvent`/`CommandEvent`
  在 guard 缺失时兜底；`PlayerSleepInBedEvent` 阻止锁定时睡觉。
- `enforceProtection`：锚点拉回（`connection.setPlayerLocation`）/跨维度 `changeDimension`、
  清 motion/fallDistance/onGround/火/hurtTime/deathTime、回血、饥饿 `addStats(20,1)`、氧气
  `setAir(300)`、`resetActiveHand`、关闭非默认容器。
- Fail-Closed：存储错误/队列饱和/启动校验失败拒绝未认证玩家（`StorageTest`/`AuthSessionPrecheckTest`
  覆盖）；`AuthSessionPrecheckTest` 覆盖入服异步 precheck 窗口不被误踢（防 1.7.10 P0 同类问题）。
- **未实测**：上述 1.12.2 运行时保护未在真实客户端/raw 客户端上做行为验收（§7）。

## 7. 未验证项 / 已知限制 / 偏离（不虚报）

1. **真实 1.12.2 客户端 E2E 未执行**：未启动真实 Forge 1.12.2 客户端连接本服验证 GUI、眼睛按钮、
   标题/副标题渲染、倒计时/次数、聊天命令、logout 单行、ghost 保护、Tab 补全、`/login gui`。
   本分支无真实客户端截图/日志证据 → 全部标 UNVERIFIED。
2. **Raw FML 握手 + 自定义 payload 收发的游戏内 E2E 未执行**：1.12.2 FML 需要完整 FML|HS/registry
   握手；本轮未构造该 raw 客户端。协议字节一致性由 `ProtocolVectorsTest` 对 `wireHex` 的逐字节
   断言保证；`NetworkChannel` 的 FML 封套仅静态/编译核对，实际收包路径（`ServerCustomPacketEvent`
   的 `payload()` readerIndex 处理）未实机验证。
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
8. **多玩家/并发/封禁/会话实机路径**：仅单元测试（`StorageTest`、`AuthSessionPrecheckTest`）
   与代码审查；未在 1.12.2 实机用真实/raw 玩家触发错误密码计数、封禁、IP 会话、防顶号。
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

# 3) evidence files
scratch\impl-1212-forge\build2.log                  # final clean build + tests
scratch\impl-1212-forge\install-server.log          # Forge 2860 installServer
scratch\impl-1212-forge\server-1.12.2\server-stdout.log
scratch\impl-1212-forge\server-1.12.2\logs\unilogin-audit.log
scratch\impl-1212-forge\query_db.py                 # SQLite read-only inspection
scratch\impl-1212-forge\Rcon.cs                     # throw-away RCON client
scratch\impl-1212-forge\probe-fg3-build.log         # toolchain probe (FG 3.0.197 + 2860)
```

测试账号/密码（`SmokeUser` / `SmokePass123!`）与 RCON 口令均为一次性本地 scratch 数据，不写入
仓库；服务已停止、端口已释放。
