# UniLogin — 1.20.6 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：未认证玩家被锁在专用 `void` 维度（默认）或原地 lockdown，
提供加密 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt 密码存储、账号/IP 维度临时封禁、
IP 会话、审计日志、10 语种 i18n（167 键）、管理员命令、公共只读 API，以及可选客户端 GUI。
**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令 `/register`、`/login` 完成认证。

本分支：`1.20.6-Forge`（orphan 独立分支，无共同历史；由 1.20.2-Forge 全量行为 + 1.20.4/1.21.1-Forge 的
1.20.2+ 架构文件级适配到 **MC 1.20.6 / Forge 50.1.51 / Java 21**，并合入 1.20.6-Fabric WIP 的
task-139 锚点落地 / hello reset / mob 目标保护等最新要求。不与任何分支 merge/rebase/cherry-pick）。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec / Protocol / Schema / API | 1.0 / 1 / 1 / 1.0.0 |
| Mod Version / Mod ID | 1.0.0 / `unilogin` |
| 基础包 / API 包 | `io.github.codfish789.unilogin` / `.api` |
| Minecraft / 加载器 | **1.20.6 / Forge 50.1.51** |
| Java / 字节码 | **Java 21 / class major 65**（`toolchain 21`，`release 21`） |
| 构建工具链 | Gradle **8.12.1** wrapper + ForgeGradle **`[6.0.24,6.2)`** + official 1.20.6 mappings + **`reobf=false`**（Forge 50 official 运行时，无 SRG/refmap）+ GradleUp Shadow 8.3.8 |
| 协议通道 | `unilogin:auth`（Forge 50 `EventNetworkChannel`/`ChannelBuilder.optional()`，payload body 与同版本 Fabric 逐字节一致） |
| Universal Jar | `UniLogin-1.0.0-1.20.6-Forge.jar`（唯一产物，无 MC/Forge shade） |

## 构建与测试

需要 **JDK 21**（`C:\Program Files\Java\jdk-21.0.12.1` 实测；Gradle 8.12.1 wrapper 亦运行于 JDK 21）。
首次构建由 ForgeGradle 下载/反编译 MC 1.20.6、Forge 50.1.51 userdev 与映射（数分钟）；另有本机代理提示见 VERIFICATION §1。

```bash
export JAVA_HOME="C:/Program Files/Java/jdk-21.0.12.1"
./gradlew clean build       # -> build/libs/UniLogin-1.0.0-1.20.6-Forge.jar（唯一 Universal Jar）
./gradlew test              # 49 个自动化测试 / 14 个测试类
```

- Forge 50（1.20.5+）以 official Mojang 名在运行时运行：`minecraft.reobf = false`，**不再生成/使用 `unilogin.refmap.json`**；
  Mixin 目标全部直接写 1.20.6 official 名。Mixin 0.8.5（Forge 50.1.51 自带）只识别到 `JAVA_17` 的 compatibilityLevel
  枚举，故 `unilogin.mixins.json` 用 `JAVA_17`（仅注解兼容级别；mod 类文件仍是 major 65）。真实 1.20.6 服启动通过。
- 旧 Shadow 8.1.1 的 ASM 不支持 class major 65（`Unsupported class file major version 65`）→ 使用 GradleUp Shadow
  **8.3.8**（`com.gradleup.shadow`）；jar = `shadowJar`，`build`/`assemble` 直接依赖它（无 reobf 任务）。
- sqlite-jdbc 不 relocate（JNI 原生加载），其余 JDBC/BCrypt 依赖 relocated shade；jar 不含 `net/minecraft/**` 或 Forge 类；
  Dedicated Server 不加载客户端 Mixin（`DistExecutor` + server/client 列表拆分）。
- **最终 clean build**：`BUILD SUCCESSFUL`，**49/49 tests（14 类）**；jar 大小/SHA-256 见
  [docs/VERIFICATION.md](docs/VERIFICATION.md) 文首与 §1（`docs/evidence/final-jar.sha256.txt`）。

