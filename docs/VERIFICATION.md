# UniLogin 1.21.1-NeoForge — 验证记录（VERIFICATION）

> 分支：`1.21.1-NeoForge`（orphan，独立历史）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0）
> UX 增补：`main` 的 `docs/UX_STANDARD.md`（`d44da74`，post-preview UX standard；已复制到本分支 `docs/UX_STANDARD.md`）
> 记录时间：2026-12-24（Asia/Shanghai）。本文只记录**实际执行**的命令与结果；未执行项在 §6 明确列为未验证/限制，不虚报。
> 提交：稳定基线 `9c8feea` → UX 实现 `8b760d4` → 后续修复（void 维度旅行守卫/日志降噪/字体标题与测试文档）为本文所在最终提交（`git log -1`）。工作区 clean。

## 1. 结论摘要

| 项 | 结果 |
| --- | --- |
| `./gradlew clean build`（JDK 21.0.12.1，`org.gradle.java.home` 固定） | **BUILD SUCCESSFUL in 21s**（`final-clean-build.log`；含 97 个自动化测试） |
| 自动化测试 | **97 passed / 0 failed / 0 skipped**（10 类：原有 84 + 新增 `UxStandardTest` 13） |
| Universal Jar | 唯一 `build/libs/UniLogin-1.0.0-1.21.1-NeoForge.jar`，**23,821,243 B**，SHA-256 **`22272338613BEB976D498D39F774AA0C781278B93B36C7B3A6D6027043A5BC66`** |
| 字节码 | **major version 65**（Java 21，`javap -verbose io.github.codfish789.unilogin.UniLoginMod`） |
| Jar 内容 | 4880+ entries；项目类 + 10 语种 i18n/lang + `data/unilogin/dimension/void.json` + `dimension_type/void.json` + `META-INF/neoforge.mods.toml` + `META-INF/LICENSE-UniLogin`；`net/minecraft*`、`net/neoforged*`、`net/minecraftforge*`、`com/mojang*`、`org/lwjgl*`、`io/netty*` 条目 **0**；与安装服 `libraries/**/*.jar`（94 jars）精确类碰撞 **0**（仅 `META-INF` 资源；exclude 了 JNA/errorprone/checkerframework/slf4j/commons-logging/waffle/module-info/签名文件与 2 个指向被 exclude 库的 service 文件） |
| 官方 NeoForge 21.1.268 dedicated server | 候选最终 jar 真实启动 `Done (1.276s)`；payload 注册、commands registered、SQLite storage ready、server core started；无 ERROR/客户端类加载异常；`unilogin:void` 数据维度加载无错 |
| raw UX 提醒 `title` 场景 | **12/12 PASS**（最终 jar；`[ Register ]`/`[ Login ]` 常驻 title `fade(0,1000000,0)`、彩色 subtitle 每秒递减 59→50、单条短 guide、绿确认、`clear_titles`、单条 logout、REAUTH） |
| raw UX `chat` display / `interval=0` | **4/4 PASS** / **2/2 PASS**（10s 单行短提醒、无 title；interval=0 仅初始 guide、无 title） |
| raw 无客户端聊天命令 `main` | **25/26 PASS**（唯一 FAIL = 预期项：NeoForge 21.1 不向未协商客户端发 `unilogin:auth` 的 Challenge；其余 guide/注册/登录/错密/改密/登出/权限等全过；Fabric 的 raw 客户端独立打本服同样 25/26） |
| raw `isolationMode=void` 场景 | **11/11 PASS**（最终 jar；`unilogin:void` spectator、Y=100、两玩家相距 ≥512、title 常驻、注册回主世界原位/SURVIVAL、另一玩家仍在 void、`/logout` 回 void、`/login` 再回主世界） |
| raw void 断线回传/重连 | **4/4 PASS**（最终 jar：断开时已回主世界并保存；重连先 overworld/SURVIVAL 再入 void；不永久困 void） |
| 跨加载器（Fabric raw 聊天客户端 → NeoForge 服务端） | **25/26 PASS**（Fabric teammate 独立复跑，唯一 fail 同上述预期项；证据 `impl-1211-fabric/results/command-neoforge-from-fabric-main-2026-12-24T01-27-47-310Z.json`） |
| 已知缺口 | 真实 Minecraft 客户端 GUI/眼睛/布局/点击、客户端本地预测封锁（无 Mixin）、真实 TrueUUID、MySQL/MariaDB/PostgreSQL 真库、崩服强杀遗留 void、完整协议 Challenge/AuthSubmit raw E2E（NeoForge 协商限制）见 §5/§6 |

