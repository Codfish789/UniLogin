# UniLogin — Minecraft 1.6.4 / Forge

UniLogin 是面向离线模式服务器的登录/注册认证 Mod。本分支是 **Minecraft 1.6.4 + Forge 9.11.1.1345** 的独立 orphan 实现，产出单一 Universal Jar：

```
build/libs/UniLogin-1.0.0-1.6.4-Forge.jar
```

> **当前状态（2026-12-25，retrofit / task-113）**：可复现构建（`./gradlew clean build`，**59 tests OK**，jar 26,446,817 B / SHA-256 `29972B154C6977B2B3E0AA3FFAD14B4E7B8BD99ACD687D8F42A4200D8BE30447`）与真实 Forge 1.6.4 Dedicated Server 启动已通过。**纯原版聊天命令路径**与 **Protocol 1 `unilogin` 通道**经独立 raw 1.6.4 协议客户端 E2E；retrofit 增加了 10 语种 168-key parity、紧凑提醒（chat 等价，非原生 title/actionbar）、迟到 locale 刷新、C2S 入站 allowlist（GuardedNetServerHandler）、锁定期间 Tab/Team/Scoreboard/他人聊天过滤与认证恢复、`/logout` 主动清除、同名顶号保护、别名与 3 次错密踢出回归。**无客户端 GUI；1.6.4 无原生 title/actionbar/HUD overlay（用紧凑聊天块等价，不冒充）；无 `void`（无 datapack 维度；默认 `lockdown`，显式 `void` 单条 WARN 回退）；无 premium/TrueUUID。** 逐项见 [`docs/VERIFICATION.md`](docs/VERIFICATION.md)「Retrofit（2026-12-25）」与 §8–§9。

## 1.6.4 适配要点

| 项目 | 1.6.4-Forge 实现 |
| --- | --- |
| 通道 | `unilogin`（仅 1.6.4；8 字节；**不是** `unilogin:auth`） |
| 网络 | `IPacketHandler` + `Packet250CustomPayload`（无 Netty）；`data = wire = [u8 discriminator=messageType] \|\| appFrame("ULGN"\|u16 1\|u8 type\|fields)`；≤ 32767 B |
| 身份 | 无玩家 UUID：`username_lower` 为唯一主键；`accounts.uuid` / `offline_uuid` 恒 NULL；API 返回稳定虚拟 UUID（`UUID.nameUUIDFromBytes("OfflinePlayer:" + lower)`，API.md §3.3） |
| 字节码 | JDK 8 `-source 8 -target 8` 编译，class major 统一 **51**（FML 6.4 的 ASM 4.1 拒绝 major 52；实测）；Java 8 运行通过 |
| 正版/TrueUUID | 不适用/未实现：`AuthSource` 仅 `OFFLINE`/`UNKNOWN`；`binduuid`/`migrate` 回不支持 |
| 第三方库 | jbcrypt、sqlite-jdbc、H2、MySQL/MariaDB/PostgreSQL 驱动、slf4j-api **嵌套**于 `unilogin-libs.jar`（避免 FML ASM 扫描 major 52 依赖失败），pre-init 解压并加入 FML 类加载器；**不 shade 任何 MC/Forge 类** |
| 客户端 GUI | **不提供**（无 client 包；纯服务端逻辑 + 原生聊天命令路径）；客户端可选即“无需安装任何东西” |
| 提醒 | 无原生 Title/Actionbar/ClickEvent，也无客户端 HUD overlay：`chatReminderDisplay=title`（默认）用**紧凑 2 行聊天块**等价呈现 `[ Register/Login ]` 彩色标题 + 仅命令的 subtitle + `Time left: Ns · Attempts left: N`（金/灰 § 样式、真实 attempts 3→2→1、错密即时、10 s 周期、迟到 locale 立即刷新、`/logout` 重显）；`chat` = 10 s 单行；`0` 仅 guide。**倒计时非每秒**（见 VERIFICATION 能力限制） |
| 隔离 | **默认 `lockdown`**（1.6.4 例外：无 datapack 维度机制，不实现 void、不 Java 注册维度、不用原版维度等效）；`isolationMode=void` 显式配置：init/reload 单条 WARN + fail-safe `lockdown`（无传送/无重试）；保护 = 入站 guard + Forge 事件 + tick 锚点回拉 |
| 命令拦截 | 运行时 wrapper 替换 `MinecraftServer.commandManager`（Java 8 实测）：未认证玩家只放行 `/login` `/register` `/unilogin` 与 `commands.preAuthWhitelist`；tab 补全同样过滤 |

