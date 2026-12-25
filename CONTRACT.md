# UniLogin 分支契约声明 — 1.11.2-Forge

- 分支：`1.11.2-Forge`（orphan 独立分支，无共享历史；不与其他分支 merge/rebase/cherry-pick）
- 契约基线：`main` 的 `docs/contracts/`（Spec 1.0；文件级副本 `docs/contracts/`，未 merge），以及
  `docs/UX_STANDARD.md`（与 main 同 SHA-256 `274A229F…611AD`）、`docs/RETROFIT_CHECKLIST.md`
- Spec Version：1.0；Protocol Version：1；Schema Version：1；API Version：1.0.0；Mod Version：1.0.0
- Mod ID：`unilogin`；groupId `io.github.codfish789`；基础包 `io.github.codfish789.unilogin`；
  API 包 `io.github.codfish789.unilogin.api`
- 协议通道：`unilogin:auth`（1.11.2 FML `FMLProxyPacket` 自定义载荷，channel 名 ≤ 20 字符）
- 线纱魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 线上封装：`wire = appFrame`（`messageType` 即 appFrame.type；`appFrame = "ULGN" || u16 1 || u8 type || fields`，
  由 `Frames.toWire` 直接输出，FML payload 即完整 wire；无额外前缀/无 discriminator；1.11.2 与 1.8.9 字节一致）
- 字节码目标：Java 8（class major 52）；构建链 Gradle 4.9 + ForgeGradle 2.2.5 + JDK 8，
  `minecraft.version=1.11.2-13.20.0.2228`，`mappings=stable_32`
- 构建：`gradlew.bat clean build` → 唯一交付物 `build/libs/UniLogin-1.0.0-1.11.2-Forge.jar`（Universal）
- 平台依赖：Minecraft Forge **1.11.2-13.20.0.2228**；FMLCorePlugin
  `io.github.codfish789.unilogin.coremod.LoginGuardCoremod`
  （`FMLCorePluginContainsFMLMod: true`；`PlayerList.allowUserToConnect` 预登录同账号重复会话守卫变换）；
  `mcmod.info` mcversion `1.11.2`
- 许可：MITNC-1.0（SPDX `LicenseRef-MITNC-1.0`），根 `LICENSE` 原文 + jar 内 `META-INF/LICENSE`
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 验证入口：`docs/VERIFICATION.md`（含 2026-12-26 安全审计矩阵、raw E2E 实测、未验证项与限制）

## 1.11.2 适配声明

1. **原生 Title/actionbar**：1.11.2 `SPacketTitle.Type` 有 `TITLE/SUBTITLE/ACTIONBAR/TIMES/CLEAR/RESET`。
   CHAT 标题模式发送 `TIMES(0,1000000,0)` + `TITLE` + `SUBTITLE` + `ACTIONBAR`；每秒只重发 ACTIONBAR；
   认证成功 `CLEAR` + 空 ACTIONBAR。与 1.8.9 的 `SPacketTitle(0/1/TIMES)` + `SPacketChat(pos=2)` 语义对应，
   协议字节/行为契约不变（UI 通道随 MC 版本能力调整，符合 `docs/UX_STANDARD.md` 对 1.11.2 的适配）。
2. **核心类名**（MCP stable_32）：`PlayerList`（原 `ServerConfigurationManager`）、`NetHandlerPlayServer`
   （原 `NetHandlerPlayServer` 同名，字段 `connection`）、`SPacketTitle`/`SPacketChat`/`SPacketBlockChange`
   等 1.11.2 包名；1.11.2 的 `EntityLiving.getAttackTarget/setAttackTarget`。
3. **事件语义**：`LivingSetAttackTargetEvent` 在 1.11.2 没有 `@Cancelable`，禁止对其调用 `setCanceled`；
   采用清目标 + `capabilities.disableDamage`。`PlayerInteractEvent.RightClickEmpty/LeftClickEmpty` 没有
   `@Cancelable`，只在 `isCancelable()` 为真时取消且服务端处理器只接受 `EntityPlayerMP`。
   全部 `setCanceled` 站点与注解对照见 `docs/VERIFICATION.md` §5。
4. **默认值**（与 main 契约/1.6.4 对齐）：`authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、
   `chatReminderDisplay=title`、`isolationMode=lockdown`；`void` 未实现（显式警告）。
5. **不承诺**：跨 MC 版本互通；Fabric/NeoForge；真实客户端 GUI 的人工实机（见 VERIFICATION 未验证项）；
   1.11.2 `SPacketUpdateBossInfo` 与 Tab 页眉页脚的 raw 构造（原版无产生源，仅单元测试）。
