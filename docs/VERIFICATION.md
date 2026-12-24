# UniLogin 1.17.1-Forge — 真实验证记录（VERIFICATION）

> 记录时间：2026-12-25 05:25（Asia/Shanghai）。**最终代码提交 `64542ca`**（本 docs 提交随后，分支 HEAD 以 `git log -1` 为准）。
> 最终产物 `build/libs/UniLogin-1.0.0-1.17.1-Forge.jar`：**21,630,040 字节**，
> SHA-256 **`852c1df791a3ad6ad520d2ce0a0b6897dabe300b3f2e1f4108b506df585bbd31`**，Java 17 / class major **61**。
> 本文所有数字均来自本机真实执行；raw 客户端是真实 1.17.1 协议客户端（minecraft-protocol 1.68，`auth:'offline'`，**不装客户端 Mod**）。
> 未执行/不可行项在 §8 明确列出 —— 不把 raw 服务端结果说成真实客户端结果。

## 1. 分支、契约基线、提交与产物

- 分支：`1.17.1-Forge`，**orphan**（无共同历史），`origin/1.17.1-Forge` 已 push；未 merge/rebase/cherry-pick 其他分支；
  未改 main、其他 worktree、契约原文、任务书或预览包。作者 `Codfish789 <codfish@codfish.top>`。
- 参考基线：`1.19.4-Forge` 完成态（`c95dd1e`，含 chat 三错踢修复 `ec3442f`）→ 文件级适配到真实
  Minecraft **1.17.1** / Forge **37.1.1** API。
- 文档一致性：`docs/contracts/*`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json）与
  main@`406c08b` 逐字节一致；`docs/acceptance/FIRST_BATCH.md`、`LICENSE` 与 main 一致；
  `docs/UX_STANDARD.md` 与 main 当前（SHA-256 `274A229FE500358704E8B6917C0B02C9885F11F512BCE395C4D2FF14114611AD`）一致（2026-12-25 最新口径）。
- 提交（`git log --oneline`）：
  - `d25e2a8` `feat(port): bootstrap 1.17.1-Forge build with Forge 37.1.1 and Java 17`
  - `61a6c89` `feat(port): adapt UniLogin to real 1.17.1 Forge 37.1.1 APIs (events, fmllegacy network, Log4j2)`
  - `6470474` `feat(reminder): move countdown+attempts to actionbar overlay; title+subtitle+actionbar refresh on locale change`
  - `487e1ad` `feat(isolation): default datapack void waiting-room with frozen movement, no Java dimension registration`
  - `8600c12` `fix(security): task-76 pre-void packet filter, C2S deny-by-default, Tab privacy and pre-login duplicate guard`
  - `c9adef6` `fix(security): do not re-mark pre-void pending on dimension-change listeners; set AUTHENTICATED before return teleport`
  - `64542ca` `fix(security): task-96 actively clear Team/Scoreboard/BossBar and hide other Tab entries on logout relock; resync on auth`
  - 随后 `docs(verification): record ...`（本文件、README、CONTRACT、UX_STANDARD 副本同步）。
- 构建（最终 jar）：`JAVA_HOME=jdk-17.0.20.1 ./gradlew --no-daemon clean build` → **BUILD SUCCESSFUL in 1m 33s**；
  日志 `D:\Project\UniLogin-scratch\impl-1171-forge\build96final.log`。`build/libs/` 只有 **一个** 文件（上述 jar）。
- `build/test-results/test/TEST-*.xml`：**65 tests / 16 个测试类，0 failed / 0 errors / 0 skipped**。
- 产物核验（`jar tf` / `javap -verbose`）：
  - `io/github/codfish789/unilogin/UniLoginMod.class` **major version 61**（`javap -verbose`）；
  - 总条目 **3525**；`net/minecraft/**`、`net/minecraftforge/**`、`com/mojang/**` 条目 **0**（不 shade MC/Forge）；
  - `data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json` 在包内（datapack-only，§4）；
  - `META-INF/mods.toml`（modId `unilogin`、version `1.0.0`、forge `[37,)`、minecraft `[1.17.1,1.18)`）；
    `pack.mcmeta` `pack_format: 7`（1.17.1）；
  - `META-INF/MANIFEST.MF`：`UniLogin-{Spec,Protocol,Schema,API}-Version`、`MixinConfigs: unilogin.mixins.json`、
    `MixinConnector: io.github.codfish789.unilogin.forge.mixin.UniLoginMixinConnector`；
  - `unilogin.mixins.json`：`mixins: []`、`server: [ServerLoginPacketListenerImplMixin, ServerGamePacketListenerImplMixin, ConnectionMixin]`；
    `unilogin.client.mixins.json`：`mixins: []`、`server: []`、`client: [InputMixin]`；
  - `unilogin.refmap.json`（1.17.1 SRG 名：`handleAcceptedLogin=m_10055_`、`handleCustomCommandSuggestions=m_7741_`、
    `handleMovePlayer=m_7185_`、`send=m_141995_`、`tick=m_7606_`、`gameProfile=f_10021_`）；
  - `assets/unilogin/i18n/` 10 语种 × **168 键**；`assets/unilogin/ddl/` 4 份 DDL；
  - 第三方 shade：`io/github/codfish789/unilogin/libs/{h2,mysql,mariadb,postgresql,jbcrypt}`，`org/sqlite/**` 保留原包名 + native。

## 2. 工具链与环境（真实 1.17.1）

| 项 | 值 |
| --- | --- |
| 主机 | Windows，`D:\Project\UniLogin-worktrees\1.17.1-Forge`（唯一写作用域） |
| JDK（Gradle / 运行） | Oracle JDK **17.0.20.1**（`C:\Program Files\Java\jdk-17.0.20.1`） |
| Gradle | wrapper **7.6.4**（`gradle/wrapper/gradle-wrapper.properties`，wrapper jar 入库） |
| ForgeGradle | **5.1.77**（buildscript classpath），mapping `official` 1.17.1 |
| Minecraft / Forge | **1.17.1 / 37.1.1**（官方 installer，maven.minecraftforge.net） |
| Mixin | **0.8.4**（Forge 37.1.1 自带 `libraries/org/spongepowered/mixin`） |
| 服务端 | 官方 `forge-1.17.1-37.1.1-installer.jar --installServer`（scratch `impl-1171-forge\server`） |
| Raw 客户端 | minecraft-protocol 1.68.0（version `'1.17.1'`，offline，纯协议、不装 Mod） |
| 代理 | `127.0.0.1:7897`（Gradle/git/curl；Maven 直连亦可） |

