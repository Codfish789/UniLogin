# UniLogin 分支契约声明 — 1.13.2-Forge

- 分支：`1.13.2-Forge`（**orphan 独立分支**，与 main 及其他分支无共同历史；禁止跨分支 merge/rebase/cherry-pick）。
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c` 的 `docs/contracts/`（Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0，原件逐字节副本在本目录 `docs/contracts/`，`protocol-vectors.json` 一致）。
- 体验增补：`docs/UX_STANDARD.md`（main 最新副本，逐字节一致；含 2026-12-25 actionbar 最终口径：大标题常驻彩色渐变、subtitle 仅命令、actionbar 显示 `Time left`/`Attempts left` 每秒更新、10 语种、迟到 ClientSettings 刷新、无 Mod 路径同样生效）。不改变 Protocol 1 线缆字节 / Schema / API。
- 用户 2026-12-25 平台裁决（本分支受限例外）：`void` 必须由**纯数据包 JSON**定义，禁止 Java 注册维度/ModDimension/服务端 World/原版维度或远坐标替代；Minecraft **1.13.2 原生不支持数据包自定义维度**（只有 1.16.2+ 才有 `data/<ns>/dimension` 加载；1.13.2 仅有 ModDimension/Java API），故本分支 **`void` 未实现**：`protocol.isolationMode` 默认 `lockdown`；显式 `void` 启动时仅输出**一条** WARN 并 fail-safe 回退 lockdown（不重试、不每 tick 切换）；`ForgeBridge.supportsVoidIsolation()==false`；不含 `VoidDimension`/Java 维度/原版维度/远坐标等效/`data/unilogin` 维度 JSON。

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
| Minecraft / 加载器 | 1.13.2 / Forge 25.0.223（ForgeGradle 3.0.169、Gradle 4.9 wrapper、MCP snapshot 20190530-1.13.2、JDK 8） |
| 字节码 | Java 8（class major 52） |
| 产物 | `./gradlew clean build` → 唯一 `build/libs/UniLogin-1.0.0-1.13.2-Forge.jar`（Universal，仅对本游戏版本+加载器双端通用；不 shade MC/Forge/Mixin） |
| 许可 | MITNC-1.0（`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文（与 main 相同 SHA-256 `2090F6C6012B88DE074E5C60DE0A0FCD54BCCAE4B6250BE747EBE0E90C9DFB71`） |
| 作者/提交者 | `Codfish789 <codfish@codfish.top>` |
| 文档 | `README.md`、`docs/VERIFICATION.md`（真实证据/偏差/未验证项）、`docs/contracts/*`、`docs/UX_STANDARD.md`、`docs/acceptance/FIRST_BATCH.md` |

## 契约符合性与偏差

- **线缆/协议/Schema/API**：按冻结契约实现；`ProtocolVectorsTest` 全过、真实 1.13.2-Forge 25.0.223 专服 raw 393 E2E：raw full **23/23**、command main **26/26**、fail3 **8/8**、meta/dup、protect/mob-target、reminder/i18n、void fallback（详见 VERIFICATION）。SQLite WAL、H2 单测；自动化测试 **57** 个全部 PASSED。
- **UX 增补**：AuthMe GUI（按 1.13.2 `GuiScreen`/`GuiTextField` 重写）、每密码框独立 20×20 代码绘制眼睛按钮、title/subtitle + 原生 `SPacketTitle.Type.ACTIONBAR` 每秒倒计时与尝试次数、10 语种 167 key、迟到 ClientSettings 刷新、chat/interval=0 模式、无 Mod 路径、短 guide、单条 logout、成功绿字、chat 第三次错密 KICK25 + disconnect。**真实 1.13.2 客户端 GUI/渲染/reconnect 为 UNVERIFIED**（无真实 1.13.2 客户端实机；服务端 raw 重连/GUI 协议流程已实测；`ClientStateResetTest` 证明 reset 不变量）。
- **平台偏差（诚实声明，非契约擅改）**：
  1. **无 Mixin 运行时**：Forge 1.13.2-25.0.223 不带 SpongePowered Mixin；本分支无 Mixin 类/配置/refmap。安全改用纯 Forge/Netty 机制：入站 C2S allowlist/deny + 出站锁定元数据隐私守卫（`UniLoginChannelGuard`，安装在该玩家 channel 的 `packet_handler` 前 / `encoder` 后）；防顶号用 `UniLoginPlayerList extends DedicatedPlayerList` 覆写 `canPlayerLogin`（官方 `MinecraftServer#setPlayerList` 安装，早于 vanilla duplicate 踢旧）；Tab 补全由入站守卫整包拒绝。
  2. **`void` 未实现**、默认 `lockdown`、显式 `void` 单条 WARN + fail-safe lockdown（见上；1.13.2 无数据包维度机制，未使用 Java 维度/原版维度/远坐标）。
  3. **锁定元数据隐私为 lockdown 例外实现**：按 task-118/RETROFIT_CHECKLIST 与 lead 口径，在 1.13.2（无 void）对锁定玩家隐藏其他玩家 Tab/Team/Scoreboard/display/BossBar/header-footer、他人聊天、join/leave/死亡消息；认证后从真实服务端状态恢复；`/logout`、`/unregister` 主动清除；`/login` 再恢复；`/logout` 清除用 `listSyncBypass` 放行窗口。
  4. 安全/稳定性审计：**禁止对非 @Cancelable 事件调用 setCanceled**（1.8.9 真客户端 P0）——1.13.2 全部 `setCanceled` 调用点已按 `javap`/反射 `@Cancelable` 实测矩阵审计（`LivingSetAttackTargetEvent`、`PlayerContainerEvent.Open`、`PlayerSleepInBedEvent`、`PlayerInteractEvent` 基类/Empty 子类为不可取消，改正确方式：清 AI target/revenge/attackingPlayer、关闭容器、setResult、仅 setCancellationResult；客户端 `safeCancel` 防崩）。矩阵见 VERIFICATION。
  5. SLF4J 强制 1.7.36（1.13.2 Forge 运行环境带 log4j-slf4j18-impl、无 slf4j-api，与 1.14.4 同类处理，详见 README/VERIFICATION）；MariaDB 仅 Unix socket 错误路径受影响。
  6. 远程 JDBC、真实 TrueUUID 插件、真实客户端 GUI/语音/渲染等未实机验证项均已列于 VERIFICATION；所有测试使用一次性本地测试账号/数据库，未提交凭据、日志、数据库或构建产物。
- 未修改 main、任务书原文、冻结契约或其他分支/worktree（只读参考除外；1.14.4-Forge 的 setCanceled 同类问题已另行向 lead 报告/按 lead 指示 hotfix）。
