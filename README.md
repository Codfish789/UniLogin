# UniLogin — 1.11.2-Forge

UniLogin 是面向 Minecraft Java 版离线/混合验证服务器的登录鉴权 Mod。本分支是
**`1.11.2-Forge`**（独立 orphan 分支，无共享历史），唯一交付物：

```text
build/libs/UniLogin-1.0.0-1.11.2-Forge.jar   (27,779,346 B; SHA-256 66CF153C…698A8C)
```

同一个 Universal Jar 可安装到 Minecraft **1.11.2 / Forge 13.20.0.2228** 专用服务端（必需）与可选客户端。
不装客户端 Mod 的原版玩家用 `/register`、`/login` 即可完成认证；1.11.2 原生 `SPacketTitle`
让纯原版客户端也能看到持久大标题、纯命令副标题与每秒倒计时 actionbar（无需任何客户端 mod）。

## 版本声明

| 项 | 值 |
| --- | --- |
| 分支 | `1.11.2-Forge`（orphan；不与其他分支 merge/rebase） |
| Minecraft / Forge | 1.11.2 / Forge 13.20.0.2228（ForgeGradle 2.2.5，Gradle 4.9，JDK 8，mappings `stable_32`） |
| 网络协议 | 316（`minecraft-protocol` 1.68.0 可直连；纯原版客户端走 FML vanilla 回退） |
| Spec / Protocol / Schema / API | 1.0 / 1 / 1 / 1.0.0 |
| Mod 版本 | 1.0.0 |
| 契约基线 | `main` 的 `docs/contracts/` 文件级副本（逐字节一致），未 merge |
| 作者 / 提交者 | Codfish789 <codfish@codfish.top> |
| 验证入口 | [docs/VERIFICATION.md](docs/VERIFICATION.md)（含审计矩阵、未验证项与限制） |

## 功能

- **双通道认证**：1.11.2 自定义载荷通道 `unilogin:auth`（FML `FMLProxyPacket`，`ULGN` magic）的
  挑战-客户端证明-加密提交协议；纯原版客户端走聊天命令 `/register` `/login` `/logout` `/changepassword`
  `/unregister`，以及 `/ul`（`/unilogin`）管理子命令。别名：`/reg`、`/l`、`/cp`、`/ul`。
- **锁定阶段保护（lockdown，默认）**：
  - 移动/交互/攻击/受伤/摔落/传送/丢物/拾取/掉落物/聊天/命令/方块破坏全量拦截；负坐标区同样有效；
  - 锁定玩家的位置被锚定在**安全地面**（见下）；负坐标 C07/C08 拒绝后回发 `SPacketBlockChange` 重同步；
  - 怪物目标：1.11.2 的 `LivingSetAttackTargetEvent` **不是 `@Cancelable`**，绝不调用 `setCanceled`；
    锁定期间强制 `capabilities.disableDamage`（原版 `EntityAITarget.isSuitableTarget` 会忽略此类玩家）
    ＋事件里把漏网目标清空并记日志；认证成功后恢复可被索敌/伤害；`/logout` 重锁时清掉已有目标；
  - 元数据隐私：锁定期间隐藏其他玩家 Tab、Team、侧栏计分板、display 槽、Tab 页眉页脚，其他聊天/加入离开/
    死亡消息；认证后恢复；`/logout` 主动清空并重新隐藏（`OutboundGuard` + `OutboundInfoFilter`）。
- **UX（1.11.2 原生 Title API）**：`SPacketTitle` `TIMES(0,1000000,0)` + `TITLE`（`[ Register ]`/`[ Login ]`
  多色渐变粗体）+ `SUBTITLE`（纯命令 `/register <password> <confirm>` / `/login <password>`）+
  `SPacketTitle.Type.ACTIONBAR`（灰标签/金粗体数字：`Time left: Ns · Attempts left: N`，每秒刷新，错密立即从
  3→2→1）。认证成功 `CLEAR` + 空 actionbar；`/logout` 单行提示并重新显示 Login 标题；`display=chat` 为单行
  聊天提醒；`interval=0` 仅首次引导；迟到 `CPacketClientSettings` 切换语言（en→zh_cn）即时刷新三件套；
  迟到 ClientHello 不重复发引导。
- **安全**：BCrypt-SHA256 密码哈希（仅服务端）、RSA-OAEP + AES-128-GCM 通道、重放/限速/失败计数、
  fail-closed 存储、审计日志、守卫安装失败 fail-closed；审计 GUI、管理员命令权限、到期踢出先清标题等。
