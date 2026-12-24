# UniLogin 1.17.1-Fabric 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过项在 §8 如实标注。本分支为独立 orphan
> `1.17.1-Fabric`，契约基线 `main@406c08b129661d6e4a100897a3e172309221819c`；UX 以 `docs/UX_STANDARD.md`
> 及用户/lead 2026-12-25 最新口径（actionbar 每秒倒计时/次数、10 语种、迟到 ClientSettings 全量刷新、
> **默认 `void` + 完全移动冻结**、void 仅为数据包维度）为准。所有 raw 测试账号/口令均为一次性测试数据，仅存在于 scratch。

## 0. 结论摘要

| 项 | 结果 |
| --- | --- |
| 构建 | `./gradlew clean build --offline --no-daemon --console=plain`（JDK 17.0.20.1）**BUILD SUCCESSFUL**；`8 actionable tasks: 8 executed`（`final-build.log`） |
| 产物 | `build/libs/UniLogin-1.0.0-1.17.1-Fabric.jar` 唯一 jar，**21,785,705 bytes**，sha256 `974895e3a801749bdd3f093bc0a875df879e855a7b9c3664f473baef3fd3556f`；真实服务端实测使用**同一 sha** 的 jar |
| 字节码 | Java 17 / **major 61**（`UniLoginFabric.class`、`KeyboardInputMixin.class`、`IsolationPolicy.class` 等 `javap -verbose` 实测）；不 shade MC / Fabric API / Loader（`net/minecraft/*`、`net/fabricmc/fabric/*`、`net/fabricmc/loader/*` 类均为 0），`META-INF/jars` 嵌套 jar 为 0（运行库扁平并入主 jar） |
| 自动化测试 | **87 tests / 13 suites / 0 failures / 0 errors / 0 skipped**（`build/test-results/test/TEST-*.xml`） |
| 真实 Dedicated Server | Fabric Loader 0.16.14 + Fabric API 0.46.1+1.17（Modrinth 正式 fat jar，mod id `fabric`）+ MC 1.17.1，真实启动 `Done (29.915s)!`、SQLite ready、`unilogin:void` 从数据包加载并保存；`server1.out` 426 行、**0 ERROR/Exception**，`server1.err` 空；优雅停服 exit |
| raw 协议 E2E | **7 个最终场景合计 139/139 检查 PASS**：full 23、command main 26、fail3 8、timeout 4、title/actionbar/locale 32、void 默认冻结/回传/登出/次数 29、chat/0/lockdown/ghost 17 |
| 默认隔离 | fresh config `protocol.isolationMode="void"`；未认证玩家被送入数据包维度 `unilogin:void`（SPECTATOR），移动被即时纠正（无 250ms 节流），可看视角、不可离开/交互；认证后回原世界/原 gamemode 可动；`/logout` 重进 void 固定点 |
| chat `/login` 第 3 次错密 | **KICK(25) 帧 `05554c474e00010500190000000000000000` + 原版 disconnect `Too many failed password attempts. Connection closed.`**（fail3 8/8；actionbar 实测 Attempts 3→2→1） |
| 数据库/审计/脱敏 | SQLite WAL、停服后仅 `unilogin.db`（77,824B）；10 个一次性账号、全部 `$unilogin$bcrypt-sha256$12$…` 80 字符、`uuid=NULL`、`failed_attempts=3` 命中错密账号；审计 38 行合法 JSON（REGISTER 10 / LOGOUT 9 / PASSWORD_CHANGE 2 / ADMIN_CMD 17，无 LOGIN、无敏感键）；18 个运行目录/输出文件扫描测试口令明文 **0 命中** |
| 真实 1.17.1 客户端 GUI/视觉/本地移动锁 | **UNVERIFIED**（无真实 1.17.1 客户端运行；仅编译、refmap 目标解析、`Fabric1171AdaptationTest` 与纯 JVM 策略测试；raw 为协议级客户端，见 §8） |

---

## 1. 构建环境、工具链与产物

| 项 | 值 |
| --- | --- |
| 构建 JVM | `C:\Program Files\Java\jdk-17.0.20.1`（`JAVA_HOME` 显式指向；JDK 17.0.20.1） |
| Gradle | wrapper `gradle-8.8-bin`（`gradlew`/`gradlew.bat`/`gradle/wrapper/*` 入库） |
| Minecraft / 映射 | `1.17.1` / Yarn `1.17.1+build.65`（v2，protocol 756） |
| Loader / Fabric API | Fabric Loader `0.16.14`；Fabric API `0.46.1+1.17`（其 umbrella mod id 在 1.17.1 为 **`fabric`**，`fabric.mod.json` 依赖 `"fabric": "*"`；Fabric API 模块为独立 mod，服务端实测安装 Modrinth 正式 fat jar `fabric-api-0.46.1+1.17.jar` 1,207,739B，内含 46 个嵌套模块） |
| Loom / Java | Fabric Loom `1.7.4`，`options.release = 17`，toolchain 17 |
| 网络说明 | 首次依赖解析时 `maven.fabricmc.net` 直连超时，临时经本机代理 `127.0.0.1:7897` 下载（仅本机临时设置，**未提交**；`gradle.properties` 已确认无 `systemProp.*`）；最终 clean build 使用 `--offline`（依赖已缓存）完成，`Fabric1171AdaptationTest.gradlePropertiesPin1171FabricToolchain` 守护不提交本地代理/系统属性 |
| 最终命令 | `$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'; .\gradlew.bat -p D:\Project\UniLogin-worktrees\1.17.1-Fabric clean build --offline --no-daemon --console=plain` → `BUILD SUCCESSFUL in 49s`，日志 `D:\Project\UniLogin-scratch\impl-1171-fabric\final-build.log` |
| 产物 | `D:\Project\UniLogin-worktrees\1.17.1-Fabric\build\libs\UniLogin-1.0.0-1.17.1-Fabric.jar`（`build/libs` 内唯一文件）；大小 21,785,705；sha256 `974895e3a801749bdd3f093bc0a875df879e855a7b9c3664f473baef3fd3556f`；与服务端运行过的 `server\mods\UniLogin-1.0.0-1.17.1-Fabric.jar` sha 完全一致 |
| jar 条目 | 共 3724 项；含 `fabric.mod.json`（`minecraft ~1.17.1`、`java >=17`、`fabricloader >=0.15.0`、`fabric *`、`jars: []`）、`unilogin.mixins.json`、`unilogin.client.mixins.json`、`UniLogin-1.0.0-1.17.1-Fabric-refmap.json`、`data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`、`META-INF/LICENSE-UniLogin`；`net/minecraft/*`=0、`net/fabricmc/fabric/*`=0、`net/fabricmc/loader/*`=0、`META-INF/jars/*.jar`=0 |
| Git | 分支 `1.17.1-Fabric`（orphan；根 `fc8fa6f`），作者/提交者 `Codfish789 <codfish@codfish.top>`，已推 `origin/1.17.1-Fabric`；`build/`、`.gradle/`、`run/`、`logs/`、DB、config 均被 `.gitignore` 排除 |

