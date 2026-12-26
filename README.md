# UniLogin — 1.17.1 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：对未认证玩家提供**默认虚空隔离 + 完全冻结**（2b2t 等待服风格），
提供加密的 GUI / 聊天登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、账号/IP 维度临时封禁、
IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及可选的客户端 GUI。
**服务端始终必需；客户端 Mod 完全可选** —— 纯原版 1.17.1 玩家通过聊天命令 `/register`、`/login` 即可完成认证。

本仓库分支：`1.17.1-Forge`（**orphan 独立分支，无共同历史**；禁止与其他分支 merge/rebase）。
以 `1.19.4-Forge` 完成态为参考基线，按 **Minecraft 1.17.1 / Forge 37.1.1 的真实 API** 做文件级适配，不是简单改版本号。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 基础包 | `io.github.codfish789.unilogin` |
| API 包 | `io.github.codfish789.unilogin.api` |
| Minecraft / 加载器 | 1.17.1 / Forge **37.1.1**（Java 17，class major **61**） |
| 协议通道 | `unilogin:auth`（唯一通道；线上 `[u8 messageType] \|\| appFrame`） |
| Universal Jar | `UniLogin-1.0.0-1.17.1-Forge.jar` |

## 构建

需要 **JDK 17**（本分支实测 `C:\Program Files\Java\jdk-17.0.20.1`）。构建使用仓库内的 Gradle **7.6.4** wrapper
与 ForgeGradle **5.1.77**，映射 `official` 1.17.1；首次构建需要网络下载 Minecraft/Forge 依赖，缓存预热后可用 `--offline`。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
.\gradlew.bat --no-daemon --offline clean build   # -> build/libs/UniLogin-1.0.0-1.17.1-Forge.jar（唯一产物）
.\gradlew.bat --no-daemon test                    # 74 tests / 18 类（JUnit 5）
```

- `build/libs/` 只有 **一个** 文件：`UniLogin-1.0.0-1.17.1-Forge.jar`（21,632,949 B，SHA-256
  `15d7980cc3417a4b78b50477acb1f730c287a22433d995371ef0df8f7c2d1e8d`，由代码提交 `4af4fa7` 构建）。
- 构建把第三方 JDBC / BCrypt 依赖 relocated shade 进单个 Universal Jar（`sqlite-jdbc` 原包名保留 + native 库）；
  **不 shade** Minecraft / Forge 类；服务端与客户端安装同一个 jar。
- 当前基线：`./gradlew --no-daemon --offline clean build` → **74 tests / 18 类，0 failed / 0 skipped**。
- 1.17.1 构建备注：ForgeGradle 5.1.77 的 `HackyJavaCompile` 在生成 mapped userdev 产物时固定使用 MC 1.17 的
  Java 16 工具链，且 `RunConfigGenerator` 会为 `runs {}` 克隆同样的 `_compileJava_*` 任务；本分支把
  `--release 17` 只施加于 `compileJava`/`compileTestJava`（不动 FG 内部任务），并省略 `runs {}` 块（真实服务端用
  Forge installer 运行）。详见 `docs/VERIFICATION.md` §3。

## 运行

- **Dedicated Server**：把 `UniLogin-1.0.0-1.17.1-Forge.jar` 放入服务端 `mods/`，启动一次即生成
  `config/unilogin/config.json` 与 SQLite 数据库 `config/unilogin/unilogin.db`。默认 `online-mode=false`：新玩家
  进入 `unilogin:void`（**datapack 空维度**、SPECTATOR、位置完全冻结），按屏幕上的 title/副标题/actionbar 提示用
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证（支持纯原版/无客户端）。
- **Client（可选）**：同一 jar 放入客户端 `mods/` 即启用 GUI 登录/注册界面与本地输入锁；`config/unilogin/client.json`
  仅保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`），不保存任何凭据。
- 真实服务端运行环境：Forge 37.1.1 installer、Java 17.0.20.1、Mixin 0.8.4；实测日志
  `Saving chunks for level 'ServerLevel[world]'/unilogin:void`。

