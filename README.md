# UniLogin — Minecraft 1.15.2 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：未认证玩家被锁定（默认 `lockdown`），
提供加密的登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、限流/封禁、
IP 会话/代理 fail-closed、SQLite WAL 与多 JDBC 后端、审计脱敏、10 语种 i18n、管理命令、
公共只读 API，以及可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过
聊天命令 `/register`、`/login` 即可完成认证。

本仓库分支：`1.15.2-Forge`（独立 orphan，无共同历史）。Minecraft **1.15.2**，Forge **31.2.57**，
Java 8（class major 52），Universal Jar **`UniLogin-1.0.0-1.15.2-Forge.jar`**。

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
| 协议通道 | `unilogin:auth`（线缆 `[u8 type] \|\| appFrame`，`ULGN`/1） |
| Minecraft / 加载器 | 1.15.2 / Forge 31.2.57 |
| 工具链 | JDK 8、Gradle 4.9（wrapper 入库）、ForgeGradle 3.0.197、MCP snapshot `20200514-1.15.1`、Mixin 0.8.2 |
| 产物 | `build/libs/UniLogin-1.0.0-1.15.2-Forge.jar`（唯一 Universal Jar） |

详见 [CONTRACT.md](CONTRACT.md)、[docs/VERIFICATION.md](docs/VERIFICATION.md)。

## 构建

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk1.8.0_503'   # 本机实测 JDK 8
cd D:\Project\UniLogin-worktrees\1.15.2-Forge
.\gradlew.bat clean build
```

- `build/libs/` 只产生一个文件：`UniLogin-1.0.0-1.15.2-Forge.jar`（**21,288,697 B**；
  SHA-256 `2A71C8B0523CDEFFE7CB86038BFC78566DA87B3BF2147F33017EE2EF428C1086`，task-138 hotfix 最终 clean build）。
- 自动化测试：**73 tests / 19 test classes，0 failed / 0 error / 0 skipped**（协议向量、BCrypt KAT、
  i18n 10 语种 parity、配置/UX、提醒与 actionbar、迟到 locale、fail3、void fallback、事件可取消性审计、
  锚点扫描、客户端重连 reset、SQLite/H2 等）。
- 依赖来源：`maven.minecraftforge.net` + `mavenCentral()`；`gradle.properties` 预置本机代理
  `127.0.0.1:7897`（可直连环境删除这些行）。
- 打包：ForgeGradle 3 `jar` + `reobfJar`（**不引入 Shadow**）。`jar` 任务把 6 个第三方库**扁平合并且不重定位**
  （jBCrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、MySQL Connector/J 8.0.33、MariaDB 3.3.3、PostgreSQL 42.7.3；
  `transitive = false`，不打包 JNA/protobuf/caffeine/checkerframework/slf4j-api 等传递依赖）；
  sqlite-jdbc 必须保持 `org.sqlite` 包名（原生加载器硬编码）且不能带入旧版 slf4j-api（否则 SQLite 驱动
  走 SLF4J 2.x 分支报 `NoClassDefFoundError: org/slf4j/spi/SLF4JServiceProvider`；真实 1.15.2 服上已验证）。
  **不打包任何 Minecraft / Forge / Mixin 运行时类**（`jar tf` 实测 0 个）。

## 1.15.2 适配要点（与 1.16.5-Forge 的差异）

- **映射/工具链**：ForgeGradle 3.0.197 + Gradle 4.9 + JDK 8 + MCP snapshot `20200514-1.15.1`
  （1.16.5 为 FG5/Gradle 7.6.4/official）；源码使用 snapshot 名称（`ServerLoginNetHandler`、
  `ServerPlayNetHandler`、`DimensionType`、`StringTextComponent` 等）。
- **Mixin 0.8.2**：manifest `MixinConnector` + `MixinConfigs` + 构造器 `Mixins.addConfiguration`（仅 dedicated server）；
  `ServerLoginNetHandler.processLoginStart` HEAD（refmap → SRG `func_147316_a`）做防顶号；
  `ServerPlayNetHandler.processTabComplete` HEAD（refmap → SRG `func_195518_a`）做未认证 Tab 拦截。
  禁用 Mixin AP（`-proc:none`），手写 `unilogin.refmap.json` 为唯一映射源。
- **网络**：`unilogin:auth` SimpleChannel 仅用于**接收**（按 discriminator index 分派）；**发送全部走原生
  raw packet**（`SCustomPayloadPlayPacket` / `CCustomPayloadPacket`，`wire = [type u8] || appFrame`），
  规避 Forge 1.15.2 `IndexedMessageCodec` 按 class 查 index 导致同 class 注册全部编码为 0x13 的问题。
- **文本/UI**：`ITextComponent.appendSibling`、`Style` 可变且仅 `TextFormatting`（无 RGB `Color`）；
  title 渐变为多段 `TextFormatting` 调色板；`Screen.render(int,int,float)`（无 MatrixStack）、
  `TextFieldWidget.setTextFormatter((String,Integer)->String)`、`Button(..., String, IPressable)`、
  `renderTooltip(String,int,int)`；`Minecraft.currentScreen/displayGuiScreen`、`sendStatusMessage`、
  `ClientPlayNetHandler.sendPacket/getNetworkManager`、`NetworkManager.closeChannel`。
- **服务端 API**：`DimensionType.byName/getKey`、`ServerPlayerEntity.getServerWorld()/teleport()/setGameType()`、
  `interactionManager.getGameType()`、`getPlayerIP()`、`getUniqueID()`、`server.isServerInOnlineMode()`、
  `server.getPublic()/getServerOwner()`、`PlayerInventory.write/read`、`openContainer/container`、
  `OpList.getEntry(profile).getPermissionLevel()`、`STitlePacket.Type.ACTIONBAR`、`Vec3d`/`setMotion`。
- **命令**：1.15.2 没有 `RegisterCommandsEvent`，在 `FMLServerStartingEvent#getCommandDispatcher` 注册命令树；
  控制台/RCON 判定：1.15.2 RCON 的 `CommandSource` 名称为 **`Recon`**（sic），控制台为 `Server`，且要求
  无实体、主世界、位于出生点角落/原点；回复经 `CommandSource.sendFeedback`（RCON 实测 `unilogin help/reload` 可见）。
