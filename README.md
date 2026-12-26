# UniLogin — Minecraft 1.13.2 Fabric（Legacy Fabric）

UniLogin 是面向 Minecraft 服务端的权威登录保护 Mod：未认证玩家被锁定在原位（`lockdown`），提供
RFC 风格加密登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、`$unilogin$bcrypt-sha256$` 密码存储、
账号/IP 维度临时封禁、IP 会话、SQLite WAL 持久化与多 JDBC 后端。本分支（task-132 服务端/raw；task-142 补齐客户端层）是
**Legacy Fabric 的唯一保留目标**：Minecraft **1.13.2**（protocol **393**）/ Fabric Loader **0.18.3** /
Mixin；由 1.13.2-Forge 重建的核心与本分支新写的 Fabric 平台层组成。

- 分支：`1.13.2-Fabric`（**独立 orphan**，与 main 及其他分支无共同历史；未 merge/rebase/cherry-pick）。
- 交付物：唯一 Universal Jar **`build/libs/UniLogin-1.0.0-1.13.2-Fabric.jar`**。
- 最终实测证据、未验证项与限制见 [docs/VERIFICATION.md](docs/VERIFICATION.md)；契约声明见
  [CONTRACT.md](CONTRACT.md)。

## 1.13.2 隔离口径（用户 2026-12-26 范围裁决，如实披露）

- `unilogin:void` 空维度**只能由数据包（datapack）维度 JSON 定义**，不得由服务端 Java 注册维度，
  也不得用原版维度（末地/下界/主世界远坐标）等效/冒充。
- **Minecraft 1.13.2 没有 datapack 维度机制**（`data/<ns>/dimension` 自 1.16.2 才有；yarn 1.13.2 的
  `DimensionType` 仍是固定三值）。因此本分支 **不实现 `void`**：不注册 Java 维度、不使用任何原版
  维度替代。
- `protocol.isolationMode` 默认且仅支持 **`lockdown`**（原位、可见地图、C2S 白名单拦截、tick 锚点拉回、
  ghost 方块/背包 resync）。显式配置 `void` 时启动/重载只输出 **一条 WARN** 并 fail-safe 回退
  `lockdown`（不重试、不切 spectator、不传送）。
- `lockdown` 已由真实 1.13.2 Fabric 专服 raw 393 E2E 回归（见 VERIFICATION）。

## 工具链（实查并验证）

| 项 | 值 |
| --- | --- |
| Minecraft | **1.13.2**（protocol 393，Java 8 / class major 52） |
| 加载器 | **fabric-loader 0.18.3**（Legacy Fabric；Mixin 0.8.7 随 Loader 提供） |
| Yarn 映射 | **legacy yarn `1.13.2+build.604`**（`net.legacyfabric:yarn`） |
| Loom | **fabric-loom 1.16.2** + **legacy-looming 1.16.1**（legacy intermediary gen 1，`intermediary-1.13.2-v2.jar`） |
| Gradle / JDK | wrapper **Gradle 9.5.0**（入库）；JDK 21 运行构建（`options.release=8`）；运行期 JDK 8 |
| **Fabric API** | **无**（Legacy Fabric API 只发布到 1.12.2，没有 1.13.2 构建；本分支不依赖 `legacy-fabric-api`） |
| 事件/网络/命令 | Fabric Loader 自带 **Mixin**（`unilogin.mixins.json`）+ 原版 1.13.2 包/命令（Brigadier） |
| 通道 | `unilogin:auth`（原版 `CustomPayload` C2S/S2C，payload = `[u8 type] \|\| appFrame`） |

构建（Windows，代理已在 `gradle.properties` 配置）：

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat clean build --console=plain
# 产物：build/libs/UniLogin-1.0.0-1.13.2-Fabric.jar
```

## 运行要求

1. 真实 1.13.2 专服：vanilla `minecraft_server.1.13.2.jar` + Fabric Loader 0.18.3（`fabric-server-launch.jar`
   即 loader 的 `FabricServerLauncher`）+ ASM 9.9 + sponge-mixin 0.16.5 + legacy intermediary
   `intermediary-1.13.2-v2.jar`；`mods/` **只放 `UniLogin-1.0.0-1.13.2-Fabric.jar`**（不装 Fabric API /
   legacy-fabric-api；详见 VERIFICATION §3/§4 的可复现启动命令）。
2. 客户端（可选）：同一 jar + Legacy Fabric Loader（`client` entrypoint + `unilogin.client.mixins.json`）
   提供完整客户端层：`GuiUniLogin` 登录/注册界面（眼睛显隐、Time left/Attempts left、错误提示、ESC 模态、
   切 CHAT）、Challenge/ClientHello/hello locale/`/login gui`、**本地移动输入锁**（WASD/跳跃/潜行/冲刺/飞行
   清零+速度，键盘采样之后清零，look 保留）、交互/攻击预测锁、未认证 GUI 防弹窗/暂停菜单恢复、kick/断开
   后同 JVM 重连 `ClientState.reset()`（helloSent 等全清 → 首 Challenge 重发 ClientHello）、`onRespawn`。
   真客户端 Loom `runClient` AutoClient probe 已实测（VERIFICATION §6）。无 Mod/raw/原版路径（title/
   actionbar/chat 命令）同样完整实测。
3. 首次启动生成 `config/unilogin/config.json`、`config/unilogin/unilogin.db`、`logs/unilogin-audit.log`。
   fresh 默认：`isolationMode="lockdown"`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`。

