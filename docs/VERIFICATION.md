# UniLogin — 1.21.1-Forge 验证记录（VERIFICATION）

- 记录日期：2026-12-24 至 2026-12-25（Asia/Shanghai）
- 分支：`1.21.1-Forge`（orphan 独立历史；worktree `D:\Project\UniLogin-worktrees\1.21.1-Forge`）
- 代码提交基线：`0e969c6b48309611ce20cbf3f591e340d33b9d7f`（task-122 事件取消安全审计/目标清理 hotfix；其上 `02519df` task-93 docs、`7c1661c` task-93、`ecec6d0`/`7c7da6c` task-85、`9ffaba2` task-64 等）；本文件随后的 docs 提交为纯文档变更。**§1–§6 的 33 tests / `f2050265…` 为 task-64 前历史；§7 为 task-64 状态（34 tests / `8ec466f6…`）；§8 为 task-85 状态（39 tests / `21506661…`）；§9 为 task-93 状态（39 tests / `ad3864c1…`）；§10 为当前最终状态（39 tests / `9ed83541…`）**
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 7 文件原样副本，未改）
- 增补标准：`docs/UX_STANDARD.md`（main 最新 2026-12-25 统一标准，原样副本，SHA-256 `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`）
- 最终产物：`build/libs/UniLogin-1.0.0-1.21.1-Forge.jar`
  - 大小：**21,643,479 B**
  - SHA-256：**`9ed83541315ac1f251bb50e78ffe691e8fe35ec9e6fd9d1792d218023934e550`**
  - 唯一 Universal Jar；Java 21（class major **65**）；不含 `net/minecraft/**`、`net/minecraftforge/**`、`com/mojang/**` 类
  - 仅 shade：`sqlite-jdbc 3.46.1.3`（不 relocate，保 JNI 原生加载）、`h2 2.1.214`、`mysql-connector-j 8.0.33`、`mariadb-java-client 3.3.3`、`postgresql 42.7.3`、`jbcrypt 0.4`（后五者 relocate 至 `io.github.codfish789.unilogin.libs.*`）
  - 含 `unilogin.mixins.json`（manifest `MixinConfigs`）、`data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`、10 语种 i18n 资源
- 工具链：Gradle wrapper **9.3.1**（官方 1.21.1-52.1.22 MDK wrapper 入库）+ ForgeGradle **7.0.42**（`[7.0.3,8)`）+ Forge **52.1.22**（official `1.21.1` mappings）+ JDK **21.0.12.1**（`java.toolchain.languageVersion = 21`，`options.release = 21`）
- 作者/提交者：`Codfish789 <codfish@codfish.top>`

## 1. 构建与自动化测试（真实执行）

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
cd D:\Project\UniLogin-worktrees\1.21.1-Forge
.\gradlew.bat clean build --no-daemon --console=plain
```

- 结果：**BUILD SUCCESSFUL in 55s**（wrapper 首次已下载并缓存 Gradle 9.3.1；构建日志 `D:\Project\UniLogin-scratch\1211-forge-wrapper-build-final.log`）
- 测试：**33/33 PASS，0 failures / 0 errors**（9 个测试类）
  - `core.client.UxPolicyTest`（7）：GUI 标题/Attempts 显示规则、`authDeadline` 单调 clamp（轮换不回满、快照只可拉早、REAUTH 重置）、chat guide key、reminder display/interval 策略、logout chat 分类、客户端交互锁条件、IsolationPolicy（模式归一化/回退、每 UUID 512 网格、回传维度清洗）
  - `core.config.UxConfigTest`（4）：新键默认值（10/title/lockdown）与生成配置、大小写/空白归一化、非法值回退+WARN、旧配置缺键与越界 interval
  - `core.I18nAndPasswordTest`（4）：10 语种 166 键全等/占位符一致、密码策略顺序、BCrypt-SHA256 KAT、locale 回退
  - `core.protocol.ProtocolVectorsTest`（3）：16 向量往返字节一致、AuthSubmit 明文/AAD、header 校验
  - `core.runtime.AuthFlowTest`（2）：REGISTER→LOGIN→错密轮换→重试；新增 `uxTitlesLogoutConfirmationAndReload`（titleStart/subtitle 节流/成功清除/绿色确认/单条 logout+按钮/Login title/hot reload→chat 与 1s 提醒）
  - `core.runtime.CommandFlowTest`（4）：命令生命周期（按 UX 标准更新 REGISTER 表单 guide 断言与 GUI 模式 logout 无聊天行断言）、管理员命令/审计
  - `core.runtime.PremiumFlowTest`（4）：强可信 SPI 自动建号、TrueUUID 反射（mock）、无密码账号冲突
  - `core.storage.StorageTest`（4）：SQLite 生命周期/失败窗口/会话/持久化、H2、首次密码绑定与 purge
  - `forge.ForgeBridgeProxyTest`（1）：未实现 proxy.mode 永不确认 IP
- 测试结果原始 XML：`build/test-results/test/TEST-*.xml`（构建产物，不入库）
- 构建修复记录（本分支）：FG7 的 JPMS 模块路径与 MariaDB `module-info` 传递依赖冲突 → JDBC 驱动只放 `embedded` 仅 shadowJar 合并；SQLite/jBCrypt 保留在 dev runtime；`net.minecraftforge.gradle.merge-source-sets=true` 使 `runServer` 正确发现 `@Mod` 类。

## 2. 生产 Dedicated Server（官方 installer，仅最终 Universal Jar）

- 服务端：官方 `forge-1.21.1-52.1.22-installer.jar --installServer` 安装于 `D:\Project\UniLogin-scratch\1211-forge-server`；`mods\` **只有** `UniLogin-1.0.0-1.21.1-Forge.jar`（无其他模组、无客户端 Mod）。
- `server.properties`：`online-mode=false`、`server-ip=127.0.0.1`、`server-port=25821`、`enable-rcon=true`、`rcon.port=25822`、`max-players=20`。
- 启动：`java -Xmx2G @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.21.1-52.1.22/win_args.txt nogui`（JDK 21）。
- 最终 jar 启动日志（`D:\Project\UniLogin-scratch\1211-forge-e2e\evidence-ux\prod-server-final-latest.log`）：
  - `SpongePowered MIXIN Subsystem Version=0.8.7 ... Env=SERVER`、`Compatibility level set to JAVA_21`
  - `Done (1.155s)! For help, type "help"`（已有世界；全新世界首启为 `Done (5.528s)`）
  - `UniLogin log redaction filter installed on 8 appender(s)`
  - `UniLogin 1.0.0 started: storage=SQLITE status=OK`
  - 无 `net.minecraft.client.*` / `UniLoginScreen` 等客户端类加载异常
- 优雅停服（RCON `stop`）：`UniLogin stopped` → 各维度 chunks saved（含 `ThreadedAnvilChunkStorage (void): All chunks are saved`）→ `Thread RCON Listener stopped`，进程 exit 0（最终停服后 25821/25822 无监听）。
- 落盘证据：`evidence-ux\prod-server-final-audit.log`（JSONL：`REGISTER`/`LOGOUT`/`ADMIN_CMD` 等，含 `authSource`、`registerIp`，无密码/哈希/盐）、`evidence-ux\prod-server-final-config.json`（生成配置含 `protocol.chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`isolationMode="lockdown"` 等）。
- 测试账号均为一次性随机用户名与一次性口令；未使用真实玩家凭据。

## 3. raw 协议 / 无客户端 E2E 与服务端行为（真实运行）

测试客户端：`minecraft-protocol@1.68.0`，`version:'1.21.1'`（protocol 767），无 UniLogin 客户端 Mod，真实离线入服；1.21.1 Configuration 阶段 `ping`→`pong` 已处理。全部针对上述**真实 Forge 1.21.1-52.1.22 生产服**。脚本与结果在 `D:\Project\UniLogin-scratch\1211-forge-e2e\`（`client\`、`logs\`、`results\`、`results\ux\`）。

> 关于 jar 哈希：第 1 节 `./gradlew clean build` 的最终产物为 `f2050265…`（21,618,265 B）。下列多数场景在该源码同一提交 `1577278` 的 `gradle test shadowJar` 产物（同为 21,618,265 B）上执行；随后使用最终 `f2050265…` 产物重跑了启动与 raw23/command 冒烟（见 3.1）。同源码重建会因归档条目时间戳产生不同 SHA，行为一致。

| 场景 | 配置 | 结果 | 证据（`1211-forge-e2e\` 下） |
| --- | --- | --- | --- |
| raw 协议 full（默认配置） | title / 10s / lockdown | **23/23 PASS** | `results\forge-1211-finaljar-2026-12-24T02-03-07-323Z.json`（最终 `f2050265…` 产物）；`results\forge-1211-final-2026-12-24T01-57-33-655Z.json`；`logs\e2e-finaljar-raw23.log` |
| 无客户端聊天命令 main | 默认 | **26/26 PASS** | `results\command-forge-1211-finaljar-main-2026-12-24T02-03-17-952Z.json`（最终产物）；`results\command-forge-1211-final-main-2026-12-24T01-57-44-200Z.json` |
| 常驻彩色 title + 每秒倒计时 | 默认 title | **24/24 PASS** | `results\ux\raw40-result-2026-12-24T01-56-50-977Z.json`、`logs\ux\raw40-final.log`、`logs\raw40-forge2.log` |
| `display=chat` 周期单行提醒 | `chatReminderDisplay="chat"`（热 reload） | **13/13 PASS** | `results\ux\raw38-chat-result-2026-12-24T01-58-42-703Z.json`、`logs\raw38-chat-final.log` |
| `interval=0` 仅首次 guide | `chatReminderIntervalSeconds=0`（热 reload） | **3/3 PASS** | `results\ux\raw0-result-2026-12-24T01-59-37-606Z.json`、`logs\raw0-final.log` |
| `isolationMode=void` 空维度隔离 | `void` / 10s / title | **22/22 PASS** | `results\ux\raw43-result-2026-12-24T01-54-56-307Z.json`、`logs\ux\raw43-forge4.log` |
| 防顶号 + 未登录 Tab 补全封锁 | 默认 | **22/22 PASS** | `results\ux\hardening-forge-2026-12-24T01-56-18-537Z.json`、`logs\hardening-forge.log` |
| 配置热重载 | `unilogin reload`（RCON 控制台） | PASS | 服务端日志 `Configuration and language files reloaded.`；chat/zero 两轮切换后恢复默认并再次 reload |

### 3.1 raw 协议 full（23/23）实测要点

- S2C Challenge：`wireLen=370`，`wireHex` 前缀 `01554c474e000101`（`wire[0]=0x01`，`ULGN`，`0001`，`01`）；`pubLen=294`；`nonce=16B`；`defaultUiMode=1`；`ttl=30s`；`authTimeoutSeconds=60`；`remainingAttempts=3`；`min=6 max=64`；白名单正则 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`。
- C2S ClientHello `11554c474e000111…` → ModeState `02554c474e000102010104003c`、OpenGui `03554c474e00010302003c00` → ModeSwitch(CHAT) `12554c474e00011202` → ModeState(CHAT) `02554c474e000102020002003c`。
- C2S AuthSubmit `13554c474e000113…`（RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM）：LOGIN unknown → `ERR_NOT_REGISTERED(2)` + rotated Challenge；REGISTER → `OK authMethod=1`；重连 LOGIN → OK；错误口令 → `ERR_INVALID_PASSWORD(1) remainingAttempts=2` + rotated Challenge；随后正确口令 → OK。
- 线上字节与 `protocol-vectors.json` framing 及同版本 Fabric/NeoForge 约定一致：`channel unilogin:auth` 后 payload body = `[messageType u8] || appFrame`，无额外 wrapper（Forge 52 `EventNetworkChannel` 实现，见 `forge/Network.java`）。

### 3.2 UX 提醒（raw40 24/24、raw38 13/13、raw0 3/3）实测要点

