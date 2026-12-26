# UniLogin — 1.16.5 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.16.5-Forge`（orphan 独立分支，无共同历史）。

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
| Minecraft / 加载器 | 1.16.5 / Forge 36.2.42（Java 8，class major 52） |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.16.5-Forge.jar` |

## 构建

工具链：**JDK 8**（`JAVA_HOME` 指向 JDK 8；本机为 `C:\Program Files\Java\jdk1.8.0_503`）、
Gradle 7.6.4 wrapper（入库）、ForgeGradle 5.1.77、Forge `1.16.5-36.2.42`、official 1.16.5 映射、
Shadow 7.1.2、Mixin 0.8.4（仅编译期，运行时由 Forge 自带）。首次构建会下载 MC/Forge 缓存，
耗时数分钟；之后增量构建约 10–40 秒。

```bash
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.16.5-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n……）
./gradlew runServer            # 开发环境服务端（可选；生产验收使用官方 Forge installer 安装的真实服务端）
```

`build/libs/` 中只存在 `UniLogin-1.0.0-1.16.5-Forge.jar` 一个产物（未 shade 的 dev jar 输出至
`build/devlibs/`）。构建把 sqlite-jdbc / H2 / MySQL / MariaDB / PostgreSQL / jbcrypt 依赖
shade 进该 Universal Jar（除 sqlite-jdbc 外均 relocate；sqlite native 包名不可重定位）。
不 shade Minecraft / Forge / Mixin 运行时。

当前构建（JDK 8；2026-12-25 clean build 后追加 2026-12-26 P0 事件审计修复）：`./gradlew build` 通过 **73** 个自动化测试（18 个测试类，含 2026-12-26 P0 不可取消事件审计 3 tests）；产物
`UniLogin-1.0.0-1.16.5-Forge.jar`（21,636,842 B，SHA-256 `6fc5afb6…`，Java 8 / major 52，3525 个条目，
未 shade MC/Forge）。在最终产物上真实 Forge 1.16.5-36.2.42 专用服务端通过：1.16.5 retrofit raw E2E
**13 phases / 136 步全 PASS**（actionbar/i18n 19、nohello 7、fail3 12、fail3nohello 12、defaultvoid 23、
lockdown 12、chat 6、zero 3、timeout 5、alias 6、dup 7、spectate 5、meta 19）、旧 raw full **23/23**、
旧 command **26/26**；另通过已注册重连 pre-void 0 泄漏探针 5/5、强杀后 stale-void 重连救援 3/3；
fresh 默认配置生成实测 `isolationMode=void` 并经 raw 验证默认进入 void。
**真实 1.16.5 客户端 GUI/渲染/持键位移等未实机验证**，如实记录在
[docs/VERIFICATION.md](docs/VERIFICATION.md) §8。

## 1.16.5 适配要点

- **网络**：`unilogin:auth` SimpleChannel；线上统一信封 `[discriminator u8 = messageType] || appFrame`
  （`appFrame = "ULGN" | u16(1) | u8 type | fields`）。Forge 1.16.5 的 `IndexedMessageCodec` 同样按消息
  **class** 查表（`types.get(msg.getClass())`），9 个类型共用 `WireMessage` 会全部写成 0x13，因此收发
  都走原生 raw `SCustomPayloadPlayPacket` / `CCustomPayloadPacket`，仅接收仍注册在 SimpleChannel 上
  （按 discriminator index 分派）。协议字节与 main 冻结向量完全一致（`ProtocolVectorsTest` 3/3）。
- **Java 8**：主代码与测试均编译为 major 52；为 JDK 8 替换了 `record`、`instanceof` 模式匹配、
  `Path.of`、`Files.readString`、`JsonParser.parseString`、`String.repeat`、`Optional.orElseThrow()` 等
  Java 11+ 用法（测试侧 helper：`testutil/J8.java`）。
- **日志**：Forge 1.16.5 服务端不带 SLF4J API，全部改用 Log4j2 API（`LogManager`/`Logger`）；Log4j2
  appender 过滤脱敏沿用并实测安装到 8 个 appender。
- **维度数据**：1.16.5 自定义维度使用 `data/unilogin/dimension/void.json`（`minecraft:overworld`
  dimension type + `minecraft:flat` generator + `minecraft:the_void` 生物群系 + 空 layers + 空 structures）。
  真实服务端启动/保存日志确认加载 `unilogin:void`。
- **Mixin 0.8.4**：dedicated server 只注册 server-only `unilogin.mixins.json`（manifest
  `MixinConnector` + `MixinConfigs`，连接器 `UniLoginMixinConnector`，refmap 为 1.16.5 SRG 名）；
  物理客户端注册独立 `unilogin.client.mixins.json`（JAVA_8，仅客户端 `InputMixin`，不进入通用/服务端配置）：
  - `ServerLoginPacketListenerImplMixin` → `ServerLoginNetHandler.handleHello` HEAD（登录阶段最早可用钩子，
    直接取 `CLoginStartPacket.getGameProfile()`，无需 `@Shadow`）执行防顶号/同名/大小写变体检查；
  - `ServerGamePacketListenerImplMixin` → `ServerPlayNetHandler.send(IPacket)` 与
    `send(IPacket, GenericFutureListener)` 两个重载 HEAD（出站 pre-void/locked 过滤与主动清除）、
    `handleCustomCommandSuggestions` HEAD（未认证 Tab 拒绝）、`handleMovePlayer(CPlayerPacket)` HEAD
    （void 位置包即时回锚、look-only 放行）、`<init>` RETURN（标记 pre-void join 窗口）；
  - `ConnectionMixin` → `NetworkManager.channelRead0` HEAD：locked/pre-void 玩家 C2S deny-by-default
    allowlist（禁止交互/背包/命令/补全等，仅保留必要移动 look/keepalive/teleport confirm/chat/payload/设置）；
  - 客户端 `InputMixin` → `MovementInputFromOptions.tick(boolean)` TAIL：清零 `MovementInput` 字段。
  refmap 关键 SRG：`func_147316_a` / `func_147359_a` / `func_211148_a` / `func_195518_a` /
  `func_147347_a` / `func_225607_a_`。
- **保护**：服务端 Forge 事件覆盖 `PlayerInteractEvent`（含左右键/实体/物品）、`BlockEvent.BreakEvent`/
  `EntityPlaceEvent`、`AttackEntityEvent`、`LivingAttack/Hurt/Damage`、`LivingEntityUseItemEvent`、
  `LivingSetAttackTargetEvent`、`ItemTossEvent`、`EntityItemPickupEvent`、`PlayerContainerEvent.Open`、
  `EntityMountEvent`、`EntityTravelToDimensionEvent`、`PlayerSleepInBedEvent`、`ServerChatEvent`、
  `CommandEvent`、`PlayerTickEvent` 等；取消交互后回发真实方块（`SChangeBlockPacket` 目标 + 六邻）与
  容器槽位（`SSetSlotPacket`），消除 ghost 预测。移动/掉落/食物/容器由 tick 守卫拉回锚点并关闭容器。
  `void` 下 tick 硬冻结（位置包即时拉回、零速度、look 保留、跨维 travel 拦截）；锁定玩家 spectate 被拒；
  `lockHideMetadata` 在重锁时主动清 Team/Scoreboard/BossBar/header/他人 PlayerList，认证成功后
  `restorePlayerList` + `restoreScoreboardAndBossBars` 重同步（实测 meta 19/19）。
  客户端本地封锁使用 `InputEvent.ClickInputEvent` + `PlayerInteractEvent` + `AttackEntityEvent` 与
  客户端 `InputMixin`（仅客户端配置）。
- **命令**：1.16.5 的聊天命令统一经 `CommandEvent`（`ParseResults<CommandSource>`）拦截，未认证玩家
  仅允许 `/login` `/register` 与 `/unilogin gui`、配置的 pre-auth 白名单；聊天（非命令）经
  `ServerChatEvent` 取消。控制台/RCON 管理员命令回复经 `Actor.replySink`/`CommandSource.sendSuccess`
  回传，RCON 实测可见 `unilogin help` / `unilogin reload` 输出（异步 DB 类命令的 RCON 回包受 1.16.5
  原版同步 RCON 限制，见 VERIFICATION §8）。
- **提醒**：默认 `display=title`：常驻彩色 `[ Register ]` / `[ Login ]` 大标题 + **仅命令**的 subtitle +
  每秒刷新一次的 **actionbar**（`STitlePacket(Type.ACTIONBAR)`，快捷栏上方 overlay message）：
  en `Time left: Ns · Attempts left: N` / zh `剩余时间：N 秒 · 剩余次数：N`（真实 attempts 3→2→1）。
  每秒只重发 actionbar（title/subtitle 不重发）；迟到/切换 locale 整套刷新 title+subtitle+actionbar；
  认证成功、打开 GUI、`/logout`（GUI 重开）、`interval=0`、断开时清 title + 空 actionbar。
  `chat` 模式每 10s 单行短提醒（带剩余秒）；`interval=0` 仅首条 guide；10 语种 **167 keys** parity。

## UX 标准（2026-12-25 最新增补，`docs/UX_STANDARD.md` 与 main HEAD 一致）

在不改变 Protocol 1 线上字节、Schema 1、API 1.0.0 的前提下，按 `main@83dac791…` 增补标准实现：

- **配置**：`protocol.chatReminderDisplay`（默认 `title`，可 `chat`）、`protocol.isolationMode`（默认
  **`void`**，显式 `lockdown` 可选用旧模式；非法值回退 `void` + WARN）、
  `protocol.chatReminderIntervalSeconds` 默认 10（0 仅首次 guide）；生成配置并支持 `/unilogin reload`
  热重载；`safeSpawn`/`inventoryBackup` 同时启用时 void 回退 lockdown + WARN。
- **GUI**：标题只显示表单名 Register / Login（无 UniLogin 大标题、无 first-time 副标题）；每个密码框
  右侧独立 20×20 代码绘制眼睛按钮（tooltip）；Time left 与 Attempts left 位于输入框下、主按钮上；
  倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满）；Attempts 仅 LOGIN 表单显示真实剩余
  次数；854×480（逻辑 427×240）自适应布局；Esc 不关闭、回车提交、Tab 切换密码框。
  （GUI 布局/渲染真实客户端未实机验证。）
- **聊天/提醒**：初始 guide 始终 1 条短消息（REGISTER 表单不提示 `/login`）；默认 `title` 模式为
  常驻彩色渐变大标题 + 命令提示 subtitle + 每秒刷新 actionbar 倒计时与真实剩余次数；
  `chat` 模式每 10s 单行短提醒；`0` 仅首次 guide。`/logout` 仅 1 条（CHAT 客户端带可点击
  `[Window login]`，无 hello 纯原版带 `/login` usage；GUI 模式直接重开 GUI 无聊天行）；
  重锁时先发新 Challenge 再启动 Login 提醒；认证成功一行绿色确认。
- **未登录保护**：默认 void（空维度 `unilogin:void` + SPECTATOR + 位置/输入完全冻结 + 服务端即时回锚，
  仅允许 look 环顾；不能离开 void/交互）；锁定期间不泄漏世界数据、他人 chat/join-leave、Tab 他人、
  Team/Scoreboard/BossBar/header；重锁主动清除、认证重同步；服务端 C2S deny-by-default allowlist +
  ghost 方块/背包回发；客户端本地输入/交互锁；防顶号/同名/大小写变体；未登录 Tab 补全 Mixin 丢弃。
- **隔离**：`void` 为默认且仅由数据包维度 `data/unilogin/dimension/void.json` 定义（不 Java 注册维度）；
  显式 `lockdown` 保留旧地保护（可见地图/Tab，不启用 void 隐藏），实测回归无退化；强杀服务端遗留
  void playerdata 的重连救援经 raw+RCON 实测回主世界出生点、不困 void。
- 真实 1.16.5 客户端 GUI/ghost/弹窗/眼睛按钮/持键位移/渲染未实机验证，详细未验项见
  `docs/VERIFICATION.md` §8。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.16.5-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md`）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有未认证玩家进入 `unilogin:void`
  （SPECTATOR、位置冻结、不能离开），按 title/subtitle/actionbar 与聊天指引 `/register <密码> <确认密码>`、
  `/login <密码>` 完成认证后回主世界原锚点。`online-mode=true` 默认自动休眠（不启用认证）；可用
  `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；可点击
  “Switch to chat commands” 或输入 `/login gui` 在 GUI 与聊天模式间切换。GUI 不保存任何凭据；
  `config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；宽限后服务端发送本地化聊天指引与可点击按钮，`title` 模式
  下发原生 title/subtitle/actionbar（overlay message）；/logout 等只发本地化单行与 disconnect。