### 2.1 1.17.1 构建排障与真实 API 适配

1. **ForgeGradle 5.1.77 + Java 17**：FG 内部 `HackyJavaCompile` 以 MC 1.17 的 MCP `javaTarget=16` 在 JDK 16 工具链上编译
   userdev 映射产物，同时对 `tasks.withType(JavaCompile)` 施加 `--release 17` 会报 `release version 17 not supported`
   并中止 mapped jar 生成。处理：`--release 17` 只配置 `compileJava`/`compileTestJava` 两个命名的模组任务，FG 内部任务
   保持 Java 16；不声明 `minecraft.runs {}`（`RunConfigGenerator` 会克隆同样的 Java 16 编译任务）。缓存生成的
   mapped jar 路径：`~/.gradle/caches/forge_gradle/minecraft_user_repo/.../1.17.1-37.1.1_mapped_official_1.17.1.jar`。
2. **Forge 网络/事件包迁移**：`net.minecraftforge.fmllegacy.network.{NetworkRegistry, NetworkEvent, simple.SimpleChannel}`；
   服务器事件 `fmlserverevents.FMLServerStartingEvent/FMLServerStoppingEvent`；`ServerLifecycleHooks` 在
   `fmllegacy.server`；`BlockEvent` 在 `event.world`；`LivingSetAttackTargetEvent` 代替 `LivingChangeTargetEvent`；
   `ServerChatEvent` 只对非命令聊天触发（`handleChat` 中 `/` 直接走 `handleCommand`，命令不受 server-chat 取消影响）。
3. **1.17.1 API 差异**（编译期逐个修正）：`Component` 无 `literal/empty` → `TextComponent`；`Button.builder`/`Tooltip`
   不存在 → 显式 `Button(x,y,w,h,Component,OnPress,OnTooltip)` + `renderTooltip`；`Screen.rebuildWidgets` → `init(mc,w,h)`；
   事件 `getPlayer()/getEntityLiving()`；`teleportTo(ServerLevel,x,y,z,yaw,pitch)`（无 `RelativeMovement`）；
   `LanguageManager.getSelected()` → `LanguageInfo.getCode()`；`sendSystemMessage` → `sendMessage(Component, Util.NIL_UUID)`；
   `Registries.DIMENSION` → `Registry.DIMENSION_REGISTRY`；`JsonParser.parseString/parseReader` 不可用 → `new JsonParser().parse(...)`；
   无 `UUIDUtil` → `UUID.nameUUIDFromBytes("OfflinePlayer:"+name)`；`ClientPlayerNetworkEvent.LoggedInEvent/LoggedOutEvent`；
   `InputEvent.ClickInputEvent`（无 `InteractionKeyMappingTriggered`）；键位注册 `ClientRegistry.registerKeyBinding`。
4. **SLF4J NOP**：Forge 1.17.1 提供 `log4j-slf4j18-impl`，模组类加载器看不到 provider → 原先 `org.slf4j` 日志全静默
   （首次启动 `config/db` 生成却无 `UniLogin started` 行）。全部改用 Log4j2 API 后日志正常（`UniLogin 1.0.0 started…`、
   脱敏滤镜 `UniLogin log redaction filter installed on 6 appender(s)`、重复连接拒绝行）。
5. **Mixin 0.8.4 refmap/SRG**：`@Shadow` 字段在 1.17.1 运行时为 SRG 名，普通官方名 + refmap 字段条目不被
   `findRemappedField` 采用（实测 `@Shadow field gameProfile was not located... Using refmap`）；改为声明运行时名字
   `f_10021_`（`gameProfile`）、`f_129470_`（`packetListener`）后成功。方法注入走 refmap：`handleAcceptedLogin`→`m_10055_`、
   `handleCustomCommandSuggestions`→`m_7741_`、`handleMovePlayer`→`m_7185_`、`send`→`m_141995_`、`Input.tick`→`m_7606_`
   （由 `client_mappings.txt` + `joined.tsrg` 推导，`MixinWiringTest` 断言）。`handleMovePlayer` HEAD 位于
   `PacketUtils.ensureRunningOnSameThread` 之前（netty 线程），因此冻结回拉改为 `server.execute(...)` 到主线程。
6. **1.17.1 datapack 维度**：`DimensionType` codec 为 `fixed_time/has_skylight/has_ceiling/ultrawarm/natural/coordinate_scale/
   piglin_safe/bed_works/respawn_anchor_works/has_raids/min_y/height/logical_height/infiniburn/effects/ambient_light`；
   `infiniburn` 必须为 `minecraft:infiniburn_overworld`（无 `#`，带 `#` 时服务端启动报 `Not a valid resource location: #minecraft:infiniburn_overworld`）；
   `min_y=0,height=256,logical_height=256`；flat 生成器 settings 用 1.17.1 的 `structures:{structures:{}}` + `layers:[]` +
   `biome: minecraft:the_void`。详见 §4。

## 3. 自动化测试（`./gradlew clean build`）