## 2. 自动化测试（87 / 13 suites，全过）

`./gradlew test` 由 `clean build` 执行；JUnit XML 位于 `build/test-results/test/TEST-*.xml`。

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `api.ApiSignatureTest` | 4 | 公共 API 方法集与契约一致 |
| `core.I18nAuditApiTest` | 8 | 10 语种 ×167 键 parity；`unilogin.reminder.actionbar` 10 语种本地化（`{seconds}`/`{attempts}` 金色加粗、标签灰、`&8·`、非英文语种无硬编码英文标签）；en_us 与 zh_cn 实际文案（`Time left: 49s`、`Attempts left: 2`；`剩余时间：N 秒 · 剩余次数：N`）；subtitle 仅命令、无占位符/倒计时/次数/`Use `；审计脱敏与事件枚举 |
| `core.client.ReminderStyleTest` | 6 | 常驻 title 策略、渐变、倒计时取整/边界、`remainingAttemptsForDisplay`（3/2/1/0/254，0xFF/255/-1→0）、**迟到 locale 刷新策略**（仅未认证 CHAT + 已显示 title + title 模式 + interval>0 才重发；同 locale/已认证/GUI/title 未显示/display=chat/interval=0 均不重发）、actionbar 1s 刷新常量 |
| `core.client.ClientViewPolicyTest` | 7 | 表单标题、attempts 仅 LOGIN 且真实值、deadline 只可拉早、未注册只 `/register` 指引、本地 ghost 锁状态、logout 单条/按钮策略等 |
| `core.client.ClientResetPolicyTest` | 4 | 重连/reset 竞态策略 |
| `core.config.ConfigAndUtilTest` | 10 | 配置默认值/解析/写回/非法回退/reload、CIDR/IP；**`isolationMode` 默认 `void`、显式 `lockdown`、非法/非字符串/缺失→`void`+WARN、reload 切换**；reminder 默认 10/title |
| `core.db.DatabaseTest` | 11 | SQLite WAL/只读池/写串行/并发、FAIL-CLOSED、BCrypt-SHA256 存储、失败计数/临时封禁、pending_restore、多后端选择路径 |
| `core.isolation.IsolationPolicyTest` | 4 | **默认 `void`**、非法→`void`、显式 `lockdown` 保留、`safeSpawn`/`inventoryBackup` 同时开启→回退 lockdown、UUID 网格分散/有界、返回维度永不接受 void |
| `core.protocol.ProtocolVectorsTest` | 9 | 契约 `protocol-vectors.json` 全部向量字节级；wire `[u8 type]||appFrame` |
| `core.protocol.NonceLedgerTest` | 5 | nonce 一次性/原子消费/过期/重放 |
| `core.security.SecurityKATTest` | 6 | BCrypt-SHA256 75 字符策略、KAT、危险字符/不 trim/错误密码不套用新密码策略 |
| `core.restore.RestoreCodecTest` | 3 | pending_restore gzip/sha 校验/边界 |
| `fabric.Fabric1171AdaptationTest` | 10 | 1.17.1 工具链/元数据、Universal 入口与 mixin 环境隔离、**refmap 37 个目标全部解析到 1.17.1 intermediary**（含 `onGameMessage`/`onSignUpdate`/`onMerchantTradeSelect`/`tickMovement`/`tick`；旧 1.18.2/1.19.4 名称不存在）、服务端 Mixin 目标精确描述符（`onGameMessage`、`getLanguage`、`getServerWorld`、`damage` 等）、客户端 Mixin 目标（`MinecraftClient#doAttack/doItemUse/handleBlockBreaking/setScreen` 均 void、`ClientPlayerInteractionManager#interactBlock(ClientPlayerEntity,ClientWorld,Hand,BlockHitResult)`/`interactItem(PlayerEntity,World,Hand)`、`ClientPlayerEntity#tickMovement`、`KeyboardInput#tick(boolean)` + `Input` 公开字段）、1.17.1 提醒包（`OverlayMessageS2CPacket(Text)` 等）与 `LiteralText`、**Gson 2.8.0 兼容扫描**（主源码无 `JsonParser.parseString/parseReader`、无原生 `JsonObject.keySet`、无裸 `deepCopy`；`J8` 存在）、**void 数据包为 1.17.1 codec 格式**、文档/UX 副本齐全 |

测试总数：`4+8+6+7+4+10+11+4+9+5+6+3+10 = 87`；`<testsuite failures="0" errors="0" skipped="0">` 全通过（无删除失败测试/跳过核心断言）。

## 3. 1.17.1 平台适配（已验证事实与守护）

