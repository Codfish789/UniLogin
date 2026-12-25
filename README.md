# UniLogin — Minecraft 1.13.2 Fabric（Legacy Fabric）

UniLogin 是面向 Minecraft 服务端的权威登录保护 Mod：未认证玩家被锁定在原位（`lockdown`），提供
RFC 风格加密登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、`$unilogin$bcrypt-sha256$` 密码存储、
账号/IP 维度临时封禁、IP 会话、SQLite WAL 持久化与多 JDBC 后端。本分支（task-132）是
**Legacy Fabric 的唯一保留目标**：Minecraft **1.13.2**（protocol **393**）/ Fabric Loader **0.18.3** /
Mixin；由 1.13.2-Forge 重建的核心与本分支新写的 Fabric 平台层组成。

- 分支：`1.13.2-Fabric`（**独立 orphan**，与 main 及其他分支无共同历史；未 merge/rebase/cherry-pick）。
- 交付物：唯一 Universal Jar **`build/libs/UniLogin-1.0.0-1.13.2-Fabric.jar`**。
- 最终实测证据、未验证项与限制见 [docs/VERIFICATION.md](docs/VERIFICATION.md)；契约声明见
  [CONTRACT.md](CONTRACT.md)。

## 1.13.2 隔离口径（用户 2026-12-26 范围裁决，如实披露）

- `unilogin:void` 空维度**只能由数据包（datapack）维度 JSON 定义**，不得由服务端 Java 注册维度，
  也不得用原版维度（末地/下界/主世界远坐标）等效/冒充。
- **Minecraft 1.13.2 没有 datapack 维度机制**（`data/<ns>/dimension` 自 1.16.2 才有；yarn 1.13.2 的
  `DimensionType` 仍是固定三值）。因此本分支 **不实现 `void`**：不注册 Java 维度、不使用任何原版
  维度替代。
- `protocol.isolationMode` 默认且仅支持 **`lockdown`**（原位、可见地图、C2S 白名单拦截、tick 锚点拉回、
  ghost 方块/背包 resync）。显式配置 `void` 时启动/重载只输出 **一条 WARN** 并 fail-safe 回退
  `lockdown`（不重试、不切 spectator、不传送）。
- `lockdown` 已由真实 1.13.2 Fabric 专服 raw 393 E2E 回归（见 VERIFICATION）。

## 工具链（实查并验证）

| 项 | 值 |
| --- | --- |
| Minecraft | **1.13.2**（protocol 393，Java 8 / class major 52） |
| 加载器 | **fabric-loader 0.18.3**（Legacy Fabric；Mixin 0.8.7 随 Loader 提供） |
| Yarn 映射 | **legacy yarn `1.13.2+build.604`**（`net.legacyfabric:yarn`） |
| Loom | **fabric-loom 1.16.2** + **legacy-looming 1.16.1**（legacy intermediary gen 1，`intermediary-1.13.2-v2.jar`） |
| Gradle / JDK | wrapper **Gradle 9.5.0**（入库）；JDK 21 运行构建（`options.release=8`）；运行期 JDK 8 |
| **Fabric API** | **无**（Legacy Fabric API 只发布到 1.12.2，没有 1.13.2 构建；本分支不依赖 `legacy-fabric-api`） |
| 事件/网络/命令 | Fabric Loader 自带 **Mixin**（`unilogin.mixins.json`）+ 原版 1.13.2 包/命令（Brigadier） |
| 通道 | `unilogin:auth`（原版 `CustomPayload` C2S/S2C，payload = `[u8 type] \|\| appFrame`） |

构建（Windows，代理已在 `gradle.properties` 配置）：

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat clean build --console=plain
# 产物：build/libs/UniLogin-1.0.0-1.13.2-Fabric.jar
```

## 运行要求

1. 真实 1.13.2 专服：vanilla `minecraft_server.1.13.2.jar` + Fabric Loader 0.18.3（`fabric-server-launch.jar`
   即 loader 的 `FabricServerLauncher`）+ ASM 9.9 + sponge-mixin 0.16.5 + legacy intermediary
   `intermediary-1.13.2-v2.jar`；`mods/` **只放 `UniLogin-1.0.0-1.13.2-Fabric.jar`**（不装 Fabric API /
   legacy-fabric-api；详见 VERIFICATION §3/§4 的可复现启动命令）。
2. 客户端（可选）：同一 jar + Legacy Fabric Loader 即可加载 `main` 入口；**注意：本交付未移植客户端
   GUI/ClientState 平台层**（见下），raw/原版无客户端路径完整可用并已实测。
3. 首次启动生成 `config/unilogin/config.json`、`config/unilogin/unilogin.db`、`logs/unilogin-audit.log`。
   fresh 默认：`isolationMode="lockdown"`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay="title"`。

## 交付范围与如实说明

已实现并实测（详见 VERIFICATION 的 146 项 raw 393 E2E 断言）：

- 协议/加密/账号/存储/审计/API：`UniLogin` 核心（BCrypt-SHA256、RSA-OAEP-SHA-256(MGF1-SHA-256)+AES-128-GCM、
  nonce/replay/限流/封禁/IP 会话/代理 fail-closed、SQLite WAL/只读池/队列/多 JDBC、审计脱敏、10 语种、
  API/事件/SPI、TrueUUID 反射软集成）。
