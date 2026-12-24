# UniLogin 1.18.2-Forge — 验证记录（VERIFICATION）

> 记录日期：2026-12-25（Asia/Shanghai）。所有结果为本次在真实环境实际执行所得；未验证项在 §8
> 明确列出，不以 raw 结果代替真实客户端验收，不虚构未执行的测试。
>
> 验证对象：分支 `1.18.2-Forge`。代码/测试提交 `c5eeba7`（`fix(runtime): kick 25 on third failed
> chat login; finalize 1.18.2 UX port docs`），初始迁移提交 `3a57ba5`；最终文档提交见 `git log`。
> 所有提交作者 `Codfish789 <codfish@codfish.top>`。

## 1. 环境与工具链

| 项 | 值 |
| --- | --- |
| OS | Windows（x64），工作目录 `D:\Project\UniLogin-worktrees\1.18.2-Forge` |
| JDK（Gradle/运行） | Oracle JDK `17.0.20.1`（`C:\Program Files\Java\jdk-17.0.20.1`） |
| Gradle wrapper | `8.1.1`（`gradle/wrapper/gradle-wrapper.properties`，wrapper 入库） |
| ForgeGradle | `6.0.54`（`build.gradle` 已钉死版本，字节码/构建可复现） |
| Minecraft / Forge | `1.18.2` / `40.2.34`（`net.minecraftforge:forge:1.18.2-40.2.34`，Forge 官方推荐线 40.x） |
| 映射 | official `1.18.2`（`mapping_channel=official`） |
| Java 目标 | Java 17 / class major 61（`options.release=17`） |
| 测试框架 | JUnit Jupiter `5.10.2`；`test` 任务设置 `unilogin.test=true` |
| Shade | Shadow `8.1.1`（JDBC/BCrypt 重定位，sqlite-jdbc 保持原包名供原生加载器） |
| 真实服务端 | Forge `1.18.2-40.2.34` dedicated server（官方 installer 安装于 scratch `impl-1182-forge\server`） |
| raw 客户端 | Node `v24.21.0` + `minecraft-protocol 1.68.0`（协议 758） |
| 网络 | 本会话中 `http://127.0.0.1:7897` 代理不可用、`maven.minecraftforge.net` 直连超时；installer 从 BMCLAPI 镜像下载，缺失的 8 个 Forge 运行库由本机 Gradle 缓存 + BMCLAPI 补齐后安装成功（仅本地 scratch 操作，不影响仓库） |

说明：仓库只包含产品源码、wrapper 与文档；`D:\Project\UniLogin-scratch\impl-1182-forge\` 为临时
验证目录（服务端安装、raw 客户端脚本、fixtures、runs 证据），不提交入库。

## 2. 构建与产物验证

### 2.1 实际执行的命令

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.18.2-Forge
.\gradlew.bat clean build --console=plain
```

实际结果（`build3.log`；与 `final-batch` 使用的最终构建相同输入）：

```
> Task :compileJava
> Task :processResources
> Task :classes
> Task :jar
> Task :reobfJar
> Task :shadowJar
> Task :reobfShadowJar
> Task :test
... 51 PASSED, 0 failed
> Task :check
> Task :build
BUILD SUCCESSFUL
```

- 自动化测试：**51 个，全部 PASSED，0 failed，0 skipped**（14 个测试类，见 §4）。
- 测试阶段曾出现过的失败均为本次迁移过程中的真实编译/适配问题，已修复后重跑（见 §9 历史）；
  最终构建无失败/跳过测试。
- `build/libs/` 中唯一产物：`UniLogin-1.0.0-1.18.2-Forge.jar`，**21,621,135 字节**，
  SHA-256 `8c996e6569bbf95985dcb50fc53d21a792ba8e4c91cd29dd368c40ec91eea0e1`。

### 2.2 产物结构/字节码检查（实际执行）

```powershell
javap -verbose <extracted>/io/github/codfish789/unilogin/UniLoginMod.class | Select-String 'major version'
# major version: 61
```

