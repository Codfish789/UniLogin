# UniLogin 分支契约声明 — `1.16.5-Fabric`

本文件声明本分支对冻结契约与统一 UX 标准的遵循关系及允许的 1.16.5/Fabric 适配差异。完整契约原文在 `docs/contracts/`（主分支冻结基线 `406c08b`，未修改）；统一体验增补见 `docs/UX_STANDARD.md`。

| 项 | 值 |
| --- | --- |
| 分支 | `1.16.5-Fabric`（独立 orphan 历史；禁止跨分支 merge/rebase/cherry-pick） |
| Spec Version | `1.0` |
| Protocol Version | `1`（通道 `unilogin:auth`；线上 `[discriminator u8 = messageType] || appFrame`） |
| Schema Version | `1`（SQLite 默认；MySQL/MariaDB/PostgreSQL/H2 代码路径；默认表前缀 `unilogin_`） |
| API Version | `1.0.0`（`io.github.codfish789.unilogin.api`） |
| Mod Version / Mod ID / groupId | `1.0.0` / `unilogin` / `io.github.codfish789` |
| 游戏 / 加载器 | Minecraft `1.16.5` / Fabric Loader `0.16.14` + Fabric API `0.42.0+1.16` |
| 编译目标 | Java 8 / class major `52`（Gradle 8.8 + Loom 1.7.4 + Yarn 1.16.5+build.10；构建 JDK 17） |
| 产物 | `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar` — 唯一 Universal Jar（dedicated server + 可选客户端；不 shade Minecraft/Fabric API） |
| 许可 | MITNC-1.0（`LICENSE`；SPDX `LicenseRef-MITNC-1.0`） |
| 作者 | Codfish789 <codfish@codfish.top> |

## 1. 契约范围

- **协议**：实现 Protocol 1 全部 S2C/C2S 消息（Challenge、ClientHello、ModeSwitch、AuthSubmit、ModeState、OpenGui、AuthResult、Kick、Error）、RSA-2048 OAEP-SHA-256（显式 MGF1-SHA-256）+ AES-128-GCM（16-byte key、12-byte IV、128-bit tag、AAD=`unilogin:auth:v1`||requestId）、一次性 nonce 原子消费/轮换/防重放、状态机/在途锁/冷却/宽限降级/超时退出；与 `docs/contracts/protocol-vectors.json` 字节一致（`ProtocolVectorsTest` 通过）。
- **Schema 1**：`accounts` / `ip_bans` / `pending_restore` / `meta`，默认表前缀 `unilogin_`，SQLite WAL + 写串行队列 + 只读连接 + 停服排空/checkpoint + Fail-Closed；其他 JDBC 后端代码路径保留（本轮未实机连接验证）。
- **API 1.0.0**：`UniLoginAPI` 静态入口、事件（PreAuth 可取消、AuthSuccess、AuthFailure、Register、Logout）、`AuthSource`/`AuthState`/`AuthMethod` 等枚举与 `PremiumVerifier` SPI；不暴露哈希/盐/密钥/令牌。
- **运行时**：默认值遵循 `docs/contracts/RUNTIME.md`，并由 `ConfigAndUtilTest` 固定。用户可见规则的增补以 `docs/UX_STANDARD.md` 为准。

## 2. 统一 UX 标准增补（协议/Schema/API 主契约未变）

- 新配置键（写入 `config/unilogin/config.json` → `protocol`）：
  - `chatReminderIntervalSeconds` 默认 `10`（`0` 仅关闭周期提醒，初始 guide 仍发）；
  - `chatReminderDisplay` 默认 `"title"`（`title` / `chat`，大小写不敏感；非法回退 `title`+WARN）；
  - `isolationMode` 默认 **`"void"`**（`void` / `lockdown`，大小写不敏感；缺失/非法回退 **`void`**+WARN；`lockdown` 为显式可选旧模式；`safeSpawn`/`inventoryBackup` 与 void 同开回退 lockdown+WARN，默认关闭）。
