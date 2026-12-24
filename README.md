# UniLogin — Minecraft 1.17.1 · Fabric

UniLogin 是面向 Minecraft 服务端的登录认证与未登录保护 Mod：未认证玩家进入服务器后立即被锁定，
只能通过聊天命令（纯原版玩家可用）或可选客户端 GUI 完成注册/登录；密码只以 BCrypt-SHA256
哈希保存在服务端，传输提交使用 RSA-2048 OAEP-SHA-256 + AES-128-GCM 的一次性信封。本分支是
`1.17.1-Fabric` 的 **Universal Jar**（专用服务端 + 可选客户端同一份 jar）。

## 版本

| 项 | 值 |
| --- | --- |
| 分支 | `1.17.1-Fabric`（独立 orphan 分支，无共同历史） |
| Minecraft / 加载器 | `1.17.1` / Fabric Loader 0.16.14 + Fabric API 0.46.1+1.17 |
| 映射 / 构建 | Yarn `1.17.1+build.65`（v2） / Fabric Loom 1.7.4 / Gradle 8.8 wrapper |
| Spec Version | 1.0 |
| Protocol Version | 1（通道 `unilogin:auth`，统一封套见 PROTOCOL.md） |
| Schema Version | 1（SQLite / MySQL / MariaDB / PostgreSQL / H2） |
| API Version | 1.0.0（`io.github.codfish789.unilogin.api`） |
| Mod Version | 1.0.0 |
| Mod ID / groupId | `unilogin` / `io.github.codfish789` |
| 产物 | `build/libs/UniLogin-1.0.0-1.17.1-Fabric.jar`（唯一 Universal Jar，Java 17 / major 61） |
| 许可证 | MITNC-1.0（`LICENSE`，SPDX：`LicenseRef-MITNC-1.0`） |

## 构建

环境：JDK 17（toolchain / `options.release = 17`；Gradle 8.8 wrapper 随仓库提供）。首次构建需要访问
Maven Central、`https://maven.fabricmc.net/` 与 Mojang 版本元数据。仓库根执行：

```bash
./gradlew clean build        # Windows: .\gradlew.bat clean build
```

- 产物：`build/libs/UniLogin-1.0.0-1.17.1-Fabric.jar`（`build/libs` 内唯一交付 jar）。
- 自动化测试：`./gradlew test`（纯 JVM JUnit 5：密码/BCrypt-SHA256 KAT、协议编解码与向量、RSA/AES
  加密/跨 JDK、nonce 防重放、SQLite WAL/写队列/并发/恢复状态机、配置、10 语种 i18n（含 actionbar /
  迟到 locale 刷新策略）、命令与审计脱敏、1.17.1 API/Mixin 目标/refmap 适配等）。
- Fabric API、Minecraft 与 Fabric Loader 由运行环境提供，**不内嵌**；SQLite JDBC、MySQL/MariaDB/
  PostgreSQL/H2 驱动、HikariCP 与 BCrypt 等运行库扁平内嵌进主 jar（见 `build.gradle`）。`fabric.mod.json`
  的 `depends` 要求 `minecraft ~1.17.1`、`fabricloader >=0.15.0`、`java >=17`、`fabric`（Fabric API
  0.46.1+1.17 的总括 mod id 为旧式 `fabric`；各 API 模块是独立 mod，如 `fabric-networking-api-v1`）。

## 安装

- **服务端**：把 `UniLogin-1.0.0-1.17.1-Fabric.jar` 放入服务端 `mods/`（需要 Fabric Loader 与
  Fabric API；服务端不需要任何客户端 Mod）。首次启动生成 `config/unilogin/config.json`、SQLite
  数据库 `config/unilogin/unilogin.db` 与审计日志 `logs/unilogin-audit.log`。
- **客户端（可选）**：把同一个 jar 放入客户端 `mods/`（同样需要 Fabric API）。安装后未认证时默认
  弹出登录 GUI；不安装时玩家通过聊天 `/register`、`/login` 完成认证。客户端本地只保存
  `config/unilogin/client.json`（`lastUiMode` 与可选 `keybind`），永不保存密码或令牌。