## 真实服 raw 766 E2E（最终 clean jar，Forge 1.20.6-50.1.51 专服）

超平坦世界（surface y=64、feet y=65）、`online-mode=false`、Java 21 专服 + raw 1.20.6 客户端（无 Mod、不答 ClientHello）。
最终 clean jar 上实测（完整表/细节见 [docs/VERIFICATION.md](docs/VERIFICATION.md) §3）：

- **raw full 23/23**（Challenge→Hello→ModeState/OpenGui→AuthSubmit LOGIN/REGISTER/错密/正确密码；RSA+AEAD）
- **command main 26/26**、**fail3 8/8**（第 3 次错密 KICK25 + 断开）、**timeout 4/4**（KICK26 + 断开）
- **raw69 28/28**（无 hello：actionbar 每秒/真实 attempts 3→2→1、三错踢、清 title/actionbar 后断、重连）
- **raw69-zh 27/27**（zh_cn / 迟到 ClientSettings 三件套 / 重连 / 错密）
- **raw73 16/16**（默认 void 冻结、即时回锚、look-only、title/actionbar 正常）
- **raw76 17/17**（join→void 前 0 overworld chunk/spawn/position/respawn；spectate 拒绝；重连救援）
- **raw81 16/16**（同名/大小写/同 UUID 前置拒绝、旧会话保留、正常重连）
- **raw82 8/8**（player_info 仅自己、Tab/聊天隐藏、PlayerInfoRemove 过滤）
- **raw97 10/10**（有状态 meta：locked 初始 0 包 → auth 恢复 Team/Scoreboard(sidebar)/BossBar → `/logout` 主动清除
  Team/Score/Objective/display/BossBar → 锁定期持续更新过滤 → 再次 login 恢复最新值 → 二次 logout/第三次 logout/5s spam 无泄漏）
- **raw-anchor void 5/5**（`/logout` 前 RCON 传送到 20 格高空 y=85 → void 重锁 → `/login` 回到 grounded y=65，非 85）
- **raw-anchor lockdown 4/4**（显式 lockdown 空中 `/logout` 拉回 grounded y=65；`/login` 仍 grounded）
- **raw89-lockdown 9/9**（显式 lockdown 回归：无 void、动作/可见性守卫）
- **raw38-chat 13/13**、**raw0-interval0 4/4**
- **monster-safety 11/11**（默认 difficulty 僵尸：lockdown 下锁定玩家不被选中/不受伤、`/logout` 清已有 target/anger、
  `/login` 恢复 targeting 与伤害、不崩；默认 `protection.mobTargetImmunity=true`）
- 合计 **raw 766 检查 229/229 PASS**（不含单测；最终 clean jar 上完整重跑）。

**未验证**：本轮**没有启动真实 1.20.6 客户端**——GUI/眼睛/title 彩色/actionbar 真实渲染、客户端本地移动冻结
`MovementInputUpdateEvent`（`maxDev=0.00`）、真实客户端交互锁/ghost、客户端 metadata 画面清除、真实客户端
anchor/hello 重连行为均 **UNVERIFIED**；跨加载器实机互连、TrueUUID/online-mode、MySQL/MariaDB/PostgreSQL/代理、
其它 mob 类型与高延迟压测等见 VERIFICATION §6。

## 1.20.6 / Forge 50 适配要点

- **官方运行时、无 refmap**：Forge 50 用 official 名启动；`ServerLoginPacketListenerImplMixin`（`verifyLoginAndFinishConnectionSetup`）、
  `ServerGamePacketListenerImplMixin`（`shouldHandleMessage`、`handleMovePlayer`、`handleTeleportToEntityPacket`、
  `handleCustomCommandSuggestions`、`handleClientInformation`）、`ServerCommonPacketListenerImplMixin`（`send` 双重重载）、
  `PlayerListMixin`（`placeNewPlayer`）与客户端 `MinecraftMixin`/`MultiPlayerGameModeMixin` 全部直接匹配 official 名；
  `MixinWiringTest` 反射校验这些 1.20.6 目标存在（不再有 refmap 测试）。