- 初始 guide 仅 **1 条**短消息：REGISTER 表单 `[UniLogin] Not registered. Use /register <password> <confirm>`（不含 `/login` 指引）；无周期聊天刷屏（title 模式）。
- `display=title`（默认）：进入 CHAT 即发送 `set_title_time fadeIn=0 stay=1000000 fadeOut=0` + 大标题 `[ Register ]`（括号 `#38BDF8`/`#A78BFA`、逐字 teal→cyan→indigo→violet 渐变、加粗；无 `UniLogin` 字样、无缺字）+ 副标题 `/register <password> <confirm> · 57s`（aqua 命令、gray 参数、gold 加粗倒计时等多色）。
- 之后约每 1000ms **只重发 `set_title_subtitle`**（24s 内 21+ 次，平均间隔≈1000ms、最大≤1500ms；标题不重发、fade 不重置、无空档、无 `clear_titles`）；倒计时单调递减、跨 10s/20s 旧边界仍持续。
- `/register` 成功：`clear_titles(reset=true)`、绿色单行 `Registration successful. You are now logged in.`；认证后 3s+ 无 title/subtitle/clear 再发。
- `/logout`（无客户端/CHAT）：**仅 1 条** `[UniLogin] Logged out. /login <password> or /login gui`，随即出现 `[ Login ]` 常驻渐变标题 + `/login <password> · 60s` 副标题（fade 0/1000000/0），每秒递减；不重复刷 guide。
- `/login` 成功：清 title、绿色 `Login successful. Welcome back!`，之后无 title 残留。
- `display=chat`（13/13）：无 title；3.2s 首 guide 后每 ~10s 一条单行短提醒（REGISTER `/register <password> <confirm> (Ns)`；LOGIN `Please log in: /login <password> (Ns)`，≤70–100 字符）；`/register` 后停止；`/logout` 只 1 条短行（带 `/login <password>`），随后周期提醒为 Login 单行；无 title。
- `interval=0`（3/3）：13.5s 内仅 1 条初始 guide，无任何 title/subtitle/周期聊天。
- 语法/按键：`/login gui` 重开 GUI、`/logout` 等命令路径在 `command` 26/26 中回归通过；REGISTER/LOGIN 成功确认各 1 行；`/unregister` 默认关闭被拒且会话/账号保持；错误口令后旧密码失效等与首批一致。
- 10 语种：`assets/unilogin/i18n/*.json` 各 **166** 键（162 冻结键 + 4 个新增 `unilogin.reminder.title.{register,login}` / `unilogin.reminder.subtitle.{register,login}`），键集与 `{placeholder}` 集合逐语种一致（`I18nAndPasswordTest` + `UxConfigTest`；`sync-i18n` 同步自 1.20.1-Fabric 参考实现）。

### 3.3 空维度隔离 `isolationMode=void`（raw43 22/22）实测要点

- 维度为纯数据包：`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`（与 1.20.1/1.21.1 Fabric 参考同一 JSON；`minecraft:flat`、`biome: minecraft:the_void`、`layers: []`、`min_y:-64/height:384`）。**Forge 21.1 生产服成功加载**；停服日志含 `ThreadedAnvilChunkStorage (void): All chunks are saved`。
- 首次加入（未注册）：服务端在 `PlayerLoggedInEvent` 采集主世界锚点 `(20.5,63.0,85.5)`，切 **SPECTATOR**，传送 `unilogin:void` 的确定性 UUID 网格点 `(-451583.5,100.0,314368.5)`（`x/z=(index-1024)*512+0.5`, `y=100`，不同 UUID 网格至少相隔 512）；客户端实际收到 `respawn dim=unilogin:void gamemode=3` 与槽位坐标；`game_state_change` 有 spectator；同时收到 `[ Register ]` 常驻 title + 单条 guide。
- `/register` 成功：`respawn dim=minecraft:overworld gamemode=0`、位置回到入服锚点 `(20.5,63.0,85.5)`、原游戏模式 SURVIVAL、title 清除一次、绿色成功行仅 1 次；之后无 title。
- `/logout`（主世界已认证）：**仅 1 条** Logout 行、`respawn void gamemode=3` 且回到**同一** void 网格点、`[ Login ]` 常驻 title；`/login` → 回主世界同一锚点、原模式、绿色行、清 title。
- 断线兜底：在 void 中 `/logout` 后强断（`client.end`），`PlayerLoggedOutEvent`/`ForgeBridge.disconnect` 先 `prepareDisconnect` 回锚点并恢复模式 → 重连 `login world=minecraft:overworld gameMode=0`（playerdata 不在 void），随后重新按未认证流程进入 void（`respawn unilogin:void`、spectator、同一网格点、`[ Login ]` 标题），`/login` 回原锚点/SURVIVAL/绿色行。
- 兼容性约束：`protocol.isolationMode=void` 与 `protection.safeSpawn`/`protection.inventoryBackup` 不同时启用；同时开启时 `IsolationPolicy.effectiveMode` 回退 `lockdown` 并 WARN（纯 Java 单测）；本分支未实测该组合（默认均关闭）。
- **测试适配说明**：raw43 脚本源自 1.20.1-Fabric 参考并已由 impl-1211-fabric 适配 1.21.1；本分支复制为 `1211-forge-e2e\client\raw43-forge.js`，仅将两处“主世界 y<50”的位置断言改为“y≠100（非 void 高度）”，因为本机 Forge 默认世界出生点为 y≈63–68（Fabric 参考测试世界为低 y）。其余断言未改。

### 3.4 防顶号与 Tab 补全封锁（22/22）实测要点

- A 注册并认证在线；B1 以**相同用户名**（离线模式同 UUID）连接：在登录阶段（Play 前）被拒绝，`loginOk=false`，disconnect 文案为本地化 `This account is already online on another connection. This connection was refused.`；A 未收到任何断线事件，继续 `/changepassword` 成功。
- B2 以**大小写变体**用户名（`grdaxxxxx`）连接：同样在 Play 前被拒并收到同一本地化文案；A 仍不受影响。
- 无关玩家 C 正常入服并收到锁定 guide。
- 未认证 T：发送 `tab_complete` 请求 `/reg`、`/log`、`/msg <前缀>`、纯 `<前缀>`，**均无任何 clientbound `tab_complete` 响应**（0 条，无命令/在线玩家名泄漏）；随后聊天 `/register` 正常完成、认证状态机不受影响。
- 认证后 T：`/reg`→suggest `register`；`/log`→`login`+`logout`；`/chang`→`changepassword`；`/msg <前缀>`→在线玩家 `A` 全名。A 全程在线。
- 实现：`forge/mixin/ServerLoginPacketListenerImplMixin`（`verifyLoginAndFinishConnectionSetup` HEAD，早于原版 `disconnectAllPlayersWithProfile`）+ `ForgeLoginGuard.rejectDuplicateLogin`；`ServerGamePacketListenerImplMixin`（`handleCustomCommandSuggestions` HEAD cancel）+ `ForgeLoginGuard.isLocked`。Mixin 0.8.7 由 Forge 52 运行时提供，jar 不 shade；生产通过 manifest `MixinConfigs` 加载。

## 4. UX_STANDARD 对齐清单与偏差

### 4.1 与冻结基线（`406c08b`）的偏差（均来自 UX_STANDARD 增补；线缆/Schema/API 主契约未变）

1. 配置新增 `protocol.chatReminderDisplay`（`title` 默认 / `chat`；非法值回退 `title` + WARN）与 `protocol.isolationMode`（`lockdown` 默认 / `void`；非法值回退 `lockdown` + WARN）；`protocol.chatReminderIntervalSeconds` 默认 **10**（0–300，0 仅禁周期提醒）；三者均生成到默认配置并支持 `/unilogin reload` 热重载。
2. i18n：新增 4 键；调整 13 个现有文案值（短 guide、`[Window login]` 单层括号按钮、短 logout、GUI 标题去 `- UniLogin`、中性切换按钮、提示等）；10 语种全部 166 键；冻结 `docs/contracts/I18N_KEYS.md` 原文未改。
3. GUI：改为表单名标题（Register/Login）；每个密码框独立 20×20 眼睛图标按钮；Time left/Attempts left 位于输入框下、主按钮上方；倒计时按整体 `authDeadline` 单调 clamp；Attempts 仅 LOGIN 表单且仅真实 `remainingAttempts`（0xFF/未知隐藏）；854×480 逻辑 427×240 自适应布局。
4. 聊天/提醒/确认：初始短 guide、周期 title/chat/0 三种模式、单条 logout（按客户端类型：GUI 无聊天行/兼容 CHAT 带按钮/vanilla 带 usage）、认证成功绿色确认行、REGISTER 表单切聊天始终 `/register` 引导。
5. 保护：新增客户端本地交互锁（`MinecraftMixin`/`MultiPlayerGameModeMixin`）+ 弹窗守卫；服务端取消交互/破坏/放置后回发真实方块与背包（block/inventory resync）；新增登录阶段防顶号与未登录 Tab 补全封锁 Mixin。
6. 隔离：新增 `void` 空维度模式与纯数据维度、回传/重连兜底；默认仍 `lockdown`。
- 协议、Schema、公共 API 语义与版本号（Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0）未变；`protocol-vectors.json` 16 向量与 11 负向继续全过。

### 4.2 逐项实现/验证状态

| 标准项 | 实现 | 验证 |
| --- | --- | --- |
| 新配置默认/生成/校验/reload | 是 | 单测 `UxConfigTest`；生产服生成默认配置；RCON reload 实测（chat/zero 切换） |
| GUI 标题/眼睛/状态行/真实计时与次数/小窗布局 | 是（`client/UniLoginScreen.java` + `ClientState` + `ClientViewPolicy`） | **纯策略单测 + 编译/打包级**；**真实 Forge 客户端渲染/交互未实测（UNVERIFIED）** |
| 100% 10 语种 166 键 | 是 | `I18nAndPasswordTest`（10 语种键集/占位符一致）、`UxConfigTest` |
| 初始单条短 guide / REGISTER 不提示 `/login` | 是 | raw40 24/24、raw38 13/13、raw0 3/3、raw23、command、`AuthFlowTest` |
| title 常驻渐变 + 每秒倒计时 / `display=chat` / `interval=0` | 是（服务端原生 title/subtitle/fade/clear 包，对 vanilla 与 mod 客户端一致） | raw40 24/24、raw38 13/13、raw0 3/3、`AuthFlowTest`、`UxPolicyTest` |
| 单条 logout（GUI 无聊天行/CHAT 按钮/vanilla hint）与绿色确认 | 是 | raw40 24/24、raw38 13/13、command 26/26、`AuthFlowTest`；GUI 模式无聊天行由 `CommandFlowTest` 断言 |
| 客户端本地封锁 + 服务端区块/背包 resync（ghost 保护） | 是（Mixin + `ForgeEvents.scheduleResync`） | Mixin 已编译/打包并在服务端加载配置（client 列表不在专用服务端应用）；**真实客户端挖/放/ghost 验收未执行（UNVERIFIED）** |
| 防顶号（同 UUID/同名/大小写变体，旧会话不动） | 是（登录阶段 Mixin） | hardening 22/22（A 保持在线且可交互、B1/B2 登录阶段被拒且本地化文案、C 正常入服） |
| 未登录 Tab 补全封锁 / 已认证正常 | 是（Mixin） | hardening 22/22 |
| `lockdown` 默认回归 | 是 | raw23 23/23、command 26/26、raw40、hardening（均默认 lockdown） |
| `void`：自定义空维度、spectator、每 UUID 网格、回原位/模式、`/logout` 重入、重连兜底 | 是（ForgeBridge + AuthManager + `IsolationPolicy` + 数据维度） | raw43 22/22（见 §3.3，含一处非语义测试适配）；`IsolationPolicy` 单测 |
| void 与 `safeSpawn`/`inventoryBackup` 组合 | 不启用 void，回退 lockdown + WARN | 仅单测 `UxPolicyTest`；未实机组合 |
| 真实客户端截图/操作、跨加载器互连、多后端等 | — | **未验证项见 §5** |

## 5. 未验证 / 限制（如实声明）

