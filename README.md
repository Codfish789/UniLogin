# UniLogin — 1.18.2 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：未认证/未注册玩家默认被送入纯数据包
`unilogin:void` 空维度的 **SPECTATOR 等待室**（2b2t 等待服风格：完全不能移动/交互，只能看标题
与 actionbar），通过聊天命令或可选的加密 GUI 完成登录/注册后才回到原世界原位。提供
RSA-2048 OAEP-SHA-256 + AES-128-GCM 的加密协议、BCrypt-SHA256 密码存储、账号/IP 维度临时封禁、
IP 会话、审计日志、10 语种 i18n（167 keys）、管理员命令、公共只读 API 以及可选的客户端 GUI。
**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过 `/register`、`/login` 即可完成认证。

本仓库分支：`1.18.2-Forge`（独立 orphan 分支，无共同历史；从 `1.20.1-Forge` 基线文件级适配，
并按 main 的 `docs/RETROFIT_CHECKLIST.md` 于 2026-12-25 完成 retrofit；不使用 merge/rebase）。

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
| Minecraft / 加载器 | 1.18.2 / Forge 40.2.34（Java 17，class major 61） |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.18.2-Forge.jar` |

## 构建

需要 JDK 17（本分支实测 `17.0.20.1`）。构建使用入库的 Gradle `8.1.1` wrapper、钉死的
ForgeGradle `6.0.54`、Forge `40.2.34` 与 official `1.18.2` 映射。首次构建会下载
Minecraft/Forge 依赖，耗时数分钟；之后可增量构建。

```bash
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.18.2-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n、安全过滤策略……）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.18.2-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（H2/MySQL/MariaDB/PostgreSQL/jBCrypt 重定位，
sqlite-jdbc 不重定位以保留其原生加载器，均不 shade Minecraft/Forge/Mojang 类）。服务端与
客户端安装的是同一个 jar。

最终基线（含 task-125 hotfix）：`./gradlew clean build --console=plain` 通过 **77** 个自动化测试
（17 个测试类，0 failed / 0 skipped）；最终产物 `UniLogin-1.0.0-1.18.2-Forge.jar`
（21,649,441 B，SHA-256 `55ce96b0833e1c27f96b1d6312cdd9c4d09bfd777e10d10b8553255d02657b86`，
Java 17 / major 61）。

## P0 客户端崩溃 hotfix（task-125，2026-12-26）

- **根因**：`ClientEvents.onLocalInteract(PlayerInteractEvent)` 对锁定玩家无条件
  `event.setCanceled(true)`；Forge 40.2.34 的 `PlayerInteractEvent.RightClickEmpty` /
  `LeftClickEmpty`（客户端空点击）**不是 `@Cancelable`**，`setCanceled` 抛
  `UnsupportedOperationException` → 锁定玩家右键/左键空气崩客户端。
- **修复**：`onLocalInteract` 仅在 `event.isCancelable()` 时 `try { setCanceled(true) } catch
  (UnsupportedOperationException) { return; }` 并 `setCancellationResult(FAIL)`；不可取消的空点击
  直接跳过（debug 记录），无任何服务端副作用。`onLocalAttack(AttackEntityEvent)`、
  `onInteractionKey(InputEvent.ClickInputEvent)` 同样加 `isCancelable()`+UOE 保护。
  `ForgeEvents.cancel(Event)` 增加 `event == null || !event.isCancelable()` 守卫并返回是否真正取消；
  服务端 `onInteract`/`onAttack` 仅在真正取消后才 `setCancellationResult`/ghost resync。
