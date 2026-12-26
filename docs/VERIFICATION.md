# UniLogin 1.21.1-NeoForge — 验证记录（VERIFICATION）

> 分支：`1.21.1-NeoForge`（orphan，独立历史）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0）
> UX 增补：`main` 的 `docs/UX_STANDARD.md`（`d44da74`，post-preview UX standard；已复制到本分支 `docs/UX_STANDARD.md`）
> 记录时间：2026-12-24（Asia/Shanghai）。本文只记录**实际执行**的命令与结果；未执行项在 §6 明确列为未验证/限制，不虚报。
> 提交：稳定基线 `9c8feea` → UX 实现 `8b760d4` → void/重锁/日志修复 `45fcbff` → 首轮 VERIFICATION `43b31bb` → task-49 收尾（客户端 ghost Mixin + 真实 Style 多色副标题 + 103 tests + 本文更新，最终 HEAD `git log -1`）。工作区 clean。

## 1. 结论摘要

| 项 | 结果 |
| --- | --- |
| `./gradlew clean build`（JDK 21.0.12.1，`org.gradle.java.home` 固定） | **BUILD SUCCESSFUL in 5s**（缓存命中；`final2-clean-build.log`；含 103 个自动化测试） |
| 自动化测试 | **103 passed / 0 failed / 0 skipped**（11 类：原有 84 + `UxStandardTest` 15 + `MixinWiringTest` 4） |
| Universal Jar | 唯一 `build/libs/UniLogin-1.0.0-1.21.1-NeoForge.jar`，**23,831,473 B**，SHA-256 **`09677D5AEB5BECF2C151DEB295D0CFE222F2E65E9E8528D49A7D156640C52B38`** |
| 字节码 | **major version 65**（Java 21，`javap -verbose io.github.codfish789.unilogin.UniLoginMod`） |
| Jar 内容 | **4899 entries**；项目类 + 2 个 client Mixin 类（`mixin/client/{MinecraftMixin,MultiPlayerGameModeMixin}`）+ `unilogin.client.mixins.json` + `[[mixins]]`（`META-INF/neoforge.mods.toml`）+ 10 语种 i18n/lang + `data/unilogin/dimension/void.json` + `dimension_type/void.json` + `META-INF/LICENSE-UniLogin`；`net/minecraft*`、`net/neoforged*`、`net/minecraftforge*`、`com/mojang*`、`org/lwjgl*`、`io/netty*`、`org/spongepowered*`（Mixin 运行库**不打包**，由 NeoForge 提供）条目 **0**；与安装服 `libraries/**/*.jar`（94 jars）精确类碰撞 **0**（仅 `META-INF` 资源；exclude 了 JNA/errorprone/checkerframework/slf4j/commons-logging/waffle/module-info/签名文件与 2 个指向被 exclude 库的 service 文件） |
| 官方 NeoForge 21.1.268 dedicated server | 候选最终 jar 真实启动 `Done (1.276s)`；payload 注册、commands registered、SQLite storage ready、server core started；无 ERROR/客户端类加载异常；`unilogin:void` 数据维度加载无错 |
| raw UX 提醒 `title` 场景 | **13/13 PASS**（最终 jar；`[ Register ]`/`[ Login ]` 常驻 title `fade(0,1000000,0)`、**真实 Style 多色 subtitle（无 §/& 字面）** 每秒递减 59→50、单条短 guide、绿确认、`clear_titles`、单条 logout、REAUTH） |
| 真实 NeoForge 1.21.1 客户端 `runClient` | 启动至主菜单：`Selecting config unilogin.client.mixins.json`、`Mixing client.MinecraftMixin from unilogin.client.mixins.json into net.minecraft.client.Minecraft`、`UniLogin client 1.0.0 initialized`、`Sound engine started`；无 Mixin/启动崩溃（未连接服务器/未操作，见 §6） |
| raw UX `chat` display / `interval=0` | **4/4 PASS** / **2/2 PASS**（10s 单行短提醒、无 title；interval=0 仅初始 guide、无 title） |
| raw 无客户端聊天命令 `main` | **25/26 PASS**（唯一 FAIL = 预期项：NeoForge 21.1 不向未协商客户端发 `unilogin:auth` 的 Challenge；其余 guide/注册/登录/错密/改密/登出/权限等全过；Fabric 的 raw 客户端独立打本服同样 25/26） |
| raw `isolationMode=void` 场景 | **11/11 PASS**（最终 jar；`unilogin:void` spectator、Y=100、两玩家相距 ≥512、title 常驻、注册回主世界原位/SURVIVAL、另一玩家仍在 void、`/logout` 回 void、`/login` 再回主世界） |
| raw void 断线回传/重连 | **4/4 PASS**（最终 jar：断开时已回主世界并保存；重连先 overworld/SURVIVAL 再入 void；不永久困 void） |
| 跨加载器（Fabric raw 聊天客户端 → NeoForge 服务端） | **25/26 PASS**（Fabric teammate 独立复跑，唯一 fail 同上述预期项；证据 `impl-1211-fabric/results/command-neoforge-from-fabric-main-2026-12-24T01-27-47-310Z.json`） |
| 已知缺口 | 真实客户端连接后的 GUI/眼睛/布局/点击/ghost 实机交互（runClient 只到主菜单）、`MultiPlayerGameModeMixin` 在进入世界时的 apply 未单独观测、真实 TrueUUID、MySQL/MariaDB/PostgreSQL 真库、崩服强杀遗留 void、完整协议 Challenge/AuthSubmit raw E2E（NeoForge 协商限制）见 §5/§6 |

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
- **Mixin（客户端 ghost 封锁）**：`compileOnly 'net.fabricmc:sponge-mixin:0.16.4+mixin.0.8.7'`（NeoForged releases 仓库；运行期由 NeoForge 21.1.268 自带，不 shade）。`META-INF/neoforge.mods.toml` 用 NeoForge 20.5+ 的 `[[mixins]] config="unilogin.client.mixins.json"` 注册（FML `ModFileParser` 从 mods.toml 读 mixin 配置；非 Forge 47 的 manifest `MixinConfigs`）。`unilogin.client.mixins.json` 仅 `client` 列表（2 个类）、`compatibilityLevel: JAVA_21`、无 refmap（NeoForge 1.21.1 运行期即 official Mojang 名；Mixin 启动时打印 `Compatibility level JAVA_21 ... higher than maximum ... (JAVA_13)` 警告但正常应用）。专用服启动不加载 client mixin（实测正常 Done）。
- **真实客户端 `runClient`（dev，MDG）**：`gradlew.bat runClient` 使用 `build/moddev/artifacts/neoforge-21.1.268.jar` + NFRT 已下载资源，启动至主菜单（约 40s），日志 `runclient1.log` / `runclient2.log`（`runclient2` 带 `JAVA_TOOL_OPTIONS=-Dmixin.debug.verbose=true`）：`Selecting config unilogin.client.mixins.json`、`Preparing unilogin.client.mixins.json (2)`、`Mixing client.MinecraftMixin from unilogin.client.mixins.json into net.minecraft.client.Minecraft`、`UniLogin client 1.0.0 initialized`、`Minecraft: Setting user: Dev`、`Sound engine started`、纹理图集创建；无 FATAL/InjectionError。**未连接任何服务器、未做输入/截图**；`MultiPlayerGameModeMixin` 目标类进入世界时才加载，启动日志未单独出现其 `Mixing` 行（由静态字节测试 + 官方方法签名核对覆盖）。
- 官方安装服：`neoforge-21.1.268-installer.jar --install-server <dir>`（`D:\Project\UniLogin-scratch\impl-1211-neoforge\server\neoforge`）；`java -Xmx2G @libraries/net/neoforged/neoforge/21.1.268/win_args.txt nogui`；`online-mode=false`、`server-port=25801`、`server-ip=127.0.0.1`。`gradlew runServer/runClient` 未作为验收路径。