## 统一 UX 标准（2026-12-25 最终口径：actionbar + 默认 void 冻结）

- **配置**：`protocol.chatReminderIntervalSeconds=10`（0 仅首条 guide）；`protocol.chatReminderDisplay=title|chat`
  （默认 `title`，非法回退 `title`+WARN）；`protocol.isolationMode=void|lockdown`（**默认 `void`**；仅显式
  `lockdown` 使用旧模式，非法回退 `void`+WARN）。均写入生成配置并支持 `/unilogin reload`。
- **AuthMe 风格 GUI**（有客户端时）：大标题仅为表单名 `Register` / `Login`（无 `UniLogin`、无 first-time 副标题）；
  每个密码框右侧 20×20 代码绘制眼睛图标独立切换明文/掩码；`Time left` 与 `Attempts left` 位于输入框下、主按钮上；
  倒计时按整体 `authDeadline`（Challenge 轮换不重置、只可拉早）；Attempts 仅 Login 表单显示服务端真实值；854×480 适配；
  Esc 不关；成功一行绿字。
- **提醒（默认 `display=title`）**：进入 CHAT 即常驻**彩色渐变**大标题 `[ Register ]` / `[ Login ]`（逐字 teal→violet
  渐变，方括号独立配色）+ **只含命令**的副标题 `/register <password> <confirm>`（多色、不含秒数）；**快捷栏上方
  actionbar** 每秒刷新 `Time left: {seconds}s · Attempts left: {attempts}`（本地化标签灰、数字金 bold；Register/Login
  都显示；Attempts 服务端真实 3→2→1；0xFF 未知时自动退化为仅时间）。**无 Mod/无 ClientHello 的 vanilla 路径同样
  收到**。认证成功 / 打开 GUI / `/login gui` / 切 `chat` / `interval=0` / 断开时同时清空 title 与 actionbar（空 overlay）。
  `/logout` 回 CHAT 后重新常驻 Login 提醒。
- **迟到语言变化**：`ClientSettings` 改语言后（`onLocaleUpdate`），title + subtitle + actionbar **同时**以新语言重发。
- **`display=chat`**：每 10s 一条单行短聊天提醒（含剩余秒数、无 title/actionbar）；`interval=0` 仅初始 1 条 guide。
- **短文案**：初始 guide 仅 1 条；未注册只 `/register`；`/logout` CHAT 单条 `Logged out. [Window login]`（GUI 模式无聊天行）；
  GUI/聊天成功一行绿色确认。
- **10 语种**：`en_us zh_cn zh_tw ja_jp ko_kr ru_ru de_de fr_fr es_es pt_br`，168 键 key parity + 占位符 parity 测试。

## 未认证隔离：默认 `void`（2b2t 等待服）+ 显式 `lockdown`

- **`void`（默认）**：纯 **datapack** 维度定义 `data/unilogin/dimension/void.json` +
  `data/unilogin/dimension_type/void.json`（`minecraft:flat`、`minecraft:the_void`、`layers: []`、`min_y=0`/`height=256`）。
  **Java 不注册任何维度/World/ModDimensions**，只在 `ForgeBridge`/`ForgeEvents` 用 `server.getLevel(ResourceKey.create(
  Registry.DIMENSION_REGISTRY, ...))` 查找；无传送门/命令入口（`EntityTravelToDimensionEvent` 仅允许 UniLogin 隔离逻辑
  把锁定玩家送入 void，其他人进入 void 一律取消）。
