# UniLogin 分支契约声明 — 1.15.2-Forge

- 分支：`1.15.2-Forge`（独立 orphan 分支，无共同历史；与其他分支禁止 merge/rebase）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）
- 体验增补：`docs/UX_STANDARD.md`（main `cfb350b`，含 2026-12-25 "最小标题 = actionbar" 澄清；本分支原样副本）
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：`unilogin`
- groupId：`io.github.codfish789`
- 基础包：`io.github.codfish789.unilogin`
- API 包：`io.github.codfish789.unilogin.api`
- 协议通道：`unilogin:auth`
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 字节码目标：Java 8（class major 52）
- Minecraft / 加载器：`1.15.2` / Forge `31.2.57`（ForgeGradle `3.0.197`、Gradle `4.9` wrapper、JDK 8、MCP snapshot `20200514-1.15.1`、Mixin `0.8.2`）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.15.2-Forge.jar`（唯一 Universal Jar）
- 许可：MITNC-1.0（`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文；Jar 内 `META-INF/LICENSE`
- 作者/提交者：`Codfish789 <codfish@codfish.top>`
- 验证入口：`docs/VERIFICATION.md`（实际命令、结果、证据路径、未验证项与限制）

## 本分支对契约的偏差 / 例外（均未改动 Protocol 1 线缆字节、Schema 1 DDL 与 API 1.0.0 签名）

1. **Platform 适配**：Forge 1.15.2 / MCP snapshot `20200514-1.15.1` 的 API 名称与 1.16.5/1.20.1 不同，
   只在 `forge/`、`client/` 与入口类做适配（见 `docs/VERIFICATION.md` §8）；核心 `core/`、API、协议编解码、
   SQLite/DDL、i18n 与 1.16.5 同源代码。
2. **`isolationMode=void` 未实现（受限例外）**：Minecraft 1.15.2 不支持数据包自定义维度
   （`data/<ns>/dimension/*.json` 是 1.16+ 格式；Forge 1.15.2 只有 Java `ModDimension` 注册路径）。
   按"void 必须纯数据包、禁止 Java 注册服务端维度/原版维度冒充"的要求，本分支**不注册任何自定义维度、
   不打包 dimension JSON**。默认 `protocol.isolationMode="lockdown"`（与 UX_STANDARD 一致的默认）；
   显式设为 `void` 时 fail-closed 回退 `lockdown` 并输出单条 WARN（不传送、不每 tick 重试）。
   隐藏/占用原版维度或远坐标等效方案均未使用。真服证据见 `docs/VERIFICATION.md` §5.6。
3. **Experience（UX_STANDARD）实现**：
   - 默认 10s `chatReminderIntervalSeconds`、`chatReminderDisplay=title|chat`、`isolationMode=lockdown|void`（非法值回退默认 + WARN）；
   - 常驻 title `[ Register ]` / `[ Login ]`：`STitlePacket` `TIMES(0, 1_000_000, 0)` + TITLE + SUBTITLE；
     1.15.2 文本仅支持 `TextFormatting`（无 RGB `Color`），故渐变使用确定性的多段 `TextFormatting`
     调色板（DARK_AQUA→AQUA→BLUE→LIGHT_PURPLE，逐字符）实现"彩色渐变、加粗、非纯白"；
   - subtitle 仅静态命令提示（`/register <password> <confirm>` / `/login <password>`），10 语种去秒数；
   - actionbar（"最小标题"/快捷栏上方 overlay）显示本地化 `Time left: Ns · Attempts left: N`，
     由 `STitlePacket.Type.ACTIONBAR` 发送，每秒刷新；Attempts 来自服务端真实 `remainingAttempts`（3→2→1）；
   - 无 Mod/no-ClientHello 的 vanilla 路径同样在宽限后收到 title+subtitle+actionbar；
   - 迟到 ClientSettings/语言变化时 title+subtitle+actionbar **三者**同时以新语言刷新；
   - 认证成功 / 打开 GUI / 切 chat / interval=0 / 断开 / 第 3 次错密踢出时 `CLEAR` + 空 actionbar；
   - 客户端本地交互封锁（`InputEvent.ClickInputEvent`/PlayerInteract/Attack）+ 客户端本地移动封锁
     （1.15.2 `ClientPlayerEntity.movementInput` 冻结输入）+ 服务端 cancel/BlockUpdate resync；
   - 未注册只 `/register` guide、单条 logout、GUI 绿字确认；10 语种 167 键 parity。