## 3. 自动化测试（`gradlew clean build`：103/103 PASS）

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
| `UxStandardTest`（新） | 15 | **UX_STANDARD**：新配置默认/大小写 trim/非法回退/WARN 报告/interval 范围；`ReminderStyle` 常驻 title 参数/渐变首尾与多色/倒计时 ceil+clamp；`ClientViewPolicy` 表单标题、Attempts 仅 LOGIN 且真实计数、authDeadline 不因 Challenge 轮换重置且快照只可拉早、Register→chat 用 `/register`、logout 单行策略、绿确认 key、客户端交互锁条件；`IsolationPolicy` lockdown/void 归一化、与 safeSpawn/inventoryBackup 冲突回退、voidSpot 确定性/≥512 分离/世界边界内/+0.5、returnDimension 永不回 void；10 语种 166 键/新文案/标题无产品名/短文案断言；**`StyledTemplate` 解析语义（color 重置格式/`&r`/未知码保留/无 § 字面）与 10 语种 subtitle 真实多色 runs**（命令青 bold `0x55FFFF`、参数灰 `0xAAAAAA`、`·` 深灰 `0x555555`、倒计时金 bold `0xFFAA00`，无 `§`/`&`/`{seconds}` 残留，≥3 显式 RGB 颜色） |
| `MixinWiringTest`（新） | 4 | 静态 wiring（不加载 MC 类）：`unilogin.client.mixins.json`（package、`client` 恰为 `client.MinecraftMixin`+`client.MultiPlayerGameModeMixin`、无 `server`/`mixins`/`refmap`、`defaultRequire=1`）；`META-INF/neoforge.mods.toml` 含 `[[mixins]] config="unilogin.client.mixins.json"`；`MinecraftMixin` 字节含目标 `Minecraft` + `continueAttack`/`startAttack`/`startUseItem` + `isInteractionLocked`；`MultiPlayerGameModeMixin` 字节含 `MultiPlayerGameMode` + `startDestroyBlock`/`stopDestroyBlock`/`continueDestroyBlock`/`destroyBlock`/`useItemOn`/`useItem`/`attack`/`interact`/`interactAt` + `InteractionResult.FAIL`；`ClientBootstrap.isInteractionLocked` 委托纯策略 |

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
- `display=title`（默认，最终 jar）：进入 CHAT 即发 `set_title_time {fadeIn:0,stay:1000000,fadeOut:0}` + `set_title_text`（`[ Register ]`/`[ Login ]`：ASCII 方括号多色 + 逐字 teal→cyan→indigo→violet 渐变、加粗，带 TextColor 组件） + `set_title_subtitle`（**真实 `MutableComponent` styled runs，无任何 `§`/`&` 字面**：`/register` 青 `0x55FFFF` bold、`<password> <confirm>` 灰 `0xAAAAAA`、`·` 深灰 `0x555555`、`59s` 金 `0xFFAA00` bold；`McText.styled` 由 `StyledTemplate` 纯解析器把 i18n 的 `&x` 模板转为 `Style.withColor(TextColor.fromRgb)` 分片，`/login`/其他语言同样处理）；之后每 ~1s 仅重发 subtitle（最终实测 9 次，间隔 1018/1048/1049/1045/1001/1049ms，秒数 58→50；raw 抓包文本已是 `/register <password> <confirm> · 58s` 无 §）；`display=chat`（4/4）：每 10s 单行 `… (48s)`、无 title；`interval=0`（2/2）：仅初始 guide、无 title；认证成功/打开 GUI/断开/切 chat 均 `clear_titles {reset:true}`；`/logout` 后 title 切 `[ Login ]`。
- **聊天/踢出组件**：`McText.chat/chatColored` 同样改为状态机 styled runs（`[[label|/command]]` 可点击按钮保留 ClickEvent/HoverEvent；不再输出 `§` 字面）；kick 文本为纯文本。raw 抓包 guide/logout/绿确认现为 `[UniLogin] Not registered. Use /register <password> <confirm>` 等纯文本（颜色为组件样式，raw flatten 不可见）。单元测试覆盖 subtitle 颜色 runs；真实客户端视觉渲染（含渐变/颜色/粗体）未截图 → UNVERIFIED。
- **说明**：UX 标准不再保留 legacy § 偏差；title 渐变与 subtitle/chat 均为真实 `Style`/`TextColor` 组件。

### 4.4 未认证保护 / ghost

- 服务端：保留 1.21.1 事件级全部锁定（移动锚点、伤害 `LivingIncomingDamageEvent`+`LivingDamageEvent.Pre`、目标、交互、容器、掉落/拾取、休眠、维度旅行、命令白名单、聊天等）。
- **客户端本地 ghost 封锁（已实现，client-only Mixin）**：`Mixin` 配置 `unilogin.client.mixins.json`（`[[mixins]]` 注册，仅 `client` 列表）：
  - `MinecraftMixin`（`@Mixin(Minecraft.class)`）在 HEAD 取消/短路 `continueAttack(boolean)`、`startAttack()`（返回 false）、`startUseItem()`；
  - `MultiPlayerGameModeMixin`（`@Mixin(MultiPlayerGameMode.class)`）在 HEAD 短路 `startDestroyBlock`/`continueDestroyBlock`/`destroyBlock`（返回 false）、`stopDestroyBlock`；`useItemOn`/`useItem`/`interact`/`interactAt`（返回 `InteractionResult.FAIL`）；`attack`；
  - 门控 `ClientBootstrap.isInteractionLocked()` → `ClientViewPolicy.interactionLocked(challenge != null, authenticated, incompatible, kickPending)`：**仅当本连接已接受 UniLogin Challenge 且未认证**；豁免/自动登录/其他服务器（无 Challenge）、协议不兼容、KICK 待处理均不锁；认证成功 `onAuthenticated` 清 challenge → 解锁。锁定期间不产生本地预测、不摆臂、不发攻击/使用/交互包。
  - 证据：`MixinWiringTest` 4 项静态字节测试（目标类/9+3 方法、门控、配置与 mods.toml 注册、无 refmap/不打包 Mixin）；`UxStandardTest.clientInteractionLockOnlyWhileAuthPending` 策略；真实 NeoForge dev 客户端 `runClient` 启动日志确认 `Preparing unilogin.client.mixins.json (2)` + `Mixing client.MinecraftMixin ... into net.minecraft.client.Minecraft` + 客户端初始化 + Sound engine，无崩溃；**未进入世界/未连接服务器**，故 `MultiPlayerGameModeMixin` 的 apply 与“锁定期间挖/放无效、无 ghost”的实机行为仍未验证。
- **服务端纵深**：取消 `BlockEvent.BreakEvent`/`RightClickBlock`/`LeftClickBlock` 后向该客户端回发 `ClientboundBlockUpdatePacket(level,pos)` 真实方块状态（保留；raw 客户端不做方块预测，无法以 raw 验证 ghost 视觉）。
- **仍未在包层拦截**：Tab 补全、同 tick 背包点击（沿用 1.20.1 基线缺口，见 §6）。

### 4.5 `isolationMode=void`（最终 jar，官方 1.21.1 服 + raw 客户端 11/11 + recover 4/4）

- 资源：`data/unilogin/dimension/void.json`（`minecraft:flat`，biome `minecraft:the_void`，`layers: []`）+ `data/unilogin/dimension_type/void.json`（同 Fabric 1.20.1 已验证方案；1.21.1 直接加载成功，服务端启动无错）。
- 流程：`Protection.onLockStarted` 在 void 可用时保存 return anchor（维度/坐标/朝向/原 gamemode）→ `setGameMode(SPECTATOR)` → `teleportTo(level, voidSpot)`（`IsolationPolicy.voidSpot(uuid)` 确定性网格，x/z 由 UUID 哈希映射 ±524,288，任意不同网格至少 512 格间隔）；`enforce` 对 void 玩家只做 void 锚点拉回，不再拉回主世界也不改 spectator abilities；`EntityTravelToDimensionEvent` 仅在非 void 锁定时取消（修复：原实现会取消 server 自己的 void 传送）。
- 认证成功：`Protection.onAuthenticated` → `restoreFromVoid` 恢复原 gamemode + 传送回保存锚点；`/logout` 重锁重新进 void；`/login`/`/register` 回主世界。断线/超时/kick：`disconnect`/`cleanupSession` 前回传保存锚点，避免 playerdata 停在 void。重连：`handleJoin` 先 `recoverFromVoidOnJoin`（若玩家当前在 `unilogin:void` → 主世界 spawn + SURVIVAL），再进入新 episode。
- **实测（最终 jar）**：`ux-void` 11/11：两名 raw 玩家 `RESPAWN gameMode=spectator dimension=unilogin:void`、位置 Y=100 且相距 342,528 格（x 500224.5/-446463.5 vs 157696.5/-482303.5）、title `[ Register ]` 常驻、A `/register` 后 `RESPAWN minecraft:overworld/survival` 回原坐标 (99.5,71,196.5)、B 仍在 void、A `/logout` 后 `RESPAWN unilogin:void/spectator` + `[ Login ]` title、`/login` 回 overworld/survival；`ux-recover` 4/4：断线时回 world 保存、重连 `login overworld/survival → respawn unilogin:void/spectator` 不困 void。
- 未验证：**崩溃/强杀时 playerdata 已落 void** 的真正 stale 场景（本机未做 kill -9 + RCON save-all 注入；`recoverFromVoidOnJoin` 代码已写但该分支未被真实触发）；`pending_restore/safeSpawn/inventoryBackup` 与 void 组合仅回退 lockdown（未实机）；真实客户端 spectator 画面/17³ nonAir=0 未测（raw 仅验证维度/模式/坐标，未做区块方块统计）。

## 5. E2E 证据（scratch：`D:\Project\UniLogin-scratch\impl-1211-neoforge\`）

