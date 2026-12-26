# UniLogin — 1.21.11 NeoForge

UniLogin 是一个服务端权威的登录/注册 Mod：强制未登录保护、密码认证（BCrypt-SHA256）、
GUI 加密信封（RSA-2048 OAEP-SHA-256 + AES-128-GCM）与纯原版可用的聊天命令登录双模。
本分支是 **Minecraft 1.21.11 + NeoForge 21.11.x** 的 Universal Jar（服务端与可选客户端同一产物）。
按 1.21.11 最新标准（对齐 1.21.11-Fabric `3b85c20` 与 1.20.6/1.20.4 NeoForge 的 2026-12-26 安全加固）在独立 orphan 分支重新实现。

## 版本四元组

| 项 | 值 |
| --- | --- |
| 分支 | `1.21.11-NeoForge`（orphan，独立历史） |
| 支撑版本 | **MC 1.21.11 · NeoForge 21.11.48 · Java 21（class major 65）** |
| 构建工具 | Gradle Wrapper 8.14.9 · ModDevGradle `2.0.151` · 官方 Mojang mappings |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 通道 | `unilogin:auth` |
| 产物 | `build/libs/UniLogin-1.0.0-1.21.11-NeoForge.jar`（唯一 Universal Jar；task-follow-upH clean build SHA-256 `60D6B5C7…`（136 tests）） |
| 许可证 | MITNC-1.0（`LICENSE` 全文） |

## 构建