**65 tests / 16 类，0 failed / 0 skipped**（`build/test-results/test/TEST-*.xml`）：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `core.protocol.ProtocolVectorsTest` | 3 | 协议向量（Challenge/ModeState/OpenGui/... 逐字节） |
| `core.I18nAndPasswordTest` | 5 | 10 语种 168 键 parity、actionbar/subtitle 新口径、BCrypt-SHA256 KAT、密码策略顺序 |
| `core.client.ClientViewPolicyTest` | 7 | 表单标题、真实 attempts/deadline、chat guide、交互锁、logout、reminder display |
| `core.client.ReminderStyleTest` | 5 | 渐变/计时、actionbar 刷新常量、真实 attempts 3→2→1/0xFF |
| `core.config.UxStandardConfigTest` | 4 | 新键默认/归一化/WARN/缺失键/reload；**默认 isolationMode=void**、非法回退 void |
| `core.isolation.IsolationPolicyTest` | 6 | 默认 void、invalid→void、显式 lockdown、512 网格、return dim、travel 规则（void 内不可离开） |
| `core.isolation.IsolationSecurityPolicyTest` | 4 | task-76 C2S allowlist/deny-by-default、SpectatorTeleport 拒绝、pre-void S2C 集合；task-96 locked-info（Team/Scoreboard/BossBar）drop 集合 |
| `core.runtime.AuthFlowTest` | 1 | 真实 SQLite + RSA/AES 完整 Challenge→Hello→REGISTER→LOGIN |
| `core.runtime.CommandFlowTest` | 5 | 完整聊天命令生命周期、管理命令、**第 3 次错密 KICK 25** 回归 |
| `core.runtime.ReminderFlowTest` | 5 | **actionbar 迁移**：title 常驻/副标题无秒/actionbar 每秒/真实 attempts 3→2→1/第 3 次错密 KICK25；**no-hello vanilla 路径**；迟到 locale 同时刷新 title+subtitle+actionbar；默认值；**task-96 反复 auth→/logout→/login 周期调用 lockHideMetadata / restoreScoreboardAndBossBars / restorePlayerList** |
| `core.runtime.PremiumFlowTest` | 4 | Premium 策略/SPI/自动登录 |
| `core.runtime.LoginGuardTest` | 2 | 登录守卫/preJoin 拒绝/审计 |
| `core.storage.StorageTest` | 4 | SQLite WAL/读写池/队列/fail-closed/事务 |
| `forge.ForgeBridgeProxyTest` | 1 | 代理信任 fail-closed |
| `forge.NetworkWireTest` | 3 | `[type]||appFrame` wire 编码/拒绝 |
| `forge.mixin.MixinWiringTest` | 6 | mixin 配置/refmap（含 1.17.1 SRG 字段/方法名）、注入点、client-only InputMixin、dedicated-only 注册 |

关键回归（`ReminderFlowTest.chatLogoutShowsLoginTitleAndWrongLoginAttemptsTick321ThenThirdKicks25`）：真实 SQLite + fake clock，
`/register` → `/logout` → 错密 #1 actionbar `剩余尝试次数：2` → #2 `1` → #3 KICK 25 + disconnect + 清 UI；无密码回显。
`CommandFlowTest.thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`：聊天 `/login` 三错 = KICK 25（`ERR_TOO_MANY_ATTEMPTS`）
+ 恰一次 disconnect，`remainingAttempts` 真实递减。**没有旧 1.20.1 不可达分支 bug**（`ERR_INVALID_PASSWORD && remaining==0`
在通用 terminal 分支之前处理）。

## 4. void 隔离 = 纯 datapack 维度（无 Java 注册）证据

- jar 内**仅** `data/unilogin/dimension/void.json` 与 `data/unilogin/dimension_type/void.json` 两个维度定义 JSON；
  `void.json` 引用 `"type": "unilogin:void"`，`flat` generator（`minecraft:the_void`、`layers: []`、`structures:{structures:{}}`）；
  `dimension_type/void.json` 为 1.17.1 字段（`min_y=0, height=256, logical_height=256, fixed_time=6000, effects=minecraft:overworld`）。
- 源码扫描（`Get-ChildItem src/main/java -Recurse | Select-String 'ModDimensions|Registry\.register|registerDimension|new ServerLevel|DimensionType|DIMENSION_TYPE_REGISTRY|LEVEL_STEM_REGISTRY'`）：
  **命中 0 条维度相关**，唯一 `Registry.register` 命中的是 `ClientRegistry.registerKeyBinding`（客户端键位，非维度）。
  维度只出现为 `server.getLevel(ResourceKey.create(Registry.DIMENSION_REGISTRY, rl))` 查找（`ForgeBridge.java:274`、
  `ForgeEvents.java:330`）以及地图字符串 `unilogin:void`。无 `ModDimensions`、无 `DimensionType` Java 对象、无服务端 World 创建。
- 运行期证据（每次 `ZZ-*` 运行）：`server-stdout.log` 在停服时出现
  `Saving chunks for level 'ServerLevel[world]'/unilogin:void`；`world/dimensions/unilogin/void/{data,entities,region}` 生成；
  默认生成的 `config/unilogin/config.json` 含 `"isolationMode": "void"`；无配置/数据包报错。
- 该维度仅服务端数据包加载，不发送给客户端（jar 中无客户端 packet/dimension 注册、无自定义 payload 传维度）。
- 无传送门/命令入口：`ForgeEvents.onTravelDimension` 对 `to == unilogin:void` 仅在 `AuthManager.isLocked(player)` 时放行
  （即 UniLogin 的隔离传送）；其它（OP `/execute in unilogin:void run tp` 等）一律取消；`AuthManager.allowLockedTravel`
  对已在 void 的锁定会话只允许 to==void，不能离 void。

## 5. task-76 安全补强 E2E（最终 jar `852c1df7…`）

原始脚本 `D:\Project\UniLogin-scratch\impl-1171-forge\client\security-1171.js`，真实 1.17.1 服，默认 void 配置，
**21/21 PASS**（`runs\ZZ-security\results\security-2026-12-24T20-04-23-962Z.json`；`client\security-*.log`；`server-stdout.log`）：

| 审计项 | 实测结果 |
| --- | --- |
| **P1-2 join→void 泄漏** | 原始客户端从连接第 1 个 play 包起记录：void 传送前共 **17** 个包，`PRE_VOID_DANGER`（chunk/light/entity/position/spawn_position/particle/sound/time/border/…）命中 **0**；实际 pre-void 序列仅 `custom_payload,login,difficulty,abilities,held_item_slot,declare_recipes,tags,declare_commands,unlock_recipes,player_info(self),window_items,game_state_change,...`；进入 void 后才收到 81 chunk/light 与实体。对比修复前同探针：pre-void 含 **121 map_chunk + 121 update_light + 23 entities + position**（`runs\probejoin\client-stdout.log`）。 |
| **P0-1 SpectatorTeleport** | 锁定 void 玩家 B 向已认证主世界玩家 A 的 UUID 发送原版 `spectate`（`ServerboundTeleportToEntityPacket`）→ 1.2s 内 **无 respawn、无 position、无新 chunk**；RCON `data get entity B Dimension` 仍 `"unilogin:void"`、Pos 仍为 B 的 anchor；B 未掉线。 |
| **P0-1 C2S deny-by-default** | 同 B 依次发送 `query_block_nbt`、`abilities`、`set_creative_slot`、`select_trade`、`update_command_block`：之后 0.9s 仅收到常规 `set_title_subtitle/action_bar/update_time`，无 `tag_query`/`abilities`/`window_items`/`set_slot`/`open_screen`，无 kick；RCON 位置/维度不变。 |
| **P0-1 player_info/Tab** | B 在预隔离期与 void 内共收到 3 个 `player_info` 包，entries 全为 B 自己 UUID（A 已在线但不出现在 B 的 Tab）；认证后 `restorePlayerList` 重发 ADD_PLAYER 含 A+B（`[SecA..., SecB...]`）；A 未泄露给锁定 B。 |
| **P0-2 同名顶号** | A/B 在线时用 `SecB...` 重新连接 → 新连接在 login 阶段被断开（`This account is already online on another connection. This connection was refused.`，`login:false`），B 连接未结束（`ends=0`）、位置/提醒正常（actionbar 继续更新）；大小写变体 `secb...` 同样被拒绝、旧会话保留；认证后用同名再连仍拒绝且 B 可正常移动。服务端日志：`UniLogin refused duplicate connection before login success: SecB... / secb...`。 |
| 认证恢复 | B `/register` 后回主世界（respawn gamemode 0）、RCON Dimension `minecraft:overworld`、Tab 恢复含 A；认证后 C2S allowlist 不再生效（B 移动被服务端接受，RCON x +0.25）。 |