- **跨加载器互通（CONTRACT §3.4）**：同一 MC 版本（1.17.1）的 Fabric/Forge 实现共用协议 v1 原始
  字节（通道 `unilogin:auth`；`wire = [discriminator u8 = messageType] || appFrame`，不依赖 FML 通道
  握手）、Schema v1 与 API 语义，设计上可互连并共享账号数据库。本分支收发走 Fabric API 0.46.1+1.17
  的原始自定义载荷（`ServerPlayNetworking`/`ClientPlayNetworking` 的 `Identifier` 通道 API；1.17.1
  没有 Configuration 阶段与 typed payload 注册表）。跨加载器端到端实测状态与证据以
  `docs/VERIFICATION.md` 为准；未实测的组合不视为已验收。

## 用法

- 纯原版玩家：`/register <密码> <确认密码>`、`/login <密码>`、`/changepassword <旧> <新>`、
  `/logout`、`/login gui`（切回窗口登录）；默认别名 `/reg`、`/l`、`/cp`、`/ul`。
- 管理员（OP4 或 `unilogin.admin.*` 权限节点）：`/unilogin register|unregister|changepassword|
  forcelogin|unban|info|binduuid|migrate|reload|purge|gui|help`。
- 默认值要点：BCrypt cost 12；密码 6–64（白名单 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）；账号临时封禁开
  （5 次/10 分钟/15 分钟）；IP 维度封禁默认关；IP 免密默认关；`online-mode=true` 默认休眠；LAN
  默认不认证；`inventoryBackup`/`safeSpawn` 默认关。全部键与默认值以 `docs/contracts/RUNTIME.md`
  为唯一权威。
- 安全边界：RSA+AEAD 信封保护 GUI 提交（防被动窃听与重放，不防主动 MITM）；聊天命令路径为原版
  明文（由服务端日志脱敏与白名单管理），不要把聊天路径宣称为加密通道。
- **1.17.1 聊天/命令拦截**：1.17.1 没有 1.19.1+ 聊天签名，也没有 Fabric 的 `ServerMessageEvents`；
  原版的 `ChatMessageC2SPacket` 同时承载普通聊天与 `/` 命令，因此通过 Mixin 在
  `ServerPlayNetworkHandler#onGameMessage`（HEAD）统一拦截：未认证玩家的普通聊天被取消并回复提示，
  仅白名单命令放行；Tab 补全（`onRequestCommandCompletions`）、私聊（`onClientCommand`）等同样取消；
  已认证玩家不受影响。无需改写任何签名消息。

## 未认证隔离模式（lockdown / void）

`protocol.isolationMode`：**默认 `void`**（用户 2026-12-25 P0：未登录/未注册默认看到虚空、SPECTATOR、
完全无法移动的 2b2t 等待服风格）；显式 `"lockdown"` 才使用原地锁定（可见地图、禁止操作/移动）。
`void` 下未认证/未注册玩家被传送到独立空维度 `unilogin:void`，以旁观者模式待在虚空中，不接收其他
世界数据；**移动被完全冻结**（服务端每 tick/每个位置包即时拉回，无 250ms 节流；允许看视角；客户端
Mod 还本地锁移动输入与 `tickMovement`）。`unilogin:void` **只通过数据包 JSON 定义**（jar 内
`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`，由 1.17.1 自动加载），
**没有**任何 Java 维度/World 注册，也不是原版维度或远坐标等效。大小写不敏感、忽略首尾空白；非法值回退
默认 `void` 并记录 WARN；写入生成的 `config.json`。`/unilogin reload` 只影响新会话与下一次重锁，已在线
会话保持当前隔离直到重锁/重连。

