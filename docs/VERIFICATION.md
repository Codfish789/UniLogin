# UniLogin — 1.20.2-Forge 验证记录（VERIFICATION）

- 记录日期：2026-12-25 至 2026-12-26（Asia/Shanghai）
- 分支：`1.20.2-Forge`（orphan 独立历史，无共同历史；worktree `D:\Project\UniLogin-worktrees\1.20.2-Forge`）
- 来源：以 1.20.1-Forge 最终 `2d22720`（61 tests，raw93/207 通过）的行为为基准，结合 1.20.4-Forge 的 1.20.2+ 架构（Configuration 阶段、`ServerCommonPacketListenerImpl` 双 send、Forge 48 `ChannelBuilder`/`EventNetworkChannel`、`MixinConfigs`+refmap、客户端 Mixin）文件级适配；**不 merge/rebase/cherry-pick 其他分支历史**，本分支为独立 orphan 提交。仅修改本 worktree。
- 判定标准：`docs/RETROFIT_CHECKLIST.md`（`main@8290abf`）+ `docs/UX_STANDARD.md`（原样副本，SHA-256 `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`）+ task-116 + task-122（跨 Forge 事件取消安全审计）。
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/` 7 文件原样副本；`docs/UX_STANDARD.md` 与 main 最新逐字节一致；`LICENSE` MITNC-1.0。
- 代码提交：见 `git log -1`（`feat(ux,security): bootstrap 1.20.2-Forge ...`）；docs 提交随后；作者 `Codfish789 <codfish@codfish.top>`；推至 `origin/1.20.2-Forge`。
- **最终 clean build 产物**：`build/libs/UniLogin-1.0.0-1.20.2-Forge.jar`（唯一 Universal Jar）
  - 大小 **21,645,097 B**；SHA-256 **`7c3b6e9e4aef0e27300e39181e25836437621f150288f53dd87a5ee25502e833`**（2026-12-26 clean build；该 clean jar 即下文全部 raw E2E 所用 jar 的快照）
  - Java 17 / class major **61**；不含 `net/minecraft/**`、`net/minecraftforge/**`、`com/mojang/**` 类；仅 shade sqlite-jdbc/h2/mysql/mariadb/postgresql/jbcrypt；BCrypt 等 relocated。

## 1. 工具链、构建、自动化测试

| 项 | 实测值 |
| --- | --- |
| Minecraft / Forge | **1.20.2 / 48.1.0**（Forge 48.x，官方 installer `forge-1.20.2-48.1.0`） |
| 工具链 | **JDK 17.0.20.1**（`release=17`，major 61）；**Gradle 8.8 wrapper**；**ForgeGradle 6.0.54**（`[6.0.16,6.2)`，plugin version 实测 6.0.54）；mappings `official 1.20.2` |
| 构建命令 | `JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1' ./gradlew clean build --no-daemon --console=plain` |
| 结果 | **BUILD SUCCESSFUL in 3m 18s**（日志 `D:\Project\UniLogin-scratch\impl-1202-forge\clean-build-final.log`） |
| 测试 | **39/39 PASS，0 failed / 0 errors，11 个测试类**（javap/反射/策略/协议/存储/Forge 代理/Mixin 配置） |
| 产物 | `build/libs/` 仅 `UniLogin-1.0.0-1.20.2-Forge.jar`；`21,645,097 B`；SHA-256 `7c3b6e9e…`（全哈希见文首） |

测试类（39）：`core.client.UxPolicyTest 7`、`core.config.UxConfigTest 4`、`core.I18nAndPasswordTest 4`、`core.isolation.IsolationSecurityPolicyTest 3`、`core.protocol.ProtocolVectorsTest 3`、`core.runtime.AuthFlowTest 3`、`core.runtime.CommandFlowTest 4`、`core.runtime.PremiumFlowTest 4`、`core.storage.StorageTest 4`、`forge.ForgeBridgeProxyTest 1`、`forge.MixinWiringTest 2`。

- `IsolationSecurityPolicyTest` 用真实 1.20.2 类反射校验：C2S allow-list（含 `ServerboundChunkBatchReceivedPacket`）全部存在且有真实 `ServerGamePacketListenerImpl`/`ServerCommonPacketListenerImpl` handler；pre-void drop 50 类与 locked-info 10 类（含 `ClientboundSetScorePacket`，**不含** 1.20.3+ 才出现的 `ClientboundResetScorePacket`）都存在；`ClientboundAddPlayerPacket`/`ClientboundPingPacket` 已从 1.20.2 表移除；mandatory delivery（Login/Respawn/title/subtitle/actionbar/clear/custom payload/keep-alive/system chat/commands…）不在任何 drop 集；实际 `shouldDropPreVoid` instanceof 行为断言。
- `MixinWiringTest`/`ForgeBridgeProxyTest` 覆盖 mixin 配置接线（server/client 列表、refmap 目标）、`DistExecutor` 服务端不加载客户端类、server mixin 不注册到物理客户端等。
- 额外编译级核对：1.20.2 `forge-1.20.2-48.1.0-srg.jar` 中 `verifyLoginAndFinishConnectionSetup` = `m_294778_`、`handleCustomCommandSuggestions` = `m_7741_`，`Minecraft`/`MultiPlayerGameMode`/`ServerGame`/`ServerCommon` 全部 refmap/双名目标存在；`LocalPlayer.aiStep` 字节码顺序为 `Input.tick(ZF)V`（偏移 146）→ `ForgeHooksClient.onMovementInputUpdate`（偏移 154）→ 后续移动处理，证明客户端 `MovementInputUpdateEvent` 清输入发生在键盘重采样之后（1.20.1 Fabric 旧 HEAD 陷阱不适用）。

## 2. 标准实现摘要（task-116，对齐 1.20.1-Forge 最终 + RETROFIT_CHECKLIST）

- **actionbar + i18n**：10 语种 167 键（新增 `unilogin.reminder.actionbar`；subtitle 仅命令无秒）；title 常驻彩色渐变 `[ Register ]`/`[ Login ]`；`ClientboundSetActionBarTextPacket` 每秒只重发 actionbar，`Attempts` 用服务端真实 `remainingAttempts`（Register/Login 均显示；错密后即时 3→2→1）；`titleClear` 同时 `ClearTitles(true)`+空 actionbar；认证/GUI/切 chat/interval=0/踢出/`/logout` 清空或重显。迟到 `ClientSettings`（`handleClientInformation` TAIL → `onLocaleUpdate`）整组刷新 title+subtitle+actionbar 且不重置 deadline/attempts/guide；nohello 路径（无 ClientHello）走同一套 vanilla 包；`display=chat` 10s 单行 chat；`interval=0` 仅首次 guide。
- **默认 void + 移动硬冻结**：`isolationMode` 默认/缺失/非法→`void`+WARN，显式 `lockdown` 保留；`unilogin:void` 仅 datapack JSON（`data/unilogin/dimension/void.json` + `dimension_type/void.json`，无 Java 注册/原版维度替代）；未认证=SPECTATOR + 每 UUID 512 格固定点；位置包 → `ForgeIsolationGuard.handleLockedMove` 即时回锚（1e-4、无 250ms 节流）+ 每 tick `enforceVoidAnchor` 拉回（保留当前 yaw/pitch）+ look-only 放行并同步锚点；zero velocity/fall/onGround/closeContainer；客户端 `ClientEvents.onMovementInput`（`MovementInputUpdateEvent`，位于 `Input.tick` 之后）清空 WASD/SPACE/SHIFT/飞行/冲刺并清速度/fall/sprint；`/register`、`/login`、GUI、自动登录回锚点/原模式可动；`/logout` 重进 void 冻结；重连/崩溃遗留 void 有 rescue 兜底。
- **安全（C2S/S2C/信息隐藏/dup/alias）**：
  - 中央 C2S 守卫 `ServerGamePacketListenerImplMixin.shouldHandleMessage` HEAD 默认拒绝 + allow-list（AcceptTeleport、ChatCommand、Chat、ClientInformation、CustomPayload、KeepAlive、CommandSuggestion、ChunkBatchReceived）；`handleTeleportToEntityPacket`（vanilla spectate P0）、`handleCustomCommandSuggestions` 显式 HEAD cancel；其余 play handler 逐项 deny（1.20.2 实际 47 个 handler 中除 allow 外全部拒）；交互类回发权威方块+邻块+背包 ghost resync。
  - 出站双 `send` 重载在 `ServerCommonPacketListenerImplMixin`（1.20.2 的 `send` 定义在公共父类）：pre-void 过滤 50 类世界数据（chunk/实体/位置/方块/粒子/声音/地图/WorldEvent…）+ `ServerGamePacketListenerImpl` 仅 Play 生效；`PlayerListMixin` 在 `placeNewPlayer` HEAD 提前建立锁定会话（`prepareEarlyJoin`，含 early storage completion 的 `runLater` 延后 finishJoin 竞态修复），raw 实证进入 void 前 **0 overworld chunk/spawn/position**。
  - 锁定 void episode 的 info 过滤：`player_info`/`player_remove` 按 entry 重写/仅 self；Team/Scoreboard(Objective/Display/Score)/BossBar/PlayerChat/DisguisedChat/CustomChatCompletions/CombatKill/Tab header-footer 丢弃并缓冲（512 上限）；join/leave 系统消息过滤；认证成功（applyOutcome 成功 & premium 自动建号）重放缓冲 + `createPlayerInitializing(online)` + 当前 Team/Scoreboard(`getStartTrackingPackets`+19 `DisplaySlot`)/可见 CommandBossBar 全量 resync；`/logout` 清缓冲、`PlayerInfoRemove(others)`、主动清除客户端已显示的 Team/Scoreboard/BossBar（team remove、score remove/`ClientboundSetScorePacket(Method.REMOVE)`+objective remove、19 display 槽 null、viewer 可见 `CustomBossEvent` remove，**server viewers/scoreboard 状态不改**），清除包在 `metadataBypass` 下放行且不缓冲；再次 login 恢复、再次 logout 再清。
  - 重复登录：`ServerLoginPacketListenerImplMixin` 在 `verifyLoginAndFinishConnectionSetup` HEAD（早于 vanilla `disconnectAllPlayersWithProfile`）→ `ForgeLoginGuard.rejectDuplicateLogin`（同 UUID/同名/大小写变体拒绝新连接并本地化 `alreadyOnline`；旧会话保留）；raw 验证同名/大小写变体/已认证旧会话仍可交互/旧离开后重连正常。
  - 别名启动后注册：`onServerStarting` → `registerConfiguredAliases`（幂等），默认 `/l /reg /cp /ul` 与配置自定义别名在 locked/auth 下工作。
  - 踢出路径：先 `ClearTitles`+空 actionbar，再发 `S2C_KICK`（第 3 次聊天错密 `KICK(25)`、`/login` 超时 `KICK(26)`，含无 ClientHello 路径）并本地化 disconnect；协议 AuthSubmit 第 3 次错密同样 KICK25+disconnect。
- **事件取消安全（task-122）**：见 §5 审计矩阵；`cancel(event)` 只对 `event.isCancelable()` 调 `setCanceled(true)`；锁定转换清理 mob 既有 target；不可取消事件使用专门 fallback；raw monster-safety 在显式 lockdown 下验证。

## 3. 真实 Forge 1.20.2 专用服务端 + raw 764 E2E

环境：`D:\Project\UniLogin-scratch\impl-1202-forge\server` = 官方 Forge 1.20.2-48.1.0 installer 专用服务端（`run.bat` 等价直接 `java @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.20.2-48.1.0/win_args.txt nogui`），`online-mode=false`、`127.0.0.1:25842`、RCON `25843`（测试密码）、`mods/` 仅最终 clean jar 快照（SHA-256 `7c3b6e9e…`）。**超平坦世界**（bedrock 1 + stone 127 + grass 1，y=65 开阔平地；消除随机地形导致 vanilla `moved wrongly!` 与 chunk 流时序抖动），`doMobSpawning=false` 仅用于 monster 探针。raw 客户端为 `minecraft-protocol` **1.20.2（protocol 764）**，无客户端 Mod、无 ClientHello（除 i18n ClientHello 用例）。**所有最终结果在 clean build 的 `7c3b6e9e…` jar 上取得**（证据目录 `D:\Project\UniLogin-scratch\impl-1202-forge\final2\` 及 `docs/evidence/` 快照）。

| 场景 | 结果 | 证据（`impl-1202-forge\final2\`，快照 `docs/evidence/`） |
| --- | --- | --- |
| **full23**（协议全流程 23 步） | **23/23 PASS** | `t116-final-*.json`（`full-console.log`） |
| **command main**（无客户端聊天命令 26 项） | **26/26 PASS** | `command-t116-main-main-*.json` |
| **command fail3**（第 3 次聊天错密 → KICK25 帧 + disconnect + 清理） | **8/8 PASS** | `command-t116-fail3-fail3-*.json` |
| **command timeout**（`authTimeoutSeconds=10` → KICK26 + disconnect） | **4/4 PASS** | `command-t116-timeout-timeout-*.json` |
| **raw89-ux**（默认 void / nohello / title+subtitle+actionbar / 3→2→1 / look-only / 立即回锚 / register / logout / 3 错踢） | **30/30 PASS** | `raw89\raw89-ux-result-*.json` |
| **raw89-i18n**（迟到 zh/en 三件套、zh attempts 2、zh /logout、ClientHello zh） | **11/11 PASS** | `raw89\raw89-i18n-result-*.json` |
| **raw89-sec**（join→void 前 0 world/position/respawn/map/spawn；void 后正常；25×spectate+actions 0 overworld 泄漏；同名/大小写 dup；旧会话保留；player_info 仅自己） | **15/15 PASS** | `raw89\raw89-sec-result-*.json` |
| **raw89-alias**（`/l /reg /cp /ul` 锁定/认证路径 + `/reg` 注册 + `/l` 登录 + `/cp`） | **6/6 PASS** | `raw89\raw89-alias-result-*.json` |
| **raw89-lockdown**（显式 `isolationMode=lockdown` + reload：不建 void、留主世界、提醒正常、移动回拉、look 允许、认证可动、logout/login） | **9/9 PASS** | `raw89\raw89-lockdown-result-*.json` |
| **raw69-zh**（无 hello 迟到 ClientSettings en↔zh 三件套、真实 attempts、logout/login 重显） | **27/27 PASS**（预热后重跑；见下方说明） | `raw-core\raw69-zh-result-2026-12-25T20-04-13-010Z.json`（`raw69-zh-console-warm.log`；冷启动首跑 26/27 见说明） |
| **raw73**（默认 void 网格/锚点、冻结/look/即时回锚、register 回原位可动、logout 再冻、login 回移动位置） | **16/16 PASS** | `raw-core\raw73-result-*.json` |
| **raw76**（默认 void 冻结/回锚/spectate 单发+30 连发 0 overworld 泄漏/其他危险 C2S/register/logout/login/重连） | **17/17 PASS** | `raw-core\raw76-result-*.json` |
| **raw81**（dup exact/case/auth、旧会话可动、正常重连；默认别名 `/l /cp /ul /reg` 全流程） | **16/16 PASS** | `raw-core\raw81-result-*.json` |
| **raw82**（锁定 player_info 仅 self / 无 B 聊天 / C 进出不可见；auth 完整恢复；logout 移除并再抑制；D 进出不可见；二次 login 恢复） | **8/8 PASS** | `raw-core\raw82-result-*.json` |
| **raw91 有状态 meta**（初始无 meta→auth 恢复 Team/Scoreboard(sidebar)/BossBar→logout 主动 remove/clear→locked 改分/改色无新包→login 恢复最新值→二次 logout/login） | **7/7 PASS** | `raw-core\raw91-result.json`（`raw91-console.log`） |
| **display=chat**（10s 单行 chat、无 title/actionbar） | **13/13 PASS** | `misc\raw38-chat-result-*.json` |
| **interval=0**（仅首次 guide、无 title/周期 chat） | **3/3 PASS** | `misc\raw0-result-*.json` |
| **monster-safety（task-122）**（显式 lockdown、默认 `difficulty normal`、真实僵尸 targeting/锁定前清目标/auth 恢复/新锁定 join/不崩） | **11/11 PASS** | `monster\monster-1.20.2-result.json`（`monster-console.log`） |

**最终 clean jar 合计 250 项 raw 检查全部 PASS**（23+26+8+4+30+11+15+6+9+27+16+17+16+8+7+13+3+11）。关键实测值：
- actionbar：`Time left: 58s · Attempts left: 3` 起，每秒递减（raw89-ux `abs` 秒序列/间隔 ~1s），title/subtitle 不重发；迟到 zh_cn 三件套在切换后 <10ms 到达（`[ 注册 ]`、`/register <密码> <确认密码>`、`剩余时间：57 秒 · 剩余次数：3`），deadline 不回满、attempts 保持；ClientHello zh 首帧中文。
- 默认 void join：`raw89-sec` / `raw76`：进入 void 前 `worldData=0, overworldChunks=0, overworldSpawns=0, overworldPositions=0, overworldRespawns=0`；进入后 void 区块/锚点(y=100)正常；look-only 0 snap；移动立即回锚并保留 yaw/pitch；`/register` 回 overworld 原位/原 gamemode 可动（超平坦下 raw73/raw76 16/16、17/17）。
- spectate P0：raw89-sec 25× spectate+abilities/arm_animation/block_dig/flying/entity_action → overworld 泄漏全 0、无 kick；raw76 单发+30 连发 → `overworldChunks/Spawns/Positions/Respawns` 均 0、仍在 void 锚点（仅本轮自己 void 区块在流式到达，overworld 0）。
- dup/alias：同名/大小写变体新连接被拒 + 本地化 alreadyOnline、旧会话保留并可继续注册/移动；已认证旧会话被顶不踢；旧离开后正常重连；默认别名 lock/auth 全路径通过。
- 有状态 meta（raw91）：初始 locked 0 meta；auth 恢复 team(mode0)+objective(action0)+sidebar display+score(B=7)+bossbar add；logout 收到 team remove(mode1)、score remove(`scoreboard_score action=1`)、objective remove(action=1)、sidebar clear(pos1,name="")、bossbar remove(action=1 同 UUID)；locked 期间改 score=9/bar蓝/team蓝计数不变（teams[2,2],objs[2,2],displays[21,21],scores[2,2],bars[2,2]）；login 恢复且 score=9；二次 logout 再清、再 login 再恢复。
- fail3/timeout：第 3 次聊天错密 → `S2C_KICK` 应用帧 `type=0x05 reason=25` + 本地化 disconnect（`Too many failed password attempts...`）；timeout(10s) → `type=0x05 reason=26` + 本地化 timeout disconnect；踢出前 `ClearTitles`+空 actionbar 到达。
- monster-safety（task-122，显式 lockdown）：认证玩家可被僵尸 targeting 并受伤（health 下降）；`/logout` 后已有目标被清除（僵尸被传送 10 格外不再返回）、玩家不再受伤、服务器不崩；`/login` 后僵尸重新 targeting/接近/造成伤害；新锁定 join 时附近僵尸不造成伤害/不选中（传送远离不返回）；`/register` 后恢复 targeting；全程 RCON `list` 正常响应。

**raw 脚本适配/非阻塞说明（如实记录）**：
- 1.20.2 raw 客户端对 `anonymousNbt` 文本组件使用 JSON 字符串形态（1.20.4 脚本直接按对象解析会得到空样式）；本地 raw89 副本已按 1.20.2 形态加 `parse(x)`（仅探针适配，不涉及产品）。`raw89-ux` 的 `wrong3_kicked_vanilla_path` 检查（1.20.4 期望 nohello 第 3 错踢**无** KICK 帧）已按 task-116/1.20.1-Forge 标准改为 `wrong3_kicked_with_kick25_and_disconnect`（要求 KICK25 帧 + disconnect）；`raw69` 的 nohello 检查期望 `kick_disconnect` 事件且 `wrong3` 要求 `rec.kick` 事件（Fabric 脚本口径），在中间构建上 27/28（仅该事件命名/平台差异）；最终验收用 raw89-ux + raw89-zh + command fail3 覆盖，`raw69` 不计入最终检查数。
- `raw89-meta`（1.20.4 脚本）依赖 `reset_score`（1.20.3+ 的 `ClientboundResetScorePacket`），不适用于 1.20.2；1.20.2 的 score remove 为 `ClientboundSetScorePacket(Method.REMOVE)`，由 raw91（7/7）+ raw82（8/8）覆盖有状态 meta。
- `raw89-sec` 探针已知偶发脚本异常 `Cannot read properties of undefined (reading 'x')`（1.20.4-Forge 文档亦记录）；最终重跑 15/15。`raw76`/`raw81`/`raw73` 在主机 CPU 被 Gradle 占用时曾出现移动/区块时序抖动失败；在空闲 + 超平坦世界最终重跑 17/17、16/16、16/16。
- `raw69-zh` 冷启动首跑 26/27：服务器启动刚完成时出现 `Can't keep up! Running 2038ms ... behind`，b3 的 `/logout` 响应晚于脚本固定 1.5s 等待（`Logged out.` 在检查后 0.18s 到达，非功能失败）；服务器预热后重跑 **27/27**（结果 `raw69-zh-result-2026-12-25T20-04-13-010Z.json`，`raw69-zh-console-warm.log`）。最终表中的 27/27 为该预热重跑结果。
- 1.20.2 `Network` 仍走 Forge 48 `EventNetworkChannel`（`ChannelBuilder.named(unilogin:auth).optional().networkProtocolVersion(1)`），wire body=`[type u8]||appFrame`；raw/Fabric/NeoForge 客户端可直连（optional），实测 raw 764 全通过。`raw69` 的 nohello 聊天第 3 错踢本地化 disconnect 与本分支同时发送的 KICK25 帧并存（Fabric raw69 旧检查不适用）。

## 4. 事件取消安全审计矩阵（task-122，跨 1.20.1/1.21.1/1.20.2 Forge）

**方法**：对每个分支自身 Forge 运行时 jar（1.20.1: `forge-1.20.1-47.4.32_mapped_official_1.20.1.jar`；1.20.2: `forge-1.20.2-48.1.0_mapped_official_1.20.2.jar`；1.21.1: `forge-1.21.1-52.1.22-universal.jar`）逐类 `javap -v` 检查 `@Cancelable` 注解 / `ICancellableEvent` 标记；三个版本结果一致。事件取消入口已改为 `cancel(Event)` 先判 `event.isCancelable()`；直接 `setCanceled(true)` 仅存在于已确认 `@Cancelable` 的 `ServerChatEvent`/`CommandEvent`（及 1.20.1 ClientEvents 的受保护调用）。

| 事件（handler） | @Cancelable（47/48/52） | 处理 / fallback | 崩溃风险 |
| --- | --- | --- | --- |
| `ServerChatEvent`（server `onServerChat`，直接 setCanceled） | **true** | 锁定玩家取消并走 UniLogin 命令/提示 | 无 |
| `CommandEvent`（server `onCommand`，直接 setCanceled） | **true** | 非白名单 pre-auth 命令取消 + 提示 | 无 |
| `PlayerInteractEvent` 基类 | false（但基类不直接触发） | 实际子类见下；`onInteract` 通过 `cancel()`+isCancelable 判定 | 无 |
| ├ `RightClickBlock` / `RightClickItem` / `LeftClickBlock` / `EntityInteract` / `EntityInteractSpecific`（server `onInteract`） | **true** | 取消 + ghost block/inventory resync | 无 |
| ├ `RightClickEmpty` / `LeftClickEmpty`（server `onInteract`；客户端 1.20.1 `onLocalInteract`） | **false**（客户端无操作事件） | `cancel()` 前 `isCancelable()` 跳过；1.20.1 ClientEvents 加 `isCancelable()`+UOE 保护，仅当可取消才 setCanceled/setCancellationResult | **已修**（1.20.1-Forge 旧 ClientEvents 曾直接 setCanceled 于基类参数，遇空点击可抛 UOE；本轮 hotfix 修复） |
| `AttackEntityEvent`（server `onAttack`；1.20.1 client `onLocalAttack`） | **true** | 锁定取消；客户端加 UOE 保护 | 无 |
| `LivingAttackEvent` / `LivingHurtEvent` / `LivingDamageEvent` | **true** | 锁定受害者取消（纵深防御） | 无 |
| `LivingEntityUseItemEvent.Start` / `.Tick` | **true** | 锁定玩家取消 | 无 |
| **`LivingChangeTargetEvent`**（server `onTarget`） | **true** | 新 target 为锁定玩家 → 取消；**本分支不使用/不存在 `LivingSetAttackTargetEvent`**（47/48/52 javap `class not found`；即 1.8.9 P0 的事件在此三版本已无） | 无 |
| `BlockEvent.BreakEvent` / `BlockEvent.EntityPlaceEvent` | **true** | 取消 + resync | 无 |
| `ItemTossEvent` / `EntityItemPickupEvent` | **true** | 取消 + inventory resync | 无 |
| `PlayerContainerEvent.Open` | **false** | `cancel()` 跳过；fallback：下一 tick `closeContainer()` + inventory resync（server 仍关闭容器） | 无（1.8.9 式直接 setCanceled 才会崩；已避免） |
| `EntityMountEvent` / `EntityTravelToDimensionEvent` | **true** | 取消（隔离自身维度迁移除外） | 无 |
| `PlayerSleepInBedEvent` | **false** | `cancel()` 跳过；fallback：`setResult(Player.BedSleepingProblem.OTHER_PROBLEM)` | 无 |
| 客户端 `InputEvent.InteractionKeyMappingTriggered`（仅 1.20.1 ClientEvents，另两分支用 `MinecraftMixin`/`MultiPlayerGameModeMixin` 的 `ci.cancel()`） | **true**（Forge 47） | 锁定取消 key mapping + swingHand=false | 无 |

**目标清理（锁定前已有目标 / 认证恢复）**：
- 三分支 `onServerTick` 新增 `LAST_LOCKED` 状态迁移跟踪：玩家由未锁定→锁定（首次 join、`/logout` 重锁、lockdown 重锁）的同一 tick 调用 `clearMobTargetsForLocked(player)`，遍历所有维度实体：`Mob.getTarget()==player → setTarget(null)`、`Mob.getLastHurtByMob()==player → setLastHurtByMob(null)`（1.20.2 另含 `setLastHurtByPlayer` 由 `setLastHurtByMob(null)` 覆盖路径；1.20.1/1.21.1 同 helper 编译验证）。
- 新目标获取由 `LivingChangeTargetEvent` 取消（@Cancelable 确认）；锁定期间 `LivingAttack/Hurt/Damage` 再取消；认证后 `locked=false`，onTarget 不再取消，mob 自然重新 targeting（raw monster-safety 验证）。
- 1.20.2-Forge raw monster-safety：**11/11 PASS**（见 §3）；1.20.1-Forge / 1.21.1-Forge hotfix 验证见各自 VERIFICATION 最新节。
- 1.8.9 P0 根因对照：1.8.9 `LivingSetAttackTargetEvent` 非 @Cancelable 且 `ForgeEvents.onTarget` 直接 `e.setCanceled(true)`；本三支 1.20.1+ **无该事件/未监听**，使用可取消的 `LivingChangeTargetEvent` + `cancel()` 防护 + 既有目标清理，无同源崩溃路径。客户端空点击崩溃路径在 1.20.1-Forge ClientEvents 存在，已 hotfix。

## 5. 与 1.20.1-Forge / 1.20.4-Forge 的差异与已知限制

- **版本差异**：1.20.2 `DisplaySlot` 枚举 + `ServerScoreboard.getStartTrackingPackets`；`ClientboundSetScorePacket(Method.REMOVE)`（无 `ResetScorePacket`）；`ServerboundClientInformationPacket`/`ServerboundCustomPayloadPacket`/`ServerboundPongPacket`/`ServerboundResourcePackPacket` 位于 `protocol.common`；`ServerboundConfigurationAcknowledgedPacket` 与 `ServerboundChunkBatchReceivedPacket`（allow）按 1.20.2 实际 handler 处理；`ClientboundAddPlayerPacket`/`ClientboundPingPacket` 不存在。
- **显式 lockdown 的元数据过滤**：本分支沿用 1.20.4-Forge 架构（metadata filter/clear 与 void 相同的锁定语义，不因 lockdown 关闭）；raw89-lockdown 证明可见世界/提醒/移动冻结/注册/登录正常；lockdown 下未单独验证 info 隐藏（raw89-lockdown 不覆盖），如实列未验。
- **真实客户端 UNVERIFIED**：未启动真实 Minecraft 1.20.2 客户端（无 `runClient`/截图）。GUI 布局/眼睛/Time/Attempts 渲染、actionbar 实际屏幕、客户端 `MovementInputUpdateEvent` 本地零位移（`maxDev=0.00`）、交互锁/弹窗/ghost 视觉、真实客户端收到的 metadata 清除/重绘、GUI 协议真实端到端均仅到编译/单测/raw 服务端级。`LocalPlayer.aiStep` 顺序已用 Forge 48 生产/映射字节码确认；仍需真实客户端复核。
- **跨加载器**：未跑 1.20.2 Fabric/NeoForge ↔ Forge 实机互连（wire 共同 Protocol 1/764；raw 客户端协议 764 验证）；1.21.1/1.20.1 跨分支互连未重跑。
- **Raw 覆盖边界**：raw89-meta（1.20.4 专有 reset_score）不适用，已由 raw91+raw82 替换；raw69 Fabric 旧脚本 nohello 第 3 错踢事件断言不适用于本分支（27/28 历史构建；最终不计）；`raw76` 自本轮适配为只断言 overworld 泄漏（进入 void 的自身 void 区块流不计泄漏；overworld 全 0）；`raw81`/`raw73`/`raw76` 对 CPU 占用与地形敏感，最终在空闲+超平坦世界 100% 通过；显式 lockdown 的 info 隐藏、真实客户端、raw fail3 第 3 次协议 AuthSubmit 错密（chat fail3 已覆盖；AuthSubmit 第 3 次路径单元测试/代码审阅覆盖，未单独 raw）未验；timeout raw 用 `authTimeoutSeconds=10` reload 后取得（随后恢复 60）。
- **未验证基线项**：真实 TrueUUID/在线模式/LAN、MySQL/MariaDB/PostgreSQL 多 JDBC、代理链、`pending_restore`/`safeSpawn`/`inventoryBackup` 与 void 同开（默认关闭，单测回退 lockdown）、真实客户端 ghost/面板、跨版本（1.20.1↔1.20.2）不承诺互通；沿用旧分支未验清单。
- **已知残余风险**：raw 客户端无法观测真实客户端画面；info 过滤依赖 Forge/vanilla 包路径（Mod 直接自定义 `ServerBossBar`/绕过 `ServerScoreboard` 的原生包不在保证范围）；`metadataBypass` 窗口内的清除包若网络层丢弃（raw 全通过，真实高延迟未测）；`clearMobTargetsForLocked` 每个锁定迁移扫描一次全部实体（玩家少/中等实体量无感；超大实体量服务器有一次性开销，未压测）。

## 6. 收尾与证据

- 构建日志：`D:\Project\UniLogin-scratch\impl-1202-forge\clean-build-final.log`；最终 jar 快照 `docs/evidence/UniLogin-1.0.0-1.20.2-Forge.jar`（或 `final2` 引用）。
- 原始结果目录：`D:\Project\UniLogin-scratch\impl-1202-forge\final2\`（`raw-core`、`raw89`、`misc`、`monster`、full/command JSON/console、`monster-console.log`）；`final-run3.log` 总日志。`docs/evidence/` 收录最终 jar 及主要结果 JSON 快照。
- 测试服务已 RCON `stop`、exit 0；25842/25843 无监听；测试 world/config 为 scratch 一次性；配置恢复默认 `void/title/10/60`；未改 main/其他分支；未打 tag；待 lead/verifier 复核。
- 推荐下一步：真实 1.20.2 Forge 客户端（Win/Linux）实测 actionbar/GUI 渲染、本地冻结 `maxDev=0.00`、logout 后 Team/Scoreboard/BossBar 真实画面清除、monster 近身（含 lockdown）实机；以及 `sec-auditor` 对 1.20.2 S2C/C2S 表逐类复核。


## 7. task-184：ChannelBuilder 顺序 + 主动 AuthResult 接受修复（2026-12-26）

**clean build**：BUILD SUCCESSFUL（JDK17），**44/44 tests**（39 原有 + 5 新增）；新 jar `UniLogin-1.0.0-1.20.2-Forge.jar`（**21645258 B，SHA-256 `B2BD2182A310E568665D06011FC7D48350DE6F81C180AA620223BA67CBDF9C30`**，Forge 48.1.0）。
### task-184 修复内容（与 1.20.6-Forge 482698c / 1.20.4-Forge 769105d 同源）
1. **P0 ChannelBuilder 顺序**：`Network.register()` 由 `.optional().networkProtocolVersion(Protocol.VERSION)` 改为 **`.networkProtocolVersion(Protocol.VERSION).optional()`**。Forge 的 `optional()`/`optionalServer()`/`optionalClient()` 以**调用当时**的 `networkProtocolVersion`（默认 0）缓存 accepted-version 判定；旧顺序下真 Forge 客户端/服务端互相广告 v1 却在 Configuration 阶段被 `mismatched mod channel list` 断开（raw 客户端不协商 Forge 通道，故 raw 全绿也未暴露）。`NetworkChannelOrderTest`（源码顺序 pin：version 早于 optional、eventNetworkChannel 最后、仅一个 optional）防回归。
2. **P1 chat 命令成功后的主动 AuthResult 被拒**：`ProtocolCodec.parseAuthResult` 原要求 `authMethod 1..4` 时 `action ∈ LOGIN/REGISTER`，会丢弃服务器在聊天 `/register` `/login` `/l` 成功后发出的 contract §3.4 主动 OK（`requestId=0, action=0, code=OK, remaining=0xFF, authMethod 1..4`），导致 `onAuthResult` 从未执行：ClientState 停在 CHAT_MODE / `authPending=true` / 本地交互锁未释放（真 Forge 客户端表现为认证已成功但 W 不动）。修：仅放行 `requestId==0 && action==0 && code==OK && authMethod 1..4`；`action=0+rid!=0+method1`、`OK method0 action0`、`OK remaining!=0xFF`、非 OK method!=0、method>4、未知 action 仍拒绝（register-only `action=REGISTER, method=0` 保持合法）。
3. **`ClientViewPolicy.authResultAccepted(action, requestId, code, authMethod, pendingId)`**（提取自原 `ClientState.onAuthResult` 内联逻辑）并让 `ClientState.onAuthResult` 调用它：主动 OK（rid=0）被接受；request-based GUI/auto 必须匹配 `pendingId`（否则忽略）；`pendingId!=0` 的响应必须是 request-based，不能借 proactive 路径混入。接受后 `code==0 && method 1..4` → `phase=AUTHENTICATED / challenge=null / authPending=false / pendingId=0 / closeScreen()` → `isInteractionLocked()==false`；`/logout` 后重锁状态机不变。chat `/register`、`/login`、`/l` 别名成功走同一主动 OK 路径。
4. **测试**：新增 `src/test/java/.../client/ChatAuthResultAcceptanceTest.java`（4 tests：1..4 proactive OK 经 `ProtocolCodec.parseAuthResult` → `ClientState.onServerFrame` → `AUTHENTICATED`/`isInteractionLocked()==false`/`authPending==false`/`challenge==null`；request-based GUI LOGIN/REGISTER 仍按 pendingId 接受并清 pending；非法形状 parse 仍抛 ProtocolFormatException；malformed 不认证、不释锁）+ `src/test/java/.../forge/NetworkChannelOrderTest.java`（1）。原 39 → **44 tests（0 failed）**。
5. **验证（真实 Java Forge 专用服 + raw 767/764，无客户端 Mod）**：clean build 通过；新 jar 装入全新 flat world/默认配置的 Forge 专服后：
   - 1.21.1-Forge（Forge 52.1.22 / JDK21）：raw93 有状态 meta **8/8**、raw69 **28/28**、full 协议 **23/23**、command main **26/26**、fail3 **8/8**（均 PASS）。
   - 1.20.2-Forge（Forge 48.1.0 / JDK17）：raw69 **28/28**、raw91 meta **7/7**、full 协议 **23/23**、command main **26/26**、fail3 **8/8**（均 PASS）。
   - 证据：`D:\Project\UniLogin-scratch\impl-1211-neoforge\forge-raw-r2\{1211,1202}\`（console + 解码结果 JSON；Node 写盘被宿主沙箱拒绝时经 `capture-writes.js` 预加载捕获并由 `decode-writes.ps1` 落盘，断言输出不变）；server logs `server-logs\t1211-21forge-raw.log` / `t1211-202forge-raw.log`；clean build `clean-build-1211-forge.log` / `clean-build-1202-forge.log`；单测 `test-forge-1211.log` / `test-forge-1202.log`。
   - **真实 Forge 客户端（1.20.2/1.21.1 MDK runClient）本轮 UNVERIFIED**：未在时间盒内为本两支搭 ForgeGradle/ModLauncher 的 AutoClient harness；修复本身与已在真 Forge 客户端验证的 1.20.6-Forge（482698c）同源，并由 `NetworkChannelOrderTest`+`ChatAuthResultAcceptanceTest`（直接驱动 `ClientState.onServerFrame`）+ raw 回归覆盖。**需后续用真 1.21.1/1.20.2 Forge 客户端复测**：配置阶段通道协商不再 `mismatched mod channel list`、chat `/register`/`/login`/`/l` 后 `AUTHENTICATED`/锁释放/W 可动、request-based GUI 仍匹配 pending。
   - 本轮未重跑 primary 31/31、69-zh、73/76/81/82、raw89 全组、lockdown、timeout 等（沿用上轮结论；本轮只跑上述关键回归）。

---

## 8. task-198：MoveGuard A 初次提交（2026-12-26；gate 误置 shouldDropOutbound，已由 task-203 更正）

- 依据：sec-auditor task-194 `REPORT-ADDENDUM14-forge-moveguard.md`（A 风险）：`ServerGamePacketListenerImplMixin` 的 `handleMovePlayer` `@Inject(HEAD)` 在 vanilla `PacketUtils.ensureRunningOnSameThread(...)` **之前**运行于 Netty 线程；旧 `ForgeIsolationGuard.handleLockedMove` 在该线程上直接 `setYRot/setXRot`（look-only）或 `snap()` → `connection.teleport(...)`+`setDeltaMovement/setOnGround`（moved），与 server 线程 relock teleport 并发对 `++awaitingTeleport` 的 lost update → 两个相同 position id → 真实客户端 `Invalid move player packet received` 被踢（与 Neo 1.20.6 task-167 / 1.21.1 task-178 / 20.1 task-182 同源）。
- 修复：
  - 新增 `io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy`：`decide(locked, onServerThread)` → `PASS`（unlocked）/ `DEFER_TO_SERVER_THREAD`（locked+非 server 线程）/ `HANDLE_NOW`（locked+server 线程）；`shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`。
  - `ForgeIsolationGuard.handleLockedMove()` 在读取 lock 后、任何 player state 变更前：`onServerThread = player.getServer()!=null && player.getServer().isSameThread(); if (MoveGuardPolicy.decide(rm.isLocked(id), onServerThread) != MoveGuardPolicy.Decision.HANDLE_NOW) return false;`。**Netty 线程只 return：不 cancel、不 teleport、不改 yaw/pitch/delta/onGround/anchor，连 look-only 的 setYRot/setXRot 也不在 Netty 做**；vanilla `ensureRunningOnSameThread` 把 `handleMovePlayer` 重派到 server 线程后 HEAD 再次进入，locked 才 cancel+snap，look-only 交 vanilla 应用 rotation。未改 movedBeyond 语义（B：仅 moved 才 snap；unchanged position 仍 cancel 但 rotation 保留）。
  - 审查其它 HEAD 注入：`shouldHandleMessage`→`onDeniedPacket`→`schedule`（`server.execute`）已 defer；`handleTeleportToEntityPacket`/`handleCustomCommandSuggestions` 仅 cancel、不 teleport/不改状态；`handleClientInformation` TAIL 在 server 线程（ensure 之后）；无其它 Netty teleport。
- 测试：新增 `MoveGuardPolicyTest` **3 tests**（线程矩阵：locked+netty→DEFER（不 cancel/snap）、locked+server→HANDLE_NOW、unlocked→PASS；`shouldCancelAndSnap` 仅 hasPosition+moved；`IsolationPolicy.movedBeyond` void eps 1e-4 / lockdown 0.001 三轴边界）。**47 tests（14 类）PASS**（44+3）。
- 构建/产物：`./gradlew clean build --no-daemon`（JDK17 / Gradle 8.8）→ `BUILD SUCCESSFUL in 1m41s`；jar **21,647,130 B**，SHA-256 **`503724cb83731bba552d23774466950b810db3c94e248ba7e09aeaf900e79b73`**（覆盖 B2BD2182…（task-184））。
- raw 关键回归（新 jar、fresh world）：raw69 **28/28**、raw91 meta **7/7**、full **23/23**、command main **26/26** — 全部 PASS（结果/日志见 `docs/evidence/moveguard-task198/` 与 scratch）。
- 真实 Forge 客户端 moved+并发 relock 回归（新 jar；task-193 的 `clientprobe` harness 新增 `moveguard` 场景）：**12/12 PASS** —— 锁定 void 中强制发送 `ServerboundMovePlayerPacket.PosRot`×12（anchor+2.5,+1.5）→ 无断开、位置回锚 **dev=0.0000**、look **yaw=37.0/pitch=-15.0 保留**（look-only/PosRot 的 look 不重置）；register→overworld；**3 轮**「W 移动中（第 10 tick）发 `/logout`，随后 15 tick 连续强制 PosRot（overworld 坐标+0.25）」→ 每轮均 **无 DisconnectedScreen / 无 Invalid move / 无 duplicate position id**（screen=null；phase CHALLENGE_READY/CHAT_MODE→chat `/login` 成功）；最终 W 30 tick **moved=9.253**。client-latest 无 `Invalid move`；server log 仅有刻意伪造大坐标触发的 vanilla `moved too quickly!` WARN（非 disconnect，harness 强制包所致）。修复后另重跑 `main` 场景 **44/44 PASS**（post-fix）。
- 未验/限制沿用 §9.6 / §7.6：生产 SRG/正式启动器加载生产 jar（真客户端为 dev runClient）；交互锁 mixin 攻击/挖掘/放置/使用逐键；GUI 真实坐标点击；双人真客户端；其它 locale/分辨率；OS 物理键鼠。1.20.6/1.20.2 的 task-157/task-193 全量场景为修复前通过；修复后已重跑 main（44/44）+ 新增 moveguard（12/12）+ raw 关键回归。
- 证据：`docs/evidence/moveguard-task198/`（moveguard harness、post-fix main harness、client-latest、raw runner 日志、jar sha）；scratch `impl-1206-forge\clientprobe\logs\client-moveguard-harness.log`、`client-main198-harness.log`、`impl-1202-forge\clientprobe\logs\...`、`final198\`、`task198-raw-*-runner.log`、`impl-1206-forge\task198-build-1.20.2-Forge.log`。

### task-203 返工更正（2026-12-26；gate 修复，后由 task-216 加 meta pre-clear）

> **更正声明**：sec-auditor 10:40 复核发现 task-198 的 `onServerThread` / `MoveGuardPolicy.decide(...) != HANDLE_NOW` gate 被误放入 **`shouldDropOutbound`（出站过滤）** 而非 `handleLockedMove`：当时 `handleLockedMove` 仍直接 `rm.isLocked(id)`→读 yaw/pitch→`onLookPacket`/`setYRot`/`setXRot`→`movedBeyond`→`snap()→connection.teleport`，**A 仍 OPEN**；真客户端 `moveguard` 12/12 PASS 是 timing-dependent，不能清 A。**已返工，以下为当前最终状态；上文 task-198 的 gate 位置、旧 HEAD/jar/测试数作废（保留历史）。**

- **正确位置（gate 在 `handleLockedMove` 开头）**：`ForgeIsolationGuard.handleLockedMove()` 在 `rm`/null 检查后、`rm.isLocked(id)` 与任何 `setYRot/setXRot/onLookPacket/movedBeyond/snap/teleport` 之前：
  `UUID id = player.getUUID(); boolean onServerThread = player.getServer()!=null && player.getServer().isSameThread(); if (MoveGuardPolicy.decide(rm.isLocked(id), onServerThread) != MoveGuardPolicy.Decision.HANDLE_NOW) return false;`
  → **Netty 线程只 return false（不 cancel、不 teleport、不改 yaw/pitch/delta/onGround/anchor）**；vanilla `ensureRunningOnSameThread` 重派到 server 线程后 HEAD 再入 → locked 才 cancel+snap，look-only 交 vanilla；unlocked PASS。`shouldDropOutbound` 已还原原逻辑（不再含 `MoveGuardPolicy`/`onServerThread`）。
- **静态顺序测试**：`MoveGuardPolicyTest` 新增第 4 test `gateIsInHandleLockedMoveBeforeAnyStateChangeAndNotOnlyInOutboundFilter`（读 `ForgeIsolationGuard.java` 源码）：断言 `shouldDropOutbound` 无 gate；`handleLockedMove` 内 `isSameThread()`/`onServerThread` 与 `MoveGuardPolicy.decide(...)` 位于 `onLookPacket(`/`setYRot(`/`setXRot(`/`snap(`/`teleport(`/`movedBeyond(`/`hasPosition` 分支之前，且含 `HANDLE_NOW` + `return false`。**48 tests（14 类）PASS**（47+1 / 55+1）。
- **构建/产物**：`gradlew clean build --no-daemon` → `BUILD SUCCESSFUL in 1m1s`；jar **21,647,132 B**，SHA-256 **`70948fbc935567027960b1a8b49d87e75413d6e16bba336a6f13bba5cd9dc4c5`**（新 HEAD 见文首/README；覆盖 task-198 旧 jar）。
- **raw 关键回归（新 jar，fresh world）**：raw69 **28/28**、raw91 meta **7/7**、full **23/23**、command main **26/26** — 全 PASS。
- **真客户端复测（新 jar；task-198 的 `moveguard` + `main` 重跑）**：**moveguard 12/12 PASS + main 44/44 PASS**。moveguard 关键：锁定强制 PosRot×12 → 回锚 **dev=0.0000**、look **yaw37/pitch-15 保留**；3 轮 W 移动中 `/logout`+连续 PosRot → 无 DisconnectedScreen、无 `Invalid move player packet received`/duplicate id、`/login` 成功；最终 W **moved=2.372**（>0.3）。client-latest 无 Invalid move/duplicate；server 日志 `moved too quickly!` **5 次**（1.20.6 gate 位置正确后为 0；1.20.2 仍 5 次，系 harness 刻意伪造大坐标造成 vanilla WARN，无 Invalid move/kick、无 DisconnectedScreen）。**1.20.6：此前 task-198 误置版同场景曾出现 5 次 `moved too quickly!` WARN，正是 Netty 线程先于 ensure 处理的特征；修正后 0 次。**
- **1.21.1-Forge 未改**（task-198 起 gate 即在 `handleLockedMove` 正确位置；保持 `4969409` / `16840fe5…` / 47 tests）。
- **证据**：`docs/evidence/moveguard-task203/`（moveguard+main harness、client-latest、build log、raw runner、jar sha、server warn 摘要）；scratch `clientprobe\logs\client-moveguard203-*`、`client-main203-*`、`task203-raw-*-runner.log`、`task203-build-*-Forge.log`、`clientprobe-server-203.log`。

### task-216：join-time 预置 meta pre-clear 兜底（2026-12-26，当前最终）

- 背景：本支无 `INFO_BUFFER`/metadata capture（1.20.2/1.20.6 均 `captureInfo` 0 处），认证后 `ForgeBridge.metadataRestore(UUID)` 只发一次 create/add；join 后 RCON 创建 meta 15/15 PASS。但 **join 前已存在 team/objective/sidebar/bossbar**（fresh 世界在客户端 join 前预置）真客户端未覆盖 → sec-auditor task-204 §6 风险：若客户端在该情形已持有对象/再次 ADD 会 already exists。task-205 在 1.21.1 用 pre-clear 修复后，本任务给 1.20.2/1.20.6 加同款兜底（P2/可能 P1）。
- 修复：`ForgeBridge.metadataRestore` 在其 `runOnMain` 的 try 开头调用新增私有 **`clearClientMetadata(ServerPlayer p)`**（同步、仅 metadata）：按 server scoreboard 对客户端已有 team → `createRemovePacket(team)`、objective → `ClientboundSetScorePacket(Method.REMOVE, owner, obj, 0)`（1.20.2）/ `ClientboundResetScorePacket`（1.20.6）+ `ClientboundSetObjectivePacket(METHOD_REMOVE)`、全部 `DisplaySlot` → `ClientboundSetDisplayObjectivePacket(slot, null)`；对本玩家 viewer 的 BossBar → `createRemovePacket(bar.getId())`。**随后**才发原 metadataRestore 内容（player list 初始化、permission、team `createAddOrModifyPacket(team,true)`、objective `getStartTrackingPackets`（ADD）、display 设置、bossbar `createAddPacket`、Tab header/footer）→ restore 幂等，覆盖 join 前预置/任何已持有对象。`clearClientMetadata` **不动** player list/Tab、不 beginMetadataSync、不改 server 状态；原 `metadataClear(UUID)`（/logout 清 player list+Tab+metadata）保持原样未改；locked 隐藏/auth 恢复/logout 清/login 复全保留。
- 测试：新增 `MetadataRestoreOrderTest` **2 tests**（读 `ForgeBridge.java` 源码 pin）：① `metadataRestore` 内 `clearClientMetadata(p)` 在 team create / objective start-tracking ADD / bossbar add 之前且各恰 1 处；player-list/permission/Tab 恢复仍在 clear 之后；helper 含 team remove、objective METHOD_REMOVE、score clear（1.20.2 SetScorePacket.REMOVE / 1.20.6 ResetScorePacket）、display null、bossbar remove。② helper metadata-only（无 PlayerInfoRemove/TabList/beginMetadataSync）；`metadataClear`（/logout）仍含 player-list remove/team remove/METHOD_REMOVE/bossbar remove/Tab 清空。**50 tests（15 类）PASS**（48+2 / 56+2）。
- 构建/产物：`gradlew clean build --no-daemon` → 1m32s；jar **21,647,663 B**，SHA-256 **`75c4d4c535a0b9cb46e55e3d70ee13e3084cc3025dcb6d8044a76b60c870f5c6`**（覆盖 70948fbc…（task-203）；新 HEAD 见 README/CONTRACT/提交）。
- raw 关键回归（新 jar，fresh world）：raw69 **28/28**、raw91 meta **7/7**、full **23/23**、command main **26/26** — 全 PASS。
- **真客户端**（新 jar；harness scratch `clientprobe`，新 `metapre` 场景 = join 前外部 RCON 预置 team t157team:red/objective t157obj/sidebar/bossbar t157bar + fresh 世界；日志在第 11:35–11:42 时段）：
  - **metapre**：**15/15 PASS** — 锁定隐藏 6/6（初始 sidebar=null/bossBars=0/team=null + 设置后仍 null/0/null）→ chat `/register` **不断线、无 already exists/Network Protocol Error** → sidebar=t157obj/bossBars=1/team=t157team → `/logout` 全清（null/0/null）→ `/login` 全恢复。
  - **meta**（join 后 RCON 创建，fresh 世界）：**15/15 PASS**（同前，不回归）。
  - **main**：**44/44 PASS**（默认 void/9 键 maxDev 0.00/look/RCON tp/register→AUTHENTICATED+moved 6.216/logout/错密→DisconnectedScreen，不回归）。
- 1.20.4-Forge：静态同结构（`metadataRestore` L444，无 `clearClientMetadata` pre-clear、无 INFO_BUFFER）→ 同样 join-time 预置 gap，已报 lead+impl-1204-forge（本任务未改）。
- 证据：`docs/evidence/meta-restore-task216/`（metapre/meta/main harness、raw runner、build log、jar sha）；scratch `impl-1202-forge\clientprobe`、`impl-1206-forge\clientprobe`（harness metapre + 修复源同步）。
