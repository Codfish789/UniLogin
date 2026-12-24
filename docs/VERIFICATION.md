# UniLogin — 1.20.4-Forge 验证记录（VERIFICATION）

- 记录日期：2026-12-24（Asia/Shanghai）
- 分支：`1.20.4-Forge`（orphan 独立历史，无共同历史；worktree `D:\Project\UniLogin-worktrees\1.20.4-Forge`）
- 代码基线：`e6355c6`（`fix(forge): map Mixin targets to 1.20.4 SRG names and kick on exhausted chat attempts`），已 push `origin/1.20.4-Forge`
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 7 文件原样副本，未改）
- 体验增补：`docs/UX_STANDARD.md`（`main@d44da74fde5effbe0890b0a8f35d54a1ad8050c0`，原样副本）
- 许可证：MITNC-1.0，根目录 `LICENSE` 原文；作者/提交者：`Codfish789 <codfish@codfish.top>`
- **最终产物**：`build/libs/UniLogin-1.0.0-1.20.4-Forge.jar`
  - 大小：**21,623,788 B**；SHA-256：**`ff00ef94870ffc5db947ca3c4ca9bfadfcf4ea5ecb9de60a8a213c57a2d842b4`**
  - `build/libs/` 唯一文件；`UniLoginMod.class` major **61**（Java 17）；3526 entries
  - 不含 `net/minecraft/**`（0）、`net/minecraftforge/**`（0）；`org/sqlite/**` 187 entries 保持原名（未 relocate，JNI 原生加载）；h2 等 relocated 到 `io/github/codfish789/unilogin/libs/*`
  - 含 `unilogin.mixins.json`、`unilogin.refmap.json`、`data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`、10 语种 i18n（166 键）
  - 最终一次 `./gradlew clean build` 产出；本文件 §5 的全部 E2E 即针对该 SHA 的 jar 执行（`.work/final-clean-build.log`）。

> 说明：`D:\Project\UniLogin-worktrees\1.20.4-Forge\.work\` 是本分支的本地验证目录（已 `.gitignore`，不入库），
> 内含 Forge 1.20.4 服务端、日志、E2E 脚本与结果。可长期保存的 E2E 结果 JSON 已复制到 `docs/evidence/` 入库。
> 测试账号均为一次性随机用户名与一次性口令；无真实凭据。

---

## 1. 工具链与 1.20.4 / Forge 49 适配（实测）

| 项 | 值 |
| --- | --- |
| 构建 JDK | `C:\Program Files\Java\jdk-17.0.20.1`（`JAVA_HOME` 显式指定；`options.release=17`，toolchain 17） |
| Gradle wrapper | **8.8**（`gradle-8.8-bin.zip`；wrapper 入库） |
| ForgeGradle | **6.0.54**（`id 'net.minecraftforge.gradle' version '[6.0.16,6.2)'`） |
| Minecraft / Forge | **1.20.4 / 49.2.13**（`official` / `1.20.4` mappings；Forge 1.20.4 recommended/latest = 49.2.13） |
| Shadow | `com.github.johnrengelman.shadow` 8.1.1；`reobf { shadowJar {} }` + `reobfShadowJar` |
| Mixin | Forge 49.2.13 运行时提供 Mixin **0.8.5**（`compileOnly`，不 shade）；`compatibilityLevel: JAVA_17` |
| 产物 | `UniLogin-1.0.0-1.20.4-Forge.jar`（唯一 Universal Jar） |

### 1.1 工具链问题：Gradle 8.1.1 → 8.8

首次以 Gradle 8.1.1 跑 `compileJava` 时，ForgeGradle 的 1.20.4 MCP setup 在 `ExecuteFunction`
（`DefaultJavaToolchainService.launcherFor`）阶段失败：

```
Could not create an instance of type org.gradle.jvm.toolchain.internal.DefaultToolchainSpec.
Caused by: java.lang.IllegalStateException: ProjectScopeServices has been closed.
...
Error getting artifact: net.minecraft:joined:1.20.4-20231207.112700:srg@jar from MCPRepo
```

这是 1.20.4 MCP `extractServer` 之后的 `ExecuteFunction` 在 Gradle 8.1.1 下读取已关闭的 project scope
导致，并非源码/网络问题（同一 Gradle 8.1.1 + FG 6.0.54 可正常构建 1.20.1）。把 wrapper 升到
**Gradle 8.8** 后，同一 ForgeGradle 6.0.54、同一 `build.gradle`（仅 wrapper 属性与版本号不同）一次通过
setup/编译/reobf。日志：`.work/build1.log`（8.1.1 失败）→ `.work/build2-8.8.log`（8.8 成功）。

### 1.2 Forge 49 网络（与 1.20.1 的 `SimpleChannel` 不同，与 1.21.1 Forge 的 `ChannelBuilder` 同族）

1.20.2+ 的 Forge 49 提供新网络 API。本分支使用（与 1.21.1-Forge 参考实现一致）：

```java
CHANNEL = ChannelBuilder.named(new ResourceLocation("unilogin", "auth"))
        .optional().networkProtocolVersion(Protocol.VERSION).eventNetworkChannel();
