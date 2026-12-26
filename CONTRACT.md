# UniLogin 分支契约声明 — 1.19.4-Forge

- 分支：`1.19.4-Forge`（orphan 独立分支，无共同历史；从 `1.20.1-Forge` 完成态做文件级 1.19.4 适配，
  并完成 main `docs/RETROFIT_CHECKLIST.md` 的 task-106 retrofit）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0；本分支
  `docs/contracts/` 7 文件与 main 该基线逐字节一致，含 `protocol-vectors.json`）
- 体验增补：`docs/UX_STANDARD.md` 为 **main 最新原样副本**（15,691 B；SHA-256
  `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`，2026-12-25 04:22 版）：
  actionbar 倒计时 + 真实 Attempts、subtitle 仅命令、10 语种 167 键；`protocol.isolationMode` 默认
  **`void`**、显式 `lockdown` 保留；未认证 SPECTATOR + 移动完全冻结；1.19.1+ 安全聊天；锁定玩家
  C2S allowlist/deny、pre-void 世界数据过滤、player_info/Team/Scoreboard/BossBar/聊天隐藏及
  auth 恢复 / `/logout` 主动清除。Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变。
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：`unilogin`
- groupId：`io.github.codfish789`
- 基础包：`io.github.codfish789.unilogin`
- API 包：`io.github.codfish789.unilogin.api`
- 协议通道：`unilogin:auth`
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`；传输封套
  `[discriminator u8 = messageType] || appFrame`
- 字节码目标：Java 17（class major 61）
- 平台：Minecraft **1.19.4** + Forge **45.2.16**（ForgeGradle 6.0.54 / Gradle wrapper 8.1.1 /
  `official` 1.19.4 mappings）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.19.4-Forge.jar`（唯一 Universal Jar，
  **21,645,090 B**，SHA-256 `5bcdaa17595b935b7a6a611f4870425921dfbc0c646b333406253b222dfaeb8e`，
  随最终代码提交 `0deae34`；**69 tests / 16 classes**）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 1.19.4 适配偏差：仅平台 API/元数据层面（`getLevel()`、`PoseStack`/`GuiComponent` 客户端渲染、
  `pack_format` 13、Forge 45.2.16 事件签名）；协议字节/Schema/API/配置键默认值不偏离基线。
  task-106 新增 3 个仅服务端 mixin（`ServerLoginPacketListenerImplMixin`、`ServerGamePacketListenerImplMixin`、
  `PlayerListMixin`；common/client 列表为空；新注入 official+SRG 双方法名 + `remap=false`，已核对 1.19.4 SRG 包）。
- 新增/修复：
  - UX_STANDARD retrofit：actionbar + 167 键 i18n + 迟到 locale 三件套；默认 void + 硬冻结 + 客户端
    `MovementInputUpdateEvent` 本地移动锁；C2S allowlist/deny、pre-void S2C 过滤（52 类）、early-join
    占位会话；player_info 仅自己 + Team/Scoreboard/BossBar/他人聊天/join-leave/Tab/死亡消息隐藏，
    auth 恢复（全量 server state resync），`/logout` 主动清除（Team/Scoreboard/19 display 槽/BossBar/
    PlayerRemove others）并可再次恢复；
  - 1.19.4 真实缺陷修复：`placeNewPlayer` 时序导致 early-join void 传送失败 → filter-only 占位 +
    `PlayerLoggedInEvent` 晋升；hello locale 被 tick `getLanguage()` 覆盖 → ClientHello 权威；
    `/logout` 清除包被冷 void chunk 同步加载阻塞 → 清除先于传送；chat 提醒间隔以 logout 时刻为基准；
  - 聊天命令 `/login` 第 3 次错密未 KICK(25)/未断开（`ec3442f`，与 1.20.4-Forge 同类修复一致）。
  - **task-126 事件可取消性审计与客户端空点击 hotfix**：Forge 45.2.16 中 `PlayerInteractEvent.RightClickEmpty` / `LeftClickEmpty`
    不是 @Cancelable；`ClientEvents.onLocalInteract` 旧代码无条件 `setCanceled(true)` 会抛 `UnsupportedOperationException`
    崩客户端（P0）。现 `ClientEvents.cancelLocalInteract` 仅 `isCancelable()` 时 try/catch UOE 后 `setCanceled` + `setCancellationResult(FAIL)`，
    空点击跳过；`onInteractionKey` / `onLocalAttack` 同样 isCancelable 守卫；服务端 `ForgeEvents.cancel(Event)` 检查
    `isCancelable()` 并返回是否取消，`onInteract` 对不可取消事件直接返回，`onServerChat`/`onCommand` 走该 helper；
    不可取消的 `PlayerContainerEvent.Open`（resync + 下一 tick closeContainer + 包级容器点击 deny）与
    `PlayerSleepInBedEvent`（`setResult(OTHER_PROBLEM)` 兜底）保持既有兜底；新增 `LAST_LOCKED` +
    `clearMobTargetsForLocked`（join/`/logout` 锁迁移时清已有 `Mob.getTarget()`/`getLastHurtByMob()`；新目标由可取消
    `LivingChangeTargetEvent` 拦截）；新增 `EventCancelabilityAuditTest` 6 tests。