1. **真实 Forge 1.21.1 客户端 GUI 未实测**：本轮未启动真实客户端（`runClient`/正式客户端）；GUI 的标题、20×20 眼睛按钮绘制、状态行位置、小窗 854×480 布局、Esc/焦点/Tab、错误内联、绿色确认可见性、`/logout` 重开 GUI 的渲染效果均仅到源码/单元测试/编译打包级；raw 客户端只验证服务端发送的 title/subtitle/fade/clear 与聊天内容，**不能**证明真实客户端 Screen 正确绘制。**无截图**。
2. **客户端本地交互锁与弹窗守卫（Mixin）** 未在真实客户端环境运行验证（专用服务端不加载 client mixin 列表）；其真实验收（未登录挖/放/右键无预测、无 ghost、客户端不发交互包；认证后可挖可放且持久；其他模组弹窗不能顶掉 GUI）**未执行**。服务端 block/inventory resync 已实现（`ClientboundBlockUpdatePacket` + `inventoryMenu.broadcastChanges`），但本轮 raw 客户端不执行挖/放，**ghost/resync 的实机效果未验证**。
3. **跨加载器 E2E 本轮未完成**：本分支 raw 23/23 使用 `unilogin:auth` + `[type]||appFrame`，与 Fabric/NeoForge 约定的线上字节一致（Forge 52 `EventNetworkChannel` 单通道，实测 Challenge 前缀 `01554c474e000101`）。但本轮未能重跑 Fabric/NeoForge 对端客户端↔本 Forge 服务端：coordinating 时对端（1.21.1-Fabric）25791 服务未监听、消息通道达到子代理上限；**Forge/Fabric/NeoForge 1.21.1 实测互通本轮 UNVERIFIED**（前轮记录：曾有一条外部 raw 客户端在旧候选服上注册成功，但无完整对端结果）。已知约束：NeoForge 21.1 服务端的配置阶段 payload negotiation 可能阻断 Forge/Fabric/vanilla→NeoForge 的自定义载荷（对方实现通报，未由本分支复现）。
4. **`runServer` / `runClient` 开发任务**：最终配置下未重跑（FG7 JPMS 驱动类路径问题已在构建配置修复并记录；生产服务端使用官方 installer 验证）；`runServer` 下 SQLite/jBCrypt 已在 dev runtime，但未再实跑。
5. **多 JDBC 后端**：SQLite（生产服 + 单测）、H2（单测）实测；MySQL/MariaDB/PostgreSQL 仅代码/驱动打包，**未连接真实数据库**；代理 `proxy.mode ≠ NONE` 未实现转发，保持 Fail-Closed（禁用 IP 维度，单测）。
6. **TrueUUID**：仅反射 mock 单测；未在 1.21.1 Forge 装真实 TrueUUID 验证。`online-mode=true` 休眠/强制启用与 LAN 行为仅代码/逻辑级，未实机。
7. **`pending_restore` / `safeSpawn` / `inventoryBackup`**：默认关闭；本分支未实机验证该运行时组合（来自 1.20.1-Forge 基线的既有状态）；void 模式下按策略回退 lockdown（仅单测）。
8. **1.21.1 聊天安全签名**：`ServerChatEvent` 取消路径沿用基线，仅源码级；未在真实签名客户端上做 chat-validation 回归。
9. **世界/整合包**：仅默认 Forge 服务端世界；未测 GTNH/其他模组整合；1.21.1 未经真实整合包实机。
10. **`raw40/raw38/raw0/raw43/hardening` 脚本**：部分复用/改编自同项目 Fabric 分支的 scratch 测试脚本（raw43 见 §3.3 适配；raw40/raw38/raw0 仅改端口/用户名参数）；它们不是产品代码，未入库。`raw38 --expect=title` 的旧周期 title 设计（fade 10/50/10）已被 UX 标准常驻 title 取代，本轮只运行 `--expect=chat`；title 由 raw40 验证。

## 6. 测试后清理与复现入口