## 构建

要求：**JDK 8**（编译/测试/运行；`-Pjdk8Home=...`、`JAVA8_HOME` 或常见安装路径自动发现）。Gradle wrapper 9.5.0 的运行 JVM 可以是 JDK 17–26（仅作构建启动器；实际 javac/java 均为 JDK 8）。首次构建从 Mojang / Forge Maven / Maven Central 下载约 25 MB 固定版本输入到 `build/toolchain/`。

```powershell
# 本机 JDK 8 不在标准路径时： -Pjdk8Home="C:\Program Files\Java\jdk1.8.0_503"
# 网络需要代理时（不会写入仓库）： -Pproxy=http://127.0.0.1:7897
.\gradlew.bat clean build
```

Linux/macOS 用 `./gradlew clean build`。产物**唯一**：`build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`
（约 26.4 MB；SHA-256 记录于 `docs/VERIFICATION.md`）。`build/` 全部不入库。

### 为什么不用 ForgeGradle / RFG？

- ForgeGradle 1.2/1.1 均为 userdev 插件，需要 `net.minecraftforge:forge:1.6.4-9.11.1.1345:userdev`；1.6.4 无 userdev/-mdk 发布（均 404）；1.6.4 `-src.zip` 是 Python 2 / MCP 9 脚本。
- RetroFuturaGradle 支持 1.7.10 / 1.12.2，不支持 1.6.4。
- Forge 1.6.4-9.11.1.965 在 Java 8 上启动触发 FML tweak 排序 `ConcurrentModificationException`；**1345**（最后带 “Fix for java8 u20” 的 1.6.4 构建）实测可启动。

本构建因此用官方公开输入自行完成同样的三步（见 `build.gradle` 顶部与 `tools/SrgTool.java`）：
下载 Forge 1345 universal + MC 1.6.4 server + MCP 1.6.4 映射/CSV → SpecialSource 反混淆编译 classpath → JDK 8 编译 → SpecialSource 反向重混淆本 mod 类 → 合并依赖为单 jar。`SrgTool` 会把 MC 类层级上的继承成员展开进反向映射（否则子类类型上的继承调用如 `EntityPlayerMP.getCommandSenderName()` 会在运行期 `NoSuchMethodError`）。

## 运行

1. 服务器目录：`minecraft_server.1.6.4.jar`、`forge-1.6.4-9.11.1.1345-universal.jar` 及其 `libraries/`（launchwrapper 1.8、asm-all 4.1、lzma 0.0.1、jopt-simple 4.5、scala-library/compiler 2.10.2），`eula=true`；`java -jar forge-1.6.4-9.11.1.1345-universal.jar nogui`（Java 8）。
2. 将 `UniLogin-1.0.0-1.6.4-Forge.jar` 放入 `mods/`。
3. 首次启动生成 `config/unilogin/config.json`、`config/unilogin/unilogin.db`（SQLite WAL）、`config/unilogin/lib/unilogin-deps-1.0.0.jar`（从 jar 内嵌套依赖解压，约 27 MB/次启动重写，可删除）、`logs/unilogin-audit.log`。
4. 纯原版玩家（无需客户端 Mod）入服后用聊天栏命令认证；也可由 raw Protocol 1 客户端走 `unilogin` 通道（Challenge→ClientHello→AuthSubmit→AuthResult）。

### 玩家命令

| 命令 | 说明 |
| --- | --- |
| `/register <password> <confirm>` | 自注册；默认校验一致后自动登录（`registration.autoLoginOnRegister=true`） |
| `/login <password>` | 密码登录；错密每次消耗一次机会（`auth.maxFailuresPerConnection=3`，用完踢出） |
| `/logout` | 登出并立即重新进入锁定；聊天模式仅回一条 `Logged out. … /login <password>` |
| `/changepassword <old> <new>` | 自助改密；旧密码/会话立即失效 |
| `/unregister <password>` | 自助注销（需已登录且密码正确） |
| `/login gui` | 1.6.4 无窗口登录：回显不支持提示 |
| `/unilogin help|info|register|unregister|changepassword|forcelogin|unban|reload|purge` | 管理员（控制台/RCON 任意；玩家需已认证且 OP，`commands.adminOpLevel=4`） |

