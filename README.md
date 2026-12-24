# UniLogin — Minecraft 1.16.5 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，默认隔离为 **`void`** —— 传送到纯 datapack 空维度 `unilogin:void`、SPECTATOR 且**完全不能移动**（2b2t 等待服式；显式 `lockdown` 仍可选），只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256 哈希保存在服务端，传输提交使用一次性 nonce + RSA-2048 OAEP-SHA-256 + AES-128-GCM。本分支产出 **Universal Jar**（dedicated server 与可选客户端共用同一份 jar）。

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

- 产物仅 `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar`；`./gradlew test` 运行 15 个套件 / **90 tests** 的纯 JVM JUnit 5 测试（密码/BCrypt-SHA256 KAT、协议向量、RSA/AES-GCM、nonce 防重放、SQLite WAL/写队列/恢复、配置、i18n 167 keys、隔离策略、**task-107 安全策略/反射核对**：45 个 C2S handler allow/deny、46+8 个 S2C 类、Mixin `@Inject` 覆盖、`ChatFx` 1.16.5 回归等）。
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

### 统一 UX 标准（本分支已实现；2026-12-25 retrofit task-107）

- **登录 GUI**（可选客户端）：标题仅为 Register / Login；无产品大标题/旧副标题；每个密码框右侧独立眼睛图标按钮（代码绘制，无文字，tooltip/无障碍名保留 Show/Hide password）；Time left 与 Attempts left 位于输入框下、主按钮上；倒计时按真实 `authDeadline`（Challenge 轮换不重置）；`Attempts left` 仅 Login 表单且来自服务端真实剩余次数；本地校验不扣次数；854×480 小窗自适应；Esc 不可关闭；GUI 模式 `/logout` 直接重开 GUI。
- **提醒（actionbar / i18n）**：默认 `chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`。初始 guide 始终仅 1 条短聊天消息（未注册只提 `/register`；已注册提 `/login` + 可点击 `[Window login]`；无 hello 玩家为单行 `/login` 用法提示）。`title` 模式：常驻彩色 `[ Register ]`/`[ Login ]` + 副标题**只放命令**（`/register <password> <confirm>` / `/login <password>`，10 语种无秒数）+ 快捷栏上方 **actionbar** 显示 `Time left: {seconds}s · Attempts left: {attempts}`（独立 key `unilogin.reminder.actionbar`，10 语种 **167 keys parity**；标签灰、数字金 bold、中点深灰；每秒递减；Attempts 为服务端真实 `remainingAttempts` 3→2→1 并在错密后即时刷新）；认证成功/打开 GUI/`/login gui`/切 `chat`/interval=0/踢出断开时 `ClearTitles` + 空 actionbar（踢出前先 Clear+空 actionbar，再 Kick/Disconnect；`isolationVoidDisconnecting` drain 窗口放行）；迟到或切换 `ClientSettings` locale 时即时重发 title+subtitle+actionbar 三件套（不重置 deadline/attempts、不重复 guide；`hello` 与 no-hello 路径都生效）；`chat` 模式每 10 秒一条单行短提醒、无 title；`interval=0` 仅初始 guide。`/logout` CHAT 模式仅一条 `Logged out. [Window login]`；成功确认一行绿字。1.16.5 无 `OverlayMessageS2CPacket`，actionbar 用 `TitleS2CPacket(Action.ACTIONBAR, Text)`，清空用 `Clear` + 空 actionbar。
- **未认证保护**：客户端本地移动锁（新增 `ClientPlayerEntityMixin`：`tickMovement` 的 HEAD + `Input.tick(Z)V` AFTER + TAIL 三处清输入/速度/潜行/疾跑，保留鼠标视角与 GUI/聊天键盘）+ 既有 `MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin`；服务端取消 `PlayerAction`/`Interact`/容器/创造物品/命令/补全/聊天等并回发 `BlockUpdateS2CPacket` 与背包同步（ghost 保护）；tick 拉回 + 火/氧气/饥饿/仇恨/载具/容器；认证后解锁。1.16.5 无签名聊天，聊天与命令共用 `onGameMessage`，在 HEAD 取消（不改写消息）。
- **两种隔离**（`protocol.isolationMode`，默认 **`void`**；缺失/非法回退 `void`+WARN；显式 `lockdown` 可选；`safeSpawn`/`inventoryBackup` 与 void 同开时回退 lockdown+WARN，默认关闭）：
  - `lockdown`：留在主世界原位置，可见地图，按上一条保护（显式可选旧模式）；
  - `void`（默认，2b2t 等待服式）：纯 datapack `unilogin:void`（`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`，`minecraft:flat` + `minecraft:the_void` + 空 layers + 空 structures；无 Java 维度注册）；未认证/未注册/`/logout` 重锁玩家保存返回锚点/原 gamemode 后切 **SPECTATOR** 并传送到按 UUID 分散（512 格）的虚空点；**移动完全冻结**：服务端 `onMovePacket` 无 250ms 节流，任何位置包立即 `requestTeleport` 回 anchor，tick 每 tick 以 `1e-4` 检查并把 `/tp`/`/execute` 跨维等立即拉回（清速度/fall/onGround）；look-only 包放行且锚点朝向同步（拉回不重置视角）；`ClientPlayerEntityMixin` 清键盘输入；认证成功回原世界原位/原 gamemode 后可正常移动；`/logout` 再入 void 再冻结；`/login gui` 期间仍在 void 固定；超时/踢出/断开先发本地化 Disconnect，再服务端恢复原位（playerdata 不落 void）。
