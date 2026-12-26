# UniLogin 1.21.11-NeoForge — 验证记录（VERIFICATION）

> 本文只记录**实际执行**的命令、结果与证据；未执行/未验证项在 §6 如实标注。
> 分支：`1.21.11-NeoForge`（从空 orphan 新建，无共同父提交；不与其他分支 merge/rebase）。
> 参考实现：`1.21.11-Fabric`（`3b85c20`/`18fe5168`，raw 287、真客户端 86/86）与 `1.21.1-NeoForge`（`7e684f3`，113 tests）；
> 1.20.6/1.20.4 NeoForge 的 2026-12-26 安全加固（事件可取消性、怪物 targeting、`safeAnchorY` 锚点落地）也一并移植。
> 交付物：`build/libs/UniLogin-1.0.0-1.21.11-NeoForge.jar`（唯一 Universal Jar）。

## 1. 环境与可构建性核实（第一步）

- **NeoForge 21.11.x 存在且可构建**：`https://maven.neoforged.net/api/maven/versions/releases/net/neoforged/neoforge` 列出 21.11.0-beta … 21.11.48；
  选用 **21.11.48**（POM 依赖 `neoform 1.21.11-20251209.172050`、FML 10.0.36、sponge-mixin 0.16.5+mixin.0.8.7）。
  `net.neoforged.moddev` 最新为 `2.0.151`（2026-12-17 发布）——与 1.21.1-NeoForge 相同版本即可成功解析 21.11.48。
- **真实 `gradlew compileJava` 成功解析 NeoForge 21.11.48 / MC 1.21.11**（首次 NFRT 重编译约 4 分 14 秒，`scratch\impl-1211-neoforge\build-1211-1.log` 记录首次 64 个 API 迁移错误，最终 0 错误）。
- OS：Windows 11；编译/运行 JVM：**JDK 21.0.12.1**；Gradle Wrapper 8.14.9；ModDevGradle 2.0.151；
  官方 NeoForge **21.11.48 installer** 安装服务器（`scratch\impl-1211-neoforge\server-1211\neoforge`，port 25811/RCON 25812，离线模式，eula 同意）；
  真实服务器 JVM JDK 21.0.12.1，`Done` 约 2–5 s（`server-logs\t1211-final.log` 等）。
- 1.21.1 与 1.21.11 的差异（本次实际迁移）：`Identifier` 取代 `ResourceLocation`；`ResourceKey.identifier()`；`GameProfile` 为 record（`id()/name()/properties()`，authlib 7.0.61）；`NameAndId` 用于 `isSingleplayerOwner`；
  `ServerPlayer.teleportTo(ServerLevel,x,y,z,Set<Relative>,yaw,pitch,resetCamera)` 8 参；`getRespawnData().pos()`；
  `ClickEvent.RunCommand`/`HoverEvent.ShowText`；`TriState` 移至 `net.minecraft.util`；`FMLEnvironment.getDist()`；`ClientPacketDistributor.sendToServer`；
  `CommandSourceStack.permissions()` + `Permission.HasCommandLevel/PermissionLevel.byId`；`displayClientMessage`；
  NBT 转为 `ValueOutput/ValueInput`（`TagValueOutput/TagValueInput`）——inventoryBackup 改为经 `Inventory.save/load` + `ItemStackWithSlot.CODEC` 的**全背包+光标快照**（仍为 `unilogin:nbt-gzip-v1` gzip NBT）；
  客户端输入：`ClientInput.keyPresses`（`net.minecraft.world.entity.player.Input` record）+ `moveVector`（protected）+ `ClientInput.tick()` 在 `LocalPlayer.aiStep` 内被 `KeyboardInput` 重填。

### 1.1 构建 / 测试 / 产物（最终）

- `gradlew.bat clean build` → **BUILD SUCCESSFUL in 44s**（`scratch\impl-1211-neoforge\clean-build-1211.log`）。
- 测试：**118/118 passed（15 类，0 failed / 0 skipped；task-178 后）**：
  `AnchorTargetPolicyTest` 2、`ClientTransportWiringTest` 3、`ApiContractTest` 7、`AuditLogTest` 6、`AuthLogicFlowTest` 15、`ConfigI18nTest` 11、`CryptoKatTest` 12、
  `DeadlinePolicyTest` 3、`IsolationSecurityPolicyTest` 4、`MixinWiringTest` 6、`PasswordHasherTest` 7、`ProtocolVectorTest` 13、
  `RelockMetadataWiringTest` 2、`StorageTest` 10、`UxStandardTest` 17。
  - 新增 `AnchorTargetPolicyTest`：`IsolationPolicy.safeAnchorY`（落地锚点/空中重锁/24 格上限/两格净空/无效输入回退）。
  - `MixinWiringTest` 更新：client 配置 4 项为 `client.MinecraftMixin`、`client.MultiPlayerGameModeMixin`、`client.LocalPlayerInputMixin`、`client.ClientInputAccessor`；
    检查 `LocalPlayerInputMixin` 目标 `Lnet/minecraft/client/player/ClientInput;tick()V` + AFTER/TAIL/HEAD、`keyPresses`、`ClientInputAccessor`、`setDeltaMovement`、`setSprinting`；
    server mixin 方法表更新为 1.21.11 handler 名（含 `handleDebugSubscriptionRequest`、`handleBundleItemSelectedPacket`、`handleChangeGameMode`、`handlePickItemFromBlock/Entity`、`handleSetTestBlock`、`handleTestInstanceBlockAction`、`handleCookieResponse`、`handleCustomClickAction`、`handleResourcePackResponse` 等）。
  - `IsolationSecurityPolicyTest` 更新为 1.21.11 表（ALLOW 17 + DENY 46 = 63 个真实 handler；含新 handler）。
  - `ConfigI18nTest` / `UxStandardTest` / `RelockMetadataWiringTest` 继承并保持通过（167 键、默认 void、actionbar、meta 清除）。
- **最终 jar**：`build/libs/UniLogin-1.0.0-1.21.11-NeoForge.jar`
  - **23,862,624 B，class major 65**（task-178 clean build 最终 jar；23,862,476 B 为 task-166 jar）
  - **clean build SHA-256 `DD9780F0CF42BF3A0ADFCE35477D292C260464B5400713951A7C0F13E38C4F8D`**（23,862,624 B，118 tests；task-178 后最终；task-178 测试轮增量 jar `38533DCB…` 同源码；task-166 clean `275BE6A4…`；task-145 交付 C48564A1… → P0/P2 修复 A0CF0B8E… → GUI HUD 修复 B4371AB3…）

## 2. 真实专用服务器启动（官方 NeoForge 21.11.48）

`server-logs\t1211-final.log` / `t1211-boot7.log`：
- `Done (2–5s)`；`isolationMode=void effective: ... (SPECTATOR, hard-frozen movement, per-player spots)`（首次未写配置即生成默认 `void`）；
  `locked C2S allow/deny handler table verification: ok (all locked handlers accounted)`（1.21.11 真实 63 个 `handle*` 包 method 反射全表覆盖）；
  `command aliases synced at server start`；`server core started`；无 Mixin apply/InvalidInjection 失败。
- 启动阶段 stderr 有 Windows 下 Netty kqueue/Log4j DebugFile Appender 的噪声（`io.netty.channel.kqueue.Native: Only supported on Linux` 被日志组件记录），
  不影响服务器启动/运行（Done/RCON/全部 E2E 正常）；与 UniLogin 无关。