- **1.11.2 专项修复（2026-12-26 审计轮）**：
  - `runSendOnEventLoop` 从 server 线程改为 **fire-and-forget `eventLoop().execute`**，消除
    “server 线程等 Netty ↔ Netty 等主线程锁”死锁（认证→C03 移动/受击→`/logout` 实测不卡）；
  - `PlayerInteractEvent.RightClickEmpty/LeftClickEmpty` 非 `@Cancelable` → `onInteract` 加 `e.isCancelable()`
    守卫且 `locked()` 仅接受 `EntityPlayerMP`（客户端 SP 事件直接返回）；
  - 重锁锚点 `safeAnchorY`：向下扫描实心非液体方块取 `y+1`，无地面才退回当前 Y；清 motion/fallDistance。
    修复“受击击退到半空→立即 `/logout`→被钉在空中→原版客户端 floating 踢线”；正常地面锚点语义不变；
  - 客户端 `ClientRuntime` 同 JVM 重连状态：`FMLNetworkEvent.ClientConnectedToServerEvent` /
    `ClientDisconnectionFromServerEvent` + 离场 tick 重置（条件纳入 `helloSent/kickPending/guiShown/...`），
    修复 CHAT 错密 3 次被踢后重连不发 ClientHello（`/login gui` 不可用、hello locale 不生效）。

## 构建

```powershell
cd D:\Project\UniLogin-worktrees\1.11.2-Forge
$env:JAVA_HOME = 'C:\Program Files\Java\jdk1.8.0_503'   # Gradle 4.9 + ForgeGradle 2.2.5 需要 JDK 8
.\gradlew.bat clean build
# BUILD SUCCESSFUL；build/libs/UniLogin-1.0.0-1.11.2-Forge.jar
# 81 tests, 0 failures（13 suites），含 ClientResetStateTest 2 项、setCanceled / 目标/锚点相关回归。
```

安装：把 jar 放进服务端 `mods/`（与 `forge-1.11.2-13.20.0.2228` 匹配）；客户端可选。首次启动生成
`config/unilogin/config.json` 与 SQLite 数据库（`config/unilogin/unilogin.db`）。
默认 `authTimeoutSeconds=60`、`chatReminderIntervalSeconds=10`、`chatReminderDisplay=title`、
`isolationMode=lockdown`。`void` 隔离未实现（请求 `void` 仅单行 WARN，仍 lockdown）。

## 原始协议 E2E（已实测）

`tests/e2e/` 下的 raw 脚本通过 `minecraft-protocol@1.68.0`（version `1.11.2`，offline）以**纯原版握手**
连接真实 Forge 1.11.2 dedicated server。最终 jar 实测 **5 套共 94 项全部 PASS**：
`raw-e2e-189.js`(20) + `raw-e2e-1112-ux.js`(31) + `raw-e2e-1112-meta.js`(22) +
`raw-e2e-1112-anchor.js`(7) + `raw-e2e-1112-protect.js`(14)。详见
[docs/VERIFICATION.md](docs/VERIFICATION.md) 与 `docs/evidence/`。

## 已知限制 / 未验证（务必阅读 VERIFICATION 完整列表）

- **未用真实 1.11.2 图形客户端 / 官方 Forge 客户端**做人工验收：本环境 raw 客户端是纯原版风格
  `minecraft-protocol` 连接（覆盖协议 316、原生 Title/actionbar、聊天/命令、meta、保护、锚点），
  但**客户端 mod 的 GUI 表单、FML 握手/ClientHello hello 路径的真实 UI 体验未实机验证**（ClientHello
  解析、GUI 状态机由单元测试与 raw 协议帧覆盖；迟到的 hello 路径已用 raw 发送 ClientHello 验证）。
- BossBar `SPacketUpdateBossInfo` 隐藏/恢复：1.11.2 原版无命令/实体产生 BossInfo，无法 raw 构造，
  仅由单元测试 `OutboundInfoFilterTest` 覆盖；Tab 页眉页脚同理（1.11.2 无设置命令）仅单元测试覆盖。
- `void` 未实现；1.11.2 无 `/summon` 于 1.6.4 的 etc 说明见 VERIFICATION；1.6.4 锚点修复仅静态+正常
  地面 smoke，无动态半空复现（见 `1.6.4-Forge` 的 VERIFICATION §12）。
- 本分支为 Forge 专用；不支持 Fabric/NeoForge；跨 MC 版本不承诺互通。

## 许可

MITNC-1.0（SPDX: `LicenseRef-MITNC-1.0`），原文见 `LICENSE`；jar 内 `META-INF/LICENSE`。
第三方组件见 `THIRD_PARTY_NOTICES.md`。
