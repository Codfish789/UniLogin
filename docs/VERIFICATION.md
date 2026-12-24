# UniLogin 1.16.5-Forge — 验证记录（真实执行证据）

> 分支：`1.16.5-Forge`（orphan）；验证日期：2026-12-24（Asia/Shanghai）。
> 契约基线：`main@406c08b`（`docs/contracts/`）+ `docs/UX_STANDARD.md`（`main@d44da74`）。
> 本文件只记录**实际执行**过的命令与结果；未执行项在 §7 明确标为 UNVERIFIED，不把静态/单测说成实机通过。
> 所有证据（日志、raw 客户端输出、截图目录等）保存在工作树之外的 scratch：
> `D:\Project\UniLogin-scratch\impl-1165-forge\`，不随仓库提交。

## 1. 验证对象与环境

| 项 | 值 |
| --- | --- |
| 最终产物 | `build/libs/UniLogin-1.0.0-1.16.5-Forge.jar` |
| 大小 / SHA-256 | **21,615,967 B** / **`3bb531b3ef57ab0d08194897e4c9e57759dec7abebf058c8a13e364ef5038f84`** |
| E2E 证据构建 | `c708d188…`（同一源码/同一类条目；见 §2 可重现性说明）与最终 `3bb531b3…`（raw full/dup 直接重跑） |
| 字节码 | Java 8，`javap -verbose` → `major version: 52` |
| 依赖 | Forge `1.16.5-36.2.42`、official 1.16.5 映射、ForgeGradle 5.1.77、Gradle 7.6.4 wrapper、Shadow 7.1.2、Mixin 0.8.4（compileOnly） |
| 构建 JDK | `C:\Program Files\Java\jdk1.8.0_503`（`java version "1.8.0_503"`） |
| 服务端 | 官方 Forge 1.16.5-36.2.42 installer 安装的真实 dedicated server（`server-1165/`），未用 dev `runServer` 冒充 |
| 服务端环境 | Windows 11；`online-mode=false`；端口 `127.0.0.1:25575`，RCON `127.0.0.1:25576`；全新世界 |
| Raw 客户端 | Node v24.21.0 + `minecraft-protocol` 1.68.0，`version: '1.16.5'`（protocol 754），`auth: 'offline'` |
| 数据库检查 | Python 3.15.2 标准库 `sqlite3`（只读） |

## 2. 构建与产物验证

实际执行（`JAVA_HOME=jdk1.8.0_503`）：

```
./gradlew clean build
```

结果：`BUILD SUCCESSFUL`，跳过 0，**49 tests / 14 test classes 全部 PASSED**；`build/libs/` 中仅有
`UniLogin-1.0.0-1.16.5-Forge.jar` 一个文件（未 shade 的 dev jar 输出到 `build/devlibs/`）。
最终 clean build 日志：`scratch\final-clean-build3.log`。

**可重现性说明（实测）**：ForgeGradle 5 的 `reobfShadowJar` 每次构建都会以当前时间戳重写 ZIP 元数据，
因此同一提交的多次 clean build 整体 SHA-256 不同（实测 `c708d188…`、`ef7eeea8…`、`978af269…`、
`0a481864…`、`3bb531b3…`；均 21,615,967 B）。逐条目对比 `c708d188…` 与最终 `3bb531b3…`：
`entries=3518`、顺序相同、**3518/3518 个条目的解压内容 SHA-256 全部相同（content_diff=0）**，仅 ZIP
时间戳元数据不同；字节码与资源语义完全一致。文档以交付时 `build/libs` 的最终构建
`3bb531b3…` 为准；E2E 证据构建 `c708d188…` 与其类条目逐一相同（并在 §5 标注）。

产物检查（真实读取 jar）：

- `entries=3518`；`net/minecraft/*` = 0、`net/minecraftforge/*` = 0（**未 shade MC/Forge**）；
- 包含 `META-INF/mods.toml`、`unilogin.mixins.json`、`unilogin.refmap.json`、`data/unilogin/dimension/void.json`；
- 包含 `org/sqlite/native/Windows/x86_64/sqlitejdbc.dll`（sqlite-jdbc 正确嵌入；未 relocate）；
- `javap -verbose io.github.codfish789.unilogin.UniLoginMod` → `major version: 52`；
- reobf 生效：`javap -c ForgeBridge` 中 Minecraft 引用为 SRG 名（如 `func_184103_al`、
  `field_240973_b_`，而非 official 名），说明 `reobfShadowJar` 正常；
- manifest 含 `MixinConfigs: unilogin.mixins.json`、`MixinConnector: ...UniLoginMixinConnector` 及
  `UniLogin-Spec/Protocol/Schema/API-Version` 元数据。
- `.gitignore` 排除 `build/`、`.gradle/`、`run/`、`config/unilogin/`、`logs/`、`*.db*`、`*.sqlite*` 等；
  `git status` 干净，产物与日志不入库。

## 3. 自动化测试（49/49 PASSED）

`./gradlew test` 结果（`build/test-results/test/*.xml`）：

| 测试类 | 数量 | 覆盖要点 |
| --- | --- | --- |
| `ProtocolVectorsTest` | 3 | 对 `docs/contracts/protocol-vectors.json` 的确定性向量复算（握手帧、AuthSubmit 混合加密、AuthResult/Kick 等）；与 1.20.1 同协议字节 |
| `I18nAndPasswordTest` | 4 | 10 语种 key parity、占位符、白名单/长度、BCrypt-SHA256 KAT/格式 |
| `UxStandardConfigTest` | 4 | 新配置键默认值（`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、`isolationMode=lockdown`）、非法值回退+WARN、reload |
| `ClientViewPolicyTest` | 7 | GUI 文案/Attempts 显示、倒计时单调拉早、logout 呈现、ghost 本地锁策略 |
| `ReminderStyleTest` | 4 | title 常驻时长/每秒刷新节奏、渐变 RGB、倒计时取整 |
| `IsolationPolicyTest` | 4 | lockdown/void 解析/回退、safeSpawn/inventoryBackup 回退、void 坐标确定性、stale 回传维度净化 |
| `AuthFlowTest` | 1 | 完整注册/登录/错密/轮换 Challenge/审计（真实 SQLite） |
| `CommandFlowTest` | 4 | 玩家上下文命令全流程、管理员命令权限、别名、reload、单 IP 注册限制等 |
| `LoginGuardTest` | 2 | 防顶号 `preJoinReject`、旧会话不被踢、审计记录 |
| `PremiumFlowTest` | 4 | TrueUUID SPI/保守默认、冲突与绑定迁移 |
| `StorageTest` | 4 | SQLite WAL/事务/持久化/账号与失败窗口/首密码绑定/purge、H2 后端 |
| `ForgeBridgeProxyTest` | 1 | 未实现 proxy.mode 时 IP 永不 confirm（Fail-Closed） |
| `NetworkWireTest` | 3 | `[type u8] || appFrame` 信封；S2C/C2S 仅 raw payload（防 1.16.5 IndexedMessageCodec class→index 0x13 覆盖 bug） |
| `MixinWiringTest` | 4 | mixin/refmap 资源与注解目标（`handleHello`→`func_147316_a`、`handleCustomCommandSuggestions`→`func_195518_a`）、dedicated-server only、guard 空安全 |
| **合计** | **49** | 14 类，0 failed / 0 error / 0 skipped |

说明：原始 1.20.1 套件中 Java 11 API（`Files.readString`/`Path.of`/`String.repeat`/`Optional.orElseThrow()` 等）
已用 `testutil/J8.java` 等价替换，断言一条未删；`48`/`49` 的差异为未移植的 1.20.1 专有测试，不是删除失败断言。

## 4. 真实 Dedicated Server 启动（Forge 1.16.5-36.2.42）

安装（scratch，未入库）：

```
java -jar forge-1.16.5-36.2.42-installer.jar --installServer server-1165
# -> The server installed successfully
```

安装 `mods/UniLogin-1.0.0-1.16.5-Forge.jar`（最终 SHA `c708d188…`）；`eula=true`；`online-mode=false`；
`server-port=25575`，`enable-rcon=true`，`rcon.port=25576`；JDK 8 启动 `forge-1.16.5-36.2.42.jar nogui`。

最终启动日志（`scratch\server-1165-run7.log`，11:25:20–11:25:40）：

```
[mixin/]: SpongePowered MIXIN Subsystem Version=0.8.4 ... Env=SERVER
[mixin/]: Successfully loaded Mixin Connector [io.github.codfish789.unilogin.forge.mixin.UniLoginMixinConnector]
[UniLogin/]: UniLogin log redaction filter installed on 8 appender(s)
[minecraft/DedicatedServer]: Done (5.753s)! For help, type "help"
[UniLogin/]: UniLogin 1.0.0 started: storage=SQLITE status=OK
```

- 未出现任何 Mixin apply/refmap 错误（早期的 `@Shadow gameProfile` 失败已改为 `handleHello` HEAD 注入，
  见 §8）。
- 启动时的 `config/unilogin/config.json` 默认值实测：`chatReminderIntervalSeconds=10`、
  `chatReminderDisplay=title`、`isolationMode=lockdown`、`authTimeoutSeconds=60`。
- 自定义维度加载实测：启动/停服日志出现
  `Saving chunks for level 'ServerLevel[world]'/unilogin:void` → `unilogin:void` 维度由
  `data/unilogin/dimension/void.json` 自动加载（1.16.5 `dimension` 数据包 codec）。
- 正常停服（RCON `stop`，11:29:24–25）：`UniLogin stopped`、保存主世界/下界/末地/`unilogin:void`、
  `All chunks are saved`、RCON 停止；停服后 `unilogin.db-wal` / `-shm` 消失（WAL checkpoint 完成），
  仅余 `unilogin.db`（77,824 B）与 config。
- 日志脱敏：`unilogin-audit.log` 与 latest/debug 日志中未出现任何测试密码；审计记录不含
  hash/salt/token。

SQLite 实际数据（`scratch\dbcheck.py`，只读查询最终库）：

- 表：`unilogin_accounts`、`unilogin_ip_bans`、`unilogin_meta`、`unilogin_pending_restore`（+ `sqlite_sequence`）；
- 12 个测试账号（全部 `OFFLINE`、`uuid IS NULL`）；`password_hash` 均为 80 字符
  `$unilogin$bcrypt-sha256$12$…`（BCrypt-SHA256，cost 12），**无明文**；
- `pending_restore` 0 行（默认关闭）。

## 5. 真实服务端 Raw E2E

> 客户端均为真实 TCP 登录到上述 Forge dedicated server 的 `minecraft-protocol` 1.16.5 客户端
> （协议 754，非模拟 AppFrame 的桩）。raw 客户端不安装 UniLogin 客户端 Mod；脚本在 `scratch\client\`。
>
> **证据构建对应**：源码提交后最终重建 `3bb531b3…`（run8）上**直接重跑**：raw full 23/23
> （`raw-full-final3.log`）、防顶号 4/4（`dup-final3.log`）。其余场景（command 26/26、void 17/17、
> reminder、RCON）在 `c708d188…`（run7）上执行；该构建与最终 `3bb531b3…` 的 3518 个条目解压内容
> 逐一 SHA-256 相同（§2）。两构建类内容一致，区别仅为 ZIP 时间戳。

### 5.1 加密协议全流程（raw full） — **23/23 PASS**

脚本：`client\unilogin-e2e-1165.js`（由 1.20.1 raw 脚本适配 1.16.5：`version: '1.16.5'`、`chat`/`title`
包名与 chat JSON flatten）。日志：`raw-full-final2.log`（`c708d188…`）与 `raw-full-final3.log`（最终
`3bb531b3…`，23/23 PASS），结果 `results\final-raw-full-*.json`、`results\final3-raw-full-*.json`。

覆盖并实测通过：S2C Challenge（wire `01 554c474e 0001 01`，RSA 公钥 294 B、nonce、ttl/timeout/attempts/
密码规则）→ C2S ClientHello（wire `11 554c474e 0001 11`）→ ModeState + OpenGui → C2S ModeSwitch(CHAT) →
AuthSubmit LOGIN（未知账号 → `ERR_NOT_REGISTERED(2)` + 轮换 Challenge）→ REGISTER → LOGIN → 新连接 LOGIN →
错误密码 → `ERR_INVALID_PASSWORD(1)` + `remainingAttempts=2` + 新 Challenge → 正确密码 → OK。
日志中可见 `title TIMES(0,1000000,0)`、`title TITLE "[ Login ]"`、`title SUBTITLE "/login <password> · 60s"`
与轮换后 `· 59s`、认证后 `title CLEAR`、绿色 `[UniLogin] Login successful. Welcome back!`。
`AuthResult`/`Kick`/`Error` 长度与字段在脚本内逐字节断言。

### 5.2 无客户端/纯原版聊天命令路径（command main） — **26/26 PASS**

脚本：`client\command-e2e-1165.js`（不发送 ClientHello，不回答 Challenge，只发真实 `chat` 命令包）。
日志：`raw-cmd-final2.log`，结果 `results\command-final-cmd-main-*.json`。实测：

- 宽限后收到 1 条短 guide `[UniLogin] Not registered. Use /register <password> <confirm>`（未注册仅 `/register`），
  且不会每 tick 重发；
- 未认证 `/logout`、`/changepassword`、`/unregister`、`/unilogin info` 均被拦截（非“已登出/成功”），
  返回 `You cannot use this command before logging in.` 等本地化拒绝；
- `/register` 确认密码不一致被拒；正确 `/register` 自动登录成功；`/logout` 单条
  `[UniLogin] Logged out. /login <password> or /login gui`（`{prefix}` 已替换；见 §8 修复）；
- 错误密码 `/login` → `Incorrect password`；正确 `/login` → `Login successful`；
- `/changepassword <old> <new>` 成功；`/logout` 后旧密码失败、新密码成功；
- `/unregister` 默认禁用 → 拒绝且账号保留；已登录时 `/login`/`/register` 正确提示 already；
- `/unilogin help` 返回帮助；非 OP `/unilogin info` 返回无权限；
- 全部反馈无未替换占位符（26 项含该项）。

### 5.3 防顶号 / 同名重复登录（Mixin `handleHello` 实际生效） — **4/4 PASS**

脚本：`client\probe-dup.js`；日志 `dup-final.log`。同一用户名：A 登录到 Play 后，B 登录被服务端在登录阶段
断开并收到 `This account is already online on another connection. This connection was refused.`；
B 未到达 Play（`loggedIn=false`）；A 保持在线未被踢。服务端日志同时出现
`UniLogin refused duplicate connection before login success: …`，审计记录 `ALREADY_ONLINE`。

### 5.4 `isolationMode=void`（空维度隔离） — **17/17 PASS**

脚本：`client\void-probe.js`；日志 `void-final.log`；结果 `void-probe-result.json`。经 RCON `unilogin reload`
把 `protocol.isolationMode` 改为 `void` 后，raw 客户端登录并等待 2.5s，用 RCON `data get entity` 读取服务端
真值（同时捕获 title/chat 包）：

- 锁定玩家：`Dimension="unilogin:void"`、`Pos=[x, 100.0, z]`（UUID 确定性网格点，512 格分散）、
  `playerGameType=3`（SPECTATOR）；
- 在 void 中：`title TITLE "[ Register ]"` 与 `SUBTITLE "/register <password> <confirm> · 58s"` 正常显示；
- `/register` 成功 → `Dimension="minecraft:overworld"`、回到原位置（约 `192.5,73,-201.5`）、
  `playerGameType=0`、`CLEAR` title；注册确认绿色单行；
- `/logout` → 回复单行且 `{prefix}` 已替换；重新进入 `unilogin:void` / SPECTATOR；`[ Login ]` title 显示；
- `/login` → 回主世界原位 / SURVIVAL；
- 测试末尾恢复 `lockdown` 并 reload。
- 真实服务端启动/停服日志确认 `unilogin:void` 世界存在且可保存。

### 5.5 提醒显示模式（chat / interval=0） — **PASS**

脚本：`client\reminder-probe.js`；日志 `reminder-final.log`。raw 客户端不回答 Challenge（无客户端路径）：

- `chatReminderDisplay=chat`（interval 10）：1.99s 收到初始 guide；11.99s 收到单行短提醒
  `[UniLogin] /register <password> <confirm> (48s)`；**title 包数 = 0**。
- `chatReminderDisplay=title` + `chatReminderIntervalSeconds=0`：仅 1 条初始 guide；**无任何 title/reminder**。
- 测后恢复 `title`/`10`/`lockdown` 并 reload。

### 5.6 RCON / 控制台管理员命令 — 同步回复 PASS；异步回复受限（见 §7）

- `unilogin help` → 返回完整帮助文本（RCON 收到）；
- `unilogin reload` → 返回 `Configuration and language files reloaded.`，且配置变更实际生效（§5.4/5.5 的
  RCON reload 后新会话行为改变）；
- `unilogin register/info/unregister` 实际执行成功（审计 `ADMIN_CMD`/`REGISTER` 记录、DB 变化与
  `info` 审计 detail 可证），但 **1.16.5 原版 RCON 不会把异步产生的回复随响应包返回**（见 §7）。这是
  原版 RCON 在 `performCommand` 返回后立即读取缓冲的机制限制；同步回复（help/reload/参数错误/无权限）
  经 `Actor.replySink` 已可见。

## 6. UX 标准逐项对照

| UX_STANDARD 项 | 本分支实现 | 验证级别 / 证据 |
| --- | --- | --- |
| 新配置 3 键 + 非法回退 + reload | `Config`/`ConfigLoader` 已含；`UxStandardConfigTest`；真实 config 默认值读取；`/unilogin reload` 实测 | 单测 + 真实服务端实测 |
| AuthMe GUI（标题 Register/Login、眼睛按钮、Time/Attempts 位置、真实 deadline/attempts、854×480） | `client\UniLoginScreen.java` 1.16.5 `Screen`/`TextFieldWidget`/`Button` 重写；`ClientViewPolicy`/`ReminderStyle` 策略单测 | 编译通过 + 策略单测；**真实 1.16.5 客户端未实机验证**（§7） |
| 默认 10s title 常驻彩色 `[ Register ]`/`[ Login ]` + 每秒副标题倒计时 | `ForgeBridge.reminderTitle/reminderSubtitle/clearReminderTitle` 用原生 `STitlePacket`（TIMES 0/1000000/0、TITLE RGB 渐变 `Color.fromRgb`、SUBTITLE、CLEAR）；`AuthManager` 20 tick 刷新副标题 | 真实服务端 raw 捕获 TIMES/TITLE/SUBTITLE/CLEAR 与逐秒秒数；**渲染颜色视觉未实机验证** |
| `display=chat` 10s 单行短提醒；`interval=0` 仅 guide | `AuthManager` + `ReminderStyle`；`reminder-probe` 实测 | 真实服务端 raw 实测 PASS |
| 短 guide、未注册仅 `/register`、logout 单条、GUI 绿字 | 已移植 1.20.1 UX 文案与 `I18n`；`command-e2e` 26 项实测 | 真实服务端命令路径实测 |
| 客户端本地封锁 + 服务端 cancel/BlockUpdate resync ghost 保护 | 客户端 `ClientEvents`（1.16.5 `InputEvent.ClickInputEvent`/`PlayerInteractEvent`/`AttackEntityEvent`）；服务端 `ForgeEvents` 覆盖事件 + `SChangeBlockPacket`(目标+六邻) / `SSetSlotPacket` 全槽回发 + tick 守卫；`ClientViewPolicyTest` 策略测试 | 编译 + 策略单测 + 真实服务端可加载；**真实客户端 ghost 行为未实测**（§7） |
| 防顶号/同名 + Tab 补全拦截 | `ServerLoginPacketListenerImplMixin`（`handleHello` HEAD，`preJoinReject`）+ `ServerGamePacketListenerImplMixin`（`handleCustomCommandSuggestions` HEAD 丢弃） | 防顶号真实服务端 4/4 实测；Tab 补全仅 wiring 测试 + mixin 成功加载（**未发真实 Tab 补全包验证**） |
| `isolationMode=lockdown` 默认 / `void` 可选 | `IsolationPolicy` + `AuthManager` 状态机 + `ForgeBridge` 维度切换 + 1.16.5 空维度 JSON；与 safeSpawn/inventoryBackup 冲突回退 lockdown | 真实服务端 void 17/17 实测（RCON 实体真值）；lockdown 为全部其它真实测试的默认模式；stale 重连仅单测 |
| 10 语种 / key parity | `assets/unilogin/i18n/*.json` 10 个 + `I18nAndPasswordTest` | 单测 |

## 7. 未验证项 / 已知限制（UNVERIFIED）

以下项目**没有**在真实 1.16.5 客户端或真实环境跑过，不得据此宣称通过：

1. **真实 Minecraft 1.16.5 客户端未启动**：GUI 的视觉布局（标题 Register/Login、无 UniLogin 大标题、
   眼睛绘制/tooltip、Time/Attempts 位置、854×480 自适应、REAUTH GUI）、密码框独立显隐、`[Window login]`
   可点击、回车/Tab/Esc 行为、客户端本地封锁、真实 ghost 预测/回滚与重连无 ghost 均 **UNVERIFIED**。
   本轮仅验证：1.16.5 `Screen` 代码在 JDK8/Forge 1.16.5 依赖下编译、纯 Java 策略单测、真实服务端发送的
   title/subtitle/chat 文本包。
2. **title 彩色视觉**：raw 抓到 TITLE/SUBTITLE 包与文本（`[ Register ]` 等），1.16.5 `Color.fromRgb` 会
   序列化为 `#RRGGBB`；但未在真实 1.16.5 客户端截图确认渐变/字号/不裁切。
3. **Tab 补全拦截**：Mixin 已成功加载并注入（无 apply 错误），`MixinWiringTest` 校验目标/refmap；未用
   raw 客户端发送 `tab_complete` 包做运行时验证（仅静态 + 启动加载）。 
4. **RCON 异步管理员命令回复**：如 §5.6 所述，1.16.5 原版 RCON 在命令返回后立即取缓冲，异步执行的
   `unilogin register/info/unregister` 等回复不会随响应返回（命令本身与审计/DB 生效）。`unilogin help`、
   `unilogin reload` 及同步校验错误已实测可见。未将此限制虚报为已解决。
5. **3 次错密踢出 / authTimeout 踢出**：core 单测覆盖（`CommandFlowTest`/`AuthFlowTest` 等）；1.16.5 真实
   服务端命令 main 场景未跑 `fail3` 与 60s 超时（节省时间），raw full 只验证了第 1 次错密 `remaining=2`。
6. **stale-void 重连兜底**（崩服/强杀后 `playerdata` 留在 `unilogin:void` → 回主世界出生点再隔离）：
   由 `IsolationPolicy`/`AuthManager` 单测覆盖 + `onPlayerQuit` 正常断开路径存在；未做真实“杀服→重连”E2E。
7. **在线模式（online-mode=true）/ TrueUUID 真上游 / 代理（Bungee/Velocity）**：未联调；代理模式按
   Fail-Closed 禁用 IP 功能；TrueUUID 仅反射/单测桩；online-mode 需真实正版会话，未测。
8. **MySQL / MariaDB / PostgreSQL 真实连接**：代码路径与 DDL 已随分支携带，只测了 SQLite（真实服务端
   与单测）和 H2（单测）；其余 JDBC 后端 **UNVERIFIED**。
9. **safeSpawn / inventoryBackup / pending_restore 与 void 的组合**：默认关闭；策略回退 lockdown 有单测，
   组合未实机测。
10. **聊天明文命令日志脱敏的对抗性验证**：LogRedaction 安装（8 appenders）与单测逻辑已验证；未用真实
    带密码的 `/login` 命令检查 `latest.log` 逐字节（命令脚本屏蔽了密码输出；真实服务端日志抽查未见测试
    密码）。
11. **自动从旧 bcrypt 升级**、**管理员 purge/migrate/binduuid 的真实服务端副作用**：由 core 单测覆盖，
    未在 1.16.5 真服逐项操作。
12. **1.6.4/1.7.10/1.8.9/1.12.2/1.20.1/1.21.1 跨版本互通**：按契约不承诺；本分支只使用 Protocol 1 字节。

## 8. 1.16.5 特有适配 / 与冻结基线及 1.20.1 参考实现的偏离

均为实现级适配或 UX 增补；**未改变** Protocol 1 线缆字节、Schema 1 DDL、API 1.0.0 签名或配置默认值：

1. **工具链**：Gradle 7.6.4 + ForgeGradle 5.1.77 + JDK8 + official 1.16.5（1.20.1 为 Gradle 8.1.1/FG6/JDK17）。
   构建脚本改用 `buildscript` classpath 引入 FG5；`copyIdeResources` 移除（FG5 无此属性）。
2. **Java 8 化**：`IsolationPolicy.VoidSpot` 由 `record` 改为带 `x()/y()/z()` 访问器的 final 类（行为/单测一致）；
   主代码 `Path.of`→`Paths.get`、Gson `JsonParser.parseString`→`new JsonParser().parse`（1.16.5 自带 Gson 2.8.x）、
   Forge 1.16.5 `Style.setObfuscated/setStrikethrough`；测试用 `testutil/J8.java` 适配 Java 11 便捷 API。
3. **日志**：Forge 1.16.5 dedicated server 不带 SLF4J API（首启 `NoClassDefFoundError: org/slf4j/LoggerFactory`），
   全部日志改用 Log4j2 API；LogRedaction 仍基于 log4j2 core，实测安装 8 appenders。
4. **Mixin**：Forge 36.2.42 运行时自带 Mixin 0.8.4。`UniLoginMixinConnector`（manifest）+ 构造器
   `Mixins.addConfiguration` 均仅 dedicated server 注册；`unilogin.mixins.json` 的 `mixins` 为空、
   mixin 在 `server` 列表（`compatibilityLevel: JAVA_8`，`refmap: unilogin.refmap.json`）。
   - 防顶号改注入 **`ServerLoginNetHandler.handleHello(CLoginStartPacket)` HEAD**（`func_147316_a`），
     从包参数取 `GameProfile`。原因：初版按 1.20.1 注入 `handleAcceptedLogin` + `@Shadow gameProfile`，
     真实服务端首连即崩（`@Shadow field gameProfile was not located ... Using refmap`，Mixin 0.8.4 手工
     refmap 未解析该 shadow field）。`handleHello` 更早、无需私有字段；实测同名重复登录被拒且旧会话不踢
     （§5.3）。这是相对 1.20.1 实现细节的刻意差异，安全语义等价。
   - Tab 补全：`ServerPlayNetHandler.handleCustomCommandSuggestions(CTabCompletePacket)`（`func_195518_a`）。
5. **网络**：SimpleChannel + 原生 raw `SCustomPayloadPlayPacket`/`CCustomPayloadPacket`；屏蔽
   `IndexedMessageCodec` 的 class→index 冲突（`NetworkWireTest` 静态断言）；不 shade Mixin。
6. **Forge 事件映射**：1.16.5 使用 `PlayerEvent.getPlayer()`/`LivingEvent.getEntityLiving()`、
   `BlockEvent` 在 `net.minecraftforge.event.world`、`PlayerInteractEvent.setCancellationResult(ActionResultType)`、
   生命周期为 `FMLServerStartingEvent/FMLServerStoppingEvent`、`EventBus 4.0.0` 只接受监听器实例
   （`register(new ForgeEvents())`，非 `register(Class)`）。
7. **客户端事件**：1.16.5 无 `RegisterKeyMappingsEvent`/`InteractionKeyMappingTriggered`；改用
   `FMLClientSetupEvent`+`ClientRegistry.registerKeyBinding` 与 `InputEvent.ClickInputEvent`。
8. **空维度数据**：1.16.5 格式为 `data/unilogin/dimension/void.json`：
   `type=minecraft:overworld`、`generator.type=minecraft:flat`、`settings.biome=minecraft:the_void`、
   `layers=[]`、`lakes/features=false`、`structures.structures={}`（1.16.5 `DimensionStructuresSettings` 结构）。
   无 `dimension_type` 自定义文件（1.16.5 仅内置 dimension type）。`isolate` 行为同 UX；`ForgeBridge.teleport`
   对跨维度使用内部重入标志绕过 `EntityTravelToDimensionEvent` 的自取消（`teleportTo` 在 1.16.5 也触发该
   事件），并在移动后校验实际维度（未完成则返回 false，调用方回退 lockdown）。
9. **命令**：1.16.5 聊天命令统一走 `CommandEvent`（`ParseResults<CommandSource>`），未认证玩家白名单
   逻辑相同；`ServerChatEvent` 只处理非命令聊天。RCON/控制台/命令块源无法直接取 `ICommandSource`
   （1.16.5 无公开 getter）：通过 `textName ∈ {"Server","Rcon"}` **且** `entity==null` **且**
   `level==overworld` **且** 位置==主世界共享出生点角点 判定 console-like（命令块为中心坐标/可自定义名，
   因此被拒）。同步回复经新增的 `Actor.replySink` → `CommandSource.sendSuccess` 回传（`help`/`reload` 实测）。
   `AuthManager.Actor` 增加可选 `replySink` 字段（5 参旧构造器保留，API 公共签名未变）。
10. **`/logout` 前缀修复**：参考 1.20.1-Forge 后续修复（`ef0aaf6`）把 `unilogin.chat.logout.success` 的
    `prefix` 占位符补上；真实服务端 command E2E 从 25/26 变 26/26。
11. **i18n**：10 语种资源与 1.20.1 参考同键（含 UX 新增 title/subtitle/reminder 键）；`I18n` 对 Gson 2.8
    使用实例 parser；按键文件原样从参考分支移植。
12. **`name`/`format` 细节**：`STitlePacket.Type.CLEAR` 清 title；`reminderTitle` 发送 TIMES → TITLE →
    SUBTITLE；`reminderSubtitle` 只发 SUBTITLE（不重发 TITLE/TIMES），与 1.20.1 语义一致。
13. **`data/unilogin/dimension/void.json` 之外未添加 `dimension_type`**；1.16.5 `pack_format=6`；
    `mods.toml` 移除 1.20.1 才支持的 `displayTest`。
14. **未移植**：1.20.1 的 `ServerGamePacketListenerImplMixin` 只做 Tab 补全，1.16.5 同；1.20.1 对
    `ServerLoginPacketListenerImplMixin` 用 `@Shadow` 的差异见上。1.20.1 的额外测试（如
    `UxPolicyTest` 中部分 1.20.1 专有项）未逐一移植（用 1.16.5 等价/更多测试覆盖）。

## 9. 复现步骤（scratch 全路径）

```powershell
# 构建（JDK 8）
$env:JAVA_HOME = 'C:\Program Files\Java\jdk1.8.0_503'
& 'D:\Project\UniLogin-worktrees\1.16.5-Forge\gradlew.bat' -p 'D:\Project\UniLogin-worktrees\1.16.5-Forge' --console=plain clean build

# 服务端（已安装于 scratch，安装步骤见 §4）
# java -jar server-1165\forge-1.16.5-36.2.42.jar nogui   （放入 mods\UniLogin-1.0.0-1.16.5-Forge.jar，eula=true）
# Raw E2E（服务端运行在 127.0.0.1:25575，RCON 25576）
node scratch\client\unilogin-e2e-1165.js --port 25575 --user <unique> --password <test-pw> --scenario full --preferred 0 --label final-raw-full
node scratch\client\command-e2e-1165.js   --port 25575 --user <unique> --scenario main --label final-cmd-main
node scratch\client\probe-dup.js
node scratch\client\void-probe.js
node scratch\client\reminder-probe.js
node scratch\client\rcon-1165.js "unilogin help"
node scratch\client\rcon-1165.js "unilogin reload"
```

关键证据文件（`D:\Project\UniLogin-scratch\impl-1165-forge\`）：
`final-clean-build3.log`、`server-1165-run7.log`（`c708d188…`）、`server-1165-run8.log`（最终
`3bb531b3…`，raw full/dup）、`raw-full-final2.log`、`raw-full-final3.log`、`raw-cmd-final2.log`、
`dup-final3.log`、`void-final.log`、`reminder-final.log`、`results\final3-raw-full-*.json`、
`results\final-raw-full-*.json`、`results\command-final-cmd-main-*.json`、`dbcheck.py`。

## 10. 结论

- **构建**：真实 `./gradlew clean build`（JDK8）通过 49/49 测试，产出唯一 Universal Jar
  `UniLogin-1.0.0-1.16.5-Forge.jar`（21,615,967 B，最终构建 SHA-256 `3bb531b3…`，Java 8/major 52，
  无 MC/Forge shade；多次构建类条目内容一致，整体 SHA 随 ZIP 时间戳变化，见 §2）。
- **真实服务端**：Forge 1.16.5-36.2.42 dedicated server 成功启动；Mixin 0.8.4 connector/refmap 生效；
  日志脱敏、SQLite WAL、`unilogin:void` 数据维度、审计与正常停服均实测。
- **核心协议 / 安全 / UX**：raw full 23/23、command main 26/26、防顶号 4/4、void 17/17、title/chat/0 提醒
  均真实执行通过；BCrypt-SHA256 存储、无明文、无未替换占位符在真实服务端确认。
- **未验证项**：真实 1.16.5 客户端 GUI/渲染/ghost、Tab 补全运行时、RCON 异步回包、在线模式/TrueUUID/
  代理/非 SQLite 后端、3 次错密与 authTimeout 真服场景、stale void 崩溃恢复等，均已在 §7 明确列出
  UNVERIFIED；不宣称通过。