- 1.21.11 的 `unilogin:void` 纯数据包维度（1.21.11 新 schema 的 `dimension/void.json` + `dimension_type/void.json`，含 `attributes`/`timelines`/`skybox` 等；
  **无 Java 维度注册**）被服务端正常加载：所有 void 场景 raw 均在 `unilogin:void`/SPECTATOR 出现。

## 3. raw E2E（minecraft-protocol 1.68.0 + minecraft-data 1.21.11 / protocol 774；原生 TCP；无 Mod/无 hello）

工具：Node 24；`minecraft-protocol 1.68.0`（`impl-1211-fabric\client\node_modules`，含配置阶段 ping/pong、select_known_packs、finish_configuration 自动应答的 harness 补丁）；
RCON 25812 / 密码 `unilogin-e2e`。探针由 1.21.11-Fabric 的 `retro-client` 复制并适配（1.21.11 + 端口 25811/25812 + NeoForge 21.11 配置阶段去重复 pong）；
**Node 子进程在本会话被宿主文件沙箱禁止直接写文件**，故所有探针通过 `scratch\impl-1211-neoforge\capture-writes.js` 预加载 + `decode-writes.ps1` 落盘（仅工具链适配，不改断言）。
证据目录：`D:\Project\UniLogin-scratch\impl-1211-neoforge\results-1211\`、`client-logs-1211\`、`server-logs\`。

| 场景（raw） | 结果 | 说明 / 证据 |
| --- | --- | --- |
| **raw69**（title/actionbar/attempts/错密即时/3 错踢先清/logout 重显/reconnect） | **28/28 PASS** | 默认 void；`raw69-result-2026-12-25T23-29-16-623Z.json`（该轮在 target/anchor 加固前，reminder 代码相同）。锁定/显式 lockdown 下复跑 **28/28**：`raw69-result-2026-12-25T23-56-30-885Z.json`、`server-logs/t1211-lockdown.log` |
| **raw69-zh**（10 语种 zh 文案、late ClientSettings zh↔en 整组刷新、尝试次数保持、actions） | **23/27**（B 部分全过；C 4 项 hello 初始中文失败） | `raw69-zh-result-2026-12-25T23-51-47-115Z.json`。C 需要 raw 发送 `unilogin:auth` ClientHello(locale=zh)；NeoForge 21.11 未协商通道的 raw 客户端收不到/发不出自定义载荷 → 无 hello，首屏按 en（ClientSettings 迟到后正常刷中文，B 部分验证）。**hello 路径 UNVERIFIED on raw NeoForge**（Fabric 已验）。 |
| **raw73**（默认 void join/SPECTATOR/grid；硬冻结 look-only；`/logout`→void；`/login` 回锚；安全移动） | 15/16（第 1 轮）；后续 12/16（同一代码、随机出生点地形） | `raw73-result-2026-12-25T23-42-49-655Z.json`：唯一 fail = 旧断言期望返回空中 Y=74，而 `safeAnchorY` 按新标准落到地面 Y=71（**预期新行为**；X/Z 保持）。后续因玩家每次在出生点随机位置加入，raw 探针单包 8+6 格跳被 vanilla 1.21.11 “moved wrongly!” 碰撞回拉（`raw73-result-...23-53-12-598Z.json`，server 日志 `moved wrongly!`）→ 4 项移动放行断言随机失败，**属 raw 单包大跳的 vanilla 移动校验/地形伪影**，非 UniLogin 锁定回归；真实客户端移动与 `raw-mob` 的锁定冻结不受影响（服务端冻结另有 raw 证据）。 |
| **raw76**（join→void 0 泄漏、spectate 拒绝、其它危险 C2S 拒绝、/logout、auth 回锚） | **13/17**：全部防泄漏/spectate/deny 项 PASS；4 项移动放行失败 | `raw76-result-2026-12-25T23-43-10-281Z.json` / 后轮 `...23-53-32-303Z.json`。4 项 fail（`a_auth_movement_allowed_no_snap`、`a_login_returns_to_moved_overworld_position`、`a_second_move_allowed_no_snap`、`a2_login_restores_saved_moved2_position`）同 raw73：单包 8+6 格跳落在碰撞地形被 vanilla 1.21.11 “moved wrongly” 回拉（server 日志 `S76A... moved wrongly!` / `moved too quickly! 12.0,0.0,9.0`）。**raw 客户端的非渐进移动放行未通过**；真实客户端受键盘逐步移动不受此限制（未实机）。 |
| **raw81**（同名/大小写 dup 前置+旧会话保留；别名 `/l /ul`；**alias 修复后**） | **15/16**（第 2 轮） | `raw81-result-2026-12-25T23-52-27-030Z.json`。第 1 轮 14/16（别名裸 `/l`,`/ul` 未识别）；改为 **完整根命令树副本**后别名 2 项 PASS；剩余 fail = `p1_dup_auth_old_session_still_movable`（旧会话 raw 单包跳被 vanilla moved wrongly 回拉）。dup 前置拒绝、旧会话保留、/register 后仍可 `/login` 等 PASS。 |
| **raw82**（player_info/Team/Scoreboard/BossBar 锁定隐藏→auth 恢复→logout 再隐） | **8/8 PASS** | `raw82-result-2026-12-25T23-44-28-538Z.json` |
| **raw97**（有状态 metadata：19 display 槽/每分 reset/viewer-only BossBar/重锁/再登录/重复更新 0 包） | **10/10 PASS** | `raw97-result-2026-12-25T23-44-51-681Z.json`（1.21.11 版本，含 RCON） |
| **raw38-chat**（display=chat，10s 单行提醒，无 title/actionbar） | **13/13 PASS** | `raw38-chat-result-2026-12-26T00-04-47-085Z.json`（config display=chat 重启后测） |
| **raw0 / interval=0**（仅初始 1 条 guide，无 reminder/title/actionbar） | **4/4 PASS** | `raw0-result-2026-12-26T00-06-02-801Z.json`（interval=0 重启后测） |
| **anchor-lockdown**（+15 格空中 `/logout` → 落地回锚 → `/login` 仍落地） | **4/4 PASS** | `anchor-lockdown-2026-12-26T00-02-52-421Z.json`；修复同维度 travel 取消后通过（见 §4） |
| **raw-mob**（僵尸 targeting/伤害：锁定期不选目标/无伤；auth 后恢复） | **1/3**（部分） | `raw-mob-result.json`：`locked_player_health_unchanged` PASS（hp=20）；`clearedEvents=33` 证明锁定清扫在持续清除僵尸目标链接；但探针期望的 `blocked setTarget for locked` 调试日志为 0、auth 后 2.8s 内未造成伤害（hp 仍 20，僵尸距玩家约 7.7 格）→ 2 项 FAIL。**怪物 targeting 仅部分验证，UNVERIFIED（需要受控平坦场地/更长等待重跑）**。 |
| **command main**（原版聊天命令全流程） | **25/26** | 唯一 fail = 预期：NeoForge 21.11 未协商通道的 raw 客户端收不到 `unilogin:auth` 的 Challenge(0x01) 帧。`command-n1211-main-...23-45-23-539Z.json` |
| **command fail3**（3 次错密踢 25） | **7/8** | 唯一 fail = 预期：自定义 KICK(25) payload 帧 raw 不可达；3 次错密响应、第 3 次断开、先清 title/actionbar 等通过。`command-n1211-fail3-...23-45-55-764Z.json` |
| **command timeout**（authTimeoutSeconds=10） | **2/4** | 断开发生、原因="Login timed out (10s). Please reconnect and log in."；2 项失败 = ① 自定义 KICK(26) 帧（预期 raw 不可达）② 探针正则只认 "timeout" 不认 "timed out"（产品文案正确）。`command-n1211t-timeout-...00-06-42-945Z.json` |
| **full**（raw `unilogin:auth` 全协议：Challenge→Hello→信封） | **不可用于 raw NeoForge 21.11** | `n1211full-...00-07-19-683Z.json`：WATCHDOG TIMEOUT（无 Challenge；NeoForge 21.11 配置阶段要求 `neoforge:register`/channel 协商，raw 客户端无法完成）。Fabric 1.21.11 已用真客户端/完整协议验证；NeoForge 侧该路径 **UNVERIFIED**（需真实 NeoForge 客户端）。 |

- raw 说明：`raw69` 首轮 28/28 是在 target/anchor 加固前、reminder 修复完成后；之后仅加入 target/anchor/safeAnchor 与同维度 travel 修复（不影响 reminder/attempts），
  lockdown 下 raw69 28/28 在后续构建复跑；最终 clean-build jar 与 `build-1211-16` 同源码（anchor/mob/chat/zero/timeout/full 在该构建上执行）。
- 1.21.11 真实服 raw E2E 总计（可数项）：raw69 28 + raw69-zh 23 + raw73 15 + raw76 13 + raw81 15 + raw82 8 + raw97 10 + raw38 13 + raw0 4 + anchor 4 + mob 1 + command 25/26/7/8/2/4；
  详见上表逐项数字（未把失败项计为通过）。

## 4. 本次 1.21.11 移植中真实发现并修复的问题（不是“理论问题”）

1. **Mixin 描述符/事件 API 迁移**：首次真服启动 FATAL 的 `ServerCommonPacketListenerImpl.send` 旧描述符 → 1.21.11 为
   `send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V`。
2. **1.21.11 客户端输入机制**：旧 `KeyboardInputMixin`/`LocalPlayerMixin` 在 1.21.11 字段不存在；改为 `LocalPlayerInputMixin`
   （`LocalPlayer.aiStep` 的 HEAD / `ClientInput.tick()` INVOKE-AFTER / TAIL 三处）+ `ClientInputAccessor`（`moveVector`）+
   `keyPresses = Input.EMPTY`（1.21.11 `Input` record），并补 `MixinWiringTest`。
3. **actionbar/subtitle 颜色**：raw69 期望命名颜色（`aqua`/`gray`/`gold`/`dark_gray`）；`McText` 原用 `TextColor.fromRgb` 十六进制 →
   `McText` 将 legacy & 码映射为 `ChatFormatting` 命名色（标题渐变仍 RGB `TextColor`）。raw69 由 22/28 → 28/28（叠加下条）。
4. **错密时 title/subtitle 被清又重发**：`tickReminders` 原在 `AUTHENTICATING` 状态清 title，错密（BCrypt 校验跨 tick）后只有一 tick 清空→失败后再重发，导致 raw69 `wrong_password_1_title_subtitle_kept` FAIL。改为 AUTHENTICATING 期间保持 title/actionbar（Fabric 1.21.11 行为），仅成功/GUI/logout/kick/断开清。
5. **3 次错密踢出顺序**：`disconnect()` 现先 `clearTitle`（`clear_titles`+空 actionbar）再恢复/断开；raw69 两次清空计数通过。
6. **chat 路径多余 “Verifying, please wait...” 行**：1.21.11-Fabric 的聊天命令路径不再发送 wait 行；已从 `/login`、`/register` 命令路径移除（GUI 路径保持），raw69-zh 的 `uni()` 精确计数由 19/27 → 23/27。
7. **别名裸命令**：`redirect` 别名只对带参 `/l <pw>` 生效，裸 `/l`、`/ul` 报 unknown；改为 `UniLoginCommands.buildRootLiteral` 生成完整根树副本（与 Fabric 1.21.11 `buildAlias` 一致），raw81 别名 2 项由 FAIL→PASS。
8. **1.21.11 同维度 `ServerPlayer.teleportTo` 也触发 `EntityTravelToDimensionEvent`**：原 onTravelToDimension 对所有锁定玩家的 travel 一律 cancel → lockdown 回锚 `teleportToAnchor` 失效（anchor 探针实测：每 tick 尝试 teleport 但从 96 留 96）。改为仅当目标维度不同于当前维度才 cancel；anchor-lockdown 1/2 → **4/4 PASS**。这是 1.21.11 相较 1.21.1 的真实行为差异。
9. **1.21.11 handler/包名迁移**：C2S 旧 `handlePickItem`→`handlePickItemFromBlock`+`handlePickItemFromEntity`；`handleDebugSampleSubscription`→`handleDebugSubscriptionRequest`；新增 `handleAcceptPlayerLoad`、`handleClientTickEnd`、`handleBundleItemSelectedPacket`、`handleChangeGameMode`、`handleSetTestBlock`、`handleTestInstanceBlockAction`、common `handleCookieResponse`/`handleCustomClickAction`/`handleResourcePackResponse`；S2C 移除 `ClientboundAddExperienceOrbPacket`，新增 `EntityPositionSync`/`MoveMinecart`/`ProjectilePower`/`GameTestHighlightPos`/`TrackedWaypoint`/`SetTime`/`Debug*` 等进 pre-void/locked-info 表；`verifyServerHandlers` 改为只枚举 `handle*(Packet)` 并排除 Mixin 生成方法 → 日志 `ok (all locked handlers accounted)`。
10. **事件审计 + 目标清扫 + 锚点落地**（1.20.6/1.20.4 NeoForge 加固移植）：`LivingChangeTargetEvent.BEHAVIOR_TARGET` → `setCanceled(true)`，`MOB_TARGET` → `setNewAboutToBeSetTarget(null)`；`clearLockedTargets`（Mob.target/Brain `ATTACK_TARGET`/`ANGRY_AT`/`lastHurtByMob`/NeutralMob persistent anger）在 `onLockStarted` 与每 8 tick 执行；`safeAnchorY`/`groundedAnchorY` 用于 join/relock/void-return 锚点；`mobTargetImmunity` 配置门控。
11. **NBT API 迁移**：`ValueOutput/ValueInput` 的 `TagValueOutput/TagValueInput` + `Inventory.save/load(ItemStackWithSlot.CODEC)` 全背包+光标快照替代 `saveWithoutId/load(CompoundTag)`；gzip 仍为 `unilogin:nbt-gzip-v1` 行格式 id。
12. **raw 工具链**：`minecraft-protocol 1.68.0` 的配置阶段已自动 pong/select_known_packs/finish_configuration；探针若再手动回 pong 会让 NeoForge `handlePong(id=0)` 二次触发 `runConfiguration()` → `synchronize_registries has not finished yet`；已从探针移除重复 pong（非产品问题）。

## 5. 代码/文档/证据位置

- 工作树：`D:\Project\UniLogin-worktrees\1.21.11-NeoForge`（分支 `1.21.11-NeoForge`，origin 已推送本次提交）。
- scratch：`D:\Project\UniLogin-scratch\impl-1211-neoforge\`
  - 构建日志：`build-1211-1.log` … `build-1211-16.log`、`clean-build-1211.log`；
  - 服务器：`server-1211\neoforge`（NeoForge 21.11.48 官方安装、mods、config、world、logs）；日志 `server-logs\t1211-*.log`；
  - raw 探针：`client-1211\*.js`（1.21.11-Fabric `retro-client` 复制 + 适配 + `anchor-1211.js`/`raw-mob-1211.js`/`rcon-1211.js`）；
    结果 `results-1211\`、`client-logs-1211\`；工具：`capture-writes.js`、`decode-writes.ps1`、`run-1211-batch1.ps1`、`run-1211-configbatch.ps1`。
- 构建命令：`$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'; .\gradlew.bat clean build`。
- 启动服务器：`java -Xmx2G @libraries/net/neoforged/neoforge/21.11.48/win_args.txt nogui`（`server-1211\neoforge`；port 25811/RCON 25812/`unilogin-e2e`；debug 目标日志用 `-Dunilogin.debug.mobs=true`）。

