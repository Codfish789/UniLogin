# UniLogin — 1.9.4 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：未认证玩家进入 **lockdown**（原地锁定：不可移动/交互/挖放/容器/他人聊天与元数据不可见），通过加密 GUI（RSA-2048 OAEP-SHA-256 + AES-128-GCM）或纯原版聊天命令 `/register` `/login` 完成认证后解锁。服务端必需，客户端 Mod 可选。

本分支：`1.9.4-Forge`（独立 orphan，从零构建，2026-12-26）。

## 版本

| 项 | 值 |
| --- | --- |
| Spec / Protocol / Schema / API / Mod | 1.0 / 1 / 1 / 1.0.0 / 1.0.0 |
| Mod ID / 通道 | `unilogin` / `unilogin:auth` |
| Minecraft / Forge | 1.9.4 / Forge `12.17.0.1920-1.9.4`（Gradle 4.9、ForgeGradle 2.1-SNAPSHOT/2.1.3、MCP `snapshot_20160518`） |
| 字节码 | Java 8（major 52） |
| Universal Jar | `UniLogin-1.0.0-1.9.4-Forge.jar` |

## 构建与测试

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk1.8.0_503'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat --no-daemon clean build
```

- 唯一产物：`build/libs/UniLogin-1.0.0-1.9.4-Forge.jar`（27,779,129 B，SHA-256 `84057217bb19705bb0915f10cb5929e93fda268c32985a3ab6a594cba6408fb6`；7081 entries，未 shade MC/Forge；`build/devlibs/` 的 sources jar 不交付）。
- 自动化测试：**83 tests / 14 classes**（协议向量、BCrypt KAT、密码策略、存储、i18n/167 keys、API、precheck、C2S allowlist/reconnect、出站 meta/chat 过滤、负坐标 resync、事件可取消性/非阻塞发送、客户端重连状态重置、UX 流程）。

## 功能要点

- **默认隔离 `lockdown`**：1.9.4 无 datapack 自定义维度机制 → **不实现 void**、不注册 Java 维度、不用原版维度/远坐标等效。默认 `isolationMode=lockdown`；显式 `isolationMode=void` 在 reload/启动时记一条 WARN 并 fail-safe 为 lockdown。`safeSpawn`/`inventoryBackup` 仍不支持（同开回退 lockdown+WARN）；`proxy.mode != NONE` fail-closed。
- **未认证保护**：客户端 `UniLoginPlayerController` 本地封锁 + 服务端 Netty `InboundGuard` **C2S deny-by-default allowlist**（保留 KeepAlive/移动/TeleportConfirm/ClientSettings/CustomPayload/Chat 路由；丢弃 spectate、use_entity、dig、place、use_item、held-item、窗口/创造/附魔/命令/资源包等）。锁定 `block_dig`/`block_place`（含负坐标）丢弃并回发真实 `SPacketBlockChange` resync（点击块 + 邻接落点），`use_item` 丢弃；认证后正常挖放并持久。
- **有状态元数据隐私**：锁定期 Tab 仅自己（PlayerList 重建 self-only）、Team/Scoreboard（19 个显示槽）/他人聊天/join-leave/death/Tab header-footer/**原生 BossBar (`SPacketUpdateBossInfo`)** 全部隐藏（初始 0 meta）；认证成功重同步 PlayerList+Team+Scoreboard+BossBar；`/logout` 主动发 Team/objective/score remove、19 槽 display 清空、BossBar REMOVE、他人 PlayerRemove（不改服务端状态），重锁后继续隐藏；再次 `/login` 恢复。
- **重复登录防护**：coremod（ASM，`@MCVersion("1.9.4")`）在 `PlayerList.allowUserToConnect` 前置拒绝同名（大小写不敏感）/同 UUID 的新连接，保留旧会话；正常重连不受影响。
- **命令**：`/register` `/login` `/logout` `/changepassword` `/unilogin`（+ `/ul`）及别名 `/l /reg /cp /ul`（启动后注册）；chat `/login` 三错 → KICK25 + 本地化 disconnect，踢出前 ClearTitle+空 actionbar；`/logout` CHAT 单行 `Logged out. [Window login]`。
- **提醒 UX（2026-12-25 最终口径）**：常驻彩色渐变 `[ Register ]`/`[ Login ]` 主标题 + 仅命令 subtitle + **原生 actionbar**（1.9.4 `SPacketTitle.Type` 无 ACTIONBAR；使用 `SPacketChat(comp,(byte)2)` overlay）`Time left: Ns · Attempts left: N` / zh `剩余时间：N 秒 · 剩余次数：N`；每秒仅刷 actionbar，title/subtitle 不重发；真实 attempts 3→2→1；迟到 `CPacketClientSettings` 语言变化（en↔zh，含 no-hello）刷新三件套；认证/开 GUI/切 chat/interval=0/踢出先 CLEAR+空 actionbar；`display=chat` 10s 单行带秒；`interval=0` 仅 guide。10 语种 **167 keys** parity。
- **稳定性**：元数据/ownChat 发送不再在 server thread 阻塞 Netty（`eventLoop().execute` fire-and-forget，bypass 在事件循环任务内设置）→ 消除 auth/C03 移动并发 `/logout` 死锁；重锁 anchor 使用 `safeAnchorY` 地面扫描（避免半空 anchor 触发 vanilla floating kick）；客户端同 JVM kick 后重连连接事件+踢出/tick 全量重置（`helloSent/kickPending/...`）→ 重发 ClientHello、`/login gui` 与 locale 正常。
- **客户端（可选）**：`UniLoginPlayerController`、`GuiUniLogin`、`ClientRuntime`（仅 `@SidedProxy` 在物理客户端加载；GUI 功能见代码/单测，真实 1.9.4 客户端未实机验证）。

## 真实服务端 raw E2E

`tests/e2e/` 提供 protocol-110 raw 套件（Node + `minecraft-protocol` 1.9.4；不加载 Mod 的 vanilla-style 客户端）。真实 Forge 1.9.4 专用服务端（JDK8）最终 jar 上 **144 checks 全部 PASS**（20 baseline + 26 UX + 21 retrofit/nohello/zh/late + 9 submit-chat + 25 meta/dup/join-leave/death/spectate/negative resync + 9 BossBar stateful + 28 extra[protection/negative/creative persistence/deadlock/floating-anchor/chat/zero/void-warn-fallback] + 6 authTimeout）；另 `timeout` 以重启配置 `authTimeoutSeconds=10` 验证。详见 [docs/VERIFICATION.md](docs/VERIFICATION.md) 与 `tests/e2e/README.md`。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约与实现摘要
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 真实验证记录、证据、偏离与未验证项
- [docs/UX_STANDARD.md](docs/UX_STANDARD.md) — main 最新体验标准副本（逐字节一致）
- [docs/contracts/](docs/contracts/) — main@406c08b 冻结契约副本（逐字节一致）
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线
- [tests/e2e/README.md](tests/e2e/README.md) — raw E2E 复跑说明
- [LICENSE](LICENSE)（MITNC-1.0）/ [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

## 未验证（摘要）

真实 Minecraft 1.9.4 客户端（GUI 渲染/按钮/布局/持键位移/真实僵尸击退与回锚/HUD 视觉）、online-mode/premium/TrueUUID/代理、MySQL/MariaDB/PostgreSQL 真库、BossBar 的非 Wither 自定义源；详见 `docs/VERIFICATION.md` §8。