## 2. 构建工具链与可复现配方

环境：Windows 11，Oracle JDK 21.0.12.1（`C:\Program Files\Java\jdk-21.0.12.1`），Gradle wrapper **8.14.9**，ModDevGradle **2.0.151**（`net.neoforged.moddev`），NeoForge **21.1.268**（MC 1.21.1，official Mojang mappings）。仓库：Gradle Plugin Portal + `https://maven.neoforged.net/releases` + Maven Central（需代理 `http://127.0.0.1:7897`：`maven.neoforged.net` 本机直连被 DNS 污染；Mojang/Forge/Fabric maven 直连可用）。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
cd D:\Project\UniLogin-worktrees\1.21.1-NeoForge
.\gradlew.bat clean build       # 97 tests + jar；最终产物 build/libs/UniLogin-1.0.0-1.21.1-NeoForge.jar
.\gradlew.bat test              # 仅 97 个测试
```

- `gradle.properties` 固定 `org.gradle.java.home=C:/Program Files/Java/jdk-21.0.12.1`（换机删改并用 `JAVA_HOME` 指向 JDK 21）、`neo_version=21.1.268`、`minecraft_version=1.21.1`。
- 首次 `createMinecraftArtifacts`（NFRT 下载 MC 1.21.1、合并/反编译 5364 源、JDK 21 重编译 40.99s）实测 **4m8s** 成功（本机 JDK 21 javac 在 1.21.1 未崩溃）；之后 NFRT 缓存命中，`clean build` **21s**。
- `META-INF/neoforge.mods.toml` 必须无 BOM（PowerShell 5 `Set-Content -Encoding UTF8` 会加 BOM 导致 NightConfig `Invalid bare key: '?modLoader'`）；仓库文件为无 BOM UTF-8。
- `build.gradle`：`bundleDeps` 仅 6 个第三方库（sqlite-jdbc 3.46.1.3、H2 2.1.214、jbcrypt 0.4、mysql-connector-j 8.0.33、mariadb-java-client 3.1.4、postgresql 42.6.0）及其传递库，`jar` 只 shade 这些；排除 MC/NeoForge 依赖、`com/sun/jna/**`、`com/google/errorprone/**`、`org/checkerframework/**`、`org/slf4j/**`、`org/apache/commons/logging/**`、`waffle/**`、`module-info.class`、`META-INF/versions/*/module-info.class`、签名文件、`META-INF/services/org.apache.commons.logging.LogFactory`、`META-INF/services/waffle.util.cache.CacheSupplier`；保留 `org/sqlite/**` 原包（JNI 需要）；各 JDBC 驱动由 `Storage.loadDriver()` 显式 `Class.forName`。`pack.mcmeta` 已移除（避免与 NeoForge universal jar 资源同名）。
- 官方安装服：`neoforge-21.1.268-installer.jar --install-server <dir>`（`D:\Project\UniLogin-scratch\impl-1211-neoforge\server\neoforge`）；`java -Xmx2G @libraries/net/neoforged/neoforge/21.1.268/win_args.txt nogui`；`online-mode=false`、`server-port=25801`、`server-ip=127.0.0.1`。`gradlew runServer/runClient` 未作为验收路径。

## 3. 自动化测试（`gradlew clean build`：97/97 PASS）

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `ProtocolVectorTest` | 13 | `protocol-vectors.json` 16 向量 + 负向 + 常量（未随 UX 改动） |
| `CryptoKatTest` | 12 | RSA-OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM KAT/负向/完整 AuthSubmit 向量 |
| `PasswordHasherTest` | 7 | BCrypt-SHA256 75 字符、KAT、成本、畸形哈希 |
| `ConfigI18nTest` | 11 | 默认配置解析无非法键、非法值回退、reload 保留旧值；10 语种键数 166 完备/占位符、回退、按钮白名单（已同步新 i18n） |
| `StorageTest` | 10 | SQLite WAL/写串行/FULL/并发/purge/约束、H2、fail-closed |
| `AuthLogicFlowTest` | 15 | 注册/登录/失败计数/封禁/IP 限制/premium 迁移/IP 会话等 |
| `DeadlinePolicyTest` | 3 | authDeadline 竞态回归 |
| `AuditLogTest` | 6 | 审计固定 13 键、11 事件白名单、轮转、无敏感词 |
| `ApiContractTest` | 7 | 公共 API 1.0.0 签名/事件/SPI |
| `UxStandardTest`（新） | 13 | **UX_STANDARD**：新配置默认/大小写 trim/非法回退/WARN 报告/interval 范围；`ReminderStyle` 常驻 title 参数/渐变首尾与多色/倒计时 ceil+clamp；`ClientViewPolicy` 表单标题、Attempts 仅 LOGIN 且真实计数、authDeadline 不因 Challenge 轮换重置且快照只可拉早、Register→chat 用 `/register`、logout 单行策略、绿确认 key、客户端交互锁条件；`IsolationPolicy` lockdown/void 归一化、与 safeSpawn/inventoryBackup 冲突回退、voidSpot 确定性/≥512 分离/世界边界内/+0.5、returnDimension 永不回 void；10 语种 166 键/新文案/标题无产品名/短文案断言 |

另：`ConfigI18nTest` 既有 3 个断言按 UX 标准更新（162→166 键；`chat.button.gui` 正文 `[Window login] (/login gui)`），未删减断言。

## 4. UX_STANDARD 实现与验证对照

### 4.1 配置（`protocol.*`，`Config.DEFAULT_JSON` 生成，reload 生效）

| 键 | 默认 | 行为 |
| --- | --- | --- |
| `chatReminderIntervalSeconds` | 10（0–300） | 0 = 仅初始 guide（无 title/无周期 chat）；>0 = 周期提醒；越界回退 10 并记入 invalid |
| `chatReminderDisplay` | `title`（`title`/`chat`，大小写不敏感 trim） | 非法回退 `title` + WARN/报告键名；`chat` = 每 interval 单行短提醒、无 title |
| `isolationMode` | `lockdown`（`lockdown`/`void`） | 非法回退 `lockdown`；`void` 且 safeSpawn/inventoryBackup 开启时**回退 lockdown**（见 §5 偏差） |

`config/unilogin/config.json` 首次生成含三键（最终服实测：`"chatReminderIntervalSeconds": 10, "chatReminderDisplay": "title", "isolationMode": "lockdown"`）。

### 4.2 GUI（`client/AuthScreen.java`，编译通过 + 单测策略；真实客户端未实机）

- 顶部只显示本地化表单名（`unilogin.gui.title.login`="Login" / `.register`="Register" / `.setPassword`="Set Password"）；不再画 `UniLogin` 大标题/副标题（`getTitle()` 也返回表单名）。
- 每个密码框右侧紧贴一个 20×20 的 `EyeButton`（`Button` 子类）：代码绘制杏仁眼+瞳孔、显示时加斜线；message/tooltip 保留 "Show/Hide password" 无障碍文字；每框独立切换明文/`*` 掩码；移除了旧的全宽 "Show password" 文本按钮。
- `Time left`、`Attempts left` 位于输入框下方、主按钮上方；倒计时来自整体 `authDeadline`（`ClientBootstrap` 采用 `ClientViewPolicy.adoptOrClampDeadline`：Challenge 轮换不重置；ModeState/OpenGui 的 `remainingAuthTimeoutSeconds` 只可拉早）；`Attempts left` 仅 LOGIN 表单、仅真实计数（`0..254`；`0xFF`/未知隐藏），Register 不显示；本地校验失败不扣次数（`ClientBootstrap.remainingAttempts` 只从 Challenge/AuthResult 更新）。
- 布局按参考实现分三档（≥300 逻辑高、240–299 紧凑 427×240、<240 等比缩放），全部控件在 854×480（427×240 逻辑）内。
- 成功绿确认一行（协议路径 `finalizeAuthenticated` 新增 `register.success`/`login.success` 发送；命令路径原有）；`/logout` REAUTH：GUI 兼容客户端无聊天行并切回 LOGIN GUI；CHAT 兼容客户端单条 `Logged out.` + 可点击 `[Window login]`；vanilla/no-hello 单条 `Logged out.` + `/login` usage。
- **未验证**：真实 Minecraft 客户端渲染/点击/眼睛/小窗口截图均未实机（本分支无真实客户端 runClient 记录）；仅编译 + 纯 Java 策略测试 + raw 包级证据。

### 4.3 聊天/提醒/标题（raw 1.21.1 客户端实测，最终 jar）

- 初始 guide 单条短文案：`Not registered. Use /register <password> <confirm>`（无 `/login`）；登录表单 `Please log in: /login <password>. [Window login]`（可点击）。
- `display=title`（默认，最终 jar）：进入 CHAT 即发 `set_title_time {fadeIn:0,stay:1000000,fadeOut:0}` + `set_title_text`（`[ Register ]`/`[ Login ]`：ASCII 方括号多色 + 逐字 teal→cyan→indigo→violet 渐变、加粗，带 TextColor 组件） + `set_title_subtitle`（多色 `§b§l/register§r … §6§l58s`，`§` 旧式颜色码由原版客户端渲染；raw 客户端看到字面 `§`）；之后每 ~1s 仅重发 subtitle（实测 9 次，间隔 1032/1048/1049/1050/1048/1052ms，秒数 59→50）；`display=chat`（4/4）：每 10s 单行 `… (48s)`、无 title；`interval=0`（2/2）：仅初始 guide、无 title；认证成功/打开 GUI/断开/切 chat 均 `clear_titles {reset:true}`；`/logout` 后 title 切 `[ Login ]`。
- **偏差**：subtitle/guide 使用 `§` 旧式格式码（原版客户端可渲染多色；raw 断言需剥离/解析 §）；大标题为真实 TextColor 渐变组件。raw 证据不含渲染截图。

### 4.4 未认证保护 / ghost

- 服务端：保留 1.21.1 事件级全部锁定（移动锚点、伤害 `LivingIncomingDamageEvent`+`LivingDamageEvent.Pre`、目标、交互、容器、掉落/拾取、休眠、维度旅行、命令白名单、聊天等）。
- **ghost 缓解（服务端）**：取消 `BlockEvent.BreakEvent`/`RightClickBlock`/`LeftClickBlock` 后向该客户端回发 `ClientboundBlockUpdatePacket(level,pos)` 真实方块状态；已编译并部署。**未用真实客户端验证**（raw 客户端不做方块预测，无法验证 ghost 视觉）。
- **未实现**：客户端本地预测封锁（`Minecraft/doAttack/handleBlockBreaking/doItemUse`）需要 Mixin；本分支未引入 Mixin，因此未认证时客户端仍会先本地预测并发包（服务端取消 + 回发纠正）。Tab 补全、同 tick 背包点击仍与 1.20.1 基线一样未在包层拦截（见 §6）。

### 4.5 `isolationMode=void`（最终 jar，官方 1.21.1 服 + raw 客户端 11/11 + recover 4/4）

- 资源：`data/unilogin/dimension/void.json`（`minecraft:flat`，biome `minecraft:the_void`，`layers: []`）+ `data/unilogin/dimension_type/void.json`（同 Fabric 1.20.1 已验证方案；1.21.1 直接加载成功，服务端启动无错）。
- 流程：`Protection.onLockStarted` 在 void 可用时保存 return anchor（维度/坐标/朝向/原 gamemode）→ `setGameMode(SPECTATOR)` → `teleportTo(level, voidSpot)`（`IsolationPolicy.voidSpot(uuid)` 确定性网格，x/z 由 UUID 哈希映射 ±524,288，任意不同网格至少 512 格间隔）；`enforce` 对 void 玩家只做 void 锚点拉回，不再拉回主世界也不改 spectator abilities；`EntityTravelToDimensionEvent` 仅在非 void 锁定时取消（修复：原实现会取消 server 自己的 void 传送）。
- 认证成功：`Protection.onAuthenticated` → `restoreFromVoid` 恢复原 gamemode + 传送回保存锚点；`/logout` 重锁重新进 void；`/login`/`/register` 回主世界。断线/超时/kick：`disconnect`/`cleanupSession` 前回传保存锚点，避免 playerdata 停在 void。重连：`handleJoin` 先 `recoverFromVoidOnJoin`（若玩家当前在 `unilogin:void` → 主世界 spawn + SURVIVAL），再进入新 episode。
- **实测（最终 jar）**：`ux-void` 11/11：两名 raw 玩家 `RESPAWN gameMode=spectator dimension=unilogin:void`、位置 Y=100 且相距 342,528 格（x 500224.5/-446463.5 vs 157696.5/-482303.5）、title `[ Register ]` 常驻、A `/register` 后 `RESPAWN minecraft:overworld/survival` 回原坐标 (99.5,71,196.5)、B 仍在 void、A `/logout` 后 `RESPAWN unilogin:void/spectator` + `[ Login ]` title、`/login` 回 overworld/survival；`ux-recover` 4/4：断线时回 world 保存、重连 `login overworld/survival → respawn unilogin:void/spectator` 不困 void。
- 未验证：**崩溃/强杀时 playerdata 已落 void** 的真正 stale 场景（本机未做 kill -9 + RCON save-all 注入；`recoverFromVoidOnJoin` 代码已写但该分支未被真实触发）；`pending_restore/safeSpawn/inventoryBackup` 与 void 组合仅回退 lockdown（未实机）；真实客户端 spectator 画面/17³ nonAir=0 未测（raw 仅验证维度/模式/坐标，未做区块方块统计）。

## 5. E2E 证据（scratch：`D:\Project\UniLogin-scratch\impl-1211-neoforge\`）

| 场景 | 命令/脚本 | 结果 | 证据文件 |
| --- | --- | --- | --- |
| 最终 clean build | `gradlew.bat clean build` | BUILD SUCCESSFUL 21s；97/97 | `final-clean-build.log`、`worktree/build/test-results/test/*.xml` |
| 最终 jar 启动 | 官方 NeoForge 21.1.268 安装服；`server/neoforge` | Done 1.276s；payload/commands/SQLite ready；无 ERROR | `server-logs/final-run.log`、`final-void.log` |
| title 提醒 | `client/ux-probe-1211.js --scenario title --port 25801`（最终 jar） | **12/12 PASS** | `results/ux-title-2026-12-24T01-39-19-015Z.json`、`client-logs/ux-title-console4.log` |
| chat display | 同上 `--scenario chat`（display=chat，10s） | **4/4 PASS** | `results/ux-chat-2026-12-24T01-26-40-335Z.json` |
| interval=0 | 同上 `--scenario zero` | **2/2 PASS** | `results/ux-zero-2026-12-24T01-29-48-804Z.json` |
| 无客户端聊天命令 | `client/command-e2e-1211.js --scenario main --port 25801`（最终 jar） | **25/26 PASS**（唯一 fail = 预期无 Challenge） | `results/command-final-neoforge1211-main-2026-12-24T01-39-37-488Z.json`、`client-logs/cmd-main-console.log` |
| void | `ux-probe-1211.js --scenario void`（最终 jar，isolationMode=void） | **11/11 PASS** | `results/ux-void-2026-12-24T01-41-06-609Z.json`、`client-logs/ux-void-console3.log`、`server-logs/final-void.log` |
| void 断线/重连 | `ux-probe-1211.js --scenario recover`（最终 jar） | **4/4 PASS** | `results/ux-recover-2026-12-24T01-41-19-453Z.json`、`client-logs/ux-recover-console.log` |
| 跨加载器 Fabric raw → NeoForge | Fabric teammate 的 `command-e2e-1211.js`（无 ClientHello/无 Mod，仅 vanilla chat_command）打 25801 | **25/26 PASS**（唯一 fail 同预期项） | `impl-1211-fabric/results/command-neoforge-from-fabric-main-2026-12-24T01-27-47-310Z.json` |
| 审计/DB 抽查（最终 void 跑后） | 读 `server/neoforge/logs/unilogin-audit.log` / sqlite | 2 行：`REGISTER self`（13 键含 null）与 `LOGOUT COMMAND_LOGOUT`；DB 13 个 OFFLINE 账号、`password_hash` 80B、failed_attempts=0、`schema_version=1` | `server/neoforge/logs/unilogin-audit.log`、`server/neoforge/config/unilogin/unilogin.db` |

raw 客户端说明：minecraft-protocol 1.68.0 / `version:'1.21.1'`（protocol 767）；configuration 阶段自动回 pong；`system_chat`/title 为 NBT 组件，脚本做 flatten；不使用自定义 payload（NeoForge 协商限制见 §6.1）。

### 5.1 跨加载器与线上字节（1.21.1 三加载器）

- 应用层线上字节：`wire = [messageType u8] || appFrame("ULGN"|u16 0x0001|u8 type|fields)`；NeoForge 用单一 `CustomPacketPayload.Type`（`unilogin:auth`）+ `StreamCodec<RegistryFriendlyByteBuf, UniLoginPayload>` 直接 `writeBytes(wire)`/有界读取，vanilla custom-payload 封套写 `ResourceLocation("unilogin:auth")` 后直接是 codec 字节（无额外 wrapper/长度前缀；代码与 `ProtocolVectorTest` 证明）。与 Fabric/Forge 1.21.1 实测一致（Fabric Challenge 前缀 `01554c474e000101` 等；本分支向协商客户端发送时同字节，但本分支未在真实 NeoForge 协商客户端上抓包）。
- **NeoForge 21.1 平台约束（实测 + 源码定位）**：配置阶段强制 modded channel negotiation；`NetworkRegistry.checkPacket` 禁止向未协商客户端发任何 modded payload（raw/Forge/Fabric/原版客户端收不到 `unilogin:auth` Challenge；日志为 `payload send failed (UnsupportedOperationException)`；本分支已把该预期路径降为 DEBUG 不再刷 ERROR）；C2S 要求 `payloadSetup != null`（否则 "No Payload Setup" 断开）。`RegisterPayloadHandlersEvent` 的 `optional()` 只允许 adhoc 读取，不解除 `checkPacket`。
- 因此：Fabric/Forge/raw 客户端 → 本 NeoForge 服务端**只能走 vanilla 聊天命令路径**（已验证 25/26）；要使用 `unilogin:auth` 协议/GUI，客户端必须是完整 NeoForge 客户端（或模拟完整 NeoForge negotiation 的 raw 客户端，本轮未实现）。反向 NeoForge 客户端/Forge/Fabric 服务端的应用字节一致（由另两分支验证）。
- 1.21.1 三加载器互通结论：**聊天命令路径 + 共享 SQLite schema 可互通（已验证 Fabric raw → NeoForge）；协议 payload 互通在 NeoForge 服务端方向受限（如实标注，未宣称完整互通）**。

## 6. 未验证项、限制与已知偏差（如实声明）

1. **NeoForge 21.1 协商限制**：raw 协议 full（Challenge→ClientHello→ModeState/OpenGui→AuthSubmit→AuthResult，23 项）**未在本分支通过**；本分支未用完整 NeoForge 客户端验证 `unilogin:auth` 发包/收包（`sendToPlayer` 在协商成功时走 `PacketDistributor`；未实机）。1.21.1-Forge/Fabric 客户端不开 NeoForge 协商 → 只能聊天命令。
2. **真实 Minecraft 客户端**：本分支未运行 NeoForge `runClient`/真实客户端（时间/资源）；GUI 标题、眼睛图标、Time/Attempts 位置、854×480 布局、点击/提交、title 渲染（彩色渐变/每秒倒计时视觉）、GUI `/logout` 重开 GUI、CHAT `[Window login]` 可点击按钮、ghost 视觉、void 干净天空截图/17³ nonAir=0/entityCount=1、多玩家视角互不可见等仅编译/单测/raw 包级证据，**视觉与交互 UNVERIFIED**。Fabric 1.20.1/1.21.1 的真实客户端结果不能替代本分支证据。
3. **客户端本地预测封锁未实现**：无 Mixin（本分支未引入）。未认证时客户端仍可能本地预测挖/放/攻击；服务端取消并回发 `ClientboundBlockUpdatePacket` 纠正 ghost（BreakEvent/RightClick/LeftClick）。未做真实客户端 ghost 复测；客户端不发交互包未验证。
4. **Tab 补全 / 同 tick 背包点击**：无 Mixin，未在包层拦截（沿用 1.20.1 基线限制：命令补全列表仍可能泄露；容器打开被取消+每 tick 关闭，但同 tick 点击窗口理论存在）。
5. **void 崩服强杀恢复**：`recoverFromVoidOnJoin` 已实现；实测的 `recover` 场景是正常断开回传后重连（断线时 `onCleanup` 已把玩家送回主世界并保存，重连先 overworld/SURVIVAL 再入 void）。真正“playerdata 落在 `unilogin:void` 后重连”的 stale 分支未被真实触发验证；`void` 与 `safeSpawn/inventoryBackup` 同时开启仅自动回退 lockdown（`IsolationPolicy` 单测覆盖；**未输出 WARN 日志**，以本文档说明为偏差）；未测 void 与 pending_restore 组合。
6. **subtitle/guide 的 `§` 旧式颜色码**：`McText` 为 legacy § 字面量（原版客户端可渲染彩字）；raw 客户端/日志看到 `§` 字面量；大标题为 TextColor 组件渐变。未在真实客户端确认视觉。
7. **其它沿用 1.20.1 基线未在 1.21.1 重验项**：MySQL/MariaDB/PostgreSQL 真库（仅 SQLite/H2 单测）；TrueUUID 实机（反射保留）；proxy.mode=BUNGEE/VELOCITY 未实现（启动 ERROR 后按 NONE fail-closed）；online-mode=true/LAN 实机；优雅 `/stop` 的 WAL checkpoint 未验证（本轮重启均为强制结束进程）；跨服共享 DB；`/unilogin purge` 等管理员写路径仅单测；`ur` 并发/DoS 压力未测。
8. **Jar 未跑 `gradlew runServer/runClient`**；验收使用官方安装服 + Universal Jar。
9. **契约偏差**：在冻结契约之上按 `UX_STANDARD.md` 新增 3 个 `protocol` 键（默认 10/title/lockdown）与 4 个 reminder i18n 键（166 键）、13 处文案更新、`data/unilogin/dimension*` 数据包、`void` 行为；未改 Protocol/Schema/API 主契约。`protocol.chatReminderIntervalSeconds` 契约基线为 0（E-003 仅禁重复提醒），UX 标准恢复默认 10，已按 UX 标准（后置规范）执行并在 README/CONTRACT 声明。

## 7. 安全红线自查

- `src/main/java` 无 `Thread.sleep`/`LockSupport.park`（沿用基线）；BCrypt/JDBC 仍在有界 `authPool`/`cryptoPool`/写队列；`password` 仅 char[]/byte[] 短暂存在于认证任务，任务结束 wipe；审计/事件/日志不含密码/哈希/盐/nonce/私钥（`AuditLogTest`、`CryptoKatTest` 等）；`/unilogin info` 不输出哈希/盐。
- void 隔离：spectator + 空维度 + 服务端回传；未认证期间不回传主世界锚点；断线回传避免 playerdata 停在 void。
- 测试仅用一次性账号/临时 SQLite/隔离 world（scratch）；仓库无 `.db`/日志/配置/凭据；`LICENSE` 与 main 一致。
- 本轮为 E2E 在 scratch 启动过 NeoForge 服务端（25801，已停止/释放）；未改 main/其他 worktree/契约原文。

## 8. 复现清单

```powershell
# 构建/测试
cd D:\Project\UniLogin-worktrees\1.21.1-NeoForge
$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat clean build

# 启动官方服（已装在 scratch）
cd D:\Project\UniLogin-scratch\impl-1211-neoforge\server\neoforge
& 'C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe' -Xmx2G '@libraries/net/neoforged/neoforge/21.1.268/win_args.txt' nogui

# raw UX 探测（NODE_PATH 指向 minecraft-protocol 1.68.0）
$env:NODE_PATH='D:\Project\UniLogin-scratch\impl-1211-fabric\client\node_modules'
cd D:\Project\UniLogin-scratch\impl-1211-neoforge\client
node ux-probe-1211.js --port 25801 --scenario title   # 或 chat / zero / void / recover
node command-e2e-1211.js --label x --port 25801 --scenario main
```
