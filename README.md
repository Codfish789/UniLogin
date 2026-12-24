# UniLogin — Minecraft 1.6.4 / Forge

UniLogin 是面向离线模式服务器的登录/注册认证 Mod。本分支是 **Minecraft 1.6.4 + Forge 9.11.1.1345** 的独立 orphan 实现，产出单一 Universal Jar：

```
build/libs/UniLogin-1.0.0-1.6.4-Forge.jar
```

> **当前状态（2026-12-24）**：可复现构建（`./gradlew clean build`，57 tests）与真实 Forge 1.6.4 Dedicated Server 启动已通过；**纯原版聊天命令路径**与 **Protocol 1 `unilogin` 通道**（Challenge/ClientHello/AuthSubmit/AuthResult、错密计数、重放拒绝、限流）经独立 raw 1.6.4 协议客户端 E2E 实测；SQLite WAL、审计、管理员命令、干净停服已实测。**客户端 GUI、Title 提醒、`void` 隔离、TrueUUID/premium 在 1.6.4 不可行或未实现**，逐项见 [`docs/VERIFICATION.md`](docs/VERIFICATION.md) §8–§9。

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
| 提醒 | 无 Title/Actionbar/ClickEvent：`protocol.chatReminderDisplay=title` 明确 WARN 后降级每 10 s 聊天短提醒（含 `(Ns)` 倒计时）；`chat` 等效；`0` 关闭周期提醒 |
| 隔离 | 默认 `lockdown`（锚点回拉 + Forge 事件取消 + tick 保护）；`isolationMode=void` 未实现：配置接受、运行时 WARN 并退回 `lockdown` |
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

## 文档

- [`CONTRACT.md`](CONTRACT.md) — 分支契约声明（基线 `main@406c08b`，Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0）
- [`docs/contracts/`](docs/contracts/) — 冻结契约副本（含 `protocol-vectors.json`）
- [`docs/UX_STANDARD.md`](docs/UX_STANDARD.md) — 统一体验标准；1.6.4 适配状态见 VERIFICATION §8
- [`docs/VERIFICATION.md`](docs/VERIFICATION.md) — 真实构建/测试/服务端/E2E/审计/停服证据与**未验证/未实现项**
- [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) — 打包第三方库与许可

## 许可

UniLogin 采用 MITNC-1.0，完整原文见 [`LICENSE`](LICENSE)。作者：Codfish789 <codfish@codfish.top>。