修复过程中真实发现并修正：`ServerGamePacketListenerImpl` 在维度切换/重生时会再次构造；若在构造函数无脑标记 pre-void，
会把已认证玩家重新标成 pending 并让 C2S deny-by-default 永久丢弃其移动包（表现为 auth 后无法移动）。修正：
`markPreVoidPending` 仅对尚无 session 的首次连接生效；认证成功路径先置 `AUTHENTICATED` 再做返回传送；`isLockedOrPreVoid`
会清理陈旧 pending。修后 `ZZ-title` 51/51 且 `ZZ-security` 21/21。

## 6. 真实 Dedicated Server + raw E2E（最终 jar `852c1df7…`）

服务端：Forge 37.1.1 Dedicated Server，`online-mode=false`、`server-port=25717`、`enable-rcon=true`（RCON 25718）、
`view-distance=4`、`level-type` 默认；每次运行由 `run-raw.ps1` 清空 `world/config/logs` 并装入当前 jar/fixture，跑完
stdin `stop` 正常停服（exitCode=0）。**每个 run 的 `server-stdout.log` 无 ERROR/FATAL/Exception/Mixin apply**（仅有
Forge 自身的 `Incorrect key server.removeErroringBlockEntities…` 配置修正 WARN）。运行脚本/结果：
`D:\Project\UniLogin-scratch\impl-1171-forge\run-raw.ps1`、`runs\ZZ-*\`（原始 log、result JSON、installed-config、db、audit）。
所有 run 的 jar 均为 `852c1df791a3ad6ad520d2ce0a0b6897dabe300b3f2e1f4108b506df585bbd31`（`run-ZZ-*.log` 头部记录）。

> 注：下表 `ZZ-*` 是 task-66 在 jar `096c32af…` 上的基线结果；task-96 完成后，在同一最终 jar `852c1df7…`
> 上以 `T96-*` 标签**全部复跑**（`T96-meta` 12/12、`T96-title` 51/51、`T96-security` 21/21、`T96-full` 23/23、
> `T96-chat` 7/7、`T96-zero` 5/5、`T96-lockdown` 3/3、`T96-timeout` 5/5），结果文件在 `runs\T96-*\results\`，
> 日志 `run-T96-*.log`；均通过，详见 §9。

| Run（label） | 脚本 / 配置 | 结果 | 关键证据 |
| --- | --- | --- | --- |
| `ZZ-full` | `client/unilogin-e2e.js`，默认 void 配置 | **23/23 PASS** | Challenge/ClientHello/ModeState/ModeSwitch/OpenGui；LOGIN 未知账号→ERR_NOT_REGISTERED(2)+rotated Challenge；REGISTER→OK；新连接 LOGIN→OK；错密→ERR_INVALID_PASSWORD(1) remainingAttempts=2→rotation→correct OK；wire 前缀/长度向量全部通过。`runs\ZZ-full\results\server-2026-12-24T20-05-54-701Z.json` |
| `ZZ-title` | `client/ux-1171.js --scenario title`，默认配置（void/title/10s/timeout 60） | **51/51 PASS** | 见下表 §6.1。`runs\ZZ-title\results\ux-title-2026-12-24T20-02-30-994Z.json` |
| `ZZ-security` | `client/security-1171.js`，默认配置 | **21/21 PASS** | §5。`runs\ZZ-security\results\security-2026-12-24T20-04-23-962Z.json` |
| `ZZ-chat` | `fixtures/chat.json`（`chatReminderDisplay=chat`，void 默认） | **7/7 PASS** | 无 title/actionbar；初始 guide 1 条；约 **9999ms** 后单行聊天提醒 `[UniLogin] /register <password> <confirm> (48s)`；无 title 始终；void 冻结仍生效（4 次位置包全部 snap）。`runs\ZZ-chat\results\ux-chat-2026-12-24T20-07-22-107Z.json` |
| `ZZ-zero` | `fixtures/zero.json`（`chatReminderIntervalSeconds=0`） | **5/5 PASS** | 仅 1 条 guide；11s 后 chats=1；无 title/actionbar；void 冻结仍生效。`runs\ZZ-zero\results\ux-zero-2026-12-24T20-09-03-539Z.json` |
| `ZZ-lockdown` | `fixtures/lockdown.json`（显式 `isolationMode=lockdown`） | **3/3 PASS** | 不进入 void（0 个 void respawn，login overworld）；title/subtitle/actionbar 正常；发送位置包后 tick guard 拉回 anchor（x 回 80.5）。`runs\ZZ-lockdown\results\ux-lockdown-2026-12-24T20-10-46-068Z.json` |
| `ZZ-timeout` | `fixtures/timeout.json`（`authTimeoutSeconds=10`） | **5/5 PASS** | 10s 超时 → `S2C_KICK` 自定义载荷 reason=**26**（`wireHex=05554c474e000105001a0000000000000000`）+ `kick_disconnect` “Login timed out (10s)…” + 断开；之前已先回传 overworld（respawn overworld gm 0）并清 title（clears=1）。`runs\ZZ-timeout\results\ux-timeout-2026-12-24T20-12-02-634Z.json` |

合计 raw E2E 在最终 jar 上：**23 + 51 + 21 + 7 + 5 + 3 + 5 + 12 = 127 checks，127 PASS / 0 FAIL**
（其中 12 项为 task-96 有状态元数据探针，见 §10；其余 115 项为 task-66 回归，最终 jar 上复跑结果见下表/§6 与 §5）。

### 6.1 `ZZ-title`（in-scope 核心 UX/隔离/命令/三错踢，全部 vanilla 无 ClientHello 路径）

51 个断言（result JSON 全量）涵盖：

- **默认 void + datapack + SPECTATOR + 网格 anchor**：join 后 `respawn` `worldName=unilogin:void`、gamemode 3；首个位置在
  512 格网格+y=100（如 `(-376319.5,100,-68095.5)`）；RCON `Dimension="unilogin:void"`、`Pos` 与 anchor 一致（±0.01）。
- **vanilla（无 Mod、无 ClientHello）提醒**：初始仅 1 条指南 `[UniLogin] Not registered. Use /register <password> <confirm>`；
  title 明文 `[ Register ]` 且原始 JSON 含逐字颜色 `#38BDF8/#5EEAD4/#65E9F0/#74BAF9/#…` + `bold:true`；
  subtitle 明文 `/register <password> <confirm>`（无数字/无 `·`）；actionbar 明文 `Time left: 60s · Attempts left: 3`
  且原始 JSON 含灰标签+金 bold 数字；2.1s 后 actionbar 秒数递减（60→58）、title 只发送 1 次（未每秒重发）、无清屏；
  持续 >10s 后 title 仍仅 1 次、clears=0、actionbar ≥9 次（常驻 + 每秒刷新）、chat 无刷屏。
