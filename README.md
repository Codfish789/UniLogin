# UniLogin — Minecraft 26.4.1 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，
只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256
哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是
`26.4.1-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar），面向任务书要求的
最新年度版本 **Minecraft 26.4.1（Java 25）**。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `26.4.1-Fabric`（独立 orphan 分支，无共同历史） |
| Minecraft / 加载器 | `26.4.1` / Fabric Loader 0.20.1 + Fabric API 0.170.1+26.4.1 |
| Spec Version | 1.0 |
| Protocol Version | 1（通道 `unilogin:auth`，统一封套见 PROTOCOL.md） |
| Schema Version | 1（SQLite / MySQL / MariaDB / PostgreSQL / H2） |
| API Version | 1.0.0（`io.github.codfish789.unilogin.api`） |
| Mod Version | 1.0.0 |
| Mod ID / groupId | `unilogin` / `io.github.codfish789` |
| 体验增补规范 | `main@83dac79 docs/UX_STANDARD.md`（含 actionbar/默认 void/安全定稿；副本与 main 逐字节一致）；Retrofit 清单副本 `docs/RETROFIT_CHECKLIST.md` |
| 产物 | `build/libs/UniLogin-1.0.0-26.4.1-Fabric.jar`（唯一 Universal Jar，Java 25 / major 69） |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 工具链与构建（26.4.1 侦察结论）

环境：Gradle 9.9.4 wrapper（随仓库提供 `gradlew`/`gradlew.bat`/`gradle/wrapper`）、
**Fabric Loom 1.20.2（新插件 id `net.fabricmc.fabric-loom`）**、Minecraft `26.4.1`（2026-12-17
release，Mojang manifest 最新 release；`javaVersion.majorVersion=25`）、Fabric Loader `0.20.1`、
Fabric API `0.170.1+26.4.1`（networking 6.4.11）。编译 toolchain 25 / `--release 25`（Java 25，
major 69）。Gradle 运行在 JDK 25 上（本机 `C:\Program Files\Java\jdk-25.0.4.1`）；Minecraft
26.4.1 生产服务端同样必须使用 JDK 25。

**26.4.1 与旧分支最大的工具链差异：没有 Yarn，也没有 intermediary。** 实测（2026-12-25）：

- `https://meta.fabricmc.net/v2/versions/game` 首位为 `26.4.1 stable=true`；
  `/v2/versions/loader/26.4.1` 返回 `0.20.1`；`/v2/versions/yarn/26.4.1` 为空；
  `/v2/versions/intermediary/26.4.1` 返回 `0.0.0`；Yarn maven metadata 最后版本为
  `1.21.11+build.6`（没有 26.x）。
- Mojang `26.4.1.json` 不再提供 `client_mappings` / `server_mappings`；下载的 client jar
  （42,629,497 bytes，sha1 `c51ee711…`）内类名已是 Mojang 官方名
  （`net/minecraft/server/level/ServerPlayer`、`net/minecraft/client/gui/screens/Screen` 等），
  即 **26.4.1 原版 jar 未混淆**。
- 官方 Fabric 示例模组 HEAD（`FabricMC/fabric-example-mod`）已按 26.4.1 更新：
  `minecraft_version=26.4.1`、`loader_version=0.20.1`、`loom_version=1.20-SNAPSHOT`、
  `fabric_api_version=0.170.0+26.4.1`、`options.release = 25`，且不再声明 `mappings` 依赖。

因此本分支直接用 **Mojang 官方名**编写，不声明 `mappings` 依赖；源码由 `1.21.11-Fabric`
的 Yarn 命名做文件级迁移（类/方法/字段/包重命名 + 26.4.1 API 适配，见
`docs/VERIFICATION.md` 的“26.4.1 API 迁移清单”）。26.4.1 的原版类/成员以 26.4.1 jar 的
`javap` 与编译结果为准；不复制任何 Yarn 映射或他人源码。

仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build（JAVA_HOME 指向 JDK 25）
```

- 产物：`build/libs/UniLogin-1.0.0-26.4.1-Fabric.jar`（唯一交付 jar，`jar` 任务直接产出，无
  remap 步骤）。字节码 major 69（Java 25）。**不 shade Minecraft / Fabric API / Fabric Loader。**
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5，共 13 套 **83 tests**：密码/BCrypt-SHA256 KAT、
  协议编解码与向量、RSA/AES 加密、nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置、i18n、
  命令与审计脱敏、UX 策略 `ClientViewPolicy`/`ReminderStyle`、隔离策略 `IsolationPolicy`/
  `IsolationSecurityPolicy`（26.4.1 包名反射校验）等）。
- 依赖：SQLite JDBC、MySQL/MariaDB/PostgreSQL/H2 驱动、HikariCP 与 BCrypt 全部 **flat** 进主
  jar 根（AGENTS 的 flat 依赖要求；详见 `build.gradle` 与 `docs/VERIFICATION.md`），不依赖 Fabric
  嵌套 jar；Fabric API、Minecraft、Fabric Loader 由运行环境提供。
- **26.4.1 网络适配**：Fabric API 0.170.1 的 networking 6.4.11 使用
  `CustomPacketPayload`（`Type<T>` + `type()`）/ `StreamCodec` / `PayloadTypeRegistry.serverboundPlay()`
  与 `clientboundPlay()`。payload body 直接是冻结的 Protocol v1 `wire` 字节
  （`[discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields)`），
  无长度前缀、无额外包装；通道标识 `unilogin:auth` 是原版自定义载荷包的 channel。启用
  Configuration 阶段的新版会在 play 通道协商后送达该自定义载荷（26.4.1 上运行实测见
  `docs/VERIFICATION.md`；raw 客户端协议级 E2E 未验证，见限制）。
- 客户端 GUI 适配 26.4.1 新渲染/输入 API：`Screen.extractRenderState(GuiGraphicsExtractor)`、
  组件 `extractWidgetRenderState(...)`、`KeyEvent`/`MouseButtonEvent` 与
  `InputWithModifiers.isEscape()/isConfirmation()/isCycleFocus()`；当前界面管理从 `Minecraft`
  迁到 `Minecraft.gui.screen()/setScreen(Screen)`（`GuiMixin` 负责弹窗守卫）。

## 安装

- **服务端**：把 `UniLogin-1.0.0-26.4.1-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader
  0.20.1 与 Fabric API 0.170.1+26.4.1；服务端不需要任何客户端 Mod；JDK 25）。首次启动生成
  `config/unilogin/config.json`、SQLite 数据库 `config/unilogin/unilogin.db` 与审计日志
  `logs/unilogin-audit.log`；jar 内的 `data/unilogin/{dimension,dimension_type}/void.json` 由
  Fabric 作为数据包自动加载，注册 `unilogin:void` 空维度（26.4.1 的 dimension_type schema 已适配：
  `has_ender_dragon_fight=false`、`default_clock`、新的 `bed_rule`）。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认
  弹出登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。
- **跨加载器互通（CONTRACT §3.4）**：同 MC 版本的 Forge / NeoForge / Fabric 使用同一
  `unilogin:auth` 自定义载荷字节（`[discriminator = messageType][appFrame]`）、同一 Schema v1 与
  相同 API 语义，可互连并共享账号数据库。**26.4.1 目前只有 Fabric 分支**，没有同版本
  Forge/NeoForge 分支可供实测；跨加载器字节一致性沿用冻结协议契约与协议向量测试，未做跨加载器
  实机验证（见 `docs/VERIFICATION.md`）。

## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/login gui`（切回窗口登录）；默认别名 `/reg`、`/l`、`/cp`、`/ul`。
- 未认证玩家默认处于 `void` 隔离（空维度 `unilogin:void`、SPECTATOR、固定点完全冻结、仅可转动视角）；
  把 `protocol.isolationMode` 显式设为 `"lockdown"` 可回到原地锁定模式（可看地图但一切操作/交互被拦截）。
  认证成功/登录后回原维度原位置与原游戏模式（`/logout` 重锁也进 void）。`void` 与
  `safeSpawn`/`inventoryBackup` 同时开启时不支持并回退 `lockdown`（WARN）。