4. **聊天命令第 3 次错密修复**：`handleLoginFailure` 后 `ERR_INVALID_PASSWORD && remainingAttempts==0`
   先在 chat 路径处理（KICK 25 `ERR_TOO_MANY_ATTEMPTS` + 本地化 disconnect），不再落入通用 terminal 分支；
   回归测试 `CommandFlowTest.thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`，真服 fail3 8/8。

`docs/contracts/` 副本保持冻结基线原样（未改）。`docs/UX_STANDARD.md` 为 main 最新副本。完整证据与未验证项见
`docs/VERIFICATION.md`。

## task-138 P0/P1 hotfix（2026-12-26）— 不改变契约四元组/线缆/Schema/API/默认值

- **事件安全（P0）**：Forge 31.2.57 的 `LivingSetAttackTargetEvent`、`PlayerInteractEvent` 基类/
  `RightClickEmpty`/`LeftClickEmpty`、`PlayerContainerEvent.Open`、`PlayerSleepInBedEvent` 均非
  `@Cancelable`。`onTarget` 改为清 `MobEntity.attackTarget`/`revengeTarget`/`attackingPlayer`/
  `lastAttackedEntity`+寻路，并在 `onServerTick` 每 tick 清扫所有维度 Mob 指向锁定玩家的引用
  （认证后不处理、正常索敌/伤害恢复）；`PlayerInteractEvent` 仅取消可取消子类并 resync；
  容器 Open 用 `closeContainer()+resyncInventory`（立即+下一 tick 兜底）；睡眠仅
  `setResult(OTHER_PROBLEM)`；客户端 `onLocalInteract` 仅 `isCancelable()` 时取消（catch UOE）。
  审计矩阵见 `docs/VERIFICATION.md` §11.1。
- **锚点落地（P1）**：`RuntimeBridge.safeLockAnchorY` + `ForgeBridge` 扫描 + `SafeLockAnchor` 纯策略；
  `AuthManager` 4 处锚点捕获（onRespawn、初次 join、logout relock、leaveVoid）改用地面安全 Y
  （groundY+1；站立不变、airborne 落地、无安全列回退原 Y），消除受击击退半空 `/logout` 后
  vanilla "floating too long" 踢线风险。真服 2 轮 13.5s 验证见 §11.3。
- **重连 reset（P1）**：`ClientPlayerNetworkEvent.LoggedIn/LoggedOut` 与 `ClientState.tick` 空玩家兜底
  均 `ClientState.reset()`；`onKick` 清 `helloSent/challenge/pending`；新连接首 Challenge 以现读 locale
  重发 ClientHello（`ClientStateReconnectTest` 3 tests + 真服 raw 重连 hello/`/login gui` 证据）。
- **线程审计**：主 tick/Netty 路径无 `.sync/.await/.join/Thread.sleep`；`runOnMain` 用
  `server.execute` 非阻塞或主线程内联；`Network.handle` 走 `ctx.enqueueWork`；仅停服路径有界等待。
  无 snooper/PlayerList 替换。详见 §11.6。
- 交付：66 tests / 17 classes；`UniLogin-1.0.0-1.15.2-Forge.jar` 21,288,590 B / SHA-256
  `0b81811d9328bb2fba3b6ef2927d702db65c446f32216a8a0e5f82084d3bc2f3`；真服 hotfix probe 37/37 与
  全部既有 raw 回归（23/23、26/26、8/8、4/4、26/26、8/8）通过；真实 1.15.2 客户端仍 UNVERIFIED（§11.9）。

## task-233 更新（2026-12-26，当前最终）

- 1.15.2-Forge `ProtocolCodec.parseAuthResult` 补齐 PROTOCOL §3.4/6 chat proactive-OK 放行：`requestId==0 && action==0 && code=OK && authMethod 1..4` 接受（chat `/register`/`/login`/`/l` 成功通知）；request-based GUI AuthResult 与其它非法形状语义不变；协议字节/枚举/Schema/API 未改。新增 `ChatAuthResultAcceptanceTest` 4 tests；clean build **73 tests / 19 classes**，jar 21,288,697 B SHA-256 `2A71C8B0523CDEFFE7CB86038BFC78566DA87B3BF2147F33017EE2EF428C1086`。详见 `docs/VERIFICATION.md` §13。
