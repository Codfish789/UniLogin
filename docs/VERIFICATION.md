# UniLogin — 1.20.2-Fabric 验证记录（VERIFICATION）

> 分支：`1.20.2-Fabric`（独立 orphan，无共享提交历史）；作者/提交者 `Codfish789 <codfish@codfish.top>`。
> 本文件只记录 **1.20.2-Fabric 真实执行** 的构建、测试与真服务端 raw E2E 证据；1.20.1-Fabric 的证据（jar `0b01bf92…`、真客户端 task-87/91 等）仅作为移植参考，不冒充 1.20.2 实测。所有测试账号为一次性随机名，测试库/世界/日志均在 scratch `D:\Project\UniLogin-scratch\impl-1202-fabric\`，不入库。

## 1. 版本与工具链（实查）

| 项 | 值 |
| --- | --- |
| Minecraft | 1.20.2（协议 **764**，dataVersion 3578） |
| Fabric Loader / Fabric API | 0.16.14 / **0.91.6+1.20.2**（Fabric API metadata 实查最新 1.20.2 版本；运行时使用 `fabric-api-0.91.6+1.20.2.jar`） |
| Yarn mappings | `1.20.2+build.4`（`net.fabricmc:yarn:1.20.2+build.4:v2`） |
| Loom / Gradle / JDK | 1.7.4 / 8.8 wrapper / JDK 17（toolchain 17，class major **61**） |
| 构建 | `./gradlew clean build`（Windows `.\gradlew.bat clean build`） |
| 产物 | `build/libs/UniLogin-1.0.0-1.20.2-Fabric.jar`（唯一 Universal Jar） |
| 真服务端 | Fabric Installer 2.0.1 `server -mcversion 1.20.2 -loader 0.16.14` 生成；`server.jar` 1.20.2；`mods/`：`fabric-api-0.91.6+1.20.2.jar` + 本 jar；专用 scratch 服 `impl-1202-fabric\server`（port 25812，RCON 25813），flat 世界、peaceful、view/sim=4，fresh `config/unilogin` 默认 `isolationMode=void` |

## 2. 最终产物与测试

- **最终 jar**：`build/libs/UniLogin-1.0.0-1.20.2-Fabric.jar`，**21,799,464 bytes**，sha256 **`fe47aa4f4065bd75fd8c42a7a133f036c6ec355d9525eee79519271a459cc330`**，mtime 2026-12-26 03:19:49；快照 `impl-1202-fabric\artifacts\UniLogin-1.0.0-1.20.2-Fabric-fe47aa4f.jar`。
- **clean build**：`BUILD SUCCESSFUL`（compileJava/processResources/jar/remapJar/test 全执行）。
- **测试**：**82 tests / 0 failures / 0 errors / 13 个测试类**（`TEST-*.xml`）：`ProtocolVectorsTest 9, SecurityKATTest 6, NonceLedgerTest 5, ConfigAndUtilTest 10, DatabaseTest 11, I18nAuditApiTest 8, ApiSignatureTest 4, ClientResetPolicyTest 4, RestoreCodecTest 3, ClientViewPolicyTest 7, ReminderStyleTest 6, IsolationPolicyTest 6, IsolationSecurityPolicyTest 3`。全部为 1.20.1→1.20.2 移植时保留并重跑的纯 JVM 测试；`IsolationSecurityPolicyTest` 已同步 1.20.2 名称（`CommonPingS2CPacket`/`CommonPongC2SPacket`/`ClientOptionsC2SPacket`，41 deny / 7 allow；pre-void 列表移除合并后的 `PlayerSpawn`、改 `CommonPing`）。
- **jar 结构/元数据**：`fabric.mod.json` → `minecraft: "~1.20.2"`, loader `>=0.15.0`, java `>=17`, fabric-api `*`；mixins：`unilogin.mixins.json`（`PlayerManagerMixin`, `ServerCommonNetworkHandlerMixin`, `ServerLoginNetworkHandlerMixin`, `ServerPlayNetworkHandlerMixin`）+ `unilogin.client.mixins.json`（`ClientPlayerEntityMixin`, `ClientPlayerInteractionManagerMixin`, `MinecraftClientMixin`）；refmap `UniLogin-1.0.0-1.20.2-Fabric-refmap.json` 已核对全部目标映射（见 §3）；jar 3317 class；数据包仅 `data/unilogin/dimension/void.json` + `dimension_type/void.json`（无 Java 维度注册）；i18n 10 语种 167 keys 未改（`I18nAuditApiTest` 通过）。
- **静态/设计继承**：actionbar/10 语种/迟到 `ClientOptions` 三件套、默认 void/纯 datapack、C2S 拦截、player_info/Team/Scoreboard/BossBar/聊天/join-leave 隐藏、auth 全量恢复、`/logout` 主动清除、别名、三错踢等实现均从 1.20.1-Fabric 最终源码（HEAD `49cd4af`；代码 `bbc946f`+`f3976b5`+`742bbb1`+`810d6c2`）移植并按 1.20.2 真实类/方法适配；未 merge/rebase/cherry-pick 1.20.1 历史。

## 3. 1.20.2 适配点（实查 Yarn/javap 与编译/运行结果）

1. **networking 公共父类拆分**：1.20.2 中 `sendPacket`、`onPong`、`onResourcePackStatus` 在 `ServerCommonNetworkHandler`（不在 `ServerPlayNetworkHandler`）。新增 **`ServerCommonNetworkHandlerMixin`** 承接出站过滤（PlayerList/PlayerRemove 仅自己、locked info 丢弃、join/leave GameMessage、pre-void 51 类过滤、kick drain 抑制 Respawn）及 `onPong`/`onResourcePackStatus` deny；`onClientOptions`（原 `onClientSettings`）仍在 `ServerPlayNetworkHandler`，在 play mixin 中 TAIL 调 `s.onClientLocale(player, packet.options().language())`。refmap 核对：`sendPacket→class_8609.method_14364(class_2596)V`、`onPong→class_8609.method_52394(class_6374)V`、`onResourcePackStatus→class_8609.method_52395(class_2856)V`、`onClientOptions→class_3244.method_12069(class_2803)V`。
2. **登录状态机/同名顶号**：1.20.2 无 `acceptPlayer`；`onHello`（离线）与在线模式认证回调均调用 `ServerLoginNetworkHandler.startVerify(GameProfile)`，其中调用 `PlayerManager.disconnectDuplicateLogins(profile)`。`ServerLoginNetworkHandlerMixin` 改为 `@Inject(method="startVerify", HEAD, cancellable)` → `rejectDuplicateLogin(connection, incoming, server)` 仅拒绝新连接，旧会话保留（refmap：`startVerify→class_3248.method_52417(class_7439)V`）。
3. **PlayerManager 签名**：`onPlayerConnect(ClientConnection, ServerPlayerEntity, ConnectedClientData)`；`PlayerManagerMixin` 补第三参（既有 `rejectDuplicateConnection` 第二层 guard）。
4. **Scoreboard**：1.20.2 使用 `ScoreboardDisplaySlot` 枚举（19 值）替代 int 槽位；恢复用 `ScoreboardDisplaySlot.values()` 遍历 `getObjectiveForSlot(slot)`、`ScoreboardDisplayS2CPacket(slot, null)`；`TeamS2CPacket.updateRemovedTeam`, `ScoreboardPlayerUpdateS2CPacket(UpdateMode.REMOVE,…)`, `ScoreboardObjectiveUpdateS2CPacket(…, REMOVE_MODE)` 不变。
5. **NBT**：`NbtIo.read(DataInputStream)` → `NbtIo.readCompound(DataInput)`；`NbtIo.write(NbtCompound, DataOutput)` 不变。
6. **包类改名/移动**：`ClientSettingsC2SPacket`→`c2s.common.ClientOptionsC2SPacket`；`PlayPongC2SPacket`→`c2s.common.CommonPongC2SPacket`；`ResourcePackStatusC2SPacket`→`c2s.common.ResourcePackStatusC2SPacket`；`PlayPingS2CPacket`→`s2c.common.CommonPingS2CPacket`；`PlayerSpawnS2CPacket` 并入 `EntitySpawnS2CPacket`（pre-void 运行时集 52→**51** 类）；`ChunkBatchStart/Finished` 对应 1.20.2 `StartChunkSendS2CPacket`/`ChunkSentS2CPacket`（chunk 分批流控）。
7. **客户端冻结**：1.20.2 `ClientPlayerEntity.tickMovement()` 仍调用 `Input.tick(ZF)V`（javap offset 146），`ClientPlayerEntityMixin` 的 HEAD + **INVOKE `Input.tick(ZF)V` shift=AFTER** + TAIL 清 input/velocity/fall/潜行/疾跑 原样适用；refmap：`Input.tick(ZF)V→class_744.method_3129(ZF)V`、`tickMovement→class_746.method_6007()V`；其余客户端 mixin 目标均编译/映射成功（8+4 refmap keys）。
8. **踢出 drain**：1.20.2 跨维度恢复（`restoreFromVoid`）会发 `Respawn/PositionLook/ChunkData`，客户端随之回 `TeleportConfirm`；若同 tick 立即 `disconnect` 会 RST 丢 Kick。修复：`isolationVoidDisconnecting` 期间 pre-void 过滤继续生效且额外抑制 `PlayerRespawnS2CPacket`（ClearTitle/Overlay 仍交付），并延迟一个 `server.execute` task 发送 1.20.2 common `DisconnectS2CPacket`；raw69 两次独立运行均稳定收到 `kick_disconnect` 且 28/28。
9. **真服务端/raw 适配**：1.20.2 引入 Configuration 阶段：`minecraft-protocol 1.68.0` 支持 1.20.2，但 raw 客户端需在 configuration 状态响应 `ping`（发送 `pong`）；E2E harness `cross-e2e\client\node_modules\minecraft-protocol\src\client\play.js` 增补“configuration ping→pong”（测试 harness，scratch 修改）。raw 库不能解码 1.20.2 `map_chunk`；raw76 增加 `chunk_batch_finished→chunk_batch_received` 流控 ack 并只统计 batch-start 作为 void chunk 交付信号；chunk 过滤正确性由服务端 opt-in 诊断（`-Dunilogin.debug.outbound=true`，生产默认静默）另行证明（§4.2）。raw 脚本副本位于 `impl-1202-fabric\raw\*-1202.js`，仅改 `version:'1.20.2'`、默认端口 25812、上述 ack 及 raw76 的 chunk 统计口径；原始 1.20.1 脚本未改。

## 4. 真实 1.20.2 Fabric 专用服 raw E2E（总览）

Evidence 根：`D:\Project\UniLogin-scratch\impl-1202-fabric\logs\`；服务端 stdout/stderr 在 `logs\server-stdout.log` / `server-stderr.log`；客户端命令/结果在各 run 目录。**最终 jar `fe47aa4f…`** 上复跑：`final2-full`、`final2-raw76`、`final2-raw91`。其余最终口径运行在 `d2d03a07…`（仅比 `fe47aa4f` 少纯策略表名称同步/注释/测试改动；服务端有效过滤类与逻辑逐字节相同）与 `0aa3fa81…`（更早的 raw69/70 适配前）完成；下表逐项注明。

| 场景 | 证据目录（`impl-1202-fabric\logs\`） | 结果 |
| --- | --- | --- |
| raw full（协议 764 raw no-hello 全流程 23 检查） | `final2-full`（`fe47aa4f`）；`final-e2e-full`（`d2d03a07`） | **23/23 PASS** |
| command main（无 Mod 聊天命令路径 26 检查） | `final-e2e-main`（`d2d03a07`） | **26/26 PASS** |
| command fail3（`/login` 三次错密） | `final-e2e-fail3`（`authTimeoutSeconds` 无关；after 3rd failure） | **7/8** — 7 项适用检查全 PASS：3 次失败反馈 `Incorrect password.`、第 3 次 `disconnected=true`、本地化 disconnect reason `Too many failed password attempts. Connection closed.`、无占位符；**唯一 FAIL 是 raw no-ClientHello 客户端仍断言自定义 KICK 帧（0x05/25）**：协议规定 `s.hello=false` 走本地化 Disconnect（第二项 `KICK 帧或 server disconnect` 已 PASS），非产品缺陷；有 hello 的 KICK 帧路径由 raw full/raw76 覆盖 |
| command timeout（`authTimeoutSeconds=10`，仅初始 guide 后等待） | `final-e2e-timeout` | **3/4** — 9999ms 精确断开、reason `Login timed out (10s). Please reconnect and log in.`、无占位符 PASS；**唯一 FAIL 同上：no-ClientHello 自定义 KICK(26) 帧断言不适用**（第二项 `disconnected || kicked26` PASS） |
| raw69（no-hello 三错踢/actionbar/attempts/清空） | `final-raw69`（`d2d03a07`）；`raw69-clean-run1/2`（clean-kick 迭代）；`raw69-run`（旧复现） | **28/28 PASS**（最终 jar 同逻辑；clean drain 后连续两次稳定含 `kick_disconnect`） |
| raw69-zh（迟到 zh_cn 三件套 + 错密/重连） | `final-raw69-zh` | **27/27 PASS** |
| raw73（默认 void/网格/即时回锚/look 保持/`/register` 回原位/`/logout` 再冻/`/login` 回 moved 位置） | `final-raw73` | **16/16 PASS** |
| raw76（join 0 泄漏 + spectate/C2S deny + 重连） | `final2-raw76`（`fe47aa4f`）；`final-raw76`、`raw76-final`（`d2d03a07`） | **17/17 PASS**（chunk 口径见 §4.2） |
| raw81（同名/大小写/UUID 顶号 + 别名 `/l /reg /cp /ul`） | `final-raw81` | **16/16 PASS** |
| raw82（player_info 仅自己/隐藏/`/register` 恢复/`/logout` 再隐/再 login 恢复） | `final-raw82` | **8/8 PASS** |
| raw91（RCON 建 team/objective sidebar/BossBar `@a`；有状态生命周期） | `final2-raw91`（`fe47aa4f`）；`final-raw91`（`d2d03a07`） | **7/7 PASS**（见 §4.3） |
| explicit lockdown — raw38 `display=chat` | `lockdown-chat-run`（`isolationMode=lockdown, chatReminderDisplay=chat, interval=10`，经 reload 生效） | **13/13 PASS** |
| explicit lockdown — raw69 zero（`interval=0`） | `zero69-1202-20261225191219` | **7/7 PASS**（仅单条初始 guide；无 title/subtitle/actionbar；late zh/en 不误发；注册/登出仍无提醒） |
| 1.20.2 真实客户端（位移/视觉/Tab/Team/BossBar 实机） | — | **UNVERIFIED（本轮未测）** |

### 4.1 安全专项细节（raw76 / 81 / 82 / 91）

- **raw76（17/17）**：新玩家 A：`loginDim=minecraft:overworld`；void respawn 前 `overworldSpawnsBeforeVoid=0, overworldPositionsBeforeVoid=0, overworldRespawnsBeforeVoid=0, totalPositionsBeforeVoid=0`；void 后 `voidChunksAfterVoid=125`（batch-start 计数，含 ack 后 server 继续送出 void 批次）、title `[ Register ]`、actionbar `Time left: 58s · Attempts left: 3`、单条 guide；`spectate(B UUID)` 单发 + 30 连发/40ms 全程 0 overworld spawn/position/respawn、仍 void；abilities/query_block_nbt/query_entity_nbt/recipe_book/advancement_tab/pong/steer_boat/arm_animation 等 C2S 全拒且不漏不踢；`/register` 回 overworld 原位/gm0、清空+绿字；认证后可动；`/logout` 回 void 固定；`/login` 回 moved 位置。已注册重连 A2：void respawn 前 spawns/positions/respawns 均 0；void 后 125 batch-start、`[ Login ]`+actionbar。
- **Chunk 过滤实证（§4.2，服务端诊断，最终 jar）**：`acktest.js`（raw 1.20.2 客户端按 vanilla 发 `chunk_batch_received`）产生 `logs\diag-chunk-summary.txt`（由 `logs\diag-chunk-stdout.log` 提取）：`[UniLogin][diag] ChunkData ... dim=minecraft:overworld locked=true preFilter=true` **44 次**（全部被 pre-void 过滤丢弃）→ 传送到 void 后 `ChunkData ... dim=unilogin:void locked=true preFilter=false` **109 次**（全部放行；与 1.20.1 的 109 void chunks 一致）；旧日志另见 prevoid `BatchStart/ChunkData/BatchFinished` 9 个 initial overworld chunks `preFilter=true`。这同时确认 1.20.2 **真实客户端（会自动 ack）会收到 void 区块**；raw 库无法解码 `map_chunk` 是 harness 限制。
- **raw81（16/16）**：旧 void/认证会话在线时同名新连接（exact 与大小写变体）仅新连接被拒（`rejectDuplicateLogin` 在 `startVerify` HEAD 先于 `disconnectDuplicateLogins`），旧会话保持、仍可操作/移动；关闭旧会话后同名重连正常；别名 locked `/l` usage、`/cp` `/ul` gate、`/reg` 注册、`/l` 登录、`/cp` 改密、`/ul` 非 OP help 全通过。
- **raw82（8/8）**：locked void A 的 `player_info` 仅自己（无 B/C/D 条目）；C 加入/离开 A 无 player_info/joined/left 消息；`/register` 后收到全量 `player_info` 含 B；`/logout` 后收到 `player_remove` 移除 B，新 D 加入不泄漏；`/login` 再收到全量 `player_info` 含 B。Team/BossBar/Scoreboard 走 raw91。
- **raw91（7/7，RCON + raw）**：setup `team add t91team`/`team modify color red`/`team join B`、`scoreboard objectives add t91obj dummy`/`players set B 7`/`setdisplay sidebar`、`bossbar add t91:bar`/`set color red`/`set players @a`/`visible true`。① locked 初始 team/obj/display/score/boss_bar 包均 0；② `/register` auth 收到 team add(mode0)、objective add、sidebar display、score B=7、BossBar add UUID `fd42389c…`；③ `/logout` 收到 team remove(mode1)、objective remove(action1)、display clear(pos1 name'')、score remove(action1)、BossBar remove(action1 同 UUID)；④ locked 后 B 改 score 9/bossbar color/team color → A 无新包（计数不变）；⑤ `/login` 恢复 team/obj/display/score B=9/BossBar add 同 UUID；⑥ 二次 `/logout` 再清；⑦ 二次 `/login` 再恢复。
- **raw69 三错踢（28/28）**：3 次错密 attempts 3→2→1 即时 actionbar、标题/副标题保持、Challenge 轮换；第 3 次 `kick_disconnect` reason `Too many failed password attempts. Connection closed.` + `ClearTitle`+空 actionbar；重连 Login 状态、`/login` 清空+绿字、重连后无重复 title/actionbar。
- **raw69-zh（27/27）**：late `ClientOptions`（zh_cn）刷新 title/subtitle/actionbar 三件套、无重复 guide、attempts/秒数保持；英文/中文切换与重连清空。

## 5. 标准逐项对照（task-114 / RETROFIT_CHECKLIST）

| 标准 | 1.20.2 状态与证据 |
| --- | --- |
| actionbar + 10 语种 167 keys、subtitle 仅命令、真实 attempts 3→2→1、迟到 ClientSettings 三件套、nohello、display=chat/interval=0 | 代码/资源完整移植（i18n 167 keys 未改，`I18nAuditApiTest` 8/8）；raw69 28/28（nohello actionbar/attempts/清空）、raw69-zh 27/27（迟到 locale 三件套/attempts 保持）、raw38 `--expect chat` 13/13、zero 7/7（interval=0 仅 guide、不误发）、raw full 23/23、raw73 title/subtitle/actionbar in void — **PASS（raw）**；1.20.2 真客户端视觉 **UNVERIFIED** |
| 默认 void + 纯 datapack + SPECTATOR + 固定点/网格 + 完全锁移动（服务端无节流立即回锚、每 tick 拉回、look 保持）+ 客户端 Input.tick AFTER+TAIL | `data/unilogin/dimension/void.json` + `dimension_type/void.json` 仅纯 JSON；`IsolationPolicyTest` 6/6；raw73 16/16（默认 void/grid/y100/即时回锚/look 保持/`/tp` 或大位移拉回/重连回原位/`/logout` 再冻/`/login` 回 moved）；raw76 17/17；**1.20.2 真客户端本地位移验证 UNVERIFIED（1.20.1 为 47/47）** |
| C2S allowlist/deny（spectate + 移动/世界读/交互/创造/查询等） | 41 deny/7 allow 纯表+测试；Play mixin 43 注入 + Common mixin 3 注入；refmap 全映射；raw76 spectate 单发/30 连发 + abilities/query×2/recipe/advancement/pong/boat/handswing 全拒 0 泄漏；raw81 comments/commands gate — **PASS（raw）** |
| join→void 前 0 overworld 泄漏（新玩家+重连） | raw76 spawns/positions/respawns 0；服务端 diag 44 次 prevoid `ChunkData` `preFilter=true` 全丢；void 后 109 次 `preFilter=false`；`JoinGame` 仍带 overworld 维度名（无数据） — **PASS（raw+diag）** |
| 同名/大小写/同 UUID 前置 dup（旧会话保留）；正常重连不误伤 | `ServerLoginNetworkHandlerMixin.startVerify` HEAD + `PlayerManagerMixin` 第二层；raw81 16/16 — **PASS** |
| player_info 仅自己 + Team/Scoreboard/BossBar/chat/join-leave/Tab header/death 隐藏；初始 0 meta；auth 全量恢复；`/logout` 主动清除；再 login 恢复；反复 | raw82 8/8；raw91 7/7（含 BossBar add/remove 同 UUID、score/objective/display/team clear、locked 新包过滤、二次循环）；`clearScoreboardTeamBossBarForLocked` 使用 `ScoreboardDisplaySlot.values()` — **PASS（raw）** |
| 命令别名 `/l /reg /cp /ul` 启动后注册、locked gate/权限 | raw81 16/16 — **PASS** |
| 三错踢 KICK25/disconnect + ClearTitle/空 actionbar；超时踢；无 hello 本地化 | raw69 28/28（`kick_disconnect` + clears；重复稳定）；fail3 7/8、timeout 3/4：全部适用检查 PASS（唯一不适用为 nohello 自定义 KICK 帧断言） — **PASS（适用项）** |
| 完整工程/交付 | README/CONTRACT/VERIFICATION/UX_STANDARD（与 main 最新逐字节一致）/LICENSE（与 main 一致）/contracts 副本（与 main 逐字节一致）/Gradle wrapper/clean build/唯一 jar 名 — 见 §6 |
| 显式 lockdown 回归 | raw38 chat 13/13 + zero 7/7（`isolationMode=lockdown` 经 reload/服务端配置真实生效）— **PASS（这两项）**；lockdown 下完整全量未另跑 |
| 真 1.20.2 客户端 | **UNVERIFIED**：无 1.20.2 Minecraft 客户端环境；`ClientPlayerEntityMixin` 等客户端类已按 1.20.2 编译、refmap 正确；1.20.1 真客户端 task-87 `p8-void-freeze` 47/47 与 task-91 `p8-tab` 19/19 仅为 1.20.1 证据，需 client-e2e 对 1.20.2 实机补测 |

## 6. 工程/文档与来源

- 来源：1.20.1-Fabric 最终 HEAD `49cd4af`（代码 `bbc946f` task-91、`f3976b5` task-87、`742bbb1` task-76/81/82、`810d6c2` 主体；jar `0b01bf92…`，82 tests）。本分支在独立 orphan worktree `D:\Project\UniLogin-worktrees\1.20.2-Fabric` 重新初始化并一次性提交；**未 merge/rebase/cherry-pick** 任何 1.20.1 历史，1.20.1 worktree 未修改。
- 文档：`README.md`/`CONTRACT.md` 版本改为 1.20.2；`docs/UX_STANDARD.md` 复制自 main 最新（`274A229F…`）；`docs/contracts/*.md`、`docs/acceptance/FIRST_BATCH.md` 复制自 main；`LICENSE` 与 main 逐字节一致；`docs/VERIFICATION.md` 为本文件（1.20.2 实跑记录，不把 1.20.1 证据冒充 1.20.2）。
- 契约：协议/封套/DB schema/API/i18n keys 均未改（`docs/contracts` 与 main 一致；82 tests 全过）；未发现需偏离契约之处。

## 7. 未验证项 / 已知边界 / 残余风险

1. **真实 1.20.2 客户端全部实机项 UNVERIFIED**：客户端移动冻结（需按住 W/A/S/D/SPACE/SHIFT/冲刺/飞行确认真实 `getX/Y/Z` 0 位移）、look、void 视觉、title/subtitle/actionbar 像素宽度/颜色/10 语种字形、GUI、Tab/Team/Scoreboard/BossBar 实机渲染、auth 恢复/logout 清除客户端模型。代码/refmap/raw 已就绪，待 client-e2e 后续用真实 1.20.2 客户端验证（1.20.1 参考：p8-void-freeze 47/47、p8-tab 19/19、167/167）。
2. **1.20.2 独立安全审计/red-team 未做**：sec-auditor/sec-redteam 对 1.20.1 jar `dcb59d79` 的 t76/t81/t82/lockdown 全绿不能自动等同 1.20.2；本分支 raw76/81/82/91 自测通过，但 1.20.2 特有包（Configuration 阶段、`StartChunkSend`/`ChunkSent` 流控、新 `ServerCommonNetworkHandler` 继承、`startVerify` 前置时机等）需独立复测。
3. **raw 库限制**：`minecraft-protocol 1.68.0` 对 1.20.2 `map_chunk` 无法解码 → raw76 的 chunk 断言改以 batch-start 交付 + 服务端只读诊断（§4.2）；其余包（player_info/teams/scoreboard/boss_bar/Respawn/Position/title/actionbar/chat 等）raw 解析正常。harness 修改（config ping→pong、chunk ack）仅在 scratch `impl-1202-fabric` / `cross-e2e\client`，不属产品。
4. **no-ClientHello 自定义 KICK 帧**：按协议 `s.hello=false` 不发自定义 `KICK` 帧，只发本地化 Disconnect；command-e2e 的 fail3/timeout 各 1 项 `KICK` 帧硬断言对 nohello 不适用（适用检查分别 7/7、3/3 PASS）；有 hello 的 raw full/raw76 覆盖自定义 KICK(25) 路径。
5. **显式 lockdown 全量**：仅实跑 raw38 chat 13/13 与 zero 7/7（外加 raw69 在旧 lockdown 下的早期不完整运行未计入）；lockdown 下完整的 full/command/raw69/76/81/82/91 套件未逐个跑；主验收路径为默认 void。
6. **继承边界**：`GameJoin` 仍带维度名 `minecraft:overworld`（不含坐标/世界数据）；非 join/leave 类自定义 GameMessage 未逐条过滤；非 `BossBarManager` 管理的自定义 `ServerBossBar` 不重发；显式 lockdown 不隐藏地图/Tab/信息；raw 未逐一构造全部 41 deny C2S（代表覆盖 + raw76/81/91）；跨加载器/其它 1.20.2 加载器互通未测；`CustomPayload` 锁定玩家全通道放行（其他服务端模组责任）。
7. **1.20.2 环境事实**：真服使用 flat 世界（与 1.20.1 E2E 对齐，避免 raw 大位移因普通地形碰撞被 vanilla “moved wrongly” 判回）；正常世界/其它维度配置未专门测试；`generator-settings={}` 在 1.20.2 flat 下启动有 `No key layers` 日志但仍生成 flat 世界（供 raw 测试）；生产建议使用完整 `generator-settings`。1.20.2 `PlayerManager.onPlayerConnect` 签名变化已适配并启动验证。