| 场景 | 命令/脚本 | 结果 | 证据文件 |
| --- | --- | --- | --- |
| 最终 clean build（task-49） | `gradlew.bat clean build` | **BUILD SUCCESSFUL 5s；103/103 tests** | `final2-clean-build.log`、`worktree/build/test-results/test/*.xml` |
| 最终 jar 启动（task-49） | 官方 NeoForge 21.1.268 安装服；`server/neoforge`（jar SHA `09677D5A…`） | Done 0.989s / 1.207s；payload/commands/SQLite ready；无 ERROR | `server-logs/final2-lockdown.log`、`final2-void.log`（脚本 `final-e2e.ps1`） |
| title 提醒（最终 jar） | `client/ux-probe-1211.js --scenario title --port 25801` | **13/13 PASS**（含 “subtitle is styled Text runs (no literal §/& codes)”） | `results/ux-title-2026-12-24T02-00-37-976Z.json`、`client-logs/final2-title-console.log` |
| chat display | 同上 `--scenario chat`（display=chat，10s） | **4/4 PASS**（上一构建 `2227…`；源码等价，之后仅 Mixin/styled/日志改动，聊天提醒逻辑未变） | `results/ux-chat-2026-12-24T01-26-40-335Z.json` |
| interval=0 | 同上 `--scenario zero` | **2/2 PASS**（同上） | `results/ux-zero-2026-12-24T01-29-48-804Z.json` |
| 无客户端聊天命令（最终 jar） | `client/command-e2e-1211.js --scenario main --port 25801` | **25/26 PASS**（唯一 fail = 预期无 Challenge） | `results/command-final2-neoforge1211-main-2026-12-24T02-00-56-636Z.json`、`client-logs/final2-cmd-main-console.log` |
| void（最终 jar） | `ux-probe-1211.js --scenario void`（isolationMode=void） | **11/11 PASS** | `results/ux-void-2026-12-24T02-02-09-038Z.json`、`client-logs/final2-void-console.log`、`server-logs/final2-void.log` |
| void 断线/重连（最终 jar） | `ux-probe-1211.js --scenario recover` | **4/4 PASS** | `results/ux-recover-2026-12-24T02-02-21-267Z.json`、`client-logs/final2-recover-console.log` |
| 真实 NeoForge 1.21.1 客户端 `runClient` | `gradlew.bat runClient`（dev；第二次带 `JAVA_TOOL_OPTIONS=-Dmixin.debug.verbose=true`） | 启动至主菜单；`Mixing client.MinecraftMixin ... into net.minecraft.client.Minecraft`、`UniLogin client 1.0.0 initialized`、`Sound engine started`；无崩溃。未连接服务器/未截图（见 §6） | `runclient1.log`、`runclient2.log`、`wip/runclient2-mixin-verbose.log` |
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
2. **真实 Minecraft 客户端（连接后的交互/视觉）**：NeoForge dev `runClient` 已实测启动至主菜单（客户端初始化 + `MinecraftMixin` 成功注入，见 §2/§5），但**未连接任何服务器、未输入、未截图**；GUI 标题/眼睛图标/Time/Attempts/854×480 布局/点击/提交、title 彩色渐变与每秒倒计时视觉、GUI `/logout` 重开 GUI、CHAT `[Window login]` 可点击、void 干净天空截图/17³ nonAir=0/entityCount=1/多玩家互不可见、ghost 实机观感等仍 **UNVERIFIED**。Fabric 1.20.1/1.21.1 的真实客户端结果不能替代本分支证据。
3. **客户端 ghost 封锁的实机验证边界**：`MinecraftMixin` 已在 `runClient` 日志确认注入 `Minecraft`；`MultiPlayerGameModeMixin` 目标类进入世界才加载，启动日志只见 `Preparing unilogin.client.mixins.json (2)`，未单独看到其 `Mixing` 行（方法签名按 `javap` 官方名核对并由 `MixinWiringTest` 静态断言）。因此“未认证时按住左键/右键/攻击在真实客户端不产生预测、不发交互包、无 ghost；认证后可正常挖放”这一行为**未做端到端实机验证**；仅代码路径 + 静态 wiring + 客户端启动成功。服务端取消 + `ClientboundBlockUpdatePacket` resync 仍保留为纵深。Mixin 启动有 `compatibilityLevel JAVA_21 > max (JAVA_13)` 警告但正常应用（无崩溃）。
4. **Tab 补全 / 同 tick 背包点击**：未新增对应 Mixin，未在包层拦截（沿用 1.20.1 基线限制：命令补全列表仍可能泄露；容器打开被取消+每 tick 关闭，但同 tick 点击窗口理论存在）。
5. **void 崩服强杀恢复**：`recoverFromVoidOnJoin` 已实现；实测的 `recover` 场景是正常断开回传后重连（断线时 `onCleanup` 已把玩家送回主世界并保存，重连先 overworld/SURVIVAL 再入 void）。真正“playerdata 落在 `unilogin:void` 后重连”的 stale 分支未被真实触发验证；`void` 与 `safeSpawn/inventoryBackup` 同时开启仅自动回退 lockdown（`IsolationPolicy` 单测覆盖；**未输出 WARN 日志**，以本文档说明为偏差）；未测 void 与 pending_restore 组合。
6. **颜色组件**：subtitle 已改为真实 `Style`/`TextColor` runs（单元测试断言 10 语种无 `§`/`&` 字面、命令青 bold/参数灰/`·` 深灰/倒计时金 bold；raw 抓包文本为纯文本且每秒递减），chat/guide/logout/绿确认/踢出同样改为 styled runs（`McText` 状态机；按钮保留 ClickEvent）；**真实客户端视觉颜色/渐变/粗体仍未截图确认**（`runClient` 主菜单阶段无连接）。`chat.clickHint` hover 文本纯文本。
7. **其它沿用 1.20.1 基线未在 1.21.1 重验项**：MySQL/MariaDB/PostgreSQL 真库（仅 SQLite/H2 单测）；TrueUUID 实机（反射保留）；proxy.mode=BUNGEE/VELOCITY 未实现（启动 ERROR 后按 NONE fail-closed）；online-mode=true/LAN 实机；优雅 `/stop` 的 WAL checkpoint 未验证（本轮重启均为强制结束进程）；跨服共享 DB；`/unilogin purge` 等管理员写路径仅单测；`ur` 并发/DoS 压力未测。
8. **`gradlew runServer` 未跑**（验收使用官方安装服 + Universal Jar）；`runClient` 仅验证启动到主菜单（未入服/未截图）。
9. **契约偏差**：在冻结契约之上按 `UX_STANDARD.md` 新增 3 个 `protocol` 键（默认 10/title/lockdown）与 4 个 reminder i18n 键（166 键）、13 处文案更新、`data/unilogin/dimension*` 数据包、`void` 行为、client-only Mixin（`[[mixins]]` + compileOnly sponge-mixin，不打包）用于未认证本地交互封锁；未改 Protocol/Schema/API 主契约。`protocol.chatReminderIntervalSeconds` 契约基线为 0（E-003 仅禁重复提醒），UX 标准恢复默认 10，已按 UX 标准（后置规范）执行并在 README/CONTRACT 声明。

## 7. 安全红线自查

- `src/main/java` 无 `Thread.sleep`/`LockSupport.park`（沿用基线）；BCrypt/JDBC 仍在有界 `authPool`/`cryptoPool`/写队列；`password` 仅 char[]/byte[] 短暂存在于认证任务，任务结束 wipe；审计/事件/日志不含密码/哈希/盐/nonce/私钥（`AuditLogTest`、`CryptoKatTest` 等）；`/unilogin info` 不输出哈希/盐。
- void 隔离：spectator + 空维度 + 服务端回传；未认证期间不回传主世界锚点；断线回传避免 playerdata 停在 void。
- 客户端 lock 仅在已接受 Challenge 且未认证时生效（`ClientViewPolicy.interactionLocked`，单测覆盖豁免/自动/不兼容/KICK 边界）；Mixin 为 client-only 且不 shade 运行库；未认证时客户端不预测不发包，服务端 cancel+resync 为第二层。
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

