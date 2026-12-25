# UniLogin — 1.7.10-Forge

UniLogin 是面向 Minecraft Java 版离线/混合验证服务器的登录鉴权 Mod。本分支为 **`1.7.10-Forge`**（孤立 orphan 分支），产出唯一 Universal Jar：

```text
build/libs/UniLogin-1.0.0-1.7.10-Forge.jar
```

同一个 Jar 安装到 1.7.10 Forge 专用服务端与可选客户端；不装客户端 Mod 的原版玩家可用聊天命令 `/register`、`/login` 完成认证。

## 版本声明

| 项 | 值 |
| --- | --- |
| 分支 | `1.7.10-Forge`（orphan，无共同历史） |
| 契约基线 | `main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/` 文件级副本 |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| Minecraft / 加载器 | 1.7.10 / Forge 10.13.4.1614 |
| 字节码 | Java 8（class major 52） |
| 许可证 | MITNC-1.0（根 `LICENSE` 原文；jar 内 `META-INF/LICENSE`） |

详见根 [CONTRACT.md](CONTRACT.md) 与 [docs/contracts/](docs/contracts/)。

## 构建

已验证配方（`scout-legacy` 实测 + 本分支实跑）：

- Gradle **9.5.0**（wrapper 入库，`gradle-wrapper.jar` 已提交；`gradle-wrapper.properties` 固定官方 SHA-256）；
- 运行 Gradle 的 JVM：**JDK 25**（本机 `C:\Program Files\Java\jdk-25.0.4.1`）；JDK 26 亦可；
- 编译/测试 JVM：**JDK 8** toolchain（`C:\Program Files\Java\jdk1.8.0_503`，在 `gradle.properties` 的 `org.gradle.java.installations.paths` 指定，禁止自动下载）；
- RFG `com.gtnewhorizons.retrofuturagradle:2.0.10`（GTNH Nexus），Forge `1.7.10-10.13.4.1614`，MCP `stable_12`；
- 本机依赖下载经本地代理 `127.0.0.1:7897`（`gradle.properties` 已写 `http(s).proxyHost/Port`；无代理环境可删除或改成本地可用代理）。

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.4.1'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
cd D:\Project\UniLogin-worktrees\1.7.10-Forge
.\gradlew.bat clean build
```

`clean build` 后 `build/libs/` 仅有一个文件：`UniLogin-1.0.0-1.7.10-Forge.jar`（未 reobf 的 `-dev` jar 位于 `build/devlibs/`）。构建时包含 77 个自动化测试（`./gradlew test` 可单独运行）。

### 打包说明

- 不引入 Shadow（Shadow 9.x 与 RFG 2.0.10/Gradle 9.5 的 Jar 类型不兼容，见 `D:\Project\UniLogin-scratch\scout-legacy\report.md`）。`jar` 任务用专用 `bundled` configuration 以 `zipTree` 合并：jBCrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、MySQL Connector/J 8.0.33、MariaDB Connector/J 3.3.3、PostgreSQL JDBC 42.7.3、SLF4J API 1.7.36；随后由 RFG 原生 `reobfJar` 重映射。
- 只有 `jar` 任务被改名（不全局改 `AbstractArchiveTask`，否则会破坏 RFG 内部的 `mclauncher` / recompiled MC jar）。
- **JDBC 驱动隔离**：驱动类由 `Storage` 从最终 jar 的 URL 以独立 `URLClassLoader`（parent 为 platform/ext loader）加载。原因：Forge 1.7.10 的 `LaunchClassLoader` 对 mod jar 中 `org.slf4j` 的类定义会抛 `NoClassDefFoundError`（已实测，见 VERIFICATION）；该方式同时避免驱动包与其他 Mod 冲突。H2/SQLite 已实测；MySQL/MariaDB/PostgreSQL 仅编译与代码路径，未连接真实服务器验证。
- 第三方许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 安装

1. 服务端：安装 Forge 1.7.10（10.13.4.1614）专用服务端，把 `UniLogin-1.0.0-1.7.10-Forge.jar` 放入服务端根目录 `mods/`。首次启动生成 `config/unilogin/config.json`、`config/unilogin/lang/`（可选覆写）与 `config/unilogin/unilogin.db`。默认 `protocol.authTimeoutSeconds=120`（GTNH 慢加载）。
2. 客户端（可选）：把同一个 jar 放入客户端 `mods/`。服务端为原版/无 Mod 玩家自动降级聊天命令模式；服务端检测到兼容 ClientHello 后按 UI 模式发送 Chat 指引或 OpenGui。
3. 离线服请保持 `online-mode=false`；`online-mode=true` 时本 Mod 默认整体休眠（`auth.enableInOnlineMode=false`）。单人世界永不拦截。

## 使用速览

| 命令 | 说明 |
| --- | --- |
| `/register <password> <confirm>` | 注册（默认自动登录） |
| `/login <password>`、`/login gui` | 登录 / 切回 GUI（已注册且兼容客户端） |
| `/logout`、`/changepassword <old> <new>`、`/unregister <password>` | 登出、改密、注销（`unregister` 默认关闭，需 `commands.unregister.enabled=true`） |
| `/unilogin gui` | 未认证玩家请求重开 GUI |
| `/unilogin register <player> <password>` 等 | OP4 / 控制台管理员：register、unregister、changepassword、forcelogin、unban、info、binduuid、migrate、reload、purge（`purge <days>` 后 60s 内 `purge <days> confirm`） |

默认别名：`/l`、`/reg`、`/cp`、`/ul`（均可在 `commands.aliases.*` 关闭或改名）。密码规则：6–64 位（上限可配至 128），仅允许 `A-Z a-z 0-9 _ . - ! @ # % ^ & * + = ?`（75 字符）；不做 trim；登录只验哈希，不套用当前密码策略。

