# UniLogin 分支契约声明 — 1.20.6-NeoForge

- 分支：`1.20.6-NeoForge`（orphan 独立分支，无共同历史；不与其他分支 merge/rebase）
- 契约基线：`main` 当前 `docs/contracts/`（Spec 1.0，7 文件文件级 SHA-256 逐一与 main 一致）；增补 main 的 `docs/UX_STANDARD.md`（actionbar + 默认 void + 硬冻结 + 安全过滤）与 `docs/RETROFIT_CHECKLIST.md`（副本与 main 逐字节一致）
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`（1.20.6 与 1.20.1/1.20.2/1.20.4 同通道）
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 线缆字节：`wire = [messageType u8] || appFrame`（通道 id `unilogin:auth` 之后直接是 wire，无额外 wrapper/长度前缀/varint 序号；与同版本 1.20.6 Fabric/Forge 及 1.20.1–1.20.4 同版本系的应用层字节一致）。1.20.6 NeoForge 使用新 payload API：`RegisterPayloadHandlersEvent` → `PayloadRegistrar.playBidirectional`（optional, play, version "1"），`StreamCodec<RegistryFriendlyByteBuf, UniLoginPayload>` 直接写 `wire` 字节；入站由 NeoForge 解包后进入 `NetworkHandler.handle`（主线程）
- **平台约束（实测，必须如实记录）**：NeoForge 20.6 的 payload 通道守卫禁止向未完成 configuration 阶段协商的客户端（原版/raw/其他加载器客户端）发送任何 modded payload——`PacketDistributor.sendToPlayer` 与直接 `ClientboundCustomPayloadPacket` 均抛 `UnsupportedOperationException: Payload {} may not be sent to the client!`。因此 raw/vanilla/其他加载器客户端**仅走原版聊天命令 + title/actionbar 路径**（`/register`、`/login` 等全部功能与保护可用）；`unilogin:auth` 的 Challenge/ClientHello/ModeState/OpenGui/AuthSubmit/AuthResult 协议路径与客户端 GUI 仅对**完整 NeoForge 客户端**（完成 config 协商）可用。本分支未用真实 1.20.6 客户端实机验证该协议路径（UNVERIFIED；与 1.21.1-NeoForge 分支同结论）。线缆/协议实现本身与 1.20.4 相同（编译级）
- 字节码目标：Java 21（class major 65）
- 加载器：NeoForge **20.6.144** for Minecraft 1.20.6（FML 3.0.45；Mixin 0.8.5 + MixinExtras 0.4.1）。构建：**ModDevGradle 2.0.151**（`id 'net.neoforged.moddev'`；NeoForge 20.6.144 提供 `moddev-config.json` spec 2）+ NeoForm `1.20.6-20240627.102356`，Gradle Wrapper 8.14.9；官方 Mojang 名，无 refmap；元数据文件为 **`META-INF/neoforge.mods.toml`**（NeoForge 20.5+ 改名），`loaderVersion="[3,)"`、`versionRange="[20.6.0,20.7)"`、`type="required"`、`[[mixins]]` 两个配置；`compatibilityLevel: JAVA_21`；`pack.mcmeta` `pack_format: 34`
- Mixin 配置：
  - `unilogin.mixins.json` 通用（3 个）：`ServerGamePacketListenerImplMixin`（锁定态 42 个 C2S handler deny-by-default（1.20.6：含 `handleDebugSampleSubscription`；tag query 包名 `ServerboundEntityTagQueryPacket`/`ServerboundBlockEntityTagQueryPacket`；`ServerboundPingRequestPacket` 位于 `network.protocol.ping`）、移动立即回锚/look-only、pre-void 闸门、迟到 locale）、`ServerLoginPacketListenerImplMixin`（Play 前重复登录拒绝，`core/LoginGuard`）、`ServerCommonPacketListenerImplMixin`（pre-void 出站过滤 + 锁定态其他玩家信息过滤/player list 仅自己 + join/leave 抑制 + 出站守卫）；
  - `unilogin.client.mixins.json` 仅客户端（2 个）：`MinecraftMixin`/`MultiPlayerGameModeMixin`（本地 ghost/交互封锁）；`ClientBootstrap` 另监听 `MovementInputUpdateEvent` 做本地移动冻结（1.20.6 仍为该事件，在 `LocalPlayer.aiStep` 的 Input 更新之后）。客户端 `ClientPacketListenerMixin` 为 20.2 时代入站路径遗留，20.6 的 payload 入站由 NeoForge handler 处理（该 mixin 的 20.6 兼容性未实机验证，见 VERIFICATION §10）
- 构建：`./gradlew build` → `build/libs/UniLogin-1.0.0-1.20.6-NeoForge.jar`（唯一 Universal Jar）
- 契约副本：`docs/contracts/`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json，文件级复制自 main，未改写）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 &lt;codfish@codfish.top&gt;
- 契约偏离/增补：UX_STANDARD.md 增补配置（`chatReminderIntervalSeconds`=10、`chatReminderDisplay`=title、`isolationMode`=**void**、`protection.mobTargetImmunity`=true）与新界面/提醒行为（actionbar 倒计时+真实 attempts、命令副标题、167 键并集 i18n + 10×85 lang）、默认 void 硬冻结/look-only、42 项 C2S deny + 8 项 allow、pre-void 出站闸门、锁定态其他玩家信息过滤与认证/登出 resync、`BlockResync`、client-only ghost/移动冻结、`void` 数据维度；**task-139/143**：`IsolationPolicy.safeAnchorY` 锚点落地（join/relock/void 返回锚点；`AnchorLandingPolicyTest`）、`mobTargetImmunity` 门控 + 每 8 tick locked target 清扫 + NeutralMob/ANGRY_AT，`ClientResetPolicy`（JOIN 条件 reset / 断线重连 hello reset，`ClientResetPolicyTest`）；**安全审计（2026-12-26）**：`LivingChangeTargetEvent` 按 target type 安全清除（BEHAVIOR_TARGET cancel / MOB_TARGET `setNewTarget(null)`）、`clearLockedTargets`；1.20.6 API 适配（TickEvent 拆分 / ItemEntityPickupEvent / CanPlayerSleepEvent / 包改名与 DebugSample deny / neoforge.mods.toml / Java 21 / 新 payload API）；1.20.6 平台对非协商客户端的 payload 限制见上；**task-167 P0 热修**：`MoveGuardPolicy`（move guard 仅在 server thread cancel/snap；Netty 线程返回让 vanilla `ensureRunningOnSameThread` 重调度）、`issueChallenge` 的 `graceDelivered` 仅对 no-hello 置位（修复 `/login gui` 清 HUD 后 title 重发）；clean build 121 tests / 15 suites，jar 23,871,525 B SHA `391CFA7B…`；真实 1.20.6 NeoForge 客户端 `nv_void_main` 50/50 PASS；未验证项见 `docs/VERIFICATION.md`
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制、E2E 证据、事件可取消性审计矩阵）

> 本分支的 `docs/contracts/` 是 main 基线的只读副本；契约语义以 main 为准（`docs/UX_STANDARD.md`、`docs/RETROFIT_CHECKLIST.md` 为其增补）。实现与验证证据见 `docs/VERIFICATION.md`。

- task-232（2026-12-26）：join-time pre-existing metadata pre-clear（`AuthManager.clearClientMetadataBeforeRestore` metadata-only：team remove / score reset+objective remove / display slot null / viewer bossbar remove；auth 两处 resync 入口 clear→player-list→metadata；`MetadataRestoreOrderTest` 2）；123 tests / 16 suites；jar 23,872,003 B SHA `4C2E7743…`；raw 73/69/97；真客户端 metapre UNVERIFIED。

- task-243（2026-12-26，client-e2e 真客户端）：1.20.6-NeoForge 真客户端 **90/90 PASS**（metapre 20/20 + meta 20/20 + main 50/50）—— task-232 metadata pre-clear 真客户端闭合，无 join-time leak、register 不断线、恢复/清/复全过；1.20.1/1.20.2/1.20.4 真客户端仍 UNVERIFIED。