# 真实客户端（dev，主菜单启动；无需连接）
cd D:\Project\UniLogin-worktrees\1.21.1-NeoForge
$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat runClient
```

## 9. task-86 最终验收（actionbar/i18n、默认 void + 硬冻结、安全过滤；最终 jar）

> 基线：task-49 提交 `1ddded7`（103 tests，jar SHA `09677D5A…`）。本轮从该基线增量实现；最终提交以 `git log -1` 为准。
> 最终 clean build：`gradlew.bat clean build` → **BUILD SUCCESSFUL**（`t86-clean-build.log`）。
> 最终 jar：`build/libs/UniLogin-1.0.0-1.21.1-NeoForge.jar`，**23,854,517 B，4,909 entries**，
> **SHA-256 `0024925FA34CA515EA06E9585390076012E566B8FD5FC8243E7C233AFF189D55`**，class major 65。
> 验证服：官方 NeoForge 21.1.268 安装版（`scratch/impl-1211-neoforge/server/neoforge`，MC 1.21.1，port 25801/RCON 25802，离线模式，eula 已同意）。

### 9.1 自动化测试（最终源码 `clean build`）

**111/111 passed（12 类，0 failed / 0 skipped）**：

| 测试类 | 数量 | 说明 |
| --- | ---: | --- |
| `ApiContractTest` / `AuditLogTest` / `AuthLogicFlowTest` / `CryptoKatTest` / `DeadlinePolicyTest` / `PasswordHasherTest` / `ProtocolVectorTest` / `StorageTest` | 7/6/15/12/3/7/13/10 | 既有契约/加密/流程/存储测试保持通过 |
| `ConfigI18nTest` | 11 | 10 语种 **167 键**完备/占位符一致（新增 `unilogin.reminder.actionbar`；subtitle 去 `{seconds}`） |
| `UxStandardTest` | 17 | 默认值改为 `isolationMode=void`（缺失/非法→void、显式 `lockdown` 保留、safeSpawn/inventoryBackup 冲突→lockdown）；subtitle 仅命令；actionbar 10 语种真实 Style 彩色 runs（标签灰/数字金 bold）；`ReminderStyle` attempts/refresh/1s 策略；移动冻结 `movedBeyond`/`movementFrozen` |
| `IsolationSecurityPolicyTest`（新） | 4 | C2S allow/deny 表不相交且覆盖危险 handler（含 `handleTeleportToEntityPacket`）；缺失/未列入 handler 检测；pre-void 出站表含 chunk/light/block/entity/position/spawn 且不丢 login/respawn/title/actionbar/chat；locked-info 表含 team/scoreboard/bossbar/tab/chat |
| `MixinWiringTest` | 6 | 原 4 项更新为 4 个 client Mixin；新增 server-only 配置 wiring（`server.PlayerListMixin`、`server.ServerLoginPacketListenerImplMixin`、`server.ServerCommonPacketListenerImplMixin`、`server.ServerGamePacketListenerImplMixin`；无 `client`/common 列表；mods.toml 注册两个 `[[mixins]]`）；`KeyboardInputMixin` 在 `tick` **TAIL** 清零 8 字段、`LocalPlayerMixin` 在 `aiStep` 清零速度/冲刺 |
| 合计 | **111** | `build/test-results/test/TEST-*.xml`；`t86-clean-build.log` |

### 9.2 真实 Dedicated Server 启动（最终 jar）

`server-logs/t86-final-e2e.log`：`Done (2.023s)`；`isolationMode=void effective: ... (SPECTATOR, hard-frozen movement, per-player spots)`（首次删配置后生成默认 `config.json` 的启动日志见 `t86-run2.log`：未显式配置即 `void`）；
`locked C2S allow/deny handler table verification: ok (...)`（通过反射校验真实 1.21.1 `ServerGamePacketListenerImpl`/`ServerCommonPacketListenerImpl` handler 名）；
`command aliases synced at server start`；无 ERROR/FATAL、无 Mixin apply 失败。真实 mixin 日志（`-Dmixin.debug.verbose=true`，`t86-run3.log`）确认
`Mixing server.PlayerListMixin`、`Mixing server.ServerGamePacketListenerImplMixin`、`Mixing server.ServerCommonPacketListenerImplMixin` 注入成功。

### 9.3 raw E2E（最终 jar；minecraft-protocol 1.68.0 / 1.21.1 protocol 767，无 ClientHello/无 Mod 的纯原版命令路径）

| 场景 | 结果 | 证据（results/client-logs） |
| --- | --- | --- |
| `title`（默认 void；title+subtitle+actionbar/attempts/late） | **18/18 PASS** | `results/ux-title-2026-12-24T20-48-51-371Z.json`、`client-logs/t86-final-title.log` |
| `locale`（迟到 ClientSettings zh_CN 整组刷新） | **8/8 PASS** | `results/ux-locale-2026-12-24T20-49-12-659Z.json`、`client-logs/t86-final-locale.log` |
| `void`（默认 void 流程/回原位/再锁） | **11/11 PASS** | `results/ux-void-2026-12-24T20-49-21-300Z.json`、`client-logs/t86-final-void.log` |
| `recover`（正常断开重连/stale void 恢复） | **4/4 PASS** | `results/ux-recover-2026-12-24T20-49-34-008Z.json`、`client-logs/t86-final-recover.log` |
| `command main`（纯原版命令全流程） | **25/26**（唯一 fail = 预期：NeoForge 21.1 协商限制，raw 客户端收不到 `unilogin:auth` Challenge；§6.1 同） | `results/command-t86-final-main-2026-12-24T20-49-47-587Z.json`、`client-logs/t86-final-command.log` |
| `sec`（安全套件，17 项） | **17/17 PASS** | `results/sec-2026-12-24T20-50-18-720Z.json`、`client-logs/t86-final-sec-console.log` |
| `lockdown`（显式 `isolationMode=lockdown`） | **5/5 PASS** | `results/ux-lockdown-2026-12-24T20-45-33-193Z.json`、`client-logs/t86-lockdown.log`、`server-logs/t86-run6-lockdown.log`（同一最终源码的构建；之后仅 clean 重建） |

关键断言摘要：

- **actionbar + i18n（task-69/71）**：默认 `title` 模式 raw 抓包：`set_title_text` = `[ Register ]`；`set_title_subtitle` = `/register <password> <confirm>`（**仅命令、无秒数、无 §/& 字面**）；`action_bar` 首包 `Time left: 58s · Attempts left: 3`（无 §/&，标签灰 0xAAAAAA / 数字金 bold 0xFFAA00 在单测逐语种断言），随后每秒 `58s→53s…` 递减、间隔 ~1000ms；注册成功发 `clear_titles`+空 actionbar；CHAT `/logout` 后恢复 `[ Login ]` + actionbar attempts 3；故意错密后 **1.8s 内** actionbar 出现 `Attempts left: 2`（3→2 immediate），再 `/login` 成功；初始 guide 仅单条 `/register`、无周期聊天；`chat`/`interval=0` 逻辑未动（既有测试保持）。
- **迟到 ClientSettings**：`settings {locale:'zh_CN'}` 后 2.5s 内重发本地化 title（`注册`）、仅命令本地化 subtitle、本地化 actionbar（含 `秒`/次数），倒计时继续递减不回满；随后 `/register` 成功（中文成功行）。
- **默认 void + 硬冻结**：不写 `isolationMode` 时日志 `isolationMode=void effective`；join 后 `respawn` = `unilogin:void` / `spectator`；raw 发送 `position` (+8,+1,-6) 后 700ms RCON 查询仍在锚点（误差 <0.05）；发送 `look` yaw=123/pitch=12 后旋转更新为 `[123.0f, 12.0f]` 且位置不变（仅转视角放行）；每 tick 兜底 `enforceVoid` 改为 `movedBeyond(eps)` 立即 `teleportTo` 保留当前 yaw/pitch；`VOID_MOVE_EPSILON=1e-4`。
- **替代默认 lockdown 回归**：显式 `isolationMode=lockdown` 启动 → 玩家留在 overworld/survival（无 void respawn）、title/actionbar 正常、`/register` 原地成功（5/5）。
- **纯 datapack**：`unilogin:void` 仅 `data/unilogin/dimension/void.json` + `dimension_type/void.json`（flat + `minecraft:the_void` + `layers: []`）；无任何 Java 维度注册代码；测试/构建/服务器均从资源包加载（本轮未改数据文件）。
- **安全（task-76/81/82，`sec` 17/17）**：
  1. **join→void 0 泄漏**：A 加入后到 void respawn 前抓到的包仅 `custom_payload, login(overworld/survival), difficulty, abilities, held_item_slot, declare_commands, unlock_recipes, server_data, player_info(仅自己), update_time, game_state_change, set_ticking_state, step_tick, window_items, ...`；无 `map_chunk/update_light/unload_chunk/spawn_position/position/block_*/entity_*` 等（由 `ServerCommonPacketListenerImplMixin` 在 play `send` 入口按 `shouldFilterPreVoidOutbound` 丢弃，void 进入前 `preVoidJoin` 标记清除后放行）。
  2. **锁定期元数据隐藏**：`player_info` 仅 A 自己（无 B）；`teams/scoreboard_objective/scoreboard_display_objective/scoreboard_score/boss_bar/playerlist_header` 计数均为 0（RCON 为 B 建 team/score/display、bossbar 且 `bossbar set audit:bar players @a` 把 A 加为观众也被过滤）。
  3. **spectate 拒绝**：raw 发 `spectate {target: B uuid}` 后 A 仍在 `unilogin:void`、无 respawn、连接不断（`handleTeleportToEntityPacket` 在 deny 表，由 `ServerGamePacketListenerImplMixin` HEAD 取消；其余 deny（交互/容器/创造/查询/能力/难度/命令块/补全等）由同一注入数组按表取消，反射启动校验 `ok`；raw 逐个发送未全做，见 §9.5）。
  4. **重复登录**：同名重复连接与大小写变体（`SecA…` → `seca…`）均被新连接 `end` 拒绝，旧 A 仍在线（`list` 仅一条 A）、仍可 `/login` 成功；`ServerLoginPacketListenerImplMixin` 在 `verifyLoginAndFinishConnectionSetup` HEAD 先于 vanilla `disconnectAllPlayersWithProfile` 拒绝（真实 1.21.1 会在登录阶段先踢旧会话——本轮实测发现并修复），`PlayerListMixin` 为第二道防线。
  5. **认证 resync**：A `/register` 成功后 `player_info` 恢复 A+B；`teams/scoreboard_objective/scoreboard_display_objective/scoreboard_score/boss_bar` 全恢复（`resyncVisibilityAfterAuth` 在 `finalizeAuthenticated` 与 `completeNonSubmitSuccess` 调用；1.21.1 `CustomBossEvent.getPlayers()` 返回 `ServerPlayer` 集合，已按 UUID 匹配观众，实测修复 bossbar 未重发）。
  6. **`/logout` 再隐**：A `/logout` 回 `unilogin:void`；收到 `player_remove`（B 的 UUID）、`teams`/`scoreboard_objective`/`boss_bar` 移除包；无 B 的 `player_info` 条目；此后旧会话 `/login` 仍成功。
  7. **别名启动时注册**：`server_start` 后 `command aliases synced at server start`；raw `/l <password>` 被解析为 `/login`（响应走登录校验/未注册提示，而非 unknown command）；`/login`、`/register`、`/logout` 命令正常。修复前别名在 `RegisterCommandsEvent` 阶段因配置未加载而用默认空别名，`ServerStartedEvent` 增补 `syncAliases`。
- **已知真实异常/修复记录**：① 出站 Mixin 描述符最初写成 `net/minecraft/network/protocol/PacketSendListener` → 真实服 FATAL `InvalidInjectionException`；1.21.1 实为 `net/minecraft/network/PacketSendListener`，修正后启动正常（`t86-run2.log` 记录失败、`t86-run3.log` 成功）。② 1.21.1 原版在 login 阶段 `disconnectAllPlayersWithProfile` 先踢旧会话（`placeNewPlayer` 之前），故增加 `ServerLoginPacketListenerImplMixin`；`placeNewPlayer` HEAD 的 `PlayerListMixin` 对同 UUID 已太晚（`t86-sec3` 实测旧会话被踢）。③ `CustomBossEvent#getPlayers()` 为 `Collection<ServerPlayer>`，初版与 `getScoreboardName()` 比较导致 resync 不发 bossbar；按 UUID 比较后 `sec` 17/17。
- **真实 NeoForge 1.21.1 客户端 `runClient`**：`gradlew.bat runClient` 到达主菜单（`Setting user: Dev`、`UniLogin client 1.0.0 initialized (GUI + chat-command fallback)`、`Sound engine started`，`runclient-t86.log`）。verbose 启动日志 `runclient-t86-verbose.log` 确认 `Preparing unilogin.client.mixins.json (4)` → `Mixing client.MinecraftMixin ... into net.minecraft.client.Minecraft`、`Mixing client.LocalPlayerMixin ... into net.minecraft.client.player.LocalPlayer`；同时 `Preparing unilogin.server.mixins.json (4)` 出现在物理客户端但**无任何 `Mixing server.*`**（server-only 列表被跳过，未发生 MixinTargetAlreadyLoaded/apply 失败）；`client.KeyboardInputMixin` 目标类在仅主菜单启动时尚未加载（无 Mixing 行）、`MultiPlayerGameModeMixin` 同 task-49（进世界才加载）→ 进服后的应用与效果仍 **UNVERIFIED**。**未连接世界做按键/实操**。

