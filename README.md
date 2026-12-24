# UniLogin — 1.12.2-Forge

UniLogin 是面向 Minecraft Java 版混合验证服务器的登录鉴权 Mod。本分支为
**`1.12.2-Forge`**（独立 orphan 分支，无共享历史），产出唯一 Universal Jar：

```text
build/libs/UniLogin-1.0.0-1.12.2-Forge.jar
```

同一个 Jar 安装到 1.12.2 Forge 专用服务端与可选客户端；不装客户端 Mod 的纯原版玩家可用聊天命令
`/register`、`/login`、`/logout` 等完成认证，服务器仍会发送标题/聊天提醒。

## 版本声明

| 项 | 值 |
| --- | --- |
| 分支 | `1.12.2-Forge`（orphan，无共同历史） |
| 契约基线 | `main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 文件级副本） |
| UX 增补规范 | `docs/UX_STANDARD.md`（main `d44da74` 统一试玩后标准，文件级副本） |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| Minecraft / 加载器 | 1.12.2 / Forge **14.23.5.2860** |
| 字节码 | Java 8（class major 52） |
| 许可 | MITNC-1.0（根 `LICENSE` 原文；Jar 内 `META-INF/LICENSE`） |

详见 [CONTRACT.md](CONTRACT.md)、[docs/contracts/](docs/contracts/) 与
[docs/VERIFICATION.md](docs/VERIFICATION.md)。

## 构建

已实测可复现配方：

- **Gradle 4.9**（wrapper 入库：`gradle/wrapper/gradle-wrapper.jar` + `.properties`）；
- **JDK 8** 运行 Gradle、编译与测试（本机 `C:\Program Files\Java\jdk1.8.0_503`）；
- **ForgeGradle 3.0.197**（`net.minecraftforge.gradle:ForgeGradle:3.0.197`），官方
  1.12.2-14.23.5.2860 MDK 的配方；Forge `net.minecraftforge:forge:1.12.2-14.23.5.2860`；
- MCP `stable_39`（`39-1.12`）。

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
cd D:\Project\UniLogin-worktrees\1.12.2-Forge
.\gradlew.bat clean build
```

`build/libs/` 只产生一个文件：`UniLogin-1.0.0-1.12.2-Forge.jar`。`clean build` 同时执行
63 个纯 Java 自动化测试（`./gradlew test` 可单独运行）。

`gradle.properties` 预置了本机代理 `127.0.0.1:7897`（`systemProp.http(s).proxyHost/Port`）；
在可直连环境删除这些行即可。依赖来自 `maven.minecraftforge.net`、`mavenCentral()`（少量
Forge 传递依赖来自 Mojang/Forge maven），不依赖本机私有仓库。

### 打包说明

- 使用 ForgeGradle 3 原生 `jar` + `reobfJar`（不引入 Shadow）；`jar` 任务把 `bundled`
  configuration 中的第三方库解包合并，再由 `reobfJar` 用官方 SRG 映射重映射 MC 调用。
- **不打包任何 Minecraft/Forge 类**（已用 `jar tf` 验证：无 `net/minecraft/`、
  `net/minecraftforge/`、`cpw/` 条目）。
- 内嵌第三方库（未修改）：jBCrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、
  MySQL Connector/J 8.0.33、MariaDB Connector/J 3.3.3、PostgreSQL JDBC 42.7.3、
  SLF4J API 1.7.36。许可与上游链接见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- JDBC 驱动由 `Storage` 从 mod jar 以独立 `URLClassLoader` 隔离加载，避免驱动包与
  Forge/其他 Mod 的类冲突；SQLite 与 H2 在 1.12.2 dedicated server 上实测可用（本分支实机
  验证了 SQLite；H2 见自动化测试与旧分支同源代码路径）。
- 1.12.2 全部 10 语种服务端词典位于 `assets/unilogin/i18n/*.json`，客户端 GUI 词典位于
  1.12.2 规范的 `assets/unilogin/lang/<locale>.lang`（10 个内置语种：en_us、zh_cn、zh_tw、
  ja_jp、ko_kr、de_de、es_es、fr_fr、pt_br、ru_ru）。

## 安装