- 未认证玩家（首入、`/logout` 重锁、REAUTH）：保存原维度/坐标/朝向/游戏模式 → SPECTATOR → 传送到 `unilogin:void`
  中按 UUID 决定的专属点（512 格网格、y=100、世界边界内）；**位置完全冻结**：服务端 tick 每 tick 检查立即拉回
  （零 velocity/onGround/no fall），`handleMovePlayer` 对任何带位置的包 HEAD 取消并立即 `connection.teleport` 回 anchor
  （无 250ms 节流）；纯 look 旋转包放行（允许鼠标环顾、不重置视角）；客户端 Mod 通过 `InputMixin` 清零移动输入 +
  `ClientEvents` 清零残余速度（两类版本都保留交互锁）。认证成功恢复原维度/位置/游戏模式后可正常移动。
- **回传兜底**：超时/kick/正常断开前回原位置/原模式；重连检测到 playerdata 残留 `unilogin:void` 时先回主世界安全出生点、
  恢复 SURVIVAL，再走正常认证流程。与 `safeSpawn`/`inventoryBackup` 同开时回退 `lockdown`+WARN。
- **`lockdown`（显式可选）**：留在主世界原位置、可见地图；位置由 tick guard 拉回、交互被取消并回发真实方块/背包；
  title/actionbar 等提醒与 `void` 相同。

## 安全加固（task-76，默认 void 下实测）

- **P1-2 join→void 窗口 0 泄漏**：连接构造时（`ServerGamePacketListenerImpl.<init>` 返回）标记 pre-void；在被传送进
  void 之前，`ServerGamePacketListenerImpl.send` 过滤掉所有世界数据/实体/方块/粒子/声音/位置/世界边界包
  （`ClientboundLevelChunkPacket`、`ClientboundLightUpdatePacket`、`ClientboundAddEntityPacket`、`ClientboundPlayerPositionPacket`、
  `ClientboundBlockUpdatePacket`、`ClientboundLevelParticlesPacket`…）。实测原始客户端在 void 传送前仅收到 17 个安全包
  （`login`、`abilities`、`recipes`、`commands`、`player_info(self)` 等），**0** chunk/light/entity/position。
- **P0-1 C2S deny-by-default**：`Connection.channelRead0` HEAD 的 `ConnectionMixin` 对锁定/预隔离玩家只放行最小
  allowlist（CustomPayload、ClientInformation、KeepAlive、AcceptTeleportation、Chat、CommandSuggestion、MovePlayer、
  PlayerAction/UseItem/UseItemOn/Interact——后四者由既有 Forge 事件保护并 resync）。原版 **`ServerboundTeleportToEntityPacket`
  （spectate 传送到实体）被丢弃**，实测锁定 void 玩家发送 spectate 后无 respawn、无位置变化、无 overworld chunk、
  RCON 维度仍为 `unilogin:void`。创造背包/容器/NBT 查询/命令方块/结构方块/书/告示牌/骑乘/技能/配方等全部拒绝。
- **P0-1 player_info/Tab 隐私**：锁定玩家收到的 `ClientboundPlayerInfoPacket` 一律裁剪为仅自己（预隔离窗口同样）；
  认证成功后 `RuntimeBridge.restorePlayerList` 重发完整 ADD_PLAYER（含其他在线玩家），Tab 恢复。
- **P0-2 同名顶号**：`ServerLoginPacketListenerImplMixin` 在 `handleAcceptedLogin` HEAD 调用 `ForgeLoginGuard.rejectDuplicateLogin`
  （`AuthManager.preJoinReject`），在 vanilla `createPlayer` 之前拒绝新连接；实测同名、大小写变体、认证后重连均只拒绝新连接，
  旧会话连接/提醒/位置不受影响（服务端日志 `UniLogin refused duplicate connection before login success: ...`）。
- **task-96（Fabric task-91 同步）`/logout` 重锁元数据清除**：重锁只阻止新包不够——已收到的 Team/Scoreboard(sidebar)/
  BossBar 仍会残留。`relockAfterLogout` 现在主动向该玩家发 Team remove、score remove、objective remove、全部 19 个
  display 槽置空、其可见命令 BossBar 的 remove（不移除 server 端 viewers），并发送其他在线玩家的 `REMOVE_PLAYER`
  隐藏 Tab；清除包经 `META_BYPASS` 窗口放行。锁定期（含初始 locked/pre-void）5 类新元数据包全部丢弃；认证成功后
  `restoreScoreboardAndBossBars` 重发 Team/objective/score/display/BossBar，`restorePlayerList` 恢复完整 Tab。
  raw 有状态探针（B 改分/改色 → 锁定无新包 → login 恢复 → 二次 logout/login）**12/12 PASS**；详见
  `docs/VERIFICATION.md` §9。