### 9.4 文档/提交

- `README.md`、`CONTRACT.md` 增补默认 void、actionbar/167 键、硬冻结与安全过滤说明；`docs/VERIFICATION.md` 增加本节。
- 提交：见 `git log`（本轮提交在 task-49 `1ddded7` 之后）；未推送前以 `git show --stat HEAD` 为准；推送后 `origin/1.21.1-NeoForge` 指向最终 HEAD。

### 9.5 未验证项与限制（如实）

1. **真实客户端本地移动冻结（task-73 客户端部分）**：`KeyboardInputMixin`（`KeyboardInput.tick` **TAIL**——在 `KeyboardInput` 按当前按键重算 `forwardImpulse/leftImpulse/jumping/shiftKeyDown/up/down/left/right` 之后清零）与 `LocalPlayerMixin`（`aiStep` HEAD/TAIL 清零 `deltaMovement`/`sprinting`）已编译、字节码 wiring 测试通过；但**未在真实客户端按住 W/A/S/D/空格/Shift 做位移观测**（raw minecraft-protocol 客户端无本地预测，不能验证；`runClient` 仅到主菜单）。Fabric 复测发现“`tickMovement` HEAD 清零会被后续 `Input.tick` 重新填充”的坑已在设计上规避（挂在 `tick` TAIL 而非 HEAD），仍需实机确认。服务端侧冻结（`handleMovePlayer` 立即 snapping + 每 tick）已 raw + RCON 验证。
2. **C2S deny 的逐包 raw 覆盖**：raw 实测 `spectate` 拒绝、look-only 放行、带位置移动立刻回锚；其余 deny handler（`handlePlayerAction`/`handleUseItemOn`/`handleUseItem`/`handleInteract`/`handleContainerClick`/`handleSetCreativeModeSlot`/`handleSetCommandBlock`/`handleEntityTagQuery`/`handlePlayerAbilities`/`handleCustomCommandSuggestions`/`handleChatSessionUpdate` 等）由同一 `@Inject` 数组 + 纯策略表 + 启动反射校验（`handler table verification: ok`）覆盖，**未逐包 raw 发送验证其服务端效果**（客户端 ghost/移动锁为第一层，服务端为第二层）。`verifyServerHandlers` 的 informational 未列入项为 `handleCookieResponse/handleResourcePackResponse/handleMessageDecodeFailure` 与 Mixin 生成的 `handler$…` 方法（不影响 deny 表）。
3. **server-only Mixin 集成服务器边界**：安全 Mixin 放在 `unilogin.server.mixins.json` 的 `"server"` 列表（避免物理客户端 `MixinTargetAlreadyLoaded`）；**仅专用服务器生效**，物理客户端内置服务器/LAN 托管不加载这些安全 Mixin（客户端 ghost/移动输入锁仍生效；`PlayerList`/`ServerLogin`/C2S/出站过滤在该场景不生效）。本次 E2E 全部为专用服务器（官方 NeoForge 安装）。
4. **GUI/实机视觉**：actionbar 真实客户端渲染位置/颜色（视觉）、GUI `Attempts left` 只读 Login、眼睛按钮/854×480 布局/点击等仍沿用 task-49 的未验证清单（§6）；本轮只做 raw 抓包与单测，未做 GUI 自动化/截图。
5. **崩溃强杀 stale void**：本轮 `recover` 仍是正常断开回传后重连（4/4）；真正 kill -9 遗留 playerdata 的 stale 场景仍未实测（`recoverFromVoidOnJoin` 逻辑未改）。
6. **兼容性/其他**：真实 TrueUUID/GUI 客户端、MySQL/MariaDB/PostgreSQL 真库、同版本 Forge/Fabric 互连验证未在本轮重跑；NeoForge 21.1 raw 客户端无 `unilogin:auth` Challenge 的协商限制仍在（command 场景 25/26 即该预期项）；`chat`/`interval=0` 的 raw 场景未在最终 jar 重跑（源码与 task-49 相同、仅默认 isolation 值变 void；相关单测保持）。


## 10. task-100 有状态元数据安全验证/补齐（locked → auth → logout 主动清除 → locked 更新 0 包 → C 加入不可见 → login 恢复 → 反复）

> 基线：task-86 HEAD `dafec56`（jar `0024925F…`，111 tests）。本轮补齐 `hideOtherInfoOnRelock` 的 per-score reset 与 19 display slot 置空、viewer-only CommandBossBar remove；
> 新增 `RelockMetadataWiringTest` 2 项 → **113 tests**；新增 raw 有状态探针 `meta-1211-neoforge.js`（31 项）。
> 最终 clean build：`gradlew.bat clean build` → BUILD SUCCESSFUL（`t100-clean-build.log`）。
> **最终 jar：23,854,910 B，4,909 entries，SHA-256 `E8FF0AD4F2D92C5BE9762DFE9C136F314006850A845F7961F015181A66FF895B`，class major 65。**
> 验证服：官方 NeoForge 21.1.268 专用服（`server/neoforge`，25801/RCON 25802，离线，默认 `isolationMode=void`）。

### 10.1 代码补齐（对照 1.21.1-Fabric task-97 / 1.20.1-NeoForge task-94）

- 原 `hideOtherInfoOnRelock` 只做 `PlayerInfoRemove(others)`、Team remove、Objective remove、全量 BossBar remove。本轮补齐：
  * **每分 reset**：`ServerScoreboard.listPlayerScores(obj)` → 对每个 `PlayerScoreEntry` 发 `ClientboundResetScorePacket(entry.owner(), obj.getName())`，再发 `ClientboundSetObjectivePacket(obj, 1)`；
  * **19 个 display slot 置空**：`DisplaySlot.values()`（LIST + SIDEBAR + BELOW_NAME + 16 个 team 色 = **19**）→ `ClientboundSetDisplayObjectivePacket(slot, null)`；
  * **viewer-only CommandBossBar remove**：仅 `CustomBossEvent#getPlayers()`（1.21.1 返回 `Collection<ServerPlayer>`，按 UUID 命中本玩家）才发 `createRemovePacket(bar.getId())`，不再对无关 bar 发 remove；服务端 viewer 集合不变；
  * Team remove、`PlayerInfoRemove(others)`、bypass 窗口（`isolationListSyncBypass=true` 让主动 clear 包通过，而 locked 期间新元数据仍被过滤）保持。
- 认证 resync 路径已完整（`resyncVisibilityAfterAuth`）：`ClientboundPlayerInfoUpdatePacket(EnumSet.allOf(Action), getPlayers())`、每个 objective 的 `getStartTrackingPackets`（objective+display+score）、每个 team 的 `createAddOrModifyPacket(team, true)`（含成员）、每个 viewer 的 `ClientboundBossEventPacket.createAddPacket(bar)`。
- `RelockMetadataWiringTest`（2）：字节码级检查 clear/resync 调用与策略表覆盖（`ClientboundResetScorePacket`/`ClientboundSetDisplayObjectivePacket`/`ClientboundBossEventPacket`/`createRemovePacket`/`listPlayerScores`/`DisplaySlot`/`getStartTrackingPackets`/`createAddPacket`/`getUUID` 等），防止将来误删。
- **113/113 passed（13 类）**：新增 `RelockMetadataWiringTest` 2；其余 111 全部保持通过（`build/test-results/test/TEST-*.xml`）。

### 10.2 新 raw 有状态探针 `meta-1211-neoforge.js`（最终 jar：**31/31 PASS**）

探针维护从真实 S2C 包解码的**客户端侧元数据模型**（teams / objectives / scores / 19 display slots / boss bars / player list），用 RCON 改服务端状态；不是简单计数。
证据：`results/meta-2026-12-24T21-45-28-904Z.json`、`client-logs/meta-2026-12-24T21-45-28-904Z.log`、`client-logs/t100-final-meta-console.log`
（同源码首轮 `results/meta-2026-12-24T21-38-24-559Z.json` 亦 31/31）。

场景与实测结果：

1. **locked 初始**（默认 void，含 `placeNewPlayer` 早 gate）：A 未收到任何 Team/Scoreboard/BossBar 包（仅 self `player_info`）；模型空；玩家列表仅 A。
2. **locked 时服务端建元数据**：team（B 加入、red=12）、objective、sidebar display、B 分=7、viewer CommandBossBar（`players @a`，title "Audit Bar"、red=2、progress 0.4）及非 viewer bar（仅 B）→ A 仍 0 包、模型空。
3. **C 在 A locked 时加入并 `/register`**：A 收到 0 meta 包、0 foreign `player_info`/`player_remove`、0 join/leave 聊天，模型仍只有 A；C 自己 locked 初始视图 0 meta / 仅自己；C auth 后自己的 resync 正常（team/obj/display/score/player list A,B,C），A 仍 0 包。
4. **A `/register`（auth1）**：收到 `player_info`、teams add（mode 0，formatting 12，成员 B）、objective add、display[1]=OBJ、score B=7、boss_bar add（viewer bar：title "Audit Bar"、red=2、health 0.4）；**非 viewer bar 未下发**；玩家列表 A,B,C。
5. **A `/logout`（clear1）**：收到 Team remove（mode 1，含服务端既有 team）、**每已知 score 的 `reset_score`**（含 B/OBJ）、Objective remove（action 1）、**19 个 display 槽全部置空（positions 0..18，name=''，count=19）**、**仅 viewer bar UUID 的 BossBar remove（非 viewer bar 无 remove）**、`player_remove` 仅 B、C（2 个 UUID，不含自己）；随后**客户端模型完全为空**（teams/objectives/scores/bars 空、19 display 皆 null、玩家列表仅 A）。
6. **服务端状态未被清除**（RCON 实测）：`bossbar get <bar> players` → "has 2 player(s) currently online: A, B"（A 仍 viewer）；other bar → B only；`bossbar list` 两 bar 均在；`scoreboard players get B OBJ` = 7；`team list` 团队仍在。
7. **locked 更新 0 包**：B/C 改分（B=9、C=3）、team 改蓝、team 加 C、objective 改 displayname "Changed Objective"、bossbar 改蓝 + value 10 → A **0 新 meta 包**、模型仍空。
8. **A `/login`（restore2）**：恢复为**更新后**状态：team formatting 9（blue，≠12）、成员 B+C；objective displayText "Changed Objective"；display[1]=OBJ；score B=9/C=3；viewer bossbar color 1（blue，≠2）、health 0.1；非 viewer bar 仍无；玩家列表 A,B,C。
9. **第二次 `/logout` → 同样全清（19 display clear + 全部 clear 包 + 模型空）→ 第二次 `/login` → 再次恢复更新后的全量状态**。
10. **第三次 `/logout` → 再清 → ~4s 反复改分/改色/改 bossbar：0 新 meta 包、模型保持空**。

