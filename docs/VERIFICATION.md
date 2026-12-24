# UniLogin 1.21.1-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过的项在 §7 如实标注，不把构建成功、raw 客户端或 1.20.1 的真实客户端结果当作 1.21.1 真实客户端证明。
>
> 分支：`1.21.1-Fabric`（orphan，独立历史，无共同父提交）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 逐文件副本）
> 体验增补规范：`docs/UX_STANDARD.md`（分支内副本，逐字节复制自 `main@0dc4501`；2026-12-25 最新标准：actionbar + 默认 `void` 冻结 + 安全加固）
> 最终代码提交：`c4eee38`（task-97：`/logout` 重锁主动清除 Team/Scoreboard/BossBar 元数据；工作树即本记录 83-test 构建 `33656ba3…` 的来源）；前序：`20015da`/`13f2c7f`/`7f0fbb5`（task-84：actionbar/默认 void/安全）、`277b398` 初版 retrofit、`9ec7743`、`58c21be`/`4ff245f`/`dacddf2`；本记录随 task-97 文档提交
> 作者/提交者：`Codfish789 <codfish@codfish.top>`
> 产物：`build/libs/UniLogin-1.0.0-1.21.1-Fabric.jar`（唯一 Universal Jar，Java 21 / class major 65）

---

## 1. 构建环境与工具链

| 项 | 值 |
| --- | --- |
| OS | Windows（`D:\Project\UniLogin-worktrees\1.21.1-Fabric`） |
| 构建 JVM | `C:\Program Files\Java\jdk-21.0.12.1`（JDK 21.0.12.1；`JAVA_HOME` 显式指向） |
| Gradle | Wrapper `gradle-8.14.9-bin`（`gradle/wrapper/gradle-wrapper.properties`，wrapper jar 入库） |
| 插件 | Fabric Loom `1.9.2` |
| Minecraft | `1.21.1`；Yarn `1.21.1+build.3`（v2） |
| Loader / API | Fabric Loader `0.16.14`；Fabric API `0.116.19+1.21.1`（运行环境依赖，不内嵌） |
| 编译目标 | `options.release = 21`，toolchain 21 |
| 内嵌库（全部 flat 进主 jar 根） | sqlite-jdbc `3.46.1.3`、mysql-connector-j `8.0.33`、mariadb-java-client `3.3.3`、postgresql `42.7.3`、h2 `2.2.224`、HikariCP `5.1.0`、bcrypt `0.10.2`、bytes `1.5.0`。Fabric API/Minecraft/Loader 不内嵌。 |
| 运行环境（实测） | Fabric Loader 0.16.14 + Fabric API 0.116.19+1.21.1 + 本 jar（生产 dedi server，Java 21，offline-mode，flat 世界，端口 25791/RCON 25792） |

### 1.21.1 平台适配要点（累计）

- **网络**：Fabric 1.21.1 Networking API v1 的 `CustomPayload` + `PacketCodec`（`UniLoginPayload`，id `unilogin:auth`，payload body 直接是 wire = `[messageType u8] || appFrame("ULGN"|0x0001|type|fields)`，无长度前缀/额外 wrapper）；`PayloadTypeRegistry.playC2S()/playS2C()`、`ServerPlayNetworking.send(player, payload)`、`ClientPlayNetworking.send(payload)`。
- **命令保护**：同时拦截无签名 `onCommandExecution` 与 1.21.1 聊天会话签名命令 `onChatCommandSigned`；`onClientSettings` → `onClientOptions` + `packet.options().language()`。
- **Mixin 目标**：`PlayerManager.onPlayerConnect` 增加 `ConnectedClientData`；`ServerPlayNetworkHandler.onDisconnected` 参数为 `DisconnectionInfo`；`ClickableWidget` 渲染钩子为 `renderWidget`；`ServerConfigurationNetworkHandler.onReady` 承载 1.21.1 的重复登录检查 + `createPlayer`；`ServerLoginNetworkHandler.onHello/tickVerify`（`tickVerify → PlayerManager.disconnectDuplicateLogins`）；`ServerCommonNetworkHandler` 承载 `onPong`/`onResourcePackStatus`/`send`/`sendPacket`；`ClientPlayerEntity.tickMovement` 调用 `Input.tick(ZF)V`。
- **NBT / 物品**：`NbtIo.readCompound`、`ItemStack.encode(WrapperLookup)`、`ItemStack.fromNbt(lookup, tag).orElse(EMPTY)`；`Identifier.of`；`MinecraftServer.getRunDirectory()` 返回 `Path`；`Scoreboard.getObjectiveForSlot(ScoreboardDisplaySlot)`；`PlayerListS2CPacket.Entry.profileId()` 等。
- **数据维度**：`data/unilogin/dimension/void.json` + `dimension_type/void.json` 的 1.20.1 JSON 在 1.21.1 直接可用（纯 datapack，无 Java 注册/原版维度）；日志 `Found new data pack unilogin, loading it automatically`。
- **UI 文本**：1.21.1 `set_title_text`/`set_title_subtitle`/`set_title_time`/`clear_titles`/`action_bar` 包已实测；Text 为 NBT 组件（`translatable` + `with` 等），非 JSON 字符串。

### 本次 task-84 retrofit（2026-12-25 最新标准）1.21.1 专项适配