- **审计矩阵（javap Forge 40.2.34 实查）**：`ServerChatEvent`/`CommandEvent`/`ClickInputEvent`/
  `AttackEntityEvent`/`LivingAttackEvent`/`LivingHurtEvent`/`LivingDamageEvent`/
  `LivingChangeTargetEvent`/`LivingEntityUseItemEvent.Start/.Tick`/`BlockEvent.BreakEvent`/
  `EntityPlaceEvent`/`ItemTossEvent`/`EntityItemPickupEvent`/`EntityMountEvent`/
  `EntityTravelToDimensionEvent` 与 `PlayerInteractEvent.{RightClickBlock,RightClickItem,LeftClickBlock,
  EntityInteract,EntityInteractSpecific}` 为 `@Cancelable=true`；`PlayerInteractEvent` 基类、
  `RightClickEmpty`、`LeftClickEmpty`、`PlayerContainerEvent.Open`、`PlayerSleepInBedEvent`、
  `MovementInputUpdateEvent`、`LivingSetAttackTargetEvent` 为 `false`（后两者不取消；Open 继续用
  next-tick `closeContainer` 回退、Sleep 继续用 `BedSleepingProblem.OTHER_PROBLEM` 回退；
  `LivingSetAttackTargetEvent` 本分支未监听，1.18.2 使用可取消的 `LivingChangeTargetEvent`）。
- **顺带加固（1.20.1 task-122 对齐）**：`onServerTick` 以 `LAST_LOCKED` 跟踪锁定迁移；玩家进入
  锁定（join、`/logout` 重锁）时 `clearMobTargetsForLocked` 遍历全部维度清除以该玩家为目标的
  `Mob`（`setTarget(null)`）与 `lastHurtByMob` 报复记忆（`setLastHurtByMob(null)` +
  `setLastHurtByPlayer(null)`；新目标由可取消的 `LivingChangeTargetEvent` 阻止，认证后恢复）。
- **验证**：新增 `ClientEventCancelabilityAuditTest`（6 tests）：`@Cancelable` 注解矩阵、
  非取消事件安全跳过、`cancel(Event)` 布尔/UOE 保护、用 `Unsafe.allocateInstance` 构造的真实
  `RightClickEmpty`/`LeftClickEmpty` 上直接 `setCanceled` 必抛 UOE 而新 helper/handler 不抛、
  锁定策略（CHALLENGE_READY/CHAT_MODE 锁、AUTHENTICATED/INCOMPATIBLE 不锁）与源码顺序守卫。
  hotfix jar 77/77 tests；真服 raw 回归 10 场景 **175/175**（§下表）。**真实 1.18.2 客户端
  按空气不崩未实机（UNVERIFIED）**——由 Forge 注解字节码 + 真实事件实例单测证明。
  raw 的“认证后可移动”断言采用 0.25 格步进并尝试四方向：随机出生点旁可能紧邻树/墙，旧脚本
  固定 +x 撞地形会被 vanilla 碰撞拒绝（非 UniLogin 锁定；调试证据见 VERIFICATION §12.6）。

## UX / 安全 retrofit（2026-12-25，`docs/RETROFIT_CHECKLIST.md` / `docs/UX_STANDARD.md`）

- **提醒 UX**：常驻彩色渐变 `[ Register ]`/`[ Login ]` title；subtitle **只放命令**
  （`/register <password> <confirm>` / `/login <password>`，10 语种去秒）；**actionbar**（快捷栏上方）
  `Time left: {seconds}s · Attempts left: {attempts}`（zh：`剩余时间：{seconds} 秒 · 剩余次数：{attempts}`，
  标签灰、数字金粗、`·` 深灰），每秒递减，Attempts 为服务端真实 3→2→1，Register/Login 均显示；
  新增 10 语种 `unilogin.reminder.actionbar`（总 167 keys parity）；迟到 ClientSettings/切语言立即
  重发 title+subtitle+actionbar 三件套（不重置 deadline/attempts、不重复 guide）；无 ClientHello
  同样显示；认证/GUI/切 chat/interval=0/踢出（先 ClearTitle+空 actionbar 再断开）清空；
  `/logout` 单条后重显；`display=chat` 10s 单行、`interval=0` 仅初始 guide。