- **冻结**：look-only `look` 包 300ms 内不触发任何位置回拉（允许环顾）；连续 5 个位置包（55ms 间隔）→ 收到 ≥4 个
  `position` 回拉，最后位置 = anchor（±0.01）；RCON Position 仍 anchor、Dimension 仍 void。
- **迟到 locale**：`ClientSettings` 改 `zh_cn` 后收到新 title `[ 注册 ]`、subtitle `&b&l/register…<密码>…`、
  actionbar `剩余时间：… 秒 · 剩余尝试次数：3`；三者同时刷新；chats/clears 不增；随后每秒 actionbar 继续中文。
- **`/register` 聊天命令**（vanilla）：成功后 `respawn` 回 `minecraft:overworld`、gamemode 0；返回位置 = 原位置
  （由服务端 `logged in with entity id … at (x, y, z)` 日志做真值，客户端不再收到预 void 位置包）；`clear_titles` +
  空 actionbar；一行绿色 `注册成功，已自动登录。`；1.5s 后无 title/actionbar 再发；RCON Dimension overworld；
  认证后发送 0.25 步长位置包 → RCON 位置实际改变（x +0.25，重试机制规避 vanilla 对 raw 客户端的传送确认/移动校验）。
- **`/logout`**：单条本地化聊天行（`已登出。 /login <密码> 或 /login gui`）；`respawn` 回 `unilogin:void`/SPECTATOR；
  回到同一个 512 网格 anchor；title `[ 登录 ]` + 命令副标题 + actionbar `剩余尝试次数：3`。
- **chat `/login` 三错踢（真实 3→2→1）**：错 #1 → actionbar `剩余尝试次数：2`；#2 → `1`；两次均无 KICK/disconnect、
  仍 UNAUTHENTICATED；第 3 次 → 自定义 S2C_KICK **reason=25** + `kick_disconnect`（“密码错误次数过多…”）+ 1 次断开 +
  clear + 之后无 actionbar；chat 三项错误回显均为 `密码错误。`，全程无密码回显。
- **新连接正确 `/login`**：重新连接 → title `[ Login ]`；`/login <password>` → respawn overworld gm 0 + 绿字
  `Login successful. Welcome back!`。
- 另：`chat`/`zero`/`lockdown`/`timeout` 见 §6 表；`ZZ-full` 23/23 验证协议状态机细节。

### 6.2 三错踢修复对照

- 1.19.4-Forge `ec3442f` 的修复要点已带入 1.17.1 源码：`applyOutcome` 的聊天命令错误路径在通用 `terminal` 分支**之前**
  判断 `o.code == ERR_INVALID_PASSWORD && s.remainingAttempts == 0` → `clearTitle` / leave void / 发 S2C_KICK(25) /
  `closeSession` / `bridge.disconnect(Too many…)`。
- 单测：`ReminderFlowTest`（fake clock、真实 AuthManager/SQLite）与 `CommandFlowTest` 均通过（见 §3）。
- Raw：`ZZ-title` 中第 3 次错密断言 `reason==25`、`kick_disconnect` 文本、恰 1 次断开、attempts 3→2→1、清 UI。

## 7. UX_STANDARD 实现/验证对照与 10 语种

| 标准项 | 实现 | 验证 |
| --- | --- | --- |
| 默认 10s 提醒 + display=title/chat + interval=0 | `Config.defaults`：10/title/void；`ReminderStyle`；`AuthManager.tickReminder` | `UxStandardConfigTest`；`ZZ-title`（默认 title）、`ZZ-chat`、`ZZ-zero` |
| 常驻彩色渐变 title + 命令-only subtitle + actionbar 秒数/次数 | `ForgeBridge.gradientTitle/reminderTitle/reminderSubtitle/reminderActionbar/clearReminderTitle`；`ReminderStyle.ACTIONBAR_REFRESH_*`；`AuthManager` | 单测 `ReminderStyleTest`/`ReminderFlowTest`；raw `ZZ-title`（原始 JSON 颜色、每秒、title 不重发、清零） |
| 无 Mod/无 ClientHello 同样收到 | `sendGuide`→`startPersistentTitle` 不依赖 `s.hello`；`tickReminder` 同样 | raw `ZZ-title`（全程不发 ClientHello/任意 UniLogin C2S，只发命令） |
| 迟到 ClientSettings 刷新 title+subtitle+actionbar | `AuthManager.onLocaleUpdate` → `titleRefreshAll` → `startPersistentTitle` | `ReminderFlowTest`；raw `ZZ-title` 中文切换 |
| actionbar attempts 3→2→1（Login/Register 均显示） | `ReminderStyle.attemptsForActionbar`（0xFF→timeOnly）；`applyOutcome` 更新后清零刷新时刻 | `ReminderStyleTest`、`ReminderFlowTest`、raw `ZZ-title` |
| 10 语种 168 键、key/占位符 parity、actionbar 本地化/颜色、subtitle 去秒 | 10×JSON 更新；`I18nAndPasswordTest` 两个测试 | `I18nAndPasswordTest`（168 键、`&6&l{seconds}`/`&6&l{attempts}`/`&7`、subtitle 无 `{seconds}`） |
| GUI：表单名标题/无 first-time/眼睛/Time+Attempts 位置/小窗/中途状态 | `UniLoginScreen`（1.17.1 适配：`TextComponent`、显式 `Button`、`OnTooltip`、`init()` 重建、`GuiComponent`） | **仅编译 + `ClientViewPolicyTest` 纯策略单测**；真实 1.17.1 客户端视觉未实机（§8） |
| 客户端本地交互/移动锁 | `ClientEvents`（`ClickInputEvent`、`PlayerInteractEvent`、`AttackEntityEvent`）+ `InputMixin`（`Input.tick` TAIL 清零）+ `ClientEvents` 残余速度 | 编译 + `MixinWiringTest`（client-only config/refmap/注解）；**真实客户端行为未实机**（§8） |
| 服务端封锁/ghost 保护 | 既有 Forge 事件取消 + `ClientboundBlockUpdatePacket`/背包 resync + C2S deny-by-default（对交互包保留事件路径以触发 resync） | 事件路径由 1.19.4 基线继承；**1.17.1 raw 未做挖/放 ghost E2E**（§8） |
| `/logout` 单条/绿字/短 guide/未注册仅 register | `AuthManager`/`ClientViewPolicy` | `ClientViewPolicyTest`、raw `ZZ-title`（guide、logout、register/login 绿字） |
| 默认 void + 冻结 + 回传 | §4/§5/§6 | `ZZ-title`、`ZZ-security`、`ZZ-timeout`、`IsolationPolicyTest`、`IsolationSecurityPolicyTest` |
| 显式 lockdown 回归 | `IsolationPolicy`/`Config`；`AuthManager` | `ZZ-lockdown` 3/3；单测 |