- 提醒（task-69/71）：1.16.5 无 `OverlayMessageS2CPacket`，**actionbar 使用 `TitleS2CPacket(Action.ACTIONBAR, Text)`**，清空用 `TitleS2CPacket(Action.CLEAR)` + 空 actionbar；title 常驻（`TitleFade(0, 1_000_000, 0)`）；subtitle 仅命令（10 语种去秒数）；actionbar 新增 `unilogin.reminder.actionbar`（10 语种，总 **167 keys** parity，`{seconds}`/`{attempts}`），显示真实剩余次数并每秒刷新；迟到/切换 `ClientSettings` locale 即时重发 title+subtitle+actionbar 三件套；无 ClientHello 宽限后同样通过原版包发送；踢出前先 ClearTitle+空 actionbar 再 Kick/Disconnect（`isolationVoidDisconnecting` drain 窗口）。
- 默认 `void` 隔离（task-73/76）：纯数据资源 `data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`（1.16.5 `dimension` + `dimension_type` 注册表格式；flat 生成器 + `minecraft:the_void` + 空 layers/structures），无 Java 维度注册；SPECTATOR + 固定虚空点 + **移动完全冻结**（服务端每 tick/每次位置包立即拉回、无 250ms 节流；look-only 放行并同步锚点朝向；`ClientPlayerEntityMixin` 在 `tickMovement` 的 `Input.tick(Z)V` AFTER + TAIL 清本地输入；`/tp`、`/execute` 等由 tick 拉回）；`lockdown` 显式可选回归。
- 安全（task-76/81/82/91）：C2S allowlist（6 允许 + 39 个 handler HEAD cancel，含 `onSpectatorTeleport`）；pre-void 46 类世界数据出站过滤（join→void 0 overworld chunk/light/spawn/position）；锁定期间仅自己 PlayerList、隐藏 Team/Scoreboard/BossBar/header-footer/他人聊天与 join-leave-death；1.16.5 晚到的 `spawn_position`/`world_border` 锁定期间丢弃、认证后重发；dup 在 `ServerLoginNetworkHandler.acceptPlayer` HEAD 前置拒绝（旧会话保留）；`onServerStarted` 补注册别名；认证恢复 PlayerList+Team+Scoreboard+BossBar（`BossBarS2CPacket(ADD,bar)` 直发）；`/logout` 主动清除已下发 Team/Scoreboard/BossBar 并移除他人；无新增数据库表/列，不改变协议字段/错误码。
- 其它用户可见规则以 `docs/UX_STANDARD.md`（main 最新副本）为准；本文件只声明对冻结 Protocol 1 / Schema 1 / API 1.0.0 的遵循与本分支允许的适配差异。

## 3. 加载器适配与偏差

- **通道/封套**：Fabric 1.16.5 通过 `ServerPlayNetworking`/`ClientPlayNetworking` 的原始 `PacketByteBuf` 收发，载荷字节即 `[messageType u8] || appFrame`（无额外长度/类型前缀）；`unilogin:auth`。
- **Fabric API 依赖**：1.16.5 Fabric API `0.42.0+1.16` 为模块化发行；`fabric.mod.json` 声明 `"fabric": "*"`（旧版 Fabric API 核心 mod id）。运行需 Fabric API 0.42.0+1.16 全部所需模块（安装说明见 `README.md`/`docs/VERIFICATION.md`）。
- **Java 8**：核心/API/测试自 1.20.1 参考实现降级为 Java 8 语法/API（`J8` 辅助）；使用 Gson 2.8.0（MC 1.16.5 自带）兼容写法。
- **1.16.5 dedicated server 精简类**：
  - 旧基线：`Formatting.byCode(char)`、`Style.withUnderline(Boolean)`、`HungerManager.setSaturationLevel(float)` 在专用服务端 jar 中不存在（client-only）；本分支以本地 `&` 色码表 + `Style.withFormatting(UNDERLINE)` 替代前两者；保护 tick 不强制饱和值（保持饱食度 20）。
  - retrofit 新发现：专用服务端 jar 亦缺少 `GameMessageS2CPacket.getMessage()/getLocation()/getSender()`、`PlayerListS2CPacket.getEntries()/getAction()`（仅客户端处理器使用的 getter）。新增 `GameMessageS2CPacketAccessor`/`PlayerListS2CPacketAccessor` Mixin 字段访问；`ClientConnection.disconnect(Text)` 在 login 阶段发的是 play Disconnect 包，dup 拒绝改用 `ServerLoginNetworkHandler.disconnect(Text)`（`LoginDisconnectS2CPacket`）；锁定期间在 `ServerPlayNetworkHandler.tick()` 清 stale `floating/floatingTicks` 以免 SPECTATOR void 中约 4s 后被 “floating too long” 误踢；踢出先发本地化 Disconnect 再服务端 restore（避免 TeleportConfirm 竞争 ECONNRESET 吞踢出文本）。
- **未验证/未承诺**：真实 1.16.5 客户端 GUI/眼睛按钮/小窗视觉/10 语种渲染/本地键盘冻结（`ClientPlayerEntityMixin` `Input.tick` AFTER 需真客户端按住键实测 maxDev=0.00）/真客户端 `/logout` 清除视觉；1.16.5 跨加载器互通；非 SQLite 后端实机；`void` 与 `pending_restore`/`safeSpawn`/`inventoryBackup` 组合；管理员 `/execute in overworld run tp` 的 1 tick 窗口（已验证 tick 立刻拉回，但该窗口内是否发出 overworld Respawn 未做零泄漏断言）。均为 **UNVERIFIED**（详见 `docs/VERIFICATION.md`）。

## 4. 仓库与交付

- 根目录：`LICENSE`、`README.md`、`CONTRACT.md`、`.gitignore`、Gradle wrapper（`gradlew`、`gradlew.bat`、`gradle/wrapper/`）、`build.gradle`、`settings.gradle`、`gradle.properties`。
- `docs/contracts/` 与 `docs/UX_STANDARD.md` 为原样副本；`docs/VERIFICATION.md` 记录实际构建/测试/服务端/raw E2E 证据和未验证项；`e2e/` 为可复现的 raw 客户端/审计脚本。
- 构建产物不入库；提交者固定 `Codfish789 <codfish@codfish.top>`；推送至 `origin 1.16.5-Fabric`；发布 tag 由 lead 验收后按 `v1.0.0+1.16.5-Fabric` 规则创建。