- **默认 void 等待室**：`protocol.isolationMode` 默认/缺失/非法 → `void`+WARN（仅显式 `lockdown`
  保留旧模式；`safeSpawn`/`inventoryBackup` 同开回退 lockdown+WARN）。`unilogin:void` **仅由
  datapack JSON 定义**（`data/unilogin/dimension/void.json` + `dimension_type/void.json`，无 Java
  维度注册）；未认证玩家 SPECTATOR 到 UUID 512 网格固定点；服务端对任何位置包**即时**拉回
  （`1e-4` 阈值、无 250ms 节流）+ 每 tick 拉回 + 清速度/fall/onGround + look-only 放行（保留视角）；
  客户端本地移动输入锁用 `InputMixin`（`Input.tick` **TAIL**，清 WASD/space/shift/jump）+
  `MovementInputUpdateEvent` 双重清空；认证/登出/重连救援、`/login gui` 均处理。
- **安全**：
  - 锁定玩家 `ConnectionMixin` 在 `Connection.channelRead0` 做 **C2S allowlist/deny**（仅 11 个
    必要包可达处理器；spectator-teleport、容器/创造槽、NBT/实体查询、命令方块/结构/拼图、告示牌/
    书/配方/进度、能力、载具、pick/swap、pong 等直接丢弃）；`handleTeleportToEntityPacket` 等
    handler 级 `@Inject` 纵深防御。
  - **join 窗口 0 泄漏**：`PlayerListMixin` 在 `placeNewPlayer` HEAD 早建会话，配合 outbound 过滤使
    进入 void 前 0 overworld chunk / 0 spawn entity / 0 position；Login/Respawn/CustomPayload/
    title/actionbar/inventory 照常。
  - 同名（大小写不敏感）/同 UUID 新连接在 **登录阶段**（`handleAcceptedLogin` HEAD）被拒绝，旧会话
    保留；认证前后重复连接均验证。
  - 锁定期间 player_info（Tab）仅自己；Team/Scoreboard(sidebar)/BossBar/其他玩家聊天/join-leave/
    死亡消息/战斗死亡界面/Tab header-footer 全部隐藏/过滤；认证后恢复 PlayerList + Team +
    Scoreboard(objective/display/score) + BossBar；`/logout` **主动清除**：移除 teams、移除
    objectives、清 score、19 个 display 槽置空、viewer BossBar remove、`PlayerRemove(others)`、
    Tab header/footer 置空（清除包在 bypass 窗口放行，服务端状态不改）；再次 login 再次恢复。
  - 命令别名（`/l`、`/reg`、`/cp`、`/ul`）启动后注册可用；聊天 `/login` 第 3 次错密 KICK(25)+
    disconnect；rate-limit 反馈解析真实 `{millis}`；踢出前先 ClearTitle+空 actionbar 再断开。
  - Forge 事件取消全部审计（`@Cancelable` 注解 + `isCancelable()` 守卫 + UOE 保护）；客户端
    空点击不崩；锁定迁移清除现有怪物目标（`LAST_LOCKED` + `clearMobTargetsForLocked`）。
- 真实客户端本地移动锁（InputMixin/MovementInputUpdateEvent）、GUI 视觉、客户端入站 raw 等仍为
  **UNVERIFIED**；详见 `docs/VERIFICATION.md` §8。

## 真实 1.18.2 服务端 + raw E2E 验证摘要

真实 Forge `1.18.2-40.2.34` dedicated server（官方 installer 安装；`online-mode=false`，RCON
本地测试）＋ `minecraft-protocol 1.68.0` 的真实 1.18.2 无 Mod 原始客户端（协议 758）＋ RCON
服务端真值。**task-125 hotfix jar `55ce96b0…` 上回归 10 个场景 175/175 检查通过**
（task-105 的 `57554482…` jar 上 14 场景 207/207 为上一版历史记录；hotfix 未重跑
display=chat/interval=0/alias×2 共 4 个无关路径）：