- **反向代理**：`proxy.mode != NONE` 在 1.16.5 分支未实现，默认 Fail-Closed（禁用 IP 封禁/会话/单 IP
  注册限制，不信任 socket 地址）；详见 `RUNTIME.md` 与 `ForgeBridge`。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明与契约基线
- [docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md) — 项目级契约（版本、分支、产物）
- [docs/contracts/PROTOCOL.md](docs/contracts/PROTOCOL.md) + [protocol-vectors.json](docs/contracts/protocol-vectors.json) — 线缆协议与测试向量
- [docs/contracts/RUNTIME.md](docs/contracts/RUNTIME.md) — 配置默认值、命令/权限、保护、审计、i18n
- [docs/contracts/SCHEMA.md](docs/contracts/SCHEMA.md) — 数据库 DDL、事务与恢复语义
- [docs/contracts/API.md](docs/contracts/API.md) — 公共 Java API 与事件
- [docs/contracts/I18N_KEYS.md](docs/contracts/I18N_KEYS.md) — 10 语种键表与渲染规则
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — 试玩反馈后的统一体验标准（增补，不改变主契约）
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 本分支真实验证记录、命令、证据与未验证项

## 安全边界

- 协议信封保护 GUI 提交的凭据不被被动窃听/重放/篡改；**不防御主动 MITM**（v1 不认证服务端
  公钥，需要外层 TLS/可信网络）。
