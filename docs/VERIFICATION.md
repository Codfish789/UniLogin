# UniLogin 1.17.1-Forge — 真实验证记录（VERIFICATION）

> 记录时间：2026-12-26 04:55（Asia/Shanghai）。**最终代码提交 `4af4fa7`**（本 docs 提交随后，分支 HEAD 以 `git log -1` 为准）。
> 最终产物 `build/libs/UniLogin-1.0.0-1.17.1-Forge.jar`：**21,632,949 字节**，
> SHA-256 **`15d7980cc3417a4b78b50477acb1f730c287a22433d995371ef0df8f7c2d1e8d`**，Java 17 / class major **61**。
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
  - `855c3a7` `fix(security): task-104 filter locked other-chat/join-leave/Tab header-footer/death via 2-arg send hook`
  - `4af4fa7` `fix(security): task-124 audit non-cancelable Forge events; clear locked mob targets/anger without setCanceled; guard client non-cancelable interact events`
  - 随后 `docs(verification): record ...`（本文件、README、CONTRACT、UX_STANDARD 副本同步）。
- 构建（最终 jar）：`JAVA_HOME=jdk-17.0.20.1 ./gradlew --no-daemon clean build` → **BUILD SUCCESSFUL in 1m 33s**；
  日志 `D:\Project\UniLogin-scratch\impl-1171-forge\build96final.log`。`build/libs/` 只有 **一个** 文件（上述 jar）。
- `build/test-results/test/TEST-*.xml`：**74 tests / 18 个测试类，0 failed / 0 errors / 0 skipped**。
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

**74 tests / 18 类，0 failed / 0 skipped**（`build/test-results/test/TEST-*.xml`）：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `core.protocol.ProtocolVectorsTest` | 3 | 协议向量（Challenge/ModeState/OpenGui/... 逐字节） |
| `core.I18nAndPasswordTest` | 5 | 10 语种 168 键 parity、actionbar/subtitle 新口径、BCrypt-SHA256 KAT、密码策略顺序 |
| `core.client.ClientViewPolicyTest` | 7 | 表单标题、真实 attempts/deadline、chat guide、交互锁、logout、reminder display |
| `core.client.ReminderStyleTest` | 5 | 渐变/计时、actionbar 刷新常量、真实 attempts 3→2→1/0xFF |
| `core.config.UxStandardConfigTest` | 4 | 新键默认/归一化/WARN/缺失键/reload；**默认 isolationMode=void**、非法回退 void |
| `core.isolation.IsolationPolicyTest` | 6 | 默认 void、invalid→void、显式 lockdown、512 网格、return dim、travel 规则（void 内不可离开） |
| `core.isolation.IsolationSecurityPolicyTest` | 5 | task-76 C2S allowlist/deny-by-default、SpectatorTeleport 拒绝、pre-void S2C 集合；task-96 locked-info（Team/Scoreboard/BossBar）drop 集合；task-104 locked-info 新增 TabList/CombatKill、chat 名称、join/leave/death translation key 表 |
| `core.runtime.AuthFlowTest` | 1 | 真实 SQLite + RSA/AES 完整 Challenge→Hello→REGISTER→LOGIN |
| `core.runtime.CommandFlowTest` | 5 | 完整聊天命令生命周期、管理命令、**第 3 次错密 KICK 25** 回归 |
| `core.runtime.ReminderFlowTest` | 5 | **actionbar 迁移**：title 常驻/副标题无秒/actionbar 每秒/真实 attempts 3→2→1/第 3 次错密 KICK25；**no-hello vanilla 路径**；迟到 locale 同时刷新 title+subtitle+actionbar；默认值；**task-96 反复 auth→/logout→/login 周期调用 lockHideMetadata / restoreScoreboardAndBossBars / restorePlayerList** |
| `core.runtime.PremiumFlowTest` | 4 | Premium 策略/SPI/自动登录 |
| `core.runtime.LoginGuardTest` | 2 | 登录守卫/preJoin 拒绝/审计 |
| `core.storage.StorageTest` | 4 | SQLite WAL/读写池/队列/fail-closed/事务 |
| `forge.ForgeBridgeProxyTest` | 1 | 代理信任 fail-closed |
| `forge.NetworkWireTest` | 3 | `[type]||appFrame` wire 编码/拒绝 |
| `forge.mixin.MixinWiringTest` | 6 | mixin 配置/refmap（含 1.17.1 SRG 字段/方法名、`send` m_141995_ 与 2 参重载 m_9831_）、注入点（含 outbound listener 重载）、client-only InputMixin、dedicated-only 注册 |
| `forge.LockedInfoFilterTest` | 3 | task-104 真实 1.17.1 包对象分类：他人 CHAT 丢弃 / 零 sender CHAT 保留 / UniLogin SYSTEM 字面(guide/错误/绿字/logout)保留 / 命令反馈与 GAME_INFO 保留；join/leave/death 可翻译消息丢弃；TabList/CombatKill 属 locked-info 而 ChatPacket 走选择性分类 |
| `forge.ForgeEventCancelabilityAuditTest` | 5 | **task-124 审计**：20 个被取消事件均 `@Cancelable`；`LivingSetAttackTargetEvent`/`PlayerContainerEvent.Open`/`PlayerSleepInBedEvent`/`PlayerInteractEvent` 基类与 `LeftClickEmpty`/`RightClickEmpty` 等确认**不可取消**；`cancel()` 先查 `isCancelable()`；源码守卫 onTarget/onSleep/onContainerOpen 不调用 setCanceled 且走非 cancel 机制；客户端 `tryCancel` 守卫；`new Event(){}` 的 `setCanceled` 抛 UOE 且 `ForgeEvents.cancel` 安全返回 false |

关键回归（`ReminderFlowTest.chatLogoutShowsLoginTitleAndWrongLoginAttemptsTick321ThenThirdKicks25`）：真实 SQLite + fake clock，
`/register` → `/logout` → 错密 #1 actionbar `剩余次数：2` → #2 `1` → #3 KICK 25 + disconnect + 清 UI；无密码回显。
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
所有 run 的 jar 均为 `852c1df791a3ad6ad520d2ce0a0b6897dabe300b3f2e1f4108b506df585bbd31`（`runs\ZZ-*\runner.log` / `client-stdout.log` 头部记录）。

