# UniLogin — 26.4.1-NeoForge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：未认证玩家全维度锁定（26.4.1 默认
`unilogin:void` 隔离）、加密 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256
密码存储、账号/IP 临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API 与可选客户端
GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天 `/register`、`/login` 即可。

本仓库是 `26.4.1-NeoForge` **orphan 独立分支**（无跨分支共同历史）。与 `26.4.1-Forge`
（67d75a9）和 `26.4.1-Fabric`（6e0ed8c）共享同一 26.4.1 核心/协议/Schema/i18n；本分支把 loader
层从 Forge EventBus 7 / `EventNetworkChannel` 移植到 **NeoForge 26.4.1.5-beta / ModDevGradle 2.0.151 /
Gradle 9.2.1 / Java 25 / NeoForge Bus 8 / PayloadRegistrar**。实测范围与未验证项见
[docs/VERIFICATION.md](docs/VERIFICATION.md)。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 基础包 / API 包 | `io.github.codfish789.unilogin` / `...unilogin.api` |
| Minecraft / 加载器 | 26.4.1 / **NeoForge 26.4.1.5-beta**（Java 25，major 69） |
| 构建工具链 | 官方 MDK `MDK-26.4.1-ModDevGradle`：ModDevGradle **2.0.151**、Gradle **9.2.1** wrapper、Java 25、NeoForm 26.4.1 |
| 协议通道 | `unilogin:auth`（NeoForge `PayloadRegistrar.playBidirectional` optional，body = `[u8 type] || appFrame`，与 Forge/Fabric 26.4.1 同字节） |
| Universal Jar | `UniLogin-1.0.0-26.4.1-NeoForge.jar` |

## 构建

```powershell
cd D:\Project\UniLogin-worktrees\26.4.1-NeoForge
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.4.1'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build --console=plain
```

官方 MDK（GitHub `NeoForgeMDKs/MDK-26.4.1-ModDevGradle` main）的 Gradle 9.2.1 wrapper + MDG 2.0.151；
`neo_version=26.4.1.5-beta`；`java.toolchain.languageVersion = 25`。产物唯一：
`build/libs/UniLogin-1.0.0-26.4.1-NeoForge.jar`。最终 clean build：**24,244,683 bytes**，SHA-256
`9e566175d5eb6aa73d7321708262d3aef483dbdfeee34c75d9ef57d4efdc25a6`，**18 测试类  / 97 tests / 0 failures**；
`javap` major **69**；jar 内无 `net/minecraft`/`net/neoforged` 类（MC/NeoForge 从不 shade）；manifest 带
版本四元组与 `UniLogin-Mod-Loader: NeoForge`。

> 测试类路径注意：MDG 默认不把 Minecraft 类放入单测 runtime classpath，`IsolationSecurityPolicyTest`
> 反射真实 26.4.1 packet 类会 `ClassNotFoundException: net.minecraft.network.protocol.Packet`。本分支
> 在 `build.gradle` 的 `testImplementation` 加入 MDG 产物
> `build/moddev/artifacts/minecraft-patched-26.4.1.5-beta.jar` 后 94/94 通过（**未删除/跳过测试**）。

## 运行（开发实测）

```powershell
# run/eula.txt = eula=true; run/server.properties: online-mode=false, server-port=25852,
# enable-rcon=true, rcon.port=25853, rcon.password=<throw-away>, level-type=flat
.\gradlew.bat runServer --console=plain
# RCON: list / unilogin / l / reg / cp / ul / unilogin reload / stop
```

实测（`scratch\impl-2641-neoforge\runserver-p0-full.log`）：真实 **NeoForge 26.4.1.5-beta** 专服（Java 25）
启动，`UniLogin 1.0.0 (unilogin)` 加载；`payload unilogin:auth registered (optional, play,
bidirectional, version 1, raw wire body)`；`storage=SQLITE (ready)`；`isolationMode=void`；
`unilogin:void` datapack 维度被真实服务端载入并保存；`Done (0.742s)`；RCON 25853 正常；
`list` / `unilogin` / `/l` `/reg` `/cp` `/ul` / `unilogin reload` 通过；`stop` 优雅停服。