1. **actionbar**：`OverlayMessageS2CPacket` 每秒重发 `Time left: Ns · Attempts left: N`（`unilogin.reminder.actionbar`，10 语种 167 键）；subtitle 只留命令；`ReminderStyle.remainingAttemptsForDisplay` 用真实 `remainingAttempts`（Register/Login 初值 3，错密 3→2→1，踢出前 1）；`sendTitleActionbarRefresh` 只重发 overlay；错密后 `onAuthOutcome` 立即刷新；迟到 `ClientOptions`（语言）使 `onClientLocale` 比较有效 locale 后整组重发 title+subtitle+actionbar（en_us↔zh_cn 实测）；无 ClientHello/无 Mod 的 CHAT 路径同样进入 `sendPersistentTitleStart`。
2. **默认 void + 位置冻结**：`protocol.isolationMode` 默认/缺失/非法 → `void`（显式 `lockdown` 保留；`ConfigAndUtilTest`/`IsolationPolicyTest` 断言）；`IsolationPolicy.movementFrozen`/`movedBeyond(1e-4)`；`onMovePacket` 对位置变化**无 250ms 节流**立即 `requestTeleport` 回锚（look-only 保留视角并同步 anchor 朝向）；`ProtectionManager.enforceTick` 每 tick 拉回；服务端无 250ms 节流（raw73 连续 6 次移动全部立即 snap）。客户端 `ClientPlayerEntityMixin` 在 `tickMovement` 的 **HEAD + `Input.tick(ZF)V` 之后 + TAIL** 三处清零移动输入/速度（修复 1.20.1 真客户端发现的 HEAD-only 失效：vanilla `KeyboardInput.tick` 会按仍按下的键重新填充 input；1.21.1 字节码已核对 `tickMovement` 含 `invokevirtual Input.tick:(ZF)V`）。
3. **安全（对齐 1.20.1-Fabric task-76/81/82，1.21.1 包清单实查）**：
   - 1.21.1 反编译发现 `tickVerify → PlayerManager.disconnectDuplicateLogins(profile)` 会在登录校验阶段先踢旧会话（早于 configuration/onPlayerConnect），因此新增 `ServerLoginNetworkHandlerMixin` 在 `onHello` HEAD 用 `rejectDuplicateLoginIdentity(name, profileId)` 拦截同名（大小写不敏感）/同 UUID 的新连接（只断新连接，旧会话保留）；`ServerConfigurationNetworkHandlerMixin.onReady` HEAD 与 `PlayerManagerMixin.onPlayerConnect` HEAD 作为第二/三层。raw81 16/16（含精确同名、大小写变体、已认证旧会话、正常重连）。
   - 1.21.1 的 `onPong`/`onResourcePackStatus`/`sendPacket` 位于 `ServerCommonNetworkHandler`（非 `ServerPlayNetworkHandler`）；新增 `ServerCommonNetworkHandlerMixin`：`onPong`/`onResourcePackStatus` 对锁定 play 连接取消；**出站过滤注入在 `send(Packet, PacketCallbacks)`**（1.21.1 的 `ServerPlayerEntity.sendMessageToClient` 直接调 `send`，绕过 `sendPacket`；初版挂在 `sendPacket` 导致 join/leave 系统消息泄漏，已用 probe 复现并修复）。
   - 1.21.1 包名调整：`PlayPongC2SPacket`→`CommonPongC2SPacket`、`ClientSettingsC2SPacket`→`ClientOptionsC2SPacket`、`ScoreboardPlayerUpdateS2CPacket`→`ScoreboardScoreUpdateS2CPacket`+`ScoreboardScoreResetS2CPacket`；1.21.1 无 `PlayerSpawnS2CPacket`/`PlayPingS2CPacket`（从 pre-void/info 表移除）；新增 `ChatCommandSignedC2SPacket` 进 allow-list。`IsolationSecurityPolicy`：locked C2S deny 41 + allow 8（互斥、并集 49），pre-void S2C drop 50，locked info drop 11；`IsolationSecurityPolicyTest` 新增**反射校验**（每个策略名必须解析为真实 `net.minecraft.network.packet.*` 1.21.1 `Packet` 类，且旧名 `PlayerSpawnS2CPacket`/`PlayPingS2CPacket`/`PlayPongC2SPacket`/`ClientSettingsC2SPacket`/`ScoreboardPlayerUpdateS2CPacket` 在 1.21.1 不存在）。
   - **1.21.1 kick drain 顺序修复**：void 中无 ClientHello 的第 3 次错密原先在 `disconnect()` 里先 `restoreFromVoid` 再发 Disconnect 包 — 恢复主世界触发的 chunk 流 + 立即 close 使 raw 客户端 `ECONNRESET`、收不到 `kick_disconnect`（raw69 27/28）。改为**先 `networkHandler.disconnect(...)`（ClearTitle/空 overlay/Disconnect 先行）再在本 tick 内 `restoreFromVoid`**，playerdata 仍保存为主世界原锚点；`onPreDisconnectRestore` 在非 server 线程（Netty）时改为 `server.execute` 延后（消除 `IllegalStateException` 警告；重连救援兜底仍在）。修复后 raw69 28/28，踢出后重连 `logged in at (0.5,-60,-4.5)`（主世界锚点，未触发 stale void rescue）。

## 2. 实际执行的命令与结果

| 命令 | 结果 |
| --- | --- |
| `.\gradlew.bat clean build`（JDK21，`JAVA_HOME` 指向 jdk-21.0.12.1；直连参数见注） | **BUILD SUCCESSFUL**（2026-12-25 05:19:28）；`compileJava`、`processResources`、`jar`、`remapJar`、`test` 全通过；**83 tests / 13 suites / 0 failures / 0 errors / 0 skipped** |
| `.\gradlew.bat test` | **BUILD SUCCESSFUL**；83 tests 全过（见 §3） |
| 产物 | `build/libs/UniLogin-1.0.0-1.21.1-Fabric.jar`，**21,801,177 bytes**，sha256 `33656ba3ad664bea1eeba2dcd55ac2ad47ee77552eb0649d1b43f9795249f0c9`（构建输出不入库；relative to task-84 jar `4913e5c6…` only `UniLoginServer.clearScoreboardTeamBossBarForLocked` + relock 调用，+99 行） |
| 字节码 | `UniLoginFabric.class` `javap -verbose`：major **65**（Java 21） |
| JAR 形状 | `fabric.mod.json`（id `unilogin`、version `1.0.0`、`environment "*"`、depends fabricloader>=0.16.0 / minecraft ~1.21.1 / java>=21 / fabric-api、main+client entrypoints、2 个 mixin 配置 + `UniLogin-1.0.0-1.21.1-Fabric-refmap.json`）；**无 `net/minecraft/*`、无 `net/fabricmc/*`、无 Fabric API 类**；内嵌库 flat；`META-INF/LICENSE-UniLogin`；`assets/unilogin/{i18n,lang}` 各 10 语种（每语种 **167 键**：契约 162 + 4 title/subtitle/提醒旧键 + 1 actionbar）；`data/unilogin/{dimension,dimension_type}/void.json` |
| 测试结果 XML（`build/test-results/test/TEST-*.xml`） | `ProtocolVectorsTest` 9、`SecurityKATTest` 6、`NonceLedgerTest` 5、`ConfigAndUtilTest` 10、`DatabaseTest` 11、`I18nAuditApiTest` 8、`ApiSignatureTest` 4、`ClientResetPolicyTest` 4、`ClientViewPolicyTest` 7、`ReminderStyleTest` 6、`IsolationPolicyTest` 6、`IsolationSecurityPolicyTest` 4、`RestoreCodecTest` 3 → **83** |
| `Thread.sleep` / `LockSupport.park` 扫描（`src/main/java`） | 0 处（异步/超时/提醒全由 tick/线程池驱动；`Database.shutdown` 用带超时 wait/notify 排空） |
| `git` 状态 | 最终提交见文首（实现 + 文档）；`git status` 干净；已 push `origin/1.21.1-Fabric`；`LICENSE` 与 main 逐字节一致；`docs/UX_STANDARD.md` 与 `main@0dc4501` 逐字节一致（sha256 `274a229f…`） |