1. 服务端：安装 Forge 1.12.2 **14.23.5.2860** dedicated server，把
   `UniLogin-1.0.0-1.12.2-Forge.jar` 放入 `mods/`。
   首次启动生成：
   - `config/unilogin/config.json`（默认 `protocol.authTimeoutSeconds=60`、
     `chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、
     `isolationMode="lockdown"`）；
   - `config/unilogin/lang/`（可选覆盖词典）；
   - `config/unilogin/unilogin.db`（SQLite，WAL）。
2. 客户端（可选）：把同一个 Jar 放入客户端 `mods/`。服务端对无客户端玩家自动降级为聊天
   模式；检测到兼容 `ClientHello` 后按 UI 模式发送聊天指引或打开 GUI。
3. 离线服保持 `online-mode=false`；`online-mode=true` 时默认按 `auth.enableInOnlineMode`
   保守处理（默认关闭认证闸门，见 RUNTIME）。单机/局域网默认不拦截。

## 使用速览

| 命令 | 说明 |
| --- | --- |
| `/register <password> <confirm>` | 注册（默认注册后自动登录） |
| `/login <password>`、`/login gui` | 登录 / 切回 GUI（已注册且兼容客户端） |
| `/logout`、`/changepassword <old> <new>`、`/unregister <password>` | 登出、改密、注销（`unregister` 默认关闭，需配置开启） |
| `/unilogin gui` | 未认证玩家请求重开 GUI |
| `/unilogin <register\|unregister\|changepassword\|forcelogin\|unban\|info\|binduuid\|migrate\|reload\|purge>` | OP4 / 控制台管理员命令 |

默认别名：`/l`、`/reg`、`/cp`、`/ul`（可在 `commands.aliases.*` 关闭或改名）。密码规则：
6–64 位（可配 6–128），只允许 `A-Z a-z 0-9 _ . - ! @ # % ^ & * + = ?`；不做 trim；
登录只验证存储哈希，不套用当前密码策略。

### 试玩反馈后的 UX 标准（`docs/UX_STANDARD.md`）

- **GUI**：顶部只显示表单名（Register / Login / Set Password），无 `UniLogin` 大标题、无旧副标题；
  每个密码框右侧有 20×20 代码绘制眼睛按钮（独立切换明文/掩码，tooltip 保留 Show/Hide password）；
  `Time left` 来自服务器真实 `authDeadline`（Challenge 轮换/重发不会重置回满，ModeState/OpenGui
  快照只会拉早），`Attempts left` 只在 Login 表单且服务器给出真实次数时显示（0xFF 隐藏）；
  854×480（逻辑 427×240）自适应布局不重叠/不裁切；Esc 不关闭；登录/注册成功显示一行绿色确认；
  GUI 模式 `/logout` 直接重开 Login GUI、不叠加聊天行。
- **聊天与提醒**：首次指引始终只发一条短消息（Register 表单只指引 `/register`，切聊天模式也
  不会指引 `/login`）；`/logout` 在 CHAT 模式只发一条 `Logged out.` + 可点击 `[Window login]`；
  默认 `chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`：进入/切到 CHAT 即显示常驻
  彩色 title（彩色方括号 + 逐字 aqua→blue→violet 渐变、加粗、本地化 Register/Login）与副标题，
  副标题每秒刷新剩余秒数（只重发 subtitle，不重发 title、不重置 fade）；认证成功/打开 GUI/
  切回 GUI/断开/`interval=0` 时 `ClearTitle`；`display=chat` 时每 N 秒发一行短提醒；`interval=0`
  仅保留首次指引。纯原版客户端同样收到 title/chat 提醒。
- **未登录保护（AuthMe 级）**：Netty 入站 guard 在 1.12.2 上丢弃交互/挖掘/放置/使用/攻击/容器/
  背包点击/丢物/换手/动画/技能/Tab 补全等包；被丢弃的挖掘/使用包会回发权威方块状态（目标+六邻）
  与完整背包槽位以消除 ghost 方块/物品；Forge 事件层（`PlayerInteractEvent`、`AttackEntityEvent`、
  `LivingAttackEvent`、`LivingHurtEvent`、`LivingFallEvent`、`EnderTeleportEvent`、`ItemTossEvent`、
  `EntityItemPickupEvent`、`PlayerDropsEvent`、`PlayerSleepInBedEvent`、`ServerChatEvent`、
  `CommandEvent`）作为第二层拦截；所有取消都先经 `Event.isCancelable()` 守卫（1.12.2 的
  `LivingSetAttackTargetEvent`/`PlayerSleepInBedEvent` 不可取消，直接 `setCanceled` 会让服务端
  tick 崩溃——raw E2E 发现并修复：目标监听已移除、上床用 `SleepResult.NOT_POSSIBLE_NOW`）；
  tick 层锚点拉回/清火/回血/饥饿/氧气/关闭容器。聊天命令在进原版日志前被拦截，密码命令不会
  进入 `latest.log`/聊天记录。
- **隔离模式**：默认 `isolationMode=lockdown`（原地锁定、可见地图、操作全拦）。
  **`void` 自定义空维度在本 1.12.2 构建中未实现**：配置 `void` 会被明确拒绝（启动/重载日志 WARN、
  `invalidKeys` 含 `protocol.isolationMode`）并回退 `lockdown`，不会静默假装生效。详见
  [docs/VERIFICATION.md](docs/VERIFICATION.md)「未验证项与已知限制」。

