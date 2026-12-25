# UniLogin — 1.8.9-Forge

UniLogin 是面向 Minecraft Java 版离线/混合验证服务器的登录鉴权 Mod。本分支为 **`1.8.9-Forge`**（独立 orphan 分支，无共同历史），产出唯一 Universal Jar：

```text
build/libs/UniLogin-1.0.0-1.8.9-Forge.jar
```

同一个 Jar 安装到 Minecraft 1.8.9 / Forge 11.15.x 专用服务端与可选客户端；不装客户端 Mod 的原版玩家可用聊天命令 `/register`、`/login` 完成认证，并可直接看到 1.8.9 原生 Title 提醒。

## 版本声明

| 项 | 值 |
| --- | --- |
| 分支 | `1.8.9-Forge`（orphan，无共同历史；不与其他分支 merge/rebase） |
| 契约基线 | `main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 文件级副本，逐字节一致） |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| Minecraft / 加载器 | 1.8.9 / Forge 11.15.1.2318（`1.8.9-11.15.1.2318-1.8.9`） |
| 字节码 | Java 8（class major 52） |
| 许可证 | MITNC-1.0（根 `LICENSE` 原文；jar 内 `META-INF/LICENSE`） |

详见根 [CONTRACT.md](CONTRACT.md) 与 [docs/contracts/](docs/contracts/)。统一体验标准见 [docs/UX_STANDARD.md](docs/UX_STANDARD.md)。

## 构建

已验证工具链：

- **Gradle 4.9**（wrapper 入库；`gradle-wrapper.properties` 指向官方 4.9 分发包）；
- 运行 Gradle 与编译的 JVM：**JDK 8**（本机 `C:\Program Files\Java\jdk1.8.0_503`；无需 JDK 9+，不需要 toolchain 下载）；
- **ForgeGradle `2.1-SNAPSHOT`**（解析为 `2.1.3-g6a7c715`；ForgeGradle 2.3.x 拒绝 1.8.9，MIN 1.12）；
- Forge `1.8.9-11.15.1.2318-1.8.9`，MCP 映射 `stable_22`（`de.oceanlabs.mcp:mcp_stable:22-1.8.9`）；
- 依赖下载经本地代理 `127.0.0.1:7897`（`gradle.properties` 配置 `http(s).proxyHost/Port`；无代理环境可删除或替换）。

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
cd D:\Project\UniLogin-worktrees\1.8.9-Forge
.\gradlew.bat --no-daemon clean build
```

`clean build` 后 `build/libs/` **只有** `UniLogin-1.0.0-1.8.9-Forge.jar`（Universal；本分支最终产物 27,781,165 字节，SHA-256 `dd443a0ee9bea6c3deef21bd7086a0969f855e6d26492442d473e10a4dfbf99b`）。未 reobf 的 sources jar 位于 `build/devlibs/`，不交付。构建含 **93** 个自动化测试（`./gradlew test` 可单独运行）。

### 打包说明

- 不使用 Shadow。`jar` 任务用专用 `bundled` configuration 以 `zipTree` 合并：jBCrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、MySQL Connector/J 8.0.33、MariaDB Connector/J 3.3.3、PostgreSQL JDBC 42.7.3、SLF4J API 1.7.36；随后由 ForgeGradle 原生 `reobfJar` 重映射并输出到 `build/libs/`。
- 产物名仅改变 `jar` 任务（`archiveName`），不动 FG 内部的 `mclauncher`/recompiled MC jar。
- **JDBC 驱动隔离**：驱动类由 `Storage` 从最终 jar 的 URL 以独立 `URLClassLoader` 加载，避免 Forge `LaunchClassLoader` 与 `org.slf4j`/驱动包冲突。SQLite 与 H2 已实测；MySQL/MariaDB/PostgreSQL 仅有编译与代码路径，未连接真实数据库。
- 第三方许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 安装

1. 服务端：安装 Forge 1.8.9（11.15.1.2318）专用服务端，把 `UniLogin-1.0.0-1.8.9-Forge.jar` 放入服务端根目录 `mods/`。首次启动生成 `config/unilogin/config.json`、`config/unilogin/lang/`（可选覆写）与 `config/unilogin/unilogin.db`。默认 `protocol.authTimeoutSeconds=120`。
2. 客户端（可选）：把同一个 jar 放入客户端 `mods/`。服务端为原版/无 Mod 玩家自动降级聊天命令模式（原生 Title 提醒照常显示）；检测到兼容 ClientHello 后按 UI 模式发送聊天指引或 OpenGui，并启用客户端 AuthMe 风 GUI、眼睛按钮与本地交互封锁。
3. 离线服请保持 `online-mode=false`；`online-mode=true` 时本 Mod 默认休眠（`auth.enableInOnlineMode=false`）。单人/LAN 默认不启用认证（`lan.authEnabled=false`）。

