# UniLogin 分支契约声明 — 1.20.1-Forge

- 分支：`1.20.1-Forge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）
- 体验增补：`docs/UX_STANDARD.md`（main 最新 2026-12-25 统一标准；原样副本 SHA-256
  `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`）——
  `protocol.chatReminderDisplay` 默认 `title`、`protocol.isolationMode` **默认 `void`**（显式 `lockdown` 保留，
  非法回退 `void`+WARN）、`chatReminderIntervalSeconds` 默认 10；10 语种 167 键（新增
  `unilogin.reminder.actionbar`，subtitle 仅命令）；倒计时+真实剩余次数移至 actionbar，迟到 ClientSettings
  整组刷新；默认 void 的 SPECTATOR 移动完全冻结（服务端即时回锚+每 tick+客户端输入锁，look-only 允许）；
  `unilogin:void` 仅为 datapack JSON 维度（无 Java 注册/原版维度替代）；锁定玩家 C2S 最小 allow-list +
  全部移动/交互/创造/查询/spectate 包拒绝 + join→void 前 outbound 世界数据过滤（0 泄漏）；task-93 补齐锁定
  void 期间其他玩家信息过滤/缓冲/认证恢复，以及 `/logout` 时**主动清除客户端已收到的 Team/Scoreboard/
  BossBar**（team remove、score/objective remove、19 槽 display clear、可见命令 BossBar remove；不改 server
  状态，认证后全量 resync；清除包 bypass 锁定过滤；初始 locked 仍无 meta；反复 logout/login 成立）。
  Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变。偏差与验证详见 `docs/VERIFICATION.md` §14。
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
- 字节码目标：Java 17（class major 61）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.1-Forge.jar`（唯一 Universal Jar）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无（如有，必须逐条列出 lead 批准的修订编号与影响；未批准偏离禁止合入）
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

## task-179 更新（2026-12-26）

- 修复 `ProtocolCodec.parseAuthResult` 对契约 §3.4 chat 命令主动 OK（action=0/requestId=0/authMethod 1..4）的过度校验：
  放行 proactive OK，GUI request-based 语义不变，其它非法形状仍拒；新增 `ChatAuthResultAcceptanceTest`（4 tests）。
- 当前 clean build：16 classes / **65 tests**；jar `UniLogin-1.0.0-1.20.1-Forge.jar` SHA-256 `86b40ce46d72aba835ac6c7a73ffc08c7d8f1a3fcdd2d118401e821666ca86f9`。
- raw：cross-e2e full 23/23 PASS；command main 26/26 PASS；`impl-forge3\raw43.js`（-ConfigSource void.json）22 项：18 PASS / 4 FAIL（同上 4 项旧 title/reconnect-rescue 期望漂移；reconnect_login_* 关键步骤 PASS；与 task-179 无关）。真 Forge 客户端未复测（UNVERIFIED；根因/修法与 1.13.2/1.20.6-Forge 真客户端实证同构）。
- 详见 `docs/VERIFICATION.md` 的 task-179 节。


## task-199 / task-202 / task-210 / task-213 更新（2026-12-26）

- task-199：MoveGuard A+P2 线程修复（`MoveGuardPolicy`/`unilogin$onServerThread`/resync `server.execute`）——协议/Schema/API 不变，移动硬冻结与 look-only 语义不变。
- task-202：`ClientState` reauth 状态机（AUTHENTICATED + 新 Challenge → CHALLENGE_READY；canOpenGui/onOpenGui；helloSent=false auth 后设计不变）——线缆/协议/API 不变。
- task-210：new/old jar 均存在的 early-join `void isolation unavailable` benign WARN 根因分析（仅 docs，无代码改动）。
- **task-213（当前最终）**：1.20.1-Forge metadata restore 重复 ADD 修复——`MetadataRestorePolicy`（metadata 不 buffer replay；CLEAR_EXISTING → SEND_CURRENT_STATE）+ Mixin metadata 不 capture + `onAuthInfoResync` 跳过 metadata + `resyncMetadataAfterAuth` 先 `clearMetadataForLocked` 再发当前 team/objective/display/bossbar；**Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变**，locked 隐藏/auth 恢复/logout 清/login 复语义不变。当前 clean build **80 tests / 20 classes**；jar 21,648,481 B，SHA-256 `296920EA08BE751BE90A8C52BC23C96670277F50A9240E108AE35972047E9D19`。详见 `docs/VERIFICATION.md` §19。


## vanilla UI 风格 v2 pilot 更新（2026-12-27，当前最终）

- 1.20.1-Forge 按用户确认的原版风示例重做视觉层（不改协议/Schema/API/认证/安全逻辑）：原版 dirt 背景、白 1x 非粗标题、原版 EditBox/灰 Button/眼睛按钮、底部 Time left·Attempts 状态行（灰标签/金数字）、次按钮 `font.width+16` 实测（158:78）；HUD 标题单色 gold #FFAA00 bold、subtitle/actionbar 非粗 legacy 色板；Chat 回原版 `&8[&bUniLogin&8]&r ` 前缀+legacy 色板+en/zh 六样例（error 含 attempts）；v1 深色/aurora 已 revert（0df867c），不在本分支。
- 代码 HEAD `d022b0a3352a6e3c8bed83f4b904a0e32d082e7e`；clean build **90 tests / 22 classes**；jar 21,651,468 B SHA-256 `792A62F429AD602DADEBD20D9320485F43A18493B84E0D75824DB9EE08468B62`；raw full 23/23 + command main 26/26 + fail3 8/8 PASS；真客户端截图见 `docs/VERIFICATION.md` §20（待回填/UNVERIFIED-pending）。
