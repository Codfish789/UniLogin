# UniLogin — 1.20.1 NeoForge

UniLogin 是一个服务端权威的登录/注册 Mod：强制未登录保护、密码认证（BCrypt-SHA256）、
GUI 加密信封（RSA-2048 OAEP-SHA-256 + AES-128-GCM）与纯原版可用的聊天命令登录双模。
本分支是 **Minecraft 1.20.1 + NeoForge 47.1.x** 的 Universal Jar（服务端与可选客户端同一产物）。
2026-12-24 起已移植统一 UX 标准（与 1.20.1-Fabric/Forge 对齐）：持久渐变标题/副标题倒计时
（或聊天单行提醒、或关闭）、AuthMe 风格登录 GUI（独立眼睛按钮、真实 Time left / Attempts left、
854×480 小窗自适应）、`/logout` 单条可点击 `[Window login]`、未认证交互客户端+服务端双重锁定与
权威方块重同步（无 ghost 洞）、可选 `unilogin:void` 隔离维度；详见 `docs/VERIFICATION.md` §12。

## 版本四元组

| 项 | 值 |
| --- | --- |
| 分支 | `1.20.1-NeoForge`（orphan，独立历史） |
| 支撑版本 | MC 1.20.1 · NeoForge 47.1.106 · Java 17（major 61） |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 通道 | `unilogin:auth` |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar`（唯一 Universal Jar） |
| 许可证 | MITNC-1.0（`LICENSE` 全文） |

## 构建

要求：JDK 17（`JAVA_HOME`）、Gradle Wrapper 8.14.9。首次构建会由 ModDevGradle legacyforge 下载
NeoForge 47.1.106 与 Minecraft 1.20.1 并做 NFRT 反编译/重编译（约为 1–3 分钟，产物缓存在 Gradle 缓存中）。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat clean build
```

产物：`build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar`（字节码 Java 17；内含 SQLite/H2/MySQL/MariaDB/PostgreSQL
驱动与 JBCrypt）。`gradle.properties` 中已固定 `neoForge.neoFormRuntime.useEclipseCompiler=true`：
本机 JDK 21 的 javac 在 NFRT 的 `recompile` 步骤会崩溃（0xC0000005），NFRT 强制使用 Java 21 工具链且不受
`JAVA_HOME` 影响；改用 Eclipse 编译器后构建可复现（详见 `docs/VERIFICATION.md`）。

自动化测试：`.\gradlew.bat test`。Dedicated server smoke：`.\gradlew.bat runServer`（首次需在 `run/` 写入
`eula=true`；`run/` 已被 `.gitignore` 排除）。

## 安装与使用

1. 将 `UniLogin-1.0.0-1.20.1-NeoForge.jar` 放入服务端 `mods/` 并启动（需 NeoForge 47.1.x for 1.20.1）。
2. 首次启动生成 `config/unilogin/config.json`（默认安全值见契约 `RUNTIME.md`）；数据库默认
   `config/unilogin/unilogin.db`（SQLite，WAL）。
3. 纯原版客户端可直接连接：宽限约 2 秒后收到本地化聊天指引（或持久标题/副标题提醒，取决于
   `protocol.chatReminderDisplay`），用 `/register <密码> <确认密码>`、`/login <密码>` 完成认证；
   `/login gui` 对兼容客户端重发登录界面。
4. 可选：客户端同时安装本 jar。服务端下发 Challenge 后弹出模态登录/注册 GUI（标题仅
   Register/Login；每个密码框配独立眼睛显示/隐藏按钮；输入框下方显示 Time left 与仅 LOGIN 的
   Attempts left，采用真实服务端计数；Esc 不可关闭；854×480 小窗自适应），通过 `unilogin:auth`
   提交 AES-GCM 加密信封；`/login gui` 可重开。`/logout` 对兼容 CHAT 客户端只发一条
   `Logged out. [Window login]`（点击直接重开 GUI），GUI 模式直接重开登录界面。
   客户端在认证完成前还会在本地拒绝挖/放/攻击/交互预测（与服务端包层拦截 + 方块重同步配合）。
5. 可选隔离模式：`protocol.isolationMode` 默认 `lockdown`（原地锁定+锚点拉回）；设为 `void` 时
   未认证玩家以 SPECTATOR 隔离在 `unilogin:void` 的每 UUID 独立点位（512 格网格、y=100），
   认证/超时/踢出/断开前恢复到原维度、位置与游戏模式。`void` 需 `protection.safeSpawn=false`、
   `protection.inventoryBackup=false`，否则自动回退 `lockdown` 并 WARN。
6. 提醒相关配置：`protocol.chatReminderDisplay=title|chat`（默认 `title`）；
   `protocol.chatReminderIntervalSeconds`（默认 10，`0` 关闭周期提醒、仅首条引导）。
7. 管理员命令：`/unilogin help`（`/ul` 别名），默认 OP4；见 `RUNTIME.md` §6。

## 安全边界（摘要）

- 密码只存于服务端：`Base64(SHA-256(UTF-8(password)))` 预哈希后做 BCrypt（cost 默认 12），存储串带
  `$unilogin$bcrypt-sha256$` 前缀；日志/审计/API 永不包含明文、预哈希、哈希、盐、nonce 或私钥。
- GUI 提交信封：RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM；AAD = `unilogin:auth:v1` ‖ requestId；
  nonce 一次性原子消费；单在途锁 + 750ms 提交冷却 + 每连接失败上限。
- 该协议防被动窃听、重放与篡改，**不认证服务端身份、不防主动 MITM**；需要时请配合外层 TLS/隧道。
- 聊天命令路径（`/login <密码>`）为原版明文命令，服务端做控制台/日志脱敏，但不提供传输加密。
- 未登录玩家全维度锁定：移动/传送/交互/容器/背包/伤害/饥饿/氧气/聊天/命令与 Tab 补全；交互
  在服务端包层取消并向动作客户端重同步权威方块/背包，客户端 `MultiPlayerGameModeMixin` 在
  Challenge 后到认证前拒绝本地预测（服务端/客户端 Mixin 分侧门禁，物理客户端不再触发
  `MixinTargetAlreadyLoadedException`）；数据库存储故障 Fail-Closed。平台能力边界与未验证项
  诚实记录在 `docs/VERIFICATION.md`。

## 契约与文档

- 契约副本：[docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md)、[PROTOCOL.md](docs/contracts/PROTOCOL.md)、
  [SCHEMA.md](docs/contracts/SCHEMA.md)、[API.md](docs/contracts/API.md)、[RUNTIME.md](docs/contracts/RUNTIME.md)、
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md)、[protocol-vectors.json](docs/contracts/protocol-vectors.json)。
- 分支契约声明：[CONTRACT.md](CONTRACT.md)；验收基线：[docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)。
- 真实验证记录：[docs/VERIFICATION.md](docs/VERIFICATION.md)。
- 统一 UX 标准实现与 E2E/真实 dev 客户端 smoke：`docs/VERIFICATION.md` §12（109 tests；GUI 视觉因
  CUA 不可用未截图，明确标注未验证）。
- 公共 API 包：`io.github.codfish789.unilogin.api`（`UniLoginAPI`、枚举、事件、`spi.PremiumVerifier`）。

## 许可证

MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），完整原文见 [LICENSE](LICENSE)。作者：Codfish789 &lt;codfish@codfish.top&gt;。
