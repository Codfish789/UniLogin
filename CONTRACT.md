# UniLogin 分支契约声明 — 1.10.2-Forge

- 分支：`1.10.2-Forge`（orphan 独立分支，无共享历史；不与其他分支 merge/rebase/cherry-pick）
- 契约基线：`main` 的 `docs/contracts/`（Spec 1.0；文件级副本 `docs/contracts/`，未 merge）；
  `docs/UX_STANDARD.md`（与 main 同 SHA-256 `274A229F…611AD`）、`docs/RETROFIT_CHECKLIST.md`
- Spec Version：1.0；Protocol Version：1；Schema Version：1；API Version：1.0.0；Mod Version：1.0.0
- Mod ID：`unilogin`；groupId `io.github.codfish789`；基础包 `io.github.codfish789.unilogin`；
  API 包 `io.github.codfish789.unilogin.api`
- 协议通道：`unilogin:auth`（1.10.2 FML `FMLProxyPacket` 自定义载荷）
- 线纱魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 线上封装：`wire = appFrame`（`appFrame = "ULGN" || u16 1 || u8 type || fields`，`Frames.toWire` 直出；
  FML payload 即完整 wire，无额外前缀/discriminator；与 1.8.9/1.11.2 字节一致）
- 字节码目标：Java 8（class major 52）；构建链 Gradle 4.9 + ForgeGradle 2.2.5 + JDK 8；
  `minecraft.version=1.10.2-12.18.0.2008`，`mappings=snapshot_20161117`
- 构建：`gradlew.bat clean build` → 唯一交付物 `build/libs/UniLogin-1.0.0-1.10.2-Forge.jar`（Universal）
- 平台依赖：Minecraft Forge **12.18.0.2008**（MC 1.10.2）；FMLCorePlugin
  `io.github.codfish789.unilogin.coremod.LoginGuardCoremod`
  （`FMLCorePluginContainsFMLMod: true`；`PlayerList.allowUserToConnect` 预登录同名重复会话守卫）；
  `mcmod.info` `mcversion: 1.10.2`、`acceptedMinecraftVersions: "[1.10.2]"`
- 许可：MITNC-1.0（SPDX `LicenseRef-MITNC-1.0`），根 `LICENSE` + jar 内 `META-INF/LICENSE`
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 验证入口：`docs/VERIFICATION.md`（2026-12-26 审计矩阵、raw E2E 实测、未验证项与限制）

## 1.10.2 适配声明

1. **actionbar 通道**：1.10.2 `SPacketTitle.Type` 仅有 `TITLE(0)/SUBTITLE(1)/TIMES(2)/CLEAR(3)/RESET(4)`
   （无 ACTIONBAR，1.11+ 才加入）。因此 actionbar 使用 `SPacketChat(component, (byte) 2)`（GAME_INFO，
   与 1.8.9/1.9.4 同一原版通道与字节），title/subtitle/times/clear 用 `SPacketTitle`。
   `OutboundGuard`：`SPacketChat` type==2 在锁定态始终放行（仅 UniLogin 提醒产生；C2S 命令被拦），
   其余聊天仅放行 UniLogin 自己的行（ownChat ThreadLocal），其他玩家/系统/join-leave/死亡消息丢弃。
2. **1.10.2 MCP 名称**：`GuiButton/GuiTextField.xPosition/yPosition`、`GuiScreen.fontRendererObj`、
   `DamageSource.getEntity()`（无 `getTrueSource`）、`NetHandlerPlayServer.playerEntity`（无 `player`）、
   `PlayerControllerMP.processRightClickBlock(..., ItemStack, BlockPos, EnumFacing, Vec3d, EnumHand)`、
   `processRightClick(..., ItemStack, EnumHand)`、`interactWithEntity(..., ItemStack/RayTraceResult, ItemStack, EnumHand)`。
3. **事件注解实查（1.10.2 Forge 12.18.0.2008 forgeBin `javap -v`）**：
   - `@Cancelable`：`ServerChatEvent`、`CommandEvent`、`PlayerInteractEvent.RightClickBlock`、
     `PlayerInteractEvent.RightClickItem`、`PlayerInteractEvent.LeftClickBlock`、`AttackEntityEvent`、
     `LivingAttackEvent`、`LivingHurtEvent`、`LivingFallEvent`、`EnderTeleportEvent`、`ItemTossEvent`、
     `EntityItemPickupEvent`、`PlayerDropsEvent`、`BlockEvent.BreakEvent`；
   - **非 `@Cancelable`**：`PlayerInteractEvent` 基类、`RightClickEmpty`、`LeftClickEmpty`（客户端）、
     `LivingSetAttackTargetEvent`、`PlayerSleepInBedEvent`。
   - 处理：`onInteract` 仅在 `e.isCancelable()` 时 `setCanceled(true)`，且 `locked()` 仅接受 `EntityPlayerMP`
     （客户端 SP 空点击直接返回）；`LivingSetAttackTargetEvent` 不调用 cancel，改 `setAttackTarget(null)` +
     `capabilities.disableDamage` + `clearMobTargets`；本分支无容器/睡觉事件处理器（运行时会关 `openContainer`）。
4. **默认值**：`authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、
   `isolationMode=lockdown`；`void` 未实现（显式请求单行 WARN，fail-safe lockdown）。
5. **不承诺**：跨 MC 版本互通；Fabric/NeoForge；真实图形客户端人工实机；BossBar/Tab header raw 构造
   （1.10.2 原版无来源；单测覆盖）。
