# UniLogin 分支契约声明 — 1.13.2-Fabric（Legacy Fabric）

- 分支：`1.13.2-Fabric`（**独立 orphan**，与 main 及其他分支无共同历史；未 merge/rebase/cherry-pick）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 文件级副本，未 merge）
- UX 增补规范：`docs/UX_STANDARD.md`（main 最新文件级副本，含 2026-12-25 actionbar/迟到 locale 澄清与
  2026-12-26 “`void` 只允许 datapack 维度 JSON、不得 Java 注册/原版维度冒充”的用户口径，及
  §5.2 “无 datapack 维度机制的旧版本如实标 void 未实现、默认回退 lockdown”的旧版本例外）
- Spec Version：1.0　Protocol Version：1　Schema Version：1　API Version：1.0.0　Mod Version：1.0.0
- Mod ID：`unilogin`；基础包 `io.github.codfish789.unilogin`；作者 `Codfish789 <codfish@codfish.top>`
- 许可：MITNC-1.0（SPDX `LicenseRef-MITNC-1.0`），根 `LICENSE` 原文，Jar 内 `META-INF/LICENSE-UniLogin`
- 目标：Minecraft **1.13.2**（protocol **393**）/ **Legacy Fabric**（fabric-loader 0.18.3，legacy yarn
  `1.13.2+build.604`，legacy intermediary gen 1，fabric-loom 1.16.2 + legacy-looming 1.16.1，Gradle 9.5.0
  wrapper，Java 8 / class major 52）
- 交付物：`build/libs/UniLogin-1.0.0-1.13.2-Fabric.jar`（唯一，Universal；不 shade 任何 MC/Fabric/Legacy
  Fabric/Mixin 类；flat 打包 jbcrypt、sqlite-jdbc、H2、MySQL、MariaDB、PostgreSQL、slf4j-api/nop）

## 1. 线缆 / 协议 / 通道

- 通道：`unilogin:auth`（原版 1.13.2 `CustomPayload` C2S/S2C，Identifier）；wire = `[u8 messageType] ||
  appFrame`；`appFrame = "ULGN" || u16be(1) || u8 type || fields`；协议版本 1；与冻结 `PROTOCOL.md` 一致。
- 加密：RSA-2048 OAEP-SHA-256（MGF1-SHA-256）+ AES-128-GCM AuthSubmit；nonce/requestId/replay/限流；
  ASN.1 公钥；16 进制向量由 `ProtocolVectorsTest` 覆盖；真实 1.13.2 Fabric 专服 raw 393 E2E 实测
  `Challenge`/`ClientHello`/`ModeState`/`OpenGui`/`AuthSubmit`/`AuthResult`/`Kick` 全流程。
- 加载器差异（如实声明）：**不依赖 Fabric API / Legacy Fabric API**（Legacy Fabric API 无 1.13.2 构建，
  1.13.2 的 1.13.x API 在 1.12.2 上必崩、无 1.13.2 产物）。平台事件/网络/命令由本分支自带的 Fabric
  Loader **Mixin**（`unilogin.mixins.json`：MinecraftServerMixin、PlayerManagerMixin、
  ServerPlayNetworkHandlerMixin）与原版包/命令实现；remapJar 后 Mixin 注解目标已重映射为 intermediary
  （`onDisconnected→method_7456`、`stopServer→method_3034`，实查 jar 字节码）。
- 线缆对同 MC 版本各加载器互通：与 1.13.2-Forge 相同的协议字节与 Schema。

## 2. 存储 / 配置 / API

- Schema 与 SQLite WAL/只读池/队列/排空/Fail-Closed、多 JDBC、审计 JSONL 脱敏、`$unilogin$bcrypt-sha256$`
  哈希、10 语种 i18n 资源、API/事件/SPI 与冻结契约一致（核心 `api/`、`core/` 与 1.13.2-Forge 重建共享）。
- 配置（`config/unilogin/config.json`，fresh 默认）：`protocol.chatReminderIntervalSeconds=10`、
  `chatReminderDisplay="title"`、**`isolationMode="lockdown"`**；trim/大小写归一，非法值回退 `lockdown` +
  WARN/invalidKeys；reload 对新会话/下一周期生效。`void` 为不支持值 → **单条 WARN + fail-safe 回退
  lockdown**（不重试、不传送、不切 spectator）；不注册任何 Java 维度、不使用原版维度替代。
- **隔离口径（用户 2026-12-26 裁决）**：`unilogin:void` 只能由 datapack 维度 JSON 定义；1.13.2 无该机制
  → **void 未实现**，默认 `lockdown`。详见 VERIFICATION §8。
- API Version 1.0.0：`UniLoginAPI`、事件（PreAuth/AuthSuccess/AuthFailure/Register/Logout）、SPI
  （`PremiumVerifier`）同契约；TrueUUID 反射软集成（缺类/异常 fail-closed，不阻断登录）。