## 交付范围与如实说明

已实现并实测（详见 VERIFICATION：**task-158 后 150 项 raw 393 E2E + anchor 15 + zombie 11 + protect×3 + 真客户端 Loom `runClient` AutoClient probe**）：

- **task-158 P1 修复（sec-auditor 二轮）**：① 所有 anchor 捕获点（初始 join / onRespawn / pendingRestore /
  void→lockdown / `/logout`）统一走 `bridge.safeAnchorY`（standing 不变，悬空/非实心落地到安全脚位，无安全
  列回退原 Y）；guard 放行 `ClientStatusC2SPacket PERFORM_RESPAWN`，`/kill` 后可正常重生并触发 onRespawn；
  ② 锁定玩家**免疫一切非 OUT_OF_WORLD 伤害**（`ServerPlayerEntityMixin.damage` + `ProtectionPolicy`；
  OUT_OF_WORLD 放行以保留 `/kill`→重生）；`MobEntity.setTarget` 阻止 mob 选锁定玩家为目标（日志
  `blocked mob target`）+ tick sweep；认证后正常受伤、`/logout` 后再次 0 伤（raw `zombie158` 11/11：
  30s zombie×2+skeleton health 20；认证后 17.5；logout 后 12s 0 伤）；③ 首次 T 现在**同时**切 CHAT 并打开
  聊天屏（不再需第二次 T），GUI 防弹窗不变；④ `zh_cn` actionbar 改为标准文案
  `剩余时间：N 秒 · 剩余次数：N`（`&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`）。
  实测：`anchor158` 15/15（初始悬空 202→锚点 201、切模式、重生 202→201、空中 logout，各 13.5s 无 floating
  kick）、`protect158` 3×13/13、raw 150/150 回归。
- **task-173/task-190 真客户端复测 + 3 个真客户端缺陷修复**：① CHAT 命令认证（`/register`、`/login`、`/l`）成功后
  客户端仍本地锁定 → 按主契约 `PROTOCOL §6.8` 服务端保持主动 OK `action=0/rid=0`；修复 Fabric
  `ProtocolCodec.parseAuthResult` 放行 `rid==0 && action==0` 的主动 OK，`ClientState.onAuthResult` proactive
  仍只认 `action==0`（0cd9d0a 曾误改服务端为 action=1/2 被 sec-auditor 判 FAIL，task-190 已撤回并改 parser）；
  ② `/logout` 重锁后
  客户端 phase 保持 AUTHENTICATED → `onChallenge` 在 AUTHENTICATED 下收到新 Challenge 归位 CHALLENGE_READY；
  ③ floating kick 第二触发点：vanilla `ServerPlayNetworkHandler.tick` 的 floating 计数在锁定玩家移动包
  停止后卡 true → 80 ticks 踢；锁定玩家每 tick 清零 `field_13878/field_8932`。真 1.13.2 Legacy Fabric
  客户端 audit158 **30/30 PASS**：en CHAT 三件套、CHAT 60tick 位移 0.0000、zombie×2+skeleton 30s health 20、
  auth 后 16.0/17.5 伤害、logout 13.5s 0 伤、`/kill`→respawn (health20, raw 202→anchor 201, 13.5s 无 kick)、
  高空 tp→logout ×2 各 13.5s 无 kick、ChatScreen 首次 T 同按键打开+切 CHAT、GUI 防弹窗、zh 迟到 locale
  `剩余时间：44 秒 · 剩余次数：3`、`/login gui`、logout GUI 重开、同 JVM 重连 hello+chat login。73 tests（task-190 返工后）；4 张游戏内截图见 `scratch\impl-1213-fabric\preview15d-1.13.2-Fabric-e06b0cf5`。