- 管理员（控制台/OP4，或按 `commands.adminOpLevel` 映射的权限）：`/unilogin register|unregister|
  changepassword|forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）；账号临时封禁开
  （5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认休眠；LAN
  默认不认证；`inventoryBackup`/`safeSpawn` 默认关；`protocol.isolationMode` 默认 `"void"`
  （显式 `"lockdown"` 保留）；`protocol.chatReminderIntervalSeconds` 默认 `10`、
  `protocol.chatReminderDisplay` 默认 `"title"`。其余键与默认值以 `docs/contracts/RUNTIME.md`
  为唯一权威，UX 增补以 `docs/UX_STANDARD.md` 为准。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（由服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。

## 新体验（`docs/UX_STANDARD.md` 增补）

- **登录 GUI（可选客户端）**：标题只显示表单名 `Register` / `Login` / `Set Password`（不再显示
  `UniLogin` 大标题/“First time here”副标题）；每个密码框右侧紧贴 20×20 眼睛图标按钮独立切换
  明文/掩码（tooltip 可读）；`Time left` 与 `Attempts left` 位于输入框下、主按钮上；倒计时取认证
  总时限 `authDeadline`（Challenge 轮换不重置回满），`Attempts left` 仅 Login 显示且来自服务端真实
  剩余次数（0xFF 隐藏）；854×480 小窗自适应；成功显示一行绿色确认；GUI 模式 `/logout` 直接重开
  Login GUI 不叠加聊天行；Esc 不关闭、第三方弹窗被抑制。
- **聊天/提醒**：初始 guide 只 1 条短消息（Register 仅 `/register <password> <confirm>`；Login 为
  `/login <password>` + 可点击 `[Window login]`）；`/logout` 单条 `Logged out.`（聊天模式）。
  默认每 10 秒周期提醒 `chatReminderDisplay=title`：常驻彩色渐变 `[ Register ]` / `[ Login ]`
  标题（fade 0 / stay 1000000 / fade 0）+ 副标题仅命令（无秒数），每秒刷新灰标签/金粗数字
  actionbar `剩余时间：Ns · 剩余次数：N`（10 语种 167 键）；认证/开 GUI/切 `chat`/断开/`interval=0`
  时 `ClearTitles` + 空 actionbar；`chat` 模式改为每 10 秒一条单行短提醒 `(Ns)`、不显示 title；
  `0` 仅保留初始 guide。
- **未认证保护（ghost 防坑）**：服务端取消未认证玩家的挖/放/使用/攻击/实体交互/容器/背包/命令/
  Tab 补全并在取消后回发真实方块状态与背包（`resyncBlock`/`resyncInventory`），事件层同样兜底；
  客户端有可选本地锁（`Minecraft.startAttack/continueAttack/startUseItem` 与
  `MultiPlayerGameMode.startDestroyBlock/continueDestroyBlock/destroyBlock/useItemOn/useItem/attack/interact`）
  不做本地预测；认证后解锁、不误伤豁免/离线。
- **隔离模式**：默认 `void`（显式 `lockdown` 保留）；`void` 使用纯数据空维度 `unilogin:void`
  （`minecraft:flat` + `minecraft:the_void` + `layers: []`，无地形/结构/实体；按玩家 UUID 分散在
  ≥512 格网格、y=100，互相不可见）、SPECTATOR + 固定点**完全冻结**（每 tick 拉回/无 250ms 节流/
  look-only 保留并同步朝向；客户端 `LocalPlayer` 在 `ClientInput.tick()` 之后二次清空输入与速度）、
  保存返回锚点（维度/坐标/朝向/gamemode）；认证成功或 `/login gui` 成功后回原维度原位置并恢复游戏
  模式；超时/踢出/断开前会尽量回传，重连发现 playerdata 在 void 时先救回主世界安全出生点再走正常
  流程（不会永久困在 void）。主世界/其他维度不受影响。
- 验证覆盖与限制见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。

## Retrofit 标准（task-110，2026-12-25 最新）

按 `docs/RETROFIT_CHECKLIST.md` 与 1.20.1-Fabric / 1.21.1-Fabric 最终候选对齐：

- **提醒**：`title` 常驻彩色渐变 `[ Register ]`/`[ Login ]`；`subtitle` 只放命令（10 语种无秒数）；
  每秒 actionbar `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`（标签灰、数字金粗；新增
  `unilogin.reminder.actionbar`，10 语种、总 **167 键** parity）；真实 `remainingAttempts` 3→2→1
  （Register/Login 均显示，错密即时）；迟到 `ClientSettings`（有/无 ClientHello）三件套即时刷新；
  `display=chat` 10s 单行；`interval=0` 仅 guide；认证/GUI/切 chat/踢出断开先 `ClearTitles`+空
  actionbar。
- **隔离默认 void + 完全冻结**：`protocol.isolationMode` 默认/缺失/非法 → `void`（显式 `lockdown`
  保留；`safeSpawn`/`inventoryBackup` 同开回退 lockdown+WARN）；`unilogin:void` 仅 pure datapack JSON
  （无 Java 注册/原版维度）；SPECTATOR + UUID 网格 ≥512 的固定点；服务端 `onMovePacket` 无节流
  即时回锚、tick 每 tick `1e-4` 拉回、look-only 放行并同步锚点朝向；客户端 `LocalPlayer.aiStep`
  在 `ClientInput.tick()` **之后** + TAIL 二次清空输入/速度/`xxa`/`zza`（避免只清 HEAD 被重新填充）。
  认证回原位置/原 gamemode；`/logout` 再冻结；重连兜底同前。
- **安全**：锁定玩家 C2S **deny-by-default allowlist**（`ServerGamePacketListenerImpl.shouldHandleMessage`
  放行 8 项语义 allow + 6 项无副作用 plumbing，其余（含 `ServerboundSpectatorActionPacket` /
  `ServerboundTeleportToEntityPacket`）一律拒绝，另有逐处理器显式拦截作纵深）；`PRE_VOID`（60 类
  世界数据）与 `LOCKED_INFO`（11 类他人信息）outbound 过滤；`player_info`/`player_remove` 仅自己；
  Team/Scoreboard/命令 BossBar/他人聊天/join-leave/Tab header-footer/死亡消息隐藏；认证后恢复
  PlayerList + Team + Scoreboard（26.4.1 `ServerScoreboard.getStartTrackingPackets`/
  `getDisplayObjective`）+ `CustomBossEvents` BossBar（直接 `ClientboundBossEventPacket.createAddPacket`）；
  `/logout` 主动发 Team remove、score reset、Objective remove、全部 19 个 DisplaySlot 置空、BossBar
  remove、PlayerRemove(others)（`isolationListSyncBypass` 放行清除包、服务端状态不变；再 login
  再恢复）；登录 hello + configuration finished 两级 dup 拦截（同名/大小写/同 UUID，旧会话保留）；
  启动别名 `/l /reg /cp /ul` 在 `CommandRegistrationCallback` 用早读配置注册（26.4.1
  `Commands.ParseBox` 在启动时冻结命令树，运行期改别名需重启）；三错踢/踢出 drain 顺序同参考。
- **验证边界**：26.4.1 无 raw 协议数据、本轮未搭真实客户端；静态/单元/真实服务端证据与未验项见
  `docs/VERIFICATION.md` §11。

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
- 体验增补规范副本（main@83dac79）：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)；Retrofit 清单副本：
  [docs/RETROFIT_CHECKLIST.md](docs/RETROFIT_CHECKLIST.md)
- 真实验证记录、未验证项与限制：[docs/VERIFICATION.md](docs/VERIFICATION.md)
- 静态 Mixin 目标校验工具：[tools/verify_mixin_targets.py](tools/verify_mixin_targets.py)

## 许可证

MITNC-1.0；完整原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
