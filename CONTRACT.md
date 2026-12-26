# UniLogin 分支契约声明 — 1.21.11-NeoForge

- 分支：`1.21.11-NeoForge`（orphan 独立分支，无共同历史；基于空 orphan 新建）
- 契约基线：`main` 的 `docs/contracts/`（Spec 1.0）；增补 `docs/UX_STANDARD.md`（含 actionbar + 167 键 i18n 的最新标准）与 `docs/RETROFIT_CHECKLIST.md`（2026-12-25/26 全项目 retrofit 清单）
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`（1.6.4 为 `unilogin`）
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 线缆字节：`wire = [messageType u8] || appFrame`（与同版本 Fabric/Forge 一致）
- 字节码目标：Java 21（class major 65）
- 加载器：**NeoForge 21.11.48 for Minecraft 1.21.11**（ModDevGradle `2.0.151`；官方 Mojang mappings；`RegisterPayloadHandlersEvent`/`PayloadRegistrar`/`CustomPacketPayload`/`StreamCodec`；compileOnly `net.fabricmc:sponge-mixin:0.16.5+mixin.0.8.7`（运行期由 NeoForge 提供，不打包）；client-only Mixin 配置 `unilogin.client.mixins.json`（ghost/本地移动输入锁）与 server-only `unilogin.server.mixins.json`（C2S allow/deny、出站过滤、重复登录、可见性），仅专用服务器加载 server 列表）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.21.11-NeoForge.jar`（唯一 Universal Jar；major 65）
- 契约副本：`docs/contracts/`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json，文件级复制自 main 基线，未改写）
- 许可证：MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离/增补：`docs/UX_STANDARD.md` 增补配置（`chatReminderIntervalSeconds`=10、`chatReminderDisplay`=title、`isolationMode`=void 默认；缺失/非法→void，显式 lockdown 保留、`safeSpawn`/`inventoryBackup` 冲突→lockdown+WARN）、actionbar 提醒（**167 键** i18n）与迟到语种整组刷新、默认 void 纯数据包维度（1.21.11 新 schema）与硬冻结、client-only ghost/移动输入 Mixin（`LocalPlayerInputMixin` HEAD + `ClientInput.tick()` AFTER + TAIL、`ClientInputAccessor`）、server-only 安全过滤 Mixin（1.21.11 63 C2S handler 全覆盖、pre-void 出站表、重复登录前置、player_info/Team/Scoreboard/BossBar 可见性及 `/logout` 主动清除/恢复）、NeoForge 事件审计（`LivingChangeTargetEvent` 分类型处理、`clearLockedTargets`、`safeAnchorY` 锚点落地）、聊天命令路径去 `chat.wait` 行、别名完整命令树、chat 三错踢先清 title/actionbar；NeoForge 21.11 raw/payload 协商限制与未验证项见 `docs/VERIFICATION.md`
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

> 本分支的 `docs/contracts/` 是 main 基线的只读副本；契约语义以 main 为准（`docs/UX_STANDARD.md` 为其增补）。实现与验证证据见 `docs/VERIFICATION.md`。
- 2026-12-26 task-251：1.21.11 MoveGuardPolicy 线程门控（HEAD unilogin 只在 uth.isServerThread() 的 HANDLE_NOW 调 onLockedMovePacket/cancel；Netty 线程 DEFER 给 vanilla 重调度）修 relock/move race（Invalid move player packet received）；MoveGuardPolicyTest +6（128 tests）；clean jar SHA-256 B980EAE8BE2EC2A2D55B3CD48FF7CA572475FEE0F3C8096622BFF2096051F444（23,865,480 B）；真客户端 stress 3/3 轮 52/0。
- 2026-12-26 follow-up F：1.21.11 `issueChallenge` suppressNextGuide 分支仅 `!clientCompatible` 置 `graceDelivered=true`；`LoginGuiGraceDeliveryTest` +4（132 tests）；clean jar SHA-256 `5462FA330B470E0454C10161F6D7B2D71F34FCCB421B1E89C5594B171C636F1E`（23,865,483 B）；真客户端 `nv_void_main` 52/0（`nv_login_gui_clears_hud` PASS）。
- 2026-12-26 follow-up H：1.21.11 `onLockedMovePacket` 移植 stale-teleport look guard（`MoveGuardPolicy.STALE_TELEPORT_DISTANCE=64` + `shouldAdoptPacketLook`；near-anchor 采用包 look、远距 stale respawn PosRot 用 server 当前 look；task-251 线程门控/task-178 movedEffect 保留）；`RelockStaleLookPolicyTest` +4（136 tests）；clean jar SHA-256 `60D6B5C7F215F5BFBD543B60970A9B2DFC542F07F15DE19D960A29540C759D94`（23,865,851 B）；真客户端 `nv_void_main` 2/2 轮 52/0。
