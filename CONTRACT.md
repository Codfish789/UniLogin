# UniLogin 分支契约声明 — 1.16.5-Forge

- 分支：`1.16.5-Forge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）
- 体验增补：`docs/UX_STANDARD.md`（`main@d44da74fde5effbe0890b0a8f35d54a1ad8050c0`）——新增
  `protocol.chatReminderDisplay`（默认 `title`）、`protocol.isolationMode`（默认 `lockdown`），恢复
  `protocol.chatReminderIntervalSeconds` 默认 10，新增提醒 i18n 键并调整 UX 文案/GUI/保护/隔离行为；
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
