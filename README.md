# UniLogin — Minecraft 1.16.5 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定（默认 `lockdown`，可选 `void` 空维度隔离），只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256 哈希保存在服务端，传输提交使用一次性 nonce + RSA-2048 OAEP-SHA-256 + AES-128-GCM。本分支产出 **Universal Jar**（dedicated server 与可选客户端共用同一份 jar）。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `1.16.5-Fabric`（独立 orphan 历史；不得与其它分支 merge/rebase） |
| Minecraft / 加载器 | `1.16.5` / Fabric Loader `0.16.14` + Fabric API `0.42.0+1.16` |
| 构建工具链 | Gradle `8.8`（wrapper 入库）、Fabric Loom `1.7.4`、Yarn `1.16.5+build.10`、构建 JDK 17 |
| 字节码目标 | Java 8 / class major **52** |
| Spec / Protocol / Schema / API | `1.0` / `1` / `1` / `1.0.0`（冻结基线 `406c08b`，见 `docs/contracts/`） |
| UX 增补 | `docs/UX_STANDARD.md`（本分支副本；新增配置/界面/提醒/隔离规则） |
| Mod 版本 / Mod ID / groupId | `1.0.0` / `unilogin` / `io.github.codfish789` |
| 产物 | `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar`（唯一交付 jar；不 shade Minecraft / Fabric API） |
| 许可 | MITNC-1.0（`LICENSE`，SPDX: `LicenseRef-MITNC-1.0`） |

## 构建

```bash
# Windows（推荐；JAVA_HOME 指向 JDK 17，Gradle 8.8 wrapper 运行在 JDK 17 上）
set JAVA_HOME=C:\Program Files\Java\jdk-17.0.20.1
.\gradlew.bat clean build
# Linux/macOS
JAVA_HOME=/path/to/jdk-17 ./gradlew clean build
```

- 产物仅 `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar`；`./gradlew test` 运行纯 JVM JUnit 5 测试（密码/BCrypt-SHA256 KAT、协议向量、RSA/AES-GCM、nonce 防重放、SQLite WAL/写队列/恢复、配置、i18n、隔离策略、`ChatFx` 1.16.5 回归等）。
- 首次构建需访问 Maven Central 与 `https://maven.fabricmc.net/`（可用代理，例如 `-Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7897` 写入 `~/.gradle/gradle.properties`）。
- Minecraft/Fabric API/Fabric Loader 由运行环境提供；SQLite JDBC、MySQL/MariaDB/PostgreSQL/H2 驱动、HikariCP、BCrypt 以**扁平化**方式打入主 jar 根目录（1.16.5 Fabric Loader 对普通线程的嵌套 jar 类加载不可靠；这也是为什么 jar 较大）并在 `docs/VERIFICATION.md` 中记录。
- 目标 Java 8：源码避免 Java 9+ 语法/API（`J8` 兼容辅助类）；Gradle 以 JDK 17 运行、`--release 8` 编译。实测服务器以 JDK 17 运行通过；Java 8 运行时未单独实测（见 VERIFICATION）。

## 安装

