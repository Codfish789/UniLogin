# UniLogin — 1.20.4-Forge 验证记录（VERIFICATION）

- 记录日期：**2026-12-26**（Asia/Shanghai；**task-171 P0/P1 热修** + **task-195 Forge MoveGuard A 线程竞态修复** + **task-219 join-time 预置 meta pre-clear 兜底**，基于 2026-12-25 task-90 retrofit / 2026-12-24 首次交付）
- 分支：`1.20.4-Forge`（orphan 独立历史）；worktree `D:\Project\UniLogin-worktrees\1.20.4-Forge`
- **代码基线**：`dcbeaac`（`fix(security): pre-clear client metadata before restore; recover lockdown anchor`，task-219）；
  前序 `8bdb90b`（task-195 MoveGuard A）、`ac02f87`（task-171 channel 顺序 + proactive OK）、`84dd899`（task-90 docs）、
  `ddcfa57`（chunk-batch ACK）、`9ba8d4d`（retrofit 主体）、`632d156`（actionbar/i18n/默认 void）；均已 push。
- 契约基线：`main@406c08b…` 的 `docs/contracts/`（7 文件，未改，哈希与 main 一致）；
  `docs/UX_STANDARD.md` 已同步为 main 最新（2026-12-25 默认 void / actionbar 口径）；
  `LICENSE`（MITNC-1.0）、`docs/acceptance/FIRST_BATCH.md` 与 main 原文一致。
- 判定标准：`main@8290abf` 的 `docs/RETROFIT_CHECKLIST.md`（task-90）+ task-171（P0/P1 热修）+ task-195（sec-auditor task-194 ADDENDUM14 A）+ task-219（task-216 同源 meta pre-clear 兜底）。
- **最终产物**（2026-12-26 task-219 clean build；**此前 1.20.4-Forge jar ≤ `59696d13…` 无 join-time 预置 meta pre-clear、≤ `7d576f1b…` 有 MoveGuard A 风险、≤ `50a1e8f3…` 真实 Forge 客户端不可连，均已作废**）：
  `build/libs/UniLogin-1.0.0-1.20.4-Forge.jar`（唯一文件）
  - 大小 **21,646,741 B**；SHA-256 **`91335a61ed10f5c90b6c880ef68f7fb4c7a0abeca250ae2f0d7d991567916073`**
  - `UniLoginMod.class` major **61**（Java 17）；`./gradlew clean build` → **BUILD SUCCESSFUL**，
    **57/57 tests PASSED**（15 个测试类，0 failure/0 error/0 skipped）
  - 不含 `net/minecraft/**` / `net/minecraftforge/**`；含 `unilogin.refmap.json`、`unilogin.mixins.json`、
    `data/unilogin/dimension/void.json` + `dimension_type/void.json`、10 语种 167 键 i18n
  - §0 的真实客户端证据与 §4 的全部真实服务端 raw E2E 均针对该最终 SHA 的 jar 执行
    （`.work/e2e/t219final/`；结果 JSON 已入库 `docs/evidence/`）。

> 2026-12-24 的首次交付验证（`e6355c6`/`ff00ef94…`；旧 subtitle 秒数、默认 lockdown）、2026-12-25
> task-90 的 `50a1e8f3…`（39 tests）、task-171 的 `7d576f1b…`（44 tests）与 task-195 的 `59696d13…`（55 tests）均已被
> 2026-12-26 task-219 取代（≤ `50a1e8f3…` 真实 Forge 客户端不可连；`7d576f1b…` 有 MoveGuard A 风险；≤`59696d13…`
> 缺 join-time 预置 meta pre-clear）。历史结论保留在 git 历史与 `.work/e2e/`（如 `raw40/raw43/raw89` 非最终版）。
> 本文件只陈述最终状态。

---

## 0. 2026-12-26 task-171 P0/P1 热修 + task-195 MoveGuard A 线程修复 + task-219 meta pre-clear

> 0.1–0.5 为 task-171（`ac02f87`，jar `7d576f1b…`，44 tests）记录；**0.6 为 task-195（`8bdb90b`，jar `59696d13…`，55 tests）**；
> **0.7 为 task-219（`dcbeaac`，最终 jar `91335a61…`，57 tests）**。后一节取代前一节的最终数字，结论仍成立。

### 0.1 P0：`ChannelBuilder` 调用顺序导致 Configuration 阶段 `mismatched mod channel list`

**现象（1.20.6-Forge 真客户端实证，lead 全仓确认同构）**：真实 Forge 客户端连接 Forge 服务端时在
Configuration 阶段断线（`mismatched mod channel list` / `Channels [unilogin:auth] rejected their server side
version number`），未进 Play、未收 Challenge；raw/无 Mod 客户端不参与 Forge 通道协商，所以此前 raw E2E
（1.20.4-Forge `50a1e8f3…`）全过却未暴露。

**根因（1.20.4 Forge 49.2.13 字节码静态核对，`.work/ChannelBuilder-1204.txt`）**：
`ChannelBuilder.named(...).optional().networkProtocolVersion(Protocol.VERSION).eventNetworkChannel()` 中
`optional()` = `optionalServer()+optionalClient()`，它们在**调用时**用当前 `networkProtocolVersion`（构造器默认 0，
`getClientAcceptedVersions()`/`getServerAcceptedVersions()` 在字段为 null 时返回 `VersionTest.exact(version)`）
生成并**缓存** `acceptedVersions = exact(0) | ACCEPT_VANILLA | ACCEPT_MISSING`；之后
`networkProtocolVersion(1)` 只写 advertised 字段（`putfield networkProtocolVersion`），不会更新已缓存的
acceptedVersions。双方 advertised=1 互相拒绝 → Configuration 断线。

**修复（`Network.java`）**：`ChannelBuilder.named(CHANNEL_ID).networkProtocolVersion(Protocol.VERSION).optional()
.eventNetworkChannel()`（`Protocol.VERSION` 先于 `optional()`）；注释记录原因。新增
`NetworkChannelOrderTest`（源码顺序回归 pin：version 在 optional 之前、链中恰一个 optional、无
optionalServer/optionalClient、eventNetworkChannel 最后）。

### 0.2 P1：chat `/register`/`/login`/`/l` 成功后 ClientState 仍未认证（本地锁不释放）

**现象**：真实 Forge 客户端（CHAT 模式）发 `/register` 后服务端成功（绿字 `Registration successful. You are
now logged in.`、离开 void 回主世界），但客户端 `ClientState.phase` 仍 `CHAT_MODE`、`authPending=true`、
`isInteractionLocked()=true`（本地移动冻结）；无 `onAuthResult` 日志；直到重连。1.13.2–1.21.1 Forge 同构
（1.20.6-Forge 真客户端已命中；1.20.4-Forge 本次 real7 复现）。

**根因**：`ProtocolCodec.parseAuthResult` 对 `code==OK` 且 `authMethod 1..4` 强制
`action == LOGIN|REGISTER`，把契约定义的**服务端主动 OK 通知**（`requestId==0, action==0, code==OK,
authMethod∈1..4`；PROTOCOL.md §3.4 / §6.8，聊天/自动登录/forcelogin 走此形状）抛
`ProtocolFormatException`；`ClientState.onServerFrame` 捕获后静默丢弃 → `onAuthResult` 不执行。

**修复（`ProtocolCodec.parseAuthResult`）**：`code==OK && authMethod!=0 && action==0` 时要求 `requestId==0`
（仅主动 OK）；其他仍拒：`action==0 && requestId!=0 && method∈1..4`、`OK+method==0+action==0`、
`OK+remaining!=0xFF`、非 OK `method!=0`、`method>4`。`method==0` 仍仅 `action==REGISTER`（注册未认证形状）。

新增 **`ChatAuthResultAcceptanceTest`**（4 tests，驱动真实客户端路径 `parseAuthResult →
ClientState.onServerFrame → onAuthResult`）：
- proactive OK（action=0/rid=0/code=0/remaining=0xFF）**method 1..4 全部** → parse 成功 →
  `phase=AUTHENTICATED`、`isAuthenticated()=true`、`isInteractionLocked()=false`、`authPending=false`、`challenge=null`；
