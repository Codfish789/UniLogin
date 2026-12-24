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
  - `isolationMode` 默认 `"lockdown"`（`lockdown` / `void`，大小写不敏感；非法回退 `lockdown`+WARN）。
- 1.16.5 无签名聊天：非命令聊天在 `ServerPlayNetworkHandler.onGameMessage` HEAD 取消（不重写消息）；命令白名单同一入口处理。
- `void` 隔离新增纯数据资源：`data/unilogin/dimension/void.json`、`data/unilogin/dimension_type/void.json`（1.16.5 `dimension` + `dimension_type` 注册表格式；flat 生成器 + `minecraft:the_void` + 空 layers/structures）。不新增数据库表/列，不改变协议字段/错误码。
- 1.16.5 视觉提醒直接使用原生 `TitleS2CPacket`（action TITLE/SUBTITLE/TIMES/CLEAR）；与 1.20.1 的语义等价（常驻 stay=1,000,000 ticks、秒级副标题刷新、认证/开 GUI 清除）。

## 3. 加载器适配与偏差

- **通道/封套**：Fabric 1.16.5 通过 `ServerPlayNetworking`/`ClientPlayNetworking` 的原始 `PacketByteBuf` 收发，载荷字节即 `[messageType u8] || appFrame`（无额外长度/类型前缀）；`unilogin:auth`。
- **Fabric API 依赖**：1.16.5 Fabric API `0.42.0+1.16` 为模块化发行；`fabric.mod.json` 声明 `"fabric": "*"`（旧版 Fabric API 核心 mod id）。运行需 Fabric API 0.42.0+1.16 全部所需模块（安装说明见 `README.md`/`docs/VERIFICATION.md`）。
- **Java 8**：核心/API/测试自 1.20.1 参考实现降级为 Java 8 语法/API（`J8` 辅助）；使用 Gson 2.8.0（MC 1.16.5 自带）兼容写法。
- **1.16.5 dedicated server 精简类**：`Formatting.byCode(char)`、`Style.withUnderline(Boolean)`、`HungerManager.setSaturationLevel(float)` 在专用服务端 jar 中不存在（client-only）。本分支以本地 `&` 色码表 + `Style.withFormatting(UNDERLINE)` 替代前两者；保护 tick 不强制饱和值（保持饱食度 20）。不改变对外行为语义，见 `docs/VERIFICATION.md` §字节码链接审计。
- **未验证/未承诺**：真实 1.16.5 客户端 GUI/本地 ghost 封锁/小窗视觉、1.16.5 跨加载器互通、非 SQLite 后端实机、`void` 与 `pending_restore`/`safeSpawn`/`inventoryBackup` 组合，均为 **UNVERIFIED**（详见 `docs/VERIFICATION.md`）。

## 4. 仓库与交付

- 根目录：`LICENSE`、`README.md`、`CONTRACT.md`、`.gitignore`、Gradle wrapper（`gradlew`、`gradlew.bat`、`gradle/wrapper/`）、`build.gradle`、`settings.gradle`、`gradle.properties`。
- `docs/contracts/` 与 `docs/UX_STANDARD.md` 为原样副本；`docs/VERIFICATION.md` 记录实际构建/测试/服务端/raw E2E 证据和未验证项；`e2e/` 为可复现的 raw 客户端/审计脚本。
- 构建产物不入库；提交者固定 `Codfish789 <codfish@codfish.top>`；推送至 `origin 1.16.5-Fabric`；发布 tag 由 lead 验收后按 `v1.0.0+1.16.5-Fabric` 规则创建。