- **task-104（锁定信息通道补齐，对齐 1.17.1-Fabric task-95）**：1.17.1 只有一种 `ClientboundChatPacket`
  （`ChatType.CHAT/SYSTEM/GAME_INFO`）——锁定/void 且非 bypass 时选择性丢弃：`CHAT` 且 sender≠零 UUID（他人玩家聊天）、
  `SYSTEM` 可翻译 join/leave（`multiplayer.player.joined/left/joined.renamed`）与死亡消息（`death.*`）；
  **保留** UniLogin 自己的 `SYSTEM` 字面文本（guide/错误/绿字/logout 回执——经 `ServerPlayer.sendMessage(component,
  Util.NIL_UUID)` 发出）、零 sender CHAT、命令反馈、`GAME_INFO`、title/actionbar。`ClientboundTabListPacket`、
  `ClientboundPlayerCombatKillPacket` 加入锁定信息 drop；`/logout` 重锁时主动发空 header/footer 清空已显示的 Tab 头尾
  （1.17.1 原版没有 header/footer 服务端状态/API，仅 mod/插件会发该包；认证后新包恢复放行）。关键修复：1.17.1
  `ServerPlayer.sendMessage` 走 **2 参** `ServerGamePacketListenerImpl.send(Packet, GenericFutureListener)`（SRG
  `m_9831_`），只注入 1 参 `send` 会漏掉所有聊天/系统消息——已对两个重载都注入。raw 有状态探针 **20/20 PASS**（B 聊天、
  C join/leave、Tab header/footer、`/kill B` 死亡消息在锁定/二次锁定全部 0；UniLogin guide/错密回执/actionbar 正常；
  认证后全部收到）；详见 `docs/VERIFICATION.md` §10。
- **task-124 P0：Forge 37.1.1 事件可取消性审计 + 怪物目标保护修复**：1.17.1 Forge 的
  **`LivingSetAttackTargetEvent` 不是 `@Cancelable`**（`Event.setCanceled` 抛 `UnsupportedOperationException`，
  `cancel()` 旧实现吞掉该异常 → 实际是**无声 no-op**：`lockdown` 模式下僵尸/骷髅可把锁定玩家当目标并伤害）。
  修复：`onTarget` 不再 cancel，而是在 `Mob.setTarget` 已写入目标后**清空攻击者目标**（`setTarget(null)` 重入事件时
  target==null 直接返回、无递归）+ `setLastHurtByMob(null)`/`setLastHurtByPlayer(null)` + 清 `NeutralMob` 怒气；
  `onServerTick` 每 tick 对**所有维度**的 Mob 做清扫，清掉锁定前已有 target/lastHurtBy*/anger 引用（`/logout`
  重锁时旧 target 立即失效）；认证后 `lockedIds` 不再包含该玩家 → 怪物正常选目标/伤害。`cancel()` 改为先检查
  `event.isCancelable()`；`PlayerContainerEvent.Open`/`PlayerSleepInBedEvent` 等不可取消事件不再调用 setCanceled
  （分别走 next-tick `closeContainer()` 与 `setResult(OTHER_PROBLEM)`）。客户端 `ClientEvents` 的
  `PlayerInteractEvent` 改为 `tryCancel`（`isCancelable()` 守卫）：1.17.1 `LeftClickEmpty/RightClickEmpty` 不可取消，
  锁定时左右键空气不再可能抛异常。审计矩阵/字节码证据/默认 `difficulty=easy` 真服 30s+ 双模式 raw 探针见
  `docs/VERIFICATION.md` §11。

