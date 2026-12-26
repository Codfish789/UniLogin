# UniLogin — 1.19.4 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：未认证玩家默认被送入纯数据空维度
`unilogin:void`（SPECTATOR、完全冻结移动、仅自己可见），提供加密的 GUI 登录协议
（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、账号/IP 维度临时封禁、IP 会话、
审计日志、10 语种 i18n、管理员命令、公共只读 API，以及可选的客户端 GUI。
**服务端始终必需；客户端 Mod 完全可选** —— 纯原版 1.19.4 玩家通过聊天命令 `/register`、`/login`
即可完成认证，并同样获得常驻彩色 title/command subtitle/actionbar 倒计时与全部隔离保护。

本仓库分支：`1.19.4-Forge`（orphan 独立分支，无共同历史）。以 `1.20.1-Forge` 完成态为基准
做 **1.19.4 真实 API 适配**（不是 merge/rebase，也不是简单改版本号），并按 main
`docs/RETROFIT_CHECKLIST.md` 完成 **task-106 retrofit**（actionbar / 默认 void 硬冻结 / 安全包过滤 /
有状态 Team·Scoreboard·BossBar 清除与恢复）。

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
| Minecraft / 加载器 | 1.19.4 / Forge 45.2.16（Java 17，class major 61） |
| 协议通道 | `unilogin:auth`（唯一通道） |
| Universal Jar | `UniLogin-1.0.0-1.19.4-Forge.jar` |

## 构建

需要 **JDK 17**（本分支实测 `jdk-17.0.20.1`）；构建使用 Gradle **8.1.1** wrapper（已入库）、
ForgeGradle **6.0.54**（已 pin，离线可复现）、Forge **45.2.16** 与 `official` 1.19.4 映射。
首次构建需要 access 网络下载 Minecraft/Forge 依赖；Gradle cache 预热后可用 `--offline`。