- MANIFEST：`UniLogin-Spec-Version: 1.0`、`UniLogin-Protocol-Version: 1`、
  `UniLogin-Schema-Version: 1`、`UniLogin-API-Version: 1.0.0`、`MixinConfigs: unilogin.mixins.json`、
  `MixinConnector: io.github.codfish789.unilogin.forge.mixin.UniLoginMixinConnector`。
- Universal 内容：`META-INF/mods.toml`（`modId=unilogin`、`versionRange` 为 `[1.18.2,1.19)` /
  `[40,)`）、`unilogin.mixins.json`、`unilogin.refmap.json`、`data/unilogin/dimension/void.json`、
  `data/unilogin/dimension_type/void.json`、10 个 i18n 资源 + 4 个 DDL 资源。
- **未 shade Minecraft/Forge/Mojang 类**：解包后匹配 `net/minecraft`、`net/minecraftforge`、
  `com/mojang` 的 class 数为 **0**。
- 第三方库：`io/github/codfish789/unilogin/libs/{h2,mysql,mariadb,postgresql,jbcrypt}` 存在；
  `org/sqlite` 保持原包名（sqlite-jdbc 原生加载器要求，不重定位；已纳入 shade）。
- 资源中无 `.png` 资源（1.18.2 GUI 眼睛图标为代码逐像素绘制，符合 UX 标准）。

## 3. 1.18.2 真实 API 适配（相对 1.20.1-Forge 基线）

基线来源：`1.20.1-Forge` 提交 `0316c98`（已含 UX 标准、AuthMe GUI、常驻 title、ghost 保护、
void 隔离、hardening 修复）。本分支为**独立 orphan 分支**，未使用 merge/rebase/cherry-pick；
通过文件级复制后按 1.18.2 真实 API 适配：

1. **聊天/命令（无 1.19+ 安全签名）**：1.18.2 聊天是普通 `ServerboundChatPacket`，无
   `SignedMessage`/会话签名校验。`ServerChatEvent.getMessage()`（非 `getRawText()`）用于判断是否
   以 `/` 开头；未认证聊天/命令取消事件不会触发签名非法踢出。`ServerChatEvent.getEntity()` 与
   `PlayerEvent/LivingEvent` 的协变返回差异用 `getPlayer()`/`getEntityLiving()` 适配。
2. **客户端 GUI**：`GuiGraphics`/`Tooltip`/`Button.builder`/`Component.literal`/`Screen.rebuildWidgets`
   在 1.18.2 不存在。`UniLoginScreen` 改为 `PoseStack` + `GuiComponent.fill/drawCenteredString/
   drawString` + `new TextComponent(...)` + `new Button(x,y,w,h,Component,OnPress,OnTooltip)`
   （眼睛按钮独立显隐 + OnTooltip 回调 `renderTooltip`）+ `Screen.init(minecraft,width,height)`
   重建控件 + `EditBox.setFocus(true)`。布局、倒计时/次数、眼睛绘制逻辑保持与标准一致。
3. **事件/类名**：`net.minecraftforge.event.world.BlockEvent`（1.18.2 为 `event.world`）；
   `ServerPlayer.getLevel()`、`teleportTo(ServerLevel,x,y,z,yaw,pitch)`（1.18.2 无
   `Set<RelativeMovement>` 重载；经 Forge `onTravelToDimension` 触发真实 respawn 流程）；
   `Registry.DIMENSION_REGISTRY`；`Player.createPlayerUUID`（无 `UUIDUtil`）；`Util.NIL_UUID`
   + `sendMessage(Component, UUID)`（无 `sendSystemMessage`）；`MinecraftServer.getSingleplayerName()`
   （无 `getSingleplayerProfile`）；`CommandSourceStack.hasPermission(4)` + 无实体判定 console/RCON
   （`source` 字段在 1.18.2 为 private）；`LanguageManager.getSelected().getCode()`。
4. **客户端事件**：`InputEvent.ClickInputEvent`（无 `InteractionKeyMappingTriggered`）、
   `ClientPlayerNetworkEvent.LoggedInEvent/LoggedOutEvent`（无 `LoggingIn/LoggingOut`）、
   `ClientRegistry.registerKeyBinding`（无 `RegisterKeyMappingsEvent`）。