CHANNEL.addListener((CustomPayloadEvent event) -> onPayload(event));   // net.minecraftforge.event.network.CustomPayloadEvent
// 发送：FriendlyByteBuf body = [messageType u8] || appFrame；CHANNEL.send(buf, PacketDistributor.PLAYER.with(player))
```

- 线上 payload body = `[discriminator u8=messageType] || appFrame("ULGN" | u16be(1) | type u8 | fields)`；
  **无额外 Forge wrapper/长度前缀**，与 `docs/contracts/protocol-vectors.json`、同版 Fabric/NeoForge payload body 一致。
- `.optional()` + `mods.toml displayTest="IGNORE_ALL_VERSION"` 使**无 UniLogin Mod 的纯原版 1.20.4 客户端**
  也能进入 Play 阶段（`minecraft-protocol` 1.68.0 模拟真实 1.20.4 客户端、走完 Configuration `ping/pong` 后成功入服；
  见 §5）；之后走聊天命令路径。
- 1.20.4 的 `Configuration` 阶段（1.20.2+）由原版/Forge 正常处理；UniLogin 只在 Play 阶段收发自定义载荷。
- `ServerChatEvent`（`event.getPlayer()` / `event.getRawText()` / `event.setCanceled(true)`）、
  `PlayerEvent.PlayerLoggedInEvent`、`PlayerEvent.PlayerLoggedOutEvent`、`TickEvent.ServerTickEvent`、
  `RegisterCommandsEvent`、`CommandEvent`、`BlockEvent.*`、`PlayerInteractEvent` 等在 1.20.4 编译/运行通过；
  1.20.1 的 `SimpleChannel` 代码不适用，未沿用。

### 1.3 Forge 49 仍在 SRG 成员名下运行：Mixin refmap（关键修复）

1.21.1-Forge 运行在 Mojmap 成员名（无需 refmap）；**1.20.4 Forge 49 运行时仍为 SRG 成员名**。
首次真实入服时服务端报：

```
Mixin apply failed unilogin.mixins.json:ServerLoginPacketListenerImplMixin ->
net.minecraft.server.network.ServerLoginPacketListenerImpl:
InvalidInjectionException: @Inject ... could not find any targets matching
'verifyLoginAndFinishConnectionSetup' ... No refMap loaded.
```

修复：新增手写 `src/main/resources/unilogin.refmap.json`（`mappings` + `data.searge`），并在
`unilogin.mixins.json` 加 `"refmap": "unilogin.refmap.json"`。SRG 名逐项取自 ForgeGradle 1.20.4 映射
`~/.gradle/caches/forge_gradle/minecraft_user_repo/de/oceanlabs/mcp/mcp_config/1.20.4-20231207.112700/srg_to_official_1.20.4.tsrg`
（`javap` 验证的 1.20.4 目标方法名，不是 1.20.1/1.21.1 的名字）：

| Mixin | 目标 | 1.20.4 SRG |
| --- | --- | --- |
| `ServerLoginPacketListenerImplMixin` | `verifyLoginAndFinishConnectionSetup` | `m_294778_`（private，1.20.4 存在；`handleAcceptedLogin` 在 1.20.4 **不存在**） |
| `ServerGamePacketListenerImplMixin` | `handleCustomCommandSuggestions` | `m_7741_` |
| `MinecraftMixin` | `screen`（`@Shadow` 字段） | `f_91080_` |
| `MinecraftMixin` | `setScreen` / `startAttack` / `continueAttack` / `startUseItem` | `m_91152_` / `m_202354_` / `m_91386_` / `m_91277_` |
| `MultiPlayerGameModeMixin` | `startDestroyBlock` / `continueDestroyBlock` / `destroyBlock` / `stopDestroyBlock` | `m_105269_` / `m_105283_` / `m_105267_` / `m_105276_` |
| `MultiPlayerGameModeMixin` | `useItemOn` / `useItem` / `attack` / `interact` / `interactAt` | `m_233732_` / `m_233721_` / `m_105223_` / `m_105226_` / `m_105230_` |

- Mixin 0.8.5 的配置支持 `"server"` / `"client"` 列表：本分支 `mixins: []`、`server` 放登录/Tab 守卫、
  `client` 放本地交互锁/弹窗守卫；`UniLoginMod` 构造器显式 `Mixins.addConfiguration("unilogin.mixins.json")`
  （幂等）并在 jar manifest 写入 `MixinConfigs`。Dedicated Server 日志 `Compatibility level set to JAVA_17`，
  全流程无 Mixin 异常（`.work/e2e/logs/server-final-stop.log`）。
- 新增 `MixinWiringTest`（2 项）：校验配置 server/client 划分、refmap 引用、`mappings`/`data.searge` 一致、
  全部值为 SRG 形态、以及上表全部 16 个精确 SRG 名。
- 客户端 Mixin 仅在真实客户端加载；本分支**未启动真实 1.20.4 客户端**（见 §7），因此只做了编译 + refmap 静态校验。

### 1.4 其他 1.21.1 → 1.20.4 源码适配（均真实编译通过）

- `ResourceLocation.fromNamespaceAndPath(...)`（1.21+）→ `new ResourceLocation("unilogin", "void")`（1.20.4）；
  `ResourceLocation.tryParse` 可用。
- `server.getWorldData().overworldData().getSpawnPos()`（1.21.1）在 1.20.4 不存在 →
  `ServerLevel.getSharedSpawnPos()` + `getHeight(Heightmap.Types.MOTION_BLOCKING, x, z)`（`ForgeBridge.overworldSpawn`）。
- 标题/副标题包与 1.20.1/1.21.1 同名且 1.20.4 可用：`ClientboundSetTitlesAnimationPacket`、
  `ClientboundSetTitleTextPacket`、`ClientboundSetSubtitleTextPacket`、`ClientboundClearTitlesPacket`。
- `ServerPlayer.teleportTo(ServerLevel, x, y, z, Set<RelativeMovement>, yaw, pitch)` 在 1.20.4 可用；
  `setGameMode(GameType)`、`p.level().dimension().location()`、`p.getSharedSpawnPos()` 等编译/运行通过。
- `@Mod` 入口改回 1.20.4 的**无参构造** + `FMLJavaModLoadingContext.get().getModEventBus()`（1.21.1 的构造器注入在 1.20.4 不适用；
  编译期 deprecation 警告仅为 1.20.4 自身标记）。`@Mod` 入口用 `DistExecutor.unsafeRunWhenOn(Dist.CLIENT, ...)` 隔离客户端类。
- 其它 1.21.1 核心（密码/加密/协议/存储/命令/API/i18n/UX 策略）与 MC 版本无关，逐一编译、测试通过。

---

## 2. 构建与产物（真实执行）

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.20.4-Forge
.\gradlew.bat --console=plain clean build
```