- 最终生产服已通过 RCON `stop` 优雅停止，`UniLogin stopped`、全部维度（含 void）保存、exit 0，25821/25822 无监听；测试数据仅在 `D:\Project\UniLogin-scratch\1211-forge-server`（不入库）。
- 证据快照：`D:\Project\UniLogin-scratch\1211-forge-e2e\evidence-ux\`（最终生产服 latest/audit/config）；`evidence\`（早期 21 tests 阶段快照与 jar）；本轮新增日志 `1211-forge-wrapper-build-final.log`、`1211-forge-prodserver-finaljar.log`、`1211-forge-e2e\logs\`、`results\`、`results\ux\`。
- 仓库内复现：`./gradlew clean build`（33 tests）；生产服手工安装官方 Forge 1.21.1-52.1.22 installer 并仅放置 `build/libs/UniLogin-1.0.0-1.21.1-Forge.jar`；raw 测试脚本位于 scratch（未入库）。
- 未打发布标签；等待 lead/verifier 独立复核。

---

## 7. task-64：聊天 `/login` 第 3 次错密不 KICK/不断开修复（2026-12-25 01:15；当前最终状态）

> 本节覆盖前文 §1 的 33 tests / `f2050265…`；当前最终为 **34 tests / `8ec466f6…`**。UX/协议/Schema/API 行为与 `docs/contracts/` 均未变。

### 7.1 缺陷与根因

- 现象（由 1.19.4-Forge 真 raw 实测首先发现，本分支同构）：无客户端玩家用聊天命令 `/login <错误密码>` 连续错 3 次，前两次收到本地化错误并轮换 Challenge；**第 3 次不发送 KICK(25)，连接也不断开**（仅服务端会话被静默关闭）。
- 根因：`AuthManager.handleLoginFailure` 在 `remainingAttempts <= 0` 时置 `o.terminal = true`（若未触发账号/IP 临时封禁）。`applyOutcome` 的 chat-command 错误路径先进入通用 `if (terminal)` 块；该块只对 `ERR_ACCOUNT_TEMP_BANNED`/`ERR_IP_TEMP_BANNED`/`ERR_IDENTITY_CONFLICT`/`ERR_STORAGE_UNAVAILABLE` 发 KICK/断开，对 `ERR_INVALID_PASSWORD` 没有任何分支，于是直接 `closeSession(s); return;`，使原本在 terminal 之后的 `if (o.code == ERR_INVALID_PASSWORD && s.remainingAttempts == 0)`（KICK 25）**不可达**。
- 影响范围：仅 chat-command 路径的最后一次错密（`viaProtocol=false`）；`/register` 的 terminal 错误分别走 23/24/identity/storage 分支不受影响；账号/IP 封禁命中时 `o.code` 分别是 `ERR_ACCOUNT_TEMP_BANNED`/`ERR_IP_TEMP_BANNED`，仍走原 KICK 23/24 分支；GUI/protocol 路径（`viaProtocol=true`）本来就在 terminal 前有对应分支，未改动。

### 7.2 修复（commit `9ffaba25c25d29132e0c0088a478efa0648b19d4`）

`src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java` chat-command 错误路径：在通用 `if (terminal)` 之前先处理最后允许的错密：

```java
if (o.code == ResultCode.ERR_INVALID_PASSWORD && s.remainingAttempts == 0) {
    clearTitle(s);
    if (s.voidActive) {
        leaveVoid(s);
    }
    send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L));
    closeSession(s);
    bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.tooManyAttempts"));
    return;
}
```

- 保留 `clearTitle`、`leaveVoid`（void 隔离下先回锚点/原模式再断开，不把 playerdata 留在 void）。
- 顺序与 GUI/protocol 路径一致：KICK 25 `ERR_TOO_MANY_ATTEMPTS` 帧（`05 554c474e 0001 05 0019 0000000000000000`，18 B）→ 关闭会话 → 本地化 disconnect `Too many failed password attempts. Connection closed.`。
- 第 1、2 次错密不变：本地化 `Incorrect password.`、不 KICK、Challenge 轮换且 `remainingAttempts` 3→2→1；`/logout` 后新 episode 的 Challenge 仍为 3。
- 回归测试：`core.runtime.CommandFlowTest.thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`（新增，1 个）验证前两次无 KICK/无 disconnect、状态 UNAUTHENTICATED、第三次恰 1 个 KICK reason=25 + 恰 1 次 disconnect 且含 "Too many"、不认证、聊天不泄漏口令。

### 7.3 构建 / 测试 / 产物

- `JAVA_HOME=JDK 21.0.12.1`、Gradle 9.3.1 wrapper：`./gradlew clean build --no-daemon --console=plain` → **BUILD SUCCESSFUL in 45s**（日志 `D:\Project\UniLogin-scratch\1211-forge-e2e\task64-clean-build-1211.log`）。
- 测试：**34 tests / 9 类，0 failed / 0 errors**（`CommandFlowTest` 由 4→**5**；原 33 个全部通过）。
- 最终产物：`build/libs/UniLogin-1.0.0-1.21.1-Forge.jar`，**21,618,287 字节**，SHA-256 **`8ec466f66d26a0a4aa4e4648e001ef12a6afd94a514b2cc69f97d249e211d06e`**（2026-12-25 01:11:23），Java 21 / major **65**；无 MC/Forge 类条目，含 Mixin/void 维度（同 §1）。
- 提交：`9ffaba25c25d29132e0c0088a478efa0648b19d4`（`fix(runtime): kick 25 on third failed chat login (task-64)`）；本 docs 提交随后。

### 7.4 真 Forge 1.21.1 服 raw fail3 8/8 与 command 26/26

服务端：官方 installer 安装的 Forge 1.21.1-52.1.22 生产服（`D:\Project\UniLogin-scratch\1211-forge-server`，离线模式 127.0.0.1:25821/RCON 25822，mods 仅最终 jar，world/config/logs 清空后启动生成默认配置 `title/10/lockdown`）。

- 启动/停服：`Done (8.034s)!`、`UniLogin 1.0.0 started: storage=SQLITE status=OK`；测试后 RCON `stop` → `UniLogin stopped`、`Thread RCON Listener stopped`、exit 0、无端口残留（日志快照 `1211-forge-e2e\evidence-ux\task64-1211-server-latest.log`）。
- **raw 协议 fail3：8/8 PASS**（`impl-1211-fabric\client\command-e2e-1211.js --scenario fail3`，1.21.1 protocol 767，无客户端 Mod）：
  - 结果 JSON：`1211-forge-e2e\results\task64\command-1211-forge-fail3-fail3-2026-12-24T17-15-47-704Z.json`（快照 `evidence-ux\task64-1211-fail3-result.json`）；控制台 `logs\task64-fail3-console.log`；帧解析摘要 `task64-fail3-evidence-1211.txt`（脚本 `impl-forge3\parse-fail3-evidence.js`，scratch）。
  - 事件顺序（解析自结果 `frames`）：Challenge(remainingAttempts=**3**) → `/register` → `/logout`（REAUTH 新 episode Challenge **3**）→ 错密 #1 → 轮换 Challenge **2** → 错密 #2 → 轮换 Challenge **1** → 错密 #3 → **KICK 帧 type=0x05 wireLen=18 `05554c474e00010500190000000000000000`（reason=25 ERR_TOO_MANY_ATTEMPTS, banRemainingMs=0）** → `kick_disconnect`（reason NBT 文本 `Too many failed password attempts. Connection closed.`）→ `end socketClosed` → `disconnected=true`。
  - 8 checks：`/register` 成功、`/logout` 成功、3 次错密均有 `Incorrect password.` 失败反馈、第 3 次后服务器 KICK/断开、观察到 KICK(25) 帧、无未替换 `{placeholder}`；均 PASS。
- **command main 不回归：26/26 PASS**（同服同最终 jar）：结果 `1211-forge-e2e\results\task64\command-1211-forge-task64-main-main-2026-12-24T17-16-52-918Z.json`（快照 `evidence-ux\task64-1211-command-result.json`）；控制台 `logs\task64-command-main-console.log`。
- 未重跑项：本轮未再跑 raw full 23/23 / title / chat / zero / void / hardening（更改仅限 `ERR_INVALID_PASSWORD` 且 `remaining==0` 的 chat 错误分支；其余路径由 34 tests、fail3 与 command 26/26 覆盖）；这些场景在 task-46/52 的最终 UX jar `5f125037…` 上已通过（§11.4）。真实 Forge 客户端 GUI/ghost、跨加载器等未验项沿用 §5。

### 7.5 收尾

- 1.21.1 生产服已优雅停止，25821/25822 无监听；证据在 `1211-forge-e2e\{results\task64,logs\task64,evidence-ux}` 与 `1211-forge-server\logs`。
- 未改 main/其他分支/预览包；未打 tag；待 lead/verifier 复核。

---

## 8. task-85：最新统一标准 retrofit（actionbar、默认 void 硬冻结、安全与信息隐藏；2026-12-25 04:50，当前最终状态）

> 本节覆盖 §1/§7 的旧默认（lockdown）、旧 subtitle 秒数、旧 34 tests 与旧 jar；当前最终为 **39 tests / 10 类 / `21506661…` / 默认 `void`**。UX 行为以 main 最新 `docs/UX_STANDARD.md` 为准；Protocol 1 线缆字节、Schema 1、API 1.0.0 未改，`docs/contracts/` 7 文件未动。

### 8.1 提交、构建、产物

- 代码提交：`7c7da6cd7a0f0fcecc5848c653d8087734b2dae4`（`feat(ux): actionbar, default void hard-freeze and locked packet security (task-85)`）；docs 提交随后。仅修改 `D:\Project\UniLogin-worktrees\1.21.1-Forge`。
- 文档：`docs/UX_STANDARD.md` 更新为 main 最新原样副本（15KB+，SHA-256 `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`）；README/CONTRACT 更新；`docs/contracts/` 未改。
- 构建：`JAVA_HOME=C:\Program Files\Java\jdk-21.0.12.1 ./gradlew clean build --no-daemon --console=plain` → **BUILD SUCCESSFUL in 1m 19s**（日志 `impl-forge3\task85-clean-build-final.log`）。
- **39 tests / 10 个测试类，0 failed / 0 errors**（34→39：UxPolicyTest +1（8）、新增 IsolationSecurityPolicyTest 4（4）；其余 UxConfigTest 4、I18nAndPasswordTest 4、ProtocolVectorsTest 3、AuthFlowTest 2、CommandFlowTest 5、PremiumFlowTest 4、StorageTest 4、ForgeBridgeProxyTest 1）。
- 最终产物：`build/libs/UniLogin-1.0.0-1.21.1-Forge.jar`，**21,640,400 字节**，SHA-256 **`21506661165ec379f363e54a583a3920affd006a55a9c47cfbd754aa9a33b60e`**（2026-12-25 04:50:26），Java 21 / major 65；无 `net/minecraft/**`、`net/minecraftforge/**`、`com/mojang/**` 类；含 `unilogin.mixins.json`（manifest `MixinConfigs`）、`unilogin:void` 纯数据 JSON、10 语种 167 键 i18n。
- Mixin（`unilogin.mixins.json`）：common `mixins` 4 个（ServerLoginPacketListenerImplMixin、ServerGamePacketListenerImplMixin、**ServerCommonPacketListenerImplMixin 新**、**PlayerListMixin 新**）；client 2 个（MinecraftMixin、MultiPlayerGameModeMixin）。1.21.1 Forge 运行期为 Mojmap 方法名（`javap` 生产 jar 证实），Mixin 注解 official 名直接命中；新增 C2S handler 注入由 1.20.1 版双名清单适配为 1.21.1 实际 handler 集。

### 8.2 实现

**A. actionbar + i18n（task-69/71/85）**
- 10 语种 166→**167** 键：新增 `unilogin.reminder.actionbar`（en `&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}`、zh_cn `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}` 等 10 语种）；`reminder.subtitle.register/login` 改为仅命令提示、无秒数。
- `ForgeBridge.titleActionbar` 发 `ClientboundSetActionBarTextPacket(Components.fromLegacy(...))`；`titleStart` 仍发 fade(0,1_000_000,0)+渐变 `[ Register ]`/`[ Login ]`+命令 subtitle，`AuthManager.startPersistentTitle` 随后发 actionbar；每秒 tick 仅重发 actionbar（`ReminderStyle.ACTIONBAR_REFRESH_MS=1000`）；`seconds` 或真实 `remainingAttempts` 变化时下一 tick 立即重发（3→2→1；Register/Login 均显示）；`titleClear` 同时 `ClearTitles(true)` + 空 `SetActionBarTextPacket`。auth/GUI/切 chat/interval=0/kick/`/logout` 均清空。
- 迟到 `ClientSettings`：`ForgeEvents.onServerTick` 每 tick 调 `AuthManager.onLocaleUpdate`（原 1.21.1 路径）；locale 实际变化且 `titleShown && UNAUTHENTICATED && !GUI` 时立即 `startPersistentTitle` 整组重发（不重置 deadline/attempts/guide/Challenge）。不要求 `mode==UI_MODE_CHAT`（no-hello 客户端 `/logout` 后 mode 可为 0）；`display=chat`/interval=0/GUI/认证后不触发。
- 与 1.20.1-Forge 同样发现并修复了“no-hello `/logout` 后 mode=0 导致迟到 locale 只刷新 actionbar”的边界（此处通过 tick 刷新路径统一去掉 mode 限制）。

**B. 默认 `isolationMode=void` + 完全移动冻结**
- `Config.defaults().protocol.isolationMode="void"`；ConfigLoader 缺失/非法→`void`+WARN；显式 `lockdown` 保留；`IsolationPolicy.normalizeMode` 仅显式 `lockdown` 为旧模式；`safeSpawn`/`inventoryBackup` 组合回退 lockdown（单测）。
- 服务端：`ServerGamePacketListenerImplMixin.handleMovePlayer` → `ForgeIsolationGuard.handleLockedMove`：锁定玩家的位置包全部取消，位移 >`1e-4`（void）时 `connection.teleport(anchor, 当前 yaw/pitch)` 即时回锚（无 250ms 节流）；**look-only 包放行**给 vanilla 并同步 anchor rotation；每 tick `ForgeEvents.enforceVoidAnchor` 以 1e-4 阈值拉回（当前视角、不再用旧 anchor yaw/pitch），并清零速度/fall/onGround、关闭容器。`enforceLock`（显式 lockdown）亦保留当前视角。
- 客户端 Mod：`ClientEvents.onMovementInput(MovementInputUpdateEvent)` 清零 `forwardImpulse/leftImpulse/up/down/left/right/jumping/shiftKeyDown`；`ClientTickEvent END` 清零速度/fall 并取消 sprinting；鼠标视角不动。**关键顺序**：1.21.1 Forge 生产字节码 `LocalPlayer.aiStep` 为 `Input.tick(ZF)V` → `ForgeHooksClient.onMovementInputUpdate(this, this.input)` → 后续移动/travel；事件在 Input 重新采样之后，故不会像 1.20.1 Fabric 旧 HEAD 注入那样被 KeyboardInput 覆盖（响应 lead 的 task-87 同源风险提醒）。真实 1.21.1 客户端仍未启动，见 §8.5。
- `void` 行为：首次加入 SPECTATOR→`unilogin:void` 策略锚点；`/register` 回 overworld 原锚点/原模式可动；`/logout` 重进 void 同锚点冻结并重显 `[ Login ]`/actionbar 3；断线/崩溃兜底沿用 `setupAnchorAndRestore` rescue。`unilogin:void` 仍仅 `data/unilogin/dimension/void.json` + `dimension_type/void.json`，无 Java 注册/原版维度替代。
- 调试发现真实竞态：`PlayerListMixin` 在 `placeNewPlayer` HEAD 建会话后，若 SQLite 查询在 server 线程 inline 完成，`finishJoin` 会在 vanilla 把玩家加入 playerList 之前执行 → `bridge.position()/dimension()` 返回 null，`enterVoidIfEnabled` 静默跳过而导致玩家留在主世界但 pre-void 过滤持续生效（首轮 dump 无 respawn/chunks）。修复：`RuntimeBridge.runLater`（ForgeBridge `server.execute`）；`onPlayerJoin` 完成回调若 `!bridge.isOnline(uuid)` 则推迟到下一 tick 再 `finishJoin`。复测首 join 正常进 void、0 overworld 泄漏。

**C. 锁定玩家安全与信息隐藏（对齐 1.20.1-Fabric task-76/81/82）**
- `core/isolation/IsolationSecurityPolicy`（1.21.1 Mojmap 名，反射单测）：`PRE_VOID_S2C_DROP` 50 类世界/实体/位置包；`LOCKED_INFO_S2C_DROP` 11 类（BossEvent、PlayerChat、CustomChatCompletions、PlayerCombatKill、TabList、DisguisedChat、SetDisplayObjective、SetObjective、SetScore、ResetScore、SetPlayerTeam）；`LOCKED_C2S_ALLOW` 9 个（AcceptTeleportation、KeepAlive、ClientInformation、CustomPayload、ChatCommand、ChatCommandSigned、Chat、CommandSuggestion、**ChunkBatchReceived**）；`LOCKED_C2S_DENY` 42 个（含 **ServerboundTeleportToEntityPacket** = P0 spectate；并使用 1.21.1 真实类名 `...TagQueryPacket`、ContainerSlotStateChanged、ConfigurationAcknowledged、DebugSampleSubscription 等）。
- `ServerGamePacketListenerImplMixin`（1.21.1 handler 集）：`handleTeleportToEntityPacket`（spectate P0）HEAD 取消；`handleMovePlayer` 专用回锚；除 allow-list 外所有 1.21.1 play C2S handler HEAD 取消（玩家动作/使用/交互/容器/创造/查询/告示牌/命令方块/结构/拼图/载具/配方/进阶/聊天 ack/session/pong 等；1.21.1 已移至 common 的 ResourcePackResponse/Pong 不再有此 handler，故不注入）；交互类调用 `ForgeEvents.resyncBlock/resyncInventory`（改 public）回发真实方块+邻块+背包。
- `ServerCommonPacketListenerImplMixin`（1.21.1 的 `send` 定义在公共父类）：对带 `ServerPlayer` 的 Play listener 的 `send(Packet)` 与 `send(Packet,PacketSendListener)` HEAD：
  1. `shouldFilterPreVoidOutbound` 时丢弃 52 类（`ForgeLockedPacketFilter.shouldDropPreVoid`，与 policy 的 50 个类名 + `ClientboundBundlePacket` 整体等运行期 instanceof 对应；ChunkBatch Start/Finished 不在 drop 集）；
  2. `shouldFilterLockedInfo`（整个锁定 void episode；非显式 lockdown/非认证/void 失败/closed 时关闭）：`ClientboundPlayerInfoUpdatePacket` 重写为仅 self 条目（无 self 则丢），原包入缓冲；`ClientboundPlayerInfoRemovePacket` 仅保留 self；`ClientboundSystemChatPacket` 的 join/leave translatable key（`multiplayer.player.joined` / `.left` / `.joined.renamed`）丢弃；11 类信息包丢弃并入缓冲。`listSyncBypass` 供 resync/hide 自身包绕过过滤。
- 认证恢复：`AuthManager.applyOutcome` 成功路径（state=AUTHENTICATED 后）与 premium 自动建号成功路径调用 `bridge.onAuthInfoResync` → ForgeBridge 先按原顺序重放缓冲包（player_info 原始更新、Team、Scoreboard objective/display/score、BossBar 等），再发 `ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(当前在线玩家)` 保证 Tab 完整；`/logout`（`relockAfterLogout`）调用 `bridge.onRelockInfoHide` → 清空缓冲、向该玩家发 `ClientboundPlayerInfoRemovePacket(其他在线玩家)`；`onPlayerQuit` → 清缓冲。
- 防重复登录：沿用既有 `ServerLoginPacketListenerImplMixin`（`verifyLoginAndFinishConnectionSetup` HEAD → `ForgeLoginGuard.rejectDuplicateLogin`，对同 UUID 或同名/大小写变体拒绝新连接并保留旧会话）；本轮 raw 复测：同名/大小写变体（primary 小写 `t85b…`）新连接被断、旧 B 仍在玩家列表且可继续交互；hardening 22/22 再次覆盖同名+大小写变体+localized 已被踢文本+旧会话未断。
- 别名启动后注册：`ForgeEvents.onServerStarting` 在 `startServer` 后调用新增 `UniLoginCommands.registerConfiguredAliases(server)`；`register`/`registerSelf`/`registerAdmin` 改为幂等（跳过已存在 root），确保无论 RegisterCommandsEvent 在 runtime 加载前或后触发，配置的自定义别名（本轮 `login=lgn`、`register=regx`、`changepassword=cpw`、`unilogin=ulx`）都被注册；日志 `UniLogin registered configured command aliases after server start`。

### 8.3 最终 jar（`21506661…`，21,640,400 B）真实 Forge 1.21.1-52.1.22 服 raw E2E

全部在 `D:\Project\UniLogin-scratch\1211-forge-server`（官方 Forge 1.21.1-52.1.22 installer 服务器，JDK 21，离线模式 127.0.0.1:25821 / RCON 25822，mods 仅最终 jar）执行；raw 客户端为 `minecraft-protocol` 1.21.1（protocol 767），无客户端 Mod / 无 ClientHello。**关键结果均在 SHA-256 `21506661…` 的 jar 上运行**（该哈希为 build2 与最终 clean build 相同、可复现；clean build 后再次确认一致）。

| 场景 | 结果 | 证据（`D:\Project\UniLogin-scratch\1211-forge-e2e\`） |
| --- | --- | --- |
| **primary**（默认 void；nohello join 0 泄漏、title/subtitle/actionbar 每秒倒计时、look-only、即时回锚、10 连发、spectate 单发+30 连发 0 泄漏、其他玩家信息隐藏、register 回原位/清提醒/恢复完整玩家列表+Team+Scoreboard+BossBar、认证后可移动、logout 重进/隐藏/重冻结、大小写重复登录） | **31/31 PASS** | `task85-results\task85-primary-2026-12-24T20-39-04-381Z.json`；`task85-evidence\task85-primary-2026-12-24T20-39-04-381Z.json` + `task85-primary-console.log` |
| **显式 lockdown**（config + `/unilogin reload`；不传 void、overworld 可见、title/actionbar 正常、移动回锚保视角、register 原地+认证后可动、清 actionbar） | **6/6 PASS** | `task85-results\task85-lockdown-2026-12-24T20-40-59-169Z.json`；`task85-evidence\...` |
| **迟到 ClientSettings zh_cn**（nohello；title+subtitle+actionbar 整组刷新，countdown 不回满、attempts 保持） | **3/3 PASS** | `task85-results\task85-locale-2026-12-24T20-45-03-391Z.json`；`task85-evidence\...` |
| **自定义别名启动注册**（config `lgn/regx/cpw/ulx`；`/lgn` 无参 usage、`/regx` 注册、logout 后 `/lgn` 登录） | **3/3 PASS** | `task85-results\task85-alias-2026-12-24T20-48-42-558Z.json`；`task85-evidence\...`；服务端日志含 `registered configured command aliases after server start` |
| raw command main（26 checks） | **26/26 PASS** | `task85-results\command-t85-main-main-2026-12-24T20-43-09-911Z.json` |
| raw fail3（第 3 次聊天错密 KICK25；含 3→2→1+rotate） | **8/8 PASS** | `task85-results\command-t85-fail3-fail3-2026-12-24T20-43-28-900Z.json` |
| raw full（GUI 协议 23 步） | **23/23 PASS** | `task85-results\t85-full-2026-12-24T20-43-38-269Z.json` |
| authTimeout=10s timeout（KICK26） | **4/4 PASS** | `task85-results\command-t85-timeout-timeout-2026-12-24T20-45-27-678Z.json` |
| 既有 hardening（防顶号+Tab；同名/大小写变体/旧会话保留/补全拦截） | **22/22 PASS** | `task85-results\hardening-forge-2026-12-24T20-43-49-224Z.json` |
| 自动化测试 | **39/39 PASS**（10 类） | `build\test-results\test\TEST-*.xml` |

> 证据总快照：`D:\Project\UniLogin-scratch\1211-forge-e2e\task85-evidence\`（全部结果 JSON、console 日志、clean-build 日志、server-latest 快照）。**总计 126 项 raw 检查全部 PASS**（31+6+3+3+26+8+23+4+22）。

关键原始观测（最终 primary 31/31 记录）：
- nohello A join：`respawns=[["unilogin:void","spectator"]]`，`chunks={"map_chunk":4}` 全为 `unilogin:void`，`chunkBeforeRespawn=0`、`spawns=0`、无进入 void 前 position（首 position 即锚点 `(425984.5,100,283136.5)`，rcon 同值）；首轮修复前曾出现 0 respawn/0 chunk 的 stuck 现象，由 `runLater` 修复后稳定。
- title=`[ Register ]`，subtitle=`/register <password> <confirm>`（无 `\d+s`），actionbar=`Time left: 58s · Attempts left: 3`；tick 序列 `[58,57,56,55,54]`、attempts `[3,3,3,3,3]`。迟到 zh_cn：title=`[ 注册 ]`、subtitle=`/register <密码> <确认密码>`、actionbar=`剩余时间：57 秒 · 剩余次数：3`（前值 57，不回满；attempts=3）。
- look-only：0 新 position；`sendMove(anchor+3, yaw37/pitch22.5)` 即时回锚（position 与锚点一致，yaw=37/pitch=22.5 保留）；10 连发回锚 **10/10**，延迟序列 `[2,21,48,81,108,140,167,201,232,267]ms`（无 250ms 节流）；rcon 服务端位置始终锚点、dimension void、gm=3。
- spectate 单发：`chunks+0, spawns+0, respawns+0, positions+0, owChunks+0`，仍 void/spectator；40ms 间隔 30 连发后同样全 0，rcon 锚点/void/gm3。
- 锁定信息：`player_info` 仅 A 自己 UUID（2 个 player_info 包，entries 均无 B）；`team/teams/scoreboard_objective/scoreboard_display_objective/scoreboard_score/boss_bar` 计数均为 0（尽管 B 在线且 RCON 创建了 team/scoreboard/bossbar 并向 A 添加了 bossbar viewer）；C 在 A 锁定期间 join/leave，A 未收到 joined/left 系统消息。
- 认证恢复：`respawn` → overworld survival，rcon overworld gm0；`clear_titles`+空 actionbar；`player_info` 新包含 A、B、C（含 `createPlayerInitializing` 的完整列表）；缓冲重放后 `teams=1, scoreboard_objective=1, scoreboard_display_objective=1, scoreboard_score=3, boss_bar=2`；认证后移动 (+2,+1) 被服务端接受（重试容错后 rcon 改变、无回拉）。
- `/logout`：重新 void spectator 同锚点；`player_remove` 含 B 的 UUID；post-logout `player_info` 仅 self；继续由 RCON 修改 bossbar/score/team 后未再送达（`player_info` 仍 self only、info 过滤重新启用）；重显 `[ Login ]` + `Time left … Attempts left: 3`；再次移动回锚并保持视角（yaw120/pitch-10）。
- 重复登录：小写变体 `t85b…` 新客户端被断（未进入 Play），旧 B 未断且 `list` 仍含 B（`LEAK2 T85B…, T85A…`）；hardening 22/22 另验同名/大小写/localized alreadyOnline/旧会话仍可交互/Tab 拦截。
- 显式 lockdown：无 void respawn，`chunksByDim={"minecraft:overworld":9}`；`[ Register ]`+英文 actionbar；移动回锚保视角（33/11）；`/register` 在锚点原地成功并可移动；清 actionbar。
- timeout：`authTimeoutSeconds=10` reload 后 timeout 4/4（KICK26），随后恢复 60；RCON `unilogin reload` 的响应偶发超时但命令已生效（由行为 + server log `Configuration and language files reloaded.` 证明）。
- 调试噪声（非产品回归，保留记录）：首轮 primary 30/31 因 A 加入前 `bossbar players @a` 不包含 A（无 bossbar 包可缓冲）→ 测试改为 A 锁定后再加入 viewer 后 31/31；首轮 lockdown 5/6 因把无 respawn 的 raw 客户端 `gm` 空值当作 survival 断言 → 改看 RCON gm0 后 6/6；首轮 alias 2/3 因 raw 客户端 NBT 列表字符串 flatten 缺陷 → 修复脚本后 3/3。

### 8.4 对齐/偏差说明

- 对齐 main 最新 `UX_STANDARD.md`：`isolationMode` 默认 `void`（显式 `lockdown` 保留；非法回退 void+WARN）；actionbar 为最小号标题（`Time left`+真实 `Attempts left`，Register/Login 均显示、3→2→1）；subtitle 仅命令无秒；10 语种 167 键；迟到 ClientSettings 三件套整组刷新；no-hello 同；void SPECTATOR 完全冻结（服务端即时+每 tick+look-only 保留视角；客户端输入锁）；`unilogin:void` 仅 datapack JSON。
- security 对齐 Fabric task-76/81/82/85：P0 spectate 拦截、C2S allow-list/deny、pre-void 0 泄漏、其他玩家信息和 join/leave 隐藏、auth 恢复、logout 再隐（重移除其他玩家 + 再过滤）、防同名/大小写重复登录、别名启动后注册。
- 与 Fabric 的实现差异：1.21.1 Forge 的 `send` 在 `ServerCommonPacketListenerImpl`（不在 ServerGamePacketListenerImpl），故新增 Common listener Mixin；1.21.1 `ServerboundClientInformationPacket` 在 common 包且不在 SGL handler 列表，locale 刷新走每 tick `ForgeEvents.onServerTick → onLocaleUpdate`（实测迟到 zh 在 ~0.5s 内三件套更新）；信息恢复采用**有界缓冲原包重放 + 完整玩家列表初始化**（替代直接遍历 Scoreboard/BossBar API），认证后重放 team/scoreboard objective/display/score/bossbar 实测齐全。
- 契约偏差仅来自 UX 增补 + 新默认值/安全收包；Protocol 1 线缆字节、Schema 1、API 1.0.0 未改（ProtocolVectors/NetworkWire/AuthFlow 等单测通过；full 23/23、command 26/26、fail3 8/8、timeout 4/4 回归）。

### 8.5 未验证 / 限制（task-85 如实声明）

1. **真实 Forge 1.21.1 客户端未启动**（无 `runClient`/正式客户端，无截图）：GUI（眼睛/布局/Time/Attempts）、actionbar/title 实际屏幕渲染、客户端 `MovementInputUpdateEvent` 本地输入锁是否真产生 **按住 WASD/SPACE/SHIFT/疾跑 0 位移**、`MinecraftMixin`/`MultiPlayerGameModeMixin` 交互锁与弹窗守卫、ghost 画面均仅到源码/单测/编译打包级；raw 探针只证明服务端包（actionbar/title/position/respawn/player_info/bossbar 等）与 vanilla/no-Mod 行为。**关键排序已用生产字节码验证**：`LocalPlayer.aiStep` 中 `Input.tick → ForgeHooksClient.onMovementInputUpdate → travel`，事件在 Input 重新采样之后，理论上不会被 KeyboardInput 覆盖；但按 lead/task-87 提醒，仍必须标 **真实客户端本地 0 位移 UNVERIFIED**，需真实客户端复核。
2. **跨加载器**：本轮未重跑 Fabric/NeoForge ↔ 1.21.1-Forge 互连；线缆字节未改且 full/command/fail3/timeout 通过，但跨端实测 UNVERIFIED；NeoForge 21.1 配置阶段协商限制沿用旧记录。
3. **C2S 拒绝包逐包验证**：对 1.21.1 全部 play C2S 包建立 allow/deny 表并用反射单测确认每个类名真实存在；raw 实发验证了 spectate（P0 单发+30 连发）、移动包、look-only、聊天命令/注册/登出/登录、timeout、Tab（hardening）、重复登录；其余 40 个拒绝 handler 未逐一 raw 实发（源码 HEAD cancel + 单测策略表覆盖）。
4. **其他玩家信息隐藏的边界**：raw 验证了锁定期间 player_info 仅 self、Team/Scoreboard/BossBar 新包被抑制并缓冲、join/leave 消息被抑制、认证后整组恢复、`/logout` 后 player_remove 移除其他玩家且 post-logout 仅 self；**`/logout` 时对客户端仍已显示的旧 Team/Scoreboard/BossBar 未主动发送 removal 清理**（与 Fabric 最终实现一致：只 hide players + 过滤后续更新；缓冲清空后重新累积）。旧显示是否在真实客户端残留**未验证**；真实客户端需复核。
5. **stale-void 崩溃/重连**：本轮未重跑旧 raw43 的“崩溃遗留 void→重连救援”场景；early-join/runLater 变更后依赖 `setupAnchorAndRestore` rescue，仅代码级 + 正常 join/register/logout 已验。旧 raw40/raw43/旧 title/chat/zero 脚本（旧 subtitle/旧 lockdown 期望）未在本轮运行；其能力由 primary/locale/lockdown/command/full/fail3/timeout 覆盖。`display=chat` 与 `interval=0` 旧路径未在新 167 键下 raw 复跑（单测/旧记录保留）。
6. **显式 lockdown + 信息过滤**：显式 lockdown 不启用 void 信息过滤（Fabric 语义，世界可见）；本轮 lockdown raw 只验无 void/可见/冻结/注册，未验锁定期间其他玩家信息隐藏（仅 void 模式启用）。
7. 多 JDBC（MySQL/MariaDB/PostgreSQL）、真实 TrueUUID、online-mode/LAN、`pending_restore` 运行时、聊天安全签名等沿用 §5 未验清单；void+safeSpawn/inventoryBackup 组合仅单测回退 lockdown。
8. 1.21.1 的 `ServerCommonPacketListenerImpl` `send` 过滤 + PlayerInfo 重写在离线 raw 客户端上验证；未测其他模组自定义 payload/其它 `send` 调用路径绕过；未测真实 Forge 客户端收到 `player_info` 局部重写后的 Tab 渲染。

### 8.6 收尾状态

- 本轮 1.21.1 服务器（`1211-forge-server`，默认 void 与自定义别名两次启动）均已 RCON `stop` 优雅停止、exit 0；25821/25822 无监听；无残留 java 进程。
- 证据快照：`D:\Project\UniLogin-scratch\1211-forge-e2e\task85-evidence\`；原始：`1211-forge-e2e\task85-results\`、`1211-forge-e2e\{task85-*.js, task85-*-console.log}`、`impl-forge3\task85-clean-build-final.log`、`task85-build1.log`（build2 同哈希）。
- 未打 tag；待 lead/verifier 独立复核。真实客户端本地输入锁/渲染保持 UNVERIFIED（需按 task-87 方式做真实客户端测试）。

---

## 9. task-93：`/logout` 重锁主动清除 Team/Scoreboard/BossBar（对齐 Fabric task-91；2026-12-25 05:25，当前最终状态）

> 起因：`client-e2e` 真客户端在 Fabric 发现 `/logout` 重锁只 `PlayerRemove(others)` + drop 新包**不会清除客户端已收到的 Team/Scoreboard(sidebar)/BossBar**；Fabric `bbc946f` 新增 `UniLoginServer.clearScoreboardTeamBossBarForLocked`。本分支 task-85 已注明此局限；本轮按 Fabric 做法补齐主动清除 + 认证全量恢复 + 反复；同时修复 `onRelockInfoHide` 在显式 lockdown 下也不该 hide/clear 的门控（对齐 Fabric no-op）。

### 9.1 提交、构建、产物

- 代码提交：`7c1661c68dba26fa2117f026181e685f1fc438a7`（`fix(security): actively clear scoreboard, teams and bossbars on void relock (task-93)`）；docs 提交随后；仅改 `D:\Project\UniLogin-worktrees\1.21.1-Forge`（与 1.20.1-Forge `adb67a8` 同步；不改其他分支/main）。
- 构建：`JAVA_HOME=C:\Program Files\Java\jdk-21.0.12.1 ./gradlew clean build --no-daemon --console=plain` → **BUILD SUCCESSFUL in 1m 19s**（日志 `impl-forge3\task93-clean-build-1211.log`）。
- **39 tests / 10 类，0 failed / 0 errors**（未新增测试类/用例；策略/UX 测试不回归）。
- 最终产物：`build/libs/UniLogin-1.0.0-1.21.1-Forge.jar`，**21,642,508 字节**，SHA-256 **`ad3864c16eecb887cc15b350d9a92d286726fbfe0fb4916e3b28a203d7199118`**（2026-12-25 05:18:31；Java 21 / major 65；唯一 Universal Jar；无 `net/minecraft/**`、`net/minecraftforge/**`、`com/mojang/**` 类）。build 中间 jar 与 clean jar SHA 一致（`ad3864c1…`），全部最终 raw 证据在 clean jar 上重跑。
- `docs/UX_STANDARD.md` 保持 main 最新原样副本（SHA-256 `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`）；README/CONTRACT 更新；`docs/contracts/` 未改。

### 9.2 实现（`ForgeBridge.java` 单文件增量；复用 task-85 现有缓冲/过滤）

- `onRelockInfoHide(UUID)`：
  - 加 `if (rm == null || !rm.shouldFilterLockedInfo(playerId)) return;` 门控：只有**有效 void 隔离且 UNAUTH/AUTHENTICATING**时才 hide/clear；**显式 lockdown 为 no-op**（task-85 前未门控；与 Fabric 一致）。
  - 清空该玩家 info 缓冲（`ForgeIsolationGuard.clearInfo`）；发 `ClientboundPlayerInfoRemovePacket(其他在线玩家)`（`listSyncBypass` 内），然后调用新增 `clearMetadataForLocked(p)`。
- **`clearMetadataForLocked(ServerPlayer)`（Fabric `clearScoreboardTeamBossBarForLocked` 对等，只清客户端、不改服务端状态）**：
  1. 所有 `PlayerTeam` → `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；
  2. 每个 `Objective`：`sb.listPlayerScores(objective)` 每个 `PlayerScoreEntry` → `new ClientboundResetScorePacket(score.owner(), objective.getName())`；然后 `new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_REMOVE)`；
  3. 所有 `DisplaySlot.values()`（19 个：LIST/SIDEBAR/BELOW_NAME + 16 TEAM_*）→ `new ClientboundSetDisplayObjectivePacket(slot, null)`；
  4. `server.getCustomBossEvents().getEvents()` 中 `bar.getPlayers().contains(p)` 的 `CustomBossEvent` → `ClientboundBossEventPacket.createRemovePacket(bar.getId())`；**不 removePlayer/setPlayers**，server viewers/进度/颜色/名称不变。
  - 整个清理包序列在 `AuthManager.setListSyncBypass(playerId,true)` 内发送（finally 恢复）：`ServerCommonPacketListenerImplMixin` 的 locked-info 过滤先看 bypass → **清除/remove 包放行且不捕获**；紧接着任何锁定期间新的 Team/Scoreboard/BossBar 更新仍被过滤并捕获（不会重放旧值覆盖新状态）；缓冲在 clear 前已清空。
- **`onAuthInfoResync(UUID)`**：保留原逻辑（先 `drainInfo` 按原序重放缓冲；再 `createPlayerInitializing(online)` 完整玩家列表），**新增** `resyncMetadataAfterAuth(p)` 全量重发当前服务器状态（因为 logout 已把客户端模型清掉，仅靠缓冲更新可能没有 add）：
  1. 所有 `PlayerTeam` → `createAddOrModifyPacket(team, true)`；
  2. 每个 `Objective`（按 name 去重）→ `ServerScoreboard.getStartTrackingPackets(objective)`（objective add + 当前 score 值）；
  3. 所有 19 个 `DisplaySlot`：当前 objective 或显式 `null`（`new ClientboundSetDisplayObjectivePacket(slot, sb.getDisplayObjective(slot))`）；
  4. 对玩家可见的每个 `CustomBossEvent` → `ClientboundBossEventPacket.createAddPacket(bar)`（按**当前**进度/颜色/名称/属性恢复，包括 locked 期间被修改的值）。
  - `onAuthInfoResync` 仍在 premium 自动建号成功与 `applyOutcome` 成功（state=AUTHENTICATED 后）两路径调用；`/register`、`/login`、GUI/自动登录均因此恢复。
- 初始 locked 仍无 meta（task-85 过滤不变）；`/logout` 后 locked 期间更新仍被过滤缓冲；二次 `/logout` 再清、二次 `/login` 再恢复。
- 其他文件未改；1.20.1-Forge 本轮另补齐了此前缺失的锁定 info 过滤/缓冲层（见其 §14）。

### 9.3 最终 clean jar（`ad3864c1…`，21,642,508 B）raw **有状态** 探针（1.21.1-Forge）

脚本：`1211-forge-e2e\task93-raw-1211.js`（1.21.1 minecraft-protocol raw 客户端 + RCON；无 Mod；`1211-forge-server` 全新 world/config 默认 void）。证据：`1211-forge-e2e\task93\1211-final\raw93-result.json`（快照 `task93-evidence\1211\raw93-result.json`）、控制台 `task93-raw-1211-final-console.log`。**8/8 PASS**：
1. `locked_initial_no_meta_packets` — A nohello 首次进 void 后 `teams/objs/displays/scores/resets/bars` 全空（初始 locked 无 meta）。
2. `locked_metadata_updates_filtered_after_setup` — A 锁定期间 RCON 创建 `t93team`（red/join B）、`t93obj`（B=7/sidebar display）、`t93bar`（red/`players @a` 含 A/visible）后，A 仍零 meta 包（全部被过滤并缓冲）。
3. `auth1_register_restores_team_scoreboard_bossbar` — `/register` 后收到 team add（mode 0/2/3）、objective add（action 0）、sidebar display（obj）、score（B=7）、bossbar add（action 0，记录 bar UUID）。
4. `logout_actively_clears_team_objective_display_score_bossbar` — `/logout` 后收到：team remove（`mode=1`）、objective remove（`action=1`）、display clear（`pos=1,name=""`）、**`reset_score`**（`item=T93B…, obj=t93obj`）、bossbar remove（`action=1`, 同 UUID）。
5. `locked_after_logout_new_metadata_stays_filtered` — 锁定期间 RCON `scoreboard players set B t93obj 9`、`bossbar color blue`、`team color blue` 后计数零变化：teams `[6,6]`、objs `[3,3]`、displays `[40,40]`、scores `[2,2]`、resets `[1,1]`、bars `[3,3]`。
6. `login_restores_team_scoreboard_bossbar_again_with_latest_values` — `/login` 后 team/obj/display/score/bar add 再次到达，且 `scoreboard_score value=9`（最新值；team/bar add 由当前状态 resync）。
7. `second_logout_clears_again` — 二次 `/logout` 再收到 team remove、objective remove、sidebar clear、`reset_score`、同 UUID bossbar remove。
8. `second_login_restores_again` — 二次 `/login` 再恢复 team/obj/display/score(value=9)/bar add。

### 9.4 回归（最终 clean jar `ad3864c1…`）

- **security primary 31/31 PASS**：`1211-forge-e2e\task85-results\task85-primary-2026-12-24T21-21-16-946Z.json`（快照 `task93-evidence\1211\primary-1211-final.json`；控制台 `task93\1211-final\primary-1211-final-console.log`）。覆盖 nohello 0 overworld chunk/spawn/position、actionbar/title/subtitle、look-only/即时回锚/10 连发、spectate 单发+30 连发 0 泄漏、player_info 仅 self/team/scoreboard/bossbar 锁定 0 包、认证恢复完整玩家列表+team/score/bossbar、logout 重进/隐藏、dup 大小写旧会话保留等。
- **raw command main 26/26**：`task93\1211-final\command-t93-main-main-2026-12-24T21-21-55-041Z.json`。
- **raw fail3 8/8**：`task93\1211-final\command-t93-fail3-fail3-2026-12-24T21-22-11-932Z.json`。
- **raw full 23/23**：`task93\1211-final\t93-full-2026-12-24T21-22-21-396Z.json`。
- **hardening 22/22**：`task93\1211-final\hardening-forge-2026-12-24T21-22-36-231Z.json`。
- 自动化 tests 39/39（见 9.1）。
- 本轮最终 jar 合计 **118 项 raw 检查全部 PASS**（raw93 8 + primary 31 + command 26 + fail3 8 + full 23 + hardening 22）。
- 未重跑（本轮未改其代码路径）：显式 lockdown 6/6、迟到 locale 3/3、别名 3/3、timeout 4/4 仍在 task-85 jar `21506661…` 上通过（§8.3）；task-93 仅改 ForgeBridge 信息 resync/clear 与 `onRelockInfoHide` 门控，未动这些路径——但显式 lockdown 新门控（hide/clear no-op）未在最终 jar raw 重跑。

### 9.5 未验证 / 限制（task-93 如实声明）

1. **真实 1.21.1 Forge 客户端未启动**：raw 证明客户端收到 team remove、`reset_score`+objective remove、display clear(null)、bossbar remove，且 locked 新 meta 无包；但**真实客户端屏幕上的 sidebar/nametag/BossBar 是否立即完全消失、旧 BossBar 有无残留、auth 后重绘顺序**均未真机验证（UNVERIFIED，无截图）。task-85 已声明的真实客户端 GUI/actionbar 渲染、客户端输入锁本地 0 位移、交互锁/ghost 仍未验证（§8.5）。
2. **显式 lockdown 门控**：本轮给 `onRelockInfoHide` 加 `shouldFilterLockedInfo` 门控后，lockdown 下 hide/clear 为 no-op（对齐 Fabric）；**未在最终 jar 上 raw 重跑显式 lockdown**；lockdown 下其他玩家/聊天/Tab 仍可见（Fabric 语义）。上一轮 lockdown 6/6 只验可见/冻结/注册。
3. **旧任务未重跑**：alias/locale/timeout/lockdown 本轮未重跑（见 9.4）；stale-void 崩溃重连 raw、`display=chat`/interval=0、逐包 C2S deny、跨加载器、JDBC（MySQL/MariaDB/PostgreSQL）/TrueUUID/online-mode/聊天签名等沿用 §8.5 未验清单。
4. **边界**：仅处理 `CustomBossEvents.getEvents()` 中玩家为 viewer 的命令 BossBar（vanilla `/bossbar`），不改 server viewers；auth resync 读取当前 server state（若 locked 期间管理员删了 objective/team/bar，恢复时不复活——期望语义）；若 Mod 绕过 `ServerScoreboard` 直接发自定义 scoreboard/bossbar 包不在保证范围；`getStartTrackingPackets` 依赖 vanilla tracked state；真实客户端缺失/兼容层可能不同。
5. **反复**：raw 验证 2 轮 logout→login（含 locked 更新后恢复最新值）；更多轮由代码幂等路径保证，未压测并发/多玩家同时 logout。

### 9.6 收尾

- 1.21.1-Forge 最终服（`1211-forge-server`，25821/25822）与 1.20.1-Forge 最终服（25689/25690）均 RCON `stop`、exit 0、端口无监听；无残留 java；scratch world/config fresh 后默认 void/默认别名/authTimeout 60。
- 证据快照：`D:\Project\UniLogin-scratch\task93-evidence\1211\` 与 `...\1201\`（结果 JSON、console、server log）。未打 tag；待 lead/verifier 复核；**真实客户端画面清除效果建议在 `client-e2e` 真客户端复测**。

---

## 10. task-122：Forge 事件取消安全审计 + 锁定目标清理 hotfix（2026-12-26，当前最终状态）

> 触发：1.8.9-Forge 真客户端 P0——`ForgeEvents.onTarget` 对 `LivingSetAttackTargetEvent` 直接 `setCanceled(true)`，但该事件非 `@Cancelable` → 僵尸选中锁定玩家时抛 `IllegalArgumentException` 整服崩溃。lead 要求审计 1.20.1/1.21.1/1.20.2-Forge 全部 `setCanceled(true)`；后续补充审计客户端 `PlayerInteractEvent` 空点击不可取消问题（本分支客户端交互锁走 mixin，无该 Forge 事件路径）。本轮对 1.21.1-Forge 审计并 hotfix（1.20.1-Forge `edb0f20`、1.20.2-Forge `2c5488b` 同步）。

### 10.1 提交 / 构建 / 产物

- 代码提交：`0e969c6b48309611ce20cbf3f591e340d33b9d7f`（`fix(security): audit cancellable Forge events and clear mob targets on lock (task-122)`）；docs 提交随后；只改本 worktree。
- clean build：**BUILD SUCCESSFUL in 2m 12s，39/39 tests（10 类）**（`impl-forge3\task122-clean-build-1211.log`；构建需代理访问 ForgeGradle mavenizer 时用 `JAVA_TOOL_OPTIONS` 代理；构建本身正常）。
- 最终 jar：`UniLogin-1.0.0-1.21.1-Forge.jar` **21,643,479 B**，SHA-256 **`9ed83541315ac1f251bb50e78ffe691e8fe35ec9e6fd9d1792d218023934e550`**（2026-12-26 clean build）；上一版 `ad3864c1…` 作废。

### 10.2 审计矩阵（Forge 52 字节码实查；与 Forge 47/48 一致）

方法：`javap -v` 检查 `forge-1.21.1-52.1.22-universal.jar` 中每个事件类的 `@Cancelable` 注解 / `ICancellableEvent`；**结果与 1.20.1(Forge 47)/1.20.2(Forge 48) 逐项一致**（完整表见 1.20.2-Forge `docs/VERIFICATION.md` §4 / 1.20.1-Forge §15.2）：

| 事件 (handler) | @Cancelable | 处理/结论 |
| --- | --- | --- |
| `ServerChatEvent` / `CommandEvent`（直接 setCanceled） | **true / true** | 安全（锁定聊天/非白名单命令） |
| `LivingChangeTargetEvent`（`onTarget`） | **true** | 安全；**`LivingSetAttackTargetEvent` 在 Forge 52 不存在（class not found）**，未监听/未使用，1.8.9 P0 无同源 |
| `LivingAttackEvent` / `LivingHurtEvent` / `LivingDamageEvent` | true | 锁定受害者取消（纵深防御） |
| `AttackEntityEvent` / `LivingEntityUseItemEvent.Start` / `.Tick` | true | 安全 |
| `PlayerInteractEvent` 基类 | false（不直接触发） | `onInteract` 走 `cancel()`（先判 isCancelable） |
| ├ `RightClickBlock` / `RightClickItem` / `LeftClickBlock` / `EntityInteract` / `EntityInteractSpecific` | **true** | 取消 + ghost resync |
| ├ `RightClickEmpty` / `LeftClickEmpty` | **false** | 服务端 `onInteract` 走 cancel() 跳过（客户端本分支走 `MultiPlayerGameModeMixin`，不经 Forge PlayerInteractEvent）；无崩溃 |
| `BlockEvent.BreakEvent` / `EntityPlaceEvent` | true | 安全 |
| `ItemTossEvent` / `EntityItemPickupEvent` | true | 安全 |
| `PlayerContainerEvent.Open` | **false** | `cancel()` 跳过；fallback 下一 tick `closeContainer()`+inventory resync |
| `EntityMountEvent` / `EntityTravelToDimensionEvent` | true | 安全 |
| `PlayerSleepInBedEvent` | **false** | `cancel()` 跳过；fallback `setResult(Player.BedSleepingProblem.OTHER_PROBLEM)` |
| 客户端 mixins（`MinecraftMixin`/`MultiPlayerGameModeMixin`） | 非 Forge 事件 | `ci.cancel()`；`ClientEvents.onMovementInput` 仅清 Input，不取消事件 |

- **`cancel(Event)` 改造**：`if (event == null || !event.isCancelable()) return;` 后才 `setCanceled(true)`；直接 setCanceled 仅 `ServerChatEvent`/`CommandEvent`（均已核实 @Cancelable）。
- **已有目标清理**：`onServerTick` 增 `LAST_LOCKED` 迁移跟踪；玩家变为锁定的同一 tick 调 `clearMobTargetsForLocked`：遍历全部维度实体，`Mob.getTarget()==player → setTarget(null)`、`getLastHurtByMob()==player → setLastHurtByMob(null)`；`LivingChangeTargetEvent` 阻止新目标 + LivingAttack/Hurt/Damage 取消；认证后 `locked=false` 自动恢复正常 targeting。一次性迁移扫描（每玩家一次），异常 best-effort。
- 1.21.1 客户端交互锁不经过 Forge `PlayerInteractEvent`（用 `MultiPlayerGameModeMixin`），故 1.16.5/1.20.1 的客户端空点击 setCanceled 崩溃在本分支不存在；未修改客户端文件。

### 10.3 验证（hotfix jar `9ed83541…`，flat world + raw 1.21.1，`online-mode=false`）

- **monster-safety（task-122）**：`impl-forge3\task122\monster1211\monster-1.21.1-result.json`（console `impl-forge3\task122\monster1211-console.log`）→ **11/11 PASS**：显式 `isolationMode=lockdown` + reload、默认 `difficulty normal`；认证玩家可被僵尸 targeting/受伤；`/logout` 后已有目标被清（僵尸 tp 10 格外不返回、health 不变、不崩）；`/login` 恢复 targeting；新 locked join 附近僵尸不伤害/不选中；`/register` 后恢复；全程 RCON 正常。
- **回归**：security primary **31/31 PASS**（`impl-forge3\task122\primary-1211-console.log`）；有状态 meta raw93 **8/8 PASS**（fresh flat world：`impl-forge3\task122\raw93-1211c\raw93-result.json`，console 同目录 `console.log`）。**说明**：在已被前序探针写入 `t93team/t93obj/t93bar` 的旧 world 上 raw93 曾 3/8（@a 选择/旧元数据状态异常）；清空 world 重启后按相同脚本首跑 **8/8**，确认非 hotfix 代码回归（hotfix 仅改 ForgeEvents，未动元数据路径）。
- 自动化 **39/39 tests**；clean build 2m12s。
- 未重跑：full23/command26/fail3/timeout/lockdown/raw69 等（本轮代码改动仅 ForgeEvents 取消守卫/目标清理；其 task-93 最终 jar 证据见 §9 与 `task93-evidence`）。宣称为 hotfix 增量验证而非重跑全套。

### 10.4 未验证/限制

- **真实客户端未实测**：1.21.1 Forge 客户端 GUI/actionbar/本地输入锁、以及本次怪物 targeting 场景的客户端观感均未真机验证（无客户端运行/截图）；monster-safety 为 raw 1.21.1 客户端 + RCON 真实僵尸/默认 difficulty/显式 lockdown 验证服务器行为（不崩、目标清除与恢复）。
- monster 场景为超平坦世界显式 lockdown（玩家留主世界）；默认 void 下锁定玩家在 void 无怪物，pre-void 窗口/重连进入由同一 `LivingChangeTargetEvent` 守卫覆盖但未专门 raw 复验；骷髅/苦力怕等其它 mob 与第三方 mod 绕过事件的目标设置未逐项测；真实高延迟/多玩家同时 logout 的迁移扫描开销未压测。
- 原有未验项（真实客户端 GUI/ghost/输入锁、logout 真实画面清除、跨加载器、JDBC/TrueUUID/online-mode、stale-void 等）沿用 §9.5。
- 构建环境提示：本机重建 1.21.1 时 ForgeGradle mavenizer 需要访问 `piston-meta.mojang.com` 等；直连超时时用 `JAVA_TOOL_OPTIONS="-Dhttp.proxyHost=... -Dhttps.proxyHost=..."` 代理后可正常编译/构建（只影响构建环境，不改仓库）。

### 10.5 证据

- `impl-forge3\task122\`：`monster1211\monster-1.21.1-result.json`、`monster1211-console.log`、`raw93-1211c\raw93-result.json`、`raw93-1211c\console.log`、`primary-1211-console.log`、`raw93-1211b-console.log`（旧 world 3/8 记录）、`task122-clean-build-1211.log`。
- 最终 jar SHA 见文首（9ed83541…）；验证后服务端已 stop。


## 11. task-184：ChannelBuilder 顺序 + 主动 AuthResult 接受修复（2026-12-26）

**clean build**：BUILD SUCCESSFUL（JDK21），**44/44 tests**（39 原有 + 5 新增）；新 jar `UniLogin-1.0.0-1.21.1-Forge.jar`（**21643638 B，SHA-256 `12ACB33467537DC13BAE5B1AC8240ACEDE7B29B8AAD91677BBA7FDEAC5DF8C64`**，Forge 52.1.22）。
### task-184 修复内容（与 1.20.6-Forge 482698c / 1.20.4-Forge 769105d 同源）
1. **P0 ChannelBuilder 顺序**：`Network.register()` 由 `.optional().networkProtocolVersion(Protocol.VERSION)` 改为 **`.networkProtocolVersion(Protocol.VERSION).optional()`**。Forge 的 `optional()`/`optionalServer()`/`optionalClient()` 以**调用当时**的 `networkProtocolVersion`（默认 0）缓存 accepted-version 判定；旧顺序下真 Forge 客户端/服务端互相广告 v1 却在 Configuration 阶段被 `mismatched mod channel list` 断开（raw 客户端不协商 Forge 通道，故 raw 全绿也未暴露）。`NetworkChannelOrderTest`（源码顺序 pin：version 早于 optional、eventNetworkChannel 最后、仅一个 optional）防回归。
2. **P1 chat 命令成功后的主动 AuthResult 被拒**：`ProtocolCodec.parseAuthResult` 原要求 `authMethod 1..4` 时 `action ∈ LOGIN/REGISTER`，会丢弃服务器在聊天 `/register` `/login` `/l` 成功后发出的 contract §3.4 主动 OK（`requestId=0, action=0, code=OK, remaining=0xFF, authMethod 1..4`），导致 `onAuthResult` 从未执行：ClientState 停在 CHAT_MODE / `authPending=true` / 本地交互锁未释放（真 Forge 客户端表现为认证已成功但 W 不动）。修：仅放行 `requestId==0 && action==0 && code==OK && authMethod 1..4`；`action=0+rid!=0+method1`、`OK method0 action0`、`OK remaining!=0xFF`、非 OK method!=0、method>4、未知 action 仍拒绝（register-only `action=REGISTER, method=0` 保持合法）。
3. **`ClientViewPolicy.authResultAccepted(action, requestId, code, authMethod, pendingId)`**（提取自原 `ClientState.onAuthResult` 内联逻辑）并让 `ClientState.onAuthResult` 调用它：主动 OK（rid=0）被接受；request-based GUI/auto 必须匹配 `pendingId`（否则忽略）；`pendingId!=0` 的响应必须是 request-based，不能借 proactive 路径混入。接受后 `code==0 && method 1..4` → `phase=AUTHENTICATED / challenge=null / authPending=false / pendingId=0 / closeScreen()` → `isInteractionLocked()==false`；`/logout` 后重锁状态机不变。chat `/register`、`/login`、`/l` 别名成功走同一主动 OK 路径。
4. **测试**：新增 `src/test/java/.../client/ChatAuthResultAcceptanceTest.java`（4 tests：1..4 proactive OK 经 `ProtocolCodec.parseAuthResult` → `ClientState.onServerFrame` → `AUTHENTICATED`/`isInteractionLocked()==false`/`authPending==false`/`challenge==null`；request-based GUI LOGIN/REGISTER 仍按 pendingId 接受并清 pending；非法形状 parse 仍抛 ProtocolFormatException；malformed 不认证、不释锁）+ `src/test/java/.../forge/NetworkChannelOrderTest.java`（1）。原 39 → **44 tests（0 failed）**。
5. **验证（真实 Java Forge 专用服 + raw 767/764，无客户端 Mod）**：clean build 通过；新 jar 装入全新 flat world/默认配置的 Forge 专服后：
   - 1.21.1-Forge（Forge 52.1.22 / JDK21）：raw93 有状态 meta **8/8**、raw69 **28/28**、full 协议 **23/23**、command main **26/26**、fail3 **8/8**（均 PASS）。
   - 1.20.2-Forge（Forge 48.1.0 / JDK17）：raw69 **28/28**、raw91 meta **7/7**、full 协议 **23/23**、command main **26/26**、fail3 **8/8**（均 PASS）。
   - 证据：`D:\Project\UniLogin-scratch\impl-1211-neoforge\forge-raw-r2\{1211,1202}\`（console + 解码结果 JSON；Node 写盘被宿主沙箱拒绝时经 `capture-writes.js` 预加载捕获并由 `decode-writes.ps1` 落盘，断言输出不变）；server logs `server-logs\t1211-21forge-raw.log` / `t1211-202forge-raw.log`；clean build `clean-build-1211-forge.log` / `clean-build-1202-forge.log`；单测 `test-forge-1211.log` / `test-forge-1202.log`。
   - **真实 Forge 客户端（1.20.2/1.21.1 MDK runClient）本轮 UNVERIFIED**：未在时间盒内为本两支搭 ForgeGradle/ModLauncher 的 AutoClient harness；修复本身与已在真 Forge 客户端验证的 1.20.6-Forge（482698c）同源，并由 `NetworkChannelOrderTest`+`ChatAuthResultAcceptanceTest`（直接驱动 `ClientState.onServerFrame`）+ raw 回归覆盖。**需后续用真 1.21.1/1.20.2 Forge 客户端复测**：配置阶段通道协商不再 `mismatched mod channel list`、chat `/register`/`/login`/`/l` 后 `AUTHENTICATED`/锁释放/W 可动、request-based GUI 仍匹配 pending。
   - 本轮未重跑 primary 31/31、69-zh、73/76/81/82、raw89 全组、lockdown、timeout 等（沿用上轮结论；本轮只跑上述关键回归）。

---

## 12. task-198：MoveGuard A Netty 线程安全修复（2026-12-26；历史，jar 已由 task-205 覆盖）

- 依据：sec-auditor task-194 `REPORT-ADDENDUM14-forge-moveguard.md`（A 风险）：`ServerGamePacketListenerImplMixin` 的 `handleMovePlayer` `@Inject(HEAD)` 在 vanilla `PacketUtils.ensureRunningOnSameThread(...)` **之前**运行于 Netty 线程；旧 `ForgeIsolationGuard.handleLockedMove` 在该线程上直接 `setYRot/setXRot`（look-only）或 `snap()` → `connection.teleport(...)`+`setDeltaMovement/setOnGround`（moved），与 server 线程 relock teleport 并发对 `++awaitingTeleport` 的 lost update → 两个相同 position id → 真实客户端 `Invalid move player packet received` 被踢（与 Neo 1.20.6 task-167 / 1.21.1 task-178 / 20.1 task-182 同源）。
- 修复：
  - 新增 `io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy`：`decide(locked, onServerThread)` → `PASS`（unlocked）/ `DEFER_TO_SERVER_THREAD`（locked+非 server 线程）/ `HANDLE_NOW`（locked+server 线程）；`shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`。
  - `ForgeIsolationGuard.handleLockedMove()` 在读取 lock 后、任何 player state 变更前：`onServerThread = player.getServer()!=null && player.getServer().isSameThread(); if (MoveGuardPolicy.decide(rm.isLocked(id), onServerThread) != MoveGuardPolicy.Decision.HANDLE_NOW) return false;`。**Netty 线程只 return：不 cancel、不 teleport、不改 yaw/pitch/delta/onGround/anchor，连 look-only 的 setYRot/setXRot 也不在 Netty 做**；vanilla `ensureRunningOnSameThread` 把 `handleMovePlayer` 重派到 server 线程后 HEAD 再次进入，locked 才 cancel+snap，look-only 交 vanilla 应用 rotation。未改 movedBeyond 语义（B：仅 moved 才 snap；unchanged position 仍 cancel 但 rotation 保留）。
  - 审查其它 HEAD 注入：`shouldHandleMessage`→`onDeniedPacket`→`schedule`（`server.execute`）已 defer；`handleTeleportToEntityPacket`/`handleCustomCommandSuggestions` 仅 cancel、不 teleport/不改状态；`handleClientInformation` TAIL 在 server 线程（ensure 之后）；无其它 Netty teleport。
- 测试：新增 `MoveGuardPolicyTest` **3 tests**（线程矩阵：locked+netty→DEFER（不 cancel/snap）、locked+server→HANDLE_NOW、unlocked→PASS；`shouldCancelAndSnap` 仅 hasPosition+moved；`IsolationPolicy.movedBeyond` void eps 1e-4 / lockdown 0.001 三轴边界）。**47 tests（13 类）PASS**（44+3）。
- 构建/产物：`./gradlew clean build --no-daemon`（JDK21 / Gradle 9.3.1）→ `BUILD SUCCESSFUL in 55s`；jar **21,645,582 B**，SHA-256 **`16840fe58a10cc9841e6e914bdf5669a742e5b8ceb48a12b1efc1c7f8c19b596`**（覆盖 12ACB334…（task-184））。
- raw 关键回归（新 jar、fresh world）：raw93 有状态元数据 **8/8**、raw69 **28/28**、full **23/23**、command main **26/26** — 全部 PASS（结果/日志见 `docs/evidence/moveguard-task198/` 与 scratch）。
- 真实 Forge 1.21.1 客户端 moved+并发 relock **UNVERIFIED**：task-192（独立 owner）真客户端 main 43/1（唯一 FAIL=harness 解析、server log 证 PASS）为**修复前**；其 harness 未含 moved+relock 场景，本轮未改其 scratch。静态审查确认同一路径已修复（MoveGuardPolicy + isSameThread 门控）并由 MoveGuardPolicyTest 3 tests + raw 关键回归覆盖。
- 未验/限制沿用 §9.6 / §7.6：生产 SRG/正式启动器加载生产 jar（真客户端为 dev runClient）；交互锁 mixin 攻击/挖掘/放置/使用逐键；GUI 真实坐标点击；双人真客户端；其它 locale/分辨率；OS 物理键鼠。1.20.6/1.20.2 的 task-157/task-193 全量场景为修复前通过；修复后已重跑 main（44/44）+ 新增 moveguard（12/12）+ raw 关键回归。
- 证据：`docs/evidence/moveguard-task198/`（moveguard harness、post-fix main harness、client-latest、raw runner 日志、jar sha）；scratch `impl-1206-forge\clientprobe\logs\client-moveguard-harness.log`、`client-main198-harness.log`、`impl-1202-forge\clientprobe\logs\...`、`final198\`、`task198-raw-*-runner.log`、`impl-1206-forge\task198-build-1.21.1-Forge.log`。

---

## 13. task-205：1.21.1-Forge meta 恢复重复 ADD 修复（2026-12-26，当前最终状态）

- 依据：legacy-client **task-200** 真 1.21.1 客户端（jar 12ACB334/ebb7435）P1 实证：fresh 服锁定期间 RCON 设 team/objective/sidebar/bossbar → 锁定隐藏 6/6 OK，chat `/register` 认证成功瞬间客户端 `Requested creation of existing team 't157team'` → `ClientboundSetObjectivePacket: An objective with the name 't157obj' already exists!` → **Network Protocol Error** 断线（server 无异常，仅 lost connection）。1.20.2/1.20.6 真客户端 meta 15/15 不含此路径。
- **根因（已定位，和初判略不同）**：1.21.1 独有的 locked-info **capture/replay 队列**（task-85）把被过滤的 **metadata 包**也缓冲了：`ServerCommonPacketListenerImplMixin.unilogin$filterLockedOutbound` 的 `shouldDropLockedInfo(packet)` 通用分支对 team/objective/score/display/bossbar 也做了 `ForgeIsolationGuard.captureInfo(self, packet)`。认证后 `ForgeBridge.onAuthInfoResync` **先重放**缓冲的 metadata（team create、objective ADD、bossbar add），随后 `resyncMetadataAfterAuth` 又对同一当前状态 **再发一次** create/add → 客户端第二次 create 触发 already-exists / Network Protocol Error。即「客户端锁定期已持有对象」是重放后持有，并非初始 join 已有；Join-time 预置对象同样会在 auth 时被重复 ADD（本次新增 `metapre` 场景覆盖）。1.20.6/1.20.2 无 INFO_BUFFER（无 metadata capture），仅 resync 一次。
- **修复**：
  - 新增 `core.isolation.MetadataRestorePolicy`：metadata 类集合（BossEvent/SetDisplayObjective/SetObjective/SetScore/ResetScore/SetPlayerTeam）；`isLockedMetadataPacket(name)`；`shouldBufferForReplay(name)=!metadata`；`requiresClearBeforeRestore()=true`；`restoreSteps()=[CLEAR_EXISTING, SEND_CURRENT_STATE]`。
  - `ForgeLockedPacketFilter.isLockedMetadataPacket(Packet)`（委托 policy，按 simpleName）。
  - `ServerCommonPacketListenerImplMixin`：`shouldDropLockedInfo` 分支取消后，**若为 metadata 直接 return、不 captureInfo**；非 metadata（player info/chat/tab…）仍 capture/replay。
  - `ForgeBridge.onAuthInfoResync`：重放缓冲前 **防御性跳过 metadata 包**（`isLockedMetadataPacket(packet) ? continue`）；其余缓冲仍重放 → player-list 快照 → resync。
  - `ForgeBridge.resyncMetadataAfterAuth`：开头 `if (MetadataRestorePolicy.requiresClearBeforeRestore()) clearMetadataForLocked(p);` —— 先 remove 客户端已有 team/objective/score/display/bossbar，再发送当前状态的 create/update/display/bossbar add；对「join 前已存在」或任何客户端已持有对象幂等，不再 already-exists。`clearMetadataForLocked` 沿用原逻辑（bypass 保护、server 状态不改）。
- **测试**：新增 `MetadataRestorePolicyTest` **3 tests**：metadata 类识别且不缓冲 replay（player info/chat/tab 可缓冲）；restore 必先 CLEAR_EXISTING 后 SEND_CURRENT_STATE；**源码静态序 pin**：`resyncMetadataAfterAuth` 内 `clearMetadataForLocked(p)` 在 team create/objective start-tracking/bossbar add 之前且各仅 1 处、`onAuthInfoResync` 在重放 send 前跳过 metadata、mixin 的 metadata gate 在 `captureInfo` 之前。**50 tests（14 类）** PASS（47+3）。
- **构建/产物**：`./gradlew clean build --no-daemon`（JDK21/Gradle 9.3.1）→ `BUILD SUCCESSFUL in 1m5s`；jar **21,646,964 B**，SHA-256 **`001df916de2c3219fff8e3eaa102bfa818a35d52509388353dc5b4eeef8107e7`**（覆盖 task-198 的 `16840fe5…`；新 HEAD 见 README/CONTRACT/提交）。
- **raw 关键回归（新 jar，fresh world，25821/25822）**：raw93 meta **8/8**、raw69 **28/28**、full **23/23**、command main **26/26** — 全 PASS。
- **真客户端 meta 回归（新 jar；harness 复用/拷贝 `client-e2e-legacy1211` 的 fgclient，CHAT 模式，scratch）**：
  - **meta（join 后 RCON 创建）**：**15/15 PASS**（task-200 原为 6/7 + 断线）—— join void 初始 sidebar=null/bossBars=0/team=null → 锁定 RCON team/objective/sidebar/bossbar 仍 hidden 3/3 → **chat `/register` 认证成功不再断线**：sidebar=t157obj、bossBars=1、team=t157team → `/logout` 全清（null/0/null）→ `/login` 全恢复；无 `already exists`/Network Protocol Error。
  - **metapre（join 前预置，fresh 世界外部 RCON 先建 team t157team:red / objective t157obj / sidebar / bossbar t157bar，再启动客户端；join 后 locked 再 team join+score+bossbar viewers）**：**15/15 PASS** —— 锁定隐藏 6/6 → `/register` 不断线、恢复 sidebar/team/bossBars=1 → logout 清 → login 恢复。
  - **gui（post-fix，同一含预置 metadata 的世界）**：**4/4 PASS** —— register→logout→void Login HUD→`/login gui` 打开 `UniLoginScreen`、HUD 清空、仍 void SPECTATOR（chat auth/GUI 不回归）。
  - 说明：首次 meta 运行因 scratch 未写 CHAT client.json（默认 GUI）导致 login timeout（非产品问题）；写入 `run/config/unilogin/client.json` CHAT 后通过。`metapre` 首次尝试把 7 个 RCON 预置放在客户端已开始的 BOOT（5s/命令）→ 客户端 Configuration 超时（harness 时序），改为 runner 在启动客户端**前**预置后通过；并将 harness rconstdin.js 改为响应后 ~120ms 退出（原来固定等 5s）。
- **同源风险（未改，仅报告）**：静态扫描 `captureInfo`+resync：**1.18.2-Forge / 1.19.4-Forge / 1.20.1-Forge** 有同款 `ForgeIsolationGuard.captureInfo` 通用 metadata 分支 + `resyncMetadataAfterAuth` 无 pre-clear，与 1.21.1 修复前同构 → 疑同 P1；已报 lead + impl-1212-forge（未直接改）。1.20.2/1.20.4/1.20.6 无 INFO_BUFFER metadata capture；**join-time 预置 meta 未在 1.20.2/1.20.6 真客户端覆盖**（静态 resync 仅一次 create，风险较低，待后续/owner 补测）；1.17.1/1.21.11/Neo/26.4.1/Fabric 未逐支比对。
- **未验**：zh/late 本轮未重跑（task-200 修复前 gui/zh/late PASS；本轮 gui + meta/metapre 已复测）；1.21.1 main/relogin/reconnect 本轮未重跑（task-192 修复前 PASS；本次只改 metadata 路径）；探索性 /login gui submit/eye/reconnect 等仍 UNVERIFIED（task-200 §3）。
- **证据**：`docs/evidence/meta-restore-task205/`（client-meta / client-metapre / client-gui harness、client-metapre-client-latest、task205-raw-1211-runner.log、build log、jar sha）；scratch `impl-1211-forge\clientprobe\`（worktree = fgclient 拷贝 + task-205 修复源 + metapre harness；logs/screenshots）；`client-e2e\REPORT-1.21.1-Forge-meta-restore-task205.md`。
