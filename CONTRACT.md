# UniLogin 分支契约声明 — 1.18.2-Forge

- 分支：`1.18.2-Forge`（独立 orphan 分支，无共同历史；由 `1.20.1-Forge` 基线文件级适配，无 merge/rebase）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0，原样副本）
- 体验增补：`docs/UX_STANDARD.md`（`main@d44da74fde5effbe0890b0a8f35d54a1ad8050c0`）——新增
  `protocol.chatReminderDisplay`（默认 `title`）、`protocol.isolationMode`（默认 `lockdown`），恢复
  `protocol.chatReminderIntervalSeconds` 默认 10，新增 4 个提醒 i18n 键并调整 UX 文案/GUI/保护/隔离行为；
  Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变。偏差与验证详见 `docs/VERIFICATION.md`。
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
- Minecraft / 加载器：1.18.2 / Forge 40.2.34（ForgeGradle 6.0.54、Gradle wrapper 8.1.1、official 1.18.2 映射）
- 字节码目标：Java 17（class major 61）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.18.2-Forge.jar`（唯一 Universal Jar）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无（仅落实 `docs/UX_STANDARD.md` 增补；冻结基线 `docs/contracts/` 原样保留）
- 1.18.2 版本适配：1.18.2 无 1.19+ 安全聊天签名体系，聊天/命令拦截按真实 `ServerChatEvent`/
  `CommandEvent` 语义实现；GUI 使用 1.18.2 `PoseStack`/`Component`/`Button` API；事件、反射与
  Mixin 目标按 1.18.2 official 映射适配（详见 `docs/VERIFICATION.md` §3）
- 验证入口：`docs/VERIFICATION.md`（真实构建、51 个自动化测试、真实 1.18.2 dedicated server ＋ raw
  E2E 证据、未验证项与限制）
