# UniLogin 1.7.10-Forge 验证记录（VERIFICATION）

- 分支：`1.7.10-Forge`（orphan，origin `https://github.com/Codfish789/UniLogin.git`）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`（`docs/contracts/` 文件级复制；含 95845ea/406c08b 全部勘误：LOGIN 只验哈希、75 字符硬安全集、AR 允许集 `{0..8,10..24,27..29,33,36,37}`、明文 `28+L_user+L_pw`、reminder=0 仅禁用重复提醒）
- 验证日期：2026-12-23（Asia/Shanghai）；修订 2（20:33）：高优缺陷修复；修订 3（21:15）：只读连接池 `query_only=ON`；修订 4（2026-12-24 03:07）：P0 入服即 `Login timed out (120s)` 竞态修复（task-21）；**修订 5（2026-12-24 03:35）：task-25 真实客户端 A–E 缺陷修复（FoodStats 缺失方法导致每 tick NoSuchMethodError、GUI holding/防弹窗/重开、错密红字保留、聊天 prefix 彩色、同会话 accountId 回写）**。**修订 6（2026-12-24 09:1x）：task-45 统一 UX 标准核心（AuthMe 风 GUI/眼睛按钮/时间与次数下移、常驻彩色 title HUD + 每秒倒计时、10s 提醒 display 配置、聊天/登出短文案、未认证客户端本地封锁 + 服务端 block resync；`isolationMode=void` 未实现，fail-safe 保持 lockdown，见 §11）**。**修订 7（2026-12-24 10:38）：task-45 真实客户端复测全项 PASS 后的唯一偏差补丁 —— GUI 注册/登录成功也向该玩家发一行绿色确认（与聊天路径一致，仅成功；不破坏 GUI 关闭/REAUTH/静默 logout）**。**修订 7 补丁已由真实 1.7.10 客户端聚焦回归全项 PASS（legacy-client，2026-12-24 10:38–10:59 CST，`REPORT-FOLLOWUP-fab25615.md`）：GUI 注册/登录成功恰 1 行绿字、无绿字路径正确、聊天命令不重复、UXGUI 32 步 + UXCHAT 12 步 + protect 11 步 `checkFail=0`、tick error 0；task-45 完成。** **修订 8（2026-12-25 03:50）：task-83 安全/标准补丁 —— 负坐标 resync 旧 bug 修复（`shouldResyncBlock` 仅哨兵+Y 范围）；HUD actionbar retrofit（subtitle 仅命令+去秒、快捷栏上方 `Time left: Ns · Attempts left: N` 每秒/真实 attempts、167 键 10 语种 parity、迟到 C15 locale 刷新）；`isolationMode=void` 单条 WARN + fail-safe lockdown（不 Java 注册维度/不用原版维度等效、默认 lockdown、文档明示例外）；安全自查并修：guard 安装失败改 fail-closed、锁定玩家强制下坐骑、chat `/login` 错密轮换 Challenge 以同步真实 attempts；详见 §12**。**修订 9（2026-12-25 04:25）：task-88 HUD 视觉修正 —— actionbar 上移到原生 actionbar 参考位 `sh-59`（427×240→181，不再压 chat 末行/仍在快捷栏上方）；KICK/断开内部态清理（`GuiDisconnected` 时 `hudEnabled=false、challenge=null、kickPending=true`，`isLocallyLocked()=false`；新连接 `onNetworkConnected` 复位旧 kickPending）；66 tests；见 §12.7**。**修订 10（2026-12-25 04:42）：task-92 P0 安全回归修复 —— 删除 UUID `guardInstalled` 集合，改用 channel 绑定的 `GuardChannelRegistry`：每次 join/重连都按**当前连接 pipeline** 安装 `unilogin_guard`；旧 channel 的 guard 惰性化（只丢弃）；channelInactive/leave 条件清理；旧连接迟到 `PlayerLoggedOut` 不再关闭新同 UUID 会话；安装失败仍 fail-closed；新增 Netty `EmbeddedChannel` 重连安全探针 `GuardReconnectProbeTest`（3 tests）；69 tests；见 §13**。**修订 11（2026-12-25 05:18）：task-98 残留修复 —— 取消未认证 C08 时除 clicked 坐标外，按 face/side 计算并回发**相邻 placed 坐标**的真实 S23（face255 仅 clicked；合法 Y 0..255/非哨兵；负/正 X/Z 同规则；不误伤认证后放置）；并写入 task-83/88/92 真客户端证据（legacy-client `REPORT-TASK83-88-92.md`：核心全 PASS；唯一残留=raw C08 相邻 placed ghost → 本修订修复）；70 tests；见 §14 与 §13.3**。**修订 12（2026-12-25 05:36，docs-only）：写入 task-98 真客户端/raw 聚焦复测全项 PASS（legacy-client，jar `cb29624b`/HEAD `1f100b7`，`REPORT-TASK98.md`）：C08 双 ghost（clicked support + adjacent placed）两坐标均在 197ms/159ms 恢复 RCON 真值、无 ghost；protectneg 13 步/blockcheck/guardcheck×2/HUD 18 步全 PASS、tick error 0；非 UP face 仅单测覆盖。任务 task-83/88/92/98 全部完成（我方无产品代码变更，jar 仍 `cb29624b…`、70 tests）**。**修订 13（2026-12-26 04:24）：task-123 P0 同源崩溃审计/修复 —— 1.7.10 `LivingSetAttackTargetEvent` 经源码/javadoc 实查**非 @Cancelable**；`ForgeEvents.onTarget` 原 `setCanceled(true)` 在僵尸/骷髅等选锁定玩家为目标时必抛 `IllegalArgumentException: Attempted to cancel a uncancelable event` → ticking entity 崩服（与 1.8.9 task-122 同构）。改为清 mob 目标（`setAttackTarget(null)`/`setRevengeTarget(null)`，ThreadLocal 防递归）+ `LivingUpdateEvent` 每 tick 清扫已有 locked 目标（不 cancel 该事件）；认证后恢复 target/伤害；全部 setCanceled 事件审计矩阵 12 项均 @Cancelable + 新增 `ForgeEventCancelabilityTest`；顺带补全 kick→主菜单同 JVM 重连 `helloSent` 等客户端状态复位（`form/errorPh` + 测试）；73 tests；见 §15**。**修订 14（2026-12-26 05:38）：task-131 P1 重锁锚点悬空修复 —— 认证后受击击退中 `/logout` 时 `anchorY=posY` 悬空 → 客户端持续 air → vanilla `floating too long` ~8s 踢线；改为 `safeLockAnchorY` 向下扫描安全地面 Y（full solid 非液体 + 上方 2 格可通行；无地面回退 posY；地面 logout 原 Y 不变），并入 `SafeLockAnchorTest`（4）；anchor 捕获点审计（唯一 enforceProtection，initial/logout/respawn 全覆盖）；77 tests；见 §16**。当前产物与证据以下文修订 14 / §16 为准
- 所有结果均来自本机实际执行；未执行/未通过的项目明确列在最后，不虚报。

## 1. 构建与产物（实际执行）

环境：`JAVA_HOME=C:\Program Files\Java\jdk-25.0.4.1`，JDK 8 toolchain `C:\Program Files\Java\jdk1.8.0_503`，代理 `127.0.0.1:7897`（`gradle.properties` 中 http/https 均配置）。命令：

```powershell
cd D:\Project\UniLogin-worktrees\1.7.10-Forge
.\gradlew.bat clean build --console=plain
```

- **最终状态（2026-12-24 10:59）**：task-45（统一 UX 标准 + GUI 成功绿字补丁）已由真实 Java8 Forge 1.7.10 客户端全项回归 PASS（§11.6；证据 `client-e2e-legacy\REPORT-FOLLOWUP-fab25615.md`、`logs\ux2-run14/15/16-*`、`screenshots\ux2-run14-gui-green`(22 张)/`ux2-run15-chat-green`(9 张)/`ux2-run16-protect-green`(4 张)、`artifacts\UniLogin-1.0.0-1.7.10-Forge-fab25615.jar`）；**task-45 completed**。构建/测试/jar 以下表为准。
- **修订 8 最终状态（2026-12-25 03:50）**：task-83 已推送（负坐标 resync 修复、actionbar/HUD/i18n/late-locale、void 单条 WARN fail-safe、安全自查修复）；真实 Java8 dedicated smoke 两轮通过（默认配置 + `isolationMode=void` 单条 WARN）；真实客户端新轮（负坐标 ghost、actionbar/subtitle/late-locale）待 legacy-client 复测，见 §12.6。
- **修订 9 最终状态（2026-12-25 04:25）**：task-88（HUD actionbar 重叠修复 + KICK 内部态清理）已实现并推送；真实客户端 HUD 聚焦复测待 legacy-client（见 §12.7）。
- **修订 10 最终状态（2026-12-25 04:42）**：task-92 P0（同 UUID 重连丢失 inbound guard）已修复并推送；真实客户端重连安全探针（C07/C08/C02/C01 拦截+S23、RCON 真值、C15 zh→onClientLocale、认证后挖放）与 HUD/负坐标/locale 复测由 legacy-client 在本 jar 上执行（见 §13）。
- **最终状态（2026-12-25 05:36）**：task-83、task-88、task-92、task-98 全部 **completed**；task-98 真客户端/raw 聚焦复测全项 PASS（legacy-client，`REPORT-TASK98.md`：C08 双 ghost 两坐标 197ms/159ms 恢复真值、protectneg 13 步/blockcheck/guardcheck×2/HUD 18 步 `checkFail=0`、tick error 0）；唯一保留说明：C08 非 UP face（2..5）仅由 `GuardReconnectProbeTest` 单测覆盖，未单独真客户端实测。
- **修订 11 最终状态（2026-12-25 05:18）**：task-98（C08 相邻 placed 坐标 resync）已实现并推送；真实客户端聚焦复测已由 legacy-client 在本 jar 上完成 PASS（§14）。task-83/88/92 真客户端结果已补记（§13.3）。
- **修订 13 最终状态（2026-12-26 04:24）**：task-123 P0（onTarget 非法 cancel）已修复并推送；`difficulty=1` Java8 dedicated smoke 通过；真实默认难度僵尸/骷髅/铁傀儡近锁定玩家 30s+ 真客户端复测待 legacy-client（§15）。
- **修订 14 最终状态（2026-12-26 05:38）**：task-131（重锁锚点落地）已实现并推送；真实客户端“受击击退中 `/logout` 两轮 13s+ 不 floating kick”复测待 legacy-client（§16）。
结果（2026-12-26 05:35，修订 14 后）：`BUILD SUCCESSFUL in 47s`（含 77 tests）；`build/libs/` 只有：

| 文件 | 大小 | SHA-256 |
| --- | --- | --- |
| `UniLogin-1.0.0-1.7.10-Forge.jar` | 27,628,795 B | `4fd83b7dab4f08f31dd01cb718079f00009d9adeb74bb398ae3378287f1dca53` |
| `build/libs/` 其他文件 | 无 | — |

- `javap -verbose -cp build\libs\UniLogin-1.0.0-1.7.10-Forge.jar io.github.codfish789.unilogin.UniLoginMod`（JDK 8 javap）→ `major version: 52`。
- jar 共 7064 entries（修订 14 核对；新增匿名 IntPredicate 类等）；抽查包含：`io/github/codfish789/unilogin/UniLoginMod.class`、`api/**`、`client/**`、`server/**`、`assets/unilogin/i18n/<10 locales>.json`、`assets/unilogin/lang/<10 .lang>`、`assets/unilogin/sql/{sqlite,h2,mysql,postgresql}.sql`、`META-INF/LICENSE`、`META-INF/services/java.sql.Driver`、`org/sqlite/JDBC.class`、`org/slf4j/LoggerFactory.class`、`org/h2/Driver.class`。
- 未提交任何 `build/`、`.gradle/`、`run/`、`*.db`、`logs/`、`config/unilogin/` 或凭据；`.gitignore` 覆盖并要求项。
- 注：`build/devlibs/UniLogin-1.0.0-1.7.10-Forge-dev.jar` 是不交付的未 reobf 开发 jar，被 `build/` 忽略且不在 `build/libs/`。

## 2. 自动化测试（实际执行）

```powershell
.\gradlew.bat test --console=plain
```

结果：`BUILD SUCCESSFUL`，**77 tests, 0 failures, 0 skipped**（JUnit 4.13.2）。分项：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `BCryptSha256Test` | 9 | 契约 KAT（`TestPass_123!@#` → `$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.`）逐字符、固定盐重算、错误密码/未 trim、损坏/未知前缀 Fail-Closed、新随机盐、72 字节预哈希去截断、cost 10–14 范围 |
| `PasswordPolicyTest` | 12 | 6/64/128 边界、不出现在白名单的单个 ASCII 全部拒绝 + 引号/斜杠/反斜杠/空格/控制符/§/括号/分隔符/中文/Emoji/零宽、75 字符全接受、不 trim、忽略大小写同用户名、弱口令大小写、LOGIN 不做策略校验（lead 裁定）、配置白名单校验、输入不被修改 |
| `ProtocolVectorsTest` | 7 | 读取 `docs/contracts/protocol-vectors.json`：16 个向量 `wireHex`/`appFrameHex` 双口径逐字节往返一致、所有字段解码核对；RSA 公钥 DER/模数/指数/KAT；显式 OAEP-SHA-256/MGF1-SHA-256 解出 16B key；默认 MGF1-SHA-1 必须失败；AES-128-GCM KAT、AAD/密文/tag/IV/密钥篡改全部拒绝；AuthSubmit 355B 全帧解密为 KAT 明文（TestUser/TestPass_123!@#）；畸形帧（ctLen/rsaLen）→ `ERR_BAD_REQUEST` 且可读 clear requestId；未注册 discriminator 静默忽略；type/magic/version/trailing/truncated/oversize 行为 |
| `StorageTest` | 15 | 新库建 4 表并写 `schema_version=1`、重开幂等；用户名唯一（大小写）与 IP 注册限额/白名单；登录成功需 hash 复核 + 自动升级写入 + 改名 + 会话 epoch；失败窗口 5 次/10min 封禁 15min、到期惰性复位、窗口滚动；IP 维度独立计数/封禁（启用时）、成功登录不清 IP 计数；封禁账号拒绝登录（带剩余毫秒）；IP 会话字段签发/清空；UUID 绑定唯一/幂等/已绑定冲突；pending_restore 不覆盖已有行、account_id 回填、备份字节往返；purge 排除在线/生效封禁、清理关联恢复行、unregister 保留恢复行；过期 ip_bans 维护；H2 后端同 schema 建库/读写/重开；未纳管库/未来版本/非法版本 Fail-Closed 且不修改数据库；关闭后拒绝操作；DDL 拆分器引号/注释；`sqliteUrl` 使用 `transaction_mode=IMMEDIATE`；**只读池连接拒绝 INSERT 与 DELETE（`PRAGMA query_only=ON`）**；**并发读写**：4 写线程×15 次注册+失败计数（共 60）与 6 读线程×40 轮×3 查询并行于 4 连接只读池+单写线程，无 SQLITE_BUSY/超时，最终 `failedAttempts=60`，close→reopen 后数据保留 |
| `I18nAndConfigTest` | 7 | 10 内置语种存在、本组关键键均有且占位符集合与 en_us 一致、非英文确有翻译（zh/ja/de 抽查）；locale 归一化（`zh-CN`→`zh_cn`）、未知 locale 回退、缺键回退（`I18n.raw` key-wise fallback，本次测试发现并修复）、`[[label|/login gui]]` 可点击渲染与 hover、`guiButton` 为空时无裸占位、用户输入 `&`/`[[...]]` 不解析为格式/按钮、未知占位符保留、自定义覆写/新增 locale、title ≤128B；默认配置生成且 = 契约默认（120s/750ms/40ticks/30s/cost12/6–64/账号封禁开/IP 关/IP 会话关/3 单 IP/SQLITE 等）；非法值逐键回退、整对非法回退 6/64、未知键忽略、reload 原子应用热键、`storage.type` 在 reload 不生效并列入 `restartRequired`、损坏 JSON 保留旧配置且不回显值、不覆盖用户文件、`configVersion!=1` 回退默认；**不支持的 protection.inventoryBackup/safeSpawn/blindness 开启被拒绝**（回退 false + invalidKeys，不篡改用户文件） |；**修订 6 新增 `uxStandardConfigKeysNormaliseAndInvalidFallback`**（`chatReminderDisplay`/`isolationMode` 默认 title/lockdown；大小写+trim 归一化；reload 非法值保留旧值并报 invalidKeys；fresh 非法回退默认）以及 4 个 `unilogin.reminder.*` 键的 10 语种对齐、`guide.register` 不含 `/login`、logout 带可点击 `[Window login]` 断言；**修订 8** 新增 `allTenLocalesShare167KeyParityWithActionbarAndSecondlessSubtitles`：10 语种 key 集完全一致且为 167 键、`unilogin.reminder.actionbar` 存在且均含 `{seconds}`/`{attempts}`/`&7`/`&6&l`/`&8`、subtitle 全部无 `{seconds}`/`{attempts}`；en_us/zh_cn 精确文本 + `ReminderText.format` 渲染（`§7剩余时间：§6§l117 秒 §8· §7剩余次数：§6§l3`）；`.lang` 含 actionbar 键且 subtitle 无秒数
| `ApiTest` | 4 | 未初始化为异常/`getApiVersion` 可调；查询语义（在线/离线 UUID、大小写归一、`isRegistered` 主线程守卫、async）；监听器幂等/顺序/异常隔离；PreAuth 取消不可撤销且后续监听器不再调用；SPI id 校验/注册/注销/状态 `isPremium/isOffline` |
| `AuthSessionPrecheckTest` | 4 | **P0 回归**：新会话 authDeadline=0 且 precheck 未完成时下一 tick **不踢**；入服同步设 authDeadline=now+120s、graceDeadline=now+2000ms；precheck pending 时到入服 120s 仍正常 timeout；precheckDone 后 tick 正常/到期 timeout；exempt/AUTHENTICATED/closed 跳过、失败（closed）会话不 usable；`accountIdIsBoundAfterRegisterOrLoginOutcome`（新注册/登录后 `bindAccount` 回写 id，0 不清除已知 id） |
| `UxFlowPolicyTest` | 2 | **修订 7**：GUI（AuthSubmit）成功确认 key 选择策略纯函数（`submitSuccessChatKey`）：LOGIN→`login.success`、REGISTER 新账号→`register.success`、既有正版账号首次设密→`bindpassword.success`（与聊天命令成功路径同 key）；**修订 8 新增** `lateLocaleRefreshAppliesOnlyToLockedChatAfterPrecheck`（迟到 C15 locale 仅对 precheckDone+未认证+CHAT 生效） |
| `ResyncFilterTest` | 2 | **修订 8 新增（负坐标 resync 回归）**：`InboundGuard.shouldResyncBlock` 对负 X/Z（`-15,64,-107`、`-1,0,-1`、`-30000000,255,-29999999`、`-7,0,-9` 等）与正坐标均返回 true；哨兵 `Integer.MIN_VALUE`、C08 物品使用 `(-1,-1,-1)`、`y<0`、`y>=256` 返回 false；`y=0/255` 边界 true |
| `GuardReconnectProbeTest` | 4 | **修订 10 新增（task-92 P0 重连/guard 回归，raw packet-level 探针）**：真实 Netty 4.0.10 `EmbeddedChannel` + 生产 `GuardChannelRegistry`/`InboundGuard`。①同 UUID 连续 3 次断开→新 channel 重连，每次新 pipeline 都有 `unilogin_guard`；锁定时 C07(-15,64,-107)/C08(-2,70,-3) 不达 `packet_handler` 且调度 resync 坐标正确、C08 物品使用(-1,-1,-1) 不 resync、C01 `/login SecretPass!1` 只进 `onInboundChat` 不转发、C15 `zh_CN` 到 `onClientLocale` 且转发；②旧连接（未关闭）guard 惰性：旧通道 C07/C01 既不转发也不 resync/不路由聊天；旧通道迟到关闭不摘除新映射；新通道继续拦/回发；`locked=false`（已认证）C07 正常转发且不 resync；③同一 channel 重复 install 不重复加 handler；新 channel 必重新安装（不再信 UUID）；无 `packet_handler` 的坏 pipeline install=false 且不替换工作映射（fail-closed） ；**修订 11 新增** `cancelledC08ResyncsClickedAndFaceAdjacentPlacementCoordinates`：C08 六个 face 均 resync clicked+placed（1.7.10 EnumFacing 偏移：D(0,-1,0)/U(0,1,0)/N(0,0,-1)/S(0,0,1)/E(-1,0,0)/W(1,0,0)）、face255 clicked-only、(-1,-1,-1) 无 resync、未知 face clicked-only、Y=0/255 边界（越界只 clicked）、C07 仅目标、认证后 C08 转发无 resync；原三测期望同步更新（C08 face1 现同时 resync clicked 与相邻 placed） |
| `ForgeEventCancelabilityTest` | 2 | **修订 13 新增（task-123 全 setCanceled 审计）**：12 个被 cancel 的 Forge 事件（`PlayerInteractEvent/AttackEntityEvent/LivingAttackEvent/LivingHurtEvent/LivingFallEvent/EnderTeleportEvent/ItemTossEvent/EntityItemPickupEvent/PlayerDropsEvent/ServerChatEvent/CommandEvent/GuiOpenEvent`）必须 `@Cancelable`；`LivingSetAttackTargetEvent` 必须**非** `@Cancelable`、runtime `isCancelable()==false`、`setCanceled(true)` 必抛 `IllegalArgumentException`；`ForgeEvents.shouldClearTarget(locked,reentrant)` 策略（true,false→true；其余 false） |
| `SafeLockAnchorTest` | 4 | **修订 14 新增（task-131 安全落点扫描）**：`UniLoginRuntime.findSafeGroundY(startY,minY,ground,open)`——平地铁块地面 y=3、posY=4.0（start=4）→返回 3（anchorY=4.0，与旧 posY 相同）；空中 posY=7.6（start=7）→3→4.0；平台 y=7 优先返回 7（8.0）；站在实心块内且上方可通行会抬到其顶面；仅 1 格净空（y+2 被挡）/顶到天花板/无地面（void）→ `Integer.MIN_VALUE`（回退旧 posY）；startY 夹到 255、`start<min`/负 start→MIN、地面在 start 之上不采用 |
| `ReminderTextTest` | 3 | **修订 8 新增（actionbar 纯策略）**：**修订 9 更新**：`actionbarY(240)=181`/`actionbarY(360)=301`（原生参考位 `sh-59`；旧 206 压在 chat 末行）——`+10 <= sh-48` 不压聊天末行、`< sh-22` 仍在快捷栏上方、下限 8；`attemptsForDisplay` 真实 3→3/2→2/1→1、0→0、`0xFF`/负值/255→0、254→254；`format` 填 `{seconds}`/`{attempts}` 并转 `&`→`§`（en/zh 模板、负数钳 0、null 空）；subtitle 无 seconds/attempts 占位符 |
| `ClientDisconnectStateTest` | 2 | **修订 9 新增（task-88 KICK 内部态）**：`onDisconnectedScreen()` 后 `hudEnabled=false`、`challenge=null`、`kickPending=true`、`holding/guiOpen/guiShown=false`、`incompatible=false`、`mode=0`、pending/retry/error 清空、`isLocallyLocked()=false`；随后 `onNetworkConnected()`（新连接）清 `kickPending` 并恢复 `holding=true`，下一会话正常 ；**修订 13 新增** `kickThenMainMenuReconnectResetsHelloSentAndAllUiState`：模拟 kick 后 CHAT 状态（helloSent=true/mode=CHAT/hudEnabled=true/guiOpen=true/guiShown=true/incompatible=true/form=REGISTER/pending/retry/error/errorPh）→ `onDisconnectedScreen()` → `onNetworkConnected()`（FML ClientConnectedToServerEvent）→ 断言 `helloSent=false、kickPending=false、hudEnabled=false、challenge=null、mode=0、authenticated=false、incompatible=false、guiOpen/guiShown=false、pendingRequestId=0、retryUntil=0、errorKey=null、errorPh={}、form=FORM_LOGIN、holding=true、isLocallyLocked()=false` |

**修订 7 最终状态**：58 tests / 0 fail；真实 1.7.10 客户端聚焦回归全项 PASS（UXGUI 32 步、UXCHAT 12 步、protect 11 步、tick error 0；GUI 成功绿字恰 1 行、无绿字路径正确、聊天命令不重复）——详见 §11.6；task-45 completed。

补充说明：`loginSuccessPasswordUpgradeAndRename` 等测试曾断言错误（session_epoch 计数写错一次、初始测试预期被修正），最终代码行为与 SCHEMA 一致；无跳过/删除的守门断言。`ProtocolVectorsTest` 使用向量文件中的测试私钥（test-only，非生产）；`AuthSubmit` 完整 wire 与 `wireHex` 逐字节一致。

## 3. Dedicated Server 实机（Java 8，Forge 1.7.10-10.13.4.1614）

隔离副本：`D:\Project\UniLogin-scratch\impl-legacy-smoke\server-java8`（从 `scout-legacy\server-forge-1.7.10` 复制，仅放本分支 jar，`online-mode=false`，端口 25580）。运行：

```powershell
'stop' | & 'C:\Program Files\Java\jdk1.8.0_503\bin\java.exe' -Xms512M -Xmx1536M '-Dfile.encoding=UTF-8' ^
  -jar forge-1.7.10-10.13.4.1614-1.7.10-universal.jar nogui
```

实际结果（候选 jar `d292791`，27,599,029 B；最终 `clean build` 的 jar 仅多出测试/i18n 文件差异，重新冒烟记录见下方"最终提交前"）：

- `Forge Mod Loader has identified 5 mods to load`（Forge/FML/mcp/unilogin 等），无 `NoClassDefFoundError`/客户端类异常；
- `[UniLogin] UniLogin 1.0.0 pre-initialising ...` → `UniLogin network channel registered: unilogin:auth` → `UniLogin 1.0.0 initialised`；
- `UniLogin storage initialized: type=SQLITE schemaVersion=1 (fresh database)` → `UniLogin storage online (SQLITE)` → `UniLogin runtime initialized (config keys valid, 0 invalid; authTimeout=120s, storage=SQLITE)` → `UniLogin 1.0.0 server runtime ready`；
- `Done (0.925s)!`；`stop` 后 `UniLogin storage: WAL checkpoint complete (pages=0)` → `UniLogin runtime stopped` → 进程正常退出（exit 0）；
- 生成：`config/unilogin/config.json`（4360 B，与 RUNTIME §1.4 默认一致，仅 `authTimeoutSeconds=120`）、`config/unilogin/unilogin.db`（77824 B，WAL）。

实机踩坑并已修复（真实失败记录）：
1. `mcmod.info` 必须是 JSON 数组（FML 1.7.10 `MetadataCollection` 把根解析为 `modList`）；单对象导致 `NullPointerException`，Mod 被当成非 mod 文件 → 已改为数组 + `processResources` 展开 `"version":"1.0.0"`。
2. Forge `LaunchClassLoader` 对 mod jar 内 `org.slf4j` 类抛 `NoClassDefFoundError: org/slf4j/LoggerFactory`（sqlite-jdbc 3.46.1.3 需要 SLF4J）→ `Storage` 改为从最终 jar 的 URL（`ProtectionDomain` 的 `jar:file:...!/...` 解析出真实 jar）创建独立 `URLClassLoader`（parent=system 的 parent）加载 JDBC 驱动；此后 SQLite 正常打开。
3. 绿字 `Forge Version Check ... JsonSyntaxException` 为 Forge 1.7.10 自身 update-check 在本机代理环境的噪声，与本 Mod 无关。
4. 仅 `jar` 任务改名，未全局改 `AbstractArchiveTask`（避免 RFG 内部 mclauncher/recompiled jar 被改名导致 `runServer`/启动失败，见 scout-legacy report §3.6）。

## 4. 验收清单对照（FIRST_BATCH）

| 项 | 状态 | 证据/说明 |
| --- | --- | --- |
| A 构建/命名/字节码/唯一 jar | ✅ | §1（clean build、唯一文件、major 52） |
| A Dedicated Server 加载启动、无客户端类异常 | ✅（Java 8） | §3；Java 17/21/25 + lwjgl3ify/UniMixins 实机**未用最终 jar 复测**（scout-legacy 仅用 probe jar 验证过工具链） |
| A 单人/LAN/online-mode=true 自动豁免 | ⚠️ 代码实现，未实机 | 逻辑：`!dedicated && !lan.authEnabled` → EXEMPT；`online-mode && !enableInOnlineMode` → EXEMPT；LAN hostBypass |
| B 协议向量字节级 | ✅ 单测 | 16/16 向量 `wireHex`/`appFrameHex`；1.20.1 三加载器互通不在本分支 |
| B 无客户端聊天指引、/register /login | ⚠️ 代码实现，**未完成玩家级实机** | E2E raw 客户端卡在 Forge FML|HS 握手（Forge 服务器要求完成 FML 握手才进入 Play，非本 Mod 逻辑）；未能用真实 1.7.10 客户端实机验证。命令处理、状态机、协议 handler 已实现并有核心单测支撑，但玩家路径属"未验证" |
| B 双端 GUI / 切换 / 协议不兼容降级 | ⚠️ 代码实现，未实机 | `ClientRuntime`/`GuiUniLogin` 编译通过并打包；无真实客户端运行证据；协议不兼容服务端分支按 §6.12 实现（Hello version/FrameException 处理），未 E2E |
| B 加密/向量/nonce/防重放/冷却/在途锁 | ✅ 编解码/加密/向量；⚠️ 状态机仅代码审查 | `ProtocolVectorsTest`；nonce ledger/attemptToken/inFlight/冷却逻辑在 `UniLoginRuntime` 中实现，未做真实双端交互测试 |
| C 密码策略/BCrypt/自动升级 | ✅ 单测 | §2；BCrypt KAT 与策略测试 |
| C 注册/登录/改密/登出/注销/管理命令 | ⚠️ 代码实现，部分单测（DB 层） | 命令解析与命令处理已实现；聊天路径与管理员命令未实机执行 |
| C 单 IP 限额/白名单/CIDR | ✅ DB 层单测（白名单绕过）；⚠️ 命令/运行时未 E2E | `StorageTest`；CIDR 解析代码在 runtime（未单测） |
| C 失败踢出/超时/账号+IP 封禁/unban | ✅ DB 层封禁窗口单测；⚠️ 运行时踢出未 E2E | `StorageTest` + `FailureWindow` 逻辑（含于 StorageTest 流程） |
| D 未登录全维度保护 | ⚠️ 代码实现，**未实机** | Netty guard 入站包拦截（C01 聊天、C02/C07/C08/C09/C0A/C0B/C0C/C0E/C0F/C10–C13 丢弃）；Forge 事件（Interact/Attack/LivingAttack/LivingHurt/LivingFall/Target/EnderTeleport/ItemToss/Pickup/PlayerDrops）；tick 位置拉回、motion/fallDistance/fire/health/food/air/clearItemInUse/关闭非默认容器。无真实玩家验证；`allow-flight`/浮空计数以 tick 清零兜底（未直接访问 floatingTickCount），边界如实记录 |
| D 漏打 `/` 提示/密码不入聊天日志 | ⚠️ 设计+代码 | 入站 guard 对未认证 C01 全消费，不送原版；未做日志抓取实测（因无真实玩家连接） |
| D 防顶号/大小写 | ⚠️ 代码实现 | `onPlayerJoin` 检查同名在线并拒绝新连接；未实机 |
| D FakePlayer 豁免 | ⚠️ 仅非玩家不触发（`PlayerLoggedInEvent` 仅真实玩家）；未实机 GTNH 假人 | 非玩家实体不会创建 Session；无 GTNH 实机 |
| E SQLite WAL/busy_timeout/写串行/停服排空/checkpoint | ✅（单测+实机） | PRAGMA WAL 校验、单写线程、checkpoint(TRUNCATE) 日志；见 §2/§3 |
| E 四表 DDL/约束/幂等/schema Fail-Closed | ✅ SQLite+H2 单测 | DDL 直接取自契约（`assets/unilogin/sql/*.sql`）；MySQL/MariaDB/PostgreSQL DDL 已打包但**未连接真实库执行** |
| E pending_restore 关键写入 FULL | ✅ DB 层单测（FULL 切换在 `insertPendingRestore`）；⚠️ **运行时加入未认证流程未接入 pending_restore 快照/恢复**（`protection.inventoryBackup/safeSpawn` 默认 false；启用时当前不会实际暂存/传送——未实现，不声称支持） |
| E 远程库 | ❌ 仅编译/代码路径；H2 已测；MySQL/MariaDB/PostgreSQL 无真实服务器，未验证；连接池为单连接实现（非 Hikari 语义） |
| E 审计日志 | ⚠️ 实现（异步 JSONL/轮转/字段），无真实命令运行后的文件证据 | 审计调用已接入命令/注册/封禁/冲突等路径；时间有限未做实测日志抓取。入站命令不送原版日志已成为路径设计，但未用真实玩家抓 `latest.log` |
| E Fail-Closed | ✅ DB 层单测（未纳管/未来/非法版本/关闭）；⚠️ 运行时存储失败路径代码实现，未 E2E | 启动数据库失败：`tryOpenStorage` 捕获 Throwable → 记录 ERROR、`storage` 保持 null、每 1s→60s 退避重试；未认证路径遇 storage null 踢 `ERR_STORAGE_UNAVAILABLE`；`Storage.open` 失败不会放行 |
| F 10 语种/占位符/颜色/点击/回退 | ✅ 单测（结构+渲染）；❌ 真实客户端 GUI 显示未验证 | `I18nAndConfigTest`；**1.7.10 客户端 `.lang` 实际加载未验证**（无客户端实机） |
| F GUI 交互项 | ⚠️ 代码实现，未实机 | `GuiUniLogin` 实现模态/Esc 忽略/掩码切换/Tab/Enter/粘贴（GuiTextField 原生）/内联错误/倒计时/切换/断开/防弹窗；未在真实客户端点击验证 |
| G TrueUUID | ⚠️ 1.7.10 上游无 TrueUUID 构建：不虚构；提供 `PremiumVerifier` SPI + 反射软集成（`cn.alini.trueuuid.api.TrueuuidApi`）默认保守（`trustNonOfflineUuidAsPremium=false`） | SPI 注册/校验单测；启发式仅 UUIDv4 + 配置显式开启；`requireSignedTextures=true` 时无签名验证实现 → 按 fail-closed 不信任（未实现 Yggdrasil 签名校验）。未真实联调 TrueUUID |
| G GTNH 专项 | ❌ 完整 GTNH 2.9.3/真实高版本栈未测；已做 Java 8；Asm/Mixin 未使用；FakePlayer/容器/AE2/任务书弹窗未实机 | 如实标为未验证；无 Mixin/运行时 shade |
| H 仓库合规 | ✅ | 见 §5 |

## 5. Git / 仓库合规证据

- 分支 `1.7.10-Forge` 为 orphan（无共同父提交；本分支首次提交 `8c9ed29`，与 main 无共同历史；仅文件级复制契约，无 merge/rebase/cherry-pick）。
- `LICENSE` 与 main 文件一致（MITNC-1.0 原文）；`CONTRACT.md` 基线 `406c08b129661d6e4a100897a3e172309221819c`；`README.md`/`CONTRACT.md` 声明四版本 + Mod 版本 + 基线。
- 提交作者/提交者 `Codfish789 <codfish@codfish.top>`， Conventional Commits；`git status` 干净；无构建产物/数据库/日志/配置/凭据入库（`.gitignore` 覆盖 `build/ .gradle/ run/ eclipse/ *.db *.sqlite *.sqlite3 config/unilogin/ logs/ *.log *.jks *.p12 *.pem *.key` 等）。
- 已推送 `origin 1.7.10-Forge`（`git push -u origin 1.7.10-Forge`；如网络问题使用 `git -c http.proxy=http://127.0.0.1:7897`）。
- 未打发布 tag（由 lead 验收后打）。

## 6. 未验证项 / 已知偏离与限制（诚实清单）

1. **真实 1.7.10 客户端/玩家路径未实机验证**：raw 1.7.10 客户端无法完成 Forge `FML|HS` 握手（Forge 要求 FML 握手完成才进入 Play），因此 Challenge→ClientHello→REGISTER/LOGIN、聊天指引显示、GUI 显示/点击、`/login gui`、协议不兼容降级均未用真实客户端或完整 FML 客户端走通；由 scout-modern 的 E2E 尝试确认"卡在 FML 握手，不是本 Mod 协议 handler 报错"。本报告不宣称这些路径"已通过"。
2. **Storage 池化与持久性（修订 3：读池已实现；余项保留）**：
   - **已实现（修订 3）**：启动时在写连接/建库完成后创建 `readPoolSize = clamp(pool.maximumPoolSize - 1, 1, 4)` 个只读连接（默认 4）。SQLite 连接执行 `PRAGMA query_only=ON`、`busy_timeout=<配置>`、`foreign_keys=ON`、`wal_autocheckpoint=0`（纯 WAL 读，不在读连接触发 checkpoint）；H2/远程读连接调用 `setReadOnly(true)`（驱动提示，非强制隔离；H2/远程未实机验证）。独立有界读执行器 `UniLogin-Read-<n>`（线程数=只读连接数，队列 256，AbortPolicy）经 `LinkedBlockingQueue<Connection>` 借还连接；`callRead()` 的请求/等待超时统一用 `storage.pool.connectionTimeoutMs`。**全部公开读查询**（`findAccountByUsernameLower/ByUuid/ById`、`isRegistered`、`findIpBan`、`findPendingRestore`）走只读池；写事务内的读取仍走单写连接（事务一致性）。`StorageTest.readOnlyPoolConnectionsRejectWrites` 证明只读连接上 INSERT/DELETE 被 SQLite 拒绝；`concurrentReadsAndWritesUseSeparatePoolsAndDrainCleanly` 以 4 写线程×15 注册+失败计数 + 6 读线程×40 轮×3 查询并发跑通（无 SQLITE_BUSY，最终 `failedAttempts=60`，重开保留）。`close()` 顺序：先 `readExecutor.shutdown()` 等排空并关闭全部读连接 → 再排空写队列 → `wal_checkpoint(TRUNCATE)` → 关闭写连接（实测日志 `read pool ready: 4 read-only connection(s) (query_only=ON, busy_timeout=5000ms)` 与 `WAL checkpoint complete`）。单写连接 + 单写线程（`UniLogin-Write`）串行写，SQLite URL `?transaction_mode=IMMEDIATE` → `BEGIN IMMEDIATE`（20:28 两连接锁探针实测：A 开事务仅 SELECT 后 B `BEGIN IMMEDIATE` 得 `SQLITE_BUSY`；默认 deferred 不锁）。
   - **仍未实现/偏离**：远程后端无 Hikari 式连接池（`minimumIdle`/`idleTimeoutMs`/`maxLifetimeMs`/`keepaliveMs` 仅解析未使用；读连接数由 `maximumPoolSize-1` 固定、启动时建立、无空闲回收/保活）；MySQL/MariaDB/PostgreSQL 未连真实库（H2 只读池经单测读写路径通过）；H2 `SET WRITE_DELAY 0` 预检、远程库 `innodb_flush_log_at_trx_commit`/`synchronous_commit` 预检与“失败禁用破坏性步骤”未实现（相关 protection 可选开关已被拒绝，见第 3 条）；`pending_restore` FULL 切换已测。
3. **pending_restore / inventoryBackup / safeSpawn / blindness：运行时未实现；开启即被拒绝（不再静默无效）**：DB 层 upsert（SQLite FULL 切换、不覆盖已有行、account_id 回填、删除）已实现并单测，但 `onPlayerJoin`/认证成功流程**未接入**保存/恢复/删除状态机（无 NBT 背包序列化/恢复、无 backup_format/sha256 校验、无安全出生点）。修订 2 起：`ConfigManager.validate` 对 `protection.inventoryBackup.enabled=true`、`protection.safeSpawn.enabled=true`、`protection.blindness.enabled=true` **显式拒绝**：记 ERROR（NOT supported ... refused）、该键加入 `invalidKeys`、生效值回退为默认/旧值 false（启动与 `/unilogin reload` 同样适用），用户配置文件不被改写；`I18nAndConfigTest.unsupportedProtectionTogglesAreRejectedNotSilentlyIgnored` 覆盖。因此这三项打开时不会出现『开着却静默无效』的状态；若确需该能力，需后续实现状态机并移除拒绝。
4. **代理 / 真实 IP**：仅实现 `NONE`（socket 对端）语义 + 回环/可信代理名单判断；`BUNGEE`/`VELOCITY` 未实现。修订 2 起：`proxy.mode != NONE` 时启动/重载记 ERROR，并置 `proxyModeUnsupported=true` → `isIpConfirmed` 恒为 false（IP 会话/封禁/单 IP 限额全部禁用；Fail-Closed 回退 NONE 语义），不再按直连依据套用 IP 功能。`proxy.allowIp*`、`trustedProxies` 转发解析未实现；IP 维度默认关闭，本地回环连接永不确认，故相关路径未实机验证。
5. **在线模式/LAN/单人**：逻辑已写（`online-mode=true && !enableInOnlineMode` → EXEMPT；`!dedicated && !lan.authEnabled` → EXEMPT；LAN hostBypass 按 `getServerOwner`）；未实机测试；`auth.enableInOnlineMode=true` 时按强可信正版处理并自动建号，未实机。
6. **身份策略矩阵**：已实现主要分支（离线/已绑定撞车、`DENY_CONFLICT`、`REQUIRE_MIGRATION` 旧密码迁移、管理员 bind/migrate、强可信自动建号、`PREMIUM_AUTO_PASS/PREMIUM_OPTIONAL/REQUIRE_ALL`、首次设密、改名）；非强可信到达已绑定 `UNKNOWN/PREMIUM` 且无密码等边角与完全契约逐条对齐未做逐例自动化测试；启发式 `requireSignedTextures=true` 时无 Yggdrasil 签名验证 → 不信任（fail-closed，未实现校验器）。
7. **未登录保护 / C2S guard 覆盖面（修订 2 细化）**：未实机验证。Netty guard（pipeline 中 `packet_handler` 前）对锁定玩家：`C01PacketChatMessage` 全消费——非命令→`missingSlash` 本地提示（不广播不入原版日志），UniLogin 命令（根/别名 + `preAuthWhitelist`）交运行时，其余→`command_not_allowed`；丢弃：`C02PacketUseEntity`、`C07PacketPlayerDigging`、`C08PacketPlayerBlockPlacement`、`C09PacketHeldItemChange`、`C0APacketAnimation`、`C0BPacketEntityAction`、`C0CPacketInput`、`C0EPacketClickWindow`、`C0FPacketConfirmTransaction`、`C10PacketCreativeInventoryAction`、`C11PacketEnchantItem`、`C12PacketUpdateSign`、`C13PacketPlayerAbilities`。放行：`C00` keepalive、`C03–C06` 移动（靠 tick 锚点拉回+清零 motion/fallDistance）、`C0D` close window（由 tick 强制关闭非默认容器）、`C15` ClientSettings（读取语言刷新 locale）、`C16` ClientStatus、`C17` CustomPayload（FML 通道）、以及其余未列包。**未覆盖/限制**：1.7.10 无公开的 Tab 补全/Tab 请求事件——锁定玩家 C01 已全消费故不会由服务端处理补全，但客户端本地命令补全无法屏蔽（如实记录）；`EntityTargetEvent` 不存在，用 `LivingSetAttackTargetEvent`；未直接访问 `floatingTickCount`（用 `fallDistance=0` + 拉回兜底）；Forge 事件（Interact/Attack/LivingAttack/LivingHurt/LivingFall/Target/EnderTeleport/ItemToss/Pickup/PlayerDrops）与 tick 位置拉回/生命/饥饿/氧气/火焰/关闭非默认容器均未实机；GTNH 扩展容器/AE2/Baubles/ServerUtilities/BetterQuesting/NEI/Angelica/lwjgl3ify 未验证；无 Mixin。
8. **审计/日志脱敏**：入站 guard 设计使未认证聊天与全部 UniLogin 命令不进入原版聊天/命令日志；未做"执行命令后 grep latest.log/logs/unilogin-audit.log 找不到测试密码"的实机断言（无真实玩家连接）；`audit` 写入/轮转逻辑未做文件级自动化测试；`/unilogin info` 等管理员命令未实机执行。审计 JSONL 代码不含密码/哈希/盐；`detail` 仅安全元数据。
9. **命令**：管理员权限简化为 OP 布尔（`func_152596_g`）而非按 ops.json level 精确比较 `adminOpLevel` 与权限节点（`unilogin.admin.*` 无权限桥，未集成）；`forcelogin`/`purge`/`unban`/`binduuid`/`migrate`/`reload` 等未实机执行；`purge` 二次确认实现；命令方块来源仅以类名含 CommandBlock 过滤的意图未单独验证（`processConsoleCommand` 未加该过滤——**命令方块仍可能被当作 CONSOLE**，属未完成项）；控制台/RON 未实测。
10. **i18n**：10 语种 162 键完整、占位符一致、非英文由机器翻译（en_us/zh_cn 逐字来自 I18N_KEYS.md；其余 8 语种为自动翻译，语义可用但未经母语审校）；pt_br 两条 chat 键已人工修正；1.7.10 `.lang` 实际客户端加载/字体/中文宽度未实机；`key.unilogin.gui` 键未加入语言资源（仅当配置了非 NONE keybind 时在控制菜单可能显示原始键名）。
11. **客户端**：`ClientRuntime`/`GuiUniLogin` 未经客户端运行。修订 2：**已修** `ClientRuntime.submit` 对 LOGIN 的本地预检——登录只检查非空与 UTF-8 字节 ≤128（结构性上限），不再按当前 `minLength/maxLength/whitelistRegex/forbidUsername` 拒绝旧密码；策略预检（长度/白名单/同用户名/确认一致）仅在 REGISTER（含首次设密）本地做，最终仍以服务端为准。其余：GUI 防弹窗基于 `GuiOpenEvent` + 客户端 tick 重开（含 `GuiChat` 阻断）；`keybind` 仅 `Keyboard.getKeyIndex`，`key.unilogin.gui` 未在语言资源定义；无真实客户端运行证据。
12. **Java 17/21/25 + GTNH 栈**：未用最终 jar 复测；scout-legacy 已证明 Forge 1.7.10 + lwjgl3ify 3.1.2 + UniMixins 0.3.2 在 JDK 17/21/25/26 可加载 probe Mod（非最终 jar）；完整 GTNH 2.9.3 未安装测试。
13. **H2**：单测用 H2 2.1.214 通过（DDL/读写/重开）；未做 `SET WRITE_DELAY 0` 预检/失败禁用恢复步骤（SCHEMA §9.3）与 FULL 语义验证。远程库 DDL（MySQL 8.0.16+/MariaDB 10.6+/PG 12+）仅打包未实跑；MySQL/MariaDB/PG 驱动仅隔离加载路径编译通过。
14. **其他**：`protocol.maxInboundMessageBytes` 未作为可配键实现（硬上限 4096；PROTOCOL 提到的该键不在默认配置 JSON 中，按契约硬上限执行）；`audit.maxFileSizeMb`/轮转无单测；`threads.*` 在 reload 保持旧值并报 `restartRequired`（随 storage 组）实现；`commands.aliases` 动态重载对玩家聊天拦截即时生效，但已注册到服务端命令管理器的根名/别名不会重注册（仅控制台 canonical 根；玩家别名由 guard 拦截，因此仍热生效）；`/unilogin help` 仅输出 `cmd.help` 文本；`unilogin.error.*` 中部分本地错误（如 `invalid_argument`）文案直接使用；缺失 `commands.preAuthWhitelist` 的完整命令根解析边界（按首个 token 小写匹配）；`online-mode` 强制启用下的全流程未测。
15. **未实现/未验证项不声称通过**：FIRST_BATCH 中 B 聊天/GUI 实机、C 命令实机、D 全维度实机、E 审计 grep、F GUI 显示、G GTNH/TrueUUID 实机均为未通过/未验证；仅 A 构建、部分 B/C/E/F 单测、H 仓库合规为已实测通过。lead 可据此决定是否打 tag。

## 7. 最终提交前复测

最终提交（含 README/CONTRACT/VERIFICATION 与 50 tests）已再次执行 `./gradlew clean build` 并用最终 jar 重跑 Java 8 dedicated server 冒烟；结果与最终 jar SHA-256 记录如下（若与 §1 不同以最新提交准）。

- 修订 2 最终 `clean build`：`BUILD SUCCESSFUL`（1m52s），**50 tests**，jar 27,599,996 B / SHA-256 `34cadb23ecfb18c82d3c3b0c24fd650d045402e85f3533ce0f2e21134c4d3816`（见 §1）。
- 修订 2 最终 jar Java 8 冒烟（20:32，`D:\Project\UniLogin-scratch\impl-legacy-smoke\server-java8`，日志 `D:\Project\UniLogin-scratch\impl-legacy-smoke\server-java8-final2.log`）：`Done (6.818s)!`；`UniLogin 1.0.0 pre-initialising` → `network channel registered: unilogin:auth` → `1.0.0 initialised` → `storage initialized: type=SQLITE schemaVersion=1 (fresh database)` → `storage online (SQLITE)` → `runtime initialized (config keys valid, 0 invalid; authTimeout=120s, storage=SQLITE)` → `server runtime ready` → 收到 `stop` → `WAL checkpoint complete (pages=0)` → `runtime stopped` → 正常存档退出；重新生成 `config/unilogin/config.json` 4360B、`unilogin.db` 77824B；无客户端类加载异常/无 ERROR（除 Forge 自带 update-check 噪声）。
- 说明：修订 2 改动（BEGIN IMMEDIATE/超时/不支持项拒绝/代理 fail-closed/客户端 LOGIN 预检）已进入本次 clean build；每次重建请以 `sha256sum build/libs/UniLogin-1.0.0-1.7.10-Forge.jar` 核对。

**独立复验（verifier B，21:0x）**：verifier 用 `git archive HEAD`（fe58883）在独立目录 clean build：`BUILD SUCCESSFUL`（2m16），**50 tests / 0 failures** — 分项实测 `ApiTest=4, BCryptSha256Test=9, PasswordPolicyTest=12, StorageTest=13, I18nAndConfigTest=5, ProtocolVectorsTest=7`（合计 50；本文件此前把 I18nAndConfigTest 误记为 7，已于 21:xx 勘误为 5）。其独立构建 jar 为 27,600,246 B / SHA-256 `0d3294ed…`（因 `git archive` 资源行尾 CRLF 与 worktree jar 字节不同，非可复现性缺陷）；其独立 Java 8 dedicated server：`Done (2.080s)`、`unilogin help` 正常、`unilogin reload` 审计 SUCCESS、`unilogin info Developer` 审计 DENIED/ERR_TARGET_NOT_FOUND、干净 stop/exit 0；DB `writeVersion=2/readVersion=2`（WAL）、四表+schema_version=1、audit JSONL 正常。真实客户端 E2E 仍为 UNVERIFIED（raw 客户端卡 Forge FML|HS，非本 Mod 报错）；只读连接池/query_only 仍未实现，作为已披露契约偏离待 lead 裁定。

## 8. 修订 3（只读连接池）验证追加（21:14–21:15，实际执行）

- 代码：`Storage` 新增只读连接池/读执行器（见 §6.2 已实现项）；`findAccount*`/`isRegistered`/`findIpBan`/`findPendingRestore` 全部改走 `callRead`；`close()` 先排空/关闭只读池再排空写队列并 checkpoint。新增测试：`StorageTest.readOnlyPoolConnectionsRejectWrites`、`StorageTest.concurrentReadsAndWritesUseSeparatePoolsAndDrainCleanly`（StorageTest 13→15）。
- `./gradlew clean build`（21:14）：`BUILD SUCCESSFUL in 37s`，**52 tests, 0 failures**（Api 4 + BCrypt 9 + Policy 12 + ProtocolVectors 7 + Storage 15 + I18nAndConfig 5 = 52）。
- 最终产物：`build/libs/UniLogin-1.0.0-1.7.10-Forge.jar` 27,604,719 B，SHA-256 `40ee1ed5a8da70d87fbcbc998c3876db598457d9e6844fcd8e57baca8a4e7c27`，7056 entries，`UniLoginMod`/`Storage` 均 major 52；`build/libs/` 唯一文件。
- 最终 jar Java 8 dedicated server 冒烟（21:15，隔离副本，日志 `D:\Project\UniLogin-scratch\impl-legacy-smoke\server-java8-final3.log`）：`Done (0.881s)!` → `storage initialized: type=SQLITE schemaVersion=1 (fresh database)` → **`storage read pool ready: 4 read-only connection(s) (query_only=ON, busy_timeout=5000ms)`** → `storage online (SQLITE)` → `runtime initialized (0 invalid; authTimeout=120s)` → `server runtime ready` → stop → `WAL checkpoint complete (pages=0)` → `runtime stopped`，正常退出。
- 测试实测摘要：只读连接上 `INSERT`/`DELETE` 均抛 SQLException（`query_only=ON` 生效），正常 SELECT 可读；4 写线程×15 次注册+失败计数与 6 读线程×40 轮×3 查询并发无异常，最终账号 `failedAttempts=60` 精确、60 个新账号均可读，close→reopen 后仍一致；H2 后端在只读池接入后 `h2BackendWorksWithSameSchema` 仍 PASS。

## 9. 修订 4（2026-12-24 03:07）：P0 真实客户端入服即超时 — 根因、修复与回归

**现象（legacy-client 真实 1.7.10 客户端，jar 40ee1ed5…）**：客户端经 FML|HS 成功入服，同一秒被服务端踢 `Login timed out (120s). Please reconnect and log in.`；日志 `Client protocol version 2` → `modded connection established` → `LegacyE2E joined the game` → `lost connection`；无 Challenge/ClientHello/AuthSubmit。

**根因**：`onPlayerJoin` 先把新 `AuthSession` 放入 `sessions`（`authDeadline` 默认 0），随后才提交异步 precheck；`onServerTick` 先 `drainMainQueue` 再对所有非 AUTHENTICATED 会话调用 `tickLocked`，其第一句 `if (now >= s.authDeadline) timeoutKick(s)` 在 `authDeadline==0` 时必真；`authDeadline` 只在 precheck 结束后的 `applyPrecheck` 中赋值。首次入服/冷 JIT/只读池读取使 precheck 偶尔晚于下一 tick → 立即 ERR_IDLE_TIMEOUT 踢出。

**修复（task-21）**：
1. `onPlayerJoin` 在 `sessions.put` **之前**调用 `initJoinDeadlines(s, now, cfg)` 同步设置 `authDeadline = now + authTimeoutSeconds*1000`（1.7.10 默认 120s）与 `graceDeadline = now + noClientGraceTicks*50`。
2. `AuthSession` 新增 `volatile boolean precheckDone`（仅主线程 `applyPrecheck` 开头置 true）、`lockedTickEligible()`、`precheckTimedOut(now)`；`lockedTickAction(s, now)` 纯函数：`closed/exempt/AUTHENTICATED → skip`；precheck 未完成 → 只有 `now >= 入服 deadline` 才 timeout，否则 skip（**不再运行 tickLocked 的 deadline/轮换/宽限/保护逻辑**）；precheck 完成后按 `now >= authDeadline` 正常 timeout/tick。
3. `applyPrecheck` **保留入服时 authDeadline**（仅当 `<=0` 兜底），不再把超时窗口从 precheck 完成时刻重新起算；若 precheck 已耗完整个窗口则立即 `timeoutKick`（Fail-Closed）。`tickLocked` 首行增加 `!lockedTickEligible()` 防御返回。
4. precheck 未完成期间的早到输入：`onWire` 忽略全部帧；`onInboundChat` 丢弃输入（不广播/不写日志/不提示）；`onFallbackCommand` 忽略；`onClientLocale` 仅记录语言安全。precheck 完成前不可能进入 `handleAuthSubmit`/命令/注册写入。
5. `onPlayerJoin` 的 precheck 提交改为显式 try/catch：`authPool.execute` 拒绝（队列饱和）→ `precheckDone=true; kick(ERR_SERVER_BUSY)`，避免留下“precheck 永不完成且永不超时”的悬挂会话；正常 precheck 的 `KICK_*` 失败分支在 `precheckDone=true` 后 `kick`（closed+移除），仍 Fail-Closed。
6. 同类路径复查：`/logout` 重锁在 `doLogout` 同步设 `authDeadline = now + timeout` 后才异步生成密钥/Challenge（无 0 deadline 窗口）；`onPlayerJoin` 的 EXEMPT 路径从不进 `tickLocked`；`applyPrecheck` 的 AUTO_LOGIN/首次设密等分支沿用入服 deadline（同受 precheck 完成前 skip 保护）；只有 `onPlayerJoin` 创建 `AuthSession`（`grep new AuthSession` 已核对）。
7. 回归测试 `AuthSessionPrecheckTest`（3 tests，见 §2）：`pendingPrecheckIsNeverKickedByZeroDeadline`（直接编码旧 bug：deadline=0 + precheck pending 下 tick 决策为 skip，不 kick；precheck 卡到入服 120s 仍 timeout）、`afterPrecheckNormalLockedTickAndTimeoutApply`、`exemptAuthenticatedAndClosedSessionsAreSkippedAndFailClosed`。总测试 52→**55**（Storage 15 不变）。

**修订 4 重新验证（2026-12-24 03:07，实际执行）**：
- `./gradlew clean build`：`BUILD SUCCESSFUL in 32s`，**55 tests, 0 failures**：Api 4 + BCrypt 9 + Policy 12 + ProtocolVectors 7 + Storage 15 + I18nAndConfig 5 + AuthSessionPrecheck 3。
- 产物：`build/libs/UniLogin-1.0.0-1.7.10-Forge.jar` 27,605,297 B，SHA-256 `ae506d9e33c1d426b1511224c97d71cd01b4bf03bda8090e73fedfacaf2e84f1`，7056 entries，major 52，`build/libs/` 唯一文件。
- Java 8 dedicated server 冒烟（隔离副本，日志 `D:\Project\UniLogin-scratch\impl-legacy-smoke\server-java8-final4.log`）：`Done (0.921s)!` → `storage initialized: type=SQLITE schemaVersion=1` → `storage read pool ready: 4 read-only connection(s) (query_only=ON, busy_timeout=5000ms)` → `storage online` → `runtime initialized (0 invalid; authTimeout=120s)` → `runtime ready` → stop → `WAL checkpoint complete (pages=0)` → `runtime stopped`；正常退出。
- 真实客户端复测由 legacy-client 用本 SHA 进行（入服→Challenge→聊天指引→/register→/login→/logout→/changepassword→GUI/切换）；结果另行记录/以 legacy-client 报告为准，本节不预称通过。

## 10. 修订 5（2026-12-24 03:35）：task-25 真实客户端 A–E 缺陷修复

**背景**：真实 1.7.10 Forge 客户端已能入服并跑通 GUI/聊天主流程（legacy-client run4/run5），但暴露 5 项缺陷。以下为本分支实际修复与验证。

**A（P0）每 tick `tick error for a locked player (NoSuchMethodError)`**
- 根因（已实测定位）：`enforceProtection` 的 hungerLock 调用 `p.getFoodStats().setFoodLevel(20)` / `setFoodSaturationLevel(20f)`；RFG 编译期 MCP 源有这两个方法，但 **Forge 1.7.10 实际 runtime 的 `net.minecraft.util.FoodStats` 没有它们**（SRG `func_75114_a(I)V` / `func_75119_b(F)V` 在 `notch-srg` 有映射、真实 jar 无对应方法）。修复：新增启动自检 `verifyRuntimeApi()` 用反射逐个解析保护路径 12 个 SRG 方法；本地 Java 8 server 实测日志 `UniLogin runtime API missing: net.minecraft.util.FoodStats.func_75114_a(I)V`、`func_75119_b(F)V`（证据 `impl-legacy-smoke\server-java8-selfcheck.log`），其余 11 个存在。hungerLock 改用真实存在的 `FoodStats.addStats(20, 1.0F)`（`func_75122_a(IF)V`：`food=min(20+food,20)=20`、`saturation=min(sat+20*1.0*2,20)=20`）。修复后自检日志：`runtime API self-check passed (12 protection methods resolved)`（`impl-legacy-smoke\server-java8-final5.log`）。同时 `onServerTick` 的 catch 改为 `LOG.error("UniLogin tick error for a locked player ({})", t.toString(), t)` 输出完整 stack，便于后续定位。1.7.10 无 `FoodStats.setFoodLevel/setFoodSaturationLevel`，后续不要再用。
**B（P1）首次入服 holding=false → 防弹窗失效**
- `ClientRuntime` 新增 `guiShown`（仅 `openGui()` 真正显示 GUI 后置 true）；`handleChallenge` 无条件 `holding=true`（含首次入服，不只是重锁）；`ModeState(GUI, guiOpen=1)` 与 `OpenGui` 置 `holding=true`；`shouldHoldGui` 要求 `holding && guiShown && guiOpen && mode==GUI && challenge!=null && !authenticated && ...`；`markAuthenticated/switchToChat/disconnect/KICK/ModeState(guiOpen=0/CHAT)/markIncompatible` 清零 `holding/guiShown`。`GuiOpenEvent` 取消非放行屏 + 客户端 tick 强制 `GuiUniLogin.reopen()` 均生效；Esc 仍忽略；`GuiDisconnected/GuiErrorScreen/GuiMemoryErrorScreen` 放行。
**C 错误密码内联红字被立即清除**
- `handleChallenge` 对同 episode 的 Challenge 轮换（`!wasAuthenticated`，如失败后 rotate、TTL/nonce 轮换）不再清 `errorKey/errorPh/retryUntil` 与 `pendingRequestId` 之外的错误状态（仅 `wasAuthenticated` 重锁时清）；`GuiUniLogin.keyTyped` 在玩家实际编辑输入后调用 `ClientRuntime.clearError()`。错密 AuthResult 的 "Incorrect password." 保留到新 Challenge 之后及玩家再次输入。
**D 聊天 `{prefix}` 显示字面 `&8[&bUniLogin&8]&r`**
- 根因：`sendChat` 把 `i18n.raw("unilogin.chat.prefix")` 放入 placeholders，`I18n.substitute` 的 `escape()` 把受信 prefix 的 `&` 格式码转义为字面。修复：`I18n.substitute` 对 `{prefix}` 特判——始终取字典中受信 `unilogin.chat.prefix` 模板直接拼接（随后由解析器转 span），不再 escape；其他 placeholder（含用户输入）仍 escape。测试断言：`plain` 不含 `&8`、含 `[UniLogin]`、`UniLogin` span 为 `aqua`。
**E 同会话注册/登录后 `/changepassword` 返回 `ERR_NOT_REGISTERED`**
- 根因：`AuthSession.accountId` 仅在 `applyPrecheck` 赋值；新注册/命令登录/自动登录成功后未回写，`s.accountId` 仍为 0；`performSelfPasswordChange`（以及 `/unregister`、`doLogout` 的 DB 更新）用 id 0 查库 → null → ERR_NOT_REGISTERED。修复：`AuthOutcome` 新增 `accountId`；`runLoginTask`（命中 acct）、`runRegisterTask`（首次设密 acct.id / 新建 created.id）、`startAutoLogin`（after.id）填充；`applySubmitOutcome/applyCommandLoginOutcome/applyCommandRegisterOutcome/applyAutoOutcome` 统一 `s.bindAccount(out.accountId)`（>0 才写并置 `accountExists=true`，0 不覆盖已知 id）。新增测试 `accountIdIsBoundAfterRegisterOrLoginOutcome`。
**审计核对**：RUNTIME §8 事件枚举无“登录成功/失败”事件（仅 ADMIN_CMD/TEMP_BAN/UNBAN/IDENTITY_CONFLICT/MIGRATION/PREMIUM_RENAME/PASSWORD_CHANGE/LOGOUT/REGISTER/RESTORE_FAILURE/SCHEMA_FAILURE）；legacy-client 观察到的“错密/成功登录不写审计”不属契约要求，未新增事件。

**修订 5 验证（2026-12-24 03:35，实际执行）**：
- `./gradlew clean build`：`BUILD SUCCESSFUL in 37s`，**56 tests, 0 failures**（Api 4 + BCrypt 9 + Policy 12 + ProtocolVectors 7 + Storage 15 + I18nAndConfig 5 + AuthSessionPrecheck 4 = 56）。
- 产物：`build/libs/UniLogin-1.0.0-1.7.10-Forge.jar` 27,606,980 B，SHA-256 `0e7b9f2118c7325edc4da940f3e1eb4b8c0e2479e22f2dc58d6ccfa7224b8e46`，7056 entries，major 52，`build/libs/` 唯一文件。
- Java 8 dedicated server 冒烟（隔离副本，日志 `D:\Project\UniLogin-scratch\impl-legacy-smoke\server-java8-final5.log`）：`Done (1.192s)!` → storage initialized → read pool 4 → storage online → **`runtime API self-check passed (12 protection methods resolved)`** → runtime initialized → runtime ready → stop → WAL checkpoint → runtime stopped；无 missing/method 错误。
- **真实客户端复测（legacy-client，jar `0e7b9f21…` / `55f7d45`，2026-12-24 03:4x）——A–E 全部实测 PASS**（证据：`D:\Project\UniLogin-scratch\client-e2e-legacy\REPORT.md`、`logs\run6-gui-pass*`、`logs\run7-chat-pass*`、`screenshots\run6-gui-full\`、`screenshots\run7-chat-full\`）：
  - **Run6 GUI（LegacyE2E，fresh SQLite）**：入服 0 tick error（启动日志 `runtime API self-check passed (12 protection methods resolved)`）→ GuiUniLogin 弹出（holding=true）→ Esc 忽略 → harness 强开 GuiInventory **被拦 blocked=true、screen 仍 GuiUniLogin**（B）→ 确认不一致本地红字/清空 → GUI 注册成功（audit REGISTER）→ /logout → GUI 登录 → **错误密码 error_visible=true、errKey=unilogin.error.invalid_password、attempts 3→2、红字 "Incorrect password." 保留**（C）→ 正确密码登录 → /logout → 点 switch → **彩色 `[UniLogin]` 聊天指引**（D）→ 聊天 `/login` 成功 → /logout → 切聊天 → `/login gui` → GUI 重开（holding=true）→ GUI 登录成功；0 tick errors、密码无泄漏。
  - **Run7 聊天（LegacyChat，fresh SQLite）**：持久化 CHAT 直接聊天模式 → 彩色 `[UniLogin]` 指引 → 聊天 `/register` 成功（audit REGISTER）→ /logout → GUI → 切聊天 → `/login` 成功 → **`/changepassword` 成功**（"Password changed. All previous sessions have been revoked."；audit PASSWORD_CHANGE SUCCESS）（E）→ /logout → 切聊天 → 新密码 `/login` 成功（NEW_PASSWORD_LOGIN_AUTHENTICATED）→ SCENARIO_CHAT_COMPLETE；0 tick errors。
  - 说明：legacy-client 首轮用本 jar 时其 scratch 客户端源码仍是旧快照（22:43），同步本分支 `src/main/java/io` 与 resources 重新编译后上述全部通过；属测试端快照问题，非产品缺陷。
  - 仍未验证（legacy-client REPORT §5 与本文件 §6 保留）：`/unregister`（默认 disabled）、Disconnect/Show password 按钮、纯 4 mod 无 harness 的最终 jar 重跑、reobf 客户端 jar production-style 安装、GTNH 完整栈、远程 DB、TrueUUID 实机等。

## 11. 修订 6（2026-12-24 09:0x）：统一 UX 标准（task-45，`docs/UX_STANDARD.md`）

依据 main `docs/UX_STANDARD.md`（2026-12-24 新增增补规范，不改 Spec 1.0/Protocol 1/Schema 1/API 1.0.0 线缆/库表主契约；副本见本分支 `docs/UX_STANDARD.md`）。**阶段交付：§11.1–11.4 已实现并构建验证；§11.5 `isolationMode=void` 未实现（如实标注 UNVERIFIED，默认 lockdown 保持）**。真实客户端复测由 legacy-client 用本 sha 进行，结果另行记录；本节只写实际已执行的构建/测试/本地 server 证据与明确偏差。

### 11.1 新增/调整配置（`config/unilogin/config.json` → `protocol`）
| 键 | 默认 | 行为 |
| --- | --- | --- |
| `chatReminderIntervalSeconds` | `10` | 既有键保持默认 10；`0` 关闭周期提醒（初始 guide 仍发）。 |
| `chatReminderDisplay` | `title` | `title` / `chat`（trim + 大小写不敏感，归一化小写存储）。非法值：回退上一生效值（reload）或默认 `title`（首次加载），加入 `invalidKeys` + WARN。 |
| `isolationMode` | `lockdown` | `lockdown` / `void`（trim + 大小写不敏感）。非法值同上回退。**`void` 本阶段未实现**，见 §11.5。 |

- `UniLoginConfig.Protocol` 新增字段；`ConfigManager.validate` 逐键归一化/回退；生成配置含 `"chatReminderIntervalSeconds": 10, "chatReminderDisplay": "title", "isolationMode": "lockdown"`（本地 Java8 smoke 实读 `server-java8-ux-final.log` 同目录 config）。
- 测试 `I18nAndConfigTest.uxStandardConfigKeysNormaliseAndInvalidFallback`：默认；`"  ChAt "`→`chat`、`" VOID "`→`void`；reload 非法 `bogus`/`teleport` 保留旧值 `chat`/`void` 并报 invalidKeys；fresh 非法回退 `title`/`lockdown`。

### 11.2 登录 GUI（`client/GuiUniLogin.java` 重写）
- 标题：仅表单名 `Register` / `Login`（同步 Fabric 的 10 语种 `unilogin.gui.title.login/register/setPassword`）；**不再显示** "UniLogin" 大标题与 `gui.subtitle.*`（"First time here? ..."）。
- 每个密码框右侧紧贴 **20×20 代码绘制眼睛图标按钮**（`GuiUniLogin.EyeButton extends GuiButton`，仅 `drawRect` 绘制眼眶/瞳孔；隐藏时睁开、明文时加红色斜线；无文字；hover 用 `drawHoveringText` 显示 `unilogin.gui.tooltip.showPassword` = "Toggle password visibility"）；各自独立切换 `showPw`/`showConfirm`；移除旧全宽 Show password 文本按钮。
- `Time left: {seconds}s` 位于输入框下方；`Attempts left: {attempts}` **仅 Login 表单**显示，值来自服务端 Challenge 的真实 `remainingAttempts`（`0xFF`/未知隐藏）；Register 表单不显示。本地空密码/长度/不一致校验由 `ClientRuntime.submit` 本地拒绝，不扣服务端次数。
- 倒计时：`ClientRuntime.challengeAt` 记录收到 Challenge 的本地时刻，`remaining = challenge.authTimeoutSeconds - (now-challengeAt)/1000`；服务器每 30s TTL 轮换/重发的 Challenge 携带**剩余**秒数并刷新 `challengeAt`，不会重置回满；到 0 由服务端真实 timeout kick。
- 布局：`base = max(6, height/2 - 90)`，字段/按钮 200px 宽、fieldX=center-100、眼睛按钮 x=fieldX+202，逻辑 427×240（854×480 @ scale2）与 640×360/更大均居中且全部在屏内；Register 两密码框，Login 单密码框；错误/提示红色内联（`listFormattedStringToWidth` 居中折行最多 2 行）；密码规则底部灰字；按钮与输入框坐标随 `updateScreen`/`drawScreen` 重算。`drawScreen` 先叠半透明暗底 `0xC8101010`（标题/文字仍为 Minecraft 原生字体）。
- Esc 在 `keyTyped` 直接 return（仍不关闭）；Tab 在 Register 两框切换；Enter 提交；提交/成功/失败后清空字段；错误在玩家实际编辑任一密码框时清除（`ClientRuntime.clearError()`）；旧防弹窗 `GuiOpenEvent` 取消 + tick `GuiUniLogin.reopen()` 保留。
- 未包含独立 `Set Password` 表单：1.7.10 协议与现有流程只在 Register/Login 两表单间切换；首次设密/改密走注册或聊天 `/changepassword`；`gui.title.setPassword` 仅保留 10 语种键。记为偏差。

### 11.3 聊天、`/logout` 与 10s 提醒（title HUD / chat / 0）

> **修订 8 / task-83 新口径覆盖本节**：按 2026-12-25 用户澄清，subtitle 仅保留命令提示（10 语种去秒数），倒计时与真实剩余次数改到快捷栏上方 actionbar（客户端 HUD 绘制）；详见 **§12.2**。本节保留修订 6 历史记录。
- 10 语种 i18n：`assets/unilogin/i18n/*.json` 与 Fabric 1.20.1 参考同步 13 个改值（短文案）并新增 4 键 `unilogin.reminder.title.register/login`、`unilogin.reminder.subtitle.register/login`；总键 166。`.lang`（10 个）由更新后 i18n 的 `gui.*`/`error.*`/`reminder.*` 重新生成（客户端 HUD/GUI `StatCollector` 读取）。
- 短文案：`guide.register` = `{prefix}&eNot registered. Use &a/register <password> <confirm>`（**不含 `/login`**）；`guide.login`/`guide.chatMode` = `{prefix}&ePlease log in: &a/login <password>&e. {guiButton}`；`chat.button.gui` = `&b[[[Window login]|/login gui]]&r`；`chat.logout.success` = `{prefix}&aLogged out. {guiButton}`；`button.switchToChat` = `Switch to chat commands`；`register.chatMode` 等既有成功文案保留（绿字单行）。`I18n.substitute` 受信 `{prefix}` 不转义（§10 D）仍保留。
- `sendChat` 现在对含 `{guiButton}` 的消息自动填受信按钮（`s.hello && s.clientCompatible` 时）；`sendGuide` 按 `s.form` 分派：Register → `guide.register`（无论初入/切聊天/grace），Login → `guide.login`（/ 替换 chatMode 短文案）。
- `/logout`（`doLogout`）：记录 prior uiMode/hello：
  - **GUI 模式**（hello+priorUiMode=GUI）：**不发送聊天行**；重锁后 `sendChallenge` + `ModeState(UI_GUI, guiOpen=true, REAUTH, remaining)` + `OpenGui(form=LOGIN, remaining, REAUTH)` → 客户端静默重开 Login GUI。
  - **CHAT 模式**：仅一条 `sendChat("unilogin.chat.logout.success")` = `[UniLogin] Logged out. [Window login]`（可点击执行 `/login gui`）；密钥异步完成后 `sendChallenge` + `ModeState(UI_CHAT, guiOpen=false, REAUTH, remaining)` + `sendTitleHint`（见下）→ 客户端保持 CHAT，HUD 显示 `[ Login ]` 并重新计时。
  - 非 `COMMAND_LOGOUT`（管理员/自助注销等）不发送 logout 聊天行（原逻辑）。
- **默认 `display=title`**：1.7.10 无原生 Title/Actionbar 包 → 实现为**可选客户端 HUD 覆盖层**：
  - 服务端 `titleHudActive(s,cfg)` = `display==title && s.hello && s.clientCompatible && interval>0`。激活时跳过周期 chat 提醒（`tickLocked` 提醒分支加 `!titleHudActive`）；在进入/切到 CHAT（`handleClientHello` chat 分支、`handleModeSwitch` CHAT、`/logout` CHAT 重锁）时调用 `sendTitleHint()`：**复用既有 `S2C_OPEN_GUI(form, remainingAuthTimeoutSeconds, REASON_INITIAL)` 作为 form + 剩余时间提示**（线缆字节/帧布局完全未改，协议枚举未新增；本分支客户端在 `mode==UI_CHAT` 收到 OpenGui 时只记录 `form` 并置 `hudEnabled=true`，**不打开 GUI**；其他客户端无此约定，属本版本实现注记/偏差）。
  - 客户端 `client/ClientHudOverlay` 订阅 `RenderGameOverlayEvent.Post`（`ElementType.ALL`）：`shouldShowHud(mc)` = `hudEnabled && mode==UI_CHAT && challenge!=null && !authenticated && !kickPending && !incompatible && mc.thePlayer!=null && mc.theWorld!=null && mc.currentScreen==null`。绘制：半透明暗带 + 居中大局 `[ Register ]` 或 `[ Login ]`（方括号 `#FFD166`，单词逐字渐变 `2DD4BF→22D3EE→38BDF8→60A5FA→818CF8→A78BFA→C084FC`，`§l` 加粗，2× scale，带阴影；标题词取 `unilogin.reminder.title.*`，不使用 "UniLogin"）；下方副标题取 `unilogin.reminder.subtitle.*`（`§b§l/register§r §7<password> <confirm>§8 · §6§l{seconds}s` / `/login` 版），**每秒递减**（同 GUI 的 `remainingSeconds()`）。
  - 清除：认证成功 `markAuthenticated`、`handleChallenge(wasAuthenticated)` 重锁、`markIncompatible`、`KICK`、断开 `disconnect`、`ModeState(guiOpen=0/CHAT)`、切 GUI/`switchToChat`、`resetForNewSession` 均置 `hudEnabled=false`/清状态；`interval=0` 时服务端不发 hint，HUD 不显示、也无周期 chat；`display=chat` 不走 HUD。
  - 回退：无客户端/无 hello/不兼容（`titleHudActive=false`）时，周期提醒仍走 chat（每 `interval` 秒一条短 `reminder`/`reminderRegister`）；`display=chat` 对所有客户端均为每 10s 单行 chat、无 HUD；初始 guide 始终 1 条。
- 配置 `reload`：`adminReload` 成功后调用 `refreshReminderHudOnReload()`（修订 6 最终）：对锁定的 CHAT 会话立即重发 `ModeState(CHAT,false,SERVER_DEFAULT,remaining)` 清掉旧 HUD，再按新配置 `sendTitleHint`（仅 title+interval>0 时重新常驻）并重置 `reminderNextAt` → `chatReminderDisplay`/`chatReminderIntervalSeconds` 的 reload 即时生效（会话级文案随 `rebuildLanguage` 重载）；GUI/已认证/免验证会话不受影响。`rebuildAliases/config/reload` 后 `refreshIsolationMode` 亦记录状态；其他提醒边界（客户端 HUD 状态依赖服务端状态消息，不依赖本地配置）见 §11.3。

### 11.4 未认证保护（客户端本地封锁 + 服务端 cancel/回发真值）
- 客户端新 `client/UniLoginPlayerController extends PlayerControllerMP`：`ensureInstalled(mc)` 每 client tick 确保替换 `mc.playerController`（保留 `mc.getNetHandler()`；失败 WARN 不崩）；`locked() = ClientRuntime.isLocallyLocked()` = `challenge != null && !authenticated && !kickPending && !incompatible`（收到 Challenge 后至认证成功/踢出/断开；免验证/自动登录无 Challenge 不锁；认证后及断开即解锁）。
- `ensureInstalled` 创建替换控制器时从 `mc.theWorld.getWorldInfo().getGameType()` 调 `setGameType` 继承当前游戏模式（创造/冒险判定不丢；NetHandlerPlayClient 在 handleJoinGame 新建原控制器后立即 setGameType，若我们晚一 tick 替换必须自行继承）。
- 被封锁的本地预测/发包入口（全部 `if (locked()) return/...` 否则 `super`）：`clickBlock`、`onPlayerDamageBlock`（左键挖）、`onPlayerRightClick`、`sendUseItem`（右键放/用）、`attackEntity`（攻击）、`interactWithEntitySendPacket`（交互实体）、`windowClick`（容器槽位 C0E）、`sendEnchantPacket`、`sendSlotPacket`、`sendPacketDropItem`、`onStoppedUsingItem`。因此未认证时客户端不改变本地世界/不发 C02/C07/C08/C0E 等预测包；聊天命令（`/register` 等）不受影响。
- 服务端 `InboundGuard` 原有锁定期丢弃 C07/C08/C02/C0E/…；**新增**：丢弃 `C07PacketPlayerDigging`（`func_149505_c/d/e`）或 `C08PacketPlayerBlockPlacement`（`func_149576_c/func_149571_d/func_149570_e`）且坐标 ≥0 时，捕获 (x,y,z)，经 `rt.runOnMain` 投递到主线程 `UniLoginRuntime.resyncBlock(uuid,x,y,z)`：若区块已加载，向该玩家发送 `S23PacketBlockChange(x,y,z, p.worldObj)` 的真实方块+元数据（原有 `S23PacketBlockChange(x,y,z,World)` 构造器），纠正任何残余客户端预测 ghost；发送失败仅 WARN。
- 既有服务端保护（anchor 拉回/清零 motion/fallDistance/fire/health/food/air、closeScreen、事件层取消、InboundGuard 丢弃全部播放包、聊天仅允许白名单命令、`onInboundChat` 限制）全部保留；与 §10 A 的 `FoodStats.addStats` 修复并存。`verifyRuntimeApi` 仍校验 12 个保护方法（smoke 日志 `self-check passed`）。
- 本地验证（修订 7 最终 jar）：clean build + Java8 dedicated smoke（`impl-legacy-smoke\server-java8-ux-final2.log`：Done 1.032s、self-check passed、runtime ready、WAL checkpoint、runtime stopped、无异常；启动读取生成配置 `chatReminderIntervalSeconds=10/chatReminderDisplay=title/isolationMode=lockdown`）；真实客户端 ghost/方块真值/正对照由 legacy-client 实测，待其报告后补记结果。

### 11.5 `isolationMode=void`：**未实现 / UNVERIFIED**（不是已通过）
> **修订 8 / task-83 更新**：显式 `void` 的日志由 ERROR 改为**单条 WARN**（同一 void 配置周期仅 1 次），仍 fail-safe lockdown；不 Java 注册维度、不用原版维度等效；默认保持 `lockdown` 并作为 1.7.10 无数据包维度机制的文档化例外；详见 **§12.4**（§12.4 覆盖本条旧 ERROR 描述）。
- 配置键已按 §11.1 接受/校验/持久化；`UniLoginRuntime.refreshIsolationMode(cfg)` 若 `isolationMode=void`：ERROR（修订 8 起为单条 WARN）说明 1.7.10 未实现，fail-safe 保持 lockdown 行为（不传送到任何新维度、不切 spectator、不修改玩家数据），默认 `lockdown` 行为与 GTNH/既有真实客户端流程不变。
- 未实现内容（如实列出）：自定义空维度/`WorldProvider`、`unilogin:void` 专属区域、spectator/飞行切换、保存/恢复锚点与 gamemode、认证回原位、超时/踢出/崩溃重连兜底、多玩家隔离等。因此本分支**未验证** §5.2 的任何 void 验收项；`lockdown`（§5.1）保持当前已验证行为。若后续需要 void，将单独实现并实测后更新本节，不在此宣称通过。
- 其余偏差/未验证：`gui.title.setPassword` 未接入独立 Set Password 表单；title HUD 通过 `RenderGameOverlayEvent.Post(ALL)` 客户端覆盖层实现（1.7.10 无原生 Title 包）+ 复用 `OpenGui` 作为 CHAT 模式 form hint（仅本分支客户端识别）；HUD 未做主动 `ClearTitle`（依赖状态清除）；不验证 GUI 眼睛图标在非默认字体/资源包下的像素级外观；`/unregister`（默认 disabled）、Disconnect/Show password 按钮（Show password 已移除）、真实客户端对眼睛/hover/布局/`Attempts left` 3→2→1 与第 3 次踢出/HUD 截图/ghost 真值/正对照、GTNH 完整栈、Java17/21/25、TrueUUID 实机、远程 DB 等仍待 legacy-client/verifier 实测与确认。

### 11.6 修订 7（2026-12-24 10:38）：GUI 成功确认一行绿字（真实客户端复测唯一偏差补丁）

- **背景**：legacy-client 用 `c788772a…`（`684bf56`）完成 1.7.10 真实客户端新 UX 全项 PASS（GUI 标题/眼睛按钮/Time+Attempts 位置与真实 3→2→1→第 3 次踢、默认 title HUD 彩色常驻+每秒递减、display=chat 10s 单行、interval=0 仅 guide、`/logout` 语义、未认证 ghost 真值无预测+认证后挖掘持久、旧 Run6/Run7 回归、854×480）。唯一偏差：UX_STANDARD §2 要求“注册/登录成功发一行绿色确认”，而 GUI（AuthSubmit）路径成功后没有聊天行（聊天命令路径已有）。
- **修复（`UniLoginRuntime`）**：新增纯函数 `submitSuccessChatKey(action, newAccount)`：
  - `ACTION_LOGIN` → `unilogin.chat.login.success`（`Login successful. Welcome back!`，绿 `&a`，单行）
  - `ACTION_REGISTER` 且 `out.newAccount` → `unilogin.chat.register.success`（`Registration successful. You are now logged in.`）
  - `ACTION_REGISTER` 且既有正版账号首次设密（`!newAccount`）→ `unilogin.chat.bindpassword.success`（与聊天命令 `register` 相同语义）
  - 在 `applySubmitOutcome` 的 `out.code == OK && out.method != null` 分支、`finalizeSuccess(...)`/审计之后调用 `sendChat(s, submitSuccessChatKey(...), prefixPh(s))`。
- **边界**：只在真实成功（`OK` 且已完成认证/绑定）分支发送一次；所有失败/策略错/封禁/踢出、`register.successLoginRequired`（非自动登录，已有绿字提示）、自动登录（action=0）、`/logout`（GUI 静默重开 / CHAT 单条 logout）、REAUTH 均不走此分支，不误发、不刷屏；聊天命令路径文案不变（`applyCommandLoginOutcome`/`applyCommandRegisterOutcome` 原有）。GUI 认证成功后仍关闭 GUI（`finalizeSuccess` 置 `s.guiOpen=false`，客户端收到 AuthResult OK 后关闭）再收到该聊天行。
- **测试**：新增 `UxFlowPolicyTest.guiSubmitSuccessSelectsMatchingGreenChatConfirmation`（4 个 key 选择断言）；`I18nAndConfigTest` 将 `chat.login.success`/`chat.register.success`/`chat.bindpassword.success` 纳入 10 语种 key/占位符 parity，并断言均含 `&a`、单行、无按钮。**58 tests / 0 fail**（Api 4 + BCrypt 9 + Policy 12 + Storage 15 + I18nAndConfig 6 + ProtocolVectors 7 + AuthSessionPrecheck 4 + UxFlowPolicy 1）。
- **构建**：`./gradlew clean build` → `BUILD SUCCESSFUL in 56s`；jar `UniLogin-1.0.0-1.7.10-Forge.jar` **27,617,346 B**，SHA-256 **`fab2561563e143c4faec160fe988eb11d6897adf16ce616f90279a041aaa0809`**，7058 entries，major 52；Java8 dedicated smoke `impl-legacy-smoke\server-java8-ux-final2.log`：Done 1.032s、`runtime API self-check passed`、runtime ready、WAL checkpoint、runtime stopped。
- **真实客户端聚焦回归（legacy-client，2026-12-24 10:38–10:59 CST）——全项 PASS**（证据：`D:\Project\UniLogin-scratch\client-e2e-legacy\REPORT-FOLLOWUP-fab25615.md`（已合并进 `REPORT.md`）、`logs\ux2-run14-gui-green*` / `ux2-run15-chat-green*` / `ux2-run16-protect-green*`、`screenshots\ux2-run14-gui-green\`(22 张)/`ux2-run15-chat-green\`(9 张)/`ux2-run16-protect-green\`(4 张)、`artifacts\UniLogin-1.0.0-1.7.10-Forge-fab25615.jar`）：
  - 环境：真实 Java 8 Forge 1.7.10 客户端 RFG `runClient`（854×480）+ 真实 reobf `fab25615…` dedicated server（25775/RCON 25776、fresh SQLite、默认 `title/10/lockdown`）；客户端源码 `684bf56`（本补丁无客户端改动）+ 服务端 reobf `c19aaa1/fab25615`；harness 新增 `ChatStyle` 颜色采集；`HARNESS_DONE code=0 checkFail=0`，服务端 tick error 0。
  - ① GUI 注册成功 → GUI 关闭（`auth=true screen=null guiOpen=false`）+ 恰 1 行 `[UniLogin] Registration successful. You are now logged in.`，颜色 `[DARK_GRAY, AQUA, DARK_GRAY, GREEN]`（`REGISTER_CHAT count=1`、`ux2-run14-gui-green\u07_after_register.png`）。
  - ② GUI 登录成功（错密 1/2 后正确密码）→ 恰 1 行 `[UniLogin] Login successful. Welcome back!`（GREEN，`u11_after_login.png`）；`/login gui` 重开 GUI 再登录成功同样恰 1 行（`u17_after_gui_login2.png`）。
  - ③ 无绿字路径全部正确：本地确认不一致 count=0、错密1/2 count=0、第 3 次错密 `kicked_after_third_wrong=true` 且 count=0、REAUTH 两次 GUI `/logout` count=0/静默重开、CHAT `/logout` 仅 `Logged out. [Window login]` 单条（可点击 `/login gui`、`chat_logout_stays_chat_hud_rearmed=true`）且无绿字。
  - ④ 聊天命令 `/register`、`/login` 成功仍各恰 1 行、不重复；`/changepassword` 1 行；新密码登录 1 行绿字；聊天 `/logout` 单条。
  - ⑤ 关键回归：Run14 UXGUI 32 步 `checkFail=0`（眼睛 20×20 独立切换、Time/Attempts 位置、Attempts 3→2→1、倒计时 119→118→117 不重置、Esc/弹窗、错密红字、HUD 118→115s、聊天/切模式全流程）；Run15 UXCHAT 12 步全过（HUD Register 120→117s、logout 后 HUD Login、changepassword、新密码登录）；Run16 protect 11 步全过（未认证挖/放/攻击/交互全无效且 client==RCON 无 ghost；认证后挖/放 client 与 RCON 一致；`save-all`+重启后 `(656,3,325)=air`、`(656,4,326)=dirt`、`(656,3,326)=grass` 持久）；各轮 tick error / NoSuchMethodError = 0。
  - 工具注记（非产品问题）：Run14/Run15 各一次新起服后首连卡 `GuiConnecting` ~20s（服务端无登录记录），立即重试即正常；一次 harness 断言笔误把 `Welcome back!` 写成 `Welcome back.` 已修正重跑（已归档）。
  - **结论：lead 裁决的唯一偏差 a) 已修复并实测 PASS；task-45 完成**。已知非阻塞偏差（`Set Password` 独立表单、eye hover 未可视验证、`/unregister` 等）按原记录保留。

## 12. 修订 8（2026-12-25 03:50）：task-83 安全/标准补丁（负坐标 resync、actionbar/i18n、void 口径、安全自查）

依据 main `docs/UX_STANDARD.md`（2026-12-25 02:49 更新：actionbar 口径 + 默认 void 说明；副本已同步 `docs/UX_STANDARD.md`）与 `D:\Project\UniLogin-scratch\security-audit\REPORT.md`（P2-3）。**本轮产品代码变更均在 `1.7.10-Forge`；未动 main/其他分支。真实客户端新轮（负坐标 ghost/actionbar/late-locale）由 legacy-client 复测，结果待补记；本节只写本轮已实际执行的构建/测试/Java8 服务端证据与明确 UNVERIFIED 项。**

### 12.1 负坐标 resync 旧 bug 修复（安全/防 ghost，P2-3）
- **Bug**：`server/InboundGuard.java` 锁定玩家丢包分支用 `if (bx != Integer.MIN_VALUE && bx >= 0 && by >= 0 && bz >= 0)` 过滤；X/Z 为负（常见出生点/负坐标区域）时被丢弃的 C07/C08 不会回发 `S23PacketBlockChange`，客户端预测的 ghost 坑/幽灵方块不被纠正（服务端仍丢弃操作，不是操作绕过）。
- **修复**：新增包可见纯函数 `InboundGuard.shouldResyncBlock(int x, int y, int z) = x != Integer.MIN_VALUE && y >= 0 && y < 256`（仅哨兵 + 1.7.10 世界高度范围；X/Z 任意负值正常回发，C08 物品使用 `(-1,-1,-1)` 因 Y 越界跳过）；调用点改为 `if (shouldResyncBlock(bx, by, bz))`，主线程 `UniLoginRuntime.resyncBlock(uuid,x,y,z)` 仍检查 `worldObj.blockExists` 并发送真实 `S23PacketBlockChange(x,y,z,world)`（`blockExists`/chunk 计算对负坐标一视同仁）。注释明确旧过滤 bug 与 1.8.9 修法一致。
- **其它保护路径排查**：全仓搜索坐标 `>=0` 过滤，唯一命中即 `InboundGuard.java:100`（已修）；`resyncBlock`/`UniLoginRuntime`/`ForgeEvents`/`UniLoginPlayerController` 无同类过滤；1.12.2 等用 `BlockPos`、无此问题（security-audit 报告同结论）。
- **测试**：新增 `ResyncFilterTest`（2 tests，见 §2）覆盖负 X/Z、正坐标、哨兵、C08 (-1,-1,-1)、Y 0/255/越界边界。
- **真实客户端负 X/Z ghost 场景（2026-12-25 05:10 补记：legacy-client，jar `f407a24`/`ee0f9631`，`REPORT-TASK83-88-92.md`）**：负坐标（玩家 `-389.5,5.62,-736.5`；目标 `(-391,2,-738)` 等）——未认证 controller 挖无 ghost；raw C07 resync 使 client 恢复 dirt/RCON 真值；raw C08 使 support 恢复 grass；认证后挖 air/放 dirt 与重启持久 PASS；**唯一残留**：raw C08 被丢弃时只回 clicked（support），客户端在相邻 placed 坐标 `(-391,4,-737)` 的预测 dirt 未清（`neg_unauth_place_ghost_cleared_after_resync=false`；normal controller 无此问题；正坐标同逻辑）→ 由 **task-98**（§14）修复。

### 12.2 HUD actionbar retrofit（2026-12-25 UX 口径）与 10 语种 167 键
- **i18n（167 键，10 语种 parity）**：从 Fabric 1.20.1 参考同步 10 语种：
  - `unilogin.reminder.subtitle.register` = `&b&l/register&r &7<password> <confirm>`（zh_cn `&b&l/register&r &7<密码> <确认密码>`，其余 8 语种对应本地化命令参数）；`subtitle.login` = `&b&l/login&r &7<password>`（zh_cn `&b&l/login&r &7<密码>`）——**全部去掉 `{seconds}`**，subtitle 只保留命令提示。
  - **新增** `unilogin.reminder.actionbar`：en_us `&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}`；zh_cn `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}`（de/es/fr/ja/ko/pt_br/ru/zh_tw 均来自参考本地化；标签灰 `&7`、分隔 `&8`、数字金+粗 `&6&l`）。总键数 166→**167**；10 个 `.lang` 由同步后的 i18n 重新生成（含 `unilogin.reminder.actionbar=`，`gui.*`/`error.*`/`reminder.*`）。
  - 测试：`I18nAndConfigTest.allTenLocalesShare167KeyParityWithActionbarAndSecondlessSubtitles` 验证 10 语种 key 集完全一致且为 167、actionbar 占位符/样式标记、subtitle 无 seconds/attempts、en_us/zh_cn 精确文本、`ReminderText.format` 结果、`.lang` 含 actionbar 且 subtitle 无秒数。
- **客户端 HUD（`client/ClientHudOverlay` + 新纯策略 `client/ReminderText`）**：1.7.10 无原生 Title/Actionbar 包（S45 是 1.8+）→ 仍由 `RenderGameOverlayEvent.Post(ALL)` 覆盖层绘制（`shouldShowHud` 不变：CHAT+未认证+hudEnabled+无其它 GuiScreen；不清鼠标视角——纯绘制）：
  - 大标题：常驻彩色 `[ Register ]`/`[ Login ]`（金色括号 + 逐字 teal→cyan→blue→indigo→violet 渐变加粗）不变；
  - 副标题：`tr("unilogin.reminder.subtitle.register/login")` **只显示命令**（不再传 seconds）；
  - **actionbar**：在快捷栏正上方绘制 `Time left: Ns · Attempts left: N`（本地化模板 `unilogin.reminder.actionbar`；`ReminderText.actionbarY(sh)=max(8, sh-59)`：427×240 时 **y=181**、640×360 时 y=301（task-88 修正：原 `sh-22-12`=206 压在 vanilla chat 末行 ~199–208 上，已上移到 1.20.1 原生 actionbar 参考位；`+10 <= sh-48` 不压 chat 末行、仍在 22px 快捷栏上方；居中带阴影 + 半透明暗条），**每帧重算**：`remaining=ClientRuntime.remainingSeconds()`（`challengeAt` + `Challenge.authTimeoutSeconds`，每秒递减；TTL 轮换不重置）、`attempts=ReminderText.attemptsForDisplay(ch.remainingAttempts)`（真实服务端值 `3→2→1`；`0xFF`/越界→0 隐藏语义）。Register/Login 两表单均显示（与 Fabric 参考一致：`Attempts left` 取服务端真实值；GUI 表单内仍仅 Login 显示 attempts，互不冲突）。
  - 清空/重显：认证成功（`challenge=null`/`hudEnabled=false`）、打开/切回 GUI、切 chat、`interval=0`、KICK、断开 → `shouldShowHud=false`，title/subtitle/actionbar 全部一起消失；`/logout` CHAT 重锁 → `Challenge`+`ModeState(CHAT)`+`sendTitleHint` 重新 `hudEnabled=true` → 三件套重显（Login 表单 + 新倒计时 + 真实 attempts）；GUI `/logout` 仍静默重开 GUI 无 HUD。`adminReload` 的 `refreshReminderHudOnReload` 仍即时清/重开。
- **服务端真实 attempts 同步**：
  - GUI 路径：错密由 `finishRetryable→rotateAndSendChallenge` 重发带更新 `remainingAttempts` 的 Challenge（既有行为，真实客户端 3→2→1→第 3 次踢已验证）。
  - **CHAT `/login` 路径（本轮补）**：`applyCommandLoginOutcome` 在 `ERR_INVALID_PASSWORD` 非终局分支递减 `s.remainingAttempts`、回错误聊天行后新增 `rotateAndSendChallenge(s)`：客户端收到新 Challenge（`authTimeoutSeconds` 由 `sendChallenge` 用 `remainingSeconds(now)` 计算，倒计时连续不重置），HUD actionbar 立刻显示新 attempts（3→2→1）；第 3 次错密仍 `sendWire(Kick ERR_TOO_MANY_ATTEMPTS)`+`kick`，不发新 Challenge，HUD 随 KICK 清空。`rotateAndSendChallenge` 复用现有 keyPair/nonce（不重新生成 RSA），仅更新 nonce/expiry 并发送。
- **无 Mod / 无 hello / 不兼容路径（如实说明）**：`titleHudActive(s,cfg)` 要求 `s.hello && s.clientCompatible`；1.7.10 无原生 actionbar/title 包，因此无 Mod 玩家**无法**显示 actionbar/title——服务端保持 **每 10s 一条单行短 chat 提醒**（`unilogin.chat.guide.reminder`/`reminderRegister`，含 `{seconds}`；`display=chat` 同样；`interval=0` 仅初始 guide），无 title/subtitle/actionbar。这是 1.7.10 版本能力限制，不宣称无 Mod 路径有 actionbar；有 Mod 客户端三件套 + GUI 正常。
- **真实客户端回归**：actionbar/subtitle/late-locale/chat `/login` 三错 HUD 的本轮真客户端证据待 legacy-client 新轮；此前 task-45 的 116/116（GUI/眼睛/绿字/title HUD/防 ghost 等）为基线，本轮未改动 GUI 与本地封锁逻辑。

### 12.3 迟到 ClientSettings / locale 刷新（1.7.10 实测路径）
- **客户端本地化**：1.7.10 `GuiLanguage` 选择语言后调用 `mc.refreshResources()` → `LanguageManager` 重载 `.lang`；`ClientRuntime.tr` 每帧 `StatCollector.translateToLocal` 读取当前语言（缺失回退英文）。HUD 的 title/subtitle/actionbar 与 GUI 每次绘制重新取词，因此客户端语言切换后**无需服务端重发**即自动以新语言重画三件套。
- **C15 链路**：客户端 `GuiLanguage`/`GameSettings.saveOptions→sendSettingsToServer()` 发送 `C15PacketClientSettings(language,...)` → `InboundGuard.channelRead` 在锁定判断前读出首个 String 字段并调用 `rt.onClientLocale(uuid, lang)`（即使未认证也到达）。
- **服务端处理（本轮增强）**：`onClientLocale` 规范化 locale；若变化则写 `s.locale`，并 `runOnMain`：`localeRefreshApplies(precheckDone, UNAUTHENTICATED, MODE_CHAT)`（纯函数，测试覆盖）为真时 —— 重置 `s.reminderNextAt`（新周期按 `chatReminderIntervalSeconds`）并调用 `sendTitleHint(target)`（title 模式且 hello+compatible+interval>0 时重发既有 `OpenGui(form, remaining)` form hint）→ 客户端重新 `hudEnabled=true`/按当前本地 `.lang` 重画 title/subtitle/actionbar；**不**改 `s.authDeadline`/`challengeAt`/`s.remainingAttempts`、**不**重发初始 guide/不额外发 chat 行、不重置倒计时与次数。GUI/已认证/免验证/precheck 未完成会话不触发。无 Mod / chat display 路径下一次周期 chat 提醒使用新 `s.locale`。
- **测试**：`UxFlowPolicyTest.lateLocaleRefreshAppliesOnlyToLockedChatAfterPrecheck`；i18n 10 语种同步。**真客户端（legacy-client，jar `f407a24`，`REPORT-TASK83-88-92.md`）**：en→zh 切换后本地 HUD title/subtitle/actionbar 三件套即时换语言（倒计时/attempts 不变；zh `[ 注册 ]`/`剩余时间：117 秒 · 剩余次数：3`，640×360 y=301）；迟到 C15 `zh_CN` → `/login` 错密中文 `密码错误。` 在首连与同 UUID 重连会话均生效（guardcheck×3 三次均中文；修复前重连为英文）。详见 §13.3。

### 12.4 隔离口径（`isolationMode`）：1.7.10 无数据包维度 → 不实现 void
- **默认 `lockdown`**（保持不变；1.7.10 是 pre-datapack 版本，无 `data/<ns>/dimension` 维度机制；主 `UX_STANDARD.md` 的“支持 datapack 的版本默认 void”不适用于本分支，按其 §6 与 task-83 作为**文档化例外**；不冒充默认 void）。
- **不实现 void**：不在服务端 Java 注册任何维度（无 `WorldProvider`/`DimensionType`/`DimensionManager.registerProviderType`/`WorldServer` 新建等），**不用原版维度/末地/下界/远坐标/高空冻结**冒充 `unilogin:void`；无 `unilogin:void` 数据/资源。显式 `protocol.isolationMode=void`：配置校验接受并持久化，`UniLoginRuntime.refreshIsolationMode` **单条 WARN**（`UniLogin: protocol.isolationMode=void is not supported on 1.7.10-Forge (no datapack/custom-dimension mechanism; no Java dimension or vanilla-dimension substitute is used) — falling back to lockdown (fail-safe; see docs/VERIFICATION.md)`），同一 void 配置周期只告警一次（reload 保持 void 不重复；切走再切回重新告警）；行为 fail-safe 保持 `lockdown`（不传送/不切 spectator/不改玩家数据/不改 gamemode）。`void` 全部验收项 **UNVERIFIED / NOT IMPLEMENTED**，不宣称通过。
- **实测**：Java8 dedicated server 默认配置 smoke：config `isolationMode=lockdown`，正常启动（`server-java8-t83-default.log`）；将同一 config 改 `"isolationMode": "void"` 重启：日志恰 **1 条 WARN**（`03:49:45 [Server thread/WARN] [UniLogin]: ... falling back to lockdown ...`）、0 条 ERROR、`runtime stopped` 正常（`server-java8-t83-void.log`；`Select-String 'isolationMode=void'` count=1）。

### 12.5 安全自查（task-83 第 4 项；1.7.10 实查/修复/不能修如实标）
| 项目 | 检查结论与本轮动作 | 证据/状态 |
| --- | --- | --- |
| 未认证命令 | `InboundGuard` 锁定时消费 C01 → `onInboundChat`：非 `/` 丢弃；仅 `login`/`register`/`unilogin`（canonical 含已配置别名，另有默认空 `commands.preAuthWhitelist`）可进入；其余回 `command_not_allowed` 且日志无原文。`/unilogin` 未认证仅 `gui` 可用；`isAdmin` 对非 AUTHENTICATED/EXEMPT 返回 false → 管理员子命令拒绝。Forge `CommandEvent` fallback 对 locked/own 根 `setCanceled(true)`。 | 代码核对（`onInboundChat`/`cmdUnilogin`/`isAdmin`/`ForgeEvents.onCommand`）；既有真实客户端流程回归；未新增自动化单测（需 MC 运行时）→ 静态 PASS |
| 未认证聊天 | 非命令聊天丢弃并回 `missingSlash`；不广播、不进 vanilla 日志；`ServerChatEvent` fallback 取消。 | 代码核对 + 既有真实客户端 Run6/7；PASS |
| 容器/背包/交互 | 锁定期 C02/C07/C08/C09/C0A/C0B/C0C/C0E/C0F/C10/C11/C12/C13 全部丢弃；`enforceProtection` 每 tick `closeScreen` 非背包容器；客户端 `UniLoginPlayerController` 本地封锁 `windowClick/sendSlotPacket/sendEnchantPacket/sendPacketDropItem/...`。**本轮加固**：`installInboundGuard` 失败（找不到 channel/反射失败）时不再降级运行，改为 `precheckDone=true` + `kick(ERR_SERVER_BUSY)` **fail-closed**（避免 guard 缺失时容器/动画等原版包穿透；原 Forge 事件 fallback 仅保留作不可达兜底）。 | 代码核对 + 编译；guard 安装失败路径无实机注入测试 → fail-closed 逻辑静态核对；既有真实客户端 protect 11/11 基线 |
| 攻击/受伤/仇恨/物品 | Forge 事件取消 + anchor/health/food/air/fire 归位 + 客户端本地封锁；`EntityItemPickup` 取消（既有）。 | 既有真实客户端 protect 11/11；未改动 |
| 骑乘/传送 | **本轮修复骑乘**：`enforceProtection` 顶部若 `p.ridingEntity != null` → `p.mountEntity(null)`（玩家 `/logout` 时若在坐骑/船/矿车上先下坐骑，避免被载具 AI/动量带离锚点）；C02 丢弃使锁定期无法新上坐骑/交互实体。传送：`/tp` 等根不在白名单；`EnderTeleport` 事件取消；portal/维度变化由 anchor 拉回（`travelToDimension(anchorDim)` + `setPlayerLocation`）。 | 代码核对（`mountEntity` 为 1.7.10 真实 API）；骑乘下坐骑未真客户端实测 → UNVERIFIED real-client |
| spectate | 1.7.10 无 spectator 游戏模式/观战包 → **N/A**。 | 版本事实 |
| 防顶号（同名重复） | 1.7.10 vanilla `ServerConfigurationManager.createPlayerForUser` 对同 UUID 旧连接 `kickPlayerFromServer("You logged in from another location")`（MCP 源 L408-430）；本 runtime `onPlayerJoin` 对同 lowercase name 不同 UUID 的新连接 `kickVanilla(alreadyOnline)` + 审计；同 UUID 旧 session 被 `removeSession` 清理。 | 源码核对（vanilla + runtime L571-582）；未做真实双开客户端实测 → 静态 PASS/UNVERIFIED real-client |
| player_info/Tab | 1.7.10 无 `player_info` 包；vanilla S38 `PlayerListItem` 仍向客户端/他人显示在线玩家名/UUID/ping，**未做 Tab 隐藏**（lockdown 下玩家本就在主世界可见，且不泄露坐标/血量/IP/密码/哈希；void 未实现故无 void-Tab 例外）。 | **KNOWN LIMITATION（未修）**；不宣称 Tab 隔离 |
| 凭据/日志/审计/DB | 密码仅服务端内存 char/byte 处理、DB 只存 BCrypt-SHA256；runtime 从不记录明文/哈希/盐/密钥/nonce；玩家 UniLogin 命令/聊天由 guard 消费不走 vanilla 日志；1.7.10 vanilla dedicated 无 `issued server command` 日志、RCON 仅记录连接地址（`RConThreadClient` L43）→ 控制台/RCON `/unilogin register <player> <password>` 参数不被原版日志记录；审计字段仅安全元数据（`detail` 无密码）。既有真实客户端 grep stdout/audit 无测试密码；本轮新增日志（void WARN/guard WARN）不含凭据。 | 代码核对 + 既有实测；审计文件级自动化测试仍缺（见 §6） |
| 负坐标 resync | 已修（§12.1）；`shouldResyncBlock` 单测 2 项。 | 单测 PASS；真实客户端负 X/Z ghost **UNVERIFIED** |
| chat `/login` 三错踢 | `cmdLogin→applyCommandLoginOutcome`：错密 `remaining=max(0,remaining-1)`；≤0 发 `Kick(ERR_TOO_MANY_ATTEMPTS)`+`kick`；中间失败本轮新增 `rotateAndSendChallenge` 以同步 HUD 真实 attempts。 | 代码核对；GUI 三错踢已真实客户端 PASS（§11.6）；**chat `/login` 三错踢本轮未真客户端复测** → UNVERIFIED real-client |
| nonce/replay | 每连接一次性 nonce（`ByteKey` 16B）原子消费、超时/取代即失效、`nonceLedgerCurrent` + AAD `requestId` 绑定、单 in-flight 锁、Challenge TTL 轮换；未改动。 | 依赖既有 `ProtocolVectorsTest`/`AuthSessionPrecheckTest` 与历史 verifier/真实客户端；本轮未重跑协议专项 → 沿用 |
| 限流/DoS | `minSubmitIntervalMs` 冷却、单 in-flight、`authPool`/`cryptoPool` 有界 AbortPolicy；`authPool` 拒绝：precheck→kick、`submitAuth`→全部 in-flight 以 ERR_SERVER_BUSY 拒绝；`cryptoPool` 4 处：precheck keygen 与 `sendChallengeAfterKey` catch→kick ERR_SERVER_BUSY、AuthSubmit 解密 catch→清 inFlight+ERR_SERVER_BUSY、`doLogout`/REAUTH 处 catch→保留既有超时踢（注释）；本轮 `onClientLocale` 仅 `runOnMain` 轻量。 | 代码核对；无压测（既有边界）→ 静态 PASS |
| void 例外回退 | 显式 void 单条 WARN + fail-safe lockdown，不注册 Java 维度/不用原版维度；见 §12.4。 | 实机 smoke 日志验证（1 WARN/0 ERROR） |

**本轮安全修复小结**：①负坐标 resync；②`installInboundGuard` 失败 fail-closed；③锁定玩家下坐骑；④chat `/login` 错密轮换 Challenge 同步真实 attempts（连带 actionbar 正确性）。**不能修/未覆盖**：Tab/player list 未隐藏（1.7.10 vanilla 限制/未实现出站过滤）；无 Mod 路径无 actionbar/title（版本能力）；安全审计中未修项与 §6 既有未验证项保持不变。

### 12.6 验证（本轮实际执行）与未验证
- **构建/测试**：`./gradlew clean build` → `BUILD SUCCESSFUL in 41s`，**65 tests / 0 failures / 0 skipped**：Api 4 + BCrypt 9 + Policy 12 + Storage 15 + I18nAndConfig 7 + ProtocolVectors 7 + AuthSessionPrecheck 4 + UxFlowPolicy 2 + ResyncFilter 2 + ReminderText 3。
- **产物**：`build/libs/UniLogin-1.0.0-1.7.10-Forge.jar` **27,620,922 B**，SHA-256 **`392648fb042ddc6206c84506821f66f7aedd81775c6ddd7ce8202b2623cc3bbd`**，7060 entries，major 52，`build/libs/` 唯一文件。
- **Java8 dedicated smoke（隔离副本，真实 Forge 1.7.10 server）**：
  - 默认配置：`impl-legacy-smoke\server-java8-t83-default.log` — Done 0.883s、`runtime API self-check passed (12 protection methods resolved)`、runtime initialized（0 invalid）、runtime ready、WAL checkpoint、runtime stopped。
  - `isolationMode=void`：`impl-legacy-smoke\server-java8-t83-void.log` — Done 0.781s、**单条 WARN**（见 §12.4）、runtime initialized/stopped 正常、无 ERROR。
- **真实客户端新轮（legacy-client）**：本轮未运行（本轮槽位未唤醒 legacy-client，由 lead 排期）；下列为 **UNVERIFIED real-client**：负 X/Z 未认证挖/放 ghost 真值对照、actionbar 在快捷栏上方截图/每秒递减/真实 3→2→1（含 chat `/login` 三错）、subtitle 仅命令、迟到 ClientSettings/语言切换三件套刷新、骑乘下坐骑、chat `/login` 三错踢、双开防顶号实机。既有基线：task-45 真实客户端 116/116（`REPORT-FOLLOWUP-fab25615.md`）覆盖 GUI/eyes/绿字/title HUD/防 ghosts（正坐标）/旧流程，本轮未改这些逻辑。待 legacy-client 报告后补记结果。
- **真实客户端新轮结果补记（2026-12-25 05:10，legacy-client，jar `f407a24`/`ee0f9631`，`REPORT-TASK83-88-92.md`）**：上述项已复测——HUD actionbar y=181 不压 guide/最新错密（h01/h10；1280×720/854×480 en/zh）；subtitle 仅命令；迟到 C15/语言切换 PASS（guardcheck×3 每次中文）；负 X/Z C07 raw resync/normal controller 无 ghost/认证后挖放/重启持久 PASS；chat `/login` attempts 3→2→1、第 3 次 KICK、HUD 清/重显 PASS；guardcheck 同 UUID 首连+2 重连×3 PASS；旧 GUI 32 步等 PASS；tick error 0。**唯一残留**：raw C08 相邻 placed ghost（由 task-98 修复，§14）。另：hud 场景聊天历史 5+ 行时 actionbar 会压到更早的历史行——原生 actionbar 堆叠限制（仅观察，不阻塞）。
- **其它未验证/已知限制**：`Set Password` 独立表单未实现（沿用 §11）；Tab/player_info 未隐藏；无 Mod 路径无 actionbar/title（10s chat 回退，能力限制）；真实客户端迟到 locale 与负坐标 ghost 场景未跑；GTNH 完整栈、Java17/21/25、TrueUUID 实机、远程 DB 等 §6 未验项不变。

### 12.7 修订 9（2026-12-25 04:25）：task-88 HUD 视觉修正 + KICK/断开内部态清理

- **背景（legacy-client 真客户端 HUD 场景，jar `392648fb`/`65c0fe3`）**：task-83 首轮真客户端结果多数 PASS（TTL 30s 轮换倒计时 119→86 不回满、CHAT `/register`/`/login` 成功 1 行绿+HUD 清、`/logout` 单条+HUD 重显、错密 1→2/2→1 actionbar 正确、第 3 次 KICK；负坐标/late-locale 等其余项 legacy-client 继续验）。发现两项：
  1. **actionbar 与聊天末行重叠**：`sh-22-12`（427×240→206）正好压在 vanilla 聊天末行（~199–208）上，初始 guide `[UniLogin] Not registered...` 与 actionbar 文字重叠（`h01_hud_register_en_t1.png`）、CHAT 错密 `Incorrect password.` 也与 actionbar 重叠（`h10`）。
  2. **CHAT 第 3 次错密 KICK 内部态（minor）**：`GuiDisconnected` 时 `hudEnabled=true、challenge!=null(attempts=1)、locked=true、kickPending=false`（视觉已隐藏：`shouldShowHud` 因 screen 非空为 false；新会话 reset 清）。原因：server `applyCommandLoginOutcome` 先 `sendWire(Frames.Kick)` 紧接 `kick()`→vanilla `kickPlayerFromServer`（S40）；自定义 Kick 帧与 vanilla disconnect 竞争/通道关闭可能未及处理。
- **修复 1（actionbar 位置）**：`ReminderText.ACTIONBAR_BOTTOM_OFFSET=59`；`actionbarY(sh)=max(8, sh-59)` → 427×240=**181**、640×360=**301**；文字 181–189、暗条 179–191，chat 末行 ~199–208 不重叠，仍在快捷栏（top 218）上方；`ClientHudOverlay` 注释同步。`ReminderTextTest` 更新为 181/301 并断言 `y+10 <= sh-48`（不压 chat 末行）与 `y+10 < sh-22`（在快捷栏上）且旧 206 不再使用。854×480 与 1280×720 真客户端截图复测由 legacy-client 进行（待补记）。
- **修复 2（KICK/断开内部态）**：
  - `Frames.Kick` 分支追加清 `mode=0、guiOpen=false、authenticated=false、challengeAt=0、retryUntil=0`（原有 `kickPending=true、hudEnabled=false、challenge=null、holding=false、guiShown=false、pendingRequestId=0、closeGui()` 保留）。
  - 新增 `ClientRuntime.onDisconnectedScreen()`：清 `challenge/challengeAt/hudEnabled/holding/guiShown/guiOpen/authenticated/incompatible/mode/pendingRequestId/retryUntil/error`，置 `kickPending=true` → `isLocallyLocked()=false`、`shouldShowHud=false`；不改 GuiDisconnected 的可见文字/屏幕。调用点：① `ClientEvents.onGuiOpen` 对 `GuiDisconnected` **立即**调用（在防弹窗判断前，screen 打开瞬间即清）；② `onClientTick` 的 `!live && currentScreen instanceof GuiDisconnected` 每 tick 幂等兜底；③ FML `ClientDisconnectionFromServerEvent` 处理器。
  - 新增 `ClientRuntime.onNetworkConnected()`（FML `ClientConnectedToServerEvent` → `resetForNewSession()`）清旧 `kickPending`，保证直接重连（不经 GuiMainMenu）也会以干净状态开始；`onClientTick` 在 GuiMainMenu/`!live` 的 reset 条件扩展为 `challenge != null || authenticated || incompatible || kickPending || hudEnabled`，避免断开后 `kickPending/incompatible` 残留到下一会话。
  - 不影响正常行为：GUI/CHAT `/logout`（非 GuiDisconnected）、REAUTH、认证流程、`/login gui`、正常退出（`disconnect()` 原本即置 kickPending=true）均不变；`Frames.Kick` 正常到达时行为同前（更彻底清态）。
  - 测试：新增 `ClientDisconnectStateTest`（1）：`onDisconnectedScreen()` 后断言 `hudEnabled=false、challenge=null、kickPending=true、holding/guiOpen/guiShown=false、incompatible=false、mode=0、pending/retry/error 清空、isLocallyLocked()=false`；`onNetworkConnected()` 后 `kickPending=false、holding=true`。**66 tests**。
- **构建/验证**：`./gradlew clean build` → `BUILD SUCCESSFUL in 1m 5s`；**66 tests / 0 fail**（Api4+BCrypt9+Policy12+Storage15+I18nConfig7+ProtocolVectors7+AuthSessionPrecheck4+UxFlowPolicy2+ResyncFilter2+ReminderText3+**ClientDisconnectStateTest1**）；jar `UniLogin-1.0.0-1.7.10-Forge.jar` **27,621,361 B**，SHA-256 **`2add7b0d206cd51f75a4b21387963b28ac4dbb0e61dffc7d29992563fc8d3392`**，7060 entries，major 52；Java8 dedicated smoke `impl-legacy-smoke\server-java8-t88.log`：Done 1.551s、self-check passed、runtime initialized、WAL checkpoint、runtime stopped。
- **真实客户端聚焦复测结果（2026-12-25 05:10，legacy-client，jar `2add7b0d`/`6898df9` 与 `f407a24`/`ee0f9631`）——PASS**：h01/h10 同场景 actionbar 位于 y=181（`actionbarY=181`、`hotbarTop=218`、`chatReserveTop=192`），不压 guide 与最新错密 `Incorrect password.`（854×480 与 1280×720 en/zh 截图 `ux4-f407a24-hud/`、`ux4-f407a24-wide/`）；CHAT 第 3 次错密 `GuiDisconnected` 时 `hudEnabled=false、challenge=null、locked=false、kickPending=true`，回主菜单重连后 HUD/登录正常；`/logout` 单条+HUD 重显、attempts 3→2→1、TTL 倒计时不回满、负坐标/task-92 guardcheck 等见 §13.3。**唯一残留=raw C08 相邻 placed ghost → task-98 修复（§14）**。

## 13. 修订 10（2026-12-25 04:42）：task-92 P0 安全回归 —— 同 UUID 重连丢失 `unilogin_guard`

### 13.1 根因（legacy-client 真客户端复现两次）
- task-83 为“guard 安装失败 fail-closed”引入了 `Set<UUID> guardInstalled`，并在 `installInboundGuard` 开头 `if (guardInstalled.contains(uuid)) return true;`；该集合只在安装成功时加入，**断开/离开时从不清除**，且安装判断不以当前连接 channel 的 pipeline 为准。
- 同一 UUID 重连时 vanilla/我们的会话清理后，玩家进入一个**全新的 Netty channel**，其 pipeline 没有 `unilogin_guard`；但 UUID 仍在 `guardInstalled` 中 → `installInboundGuard` 直接返回 true，**第二会话完全没有入站 guard**：
  - C07/C08（挖/放）不被丢弃、不调度 `S23PacketBlockChange` resync；C02 use/C0E 容器/C01 聊天等直接进 vanilla（锁定保护/防 ghost/聊天日志抑制失效）；
  - C15 `ClientSettings` 不再在 guard 中提前读 language → `onClientLocale` 收不到；重连后客户端切中文（C15 zh_CN）但服务端仍用旧/en 语言 → `/login` 错误提示英文（复现两次）。
- 另发现同类重连竞态：旧连接迟到的 `PlayerLoggedOutEvent` 只按 UUID 查 session，可能关闭/移除**新**会话（`onPlayerLeave`）。

### 13.2 修复
- **新增 `server/GuardChannelRegistry`（channel 生命周期，替代 UUID Set）**：`ConcurrentHashMap<UUID, Channel>` 映射当前连接。
  - `install(uuid, channel, sink)`：先检查 `channel.isActive()`，**始终检查当前 channel 的 pipeline** `pipeline().get("unilogin_guard")`，缺失即 `addBefore("packet_handler", "unilogin_guard", new InboundGuard(uuid, channel, sink))`；绝不因 UUID 已存在而跳过；映射先发布（避免刚 addBefore 的早到包被判非当前而误丢），addBefore 失败回滚旧映射并返回 false；已有 guard 同 channel 幂等。
  - `isCurrent(uuid, ch)`：仅映射指向的 channel 为当前；`onInactive(uuid, ch)` 仅在映射仍指向该 channel 时移除（旧连接迟到关闭不会摘掉新会话映射）；`isInstalled(uuid)` 动态校验映射 channel active 且 pipeline 真有 handler（ForgeEvents fallback 判据改用此，不再信任静态集合）。
- **`InboundGuard` 绑定连接**：构造 `(uuid, channel, sink)`；`channelRead` 第一步 `if (!sink.isCurrentGuardChannel(uuid, channel)) { release(msg); return; }` —— 旧连接的 guard 变惰性（迟到包全部静默丢弃，不能驱动新会话的 locale/聊天/命令/resync）；随后才处理 C15→`onClientLocale`、锁定 C01→`onInboundChat`、C07/C08→`resyncBlock`（`shouldResyncBlock` 负坐标规则保留）；`channelInactive` 回调 `onGuardChannelInactive(uuid, channel)` 条件清理映射。
- **Runtime 接线**：`UniLoginRuntime implements InboundGuard.Sink`（`isCurrentGuardChannel/onGuardChannelInactive/onInboundChat(UUID,String)/isLocked/onClientLocale/runOnMain/resyncBlock`）；`installInboundGuard(player,uuid)` 通过 `findGuardChannel(player)` 取**本连接** channel → `guardRegistry.install(...)`；成功后把 channel 记到 `AuthSession.guardChannel`；失败仍由 `onPlayerJoin` fail-closed `kick(ERR_SERVER_BUSY/internalError)`。
- **离场/重连时序**：`onPlayerLeave(player)` 先解析该玩家自己的 channel 并 `guardRegistry.onInactive(uuid, leavingChannel)`；若该连接 channel ≠ 当前 session 的 `guardChannel`（即旧连接在被同 UUID 新连接取代后才触发 Logout），只摘自己的映射并 **return**，不关闭/移除新 session、不动 pending 状态。正常离场（owner 连接）照旧清理。
- **保留**：task-88 HUD/actionbar sh-59、KICK/断开 `onDisconnectedScreen` 清理、负坐标 resync、actionbar/i18n/late-locale、void 单 WARN lockdown、其余保护逻辑均未改动。
- **回归测试**：新增 `GuardReconnectProbeTest`（3 tests，见 §2）——用真实 Netty `EmbeddedChannel` 构建 `[unilogin_guard, packet_handler, ...]` 入站链，直接跑生产 `GuardChannelRegistry` + `InboundGuard`：
  - 同 UUID 断开→重连 ×3：每次新 channel 都装上 guard；C07/C08 负坐标被丢 + resync 坐标正确；C08 物品使用不 resync；C01 仅路由 `onInboundChat` 不转发（含密码不回显）；C15 `zh_CN` 到 `onClientLocale` 且照常转发；
  - 旧 channel 未关闭时同 UUID 新连接：旧 guard 完全惰性（不转发/不 resync/不路由聊天）；旧 channel 迟到关闭不影响新映射/新 guard；新连接继续拦截/resync；`locked=false` 时 C07 正常转发无 resync；
  - 同 channel 重复安装幂等；新 channel 必须重新安装（不再由 UUID 决定）；缺 `packet_handler` 的坏 pipeline 返回 false 且不替换工作映射。
  - **69 tests / 0 fail**。
- **验证边界（如实）**：`GuardReconnectProbeTest` 是 **packet-level raw reconnect 探针**（真实 Netty pipeline + 生产 registry/guard 实现；非完整 Minecraft/FML 客户端/服务端进程）。**真实 Java8 1.7.10 服务端 + 真实客户端同 UUID 多次重连**已在 jar `ee0f9631…` 上由 legacy-client 复测 PASS（§13.3）；本轮本地同时做 clean build + tests + Java8 dedicated smoke（`impl-legacy-smoke\server-java8-t92.log`：Done 1.251s、self-check passed、runtime initialized/ready、WAL checkpoint、stopped）。
- **构建/产物**：`./gradlew clean build` → `BUILD SUCCESSFUL in 1m 3s`；**69 tests / 0 fail**（Api4+BCrypt9+Policy12+Storage15+I18nConfig7+ProtocolVectors7+AuthSessionPrecheck4+UxFlowPolicy2+ResyncFilter2+ReminderText3+ClientDisconnectStateTest1+**GuardReconnectProbeTest3**）；jar `UniLogin-1.0.0-1.7.10-Forge.jar` **27,624,035 B**，SHA-256 **`ee0f96315e433985195597b23dd04b3926e800902524e5b0b8dd0229115aea11`**，7062 entries，major 52。

### 13.3 真客户端 / raw 复测结果补记（legacy-client，2026-12-25 03:52–05:15 CST，jar `ee0f9631…` / HEAD `f407a24`，`REPORT-TASK83-88-92.md`）
- **task-92 guardcheck（同服连续 3 个会话，同一 UUID LegacyE2E，不重启；会话 1=首连、2/3=重连）**：每次 `GUARDCHECK_TARGET (-391,3,-738)=minecraft:grass`；锁定态 raw `C07(0)` + 1.3s 后 `C07(2)`（负 X/Z）→ `guard_raw_c07_blocked_locked=true`（client grass == RCON grass，`server_block_gone=false`）；**无 ghost、RCON 不变**；每次切 zh + 迟到 `C15(zh_CN)` → `/login WrongPass_91` → `密码错误。` → `guardcheck_late_c15_locale_zh_on_this_session=true`（**三次均中文**；修复前重连为英文）；三次 `HARNESS_DONE code=0 step=4 checkFail=0`（`logs\ux4-new-guard-session1..3.log` / `-client.log`；截图 `screenshots\ux4-f407a24-guard\gc01_after_raw_c07.png`、`gc02_after_c15_zh_login_wrong.png`）。注：C0E/C02 未逐包 raw 另测，由 `GuardReconnectProbeTest`（EmbeddedChannel）+ 本次真实客户端 C07/C15/命令路径 + 既有 protect 佐证。
- **HUD/wide/KICK（`f407a24` hud 18 步 checkFail=0；`wide` 场景）**：`actionY=181`（`hotbarTop=218`、`chatReserveTop=192`）；h01（en）/h10（错密 1→2/2→1）actionbar 不压 guide/最新错密（历史 5+ 行时压更早历史行=原生堆叠限制，仅观察）；`wide` 1280×720 en→zh：scaled 640×360、actionY=301、zh `[ 注册 ]`/`剩余时间：117 秒 · 剩余次数：3`、无裁切（`logs\ux5-f407a24-wide.log`）；CHAT 第 3 次错密 `GuiDisconnected` 内部态 `hudEnabled=false/challenge=null/locked=false/kickPending=true`、回主菜单重连新会话正常（`logs\ux5-f407a24-hud.log`；截图 `ux4-f407a24-hud/` h01–h13、`ux4-f407a24-wide/`；`ux5-f407a24-uxgui.log` 32 步 checkFail=0）。
- **负坐标/正对照/持久（`protectneg` + `blockcheck`）**：见 §12.1 补记——C07/C08(clicked) resync、controller 无 ghost、认证后挖/放/重启持久 PASS；**唯一残留=raw C08 相邻 placed ghost**（`neg_unauth_place_ghost_cleared_after_resync=false`，仅 raw 注入；normal controller 无 ghost；正坐标同逻辑）→ task-98（§14）修复。
- **task-98 后的再次回归（jar `cb29624b`/`1f100b7`，`REPORT-TASK98.md`）**：`guardcheck` ×2（blockcheck 后再重连）均 `code=0 step=4 checkFail=0`——每次 raw C07 在 `(1832,1,-1012)=dirt` 被拦（client dirt == RCON dirt）、迟到 C15 zh → `/login` 错密 `[密码错误。]` 每次中文；`hud` step18 `checkFail=0`（actionY=181、chat 注册/登录各 1 绿字、CHAT 3 错 KICK 内部态清）；`blockcheck` 0（重启后重连真值）；服务端 tick error/NoSuchMethodError = 0（`logs\ux6-cb29624b-guard1/2.log`、`ux6-cb29624b-hud.log`、`ux6-cb29624b-blockcheck.log`、`ux6-cb29624b-server-final.log`）。
- **未在 `f407a24` 重跑**：`display=chat`/`interval=0`（最近通过于 c788772a；本轮未改语义）、`uxchat` 的 `/changepassword` 旧流程、`isolationMode=void`（默认 lockdown 未改）。环境注记：hud 两次在 CHAT `/login` 成功后 ~50s 因 dev 环境 OpenAL 崩溃（非产品；已归档）；一次新起服首连卡 `GuiConnecting` 旧轮已记录。

## 14. 修订 11（2026-12-25 05:18）：task-98 —— 取消未认证 C08 时回发相邻 placed 坐标的真实 S23

- **残留背景（legacy-client 真客户端/raw 回归，jar `ee0f9631`/HEAD `f407a24`，`REPORT-TASK83-88-92.md` §4）**：未认证 raw 注入 C08（use item/block place，负坐标如 `(-391,4,-737)`）被丢弃时，原实现只回发 **clicked/support** 坐标的 `S23PacketBlockChange`；客户端在 **相邻 placed 坐标**（clicked + face 偏移）的预测 ghost（dirt）未被清除：`neg_unauth_place_ghost_cleared_after_resync=false`（client dirt、RCON air）。normal controller 路径无 ghost（本地 `UniLoginPlayerController` 已封锁预测）；正坐标同逻辑（非负坐标特有）。
- **修复（`server/InboundGuard`）**：新增纯函数 `adjacentPlacement(clickedX, clickedY, clickedZ, face)`：
  - `face 0..5` 用 1.7.10 `EnumFacing.getFront(face)` 的真实 front offset：**DOWN(0)=y-1、UP(1)=y+1、NORTH(2)=z-1、SOUTH(3)=z+1、EAST(4)=x-1、WEST(5)=x+1**（1.7.10 的 EAST/WEST X 符号与直觉镜像，按 vanilla 枚举，与客户端放置预测一致）；
  - `face 255`（use item，无放置目标）及任何其他非法 face → **null**（只回 clicked，若 clicked 合法）；
  - 相邻坐标 Y 必须 0..255，越界（如 y=255+UP→256、y=0+DOWN→-1）→ null（只回 clicked）；X/Z 为负可正常生成（非哨兵）；
  - `channelRead` 中：仅当被丢弃的是 **C08** 且 clicked 坐标本身 `shouldResyncBlock` 通过时——先 `scheduleResync(clicked)`，再计算 `adjacentPlacement(...)`，其结果通过 `shouldResyncBlock` 时再 `scheduleResync(adjacent)`（主线程 `resyncBlock`→真实 `S23PacketBlockChange` 发给该玩家）。C07 仍仅 resync 目标；C02/其他不变；`locked=false`（已认证）C08 原样转发、不 resync（不误伤正常放置）。
- **测试（`GuardReconnectProbeTest` 4 tests，另 `ResyncFilterTest` 2 不变；共 70 tests）**：原三测期望更新（C08 face1 现在 clicked+clicked+adjacent 共 3 次 resync；旧通道/认证后计数相应调整）；新增 `cancelledC08ResyncsClickedAndFaceAdjacentPlacementCoordinates`：六个 face 均 clicked+placed 坐标正确（`(-10,64,-20)` 基准）、face255 仅 clicked、`(-1,-1,-1)` 无 resync、未知 face 仅 clicked、Y=0/255 边界（越界只 clicked；y=0+UP→1、y=255+DOWN→254 正常）、C07 仅 clicked（无 adjacent）、认证后 C08 转发且 0 resync。
- **构建/产物**：`./gradlew clean build` → `BUILD SUCCESSFUL in 1m 19s`；**70 tests / 0 fail**（Api4+BCrypt9+Policy12+Storage15+I18nConfig7+ProtocolVectors7+AuthSessionPrecheck4+UxFlowPolicy2+ResyncFilter2+ReminderText3+ClientDisconnectStateTest1+GuardReconnectProbeTest4）；jar `UniLogin-1.0.0-1.7.10-Forge.jar` **27,624,515 B**，SHA-256 **`cb29624bd1899443bad6e1b0c9613313811120c4f9046f9af1ec42092d48017f`**，7062 entries，major 52；Java8 dedicated smoke `impl-legacy-smoke\server-java8-t98.log`：Done 1.604s、self-check passed、runtime initialized/ready、WAL checkpoint、stopped。
- **真实客户端 / raw 聚焦复测（legacy-client，2026-12-25 05:19–05:34 CST，jar `cb29624b…`/HEAD `1f100b7`，`REPORT-TASK98.md`；归档 `D:\Project\UniLogin-scratch\client-e2e-legacy\`）——全项 PASS、无残留**：
  - **环境**：真实 Java8 Forge 1.7.10 客户端 RFG `runClient` + 真实 reobf 服务端（本 jar；fresh/同一世界、默认 `title/10/lockdown`；`ux6-cb29624b-protectneg.log`，`HARNESS_DONE code=0 step=13 checkFail=0`；`blockcheck` 0、`guardcheck`×2 各 0、`hud` step18 0；server tick error 0）。
  - **C08 双 ghost（核心）**：世界 2 `support=(1832,4,-1011)=dirt`、`placed=(1832,5,-1011)=air`、`side=1/UP`；client 同时伪造 support=air、placed=dirt → raw C08(clicked support, face UP) → **197ms** 后 `client support=minecraft:dirt (==RCON)`、`client placed=minecraft:air (==RCON)`；`neg_resync_c08_restores_packet_coord=true`、**`neg_resync_c08_restores_adjacent_placed_ghost=true`（task-98 修复生效）**、`neg_unauth_place_ghost_cleared_after_resync=true`。另一世界（support=grass、placed=air）：**159ms** 两坐标均恢复 `support=grass/placed=air`（`NEG_RESYNC_C08_BOTH_RESTORED ms=159`）。坐标 X 正、Z 负（`-1010..-1012`），同时覆盖旧 `bx>=0&&bz>=0` 过滤所跳过的「至少一轴为负」场景；正坐标由单测覆盖。
  - **C07 / C02 / controller 回归**：未认证 controller 挖无 ghost（dirt→dirt）；raw C07(0)+C07(2) → **159ms** client 恢复 dirt、`neg_resync_dig_restores_client_grass=true`/`rcon_truth=true`；未认证攻击 controller Pig 10→10；**raw C02 ATTACK** → 650ms 后 health 仍 10.0（`neg_raw_c02_attack_no_damage=true`）；chest 交互返回 false/保持；CHAT `/logout` 单条 `Logged out. [Window login]` + HUD Login 重显。
  - **正对照 / GUI / 持久**：认证后挖 `(1832,2,-1012)` → RCON air（820ms）；放 `(1832,5,-1011)=dirt` client+RCON；`save-all`+stop+restart 后 RCON `(1832,2,-1012)=air`、`(1832,5,-1011)=dirt`、`(1832,5,-1010)=chest` 均成功；`blockcheck` 重连真值 PASS；GUI 锁定 phase（`/login gui`）controller 放返回 false/无 ghost、raw C07 150ms 恢复 dirt、raw C08 150ms 恢复 support=dirt（`neg_gui_c07_resync_restores_dirt=true`、`neg_gui_c08_resync_restores_support=true`）。
  - **再次重连/HUD 回归**：`guardcheck`×2（重连后每次 raw C07 被拦+client==RCON、迟到 C15 zh→`密码错误。` 中文）全过；`hud` step18：`actionY=181`、chat `/register`/`/login` 各恰 1 绿字、3 错 KICK 内部态清；`HARNESS_DONE code=0`；截图 `screenshots\ux5-cb29624b-negative\`(8: n01–n08，含 `n03_negative_resync_c08_both_restored`)、`ux5-cb29624b-guard\`(2)、`ux5-cb29624b-blockcheck\`(1)、`ux5-cb29624b-hud\`(13: h01–h13)；artifacts `UniLogin-1.0.0-1.7.10-Forge-cb29624b.jar`。
  - **非 UP face 说明（如实）**：本次真客户端 raw C08 使用 face=UP(1)；其余 face 0/2/3/4/5 的 clicked+adjacent 坐标、face255 clicked-only、Y 边界、C07 仅目标、认证后 C08 转发，仅由 `GuardReconnectProbeTest.cancelledC08ResyncsClickedAndFaceAdjacentPlacementCoordinates` 单测覆盖（未逐个 face 真客户端实测）；审查确认 `adjacentPlacement` 与 1.7.10 `EnumFacing.getFront` 偏移一致。
  - **环境/工具注记（非产品）**：protectneg 首次运行 `attempt1-xpos-zneg-checkfail2` 因 harness 旧断言要求 `bx<0 && bz<0`，而本世界 X 正 Z 负（旧过滤仍会跳过），改为「至少一轴为负」后同世界重跑 `checkFail=0`；此前 `f407a24` 轮记录的 dev OpenAL 崩溃非产品。
  - **结论**：task-98 修复已被真实客户端/raw 探针证实；连同 §13.3，task-83/88/92/98 全部完成，无残留缺陷。

## 15. 修订 13（2026-12-26 04:24）：task-123 P0 —— 1.7.10 `LivingSetAttackTargetEvent` 非 @Cancelable 的非法 cancel（与 1.8.9 同源崩服）

### 15.1 实查结论（1.7.10 Forge 源码）
- `net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent`（1.7.10 Forge 10.13.4.1614）**没有 `@Cancelable` 注解**，类 javadoc 明确写 “**This event is not {@link Cancelable}**”；它 `extends LivingEvent`，字段 `public final EntityLivingBase target`，无 setter，经 `ForgeHooks.onLivingSetAttackTarget(entity, target)` 在 `EntityLiving.setAttackTarget()`（先赋值 `attackTarget` 再 post）与 `EntityLivingBase.setRevengeTarget()`（先赋值 `entityLivingToAttack` 再 post）中触发。
- FML 1.7.10 `Event.setCanceled(boolean)`：`if (!isCancelable()) throw new IllegalArgumentException("Attempted to cancel a uncancelable event")`；`isCancelable()` 默认 false，仅 @Cancelable 类由 `EventTransformer` 生成 true。→ 我们原来的 `ForgeEvents.onTarget` 在僵尸等以锁定玩家为目标时 `setCanceled(true)` **必抛 IllegalArgumentException**（ticking entity 崩服）；与 1.8.9 task-122 同构。旧 1.7.10 真客户端 116/116 未覆盖默认难度怪 targeting，故此前未暴露。
- **修复**：`onTarget` 不再调用 `setCanceled`。若 `e.target` 是锁定玩家：清 mob 的 `attackTarget`（`EntityLiving.setAttackTarget(null)`；若当前 attackTarget 正是 locked 玩家）并在 `getAITarget()`（1.7.10 `entityLivingToAttack`/revenge target 的 getter；`getRevengeTarget()` 在该版本不存在）为该 locked 玩家时 `setRevengeTarget(null)`；嵌套 setter 重发 `target=null` 事件被直接忽略，另有 `ThreadLocal<Boolean> CLEARING_TARGET` 防递归；异常仅吞 RuntimeException（保护不得崩 tick）。
- **已有 target 清**：新增 `LivingEvent.LivingUpdateEvent` handler（**不 cancel 该事件**；它本身是 @Cancelable 但只清字段、让 mob 继续 tick）：每 tick 对 `EntityLiving.getAttackTarget()` 与 `getAITarget()` 检查，若为 locked 玩家则清掉。覆盖：玩家被 `/logout`/重锁/重连前已被 mob 选为目标（不会触发新的 setAttackTarget 事件）；认证成功 `isLocked=false` 后停止清，AI 可正常重新选目标并伤害；玩家攻击 locked 目标仍由 `AttackEntityEvent`/`LivingAttackEvent` 拦截（未改）。

### 15.2 全仓 `setCanceled(true)` 事件审计矩阵（1.7.10 源码注解实查 + 测试锁定）
| # | 事件 / 位置 | 1.7.10 @Cancelable | 我们的处理 | 结论 |
| --- | --- | --- | --- | --- |
| 1 | `LivingSetAttackTargetEvent` — `ForgeEvents.onTarget` | **否**（javadoc 明示） | 原 `setCanceled(true)` → **改为清 attackTarget/AITarget（不 cancel）** + LivingUpdate 清扫 | **修复（P0）** |
| 2 | `PlayerInteractEvent` — `onInteract` | 是（类注解） | cancel + `useBlock/useItem=DENY` | 保留 |
| 3 | `AttackEntityEvent` — `onAttackEntity` | 是 | cancel | 保留 |
| 4 | `LivingAttackEvent` — `onLivingAttack` | 是 | 锁定玩家为受击者/攻击者 → cancel | 保留 |
| 5 | `LivingHurtEvent` — `onLivingHurt` | 是 | amount=0 + cancel | 保留 |
| 6 | `LivingFallEvent` — `onLivingFall` | 是 | distance=0 + cancel | 保留 |
| 7 | `EnderTeleportEvent` — `onEnderTeleport` | 是 | cancel | 保留 |
| 8 | `ItemTossEvent` — `onItemToss` | 是 | cancel | 保留 |
| 9 | `EntityItemPickupEvent` — `onItemPickup` | 是（`@Cancelable @Event.HasResult`） | cancel | 保留 |
| 10 | `PlayerDropsEvent` — `onPlayerDrops` | 是 | cancel | 保留 |
| 11 | `ServerChatEvent` — `onServerChat`（guard 失效 fallback） | 是 | cancel + 路由 onInboundChat | 保留 |
| 12 | `CommandEvent` — `onCommand`（guard 失效 fallback） | 是 | cancel + onFallbackCommand | 保留 |
| 13 | `GuiOpenEvent` — `ClientEvents.onGuiOpen`（client） | 是 | cancel（防弹窗） | 保留 |
| — | `LivingUpdateEvent` — 新增 `onLivingUpdate`（mob 目标清扫） | 是（但**不 cancel**，只清目标字段） | 不清事件/不冻结 mob | 新增（安全） |
| — | `EntityInteractEvent` / `BlockEvent.BreakEvent` | （源码为 @Cancelable，但本分支未订阅） | 未使用 | N/A |
- 审计测试 `ForgeEventCancelabilityTest`（2 tests）：断言上表 13 个（去重 12 个事件类；`LivingUpdateEvent` 不 cancel）被 cancel 的事件全部 `@Cancelable`；`LivingSetAttackTargetEvent` 非 @Cancelable、runtime `isCancelable()==false`、`setCanceled(true)` 必抛 `IllegalArgumentException`；`ForgeEvents.shouldClearTarget(locked, reentrant)` 策略。防未来回归。

### 15.3 客户端补充（lead 指出 1.8.9 同源 `helloSent` 状态 bug）核查
- 1.7.10 task-92 已有 `FMLNetworkEvent.ClientConnectedToServerEvent → ClientRuntime.onNetworkConnected() → resetForNewSession()`（handler 注册于 `ClientProxy.preInit` 的 FML bus；`NetworkDispatcher` 在每次 channel connect 时 post）；`onClientTick` 在 `!live` + GuiMainMenu/无屏时条件 `challenge!=null || authenticated || incompatible || kickPending || hudEnabled` 也会 reset；`ClientDisconnectionFromServerEvent`/`GuiOpen(GuiDisconnected)`/`!live` tick 则调 `onDisconnectedScreen()`。
- 本轮补全 `resetForNewSession`：新增清 `errorPh=Collections.emptyMap()` 与 `form=Frames.FORM_LOGIN`（原已清 `challenge/challengeAt/helloSent/authenticated/kickPending/incompatible/mode/guiOpen/guiShown/hudEnabled/pendingRequestId/retryUntil/errorKey`，并置 `holding=true、guiOpenedAt=0`）。
- 测试：`ClientDisconnectStateTest.kickThenMainMenuReconnectResetsHelloSentAndAllUiState`（新增，第 2 个 test）：模拟 kick 前/后残留 `helloSent=true、mode=CHAT、hudEnabled=true、holding=true、guiOpen/guiShown=true、incompatible=true、form=REGISTER、pending=9、retry=555、errorKey/errorPh` → `onDisconnectedScreen()` → `onNetworkConnected()` → 断言 `helloSent=false`（**新会话会重新发 ClientHello → `/login gui` 与 hello locale 生效**）、kickPending=false、hudEnabled=false、challenge=null、mode=0、authenticated=false、incompatible=false、guiOpen/guiShown=false、pendingRequestId=0、retryUntil=0、errorKey=null、errorPh={}、form=FORM_LOGIN、holding=true、isLocallyLocked()=false。

### 15.4 验证（本轮实际执行）与未验
- `./gradlew clean build` → `BUILD SUCCESSFUL in 1m 51s`；**73 tests / 0 fail**（Api4+BCrypt9+Policy12+Storage15+I18nConfig7+ProtocolVectors7+AuthSessionPrecheck4+UxFlowPolicy2+ResyncFilter2+ReminderText3+ClientDisconnectStateTest2+GuardReconnectProbeTest4+**ForgeEventCancelabilityTest2**）。
- jar `UniLogin-1.0.0-1.7.10-Forge.jar` **27,625,654 B**，SHA-256 **`f808e4ccd1820830d6a3d4ff016db1cbc922c63b9be552beb860450c9091d8b7`**，7062 entries，major 52。
- Java8 dedicated server（**difficulty=1、spawn-monsters=true**）smoke `impl-legacy-smoke\server-java8-t123-final.log`：Done 3.093s、`Set game difficulty to Easy`、`runtime API self-check passed`、runtime initialized/ready、WAL checkpoint、runtime stopped；无 UniLogin ERROR/异常。
- **待 legacy-client 真客户端/真服复测（已通知）**：默认 difficulty=1 下 zombie/skeleton/iron golem 靠近锁定玩家 30s+ 不崩、无 `Attempted to cancel a uncancelable event`/ticking entity stacktrace；mobs 不把 locked 玩家当 target/不造成伤害；锁定前已有 target（认证→mob 选中→`/logout` 重锁）被清；认证后 mob 正常 target/伤害（保护只对 locked 生效）；玩家攻击 locked 目标仍被拦；同 JVM kick→主菜单重连 `helloSent` 重置（`/login gui` + hello locale + HUD 正常）；既有 protectneg/guardcheck/HUD 回归。结果回来后补记本节并收尾 task-123。
- **未验/限制**：真实默认难度怪场景未在本轮本地运行（需真实客户端）；`ForgeEventCancelabilityTest` 为类注解/策略审计，不等价于运行时实体测试；`EntityWolf` 等极少数 override `setAttackTarget` 的 mob 在外层 setter 返回后可能保留其额外状态（如愤怒），但 target 已清、不会攻击锁定玩家（LivingAttack/Hurt 仍兜底）；`LivingUpdateEvent` 清扫对 **离线/未加载区块** 的 mob 不运行（其 tick 本身不发生，故不构成攻击风险，加载后首 tick 即清）；不改变认证后/正常玩家与怪物的 AI。若 legacy 复测发现问题将立即跟进。

## 16. 修订 14（2026-12-26 05:38）：task-131 P1 —— 重锁锚点悬空导致 vanilla `floating too long` 踢线

### 16.1 背景（legacy-client task-129 真客户端，jar `f808e4cc`/HEAD `d3c37c9`，默认 difficulty=1）
- 第 1 轮：锁定 31s（zombie×2+skeleton+IronGolem）health 20→20 不崩；`/register` 后 zombie 命中 20→17.5；地面 `/logout` 后 target 清、health=20、13s 无伤无崩、HUD 继续；再 `/login` 后 zombie 再伤 17.5 → PASS（task-123 修复验证）。
- **第 2 轮**：`/login` 后 zombie 将玩家**击退到半空**时立即 `/logout` → `enforceProtection` 首次捕获 `anchorY=p.posY`（空中）→ 服务端每 tick `onGround=true`/motion=0 但客户端持续 `onGround=false`（脚下无方块）→ vanilla `NetHandlerPlayServer` `floatingTickCount > 80`（~8s）→ 服务端日志 `T129Mob1 was kicked for floating too long!` ×2 → `Flying is not enabled on this server` → GuiDisconnected。地面 logout 因恰好贴地不触发（落点相关竞态）。

### 16.2 修复：`safeLockAnchorY`（按 1.8.9 task-130 hotfix 适配 1.7.10 API）
- `UniLoginRuntime.enforceProtection` 首次捕获锚点时改为 `s.anchorY = safeLockAnchorY(p)`（`anchorX/Z/dim/yaw/pitch` 仍取当前）。
- `safeLockAnchorY(EntityPlayerMP p)`：从 `floor(posY)`（夹到 255）沿当前 x,z 列向下扫描至 y=0，寻找最高满足：
  - **ground(y)**：`world.blockExists(x,y,z)`；`Block` 非空；`Material.isSolid() && !isLiquid()`；`Block.getCollisionBoundingBoxFromPool(w,x,y,z)` 恰为该整方块 `[x..x+1, y..y+1, z..z+1]`（full 1×1×1 collision cube；slab/fence/stairs 等部分方块不算）；**且**
  - **open(y+1) && open(y+2)**：两格均在 0..255、区块已加载，block 的 `Material` 非 solid 非 liquid（容纳 1.7.10 1.8 高玩家盒）。
  - 返回 `groundY + 1.0`；找不到（或异常/世界 null）→ 回退旧 `posY`（在异常时 WARN，不含敏感信息）。
- 纯函数 `findSafeGroundY(startY,minY,ground,open)` 与 1.8.9 参考同构（`min(255,startY)` 向下；`start<min`/null → `Integer.MIN_VALUE`）。
- 效果：**地面站立**（如 posY=4.0、地面块 y=3）→ 返回 3 → anchorY=4.0，与旧行为完全相同（dy=0，不传送）；**空中**（击退 posY=7.6、地面 y=3）→ anchorY=4.0 → `setPlayerLocation` 落到地面顶，客户端 `onGround=true`，floating 计数不增长。既有 `motion=0/fallDistance=0/onGround=true/health/fire/food/air` 处理不变（`setPlayerLocation` 后照旧清零）。
- **行为差异（如实）**：空中重锁不再停在击退高度，而是落到当前列最高安全地面（`groundY+1`）；认证后仍在落地点（lockdown 无“回原高度”语义）；仅 full collision cube 作地面（slab/fence 等部分顶面 → 回退旧 posY）；水/岩浆/无地面/未加载区块列 → 回退旧 posY。

### 16.3 其他 anchor 捕获点审计
- 全仓 `anchorX/Y/Z` 赋值只在 `enforceProtection`（grep 确认）；`anchored=false` 触发点：
  1. 新会话初始（默认 false）→ 首次 precheck 后 `enforceProtection` 捕获 → 走 `safeLockAnchorY`（join 时若在空中同样落地）；
  2. `doLogout`（`/logout`、admin/自助注销等所有重锁路径）→ 下一 tick 捕获 → 走 `safeLockAnchorY`；
  3. `onRespawn`（锁定中死亡重生）→ `anchored=false` → 下一 tick 捕获 → 走 `safeLockAnchorY`；
  4. 管理员 `forcelogin` 成功 → `anchored=false` 后立即 `finalizeSuccess`（变为 AUTHENTICATED，无锁定 tick；之后 `/logout` 再走 doLogout 捕获）。
- **认证成功/返回**：本分支 lockdown 不在认证时传送玩家（只解锁），无锚点捕获；“回原位”即锚点/落地点本身，不存在空中返回路径。`travelToDimension` 仅用于维度被改时拉回 `anchorDim`，随后 `setPlayerLocation(anchorX,anchorY,anchorZ)` 同一安全落点。

### 16.4 测试 / 构建 / 验证
- 新增 `SafeLockAnchorTest`（4 tests，见 §2）：平地铁块同 Y；空中/平台/块内扫描；低天花板/无地面回退 MIN；start 夹 255/边界/仅向下扫描。
- `./gradlew clean build` → `BUILD SUCCESSFUL in 47s`；**77 tests / 0 fail**（Api4+BCrypt9+Policy12+Storage15+I18nConfig7+ProtocolVectors7+AuthSessionPrecheck4+UxFlowPolicy2+ResyncFilter2+ReminderText3+ClientDisconnectStateTest2+GuardReconnectProbeTest4+ForgeEventCancelabilityTest2+**SafeLockAnchorTest4**）。
- jar `UniLogin-1.0.0-1.7.10-Forge.jar` **27,628,795 B**，SHA-256 **`4fd83b7dab4f08f31dd01cb718079f00009d9adeb74bb398ae3378287f1dca53`**，7064 entries，major 52。
- Java8 dedicated smoke（diff=1/Easy）`impl-legacy-smoke\server-java8-t131.log`：Done 1.395s、`Set game difficulty to Easy`、self-check passed、runtime initialized/ready、WAL checkpoint、runtime stopped、无 UniLogin ERROR/WARN。
- **待 legacy-client 真客户端复测（已通知）**：认证→zombie 击退中（health 变化/被抛起时）立刻 `/logout` → 重锁后 **13s+** 不出现 `floating too long`/`Flying is not enabled`、无 GuiDisconnected、health 不再降（20）、actionbar/HUD Login 继续、玩家落在地面（server/client posY=ground top）；**重复 ≥2 轮**（每轮 auth 后再 logout）；之后 `/login` 正常；地面 `/logout` 原位置/Y 不变；task-123 默认难度 AI（zombie/skeleton/iron golem 30s+ 不崩、不伤人、认证后可伤）、hello/kick 重连、UX/guard/protectneg 回归。结果回来后补记并收尾 task-131。
- **未验/限制**：空中重锁真客户端行为本轮未本地复跑（需真实客户端/击退时序）；只按 full collision cube 判定地面（部分方块/水/无地面回退旧行为）；x,z 不重新居中（可能靠边，与旧锚点一致）；极端情况下玩家跨方块边缘而当前列无地面 → 回退旧 posY；这些边界如实记录，若 legacy 复测发现新踢线会立即跟进。