- **1.20.6 网络/包实查（51 个 `ServerGamePacketListenerImpl.handle*`）**：
  `ServerboundEntityTagQueryPacket` / `ServerboundBlockEntityTagQueryPacket` 改名（1.20.6 加 `Packet` 后缀）；
  `ServerboundChatCommandSignedPacket` 加入 allow-list（1.20.5+ 真实客户端签名命令；raw 仍用无签名 `chat_command`）；
  `ServerboundChunkBatchReceivedPacket` 放行防 void chunk 流控死锁；`ServerboundDebugSampleSubscriptionPacket` /
  `ServerboundContainerSlotStateChangedPacket` 默认拒绝；`handleClientInformation` 现在在 SGL（event-driven locale）。
- **Scoreboard 1.20.4+ 风格**：`ServerScoreboard.listPlayerScores(obj)` + `PlayerScoreEntry.owner()`；
  `ClientboundResetScorePacket`（1.20.3+）加入锁定期 info 过滤，`/logout` 主动发 `ResetScore` 清分 +
  Objective remove + 19 display 槽置空 + Team remove + BossBar remove + PlayerInfoRemove(others)。
- **1.20.6 API 细节**：`ServerPlayer.level()` 返回 `Level`；`NeutralMob` 用 `get/setPersistentAngerTarget` +
  `get/setRemainingPersistentAngerTime`（无 `setTimeToReachTarget`）；`Mob` 无 `getLastHurtByPlayer()`（只用
  `getLastHurtByMob/setLastHurtByMob` + `getTarget/setTarget`）；`ResourceLocation` 构造等仅 deprecation 警告。
- **Forge 50 事件审计（真字节码 `javap -v`）**：`LivingChangeTargetEvent` 为 `@Cancelable`，`getTargetType()` 的
  `LivingTargetType` 含 **`MOB_TARGET`** 与 **`BEHAVIOR_TARGET`** 两者（同一个可取消事件；`onTarget` 不按类型过滤，
  任一类型指向锁定玩家都取消）；`LivingSetAttackTargetEvent` 不存在。`PlayerContainerEvent.Open`、
  `PlayerSleepInBedEvent`、`PlayerInteractEvent.RightClickEmpty/LeftClickEmpty` 非 `@Cancelable` → `cancel()` 先判
  `isCancelable()` 跳过（fallback：closeContainer+resync / BedSleepingProblem / skip；客户端交互锁走 mixin）；
  `ServerChatEvent`/`CommandEvent` 可取消。详见 VERIFICATION §4。
- **task-139/143 新增强**：
  - `IsolationPolicy.safeAnchorY` + `ForgeBridge.groundedAnchorY`：join/respawn/`/logout` 重锁锚点取玩家列向下
    24 格内最高 solid 非液体方块上方安全 y（平地 y=65 保持不变；空中 y=85 的 `/logout` → 锚点 65，`/login` 不再悬空）；
    void 自身 grid y=100 锚点不受影响；纯逻辑 tests + raw-anchor void 5/5 / lockdown 4/4。
  - **hello reset**：新增 `core.client.ClientResetPolicy`（4 tests）；Forge `ClientEvents` 的 `LoggingIn` 改防御式
    JOIN 重置（仅当无已接受 Challenge/hello 时才 reset），并在无连接/无玩家 tick 时 reset `helloSent`/challenge/phase，
    保证 kick/断开→同 JVM 重连后的首个 Challenge 重新触发 ClientHello（不抹掉已接受的 Challenge）。
  - **mob 目标保护**：`protection.mobTargetImmunity`（默认 true，可配 false）；`onTarget` 取消锁定玩家的
    `LivingChangeTargetEvent`（MOB_TARGET/BEHAVIOR_TARGET）；锁定转换 + 每 8 tick 的 `clearMobTargetsForLocked`
    （64 格内、跨维度）清 `Mob.target`、`lastHurtByMob`、NeutralMob persistent anger、brain `ATTACK_TARGET`/`ANGRY_AT`
    记忆；认证后自动恢复 targeting；默认难度真实僵尸 raw monster-safety 11/11。
  - **netty 线程 logout 守卫**：1.20.6 服务端主动 kick/timeout 时 `ServerGamePacketListenerImpl.onDisconnect`
    在 netty 线程调 `PlayerList.remove` → `PlayerLoggedOutEvent`。`ForgeEvents.onPlayerLoggedOut` 用
    `MinecraftServer.isSameThread()` 判断：非 server 线程用 `server.execute(...)` 异步延后
    `prepareDisconnect`+`onPlayerQuit`（**不 `.join()`/阻塞等待**）；server 线程直接执行。全代码审计无 server/client
    事件循环同步等待（仅 `AuditLog.close()` 停机 join、`Storage.open()` 启动使用）。