> 注：`~/.gradle/gradle.properties` 的 7897 代理不稳定；构建时用 `-Dhttps.proxyHost= -Dhttp.proxyHost= -Dhttps.nonProxyHosts=* -Dhttp.nonProxyHosts=*` 直连 Maven Central / maven.fabricmc.net；`git push` 经 `-c http.proxy=http://127.0.0.1:7897 -c https.proxy=http://127.0.0.1:7897` 成功。

## 3. 自动化测试覆盖（真实断言）

| 测试类 | 覆盖 |
| --- | --- |
| `core.protocol.ProtocolVectorsTest` (9) | 16 条 wire 向量逐字节往返（Challenge 389/390、AuthResult 多组、Kick、Error、ClientHello、ModeSwitch、AuthSubmit 354/355）；AuthSubmit KAT（RSA-OAEP-SHA-256 + 显式 MGF1-SHA-256 + AES-128-GCM + AAD）；RSA KAT（默认 MGF1-SHA1 必须失败）；篡改/重放/负向；未知判别/版本不符/截断/尾随/坏枚举/超长；RSA 1024 拒绝、294B SPKI |
| `core.security.SecurityKATTest` (6) | BCrypt-SHA256 KAT（`TestPass_123!@#` 规范存储串 80 字符）、cost 自读取/自动升级边界、错误/大小写/空格（不 trim）/空/NULL → MISMATCH/CORRUPT Fail-Closed；75 字符白名单策略；密码字符集/长度/弱口令/用户名相等；策略只用于设置新密码 |
| `core.protocol.NonceLedgerTest` (5) | 一次性消费/重放（REPLAYED 不扰动当前 nonce）、未知 nonce、TTL/认证截止、轮换、上限 64 |
| `core.config.ConfigAndUtilTest` (10) | 全部 RUNTIME 默认值；**task-84**：`protocol.isolationMode` 默认/missing/非法/非字符串→`void`+WARN、显式 `lockdown` 保留；`chatReminderIntervalSeconds` 默认 10（0–300、非法回退/告警）；`chatReminderDisplay` 默认 `title`（`chat`/大小写/trim/非法回退）；reload 生效；别名冲突/保留字、IP 归一化/CIDR/白名单清洗等 |
| `core.db.DatabaseTest` (11) | SQLite 四表 + meta/schema v1 + WAL；注册（OFFLINE/UNKNOWN/PREMIUM 自动建号）、唯一冲突、事务登录/会话签发/epoch、登出、失败计数与账号/IP 封禁、单 IP 注册上限、CHECK 约束、`pending_restore` 权威不覆盖/回填/乐观删除/FULL 同步路径、bindUuid/改名/改密竞态、并发 8 线程注册仅 1 成功、8×5 并发失败计数精确、purge、未纳管/过新 schema/关库 Fail-Closed、H2 后端冒烟等 |
| `core.I18nAuditApiTest` (8) | 10 语种每语种 **167 键**（162 契约 + 4 提醒 + 1 `unilogin.reminder.actionbar`）key 集合/占位符逐键一致；**subtitle 只含命令**（无 `{`/`&6`/`·`/`Use `、无秒数）；**actionbar 模板**含 `{seconds}`/`{attempts}`、`&6&l` 金色数字、`&7` 标签、`&8·`、无 `&b&l`/无 `UniLogin`；回退/覆写/坏 JSON；`&` 颜色与 legacy 展开；AuditLog 固定字段/脱敏/不泄密/SIZE 轮转/事件枚举严格化；API 初始化/事件顺序/异常隔离/SPI 校验 |
| `api.ApiSignatureTest` (4) | API 1.0.0 公共签名反射断言；无敏感 getter；不含 MC/加载器类型 |
| `core.client.ClientResetPolicyTest` (4) | 真实客户端 P0 回归：`shouldResetOnJoin` 真值表、FIFO 主线程任务顺序、`decideChallenge`（ACCEPT/ACCEPT_REAUTH/IGNORE） |
| `core.client.ClientViewPolicyTest` (7) | 标题只显示表单名（Register/Login/Set Password）；`Attempts left` 仅 LOGIN 且有真实服务端计数（0..254；0xFF/255/-1 隐藏；REGISTER 恒隐藏）；倒计时用 `authDeadline`（Challenge 轮换不重置、只可单调收紧）；Register 指引不含 `/login`；客户端锁仅在有保护服务器的认证中；默认 reminder 策略与默认 `title` |
| `core.client.ReminderStyleTest` (6) | **task-84**：常驻 title 仅 `title` 且 interval>0；渐变色跨度/夹取；倒计时向上取整/边界；timing 常量（fade 0/1000000/0、`ACTIONBAR_REFRESH_MS=1000`）；**`remainingAttemptsForDisplay`**（3/2/1/0/254→原值；0xFF/255/-1→隐藏）；`refreshTitleOnLocaleChange` 真值表（有效 locale 变化 && UNAUTHENTICATED && CHAT && titleShown && title 模式 && interval>0） |
| `core.isolation.IsolationPolicyTest` (6) | **默认 void**：`normalizeMode`/`isValidMode`（void/VOID/trim/空/非法→void；显式 lockdown 保留）；safeSpawn/inventoryBackup 开启时 `effectiveMode` 回退 lockdown；void 网格点确定性、512 格间距、边界、多 UUID 分散；`returnDimension` 永不接受 `unilogin:void`；**`movementFrozen`/`movedBeyond(1e-4)`**（lockdown 仅 anchored 冻结；void 需 isolationVoidActive；look-only 不触发） |
| `core.isolation.IsolationSecurityPolicyTest` (4) | pre-void S2C drop 覆盖全部世界数据且保留登录/UI（50 类）；locked C2S deny 41/allow 8（并集 49，互斥，含 `SpectatorTeleportC2SPacket`；`ClientOptionsC2SPacket`/`CommonPongC2SPacket`/`ChatCommandSignedC2SPacket` 1.21.1 语义）；locked info drop 11（Team/BossBar/Scoreboard*/Chat*/…）；**反射校验全部策略名 → 真实 1.21.1 `Packet` 类** + 已移除/改名旧类在 1.21.1 不存在 |
| `core.restore.RestoreCodecTest` (3) | gzip 上限/炸弹防护、sha256 校验、损坏/超长/格式拒绝（pending_restore 快照编解码） |