- 聊天命令路径（`/login <密码>`）是原版明文命令，依赖服务端日志脱敏与传输层（如有）保护；
  不得宣称其防窃听。推荐使用 GUI 路径（需安装客户端 Mod）。
- 服务器存储故障时 **Fail-Closed**：未认证玩家保持锁定或被拒绝，绝不放行。
- 本项目仅借鉴其他登录方案的公开行为与架构，不复制受限源码，详见 `docs/contracts/RUNTIME.md` §13。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。

## task-179 更新（2026-12-26）

- 修复 `ProtocolCodec.parseAuthResult` 对契约 §3.4 chat 命令主动 OK（action=0/requestId=0/authMethod 1..4）的过度校验：
  放行 proactive OK，GUI request-based 语义不变，其它非法形状仍拒；新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- 当前 clean build（task-240 后）：24 classes / **97 tests**；jar `UniLogin-1.0.0-1.16.5-Forge.jar` SHA-256 `1BC959A25278C2310D74A2F6B4724709FD10EB258D0A81C0428D442D8A7F1C51`（21,638,827 B）。
- raw：full 23/23 PASS；command main 26/26 PASS；registered-reconnect 5/5 PASS（`rt-reconnect-leak.js --port 25590`）。真 Forge 客户端未复测（UNVERIFIED；根因/修法与 1.13.2/1.20.6-Forge 真客户端实证同构）。
- 详见 `docs/VERIFICATION.md` 的 task-179 节。