- 提醒 UX：title 常驻彩色渐变 `[ Register ]`/`[ Login ]`；subtitle **仅命令**（10 语种去秒数）；
  **actionbar** `Time left: Ns · Attempts left: K`（每秒刷新、真实 3→2→1、Register/Login 都显示）；
  auth/GUI/切 chat/interval=0/踢出 → `CLEAR` + 空 `ACTIONBAR`；`/logout` 重显；无 Mod 无 ClientHello 也收到；
  迟到 `ClientSettings` 语言变化 → **title+subtitle+actionbar 三件套**立即按新语言重发；`display=chat`
  10s 单行；`interval=0` 仅 guide；10 语种 **167 keys** parity。
- 安全：锁定玩家 C2S 默认拒绝 allowlist（movement/keepalive/teleport-confirm/settings/auth payload/chat
  路由）；dig/use 丢弃并回发目标+六邻方块 `BlockUpdate`（含负坐标）；spectate/clickwindow/creative/
  abilities/容器/交互/载具/命令补全等全部丢弃；tick 每 tick 拉回 anchor（无节流、保留视角）+ 零速度/
  fall/onGround；交互/攻击锁；24 格内敌对 mob 的 target/attacker 清空（含 `/logout` 后再次清除，认证后恢复）；
  锁定期间元数据隐藏（PlayerList 仅自己、Team/Objective/Score/Display 全部清除、BossBar、他人聊天、
  join/leave/death 消息、Tab header/footer）→ 认证后从真实服务端状态恢复 PlayerList+Team+Scoreboard+
  Display+BossBar+Tab header → `/logout` 主动清除（PlayerRemove(others)/Team/Objective/Score/Display/
  BossBar/空 header）→ 再 `/login` 恢复；**dup 同名/大小写变体在登录阶段（`canPlayerLogin`）拒绝且旧会话
  保留**；别名 `/l /reg /cp /ul` 启动注册；chat `/login` 三错 → `KICK(25)`+断开；重锁锚点向下扫描落地
  （受击浮空 `/logout` 不 floating 踢线，实测 2 轮 13.5s）；认证后可正常移动/挖放（负坐标持久）、被攻击。
- 命令：`/register /login /logout /changepassword /unregister`（及别名）+ `/unilogin help|info|register|
  unregister|changepassword|forceLogin|unban|bindUuid|migrate|reload|purge|gui`；RCON/控制台管理员命令
  实测可用（`unilogin reload`）。

**未移植 / 未验证（UNVERIFIED，不虚报）**：

- **客户端 GUI/本地平台层未移植**：`GuiUniLogin` 屏幕、眼睛按钮、输入框、`ClientState`/`ClientEvents`、
  客户端本地封锁、同 JVM 重连 `ClientState.reset()` 等（1.13.2-Forge 客户端源码未适配到 Yarn/Mixin）。
  因此 1.13.2 真客户端画面/交互/本地输入锁/重连客户端状态 **全部未验证**；客户端 `fabric.mod.json`
  未声明 client entrypoint。无 Mod/raw/原版路径（title/actionbar/chat 命令）已实测。
- 真实 1.13.2 客户端未启动；`display` GUI 形态的可见性仅由 raw 协议包（`OpenGui`/`ModeState`）验证。
- `protection.inventoryBackup` 未实现（1.13.2 playerdata 背包 NBT 读取未移植）：开启会被核心拒绝
  （WARN+invalidKeys+回退 false）；`pending_restore`/`safeSpawn`/`blindness` 同 1.13.2-Forge 为未接入拒绝。
- Forge 事件兜底（伤害/掉落/睡眠/传送/骑乘等）无 Forge 事件总线，未逐事件移植；由入站 allowlist +
  tick 强制 + mob target 清空覆盖本次 E2E 范围。**玩家死亡/重生事件（`onRespawn`）未挂接**：锁定玩家被
  `/kill` 后会话保持锁定并将重生后的位置拉回旧 anchor（E2E 中死亡消息隐藏、join/leave 隐藏通过）；
  认证玩家死亡重生保持已认证但 anchor/重生回调未显式重置（未单测）。
- 日志脱敏过滤器（Forge `LogRedaction`）未移植：UniLogin 命令在进入原版命令分发/日志前即被本 Mod
  拦截（实测日志无测试口令/哈希），但普通聊天里若玩家自行输入口令，仍会按原版聊天记录（同 vanilla）。
- BossBar 恢复/清除通过**服务端管理器（`class_4403`）枚举全部自定义 boss bar** 实现（E2E 通过），
  不是按 viewer 精确过滤；与 1.13.2-Forge 语义一致。
- TrueUUID 仅反射软集成（未与真实 TrueUUID 1.13.2 联测）；代理模式非 NONE 时 IP 功能 fail-closed
  （单测 `FabricBridgeProxyTest`）；非 SQLite JDBC 后端未连真实实例；在线模式/安全聊天（1.13.2 无）未实测。

## 版本四元组与契约

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 作者 | Codfish789 <codfish@codfish.top> |
| 许可 | MITNC-1.0（SPDX `LicenseRef-MITNC-1.0`），Jar 内 `META-INF/LICENSE-UniLogin` |

未修改 `docs/contracts/` 冻结契约（main `406c08b` 文件级副本）；UX 增补规范 `docs/UX_STANDARD.md` 为
main 最新副本（含 2026-12-26 datapack-only `void` 口径与 1.12.2/1.13.2 旧版本例外）。详细契约声明、
偏离与限制见 [CONTRACT.md](CONTRACT.md)，实测见 [docs/VERIFICATION.md](docs/VERIFICATION.md)。