未做的自动化：真实客户端 GUI 自动化（见 §7）；raw socket 级集成由 §5 的 raw 客户端 E2E 承担。

## 4. 真实 Dedicated Server 环境

- 服务端目录（scratch，不入库）：`D:\Project\UniLogin-scratch\impl-1211-fabric\server`
- 安装：`fabric-installer-2.0.1.jar server -dir ... -mcversion 1.21.1 -loader 0.16.14 -downloadMinecraft`；`mods/` 仅 `UniLogin-1.0.0-1.21.1-Fabric.jar` + `fabric-api-0.116.19+1.21.1.jar`；`eula=true`；`online-mode=false`；`server-port=25791`；`rcon.port=25792`（本地一次性测试口令，不入库）；`level-type=minecraft\:flat`；`spawn-protection=0`；`enforce-secure-profile=false`。
- 启动：`java -Xms1G -Xmx2G -Dfile.encoding=UTF-8 -jar fabric-server-launch.jar nogui`（JDK 21.0.12.1）；日志：`[UniLogin] Fabric 1.21.1 initialized ... storage=SQLITE (ready)`、`Found new data pack unilogin, loading it automatically`、`[UniLogin] registered configured command aliases after server start`、`[UniLogin] isolationMode=void: unauthenticated players are isolated in unilogin:void (spectator, per-player spots)`、`Done (1.264s)!`；停止用 RCON `stop` 优雅退出。
- 生成配置（最终 jar，新配置默认）：`protocol.{authTimeoutSeconds:60, chatReminderIntervalSeconds:10, chatReminderDisplay:"title", isolationMode:"void"}`；`ui.defaultUiMode:"GUI"`；`registration.autoLoginOnRegister:true`；`auth.maxFailuresPerConnection:3`。测试中经 `unilogin reload` 临时改 `authTimeoutSeconds=10` / `chatReminderDisplay=chat` / `chatReminderIntervalSeconds=0` / `isolationMode=lockdown` 后均恢复默认；最终为默认 `void`。

## 5. 真实 Dedicated Server + raw 协议客户端 E2E（1.21.1 / protocol 767）

