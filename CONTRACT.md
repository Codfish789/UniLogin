# UniLogin 分支契约声明 — 1.21.1-Forge

- 分支：`1.21.1-Forge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）
- 体验增补：`docs/UX_STANDARD.md`（main 最新 2026-12-25 统一标准，原样副本 SHA-256
  `274a229fe500358704e8b6917c0b02c9885f11f512bce395c4d2ff14114611ad`）——
  `protocol.chatReminderDisplay` 默认 `title`、`protocol.isolationMode` **默认 `void`**（显式 `lockdown` 保留，
  缺失/非法→`void`+WARN）、`chatReminderIntervalSeconds` 默认 10；10 语种 167 键（新增
  `unilogin.reminder.actionbar`，subtitle 仅命令）；倒计时与真实剩余次数移至 actionbar，迟到 ClientSettings
  整组刷新；默认 void 的 SPECTATOR 移动完全冻结（服务端即时回锚+每 tick+客户端输入锁，允许环顾）；
  `unilogin:void` 仅 datapack JSON 维度（无 Java 注册/原版维度替代）；锁定玩家 C2S allow-list/deny、
  pre-void outbound 过滤与早期会话（0 overworld chunk/spawn/position 泄漏）、其他玩家 player_info/Team/
  Scoreboard/BossBar 隐藏与认证恢复/logout 再隐、防同名/大小写重复登录（旧会话保留）、配置别名启动后注册；
  task-93 进一步在 `/logout` 重锁时**主动清除客户端已显示的 Team/Scoreboard/BossBar**（team remove、
  reset_score+objective remove、19 DisplaySlot clear、可见命令 BossBar remove；不改 server viewers 状态；
  clear 包 bypass 过滤且不缓冲），认证后除缓冲重放+玩家列表外全量 resync 当前 Team/Scoreboard/BossBar；
  反复 logout/login 成立。Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变。偏差与验证详见 `docs/VERIFICATION.md` §9。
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
- 字节码目标：Java 21（class major 65）
- Minecraft / 加载器：1.21.1 / Forge 52.1.22（ForgeGradle 7，official 1.21.1 mappings，Gradle 9.3.1 wrapper）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.21.1-Forge.jar`（唯一 Universal Jar）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无（如有，必须逐条列出 lead 批准的修订编号与影响；未批准偏离禁止合入）
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）


- 2026-12-26 task-184：`Network.register()` 改为 `.networkProtocolVersion(Protocol.VERSION).optional()`；`ProtocolCodec.parseAuthResult` 放行主动 OK `rid=0/action=0/code=OK/authMethod1..4`，新增 `ClientViewPolicy.authResultAccepted` 并接入 `ClientState.onAuthResult`；`NetworkChannelOrderTest` + `ChatAuthResultAcceptanceTest`（44 tests）；clean jar SHA-256 `12ACB33467537DC13BAE5B1AC8240ACEDE7B29B8AAD91677BBA7FDEAC5DF8C64`。

- 2026-12-26 task-198（MoveGuard A，sec-auditor task-194）：新增 `core/isolation/MoveGuardPolicy` + `MoveGuardPolicyTest` 3 tests；`ForgeIsolationGuard.handleLockedMove` 在 Netty 线程（`!player.getServer().isSameThread()`）只 return（不 cancel/teleport/改状态），vanilla `ensureRunningOnSameThread` 重派到 server 线程后再 cancel+snap。**当前最终产物：21,645,582 B，SHA-256 `16840fe58a10cc9841e6e914bdf5669a742e5b8ceb48a12b1efc1c7f8c19b596`，47 tests / 13 类 PASS**（JDK21 / Gradle 9.3.1，clean build 55s）；raw 关键回归 raw93 有状态元数据 **8/8**、raw69 **28/28**、full **23/23**、command main **26/26**。

- 2026-12-26 **task-205（当前最终）**：1.21.1-Forge metadata restore 重复 ADD 修复——`MetadataRestorePolicy`（metadata 不 buffer replay；restore 先 CLEAR_EXISTING 后 SEND_CURRENT_STATE）+ mixin metadata 不 capture + onAuthInfoResync 跳过 buffered metadata + `resyncMetadataAfterAuth` 先 `clearMetadataForLocked(p)` 再 create/update；`MetadataRestorePolicyTest` 3 tests（含源码静态序 pin）。**当前最终产物：21,646,964 B，SHA-256 `001df916de2c3219fff8e3eaa102bfa818a35d52509388353dc5b4eeef8107e7`，50 tests / 14 类 PASS**；raw92 8/raw69 28/full23/command26；真客户端 meta 15/15 + metapre 15/15 + gui 4/4。