## 8. 未验证 / 限制（如实声明）

**未实机验证（没有可用的真实 1.17.1 客户端/显示环境；raw 客户端不能替代真实客户端验收）**：
1. 真实 1.17.1 客户端 GUI 视觉/交互：标题、眼睛图标、Time/Attempts 布局、854×480 适配、Esc 行为、绿字渲染、GUI 开关
   `/login gui`、`/logout` 重开 GUI；仅编译 + 纯策略单测 + 源码级标准核对，**UNVERIFIED**。
2. 真实客户端 `InputMixin` 本地移动输入锁、`ClickInputEvent` 交互锁、`OnTooltip` 眼睛 tooltip、本地 ghost 预测行为；
   仅代码/`MixinWiringTest` 证明接线，**UNVERIFIED**。
3. 客户端 Mod 在 1.17.1 的完整实际启动（`unilogin.client.mixins.json` 在物理客户端的加载、`ClientRegistry` 键位注册）；
   服务端从未加载 client mixin（设计如此）；**UNVERIFIED**。
4. 真实客户端的 ghost 保护（挖/放/右键无效、无 ghost、认证后可挖可放并持久、重连不变）：服务端事件取消 + resync
   代码沿用 1.19.4 基线，但 1.17.1 raw 未做该组 E2E，**UNVERIFIED**。
5. `void` 下与 `pending_restore`/`safeSpawn`/`inventoryBackup` 组合：默认均关闭；同开时策略回退 `lockdown`
   （`IsolationPolicyTest` 覆盖），未做组合 E2E。`/login gui` 期间仍在 void、GUI 成功返回仅由 `applyOutcome` 单元测试与
   raw `/register` 返回覆盖，GUI 交互未实机。
6. 多玩家互相不可见（512 格分散）：`IsolationPolicyTest` 覆盖至少 512 格间隔；raw 仅验证单玩家 anchor/RCON；未做
   双客户端同屏渲染验证。
7. 在线模式（`online-mode=true`）、正版校验、TrueUUID、`premium` SPI、IP 会话、代理信任、LAN、临时封禁的 raw E2E
   未做（大多由单测覆盖：`PremiumFlowTest`、`ForgeBridgeProxyTest`、`LoginGuardTest`、`IsolationPolicyTest`）；
   本机 raw 全部 offline-mode。
8. MySQL/MariaDB/PostgreSQL/H2 **运行期**未连真实数据库（`StorageTest` 覆盖 SQLite WAL/队列/恢复；H2 用于部分单测初始化）；
   DDL 随包提供未逐库运行。管理员命令（console/RCON/OP）未做 1.17.1 raw E2E；`/unilogin reload` 未在 1.17.1 raw 复测。
9. `void` 维度拍屏/真实客户端 nonAir=0、entityCount=1：未实机；raw 证明维度名、SPECTATOR、anchor、RCON 位置/维度、
   进入 void 后 81 个 void chunk。`world/dimensions/unilogin/void` 由服务端生成；主世界生成不在 raw 检查范围。
10. 1.17.0、1.17.1 Forge 的其他小版本（只测 37.1.1）；GTNH/1.7.10 不适用。
11. `docs/UX_STANDARD.md` 中历史残留的一行“默认 lockdown”（§5.2 末尾）与顶部/§1/§5.2 标题的最新用户口径冲突；
    本分支按最新口径（默认 void，显式 lockdown 可选）实现并在 CONTRACT §4 标注。
12. 真实客户端“动作栏/标题”的客户端字体/宽度/854×480 裁切只做了文案长度与 i18n 测试（actionbar 最短），未实机；
    `title` 料想为 `[ Register ]`（已 raw 验证文本与颜色 JSON）。
13. 崩溃恢复边界：SQLite WAL NORMAL（正常停服/checkpoint 已在每次 run 验证 `stop` 正常 exit）；JVM 强杀/WAL 回放未在
    本分支重新做断电测试（沿用 1.19.4 基线结论，`StorageTest` 覆盖）。
14. 反作弊/vanilla 对 raw 客户端的移动校验（`moved wrongly`）属原版行为：认证后移动测试用 0.25 步长 + 重试取得
    RCON 真值；不改 vanilla 校验逻辑。
15. task-96 的 Team/Scoreboard/BossBar 清除/恢复由 raw 有状态探针（客户端仅记录协议包 + 模拟客户端模型）验证；
    **真实 1.17.1 客户端（如 1.20.1-Fabric 的 `client-e2e p8-tab` 截图/画面）未实机**——"sidebar/队伍/BossBar 在真实客户端
    画面消失并恢复"仅由协议包序列推断，**UNVERIFIED**；raw 客户端本身不渲染世界。