### 10.3 回归（同源码构建；最终 jar 复跑 meta/sec）

| 场景 | 结果 | 证据 |
| --- | --- | --- |
| meta 有状态（最终 jar） | **31/31 PASS** | `results/meta-2026-12-24T21-45-28-904Z.json`、`client-logs/t100-final-meta-console.log` |
| security 17（最终 jar） | **17/17 PASS** | `results/sec-2026-12-24T21-46-11-750Z.json`、`client-logs/t100-final-sec-console.log` |
| title / locale | **18/18 / 8/8 PASS** | `results/ux-title-2026-12-24T21-41-12-373Z.json`、`results/ux-locale-2026-12-24T21-41-32-502Z.json` |
| void / recover | **11/11 / 4/4 PASS** | `results/ux-void-2026-12-24T21-41-42-027Z.json`、`results/ux-recover-2026-12-24T21-41-54-941Z.json` |
| lockdown（显式；config 切 lockdown 重启后测，随后恢复 void） | **5/5 PASS** | `results/ux-lockdown-2026-12-24T21-43-52-854Z.json`、`server-logs/t100-lockdown.log` |
| command main | **25/26**（唯一 fail = 预期 Neoforge 协商：raw 收不到 `unilogin:auth` Challenge） | `results/command-t100-main-2026-12-24T21-39-54-453Z.json` |
| command fail3 | **7/8**（唯一 fail = 预期：raw 收不到自定义 KICK(25) 帧；"3 次错密后断开" 检查 PASS，disconnect reason = "Too many failed password attempts. Connection closed."；前 3 次 wrong 响应 PASS） | `results/command-t100-fail3-2026-12-24T21-40-23-341Z.json` |
| full（raw `unilogin:auth` 全协议） | **raw NeoForge 21.1 不可用**：watchdog timeout / 0 checks（无 Challenge；client 发 `neoforge:register` 后 server 出现 `ServerboundSelectKnownPacks` 配置期错误，见 §6.1 已知协商限制，非本轮回归；custom-payload 全协议在 NeoForge raw 仍 **UNVERIFIED**） | `results/t100-2026-12-24T21-42-07-818Z.json`、`client-logs/t100-full.log` |
| server 启动（最终 jar） | Done；`isolationMode=void effective`；`handler table verification: ok`；`command aliases synced`；无 Mixin apply 失败 | `server-logs/t100-final-e2e.log` |

### 10.4 未验证项与限制（task-100）

1. **真实 1.21.1 客户端仍 UNVERIFIED**：本地移动冻结（`KeyboardInputMixin` TAIL / `LocalPlayerMixin`）、GUI 视觉、display 槽/Team/BossBar 在真实客户端的呈现等仅协议/单测/`runClient` 主菜单；本轮无真实客户端进服/持键/截图（沿用 §9.5）。
2. **有状态探针是协议层客户端模型**（解码 S2C 后按原版语义更新），不是原版 `ClientPacketListener` 实例；真实客户端在 `ClientboundRespawnPacket`（维度切换）时是否另外 reset scoreboard/team/bossbar 未实机观测（即使原版另有清理，本实现也显式发全部 clear 包）。
3. **Tab header**：`ClientboundTabListPacket` 在 locked-info 过滤中被丢弃（锁定期新 header 不下发），但 `/logout` 不主动发送空 header 清除——若认证期已设置 header，重锁后客户端可能保留旧 header 直到下次 header 更新；任务允许“可过滤但不必强清”，记录为限制（未 raw 断言 retained header）。
4. **逐包 C2S deny**、server-only Mixin 仅专用服、stale void 强杀、TrueUUID/真库/跨加载器本轮未重跑（沿用 §9.5）。
5. `command main` / `fail3` 的 custom-payload 期望项在 raw NeoForge 上无法通过（协商限制）；本轮确认 server 侧 3 次错密断开行为正确、仅自定义 KICK 帧不可达（chat 路径回归 25/26、7/8）。

---

## 11. 2026-12-26 task-182：MoveGuard Netty 线程 + 未变 PosRot 双重加固（当前最终状态）

> **当前最终状态（以 §11 为准）**：clean build **121 tests / 14 suites / 0 failures**；最终 jar **23,857,070 B**，
> SHA-256 `4958d70daad1461fc54821752ffab9607ad5359ffb620d259ad7a39abaa13794`。§10 为 12-24 task-100 记录，保留历史。

### 11.1 背景（P0 同源 sweep；本分支含 task-178 同源第二缺陷）

1.20.6-NeoForge task-167 真客户端根因：`guardMovePlayer` 的 `@Inject(HEAD)` 在 **Netty 线程**（vanilla
`PacketUtils.ensureRunningOnSameThread` 之前）执行；`/logout`→void 时在途旧位置 MOVE 触发 `onLockedMove`→
`connection.teleport`，与服务线程 relock teleport 并发 `++awaitingTeleport`（lost update）→ 两个同 id
`ClientboundPlayerPositionPacket` → 客户端两次 `accept_teleportation` → 第二个命中 vanilla
`handleAcceptTeleportPacket`（`id==awaitingTeleport && awaitingPositionFromClient==null`）→
`Invalid move player packet received` 被踢。1.21.11-NeoForge task-178 真客户端另发现同源第二缺陷：
`onLockedMovePacket` 对**未变位置**的 PosRot 也 cancel+teleport → teleport↔PosRot 紧密循环（18,832 move/60s）
重置 yaw/pitch → 真鼠标 look 恒 0。本分支两者都是同源代码，一并修复。

### 11.2 修复

- 新增纯策略 `core/isolation/MoveGuardPolicy`：`decide(locked, onServerThread)` → PASS / DEFER_TO_SERVER_THREAD /
  HANDLE_NOW；`shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`。`MoveGuardPolicyTest` **8 项**（线程矩阵 4 +
  未变 PosRot / look-only / 移动 / 锚点 eps 边界 4，并直接断言 `IsolationPolicy.movedBeyond` 的 eps 语义）。
- `mixin/server/ServerGamePacketListenerImplMixin.unilogin$lockedMove`：先 `if (auth == null || !auth.isServerThread()) return;` —
  Netty 线程不调用 `onLockedMovePacket`（不 cancel、不 rotate、不 teleport），返回让 vanilla `ensureRunningOnSameThread`
  重调度到服务线程后再执行。
- `AuthManager.onLockedMovePacket`：`packet.hasPosition()` 时先算 `packet.getX/getY/getZ(player...)` 与
  `IsolationPolicy.voidSpot(s.uuid)` 的 `movedBeyond(..., VOID_MOVE_EPSILON)`；**只有 movedBeyond 才 cancel + teleport + 清速度**；
  未变 PosRot / look-only `return false` → 交 vanilla 应用 rotation（task-178 修复；原实现无条件 teleport 导致
  teleport↔PosRot 反馈循环）。rotation 更新仍然保留。
- 其它 HEAD 注入线程审计：`handlePlayerAction` / `handleUseItemOn` / `handleContainerClick` / `handleSetCreativeModeSlot`
  这 4 个调用 `LockedPacketFilter.resyncBlock/resyncInventory`（读世界/发 resync）的 handler 加 `unilogin$onServerThread()`
  defer（Netty 线程 return 让 vanilla 重调度；服务线程再 cancel+resync）；纯 cancel 的 deny 列表（35 个 handler）保持
  Netty 线程取消（仅 `ci.cancel()`，无线程状态）；`handleClientInformation` TAIL、`onDisconnect`、构造器均在服务线程。
- 未改 wire/协议/Schema，无新增配置键。

### 11.3 验证

- `gradlew.bat build` → BUILD SUCCESSFUL；**121 tests / 14 suites / 0 fail**（原 113 + 8）。
- ⚠️ **raw 回归本轮被既有环境问题阻塞（非 task-182 引入）**：`ux-probe-1211.js` title/void、`command-e2e-1211.js`
  main/fail3、`meta-1211-neoforge.js` 均在登录/配置阶段超时；服务端
  `java.lang.IllegalStateException: Task synchronize_registries has not finished yet`
  （`ServerConfigurationPacketListenerImpl.startNextTask:203 ← runConfiguration:99 ← handlePong:134`，在 play 之前、
  vanilla/NeoForge 配置任务调度器内，无 UniLogin 栈帧）。**用改动前基线 jar**
  （`impl-1211-neoforge\wip\UniLogin-1.0.0-1.21.1-NeoForge.jar`，23,802,912 B，12-24 03:40）**复现同样失败** →
  环境性/既有（疑 scratch 共享 node_modules/minecraft-protocol 的 1.21.1 配置阶段行为自 12-24 漂移），**非本改动**；
  本轮不虚报 raw PASS（12-24 的 raw 记录保留为历史）。证据 `docs/evidence/task182-1211-*`。
