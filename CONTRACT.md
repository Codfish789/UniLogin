# UniLogin 分支契约声明 — 1.18.2-Forge

- 分支：`1.18.2-Forge`（独立 orphan 分支，无共同历史；由 `1.20.1-Forge` 基线文件级适配，无 merge/rebase）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0，原样副本）
- 体验增补：`docs/UX_STANDARD.md`（`main@83dac7916630ef435ef5d2523aa704c617ced0c1`，含 2026-12-25
  actionbar/默认 void/安全最终要求）与 `docs/RETROFIT_CHECKLIST.md`
  （`main@7399a36c9029455258442d8b3379b31c45dc0cd6`）——新增/调整：
  - `protocol.chatReminderIntervalSeconds` 默认 10、`protocol.chatReminderDisplay` 默认 `title`
    （`title|chat`，非法回退 `title`+WARN）、`protocol.isolationMode` **默认 `void`**（仅显式
    `lockdown` 选旧模式；非法/缺失 → `void`+WARN；`safeSpawn`/`inventoryBackup` 同开回退 lockdown+WARN）；
  - subtitle 只放命令，新增 10 语种 `unilogin.reminder.actionbar`（总 167 keys）承载每秒倒计时与
    真实剩余次数；迟到 ClientSettings/切语言刷新 title+subtitle+actionbar 三件套；无 ClientHello
    同样显示；认证/GUI/切 chat/interval=0/踢出前清 title+空 actionbar；
  - 默认 `void`：仅 datapack JSON `data/unilogin/{dimension,dimension_type}/void.json`（无 Java
    维度注册）、SPECTATOR、UUID 512 网格固定点、服务端无节流即时拉回+每 tick 拉回+look-only 放行、
    客户端本地移动输入锁（Forge 1.18.2 `InputMixin` TAIL + `MovementInputUpdateEvent`）、
    认证/登出/重连救援；
  - 安全：锁定玩家 C2S allowlist/deny 与 spectator-teleport 拦截、pre-void 0 overworld
    chunk/entity/position 泄漏（`PlayerListMixin` 早建会话 + outbound 过滤）、登录阶段同名/同 UUID
    防顶号、锁定 Tab 仅自己、Team/Scoreboard(sidebar)/BossBar/聊天/join-leave/死亡消息隐藏、
    auth 全量 resync、`/logout` 主动清除（team/objective/score remove、19 槽 display 置空、
    viewer BossBar remove、PlayerRemove(others)、Tab header/footer 置空）后再 login 恢复；
  - 聊天 `/login` 第 3 次错密 KICK(25)+disconnect（1.19.4 `ec3442f` 修复移植）；rate-limit 反馈
    正确解析 `{millis}`（不泄漏占位符）。
  Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变。偏差与验证详见 `docs/VERIFICATION.md`。
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- Minecraft / 加载器：1.18.2 / Forge 40.2.34（ForgeGradle 6.0.54、Gradle wrapper 8.1.1、official 1.18.2 映射）
- 字节码目标：Java 17（class major 61）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.18.2-Forge.jar`（唯一 Universal Jar）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无（仅落实 `docs/UX_STANDARD.md` / `docs/RETROFIT_CHECKLIST.md` 增补；冻结基线
  `docs/contracts/` 原样保留）
- 1.18.2 版本适配：1.18.2 无 1.19+ 安全聊天签名体系，聊天/命令按真实 `ClientboundChatPacket`
  (`ChatType CHAT/SYSTEM/GAME_INFO`)、`ServerChatEvent`/`CommandEvent` 实现；GUI 使用 1.18.2
  `PoseStack`/`Component`/`Button` API；事件/反射/Mixin 用 1.18.2 official+SRG 映射
  （`ClientboundPlayerInfoPacket`、`ClientboundSetScorePacket` 参数顺序、`ClientboundSetActionBarTextPacket`、
  `ConnectionMixin` `f_129470_` 等）；详见 `docs/VERIFICATION.md` §3。
- 事件取消安全（task-125 hotfix）：Forge 40.2.34 中 `PlayerInteractEvent.RightClickEmpty` /
  `LeftClickEmpty`（客户端空点击）、基类、`PlayerContainerEvent.Open`、`PlayerSleepInBedEvent`、
  `MovementInputUpdateEvent` 等不是 `@Cancelable`；`ClientEvents.onLocalInteract` 只在
  `event.isCancelable()` 时（UOE 保护）取消可取消的 block/item/entity 子类，不可取消的空点击跳过；
  `ForgeEvents.cancel(Event)` 增加 `isCancelable()` 守卫并返回是否真正取消；锁定迁移清除现有
  `Mob` 目标（`LAST_LOCKED`/`clearMobTargetsForLocked`）。详见 `docs/VERIFICATION.md` §12。
- 验证入口：`docs/VERIFICATION.md`（真实构建；task-105 retrofit 71 tests/207 raw 见 §1–§11；
  当前 task-125 hotfix 77 tests/175 raw 回归见 §12；未验证项与限制）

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