- request-based GUI OK（action=1/2、rid=pendingId）→ AUTHENTICATED / unlocked / pendingId 清零；
- 非法形状仍拒（见上）；malformed 帧不会解锁客户端（仍 CHAT_MODE/locked）。

### 0.3 真实 Forge 1.20.4 客户端实测（task-171 验收核心）

用 **真实 Minecraft 1.20.4 + Forge 49.2.13 客户端**（ForgeGradle 6.0.54 `runClient`，JDK 17，scratch worktree
`D:\Project\UniLogin-scratch\impl-1204-forge\clientprobe\worktree`，真实客户端线程/连接/Forge 通道协商）对真实
Forge 服务端（仅本 jar）实测。详见 `docs/evidence/real-client-1204-evidence.md` + `real-client-1204-*.log`
（含 harness 的 dev 适配：`mixin.env.remapRefMap`+`output.srg`、`resourcesDir`、排除重复 `commons-logging`、
`options.txt` 关闭 onboarding、scratch-only `E2E` 探针/驱动器 — 均只在 scratch 副本，不影响产品 jar）：

| run | 验证点 | 结果 |
| --- | --- | --- |
| real6 | **P0**：Configuration 成功 → Play → Challenge → ClientHello → ModeState → GUI | 客户端 `Connecting to 127.0.0.1, 25904` → `Connected to a modded server.`；`[E2E] onChallenge phase=DISCONNECTED attempts=3 timeout=60` → `sent ClientHello ... preferredUiMode=0` → `onModeState mode=1 guiOpen=1` → `onOpenGui form=2`；服务端 `DevPlayer logged in`/`joined the game`/`void isolation -> unilogin:void`；无 `mismatched`。 |
| real7 | **P1 修复前**（旧 `parseAuthResult`） | CHAT 模式 `/register` → 服务端回主世界 + 绿字；客户端 **无 onAuthResult**，持续 `phase=CHAT_MODE locked=true`（卡住）——真客户端复现。 |
| real9 | **P1 修复后**：chat register → 解锁 → 移动 | `onAuthResult action=0 rid=0 code=0 method=1 proactive=true phase=CHAT_MODE` → `onAuthResult -> AUTHENTICATED locked=false`；`ReceivingLevelScreen` 结束后注入 W（`MovementInputUpdateEvent`，KeyboardInput.tick 之后）60 ticks → **dz=1.2**（25.5,71,83.5 → 84.7），locked=false，服务端接受。 |
| real10 | **GUI submit 正常** + 请求型 AuthResult | `onOpenGui form=2` → `ClientState.submit(register) returned null` → `onAuthResult action=2 rid=3578739676869755110 code=0 method=1 proactive=false phase=SUBMITTING` → AUTHENTICATED locked=false → W 60 ticks **dz=2.2**（6.5,71,78.5 → 6.5,69,80.7）。 |
| real5 | 修复后连接 + 60s 超时踢出 | 连接成功；未认证 60s 后服务端 `Login timed out (60s). Please reconnect and log in.` 到达客户端（`Client disconnected with reason`）。 |

### 0.4 最终 jar（`7d576f1b…`，44 tests）真实服务端 raw E2E 回归

针对最终 clean-build SHA `7d576f1b377ce97cc01644e69f8d085d120873432d35a0b5dd4e5ca4d2767b28`（`.work/e2e/p1final/`；证据
JSON 已覆盖 `docs/evidence/`）：raw full **23/23**、command main **26/26**、raw89-ux **30/30**、raw89-i18n **11/11**、
raw89-sec **15/15**、raw89-meta **9/9**、raw89-alias **6/6**、raw89-lockdown **9/9**、raw38 chat **13/13**、raw0 **3/3**。
（P0 是 Forge 通道协商层、P1 是客户端解析层，raw 无 Mod 客户端不经过这两条路径，故 raw 数字与 task-90 相同；
但已用最终 jar 全部重跑。）

### 0.5 未验证 / 偏差（task-171 新增）
- **无真实客户端截图**：本会话为子代理，`cua.getApp` 的 Java 应用审批不可用（`APP_APPROVAL_UNAVAILABLE`），
  未取得 `[ Register ]`/actionbar/GUI 屏幕截图；客户端状态以**真实客户端日志 + scratch-only `System.out` 探针**
  为证（真实客户端线程内）。视觉渲染仍未验证。
- **runClient 为 dev 客户端（Mojmap 运行时）**，非官方 installer 生产客户端；生产 jar 走 reobf/SRG+refmap。
  dev 测试需 `mixin.env.remapRefMap` 才能加载既有 refmap 客户端 Mixin（scratch 专属）；未启动“安装器生产客户端”
  （P0 通道逻辑与 dev 相同，已由真实客户端日志证实无 mismatched）。
- chat `/register` 与 GUI submit 由 scratch 驱动器调用**真实客户端 API 路径**（`sendCommand` /
  `ClientState.submit`）触发，非人工在屏幕上键入；GUI 渲染/按钮/眼睛图标等交互外观未验。
- 其余 §6 限制不变（void 视觉、跨加载器互连、真实 TrueUUID/JDBC/代理、raw timeout 等）。

### 0.6 task-195：Forge MoveGuard A（`handleMovePlayer` HEAD 在 Netty 线程 `connection.teleport`）修复

**审计来源**：sec-auditor task-194 `security-audit-round2\REPORT-ADDENDUM14-forge-moveguard.md` — 1.20.4-Forge 命中 **A RISK**
（同 NeoForge 1.20.6 task-167 / 1.20.4-Neo task-182）：`ServerGamePacketListenerImplMixin` 的 `handleMovePlayer`
`@Inject(HEAD)` 直接 `ForgeIsolationGuard.handleLockedMove`，而 HEAD 注入运行在 **Netty 线程**、早于 vanilla
`PacketUtils.ensureRunningOnSameThread`；`movedBeyond` 为真时 `snap()` 直接
`player.connection.teleport(...)` + `setYRot/setXRot/setDeltaMovement/setOnGround`，与 **server 线程的 relock
teleport**（如 `/logout`）并发 `++awaitingTeleport` → 可能 lost update → 两个同 id 的
`ClientboundPlayerPositionPacket` → 真客户端第二次 `accept_teleportation` 命中 vanilla
`handleAcceptTeleportPacket(awaitingTeleport==id && awaitingPositionFromClient==null)` → `Invalid move player
packet received` 被踢。此前 task-171 real6–10 的 `/logout` 在静止时触发（moved=false）未覆盖该并发。

**1.20.4 字节码核对**（`javap -c`）：`PacketUtils.ensureRunningOnSameThread(...)`：`isSameThread()` 为 false 时
`executeIfPossible(lambda$ensureRunningOnSameThread$0)` 并抛 `RunningOnDifferentThreadException`；该 lambda 在
server 线程执行 `if (listener.shouldHandleMessage(packet)) packet.handle(listener)` → `handleMovePlayer` HEAD
注入在 server 线程**再次运行**。因此「Netty 线程不 cancel/不改状态、直接 return」会让 vanilla 把同一包重派到
server 线程，再由 guard 安全 cancel+snap。

**修复（`8bdb90b`）**：
- 新增 `core/isolation/MoveGuardPolicy`（同 Neo task-182 模式）：`decide(locked, onServerThread)` →
  `PASS`（未锁）/`DEFER_TO_SERVER_THREAD`（锁定但非 server 线程）/`HANDLE_NOW`（锁定且 server 线程）；
  `shouldCancelAndSnap(hasPosition, movedBeyondAnchor)`（仅 moved 才 cancel+snap；look-only/未变 PosRot 放行，
  B 保持 OK）。
- `ServerGamePacketListenerImplMixin.unilogin$handleLockedMove`：先取 player → 未锁/无 runtime 直接 return；
  `onServerThread = player.getServer()!=null && player.getServer().isSameThread()`；
  `MoveGuardPolicy.decide(true, onServerThread) != HANDLE_NOW` → **return（不 cancel/不 teleport/不改 yaw/pitch/速度/
  onGround）**；仅 `HANDLE_NOW` 才调 `ForgeIsolationGuard.handleLockedMove` 并在返回 true 时 `ci.cancel()`。
- `ForgeIsolationGuard.handleLockedMove` 纵深防御：在读取/修改任何玩家状态或 `snap()` 之前
  `if (player.getServer()==null || !player.getServer().isSameThread()) return false;`（即使 mixin 门禁回归也不会
  off-thread teleport；返回 false 即不 cancel，让 vanilla 重派）。