- 结果：**BUILD SUCCESSFUL in 1m 4s**，`12 actionable tasks: 12 executed`；日志 `.work/final-clean-build.log`。
- **36/36 tests PASSED，0 failures / 0 errors / 0 skipped**（10 个测试类；XML：`build/test-results/test/TEST-*.xml`）。
- `build/libs/` 仅 `UniLogin-1.0.0-1.20.4-Forge.jar`（21,623,788 B，SHA-256 见文首）。
- `javap -verbose io.github.codfish789.unilogin.UniLoginMod` → `major version: 61`。
- jar 扫描（`System.IO.Compression.ZipFile`）：entries=3526；`net/minecraft/`=0；`net/minecraftforge/`=0；
  `org/sqlite/`=187（保持原包名）；`libs/h2/` 等 relocate 存在；含 refmap/mixins/void 维度 JSON。
- 历史构建记录：`8e7ec17` 的首个 clean build（33 tests，`build5-cleanbuild.log`）；`e6355c6` 的增量 build
  （36 tests，`.work/build8-kickfix.log`）；本文件最终 clean build 为 `ff00ef94...`。

### 2.1 自动化测试清单（36 项，全部通过）

| 测试类 | 数量 | 覆盖要点 |
| --- | --- | --- |
| `core.client.UxPolicyTest` | 7 | GUI 标题/Attempts 显示；`authDeadline` 单调（轮换不回满、不延长）；chat guide key（Register 只 `/register`）；reminder display/interval 策略；logout 单条差异；交互锁仅 Challenge pending；isolation 模式归一化/每 UUID 512 网格/回传维度清洗 |
| `core.config.UxConfigTest` | 4 | 新键默认值（**10 / title / lockdown**）写入生成配置；大小写/空白归一；非法值回退 + WARN；缺键保持默认；interval 越界回退 |
| `core.I18nAndPasswordTest` | 4 | 10 语种 × **166 键** + placeholder 集合一致；locale 归一/回退/格式化；白名单策略顺序与危险字符拒绝；BCrypt-SHA256 KAT |
| `core.protocol.ProtocolVectorsTest` | 3 | `protocol-vectors.json` 16 向量逐字节 round-trip；`wire[0]==messageType`；AuthSubmit 明文/AAD 逐字节；header 校验区分版本/畸形 |
| `core.runtime.AuthFlowTest` | 3 | 真实 SQLite + RSA-2048 OAEP-SHA-256/AES-128-GCM 状态机：REGISTER→LOGIN、错密→rotated→重试；**UX title/副标题/绿字/单条 logout/reload**；**第 3 次错密 chat 路径 → KICK(25)+disconnect**（本次修复的回归测试） |
| `core.runtime.CommandFlowTest` | 4 | welcome 投影；chat `/register`→`/login`→`/changepassword`→`/logout`→`/unregister` 全生命周期；`/login gui` + 管理命令 + 审计无密；IP 未确认跳过注册限制 |
| `core.runtime.PremiumFlowTest` | 4 | 强可信 SPI 自动建号免密；TrueUUID 反射（测试 stub）；无密码 premium 冲突；`REQUIRE_ALL` 首次设密 |
| `core.storage.StorageTest` | 4 | SQLite 生命周期/失败窗口/会话/持久化；H2 建表读写；首设密码绑定与 purge；WAL/失败计数 |
| `forge.ForgeBridgeProxyTest` | 1 | 未实现 proxy mode 永不确认 IP（Fail-Closed） |
| `forge.MixinWiringTest` | 2 | 1.20.4 SRG refmap 完整性（见 §1.3） |

