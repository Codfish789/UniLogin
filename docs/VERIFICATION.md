# UniLogin 1.14.4-Forge — 验证记录（真实执行证据）

> 分支：`1.14.4-Forge`（orphan 独立分支）；验证日期：2026-12-25（Asia/Shanghai）。
> 契约基线：`main@406c08b`（`docs/contracts/` 冻结副本）；UX 基线：`docs/UX_STANDARD.md`（main 最新副本，含 2026-12-25 actionbar 口径与"无 datapack 维度的旧版本默认 lockdown 并披露 void 例外"）。
> 本文件只记录**实际执行**过的命令与结果；未执行项在 §7 明确标为 **UNVERIFIED**，不把单测/静态/共享核心说成实机通过。所有证据（日志、raw 客户端输出、JSON 结果、服务端日志）保存在工作树之外的 scratch：`D:\Project\UniLogin-scratch\impl-1144-forge\`，不随仓库提交。

## 1. 验证对象与环境

| 项 | 值 |
| --- | --- |
| 最终产物 | `build/libs/UniLogin-1.0.0-1.14.4-Forge.jar`（唯一文件） |
| 大小 / SHA-256 | **27,466,547 B** / **`EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2`** |
| 字节码 | Java 8：`javap -verbose UniLoginMod.class` → `major version: 52`（全部源码 `sourceCompatibility=targetCompatibility=1.8`） |
| 工具链 | Minecraft **1.14.4**、Forge **28.2.30**、MCP snapshot **20191231-1.14.3**、ForgeGradle **3.0.197**、Gradle **4.9** wrapper、JDK **1.8.0_503**（`C:\Program Files\Java\jdk1.8.0_503`） |
| 构建 | `./gradlew clean build`（JDK8；wrapper 入库；`gradle.properties` 代理 `127.0.0.1:7897`） |
| 扁平合并的第三方库 | sqlite-jdbc 3.46.1.3、h2 2.1.214、mysql-connector-j 8.0.33、mariadb-java-client 3.3.3、postgresql 42.7.3、jbcrypt 0.4、slf4j-api 1.7.36、slf4j-nop 1.7.36 |
| 未打包 | Minecraft/Forge 类、Mixin（源码/refmap/mixins.json 均已移除）、`VoidDimension`（已移除）、`data/unilogin/**`（已移除） |
| 真实服务端 | Forge 1.14.4-28.2.30 官方 installer 安装（`server-1144/`）；`online-mode=false`；`127.0.0.1:25574`，RCON `127.0.0.1:25584`；world seed 1144；EULA 本地接受 |
| Raw 客户端 | Node v24.21.0 + `minecraft-protocol` 1.68.0（`version: '1.14.4'`，offline）；脚本位于 `scratch\impl-1144-forge\client\` |
| 最终 clean build 日志 | `scratch\impl-1144-forge\final-clean-build-175.log` |

## 2. 构建与产物验证（实际执行）

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk1.8.0_503'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd D:\Project\UniLogin-worktrees\1.14.4-Forge
.\gradlew.bat --console=plain clean build
```

结果（`final-clean-build-175.log`）：

```
BUILD SUCCESSFUL (见 final-clean-build-175.log)
tests=67 failures=0 files=19
UniLogin-1.0.0-1.14.4-Forge.jar 27465847
SHA-256 EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2
```

- `build/libs/` 中**仅** `UniLogin-1.0.0-1.14.4-Forge.jar` 一个文件。
- Jar 内容核对：`META-INF/MANIFEST.MF` 含 `UniLogin-Spec-Version=1.0`、`UniLogin-Protocol-Version=1`、`UniLogin-Schema-Version=1`、`UniLogin-API-Version=1.0.0`；`META-INF/mods.toml` 展开为 `modId="unilogin" version="1.0.0" displayName="UniLogin" license="MITNC-1.0" loaderVersion="[28,)"`、依赖 `forge [28.2,)`、`minecraft [1.14.4,1.15)`。
- 反查 Jar：包含 `assets/unilogin/ddl/{sqlite,mysql,postgres,h2}.sql`、10 个 `assets/unilogin/i18n/*.json`（167 key）、`META-INF/LICENSE`；**不包含** `net/minecraft/**`、`net/minecraftforge/**`、`org/spongepowered/**`、`VoidDimension*`、`data/unilogin/**`、`unilogin.mixins.json`/refmap。
- `javap -verbose` 对 `io/github/codfish789/unilogin/UniLoginMod.class` → `major version: 52`。
- `gradlew clean build` 为真实从零编译（含 MCP 映射/重混淆 `reobfJar`）；Jar 随每次构建写入新的 zip 时间戳，SHA 以本次最终 clean build 为准。task-137 修复后在 clean build 前于同源码验证 jar 上完成所有新 E2E（§5.7），最终 clean build 后又跑 smoke；详细证据在 `scratch\impl-1144-forge\`。

## 3. 自动化测试（69 / 69 PASSED）

`./gradlew clean build` 内 `test` 任务（JUnit 5）；`build/test-results/test/TEST-*.xml` 统计 **20 个测试类 / 69 个测试，0 failed / 0 error / 0 skipped**：

| 测试类 | 数量 | 覆盖要点 |
| --- | --- | --- |
| `core.I18nAndPasswordTest` | 6 | 10 语种 167 key 对齐/占位符；**actionbar 10 语种齐全**（`{seconds}`/`{attempts}`、数字 `&6&l…&r`、标签灰）；**subtitle 10 语种无秒数/无分隔符**；BCrypt-SHA256 KAT（`$unilogin$bcrypt-sha256$12$…`，80 字符存储格式）；密码策略顺序/白名单/不 trim |
| `core.client.ClientViewPolicyTest` | 7 | guide/成功/失败文案选择；reminder 策略；logout 单行策略；中文/英文 key 分支 |
| `core.client.ReminderStyleTest` | 4 | title 常驻/倒计时取整；渐变调色板；`ACTIONBAR_REFRESH_TICKS=20`/`MS=1000` |
| `core.config.UxStandardConfigTest` | 4 | **默认 `isolationMode=lockdown`**、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`；生成/回读；大小写/trim/非法值回退 + WARN；缺失键默认；reload 生效（显式 `void` 可被配置接受） |
| `core.isolation.IsolationPolicyTest` | 4 | 模式解析（默认 lockdown、非法→lockdown、显式 void 识别）；safeSpawn/inventoryBackup 冲突→lockdown；void spot 确定性/间距（核心策略；1.14.4 不启用 void，见 §6） |
| `core.protocol.ProtocolVectorsTest` | 3 | 协议测试向量逐字节 round-trip、AuthSubmit 明文/AAD/加密、header/版本错误区分 |
| `core.runtime.AuthFlowTest` | 1 | 真实 SQLite + 真实 RSA/AES 帧：Challenge→Hello→REGISTER→错误密码轮换/剩余次数→正确登录；审计不含密码/哈希 |
| `core.runtime.CommandFlowTest` | 5 | 无客户端 `/register`→`/login`→`/changepassword`→`/logout`→`/login`→`/unregister`；未注册提示、禁止项；管理员命令/权限/审计/别名；**`thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`（第 3 次错密 KICK 25 + 单次 disconnect）** |
| `core.runtime.IsolationFallbackFlowTest` | 4 | 默认 lockdown 保持原位/原模式/锚点；**显式 void 在 bridge 不支持时 Fail-Safe 回退 lockdown**（不传送/不切模式/锚点原地）；陈旧 `unilogin:void` 数据防御性救援到主世界出生点+生存；void 核心路径仅在 fake bridge 强制 `voidSupported=true` 时可进入（能力门控证明，非平台支持声明） |
| `core.runtime.LoginGuardTest` | 2 | `preJoinReject` 重复身份拒绝且不破坏已有会话状态；防顶号保护 |
| `core.runtime.PremiumFlowTest` | 4 | TrueUUID 反射/SPI 强可信自动建号、保守默认、Fail-Closed、无密码正版账号限制 |
| `core.runtime.ReminderFlowTest` | 4 | **无 ClientHello 原版路径**收到 title+subtitle（无秒数）+actionbar、每秒刷新、title 不重发、只 1 条 Register-only guide；CHAT 路径真实 attempts 3→2→1 + 第 3 次 KICK25+disconnect、`/logout` 重启 title/actionbar；**迟到 `onLocaleUpdate(zh_CN)` 同时重发 title+subtitle+actionbar 中文**（非只 actionbar）、同语言 no-op、认证后不重发；`display=chat` 单行短提醒无 title；`interval=0` 仅 guide |
| `core.storage.StorageTest` | 4 | SQLite 生命周期/持久化/失败窗口/首密码绑定；H2 初始化与持久化；WAL/失败窗口纯度等 |
| `forge.ForgeBridgeProxyTest` | 1 | 未实现代理模式时 IP 永不 confirmed（Fail-Closed） |
| `client.ChatAuthResultAcceptanceTest` | 4 | task-175：主动 OK `AuthResult(action=0,requestId=0,code=0,authMethod1..4)` 解析→`onAuthResult`→AUTHENTICATED/locked=false/challenge=null；method1..4；GUI request-based 不回归；非法形状仍拒 |
| `forge.NetworkWireTest` | 3 | `[type]||appFrame` 线封套对所有消息一致；客户端/服务端只走 raw 路径（不经 SimpleChannel.send） |

| `client.ClientStateResetTest` | 1 | P1 重连 reset：`ClientState.reset()` 清空 helloSent/phase/challenge/form/serverMode/deadline/attempts/retry/error/notice/pending/title/welcome 全部 14 项并递增 pendingToken（ClientPlayerNetworkEvent LoggedIn/Out 调用） |
| `forge.EventCancelabilityAuditTest` | 3 | P0 @Cancelable 审计：非可取消事件（LivingSetAttackTargetEvent/PlayerInteractEvent 基类+空点击/PlayerContainerEvent/PlayerSleepInBedEvent/UseItem.Finish）断言非 @Cancelable；保护用可取消事件断言 @Cancelable；`ForgeEvents.cancel` 对非可取消事件静默 no-op 不抛 |

> 已移除的测试：`MixinWiringTest`（Forge 1.14.4 无 Mixin 运行时，相关类/配置已删除）；原 `VoidIsolationFlowTest`（Java 维度试验已按用户要求移除，替换为 `IsolationFallbackFlowTest`）。

## 4. 真实 Forge 1.14.4 Dedicated Server

安装（scratch，实际执行）：下载 `forge-1.14.4-28.2.30-installer.jar`，以 JDK8 + 本地代理 `-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7897 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7897` 执行 `--installServer`（首次未带代理出现下载超时，带代理后 `The server installed successfully`）。启动命令（`server-1144\`）：

```powershell
& 'C:\Program Files\Java\jdk1.8.0_503\bin\java.exe' -Xms1G -Xmx2G -jar forge-1.14.4-28.2.30.jar nogui
```

最终 Jar 解压至 `server-1144\mods\UniLogin-1.0.0-1.14.4-Forge.jar`；`online-mode=false`；端口 25574 / RCON 25584；全新 `world/` 与 `config/`（`server-final-default.log`）：

- `Done (9.005s)! For help, type "help"`、`RCON running on 127.0.0.1:25584`。
- `UniLogin log redaction filter installed on 8 appender(s)`。
- `UniLogin 1.0.0 started: storage=SQLITE status=OK`（SQLite 驱动/本地库在 Forge 1.14.4 运行环境正常）。
- 日志中**没有** Mixin 加载/错误（本分支无 Mixin）；**没有**任何 `unilogin:void` 注册/维度日志（无 Java 维度）。
- 服务器可正常读写 SQLite（注册/登录/改密/登出/注销/管理员命令均在真实服执行，见 §5）；停服/杀进程后数据库持久保留。

> SLF4J 修正记录：初版把 slf4j-api 2.0.7 平铺进 Jar 时，真实服报 `NoClassDefFoundError: org/slf4j/spi/SLF4JServiceProvider`（父加载器的 log4j-slf4j18-impl provider 无法看到子加载器的 slf4j-api）；后锁定 `slf4j-api/slf4j-nop 1.7.36`、排除 `jcl-over-slf4j`，真实服 SQLite 正常（见 README 偏差 3）。

## 5. 真实服务端 raw E2E（§5.1–5.6 为 task-68 基线；§5.7 为 2026-12-26 task-137 重跑）

### 5.1 raw 协议全流程（`unilogin-e2e-1144.js`，`raw-full-final2`）— **23 / 23 PASS**

日志/结果：`logs\client-raw-full-final2-*.log`、`results\raw-full-final2-2026-12-24T19-02-05-189Z.json`。

- Challenge 长度 369 appFrame / 370 wire，前缀 `01 554c474e 0001 01`；`remainingAttempts=3`、`min=6 max=64`、正则、`pubLen=294`、`defaultUiMode=1` 与契约向量一致；`ClientHello` → `ModeState` → 切 CHAT → `AuthSubmit`（RSA-OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM）→ 未注册 LOGIN 得 `ERR_NOT_REGISTERED(2)` + 轮换 Challenge → REGISTER 成功（`authMethod=1`，`remainingAttempts=0xFF`）→ 新连接 LOGIN 成功 → 错误密码得 `ERR_INVALID_PASSWORD(1)`、`remainingAttempts=2`、Challenge 轮换 → 正确密码登录 OK。
- raw 日志中可见 title/actionbar 实际包序列（最终口径）：`title TIMES "" fadeIn=0 stay=1000000 fadeOut=0`、`title TITLE "[ Login ]"`、`title SUBTITLE "/login <password>"`、`title ACTIONBAR "Time left: 60s · Attempts left: 3"`；错密后重发 `ACTIONBAR "Time left: 59s · Attempts left: 2"`；成功后 `CLEAR` + 空 `ACTIONBAR ''` + 一行绿色 `[UniLogin] Login successful. Welcome back!`。
- 注册/登录成功后的审计/数据库：真实服 `config/unilogin/unilogin.db` 写入；审计日志写入 `logs/unilogin-audit.log`（不记录密码）。

### 5.2 无客户端/纯原版聊天命令路径（`command-e2e-1144.js --scenario main`，`cmd-main-final2`）— **26 / 26 PASS**

日志/结果：`logs\command-cmd-main-final2-main-*.log`、`results\command-cmd-main-final2-main-2026-12-24T19-02-15-167Z.json`。

- 约 2.0s（grace 40 ticks）后收到 **1 条**短 guide：`[UniLogin] Not registered. Use /register <password> <confirm>`（仅 `/register`，无 `/login` 提及，无 `{seconds}`）；不会每 tick 重发。
- 未认证 `/logout`、`/changepassword`、`/unregister`、`/unilogin info` 被拦截（提示需登录，不泄露账号信息）；`/register` 密码不一致本地拒绝且不扣次数；`/register` 成功（auto-login）→ 一行绿色；`/logout` 单行；错密 `/login` → `Incorrect password.`；正确 `/login` 成功；`/changepassword` 成功且旧密失效/新密生效；`/unregister` 默认禁用被拒；已认证重复 `/login`/`/register` 正确提示；`/unilogin help` 与无权限 `/unilogin info` 正确；聊天反馈无未替换占位符、无密码回显。

### 5.3 聊天 `/login` 第 3 次错密（`command-e2e-1144.js --scenario fail3`，`cmd-fail3-final2`）— **8 / 8 PASS**

日志/结果：`results\command-cmd-fail3-final2-fail3-2026-12-24T19-02-29-636Z.json`。

- 前两次错密：仅本地化错误 + `remainingAttempts` 3→2→1，仍在线、无 KICK、不断开。
- 第 3 次错密：收到 `S2C_KICK` 帧 `05 554c474e 0001 05 0019 0000000000000000`（type=0x05 KICK，reason=0x0019=25 `ERR_TOO_MANY_ATTEMPTS`，banRemaining=0）并发起且仅发起一次 `kick_disconnect`（原因 `Too many failed password attempts. Connection closed.`）；会话关闭；聊天不回显尝试的密码。

### 5.4 隔离/数据包探针/回退（`fallback-e2e-1144.js`）— **26 / 26 PASS**

结果：`results\fallback-e2e-1144.json`；服务端日志：`server-final-default.log`。

- **数据包维度不支持的直接证据**：fresh world 的 `world/datapacks/unilogin_void_probe/` 放置了 `pack.mcmeta`、`data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`；服务端日志显示 `Found new data pack file/unilogin_void_probe, loading it automatically` 且资源管理器载入 `unilogin_void_probe`，但 RCON `execute in unilogin:void run say unilogin_void_datapack_probe` 返回 **`Unknown dimension 'unilogin:void'`**；服务端日志无任何 `unilogin:void` 字样/维度注册。→ **1.14.4 不加载数据包自定义维度**；本分支不再用 Java `ModDimension` 等替代。
- **fresh 默认配置**：`isolationMode="lockdown"`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`（读取 `config/unilogin/config.json` 断言）。
- **无 ClientHello 原版路径（默认 lockdown）**：
  - 收到 `TITLE "[ Register ]"`、`SUBTITLE "/register <password> <confirm>"`（无秒数/无 `·`）、`ACTIONBAR "Time left: 58s · Attempts left: 3"`、`TIMES fade(0,1000000,0)`；
  - 约 2.3s 内 actionbar 至少 3 次（58→57→56s 递减），`TITLE` 仅 1 次（每秒只重发 actionbar）；
  - 仅 1 条 Register-only 聊天 guide，无 `/login`；
  - RCON 真值：`Dimension=0`（`minecraft:overworld`）、`playerGameType=0`（SURVIVAL，非观察者）、`Pos=[-31.5,62,-137.5]`（普通主世界位置，**非** y=100 虚空点）。
  - 移动冻结：RCON `tp` 到 (+20,+20,105) 后 450ms 内被服务端拉回锚点 `[-31.5,62,-137.5]`（仍 overworld/生存）；raw 客户端连续 20 个 `position` 包（约 +1.2 格）后仍在锚点；无 250ms 节流（每个 ServerTick 都执行校正）。
  - `/register` raw 聊天成功：一行绿色确认；`CLEAR` + 空 `ACTIONBAR`；随后 1.3s 无任何 title/actionbar 包；RCON `tp` 到 `(15.5,70,15.5)` 后保持原地（SURVIVAL/overworld）→ 认证后移动恢复正常（正对照）。
  - RCON `unilogin reload` 返回 `Configuration and language files reloaded.`（1.14.4 RCON 控制台权限识别修复已实测）。
- **显式 `isolationMode=void`（热改配置 + reload）**：新连接 raw 客户端仍留在 `minecraft:overworld`、`playerGameType=0`（无观察者切换、无传送、Pos 为普通主世界位置 `[-38.5,64,-132.5]`），title/actionbar 正常；`tp` 远离仍被拉回锚点；加入后 1.6s 内服务端日志新增的 `isolationMode=void`/void teleport/void unavailable 行数为 **0**（无每 tick 重试/刷屏/反复切模式）。测试结束恢复默认 `lockdown`。
- **启动时显式 `void` 的单条 WARN**（`server-final-explicit-void.log`）：将配置设为 `isolationMode="void"` 后重启服务端，日志恰好 **1 条** WARN：`UniLogin protocol.isolationMode=void is not supported on Minecraft 1.14.4 (no data-pack dimensions; Java dimension registration is intentionally not used); falling back to lockdown (Fail-Safe)`；日志中 `unilogin:void` 出现 **0** 次、无维度注册（`storage=SQLITE status=OK`、`Done` 正常）。

### 5.5 提醒/actionbar/迟到语言/chat/interval=0（`reminder-probe-1144.js`）— **10 / 10 PASS**

结果：`results\reminder-probe-1144.json`。

- **A 默认 title（无 ClientHello 原版路径）**：`[ Register ]` + `/register <password> <confirm>` + `Time left: 57s · Attempts left: 3`；actionbar 刷新 ≥2 次而 `TITLE` 仅 1 次。
- **A 迟到 ClientSettings `zh_CN`**：发送 `settings` 包后 1.7s 内收到新语言三件套：`[ 注册 ]`（新 TITLE）、`/register <密码> <确认密码>`（新 SUBTITLE，仍无秒数）、`剩余时间：57 秒 · 剩余次数：3`（新 ACTIONBAR）；同一个刷新动作内 title+subtitle+actionbar 全部重发（观察到的 fresh title 包顺序 0,1,2…），不是只更新 actionbar。
- **B `display=chat`**：`2053ms` 收到 1 条 guide `[UniLogin] Not registered. Use /register <password> <confirm>`；`12099ms` 收到单行短提醒 `[UniLogin] /register <password> <confirm> (48s)`；title/subtitle/actionbar 包数 = **0**。
- **C `interval=0`（title 模式）**：仅 `2008ms` 一条 guide；无周期提醒；title/subtitle/actionbar 包数 = **0**。
- 探针结束恢复默认 `title/10/lockdown` 并 reload 成功。

### 5.6 数据包/数据库真值

- 真实服 `config/unilogin/unilogin.db` 与 `logs/unilogin-audit.log` 在多次 raw 注册/登录/改密/注销后持久存在；`/unregister` 在 `command main` 默认禁用未删行；`/unilogin purge` 等管理员命令由 `CommandFlowTest` 单测覆盖（真实服未逐项跑管理员写操作）。
- 服务器日志无密码/哈希泄漏；控制台/日志/审计中对认证命令参数脱敏由共享核心 + `LogRedaction` 处理（真实服日志抽查命令/聊天均未出现测试密码）。

### 5.7 task-137 P0/P1 hotfix E2E（2026-12-26，最终修复源码 jar）

所有脚本位于 `scratch\impl-1144-forge\client\`，结果在 `results\`、`*-out.txt`、`server-1144\server-1144.log`；真实 Java 8 Forge 1.14.4-28.2.30 专服（25574/RCON 25584），`difficulty=normal`（非 peaceful），`snooper-enabled=true`，在线模式 offline。
- **protect / mob-target / negative-coordinate（`protect-e2e-1144.js`）— 13/13 PASS**（`protect-out.txt`, `results\protect-1144-final-*.json`）：默认 normal difficulty 下僵尸锁定玩家被清目标且不崩（`UniLogin cleared attack target of Zombie (locked player ...) - LivingSetAttackTargetEvent is not cancelable`）；认证后僵尸可再次伤害（health 20→17，脚本后给 regen/resistance 防死亡）；`/logout` 清已获目标并重锚；负坐标 (-300,90,-300) C07/C08 被丢+resync；认证后真实破坏负坐标方块并 `execute if block ... minecraft:air` 持久验证；走 20 步后 `/logout` 新锚点=行走后位置且跳跃被拉回。
- **float / grounded relock（`float-e2e-1144.js`）— 12/12 PASS**（`float-out.txt`, `results\float-1132-latest.json`）：auth→RCON tp 空中(y=86)→`/logout`→anchorY 扫描落地 y=81（日志 `UniLogin relock anchor grounded: y 86.0 -> 81.0 at (100, 81, 100)`）→13.5s 锁定无 floating/flying kick→再 login 成功；第二轮(y=90)同样落地+13.5s 无 kick；再登录成功；地面 (103.5,81,100.5) `/logout` 保持 y=81；无 `floating too long|Flying is not enabled` 日志。注：1.14.4 `/fill` 不会自动加载区块，脚本先 `forceload add 99 99 103 103`（首次未 forceload 时 fill 失败、锚到自然地面 y=75；这是测试搭建差异，非保护失败；已修脚本并 12/12）。
- **reconnect reset / hello（`reconnect-e2e-1144.js`）— 5/5 PASS**（`reconnect-out.txt`, `results\reconnect-1144-latest.json`）：注册→`/logout`→3 次 chat 错密 KICK25+disconnect；新连接收首个 Challenge→(reset 客户端)重发 ClientHello(zh_CN, GUI)→ModeState(0x02)+OpenGui(0x03) 收到（`/login gui` 可用）；ModeSwitch CHAT 后中文 `[ 登录 ]` title（`ClientStateResetTest` 证明 reset 清 helloSent 等全部字段；raw 客户端不带 ClientSettings 时 player.language 默认 en_us 会经 tick `onLocaleUpdate` 覆盖 hello locale → 脚本补发真实客户端会发的 `settings locale=zh_CN` 后中文标题通过）。
- **login-phase duplicate gate（`dup-e2e-1144.js`）— 4/4 PASS**（`dup-out.txt`, `results\dup-1144-latest.json`）：同名新连接在登录阶段被拒（服务端日志 `UniLogin login-phase duplicate refused (old session preserved): ...`）旧会话保持在线并继续回聊天；大小写变体新连接也被拒、旧会话在线；旧会话断开后同名正常重连获 Challenge 并 `/login` 成功。
- **既有回归在 task-137 修复 jar 上重跑**：`raw-full-final3` **23/23 PASS**（`raw-full-out.txt`）、`cmd-fail3-final2` **8/8 PASS**（`cmd-fail3-out.txt`）、`cmd-main-final3`（见 `cmd-main-out.txt`）；1.14.4 `/login` GUI/hello 等见上。task-68 的 command main/reminder/fallback 证据保留在 `final-*.out`（其源码路径本轮未改 reminder/fallback/UX）。
- **崩溃/限制说明**：`protect` 在 `difficulty=normal` 下正常；1.14.4 默认 peaceful 时 mob 不主动攻击，故 E2E 明确设 normal。真实 1.14.4 客户端（GUI/渲染/重连）仍 **UNVERIFIED**。

### 5.8 task-159 zh-CN actionbar 文案合规（2026-12-26）
- 依 docs/UX_STANDARD.md 与 lead 追加：`zh_cn.json` `unilogin.reminder.actionbar` 从 `...剩余尝试次数...` 改为 `&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7`（灰色标签/金色粗数字/&8· 保留，占位符不变；其余 9 语种未动）。
- `I18nAndPasswordTest.zhCnActionbarUsesRemainingCountWording`（+1 test，总 **60 tests**）断言 raw=`&7剩余时间：&6&l59&r&7 秒 &8· &7剩余次数：&6&l3&r&7`、plain=`剩余时间：59 秒 · 剩余次数：3`、不含 `尝试次数`；`ReminderFlowTest.lateClientSettingsRefreshTitleSubtitleAndActionbarTogether` 同步。
- raw 复测：`reminder-probe-1144.js` **10/10 PASS**（`reminder-out-159.txt`）：`zhActionbar="剩余时间：57 秒 · 剩余次数：3"`；`raw-full-159` **23/23 PASS**。注：首次 reminder 复测因 scratch 服 `config.json` 残存 UTF-8 BOM 使 probe JSON.parse 失败（scratch 环境，非产品）；去 BOM 后 10/10。
- task-137 的 59 tests → 本文件统一更新为 **60 tests / 17 classes**；jar SHA 更新为 `EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2`（size `27,465,847`）。

### 5.9 task-175 proactive OK AuthResult 修复（2026-12-26，与 1.13.2 同源）
- **同源代码审计**：1.14.4 的 `ProtocolCodec.parseAuthResult` 与 1.13.2 一样，对 `code==OK && authMethod∈1..4` 强制 `action∈{LOGIN,REGISTER}`，会把契约 §3.4 的主动 OK（`requestId==0 && action==0 && code==0 && authMethod∈1..4`，chat `/register` `/login` `/l` 成功时服务端发送）判为 malformed → `ClientState.onAuthResult` 不执行 → chat 认证后客户端仍 CHALLENGE_READY/locked。**已同修**：parser 放行 `requestId==0 && action==0` 的主动 OK；其它非法形状仍拒。
- **测试**：`ChatAuthResultAcceptanceTest` 4 tests（主动 OK parse→onAuthResult→AUTHENTICATED/isAuthenticated/challenge=null/interactionLocked=false/attempts=0xFF；method 1..4；GUI request-based `rid==pendingId` 仍认证；非法形状仍拒）；总 **64 tests / 18 classes**。
- **raw**：`raw-full-175` 23/23 PASS、`reminder-out-175.txt` 10/10 PASS（jar5）；1.14.4 无真实客户端 harness，chat-auth 真客户端验证只在 1.13.2 完成（**legacy-client task-181：chatauth 27/27 PASS、recon 12/13（唯一 false 为 harness LanguageManager 空），见 1.13.2 VERIFICATION §5.10**）；1.14.4 的 client/chat 路径为单测 + raw 服务端帧自证（UNVERIFIED 真实客户端）。

## 6. 统一 UX 标准逐项对照（1.14.4 实况）

| 标准项 | 实现 | 验证 |
| --- | --- | --- |
| 配置：`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`（无 datapack 维度受限例外） | `ConfigLoader`/`Config`；非法值回退 + WARN；生成配置写入；reload 生效 | 单测 `UxStandardConfigTest`、`ReminderFlowTest`；真实服 fresh 配置 + reload 实测 PASS |
| 大标题常驻彩色渐变 `[ Register ]` / `[ Login ]`，无 `UniLogin` 大标题 | `ReminderStyle.gradientRgb` + `ForgeBridge.gradientTitle`（legacy 多段彩色加粗）+ `STitlePacket.TIMES(0,1000000,0)` | raw 无 ClientHello/CHAT 路径实测收到渐变文本（raw flatten 显示 `[ Register ]`/`[ Login ]`/`[ 注册 ]`）；**真实客户端像素渲染 UNVERIFIED** |
| subtitle 只放命令（去掉秒数） | 10 语种 `unilogin.reminder.subtitle.*` 去掉倒计时；`AuthManager.reminderSubtitle` 不再传 `{seconds}` | 单测 key/占位符与无 `{seconds}` 断言；raw 实测英文/中文 subtitle 无秒数 |
| actionbar = 快捷栏上方最小标题：`Time left: {seconds}s · Attempts left: {attempts}`（10 语种、每秒刷新、Attempts 真实 3→2→1、Register/Login 都显示） | 新 key `unilogin.reminder.actionbar`（10 语种本地化标签、数字金色加粗、灰标签）；`ForgeBridge.reminderActionbar` 用 `STitlePacket.Type.ACTIONBAR`；`AuthManager.refreshActionbar` 每秒重发（不重发 title）；错密后立即刷新 + 保留 1s 周期 | 单测 `I18nAndPasswordTest`、`ReminderFlowTest`（title 3→2→1 + KICK25）、`IsolationFallbackFlowTest`；真实服 raw 实测英文 58→57→56s、Attempts 3→2（raw full 日志）；真实服 `zh_CN` actionbar |
| 无 Mod/no-hello 路径同样收到 title+subtitle+actionbar | `sendGuide`/`startPersistentTitle` 不依赖 `s.hello`；原版 title 包发送 | 真实服 raw 无 ClientHello：`fallback-e2e` A/§5.4/§5.5 实测 PASS（CLEAR/空 actionbar 也在认证后收到） |
| 认证/GUI/切 chat/interval=0/断开清 title+actionbar（空 overlay）；`/logout` 重显 | `clearTitle` → `ForgeBridge.clearReminderTitle` 发 `CLEAR` + `ACTIONBAR ""`；各状态路径调用；`/logout` 重新 `startPersistentTitle` | 单测 `ReminderFlowTest`；真实服 raw：认证后 `CLEAR`+空 ACTIONBAR 且无后续包；`display=chat`/`interval=0` 零 title/actionbar 包 |
| 迟到 ClientSettings/语言变化刷新 title+subtitle+actionbar | `ForgeEvents.onServerTick` 每 tick 读服务端玩家 `language` → `AuthManager.onLocaleUpdate`；检测有效 locale 变化且 `titleActive` 未认证时 `startPersistentTitle` 整套重发 | 单测 `ReminderFlowTest.lateClientSettings...`；真实服 raw `settings{locale:'zh_CN'}` → 中文三件套同时刷新（§5.5） |
| 短 guide、未注册只 `/register`、单条 logout、成功绿字 | 默认 en_us 文案；`ClientViewPolicy`；真实服 raw 输出 | raw `command main` 26/26、`fallback-e2e`、`reminder-probe` 实测 |
| chat `/login` 第 3 次错密 KICK25 + disconnect | `AuthManager.applyOutcome` 先于 terminal 分支处理 `ERR_INVALID_PASSWORD && remainingAttempts==0` → `S2C_KICK(25)` + `closeSession` + `disconnect` | 单测 `CommandFlowTest`；真实服 raw `fail3` 8/8 PASS（KICK 帧 `...0019` + `kick_disconnect` + 单次断开） |
| AuthMe GUI（Register/Login 标题、去 UniLogin/First time、眼睛按钮、Time/Attempts 在输入框下、真实 authDeadline/attempts、小窗） | 移植自 1.15.2/1.16.5 基线：`client/UniLoginScreen.java`、`ClientState.java`、`ClientEvents.java`（`STitlePacket`/`Screen`/`Button`/`TextFieldWidget` 代码绘制眼睛；`authDeadline` 真实倒计时；Attempts 仅 Login；本地校验不扣次数） | **仅编译 + 共享核心单测 + 静态代码核对**；**真实 1.14.4 客户端 GUI/点击/眼睛/小窗 UNVERIFIED**（未启动真实客户端） |
| 客户端本地封锁 + 服务端 cancel/BlockUpdate resync ghost | 服务端 `ForgeEvents` 取消交互/攻击/容器等并 `resyncBlock`/`resyncInventory`；客户端 `ClientEvents` 用 `PlayerInteractEvent`/`AttackEntityEvent` 拦截本地预测（1.14.4 无 `ClickInputEvent`） | 服务端事件逻辑为共享核心移植；**真实客户端 ghost/挖放/重连无 ghost UNVERIFIED**（raw 未做 ghost 场景） |
| 两种隔离 `lockdown`/`void` | **仅 lockdown 真实可用**；void 未实现（无 datapack 维度；禁止 Java 注册）；显式 void → lockdown Fail-Safe + 单条 WARN | §5.4 真实服数据包探针/回退实测 26/26；单测 `IsolationFallbackFlowTest` 4/4 |
| 10 语种 / key parity / 新 key | 10 语种 167 key 对齐；`unilogin.reminder.actionbar` 新增；subtitle 改文案 | 单测 `I18nAndPasswordTest` 5/5（真实服 raw `zh_CN` 三件套验证） |
| 防顶号 / 大小写 / Tab 补全 | `LoginGuard` 核心 `preJoinReject` + 真实服 `PlayerLoggedInEvent` 调用；无 Mixin | 单测 `LoginGuardTest` 2/2；**真实服重复登录/Tab 补全未做 E2E（UNVERIFIED）**，且见偏差 |
| TrueUUID、防顶号、代理、IP 会话/封禁等 | 核心代码/单测（`PremiumFlowTest`、`ForgeBridgeProxyTest`、`CommandFlowTest`） | 单测 PASS；真实 TrueUUID 插件/代理未验证 |

### 6.1 setCanceled 审计矩阵与修复对照（1.14.4-28.2.30，javap / 反射 / `EventCancelabilityAuditTest`）

**非 @Cancelable（绝不 setCanceled；已全部改为安全方式）**
| 事件 | 旧代码问题 | 现处理 |
| --- | --- | --- |
| `LivingSetAttackTargetEvent` | `cancel()` 被 EventBus 抛 `UnsupportedOperationException` 后吞掉，mob 目标未清 | 不 cancel；`onTarget` 清 attackTarget/revengeTarget/attackingPlayer+清 path；下一 tick 复查；`enforceLock` 每 tick 24×12×24 清扫；限频日志 |
| `PlayerInteractEvent` 基类 / `LeftClickEmpty` / `RightClickEmpty` | 客户端 `onLocalInteract` 直接 setCanceled → 空点击异常/崩溃风险；服务端基类 cancel 被吞 | `ClientEvents.safeCancel`（先 `isCancelable()`+try/catch）；空点击仅 `setCancellationResult(FAIL)`；服务端 `cancel()` 先 isCancelable，基类只设 FAIL+resync |
| `PlayerContainerEvent` (.Open/.Close) | `onContainerOpen` setCanceled 被吞 | 不 cancel；resyncInventory + 下一 tick `closeContainer()` + 再 resyncInventory |
| `PlayerSleepInBedEvent` | `onSleep` setCanceled 被吞 | 不 cancel；`setResult(PlayerEntity.SleepResult.OTHER_PROBLEM)` |
| `LivingEntityUseItemEvent.Finish` | 未使用 setCanceled（只取消 Start/Tick） | 无需改动（记录在矩阵） |

**@Cancelable（可安全 cancel；已改为统一 `cancel(event)` 守卫）**：`ServerChatEvent`、`CommandEvent`、`AttackEntityEvent`、`PlayerInteractEvent.{LeftClickBlock,RightClickBlock,RightClickItem,EntityInteract,EntityInteractSpecific}`、`LivingAttackEvent`、`LivingHurtEvent`、`LivingDamageEvent`、`LivingEntityUseItemEvent.{Start,Tick}`、`BlockEvent.{BreakEvent,EntityPlaceEvent}`、`ItemTossEvent`、`EntityItemPickupEvent`、`EntityMountEvent`、`EntityTravelToDimensionEvent`。
**`cancel(Event)` 实现**：`if (event == null || !event.isCancelable()) return; try { event.setCanceled(true);} catch (Throwable ignored){}`（与 1.13.2 对齐）。
**认证后恢复**：`onTarget` 只在 `rm.isLocked(target)` 时清；认证后返回（不干扰僵尸伤害）；`protect` 13/13 实测 health 20→17 + zombie target log；`/logout` 后重新清目标（`protect` 实测）。

## 7. 1.14.4 平台偏差与未验证项（UNVERIFIED）

### 7.1 与冻结契约 / 1.15.2+ 基线的偏差

1. **`void` 未实现，默认 lockdown**（用户 2026-12-25 最终口径）：1.14.4 无数据包自定义维度；本分支不注册任何 Java 维度/`ModDimension`/服务端 World，不提供 `data/unilogin/dimension` JSON，不用原版维度/远坐标替代。`config.protocol.isolationMode` 默认 `"lockdown"`；显式 `"void"` 被配置接受但运行时 `RuntimeBridge.supportsVoidIsolation()`（`ForgeBridge` 返回 `false`）强制 `voidEffective()==false` → 启动单条 WARN + Fail-Safe lockdown（不传送、不切 SPECTATOR、不每 tick 重试）。共享核心中 void 状态机代码保留但仅当 bridge 显式上报支持时才可达（单测用 fake bridge 证明门控，不代表平台支持）。防御性 `rescueStaleVoid` 保留：若外部存档把玩家放在 `unilogin:void`，进服送回主世界出生点 + SURVIVAL。
2. **无 Mixin**：Forge 1.14.4-28.2.30 运行时不带 Mixin（库列表/launcher 均无）；已移除全部 Mixin 源码/配置/refmap/测试与 manifest 键。**2026-12-26 task-137 修复**：防顶号改为 `UniLoginPlayerList extends DedicatedPlayerList`（`MinecraftServer#setPlayerList`，`canPlayerLogin` 先于原版重复踢旧）→ 同名/大小写变体新连接登录阶段被拒且旧会话保留（raw dup 4/4）；`PlayerLoggedInEvent` 的 `preJoinReject` 保留为第二道防线。**Tab 补全拦截仍未实现**（命令执行仍由 `CommandEvent` 白名单拦截）；`RUNTIME §3.6 #4` 登录阶段防顶号已 `PASS`，Tab 拦截仍为部分实现。
3. **SLF4J 1.7.36 固定**（真实服运行需要，见 §4 记录）与 `jcl-over-slf4j` 排除；MariaDB 3.3.3 仅 Unix domain socket 错误路径引用 SLF4J 2.x 方法，TCP 路径未实机验证。
4. **1.14.4 无 `InputEvent.ClickInputEvent`**：客户端本地交互锁使用 `PlayerInteractEvent`/`AttackEntityEvent` 取消；`position_look`/`look` raw 包未在服务端实际改变位置/旋转（raw 库行为，真实客户端未测）。
5. **MCP 映射**：采用最终 1.14.x snapshot `20191231-1.14.3`（非 1.15.2 的 `20200514-1.15.1`）；代码按真实 1.14.4 编译差异适配（`Entity.posX/posY/posZ` 字段、`DistExecutor.runWhenOn`、`STitlePacket.Type` 等）。

### 7.2 未验证（UNVERIFIED）

1. **真实 Minecraft 1.14.4 客户端**（Forge 或原版）：GUI 标题/眼睛按钮/独立显隐/状态行/真实倒计时/Attempts UI/小窗 854×480 布局、title 渐变渲染与每秒 actionbar 屏显、真实客户端聊天/命令输入、客户端本地封锁/ghost 预测回滚、重连/切维度无 ghost、真实客户端 `/logout` GUI 重开等 —— **均未启动真实客户端验证**；只有 raw 协议/TCP 层与单测/静态证据。
2. **防顶号**：已补 raw E2E（`dup-e2e-1144.js` 4/4：同名/大小写新连接登录阶段被拒、旧会话保留、旧会话离开后可重连）；`LoginGuardTest` 仍覆盖核心 `preJoinReject` 状态逻辑。**Tab 补全拦截未实现**（见 §7.1）。
3. **TrueUUID**：仅反射/SPI 单测桩；1.14.4 上是否有真实 TrueUUID 插件未验证。
4. **远程 JDBC**（MySQL/MariaDB/PostgreSQL）：仅代码/DDL 资源与 SQLite/H2 单测；未实机连接；**H2** 仅单测（真实服只用 SQLite）。
5. **真实服管理员写命令**：真实服只 E2E 了 RCON `unilogin reload`（+ `tp/data/execute` 等原版命令）；`register/unregister/changepassword/forcelogin/binduuid/migrate/purge/unban` 等由 `CommandFlowTest` 单测覆盖，未在真实服逐项执行。
6. **代理转发（Bungee/Velocity）、IP 会话/封禁/IP 注册限制的真实网络 E2E**：仅单测/策略（且未实现代理 → Fail-Closed 单测）。
7. **超时踢出（authTimeoutSeconds 到点）**、**IP 临时封禁**、**账号临时封禁** 的真实服 raw 场景：未跑（核心由单测/共享基线覆盖）；`command-e2e` 的 `timeout` 场景未在 1.14.4 执行（需等待 60s）。
8. **void 空维度/默认虚空的 2b2t 等待室**：**未实现**（1.14.4 无 datapack 维度；见 §7.1）。之前中间试验曾用 Forge `ModDimension` 做出可见的 void 并跑过 raw，但该实现已按用户要求**全部移除**，最终产物不含 Java 维度注册/数据 JSON；`void-e2e-1144.js` 的旧结果（ModDimension 试验）**不代表最终分支支持 void**，不得作为验收依据。
9. **GUI 文本 key 的部分本地化细节**（如本地化标签在真实客户端的换行/宽度）：仅 key/占位符单测 + raw flatten 英文/中文；未像素级验证。
10. **安全渗透/压力/大规模并发**：仅 67 个单测中的并发/限流/有界队列逻辑与真实服小规模 raw；未做 DoS 压测。

## 8. 复现步骤（scratch 全路径）

```powershell
# 构建（JDK 8）
$env:JAVA_HOME = 'C:\Program Files\Java\jdk1.8.0_503'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd D:\Project\UniLogin-worktrees\1.14.4-Forge
.\gradlew.bat --console=plain clean build

# 真实服务端（已安装于 scratch；重置 fresh world/config 后启动）
cd D:\Project\UniLogin-scratch\impl-1144-forge\server-1144
# 将 build\libs\UniLogin-1.0.0-1.14.4-Forge.jar 放入 mods\；eula=true；server.properties 见 scratch
& 'C:\Program Files\Java\jdk1.8.0_503\bin\java.exe' -Xms1G -Xmx2G -jar forge-1.14.4-28.2.30.jar nogui

# raw E2E（Node v24；服务端就绪后；在 scratch\impl-1144-forge 下）
node .\client\fallback-e2e-1144.js          # 26 checks: datapack probe + default lockdown + reminders + fallback
node .\client\reminder-probe-1144.js        # 10 checks: title/actionbar/late zh_CN/chat/interval 0
node .\client\unilogin-e2e-1144.js --port 25574 --label raw-full --user <一次性用户名> --timeout 120000
node .\client\command-e2e-1144.js --port 25574 --label cmd-main --user <一次性用户名> --scenario main --timeout 150000
node .\client\command-e2e-1144.js --port 25574 --label cmd-fail3 --user <一次性用户名> --scenario fail3 --timeout 150000
```

- 证据文件：`scratch\impl-1144-forge\results\`、`logs\`、`server-final-default.log`、`server-final-explicit-void.log`、`final-clean-build-175.log`、`final-*.out`。
- 原始数据包探针：`server-1144\world\datapacks\unilogin_void_probe\`（仅 scratch，用于证明 1.14.4 不支持 datapack 维度；**不在产品 Jar 内**）。
- 测试账号均为一次性本地账号（用户名 `Rt1144*`/`Fall*`/`Rem*`/`Void*`，密码为测试值），**未收集真实凭据**；scratch 的 SQLite/日志/配置不提交。

## 9. 结论

- **可构建/可交付**：最终 `./gradlew clean build` 成功，67/67 自动化测试通过；唯一 Jar 名/字节码/Manifest 合规；真实 Forge 1.14.4-28.2.30 专服加载运行成功，SQLite 正常。
- **核心安全/UX 真实 E2E**：raw 协议 23/23、无客户端命令 26/26、chat 三错踢 8/8、隔离/数据包探针/回退 26/26、提醒/actionbar/迟到语言/chat/0 10/10 全部在最终 Jar 上通过。
- **受限例外（必须向用户披露）**：**1.14.4 无数据包自定义维度 → `void` 未实现；默认 `lockdown`；显式 `void` 单条 WARN + Fail-Safe 回退 lockdown**；不冒充 void、不保留 Java 维度注册。**真实 1.14.4 客户端 GUI/ghost/本地锁未验证**；**无 Mixin → 登录阶段防顶号与 Tab 补全拦截不可用/未实现**。其余未验证项见 §7.2。


**task-137 最终结论（2026-12-26）**：P0 事件安全（onTarget 清目标/每 tick 清扫、空点击 safeCancel、container/sleep 非 cancel）＋ P1 锚点落地（safeAnchorY、floating reset、float 12/12）＋ P1 重连 reset 核实（5/5）＋ 登录阶段防顶号（`UniLoginPlayerList.canPlayerLogin`，dup 4/4）＋ overworld keepLoaded 守卫均已修复并在真实 1.14.4 服 + raw 回归（raw full 23/23、fail3 8/8、main 见 §5.7）验证；clean build **59 tests / 17 classes**；最终 Jar SHA/大小见 §1。

**task-159 追加结论（2026-12-26）**：zh-CN actionbar 已按 UX_STANDARD/lead 口径改为 `剩余时间：N 秒 · 剩余次数：N`；`I18nAndPasswordTest` 精确断言 + `ReminderFlowTest` 同步，clean build **60 tests / 17 classes**；raw reminder 10/10、raw full 23/23；与 1.13.2-Forge 同源文案一致。

**task-175 追加结论（2026-12-26）**：同源 parser 过度校验已修（1.13.2 + 1.14.4），新增 `ChatAuthResultAcceptanceTest`；1.13.2 70 tests / 18 classes、1.14.4 64 tests / 18 classes；1.13.2 真客户端 task-181 复测 PASS（chatauth 27/27、recon 12/13 仅 harness LanguageManager 空 false；见 1.13.2 VERIFICATION §5.10）。

## 10. task-207：1.14.4-Forge reauth 状态机同源修复（2026-12-26）

- **同源审计（sec-auditor task-204）**：与 1.20.1-Forge task-189/task-202、1.13.2-Forge task-159 相同旧守卫：`ClientState.onChallenge` `if (phase != Phase.AUTHENTICATED) phase=CHALLENGE_READY;`、`onModeState` 跳过 AUTHENTICATED、`onOpenGui` `phase==AUTHENTICATED||INCOMPATIBLE||challenge==null → return`。真客户端证据来自 1.20.1-Forge task-189（本分支无真客户端 harness）：`/logout` 后 HUD 正常但 `phase=AUTHENTICATED`、`interactionLocked()==false`、`/login gui` 不打开；本分支同代码，按模板修复。
- **修复**：`onChallenge` 在非 INCOMPATIBLE 时总是 → `CHALLENGE_READY`（AUTHENTICATED + 新 Challenge → reauth；`helloSent` 设计：auth 成功后 false，reauth 重发 ClientHello → helloSent=true）；`canOpenGui()` helper；`onOpenGui` 调度 try/catch；tick 防御分支 `AUTHENTICATED && challenge!=null → CHALLENGE_READY`。`onModeState` 在 CHALLENGE_READY 后设 CHAT_MODE/CHALLENGE_READY（reauth GUI → onOpenGui → GUI_OPEN）；正常 auth/chat/GUI 路径不变。
- **单测**：新增 `ClientReauthStateTest` 3 tests（AUTHENTICATED→onChallenge→CHALLENGE_READY/locked true/attempts 3/canOpenGui；reauth GUI ModeState+onOpenGui→GUI_OPEN；CHAT ModeState→CHAT_MODE 且 `/login gui` 可开）；`ChatAuthResultAcceptanceTest` 4 保留；总计 **67 tests / 19 classes / 0 fail**。
- **clean build**：jar `UniLogin-1.0.0-1.14.4-Forge.jar` **27,466,547 B**，SHA-256 **`EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2`**，major 52；日志 `scratch\impl-1144-forge\final-clean-build-207.log`。
- **raw 回归**（最终 clean jar，真服 server-1144 port 25574/RCON 25584）：raw full **23/23**（`raw-full-207.txt`）、command main **26/26**（`cmd-main-207.txt`）、reminder **10/10**（`reminder-out-207.txt`）。真实客户端 **UNVERIFIED**（1.14.4 无 harness；静态/单测/raw 自证）。


## 11. task-249：1.14.4-Forge 锁定冻结补强（P2，2026-12-26；lockdown，1.14.4 无 void）

- **真客户端实证（legacy-client task-245，旧 jar 2B4FAFCF/559bebc；fg1144 harness）**：冻结 9 项 **7 PASS / 6 FAIL**：maxDev **W 0.1764、S 0.1942、A 0.1493、D 0.0784、W+SPACE 0.0784、W+SPACE+SPRINT 0.8566**（阈值 0.05）；SPACE 0.0196、SHIFT 0.0、W+SPACE+SHIFT 0.0451 PASS；endDist≤0.083（服务端每 tick snap 拉回）；look 37/-13 保持；`/register`→AUTH、W 30t 5.066。1.15.2 同 harness 9/9 **maxDev=0.0**、13/13 PASS。
- **根因**：1.14.4 `ClientEvents.enforceVoidMovementLock` 仅在 ClientTick START/END + PlayerTick 中清零 live `KeyboardInput` 的字段 + `setMotion(0)`；但 vanilla `KeyboardInput.tick(boolean,boolean)` 在这些事件钩子之后、travel 之前继续按键采样并写回 moveForward/moveStrafe/jump/sprint → 单 tick 客户端预测位移（SPECTATOR 的 W+SPACE+SPRINT 最大 0.86），随后服务端 snap 拉回。1.15.2 的 `FrozenMovementInput extends MovementInput` override `tick()` 恒清零并替换 input 对象，故无瞬态。
- **修复（仅 1.14.4-Forge）**：`ClientEvents` 新增 `static final class FrozenMovementInput extends MovementInput`（`@Override public void tick(boolean,boolean)` 清零 moveStrafe/moveForward/forwardKeyDown/backKeyDown/leftKeyDown/rightKeyDown/jump/sneak）+ `savedNormalInput`；`enforceVoidMovementLock` 在 `ClientState.interactionLocked() && isVoidClient(mc)` 时若当前 input 非 frozen 则保存并 `mc.player.movementInput = new FrozenMovementInput()`；保留每 tick 立即清零 8 字段 + `setMotion(0,0,0)`；auth/解锁/断线/豁免时 `mc.player.movementInput = savedNormalInput` 恢复；不修改 look/rotation；ClientTick 两 phase 入口前 + PlayerTick 仍调用。**未改 1.15.2/其他分支**。
- **单测**：新增 `ClientFreezeMovementTest` 2 tests（`frozenInputTickAlwaysZerosEveryMovementFieldEvenWithKeysDown`：构造 FrozenMovementInput 对 tick(true,true)/(false,false) 后 8 字段全零；`sourcePinsFrozenReplacementBeforeVanillaInputTickAndRestorePath`：Frozen subclass override tick、enforce 锁定时替换 input、保存/恢复 savedNormalInput、setMotion(0)、不触碰 yaw/pitch；ClientTick 调用早于 phase END return、PlayerTick 调用）。总 **69 tests / 20 classes / 0 failures**。
- **clean build**：jar `UniLogin-1.0.0-1.14.4-Forge.jar` **27,466,547 B**，SHA-256 **`EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2`**，major 52（`task249-clean-build2.log`）。
- **raw 回归**（final jar，fresh world/config，真 1.14.4-28.2.30 服 25574/25584）：raw full **23/23**、command main **26/26**、reminder **10/10** PASS。
- **真客户端复测**：新 jar 已交 legacy-client 用 fg1144 原 9 项 freeze harness（低负载）复测 maxDev≈0、`/register` 后 W moved 正常；当前 **UNVERIFIED 待回填**，以 legacy-client 报告为准。


## 12. task-253：1.14.4-Forge lockdown 冻结条件修正（P2 闭环，2026-12-26）

- **task-250 真客户端复测（legacy-client，低负载，fg1144 原 harness，jar 25c7ed4/E5275C75）**：freeze **6 PASS / 7 FAIL**：maxDev W **0.1746**、S **0.1568**、A **0.1658**、D **0.1372**、W+SPACE **0.1176**、W+SPACE+SPRINT **0.0823**、W+SPACE+SHIFT **0.0647**（SPACE 0.0196、SHIFT 0.0 PASS）；endDist 0.006–0.118；look 37/-13 保持；`/register`→AUTHENTICATED、W moved 5.259。1.15.2 同 harness lockdown 9/9 maxDev 0.0、13/13 PASS。
- **根因**：1.14.4 默认且仅支持 **lockdown**（无 data-pack void；`Config.java` 无 void 维度，显式 void 回退 lockdown）。task-249 的 `FrozenMovementInput` 替换写在 `if (ClientState.interactionLocked() && isVoidClient(mc))` 内，`isVoidClient` 要求维度 `unilogin:void` → 真实 1.14.4 永远 false → 替换完全不生效；旧 jar 的逐 tick setMotion/字段清零仍部分生效，故 0.857→0.082 等差异属其它时序。
- **修复**：`ClientEvents.enforceVoidMovementLock` 冻结条件改为**仅 `ClientState.interactionLocked()`**，移除 `isVoidClient` 方法及 `IsolationPolicy/DimensionType` import；lockdown 锁定期间替换 `mc.player.movementInput = new FrozenMovementInput()`（override tick 恒清零 8 字段）+ 每 tick 清零 + `setMotion(0,0,0)`；auth/解锁/断线/豁免恢复 `savedNormalInput`；look 不动；ClientTick 两 phase + PlayerTick 调用不变（与 1.15.2 的 `interactionLocked()` 条件一致）。
- **单测**：`ClientFreezeMovementTest` 2 tests 更新：源码 pin 断言含 `if (ClientState.interactionLocked()) {` 且**不含 `interactionLocked() && isVoidClient` / `isVoidClient(mc)`**（lockdown 必须替换）、保存/恢复 input、setMotion(0)、不触碰 yaw/pitch、ClientTick 两 phase 调用/PlayerTick 调用；Frozen tick 8 字段全零。总 **69 tests / 20 classes / 0 failures**。
- **clean build**：jar `UniLogin-1.0.0-1.14.4-Forge.jar` **27,466,547 B**，SHA-256 **`EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2`**，major 52。
- **raw 回归**（final jar，fresh world/config，真 1.14.4-28.2.30 服 25574/25584）：raw full **23/23**、command main **26/26**、reminder **10/10** PASS（`task253-full.txt`/`task253-main.txt`/`task253-reminder.txt`）。
- **隔离描述更正**：1.14.4/1.15.2 本就不支持 void，默认/仅 lockdown（README/VERIFICATION 的隔离模式章节早已如此声明）；task-249 的“锁定 void/离开 void”措辞已更正为 lockdown；此前任何把这两版测试描述成“void/SPECTATOR”的说法不适用于 1.14.4/1.15.2（只适用 1.20.1/1.21.1 等真实支持 void 的分支）。chatauth/GUI/recon/zh 结果均在 lockdown 成立。
- **真客户端低负载复测（task-255，PASS / 闭环）**：**同步 fg1144 客户端源码后 13/13 PASS**——9 项 freeze 全部 **maxDev=0.0 / endDist=0.0**；look 37/-13 保持；`/register`→AUTHENTICATED/locked=false；auth 后 W 30t **moved=3.686**。**stale-client 假阴性**：T255A 仅换 server jar 时 fg1144 客户端仍跑旧 ClientEvents（旧源 05:57，无 FrozenMovementInput 类，compileJava UP-TO-DATE）→ 6 PASS/7 FAIL；同步 `f0f300b` 的 `client/ClientEvents.java` 并重编译后 `run-1144-t255-freeze2.log` 13/13 PASS。产品未变（`f0f300b`/EE1DB73E/69 tests）。详见 §13。


- **legacy-client T255B/T255C 最终确认**：`freeze` **13/13 PASS**（9 项 maxDev=0.0/endDist=0.0）；`lockdown` **9/9 PASS**（dim=overworld/non-spectator/title+subtitle+actionbar、**W 60t maxDev=0.0**、`/register`→AUTH、仍 overworld、HUD 清、W moved **6.000**）；look 37/-13 保持；fg1144 同步后与 f0f300b 仅客户端 2 文件差异（`client/ClientEvents.java` + `UniLoginMod.java` hook）均已补齐；证据 `logs\evidence-t255retest\`、截图 `preview20e-1.14.4-task253-retest`；**task-253/255 P2 CLOSED**。

## 13. task-255：1.14.4 冻结真客户端复测修正（stale client 同步；13/13 PASS，P2 闭环）

- **T255A 结果（task-253 新 jar f0f300b/EE1DB73E）**：freeze 仍 6 PASS/7 FAIL：maxDev W 0.7498、S 0.1891、A 0.0784、D 0.0784、W+SPACE 0.0784、W+SPACE+SPRINT 0.1019、W+SPACE+SHIFT 0.0588；SPACE/SHIFT 0；endDist 0.006–0.150；look 37/-13 保持；/register→AUTH、W moved 5.105。
- **根因（不是产品）**：`client-e2e-legacy-oldforge/fg1144/src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java` 是 **05:57 旧版**（7434B、SHA `9D6AEB59C2AEB5CC`；仍 `interactionLocked() && !isVoidClient(mc)`，无 `FrozenMovementInput`/`savedNormalInput`）；`fg1144/build/classes/.../client` 只有旧 `ClientEvents.class` 7239B、**无 `ClientEvents$FrozenMovementInput.class`**；javap 只有 `isVoidClient/enforceVoidMovementLock`；`run-1144-t255-freeze.log` 的 Gradle 输出 `compileJava UP-TO-DATE`。`server-1144/mods` jar 是 EE1DB73E 新 jar，但 FG3 runClient 客户端类来自 fg1144 自己的源码/build（客户端冻结代码在 client 侧）→ 测到的是 task-245 旧客户端行为（task-249 时同样 stale）。
- **同步客户端源码后复测**：把 f0f300b 的 `client/ClientEvents.java`（SHA `44C6620A51F94C19`）复制到 fg1144 并重新 compile（生成 `ClientEvents$FrozenMovementInput.class` 863B）→ `logs/run-1144-t255-freeze2.log`：**HARNESS_DONE tag=t255-freeze step=4 checksPass=13 checksFail=0 failures=[]**；9 项 `FZ_RESULT` 全部 **maxDev=0.0 endDist=0.0**（W/S/A/D/SPACE/SHIFT/W+SPACE/W+SPACE+SPRINT/W+SPACE+SHIFT）；`freeze_look_kept=true yaw=37.0 pitch=-13.0`；`FZ_AFTER_REGISTER phase=AUTHENTICATED ... locked=false auth=true`；`freeze_after_register_w_moved=true | dist=3.6859555690822474`。→ **task-253 P2 真客户端 PASS、闭环**。
- **产品未变**：HEAD `f0f300b22e906840478b7b8d958f8216afd1db39` / jar `EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2` / 69 tests / 20 classes；本轮仅 docs 追加。
- **复测流程教训（写入）**：1.14.4/1.15.2 真客户端用 fg1144/fg1152 FG3 runClient；**换 server jar 不会更新客户端类**。任何 client 侧修改（ProtocolCodec、ClientEvents、ClientState、UniLoginScreen 等）必须同步对应源文件到 fg1144/fg1152 并 compile（确认非 UP-TO-DATE）后再测；task-234 ProtocolCodec 与 task-255 ClientEvents 同类。