要求：JDK 21（`gradle.properties` 固定本机 `org.gradle.java.home=C:/Program Files/Java/jdk-21.0.12.1`，换机请用 `JAVA_HOME` 指向 JDK 21）、Gradle Wrapper 8.14.9。
首次构建由 ModDevGradle 2.0.151 下载 NeoForge 21.11.48 / Minecraft 1.21.11 并用 NFRT 重编译（本机首次 `compileJava` 约 4 分 14 秒，之后增量/clean build 约 15–45 秒；缓存在 Gradle/NFRT 缓存中）。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat clean build
```

产物：`build/libs/UniLogin-1.0.0-1.21.11-NeoForge.jar`（Java 21，major 65；内含 SQLite/H2/MySQL/MariaDB/PostgreSQL 驱动与 JBCrypt）。
自动化测试：`.\gradlew.bat test`（**118/118**，15 类）。真实验证记录与未验证项见 `docs/VERIFICATION.md`。

## 安装与使用

1. 将 `UniLogin-1.0.0-1.21.11-NeoForge.jar` 放入服务端 `mods/` 并启动（需 **NeoForge 21.11.48** for 1.21.11，Java 21）。
2. 首次启动生成 `config/unilogin/config.json`（默认安全值：`isolationMode=void`、`chatReminderDisplay=title`、
   `chatReminderIntervalSeconds=10`、`authTimeoutSeconds=60`、`mobTargetImmunity=true`）；数据库默认
   `config/unilogin/unilogin.db`（SQLite，WAL）。
3. 纯原版/无客户端玩家可直接连接：收到本地化短指引后，用 `/register <密码> <确认密码>`、`/login <密码>` 完成认证；
   未认证期间显示常驻彩色标题 + 仅命令副标题 + 每秒 actionbar（`Time left` / `Attempts left`，真实次数 3→2→1，错密即时刷新）。
4. 可选：客户端同时安装本 jar。服务端在协商后的 `unilogin:auth` 通道下发 Challenge，客户端弹出模态登录/注册 GUI，
   提交 AES-GCM 加密信封；GUI 内可一键切回聊天命令登录。
5. 管理员命令：`/unilogin help`（`/ul` 别名；别名 `/l`、`/reg`、`/cp` 均为完整命令树副本，裸别名也可识别），默认 OP4。
6. 隔离模式：`protocol.isolationMode` **默认 `void`**（缺失/非法值也归 `void`；进入 `unilogin:void` 纯数据包空维度、
   SPECTATOR、硬冻结移动仅可转视角，认证后回原位置/原模式）；显式 `lockdown`（留在原地、禁止操作、可见地图）；
   与 `protection.safeSpawn`/`inventoryBackup` 冲突时回退 `lockdown` 并 WARN。

## 1.21.11 全标准要点

- **actionbar + i18n**：10 语种 **167 键**（`unilogin.reminder.actionbar`；subtitle 仅命令去秒）；`ClientboundSetActionBarTextPacket`
  每秒刷新；标签灰/数字金 bold（1.21.11 用命名 `ChatFormatting`，标题渐变仍 RGB `TextColor`）；真实 attempts 3→2→1 两表单均显示、
  错密即时刷新；迟到 ClientSettings 整组重发 title/subtitle/actionbar（不重置 deadline/attempts）；认证/GUI/chat/interval0/踢出先
  `clear_titles` + 空 actionbar 再断开；`/logout` 重显；`chat` 10s 单行 / `interval=0` 仅 guide。
- **默认 void + 硬冻结**：`unilogin:void` 仅 1.21.11 新 schema 数据包 JSON（`data/unilogin/dimension/void.json` +
  `dimension_type/void.json`；flat + `minecraft:the_void` + `layers: []`；无 Java 维度注册）；SPECTATOR + 每 UUID 512 格固定点；
  服务端 `handleMovePlayer` 位置包立即 `teleport` 回锚（无 250ms 节流）+ 每 tick 兜底 + look-only 放行并同步视角；
  **客户端本地移动冻结**：`LocalPlayerInputMixin` 在 `LocalPlayer.aiStep` 的 HEAD、**`ClientInput.tick()` 调用之后(AFTER)**、TAIL
  三处清零 `keyPresses`（1.21.11 `Input` record）+ `moveVector`（`ClientInputAccessor`）+ 速度/冲刺，避开“HEAD 清零后被
  KeyboardInput 重填”的坑；旧版 `KeyboardInputMixin/LocalPlayerMixin` 已移除。
- **C2S allowlist/deny（1.21.11 真实 63 handler 全覆盖）**：`LOCKED_C2S_ALLOW=17` + `LOCKED_C2S_DENY=46`；启动反射校验
  `ok (all locked handlers accounted)`。含 `handleTeleportToEntityPacket`(spectate)、交互/容器/创造/查询/命令块/结构/TestBlock/
  ChangeGameMode/Debug 订阅等；保留聊天/命令/保活/自定义载荷/load/tick-end/look-only 移动。1.21.11 新包：`PickItemFromBlock/Entity`、
  `BundleItemSelected`、`ChangeGameMode`、`DebugSubscriptionRequest`、`SetTestBlock`、`TestInstanceBlockAction`、`ClientTickEnd`、
  `AcceptPlayerLoad`；common 的 `CookieResponse`/`CustomClickAction`/`ResourcePackResponse` 也拒绝。
- **出站过滤（1.21.11 API）**：`ServerCommonPacketListenerImpl.send(Packet, ChannelFutureListener)` HEAD 过滤；pre-void 出站表补
  `EntityPositionSync/MoveMinecart/ProjectilePower/GameTestHighlightPos/TrackedWaypoint/SetTime/Debug*` 等（0 overworld
  chunk/spawn/position 泄漏）；locked-info 隐藏 player_info(仅自己)/Team/Scoreboard(含 19 display 槽与每分 reset)/BossBar/
  Tab header/他人聊天/join-leave/死亡/Waypoint；`/logout` 主动清除 Team、每分 reset、Objective、19 display 槽、viewer-only
  CommandBossBar remove、PlayerInfoRemove(others)；auth resync 恢复。
- **顶号前置**：`ServerLoginPacketListenerImpl.verifyLoginAndFinishConnectionSetup` HEAD 先于 vanilla `disconnectAllPlayersWithProfile`
  拒绝同 UUID / 同名(忽略大小写)登录且保留旧会话；`PlayerList.placeNewPlayer` HEAD 二道防线；`onPlaceNewPlayer` 同时布置 pre-void 过滤。
- **别名**：`UniLoginCommands.buildRootLiteral` 生成完整根命令树副本（裸 `/l`、`/reg`、`/cp`、`/ul` 与带参调用均可），
  `ServerStartedEvent` 时按加载后的配置同步；reload 仍生效。
- **NeoForge 事件可取消性 / 怪物 targeting**：`LivingChangeTargetEvent` 区分 `BEHAVIOR_TARGET`（`setCanceled(true)`，
  `StartAttacking` 检查 isCanceled/空目标）与 `MOB_TARGET`（`setNewAboutToBeSetTarget(null)` → `Mob.setTarget(null)`）；
  锁定时 `clearLockedTargets` 在 `onLockStarted` 与每 8 tick 清扫 Mob.target、Brain `ATTACK_TARGET`/`ANGRY_AT`、
  `lastHurtByMob`、`NeutralMob` persistent anger；认证后不再拦截（自动恢复）；`mobTargetImmunity` 可配。
- **锚点落地 `safeAnchorY`**：join / relock / void 返回锚点 Y 向下最多 24 格寻找“实体方块+上方 2 格可通行”的地面
  （`IsolationPolicy.safeAnchorY` + `Protection.groundedAnchorY`）；同时修复 1.21.11 中 `ServerPlayer.teleportTo(...)`
  会触发 `EntityTravelToDimensionEvent`（同维度也触发）导致 lockdown 回锚被自己取消的问题（仅取消真实跨维度）。
- **平台限制**：NeoForge 21.11 配置阶段强制 modded channel negotiation；raw/原版客户端不能收发 `unilogin:auth` 自定义载荷
  （只能走纯原版聊天命令路径）；线上应用层字节仍与同版本 Fabric/Forge 一致。`server-only` Mixin 仅专用服务器生效。
  真实 Java 21 1.21.11 NeoForge dev 客户端已做 AutoClient 验证（task-166/178：Challenge/hello/GUI、默认 void/9 项冻结、真鼠标 look、3 错踢、flat 认证后可动、/logout、zh、lockdown 最小；见 `docs/VERIFICATION.md` §7–8）；真鼠标 look/3 错踢等仍有 UNVERIFIED 项。

## 安全边界（摘要）

- 密码只存于服务端：`Base64(SHA-256(UTF-8(password)))` 预哈希后做 BCrypt（默认 cost 12）；日志/审计/API 永不包含明文、
  预哈希、哈希、盐、nonce 或私钥。
- GUI 提交信封：RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM；AAD = `unilogin:auth:v1` ‖ requestId；nonce 一次性原子消费。
- 聊天命令路径（`/login <密码>`）为原版明文命令，服务端做控制台/日志脱敏，不提供传输加密；需外层 TLS。
- 未登录玩家全维度锁定：C2S allow/deny 白名单、movement 硬冻结、join→void 出站过滤、player_info/Team/Scoreboard/BossBar 隐藏、
  重复登录前置拒绝、聊天三错踢并先清 title/actionbar；数据库存储故障 Fail-Closed。
- **1.21.11 raw 限制**：`unilogin:auth`（Challenge/GUI 信封）只有真正协商 NeoForge 通道的客户端可用；raw 测试仅覆盖
  原版聊天命令路径与 vanilla 包面。详见 `docs/VERIFICATION.md`。

## 契约与文档

- 契约副本：[docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md)、[PROTOCOL.md](docs/contracts/PROTOCOL.md)、
  [SCHEMA.md](docs/contracts/SCHEMA.md)、[API.md](docs/contracts/API.md)、[RUNTIME.md](docs/contracts/RUNTIME.md)、
  [I18N_KEYS.md](docs/contracts/I18N_KEYS.md)、[protocol-vectors.json](docs/contracts/protocol-vectors.json)。
- 增补体验标准：[docs/UX_STANDARD.md](docs/UX_STANDARD.md)；retrofit 清单：[docs/RETROFIT_CHECKLIST.md](docs/RETROFIT_CHECKLIST.md)。
- 分支契约声明：[CONTRACT.md](CONTRACT.md)；验收基线：[docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md)。
- 真实验证记录（含 raw 结果、已修问题、未验证项）：[docs/VERIFICATION.md](docs/VERIFICATION.md)。
- 公共 API 包：`io.github.codfish789.unilogin.api`（`UniLoginAPI`、枚举、事件、`spi.PremiumVerifier`）。

## 许可证

MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），完整原文见 [LICENSE](LICENSE)。作者：Codfish789 &lt;codfish@codfish.top&gt;。

> **task-251（2026-12-26）**：① relock/move race 修复：新增 MoveGuardPolicy（PASS/DEFER_TO_SERVER_THREAD/HANDLE_NOW）；unilogin HEAD 在 Netty 线程只 return（不对 onLockedMovePacket/teleport/cancel），靠 vanilla ensureRunningOnSameThread 重调度到服务端线程后才 cancel+snap；task-178 only-moved snap 保留。MoveGuardPolicyTest +6 → **128 tests**；clean jar SHA-256 B980EAE8…（23,865,480 B）；真客户端 
v_void_main stress **3/3 轮 52/0 PASS**（新用户 A/B/C）。1.21.11 raw 本轮未跑（UNVERIFIED-pending）。详见 docs/VERIFICATION.md §11。

> **follow-up F（2026-12-26）**：`issueChallenge` suppressNextGuide 仅 `!clientCompatible` 时置 `graceDelivered=true`（修 CHAT→`/login gui` clearTitle 后 stale grace 重发 HUD）；`LoginGuiGraceDeliveryTest` +4 → **132 tests**；clean jar `5462FA33…`（23,865,483 B）；真客户端 `nv_void_main` **52/0 PASS**（`nv_login_gui_clears_hud` PASS）；metapre/meta 本 jar 未重跑（UNVERIFIED-pending），1.21.11 raw 未跑。详见 docs/VERIFICATION.md §12。

> **follow-up H（2026-12-26）**：移植 1.17.1 G 的 stale-teleport look guard 到 1.21.11 `onLockedMovePacket`（moved 判定前不再无条件 setYRot/用包 yaw 传送；`MoveGuardPolicy.STALE_TELEPORT_DISTANCE=64` + `shouldAdoptPacketLook`；near-anchor 保留 mouse look，远距/NaN/Inf stale respawn PosRot 用 server 当前 look）；task-251 线程门控/task-178 only-moved snap 保留；`RelockStaleLookPolicyTest` +4，既有 2 pin 适配 → **136 tests**；clean jar `60D6B5C7…`（23,865,851 B）；真客户端 `nv_void_main` **2/2 轮 52/0 PASS**；metapre/meta 本 jar 待复测、raw 未跑。详见 docs/VERIFICATION.md §13。

> **follow-up H 真客户端 metapre/meta（impl-2641-fabric，2026-12-26）**：新 jar `60D6B5C7…`/`feba0e0`（136 tests）**metapre 5/5 + meta 5/5 PASS**（锁定前/后 model 全 0、锁定隐藏→AUTH→恢复→logout 清→login 复；`already exists`/`Requested creation`/`Network Protocol Error` 0）；1.21.11 raw 仍未跑、1.21.1 真客户端无 harness UNVERIFIED。详见 docs/VERIFICATION.md §14。