- **Fabric API 依赖 id**：1.17.1 的 Fabric API 0.46.1+1.17 umbrella mod id 为 `fabric`（其 Maven 产物仅 2,350B 元数据 jar；正式 Modrinth fat jar 1,207,739B 含 46 嵌套模块，`fabric.mod.json` id=`fabric`）。本分支 `fabric.mod.json` 依赖 `"fabric": "*"`；最初误写 `"fabric-api"` 导致真实服务端 Mod resolution failed（`HARD_DEP_NO_CANDIDATE`），已修复并真实启动验证；`Fabric1171AdaptationTest` 断言该 id。
- **网络**：Fabric API 0.46.1+1.17 的 `ServerPlayNetworking.registerGlobalReceiver(Identifier, …)` / `ClientPlayNetworking` 通道 API；无 Configuration 阶段、无 `FabricPacket`；wire 仍为 `[discriminator u8 = messageType] || appFrame`。raw full 23/23 实际跑通 Challenge/ClientHello/ModeState/OpenGui/ModeSwitch/AuthSubmit(LOGIN/REGISTER/wrong password)/AuthResult/KICK。
- **聊天/命令**：Yarn 1.17.1 无 `CommandExecutionC2SPacket`/`onChatMessage`/`onCommandExecution`；聊天与 `/` 命令都经 `ServerPlayNetworkHandler#onGameMessage(ChatMessageC2SPacket)`。`ServerPlayNetworkHandlerMixin` 在 `onGameMessage`（同时含 `onSignUpdate`/`onMerchantTradeSelect`）拦截；`ServerPlayerEntityMixin#damage` 实现锁定伤害免疫（1.17.1 无 `ServerLivingEntityEvents`/`ServerMessageEvents`）。
- **客户端移动锁（P0 2026-12-25）**：新增 `ClientPlayerEntityMixin`（`@Inject tickMovement HEAD cancellable` → `ClientAuthState.isInteractionLocked()` 时取消，本地不模拟移动/重力/速度/预测）与 `KeyboardInputMixin`（`@Inject tick(boolean) TAIL` → 锁定期间清零 `movementForward/movementSideways/jumping/sneaking`）；仅客户端 mixin 配置加载（`environment: client`），dedicated server 不加载。鼠标视角/相机旋转不经 `tickMovement`，保持可用。服务端另做权威冻结（§5）。
- **GUI**：`MatrixStack` + `DrawableHelper.fill` + `FontRenderer.drawWithShadow`；`new LiteralText(…)`（无 `Text.literal`）、`new ButtonWidget(x,y,w,h,Text,PressAction)`（无 `builder`/`Tooltip`/`setTooltip`）；屏幕内自行绘制 hover tooltip；modal 关闭钩子为 `onClose()`（1.17.1 无 `Screen.close()`）；`MinecraftClient#doAttack/doItemUse/handleBlockBreaking` 均 void（Mixin 用 `ci.cancel()`）；`ClientPlayerInteractionManager#interactBlock` 4 参（含 `ClientWorld`）、`interactItem` 3 参（含 `World`）。`Fabric1171AdaptationTest` 用真实 1.17.1 named 类反射核对目标描述符，refmap 37 项全部解析。
- **服务端 API**：`ServerPlayerEntity#getServerWorld()`（1.17.1 无协变 `getWorld()`）；命令注册为 `command.v1`（`(dispatcher, dedicated)`）；维度查找 `RegistryKey.of(Registry.WORLD_KEY, id)` + `server.getWorld(...)`（`net.minecraft.util.registry`）；`ServerCommandSource#getPlayer()` 受检异常适配。
- **Gson 2.8.0**（MC 1.17.1 自带）：无 `JsonParser.parseString/parseReader`、无 `JsonObject.keySet`、`deepCopy` 非 public。`UniLoginConfig`/`I18n`/`ClientConfig`/`ClientLang` 全部改为 `new JsonParser().parse(...)` + `core.util.J8`（`deepCopy`/`keys`）；`Fabric1171AdaptationTest.gson280CompatibilityShimsStayInPlace` 扫描主源码并断言；`ConfigAndUtilTest`/`I18nAuditApiTest` 真实解析通过。
- **1.17.1 提醒包**：`TitleFadeS2CPacket(0,1_000_000,0)`、`TitleS2CPacket`、`SubtitleS2CPacket`、`OverlayMessageS2CPacket(Text)`、`ClearTitleS2CPacket(true)` 均存在于 1.17.1 Yarn（`Fabric1171AdaptationTest` 反射 + raw 实测收到 `set_title_time`/`set_title_text`/`set_title_subtitle`/`action_bar`/`clear_titles`）。

## 4. 真实 Dedicated Server + raw 协议 E2E（1.17.1 / protocol 756）

环境：`D:\Project\UniLogin-scratch\impl-1171-fabric\server`（Fabric installer 2.0.1 生成 `fabric-server-launch.jar`；`mods/` = Modrinth `fabric-api-0.46.1+1.17.jar` + 本分支 jar；`server.properties`: `online-mode=false, level-type=minecraft\:flat, enable-rcon=true, rcon.port=25942` 等；RCON 口令/测试账号为一次性本地数据，不入库）。服务端启动：`Started pid` → `[02:45:16] [UniLogin] Fabric 1.17.1 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage=SQLITE (ready)` → `[02:45:47] Done (29.915s)!` → `[02:45:47] [UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`；`server1.out` 无 ERROR/Exception（详见 §5/§6）。