- 因此本分支 task-182 实测证据 = clean build 121 tests / 静态线程审计 / MoveGuardPolicyTest 8 项（含 movedBeyond eps 与
  look-only 语义）。**真 NeoForge 1.21.1 客户端 `/logout` + 真鼠标 look：UNVERIFIED**（1.21.11 真客户端 task-178 结果仅作同源对照）。

---

## 12. 2026-12-26 task-226：干净环境补跑 raw（解除 §11.3 的 raw 环境阻塞；当前最终状态）

> 最终状态不变：HEAD `e684b5b`、121 tests / 14 suites、jar `4958d70d…`（23,857,070 B）。**产品代码未改**（本轮仅补验证 + docs/evidence）。

### 12.1 task-182 raw 阻塞的根因（已定位，非产品、非 server kit）
- scratch 共享 `node_modules\minecraft-protocol` 被本地补丁污染：`impl-1211-fabric\client\node_modules\minecraft-protocol\src\client\play.js:73-79`
  与 `cross-e2e\client\node_modules\…` 都含 `client.on('ping', …) { write('pong') }`（注释 "UniLogin 1.20.2 E2E harness"）→ **自动 pong**。
- 1.21.1 探针（ux-probe/command-e2e/meta/unilogin-e2e）又**手动写 pong** → 每个 config ping 发 2 个 pong；服务端 `handlePong` 无重复防护 →
  第二个 pong 再走 `runConfiguration()` → `startNextTask()` → **`IllegalStateException: Task synchronize_registries has not finished yet`**
  （`ServerConfigurationPacketListenerImpl.java:203 ← runConfiguration:99 ← handlePong:134`，play 之前、无 UniLogin 栈帧）。
- `meta-1211-neoforge.js` 用 `createRequire('…/cross-e2e/client/package.json')` → 即使 NODE_PATH 指向干净库仍加载补丁库 → 仍 double pong。

### 12.2 干净环境（`scratch\t226-clean-neoforge\`）
全新 `npm install`（**minecraft-protocol 1.68.0 / minecraft-data 3.120.0，无补丁**）；新 server kit（NeoForge 21.1.268 libraries、无 world/config/logs、
fresh 默认 **void / title / 10s / 60s**）、JDK21、端口 **25994/25995**、EULA、online-mode=false、RCON；meta 用 clean-lib 副本
（仅 require 路径改到 `t226-clean-neoforge\client`）。脚本 `t226-clean-neoforge\run-t226.ps1` / `t226-rest.ps1`。

### 12.3 干净环境结果（final jar `4958d70d…`）
`ux-probe-1211 --scenario title` **18/18 PASS**、`--scenario void` **11/11 PASS**、`--scenario chat` 4 项 3 PASS / 1 时序
（`count=1` reminder（11.5s 窗口内只到 ~10s 的第 1 条；需更长 wait）、无 title 等其余 3 项 PASS）；`command main` **25/26（预期）**、
`command fail3` **7/8（预期）**（唯一 fail 均为已知 raw 协商限制：无 Challenge / 无 KICK 帧）；`meta-1211-neoforge` **31/31 PASS**。
→ **§11.3 的 `synchronize_registries` 阻塞在干净环境已解除**。
`unilogin-e2e-1211 --scenario full` 仍 watchdog timeout（`C2S neoforge:register` 后无 Challenge）—— 与历史记录一致的 1.21.1 协商限制，未变。
证据：`docs/evidence/task226-1211-*.json`、`task226-1211-summary.txt`、`task226-1211-cleanenv-root-cause.txt`、
`task226-cleanenv-report.md`；完整报告 `scratch\REPORT-neoforge-raw-cleanenv.md`。真 1.21.1 客户端仍 UNVERIFIED。


---

## 13. task-236：join-time 预置 metadata 泄漏 + auth resync 前 pre-clear（2026-12-26）