## 使用速览

| 命令 | 说明 |
| --- | --- |
| `/register <password> <confirm>` | 注册（默认自动登录：`registration.autoLoginOnRegister=true`） |
| `/login <password>`、`/login gui` | 登录 / 切回 GUI（已注册且兼容客户端） |
| `/logout`、`/changepassword <old> <new>`、`/unregister <password>` | 登出、改密、注销（`unregister` 默认关闭，需 `commands.unregister.enabled=true`） |
| `/unilogin gui` | 未认证玩家请求重开 GUI |
| `/unilogin register <player> <password>` 等 | OP4 / 控制台管理员：register、unregister、changepassword、forcelogin、unban、info、binduuid、migrate、reload、purge（`purge <days>` 后 60s 内 `purge <days> confirm`） |

默认别名：`/l`、`/reg`、`/cp`、`/ul`（`commands.aliases.*` 可关闭/改名）。密码规则：6–64 位（上限可配至 128），仅允许 `A-Z a-z 0-9 _ . - ! @ # % ^ & * + = ?`（75 字符）；不做 trim；登录只验哈希，不套用当前密码策略。

协议：通道 `unilogin:auth`；线上 `wire = [u8 messageType] || appFrame`，appFrame = `"ULGN" || u16 1 || u8 type || fields`；RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM；一次性 nonce；与 `protocol-vectors.json` 逐字节一致。1.8.9 的 FML 传输为 event-driven `FMLEventChannel` + 原始 `FMLProxyPacket`（payload 即完整 wire），不依赖按类注册的 `SimpleNetworkWrapper`。

## 统一 UX 标准（2026-12-24 增补）

依据 `main` 的 `docs/UX_STANDARD.md`（副本 [docs/UX_STANDARD.md](docs/UX_STANDARD.md)；Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 主契约不变）：

