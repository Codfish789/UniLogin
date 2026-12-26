# UniLogin — 1.21.1 NeoForge

UniLogin 是一个服务端权威的登录/注册 Mod：强制未登录保护、密码认证（BCrypt-SHA256）、
GUI 加密信封（RSA-2048 OAEP-SHA-256 + AES-128-GCM）与纯原版可用的聊天命令登录双模。
本分支是 **Minecraft 1.21.1 + NeoForge 21.1.x** 的 Universal Jar（服务端与可选客户端同一产物）。

## 版本四元组

| 项 | 值 |
| --- | --- |
| 分支 | `1.21.1-NeoForge`（orphan，独立历史） |
| 支撑版本 | MC 1.21.1 · NeoForge 21.1.268 · Java 21（major 65） |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 通道 | `unilogin:auth` |
| 产物 | `build/libs/UniLogin-1.0.0-1.21.1-NeoForge.jar`（唯一 Universal Jar） |
| 许可证 | MITNC-1.0（`LICENSE` 全文） |

## 构建

要求：JDK 21（`gradle.properties` 已固定本机 `org.gradle.java.home=C:/Program Files/Java/jdk-21.0.12.1`，换机请用 `JAVA_HOME` 指向 JDK 21）、Gradle Wrapper 8.14.9。
首次构建由 ModDevGradle 2.0.151 下载 NeoForge 21.1.268 / Minecraft 1.21.1 并由 NFRT 重编译（约 3–5 分钟，缓存在 Gradle/NFRT 缓存中）。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat clean build
```

产物：`build/libs/UniLogin-1.0.0-1.21.1-NeoForge.jar`（字节码 Java 21；内含 SQLite/H2/MySQL/MariaDB/PostgreSQL 驱动与 JBCrypt）。
自动化测试：`.\gradlew.bat test`。真实验证记录见 `docs/VERIFICATION.md`。

## 安装与使用

1. 将 `UniLogin-1.0.0-1.21.1-NeoForge.jar` 放入服务端 `mods/` 并启动（需 NeoForge 21.1.x for 1.21.1）。
2. 首次启动生成 `config/unilogin/config.json`（默认安全值见契约 `RUNTIME.md` 与 `docs/UX_STANDARD.md`）；数据库默认
   `config/unilogin/unilogin.db`（SQLite，WAL）。
3. 纯原版/无客户端玩家可直接连接：收到本地化短指引后，用 `/register <密码> <确认密码>`、`/login <密码>` 完成认证；
   未认证期间可看到常驻彩色标题提醒（`chatReminderDisplay=title`，默认每 10 秒提醒；标题下方为仅命令副标题，
   actionbar 每秒显示 `Time left` / `Attempts left`，错误密码即时刷新剩余次数）或切到 `chat` 单行提醒。
4. 可选：客户端同时安装本 jar。服务端在协商后的 `unilogin:auth` 通道下发 Challenge，客户端弹出模态登录/注册 GUI，
   提交 AES-GCM 加密信封；GUI 内可一键切回聊天命令登录。
5. 管理员命令：`/unilogin help`（`/ul` 别名），默认 OP4；见 `RUNTIME.md` §6。
6. 隔离模式：`protocol.isolationMode` 默认 `void`（缺失/非法值也归 `void`；进入 `unilogin:void` 纯数据包空维度、
   spectator、硬冻结移动仅可转视角，认证后回原位置/原模式）；显式 `lockdown`（留在原地、禁止操作、可见地图）；
   与 `protection.safeSpawn`/`inventoryBackup` 冲突时回退 `lockdown` 并 WARN——详见 `docs/VERIFICATION.md`。

## 新 UX 标准（`docs/UX_STANDARD.md`）

- **配置**（`protocol.*`，默认值）：`chatReminderIntervalSeconds=10`（0 关闭周期提醒，仅初始 guide）、
  `chatReminderDisplay=title`（`title` 常驻彩色标题 + 每秒 actionbar / `chat` 单行短提醒 / 非法回退 title）、
  `isolationMode=void`（默认；缺失/非法→`void`，显式 `lockdown` 保留）。reload 后新会话/下一周期生效。
- **GUI**：标题只显示表单名 Register/Login；每个密码框右侧 20×20 眼睛图标独立切换明文/掩码；
  `Time left` 按认证总时限（Challenge 轮换不重置）每秒递减；`Attempts left` 仅 Login 表单显示服务端真实次数；
  854×480 紧凑布局；成功一行绿色确认；`/logout` GUI 模式直接重开 Login GUI、CHAT 模式单条 `Logged out. [Window login]`。
- **提醒**：默认 `title` 模式发送 `fade(0,1000000,0)` 常驻彩色 `[ Register ]`/`[ Login ]` 大标题（渐变）+
  仅命令的真实 `Style`/`TextColor` 多色副标题（命令青 bold、参数灰，无倒计时、无 legacy `§` 字面）+
  actionbar（`ClientboundSetActionBarTextPacket`）每秒 `Time left` / `Attempts left`（标签灰、数字金 bold）；
  真实剩余次数 3→2→1 在 Register/Login 均显示、错误密码即时刷新；迟到 ClientSettings 切换语种时整组
  重发 title/subtitle/actionbar；进入/切 CHAT 显示，认证/GUI/断开/interval=0/display=chat 清除（含 actionbar），
  `/logout` 重锁重新显示；`chat` 模式每 10 秒一条单行短提醒；`interval=0` 仅初始 1 条短 guide。10 语种（167 键，含 `unilogin.reminder.actionbar`）。
- **未认证保护**：服务端事件 + 每 tick 锚点/容器/伤害/交互全维度锁定；取消破坏/左右键交互后向客户端回发真实方块状态
  （`ClientboundBlockUpdatePacket`，服务端 ghost 缓解）。**客户端本地 ghost 封锁**由 client-only Mixin 实现
  （`unilogin.client.mixins.json` → `MinecraftMixin` 取消 `startAttack`/`startUseItem`/`continueAttack`；
  `MultiPlayerGameModeMixin` 短路 `startDestroyBlock`/`continueDestroyBlock`/`destroyBlock`/`stopDestroyBlock`/
  `useItemOn`/`useItem`/`attack`/`interact`/`interactAt`），仅在已接受 Challenge 且未认证时锁（豁免/自动登录/其他服务器不锁）；
  认证后解锁。**客户端本地移动冻结**（task-73）另由 `KeyboardInputMixin`（在 `KeyboardInput.tick` **TAIL**，即原版按按键重算输入之后清零移动输入）
  + `LocalPlayerMixin`（`aiStep` HEAD/TAIL 清零速度/冲刺）实现，鼠标视角/GUI/聊天不受影响；实机按住键验证仍 **UNVERIFIED**
  （raw 客户端无法验证本地预测；设计已避开“HEAD 清零后被 Input.tick 重新填充”的问题，见 `docs/VERIFICATION.md` §9）。
- **锁定玩家安全（task-76/81/82，server-only Mixin `unilogin.server.mixins.json`）**：C2S allow/deny（含
  `handleTeleportToEntityPacket`/spectate、交互/容器/创造/查询/能力/指令补全等 HEAD 取消；保留聊天命令/保活/自定义载荷/look-only）；
  join→void 前 S2C 过滤（chunk/light/position/block/entity/sound/border 等，0 泄漏）；`player_info` 仅自己条目、
  team/scoreboard/bossbar/tab-header/他人聊天隐藏，认证后 resync、`/logout` 再隐；登录验证阶段（先于 vanilla
  `disconnectAllPlayersWithProfile`）拒绝同名/大小写变体/同 UUID 重复登录且保留旧会话；`/login`、`/register` 等别名启动时注册。
- **重锁元数据主动清除（task-100，对齐 1.20.1-Fabric/NeoForge task-91/94/97）**：`/logout` 重锁时在 filter bypass 窗口内主动清空客户端元数据模型：
  `PlayerInfoRemove(others)`；每个 Team `createRemovePacket`；每个 Objective 先对 `listPlayerScores` 中每个已知条目发
  `ClientboundResetScorePacket(owner, objective)` 再 `ClientboundSetObjectivePacket(obj, 1)`；全部 19 个 `DisplaySlot` 发
  `ClientboundSetDisplayObjectivePacket(slot, null)`；仅对本玩家可见（viewer）的 CommandBossBar 发 remove（服务端 viewer 集合不变，auth resync 可重加）。
  认证成功 resync 恢复 PlayerList + Team(含成员) + Objective + sidebar + 分数 + BossBar 属性；locked 期间 B 改分/改色/改 objective 名/新玩家加入均 0 新包；
  二次/三次 `/logout`→`/login` 反复验证。新增有状态 raw 探针 `meta-1211-neoforge.js`（客户端模型跟踪，31 项）。
- **void 隔离**：`data/unilogin/dimension/void.json` + `dimension_type/void.json` 纯数据包空维度（flat + `minecraft:the_void` +
  `layers: []`；无 Java 维度注册）；未认证玩家切 SPECTATOR、按 UUID 分布到 ≥512 格间隔的专属 void 坐标；
  服务端硬冻结（`handleMovePlayer` 取消带位置的包并立即 `teleport` 回锚点，无 250ms 节流；每 tick 兜底；仅 look 包放行）
  并配合客户端本地输入锁；认证成功或 `/logout`→`/login` 恢复原 gamemode 并回原位置；断开/超时回传；重连检测 stale void 先回主世界出生点。
- **2026-12-26 task-182**：MoveGuard 双重加固——`unilogin$lockedMove` 在 Netty 线程只 return（`MoveGuardPolicy` + `auth.isServerThread()`，让 vanilla 重调度到服务线程后才处理；杜绝与 relock teleport 并发 `++awaitingTeleport` 的重复 position id 竞态）；`onLockedMovePacket` 只在 `IsolationPolicy.movedBeyond(..., VOID_MOVE_EPSILON)` 为真时才 cancel+teleport，未变 PosRot/look-only 交 vanilla（task-178 同源修复，防 teleport↔PosRot 循环重置 look）；4 个 resync HEAD handler 同时改为服务线程 defer。**121 tests / 14 suites**；当时 raw 因既有 config-phase `synchronize_registries` 环境问题被阻塞（旧基线 jar 同现，非本改动）；**task-226 干净环境已解除：ux-title 18/18、ux-void 11/11、meta 31/31、command main 25/26（预期）、fail3 7/8（预期）**（根因=共享 node_modules 的 minecraft-protocol 被 patch 自动 pong + 探针手动 pong 双重应答）；详见 `docs/VERIFICATION.md` §12。
- **平台限制**：NeoForge 21.1 配置阶段强制 payload channel negotiation，raw/Forge/Fabric/原版客户端不能收发
  `unilogin:auth` 自定义载荷（只能走纯原版聊天命令路径）；线上应用字节仍与同版本 Forge/Fabric 一致。详见 `docs/VERIFICATION.md` §5.1/§6.1。
  安全过滤/C2S deny 等 server-only Mixin 仅在专用服务器生效（物理客户端内置服务器/LAN 不加载该配置，避免客户端 `MixinTargetAlreadyLoaded`）；
  客户端 ghost/移动输入锁 Mixin 仍为 client-only。

## 安全边界（摘要）

- 密码只存于服务端：`Base64(SHA-256(UTF-8(password)))` 预哈希后做 BCrypt（cost 默认 12），存储串带
  `$unilogin$bcrypt-sha256$` 前缀；日志/审计/API 永不包含明文、预哈希、哈希、盐、nonce 或私钥。
- GUI 提交信封：RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM；AAD = `unilogin:auth:v1` ‖ requestId；
  nonce 一次性原子消费；单在途锁 + 750ms 提交冷却 + 每连接失败上限。
- 该协议防被动窃听、重放与篡改，**不认证服务端身份、不防主动 MITM**；需要时请配合外层 TLS/隧道。
- 聊天命令路径（`/login <密码>`）为原版明文命令，服务端做控制台/日志脱敏，但不提供传输加密。
- 未认证玩家全维度锁定：移动/传送/交互/容器/背包/伤害/饥饿/氧气/聊天/命令与 Tab 补全；锁定期间 C2S 采用 allow/deny 白名单
  （spectate/查询/创造/容器/命令块等拒绝），join→void 前过滤 overworld 出站数据；player_info/team/scoreboard/bossbar 隐藏；
  重复登录（同名/大小写/同 UUID）在登录验证阶段拒绝且保留旧会话；数据库
  存储故障 Fail-Closed。平台能力边界与未验证项诚实记录在 `docs/VERIFICATION.md`。
- **NeoForge 21.1 网络协商**：NeoForge 21.1 在配置阶段强制 modded channel negotiation，未协商客户端
  不能收发 `unilogin:auth` 自定义载荷（仅可走纯原版聊天命令路径）；应用层 wire 字节与 Fabric/Forge 相同。详见 `docs/VERIFICATION.md`。

## 契约与文档

- 契约副本：[docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md)、[PROTOCOL.md](docs/contracts/PROTOCOL.md)、
  [SCHEMA.md](docs/contracts/SCHEMA.md)、[API.md](docs/contracts/API.md)、[RUNTIME.md](docs/contracts/RUNTIME.md)、
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md)、[protocol-vectors.json](docs/contracts/protocol-vectors.json)。
- 增补体验标准：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)（main `d44da74` 文件级副本；GUI/提醒/保护/隔离）。
- 分支契约声明：[CONTRACT.md](CONTRACT.md)；验收基线：[docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)。
- 真实验证记录：[docs/VERIFICATION.md](docs/VERIFICATION.md)。
- 公共 API 包：`io.github.codfish789.unilogin.api`（`UniLoginAPI`、枚举、事件、`spi.PremiumVerifier`）。

## 许可证

MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），完整原文见 [LICENSE](LICENSE)。作者：Codfish789 &lt;codfish@codfish.top&gt;。

> **task-251 ②（2026-12-26）**：1.21.1-NeoForge 产品代码无改动（jar E4C04CD2… 23,857,978 B / 125 tests 不变）。更新 scratch untime-2641\meta-1211-neoforge-clean.js：locked join 允许 **clear-only** metadata 包（team remove/reset/objective remove/19 display null/bossbar remove）且要求 model EMPTY；fterSetupEv baseline 改在 join clear 之后；clean-env 重跑 **meta 31/31 PASS**。详见 docs/VERIFICATION.md §15。

> **follow-up F（2026-12-26）**：`issueChallenge` suppressNextGuide 仅 `!clientCompatible` 置 `graceDelivered=true`（同 1.20.4/1.20.6、1.21.11）；`LoginGuiGraceDeliveryTest` +4 → **129 tests**；clean jar `83C219C7…`（23,857,981 B）；clean-env raw 新 jar：meta **31/31**、ux-title **18/18**、ux-void **11/11**；1.21.1 真客户端无 harness → UNVERIFIED。详见 docs/VERIFICATION.md §16。

> **follow-up H（2026-12-26）**：1.21.1 `onLockedMovePacket` 同样移植 stale-teleport look guard（`MoveGuardPolicy.STALE_TELEPORT_DISTANCE=64` + `shouldAdoptPacketLook`；near-anchor 采用包 look，远距/NaN/Inf stale respawn PosRot 用 server 当前 look）；task-182 线程门控/only-moved snap 保留；`RelockStaleLookPolicyTest` +4 → **133 tests**；clean jar `A00FC560…`（23,858,291 B）；clean-env raw 新 jar：meta **31/31**、ux-title **18/18**、ux-void **11/11**；1.21.1 真客户端无 harness → UNVERIFIED。详见 docs/VERIFICATION.md §17。
