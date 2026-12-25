# UniLogin — Minecraft 1.20.6 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，
只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256
哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是
`1.20.6-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar）。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `1.20.6-Fabric`（独立 orphan 分支） |
| Minecraft / 加载器 | `1.20.6` / Fabric Loader 0.16.14 + Fabric API 0.100.8+1.20.6 |
| Spec Version | 1.0 |
| Protocol Version | 1（通道 `unilogin:auth`，统一封套见 PROTOCOL.md） |
| Schema Version | 1（SQLite / MySQL / MariaDB / PostgreSQL / H2） |
| API Version | 1.0.0（`io.github.codfish789.unilogin.api`） |
| Mod Version | 1.0.0 |
| Mod ID / groupId | `unilogin` / `io.github.codfish789` |
| 体验增补规范 | `docs/UX_STANDARD.md` 副本（`main@0dc4501`，2026-12-25 最新标准：actionbar + 默认 void + 安全加固；见下文「新体验」） |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.6-Fabric.jar`（唯一 Universal Jar，Java 21 / major 65） |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 构建

环境：JDK 21（编译 toolchain 21；Gradle 8.14.9 wrapper 随仓库提供）。首次构建需要访问 Maven Central 与
`https://maven.fabricmc.net/`（当前环境 `~/.gradle/gradle.properties` 指向失效代理时可加
`-Dhttps.proxyHost= -Dhttp.proxyHost= -Dhttps.nonProxyHosts=* -Dhttp.nonProxyHosts=*` 直连）。
仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.20.6-Fabric.jar`（唯一交付 jar）。
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5，共 12 套 **74 tests**：密码/BCrypt-SHA256 KAT、协议
  编解码与向量、RSA/AES 加密、nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置、i18n、命令
  与审计脱敏、UX 策略 `ClientViewPolicy`/`ReminderStyle`、隔离策略 `IsolationPolicy` 等）。
- Fabric API、Minecraft 与 Fabric Loader 由运行环境提供，不内嵌；SQLite JDBC、MySQL/MariaDB/
  PostgreSQL/H2 驱动、HikariCP 与 BCrypt 全部 **flat** 进主 jar 根（见 `build.gradle` 与
  `docs/VERIFICATION.md` 的说明），不依赖 Fabric 嵌套 jar。

## 安装

- **服务端**：把 `UniLogin-1.0.0-1.20.6-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader 与
  Fabric API；服务端不需要任何客户端 Mod）。首次启动生成 `config/unilogin/config.json`、SQLite
  数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`；jar 内的
  `data/unilogin/{dimension,dimension_type}/void.json` 会由 Fabric 作为数据包自动加载
  （实测日志 `Found new data pack unilogin, loading it automatically`），提供 `unilogin:void` 空维度。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认
  弹出登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。
- **跨加载器互通（CONTRACT §3.4）**：同 MC 版本的加载器（若存在其它 1.20.6 分支，如 Forge/NeoForge）使用同一 `unilogin:auth` 原始 `CustomPayload` 字节（`[discriminator = messageType][appFrame]`）、同一 Schema v1 与相同 API 语义，协议上可互连并共享账号数据库。本分支的收发为 Fabric 1.20.6 Networking API v1 的 `CustomPayload`（`PayloadTypeRegistry` + `ServerPlayNetworking`/`ClientPlayNetworking`），payload body 直接是 wire 字节，无长度前缀、无额外包装（`UniLoginPayload`，id `unilogin:auth`）。**本分支为独立 orphan 移植，尚未与其它 1.20.6 加载器做互连实测；未实测的组合不视为已验收。**
## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/login gui`（切回窗口登录）；默认别名 `/reg`、`/l`、`/cp`、`/ul`。
- 未认证玩家**默认**处于 `void` 隔离：空维度 `unilogin:void`、SPECTATOR、位置完全冻结
  （服务端即时回锚 + 每 tick 拉回 + 客户端移动输入锁；只能鼠标环顾），常驻彩色 title + 命令
  subtitle + actionbar 倒计时/次数；认证成功/登录后回原维度原位置与原游戏模式（`/logout` 重锁
  也进 void）。显式 `protocol.isolationMode:"lockdown"` 保留旧原地锁定模式；非法值回退 `void`。
  `void` 与 `safeSpawn`/`inventoryBackup` 同时开启时不支持并回退 `lockdown`（WARN）。