raw 客户端：Node v24.21.0 + `minecraft-protocol 1.68.0`（`minecraft-data 1.17.1`，protocol 756），仅存 scratch `impl-1171-fabric\client\`；不含真实客户端 Mod 代码。1.17.1 包名与 1.19.4 不同的地方（`chat` 取代 `system_chat`、`block_dig` 无 `sequence`、`respawn.worldName` 直接给出维度）已按 1.17.1 协议实测适配。

| # | 场景 / 配置 | 结果 | 证据（`impl-1171-fabric\results\` / `logs\`） |
| --- | --- | --- | --- |
| 4.1 | **raw full**（默认 config void/10/title；Challenge→ClientHello→ModeState/OpenGui→ModeSwitch(CHAT)→LOGIN unknown→REGISTER→LOGIN→wrong pw→LOGOUT→correct LOGIN） | **23/23 PASS**：Challenge wireLen 370 前缀 `01554c474e000101`；ClientHello 21B 前缀 `11554c474e000111`；`ERR_INVALID_PASSWORD(1)` 带 remainingAttempts 3→2；新 Challenge 新 nonce；REGISTER OK / LOGIN OK `authMethod=1`；无解密/协议错误 | `raw1171-full-2026-12-24T18-46-22-229Z.json`；`logs/client-raw1171-full-…log` |
| 4.2 | **command main**（纯原版/无 ClientHello 聊天命令路径，默认 void） | **26/26 PASS**：初始单条短 `/register` guide；未认证命令拦截；`/register` 不一致拒绝→成功；`/logout`；`/login` 错/对；`/changepassword`；`/unregister` 默认禁用拒绝且保留；已认证拒绝重复注册；`/unilogin help`；非 OP 拒绝；无占位符残留 | `command-cmd1171-main-main-2026-12-24T18-49-27-028Z.json`；`logs/cmd-main.out` |
| 4.3 | **fail3**（ClientHello `preferredUiMode=CHAT`；`/register`→`/logout`→3 次错 `/login`） | **8/8 PASS**：前 2 次 `Incorrect password.`+新 Challenge、不踢；第 3 次聊天仍回 `Incorrect password.`，同时**协议 KICK(25) 帧 `05554c474e00010500190000000000000000`** + 原版 disconnect `Too many failed password attempts. Connection closed.`；账号 `failed_attempts=3` | `command-cmd1171-fail3-hello-fail3-2026-12-24T18-51-35-414Z.json`；`logs/cmd-fail3.out` |
| 4.4 | **timeout**（`protocol.authTimeoutSeconds=10` 经 reload；hello CHAT 后不认证） | **4/4 PASS**：`KICK(26)` 帧 `05554c474e000105001a0000000000000000`；disconnect `Login timed out (10s). Please reconnect and log in.`；`elapsedSinceLogin=10212ms` | `command-cmd1171-timeout-hello-timeout-2026-12-24T19-00-25-765Z.json`；`logs/cmd-timeout.out` |
| 4.5 | **title/actionbar/locale**（默认 void/10/title；**无 ClientHello 的 vanilla 客户端**） | **32/32 PASS**：`[ Register ]` 多色渐变（≥4 色）+ 加粗彩色方括号；subtitle 仅 `/register <password> <confirm>`（无数字/次数/Time left）；actionbar `Time left: 58s · Attempts left: 3`（金色加粗数字、灰标签、单行）；fade `0/1000000/0` 仅 1 次不重发；每秒 actionbar 递减（58→57→56）且 title 不重发；**迟到 `settings(zh_cn)` 一次性刷新 title `[ 注册 ]` + subtitle `/register <密码> <确认密码>` + actionbar `剩余时间：56 秒 · 剩余次数：3`**，后续仍中文按秒递减；`/register` 后 `clear_titles(reset=true)` + 空 actionbar + 单行绿字 `注册成功，已自动登录。` + 回 overworld/SURVIVAL（respawn `minecraft:overworld`, gameMode 0），之后 2.3s 无 title/actionbar；**ClientHello `locale=zh_cn` 初始即中文**（`[ 注册 ]`、`/register <密码> <确认密码>`、`剩余时间：60 秒 · 剩余次数：3`），随后迟到 `settings(en_us)` 三项一起刷新回英文 | `ux1171-title-actionbar-locale-2026-12-24T18-57-42-470Z.json`；`logs/ux-title.out` |
| 4.6 | **void 默认 + 完全冻结 + 回传 + /logout + attempts/踢出**（默认 config，无 ClientHello vanilla 客户端，RCON 真值） | **29/29 PASS**：进入 `unilogin:void` SPECTATOR(3) 于 UUID 网格点（如 `(183296.5,100,-491519.5)`）；`position_look(+4,+3)` 被**即时**纠正回 spot（回复延迟 44ms，保留 yaw=77/pitch=-12）；紧接第二次移动（旧 250ms 窗口内）47ms 内再纠正；3 个连发移动包各得 1 次即时纠正（3 回复）；旋转-only `look(135,-22)` 允许且 RCON `Rotation=[135,-22]`、无纠正；随后移动仍被纠正且回显新视角；RCON `Pos` 始终=spot、`playerGameType=3`；title 不因纠正重发；`/register` → overworld/SURVIVAL、RCON `Pos` 回主世界、`playerGameType=0`，随后小步移动被服务端接受（RCON Pos 实际变化，无拉回）；`/logout` → 恰 1 条短行 `[UniLogin] Logged out. /login <password> or /login gui`（vanilla COMMAND_HINT；点击式 `[Window login]` 属 ClientHello-CHAT 路径）→ 重进 void 同 spot/SPECTATOR、常驻 `[ Login ]` + `/login <password>` + `Time left: 59s · Attempts left: 3`；错 `/login` #1 → actionbar `Attempts left: 2`、#2 → `1`、#3 → 原版 disconnect `Too many failed password attempts. Connection closed.`（vanilla 无 KICK 帧，符合仅向兼容客户端发 KICK 的契约；带 hello 的 KICK25 由 4.3 覆盖） | `ux1171-void-freeze-actionbar-attempts-2026-12-24T19-00-06-554Z.json`；`logs/ux-void.out` |
| 4.7 | **chat 显示 / interval=0 / 显式 lockdown / ghost 保护** | **17/17 PASS**：`chatReminderDisplay=chat` → 无 title/actionbar；初始 1 条 `/register` guide；~10.06s 后首条单行 `[UniLogin] /register <password> <confirm> (48s)`、再 ~9.9s `(38s)`，无 `/login`；认证后停止；`interval=0` → 仅初始 guide，11.5s 内 0 title/0 actionbar/0 chat reminder；显式 `isolationMode=lockdown` → 无 void respawn、留在 overworld 出生点，title+actionbar 仍显示；RCON 放石头于脚下 → 未认证 `block_dig` 被取消并收到 3 次 `block_change(stone,type=1)` resync、RCON 石头仍在；`/register` 成功切 creative 后同包使 `block_change(air,type=0)` 且 RCON `minecraft:air` → 认证后可挖并持久；认证清 title/actionbar | `ux1171-chat-zero-lockdown-ghost-2026-12-24T19-02-17-473Z.json`；`logs/ux-modes.out` |

**最终有效场景合计：23 + 26 + 8 + 4 + 32 + 29 + 17 = 139 项 PASS / 0 FAIL。**

> 调试过程与 harness 修正（保留失败记录，不冒充通过；均非产品缺陷）：
> - `command-cmd1171-main-main-…18-46-59…json`（0/26 判定失败）：1.17.1 无 `system_chat` 包，脚本只监听 `system_chat` → 补 `chat`（`position 0/1` 系统消息、`position 2` 为 actionbar）后 26/26；`…18-49-27…` 为最终 PASS。
> - `command-cmd1171-fail3-hello-fail3-…18-49-57…json`：脚本在 login 后固定 150ms 盲发 ClientHello，早于 1.17.1 异步生成的 Challenge（服务端当时尚未 `onPrepared`，回 `invalid_state`）；改为**收到 Challenge(0x01) 后再发 ClientHello**（符合协议）后 8/8 PASS；另我的首版 `helloHex` 用 u16 长度，实测 1.17.1 ClientHello 字符串为 u8 长度（`05 en_us 02 05 1.0.0`），修正后 `hello locale=zh_cn` 生效。
> - `ux1171-title-actionbar-locale-…18-55-38…json`（28/32）：检查条件把“未发送 hello”误写成“未收到任何 auth 帧”；zh_cn 下成功文案为“注册成功，已自动登录。”；上述 harness 问题修正后 32/32。
> - `ux1171-void-freeze-actionbar-attempts-…18-58-49…json`（26/29）：① 认证后移动方向撞地形（服务端 vanilla `moved wrongly!`，非本模组拉回）→ 改为四向小步实测至少一向被接受；② `/logout` vanilla 无 hello 为 `/login <password> or /login gui` 提示（非 `[Window login]`）；③ raw vanilla 无 hello 时服务端按契约不发 KICK 帧（`s.hello=false`），只 disconnect；KICK25 帧由带 hello 的 fail3 验证；修正后 29/29。服务端 `server1.out` 中该次 `moved wrongly!` 属原版地形碰撞日志，无 ERROR。
> - 第三方 raw 工具 `minecraft-protocol` 在 1.17.1 不会自动发送 `settings`；迟到语言刷新由测试显式发送 `settings` 包触发（与真实客户端切语言等价）。

## 5. 默认 void 隔离：仅数据包维度、无 Java 注册、完全冻结（P0 2026-12-25）

**用户要求**：未登录/未注册**默认**看到虚空、SPECTATOR、完全无法移动（2b2t 等待服风格）；`unilogin:void` 不注册在服务端 Java 维度，而是数据包定义。

- **仅数据包 JSON**：jar 内 `data/unilogin/dimension/void.json`（`type: unilogin:void`，`generator.type: minecraft:flat`，`biome: minecraft:the_void`，`layers: []`，1.17.1 codec 用 `"structures": {"structures": {}}`）与 `data/unilogin/dimension_type/void.json`（1.17.1 codec：`natural:false`、`has_skylight:true`、`min_y:-64`、`height:384`、`logical_height:384`、`infiniburn:"minecraft:infiniburn_overworld"`、`effects:"minecraft:overworld"`，无 1.18+ `monster_spawn_*` 字段）。`grep -n 'Registry.register|DimensionType|DimensionOptions|WorldDimensions' src/main/java` → **无匹配**；Java 中仅用 `RegistryKey.of(Registry.WORLD_KEY, id)` + `server.getWorld(...)`/`getOverworld()` **查找**已由数据包加载的维度（`ProtectionManager.java:126/272/395`、`UniLoginServer.java:1418`），无任何维度/World 注册代码；Java 源码不引用 `void.json`（自动加载）。`Fabric1171AdaptationTest.voidDimensionDatapackUses1171CodecFormat` 守护 JSON 格式；`pom`/构建无额外维度模块。
- **真实服务端加载证据**：启动日志 `Done` 后 `isolationMode=void … isolated in unilogin:void`；raw 客户端 `login.worldNames` 实测包含 `["minecraft:overworld","minecraft:the_nether","minecraft:the_end","unilogin:void"]`；join 后 `respawn worldName=unilogin:void gamemode=3`、`position y=100` 网格远点；停服日志 `Saving chunks for level 'ServerLevel[world]'/unilogin:void`、`ThreadedAnvilChunkStorage (world): All chunks are saved`、`ThreadedAnvilChunkStorage: All dimensions are saved`、`All dimensions are saved`；全程 `server1.out` 0 ERROR / 0 Exception、无 `void-dimension-missing` 告警、无回退 lockdown。
- **默认配置**：fresh `config/unilogin/config.json` 实测 `isolationMode="void"`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`、`authTimeoutSeconds=60`、`minSubmitIntervalMs=750`、`bcryptCost=12`、密码 6–64；`ConfigAndUtilTest` 覆盖默认 void、显式 lockdown、非法/非字符串/缺失→void+WARN、reload 切换；`IsolationPolicyTest` 覆盖默认/回退。
- **完全冻结（服务端权威）**：`ProtectionManager.enforce` 对 `isolationVoidActive` 会话：任何位置偏差（>0.001）或维度逃离（wrongDimension）**同一 tick 立即纠正**（无 250ms 节流；`voidFrozen` 分支直接 `refreshPositionAndAngles` + `requestTeleport`/跨维 `teleport`），并保持 SPECTATOR（非 SPECTATOR 即强制改回）；`UniLoginServer.onMovePacket` 对 void 会话每个改变位置的包**立即** `requestTeleport(anchor, yaw, pitch)`（不回退到 250ms 节流）；`ServerPlayNetworkHandlerMixin#onPlayerMove` 取消所有改变位置的包，**旋转-only 包放行**（允许看视角）；速度/摔落/火/氧气/饥饿/容器/载具/伤害持续清零/拦截；挖掘、放置、使用、攻击、交互、容器、创造背包、丢物品、Tab 补全、非白名单命令全部取消。raw 4.6 实测：移动回复 44ms/47ms、连续 3 包 3 纠正、look-only 更新服务端 Rotation、RCON Pos 恒为 spot、gamemode=3、title 不闪断。
- **客户端本地锁移动输入**：`ClientPlayerEntityMixin#tickMovement HEAD cancel` + `KeyboardInputMixin#tick TAIL` 清零四轴/跳/潜行（`ClientAuthState.isInteractionLocked()`），与既有 `MinecraftClientMixin`/`ClientPlayerInteractionManagerMixin` 本地交互锁共同作用；仅 `environment: client` 配置。**真实客户端运行时未实测（§8）**；目标方法与 refmap 已由 `Fabric1171AdaptationTest` 对 1.17.1 Yarn 类验证。
- **认证后/登出/兜底**：`/register`、`/login` 成功 → `restoreFromVoid` 恢复原 gamemode 并传回保存的原维度/坐标（4.6：overworld/SURVIVAL，RCON Pos 回主世界，小步移动被接受）；`/logout` 重锁 → 重新保存当前主世界点、进 void 同 spot/SPECTATOR（4.6）；超时/kick/disconnect/停服前 `disconnect`/`onPreDisconnectRestore` 先 `restoreFromVoid` 再清 title/actionbar（timeout 4.4、踢出 4.3/4.6 日志 `void isolation: … returned to minecraft:overworld …` 后 `lost connection`）；崩服遗留 void playerdata → `refreshAnchor` 检测 `joinedInVoid` 先 `rescueFromVoid`（overworld 安全出生点 + 非旁观默认 gamemode）再进 void（`IsolationPolicyTest`/代码路径；**真实 kill -9 崩服实验未做**）。
- **与 `safeSpawn`/`inventoryBackup`**：任一开启时 `effectiveMode` 回退 `lockdown` + WARN（单测覆盖；默认两者关闭，未做组合实机）。

