# UniLogin 分支契约声明 — 1.20.4-Forge

- 分支：`1.20.4-Forge`（orphan 独立分支，无共同历史；由 `main` 的文档与 1.21.1/1.20.1-Forge 源码文件级适配）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）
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
- 线缆封套：`[messageType u8 discriminator] || appFrame("ULGN" | protocol u16be=1 | messageType u8 | fields)`；
  承载于 Forge 49 的 `EventNetworkChannel`（`ChannelBuilder.named(unilogin:auth).optional()`），
  无额外 wrapper/长度前缀，与同 MC 版本 Fabric/NeoForge 1.20.4 的 payload body 逐字节一致
- 字节码目标：Java 17（class major 61）
- Minecraft / 加载器：1.20.4 / Forge 49.2.13（ForgeGradle 6.0.54，official 1.20.4 mappings，Gradle 8.8 wrapper）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.4-Forge.jar`（唯一 Universal Jar）
- 许可证：MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 &lt;codfish@codfish.top&gt;
- 契约偏离：无（如有，必须逐条列出 lead 批准的修订编号与影响；未批准偏离禁止合入）
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

## 与冻结基线的已知增补/差异（均来自 UX_STANDARD，非契约修订）

1. 新增 `protocol.chatReminderDisplay`（默认 `title`）、`protocol.isolationMode`（默认 `lockdown`）；
   `protocol.chatReminderIntervalSeconds` 默认恢复为 10（0–300，0 仅关闭周期提醒）。
2. 新增 4 个 i18n 键（`unilogin.reminder.title.{register,login}` / `unilogin.reminder.subtitle.{register,login}`），
   10 语种 166 键齐平；部分 UX 文案按标准调整。
3. 新增两个客户端 Mixin（`MinecraftMixin`、`MultiPlayerGameModeMixin`，仅客户端）做本地交互封锁与弹窗守卫；
   服务端保留取消 + 方块/背包 resync 纵深。Mixin 配置拆分 `"server"` / `"client"` 列表。
4. `void` 隔离模式新增纯数据空维度资源 `data/unilogin/dimension/void.json` +
   `data/unilogin/dimension_type/void.json`。
5. 1.20.4 特有的工具链适配：ForgeGradle 6.0.54 + Gradle 8.8（8.1.1 在 1.20.4 MCP 的
   `ExecuteFunction` 阶段触发 `ProjectScopeServices has been closed`，见 `docs/VERIFICATION.md`）；
   Forge 49 使用 `ChannelBuilder`/`EventNetworkChannel`/`CustomPayloadEvent`（非 1.20.1 的 `SimpleChannel`）。
