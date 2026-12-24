# UniLogin 分支契约声明 — 1.6.4-Forge

- 分支：`1.6.4-Forge`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0；文件级复制，未 merge）；另遵循 `main` 新增的 [`docs/UX_STANDARD.md`](docs/UX_STANDARD.md)（2026-12-24，`d44da74`）中 1.6.4 可适配的部分，差异见 `docs/VERIFICATION.md`。
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：`unilogin`
- groupId：`io.github.codfish789`
- 基础包：`io.github.codfish789.unilogin`
- API 包：`io.github.codfish789.unilogin.api`
- 协议通道：`unilogin`（1.6.4 专用；不使用 `unilogin:auth`）
- 线缆封套：`wire = [u8 discriminator = messageType] || appFrame`，`appFrame = "ULGN" (4B) || protocolVersion u16be (=1) || messageType u8 || fields`；AAD 标签仍为 `unilogin:auth:v1`（协议域分隔符，见 PROTOCOL.md §5）
- 网络层：`Packet250CustomPayload` / `IPacketHandler`（无 Netty）；`data` 即 `wire`，单包 ≤ 32767 字节
- 身份：无玩家 UUID；内部与数据库主键均以 `username_lower`（`Locale.ROOT` 小写）为准；`accounts.uuid` / `accounts.offline_uuid` 恒为 NULL；`AuthSource` 仅 `OFFLINE` / `UNKNOWN`；不提供 TrueUUID / premium / binduuid / migrate
- API：保留 `UniLoginAPI` 的 UUID 重载并按 API.md §3.3 使用稳定虚拟 UUID（`UUID.nameUUIDFromBytes(("OfflinePlayer:" + lower).getBytes(UTF_8))`）；事件 `playerId == null`
- 字节码目标：**Java 8 运行时兼容；class file major 51**。原因：Forge 1.6.4 / FML 6.4.49 仍随 ASM 4.1，其 `ClassReader` 拒绝 major 52（`Unable to read a class file correctly`）。用 JDK 8 以 `-source 8 -target 8` 编译后，构建把 class 文件 major 统一规范为 51；Java 8+ 可运行。详见 `docs/VERIFICATION.md` §构建工具链。
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`（唯一 Universal Jar；另有不交付的 `build/dev/unilogin-dev.jar`、`build/reobf/unilogin-reobf.jar`）
- 工具链：Gradle 9.5.0 wrapper（Gradle 自身可用新 JDK 运行）+ JDK 8 编译/测试 + 官方 Forge 1.6.4-9.11.1.1345 universal、Minecraft 1.6.4 server、MCP 1.6.4 映射；SpecialSource 1.11.0 反混淆/重混淆；不使用 ForgeGradle / RFG（两者均不支持 1.6.4，见 README）
- 许可：MITNC-1.0（SPDX：`LicenseRef-MITNC-1.0`），根目录 `LICENSE` 原文；jar 内 `META-INF/LICENSE`
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏差：协议/数据库/API 主契约未偏离；1.6.4 能力断代项（无 UUID、无 Netty、无现代事件/title/点击聊天、无强可信正版、无客户端 GUI）与 UX 标准在 1.6.4 的适配/不可行项全部在 `docs/VERIFICATION.md` 的「已知偏差与限制」逐条列明。
- 验证入口：`docs/VERIFICATION.md`

## 实现摘要

（随实现更新；最终内容见 README 与 docs/VERIFICATION.md。）