生产部署：把 `build/libs/UniLogin-1.0.0-26.4.1-NeoForge.jar` 放入 26.4.1 NeoForge 服务端 `mods/`；
配置在工作目录 `config/unilogin/config.json`。**本分支未做 raw/客户端实机验证；且已知 26.4.1 共享
`restoreFromVoid` 的 void→overworld 真客户端问题（P0，见 VERIFICATION §5）；task-169 已完整回移两层修复；task-185 修复 clientbound client handler 注册后，**真 26.4.1 NeoForge dev client 全流程 PASS**（§5/§8）。**

## 功能（与 26.4.1 三加载器共享核心）

- **UX / i18n**：ACTIONBAR（`Time left: Ns · Attempts left: N` / 中文 `剩余时间：N 秒 · 剩余次数：N`）；
  TITLE 彩色渐变、SUBTITLE 仅命令无秒数；错密 attempts 3→2→1；auth/GUI/chat/interval0/kick 先 CLEAR +
  空 actionbar 再断开；`/logout` 重显；迟到 ClientSettings 三件套 en↔zh；nohello 同等；display=chat/off；
  10 语种 167 keys。
- **隔离**：默认 `isolationMode=void`（纯 datapack JSON `data/unilogin/dimension*/void.json`，无 Java
  维度注册）；SPECTATOR + 每人独立 void 点；服务端即时回锚 + 每 tick 冻结 + 回锚；客户端
  `LocalPlayerInputMixin`（`Input.tick` AFTER+TAIL）冻结本地输入；auth/logout/重连救援/`/login gui`；
  `lockdown` 走 `safeAnchorY`。
- **安全**：C2S allowlist/deny、common/game outbound 过滤（chunk batch 放行）、join→void 前 0 overworld
  泄漏、登录阶段前置 dup、Tab/Team/Scoreboard/BossBar/他人聊天/join-leave/header-footer/死亡消息隐藏→
  auth 恢复→`/logout` 主动清除→login 恢复、别名真 root、chat 三错踢、踢出先清 title、`safeAnchorY`、
  重连 hello reset、怪物 target 清理。
- **NeoForge 26.4.1 适配（NeoForge Bus 8，`net.neoforged:bus:8.0.5`，不是 Forge EventBus 7）**：
  - `@Mod` + `@SubscribeEvent`，注册到 `NeoForge.EVENT_BUS`；payload 通过 mod bus
    `RegisterPayloadHandlersEvent` → `PayloadRegistrar` `optional().playBidirectional(...)` 注册。
  - 取消使用 `ICancellableEvent.setCanceled(true)`（26.4.1 `bus 8` 实测；与 Forge EventBus 7 的
    predicate 返回 true 不同）。**10 处 setCanceled 全部落在可取消事件**；`RightClickEmpty` /
    `LeftClickEmpty` / `CanPlayerSleepEvent` / `PlayerContainerEvent.Open` 实查**不是** `ICancellableEvent`：
    空点击只观察 + inventory resync；睡觉 `setProblem(OTHER_PROBLEM)`；容器打开立即 `closeContainer()`
    —— 不调用 setCanceled、不用取消兜底。
  - `LivingChangeTargetEvent`（`ICancellableEvent`；`getTargetType()` 返回 `MOB_TARGET` /
    `BEHAVIOR_TARGET` 同一事件）：新目标为锁定玩家 → `setNewAboutToBeSetTarget(null)` + `setCanceled(true)`；
    `ProtectionManager.clearLockedTargets` 在 onLock/onRelock 清既有 mob target/revenge；认证后不拦截。
  - `LivingIncomingDamageEvent`（可取消）→ 锁定玩家免疫全部伤害；`BreakBlockEvent`（26.4.1 新名，
    `net.neoforged.neoforge.event.level.block.BreakBlockEvent`，`ICancellableEvent`）、`AttackEntityEvent`、
    `RightClickBlock/LeftClickBlock/RightClickItem/EntityInteract` 可取消并 resync；`PlayerSetSpawnEvent`
    可取消；`PlayerContainerEvent.Open` / `CanPlayerSleepEvent` 非取消兜底。
  - `safeAnchorY` 同 26.4.1-Forge（64 格向下 full solid 非液体 + 上方两格非 solid 非液体 → ground top）。
  - 客户端：`FMLEnvironment.getDist() == Dist.CLIENT` 才反射加载 `UniLoginNeoForgeClient`；用
    `ClientTickEvent.Post`、`ClientPlayerNetworkEvent.LoggingIn/LoggingOut`（`@SubscribeEvent`）；
    `ClientAuthState` 继承 26.4.1 hello reset 状态机。客户端 mixins 在独立
    `unilogin.client.mixins.json`，dedicated 日志无 `client GUI initialized`。
  - Mixin：NeoForge 26.4.1 提供 `net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7`，mixin JSON
    `compatibilityLevel: JAVA_25`；`neoforge.mods.toml` 用两个 `[[mixins]]` 条目声明 server/client 配置；
    `tools/verify_mixin_targets.py`（已改 `neoforge` 包路径）静态核对 **56 targets / 0 failure**。