- **`void` 模式**：新加入或 `/logout` 重锁的未认证玩家会保存返回锚点（原维度、坐标、朝向与原
  gamemode），切换为 `SPECTATOR`，并传送到 `unilogin:void` 中按其 UUID 确定的网格点（间隔 512 格，
  y=100，位于世界边界内）——不同未认证玩家互不可见，附近无地形/方块/其他实体。`unilogin:void` 由
  jar 内 `data/unilogin/dimension/void.json` 与 `dimension_type/void.json` 数据包定义（空 `minecraft:flat` +
  `minecraft:the_void` 生物群系，无 layers/features/structures/生物；采用 **1.17.1 数据包格式**：
  flat 设置用 `structures: {structures: {}}`（1.18+ 才改 `structure_overrides`），dimension_type 用
  `min_y -64 / height 384 / logical_height 384`，`infiniburn` 为普通标识符
  `minecraft:infiniburn_overworld`（1.17.1 不接受 `#` tag 语法），且不含 1.18+ 的 `monster_spawn_*` 字段）。
  服务端保护继续生效；`ServerPlayNetworkHandlerMixin` 取消所有改变位置的移动包（推进/拉回立即发
  `requestTeleport`，不节流），旋转-only 包放行（允许看视角）；`ProtectionManager.enforce` 每 tick
  检查位置/维度/游戏模式并立即纠正，持续清零速度/摔落/火/氧气/饥饿、关闭容器、禁止载具/伤害。
  常驻 title 提醒（含 actionbar 每秒倒计时/次数）与聊天提醒在虚空中照常显示。
- **认证成功**（聊天 `/login`/`/register`、GUI 提交、auto 路径）恢复原 gamemode 并传回原维度坐标；
  `/login gui` 在虚空中打开登录 GUI，关闭未认证仍在虚空，登录成功后回原世界；`/logout` 仍只发一条短
  提示并立即显示常驻 `[ Login ]`（此时在虚空中）。
- **回传兜底**：踢出/超时/断开/停服前会先恢复 gamemode 与原位置，避免 playerdata 保存为虚空/旁观者；
  重连时若 playerdata 仍残留 `unilogin:void`（崩服/强杀遗留），会先回到主世界安全出生点并恢复默认
  非旁观者 gamemode，再按正常流程处理（void 模式下会重新进入虚空，返回锚点为主世界安全点）。
- **与 `protection.safeSpawn` / `protection.inventoryBackup` 不兼容**：这两个选项自行管理锚点/传送；
  同时开启时 `void` 自动回退为 `lockdown` 并 WARN（默认两者关闭，不影响默认路径）。不涉及数据库
  schema/审计枚举变更。
- **已知边界**：锁定 void 时 Tab 仅显示自己（其他玩家的 player_info 被逐条重写/移除，认证后恢复）；
  显式 `lockdown` 保留旧行为不隐藏；kill -9 崩溃遗留虚空 playerdata 的救援路径由单元测试与代码覆盖，
  未做真实崩溃实验；safeSpawn/inventoryBackup 组合仅验证回退策略与告警；验证证据与未验证项
  （含真客户端未实测范围）见 `docs/VERIFICATION.md`。

## 安全加固（task-80，对齐 1.20.1-Fabric task-76 的 P0/P1 修复）

> 背景：sec-auditor 在 1.20.1-Fabric 的同类 void 实现中发现两项缺陷，本分支同样存在并已修复：
> ① 未拦截原版 `SpectatorTeleportC2SPacket`，未认证 void SPECTATOR 可 spectate 主世界实体并拉取
> 大量 overworld chunk/实体坐标；② join→void 窗口内原版先发送 overworld chunk/实体/出生坐标。

- **P0-1 C2S 全量审计 / allowlist-deny**：对锁定（未认证/认证中）玩家，`ServerPlayNetworkHandler`
  的每个 C2S 处理器都在 HEAD 被守卫或拒绝（`IsolationSecurityPolicy.LOCKED_C2S_DENY` 39 项 +
  `LOCKED_C2S_ALLOW` 6 项 = 1.17.1 全部 45 个 C2S 处理器；`Fabric1171AdaptationTest` 反射真实 1.17.1
  处理器逐个核对，并检查 mixin 对每个非 allow 处理器都有 `@Inject`）。重点：
  - **`SpectatorTeleportC2SPacket` → `onSpectatorTeleport` 直接取消**：未认证 void 玩家不能再 spectate
    任何主世界实体；`onPlayerAbilities`（飞行/能力开关）同样拒绝。
  - 新增拒绝：`UpdatePlayerAbilitiesC2SPacket`、`RecipeBookDataC2SPacket`、`RecipeCategoryOptionsC2SPacket`、
    `AdvancementTabC2SPacket`、`UpdateCommandBlockC2SPacket`、`UpdateCommandBlockMinecartC2SPacket`、
    `UpdateStructureBlockC2SPacket`、`UpdateJigsawC2SPacket`、`JigsawGeneratingC2SPacket`、
    `BookUpdateC2SPacket`、`QueryBlockNbtC2SPacket`、`QueryEntityNbtC2SPacket`、`ResourcePackStatusC2SPacket`、
    `BoatPaddleStateC2SPacket`、`PlayPongC2SPacket`、`HandSwingC2SPacket`、`CloseHandledScreenC2SPacket`、
    `UpdateDifficultyC2SPacket`、`UpdateDifficultyLockC2SPacket`；原有移动/交互/容器/创造/Tab/
    聊天命令白名单等守卫继续生效。
  - 允许的最小集合（`LOCKED_C2S_ALLOW`）：`ChatMessageC2SPacket`（聊天/斜杠命令共用；经既有命令白名单守卫）、
    `ClientSettingsC2SPacket`（语言/设置 → 迟到 locale 刷新）、`CustomPayloadC2SPacket`（`unilogin:auth`
    鉴权通道）、`KeepAliveC2SPacket`、`RequestCommandCompletionsC2SPacket`（既有守卫返回空补全）、
    `TeleportConfirmC2SPacket`（仅确认服务端传送 id）。
