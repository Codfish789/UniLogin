# UniLogin 1.17.1-Forge — 分支契约声明

> 本文件声明 `1.17.1-Forge` 分支对项目冻结契约的遵守与增补偏差。主契约与增补规范全文见
> [docs/contracts/](docs/contracts/) 与 [docs/UX_STANDARD.md](docs/UX_STANDARD.md)（均为 main 的逐字节副本）。

## 1. 分支与契约基线

- 分支：`1.17.1-Forge`，**独立 orphan 分支（无共同历史）**；不与任何其他分支 merge/rebase/cherry-pick。
  未修改 main、其他 worktree、契约原文或任务书；作者/提交者 `Codfish789 <codfish@codfish.top>`。
- 契约冻结基线：`docs/contracts/` 与 main@`406c08b`（Spec/Protocol/Schema/API/RUNTIME/I18N_KEYS/protocol-vectors）逐字节一致；
  `docs/acceptance/FIRST_BATCH.md` 与 main 一致；根 [LICENSE](LICENSE) 为 MITNC-1.0 原文。
- UX 增补：`docs/UX_STANDARD.md` 与 main@`4F90AA80A5BA2F716102C50BA8E5B8E12609D48E25DBD68401D7BD9CCFA65EF0`
  逐字节一致（2026-12-25 用户最终口径：actionbar 承载倒计时/尝试次数、10 语种、迟到 locale 刷新、默认 void + 完全冻结、
  datapack-only 维度、task-76 安全补强）。
- 产品实现基于 `1.19.4-Forge` 完成态的**文件级适配**（非 git 历史关系）；真实 API 按 Minecraft 1.17.1 / Forge 37.1.1。

## 2. 版本与产物

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| groupId / base package | `io.github.codfish789` / `io.github.codfish789.unilogin` |
| Mod ID / 显示名 | `unilogin` / `UniLogin` |
| Minecraft / Forge | 1.17.1 / 37.1.1（`family` 37，Java 17，major 61） |
| 协议通道 | `unilogin:auth`（wire = `[u8 type] \|\| appFrame`） |
| 产物 | **仅** `build/libs/UniLogin-1.0.0-1.17.1-Forge.jar`（Universal：dedicated server + 可选客户端同一 jar） |

最终产物：21,632,949 字节，SHA-256 `15d7980cc3417a4b78b50477acb1f730c287a22433d995371ef0df8f7c2d1e8d`（提交 `4af4fa7` 的源码构建）。
`build/devlibs/` 的不带 shade 中间产物不是交付物；`build/`、`run/` 等不入库（见 `.gitignore`）。

## 3. 继承契约的实现范围

- **协议**：`ULGN` 魔数 / u16be protocolVersion=1 / 消息类型；S2C Challenge/ModeState/OpenGui/AuthResult/Kick/Error，
  C2S ClientHello/ModeSwitch/AuthSubmit；RSA-2048 OAEP-SHA-256（MGF1-SHA-256）+ AES-128-GCM，AAD=`unilogin:auth:v1`||requestId，
  nonce 一次性原子消费、重放/过期/格式/在途/冷却/限流/违规 8 次；版本不匹配优雅降级。
