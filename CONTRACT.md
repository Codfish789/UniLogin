# UniLogin 分支契约声明 — 1.9.4-Forge

- 分支：`1.9.4-Forge`（独立 orphan；不与其他分支 merge/rebase/cherry-pick；2026-12-26 从零构建，基线文件由 1.8.9-Forge 移植后适配 1.9.4）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c` 的 `docs/contracts/`（Spec 1.0；文件级复制，与 `main` 逐字节一致）
- 体验增补：`docs/UX_STANDARD.md`（`main@83dac7916630ef435ef5d2523aa704c617ced0c1`，blob `2895d87d…`，与 main HEAD 逐字节一致，含 2026-12-25 默认 void/actionbar/167 keys/有状态元数据要求）
- Spec Version：1.0；Protocol Version：1；Schema Version：1；API Version：1.0.0；Mod Version：1.0.0
- Mod ID：`unilogin`；groupId：`io.github.codfish789`；基础包：`io.github.codfish789.unilogin`；API 包：`io.github.codfish789.unilogin.api`
- 协议通道：`unilogin:auth`；线缆魔数 `ULGN`；AAD 标签 `unilogin:auth:v1`
- 线上封套：`wire = [u8 messageType] || appFrame`；`appFrame = "ULGN" || u16 1 || u8 type || fields`（Frames.toWire 直出；FML `FMLProxyPacket(new PacketBuffer(wire), "unilogin:auth")` 无额外前缀）
- 字节码目标：Java 8（class major 52）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.9.4-Forge.jar`（唯一 Universal Jar；`build/devlibs/` 另存不交付的 sources jar）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文，jar 内 `META-INF/LICENSE`
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 验证入口：`docs/VERIFICATION.md`（含真实执行证据、未验证项与限制）

## 工具链与产物

- Gradle 4.9 wrapper + ForgeGradle `2.1-SNAPSHOT`（解析 `2.1.3-g6a7c715`）+ JDK 8；Forge `1.9.4-12.17.0.1920-1.9.4`；MCP `snapshot_20160518`（`mcp_snapshot:20160518-1.9.4`）；Forge 官方 installer 安装的真实 dedicated server（`forge-1.9.4-12.17.0.1920-1.9.4-universal.jar` + JDK 8）。
- Universal Jar：jBCrypt 0.4、sqlite-jdbc 3.46.1.3、H2 2.1.214、mysql-connector-j 8.0.33、mariadb-java-client 3.3.3、postgresql 42.7.3、slf4j-api 1.7.36 shade 入内；**不 shade** Minecraft/Forge/ASM/Log4j（运行时由 Forge 提供）。`mcmod.info` 的 `mcversion=1.9.4`；`@Mod(acceptedMinecraftVersions="[1.9.4]")`。

## 实现摘要

- **服务端核心**：配置/热重载（`ConfigManager`/`UniLoginConfig`，新 UX 键）、i18n 10 语种 167 keys、BCrypt-SHA256 KAT、协议 v1 编解码与 JCA 加解密（16 契约向量逐字节）、SQLite WAL + H2 存储（SCHEMA v1 DDL；SQLite/H2 实测）、异步有界 auth/crypto 池、审计 JSONL、命令/管理员命令、公共 API/事件/SPI、Netty 入站/出站 guard + Forge/FML 事件保护。
- **FML 传输（1.9.4）**：`NetworkRegistry.INSTANCE.newEventDrivenChannel("unilogin:auth")` + `FMLProxyPacket` / `FMLEventChannel.sendTo/sendToServer`，读取 `FMLNetworkEvent.Server/ClientCustomPacketEvent` 原始 payload。
- **UX（2026-12-25 最终口径）**：
  - 主标题 `SPacketTitle(Type.TITLE)`：常驻彩色渐变 `[ Register ]`/`[ Login ]`；TIMES `(0, 1_000_000, 0)`；**每秒不重发**。
  - subtitle `SPacketTitle(Type.SUBTITLE)`：仅命令 `/register <password> <confirm>` / `/login <password>`，10 语种无秒数；仅初始/locale 变化时重发。
  - **actionbar**：1.9.4 `SPacketTitle.Type` 无 ACTIONBAR；使用原生 overlay `SPacketChat(ITextComponent, (byte)2)`（GAME_INFO/type 2，快捷栏上方），`Time left: Ns · Attempts left: N` / zh `剩余时间：N 秒 · 剩余次数：N`（灰标签/金粗数字），每秒递减，Attempts 取服务端真实 `remainingAttempts`（3→2→1，错密即时刷新）；认证成功/开 GUI/切 chat/interval=0/踢出前 `SPacketTitle(Type.CLEAR)` + 空 actionbar；`/logout` 单行后重显 `[ Login ]`+新倒计时。
  - 迟到 `CPacketClientSettings` 语言变化（包括 no-ClientHello 路径）刷新 title+subtitle+actionbar 三件套（不重置 deadline/attempts、不重复 guide、不 clear）；`display=chat` 每 10s 单行带秒；`interval=0` 仅 guide。
