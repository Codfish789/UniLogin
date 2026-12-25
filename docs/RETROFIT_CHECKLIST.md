# 版本 Retrofit 统一清单（2026-12-25 之后）

> **范围澄清（用户 2026-12-26 原话）**：“**Legacy Fabric 只做 1.13x 的 其他版本不要**”。
> 因此：**Legacy Fabric 仅保留 1.13.x 目标（1.13.2-Fabric）**；`1.6.4–1.12.2` 不做 Fabric（只做 Forge）；`1.14+` 使用官方 Fabric（非 Legacy）。原 `1.12.2-Fabric`（Legacy Fabric）已按此口径**撤出交付**：本地/远端分支与 worktree 已移除，仅归档于 `D:\Project\UniLogin-scratch\withdrawn-legacy-fabric\`（bundle/jar/VERIFICATION/README），不再列入版本矩阵。不要再创建 1.12.2 及更早的 Fabric 分支。

> 以 `1.20.1-Fabric` 最终候选为准：代码 `f3976b5`（客户端冻结修复）+ `742bbb1`（BossBar）+ `810d6c2`（安全），HEAD `16ac761`，jar `0aa3fa81d55a6bc51aea3a09bbf981b447bb75c9cea7918ec367d0c48da64db5`，82 tests。后续所有已完成分支都按本清单补齐；每个分支只改自己的 worktree，不改 main/其他分支，commit 作者 `Codfish789 <codfish@codfish.top>`，完成后 push 并回报 HEAD/jar SHA/tests/raw。

## 1. 提醒 UX（用户已确认的最终设计，不能再回退）

- **主标题（title）**：常驻、彩色渐变 `[ Register ]` / `[ Login ]`（`TitleFade(0, 1_000_000, 0)` 或等价）；不因刷新/每秒 actionbar 重发；认证成功/GUI/切 chat/interval=0/踢出/断开清空。
- **subtitle**：**只放命令** `/register <password> <confirm>` / `/login <password>`（10 语种去掉 `· {seconds}s`，不再放倒计时/次数）。
- **actionbar（快捷栏上方的最小号标题，不是 subtitle）**：`Time left: {seconds}s · Attempts left: {attempts}`；标签灰 `&7`、数字金 `&6&l`、`·` 深灰 `&8`；每秒递减；Attempts 来自服务端真实 `remainingAttempts`（3→2→1，错密后尽快刷新）；Register/Login 均显示；认证成功/GUI/`/login gui`/切 chat/interval=0/踢出断开 → `ClearTitles`+空 actionbar；CHAT `/logout` 单条后重显 `[ Login ]`+新倒计时/Attempts 3。
- **10 语种**：`unilogin.reminder.actionbar` 新增；总 **167 keys** parity（en_us/zh_cn/zh_tw/ja_jp/ko_kr/de_de/fr_fr/es_es/pt_br/ru_ru；某些分支历史额外 key 可 168，但不得缺 key/英文硬编码）；subtitle 10 语种无秒数；`{seconds}`/`{attempts}`/样式每语种校验；zh 精确 `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`。
- **i18n 兼容**：`onClientLocale` 在有效显示 locale 变化且 `UNAUTHENTICATED && UI_CHAT && titleShown && display=title && interval>0` 时，立即用新 locale 重发 **title+subtitle+actionbar 三件套**（不重置 authDeadline/attempts、不重复 guide、不 clear）；`hello=true` 首帧即该语言；无 ClientHello 的迟到 `ClientSettings` 同样刷新；GUI/认证/display=chat/interval=0 不误发。
- **display=chat**：保持 10s 单行短 chat（含剩余秒），无 title/actionbar；**interval=0**：仅初始 guide，无周期提醒。
- **无 Mod/无 hello**：服务端不能以 `s.hello` 作为发 title/actionbar 的前置条件；宽限后自动 CHAT，同一套 title+subtitle+actionbar 通过原版包发；raw no-ClientHello 必须验证。
- **清空/重显顺序**：踢出前必须先 `ClearTitles`+空 Overlay，再 Disconnect/Kick；可在断开 drain 窗口临时关闭过滤（1.20.1-Fabric `isolationVoidDisconnecting`）保证 ClearTitle/Overlay/Kick 全交付；raw69 必须 28/28。

## 2. 未认证隔离：默认 void + 完全不能动（2b2t 等待服）

- `protocol.isolationMode`：默认/缺失/非法/非字符串 → **`"void"` + WARN**（不回显非法值）；显式 `"lockdown"` 仍可用；`safeSpawn`/`inventoryBackup` 同开回退 lockdown+WARN（默认关）。
- `unilogin:void` **只能是 datapack JSON**（`data/unilogin/dimension/void.json` + `dimension_type/void.json`，或版本合法单文件；1.16+ 用 data-driven；1.17.1 codec 注意 `structures:{structures:{}}`、`infiniburn` 无 `#` 等）。**禁止 Java 注册维度/`ModDimension`/`DeferredRegister`/`new ServerWorld`/原版维度（末地/下界/远坐标）等效**；Java 只 `getWorld`/`RegistryKey` 只读查找；无传送门/命令入口；客户端不接 datapack。
- 未认证/未注册、`/logout` 重锁、REAUTH 未过：保存返回锚点（维度+坐标+朝向+原 gamemode）→ SPECTATOR → `unilogin:void` 固定点（UUID 网格 ≥512 格；17³ nonAir=0、仅自己）；认证成功回原世界原位/原 gamemode、清空提醒、一行绿确认、可正常移动；`/logout` 回 void 固定点；重连/崩服救援不永久困在 void。
- **移动完全冻结**：服务端 `onMovePacket`/tick **无 250ms 节流**；任何位置包立即 `requestTeleport`/refresh 回 anchor；tick 每 tick 以 `1e-4` 查位置/维度并拉回；清速度/fall/onGround；**look-only 包放行**并同步锚点朝向（拉回不重置视角）；`/tp`、`/execute`、传送门、末影珍珠、骑乘、跳跃、潜行全部无效；物品/交互/容器/攻击锁。
- **客户端 Mod 本地锁**：必须清在键盘 `Input.tick` **之后**（1.20.1：`tickMovement` 内 `Input.tick(ZF)V` 的 `shift=AFTER` + TAIL 二次清），或直接跳过 `Input.tick`；**只清 HEAD 会被 KeyboardInput.tick 重新填充**（1.20.1 真客户端实测：按 W 2s 客户端 maxDev=0.34；修复后 0.00）。保留鼠标视角、GUI/聊天/命令键盘、既有攻击/交互锁；认证后恢复。**raw 只能证明服务端 clamp，必须真客户端按住 W/A/S/D/SPACE/SHIFT/疾跑/飞行验证 `maxDev=0.00`（阈值 0.05 全过）**；不能真测就如实标 UNVERIFIED。
- 无 datapack 维度机制的版本（1.12.2、1.14.4、1.15.2、1.7.10、1.8.9、1.6.4 等）：**不实现 void、不 Java 注册/不用原版维度等效**；默认 `lockdown`；显式 `void` 单条 WARN + fail-safe lockdown（无传送/无每 tick 重试）；README/VERIFICATION 如实披露例外，不冒充默认 void。

