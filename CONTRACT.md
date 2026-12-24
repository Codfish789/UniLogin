# UniLogin 分支契约声明 — 1.6.4-Forge

- 分支：`1.6.4-Forge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0；文件级复制，未 merge）；另遵循 `main` 新增的 [`docs/UX_STANDARD.md`](docs/UX_STANDARD.md)（2026-12-24，`d44da74`）中 1.6.4 可适配的部分，差异见 `docs/VERIFICATION.md`。
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：`unilogin`
- groupId：`io.github.codfish789`
- 基础包：`io.github.codfish789.unilogin`
- API 包：`io.github.codfish789.unilogin.api`
- 协议通道：`unilogin`（1.6.4 专用；不使用 `unilogin:auth`）
- 线缆封套：`wire = [u8 discriminator = messageType] || appFrame`，`appFrame = "ULGN" (4B) || protocolVersion u16be (=1) || messageType u8 || fields`；AAD 标签仍为 `unilogin:auth:v1`（协议域分隔符，见 PROTOCOL.md §5）
- 网络层：`Packet250CustomPayload` / `IPacketHandler`（无 Netty）；`data` 即 `wire`，单包 ≤ 32767 字节
- 身份：无玩家 UUID；内部与数据库主键均以 `username_lower`（`Locale.ROOT` 小写）为准；`accounts.uuid` / `accounts.offline_uuid` 恒为 NULL；`AuthSource` 仅 `OFFLINE` / `UNKNOWN`；不提供 TrueUUID / premium / binduuid / migrate
- API：保留 `UniLoginAPI` 的 UUID 重载并按 API.md §3.3 使用稳定虚拟 UUID（`UUID.nameUUIDFromBytes(("OfflinePlayer:" + lower).getBytes(UTF_8))`）；事件 `playerId == null`
- 字节码目标：**Java 8 运行时兼容；class file major 51**。原因：Forge 1.6.4 / FML 6.4.49 仍随 ASM 4.1，其 `ClassReader` 拒绝 major 52（`Unable to read a class file correctly`）。用 JDK 8 以 `-source 8 -target 8` 编译后，构建把 class 文件 major 统一规范为 51；Java 8+ 可运行。详见 `docs/VERIFICATION.md` §构建工具链。
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`（唯一 Universal Jar；另有不交付的 `build/dev/unilogin-dev.jar`、`build/reobf/unilogin-reobf.jar`）
- 工具链：Gradle 9.5.0 wrapper（Gradle 自身可用新 JDK 运行）+ JDK 8 编译/测试 + 官方 Forge 1.6.4-9.11.1.1345 universal、Minecraft 1.6.4 server、MCP 1.6.4 映射；SpecialSource 1.11.0 反混淆/重混淆；不使用 ForgeGradle / RFG（两者均不支持 1.6.4，见 README）
- 许可：MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文；jar 内 `META-INF/LICENSE`
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏差：协议/数据库/API 主契约未偏离；1.6.4 能力断代项（无 UUID、无 Netty、无现代事件/title/点击聊天、无强可信正版、无客户端 GUI）与 UX 标准在 1.6.4 的适配/不可行项全部在 `docs/VERIFICATION.md` 的「已知偏差与限制」逐条列明。
- 验证入口：`docs/VERIFICATION.md`

## 实现摘要