raw 客户端：`minecraft-protocol 1.68.0`（Node 24.21.0，`minecraft-data` 1.21.1）；脚本在 `D:\Project\UniLogin-scratch\impl-1211-fabric\client\`（scratch）；1.21.1 适配：`version:'1.21.1'`、configuration `ping`→`pong`、NBT 组件解析（含 `translatable`+`with`、空键文本）、1.21.1 `respawn/login` 的 `worldState.name/gamemode`、**chunk batch 确认**（`chunk_batch_received{chunksPerTick:9.0}`；1.21.1 服务端在客户端确认后才持续流式发送 `map_chunk`，raw76 初版未确认导致 0 块被误判，加入确认后正常收到 109 个 void chunk）。结论文件在 `...\results\`，日志在 `...\logs\`。

> 下列为 **task-97 最终 jar `33656ba3…`（代码 `c4eee38`）** 的 `run-final-suite3` 回归全套结果（fresh world/fresh users；默认 `void`/`title`/10s/60s，除非注明临时 fixture；逐项与 task-84 jar `4913e5c6…` 的 `run-final-suite2` 结果一致）；`raw97` 是 task-97 新增的**有状态**元数据清除探针（同一最终 jar，默认 void）：

| 场景 / 配置 | 结果 | 证据（`impl-1211-fabric\logs\t84-final3-*.out` + `results\`） |
| --- | --- | --- |
| **默认 void**：raw full（Challenge→Hello→ModeState/OpenGui→ModeSwitch→LOGIN unknown→REGISTER OK→LOGIN OK→wrong pw→OK；RSA-OAEP-SHA-256 + AES-128-GCM） | **23/23 PASS**（`t84c-void-*`，Challenge wireLen=370，`01554c474e000101…`） | `t84-final3-raw-full-default-void.out` |
| **默认 void**：无客户端聊天命令 main（无 ClientHello；/register /login /changepassword /logout /unilogin help /权限拒 /pre-auth 拦截 /单条 logout） | **26/26 PASS** | `t84-final3-command-main-default-void.out` |
| **默认 void**：连续 3 次错密 → KICK(25)（带 ClientHello） | **8/8 PASS**；KICK(25)=`05554c474e00010500190000000000000000` | `t84-final3-fail3-default-void.out` |
| **默认 void**：`authTimeoutSeconds=10`（reload）→ KICK(26) | **4/4 PASS**；KICK(26)=`05554c474e000105001a0000000000000000`，reason "Login timed out (10s)…" | `t84-final3-timeout10-default-void.out` |
| **默认 void**：raw69（无 hello/无 Mod）**actionbar + command-only subtitle**：初始 1 条短 guide；`[ Register ]` ≥5 色、fade 0/1000000/0；subtitle 精确 `/register <password> <confirm>`（无数字/`·`）；actionbar `Time left: Ns · Attempts left: N`（gray/gold/dark_gray，sec/attempts 金色粗体）；>24s 内 title/subtitle 各 1 次、无 clear、actionbar ≥21 次更新（≈1s，max gap≤1.5s）、秒数单调下降、attempts 恒 3；/register → ClearTitle+空 overlay+绿字、之后无残留；/logout → 单条+`[ Login ]`+`/login <password>`+actionbar `…Attempts 3` 并继续倒计时；错密 1→`Attempts left: 2`、错密 2→`Attempts left: 1`（title/subtitle 保持、快速刷新）；第 3 次错密 → **`kick_disconnect` 收到** + ClearTitle+空 overlay（2 次 clear/2 次空 overlay）、最后非空 actionbar attempts=1；重连 → `[ Login ]`/attempts 3；/login → clear+绿字 | **28/28 PASS**（修复 kick drain 顺序后；修复前 27/28，仅 `wrong_password_3_kicked` 因 ECONNRESET 失败） | `t84-final3-raw69-actionbar-default-void.out`、`raw69-t84-fix2.out`、`raw69-result-*.json` |
| **默认 void**：raw69-zh（`locale=zh_cn`；zh guide/title/subtitle/actionbar `剩余时间：Ns · 剩余次数：N`；错密/改语言迟到 ClientSettings 整组刷新；`/logout`→`[ 登录 ]`；`/login` 恢复） | **27/27 PASS** | `t84-final3-raw69-zh-locale-default-void.out` |
| **默认 void**：raw73 冻结（默认 void 自动 SPECTATOR + 网格；look-only 不 snap 且保留视角；位置包立即回锚无 250ms 节流；6 次连续移动全部 snap；大位移 snap；无 idle 校正刷屏；void 中 actionbar 每秒走；/register → 主世界原位置/gm0/clear/绿字；认证后可移动；/logout → 同 void 点冻结+`[ Login ]`；/login → 回移动后主世界位置；再次移动可持久） | **16/16 PASS** | `t84-final3-raw73-freeze-default-void.out` |
| **默认 void**：raw76 安全（join→void 前 `overworldChunksBeforeVoid=0, overworldSpawnsBeforeVoid=0, overworldPositionsBeforeVoid=0, overworldRespawnsBeforeVoid=0`；进入 void 后收到 109 个 void chunk；`SpectatorTeleport` 单次/30 连发被拦 → 0 chunk/0 spawn/0 position/0 respawn 泄漏、A 不被传送；abilities/query_block_nbt/query_entity_nbt/recipe_book/advancement_tab/pong/steer_boat/arm_animation 等 denied 探针无泄漏不踢；/register → 回主世界原锚点 gm0 clear 绿字；认证后移动允许；/logout → void 同锚点冻结 + `[ Login ]`；/login 回移动后位置；已注册玩家重连 0 overworld 泄漏 + 正常进 void） | **17/17 PASS** | `t84-final3-raw76-join-spectate-security.out` |
| **默认 void**：raw81 顶号/别名（锁定 void 精确同名新连接被拒且旧会话保持功能；大小写变体被拒；已认证旧会话同名新连接被拒且旧仍可移动；正常关闭后重连成功；`/l /cp /ul` 锁定态识别、`/reg` 注册、`/l` 登录、`/cp` 改密后新旧密码、`/ul` 认证非 OP；服务端启动后别名注册生效） | **16/16 PASS** | `t84-final3-raw81-dup-alias.out` |
| **默认 void**：raw82 他人信息/玩家列表（A 锁定：player_info 仅自身（无 B）；B 加入/离开无 player_info/join/leave 聊天泄漏；`/register` 后恢复完整 player list（含 B）；`/logout` 移除 B 且再锁后不显示新玩家信息/join；`/login` 再恢复） | **8/8 PASS** | `t84-final3-raw82-playerinfo-team-scoreboard-bossbar.out` |
| **默认 void**：`chatReminderDisplay=chat`（reload）raw38（无 title/subtitle/actionbar；每 10s 单行短 chat 含 `(Ns)`；/logout 单行后 `/login <password> (Ns)`；认证后停） | **13/13 PASS** | `t84-final3-raw38-chat-display.out` |
| **默认 void**：`chatReminderIntervalSeconds=0`（reload）raw0（仅 1 条初始 guide；无 title/subtitle/actionbar/周期 chat） | **4/4 PASS** | `t84-final3-interval0-no-title-actionbar.out` |
| **默认 void**：**raw97 有状态元数据探针**（task-97；`probe` 在 RCON 侧建立：team `t97t…` 红色+玩家 B、objective `t97o…` dummy+score B=7+sidebar、bossbar `t97…:bar` 红色+viewers `@a`；A=raw 无 Mod 无 hello）：① A 锁定初始/建元数据期间 **0** Team/Scoreboard/BossBar 包；② `/register` 认证后收到 team add(mode 0)、objective add(action 0)、sidebar display(pos 1, name=OBJ)、score(B,OBJ,value 7)、bossbar add(action 0, UUID 记录)；③ `/logout` 重锁收到 **team remove(mode 1)、`reset_score`(entity=B,obj=OBJ)、objective remove(action 1)、display clear(pos 1, name="")、boss_bar remove(action 1, 精确 UUID)**；④ 锁定期间 RCON `scoreboard players set B OBJ 9` + `bossbar set BAR color blue` + `team modify TEAM color blue` **无任何新元数据包**（计数不变）且旧模型已在客户端清空；⑤ `/login` 恢复 team/objective/display/score **value 9**/bossbar add（同 UUID）；⑥ 第二轮 `/logout` 再清、`/login` 再恢复（score=9）；⑦ 第三轮 `/logout` 再清 + 5 秒内 5 轮改分(20..24)/改色/改 team 仍 0 新包。服务端 viewers/teams/scores 全程未被移除（由后续 auth resync 恢复证明） | **10/10 PASS** | `raw97-final.out`、`raw97-1.out`、`results\raw97-result-*.json`、`logs\raw97-*.log` |
| **显式 `isolationMode=lockdown`**（reload，测后恢复 void）：raw full / command main / raw69 actionbar | **23/23 / 26/26 / 28/28 PASS**（旧 lockdown 无退化；raw69 在 lockdown 下 28/28，包括 KICK 25 后 `kick_disconnect`） | `t84-final3-lockdown-*.out` |

**安全修复的额外诊断证据（真实服务器）**
- **join/leave 系统消息泄漏（已修复）**：初版过滤器挂在 `sendPacket` 时，`probe-joinmsg-1211.js` 观测到锁定玩家 A 收到 `[multiplayer.player.joined JMB0UPQR]` / `[multiplayer.player.left JMB0UPQR]`（`GameMessageS2CPacket` 经 `ServerPlayerEntity.sendMessageToClient → networkHandler.send(...)` 绕过 `sendPacket`）；把过滤注入移到 `ServerCommonNetworkHandler.send(Packet, PacketCallbacks)` 后重跑：A 只收到 `[UniLogin] Not registered. Use /register <password> <confirm>`，无 join/leave 文本；raw82 仍 8/8。
- **kick drain 顺序**：修复前（先 restore 后 disconnect）raw69 在默认 void 的 `wrong_password_3_kicked` 得到 `{"ended":true,"kick":false}` + `EVENT error read ECONNRESET`（服务端日志已 `void isolation: returned to overworld`），lockdown 下 28/28 正常 → 确认为 void 专属的 chunk 流/关闭顺序问题；修复为“先 Disconnect 再同 tick restore”后 raw69 28/28，服务端日志 `T69F84C lost connection: Too many failed...` 后重连 `logged in ... at (0.5, -60.0, -4.5)`（主世界锚点），无 `return failed ... IllegalStateException` 警告（另将 `onPreDisconnectRestore` 的 Netty 线程调用改为 `server.execute` 延后）。
- **1.21.1 重复登录时序**：初版仅在 `onReady` 拦截时，raw81 观测到旧会话被 `multiplayer.disconnect.duplicate_login` 踢掉（`tickVerify → disconnectDuplicateLogins` 在登录校验阶段先执行）；新增 `onHello` HEAD 拦截（`rejectDuplicateLoginIdentity`）后 raw81 16/16，旧会话保留、新连接在登录成功前断开。
- **chunk batch 确认**：raw76 初版 `voidChunksAfter=0`（两份 1.21.1 服务端——本 Fabric 与 NeoForge 25801——对不发送 `chunk_batch_received` 的 raw 客户端都不发 `map_chunk`）；raw 客户端按 vanilla 行为在 `chunk_batch_finished` 后回 `chunk_batch_received{chunksPerTick:9.0}` 后收到 `map_chunk=109`（void），pre-void 仍为 0。
- **task-97 `/logout` 重锁元数据残留（新修复）**：task-84 的 outbound 过滤器只拦“新”Team/Scoreboard/BossBar 包；客户端在认证阶段已收到的 sidebar/team/bossbar 会残留到 `/logout` 之后。新增 `UniLoginServer.clearScoreboardTeamBossBarForLocked(player)`（在 `relockAfterLogout` 的 `hideOtherPlayersInList` 之后调用，`isolationListSyncBypass` 放行清除包）：对 `sb.getTeams()` → `TeamS2CPacket.updateRemovedTeam`；对 `sb.getObjectives()` 的每个 `ScoreboardEntry` → `new ScoreboardScoreResetS2CPacket(owner, objective.getName())` 后 `new ScoreboardObjectiveUpdateS2CPacket(objective, REMOVE_MODE)`；对 `ScoreboardDisplaySlot.values()`(19) → `new ScoreboardDisplayS2CPacket(slot, null)`；对 `server.getBossBarManager().getAll()` 中 `bar.getPlayers().contains(player)` 的 bar → `BossBarS2CPacket.remove(bar.getUuid())`（服务端 viewers/teams/scores 不变）。1.21.1 包名适配：1.20.1 的 `ScoreboardPlayerScore`/`ScoreboardPlayerUpdateS2CPacket(REMOVE)`/`getAllPlayerScores`/int display slot → `ScoreboardEntry`/`ScoreboardScoreResetS2CPacket`/`getScoreboardEntries`/`ScoreboardDisplaySlot` 枚举；`ScoreboardScoreResetS2CPacket(scoreHolderName, objectiveName)` 构造顺序经字节码核对。raw97 实测见 §5（10/10）；初始 locked 仍无 meta（raw97 ①、raw76/raw82）、auth 恢复（raw97 ②⑤⑥、raw82）、再 logout 再清（raw97 ③⑥⑦）。显式 lockdown 下该主动清除为空操作（`isVoidIsolationEnabled()` 为 false；lockdown 回归 23/23+26/26+28/28 通过）。

**跨加载器互通（前序证据 + 本轮说明）**
- 三加载器同 MC 1.21.1 共用 `wire = [messageType u8] || appFrame("ULGN"|0x0001|type|fields)`，Fabric `CustomPayload` id=`unilogin:auth` payload body 直接为 wire。实测 Challenge `01554c474e000101…`（wireLen 370）、ModeState/OpenGui/AuthResult/Kick 与 vectors 的 type/前缀一致。
- **Fabric 格式 raw → 1.21.1-Forge 生产服 23/23 PASS**（2026-12-24 03:44 CST，Forge 1.21.1-52.1.22 服 25821，jar `1f6ebd88…`；当时为 `4ff245f` 构建；Forge 服现停，本轮未重跑）。
- **Fabric 格式 raw 聊天命令 → 1.21.1-NeoForge 生产服 25/26 PASS**（2026-12-24 09:27 CST，NeoForge 21.1.268 服 25801，jar `4457BF3A…`，默认 lockdown/title/10s；唯一 FAIL 为预期 `no Challenge frame`：NeoForge 强配置阶段 modded channel negotiation 不向未协商客户端发 `unilogin:auth` payload；其余 25 项 guide/注册/登录/改密/登出/权限全过）。本轮默认 void/actionbar 改动未改变 wire；未在最终 jar 重跑跨加载器（NeoForge 服当前状态未复核）。
- **NeoForge 21.1 限制**：原始/原版/Fabric 客户端不完成其配置阶段 channel 协商时无法收发 `unilogin:auth` payload（Fragment "No Payload Setup"/"may not be sent"），仅聊天/命令路径可用；反向 NeoForge 客户端 → Fabric 服务端未测（payload body 相同）。

**历史/中间构建证据**
- `4ff245f`（jar `2f299b3e…`）：raw full 23/23、command main 26/26、fail3 8/8、timeout 4/4；Fabric raw→Forge 23/23；task18 pending_restore 实服 15/24（9 项 harness 适配问题，不计通过）。
- `58c21be`（jar `7fb67c24…`）：1.21.1 上一轮（默认 lockdown + 常驻 title/subtitle 含秒）；raw full 23/23、command 26/26、raw40 title 24/24、raw38 chat 13/13、interval0 3/3、raw43 void 22/22；真实客户端仅 `runClient` 启动 smoke（加载 mod + `[UniLogin] client GUI initialized`，无 GUI 截图）。
- `c207b2c4…`（task-84 中间）：完整 `run-final-suite` 默认 void：raw full 23/23、command 26/26、fail3 8/8、timeout 4/4、raw69 27/28（kick drain 问题，见上）、raw69-zh 27/27、raw73 16/16、raw76 17/17、raw81 16/16、raw82 8/8、chat 13/13、interval0 4/4、lockdown 23/23+26/26+28/28；最终 `4913e5c6…` 重跑全套均为 §5 表所列全 PASS。
- **task-97 最终 jar `33656ba3…`（代码 `c4eee38`）**：`raw97` 10/10；`run-final-suite3` 全套 = §5 表（raw full 23/23、command 26/26、fail3 8/8、timeout 4/4、raw69 28/28、raw69-zh 27/27、raw73 16/16、raw76 17/17、raw81 16/16、raw82 8/8、chat 13/13、interval0 4/4、lockdown 23/23+26/26+28/28）全 PASS。

## 6. 已实现功能对照（任务书 / 契约 / UX 标准）

- **账号与安全基线**：BCrypt-SHA256（cost 12、`$unilogin$bcrypt-sha256$12$…`、预哈希 SHA-256、自动升级）、75 字符白名单 6–64 策略（不 trim、惰性校验）、RSA-2048 OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM/一次性 nonce/重放/单在途/冷却、注册/登录/改密/登出/注销/管理员/别名/OP4 权限、账号+IP 临时封禁（默认账号开/IP关）、单 IP 注册上限、IP 免密默认关、代理 fail-closed、SQLite WAL+只读池+写队列+停服排空+Fail-Closed、多 JDBC 后端、审计脱敏、10 语种、API/事件、TrueUUID 反射、在线/LAN 默认。
- **pending_restore/safeSpawn/inventoryBackup**：已移植（`4ff245f`，按 1.21.1 NBT API 适配）；与 `void` 同时开启时按 `IsolationPolicy.effectiveMode` 回退 lockdown+WARN。
- **UX 标准（最新 2026-12-25）**：
  - GUI：Register/Login/Set Password 标题、20×20 眼睛按钮、`Time left`/`Attempts left`、854×480 布局、绿色确认、单行 logout/GUI 模式重开、Esc/弹窗防护（1.20.1 移植 + 1.21.1 `renderWidget`；未在 1.21.1 真客户端截图）。
  - 提醒：`chatReminderIntervalSeconds=10`/`chatReminderDisplay=title`；常驻彩色渐变 title `[ Register ]`/`[ Login ]`（fade 0/1000000/0）；**subtitle 只留命令**；**actionbar** 每秒 `Time left: Ns · Attempts left: N`（灰标签/金粗体数字；真实 attempts 3→2→1；Register/Login 均显示；无 Mod/no-hello 同样）；错密即时刷新；迟到 locale 整组刷新；认证/GUI/切 chat/interval=0/丢包踢出清 title+空 actionbar；`/logout` CHAT 重显；`display=chat` 单行短提醒 `(Ns)` 无 title/actionbar；`interval=0` 仅 1 条 guide。raw69/69-zh/73/38/0 实测。
  - 默认 void + 冻结：`isolationMode` 默认 `void`；纯 datapack `unilogin:void`；SPECTATOR；`onMovePacket` 无节流立即回锚 + look-only 保留 + tick 每 tick 拉回；客户端 `ClientPlayerEntityMixin` 在 `Input.tick` 后清移动输入（保留 look/GUI/聊天）；认证/登出/重连救援/`/login gui` 语义；显式 lockdown 兼容。raw73/76/81/82 实测。
  - 安全：C2S 白名单 8 / deny 41（含 `SpectatorTeleportC2SPacket`；1.21.1 反射校验真实包清单）；join→void 前 0 overworld chunk/spawn/position + void chunks 正常；同名/大小写顶号在登录 hello 拦截（旧会话保留；config/onPlayerConnect 二层）；player_info self-only、PlayerRemove 过滤、Team/BossBar/Scoreboard*/Chat*/ChatSuggestions/DeathMessage 等隐藏 + join/leave 系统消息抑制；认证恢复完整 player list/team/scoreboard/bossbar；**task-97：`/logout` 重锁时除隐藏新包外，还主动向该玩家发 team remove、逐条 score reset + objective remove、19 个 display 槽置空、其可见 CommandBossBar 的 `BossBarS2CPacket.remove(uuid)`（服务端状态/viewers 不变），清除包经 `isolationListSyncBypass` 放行；初始 locked 不收到 meta，auth resync 恢复，反复 logout/login 可重复**；别名服务端启动后注册；`send()` 统一过滤覆盖绕过 `sendPacket` 的路径。
- **与冻结基线的增补/偏差**：`protocol.isolationMode` 默认 `void`（新增默认）、`chatReminderIntervalSeconds`(10)、`chatReminderDisplay`(title)；`data/unilogin/{dimension,dimension_type}/void.json`；10 语种 167 键（+`unilogin.reminder.actionbar`，subtitle 4 键去秒）；1.21.1 新增 `ServerLoginNetworkHandlerMixin`/`ServerCommonNetworkHandlerMixin`/`ServerConfigurationNetworkHandlerMixin`/`ClientPlayerEntityMixin`；wire/Schema/API 不变。

## 7. 未验证项、已知限制与风险（如实声明）

1. **真实 Minecraft 1.21.1 客户端：UNVERIFIED（本轮未运行）**。GUI/眼睛/title 常驻彩色/actionbar 视觉、客户端本地移动输入锁 `ClientPlayerEntityMixin`（`Input.tick` 之后清零是否达到 WASD/jump/sneak/sprint 0 位移）、ghost 保护、void 画面/交互、Tab/Team/Scoreboard/BossBar 实际渲染（含 `/logout` 后客户端 HUD 不再显示 sidebar/team/bossbar 的**视觉**验收）均未在真实 1.21.1 客户端验收；task-97 的清除仅以 raw 有状态探针证明包级模型清空/恢复（见 §5 raw97 10/10）。静态核对：`ClientPlayerEntity.tickMovement` 在 1.21.1 字节码中确有 `Input.tick(ZF)V` 调用（javap），`Input` 字段与 `isSneaking/setSneaking/isSprinting/setSprinting` 编译通过；但 raw 测不出本地预测位移。1.20.1-Fabric 真客户端证据（含 task-87/task-91 修复过程）不能替代 1.21.1 实机。上一轮 `runClient` 仅验证了 dev 客户端可启动并初始化本模组（无 GUI 证据，CUA 审批不可用）。
2. **跨加载器**：默认 void/actionbar 改动后未在最终 jar 重跑 Forge/NeoForge 交叉；Fabric raw→Forge 23/23（旧构建、Forge 服已停）与 Fabric raw 聊天→NeoForge 25/26（旧构建、NeoForge 21.1.268）为前序证据；NeoForge 1.21.1 对 raw/原版/Fabric 的 `unilogin:auth` payload 仍有 negotiation 限制（仅聊天命令路径）；Forge/Neo 客户端→Fabric、真实客户端跨端未测。
3. **pending_restore/safeSpawn/inventoryBackup**：同上一轮——`44ca5e4` 移植 + 1.21.1 NBT 适配、57-test 阶段单测过；唯一 task18 raw 实服 E2E 15/24（9 项 harness：UTF-16 日志/未 OP）未重跑，**不计通过**；最终未复测；void 与它们的组合仅回退 lockdown 单测。
4. **void 崩服 stale playerdata 强杀救援**：1.21.1 未做 save-all+kill -9 实机；raw69 中第 3 次错密 kick 后重连已是主世界锚点（无需救援）；`onPreDisconnectRestore` 在 Netty 线程的延后处理避免 off-thread 异常，`refreshAnchor` 的 rescue 逻辑保留兜底（raw43 上一轮曾观测 `rescued ... from stale void playerdata`，本轮未重复验证）。
5. **raw 探针覆盖边界**：raw76 的 denied-C2S 探针覆盖代表集（abilities/query_block_nbt/query_entity_nbt/recipe_book/advancement_tab/pong/steer_boat/arm_animation + Spectate 单发/30 连发）；未逐个构造全部 41 个 deny 包（策略表反射校验 41 个类全部存在）。`send()` 过滤已覆盖 `sendMessageToClient` 与 `sendPacket` 路径；仍可能有直接 `connection.send(...)` 的非标准自定义路径（非 vanilla 玩家通道）。
6. **数据库/环境**：仅 SQLite 实机；MySQL/MariaDB/PostgreSQL 仅代码路径（H2 单测）；online-mode=true、TrueUUID、代理信任、LAN 未在 1.21.1 真机联调；`enforce-secure-profile=false` offline 服；真实在线客户端签名 `chat_command_signed` 路径未实机（raw 走无签名 `chat_command`；mixin 已加载）。
7. **高 ping/外部 `/tp`/末影珍珠/传送门**：raw73 覆盖普通位置包/大位移/视角；外部 `/tp`（命令非 OP 不允许）、末影珍珠/传送门在 spectator 下不可用 + tick 每 tick 拉回为纵深，但未逐个注入实测；真实客户端的本地预测/ghost 未验。
8. **i18n**：10 语种 167 键由测试校验键集/占位符/样式模板；仅 en_us 与 zh_cn 做了 raw 实际渲染验证，其余 8 语种未逐语种真机/人工审校。
9. **task-97 元数据清除边界**：raw97 用 vanilla `team`/`scoreboard`/`bossbar` 命令建立状态并验证 raw 客户端模型清空/恢复；BossBar 仅覆盖 `/bossbar`（CommandBossBar）viewer，不含自定义 mod 通过 `ServerBossBar`/直接 `BossBarS2CPacket` 广播的非命令 bar；Team/Scoreboard 清除为尽力而为（逐项 try/catch，单包失败不影响其余）；真实客户端对 team remove 后实体名牌/队伍颜色、scoreboard 清空及 bossbar 的渲染刷新未实机验；raw97 在默认 void 下运行；显式 lockdown 下该主动清除为空操作（lockdown 回归通过）。

## 8. 复现步骤（本地 scratch 路径，均不入库）

```powershell
$w='D:\Project\UniLogin-worktrees\1.21.1-Fabric'
$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'
& "$w\gradlew.bat" -p $w clean build "-Dhttps.proxyHost=" "-Dhttp.proxyHost=" "-Dhttps.nonProxyHosts=*" "-Dhttp.nonProxyHosts=*"
# 产物：$w\build\libs\UniLogin-1.0.0-1.21.1-Fabric.jar（sha256 33656ba3…，83 tests）
```

- 服务端：`D:\Project\UniLogin-scratch\impl-1211-fabric\server`（Fabric server launcher + libraries + mods；25791/RCON 25792）；raw 脚本在 `...\client\`；结果/日志 `...\results\`、`...\logs\`；task-84 全套回归 `run-final-suite3.ps1`（fresh world/fresh users；默认 void 全套 → chat/interval0 fixture → 显式 lockdown → 恢复默认）；task-97 有状态元数据探针：`node client\raw97-1211.js`（默认 void/RCON 25792；约 25s；需先启动 server）。
- fixture 配置：`server\config\unilogin\config.json`（当前为默认 void/title/10s/60s）；测试中经 RCON `unilogin reload` 改 `authTimeoutSeconds=10` / `chatReminderDisplay=chat` / `chatReminderIntervalSeconds=0` / `isolationMode=lockdown` 后恢复。诊断探针：`client\probe-joinmsg-1211.js`、`client\probe-chunks-1211.js`。
- 证据路径为外部 scratch（不随分支入库）；产物不入库。

## 9. 证据清单

- 构建：`scratch\1211f-t97-final-build.log`（task-97 最终 83-test）、`1211f-t84-final-build2.log`、`1211f-t84-build*.log`、`1211f-t84-*.log`
- 服务端：`scratch\impl-1211-fabric\server\logs\server-console.log`（最终 jar 启动、void/security 日志）、`server\config\unilogin\config.json`
- E2E（task-97 最终 jar `33656ba3…`）：`scratch\impl-1211-fabric\logs\t97-suite3.log`、`t84-final3-*.out`、`raw97-final.out`、`raw97-1.out`、`raw97-*.log`；结果 `results\raw97-result-*.json`、`results\t84c-void-*.json`、`results\command-t84c-*`、`results\t84c-lockdown-*`、`results\raw69-result-*.json`、`raw69-zh-*`、`raw73-*`、`raw76-*`、`raw81-*`、`raw82-*`、`raw38-chat-*`、`raw0-*`
- task-84 中间/最终：`logs\t84-final-suite.log`（jar `c207b2c4…`）、`logs\t84-final2-suite.log`（jar `4913e5c6…`）；`logs\raw69-t84-fix.out`/`raw69-t84-fix2.out`；`results\command-neoforge-from-fabric-*.json`（前序跨端）、`results\forge-from-fabric-*.json`（前序跨端）
- 脚本：`client\*.js`（task-97 新增 `raw97-1211.js`；`adapt-ux-1211.js`、`raw69-1211.js`、`raw69-zh-1211.js`、`raw73-1211.js`、`raw76-1211.js`、`raw81-1211.js`、`raw82-1211.js`、`raw38-1211.js`、`raw-interval0-1211.js`、`unilogin-e2e-1211.js`、`command-e2e-1211.js`、`command-e2e-1211-hello.js`、`probe-*.js`）
- 前序：`scratch\impl-1211-fabric\WIP-NOTES.md`、`wip-1211-fabric.patch`、`artifacts\UniLogin-1.0.0-1.21.1-Fabric-wip-2f299b3e.jar`