- **安全修复（task-76/81/82/91）**：① **C2S 最小 allowlist**：6 个允许（聊天/命令、ClientSettings、CustomPayload、KeepAlive、命令补全、TeleportConfirm），其余 **39 个 1.16.5 Play handler 全部 HEAD cancel**（含 `onSpectatorTeleport`）；`IsolationSecurityReflectionTest` 反射真实 handler 并核对清单与 `@Inject` 存在。② **join 窗口**：pre-void 出站过滤 46 类世界数据，使新玩家与已注册重连在 void respawn 前 **0 overworld chunk/light/spawn_entity/position**；void 全程隐藏其他玩家 PlayerList（仅自己）、Team/Scoreboard/BossBar/Tab header-footer、其他玩家聊天/join-leave/death；1.16.5 晚到的 overworld `spawn_position`/`world_border` 在锁定期间一并丢弃、认证后重发（`LockedPacketFilter` + `GameMessageS2CPacketAccessor`/`PlayerListS2CPacketAccessor` 字段访问）。③ **同名顶号**：`ServerLoginNetworkHandler.acceptPlayer` HEAD 前置拒绝同名（大小写不敏感）/同 UUID 新连接，旧会话保留，新连接收到**登录阶段**本地化 `alreadyOnline` 文本；正常重连不误伤。④ **别名**：在 `onServerStarted` 后补注册 `/l /reg /cp /ul`（locked/auth 均正确受 gate/权限）。⑤ **元数据隐藏/恢复/清除**：认证成功（`/register`、`/login`、GUI、AuthSubmit）恢复完整 PlayerList + Team（`TeamS2CPacket(team, 0)`）+ Scoreboard（`createChangePackets`：objective/display/score）+ viewer BossBar（直接 `BossBarS2CPacket(ADD, bar)`，不依赖对已在线玩家 no-op 的 `BossBarManager.onPlayerConnect`）+ spawn_position/world_border；`/logout` 重锁**主动清除**客户端已收到的 Team（remove）、Scoreboard（score remove + objective remove + 19 display slot 置空）、viewer BossBar（REMOVE）并 `PlayerList(REMOVE_PLAYER, others)`，服务端状态保留，再 `/login` 恢复。
- 其它配置键、默认值与语义以 `docs/contracts/RUNTIME.md` 与 `docs/UX_STANDARD.md`（本分支副本与 main 最新逐字节一致）为准；生成配置含 `chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`isolationMode="void"`。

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
2. **Fabric API 模块化**：见上“安装”；`fabric.mod.json` 依赖 `"fabric": "*"`（1.16.5 的 Fabric API 核心 mod id），不声明 `fabric-api`。Fabric 的 `ServerPlayConnectionEvents.JOIN` 在 `PlayerManager.onPlayerConnect` 早期触发，会话建立后覆盖 join 全窗口；`onServerStarted` 时补注册配置别名。
3. **1.16.5 dedicated server 精简类导致的映射差异**（已修复并审计/实测）：
   - `Formatting.byCode(char)` 与 `Style.withUnderline(Boolean)` 是 client-only 方法，专用服务端 jar 中不存在 → `ChatFx` 使用本地 `&` 色码表，下划线用 `Style.withFormatting(Formatting.UNDERLINE)`；
   - `HungerManager.setSaturationLevel(float)` 在专用服务端 jar 中缺失 → 保护 tick 保持饱食度 20（不强制饱和值），仍防饥饿伤害；
   - **task-107 新发现**：专用服务端 jar 还缺少只有客户端处理器使用的 getter —— `GameMessageS2CPacket.getMessage()/getLocation()/getSender()`、`PlayerListS2CPacket.getEntries()/getAction()`（合并 named jar 有，所以能编译、单测也过；生产 remapped jar 调用会抛 `NoSuchMethodError`，被过滤器 catch 吞掉后导致他人聊天/PlayerList 泄漏）。新增 `GameMessageS2CPacketAccessor`、`PlayerListS2CPacketAccessor` Mixin 直接读服务端存在的字段（`message/location/sender`、`action/entries`），单测运行时回退命名 getter；`IsolationSecurityReflectionTest` 断言这些字段存在。
   - `ClientConnection.disconnect(Text)` 在 **login 阶段**发送的是 play 的 `DisconnectS2CPacket`（登录客户端收不到有效本地化文本）；重复登录拒绝改用 `ServerLoginNetworkHandler.disconnect(Text)`（先发 `LoginDisconnectS2CPacket` 再关连接）。
   - 1.16.5 `ServerPlayNetworkHandler.tick()` 的 “floating too long” 反飞检查使用 `onPlayerMove` 时缓存的 `floating` 标志；锁定玩家移动包被 HEAD cancel 后不会重算，若锁定前/移动至空中该标志为 true（如 `/logout` 时跳起、或 raw 位置包越过空气），约 4 秒后即使在 SPECTATOR void 也会被 `multiplayer.disconnect.flying` 踢。`ServerPlayNetworkHandlerMixin.tick()` HEAD 在锁定期间清 `floating/floatingTicks`（认证后恢复 vanilla 行为）。
   - **踢出顺序**：`disconnect()` 先发本地化 Disconnect 文本，再服务端恢复 gamemode/位置。若先 restore，会发送 Respawn/PositionLook，客户端的 `TeleportConfirm` 与关闭中的连接竞争会造成 `ECONNRESET` 吞掉本地化踢出原因（no-hello `/login` 第 3 次错密 raw 实测）；PlayerData 仍在移除前恢复，不落 void。
   - 最终 jar 的字节码审计（`e2e/audit_bytecode_links.py`，合并 client+server intermediary）：**143 own classes / 122 MC owners / 0 missing**；`e2e/audit_server_links.py` 中未解析 owner 仅为 8 个 client-only 类（`ClientPlayerEntity`/`MinecraftClient` 等，专用服务端本就没有，属预期），服务端路径无 missing。
4. **void 维度**：1.16.5 使用 `dimension` + `dimension_type` 数据 JSON；flat `settings` 必须包含 `"structures": {"structures": {}}`，否则日志报 `WorldGenSettings: No key structures` 且维度不加载。本分支已实测 `unilogin:void` 加载（RCON、真实玩家 SPECTATOR 传送、UUID 固定点坐标与 17³ 空域）。
5. **未验证项**：本轮未运行真实 Minecraft 1.16.5 客户端（GUI 视觉/眼睛按钮/10 语种渲染/本地键盘冻结 `Input.tick` AFTER `maxDev=0.00`/真实客户端 `/logout` 清除视觉仅经编译、Mixin AP 零警告、字节码目标核对与 raw 服务端 clamp；raw 客户端验证了协议/命令/actionbar/title/chat/void 冻结/安全/有状态 meta）。详见 `docs/VERIFICATION.md`。

## 许可与作者

- 作者：Codfish789 <codfish@codfish.top>
- 许可：MITNC-1.0，完整原文见 `LICENSE`。