- **P1-2 join→void 出站过滤**：`ServerPlayNetworkHandler#sendPacket(Packet, GenericFutureListener)`（1.17.1
  `sendPacket(Packet)` 的唯一委派入口）在 HEAD 注入；当锁定玩家尚未进入 void（`isolationVoidActive=false`、
  未失败回退、仍在非 void 维度）时，`LockedPacketFilter` 丢弃
  `IsolationSecurityPolicy.PRE_VOID_S2C_DROP`（54 类：chunk/light/block/world event、全部实体/生成/销毁、
  `PlayerPositionLook`/`PlayerSpawnPosition`/`LookAt`/`SetCameraEntity`、粒子/声音/地图/NBT 查询响应/
  world border 等）。`GameJoin`、`PlayerRespawn`、`CustomPayload`（鉴权 Challenge）、`KeepAlive`、
  聊天/Title/Subtitle/Overlay、`PlayerList`、命令树、配方、背包、能力、GameState、Difficulty 等白名单
  放行。`ProtectionManager.enterVoidIsolation` 在 `changeGameMode(SPECTATOR)`/`teleport` **之前** 置
  `isolationVoidActive=true`（锚点同步更新），使 void 的 Respawn/PositionLook/void chunk 正常下发；
  进入 void 后过滤自动关闭；显式 lockdown、已认证/返回中、EXEMPT、关闭会话、void 世界缺失或进入失败
  （`isolationVoidFailed=true` 回退 lockdown）均不过滤。认证成功回到主世界后 overworld chunk 会重新
  下发（raw 实测 121 个），真实客户端不会出现空地形。
- **raw 安全探针（`audit-sec1171.js`，23→26 项）**：默认 void，新玩家 join 与已注册玩家 rejoin 均实测
  `preChunks=0 / preLights=0 / preSpawns=0 / prePositions=0 / preCenters=0`（进入 void 后 81 个 void
  chunk、0 实体、仅 void 坐标）；对 overworld 的已认证目标 B 单发 + 30 连发 `spectate`：`0 new chunk /
  0 spawn / 0 respawn / 0 position / 0 camera`，RCON 3 次采样均仍在 `unilogin:void` 固定 spot、gamemode 3；
  另发 abilities/NBT 查询/arm swing/close/advancement/recipe/resource-pack/pong 等被拒且无 NBT 响应；
  **正对照**：同一 `spectate` 包在 A 已认证且 RCON 切 spectator 后成功把 A 传送到 B（证明包与 UUID
  有效，仅锁定状态拒绝）。/register 与 /login 回原位可动、`/logout` 重进冻结、title/actionbar/i18n/
  迟到 locale、显式 lockdown/ghost、fail3 等全部回归通过。
- **残余说明**：`CustomPayloadC2SPacket` 对锁定玩家放行，以便 `unilogin:auth` 鉴权与 Fabric 通道注册；
  其他 Mod 自定义通道的处理器不属于原版世界数据面，其安全性由对应 Mod 负责。

### task-95 重锁元数据清除 + 锁定他人信息过滤 + 认证 resync（对齐 1.20.1-Fabric task-91 `bbc946f`）

