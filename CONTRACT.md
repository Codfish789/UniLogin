# UniLogin 分支契约声明 — 1.14.4-Forge

- 分支：`1.14.4-Forge`（**orphan 独立分支**，与 main 及其他分支无共同历史；禁止跨分支 merge/rebase/cherry-pick）。
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c` 的 `docs/contracts/`（Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0，原件逐字节副本在本目录 `docs/contracts/`，`protocol-vectors.json` 一致）。
- 体验增补：`docs/UX_STANDARD.md`（main 最新副本，含 2026-12-25 actionbar 最终口径：大标题常驻彩色渐变、subtitle 仅命令、actionbar 显示 `Time left`/`Attempts left` 每秒更新、10 语种、迟到 ClientSettings 刷新、无 Mod 路径同样生效）。不改变 Protocol 1 线缆字节 / Schema 1 / API 1.0.0 语义。
- 用户 2026-12-25 平台裁决（本分支受限例外）：`void` 必须由**纯数据包 JSON**定义，禁止 Java 注册维度/ModDimension/服务端 World/原版维度或远坐标替代；Minecraft **1.14.4 原生不支持数据包自定义维度**，故本分支 **`void` 未实现**：`protocol.isolationMode` 默认恢复 `lockdown`，显式 `void` 走 Fail-Safe 回退 `lockdown`（启动单条 WARN，无 per-tick 重试/传送/游戏模式切换）。不冒充已支持 void；不保留任何 Java 维度注册或 `data/unilogin` 维度 JSON。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| groupId | `io.github.codfish789` |
| 基础包 | `io.github.codfish789.unilogin` |
| API 包 | `io.github.codfish789.unilogin.api` |
| 协议通道 | `unilogin:auth` |
| 线缆 | `[discriminator u8 = messageType] \|\| appFrame("ULGN" \| u16be 1 \| u8 type \| fields)`；AAD 标签 `unilogin:auth:v1` |
| Minecraft / 加载器 | 1.14.4 / Forge 28.2.30（ForgeGradle 3.0.197、Gradle 4.9 wrapper、MCP snapshot 20191231-1.14.3） |
| 字节码 | Java 8（class major 52） |
| 产物 | `./gradlew clean build` → 唯一 `build/libs/UniLogin-1.0.0-1.14.4-Forge.jar`（Universal，仅对本游戏版本+加载器双端通用；不 shade MC/Forge/Mixin） |
| 许可 | MITNC-1.0（`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文（与 main 相同 SHA-256 `2090F6C6012B88DE074E5C60DE0A0FCD54BCCAE4B6250BE747EBE0E90C9DFB71`） |
| 作者/提交者 | `Codfish789 <codfish@codfish.top>` |
| 文档 | `README.md`、`docs/VERIFICATION.md`（真实证据/偏差/未验证项）、`docs/contracts/*`、`docs/UX_STANDARD.md`、`docs/acceptance/FIRST_BATCH.md` |

## 契约符合性与偏差

- **线缆/协议/Schema/API**：按冻结契约实现；`ProtocolVectorsTest` 3/3、真实专服 raw full 23/23；SQLite WAL、H2 单测；密码/哈希/协议/审计/i18n 全部通过 55 个自动化测试。
- **UX 增补**：AuthMe GUI、眼睛按钮、title/actionbar 最终口径、10 语种 167 key、迟到 ClientSettings 刷新、chat/0 模式、无 Mod 路径、短 guide、单条 logout、成功绿字、chat 第三次错密 KICK25 + disconnect（raw fail3 8/8）。真实 1.14.4 客户端 GUI/ghost 为 UNVERIFIED（见 VERIFICATION）。
- **平台偏差（诚实声明，非契约擅改）**：
  1. Forge 1.14.4-28.2.30 不提供 Mixin 运行时 → 本分支不含 Mixin/refmap；防顶号在 `PlayerLoggedInEvent` 做 `preJoinReject`（同 UUID 重复登录可能先被原版 `PlayerList` 处理，旧会话保留不保证）；**Tab 补全拦截未实现**。
  2. `void` 未实现、默认 `lockdown`、显式 `void` Fail-Safe 回退 lockdown（见上；数据包维度在 1.14.4 不存在，已用真实数据包探针证明）。
  3. SLF4J 强制 1.7.36（运行环境兼容，详见 README/VERIFICATION）；MariaDB 仅 Unix socket 错误路径受影响。
  4. 远程 JDBC、真实 TrueUUID 插件、真实客户端 GUI/语音/渲染等未实机验证项均已列于 VERIFICATION。
- 未修改 main、任务书原文、冻结契约或其他分支/worktree；所有测试使用一次性本地测试账号/数据库，未提交凭据、日志、数据库或构建产物。


## task-249 更新（2026-12-26，当前最终）

- 1.14.4-Forge 锁定 void 客户端冻结补强（P2）：`ClientEvents.FrozenMovementInput extends MovementInput` override `tick(boolean,boolean)` 恒清零 + 锁定时替换 `mc.player.movementInput`（auth/断线恢复 `savedNormalInput`）；保留 `setMotion(0)/look` 不动；协议/Schema/API 不变。新增 `ClientFreezeMovementTest` 2 tests；clean build **69 tests / 20 classes**；jar 27,466,839 B SHA-256 `E5275C759D98608ABC950FF079D229A6E8114FA2883F7EDF3EB7A8AE32EA4CB2`。详见 `docs/VERIFICATION.md` §11。


## task-253 更新（2026-12-26，当前最终）

- 1.14.4-Forge 冻结条件修正（P2 闭环）：1.14.4 默认/仅 lockdown（无 void）；`ClientEvents.enforceVoidMovementLock` 冻结改为仅 `ClientState.interactionLocked()`（移除 void-only `isVoidClient` 门控），lockdown 锁定期间替换 `FrozenMovementInput`（override tick 恒清零）+ 恢复 `savedNormalInput`；look/auth/断线语义不变；协议/Schema/API 不变。`ClientFreezeMovementTest` 2 tests 更新（lockdown 条件 pin）；clean build **69 tests / 20 classes**；jar 27,466,547 B SHA-256 `EE1DB73E265FA974746030C030C5ED70650B611AAB9920A5C309D34A1F80DDF2`。隔离描述更正：1.14.4/1.15.2 无 void，默认 lockdown。详见 `docs/VERIFICATION.md` §12。


## task-255 更新（2026-12-26，当前最终）

- 1.14.4-Forge 冻结真客户端复测修正（stale-client 同步）：T255A 仅换 server jar 时 fg1144 客户端仍旧 ClientEvents（无 FrozenMovementInput）；同步 f0f300b `client/ClientEvents.java` 并重编译后 9 项 freeze **maxDev/endDist 全 0.0**、look 37/-13 保持、`/register`→AUTH、W moved 3.686，**13/13 PASS**；产品代码/jar 不变（HEAD f0f300b / EE1DB73E… / 69 tests），仅 docs 记录。详见 VERIFICATION §13。
