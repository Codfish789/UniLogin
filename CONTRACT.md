# UniLogin 分支契约声明 — 1.20.4-NeoForge

- 分支：`1.20.4-NeoForge`（orphan 独立分支，无共同历史；不与其他分支 merge/rebase）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`，`docs/contracts/`（Spec 1.0）；增补 `main` 的 `docs/UX_STANDARD.md`（post-preview UX 标准）
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`（`1.6.4` 为 `unilogin`）
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 线缆字节：`wire = [messageType u8] || appFrame`（通道 id `unilogin:auth` 之后直接是 wire，无额外 wrapper/长度前缀；与同版本 `1.20.4-Fabric` / `1.20.4-Forge` 一致）
- 字节码目标：Java 17（class major 61）
- 加载器：NeoForge 20.4.253 for Minecraft 1.20.4（ModDevGradle 2.0.151；`RegisterPayloadHandlerEvent` / `IPayloadRegistrar`（`versioned`/`optional`/`play`）/ `CustomPacketPayload`（`FriendlyByteBuf`）/ `PlayPayloadContext`；旧一代事件总线 `net.neoforged.*`；Mixin 通过 `META-INF/mods.toml` `[[mixins]]` + sponge-mixin 0.13.4+mixin 0.8.5，`compileOnly` 不打包）：`unilogin.mixins.json` 通用服务端守卫（锁定态 Tab 抑制 + Play 前重复登录拒绝；`core/LoginGuard`）与 `unilogin.client.mixins.json` 仅客户端 ghost 封锁（`MinecraftMixin`/`MultiPlayerGameModeMixin`）；运行时官方 Mojang 名，无 refmap；`JAVA_17`）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.4-NeoForge.jar`（唯一 Universal Jar）
- 契约副本：`docs/contracts/`（CONTRACT/PROTOCOL/SCHEMA/API/RUNTIME/I18N_KEYS/protocol-vectors.json，文件级复制自 main 基线，未改写）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离/增补：UX_STANDARD.md 增补配置（`chatReminderIntervalSeconds`=10、`chatReminderDisplay`=title、`isolationMode`=lockdown）与新界面/提醒行为、client-only ghost Mixin、通用服务端 Tab/防顶号 Mixin、`void` 数据维度；NeoForge 20.4 网络协商/adhoc 行为（optional play payload；`minecraft:register` adhoc；Fabric `c:register`/Forge channel 不被 20.4 识别为协商）与未验证项见 `docs/VERIFICATION.md`
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

> 本分支的 `docs/contracts/` 是 main 基线的只读副本；契约语义以 main 为准（`docs/UX_STANDARD.md` 为其增补）。实现与验证证据见 `docs/VERIFICATION.md`。
