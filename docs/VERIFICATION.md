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