- **客户端本地封锁**：1.15.2 有 `InputEvent.ClickInputEvent`（攻击/使用/拾取）+ 客户端 PlayerInteract/Attack 事件；
  另有客户端本地**移动**封锁：未认证且已接受 Challenge 时把 `ClientPlayerEntity.movementInput` 替换为冻结实现
  （WASD/跳跃/潜行全部为 0；视角仍可转动），认证/断线后恢复。**真实 1.15.2 客户端未实机验证**（UNVERIFIED）。
- **事件安全（task-138 P0）**：Forge 31.2.57 的 `Event#setCanceled` 对非 `@Cancelable` 事件抛
  `UnsupportedOperationException`（javap 实查：`LivingSetAttackTargetEvent`、`PlayerInteractEvent` 基类/
  `RightClickEmpty`/`LeftClickEmpty`、`PlayerContainerEvent.*`、`PlayerSleepInBedEvent` 均不可取消）。
  - `onTarget` 不再调用 cancel：清 `MobEntity.attackTarget`、`revengeTarget`（≈lastHurtByMob）、
    `attackingPlayer`（≈lastHurtByPlayer，SRG `field_70717_bb`）、`lastAttackedEntity` 与寻路；**每 server tick
    清扫所有维度已加载 Mob 对锁定玩家的引用**（覆盖 `/logout` 重锁前已有 target）；认证后不再清扫，正常索敌/伤害恢复。
  - `PlayerInteractEvent` 只在可取消子类（`LeftClickBlock`/`RightClickBlock`/`RightClickItem`/`EntityInteract`/
    `EntityInteractSpecific`）上取消并 `setCancellationResult(FAIL)`+resync；空点击/基类直接忽略，无崩溃。
  - `PlayerContainerEvent.Open`（不可取消）：立即 `closeContainer()` + `resyncInventory` + 下一 server task 再关一次；
    `PlayerSleepInBedEvent`（不可取消）：仅 `setResult(OTHER_PROBLEM)`。
  - 客户端 `onLocalInteract` 只在 `isCancelable()` 为真时取消（并 catch `UnsupportedOperationException`）。
  完整审计矩阵见 `docs/VERIFICATION.md` §11。
- **锚点落地（task-138 P1）**：`safeLockAnchorY`（`core/protection/SafeLockAnchor` + ForgeBridge 扫描）在
  auth 后受击击退半空 `/logout` 时向下扫 full-solid 非液体方块 + 上方 2 格可通行，anchorY=groundY+1
  （站立不变、airborne 落地、无安全列回退原 Y）；清 motion/fallDistance。真服：2 轮 airborne `/logout`
  → 锚点均为地面 y=73（不是 y=77/77.5），之后 13.5s `onGround=false` 包不触发 vanilla floating kick，`/login`
  回原地。**真实客户端未实机验证**；raw 负对照（未锁定玩家半空 `onGround=false`）确认该服 floating 检查有效。