别名默认：`/l`→login、`/reg`→register、`/cp`→changepassword、`/ul`→unilogin（`commands.aliases.*` 可配、非法/冲突自动禁用并 WARN）。未认证时仅 `login/register/unilogin` 与 `commands.preAuthWhitelist` 可通过；其余命令被拦截（`error.command_not_allowed`）。未认证且漏打 `/` 的聊天被 `ServerChatEvent` 取消，只回 `missingSlash` 提示，绝不广播或写聊天日志。

## 安全基线（1.6.4 可适配部分）

- 密码：`bcrypt-sha256`（SHA-256 预哈希 + BCrypt，存储 75 字符，cost 12）；6–64（上限可配至 128）字符，白名单正则，拒绝用户名/弱口令；**不 trim 密码**；不落客户端、日志、审计（审计仅事件/安全元数据）。
- 协议：RSA-2048 OAEP-SHA-256(MGF1-SHA-256) 包裹 16 B AES 密钥；AES-128-GCM（12 B IV，AAD = `unilogin:auth:v1` ‖ requestId）；Challenge TTL 30 s、16 B nonce 一次性原子消费；重放 → `ERR_NONCE_REPLAYED`；`minSubmitIntervalMs=750` 限流；单在途；错密计数 + 每次失败 Challenge 轮换；成功/失败/超时踢出。
- 存储：SQLite WAL + 只读连接池 + 串行写队列；`schema_version=1`、meta 表；账号/IP 失败窗口与临时封禁（账号维度默认开、IP 维度默认关）；存储不可用/损坏 → **Fail-Closed**（不放行、`ERR_STORAGE_UNAVAILABLE`）；停服排空 + WAL checkpoint。
- 审计：独立异步 JSONL（`logs/unilogin-audit.log`），固定字段，事件仅 `ADMIN_CMD/TEMP_BAN/UNBAN/IDENTITY_CONFLICT/MIGRATION/PREMIUM_RENAME/PASSWORD_CHANGE/LOGOUT/REGISTER/RESTORE_FAILURE/SCHEMA_FAILURE`；1.6.4 的 actorUuid/targetUuid 恒 null。
- 保护（服务端）：命令/聊天拦截；tick 锚点回拉（位置/维度/朝向/motion/fallDistance/伤害/饥饿/氧气/使用物品/开容器）；`EntityInteract`、`AttackEntity`、`PlayerInteract`、`BreakEvent`、`LivingAttack/Hurt/Fall`、`EnderTeleport`、`ItemToss`、`EntityItemPickup`、`PlayerDrops`、`PlayerSleepInBed`、`PlayerOpenContainer` 取消/拒绝；挖放取消时 `Packet53BlockChange` 回写（限制见 VERIFICATION）。
- i18n：10 语种（en_us/de_de/es_es/fr_fr/ja_jp/ko_kr/pt_br/ru_ru/zh_cn/zh_tw），163 key parity；1.6.4 的短文案（guide/reminder/logout）在 en_us 按 UX 标准更新，其余语种保留等价译文并移除不再使用的 `guiButton` 占位。
- API：`io.github.codfish789.unilogin.api` 的 `UniLoginAPI`/事件/SPI 全量保留；1.6.4 事件 `playerId == null`、UUID 查询用虚拟 UUID、`AuthSource` 仅 OFFLINE/UNKNOWN、`registerPremiumVerifier` no-op；`isRegistered` 主线程抛 `IllegalStateException`、异步重载走认证池。

## Retrofit（2026-12-25，task-113）

按 main `docs/RETROFIT_CHECKLIST.md` 与 1.7.10-Forge task-96/98 / 1.20.1-Fabric 标准补齐（详见 `docs/VERIFICATION.md`「Retrofit（2026-12-25）」）：

