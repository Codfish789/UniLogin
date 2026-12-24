# UniLogin 1.19.4-Forge — 真实验证记录（VERIFICATION）

> 记录时间：2026-12-25 00:50（Asia/Shanghai）。**最终代码提交 `ec3442f`**（本 docs 提交随后，分支 HEAD 见
> `git log -1`）；最终产物 `build/libs/UniLogin-1.0.0-1.19.4-Forge.jar`，**21,621,410 字节**，
> SHA-256 **`fef3b8f83ea7e53f3a893a2414eb8384d10a9ecf9bfddbc0318d6533e2eac71e`**，Java 17 / major 61。
> 本文所有数字均来自本机真实执行；未执行/不可行项在 §8 明确列出，不把 raw 服务端结果说成真实客户端结果。
> 上一轮（12-24 11:20–11:40，jar `f8d38df5…`，50 tests）的 raw 结果只作历史证据；该轮在 fail3 暴露出
> 真实缺陷，修复后以本文件 §6 的最终 jar（`fef3b8f8…`）复跑数字为准。

## 1. 分支、基线、提交与产物

- 分支：`1.19.4-Forge`（**orphan**，无共同历史；`origin/1.19.4-Forge` 已 push）。未 merge/rebase/cherry-pick
  任何其他分支，未改 main、其他 worktree、契约原文或预览包。
- 参考基线：`1.20.1-Forge` 完成态（`0316c98`；代码 `ef0aaf6`）。本分支通过**文件级适配**把完整实现落到
  Minecraft 1.19.4 / Forge 45.2.16 的真实 API 上（见 §3）。
- 契约副本：`docs/contracts/`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json）与
  `docs/acceptance/FIRST_BATCH.md` 与 main@`406c08b129661d6e4a100897a3e172309221819c` **逐字节一致**；
  `docs/UX_STANDARD.md` 与 main@`d44da74fde5effbe0890b0a8f35d54a1ad8050c0` 一致（SHA-256
  `0b846c6a68a57237c42b7d42eb0cdd1cbe05d06b5dda6acf9033a17e99007612`）。根 `LICENSE` 与 main 一致（MITNC-1.0 原文）。
- 本分支提交：
  - `ea3d106` `feat(port): bootstrap 1.19.4-Forge from 1.20.1 baseline with Forge 45.2.16 build`
    —— 真实 1.19.4 API 适配 + 50 tests + 真实服务端/raw 初次跑通（jar `f8d38df5…`，历史）。
  - `ec3442f` `fix(runtime): kick 25 on third failed chat-command login; pin ForgeGradle 6.0.54`
    —— 修复聊天命令第 3 次错密不踢的真实缺陷 + 回归测试 + pin ForgeGradle（最终 jar `fef3b8f8…`）。
  - `docs(verification): record 1.19.4-Forge real build, tests and raw E2E evidence`（本文件与 README/CONTRACT 更新）。
- 构建（最终 jar，离线可复现）：`JAVA_HOME=jdk-17.0.20.1 ./gradlew --no-daemon --offline clean build`
  → **BUILD SUCCESSFUL in 1m 15s**；日志 `D:\Project\UniLogin-scratch\impl-1194-forge\build2.log`。
- `build/libs/` 只有 **一个** 文件：`UniLogin-1.0.0-1.19.4-Forge.jar`（21,621,410 B，SHA-256 `fef3b8f8…`）。
  未构建第二产物（plain/dev jar 输出到 `build/devlibs/`）。
- 产物内容核验（`jar tf` / `javap -verbose` / 解包）：
  - `io/github/codfish789/unilogin/UniLoginMod.class` **major version 61**（Java 17；minor 0）；
  - 总条目 **3532**；`net/minecraft/**`、`net/minecraftforge/**`、`com/mojang/**` 条目 **0**（不 shade MC/Forge）；
    relocated 第三方库条目 3062（H2/MySQL/MariaDB/PostgreSQL/jbcrypt 在
    `io/github/codfish789/unilogin/libs/**`；`org/sqlite/**` 保留原名并带 native 库，同 1.20.1 基线结论）；
  - `META-INF/mods.toml`：`modId=unilogin`、`version=1.0.0`、`forge [45,)`、`minecraft [1.19.4,1.20)`；
  - `pack.mcmeta`：`pack_format: 13`（1.19.4 的 `SharedConstants.RESOURCE_PACK_FORMAT=13`，从 mapped jar 读取确认）；
  - `META-INF/MANIFEST.MF`：`UniLogin-{Spec,Protocol,Schema,API}-Version` 四元组、`MixinConfigs: unilogin.mixins.json`、
    `MixinConnector: io.github.codfish789.unilogin.forge.mixin.UniLoginMixinConnector`；
  - `unilogin.mixins.json`：`mixins: []`，`server: [ServerLoginPacketListenerImplMixin, ServerGamePacketListenerImplMixin]`
    （仅 dedicated server 注册，客户端不加载 server mixin，同 1.20.1 修复）；
  - `data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json` 在包内；真实 1.19.4 服自动加载（§6.5）；
  - `assets/unilogin/i18n/` 10 语种 JSON、`assets/unilogin/ddl/` 4 份 DDL 在包内。
- 自动化测试：**51 tests / 14 个测试类，0 failed / 0 errors / 0 skipped**
  （`build/test-results/test/TEST-*.xml`；`build2.log` 中 `PASSED` 计数 51）。