## 3. 安全（`sec-auditor`/`sec-redteam` 实测确认的危险面）

1. **P0 spectate**：未认证 void 玩家发原版 spectate 包（1.20.1 `SpectatorTeleportC2SPacket`/1.21 对应 `ServerboundTeleportToEntityPacket`）→ 原版 teleport 到任意在线实体 → 抓大量 overworld chunk/实体/坐标。修复：mixin `onSpectatorTeleport`/`handleTeleportToEntityPacket` HEAD cancel for locked；并对锁定玩家做 **C2S allowlist/deny**：只留认证通道（CustomPayload auth）、聊天命令、聊天消息、KeepAlive、TeleportConfirm、ClientSettings、Tab 等必要项（按版本真实处理器清单），其余移动/交互/创造/查询/配方/告示牌/结构/拼图/命令方块/载具/技能/量子等一律 cancel；以真实类反射核对清单与 `@Inject` 存在性。
2. **P1 join 窗口泄漏**：未认证玩家登录后先以 overworld 进入、稍后才 void → 窗口收 109 overworld chunk+17–59 spawn_entity+position（重连还泄露保存点/基地）。修复：**更早同步进 void**（如 `PlayerManager.placeNewPlayer`/登录早期 mixin 提前建会话，使过滤覆盖 join 全程）**或 outbound 过滤**：locked 且尚未 `isolationVoidActive`/非 void 世界时丢弃 chunk/light/实体 spawn/tracking/方块/粒子/声音/地图/位置/WorldEvent 等（`1.20.1-Fabric` 52 类；各版本真实类清单），放行 JoinGame/Respawn/CustomPayload/KeepAlive/位置（进入 void 后放行 void 包）；必须实测 **void respawn 前 0 overworld chunk / 0 spawn / 0 position**（新玩家+已注册重连），join 正常进 void，`/register` 回原位可动。注意 void 切换会重建 `ServerGamePacketListenerImpl` 的版本（1.17.1 Forge 案例），重置状态后别把已认证玩家重新当 pre-void 拦截。
3. **P1 同名顶号**：vanilla `PlayerManager.createPlayer` 会先 kick 旧同名会话；`onPlayerConnect`/`PlayerLoggedInEvent` 太晚。修复：登录阶段（`ServerLoginNetworkHandler.acceptPlayer`/`handleAcceptedLogin` HEAD 或 `createPlayer` 之前）拦截同名（大小写不敏感）/同 UUID 新连接，旧会话保留；正常重连/不同名不误伤；raw 验证未认证与已认证旧会话两种 + 大小写变体。Forge/Neo 登录 hook 也实查。
4. **P2 别名**：默认 `/l /reg /cp /ul` 因 `CommandRegistrationCallback` 早于 server instance，别名分支跳过；在 `onServerStarted`/server START 后 `registerConfiguredAliases` 补注册；实测别名在 locked/auth 下正确且受 gate/权限。
5. **P2 信息隐藏/恢复**：锁定/void 仅自己 player_info（Tab），隐藏 Team/Scoreboard/BossBar/他人聊天/join-leave/Tab header-footer；认证后（`/register`、`/login`、GUI、自动登录）**恢复 PlayerList + Team + Scoreboard（objective/display/score）+ 命令 BossBar**；BossBar 必须直接 `sendPacket(BossBarS2CPacket.add(bar))`（`BossBarManager.onPlayerConnect` 对已加入玩家是 no-op）；`/logout` 移除他人并重新隐藏；再 login 再恢复。检查 `GameScoreboard`/`CommandBossBar` API；raw 探针断言 counts。
   - **真客户端（0aa3fa81）发现的重要残余**：`/logout` 重锁只发 `PlayerRemove(others)` 并 drop 后续包，**不会清除客户端已经收到的 Team/Scoreboard(sidebar)/BossBar**——重锁后客户端仍显示 `sidebar`/`bossBars=1`/`team present`。重锁时必须**主动发清除/空态**：移除 objectives（`ScoreboardObjectiveUpdateS2CPacket` remove）/清显示槽（`ScoreboardDisplayS2CPacket null`）/score reset、移除所有 teams 的 `TeamS2CPacket`、对当前 viewer 发 `BossBarS2CPacket.remove`（或先 removePlayer 再在 auth 时恢复）；这些清除包必须放行通过锁定过滤器。raw82 必须用**有状态客户端模型**断言 auth 后可见→logout 后为空→login 后恢复；真客户端 `p8-tab` 19/19。**其他分支 retrofit 必须包含这一条**（不要只做拦截/隐藏新包）。