## 3. UX 标准（`docs/UX_STANDARD.md` 增补，均已实现并 raw E2E 实测）

- **title**：常驻彩色渐变 `[ Register ]`/`[ Login ]`（1.13.2 仅 16 色 → 多段青→蓝→紫 bold 调色板），
  `TitleS2CPacket` TIMES(0,1000000,0)+TITLE+SUBTITLE；每秒 actionbar 不重发 title。
- **subtitle**：仅命令（`/register <password> <confirm>` / `/login <password>`；10 语种去秒数）。
- **actionbar**：`TitleS2CPacket.Action.ACTIONBAR` = `Time left: Ns · Attempts left: K`（灰标签/金粗数字），
  每秒递减、来自服务端真实 `remainingAttempts`（3→2→1、错密立即刷新）；Register/Login 均显示；
  auth/GUI/`/login gui`/切 chat/interval=0/踢出断开 → `CLEAR` + 空 `ACTIONBAR`；`/logout` 单条后重显。
- **10 语种 167 keys parity**（en_us/zh_cn/zh_tw/ja_jp/ko_kr/de_de/fr_fr/es_es/pt_br/ru_ru）；
  `unilogin.reminder.actionbar` 新增；zh 精确 `剩余时间：{seconds} 秒 · 剩余次数：{attempts}`。
- **迟到 locale**：`ClientSettings` 语言变化（含无 ClientHello 的 vanilla 路径）→ 有效 locale 变化时
  立即三件套重发（不重置 deadline/attempts、不重复 guide）；guard 与 tick 双侧捕获。
- **无 Mod/no-hello**：不依赖 `s.hello`；title/subtitle/actionbar 照发（raw nohello 实测）。
- **display=chat**：10s 单行短 chat（含剩余秒）；**interval=0**：仅初始 guide；均无 title/actionbar。
- **命令**：`/login /l /register /reg /changepassword /cp /logout /unregister /unilogin /ul`（含配置别名）
  启动时注册到原版 Brigadier dispatcher（控制台/RCON 可用）；玩家聊天中的 UniLogin 根命令在入站
  guard 中直接路由到 `AuthManager`，口令不进入原版命令分发/日志；chat 路径 `/login` 三错 → KICK(25)+断开。
- **重锁锚点**：`/logout`（含受击浮空）向下扫描实体方块，anchor = 地面 Y+1（两个可通行格），记录
  `UniLogin relock anchor grounded: y A -> B at (x, y, z)`；grounded 不变；实测 2 轮 13.5s 不 floating 踢。

## 4. 锁定期安全（raw 393 E2E 实测）

- 入站 allowlist（`UniLoginChannelGuard`，Netty pipeline `unilogin_guard`）：locked 仅放行
  KeepAlive / PlayerMove（tick 立即拉回，保留 yaw/pitch）/ TeleportConfirm / ClientSettings（先推 locale）/
  `CustomPayload unilogin:auth` / chat（路由后丢弃或白名单命令）；其余（spectate、dig、place/use、
  use-entity、clickwindow、creative、abilities、tab-complete、vehicle、sign/book、input、client status、
  未知 mod 包）全部丢弃。dig/use 丢弃后调度 `BlockUpdateS2CPacket` 目标+六邻 resync（负坐标实测）。
- tick 强制：每 tick `requestTeleport` 回 anchor（epsilon 1e-4，无节流）、velocity=0、fallDistance=0、
  onGround=true；24 格内 mob target/attacker 若为锁定玩家则清空并记日志（认证后不再清，mob 可正常攻击）。
- 元数据（`unilogin_out_guard`，锁定期间过滤）：PlayerList（仅自己）、Team、Scoreboard Objective/
  Display/Score、BossBar、他人 Chat、CombatEvent、Tab header/footer 全部隐藏；UniLogin 自身 chat 与
  显式 clear/restore 快照以 identity 标记放行；Title 始终放行。
  - 认证成功 → `onAuthInfoResync`：从真实服务端状态重发 PlayerList(全部在线) + Tab header/footer +
    Team(create) + Objective + Scores + 19 display slots + BossBar(`class_4403` 管理器 ADD)；
  - `/logout` → `onRelockInfoHide`：PlayerList REMOVE(others) + 空 header + display null + Score REMOVE +
    Objective REMOVE + Team REMOVE + BossBar REMOVE（并附捕获的 bar REMOVE）；
  - 再 `/login` 恢复；`onInfoDisconnect` 清理捕获状态。
- **dup 登录**：`PlayerManager.method_21386(SocketAddress, GameProfile)`（canPlayerLogin，登录阶段）注入
  `AuthManager.preJoinReject`，先于 vanilla duplicate kick 拒绝同名/大小写变体新连接并给出登录期断开
  原因；旧会话（已认证或仍锁定）保留在线；旧会话退出后正常重连。