## 6. 未验证项 / 限制（如实）

1. **真实 Java 21 / 1.21.11 客户端全部 UNVERIFIED**：GUI（眼睛按钮/854×480/提交）、`LocalPlayerInputMixin` 在真实客户端的持键位移（编译/字节码 wiring 已核对；`ClientInput.tick()` AFTER+TAIL 设计避开 HEAD 被重填的坑，`runClient` 未跑）、客户端 ghost/MultiPlayerGameModeMixin 在新映射下的实际生效、actionbar 视觉渲染。
   本次仅有 raw 协议层与服务端真实服证据；**没有**真实 1.21.11 NeoForge 客户端连接/操作/截图。
2. **raw 平台限制（NeoForge 21.11 channel negotiation）**：raw/无 Mod 客户端不能收发 `unilogin:auth` 自定义载荷 → `full`（Challenge→Hello→信封）不可用（WATCHDOG）；
   command main/fail3/timeout 的自定义 Challenge/KICK(25/26) 帧检查为预期 fail（聊天行为/断开本身通过）；raw69-zh 的 C（ClientHello locale=zh）4 项 fail。真实 NeoForge 客户端路径未实机验证。
3. **raw 移动放行探针受 vanilla 1.21.11 “moved wrongly!” 影响**：随机出生点地形下，raw76 的 4 项“认证后可移动/回锚到 moved 位置”与 raw81 的旧会话可移动检查、raw73 后轮的 4 项移动检查失败（单包 8+6 格跳被 vanilla 碰撞/anti-cheat 回拉）；raw73 第 1 轮显示移动被接受（只有 Y 落地期望差）。**未在受控平坦场地重跑**；真实客户端逐步移动不受此伪影（未实机）。
4. **怪物 targeting**：raw-mob 1/3（锁定无伤 PASS、清扫 33 次目标链接；但 `blocked setTarget` 调试日志为 0、auth 后探针等待的 2.8s 内未造成伤害（僵尸距玩家约 7.7 格））→ **部分验证**；`LivingChangeTargetEvent` 两类路径按 1.21.11 源码核对（`StartAttacking` 对 canceled/null 都安全、`Mob.setTarget` 赋值 null），但真实 NeoForge 客户端的僵尸伤害/恢复路径未完整实测。
5. **`safeAnchorY`**：lockdown 空中 relock 落地 4/4 raw 实测；void 返回落地由 raw73 第 1 轮（Y 74→71、X/Z 保持）观察到；更多地形（水下/洞穴/无地面）仅纯函数单测，未逐一实测。
6. **其他既有未验证**：真实 TrueUUID/真数据库（MySQL/MariaDB/PostgreSQL）、跨加载器互通、Tab header 旧内容残留（锁定期过滤但 logout 不主动清空）、逐包 C2S deny 的 raw 覆盖（63 handler 表+反射校验+spectate/deny raw 部分）、stale-void kill -9 恢复、`/unilogin reload` 的配置热更（本次全部用重启切换配置）、NeoForge 21.11 与 Fabric/Forge 1.21.11 的跨加载器 E2E。
7. **1.21.11 vs 1.21.1 差异记录**：`ServerPlayer.teleportTo` 走 `TeleportTransition` 并触发 `EntityTravelToDimensionEvent`（同维度）——已在 UniLogin 的 handler 中放行同维度；`EntityTravelToDimensionEvent` 取消只针对真实跨维度。客户端输入/字段/包名/权限/NBT/组件 API 均已按 1.21.11 实际源码修改，详见 §1/§4。