- **其它 HEAD resync 审查**：`shouldHandleMessage`（Netty 线程）→ `ForgeIsolationGuard.onDeniedPacket` 的 3 个分支
  （PlayerAction→resyncBlock、UseItemOn→resyncBlock+resyncInventory、UseItem/Interact→resyncInventory）全部
  `schedule(player, task)` → `player.getServer().execute(task)`（server 线程）；`handleTeleportToEntityPacket`
  仅 `ci.cancel()`（无状态修改/teleport）；`handleCustomCommandSuggestions` 仅 `ci.cancel()`（无状态修改）；
  `handleClientInformation` TAIL 在 vanilla `ensureRunningOnSameThread` 之后 → server 线程。均不需要改动，
  由 `MoveGuardPolicyTest.blockedInteractionResyncIsScheduledOntoTheServerThread` 源码断言锁定。
- 新增 **`MoveGuardPolicyTest`（11 tests）**：决策矩阵（off-thread→defer、server→handle、未锁→pass）、
  `shouldCancelAndSnap`（unchanged PosRot / look-only 不取消；moved 取消）、`movedBeyond` eps 边界；源码顺序断言：
  mixin 中 `MoveGuardPolicy.decide` 必须先于 `handleLockedMove`/`ci.cancel`、DEFER 分支在 guard 调用前 `return;`、
  `onServerThread` 来自 `player.getServer().isSameThread()`；guard 的 `isSameThread` 检查先于首次读 packet yaw 与
  `snap()`；resync 三支均走 `schedule` 且 `schedule` 用 `getServer().execute(task)`。
- clean build：**55/55 tests（14 类）**；jar **21,646,125 B**，SHA-256
  **`59696d13356acb59693ca535aea38266345f4b48d7a374e576a18af60d697b87`**；日志 `.work/task195-final-cleanbuild.log`。

**真实 Forge 1.20.4 客户端复测（`docs/evidence/real-client-1204-moveguard-evidence.md`，真实 dev runClient，scratch-only 驱动）**：
- **real11 moved + 并发 relock ×2**（CHAT 注册→AUTH→按住 W→`/logout` 时 `moving=true`→锁定期继续注入 W 使位置包持续
  触发 snap→chat `/login`→再按 W→第二次 `/logout`→`/login`）：两轮均成功 `onChallenge attempts=3 timeout=60`→
  `CHAT_MODE locked=true`→锚点位置保持 `345088.5,100,388608.45`（snap 每 tick 拉回）→ 服务端 void→overworld 返回
  正常；客户端/服务端 **无 `Invalid move player packet received` / `Invalid move`（server log 0 匹配）/无重复 position
  id 导致踢出/无 disconnect**；两轮 `/login` 均 proactive OK→`AUTHENTICATED locked=false`，FINAL AUTHENTICATED 回到
  overworld (12.5,71,84.7)。仅有的 2 条 `moved too quickly!` WARN 是回主世界传送 delta 的 vanilla 提示（同 real10 旧
  行为，非踢出）。证据：`real11-moved-logout-console.log`、`real11-moved-logout-server-console.log`。
- **real12（GUI submit 回归）**：`onOpenGui form=2`→`ClientState.submit(register)`→request-based OK
  `action=2 rid=… method=1`→`AUTHENTICATED locked=false`→W 60 ticks dz=0.2（12.5,71,84.5→84.7）。
- **real13（chat register 回归）**：proactive OK `action=0 rid=0 method=1`→`AUTHENTICATED locked=false`→W 60 ticks dz=1.2。
- **look**：real11 中用 `setYRot(123)/setXRot(15)` 做客户端 look 微调后读回为 yaw=-180/pitch=0（共享未聚焦桌面鼠标/
  传送干扰，**真实客户端 look 该项不算通过/不采信**）；look 保持以 **raw89-ux 30/30**（`snap_preserves_look_yaw`
  yaw=90/pitch=12；`look_only_not_snapped`；`look_only_after_snaps_still_allowed`）为准（同一最终 jar）。
- **最终 jar（`59696d13…`）raw E2E**（`.work/e2e/t195/`，证据已覆盖 `docs/evidence/`）：raw full **23/23**、
  command main **26/26**、raw89-ux **30/30**、raw89-meta **9/9**、raw89-i18n **11/11**、raw89-sec **15/15**、
  raw89-alias **6/6**、raw89-lockdown **9/9**（首次遇已知 raw 0.5 格跳变 vanilla `moved wrongly` 抖动致
  `lockdown_movement_allowed_after_auth` 1 项 FAIL，立即重跑 9/9 PASS；同一 harness 局限见 §4）、raw38 chat
  **13/13**、raw0 **3/3**。
- **限制（如实）**：A 竞态是静态线程安全发现，**未做修复前动态复现**（lost update 依赖时序）；本修复由
  `MoveGuardPolicyTest`（决策/源码顺序）+ 1.20.4 `ensureRunningOnSameThread` 字节码 + real11 两轮 moved+并发 relock
  无 Invalid move 共同支撑。真实客户端仍为 dev `runClient`（非 installer 生产客户端）、无截图（子代理 CUA 审批
  不可用）；chat/GUI 与 W 注入由 scratch 驱动真实客户端 API；look 微调在真实客户端不采信（见上）。

### 0.7 task-219：join-time 预置 metadata 的 pre-clear 兜底（同源 1.20.2/1.20.6 task-216、1.21.1 task-200）

**审计/同源**：sec-auditor task-194/ADDENDUM20 + impl-1211-forge task-216 报告：1.20.4-Forge 无 `INFO_BUFFER`/`captureInfo`；
`ForgeBridge.metadataRestore(UUID)` 直接发 team `createAddOrModifyPacket` / objective start-tracking ADD / bossbar
`createAddPacket`，**开头无 pre-clear**；`metadataClear` 只在 `/logout` 清理。若客户端 join 时已持有 team/objective/
score/sidebar/bossbar（join 前预置的服务器元数据、或已有世界带来的对象），auth 后再次 ADD 可能触发客户端
`Requested creation of existing team`/`objective already exists` → Network Protocol Error（1.20.6 task-216 前实证同型）。

**修复（`dcbeaac`）**：
- `ForgeBridge.metadataRestore` 的 `runOnMain` try **最前面**调用新的私有同步 helper `clearClientMetadata(p)`：
  - 当前 server `PlayerTeam` → `ClientboundSetPlayerTeamPacket.createRemovePacket(team)`；
  - 每个 `Objective` → 遍历 `sb.listPlayerScores(obj)` 发 1.20.4 `ClientboundResetScorePacket(e.owner(), obj.getName())`
    + `ClientboundSetObjectivePacket(obj, METHOD_REMOVE)`；
  - 所有 `DisplaySlot.values()` → `ClientboundSetDisplayObjectivePacket(slot, null)`；
  - `CustomBossEvents.getEvents()` 中 `bar.getPlayers().contains(p)` 的 → `ClientboundBossEventPacket.createRemovePacket(bar.getId())`；
  - 全部 per-item best-effort try/catch。**metadata-only**：不含 `ClientboundPlayerInfoRemovePacket` / `ClientboundTabListPacket` /
    `beginMetadataSync`；不改 server 计分板/队伍/bossbar 状态或 viewer；不调用 `metadataClear`。
- 随后原 restore 原样执行（player-list `createPlayerInitializing` → `sendPlayerPermissionLevel` → team `createAddOrModifyPacket`
  → objective `getStartTrackingPackets` → display → viewer bossbar `createAddPacket` → Tab header/footer）→ 幂等，
  不出现对已存在对象的第二次 ADD。
- `metadataClear(UUID)`（`/logout`）**未改**：仍 `beginMetadataSync` + 移除其他玩家 + teams/objectives/scores/display/
  bossbars + 清空 Tab。
- **incidental hardening（同 commit）**：`tickSession` 在 `s.anchorSet==false` 且 UNAUTH 时从 `bridge.position(s.key)`
  恢复 anchor（若 early-join `finishJoin` 早于 player 可查询、position 为 null → lockdown 没有 snap 目标：`handleLockedMove`
  以 a==null 取消但无 POSITION，`enforceLock` 亦无目标）。现象：task-219 首版 jar 上 raw89-lockdown 连续 3 次
  `lockdown_movement_snapped_back=[]`（void 模式被已有 enter 自愈掩盖）；加 anchor 恢复后 raw89-lockdown 立即 **9/9 PASS**。