- **i18n**：10 语种 **168 keys parity**（167 共享 UX keys + 本分支 `unilogin.error.unsupported_1_6_4`）；新增 `unilogin.reminder.title.*` / `subtitle.*` / `actionbar`（取自 1.7.10-Forge 10 语种译文）；subtitle 仅命令、无秒数；zh_cn actionbar 精确 `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`；`{seconds}`/`{attempts}`/`&6&l` 样式逐语种校验。
- **紧凑提醒（1.6.4 能力等价）**：`display=title` 默认时，每 10 s 发送 2 行聊天块 —— 第 1 行彩色 `[ Register ]`/`[ Login ]` + 仅命令 subtitle（`§` 颜色：金括弧、aqua 粗体标题、青色命令）；第 2 行 actionbar 文本 `Time left: Ns · Attempts left: N`（灰标签/金色粗体数字）。**这不是原生 title/actionbar**，没有客户端 HUD overlay，倒计时仅在每周期/错密/`/logout`/迟到 locale 时更新（**非每秒**），也没有像素渐变/`ClearTitles`。认证成功即停发；`/logout` 单条 + 立即重显 `[ Login ]`/新倒计时/Attempts 3；错密后立即用真实 remaining 重发（3→2→1）；迟到 `Packet204ClientInfo`（读取 `EntityPlayerMP.translator`，obf 字段 `jv/bN`）立即以新 locale 重发；hello / no-hello 同；`display=chat` 恢复 10 s 单行；`interval=0` 仅 guide；reload 后刷新锁定会话。
- **安全**：`GuardedNetServerHandler`（首 tick 替换 vanilla handler 并迁移状态/线程表）锁定 C2S allowlist：BlockDig/Place/UseEntity/WindowClick/CreativeSetSlot/EnchantItem/UpdateSign/Transaction/EntityAction/ClientCommand/Respawn/PlayerInput 一律丢弃，挖放触发 `Packet53BlockChange` resync；`OutboundFilter`（包装 `NetServerHandler.netManager`）给锁定玩家过滤非白名单聊天、其他 `player_info`、objectives/scores/display/teams；初始 locked 仅自己 Tab、0 meta；认证后恢复 PlayerList + Team(含成员) + Scoreboard(objective/display/score)；`/logout` **主动**发 display 清空 / score、objective、team 移除 / 其他玩家 `player_info` offline，再 login 恢复；`ConnectionGuard`（FML `IConnectionHandler.connectionReceived`）同名/大小写顶号在创建新玩家前拒绝、保留旧会话（锁定或已认证）；`/l /reg /cp /ul` 启动注册且受 gate/权限；chat `/login` 三次错密 → `ERR_TOO_MANY_ATTEMPTS` + disconnect；`/unregister`、`/unlogin forcelogin` 等保留。**限制**：没有 Netty 包级全局 guard，`PlayerInteractEvent` 等 Forge 事件仍作纵深；未认证移动由 vanilla anti-cheat / tick 锚点回拉（无 250ms 节流）；无 spectate/Tab header/BossBar（1.6.4 不存在）；死亡消息与 join/leave 同为 `Packet3Chat` 被过滤（join/leave/`say` 已 raw 验证，death 未单独触发）。
- **raw 回归（59 tests + 真 Java 8 服务器）**：`compact`（title 块/认证后停发/logout 重显/周期再发）、`compacthello`、`zh`（早 ClientInfo）、`late`（英文→中文三件套即时刷新）、`meta`（有状态：locked 仅自己+0 meta → auth 恢复 → logout 清零 → login 恢复；隐藏/显示 RCON `say`、join/leave；见 VERIFICATION 引用的 META 行）、`dup`（锁定/已认证旧会话保留 + 大小写变体被 kick + 离开后重连正常）、`alias`（/reg /cp /l 成功；/ul 经权限 gate 拒绝）、`fail3`（Attempts 3→2→1 + 踢出）、`protect`（锁定 dig/place/use 被 guard 拒绝并记日志、5 格跳跃被拉回；认证后同一 dig 放行且无拒绝日志）、`timeout`（配置 12 s 的覆盖测试：`Login timed out (12s)`）、`watch`（`display=chat` 单行、`interval=0` 无提醒）。

## 文档

- [`CONTRACT.md`](CONTRACT.md) — 分支契约声明（基线 `main@406c08b`，Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0）
- [`docs/contracts/`](docs/contracts/) — 冻结契约副本（含 `protocol-vectors.json`）
- [`docs/UX_STANDARD.md`](docs/UX_STANDARD.md) — 统一体验标准（与 main 最新逐字节一致）；1.6.4 适配状态见 VERIFICATION §8 与「Retrofit（2026-12-25）」
- [`docs/RETROFIT_CHECKLIST.md`](docs/RETROFIT_CHECKLIST.md) — Retrofit 统一清单（main 副本）
- [`docs/VERIFICATION.md`](docs/VERIFICATION.md) — 真实构建/测试/服务端/E2E/审计/停服证据与**未验证/未实现项**
- [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) — 打包第三方库与许可

## 许可

UniLogin 采用 MITNC-1.0，完整原文见 [`LICENSE`](LICENSE)。作者：Codfish789 <codfish@codfish.top>。