## 6. 数据库、审计、脱敏与停服（真实服务端数据）

检查脚本：`D:\Project\UniLogin-scratch\impl-1171-fabric\dbcheck.py`（bundled Python 3，只读 `unilogin.db` + 扫描运行目录；输出 `dbcheck.out`）。

- 数据库：`config/unilogin/unilogin.db` 77,824 bytes；停服后无 `-wal`/`-shm`（WAL checkpoint 完成）；`pragma integrity_check=ok`、`journal_mode=wal`（运行期）；表：`unilogin_accounts`、`unilogin_ip_bans`、`unilogin_meta`、`unilogin_pending_restore`（+ `sqlite_sequence`）；`unilogin_meta`: `schema_version=1`、`registration_gate=0`；`ip_bans=0`、`pending_restore=0`。
- 账号（10 个一次性账号）：全部 `auth_source=OFFLINE`、`uuid=NULL`、`offline_uuid` 已填；`password_hash` **全部 80 字符、`$unilogin$bcrypt-sha256$12$…` 前缀（bad_hash_format=0）**；`failed_attempts=3` 恰好为 2 个错密踢出账号 + 1 个 fail3 账号（`CMMY1X44FQ` / `UV8D944F51` / `UVAD58E1C5`），其余 0。
- 审计：`server/logs/unilogin-audit.log` 38 行合法 JSON；事件 `REGISTER=10, LOGOUT=9, PASSWORD_CHANGE=2, ADMIN_CMD=17`；**无 `LOGIN`、无 `HASH_UPGRADE`/`IDLE_TIMEOUT`**；字段固定（`ts/time/event/level/actor/actorUuid/actorIp/action/target/targetUuid/result/reason/detail`）；敏感键（password/hash/salt/token/secret/key…）出现 **0** 次。
- 明文扫描：对 `server` 运行目录（`config/`、`logs/`、`unilogin.db`、`unilogin-audit.log`、`server1.out/err` 等 18 个文件；排除 `libraries/world/mods/versions/.fabric`）搜索本次所有一次性测试口令 → **0 命中**；`server1.out`/`server1.err` 无口令/哈希/盐/私钥；raw 日志显示提交密文（RSA/AES）且不打印密码。
- 停服：RCON `unilogin reload`（`Configuration and language files reloaded.`）+ `stop` → `Stopping the server` → `[UniLogin] stopped; sessions cleared=0` → 保存 `unilogin:void` → `Thread RCON Listener stopped`；JVM 退出，`server1.err` 0 bytes。