> **task-197（2026-12-26）**：Forge MoveGuard B — ForgeLoginGuard.freezeVoidMovement 加 IsolationPolicy.movedBeyond(..., VOID_MOVE_EPSILON=1e-4) 门控（未变 PosRot / look-only 交 vanilla 不再 teleport；保留 server.execute defer）；新增 MoveGuardPolicy + MoveGuardPolicyTest 4 项（81 tests）；clean jar SHA-256 $(System.Collections.Hashtable.sha)。真 Forge 服 raw 关键回归通过；**真客户端本轮 UNVERIFIED**。详见 docs/VERIFICATION.md §11。

## task-206 更新（2026-12-26）
- reauth 状态机修复（task-204 ADDENDUM15）：`onChallenge` 在 AUTHENTICATED 收到新 Challenge（/logout、/unregister）一律进入 CHALLENGE_READY（INCOMPATIBLE 除外），`interactionLocked()` 恢复 true；`onOpenGui` 改用 `canOpenGui()`，reauth 后 `/login gui` 重新允许；`onModeState` 保留 AUTHENTICATED/INCOMPATIBLE 守卫（reauth 先经 onChallenge，故不再阻塞 CHAT_MODE/GUI_OPEN）；helloSent/pendingId 语义保留。新增 `ReauthStateMachineTest`（7 tests）。
- clean build（task-240 后）：24 classes / **97 tests**；jar SHA-256 `1BC959A25278C2310D74A2F6B4724709FD10EB258D0A81C0428D442D8A7F1C51`；raw：full **23/23 PASS**；command main **26/26 PASS**。真客户端残余 title 残留已修（CLEAR→RESET；TitleClearPacketTest 2）；reauth W=0.00 经截图查明为森林地形阻挡；meta/metapre + title 修复待 client-e2e 新 jar 复测（详见 docs/VERIFICATION.md 最新 task-240 节）。

