# UniLogin 1.20.4-NeoForge 验证记录（VERIFICATION）

> **2026-12-25 最新（retrofit，当前最终状态）见 §12**：默认 `isolationMode=void` + hard freeze、actionbar + 命令副标题、
> 42 项 C2S deny-by-default、pre-void 出站闸门、锁定态其他玩家信息过滤与认证/登出 resync、167 键、110 项单测、
> 最终 jar `71bff7fc…`（23,865,342 B）、16 套件 236/236 E2E。**§1–§11 为 retrofit 之前的基线记录**（旧默认 lockdown /
> 副标题倒计时 / 166 键 / 105 测试 / 145 项旧 E2E 数字）；凡与 §12 冲突处均以 §12 为准（旧证据文件已替换/删除）。
> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过的项在 §8 如实列出，不把构建成功、raw 协议客户端或 1.20.1/1.21.1 的结果当作 1.20.4 真实客户端的证明。
> 分支：`1.20.4-NeoForge`（orphan，独立历史；不与其他分支 merge/rebase）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 文件级副本，SHA-256 与 main 逐一比对一致；增补 `main` 的 `docs/UX_STANDARD.md`）
> 作者/提交者：`Codfish789 <codfish@codfish.top>`
> 验证时间：2026-12-24 11:07 – 2026-12-25 00:48 CST（Asia/Shanghai）
> 产物：`build/libs/UniLogin-1.0.0-1.20.4-NeoForge.jar`，**23,840,148 字节**，SHA-256 `b431bbaea34e028bfd0437099ac7cfd26e2614e33ad6584361c8493cdab5c633`（本轮最终构建；`clean build` 产物不入库）
> 来源提交：`9d20abe`（源码移植基线）+ 本轮修复/加固提交（`git log` 顶部：harness 暴露的 Challenge 补发、统一 UX 颜色/标题清除时序、服务端 Tab/防顶号 Mixin、离线可复现 log4j 固定、文档/证据）；本文件随源码一起提交。

---

## 1. 结论摘要