- **task-237 meta pre-clear 兜底（task-222 RISK-B）**：1.13.2 vanilla JOIN 的 `sendScoreboard` 在 `method_12827` 内、
  早于我们 TAIL 的 guard/隐藏 → 普通路径靠 join `onRelockInfoHide` 清空后再 create（实测无 duplicate）；
  为“hide 未跑就 resync”的条件路径加 `FabricBridge.clearClientMetadata` metadata-only pre-clear（team remove、
  score/objective remove、display null、bossbar remove；在 onAuthInfoResync 最前），并按 per-connection
  `clientMetadataCleared` 门控（hide 后为已清→跳过；否则 pre-clear）。**无门控版真客户端出现 12× removeTeam NPE**
  （vanilla onTeam 对不存在 team 也 remove → NPE），门控后 metapre 真客户端 audit158 **30/30 PASS、0 NPE、0 already-exists**。
  `MetadataRestoreOrderTest` 4 tests → **20 类 / 77 tests**；jar `ff6a055d…`。
- **客户端层（task-142）**：`client/`（ClientConfig、ClientState、ClientRuntime、GuiUniLogin、UniLoginFabricClient、
  AutoClientProbe）与 4 个 client Mixin（MinecraftClient / KeyboardInput / ClientPlayerEntity /
  ClientPlayNetworkHandler）；**无 Fabric API**。`GuiUniLogin` 对照 1.13.2-Forge：标题仅表单名、每密码框独立
  20×20 代码绘制眼睛、Time left/Attempts left（真实 deadline/attempts）、本地化错误、TAB/Enter/ESC、Submit/
  Disconnect/Switch-to-CHAT 自绘按钮、`/login gui` 打开、关闭/重开。本地移动锁在 `KeyboardInput.tick()`
  **TAIL**（键盘采样后）清零 `movementForward/movementSideways/pressing*/jumping/sneaking` + velocity/sprint/
  flying，`tickMovement` HEAD 与 client tick 再兜底；真客户端锁定下强制按下 W+Space+Shift+Ctrl 60 tick →
  `maxHorizontalDev=0.0000 maxRise=0.0000`，认证后同操作 40 tick → 位移 8.075（正对照）。交互/攻击预测：
  `doAttack`/`doUse`/`handleBlockBreaking`/`doPick` HEAD 取消。GUI 模式未认证时 `setScreen` 仅放行
  `GuiUniLogin`/`DisconnectedScreen`/显式 CHAT 切换（ChatScreen → ModeSwitch CHAT），阻止暂停菜单/背包/其他
  弹窗并可恢复 GUI。`onRespawn`：服务端 `PlayerManager.method_1985` RETURN → `AuthManager.onRespawn`
  （重设 anchor 到重生点、保持锁定/HUD），客户端 respawn 后保持/恢复 GUI。

- 协议/加密/账号/存储/审计/API：`UniLogin` 核心（BCrypt-SHA256、RSA-OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM、
  nonce/replay/限流/封禁/IP 会话/代理 fail-closed、SQLite WAL/只读池/队列/多 JDBC、审计脱敏、10 语种、
  API/事件/SPI、TrueUUID 反射软集成）。
- 提醒 UX：title 常驻彩色渐变 `[ Register ]`/`[ Login ]`；subtitle **仅命令**（10 语种去秒数）；
  **actionbar** `Time left: Ns · Attempts left: K`（每秒刷新、真实 3→2→1、Register/Login 都显示）；
  auth/GUI/切 chat/interval=0/踢出 → `CLEAR` + 空 `ACTIONBAR`；`/logout` 重显；无 Mod 无 ClientHello 也收到；
  迟到 `ClientSettings` 语言变化 → **title+subtitle+actionbar 三件套**立即按新语言重发；`display=chat`
  10s 单行；`interval=0` 仅 guide；10 语种 **167 keys** parity。
- 安全：锁定玩家 C2S 默认拒绝 allowlist（movement/keepalive/teleport-confirm/settings/auth payload/chat
  路由）；dig/use 丢弃并回发目标+六邻方块 `BlockUpdate`（含负坐标）；spectate/clickwindow/creative/
  abilities/容器/交互/载具/命令补全等全部丢弃；tick 每 tick 拉回 anchor（无节流、保留视角）+ 零速度/
  fall/onGround；交互/攻击锁；24 格内敌对 mob 的 target/attacker 清空（含 `/logout` 后再次清除，认证后恢复）；
  锁定期间元数据隐藏（PlayerList 仅自己、Team/Objective/Score/Display 全部清除、BossBar、他人聊天、
  join/leave/death 消息、Tab header/footer）→ 认证后从真实服务端状态恢复 PlayerList+Team+Scoreboard+
  Display+BossBar+Tab header → `/logout` 主动清除（PlayerRemove(others)/Team/Objective/Score/Display/
  BossBar/空 header）→ 再 `/login` 恢复；**dup 同名/大小写变体在登录阶段（`canPlayerLogin`）拒绝且旧会话
  保留**；别名 `/l /reg /cp /ul` 启动注册；chat `/login` 三错 → `KICK(25)`+断开；重锁锚点向下扫描落地
  （受击浮空 `/logout` 不 floating 踢线，实测 2 轮 13.5s）；认证后可正常移动/挖放（负坐标持久）、被攻击。