16. task-96 只覆盖 Team / Scoreboard / BossBar（以及 `/logout` 的他人 Tab 移除）；Fabric task-82 的其它锁定信息通道
    （他人聊天、加入/离开系统消息、tab header/footer、死亡消息）**未在本分支同步过滤**，属已知残留（不属于 task-96 验收范围）。

## 9. task-96 / Fabric task-91 同步：`/logout` 重锁主动清除 Team/Scoreboard/BossBar + Tab

**问题**：task-66 的过滤器只阻止**新**的 Team/Scoreboard/BossBar 元数据；`/logout` 重锁前已收到的（sidebar、队伍、
BossBar）仍留在客户端，且 `/logout` 未移除已显示的他人 Tab。1.20.1-Fabric 真客户端 `p8-tab` 发现并由 task-91
`bbc946f` 修复；本分支按 1.17.1 真实 API 等价实现（成功 → 重锁清除 → 锁定期过滤 → 登录恢复 → 二次重锁再清/再恢复）。

### 9.1 实现（1.17.1-Forge，提交 `64542ca`）

- `AuthManager.relockAfterLogout`（`/logout`、`/unregister`、GUI relock 共用）在重锁后调用
  `RuntimeBridge.lockHideMetadata` → `ForgeBridge.lockHideMetadata`（仅在 `voidFilterActive()` 即默认 void 生效；显式
  lockdown 保持旧行为 no-op）：
  1. **Tab**：向刚重锁玩家发 `ClientboundPlayerInfoPacket(REMOVE_PLAYER, 其他在线玩家)`（只移除别人、保留自己）；
  2. **Team**：对 `server.getScoreboard().getPlayerTeams()` 每个 `PlayerTeam` 发
     `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；
  3. **Scoreboard**：对每个 `Objective` 的每个 `Score` 先发
     `ClientboundSetScorePacket(Method.REMOVE, objectiveName, owner, 0)`（1.17.1 构造器参数顺序见下），再发
     `ClientboundSetObjectivePacket(objective, METHOD_REMOVE)`；
  4. **显示槽**：`for slot in 0..Scoreboard.DISPLAY_SLOTS-1` 发 `ClientboundSetDisplayObjectivePacket(slot, null)`（19 个）；
  5. **BossBar**：对 `server.getCustomBossEvents().getEvents()` 中 `bar.getPlayers().contains(p)` 的每个
     `CustomBossEvent` 发 `ClientboundBossEventPacket.createRemovePacket(bar.getId())`；**不从 server 端 viewers/players
     移除**（因此认证后可 re-add）。
  - 这些“主动清除”包在 `ForgeLoginGuard.beginMetaBypass/endMetaBypass` 窗口内发送（`finally` 保证复位），穿过锁定
    过滤器；窗口结束后新元数据继续被丢弃。**服务端 Team/Scoreboard/BossBar 状态完全不变**（RCON 查询 B 分数仍 7、
    bossbar players 仍在）。
- **锁定期新元数据过滤**：`ForgeLoginGuard.shouldDropOutbound` 在 `rm.isLocked(id) && rm.voidFilterActive()` 时丢弃
  `ClientboundSetPlayerTeamPacket / ClientboundSetObjectivePacket / ClientboundSetDisplayObjectivePacket /
  ClientboundSetScorePacket / ClientboundBossEventPacket`（`LockedPacketFilter.LOCKED_INFO_DROP`）；同 5 类也加入
  `PRE_VOID_DROP` 与 `IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP/PRE_VOID_S2C_DROP` → **初始 locked 与重锁后**任何
  新改分/改色/新 BossBar 都不会到客户端。既有 `player_info` 自截断保持。
- **认证恢复**：4 个认证成功路径（`applyOutcome` 成功、premium auto、exempt、admin force-login）在 `restorePlayerList`
  后调用 `RuntimeBridge.restoreScoreboardAndBossBars` → `ForgeBridge.restoreScoreboardAndBossBars`：所有 Team
  `createAddOrModifyPacket(team, true)`；每个**处于显示槽**的 objective 发 `METHOD_ADD` + 全部 `Score`(CHANGE) +
  `ClientboundSetDisplayObjectivePacket(slot, objective)`；玩家为 viewer 的命令 BossBar 发 `createAddPacket(bar)`。
  `restorePlayerList`（task-76）继续发完整 ADD_PLAYER，与 Tab 移除成对。
- **1.17.1 API 实查要点**：
  - 类为 `net.minecraft.world.scores.{Scoreboard,Objective,Score,PlayerTeam,Team}` + `net.minecraft.server.ServerScoreboard`
    （不是 1.18+ 的 `ScoreboardObjective`/`ScoreboardPlayerScore`）；无 `BossBarManager`，用
    `MinecraftServer.getCustomBossEvents()` + `CustomBossEvent.getPlayers()`。
  - `ClientboundSetScorePacket` 1.17.1 **构造器参数顺序为 `(Method, objectiveName, owner, score)`**——字节码里
    `arg2→objectiveName, arg3→owner`，字段名却是 `owner`/`objectiveName`（顺序相反）。按字段名直觉传参时客户端解出
    `itemName=objective, scoreName=owner`（owner/objective 写反）；已按 `(method, objective.getName(), score.getOwner(), n)` 修正。
    线格式：owner、action varint、objectiveName、value(可选)。
  - `ServerScoreboard.Method` 为 `CHANGE(0)/REMOVE(1)`；`ClientboundSetPlayerTeamPacket` 的 `mode`：0 add / 1 remove /
    2 change / 3 join / 4 leave；`ClientboundBossEventPacket` action 0 add / 1 remove；`scoreboard_objective` action
    0 add / 1 remove；`scoreboard_display_objective` 清空时 `name=""`。

### 9.2 单测（65 tests / 16 类中的 task-96 增补）

- `ReminderFlowTest.relockClearsMetadataAndAuthResyncsAcrossRepeatedCycles`（真实 SQLite/AuthManager + fake clock）：
  register 后 `metaRestores=1, playerRestores=1, lockHides=0`；`/logout` 后 `lockHides=1`；`/login` → `metaRestores=2,
  playerRestores=2`；再 `/logout` → `lockHides=2`；再 `/login` → `metaRestores=3`（3 个 logout/login 周期）。
- `IsolationSecurityPolicyTest.lockedInfoMetadataIsDroppedBothWhileLockedAndInThePreVoidWindow`：5 类元数据同时在
  `LOCKED_INFO_S2C_DROP` 与 `PRE_VOID_S2C_DROP`；login/respawn/custom payload/title/subtitle/actionbar/player_info/
  chunk 等不受影响；null 安全。
- `ReminderFlowTest.RecordingBridge` 记录 `lockHides/metaRestores/playerRestores`。

### 9.3 raw 有状态探针（`client/meta-1171.js`，真实 Forge 1.17.1 服 + RCON + 2 个 raw 无 Mod 客户端，默认 void）

**12/12 PASS**：`runs\T96-meta\results\meta-2026-12-24T21-21-37-183Z.json`，日志 `runs\T96-meta\client\meta-*.log`。
流程与断言：

1. B `/register` 认证在主世界；RCON 创建：`team add t96team` + `team modify color red` + `team join t96team B`、
   `scoreboard objectives add t96obj dummy`、`scoreboard players set B t96obj 7`、`scoreboard objectives setdisplay sidebar t96obj`、
   `bossbar add t96:bar "Task96 Bar"` + color red + `players @a` + visible。
2. A 新加入（默认 void 锁定）→ **`locked_initial_no_meta_packets`**：teams/objs/displays/scores/bars 全部 0；
   **`locked_initial_tab_self_only`**：player_info 仅 A UUID；`bossbar set t96:bar players @a`（A 在线后实时 add，viewers=2）
   → **`locked_new_bossbar_add_stays_filtered`** bars=0。
3. A `/register` → **`auth1_register_restores_team_scoreboard_bossbar`**：team add 1、objective add 1、sidebar display 1
   （pos=1 name=t96obj）、score change 1（item=B, obj=t96obj, **value=7**）、BossBar add 1（同一 UUID
   `f7546475-…`）；**`auth1_tab_restored_other_players`**：add_player 含 A+B。
4. A `/logout` → **`logout_actively_clears_team_objective_display_score_bossbar`**：team remove 1（mode=1）、objective remove 1
   （action=1）、display clear 1（pos=1 name=""）、score remove 1（action=1）、BossBar remove 1（action=1 精确同 UUID）；
   **`logout_hides_other_players_from_tab`**：player_info `remove_player` 只含 B（未移除 A）。RCON `scoreboard players get B
   t96obj` 仍 7 → 服务端状态未改。
5. 锁定期 RCON `scoreboard players set B t96obj 9`、`bossbar set t96:bar color blue`、`team modify t96team color blue` →
   **`locked_after_logout_new_metadata_stays_filtered`**：A 的 teams/objs/displays/scores/bars 计数完全不变。
6. A `/login` → **`login_restores_team_scoreboard_bossbar_again`**：team/obj/display/bar 再次到达，score change
   **value=9**；**`login_restores_tab_other_players`**：add_player 含 A+B。
7. **第二次** `/logout` → **`second_logout_clears_again`**：team remove/objective remove/display clear/score remove/
   BossBar remove 再次全部到达；**第二次** `/login` → **`second_login_restores_again`**：再次恢复（value=9）。

### 9.4 最终 jar 全量回归（`T96-*`，jar `852c1df7…`）

| Run | 结果 | 结果文件（`runs\T96-…\results\`） |
| --- | --- | --- |
| `T96-meta` | **12/12** | `meta-2026-12-24T21-21-37-183Z.json` |
| `T96-title` | **51/51** | `ux-title-2026-12-24T21-23-22-483Z.json` |
| `T96-security` | **21/21** | `security-2026-12-24T21-25-16-302Z.json` |
| `T96-full` | **23/23** | `server-2026-12-24T21-26-38-924Z.json` |
| `T96-chat` | **7/7** | `ux-chat-2026-12-24T21-28-03-787Z.json` |
| `T96-zero` | **5/5** | `ux-zero-2026-12-24T21-29-12-671Z.json` |
| `T96-lockdown` | **3/3** | `ux-lockdown-2026-12-24T21-30-34-042Z.json` |
| `T96-timeout` | **5/5** | `ux-timeout-2026-12-24T21-31-44-294Z.json` |

合计 **127/127 PASS**。各 run `server-stdout.log` 无 ERROR/FATAL/Exception/Mixin apply（仅 Forge
`removeErroringBlockEntities` 配置 WARN）；日志 `run-T96-*.log`。`T96-title` 仍通过三错 KICK25、初始 void 冻结、
look-only、locale 刷新、`/logout` 重进、`/register` 回原位置与可移动等全部断言；`T96-security` 21/21 证明
spectate/C2S deny/player_info 自截/Tab 恢复/同名顶号不回归；`T96-lockdown` 3/3 证明显式 lockdown 不受
task-96 元数据清理影响。

## 10. 复现

```powershell
# 构建 + 全部单测
cd D:\Project\UniLogin-worktrees\1.17.1-Forge
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat --no-daemon --offline clean build