5. **网络**：`unilogin:auth` 线上布局保持 `[discriminator u8=messageType] || appFrame`；收发均保持
   raw `custom_payload`（`Network.buildWire/sendToPlayer`），真实 1.18.2 服务端 raw 全流程通过；
   `SimpleChannel` 仅用于入站解码/路由（由真实 C2S raw `custom_payload` 验证）。
6. **Mixin**：Mixin `0.8.5` 随 Forge `40.2.34` 提供；server-only 配置与 refmap（`m_10055_`、
   `m_7741_`）沿用基线并已用 1.18.2 official 映射核对。真实服务端日志：
   `Successfully loaded Mixin Connector [io.github.codfish789.unilogin.forge.mixin.UniLoginMixinConnector]`；
   hardening E2E 验证 `handleAcceptedLogin` 防顶号与 `handleCustomCommandSuggestions` Tab 拦截生效。
7. **void 维度**：`data/unilogin/dimension/void.json` + `dimension_type/void.json` 在 1.18.2-Forge
   40.2.34 真实服**自动加载成功**（服务端日志出现 `ServerLevel[world]/unilogin:void` 的保存/加载，
   `server.getLevel(unilogin:void)` 可用），raw void E2E 22/22 通过。§8 列出未真实验证的视觉/
   重连组合边界。
8. **安全修复移植**：采纳 `1.19.4-Forge` `ec3442f` 对聊天 `/login` 第 3 次错密不踢出的修复：在
   `AuthManager` 聊天错误路径通用 `terminal` 分支之前处理
   `ERR_INVALID_PASSWORD && s.remainingAttempts == 0` → clearTitle/leaveVoid → KICK(25) →
   `closeSession` → `bridge.disconnect`；前 2 次错密仍 3→2→1 并轮换 Challenge，不影响 GUI/封禁/
   KICK(26)。新增单元测试 `CommandFlowTest.thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects`
   并用真实服 raw fail3 验证（§6.3）。
9. **构建**：ForgeGradle 由 `[6.0,6.2)` 钉死为实测缓存版本 `6.0.54`；Forge 版本 `40.2.34`、
   official `1.18.2`、`pack_format=8`、`forge_version_range=[40,)`。

## 4. 自动化测试（`./gradlew test`，51/51 PASSED）

| 测试类 | 数量 | 覆盖摘要 |
| --- | --- | --- |
| `core.I18nAndPasswordTest` | 4 | 10 语种 166 键 parity、BCrypt-SHA256 KAT、密码白名单/长度/危险字符、locale 规范化 |
| `core.client.ClientViewPolicyTest` | 7 | title/chat 默认与回退、倒计时 adopt/clamp（只拉早）、Attempts 仅 LOGIN/真实值、表单标题 |
| `core.client.ReminderStyleTest` | 4 | 标题渐变 RGB、副标题颜色/倒计时格式、title 常驻时长/fade 常量 |
| `core.config.UxStandardConfigTest` | 4 | 新配置键默认值/非法值回退/写入生成配置/热重载 |
| `core.isolation.IsolationPolicyTest` | 5 | lockdown/void 解析/非法回退、void 网格坐标、允许的维度旅行、safeSpawn/inventoryBackup 回退 |
| `core.protocol.ProtocolVectorsTest` | 3 | contract/protocol-vectors.json 的 Challenge/ClientHello/ModeState/AuthResult/Kick/Error/加密轮转 |
| `core.runtime.AuthFlowTest` | 1 | 注册→登录→错密轮换→重试 |
| `core.runtime.CommandFlowTest` | 5 | 聊天命令全生命周期、GUI 重开/管理员命令/审计、未确认 IP 注册限制、**第 3 次错密 KICK25+disconnect** |
| `core.runtime.LoginGuardTest` | 2 | 豁免会话不加锁、重复身份在会话变更前拒绝 |
| `core.runtime.PremiumFlowTest` | 4 | TrueUUID SPI stub/保守失败、强正版自动建号、无密码正版冲突 |
| `core.storage.StorageTest` | 4 | SQLite 生命周期/持久化/WAL、H2 后端、失败窗口、首密绑定与 purge |
| `forge.ForgeBridgeProxyTest` | 1 | 代理模式未实现时不确认 IP（fail-closed） |
| `forge.NetworkWireTest` | 3 | `[type]||appFrame` 信封、所有消息类型、收发均为 raw（源码级回归防退化） |
| `forge.mixin.MixinWiringTest` | 4 | mixin 配置/refmap 与编译注解一致、目标类/HEAD cancel、仅 dedicated server 注册、guard 无 runtime 惰性 |