- 命令：`/register /login /logout /changepassword /unregister`（及别名）+ `/unilogin help|info|register|
  unregister|changepassword|forceLogin|unban|bindUuid|migrate|reload|purge|gui`；RCON/控制台管理员命令
  实测可用（`unilogin reload`）。

**未移植 / 未验证（UNVERIFIED，不虚报）**：

- **真客户端已验证范围**：Loom `runClient`（1.13.2 Legacy Fabric + legacy yarn）真实客户端 + AutoClient probe
  验证 client entrypoint/mixin 加载、自动连服、Challenge→ClientHello（含 locale/version）、ModeState/GUI
  打开（`GuiUniLogin`）、显式 CHAT 切换、本地移动锁（强制按键 60 tick 0 位移）、GUI 重开、注册/登录、
  认证后移动正对照（8.075 格）、断开 reset（`helloSent=false`）、同 JVM 重连（新 Challenge → 重发 Hello →
  GUI 重开 form=LOGIN → 二次登录成功）。**未自动验证**：真实点按/鼠标点击 GUI 控件（眼睛、按钮、输入框）
  与 ESC/TAB 按键路径（CUA 对 Java 窗口审批不可用；静态/单测+AutoClient 覆盖布局/状态机）；交互/攻击预测锁
  的真实瞄准命中（Mixin 已取消 doAttack/doUse/handleBlockBreaking/doPick，服务端 raw protect 13/13 验证
  拦截+resync）；客户端 GUI 截图（无 CUA 窗口截图权限）；可选 `key.unilogin.toggle` 键位未移植（Fabric 无
  API；GUI 经 `/login gui`/服务器 OpenGui 打开）。
- **`onRespawn` 已挂接服务端**（`PlayerManager.method_1985` RETURN → `AuthManager.onRespawn`：锁定会话
  anchor=重生点、保持锁定、HUD 延续；认证会话忽略），客户端 respawn 重新显示 GUI；raw E2E 的 `/kill`
  死亡消息隐藏路径通过，但「锁定玩家被 kill 后重生→仍锁→拉回新 anchor→HUD」**未单独 raw 断言**，
  仅实现+编译/客户端 probe 的同一 tick/状态机覆盖。
- `protection.inventoryBackup` 未实现（1.13.2 playerdata 背包 NBT 读取未移植）：开启会被核心拒绝
  （WARN+invalidKeys+回退 false）；`pending_restore`/`safeSpawn`/`blindness` 同 1.13.2-Forge 为未接入拒绝。
- Forge 事件兜底（伤害/掉落/睡眠/传送/骑乘等）无 Forge 事件总线，未逐事件移植；由入站 allowlist +
  tick 强制 + mob target 清空 + 客户端预测取消覆盖本次 E2E 范围。
- 日志脱敏过滤器（Forge `LogRedaction`）仍未移植：UniLogin 命令在进入原版命令分发/日志前即被本 Mod
  拦截（实测日志无测试口令/哈希）；AutoClient probe 的口令经环境变量传入、不进入 JVM 日志；但普通聊天里
  若玩家自行输入口令，仍会按原版聊天记录（同 vanilla）。
- BossBar 恢复/清除通过**服务端管理器（`class_4403`）枚举全部自定义 boss bar** 实现（E2E 通过），
  不是按 viewer 精确过滤；与 1.13.2-Forge 语义一致。
- TrueUUID 仅反射软集成（未与真实 TrueUUID 1.13.2 联测）；代理模式非 NONE 时 IP 功能 fail-closed
  （单测 `FabricBridgeProxyTest`）；非 SQLite JDBC 后端未连真实实例；在线模式/安全聊天（1.13.2 无）未实测。

## 版本四元组与契约

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 作者 | Codfish789 <codfish@codfish.top> |
| 许可 | MITNC-1.0（SPDX `LicenseRef-MITNC-1.0`），Jar 内 `META-INF/LICENSE-UniLogin` |

未修改 `docs/contracts/` 冻结契约（main `406c08b` 文件级副本）；UX 增补规范 `docs/UX_STANDARD.md` 为
main 最新副本（含 2026-12-26 datapack-only `void` 口径与 1.12.2/1.13.2 旧版本例外）。详细契约声明、
偏离与限制见 [CONTRACT.md](CONTRACT.md)，实测见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。