- **隔离**：1.9.4 无 datapack 自定义维度机制 → **不实现 void，不 Java 注册/不用原版维度或远坐标等效**；默认 **`lockdown`**；显式 `isolationMode=void` 在 `/unilogin reload`/启动时记单条 WARN 并 fail-safe 为 lockdown。`safeSpawn`/`inventoryBackup` 同开回退 lockdown；`proxy.mode != NONE` fail-closed NONE + ERROR。
- **保护（lockdown）**：客户端本地 `UniLoginPlayerController`（PlayerControllerMP 子类）+ 服务端 Netty `InboundGuard` deny-by-default allowlist：保留 KeepAlive、移动（CPacketPlayer/Position/Rotation/PositionRotation）、**CPacketConfirmTeleport**、ClientSettings、CustomPayload/FMLProxyPayload、Chat 路由；丢弃 spectate/use_entity/dig/place/use_item/held-item/窗口/创造/附魔/命令/ResourcePackStatus 等。锁定 `block_dig`/`block_place`（`CPacketPlayerTryUseItemOnBlock`，含负坐标）丢弃并回发 `SPacketBlockChange` resync（点击块+邻接落点）；`use_item`（`CPacketPlayerTryUseItem`）丢弃。Forge 事件兜底：交互/攻击/伤害/掉落/容器/骑乘/travel/睡眠等；**`LivingSetAttackTargetEvent` 在 1.9.4 非 `@Cancelable`，`onTarget` 不清事件而直接清 `EntityLiving.setAttackTarget(null)` + `EntityLivingBase.setRevengeTarget(null)`（重入 null 目标被忽略）**；其它 setCanceled 事件均经字节码核验为 `@Cancelable`，`PlayerInteractEvent` 基类不可取消的防御性 try/catch。
- **有状态元数据（1.9.4）**：锁定期 outbound guard 隐藏他人 `SPacketPlayerListItem`（Tab 仅自己）、`SPacketTeams`/`SPacketScoreboardObjective`/`SPacketUpdateScore`/`SPacketDisplayObjective`（19 个显示槽全隐藏）、`SPacketPlayerListHeaderFooter`、**`SPacketUpdateBossInfo`（1.9.4 原生 BossBar）**、他人 CHAT 与 SYSTEM 的 join-leave/death；认证成功重同步 PlayerList+Team+Scoreboard(19 槽/objective/score)+BossBar ADD；`/logout` 主动发 Team/objective remove、19 槽 display 置空、score remove、viewer BossBar `SPacketUpdateBossInfo(REMOVE)`、他人 PlayerRemove（服务端状态不改），之后新包继续隐藏；再 `/login` 恢复。BossBar 使用 `SPacketUpdateBossInfo.Operation` / UUID 反射字段（1.9.4 服务端运行时缺 `getOperation()/getUniqueId()` 客户端 getter）。
- **防顶号/别名/踢出**：coremod `LoginGuardCoremod`（ASM，`@MCVersion("1.9.4")`）转换 `net.minecraft.server.management.PlayerList.allowUserToConnect(SocketAddress, GameProfile)` HEAD：同名（大小写不敏感）/同 UUID 在线拒绝新连接、旧会话保留；`/l /reg /cp /ul` 启动后注册；chat `/login` 三错 KICK25+本地化 disconnect，断开前 ClearTitle+空 actionbar；无 hello 纯原版路径三错仅本地化 disconnect（不发送不可解析的 KICK 自定义帧，若适用）；离线/hello 客户端保留 KICK 帧语义按实现。
- **稳定性（2026-12-26 P0/P1）**：
  - `runSendOnEventLoop` **不再**从 server thread 阻塞 `submit(...).syncUninterruptibly()`；改为 fire-and-forget `eventLoop().execute(task)`，bypass/ownChat ThreadLocal 在 event-loop task 内设置；避免 auth→C03 movement 并发 `/logout` 的 server↔event-loop 死锁（`RuntimeNonBlockingSendTest` + raw 并发验证）。
  - 重锁 anchor 不再使用半空 `posY`：`safeAnchorY` 向下扫描 ≤64 格找地面实心方块顶（+1），无地面/未加载退避当前 Y；清 motion/fallDistance/onGround，防止悬空 anchor 导致客户端持续 air、vanilla "floating too long" 踢线（`floatingPhase` raw 验证 13s+）。
  - 客户端同 JVM 重连状态重置：`ClientRuntime` 监听 `FMLNetworkEvent.ClientConnectedToServerEvent`/`ClientDisconnectionFromServerEvent` 调 `onConnectionEstablished/Closed`；KICK 处理器清 `helloSent`；`onClientTick` 在离开世界（player/world null，无论屏幕）时清任何脏会话状态（challenge/authenticated/helloSent/kickPending/incompatible/guiOpen/guiShown/pendingRequestId/mode/errorKey/errorPh）；`ClientRuntimeResetTest` 3 tests 覆盖 kick→重连重发 ClientHello 状态。
  - 1.8.9-Forge/1.16.5-Forge 同源事件可取消性审计：1.16.5 修复 `onTarget`+`onLocalInteract` 已另行推送（task-108 后续 `21bc421`）。

## 已知未验证/限制（详见 docs/VERIFICATION.md）

- **真实 Minecraft 1.9.4 客户端**：本分支只完成编译/单测/真实 Java8 Forge 1.9.4 dedicated server + vanilla-style minecraft-protocol 1.9.4 raw 客户端 E2E；真实客户端 GUI 渲染/眼睛/854×480/持键位移/真实 zombie 锁敌/击退→floating 场景由 raw/单测/代码审计覆盖或模拟，未实机运行，标 UNVERIFIED。
- **BossBar**：真实服务端通过 `summon WitherBoss` 生成原生 BossBar 验证过滤/主动 REMOVE/恢复/kill REMOVE；`/bossbar` 命令 1.9.4 不存在；非 `BossInfoServer` 的自定义 Bar 未验证。
- 多 JDBC：SQLite/H2 实测；MySQL/MariaDB/PostgreSQL 仅编译/代码路径；代理/TrueUUID/online-mode/premium 未实机；`safeSpawn`/`inventoryBackup` 与 void 组合不适用（1.9.4 不支持 void）。
- 其余见 `docs/VERIFICATION.md` §8。
