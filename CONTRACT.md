# UniLogin 分支契约声明 — 1.16.5-Forge

- 分支：`1.16.5-Forge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）
- 体验增补：`docs/UX_STANDARD.md`（`main@83dac7916630ef435ef5d2523aa704c617ced0c1`；文件 blob
  `2895d87d…` 与 main HEAD 一致，含 2026-12-25 最新要求）——`protocol.chatReminderDisplay`（默认
  `title`）、`protocol.isolationMode`（默认 **`void`**；显式 `lockdown` 为可选旧模式）、
  `protocol.chatReminderIntervalSeconds` 默认 10；actionbar（独立 i18n key，10 语种 167 keys）显示
  倒计时 + 真实剩余次数，subtitle 仅命令提示；`void` 空维度 + SPECTATOR + 完全冻结/回锚 + 禁止离开；
  `/logout` 等重锁及认证恢复时的有状态元数据（Tab/Team/计分板/BossBar/header）隐藏与重同步。
  Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变。
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 字节码目标：Java 8（class major 52）
- Minecraft / 加载器：1.16.5 / Forge 36.2.42（Gradle 7.6.4 wrapper、ForgeGradle 5.1.77、official 1.16.5）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.16.5-Forge.jar`（唯一 Universal Jar）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无（UX 增补项按 `docs/UX_STANDARD.md` 实施；版本适配与验证边界逐条见 `docs/VERIFICATION.md`）
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

## task-179 更新（2026-12-26）

- 修复 `ProtocolCodec.parseAuthResult` 对契约 §3.4 chat 命令主动 OK（action=0/requestId=0/authMethod 1..4）的过度校验：
  放行 proactive OK，GUI request-based 语义不变，其它非法形状仍拒；新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- 当前 clean build：21 classes / **88 tests**；jar `UniLogin-1.0.0-1.16.5-Forge.jar` SHA-256 `43436c38a8066008eac64984832ed088a5960d58141ba3b901552c590a4e7a7b`。
- raw：full 23/23 PASS；command main 26/26 PASS；registered-reconnect 5/5 PASS（`rt-reconnect-leak.js --port 25590`）。真 Forge 客户端未复测（UNVERIFIED；根因/修法与 1.13.2/1.20.6-Forge 真客户端实证同构）。
- 详见 `docs/VERIFICATION.md` 的 task-179 节。
- 2026-12-26 task-197：ForgeLoginGuard.freezeVoidMovement 仅 IsolationPolicy.movedBeyond(packetPos, anchor, 1e-4) 为真才 server.execute defer + teleport（未变 PosRot/look-only 交 vanilla）；新增 IsolationPolicy.VOID_MOVE_EPSILON/movedBeyond、MoveGuardPolicy、MoveGuardPolicyTest（+4；81 tests）；clean jar SHA-256 $(System.Collections.Hashtable.sha)。

## task-206 更新（2026-12-26）
- reauth 状态机修复（task-204 ADDENDUM15）：`onChallenge` 在 AUTHENTICATED 收到新 Challenge（/logout、/unregister）一律进入 CHALLENGE_READY（INCOMPATIBLE 除外），`interactionLocked()` 恢复 true；`onOpenGui` 改用 `canOpenGui()`，reauth 后 `/login gui` 重新允许；`onModeState` 保留 AUTHENTICATED/INCOMPATIBLE 守卫（reauth 先经 onChallenge，故不再阻塞 CHAT_MODE/GUI_OPEN）；helloSent/pendingId 语义保留。新增 `ReauthStateMachineTest`（7 tests）。
- clean build：21 classes / **88 tests**；jar SHA-256 `43436c38a8066008eac64984832ed088a5960d58141ba3b901552c590a4e7a7b`；raw：full **23/23 PASS**；command main **26/26 PASS**。真客户端未复测 → UNVERIFIED（详见 docs/VERIFICATION.md task-206 节）。
- 2026-12-26 task-230：restore 前置 metadata-only clearClientMetadata（team/objective/scores/display/bossbar removal，不动 player list/Tab/server/bypass）；onLoggedIn 改 ClientResetPolicy.shouldResetOnJoin 门控、onLoggedOut 仍无条件 reset、tick stale reset 仅 getConnection()==null；MetadataRestoreOrderTest+3、ClientLoginResetOrderTest+4（95 tests）；clean jar SHA-256 $(System.Collections.Hashtable.sha)。
- 2026-12-26 task-240：1.16.5 clearReminderTitle 由 STitlePacket.Type.CLEAR 改 Type.RESET + 空 ACTIONBAR（清 GuiIngame.title/subtitle 字段）；TitleClearPacketTest +2（97 tests）；clean jar SHA-256 1BC959A25278C2310D74A2F6B4724709FD10EB258D0A81C0428D442D8A7F1C51；1.17.1 无代码变更（formal 3EBC2225… 仍待真客户端复测）。