## 1.17.1 适配要点（相对 1.19.4 基线）

- Forge 网络类改到 `net.minecraftforge.fmllegacy.network.*`；服务器生命周期事件为
  `net.minecraftforge.fmlserverevents.FMLServerStartingEvent/FMLServerStoppingEvent`，`ServerLifecycleHooks` 在
  `net.minecraftforge.fmllegacy.server`；`BlockEvent` 在 `net.minecraftforge.event.world`；`LivingSetAttackTargetEvent`
  取代 `LivingChangeTargetEvent`；`ServerChatEvent` 只对非命令聊天触发（命令直接走 `handleCommand`）。
- 1.17.1 `Component` 无 `literal/empty` → `TextComponent`；`Button.builder`/`Tooltip` 不存在 → 显式 `Button` 构造函数 +
  `OnTooltip` 回调；`Screen.rebuildWidgets` → `init(Minecraft,int,int)`；`Component` 参数获取用 `getPlayer()`/
  `getEntityLiving()`；`teleportTo` 无 `RelativeMovement` 重载；`ServerPlayer.getLanguage()` 返回 `String`、
  `LanguageManager.getSelected()` 返回 `LanguageInfo`；`sendSystemMessage` → `sendMessage(Component, Util.NIL_UUID)`；
  `Registry.DIMENSION_REGISTRY` 取代 `Registries.DIMENSION`；Gson 用 `new JsonParser().parse(...)`；无 `UUIDUtil`
  → 本地 `OfflinePlayer:` 公式。
- **日志**：Forge 1.17.1 的 `log4j-slf4j18-impl` 对模组类加载器不可见（SLF4J NOP，UniLogin 日志消失），全部日志改用
  Log4j2 API（`LogManager.getLogger("UniLogin")`），服务端实测可见 `UniLogin 1.0.0 started…` 与脱敏滤镜日志。
- **Mixin 0.8.4**：`@Shadow` 字段直接使用 1.17.1 运行时 SRG 名（`gameProfile`→`f_10021_`，`packetListener`→`f_129470_`），
  方法引用经 refmap 映射（`handleAcceptedLogin`→`m_10055_`、`handleCustomCommandSuggestions`→`m_7741_`、
  `handleMovePlayer`→`m_7185_`、`send`→`m_141995_`、`Input.tick`→`m_7606_`）。物理客户端只注册
  `unilogin.client.mixins.json`（`InputMixin`）；服务端注册 `unilogin.mixins.json`（3 个 server-only mixin）。
- **datapack 维度**：1.17.1 `DimensionType` codec 字段为 `fixed_time/has_skylight/.../min_y/height/logical_height/infiniburn/effects/ambient_light`；
  `infiniburn` 为 `minecraft:infiniburn_overworld`（无 `#`）；flat 生成器用 `structures: {structures:{}}`。

## 文档

- [CONTRACT.md](CONTRACT.md) — 本分支声明、契约基线与 UX/安全增补偏差
- [docs/contracts/](docs/contracts/) — 冻结契约副本（Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0；与 main@`406c08b` 逐字节一致）
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — 统一 UX 标准副本（与 main 一致）
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 真实验证记录：构建、74 tests、真实 Forge 1.17.1 Dedicated Server、
  raw 协议/UX/安全 E2E（163 checks）、datapack 证据、未验证项与限制
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线

## 许可

MITNC-1.0，完整原文见 [LICENSE](LICENSE)。作者：Codfish789。

## task-179 更新（2026-12-26）

- 修复 `ProtocolCodec.parseAuthResult` 对契约 §3.4 chat 命令主动 OK（action=0/requestId=0/authMethod 1..4）的过度校验：
  放行 proactive OK，GUI request-based 语义不变，其它非法形状仍拒；新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- 当前 clean build（task-252 后）：24 classes / **101 tests**；jar `UniLogin-1.0.0-1.17.1-Forge.jar` SHA-256 `1F1C53F15A6D81F692E2159929E1332BF2189FF2E13AEE8851FB115CC1BA34F5`（21,635,226 B）。