> 说明：UxPolicyTest 等纯 Java 测试不依赖 MC 运行时；没有删除/跳过任何原有断言。唯一新加行为测试是
> `chatThirdWrongPasswordKicksWithTooManyAttempts`（修复真实缺陷，见 §4）。

---

## 3. 真实 Forge 1.20.4 Dedicated Server（实测）

- 安装：官方 `forge-1.20.4-49.2.13-installer.jar --installServer`（`https://maven.minecraftforge.net/...`，经代理），
  安装目录 `.work/server-1.20.4`，`install.log` 结尾 `The server installed successfully`。
- 启动（JDK 17）：
  `java @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.20.4-49.2.13/win_args.txt nogui`
  （`server.properties`: `online-mode=false`、`server-ip=127.0.0.1`、`server-port=25904`、`enable-rcon=true`、
  `rcon.port=25905`、`level-name=world`；`mods/` **只有** `UniLogin-1.0.0-1.20.4-Forge.jar`，无客户端 Mod）。
- 启动日志（`.work/e2e/logs/server-console-final-ff00ef94.log` / `server-final-stop.log`）：
  - `SpongePowered MIXIN Subsystem Version=0.8.5 ... Env=SERVER`、`Compatibility level set to JAVA_17`
  - `UniLogin log redaction filter installed on 8 appender(s)`
  - `Done (9.467s)! For help, type "help"`；`RCON running on 127.0.0.1:25905`
  - `UniLogin 1.0.0 started: storage=SQLITE status=OK`
  - 无 `net.minecraft.client.*` / `UniLoginScreen` 客户端类加载异常；无 Mixin 异常；无 tick 异常。
- 配置生成：首次启动 `config/unilogin/config.json`（4429 B，默认值含 `chatReminderIntervalSeconds=10`、
  `chatReminderDisplay="title"`、`isolationMode="lockdown"`），DB `config/unilogin/unilogin.db`（WAL）生成；
  最终快照 `.work/e2e/config-defaults-restored-final.json`。
- 空维度：Forge 1.20.4 **自动加载**纯数据 `data/unilogin/dimension/void.json` + `dimension_type/void.json`
  （`world/dimensions/unilogin/void/data` 生成；停服日志
  `Saving chunks for level 'ServerLevel[world]'/unilogin:void` + `ThreadedAnvilChunkStorage (void): All chunks are saved`）。
- 配置热重载：RCON `unilogin reload` 多次生效，服务端日志 `Configuration and language files reloaded.`（4 次），
  chat/interval0/void 配置切换均由 reload 生效（`display=chat` / `interval=0` / `isolationMode=void`）。
- 优雅停服：RCON `stop` → `UniLogin stopped` → Saving worlds（含 `unilogin:void`）→ `Thread RCON Listener stopped`；
  进程退出（`stillRunning=False`）。
- 审计：`logs/unilogin-audit.log`（本轮 34 行，event：REGISTER 12、LOGOUT 13、PASSWORD_CHANGE 3、ADMIN_CMD 6），
  无密码/哈希/盐/`$2a$` 字面（扫描 0 命中）。服务端 console/latest/debug、客户端日志中一次性测试口令 + `issued server command`
  扫描 0 命中（`LogRedaction` 已安装 8 appender）。证据副本 `.work/e2e/logs/unilogin-audit-*.log`。