- **服务端**：安装 Fabric Loader `0.16.14`（1.16.5），把 `UniLogin-1.0.0-1.16.5-Fabric.jar` 与 **Fabric API 0.42.0+1.16** 放进 `mods/`。
  - 重要（1.16.5）：Fabric API `0.42.0+1.16` 在 Maven 上拆分为模块；`fabric-api-0.42.0+1.16.jar` 只是 id 为 `fabric` 的核心壳。真实运行时需要该核心壳 **加上** `fabric-api-base`、`fabric-command-api-v1`、`fabric-networking-api-v1`、`fabric-lifecycle-events-v1`、`fabric-entity-events-v1`、`fabric-events-interaction-v0`、`fabric-resource-loader-v0` 等 45 个模块 jar（从官方 Fabric API 1.16 发行包或 Maven 模块获取，放入 `mods/`）。本分支 `fabric.mod.json` 因此声明依赖 `"fabric": "*"`。构建/验证时所用模块清单见 `docs/VERIFICATION.md`。
  - 首次启动生成 `config/unilogin/config.json`、SQLite 数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`。
- **客户端（可选）**：把同一 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认弹出登录 GUI；不安装时玩家用聊天命令认证。客户端只保存 `config/unilogin/client.json`（`lastUiMode`、`keybind`），绝不保存密码/令牌。
- **纯原版/无客户端路径**：完全可用；服务端在宽限后发送聊天指引，支持 `/register`、`/login`、`/changepassword`、`/logout`、`/login gui` 等。

## 功能概览

- **安全/账号核心**：密码白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`、长度 6–64（上限可配至 128，下限不低于 6）、不静默 trim；BCrypt-SHA256 `$unilogin$bcrypt-sha256$12$…`（cost 12，自动升级）；注册/登录/改密/登出/注销（默认禁用，可配）；账号临时封禁（默认开启，5 次/10 分钟 → 15 分钟；本会话 3 次错密即踢）、IP 维度默认关闭；单 IP 注册限制；IP 免密会话默认关闭、代理默认保守（仅显式 `trustedProxies`）；防顶号；在线模式/LAN 默认；TrueUUID 反射软集成 + `PremiumVerifier` SPI，默认保守。
- **协议**：`unilogin:auth` 原始 custom payload；线上字节 = `[discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | type | fields)`，与冻结 Protocol 1 向量一致。RSA-2048 OAEP-SHA-256（显式 MGF1-SHA-256）+ AES-128-GCM（AAD=`unilogin:auth:v1`||requestId）；一次性 nonce 原子消费与轮换；单在途请求锁、最小提交间隔、有界异步池。
- **存储**：SQLite（默认）WAL + 写串行队列 + 只读连接、停服排空/checkpoint；MySQL/MariaDB/PostgreSQL/H2 代码路径；Fail-Closed；`pending_restore` 崩溃恢复。
- **管理员**：`/unilogin register|unregister|changepassword|forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`（OP4；`help` 公开，管理子命令需要权限），别名 `l/reg/cp/ul`；审计 JSONL 脱敏，认证命令日志抑制。
- **10 语种**：`en_us`、`zh_cn`、`zh_tw`、`ja_jp`、`ko_kr`、`de_de`、`es_es`、`fr_fr`、`pt_br`、`ru_ru`（服务端 `assets/unilogin/i18n/` 与客户端 `assets/unilogin/lang/`，key parity 测试）；玩家客户端语言经 `ClientSettingsC2SPacket` 读取。

### 统一 UX 标准（本分支已实现）

- **登录 GUI**（可选客户端）：标题仅为 Register / Login；无产品大标题/旧副标题；每个密码框右侧独立眼睛图标按钮（代码绘制，无文字，tooltip/无障碍名保留 Show/Hide password）；Time left 与 Attempts left 位于输入框下、主按钮上；倒计时按真实 `authDeadline`（Challenge 轮换不重置）；`Attempts left` 仅 Login 表单且来自服务端真实剩余次数；本地校验不扣次数；854×480 小窗自适应；Esc 不可关闭；GUI 模式 `/logout` 直接重开 GUI。
- **提醒**：默认 `chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`。初始 guide 始终仅 1 条短聊天消息（未注册只提 `/register`；已注册提 `/login` + 可点击 `[Window login]`）；`title` 模式显示常驻彩色 `[ Register ]`/`[ Login ]`（逐字 teal→violet 渐变 + 强调色方括号）+ 副标题命令/每秒倒计时（`· 49s`），认证/打开 GUI/断开/切 `chat`/interval=0 时清除；`chat` 模式每 10 秒一条单行短提醒、无 title；`interval=0` 仅初始 guide。`/logout` CHAT 模式仅一条 `Logged out. [Window login]`；成功确认一行绿字。
- **未认证保护**：客户端本地封锁（`MinecraftClientMixin`、`ClientPlayerInteractionManagerMixin`，不预测挖/放/攻击/使用/交互）；服务端取消 `PlayerAction`/`Interact`/容器/创造物品/命令/补全/聊天等并回发 `BlockUpdateS2CPacket` 与背包同步（ghost 保护）；移动包取消 + tick 拉回/归零速度/火/氧气/饥饿/仇恨/载具/容器；认证后解锁。1.16.5 无签名聊天，聊天与命令共用 `onGameMessage`，在 HEAD 取消（不改写消息）。
- **两种隔离**（`protocol.isolationMode`，默认 `lockdown`）：
  - `lockdown`：留在主世界原位置，可见地图，按上一条保护；
  - `void`：自定义空维度 `unilogin:void`（1.16.5 纯数据 JSON：`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`，`minecraft:flat` + `minecraft:the_void` + 空 layers + 空 structures），未认证玩家保存返回锚点/原 gamemode 后切 **SPECTATOR** 并传送到按 UUID 分散（512 格）的虚空点，标题/聊天/命令照常；认证成功（命令/AuthSubmit）恢复原 gamemode 并回到原维度/位置；`/logout` 重新进入 void；`/login gui` 时仍在 void，成功后返回；超时/踢出/断开前恢复原位，重连若发现 playerdata 落在 void 则先回主世界安全出生点；与 `pending_restore`/`safeSpawn`/`inventoryBackup` 的组合未实测（默认关闭）。
