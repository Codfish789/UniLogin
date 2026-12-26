# UniLogin 1.19.4-Forge — 真实验证记录（VERIFICATION）

> 记录时间：2026-12-25 00:50（Asia/Shanghai）。**最终代码提交 `ec3442f`**（本 docs 提交随后，分支 HEAD 见
> `git log -1`）；最终产物 `build/libs/UniLogin-1.0.0-1.19.4-Forge.jar`，**21,621,410 字节**，
> SHA-256 **`fef3b8f83ea7e53f3a893a2414eb8384d10a9ecf9bfddbc0318d6533e2eac71e`**，Java 17 / major 61。
> 本文所有数字均来自本机真实执行；未执行/不可行项在 §8 明确列出，不把 raw 服务端结果说成真实客户端结果。
> 上一轮（12-24 11:20–11:40，jar `f8d38df5…`，50 tests）的 raw 结果只作历史证据；该轮在 fail3 暴露出
> 真实缺陷，修复后以本文件 §6 的最终 jar（`fef3b8f8…`）复跑数字为准。

> **当前最终状态（2026-12-26 06:30，task-126 hotfix）**：代码提交 `0deae34`（docs 提交随后）；最终产物 `build/libs/UniLogin-1.0.0-1.19.4-Forge.jar`，**21,645,090 字节**，SHA-256 `5bcdaa17595b935b7a6a611f4870425921dfbc0c646b333406253b222dfaeb8e`，Java 17 / major 61，**69 tests / 16 类**；Forge 45.2.16 事件可取消性审计 + 客户端空点击崩溃修复 + 怪物目标清理。**§12 为当前最终状态**；§11 是 Retrofit task-106 阶段（代码 `7fa45f5`，jar `9ce86ab3…`，63 tests / 291 raw checks）的历史记录，§1–§10 更早；与 §12 冲突处以 §12 为准。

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

---

## 11. Retrofit task-106：actionbar/i18n、默认 void 硬冻结、锁定玩家安全、有状态 meta 清除（2026-12-25 07:35；task-106 阶段，已被 §12 覆盖）