| 项 | 结果 | 证据 |
| --- | --- | --- |
| 工具链探针（NeoForge 20.4.253 + ModDevGradle 2.0.151 + Gradle 8.14.9 + JDK 17） | **PASS**（真实下载/重编译/编译） | `D:\Project\UniLogin-scratch\impl-1204-neoforge\probe-build1.log`（BUILD SUCCESSFUL 3m37s）；探针 `probe\` |
| `./gradlew clean build`（离线可复现） | **BUILD SUCCESSFUL**（26s，7 tasks executed，测试真实执行） | `D:\Project\UniLogin-scratch\impl-1204-neoforge\build7.log` |
| 自动化测试 | **105 / 11 suites / 0 failures / 0 errors / 0 skipped** | `build/test-results/test/TEST-*.xml`；`docs/evidence/static-checks.txt` |
| 产物 / 字节码 | 唯一 `UniLogin-1.0.0-1.20.4-NeoForge.jar` 23,840,148 B；`major 61`；不 shade MC/NeoForge/Mixin | `docs/evidence/static-checks.txt`；§3 |
| 真实 NeoForge 20.4.253 Dedicated Server 启动 | **PASS**（`Done (5.517s)!`，SQLite ready schema 1，RCON；无 ClassNotFound/Mixin 异常） | `docs/evidence/server-startup.txt`；scratch `server\logs\` |
| raw 协议/命令/UX/隔离/防顶号 E2E | **145 / 145 checks PASS**（9 场景；真实服务端、port 25924） | `docs/evidence/*.json`；§6 |
| 10 语种 i18n | 10 × 166 键，键集合 0 差异；lang 目录 10 × 85 键 | `docs/evidence/static-checks.txt` |
| 文档/契约/许可证副本 | `docs/contracts/*`、`UX_STANDARD.md`、`FIRST_BATCH.md`、`LICENSE` 与 main 逐文件一致 | §3.3 |
| 真实 Minecraft 1.20.4 NeoForge 客户端（GUI 渲染/本地 ghost/title 画面/真实协商） | **UNVERIFIED**（未执行；见 §8.1） | — |
| 跨加载器（Fabric/Forge 1.20.4 客户端 ↔ NeoForge 服务端）实机互连 | **UNVERIFIED**（协商格式差异见 §6.1；只验证了同线缆 raw 字节与同 harness 结果） | — |
| 外部 MySQL/MariaDB/PostgreSQL、TrueUUID/正版、非回环 IP 功能 | **UNVERIFIED**（单测/代码路径/打包；见 §8） | — |

**raw E2E 合计**：23 + 26 + 24 + 13 + 3 + 8 + 4 + 22 + 22 = **145 项 PASS / 0 FAIL**。

---

## 2. 构建环境与工具链（真实使用）

| 项 | 值 |
| --- | --- |
| OS | Windows（`D:\Project\UniLogin-worktrees\1.20.4-NeoForge`） |
| 构建/运行 JVM | `C:\Program Files\Java\jdk-17.0.20.1`（JDK 17.0.20.1；`JAVA_HOME` 指向它） |
| Gradle | Wrapper `gradle-8.14.9-bin.zip`（`gradle/wrapper/` 入库） |
| 构建插件 | `net.neoforged.moddev` **2.0.151**（ModDevGradle；消费 NeoForge 发布的 `neoforge-20.4.253-moddev-config.json`） |
| Minecraft / NeoForge | MC **1.20.4** · NeoForge **20.4.253** · NeoForm `1.20.4-20240627.114801` · FML `2.0.17` · Mixin `sponge-mixin 0.13.4+mixin 0.8.5` |
| 映射 / 运行时名称 | 官方 Mojang 映射（NeoForge 20.4 运行时即 Mojang 名；Mixin 无需 refmap） |
| 编译目标 | `java.toolchain = 17`、`options.release = 17` → class **major 61** |
| 首次在线构建 | 2026-12-24 11:07–11:10 CST（NFRT 下载/合并/反编译/打补丁/重编译，约 3m37s；日志 `probe-build1.log`）；随后 `build1.log` 等 |
| 最终离线构建 | 2026-12-25 00:38 CST：`gradlew.bat --offline clean build`（代理 127.0.0.1:7897 在最终验证时不可达，见 §2.1） |

`gradle.properties` 关键项：`minecraft_version=1.20.4`、`minecraft_version_range=[1.20.4,1.20.5)`、`neo_version=20.4.253`、`loader_version_range=[2,)`、`mod_version=1.0.0`、`mod_id=unilogin`、`mod_group_id=io.github.codfish789`。

### 2.1 离线可复现性修复（本轮）

NeoForge 20.4.253 的 NFRT classpath 经 `net.minecraftforge:unsafe:0.2.0` 传递引入动态版本 `log4j-api:2.11.+` / `log4j-core:2.11.+`；解析动态版本需要远端 `maven-metadata.xml`，断网/代理不可用时（`--offline`）直接失败（`No cached version listing ...`，见 `build4.log`、`build5.log`）。本轮在 `build.gradle` 对**所有 configurations** 固定：

```groovy
configurations.configureEach {
    resolutionStrategy {
        force 'org.apache.logging.log4j:log4j-api:2.19.0'
        force 'org.apache.logging.log4j:log4j-core:2.19.0'
    }
}
```

2.19.0 即首次在线解析实际选中的版本（NFRT manifest `nfrt_artifact_manifest.properties` 记录）。固定后 `gradlew.bat --offline clean build` 从零 clean 成功（`build7.log`），且不再依赖网络。在线构建同样可用（`gradlew.bat clean build`）。

### 2.2 1.20.4 / NeoForge 20.4 真实 API 适配（编译期发现并修正的点）

1. **网络 API 是 20.2–20.4 一代，不是 1.21.1 的 `RegisterPayloadHandlersEvent`/`PayloadRegistrar`/`StreamCodec`**：
   - 20.4：`net.neoforged.neoforge.network.event.RegisterPayloadHandlerEvent`（mod bus，注意无 `s`）→ `IPayloadRegistrar`（`event.registrar(namespace).versioned("1").optional()`）→ `play(id, FriendlyByteBuf.Reader<T>, IPlayPayloadHandler<T>)`；
   - payload 实现 `net.minecraft.network.protocol.common.custom.CustomPacketPayload`：`ResourceLocation id()` + `void write(FriendlyByteBuf)`；解码是 `FriendlyByteBuf.Reader<T>`（`Function<FriendlyByteBuf,T>`）；
   - 回调签名 `void handle(T payload, PlayPayloadContext ctx)`；**20.4 的 play payload handler 在 Netty 网络线程执行**，必须 `ctx.workHandler().submitAsync(...)` 切回主线程；
   - 发送：服务端 `PacketDistributor.PLAYER.with(player).send(payload)`（或 `player.connection.send(payload)`），客户端 `PacketDistributor.SERVER.noArg().send(payload)`。
   - `NetworkHandler.java` 已按上述真实 API 重写；`Protocol`/`Messages`/`Wire` 应用层不变。
2. **`ResourceLocation`**：1.20.4 只有 `new ResourceLocation(ns, path)` / `tryParse`，无 `fromNamespaceAndPath` / `parse`（已替换 `NetworkHandler`/`Protection` 中的调用）。
3. **事件 API**：1.20.4 仍是旧 tick 事件 —— `net.neoforged.neoforge.event.TickEvent.ServerTickEvent` / `TickEvent.PlayerTickEvent`（仅 `Phase.END` 生效；`PlayerTickEvent.player` 字段）；伤害用 `LivingAttackEvent`（取消）+ `LivingHurtEvent`（伤害归零，`setAmount`）；拾取用 `EntityItemPickupEvent`（`getEntity()`，可取消）；睡眠用 `PlayerSleepInBedEvent`（`setResult`）；目标用 `LivingChangeTargetEvent#getNewTarget/setNewTarget`。`ServerChatEvent.getPlayer()/getRawText()/setCanceled`、`CommandEvent`、`PlayerInteractEvent.*`、`BlockEvent.*`、`PlayerContainerEvent`、`EntityTravelToDimensionEvent` 等同名可用。
4. **元数据**：1.20.4 的 NeoForge 元数据仍是 `META-INF/mods.toml`（不是 `neoforge.mods.toml`）；FML 2.0.17 支持其中 `[[mixins]] config="..."`。`mods.toml` 声明 `neoforge [20.4.0,20.5)`、`minecraft [1.20.4,1.20.5)`；`pack.mcmeta` `pack_format=22`。
5. **Mixin**：`unilogin.mixins.json`（common server guards）与 `unilogin.client.mixins.json`（client-only），均 `compatibilityLevel: JAVA_17`、无 refmap（NeoForge 20.4 运行时为 Mojang 名）；两配置均经 `mods.toml` 的 `[[mixins]]` 注册（服务端启动日志确认 `Compatibility level set to JAVA_17`，无 `MixinApplyError`）。

---

## 3. 构建、测试与产物证据

### 3.1 实际命令

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
Set-Location 'D:\Project\UniLogin-worktrees\1.20.4-NeoForge'
.\gradlew.bat --offline clean build          # 最终验证（BUILD SUCCESSFUL in 26s；见 build7.log）
# 在线环境亦可：.\gradlew.bat clean build
.\gradlew.bat --offline test                 # 等价（build 已包含 test）
```

`build.gradle` 中 `build` 依赖 `check`，`test` 使用 JUnit Platform，固定 `systemProperty 'unilogin.vectors'` / `'unilogin.contracts'` 指向仓库内 `docs/contracts/`。`jar` 任务产出唯一 Universal Jar（`assemble` 依赖 `jar`；`sourcesJar`/`javadocJar` 禁用；`build/libs/` 仅 1 个文件）。

### 3.2 测试与产物

- `build/test-results/test/TEST-*.xml`：**105 tests / 11 suites / 0 failures / 0 errors / 0 skipped**（详见 §4）。
- 产物：`build/libs/UniLogin-1.0.0-1.20.4-NeoForge.jar`，23,840,148 字节，SHA-256 `b431bbaea34e028bfd0437099ac7cfd26e2614e33ad6584361c8493cdab5c633`。
- `javap -verbose`：`UniLoginMod`、`client/AuthScreen`、`mixin/ServerGamePacketListenerImplMixin`、`mixin/client/MinecraftMixin`、`core/LoginGuard`、`protocol/NetworkHandler` 均 `major version: 61`。
- JAR 形状（`jar tf`，4906 entries）：`net/minecraft/**`=0、`net/neoforged/**`=0、`com/mojang/**`=0、`org/spongepowered/**`=0；扁平内置 `org/sqlite/**`=187、`org/mindrot/**`=3、`org/h2/**`=1085（另有 MySQL/MariaDB/PostgreSQL 驱动）；含 `META-INF/mods.toml`、`pack.mcmeta`、`unilogin.mixins.json`、`unilogin.client.mixins.json`、`META-INF/LICENSE-UniLogin`、`data/unilogin/{dimension,dimension_type}/void.json`、`assets/unilogin/i18n/`（10 语种）。顶层目录：`assets, com, data, google, io, META-INF, org`。
- `src/main/java` 中 `Thread.sleep` / `LockSupport.park` / `TimeUnit.sleep` 命中 **0**（异步操作走有界线程池/回调，tick 驱动倒计时与提醒）。
- i18n：`assets/unilogin/i18n/*.json` 10 语种 × **166** 键，键集合 0 差异；`assets/unilogin/lang/*.json` 10 × 85 键，0 差异（Node 校验 + `ConfigI18nTest`/`UxStandardTest` 交叉验证）。
- 静态检查汇总另存 `docs/evidence/static-checks.txt`。

### 3.3 契约副本与许可证

- `docs/contracts/{API,CONTRACT,I18N_KEYS,PROTOCOL,RUNTIME,SCHEMA}.md` + `protocol-vectors.json` 与 `main@406c08b` 逐文件 SHA-256 比对 **0 差异**；
- `docs/UX_STANDARD.md`、`docs/acceptance/FIRST_BATCH.md`、`LICENSE` 与 main 当前文件 SHA-256 **一致**（`LICENSE` 为 MITNC-1.0 原文，同时打包进 JAR `META-INF/LICENSE-UniLogin`）。

---

## 4. 自动化测试覆盖（105 项，全部通过）

| 测试类 | 数量 | 实际覆盖（方法名/契约摘要） |
| --- | ---: | --- |
| `ProtocolVectorTest` | 13 | `protocol-vectors.json` 全部帧往返（Challenge/ModeState/OpenGui/AuthResult/Kick/Error/ClientHello/ModeSwitch/AuthSubmit）；`wire = [u8 messageType] || appFrame` 判别字节；AuthResult 允许码；畸形 AuthSubmit、头部版本不符、尾随字节；结果码/常量与契约一致 |
| `CryptoKatTest` | 12 | RSA-2048 公钥向量长度/位数；RSA-OAEP-SHA-256 + **显式 MGF1-SHA-256** KAT；默认 MGF1-SHA1 必须不能解密（防实现退化）；AES-128-GCM KAT + 篡改 AAD/密文/tag/IV 拒绝；AuthSubmit 定密钥/IV 往返与密文一致；明文字段上限；AAD = `unilogin:auth:v1` ‖ requestId（大端）；拒绝错误公钥（1024 位等） |
| `PasswordHasherTest` | 7 | BCrypt-SHA256 预哈希 KAT（44 字符 Base64）、确定性盐复现、KAT 串校验与错密拒绝、随机盐独立、规避 BCrypt 72 字节截断、畸形/外来哈希不抛异常且不匹配（Fail-Closed）、cost=14 校验 |
| `AuthLogicFlowTest` | 15 | 注册→登录→错密→再登录；未注册/已注册码；新密码策略顺序与错误码；登录只验哈希（不套当前密码策略）；账号失败阈值/临时封禁；**第 3 次错密踢出（码 25）**；IP 维度封禁不计未注册且拒绝加入；单 IP 注册限额/白名单；身份冲突 DENY/MIGRATION；UNKNOWN/PREMIUM 策略与首设密码；PreAuth 取消不计数不写库；IP 会话默认不发，仅离线密码成功才发；空密码不计数；强正版升级路径 |
| `StorageTest` | 10 | SQLite 四表 + `schema_version=1` + WAL + 约束；写事务 `BEGIN IMMEDIATE`；账号 CRUD/唯一冲突；失败窗口算法；失败计数与解封；`pending_restore` 权威不覆盖；purge 保留在线/封禁/近期；schema 过新/非托管表 Fail-Closed；并发写串行无丢失；H2 后端建表冒烟 |
| `AuditLogTest` | 6 | 固定字段；REGISTER/PREMIUM/ADMIN/临时封禁脱敏元数据；禁用时不写；按大小轮转保留备份数；事件白名单与运行枚举一致（拒绝未知事件） |
| `ConfigI18nTest` | 11 | 内置默认 JSON 无非法键；白名单正则只允许收紧；非法值回退默认并上报；别名规则确定性；10 语种/键一致性等 |
| `ApiContractTest` | 7 | 公共 API 签名/枚举/事件字段（无敏感 getter）；未初始化前行为；null 参数 NPE；无 MC/加载器平台类型；后端委托与线程校验；监听器幂等有序隔离；SPI `PremiumVerifier` 注册校验/幂等 |
| `DeadlinePolicyTest` | 3 | 未激活 deadline 不超时；到点精确；加入窗口完整超时先于 Challenge |
| `MixinWiringTest` | 6 | `unilogin.client.mixins.json` 仅 client、JAVA_17、无 refmap；common `unilogin.mixins.json` 仅 `ServerGamePacketListenerImplMixin`/`ServerLoginPacketListenerImplMixin`；`mods.toml` 同时注册两配置；`MinecraftMixin` 含 `continueAttack/startAttack/startUseItem` 并在 `ClientBootstrap.isInteractionLocked` 闸门下；`MultiPlayerGameModeMixin` 含 9 个交互入口及 `InteractionResult.FAIL`；`LoginGuard` 含 `unilogin.kick.alreadyOnline`、`isAuthDormant`、`rejectDuplicateLogin` |
| `UxStandardTest` | 15 | 新配置默认值（10/title/lockdown）；大小写/trim/非法回退并上报；interval 范围与 0；title 常驻+fade(0,1000000,0)；渐变多色（夹取/端点）；倒计时向上取整/夹取；标题=表单名、Attempts 仅 Login 且 0xFF 隐藏；真实 authDeadline 只可单调收紧、Challenge 轮换不回满；guide 选择与 logout 行策略（GUI→NONE / CHAT→WINDOW_BUTTON / vanilla→COMMAND_HINT）；客户端本地锁仅在有 Challenge 且未认证时生效；隔离模式解析/冲突回退；void 网格 ≥512 间隔/确定性/返回维度永不回 void；`docs/UX_STANDARD.md` 10 语种副本存在；`StyledTemplate` 多色 run 解析；10 语种副标题均 ≥3 色且含倒计时/命令（en_us 断言 aqua 命令 bold、gray 参数、dark_gray 分隔、gold bold 倒计时） |

> `AuthLogicFlowTest` 等为纯 JVM 单测（明文仅测试账号/一次性密码，不写仓库）。

---

## 5. 真实 Dedicated Server 环境

- 安装：`java -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7897 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7897 -jar neoforge-20.4.253-installer.jar --installServer ..\server`（scratch `server-install\install.log`：“The server installed successfully”）。
- 运行：`java @user_jvm_args.txt @libraries/net/neoforged/neoforge/20.4.253/win_args.txt nogui`（scratch `server\`；**仅** `mods\UniLogin-1.0.0-1.20.4-NeoForge.jar`，无其他 mod）。
- `server.properties`（仅 scratch）：`online-mode=false`、`enforce-secure-profile=false`、`level-type=minecraft\:flat`、`server-port=25924`、`rcon.port=25925`、`enable-rcon=true`、`allow-flight=true`、`allow-nether=false`、`spawn-protection=0`、`view-distance=4`、`simulation-distance=4`、`max-players=8`；EULA 仅本地 scratch 接受；RCON 口令为一次性本地测试值，不入库。
- 首次/后续启动日志（`docs/evidence/server-startup.txt`，摘自 scratch `server\logs\stdout-003908.log`）：
  - `[Launcher/MODLAUNCHER]: ModLauncher running: args [--launchTarget, forgeserver, --fml.neoForgeVersion, 20.4.253, --fml.fmlVersion, 2.0.17, --fml.mcVersion, 1.20.4, --fml.neoFormVersion, 20240627.114801, nogui]`
  - `[mixin/]: SpongePowered MIXIN Subsystem Version=0.8.5 Source=.../sponge-mixin-0.13.4+mixin-0.8.5.jar... Env=SERVER`；`Compatibility level set to JAVA_17`
  - `Found mod file "UniLogin-1.0.0-1.20.4-NeoForge.jar" of type MOD`
  - `NeoForge mod loading, version 20.4.253, for MC 1.20.4 with MCP 20240627.114801`
  - `[UniLogin/]: UniLogin 1.0.0 (1.0.0) constructed` → `UniLogin: payload unilogin:auth registered (optional, play, bidirectional, version 1, raw wire body)` → `UniLogin: commands registered`
  - `Done (5.517s)! For help, type "help"`；`RCON running on 0.0.0.0:25925`
  - `UniLogin: storage ready (backend=SQLITE, schemaVersion=1, writeQueueCapacity=1024)`；`server core started (protocolVersion=1, apiVersion=1.0.0, modVersion=1.0.0, backend=SQLITE, schemaVersion=1)`
  - 启动期间无 `ERROR/Exception/MixinApplyError`（仅首次生成配置/原版资源 URL 的常规 WARN；`No key layers in MapLike[{}]` 为 `minecraft:flat` + `layers: []` 空维度 `unilogin:void` 的既有良性日志，不崩溃，维度可用——raw43 实测进入）。
- 生成配置（`docs/evidence/config-defaults.json`，fresh 生成）：`protocol.chatReminderIntervalSeconds=10`、`protocol.chatReminderDisplay="title"`、`protocol.isolationMode="lockdown"`、`protocol.authTimeoutSeconds=60`、`minSubmitIntervalMs=750`、`challengeTtlMs=30000`、`noClientGraceTicks=40`、`maxInboundMessageBytes=4096`；`security.password.minLength=6 / maxLength=64`、`bcryptCost=12`；`ui.defaultUiMode="GUI"` 等。`unilogin reload`（RCON，控制台）实测热加载：`Configuration and language files reloaded.`（`configuration reloaded (0 invalid key(s) kept old/default values, 0 restart-required group(s))`）。
- 数据库检查（`docs/evidence/db-check.txt`；SQLite 只读打开）：表 `unilogin_accounts / unilogin_ip_bans / unilogin_meta / unilogin_pending_restore`（+ `sqlite_sequence`）；`unilogin_meta.schema_version=1`；`journal_mode=wal`；21 个一次性测试账号，`password_hash` 全部 80 字符且前缀 `$unilogin$bcrypt-sha256$12$`（0 个格式异常）；`pending_restore=0`、`ip_bans=0`；DB/`-wal`、服务器日志、`unilogin-audit.log` 扫描 10 个测试明文密码 **0 命中**。审计事件：`REGISTER=21`、`LOGOUT=19`、`PASSWORD_CHANGE=5`、`ADMIN_CMD=22`（含 `ADMIN_CMD reload`），不含密码/哈希/盐。

---

## 6. 真实服务端 raw E2E（Protocol 765 / MC 1.20.4）

raw 客户端：Node `v24.21.0` + `minecraft-protocol` 1.68.0（`version: '1.20.4'`，`minecraft-data` 1.20.4/protocol 765，配置阶段自动回 `pong`）；脚本从 `impl-1204-fabric\client\*1204.js` 复制到 scratch `impl-1204-neoforge\client\`，仅做两处环境适配：
1. 在 `createClient` 之后增加 **NeoForge adhoc 通道登记**（见 §6.1）：`custom_payload` `channel='minecraft:register'`，`data = Buffer.from('unilogin:auth\0','utf8')`（真实 NUL 结尾，用于除 hardening 外的 8 个场景）；
2. `--port 25924`（NeoForge 服务端）。

### 6.1 NeoForge 20.4 网络协商 / adhoc 机制与限制（实测 + 源码核对）

- **注册**：`NetworkHandler.onRegisterPayloads(RegisterPayloadHandlerEvent)` → `event.registrar("unilogin").versioned("1").optional()` → `play(CHANNEL_NAME, UniLoginPayload::read, NetworkHandler::handle)`；`CHANNEL_NAME = unilogin:auth`。可选（optional）注册使无该 payload 的客户端仍可连接。
- **线缆**：`ClientboundCustomPayloadPacket` / `ServerboundCustomPayloadPacket` 的 vanilla 封套写通道 id（`unilogin:auth`）+ payload 字节；`UniLoginPayload.write(FriendlyByteBuf)` 直接写 `wire = [u8 messageType] || appFrame`，无额外判别字节/长度前缀。`UniLoginPayload.read` 先读 1 字节类型、再读剩余字节（上限 `HARD_FRAME_LIMIT`；超限标 `oversized` 并丢弃多余字节——应用层拒绝）。
- **服务端 → 客户端门槛**：NeoForge 20.4 的 `NetworkRegistry.canSendPacket` 会静默丢弃未协商的 modded payload 并打 WARN；`NetworkHandler.sendToPlayer` 先查 `NetworkRegistry.getInstance().isConnected(player.connection, unilogin:auth)`（`isConnected` 查 play 协商表 + 对端 adhoc 通道集合）。未连接时不刷 WARN；若帧是 `S2C_AUTH_CHALLENGE(0x01)` 则进入短期 pending（5s TTL，按玩家 UUID 覆盖），由服务端 tick（`Protection.onServerTick` END 阶段 → `NetworkHandler.flushPending`）在通道变为已连接时补发；否则记一条日志后走无客户端聊天路径。
- **纯原版/raw 客户端连接**：配置阶段服务端发 `ClientboundPingPacket(0)`（raw 回 `pong`）与 `neoforge:network_query`（raw 忽略）→ 服务端 `onVanillaOrOtherConnectionDetectedAtServer` 建空 payload setup，客户端正常进 Play（raw 实测 `handshaking→login→configuration→play`）。因通道未协商，服务端不会主动发 `unilogin:auth`，宽限（40 ticks）后在聊天发短 guide，走 `/register`、`/login` 等命令（raw command/hardening 场景）。
- **adhoc 通道（raw 客户端实测可用）**：Play 阶段客户端可发 `custom_payload channel=minecraft:register`，body 为 NUL 结尾的通道名列表（NeoForge `MinecraftRegisterPayload`；`DinnerboneProtocolUtils.readChannels` 按 `\0` 分隔解析）；服务端 `ServerGamePacketListenerImpl.handleCustomPayload` 将其加入该连接 adhoc 集合，于是 `isConnected` 变 true，服务端即可下发 Challenge，且 C2S `unilogin:auth` 因 `optional()` play payload 的 adhoc 可读性被处理。raw 场景在 `login` 事件与 +250ms/+800ms 各发一次（同一通道重复登记幂等）；配合 §6.1 的 pending 补发，即使 Challenge 在登记前生成也不会丢。**注意**：`minecraft:register` body 必须是真实 NUL 字节；错误写成字面 `\0` 两字符会被 `DinnerboneProtocolUtils` 判为非法 ResourceLocation 并打 ERROR（本轮测试脚本曾出现此 harness 笔误，仅影响 hardening 脚本，已修正；产品不受影响）。
- **NeoForge 原生客户端（预期，未实机）**：配置阶段完成 `ModdedNetworkQueryPayload` 协商（`unilogin:auth` v1 optional），Play 开始即 `isConnected`；无需 adhoc 登记。
- **跨加载器限制**：Fabric 1.20.4（Fabric API 0.97.3）使用 `c:register`（`CommonRegisterPayload`：int version + phase + 通道集合）登记通道，Forge 49 用自身 `ChannelBuilder`；NeoForge 20.4 只识别 `minecraft:register`/`ModdedNetworkQueryPayload`，源码层面**不会**把标准 Fabric/Forge 客户端视为已协商 `unilogin:auth`。因此预计：Fabric/Forge 客户端连 NeoForge 服务端（或 NeoForge 客户端连 Fabric/Forge 服务端）会自动降级到纯聊天命令路径，**不弹 mod GUI/不主动发 Challenge**；未做跨加载器实机互连验证。应用层 wire 与 payload body 字节一致（同通道名 `unilogin:auth`、同 `[u8 type]||appFrame`、同加密信封），同版本三加载器共享同一套 raw harness/向量（见 §6.4 的字节对照）。

### 6.2 场景结果（最终产物 jar，2026-12-25 00:40–00:47 CST）

| # | 场景 / 配置 | 关键结果 | 结果 | 证据（`docs/evidence/`） |
| --- | --- | --- | --- | --- |
| 1 | **raw full**（默认配置；adhoc Challenge） | Challenge `wireLen=370`、`pubLen=294`、前缀 `01554c474e000101`；ClientHello 前缀 `11554c474e000111`；ModeState/OpenGui；ModeSwitch→CHAT；LOGIN 未知账号 `ERR_NOT_REGISTERED(2)` + 轮换新 nonce；REGISTER→`OK authMethod=1`；新连接 LOGIN 成功；错密 `ERR_INVALID_PASSWORD(1)` `remainingAttempts 3→2`、`retryAfterMs=740` + 新 Challenge；correct LOGIN→OK | **23 / 23** | `raw-full-23of23.json` |
| 2 | **command main**（无 ClientHello、纯原版聊天命令路径） | 40 tick 后单条短 guide `[UniLogin] Not registered. Use /register <password> <confirm>`；未认证命令白名单/非命令拦截 `/logout`、`/changepassword`、`/unregister`、`/unilogin info` 等提示不可用；`/register` 两次不一致校验、成功；`/logout` 单条；`/login` 错密/正确；`/changepassword` 后旧密失效新密可用；`/unregister` 默认禁用被拒；重复 `/login`、`/register` 已登录提示；`/unilogin help`；非 OP 权限拒绝；无未替换占位符 | **26 / 26** | `command-main-26of26.json` |
| 3 | **raw40 title**（默认 display=title/10s） | 初始单条 guide；常驻 fade `0/1000000/0` + `[ Register ]`（10 色渐变含 `#38bdf8…#c084fc…#a78bfa`）；副标题 `NBT colors = [aqua, gray, dark_gray, gold]` 且倒计时 `gold+bold`；24s 内 25 次副标题刷新（平均 1.027s，最大 1.050s，lastAgeMs=24651），秒数 58→34 单调递减（24 步，差值均 1），跨 10s/20s 边界持续；24s 内标题仅 1 次、无 CLEAR；`/register`→绿字 `Registration successful...` + CLEAR；认证后 0 title/sub；`/logout` 单条短行 + 常驻 `[ Login ]`（`/login <password> · Ns`）；`/login`→CLEAR + 绿字；之后无残留标题 | **24 / 24** | `raw40-title-24of24.json` |
| 4 | **raw38 chat**（`display=chat`，reload；fresh 用户名 `T38Chat004409`） | 初始单条 `/register` guide；每 ~10s 一条单行 `[UniLogin] /register <password> <confirm> (48s)`（10s 后第二条约 38s）；无 title/subtitle；`/register`→绿字；认证后 10s 内无提醒；`/logout` 单条、3s 内无第二条；随后每 10s `[UniLogin] Please log in: /login <password> (50s)`；无 title | **13 / 13** | `raw38-chat-13of13.json` |
| 5 | **raw0 interval=0**（`chatReminderIntervalSeconds=0`，reload） | 仅初始 1 条短 guide；3.5s 内 0 title / 0 subtitle / 0 周期 chat；无泄漏 | **3 / 3** | `raw0-interval0-3of3.json` |
| 6 | **fail3**（ClientHello，preferred=CHAT；3 次错密） | 第 1/2 次 `Incorrect password.` + 新 Challenge；第 3 次回 `KICK(ERR_TOO_MANY_ATTEMPTS=25)` 帧 `05554c474e00010500190000000000000000` 并断开，原版断开原因 `Too many failed password attempts. Connection closed.` | **8 / 8** | `command-fail3-8of8.json` |
| 7 | **timeout**（reload `authTimeoutSeconds=10`，ClientHello） | 约 **10.018s** 后收到 `KICK(ERR_IDLE_TIMEOUT=26)` 帧 `05554c474e000105001a0000000000000000` 并断开，原版断开原因 `Login timed out (10s). Please reconnect and log in.` | **4 / 4** | `command-timeout-4of4.json` |
| 8 | **raw43 void**（reload `isolationMode=void`） | 加入后 respawn `unilogin:void` + SPECTATOR(gm=3)、y=100 专属网格点（本次 `423936.50,100.00,-30207.50`，登录后 `/logout`/重连回同一点）；void 中常驻 `[ Register ]` + 每秒倒计时 + 单条 chat guide；`/register`→回 `minecraft:overworld` 原位 `(-0.50,-60.00,2.50)`、原 gm=0、CLEAR、绿字；`/logout`→SPECTATOR 回 void 同一点 + 单条 logout + 常驻 `[ Login ]`；`/login`→回 overworld 原位原 gm、CLEAR、绿字；`/logout` 后**突然断线**→重连 login `minecraft:overworld`（playerdata 不落 void）→ 自动回 void、`[ Login ]` 标题、`/login` 回原锚点；共 22 项 | **22 / 22** | `raw43-void-22of22.json` |
| 9 | **hardening**（纯原版/无 ClientHello 路径，无 adhoc） | A 加入→guide→`/register`→已认证；B1 同名同 UUID 在 **Play 之前**被拒（`loginOk=false`，`This account is already online on another connection. This connection was refused.`）；B2 大小写变体名同样被拒；A 均未被踢且仍能 `/changepassword` 交互；无关玩家 C 可加入；T 加入→锁定态 Tab 补全 **0 个响应**（无命令/玩家名泄漏）→`/register` 正常；认证后 Tab `/reg`→register、`/log`→login+logout、`/chang`→changepassword、`/msg <prefix>`→在线玩家名；A 仍在线 | **22 / 22** | `hardening-22of22.json` |

合计 **145 / 145**。全部场景在同一个真实 NeoForge 20.4.253 服务端 + 最终 jar 上执行；每次修改配置都通过 `unilogin reload`（RCON）热加载并在场景后恢复默认（最终 `config-defaults.json` 为 lockdown/title/10/60）。

### 6.3 安全与数据检查

- 测试密码/一次性口令均为本地随机测试值；raw 日志只打印 `passwordLength`/密文长度/密文 hex（`(password not logged)`），不打印明文。
- 扫描范围：服务器 `logs/latest.log`、`stdout-*.log`、`unilogin-audit.log`、`server/config/unilogin/unilogin.db`（含 `-wal`）、`results/*.json`；对 10 个测试用明文口令（`E2ePass!2345`、`WrongPass!2345`、`CmdPass!2345`、`WrongCmd!9876`、`GuardPass!2345`、`TabPass!2345`、`ZeroPass!2345`、`T38Pass!2345`、`T40Pass!2345`、`T43Pass!2345`）**0 命中**；DB 仅含 `$unilogin$bcrypt-sha256$12$…` 80 字符哈希，无明文/预哈希。
- 说明（测试工具瑕疵，非产品缺陷）：hardening harness（scratch `logs/ux/hardening-forge-*.log`）把 `/changepassword <old> <new>` 原文记进客户端测试日志（其 `log()` 只对 login/register 做了掩码）；该日志只在 scratch，**未入库**；入库的 `hardening-22of22.json` 已确认不含明文。后续整理时应把该 harness 日志也掩码。

### 6.4 与同版本 Forge/Fabric 的线缆一致性

- 三个 1.20.4 分支使用**同一份** `1.20.4-Fabric` raw 测试脚本（minecraft-protocol 1.68.0，协议 765，通道 `unilogin:auth`，body=`[u8 type]||appFrame`）；本分支只加了 §6.1 的 adhoc 登记与端口，并在同一真实服务端上得到与 Forge 1.20.4（对方报告 raw 23/23、command 26/26、fail3 8/8、title 24/24、chat 13/13、interval0 3/3、void 22/22、hardening 22/22）**完全相同的逐项结果**；
- 抽样帧对照（本分支实测；与 `1.20.4-Fabric` 文档记录的 1.20.4 抓包前缀/长度一致）：Challenge `wireLen=370`、前缀 `01554c474e000101`；ClientHello `wireLen=21`、前缀 `11554c474e000111`；ModeState（GUI）`02554c474e000102010104003c`；OpenGui `03554c474e00010302003c00`；ModeSwitch(CHAT) `12554c474e00011202`；AuthResult `04554c474e000104…`（33 字节，`action/requestId/code/remainingAttempts/…`）；KICK(25) `05554c474e00010500190000000000000000`；KICK(26) `05554c474e000105001a0000000000000000`。
- 说明：本分支**未**做 Forge/Fabric 客户端与 NeoForge 服务端的直接互连（原因/限制见 §6.1、§8.2）；上面是“同字节布局 + 同一 raw 客户端/同一 harness 在同版本三加载器上结果一致”的证据。

### 6.5 harness 重跑注意点（免误判）

1. `raw38` 场景的脚本默认用户名固定为 `T38Raw`：首次跑通后再跑会命中已注册账号（服务端正确切到 Login 表单），导致 7 项 `*_register` 断言失败（`final-raw38-chat` 第一次即如此）；用新用户名 `--user T38Chat004409` 重跑 **13/13**（`raw38-chat-13of13.json`），非产品缺陷。其他场景默认使用带时间戳的随机用户名。
2. hardening 脚本最初的 NeoForge 适配误把 adhoc 通道写成 JS 字面 `\\0`（即反斜杠+0，不是 NUL），服务端 `DinnerboneProtocolUtils` 记录 `Invalid channel: unilogin:auth\0` ERROR（不影响 hardening 逻辑，它走纯原版路径）；已删除该行后重跑：**22/22**、服务端无新增 invalid-channel 错误（`final-hardening.out`，`results/ux/hardening-forge-2026-12-24T16-47-26-881Z.json` → `docs/evidence/hardening-22of22.json`）。
3. 轮换 Challenge/清 title 的时序修复：`/login` 命令在 BCrypt 校验期间状态为 `AUTHENTICATING`；此前 `tickReminders` 立即 `clearTitle`（早于 void 恢复 respawn ~300ms），使 raw43 `login_green_and_cleared`（要求 CLEAR 在 respawn 附近）失败。修复：AUTHENTICATING 期间保留 title，`finalizeAuthenticated`/`completeNonSubmitSuccess` 在 `protection.onAuthenticated`（含 void 回传 respawn）之后再 `clearTitle`。修后 raw43 **22/22**（`RESPAWN`→`CLEAR_TITLES`→绿字顺序）。

---

## 7. 统一 UX 标准实现与验证对照（`docs/UX_STANDARD.md`）

| 标准条目 | 本分支实现 | 已验证 | 未验证 |
| --- | --- | --- | --- |
| 新配置默认（10/title/lockdown）与非法回退、reload | `core/Config.java`、`core/ConfigLoader.java`、`core/isolation/IsolationPolicy.java`、`core/client/ClientViewPolicy.java` | 单测（`UxStandardTest`/`ConfigI18nTest`）；fresh 配置 `config-defaults.json`；reload 实测切换 title/chat/0/void/10s 生效并恢复 | 客户端 `client.json`/locale 切换仅单测 |
| AuthMe GUI：标题 Register/Login、无 UniLogin/First time、眼睛按钮、Time/Attempts 在输入框下、Attempts 仅 Login、真实 authDeadline/次数、854×480、Esc 不关、成功绿字、GUI `/logout` 重开 GUI | `client/AuthScreen.java`（代码绘制 20×20 眼睛，独立 toggle；`ClientViewPolicy` 驱动标题/计数/倒计时）、`client/ClientBootstrap.java`、`core/client/ClientViewPolicy.java` | 编译通过；策略单测：`headingIsFormNameAndAttemptsOnlyOnLoginWithRealCount`、`authDeadlineDoesNotResetOnChallengeRotationAndOnlyClampsEarlier`、`countdownRoundsUpClampsAndNeverGoesNegative`、`chatGuideSelectionAndLogoutLinePolicy`（GUI→NONE/CHAT→WINDOW_BUTTON/vanilla→COMMAND_HINT）、`ApiContractTest`/`UxStandardTest` 等；服务端 `OpenGui`/`ModeState`/`Attempts` 在 raw full 实测（form=2、remainingAttempts 3→2、GUI 模式）；raw43 的绿字/CLEAR | **真实客户端渲染/点击/眼睛按钮/854×480 布局：UNVERIFIED**（无真实 1.20.4 客户端运行）；客户端 `/logout` 重开 GUI 仅为策略单测+代码，无实机 |
| 提醒：默认 title 常驻彩色渐变 `[ Register ]/[ Login ]` + 多色副标题 + 每秒倒计时；`chat` 10s 单行短提醒；0 仅 guide；初始 guide 1 条/未注册仅 `/register`；短 logout 单条；成功绿字 | `core/AuthManager.java`（`sendPersistentTitleStart`/`sendTitleSubtitleRefresh`/`clearTitle`/`tickReminders`/`sendLogoutLine`/`sendGuide`）、`core/McText.java`、`core/client/StyledTemplate.java`、`core/client/ReminderStyle.java`、`core/client/ClientViewPolicy.java`、10 语种 i18n | **raw40 24/24**（title 常驻/渐变/多色 gold bold 倒计时/每秒刷新/24s 无清除/认证清除/`[ Login ]` 回锁）；**raw38 13/13**（chat 单行/10s/无 title/认证停止）；**raw0 3/3**；raw full/command 中 guide/绿字/单条 logout；`UxStandardTest` 10 语种副标题 runs + `StyledTemplate` 解析 | 真实客户端画面渲染/可点击 `[Window login]` 实机点击未验（raw 为 NBT 结构核对）；CHAT 兼容客户端的 `[Window login]` 按钮分支仅单测（raw 为 no-hello，实际观察到 vanilla 单条 `Logged out. /login <password> or /login gui`）；非 en_us 语种实机未验 |
| 未认证保护（服务端全维度 + 客户端本地 ghost 封锁 + 方块 resync） | 服务端 `core/Protection.java`（事件取消：交互左右键/实体、破坏/放置、攻击、LivingAttack/Hurt、目标、骑乘、丢弃、拾取、睡眠、setSpawn、传送门、聊天、命令白名单、容器关闭；每 tick 锚点回拉/清零速度/火/氧气/饥饿/生命/无敌/能力/关容器；取消破坏/点击后 `ClientboundBlockUpdatePacket` resync）；通用 Mixin：`ServerGamePacketListenerImplMixin` 锁定时丢弃 Tab；`LoginGuard` 防顶号；客户端 Mixin：`MinecraftMixin`（`continueAttack/startAttack/startUseItem`）+ `MultiPlayerGameModeMixin`（9 入口）在 `ClientBootstrap.isInteractionLocked()` 下短路/返回 FAIL，`ClientViewPolicy.interactionLocked` 仅“有 Challenge 且未认证”为真 | 服务端锁定行为间接：raw 未认证命令/聊天被拦（command main、fail3、timeout、raw43）；`LoginGuard`/Tab 实测 **hardening 22/22**（锁定 Tab 0 响应、认证后正常、防顶号）；`MixinWiringTest` 6 项静态核对（目标类/方法名、LoginGuard 闸门、无 refmap）；`clientInteractionLockOnlyWhileAuthPending` 单测 | **真实客户端本地封锁（不预测、无 swing、无 ghost 方块/坑）与 move/container/inventory-click/damage/portal 等实机行为：UNVERIFIED**（无真实 1.20.4 客户端）；raw 服务端测试未覆盖移动/挖放/伤害事件本身（除命令/聊天/交互拒绝相关项） |
| 两种隔离：默认 `lockdown`（原位禁止操作、可见地图）；可选 `void` | `protocol.isolationMode`；`core/isolation/IsolationPolicy.java`（模式规范化/冲突回退 lockdown/void 网格 512+）；`core/Protection.java`（enterVoidIsolation/restoreFromVoid/enforceVoid/recoverFromVoidOnJoin）；数据维度 `src/main/resources/data/unilogin/{dimension,dimension_type}/void.json`（`minecraft:flat` + `minecraft:the_void` + `layers: []`） | **raw43 void 22/22**（见 §6 表）；`IsolationPolicyTest`/`UxStandardTest`（模式解析、非法回退、与 safeSpawn/inventoryBackup 冲突回退 lockdown、>=512 间隔、returnDimension 永不回 void）；服务端自动加载数据维度（`No key layers` 良性日志 + 实测 respawn `unilogin:void`） | 真实客户端 void 画面（空天空截图）、多玩家互不可见/距离的实机观察、服务端强杀后 stale-void playerdata 恢复（raw43 只做了**突然断线**重连，不是删档/强杀落盘）、void 与 pending_restore/safeSpawn/inventoryBackup 组合运行（按策略回退 lockdown，仅单测）、非主世界自定义维度兼容 |
| 10 语种 + 键一致 | `assets/unilogin/i18n/`（166 键 ×10）、`assets/unilogin/lang/`（85 键 ×10）、`core/I18n.java`、`core/McText.java` | i18n 10×166/0 差异；`ConfigI18nTest`/`UxStandardTest` 全语种副标题颜色 runs、无 `§`/`&`/`{seconds}` 残留；`docs/UX_STANDARD.md` 副本存在 | 非 en_us 服务器实机输出未逐一验证（单测覆盖是 10 语种键/模板渲染） |
| 其他（配置、封禁、审计、数据库、API、TrueUUID、在线/LAN 等） | 见源码/契约 | 105 单测（§4）；DB 实机检查（§5）；命令实测（command main）；fail3/timeout 实测 | 见 §8 未验证项 |

**标准偏差/增补**：无契约字段/线缆偏离；新增配置键/行为均来自 `docs/UX_STANDARD.md`。新增服务端通用 Mixin（`unilogin.mixins.json`）用于 Tab 抑制与预 Play 防顶号（实现 UX §4 / RUNTIME §4.1；`UniLoginMod` 原构造器不加显式 `Mixins.addConfiguration`，由 `mods.toml` `[[mixins]]` 注册，FML 2.0.17 实测生效；客户端配置 `unilogin.client.mixins.json` 仅 client 列表）。

---

## 8. 未验证项、限制与风险（如实）

### 8.1 真实 Minecraft 1.20.4 NeoForge 客户端（UNVERIFIED）

- **未执行**。最终验证时本机代理 `127.0.0.1:7897` 不可达（`curl` 000；同轮 `gradlew clean build` 因动态版本解析失败），无法经 MDG 下载 1.20.4 客户端资源/启动 `runClient`；本轮也未做桌面/CUA 截图。
- 因此以下仅编译/静态接线/策略单测或仅由服务端 raw 侧验证，**没有真实客户端画面或实机行为证明**：
  - GUI 渲染（标题仅 Register/Login、20×20 眼睛图标、Time left/Attempts 在输入框下、854×480 不裁切/不重叠、Esc 规则）；
  - `title` 模式真实画面（常驻渐变彩色 `[ Register ]`/`[ Login ]` + 多色副标题逐秒倒计时；raw40 验证的是服务端发送的 NBT/包序列）；`chat` 模式真实聊天渲染；
  - 客户端本地 ghost 封锁（`MinecraftMixin`/`MultiPlayerGameModeMixin` 是否在真实 1.20.4 客户端正确应用并短路；服务端 `ClientboundBlockUpdatePacket` ghost 缓解与移动/伤害/容器/传送门等实机效果）；
  - NeoForge 原生客户端配置阶段的 `ModdedNetworkQueryPayload` 协商（§6.1 为源码分析 + 服务端日志推论）。
- 证据边界：`MixinWiringTest` 只证明类文件/注解目标名/闸门/JSON 接线；服务端启动日志证明 mixin 子系统/兼容级 JAVA_17 且通用配置加载无错；**不能**替代客户端实机。建议后续在具网络/桌面的环境用 `gradlew runClient`（NeoForge 20.4.253）对接 scratch 服务端补测（1.20.4-Fabric 的 `runClient` 本轮也只到主菜单、未入服）。

### 8.2 跨加载器与 NeoForge 协商限制（UNVERIFIED 实机）

- 未实机验证 Fabric/Forge 1.20.4 真实客户端 ↔ NeoForge 20.4 服务端（或反向）的互连。按 §6.1 源码核对：Fabric API 的 `c:register` 与 Forge 49 的 channel 机制不被 NeoForge 20.4 识别为 `unilogin:auth` 协商，预计自动落回纯原版聊天命令路径（不弹 GUI）；若要跨加载器 GUI，需要 adhoc/协议桥接（未实现）。
- 已证：同通道 `unilogin:auth`、同 `[u8 type]||appFrame`、同 RSA-OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM/AAD/nonce 规则；同一套 1.20.4 raw harness 在本分支与 1.20.4-Forge 上逐项结果一致；`1.20.4-Fabric` 文档记录的 Challenge 长度/前缀与本文一致。这不等于三个加载器的真实客户端能直接互连。

### 8.3 其他未验证项 / 风险

1. **数据库后端**：SQLite 实机验证；H2 仅在 `StorageTest` 冒烟；MySQL/MariaDB/PostgreSQL 仅代码路径 + 驱动打包（未连真实外部库）。`unilogin.db` 为 WAL；强杀/断电后的 `pending_restore` FULL 同步路径未实机注入。
2. **正版/在线模式/TrueUUID**：服务端全程 `online-mode=false`、回环地址；online-mode=true、`enableInOnlineMode`、正版自动建号/改名/绑定/迁移、TrueUUID SPI 反射集成均仅单测/代码路径（`AuthLogicFlowTest` 的 premium 策略为纯逻辑），未在真实正版/TrueUUID 环境运行。
3. **IP 维度功能**：回环连接按设计禁用 IP 级功能（`IP ban / IP session / per-IP registration limit`，启动/加入日志明确 WARN），因此 IP 临时封禁、单 IP 注册限额、IP 会话免密、白名单/CIDR、代理可信头/trustedProxies 的**服务端实机 E2E 未验证**（仅纯单测/策略）。
4. **pending_restore / safeSpawn / inventoryBackup**：默认关闭；`pending_restore=0` 行；恢复/压缩编码/校验/失败踢出仅在单测或基线（`StorageTest` 等）覆盖；未在 1.20.4 服务端实机跑恢复流程；与 `void` 同时开启按策略回退 lockdown（单测）。
5. **void 重连兜底的边界**：raw43 的“重连兜底”是**突然关闭连接**（玩家未认证在 void 时断开）；验证了重连先在 overworld 登录、playerdata 不在 void、随后重新进入 void、`/login` 回原锚点。**没有**实测：服务端 `kill -9`/崩服后已把玩家 playerdata 落盘在 void 的场景（`recoverFromVoidOnJoin` 仅代码/基线逻辑）；没有多真实玩家在 void 中相互不可见的实机验证（每 UUID 网格 ≥512 间隔由单测与 respawn 坐标断言）。
6. **管理命令全矩阵**：只实测 RCON `reload`/`stop` 与玩家侧非 OP 权限拒绝、`/unilogin help`；register/unregister/changepassword/forcelogin/unban/info/binduuid/migrate/purge 等管理员子命令未逐条 E2E（部分由 `AuthLogicFlowTest`/`StorageTest` 逻辑覆盖）。`/unilogin purge` 二次确认、审计轮转实机未测。
7. **封禁/限流 E2E**：账号临时封禁达阈值后拒绝加入仅单测 `accountBanAfterThreshold...`；raw 只覆盖 3 次错密 KICK(25) 与定时 KICK(26)、750ms 冷却（`retryAfterMs=740`）、单在途；未实机触发账号/ IP 临时封禁、IP 会话、注册限额。
8. **多语言实机**：只实测 en_us 文本；其它 9 语种由单测键一致性与副标题 runs 校验，未以真实客户端切换语言验证。
9. **原生客户端/手柄/其他 mod 兼容**：未与其它 mod 共存测试（仅 NeoForge 20.4.253 纯净服务端）；Mixin 通用配置与其它 mod 的潜在冲突未验证（`defaultRequire=1` 仅作用于本 mod 目标方法）。
10. **产品安全边界**：GUI 信封只防被动窃听/重放/篡改，不认证服务端/不防主动 MITM；聊天命令明文（依赖外层 TLS/隧道）；详见契约与 README。

---

## 9. 可复现步骤（scratch 路径；均不入库）

```powershell
# ---- 构建 / 测试（离线可复现） ----
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
$w = 'D:\Project\UniLogin-worktrees\1.20.4-NeoForge'
& "$w\gradlew.bat" -p $w --offline clean build          # -> build\libs\UniLogin-1.0.0-1.20.4-NeoForge.jar
# 在线环境可省略 --offline（首次会由 NFRT 下载/重编译 MC 1.20.4 + NeoForge 20.4.253）

# ---- 专用服务端（scratch） ----
# 安装：java -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7897 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7897 `
#   -jar neoforge-20.4.253-installer.jar --installServer D:\Project\UniLogin-scratch\impl-1204-neoforge\server
# 把 jar 复制到 server\mods\，配 eula.txt=true / server.properties（online-mode=false、level-type=minecraft\:flat、
# server-port=25924、rcon.port=25925、enable-rcon=true、rcon.password=<一次性本地值>、allow-flight=true、spawn-protection=0）
$m = 'D:\Project\UniLogin-scratch\impl-1204-neoforge'
& "$m\restart-server.ps1"      # 停旧服(若在跑)->复制新 jar->启动->等 Done；日志在 server\logs\stdout-*.log
# 或手工：
# cd $m\server; & 'C:\Program Files\Java\jdk-17.0.20.1\bin\java.exe' @user_jvm_args.txt @libraries/net/neoforged/neoforge/20.4.253/win_args.txt nogui

# ---- raw E2E（Node + minecraft-protocol 1.68.0；脚本在 $m\client\，结果在 $m\results\ 与 $m\logs\） ----
$env:NODE_PATH = 'D:\Project\UniLogin-scratch\impl-1211-fabric\client\node_modules'
# 整套（内含 RCON reload 配置切换/恢复）：& "$m\run-final-suite.ps1"（本轮实际执行脚本；hardening 用 $m\logs\final-hardening.out 单独干净重跑）
# 单场景示例：
node "$m\client\neo-unilogin-e2e-1204.js" --host 127.0.0.1 --port 25924 --label neo1204-full
node "$m\client\neo-command-e2e-1204.js"  --host 127.0.0.1 --port 25924 --label neo1204-cmd-main --scenario main
node "$m\client\neo-raw40-1204.js"        --port 25924 --label neo1204-title
# chat / interval0 / void 先改 $m\server\config\unilogin\config.json（node setcfg.js ...），再
#   java -cp "$m\rcon" Rcon 127.0.0.1 25925 <一次性rcon口令> "unilogin reload"
node "$m\client\neo-raw38-1204.js"        --port 25924 --label neo1204-chat --expect chat --user T38Chat004409
node "$m\client\neo-raw-interval0-1204.js" --port 25924 --label neo1204-zero
node "$m\client\neo-command-e2e-1204-hello.js" --host 127.0.0.1 --port 25924 --label neo1204-fail3 --scenario fail3
node "$m\client\neo-command-e2e-1204-hello.js" --host 127.0.0.1 --port 25924 --label neo1204-timeout --scenario timeout
node "$m\client\neo-raw43-1204.js"        --port 25924 --label neo1204-void
node "$m\client\neo-hardening-1204.js"    --port 25924 --outDir "$m\results\ux" --logDir "$m\logs\ux"
# 测完恢复默认：isolationMode=lockdown, chatReminderDisplay=title, chatReminderIntervalSeconds=10, authTimeoutSeconds=60 + reload
# 停服：java -cp "$m\rcon" Rcon 127.0.0.1 25925 <rcon口令> stop
```

---

## 10. 证据清单

**入库（本仓库 `docs/evidence/`）**：

- `raw-full-23of23.json`、`command-main-26of26.json`、`raw40-title-24of24.json`、`raw38-chat-13of13.json`、`raw0-interval0-3of3.json`、`command-fail3-8of8.json`、`command-timeout-4of4.json`、`raw43-void-22of22.json`、`hardening-22of22.json`（raw/命令 E2E 结果，密码/密文已由 harness 脱敏；测试用户名均为一次性随机名）。
- `config-defaults.json`（fresh 生成的 1.20.4-NeoForge 默认配置）。
- `server-startup.txt`（真实 NeoForge 20.4.253 服务端启动摘录）。
- `db-check.txt`（SQLite 表/哈希/WAL/明文扫描摘要）。
- `static-checks.txt`（产物 SHA/字节码/JAR 形状/i18n/文档校验汇总）。

**仅 scratch（`D:\Project\UniLogin-scratch\impl-1204-neoforge\`，不入库）**：

- 构建日志：`probe-build1.log`、`build1.log`、`build3.log`、`build4.log`（在线失败：代理不可达）、`build5.log`（离线失败：动态 log4j 未固定）、`build6.log`（固定后首次离线成功）、`build7.log`（最终 clean build）。
- 服务端：`server\`（安装好的 NeoForge 20.4.253 专用服、`mods\` 最终 jar、`config\unilogin\`、`world\`、`logs\stdout-*.log`/`stderr-*.log`/`latest.log`/`unilogin-audit.log`）、`server-install\install.log`。
- raw 脚本与结果：`client\neo-*.js`（9 个按 §6.1 适配的 1.20.4 harness + `probe-neo1204.js`）、`client\raw*-result-*.json`、`client\*.log`、`results\*.json`、`results\ux\*.json`、`logs\*.out`（含 `final-*`、`final-hardening.out`）。
- 工具：`Rcon.java`/`rcon\`、`setcfg.js`、`i18ncheck.js`、`dbcheck.py`、`restart-server.ps1`、`run-final-suite.ps1`、`final-suite-summary.json`。
- 构建探针：`probe\`（MDG 2.0.151 + NeoForge 20.4.253 最小工程）；NeoForge 源码解包 `src-20.4\`（API 核对用）。

**契约/验收文档**：`docs/contracts/`（main 基线副本）、`docs/UX_STANDARD.md`、`docs/acceptance/FIRST_BATCH.md`、`CONTRACT.md`、`README.md`。

---

## 11. 提交与分支状态

- 分支：`1.20.4-NeoForge`，**orphan**（无共同父提交；无 merge/rebase/cherry-pick），`origin` 已推送；作者/提交者 `Codfish789 <codfish@codfish.top>`。
- 提交序列：
  1. `9d20abe` `feat(neoforge): port UniLogin to NeoForge 20.4 with unified UX standard`（工具链探针通过后：源码/构建/文档基线/103 tests）
  2. 本轮收尾提交（`git log` 顶部；本文件所在提交）：`fix(neoforge)`/`docs(verification)` 系列 —— 见 `git log --oneline`：
     - `McText` 改用 `ChatFormatting` 命名色（aqua/gray/dark_gray/gold，倒计时 gold+bold），对齐 1.20.4-Fabric/Forge 副标题与 raw40 断言；标题渐变仍用 RGB；
     - `NetworkHandler` 初始 Challenge 的 pending/补发（`flushPending`，tick 驱动，5s TTL）+ `isConnected` 闸门（避免向未协商客户端每 tick 刷 WARN）；
     - `AuthManager` 认证中保留 title，认证成功后先 `onAuthenticated`（含 void respawn）再 `clearTitle`（raw43 时序）；
     - 新增 `core/LoginGuard.java` + 通用 `mixin/ServerGamePacketListenerImplMixin`（锁定 Tab 抑制）+ `mixin/ServerLoginPacketListenerImplMixin`（预 Play 防顶号）+ `unilogin.mixins.json` + `mods.toml` 注册 + `MixinWiringTest` 扩展（105 tests）；
     - `build.gradle` 固定 log4j 2.19.0（离线可复现）；
     - `docs/VERIFICATION.md` 全面重写为 1.20.4-NeoForge 实际证据；`README.md`/`CONTRACT.md` 更新；`docs/evidence/` 入库。
- 工作树应保持干净：`build/`、`.gradle/`、`run/`、`logs/`、`*.db*`、`config/unilogin/` 均由 `.gitignore` 排除；无凭据/测试数据库/日志入库（`docs/evidence/` 仅脱敏结果 JSON/文本）。

---

## 12. 2026-12-25 新标准 retrofit：默认 void + 硬冻结、actionbar、0 泄漏与锁定态信息过滤（当前最终状态）

> 本节为**当前最终状态**，取代 §1–§11 中与之冲突的旧默认/旧行为（旧：`isolationMode` 默认 `lockdown`、倒计时在副标题、聊天命令认证前发 `Verifying...`、i18n 166 键、旧 145 项 E2E 数字）。`docs/UX_STANDARD.md` 副本 = `main` 最新（2026-12-25 修订）；`docs/contracts/` 7 文件与 `main` 0 差异；`LICENSE` 一致。参考实现：`1.20.1-NeoForge` 最终 `a48ef11`（同架构），并按 1.20.4 真实 API 逐项适配。

### 12.1 实现

**默认 void + 非法回退（`core/Config.java`、`ConfigLoader.java`、`isolation/IsolationPolicy.java`）**
- `Config.isolationMode` 与 `DEFAULT_JSON` 默认 `"void"`；`normalizeMode` 仅显式 `lockdown` 保留 lockdown；缺失/空/非字符串/非法均归一为 `void`（非法值 `p.bad("protocol.isolationMode")` 记 WARN 并进入 invalid 报告）；`effectiveMode` 仍保留 `void` 与 `safeSpawn`/`inventoryBackup` 冲突 → lockdown 的严格回退；`voidUsable` 判定维度加载。
- 重写 `core/client/ReminderStyle.java`：`ACTIONBAR_REFRESH_MS=1000`（20 tick）、`remainingAttemptsForDisplay`（未知 0xFF / 负数 → 0）、`refreshTitleOnLocaleChange`、`remainingSeconds`、`TITLE_STAY_TICKS` 常驻；副标题模板不再含 `{seconds}`。

**actionbar + 命令副标题 + 167 键（`core/AuthManager.java`、`ReminderStyle`、10 语种 i18n）**
- 每秒 actionbar：`unilogin.reminder.actionbar`（en `&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}`；zh `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}`）；真实剩余次数仅 LOGIN 且服务端给出时显示，REGISTER/未知不显示数字（`remainingAttemptsForDisplay`）。副标题仅命令：`/register <密码> <确认密码>` / `/login <密码>`（命令 aqua bold、参数 gray）→ 10 语种 167 键，色 run 单测覆盖（label gray / 数字 gold bold / `·` dark gray）。
- `tickSession`：秒数或真实 attempts 变化立即刷新 actionbar（不等待 20 tick）；`tickReminders` 改调 `sendTitleActionbarRefresh`；`sendPersistentTitleStart` 发 title+subtitle+actionbar；`clearTitle` 发 `ClientboundClearTitlesPacket(true)` + 空 `ClientboundSetActionBarTextPacket`；locale 变化全组刷新（不重发 guide）。
- 迟到 locale 改为**事件驱动**：`ServerGamePacketListenerImplMixin.handleClientInformation` RETURN → `onClientInformation` → `refreshLocale`；**移除**旧的每 20 tick 轮询（轮询会用 raw/nohello 客户端的默认 `en_us` settings 覆盖 ClientHello 的 `zh_cn`，导致 hello-zh 首帧后被英文覆盖；raw69-zh 首次实测 8 项失败）。
- 聊天命令 `/login`、`/register` 不再发送 `unilogin.chat.wait`（"Verifying, please wait..."）中间行，只留单条绿色确认或本地化失败文案（与 1.20.1/1.21.1 Fabric 最终行为一致；否则 raw69-zh 的精确文案条数断言失败）。

**默认硬冻结 + look-only（`core/Protection.java`、`mixin/ServerGamePacketListenerImplMixin.java`、`client/ClientBootstrap.java`）**
- `handleMovePlayer`：`hasPosition` → 取消 + `onLockedMove`；否则（look / onGround-only 包）放行并 `onLockedLook` 同步锚点 yaw/pitch（相机保留，无 snap）。
- `onLockedMove`：void（`movementFrozen=true`）与显式 lockdown 均**立即** `p.connection.teleport(anchor, 包内 yaw/pitch)`（无 250ms 节流、无 idle 纠正 spam），清 velocity/fall/onGround；`movedBeyond` 用 `VOID_MOVE_EPSILON`；不改锚点位置、保留最新 look。显式 lockdown 原先取消移动包但无立即 snap（服务器位置不变 → tick 无法发现漂移）→ 本轮改为同样立即修正（raw 实测客户端收到 `position` 回锚）。
- `Protection` 按参考重写：`enforce` 每 tick（`VOID_MOVE_EPSILON`）、`onLockedLook`、`onLockedMove`、`allowTravel`、`enterVoidIsolation`、`restoreFromVoid`、`rescueStaleVoid`、默认 void（lockdown 回退）、全维度事件锁定（交互/攻击/使用/拾取/骑乘/丢弃/容器/伤害/饥饿/氧气/传送门/聊天/命令白名单等）；保留本分支 `NetworkHandler.flushPending/clearPending` 与 1.20.4 事件签名（`RightClickBlock`/`RightClickItem`/`LeftClickBlock`、`PlayerContainerEvent.Open → closeContainer`、`NbtAccounter.unlimitedHeap()`、`BlockResync`）。
- 客户端 `ClientBootstrap` 新增 `MovementInputUpdateEvent` 处理器（1.20.4 `LocalPlayer.aiStep` 在 `Input.tick` 之后触发）：`isInteractionLocked()` 时清零 `Input` 字段、`setDeltaMovement(ZERO)`、`setSprinting(false)`、复位 fallDistance。

**C2S deny-by-default 42 项 + 8 项 allow（`mixin/ServerGamePacketListenerImplMixin.java`、`isolation/IsolationSecurityPolicy.java`）**
- 42 个 handler 全部 `@Inject(HEAD, cancellable)` + 临时 allow 标记：`ServerboundTeleportToEntityPacket`（1.20.4 对应 Fabric SpectatorTeleport P0）、`ServerboundMovePlayerPacket`、`PlayerInput`、`MoveVehicle`、`PlayerAbilities`、`PlayerAction`、`UseItemOn/UseItem`、`Interact`、`ContainerClick/ButtonClick/Close`、`SetCreativeModeSlot`、`PickItem`、`RecipeBookSeenRecipe/ChangeSettings`、`PlaceRecipe`、`SeenAdvancements`、`SetCommandBlock`、`SetCommandMinecart`、`RenameItem`、`SetBeaconPacket`、`SetStructureBlock`、`SetJigsawBlock`、`JigsawGenerate`、`SelectTrade`、`EditBook`、`EntityTagQuery`、`BlockEntityTagQuery`、`PaddleBoat`、`SetCarriedItem`、`ChatAck`、`Swing`、`ClientCommand`、`SignUpdate`、`ChangeDifficulty`、`LockDifficulty`、`ChatSessionUpdate`，以及 1.20.4 新增 `ContainerSlotStateChanged`、`ConfigurationAcknowledged`、`PingRequest`；`ClientInformation` 放行（locale 钩子）；`KeepAlive` 由公共父类处理。`handleMovePlayer` 取消前记录 `changesPosition`；异常路径保守取消（避免失败时放行）。
- 8 项 allow（单测断言与 deny 互斥）：`AcceptTeleportation`、`Chat`、`ChatCommand`、`ClientInformation`、`CustomPayload`、`KeepAlive`、`CommandSuggestion`（锁定态由独立 Tab 守卫静默丢弃）、`ChunkBatchReceived`。
- 1.20.4 与 1.20.1 差异：`ServerboundPongPacket` / `ServerboundResourcePackPacket` 位于公共包且在 `ServerCommonPacketListenerImpl` 处理（不在 game 包 deny 集）；`send` 也在 `ServerCommonPacketListenerImpl`，故出站过滤放在新 `ServerCommonPacketListenerImplMixin`。策略集合中 42 DENY + 8 ALLOW 全部在 1.20.4 源码中找到同名类（脚本核对，0 缺失）；`PRE_VOID_S2C_ALLOW` 为说明性样本（`ClientboundResourcePackPacket` 等 common 包包由类前缀规则天然放行，不依赖该字符串集）。

**pre-void 出站闸门 + 0 泄漏（`mixin/ServerCommonPacketListenerImplMixin.java`、`isolation/LockedPacketFilter.java`）**
- `send(Packet, PacketSendListener)` HEAD：对 play 阶段 `ServerGamePacketListenerImpl` 的玩家，pre-void 窗口（连接创建 → void respawn 之后）丢弃 game 包白名单外的一切（chunk/light/block/entity/particle/sound/map/worldborder/position/respawn/spawn/chunk center…）；common 包（keep-alive/ping/custom payload/disconnect）原样通过；由 `isIsolationListSyncBypass` 供认证后 resync/logout 清除绕过。
- **1.20.4 专属修复**：1.20.2+ `PlayerChunkSender` 的 `ClientboundChunkBatchStart/Finished` 流控帧必须在 pre-void 放行；否则批次被丢弃后客户端永不 ack，`unacknowledgedBatches=max(1)` 卡死，**返回玩家进 void 后收不到任何 chunk**（raw76 首次实测 `voidChunksAfterVoid=0`；放行两帧后 void chunk 恢复（109 个），raw76 17/17）。
- 锁定态信息过滤：`ClientboundPlayerInfoUpdatePacket` 重写为仅自己（仅保留自己的 entry），`ClientboundPlayerInfoRemovePacket` 去掉其他 UUID；`ClientboundBossEventPacket`、他人聊天/命令建议/`PlayerCombatKill`、`TabList`、`SetDisplayObjective/SetObjective/SetScore`、`SetPlayerTeam` 丢弃；原生 "X joined/left the game" system chat 抑制。
- 认证后 `resyncPlayerListAfterAuth`（全员 player info）+ `resyncScoreboardAndBossBarsAfterAuth`（team/objective/display/score/bossbar 全量恢复）；`hideOtherPlayersInList` + `clearScoreboardTeamBossBarForLocked`（`/logout` 时移除 team、重置 score、移除 objective、清 19 个 display slot、viewer BossBar remove；服务端真值不动）；`onDisconnect` HEAD 先恢复 void / 清 title；`onPlayerLogout` / `cleanupSession` 同步清理标记；`onServerStopping` 先恢复 void；`relockAfterLogout` 清标记再隔离。

**别名 / 命令注册修复（`core/UniLoginCommands.java`、`core/AuthManager.java`）**
- 1.20.4 实测：Brigadier redirect 根节点（`literal(alias).redirect(loginRoot)`）在无参数 `/l`、`/reg` 时无法执行目标根命令 → `command.unknown.command`。改为 `registerNamed(d, alias, kind)` 注册**真实根命令**（与 Fabric 最终实现同构：相同 executes + greedy `args` 节点），`/l` 无参正常 usage、带参正常登录。
- 别名在 `RegisterCommandsEvent` 与 server 首 tick 各同步一次（`AuthManager.tick` 的 `aliasSyncDone`，覆盖 auth/config 尚未就绪的注册时机）；`/unilogin reload` 仍调用 `syncAliases` 重建；不覆盖 vanilla/其他 mod 已有根命令、canonical 根名不重复注册；`syncAliases` 先移除旧别名。

**其它**：`BlockResync` 新增（锁定破坏/交互取消后回发真实方块状态 + 背包同步）；`tests` 新增 `IsolationSecurityPolicyTest` 3 项、`MixinWiringTest` 8 项（3 个 config mixin、42 handler 名与策略集合字节码一致性、客户端 MovementInput 事件检查）、`UxStandardTest` 15 项按新标准重写（actionbar runs、lockdown/void 语义、非法回退 void、167 键）、`ConfigI18nTest` 166→167 更新。

### 12.2 自动化测试（实际执行）

`cd D:\Project\UniLogin-worktrees\1.20.4-NeoForge; $env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; .\gradlew.bat --offline clean build --no-build-cache` → `BUILD SUCCESSFUL in 26s`；`build/test-results/test`：**110 tests / 12 suites / 0 failures / 0 errors / 0 skipped**（`ApiContractTest 7`、`AuditLogTest 6`、`AuthLogicFlowTest 15`、`ConfigI18nTest 11`、`IsolationSecurityPolicyTest 3`、`CryptoKatTest 12`、`DeadlinePolicyTest 3`、`MixinWiringTest 8`、`PasswordHasherTest 7`、`ProtocolVectorTest 13`、`StorageTest 10`、`UxStandardTest 15`）。i18n 10 语种 × 167 键 0 差异（`i18ncheck.js`）；`Thread.sleep`/`LockSupport.park` 0 处；`docs/contracts/*` main 哈希 0 差异、`docs/UX_STANDARD.md`/`acceptance/FIRST_BATCH.md`/`LICENSE` 与 main 一致。

### 12.3 最终产物

- `build/libs/UniLogin-1.0.0-1.20.4-NeoForge.jar`：**23,865,342 B**，SHA-256 `71bff7fcefb74324ef560e3bff130f14187c74753e91425261ff983b760cc06b`；Java 17 / major 61（`UniLoginMod`、`ClientBootstrap`、`ServerCommonPacketListenerImplMixin` 抽检 61）。
- JAR 4910 entries；`net/minecraft`=0、`net/neoforged`=0、`com/mojang`=0、`org/spongepowered`=0；项目类 128；无 refmap（1.20.4 Mojang 名）；`unilogin.mixins.json` 3 个 server 通用 mixin；client config 仍 2 个 client-only mixin。

### 12.4 真实 Dedicated Server E2E（最终 jar；NeoForge 20.4.253 / Java 17 / port 25924 / RCON 25925 / minecraft-protocol 1.68.0 / protocol 765）

> 全部在 `build/libs/UniLogin-1.0.0-1.20.4-NeoForge.jar`（上述 SHA）上执行；`run-final-suite.ps1` 顺序执行并记录于 `logs/final/summary.txt`（摘要入库 `docs/evidence/retro-final-suite-summary.txt`）。均为 **raw 协议客户端**（无 UniLogin 客户端 Mod），账号为一次性随机名；`neo-raw69/73/76/81/82/97` 由 1.21.1-Fabric 同任务探针按 1.20.4 端口/version 适配 + adhoc `minecraft:register`；`probe-lockdown.js`、`probe-ghost.js` 为本轮新写。

| 套件 | 结果 |
| --- | --- |
| raw73 default void 硬冻结/look/回锚/register/logout/login | **16/16** |
| raw76 join→void 0 泄漏 + P0 spectate 单发/30 连发 + 全流程 | **17/17** |
| raw69 actionbar/title/attempts/失败次数/踢出清理 | **28/28** |
| raw69-zh nohello 迟到 zh / 切 en / hello-zh 首帧 / 失败 attempts=2 | **27/27** |
| raw81 防顶号 + `/l /reg /cp /ul` 别名 | **16/16** |
| raw82 锁定态 player list/元信息过滤与认证/登出 resync | **8/8** |
| raw97 Team/Scoreboard/BossBar 有状态清除与恢复（RCON 真值） | **10/10** |
| probe-ghost 锁定破坏拒绝 + block resync + 认证后可破坏 | **5/5** |
| raw full（协议/加密向量/Attempts/轮换/注册登录） | **23/23** |
| command main（聊天命令全流程） | **26/26** |
| fail3（第 3 次失败 KICK(25)） | **8/8** |
| hardening（锁定 Tab 静默 + 预 Play 防顶号） | **22/22** |
| authTimeout=10 timeout | **4/4** |
| raw38 chat 显示模式（10s 单行、无 title、认证停止；peaceful 避免无关怪物死亡消息） | **13/13** |
| raw-interval0（interval=0 仅初始 guide、无 title/actionbar/周期 chat） | **4/4** |
| probe-lockdown（显式 lockdown：不进入 void、title/actionbar、移动立即回拉、破坏拒绝+resync、player_info 不过滤、register 无 respawn、logout 留原地） | **9/9** |
| **合计** | **236/236 checks，16 suites，0 failures** |

**关键断言（raw 实测）**
- **默认 void（raw73 16/16）**：新配置默认 `isolationMode:"void"`；新玩家 `RESPAWN unilogin:void gm=3` 于 grid 点 (y=100，x/z 均为 `…​.5` 且 512 网格)；首帧 title `[ Register ]`、subtitle `/register <password> <confirm>`、actionbar `Time left: 58s · Attempts left: 3`；只发 look-only 包 → 无 position snap、相机保留；发移动包（普通/连续 6 次/大幅）→ **立即** position 回锚（保留 yaw/pitch，最新相机不回跳），无 idle 纠正 spam，actionbar 持续每秒 tick；`/register` → respawn 主世界 gm=0 回原位置、清 title/actionbar、单条绿字；认证后移动 0 次纠正且被服务端接受；`/logout` → 回同 void 锚点、gm=3、冻结、`[ Login ]`/`/login <password>` 组；再 `/login` → 回登出前移动后的主世界位置并继续可移动。
- **0 泄漏 + P0 spectate（raw76 17/17）**：全新加入与**已注册返回者**在 void respawn 前 **overworld chunks=0 / spawns=0 / positions=0 / respawns=0、total positions before void=0**（登录包中的 `loginDim=minecraft:overworld` 属协议必需，无世界数据）；进 void 后 109+ void chunks、title/actionbar 正常；锁定 spectator 发 `ServerboundTeleportToEntityPacket` 单发与 30 连发 → 0 overworld chunk/spawn/position/respawn 泄漏、dim 仍 void、锚点不变、未踢；其它危险 C2S（`ServerboundPlayerActionPacket`/`ServerboundUseItemOnPacket`/`ServerboundContainerClickPacket` 等）被拒且无泄漏/无踢；register→主世界 gm0、认证后移动通过；logout→void 同锚冻结；login→回移动后位置；返回者完整重放。
- **actionbar/attempts/踢出（raw69 28/28）**：title/subtitle/actionbar 首帧、每秒 actionbar 更新（秒递减、attempts 真实）、`/login` 错误 3→2→1 且 actionbar attempts 同步、第 3 次失败 KICK(25) + 先 ClearTitles+空 actionbar、重连清残、成功登录清 title/actionbar、logout 回 `[ Login ]` 等；步骤时间型进度断言均满足。
- **i18n/迟到 locale（raw69-zh 27/27）**：nohello 默认英文→迟到 ClientSettings `zh_cn` 整组切中文（title `[ 注册 ]`/`[ 登录 ]`、命令副标题中文、actionbar `剩余时间：… 秒 · 剩余次数：…`）且不重发 guide、不清 title、不加 fade；切回 `en_us` 全组回英文；中文失败 `attempts=2` 在 actionbar 保持真实；`ClientHello(locale=zh_cn)` 首帧即中文（**只 1 个 title/subtitle**，无英文闪现）、actionbar 全中文每秒更新、guide 仅 1 条。
- **防顶号 + 别名（raw81 16/16）**：锁定态同 UUID 顶号被预 Play 拒绝（原会话继续）；`/l` 无参锁定→usage（不再 unknown）、`/l <pw>` 登录、`/reg <pw> <pw>` 注册成功、`/cp <old> <new>` 改密后 `/l` 新密码、`/ul` 非 OP 认证后得到权限提示（不再 unknown）；`/ul` 锁定态得到“cannot use this command before logging in.”。
- **状态信息（raw82 8/8）**：锁定 A 仅收到 self player_info；B 加入/离开无 A 可见的 name/chat/player_info；C 加入不泄漏；认证后玩家列表恢复（含 B）；`/logout` 收到 B 的 player_remove 且后续 B 信息不达；重锁后 D 不泄漏；再 `/login` 列表恢复。
- **有状态元数据（raw97 10/10）**：锁定初始 0 条 Team/Scoreboard/BossBar 包（RCON 已在服务端建好 team/objective/sidebar/bossbar 后仍过滤）；`/register` 后收到 team add、objective add、sidebar display、score=7、bossbar add；`/logout` 后收到 team remove、score resets、objective remove、display clear、bossbar remove（服务端真值不变）；锁定期 RCON 改 score/颜色 → 0 新包；`/login` 后再逐项恢复；三轮 logout/login 一致。
- **ghost（5/5）**：void 锁定玩家对身旁真实 stone 发 `block_dig` START+STOP → 服务端 `execute if block … minecraft:stone` 仍 `Test passed`（未破坏），客户端收到该位置 `block_change`（stone state，非 air）的 BlockResync（above/below 一并回同步）；`/register` 回主世界 survival 后对脚下方块 START+STOP → 服务端变 air（`Test passed`）→ 认证后真实破坏持久化。先前失败仅探针缺 `execute in unilogin:void`（默认 RCON 在 overworld 执行），修正后 5/5。
- **显式 lockdown（9/9）**：配置 lockdown 后登录→无 `unilogin:void` respawn、dim 主世界；title `[ Register ]`、命令副标题、actionbar 正常；锁定移动 → 立即 `position` 回锚（本轮修复后）；锁定破坏 → 服务端 stone 未被改且 client 收到 `block_change` resync；锁定态 **player_info 不过滤**（A 能看到 B，legacy visible）；`/register` → 绿字、无 respawn（不换维度）、ClearTitles+空 actionbar；认证后移动被服务端接受（RCON `data get entity … Pos` 命中新位置，0 纠正包）；`/logout` 留主世界、无 respawn、重现 `[ Login ]` + actionbar、单条 Logged out。
- **旧协议全流程**：raw full 23/23、command main 26/26、fail3 8/8、timeout 4/4（authTimeout=10，KICK 文案含 10s、elapsed≈10.1s）、chat 13/13（title=chat 无 title/subtitle、10s 单行、认证停止）、interval0 4/4（仅 1 条初始 guide、无 title/actionbar/周期 chat）、hardening 22/22（锁定 Tab 0 响应、认证后正常、防顶号不踢旧会话）。

### 12.5 本轮 E2E 发现并修复的 1.20.4 真实问题（如实记录）

1. **chunk batch 流控死锁**（raw76 首次 16/17，`a2_returning_join_void_title_actionbar` 的 `voidChunksAfterVoid=0`）：pre-void 过滤把 `ClientboundChunkBatchStart/Finished` 一并丢弃 → 返回玩家批次不 ack、`unacknowledgedBatches` 卡死 → void 无 chunk。修复：把 Start/Finished 加入 `LockedPacketFilter.PRE_VOID_ALLOW`（不含世界数据）；raw76 17/17。
2. **别名 redirect 无参失效**（raw81 首次 14/16，`/l`、`/ul` unknown）：Brigadier redirect 到根节点不能执行目标无参 usage；改为真实根命令 + 首 tick sync；raw81 16/16。
3. **lazy locale 轮询覆盖 ClientHello locale**（raw69-zh 首次 19/27）：移除 20-tick 轮询、改为 `handleClientInformation` 事件刷新后 27/27。
4. **`Verifying...` 中间行破坏精确文案计数**（raw69-zh 首次 19/27 的多项 `uni(rec).length` 断言）：去掉两条 `chat.wait` 后 27/27。
5. **显式 lockdown 移动无立即纠正**（`onLockedMove` 对 lockdown 早返回，取消包后服务器位置不变 → tick 永不触发 drift）：改为两种模式都立即 `connection.teleport`；lockdown 探针 9/9。
6. **探针侧问题（非产品缺陷，如实记录）**：raw97 最初 `c.write('chat_command', {command})` 缺少 1.20.4 `LastSeenMessages.Update` 字段被原版静默丢弃 → 改用 `c.chat()`；随后手动回 `keep_alive` 与库自带 keepalive 插件重复回包 → 原版 `handleKeepAlive` 的 else 分支 `disconnect(timeout)`（重复/非预期 keepalive 踢出是原版行为）→ 去掉手动回复；`data get block` 只读 block entity → 改 `execute if block`；RCON `setblock` 默认 overworld → void 内方块需 `execute in unilogin:void run …`；raw38 的 `reminders_stop_after_auth` 曾因无关 `death.attack.mob` 系统消息被计入 chat → 该轮 `difficulty peaceful` 重跑 13/13；adhoc 注册若挂在客户端 `on('login')` 立即写 `custom_payload`，偶尔在服务器仍处于 login 状态时到达 → 原版 `ServerLoginPacketListenerImpl` 报 `DecoderException` 断开（产品正确拒绝），探针改为延迟 250/800ms 写，之后全部稳定通过。
7. 更早的探针/中间失败（非最终状态）：raw97 首跑 4/10、lockdown 首跑 6/9（含探针 `data get block`/`empty` 判定问题与一次 login 竞态）均已查明并在最终套件中通过；最终套件为全 PASS（上表）。所有失败运行日志保留于 scratch `logs/`（`retro-*.out`、`logs/retro97/`、`logs/retro-lockdown/` 等）不删除，便于复查。

### 12.6 未验证 / 限制（诚实）

- **真实 Minecraft 1.20.4 NeoForge 客户端未运行**（无 CUA/客户端机器人可用）：GUI 渲染/眼睛按钮/854×480 布局、title/subtitle/actionbar 的实际画面、客户端 `MovementInputUpdateEvent` 冻结（`maxDev=0.00`）、本地攻击/交互/ghost 预测拦截均只有编译 + 静态接线单测（`MixinWiringTest`）+ 事件位置源码核对，**UNVERIFIED**。
- 跨加载器实机互连（1.20.4 Forge/Fabric）与共享 DB、外部 MySQL/MariaDB/PostgreSQL、TrueUUID/正版、非回环 IP 限流、`pending_restore`/`safeSpawn`/`inventoryBackup` 组合、硬杀后 stale void 恢复、跨自定义维度等仍 **UNVERIFIED**（同 §8；本轮未改变）。
- raw97 只覆盖 1 team / 1 objective / 1 bossbar / A+B 两玩家；raw82 为 A/B/C/D player-info；多玩家大规模并发未压测。ghost 探针只覆盖 locked 破坏 + 认证后破坏；锁定态 `use_item_on`/`block_place`/container click 的 `BlockResync` 分支未单独 raw 实测（代码路径 + 交互取消单测之外）。
- 显式 lockdown 移动回拉与 void 共用立即 teleport 纠正（本轮起）；`PlayerInfoUpdate` 重写逻辑对 entries 的边界（多 entries/空 entries）由 raw82 实际路径覆盖，但未做大规模校验。
- 专用服 world/DB 为多轮累积的 scratch 状态（账号随机一次性）；证据 JSON 均脱敏、无明文口令；真实客户端字体/彩色渲染仍属未验证。

### 12.7 复现（本轮实际脚本）

```powershell
# 构建 + 测试（离线可复现）
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.20.4-NeoForge
.\gradlew.bat --offline clean build --no-build-cache

# E2E：先停旧服；脚本内含 restart-server.ps1（复制新 jar）、setcfg.js + RCON reload、各探针与配置恢复
& 'D:\Project\UniLogin-scratch\impl-1204-neoforge\run-final-suite.ps1'
```
- `run-final-suite.ps1` 依赖 scratch `server\`（NeoForge 20.4.253 安装、port 25924、RCON 25925、eula=true、flat、offline-mode、allow-flight=true、spawn-protection=0）、`client\retro\neo-*.js`、`probe-lockdown.js`、`probe-ghost.js`、`client\neo-*.js`（旧 full/command/hardening）、`rcon\Rcon.java`、`setcfg.js`、`restart-server.ps1`；测试口令均为一次性本地值，证据 JSON 已脱敏（不含明文）。
- 手工最小复现：把最终 jar 放 `server\mods\`，删除 `server\config\unilogin` 后启动 → 新生成默认 `isolationMode:"void"`；`node client\retro\neo-raw73.js --port 25924` 等单探针（每探针自带 RCON 配置前提：raw97 需 TASK97_* 环境变量、raw38/interval0/lockdown 需先 setcfg+reload）。

### 12.8 证据清单（本轮，`docs/evidence/`）

- `retro-final-suite-summary.txt`（final suite 摘要：16 套件结果 + 方案）
- `retro-raw73-default-void-freeze.json`、`retro-raw76-join-spectate-leak.json`、`retro-raw69-actionbar-title-attempts.json`、`retro-raw69-zh-late-locale-nohello.json`、`retro-raw81-dup-alias.json`、`retro-raw82-stateful-meta.json`、`retro-raw97-logout-metadata-clear.json`、`retro-ghost-resync.json`、`retro-lockdown.json`
- `raw-full-23of23.json`、`command-main-26of26.json`、`command-fail3-8of8.json`、`command-timeout-4of4.json`、`raw38-chat-13of13.json`、`raw0-interval0-4of4.json`、`hardening-22of22.json`（均在最终 jar 上重跑并替换）
- `config-defaults.json`（fresh 默认配置，`isolationMode:"void"`、10/title/60 等）
- `server-startup.txt`（最终 jar 启动摘录：3 个 server mixin 加载无错、默认配置生成、core started）
- `static-checks.txt`（最终 jar 大小/SHA/entries/major/i18n/测试/文档哈希）
- `db-check.txt`（SQLite 表/schema/哈希格式/无明文测试口令）
- 旧标准证据 `raw40-title-24of24.json`、`raw43-void-22of22.json`、`raw0-interval0-3of3.json` 已从 `docs/evidence/` 删除（断言描述已被新标准取代；旧运行记录仍在 scratch 日志中）。

---

## 13. 2026-12-26 hotfix：事件可取消性 / 怪物 targeting 审计（task-122 同类检查；当前最终状态）

> 起因：1.8.9-Forge 真客户端 P0（`ForgeEvents.onTarget` 对非 `@Cancelable` 的 `LivingSetAttackTargetEvent` 调 `setCanceled(true)` → `IllegalArgumentException: Attempted to cancel a uncancelable event` → 整服崩溃），以及 1.16.5-Forge 客户端对非 `@Cancelable` 的 `PlayerInteractEvent$LeftClickEmpty/$RightClickEmpty` 取消。lead 要求审计 1.20.1/1.20.2/1.20.4 NeoForge 全部 `setCanceled(true)`。**1.20.4-NeoForge 审计后需修的是怪物 targeting 路径（见下），非取消性事件本身无同类缺陷。**

### 13.1 审计方法与矩阵（`docs/evidence/hotfix-1204-event-cancelability-audit.txt`）

- 工具：scratch `audit-cancelable.js` 读取三分支 `core/Protection.java` 全部 `.setCanceled(` 代码行（去注释），映射到事件类后对**已发布的 NeoForge universal jar** 执行 `javap -v`；NeoForge 20.2/20.4 的可取消判据为类声明 `implements net.neoforged.bus.api.ICancellableEvent`。
- **1.20.4-NeoForge 结果：所有被取消的事件均为 `ICancellableEvent`**（19 个代码点：`EntityTravelToDimensionEvent`、`ServerChatEvent`、`CommandEvent`、`PlayerInteractEvent$RightClickBlock/RightClickItem/LeftClickBlock/EntityInteract/EntityInteractSpecific`、`AttackEntityEvent`、`LivingAttackEvent`、`LivingHurtEvent`、`LivingDamageEvent`、`LivingChangeTargetEvent`（仅 BEHAVIOR_TARGET 分支）、`EntityMountEvent`、`BlockEvent$BreakEvent`、`BlockEvent$EntityPlaceEvent`、`ItemTossEvent`、`EntityItemPickupEvent`、`PlayerSetSpawnEvent`）。
- 不可取消事件固定检查：`PlayerContainerEvent$Open` **不是** `ICancellableEvent`（本分支 `onContainerOpen` 用 `p.closeContainer()`，从不 `setCanceled`）；客户端包（`client/*.java`）`.setCanceled(` 0 处：`ClientBootstrap` 的 4 个 `@SubscribeEvent` 只做 `MovementInputUpdateEvent` 输入清零与 `ClientTickEvent`/`ClientPlayerNetworkEvent` 状态维护，客户端不存在事件取消（因此无 1.16.5 的 empty-click 崩溃面；`Protection` 也只在服务端注册）。

### 13.2 发现并修复：`LivingChangeTargetEvent` 的 BEHAVIOR_TARGET 分支（潜在 NPE）+ 已获得目标清除

1. **`StartAttacking` 路径 NPE 隐患（静态证实）**：NeoForge 20.4.253 的 vanilla 补丁（userdev `patches/net/minecraft/world/entity/ai/behavior/StartAttacking.java.patch`）在 `LivingChangeTargetEvent` 后执行
   `if (changeTargetEvent.isCanceled()) return false; p_258778_.set(changeTargetEvent.getNewTarget());`；
   而 `MemoryAccessor#set` 实现为 `brain.setMemory(type, Optional.of(value))`（`Optional.of(null)` 抛 NPE）。旧实现 `onTarget` 对所有 target type 一律 `setNewTarget(null)`：`MOB_TARGET`（`Mob#setTarget`）正确，但 `BEHAVIOR_TARGET`（Brain `StartAttacking`，zoglin/hoglin 等）会把 null 交给 `Optional.of` → 服务端线程 NPE。修复：`onTarget` 按 `event.getTargetType()` 分支——`BEHAVIOR_TARGET` → `event.setCanceled(true)`（`StartAttacking` 已检查 `isCanceled()` 并 `return false`，不写 memory）；其余（`MOB_TARGET`）→ `setNewTarget(null)`（`Mob#setTarget` 置空）。
2. **锁定时清除已获得的目标**：新增 `Protection.clearLockedTargets(ServerPlayer)`，在 `onLockStarted`（新会话锁定、`/logout` 重锁）调用：遍历 `server.getAllLevels()` 的 `getAllEntities()`，对 `Mob` 清除 `mob.getTarget()==player`（`setTarget(null)`）、Brain `MemoryModuleType.ATTACK_TARGET`（`eraseMemory`）、`getLastHurtByMob()==player`（`setLastHurtByMob(null)`）；逐实体 best-effort 不抛出。认证后该守卫随 `auth.isLocked` 失效，怪物可正常重新选目标（无需显式恢复）。
3. 未发现其它可取消性缺陷；`onTarget` 变更与 `clearLockedTargets` 不削弱既有保护（`onLivingAttack/LivingHurt/LivingDamage` 等仍取消锁定玩家的伤害/攻击事件）。

### 13.3 自动化测试与 hotfix 产物

- `gradlew.bat --offline build` → `BUILD SUCCESSFUL in 38s`；**110 tests / 12 suites / 0 failures**（测试类集不变；本分支 MDG 的 test compile classpath 不含 NeoForge 类，故可取消性以 javap 审计 + E2E 实证，未加 JUnit 反射测试）。
- hotfix jar：`build/libs/UniLogin-1.0.0-1.20.4-NeoForge.jar` **23,866,294 B**，SHA-256 `96d9b1ae00d61688ce253866a885cd491e8e5a6b67e51e5fc4ff314e7b7e7656`（旧 `71bff7fc…`）。

### 13.4 E2E（真实 NeoForge 20.4.253 服，显式 `isolationMode=lockdown`、`difficulty normal`、RCON 255 真值；`probe-target.js`，1.20.4 适配）

> 锁定时玩家留在主世界 SURVIVAL、可被怪物真实威胁（默认 void 模式下锁定玩家在空维度，怪物不可达）。证据：`docs/evidence/hotfix-1204-target-mob-9of9.json`、`probe-lockdown` 9/9（`docs/evidence/retro-lockdown.json` 同源脚本）。

| 检查 | 结果（新 hotfix jar） |
| --- | --- |
| locked 玩家留主世界、无 respawn | PASS |
| locked 僵尸 +5 格 3.2s | **不追不攻击**：minDist=5.0、health=20 |
| locked zoglin（Brain `StartAttacking`）+5 格 3.2s | **无 NPE、不获取目标**：entityAlive=true、minDist 5.2→14.8（远离）、health=20；服务端日志无 ERROR/Exception |
| `/register` 认证后僵尸 +3 格 | 正常获取并追击：minDist=0.59（3.0→0.59） |
| 认证后 zoglin +5 格 | 正常获取目标：minDist=1.31（3.78→1.31） |
| 认证中僵尸追击至 4.59 格时 `/logout` 重锁 | 已获得目标被清除：distAfter3s=**8.45**（不再接近），锁定态 health=20 |
| `/login` 再认证后新僵尸 +5 格 | 再次获取目标：minDist=0.53 |

- **旧 jar 对照（如实）**：旧 `71bff7fc…` 在本环境同样通过该行为探针（`target-old1204d.out` 9/9；旧 jar 无 `clearLockedTargets`，但 `/logout` 后僵尸亦停止接近并停在 ~4.4 格——vanilla 目标失效在该路径上生效，故本探针未在旧 jar 上动态复现出 NPE/持续追击）。`BEHAVIOR_TARGET` null-NPE 的判定基于上述补丁源码 + `MemoryAccessor#set` 字节码（`Optional.of`）静态证据；本次修复为对该路径的安全加固与确定性清除，不宣称已复现旧版崩溃。
- **harness 注意**：本轮 scratch 共享的 `minecraft-protocol 1.68.0` 副本带有本地 E2E 补丁，会在 configuration 阶段自动回 `pong`；raw 探针若再手工回一次 config ping 会产生**重复 pong**，NeoForge 20.4 的 `ServerConfigurationPacketListenerImpl.handlePong` 会再次 `runConfiguration()` → `EncoderException: Can't serialize unregistered packet`（实测，非 Mod 缺陷）。所有探针已移除手工 config pong（只保留库自动回复），并先做 warm-up 连接；`probe-target.js` 另给测试玩家 `resistance` 以免 authenticated zoglin 对照阶段把玩家打死影响后续阶段。
- **未验证**：BEHAVIOR_TARGET NPE 的真实旧版崩溃复现、真实客户端下怪物目标显示；不影响本次修复的正确性。

---

## 14. 2026-12-26 task-182：MoveGuard Netty 线程 + 未变 PosRot 双重加固（当前最终状态）

> **当前最终状态（以 §14 为准）**：clean build **118 tests / 13 suites / 0 failures**；最终 jar **23,868,467 B**，
> SHA-256 `cc72109fd93f6733b616d7ebaf40af013583400a9fbdca1739caf2fcc7257246`。§13 为 12-26 早前 hotfix，保留历史。

### 14.1 背景（P0 同源 sweep）

1.20.6-NeoForge task-167 真客户端根因：`ServerGamePacketListenerImplMixin.guardMovePlayer` 的 `@Inject(HEAD)` 在 **Netty 线程**
（vanilla `PacketUtils.ensureRunningOnSameThread` 之前）执行；`/logout`→void 时在途旧位置 MOVE 触发 `onLockedMove`→
`connection.teleport`，与服务线程 relock teleport 并发 `++awaitingTeleport`（lost update）→ 两个同 id
`ClientboundPlayerPositionPacket` → 客户端两次 `accept_teleportation` → 第二个命中 vanilla `handleAcceptTeleportPacket`
（`id==awaitingTeleport && awaitingPositionFromClient==null`）→ `Invalid move player packet received` 被踢。
1.21.11-NeoForge task-178 另发现同源第二缺陷：`onLockedMovePacket` 对**未变位置**的 PosRot 也 cancel+teleport →
teleport↔PosRot 紧密循环（18,832 move/60s）重置 yaw/pitch → 真鼠标 look 恒 0。本分支与 1.20.1/1.20.2/1.21.1 一并加固。

### 14.2 修复

- 新增纯策略 `core/isolation/MoveGuardPolicy`：`decide(locked, onServerThread)` → PASS / DEFER_TO_SERVER_THREAD / HANDLE_NOW；
  `shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`。`MoveGuardPolicyTest` **8 项**（线程矩阵 4 + 未变 PosRot / look-only /
  移动 / 锚点 eps 边界 4，并直接断言 `IsolationPolicy.movedBeyond` 的 eps 语义）。
- `guardMovePlayer`：`MoveGuardPolicy.decide(true, player.serverLevel().getServer().isSameThread()) != HANDLE_NOW` 时直接 return
  （Netty 线程不 cancel 不 teleport；vanilla `ensureRunningOnSameThread` 重调度到服务线程后守卫再执行才 cancel）。
  **仅当 `auth.onLockedMove(...)` 返回 true（位置真正 movedBeyond anchor）才 `ci.cancel()` + 回锚**；未变 PosRot / look-only：
  `onLockedMove` 先同步 anchor look 并返回 false → 不 cancel → 交 vanilla 应用 rotation。
- `Protection.onLockedMove` 改为 `boolean`（movedBeyond → teleport 返回 true；未变 → false）。`AuthManager.onLockedMove`
  透传 boolean；异常 fail-closed 返回 true（取消）。
- 其它 HEAD 注入线程审计：`handlePlayerAction` / `handleUseItemOn` / `handleUseItem` / `handleContainerClick` /
  `handleSetCreativeModeSlot` 这 5 个调用 `BlockResync.*`（读世界/发 resync）的 handler 加 same-thread defer（Netty 线程
  return 让 vanilla 重调度；服务线程再 cancel+resync）；其余 HEAD handler 仅 `ci.cancel()`（纯取消，Netty 线程安全）；
  `onClientInformation` @RETURN、`onDisconnect` HEAD、构造器均在服务线程。未改 wire/协议/Schema，无新增配置键。

### 14.3 验证

- `gradlew.bat build` → BUILD SUCCESSFUL；**118 tests / 13 suites / 0 fail**（原 110 + 8）。
- 最终 jar raw 回归（真 NeoForge 20.4.253 服，25924/25925）：`neo-raw73.js` **16/16**、`neo-raw69.js` **28/28**、
  `neo-raw97.js` **10/10** PASS（证据 `docs/evidence/task182-1204-raw*.json`）。
- ⚠️ **`neo-unilogin-e2e-1204.js`（full raw）与 `neo-command-e2e-1204.js --scenario main` 本轮 FAIL**：连接在
  `ServerConfigurationPacketListenerImpl.runConfiguration` 配置阶段即被踢 ——
  `io.netty.handler.codec.EncoderException: java.io.IOException: Can't serialize unregistered packet`（未进入 play）。
  **用改动前的基线 jar**（`security-audit-round2\server-1204neoforge\mods\UniLogin-1.0.0-1.20.4-NeoForge.jar`，23,866,294 B，
  12-26 04:13）**复现完全相同的失败** → **非 task-182 引入**（既有/环境性；12-25 06:51 的 `logs/final` 曾有 full/cmd PASS）。
  本轮未能定位该环境差异；该两项在最终 jar 上未通过，**不以旧记录冒充通过**。证据
  `docs/evidence/task182-1204-preexisting-configphase-fail.txt`、`task182-1204-full-FAIL-*.json`、
  `task182-1204-baseline-oldjar-full-FAIL-same.json`、`task182-1204-command-main-FAIL-*.json`。
- **真 NeoForge 1.20.4 客户端 `/logout` + 真鼠标 look：UNVERIFIED**（无 1.20.4 真客户端 harness；1.20.6 task-167 50/50、87/87
  与 1.21.11 task-178 look 保持 52/0 仅作同源对照，不计本分支实测）。静态 + 单测 + raw73/69/97 已验。

---

## 15. 2026-12-26 task-226：干净环境补跑 raw（解除 §14.3 的 raw 受限；当前最终状态）

> 最终状态不变：HEAD `2023121`、118 tests / 13 suites、jar `cc72109f…`（23,868,467 B）。**产品代码未改**（本轮仅补验证 + docs/evidence）。

### 15.1 task-182 raw 受限的根因（已定位，非产品、非 server kit）
- scratch 共享 `node_modules\minecraft-protocol` 被本地补丁污染：`impl-1211-fabric\client\node_modules\minecraft-protocol\src\client\play.js:73-79` 与
  `cross-e2e\client\node_modules\…` 都含 `client.on('ping', …) { write('pong') }`（注释 "UniLogin 1.20.2 E2E harness"）→ **自动 pong**。
- 1.20.4 raw 探针（full/cmd/hardening/raw38/40/43/interval0）又在 config ping 时**手动写 pong** → 每个 ping 发 2 个 pong；
  服务端 `ServerConfigurationPacketListenerImpl.handlePong` 无重复防护 → 第二次 `runConfiguration()` 时连接/协议已推进 →
  `ClientboundUpdateEnabledFeaturesPacket`（`ServerConfigurationPacketListenerImpl.java:80`）在 `PacketEncoder` 中 `packetId == -1` →
  `IOException: Can't serialize unregistered packet` → `EncoderException` 踢人（`PacketEncoder.java:34`）。
- 另：`neo-hardening-1204.js` 直接 `require('…/cross-e2e/…/minecraft-protocol')`；`raw38/40/43/interval0-1204` 用
  `createRequire('…/cross-e2e/client/package.json')` → 即使 NODE_PATH 指向干净库**仍加载补丁库** → 仍 double pong；
  `raw73/69/97` 同用 createRequire 但不手动 pong（依赖 auto-pong）→ 旧环境也能过。

### 15.2 干净环境（`scratch\t226-clean-neoforge\`）
全新 `npm install`（**minecraft-protocol 1.68.0 / minecraft-data 3.120.0，无补丁**）；新 server kit（NeoForge 20.4.253 libraries、无 world/config/logs、
fresh 默认 **void / title / 10s / 60s**）、JDK17、端口 **25984/25985**、EULA、online-mode=false、RCON；硬编码 cross-e2e 的探针用 clean-lib 副本
（仅把 require 路径改为 `t226-clean-neoforge\client`，其余未改）。脚本 `t226-clean-neoforge\run-t226.ps1` / `t226-rest.ps1`。

### 15.3 干净环境结果（final jar `cc72109f…`）
`raw73` **16/16**、`raw69` **28/28**、`raw97` **10/10**、`full` **23/23 PASS**（原 FAIL）、`command main` **26/26 PASS**（原 FAIL）、
`command fail3` **8/8 PASS**、`hardening` **22/22 PASS**、`raw-interval0` **3/3 PASS**（config=0）→ **§14.3 的 "raw full/cmd 受限" 已解除**。
残留如实：`raw38` 12/13 ×2（两次各差 1 个时序断言且失败项不同：`logout_single_short_line` / `reminders_stop_after_auth`；其余 12 项稳定过；
与 double-pong 无关）；`raw40` 16/24、`raw43` 18/22 为 retrofit 前旧探针（旧 subtitle 倒计时期望），不在现行套件。
证据：`docs/evidence/task226-1204-*.json`、`task226-1204-summary.txt`、`task226-1204-cleanenv-root-cause.txt`、
`task226-cleanenv-report.md`；完整报告 `scratch\REPORT-neoforge-raw-cleanenv.md`。真 1.20.4 客户端仍 UNVERIFIED。

---

## 16. 2026-12-26 task-232：join-time pre-existing metadata pre-clear（sec-auditor task-222 RISK-B；当前最终状态）

> **当前最终状态（以 §16 为准）**：clean build **120 tests / 14 suites / 0 failures**；最终 jar **23,868,958 B**，SHA-256 `8185559892bddfad7892905364306284908e5648a1780f245006eca2858e1099`；HEAD `TBD1204`。产品代码仅 `AuthManager`（pre-clear helper + auth resync 入口调用）+ 新测试 `MetadataRestoreOrderTest`。

### 16.1 背景
sec-auditor task-222 静态 RISK-B：`AuthManager.resyncScoreboardAndBossBarsAfterAuth` 的 auth 恢复**只发一次 create**（team `createAddOrModifyPacket`、objective `getStartTrackingPackets`（含 ADD）、bossbar `createAddPacket`/`bbm.onPlayerConnect`），无 pre-clear：join-time 预置/残留的同名 team/objective 会使客户端（vanilla）在重复 create 时抛 `Requested creation of existing team` / `objective already exists` → Network Protocol Error。参照 1.20.2/1.20.4/1.20.6-Forge task-216/219/205 的 `clearClientMetadata` 模板。

### 16.2 修复
- 新增 `AuthManager.clearClientMetadataBeforeRestore(ServerPlayer)`：**metadata-only 同步 pre-clear**（逐对象 best-effort）——当前 server 每个 team → `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；每个 objective 已有 score → `ClientboundResetScorePacket(entry.owner(), objective.getName())`（`sb.listPlayerScores(objective)`），再 `ClientboundSetObjectivePacket(objective, 1)`（remove）；所有 display slot → `ClientboundSetDisplayObjectivePacket(slot, null)`（`DisplaySlot.values()`）；viewer 的 bossbar → `ClientboundBossEventPacket.createRemovePacket(bar.getId())`。**不动 player list / Tab header-footer / 服务端状态（不调 `onPlayerConnect`）/ 不调 `beginMetadataSync`**。
- 两处 auth resync 入口（`try { resyncPlayerListAfterAuth(p); resyncScoreboardAndBossBarsAfterAuth(p); }`）在 try 首行加 `clearClientMetadataBeforeRestore(p);` → **clear → player-list restore → metadata restore**；原 restore 逻辑未改（幂等）；`/logout` 的 `clearScoreboardTeamBossBarForLocked` 未改。
- 新增 `MetadataRestoreOrderTest`（2 tests，源码序 pin）：两处入口 clear 在 player-list/scoreboard 恢复前；clear 调用在 team/objective/bossbar create 前且三路 create 仍各 1 处；helper metadata-only（无 PlayerInfoUpdate/Remove、TabList、beginMetadataSync、onPlayerConnect、create…）；logout clear 行为不变。
- 未改 wire/协议/Schema/配置。

### 10.4 join-time 预置 meta 锁定可见性核查（静态审计）
- NeoForge 该 4 支在 `ServerGamePacketListenerImpl` 构造器 RETURN 处注入 `auth.onConnectionCreated(player)` → `preVoidGates.add(id)`（**早于** vanilla `placeNewPlayer` 的任何 join 包）；出站过滤器 `ServerCommonPacketListenerImplMixin` 对 `preVoid || shouldFilterLockedInfo` 取消 `LockedPacketFilter.LOCKED_INFO_DROP`（BossEvent、SetDisplayObjective、SetObjective、SetScore、SetPlayerTeam、TabList 等）；`shouldFilterPreVoidOutbound` 在 session 尚未创建时显式 `return true`（"Connection created but the join event has not created the session yet: still filter"），进 void 后由 `shouldFilterLockedInfo`（UNAUTHENTICATED/AUTHENTICATING）继续过滤。
- 结论：**未发现 join-time 预置 meta 在锁定态可见（无 leak）**，无需额外隐藏修复（与 26.4.1-Forge 实证 leak 不同）。**未做真客户端预置 meta 实测 → UNVERIFIED**（静态 + raw 为证）。

### 16.3 验证

> 注：raw 回归在紧邻的上一构建（与最终源码仅差 helper javadoc 顺序 + 1 处缩进，无逻辑差异）上执行；整理格式后重建最终 jar（上列 SHA），**tests 在最终构建上全部通过**（125/123/120/123）。
- `gradlew.bat build` → BUILD SUCCESSFUL；**120 tests / 14 suites / 0 fail**（原 118 + MetadataRestoreOrderTest 2 → 实际 +2 见上）。
- raw 回归（新 jar；1.20.4 用 task-226 的 t226 干净 kit；1.20.6 用 impl-1206 服；1.20.2 用 impl-1202 服；1.20.1 用 hardening-e2e runner）：raw69 **28/28**、raw97 **10/10**、raw73 **16/16**（重跑；首次 15/16 为探针时序 flake：RESPAWN 与紧随 <1ms 的 POSITION 包采样竞态）。
- 真客户端 metapre/meta：**UNVERIFIED**（1.20.6 有 harness 但本轮未跑真客户端 metapre；1.20.1/1.20.2/1.20.4 无 harness）。静态 + 单测 + raw 已验。

### 16.4 2026-12-26 task-232 补完：1.20.4-NeoForge **真客户端** metapre/meta 20/20 + 同源 `graceDelivered` 缺陷修复

> 方法：复制本分支产品 worktree → scratch `t204-realclient\wt`，移植 client-e2e `NeoAutoClient-preview14e-1206.java` → `e2e/NeoAutoClient.java`（仅 3 处 1.20.4 API 适配：`ClientTickEvent`→`TickEvent.ClientTickEvent`(END phase)、`ConnectScreen.startConnecting` 去掉 ServerLinks 形参、端口→25984）；`UniLoginMod` 客户端块调 `NeoAutoClient.init()`；`build.gradle` client run 加 `--quickPlayMultiplayer 127.0.0.1:25984` 等；fresh `t226` 1204 服（默认 void/title/10/60，25984/25985，RCON pass `t226-rcon-1204`），JDK17 runClient。产品代码本轮仅修 1 处（下述次生缺陷）。报告 `scratch\REPORT-1.20.4-NeoForge-client-metapre.md`。

- **metapre 20/20 PASS**（启动前 RCON 预置 `t157team:red` / `t157obj`+sidebar / `t157bar`）：join locked → `sidebar=- bossBars=0 team=null userTeam=-` + `[ Register ]`/actionbar；locked 后 RCON `team join`+score 7+`bossbar players @a` 仍全隐藏（**无 join-time leak**）；chat `/register` **不断线** → overworld 恢复 `sidebar=t157obj bossBars=1 team=present userTeam=t157team` → `/logout` 全清 → chat `/login` 全恢复。client latest.log + server stdout：`already exists`/`Requested creation`/`Network Protocol`/`Invalid move`/`Exception`/`duplicate` **0 命中**。
- **meta 20/20 PASS**：fresh 世界、join 后 RCON 创建 team/objective/sidebar/bossbar → 同循环（锁定隐藏 → register 不断线 → 恢复 → logout 清 → login 复）全 PASS。
- **main `nv_void_main`：发现并修复 1.20.4-NeoForge 同源次生缺陷（同 1.20.6 task-167）**：修复前（jar `81855598…`）**49/50**，唯一 fail **`nv_login_gui_clears_hud`**（`/logout`→CHAT 后 `/login gui` 打开 AuthScreen 时 title `[ Login ]`+subtitle+actionbar 仍在）：`AuthManager.issueChallenge` 的 `suppressNextGuide` 分支对兼容客户端也置 `graceDelivered=true`，`tickReminders.chatActive = graceDelivered || mode==MODE_CHAT` → `/login gui` 切 GUI+`clearTitle` 后 `!titleShown` 又重发整组持久 title。**已修**：同 1.20.6 task-167 —— 仅 `!s.clientCompatible` 时置 `graceDelivered=true`（`graceStartTick=-1` 已足够抑制延迟 guide）。
- 修复后 clean build：**120 tests / 14 suites / 0 fail**；**新 jar 23,868,957 B / SHA `3296732aaa8390d924b8312d617e148806114c616e3b92cb9c049f798caf3a5c`**。修复后复跑：第一次（p204main3）`nv_login_gui_clears_hud` **PASS**（`login_gui_open title=[] actionbar=[]` → 修复确认）但被桌面输入干扰（look yaw/pitch 被外部鼠标改变、screen=PauseScreen 致 GUI 登录超时）→ 36/50；**无干扰重跑（p204main4）→ 50/50 PASS，0 FAIL**（含 9 项冻结 maxDev=0.00、look 65/-22 保持、`/register` W moved、`/logout`→void Login HUD、错密、`/login gui` 打开+HUD 清、GUI 登录→overworld、GUI logout→AuthScreen、chat login、第 3 次错密 DisconnectedScreen）→ **1.20.4-NeoForge 真客户端 main 亦 50/50 PASS**（证据 `docs/evidence/task232-realclient-1204-main-clean-50of50.txt`）。
- **同源代码检查**：**1.20.2-NeoForge** `AuthManager` 有相同 `suppressNextGuide → graceDelivered=true` 段落（未修，超本轮授权）→ 疑同缺陷；**1.20.1-NeoForge** 无 `suppressNextGuide` 结构 → 需单独确认。已报 lead。
- 证据：`docs/evidence/task232-realclient-1204-*`（metapre/meta/main-prefix/main-fixed harness、report、summary）；原始 `scratch\t204-realclient\logs\`。