- **入站框架**：`MinecraftServerMixin`（run HEAD 启动 runtime/注册命令/挂 Tickable，stopServer/run TAIL
  关闭）、`PlayerManagerMixin`（canPlayerLogin 防顶号 + `method_12827` TAIL 装 guard/`onPlayerJoin`/
  `onRelockInfoHide`）、`ServerPlayNetworkHandlerMixin`（onDisconnected → onPlayerQuit）。

## 4.1 客户端层（task-142；Fabric 1.13.2，无 Fabric API）

- 入口：`fabric.mod.json` → `entrypoints.client = io.github.codfish789.unilogin.client.UniLoginFabricClient`；
  client Mixin 配置 `unilogin.client.mixins.json`（`MinecraftClientMixin`、`KeyboardInputMixin`、
  `ClientPlayerEntityMixin`、`ClientPlayNetworkHandlerMixin`）；remapJar 后注解目标已重映射为 intermediary。
- `ClientState`：Challenge/ClientHello（locale/version/preferred UI mode）/ModeState/OpenGui/AuthSubmit/
  AuthResult/KICK/Error；真实 deadline + remainingAttempts；GUI/CHAT 状态机；`/login gui`（`OpenGui`）重开；
  认证成功 `CLEAR` title/actionbar、关闭 GUI；`/logout` 新 Challenge 重显；错密 errorKey 本地化。
- `GuiUniLogin`（`extends Screen`，对照 1.13.2-Forge `UniLoginScreen`）：标题仅表单名；每密码框独立
  20×20 代码绘制眼睛（未显示 `*` 掩码）；Time left/Attempts left（真实值）；本地化错误/提示；TAB 切框、
  Enter 提交、**ESC 不关闭（模态）**；Submit / Switch to CHAT / Disconnect 自绘按钮；`/login gui` 打开、
  server form 变化（NOT_REGISTERED→Register）实时重建；`removed()` 清口令；`shouldPauseGame()=false`。
- `ClientRuntime`：连接/本地玩家变化与断开 → `ClientState.reset()`（helloSent、challenge、mode、form、
  error、pending、title/welcome 全清、pendingToken++）；首 Challenge 重发 ClientHello；`onPlayerQuit`/
  `onDisconnected` 双钩；`onRespawn`。
- **本地移动输入锁**：1.13.2 `KeyboardInput.tick()` **TAIL**（键盘采样后）清零 `movementForward/
  movementSideways/pressing*/jumping/sneaking`；`ClientPlayerEntity.tickMovement()` HEAD 与 client tick
  再清零 velocity / sprint / flying；永不修改 yaw/pitch（look 保留）；仅当 `ClientState.interactionLocked()`
  （已收 Challenge 且未认证/未不兼容/未断开）。**真客户端**：锁定下强制按 W+Space+Shift+Ctrl 60 tick →
  `maxHorizontalDev=0.0000`（阈值 0.05），认证后同操作 40 tick → 位移 8.075（正对照）。
- **交互/攻击预测锁**：`MinecraftClient.doAttack()` / `doUse()` / `handleBlockBreaking(boolean)` /
  `doPick()` HEAD 取消（locked 时）；服务端入站 guard 仍为权威（raw protect 13/13）。
- **未认证 GUI 防弹窗**：locked + GUI 模式时 `MinecraftClient.setScreen` 仅放行 `GuiUniLogin`、
  `DisconnectedScreen`、显式 CHAT 切换（`ChatScreen` → 自动 `ModeSwitch(CHAT)` 并在同一按键打开聊天屏）；
  暂停菜单（GameMenuScreen）/背包/其他弹窗被取消并可恢复 `GuiUniLogin`；CHAT 模式/已认证保持 vanilla 行为。
- **task-158 P1 修复**：所有 anchor 捕获点（初始 join / onRespawn / pendingRestore / `/logout` / 模式回落）均走
  `safeAnchorY`；锁定玩家免疫非 OUT_OF_WORLD 伤害（`ProtectionPolicy.cancelsDamage` + `ServerPlayerEntityMixin`），
  `OUT_OF_WORLD`（`/kill`）保留以支持重生；`MobEntity.setTarget` 禁止选锁定玩家 + tick sweep；guard 放行
  `ClientStatusC2SPacket PERFORM_RESPAWN`；首次 T 同时切 CHAT 并打开 ChatScreen（原两次 T 流程废弃）；
  `zh_cn unilogin.reminder.actionbar` = `&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`
  （`剩余时间：N 秒 · 剩余次数：N`，UX_STANDARD 精确要求）。