> 背景：`client-e2e` 真客户端发现 `/logout` 重锁只移除 player list / 过滤新包，**不会清除客户端已收到的
> Team / Scoreboard(sidebar) / BossBar**（残留可见）。1.17.1 同样需要主动清除并补齐锁定他人信息过滤与
> 认证恢复：

- **锁定 void 全程过滤其他玩家信息**（`IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP` 7 类）：
  `BossBarS2CPacket`、`DeathMessageS2CPacket`、`PlayerListHeaderS2CPacket`、`ScoreboardDisplayS2CPacket`、
  `ScoreboardObjectiveUpdateS2CPacket`、`ScoreboardPlayerUpdateS2CPacket`、`TeamS2CPacket`。
  - `PlayerListS2CPacket` 逐条重写为**仅自己**（ADD/UPDATE/REMOVE 同 Action；含他人条目则取消并按需重发
    自己条目）；1.17.1 无 `PlayerRemoveS2CPacket`，`/logout` 时用
    `PlayerListS2CPacket(Action.REMOVE_PLAYER, others)` 显式移除已见其他玩家（旧版 `hideOtherPlayersInList` 语义）。
  - 1.17.1 无独立的 clientbound `ChatMessageS2CPacket`/`ProfilelessChatMessageS2CPacket`：`GameMessageS2CPacket`
    按内容选择性过滤——`MessageType.CHAT` 且发送者 UUID 非零（他人聊天/`/me`）丢弃；`MessageType.SYSTEM` 的
    `multiplayer.player.joined`/`.left`/`.joined.renamed` 可翻译系统消息（他人进退服）丢弃；**保留零 sender
    的 CHAT**（UniLogin 自己的 guide/错误/绿字/logout 提示）与 `GAME_INFO`；显式 lockdown 不启用本过滤。
  - 仅在默认 `void` 生效（void 维度已加载、会话存活、未失败、状态 UNAUTHENTICATED/AUTHENTICATING）；过滤在
    `sendPacket(Packet, GenericFutureListener)` 漏斗内与 task-80 pre-void 过滤串联；服务端主动清除/隐藏/恢复时
    用 `AuthSession.isolationListSyncBypass`（try/finally）放行。
- **`/logout` 重锁主动清除**（`clearScoreboardTeamBossBarForLocked`，`relockAfterLogout` 中 `onRelock` →
  `hideOtherPlayersInList` → clear 后调用）：
  1. 所有 Team → `TeamS2CPacket.updateRemovedTeam(team)`；
  2. 每个 Objective 的每个 score → `ScoreboardPlayerUpdateS2CPacket(ServerScoreboard.UpdateMode.REMOVE,
     objective.getName(), score.getPlayerName(), 0)`（**1.17.1 构造器 String 顺序为 objectiveName 先、
     playerName 后，与 1.20.1 相反**；否则 remove 包字段互换），随后
     `ScoreboardObjectiveUpdateS2CPacket(objective, REMOVE_MODE)`；
  3. 全部 **19** 个 display 槽（`Scoreboard.DISPLAY_SLOT_COUNT`）→ `ScoreboardDisplayS2CPacket(slot, null)`；
  4. `server.getBossBarManager().getAll()` 中该玩家为 viewer 的每个 `CommandBossBar` →
     `BossBarS2CPacket.remove(bar.getUuid())`（精确 UUID；**不移除服务端 viewers / 不改 Team/Scoreboard 状态**）。
- **认证成功恢复**（`finalizeAuthSuccess` 在 `ProtectionManager.onUnlock` 后）：`resyncPlayerListAfterAuth`
  （`PlayerListS2CPacket(Action.ADD_PLAYER, online)` 全体在线玩家）+ `resyncScoreboardAndBossBarsAfterAuth`
  （所有 Team `updateTeam(team,true)`；每个被显示槽引用的 Objective 去重后 `createChangePackets`；
  该玩家为 viewer 的 BossBar 显式 `BossBarS2CPacket.add(bar)`，因 `CommandBossBar.onPlayerConnect` 对已在
  viewers 的玩家是 no-op）。反复 `/logout` → 再清，`/login` → 再恢复均成立（raw95 两轮）。