- 缺陷来源：task-222 RISK-B 静态（`AuthManager.resyncVisibilityAfterAuth` 直接 create、无 pre-clear）+ task-227 26.4.1-NeoForge 真客户端实证同类（join 前 RCON 预置 team/objective/sidebar/bossbar → locked 可见 `sidebar=kills objectives=1` 泄漏；chat `/register` 后 5~9 ticks 踢出 `Connection Lost`：`Requested creation of existing team 'red'` → `Failed to handle packet ClientboundSetObjectivePacket…` → `IllegalArgumentException: An objective with the name 'kills' already exists!` → `Network Protocol Error`）。
- 修复（`src/main/java/io/github/codfish789/unilogin/core/AuthManager.java`，+109 行，不触其他文件）：
  1. 新增 `clearClientMetadataBeforeAuthRestore(ServerPlayer p)`：metadata-only pre-clear。team `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；每 objective `listPlayerScores(obj)` → `ClientboundResetScorePacket(owner, obj.getName())` + `ClientboundSetObjectivePacket(obj, 1)`；全部 `DisplaySlot.values()` → `ClientboundSetDisplayObjectivePacket(slot, null)`；viewer bossbar `ClientboundBossEventPacket.createRemovePacket(bar.getId())`。`isVoidIsolationEnabled()` 门控；逐项/分块 try-catch best-effort。**不发 `ClientboundPlayerInfoRemovePacket`/`PlayerInfoUpdatePacket`，不动 Tab header/footer、不调 beginMetadataSync、不修改服务端 scoreboard/team/bossbar 状态与 viewer 集合**。
  2. `resyncVisibilityAfterAuth`：在 bypass 置位、`srv` 非空后、任何 resync 包（player list / `getStartTrackingPackets` / team `createAddOrModifyPacket(team,true)` / bossbar `createAddPacket`）之前调用 `clearClientMetadataBeforeAuthRestore(p)` → 幂等重发；原恢复逻辑不变。
  3. `handleJoin`：`sessions.put(uuid, s)`（`State.UNAUTHENTICATED`）之后、`submitAuth` 之前，在 `s.isolationListSyncBypass=true`（try/finally 恢复）下调用同一 helper → 清除 `PlayerEvent.PlayerLoggedInEvent` 早于 session 建立已下发到客户端的 join-time 预置 metadata（locked 不可见）。EXEMPT 路径不变；`/logout` 的 `hideOtherInfoOnRelock`（含 PlayerInfoRemove(others)）不变。
- 测试：新增 `src/test/java/io/github/codfish789/unilogin/MetadataPreclearOrderTest.java` 4 tests：`preclearRunsBeforeEveryResyncCreate`（源码序 preclear 在 list/startTracking/team/bossbar create 之前）、`preclearHelperIsMetadataOnly`（必需清包 + 禁止 PlayerInfoRemove/Update、beginMetadataSync、server 状态修改；helper 编译类存在）、`joinTimeClearRunsAfterSessionRegistrationAndBeforeAuthWork`（sessions.put 后、submitAuth 前、bypass 中、不 Send PlayerInfoRemove）、`relockClearAndJoinRegistrationStayUnchanged`（relock 清不变、exempt/locked join 路径分离）。`gradlew test --offline` → **125 tests / 0 failed**（121+4）。
- 构建：`gradlew clean build --offline` → `build/libs/UniLogin-1.0.0-1.21.1-NeoForge.jar` **23,857,978 B**，SHA-256 `E4C04CD2D96226B347C1F60523492ABF89F86DDFC3669ED478AA25A96E634FCB`（test 125；本轮 `test` 结果由刚执行的同源码 `test` 任务缓存复用）。
- 未验证（本轮 time-box）：**未重跑 raw（ux-title18/void11/meta31/command/fail3 等）与真客户端**；task-227 的 metapre/meta 真客户端实证是 26.4.1-NeoForge（同源缺陷/同源修复思路），本分支修复后 metapre/meta 真客户端与 raw 回归 **UNVERIFIED**，待后续 harness/raw 复测。同源已修：26.4.1-NeoForge（192a959 / task-231，真客户端 metapre+meta PASS）、26.4.1-Forge（192a959）；1.21.11-NeoForge 本次同改动。


---

## 14. task-246：task-236 运行期复测（1.21.1-NeoForge raw，2026-12-26）

- 被测：HEAD `4ef51c748027e9203566bb1f16134540891c8e78` / jar `E4C04CD2D96226B347C1F60523492ABF89F86DDFC3669ED478AA25A96E634FCB`；**clean-env raw**：`NODE_PATH=t226-clean-neoforge\client\node_modules`（无补丁 minecraft-protocol **1.68.0**，play.js `15CDDF37…`；区别于被 patch 的 cross-e2e `E9EDD95C…`），1.21.1-NeoForge 专服 25994 / RCON 25995（`t226-rcon-1211`，`t226-clean-neoforge\1211-server`，新 jar 已替换、fresh world/config 默认值）。
- 证据：`runtime-2641\evidence\task-246\1211\raw\`（结果 JSON）、`…\raw-log\`（probe 日志）、`runtime-2641\raw-1211-*.log`（stdout）。

| raw 套件 | 结果 | 备注 |
| --- | --- | --- |
| `ux-probe-1211 --scenario title` | **首跑 17/18 → 重跑 18/18 PASS** | 首跑唯一 FAIL `actionbar refresh ~1000ms apart` 样本 606,1007,1007,1042,1005,1050（首拍 606ms 计时抖动）；同配置重跑 18/18 |
| `ux-probe-1211 --scenario void` | **11/11 PASS** | — |
| `command-e2e-1211 --scenario main` | **25/26**（1 FAIL 与 task-226 基线相同） | FAIL = `no-client: S2C Challenge(0x01) was sent on unilogin:auth but client never answered`（no-client raw 无法应答 Challenge，历史预期/已知限制） |
| `command-e2e-1211 --scenario fail3` | **7/8**（1 FAIL 与 task-226 基线相同） | 同 no-client Challenge 已知限制（task-226 记录 8/1） |
| `meta-1211-neoforge.js`（原脚本，createRequire 指向 cross-e2e 被 patch 的 mc-protocol） | **exit=2 / login timeout**（同 task-226） | double-pong 环境问题；非本修复 |
| `meta-1211-neoforge.js` 的 **clean 副本**（仅把 createRequire 指到 `t226-clean-neoforge\client\package.json`；`runtime-2641\meta-1211-neoforge-clean.js`） | **28 PASS / 3 FAIL** | 3 FAIL 均为 `locked … ZERO … meta packets` 断言：修复后 join 时会对 locked 玩家发 metadata **clear** 包（team remove / reset_score / objective remove / 19 display null / bossbar remove），客户端模型保持 EMPTY、无信息泄漏；旧 task-100 raw probe 以“locked 期间 0 个 meta 包”为断言 → 需按新行为更新（接受 clear-only 包 + 断言 model empty）。**非泄漏/非回归**，见下。 |

- `meta` clean 副本的 28 项 PASS 覆盖：`/register` 后 resync 恢复（team/objective/sidebar/score/bossbar/player list）、`/logout` active clear（team remove、19 display clears、reset、bossbar remove、model EMPTY）、locked 更新零泄漏（A locked 时 B/C 改分/颜色/objective 名/bossbar → 0 新包）、login2/3 更新值恢复、logout2/3 再清、第三轮 locked spam 0 新包。
- **判定**：task-236 修复在 1.21.1 raw 上行为正确（模型 empty、恢复/清正常）；唯一不一致是旧 probe 的“zero meta packets”断言（现按设计改为发送 clear 包）。**建议 follow-up**：更新 `meta-1211-neoforge.js` 断言（允许 clear-only，禁止非 clear 的 create/add/set），或按需把 join-time clear 仅在服务器端存在待清 metadata 时才发（可进一步减少无害 clear 包）。真客户端 1.21.1 **UNVERIFIED**（无 harness，未跑）。
- 另：1.21.1-NeoForge 真客户端未跑；1.21.11 raw 未跑。

## 15. task-251 ②：1.21.1-NeoForge raw meta probe 旧断言更新（clear-only locked join）→ 31/31（2026-12-26）

### task-251 ② 1.21.1-NeoForge raw meta probe 旧断言更新（clear-only locked join）→ 31/31 PASS
- **背景**：task-236 的 join-time metadata pre-clear 使 locked join 会发 metadata **clear** 包（team remove mode 1 / reset_score / objective action 1 / 19 display null / bossbar remove），client 模型仍 EMPTY/无泄漏。task-246 clean-env raw 为 meta 28/3：3 FAIL 全是旧 task-100 probe 的「locked 期间 0 meta 包」断言（`locked initial A: ZERO ...`、`locked A after server adds ...: still ZERO`、`C locked initial view: ZERO ...`）。
- **更新 scratch probe**（`D:\Project\UniLogin-scratch\runtime-2641\meta-1211-neoforge-clean.js`，不进产品代码）：
  - 新增 `isClearOnlyMetaEvent(e)`：仅允许 `teams mode===1`、`scoreboard_objective action===1`、`scoreboard_display_objective` name 为空/null、`reset_score`、`boss_bar action===1`；任何 create/update/add 包仍判泄漏。
  - `locked initial A` / `C locked initial view`：由“零 meta 包”改为“**仅 metadata CLEAR 包**（clear-only）+ 玩家列表仅自己 + `metaEmpty`”；detail 输出 `nonClear` 列表供审计。
  - `afterSetupEv`：在 setup 命令前取 `tSetup = Date.now()`（join clear 已 settle 之后）作为 baseline，断言新增 meta 包为 0（原实现从 `tAJoin` 起算把初始 clear 包也计入）。
  - 其余“locked 更新 0 新 meta 包”断言与时序不变。
- **重跑**（clean-env 1.21.1-NeoForge 服务端 `t226-clean-neoforge\1211-server`，25994/25995，jar `E4C04CD2…` 23,857,978 B，全新 world/config，`META_PORT=25994 META_RCON_PORT=25995 META_RCON_PASS=t226-rcon-1211`）：**meta 31/31 PASS，0 FAIL**（`SCENARIO_RESULT meta checksPass=31 checksFail=0 failures=[]`；日志 `impl-1211-neoforge\results-251\meta-251.log`，client logs `client-logs-251\`）。
- **结论**：1.21.1-NeoForge 产品代码无需改动（行为正确：locked join clear-only + model EMPTY；恢复/清/更新/spam 均 PASS）。1.21.1 真客户端仍 UNVERIFIED（无 harness）；1.21.11 raw 未跑。1.21.1-NeoForge jar/HEAD 未变（`E4C04CD2…` / `df9aeca`→本 docs commit）。

## 16. follow-up F：1.21.1-NeoForge `issueChallenge` suppressNextGuide 的 `graceDelivered` guard（同 1.20.4/1.20.6 task-167 follow-up；2026-12-26）

- **缺陷**：`issueChallenge` 的 `if (s.suppressNextGuide)` 分支原无条件 `s.graceDelivered = true;`；`tickReminders` 的 `chatActive = s.graceDelivered || s.mode == MODE_CHAT` → 兼容客户端 CHAT→`/login gui`（mode=GUI + clearTitle）后陈旧 `graceDelivered=true` 使 `chatActive` 恒真 → 重发持久 title/subtitle/actionbar（`nv_login_gui_clears_hud` 类 FAIL；1.20.4/1.20.6 已修，1.21.1 漏移植）。
- **修复**（AuthManager `issueChallenge`）：保留 `s.graceStartTick = -1;`；仅 **`if (!s.clientCompatible) { s.graceDelivered = true; }`**；兼容客户端不置位（CHAT 提醒由 `mode == MODE_CHAT` 驱动；GUI 后 `chatActive=false` → 不重发）；`else` 正常 grace 路径与 nohello 保持。其它 `graceDelivered=true` 站点已本就有 guard。
- **测试**：新增 `LoginGuiGraceDeliveryTest` **4**（同 1.21.11 断言矩阵，`chatActive = s.graceDelivered || s.mode == Protocol.MODE_CHAT` 分支 pin）；tests 125→**129**。
- **验证**：`--offline test` **129/129 PASS**；clean build。**clean-env raw（新 jar + 新 world/config，`t226-clean-neoforge\1211-server` 25994/25995）**：**meta 31/31 PASS**（`results-followupF\meta-251f.log`）、**ux-title 18/18 PASS**（`ux-title.log`）、**ux-void 11/11 PASS**（`ux-void.log`）。**1.21.1 真客户端无 harness → UNVERIFIED**；1.21.11 raw 未跑。
- 新 jar：**`UniLogin-1.0.0-1.21.1-NeoForge.jar`，23,857,981 B，SHA-256 `83C219C781B991A28A1E3BBCA7E4778AA22CB76689965532762B0524FCD99A10`**。

## 17. follow-up H：1.21.1-NeoForge 移植 stale-teleport look guard（同 1.17.1 follow-up G；2026-12-26）

- **缺陷（同源）**：`AuthManager.onLockedMovePacket` 在 `movedBeyond` 判定前无条件 `player.setYRot(packet yaw)/setXRot` 并以包 yaw 传送（sec-auditor grep 1.21.1 L3537；同 1.17.1 G / 1.21.11 H）。跨维度 relock 后客户端短暂发出的 stale respawn PosRot（void spawn (8.5,65,8.5)、yaw=-180、hasRot=true）会被当 moved 并采用其 yaw → 锁定期 look 0→-180。
- **修复**：`MoveGuardPolicy` 新增 `STALE_TELEPORT_DISTANCE = 64.0` + `shouldAdoptPacketLook(movedDistanceFromAnchor)`；`onLockedMovePacket` 先 `movedBeyond` → `shouldCancelAndSnap(true,moved)` → 计算 `movedDistance` → `shouldAdoptPacketLook` → 仅 near-anchor+hasRotation+finite 才 `setYRot/setXRot`；stale 时 `yaw=player.getYRot(); pitch=player.getXRot()`；仅 `hasPosition && shouldCancelAndSnap(true, moved)` 才 `connection.teleport(spot..., yaw, pitch)` + cancel。task-182 线程门控（mixin `auth.isServerThread()` 先于 `onLockedMovePacket`）与 only-moved snap 保留；未变 PosRot/look-only 仍放行 vanilla。新增 `RelockStaleLookPolicyTest` **4**（near/far/NaN 矩阵 + movedBeyond→movedDistance→shouldAdoptPacketLook→gated setYRot→teleport 源码序 pin + `shouldCancelAndSnap` 保留 + mixin `!auth.isServerThread()` gate pin）。tests 129→**133**。
- **验证**：`--offline clean build` **BUILD SUCCESSFUL，133/133 tests**。**clean-env raw（新 jar + 新 world/config，25994/25995）**：**meta 31/31 PASS**、**ux-title 18/18 PASS**、**ux-void 11/11 PASS**（`results-followupH\`）；**1.21.1 真客户端无 harness → UNVERIFIED**；1.21.11 raw 未跑。
- 新 jar：**`UniLogin-1.0.0-1.21.1-NeoForge.jar`，23,858,291 B，SHA-256 `A00FC560EDB8DE1F21A0D051503BD32C1FB9429856A668466AB1D7BFFB7AB49D`**。