- 新增 **`MetadataRestoreOrderTest` 2 tests**（`dcbeaac`）：
  1. `restoreClearsExistingClientMetadataBeforeAnyCreate`：`clearClientMetadata(p)` 位于 team `createAddOrModifyPacket(` /
     objective `getStartTrackingPackets(` / bossbar `createAddPacket(` 之前，三者各恰 1 处；player-list
     `createPlayerInitializing` / `sendPlayerPermissionLevel` / `ClientboundTabListPacket` 仍在 clear 之后；helper 含
     team `createRemovePacket(team)`、`METHOD_REMOVE`、`ClientboundResetScorePacket`、
     `ClientboundSetDisplayObjectivePacket(slot, null)`、`createRemovePacket(bar.getId())`。
  2. `preclearIsMetadataOnlyAndLogoutClearBehaviourIsUnchanged`：helper 无 PlayerInfoRemove/TabList/`beginMetadataSync`/
     `metadataClear(`，不改 `setDisplayObjective(` / `addPlayer(`/`removePlayer(` / `removePlayerTeam(`/`removeObjective(`；`metadataClear`
     仍含 PlayerInfoRemove、team remove、METHOD_REMOVE、ResetScore、display clear、bossbar remove、TabList、beginMetadataSync。
- clean build：**57/57 tests（15 类）**；jar **21,646,741 B**，SHA-256
  **`91335a61ed10f5c90b6c880ef68f7fb4c7a0abeca250ae2f0d7d991567916073`**；日志 `.work/task219-final-cleanbuild2.log`。

**真实 Forge 1.20.4 dev 客户端 metapre / meta（`docs/evidence/real-client-1204-meta-preclear-evidence.md`、`real-client-1204-meta-*.log`）**：
- **real14 metapre**（启动客户端前 RCON 预置 `t219team`/`t219obj`+sidebar/`t219bar`；join 后 RCON 只 `team join`/score 7/
  `bossbar players @a`，不重建对象）：锁定等待 `team=null sidebar=null score=null bossbars=0` → chat `/register` →
  `onAuthResult action=0 rid=0 method=1` → `AUTHENTICATED locked=false` → **after-auth `team=t219team sidebar=t219obj
  score=E2EChat8=7 bossbars=1`** → `/logout` → **`null/null/null/0`** → `/login` → **恢复 `t219team/t219obj/E2EChat8=7/1`**；
  client `latest.log` 与 server console 扫描 `Requested creation|already exists|Network Protocol|Invalid move|Invalid player|
  Disconnected|Exception` **0 匹配**；无断线/踢出。
- **real15 meta（join 后 RCON 才创建全部对象）**：同循环 `t219bteam/t219bobj/E2EChat9=7/bossbars=1` → logout 清 →
  login 复；0 错误。
- 服务器/客户端未出现重复 ADD 的协议错误；锁定隐藏、认证恢复、logout 清、login 复全部符合；**原有 `metadataClear`
  语义未变**（logout 后 null/0）。
- **最终 jar（`91335a61…`）raw E2E**（最终-SHA 全量重跑 `.work/e2e/t219final/`）：raw full **23/23**、command main **26/26**、raw89-ux **30/30**、
  raw89-meta **9/9**、raw89-i18n **11/11**、raw89-sec **15/15**、raw89-alias **6/6**、raw89-lockdown **9/9**（配合上述 anchor
  自愈；未加自愈前 3 次 `lockdown_movement_snapped_back=[]`）、raw38 chat **13/13**、raw0 **3/3**。
- **限制（如实）**：真实客户端仍为 dev `runClient`（非 installer 生产客户端），无截图（子代理 CUA 审批不可用）；
  metapre/meta 的“客户端元数据”用 scratch-only 客户端探针读取（`level.getScoreboard().getPlayersTeam`/
  `getDisplayObjective(SIDEBAR)`/`listPlayerScores` + 反射 `BossHealthOverlay.events`）；metapre 世界未重建（沿用测试世界
  遗留 teams/objectives/bossbars，另新建 `t219team`/`t219bteam` 等）；`t219*` 为按名断言，其余为当时实际客户端值。

---

## 1. 工具链（沿用并实测）

| 项 | 值 |
| --- | --- |
| JDK | `C:\Program Files\Java\jdk-17.0.20.1`（JDK 17；`options.release=17` / toolchain 17） |
| Gradle wrapper | **8.8**（Gradle 8.1.1 在 1.20.4 MCP `ExecuteFunction` 报 `DefaultToolchainSpec / ProjectScopeServices has been closed`；见 §9 历史） |
| ForgeGradle / Forge / MC | **6.0.54** / **49.2.13** / **1.20.4**（official `1.20.4` mappings） |
| Shadow / reobf | `com.github.johnrengelman.shadow` 8.1.1；`reobf { shadowJar {} }` + `reobfShadowJar` |
| Mixin | Forge 49.2.13 自带 **Mixin 0.8.5**（compileOnly，不入 jar）；`compatibilityLevel: JAVA_17` |
| 真实服务端 | `.work/server-1.20.4`：官方 installer `forge-1.20.4-49.2.13`；`online-mode=false`、`127.0.0.1:25904`、RCON `25905`；`mods/` 仅 `UniLogin-1.0.0-1.20.4-Forge.jar` |

- Forge 49 运行时仍为 **SRG 成员名**：`unilogin.refmap.json` 覆盖既有 named-target Mixin；
  2026-12-25 新增的 Mixin 目标（`PlayerListMixin`、`ServerCommonPacketListenerImplMixin`、
  `ServerGamePacketListenerImplMixin` 的 `shouldHandleMessage`/`handleMovePlayer`/`handleClientInformation`/
  `handleTeleportToEntityPacket`）采用 1.20.1-Forge 同款 **official+SRG 双名 + `remap=false`**，
  SRG 名逐项取自 `srg_to_official_1.20.4.tsrg`（`m_11261_` placeNewPlayer、`m_294638_` shouldHandleMessage、
  `m_7185_` handleMovePlayer、`m_9844_` handleClientInformation、`m_6936_` handleTeleportToEntityPacket、
  `m_141995_` / `m_295553_` send overloads）。`MixinWiringTest` 锁定 server/client 划分与 refmap 映射。
- 新增纯 Java 安全策略表 `core/isolation/IsolationSecurityPolicy.java`；新增 `IsolationSecurityPolicyTest`
  用真实 1.20.4 `ServerGamePacketListenerImpl`/`ServerCommonPacketListenerImpl` 反射校验 allow-list
  （8 项均存在且有对应 `handle*` 方法；35+ serverbound handler 默认拒绝）与 drop 集合类名存在性。

---

