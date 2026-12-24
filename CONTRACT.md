# UniLogin 分支契约声明 — 1.18.2-Fabric

- 分支：`1.18.2-Fabric`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`；`docs/contracts/` 基线副本为该提交的逐文件复制（Spec 1.0，含 406c08b 勘误）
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
- 统一传输封套：`wire = [discriminator u8 = messageType] || appFrame`，`appFrame = "ULGN" + protocolVersion u16be + messageType u8 + fields`；Fabric 端显式写入/校验首字节 discriminator，并作为 `unilogin:auth` 的原始 `CustomPayload` 载荷收发（见 `docs/contracts/PROTOCOL.md` §2）
- 字节码目标：Java 17（class major 61）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.18.2-Fabric.jar`（唯一 Universal Jar）
- 工具链：Gradle 8.8 wrapper、Fabric Loom 1.7.4、Minecraft 1.18.2、Yarn `1.18.2+build.4`、Fabric Loader 0.16.14、Fabric API 0.77.0+1.18.2
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无（Spec/Protocol/Schema/API 未改；`docs/UX_STANDARD.md` 属增补规范，已按其 2026-12-25 更新实现：默认 `void`、完全冻结、actionbar/i18n 迟到刷新；`lockdown` 仅显式可选）
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）

## 1.18.2 平台适配说明（非契约偏离）

- **网络/协议**：通道 `unilogin:auth`；Fabric 端通过 `ServerPlayNetworking` / `ClientPlayNetworking` 收发原始
  `CustomPayload`，载荷严格为 `wire = [u8 discriminator = messageType] || appFrame`，与 `protocol-vectors.json`
  逐字节一致（`ProtocolVectorsTest` 9 项）。1.18.2 无聊天安全签名，因此无 1.19+ 的签名消息约束。
- **聊天/命令拦截**：1.18.2 的普通聊天与斜杠命令共用 `ChatMessageC2SPacket → ServerPlayNetworkHandler#onChatMessage`；
  Fabric API 0.77.0+1.18.2 无 `message-api-v1`，故由 `ServerPlayNetworkHandlerMixin` 在 HEAD 拦截：未认证普通聊天
  取消并回一条提示，非白名单命令取消并回 `command_not_allowed`，白名单命令（login/register/别名、`/unilogin gui`、
  `preAuthWhitelist`）放行；已认证玩家不受影响。
- **伤害免疫**：Fabric API 0.77.0+1.18.2 无 `ServerLivingEntityEvents.ALLOW_DAMAGE`，由 `ServerPlayerEntityMixin`
  在 `damage(DamageSource,float)` HEAD 取消锁定玩家的伤害（配合 `ProtectionManager` 每 tick 复位生命/饥饿/氧气/火焰/
  位置/速度/容器等）。
- **GUI**：1.18.2 使用 `MatrixStack`（无 `DrawContext`）与 `ButtonWidget` 旧式构造器；眼睛图标按钮代码绘制，悬浮
  tooltip 由 `LoginScreen.render` 用 `Screen.renderTooltip(MatrixStack, Text, int, int)` 绘制；其余 UX 语义与标准一致。
- **提醒**：1.18.2 的 title 为拆分数据包（`TitleFadeS2CPacket`、`TitleS2CPacket`、`SubtitleS2CPacket`、
  `ClearTitleS2CPacket`），actionbar 为原生 `OverlayMessageS2CPacket`。默认 `title` 模式：常驻渐变 `[ Register ]`/`[ Login ]`
  大标题 + 仅命令副标题 + 每秒刷新且含真实剩余次数的 actionbar；CHAT 切换路径与未发 ClientHello 的 vanilla 宽限降级
  路径一致；清除时发 `ClearTitleS2CPacket(true)` + 空 overlay。
- **命令注册**：Fabric API 0.77.0+1.18.2 仅有 command-api-v1（`CommandRegistrationCallback.EVENT.register((dispatcher, dedicated) -> ...)`）。
- **void 维度**：`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`（`minecraft:flat` +
  `minecraft:the_void` + 空 layers），1.18.2 专用服务端实测可加载；世界键用 `Registry.WORLD_KEY`（`net.minecraft.util.registry`）。
