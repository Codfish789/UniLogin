# UniLogin — Minecraft 1.14.4 Forge

UniLogin 是面向 Minecraft 服务端的权威登录保护 Mod：未认证玩家被锁定并置于全维度保护之下，提供 RFC 风格加密登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、`$unilogin$bcrypt-sha256$` 密码存储、账号/IP 维度临时封禁、IP 会话、SQLite WAL 持久化与多 JDBC 后端、管理员命令、审计脱敏、10 语种 i18n、公共只读 API，以及可选的客户端 GUI/提醒。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版/无 Mod 玩家通过聊天命令 `/register`、`/login` 等完成认证。

- 分支：`1.14.4-Forge`（**独立 orphan 分支**，与 main 及其他版本分支无共同历史；禁止跨分支 merge/rebase）。
- 当前分支状态与完整实测证据见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。
- 本分支是 1.14.4（Forge 28.2.x）**受限例外**：**`void` 隔离未实现**（1.14.4 无数据包自定义维度；按用户要求不以 Java 维度/ModDimension/原版维度/远坐标冒充），默认 `isolationMode=lockdown`；显式 `void` 走 Fail-Safe 回退 lockdown。详见 [隔离模式](#隔离模式重要受限例外)。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| groupId | `io.github.codfish789` |
| 基础包 | `io.github.codfish789.unilogin` |
| API 包 | `io.github.codfish789.unilogin.api` |
| Minecraft / 加载器 | 1.14.4 / Forge 28.2.30 |
| 协议通道 | `unilogin:auth` |
| 线缆封套 | `[discriminator u8 = messageType] \|\| appFrame`；`appFrame = "ULGN" \| u16be(1) \| u8 type \| fields` |
| Universal Jar | `build/libs/UniLogin-1.0.0-1.14.4-Forge.jar` |
| 字节码 | Java 8 / class major 52 |

契约基线：`main@406c08b` 的 `docs/contracts/`（原件逐字节副本在 `docs/contracts/`），并叠加 `docs/UX_STANDARD.md`（含 2026-12-25 actionbar 口径澄清；副本见 `docs/UX_STANDARD.md`）以及下文记录的 1.14.4 平台偏差。

## 构建（真实可复现）

工具链：**JDK 8**（本机 `C:\Program Files\Java\jdk1.8.0_503`）、Gradle **4.9** wrapper（已入库）、ForgeGradle **3.0.197**、Minecraft **1.14.4** + Forge **28.2.30**、MCP snapshot **20191231-1.14.3**。首次构建需联网下载 Forge/MC 依赖（`gradle.properties` 已配置本机 `127.0.0.1:7897` 代理，可按需删除/替换）。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk1.8.0_503'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.14.4-Forge.jar`（**唯一** Universal Jar；无独立 dev jar）。
- 当前最终构建：`./gradlew clean build` **BUILD SUCCESSFUL**，**69 tests / 20 test classes 全部 PASSED**；Jar `27,466,547` 字节，SHA-256 `EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2`，`javap -verbose` → `major version: 52`（完整日志/命令见 `docs/VERIFICATION.md`）。
- 只平铺合并（不重定位）第三方运行时库：`sqlite-jdbc 3.46.1.3`、`h2 2.1.214`、`mysql-connector-j 8.0.33`、`mariadb-java-client 3.3.3`、`postgresql 42.7.3`、`jbcrypt 0.4`、`slf4j-api/slf4j-nop 1.7.36`。**不 shade Minecraft、Forge 或 Mixin**（Forge 28.2.x 本身也不带 Mixin 运行时，见下）。
- `./gradlew test` 运行自动化测试；`./gradlew runServer` 为开发环境可选入口（验收使用真实 Forge 1.14.4 专服，见 VERIFICATION）。

## 功能与安全基线

- **密码**：白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`，默认长度 6–64（可配上限 128、下限不低于 6），**不静默 trim**；拒绝与用户名相同/弱密码；`$unilogin$bcrypt-sha256$12$...` 存储格式（BCrypt-SHA256，cost 12，预哈希 Base64(SHA-256(UTF-8))），随机盐、自动升级、KAT 单测。
- **协议**：`unilogin:auth`；RSA-2048 OAEP-SHA-256（显式 MGF1-SHA-256）+ AES-128-GCM（16B key / 12B IV / 128-bit tag），一次性 nonce 原子消费、重放/过期/格式错误/版本不兼容处理；单在途锁、最小提交间隔、有界异步池；线缆字节与冻结向量一致（`ProtocolVectorsTest` 3/3）。
- **账号生命周期**：注册/登录/改密/登出/注销（可配置启用），管理员 `unilogin`/`ul` 命令（`info`、`register`、`unregister`、`changepassword`、`forcelogin`、`unban`、`binduuid`、`migrate`、`purge`、`reload` 等），别名校验、OP4/控制台/RCON 权限（RCON 控制台识别已适配 1.14.4 并在真实专服验证 `unilogin reload`）。
- **防护**：账号临时封禁默认开启（3 次/10 分钟窗口 → 15 分钟，具体为默认配置）；IP 维度封禁默认关闭（防 NAT 误伤）；单 IP 注册限制；IP 快捷会话默认关闭；未实现代理模式（BUNGEE/VELOCITY）一律 Fail-Closed，IP 功能不确认；在线模式/LAN 策略；防顶号/大小写规范化（1.14.4 偏差见 VERIFICATION）。
- **存储**：SQLite WAL + `synchronous=NORMAL` + `busy_timeout` + 有界写队列 + 停服排空/checkpoint + Fail-Closed（存储故障拒绝放行，不缓存长期哈希）；H2/MySQL/MariaDB/PostgreSQL 后端代码路径与 DDL 资源随 Jar 提供（仅 SQLite/H2 单测，远程后端未实机验证）。
- **审计与脱敏**：独立 JSONL 审计日志（按天/大小轮转），密码/哈希/盐/私钥/会话令牌/聊天明文密码不进入日志、审计、控制台、聊天回显或 API；log4j2 appender 脱敏过滤器（8 个 appender）。
- **i18n**：10 语种（en_us/zh_cn/zh_tw/ja_jp/ko_kr/ru_ru/de_de/fr_fr/es_es/pt_br），167 个 key 完全对齐（含 actionbar 新 key），玩家语言/默认语言回退；迟到 `ClientSettings` 语言变化会同时刷新 title+subtitle+actionbar。
- **API/SPI**：`io.github.codfish789.unilogin.api` 只读 API/事件；TrueUUID 强可信反射桥 + SPI（保守默认；仅反射/单测桩，未接真实 TrueUUID 插件实例）。
- **网络实现**：出站统一使用原版 raw `SCustomPayloadPlayPacket`/`CCustomPayloadPacket` 携带 `[type]||appFrame`（规避 Forge `IndexedMessageCodec` 按 class 查 index 的塌缩问题）；入站经 SimpleChannel 按 discriminator 分派。

## 统一 UX 标准（actionbar 最终口径）

- **AuthMe 风格 GUI（可选客户端，代码已移植）**：标题仅 `Register` / `Login`（`Set Password`），无 `UniLogin` 大标题/`First time` 副标题；每个密码框右侧 20×20 代码绘制眼睛按钮（独立显隐 + Show/Hide tooltip）；`Time left` / `Attempts left` 位于输入框下、按钮上（Attempts 仅 Login，来自服务端真实次数 3→2→1；本地校验不扣次数）；小窗 854×480 布局；GUI 成功/失败行为。**真实 1.14.4 客户端 GUI 未实机启动（UNVERIFIED）；由单测/静态与共享核心逻辑覆盖。**
- **提醒（默认 `chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`）**：
  - `title`（默认）：进入/切 CHAT 后显示**常驻**渐变彩色大标题 `[ Register ]` / `[ Login ]`（`STitlePacket.TIMES(0,1_000_000,0)+TITLE+SUBTITLE+ACTIONBAR`）；副标题**只含命令** `/register <password> <confirm>` / `/login <password>`（10 语种已去掉秒数）；**快捷栏上方 actionbar** 显示 `Time left: Ns · Attempts left: N`（本地化标签、数字金色加粗、每秒刷新；Attempts 为服务端真实 `remainingAttempts`，错密 3→2→1）；title 本身不随每秒刷新重发。
  - `chat`：每 10s 一条单行短提醒（`[UniLogin] /register <password> <confirm> (Ns)`），无 title/actionbar。
  - `0`：仅初始 1 条 guide，无周期提醒/title/actionbar。
  - **无 Mod/无 ClientHello 原版路径**同样收到常驻 title+subtitle+actionbar（真实专服 raw 验证）。
  - 认证成功、GUI 模式、`/login gui`、断开、切 `chat`、`interval=0` 时清除 title 并发送空 actionbar；`/logout` 重新显示 Login 标题。
  - 初始 guide 只 1 条短消息：未注册仅 `/register`（不出现 `/login`）；`/logout` 单条短消息；GUI/协议成功一行绿色确认。
- **聊天 `/login` 第 3 次错密**：必须 `S2C_KICK(25 ERR_TOO_MANY_ATTEMPTS)` + 断开；真实专服 raw `fail3` **8/8 PASS**（KICK 帧 `05 554c474e 0001 05 0019 ...` + `kick_disconnect` 原因）。
- **ghost 保护**：服务端取消交互/攻击并按真实方块/背包状态回发 `SChangeBlockPacket`/`SSetSlotPacket`；客户端本地交互锁通过 Forge 客户端事件（`PlayerInteractEvent`/`AttackEntityEvent`）实现（1.14.4 无 `InputEvent.ClickInputEvent`）。**未做真实 1.14.4 客户端挖放/ghost 实机验证（UNVERIFIED）。**

## 隔离模式（重要：受限例外）

| `protocol.isolationMode` | 行为 |
| --- | --- |
| `lockdown`（**默认**） | 玩家留在主世界原位（SURVIVAL 等原游戏模式）、可见地图；所有交互/移动被拦截，服务端每 tick 将偏离锚点的玩家拉回（无节流；真实专服 RCON `tp`/raw 移动包验证），认证成功后解锁并可自由移动。 |
| `void`（仅显式配置） | **1.14.4 未实现**。1.14.4 原生不支持数据包自定义维度（无 `data/<ns>/dimension` / `dimension_type` 加载；仅 `ModDimension`/Java API，而用户明确禁止 Java 注册维度并用数据包定义）。本分支**不注册**任何 Java 维度/`ModDimension`/服务端 World，不携带 `data/unilogin/dimension` JSON，不用原版维度或远坐标冒充。配置 `void` 时启动打印**单条 WARN**，`RuntimeBridge.supportsVoidIsolation()` 返回 `false`，`voidEffective()` 为假 → **Fail-Safe 回退 lockdown**（不传送、不切换 SPECTATOR、不每 tick 重试）。若历史/外部存档把玩家留在 `unilogin:void`，进服时防御性送回主世界出生点并恢复 SURVIVAL（单测覆盖）。 |

> 用户 2026-12-25 连续口径：先要求默认 `void` 2b2t 等待室；随后明确 **`void` 必须是纯数据包 JSON 定义、禁止 Java 注册维度**；并确认 1.14.4 不支持数据包维度时**如实标未实现并回退默认 `lockdown`**。本分支最终遵循后者；1.15.2/1.16.5 的 `ModDimension`/data JSON 试验代码**已全部移除**（`VoidDimension.java`、`RegisterDimensionsEvent` 监听、`data/unilogin` 资源、相关测试均已删除；最终 Jar 中不存在）。详细证据（数据包文件被 1.14.4 载入但 `execute in unilogin:void` 返回 `Unknown dimension 'unilogin:void'`）见 `docs/VERIFICATION.md`。

## 1.14.4 平台偏差摘要（必须阅读）

1. **无 Mixin 运行时**：Forge 1.14.4-28.2.30 不携带 SpongePowered Mixin（安装库/Launcher 均无），故本分支**完全移除** Mixin 类、`unilogin.mixins.json`/refmap、manifest `MixinConfigs`/`MixinConnector` 与 `MixinWiringTest`。**防顶号（2026-12-26 task-137 修复）**：通过 `MinecraftServer#setPlayerList` 在 `FMLServerStartingEvent` 安装 `UniLoginPlayerList extends DedicatedPlayerList`，覆写 `canPlayerLogin(SocketAddress, GameProfile)` —— 该回调在 `ServerLoginNetHandler.tryAcceptPlayer()` 中先于 `getPlayerByUUID`/`createPlayerForUser` 的原版重复踢旧，故同 UUID 新连接与大小写变体新连接在登录阶段被拒、旧会话保留（raw dup 4/4）；旧会话离开后可正常重连。**Tab 补全拦截仍未实现**（命令执行仍由 `CommandEvent` 白名单拦截；未认证玩家无法通过命令补全泄漏敏感数据这一点**未验证**）。
2. **void 未实现 / 默认 lockdown**（见上）。
3. **SLF4J 版本固定 1.7.36**：Forge 1.14.4 运行时会提供 log4j2 的 `log4j-slf4j18-impl` 服务文件但父加载器无 `slf4j-api`；bundle 的 slf4j-api 2.0.x 会触发 `NoClassDefFoundError: org/slf4j/spi/SLF4JServiceProvider`。已在 `build.gradle` 强制 `slf4j-api/nop 1.7.36` 并排除 `jcl-over-slf4j`，真实专服 SQLite 正常。MariaDB 3.3.3 仅 Unix domain socket 错误路径引用 2.x 流式 API（TCP 路径不受影响，远程后端整体未实机验证）。
4. **真实 1.14.4 客户端未启动**：GUI 外观/眼睛按钮/点击、客户端本地交互锁、真实客户端 ghost、真实客户端 title 屏显渲染、RCON 外的管理员命令等为代码/单测/共享核心证据，未做客户端截图级验证（UNVERIFIED）。
5. **防顶号/Tab**：见 1。**TrueUUID**：反射桥 + SPI 单测，未接真实插件。**远程 JDBC**：仅 SQLite/H2 单测，MySQL/MariaDB/PostgreSQL 未实机。**代理转发**：未实现（Fail-Closed）。

其余详细偏差、测试列表、命令与未验证项见 [docs/VERIFICATION.md](docs/VERIFICATION.md)；分支声明见 [CONTRACT.md](CONTRACT.md)。

## 2026-12-26 task-137 P0/P1 修复（1.14.4-Forge）

- **P0 事件取消安全**：对 Forge 28.2.30 的 `@Cancelable` 实查矩阵见 VERIFICATION §6.1。`LivingSetAttackTargetEvent` 非 `@Cancelable` → 不再调 `setCanceled`：`onTarget` 清 `MobEntity.attackTarget`、`revengeTarget`、`attackingPlayer`（dev/SRG 反射）、`PathNavigator.clearPath()`，下一 tick 复查 + `enforceLock` 每 tick 24×12×24 格清扫附近 mob target；`cancel()` 先 `isCancelable()` 再 try/catch；`ClientEvents.onLocalInteract/onLocalAttack` 改用 `safeCancel`（空点击类只设 `ActionResultType.FAIL`，不再触发客户端异常）；`PlayerContainerEvent.Open` 不 cancel → `closeContainer` + `resyncInventory`；`PlayerSleepInBedEvent` 不 cancel → `setResult(OTHER_PROBLEM)`。认证后目标/伤害恢复正常（protect 13/13）。
- **P1 锚点落地**：`RuntimeBridge.safeAnchorY` + `ForgeBridge` 从脚上方往下扫描实心（非液体）+ 上方 2 格非实心 → feet Y（standing 原 Y 不变、无地面回退原 Y；日志 `UniLogin relock anchor grounded: ...`）；`enforceLock` 清 motion/fallDistance/velocity、`onGround=true`、反射清零 `ServerPlayNetHandler.floating/floatingTickCount`（dev 名；SRG `field_184345_D`/`field_147365_f`）；`onServerTick` 对所有 UniLogin 会话（含认证后）每 tick 清零，避免认证瞬间 stale floating 造成 4s 后 `floating too long` 踢线。raw float 12/12（两轮空中→/logout→y=81 落地、13.5s×2 无 kick、再 login、地面位置保持）。
- **P1 重连 reset 核实**：`ClientEvents` 的 `ClientPlayerNetworkEvent.LoggedIn/LoggedOut` 调 `ClientState.reset()`；`ClientStateResetTest` 验证 helloSent/mode/form/attempts/pending/error/title 等 14 项全清 & pendingToken 递增；raw reconnect 5/5（3 次错密 KICK25 → 新连接首个 Challenge 重发 ClientHello → ModeState/OpenGui（`/login gui`）→ `ClientSettings zh_CN` 下中文 `[ 登录 ]` title）。
- **P1 登录阶段防顶号**：上述 `UniLoginPlayerList`（无 Mixin/ASM）；`dup-e2e-1144.js` 4/4（同名拒绝、大小写变体拒绝、旧会话仍回聊天、旧会话离开后正常重连登录）。
- **Forge overworld 自动卸载防护**：`onServerStarting` 调 `DimensionManager.keepLoaded(DimensionType.OVERWORLD, true)`（与 1.13.2 Snooper 崩服同源：`ChunkProviderServer.func_73156_b` 在 loaded-chunk map 空时 queue `unloadWorld`，`unloadWorlds` 从 `server.worlds` 移除 overworld 后 `getWorld(OVERWORLD)` 热加载抛错；1.14.4 的 `PlayerList` 已无 `getAvailablePlayerDat` 方法，仍加 keepLoaded 预防）。启动日志 `UniLogin kept overworld loaded (overworld auto-unload guard)`。
- **自动化**：新增 `EventCancelabilityAuditTest`（3 测试：非可取消/可取消矩阵 + `cancel()` 对非可取消事件静默 no-op）、`ClientStateResetTest`（1）；总 **69 tests / 20 classes**。

## 2026-12-26 task-159 zh-CN actionbar 文案合规

- 依 docs/UX_STANDARD 与 lead 2026-12-26 追加：`zh_cn.json` 的 `unilogin.reminder.actionbar` 由 `剩余尝试次数` 改为 **`&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`**（保留灰色标签/金色粗数字/中点 &8· 样式与占位符；其他 9 语种未动）。
- 测试：`I18nAndPasswordTest.zhCnActionbarUsesRemainingCountWording` 精确断言 raw+plain 文案；`ReminderFlowTest` 同步（`剩余时间` + `剩余次数`，且不含 `尝试次数`）。
- raw：`reminder-probe-1144.js` **10/10 PASS**，`zhActionbar="剩余时间：57 秒 · 剩余次数：3"`（`reminder-out-159.txt`）；`raw-full-159` 23/23 PASS。总 **69 tests / 20 classes**。

## 2026-12-26 task-175 proactive OK AuthResult 修复（与 1.13.2 同源）

- 1.13.2 真客户端 task-174 实证：chat `/register` `/login` `/l` 成功后 `ClientState` 不转 AUTHENTICATED。根因：`ProtocolCodec.parseAuthResult` 强制 `code==OK && authMethod∈1..4` 必须 `action∈{LOGIN,REGISTER}`，拒绝契约 §3.4 允许的**主动 OK**（`requestId==0, action==0, code==0, authMethod∈1..4`）；该帧被 `onServerFrame` 丢弃 → `onAuthResult` 从未执行。server 发送正确（raw 抓包 authMethod=1），1.14.4 代码相同，**同修 parser**（放行 `requestId==0 && action==0` 的主动 OK，其它非法形状仍拒绝）。
- 新增 `ChatAuthResultAcceptanceTest` 4 tests（主动 OK parse→onAuthResult→AUTHENTICATED/locked=false/challenge=null；method1..4；request-based GUI 路径不回归；非法形状仍拒绝）；总 **69 tests / 20 classes**；raw full 23/23、reminder 10/10 复跑。真客户端只在 1.13.2 有 harness：**legacy-client task-181 复测 PASS（chat-auth 27/27）**；1.14.4 无真实客户端验证（UNVERIFIED）。

## 2026-12-26 task-207：reauth 状态机同源修复（1.14.4-Forge）

- 同 1.20.1-Forge task-189/task-202 与 1.13.2-Forge task-159：`ClientState.onChallenge` 旧 `if (phase != AUTHENTICATED) phase = CHALLENGE_READY;`、`onModeState` 旧 AUTHENTICATED 守卫、`onOpenGui` 对 AUTHENTICATED 直接 return → `/logout` 后 phase 仍 AUTHENTICATED、`interactionLocked()==false`、`/login gui` 不打开。
- **修复**：`onChallenge` 非 INCOMPATIBLE 时总是 → `CHALLENGE_READY`（AUTHENTICATED + 新 Challenge reauth）；新增 `canOpenGui()` helper；`onOpenGui` 调度 try/catch；tick 防御分支 `AUTHENTICATED && challenge!=null → CHALLENGE_READY`；`onAuthResult` 的 `helloSent=false` 保持设计（auth 成功后 false，reauth 重发 ClientHello→helloSent=true）。
- 单测 `ClientReauthStateTest` 3（AUTHENTICATED→onChallenge→CHALLENGE_READY/locked true/attempts 3；reauth GUI ModeState + onOpenGui→GUI_OPEN；CHAT ModeState→CHAT_MODE 且 /login gui 可开）；总 **69 tests / 20 classes**。
- raw（最终 clean jar）：cross-e2e full **23/23**、command main **26/26**、reminder **10/10** PASS。1.14.4 无真实客户端 harness → 真客户端 **UNVERIFIED**（静态+单测+raw 证据）。
- 详见 VERIFICATION §10。

## 配置速览（`config/unilogin/config.json` → `protocol`）

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `chatReminderIntervalSeconds` | `10` | 周期提醒秒；`0` 仅初始 guide |
| `chatReminderDisplay` | `"title"` | `title`（常驻彩色标题+副命令字幕+actionbar 倒计时/次数）或 `chat`（每 10s 单行短提醒）；非法回退 `title`+WARN |
| `isolationMode` | `"lockdown"` | 1.14.4 默认且唯一真实生效模式；可选值 `void` 被接受但启动 WARN 并回退 lockdown（受限例外） |
| `authTimeoutSeconds` | `60` | 认证总时限（`authDeadline`） |
| `noClientGraceTicks` | `40` | 无 ClientHello 宽限 tick（2s）后开始聊天/标题指引 |
| `minSubmitIntervalMs` | `750` | 提交最小间隔 |
| `challengeTtlMs` | `30000` | Challenge 有效期（轮换不重置 `authDeadline`） |

其余键（`security.*`、`bans.*`、`session.*`、`registration.*`、`proxy.*`、`commands.*`、`audit.*`、`storage.*` 等）与冻结契约/1.16.5 基线一致；首次启动生成全部默认值。i18n 文案：`src/main/resources/assets/unilogin/i18n/*.json`。

## 目录

- `src/main/java/io/github/codfish789/unilogin/` — `UniLoginMod`、`api/`、`client/`（可选 GUI/本地锁）、`core/`（协议/加密/存储/运行时/config/i18n/isolation 策略）、`forge/`（事件/命令/网络/桥/命令/VoidDimension 已移除）。
- `src/main/resources/` — `META-INF/mods.toml`、`pack.mcmeta`、`assets/unilogin/ddl/*.sql`、`assets/unilogin/i18n/*.json`。
- `src/test/java/` — 15 个测试类 / 55 个测试。
- `docs/` — `VERIFICATION.md`、`UX_STANDARD.md`（main 副本）、`contracts/`（冻结基线副本）、`acceptance/FIRST_BATCH.md`。
- `LICENSE`（MITNC-1.0 原文，与 main 相同 SHA-256）、`CONTRACT.md`、`README.md`、`gradle/`、`gradlew`、`gradlew.bat`、`.gitignore`。

## 许可与作者

许可证：MITNC-1.0（SPDX: `LicenseRef-MITNC-1.0`），全文见 `LICENSE`。作者/提交者：`Codfish789 <codfish@codfish.top>`。


## 2026-12-26 task-249：1.14.4 锁定冻结补强（P2；lockdown；1.14.4 无 void）

- legacy-client task-245 真客户端实测 1.14.4 冻结 9 项 **7 PASS / 6 FAIL**：maxDev W 0.1764、S 0.1942、A 0.1493、D 0.0784、W+SPACE 0.0784、**W+SPACE+SPRINT 0.8566**（阈值 0.05）；endDist≤0.083（服务端 snap 拉回）；1.15.2 同 harness 全 0.0。
- **根因**：`ClientEvents.enforceVoidMovementLock` 只在 ClientTick/PlayerTick 事件里清零 live `KeyboardInput` 字段；vanilla `KeyboardInput.tick()` 在这些钩子之后、travel 之前再次按按键写入 moveForward/moveStrafe/jump/sprint → 单 tick 瞬态客户端预测位移，随后服务端 snap/每 tick setMotion 拉回。1.15.2 已用 `FrozenMovementInput extends MovementInput` override `tick()` 恒清零并替换 input 对象，故 0.0。
- **修复**：1.14.4 增加 `FrozenMovementInput extends MovementInput`（override `tick(boolean,boolean)` 清零全部 8 字段）与 `savedNormalInput`；锁定时用 `mc.player.movementInput = new FrozenMovementInput()` 替换（后续 vanilla input tick 无法写入），保留每 tick 立即清零 + `setMotion(0,0,0)`；auth/解锁/断线/豁免时恢复 `savedNormalInput`；look/rotation 不动；沿用 ClientTick 两 phase + PlayerTick 调用。
- **测试**：`ClientFreezeMovementTest` 2 tests（直接构造 FrozenMovementInput 对任意按键状态调用 tick(true,true)/(false,false) 断言 8 字段全零；源码序 pin：Frozen subclass override tick、enforce 在锁定时替换 input、保存/恢复 savedNormalInput、setMotion(0)、不触碰 setYRot/setXRot；ClientTick 在两 phase 入口前调用、PlayerTick 调用）。总 **69 tests / 20 classes**。
- **clean build**：jar `UniLogin-1.0.0-1.14.4-Forge.jar` **27,466,547 B**，SHA-256 **`EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2`**，major 52。
- **raw**（final jar，fresh world/config，1.14.4-28.2.30 服 port 25574/RCON 25584）：full **23/23**、command main **26/26**、reminder **10/10** PASS（`task249-full.txt`/`task249-main.txt`/`task249-reminder.txt`）。
- **真客户端复测**：新 jar 已交 legacy-client 用 fg1144 原 9 项 freeze harness（低负载）复测 maxDev≈0 与 `/register` 后 W moved 正常；docs 当前待回填/UNVERIFIED，结果以 legacy-client 报告为准。详见 VERIFICATION §11。


## 2026-12-26 task-253：1.14.4 lockdown 冻结条件修正（P2 闭环）

- **task-249 残留（legacy-client task-250 真客户端）**：新 jar `25c7ed4` 低负载 freeze 仍 **6 PASS / 7 FAIL**：maxDev W 0.1746、S 0.1568、A 0.1658、D 0.1372、W+SPACE 0.1176、W+SPACE+SPRINT 0.0823、W+SPACE+SHIFT 0.0647（SPACE 0.0196/SHIFT 0.0 PASS）；look 37/-13 保持、endDist 0.006–0.118、/register→AUTH、W moved 5.259。**1.14.4 默认且仅能 lockdown（无 data-pack void；Config.java 无 unilogin:void 维度，显式 void 回退 lockdown）**；task-249 的 `FrozenMovementInput` 替换写在 `if (ClientState.interactionLocked() && isVoidClient(mc))` 内，`isVoidClient` 永远 false → 对真实 1.14.4 客户端完全不生效。
- **修复**：`enforceVoidMovementLock` 冻结条件改为**仅 `ClientState.interactionLocked()`**（去掉 `isVoidClient` 及方法/相关 import）；lockdown 锁定期间执行 `mc.player.movementInput = new FrozenMovementInput()`（override tick 恒清零 8 字段）+ 每 tick 清零 + `setMotion(0,0,0)`；auth/解锁/断线/豁免恢复 `savedNormalInput`；look/rotation 不动；ClientTick 两 phase + PlayerTick 调用保持。与 1.15.2/1.20.1 行为一致（1.15.2 无 void 限制，lockdown 9/9 maxDev 0.0）。
- **单测**：`ClientFreezeMovementTest` 更新（仍 2 tests）：源码 pin 断言 `if (ClientState.interactionLocked()) {` 存在、**不含 `interactionLocked() && isVoidClient` / `isVoidClient(mc)`**（lockdown 亦替换）、恢复 input/setMotion(0)/look 不触碰；Frozen tick 8 字段全零。总 **69 tests / 20 classes**。
- **clean build**：jar `UniLogin-1.0.0-1.14.4-Forge.jar` **27,466,547 B**，SHA-256 **`EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2`**，major 52。
- **raw**（final jar，fresh world/config，1.14.4-28.2.30 服 25574/25584）：full **23/23**、command main **26/26**、reminder **10/10** PASS。
- **隔离更正（docs）**：1.14.4 与 1.15.2 均**默认/仅 lockdown**，从未支持 data-pack void（1.14.4 README/VERIFICATION 早已声明 void 未实现/回退；1.15.2 同样声明 void 未实现/回退）；task-249 节标题/“离开 void”措辞已更正为 lockdown；此前“默认 void/SPECTATOR”说法对这两版不适用（仅 1.20.1/1.21.1 等支持 void）。chatauth/GUI/recon/zh 结论均在 lockdown 下成立。
- **真客户端低负载复测（task-255，PASS / 闭环）**：**同步 fg1144 客户端源码后 13/13 PASS**——9 项 freeze（W/S/A/D/SPACE/SHIFT/W+SPACE/W+SPACE+SPRINT/W+SPACE+SHIFT）**maxDev 全 0.0、endDist 全 0.0**；look 37/-13 保持；chat `/register`→AUTHENTICATED/locked=false；auth 后 W 30t **moved=3.686**。**注意（stale client 假阴性）**：T255A 仅换 server mods jar 时 fg1144 客户端仍跑旧 `ClientEvents`（05:57 旧源、无 `FrozenMovementInput` 类、compileJava UP-TO-DATE）→ 6 PASS/7 FAIL；把 f0f300b 的 `client/ClientEvents.java` 同步到 fg1144 并重新 compile（生成 `ClientEvents$FrozenMovementInput.class`）后 `run-1144-t255-freeze2.log` 即 13/13 PASS。与 task-234 的 ProtocolCodec 同理：**客户端侧改动必须同步 fg1144 客户端源码**。产品未变，HEAD `f0f300b` / jar `EE1DB73E…` / 69 tests；docs-only 追加见 VERIFICATION §12/§13。


- **legacy-client T255B/T255C 确认（最终）**：freeze **13/13 PASS**（9/9 maxDev=0.0/endDist=0.0）；**lockdown 9/9 PASS**（dim=overworld/non-spectator/title+subtitle+actionbar、**W 60t maxDev=0.0**、`/register`→AUTH、仍 overworld、HUD 清、W moved **6.000**）；look 37/-13 保持。fg1144 同步后与 f0f300b 仅差客户端 2 文件（`client/ClientEvents.java` 与 `UniLoginMod.java` hook）均已补齐；证据 `logs\evidence-t255retest\`、截图 `preview20e-1.14.4-task253-retest`；**task-253/255 P2 CLOSED**。

## 2026-12-26 task-255：1.14.4 冻结真客户端复测修正（stale client 同步后 13/13 PASS，闭环）

- **T255A 复测（task-253 新 jar f0f300b/EE1DB73E）仍 6 PASS/7 FAIL**（W 0.7498/S 0.1891/A 0.0784/D 0.0784/W+SPACE 0.0784/SPRINT 0.1019/SHIFT 0.0588）——经查是 **fg1144 客户端源码 stale**：`fg1144/.../client/ClientEvents.java` 仍为 05:57 旧版（7434B、SHA `9D6AEB59C2AEB5CC`、`interactionLocked() && !isVoidClient(mc)`、无 `FrozenMovementInput`/`savedNormalInput`），`build/classes/.../client` 只有旧 `ClientEvents.class` 7239B、无 `ClientEvents$FrozenMovementInput.class`，`compileJava UP-TO-DATE`；server mods jar 虽是 EE1DB73E，但 dev client 跑的是 fg1144 自己的旧 client 类 → 测到 task-245 旧行为（与 task-234 ProtocolCodec 同类坑）。
- **同步客户端源码后复测**：把 `f0f300b` 的 `src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java`（SHA `44C6620A51F94C19`）复制到 fg1144 并重新 compile（生成 `ClientEvents$FrozenMovementInput.class` 863B）→ `run-1144-t255-freeze2.log`：**HARNESS_DONE tag=t255-freeze checksPass=13 checksFail=0 failures=[]**；9 项 `FZ_RESULT`：**全部 maxDev=0.0 / endDist=0.0**（W/S/A/D/SPACE/SHIFT/W+SPACE/W+SPACE+SPRINT/W+SPACE+SHIFT）；`freeze_look_kept=true yaw=37.0 pitch=-13.0`；FZ_AFTER_REGISTER `phase=AUTHENTICATED/locked=false/auth=true`；`freeze_after_register_w_moved=true dist=3.686`。→ **1.14.4 task-253 P2 真客户端 PASS、闭环**。
- **产品未变**：HEAD `f0f300b` / jar `EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2` / 69 tests / 20 classes；只需 docs 记录。证据：`client-e2e-legacy-oldforge/logs/run-1144-t255-freeze2.log`、`run-1144-t255-freeze.log`、`server-1144-stdout-t255b.log`、`build-1144-t255b.log`；fg1144 ClientEvents 新 hash `44C6620A51F94C19`。
- **经验**：1.14.4/1.15.2 真客户端是 FG3 runClient（源码在 fg1144/fg1152）；换 server jar 不会更新客户端类。任何 client 侧修复（ProtocolCodec、ClientEvents、ClientState、UniLoginScreen）复测前必须先同步对应源文件并 compile（确认非 UP-TO-DATE）。
