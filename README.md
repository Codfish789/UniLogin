# UniLogin — 1.10.2-Forge

UniLogin 是面向 Minecraft Java 版离线/混合验证服务器的登录鉴权 Mod。本分支是
**`1.10.2-Forge`**（独立 orphan 分支，无共享历史），唯一交付物：

```text
build/libs/UniLogin-1.0.0-1.10.2-Forge.jar   (27,779,453 B; SHA-256 37CB4E37…7D5819)
```

同一个 Universal Jar 可安装到 Minecraft **1.10.2 / Forge 12.18.0.2008** 专用服务端（必需）与可选客户端。
不装客户端 Mod 的原版玩家用 `/register`、`/login` 即可认证。1.10.2 的 `SPacketTitle` 没有 ACTIONBAR
类型，本分支用原生 `SPacketTitle`（TITLE/SUBTITLE/TIMES/CLEAR）+ `SPacketChat(component,(byte)2)`
（GAME_INFO）承载 actionbar，纯原版客户端也能看到持久大标题、纯命令副标题与每秒倒计时。

## 版本声明

| 项 | 值 |
| --- | --- |
| 分支 | `1.10.2-Forge`（orphan；不与其他分支 merge/rebase） |
| Minecraft / Forge | 1.10.2 / Forge 12.18.0.2008（ForgeGradle 2.2.5，Gradle 4.9，JDK 8，mappings `snapshot_20161117`） |
| 网络协议 | 210（`minecraft-protocol` 1.68.0 可直连；纯原版握手走 FML vanilla 回退） |
| Spec / Protocol / Schema / API | 1.0 / 1 / 1 / 1.0.0 |
| Mod 版本 | 1.0.0 |
| 契约基线 | `main` 的 `docs/contracts/` 文件级副本（逐字节一致），未 merge |
| 作者 / 提交者 | Codfish789 <codfish@codfish.top> |
| 验证入口 | [docs/VERIFICATION.md](docs/VERIFICATION.md)（审计矩阵、raw E2E、未验证项与限制） |

## 功能

- **双通道认证**：1.10.2 自定义载荷通道 `unilogin:auth`（FML `FMLProxyPacket`，`ULGN` magic，wire 与
  1.8.9/1.11.2 字节一致）的挑战-客户端证明-加密提交协议；纯原版客户端走聊天命令 `/register` `/login`
  `/logout` `/changepassword` `/unregister` 及 `/ul`（`/unilogin`）管理子命令。别名 `/reg`、`/l`、`/cp`、`/ul`。
- **UX（1.10.2 原生包组合）**：
  - `SPacketTitle` `TIMES(0,1000000,0)` 持久 + `TITLE` 多色渐变粗体 `[ Register ]` / `[ Login ]` +
    `SUBTITLE` 纯命令 `/register <password> <confirm>` / `/login <password>`（无秒数/次数）；
  - actionbar = `SPacketChat(component, (byte) 2)`（GAME_INFO）：灰标签/金粗数字
    `Time left: Ns · Attempts left: N`，每秒刷新，错密即时 3→2→1；
  - 认证成功 `CLEAR` + 空 actionbar，之后静默；`/logout` 单行提示 + Login 三件套重显；
    `display=chat` 单行聊天提醒（10s）；`interval=0` 仅首次引导；迟到 `CPacketClientSettings` 切换语言
    （en→zh_cn）即时刷新三件套且不重置 deadline/attempts；nohello 与 ClientHello 均收到；迟到 ClientHello
    不重复发引导；踢出先 CLEAR+空 actionbar 再断开。
- **锁定阶段保护（lockdown，默认）**：
  - 未认证 C2S 拒绝：挖放/交互/攻击/背包/移动/聊天越权/命令/spectate/载具等；负坐标 C07/C08 丢弃并回发
    `SPacketBlockChange` 重同步；移动被拉回锚点；
  - 元数据隐私（`OutboundGuard` + `OutboundInfoFilter`）：锁定 Tab 仅自己、Team/Scoreboard(sidebar)/
    BossBar/其他玩家聊天/系统消息/join-leave/死亡/Tab 页眉页脚隐藏；认证后恢复 PlayerList+Team+Scoreboard
    +display+BossBar；`/logout` **主动清除**（Team remove/Score remove/Objective remove/display 置空/
    viewer BossBar remove/PlayerRemove(others)）并重新隐藏；
  - 怪物目标：1.10.2 `LivingSetAttackTargetEvent` **非 `@Cancelable`**，绝不调用 `setCanceled`；锁定期间
    强制 `capabilities.disableDamage`（原版 `EntityAITarget.isSuitableTarget` 跳过该玩家）＋事件里清空漏网
    目标并记日志；认证后恢复可被伤害；`/logout` 重锁时清掉已有目标；
  - **重锁锚点落地**：`safeAnchorY` 向下扫描实心非液体方块取 `y+1`（无地面退回当前 Y）并清 motion/
    fallDistance；受击击退到半空后立即 `/logout` 不会钉在空中（不触发原版 floating 踢线）；
  - **同源审计修复**：`runSendOnEventLoop` 改为 fire-and-forget `eventLoop().execute`（server 线程不再
    sync 等 Netty，消除与 C03 移动的主线程锁死锁）；`onInteract` 加 `e.isCancelable()` 守卫且
    `locked()` 仅接受 `EntityPlayerMP`；客户端 `ClientRuntime` 离场/Forge 连接生命周期 reset
    （`helloSent/kickPending/...`，同 JVM 重连首个 Challenge 重发 ClientHello）。