- **task-77 默认 void + 安全（UX 2026-12-25 新要求）**：
  - `protocol.isolationMode` 默认/缺失/非法 → `void`（非法值 WARN 且不回显）；仅显式 `lockdown` 保留旧模式。
  - `unilogin:void` **只由上述两个 datapack JSON 定义**；Java 不注册维度/不创建世界、不使用原版维度或 Java 维度替代；
    无传送门/命令入口。`/login gui` 期间仍在 void；认证成功回原世界原位/原 gamemode；`/logout` 重进 void；强杀/重连
    rescue 保留。
  - **完全冻结**：仅 SPECTATOR 但位置锁死；服务端 `onMovePacket` 无 250ms 节流即时拉回（look-only 放行并同步锚点
    视角），tick 每 tick 以 `VOID_MOVE_EPSILON=1e-4` 拉回并清 velocity/fall/fire/air/hunger；客户端
    `ClientPlayerEntityMixin`（`tickMovement` HEAD）清零移动输入/velocity（保留环顾/聊天/GUI）。vanilla/无 Mod 仅靠
    服务端每 tick 拉回。
  - **安全**：未认证锁定玩家 C2S deny-list 新增 `SpectatorTeleport`、实体/方块 NBT 查询、命令方块/矿车/结构/拼图/
    难度/能力/配方书/进度/书编辑/容器关闭/划船/挥手（保留 KeepAlive/TeleportConfirm/ClientSettings/CustomPayload/
    Pong/ResourcePackStatus/Disconnected 及聊天白名单）。`ServerPlayNetworkHandler.sendPacket` 出站过滤：未进 void
    前丢弃主世界 chunk/实体生成与追踪/方块/粒子/世界事件/position/spawn_position/respawn；进入 void 后仅放行锚点
    position、void respawn、锚点 ±32 chunk 的 chunk/light/center，其余继续丢弃（防 join→void 窗口泄漏与 Spectator
    Teleport 抓 chunk/坐标）。残留：vanilla `GameJoinS2CPacket`（overworld 维度名 + hashed seed）仍需先行以进入 Play，
    不含任何地形/实体/坐标，详见 `docs/VERIFICATION.md`。
  - **task-99 锁定 meta / 重复登录 / 别名**：锁定 void 会话的 PlayerList 逐 entry 仅 self；Team、Scoreboard
    （objective/display/score）、BossBar、Tab header/footer、他人聊天/join-leave/系统 `GameMessage` 锁定时不发送
    （UniLogin 自己的消息/命令回执走 per-session bypass）；认证成功后 resync 完整 PlayerList + Team + Scoreboard +
    viewer BossBar；`/logout` 主动清除已下发 meta（team/score remove、objective remove、19 display 槽置空、viewer
    BossBar remove、他人从 Tab 移除），清除包 bypass 放行，**不改服务端状态**，可反复 auth→logout→auth。
    `ServerLoginNetworkHandlerMixin` 在 `acceptPlayer` HEAD 早于 vanilla duplicate_kick 拦截同名(忽略大小写)/同 UUID
    新连接（本地化 `already online` 的 `LoginDisconnectS2CPacket`），旧会话保留，正常重连不误伤。
    `onServerStarted` 后幂等注册 `commands.aliases`（默认 `/l /reg /cp /ul`）。
    `docs/VERIFICATION.md` §0 为 task-99/v5 最终证据（87 tests，13 组 177 项）；§1–§8 为 v4 历史。
- **内嵌依赖**：运行库全部 flat 进主 jar 根（`META-INF/jars` 为空），不 shade Minecraft/Fabric API/Fabric Loader；
  Fabric API 0.77.0+1.18.2 由运行环境提供（46 个模块 + 聚合 jar）。
- **未实现/未验证**：无 1.18.2 上游 TrueUUID（桥接反射解析为 no-signal，保守要求密码）；真实 1.18.2 客户端 GUI/本地
  ghost 封锁、跨加载器 1.18.2-Forge 实机互连未在本分支实测，详见 `docs/VERIFICATION.md`。