> **task-230（2026-12-26）**：① ForgeBridge.restoreScoreboardAndBossBars 开头加 metadata-only pre-clear（team/obj/scores/display/bossbar；不动 player list/Tab/server/bypass）→ 幂等 create，修 join-time 预置 meta 的 RISK-B；② ClientEvents.onLoggedIn/onLoggingIn 改 ClientResetPolicy.shouldResetOnJoin(...) 门控（不再清掉 Challenge→hello→ModeState/OpenGui 后的状态），ClientState.tick/onClientTick stale reset 仅 getConnection()==null；ClientLoginResetOrderTest +4、MetadataRestoreOrderTest +3 → 95 tests；clean jar SHA-256 $(System.Collections.Hashtable.sha)。raw 关键回归通过；真客户端由 client-e2e 用新 jar 复测中（本分支 UNVERIFIED-pending）。详见 docs/VERIFICATION.md §12。

> **task-240（2026-12-26）**：① 1.16.5 title 残留修：clearReminderTitle 改发 STitlePacket.Type.RESET（1.16.5 vanilla 把 CLEAR 解码成 fade/stay=0 → 走 default setTitles(null,null,0,0,0) 不清 GuiIngame.title 字段；RESET 走 setTitles(null,null,-1,-1,-1) 真正 null）+ 空 ACTIONBAR；TitleClearPacketTest +2 → 97 tests；jar SHA 1BC959A2…（21,638,827 B）。② reauth W=0.00 经截图确认是森林树叶/树干地形阻挡（首次 W 走进树冠），非产品回归；建议 client-e2e 用 flat 世界/开阔地复测。③ raw：full 23/23 + command main 26/26 重跑 PASS。真客户端 title+meta/metapre 待 client-e2e 新 jar 复测。

> **task-248/252 终复测（2026-12-26）**：1.16.5-Forge `ca70261` / `1BC959A2…`（97 tests）flat 真客户端 **main 67/67 + metapre 20/20 + meta 20/20 = 107/107 PASS**；9 项冻结 finalDev=0.00、title 清除 6 项、reauth W 6.00、meta/metapre 全 PASS。与 1.17.1 合计 214/214；task-224/task-248 complete。详见 docs/VERIFICATION.md §14。

> **follow-up C 分析（2026-12-26，无代码改动）**：zh `/logout` title `[ 注册 ]` FAIL = zh 场景未注册/未登录就发 `/logout`，服务器回 `未登录时不允许使用该命令。`（client console + audit 无 zh LOGOUT 佐证）→ 状态未变、title 与 REGISTER 表单一致，非 i18n 产品 bug（已登录后中文 `/logout` 代码路径会给 `[ 登录 ]`，待 register→logout 复测）；relock 1.16.5 dev=0.09=锁生效前 1 tick W 位移瞬态（阈值边缘，非产品）；1.17.1 W=0 为 logout 锚点地形阻挡（level.dat SpawnY=69 vs flat SpawnY=4，待 `/tp` 开阔地复测）。详见 docs/VERIFICATION.md §15。