- **配置**：`protocol.chatReminderIntervalSeconds`（默认 **10**；0 仅保留初始 guide）、`protocol.chatReminderDisplay`（默认 **`title`**，可选 `chat`；trim/大小写不敏感，非法回退 `title` 并 WARN）、`protocol.isolationMode`（默认 **`lockdown`**，见下）。已写入生成配置并参与 reload（在线 CHAT 会话立即应用）。
- **提醒 UX（2026-12-25 retrofit，最终设计）**：主标题常驻彩色渐变 `[ Register ]`/`[ Login ]`；**subtitle 只放命令**（`/register <password> <confirm>`、`/login <password>`，10 语种无秒）；**原生 actionbar**（1.8.9 `S02PacketChat(component,(byte)2)`，快捷栏上方）显示 `Time left: Ns · Attempts left: N`（zh：`剩余时间：N 秒 · 剩余次数：N`），每秒递减、Attempts 来自服务端真实 `remainingAttempts` 3→2→1、chat `/login` 错密即时刷新。10 语种 **167 keys** parity（新增 `unilogin.reminder.actionbar`）。迟到 C15/ClientSettings 立即以新 locale 重发 **title+subtitle+actionbar 三件套**（不重置 deadline/attempts、不重复 guide、不 clear）；**no-Mod/no-hello** 宽限后同样收到原生 title/actionbar；认证/GUI/切 chat/interval=0/踢出先 `CLEAR`+空 actionbar 再断开，`/logout` 重显 `[ Login ]`+倒计时/Attempts 3；`display=chat` 仍为 10s 单行、`interval=0` 仅 guide。
- **聊天**：初始 guide 始终 1 条短消息；未注册只提示 `/register`（不提示 `/login`）；已注册提示 `/login <password>` + 可点击 `[Window login]`；CHAT 模式 `/logout` 仅一条 `Logged out. [Window login]`；GUI 模式 `/logout` 直接重开 GUI、无聊天行；认证成功/注册成功一行绿色确认。
- **GUI 成功确认（2026-12-25 补丁，1.7.10 裁决 `c19aaa1`/`fab25615`）**：GUI 表单 AuthSubmit 成功（`out.code==OK && out.method!=null`）在 AuthResult/`finalizeSuccess`/审计后也恰发 **1 行**绿色确认：新账号注册→`unilogin.chat.register.success`、既有正版首次设密→`unilogin.chat.bindpassword.success`、登录→`unilogin.chat.login.success`（均含 `{prefix}`）。错密/第 3 次踢出/封禁、非自动登录提示（只发 `register.successLoginRequired`）、REAUTH action 0、GUI 静默 `/logout` 与聊天命令路径均不误发/不重复。`UxFlowPolicyTest`（3 项纯逻辑）+ `I18nAndConfigTest` 三键 10 语种/绿色/单行断言；raw `submit-chat` 9/9、baseline 20/20、UX 23/23 已对最终 jar 复测（见 `docs/VERIFICATION.md` §5.3、§10）。
- **GUI（客户端可选 Mod）**：标题仅 `Register` / `Login`（无 UniLogin 品牌、无 first-time 副标题）；每个密码框右侧独立 20×20 代码绘制眼睛按钮（各自切换明文/掩码、悬停 tooltip）；`Time left` 与仅 Login 的 `Attempts left` 移到输入框下方、主按钮上方；倒计时来自服务端真实 `authDeadline`（Challenge 轮换不回满）；Attempts 来自服务端真实 `remainingAttempts`（3→2→1→0，本地校验不扣）；854×480 小窗布局；Esc 不关闭；保留防弹窗守卫与 tick 重开。
- **未认证保护**：客户端 `UniLoginPlayerController`（适配 1.8.9 `BlockPos`/`EnumFacing`/`EntityPlayerSP`/`WorldClient` 签名）在收到 Challenge 至认证成功期间本地封锁挖/放/使用/攻击/实体交互/窗口点击等预测与发包；服务端 `InboundGuard` 在 Netty 层丢弃操作包，对被丢弃的 C07/C08 回发 `S23PacketBlockChange`（`resyncBlock`）消除 ghost 方块/坑；认证后解锁；无 Challenge 的免验证/自动登录会话不误锁。
- **元数据隐私/安全（retrofit）**：锁定玩家 C2S **deny-by-default allowlist**（仅 KeepAlive、Chat 路由、移动(锚点拉回)、ClientSettings、CustomPayload/FMLProxyPacket；C18 spectate、C02/C07/C08、C09–C14、创造/窗口等全部丢弃；C07/C08 回 `S23PacketBlockChange` resync，负坐标亦 resync）。锁定期间 outbound 过滤：Tab **仅自己**、Team/Scoreboard(sidebar)/display/Tab header-footer、他人聊天/join-leave/死亡消息全部不可见（初始 0 meta）；认证后主动恢复 PlayerList+Team+Scoreboard(score/display)；`/logout` 单条后**主动清除** Team/Objective/Score/display/PlayerRemove(others) 并再次隐藏，`/l` 登录再恢复。登录阶段 coremod 拦截同名/大小写重复连接并保留旧会话；别名 `/l /reg /cp /ul` 启动注册；chat `/login` 三错 `KICK25`+本地化 disconnect，断开前先清 title+actionbar。
- **隔离（1.8.9 例外）**：1.8.9 无 datapack 自定义维度机制 → **不实现 void、不 Java 注册维度、不用原版维度/远坐标等效**；默认 `lockdown`；显式 `protocol.isolationMode=void` 记**单条 WARN** 并 fail-safe 运行 lockdown（真实启动 WARN 计数=1，见 `docs/evidence/void-warn-excerpt.txt`）；`void` 全部验收项 UNVERIFIED。
- 与冻结基线的偏差、实测与未验证项见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。

## 安全说明