6. **踢出 drain 回归**：过滤开启时 ClearTitle/Overlay/Kick 可能被丢；断开前切 `isolationVoidDisconnecting` 关闭过滤并先 clearTitle（raw69 必须 28/28）。
7. **重连守护幂等性（1.7.10 真实回归，P0）**：`installInboundGuard` 不能用 runtime 级 `Set<UUID> guardInstalled` 直接跳过——断开后同 UUID 重连是新 Netty channel，若 UUID 仍在 set 会被跳过 → 第二会话**完全没有 `unilogin_guard`**（C07/C08/C02/C01/C0E 等未拦、C15 不到 `onClientLocale`、fail-closed 失效）。必须检查**当前 channel pipeline** 是否已有 guard 再安装；guard 记录按 channel/连接生命周期（channel attribute 或 disconnect 清理，处理旧连接关闭/新连接建立时序）；安装失败仍 fail-closed kick。raw：同 UUID 断开→重连反复 ≥3 次未认证 C07/C08/use/chat 被拦+resync、RCON 不变、C15 中文生效、认证后正常；真客户端直接重连 locale 验证。
8. **禁止对非 @Cancelable 事件调用 setCanceled（1.8.9-Forge 真客户端 P0，整服崩溃）**：`ForgeEvents.onTarget(LivingSetAttackTargetEvent)` 对锁定玩家 `setCanceled(true)`，但 1.8.9 Forge `LivingSetAttackTargetEvent` 不是 `@Cancelable` → 僵尸把锁定玩家选为目标时 `IllegalArgumentException: Attempted to cancel a uncancelable event at Event.setCanceled` → **Ticking entity 整服崩溃**（默认 difficulty=1、默认 lockdown）。所有 Forge/NeoForge 分支必须逐个审计每个 `setCanceled(true)` 的事件是否真实 `@Cancelable`（看 Forge/NeoForge 源码/字节码，不靠猜）；不可取消的改为正确方式（清 AI target 字段/安全 setter/事件返回值 Mixin/Redirect、取消可取消的 AI 任务/伤害事件等），确保**默认 difficulty 下僵尸/铁傀儡等怪物在锁定玩家附近 tick 30s+ 不崩、不把锁定玩家当 target、锁定前已有 target 被清、认证后恢复正常攻击/保护不削弱**；单测/集成 + 真客户端（若可）验证；审计矩阵写 VERIFICATION。