## 安全说明

- 密码哈希只存服务端：`$unilogin$bcrypt-sha256$12$...`（BCrypt-SHA256：先
  `Base64(SHA-256(UTF-8(password)))` 再 jBCrypt cost 12；每次随机盐；自动升级/迁移按契约）。
  日志/审计/聊天/API/事件不含密码、哈希、盐、私钥或 nonce。
- 协议：通道 `unilogin:auth`（原始 `FMLEventChannel` + `FMLProxyPacket`，不使用
  `SimpleNetworkWrapper` 的 class→discriminator 表），线上字节严格为
  `[u8 discriminator=messageType] || appFrame("ULGN" | u16 0x0001 | u8 type | fields)`；与
  `protocol-vectors.json` 全 16 向量逐字节一致（`ProtocolVectorsTest`）。
  RSA-2048 OAEP-SHA-256（显式 MGF1-SHA-256）+ AES-128-GCM（16 字节 key、12 字节 IV、128-bit tag、
  AAD 按契约）；nonce 一次性原子消费、TTL 轮换、防重放；单在途请求锁、最小提交间隔、有界
  auth/crypto 线程池；失败后新 Challenge。
- 封禁：账号临时封禁默认开启（5 次/10 分钟 → 15 分钟），IP 维度默认关闭避免 NAT 误伤；单 IP
  注册默认 3；IP 免密会话默认关闭（TTL 30 分钟）；代理模式非 `NONE` 在 1.12.2 构建中保守回退
  `NONE` 并禁用所有 IP 维度功能（fail-closed）。
- 存储：SQLite 默认 `WAL` + `synchronous=NORMAL` + `busy_timeout`、单写线程队列 +
  `BEGIN IMMEDIATE`、有界只读连接池（`query_only=ON`）、停服先排空写队列再
  `wal_checkpoint(TRUNCATE)`；启动/查询/写入异常时 Fail-Closed（拒绝未认证玩家，绝不放行）。
  H2/MySQL/MariaDB/PostgreSQL 配置与 DDL 路径已编译并含自动化测试（SQLite/H2）；非 SQLite
  后端未连接真实数据库服务器实测。
- 审计：独立 JSONL `logs/unilogin-audit.log`（异步单线程写、按大小/天轮转、敏感字段脱敏）。

## 文档

- [CONTRACT.md](CONTRACT.md)：本分支契约声明、实现范围与偏离。
- [docs/contracts/](docs/contracts/)：Spec/Protocol/Schema/API/RUNTIME/I18N 契约副本与
  `protocol-vectors.json`。
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md)：统一试玩后 UX 标准（main 文件级副本）。
- [docs/VERIFICATION.md](docs/VERIFICATION.md)：真实构建/测试/服务端 smoke 命令与证据、未验证项。
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)：首批验收清单副本。
- [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 已知限制（摘要）

- **raw 1.12.2 协议 E2E 已完成**：真实 1.12.2 protocol-340 客户端经 `unilogin:auth` 完成
  Challenge/ClientHello/AuthSubmit、`/register`、`/login`、`/logout`、`/changepassword`、
  ModeSwitch、title/chat/off 提醒、错误密码/轮换/次数、移动拉回、`block_dig`→`block_change`
  resync、Tab 丢弃等，`raw1212-full5` **56/56 PASS**，提醒三种模式 8/8 + 5/5 + 5/5 PASS
  （`docs/VERIFICATION.md` §3.1）。该 raw 客户端 Handshake 不带 FML marker（Forge 按 vanilla
  兼容路径接受，随后真实走 `unilogin:auth` 通道），**FML|HS 握手本身与真实 Forge 客户端 GUI
  渲染/点击未实测**；真实客户端 GUI 画面、眼睛按钮、物品栏 ghost 等标 UNVERIFIED。
- raw E2E 首次运行发现并修复：对不可取消的 `LivingSetAttackTargetEvent` 调用 `setCanceled`
  导致服务端 tick 崩溃（`docs/VERIFICATION.md` §3.2）。
- `isolationMode=void` 与 `protection.inventoryBackup` / `protection.safeSpawn` /
  `protection.blindness` 在本构建未实现：配置会被明确拒绝并回退默认值（见 VERIFICATION）。
- TrueUUID 通过反射软集成（`cn.alini.trueuuid.api.TrueuuidApi`），未与真实 TrueUUID 1.12.2
  实机联测；默认保守，不信任非强可信 UUID。
- 非 SQLite JDBC 后端仅代码/单测覆盖，未连真实 MySQL/MariaDB/PostgreSQL 服务。