协议：通道 `unilogin:auth`（13B），线上 `wire = [u8 messageType] || appFrame`，appFrame = `"ULGN" || u16 1 || u8 type || fields`；RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM；一次性 nonce。同 MC 版本其他加载器共用同一协议；1.7.10 只承诺本分支 Forge。

## 安全说明

- 密码哈希仅服务端（`$unilogin$bcrypt-sha256$12$...`，每账号随机盐，预哈希 `Base64(SHA-256(UTF-8(password)))`）；日志/审计/聊天/API/事件不含密码、哈希、盐、密钥或 nonce。
- 未认证玩家：不允许移动（tick 锚点拉回）、不允许交互/攻击/丢弃/拾取/使用物品/背包与容器操作（Netty guard 丢弃入站包 + 事件兜底 + tick 关闭非默认容器）、伤害/饥饿/氧气/实体目标保护、聊天与非白名单命令拦截、漏打 `/` 提示、名字/大小写防顶号、超时 120s 与单连接 3 次失败踢出；账号/IP 失败窗口与临时封禁（账号默认开，IP 默认关）；IP 会话默认关；IP 维度仅对可确认的非回环直连 IP 生效。
- 严格 Fail-Closed：数据库不可用/损坏/schema 过新/被锁/查询异常时拒绝对未认证玩家的认证；启动日志 ERROR 并后台退避重连（1s 起、×2、上限 60s）。
- 存储并发：SQLite 单写线程（`BEGIN IMMEDIATE`）+ 1–4 个只读连接池（`PRAGMA query_only=ON`、`busy_timeout`、WAL 读）与有界读执行器；所有公开读查询走只读池，停服先排空/关闭只读池再排空写队列、`wal_checkpoint(TRUNCATE)`、关写连接。
- 本构建**不支持** `protection.inventoryBackup.enabled`、`protection.safeSpawn.enabled`、`protection.blindness.enabled`：开启会在启动/重载校验中被明确拒绝（记 ERROR、回退 false、列入 invalidKeys），不会被静默忽略；`proxy.mode` 非 `NONE` 时按契约回退 NONE 语义并禁用全部 IP 维度功能（ERROR）。SQLite 写事务使用 `BEGIN IMMEDIATE`（`transaction_mode=IMMEDIATE`）。
- 审计：独立 JSONL `logs/unilogin-audit.log`（异步单线程、flush、DAILY/SIZE/NONE 轮转、保留份数）。Netty 入站层先于原版处理聊天命令，故 `/login` 等密码命令不会进入原版 `issued server command:` 日志；登录命令不转发聊天。边界见 VERIFICATION。

## 统一 UX 标准（2026-12-24 增补）

依据 `main` 的 `docs/UX_STANDARD.md`（副本 [docs/UX_STANDARD.md](docs/UX_STANDARD.md)；Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 主契约不变）：