| 场景 | 结果 |
| --- | --- |
| 默认 void 等待室 + actionbar/i18n/迟到语言/冻结/register/logout/3 次错密（`ux-retro.js title`） | 51/51 PASS |
| 显式 `lockdown` 回归（title/actionbar、移动拉回） | 3/3 PASS |
| 认证超时 10s：KICK(26)+断开+清 title+void 回传 | 5/5 PASS |
| raw 加密协议全流程 | 23/23 PASS |
| 无客户端聊天命令全套 | 26/26 PASS |
| 聊天 `/login` 3 次错密：3→2→1、第 3 次 KICK(25)+断开 | 8/8 PASS |
| 安全：join 0 泄漏、spectate 拒绝、Tab 仅自己、风险 C2S 批量无效、防顶号（精确/大小写/认证前后）、auth 后 Tab 恢复、认证后可移动 | 21/21 PASS |
| 有状态元数据：初始 0 meta、锁定期间新增过滤、auth 恢复 Team/Scoreboard/BossBar/Tab、logout 主动清除、再 login 恢复、两轮循环 | 12/12 PASS |
| 聊天/join-leave/death 过滤与恢复（B 聊天/加入离开/死亡对锁定 A 隐藏，认证后可见；再 logout 再隐藏；UniLogin 自身系统消息始终保留） | 17/17 PASS |
| 服务端未认证交互取消 + 方块回发纠正（lockdown）；认证后可破坏；重锁后再纠正 | 9/9 PASS |

全部命令、日志路径、SHA、限制与**未验证项**见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。

## 1.18.2 真实 API 适配要点（相对 1.20.1 基线）

- **无 1.19+ 安全聊天签名**：聊天/命令共用 `ServerboundChatPacket`，S2C 为单一
  `ClientboundChatPacket`（`ChatType CHAT/SYSTEM/GAME_INFO`）；未认证普通聊天取消+提示、
  不广播、不踢；认证后正常广播；他人 CHAT 与 join/leave/death 可翻译消息在锁定 void 阶段按
  ChatType/sender/translation key 隐藏，UniLogin 自身 literal SYSTEM 与 GAME_INFO 保留。
  `ServerChatEvent.getMessage()`（非 `getRawText()`）。
- **安全/过滤类**：`ClientboundPlayerInfoPacket`（Action 枚举，无 `PlayerInfoUpdatePacket`）；
  `ClientboundSetScorePacket(ServerScoreboard.Method, objectiveName, owner, score)` 旧参数顺序；
  `ClientboundSetDisplayObjectivePacket` + `Scoreboard.DISPLAY_SLOTS`(19)；`ClientboundBossEventPacket`
  `createAddPacket/createRemovePacket`；`ClientboundTabListPacket`；`ClientboundLevelChunkWithLightPacket`
  （无旧 `ClientboundLevelChunkPacket`，无 1.19.4+ bundle/biome/hurt-animation/damage-event 包）；
  `ClientboundSetSimulationDistancePacket`、`ClientboundAddVibrationSignalPacket` 等 1.18.2 真实清单。
- **客户端 GUI**：`PoseStack` + `GuiComponent.fill/drawCenteredString/drawString`、
  `new TextComponent(...)`、`new Button(x,y,w,h,Component,OnPress,OnTooltip)`、`Screen.init(mc,w,h)`
  重建、`EditBox.setFocus`；行动栏用 `ClientboundSetActionBarTextPacket`，title 用
  `ClientboundSetTitleTextPacket`/`ClientboundSetSubtitleTextPacket`/
  `ClientboundSetTitlesAnimationPacket`/`ClientboundClearTitlesPacket`。
- **事件/反射**：`event.world.BlockEvent`；`getPlayer()`/`getEntityLiving()`；`ServerPlayer.getLevel()`；
  `teleportTo(ServerLevel,x,y,z,yaw,pitch)`（void，经 Forge onTravelToDimension 触发 respawn 流程）；
  `Player.createPlayerUUID`；`Registry.DIMENSION_REGISTRY`；`MinecraftServer.getSingleplayerName()`；
  `CommandSourceStack.hasPermission(4)`+无实体;`InputEvent.ClickInputEvent`;
  `ClientPlayerNetworkEvent.LoggedInEvent/LoggedOutEvent`;`ClientRegistry.registerKeyBinding`;
  `MovementInputUpdateEvent.getInput()`.
