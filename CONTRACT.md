# UniLogin 分支契约声明 — 1.20.1-Forge

- 分支：`1.20.1-Forge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）
- 体验增补：`docs/UX_STANDARD.md`（main 最新 2026-12-25 统一标准，`main@02e2c49`；原样副本 SHA-256
  `4f90aa80a5ba2f716102c50ba8e5b8e12609d48e25dbd68401d7bd9ccfa65ef0`）——
  `protocol.chatReminderDisplay` 默认 `title`、`protocol.isolationMode` **默认 `void`**（显式 `lockdown` 保留，
  非法回退 `void`+WARN）、`chatReminderIntervalSeconds` 默认 10；10 语种 167 键（新增
  `unilogin.reminder.actionbar`，subtitle 仅命令）；倒计时+真实剩余次数移至 actionbar，迟到 ClientSettings
  整组刷新；默认 void 的 SPECTATOR 移动完全冻结（服务端即时回锚+每 tick+客户端输入锁，look-only 允许）；
  `unilogin:void` 仅为 datapack JSON 维度（无 Java 注册/原版维度替代）；锁定玩家 C2S 最小 allow-list +
  全部移动/交互/创造/查询/spectate 包拒绝 + join→void 前 outbound 世界数据过滤（0 泄漏）。
  Protocol 1 线缆字节、Schema 1、API 1.0.0 语义不变。偏差与验证详见 `docs/VERIFICATION.md` §13。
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
