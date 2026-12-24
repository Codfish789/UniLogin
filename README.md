# UniLogin — 1.16.5 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.16.5-Forge`（orphan 独立分支，无共同历史）。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 基础包 | `io.github.codfish789.unilogin` |
| API 包 | `io.github.codfish789.unilogin.api` |
| Minecraft / 加载器 | 1.16.5 / Forge 36.2.42（Java 8，class major 52） |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.16.5-Forge.jar` |

## 构建

工具链：**JDK 8**（`JAVA_HOME` 指向 JDK 8；本机为 `C:\Program Files\Java\jdk1.8.0_503`）、
Gradle 7.6.4 wrapper（入库）、ForgeGradle 5.1.77、Forge `1.16.5-36.2.42`、official 1.16.5 映射、
Shadow 7.1.2、Mixin 0.8.4（仅编译期，运行时由 Forge 自带）。首次构建会下载 MC/Forge 缓存，
耗时数分钟；之后增量构建约 10–40 秒。

```bash
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.16.5-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n……）
./gradlew runServer            # 开发环境服务端（可选；生产验收使用官方 Forge installer 安装的真实服务端）
```

`build/libs/` 中只存在 `UniLogin-1.0.0-1.16.5-Forge.jar` 一个产物（未 shade 的 dev jar 输出至
`build/devlibs/`）。构建把 sqlite-jdbc / H2 / MySQL / MariaDB / PostgreSQL / jbcrypt 依赖
shade 进该 Universal Jar（除 sqlite-jdbc 外均 relocate；sqlite native 包名不可重定位）。
不 shade Minecraft / Forge / Mixin 运行时。

当前基线：`./gradlew clean build`（JDK 8）通过 **49** 个自动化测试（14 个测试类）；最终产物
`UniLogin-1.0.0-1.16.5-Forge.jar`（21,615,967 B，SHA-256 `3bb531b3…`，Java 8 / major 52）。
真实 Forge 1.16.5-36.2.42 专用服务端 raw 协议 23/23、无客户端命令 26/26、重复登录拦截 4/4、
`isolationMode=void` 17/17、`display=chat` + `interval=0` 提醒测试均通过（最终构建直接重跑 raw/dup；
其余场景在与最终 jar 的 3518 个条目逐一 SHA-256 相同的 `c708d188…` 构建上通过；详见
[docs/VERIFICATION.md](docs/VERIFICATION.md) §2/§5）。**真实 1.16.5 客户端 GUI/渲染未实机验证**，如实记录在
`docs/VERIFICATION.md` §7。

## 1.16.5 适配要点

- **网络**：`unilogin:auth` SimpleChannel；线上统一信封 `[discriminator u8 = messageType] || appFrame`
  （`appFrame = "ULGN" | u16(1) | u8 type | fields`）。Forge 1.16.5 的 `IndexedMessageCodec` 同样按消息
  **class** 查表（`types.get(msg.getClass())`），9 个类型共用 `WireMessage` 会全部写成 0x13，因此收发
  都走原生 raw `SCustomPayloadPlayPacket` / `CCustomPayloadPacket`，仅接收仍注册在 SimpleChannel 上
  （按 discriminator index 分派）。协议字节与 main 冻结向量完全一致（`ProtocolVectorsTest` 3/3）。
- **Java 8**：主代码与测试均编译为 major 52；为 JDK 8 替换了 `record`、`instanceof` 模式匹配、
  `Path.of`、`Files.readString`、`JsonParser.parseString`、`String.repeat`、`Optional.orElseThrow()` 等
  Java 11+ 用法（测试侧 helper：`testutil/J8.java`）。
- **日志**：Forge 1.16.5 服务端不带 SLF4J API，全部改用 Log4j2 API（`LogManager`/`Logger`）；Log4j2
  appender 过滤脱敏沿用并实测安装到 8 个 appender。
- **维度数据**：1.16.5 自定义维度使用 `data/unilogin/dimension/void.json`（`minecraft:overworld`
  dimension type + `minecraft:flat` generator + `minecraft:the_void` 生物群系 + 空 layers + 空 structures）。
  真实服务端启动/保存日志确认加载 `unilogin:void`。
- **Mixin 0.8.4**：仅服务端、且只在 dedicated server 注册 `unilogin.mixins.json`（manifest
  `MixinConnector` + `MixinConfigs`，连接器 `UniLoginMixinConnector`）：
  - `ServerLoginPacketListenerImplMixin` → 1.16.5 `ServerLoginNetHandler.handleHello` HEAD（登录阶段
    最早可用钩子，直接取 `CLoginStartPacket.getGameProfile()`，无需 `@Shadow`），执行防顶号/防同名
    重复登录检查；
  - `ServerGamePacketListenerImplMixin` → `ServerPlayNetHandler.handleCustomCommandSuggestions` HEAD，
    未认证玩家丢弃 Tab 补全请求。
  refmap 使用 1.16.5 SRG 名（`func_147316_a` / `func_195518_a`）。
- **保护**：服务端 Forge 事件覆盖 `PlayerInteractEvent`（含左右键/实体/物品）、`BlockEvent.BreakEvent`/
  `EntityPlaceEvent`、`AttackEntityEvent`、`LivingAttack/Hurt/Damage`、`LivingEntityUseItemEvent`、
  `LivingSetAttackTargetEvent`、`ItemTossEvent`、`EntityItemPickupEvent`、`PlayerContainerEvent.Open`、
  `EntityMountEvent`、`EntityTravelToDimensionEvent`、`PlayerSleepInBedEvent`、`ServerChatEvent`、
  `CommandEvent`、`PlayerTickEvent` 等；取消交互后回发真实方块（`SChangeBlockPacket` 目标 + 六邻）与
  容器槽位（`SSetSlotPacket`），消除 ghost 预测。移动/掉落/食物/容器由 tick 守卫拉回锚点并关闭容器。
  客户端本地封锁使用 `InputEvent.ClickInputEvent` + `PlayerInteractEvent` + `AttackEntityEvent`
  （1.16.5 Forge 客户端事件，无需客户端 Mixin）。
- **命令**：1.16.5 的聊天命令统一经 `CommandEvent`（`ParseResults<CommandSource>`）拦截，未认证玩家
  仅允许 `/login` `/register` 与 `/unilogin gui`、配置的 pre-auth 白名单；聊天（非命令）经
  `ServerChatEvent` 取消。控制台/RCON 管理员命令回复通过真实 `CommandSource.sendSuccess` 回传，RCON 实测
  可见 `unilogin help` / `unilogin reload` 输出。
- **提醒**：1.16.5 原生 `STitlePacket`（TIMES / TITLE / SUBTITLE / CLEAR）实现常驻彩色 `[ Register ]` /
  `[ Login ]` + 每秒副标题倒计时（raw 实测 `SUBTITLE "/login <password> · 59s"` 逐秒更新、认证后 `CLEAR`）；
  `chat` 模式每 10s 单行短提醒；`interval=0` 仅首条 guide。

## UX 标准（2026-12-24 增补，`docs/UX_STANDARD.md` 原样副本）

在不改变 Protocol 1 线上字节、Schema 1、API 1.0.0 的前提下，按 main 增补标准实现：

- **配置**：`protocol.chatReminderDisplay`（默认 `title`，可 `chat`）、`protocol.isolationMode`（默认
  `lockdown`，可 `void`）、`protocol.chatReminderIntervalSeconds` 默认 10（0 仅首次 guide）；非法值回退
  默认 + WARN，生成配置并支持 `/unilogin reload` 热重载。
- **GUI**：标题只显示表单名 Register / Login（无 UniLogin 大标题、无 first-time 副标题）；每个密码框
  右侧独立 20×20 代码绘制眼睛按钮（tooltip）；Time left 与 Attempts left 位于输入框下、主按钮上；
  倒计时按整体 `authDeadline`（Challenge 轮换只可拉早、不回满）；Attempts 仅 LOGIN 表单显示真实剩余
  次数；854×480（逻辑 427×240）自适应布局；Esc 不关闭、回车提交、Tab 切换密码框。
- **聊天/提醒**：首次 guide 仅 1 条短消息（REGISTER 表单不再提示 `/login`）；默认每 10s 的 title 模式为
  常驻彩色渐变 `[ Register ]` / `[ Login ]` 大标题 + 每秒递减的彩色副标题倒计时；`chat` 模式每 10s
  单行短提醒；`0` 仅首次 guide。`/logout` 只 1 条（CHAT 客户端带可点击 `[Window login]`，无客户端带
  `/login` usage；GUI 模式直接重开 GUI 且无聊天行）；认证成功一行绿色确认。
- **未登录保护**：客户端本地交互锁（ClickInputEvent 等）；服务端取消交互/破坏/放置后回发真实方块与
  背包（ghost 保护）；登录阶段拒绝同 UUID/同名/大小写变体的新连接（旧会话不被踢，真实服务端实测）；
  未登录 Tab 补全在 Mixin 层丢弃。
- **隔离**：`lockdown` 默认不变；`void` 将未认证玩家切 SPECTATOR 送入纯数据空维度 `unilogin:void`
  （每 UUID 512 格分散、认证/登出回传与游戏模式恢复；`safeSpawn`/`inventoryBackup` 同时启用时回退
  lockdown+WARN）。真实服务端 RCON 实体数据实测：锁定玩家位于 `unilogin:void` / `playerGameType=3`；
  `/register`、`/logout`、`/login` 往返与 title 行为均通过。
- 真实 1.16.5 客户端 GUI/ghost/弹窗/眼睛按钮与渲染未实机验证，详细未验项见 `docs/VERIFICATION.md` §7。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.16.5-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md`）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；可点击
  “Switch to chat commands” 或输入 `/login gui` 在 GUI 与聊天模式间切换。GUI 不保存任何凭据；
  `config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；宽限后服务端发送本地化聊天指引与可点击按钮，title 模式
  下发原生 title/subtitle。
- **反向代理**：`proxy.mode != NONE` 在 1.16.5 分支未实现，默认 Fail-Closed（禁用 IP 封禁/会话/单 IP
  注册限制，不信任 socket 地址）；详见 `RUNTIME.md` 与 `ForgeBridge`。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明与契约基线
- [docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md) — 项目级契约（版本、分支、产物）
- [docs/contracts/PROTOCOL.md](docs/contracts/PROTOCOL.md) + [protocol-vectors.json](docs/contracts/protocol-vectors.json) — 线缆协议与测试向量
- [docs/contracts/RUNTIME.md](docs/contracts/RUNTIME.md) — 配置默认值、命令/权限、保护、审计、i18n
- [docs/contracts/SCHEMA.md](docs/contracts/SCHEMA.md) — 数据库 DDL、事务与恢复语义
- [docs/contracts/API.md](docs/contracts/API.md) — 公共 Java API 与事件
- [docs/contracts/I18N_KEYS.md](docs/contracts/I18N_KEYS.md) — 10 语种键表与渲染规则
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — 试玩反馈后的统一体验标准（增补，不改变主契约）
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 本分支真实验证记录、命令、证据与未验证项

## 安全边界

- 协议信封保护 GUI 提交的凭据不被被动窃听/重放/篡改；**不防御主动 MITM**（v1 不认证服务端
  公钥，需要外层 TLS/可信网络）。
- 聊天命令路径（`/login <密码>`）是原版明文命令，依赖服务端日志脱敏与传输层（如有）保护；
  不得宣称其防窃听。推荐使用 GUI 路径（需安装客户端 Mod）。
- 服务器存储故障时 **Fail-Closed**：未认证玩家保持锁定或被拒绝，绝不放行。
- 本项目仅借鉴其他登录方案的公开行为与架构，不复制受限源码，详见 `docs/contracts/RUNTIME.md` §13。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。
