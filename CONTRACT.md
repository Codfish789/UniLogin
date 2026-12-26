# UniLogin 分支契约声明 — 1.20.2-NeoForge

- 分支：`1.20.2-NeoForge`（orphan 独立分支，无共同历史；不与其他分支 merge/rebase）
- 契约基线：`main` 当前 `docs/contracts/`（Spec 1.0，7 文件文件级 SHA-256 逐一与 main 一致）；增补 main 的 `docs/UX_STANDARD.md`（2026-12-25 最终修订：actionbar + 默认 void + 硬冻结 + 安全过滤，副本与 main 逐字节一致）与 `docs/RETROFIT_CHECKLIST.md`
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`（1.20.2 与 1.20.1/1.20.4 同通道）
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 线缆字节：`wire = [messageType u8] || appFrame`（通道 id `unilogin:auth` 之后直接是 wire，无额外 wrapper/长度前缀/varint 序号；与同版本 `1.20.2-Fabric` / `1.20.2-Forge` 及 1.20.1 三加载器一致）。NeoForge 20.2 的旧式 `SimpleChannel` 会加 varint 消息序号，因此本分支**不注册 NeoForge 通道**，改用原版 `ClientboundCustomPayloadPacket`/`ServerboundCustomPayloadPacket` + 通用/客户端 Mixin 收发（详见 README「网络传输」与 `docs/VERIFICATION.md` §2.3）
- 字节码目标：Java 17（class major 61）
- 加载器：NeoForge **20.2.93** for Minecraft 1.20.2（FML 1.0.16；Mixin 0.8.5 + MixinExtras 0.3.1）。构建：**NeoGradle userdev 7.0.116**（官方 1.20.2 MDK 组合；NeoForge 20.2.93 不提供 ModDevGradle 2.x 所需 `moddev-config.json`/`moddev-bundle`）+ NeoForm `1.20.2-20231019.002635`，Gradle Wrapper 8.14.9。运行时官方 Mojang 名，无 refmap；`mods.toml` 依赖项 `mandatory=true`、`loaderVersion="[1,)"`、`[[mixins]]` 注册两个配置：
  - `unilogin.mixins.json` 通用服务端守卫（3 个）：`ServerGamePacketListenerImplMixin`（锁定态 41 个 C2S handler deny-by-default、移动立即回锚/look-only、pre-void 闸门、迟到 locale）、`ServerLoginPacketListenerImplMixin`（Play 前重复登录拒绝，`core/LoginGuard`）、`ServerCommonPacketListenerImplMixin`（pre-void 出站过滤 + 锁定态其他玩家信息过滤/player list 仅自己 + join/leave 抑制 + `handleCustomPayload` 入站 `unilogin:auth` 分发）；
  - `unilogin.client.mixins.json` 仅客户端（3 个）：`ClientPacketListenerMixin`（入站 `unilogin:auth` 分发）、`MinecraftMixin`/`MultiPlayerGameModeMixin`（本地 ghost/交互封锁）；`ClientBootstrap` 另监听 `MovementInputUpdateEvent` 做本地移动冻结
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.2-NeoForge.jar`（唯一 Universal Jar）
- 契约副本：`docs/contracts/`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json，文件级复制自 main，未改写）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离/增补：UX_STANDARD.md 增补配置（`chatReminderIntervalSeconds`=10、`chatReminderDisplay`=title、`isolationMode`=**void**；缺失/非法→void，显式 `lockdown` 保留）与新界面/提醒行为（actionbar 倒计时+真实 attempts、命令副标题、i18n 10 语种 167 键并集 + lang 10×85 键）、默认 void 硬冻结/look-only、41 项 C2S deny + 8 项 allow、pre-void 出站闸门、锁定态其他玩家信息过滤与认证/登出 resync、`BlockResync`、client-only ghost/移动冻结 Mixin、通用服务端 Tab/防顶号/出站/入站 Mixin、`void` 数据维度；安全审计修复（2026-12-26）：`LivingChangeTargetEvent` 按 target type 安全清除（`BEHAVIOR_TARGET` cancel、`MOB_TARGET` `setNewTarget(null)`）、锁定/重锁时 `clearLockedTargets`（Mob target/Brain ATTACK_TARGET/last-hurt）、认证后恢复目标获取；1.20.2 与 1.20.4 的差异（记分板 `ClientboundSetScorePacket` 参数序/无 ResetScore、无 ContainerSlotStateChanged、`NbtIo.readCompressed(InputStream)`、mods.toml mandatory/javafml 1.x、NeoGradle userdev）与未验证项见 `docs/VERIFICATION.md`
- task-182（2026-12-26）：MoveGuard 双重加固（`MoveGuardPolicy`：Netty 线程不 cancel/不 teleport，交 vanilla `ensureRunningOnSameThread` 重调度；仅 movedBeyond 锚点才 cancel+snap，未变 PosRot/look-only 交 vanilla；5 个 BlockResync HEAD handler 服务线程 defer）；121 tests / 14 suites；jar 23,868,515 B SHA `DF7E2296…`；raw 16/28/10 + full 23/23 + command main 26/26；真 1.20.2 客户端 `/logout`+look UNVERIFIED。
- task-232（2026-12-26）：join-time pre-existing metadata pre-clear（`AuthManager.clearClientMetadataBeforeRestore` metadata-only：team remove / score reset+objective remove / display slot null / viewer bossbar remove；auth 两处 resync 入口 clear→player-list→metadata；`MetadataRestoreOrderTest` 2）；123 tests / 15 suites；jar 23,869,023 B SHA `09C521A1…`；raw 73/69/97 + full + command main；真客户端 metapre UNVERIFIED。
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制、E2E 证据与事件可取消性审计矩阵）

> 本分支的 `docs/contracts/` 是 main 基线的只读副本；契约语义以 main 为准（`docs/UX_STANDARD.md`、`docs/RETROFIT_CHECKLIST.md` 为其增补）。实现与验证证据见 `docs/VERIFICATION.md`。

- follow-up E（2026-12-26）：同源 `graceDelivered`/`nv_login_gui_clears_hud` 缺陷修复（1.20.4 真客户端 49/50 定位 → 本支同代码段确认 → 仅 `!clientCompatible` 置 `graceDelivered=true`；`LoginGuiHudClearTest` 1）；124 tests / 16 suites；jar 23,869,024 B SHA `20B99D24…`；raw 69/97/full/cmd/73 全过；真 1.20.2 客户端 UNVERIFIED；1.20.1 静态核查未发现同缺陷。