总结：**14 classes / 51 tests / 0 failures / 0 errors / 0 skipped**（来自
`build/test-results/test/TEST-*.xml`，实际重跑 `clean build`）。

## 5. 真实 Forge 1.18.2 dedicated server 与 raw 客户端环境

- 服务端：Forge `1.18.2-40.2.34` dedicated server，官方 installer 安装；`eula=true`、
  `online-mode=false`、`server-ip=127.0.0.1`、端口 `25682`、`level-seed=12345`、全新 `world/` 与
  SQLite（每次 run 清空 `world`、`config\unilogin`、`logs`、`.mixin.out`）。
- 启动命令（runner 实际执行）：
  `java -Xms1G -Xmx2G @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.18.2-40.2.34/win_args.txt nogui`
  （`server/config/fml.toml` 设 `versionCheck=false` 仅减少本地启动等待，不影响产品行为）。
- 服务端就绪日志（`runs\final-full\server-latest.log` 摘要）：
  `Forge mod loading, version 40.2.34, for MC 1.18.2`；
  `Successfully loaded Mixin Connector [...]`；
  `UniLogin log redaction filter installed on 8 appender(s)`；
  `UniLogin 1.0.0 started: storage=SQLITE status=OK`；`Done (…)! For help, type "help"`；
  保存时出现 `ServerLevel[world]/unilogin:void`（证明 void 数据维度加载）。
- raw 客户端：`D:\Project\UniLogin-scratch\impl-1182-forge\client\*`（从 `impl-1194-forge` 脚本
  按 1.18.2 协议 758 适配；`mc1182.js` shim 将 1.18.2 S2C `chat`（position=1/2）规范化为
  `system_chat {content}`、将 C2S `chat_command`/`chat_message` 写成 1.18.2 `chat {message}`；
  S2C/C2S `custom_payload` 与 title/position 包字段 1.18.2 与脚本期望一致）。客户端脚本是真实的
  1.18.2 登录连接（`minecraft-protocol` offline auth），**不安装 UniLogin Mod**；另用独立脚本
  `protect-1182.js` 发送真实 `block_dig`/`block_place` 服务端包测试保护。
- 服务端启动/停止、fresh state、结果汇总由 `runs\final-*\runner.log` 记录；失败时服务端被杀并
  释放 25682 端口。

## 6. 真实服务端 + raw E2E 结果（最终 jar：`8c996e65…`）