## 4. 各版本验收基线（最低）

- clean build 全 tests；真 dedicated server + raw/no-Mod 客户端（唯一 jar 快照/SHA；测试后停服/清理）。
- raw：full 23/23；command main 26/26；chat `/login` 三错踢（第1/2次 remaining 3→2→1、Challenge 轮换/倒计时不回满、第3次 KICK25+disconnect；no-hello 本地化 disconnect 也算）；`display=chat` 10s 单行；`interval=0` 仅 guide；nohello raw69 28/28（含 kick Clear+空 actionbar）、raw69-zh 27/27（迟到 locale 三件套）；default void 冻结/look/立即回锚/`/register` 回原位可动/`/logout` 再冻/`/login` 回锚；join/spectate/dup/alias/meta 安全探针；显式 lockdown 回归。
- 真实客户端：至少 1.20.1 三加载器与所有 **客户端本地移动锁** 版本（若声明有客户端锁）需真客户端按住键 `maxDev=0.00`；否则如实标 UNVERIFIED。1.20.1-Fabric client-e2e 的 `p8-void-freeze` 47/47 为参考（`preview8-0aa3fa81` 19 截图；`preview7-8a9e03db` 222/222 actionbar/i18n）。
- 文档：README/CONTRACT/VERIFICATION/`docs/UX_STANDARD.md` 副本（与 main 最新逐字节一致）、LICENSE；记录 jar SHA/bytes/tests/raw 数字/未验/残余风险。

## 5. 安全审计残余（非阻塞，后续可修）

- RT-06：AuthSubmit `action∈{3,99,255}` 会 WARN `invalid outbound message: authResult action` 且不回 AR19（仅新 Challenge）；低危协议偏差，可在下一轮 Fabric/全分支统一修。
- RT-07：DB/WAL/审计/config 继承父目录 ACL（部署环境权限）；代码未收紧。
- `GameJoin` 仍带维度名 `minecraft:overworld`（无坐标/世界数据）；显式 lockdown 不隐藏 Tab/信息（旧模式可看地图）；非 `BossBarManager` 管理的自定义 `ServerBossBar` 不在重发范围。