---

## 4. 本轮发现并修复的缺陷（真实 E2E 触发）

### 4.1 第 3 次错误 `/login` 未踢出（1.21.1 参考移植代码中的顺序 bug）

- 现象：`command-e2e-1204.js --scenario fail3`（无客户端聊天路径）前两次错密正常递减，第 3 次错密后
  **没有 KICK、没有断开**（服务端日志无 kick，脚本 2 项 FAIL；`command-forge-1204-fail3-fail3-2026-12-24T02-58-59-538Z.json`）。
- 根因：`handleLoginFailure` 在 `remainingAttempts<=0` 时置 `o.terminal=true`；`applyOutcome` 聊天路径在
  `if (terminal)` 块中只对 banned/conflict/storage 做 disconnect，随后 `closeSession` 直接 return，
  永远到不了后面的 `ERR_INVALID_PASSWORD && remainingAttempts==0` 的 KICK 分支。原型路径（raw AuthSubmit）
  在 terminal 判断前已处理，所以 23/23 raw full 未暴露；**1.21.1-Forge 参考代码存在同样顺序**（建议 lead 转告该分支）。
- 修复：`AuthManager.applyOutcome` 聊天路径把 `ERR_INVALID_PASSWORD && remainingAttempts==0` 判断移到
  `if (terminal)` 之前，并在 KICK/closeSession 前 `clearTitle` + 若在 void 先 `leaveVoid`；protocol 分支同样补
  `clearTitle`/`leaveVoid`；`terminal` 分支也补 `clearTitle`/`leaveVoid`。回归测试
  `AuthFlowTest.chatThirdWrongPasswordKicksWithTooManyAttempts`。
- 结果：修复后 fail3 **8/8 PASS**；KICK 帧 `05554c474e00010500190000000000000000`（type 0x05, reason 0x19=25），
  `kick_disconnect` 文本 `Too many failed password attempts. Connection closed.`；在 `isolationMode=void` 下同样 PASS
  （提示：void 内被踢前先回传/恢复，再 closeSession + disconnect）。

---

## 5. Raw / 无客户端 E2E（全部针对最终 SHA `ff00ef94...` 的 jar，真实 Forge 1.20.4 服务端）