- **构建工具链**：`./gradlew clean build`（Gradle 9.5.0 wrapper；JDK 8 编译/测试/运行）→ 下载固定版本 Forge 1.6.4-9.11.1.1345 universal、MC 1.6.4 server、MCP 1.6.4 映射；`tools/SrgTool.java` 由 `joined.srg`+CSV 生成映射（1572 类 / 6012 字段 / 11209 方法；反向映射额外展开继承成员 50,074 字段 / 39,632 方法）；SpecialSource 反混淆 → JDK 8 `-source 8 -target 8` 编译 → class major 规范为 **51**（FML 6.4 ASM 4.1 硬约束）→ SpecialSource 反向重混淆 → `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`（唯一，26,430,110 B）。不 shade MC/Forge；第三方库以嵌套 `unilogin-libs.jar` 保存并在 pre-init 解压/加入 FML 类加载器。
- **服务端核心**：以 `username_lower` 为键的会话/挑战/nonce 账本/在途锁；聊天命令路径 + `unilogin` 通道 Protocol 1；BCrypt-SHA256（75 字符，cost 12）与密码策略；注册/登录/登出/改密/注销/管理员命令；账号/IP 失败窗口、临时封禁、限流；SQLite WAL + 只读池 + 写队列 + 停服排空/checkpoint + Fail-Closed；异步审计 JSONL；10 语种；公开 API/事件/SPI（虚拟 UUID、`playerId=null`）。
- **1.6.4 传输/保护**：`IPacketHandler` + `Packet250CustomPayload("unilogin")`，`wire = [u8 messageType] || appFrame`；`MinecraftServer.commandManager` 运行时 wrapper 拦截未认证命令并过滤 tab 补全；Forge 旧事件总线（`@ForgeSubscribe`）取消/拒绝交互、伤害、掉落、容器、睡觉、挖放等；tick 锚点回拉；挖放取消时 `Packet53BlockChange` 回写；`ServerChatEvent` 拦截未带 `/` 的聊天（不广播/不记日志）。
- **客户端**：本分支**不提供客户端 GUI/客户端模块**（无 client 类；纯服务端 + 原生聊天路径）；因此 GUI 标题/眼睛图标/Attempts/Time left、可点击 `[Window login]`、Title 常驻提醒、`void` 隔离维度均未实现，`void` 配置在运行时 WARN 退回 `lockdown`，`chatReminderDisplay=title` 降级为每 10s 聊天短提醒。
- **验证**：57 项 JUnit 测试通过；真实 Forge 1.6.4-9.11.1.1345 dedicated server（Java 8）启动/运行/干净停服；独立 raw 1.6.4 协议客户端完成真实 1.6.4 登录加密 + FML 6.4 握手后，E2E 验证 register/login/错密计数/Challenge 轮换/重放拒绝/限流/3 次错密踢出、完整 chat 命令流程、管理员命令 + 审计 + DB（uuid 恒 NULL）。详细命令、证据与**未验证/限制清单**见 `docs/VERIFICATION.md`。
- **许可/作者**：MITNC-1.0（`LICENSE` 原文；jar 内 `META-INF/LICENSE`）；作者/提交者 Codfish789 <codfish@codfish.top>。

### 2026-12-25 Retrofit（task-113）

- **提醒/i18n**：10 语种 168 keys parity（167 共享 + 本分支 `unilogin.error.unsupported_1_6_4`）；新增 reminder title/subtitle/actionbar；`display=title` 在 1.6.4 用 2 行紧凑聊天块等价实现（标题+仅命令 subtitle / actionbar 文本），**非原生 title/actionbar**；错密即时 Attempts 3→2→1；迟到 ClientSettings（`EntityPlayerMP.translator`）三件套即时刷新；`/logout` 重显；`display=chat` 单行；`interval=0` 仅 guide；无每秒倒计时/渐变/ClearTitles（能力限制，见 VERIFICATION）。
- **隔离**：默认 `lockdown`（1.6.4 例外，无 datapack 维度，不实现 void、不 Java 注册/不用原版维度等效）；显式 `void` 单条 WARN + fail-safe lockdown，init/reload 各一次。
- **安全**：入站 `GuardedNetServerHandler` C2S allowlist/deny（BlockDig/Place/UseEntity/WindowClick/CreativeSetSlot/EnchantItem/UpdateSign/Transaction/EntityAction/ClientCommand/Respawn/PlayerInput；dig/place resync）；出站 `OutboundFilter`（锁定：仅 self player_info、无 objectives/scores/display/teams、无他人/系统聊天；世界包放行）；初始 locked 仅自己+0 meta；认证恢复完整 meta；`/logout` 主动清除（display/score/objective/team/其他玩家 player_info）后重锁，`/login` 恢复；FML `IConnectionHandler.connectionReceived` 同名（大小写不敏感）顶号拒绝并保留旧会话；别名启动注册；chat `/login` 三错踢。
- **验证**：59 tests；真 Java 8 Forge 1.6.4 服 raw 有状态回归（compact/hello/zh/late/meta/dup/alias/fail3/protect/timeout/watch）与最终 clean jar smoke；证据见 `docs/VERIFICATION.md`「Retrofit（2026-12-25）」与 scratch `evidence/retrofit/`。