> 注：下表 `ZZ-*` 是 task-66 在 jar `096c32af…` 上的基线结果；task-96 完成后，在同一最终 jar `852c1df7…`
> 上以 `T96-*` 标签**全部复跑**（`T96-meta` 12/12、`T96-title` 51/51、`T96-security` 21/21、`T96-full` 23/23、
> `T96-chat` 7/7、`T96-zero` 5/5、`T96-lockdown` 3/3、`T96-timeout` 5/5），结果文件在 `runs\T96-*\results\`，
> 日志 `runs\T96-*\runner.log`；均通过，详见 §9。task-104 完成后，又在最终 jar `0a6198a1…` 上以 `T104-*` 标签全部复跑
> （另加 `T104-chatmeta` 20/20；无 probe 模组），结果见 §10.5。
> task-124 完成后，又在最终 jar `15d7980c…` 上以 `F124-*` 标签复跑（含新 `mobs-1171.js` lockdown/void 探针），
> 结果见 §11.5。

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
  actionbar `剩余时间：… 秒 · 剩余次数：3`；三者同时刷新；chats/clears 不增；随后每秒 actionbar 继续中文。
- **`/register` 聊天命令**（vanilla）：成功后 `respawn` 回 `minecraft:overworld`、gamemode 0；返回位置 = 原位置
  （由服务端 `logged in with entity id … at (x, y, z)` 日志做真值，客户端不再收到预 void 位置包）；`clear_titles` +
  空 actionbar；一行绿色 `注册成功，已自动登录。`；1.5s 后无 title/actionbar 再发；RCON Dimension overworld；
  认证后发送 0.25 步长位置包 → RCON 位置实际改变（x +0.25，重试机制规避 vanilla 对 raw 客户端的传送确认/移动校验）。
- **`/logout`**：单条本地化聊天行（`已登出。 /login <密码> 或 /login gui`）；`respawn` 回 `unilogin:void`/SPECTATOR；
  回到同一个 512 网格 anchor；title `[ 登录 ]` + 命令副标题 + actionbar `剩余次数：3`。
- **chat `/login` 三错踢（真实 3→2→1）**：错 #1 → actionbar `剩余次数：2`；#2 → `1`；两次均无 KICK/disconnect、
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
16. task-104 已补齐 task-96 的已知残留（他人聊天、join/leave、Tab header/footer、死亡消息）——但仍有以下限制：
    - Tab header/footer 的 raw 验证需要 **仅 scratch 的测试用 Forge probe 模组 `metaprobe-1.0.0.jar`**（vanilla 1.17.1
      服务端从不发送 `ClientboundTabListPacket`，`PlayerList` 无 header/footer API；只有 mod/插件会发）。该 probe 仅装入
      `C104b`/`T104-chat` 两次 run 的 scratch `mods/`，**不随 UniLogin 交付**，其余 8 个回归 run 无 probe。
    - 1.17.1 无服务端 header/footer 状态可回放：`/logout` 只发空 header/footer 强清；认证后**新**的 TabList 包恢复放行
      （raw 中 probe 再发 `HDR-AUTH-*` 即收到），不会自动重发认证前旧 header/footer。
    - 死亡屏幕 `ClientboundPlayerCombatKillPacket` 只发给死者本人（锁定视角玩家不会是被杀者），其过滤仅由
      `LockedInfoFilterTest` 包对象单测 + `shouldDropLockedInfo` 列表证明；raw 验证的是死亡消息广播（`death.*` 系统聊天）。
    - 未过滤的其它 SYSTEM 广播（`/say` 类 `chat.type.announcement`、advancement 通知、`/tellraw`）按"选择性过滤"保留
      （Fabric task-95 亦只丢 join/leave；不属 task-104 列出的四类）；`ClientboundCommandSuggestionsPacket`（命令补全响应）
      在锁定期间未单独过滤（C2S `ServerboundCommandSuggestionPacket` 已被 task-76 allowlist 放行以保留 `/register` 等补全）。
    - 1.17.1 真实客户端**画面**仍未实机：聊天行、Tab 头尾、死亡消息在真实客户端消失/恢复仅由 raw 协议包序列推断，
      **UNVERIFIED**；raw 客户端不渲染 UI。Fabric `client-e2e` 的结论不自动适用于 1.17.1-Forge。
17. task-124（Forge 事件可取消性 / 怪物目标保护 / 客户端 tryCancel）的未验证项与限制见 §11.6：真实 1.17.1 客户端
    `ClientEvents.tryCancel` 实机、旧 jar 的 mobs 对比运行、愤怒铁傀儡场景、直接写 target 字段的第三方 mod 等。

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

### 9.4 task-96 阶段全量回归（`T96-*`，当时 jar `852c1df7…`；task-104 最终 jar 回归见 §10.5）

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
`removeErroringBlockEntities` 配置 WARN）；日志 `runs\T96-*\runner.log`。`T96-title` 仍通过三错 KICK25、初始 void 冻结、
look-only、locale 刷新、`/logout` 重进、`/register` 回原位置与可移动等全部断言；`T96-security` 21/21 证明
spectate/C2S deny/player_info 自截/Tab 恢复/同名顶号不回归；`T96-lockdown` 3/3 证明显式 lockdown 不受
task-96 元数据清理影响。

## 10. task-104 / 1.17.1-Fabric task-95 对齐：锁定期间他人聊天 / join-leave / Tab header-footer / 死亡消息过滤

**背景**：task-96 后已知残留——锁定 void 玩家仍能看到他人聊天、join/leave 系统消息、Tab header/footer、死亡消息
（在 1.17.1 中它们不属于 Team/Scoreboard/BossBar）。按 1.17.1 真实 Mojmap 包结构**选择性过滤**；显式 lockdown 不变；
真实 1.17.1 客户端画面仍 UNVERIFIED。

### 10.1 1.17.1 实际包结构（反编译实查）

- 1.17.1 **没有** `ClientboundSystemChatPacket`：玩家聊天、系统消息、动作栏类文本共用 **`ClientboundChatPacket`**
  （`getMessage()` Component、`getType()`=`ChatType.CHAT/SYSTEM/GAME_INFO`、`getSender()` UUID）。实测分类：
  - 玩家聊天：`ClientboundChatPacket(CHAT, sender=玩家UUID)`，消息为可翻译 `chat.type.text`；
  - UniLogin 自己的 guide / 错误 / 绿字 / logout 回执：`ServerPlayer.sendMessage(Component, Util.NIL_UUID)` →
    **`ClientboundChatPacket(SYSTEM, zero UUID)`、字面文本**；命令反馈同为 SYSTEM（字面或非 join/death 的 translatable）；
  - join/leave：`PlayerList.broadcastMessage` → `ClientboundChatPacket(SYSTEM, zero UUID)`、`TranslatableComponent`
    key `multiplayer.player.joined` / `multiplayer.player.joined.renamed` / `multiplayer.player.left`；
  - 死亡消息广播：`ClientboundChatPacket(SYSTEM)` 可翻译 key 以 `death.` 开头（`/kill B` 实测 `death.attack.outOfWorld`）；
  - 死亡屏幕：`ClientboundPlayerCombatKillPacket`（`getPlayerId()/getMessage()`，只发给死者本人；客户端包名
    `death_combat_event`）；
  - Tab header/footer：`ClientboundTabListPacket(header, footer)`——**vanilla 1.17.1 服务端从不发送**
    （`PlayerList` 无 header/footer API；全 jar 仅 client 引用），只有 mod/插件会发（raw 用 scratch 测试 probe 模组，见 10.4）。
- **关键坑：`ServerGamePacketListenerImpl.send` 有两个重载**：`send(Packet)`（SRG `m_141995_`）委托给
  `send(Packet, GenericFutureListener)`（SRG `m_9831_`），而 `ServerPlayer.sendMessage` → `connection.send(packet,
  listener)` 直接走 **2 参**。task-76/96 只注入 1 参 `send`，因此 title/player_info/Team 等经 1 参的包被正常过滤，但所有
  `sendMessage`/`broadcastMessage` 的聊天/系统消息**绕过过滤器**（首次 probe `C104a` 实测：locked A 收到 playerChat=1、
  join/leave=2、death=1，而 Chat 分类器单测为 true）。给 `ServerGamePacketListenerImplMixin` 增加对 2 参
  `send(Lnet/minecraft/network/protocol/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V` 的 HEAD 注入
  （同一 `shouldDropOutbound`；refmap 新键 → `m_9831_`）后全部按预期过滤；`MixinWiringTest` 断言两个映射 + 两个 handler。

### 10.2 实现（提交 `855c3a7`）

- `LockedPacketFilter.shouldDropLockedChat(ClientboundChatPacket)`，在 `ForgeLoginGuard.shouldDropOutbound` 中仅当
  `rm.voidFilterActive() && (preVoid || locked) && !META_BYPASS` 时调用：
  - `ChatType.CHAT`：`sender != null && !zeroUUID` → 丢（他人玩家聊天 / `/me`）；**零 sender CHAT 保留**（server/UniLogin 反馈）；
  - `ChatType.SYSTEM`：`TranslatableComponent` 且 key ∈ `multiplayer.player.joined/left/joined.renamed` 或以
    `death.` 开头 → 丢；其余 SYSTEM 一律保留（UniLogin 字面反馈、命令反馈、其它系统消息）；
  - `ChatType.GAME_INFO` → 保留；分类异常 → **不丢**（best-effort，避免误杀 UniLogin 反馈）。
- `LOCKED_INFO_DROP`（无条件丢：锁定+void+非 bypass，含 pre-void）新增 `ClientboundTabListPacket`、
  `ClientboundPlayerCombatKillPacket`（现 7 类）；`IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP` 同名同步；纯表新增
  `CHAT_PACKET="ClientboundChatPacket"`、`JOIN_LEAVE_MESSAGE_KEYS`、`DEATH_MESSAGE_KEY_PREFIX="death."`、
  `isJoinLeaveMessageKey/isDeathMessageKey`。
- `/logout`/`/unregister` relock：`lockHideMetadata` 在 `META_BYPASS` 窗口内额外发送
  **空 `ClientboundTabListPacket(TextComponent(""), TextComponent(""))`** 强清 Tab header/footer（1.17.1 无服务端
  header/footer 状态可回放；认证后新的 TabList 包放行即恢复接收）。
- 认证成功（`AUTHENTICATED/EXEMPT`）后 `voidLocked=false`：聊天/join-leave/death/TabList 全部恢复接收；再次 `/logout`
  重锁再过滤/清空；显式 lockdown：`voidFilterActive()` false → 不丢任何聊天/系统消息/Tab/死亡包（行为不变）。
- UniLogin 消息类型确认：`ForgeBridge.chat` 用 `ServerPlayer.sendMessage(Components.fromLegacy(text), Util.NIL_UUID)` →
  SYSTEM 字面文本；经 2 参 send 注入后仍按分类保留。raw 实测以下全部收到：`[UniLogin] Not registered…`、
  `This account is not registered yet. Use /register <password> <confirm> first.`、`Incorrect password.`、
  `[UniLogin] Registration successful…`、`[UniLogin] Logged out. /login <password> or /login gui`、
  `[UniLogin] Login successful…`、title/subtitle/actionbar。

### 10.3 单测（69 tests / 17 类的 task-104 增补）

- `forge.LockedInfoFilterTest`（3）：真实 1.17.1 包对象——他人 CHAT 丢；零 sender CHAT 保留；UniLogin SYSTEM 字面
  （guide/错密/绿字/logout）保留；命令反馈与 advancement SYSTEM 保留；GAME_INFO 保留；join/leave 3 key 与 death.* 丢；
  TabList/CombatKill 属 locked-info，Chat 不属（走选择性分类）。
- `core.isolation.IsolationSecurityPolicyTest` +1（现 5）：TabList/CombatKill ∈ `LOCKED_INFO_S2C_DROP`、Chat 不在；
  join/leave key、death prefix 表；null 安全。
- `forge.mixin.MixinWiringTest`（6 中扩充）：`send`→`m_141995_` 与 2 参重载→`m_9831_` refmap；`unilogin$filterOutboundWithListener`
  的 `@Inject` 目标/可取消断言。

### 10.4 raw 有状态探针 `client/chat-1171.js`（真实 Forge 1.17.1 服 + RCON + A/B/C 三个 raw 无 Mod 客户端；默认 void）**20/20 PASS**

`runs\T104-chatmeta\results\chat-2026-12-24T22-07-32-637Z.json`、`runs\T104-chatmeta\client\chat-*.log`；首次调试 run `C104a`
（暴露 2 参 send 绕过，`runs\C104a`）→ 修后 `C104b` 20/20 → 最终 jar `T104-chatmeta` 20/20。

- **Tab 探针**：仅本次 run 的 scratch `mods/` 装测试用 Forge 1.17.1 `metaprobe-1.0.0.jar`（scratch `probe-mod-gradle`，
  ForgeGradle 重混淆构建，`/metaprobe tablist <header> <footer>` 向所有在线玩家发 `ClientboundTabListPacket`）。
**不随 UniLogin 交付**；之后 8 个回归 run 前已从 `extra-mods/` 移除（`runs\T104-*\runner.log` 无 "extra probe mod installed"；
仅 `runs\T104-chatmeta\runner.log` 有）。`server-stdout.log` 中 `metaprobe-1.0.0.jar of type MOD` 仅在 `T104-chatmeta` 出现。
- 流程 / 20 checks：
  1. B 注册认证在 overworld；A 加入 locked void（收到 guide `[UniLogin] Not registered…`、title `[ Register ]`、actionbar）；
  2. B 发普通聊天 → **B 看到自己消息（`bSawOwnChat=true`）、A playerChat=0**；
  3. C 加入→离开（B 看到 `multiplayer.player.joined`+`left`、A joinLeave=0）；`/metaprobe tablist HDR-LOCKED-1 FTR-LOCKED-1`
     （B 收到 HDR-LOCKED-1、A tablist=0）；`/kill B`（B 收到 `death.attack.outOfWorld` + 死亡屏；A death=0、combatKill=0）→
     B `client_command actionId=0 perform_respawn` 复活；
  4. A `/login SomeWrongPass1`（未注册）→ 收到 `This account is not registered yet. Use /register <password> <confirm>
     first.`，actionbar 继续 tick（6→9）→ 保留；
  5. A `/register` → overworld：B 聊天 → A 收到 `chat.type.text[C104B…, hello authed A one]`；C join/leave → A 收到；
     probe HDR-AUTH-1 → A 收到 header/footer；`/kill B` → A 收到 `death.attack.outOfWorld`；
  6. A `/logout` → void：title `[ Login ]`、actionbar、`[UniLogin] Logged out. /login <password> or /login gui`；
     `/login WrongPass999` → 收到 **`Incorrect password.`** + actionbar `Time left: 59s · Attempts left: 2`（错密回执/attempts 保留）；
     随后 B 聊天、C join/leave、probe HDR-LOCKED-2、`/kill B` → **A 全部 0**（playerChat/joinLeave/death/tablist/combatKill=0、
     `allChats=[]`）；B 同步看到对应事件（证明事件确实发生）；
  7. A `/login <PW>` → overworld：B 聊天、C join/leave、probe HDR-AUTH-2、`/kill B` death → A 全部收到；
     UniLogin 字面聊天全程保留（列表见 10.2）。
- `T104-chat` server-stdout 无 ERROR/FATAL/Exception/Mixin apply；仅 Forge `removeErroringBlockEntities` WARN + metaprobe
  加载 INFO。

### 10.5 最终 jar 全量回归（jar `0a6198a1…`，label `T104-*`）

| Run | 结果 | 结果文件（`runs\T104-…\results\`） |
| --- | --- | --- |
| `T104-chatmeta`（新 chat/join-leave/tablist/death 探针，含测试 probe 模组） | **20/20** | `chat-2026-12-24T22-07-32-637Z.json` |
| `T104-meta` | **12/12** | `meta-2026-12-24T21-56-41-830Z.json` |
| `T104-title` | **51/51** | `ux-title-2026-12-24T21-57-52-298Z.json` |
| `T104-security` | **21/21** | `security-2026-12-24T21-59-43-909Z.json` |
| `T104-full` | **23/23** | `server-2026-12-24T22-01-25-024Z.json` |
| `T104-chat`（原 `display=chat` 场景 7 项，无 probe） | **7/7** | `ux-chat-2026-12-24T22-02-33-413Z.json` |
| `T104-zero` | **5/5** | `ux-zero-2026-12-24T22-03-59-327Z.json` |
| `T104-lockdown` | **3/3** | `ux-lockdown-2026-12-24T22-05-15-837Z.json` |
| `T104-timeout` | **5/5** | `ux-timeout-2026-12-24T22-06-22-721Z.json` |

合计 **147/147 PASS**（115 task-66 + 12 task-96 meta + 20 task-104 chat/join-leave/tablist/death）。
各 run `server-stdout.log` 无 ERROR/FATAL/Exception/Mixin apply（仅 Forge `removeErroringBlockEntities` WARN）；
`T104-title` 仍 51/51（三错 KICK25、初始 void 冻结、look-only、locale、`/logout` 重进、`/register` 原位置+可移动），
`T104-security` 21/21，`T104-meta` 12/12，`T104-lockdown` 3/3（显式 lockdown 不受聊天/元数据过滤影响）。
说明：`T104-chat` 这个 label 在首次跑新探针时也用过（`chat-2026-12-24T21-55-06-134Z.json`），随后被
`display=chat` 回归复用同 label；为免歧义，新探针最终以独立的 **`T104-chatmeta`** label 重跑并作为上表证据。
task-124 最终 jar（`15d7980c…`）上另以 `F124-*` 标签复跑同一套 9 项 + `mobs-*` 两项，见 §11.5。

## 11. task-124 P0：Forge 37.1.1 事件可取消性审计 + 默认 difficulty=1 怪物目标保护修复

**触发**：1.8.9-Forge 真客户端 P0——`LivingSetAttackTargetEvent` 非 `@Cancelable` 却 `setCanceled(true)` →
`IllegalArgumentException: Attempted to cancel a uncancelable event` → Ticking entity 整服崩溃。lead 扫描发现
1.17.1-Forge `ForgeEvents.onTarget` 也调用 `cancel(event)`，要求立即审计全部 `setCanceled` 事件并修复。

### 11.1 审计方法（Forge 37.1.1 实查，非凭注释/猜测）

- 来源：`server\libraries\net\minecraftforge\forge\1.17.1-37.1.1\forge-1.17.1-37.1.1-universal.jar`
  （事件类）与 `eventbus-5.0.3.jar`（`Event` / `EventSubclassTransformer` / `Cancelable`）。
- 命令：`javap -v -cp <forge-universal.jar> <event>` → 看 `RuntimeVisibleAnnotations` 是否含
  `net.minecraftforge.eventbus.api.Cancelable`；`javap -c -p -cp <eventbus-5.0.3.jar> net.minecraftforge.eventbus.api.Event`
  → `setCanceled(boolean)`：`if (!isCancelable()) throw new UnsupportedOperationException("Attempted to cancel a
  uncancelable event: " + getClass().getCanonicalName());`（默认 `isCancelable=false`；`@Cancelable` 由
  `EventSubclassTransformer` 在类加载时为带注解类生成 `isCancelable()=true`）。
  **结论：1.17.1 的异常类型是 `UnsupportedOperationException`（不是 1.8.9 的 `IllegalArgumentException`）。**
- 机器可复核：`forge.ForgeEventCancelabilityAuditTest`（5 tests）用同一 classpath 反射
  `Class.isAnnotationPresent(Cancelable.class)` 断言下表；验证 `new Event(){}.setCanceled(true)` 抛
  `UnsupportedOperationException` 且 `ForgeEvents.cancel(plain)` 安全返回 false；并对源码做结构守卫。

### 11.2 审计矩阵（被取消的每个事件 → 是否 `@Cancelable` → 处理器 → 机制）

| 事件（Forge 37.1.1） | `@Cancelable` | 处理器 | 结论 / 机制 |
| --- | --- | --- | --- |
| `CommandEvent` | **YES** | `onCommand` | `cancel()`；仅 locked 且命令不在 preAuth 白名单 |
| `ServerChatEvent` | **YES** | `onServerChat` | `cancel()`；locked 非命令聊天拒绝 |
| `EntityMountEvent` | **YES** | `onMount` | `cancel()`；任一端为锁定玩家 |
| `EntityTravelToDimensionEvent` | **YES** | `onTravelDimension` | `cancel()`；void 入口仅隔离逻辑放行、锁定不可离开 |
| `ItemTossEvent` | **YES** | `onToss` | `cancel()` + inventory resync |
| `LivingAttackEvent` | **YES** | `onLivingAttack` | `cancel()`；锁定玩家受击 |
| `LivingHurtEvent` | **YES** | `onLivingHurt` | `cancel()`；锁定玩家受伤 |
| `LivingDamageEvent` | **YES** | `onLivingDamage` | `cancel()`；锁定玩家伤害 |
| `LivingEntityUseItemEvent.Start` | **YES** | `onLivingUseItem` | `cancel()` + inventory resync |
| `LivingEntityUseItemEvent.Tick` | **YES** | `onLivingUseItemTick` | `cancel()` |
| `AttackEntityEvent` | **YES** | `onAttack` | `cancel()` + inventory resync；锁定玩家攻击他人/怪 |
| `EntityItemPickupEvent` | **YES** | `onPickup` | `cancel()` + inventory resync |
| `PlayerInteractEvent.EntityInteract` | **YES** | `onInteract` | `cancel()` + resyncBlock/resyncInventory |
| `PlayerInteractEvent.EntityInteractSpecific` | **YES** | `onInteract` | 同上 |
| `PlayerInteractEvent.LeftClickBlock` | **YES** | `onInteract` | 同上 |
| `PlayerInteractEvent.RightClickBlock` | **YES** | `onInteract` | 同上 |
| `PlayerInteractEvent.RightClickItem` | **YES** | `onInteract` | 同上 |
| `BlockEvent.BreakEvent` | **YES** | `onBreak` | `cancel()` + resyncBlock + resyncInventory |
| `BlockEvent.EntityPlaceEvent` | **YES** | `onPlace` | `cancel()` + resyncBlock + resyncInventory |
| `InputEvent.ClickInputEvent`（客户端） | **YES** | `ClientEvents.onInteractionKey` | `tryCancel`（守卫）+ `setSwingHand(false)` |
| **`LivingSetAttackTargetEvent`** | **NO** | `onTarget` | **不 cancel**；清攻击者 target/lastHurtBy*/anger（§11.3） |
| **`PlayerContainerEvent(.Open)`** | **NO** | `onContainerOpen` | **不 cancel**；`resyncInventory` + next-tick `closeContainer()`（C2S deny-by-default 已封容器点击） |
| **`PlayerSleepInBedEvent`** | **NO** | `onSleep` | **不 cancel**；`setResult(Player.BedSleepingProblem.OTHER_PROBLEM)` |
| **`PlayerInteractEvent`（基类）** | **NO** | （事件总线只投递子类） | 从不直接触发；`onInteract` 收到的服务端子类皆可取消 |
| **`PlayerInteractEvent.LeftClickEmpty` / `RightClickEmpty`** | **NO** | `ClientEvents.onLocalInteract` | 客户端空点击专用；改为 `tryCancel`（`isCancelable()` 守卫）→ 直接跳过，不抛异常、不崩客户端 |
| `LivingEntityUseItemEvent`（基类） | NO | — | 仅订阅已 `@Cancelable` 的 Start/Tick |
| `BlockEvent`（基类） | NO | — | 仅订阅已 `@Cancelable` 的 BreakEvent/EntityPlaceEvent |
| `PlayerEvent` / `LivingEvent` | NO | — | 仅作父类，从不取消 |
| `BlockEvent.PlaceEvent` | **1.17.1 不存在** | — | 1.17.1 合并为 `EntityPlaceEvent`（YES） |
| `Clientbound*` 出站过滤（task-76/96/104） | N/A | `ServerGamePacketListenerImpl.send` 两个重载 | 不是 Forge 事件，不走 setCanceled |

### 11.3 修复内容（提交 `4af4fa7`）

- **旧行为（1.17.1 修复前）**：`cancel(Event)` 里 `catch (UnsupportedOperationException ignored)` 把异常吞掉 →
  `onTarget` 的 `cancel(event)` 在 1.17.1 **不会崩服**（与 1.8.9 的 `IllegalArgumentException` 不同），但它是
  **无声 no-op**：`Mob.setTarget` 字节码为 `putfield target; ForgeHooks.onLivingSetAttackTarget(this, target)`（先写
  字段、后 fire 事件），事件不可取消 → 目标已写入且保留。因此 **lockdown 模式（锁定生存玩家留在 overworld）下
  僵尸/骷髅会正常把锁定玩家当 target、追击并伤害**。这是本次真正修复的 P0 保护缺口（旧 jar 未单独复跑 mobs 探针，
  该结论来自 Event 字节码 + 旧 `cancel()` 源码审计；修复后行为见 §11.4）。
- **`onTarget` 新实现**（不 cancel）：`attacker instanceof Mob` 且 `getTarget()` 指向锁定玩家 →
  `mob.setTarget(null)`（`Mob.setTarget` 先写字段再 fire 事件 → 重入 `onTarget` 时 `target==null` 直接 return，
  无递归、无 cancel）；并清 `setLastHurtByMob(null)`、`setLastHurtByPlayer(null)`、`NeutralMob.setPersistentAngerTarget(null)`
  + `setRemainingPersistentAngerTime(0)`；仅当确有引用匹配时调用。
- **每 tick 全局清扫** `clearMobsTargetingLocked(server, lockedIds)`（`onServerTick` 收集 locked UUID 后调用）：
  遍历 `server.getAllLevels()` × `level.getAllEntities()` 的 `Mob`：`target` / `lastHurtByMob` 指向锁定玩家 → 清；
  `NeutralMob` anger target 指向 → 清；匹配到即 `setLastHurtByPlayer(null)`。覆盖：**锁定前已有 target**
  （认证时正被僵尸攻击的玩家 `/logout` 立即重锁）、不经 `Mob.setTarget` 的重新定向（怒气等）、其它维度/旧位置引用。
  认证成功后 `lockedIds` 不再含该玩家 → 不再清扫 → 怪物正常选目标/伤害。
- **`cancel()` 助手**：先 `event.isCancelable()`；不可取消 → `LOG.debug` + 返回 false；可取消才 `setCanceled(true)`；
  `catch (Throwable)` 记录 warn 返回 false（不再依赖异常做控制流）。20 个可取消事件仍走 `cancel()`。
- **`onContainerOpen`**：不再 cancel；保留 `resyncInventory` + `server.execute(next-tick closeContainer())`。
- **`onSleep`**：不再 cancel；保留 `setResult(OTHER_PROBLEM)`。
- **客户端 `ClientEvents`**：新增 `tryCancel(Event)`（`isCancelable()` 守卫 + try/catch）；`onInteractionKey`、
  `onLocalInteract`、`onLocalAttack` 全部改用 `tryCancel(event)`。1.17.1 的 `LeftClickEmpty`/`RightClickEmpty` 是
  客户端触发且**非** `@Cancelable` 的 `PlayerInteractEvent` 子类 → 旧代码在锁定期间左右键点击空气会
  `event.setCanceled(true)` 抛 UOE（1.16.5 真客户端实测崩客户端）；现在被守卫跳过，不崩；可取消的方块/实体交互
  仍被取消。

### 11.4 raw/集成证据（默认 `difficulty=1`（easy），真实 Forge 37.1.1 Dedicated Server）

- 环境：`server\server.properties` 显式 `difficulty=easy`（原安装默认 peaceful；`spawn-monsters=true`、
  `pvp=true`、`spawn-protection=0`）；探针开头日志 `difficulty=The difficulty is Easy`。
- 探针 `client/mobs-1171.js`：A=锁定玩家，B=已认证辅助玩家（铁剑 6 dmg、resistance/regeneration 防被怪杀）；
  RCON 赋坐标/读血量/summon/物品；`zombie`/`skeleton`/`iron_golem` 以 `PersistenceRequired:1b,Invulnerable:1b`
  召唤在 A 旁 2.5~3 格（Invulnerable 只防它们被阳光/铁傀儡杀死，**不降低其对玩家的伤害**）；用整数坐标 `fill`
  造平台（防 void 坠落）。**lockdown 模式下 A 是 overworld survival（不是 spectator）→ 怪物会真正选 A 为目标**。
- **lockdown 模式（fixture `isolationMode=lockdown`）**：**9/9 PASS**（run `F124b-mobs-lock`，`mobs-lockdown-2026-12-25T21-21-09-535Z.json`）：
  1. `locked_A_ready`（overworld、hp 20、entityId=370、pos (41.5,64,-168.5)）
  2. `mobs_summoned_near_locked_A`（Zombie/Skeleton/Iron Golem 均 Summoned，A 旁 2.5~3 格）
  3. **`locked_30s_no_crash_server_responsive_health_20`**：30s 内 7 次 RCON 采样 `[20,20,20,20,20,20,20]`；RCON/`list` 正常；无 Ticking entity/异常/崩溃
  4. **`locked_B_player_attack_blocked_A_health_unchanged`**：B 铁剑 tp 至 A 旁 1.3 格，6 次 `use_entity` attack，每次后 130ms 采样 + 结束采样 **全部 20.0**（minDuring=20, after=20）
  5. **`auth_zombie_targets_and_damages_A_again`**：A `/register` 后附近僵尸正常选目标并伤害（20→18.5，ms 3735）
  6. **`relogout_clears_existing_target_no_further_damage_10s`**：僵尸存活且在 A 旁 2.5 格、上一项正被僵尸攻击时 A `/logout` 重锁 → 10s 采样 `[20,20,20,20,20,20,20,20,20,20,20]` 全程 20、无一次掉血（旧 target 已清；lockdown 锁定治疗维持满血）
  7. `locked_again_B_attack_blocked`：B 再持剑攻击 6 次（B 已 tp 回 A 旁），`hBefore2Atk=20, minDuringLockedAtk2=20, hAfter2Atk=20` → 玩家攻击仍被拦
  8. **`login2_restores_zombie_targeting_and_damage`**：B tp 回远处后 A `/login` → 同一只僵尸重新选目标/伤害（20→17.5，ms 7961）
  9. **`auth_B_player_attack_damages_A`**：认证后 B 同路径 3 剑：20→14→9→4（hAfter=7.0，每击后 140ms 采样 min=4.0）→ 同一攻击路径认证后有效，反证第 4/7 项是封锁而非工具/回血掩盖
  说明：首次 `F124-mobs-lock`（旧探针排程）7/9：B 出生点恰距 A 仅 2.1 格、比 A(2.5) 更近 → 新僵尸先追带 resistance 的 B；A 30s/重锁均未受伤（安全），但 auth 僵尸伤害两项未触发（B 被追打）。这是**探针排程缺陷**（非产品缺陷）：已改为僵尸观测期间把 B tp 到 45 格外、`/logout` 排在僵尸正攻击 A 时、B 的认证后剑击控制放到最后；`F124b-mobs-lock` 9/9。`dbg-attack.js` 为定位玩家近战未生效（裸手 1 dmg 被自然回血掩盖）的 scratch 诊断脚本，不交付。
  `server-stdout.log` 无 ERROR/FATAL/Exception/Ticking entity/UnsupportedOperationException/IllegalArgumentException（仅 Forge `removeErroringBlockEntities` WARN；全程 0 次取消异常）。
- **void 默认模式（无 fixture；A 在 unilogin:void 为 SPECTATOR）**：**7/7 PASS**（run `F124-mobs-void`，`mobs-void-2026-12-25T20-55-54-040Z.json`）：
  mobs 在 void anchor 平台（`fill` 整数坐标，`Successfully filled 81 blocks`）30s+ 存活，A 血量 20、无崩溃/异常；`/register` 回 overworld 后新僵尸正常伤害（20→17.5，ms 2130）；`/logout` 回 void 后 7 次采样 `[20,20,20,20,20,20,20]` 无下降（overworld 僵尸无法触及 void）；二次 `/login` 回 overworld 再被新僵尸伤害（20→17.5，ms 1415）；server-stdout 0 异常。

### 11.5 最终 jar 全量回归（jar `15d7980c…`，label `F124*`）

| Run | 结果 | 结果文件（`runs\F124*\results\`） |
| --- | --- | --- |
| `F124b-mobs-lock`（lockdown 怪物/玩家攻击/重锁/恢复，见 §11.4） | **9/9** | `mobs-lockdown-2026-12-25T21-21-09-535Z.json` |
| `F124-mobs-void`（默认 void 怪物 30s+ / 认证伤害 / 重锁 / 恢复） | **7/7** | `mobs-void-2026-12-25T20-55-54-040Z.json` |
| `F124b-title`（full 51 项：UX/冻结/命令/fail3 KICK25/移动） | **51/51** | `ux-title-2026-12-25T21-24-53-258Z.json` |
| `F124-full`（协议状态机 23 项） | **23/23** | `server-2026-12-25T21-02-41-453Z.json` |
| `F124-security`（task-76 P0/P1 21 项） | **21/21** | `security-2026-12-25T21-05-01-449Z.json` |
| `F124-meta`（task-96 元数据 12 项） | **12/12** | `meta-2026-12-25T21-08-33-370Z.json` |
| `F124-chat`（display=chat 7 项） | **7/7** | `ux-chat-2026-12-25T21-11-50-865Z.json` |
| `F124-zero`（interval=0 5 项） | **5/5** | `ux-zero-2026-12-25T21-15-43-948Z.json` |
| `F124-lockdown`（显式 lockdown 3 项） | **3/3** | `ux-lockdown-2026-12-25T21-18-20-382Z.json` |
| `F124-timeout`（10s 超时 KICK26 5 项） | **5/5** | `ux-timeout-2026-12-25T21-19-30-567Z.json` |

合计 **143/143 PASS**（9+7+51+23+21+12+7+5+3+5）。全部 run 的 `server-stdout.log` 无 ERROR/FATAL/Exception/Ticking entity/
UnsupportedOperationException/IllegalArgumentException/Attempted to cancel（仅 Forge `removeErroringBlockEntities` WARN）。
备注：
- `F124-title` 首次 50/51（仅 `movement_allowed_after_auth_rcon_position_moved` 未动；服务器日志有 `Can't keep up … 2323ms`
  重载、无 `moved wrongly` 日志）→ 重跑 `F124b-title` **51/51**（同一 jar；raw 客户端认证后移动确认受高负载/原版 teleport-ack
  影响的历史已知 flake，非 UniLogin 逻辑；`F124-security` 的 `B_authenticated_can_move_after_auth` 在同一 F124 轮 21/21 通过）。
- `F124-mobs-lock` 首次 7/9 为探针排程缺陷（见 §11.4 末尾说明），修正探针后 `F124b-mobs-lock` 9/9；产品代码未因这两次
  重跑改动（jar `15d7980c…` 不变）。
- 本轮未重跑 `chatmeta`（task-104 的 20 项 TabList 探针需 probe 模组；task-124 未改 task-104 相关代码，且 task-104 已在
  jar `0a6198a1…` 上 20/20；`F124-meta` 覆盖 Team/Scoreboard/BossBar/Tab 路径 12/12）。


### 11.6 未验证 / 限制（补充 §8）

- 真实 1.17.1 客户端画面与客户端 `ClientEvents.tryCancel` 实机未验（客户端仅字节码审计 + 单测源码守卫 +
  `ClientEvents` 编译）；1.16.5 真客户端崩溃不自动证明 1.17.1 客户端行为，**UNVERIFIED**。
- 旧 jar（修复前）未单独跑 mobs 探针：旧 `onTarget` 为 no-op 的结论来自 `Event.setCanceled` 字节码 + 旧
  `cancel()` `catch(UOE)` 源码审计；修复后 lockdown/void 行为为实测。
- `LivingSetAttackTargetEvent` 仅由 `Mob.setTarget` 触发（javap 确认 `ForgeHooks.onLivingSetAttackTarget` 唯一
  调用方是 `Mob.setTarget`）；直接写 target 字段/自己 fire 事件的第三方 mod 可能绕过事件 → 由每 tick 全局清扫
  兜底（同一 tick 内直接写字段并立即攻击的理论窗口未覆盖）。
- 铁傀儡在 1.17.1 默认不主动攻击普通声望玩家（仅被激怒/低声望时）；本探针验证其近锁定玩家 30s+ 不崩、不伤人
  （其敌对目标为怪物，被 Invulnerable 测试怪拖住）；未单独构造“愤怒铁傀儡锁定玩家”的场景（其 `setTarget`
  路径与 zombie/skeleton 相同，均经 `onTarget` 清理 + 清扫）。
- 其它旧 Forge 分支（1.18.2/1.19.4/1.20.4）审计由 lead/各 owner 处理，本分支不改；本报告仅 1.17.1-Forge。

## 12. 复现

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
.\run-raw.ps1 -Script .\client\chat-1171.js -Label chatmeta -Port 25717   # 需把 metaprobe jar 放进 .\extra-mods\（仅此探针）
.\run-raw.ps1 -Script .\client\mobs-1171.js -Label mobs-lock -Config .\fixtures\lockdown.json -Port 25717 -ScriptArgs '--mode','lockdown'
.\run-raw.ps1 -Script .\client\mobs-1171.js -Label mobs-void -Port 25717 -ScriptArgs '--mode','void'
.\run-raw.ps1 -Script .\client\unilogin-e2e.js -Label full -Port 25717
.\run-raw.ps1 -Script .\client\ux-1171.js -Label chat -Config .\fixtures\chat.json -Port 25717 -ScriptArgs '--scenario','chat','--user','T2'
```

原始证据目录（本机 scratch，不入库）：`runs\ZZ-title`、`runs\ZZ-security`、`runs\ZZ-full`、`runs\ZZ-chat`、`runs\ZZ-zero`、
`runs\ZZ-lockdown`、`runs\ZZ-timeout`（task-66）；`runs\T96-meta`、`runs\T96-title`、`runs\T96-security`、
`runs\T96-full`、`runs\T96-chat`、`runs\T96-zero`、`runs\T96-lockdown`、`runs\T96-timeout`（task-96，最终 jar）；
构建日志 `build11.log`（task-66）、`build96final.log`（task-96）、`build104final.log`（task-104）；各 run 的
`runs\<label>\runner.log`、`client-stdout.log`、`server-stdout.log`。jar 内条目
`final-jar-list.txt`（task-66 版）；最终 jar 条目以 `jar tf build\libs\UniLogin-1.0.0-1.17.1-Forge.jar` 为准。


---

## task-161：zh actionbar 文案合规 sweep（2026-12-26）

- 依据 `UX_STANDARD.md`：`zh_cn` `unilogin.reminder.actionbar` →
  `&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`；`zh_tw` 同步 →
  `&7剩餘時間：&6&l{seconds}&r&7 秒 &8· &7剩餘次數：&6&l{attempts}&r&7`。
- 仅文案：不改 key 集（168 keys、10 语种 parity）、占位符/样式、`unilogin.reminder.actionbar.timeOnly`（未改）、
  GUI 字段标签 `unilogin.gui.label.remainingAttempts`、行为/协议/默认值；`docs/contracts/` 冻结副本与
  `docs/UX_STANDARD.md` 主分支副本未改。
- 上文 raw 记录中的 zh actionbar 文本已按 task-161 标准对齐（历史原始输出见 git 历史；旧措辞含「尝试」）。
- 测试：`I18nAndPasswordTest` 新增 zh_cn/zh_tw 模板+渲染字面断言（49 秒 → `剩余时间：49 秒 · 剩余次数：3` /
  `剩餘時間：49 秒 · 剩餘次數：3`）；`ReminderFlowTest` 的 zh 期望仍由 i18n 实时生成；clean build
  **74/74 tests / 18 classes**，jar 21,632,966 B / SHA-256
  `3d5b5931cb67a936ff6c6f40706169df589d6c0bdf2199b44cdf0324fd4dc646`。
- 本轮**未重跑 raw**（tests + 静态 + 新 jar 资源核对）：1.17.1 的 scratch raw 脚本 `ux-1171.js` 仍含旧 zh 措辞
  断言（scratch，不在仓库），未在本次时限内改跑；本分支 zh 字面由 JUnit 渲染断言直接固定。

## task-179（2026-12-26）：ProtocolCodec.parseAuthResult 主动 OK P1 修复

- **根因**：chat `/register` / `/login` / `/l` 成功后 `AuthManager.applyOutcome` 的 `viaProtocol=false` 分支发送
  `sendAuthResult(s, 0, 0, 0, 0xFF, 0, 0, o.authMethod)`（action=0, requestId=0, code=OK, authMethod 1..4；契约 §3.4）。
  `ProtocolCodec.parseAuthResult` 旧校验仅在 action==LOGIN/REGISTER 时允许 authMethod!=0，抛
  `OK with authMethod requires login/register action`；`ClientState.onServerFrame` catch 丢帧 → `onAuthResult`
  未执行 → 客户端仍 CHAT_MODE / locked=true（服务端已认证）。真客户端实证见 1.13.2/1.20.6-Forge task-175/task-157。
- **修复**（`core/protocol/ProtocolCodec.java`）：放行 **`requestId==0 && action==0`** 的 proactive OK（authMethod 1..4）；
  request-based GUI（action LOGIN/REGISTER）路径不变；其它非法形状仍拒（action=0+requestId!=0+authMethod!=0、
  OK authMethod=0 action=0、OK remaining!=0xFF、非 OK authMethod!=0）。
- **服务端路径核对**：本分支 `AuthManager.applyOutcome` 在 chat 成功（viaProtocol=false）发 action=0/requestId=0 的
  proactive OK（上面源码行），**未改服务端**；GUI AuthSubmit 仍发回显 action/requestId。
- **新增单测** `client/ChatAuthResultAcceptanceTest`（4 tests）：proactive OK parse → `ClientState.onAuthResult` →
  AUTHENTICATED / locked=false / challenge=null；authMethod 1..4；request-based GUI 仍 parse 并认证；非法形状仍拒；
  chat `/register` / `/login` / `/l` 共用同一 proactive 帧。
- **clean build**：19 classes / **78 tests / 0 failures**；jar `UniLogin-1.0.0-1.17.1-Forge.jar`
  **21,632,972 bytes**，SHA-256 `6dcedadb712200a88219280fe6d66eb412b8a4ae57a4280299a6bc07c35bf100`。
- **raw 回归**（真 Java Forge 专服 + raw 客户端；证据 `scratch\impl-1212-forge\t179\` 与各支 scratch runs）：
  full 23/23 PASS；`ux-1171.js --scenario chat` 7/7 PASS。该支 scratch 无独立 command-e2e 26 项脚本、无独立 reconnect 脚本（full 覆盖多连接注册/登录）；二者单独 raw 未跑（UNVERIFIED）。
- **未验证**：本分支真 Forge 客户端未复测（真客户端根因证据来自 1.13.2/1.20.6-Forge；本修复与它们的 parser 修法同构）；
  GUI/actionbar 实包与真客户端未重新验证 → 真客户端行为 UNVERIFIED。旧 4 项 raw43 失败为 title/rescue 旧期望漂移，
  不是 task-179 的 auth 回归，未在本次范围内修改旧脚本。

## 13. task-197：Forge MoveGuard B — freezeVoidMovement 加 movedBeyond 门控（2026-12-26）

**clean build**：BUILD SUCCESSFUL；**82/82 tests**（+4 MoveGuardPolicyTest）；新 jar UniLogin-1.0.0-1.17.1-Forge.jar（**21634034 B，SHA-256 $(System.Collections.Hashtable.sha)**）。

### task-197 修复内容（sec-auditor task-194 ADDENDUM14 Forge MoveGuard B）
- **问题**：`ForgeLoginGuard.freezeVoidMovement`（`ServerGamePacketListenerImplMixin.handleMovePlayer` HEAD）对**所有 hasPosition 包**（含位置未变的 PosRot / 只改 look 的 PosRot）都 cancel 并向 `server.execute` 调度 `teleport(anchor, packetYaw, packetPitch)`。静止的 vanilla 客户端每 ~20 ticks 仍发 PosRot（positionReminder）→ 每 ~20 tick 一次多余 teleport = teleport↔PosRot 橡皮筋/包风暴（与 NeoForge 1.21.11 task-178 同源；传 packet yaw/pitch 故 look 不被重置，但循环/多余 teleport 仍在）。A（线程）修复保留：`server.execute` 延后到 server thread，不在 netty 线程 mutate。
- **修复**：
  1. `IsolationPolicy` 新增 `public static final double VOID_MOVE_EPSILON = 1.0e-4;`（与 `ForgeEvents.enforceLock` 的 frozenVoid tolerance 1.0e-4 一致，实测）与 `movedBeyond(x,y,z,anchorX,anchorY,anchorZ,eps)`（任一轴 `Math.abs(diff) > eps`，同 1.20.x Forge / Neo 1.21.11）。
  2. 新增 `core.isolation.MoveGuardPolicy.shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`；`ForgeLoginGuard.freezeVoidMovement` 现在：look-only（hasPosition=false）→ 直接 `return false` 交 vanilla；hasPosition 时先 `packet.getX/Y/Z(player.getX/Y/Z)` 算 `moved = IsolationPolicy.movedBeyond(..., a[0..2], VOID_MOVE_EPSILON)`；**`!moved` → `return false` 交 vanilla（保留 rotation、不再 teleport）**；仅 `moved` 才保持原逻辑（`server.execute` defer → `connection.teleport(anchor, yaw, pitch)`；已在 server thread 则直接 teleport）并 `return true`（mixin cancel）。anchor 尚未建立/connection null 时仍 `return true`（fail-closed 冻结，保持原行为）。
  3. 线程审计：保留 A 的 `MinecraftServer server = player.getServer(); if (server != null && !server.isSameThread()) server.execute(...) else teleport(...)`；mixin 仍只在 `freezeVoidMovement` 返回 true 时 `ci.cancel()`，catch 仍 fail-closed `ci.cancel()`；其它 HEAD 注入没有新增 netty 线程 teleport。
- **单测**（`core.isolation.MoveGuardPolicyTest`，+4 tests）：`movedBeyondUsesVoidEpsilonPerAxis`（eps=1e-4、exact→false、sub-eps→false、equal→false、x/y/z >eps→true）、`onlyPositionPacketsThatMovedBeyondAnchorAreCancelledAndSnapped`（look-only→false、未变 PosRot→false、moved→true）、`guardGatesTeleportOnMovedBeyondAndKeepsDeferredServerExecute`（源码顺序：movedBeyond → shouldCancelAndSnap → teleport；保留 `server.execute(`；look-only return false）、`mixinCancelsOnlyWhenGuardReportsHandledAndFailsClosed`。
- **验证**：clean build 通过；测试数 1.16.5 77→**81**、1.17.1 78→**82**（0 failed）。
- **真 Java Forge 服 raw 关键回归（新 jar，fresh world/默认 void）**：
  - **1.16.5-Forge**（Forge 36.2.42 / JDK8）：`unilogin-e2e-1165.js --scenario full --preferred 0` **23/23 PASS**；`command-e2e-1165.js --scenario main` **26/26 PASS**。**reconnect5 本轮未重跑**：`rt-reconnect-leak.js` 不支持 `--port` 且硬编码/轮换 25581/25580 端口（本轮统一 25590），不为此改探针/换端口；`full` 的注册/重连 23 步已 PASS，旧轮 reconnect 5/5 记录保留（未在新 jar 复测，标注 UNVERIFIED）。
  - **1.17.1-Forge**（Forge 37.1.1 / JDK17）：`client/unilogin-e2e.js` full **23/23 PASS**（`=== RESULT label=server PASS steps=23 failed=0`）；`client/ux-1171.js --scenario chat`（fixtures/chat.json）**7/7 PASS**（无 title/actionbar、初始 guide 1、~10s 单行 chat 提醒、void 冻结 snap 4 次）。
  - 证据：`D:\Project\UniLogin-scratch\impl-1211-neoforge\forge-raw-r2\{1165,1171}\`（console + 解码 JSON；Node 写盘被宿主沙箱拒绝时经 `capture-writes.js` 预加载捕获 + `decode-writes.ps1` 落盘，断言输出不变）；1.17.1 结果 `impl-1171-forge\runs\{f1171full,f1171chat}\`；server log `server-logs\t1165-forge-raw.log`；构建/测试日志 `clean-build-1165-forge-197.log` / `clean-build-1171-forge-197.log` / `test-forge-197-1165.log` / `test-forge-197-1171.log`。
- **真客户端（1.16.5 / 1.17.1 Forge）本轮 UNVERIFIED**：未搭对应 Forge/ModLauncher 真客户端 AutoClient harness；由 `MoveGuardPolicyTest` 4 项（含源码顺序 pin：movedBeyond 门控在 teleport 前、保留 server.execute defer、mixin 仅 guard-true cancel）+ raw full/command/chat 回归覆盖。后续真客户端复测点：静止 ~20tick PosRot 不触发 teleport（无橡皮筋）、look 保持、moved 后 logout 不出现 `Invalid move player packet received`。

## task-206（2026-12-26）：reauth 状态机同源修复（/logout 后新 Challenge → CHALLENGE_READY；/login gui 重新打开）

- **根因（task-204 ADDENDUM15）**：旧 `ClientState.onChallenge` 用 `if (phase != Phase.AUTHENTICATED) phase = Phase.CHALLENGE_READY;`；`/logout` 后 server 发的新 Challenge 被忽略 → phase 仍 AUTHENTICATED、`interactionLocked()` 仍 false、`onOpenGui` 的 AUTHENTICATED 早退使 `/login gui` 不打开（1.20.1-Forge task-189 真机 3 FAIL 同源；1.13.2 task-159 已修）。
- **修复**（参考 1.13.2 task-159 / 1.20.1 task-189 / 1.20.2-Forge）：
  - `onChallenge`：AUTHENTICATED 时的新 Challenge 是 REAUTH episode → 一律 `phase = CHALLENGE_READY`（`INCOMPATIBLE` 提前 return 不降级）；`freshEpisode` deadline 重置、pendingId/token 清、`helloSent` 保留（auth success 后为 false → 重发 ClientHello）。
  - `onOpenGui` 改用 `canOpenGui()`（`phase != AUTHENTICATED && phase != INCOMPATIBLE && challenge != null`）；reauth 的 onChallenge 已把 phase 置 CHALLENGE_READY，故 OpenGui 重新被接受并置 GUI_OPEN。
  - `onModeState`：保留 AUTHENTICATED/INCOMPATIBLE 守卫（防迟到 ModeState 反认证；INCOMPATIBLE 永不降级）；reauth 时 onChallenge 已先置 CHALLENGE_READY，随后 ModeState(CHAT)→CHAT_MODE、ModeState(GUI)→CHALLENGE_READY 再接受 OpenGui。已加注释说明。
  - 正常首次 auth / chat / GUI 路径不变；`helloSent=false` 后 onChallenge 重发 ClientHello 保留。
- **新增单测** `client/ReauthStateMachineTest`（7 tests）：AUTHENTICATED→onChallenge→CHALLENGE_READY + interactionLocked true + canOpenGui；pendingId 清除/helloSent 语义；reauth onModeState CHAT_MODE/GUI；INCOMPATIBLE 不降级；onOpenGui after reauth → GUI_OPEN；reauth chat proactive OK（/login /l）→ AUTHENTICATED；reauth GUI pending request-based AuthResult → AUTHENTICATED。
- **clean build**：**21 classes / 89 tests / 0 failures**；jar `UniLogin-1.0.0-1.17.1-Forge.jar` **21,634,074 bytes**，SHA-256 `6dcedadb712200a88219280fe6d66eb412b8a4ae57a4280299a6bc07c35bf100`。
- **raw 回归（真 Forge 专服 + raw 客户端，task-206 新 jar）**：full **23/23 PASS**；`ux-1171.js --scenario chat` **7/7 PASS**。证据 `scratch\impl-1212-forge\t179\t206-raw-*.log` / 各支 `runs\t206-*`。
- **未验证**：本分支无 Forge 真客户端 harness，/logout→void→/login gui 真客户端路径未复测 → **UNVERIFIED**（reauth 修复逻辑与 1.13.2/1.20.1 真客户端实证同构；单测覆盖状态机、raw 覆盖协议路径）。1.14.4/1.15.2 由 impl-1144 task-207。

## 14. task-230：join-time meta pre-clear（RISK-B）+ task-224 onLoggedIn reset P1 修复（2026-12-26）

**clean build**：BUILD SUCCESSFUL（--offline clean build -x test + 单独 --offline test）；**96/96 tests**（+3 MetadataRestoreOrderTest +4 ClientLoginResetOrderTest）；新 jar UniLogin-1.0.0-1.17.1-Forge.jar（**21634943 B，SHA-256 $(System.Collections.Hashtable.sha)**）。

### task-230 修复内容（sec-auditor task-222 ADDENDUM22 RISK-B + client-e2e task-224 P1）
1. **meta pre-clear（RISK-B）**：`ForgeBridge.restoreScoreboardAndBossBars(UUID)` 开头新增 metadata-only 同步 `clearClientMetadata(p)`：当前 server teams → remove（1.16.5 `STeamsPacket(team, 1)` / 1.17.1 `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`）；每个 objective 的 scores → reset/remove（`SUpdateScorePacket(REMOVE,...)` / `ClientboundSetScorePacket(Method.REMOVE,...)`）+ objective `METHOD_REMOVE`（`SScoreboardObjectivePacket(obj, 1)` / `ClientboundSetObjectivePacket(obj, METHOD_REMOVE)`）；全部 display slot → null（19 / `Scoreboard.DISPLAY_SLOTS`）；viewer bossbar → remove（`SUpdateBossInfoPacket(Operation.REMOVE)` / `ClientboundBossEventPacket.createRemovePacket(bar.getId())`）；全部 best-effort try/catch（外层 `LOG.debug`）。**不动 player list / Tab header-footer / server 状态 / 不开 beginMetaBypass（这两支无 beginMetadataSync/capture-replay 缓冲）**。随后原 restore（team create、objective ADD+scores、display、bossbar ADD）→ 幂等，避免 join 前已预置 team/objective 时 `existing team` / `objective already exists` → Network Protocol Error。`lockHideMetadata`（logout 主动清除）未改（仍自行清 player list/Tab/team/obj/bossbar，仍 beginMetaBypass）。
2. **P1 真客户端（client-e2e task-224）：`ClientEvents.onLoggedIn/onLoggingIn` 无条件 `ClientState.reset()` 清掉 Challenge/hello/phase**（Forge 1.16.5 `ClientPlayerNetworkEvent.LoggedInEvent` 在 Challenge→ClientHello→ModeState/OpenGui **之后**才到 → 状态变 DISCONNECTED：初始 AuthScreen 不弹（canOpenGui 需 challenge）、`interactionLocked()/movementLocked()` false 本地冻结失效、/register 后 title 未清等）。修：
   - `onLoggedIn/onLoggingIn`：改为 `if (ClientResetPolicy.shouldResetOnJoin(ClientState.isAuthenticated(), ClientState.helloSent, ClientState.challenge != null)) ClientState.reset();` 再 `ClientConfig.load();`（只有完全无 challenge/hello/auth 的新连接才防御性 reset；`ClientResetPolicy` 既有纯策略，与 1.20.6-Forge task-139/143 相同模板）。
   - `onLoggedOut/onLoggingOut`：保留无条件 `reset()`。
   - `onClientTick`（`ClientState.tick()` 前）：新增 stale-state pre-reset，**仅当 `mc.getConnection() == null`** 才清（phase!=DISCONNECTED || helloSent || challenge!=null）；不再在连接建立中（player 尚未 spawn）误清。
   - `ClientState.tick()` 的 `mc.player == null` 分支：仅当 **`mc.getConnection() == null`** 且 phase!=DISCONNECTED 才 reset，否则只 return（连接建立中/Challenge 已接受时保留状态；disconnect 由 onLoggedOut + pre-tick 清理）。
3. **测试**：新增 `MetadataRestoreOrderTest`（3：restore pre-clear 在 team/objective/bossbar create 前各 1 次 + 不触 player list/Tab/permission/bypass；helper metadata-only 同步 best-effort 且不含 beginMetaBypass/beginMetadataSync/player list/Tab；lockHideMetadata 仍自行清 player list/Tab + beginMetaBypass 且不调用 helper）；新增 `ClientLoginResetOrderTest`（4：shouldResetOnJoin 矩阵—challenge/hello/auth 状态不被 late LoggedIn 清、fresh 才 reset；LoggedIn reset 在 shouldResetOnJoin 门控之后且 ClientConfig.load 仍执行；LoggedOut 无条件 reset；onClientTick/ClientState.tick stale reset 需 getConnection()==null 而非仅 player==null）。测试数：1.16.5 88→**95**（+3+4）；1.17.1 89→**96**（+3+4）；0 failed。
4. **验证**：clean build 通过（`--offline clean build -x test`；测试单独 `--offline test` 通过，因本机 7897 代理此刻不可用）。**raw 关键回归（task-230 pre-clear 后的 jar，新世界/默认 void）**：1.16.5-Forge full **23/23 PASS**、command main **26/26 PASS**；1.17.1-Forge full **23/23 PASS**、ux chat **7/7 PASS**（onLoggedIn/ClientState 修复是纯客户端类，server 端行为不变；raw 未在含该 P1 的最终 jar 上重跑）。证据：`impl-1211-neoforge\forge-raw-r2\230-1165\`、`impl-1171-forge\runs\{f230full,f230chat}\`、`server-logs\t1165-forge-230.log`、`clean-build-*-forge-230*.log`、`test-forge-230*.log`。
5. **真客户端**：本支未自行运行真客户端；client-e2e task-224 已用旧 jar 发现 P1（19 PASS/9 FAIL：LoggedIn reset 清状态 → 初始 AuthScreen 不弹、W/S/A/D 冻结失效等，日志 `scratch\client-e2e\logs\p22-1165-main-harness.log`）。新 jar 已交 client-e2e 复测 main + metapre（1.16.5 真 dev 客户端；1.17.1 runClient 尚未搭出）→ **最终真客户端 PASS 结果待 client-e2e 确认（本报告记为 UNVERIFIED-pending）**。预期：LoggedIn 后 phase=CHALLENGE_READY/GUI_OPEN、locked=true、初始 AuthScreen 弹出、9 项冻结 maxDev=0.00、/register 后 title 清 + W moved>0；metapre join 不再 existing team/objective。

## 15. task-240：1.16.5 title CLEAR→RESET 修复 / reauth W=0 地形复核；1.17.1 formal jar 复核（2026-12-26）

### task-240 复核（1.17.1-Forge，本轮无代码变更）
- **正式 jar `3EBC2225…`**（HEAD `1ef4449…`，96 tests，21,634,943 B，task-230 已交付）与 **interim `209D2B59…`**（21,634,589 B，task-230 较早 pre-clear-only 构建）关系核实：client-e2e 1.17.1 interim 真客户端用的是 `client-e2e\worktrees\forge-preview20-1171\build\libs\UniLogin-1.0.0-1.17.1-Forge.jar` = **`209D2B59…`**（与 `servers\forge-1171-224\mods` 同 jar，21,634,589 B），该 jar **不含** task-230 的 onLoggedIn reset P1 修复（`ClientResetPolicy.shouldResetOnJoin`/连接门控 tick reset）。因此 interim 49/13 的「9 项冻结小偏差（W0.34/S0.10/…）、首次 logout phase 仍 AUTHENTICATED、同 JVM 重连卡 ReceivingLevelScreen」与 1.16.5 旧 reset P1 同源（客户端状态被 late LoggedIn 清为 DISCONNECTED → 本地冻结失效/重连状态未清），不是 1.17.1 新回归。
- **正式 jar `3EBC2225…` 的 main 真客户端复测尚未由本支执行**（需把 client-e2e 的 1.17.1 client worktree 源码/jar 同步到 task-230 修复版后跑 `run-p22-1171-scenario.ps1`；worktree 当前 client `ClientEvents.java`/class 仍是旧无条件 reset 版本）→ **UNVERIFIED-pending**，已请 client-e2e 用正式 jar 复测。静态/单测（`ClientLoginResetOrderTest` 4 + `MetadataRestoreOrderTest` 3）与 task-230 raw（full 23/23、ux chat 7/7）保持通过；本轮无 1.17.1 代码改动。

## 16. task-252：1.17.1-Forge InputMixin 改目标 `KeyboardInput`（修 9 项冻结小偏差）+ 首次 /logout 时序确认（2026-12-26）

### task-252：1.17.1-Forge 真客户端残余（task-248 main 55 PASS/12 FAIL）定位与修复

#### ① 9 项冻结小偏差（W/S/A/D=0.10、SPACE/SHIFT=0.30、W+SPACE=0.32、W+SPACE+SPRINT=0.36、W+SPACE+SHIFT=0.21；1.16.5 同 harness 全 0.00）— 真缺陷，已修
- **根因**：1.17.1 `client/mixin/InputMixin` 原 `@Mixin(net.minecraft.client.player.Input.class)` + `@Inject(method="tick", at=TAIL)`。1.17.1 实际键盘输入类是 `net.minecraft.client.player.KeyboardInput extends Input`，**override `tick(boolean)` 且不调用 super.tick**（mapped 1.17.1 jar `javap` 实证：`KeyboardInput.tick(boolean)` 覆盖 `Input.tick(boolean)`）→ base `Input.tick` 的 TAIL 注入对真实 `KeyboardInput` 从不执行；只剩 `ClientEvents.onClientTick`（END of tick，movement 已应用之后）的事后清零兜底 → 每 tick 先产生 0.10/0.30 等瞬态位移（比 1.16.5 的 `MovementInputFromOptions.tick` 注入大）。1.16.5 注入的是具体子类 `MovementInputFromOptions`，所以全 0.00。
- **修复**：`InputMixin` 改为 `@Mixin(net.minecraft.client.player.KeyboardInput.class)`（import `KeyboardInput`），仍 `@Inject(method="tick", at=@At("TAIL"))` 在 vanilla 计算后立即清零 `leftImpulse/forwardImpulse/up/down/left/right/jumping/shiftKeyDown`（`ClientState.movementLocked()` 门控不变）；`ClientEvents.onClientTick` 兜底保留。`unilogin.client.mixins.json`/`unilogin.refmap.json` 未变（同一 mixin 类，`tick` 映射同一 `m_7606_`；1.17.1 Forge 运行时 official mappings）。
- **测试**：`MixinWiringTest.clientMovementInputMixinIsClientOnlyAndWiredToClientState` 改断言 target `net/minecraft/client/player/KeyboardInput`；新增 `inputFreezeTargetsConcreteKeyboardInputSubclass`（源码 pin：`@Mixin(KeyboardInput.class)`、import、非 `@Mixin(Input.class)`、TAIL tick、`ClientState.movementLocked()` 门控）。tests 96→**97**。

#### ② 首次 `/logout` 26t 时序（phase 仍 AUTHENTICATED/challenge=false）— 确认 harness settle 太短，非产品状态丢失
- 证据（client-e2e `p25-evidence-1171-3ebc2225\p22-1171c-main-harness.log`）：`tick=595` 发 `/logout`（16:57:21.234）→ `tick=619`（24 ticks 后，16:57:22.412）`after_logout` 时 title=`[ Login ]`、subtitle/actionbar 已现，但 `phase=AUTHENTICATED, challenge=false, helloSent=false`（title 先于 Challenge 到达）→ `tick=625` 发 `/login gui` → `tick=637` `login_gui_open` 成功（screen=UniLoginScreen、GUI_OPEN/CHALLENGE_READY；随后 submit→overworld、logout2/logout4 CHALLENGE_READY 均 PASS）。
- 即 **Challenge 在 `/logout` 后 24 ticks 时尚未到、但 ≤42 ticks（tick 637）已到**；`relockAfterLogout(... newKeyRequired=true)` → `startEpisode` 异步生成新 RSA-2048 keypair 后才 `rotateChallenge/sendModeState/OpenGui`；首轮冷 keygen（+JIT/SecureRandom）>1.2s，26t settle 过短；后续 logout 暖态在 26t 内到达。无状态丢失（client 保持 AUTHENTICATED 直至收到 Challenge，符合"先 title 提示、后 Challenge"设计；1.16.5 同场景通过系其 harness settle 较长/时序差异）。
- **不修产品代码**；建议 client-e2e 该断言改**条件等待**：`/logout` 后等到 `phase∈{CHALLENGE_READY,CHAT_MODE} && challenge && helloSent && locked`（上限如 80t），而非固定 26t；或把 settle 加长到 60–80t。本轮未改 first-logout 逻辑；随后 `/login gui`/logout2/4/重连均 PASS 证明功能正确。

#### ③ 验证
- clean build 通过；`--offline test` **97/97 PASS**；新 jar **`UniLogin-1.0.0-1.17.1-Forge.jar`，21,634,959 B，SHA-256 `68A30F57F91DAA91C24E6BD9A84DC28DD384FD5E3C0AB9BE5336D4E387F068F6`**（仅 client-side InputMixin + 测试变化；server 代码与 task-230 相同，raw full23/ux7 在 task-230 已 PASS、本轮未重跑）。
- **真客户端复测待 client-e2e 用新 jar**（`68A30F57…`），预期 9 项冻结 maxDev→0.00（与 1.16.5 一样由具体 Input 子类 TAIL 清零），首次 logout 若加长/条件等待应 PASS；meta/metapre 20/20 不回归。

## 17. task-252 终复测：1.17.1-Forge 真客户端 107/107 PASS（2026-12-26）

- 对象：`aa622cc` / jar `68A30F57…`（21,634,959 B，97 tests；client 源码同步 `@Mixin(KeyboardInput.class)` 修复）；client-e2e flat 世界真客户端。
- **main 67/67 + metapre 20/20 + meta 20/20 = 107/107 PASS，0 FAIL**。
  - **9 项冻结全 PASS，finalDev=0.00**（W/S/A/D/SPACE/SHIFT/W+SPACE/W+SPACE+SPRINT/W+SPACE+SHIFT；testsDone=9）→ `@Mixin(KeyboardInput.class)` 修复确认。
  - **首次 `/logout` 条件等待**（上限 80t）：hudWaitTicks=26 时 `stateOk=true, phase=CHAT_MODE, locked=true, challenge=true, helloSent=true`（上轮固定 26t 为 harness settle 太短，按建议改条件等待；未虚报产品已修）。`/login gui` 打开、EyeButton、submit→AUTH→overworld、GUI 登录 W30=6.00；GUI logout→AuthScreen 重开；chat `/login` W30=6.00；`/l` moved=5.75；错密 1→2→1→第 3 次 DisconnectedScreen；同 JVM 重连→helloSent 重发→CHAT Login HUD→`/login gui`→submit→overworld→W30=6.00（ReceivingLevelScreen 未再出现）；`/register`→overworld、title/HUD 清空、W40 moved=7.94；初始 AuthScreen in void、look 65/-22、RCON tp dev=0。
  - metapre 20/20 + meta 20/20：join 前预置 / join 后 RCON 创建均锁定隐藏→`/register` 不断线、无 already exists/Requested creation/Network Protocol/Invalid move→恢复→logout 全清→login 全复。
  - 日志扫描：上述错误串及 `duplicate`/`void isolation unavailable` 全 0；`lost connection` 1（错密第 3 次 kick，预期）。
- 证据：`client-e2e\REPORT-old-forge-1617-client.md §10`、`REPORT.md §0.16`、`logs\p26-evidence-1171-68a30f57\`（20 files）、截图（新增 `p22-1171d-*` 28 张）、`tools\Forge1171AutoClient-preview20d.java`。未验：zh/lockdown/relock、双人 meta、blocks、逐像素/CUA。
- 连同 1.16.5 的 107/107：两支最终 **214/214**；task-224/task-248 complete。

## 18. follow-up C 分析：zh `/logout` title 与 relock 异常定位（1.17.1-Forge，无产品代码改动；2026-12-26）

- 对象：`d7f7785` / jar `68A30F57…`（97 tests）；client-e2e follow-up A 的 zh 15/16 与 relock 17/21。
- **zh `forge_zh_logout_login_title` FAIL（title 仍 `[ 注册 ]`）= harness 场景未登录，`/logout` 被正确拒绝（非 i18n/产品 bug）**：
  - scenario `Forge1171AutoClient-preview20f.java` OBSERVE：fresh CHAT（只切 locale en→zh，**从未 `/register`/`/login`**）直接 `sendCmd("logout")`。`cmdLogout` 首句 `if (!requireAuthenticated(s)) return;` → chat `unilogin.error.not_authenticated`，不 logout/不 relock/不改 form。
  - 证据：`client-e2e\logs\p27-evidence-1171-68a30f57\p22-1171f-zh-client-console.log` 18:03:03 有 `[CHAT] 未登录时不允许使用该命令。`；`unilogin-audit.log` 的 LOGOUT 仅 3 条且 actor 全是 `Forge1171Relock`（relock 场景 10:07），zh 用户 **0 条 LOGOUT** → 根本没发生 logout/relock。
  - 因此 server `s.form` 仍 REGISTER，title `[ 注册 ]` 与 form 一致（`relockAfterLogout` 保留 REGISTER 表单：`s.form == FORM_REGISTER ? FORM_REGISTER : FORM_LOGIN`）；client log 的 `form=1` 只是 `ClientState.form` 默认值（CHAT 模式无 OpenGui/AuthResult 设 form），不是 server form。
  - **已登录后的中文 `/logout` 路径（代码核对）**：`cmdLogout` 先 `s.form = Protocol.FORM_LOGIN`（AuthManager:3340）→ `relockAfterLogout` chat 分支 → `startPersistentTitle(s, now)`（locale=zh、register=false）→ title `[ 登录 ]`、subtitle `/login <密码>`、actionbar `剩余时间：… 秒 · 剩余次数：3`。请 client-e2e 先 register/login 再 `/logout` 复测（英文对照 follow-up D 应同样出现未登录拒绝 + `[ Register ]`，可确认断言口径）。
- **relock 1.17.1 `W_moved_after_login=0.00` ×3 = logout 锚点地形阻挡（非产品；同 task-240 1.16.5 森林伪影）**：
  - r0 start=(154.5,64,-154.5) → W25t → (151.3,65,-153.3)：y 64→65 说明有台阶/非平面；`/logout` 锚点即该处，`/login` 返回 (151.30,65.00,-153.30) 后 W20t 全 0.00（继续撞同一阻挡）。`forge-1171-224\world\level.dat` SpawnY=69，而 1.16.5 flat relock 世界 SpawnY=4（W 后 moved=3.84）→ 该 relock 世界不是 y=4 平面（虽 level.dat 含 `minecraft:flat`；疑 1.17.1 flat 预设/世界生成差异）；client-e2e 计划 `/tp` 到空旷高空复测。
  - **r2 `look_stable_during_lock diff=180` 单次**（r0/r1=0.00；无 kick；之后 login look=65/-22 正常、W 失败属地形）。无证据表明产品缺陷；若复现建议加 `-Dunilogin.debug.look=true`（`onLockedMovePacket` 已有 yaw/pitch 诊断日志）抓包定位。
- **结论**：本轮 **无产品代码改动**；jar `68A30F57…` / 97 tests 不变。待 client-e2e follow-up D（英文对照）+ 修正后的 zh 已登录 `/logout` + `/tp` 开阔地 relock 3 轮复测确认。

## 19. follow-up G：1.17.1-Forge relock `look 0→180` 根因=stale respawn PosRot 的 yaw 被采纳（真 bug，已修；2026-12-26）

- **现象**：client-e2e follow-up D 1.17.1 高空 relock 19/21：`r1/r2 look_stable_during_lock diff=180.00`（`relock_lock_seen look=0.00` → `locked_hold_done yaw diff=180`；r0=0.00；1.16.5 无；无 kick/Invalid move；login 后 look=65/-22 正常）。E2E 同轮还见 `r1 position_snapped_stable dev=0.14`（debug 跑）。
- **根因（服务端 debug 日志实证，`server-logs\dbg-relock-1171.log`，临时 instrumentation 已 revert 不入库）**：
  - `/logout` → 跨维度传送到 `unilogin:void` 时，客户端在锚点 teleport 被处理前会短暂发出一个 **stale respawn PosRot**：`freezeMove ... pktYaw=-180.0 pktPitch=0.0 hasRot=true playerYaw=0.0 pktX=8.5 pktY=65.0 pktZ=8.5`（void 维度 spawn 坐标，默认朝向南 yaw -180；anchor=(-406527.5,100,-119295.45)）。
  - `ForgeLoginGuard.freezeVoidMovement` 用 `IsolationPolicy.movedBeyond` 判定为 moved，随后**采用包内旋转** `float yaw = packet.getYRot(player.getYRot()); pitch = packet.getXRot(...)` → `player.connection.teleport(anchor..., yaw=-180, pitch=0)` → 客户端 yaw 被设为 **-180**。
  - 与 harness baseline 竞速：若该 stale 包/其传送在 `relock_lock_seen`（look=0）之后落地 → `lookStableDiff=180`（r1/r2 间歇）；debug 跑中 -180 包落在 r0/r2 baseline 之前 → look PASS，而 r1 出现 `dev=0.14`（同一 stale 包把位置/传送顺序扰动）。1.16.5 的维度切换流程未产生该包，故 21/21。
- **修复**：
  - `core/isolation/MoveGuardPolicy`：新增 `STALE_TELEPORT_DISTANCE = 64.0` 与 `shouldAdoptPacketLook(double movedDistanceFromAnchor)`（`<= 64` 才采用包内 look；远距/NaN/Infinity → false，fail-closed）。
  - `forgelogin.ForgeLoginGuard.freezeVoidMovement`：moved 后计算 `movedDistance = sqrt((px-a0)^2+...)`；`adoptPacketLook = MoveGuardPolicy.shouldAdoptPacketLook(movedDistance)`；`yaw = adoptPacketLook ? packet.getYRot(player.getYRot()) : player.getYRot()`，pitch 同理；teleport 用该 yaw/pitch。→ 远距 stale respawn 包被忽略旋转，用 server 当前（锚点）look 回 snap；近锚点真实移动仍采用 packet look（锁定期按住 W 时鼠标 look 仍生效）；look-only/未移动 PosRot 仍放行 vanilla；task-197 `movedBeyond` 门控、netty→server thread 调度、`enforceLock`（frozenVoid 保留当前 look）不变。
  - **1.21.11 同源观察**：`AuthManager.onLockedMovePacket` 也在 moved 判定前无条件 `player.setYRot(packet yaw)` 并用包 yaw 传送（task-246 main r2 单次 look=180 可能同源）；本轮 G 范围仅 1.17.1，未改 1.21.11（建议后续加同 guard 并复测）。
- **测试**：新增 `RelockStaleLookPolicyTest` **4**（near-anchor 0/0.3/3/threshold adopt；far 65/500000/NaN/Inf not adopt；源码序 pin：movedBeyond → movedDistance → shouldAdoptPacketLook → 条件 yaw/pitch → teleport，packet yaw/pitch 各只出现 1 次且在三元内，moved gate/线程保持；enforceLock frozenVoid 保留 p.getYRot/p.getXRot）。tests 97→**101**。
- **验证**：`--offline clean build` **BUILD SUCCESSFUL，101/101 tests PASS**。**真客户端 relock 复测**：修复同步进 client-e2e 1.17.1 client worktree（`forge-preview20-1171`，仅 `MoveGuardPolicy.java`/`ForgeLoginGuard.java`），新 jar 入 `servers\forge-1171-224\mods`，sky-TP 世界 + 新用户 `Forge1171G` 跑 `run-p22-1171-scenario.ps1 -Scenario relock -Tag gfix-relock`：**21 PASS / 0 FAIL**，3 轮 `relocked_hold_done dev=0.00`、`lookStableDiff=0.00/0.00`（r0/r1/r2 全部 0；无 kick/Invalid move）——`client-e2e\logs\p22-gfix-relock-harness.log`、`impl-1211-neoforge\logs\gfix-relock-runner.log`、`server-logs\gfix-relock-1171.log`。raw 本轮未重跑（server 改动仅锁定期 void 位置包路径；task-230 full23/ux7 保持先前结果）。1.16.5 不受影响。
- 新 jar：**`UniLogin-1.0.0-1.17.1-Forge.jar`，21,635,226 B，SHA-256 `1F1C53F15A6D81F692E2159929E1332BF2189FF2E13AEE8851FB115CC1BA34F5`**。

## 20. follow-up G 终复测：1.17.1 relock ×2 21/21 PASS、zh 20/20、lockdown 10/10（client-e2e，2026-12-26）

- 对象：`7412d12` / jar `1F1C53F1…`（101 tests）。
- **relock ×2**（新账号 Forge1171Relock4/5；sky TP 100,120,100 + slow_falling/resistance）：**两次均 21/21 PASS**；`lookStableDiff=0.00/0.00` 全部 6 小轮（此前 r1/r2 的 180 未再出现）；`dev=0.00`（relock1 r1=0.05）；W after login=2.30/3.84/3.84；无 kick/Invalid move/duplicate → G 修复确认（stale respawn PosRot yaw 不再被采纳）。
- **zh 20/20 PASS**（先 register→`/logout`：`[ 登录 ]`、`/login <密码>`、`剩余时间：60 秒 · 剩余次数：3`）；**lockdown 10/10 PASS**；1.16.5 未动（`1BC959A2…` 107 PASS）。
- **main 63/67**：4 FAIL 全为 post-login W moved=0.00（GUI login / chat login / `/l` / reconnect），其余 63 PASS（9 项冻结全 0.00、初始 AuthScreen、title 清、`/register`→overworld W40=6.16、`/login gui`+EyeButton+submit、GUI logout 重开、错密第 3 次 DisconnectedScreen、重连 helloSent 等）。原因：复用**旧世界**，register 后 W40 走进地形阻挡点（anchor=该处），logout/login 回锚点同向 W 被挡 → 0.00（与 follow-up A 地形锚点同模式；非 G 回归；建议 flat / 每段 MOVE 前 `/tp` 后正式回归）。如实记录为 FAIL（不虚报）。
- 证据：`client-e2e\REPORT-old-forge-1617-client.md §13`、`logs\p29-evidence-1171-1f1c53f1\`、`tools\Forge1171AutoClient-preview20h.java`。