## 7. 功能对照（任务书 / 契约 / UX 标准 / 用户 2026-12-25 新口径）

| 要求 | 状态与证据 |
| --- | --- |
| 1.17.1 + Fabric Loader 0.16.x + Fabric API 真实版本 + Loom/Yarn + Java17/major61；唯一命名 jar；不 shade MC/Fabric API；flat 依赖 | ✅ 真实 clean build + 服务端启动；major 61；jar 条目统计；运行库扁平（BCrypt/SQLite 等 worker 线程可用，raw 注册/登录/错密全走哈希） |
| BCrypt-SHA256（75 字符策略、cost12、不 trim、LOGIN 不套新密码策略、Fail-Closed） | ✅ `SecurityKATTest`；真实 DB 80 字符 `$unilogin$bcrypt-sha256$12$`；fail3/command 错密路径 |
| RSA-2048 OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM、nonce 一次性/防重放、单在途/冷却/有界池、无 `Thread.sleep` | ✅ `ProtocolVectorsTest`/`NonceLedgerTest`/`ProtocolCrypto` KAT；raw full 真实加密提交（密文长度 355 等） |
| 注册/登录/改密/登出/注销/管理员/别名/权限 | ✅ command main 26/26（`/unregister` 默认禁用拒绝）；管理命令/别名矩阵与 OP4 权限由 JUnit/命令注册测试覆盖，未逐条实机 |
| 账号临时封禁/IP 注册限制/IP 会话/代理护栏/Fail-Closed | ✅ 单测 + DB 路径；真实服务端回环网络仅验证基础路径；未做真实 IP 封禁/代理转发 E2E（§8） |
| SQLite WAL/只读池/写串行/停服排空/多 JDBC | ✅ SQLite 真实服务端 + `DatabaseTest`；H2/MySQL/MariaDB/PostgreSQL 仅依赖打包与单测路径（§8） |
| 审计日志/脱敏/控制台无明文 | ✅ 38 行审计、敏感键 0、明文扫描 0 |
| 10 语种/key parity/短文案 | ✅ `I18nAuditApiTest`（167 键 ×10、actionbar/subtitle 本地化）；raw 实测 en_us / zh_cn、未注册仅 `/register`、单条 logout 文案、绿字、无占位符 |
| AuthMe GUI（Register/Login 标题、无 UniLogin/first-time、每密码框右眼睛图标、Time/Attempts 输入框下、真实 authDeadline/attempts、小窗 854×480、绿字） | ⚠️ 代码已按 1.17.1 适配并编译/静态目标核对（`LoginScreen` 使用 `<密码>` 占位等；`ClientViewPolicyTest`/`ClientResetPolicyTest` 通过）；**真实 1.17.1 客户端渲染/点击/眼睛/小窗未实测（§8）** |
| 默认 10s `chatReminderIntervalSeconds`、`chatReminderDisplay=title|chat`、0 仅 guide | ✅ 配置测试 + raw 4.5/4.7：title 常驻 title+command subtitle+每秒 actionbar；chat 每 10s 单行 `(48s)/(38s)`；0 仅 guide；非法回退/WARN 在 `ConfigAndUtilTest` |
| 常驻彩色渐变主标题 + subtitle 仅命令 + **actionbar `Time left: Ns · Attempts left: N`**（秒递减、Attempts 真实 3→2→1、Register/Login 都显示） | ✅ raw 4.5（en/zh 实际文本、颜色、渐变色数、每秒递减、fade 不重发）；raw 4.6（Register 3；/logout Login 3→2→1 与最终踢出）；10 语种 `I18nAuditApiTest` |
| **无 Mod/no-hello 也收到** title+subtitle+actionbar；认证/GUI/切 chat/interval=0/断开清 title+actionbar | ✅ raw 4.5/4.6/4.7 均为无 ClientHello vanilla raw 客户端；清除实测 `clear_titles(reset=true)` + 空 `action_bar`；timeout/kick 前 restore+clear；显示 chat/0 时无 title/actionbar |
| **迟到 ClientSettings 刷新 title+subtitle+actionbar（非只 actionbar）**；hello locale 初始生效 | ✅ raw 4.5：迟到 `settings(zh_cn)` 后三项齐变中文（title `[ 注册 ]`、subtitle 中文命令、actionbar `剩余时间：…`）；hello `locale=zh_cn` 首帧即中文；`ReminderStyleTest` 6 项策略覆盖（同 locale/认证/GUI/chat/0 不重发） |
| 客户端本地封锁（攻击/挖/放/交互）+ 服务端 cancel/BlockUpdate resync，无 ghost | ✅ 服务端：raw 4.7 lockdown 石头未认证 `block_dig` 取消 + 3 次 `block_change(stone)` + RCON 石头仍在；认证后 creative 破坏 `block_change(air)` + RCON air；客户端本地：交互锁既有 mixin + **新增移动锁 mixin**，编译/目标/refmap 通过；**真实客户端运行时未实测（§8）** |
| **默认 `void`** 空维度（仅数据包）/SPECTATOR/UUID 分散/仅见虚空；**移动完全冻结、无 250ms 节流、允许看视角**；认证回原世界/原 gamemode 可动；`/logout` 重进；回传兜底 | ✅ §5 + raw 4.6（29/29）与 RCON 真值；`IsolationPolicyTest`/`ConfigAndUtilTest` 默认 void；停服保存 `unilogin:void`；**真客户端画面/本地移动锁与 kill -9 崩服救援未实测（§8）** |
| **chat `/login` 第 3 次错密必须 KICK25 + disconnect** | ✅ fail3 8/8：`KICK(25)` 帧 `05554c474e00010500190000000000000000` + disconnect `Too many failed password attempts…`；vanilla 无 hello 路径按契约只 disconnect；actionbar 真实 attempts 3→2→1（4.6） |
| 默认 `isolationMode=void`（lockdown 显式可选）/`chatReminderDisplay=title`/`chatReminderIntervalSeconds=10` 写入生成 config 并参与 reload | ✅ 生成文件实测（§0/§5）；reload 实测于 timeout（authTimeout 10→60）与各 raw 场景（display=chat/0、lockdown 切换后新连接生效）；`ConfigAndUtilTest` |
| API/事件、TrueUUID 保守 SPI、在线模式/LAN 默认、防顶号/大小写、资源清理 | ✅ 继承核心 + `ApiSignatureTest`/`I18nAuditApiTest`/DB 单测；TrueUUID 反射桥（1.17.1 无上游构建，默认保守）；**未实机（§8）**；`unilogin reload` 实测；停服 sessions cleared |