## 2. 最终 clean build 与自动化测试（57/57）

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.20.4-Forge
.\gradlew.bat --console=plain clean build
```

- `BUILD SUCCESSFUL in 40s`、`12 actionable tasks`；日志 `.work/task219-final-cleanbuild2.log`（2026-12-26 task-219 final）。
- **57 tests / 15 classes 全部 PASS**：`UxPolicyTest`(7)、`UxConfigTest`(4)、`I18nAndPasswordTest`(4)、
  `ProtocolVectorsTest`(3)、`AuthFlowTest`(3)、`CommandFlowTest`(4)、`PremiumFlowTest`(4)、`StorageTest`(4)、
  `ForgeBridgeProxyTest`(1)、`MixinWiringTest`(2)、`IsolationSecurityPolicyTest`(3)、
  `NetworkChannelOrderTest`(1)（task-171 P0）、`ChatAuthResultAcceptanceTest`(4)（task-171 P1）、
  `MoveGuardPolicyTest`(11)（task-195 MoveGuard A）、`MetadataRestoreOrderTest`(2)（task-219 meta pre-clear）。
- 2026-12-26 task-219 新增断言：`MetadataRestoreOrderTest`（pre-clear 先于 team create/objective start-tracking/bossbar add；
  player-list/permission/Tab 在 clear 之后；helper metadata-only 且不改 server 状态；`metadataClear` 仍清 player list/Tab）。见 §0.7。
- 2026-12-26 task-195 新增断言：`MoveGuardPolicyTest`（决策矩阵：off-thread→DEFER/不 cancel 不改状态、server→HANDLE、
  未锁→PASS；look-only/未变 PosRot 不取消、moved 取消、eps；mixin 源码顺序 `decide` 先于 `handleLockedMove`/`ci.cancel`；
  guard 的 `isSameThread` 先于读 yaw/snap；onDeniedPacket 三支 resync 全走 `schedule`→`execute`）。见 §0.6。
- 2026-12-26 task-171 新增断言：`NetworkChannelOrderTest`（`networkProtocolVersion` 先于 `optional()` 的源码顺序
  pin）；`ChatAuthResultAcceptanceTest`（见 §0.2：proactive OK 1..4 → AUTHENTICATED/unlocked、request-based GUI OK、
  非法形状仍拒、malformed 不解锁）。
- 2026-12-25 新增/强化的断言：
  - `I18nAndPasswordTest`：10 语种 **167 键** parity；subtitle 无 `{seconds}` / 无“秒”；actionbar 占位符恰为
    `{attempts},{seconds}`、含 `&7`/`&6&l`/`&8·`；en 精确 `&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}`；
    zh_cn 精确 `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}`。
  - `UxConfigTest`：默认 `isolationMode=void`；缺失键→void；非法/非字符串→void + WARN（不回显原值）；
    显式 `LOCKDOWN`/`void` 均保留；`chatReminderDisplay`/`interval` 行为保持。
  - `UxPolicyTest`：`normalizeMode(null|moon)=void`、显式 lockdown 保留；`movedBeyond`/`VOID_MOVE_EPSILON=1e-4`、
    `movementFrozen`、`shouldFilterPreVoidOutbound` 全部分支、`allowLockedTravel`（仅 void↔主世界）。
  - `AuthFlowTest.uxTitlesLogoutConfirmationAndReload`：subtitle 只含命令；actionbar 初始 `Attempts left: 3`；
    每秒只刷新 actionbar（title/stays 不重发、subtitle 不再刷新）；注册/登出重显/登录清除；**迟到 locale
    `onLocaleUpdate("zh_cn")` 重发 title+subtitle+actionbar 三件套（中文 actionbar 仍 attempts=3、无额外 chat），
    重复同 locale 为 no-op**。
  - `AuthFlowTest.chatThirdWrongPasswordKicksWithTooManyAttempts`：ClientHello 会话第 3 次错密 → KICK(25)+disconnect。
  - `IsolationSecurityPolicyTest`：见 §1/§5。
- 构建产物清单：`build/libs/` 仅 `UniLogin-1.0.0-1.20.4-Forge.jar`（21,646,741 B，SHA 见文首）。

---

## 3. 2026-12-25 retrofit 实现摘要（对照 RETROFIT_CHECKLIST / task-90）

### 3.1 提醒 UX（actionbar + i18n）

- **title**：常驻彩色 `[ Register ]`/`[ Login ]`（ASCII 方括号 + 逐字 teal→cyan→indigo→violet 渐变，
  `TitleFade(0, 1_000_000, 0)`）；每次 title/subtitle 重发都带同一 title。
- **subtitle**：只放命令提示（`/register <password> <confirm>` / `/login <password>`；10 语种全部去秒）。
- **actionbar**：真实 `ClientboundSetActionBarTextPacket`：
  `Time left: {seconds}s · Attempts left: {attempts}`（标签灰、数字金 bold、`·` 深灰；zh_cn
  `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`）。每秒 tick 重发（`ACTIONBAR_REFRESH_MS=1000`）；
  `remainingAttempts` 为服务端真实值：Register/Login 都显示 3；错密后立即 2→1（tick 检测到值变化即刷新，
  不必等下一秒）；`0xFF`/未知显示 0（认证后提醒已清）。
- **清除/重显**：认证成功、打开 GUI、`/login gui`、切 chat、interval=0、超时/踢出、断开 → `ClearTitles(true)`
  + 空 actionbar（`ForgeBridge.titleClear` 同发两包）；`/logout` 单条聊天行后重显 Login 三件套（attempts 重置 3）。
- **迟到 locale 三件套**：locale 改为事件驱动（`ServerboundClientInformationPacket` 的
  `handleClientInformation` TAIL → `rm.onLocaleUpdate`），不再每 tick 轮询 `player.getLanguage()`；
  `onLocaleUpdate` 在有效 locale 变化、UNAUTHENTICATED && CHAT && titleShown && persistent title && interval>0
  时立即 `startPersistentTitle`（重发 title+subtitle+actionbar，用新语言；authDeadline/attempts/challenge/
  guide 不动，GUI/chat 模式/interval=0/已认证不触发）。`hello=true` 首帧用 ClientHello locale，不被物理
  ClientSettings 覆盖；无 ClientHello 的迟到 ClientSettings 同样触发三件套刷新。
- **no-hello**：title/subtitle/actionbar 均不依赖 `s.hello`（原版包路径）；raw89-ux/i18n 均以无 ClientHello
  raw 客户端验证。
- **踢出顺序**：所有 kick 路径先 `clearTitle`（ClearTitles + 空 actionbar）再 disconnect；`prepareDisconnect`
  兜底对任何仍显示提醒的会话清一次。`S2C_KICK` 应用帧只发给 ClientHello 客户端（`s.hello`）；无 Mod/无 hello
  的 vanilla 客户端收到本地化 disconnect 文案（`Too many failed password attempts. Connection closed.`），
  与 1.20.4-Fabric 参考一致（raw89-ux `wrong3_kicked_vanilla_path` 断言无自定义 KICK 帧）。
- **display=chat / interval=0**：保持旧语义（10s 单行 chat 提醒含秒；interval=0 仅首次 guide，无周期提醒），
  raw38 13/13、raw0 3/3 回归通过。

### 3.2 默认 void + 硬冻结 + 纯 datapack

- `protocol.isolationMode` 默认/缺失/非法 → **`void`**（非法值 WARN 不回显原值）；显式 `lockdown` 保留。
  `safeSpawn`/`inventoryBackup` 同开时 `effectiveMode` 回退 lockdown（默认关）。
- `unilogin:void` 仍为**纯 datapack JSON**（`data/unilogin/dimension/void.json`、`dimension_type/void.json`），
  Java 只 `server.getLevel(key)` 查询；无 Java 维度注册/原版维度替代。Forge 20.4 自动加载；停服保存日志含
  `Saving chunks for level 'ServerLevel[world]'/unilogin:void`。
- 进入 void：SPECTATOR + 每 UUID 512 网格固定点（y=100，x/z 网格+0.5）；`enterVoidIfEnabled` 先置
  `voidActive=true`（关闭 pre-void 过滤）再切模式/传送，失败回滚并 `voidIsolationFailed=true`（warn-once；
  tick 不反复重试）；`tickSession` 增加自愈：loaded 且处于 UNAUTH、未 inVoid、未 failed、void 生效且维度已加载时
  自动补进 void（覆盖首入竞态与 reload）。
- **服务端硬冻结（无 250ms 节流）**：`handleMovePlayer` HEAD → `ForgeIsolationGuard.handleLockedMove`：
  - look-only 包放行并 `onLookPacket` 同步锚点 yaw/pitch（相机可转）；
  - 任意带位置包：若锚点未建则直接取消（冻结）；位移超出 eps（void `1e-4`，lockdown 0.001）**立即**
    `teleport(anchor, 当前 look)` 回拉并清零速度/fall/onGround；`handlePlayerAction` 等交互包由 allow-list
    拒绝并调度方块/背包 resync；
  - `ForgeEvents.onServerTick` **每 tick**（非 250ms）检查锚点/维度并回拉（`enforceVoidAnchor` 1e-4 / `enforceLock` 0.08），
    用当前 `getYRot/getXRot`（不重置视角），并清速度/fall/onGround/air/fire/hunger/容器；
  - `handleClientInformation` TAIL 重报 locale；`EntityTravelToDimensionEvent` 仅放行 void↔主世界。
- 认证成功/`/logout` 重锁/`/login gui`/重连救援：沿用并强化 void 回传（`leaveVoid` 先置 `returningFromVoid=true`
  再传送，`voidActive=false`；认证后 `applyOutcome` 回主世界锚点+原模式、清提醒、绿字；`/logout` 回锚点再入 void）；
  stale void playerdata 在 join 前 rescue 到主世界安全点（`setupAnchorAndRestore`）。
- **客户端本地移动锁（Forge 1.20.4 等价）**：`ClientEvents.onMovementInput` 订阅
  `MovementInputUpdateEvent`，在 `ClientState.isInteractionLocked()` 时清零 `Input` 的左右/前后脉冲、跳跃、
  潜行、left/right/up/down 等（该事件由 Forge 在 LocalPlayer.aiStep 中 **KeyboardInput.tick 之后**触发，
  避免 HEAD 清了又被键盘重填的 1.20.1 坑）；`ClientTickEvent` END 同时清零 deltaMovement/fallDistance/
  sprinting，并保留既有的 `MinecraftMixin`/`MultiPlayerGameModeMixin` 攻击/交互/弹窗守卫。鼠标视角不受影响。
  **未做真实 1.20.4 客户端全套逐键 `maxDev=0.00` 测量（UNVERIFIED，见 §6）；task-171 §0.3 已验解锁后 W 移动
  （dz=1.2/2.2）与解锁前静止。**

### 3.3 安全（对齐 1.20.1-Fabric f3976b5/742bbb1/810d6c2 口径）

- **P0 C2S allow-list（默认拒绝）**：`ServerGamePacketListenerImplMixin` 注入
  `shouldHandleMessage(Packet)` HEAD（`Connection.channelRead0` 在分发前调用）：锁定玩家仅允许
  `IsolationSecurityPolicy.LOCKED_C2S_ALLOW` 8 项：AcceptTeleportation、KeepAlive、ClientInformation、
  CustomPayload、ChatCommand、Chat、CommandSuggestion、**ChunkBatchReceived**（1.20.2+ 区块批流控 ACK，
  只含计数；不放行会令 void 区块配额停摆）。`ServerboundMovePlayerPacket` 三个嵌套子类交给专用冻结 guard；
  其余全部在进入任何 handler 前拒绝（移动、动作、交互、容器/背包/创造、告示牌/命令方块/结构/拼图、配方/交易/
  信标、载具/输入/能力、NBT 查询、聊天 ACK/session、资源包、pong、config ack、`TeleportToEntity` 等）。
  交互包（玩家动作/使用物品/交互）拒绝后按服务器线程调度 `ClientboundBlockUpdatePacket`（自身+上下）+ 背包
  resync，避免 ghost。
- **P0 spectate**：`handleTeleportToEntityPacket` 另有显式 HEAD cancel（锁定玩家；异常 fail-closed），
  且 allow-list 已先拒绝。raw89-sec 以 25 次 spectator-teleport 包验证 0 overworld chunk / 0 spawn / 0 position /
  0 respawn 泄漏，玩家留在 void 锚点且在线。
- **P1-2 join 窗口零泄漏**：`PlayerListMixin` 在 `placeNewPlayer(Connection, ServerPlayer, CommonListenerCookie)`
  HEAD 调 `ForgeEvents.prepareEarlyJoin` → 同步创建 Session（在 vanilla 发送 Login/overworld chunk/实体/位置之前）；
  `ServerCommonPacketListenerImplMixin` 拦截 `send(Packet)` / `send(Packet, PacketSendListener)`，对锁定且
  pre-void 的玩家丢弃 `ForgeLockedPacketFilter` 的 50 类世界/实体/位置/方块/粒子/声音/地图/边界包（含
  `ClientboundBundlePacket` 整包）。进入 void 前 `voidActive=true` 关闭该过滤，void 区块/位置正常送达。
  raw89-sec：`preWorld=[] prePos=0 preRespawn=0 preMap=0 preSpawn=0`；进入后 `map_chunk`（201 块）与 y=100
  position 正常；j 返回主世界同锚点。
- **P1 同名顶号**：`ServerLoginPacketListenerImplMixin` 仍拦截 `verifyLoginAndFinishConnectionSetup(GameProfile)`
  HEAD → `ForgeLoginGuard.rejectDuplicateLogin`（先于 `placeNewPlayer`/旧会话踢出）；同 UUID、同名、大小写变体
  与正版 UUID 冲突均在旧会话不受影响的前提下拒绝新连接。raw89-sec：exact/case-variant 新连接被拒（旧会话保持
  在线并可 `/register`/`/logout`），旧会话离开后正常重连。
- **P2 元数据隐藏/恢复**：
  - 入锁（会话创建）即 `metadataHidden=true`；出站过滤器对锁定会话（gated by `metadataBypass`）：
    `ClientboundPlayerInfoUpdatePacket` 重写为 **self-only**（官方构造器 `(actions, Collection<ServerPlayer>)`），
    其他玩家 update/remove 丢弃；BossBar、Team、Objective、Score/ResetScore、DisplayObjective、玩家聊天
    （PlayerChat/DisguisedChat）、Tab header/footer 丢弃；其他 `SystemChat` 仅在 UniLogin 自己发送的线程标记
    （`ForgeIsolationGuard.begin/endOwnSystemChat`，兼容无 `[UniLogin]` 前缀的错误文案）或文本含 `UniLogin`
    时放行，join/leave/服务器广播/他人聊天隐藏。显式 lockdown 也应用同一 metadata 过滤（比参考“lockdown 不隐藏”
    更严格；见 §6 偏差说明）。
  - 认证成功：`tickSession` 检测 `metadataHidden` → `ForgeBridge.metadataRestore`：完整在线玩家 player-info 初始化、
    `sendPlayerPermissionLevel`、全部 Team add、全部 Objective/Score 跟踪包、各 DisplaySlot 显示、所有该玩家为
    viewer 的 Command BossBar 直接 `ClientboundBossEventPacket.createAddPacket(bar)`、Tab header/footer
    （`ServerPlayer.getTabListHeader/Footer`）重发。
  - `/logout` 重锁：`relockAfterLogout` 主动 `ForgeBridge.metadataClear`（在 `metadataBypass` 下）：移除其他在线
    玩家、移除全部 Team、ResetScore+Objective remove、全部 DisplaySlot 清空、所有 viewer BossBar remove、
    Tab header/footer 置空；之后继续由过滤器隐藏新元数据；下次认证再次恢复。
  - raw89-meta：9/9 PASS（锁定期 0 Team/Scoreboard/BossBar、player_info 仅自己、无 B chat；认证后 Team/Objective/
    Display/Score/BossBar/全量玩家列表恢复；`/logout` 主动 remove/reset/clear；再 login 恢复；第二次 logout 再清）。
- **P2 别名**：`UniLoginCommands.register` 幂等（已有 root 跳过）；`UniLoginMod.startServer` 在 runtime/config
  就绪后调用 `UniLoginCommands.registerConfiguredAliases(server)` 补注册配置别名（`/l /reg /cp /ul` 默认即可用，
  自定义别名在启动后生效）。raw89-alias 6/6 PASS。
- **踢出 drain**：见 §3.1；`/logout` 重锁/管理员踢出同样清 title+actionbar 并先 leaveVoid 再断开。
- **登录/认证回归**：BCrypt-SHA256、RSA-OAEP-SHA-256/AES-GCM、nonce/replay、fail-closed 存储、限流、IP/账号封禁、
  TrueUUID 保守/SPI、在线/LAN 等 2026-12-24 基线与单测保持；raw full 23/23、command main 26/26 复跑通过。

---

## 4. 最终 jar 真实 Forge 1.20.4 服务端 raw E2E（2026-12-25）

服务端：真实 Forge **49.2.13** dedicated server（JDK 17，`.work/server-1.20.4`，仅安装本 jar），默认配置
`isolationMode=void / chatReminderDisplay=title / chatReminderIntervalSeconds=10`（生成配置见
`.work/e2e/finalfinal/config-defaults-restored.json`；测试后已恢复该默认并优雅停服）。
客户端：`minecraft-protocol@1.68.0` raw 无 Mod 客户端（`version:'1.20.4', auth:'offline'`，走真实 1.20.4
Login + Configuration `ping/pong` + Play）。脚本来自 1.20.4-Fabric 的 `raw89-*` 口径（对 Forge 源服务器运行）；
`raw89-ux-forge.js` / `raw89-lockdown-forge.js` 仅把旧的“本机 superflat 世界 y<50”断言改为 `50 < base.y < 200`
（本机 Forge 默认主世界出生 y≈69–73），其余断言未改。**结果 JSON 均已入库 `docs/evidence/`**，日志在
`.work/e2e/finalfinal/`。

| 场景（最终 SHA `50a1e8f3…`） | 结果 | 证据（`docs/evidence/`） |
| --- | --- | --- |
| raw 协议 full：Challenge→Hello→GUI→REGISTER/LOGIN→错密 remaining 2→重试 OK | **23/23 PASS** | `raw-full-23of23.json` |
| 无客户端聊天命令 main（register/login/changepassword/logout/unregister 默认拒绝/权限/占位符） | **26/26 PASS** | `command-main-26of26.json` |
| **raw89-ux**：默认 void 30 项——常驻彩色 title、命令 subtitle 无秒、actionbar 每秒递减、真实 Attempts 3→2→1、无 hello、look-only 放行、位置包立即回锚（1e-4）并保留 look、`/register` 回主世界/绿字/清提醒/可移动、`/logout` 单条重锁回 void+[Login]+attempts 3、三错踢（vanilla 无自定义 KICK 帧）、重连兜底+登录回移动后锚点 | **30/30 PASS** | `raw89-ux-30of30.json` |
| **raw89-i18n**：无 hello 迟到 ClientSettings `en→zh_cn→en` 三件套刷新（不改 attempts/不重复 guide）、zh 错密 attempts 2、zh /logout 重显、ClientHello `zh_cn` 首帧即中文（无非中文 title/actionbar） | **11/11 PASS** | `raw89-i18n-11of11.json` |
| **raw89-sec**：join→void 前 0 world/0 position/0 respawn/0 map/0 spawn；void 后区块+position 正常；25×spectate + 动作/能力/飞行 → 0 overworld 泄漏且在锚点在线；同名/大小写变体顶号只拒新连接、旧会话保留可注册；旧离开后重连正常；锁定期 player_info 仅自己、无 B chat/meta；顶号文案本地化 | **15/15 PASS** | `raw89-sec-15of15.json` |
| **raw89-meta**：锁定隐藏→认证恢复（player list/Team/Scoreboard/BossBar）→`/logout` 主动清除→再登恢复→再 logout 再清 | **9/9 PASS** | `raw89-meta-9of9.json` |
| **raw89-alias**：`/l /reg /cp /ul` 等别名锁定/认证路径 | **6/6 PASS** | `raw89-alias-6of6.json` |
| **raw89-lockdown**（显式 `isolationMode=lockdown` + RCON reload）：不建 void/留主世界、提醒正常、移动回拉、look 允许、认证后可动/可 logout 回 lockdown、再登录 | **9/9 PASS** | `raw89-lockdown-9of9.json` |
| `display=chat` 10s 单行 chat 提醒（无 title/actionbar） | **13/13 PASS** | `raw38-chat-13of13.json` |
| `chatReminderIntervalSeconds=0` 仅首次 guide，0 周期提醒 | **3/3 PASS** | `raw0-interval0-3of3.json` |

补充观测（诚实记录）：
- `raw89-sec` 的 `join_void_chunks_and_position_delivered` 曾在 22:05 的最终 jar 首跑因客户端只等了 ~2s 且
  **`ServerboundChunkBatchReceivedPacket` 尚未在 allow-list** 而 0 chunk；加入该 ACK 后连续 PASS（`voidChunks=201`）。
  修复前也偶发通过（首包 9 块已到）——属真实流控缺陷，已修，非单纯 harness 抖动。
- `raw89-ux` 的 `movement_allowed_after_register` 在 raw 客户端以每 120ms +0.5 格对角“瞬移”时偶发被
  原版 `handleMovePlayer` 的 “moved wrongly!” 拉回（`extraPos=1..3` 或 `moved wrongly` 告警），重跑 30/30；
  与前次没有进入 void/`snap` 的缺陷不同（当前 void 内 3 次位置包 3 次即时回拉、look yaw=90/pitch=12 保留均已 PASS）。
  raw 客户端非正常行走流；真实客户端在解锁后 W 移动已验（§0.3 real9/real10，dz=1.2/2.2），但未做全套逐键
  `maxDev=0.00` 测量（见 §6）。
- `raw89-sec` 曾出现客户端脚本 `Cannot read properties of undefined (reading 'x')` 的偶发解析/事件异常（15/15 重跑通过）；
  未发现服务端异常或泄漏。
- `raw89-*` 的 `DISCONNECT` 计数可能重复（packet + event 各记一次），判定用 `>0`；非产品问题。
- 本机 Forge 默认主世界 spawn y≈69–73（非 Fabric 参考的 superflat y<50）：仅 2 个脚本做了上述高度断言适配；
  所有 void 坐标/网格、回传锚点精确断言未改。
- 显式 lockdown（非默认）下不会进入 void、不送 title 的 actionbar？—— 仍按 title/10 发送 title+subtitle+actionbar
  （`raw89-lockdown` 断言通过）；元数据过滤在 lockdown 同样生效（较参考更严格，见 §6）。

---

## 5. 编译/静态/单元证据（除 E2E 外）

- `MixinWiringTest`：`unilogin.mixins.json` server 列表 =
  `[ServerLoginPacketListenerImplMixin, ServerGamePacketListenerImplMixin, ServerCommonPacketListenerImplMixin,
  PlayerListMixin]`，client = `[MinecraftMixin, MultiPlayerGameModeMixin]`，`mixins: []`，`refmap` 引用；
  refmap 含既有 4 个 Mixin 的 16 个 SRG 精确映射；新 Mixin 使用 official+SRG 双名 `remap=false`（不经 refmap），
  测试断言它们只在 server 列表。
- `IsolationSecurityPolicyTest`：真实类加载/反射交叉校验 allow-list、pre-void drop、locked-info drop、动作包禁止、
  `ForgeLockedPacketFilter` 代表性 `instanceof`（title/subtitle/actionbar/clear/system chat 不丢，
  `ClientboundSetDefaultSpawnPositionPacket` 丢弃）；1.20.4 不存在的 `ClientboundAddPlayerPacket`/
  `ClientboundPingPacket` 不在集合中。
- 预置安全矩阵：`AuthFlowTest.chatThirdWrongPasswordKicksWithTooManyAttempts`（ClientHello → 第 3 次错密
  KICK 25+disconnect，回归）；`CommandFlowTest` 聊天生命周期/管理命令/审计；`PremiumFlowTest` TrueUUID/SPI 保守；
  `StorageTest` SQLite WAL/H2；`ProtocolVectorsTest` 16 向量逐字节。全部在最终 clean build 通过。

---

## 6. 未验证项、限制与偏差（如实）

### 6.1 未验证 / 仅编译或静态
- **真实 Minecraft 1.20.4 客户端**：2026-12-26 task-171 已用真实 Forge 1.20.4 **dev runClient** 客户端验证
  P0/P1（§0.3：连接→Challenge→GUI open；chat `/register`→proactive OK→AUTHENTICATED/locked=false→W 移动
  dz=1.2；GUI submit→request-based OK→AUTHENTICATED→W 移动 dz=2.2；60s 超时踢出）。**仍未验证**：
  (a) 任何屏幕截图/视觉渲染（子代理会话 CUA `getApp` 审批不可用，无 `[Register]`/actionbar/GUI/void 天空截图；
  屏幕像素、眼睛按钮、854×480 小窗布局、void nonAir=0/entityCount=1 未看）；
  (b) W/A/S/D/SPACE/SHIFT/疾跑/飞行的全套 `maxDev=0.00` 逐键测量（仅验证解锁后 W 注入驱动下移动 1.2/2.2 格、
  解锁前无移动；输入冻结的服务端 clamp 由 raw89-ux 证明；`MovementInputUpdateEvent` 清除输入路径只在锁前期
  raw 测试/代码层验证，未在真实客户端按住实体键测 maxDev）；
  (c) 官方 installer 生产客户端（dev runClient 为 Mojmap 运行时 + scratch 专属 `mixin.env.remapRefMap`/
  `resourcesDir`/commons-logging 排除等；生产 jar = reobf/SRG+refmap 未以 installer 客户端启动）;
  (d) chat register 与 GUI submit 由 scratch 驱动器调用真实客户端 API 触发，非人工键入。
- **跨加载器实机互连**：未与 1.20.4-Fabric / 1.20.4-NeoForge 服务端实机互跑；相同 raw 协议字节/167 键/行为已分别
  由各分支自测（同版本三加载器同协议）。需集成/verifier 补跨加载器 raw/真实客户端验证。
- **超时（authTimeoutSeconds=60）**：raw `command-e2e --scenario timeout` 未跑；但 2026-12-26 真实 Forge 客户端
  real5 未认证等待 60s 后实测收到服务端 `Login timed out (60s). Please reconnect and log in.` 并断开
  （`Client disconnected with reason`），`timeoutKick` 的 ClearTitles→disconnect 路径已真实客户端验证。
  `s.hello` 的 KICK 帧分支仍未在真实 Mod 客户端触发过 timeout（工具类路径已单测）。
- **协议 AuthSubmit 第 3 次错密**：chat `/login` 三错已被 raw89-ux 完整覆盖；协议 AuthSubmit 的 exhausted 分支与
  chat 共用 `sendKick` 逻辑但只做过 1 次错密的 raw full + 单测；未单独 raw 复测第 3 次协议错密（UNVERIFIED）。
- **真实客户端 metadata 视觉（Tab/BossBar/计分板）**：raw89-meta 从包层验证隐藏/恢复/清除；真实客户端渲染未验。
- **Tab header/footer、非 CommandBossBar 的自定义 ServerBossBar**：仅恢复 `CustomBossEvents`（命令 BossBar）；
  其他模组自建 `ServerBossBar` 不在恢复范围。
- **TrueUUID 真实模组、MySQL/MariaDB/PostgreSQL 真实库、BUNGEE/VELOCITY 代理链路**：同 2026-12-24，仍只做代码路径/
  stub/单测；未真实联调。
- **实体/客户端 `void` 地形**：raw 验证了 201 个 `map_chunk`、y=100 位置、SPECTATOR、RESPAWN；未用真实客户端测
  “无任何方块/实体/其他玩家互不可见”的视觉断言。
- **`pending_restore`/`safeSpawn`/`inventoryBackup` 与 void 同开**：默认关闭，`effectiveMode` 回退 lockdown 有单测；
  组合实机未跑。

### 6.2 已知偏差 / 说明
- **显式 lockdown 元数据**：本分支锁定期（含显式 lockdown）统一隐藏其他玩家信息/元数据，且 `/logout` 主动清除；
  1.20.1-Fabric 参考在显式 lockdown 下保留旧式可见信息。这是更严格的超集（raw89-lockdown 9/9 仍过）；如需
  与参考完全一致，可在 `shouldFilterLockedInfo` 加 `MODE_VOID` 条件。
- **无 hello 客户端 KICK 帧**：按 1.20.4-Fabric 口径，`S2C_KICK` 应用帧仅 `s.hello`；vanilla/no-mod 客户端只收
  本地化 disconnect（`Too many failed password attempts. Connection closed.`），ClearTitles+空 actionbar 先行。
  `command-e2e-1204.js --scenario fail3` 旧断言要求 no-hello 必有 KICK 帧，已不适用；替代覆盖为
  raw89-ux `wrong3_kicked_vanilla_path`/`wrong3_kick_clears_actionbar`。
- **超时/关闭踢出** 是否发 KICK 也按 `s.hello` 门控（与 Fabric 一致）。
- **行动栏秒数**：基于 `authDeadline` 墙钟（`ceil((deadline-now)/1000)`），与 tick 时间无关；Challenge 轮换不重置 deadline。
- **默认世界 y≈69–73**：raw89-ux/lockdown 的高度断言已本地适配，见 §4。
- `safeSpawn` 之外的保护选项、旧 `titleSubtitle` bridge 方法保留兼容但不再用于每秒刷新。

---

## 7. 复现（最短路径）

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.20.4-Forge
.\gradlew.bat --console=plain clean build          # 57 tests；build/libs/UniLogin-1.0.0-1.20.4-Forge.jar

# 服务端（.work/server-1.20.4 已安装 Forge 49.2.13；mods 仅本 jar；默认配置 void/title/10）
#   启动：java @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.20.4-49.2.13/win_args.txt nogui
#   RCON：127.0.0.1:25905，密码见本地 server.properties（测试用一次性口令）
# 脚本（.work/e2e 与 scratch impl-1204-fabric\client）：
#   raw89-ux-forge.js / raw89-lockdown-forge.js（高度适配副本）、raw89-i18n.js、raw89-sec.js、raw89-meta.js、raw89-alias.js
#   unilogin-e2e-1204.js --label final-rawfull、command-e2e-1204.js --label final-command
# 运行示例：
node raw89-i18n.js --port 25904 --outDir <out> --logDir <logs>
node raw89-sec.js --port 25904 --rconPort 25905 --rconPass <pw> --outDir <out> --logDir <logs>
# 切换 lockdown/chat/interval：改 .work/server-1.20.4/config/unilogin/config.json 后 `unilogin reload`（rcon.js），
# 测试结束已恢复 void/title/10 并停服。
```