# 真实服务端 + raw E2E（scratch 工具与 1.17.1 服务端已装）
cd D:\Project\UniLogin-scratch\impl-1171-forge
$env:NODE_PATH='D:\Project\UniLogin-scratch\impl-1194-forge\client\node_modules'
.\run-raw.ps1 -Script .\client\ux-1171.js -Label title -Port 25717 -ScriptArgs '--scenario','title','--user','T1'
.\run-raw.ps1 -Script .\client\security-1171.js -Label security -Port 25717
.\run-raw.ps1 -Script .\client\meta-1171.js -Label meta -Port 25717
.\run-raw.ps1 -Script .\client\unilogin-e2e.js -Label full -Port 25717
.\run-raw.ps1 -Script .\client\ux-1171.js -Label chat -Config .\fixtures\chat.json -Port 25717 -ScriptArgs '--scenario','chat','--user','T2'
```

原始证据目录（本机 scratch，不入库）：`runs\ZZ-title`、`runs\ZZ-security`、`runs\ZZ-full`、`runs\ZZ-chat`、`runs\ZZ-zero`、
`runs\ZZ-lockdown`、`runs\ZZ-timeout`（task-66）；`runs\T96-meta`、`runs\T96-title`、`runs\T96-security`、
`runs\T96-full`、`runs\T96-chat`、`runs\T96-zero`、`runs\T96-lockdown`、`runs\T96-timeout`（task-96，最终 jar）；
构建日志 `build11.log`（task-66）、`build96final.log`（task-96）；`run-ZZ-*.log`、`run-T96-*.log`。jar 内条目
`final-jar-list.txt`（task-66 版）；最终 jar 条目以 `jar tf build\libs\UniLogin-1.0.0-1.17.1-Forge.jar` 为准。