## 8. 未验证项、已知限制与偏差（如实声明）

1. **真实 Minecraft 1.17.1 Fabric 客户端：未执行/UNVERIFIED。** 本分支只启动并验证了 dedicated server + raw 协议客户端；`LoginScreen` GUI 的渲染（标题/眼睛图标/独立显隐/tooltip/Time+Attempts 位置/854×480 布局/Esc 不可关/绿字外观）、客户端 title/subtitle/actionbar 的视觉观感（原版 HUD 渲染的渐变与颜色）、以及新加的本地移动锁（`ClientPlayerEntityMixin`/`KeyboardInputMixin`）与既有本地交互锁的运行时行为均**没有真实客户端截图或实机证据**。已做：1.17.1 真实 Yarn 类反射目标/描述符/refmap（`Fabric1171AdaptationTest` 10 项）、`ClientViewPolicyTest`/`ClientResetPolicyTest`/`ReminderStyleTest` 策略测试、服务端权威侧 raw 全流程。建议 `client-e2e` 用 1.17.1 Fabric 客户端（Loader 0.16.14 + Fabric API 0.46.1+1.17）复测。**已知高风险点**：`LoginScreen` 的 1.17.1 手工适配从未在屏幕上渲染过（`renderButton`/`renderTooltip`/`onClose` 等 API 已核对存在）；若客户端渲染/输入有问题需真客户端暴露。
2. **客户端本地移动锁运行时**：仅编译+refmap+target 反射；`tickMovement` 取消在真实客户端是否与 GUI 键入/传送动画兼容未实测。服务端冻结已由 raw+RCON 证明，即使本地锁失效也不会移动。
3. **void 组合与崩服**：`safeSpawn`/`inventoryBackup` 与 void 同时开启仅单测回退 lockdown + WARN，未在 void 模式组合实机；kill -9 / 强杀遗留 `unilogin:void` playerdata 的救援只有单测/代码路径，**未做真实 kill -9 实验**；真实客户端断开路径未验（raw 断开/踢出/超时已验）；多未认证玩家同时在 void 的互不可见性未双开实机（UUID 网格 512 格由 `IsolationPolicyTest` + log 坐标佐证）；Tab 列表不隐藏在线名（既有边界）。
4. **在线模式/签名/TrueUUID**：服务端以 `online-mode=false` 运行；1.17.1 无签名聊天；`PREMIUM_VERIFIED`/自动登录/正版改名/TrueUUID 反射（1.17.1 无上游 TrueUUID）仅代码与单测路径，未实机。
5. **跨加载器（1.17.1 Fabric ↔ 1.17.1 Forge）**：本分支未端到端实测；同版本共用协议 v1 字节/ Schema v1；1.17.1-Forge 由并行子代理实施，不声称已互通。
6. **数据库后端**：SQLite 实机；H2/MySQL/MariaDB/PostgreSQL 仅打包与代码/单测路径（无真实实例）；未测试连接池保活/多后端迁移。IP 维度封禁、真实代理转发、LAN、防顶号双开、OP4 全命令矩阵未逐条实机（单测/静态覆盖）。
7. **raw 客户端非真实客户端**：由 `minecraft-protocol` 构建，不渲染画面、不运行原版 GUI；其 `settings` 语言包需脚本显式发送（1.17.1 库不自动发）；`hello locale` 初始中文与迟到刷新的 raw 证据有效，但真实客户端何时发送 `ClientSettings`（进入 play 后很快/切语言时）由真实客户端决定，逻辑已覆盖两种到达时机。
8. **标准副本状态**：本分支 `docs/UX_STANDARD.md` 已同步 main `02e2c49`（2026-12-25，含默认 `void` + 数据包维度 + 移动完全冻结 + actionbar/10 语种/迟到 locale 刷新口径）；`docs/contracts/` 为冻结基线 `406c08b` 原文副本（不私改）。README/CONTRACT 与 main 标准一致；本分支未修改 main 或契约。
9. **构建网络**：首次依赖经临时本机代理下载；最终 clean build 用 `--offline`（缓存已热）；未在全新空 Gradle 缓存上从零重下全部依赖。`gradlew`/wrapper jar 已入库。
10. **1.17.1 与 1.18.2/1.19.4 的已知版本差异**：`natural:false` / `min_y:-64` / `height:384` / `infiniburn` 无 `#` / `structures` 对象格式均为 1.17.1 反编译 codec 核对后写入并在真实服务端加载成功；`level-type=minecraft\:flat` 的世界在本机实际生成看起来像普通地形（spawn y≈72–81）；与 void 无关（void 为空 flat 维度，raw 未在任何 void 位置观察到方块/实体——仅协议/日志与 RCON 坐标，未做客户端 17³ 方块扫描）。

