# UniLogin — Minecraft 1.21.11 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被隔离
（2026-12-25 标准：**默认 `void` 空维度 + SPECTATOR + 完全冻结**，2b2t 等待服风格），只能通过聊天
命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256 哈希保存在服务端，
传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是 `1.21.11-Fabric` 的
**Universal Jar**（专用服务端 + 可选客户端同一份 jar）。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `1.21.11-Fabric`（独立 orphan 分支，无共同历史） |
| Minecraft / 加载器 | `1.21.11` / Fabric Loader 0.20.1 + Fabric API 0.141.7+1.21.11 |
| Spec / Protocol / Schema / API | 1.0 / 1 / 1 / 1.0.0（`io.github.codfish789.unilogin.api`） |
| Mod Version / ID / groupId | 1.0.0 / `unilogin` / `io.github.codfish789` |
| 体验增补规范 | main 最新 `docs/UX_STANDARD.md`（2026-12-25 默认 void + actionbar 版；副本与 main 逐字节一致）与 `docs/RETROFIT_CHECKLIST.md`（副本） |
| 产物 | `build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar`（唯一 Universal Jar，Java 21 / major 65） |
| 最终候选 | 21,801,944 B，SHA-256 `18fe5168cc7c956273d47353f543c7fde4889f36044dddc37a09798ac27f8ddd` |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 工具链与构建

环境：Gradle 9.9.4 wrapper（`gradlew`/`gradlew.bat`/`gradle/wrapper` 入库）、Fabric Loom 1.20.2
（要求 Gradle 9.9.x + JVM 25 运行 Gradle）、Minecraft 1.21.11、Yarn `1.21.11+build.6`（v2）、
Fabric Loader 0.20.1、Fabric API `0.141.7+1.21.11`；编译 toolchain 21 / `--release 21`（Java 21，
major 65）。Gradle 自身运行在 JDK 25（`C:\Program Files\Java\jdk-25.0.4.1`）；Minecraft 1.21.11
生产服务端用 JDK 21 运行。首次构建需要访问 Maven Central、Gradle 分发站点与
`https://maven.fabricmc.net/`（本机 `~/.gradle/gradle.properties` 已配置代理 `127.0.0.1:7897`）。
仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build（JAVA_HOME 指向 JDK 25）
```

- 产物：`build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar`（唯一交付 jar；`remapJar` 为最终 Universal
  Jar）。字节码 major 65（Java 21），不 shade Minecraft / Fabric API / Fabric Loader。
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5，13 套 **85 tests**：密码/BCrypt-SHA256 KAT、协议
  编解码与向量、RSA/AES 加密、nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置、i18n、命令
  与审计脱敏、UX 策略 `ClientViewPolicy`/`ReminderStyle`、隔离策略 `IsolationPolicy`/`IsolationSecurityPolicy` 等）。
- Fabric API、Minecraft 与 Fabric Loader 由运行环境提供，不内嵌；SQLite JDBC、MySQL/MariaDB/
  PostgreSQL/H2 驱动、HikariCP 与 BCrypt 全部 **flat** 进主 jar 根，不依赖 Fabric 嵌套 jar。
- **1.21.11 网络**：`CustomPayload` + `PayloadTypeRegistry.playC2S()/playS2C()` +
  `PacketCodec<RegistryByteBuf, UniLoginPayload>`；payload body 逐字节是冻结 Protocol v1 `wire`
  （`[discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields)`），
  无长度前缀/额外封套；通道 `unilogin:auth`；与 1.20.4/1.21.1 及冻结向量字节一致。

## 安装

- **服务端**：把 `UniLogin-1.0.0-1.21.11-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader 0.20.x 与
  Fabric API 0.141.x；服务端不需要任何客户端 Mod）。首次启动生成 `config/unilogin/config.json`、
  SQLite 数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`；jar 内
  `data/unilogin/{dimension,dimension_type}/void.json` 作为纯 datapack JSON 由 Fabric 自动加载，
  提供 `unilogin:void` 空维度（**无任何 Java 维度注册/原版维度/ModDimension 替代**）。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。未认证时默认弹出
  登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode`、可选 `keybind`），永不保存密码或令牌。
- **跨加载器互通（CONTRACT §3.4）**：同 MC 版本的 Forge / NeoForge / Fabric 使用同一
  `unilogin:auth` 自定义载荷字节（`[discriminator = messageType][appFrame]`）、同一 Schema v1 与
  API 语义。**1.21.11 目前没有 Forge/NeoForge 产物，跨加载器互连 UNVERIFIED**；已用 raw 1.21.11
  客户端验证 wire 与冻结向量一致。

## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/login gui`（切回窗口登录）；默认别名 `/reg`、`/l`、`/cp`、`/ul`（服务端启动后注册）。
- 未认证玩家默认处于 **`void`** 隔离：`unilogin:void` 空维度中的 SPECTATOR + 每 UUID 512 格固定点
  （y=100）；位置**完全冻结**（服务端无 250ms 节流立即回锚 + 每 tick `1e-4` 拉回，客户端 Mod 在
  `Input.tick()` 之后清空移动输入；鼠标可环顾）；认证成功/`/login gui` 成功后回原维度原位置与原
  游戏模式；`/logout` 重锁也进 void；重连发现 playerdata 在 void 时先救回主世界安全出生点。
  显式 `protocol.isolationMode="lockdown"` 仍可用（原地锁定、可见地图、禁止操作）；与
  `safeSpawn`/`inventoryBackup` 同开时回退 `lockdown`（WARN）。
- 管理员（OP4 或 `unilogin.admin.*` 权限节点）：`/unilogin register|unregister|changepassword|
  forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）；账号临时封禁开
  （5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认休眠；LAN
  默认不认证；`inventoryBackup`/`safeSpawn` 默认关；`protocol.isolationMode` 默认 **`"void"`**；
  `protocol.chatReminderIntervalSeconds` 默认 `10`、`protocol.chatReminderDisplay` 默认 `"title"`。
  其余键以 `docs/contracts/RUNTIME.md` 为权威，UX 增补以 `docs/UX_STANDARD.md` 为准。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。

## 统一 UX 标准（2026-12-25 最终版）

- **登录 GUI（可选客户端）**：标题只显示表单名 `Register` / `Login` / `Set Password`；每个密码框
  右侧 20×20 眼睛图标按钮独立切换明文/掩码；`Time left` 与 `Attempts left` 在输入框下、主按钮上；
  倒计时取真实 `authDeadline`；`Attempts left` 仅 Login 显示且来自服务端真实剩余次数（3→2→1，
  第 3 次错密踢出）；854×480 自适应；成功一行绿色确认；GUI 模式 `/logout` 直接重开 Login GUI；
  Esc 不关闭、第三方弹窗被抑制。
- **提醒（title / subtitle / actionbar）**：初始 guide 只 1 条短消息（注册只 `/register`；登录
  `/login <password>` + `[Window login]`）；默认每 10 秒 `chatReminderDisplay=title`：
  - **title**：常驻彩色渐变 `[ Register ]` / `[ Login ]`（`TitleFade(0, 1000000, 0)`，不重发）；
  - **subtitle：只放命令** `/register <password> <confirm>` / `/login <password>`（10 语种去秒）；
  - **actionbar（快捷栏上方最小标题）**：`Time left: Ns · Attempts left: N`（10 语种独立 key
    `unilogin.reminder.actionbar`；灰标签、金色粗体数字、深灰点；每秒递减；Register/Login 均显示；
    来自服务端真实 attempts 3→2→1，错密即时刷新）；
  - 认证成功/GUI/`/login gui`/切 `chat`/`interval=0`/踢出断开 → `ClearTitles`+空 actionbar（踢出先清
    再 Disconnect）；CHAT `/logout` 单条后重显 `[ Login ]`+新倒计时/attempts 3；迟到/切换
    `ClientOptions` locale 会整组刷新 title+subtitle+actionbar；无 ClientHello/无 Mod 的 vanilla 路径
    同样通过原版包收到 title/actionbar；
  - `display=chat`：每 10s 单行短 chat（含剩余秒），无 title/actionbar；`interval=0`：仅初始 guide。
  - 10 语种（en_us/zh_cn/zh_tw/ja_jp/ko_kr/de_de/fr_fr/es_es/pt_br/ru_ru）每语种 **167 keys** parity；
    zh_cn actionbar 精确 `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`。
- **未认证保护（ghost 防坑）**：服务端取消挖/放/使用/攻击/实体交互/容器/背包/命令/Tab 补全并回发
  真实方块状态与背包（`resyncBlock`/`resyncInventory`）；客户端有可选本地锁（`MinecraftClient` 与
  `ClientPlayerInteractionManager` 挖/放/交互/攻击）；认证后解锁、不误伤豁免/离线。
- **隔离模式**：默认 `void`（纯 datapack 空维度 `unilogin:void`，`minecraft:flat` + `minecraft:the_void`
  + `layers: []`；SPECTATOR；UUID 网格 ≥512 格 y=100；位置完全冻结：服务端立即回锚/每 tick 拉回 +
  look-only 保留视角 + 客户端 `ClientPlayerEntityMixin` 在 `Input.tick()` 之后清空移动输入；认证/登出/
  重连救援/`/login gui` 语义；title/actionbar 正常）；显式 `lockdown` 保留。
- **安全（锁定期）**：C2S allowlist-deny（真实 1.21.11 62 个 play handler：allow 12 / deny 50，逐
  handler 守卫；spectate 被拦；`send(Packet, ChannelFutureListener)` 统一出站过滤）；join→void 前
  0 overworld chunk/spawn/position（void 后正常收 void chunks）；player_info 仅自己、Team/Scoreboard
  (sidebar)/BossBar/他人聊天/join-leave/Tab header-footer/死亡消息/Waypoint 隐藏；认证后恢复完整
  PlayerList+Team+Scoreboard+CommandBossBar；`/logout` 重锁**主动清除** team/objective/display/score/
  bossbar（`PlayerRemove(others)` + 清除包放行；服务端状态不变），再 `/login` 恢复；同名/大小写/同
  UUID 顶号在 login hello 即拒绝（旧会话保留）；别名启动后注册；chat `/login` 三错踢（KICK25+disconnect）。

## 验证摘要（详见 [docs/VERIFICATION.md](docs/VERIFICATION.md)）

- 最终 JAR `18fe5168…`（21,801,944 B）；`./gradlew clean build` **BUILD SUCCESSFUL 28s**；
  **85 tests / 13 suites / 0 failures**；Java 21 / major 65；JAR 3726 entries，无 MC/Fabric/mojang 类。
- 真实 Fabric 1.21.11 Dedicated Server（JDK 21，Loader 0.20.1 + Fabric API 0.141.7）：启动
  `Done (0.981s)`；`Found new data pack unilogin`；`isolationMode=void`；别名已注册；无 Mixin/
  ClassNotFound；正常停服 WAL checkpoint、`All dimensions are saved`（含 void）。
- raw 1.21.11（protocol 774，minecraft-protocol 1.68.0）最终 JAR：默认 void 套件 **200/200** —
  raw full 23/23、command main 26/26、raw69 actionbar **28/28**、raw69-zh i18n **27/27**、raw73
  冻结 **16/16**、raw76 join/spectate 安全 **17/17**（void 前 0 overworld chunk/spawn/position；void
  117 chunks）、raw81 顶号/别名 **16/16**、raw82 玩家信息 **8/8**、raw97 有状态元数据清除/恢复
  **10/10**、raw38 chat 13/13、raw0 4/4、timeout 4/4、fail3 8/8；显式 lockdown 回归 **87/87**
  （full 23、command 26、raw69 28、raw-protect 10）→ **287/287 PASS / 0 FAIL**。
- DB：19 个一次性账号全部 80 字节 `$unilogin$bcrypt-sha256$12$`；audit 53 行无敏感；服务端日志/
  审计对测试密码与哈希前缀 0 命中。
- **未验证（如实）**：真实 Minecraft 1.21.11 客户端 GUI/眼睛/视觉、actionbar/title 屏幕渲染、客户端
  本地移动锁 `ClientPlayerEntityMixin` 按住 W/A/S/D 的 0 位移、客户端本地 ghost 锁、void 画面截图
  → **UNVERIFIED**（本轮未运行 runClient）；`pending_restore`/`safeSpawn`/`inventoryBackup` 1.21.11
  运行时 E2E；MySQL/MariaDB/PostgreSQL 实机；TrueUUID/online-mode；1.21.11 跨加载器互连；详见
  [docs/VERIFICATION.md](docs/VERIFICATION.md) §7。

## 契约与文档

- 分支声明与基线：[CONTRACT.md](CONTRACT.md)
- 契约基线副本（不得在分支内私改）：
  [CONTRACT.md](docs/contracts/CONTRACT.md) · [PROTOCOL.md](docs/contracts/PROTOCOL.md) ·
  [SCHEMA.md](docs/contracts/SCHEMA.md) · [API.md](docs/contracts/API.md) ·
  [RUNTIME.md](docs/contracts/RUNTIME.md) · [I18N_KEYS.md](docs/contracts/I18N_KEYS.md) ·
  [FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)
- 体验增补规范副本：[docs/UX_STANDARD.md](docs/UX_STANDARD.md) · [docs/RETROFIT_CHECKLIST.md](docs/RETROFIT_CHECKLIST.md)
- 真实验证记录、未验证项与限制：[docs/VERIFICATION.md](docs/VERIFICATION.md)

## 许可证

MITNC-1.0；完整原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
