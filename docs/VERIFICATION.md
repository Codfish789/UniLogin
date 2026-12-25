# UniLogin 1.9.4-Forge — 验证记录（真实执行证据，2026-12-26）

> 分支：`1.9.4-Forge`（独立 orphan，从零构建；2026-12-26）。
> 契约基线：`main@406c08b`（`docs/contracts/`，Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 / Mod 1.0.0）
> + `docs/UX_STANDARD.md`（`main@83dac7916630ef435ef5d2523aa704c617ced0c1`，blob `2895d87d…`，与 main HEAD 逐字节一致）。
> 本文件只记录**实际执行**过的命令与结果；未验证项见 §8。证据目录（不随仓库提交）：
> `D:\Project\UniLogin-scratch\impl-1165-forge\`（下称 `scratch\`）。

## 1. 验证对象与环境

| 项 | 值 |
| --- | --- |
| 最终产物 | `build/libs/UniLogin-1.0.0-1.9.4-Forge.jar`（唯一产物） |
| 大小 / SHA-256 | **27,779,129 B** / **`84057217bb19705bb0915f10cb5929e93fda268c32985a3ab6a594cba6408fb6`** |
| 字节码/清单 | Java 8，`javap -verbose UniLoginMod` → `major version: 52`；`entries=7081`；`net/minecraft/*` / `net/minecraftforge/*` shaded = 0；含 `mcmod.info`（mcversion 1.9.4）、10 语种 i18n、coremod、bundled JDBC 驱动 |
| 构建 | JDK `C:\Program Files\Java\jdk1.8.0_503`；Gradle 4.9 wrapper；ForgeGradle `2.1-SNAPSHOT`（2.1.3-g6a7c715）；Minecraft 1.9.4 + Forge `1.9.4-12.17.0.1920-1.9.4`；MCP `snapshot_20160518` |
| 真实服务端 | 官方 Forge 1.9.4 installer 安装的 dedicated server（`scratch\server-194\`，`forge-1.9.4-12.17.0.1920-1.9.4-universal.jar`，JDK8）；`online-mode=false`；端口 `127.0.0.1:25594`、RCON `25595`（测试密码 `unilogin-e2e-rcon`，仅 scratch）；全新世界/数据库 |
| Raw 客户端 | Node v24.21.0 + `minecraft-protocol` 1.68.0（`version: '1.9.4'`，protocol 110，offline，不加载 UniLogin Mod）；harness 位于 `tests/e2e/` |

说明：1.8.9→1.9.4 的核心类/配置/协议/ClientRuntime 从 `1.8.9-Forge@b0a5a67` 复制后逐项适配（非 merge/cherry-pick；1.9.4 orphan 独立历史）；工具链/MCP/Forge 版本/包名/事件/核心类热重载/`authTimeoutSeconds` 重启要求等均按 1.9.4 实查重做。构建过程中先后修复：1.9.4 运行时缺失客户端 getter（`SPacketUpdateBossInfo.getOperation/getUniqueId` → 反射字段）、玩家查找（`PlayerList.getPlayerByUUID`/`getPlayerList()` 而非 1.8.9 `playerEntityList`）、coremod 目标（`PlayerList.allowUserToConnect`）、`@Mod(acceptedMinecraftVersions="[1.9.4]")`/`mcmod.info`、self-check SRG 名（`func_184587_cr` 等）。

## 2. 构建、产物与测试（实际执行）

```
JAVA_HOME=jdk1.8.0_503 ./gradlew.bat --no-daemon clean build --console=plain
```
结果：`BUILD SUCCESSFUL`；**83 tests / 14 test classes，0 failed / 0 skipped**；日志
`scratch\194-final-clean-build3.log`。`build/libs/` 仅有 `UniLogin-1.0.0-1.9.4-Forge.jar`
（`build/devlibs/` 的 sources jar 不交付）。产物检查：`entries=7081`、MC/Forge shaded=0、`major version: 52`。
ForgeGradle reobf 每次构建重写 ZIP 时间戳，整体 SHA-256 会随构建时间变化；最终 SHA 以本文件 §1 为准。
（先前验证构建 `bdac8d30…`、`c69f3321…` 为中间版本；最终代码含所有修复并以 clean build `c776b178…` 重新跑完整 E2E。）

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `api.ApiTest` | 4 | 公共 API/事件/SPI 语义 |
| `client.ClientRuntimeResetTest` | 3 | **同 JVM kick→重连重置**：`onConnectionEstablished/Closed` 清 `helloSent/kickPending/mode/guiOpen/guiShown/authenticated/pendingRequestId/errorKey/errorPh/lastLanguage`，idempotent；`helloSent`/`kickPending` 不清会跳过 ClientHello |
| `core.BCryptSha256Test` | 9 | BCrypt-SHA256 KAT/策略 |
| `core.PasswordPolicyTest` | 12 | 密码白名单/边界/不 trim |
| `core.ReminderStyleTest` | 5 | 167-key 标准、en/zh actionbar 精确文案、秒/次数、guard |
| `db.StorageTest` | 15 | SQLite WAL/只读池/写串行/H2/DDL/封禁/pending_restore/purge |
| `i18n.I18nAndConfigTest` | 7 | 10 语种 167 keys parity/占位符/默认配置/非法回退 |
| `protocol.ProtocolVectorsTest` | 7 | 16 个契约向量 wireHex 逐字节 |
| `server.AuthSessionPrecheckTest` | 4 | join 预检/会话状态机 |
| `server.GuardReconnectProbeTest` | 4 | EmbeddedChannel 真 Netty：每连接重新安装 guard；C2S allowlist；C07/TryUseItemOnBlock 负坐标 + 邻接 resync；C18/spectate 等拒绝；C15 locale；KeepAlive/movement/ConfirmTeleport 放行；旧通道惰性 |
| `server.OutboundInfoFilterTest` | 5 | locked meta/chat 隐藏策略：self-only Tab、Team/Scoreboard/display/header、他人 chat/join/death；**BossBar ADD/UPDATE drop** |
| `server.ResyncFilterTest` | 3 | 负坐标、世界高度边界、邻近落点（1.9.4 C08 拆分后的 TryUseItemOnBlock/`getDirection`） |
| `server.RuntimeNonBlockingSendTest` | 1 | **P0 死锁结构守护**：`UniLoginRuntime.class` 不含 `syncUninterruptibly` 等阻塞等待；`runSendOnEventLoop`/bypass wrappers 仍存在 |
| `server.UxFlowPolicyTest` | 4 | 绿色成功确认、logout 单行、reminder 策略 |

合计 **83**（14 类）。

## 3. 真实服务端 raw E2E（最终 jar + 全新世界：144 checks PASS（138 默认配置 + 6 timeout））

最终 clean build `c776b178…` 后，以 `run-final-194-e2e.ps1` 在全新世界/配置（默认 lockdown/title/10/120）上顺序运行
`tests/e2e/raw-e2e-194*.js`（protocol 110 raw）。汇总 `scratch\194-final-e2e-summary.txt`，结果 JSON
`scratch\194-final-results\`，逐脚本日志 `scratch\194-final-*.log`，证据 JSON 归档 `docs/evidence/`。

| 脚本 | checks | 结果 | 覆盖摘要 |
| --- | --- | --- | --- |
| `raw-e2e-194.js` (baseline) | 20 | **20/20 PASS** | FML `unilogin:auth` 收发；Challenge 帧/前缀/字段；ClientHello→ModeState；LOGIN unknown→ERR_NOT_REGISTERED→REGISTER→OK；已注册 LOGIN OK；wrong password→remaining 2→旋转 Challenge→correct OK |
| `raw-e2e-194-ux.js` (UX) | 26 | **26/26 PASS** | 常驻彩色 `[ Register ]` 标题 + 命令-only subtitle（无秒）+ 原生 actionbar `Time left: Ns · Attempts left: 3`（`SPacketChat` pos=2；灰/金/粗）；每秒只重发 actionbar（TITLE/TIMES/SUBTITLE 各 1 次）；单条 guide、title 模式无周期 chat；locked `block_dig` 丢弃+S23 resync；/register 单绿行+CLEAR/空 actionbar；/changepassword；CHAT `/logout` 单行+`[ Login ]`/新倒计时；新密码 /login+CLEAR；AuthSubmit 3 错 KICK25+先 CLEAR/空 actionbar；attempts 3→2→1 |
| `raw-e2e-194-retrofit.js` | 21 | **21/21 PASS** | no-ClientHello：宽限后单条 guide+原生 title/subtitle/actionbar；迟到 `CPacketClientSettings zh_cn` 三件套中文刷新（不重置 deadline、不重复 guide、不 clear）；`/reg` `/cp` `/l` 别名与 `/ul` 权限门禁；no-hello `/logout` 单条 zh 行；chat `/login` 错 1/2 即时 actionbar 2/1；第 3 次 KICK25+本地化 disconnect+先 CLEAR/空 actionbar；attempts 3→2→1 |
| `raw-e2e-194-submit-chat.js` | 9 | **9/9 PASS** | GUI 协商（ModeState GUI+OpenGui）；AuthSubmit REGISTER/LOGIN OK→恰 1 条绿色确认；错密无绿字；action 0→ERR_UNSUPPORTED_ACTION(19) 无绿字 |
| `raw-e2e-194-meta.js` | 25 | **25/25 PASS** | 有状态 meta：锁定期 Tab 仅自己、0 team/objective/display(19)/score/header-footer；他人 chat/join-leave/death 全隐藏；C18 spectate 拒绝；C07 负坐标丢弃+resync；auth 后 PlayerList+Team+Scoreboard(display/score) 恢复、他人 chat 可见、同 C07 不再被拦；`/logout` 单行+主动清 Team/Scoreboard/display/header+Tab 仅自己+Login 标题；`/l` 重登录再次恢复；同名/小写变体 dup 被拒且旧会话保留；旧会话离开后正常重连成功 |
| `raw-e2e-194-bossbar.js` | 9 | **9/9 PASS** | 真实 `WitherBoss` 原生 BossBar：locked ADD 丢弃（模型空，RCON testfor 证明实体存在）；auth 恢复重发 tracked ADD；`/logout` 主动 `SPacketUpdateBossInfo(REMOVE)` 清空模型；重锁期间无新包泄漏；`/login` 重新 ADD；认证状态 kill WitherBoss → 正常转发 REMOVE 清模型 |
| `raw-e2e-194-extra.js` | 28 | **28/28 PASS** | ① lockdown：title/guide/actionbar、无 respawn；负坐标锁定 `block_dig` 丢弃+S23 resync（RCON 仍 stone）、`block_place` 丢弃+clicked/adjacent resync（上方仍 air）、`use_item` 丢弃不踢；认证后（RCON creative，teleport-confirm 后）负坐标 break stone→air、place air→stone 且回 survival 后仍存在（持久）；② 并发 C03 movement spam + 已认证 `/logout`：2 轮 logout 回复 73ms/26ms（<2.5s），RCON list 即时响应，随后 `/login` 成功（无 server↔event-loop 死锁）；③ 半空 `/logout`（Rcon tp +12）→ anchor 落回地面 Y=59（`safeAnchorY`；下方实心块），连续 13s+ 以 `onGround=false` 位置包模拟 air 客户端不触发 floating kick（2 轮）；地面 `/logout` 位置不变（(-14.5,59,-15.5) 原样）且再 `/login` 正常；④ `display=chat`：初始单条 guide+10s 后单行带 `(109s)` 提醒、全程 0 title/actionbar；⑤ `interval=0`：仅 guide、无 title/actionbar/周期 chat；⑥ 显式 `isolationMode=void`：无 respawn/void 传送、title/actionbar 正常、仍收主世界 position/chunks（fail-safe lockdown） |
| `raw-e2e-194-timeout.js` | 6 | **6/6 PASS**（服务端以 `authTimeoutSeconds=10` 重新启动） | Challenge 广播 `authTimeoutSeconds=10`；title+actionbar（`Time left: 10s · Attempts left: 3`）；到点 disconnect 且本地化 `Login timed out`、不早于 5s；protocol KICK frame reason=26；先 `SPacketTitle(CLEAR)`+空 actionbar 再断开；无错误绿色确认 |

合计 **20+26+21+9+25+9+28 = 138**（默认配置/最终 jar） + **6 timeout** = **144 checks PASS**。
（上述 harness 的 `raw-e2e-194-extra.js` 在前一轮迭代运行中还验证了 `authTimeoutSeconds` reload 被拒
`1 invalid key(s) kept previous values: protocol.authTimeoutSeconds`，故 timeout 探针单独以重启配置运行，别于默认配置 120s。）

**Fresh 默认配置实测**：删除 `server-194\config` 后启动最终 jar，生成
`"isolationMode":"lockdown"`、`"chatReminderDisplay":"title"`、`"chatReminderIntervalSeconds":10`、
`"authTimeoutSeconds":120`（`scratch\194-final-fresh-server.log` 启动段 / 归档 `docs/evidence/final-fresh-server.txt` + `docs/evidence/config-default.json`）。
显式 `isolationMode=void`（reload）在服务器日志出现恰 1 条
`UniLogin: protocol.isolationMode=void is not supported on 1.9.4-Forge (no datapack/custom-dimension mechanism; no Java dimension or vanilla-dimension substitute is used) — falling back to lockdown`，
且 raw 行为仍为 lockdown（无 respawn/void teleport）；最终 jar fresh server 上 reload `isolationMode=void` 实测 WARN 计数 **1**（`docs/evidence/final-void-warn-server.txt`），restore lockdown 后 fresh reset 回默认。

## 4. 安全与稳定性要点（实测/审计）

- **C2S**：`InboundGuard` deny-by-default allowlist；1.9.4 新增 `CPacketConfirmTeleport`
  （否则服务端 `targetPos != null` 时 vanilla 跳过 right-click block placement；此点由 place 探针定位：
  认证后 raw 客户端未回 teleport-confirm 时 `processRightClickBlock` 在 `targetPos != null` 分支直接跳过 —
  InboundGuard 允许 ConfirmTeleport 后认证放置成功）。锁定 `CPacketPlayerDigging` / `CPacketPlayerTryUseItemOnBlock`
  丢弃并排程 S23 resync（clicked + `pos.offset(direction)` 邻接；负坐标/世界高度边界已测）；
  `CPacketPlayerTryUseItem` 丢弃；C18 spectate、C02 use_entity、窗口/创造/附魔/命令/补全/ResourcePackStatus 等全部不在 allowlist。
- **S2C**：`OutboundGuard` 在 encoder 之后、按 `Packet` 对象过滤；锁定 Tab self-only（`SPacketPlayerListItem`
  反射 entries/GameProfile/UUID）、隐藏 Team/Scoreboard objective/score/display(0–18)/header-footer/BossBar、
  他人 CHAT 类型与 SYSTEM join-leave/death（反射 `SPacketChat` byte type 字段，避开运行时缺 getter）。
  `runWithMetaBypass` / `runWithOwnChat` 包裹主动清除与 UniLogin 自身 chat。
- **有状态元数据**：`lockHideMetadata`（初始/重锁）与 `restoreHiddenMetadata`（auth）在 event loop 上发：
  PlayerList self-only / 全量 ADD_PLAYER；Team create+members(mode3)；objective create/scores/display 19 槽；
  BossBar REMOVE/ADD（跟踪 ADD 快照：`onBossBar` 反射 `Operation`/UUID 字段；锁定 ADD 被 drop 同时记录；
  `/logout` 按 UUID 发 REMOVE（反射置 `uniqueId`）；auth 重放 ADD；kill 时服务器 REMOVE 正常转发并清理记录）。
  `lockHideMetadata`/restore 全在锁定状态变化时异步（fire-and-forget event loop）发送；实测 §3 meta/bossbar。
- **防顶号**：`LoginGuardCoremod` ASM 转换 `net.minecraft.server.management.PlayerList.allowUserToConnect(SocketAddress,GameProfile)`
  HEAD（descriptor 匹配；`@MCVersion("1.9.4")`）；真实服启动日志 `coremod: pre-login duplicate-session guard installed on net.minecraft.server.management.PlayerList`；
  raw meta 验证同名/小写变体拒绝且旧会话保留、旧会话离开后可重连。
- **三错踢/清屏**：`fail3`（AuthSubmit）与 `retrofit`（chat）第 3 次错误 → CLEAR + 空 actionbar → KICK25 →
  localized disconnect；no-hello 路径为本地化 disconnect（不依赖不可解析自定义帧）；timeout 同理 KICK26。
- **P0 死锁（2026-12-26，lead 通报同源）**：`runSendOnEventLoop` 由 `submit(...).syncUninterruptibly()`
  改为 `eventLoop().execute(task)`（fire-and-forget）；bypass/ownChat ThreadLocal 在 event-loop task 内设置。
  `RuntimeNonBlockingSendTest` 检查生产 class 无 `syncUninterruptibly/CountDownLatch/Future.get`；
  raw `extra` 并发 phase 在认证后持续发送 C03 `position_look`（15ms 间隔）同时 `/logout`，2 轮均 <100ms 回复、
  RCON list 即时、`/login` 成功；日志曾出现单次 "Can't keep up ... 2746ms behind" 负载抖动后恢复，无 watchdog 杀服。
- **P1 半空 anchor/floating**：`safeAnchorY` 向下最多 64 格找实心 full block + 上方两格非固体；无则回退当前 Y；
  重锁时 mix motion/fall/onGround 清零（既有 `enforceProtection`）。raw `extra`：tp 至 y+12 后立刻 `/logout`，
  teleport 到地面 Y=59（地面 below 实心），随后 13.5s 持续发送 `position` `onGround=false` 无 KICK（2 轮），
  地面 logout 坐标保持 (-14.5,59,-15.5) 无跳变，再 login 正常。
- **P1 客户端同 JVM 重连**：`ClientRuntime` 新增 FML `ClientConnectedToServerEvent` / `ClientDisconnectionFromServerEvent`
  处理（注册于 `ClientEvents`），`KICK` 处理器清 `helloSent`，`onClientTick` 在 `!live` 时对任意脏状态
  （challenge/authenticated/helloSent/kickPending/incompatible/guiOpen/guiShown/pendingRequestId/mode/errorKey/errorPh）
  执行 `resetForNewSession`（不再要求屏幕为 null/GuiMainMenu 且 challenge/authenticated 非空）；`resetForNewSession`
  同时清 `errorPh` 并保留 `lastLanguage` 在连接事件清空。`ClientRuntimeResetTest` 3 tests。**真实客户端未实机**（§8）。
- **不可取消事件审计（P0 同源）**：1.9.4 Forge 字节码/注解实查：
  - `LivingSetAttackTargetEvent` **非 @Cancelable** → 不得 setCanceled；`onTarget` 在该事件（`EntityLiving.setAttackTarget` / `EntityLivingBase.setRevengeTarget` 赋值后触发）中清 `EntityLiving.setAttackTarget(null)`（重入 null 目标被忽略）与 `EntityLivingBase.setRevengeTarget(null)`；`PlayerInteractEvent` 基类亦非 @Cancelable（实际服务端子类 LeftClickBlock/RightClickBlock/RightClickItem/EntityInteract* 可取消）→ `onInteract` 防御性 try/catch。
  - 其余取消事件：AttackEntityEvent、LivingAttackEvent、LivingHurtEvent、LivingFallEvent、EnderTeleportEvent、ItemTossEvent、EntityItemPickupEvent、PlayerDropsEvent、ServerChatEvent、CommandEvent、GuiOpenEvent 均 @Cancelable（1.9.4 universal jar 实查）。
  - 1.16.5-Forge 同类修复已另交付：`21bc42164c64ef7aea7c91355687bc96b6d2ecfd`（onTarget 清 MobEntity target/lastHurtBy；ClientEvents 捕获 RightClickEmpty/LeftClickEmpty 非 @Cancelable；新增 EventCancelabilityAuditTest 3 tests，73 tests）。
- **1.9.4 主体 API self-check**：`verifyRuntimeApi`（12 个 1.9.4 SRG 名，含 `func_184587_cr isHandActive`、`func_184602_cy resetActiveHand`、`func_184204_a changeDimension`）通过。

## 5. 与基线/参考实现的偏离与 1.9.4 适配

1. **无 datapack void**：1.9.4 无自定义维度数据包机制 → 不实现 void、不 Java 注册维度、不用原版维度/远坐标等效；默认 lockdown；显式 void 单条 WARN+fail-safe lockdown（§3/§4 实测）。
2. **actionbar**：1.9.4 `SPacketTitle.Type` 仅 TITLE/SUBTITLE/TIMES/CLEAR/RESET（无 ACTIONBAR）；使用 `SPacketChat(ITextComponent,(byte)2)` 原生 overlay；清空用 `SPacketTitle(CLEAR)` + `SPacketChat("",2)`。
3. **1.9.4 映射/包名**：`SPacketChat/SPacketTitle/SPacketPlayerListItem/SPacketScoreboardObjective/SPacketUpdateScore/SPacketDisplayObjective/SPacketTeams/SPacketPlayerListHeaderFooter/SPacketUpdateBossInfo/SPacketCustomPayload`；C2S `CPacketPlayer/CPacketPlayerDigging/CPacketPlayerTryUseItemOnBlock/CPacketPlayerTryUseItem/CPacketClientSettings/CPacketCustomPayload/CPacketConfirmTeleport/CPacketSpectate` 等；MCP `snapshot_20160518`；MCP 官方名 `EntityPlayerMP` 等保留。
4. **1.9.4 运行时缺客户端 getter**：`SPacketUpdateBossInfo.getOperation()/getUniqueId()` 在 dedicated 运行时抛 `NoSuchMethodError`（`func_186902_b` 等）→ `onBossBar` 改为按类型反射字段；`SPacketPlayerListItem.getEntries/getAction` 与 `SPacketChat` type/sender、`TranslationTextComponent` key 均按 SRG 字段反射（继承 1.8.9 做法并实测）。
5. **玩家查找**：1.9.4 `PlayerList` 无 `getPlayers()`；使用 `getPlayerByUUID(UUID)` 与 `getPlayerList()`（**不能**用 1.8.9 的私有 `playerEntityList` 反射字段，运行时字段名为 SRG）。
6. **coremod 目标类**：`ServerConfigurationManager.allowUserToConnect` → `PlayerList.allowUserToConnect`（descriptor 不变）；`@MCVersion("1.9.4")`；`@Mod acceptedMinecraftVersions="[1.9.4]"`、mcmod.info mcversion 1.9.4。
7. **事件**：`ForgeEvents` 改用 1.9.4 getter（getEntityLiving/getSource/setAmount/setDistance/getTarget/getPlayer/getMessage/getSender/getCommand/getParameters）；`LivingSetAttackTargetEvent` 清 target/revenge（见 §4）。
8. **移动/视角/同步**：`p.connection.setPlayerLocation`、`p.changeDimension`、`p.isHandActive/resetActiveHand`、`p.worldObj`；`CPacketConfirmTeleport` 必须允许（且 raw 客户端需自行确认 teleport，否则 vanilla 跳过 right-click placement——测试脚本模拟真实客户端已确认）。
9. **稳定性修复**：§4 的 P0 死锁（1.9.4 独有的 server-thread 等 Netty 模式；1.16.5 无此调用）、P1 safeAnchorY、客户端重连 reset（1.16.5 审计已有 LoggedIn/Out reset + kick 清 helloSent，无同构缺陷，未改）。
10. **BossBar**：1.9.4 无 `/bossbar` 命令；用真实 `WitherBoss`（`summon WitherBoss` → `BossInfoServer`）验证。非 Wither 的自定义 BossBar 未验；重放 ADD 快照的 percent/name 可能是旧值，后续服务器 UPDATE 会修正（限制）。
11. `protocol.authTimeoutSeconds` 1.9.4 config reload 拒绝（保持重启生效）→ timeout 探针以重启配置单独运行（10s，config 最小值）；`chatReminderDisplay/interval/isolationMode` reload 生效（实测 reload 成功）。
12. 1.9.4 默认 `authTimeoutSeconds=120`（继承 1.8.9 legacy 默认；契约默认 60 的版本差异已在此记录）。

## 6. 1.8.9/1.16.5 同源审计回报（给 lead）

- **1.8.9-Forge 注解实查**：`LivingSetAttackTargetEvent` 非 @Cancelable；`PlayerInteractEvent`（1.8.9 单个类）@Cancelable、GuiOpenEvent/AttackEntity/LivingAttack/Hurt/Fall/EnderTeleport/ItemToss/EntityItemPickup/PlayerDrops/ServerChat/CommandEvent 均 @Cancelable → 只需修 `onTarget`（清 target/revenge，不 cancel）。
- **1.16.5-Forge**：已修复并推送 `21bc421…`（73 tests；详见其 VERIFICATION §10）：
  `LivingSetAttackTargetEvent` 非 @Cancelable → onTarget 清 `MobEntity.setTarget(null)`/`setLastHurtByMob(null)`/`setLastHurtByPlayer(null)`；
  `ClientEvents.onLocalInteract` 捕获 `RightClickEmpty/LeftClickEmpty` 非 @Cancelable 的 setCanceled 崩溃；新增 3 个注解审计 tests。
  其 `ClientEvents` 已有 LoggedIn/LoggedOut `ClientState.reset()` + kick 清 helloSent + tick reset，未发现同 JVM 重连 bug；无 `syncUninterruptibly`/Netty 阻塞调用（grep 实查）。
- **1.9.4-Forge**：同 P0/P1 均在本分支修复（§4）；1.8.9 的死亡/hover 相关事件未改动。

## 7. 证据索引

- 构建/产物：`scratch\194-final-clean-build3.log`、`scratch\194-final-fresh-server.log`（归档 `docs/evidence/final-fresh-server.txt`）、`docs/evidence/config-default.json`；`docs/evidence/final-void-warn-server.txt`（最终 jar fresh reload void：日志恰 1 条 WARN；`scratch\194-final-void-warn-server.log`）。
- 最终 E2E：`scratch\194-final-e2e-summary.txt`、`scratch\194-final-results\`、`scratch\194-final-logs\`、
  `scratch\194-final-{baseline,ux,retrofit,submit-chat,meta,bossbar,extra,timeout}.log`；
  归档 `docs/evidence/raw-e2e-194-*.json`（每脚本最终 PASS JSON）。
- 诊断过程：`scratch\194-compile*.log`（1.8.9→1.9.4 移植编译日志）、`194-boss-try*.log`（Wither ID 探查）、
  `194-place-probe*.log`（teleport-confirm → 认证放置定位）、`194-e2e-extra-try*.log`（iterative）。
- 复跑：见 `tests/e2e/README.md`；PS 编排 `scratch\run-final-194-e2e.ps1`，服务端启停 `scratch\restart-194.ps1`
  （`-Fresh` 清 world/config/logs），RCON `scratch\client\rcon-194.js stop`。

## 8. UNVERIFIED / 未验证项与限制

**本轮没有启动真实 1.9.4 客户端**（无 1.9.4 真客户端资产/未实机）。仅真实 dedicated server + protocol-110 raw 客户端 + 单测/静态审计：

- 真实客户端 GUI（彩色 title 渐变观感、actionbar overlay 实际显示位置、眼睛按钮 20×20/tooltip/布局 854×480、Esc/Enter/Tab、可点击 `[Window login]`）、客户端 Mod 加载、`ClientRuntime`/`ClientEvents` FML 连接事件在真客户端中的行为、`ClientRuntimeResetTest` 的真实 kick→重连→ClientHello→`/login gui` 全链路（单测只验证状态字段重置逻辑）、真实 locale 三件套视觉、真实手持键（W/A/S/D/space/shift）本地移动锁与 maxDev=0.00、真实客户端本地预测/ghost、真实 GUI 成功绿字显示。
- 真实僵尸/怪物锁敌与击退→`/logout` 场景：1.9.4 `onTarget` 清 target/revenge 的事件路径与 `safeAnchorY` 用 raw 模拟（tp 半空→logout→13s air 包→无 kick）验证；未用真实 1.9.4 客户端观察 mob 行为、真实击退/生命/踢线提示；`onInteract` 真实右键视觉/真实手持物品预测未实测（raw block_place 在 teleport-confirm 后成功）。
- `online-mode=true` 正版认证/premium auto-login/`enableInOnlineMode`、TrueUUID/代理（`proxy.mode` 未实现）、非 SQLite JDBC（MySQL/MariaDB/PostgreSQL 仅编译；H2 单测）、LAN 单人/局域网设置、BossBar 非 Wither 源、`safeSpawn`/`inventoryBackup`（本分支不支持，配置校验拒绝/回退 lockdown）。
- 真实客户端 `/logout` 在 GUI 模式的视觉、`/login gui` 实际弹窗、`display=chat` 可点击按钮的视觉、死亡/重生、骑乘、末影珍珠等移动边界（服务端事件/allowlist 代码路径存在但未逐项 raw）；跨重启持久化/停服 WAL `关闭` 检查见 §3/§6（未做断电测试）。
- 性能/压测：并发多个真实客户端、超长运行、GC/网络抖动下 watchdog 边界（一次 try6 出现 "Can't keep up 2.7s" 后恢复，try7 及最终全套未复现；非死锁）。

**已知非阻塞残余**：`SPacketUpdateBossInfo` ADD 快照重放可能短暂显示旧 percent/name（等服务器 UPDATE 修正）；1.9.4 无 `/bossbar` 命令，BossBar 验证仅 WitherBoss；自定义 `ServerBossBar`/modded bar 不在验证范围；`authTimeoutSeconds` 需重启生效；1.8.9 时代已记录的限制（RT-06/RT-07 等）不适用于本分支或未重新审计。