## 2. 1.19.4 适配清单（相对 1.20.1-Forge 基线所做的真实改动）

| 项 | 1.20.1-Forge 基线 | 本分支 1.19.4 适配 |
| --- | --- | --- |
| 编译/运行环境 | MC 1.20.1 / Forge 47.4.32 / Java 17 | MC **1.19.4** / Forge **45.2.16** / Java 17；`official` 1.19.4 映射（MCP 20230314.122934） |
| 构建插件 | ForgeGradle `[6.0,6.2)`（动态） | ForgeGradle **6.0.54**（pin；Gradle 8.1.1 wrapper + Shadow 8.1.1） |
| 资源包格式 | `pack_format: 15` | **`pack_format: 13`** |
| 服务端/实体 API | `ServerPlayer.level()` | **`getLevel()`**（`ForgeBridge`、`ForgeEvents` 共 9 处） |
| 客户端 Screen 渲染 | `GuiGraphics` + `drawString(...)` 实例方法、`render(GuiGraphics, …)` | **`PoseStack` + `GuiComponent.drawString/drawCenteredString/fill` 静态方法、`render(PoseStack, …)`**（`UniLoginScreen`）；`EditBox.setFormatter`/`Button.tooltip`/`Tooltip` 在 1.19.4 均存在，眼睛按钮/掩码/Time/Attempts 布局逻辑不变 |
| 1.19.4 事件/网络类 | Forge 47 的 `ServerChatEvent` 等 | 用 Forge 45.2.16 真实签名编译：`ServerChatEvent#getRawText()`（无 `setMessage(String)`）、`CommandEvent`、`SimpleChannel`（`registerMessage(int, Class, BiConsumer, Function, BiConsumer)`）、`ClientboundCustomPayloadPacket(ResourceLocation, FriendlyByteBuf)` 等；全部真实编译通过 |
| 1.19.1+ 安全聊天 | 取消 `ServerChatEvent` 不改写 | 同策略；**Forge 45.2.16 验证**：事件由 `ChatDecorator`（`ForgeHooks.getServerChatSubmittedDecorator` → `onServerChatSubmittedEvent`）触发，取消后返回 null，`ServerGamePacketListenerImpl.lambda$handleChat$9` 在 `if (decoration == null) return;` 直接丢弃，不广播、不触发 chat validation 踢出；详见 §6.4 |
| void 数据维度 | 1.20.1 自动加载 | 同 2 个 JSON 在 1.19.4 自动加载/保存（§6.5 日志）；`EntityTravelToDimensionEvent` 放行规则同基线（仅 `unilogin:void` 起止） |
| 测试 | 50 tests / 15 类 | **51 tests / 14 类**（新增 1 个 chat 三错踢回归；类数与 1.20.1 不同因基线 1.20.1 有单独的类） |
| 历史 javadoc | 提及 1.20.1/Forge 47.4.32 | 源码少数 javadoc（`UniLoginMod`、`ClientState`、`Network`、`TrueUuidBridge`、`ServerLoginPacketListenerImplMixin`、`NetworkWireTest`）仍以 1.20.1 为“原始发现版本”说明；1.19.4 行为由测试/raw 实证，未改注释避免无意义改包（见 §4） |

未改：协议线上字节（`[discriminator u8=messageType] || "ULGN"|ver|type|…`）、AAD `unilogin:auth:v1`、RSA-2048
OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM、nonce/replay、BCrypt-SHA256 `$unilogin$bcrypt-sha256$12$…`、75 字符白名单、
Schema 1、API 1.0.0、10 语种 166 键、命令/权限/审计/保护/配置默认值（除 UX_STANDARD 增补）。

## 3. 真实缺陷：聊天命令 `/login` 第 3 次错密不踢（已修复）

- **发现**：最终 jar 之前的候选 jar（`f8d38df5…`）在真实 Forge 1.19.4 服上跑 `command-e2e.js --scenario fail3`：
  第 3 次错误 `/login` 收到 `Incorrect password.`，但 5 秒内 **无 `S2C_KICK(25)` 帧、连接未断开**（原 8 checks 6 过 2 败）。
- **根因**：`AuthManager.handleLoginFailure()` 在 `remainingAttempts<=0` 时把 outcome 标为 `terminal`；
  `applyOutcome()` 的聊天命令错误路径先进入通用 `if (terminal)` 分支（只对封禁/冲突/存储错误 kick），
  随后 `closeSession(s); return;`，而 `ERR_INVALID_PASSWORD && s.remainingAttempts==0` 的 KICK(25)+disconnect
  分支位于其后不可达。GUI/协议路径（`viaProtocol`）则在更早处正确处理，所以只影响聊天命令路径。
  该代码与 1.20.1-Forge 基线逐字节相同（是基线继承缺陷；main `BATCH_STATUS` 记录 1.20.4-Forge 也独立发现并修复同类问题）。
- **修复**（`ec3442f`）：在聊天命令错误路径的通用 `terminal` 分支之前先处理“最后一次允许失败”：
  `clearTitle` → 若在 void 则 `leaveVoidIsolation` → 发送 `S2C_KICK(ERR_TOO_MANY_ATTEMPTS=25)` →
  `closeSession` → `bridge.disconnect(localized tooManyAttempts)`；删除旧不可达分支。