- **Schema 1**：SQLite WAL（NORMAL）+ 只读池 + 串行写队列 + 停服排空/checkpoint；accounts/ip_bans/pending_restore/meta/audit；
  H2/MySQL/MariaDB/PostgreSQL DDL；fail-closed 存储错误；BCrypt-SHA256(cost 12) 通用 80 字符；
  密码白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`、6–64、不 trim、不静默截断、拒绝空格/控制字符/非白名单。
- **API 1.0.0**：`io.github.codfish789.unilogin.api` 的 `UniLoginAPI`、事件、枚举、`PremiumVerifier` SPI；线程/失败语义按 API.md。
- **RUNTIME**：所有配置键与默认值、命令与别名（`/login|l`、`/register|reg`、`/changepassword|cp`、`/logout`、
  `/unregister`、`/unilogin|ul` 管理命令）、OP4 与权限、临时封禁/单 IP 注册/IP 会话（默认关、TTL 30min）/代理 fail-closed/
  TrueUUID 保守/在线与 LAN/审计脱敏/10 语种。
- **UX_STANDARD**：见 §4。
- **task-76 安全补强**：见 §5。

## 4. 对冻结基线的增补/偏差（均来自 main 的 UX_STANDARD 与用户新要求）

1. **默认隔离模式改为 `void`**：`protocol.isolationMode` 默认 `"void"`（fresh config 写入 `void`）；仅显式
   `"lockdown"` 使用旧模式；非法值回退 `void`+WARN。与 `protection.safeSpawn`/`inventoryBackup` 同开时回退 lockdown。
   （`docs/UX_STANDARD.md` 顶部与 §5.2/§1 为最新口径；文中残留的一行“默认 lockdown”为历史文本，以用户 2026-12-25
   最新要求与顶部声明为准。）
2. **void 维度只由 datapack 定义**：`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`
   内嵌 jar 自动加载；**不在 Java 注册任何维度/World/ModDimensions**（无 `Registry.register`、`DimensionType`、
   `ServerLevel` 创建）。Java 仅 `server.getLevel(ResourceKey.create(Registry.DIMENSION_REGISTRY, ...))` 查找与 `teleportTo`。
   无传送门/命令入口（`EntityTravelToDimensionEvent` 仅允许锁定隔离逻辑送入 void）。
3. **void 完全冻结（2b2t 等待服）**：SPECTATOR + 512 格网格专属点；tick 每 tick 校验/拉回（容差 1e-4）+ 任何带位置
   的移动包在 `handleMovePlayer` HEAD 取消并立即回 anchor（无节流）；零 velocity/onGround/no fall；纯旋转包放行（允许环顾、
   不重置视角）；客户端可选 `InputMixin` 清零移动输入 + 残余速度清零；不能离开 void（`allowSessionTravel`）；
   认证后恢复原维度/位置/游戏模式；`/logout` 重进；超时/kick/断开回传 + 重连 stale-void 兜底。
4. **提醒迁移到 actionbar（2026-12-25）**：title 常驻彩色渐变 + 方括号；subtitle 仅命令（无秒数/次数）；
   `actionbar` = `Time left: {seconds}s · Attempts left: {attempts}`（数字金 bold、标签灰；Register/Login 都显示；
   真实 `remainingAttempts` 3→2→1；0xFF 时 timeOnly）；每秒（20 tick / `ACTIONBAR_REFRESH_MS=1000`）重发；
   title fade(0,1_000_000,0)，每秒不重置 title；清理由 `ClearTitlesPacket(true)` + `SetActionBarTextPacket("")`。
   vanilla/无 ClientHello 路径同样执行。`display=chat` 与 `interval=0` 语义保持。
5. **迟到语言变化刷新全部提醒**：`onLocaleUpdate` 检测有效语言变化后重发 title + subtitle + actionbar（新语言）。
6. **i18n 键数 168**：166→168（新增 `unilogin.reminder.actionbar`、`unilogin.reminder.actionbar.timeOnly`；10 语种
   全量本地化，带 `{seconds}`/`{attempts}`，灰标签 + 金 bold 数字）；`unilogin.reminder.subtitle.*` 去掉 `{seconds}`。
   旧 166 键基线见 `docs/contracts/I18N_KEYS.md`（冻结；增补键记录于此与 README/VERIFICATION）。
7. **GUI/提醒文案**：按 UX_STANDARD §2/§3（表单名标题、眼睛按钮、Time/Attempts 位置、中性切换按钮、短 guide、
   单条 logout、绿色成功确认）。1.17.1 无 `Tooltip`/`Button.builder`，以等价 `OnTooltip` 回调实现 tooltip。
8. **Mixin / 打包细节**：`unilogin.mixins.json` 的 `server` 列表 3 个（登录守卫、Tab+移动冻结+出站过滤、
   `ConnectionMixin` C2S deny-by-default）；`unilogin.client.mixins.json` 仅 client（`InputMixin`）；
   `META-INF/MANIFEST.MF` 带 `MixinConfigs`/`MixinConnector` 与 `UniLogin-{Spec,Protocol,Schema,API}-Version`。
9. **日志实现**：全部使用 Log4j2 API（1.17.1 Forge 的 SLF4J 1.8 binding 对模组不可见导致日志 NOP）；审计仍写
   `logs/unilogin-audit.log` 并通过 `LogRedaction` 脱敏。
10. **构建适配**：Gradle 7.6.4 wrapper + ForgeGradle 5.1.77（`official` 1.17.1）；不声明 `minecraft.runs {}`
    （ForgeGradle 5.1.77 的 run 配置编译任务绑定 Java 16 工具链，与 Java 17 目标冲突）；真实服务端由官方 Forge installer 运行。

## 5. task-76 安全补强（用户 2026-12-25 安全审计要求）

- **P1-2 预隔离过滤**：连接创建即登记 pre-void；进入 void 前由 `ServerGamePacketListenerImpl.send` HEAD 丢弃世界数据/实体/
  方块/粒子/声音/地图/世界边界/位置等包（不丢 login/respawn/custom payload/keep-alive/chat/title/subtitle/actionbar/
  inventory/recipes/commands）；进入 void 或认证/豁免/回退 lockdown 后立即解除。`PlayerInfoPacket` 特殊处理：
  锁定期与预隔离期裁剪为仅自己；认证后 `restorePlayerList` 重发完整 Tab。
- **P0-1 C2S deny-by-default**：`ConnectionMixin` 在 `Connection.channelRead0` HEAD 拦截锁定/预隔离玩家的 serverbound play 包，
  仅放行最小 allowlist（见 `IsolationSecurityPolicy.LOCKED_C2S_ALLOW`）；`ServerboundTeleportToEntityPacket`（原版
  spectate）、创造背包、容器点击、NBT/方块实体查询、命令方块/结构/拼图方块、能力、配方/书/告示牌、骑乘等一律丢弃。
- **P0-2 同名顶号**：`ServerLoginPacketListenerImplMixin` 在 `handleAcceptedLogin` HEAD（vanilla `createPlayer` 之前）拒绝
  UUID/大小写不敏感同名的重复连接，旧会话保留；新连接收到本地化断开原因。
- 上述机制与常量在 `IsolationSecurityPolicy`（纯 Java 表）、`LockedPacketFilter`（1.17.1 类字面量）、
  `IsolationSecurityPolicyTest`/`MixinWiringTest` 单测与 raw `security-1171.js`（21/21）中验证，证据见 VERIFICATION §5。
- **task-96（Fabric task-91 同步）**：`/logout`/`/unregister` 重锁时主动清除客户端已收到的 Team / Scoreboard(sidebar) /
  BossBar（Team remove、score remove、objective remove、19 个 display 槽置空、viewer 命令 BossBar remove，server 端
  viewers/状态不变），并 `REMOVE_PLAYER` 隐藏他人 Tab；清除包经 `ForgeLoginGuard` 的 `META_BYPASS` 窗口放行。锁定/预隔离
  期间 `ClientboundSetPlayerTeamPacket/SetObjectivePacket/SetDisplayObjectivePacket/SetScorePacket/BossEventPacket`
  一律丢弃（初始 locked 无 meta）；认证成功 `restoreScoreboardAndBossBars` 重发 Team/displayed objective/scores/
  BossBar，`restorePlayerList` 恢复完整 Tab；反复 logout→login 周期重复。`void` 模式生效，显式 `lockdown` 保持旧行为。
  1.17.1 关键点：`ClientboundSetScorePacket` 构造器实参顺序为 `(Method, objectiveName, owner, score)`（与字段名顺序相反）。
  单测 `ReminderFlowTest.relockClearsMetadataAndAuthResyncsAcrossRepeatedCycles`、`IsolationSecurityPolicyTest`；
  raw 有状态 `meta-1171.js` 12/12（VERIFICATION §9）。
- **task-104（锁定信息通道补齐，对齐 1.17.1-Fabric task-95）**：锁定+void 且非 bypass 时选择性过滤 1.17.1 唯一的
  `ClientboundChatPacket`（`ChatType.CHAT` 非零 sender=他人聊天；`SYSTEM` 可翻译 `multiplayer.player.joined/left/
  joined.renamed` join/leave 与 `death.*` 死亡消息；保留 UniLogin `SYSTEM` 字面反馈、零 sender CHAT、命令反馈、
  `GAME_INFO`、title/actionbar）；`ClientboundTabListPacket` + `ClientboundPlayerCombatKillPacket` 加入
  `LOCKED_INFO_S2C_DROP`；`/logout` 重锁主动发空 Tab header/footer。1.17.1 关键点：`ServerPlayer.sendMessage` 走
  **2 参** `send(Packet, GenericFutureListener)`（SRG `m_9831_`），`ServerGamePacketListenerImplMixin` 必须同时注入
  1 参 `send`（`m_141995_`）与 2 参重载，否则聊天/系统消息绕过过滤器（已实测踩坑并修正）。显式 `lockdown` 不变；
  raw 有状态 `chat-1171.js` 20/20（VERIFICATION §10）。
- **task-124 P0（Forge 事件可取消性审计）**：javap 审计 Forge 37.1.1 全部被取消事件：20 个 `@Cancelable`（
  Command/ServerChat/EntityMount/EntityTravelToDimension/ItemToss/LivingAttack/LivingHurt/LivingDamage/
  LivingEntityUseItem.Start/Tick/AttackEntity/EntityItemPickup/PlayerInteract 的 EntityInteract/
  EntityInteractSpecific/LeftClickBlock/RightClickBlock/RightClickItem/BlockEvent.BreakEvent/
  EntityPlaceEvent/InputEvent.ClickInputEvent）可取消；**`LivingSetAttackTargetEvent` 不可取消**（1.8.9 同类 P0），
  `PlayerContainerEvent(.Open)`、`PlayerSleepInBedEvent`、`PlayerInteractEvent` 基类与 `LeftClickEmpty`/
  `RightClickEmpty` 亦不可取消。修复：`onTarget` 改清 `Mob.setTarget(null)`+`setLastHurtByMob(null)`+
  `setLastHurtByPlayer(null)`+`NeutralMob` anger，不 cancel；`onServerTick` 所有维度每 tick 清扫旧 target/lastHurtBy*/
  anger（含锁定前已有目标、`/logout` 重锁）；`cancel()` 先查 `isCancelable()`；`onContainerOpen` 走 next-tick
  `closeContainer()`、`onSleep` 走 `setResult(OTHER_PROBLEM)`；客户端 `tryCancel` 守卫 `PlayerInteractEvent`
  空点击子类。新增 `ForgeEventCancelabilityAuditTest`（5），总 tests 74；raw `mobs-1171.js` 在
  `difficulty=easy` 真服：lockdown 9/9、void 7/7（VERIFICATION §11）。

## 6. 未覆盖/限制

详见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §8：真实 1.17.1 客户端 GUI/标题渲染/本地输入锁未实机（无可用真实客户端）；
online-mode/TrueUUID/IP 会话/MySQL·MariaDB·PostgreSQL·H2 运行期、LAN、void 与 safeSpawn/inventoryBackup/pending_restore
组合未 E2E；raw 仅覆盖 1.17.1。任何未验证项不得视为通过。

## task-179 更新（2026-12-26）

- 修复 `ProtocolCodec.parseAuthResult` 对契约 §3.4 chat 命令主动 OK（action=0/requestId=0/authMethod 1..4）的过度校验：
  放行 proactive OK，GUI request-based 语义不变，其它非法形状仍拒；新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- 当前 clean build：21 classes / **89 tests**；jar `UniLogin-1.0.0-1.17.1-Forge.jar` SHA-256 `6dcedadb712200a88219280fe6d66eb412b8a4ae57a4280299a6bc07c35bf100`。
- raw：full 23/23 PASS；`ux-1171.js --scenario chat` 7/7 PASS。该支 scratch 无独立 command-e2e 26 项脚本、无独立 reconnect 脚本（full 覆盖多连接注册/登录）；二者单独 raw 未跑（UNVERIFIED）。真 Forge 客户端未复测（UNVERIFIED；根因/修法与 1.13.2/1.20.6-Forge 真客户端实证同构）。
- 详见 `docs/VERIFICATION.md` 的 task-179 节。
- 2026-12-26 task-197：ForgeLoginGuard.freezeVoidMovement 仅 IsolationPolicy.movedBeyond(packetPos, anchor, 1e-4) 为真才 server.execute defer + teleport（未变 PosRot/look-only 交 vanilla）；新增 IsolationPolicy.VOID_MOVE_EPSILON/movedBeyond、MoveGuardPolicy、MoveGuardPolicyTest（+4；82 tests）；clean jar SHA-256 $(System.Collections.Hashtable.sha)。

## task-206 更新（2026-12-26）
- reauth 状态机修复（task-204 ADDENDUM15）：`onChallenge` 在 AUTHENTICATED 收到新 Challenge（/logout、/unregister）一律进入 CHALLENGE_READY（INCOMPATIBLE 除外），`interactionLocked()` 恢复 true；`onOpenGui` 改用 `canOpenGui()`，reauth 后 `/login gui` 重新允许；`onModeState` 保留 AUTHENTICATED/INCOMPATIBLE 守卫（reauth 先经 onChallenge，故不再阻塞 CHAT_MODE/GUI_OPEN）；helloSent/pendingId 语义保留。新增 `ReauthStateMachineTest`（7 tests）。
- clean build：21 classes / **89 tests**；jar SHA-256 `6dcedadb712200a88219280fe6d66eb412b8a4ae57a4280299a6bc07c35bf100`；raw：full **23/23 PASS**；`ux-1171.js --scenario chat` **7/7 PASS**。真客户端未复测 → UNVERIFIED（详见 docs/VERIFICATION.md task-206 节）。
- 2026-12-26 task-230：restore 前置 metadata-only clearClientMetadata（team/objective/scores/display/bossbar removal，不动 player list/Tab/server/bypass）；onLoggedIn 改 ClientResetPolicy.shouldResetOnJoin 门控、onLoggedOut 仍无条件 reset、tick stale reset 仅 getConnection()==null；MetadataRestoreOrderTest+3、ClientLoginResetOrderTest+4（96 tests）；clean jar SHA-256 $(System.Collections.Hashtable.sha)。
- 2026-12-26 task-252：1.17.1 `InputMixin` 目标由 `Input` 改 `KeyboardInput`（`KeyboardInput.tick` 覆盖且不调 super；修 9 项冻结小偏差）；`MixinWiringTest` 更新+新增源码 pin（97 tests）；clean jar SHA-256 `68A30F57F91DAA91C24E6BD9A84DC28DD384FD5E3C0AB9BE5336D4E387F068F6`（21,634,959 B）；首次 logout 26t 经日志确认 harness settle 短于首轮 RSA keygen（24t 未到、≤42t 到），不修产品逻辑，建议条件等待。
- 2026-12-26 follow-up G：1.17.1 `MoveGuardPolicy.STALE_TELEPORT_DISTANCE=64` + `shouldAdoptPacketLook(movedDistance)`；`ForgeLoginGuard.freezeVoidMovement` 仅近锚点 moved 采用包内 yaw/pitch，远距 stale respawn PosRot（void spawn (8.5,65,8.5), yaw=-180）用 server 当前 look（修 relock look 0→180）；`RelockStaleLookPolicyTest` +4（101 tests）；clean jar SHA-256 `1F1C53F15A6D81F692E2159929E1332BF2189FF2E13AEE8851FB115CC1BA34F5`（21,635,226 B）；真客户端 relock 21/21 PASS。
