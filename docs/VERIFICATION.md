# UniLogin 1.13.2-Forge 实测验证（task-118）

- 分支：`1.13.2-Forge`（orphan；`HEAD （最终提交见交付报告 / `git rev-parse HEAD`）`）
- 最终产物：`build/libs/UniLogin-1.0.0-1.13.2-Forge.jar`，`27483816` 字节，SHA-256 `FC3301266B913B51E0DCB29046428D0B350448148E7B2539EF82E03B2D668599`，字节码 major 52（Java 8）
- 自动化测试：**70 tests / 0 failures / 0 skipped**（`./gradlew clean build`，JDK 8）
- 证据目录：`D:\Project\UniLogin-scratch\impl-1132-forge\`（`results/*.json`、`logs/client-*.log`、`server-1132/server-1132.log`、`raw-full-out.txt`、`cmd-main-out.txt`、`cmd-fail3-out.txt`、`meta-out.txt`、`protect-out.txt`、`reminder-out.txt`、`fallback-out.txt`）

> 本文件只记录实际运行的结果；未执行的项目在「未验证/限制」中明确标注。所有账号均为一次性本地测试账号，所有数据库/配置位于 scratch，不提交凭据/日志/数据库/构建产物。

## 1. 构建环境与复现

- OS：Windows；JDK 8 `C:\Program Files\Java\jdk1.8.0_503`；Gradle wrapper **4.9**；ForgeGradle **3.0.169**；Minecraft **1.13.2** + Forge **25.0.223**；MCP snapshot **20190530-1.13.2**。
- `gradle.properties` / `build.gradle` 固定上述版本；`reobfJar` 后为 SRG 生产名；唯一产物 `UniLogin-1.0.0-1.13.2-Forge.jar`（无 dev jar）。
- 复现：`$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; .\gradlew.bat clean build`
- ForgeGradle 3.0.197 在 1.13.2 实测报 `MinecraftUserRepo ... Could not create task of type 'JavaExec'; ProjectScopeServices has been closed`；3.0.90/150 无 `minecraft.runs.client`；**3.0.169 通过**（FG 配置→compileJava→jar→reobfJar→test）。
- 最终 build 日志：`D:\Project\UniLogin-scratch\impl-1132-forge\final-clean-build-175.log`；测试 XML：`impl-1132-forge/final-clean-build/test-results`（提交前最新一次 clean build 的结果）。

## 2. 自动化测试（JUnit 5，JVM-only，`./gradlew clean build`）

- 通过：**70 / 70**（2026-12-26 task-159 新增 `ClientSessionResetPolicyTest` 8 tests 与 zh 文案断言；task-175 新增 `ChatAuthResultAcceptanceTest` 4 tests）。覆盖：协议向量/帧编码（`ProtocolVectorsTest`）、密码白名单与哈希（`I18nAndPasswordTest`）、SQLite/H2 存储（`StorageTest`）、配置/UX（`UxStandardConfigTest`）、隔离策略（`IsolationPolicyTest`）、登录/注册/错密轮换/重试/踢出（`AuthFlowTest`、`CommandFlowTest`、`PremiumFlowTest`、`LoginGuardTest`、`IsolationFallbackFlowTest`）、提醒/10 语种（`ReminderFlowTest`、`ReminderStyleTest`、`ClientViewPolicyTest`）、Forge 桥代理与线缆（`ForgeBridgeProxyTest`、`NetworkWireTest`）。
- 本任务新增：
  - `AuthFlowTest.lockdownMetadataHooksFireOnAuthLogoutAndQuit`：锁定谓词 `shouldFilterLockedInfo`（未认证/认证后/`/logout` 后）、`listSyncBypass` 翻转、`onAuthInfoResync`（认证成功）、`onRelockInfoHide`（`/logout` 重锁主动清除）、`onInfoDisconnect`（退出）调用点。
  - `ClientStateResetTest.resetClearsHelloAndAllConnectionScopedState`：同 JVM 重连状态不变量（`helloSent`、`phase`、`challenge`、`form`、`serverMode`、`deadline`、`attempts`、`pending*`、`error/notice`、title/welcome 全清；`pendingToken` 递增）。

## 3. 真实 1.13.2 Forge 专服环境

- 安装：`forge-1.13.2-25.0.223-installer.jar --installServer`（JDK 8，走本机代理）→ `server-1132/forge-1.13.2-25.0.223.jar`；`logs/`、`minecraft_server.1.13.2.jar`、`libraries/` 均在 scratch。
- `server.properties` 关键项：`online-mode=false`、`server-port=25573`、`enable-rcon=true`、`rcon.port=25583`、`rcon.password=unilogin1132e2e`、`difficulty=1`、`spawn-monsters=true`、`allow-nether=false`、`view-distance=4`、`spawn-protection=0`、`max-tick-time=120000`、`level-seed=unilogin1132`。
- 模组：`server-1132/mods/UniLogin-1.0.0-1.13.2-Forge.jar`（唯一 jar）。启动日志确认 Forge 25.0.223 加载 `unilogin`（`UniLogin log redaction filter installed`、`UniLogin 1.0.0 started: storage=SQLITE status=OK`）；`config/unilogin/config.json` fresh 默认 `"isolationMode":"lockdown"`。
- raw 客户端：Node `minecraft-protocol 1.68.0`（`minecraft-data` 1.13.2 / protocol 393），`version: '1.13.2'`、`auth: 'offline'`；脚本在 `impl-1132-forge/client/`（由 1.14.4/1.11.2 基线按 1.13.2 包名/字段适配）。

## 4. 实测结果总表（jar12 = metadata/bossbar 修正后；jar14 = 认证时 floating reset；jar15 = 全托管玩家每 tick floating 计数清零；最终 clean build 重新打包同一源码）

| 套件 | 结果 | 证据 |
| --- | --- | --- |
| raw full（Challenge→Hello→ModeState→LOGIN 未注册→REGISTER→重连→LOGIN 失败轮换→正确→KICK/错误） | **23/23 PASS** | `raw-full-out.txt`、`results/raw-full-1132-*.json`、`logs/client-raw-full-1132-*.log` |
| command main（chat 命令全生命周期 + 别名/权限/no-client guide） | **26/26 PASS** | `cmd-main-out.txt`、`results/command-cmd-main-1132-*.json` |
| command fail3（chat 三次错密 KICK25 + disconnect） | **8/8 PASS** | `cmd-fail3-out.txt`、`results/command-cmd-fail3-1132-*.json` |
| command timeout（临时 authTimeoutSeconds=10；无 ClientHello 超时 KICK26 + disconnect） | **4/4 PASS** | `cmd-timeout-out.txt`、`results/command-cmd-timeout-1132-*.json` |
| alias 启动注册（`/reg` `/cp` `/l` `/ul` + 非 OP 权限守卫） | **7/7 PASS** | `alias-out.txt`、`results/alias-1132-latest.json` |
| meta / dup / chat+join+leave+death 过滤 / logout 主动清除 / login 恢复 | **23/23 PASS PASS** | `meta-out.txt`、`results/meta-1132-*.json` |
| protect：C2S allowlist（spectate/dig/place/容器）、负坐标 resync、僵尸锁定期不选目标/不崩、认证后可被攻击+挖放持久、/logout 清目标+重新锚定 | **13/13 PASS PASS** | `protect-out.txt`、`results/protect-1132-*.json` |
| reminder/i18n：title/subtitle/actionbar 每秒、10 语种/167 keys、迟到 zh_CN 三件套、chat 模式、interval=0 | **10/10 PASS PASS** | `reminder-out.txt`、`results/reminder-probe-1132.json` |
| fallback：默认 lockdown、无 Java void、显式 void fail-safe lockdown、无重复 WARN/重试 | **24/24 PASS PASS** | `fallback-out.txt`、`results/fallback-e2e-1132.json` |
| 显式 void 启动单条 WARN | **见 §8** | `server-1132/server-void.log`、`void-startup-check.txt` |

> 说明：raw full 23/23、command main 26/26、fail3 8/8 在 jar8 上通过；其后修改仅涉及元数据恢复（header/footer/score/BossBar）、identity 放行标记与 floating reset，不改变协议/命令/提醒语义。meta 23/23 在 jar12；reminder 10/10 在 jar14；protect 13/13、float 12/12、fallback 24/24 在 jar15；最终 clean build jar 由完全相同的源码构建（javap 核对 `hasSession` 与 4 处 `resetVanillaFloating` 调用），并复跑 raw full smoke **23/23 PASS**（E2E1132Y，`raw-full-final-out.txt`、`results/raw-full-final-jar-*.json`、`server-final.log`）；同一 final jar 还跑通 alias **7/7**（`alias-out.txt`）与 timeout **4/4**（`cmd-timeout-out.txt`，临时 authTimeoutSeconds=10、随后恢复 60；KICK 26 + Login timed out 断开）。前一次 final-jar smoke 因服务器尚未 Done 即发起连接而 connect timeout（`E2E1132Z`，测试时序，非产品失败）。

## 5. 关键实测细节

### 5.1 raw full（23/23）
- 真实协议：`CPacketCustomPayload`/`SPacketCustomPayload` 通道 `unilogin:auth`；wire `01 55 4c 47 4e 00 01 01 ...` 等向量逐字节匹配；Challenge/RSA 公钥/nonce/attempts/min-max 正则/title/welcome 校验通过。
- ClientHello → `MODE_STATE`(GUI/CHAT) + `OPEN_GUI`（GUI 模式）；`ModeSwitch(CHAT)` 成功；LOGIN 未注册 → `ERR_NOT_REGISTERED` + 轮换 Challenge；REGISTER → OK 自动登录；新连接 LOGIN 错误密码 → `ERR_INVALID_PASSWORD` + remaining 3→2 + 轮换 Challenge → 正确 → OK；C 场景 1 次错误后正确登录。标题/actionbar 在锁定期每秒刷新，认证成功 `CLEAR` + 空 `ACTIONBAR`。
- 无 ClientHello 路径（command-main/fail3/meta/reminder 的无 hello 客户端）：Challenge 照发、title `[ Register ]`/`[ Login ]` + subtitle 命令 + actionbar 每秒 `Time left: Ns · Attempts left: K`，chat guide 正常。

### 5.2 command main（26/26）与 fail3（8/8）
- 真实聊天命令 `/register`、`/login`、`/logout`、`/changepassword`、`/unregister`（默认禁用）、`/unilogin help`/`info` 权限、别名等；无未替换占位符；无客户端路径首条 guide 在 ~40 ticks 后送达且仅一次。
- 三次连续错误 `/login` → 第 3 次 `S2C_KICK` reason 25（`05554c474e0001050019...`）且服务端断开连接（断开原因 `Too many failed password attempts...`）；raw fail3 8/8。

### 5.3 锁定期安全（protect）
- 负坐标 spawn 平台：锁定玩家发 `block_dig`/`block_place`（1.13.2 minecraft-protocol 包名）被入站守卫丢弃，并收到服务端 `SPacketBlockChange` resync（点击坐标 + 邻面）；`spectate`（`CPacketSpectate`）被丢弃、无传送；`position` 跳变被 tick 拉回锚点；`CPacketTabComplete` 整包拒绝。
- 默认 `difficulty`（E2E 设为 2；默认配置 difficulty=1 同样路径）僵尸被召唤到锁定玩家旁边：**不崩溃**；`LivingSetAttackTargetEvent` 非 `@Cancelable`，不调用 `setCanceled`；清 `attackTarget`/`revengeTarget`/`attackingPlayer` + 清路径，日志 `UniLogin cleared attack target of Zombie (locked player ...) - LivingSetAttackTargetEvent is not cancelable`；每 tick 24 格扫描清目标；服务器 RCON 持续响应。
- 认证后：不再清目标，僵尸可正常造成伤害；玩家可移动/行走、创造模式真实破坏负坐标方块（`testforblock` 为 air，持久化）；`/logout` 后重新锚定在新位置、僵尸既有目标被清除、重新锁定跳跃被拉回。

### 5.4 元数据隐私 / 防顶号（meta）
- 锁定目标：Tab 仅自己；0 objectives/teams/scores/display/BossBar；header/footer 空；他人聊天、RCON `say`、加入/离开消息、死亡消息（`SPacketCombatEvent` / `SPacketChat`）不可见；原生 title/subtitle/actionbar 正常。
- 认证后：PlayerList（自己+其他在线）、Team 及成员、Objective + 分数 + sidebar display、viewer BossBar 从真实服务端状态恢复；他人聊天/RCON 可见；title/actionbar 清除。
- `/logout`：单行 logout 提示 + 重新显示 `[ Login ]` title/actionbar；主动发送 `REMOVE_PLAYER(other)`、空 header/footer、19 个 display null、分数 REMOVE、Objective REMOVE、Team REMOVE、BossBar REMOVE（全部以 identity 标记通过锁定守卫）；随后他人聊天/RCON 再次隐藏。`/login` 恢复上述全部。
- 防顶号：`UniLoginPlayerList.canPlayerLogin` 在登录阶段（`tryAcceptPlayer` 首步，早于 vanilla `getPlayerByUUID`/`createPlayerForUser` 踢旧）以 already-online 拒绝新连接；旧会话（已认证或仍锁定）保持在线、继续聊天/刷新 actionbar；大小写变体同样拒绝；旧会话退出后正常重连成功；服务端 list/alive 正常。

### 5.5 提醒与 i18n（reminder）
- 默认 title 模式：无 hello 路径 title/subtitle/actionbar 均送达；actionbar 每秒更新、秒数递减；title 不随每秒刷新重发；`TIMES(0,1000000,0)`。
- 迟到 `settings`（ClientSettings）切换 `zh_CN`：title（`注册`）、subtitle（命令中文）、actionbar（`剩余时间`/`剩余次数`）三件套一起刷新为中文。
- `display=chat`：每 10s 一条单行提醒（`(Ns)` 剩余秒），无 title/actionbar；`interval=0`：仅首条 guide，无提醒/无 title/actionbar；配置经 RCON `unilogin reload` 热加载并在结束时恢复默认。

### 5.6 隔离例外与显式 void
- 默认配置 `isolationMode=lockdown`；锁定玩家在 overworld 原位置、SURVIVAL；RCON tp / raw position 均被拉回；认证后自由移动。
- 显式 `isolationMode=void`（热加载）仍保持 lockdown：玩家在 overworld SURVIVAL、无 spectator/无 y=100 魔法点、无 void 传送；title/actionbar 正常；无每 tick 重试 WARN。启动时显式 void 单条 WARN 见 §8。
- 1.13.2 无 `data/unilogin/dimension` JSON；jar 内无 `VoidDimension`/`ModDimension`；服务端日志无 `unilogin:void` 维度注册。

### 5.7 P1 floating kick 同源审计与重锁落地锚点
- 1.7.10 同源：认证后僵尸击退把玩家打在半空后立即 `/logout`，旧实现 anchorY=`p.posY` 悬空 → 重锁把玩家冻结在空中，原版 floating 计数到 80 tick 踢线。1.13.2 真服复现到同类现象（首次 protect 尝试中锁定玩家因离开平台 movement 包 + 服务端 clamp 后被 `kicked for floating too long!` 踢线，05:10:01 日志），随后修复并实测。
- 1.13.2 原版 `NetHandlerPlayServer` 字段实测：`floating`（dev 名）/ `field_184345_D`（SRG 生产名，bytecode `-0.03125d` 碰撞判定处的 putfield 确认）、`floatingTickCount`/`field_147365_f`（`bipush 80` 比较处确认）。`ForgeEvents.enforceLock` 每 locked tick 设置 `onGround=true`、`motion=0`、`fallDistance=0` 并反射清零两者；`onAuthInfoResync`/`onRelockInfoHide` 即时清零；`onServerTick` 对**所有存在 UniLogin 会话的在线玩家**每 tick 保持清零（避免认证瞬间的最后一个 move 包留下 stale floating=true 在 4s 后踢线；protect 中实测复现并修复）。
- `/logout` 重锁锚点：`RuntimeBridge.safeAnchorY(uuid,x,y,z)`（默认返回 y）；`ForgeBridge` 从 `floor(y+0.5)+1` 向下扫到 y=0，找最高“实心 + 上方两格非实心”的 feet Y；有则 `anchorY=feet`（日志 `UniLogin relock anchor grounded: y X -> Y at (...)`），无地面 fail-safe 保留原 y；同时 motion/fallDistance 清零、onGround=true。
- **float-e2e-1132.js 12/12 PASS**（`float-out.txt`、`results/float-1132-latest.json`）：注册后 RCON tp 至 y=86（平台 stone y=80、air 81–95）→ `/logout` → relock 后 `Pos=[100.5,81,100.5]`（grounded 日志 2 条）→ 13.5s 锁定期间 `closed=false`、0 kick、仍在 list；第二轮 tp 至 y=90 → `/logout` → 同样落地 81 + 13.5s 无 kick；随后 `/login` 成功；地面位置 (103.5,81,100.5) `/logout` 前后 Pos 完全一致（x/z/y 语义保留）；无 `floating too long|Flying is not enabled` 匹配。
- **protect-e2e-1132.js 13/13 PASS**（`protect-out.txt`、`results/protect-1132-2026-12-25T21-33-35-639Z.json`）：负坐标 spawn(-300,90,-300) C07/C08 被丢并收 resync（点击块+邻面，含负坐标）；spectate 丢包无传送；position +4 格被拉回 anchor（收到 tp=2 位置包 [-299.5,91,-299.5]）；锁定期间 summon 僵尸不崩、Service 持续响应；`UniLogin cleared attack target of Zombie (locked player ...)` 日志出现（LivingSetAttackTargetEvent 非 @Cancelable，不清 setCanceled）；认证后 `Registration successful` + title CLEAR，僵尸可重新造成伤害（health 20→17）；`/logout` 清除已获得目标并重新锁定（日志出现）；`/logout` 前给 regen/resistance 防止测试中死亡；重新登录+creative 真实破坏负坐标块，`execute if block <pos> minecraft:air run time query daytime` 返回 `The time is ...`（1.13.2 已移除 testforblock）；走 20 步后 `/logout` 新锚点在行走后位置（-297.1）且锁定跳跃被拉回。
- 测试口径适配（均为 1.13.2 命令/回包差异，非绕过）：`difficulty normal`、`summon minecraft:zombie`、`team add/join`（1.13.2 teams 脱离 scoreboard）、objective 显示名 JSON、`execute if block` 替代 `testforblock`、服务端日志 UTF-16LE 解码。
- 安全影响说明：为 UniLogin 托管玩家持续清零原版 floating 计数会使其不再因 vanilla “floating too long” 被踢；这是为避免认证瞬间/服务端 clamp 后误踢的必要取舍，UniLogin 锁定移动仍由入站 allowlist + 每 tick 拉回强制；未认证玩家无法借此飞行（位置每 tick 被拉回），认证后玩家仍受原版其它移动/能力检查约束。

### 5.8 1.13.2 Snooper 崩服根因与修复（2026-12-26 task-137）
- 原始崩溃：`crash-2026-12-26_05.00.36-server.txt`，`Time: 05:00:36`（server Done `04:55:25` 后约 311s = tick6000），`Snooper.func_76471_b`（= `addMemoryStatsToSnooper`）→ `MinecraftServer.func_70000_a`（`fillSnooper`）→ `PlayerList.func_72373_m`（`getAvailablePlayerDat`）→ `MinecraftServer.func_71218_a`（`getWorld`）→ `DimensionManager.getWorld` → `initWorld` → `Validate.isTrue` 失败：`Can not hotload overworld. This must be loaded at all times by main Server.`。
- 代码路径（1.13.2 Forge 25.0.223 javap）：`MinecraftServer.func_71217_p` 在 `tickCounter % 6000 == 0` 调 `Snooper.addMemoryStatsToSnooper()`；`Snooper` 再调 `DedicatedServer`/`MinecraftServer.fillSnooper`，其中 `this.playerList.getAvailablePlayerDat()` 用 `DimensionType.OVERWORLD` 取 `server.getWorld(OVERWORLD)`。**唯一会从 `server.worlds` 移除 overworld 的路径**：`DimensionManager.unloadWorlds` 对 `unloadQueue` 中的 typed dimension 关闭并从 `forgeGetWorldMap()` remove；加入队列的调用者是 `ChunkProviderServer.func_73156_b` 尾部 —— 当 `field_73244_f`（loaded chunk map）`isEmpty()` 时执行 `DimensionManager.unloadWorld(this.world)`；`canUnloadWorld` 条件为 chunk ticket set 空、`playerEntities` 空、`keepLoaded==false`，**不含 overworld 保护**。原崩溃前 05:00:04 执行了 `/setworldspawn -300`（从 -8 改 spawn）与 05:00:06/11 的两次失败登录（`WarmProt2: Internal server error`，与 overworld 已被移出/不可热加载一致）；之后 05:00:36 tick6000 Snooper 崩。
- 对照与排除：① **不是 PlayerList 替换不兼容**：jar16（同一 `UniLoginPlayerList` 替换、同一世界、snooper=true）在 06:42:40 tick6000 成功调用并记录 `UniLogin Snooper-safe getAvailablePlayerDat ok (n=51)`；jar15 with-mod 空闲/玩家在线共 15+ 分钟无崩溃；无 mod 控制服（未移动 spawn）7+ 分钟无崩溃。② 说明：后续尝试 `setworldspawn 2000 90 2000` + `SnoopMove` 进入/离开 + 空闲到 tick12000/18000，未在观察窗口内把 loaded-chunk map 清空（overworld 仍可 `time query`，`getAvailablePlayerDat` 继续成功），**未能在本机稳定重放 overworld 卸载**；根因归因基于崩溃栈、唯一移除路径与对照（并非 PlayerList 构造/世界引用错误）。
- 修复与证据（jar17）：`ForgeEvents.onServerStarting` 首先 `DimensionManager.keepLoaded(DimensionType.OVERWORLD, true)` → 启动日志 `UniLogin kept overworld loaded (Forge 1.13.2 overworld auto-unload guard)`（`server-snooper-fix2.log` 06:51:06；`Done (12.784s)`）；`UniLoginPlayerList.getAvailablePlayerDat()` 覆写：成功原样返回（首次成功记录 `UniLogin Snooper-safe getAvailablePlayerDat ok (n=...)`；jar16 已见 n=51），失败记录 `UniLogin getAvailablePlayerDat failed (Snooper players_seen); safe empty fallback: ...` 并返回空数组（Snooper 只取长度，绝不再让统计崩服）。jar17 上 `raw-full-jar17` **23/23 PASS**（`raw-full-jar17.txt`）、`command main`/`fail3` 在 jar16 上 **26/26、8/8 PASS**；`server.properties` 保持 `snooper-enabled=true`。
- 结论：**默认 snooper-enabled=true 可用**；残余风险仅为“若未来出现其它使 overworld 被移除的未预见路径，只影响 Snooper players_seen 统计并留 ERROR，不再崩服”；密集 RCON CME 仍是独立的测试环境观察（见 §7）。

### 5.9 真客户端首连 ClientState 被首 tick reset 清空（task-155 实证 → task-159 修复，2026-12-26）
- **真客户端实证（legacy-client task-155，旧 jar bc89d98/A1C694FB）**：`logs/evidence-t155/ux1132-t155-diag.log`：`tick=171 PHASE_CHANGE 0→4 CHAT_MODE (mode=2 hello=true ch=true locked=true attempts=3)` → `tick=172 4→0 DISCONNECTED (mode=0 hello=false ch=false locked=false attempts=0)`；首连 `/login gui` 70 tick 无 UniLoginScreen（server 已切 mode=1），chat `/login` 成功但 state 仍 CHALLENGE_READY/hello=false/locked=false；`/logout` 新 Challenge 后才恢复（GUI 登录/eye/绿字随后 PASS）。根因：`ClientEvents.onClientTick` 首 tick 比较 `mc.player.getUniqueID()/mc.getConnection()` 与 null → `ClientState.reset()`，发生在该 tick END（Challenge/ModeState 已处理）→ 清掉刚到的 CHAT_MODE/hello/challenge/deadline。
- **修复（无 Mixin）**：① 新增 `ClientSessionResetTracker`（纯 Java，8 单测）：首次观察只记 identity + `ClientConfig.load()` 不 reset；握手已开始（`helloSent||challenge!=null||phase!=DISCONNECTED`）不 reset；同 identity+connection → NONE；新 identity+握手已开始 → 仅更新 identity；新 identity 无握手 → RESET；断开 tick → RESET + 清 refs（重复空 tick 不重复 RESET）。`ClientEvents.onClientTick` 改用它并按 Action 调 `ClientState.reset()` / `ClientConfig.load()`。② `ClientState.onChallenge`：`AUTHENTICATED` 时收到 reauth Challenge（同连接 `/logout`）→ `CHALLENGE_READY`（旧码保持 AUTHENTICATED → 本地锁失效/OpenGui 早退）；③ `helloSent` 连接级：认证成功不再置 false（`onAuthResult` 保留 true）→ same-conn `/logout` **不重发 ClientHello**（server `s.hello` 保留，`pendingPostChallenge` 直接发 `ModeState(GUI)+OpenGui` 重开 GUI；仅 disconnect → `ClientState.reset()` 才清 false，新连接首 Challenge 重发 hello）；④ `canOpenGui()` helper + `onOpenGui` 调度 try/catch；tick 防御分支改 `phase==AUTHENTICATED && challenge!=null → CHALLENGE_READY`。⑤ `zh_cn.json` actionbar `剩余尝试次数`→`剩余次数`（`&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`），`I18nAndPasswordTest` + `ReminderFlowTest` 断言同步。
- **单测**：`ClientSessionResetPolicyTest` 8/8 PASS（首 tick 已收 Challenge/ModeState 不 reset；先 tick 后 Challenge 保留；disconnect 重置+清 identity；重连首 tick 保留新 Challenge；无 null-gap 重连保留；无握手新连接 reset；首连 `canOpenGui`/`onOpenGui→GUI_OPEN`；同连接 `/logout` 不重发 hello+phase→CHALLENGE_READY+GUI 重开）；总计 **66 tests / 17 classes / 0 fail**。
- **raw 回归（jar19 04EDCCEA…，最终 clean build 同源）**：reminder `10/10 PASS`（`reminder-out-159.txt`，zh actionbar `剩余时间：57 秒 · 剩余次数：3`）；raw full `23/23`；command main `26/26`；fail3 `8/8`；reconnect `5/5`（3 错踢→新连接首 Challenge→ClientHello (zh_CN, GUI)→ModeState+OpenGui→CHAT 中文 `[ 登录 ]` + actionbar `剩余时间：60 秒 · 剩余次数：3`）；float `12/12`；meta `23/23`；protect `13/13`（最终重跑，见 `protect-159d.txt`；先前两次 12/13 是 PowerShell 重定向 server log 刷盘滞后导致断言 slice 未含日志，server log 实际有 cleared target；测试脚本改为轮询日志≤15s）。
- **真客户端复测（legacy-client task-164，最终 jar E3D5D595… / HEAD 6201b4f，fresh DB/world、difficulty=1、snooper=true、25795/25796）— PASS**：① 首连 **17/17**：`PHASE_CHANGE` 仅 `0→4 CHAT_MODE tick=173`；30 tick 后 phase=CHAT_MODE/mode2/hello=true/ch=true/locked=true/attempts=3（`first_join_state_preserved=true`）；首连 W 50tick dist=0.0196≈0（本地锁生效），auth 后 W 40tick dist=1.2；首连 `/login gui`→GUI_OPEN(mode=1,form=2)→UniLoginScreen(registerForm=true, eyeX=303/passBoxY=67/inputW=196)→eye false→true→submit(true)→SUBMITTING→AUTHENTICATED、恰1绿字、closed/HUD清。② 同连接 `/logout`：6→3 GUI_OPEN(form=1)、hello=true/ch=true/locked=true/attempts=3、UniLoginScreen(registerForm=false) 重开→submit(false)→AUTHENTICATED、1绿字、closed。③ 三错 kick→同 JVM 重连：CHAT_MODE/hello=true/ch=true/locked=true/attempts=3、title/subtitle/overlay 正常、`/login gui` 打开 UniLoginScreen→submit→AUTHENTICATED、1绿字、closed（hello 复位 & GUI 登录 PASS）。④ 中文文案：overlay **`剩余时间：56 秒 · 剩余次数：3`**（58→56 不回满）、title `[ 注册 ]`、subtitle `/register <密码> <确认密码>`、854 中文截图、`/reg` 1绿字、`/l` 成功、`/login gui` GUI 登录 PASS。**`recon_hello_locale_zh=false` 为 harness 限制**：`-x downloadAssets` 致 `LanguageManager.getLanguages()==[]`，反射 new Language("zh_cn") 后 getCurrentLanguage() 仍 null → `ClientState.locale()` 回落 en_us → hello 发 en_us、无 C15 → 回英文；**hello zh 真客户端 UNVERIFIED**（非产品失败；raw reconnect 5/5 以 ClientHello zh_CN 验证服务端三件套 PASS）。证据：`scratch\client-e2e-legacy1132\REPORT-1.13.2-Forge.md` §task-164、`logs\evidence-t164\`、`screenshots\preview15c-1.13.2-Forge-E3D5D595\`。

### 5.10 chat 命令认证成功 ClientState 不转 AUTHENTICATED（task-174 实证 → task-175 修复，2026-12-26）
- **真客户端实证（legacy-client task-174，旧 jar E3D5D595 / 7cec938）**：`logs/evidence-t174/ux1132-t174-mobs.log`：chat `/register` 绿字成功、server 已认证（fresh zombie 41tick 20→17.5，T174Mob1 被僵尸杀死）；但 `ClientState` 仍 `CHALLENGE_READY/CHAT_MODE, hello=true, ch=true, auth=false, locked=true, attempts=3`，`PHASE_CHANGE` 无 6 AUTHENTICATED；只 GUI `submit()` 5→6。`/register` `/login` `/l` 均复现。
- **根因（raw 抓包 + parser 校验）**：server 对 chat 成功按 PROTOCOL §3.4 发主动 OK：`S2C_AUTH_RESULT(action=0, requestId=0, code=0, remaining=0xFF, authMethod=1)`（wire `04554c474e0001040000000000000000000000ff00000000000000000000000001`，`probe-authresult-1132.js` 原始 `authresult-probe.txt`；`/register`/`/login`/`/l` 都相同，authMethod 均为 1）。`ProtocolCodec.parseAuthResult` 的 `code==OK` 规则强制 `action==LOGIN||REGISTER`，把 `requestId==0 && action==0 && authMethod 1..4` 的契约主动 OK 抛 `ProtocolFormatException` → `ClientState.onServerFrame` catch 丢弃 → `onAuthResult` 从未执行。1.14.4 同源同修。
- **修复**：parser 仅在 `requestId==0 && action==0` 时放行主动 OK（method 1..4）；其它非法形状仍抛异常（`action=0 + rid!=0 + method1`、`OK method0 action0`、`OK remaining!=0xFF`、非 OK `method!=0`）。server 不改（契约 §3.4 主动 OK 规则：`requestId == 0, action == 0, code == 0, authMethod ∈ {1..4}` 任何未认证状态接受）。客户端 `onAuthResult` `proactiveOk` 即接受该形状 → `phase=AUTHENTICATED; challenge=null; helloSent=true; remainingAttempts=0xFF; closeScreen()`，本地锁释放。
- **单测**：`ChatAuthResultAcceptanceTest` 4/4（主动 OK parse→AUTHENTICATED/isAuthenticated/challenge=null/interactionLocked=false/attempts 0xFF；method 1..4；GUI request-based rid 路径仍认证；非法形状仍拒）；总计 **70 tests / 18 classes / 0 fail**。
- **raw/回归**（最终 clean build 同源 jar）：raw full 23/23、command main 26/26、fail3 8/8、reconnect 5/5、meta 23/23、protect 13/13、float 12/12、reminder 10/10（完整列表见 `*-175*.txt` / `results`）；1.14.4 同源 parser 同修 + 64 tests。
- **真客户端复测（legacy-client task-181，最终 jar FC330126… / HEAD dfbf544，fresh DB/world、difficulty=1、snooper=true、25795/25796）— PASS**：`chatauth` **27/27**（0 fail）：锁定态 title/subtitle/overlay 正常、phase CHAT_MODE/auth=false/locked=true/attempts=3，W 50tick dist=0.0196≈0；chat `/register` → `PHASE_CHANGE 6 AUTHENTICATED`、`AFTER_CHAT_REGISTER phase=AUTHENTICATED auth=true locked=false ch=false hello=true attempts=255 form=1 mode=2`、绿字恰1、HUD 清，**W 40tick moved=3.200**（T181A 8.08），zombie **+1 tick health 20.0→18.33**（T181A 20→17.5），旧 P1 修复确认。`/logout` → CHALLENGE_READY/locked → chat `/login` → AUTHENTICATED、W **8.344**；`/l` 别名 → AUTHENTICATED、W **2.716**；`/logout`→`/login gui`→UniLoginScreen(form login)→submit→AUTHENTICATED；GUI 模式 `/logout`→UniLoginScreen(registerForm=false) 重开→submit→AUTHENTICATED。
- **三错踢→同 JVM 重连**：attempts 3→2→1→GuiDisconnected；重连 CHAT_MODE/hello=true/ch=true/locked=true/attempts=3、title/subtitle/overlay 正常；`/login gui`→UniLoginScreen→submit→AUTHENTICATED、1绿字、closed → **recon 12/13**，唯一 false=`recon_hello_locale_zh`（已知 harness `-x downloadAssets` LanguageManager 空限制，非产品；hello zh 真客户端仍 UNVERIFIED）。`/reg` 别名字符串本轮未单列（chat `/register` 同路径 PASS；task-164 `/reg` 已 PASS）。
- **证据**：`client-e2e-legacy1132\REPORT-1.13.2-Forge.md` §task-175/181、`logs\evidence-t181\`（`ux1132-t181-chatauth.log`、`ux1132-t181-recon.log`、`run-client-t181-*.log`、`server-stdout-t181.log`）、`screenshots\preview15e-1.13.2-Forge-FC330126\`（17 张）、快照 `artifacts\UniLogin-1.0.0-1.13.2-Forge-FC330126.jar`。

## 6. setCanceled 审计矩阵（实查 @Cancelable；1.13.2 Forge 25.0.223）

方法：`javap`/反射检查每个 Forge 事件类上的 `net.minecraftforge.eventbus.api.Cancelable` 注解；运行时 `Event.setCanceled` 对不可取消事件抛 `UnsupportedOperationException`（1.13.2/1.14.4 实测，非 1.8.9 的 IllegalArgumentException）。统一 `cancel(Event)` 先判 `isCancelable()` 再 `setCanceled(true)` 并 catch 异常；客户端 `safeCancel` 同样先判。

| 事件 | @Cancelable | 代码处理 | 说明 |
| --- | --- | --- | --- |
| `ServerChatEvent`、`CommandEvent` | 是 | 取消 | 聊天缺 `/` 提示/未授权命令拒绝 |
| `PlayerInteractEvent` 基类、`LeftClickEmpty`、`RightClickEmpty` | **否** | 不取消；仅 `setCancellationResult(FAIL)` | 客户端空点击走 `safeCancel` → 不会崩客户端；服务端真实交互在可取消子类 |
| `LeftClickBlock`/`RightClickBlock`/`RightClickItem`/`EntityInteract`/`EntityInteractSpecific` | 是 | 取消 + resync | 阻断挖/放/使用 |
| `AttackEntityEvent` | 是 | 取消 | |
| `LivingAttackEvent`/`LivingHurtEvent`/`LivingDamageEvent` | 是 | 取消 | 锁定玩家不受伤害 |
| `LivingEntityUseItemEvent.Start`/`.Tick` | 是 | 取消 | |
| `BlockEvent.BreakEvent`/`EntityPlaceEvent` | 是 | 取消 + resync | |
| `ItemTossEvent`/`EntityItemPickupEvent` | 是 | 取消 + resync | |
| `EntityMountEvent`/`EntityTravelToDimensionEvent` | 是 | 取消 | |
| `LivingSetAttackTargetEvent` | **否** | **不调用 setCanceled**；清 target/revenge/attackingPlayer + 清路径 + 每 tick 24 格扫描 + 审计日志 | raw protect 实测僵尸不保留目标、无异常、无崩溃；认证后恢复选敌/伤害 |
| `PlayerContainerEvent` / `.Open` / `.Close` | **否** | 不调用 setCanceled；resync 背包并下一 tick `closeContainer()` | |
| `PlayerSleepInBedEvent` | **否** | 不调用 setCanceled；`setResult(OTHER_PROBLEM)` | |

- 1.13.2 无 `LivingEntityUseItemEvent.Finish` 订阅；无其它直接 `setCanceled` 调用点（源码 grep + 编译）。客户端 `ClientEvents.onLocalInteract`/`onLocalAttack` 只在 `isCancelable()` 时取消，`PlayerInteractEvent` 空点击子类不会触发 `UnsupportedOperationException`。
- **1.14.4-Forge 同源审计（交付分支）**：1.14.4 同样 `LivingSetAttackTargetEvent`、`PlayerInteractEvent` 基类/空点击子类、`PlayerContainerEvent.Open`、`PlayerSleepInBedEvent` 非 `@Cancelable`。其 `ForgeEvents.onTarget` 对不可取消事件 `cancel()`（`cancel` 仅 catch `UnsupportedOperationException`，故不崩服但目标未清，保护不足）；`ClientEvents.onLocalInteract` 直接 `event.setCanceled(true)` 且无 isCancelable 判断，锁定玩家左右键空气存在客户端异常风险；`onContainerOpen`/`onSleep` 对不可取消事件调用 cancel（异常被吞，但无效调用）。**结论：存在同类缺陷，已向 lead 报告；本代理在 1.13.2 已修复；1.14.4 hotfix 见 §9。**

## 7. 未验证 / 已知限制（诚实声明）

1. **真实 1.13.2 客户端（GUI 渲染、眼睛按钮点击、键盘输入、`ClientState` 重连行为、客户端锁定交互预测/ghost）未实机验证**：本环境仅有 headless minecraft-protocol raw 客户端（protocol 393）；无 1.13.2 Forge 客户端启动记录。GUI 类已按 1.13.2 `GuiScreen`/`GuiTextField` API 重写并通过编译；`ClientStateResetTest` 仅证明 reset 不变量；服务端协议流程用 raw 验证。
2. **`void` 未实现**（1.13.2 无数据包维度机制；用户禁止 Java 维度/ModDimension/原版维度/远坐标）；默认 lockdown；显式 void 单条 WARN + fail-safe lockdown。
3. **无 Mixin**：1.13.2 Forge 25.0.223 不携带 Mixin；拦截由 Netty pipeline 守卫与 `DedicatedPlayerList` 子类实现；未使用 ASM/字节码转换。
4. **Tab 补全**：锁定期整包拒绝（不是伪造空结果）；认证后恢复原版。
5. **远程 JDBC（MySQL/MariaDB/PostgreSQL/H2 网络）**未实机连接；真 TrueUUID 插件、代理 IP 头（proxy.mode）未实机；仅 SQLite 真服/WAL、H2 单测。MariaDB 仅 Unix socket 错误路径受 SLF4J 1.7 固定影响。
6. **BossBar**：本任务 raw meta 脚本仅对 vanilla `/bossbar` 的 viewer 状态做了锁定隐藏/认证恢复/logout 清除断言（见 5.4）；其它 mod 自建 `BossInfoServer` 不经 `CustomBossEvents` 的 bars 不在快照内（1.13.2 无集中 manager），属已知限制。
7. 服务器启动时若世界 spawn 位于未生成区块，首次加入会因区块生成导致 >3s 卡顿并偶发原版登录/设置包竞态；E2E 通过预热 spawn 区块规避；生产环境建议预生成 spawn 区块。
8. `docs/VERIFICATION.md` 中数字/文件均来自 scratch 实际日志；无虚构实机结果。

**1.13.2 Forge 环境稳定性观察（必须知悉 / residual risk）**：
- **Snooper 崩溃（2026-12-26 task-137 已根因并修复）**：`snooper-enabled=true` 默认配置在约 5 分钟（tickCounter % 6000 == 0）崩服的路径为 `Snooper.addMemoryStatsToSnooper` → `MinecraftServer.fillSnooper` → `PlayerList.getAvailablePlayerDat()` → `server.getWorld(OVERWORLD)` → `DimensionManager.getWorld` → `initWorld` → `IllegalArgumentException: Can not hotload overworld`（`crash-reports/crash-2026-12-26_05.00.36-server.txt`）。**根因不是 PlayerList 替换本身**：jar16 在 tick6000 正常调用 `getAvailablePlayerDat()` 成功并记录 `UniLogin Snooper-safe getAvailablePlayerDat ok (n=51)`；无 mod 控制服（稳定 spawn、未移动）7+ 分钟不崩；原崩溃前日志出现 `/setworldspawn -300` 后玩家登录 `Internal server error`（overworld 已不可热加载）。真正的唯一移除 overworld 的代码路径是 Forge 1.13.2 `ChunkProviderServer.func_73156_b`：loaded-chunk map 为空时调用 `DimensionManager.unloadWorld(world)`；`canUnloadWorld` 仅检查世界 chunk map/ticket 为空 + 无玩家 + `keepLoaded=false`，**不排除 OVERWORLD**；`DimensionManager.unloadWorlds` 随后 `close()` 并从 `forgeGetWorldMap()`（`server.worlds`）`remove` overworld；之后 `getWorld(OVERWORLD)` 就只能 `initWorld`（被 Validate 拒绝）。**修复**：`ForgeEvents.onServerStarting` 调 `DimensionManager.keepLoaded(DimensionType.OVERWORLD, true)`（overworld `canUnloadWorld=false`，不再排队卸载；启动日志 `UniLogin kept overworld loaded (Forge 1.13.2 overworld auto-unload guard)`）＋ `UniLoginPlayerList.getAvailablePlayerDat()` 覆写：`super` 成功返回真实数据，任何 Throwable 时记录 ERROR 并返回 `new String[0]`（Snooper 只用它取 `players_seen` 长度，不影响登录/存档）；`snooper-enabled=true` 默认配置可运行。**诚实说明**：后续专门尝试用 `setworldspawn 2000` + 玩家进入/离开 + 空闲复现“loaded-chunk map 清空→overworld 卸载”在观察窗口内未触发（tick6000/12000 `getAvailablePlayerDat` 均成功），故根因判定基于原崩溃栈 + Forge 字节码唯一路径 + 对照实验；修复对 Snooper 调用点做兜底，即使该状态再次出现也不会崩服（会留下 ERROR 日志）。
- **密集 RCON setblock 的 CME**：一次用 75 条快速 `setblock` 在玩家周围搭建平台时，`PlayerChunkMap.func_72693_b` 抛 `ConcurrentModificationException` 导致 tick world 崩服（`crash-reports/crash-2026-12-26_05.07.01-server.txt`）；改用 2 条 `/fill` 并留 0.9s 后，protect 连续 2 次 13/13（其中一次失败仅因测试脚本旧命令/死亡，非崩溃）。未在正常 raw full/command/meta/float/reminder/fallback 流程复现；如实记录为 1.13.2 Forge 测试环境稳定性观察，未定位到本 Mod 逻辑。
- 2026-12-26 起 `server.properties` 已恢复 `snooper-enabled=true`（默认），jar17 启动日志含 keepLoaded 守卫；`server-snooper-fix2.log` 为最新运行日志；`crash-reports/` 保留原 Snooper 与 CME 崩溃报告供追溯。

## 8. 显式 void 启动单条 WARN 检查

- 步骤：停止服务器 → 修改 `server-1132/config/unilogin/config.json` 的 `protocol.isolationMode="void"` → 启动 → 记录 `server-void.log` → 核对 WARN 行数、无 `unilogin:void` 维度注册/无 teleport 尝试 → 玩家加入后仍在 overworld SURVIVAL、title/actionbar 正常、tp 被拉回 → 恢复 `lockdown`。
- 结果：`PASS：启动日志恰好 **1 条** `UniLogin protocol.isolationMode=void is not supported on Minecraft 1.13.2 ... falling back to lockdown (Fail-Safe)`；0 条 `unilogin:void` 维度注册；raw 客户端（VoidCheck）仍收到 Challenge + title、guard 安装成功（`void-startup-check.txt`、`server-void.log`）。`（详见 `void-startup-check.txt`）。

## 9. 1.14.4-Forge 同源缺陷与 hotfix（跨分支报告）

> **task-137 更新（2026-12-26）**：以下 1.14.4 同源缺陷已由 task-137 在 `1.14.4-Forge` 修复（P0 事件安全、P1 锚点/重连/登录阶段防顶号、overworld keepLoaded）；本节保留为审计记录，实际修复与 E2E 见 `D:\Project\UniLogin-worktrees\1.14.4-Forge\docs\VERIFICATION.md` 与 `1.14.4-Forge` 新 HEAD。

本次任务写作用域仅为 `1.13.2-Forge`，**未改动 1.14.4-Forge worktree**；以下为对已交付 `1.14.4-Forge`（HEAD `957137b`）的同源审计结论，交给 lead 决定 hotfix：

1. **事件 @Cancelable 实测（1.14.4，`javap`/反射）**：`LivingSetAttackTargetEvent`、`PlayerInteractEvent` 基类/`LeftClickEmpty`/`RightClickEmpty`、`PlayerContainerEvent`(.Open/.Close)、`PlayerSleepInBedEvent` 均**非** `@Cancelable`；`ServerChatEvent`/`CommandEvent`/`AttackEntityEvent`/`LivingAttack|Hurt|DamageEvent`/`LivingEntityUseItemEvent.Start|Tick`/`BlockEvent.Break|EntityPlaceEvent`/`ItemTossEvent`/`EntityItemPickupEvent`/`EntityMountEvent`/`EntityTravelToDimensionEvent` 以及 `PlayerInteractEvent` 的 Left/RightClickBlock、RightClickItem、EntityInteract* 为 `@Cancelable`。
2. **`ForgeEvents.onTarget`**：对不可取消的 `LivingSetAttackTargetEvent` 调用 `cancel()`。1.14.4 EventBus 对不可取消事件抛 `UnsupportedOperationException`（实测），`ForgeEvents.cancel` 只 catch `UnsupportedOperationException` → **不会像 1.8.9 那样崩服**，但等于没有处理：僵尸仍把锁定玩家作为 attack target（伤害事件仍被取消，故保护未完全失效，但与「不选目标」口径不符）。建议照 1.13.2 改为清 `setAttackTarget(null)` + `setRevengeTarget(null)` + 清路径/周期扫描 + 日志，不调用 setCanceled。
3. **`ClientEvents.onLocalInteract`（客户端）**：锁定（`ClientState.interactionLocked()` 在 lockdown 也返回 true）时对任意 `PlayerInteractEvent` 直接 `event.setCanceled(true)`；左右键空气触发不可取消的 `LeftClickEmpty`/`RightClickEmpty` 时，1.14.4 EventBus 抛 `UnsupportedOperationException`，存在客户端异常/崩溃风险（与 1.16.5 真客户端发现同源，需真客户端确认；本代理未启动 1.14.4 客户端）。建议加 `isCancelable()` 保护（仅取消可取消子类），空点击只处理取消结果。
4. **`ForgeEvents.onContainerOpen` / `onSleep`**：对非 `@Cancelable` 的 `PlayerContainerEvent.Open` / `PlayerSleepInBedEvent` 调用 `cancel()`（异常被吞；`closeContainer` 与 `setResult(OTHER_PROBLEM)` 仍生效）。建议移除非法的 setCanceled 调用，保留正确保护方式。
5. **1.14.4 客户端重连状态**：`ClientEvents` 订阅 `ClientPlayerNetworkEvent.LoggedIn/LoggedOut` 调 `ClientState.reset()`，已覆盖同 JVM 重连；1.8.9 的 `helloSent` 残留问题不适用于 1.14.4。
6. 结论：1.14.4-Forge **未发现会立即崩服的 1.13.2/1.8.9 式 `setCanceled` 路径**（因 1.14.4 EventBus 抛 `UnsupportedOperationException` 且被 catch）；但存在 `LivingSetAttackTargetEvent` 目标未清与客户端 `onLocalInteract` 未做 `isCancelable()` 的真实缺陷/风险，建议 hotfix（或派新 task）。

## 10. 复现 E2E 命令（脚本在 `impl-1132-forge/client/`）

```powershell
# 服务器（scratch）：java -Xms1G -Xmx2G -jar forge-1.13.2-25.0.223.jar nogui  （工作目录 server-1132，mods/ 放唯一 jar）
node unilogin-e2e-1144.js --label=raw-full-1132 --port=25573 --user=<unique> --version=1.13.2
node command-e2e-1144.js --label=cmd-main-1132 --scenario=main --port=25573 --user=<unique>
node command-e2e-1144.js --label=cmd-fail3-1132 --scenario=fail3 --port=25573 --user=<unique>
node meta-e2e-1132.js --label=meta-1132 --port=25573 --rconPort=25583 --rconPassword=unilogin1132e2e --outDir=../results --logDir=../logs
node protect-e2e-1132.js --label=protect-1132 --port=25573 --rconPort=25583 --rconPassword=unilogin1132e2e --outDir=../results --logDir=../logs
node reminder-probe-1144.js
node fallback-e2e-1144.js
```


**task-164 真客户端补充（2026-12-26）**：legacy-client 用最终 jar（E3D5D595 / 6201b4f）复测首连修复 17/17 PASS、同连接 `/logout` GUI 重登 PASS、三错重连 GUI 登录 PASS、中文 `剩余尝试次数`→`剩余次数` PASS；hello zh 真客户端因 harness `-x downloadAssets` 的 LanguageManager 空而 UNVERIFIED（详见 §5.9）。zombie 30s/锚点/负坐标/meta/dup 等其余项目仍 UNVERIFIED（本轮时间盒）。
## 11. 2026-12-27 vanilla UI 风格 v2 pilot（原版风格统一；1.13.2-Forge）

用户明确“要求使用原版风格！”并确认 `scratch/ui-style-example-v2-vanilla/`（VANILLA_PILOT_BRIEF.md、v2-01..05 图）。此前 v1 深色/aurora 方案作废（WIP 已 stash，不回退）；本分支未保留 v1 皮肤代码。

- **代码**：`6125a5c`（vanilla-style UI pilot: GUI/HUD/chat）+ `ab634c0`（drawBackground(0) 原版 dirt 修复）；HEAD `ab634c05b5171ef0f4ca37e83a180fffcefc25ef`；clean build **76 tests / 20 classes / 0 fail**（70 + `VanillaUiStyleTest` 4 + `VanillaTitleTest` 2）；jar `UniLogin-1.0.0-1.13.2-Forge.jar` **27,488,229 B** SHA-256 `BFA27102249F1CA4F7EE936D0A2CEB1672E7B5872999703DADC7F4A3F53A34F7`。
- **GUI**：`GuiScreen.drawDefaultBackground()` + `drawBackground(0)` 原版 dirt；纯白 1x 非粗标题（带阴影）；白 label；原生 `GuiTextField` 黑框；20×20 原版灰眼按钮+红斜线；原生 `GuiButton` 灰按钮（主按钮 240 宽、次按钮按 `fontRenderer.getStringWidth+16` 实测：Switch to chat commands 158 / Disconnect 78 逻辑 px）；底部状态行（Register 仅 Time left；Login Time left · Attempts left；标签 #AAAAAA / 数字 #FFAA00 / 中点 #555555，非粗；默认 60s / 3）；error/rules 行不重叠；保留 Enter/Tab/Esc/Eye/校验/清空/rebuild 行为。新 `UiTheme` 纯布局/宽度策略。
- **HUD**：`ForgeBridge.gradientTitle` 改为整串 `[ Register ]`/`[ Login ]` 单色 **gold #FFAA00 + bold**（无 aurora 渐变）；10 语种 `unilogin.reminder.subtitle.*` / `actionbar` 去 `&l`（非粗）：subtitle `&b` 命令 / `&7` args，actionbar `&7` 标签 / `&6` 数字 / `&8` 中点；默认 60s/3。
- **Chat**：恢复原版前缀 `&8[&bUniLogin&8]&r `（灰括号+青）；legacy 色板（黄 guide、绿 command/success、红 error、灰 args、金数字、青 clickable；无 hex/渐变）；`ForgeBridge.chat` 对缺前缀的玩家消息自动补（不重复；console/log 不加）；en_us/zh_cn 六样例按 v2 图统一句式/标点；`error.invalid_password` 含 `{attempts}`（全语种 stub 已有）；10 语种同步色板/标点；clickable `[Window login]` 保留。
- **真客户端（1.13.2-Forge fgclient，JDK8，854×480）**：`first` 场景 **17/17 PASS**（新用户 VanillaPilotC；dirt 修正后重跑）：
  - GUI Register：`scratch/ui-style-pilot/1.13.2-Forge/v2b-e01_first_join_gui_register.png`；eye 切换 `v2b-e01b_...`；同连接 logout 重开 Login GUI `v2b-e03_...`、GUI 登录 `v2b-e04_...`。
  - HUD/chat（`retro` 场景，已含原版色板）：`scratch/client-e2e-legacy1132/fgclient/run/screenshots/a01..a07`（a01 gold title `[ Register ]` / 青色命令 / 灰参数；a05 错密 `[UniLogin] Incorrect password. 2 attempts left.` 前缀/金数字可见）。
  - 证据：`scratch/ui-style-pilot/1.13.2-Forge/client-v2b-first-854.log`（HARNESS_DONE tag=v2b-first-854 pass=17 fail=0）；旧 1280×720 未重拍（UNVERIFIED）；raw 本轮未重跑（服务端仅文案/字重变化，客户端/布局改动；原 raw 证据沿用）。
- **限制**：1.13.2 title 16 色原版色板（gold 单色，无渐变）；1280×720 截图未跑；`v2b-` 图已复制到 `scratch/ui-style-pilot/1.13.2-Forge/`。