- **纯 datapack void**：`data/unilogin/dimension/void.json` + `dimension_type/void.json`（无 Java 维度注册）；
  SPECTATOR + per-UUID 固定 grid 点；服务端即时回锚（无 250ms 节流）+ 每 tick + look-only；客户端本地冻结走
  `MovementInputUpdateEvent`（1.20.6 中在 `Input.tick` 之后触发；见 VERIFICATION §2）；认证/登出/重连救援/`/login gui` 全链路。
- **UX/i18n 全标准**：167 键 10 语种、title 常驻彩色渐变 + subtitle 仅命令去秒 + actionbar 每秒/真实 attempts 3→2→1、
  迟到 ClientSettings/ClientHello 三件套刷新、nohello 同；auth/GUI/chat/interval0/踢出先 ClearTitles+空 actionbar
  再断、`/logout` 重显；`display=chat`/0 保留。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.20.6-Forge.jar` 放进 Forge **1.20.6-50.1.51** 服务端 `mods/`（Java 21），
  启动一次生成 `config/unilogin/config.json` 与 SQLite `config/unilogin/unilogin.db`。默认 `online-mode=false`
  进入即锁在 `void`，按 title/actionbar/聊天指引 `/register <密码> <确认密码>`、`/login <密码>` 认证。
  `online-mode=true` 默认自动休眠；`auth.enableInOnlineMode` 可强制启用。
- **Client（可选）**：同一 jar 放入 1.20.6 Forge 客户端 `mods/`；默认 GUI 登录/注册，可切换聊天或 `/login gui`。
  不保存凭据；`config/unilogin/client.json` 只存 `lastUiMode` 与可选 `keybind`（默认 NONE）。
- **纯原版客户端**：无需安装；宽限到期后收到本地化聊天指引/可点击按钮，或直接 `/register`、`/login`。
  （`ServerboundChatCommandSignedPacket` 已加入锁定 allow-list，真实 1.20.6 客户端命令可进入既有命令守卫。）

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明、版本/工具链、1.20.6 适配与增补
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 真实验证记录、命令、证据、未验证项（当前 task-143）
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — UX 标准（main 最新 `274a229f…` 原样副本）
- `docs/contracts/` — Spec 1.0 契约 7 文件原样副本（PROTOCOL/RUNTIME/SCHEMA/API/I18N_KEYS/CONTRACT/vectors）
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线
- `docs/evidence/` — 最终 clean jar 的 raw 结果 JSON、clean build 日志、服务端日志、jar SHA 快照

## 安全边界

- 协议信封保护 GUI 提交的凭据不被被动窃听/重放/篡改；**不防御主动 MITM**（v1 不认证服务端公钥，需要外层 TLS/可信网络）。
- 聊天命令路径 `/login <密码>` 是原版明文命令，依赖服务端日志脱敏与传输层保护；推荐 GUI。
- 存储故障 **Fail-Closed**：未认证玩家保持锁定或被拒绝，绝不放行；密码仅存 BCrypt 哈希。
- 仅借鉴公开行为/架构，不复制受限源码（详见 `docs/contracts/RUNTIME.md` §13）。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）；作者 Codfish789 &lt;codfish@codfish.top&gt;。