- **Mixin**：Mixin 0.8.5 随 Forge 40.2.34 提供；server 配置含 `ServerLoginPacketListenerImplMixin`、
  `ServerGamePacketListenerImplMixin`（约 40 个 handler HEAD cancel + outbound send 过滤）、
  `PlayerListMixin`（早建会话）、`ConnectionMixin`（C2S allowlist，shadow `f_129470_`）；
  独立 `unilogin.client.mixins.json` 只在物理客户端注册 `InputMixin`（`Input.tick` TAIL + m_7606_）。
  handler 目标用 official+1.18.2 实测 SRG 双名 `remap=false`（例如 `send`=`m_141995_`/
  `m_9831_`、`handleMovePlayer`=`m_7185_`、`handleCustomCommandSuggestions`=`m_7741_`），
  `MixinWiringTest` 逐一反射校验方法名真实存在。
- **void 维度**：`data/unilogin/{dimension,dimension_type}/void.json` 在真实 Forge 1.18.2 服务端
  自动加载；`ForgeBridge` 只读 `server.getLevel(Registry.DIMENSION_REGISTRY key)`，无 Java 注册维度。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.18.2-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时玩家进入 `unilogin:void` 等待室，
  按 title/actionbar 指引 `/register <密码> <确认密码>`、`/login <密码>` 完成认证并返回原位。
  `online-mode=true` 默认自动休眠（不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
  显式需要旧的可见地图锁定模式时设置 `protocol.isolationMode="lockdown"`。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击“切换为聊天框命令登录”或输入 `/login gui` 在 GUI 与聊天模式间切换。
  GUI 不保存任何凭据；`config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；宽限期后服务端发送本地化短 guide、彩色 title、
  指令 subtitle 与每秒 actionbar；全部通过原版包发送。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明与契约基线
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — 最新统一体验标准（main 原样副本，含 actionbar/默认 void）
- [docs/RETROFIT_CHECKLIST.md](docs/RETROFIT_CHECKLIST.md) — retrofit 统一清单（main 原样副本）
- [docs/contracts/](docs/contracts/) — 冻结契约 `406c08b` 原样副本（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/vectors）
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 真实构建、历史 task-105（71 tests/207 raw, §1–§11）与当前 task-125 hotfix（77 tests/175 raw, §12）、未验证项与限制

## 安全边界

- 协议信封保护 GUI 提交的凭据不被被动窃听/重放/篡改；**不防御主动 MITM**（v1 不认证服务端
  公钥，需要外层 TLS/可信网络）。
- 聊天命令路径（`/login <密码>`）是 1.18.2 原版明文命令，依赖服务端日志脱敏与传输层（如有）保护；
  不得宣称其防窃听。推荐使用 GUI 路径。
- 服务器存储故障时 **Fail-Closed**：未认证玩家保持锁定或被拒绝，绝不放行。
- 本项目仅借鉴其他登录方案的公开行为与架构，不复制受限源码，详见 `docs/contracts/RUNTIME.md` §13。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。

## task-179 更新（2026-12-26）

- 修复 `ProtocolCodec.parseAuthResult` 对契约 §3.4 chat 命令主动 OK（action=0/requestId=0/authMethod 1..4）的过度校验：
  放行 proactive OK，GUI request-based 语义不变，其它非法形状仍拒；新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- 当前 clean build：22 classes / **96 tests**；jar `UniLogin-1.0.0-1.18.2-Forge.jar` SHA-256 `9bb1d170a9a12a6423b64c6ffeae7d0a08a7d5428011155f1a09d7d1190ee105`。
- raw：full 23/23 PASS；command main 26/26 PASS；`raw43-1194.js` 22 项：18 PASS / 4 FAIL（4 项为旧脚本 title-persistence/reconnect-rescue 期望漂移：void_title_persistent_register、logout_login_title_persistent、reconnect_rescued_to_overworld_before_void、reconnect_void_title_login_form；auth=/register==/logout==/login==/reconnect login green 等关键步骤 PASS；与 task-179 parser 无关）。真 Forge 客户端未复测（UNVERIFIED；根因/修法与 1.13.2/1.20.6-Forge 真客户端实证同构）。
- 详见 `docs/VERIFICATION.md` 的 task-179 节。

## task-196 更新（2026-12-26）
- Forge MoveGuard A 线程修复：mixin handleMovePlayer HEAD 非 server 线程只 return（不 cancel/teleport/改状态），server 线程再 cancel/snap；MoveGuardPolicy 线程矩阵 + ForgeEvents.resyncBlock/resyncInventory off-thread 改 server.execute（P2）。
- clean build：22 classes / **96 tests**；jar SHA-256 `a863f715294d9944a10d9a901036af647d3f8e4ff9beb615025d89f28e4a6dfb`；raw full 23/23 + command 26/26 PASS；真 Forge 客户端未复测（UNVERIFIED）。
- 详见 docs/VERIFICATION.md task-196 节。

## task-206 更新（2026-12-26）
- reauth 状态机修复（task-204 ADDENDUM15）：`onChallenge` 在 AUTHENTICATED 收到新 Challenge（/logout、/unregister）一律进入 CHALLENGE_READY（INCOMPATIBLE 除外），`interactionLocked()` 恢复 true；`onOpenGui` 改用 `canOpenGui()`，reauth 后 `/login gui` 重新允许；`onModeState` 保留 AUTHENTICATED/INCOMPATIBLE 守卫（reauth 先经 onChallenge，故不再阻塞 CHAT_MODE/GUI_OPEN）；helloSent/pendingId 语义保留。新增 `ReauthStateMachineTest`（7 tests）。
- clean build：22 classes / **96 tests**；jar SHA-256 `9bb1d170a9a12a6423b64c6ffeae7d0a08a7d5428011155f1a09d7d1190ee105`；raw：full **23/23 PASS**；command main **26/26 PASS**。真客户端未复测 → UNVERIFIED（详见 docs/VERIFICATION.md task-206 节）。

## task-212 更新（2026-12-26）
- metadata 恢复 P1：locked-info 分支 metadata（Team/Objective/Display/Score/BossBar）不再 `captureInfo` 入 INFO_BUFFER（cancel 后直接 return）；`onAuthInfoResync` 重放跳过 metadata；`resyncMetadataAfterAuth` 先 `clearMetadataForLocked(p)` 再发当前状态（含 join 前预置，幂等）；新增 `MetadataRestorePolicy` + `MetadataRestorePolicyTest` 3 tests；非 metadata replay、locked 隐藏/auth 恢复/logout 清/login 复不变。
- clean build：22 classes / **96 tests**；jar SHA-256 `9bb1d170a9a12a6423b64c6ffeae7d0a08a7d5428011155f1a09d7d1190ee105`；raw：full **23/23 PASS**；command main **26/26 PASS**；`meta-retro.js`（Team/Scoreboard/Display/Score/BossBar 状态恢复/清除 raw）**12/12 PASS**。真客户端 meta 场景 UNVERIFIED（无 harness；1.21.1 task-205 真客户端已 PASS）。详见 VERIFICATION task-212 节。

## task-241 更新（2026-12-26）
- 真 Forge dev client 收尾全 PASS：main 42/42（含 wrong#2/#3→DisconnectedScreen、同 JVM 重连→GUI 登录→W）、metapre 39/39 / 23/23、meta 39/39 / 19/19、zh 15/15 / 15/15（854×480+迟到中文）、lockdown 11/11 / 11/11；产品代码未改；证据 scratch\impl-1212-forge\oldforge-client\runs\，截图 client-e2e\screenshots\preview20b-1.18.2-1.19.4\；报告 client-e2e\REPORT-old-forge-1819-client.md task-241 节。详见 VERIFICATION task-241 节。
