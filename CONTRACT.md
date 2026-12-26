# UniLogin 分支契约声明 — 1.20.1-NeoForge

- 分支：`1.20.1-NeoForge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）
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
- 字节码目标：Java 17（class major 61）
- 加载器：NeoForge 47.1.106 for Minecraft 1.20.1（API 包仍为 `net.minecraftforge.*`，沿用其 `SimpleChannel` / 事件总线）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.1-NeoForge.jar`（唯一 Universal Jar）
- 契约副本：`docs/contracts/`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json，文件级复制自 main 基线，未改写）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无
- 统一 UX 标准（2026-12-24 初版 / 2026-12-25 修订）：按 `main` 的 `docs/UX_STANDARD.md`（副本 `docs/UX_STANDARD.md`，参考 `1.20.1-Fabric` task-69/71/73/76）移植；新增配置键 `protocol.chatReminderDisplay`（`title`/`chat`，默认 `title`）与 `protocol.isolationMode`（`void`/`lockdown`，**默认 `void`**，仅 datapack JSON 的 `unilogin:void`，无 Java 维度注册）及 `unilogin:void` 维度数据；actionbar 承载 Time left/Attempts left、subtitle 仅命令、i18n 167 keys；未改协议字节/Schema/API/审计事件。实现与验证见 `docs/VERIFICATION.md` §12–§13。
- task-182（2026-12-26）：MoveGuard 双重加固（`MoveGuardPolicy`：Netty 线程不 cancel/不 teleport，交 vanilla `ensureRunningOnSameThread` 重调度；仅 movedBeyond 锚点才 cancel+snap，未变 PosRot/look-only 交 vanilla；5 个 BlockResync HEAD handler 服务线程 defer）；123 tests / 17 suites；jar 23,964,004 B SHA `41CB4A96…`；raw hardening 28/28 + ux-title 32/32；真 1.20.1 客户端 `/logout`+look UNVERIFIED。
- task-94（2026-12-25）：对齐 Fabric task-82/91 —— 锁定 void 回合过滤/重写其他玩家元数据（player list self-only、Team/Scoreboard/BossBar/chat/join-leave/Tab 头）；`/logout` 主动发 Team/Score 移除、Objective 移除、19 槽 display 清空、viewer CommandBossBar 移除、他人 player list 移除；认证后 resync 恢复；服务端状态不改；无协议/Schema/API 变更。见 `docs/VERIFICATION.md` §14。
- task-232（2026-12-26）：join-time pre-existing metadata pre-clear（`AuthManager.clearClientMetadataBeforeRestore` metadata-only：team remove / score reset+objective remove / display slot null / viewer bossbar remove；auth 两处 resync 入口 clear→player-list→metadata；`MetadataRestoreOrderTest` 2）；125 tests / 18 suites；jar 23,964,524 B SHA `57933098…`；raw hardening 28/28 + ux-title 32/32；真客户端 metapre UNVERIFIED。
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

> 本分支的 `docs/contracts/` 是 main 基线的只读副本；契约语义以 main 为准。实现与验证证据见 `docs/VERIFICATION.md`。