- **配置**：`protocol.chatReminderIntervalSeconds`（默认 **10**；0 关闭周期提醒）、`protocol.chatReminderDisplay`（默认 **`title`**，可选 `chat`；trim/大小写不敏感，非法回退并报 invalid key）、`protocol.isolationMode`（默认 **`lockdown`**，可选 `void`，见下）。
- **GUI**：标题仅 `Register` / `Login`（无 UniLogin 品牌、无 first-time 副标题）；每个密码框右侧独立 20×20 眼睛图标按钮（代码绘制、悬停 tooltip、分别切换明文/掩码）；`Time left` 与（仅 Login）`Attempts left` 移到输入框下方、主按钮上方；倒计时来自服务端真实 `authDeadline` 剩余秒（Challenge 轮换不回满）；Attempts 来自服务端真实 `remainingAttempts`（错密 3→2→1，本地校验不扣）；紧凑布局兼容 854×480（逻辑 427×240）；内联错误可换行；Esc 仍忽略；保留防弹窗守卫与 tick 重开。
- **成功确认**：GUI 注册/登录成功同样向该玩家发**一行绿色确认**（与聊天命令同一 key/文案：`Login successful. Welcome back!`、`Registration successful. You are now logged in.`，首次设密为 `Password bound...`）；仅真实成功发送，错误/踢出/REAUTH/静默 logout 不误发。
- **聊天/提醒（2026-12-25 新口径）**：短文案；Register 表单只有 `/register` 指引（不提示 `/login`）；`/logout` GUI 模式静默重开 Login GUI、CHAT 模式仅一条 `Logged out. [Window login]`（可点击 `/login gui`）；默认 `title` 模式下 **1.7.10 无原生 Title/Actionbar 包 → 客户端 HUD 覆盖层**（`client/ClientHudOverlay`，`RenderGameOverlayEvent.Post(ALL)`）+ 纯策略 `client/ReminderText`：常驻彩色 `[ Register ]`/`[ Login ]` 大标题（金色括号 + 逐字 teal→cyan→indigo→violet 渐变加粗）；**副标题只显示命令**（`/register <password> <confirm>` / `/login <password>`，10 语种去秒数）；**原生 actionbar 参考位（`scaledHeight-59`：427×240→181，不压聊天末行、仍在快捷栏上方）绘制 actionbar `Time left: Ns · Attempts left: N`**（本地化 `unilogin.reminder.actionbar`；标签灰、数字金粗；每秒递减；Attempts 为服务端真实 `remainingAttempts` 3→2→1；chat `/login` 错密亦轮换 Challenge 同步；清空/重显随认证/GUI/切 chat/interval=0/踢出/断开/`/logout` 重锁；`GuiDisconnected`/断开/FML 断线事件即时清内部 HUD/lock 态，新连接 reset 旧 kickPending）；服务端复用既有 `OpenGui(form, remaining)` 在 CHAT 模式作 form 提示（线缆格式未变、本客户端在 CHAT 不打开 GUI）。迟到 C15/语言切换：客户端 HUD 每帧按本地 `.lang` 重取词，服务端 `onClientLocale` 更新 locale、重置提醒周期并在主线程重发 form hint。`chat` 模式每 10s 单行聊天提醒、无 HUD；`interval=0` 仅初始 guide；**无客户端/不兼容客户端（无 Mod）在 `title` 模式下回退 10s 单行聊天提醒，无法显示 actionbar/title（1.7.10 版本能力限制，如实标注）**。
- **未认证保护**：客户端 `UniLoginPlayerController` 在收到 Challenge 至认证成功期间本地封锁挖/放/使用/攻击/实体交互/窗口点击等预测与发包；服务端 `InboundGuard` 丢弃并拦截全部操作，对被丢弃的 C07/C08 回发真实 `S23PacketBlockChange`（`resyncBlock`）消除 ghost 方块/坑；认证后自动解锁，免验证/自动登录无 Challenge 不误锁；既有 anchor/health/motion/事件/命令白名单保护保留。
- **隔离**：默认 `lockdown`（当前行为，完全保留）。1.7.10 无数据包/自定义维度机制 → **不实现 void，也不在 Java 注册维度/不用原版维度等效**；显式 `isolationMode=void` 配置被接受但启动时**单条 WARN** 并 fail-safe 运行 lockdown，`void` 全部验收项 **UNVERIFIED**（1.7.10 为文档化例外，不冒充默认 void；详见 `docs/VERIFICATION.md` §12.4）。
- **残留修复（task-98，真客户端已复测 PASS）**：取消未认证 C08 时除 clicked 坐标外，按 face/side 回发**相邻 placed 坐标**真实 S23（face255 仅 clicked；Y 0..255/非哨兵；负/正 X/Z 同规则；1.7.10 EnumFacing D/U/N/S/E/W 偏移；C07 仅目标、C02/认证后放置不变）；`GuardReconnectProbeTest` 4 tests；真客户端 task-83/88/92 核心 PASS 证据见 `client-e2e-legacy/REPORT-TASK83-88-92.md` 与 `VERIFICATION §13.3`；task-98 聚焦复测（`REPORT-TASK98.md`、`VERIFICATION §14`）：raw C08 双 ghost（clicked support + 相邻 placed）197ms/159ms 两坐标恢复 RCON 真值、无 ghost；protectneg 13 步/blockcheck/guardcheck×2/HUD 18 步 `checkFail=0`、tick error 0；非 UP face 仅单测覆盖；task-83/88/92/98 全部完成。
- **重锁锚点落地（task-131）**：`/logout`/rejoin/respawn 捕获锚点改用 `safeLockAnchorY`（当前 x,z 向下扫描最高 full-solid 非液体块，要求上方 2 格可通行 → `groundY+1`；无地面回退 posY）——避免击退中 `/logout` 锚点悬空导致 vanilla `floating too long` ~8s 踢线；地面站立 anchorY 与原 posY 相同（4.0→4.0），空中则落到最高安全地面（行为变化已记录）；`SafeLockAnchorTest` 4 tests。
- **P0 怪物目标事件修复（task-123）**：1.7.10 `LivingSetAttackTargetEvent` 非 `@Cancelable`（源码/javadoc 实查）→ `onTarget` 不再 `setCanceled`（否则僵尸选锁定玩家为目标时 `IllegalArgumentException` 崩服）；改为清 `attackTarget`/`setRevengeTarget`（1.7.10 getter `getAITarget`）并新增 `LivingUpdateEvent` 每 tick 清已有 locked 目标（不 cancel、不冻结 mob）；认证后恢复正常 target/伤害；`ForgeEventCancelabilityTest` 锁定全部 12 个被 cancel 事件可取消性；客户端 `resetForNewSession` 补清 `errorPh/form` 并单测同 JVM kick→重连 `helloSent` 重置（task-123 补充）。
- **P0 重连 guard 修复（task-92）**：移除 UUID `guardInstalled` 集合，改用 channel 绑定的 `GuardChannelRegistry`：每次 join/重连均按当前连接 pipeline 安装 `unilogin_guard`（缺则 `addBefore`，失败仍 fail-closed kick）；`InboundGuard` 绑定 channel，旧连接 guard 惰性化（迟到包丢弃），`channelInactive`/离场按 channel 条件清理；`AuthSession.guardChannel` 防止旧连接迟到 `PlayerLoggedOut` 关闭新同 UUID 会话。新增 Netty `EmbeddedChannel` 重连安全探针 `GuardReconnectProbeTest`（3 tests：同 UUID 3 轮重连、负坐标 C07/C08→resync、C01 路由、C15 zh→locale、旧通道惰性/迟到关闭、认证后放行）；真实客户端重连复测见 `VERIFICATION §13`。
- **HUD 视觉修正（task-88）**：actionbar 由 `sh-22-12`（压聊天末行）上移到 `sh-59`（原生参考位）；KICK/断线后内部态清理（见 `VERIFICATION §12.7`）。
- **安全补丁（task-83）**：负坐标（负 X/Z）被丢弃的 C07/C08 现回发真实 `S23PacketBlockChange`（修旧 `bx>=0&&bz>=0` 过滤）；`InboundGuard` 安装失败 fail-closed（kick 而非半保护运行）；锁定玩家强制下坐骑；安全自查（命令/聊天/容器/交互/TP/骑乘/防顶号/凭据/负坐标/三错踢/nonce/DoS）见 `docs/VERIFICATION.md` §12.5；Tab/player_info 未隐藏列为已知限制。
- 详细实现、根因、测试与未验证项见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §11–§12，以及同步后的 [docs/UX_STANDARD.md](docs/UX_STANDARD.md)。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明（基线 SHA、版本、构建入口）
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 实际执行的命令/结果、证据、未验证项与已知偏离（必读）
- [docs/contracts/](docs/contracts/) — 冻结契约副本：CONTRACT / PROTOCOL / SCHEMA / API / RUNTIME / I18N_KEYS / protocol-vectors.json
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收清单

## 许可证

MITNC-1.0（SPDX `LicenseRef-MITNC-1.0`），原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