## 8. 提交与推送

- `632d156` `feat(ux): actionbar countdown/attempts, command-only subtitle, default void config`（Phase A）
- `9ba8d4d` `feat(ux,security): retrofit actionbar/i18n, default void hard-freeze and locked packet security`（Phase B/C）
- `ddcfa57` `fix(security): allow 1.20.2+ chunk-batch ACK for locked void spectators`
- `84dd899` `docs(verification): record 1.20.4-Forge task-90 retrofit, final jar and raw E2E`
- **`ac02f87` `fix(client): Forge channel version order + accept proactive OK auth result`**（task-171 P0+P1 代码+回归测试）
- `fee41de`/`769105d` task-171 docs/real-client 证据（`real-client-1204-*`）
- **`8bdb90b` `fix(security): defer move guard off the Netty thread (Forge MoveGuard A)`**（task-195 代码+`MoveGuardPolicyTest`）
- `1d0e3d7` task-195 docs/real-client 证据（`real-client-1204-moveguard-*`）
- **`dcbeaac` `fix(security): pre-clear client metadata before restore; recover lockdown anchor`**（task-219 代码+`MetadataRestoreOrderTest`+anchor 自愈）
- 本 VERIFICATION/README/CONTRACT/`docs/evidence/real-client-1204-moveguard-*` 随后的
  `docs(verification): record task-195 MoveGuard A fix ...` 提交；`origin/1.20.4-Forge` 已 push。
  最终 HEAD 见 `git log -1` 与回报消息（代码 commit `8bdb90b`；docs commit 为其子提交）。
