# UniLogin 分支契约声明 — 1.19.4-Forge

- 分支：`1.19.4-Forge`（orphan 独立分支，无共同历史；从 `1.20.1-Forge` 完成态做文件级 1.19.4 适配）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0；本分支
  `docs/contracts/` 7 文件与 main 该基线逐字节一致，含 `protocol-vectors.json`）
- 体验增补：`docs/UX_STANDARD.md`（`main@d44da74fde5effbe0890b0a8f35d54a1ad8050c0`，SHA-256
  `0b846c6a68a57237c42b7d42eb0cdd1cbe05d06b5dda6acf9033a17e99007612`）——新增
  `protocol.chatReminderDisplay`（默认 `title`）、`protocol.isolationMode`（默认 `lockdown`），恢复
  `protocol.chatReminderIntervalSeconds` 默认 10，新增 4 个提醒 i18n 键并调整 UX 文案/GUI/保护/隔离行为；
  Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变。偏差与验证详见 `docs/VERIFICATION.md`。
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：`unilogin`
- groupId：`io.github.codfish789`
- 基础包：`io.github.codfish789.unilogin`
- API 包：`io.github.codfish789.unilogin.api`
- 协议通道：`unilogin:auth`
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`；传输封套 `[discriminator u8 = messageType] || appFrame`
- 字节码目标：Java 17（class major 61）
- 平台：Minecraft **1.19.4** + Forge **45.2.16**（ForgeGradle 6.0.54 / Gradle wrapper 8.1.1 / `official` 1.19.4 mappings）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.19.4-Forge.jar`（唯一 Universal Jar，
  21,621,410 B，SHA-256 `fef3b8f83ea7e53f3a893a2414eb8384d10a9ecf9bfddbc0318d6533e2eac71e`，随最终代码提交）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 1.19.4 适配偏差：仅平台 API/元数据层面（`getLevel()`、`PoseStack`/`GuiComponent` 客户端渲染、
  `pack_format` 13、Forge 45.2.16 事件签名）；协议字节/Schema/API/配置键默认值不偏离基线。
  1.19.1+ 安全聊天/命令签名按 Forge 45.2.16 真实 API 实现：`ServerChatEvent` 仅取消不改写、
  `CommandEvent` 拦截未认证命令（详见 `docs/VERIFICATION.md` §3.4）。
- 新增/修复：UX_STANDARD 增补（配置 2 键 + 提醒 1 键默认恢复、GUI/提醒/保护/void 行为）；修复聊天命令
  `/login` 第 3 次错密未 KICK(25)/未断开的真实缺陷（与 1.20.4-Forge 同类修复一致，见 `VERIFICATION` §4）。
- 契约偏离：无（除上述 main 已批准的 UX_STANDARD 增补；未自行修改冻结契约）
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）