> **本节是 task-106 阶段的最终状态（其后被 §12 的 task-126 hotfix 覆盖）**，覆盖 §1–§10 的旧默认（`lockdown`、旧 subtitle 含秒数、无 actionbar、无安全包过滤/信息隐藏、
> 51 tests、jar `fef3b8f8…`）。§1–§10 保留为 1.19.4 首次移植（UX 标准第一版）的历史证据；与本节冲突处以本节为准。
> 对齐依据：main `docs/RETROFIT_CHECKLIST.md`（main@`7399a36c`）、`docs/UX_STANDARD.md`（main@`83dac791`，15,691 B，
> SHA-256 `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`）与 1.20.1-Forge 最终
> `2d22720`（task-78 `1cd7959` + task-93 `adb67a8`）实现；raw 脚本取自 1.19.4-Fabric `retro-client`（同 MC 1.19.4
> 原生协议，已按其 task-103 演练）并新增/改写 `raw38-retro.js`（chat 模式 actionbar 缺席断言、14 checks）与
> `ghost-retro-forge.js`（Forge RCON 端口/path 适配）。脚本/夹具只存 scratch（`D:\Project\UniLogin-scratch\impl-1194-forge\`），不入库。

### 11.1 提交、构建、产物

- 代码提交：`7fa45f5`（`feat(ux): retrofit actionbar/i18n, default void hard-freeze, locked packet security and metadata clear (task-106)`；
  `src` 33 文件（28 改 + 5 新；commit 共 34 文件，另含 `docs/UX_STANDARD.md` 同步），含 10 语种 i18n、`IsolationSecurityPolicy`、`IsolationSecurityPolicyTest`、`PlayerListMixin`、
  `ForgeIsolationGuard`、`ForgeLockedPacketFilter`）；本 docs 提交随后。已 push `origin/1.19.4-Forge`。
- `docs/UX_STANDARD.md`：与 main 最新逐字节一致（15,691 B，SHA-256 `274a229f…`；main@`83dac791` 版本）；
  `docs/contracts/` 7 文件、`docs/acceptance/FIRST_BATCH.md`、`LICENSE` 仍与 main@`406c08b` 逐字节一致（未改冻结契约）。
- 最终 clean build：`JAVA_HOME=C:\Program Files\Java\jdk-17.0.20.1 ./gradlew --no-daemon --offline clean build`
  → **BUILD SUCCESSFUL in 1m 58s**（日志 `impl-1194-forge\retro-build-final2.log`），**63 tests / 15 个测试类，0 failed / 0 errors / 0 skipped**。
- **最终产物**：`build/libs/UniLogin-1.0.0-1.19.4-Forge.jar`（`build/libs` 唯一文件），**21,643,812 字节**，
  SHA-256 **`9ce86ab36a19c4c12b529b2c5452e29637c56239a2a699e2dff0fbf368553b78`**，Java 17 / **major 61**。
  `jar tf` 3536 条目；`net/minecraft/**`、`net/minecraftforge/**`、`com/mojang/**` 条目 **0**；`unilogin.mixins.json`：
  `mixins: []`、`client` 无、`server: [ServerLoginPacketListenerImplMixin, ServerGamePacketListenerImplMixin, PlayerListMixin]`；
  `unilogin.refmap.json` 仍为原 2 条（`handleAcceptedLogin→m_10055_`、`handleCustomCommandSuggestions→m_7741_`），新增注入全部
  采用 official+SRG 双名称 + `remap=false`，不依赖生成 refmap；`data/unilogin/{dimension,dimension_type}/void.json` 纯 datapack JSON 在包内。
- 1.19.4 SRG 核对：用安装服 `server-1.19.4-20230314.122934-srg.jar` 的 `javap -p -s` 与 `_mapped_official_1.19.4.jar`
  对照——`ServerGamePacketListenerImplMixin` 使用的 **45 个 `m_xxxxx_` 方法名全部存在于 1.19.4 SRG 类**，official 名对应关系
  一致（含 `handleMovePlayer m_7185_`、`handleTeleportToEntityPacket m_6936_`、`handleClientInformation m_5617_`、
  `send m_9829_ / m_243119_`、`handlePlayerAction m_7502_`、`handleUseItemOn m_6371_`、`handleContainerClick m_5914_`、
  `handleChatAck m_241885_`、`handleChatSessionUpdate m_252797_` 等）；`PlayerListMixin` 的 `placeNewPlayer → m_11261_` 与
  1.19.4 `PlayerList` 一致（descriptor `(Lnet/minecraft/network/Connection;Lnet/minecraft/server/level/ServerPlayer;)V`）。
- 既有 refmap 两条仅保留给 `ServerLoginPacketListenerImplMixin`（防顶号登录守卫）与原 Tab 守卫；1.19.4 真实服务端启动日志
  `Successfully loaded Mixin Connector [io.github.codfish789.unilogin.forge.mixin.UniLoginMixinConnector]`、Mixin 0.8.5 / JAVA_17，
  无 `Mixin apply failed`/`InjectionError`/`NoSuchMethodError`（18 个最终 run 启动日志均如此）。

### 11.2 测试（63 / 15 类）与新增覆盖

| 测试类 | tests | 备注 |
| --- | --- | --- |
| `core.client.ClientViewPolicyTest` | 7 | 标题/倒计时/Attempts/guide/提醒默认/交互锁/logout 策略 |
| `core.client.ReminderStyleTest` | 5 | 含新增 `actionbarCarriesCountdownAndRealAttemptsWithLateLocaleRefreshPolicy` |
| `core.config.UxStandardConfigTest` | 4 | 默认 `void`/title/10；生成配置 round-trip；缺键/非法回退；reload |
| `core.I18nAndPasswordTest` | 4 | 10 语种 **167 keys** parity + 占位符；BCrypt-SHA256 KAT；密码策略；locale 规范化 |
| `core.isolation.IsolationPolicyTest` | 7 | 含 `modeParsing…DefaultsToVoid`、`voidMovementIsHardFrozen…`、`preVoidOutboundFilterGate…` |
| `core.isolation.IsolationSecurityPolicyTest` | 5 | 新增：allow/deny 互斥最小、**everyPolicyNameIsAReal1201GamePacket 反射 1.19.4 真实 classpath 核对 52+7+41+10 个类名**、info 10 类、pre-void 52 类保留登录/respawn/chat/title/actionbar/命令树等 |
| `core.protocol.ProtocolVectorsTest` | 3 | 协议向量/AAD/头校验未变 |
| `core.runtime.AuthFlowTest` | 1 | 协议状态机 REGISTER→LOGIN、错密→2→轮换→成功 |
| `core.runtime.CommandFlowTest` | **9** | 新增 `earlyPlaceholderFiltersJoinWindowThenPromotesOnPlayerJoin`、`clientHelloLocaleIsAuthoritativeForTheServerTickPoll`，另有既有 chat 三错踢（KICK 25+disconnect）、actionbar 每秒/真实 attempts/迟到 locale、nohello logout 三件套刷新、admin/alias 等 |
| `core.runtime.LoginGuardTest` | 2 | 防顶号前置拒绝 |
| `core.runtime.PremiumFlowTest` | 4 | SPI/TrueUUID mock/requireAll |
| `core.storage.StorageTest` | 4 | SQLite/H2/失败窗口/purge |
| `forge.ForgeBridgeProxyTest` | 1 | 非 NONE 代理不确认 IP |
| `forge.mixin.MixinWiringTest` | 4 | 3 个 server mixin、common/client 为空、refmap、HEAD cancel 注解、dedicated-only 注册 |
| `forge.NetworkWireTest` | 3 | 双向 raw discriminator || wire 回归 |
| **合计** | **63** | 15 类，0 failed / 0 errors（`build/test-results/test/TEST-*.xml`） |

### 11.3 实现范围

**A. 提醒 UX / i18n（`ReminderStyle`、`AuthManager`、`ForgeBridge`、10 语种 JSON、`ClientEvents`）**
- title 仍为常驻渐变彩色 `[ Register ]` / `[ Login ]`（`TitleFade(0, 1_000_000, 0)` + Title + Subtitle，之后每秒只重发 actionbar；
  title/subtitle 不重发、fade 不重置）；subtitle 仅命令（`/register <password> <confirm>` / `/login <password>`，10 语种均无秒数）。
- **actionbar**：`RuntimeBridge.reminderActionbar` → `ClientboundSetActionBarTextPacket`（1.19.4 真实 API）；
  `unilogin.reminder.actionbar` 10 语种（en `&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}`；zh_cn
  `&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}`；共 167 键）。`startPersistentTitle` 首帧整组（title+subtitle+actionbar），
  之后 `now>=nextTitleRefreshAt || seconds/attempts 变化` 即只重发 actionbar（错密后下一 tick 立刻 3→2→1，不重发 title）；
  Register/Login 均显示真实 `remainingAttempts`。`clearTitle` 同时发 `ClientboundClearTitlesPacket(true)` + 空 actionbar；
  auth/GUI/切 chat/interval=0/`/logout`(GUI)/踢出/断开路径均清空；踢出先 `clearTitle` 再 KICK/Disconnect（`timeoutKick`/`applyOutcome`/
  `relockAfterLogout`），`relockAfterLogout` 在 `startEpisode` 前调用，保证 title 重新显示前无残留。
- 迟到 `ClientSettings`：`ServerGamePacketListenerImplMixin.handleClientInformation` TAIL → `ForgeIsolationGuard.onClientSettings`
  → `AuthManager.onLocaleUpdate`；locale 实际变化且 `UNAUTHENTICATED && titleActive && CHAT` 类会话（非 GUI/已认证/不兼容）→
  `startPersistentTitle` 用新 locale 重发 title+subtitle+actionbar 三件套，不重置 authDeadline/attempts/guide/Challenge；
  display=chat/interval=0/GUI/已认证无 title/actionbar 误发。no-hello 客户端同路径（`s.hello` 非前置条件）。
- `display=chat`：每 10s 单行短 chat（含剩余秒），无 title/subtitle/actionbar；`interval=0`：仅初始 guide。
- 1.19.4 修复见 §11.4(2)(4)。

**B. 默认 void + 完全冻结（`Config`/`ConfigLoader`/`IsolationPolicy`/`AuthManager`/`ForgeEvents`/`ClientEvents`/`ForgeIsolationGuard`）**
- `Config.defaults().protocol = (…, 10, "title", "void")`；`ConfigLoader` 缺失/非法/非字符串 → `void` + WARN；仅显式 `lockdown` 保留旧模式；
  `IsolationPolicy.voidUsable` 在 `safeSpawn`/`inventoryBackup` 启用时回退 `lockdown`（+WARN 由 loader/设置处）；`unilogin:void` 仅 data JSON，
  `ForgeBridge.voidDimensionLoaded()` 只读 `server.getLevel(RegistryKey)` 查询，无 Java 维度注册/传送门/命令入口。
- `enterVoidIsolation`：保存返回锚点（维度/坐标/朝向/gamemode）→ `setGameMode(3)` → `unilogin:void` 网格点（UUID 512 格、y=100、
  仅 2 个维度 JSON 定义）→ 置 `s.inVoid=true` **先于**传送以关闭 pre-void 过滤。auth 成功 `leaveVoidOnAuth` 回原世界原位/原 gamemode
  并清 title/actionbar；`/logout` 重进 void 同锚点并重显 `[ Login ]`+新倒计时/Attempts 3；stale-void 进服 `rescueStaleVoid` 回 overworld。
- **服务端硬冻结**：`handleMovePlayer` HEAD → `ForgeIsolationGuard.handleLockedMove`：任何带位置的锁定移动包直接取消（`ci.cancel()`）并
  在位移超阈值时立即 `snap`（`setYRot/setXRot` 保留当前 look → `setDeltaMovement(ZERO)`、fall=0、onGround、`connection.teleport(anchor, yaw, pitch)`；
  void 阈值 `1e-4`，lockdown 0.001），无 250ms 节流；`hasPosition()==false` 的 look-only 包放行，`onLookPacket` 同步锚点朝向；tick 每 tick
  `ForgeEvents.enforceLock` 以 `1e-4` 查位移/错误维度并 `teleportTo(anchor, 当前 look)`，清速度/fall/fire/air/food/floating/container。
- **客户端本地移动锁**：`ClientEvents.onMovementInput(MovementInputUpdateEvent)` 对本地锁定玩家清零 `Input` 全字段（left/right/forward/up/down/jumping/shift）；
  1.19.4 Forge `LocalPlayer.aiStep` 字节码核对：`Input.tick(ZF)V` 在偏移 126，`ForgeHooksClient.onMovementInputUpdate(Player,Input)` 紧随其后（偏移 134），
  先于 `Tutorial.onInput` 与移动应用——因此在事件里清零位于键盘刷新**之后**，不会被 `KeyboardInput.tick` 重填；`onClientTick` 另清速度/fall/sprinting、
  不触碰鼠标视角与 Screen/chat/命令输入；`onInteractionKey`/`onLocalInteract`/`onLocalAttack` 保留。**真实客户端按键 `maxDev=0.00` 未实测（见 §11.6）。**
- raw 实测（无 Mod 原版协议客户端）：raw73 16/16（look-only 无 position 包；首包移动被立即回锚且 yaw/pitch 保留；6 连发/大跳全部回锚；无 idle 纠正风暴；
  actionbar 持续秒减；`/register` 回 overworld 原位 gm0 可移动且持久；`/logout` 回 void 同点冻结；`/login` 回移动后的 overworld 位置）；
  raw76 17/17（新玩家/已注册重连 join 全程 0 overworld chunk/0 spawn/0 position，void chunk 109；spectate 单发+连发 0 泄漏）。

**C. 锁定玩家安全（`IsolationSecurityPolicy` + `ServerGamePacketListenerImplMixin` + `ForgeLockedPacketFilter` + `PlayerListMixin` + `ForgeIsolationGuard`）**
- 策略表（`IsolationSecurityPolicy`）：`LOCKED_C2S_ALLOW` **7**（TeleportAck/KeepAlive/ClientInformation/CustomPayload/ChatCommand/Chat/CommandSuggestion）、
  `LOCKED_C2S_DENY` **41**（`ServerboundTeleportToEntityPacket` P0 spectate、MovePlayer 专用回锚、PlayerAction/UseItem/UseItemOn/Interact/
  SetCreativeModeSlot/ContainerClick/ButtonClick/Close/PlaceRecipe/SeenRecipe/ChangeSettings/RenameItem/SelectTrade/EditBook/SignUpdate/
  Jigsaw/SetJigsawBlock/SetStructureBlock/SetCommandBlock/SetCommandMinecart/SetBeacon/ChangeDifficulty/LockDifficulty/PlayerAbilities/
  PlayerCommand/ClientCommand/PlayerInput/PickItem/SetCarriedItem/PaddleBoat/MoveVehicle/ResourcePack/Pong/ChatAck/ChatSessionUpdate/
  BlockEntityTagQuery/EntityTagQuery 等）；`PRE_VOID_S2C_DROP` **52** 世界/实体/位置/方块/光/粒子/声音/地图/边界包；`LOCKED_INFO_S2C_DROP` **10**
  （BossEvent、PlayerChat、CustomChatCompletions、PlayerCombatKill、TabList、DisguisedChat、SetDisplayObjective、SetObjective、SetScore、SetPlayerTeam）。
- `PlayerListMixin` 在 `placeNewPlayer` HEAD 调 `ForgeEvents.prepareEarlyJoin` → 仅安装 filter-only 占位会话（`AuthManager.onPlayerEarlyJoin`）；所有 S2C 出站经
  `ServerGamePacketListenerImplMixin.send(Packet)` 及 `send(Packet,PacketSendListener)` HEAD 过滤：`shouldFilterPreVoidOutbound`（locked 且未 inVoid 且
  void 可用/已加载）时丢弃 `ForgeLockedPacketFilter.shouldDrop` 的 52 类（`ClientboundLoginPacket/Respawn/CustomPayload/KeepAlive/SystemChat/title/subtitle/
  actionbar/clear/container/commands/health/experience/...` 不在列，放行）；进入 void（`inVoid=true` 先于传送）后过滤关闭，void chunk/position/entity 正常。
- **信息隐藏/恢复（task-82/93）**：`shouldFilterLockedInfo`（void 模式、locked、非 closed/exempt/failed/returning）时：
  - `ClientboundPlayerInfoUpdatePacket` 按 entry 重写为**仅自己**（无 self 则丢；原包缓冲）；`ClientboundPlayerInfoRemovePacket` 只保留 self；
  - `ClientboundSystemChatPacket` 中 `multiplayer.player.joined/left/joins.renamed`（`TranslatableContents` key）丢弃；
  - 10 类 info 包丢弃并捕获（有界 512/玩家）；
  - `listSyncBypass` 时放行且不捕获（服务器主动 resync/clear）。
  - 认证成功（`applyOutcome`、premium 自动建号、`/register`、`/login`、GUI 协议成功）→ `bridge.onAuthInfoResync`：重放捕获包 → `createPlayerInitializing(online)` 完整 PlayerList →
    全量 Team `createAddOrModifyPacket(team,true)`、每 objective `getStartTrackingPackets`、slot 0..18 `SetDisplayObjective(slot, sb.getDisplayObjective(slot))`、
    当前 viewer 的 `CustomBossEvent` `createAddPacket(bar)`；服务端状态只读不改。
  - `/logout` 重锁 → `relockAfterLogout` 在进入 void **之前**调用 `bridge.onRelockInfoHide`（`shouldFilterLockedInfo` 门控，显式 lockdown no-op）：清缓冲、
    `PlayerInfoRemove(others)`、`clearMetadataForLocked`——Team remove、每个 score `ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE, owner, objective, 0)`、
    objective remove、19 个 display 槽 `new ClientboundSetDisplayObjectivePacket(slot, null)`、viewer 的 `ClientboundBossEventPacket.createRemovePacket(bar.getId())`；
    全程 `listSyncBypass`（外层与 `clearMetadataForLocked` 内层均保存/恢复原值），服务端 viewers/进度/颜色/名称与 scoreboard 状态不改；随后 `enterVoidIsolation`。
  - `onInfoDisconnect` 在 `onPlayerQuit` 清缓冲。
- **防顶号/别名**：既有 `ServerLoginPacketListenerImplMixin` 登录阶段 HEAD `rejectDuplicateLogin`（同 UUID/同名/大小写变体；`preJoinReject` 也把 early 占位视为在线，
  新连接被拒、旧会话保留）；`ForgeEvents.onRegisterCommands` 注册命令与配置别名（Forge 的 `RegisterCommandsEvent` 晚于 server 构建；raw81 证明 `/l /reg /cp /ul` 在
  locked 与 authenticated 均可用且受 gate/权限约束）。raw76 dup 场景、raw81 16/16 实证。
- 踢出 drain：`timeoutKick` 与错误 terminal 路径先 `clearTitle`+空 actionbar 再 `send KICK` + `bridge.disconnect`；`closeSession`/`relockAfterLogout` 亦先清。
  本轮 raw69（第 3 次错密踢）与 raw69-zh 的 `ClearTitles`+空 actionbar 顺序断言通过。
- 被拒交互的 ghost 纵深：`ForgeIsolationGuard.onBlockedPlayerAction/onBlockedUseItemOn/onBlockedInventory/onBlockedInteract` → `ForgeEvents.resyncBlock`（目标+6 邻块
  `ClientboundBlockUpdatePacket`）与 `resyncInventory`；raw `ghost` 5/5（见 §11.5）。

**D. 1.19.4 专属适配/修复（本轮实际发现并修复，均有 raw/单测回归）**

1. **early join 时序**：1.19.4 `PlayerList.placeNewPlayer` 先 `load(player)` 读取 playerdata（此等待期间 `ManagedBlock` 会执行已排队的 server task），之后才
   `new ServerGamePacketListenerImpl`/赋 `player.connection` 并 `players.add`。1.20.1-Forge 式 “HEAD 直接建完整 session 并 DB 查询→void 传送” 在本版本于
   `bridge.player()`（`PlayerList.getPlayer`）尚为 null 时运行 → 首次 raw69 日志 `UniLogin void isolation unavailable for …; falling back to lockdown`（玩家滞留 overworld，
   仅靠 lockdown 冻结，raw69 仍表面通过）。**修复**：`prepareEarlyJoin` 只 `onPlayerEarlyJoin` 创建 `earlyPlaceholder` 会话（`tickSession`/`handleClientFrame`/
   `handleSelfCommand` 对占位直接忽略），使 pre-void + locked-info 过滤覆盖整个 join 窗口；`PlayerLoggedInEvent`（此时 `players.add`/`playersByUUID` 已发生、连接已建）
   调 `joinSession` → `onPlayerJoin` 移除占位并创建真实 session（`hasPendingEarlyJoin`）→ DB 查询/void 传送/Challenge/guide 在玩家可用后执行。豁免（online-mode 休眠/LAN）不建占位。
   raw 证据：raw76 0 overworld chunk/spawn/position + 109 void chunks；raw73 真实 `unilogin:void` SPECTATOR 网格点；启动/运行日志无 fallback WARN。
2. **hello locale 被 tick 轮询覆盖**：`ForgeEvents.onServerTick` 原每 tick `rm.onLocaleUpdate(uuid, player.getLanguage())`；minecraft-protocol 客户端登录后自动发的
   vanilla `ClientSettings`（默认 en_US）在 ClientHello(zh_cn) 之后把 locale 改回 en_US，导致 raw69-zh 场景 C 首次 title 出现中文后 ~12ms 整组被刷成英文（27 checks 首跑 23/27）。
   **修复**：`AuthManager.usesClientHelloLocale(uuid)`（`hello && clientCompatible && !incompatible`）为真时 tick 轮询不再调用 `onLocaleUpdate`；hello 客户端 locale 以
   ClientHello 为权威，迟到显式 `ClientSettings` 仍由 `handleClientInformation` TAIL 的 `onClientSettings` 即时刷新。raw69-zh 复跑 **27/27**（C 首帧即 `[ 登录 ]`/`/login <密码>`/
   `剩余时间：60 秒 · 剩余次数：3`，无英文闪变）。
3. **`/logout` 元数据清除被冷 void chunk 加载延迟**：`relockAfterLogout` 原顺序 `enterVoidIsolation`（首次/卸载后同步加载 void 点 chunk 实测 ~1.8s）→ `onRelockInfoHide`；
   raw91 在最终候选 jar `420651f6` 上首跑 **5/7**（`logout_actively_clears_…` 无 remove 包、`locked_after_logout_new_metadata_stays_filtered` 出现延迟事件；二次 `/logout`/`/login`
   反而通过——冷 chunk 已热）。**修复**：将 `bridge.onRelockInfoHide(s.key)` 移到 `enterVoidIsolation` 之前（logout 行之后、传送之前）；此时状态已 UNAUTHENTICATED、
   `shouldFilterLockedInfo` 仍为真，`listSyncBypass` 让 PlayerInfoRemove/Team/Score/Objective/Display/BossBar 清除包通过 pre-void + info 过滤，服务端状态不改；
   随后传送进入 void。最终 jar raw91 **7/7**（清除与 logout 同一毫秒到达）。
4. **chat 模式重锁后提醒间隔被冷传送拖后**：`nextReminderAt = now()+10s` 取在传送之后；首次 void chunk 加载 ~1.8s 使 raw38 chat 的 10s 窗口错过首条 reminder（13/14 首跑）。
   **修复**：`relockAfterLogout` 开头捕获 `relockAt`，`lastGuidanceAt/lastReminderAt/nextReminderAt` 以 logout 事件时刻为基准（title 模式 `startPersistentTitle` 仍用当前时间）。
   `raw38-retro.js`（在原 13 checks 上增加 `chat_no_title_subtitle_actionbar`，并要求 repeat/logout 时 actionbar 计数为 0）最终 **14/14**。
5. **占位/晋升与单测**：`CommandFlowTest.earlyPlaceholderFiltersJoinWindowThenPromotesOnPlayerJoin`（占位过滤生效、忽略 ClientHello、晋升不误踢已加入玩家、void 内 pre-void 过滤关闭、
   info 过滤保持）；`clientHelloLocaleIsAuthoritativeForTheServerTickPoll`。
6. 既有聊天三错踢修复（§3，`ec3442f`）保留并在最终 jar raw fail3 8/8（default void 与 lockdown 各一次）。
7. 其他既有 1.19.4 适配继续有效：`getLevel()`、`PoseStack`/`GuiComponent` 客户端渲染、`ServerChatEvent` 仅取消不改写、`pack_format:13`、ForgeGradle 6.0.54 pin。

### 11.4 最终 jar（`9ce86ab3…`）真实 Forge 1.19.4 服 raw E2E —— 18 run / 291 checks 全 PASS

环境：真实 Forge 1.19.4-45.2.16 dedicated server（installer 安装于 `impl-1194-forge\server`，JDK 17.0.20.1，端口 **25684**，RCON **25685**
`ul1194retro-local-only`，`online-mode=false`、`enforce-secure-profile=false`、平坦 bedrock 世界）；raw `minecraft-protocol` 1.68.0（1.19.4 / protocol 762，
离线模式，无 UniLogin 客户端 Mod）。每个 run 清空 world/config/db/logs 后仅装入最终 jar（`runner.log` 首部 SHA 均为 `9ce86ab3…`，大小 21,643,812），
结束后 stdin `stop`，每次 exit 0。**18 个最终 run 的 `server-latest.log` 扫描 `[*/ERROR]`/`Exception in server tick loop`/`Uncaught exception`/
`Chat message validation failure` 全部 0 行。** 证据根目录 `D:\Project\UniLogin-scratch\impl-1194-forge\runs\`。

| # | run 目录 | 场景（fixture） | 结果 | 结果文件（`<run>\results\`） |
| --- | --- | --- | --- | --- |
| 1 | `retro-raw69` | 无 hello：title/subtitle 无秒/actionbar 每秒/真实 attempts 3→2→1/踢出先 clear/`/logout` 重显/重连（默认生成配置） | **28/28** | `raw69-result-2026-12-24T23-02-49-983Z.json` |
| 2 | `retro-raw69-zh` | 迟到 `ClientSettings` en↔zh 三件套；nohello + hello(zh_cn, CHAT) 首帧中文；错密后中文 attempts（默认） | **27/27** | `raw69-zh-result-2026-12-24T23-04-34-970Z.json` |
| 3 | `retro-raw73` | 默认 void：SPECTATOR/网格点/title+subtitle+actionbar/ look-only 无 snap / 移动立即回锚保留 look / 6 连发/大跳/无 idle 风暴/register 回原位可动/logout 再冻/login 回锚（默认） | **16/16** | `raw73-result-2026-12-24T23-06-05-850Z.json` |
| 4 | `retro-raw76` | join 0 泄漏（overworld chunks/spawn/positions 全 0，void chunks 109）；P0 spectate 单发+30 连发 0 泄漏；注册/登出/再登录/已注册重连 0 泄漏（默认） | **17/17** | `raw76-result-2026-12-24T23-08-02-226Z.json` |
| 5 | `retro-raw81` | 防顶号（同名/大小写/占位期间 dup，旧会话保留）+ 别名 `/l /reg /cp /ul` 在 locked/auth 行为（默认） | **16/16** | `raw81-result-2026-12-24T23-09-45-930Z.json` |
| 6 | `retro-raw82` | 锁定/void 期间 `player_info` 仅自己、join/leave/他人信息隐藏；auth 后完整恢复；再 logout 再隐藏（默认） | **8/8** | `raw82-result-2026-12-24T23-11-36-914Z.json` |
| 7 | `retro-raw91` | **有状态 meta**（RCON 建 team/objective/sidebar/score/bossbar）：初始 locked 0 meta → auth 恢复 → /logout 主动清除（team/obj/display/score/bar remove，含 clear 内容）→ 锁定期间新 meta 不泄漏（计数不变）→ /login 恢复（score=9）→ 二次 logout/login 重复（默认） | **7/7** | `raw91-result.json` |
| 8 | `retro-chat` | `display=chat, interval=10`：单行短 chat 每 ~10s（48s/38s）、无 title/subtitle/actionbar、注册绿字停提醒、/logout 单条后 ~10s 重显 `(52s)`、无 title/actionbar（`retro-chat.json`） | **14/14** | `raw38-chat-result-2026-12-24T23-13-25-532Z.json` |
| 9 | `retro-zero` | `interval=0, display=title, void`：仅初始 1 条 guide，无 title/subtitle/actionbar/fades/周期 chat；迟到 zh 无提醒；register/logout 无提醒（`retro-zero.json`） | **7/7** | `raw0-retro-result-2026-12-24T23-15-26-346Z.json` |
| 10 | `retro-full` | raw 协议 full 23 步（Challenge→Hello→ModeState→OpenGui→ModeSwitch→LOGIN unknown→ROT→REGISTER→新连接 LOGIN→错密→ROT→正确）（默认 void） | **23/23** | `1.19.4-forge-2026-12-24T23-16-32-786Z.json` |
| 11 | `retro-command-main` | 无客户端聊天命令 26 checks：register/已登录拒绝/changepassword/logout/新密码 login/unregister 禁用/unilogin help/非 OP 拒绝/占位符（默认 void） | **26/26** | `command-1.19.4-forge-main-2026-12-24T23-17-42-617Z.json` |
| 12 | `retro-fail3` | 聊天 `/login` 3 次错密：3→2→1、Challenge 轮换、第 3 次 KICK(25) wire `05554c474e00010500190000000000000000`+disconnect（默认 void） | **8/8** | `command-1.19.4-forge-fail3-2026-12-24T23-18-52-740Z.json` |
| 13 | `retro-timeout` | authTimeoutSeconds=10：KICK(26) wire `…001a…`、断开原因含 timeout、elapsed ~10.4s（`retro-timeout.json` void） | **4/4** | `command-1.19.4-forge-timeout-2026-12-24T23-19-53-781Z.json` |
| 14 | `lockdown-full` | 显式 `lockdown` 回归：raw full 23 步（`retro-lockdown.json`） | **23/23** | `1.19.4-forge-lockdown-2026-12-24T23-21-16-588Z.json` |
| 15 | `lockdown-command-main` | 显式 lockdown 回归：聊天命令 26 checks | **26/26** | `command-1.19.4-forge-lockdown-main-2026-12-24T23-22-24-989Z.json` |
| 16 | `lockdown-fail3` | 显式 lockdown 回归：三错踢 8 checks | **8/8** | `command-1.19.4-forge-lockdown-fail3-2026-12-24T23-23-26-243Z.json` |
| 17 | `retro-ghost` | 显式 lockdown：接线交互保护 raw：未认证 `block_dig` 被取消并收到目标方块 `block_change` resync（`[8,-64,10]`）、RCON `execute if block … stone` 仍为 stone；`/register`+creative 后可正常挖掉、收到 `block_change`→air、RCON air（`retro-lockdown.json`） | **5/5** | `ghost-2026-12-24T23-24-24-427Z.json` |
| 18 | `lockdown-raw69` | 显式 lockdown：title/subtitle/actionbar 每秒/Attempts 3→2→1/错密踢出 clear/`/logout` 重显/重连（`retro-lockdown.json`） | **28/28** | `raw69-result-2026-12-24T23-25-33-668Z.json` |

合计：默认 void 13 run **201/201** + 显式 lockdown 5 run **90/90** = **291/291 checks PASS**。

关键原始观测（来自各 run 日志/结果）：
- raw69（默认 void，nohello）：初始 `[UniLogin] Not registered. Use /register <password> <confirm>` 1 条；`set_title_text` = `[ Register ]`（多色渐变段）、
  `set_title_subtitle` = `/register <password> <confirm>`（**无 `\d+s`**）、`actionbar` = `Time left: 58s · Attempts left: 3`（灰标签/金粗数字/深灰点）→ `57s` 递减；
  3 次错密 actionbar attempts 3→2→1；第 3 次 KICK(25) 前 `clear_titles reset=true` + 空 actionbar；登录后 1 行绿字；`/logout` 单条后重显 `[ Login ]` + `/login <password>` +
  actionbar 3；重连 `[ Login ]`/`/login <password>`/`Time left: 58s · Attempts left: 3`；`/login` 清空。
- raw69-zh：场景 C（ClientHello zh_cn, CHAT）首帧 `[ 登录 ]`、`/login <密码>`、`剩余时间：60 秒 · 剩余次数：3`，连续 6 次采样 60→55 秒不增、颜色/金色加粗/标签灰/点为深灰全部符合；
  迟到 `ClientSettings` en↔zh 触发完整三件套（title/subtitle/actionbar 同时换语言），attempts 保持真实值（2→1）、倒计时不回满、guide 不重复；登录后清空。
- raw73：`respawn` 首次即 `unilogin:void gm=3`，锚点例 `(-347135.50,100.00,268800.50)` 落在 UUID 网格（x/z 小数 .5、y=100）；look-only yaw=37/pitch=11 无新 position 包；
  `position_look` 位移 `(+12,+5,-8)` 立即收到回锚 position 且 yaw=37/pitch=11 保留；6 连发全部回锚；`/register` → `minecraft:overworld gm=0` 回 pre-void 原位；认证后两次移动被接受（0 correction）；
  `/logout` 回 void 同点冻结；`/login` 回移动后的 (19.5,-63,8.5)。
- raw76：新玩家/已注册重连 `overworldChunksBeforeVoid=0, overworldSpawnsBeforeVoid=0, overworldPositionsBeforeVoid=0, overworldRespawnsBeforeVoid=0, voidChunksAfterVoid=109`；
  spectate 单发与 30 连发后 `chunks+0, spawns+0, positions+0`；登录/注册/登出/再登录正常回锚。
- raw91（stateful）：初始 `teams/objs/displays/scores/bars` 全空；/register 后收到 team add（mode 0/2/2/3/0）、obj add、display pos=1 `t91obj`、score `T91B…:7`、bossbar add；
  /logout 同刻收到 team remove（mode=1）、objective remove（action=1）、display clear（pos=1,name=""）、score remove（action=1）、bossbar remove（同 UUID）；
  RCON 在锁定期间改 score=9/blue 颜色后计数 [6,6]/[3,3]/[40,40]/[3,3]/[3,3] 零增量；/login 恢复含 score=9；二次 /logout 再清、/login 再恢复。
- raw81：占位/在线期间同名、大小写变体、同 UUID 新连接被拒且旧玩家保持在线；`/l`、`/cp`、`/ul` 在认证后正常、锁定下受 gate；16/16。
- raw82：锁定 void 中 A 的 `player_info` 仅含自己（`?:…` 仅更新自身 game mode 条目）、无他人 join/leave 系统消息、无他人 `player_info`；/register 后完整 PlayerList；
  再 /logout 先 `PlayerRemove(others)`，锁定期间 D 新加入/更新对 A 零泄漏；/login 后再次完整恢复（含 A/B）。
- ghost：见上表 #17。
- 最终 jar 启动日志（如 `retro-full\server-latest.log`）：Mixin Connector 加载、`Forge mod loading, version 45.2.16, for MC 1.19.4`、
  `UniLogin 1.0.0 started: storage=SQLITE status=OK`、`Done (…)`、RCON `Thread RCON Listener`、停服 `Saving chunks for level 'ServerLevel[world]'/unilogin:void`、`UniLogin stopped`，
  `server-stderr.log` 空。

**Retrofit 过程中出现过的失败与处理（如实记录）**：
1. 候选 jar `f93a3515`（未含 relock 修复）：raw69-zh 首跑 23/27（场景 C 英文闪变）→ §11.3 D2 修复 → 27/27。
2. 候选 jar `f93a3515`：raw38 chat 首跑 13/14（`logout_chat_reminder_login` 窗口错过）→ §11.3 D4 修复 → 14/14（并新增 actionbar 缺席断言）。
3. 候选 jar `420651f6`（已含 raw69-zh/chat 修复）：raw91 首跑 5/7（`logout_actively_clears_…`、`locked_after_logout_new_metadata_stays_filtered`）→ §11.3 D3 修复 → 最终 jar 7/7。
4. 最终候选 `420651f6` 上 raw73 有一轮 client 进程无堆栈 `exit=-1`（日志停在收到回锚 `S2C POSITION` 之后；同 jar 重跑 16/16，且最终 `9ce86ab3` 两轮均 16/16）。
   同时修复 scratch 跑测器 `run-raw.ps1`：每轮先清空 run 输出目录（此前可能复制到上一轮旧 `client-result.json`）、JSON 按 UTF-8 读取；该瞬时退出未再复现，
   不能排除 Node/本机偶发，不影响最终结果，但如实标注。
5. 早期 raw69（`f93a3515` 前）出现 `void isolation unavailable … falling back to lockdown` → §11.3 D1 的占位晋升修复；之后 raw73/raw76 证明默认 void 真正生效。
6. 说明：`retro-ghost` 与 raw91 的 RCON helper（`Rcon.java/class`、`audit-lib.js`）来自同机 1.19.4 scratch 设施；`ghost-retro-forge.js` 仅改 base/RCON 端口/path；未改产品源码以外的共享文件。

### 11.5 对齐 / 契约偏差与残余风险

- 对齐 main `RETROFIT_CHECKLIST.md`：actionbar+i18n（167 键、10 语种、subtitle 无秒、迟到三件套、nohello 同套）；默认 void + SPECTATOR + 网格 + 硬冻结（无 250ms 节流、
  每 tick、look-only、即时回锚、客户端 Input 更新后清零）；纯 datapack void（无 Java 注册）；C2S allowlist/deny + spectate P0 + pre-void 0 泄漏 + dup/alias；
  锁定信息隐藏/恢复、/logout 主动清除并可再次恢复（有状态 raw91）；踢出先 ClearTitle+空 actionbar；显式 lockdown 回归；ghost resync。
- Protocol 1 线缆帧字节（Challenge 370、AuthResult 33、KICK 18、AuthSubmit 密文结构等）、AAD、向量、Schema 1 DDL、API 1.0.0 公共签名/语义、Mod ID/版本/jar 命名均未改；
  full 23/23、command 26/26、fail3 8/8、timeout 4/4、ProtocolVectors 3/3 全部在最终 jar 通过。
- 契约偏差仅来自 main 已批准的 UX_STANDARD / RETROFIT_CHECKLIST 增补：`isolationMode` 默认改 `void`；新增 actionbar 文案键（167 键）；subtitle 文案去秒；GUI/提醒/GUI 清除语义；
  C2S/S2C 过滤与信息隐藏/清除；默认 void 数据维度仍是纯 datapack JSON。未改冻结契约原文；`docs/UX_STANDARD.md` 已同步 main 最新（`274a229f…`）。
- 残余/设计边界（非阻塞）：① `GameJoin`（ClientboundLoginPacket）仍带维度名 `minecraft:overworld`（无坐标/世界数据；客户端随后被送往 void）——按清单 §5 残余接受；
  ② 显式 `lockdown` 不隐藏 Tab/信息（旧模式可见地图，与 1.20.1/Fabric 对齐；最终 jar 的 lockdown 只验了 full/command/fail3/raw69/ghost，未验 info 隐藏 no-op 与 `specific` gate）；
  ③ 仅过滤原版 vanilla C2S handler/已列 52 类 S2C；其他模组自定义通道/自定义 `ServerBossBar`（非 `CustomBossEvents`）不在保证范围；
  ④ locked-info 只在 void 模式启用；若 `void` 不可用（safeSpawn/inventoryBackup 同开→lockdown，或传送失败），不隐藏（回退 lockdown+WARN，仅单测）；
  ⑤ `enterVoidIsolation` 在 `inVoid=true` 后若传送失败会置 `voidIsolationFailed` 并回退 lockdown；极端并发下信息清除可能已先发出（§11.3 D3 顺序）；未在真实客户端验证。

### 11.6 未验证 / 限制（task-106 如实声明）

1. **真实 Minecraft 1.19.4 Forge 客户端未启动**：GUI（Register/Login 标题、眼睛按钮、Time/Attempts 行、854×480 布局、点击/输入）、title/actionbar 的真实屏幕渲染与每秒刷新观感、
   认证/踢出时 ClearTitles/空 actionbar 的视觉、`/logout` 后客户端 Team/Scoreboard(sidebar)/BossBar 的实际消失与重绘、`player_info` Tab 显示、void 空无画面（客户端 nonAir/entityCount/无地形）、
   客户端本地移动锁（按住 W/A/S/D/SPACE/SHIFT/疾跑/飞行 `maxDev=0.00`，阈值 0.05）均 **UNVERIFIED**；无截图。raw 只证明服务端发出的包及其顺序/内容与 vanilla 协议路径。
2. **安全过滤的逐包覆盖**：`LOCKED_C2S_DENY` 41 项经真实 1.19.4 `ServerGamePacketListenerImpl` 的 SRG 方法名核对 + 策略表单测 + 注解存在性测试（`server` 3 mixin），raw 实际发送验证了
   spectate 单发/30 连发、`block_dig`（ghost）、`chat_command`/`chat_message`/移动/视角/ClientSettings/自定义载荷等主路径；其余 40 项未逐包实发（如附魔/铁砧/交易/结构/拼图/附魔台/创造槽等）；
   与其它 Mod 的交互/自定义载荷未审计。
3. **正版签名聊天 / 命令签名**：仍为离线 raw（`enforce-secure-profile=false`、无 profile key、无参数签名），真实签名消息/带参命令未测（沿用 §6.3 限制）。
4. **premium 自动建号 + 默认 void**：unit 覆盖（FakeBridge），未实机；在默认 void 下，自动建号在 PlayerLoggedIn 之后的异步 DB 流程中完成，join 期间被 pre-void 过滤丢弃的 overworld chunk 不会像
   `/register` 那样经 void→overworld 传送补发——**存在 chunk 未重发的风险**（TrueUUID/online-mode 本机不可实测；1.20.1-Forge 同类路径也未实测）。显式 lockdown 下无此问题。
5. **stale-void 崩服救援**：`rescueStaleVoid`/`enterVoidIsolation` 回锚代码与单测在；本轮未做 `kill -9` 后真实 playerdata 留在 void 的 rescue 实测（`void` 进入/回传/`/login gui` 逻辑仅间接；
   raw 测试中登出重连的 playerdata 未落 void）。`/login gui` 在 void 的 raw 路径：full 走 ClientHello GUI → 打开 GUI 时已在 void（auth 后回 overworld 由 raw73/login 路径覆盖），
   但“未认证在 void 中 `/login gui` 清 title 打开 GUI、成功后回原位”未单独 raw 探针。
6. **多玩家 void 隔离/可见性**：raw73/76/82 单人视角验证 UUID 网格点（512 格间隔）与信息隐藏；未用多客户端实测彼此不可见/是否渲染他人。
7. **数据库/后端/其他**：MySQL/MariaDB/PostgreSQL、TrueUUID 真实集成、代理（Bungee/Velocity）转发、online-mode 正版、LAN/单人、`pending_restore`/`inventoryBackup`/`safeSpawn` 运行时、
   reload 后 raw、真实 OP/控制台管理命令逐条、IP 封禁/会话计时、真实客户端聊天/命令 UI 等均沿用 §8 未验清单。
8. raw 脚本自身：`raw38-retro.js` 基于旧 1.19.4 raw38 增加 actionbar 缺席断言；`ghost-retro-forge.js` 为 Forge 端口/path 适配；均只在 scratch；`raw69`/`raw69-zh`/`raw73`/`raw76`/`raw81`/`raw82`/`raw91`/`raw0-retro` 取自 1.19.4-Fabric `retro-client`（同协议、未改动断言）。
   `run-raw.ps1` 一次性 `exit=-1` 事件见 §11.4 失败记录 #4。
9. 未打 tag（由 lead/verifier 复核后打 `v1.0.0+1.19.4-Forge`）；未更新 main 的 `BATCH_STATUS.md`（lead 负责）。

### 11.7 复现命令（最终 jar）

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.19.4-Forge
.\gradlew.bat --console=plain --no-daemon --offline clean build   # -> 唯一 jar 9ce86ab3…，63 tests

$d='D:\Project\UniLogin-scratch\impl-1194-forge'
$env:AUDIT_PORT='25684'; $env:AUDIT_RCON_PORT='25685'; $env:AUDIT_RCON_PASS='ul1194retro-local-only'
$env:TASK91_PORT='25684'; $env:TASK91_RCON_PORT='25685'; $env:TASK91_RCON_PASS='ul1194retro-local-only'
# 默认 void（不传 -Config，服务器自动生成默认配置）
& "$d\run-raw.ps1" -Script "$d\retro-client\raw69.js"      -Label retro-raw69
& "$d\run-raw.ps1" -Script "$d\retro-client\raw69-zh.js"   -Label retro-raw69-zh
& "$d\run-raw.ps1" -Script "$d\retro-client\raw73.js"      -Label retro-raw73
& "$d\run-raw.ps1" -Script "$d\retro-client\raw76.js"      -Label retro-raw76
& "$d\run-raw.ps1" -Script "$d\retro-client\raw81.js"      -Label retro-raw81
& "$d\run-raw.ps1" -Script "$d\retro-client\raw82.js"      -Label retro-raw82
$env:TASK91_OUT="$d\runs\retro-raw91\results"; & "$d\run-raw.ps1" -Script "$d\retro-client\raw91.js" -Label retro-raw91
& "$d\run-raw.ps1" -Script "$d\client\unilogin-e2e.js" -Label retro-full -ScriptArgs @('--scenario','full','--label','1.19.4-forge')
& "$d\run-raw.ps1" -Script "$d\client\command-e2e.js" -Label retro-command-main -ScriptArgs @('--scenario','main','--label','1.19.4-forge')
& "$d\run-raw.ps1" -Script "$d\client\command-e2e.js" -Label retro-fail3 -ScriptArgs @('--scenario','fail3','--label','1.19.4-forge')
& "$d\run-raw.ps1" -Script "$d\client\command-e2e.js" -Label retro-timeout -Config "$d\fixtures\retro-timeout.json" -ScriptArgs @('--scenario','timeout','--label','1.19.4-forge')
& "$d\run-raw.ps1" -Script "$d\client\raw38-retro.js" -Label retro-chat -Config "$d\fixtures\retro-chat.json" -ScriptArgs @('--expect=chat')
& "$d\run-raw.ps1" -Script "$d\retro-client\raw0-retro.js" -Label retro-zero -Config "$d\fixtures\retro-zero.json"
# 显式 lockdown（fixtures\retro-lockdown.json = 默认配置 + protocol.isolationMode="lockdown"）
$lock="$d\fixtures\retro-lockdown.json"
& "$d\run-raw.ps1" -Script "$d\client\unilogin-e2e.js" -Label lockdown-full -Config $lock -ScriptArgs @('--scenario','full','--label','1.19.4-forge-lockdown')
& "$d\run-raw.ps1" -Script "$d\client\command-e2e.js" -Label lockdown-command-main -Config $lock -ScriptArgs @('--scenario','main','--label','1.19.4-forge-lockdown')
& "$d\run-raw.ps1" -Script "$d\client\command-e2e.js" -Label lockdown-fail3 -Config $lock -ScriptArgs @('--scenario','fail3','--label','1.19.4-forge-lockdown')
& "$d\run-raw.ps1" -Script "$d\retro-client\ghost-retro-forge.js" -Label retro-ghost -Config $lock
& "$d\run-raw.ps1" -Script "$d\retro-client\raw69.js" -Label lockdown-raw69 -Config $lock
```