- **证据**：`raw95-1171.js` **21/21 PASS**（初始 locked 无 Team/Scoreboard/BossBar、仅自己可见；锁定中新建
  metadata/改分/改色/他人聊天 0 新包；logout 收到 Team remove / objective remove / score remove（item=目标
  玩家、obj=目标 objective、action=1）/ 19 slot 清空 / 精确 bar remove / player_info remove B + 模型清空；
  login 恢复含当前 score 9；二次 logout/login 再清再恢复）；`Fabric1171AdaptationTest` 12 项 + 
  `IsolationSecurityPolicyTest` 3 项守护 API/表/源码顺序。

## 登录提醒与显示位置（actionbar 口径）

成功连接后首次聊天指引（含 `[Window login]` 可点击按钮）仍只发送一次。CHAT 模式未认证期间，
`protocol.chatReminderIntervalSeconds` 默认 10 秒、`protocol.chatReminderDisplay` 默认 `title`：

- **`title`（默认）**：
  - **大标题**：`[ Register ]` / `[ Login ]`（本地化词），逐字 teal→cyan→indigo→violet 渐变、加粗、
    彩色方括号，**常驻显示**（`TitleFadeS2CPacket(0, 1_000_000, 0)` + `TitleS2CPacket`）。
  - **副标题（subtitle）**：只显示**命令提示**（本地化，`/register <password> <confirm>` /
    `/login <password>`；命令青色加粗、参数灰色），**不再包含倒计时或次数**。
  - **actionbar（快捷栏上方 overlay message）**：显示 `Time left: {seconds}s · Attempts left: {attempts}`
    （10 语种本地化：标签/中点灰、数字金色加粗；如中文 `剩余时间：N 秒 · 剩余次数：N`）。倒计时按服务端
    `authDeadline` **每秒更新**；`Attempts left` 使用服务端真实 `remainingAttempts`（3→2→1，第 3 次
    错密前显示 1，踢出后清空）。Register/Login 两种表单都显示。
  - 实现：进入/切到 CHAT 即发送 `TitleFade + Title + Subtitle + OverlayMessageS2CPacket`；之后每 ~1 秒
    只重发 `OverlayMessageS2CPacket`（秒数或 attempts 变化时立即刷新），不重发 title/fade，不闪断。
  - 清除：认证成功、打开 GUI（含 `/login gui`、REAUTH）、切回 GUI、断开、踢出/超时、切 `chat` 或
    `interval=0` 时发送 `ClearTitleS2CPacket(true)` + `OverlayMessageS2CPacket(空)` 同时清空 title 与
    actionbar；`/logout` 回 CHAT 后立即重新常驻 `[ Login ]`。
  - **无客户端/纯原版路径**：上述 title + subtitle + actionbar 包不依赖 `ClientHello`（`s.hello=false`
    的玩家在宽限后同样进入 CHAT 模式并接收），已由 raw E2E 验证。
  - **迟到 locale 刷新**：收到 `ClientSettings` 语言变化时，若当前正在显示常驻 title（未认证、CHAT、
    title 显示、interval>0），会重新发送整套 title + subtitle + actionbar 以新 locale 渲染（不只是
    每秒刷新的 actionbar）；hello 携带的 locale 初始即生效。
- **`chat`**：每 10 秒在聊天栏发送一条简短提醒（如 `/register <password> <confirm> (49s)` /
  `Please log in: /login <password> (50s)`），不显示 title。
- **`protocol.chatReminderIntervalSeconds: 0`**：完全关闭周期提醒（首次聊天指引仍发送）。
- `protocol.chatReminderDisplay` 大小写不敏感（`title`/`chat`，非法值回退 `title` 并记录 WARN），写入
  生成的 `config.json`；`/unilogin reload` 后立即按新显示/间隔生效。
- Title/Subtitle/Actionbar 使用 1.17.1 原生
  `TitleS2CPacket`/`SubtitleS2CPacket`/`TitleFadeS2CPacket`/`ClearTitleS2CPacket`/`OverlayMessageS2CPacket`
  （均存在于 1.17.1 Yarn 映射），客户端 HUD 由原版处理，无自定义字体依赖。

## 1.17.1 适配要点

- **网络**：1.17.1 没有 1.20.2+ 的 Configuration 阶段与 `PayloadTypeRegistry`/`FabricPacket`。本分支使用
  Fabric API 0.46.1+1.17 的 `ServerPlayNetworking.registerGlobalReceiver(Identifier, ...)`、
  `ServerPlayNetworking.send(...)`、`ClientPlayNetworking` 通道 API，载荷即协议 wire 字节。