```bash
export JAVA_HOME='C:/Program Files/Java/jdk-17.0.20.1'
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.19.4-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、安全策略、存储、i18n……）
./gradlew runServer            # 开发环境专用服务端（可选；正式验证用 installer dedicated server）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.19.4-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（sqlite-jdbc 保持原包名并 shades 其原生库）。
服务端与客户端安装的是同一个 jar。

当前最终基线（Retrofit task-106 + task-126 事件审计 hotfix）：`./gradlew clean build --no-daemon --offline` 通过
**69** 个自动化测试（16 个测试类）；最终产物 `UniLogin-1.0.0-1.19.4-Forge.jar`
（21,645,090 B，SHA-256 `5bcdaa17595b935b7a6a611f4870425921dfbc0c646b333406253b222dfaeb8e`，
Java 17 / major 61）。真实 Forge 1.19.4-45.2.16 Dedicated Server + raw 1.19.4 客户端：
**18 个 run / 294 checks 全部 PASS，0 ERROR** —— 默认 `void`：raw69 28/28、raw69-zh 27/27、
raw73 冻结 16/16、raw76 join/spectate 安全 17/17、raw81 dup/alias 16/16、raw82 info 8/8、
raw91 有状态 meta 7/7、chat 14/14、zero 7/7、full 23/23、command 26/26、fail3 8/8、timeout 4/4；
显式 `lockdown`：full 23/23、command 26/26、fail3 8/8、raw69 28/28、ghost 5/5、monster-safety 11/11
（新增：僵尸目标/伤害/登出清目标/登录恢复）。
证据与未验证项见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §11（retrofit）与 §12（task-126 hotfix 当前最终状态）。

## 事件可取消性审计与客户端空点击 hotfix（task-126，当前最新）

- **P0 修复**：Forge 45.2.16 中 `PlayerInteractEvent.RightClickEmpty` / `LeftClickEmpty`（客户端空点击）**不是 @Cancelable**；
  旧 `ClientEvents.onLocalInteract` 对锁定玩家无条件 `setCanceled(true)` 会抛 `UnsupportedOperationException` 崩客户端。
  现改为 `cancelLocalInteract`：`isCancelable()` 才 try setCanceled（catch UOE）+ `setCancellationResult(FAIL)`；空点击直接跳过；
  `onInteractionKey`/`onLocalAttack` 同样 isCancelable 守卫。可取消的方块/物品/实体点击仍被取消保持锁定。
- **服务端审计**：`ForgeEvents.cancel(Event)` 检查 `isCancelable()` 并返回是否取消；`onInteract` 对不可取消事件直接返回（不 resync）；
  `onServerChat`/`onCommand` 走该 helper。审计结论：被取消的 20 个保护事件均为 @Cancelable；不可取消的
  `PlayerInteractEvent.RightClickEmpty/LeftClickEmpty`（客户端 no-op）、`PlayerContainerEvent.Open`（resync + 下一 tick closeContainer + 包级容器点击 deny）、
  `PlayerSleepInBedEvent`（`setResult(OTHER_PROBLEM)` 兜底）、`LivingSetAttackTargetEvent`（已废弃、未订阅）均有明确兜底。
  `LivingHurtEvent` 实际为 @Cancelable（Forge 源码使用全限定注解，反射确认）。
- **怪物目标**：`onServerTick` 跟踪 `LAST_LOCKED`，在首次锁定 join 与 `/logout` 重锁时 `clearMobTargetsForLocked`
  清除 `Mob.getTarget()==player` / `getLastHurtByMob()==player`；新目标仍由 @Cancelable `LivingChangeTargetEvent` 拦截；
  认证后可重新被选中。raw `monster-safety` 11/11（显式 lockdown，default difficulty）。
- 新增 `EventCancelabilityAuditTest`（6 tests：真实事件实例 + 反射 + 源码守卫）→ 总 69 tests / 16 类。
  真实 1.19.4 Forge 客户端空点击不崩未实机验证（UNVERIFIED，见 VERIFICATION §12.7）。

## Retrofit（task-106，当前标准，覆盖旧 UX 文档）

- **提醒 UX**：常驻渐变彩色 `[ Register ]` / `[ Login ]` 大标题；subtitle **只放命令**（`/register <password>
  <confirm>`、`/login <password>`，10 语种无秒数）；新增 actionbar（快捷栏上方最小的标题）承载
  `Time left: {seconds}s · Attempts left: {attempts}`（灰标签、金粗数字、深灰 `·`；`zh_cn`：
  `剩余时间：N 秒 · 剩余次数：N`），每秒递减，Attempts 为服务端真实 3→2→1（Register/Login 均显示，
  错密后即时刷新）；10 语种共 **167 键**。迟到 `ClientSettings` 在 CHAT+title 活跃时立刻用新 locale
  重发 **title+subtitle+actionbar 三件套**（不重置 authDeadline/attempts/guide），hello 客户端首帧即
  ClientHello 语言（不再被 vanilla 默认 en_US 覆盖），no-hello 同套提醒。认证/GUI/切 chat/interval=0/
  踢出（先 ClearTitles+空 actionbar 再 disconnect）/断开清空；`/logout` 单条后重显。`display=chat` 每 10s
  单行短 chat（无 title/actionbar）；`interval=0` 仅初始 guide。
- **默认 `isolationMode=void`**：缺失/非法值→`void`+WARN；显式 `lockdown` 保留；`safeSpawn`/
  `inventoryBackup` 同开回退 lockdown+WARN。`unilogin:void` 仍是纯 datapack JSON
  （`data/unilogin/dimension/void.json` + `dimension_type/void.json`，无 Java 维度注册/ModDimension/
  原版维度替代），1.19.4 dedicated server 自动加载。未认证/未注册、`/logout` 重锁、REAUTH 未过：
  保存返回锚点（维度+坐标+朝向+原 gamemode）→ SPECTATOR → UUID 512 格网格固定点（y=100）；
  **移动完全冻结**：任何带位置移动包立即回锚（无 250ms 节流，保留当前 look），look-only 放行，
  tick 每 tick 以 1e-4 查位置/维度并拉回；认证成功回原世界原位/原 gamemode，`/login gui` 仍在 void
  打开 GUI；重连/遗留 void 救援不永久困住。客户端 Mod 在 `MovementInputUpdateEvent`（1.19.4 Forge
  `LocalPlayer.aiStep` 中位于 `Input.tick` 之后）清零全部移动输入并逐 tick 清速度/冲刺，鼠标视角不变。
- **锁定玩家安全**：`ServerGamePacketListenerImplMixin` 对锁定玩家 C2S allowlist（7 项：TeleportAck/
  KeepAlive/ClientSettings/CustomPayload/ChatCommand/Chat/CommandSuggestion）与 41 个 deny 处理器
  （spectate `ServerboundTeleportToEntityPacket` P0、移动/交互/创造/容器/查询/配方/告示牌/命令方块/
  结构/拼图/载具/资源包/聊天 ack/session 等），被拒的方块/物品交互回发真实方块+邻块+背包（ghost 保护）；
  `PlayerListMixin` 在 `placeNewPlayer` HEAD 装 filter-only 占位会话（1.19.4 此时连接/PlayerList 尚未就绪），
  `PlayerLoggedInEvent` 晋升为真实会话——整个 join 窗口 0 overworld chunk / 0 spawn / 0 position，
  进入 void 后 109 个 void chunk 正常到达。**信息隐藏与恢复**：锁定/void 仅自己 player_info；Team/
  Scoreboard(sidebar)/BossBar/他人聊天/join-leave/Tab header-footer/死亡消息隐藏（初始 locked 0 meta）；
  认证后（`/register` `/login` GUI/自动）恢复 PlayerList + Team + Scoreboard + 命令 BossBar（直接
  `ClientboundBossEventPacket.createAddPacket`）；`/logout` 主动发 Team remove、objective remove、
  score remove、19 个 display 槽置空、viewer BossBar remove、PlayerRemove(others)，随后新 meta 继续
  被过滤；再次 login 全量恢复。别名 `/l /reg /cp /ul` 在 locked/auth 下正常；防顶号（同名/大小写/同 UUID
  新连接在登录阶段被拒，旧会话保留）。踢出前先 ClearTitles+空 actionbar，再 KICK/断开（drain bypass）。
- **1.19.4 真实适配**：MC 1.19.4 / Forge 45.2.16、`official` 映射、Gradle 8.1.1、ForgeGradle 6.0.54、
  `pack_format: 13`；服务端 `getLevel()`；客户端 Screen 用 `PoseStack`+`GuiComponent`（1.19.4 无
  `GuiGraphics`）；1.19.1+ 安全聊天仅取消 `ServerChatEvent`（`ChatDecorator` 路径，取消后直接丢弃，
  不改签名、不触发验证踢出），命令走 `CommandEvent`；新增 3 个 server-only mixin（含 `PlayerListMixin`，
  common/client 列表为空）——全部新注入采用 official+SRG 双方法名 + `remap=false`，已核对 45 个 SRG
  方法名在 1.19.4 SRG 包均存在。
- **未验证**：真实 1.19.4 Forge 客户端 GUI/眼睛/actionbar/title 视觉、客户端本地移动锁（按 W 等
  `maxDev=0.00`）、ghost 画面、void 空无画面、有状态 meta 的客户端屏幕清除效果均 **UNVERIFIED**；
  正版签名聊天会话、跨加载器、void 崩服强杀 rescue、真库/TrueUUID/代理等仍未测。详见
  `docs/VERIFICATION.md` §11.5。

## 1.19.4 适配要点（相对 1.20.1-Forge 基线）

- 构建：MC **1.19.4**、Forge **45.2.16**、`official` 1.19.4 映射、Gradle 8.1.1、ForgeGradle 6.0.54；
  `pack.mcmeta` `pack_format` **13**（1.19.4 资源包格式）；`mods.toml` 依赖范围 `[1.19.4,1.20)` / `[45,)`。
- 1.19.4 API：服务端 `ServerPlayer.level()` → `getLevel()`；客户端 Screen 渲染使用
  `PoseStack` + `GuiComponent`（1.19.4 尚无 `GuiGraphics`），AuthMe 布局/眼睛按钮/倒计时/次数逻辑保持不变。
- 1.19.1+ 安全聊天：仅**取消** `ServerChatEvent`（Forge 45.2.16 中由 `ChatDecorator` 异步触发；
  取消后 `lambda$handleChat$9` 直接 return，不广播、不改写签名、不会触发聊天验证踢出）；
  斜杠命令走真实 `ServerboundChatCommandPacket` → Forge `CommandEvent`；不重写/伪造任何签名消息。
- `unilogin:void` 数据维度在 1.19.4 Dedicated Server 自动加载并保存（日志
  `Saving chunks for level 'ServerLevel[world]'/unilogin:void`）。
- 1.19.4 行为差异修复（详见 `docs/VERIFICATION.md` §11.3）：`placeNewPlayer` 先读 playerdata 后建连接 →
  early-join 改为 filter-only 占位 + `PlayerLoggedInEvent` 晋升；hello locale 与逐 tick `getLanguage()`
  轮询冲突 → hello 客户端以 ClientHello 语言为准；`/logout` 元数据清除排在冷 void chunk 同步加载之前；
  chat 提醒间隔以 logout 时刻为基准。
- 真实缺陷修复：聊天命令 `/login` 第 3 次错密原先落入通用 terminal 分支只关闭会话、未 KICK(25)/
  未断开；已在 `AuthManager` 中先处理“最后允许失败”并加 `CommandFlowTest` 回归与 raw fail3 8/8 复测。
- 源码中少量 javadoc/测试方法名仍以 1.20.1（Forge 47.4.32）为原始发现版本说明 SimpleChannel 类→index
  冲突与策略表来源；1.19.4 同样采用双向 raw `type||appFrame` 发送（`NetworkWireTest` + raw full/command
  实测），策略类名由 `IsolationSecurityPolicyTest` 在 1.19.4 真实 classpath 反射核对。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.19.4-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4 + UX_STANDARD）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即进入 void 隔离，按聊天/title
  指引 `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。显式 `protocol.isolationMode="lockdown"`
  可退回“可见地图但完全锁定”的旧模式。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；可点击
  "切换为聊天框命令登录" 或输入 `/login gui` 在 GUI 与聊天模式间切换。GUI 不保存任何凭据；
  `config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；2 秒宽限后服务端发送本地化短 chat guide，随后同一套
  title+subtitle+actionbar 通过原版包发送。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明与契约基线
- [docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md) — 项目级契约（版本、分支、产物）
- [docs/contracts/PROTOCOL.md](docs/contracts/PROTOCOL.md) + [protocol-vectors.json](docs/contracts/protocol-vectors.json) — 线缆协议与测试向量
- [docs/contracts/RUNTIME.md](docs/contracts/RUNTIME.md) — 配置默认值、命令/权限、保护、审计、i18n
- [docs/contracts/SCHEMA.md](docs/contracts/SCHEMA.md) — 数据库 DDL、事务与恢复语义
- [docs/contracts/API.md](docs/contracts/API.md) — 公共 Java API 与事件
- [docs/contracts/I18N_KEYS.md](docs/contracts/I18N_KEYS.md) — 10 语种键表与渲染规则
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — 统一体验标准（main 最新原样副本；含 actionbar/默认 void/安全）
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 本分支真实验证记录（§12 为 task-126 hotfix 当前最终状态；§11 为 retrofit）

## 安全边界

- 协议信封保护 GUI 提交的凭据不被被动窃听/重放/篡改；**不防御主动 MITM**（v1 不认证服务端
  公钥，需要外层 TLS/可信网络）。
- 聊天命令路径（`/login <密码>`）是原版明文命令，依赖服务端日志脱敏与传输层（如有）保护；
  不得宣称其防窃听。推荐使用 GUI 路径。
- 服务器存储故障时 **Fail-Closed**：未认证玩家保持锁定或被拒绝，绝不放行。
- 1.19.1+ 安全聊天：未认证聊天仅取消事件（不改写签名）；已认证玩家聊天正常广播。真实正版
  签名客户端 + `enforce-secure-profile=true` 场景未实测（见 VERIFICATION §11.5）。
- 锁定玩家的 C2S allowlist/deny、pre-void 世界数据过滤、info 隐藏/清除均在服务端完成；客户端本地锁是
  纵深防御而非唯一防线。已验证 raw 原版协议客户端；真实客户端视觉/输入行为未验。
- 本项目仅借鉴其他登录方案的公开行为与架构，不复制受限源码，详见 `docs/contracts/RUNTIME.md` §13。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。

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