- raw：full 23/23 PASS；`ux-1171.js --scenario chat` 7/7 PASS。该支 scratch 无独立 command-e2e 26 项脚本、无独立 reconnect 脚本（full 覆盖多连接注册/登录）；二者单独 raw 未跑（UNVERIFIED）。真 Forge 客户端未复测（UNVERIFIED；根因/修法与 1.13.2/1.20.6-Forge 真客户端实证同构）。
- 详见 `docs/VERIFICATION.md` 的 task-179 节。

> **task-197（2026-12-26）**：Forge MoveGuard B — ForgeLoginGuard.freezeVoidMovement 加 IsolationPolicy.movedBeyond(..., VOID_MOVE_EPSILON=1e-4) 门控（未变 PosRot / look-only 交 vanilla 不再 teleport；保留 server.execute defer）；新增 MoveGuardPolicy + MoveGuardPolicyTest 4 项（82 tests）；clean jar SHA-256 $(System.Collections.Hashtable.sha)。真 Forge 服 raw 关键回归通过；**真客户端本轮 UNVERIFIED**。详见 docs/VERIFICATION.md §13。

## task-206 更新（2026-12-26）
- reauth 状态机修复（task-204 ADDENDUM15）：`onChallenge` 在 AUTHENTICATED 收到新 Challenge（/logout、/unregister）一律进入 CHALLENGE_READY（INCOMPATIBLE 除外），`interactionLocked()` 恢复 true；`onOpenGui` 改用 `canOpenGui()`，reauth 后 `/login gui` 重新允许；`onModeState` 保留 AUTHENTICATED/INCOMPATIBLE 守卫（reauth 先经 onChallenge，故不再阻塞 CHAT_MODE/GUI_OPEN）；helloSent/pendingId 语义保留。新增 `ReauthStateMachineTest`（7 tests）。
- clean build（task-252 后）：24 classes / **101 tests**；jar SHA-256 `1F1C53F15A6D81F692E2159929E1332BF2189FF2E13AEE8851FB115CC1BA34F5`；raw：full **23/23 PASS**；`ux-1171.js --scenario chat` **7/7 PASS**（task-230，本轮 server 未变未重跑）。真客户端：task-248 metapre20/20+meta20/20 PASS；9 项冻结小偏差已修（InputMixin→KeyboardInput），首次 logout 26t 确认为 harness settle 太短；待 client-e2e 新 jar 复测（详见 docs/VERIFICATION.md 最新 task-252 节）。

> **task-230（2026-12-26）**：① ForgeBridge.restoreScoreboardAndBossBars 开头加 metadata-only pre-clear（team/obj/scores/display/bossbar；不动 player list/Tab/server/bypass）→ 幂等 create，修 join-time 预置 meta 的 RISK-B；② ClientEvents.onLoggedIn/onLoggingIn 改 ClientResetPolicy.shouldResetOnJoin(...) 门控（不再清掉 Challenge→hello→ModeState/OpenGui 后的状态），ClientState.tick/onClientTick stale reset 仅 getConnection()==null；ClientLoginResetOrderTest +4、MetadataRestoreOrderTest +3 → 96 tests；clean jar SHA-256 $(System.Collections.Hashtable.sha)。raw 关键回归通过；真客户端由 client-e2e 用新 jar 复测中（本分支 UNVERIFIED-pending）。详见 docs/VERIFICATION.md §14。

> **task-240 复核（2026-12-26，1.17.1）**：client-e2e interim 真客户端用的是旧 jar 209D2B59…（client-e2e worktree build/libs + servers/forge-1171-224/mods，21,634,589 B，pre-onLoggedIn-reset-fix）；interim 49/13（冻结小偏差/首次 logout phase AUTH/重连卡屏）与旧 reset P1 同源，非正式 jar 回归。**正式 jar 3EBC2225…（96 tests）的 main 真客户端复测待 client-e2e 用同步后客户端源码/jar 重跑 → UNVERIFIED-pending**；本轮 1.17.1 无代码改动，raw/单测保持 task-230 结果。