- 密码哈希仅服务端（`$unilogin$bcrypt-sha256$12$...`，每账号随机盐，预哈希 `Base64(SHA-256(UTF-8(password)))`）；日志/审计/聊天/API/事件不含密码、哈希、盐、密钥或 nonce。
- 未认证玩家不允许移动（tick 锚点拉回）、不允许交互/攻击/丢弃/拾取/使用物品/背包与容器操作；伤害/饥饿/氧气/实体目标保护；聊天与非白名单命令拦截；防顶号/大小写；超时 120s 与单连接 3 次失败踢出；账号/IP 失败窗口与临时封禁（账号默认开：5 次/10 分钟→15 分钟；IP 默认关，防 NAT 误伤）；IP 会话默认关（TTL 30 分钟）；IP 维度仅对可确认的非回环直连 IP 生效。
- 严格 Fail-Closed：数据库不可用/损坏/schema 过新/被锁/查询异常时拒绝未认证玩家认证；启动日志 ERROR 并后台退避重连。
- 存储并发：SQLite 单写线程（`BEGIN IMMEDIATE`）+ 只读连接池（`PRAGMA query_only=ON`、`busy_timeout`、WAL 读）与有界读执行器；停服先排空/关闭读池再排空写队列、`wal_checkpoint(TRUNCATE)`、关写连接；重载/排空超时可配。
- 本构建**不支持** `protection.inventoryBackup.enabled`、`protection.safeSpawn.enabled`、`protection.blindness.enabled`：开启会在启动/重载校验中明确拒绝（记 ERROR、回退 false、列入 invalidKeys）；`proxy.mode` 非 `NONE`（Bungee/Velocity）按契约 fail-closed 回退 NONE 语义并禁用全部 IP 维度功能（ERROR）。
- 审计：独立 JSONL `logs/unilogin-audit.log`（异步、flush、DAILY/SIZE/NONE 轮转、保留份数）。Netty 入站层先于原版处理聊天命令，`/login` 等密码命令不会进入原版 `issued server command:` 日志。
- TrueUUID：保留反射式软集成（`cn.alini.trueuuid.api.TrueuuidApi.getStatus`，无编译依赖），默认保守策略（`trustNonOfflineUuidAsPremium=false`、`PREMIUM_AUTO_PASS` + `DENY_CONFLICT`）；未在真实 TrueUUID 环境实测。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明（基线 SHA、版本、构建入口、偏差）
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 实际执行的命令/结果、证据、未验证项与限制（必读）
- [docs/evidence/](docs/evidence/) — 最终构建摘要、真实服务端日志摘录、raw E2E 结果、DB/审计摘要
- [docs/contracts/](docs/contracts/) — 冻结契约副本：CONTRACT / PROTOCOL / SCHEMA / API / RUNTIME / I18N_KEYS / protocol-vectors.json
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — 统一 UX 标准副本
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收清单

## 许可证

MITNC-1.0（SPDX `LicenseRef-MITNC-1.0`），原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
- **P0 hotfix（2026-12-26，task-122）**：1.8.9 Forge 的 `LivingSetAttackTargetEvent` 不是 `@Cancelable`（`setAttackTarget` 先写 `attackTarget` 再 post，ForgeHooks 返回 void）；`ForgeEvents.onTarget` 不再 `setCanceled(true)`，改为反射清 `EntityLiving.attackTarget` 字段（不递归）；`/logout` 重锁时 sweep 清已有 target 指向锁定玩家的怪物；认证后恢复正常 targeting/伤害。新增 `EventCancelabilityAuditTest`（81 tests）；默认 difficulty=1 真服务端 31s+ 僵尸/铁傀儡 E2E 19/19、全量 raw 120/120；真客户端复测由 legacy-client 进行（UNVERIFIED）。

- **P0 死锁 / P1 重连 hello / P1 空中锚点（2026-12-26，task-130 合并 task-128）**：`runSendOnEventLoop` 不再 `submit().syncUninterruptibly()`（server 线程等 Netty 与 C03 反等主线程互锁→watchdog），改 `eventLoop.execute()` fire-and-forget（bypass ThreadLocal 在 event-loop task 内）；`ClientRuntime` 增 FML `ClientConnectedToServerEvent → resetForNewSession()` 并扩展 tick 离场 reset 到 `hasSessionState()`（helloSent/kickPending/holding/mode/HUD/error/challenge/authenticated），修复 kick→同 JVM 重连不发 ClientHello→`/login gui` unavailable/hello locale 失效；`enforceProtection` 重锁锚点由当前 posY 改为向下扫描**安全地面 Y+1**（满实心非液体+2 格净空，无地面退避原 posY；平地站立原位语义不变，空中/击退锁定落至地面），清 motion/fallDistance，修复 vanilla floating-too-long 踢线。新增 ServerEventLoopNoBlockTest 3、ClientRuntimeReconnectTest 5、SafeLockAnchorTest 4 → **93 tests**；raw 增 anchor 10、concurrency 9（C03 flood 3 轮 /logout→/login）、reconnect 6，meta 加 C03 flood → **145/145**；真客户端复测由 legacy-client 进行（UNVERIFIED）。
