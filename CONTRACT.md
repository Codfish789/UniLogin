# UniLogin 分支契约声明 — 1.21.1-NeoForge

- 分支：`1.21.1-NeoForge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）；增补 `main` 的 `docs/UX_STANDARD.md`（post-preview UX 标准）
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
- 线缆字节：`wire = [messageType u8] || appFrame`（通道 id `unilogin:auth` 之后直接是 wire，无额外 wrapper/长度前缀；与同版本 Forge/Fabric 一致）
- 字节码目标：Java 21（class major 65）
- 加载器：NeoForge 21.1.268 for Minecraft 1.21.1（ModDevGradle 2.0.151，`RegisterPayloadHandlersEvent`/`PayloadRegistrar`/`CustomPacketPayload`/`StreamCodec`，事件总线 `net.neoforged.*`；client-only + server-only Mixin 配置（`[[mixins]]`/sponge-mixin，compileOnly 不打包；client 用于本地 ghost/移动输入锁，server 用于 C2S allow/deny、出站过滤、重复登录与可见性；server-only 配置避免客户端 `MixinTargetAlreadyLoaded`））
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.21.1-NeoForge.jar`（唯一 Universal Jar）
- 契约副本：`docs/contracts/`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json，文件级复制自 main 基线，未改写）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离/增补：UX_STANDARD.md 增补配置（`chatReminderIntervalSeconds`=10、`chatReminderDisplay`=title、`isolationMode`=void 默认；缺失/非法→void，显式 lockdown 保留）、actionbar 提醒（167 键 i18n）与迟到语种刷新、client-only ghost/移动输入 Mixin、server-only 安全过滤 Mixin（C2S allow/deny、pre-void outbound、重复登录、可见性重同步）、void 纯数据包维度与硬冻结、重锁元数据主动清除（Team/每分 reset/Objective/19 display slot 置空/viewer-only CommandBossBar remove/PlayerInfoRemove(others)）与有状态 raw 探针（31 项，113 tests）；NeoForge 21.1 网络协商限制与未验证项见 `docs/VERIFICATION.md`
- task-182（2026-12-26）：MoveGuard 双重加固（`MoveGuardPolicy` + `auth.isServerThread()`：Netty 线程不 cancel/不 teleport；`onLockedMovePacket` 仅 movedBeyond 锚点才 cancel+teleport，未变 PosRot/look-only 交 vanilla；4 个 resync HEAD handler 服务线程 defer）；121 tests / 14 suites；jar 23,857,070 B SHA `4958D70D…`；raw 本轮被既有 config-phase 环境问题阻塞（旧 jar 同现）；真 1.21.1 客户端 `/logout`+look UNVERIFIED。
- task-226（2026-12-26）：干净环境（fresh npm minecraft-protocol 1.68.0 无补丁 + fresh NeoForge 21.1.268 kit + fresh world/config；25994/25995）补跑 raw —— ux-title 18/18、ux-void 11/11、meta 31/31、command main 25/26（预期）、fail3 7/8（预期）PASS；根因=共享 node_modules 被 patch 自动 pong + 探针手动 pong 双重应答（非产品）。详见 VERIFICATION §12。
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

> 本分支的 `docs/contracts/` 是 main 基线的只读副本；契约语义以 main 为准（`docs/UX_STANDARD.md` 为其增补）。实现与验证证据见 `docs/VERIFICATION.md`。
- 2026-12-26 task-251 ②：1.21.1 scratch meta probe 断言更新（locked join 允许 clear-only metadata 包 + model EMPTY；afterSetup baseline 后移），clean-env 重跑 meta 31/31 PASS；产品代码/ jar 未变（E4C04CD2…）。
- 2026-12-26 follow-up F：1.21.1 `issueChallenge` suppressNextGuide 分支仅 `!clientCompatible` 置 `graceDelivered=true`；`LoginGuiGraceDeliveryTest` +4（129 tests）；clean jar SHA-256 `83C219C781B991A28A1E3BBCA7E4778AA22CB76689965532762B0524FCD99A10`（23,857,981 B）；clean-env raw meta 31/31、ux-title 18/18、ux-void 11/11。
- 2026-12-26 follow-up H：1.21.1 `onLockedMovePacket` 移植 stale-teleport look guard（`MoveGuardPolicy.STALE_TELEPORT_DISTANCE=64` + `shouldAdoptPacketLook`；task-182 线程门控/only-moved snap 保留）；`RelockStaleLookPolicyTest` +4（133 tests）；clean jar SHA-256 `A00FC560EDB8DE1F21A0D051503BD32C1FB9429856A668466AB1D7BFFB7AB49D`（23,858,291 B）；clean-env raw meta 31/31、ux-title 18/18、ux-void 11/11。