- 管理员（OP4 或 `unilogin.admin.*` 权限节点）：`/unilogin register|unregister|changepassword|
  forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）；账号临时封禁开
  （5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认休眠；LAN
  默认不认证；`inventoryBackup`/`safeSpawn` 默认关；`protocol.isolationMode` 默认 `"void"`；
  `protocol.chatReminderIntervalSeconds` 默认 `10`、`protocol.chatReminderDisplay` 默认 `"title"`。
  其余键与默认值以 `docs/contracts/RUNTIME.md` 为唯一权威，UX 增补以 `docs/UX_STANDARD.md` 为准。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（由服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。

## 新体验（`docs/UX_STANDARD.md` 增补）

- **登录 GUI（可选客户端）**：标题只显示表单名 `Register` / `Login` / `Set Password`（不再显示
  `UniLogin` 大标题/“First time here”副标题）；每个密码框右侧紧贴 20×20 眼睛图标按钮独立切换
  明文/掩码（tooltip 可读）；`Time left` 与 `Attempts left` 位于输入框下、主按钮上；倒计时取认证
  总时限 `authDeadline`（Challenge 轮换不重置回满），`Attempts left` 仅 Login 显示且来自服务端真实
  剩余次数（0xFF 隐藏）；854×480 小窗自适应；成功显示一行绿色确认；GUI 模式 `/logout` 直接重开
  Login GUI 不叠加聊天行；Esc 不关闭、第三方弹窗被抑制。
- **聊天/提醒（2026-12-25 版：actionbar）**：初始 guide 只 1 条短消息（Register 仅
  `/register <password> <confirm>`；Login 为 `/login <password>` + 可点击 `[Window login]`）；
  `/logout` 单条 `Logged out.`（聊天模式）。默认每 10 秒周期提醒 `chatReminderDisplay=title`：
  常驻彩色渐变 `[ Register ]` / `[ Login ]` 标题（fade 0 / stay 1000000 / fade 0）+ **subtitle 只放
  命令**（`/register <password> <confirm>` / `/login <password>`，不再含秒数）+ **快捷栏上方
  actionbar**（`OverlayMessageS2CPacket`）显示 `Time left: Ns · Attempts left: N`（10 语种
  `unilogin.reminder.actionbar`；标签灰、数字金色粗体；每秒递减；Attempts 为服务端真实剩余次数
  3→2→1，错密即时刷新；Register/Login 都显示；无 Mod/无 ClientHello 同样收到）；迟到
  `ClientSettings`/切语言时 title+subtitle+actionbar 整组按新 locale 刷新（en_us/zh_cn 实测）；
  认证/开 GUI/切 `chat`/断开/`interval=0` 时 `ClearTitle` + 空 actionbar；`chat` 模式仍每 10 秒
  一条单行短提醒 `(Ns)`、无 title/actionbar；`0` 仅保留初始 guide。
- **未认证保护（ghost 防坑）**：服务端取消未认证玩家的挖/放/使用/攻击/实体交互/容器/背包/命令/
  Tab 补全并在取消后回发真实方块状态与背包（`resyncBlock`/`resyncInventory`），事件层同样兜底；
  客户端有可选本地锁（`MinecraftClient.doAttack/handleBlockBreaking/doItemUse` 与
  `ClientPlayerInteractionManager` 挖/放/交互/攻击，及 `ClientPlayerEntity.tickMovement` 在
  `Input.tick` 之后清零移动输入/速度）不做本地预测；认证后解锁、不误伤豁免/离线。
- **隔离模式**：默认 `void`；使用纯数据空维度 `unilogin:void`（仅 `data/unilogin/` JSON
  数据包，无 Java 维度注册；`minecraft:flat` +
  `minecraft:the_void` + `layers: []`，无地形/结构/实体；按玩家 UUID 分散在 ≥512 格网格、y=100，
  互相不可见）、SPECTATOR + **移动完全冻结**（服务端任意位置包立即回锚、无 250ms 节流、每 tick
  拉回且保留鼠标视角；look-only 放行）、保存返回锚点（维度/坐标/朝向/gamemode）；认证成功或 `/login gui` 成功
  后回原维度原位置并恢复游戏模式；超时/踢出/断开前会尽量回传，重连发现 playerdata 在 void 时先
  救回主世界安全出生点再走正常流程（不会永久困在 void）。主世界/其他维度不受影响。
- **安全隔离加固（2026-12-25）**：锁定玩家 C2S 白名单仅 7+1 项（TeleportConfirm/KeepAlive/
  ClientOptions/CustomPayload/CommandExecution/ChatCommandSigned/RequestCommandCompletions/
  ChatMessage，其余 41 项 deny，含 `SpectatorTeleportC2SPacket` 防被传送到他人主世界）；
  join→void 前过滤世界数据/实体/位置（实测 0 overworld chunk/spawn/position）；同名/大小写
  重复登录在 login hello/config 阶段拒绝**新**连接且保留旧会话（1.20.6 反编译实证：
  `tickVerify→disconnectDuplicateLogins` 会先踢旧会话，故在 `onHello` 拦截，另含
  config `onReady` 第二层）；锁定期间隐藏他人 player_info/Team/Scoreboard/BossBar/join-leave/
  他人聊天，认证后恢复、`/logout` 再隐藏；**`/logout` 重锁时还会主动清除客户端已收到的
  Team/Scoreboard(sidebar/score)/BossBar 残留**（team remove、score reset、objective remove、
  19 个 display 槽置空、BossBar remove；不改服务端状态，认证 resync 重新恢复；锁定期间的新
  改分/改色/改 team 仍被过滤）；`/l /reg /cp /ul` 别名在服务端启动后补注册。
- **锚点落地 / 重连 hello reset / 怪物目标保护（task-139，1.20.6 新增）**：
  - **重锁锚点落地**：`ProtectionManager.groundedAnchorY` 在保存锚点时从 `floor(Y)` 向下最多 24 格扫描最高的完整固体非液体方块，并要求上方 2 格可通行，锚点取 `groundY+1`；平地 y=-60.0 不变，受击/击退后半空 `/logout`（如 y=-40）会落到地面（-60），避免 `/login` 后悬空触发 vanilla “floating too long” 踢出；无安全列回退当前 Y；void 模式仅 void 固定点/网格不变，其 `/login` 返回锚点同样落地（raw 实测 airborne y=-40 → `/logout` → `/login` 回 y=-60）。纯逻辑 `IsolationPolicy.safeAnchorY` 有单测。
  - **重连 hello reset**：客户端 `ClientPlayConnectionEvents.INIT` 在每次新 play handler 建立时同步 `ClientAuthState.reset()`（先于 Challenge 处理），`DISCONNECT` 再 `clearForDisconnect()→reset()`；`JOIN` 仅在未认证、未发 hello、无 Challenge 时防御性重置（`ClientResetPolicy.shouldResetOnJoin`），因此 kick/断开→同 JVM 重连重新从 Challenge/hello 开始，不会沿用上次 `helloSent/authenticated`。`ClientResetPolicyTest` 4/4 通过；真实客户端重连画面 **UNVERIFIED**。
  - **怪物目标保护**：Fabric 无 Forge `LivingChangeTargetEvent`；`MobEntityMixin` 在 `MobEntity.setTarget(LivingEntity)` HEAD 取消将锁定玩家设为目标（`protection.mobTargetImmunity` 默认 true），`ProtectionManager.clearMobTargetsForLocked` 在 lock/relock 及每 8 tick 清理已在追锁定玩家的 `MobEntity.target`、attacker 链、Brain `ATTACK_TARGET`/`ANGRY_AT` 记忆；`ServerLivingEntityEvents.ALLOW_DAMAGE` 伤害免疫继续独立生效。raw 实测（lockdown + debug 日志）：锁定阶段 `blocked setTarget` 9 次、zombie 停在 5 格外、health 20；`/register` 认证后 zombie 正常接近并造成伤害（health 20→0）。
- 1.20.6 实测覆盖（最新 jar，详见 [docs/VERIFICATION.md](docs/VERIFICATION.md)）：默认 void 下 raw 协议 23/23、聊天命令 26/26、带 ClientHello 的 KICK(25) 8/8、超时 KICK(26) 4/4（无 hello 路径另有 command main 26/26；fail3/timeout 的 nohello 走本地化 Disconnect）；raw69 actionbar 28/28、zh_cn/迟到 locale 27/27；raw73 默认 void 冻结/视角/回传 16/16；raw76 join/spectate 安全 17/17；raw81 顶号/别名 16/16；raw82 player_info/Team/Scoreboard/BossBar 8/8；raw97 `/logout` 重锁元数据主动清除/认证恢复 10/10（auth 可见→logout remove/置空→locked 改分/改色无新包→login 恢复→二次 logout/login）；chat 模式 13/13；interval0 4/4；锚点落地 raw：default void 5/5（airborne y=-40→/logout→/login 回地面 y=-60）+ lockdown 4/4；怪物目标保护 raw 3/3；显式 lockdown 回归 raw full 23/23、command main 26/26、raw69 28/28；84 tests / 13 类全过。
  **真实 1.20.6 客户端画面/本地输入锁/重连 GUI 未实测（UNVERIFIED）**；1.20.2 真客户端 157/157 仅为 1.20.2 证据；1.20.6 尚无独立 sec-auditor/sec-redteam 复测。
## 契约与文档

- 分支声明与基线：[CONTRACT.md](CONTRACT.md)
- 契约基线副本（不得在分支内私改）：
  [CONTRACT.md](docs/contracts/CONTRACT.md) ·
  [PROTOCOL.md](docs/contracts/PROTOCOL.md) ·
  [SCHEMA.md](docs/contracts/SCHEMA.md) ·
  [API.md](docs/contracts/API.md) ·
  [RUNTIME.md](docs/contracts/RUNTIME.md) ·
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md) ·
  [FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)
- 真实验证记录、未验证项与限制：[docs/VERIFICATION.md](docs/VERIFICATION.md)
- 体验增补规范：`docs/UX_STANDARD.md` 分支内副本，与 main 最新逐字节一致（sha256 `274a229f…`）；本分支实现与偏差记录见 VERIFICATION。

## 许可证

MITNC-1.0；完整原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