- **task-173/task-190 真客户端修复**：命令认证（`/register`、`/login`、`/l`）成功后服务端按主契约
  `PROTOCOL.md §6.8/§3.4` 发**主动 OK 通知** `S2C_AUTH_RESULT(action=0, requestId=0, code=0,
  remainingAttempts=0xFF, retryAfterMs=0, banRemainingMs=0, authMethod=1..4)`（**action=0/rid=0 不是非法形状**；
  服务端 `AuthManager.applyOutcome` 的 `!viaProtocol` 分支保持契约形状）。修复在 Fabric 客户端：
  `ProtocolCodec.parseAuthResult` 放行 `requestId==0 && action==0` 的主动 OK（旧逻辑误拒 `action=0+authMethod>=1`），
  `ClientState.onAuthResult` proactive 仍只认 `rid==0 && action==0 && code==0 && authMethod∈1..4`（不接受 action 1/2
  作为主动 OK；AuthSubmit 回显仍按 pending requestId 匹配）；`onChallenge` 在 AUTHENTICATED 时（/logout 重锁）
  回 CHALLENGE_READY；`ServerPlayNetworkHandlerMixin.tick` 对锁定玩家清零 vanilla floating 计数
  （`field_13878/field_8932`），防止锁定玩家移动包停止后的 `floating too long` 踢线。
- **task-237 meta pre-clear 兜底**：`FabricBridge.onAuthInfoResync` 在发出权威快照（player list/Tab/team create/
  objective create/display/bossbar ADD）之前，若该连接客户端尚未被 join/relock 的 `onRelockInfoHide` 清空
  （`clientMetadataCleared` 门控），先发 metadata-only pre-clear（team remove；score REMOVE + objective remove；
  全 display slot null；bossbar remove manager+captured；best-effort；不动 player list/Tab/server）。门控原因：
  1.13.2 vanilla client `onTeam(mode=1)` 对不存在的 team 也调用 `removeTeam(null)` → NPE（实测 12 次），
  故 hide 之后不得再盲发 remove。`onRelockInfoHide` 完成置位、resync 成功清位、disconnect 清位。
- 可选键位 `key.unilogin.toggle` 未移植（无 Fabric API 键位注册；GUI 经 `/login gui` 或服务器 `OpenGui` 打开）；
  AutoClient probe 仅由 `-Dunilogin.autoclient=1` 启用（测试用；正常游玩无影响）。
- 真客户端实测（Loom `runClient`，1.13.2 Legacy Fabric + legacy yarn，AutoClient probe）：见 VERIFICATION §6。

## 5. 已知未完成 / 偏离（不构成契约修订，详见 VERIFICATION）

1. **`void` 未实现**（1.13.2 无 datapack 维度机制；按用户裁决不 Java 注册、不用原版维度等效）；默认
   `lockdown`，显式 `void` 单条 WARN + fail-safe lockdown。
2. **客户端层已补齐（task-142）**；未自动/未验证项：真实鼠标点按 GUI 控件（眼睛/按钮/输入框/ESC/TAB）、
   交互/攻击预测锁的真实瞄准命中、客户端截图、可选键位 `key.unilogin.toggle`（未移植）。AutoClient probe
   以程序方式提交 `ClientState.submit`、强制 KeyBinding 按下验证本地移动锁、并用 ConnectScreen 同 JVM
   重连；详见 VERIFICATION §6/§7。
3. `protection.inventoryBackup` 未实现（返回 null/false；核心在开启时拒绝）；`pending_restore`/`safeSpawn`/
   `blindness` 未接入（与 1.13.2-Forge 一致，开启被拒）。
4. 无 Forge 事件总线：伤害/掉落/睡眠/传送等事件未逐项移植；由入站 allowlist+tick 强制+mob target 清空
   覆盖实测范围。`onRespawn` 已挂接：`PlayerManager.method_1985` RETURN → `AuthManager.onRespawn`
   （锁定会话 anchor=重生点、保持锁定、HUD 延续）；客户端 respawn 保持/恢复 GUI。
5. `LogRedaction` 未移植（UniLogin 命令口令在 guard 内消费，日志实测不含测试口令/哈希；普通聊天例外）。
6. BossBar 恢复按服务端管理器全量枚举（非 viewer 精确过滤，与 1.13.2-Forge 相同）。
7. 真实客户端已由 Loom `runClient` AutoClient probe 实测（§6）；在线模式、TrueUUID、非 SQLite 后端、
   代理模式实测未做（单测/实现按 fail-closed）；控制台/RCON `unilogin reload` 已实测，其余管理子命令
   仅单测覆盖 `AuthManager` 级流程。
8. 本分支 `protocol.isolationMode` 默认 `lockdown` 属用户 2026-12-26 对 1.13.2 的版本例外（`UX_STANDARD.md`
   §5.2 明文允许“无 datapack 维度机制的旧版本如实标未实现，默认回退 lockdown”），不虚报 default void。