每个场景均使用**最终构建的 jar**（SHA-256 `8c996e65…`，21,621,135 B）重新跑；证据在
`D:\Project\UniLogin-scratch\impl-1182-forge\runs\final-*\`（`client-result.json`、
`server-latest.log`、`unilogin-audit.log`、`unilogin.db`、`runner.log`）。

| # | 场景（label） | 结果 | 关键证据 |
| --- | --- | --- | --- |
| 1 | raw 加密协议全流程 `final-full` | **23/23 PASS** | Challenge 解析/校验、wire 前缀 `01554c474e000101…`、ClientHello、ModeState、OpenGui、ModeSwitch、LOGIN 未知→ERR_NOT_REGISTERED(2)+新 nonce、REGISTER→OK、连接 B 登录 OK、连接 C 错密→remaining=2→轮换→正确登录 OK |
| 2 | 无客户端聊天命令 `final-cmd-main` | **26/26 PASS** | 初始单条 guide；未认证命令拦截；`/register`、`/login`、`/changepassword`、`/logout`、`/unregister` 禁用提示、`/login gui`、`/unilogin help`、非 OP 拒绝、审计；无 `{prefix}` 等残留占位符 |
| 3 | 聊天 `/login` 3 次错密 `final-cmd-fail3` | **8/8 PASS** | 前 2 次失败响应且不踢；第 3 次 `KICK` 帧 `05554c474e00010500190000000000000000`（type=0x05, reason=25）、`kick_disconnect` 本地化 "Too many failed password attempts..."、socket 断开；无密码回显 |
| 4 | 认证超时 `final-cmd-timeout`（fixture authTimeout=10） | **4/4 PASS** | `KICK` 帧 `05554c474e000105001a0000000000000000`（reason=26）、断开、原因含 timeout（≈10.1s） |
| 5 | 默认 title 提醒 `final-title`（title.json） | **24/24 PASS** | 常驻彩色 `[ Register ]`/`[ Login ]`；渐变/多色 RGB 解析；副标题含 `/register…`/`/login…` 且每秒倒计时；认证后 `clear_titles` 且 10s 内无新 title/chat；`logout` 单条+Login title；`/login gui` 清 title |
| 6 | chat 显示 `final-chat`（chat.json） | **13/13 PASS** | 10s 单行短 reminder（含秒数）、无 title；初始单条 guide；注册后绿字；`logout` 单行短文案；`logout` 后 10s chat reminder 为 Login 且无 title |
| 7 | `interval=0` `final-zero`（zero.json） | **3/3 PASS** | 仅 1 条初始 guide；无 title/subtitle；15s 内无周期 chat |
| 8 | `isolationMode=void` `final-void`（void.json） | **22/22 PASS** | join 后 respawn→`unilogin:void`+SPECTATOR；网格 y=100（x/z 为 512 倍数+0.5）；`[ Register ]` title 常驻+倒计时；`/register` 回 overworld 原位置/原 gamemode、清 title、绿字；`/logout` 重进 void、单行+`[ Login ]`；`/login` 回原位；强断线重连：`login worldName=minecraft:overworld`（playerdata 未留 void）→ 再进 void → `/login` 回原 anchor；`[ Login ]` title 正常 |
| 9 | 防顶号/Tab hardening `final-hardening`（default.json） | **22/22 PASS** | 同名/大小写变体在 Play 前拒绝（`loginOk=false`、localized alreadyOnline），旧会话 A 不踢且仍可命令；无关玩家可加入；未认证 Tab 请求 0 响应；认证后 `/reg`→register、`/log`→login+logout、`/chang`→changepassword、`/msg`→在线玩家 |
| 10 | 未认证保护/ghost resync `final-protect`（default.json） | **9/9 PASS** | 未认证 START/STOP `block_dig` + `block_place` → 服务端 `block_change` 回发真实方块（非 air）；认证后 START/STOP 真实破坏→`block_change` 变 air；`/logout` 重锁后对另一实体方块再次回发非 air，未破坏；全程未踢 |
| 11 | 普通聊天拦截/无安全签名 `final-chatblock`（default.json） | **11/11 PASS** | 未认证普通聊天 `hello-locked-1182` → `ServerChatEvent` 取消 + 本地化提示 `Use commands. To log in: /login <password>`，不广播，无踢出；`/register` 后普通聊天正常广播为 `chat.type.text <user> hello-authed-1182`（clientbound `chat` position 0）；`/logout` 后普通聊天再次取消+提示、不广播、仍在线 |
| — | 合计 | **165/165 checks PASS**（11 场景） | 以上均为最终 jar（`8c996e65…`）的真实 Forge 1.18.2 服务端 |

补充观察：

- 第 1 次 `void` 运行（旧版测试脚本）为 20/22：两个失败均为脚本假设“出生点 y&lt;50”与本机世界
  spawn（y≈139–145）不符；产品行为（回原位置、重连 login 在 overworld）正确。已将 `raw43` 断言
  改为对照真实 pre-void 位置/`login.worldName` 后重跑（最终 **22/22**）；未修改产品 void 逻辑。
- `protect` 脚本为验证服务端保护，曾调整 raw 端的 START/STOP 周期与相邻实体方块探测（raw 客户端
  不做物理下落模拟，不影响产品）；最终 **9/9**。该测试只验证**服务端**取消+方块回发；客户端
  Mod 的本地预测锁定（`ClickInputEvent` 等）需真实客户端，见 §8。
- 真实服务端 SQLite 数据库在 `runs\final-*\unilogin.db` 生成（默认 `config/unilogin/unilogin.db`）；
  注册/登录/封禁/审计等核心路径通过真实服务器执行。日志脱敏安装成功（见 §5 日志摘要）。
- 各次 raw 客户端日志中均未出现密码明文（脚本只打印 masked 命令、密码长度）；审计/日志输出以
  contract 的脱敏规则为准（单元测试另有覆盖）。
- `final-chatblock` 直接覆盖 1.18.2 与 1.19+ 的差异：1.18.2 无安全聊天签名/会话校验，上述普通
  聊天取消不会引发签名校验踢出（全程 `disconnects=[]`、`ends=[]`）。

## 7. 与冻结基线 / UX 标准的关系

- `docs/contracts/`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json）与
  `docs/UX_STANDARD.md`、`docs/acceptance/FIRST_BATCH.md`、`LICENSE` 均为 main 原样副本（哈希与
  main 一致，未修改契约）。`CONTRACT.md` 声明 Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0 /
  Mod 1.0.0。
- 相比冻结基线，落实了 `docs/UX_STANDARD.md` 增补：`protocol.chatReminderIntervalSeconds=10`、
  `protocol.chatReminderDisplay=title|chat`（默认 title）、`protocol.isolationMode=lockdown|void`
  （默认 lockdown）、新 i18n 提醒键（10 语种齐全）、AuthMe 风格 GUI、常驻彩色 title/chat 提醒、
  服务端 resync 保护、void 隔离、客户端本地预测锁定；**未改变** Protocol 1 线缆字节/Schema 1/
  API 1.0.0 主契约。
- 1.18.2 平台适配（§3）属于实现层适配，不改变对外协议/DB/API 语义。无未获批准的契约偏离。
- 本分支提交添加了 1.19.4-Forge 发现的聊天 `/login` 第 3 次错密 KICK25 安全修复（对 1.18.2
  同样适用，见 §3.8/§6.3），属缺陷修复，不是契约变更。

## 8. 未验证项 / 限制（如实）

1. **真实 Forge 1.18.2 物理客户端未运行**：GUI 标题 Register/Login 的像素布局（含 854×480）、
   眼睛图标按钮（20×20 独立显隐/tooltip）、Time/Attempts 位置与每秒刷新、Esc/弹窗守卫、客户端
   `InputEvent.ClickInputEvent`/本地交互/攻击拦截（本地预测锁定）、客户端 title 渐变渲染、客户端
   void 视觉（`nonAir=0`/`entityCount=1`/干净天空截图）、客户端收到 S2C raw `custom_payload` 后
   `ClientState` 解码/打开 GUI 的真实链路：**均为 UNVERIFIED**。本次只完成编译级 1.18.2 API 适配、
   纯 Java 策略/状态机测试与真实服务端 raw E2E。未运行 Forge client 的原因：本机无 1.18.2
   client assets/依赖下载条件（代理不可用）且时间有限；`ClientEvents`/`UniLoginScreen` 真实行为
   未经实机确认。
2. **客户端侧本地 ghost 封锁**：`ClientEvents` 的 `ClickInputEvent`/本地 `PlayerInteractEvent`/
   `AttackEntityEvent` 取消逻辑已编译但未在真实客户端验证；本次 `protect` 只证明服务端取消并回发
   方块状态。客户端是否完全不发交互包/不预测无 ghost，UNVERIFIED。
3. **真实服务端 Mixin 已验**（重复登录/Tab），但客户端侧入站 raw payload 经 Forge 40.2.34
   `SimpleChannel` 派发到 `ClientHooks` 的路径未验（raw 客户端不装 Mod，无法证明物理客户端 FML
   渠道的入站行为）。
4. **TrueUUID 真实上游**未安装/未测试：仅有 `PremiumFlowTest` 的 API stub 反射路径 + 无上游时
   fail-closed 保守行为；1.18.2 上游 TrueUUID 实际 API 兼容性未知。
5. **代理模式**（`proxy.mode` 非 NONE 的 Bungee/Velocity/其他）未实现、Fail-Closed；单测覆盖
   `ForgeBridgeProxyTest` 与 `unconfirmedIp` 逻辑，真实代理转发未验。
6. **MySQL / MariaDB / PostgreSQL** 只有 DDL 资源、驱动 shade 与编译路径；未连接真实数据库
   服务器。**SQLite（真实服务端 + StorageTest）与 H2（StorageTest）** 已验证；其他 JDBC 后端
   UNVERIFIED。
7. **未实机验证的组合/配置**：`online-mode=true`（自动休眠路径，单测部分覆盖；真实 Mojang
   认证服未验）、LAN/单人世界豁免、`ipSessions` 启用、`safeSpawn`/`inventoryBackup`/`pending_restore`
   启用组合、void + 上述功能（代码回退 lockdown+WARN，单测覆盖策略）、`ipBans` 真实命中、
   `registration` 单 IP 限制、管理员命令由 OP/RCON 在真实服执行（单测 `CommandFlowTest` 覆盖
   管理员逻辑；raw 真实服只做了非 OP 拒绝 + `/unilogin help`）、`/unilogin reload` 实机。
8. **i18n 仅 en_us 做了真实服 raw 验证**；10 语种键 parity/格式由单元测试覆盖；真实客户端
   切语言验证未做。
9. **跨加载器互通**：本任务仅 1.18.2-Forge，无同 MC 版本的其它加载器分支；不适用/未测。
   1.18.2 不与其它 MC 版本互通（契约约定）。
10. 1.18.2 无 1.19+ 安全聊天签名，故 `1.19.4` 的 chat-signing 专项不适用（没有签名验证踢出
    风险）；已用 `final-chatblock`（11/11）真实验证未认证/`/logout` 后普通聊天被取消+提示、
    不广播、不踢，认证后普通聊天正常广播（单客户端自收）。未单独测多客户端互相可见广播或
    1.18.2 其他聊天相关模组共存。
11. `void` 的 `data/*.json` 在 Forge 40.2.34 已加载且 raw E2E 22/22；但「真实客户端 visual +
    `pending_restore`/`inventoryBackup` 等组合」未实机，见 §8 第 1–2、7 条。
12. 没有手工独立审计/第三方复跑；以上证据来自实现者本机真实执行。

## 9. 执行历史 / 修复记录（不隐瞒失败）

| 阶段 | 现象 | 处置 |
| --- | --- | --- |
| 首次编译 | 76 个 1.20.1→1.18.2 API 差异错误（`GuiGraphics`、`Component.literal`、`event.level`、`Registries`、`teleportTo` 等） | 按 1.18.2 真实 API 适配（§3），随后 `compileJava`/`compileTestJava` 通过 |
| 首次全量 build | 50 tests PASSED（基线） | 后续加 fail3 回归测试 → 51 tests |
| 首次 E2E `full` | Node 脚本 BOM 导致 `SyntaxError`（PowerShell `Set-Content` 带 BOM） | 仅测试脚本去 BOM 后重跑 |
| raw `void` 首跑 | 20/22：脚本用 `y<50` 判定出生位置，实际世界 spawn y≈139–145 | 修正 raw 断言为对 pre-void 坐标/`login.worldName`；产品代码无改动，重跑 22/22 |
| raw `protect` 首跑 | 7/9：认证后只发 START 不等 STOP 无破坏；logout 后正下方方块已空 | 修正 raw 脚本为 START/STOP 周期、logout 后探测相邻实体方块；重跑 9/9 |
| 安全审查（lead） | 1.19.4 raw 发现聊天 `/login` 第 3 次错密不断开（1.20.1 基线继承的 terminal 分支顺序缺陷） | 移植 `ec3442f` 逻辑 → KICK25+disconnect；加单元测试；真实服 fail3 8/8（`05554c474e0001050019…` + disconnect）；command main 26/26 |
| 构建钉版 | FG 版本区间可能导致离线解析漂移 | `build.gradle` 钉死 `6.0.54`（缓存/实测版本） |
| 最终重跑 | 为排除“仅旧构建通过”疑虑，最终构建（`8c996e65…`）后 11 个 raw 场景全部重跑（含新增 plain-chat 拦截） | 结果见 §6（165/165）；本文件即最终记录 |

## 10. 复现方式（本机）

```powershell
# 1) 构建与单测
$env:JAVA_HOME='C:\Program Files\Java\jdk-17.0.20.1'
cd D:\Project\UniLogin-worktrees\1.18.2-Forge
.\gradlew.bat clean build --console=plain
# 2) 真实服务端（scratch 已安装 Forge 1.18.2-40.2.34 dedicated server；端口 25682）
cd D:\Project\UniLogin-scratch\impl-1182-forge
.\run-raw.ps1 -Script .\client\unilogin-e2e.js -Config .\fixtures\default.json -Label my-full -Port 25682
# 其余场景: command-e2e.js [--scenario=fail3|timeout], raw40-1194.js(title), raw38-1194.js(--expect=chat),
# raw0-1194.js(zero), raw43-1194.js(void), hardening-1194.js, protect-1182.js, chatblock-1182.js
# 3) 汇总结果
Get-Content .\runs\final-*\runner.log | Select-String 'client result|FAILED'
```

> 注意：`run-raw.ps1`/`client/*.js`/`fixtures/*.json` 均在 scratch（未入库）；服务端安装需 Forge
> installer 与网络/镜像（见 §1）。fixtures 是基于产品默认 config 的临时测试配置（端口、
> `chatReminderDisplay`、`isolationMode`、`authTimeoutSeconds` 等），不是产品默认值变更。

## 11. 证据索引（本机 scratch，不入库）

| 场景 | 目录 | 关键文件 |
| --- | --- | --- |
| raw 全流程 | `impl-1182-forge\runs\final-full\` | `client-result.json`（23/23）、`server-latest.log`、`unilogin.db` |
| 无客户端命令 | `...\runs\final-cmd-main\` | `client-result.json`（26/26）、`runner.log`、`unilogin-audit.log` |
| 3 次错密 KICK25 | `...\runs\final-cmd-fail3\` | `client-result.json`（8/8）、客户端日志含 `wireHex=05554c474e00010500190000000000000000` |
| 超时 KICK26 | `...\runs\final-cmd-timeout\` | `client-result.json`（4/4） |
| title | `...\runs\final-title\` | `client-result.json`（24/24）、`server-latest.log` |
| chat | `...\runs\final-chat\` | `client-result.json`（13/13） |
| interval=0 | `...\runs\final-zero\` | `client-result.json`（3/3） |
| void | `...\runs\final-void\` | `client-result.json`（22/22）、`server-latest.log`（`unilogin:void`）、`world/` |
| hardening | `...\runs\final-hardening\` | `client-result.json`（22/22） |
| 保护/resync | `...\runs\final-protect\` | `client-result.json`（9/9） |
| 普通聊天拦截 | `...\runs\final-chatblock\` | `client-result.json`（11/11）、`server-latest.log` |
| 构建/测试 | `impl-1182-forge\build3.log`、`...\build\test-results\test\TEST-*.xml` | 51/51 PASSED |
| 最终 jar 快照 | `impl-1182-forge\artifacts\UniLogin-1.0.0-1.18.2-Forge.jar` | SHA-256 `8c996e65…` |

（`...` = `D:\Project\UniLogin-scratch\impl-1182-forge`。）