> **task-252（2026-12-26）**：① 9 项冻结小偏差根因：1.17.1 `KeyboardInput` override `tick(boolean)` 不调 super → 原 `@Mixin(Input.class)` TAIL 注入从不执行，只剩 onClientTick 事后兜底；改 `@Mixin(KeyboardInput.class)` + `MixinWiringTest` 更新/新增源码 pin；tests 96→**97**；clean jar SHA `68A30F57…`（21,635,226 B）。② 首次 `/logout` 26t：日志实证 logout(tick595)→24t 时 title 已现但 Challenge 未到→tick637 GUI 登录成功（≤42t 到）→首轮冷 RSA keygen 异步使 26t settle 太短，非状态丢失；建议 client-e2e 条件等待/加长至 60–80t。待真客户端复测。

> **task-252 终复测（2026-12-26）**：1.17.1-Forge `aa622cc` / `68A30F57…`（97 tests）flat 真客户端 **main 67/67 + metapre 20/20 + meta 20/20 = 107/107 PASS**；9 项冻结 finalDev=0.00；首次 `/logout` 条件等待（hudWaitTicks=26 stateOk=true, phase=CHAT_MODE, locked=true, challenge=true）；`/l` 5.75、重连 W30=6.00 无 ReceivingLevelScreen；meta/metapre 全 PASS。与 1.16.5 合计 214/214；task-224/task-248 complete。详见 docs/VERIFICATION.md §17。

> **follow-up C 分析（2026-12-26，无代码改动）**：zh `/logout` title `[ 注册 ]` FAIL = zh 场景未注册/未登录就发 `/logout`，服务器回 `未登录时不允许使用该命令。`（client console 18:03:03 + audit 无 zh LOGOUT 佐证）→ 状态未变、title 与 REGISTER 表单一致，非 i18n 产品 bug（已登录后中文 `/logout` 代码路径给 `[ 登录 ]`，待 register→logout 复测）；relock W=0.00×3 = logout 锚点地形阻挡（r0 W 使 y64→65；level.dat SpawnY=69 vs 1.16.5 flat SpawnY=4；待 `/tp` 开阔地复测）；r2 look diff=180 单次（r0/r1=0、无 kick），若复现开 `-Dunilogin.debug.look=true` 抓日志。详见 docs/VERIFICATION.md §18。

> **follow-up G（2026-12-26）**：1.17.1 relock `look 0→180` 根因：跨维度 relock 后客户端短暂发出 void 维度 spawn 的 stale respawn PosRot（(8.5,65,8.5), yaw=-180），`freezeVoidMovement` 采用其 yaw 传送把锁定期 look 翻成 -180（与 baseline 竞速→r1/r2 间歇）。修：`MoveGuardPolicy.STALE_TELEPORT_DISTANCE=64` + `shouldAdoptPacketLook`；仅近锚点 moved 采用包 look，远距 stale 用 server 当前 look。`RelockStaleLookPolicyTest` +4 → **101 tests**；clean jar `1F1C53F1…`（21,635,226 B）；真客户端 relock **21/21 PASS**（3 轮 lookStableDiff=0.00、dev=0.00）。详见 docs/VERIFICATION.md §19。

> **follow-up G 终复测（client-e2e，2026-12-26）**：`7412d12`/`1F1C53F1…`（101 tests）relock **×2 均 21/21 PASS**（lookStableDiff=0.00 全 6 小轮、dev=0.00、W 2.30/3.84/3.84）、zh 20/20、lockdown 10/10 PASS；main 63/67——4 FAIL 为旧世界地形锚点导致 post-login W=0.00（与 follow-up A 同模式，非 G 回归；9 项冻结全 0.00），如实记录。详见 docs/VERIFICATION.md §20。