- 其它配置键、默认值与语义以 `docs/contracts/RUNTIME.md` 与 `docs/UX_STANDARD.md` 为准；生成配置含 `chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`isolationMode="lockdown"`。

## 命令

- 玩家：`/register <password> <confirm>`、`/login <password>`、`/login gui`（别名 `l`）、`/logout`、`/changepassword <old> <new>`（`cp`）、`/unregister <password>`（默认关闭）。
- 管理（OP4）：`/unilogin register|unregister|changepassword|forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`（别名 `ul`）。`/unilogin reload` 使配置/语言/审计设置对新会话/下一提醒周期生效（`isolationMode` 对新加入或重锁会话生效）。
- 默认别名：`login=l`、`register=reg`、`changepassword=cp`、`unilogin=ul`。

## 文档

- `CONTRACT.md`：本分支对 Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 的声明与偏差。
- `docs/contracts/`：冻结契约副本（`CONTRACT.md`、`PROTOCOL.md`、`SCHEMA.md`、`API.md`、`RUNTIME.md`、`I18N_KEYS.md`、`protocol-vectors.json`）。
- `docs/UX_STANDARD.md`：统一 UX 标准副本。
- `docs/VERIFICATION.md`：**真实**构建/测试/服务端/raw E2E 证据、命令、jar SHA-256、未验证项与限制。
- `e2e/`：本分支 raw 协议/命令 E2E 客户端、RCON 小工具与字节码链接审计脚本（可复现）。

## 1.16.5 适配说明（重要）

1. **Fabric 网络**：1.16.5 无 payload codec；使用 `ServerPlayNetworking`/`ClientPlayNetworking` 收发原始 `PacketByteBuf`（内容即统一 wire 字节）。
2. **Fabric API 模块化**：见上“安装”；`fabric.mod.json` 依赖 `"fabric": "*"`（1.16.5 的 Fabric API 核心 mod id），不声明 `fabric-api`。
3. **1.16.5 dedicated server 精简类导致的映射差异**（已修复并由字节码链接审计验证）：
   - `Formatting.byCode(char)` 与 `Style.withUnderline(Boolean)` 是 client-only 方法，专用服务端 jar 中不存在 → `ChatFx` 使用本地 `&` 色码表，下划线用 `Style.withFormatting(Formatting.UNDERLINE)`；
   - `HungerManager.setSaturationLevel(float)` 在专用服务端 jar 中缺失 → 保护 tick 保持饱食度 20（不强制饱和值），仍防饥饿伤害；
   - 其余所有 `net.minecraft` 引用均在专用服务端 intermediary jar 中解析通过（`e2e/audit_server_links.py`）。
4. **void 维度**：1.16.5 使用 `dimension` + `dimension_type` 数据 JSON；flat `settings` 必须包含 `"structures": {"structures": {}}`，否则日志报 `WorldGenSettings: No key structures` 且维度不加载。本分支已实测 `unilogin:void` 加载（RCON `execute in unilogin:void`、`setblock`、真实玩家 SPECTATOR 传送）。
5. **未验证项**：本轮未运行真实 Minecraft 1.16.5 客户端（GUI 视觉/眼睛按钮/本地 ghost 封锁/小窗仅经编译、静态审计与单元测试；raw 客户端验证了协议/命令/title/chat/void）。详见 `docs/VERIFICATION.md`。

## 许可与作者

- 作者：Codfish789 <codfish@codfish.top>
- 许可：MITNC-1.0，完整原文见 `LICENSE`。
