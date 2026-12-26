# UniLogin 分支契约声明 — 1.20.4-NeoForge

- 分支：`1.20.4-NeoForge`（orphan 独立分支，无共同历史；不与其他分支 merge/rebase）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）；增补 `main` 的 `docs/UX_STANDARD.md`（2026-12-25 最终修订：actionbar + 默认 void + 硬冻结 + 安全过滤，副本与 main 一致）
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`（`1.6.4` 为 `unilogin`）
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 线缆字节：`wire = [messageType u8] || appFrame`（通道 id `unilogin:auth` 之后直接是 wire，无额外 wrapper/长度前缀；与同版本 `1.20.4-Fabric` / `1.20.4-Forge` 一致）
- 字节码目标：Java 17（class major 61）
- 加载器：NeoForge 20.4.253 for Minecraft 1.20.4（ModDevGradle 2.0.151；`RegisterPayloadHandlerEvent` / `IPayloadRegistrar`（`versioned`/`optional`/`play`）/ `CustomPacketPayload`（`FriendlyByteBuf`）/ `PlayPayloadContext`；旧一代事件总线 `net.neoforged.*`；Mixin 通过 `META-INF/mods.toml` `[[mixins]]` + sponge-mixin 0.13.4+mixin 0.8.5，`compileOnly` 不打包）：`unilogin.mixins.json` 通用服务端守卫（`ServerGamePacketListenerImplMixin`：锁定态 42 个危害 C2S handler deny-by-default/移动立即回锚/look-only/pre-void 闸门/迟到 locale；`ServerLoginPacketListenerImplMixin`：Play 前重复登录拒绝，`core/LoginGuard`；`ServerCommonPacketListenerImplMixin`：pre-void 出站过滤 + 锁定态其他玩家信息过滤/player list 仅自己 + join/leave 抑制）与 `unilogin.client.mixins.json` 仅客户端 ghost 封锁（`MinecraftMixin`/`MultiPlayerGameModeMixin`）+ `ClientBootstrap` 的 `MovementInputUpdateEvent` 本地移动冻结；运行时官方 Mojang 名，无 refmap；`JAVA_17`）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.4-NeoForge.jar`（唯一 Universal Jar）
- 契约副本：`docs/contracts/`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json，文件级复制自 main 基线，未改写）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离/增补：UX_STANDARD.md 增补配置（`chatReminderIntervalSeconds`=10、`chatReminderDisplay`=title、`isolationMode`=**void**；缺失/非法→void，显式 `lockdown` 保留）与新界面/提醒行为（actionbar 倒计时+真实 attempts、命令副标题、167 键）、默认 void 硬冻结/look-only、42 项 C2S deny + 8 项 allow、pre-void 出站闸门、锁定态其他玩家信息过滤与认证/登出 resync、`BlockResync`、client-only ghost/移动冻结 Mixin、通用服务端 Tab/防顶号/出站 Mixin、`void` 数据维度；NeoForge 20.4 网络协商/adhoc 行为（optional play payload；`minecraft:register` adhoc；1.20.4 chunk batch 流控帧放行）与未验证项见 `docs/VERIFICATION.md` §12
- task-182（2026-12-26）：MoveGuard 双重加固（`MoveGuardPolicy`：Netty 线程不 cancel/不 teleport，交 vanilla `ensureRunningOnSameThread` 重调度；仅 movedBeyond 锚点才 cancel+snap，未变 PosRot/look-only 交 vanilla；5 个 BlockResync HEAD handler 服务线程 defer）；118 tests / 13 suites；jar 23,868,467 B SHA `CC72109F…`；最终 jar raw73 16/16、raw69 28/28、raw97 10/10；raw full/cmd 本轮 config-phase 既有 EncoderException（旧 jar 同现）；真 1.20.4 客户端 `/logout`+look UNVERIFIED。
- task-226（2026-12-26）：干净环境（fresh npm minecraft-protocol 1.68.0 无补丁 + fresh NeoForge 20.4.253 kit + fresh world/config；25984/25985）补跑 raw —— full 23/23、command main 26/26、fail3 8/8、raw73 16、raw69 28、raw97 10、hardening 22、interval0 3 全 PASS；根因=共享 node_modules 被 patch 自动 pong + 探针手动 pong 双重应答（非产品）。详见 VERIFICATION §15。
- task-232（2026-12-26）：join-time pre-existing metadata pre-clear（`AuthManager.clearClientMetadataBeforeRestore` metadata-only：team remove / score reset+objective remove / display slot null / viewer bossbar remove；auth 两处 resync 入口 clear→player-list→metadata；`MetadataRestoreOrderTest` 2）；120 tests / 14 suites；jar 23,868,958 B SHA `D7BD1F5A…`；raw 69/97/73；真客户端 metapre UNVERIFIED。
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

> 本分支的 `docs/contracts/` 是 main 基线的只读副本；契约语义以 main 为准（`docs/UX_STANDARD.md` 为其增补）。实现与验证证据见 `docs/VERIFICATION.md`。

- task-232 真客户端补完（2026-12-26）：1.20.4-NeoForge **真客户端 metapre 20/20 + meta 20/20 PASS**（无 join-time leak、register 不断线、恢复/清/复全过）；真客户端 main 发现同源 `graceDelivered`/`nv_login_gui_clears_hud` 缺陷（同 1.20.6 task-167）并已修 → **新 jar 23,868,957 B / SHA `3296732A…`**（120 tests）；修复后 `nv_login_gui_clears_hud` PASS（该次运行被桌面输入干扰，未取无干扰 50/50）；1.20.2 同代码段疑同缺陷、1.20.1 不同结构（已报 lead）。