## 7. task-166：真实 1.21.11 NeoForge 客户端验证（2026-12-26；补 raw 的 UNVERIFIED）

完整报告：`D:\Project\UniLogin-scratch\client-e2e\REPORT-1.21.11-NeoForge-client.md`；证据目录 `client-e2e\screenshots\preview17-1.21.11-NeoForge-C48564A1\`（19 张真客户端截图 + harness/console/server logs + `NeoAutoClient-1211.java`）。
真实 NeoForge **21.11.48 / MC 1.21.11 / JDK21** dev client（ModDevGradle 2.0.151 `runClient` + 进程内 AutoClient，真实配置阶段协商/`unilogin:auth`/GUI/输入/tick），官方 21.11.48 专服 fresh world/DB，端口 **25974/RCON 25976**；最终 HEAD `49f93b9…`（代码 `be48684…`）、clean build jar **`275BE6A4…`**（测试轮 `B4371AB3…`）、**117 tests**。

### 7.1 真客户端修复（真实缺陷）
1. **P0 真客户端启动崩（commit `e6a6a70`）**：`ClientNetworkRegistry.setup` 抛 `IllegalStateException: Some clientbound payloads are missing client-side handlers: [unilogin:auth]`。根因：NeoForge 21.11 `playBidirectional(type, codec, serverHandler)` 3 参重载把 `clientHandler=null`；改 4 参（`NetworkHandler::handle` 双向）。→ 真客户端正常加载、Challenge→hello 成功。
2. **P1 `/login gui` HUD 未清（commit `be48684`）**：错密后 `s.graceDelivered=true`，切 GUI 后 `tickReminders` 仍按 chatActive 重发 title/actionbar → 真客户端 `nv_login_gui_clears_hud` FAIL。修：`chatActive = s.mode != MODE_GUI && (…)` + `sendOpenGui` 清 `graceDelivered`。→ round3 真客户端 PASS。
3. **P2 locked-info Bundle（sec-auditor addendum6，commit `e6a6a70`）**：`LockedPacketFilter.filterOutbound` locked-info 路径递归过滤 `ClientboundBundlePacket` 子包（无变化原样、有变化重建、全丢才 null；PRE_VOID 整包 drop 保留）；`ClientTransportWiringTest` 静态断言。**真客户端 bundle 场景未实测**。
4. 新增 `ClientTransportWiringTest`（2）→ 117 tests；`-Dunilogin.debug.auth` / `-Dunilogin.debug.look` 仅调试用日志（默认关闭）。

### 7.2 真客户端断言结果
- **`nv_void_main`**（1280×720 en，user Neo1211A，fresh world，final jar）：**43 PASS / 6 FAIL**；round2（修 GUI 前，另随机世界）**46 PASS / 6 FAIL**。
  - PASS：Challenge→hello（`challenge=true, helloSent=true, mode=2,form=1`）→ModeState/OpenGui→title 10 色/subtitle 纯命令/actionbar attempts 3；default void/SPECTATOR/nonAir=0/otherEntities=0/players=1；**9 项真实按键冻结全部 maxDev=0.00**（W/S/A/D/SPACE/SHIFT/W+SPACE/W+SPACE+SPRINT/W+SPACE+SHIFT）；look-only 位置冻结；RCON `tp 10 90 10` 回锚 dev=0.00；`/register`→overworld/SURVIVAL、HUD 清空、绿字（round2 其后 W moved=6.00）；错密 2→1（1004ms/698ms）；**overworld `/logout` → void/SPECTATOR + Login HUD + 单条 logout + 无踢**（round2/3 均 PASS，无 `Invalid move player packet received`/无 `moved wrongly`）；`/login gui` 打开 AuthScreen in void 且 HUD 清空（round3 修复后）；GUI 填密+submit→overworld；GUI 后 logout 重开 AuthScreen；切 chat→Login HUD；chat `/login`→overworld；LOGOUT2→void；KICK1 attempts 2。
  - FAIL 6：`nv_look_yaw_persists`/`nv_look_pitch_persists`（**harness `setYRot` 在 1.21.11 不生效**：下一 tick 本地 yaw=0；server `[diag][look]` 入站全 yaw=0 → 服务端从未收到非零 look；真鼠标 look **UNVERIFIED**，raw73 look-only PASS）；`nv_overworld_movement_allowed_after_register`（round3 moved=0.20；**round2 同代码 PASS moved=6.00** → 随机出生点地形阻挡）；`nv_gui_login_overworld_movable`（0.02/0.00）、`nv_chat_login_overworld_movable`（0.00）（同一锚点/朝向被地形挡；冻结仍 0.00 → 非输入锁；**部分验证/UNVERIFIED**）；`nv_kick_wrong2_attempts1`（harness 1.3s 发送间隔 → server `[diag][auth] cmdLogin … sinceAcceptedMs=671` < `minSubmitIntervalMs=750` → 按设计限流不减次数；**harness 时序伪影**；副作用：真客户端 KICK3/DisconnectedScreen **UNVERIFIED**，raw command fail3 已验）。
- **`nv_zh`**（854×480、`lang:zh_cn`、user NeoZ1211）：**15/15 PASS** — window=854x480/logical=427x240、nonAir=0、`[ 注册 ]` 4 色、`/register <密码> <确认密码>`、`剩余时间：60 秒 · 剩余次数：3`、titleW/subW/abW 适配；迟到 `en_us`→整组英文、再 `zh_cn`→整组中文、attempts 3 保持、仍 void/SPECTATOR。**中文错密次数 2→1 / 中文 GUI 布局未在真客户端断言**（raw69-zh 已验）。
- **`nv_lock`**（`isolationMode=lockdown` 重启，user NeoLock1211）：**5/5 PASS** — title 10 色、subtitle、actionbar attempts3、1 秒后 59s 更新。（lockdown 方块/移动/怪物仍由 raw 覆盖：raw-lockdown 69 28/28 + anchor 4/4。）
- **`/logout` P0 预警**：1.20.6-NeoForge 真客户端被踢在同源移植 1.21.11 上 **未复现**；relock→void 正常、不调用 `restoreFromVoid`、只一次 teleport；真客户端 PASS（见 §7.1/报告 §2.4）。

### 7.3 仍未验证（真客户端）
真鼠标 look；3 次错密→DisconnectedScreen（被 harness 限流时序卡住）；GUI/chat 登录后 W 位移（地形阻挡，round2 `/register` 正对照 PASS）；真客户端 bundle 场景；GUI 眼睛按钮/854×480 GUI 布局/中文 GUI；双人 meta 真客户端（raw82/97 PASS）；怪物 targeting（raw-mob 1/3）；lockdown 方块/移动/怪物真客户端；1.20.6-NeoForge 的 `/logout` 修复（task-167 另一分支）。
## 8. task-178：真客户端第二轮补齐（2026-12-26；flat 世界，854×480）

报告 `client-e2e\REPORT-1.21.11-NeoForge-client-round2.md`；证据 `client-e2e\screenshots\preview17b-1.21.11-NeoForge-275BE6A4\`（15 张截图 + 52/0 harness log + console + server logs + flood 证据）。最终 clean-build jar **`DD9780F0…`**（23,862,624 B，**118 tests**）；真客户端测试轮增量 jar `38533DCB…`（同源码）。flat 世界、端口 26874/26876、user NeoR2C。

### 8.1 新发现并修复的真实缺陷（P1，真客户端）
**锁定 void 时 `onLockedMovePacket` 对“位置未变的 PosRot”也 cancel+teleport → teleport↔PosRot 紧密循环**：
- 修前证据：flat 主场景 50 PASS/2 FAIL；`server log` **18,832 条 `[diag][look]` 入站 move 包/约 60s**（≈300/s，全部 yaw=0），客户端设 look 后下一 tick 被服务器 teleport 重置为 0；`nv_look_*` FAIL。
- 根因：1.21.11 客户端静止也每 ~20 tick 发送 PosRot（positionReminder）；旧 handler 对任何 `hasPosition()` 都 `connection.teleport(spot)`+cancel → 客户端收到 teleport 又发 PosRot → 永动；每次 teleport 把 server yaw(=0) 写回 → 真鼠标 look 永不生效。
- 修：`AuthManager.onLockedMovePacket` 仅 `IsolationPolicy.movedBeyond(packetX,Y,Z, spot, eps)` 为真时才 cancel+teleport；位置未变（只转视角/静止维护包）`return false` 交 vanilla（同 look-only）。测试 `ClientTransportWiringTest.lockedMoveOnlyTeleportsWhenPositionActuallyChanged` → 118 tests。
- 复测：`[diag][look]` 总 **76 条**（修前 18832），**8 条非零**（`hasPos=false hasRot=true yaw=65.00001 pitch=-22.000002`）；`look_after yaw=65.00 pitch=-22.00 yawDiff=0 pitchDiff=0 posDev=0.00`。

### 8.2 第二轮真客户端 `nv_void_main`：**52 PASS / 0 FAIL**（flat、854×480、user NeoR2C）
- **真鼠标 look**（`mc.player.turn((Δyaw)/0.15, (Δpitch)/0.15)` = MouseHandler.turnPlayer 同一 `Entity.turn` 路径；非 setYRot）：yaw 0→65 / pitch 0→-22 保持（+3/6/12/20 tick 与 25 tick 后一致），位置 dev=0，look-only 保持冻结，`[diag][look]` 非零 → **PASS**。
- **3 错踢**（错密间隔按响应后 1.3s；`sinceAcceptedMs` 2443/2050 > 750）：attempts 3→2（1103ms）→1（771ms）→第 3 次 **`DisconnectedScreen`**（`nv_kick_wrong3_kicked`/`nv_kick_wrong3_disconnected_screen` PASS；server `lost connection: Too many failed password attempts. Connection closed.`）。
- **认证后可动（flat）**：`/register` W→ **moved=6.00**；GUI 登录后 W→ **4.92**；CHAT 登录后 W→ **4.49**；FREEZE 9 项仍全 **maxDev=0.00** → 全 PASS（round3 的 MOVE_OK/GUI_MOVE/CHAT_MOVE FAIL 全部解决）。
- **GUI/眼睛/布局**：`/login gui`→AuthScreen+HUD 清；`passwordEye` 点击 `passwordRevealed` false→true→false、label Show→Hide→Show、值保留 → PASS；854×480 logical 427×240、5 children 全在界内（fieldW=220 inputW=198）→ PASS。
- 其余（Challenge→hello/title 10 色/subtitle/actionbar3/void/SPECTATOR/nonAir=0/entities=0/players=1/RCON tp 回锚/logout→void+Login HUD+单条/register green/错密 2→1/GUI 登录/GUI 后 logout AuthScreen/chat switch/chat login/LOGOUT2）全部保持 PASS；`/logout` 无 Invalid move/无被踢。

### 8.3 仍未验证（task-178）
- **true bundle 动态**：未构造/强制真客户端 bundled metadata → 递归 Bundle 仍仅静态/单测 + raw82/97 非 bundle 路径 → 动态 UNVERIFIED。
- **双人 meta 真客户端**（Tab only self / sidebar / bossbar / team → auth → logout → login）：未跑（raw82/97 已验非真客户端）→ UNVERIFIED。
- **显式 lockdown 真客户端 方块/移动/怪物**：未跑（task-166 仅 `nv_lock` title/actionbar 5/5 旧 jar；lockdown 其余仍 raw 证据）→ UNVERIFIED。
- **真客户端 zombie 30s 免伤/auth 后伤害**：未跑（raw-mob 1/3 部分）→ UNVERIFIED。
- **中文 GUI / 854×480 中文 GUI 布局**：未跑（en_us 854×480 GUI 已验；zh 文本场景 task-166 `nv_zh` 15/15）。

---

## 9. task-236：join-time 预置 metadata 泄漏 + auth resync 前 pre-clear（2026-12-26）

- 缺陷来源：task-222 RISK-B 静态（`AuthManager.resyncVisibilityAfterAuth` 直接 create、无 pre-clear；task-236 任务书 L3586/首 create L3609）+ task-227 26.4.1-NeoForge 真客户端实证同类（join 前预置 team/objective/sidebar/bossbar → locked 可见 sidebar/objective 泄漏 → `/register` 后 duplicate team/objective → `Network Protocol Error` 断线）。
- 修复（`src/main/java/io/github/codfish789/unilogin/core/AuthManager.java`，+109 行）：
  1. 新增 `clearClientMetadataBeforeAuthRestore(ServerPlayer p)`：metadata-only（team `createRemovePacket`；每 objective `listPlayerScores`→`ClientboundResetScorePacket(owner,obj)` + `ClientboundSetObjectivePacket(obj,1)`；全部 `DisplaySlot.values()`→`ClientboundSetDisplayObjectivePacket(slot,null)`；viewer bossbar `createRemovePacket(bar.getId())`）；`isVoidIsolationEnabled()` 门控、逐项 best-effort；**不发 PlayerInfoRemove/Update、不动 Tab/beginMetadataSync/服务端状态/viewer 集合**。
  2. `resyncVisibilityAfterAuth`：bypass 置位 + `srv` 非空后、任何 resync 包之前先调用 `clearClientMetadataBeforeAuthRestore(p)`；随后原 player-list/`getStartTrackingPackets`/team `createAddOrModifyPacket(team,true)`/bossbar `createAddPacket` 恢复不变。
  3. `handleJoin`：`sessions.put(uuid, s)`（UNAUTHENTICATED）之后、`submitAuth` 之前，在 `s.isolationListSyncBypass=true`（try/finally 恢复）下调用同一 helper，清掉 `PlayerLoggedInEvent` 早于 session 已下发到客户端的 join-time 预置 metadata（locked 隐藏）。EXEMPT 路径与 `/logout` 的 `hideOtherInfoOnRelock` 不变。
- 测试：新增 `MetadataPreclearOrderTest` 4 tests（源码序 preclear 在 list/startTracking/team/bossbar create 之前；helper metadata-only 且不含 PlayerInfoRemove/Update、beginMetadataSync 等；join clear 在 sessions.put 后、submitAuth 前且 under bypass；relock 清不变）。`gradlew test --offline` → **122 tests / 0 failed**（118+4）。
- 构建：`gradlew clean build --offline` → `build/libs/UniLogin-1.0.0-1.21.11-NeoForge.jar` **23,863,528 B**，SHA-256 `2FA168FB711A818EE5DF8A33F30DF3B402BA9E9AFE40C58CEA9B0CC4F3B34B06`。
- 未验证（本轮 time-box）：**未重跑 raw（69 28 / 82 8 / 97 10 等）与 task-166/178 真客户端 harness** → 本分支修复后的 metapre/meta 真客户端与 raw 回归 **UNVERIFIED**（task-166/178 的 PASS 为修前状态）；待后续复测。


---

## 10. task-246：task-236 运行期复测（1.21.11-NeoForge，2026-12-26）

- 被测：HEAD `55d8879585ede8810601b4a8e2600353aaf3f4` / jar `2FA168FB711A818EE5DF8A33F30DF3B402BA9E9AFE40C58CEA9B0CC4F3B34B06`；真实 **NeoForge 21.11.48 / MC 1.21.11 / JDK21** `runClient`（scratch `impl-1211-neoforge\client-run`，同步 task-236 `AuthManager.java`；`NeoAutoClient` 新增 `nv_metapre` / `nv_meta` 场景）＋官方 21.11.48 专服（端口 26874 / RCON 26876，`unilogin-e2e`，fresh world/DB，新 jar 装入 `runtime-1211-neo\server\mods`）。
- 证据：`D:\Project\UniLogin-scratch\runtime-2641\evidence\task-246\12111\`（harness.log/result/client console/server log/rcon）。

| 场景 | 结果 | 关键观测（harness META 行） |
| --- | --- | --- |
| **metapre** `nv_metapre` / tag t246pre：启动前 RCON 预置 team red/objective kills/sidebar kills/bossbar TestBoss；join 后 locked 再 RCON `team join red NeoMeta` + `kills 7` + `bossbar set test players NeoMeta` | **5/5 PASS** | `META_JOINED` teams=0 sidebar=null objectives=0 bossbars=0；`t=171 META_LOCKED_BEFORE team=null teams=0 sidebar=null objectives=0 sidebarScores=0 bossbars=0`；`t=331 META_LOCKED_AFTER_RCON` 全 0（**无 leak**）；`t=359 META_AUTH_OK`（无 kick）；`t=384 META_RESTORED team=red teams=1 sidebar=kills objectives=1 sidebarScores=1 bossbars=1`；`t=387 void`；`t=417 META_AFTER_LOGOUT` 全 0；`t=433 relogin OK`；`t=463 META_AFTER_LOGIN` 全恢复 → `SCENARIO_RESULT checksPass=5 checksFail=0` |
| **meta** `nv_meta` / t246meta：join 后 locked 才 RCON 创建全部（含 join/score/viewers） | **5/5 PASS** | `t=133 META_LOCKED_BEFORE` 全 0；`t=293 META_LOCKED_AFTER_RCON` 全 0；`t=311 META_AUTH_OK`；`t=336 META_RESTORED` 全 1；`t=338 void`；`t=368` 全 0；`t=412` 全恢复 → `checksPass=5 checksFail=0` |
| **main** `nv_void_main` / t246main（`/register`、`/logout`、错密 2→1、`/login gui`、GUI 后 `/logout`、chat 切换、look/freeze 等） | **首跑 43 PASS / 1 FAIL；同配置重跑 52 PASS / 0 FAIL** | 首跑唯一 FAIL：`nv_gui_logout_reopens_authscreen_in_void` timeout — client `Client disconnected with reason: Invalid move player packet received`（`/logout` 紧接 GUI_MOVE 后，relock→void teleport 与客户端 move 包竞态；task-166/178 记录过的同类 relock/move race，非 task-236 改动路径）；重跑 `t246main2` 同配置 **52/0 PASS**（包含 `nv_gui_logout_reopens_authscreen_in_void` PASS）。 |
- 客户端日志：metapre/meta 两轮 `already exists` / `Requested creation` / `Network Protocol Error` / `Failed to handle packet` = **0**；main 重跑 **0**（首跑为上述 Invalid move 断线）。
- 依旧未验证：1.21.11 raw 套件（69 28 / 82 8 / 97 10 等）本轮未跑；1.21.1 真客户端未跑（无 harness）。
- 另见 task-246 报告 `runtime-2641\REPORT-2641-meta-preclear.md` §7。

## 11. task-251 ①：1.21.11-NeoForge relock/move race — MoveGuardPolicy 线程门控 + 真客户端 stress（2026-12-26）

### task-251 ① 1.21.11-NeoForge relock/move race（task-246 main 首跑 43/1：`Invalid move player packet received`）
- **证据**：task-246 `nv_void_main` 首跑 43/1，唯一 FAIL `nv_gui_logout_reopens_authscreen_in_void` timeout，client `Client disconnected with reason: Invalid move player packet received`（`/logout` 紧接 GUI_MOVE 的 relock teleport 与客户端 move 包竞态）；同配置重跑 52/0。证据 `runtime-2641\evidence\task-246\12111\main-run1-*.log`。
- **根因（与 1.20.6-NeoForge task-167 P0 同类）**：`ServerGamePacketListenerImplMixin.unilogin$lockedMove` 是 `@Inject(method="handleMovePlayer", at=HEAD, cancellable=true)`，在 vanilla `PacketUtils.ensureRunningOnSameThread` **之前**、**Netty 线程**上执行；此前无条件调用 `auth.onLockedMovePacket(p, packet)` → `player.connection.teleport(...)`（`++awaitingTeleport` / `awaitingPositionFromClient` + 发 `ClientboundPlayerPositionPacket`）。它与服务端线程 `/logout` relock 自己发的 teleport 并发：两线程对同一 `awaitingTeleport` 读改写可产生同 id 的两次 position 包；真客户端两次都 accept → 第二个 `ServerboundAcceptTeleportationPacket` 在 `awaitingTeleport` 匹配但 `awaitingPositionFromClient` 已 null → vanilla `handleAcceptTeleportPacket` 以 `Invalid move player packet received` 断线。task-178 只修了未变 PosRot 循环（movedBeyond only-moved snap），**没有线程门控**。1.21.1-NeoForge 已有 task-182 同款 `MoveGuardPolicy` 加固，1.21.11 漏移植。
- **修复**：
  - 新增 `io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy`：`decide(locked, onServerThread)` → `PASS`（未锁）/ `DEFER_TO_SERVER_THREAD`（锁 + 非服务端线程；不 cancel/不改状态，靠 vanilla `ensureRunningOnSameThread` 重调度到服务端线程后 HEAD 再次进入）/ `HANDLE_NOW`（锁 + 服务端线程）。
  - `ServerGamePacketListenerImplMixin.unilogin$lockedMove`：先 `boolean locked = auth.isLocked(p.getUUID()); MoveGuardPolicy.Decision decision = MoveGuardPolicy.decide(locked, auth.isServerThread());`；`decision != HANDLE_NOW` 直接 return（不调用 `onLockedMovePacket`、不 `ci.cancel()`、不改 look）；只有 `HANDLE_NOW` 才调用 `auth.onLockedMovePacket(p, packet)` 并在 true 时 `ci.cancel()`。mixin 不直接 teleport / 不手工 `server.execute`（严格靠 vanilla 重调度）。
  - `onLockedMovePacket` 的 task-178 `IsolationPolicy.movedBeyond(..., VOID_MOVE_EPSILON)` 门控保持不变：仅实际移动才 cancel+snap，未变 PosRot 放行（保持 look 持久）。
- **测试**：新增 `MoveGuardPolicyTest` **6**（decision 矩阵 4：off-thread locked→DEFER、server-thread locked→HANDLE_NOW、unlocked→PASS 任意线程、矩阵完备；mixin 源码序 pin：`MoveGuardPolicy.decide(locked, auth.isServerThread())` 早于 `onLockedMovePacket`，`decision != HANDLE_NOW` early-return 在调用/取消前，mixin 无 `connection.teleport`/`server.execute`；`onLockedMovePacket` 仍 `movedBeyond` → `!moved` early-return 后才 teleport）。tests 122→**128**。
- **验证**：clean build 通过（`--offline clean build -x test`；`--offline test` 128/128 PASS）。**真客户端 stress**：把本修复同步进 1.21.11 client harness（task-246 同一 `impl-1211-neoforge\client-run`），服务端 `impl-1211-neoforge\runtime-1211-neo\server` 换新 jar + 全新 world/config，跑 3 轮 `nv_void_main`（新用户 `Nv251A`/`Nv251B`/`Nv251C`；每轮含 GUI_MOVE→LOGOUT、GUI logout、chat／`/l` 登录、错密、同 JVM 重连等多个 relock+move 循环，合计 ~15–18 次）：**3/3 轮 52 PASS / 0 FAIL**（`t251-stress1`、`t251-stress-Nv251B`、`t251-stress-Nv251C`；日志 `impl-1211-neoforge\logs\t251-stress*-client.log`、`t251-stress*-harness.log`、server `server-logs\t251-12111-stress.log`）。修复前 task-246 为 1/2 次断线（43/1 → 重跑 52/0）；修复后 3 连跑无断线（race 为间歇性，统计上非绝对证明；静态根因与 1.20.6 task-167/1.21.1 task-182 相同）。1.21.11 raw 本轮未跑（UNVERIFIED-pending）。新 jar：**`UniLogin-1.0.0-1.21.11-NeoForge.jar`，23,865,480 B，SHA-256 `B980EAE8BE2EC2A2D55B3CD48FF7CA572475FEE0F3C8096622BFF2096051F444`**。

## 12. follow-up F：`issueChallenge` suppressNextGuide 的 `graceDelivered` 无条件置位（sec-auditor P2，同 1.20.4/1.20.6 task-167 follow-up；2026-12-26）

- **缺陷**：`issueChallenge` 的 `if (s.suppressNextGuide)` 分支原无条件 `s.graceDelivered = true;`。`tickReminders` 的 `chatActive` 依赖 `graceDelivered`（`s.mode != MODE_GUI && (s.graceDelivered || s.mode == MODE_CHAT)`）；兼容客户端在 CHAT → `/login gui` 切 GUI + `clearTitle` 清 HUD 后，陈旧 `graceDelivered=true` 使 `chatActive` 恒真 → `tickReminders` 又 `sendPersistentTitleStart` 重发持久 title/subtitle/actionbar → 真客户端 `nv_login_gui_clears_hud` FAIL（1.20.4/1.20.6 已修；1.21.11 漏移植）。
- **修复**（AuthManager `issueChallenge`）：`suppressNextGuide` 分支保留 `s.graceStartTick = -1;`（仍阻止延迟 no-client grace guide），仅 **`if (!s.clientCompatible) { s.graceDelivered = true; }`**；兼容客户端不置位（CHAT 模式重发提醒仍由 `mode == MODE_CHAT` 决定；GUI 模式 `chatActive=false` → 清 HUD 后不再重发）。`else` 分支（正常 grace）`graceStartTick=tickCount; graceDelivered=false` 不变；nohello/vanilla 路径保持 `graceDelivered=true`。其它 `graceDelivered=true` 站点（incompatible 降级、!wasCompatible relock）已本就 guard。
- **测试**：新增 `LoginGuiGraceDeliveryTest` **4**（compatible 不置 grace + 仅有 `!clientCompatible` 内一处赋值 + `graceStartTick=-1`；nohello 保持 grace；else 正常 grace 路径；`chatActive` 派生 pin + GUI 模式 `clearTitle`）。tests 128→**132**。
- **验证**：`--offline test` **132/132 PASS**；clean build。**真客户端**：把本修复同步进 `impl-1211-neoforge\client-run`（task-166/178/251 同一 1.21.11 harness），服务端 `runtime-1211-neo\server` 换新 jar + 全新 world/config，跑 `nv_void_main`（用户 Nv251F）：**52 PASS / 0 FAIL**；`nv_login_gui_clears_hud` PASS（title/subtitle/actionbar 全空、colors=[]）且 `nv_gui_login_clears_hud` PASS（`logs\t251f-main-harness.log`、`t251f-main-client.log`；server `server-logs\t251f-12111-main.log`）。**metapre/meta 本轮未重跑**（时间盒；本改动仅在 CHAT `/logout` 的 suppressNextGuide 路径可达，fresh-join metapre/meta 不经过；task-246/251 的 metapre 5/5 + meta 5/5 保持先前 jar 结果）→ 本 jar 的 metapre/meta 记 UNVERIFIED-pending；**1.21.11 raw 未重跑**。
- 新 jar：**`UniLogin-1.0.0-1.21.11-NeoForge.jar`，23,865,483 B，SHA-256 `5462FA330B470E0454C10161F6D7B2D71F34FCCB421B1E89C5594B171C636F1E`**。

## 13. follow-up H：1.21.11-NeoForge 移植 stale-teleport look guard（同 1.17.1 follow-up G；2026-12-26）

- **缺陷（同源）**：`AuthManager.onLockedMovePacket` 在 `movedBeyond` 判定**之前**无条件 `player.setYRot(packet yaw)/setXRot`，并以 `packet.getYRot(...)` 作为 `connection.teleport(...)` 的 yaw。跨维度 relock 后客户端在锚点 teleport 生效前会短暂发一个 **stale respawn PosRot**（void 维度 spawn (8.5,65,8.5)、默认 yaw -180、hasRot=true；1.17.1 G 服务端 debug 实证同包），该包远距 anchor → 被当 moved → 采用其 yaw → 锁定期 look 0→-180（task-246 main r2 单次 `look=180` 疑同源）。
- **修复**：
  - `MoveGuardPolicy` 新增 `STALE_TELEPORT_DISTANCE = 64.0` 与 `shouldAdoptPacketLook(movedDistanceFromAnchor)`（仅 ≤64 近锚点移动采用包内 look；远距/NaN/Inf stale teleport artifact → 用 server 当前(锚点) look）。
  - `onLockedMovePacket` 重构：先算 `movedBeyond`/`movedDistance` → `adoptPacketLook = shouldAdoptPacketLook(movedDistance)` → 仅 `adoptPacketLook && hasRotation && finite` 才 `setYRot/setXRot`；`!adoptPacketLook` 时 `yaw=player.getYRot(); pitch=player.getXRot()`；仅 `hasPosition && moved` 才 `connection.teleport(spot..., yaw, pitch)` 并 cancel。→ 近锚点按 W+鼠标 look 仍生效（沿用包 look）；未变 PosRot/look-only 仍放行 vanilla；task-251 线程门控（mixin `MoveGuardPolicy.decide(locked, auth.isServerThread())`）/task-178 movedBeyond only-moved snap 不变。
  - 既有源码 pin `ClientTransportWiringTest.lockedMoveOnlyTeleportsWhenPositionActuallyChanged` 与 `MoveGuardPolicyTest.onlyMovedPositionsAreSnappedAfterThreadGateIsIntroduced` 适配新结构（`if (hasPosition && moved) {` 仍断言 movedBeyond→teleport 顺序）；新增 `RelockStaleLookPolicyTest` **4**（near/far/NaN 矩阵；源码序 pin：movedBeyond→movedDistance→shouldAdoptPacketLook→gated setYRot→teleport，packet yaw 仅读取 1 次、setYRot 1 次；mixin 线程门控保留）。tests 132→**136**。
- **验证**：`--offline clean build` **BUILD SUCCESSFUL，136/136 tests**。**真客户端 `nv_void_main` 2 轮**（新 jar + 全新 world/config，用户 `Nv251H`/`Nv251I`；每轮含 GUI logout→login、chat `/login`、`/l`、错密、同 JVM 重连等多个 relock 循环）：**2/2 轮 52 PASS / 0 FAIL**；`nv_login_gui_clears_hud` PASS（`logs\t251h-main-harness.log`、`t251h-main2-harness.log`）。1.21.11 raw 本轮未跑；metapre/meta 本 jar 待 impl-2641-fabric 复测（前一轮 F jar 5462FA33 上 metapre/meta 已 5/5+5/5 PASS）。1.17.1 G 已独立修复并真客户端 21/21 PASS。
- 新 jar：**`UniLogin-1.0.0-1.21.11-NeoForge.jar`，23,865,851 B，SHA-256 `60D6B5C7F215F5BFBD543B60970A9B2DFC542F07F15DE19D960A29540C759D94`**。

## 14. follow-up H 真客户端 metapre/meta 回归：PASS×2（jar `60D6B5C7…` / HEAD `feba0e0`，136 tests；impl-2641-fabric，2026-12-26）

- 新 jar `60D6B5C7F215F5BFBD543B60970A9B2DFC542F07F15DE19D960A29540C759D94` 换入 `runtime-1211-neo\server\mods`；client-run 同步 `AuthManager.java`+`MoveGuardPolicy.java`（725e6be..feba0e0）与 task-246 `nv_metapre`/`nv_meta` 场景；fresh world/config，26874/26876。
- **metapre t251hpre 5/5 PASS**：t=110 LOCKED_BEFORE `team=null teams=0 sidebar=null objectives=0 sidebarScores=0 bossbars=0` → pause RCON join/score/viewers → t=270 仍全 0 → t=282 AUTH_OK → t=307 RESTORED `team=red teams=1 sidebar=kills objectives=1 sidebarScores=1 bossbars=1` → t=339 AFTER_LOGOUT 全 0 → t=380 AFTER_LOGIN 全恢复。
- **meta t251hmeta 5/5 PASS**：t=132/292 全 0 → t=304 AUTH_OK → t=329 RESTORED 全 1 → t=361 全 0 → t=402 全恢复。
- 两 client 日志 `already exists`/`Requested creation`/`Network Protocol Error`/`Failed to handle packet` = 0。证据：`runtime-2641\evidence\task-251H\12111\`（10 files）、`REPORT-2641-meta-preclear.md §9`。→ follow-up H stale-teleport look guard 在 metapre/meta 场景无回归；**1.21.11 raw 仍未跑**；1.21.1 真客户端无 harness UNVERIFIED。
