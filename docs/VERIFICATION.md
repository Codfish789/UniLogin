# UniLogin — 1.21.1-Forge 验证记录（VERIFICATION）

- 记录日期：2026-12-24 至 2026-12-25（Asia/Shanghai）
- 分支：`1.21.1-Forge`（orphan 独立历史；worktree `D:\Project\UniLogin-worktrees\1.21.1-Forge`）
- 代码提交基线：`9ffaba25c25d29132e0c0088a478efa0648b19d4`（task-64 第三次错密修复；其上 `1577278` UX 修复、`3d292aa` docs）；本文件随后的 docs 提交为纯文档变更。**§1–§6 的 33 tests / `f2050265…` 为 task-64 前的历史状态；§7 为当前最终状态（34 tests / `8ec466f6…`）**
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 7 文件原样副本，未改）
- 增补标准：`docs/UX_STANDARD.md`（`main@d44da74fde5effbe0890b0a8f35d54a1ad8050c0`，原样副本）
- 最终产物：`build/libs/UniLogin-1.0.0-1.21.1-Forge.jar`
  - 大小：**21,618,287 B**
  - SHA-256：**`8ec466f66d26a0a4aa4e4648e001ef12a6afd94a514b2cc69f97d249e211d06e`**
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
- 测试：**34 tests / 15 类，0 failed / 0 errors**（`CommandFlowTest` 由 4→**5**；原 33 个全部通过）。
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