- **安全**：BCrypt-SHA256 密码哈希（仅服务端）、RSA-OAEP + AES-128-GCM、防重放/限速/失败计数、fail-closed
  存储、审计脱敏、核心 mod 前置同名重复会话守卫（`PlayerList.allowUserToConnect`）、溢出/截断过滤、
  踢出先清提醒、管理员权限与 GUI 表单。
- **1.10.2 工具链/兼容**：ForgeGradle 2.2.5 + Gradle 4.9 + JDK 8；MCP `snapshot_20161117`；适配
  `GuiButton/GuiTextField.xPosition/yPosition`、`GuiScreen.fontRendererObj`、`DamageSource.getEntity()`、
  `NetHandlerPlayServer.playerEntity`、`PlayerControllerMP` 带 `ItemStack` 的右键/交互签名。

## 构建

```powershell
cd D:\Project\UniLogin-worktrees\1.10.2-Forge
$env:JAVA_HOME = 'C:\Program Files\Java\jdk1.8.0_503'   # Gradle 4.9 + ForgeGradle 2.2.5 需要 JDK 8
.\gradlew.bat clean build
# BUILD SUCCESSFUL；build/libs/UniLogin-1.0.0-1.10.2-Forge.jar
# 81 tests / 0 failures / 13 suites（含 ClientResetStateTest 2 项）
```

安装：把 jar 放进服务端 `mods/`；客户端可选。首次启动生成 `config/unilogin/config.json` 与 SQLite 库。
默认 `authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、
`isolationMode=lockdown`；`void` 未实现（显式请求仅单行 WARN，仍 lockdown）。

## 原始协议 E2E（最终 jar 实测 **96/96 PASS**）

`tests/e2e/` 下脚本以 `minecraft-protocol@1.68.0`（version `1.10.2`，offline，协议 210）纯原版握手连接
真实 Forge 1.10.2 dedicated server（端口 25793 / RCON 25794，默认 `difficulty=1`）：
`raw-e2e-189.js`(20) + `raw-e2e-1102-ux.js`(33) + `raw-e2e-1102-meta.js`(22) +
`raw-e2e-1102-anchor.js`(7) + `raw-e2e-1102-protect.js`(14)。详见
[docs/VERIFICATION.md](docs/VERIFICATION.md) 与 `docs/evidence/`。

## 已知限制 / 未验证

- **未用真实 1.10.2 图形客户端 / 官方 Forge 客户端人工验收**：raw 为纯原版风格 `minecraft-protocol`
  连接（协议 210、真实 S02 GAME_INFO+SPacketTitle 字节），客户端 mod 的 GUI 渲染/按键/防弹窗、真实
  客户端同 JVM 重连 `/login gui` 实机未验证（状态机由单测 `ClientResetStateTest`/`UxFlowPolicyTest` 与
  raw 重连 hello GUI 协议路径覆盖）。
- 受 1.10.2 原版无命令/来源所限，BossBar 与 Tab 页眉页脚 raw 不能构造：由 `OutboundInfoFilterTest` 单测
  覆盖（`bossBarUpdatesAreDroppedWhileLocked` 等）。
- `void` 未实现；不支持 Fabric/NeoForge；跨 MC 版本不承诺互通。
- 迟到 ClientHello 与 nohello grace 的极端慢启动重复标题竞态（1.11.2 已记录）沿用同源代码，未在 1.10.2
  加去重；正常时延不触发（最终 UX 33/33 稳定通过）。

## 许可

MITNC-1.0（SPDX: `LicenseRef-MITNC-1.0`），`LICENSE` 原文 + jar 内 `META-INF/LICENSE`；第三方见
`THIRD_PARTY_NOTICES.md`。