- **回归**：
  - 新增 `CommandFlowTest.thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`：前 2 次错密无 KICK/无
    disconnect；第 3 次得到 KICK reason 25、恰好 1 次 disconnect、本地化 `Too many…` 文案、仍 UNAUTHENTICATED、
    聊天不回显密码（全量测试 50→51）。
  - 真实 Forge 1.19.4 服 + raw `fail3`：**8/8 PASS**；第 3 次观察到
    `S2C unilogin:auth type=0x05 wireLen=18 wireHex=05554c474e00010500190000000000000000`（reason=25），
    随后 kick_disconnect `Too many failed password attempts. Connection closed.` 并断开（§6.3）。
- 建议其他从同一基线派生的分支也补 chat 三错踢 raw 回归（本分支无法改其他 worktree）。

## 4. 自动化测试（51 tests / 14 类，全 PASS）

命令：`JAVA_HOME=jdk-17.0.20.1 ./gradlew --no-daemon --offline clean build`（`build2.log`）。测试类与数量：

| 测试类 | tests | 覆盖要点 |
| --- | --- | --- |
| `core.I18nAndPasswordTest` | 4 | 10 语种 166 键 + 占位符一致性、BCrypt-SHA256 KAT/升级、密码白名单/策略顺序、locale 回退/格式化 |
| `core.protocol.ProtocolVectorsTest` | 3 | `protocol-vectors.json` 全向量逐字节往返、AuthSubmit 明文/AAD 与 Crypto 互验、头校验区分版本不兼容/格式错 |
| `core.runtime.AuthFlowTest` | 1 | 协议状态机：Challenge→Hello→REGISTER→LOGIN、错密 remaining 2/Challenge 轮换/重试成功、审计不含密码 |
| `core.runtime.CommandFlowTest` | **5** | 聊天命令完整生命周期 register/login/changepassword/logout/unregister、GUI 重开/管理员命令/权限/审计、IP 注册限制、**新增 chat 三错踢回归** |
| `core.runtime.PremiumFlowTest` | 4 | SPI 强可信自动建号、TrueUUID 反射（mock，失败关闭）、无密码 premium 账号约束、requireAll 策略 |
| `core.runtime.LoginGuardTest` | 2 | 同 UUID/同名重复登录拒绝、豁免会话不锁 |
| `core.storage.StorageTest` | 4 | SQLite WAL/持久化/失败计数/会话/密码绑定/purge、H2 初始化持久化、失败窗口纯函数 |
| `core.client.ClientViewPolicyTest` | 7 | 标题=表单名非产品名、倒计时按整体 deadline 不回满、Attempts 仅 Login/真实值、guide 文案、提醒默认、交互锁条件、logout 策略 |
| `core.client.ReminderStyleTest` | 4 | 常驻 title 条件、倒计时 ceil/边界、10/50/10→0/1_000_000/0 常量、渐变色夹取 |
| `core.config.UxStandardConfigTest` | 4 | UX 默认值（display=title/interval=10/isolation=lockdown）、生成配置写入/round-trip、缺键兼容/reload、非法值回退+WARN |
| `core.isolation.IsolationPolicyTest` | 5 | mode 解析、void 网格确定性/512 分散、locked travel 仅放行 void、returnDimension 不返回 void、严格组合回退 lockdown |
| `forge.ForgeBridgeProxyTest` | 1 | 未实现 proxy 模式永不确认 IP（Fail-Closed） |
| `forge.mixin.MixinWiringTest` | 4 | server-only mixin 注册、无 runtime 时守卫 inert、config/refmap 与注解一致、handler 在 HEAD cancel |
| `forge.NetworkWireTest` | 3 | 双向 raw 发送带显式 discriminator、wire=type||appFrame 全消息、防 0x13 覆盖回归 |

说明：测试通过真实 `AuthManager` + 真实 SQLite/H2 + 临时目录；`mvn`/JUnit 输出见
`build/reports/tests/test/index.html`。未删改既有断言；唯一新增断言在 `CommandFlowTest`。

## 5. 真实 Forge 1.19.4 Dedicated Server