- **重连 reset（task-138 P1）**：`ClientPlayerNetworkEvent.LoggedIn/LoggedOut` 与 `ClientState.tick` 的
  `mc.player == null` 兜底均调用 `ClientState.reset()` 清 `helloSent/challenge/phase/auth/form/mode/error/
  notice/pending/title/welcome`；`onKick` 清 `helloSent/challenge/pending` 并关 GUI；新连接首 Challenge
  重发 ClientHello（`locale()` 每次现读，无缓存 locale）。见 `ClientStateReconnectTest`（3 tests）与
  `docs/VERIFICATION.md` §11。
- **线程/死锁审计**：`ForgeBridge.runOnMain` 在主线程内联执行、否则 `server.execute(task)` 非阻塞入队；
  `Network.handle` 投递到 `ctx.enqueueWork`；主源码无 `.sync()/.await()/.join()`（`AuditLog.close` 的
  `writer.join(3000)`、`shutdown` 的 `awaitTermination(3s)` 只在停服阶段）。无 `Thread.sleep`、无 snooper/
  PlayerList 替换。详见 `docs/VERIFICATION.md` §11.6。

## 统一 UX 标准（`docs/UX_STANDARD.md`，含 2026-12-25 actionbar 澄清）

- **默认配置**（fresh `config/unilogin/config.json` 实测）：`chatReminderIntervalSeconds=10`、
  `chatReminderDisplay="title"`、`isolationMode="lockdown"`、`authTimeoutSeconds=60`。非法值回退默认 + WARN；
  三项热重载（`/unilogin reload`）。
- **AuthMe GUI**：标题仅 `Register` / `Login`（本地化，无 UniLogin 大字/无 first-time 副标题）；每个密码框
  右侧 20×20 代码绘制眼睛按钮（独立显隐、tooltip）；Time left / Attempts left 位于输入框下、主按钮上；
  倒计时按服务端 `authDeadline`（Challenge 轮换不重置）；Attempts 仅 Login 表单、来自真实
  `remainingAttempts`（3→2→1，第 3 次被踢）；本地校验不扣次数；854×480 适配；Esc 不关。
- **提醒**（`display=title`，默认）：
  - 大标题：`[ Register ]` / `[ Login ]`，多色渐变 + 加粗，常驻（`TIMES(0,1000000,0)`）；
  - **subtitle 仅命令**：`/register <password> <confirm>` / `/login <password>`（10 语种，无秒数）；
  - **actionbar（最小标题 = 快捷栏上方 overlay）**：`Time left: Ns · Attempts left: N`（本地化标签灰、
    数字金色加粗），每秒刷新；Attempts 服务端真实 3→2→1；
  - 兼容 CHAT 路径与 **无 Mod/no-ClientHello 的 vanilla 路径**都发送；迟到 ClientSettings/语言变化时
    title+subtitle+actionbar 三者同时切换语言刷新（真服 raw `settings` zh_cn/en_us 实测）；
  - 认证成功、打开 GUI、切 chat、interval=0、断开、错 3 踢出时 `CLEAR` + 空 ACTIONBAR；`/logout` 重显 Login。
  - `display=chat`：每 10s 单行短 chat 提醒、无 title/actionbar；`interval=0`：仅初始 1 条 guide。
- **文案/交互**：未注册只 `/register` 短 guide；单条 `/logout`（CHAT 带 `[Window login]`）；GUI 绿字一行确认；
  10 语种 167 键 parity + 占位符一致。
- **未登录保护**：客户端本地封锁（交互 + 移动）+ 服务端取消交互/挖掘/放置/攻击/容器/拾取/聊天/非白名单命令，
  交互取消后回发真实方块（`SChangeBlockPacket` 目标 + 六邻）与容器槽位（`SSetSlotPacket`）resync；
  未认证 Tab 补全在封包入口丢弃（Mixin）；移动由 tick 锚点拉回 + 零速度等；防顶号在登录阶段
  `processLoginStart` HEAD 拒绝新连接（旧会话不受影响；真服 4/4）。