客户端：`minecraft-protocol@1.68.0`（`D:\Project\UniLogin-scratch\cross-e2e\client\node_modules`），
`version:'1.20.4'`、`auth:'offline'`、无 UniLogin Mod；走真实 1.20.4 登录 + Configuration ping/pong + Play。
脚本来自 1.20.4 Fabric 代理的 raw harness（`.work/e2e/` 与 `D:\Project\UniLogin-scratch\impl-1204-fabric\client\`），
对 Forge 1.20.4 原样运行；raw43 仅将 3 处“主世界 y<50”的旧平铺世界假设改为 `!onGrid(p)`（本机 Forge 默认世界出生点 y≈71–72），
其余断言未改（返回锚点精确相等仍有校验）。结果 JSON 已入库 `docs/evidence/`，日志在 `.work/e2e/out|logs/`。

| 场景 | 配置 | 结果 | 证据（`docs/evidence/`） |
| --- | --- | --- | --- |
| raw 协议 full（Challenge→Hello→ModeState→OpenGui→ModeSwitch→LOGIN unknown→REGISTER→LOGIN→错密→重试） | 默认（title/10/lockdown） | **23/23 PASS** | `raw-full-23of23.json`；`.work/e2e/clean-rawfull-node.log` |
| 无客户端聊天命令 main（`/register`/`/login`/`/changepassword`/`/logout`/`/unregister` 默认拒绝/权限/占位符） | 默认 | **26/26 PASS** | `command-main-26of26.json`；`.work/e2e/clean-command-node.log` |
| 第 3 次错密 → KICK(25)+断开（聊天路径；void 配置下） | title/10/**void** | **8/8 PASS** | `command-fail3-8of8.json`；`.work/e2e/clean-fail3-node.log` |
| 常驻彩色 title + 每秒副标题倒计时 + 认证清除 + 单条 logout + 绿字 | 默认（title/10） | **24/24 PASS** | `raw40-title-24of24.json`；`.work/e2e/clean-raw40-node.log` |
| `chatReminderDisplay=chat` 每 10s 单行短提醒、无 title | reload→chat/10/lockdown | **13/13 PASS** | `raw38-chat-13of13.json`；`.work/e2e/clean-raw38-node.log` |
| `chatReminderIntervalSeconds=0` 仅首次 guide | reload→chat/0/lockdown | **3/3 PASS** | `raw0-interval0-3of3.json`；`.work/e2e/clean-raw0-node.log` |
| `isolationMode=void`：空维度+SPECTATOR+512 网格+回传+/logout 重进+断线重连兜底 | reload→title/10/**void** | **22/22 PASS** | `raw43-void-22of22.json`；`.work/e2e/clean-raw43-node.log` |
| 防顶号（同 UUID/大小写变体登录阶段拒绝，旧会话不被踢）+ 未认证 Tab 封锁（认证后正常） | 默认 | **22/22 PASS** | `hardening-22of22.json`；`.work/e2e/clean-hardening-node.log` |

> 全部 E2E 结束后已把 `config.json` 恢复默认（title / 10 / lockdown）并 `unilogin reload`，随后优雅停服。
> 最终 `docs/evidence/*.json` 即上面 8 个文件；`hardening` 与 raw38/0/43/fail3 的 user 名为一次性随机值。

### 5.1 关键线上字节/行为证据

- S2C Challenge：`wireLen=370`、`appFrameLen=369`；wire 前缀 `01 55 4c 47 4e 00 01 01 …`
  （`wire[0]=0x01` 即 discriminator==messageType）；`pubLen=294`；nonce 16B；`defaultUiMode=1`；`ttl=30`；
  `timeout=60`；`remainingAttempts=3`；`pwLen=6..64`；白名单正则 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`；
  `title="UniLogin"`、`welcome=""`（默认）。与 `protocol-vectors.json` 的 `s2c_auth_challenge` 前缀一致。
- C2S ClientHello `11554c474e000111…` → S2C ModeState `02554c474e000102…` → OpenGui `03554c474e000103…`；
  C2S ModeSwitch `12554c474e000112…` → ModeState(CHAT)；C2S AuthSubmit `13554c474e000113…`：
  LOGIN unknown → `ERR_NOT_REGISTERED(2)` + 新 Challenge；REGISTER → `OK authMethod=1`；
  新连接 LOGIN → OK；错密 → `ERR_INVALID_PASSWORD(1) remainingAttempts=2` + 新 Challenge → 正确密码 → OK。
- AuthSubmit 为真实 RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM 往返（脚本用服务端 Challenge 公钥加密，
  服务端解密校验后成功）；raw 日志中密码不落盘（仅日志长度/密文 hex）。
- 标题：`set_title_time fadeIn=0 stay=1000000 fadeOut=0`；标题 `[ Register ]` / `[ Login ]`（ASCII 方括号 +
  逐字渐变，颜色示例 `#38BDF8/#5EEAD4/#65E9F0/#74BAF9/#918AF9/#C084FC/#A78BFA`）；副标题 `"/register <password> <confirm> · 59s"`
  （aqua/gray/dark_gray/gold，金色 bold 秒数），每秒递减；`/register` 成功后 `clear_titles(reset=true)` + 绿色一行；
  `/logout` 仅一条 `[UniLogin] Logged out. /login <password> or /login gui` 并立即常驻 `[ Login ]`；无 title 期间无空档（raw40 24/24）。
- `chat` 模式：无 title，每 ~10s 一行 `[UniLogin] /register <password> <confirm> (49s)` 等，≤70 字符；`/logout` 后 Login 提示；
  `interval=0`：13.5s 内仅 1 条初始 guide、0 title/0 周期 chat（raw38 13/13、raw0 3/3）。
- void：`respawn dim=unilogin:void gamemode=3`，y=100，x/z=(index-1024)*512+0.5（本次 UUID 例：`(-203775.5,100.0,489984.5)`）；
  `/register` → `respawn minecraft:overworld gamemode=0` 回到原锚点 `(18.5,72.0,85.5)`；`/logout` → 单条 + void/SPECTATOR 同一点；
  `/login` → 回原锚点；**void 中 abrupt disconnect** → 重连先 `login world=minecraft:overworld`（playerdata 不在 void）→
  重新进 void → `/login` 回原锚点；服务端日志 void enter/return 顺序（`.work/e2e/logs/server-final-stop.log`）。
- 防顶号：B1 同用户名（离线同 UUID）/B2 小写变体连接在登录阶段被拒（`loginOk=false`，disconnect 文案
  `already online on another connection`），A 仍在线并可继续命令；C 正常加入；锁定状态 Tab 4 次请求 0 响应，
  认证后 `/reg`→register、`/log`→login+logout、`/chang`→changepassword、`/msg <prefix>`→在线玩家名（hardening 22/22）。

---

## 6. UX_STANDARD 对齐与偏差

与冻结基线（`406c08b`）的差异全部来自 `docs/UX_STANDARD.md` 增补（无 lead 未批准的契约修订；线缆/Schema/API 语义未变）：

1. 配置新增 `protocol.chatReminderDisplay`（默认 `title`）、`protocol.isolationMode`（默认 `lockdown`）；
   `protocol.chatReminderIntervalSeconds` 默认 **10**（0–300，0 仅关周期提醒）；三者写入生成配置、可 `unilogin reload`。
2. 新增 4 个提醒 i18n 键（`unilogin.reminder.title.{register,login}`、`unilogin.reminder.subtitle.{register,login}`）；
   10 语种 **166 键**齐全、placeholder 集合一致；短 guide/单条 logout/绿字/标题去 UniLogin 等文案按标准调整。
3. GUI（`client/UniLoginScreen.java`）：Register/Login 表单名标题（无 UniLogin/First time）、每密码框独立 20×20
   眼睛按钮（代码绘制、Show/Hide tooltip）、Time left/Attempts left 在输入框下/主按钮上、真实 `authDeadline`
   倒计时（单调 clamp）、Attempts 仅 Login 且仅真实 `remainingAttempts`（0xFF 隐藏）、854×480 自适应布局。
   **仅编译 + 策略单测 + 静态核对，未真实客户端验证**（见 §7）。
4. 提醒：默认 `title` 常驻彩色 `[ Register ]`/`[ Login ]` + 每秒副标题倒计时；`chat` 每 10s 单行短提醒；
   `0` 仅 guide。服务端原版 title 包发送，原版客户端/Mod 客户端一致（raw40/38/0）。
5. 保护：客户端本地交互锁 + 弹窗守卫（`MinecraftMixin` / `MultiPlayerGameModeMixin`，**仅编译/静态 refmap/Tab 联调未在真实客户端验证**）；
   服务端取消交互/破坏/放置 + 回发真实方块状态（上下相邻）与背包（ghost 保护）；未认证 Tab 丢弃、防顶号登录阶段拒绝。
   服务端保护逻辑与 Tab/防顶号已 raw 验证；客户端预测层未验（UNVERIFIED）。
6. 隔离：`lockdown` 默认（原行为）；`void` 纯数据空维度（`unilogin:void`）+ SPECTATOR + 每 UUID 512 网格 + 回传锚点/模式 +
   `/logout` 重进 + 断线重连兜底 + title/chat 照常；`safeSpawn`/`inventoryBackup` 默认关闭，同开时按策略回退 lockdown + WARN
   （纯 Java 单测覆盖策略；组合未实机）。
7. 1.20.4 特有增补：Mixin 拆 `server`/`client` 列表 + 手写 SRG refmap（§1.3）；Gradle 8.8（§1.1）。
8. 本轮修复：第 3 次错密聊天路径真实踢出（§4.1）。

---

## 7. 未验证项与限制（诚实声明）

### 7.1 未实机验证 / 仅编译或静态

- **真实 Minecraft 1.20.4 客户端 GUI 与客户端本地 ghost 保护**：本分支未启动真实 Forge/原版 1.20.4 客户端。
  `UniLoginScreen`（标题/眼睛/布局/倒计时/Attempts/854×480）、`ClientState`、`ClientEvents`、`MinecraftMixin`、
  `MultiPlayerGameModeMixin` 只经过编译、refmap 静态校验、`UxPolicyTest` 纯策略单测；**未做真实屏幕截图/点击/本地预测拦截 E2E**。
  `ClientBootstrap` 的 `DistExecutor` 门控仅在 dedicated server 启动中证明未加载客户端类。
- **跨加载器**：本次未与 `1.20.4-Fabric` / `1.20.4-NeoForge` 的服务端互跑（跨加载器验证应由对应实现者/集成的 cross-e2e 补）；
  本分支协议向量（16 向量逐字节）与 raw 线上前缀 `01554c474e000101` 证明应用层字节与契约/同版约定一致，但**不冒充实机跨加载器通过**。
  可与 1.20.4-NeoForge/ Fabric 交换 jar 后直接用同一 raw harness 复测。
- **void 的视觉/客户端真值**：未用真实客户端看“干净天空/无地形截图”；raw 验证了 `respawn unilogin:void SPECTATOR`、
  y=100 网格坐标、服务端维度目录与停服保存 `unilogin:void`、`/register` 回主世界原锚点；客户端 `nonAir=0/entityCount=1`
  需真实客户端确认（UNVERIFIED）。空维度 JSON 与 1.20.1/1.21.1 参考同款（flat + the_void + layers []），Forge 20.4 自动加载已证。
- **TrueUUID 真实模组**：未装真实 TrueUUID；`PremiumFlowTest` 用上游 API stub 验证 `getStatus`/`isPremium()` 反射与 Fail-Closed；
  真实联调未做。`trustNonOfflineUuidAsPremium` 默认 false（未实现其启发式，安全方向关闭）。
- **MySQL / MariaDB / PostgreSQL**：驱动已 shade/relocate，代码路径在；未连接真实数据库实例，仅 SQLite 实机 + H2 单测。
- **代理模式 BUNGEE/VELOCITY**：未实现，按契约 Fail-Closed（IP 特性全关）；仅单测/代码路径，无真实代理链路。
- **客户端配置/按键/弹窗守卫**：`client.json`、`keybind`、其他模组弹窗不能顶掉登录界面的真实行为未验。
- **`pending_restore`/`safeSpawn`/`inventoryBackup` 与 void 同开**：默认关闭；策略回退 lockdown 由纯 Java 测试覆盖，未做组合实机；
  超时踢出、关服踢出未单独跑 raw（fail3 KICK 与 void 中断线重连已跑）。
- **Java 17 以外的运行时**：仅 JDK 17.0.20.1 实测；字节码 major 61。

### 7.2 已知边界/说明

- 客户端 Mixin refmap 必须与 1.20.4 SRG 映射保持一致；升级 Forge/映射或改 Mixin 目标时须同步更新 `unilogin.refmap.json`（`MixinWiringTest` 会校验形态与已登记值）。
- Forge 49 的 `EventNetworkChannel` 为可选频道：无 Mod 的纯原版客户端可入服走聊天；其他 Mod 客户端不发送 UniLogin 载荷即视为无客户端路径。
- `commands.unregister` 默认关闭（契约）；主 E2E 验证了默认拒绝路径，`/unregister` 启用路径由 `CommandFlowTest` 覆盖（测试中显式启用）。
- 1.20.4 服务端日志首次 `config: created default configuration at config.json`、`config` 中 `chatReminderDisplay`/`isolationMode` 为增补键；
  `chatReminderIntervalSeconds` 已按 UX 标准恢复 10。
- 运行/测试产生的 `.work/`（含服务端 world/DB/日志、临时脚本）与 `build/` 均被 `.gitignore` 排除，未入库；
  `docs/evidence/*.json` 为结果摘要（无口令/哈希），可独立审阅。
- 许可证/作者：MITNC-1.0、`Codfish789 <codfish@codfish.top>`（git 提交者已核对）。

---

## 8. 复现步骤（干净环境）

```powershell
# 1) 构建与测试
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.20.4-Forge
.\gradlew.bat --console=plain clean build
# -> build/libs/UniLogin-1.0.0-1.20.4-Forge.jar ; 36 tests

# 2) 安装 Forge 1.20.4 服务端（官方 installer，需网络/代理）
$srv='.work\server-1.20.4'; mkdir $srv
curl.exe -L -o "$srv\forge-installer.jar" https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.4-49.2.13/forge-1.20.4-49.2.13-installer.jar
java -jar "$srv\forge-installer.jar" --installServer
# eula.txt -> eula=true ; server.properties: online-mode=false, server-ip=127.0.0.1, server-port=25904,
#   enable-rcon=true, rcon.port=25905, rcon.password=<local test pw>, level-name=world
# mods/ 仅放 build/libs/UniLogin-1.0.0-1.20.4-Forge.jar
# 启动（JDK17，工作目录 $srv）：
java @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.20.4-49.2.13/win_args.txt nogui

# 3) raw E2E（示例；脚本在 .work/e2e 或 scratch impl-1204-fabric\client）
$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
node .work\e2e\unilogin-e2e-1204.js --port 25904 --label forge-1204 --outDir .work\e2e\out --logDir .work\e2e\logs   # 或 scratch 路径
node .work\e2e\raw40-1204.js --port 25904 ...
node .work\e2e\hardening-forge-1204.js --port 25904 ...
# 配置切换：改 .work\server-1.20.4\config\unilogin\config.json 后 RCON `unilogin reload`（rcon.js）
#   display=chat → raw38-1204.js --expect chat ; interval=0 → raw-interval0-1204.js ;
#   isolationMode=void → raw43-forge-1204.js ; fail3 → command-e2e-1204.js --scenario fail3
```

## 9. 提交与推送

- `8e7ec17` `feat(forge): port UniLogin to Forge 1.20.4 with unified UX standard`（114 文件；33 tests；首个可构建可启动版本）
- `e6355c6` `fix(forge): map Mixin targets to 1.20.4 SRG names and kick on exhausted chat attempts`（refmap + `MixinWiringTest` + fail3 修复 + 回归测试；36 tests）
- 本文件与 `docs/evidence/` 随后的 `docs(verification): ...` 提交；`origin/1.20.4-Forge` 已 push。
- 工作区要求干净（`git status` 无未提交修改；`build/`、`.work/` 忽略）。