- 工作区干净；`build/`、`.work/`、测试库/日志/密钥不入库；作者 `Codfish789 <codfish@codfish.top>`；
  分支 orphan（无 main 共同历史）；未修改 main 或其他分支/预览包。

## 9. 历史记录（2026-12-24 首次交付，保留索引）

- 首次交付：3 提交（`8e7ec17` 移植 / `e6355c6` SRG refmap + chat 三错 kick 修复 / `8c97009` 文档+证据，
  `9c21af4` wrapper 说明）；旧 jar `ff00ef94…`（21,623,788 B；36 tests）与旧 E2E（raw full 23/23、command
  main 26/26、fail3 8/8、raw40 24/24、void 22/22、hardening 22/22）。
- 工具链发现：Gradle 8.1.1 失败 → 8.8；Forge 49 SRG runtime → refmap；chat `/login` 第 3 次错密旧顺序 bug
  （`handleLoginFailure` 置 terminal 被通用 terminal 分支吞掉）在本分支 `e6355c6` 修复并加回归测试
  `chatThirdWrongPasswordKicksWithTooManyAttempts`；同缺陷在 1.20.1-Forge / 1.21.1-Forge 当时最终 jar 上由
  `command-e2e --scenario fail3` 实测复现（各 2 项 FAIL；已由对应分支后续提交修复），证据保留在
  `D:\Project\UniLogin-scratch\impl-1204-forge\evidence\`（`1201-forge-fail3.json`、`1211-forge-fail3.json`、
  `*-unlock-probe.json` 等）与 `chat-login-kick-fix.patch`。