- 契约偏离：无（除 main 已批准的 UX_STANDARD / RETROFIT_CHECKLIST 增补；未自行修改冻结契约）。
  残余风险（非阻塞，已在 VERIFICATION §11.5 / §12.7 披露）：`GameJoin` 仍带维度名 `minecraft:overworld`（无坐标/世界
  数据）；显式 `lockdown` 不隐藏 Tab/信息；非 `BossBarManager` 的自定义 `ServerBossBar` 不在重发范围；
  premium 自动登录在默认 void 下的 chunk 重发未实测。
- 验证入口：`docs/VERIFICATION.md`（§12 为 task-126 hotfix 当前最终状态；§11 为 Retrofit；含未验证项与限制）

## task-179 更新（2026-12-26）

- 修复 `ProtocolCodec.parseAuthResult` 对契约 §3.4 chat 命令主动 OK（action=0/requestId=0/authMethod 1..4）的过度校验：
  放行 proactive OK，GUI request-based 语义不变，其它非法形状仍拒；新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- 当前 clean build：21 classes / **88 tests**；jar `UniLogin-1.0.0-1.19.4-Forge.jar` SHA-256 `a25fc63c557648af14485b15cd3d6207aae413490ced616899a9c049dd229718`。
- raw：full 23/23 PASS；command main 26/26 PASS；`raw43-1194.js`（void fixture）22 项：18 PASS / 4 FAIL（同上 4 项旧 title/reconnect-rescue 期望漂移；auth/reconnect-login 关键步骤 PASS；与 task-179 无关）。真 Forge 客户端未复测（UNVERIFIED；根因/修法与 1.13.2/1.20.6-Forge 真客户端实证同构）。
- 详见 `docs/VERIFICATION.md` 的 task-179 节。

## task-196 更新（2026-12-26）
- Forge MoveGuard A 线程修复：mixin handleMovePlayer HEAD 非 server 线程只 return（不 cancel/teleport/改状态），server 线程再 cancel/snap；MoveGuardPolicy 线程矩阵 + ForgeEvents.resyncBlock/resyncInventory off-thread 改 server.execute（P2）。
- clean build：21 classes / **88 tests**；jar SHA-256 `23d9f261657086aac22a2129d03ad91c90adf34ff42fe4fc100684f8951511e6`；raw full 23/23 + command 26/26 PASS；真 Forge 客户端未复测（UNVERIFIED）。
- 详见 docs/VERIFICATION.md task-196 节。

## task-206 更新（2026-12-26）
- reauth 状态机修复（task-204 ADDENDUM15）：`onChallenge` 在 AUTHENTICATED 收到新 Challenge（/logout、/unregister）一律进入 CHALLENGE_READY（INCOMPATIBLE 除外），`interactionLocked()` 恢复 true；`onOpenGui` 改用 `canOpenGui()`，reauth 后 `/login gui` 重新允许；`onModeState` 保留 AUTHENTICATED/INCOMPATIBLE 守卫（reauth 先经 onChallenge，故不再阻塞 CHAT_MODE/GUI_OPEN）；helloSent/pendingId 语义保留。新增 `ReauthStateMachineTest`（7 tests）。
- clean build：21 classes / **88 tests**；jar SHA-256 `a25fc63c557648af14485b15cd3d6207aae413490ced616899a9c049dd229718`；raw：full **23/23 PASS**；command main **26/26 PASS**。真客户端未复测 → UNVERIFIED（详见 docs/VERIFICATION.md task-206 节）。

## task-212 更新（2026-12-26）
- metadata 恢复 P1：locked-info 分支 metadata（Team/Objective/Display/Score/BossBar）不再 `captureInfo` 入 INFO_BUFFER（cancel 后直接 return）；`onAuthInfoResync` 重放跳过 metadata；`resyncMetadataAfterAuth` 先 `clearMetadataForLocked(p)` 再发当前状态（含 join 前预置，幂等）；新增 `MetadataRestorePolicy` + `MetadataRestorePolicyTest` 3 tests；非 metadata replay、locked 隐藏/auth 恢复/logout 清/login 复不变。
- clean build：21 classes / **88 tests**；jar SHA-256 `a25fc63c557648af14485b15cd3d6207aae413490ced616899a9c049dd229718`；raw：full **23/23 PASS**；command main **26/26 PASS**（该支无 meta-retro raw 脚本）。真客户端 meta 场景 UNVERIFIED（无 harness；1.21.1 task-205 真客户端已 PASS）。详见 VERIFICATION task-212 节。

## task-241 更新（2026-12-26）
- 真 Forge dev client 收尾全 PASS：main 42/42（含 wrong#2/#3→DisconnectedScreen、同 JVM 重连→GUI 登录→W）、metapre 39/39 / 23/23、meta 39/39 / 19/19、zh 15/15 / 15/15（854×480+迟到中文）、lockdown 11/11 / 11/11；产品代码未改；证据 scratch\impl-1212-forge\oldforge-client\runs\，截图 client-e2e\screenshots\preview20b-1.18.2-1.19.4\；报告 client-e2e\REPORT-old-forge-1819-client.md task-241 节。详见 VERIFICATION task-241 节。