夹具 `fixtures\retro-{chat,zero,lockdown,timeout}.json` 由默认生成配置派生（display=chat / interval=0 / isolationMode=lockdown / authTimeoutSeconds=10），其余默认 void。
`run-raw.ps1` 每轮清空 run 目录、卸载旧 mod、清理 `world/config/unilogin/logs/.mixin.out`、装当前 `build/libs/UniLogin-1.0.0-1.19.4-Forge.jar`、等待 `Done (`、运行 node、
stdin `stop`、复制 `server-latest.log`/`installed-config.json`/`unilogin-audit.log`/DB 到 `runs\<label>\`。服务端 scratch 目录 `impl-1194-forge\server\`（安装服；`eula=true`、`online-mode=false`、
`enforce-secure-profile=false`、flat bedrock、`level-type=minecraft\:flat` + 显式 `generator-settings`、RCON 25685）。测试后 25684/25685 无监听、无残留 java 进程。

### 11.8 收尾状态

- 最终 HEAD（本节随 docs 提交）见 `git log -1`；代码提交 `7fa45f5`，已 push `origin/1.19.4-Forge`；工作区 clean（build/.gradle/run/logs/db/config 全由 `.gitignore` 排除）。
- 仅修改 `D:\Project\UniLogin-worktrees\1.19.4-Forge`；main、其他 worktree、预览包、冻结契约未改；`docs/UX_STANDARD.md` 为 main 最新原样副本。
- 证据快照仅位于 `D:\Project\UniLogin-scratch\impl-1194-forge\`（`runs\<18 个 run>\`、`retro-client\`、`fixtures\`、`client\`、`retro-build-final2.log`）；未入库。
- 待 lead/verifier 独立复核；**建议优先真客户端验收**：GUI/actionbar/title、客户端本地移动锁、void 画面、`/logout` 后 Team/Scoreboard/BossBar 清除的实际屏幕效果；并评估 premium+默认 void chunk 重发边界。

---

## 12. task-126：@Cancelable 事件审计、客户端空点击崩溃 hotfix 与怪物目标清理（2026-12-26 06:25，当前最终状态）

> **本节是当前最终状态**，覆盖 §11 的 jar `9ce86ab3…`（63 tests）。§1–§11 保留为历史证据；与本节冲突处以本节为准。
> 同源缺陷由 1.16.5-Forge 审计首先发现（`21bc421`），1.20.1-Forge 在 task-122（`edb0f20` / `a1717e3`）修复；
> 本分支按 Forge **45.2.16** 真实类逐项实查并修复，只改 `D:\Project\UniLogin-worktrees\1.19.4-Forge`。

### 12.1 提交、构建、产物

- 代码提交：`0deae34`（`fix(security): guard non-cancelable Forge events (empty-click client crash) and clear mob targets (task-126)`；
  `ClientEvents.java` +56/-?、`ForgeEvents.java` +110、新增 `EventCancelabilityAuditTest.java` 270 行；3 文件 +421/-15）；本 docs 提交随后。
- clean build：`JAVA_HOME=jdk-17.0.20.1 ./gradlew --no-daemon --offline clean build` → **BUILD SUCCESSFUL in 1m 47s**
  （日志 `impl-1194-forge\hotfix-build-final.log`）；**69 tests / 16 类，0 failed / 0 errors**（原 63 + 新 `EventCancelabilityAuditTest` 6）。
- **最终产物**：`build/libs/UniLogin-1.0.0-1.19.4-Forge.jar`（唯一），**21,645,090 字节**，SHA-256
  **`5bcdaa17595b935b7a6a611f4870425921dfbc0c646b333406253b222dfaeb8e`**，Java 17 / major 61；`build/libs` 仍单产物，
  无 MC/Forge 类；`docs/UX_STANDARD.md`（`274a229f…`）、`docs/contracts/` 7 文件、`FIRST_BATCH.md`、`LICENSE` 仍与 main 逐字节一致（未改）。

### 12.2 P0 缺陷与修复（客户端空点击崩溃）

- **旧代码**（`ClientEvents.onLocalInteract`）：`if (ClientState.interactionLocked() && isLocalPlayer(event.getEntity())) { event.setCanceled(true); event.setCancellationResult(FAIL); }`；
  Forge 45.2.16 的 `PlayerInteractEvent.RightClickEmpty`（右键空气）/`LeftClickEmpty`（左键空气）**不是 @Cancelable**（Forge 源码与运行时反射双证，见 §12.3），
  `Event.setCanceled(true)` 抛 `UnsupportedOperationException` → 从客户端事件总线逃逸 → **锁定玩家右键/左键空气崩客户端**（P0）。
- **修复后**（`ClientEvents.java`）：
  - 新增 `static boolean cancelLocalInteract(PlayerInteractEvent event)`：`event == null || !event.isCancelable()` → 返回 `false`（空点击 no-op，不触碰事件）；
    否则 `try { setCanceled(true) } catch (UnsupportedOperationException) { return false; }`，成功后再 `try { setCancellationResult(InteractionResult.FAIL) } catch (Throwable)`，返回 `true`。
  - `onLocalInteract` 只调用该 helper；可取消的方块/物品/实体点击仍被取消并返回 FAIL（锁保持）；不可取消的空点击直接跳过（本就没有方块/实体预测需要撤销，
    服务端 C2S deny 仍是权威：`ServerboundSwingPacket`/`ServerboundUseItemPacket`/`ServerboundPlayerActionPacket`/`ServerboundInteractPacket` 等均被 `ServerGamePacketListenerImplMixin` 拦截）。
  - `onInteractionKey(InputEvent.InteractionKeyMappingTriggered)`：`event.isCancelable()` 才 `try setCanceled`（该类在 45.2.16 确为 @Cancelable，防未来/加载器差异），仍 `setSwingHand(false)`。
  - `onLocalAttack(AttackEntityEvent)`：`isCancelable()` + try/catch UOE（该类为 @Cancelable，防御性）。
  - `ClientEvents` 现有 3 处 `event.setCanceled(true)` 全部位于 `isCancelable` 守卫的 try 块内（源码断言 + 行为测试）。
- **服务端同源防护**：`ForgeEvents.cancel(Event)` 改为 `boolean`：`event == null || !event.isCancelable()` → false；`try setCanceled → true`；`catch UOE → false`。
  `onInteract` 仅当 `cancel(event)` 返回 true 才 `setCancellationResult(FAIL)` + `resyncBlock/resyncInventory`；不可取消（空点击）直接返回。
  `onServerChat`/`onCommand` 改走 `cancel(event)` 并检查返回值（二者均为 @Cancelable）；其余保护 handler 均通过该 helper（不再直接 setCanceled）。
- **修复前后对照**：`EventCancelabilityAuditTest` 用真实 `RightClickEmpty`/`LeftClickEmpty` 实例（Unsafe 分配，绕过需 Player 的构造器）验证：
  `event.setCanceled(true)` 抛 UOE（旧崩溃的可复现条件）；`ClientEvents.cancelLocalInteract(event)`/`ForgeEvents.cancel(event)` 均不抛、返回 false、事件保持未取消；
  `RightClickBlock/LeftClickBlock/RightClickItem/EntityInteract/EntityInteractSpecific` 则被取消且 `getCancellationResult()==FAIL`。

### 12.3 Forge 45.2.16 事件可取消性审计矩阵（`javap -v` + Forge 1.19.4 sources + JUnit 运行时反射）

> 事实来源：`forge-1.19.4-45.2.16-sources.jar`（`PlayerInteractEvent` 子类、`LivingChangeTargetEvent` 等；注意 `LivingHurtEvent` 的注解是**全限定** `@net.minecraftforge.eventbus.api.Cancelable`，源码 grep 易漏）
> 与 JUnit 在真实 mapped jar classpath 上的 `Class.isAnnotationPresent(Cancelable.class)`（`cancelledProtectionEventsAreReallyCancelable` / `knownNonCancelableEventsAreNotAnnotated` 全过）。
> `Mob.setTarget` 字节码核对：先 `ForgeHooks.onLivingChangeTarget`（`LivingChangeTargetEvent`，可取消）→ 取消则 return；应用 target 后再发已废弃的 `LivingSetAttackTargetEvent`（仅通知、不可取消）。

| 事件 | @Cancelable (45.2.16) | UniLogin handler | 处理 / 兜底 |
| --- | --- | --- | --- |
| `ServerChatEvent` | **是** | `ForgeEvents.onServerChat` | `cancel()`；仅取消不改写签名，未认证非 `/` 文本回短引导 |
| `CommandEvent` | **是** | `ForgeEvents.onCommand` | `cancel()` 后回 `command_not_allowed`；未认证仅白名单命令放行 |
| `PlayerInteractEvent.LeftClickBlock` / `RightClickBlock` / `RightClickItem` / `EntityInteract` / `EntityInteractSpecific` | **是**（5 子类） | `ForgeEvents.onInteract`（服务端）；`ClientEvents.onLocalInteract`（客户端） | 服务端 cancel + FAIL + `resyncBlock` + `resyncInventory`；客户端 `cancelLocalInteract` cancel + FAIL |
| `PlayerInteractEvent`（基类）/ `RightClickEmpty` / `LeftClickEmpty` | **否**（不可取消；空点击仅客户端触发） | 同上 | 服务端 `cancel()` 返回 false → `onInteract` 直接 return（不 resync）；客户端 `cancelLocalInteract` 返回 false，**不再 setCanceled → 不崩**；服务端 C2S deny 权威 |
| `AttackEntityEvent` | **是** | `ForgeEvents.onAttack`；`ClientEvents.onLocalAttack` | 服务端 cancel + `resyncInventory`；客户端 isCancelable 守卫后 cancel |
| `InputEvent.InteractionKeyMappingTriggered` | **是** | `ClientEvents.onInteractionKey` | isCancelable 守卫后 cancel + `setSwingHand(false)`（攻击/使用/拾取键本地拦截） |
| `LivingAttackEvent` | **是** | `ForgeEvents.onLivingAttack` | cancel（锁定玩家不受伤害第一道） |
| `LivingHurtEvent` | **是**（全限定注解；反射确认） | `ForgeEvents.onLivingHurt` | cancel（锁定玩家不受伤害；与 LivingAttack/LivingDamage 共同生效） |
| `LivingDamageEvent` | **是** | `ForgeEvents.onLivingDamage` | cancel（锁定玩家不受伤害） |
| `LivingEntityUseItemEvent.Start` / `Tick` | **是** | `onLivingUseItem` / `onLivingUseItemTick` | cancel（Start 另 `resyncInventory`） |
| `LivingChangeTargetEvent` | **是** | `ForgeEvents.onTarget` | 新目标为锁定玩家 → cancel（怪物不会新选中锁定玩家） |
| `LivingSetAttackTargetEvent`（1.19.4 仍存在，已 @Deprecated） | **否** | 未订阅 | Mob 目标以可取消的 `LivingChangeTargetEvent` 为准；已存在的旧目标由 `clearMobTargetsForLocked` 在 lock 迁移时清除（§12.4） |
| `BlockEvent.BreakEvent` | **是** | `onBreak` | cancel + `resyncBlock` + `resyncInventory` |
| `BlockEvent.EntityPlaceEvent`（含 `EntityMultiPlaceEvent` 子类） | **是** | `onPlace` | cancel + `resyncBlock` + `resyncInventory` |
| `ItemTossEvent` | **是** | `onToss` | cancel + `resyncInventory` |
| `EntityItemPickupEvent` | **是** | `onPickup` | cancel + `resyncInventory` |
| `PlayerContainerEvent.Open` | **否** | `onContainerOpen` | `cancel()` 为安全 no-op；兜底：`resyncInventory` + 下一 tick（仍 locked）`closeContainer()`；容器点击另被 mixin C2S deny（`handleContainerClick` 等） |
| `PlayerSleepInBedEvent` | **否** | `onSleep` | `setResult(OTHER_PROBLEM)` 阻止睡眠；`cancel()` 为安全 no-op |
| `EntityMountEvent` | **是** | `onMount` | cancel（锁定玩家上/下坐骑均拦） |
| `EntityTravelToDimensionEvent` | **是** | `onTravelDimension` | 仅当非 `unilogin:void` 起止（`IsolationPolicy.allowLockedTravel` 为 false）时 cancel |

结论：`ClientEvents` 与 `ForgeEvents` 中**不再存在对非 @Cancelable 事件的未守护 `setCanceled`**；`ForgeEvents` 全类仅 `cancel(Event)` 内一处 `event.setCanceled(true)`（先 `isCancelable` + try/catch UOE）；
`ClientEvents` 三处均在 `if (event.isCancelable())` 的 try 块内。源码级断言由 `EventCancelabilityAuditTest.clientAndForgeEventGuardsKeepIsCancelableChecksInSource` 锁定。

### 12.4 怪物目标清理（task-122 对齐，1.19.4 适配）

- `ForgeEvents` 新增 `Map<UUID, Boolean> LAST_LOCKED`；`onServerTick` 对每个在线玩家：`locked = rm.isLocked(uuid)`，`wasLocked = LAST_LOCKED.put(uuid, locked)`；
  `locked && !TRUE.equals(wasLocked)`（首次锁定的 join、认证后 `/logout` 重锁）→ `clearMobTargetsForLocked(player)`：
  遍历 `server.getAllLevels()` 的 `level.getAllEntities()`，对每个 `Mob`：`getTarget()==player → setTarget(null)`；`getLastHurtByMob()==player → setLastHurtByMob(null)`（逐实体/整体 try-catch，失败仅 debug，不影响 tick）；
  `LAST_LOCKED` 超过在线人数 +8 时清理离线 UUID。`getWorld` 只读；仅服务端实体状态，不触客户端。
- 新目标由 @Cancelable `LivingChangeTargetEvent` 拦截；既有目标在 lock 迁移时清除；认证成功后 `locked=false`（`wasLocked=true`），**不**清理，僵尸可重新获取/攻击；
  `/logout` → `locked=true`、`wasLocked=false` → 清除已有目标。**monster-safety raw 11/11**（§12.5）实证：锁定不挨打、/logout 后已锁定玩家脱离僵尸目标且不再被追、/login 与 /register 后恢复。
- 1.19.4 与 1.20.1-Forge 差异：1.19.4 仍有 `LivingSetAttackTargetEvent`（不可取消、不订阅）；`Mob` 的 `getLastHurtByMob/setLastHurtByMob` 继承自 `LivingEntity`；`LivingHurtEvent` 实际可取消（见 §12.3）。

### 12.5 自动化测试（69 tests / 16 类，全部 PASS）

- 原 63 tests 全部保留通过（列表见 §11.2）。
- 新增 `forge.EventCancelabilityAuditTest` **6 tests**：
  1. `cancelledProtectionEventsAreReallyCancelable` — 20 个被取消事件类逐一 `isAnnotationPresent(Cancelable.class)`（含 5 个可取消 PlayerInteract 子类、`LivingHurtEvent`、`InputEvent.InteractionKeyMappingTriggered` 等）；
  2. `knownNonCancelableEventsAreNotAnnotated` — `PlayerInteractEvent` 基类、`RightClickEmpty`、`LeftClickEmpty`、`PlayerContainerEvent.Open`、`PlayerSleepInBedEvent`、`LivingSetAttackTargetEvent` 均非 @Cancelable；
  3. `nonCancelableEmptyClicksNeverCrashTheLocalGuard` — 真实空点击实例：裸 `setCanceled` 必抛 UOE（旧崩溃条件），`cancelLocalInteract` 不抛、返回 false、事件未取消；
  4. `cancelableInteractEventsAreCanceledAndMarkedFail` — 可取消点击子类：helper 返回 true、`isCanceled()`、`getCancellationResult()==InteractionResult.FAIL`；
  5. `forgeEventsCancelHelperIsSafeForNonCancelableAndStillCancels` — 反射调用 `ForgeEvents.cancel(Event)`：空点击/Hurt 可取消/PlainEvent/null/可取消 `RightClickBlock`/`@Cancelable` 但 `setCanceled` 仍抛 UOE 的伪造事件 全部符合预期（不抛、返回值正确）；
  6. `clientAndForgeEventGuardsKeepIsCancelableChecksInSource` — 源码断言：ClientEvents `isCancelable()` ≥3、`catch (UnsupportedOperationException` ≥3、`event.setCanceled(true)` 恰 3 处、`onLocalInteract` 必须委托 `cancelLocalInteract`；ForgeEvents `event.setCanceled(true)` 仅 1 处且在 `cancel(Event)` 内，`onInteract` 含 `if (!cancel(event)) { return; }`。
- 说明：真实 `Player` 构造需要 `Level`，事件实例用 `sun.misc.Unsafe.allocateInstance`（反射获取，编译期不依赖）构造而不跑构造器；仅触达 `Event.isCancelable/isCanceled/setCanceled` 与子类结果字段——正是旧崩溃路径。`ClientEvents.onLocalInteract` 的 `isLocalPlayer` 需要真实 `Minecraft` 实例，单元测试直接验证其调用的 `cancelLocalInteract` helper + 源码断言，**不**声称在无头环境跑过完整客户端 tick。

### 12.6 hotfix jar（`5bcdaa17…`）真实 Forge 1.19.4 服 raw 回归 —— 18 run / 294 checks 全 PASS

环境同 §11.4（Forge 1.19.4-45.2.16 安装服、JDK 17、端口 25684、RCON 25685、flat bedrock、raw `minecraft-protocol` 1.19.4 离线客户端）。
每个 run 的 `runner.log` SHA 均为 `5bcdaa17…`（大小 21,645,090）；18 个最终 `server-latest.log` 的 ERROR/Exception/validation 扫描 **0 行**；全部 stdin `stop` exit 0。
证据根目录 `D:\Project\UniLogin-scratch\impl-1194-forge\runs\`。

| run 目录 | 场景（fixture） | 结果 | 说明 / 结果文件 |
| --- | --- | --- | --- |
| `retro-raw69` | nohello title/subtitle(无秒)/actionbar 每秒/真实 attempts 3→2→1/踢出先 clear/logout 重显/重连（默认 void） | **28/28** | `raw69-result-2026-12-25T21-34-40-552Z.json` |
| `retro-raw69-zh` | 迟到 ClientSettings en↔zh 三件套；nohello + hello(zh_cn) 首帧中文；错密中文 attempts（默认 void） | **27/27** | `raw69-zh-result-2026-12-25T21-37-44-548Z.json`；title+actionbar 合计 55 checks |
| `retro-raw73` | 默认 void 硬冻结：SPECTATOR/网格/look-only 无 snap/移动立即回锚保留 look/6 连发/大跳/register 回原位可动/logout 回 void/login 回锚 | **16/16** | `raw73-result-2026-12-25T21-56-21-743Z.json`（见下方 flake 说明） |
| `retro-raw76` | join 0 泄漏（0 overworld chunk/spawn/position；109 void chunk）+ spectate 单发/30 连发 0 泄漏 + 重连/登出再进 | **17/17** | `raw76-result-2026-12-25T21-43-56-846Z.json` |
| `retro-raw81` | 防顶号 + `/l /reg /cp /ul` 别名 locked/auth 行为 | **16/16** | `raw81-result-2026-12-25T21-57-40-025Z.json` |
| `retro-raw82` | locked/void `player_info` 仅自己、他人信息/join-leave 隐藏；auth 恢复；再 logout 再隐藏 | **8/8** | `raw82-result-2026-12-25T21-59-13-923Z.json` |
| `retro-raw91` | **有状态 meta**：初始 0 meta → auth 恢复 team/obj/display/score/bossbar → /logout 主动清除 → 锁定期间新 meta 零泄漏 → /login 恢复（score=9）→ 二次 logout/login | **7/7** | `raw91-result.json` |
| `retro-chat` | `display=chat, interval=10`：单行短 chat、无 title/subtitle/actionbar、注册绿字停提醒、logout 单条后 ~10s 重显 | **14/14** | `raw38-chat-result-2026-12-25T22-16-47-639Z.json` |
| `retro-zero` | `interval=0, void`：仅初始 guide，无 title/subtitle/actionbar/周期 chat | **7/7** | `raw0-retro-result-2026-12-25T22-18-22-632Z.json` |
| `retro-full` | raw 协议 full 23 步（默认 void） | **23/23** | `1.19.4-forge-2026-12-25T22-02-18-229Z.json` |
| `retro-command-main` | 无客户端聊天命令 26 checks（默认 void） | **26/26** | `command-1.19.4-forge-main-2026-12-25T22-04-45-654Z.json` |
| `retro-fail3` | 聊天 `/login` 三错 → remaining 2/1、轮换、第 3 次 KICK(25)+disconnect（默认 void） | **8/8** | `command-1.19.4-forge-fail3-2026-12-25T22-06-55-611Z.json` |
| `retro-timeout` | authTimeoutSeconds=10 → KICK(26)+timeout 断开（`retro-timeout.json` void） | **4/4** | `command-1.19.4-forge-timeout-2026-12-25T22-19-21-486Z.json` |
| `lockdown-full` | 显式 lockdown：raw full 23 步（`retro-lockdown.json`） | **23/23** | `1.19.4-forge-lockdown-2026-12-25T22-08-43-651Z.json` |
| `lockdown-command-main` | 显式 lockdown：聊天命令 26 checks | **26/26** | `command-1.19.4-forge-lockdown-main-2026-12-25T22-10-50-610Z.json` |
| `lockdown-raw69` | 显式 lockdown：title/subtitle/actionbar/attempts/踢出清空/logout 重显/重连 | **28/28** | `raw69-result-2026-12-25T22-12-41-636Z.json` |
| `retro-ghost` | 显式 lockdown：未认证 `block_dig` 被取消→`block_change` resync、RCON stone 不变；`/register`+creative 后可挖掉、RCON air | **5/5** | `ghost-2026-12-25T22-15-07-392Z.json` |
| `retro-monster` | **新增** 显式 lockdown + `difficulty normal`：僵尸/怪物目标安全（见下） | **11/11** | `monster-1.19.4-result.json` |

**合计 294/294 checks PASS**（默认 void 201 + 显式 lockdown/怪物 93）。`retro-monster` 由 1.20.2-Forge task-122 的 `monster-probe.js` 复制为 scratch `monster-1194.js`
（仅改 RCON 目录/端口/密码与 `--version 1.19.4`；未改断言）——11 检查：lockdown 玩家满血在 overworld 非 void；register 后满血；认证后僵尸靠近并造成伤害（20→…）；
logout 后 server 存活；已有僵尸目标被清除、传送 10 格外不再追回、血量不变；/login 后僵尸重新接近/伤害；全新锁定 join 附近有僵尸不崩不伤、传送离开后不返回；
/register 后僵尸重新获取目标；结束时 RCON `list` 仍响应。

**过程/失败记录（如实）**：
- hotfix jar 第一次 `raw73` 运行 **11/16**（`t73_logout_back_to_void_same_spot_frozen_title` 等 5 项）：`/logout` 后冷 `unilogin:void` 点 chunk 同步加载约 **1.89s**（LOGOUT 审计 21:41:12.763 晚于 logout 行 21:41:10.866），
  而 raw73 探针 `await cmd('logout', 1500)` 只等 1.5s 就采样；采样时 RESPAWN 已到但回锚 POSITION/`[ Login ]` 尚未到 → 失败；随后客户端收到 `DISCONNECT`（探针未记录 reason），服务端日志
  `lost connection: Disconnected` + `handleDisconnection() called twice`（05:41:12.85）。**同一 jar 随后重跑 4 次全部 16/16**（`retro-raw73-dbg` 一次 + 调试副本 3 次 + 普通 `raw73` 最终 1 次，均无 DISCONNECT），
  且此前的 `9ce86ab3` 上 raw73 也通过。归因：探针固定 1.5s 等待与冷 void chunk 加载（1.5–2s）竞态；**不是** hotfix 引入的功能回归（hotfix 仅改事件取消守卫/怪物目标清除，不触碰传送/断开路径），
  但该失败揭示了“重锁瞬间冷 void chunk 同步加载”的既有延迟（同样影响 raw91 清除包时序，已在 task-106 用提前清除/reminder 基准缓解）；如实留档，未删除/放宽 raw73 断言。
- 其余 17 个 run 一次通过；`raw69`/`raw69-zh`/`raw76`/`raw81`/`raw82`/`raw91`/full/command/fail3/timeout/chat/zero/lockdown/ghost 在 hotfix jar 上结果与 §11.4 完全一致。
- 无源码/行为偏离验证：`retro-raw69` 三次错密/踢出、`retro-raw91` 状态机、`retro-full` 协议字节、`retro-monster` 目标清理均在最终 jar 实跑。

### 12.7 未验证 / 限制（task-126）

1. **真实 1.19.4 Forge 客户端未启动**：无法在真实客户端里实际“锁定状态下右键/左键空气”验证不再崩溃；证据为 ① Forge 45.2.16 源码/反射确认空点击非 @Cancelable，
   ② 旧写法在真实空点击事件实例上确实抛 UOE、新 helper 不抛且保持未取消，③ 源码守卫断言，④ 服务端 raw 回归无回归。客户端真实 tick 行为、鼠标/键盘/眼睛/ghost 等仍 **UNVERIFIED**。
2. `ClientEvents.onInteractionKey` / `onLocalAttack` / `onLocalInteract` 的 `ClientState.interactionLocked()` 分支依赖真实 `Minecraft` 实例，单测仅覆盖其调用的 `cancelLocalInteract` 与源码守卫；未 mock 整个客户端。
3. `PlayerContainerEvent.Open` 不可取消的兜底是“下一 tick `closeContainer` + 包级 container click deny”，本轮未新增真实客户端容器打开/点击 raw 探针；此路径行为与 task-106 前一致（仅 `cancel()` 不再抛/不再尝试）。
4. `PlayerSleepInBedEvent` 的 `OTHER_PROBLEM` 路径沿用既有实现，未新增 raw 测试；`LivingSetAttackTargetEvent` 未订阅（已废弃、不可取消；由 LivingChangeTargetEvent + clearMobTargetsForLocked 覆盖）。
5. 怪物 raw 为服务端 AI/真值检验（zombie 目标/移动/伤害/RB 状态），不是真实客户端视觉；1.19.4 默认 void 下玩家在 void 无怪物，`retro-monster` 在显式 lockdown 运行。
6. 其余未验项沿用 §11.6（正版签名聊天、premium+默认 void chunk 重发、stale-void 崩服救援、多客户端 void 互不可见、真库/TrueUUID/代理/online/LAN 等）。

### 12.8 收尾

- 最终 HEAD（本节随 docs 提交）见 `git log -1`；代码提交 `0deae34`，已 push `origin/1.19.4-Forge`；工作区 clean；仅修改本 worktree；main/其他分支/契约未改。
- 证据：`D:\Project\UniLogin-scratch\impl-1194-forge\runs\`（上述 18 run + `retro-raw73-dbg*` 重跑）、`hotfix-build-final.log`、`retro-client\monster-1194.js`、`raw73-dbg.js`；未入库。
- 待 lead/verifier 复核；建议在真实 1.19.4 Forge 客户端做锁定右键/左键空气点击的最终 P0 验收，并在真客户端确认 `/logout` 后僵尸/目标与元数据屏幕清除。

## task-179（2026-12-26）：ProtocolCodec.parseAuthResult 主动 OK P1 修复

- **根因**：chat `/register` / `/login` / `/l` 成功后 `AuthManager.applyOutcome` 的 `viaProtocol=false` 分支发送
  `sendAuthResult(s, 0, 0, 0, 0xFF, 0, 0, o.authMethod)`（action=0, requestId=0, code=OK, authMethod 1..4；契约 §3.4）。
  `ProtocolCodec.parseAuthResult` 旧校验仅在 action==LOGIN/REGISTER 时允许 authMethod!=0，抛
  `OK with authMethod requires login/register action`；`ClientState.onServerFrame` catch 丢帧 → `onAuthResult`
  未执行 → 客户端仍 CHAT_MODE / locked=true（服务端已认证）。真客户端实证见 1.13.2/1.20.6-Forge task-175/task-157。
- **修复**（`core/protocol/ProtocolCodec.java`）：放行 **`requestId==0 && action==0`** 的 proactive OK（authMethod 1..4）；
  request-based GUI（action LOGIN/REGISTER）路径不变；其它非法形状仍拒（action=0+requestId!=0+authMethod!=0、
  OK authMethod=0 action=0、OK remaining!=0xFF、非 OK authMethod!=0）。
- **服务端路径核对**：本分支 `AuthManager.applyOutcome` 在 chat 成功（viaProtocol=false）发 action=0/requestId=0 的
  proactive OK（上面源码行），**未改服务端**；GUI AuthSubmit 仍发回显 action/requestId。
- **新增单测** `client/ChatAuthResultAcceptanceTest`（4 tests）：proactive OK parse → `ClientState.onAuthResult` →
  AUTHENTICATED / locked=false / challenge=null；authMethod 1..4；request-based GUI 仍 parse 并认证；非法形状仍拒；
  chat `/register` / `/login` / `/l` 共用同一 proactive 帧。
- **clean build**：19 classes / **78 tests / 0 failures**；jar `UniLogin-1.0.0-1.19.4-Forge.jar`
  **21,647,957 bytes**，SHA-256 `a25fc63c557648af14485b15cd3d6207aae413490ced616899a9c049dd229718`。
- **raw 回归**（真 Java Forge 专服 + raw 客户端；证据 `scratch\impl-1212-forge\t179\` 与各支 scratch runs）：
  full 23/23 PASS；command main 26/26 PASS；`raw43-1194.js`（void fixture）22 项：18 PASS / 4 FAIL（同上 4 项旧 title/reconnect-rescue 期望漂移；auth/reconnect-login 关键步骤 PASS；与 task-179 无关）。
- **未验证**：本分支真 Forge 客户端未复测（真客户端根因证据来自 1.13.2/1.20.6-Forge；本修复与它们的 parser 修法同构）；
  GUI/actionbar 实包与真客户端未重新验证 → 真客户端行为 UNVERIFIED。旧 4 项 raw43 失败为 title/rescue 旧期望漂移，
  不是 task-179 的 auth 回归，未在本次范围内修改旧脚本。

## task-196（2026-12-26）：Forge MoveGuard A（Netty 线程 teleport）+ P2 resync 线程安全修复

- **根因（task-194 ADDENDUM14）**：handleMovePlayer HEAD 在 Netty 线程、vanilla ensureRunningOnSameThread 之前运行；ForgeIsolationGuard.handleLockedMove 会在 moved 时改 yaw/pitch 并 connection.teleport（++awaitingTeleport/position id），与 server 线程 relock 并发可重复 id → 真客户端 Invalid move player packet received 踢；handleContainerClick/handleSetCreativeModeSlot/handlePlayerAction HEAD 的 esyncInventory/esyncBlock 也在 Netty 线程直接 sendAllDataToRemote/connection.send。
- **修复**：新增 core/isolation/MoveGuardPolicy（纯线程矩阵）：
  - ServerGamePacketListenerImplMixin handleMovePlayer HEAD 先算 player.getServer().isSameThread()；非 server 线程 **只 return（不 cancel/不 teleport/不改状态）** → vanilla 重派到 server 线程后 guard 再 cancel/snap；ci.cancel() 走 MoveGuardPolicy.shouldCancel(onServerThread, handled)。
  - ForgeIsolationGuard.handleLockedMove 内部再次拒绝 off-thread（mayHandleOnCurrentThread，早于 onLookPacket/snap）；snap 走 shouldSnap(onServerThread, moved)（movedBeyond 保留，B 不回归）。
  - ForgeEvents.resyncBlock/resyncInventory 入口 server.isSameThread() 判断；off-thread 时 server.execute(...) 延后（P2；server 线程内联）。
- **单测**：MoveGuardPolicyTest（2，netty/server 线程矩阵）+ MoveGuardWiringTest（3，mixin 线程门控先于 guard/cancel、resync shouldDeferResync+execute、guard/onMove 内部线程门控先于状态变更/teleport；兼容 26.4.1 命名）。clean build：**19 classes / 78 tests / 0 failures**；jar UniLogin-1.0.0-1.19.4-Forge.jar **21,647,957 bytes**，SHA-256 $(System.Collections.Hashtable.sha)。
- **raw 回归（真 Forge 服 + raw 客户端）**：full **23/23 PASS**；command main **26/26 PASS**（scratch\impl-1212-forge\t179\t196-raw-*.log / 各支 uns\t196-*）。reconnect/raw43 本次未重跑；真 1.18.2/1.19.4 Forge 客户端未复测 → **UNVERIFIED**（task-177 真客户端 PASS 仅 26.4.1-Forge；本修复的 moved+并发 relock 仅静态/单测）。
- **未验证**：真客户端 moved+并发 relock 场景未动态复现（无 harness 时间）；但 A 线程门控已从根上使 Netty 线程不触碰 connection/anchor；raw full/cmd 回归通过。

## task-206（2026-12-26）：reauth 状态机同源修复（/logout 后新 Challenge → CHALLENGE_READY；/login gui 重新打开）

- **根因（task-204 ADDENDUM15）**：旧 `ClientState.onChallenge` 用 `if (phase != Phase.AUTHENTICATED) phase = Phase.CHALLENGE_READY;`；`/logout` 后 server 发的新 Challenge 被忽略 → phase 仍 AUTHENTICATED、`interactionLocked()` 仍 false、`onOpenGui` 的 AUTHENTICATED 早退使 `/login gui` 不打开（1.20.1-Forge task-189 真机 3 FAIL 同源；1.13.2 task-159 已修）。
- **修复**（参考 1.13.2 task-159 / 1.20.1 task-189 / 1.20.2-Forge）：
  - `onChallenge`：AUTHENTICATED 时的新 Challenge 是 REAUTH episode → 一律 `phase = CHALLENGE_READY`（`INCOMPATIBLE` 提前 return 不降级）；`freshEpisode` deadline 重置、pendingId/token 清、`helloSent` 保留（auth success 后为 false → 重发 ClientHello）。
  - `onOpenGui` 改用 `canOpenGui()`（`phase != AUTHENTICATED && phase != INCOMPATIBLE && challenge != null`）；reauth 的 onChallenge 已把 phase 置 CHALLENGE_READY，故 OpenGui 重新被接受并置 GUI_OPEN。
  - `onModeState`：保留 AUTHENTICATED/INCOMPATIBLE 守卫（防迟到 ModeState 反认证；INCOMPATIBLE 永不降级）；reauth 时 onChallenge 已先置 CHALLENGE_READY，随后 ModeState(CHAT)→CHAT_MODE、ModeState(GUI)→CHALLENGE_READY 再接受 OpenGui。已加注释说明。
  - 正常首次 auth / chat / GUI 路径不变；`helloSent=false` 后 onChallenge 重发 ClientHello 保留。
- **新增单测** `client/ReauthStateMachineTest`（7 tests）：AUTHENTICATED→onChallenge→CHALLENGE_READY + interactionLocked true + canOpenGui；pendingId 清除/helloSent 语义；reauth onModeState CHAT_MODE/GUI；INCOMPATIBLE 不降级；onOpenGui after reauth → GUI_OPEN；reauth chat proactive OK（/login /l）→ AUTHENTICATED；reauth GUI pending request-based AuthResult → AUTHENTICATED。
- **clean build**：**20 classes / 85 tests / 0 failures**；jar `UniLogin-1.0.0-1.19.4-Forge.jar` **21,647,957 bytes**，SHA-256 `a25fc63c557648af14485b15cd3d6207aae413490ced616899a9c049dd229718`。
- **raw 回归（真 Forge 专服 + raw 客户端，task-206 新 jar）**：full **23/23 PASS**；command main **26/26 PASS**。证据 `scratch\impl-1212-forge\t179\t206-raw-*.log` / 各支 `runs\t206-*`。
- **未验证**：本分支无 Forge 真客户端 harness，/logout→void→/login gui 真客户端路径未复测 → **UNVERIFIED**（reauth 修复逻辑与 1.13.2/1.20.1 真客户端实证同构；单测覆盖状态机、raw 覆盖协议路径）。1.14.4/1.15.2 由 impl-1144 task-207。

## task-212（2026-12-26）：metadata 恢复 P1（locked-info 不再缓冲 metadata + resync 先 clear 再发送；同 1.21.1 task-205）

- **根因（task-205 / 1.21.1-Forge 真客户端实证同源）**：locked-info 过滤分支对 `shouldDropLockedInfo` 包（Team/Objective/Display/Score/BossBar）也 `captureInfo` 进 `INFO_BUFFER`；认证后 `onAuthInfoResync` 先 drain/replay（team create/objective ADD/bossbar add），随后 `resyncMetadataAfterAuth` 再发同样 create → 第二次 ADD `already exists` / `Requested creation of existing team` → 客户端 Network Protocol Error 踢。join 时客户端也可能已持有 metadata（预置），仅不缓冲不足以覆盖。
- **修复**（与 1.21.1 `2871221` 同法移植）：
  - 新增 `core/isolation/MetadataRestorePolicy`（6 类 metadata 名；`isLockedMetadataPacket`；`shouldBufferForReplay=!metadata`；`requiresClearBeforeRestore=true`；`restoreSteps=[CLEAR_EXISTING,SEND_CURRENT_STATE]`）。
  - `ForgeLockedPacketFilter.isLockedMetadataPacket(Packet)`（simple-name 判定）。
  - `ServerGamePacketListenerImplMixin` 的 `shouldDropLockedInfo` 分支：cancel 后若 metadata **直接 return，不 captureInfo**；非 metadata（player info/chat/tab 等）继续缓冲重放。
  - `ForgeBridge.onAuthInfoResync` replay 循环：`isLockedMetadataPacket(packet)` → `continue`（防御，即使旧队列有残留也不重放 metadata）。
  - `ForgeBridge.resyncMetadataAfterAuth` 开头（`requiresClearBeforeRestore()`）调用 `clearMetadataForLocked(p)`（先 remove 现有 team/score/objective/display/bossbar，含 join 前预置），再发当前状态 → 幂等，仍是唯一 metadata 恢复来源；locked 隐藏 / auth 恢复 / logout 清除 / login 恢复语义不变。
- **新增单测** `MetadataRestorePolicyTest`（3）：metadata 识别且不缓冲（非 metadata 可重放）；restore 先 CLEAR 后 SEND；源码静态序 pin（resync 先 `requiresClearBeforeRestore`+`clearMetadataForLocked` 再 team/objective/bossbar 各一次；onAuthInfoResync skip metadata 在 send 前；mixin metadata gate 在 captureInfo 前）。
- **clean build**：**21 classes / 88 tests / 0 failures**；jar `UniLogin-1.0.0-1.19.4-Forge.jar` **21,647,957 bytes**，SHA-256 `a25fc63c557648af14485b15cd3d6207aae413490ced616899a9c049dd229718`。
- **raw 回归（真 Forge 专服 + raw 客户端，task-212 新 jar）**：full **23/23 PASS**；command main **26/26 PASS**（该支无 meta-retro raw 脚本）。证据 `scratch\impl-1212-forge\t179\t212-raw-*.log` / 各支 `runs\t212-*`。
- **未验证**：本分支无真客户端 harness，join 后 RCON 创建 / join 前预置 metadata 的真客户端 **meta 场景 UNVERIFIED**（1.21.1-Forge task-205 已真客户端 meta 15/15 + metapre 15/15 + gui 4/4 PASS；本支 raw meta 12/12 覆盖状态恢复/清除协议路径，单测锁行为与源码序）。1.20.1-Forge 同源归 impl-1144 task-213。

## task-241（2026-12-26）：真 Forge dev client 收尾 — reauth / 错密 / 重连 / meta+metapre / zh / lockdown 全 PASS

- 自建 scratch real Forge dev client harness（详见 scratch\client-e2e\REPORT-old-forge-1819-client.md task-241 节 + scratch\impl-1212-forge\oldforge-client\）；**产品代码未改**（worktree 仍 clean，无本 task 产品缺陷）。
- 每支 5 场景全 PASS：main **42/42**（wrong#1 3→2、wrong#2 2→1、wrong#3→DisconnectedScreen、同 JVM 重连 helloSent=true→locked→GUI 登录→AUTHENTICATED→overworld→W moved；baseline freeze 0.0、/register→overworld W、/logout→void+HUD、/login gui+eye+submit→W、GUI logout 重开、chat /login + /l）；metapre **39/39**（1.18.2）/ **23/23**（1.19.4）（fresh 服启动前 RCON 预置 + join 后 team join/bossbar players；locked 全 0→auth 恢复 1/1/1/1→logout 清 0→login 复，无 already exists/Network Protocol）；meta **39/39** / **19/19**（join 后 RCON 创建同流程）；zh **15/15** / **15/15**（854×480、中文注册 GUI 注册、迟到 en→zh、freeze 0.0、register→overworld→W）；lockdown **11/11** / **11/11**（非 void、freeze 0.0、auth→overworld→W）。
- 证据：scratch\impl-1212-forge\oldforge-client\runs\{1182,1194}-{main,metapre,meta,zh,lockdown}\result.json+logs；截图 scratch\client-e2e\screenshots\preview20b-1.18.2-1.19.4\（6 张：main reauth-gui、wrong3-disconnected、zh-gui ×2 版本）。
- 结论：task-206 reauth 与 task-212 meta pre-clear 的真实 1.18.2/1.19.4 Forge 客户端 **UNVERIFIED 解除**；限制：zh login actionbar 剩余次数 与 lockdown title/actionbar 文本未单独截图/断言（normal-en HUD 已在 main 验），dev unClient 单客户端，非生产安装器客户端。