- 安装（scratch，仅测试）：`D:\Project\UniLogin-scratch\impl-1194-forge\server\`
  - 下载 `forge-1.19.4-45.2.16-installer.jar`（maven.minecraftforge.net），
    `java -Dhttps.proxyHost=127.0.0.1 … -jar forge-…-installer.jar --installServer` → “The server installed successfully”；
  - 运行参数：`java -Xms1G -Xmx2G @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.19.4-45.2.16/win_args.txt nogui`（JDK 17.0.20.1）；
  - `server.properties`：`online-mode=false`、`enforce-secure-profile=false`、`allow-flight=true`、`difficulty=peaceful`、
    `server-ip=127.0.0.1`、`server-port=25684`、`level-type=minecraft\:flat` + 显式 bedrock-only `generator-settings`
    （1.19.4 需要显式 layers；原 `{} ` 会报 `No key layers in MapLike[{}]`；修复后最终全部 run **无 ERROR 日志**）、
    `generate-structures=false`、`view-distance=4`；
  - 每次 run 由 `run-raw.ps1` 清空 `world/ config/unilogin/ logs/ .mixin.out`、装入当前 `build/libs/*.jar` 与 fixture 配置；
    结束时向 stdin 发 `stop`，实测每次 `exitCode=0` 并记录 `UniLogin stopped`。
- 启动证据（最终 jar，`runs\full-e2e\server-latest.log`）：
  - `Successfully loaded Mixin Connector [io.github.codfish789.unilogin.forge.mixin.UniLoginMixinConnector]`
  - `Forge mod loading, version 45.2.16, for MC 1.19.4 with MCP 20230314.122934`
  - `UniLogin log redaction filter installed on 8 appender(s)`
  - `Done (4.560s)! For help, type "help"`
  - `UniLogin 1.0.0 started: storage=SQLITE status=OK`
  - 停服：`UniLogin stopped` → `Saving chunks for level 'ServerLevel[world]'/unilogin:void`（自定义维度确已加载并保存）
- 最终 10 个 run 的 `server-latest.log` 均 `ERROR` 行 0、`Exception in server tick loop` 0、`Chat message validation` 0；
  唯一日志噪声是 Forge version-checker 联网 `HttpConnectTimeoutException`（测试机无外网代理；不影响功能）。
- 最终 jar 下 `config/unilogin/config.json` 自动生成并含 `chatReminderIntervalSeconds: 10`、
  `chatReminderDisplay: "title"`、`isolationMode: "lockdown"`；SQLite `config/unilogin/unilogin.db` 与
  `logs/unilogin-audit.log` 随每个 run 复制进证据目录。
- 端到端 raw 客户端：`minecraft-protocol` 1.68.0（其 `minecraft-data` 含 1.19.4 / protocol 762），
  `version: '1.19.4'`、`auth: 'offline'`；真实完成 1.19.4 离线登录、`custom_payload`、`chat_command`、
  `chat_message`、`block_*`、title 等真实协议包（不是 mock 服务端）。脚本/夹具位于
  `D:\Project\UniLogin-scratch\impl-1194-forge\client\` 与 `fixtures\`（scratch，不入库）。

## 6. 最终 jar（`fef3b8f8…`）真实 raw E2E 结果

每个 run 目录（`D:\Project\UniLogin-scratch\impl-1194-forge\runs\<label>\`）含 `server-stdout.log`、
`server-stderr.log`、`server-latest.log`、`client/stdout+日志`、`client-result.json`、`results\<result>.json`、
`installed-config.json`、`unilogin-audit.log`、`unilogin.db`、`runner.log`；`runner.log` 第二行记录本次
jar 大小 21,621,410 / SHA-256 `fef3b8f8…`（10 个 run 全部一致）。

| # | 场景 / 脚本 | 配置 fixture | 结果 | 证据目录（`runs\`）与结果文件 |
| --- | --- | --- | --- | --- |
| 1 | raw 协议 full（`unilogin-e2e.js --scenario full`） | 生成默认（title/10/lockdown） | **23/23 steps PASS** | `full-e2e\`；`results\1.19.4-forge-2026-12-24T16-38-20-931Z.json` |
| 2 | 无客户端聊天命令 main（`command-e2e.js --scenario main`） | `default.json` | **26/26 checks PASS** | `command-main\`；`results\command-1.19.4-forge-main-2026-12-24T16-39-08-122Z.json` |
| 3 | 聊天命令三错踢（`--scenario fail3`） | `default.json` | **8/8 PASS** | `fail3\`；`results\command-1.19.4-forge-fail3-2026-12-24T16-36-16-366Z.json` |
| 4 | 认证超时（`--scenario timeout`，authTimeout=10） | `timeout.json` | **4/4 PASS** | `timeout\`；`results\command-1.19.4-forge-timeout-2026-12-24T16-37-21-754Z.json` |
| 5 | 1.19.4 安全聊天合规（`chat-signing-1194.js`） | 生成默认 | **13/13 PASS** | `chat-signing\`；`results\chatsign-2026-12-24T16-40-07-493Z.json` |
| 6 | 常驻彩色 title + 每秒倒计时（`raw40-1194.js`） | `title.json` | **24/24 PASS** | `title\`；`results\raw40-result-2026-12-24T16-41-03-212Z.json` |
| 7 | `chatReminderDisplay=chat`（`raw38-1194.js --expect=chat`） | `chat.json` | **13/13 PASS** | `chat\`；`results\raw38-chat-result-2026-12-24T16-42-19-233Z.json` |
| 8 | `chatReminderIntervalSeconds=0`（`raw0-1194.js`） | `zero.json` | **3/3 PASS** | `zero\`；`results\raw0-result-2026-12-24T16-43-44-637Z.json` |
| 9 | `isolationMode=void`（`raw43-1194.js`） | `void.json` | **22/22 PASS** | `void\`；`results\raw43-result-2026-12-24T16-44-49-505Z.json` |
| 10 | 防顶号 + 未登录 Tab（`hardening-1194.js`） | `default.json` | **22/22 PASS** | `hardening\`；`results\hardening-forge-2026-12-24T16-45-43-407Z.json` |

**合计 158/158 checks PASS，0 fail，0 UNVERIFIED check。** 所有脚本均自 1.20.1 适配（`version: '1.19.4'`；
1.19.4 包名 `set_title_subtitle` 等一致；`raw43` 的世界位置断言要求平坦 bedrock 世界，测试世界按 §5 配置）。
`raw0-1194.js` 输出的 `checksPass/checksFail` 字段为空（脚本字段名差异），其 `client-result.json` 的
`pass=true` 与日志 `SCENARIO_RESULT raw0 checksPass=3 checksFail=0` 一致。

### 6.1 场景要点（真实观测）

- **full（23/23）**：Challenge wire 前缀 `01554c474e000101`（type 0x01 + `ULGN` + u16 1 + 0x01）；RSA 公钥 DER
  294 字节；ClientHello→ModeState；未知账号 LOGIN→`ERR_NOT_REGISTERED`；REGISTER→`OK` 自动登录
  （`remainingAttempts=255`, `authMethod=1`）；新连接 LOGIN→OK；错密→`ERR_INVALID_PASSWORD(1)`、
  `remainingAttempts=2` 且立即轮换新 Challenge（旧 nonce 失效）；正确密码→OK 并收到绿色确认行；
  `AuthSubmit` 每次加密随机（RSA/AES 密文随 nonce/IV 变化），密码不在任何日志中。
- **command main（26/26）**：不用客户端 Mod、不应答 ClientHello；宽限约 2s 后只收到 1 条
  `[UniLogin] Not registered. Use /register <password> <confirm>`；真实 `ServerboundChatCommandPacket`（1.19.4
  `chat_command`）完成 `/register`→自动登录→`/login`（已登录拒绝）→`/changepassword`→`/logout`→新密码
  `/login`→`/unregister`（默认禁用被拒）→`/unilogin help`（已认证可见）；非 OP `/unilogin info` 被拒；
  `/logout` 单条；全部反馈无未替换占位符。
- **fail3（8/8）**：注册→`/logout`→连续 3 次错 `/login`；第 1、2 次仅 `Incorrect password.` 并轮换 Challenge；
  第 3 次先 `Incorrect password.`，随即 `S2C_KICK` wire `05554c474e00010500190000000000000000`（type 0x05，
  reason=25 `ERR_TOO_MANY_ATTEMPTS`，banRemaining=0），客户端收到 kick_disconnect
  `Too many failed password attempts. Connection closed.` 并断开（`disconnected=true`）。
- **timeout（4/4）**：`protocol.authTimeoutSeconds=10`；不发 ClientHello/不认证；约 10.17s 时收到
  `S2C_KICK` `05554c474e000105001a0000000000000000`（reason=26 `ERR_IDLE_TIMEOUT`），断开原因
  `Login timed out (10s). Please reconnect and log in.`。
- **title（24/24）**：默认 fixture `display=title, interval=10`；未注册 CHAT：初始只有 1 条短 `/register` guide；
  随后 **常驻** `[ Register ]` 大标题（原始 JSON 多段颜色/加粗，非纯白；`Register` 逐字渐变色）+
  多色副标题 `/register <password> <confirm> · 57s`（`/register` aqua bold、参数 gray、`·` dark_gray、
  `57s` gold bold），仅重发 Subtitle 更新秒数、不重发 Title/Fade；`TitleFade(0, 1000000, 0)`；连续采样
  倒计时逐秒递减且 10s 周期之间 title 不移除；`chat` 无新增；`/register` 成功→`ClearTitles` + 1 行绿色确认，
  之后 11.5s 无 title/chat；`/logout`→仅 1 条 `Logged out. /login <password> or /login gui` + 常驻
  `[ Login ]` + `/login <password> · 60…56s` 每秒变化；`/login` 成功→`ClearTitles` + 绿色确认，之后无 title。
- **chat（13/13）**：fixture `display=chat, interval=10`；初始 guide 后每 ~10s 一条单行短提醒
  `[UniLogin] /register <password> <confirm> (48s)`、`(38s)`；全程 0 title/subtitle；注册成功 1 行绿字且之后
  无提醒；`/logout` 单条 `Logged out...`；~10s 后 `[UniLogin] Please log in: /login <password> (50s)`；无 title。
- **zero（3/3）**：fixture `interval=0, display=title`；仅初始 1 条 guide；15s 观察窗内无 title/subtitle、
  无周期 chat 提醒。
- **hardening（22/22）**：同 UUID/同名、大小写变体（offline UUID 相同）的新连接在 Pre-Play 被拒且旧玩家 A
  全程在线、可继续命令；无关玩家仍可入服；未认证 `tab_complete` 无任何 `tab_complete` 响应（不泄露命令/
  玩家名）；A 注册后同一批 `/reg`、`/log`、`/chang`、`/msg <prefix>` Tab 正常返回 `register`、`login+logout`、
  `changepassword`、在线玩家名。

### 6.2 `isolationMode=void`（raw43 22/22）细节

- fixture `void.json`（title/10/void），平坦 bedrock 世界（预 void 锚点 `(10.5, -63, -4.5)`，overworld）。
- 加入：`login` 初始 world=`minecraft:overworld`；随后 `change_game_mode→3`、`respawn dim=unilogin:void
  gamemode=3`、位置落在 UUID 网格点 `(x,z) ≡ (0.5, 0.5) mod 512, y=100`（例：`(-33279.50, 100, 503808.50)`），
  客户端实际收到维度包 `unilogin:void`（服务端自定义维度自动加载）；常驻 `[ Register ]` + `/register … · 57s`
  在 void 中正常；只有 1 条 chat guide。
- `/register` 成功：`clear_titles`、`change_game_mode→0`、`respawn dim=minecraft:overworld gamemode=0`，
  坐标回到 `(10.50, -63.00, -4.50)`（与 preVoid 一致），1 行绿色确认，之后无 title。
- `/logout`：单条 logout 行 + `change_game_mode→3` + `respawn unilogin:void`，回到**同一**网格点；常驻
  `[ Login ]` + `/login <password> · 59s…`；`/login` 成功回 overworld 原锚点、绿色确认、title 清空。
- `/logout`→void 后 abrupt close→1.3s 后同用户名重连：`login` world=`minecraft:overworld`（playerdata 未留在
  void；服务端在退出时已回传）、首位置 = overworld 锚点 `(10.5,-63,-4.5)`，随后再次进入 `unilogin:void`
  SPECTATOR、`[ Login ]` 常驻、`/login` 回原锚点。本场景证明“退出回传 + 重连不困 void + 再入 void”，
  **不是** 强杀/崩溃后 playerdata 真的在 void 的救援路径（见 §8）。
- 说明：`raw43-1194.js` 的 `reconnect_rescued_to_overworld_before_void` 断言是
  `overworld 非 spectator respawn || (overworld 位置 y<50 && 最后 respawn 为 void)`；本次走后者（首位置 y=-63），
  依赖 §5 的平坦世界配置；第一次用默认地形（y≈95）时该断言与 `register_restores_position` 的 `y<50`
  条件失败（返回坐标本身与锚点完全一致），改回原测试的 bedrock flat 世界后 22/22——不是产品失败。
- 组合：`void` 与 `safeSpawn`/`inventoryBackup` 同时开启回退 lockdown + WARN 仅由
  `IsolationPolicyTest.strictProtectionOptionsFallBackToLockdown` 单测覆盖；未实机组合。
- `unilogin:void` 的世界数据在停服日志确认被保存（`Saving chunks for level 'ServerLevel[world]'/unilogin:void`），
  最终 10 个 run 均有该行。

### 6.3 1.19.1+ 安全聊天与命令签名合规（chat-signing 13/13）

- 代码：`ForgeEvents.onServerChat(ServerChatEvent)` 仅在 `rm.isLocked(player)` 时 `event.setCanceled(true)`，
  **不调用 setMessage、不改写/重建签名消息**；非锁定玩家（已认证/豁免）完全不干预。未认证时若原消息不以
  `/` 开头，额外发本地化 `Use commands. To log in: /login <password>`。斜杠命令由真实
  `ServerboundChatCommandPacket` 处理，Forge `CommandEvent` 只允许 `/login`、`/register`、配置白名单与
  `/unilogin gui`，其余未认证命令取消并回 `command_not_allowed`。
- Forge 45.2.16 源码/字节码核对（`forge-1.19.4-45.2.16-sources.jar` + mapped jar `javap -c`）：
  `ForgeHooks.onServerChatSubmittedEvent` 在取消时返回 `null`；`ServerGamePacketListenerImpl.lambda$handleChat$9`
  在 `decoration == null` 时直接 `return`（不广播、不 kick）；消息在此之前已完成 `getSignedMessage` 解码，
  取消发生在验证之后，因此不会因“签名被改”触发 `Chat message validation failure`。
  `Commands.performCommand` 触发 `CommandEvent` 是我们的命令拦截点。
- 实测（raw offline 1.19.4 客户端，`enforce-secure-profile=false`）：
  1. 未认证 `/` 外聊天 `hello-before-login`：无 `player_chat` 广播；收到 `[UniLogin] Use commands. To log in:
     /login <password>`；**连接保持**（无 kick_disconnect / 无 validation 错误）。
  2. `/register` 成功后 `hello-after-login`：收到 `player_chat`（`plainMessage=hello-after-login`），连接保持。
  3. `/logout` 后 `hello-after-logout`：再次被丢弃 + 收到 commands 指引，连接保持。
  服务端日志无 `Chat message validation failure`/无异常踢出（仅有客户端主动断开 `lost connection: Disconnected`）。
- **限制**：raw 客户端是离线/无 Mojang profile key，发送的是无签名 `chat_message`（`signature` 缺省）与无参数签名
  的 `chat_command`（`argumentSignatures=[]`）；未使用正版账号 + `enforce-secure-profile=true` 的签名会话实测，
  未测带签名参数的命令（如 `/msg`）。协议层 `ServerboundChatPacket`/`ServerboundChatCommandPacket` 的 1.19.4
  字段由 minecraft-protocol 真实编码，取消路径由源码/字节码确认。

## 7. UX_STANDARD 对齐与契约偏差

- **配置**：`chatReminderIntervalSeconds` 默认 10、`chatReminderDisplay` 默认 `title`、`isolationMode` 默认
  `lockdown`；写入生成配置、缺键兼容旧配置、大小写/trim/非法回退+WARN、`/unilogin reload` 重载逻辑在
  `UxStandardConfigTest` 覆盖。**未在真实服务器上做 reload 后 raw 复测**（基线代码有 reload，本轮未测）。
- **GUI**：`UniLoginScreen` 已按 1.19.4 `PoseStack`/`GuiComponent` API 重写渲染；标题仅 Register/Login/
  Set Password、每密码框 20×20 代码绘制眼睛（独立 toggle/tooltip）、Time left/Attempts left 在输入框下、
  真实 `authDeadline`/`remainingAttempts`、854×480 逻辑布局、Esc 不关、成功绿字/清空输入等逻辑由
  `ClientViewPolicyTest`/`ReminderStyleTest` 覆盖并真实编译；**真实 1.19.4 Forge 客户端渲染/点击/小窗/眼睛
  tooltip 未实测**。
- **提醒**：title/chat/0 三模式 raw 全过（§6）；10 语种 166 键单测过；颜色/加粗在 raw 中按真实 JSON 组件核验；
  真实客户端视觉未验。
- **保护**：服务端取消交互/破坏/放置/丢弃/拾取/容器/攻击/伤害/使用/睡眠/挂载/其他维度传送，
  取消交互/破坏/放置后 `ClientboundBlockUpdatePacket` 回发目标+六邻块并重发背包/容器（`ForgeEvents.resyncBlock/
  resyncInventory`）；客户端本地锁在 `ClientEvents`（`InputEvent.InteractionKeyMappingTriggered` 的 attack/use/
  pick 取消 + 本地 `PlayerInteractEvent`/`AttackEntityEvent` 取消，仅在 `ClientState.interactionLocked()` 时）。
  **本轮的 raw E2E 未包含挖放/交互 ghost 场景，真实客户端本地锁/ghost 未验**（见 §8）。
- **隔离**：lockdown 默认回归（full/command/title/chat/zero/chat-signing/hardening 均默认或 lockdown fixture）；
  void raw 22/22（§6.2）；`allowLockedTravel`、`teleport` 实际维度校验、`voidSpot` 网格、回退 lockdown 单测。
- **偏差清单（全部来自 main 已批准的 UX_STANDARD 增补，未改冻结契约）**：
  1. `protocol` 新增 `chatReminderDisplay`、`isolationMode`；`chatReminderIntervalSeconds` 默认恢复 10；
  2. i18n 新增 `unilogin.reminder.title.register/login`、`unilogin.reminder.subtitle.register/login` 4 键（10 语种共 166 键）；
     若干 UI/聊天/提醒文案值按标准调整（短 guide、单条 logout、title 文案去 `- UniLogin`、绿色确认等）；
  3. GUI 重排/眼睛按钮/状态行/倒计时/次数语义；title 常驻渐变+每秒副标题倒计时；`chat` 10s 短提醒；
  4. 客户端本地交互锁 + 服务端 ghost resync；未登录 Tab 丢弃；防顶号 Pre-Play 守卫（继承 1.20.1 修复）；
  5. `unilogin:void` 数据维度 + `isolationMode=void` 行为 + 与严格保护选项组合回退 lockdown+WARN；
  6. 原生 `ServerChatEvent`/`CommandEvent` 1.19.1+ 合规模板（非契约新增，属实现方式）；
  7. 修复聊天命令第 3 次错密未 KICK(25)（把基线应有行为补正确）。
- Protocol 1 线缆/AAD/向量/Schema 1 DDL/API 1.0.0 公共签名/Mod 版本/Mod ID/group/包名/通道/Jar 命名均未偏离。
  1.19.4 平台适配（§2）不涉及线缆/表结构/API 变化。

## 8. 未验证 / 限制（如实声明）

1. **真实 Minecraft 1.19.4 Forge 客户端未启动**：`UniLoginScreen` 的 1.19.4 `PoseStack` 渲染/眼睛图标/标题
   颜色/时间次数行/854×480 布局/点击与 tooltip、客户端本地锁、ghost 视觉、弹窗守卫、按键、`/login gui`/REAUTH
   界面、void 空无画面与 nonAir/entityCount 均 **UNVERIFIED**（仅真实编译 + 纯 Java 策略测试 + 打包级核对）。
   本轮 raw 客户端只证明服务端协议/文案/title 包/维度状态，不能替代真实客户端验收；无截图。
2. **安全聊天签名**：未用正版账号（profile key）在 `enforce-secure-profile=true` 下测签名 chat/command；
   raw 仅离线无签名消息。Forge 45.2.16 取消不改写路径经源码/字节码核对 + 离线 raw 无踢出实证，但不能宣称
   已覆盖真实正版签名会话。
3. **cross-loader 1.19.4**：本任务只做 1.19.4-Forge；无 1.19.4 Fabric/NeoForge 分支可互连测试。协议字节按
   Protocol 1 向量单测（`ProtocolVectorsTest` 3/3）与 raw full 字节实测一致；未做跨加载器实测。
4. **ghost/保护实测**：raw E2E 未做未认证挖/放/右键→block resync 与认证后可挖放持久测试；客户端本地锁与
   服务端 resync 只有代码/单测/静态级证据（与 1.20.1-Forge 同等未验项）。
5. **void 救援**：未做服务端 `kill -9`/崩服后 playerdata 留在 `unilogin:void` 的真正 rescue 实测
   （代码 `onPlayerJoin → rescueStaleVoid` + `IsolationPolicyTest` 仅单测）；未测两玩家在 void 的互不可见
   （网格分散为确定性 512 格，单客户端 raw 只看到自己）；未用 RCON/存档统计 nonAir/entityCount；未测
   `void` × `safeSpawn`/`inventoryBackup` 实机组合；未测 void 过程中超时/踢出的回传（仅 `/logout`/`/register`/`/login`/断线）。
6. **存储/后端**：SQLite 实机（真实服务端生成 `unilogin.db`、审计日志；单元测试覆盖 WAL/失败/会话/持久化）；
   H2 仅单测；MySQL/MariaDB/PostgreSQL 仅编译+代码路径，未连真库；存储故障 Fail-Closed 未实机模拟
   （`StorageTest.failureWindow...` 单测 + 代码）。
7. **TrueUUID / 代理 / 在线模式 / LAN**：TrueUUID 仅 mock SPI/反射测试；代理模式非 NONE 仅单测 Fail-Closed
   （未实现 Bungee/Velocity 转发）；`online-mode=true` 自动休眠/正版自动建号未实机；LAN/单人世界未测。
8. **管理员/运维**：管理员命令/权限/审计在 `CommandFlowTest` 单测覆盖，未在真实服务器以 OP 玩家或控制台
   逐条实测；`/unilogin reload`、`purge`、`forcelogin` 等未实机；未测真实控制台密码脱敏（有 `LogRedaction`
   安装 8 appender 的启动日志 + 单元级审计断言）。
9. **pending_restore/inventoryBackup/safeSpawn · IP 会话/封禁的实际计时**：仅单测/代码；未实机做临时封禁、
   IP 注册限制、IP 会话。
10. **其他**：未跑 GTNH/其他模组、未测 1.19.4 真实客户端 Mixin（本分支无客户端 mixin，仅 server mixin 已加载）；
    未测多加载器联动；未评测性能/压测；未做独立 verifier 复跑（由 lead/verifier 后续复核）。

## 9. 复现命令（本机）

```powershell
# 1) 构建 + 单测（JDK 17；首次联网，缓存热后 --offline）
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.19.4-Forge
.\gradlew.bat --console=plain --no-daemon --offline clean build
# -> build/libs/UniLogin-1.0.0-1.19.4-Forge.jar (only jar), 51 tests

# 2) 真实 Forge 1.19.4 服务端 + raw E2E（scratch 设施；每次清空 world/config/db）
$d='D:\Project\UniLogin-scratch\impl-1194-forge'
& "$d\run-raw.ps1" -Script "$d\client\unilogin-e2e.js" -Label full-e2e -ScriptArgs @('--scenario','full','--label','1.19.4-forge')
& "$d\run-raw.ps1" -Script "$d\client\command-e2e.js" -Label command-main -Config "$d\fixtures\default.json" -ScriptArgs @('--scenario','main','--label','1.19.4-forge')
& "$d\run-raw.ps1" -Script "$d\client\command-e2e.js" -Label fail3 -Config "$d\fixtures\default.json" -ScriptArgs @('--scenario','fail3','--label','1.19.4-forge')
& "$d\run-raw.ps1" -Script "$d\client\command-e2e.js" -Label timeout -Config "$d\fixtures\timeout.json" -ScriptArgs @('--scenario','timeout','--label','1.19.4-forge')
& "$d\run-raw.ps1" -Script "$d\client\chat-signing-1194.js" -Label chat-signing
& "$d\run-raw.ps1" -Script "$d\client\raw40-1194.js" -Label title -Config "$d\fixtures\title.json"
& "$d\run-raw.ps1" -Script "$d\client\raw38-1194.js" -Label chat -Config "$d\fixtures\chat.json" -ScriptArgs @('--expect=chat')
& "$d\run-raw.ps1" -Script "$d\client\raw0-1194.js" -Label zero -Config "$d\fixtures\zero.json"
& "$d\run-raw.ps1" -Script "$d\client\raw43-1194.js" -Label void -Config "$d\fixtures\void.json"
& "$d\run-raw.ps1" -Script "$d\client\hardening-1194.js" -Label hardening -Config "$d\fixtures\default.json"
```

服务端 scratch 目录 `D:\Project\UniLogin-scratch\impl-1194-forge\server\`（Forge installer 45.2.16 安装；JDK 17；
端口 25684）；`run-raw.ps1` 将 `build/libs/UniLogin-1.0.0-1.19.4-Forge.jar` 复制到 `mods/`、清理状态、等待
`Done (`、运行 node 客户端、结束后 `stop` 并复制证据。raw 脚本/夹具来自 1.20.1 验证设施的 1.19.4 适配
（版本串、包名/断言；见 §6 说明），仅存于 scratch、不随仓库提交。

## 10. 收尾状态

- 所有本轮启动的 Forge 1.19.4 服务端均已通过 stdin `stop` 优雅停止（`UniLogin stopped`，exit 0）；端口 25684
  无残留监听；测试世界/DB/审计/配置只位于 scratch（`impl-1194-forge\server`、`impl-1194-forge\runs`），不在仓库中。
- 未修改 main、契约原文、其他 worktree、预览包；`docs/contracts` 与 `docs/UX_STANDARD.md` 为 main 原样副本。
- 分支最终状态：`ec3442f` 代码/测试 + docs 提交，已 push `origin/1.19.4-Forge`；工作区 clean
  （build/.gradle/run/logs/db/config 均由 `.gitignore` 排除）；未打 tag（由 lead 验收后打 `v1.0.0+1.19.4-Forge`）。
- 剩余待办（建议）：真实 1.19.4 Forge 客户端 GUI/ghost/void 视觉验收；正版签名聊天实测；崩服 void rescue；
  独立 verifier 复跑；如 lead 决定将其纳入预览包。