- **聊天/命令**：Yarn 1.17.1 中 `ServerPlayNetworkHandler#onGameMessage(ChatMessageC2SPacket)` 同时处理
  聊天与 `/` 命令（无 `CommandExecutionC2SPacket`、无 `onChatMessage`）；注册/注销/建筑交互等包处理
  方法名为 `onSignUpdate`、`onMerchantTradeSelect`（1.19+ 改名为 `onUpdateSign`、
  `onSelectMerchantTrade`）。Mixin 目标与 refmap 由 `Fabric1171AdaptationTest` 守护。
- **默认 void 与移动冻结**：`protocol.isolationMode` 默认 `void`（`ConfigAndUtilTest`/`IsolationPolicyTest`
  守护）；`unilogin:void` 仅由 jar 内数据包 JSON 自动加载（Java 中只有 `server.getWorld(RegistryKey…)`
  查找，无任何维度注册）；新增客户端 `ClientPlayerEntityMixin`（`tickMovement` HEAD cancel）与
  `KeyboardInputMixin`（清零输入轴）在未认证时本地锁移动，`MinecraftClient`/`ClientPlayerInteractionManager`
  锁交互；`ServerPlayNetworkHandlerMixin#onPlayerMove` 对 void 位置包即时纠正、旋转-only 放行。
- **GUI**：1.17.1 无 `DrawContext`、无 `Tooltip`/`ButtonWidget.builder`、无 `Text.literal`；`LoginScreen`
  用 `MatrixStack` + `DrawableHelper.fill`、`TextFieldWidget`/`ButtonWidget` 旧式构造器、
  `new LiteralText(...)`，眼睛图标按钮与 tooltip 由屏幕自行绘制（`renderTooltip`），`onClose()` 为
  modal 关闭钩子（无 `Screen.close()`）。`MinecraftClient#doAttack`/`doItemUse` 在 1.17.1 返回 void
  （mixin 用 `ci.cancel()`）；`ClientPlayerInteractionManager#interactBlock`/`interactItem` 比 1.18.2
  多 `ClientWorld`/`World` 参数。
- **服务端 API**：`ServerPlayerEntity#getServerWorld()`（1.17.1 无协变 `getWorld()`）；
  `CommandRegistrationCallback` 为 `command.v1`（`(dispatcher, dedicated)`）；无
  `ServerLivingEntityEvents`/`ServerMessageEvents`（伤害免疫由 `ServerPlayerEntityMixin#damage` 实现）；
  维度键用 `RegistryKey.of(Registry.WORLD_KEY, id)`（`net.minecraft.util.registry`）。
- **Gson 2.8.0**：Minecraft 1.17.1 带 Gson 2.8.0（无 `JsonParser.parseString/parseReader`、无
  `JsonObject.keySet`、`deepCopy` 非 public）。核心配置/i18n/客户端配置全部改用
  `new JsonParser().parse(...)` + `core.util.J8`（deepCopy/keys）兼容层，并由测试守护。
- **空维度**：`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`（1.17.1
  codec 格式，见上节；数据包自动加载，不需要额外模块）。
- **未使用**：Configuration 阶段网络、`FabricPacket`、`DrawContext`、`Identifier.of`（1.17.1 用
  `new Identifier(...)`）、`Text.literal`。

## 契约与文档

- 分支声明与基线：[CONTRACT.md](CONTRACT.md)
- 统一 UX 标准副本：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)
- 契约基线副本（不得在分支内私改）：
  [CONTRACT.md](docs/contracts/CONTRACT.md) ·
  [PROTOCOL.md](docs/contracts/PROTOCOL.md) ·
  [SCHEMA.md](docs/contracts/SCHEMA.md) ·
  [API.md](docs/contracts/API.md) ·
  [RUNTIME.md](docs/contracts/RUNTIME.md) ·
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md) ·
  [FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)
- 真实验证记录、未验证项与限制：[docs/VERIFICATION.md](docs/VERIFICATION.md)

## 许可证

MITNC-1.0；完整原文见 [LICENSE](LICENSE)。作者/提交者：Codfish789 <codfish@codfish.top>。