## 文档

- [CONTRACT.md](CONTRACT.md)；[docs/VERIFICATION.md](docs/VERIFICATION.md)（实测证据、审计矩阵、未验项、
  已知 P0）。
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md)、[docs/RETROFIT_CHECKLIST.md](docs/RETROFIT_CHECKLIST.md)
  （26.4.1 统一标准副本）。
- [LICENSE](LICENSE)。

## 已知限制

- **未验证**：独立 raw 协议 E2E 脚本（本分支无 26.4.1 raw 客户端库）、非 dev 的安装器生产服、GUI 截图；逐 Mixin 运行时注入断言。真 26.4.1 NeoForge dev client 的默认 void/冻结/register/logout/错密/重连/login/login gui 全流程已 **PASS**（task-185 §8）。
- **P0（26.4.1 void→overworld + 客户端 payload handler）— 真客户端 PASS**：task-169 完整回移（`PlayerChunkSender` 流控重置 + 仅 `onUnlock` 的 `chunkSource.move` + 线程守卫）+ **task-185** 修复 26.4.1 NeoForge 真客户端启动崩（缺 clientbound client handler：client-only `RegisterClientPayloadHandlersEvent.register(UniLoginPayload.ID, NeoForgeNetwork::handle)`，Dist.CLIENT 守卫）。真 26.4.1 NeoForge dev client 全流程 **PASS**：`/register` LoadingScreen 11 ticks 消失 → W40 maxDev=8.218；freeze 0；`/logout`；错密 3→2→1→DisconnectedScreen；重连；`/login` maxDev=8.375；`/login gui` maxDev=8.375；`RESULT done_all`（task-177/task-185，§5/§8）。
- `runServer` 为 MDG 开发运行（dev），未单独执行安装器式生产服；NeoForge 26.4.1.5 是 **beta**。

## task-231 更新（2026-12-26）
- join-time 预置 metadata 泄漏 + auth resync 无 pre-clear 修复（task-222 RISK-B / task-227 metapre 真客户实证）：onJoin \onLock\ 后 \clearScoreboardTeamBossBarForLocked\（bypass）清 join-time 预置 metadata；\inalizeAuthSuccess\ 在 player-list/Tab + scoreboard restore 前新增 metadata-only \clearClientMetadataBeforeAuthRestore\（team remove/score reset+objective remove/全 DisplaySlot null/viewer bossbar remove；不动 PlayerList/Tab/beginMetadataSync/server）。新增 \MetadataRestoreOrderTest\ 3。
- clean build：19 classes / **97 tests**；jar 24,244,683 B SHA-256 `9e566175d5eb6aa73d7321708262d3aef483dbdfeee34c75d9ef57d4efdc25a6`（HEAD `f370d47`）；runServer Done (2.681s)+RCON reload/stop PASS。真客户端 metapre+meta 复测 PASS（impl-2641-fabric task-231retest；locked 全 0→restore→logout 0→login 复，Neo t=404/413；无 already exists/Network Protocol）。详见 docs/VERIFICATION.md task-231 节。