- **隔离模式**：**`lockdown` 默认**（原位置、可见地图、操作拦截）。`void` 为 **1.15.2 受限例外/未实现**：
  1.15.2 无 datapack 自定义维度（`data/<ns>/dimension/*.json` 是 1.16+；Forge 1.15.2 只有 Java
  `ModDimension`）。按"void 必须纯数据包、禁止 Java 注册维度/不得用原版维度或远坐标冒充"的要求，
  本分支不注册自定义维度、不打包 dimension JSON；显式 `isolationMode="void"` 时
  `RuntimeBridge.supportsVoidIsolation()=false` → **fail-closed 回退 lockdown + 单条 WARN**
  （不传送、不每 tick 重试、不产生 per-tick 日志）。详见 `docs/VERIFICATION.md` §5.6。

## 安装与使用

- **Dedicated Server**：把 `UniLogin-1.0.0-1.15.2-Forge.jar` 放入服务端 `mods/`，用 **Java 8** 启动
  Forge 1.15.2-31.2.57 服。首次启动生成 `config/unilogin/config.json`、`config/unilogin/unilogin.db`
  （SQLite WAL）与 `logs/unilogin-audit.log`。默认 `online-mode=false` 下所有玩家进入后锁定，按聊天指引
  `/register <password> <confirm>`、`/login <password>` 认证。`online-mode=true` 默认休眠（不启用认证）；
  可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`；进入后默认 GUI 登录/注册（AUTO → 服务端默认 GUI），
  可切 "Switch to chat commands" 或 `/login gui` 在 GUI 与聊天模式间切换；`config/unilogin/client.json`
  只保存 `uiMode` 与可选 `keybind`（默认 `NONE`）。不保存任何凭据。
- **纯原版客户端**：无需安装；服务端发送本地化 chat 指引与 title/subtitle/actionbar。
- **反向代理**：1.15.2 分支未实现 Bungee/Velocity 转发；`proxy.mode != NONE` 时 fail-closed：
  不信任 socket 地址，禁用 IP 封禁/IP 会话/单 IP 注册限制（不误伤代理地址）。
- **管理员**：OP4（`/unilogin help` 查看）；`/unilogin register|unregister|changepassword|forcelogin|unban|info|binduuid|migrate|reload|purge`。
  控制台/RCON 可用；异步管理命令的回复在 1.15.2 RCON 中不一定随响应包返回（同步的 help/reload 可）。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明与偏差
- [docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md)、[PROTOCOL.md](docs/contracts/PROTOCOL.md) +
  [protocol-vectors.json](docs/contracts/protocol-vectors.json)、[SCHEMA.md](docs/contracts/SCHEMA.md)、
  [API.md](docs/contracts/API.md)、[RUNTIME.md](docs/contracts/RUNTIME.md)、[I18N_KEYS.md](docs/contracts/I18N_KEYS.md) — 冻结契约副本（main@406c08b）
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — 统一体验标准（main 最新副本，含 actionbar 澄清）
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 本分支真实验证记录、命令、证据、未验证项/限制（含 task-138 hotfix §11）
- [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) — 内嵌第三方库与许可

## 安全边界

- 协议封套保护 GUI 提交的凭据不被被动窃听/重放/篡改；**不防御主动 MITM**（v1 不认证服务端公钥，需
  外层 TLS/可信网络）。聊天命令 `/login <password>` 是原版明文命令，依赖服务端日志脱敏与传输层；
  不宣称防窃听。推荐 GUI 路径。
- 密码只在服务端：`$unilogin$bcrypt-sha256$12$...`（BCrypt-SHA256，预哈希 Base64(SHA-256(UTF-8))，
  75 字符）；日志、审计、聊天、API、客户端均不含明文/哈希/盐/私钥/会话令牌。服务端日志脱敏（Log4j2 filter）
  已安装到 8 个 appender；真服日志/审计/数据库实测无测试密码与哈希。
- 存储故障 **Fail-Closed**：未认证玩家保持锁定/被拒；所有哈希/加解密/DB I/O 异步有界，不阻塞主 tick。
- **1.15.2 特有限制**：`isolationMode=void` 未实现（无 datapack 维度）；真实 1.15.2 客户端 GUI/渲染/
  ghost/本地移动封锁/重连客户端 reset 未实机验证（客户端 reset 有纯 Java 单测 + 源码审计）；TrueUUID、
  非 SQLite JDBC、online-mode、代理均未实测。以上均如实记录于 [docs/VERIFICATION.md](docs/VERIFICATION.md) §7，不宣称通过。

## 许可

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。


## task-207：reauth 状态机同源修复（2026-12-26）

- 同 1.20.1-Forge task-189/task-202 / 1.13.2-Forge task-159：`ClientState.onChallenge` 旧 `if (phase != AUTHENTICATED)`、`onModeState` 旧守卫、`onOpenGui` AUTHENTICATED 早退 → `/logout` 后 phase 仍 AUTHENTICATED、`interactionLocked()==false`、`/login gui` 不打开。
- 修复：`onChallenge` 非 INCOMPATIBLE 总是 → CHALLENGE_READY；`canOpenGui()` helper + onOpenGui try/catch；tick 防御分支 `AUTHENTICATED && challenge!=null → CHALLENGE_READY`；`onAuthResult` 的 `helloSent=false` 保持设计（reauth 时 onChallenge 重发 hello→helloSent=true）。新增 `ClientReauthStateTest` 3 tests；总 **69 tests / 18 classes**。
- clean build：jar `UniLogin-1.0.0-1.15.2-Forge.jar` **21,288,697 B**，SHA-256 `2A71C8B0523CDEFFE7CB86038BFC78566DA87B3BF2147F33017EE2EF428C1086`，major 52。
- raw（最终 clean jar）：raw full **23/23**、command main **26/26**、reminder **26/26**。1.15.2 无真实客户端 harness → 真客户端 **UNVERIFIED**。详见 VERIFICATION §12。


## task-233：1.15.2-Forge parser 补齐 chat proactive-OK（2026-12-26，当前最终）

- legacy-client task-223 真客户端 P1：1.15.2 chat `/register`/`/login`/`/l` 绿字、HUD 清、server 已认证（zombie hurt 17.0），但客户端 `phase=CHAT_MODE/auth=false/locked=true`、W dist=0；root cause `ProtocolCodec.parseAuthResult` L482-486 仍 `action != LOGIN && action != REGISTER` 拒绝主动 OK AuthResult（task-179 sweep 漏 1.15.2）；GUI path 正常。
- 修：同 1.14.4 task-175/181，OK + authMethod 1..4 在 `requestId==0 && action==0` 时放行（其它 action0+rid!=0+method1、OK method0 action0、OK remaining!=0xFF、非 OK method!=0、method>4 仍拒）；新增 `ChatAuthResultAcceptanceTest` 4 tests（proactive parse→onAuthResult→AUTHENTICATED/locked=false/challenge=null；method1..4；GUI request-based 不回归；非法形状仍拒）。
- clean build：**73 tests / 19 classes / 0 fail**；jar `UniLogin-1.0.0-1.15.2-Forge.jar` **21,288,697 B**，SHA-256 `2A71C8B0523CDEFFE7CB86038BFC78566DA87B3BF2147F33017EE2EF428C1086`，major 52。
- raw（final jar，fresh world/config）：full **23/23**、command main **26/26**、reminder **26/26** PASS。
- **真客户端复测（legacy-client task-234，新 jar ffd36e2 / 2A71C8B0…）— PASS**：`chatauth 27/27 PASS`（chat `/register`→AUTHENTICATED/auth=true/locked=false/ch=false/hello=false/attempts=255、W 40tick moved=7.939；`/logout`→CHAT_MODE/auth=false/locked=true/hello=true/attempts=3 + Login HUD；chat `/login`→AUTHENTICATED/W moved 7.679；`/l`→AUTHENTICATED/W moved 7.549；旧 jar `/login` 后 +12tick 仍 CHALLENGE_READY/W=1.65 消失；`/login gui`→submit→AUTHENTICATED、GUI logout 重开→submit PASS）；`recon 12/13`（唯一 FAIL=harness `recon_hello_locale_zh` LanguageManager 空；错密 2→1→DisconnectedScreen、同 JVM 重连→hello 重发→`/login gui`→submit PASS）。**注意：换 jar 真客户端复测须同时同步客户端源码**（仅换 server jar 时 fg1152 客户端 scratch 仍跑旧 ProtocolCodec → 旧 6 FAIL；同步 `ffd36e2` 的 `core/protocol/ProtocolCodec.java` 并 compile 后 27/27）。证据 `client-e2e-legacy-oldforge\logs\evidence-task234\`、`REPORT-old-forge-1144-1152-client.md` task-234 节、`client-e2e\REPORT.md §0.16b`；截图 `preview20b-1.15.2` 17 张。1.14.4 仍 PASS（chatauth 26/27，唯一 l_alias 地形；recon 12/13 同 locale harness）。