## 9. 复现步骤与证据清单

```powershell
# 1) 构建（JDK 17；依赖缓存已热时可加 --offline）
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
$w = 'D:\Project\UniLogin-worktrees\1.17.1-Fabric'
& "$w\gradlew.bat" -p $w clean build --offline --no-daemon --console=plain
# 产物：$w\build\libs\UniLogin-1.0.0-1.17.1-Fabric.jar
#       sha256 974895e3a801749bdd3f093bc0a875df879e855a7b9c3664f473baef3fd3556f（21,785,705 B）

# 2) 真实服务端（scratch；Fabric Loader 0.16.14 + Fabric API 0.46.1+1.17 Modrinth fat jar）
$sc  = 'D:\Project\UniLogin-scratch\impl-1171-fabric'
$srv = "$sc\server"
# fabric-installer-2.0.1.jar server -dir $srv -mcversion 1.17.1 -loader 0.16.14 -downloadMinecraft
# mods/：fabric-api-0.46.1+1.17.jar + UniLogin-1.0.0-1.17.1-Fabric.jar
# server.properties：online-mode=false, server-port=25941, enable-rcon=true, rcon.port=25942,
#   level-type=minecraft\:flat, generate-structures=false, spawn-protection=0, allow-flight=true
& 'C:\Program Files\Java\jdk-17.0.20.1\bin\java.exe' -Xms512M -Xmx2G -jar fabric-server-launch.jar nogui

# 3) raw E2E（Node 24；NODE_PATH 指向 cross-e2e client node_modules；脚本在 $sc\client）
$env:NODE_PATH = 'D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
node "$sc\client\unilogin-e2e.js"            --port 25941 --label raw1171-full --outDir "$sc\results" --logDir "$sc\logs"
node "$sc\client\command-e2e-1194.js"        --port 25941 --label cmd1171-main --scenario main --outDir "$sc\results" --logDir "$sc\logs"
node "$sc\client\command-e2e-1194-hello.js"  --port 25941 --label cmd1171-fail3-hello --scenario fail3 --outDir "$sc\results" --logDir "$sc\logs"
# timeout：临时 config protocol.authTimeoutSeconds=10 + RCON `unilogin reload` → 同脚本 --scenario timeout；测后恢复 60 + reload
node "$sc\client\ux-title1171.js"
node "$sc\client\ux-void1171.js"
node "$sc\client\ux-modes1171.js"
# 停服：RCON `unilogin reload`、`stop`；运行 dbcheck.py
& 'C:\Users\PC\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe' "$sc\dbcheck.py"
```

**证据清单（scratch，不入库）**

- 构建：`impl-1171-fabric\final-build.log`（最终 clean build / 87 tests）、`build1.log`–`build4.log`（演进）
- 测试 XML：`worktree\build\test-results\test\TEST-*.xml`（13 suites / 87 tests）
- 服务端：`impl-1171-fabric\server1.out`（426 行；0 ERROR/Exception；52 行 void isolation）、`server1.err`（0 B）、`server\logs\latest.log`、`server\logs\unilogin-audit.log`、`server\config\unilogin\config.json`、`server\config\unilogin\unilogin.db`（停服后 77,824 B）
- E2E 结果 JSON：`results\raw1171-full-2026-12-24T18-46-22-229Z.json`、`command-cmd1171-main-main-2026-12-24T18-49-27-028Z.json`、`command-cmd1171-fail3-hello-fail3-2026-12-24T18-51-35-414Z.json`、`command-cmd1171-timeout-hello-timeout-2026-12-24T19-00-25-765Z.json`、`ux1171-title-actionbar-locale-2026-12-24T18-57-42-470Z.json`、`ux1171-void-freeze-actionbar-attempts-2026-12-24T19-00-06-554Z.json`、`ux1171-chat-zero-lockdown-ghost-2026-12-24T19-02-17-473Z.json`
- raw 日志：`logs\ux-title.out`、`logs\ux-void.out`、`logs\ux-modes.out`、`logs\cmd-main.out`、`logs\cmd-fail3.out`、`logs\cmd-timeout.out`、`logs\client-raw1171-full-…log`；失败/调试记录保留在同目录（18-46-59、18-49-57、18-55-38、18-58-49）
- 工具：`client\lib1171.js`、`client\ux-{title,void,modes}1171.js`、`rcon\Rcon.java|class`、`dbcheck.py`、`dbcheck.out`、`fabric-api-modrinth-0.46.1+1.17.jar`
- 未执行/未通过项：见 §8（真实 1.17.1 客户端 GUI/视觉/本地移动锁、kill -9 崩服救援、void 组合、真实数据库后端、在线模式/TrueUUID、跨加载器 1.17.1、真库/代理/OP 全矩阵等）。
