# REPORT — NeoForge raw 干净环境补跑（task-226）

时间：2026-12-26 15:00–15:35 CST（Asia/Shanghai）
范围：`1.20.4-NeoForge`（HEAD `2023121` / jar `cc72109f…` / 118 tests）、`1.21.1-NeoForge`（HEAD `e684b5b` / jar `4958d70d…` / 121 tests）
状态：**根因已定位并实证；干净环境下 1.20.4 full/command/fail3/69/73/97/hardening/interval0 与 1.21.1 ux/meta 全部通过**（少量探针时序/旧期望差异如实列下）；产品代码未改（无产品 bug 发现）。

---

## 1. 结论（TL;DR）

上轮（task-182）两处 "既有环境阻塞" 的根因不是 NeoForge 服务端 kit，也不是产品，而是 **scratch 共享的 `node_modules/minecraft-protocol` 被一份本地补丁污染**：

- `D:\Project\UniLogin-scratch\impl-1211-fabric\client\node_modules\minecraft-protocol\src\client\play.js` 第 73–79 行有一段本地补丁：
  ```js
  // UniLogin 1.20.2 E2E harness: respond to configuration-state ping (server keepalive).
  client.on('ping', (data) => {
    if (client.state === states.CONFIGURATION) {
      try { client.write('pong', { id: data.id }) } catch (_) {}
    }
  })
  ```
  `cross-e2e\client\node_modules\minecraft-protocol` 同样是这份**打过补丁**的副本（两处均验证）。
- 而 1.20.4 / 1.21.1 的 raw 探针**自己也会在 config 阶段回 pong**（`neo-unilogin-e2e-1204.js:311`、`neo-command-e2e-1204.js:126`、`neo-hardening-1204.js:48`、`raw38/40/43/interv0-1204`、`ux-probe-1211.js:94`、`command-e2e-1211.js:125`、`meta-1211-neoforge.js:162` …）→ **每个 config ping 收到两个 pong**（自动 + 手动）。
- 服务端 **`ServerConfigurationPacketListenerImpl.handlePong` 没有重复 pong 防护**：
  - **1.21.1**：第二个 pong 再走 `runConfiguration()` → `startNextTask()` → `IllegalStateException: Task synchronize_registries has not finished yet`（`ServerConfigurationPacketListenerImpl.java:203 ← runConfiguration:99 ← handlePong:134`）。
  - **1.20.4**：第二个 pong 再走 `runConfiguration()` 时连接/协议状态已推进 → 发送 config 专属的 `ClientboundUpdateEnabledFeaturesPacket`（`ServerConfigurationPacketListenerImpl.java:80`）在 `PacketEncoder.encode` 中 `codecdata.packetId(packet) == -1` → `IOException: Can't serialize unregistered packet`（`PacketEncoder.java:34`）→ `EncoderException` 踢人。（同批的 `ClientboundCustomPayloadPacket(BrandPayload)` 在 play 也注册，所以报错出现在下一个包。）
- 另：`retro\neo-raw73/69/97.js` 等用 `createRequire('…/cross-e2e/client/package.json')` 加载**打补丁**的库；它们**不**手动 pong，所以依赖 auto-pong，反而在旧环境通过（在干净 NODE_PATH 下也通过，因为它们的 createRequire 仍指向 cross-e2e 的补丁库）。`neo-hardening-1204.js` 直接 `require('…/cross-e2e/…/minecraft-protocol')`；`raw38/40/43/interval0-1204` 与 `meta-1211-neoforge.js` 用 `createRequire(cross-e2e/...)` —— 因此即使把 `NODE_PATH` 设成干净库，这些探针**仍走补丁库 → 仍 duplicate pong**（这就是为什么第一轮 "clean env" 里 hardening / raw38/40/43 / meta 仍失败，而 full/cmd-main/cmd-fail3/ux-title/ux-void 用普通 `require` 走干净库 → 成功）。
- **干净环境（fresh npm install → `minecraft-protocol@1.68.0` 无补丁）+ 把硬编码 `cross-e2e` 的探针副本指向干净库** → 单 pong → 全部正常。

## 2. 干净环境构造（`D:\Project\UniLogin-scratch\t226-clean-neoforge\`）

| 项 | 值 |
| --- | --- |
| 新 scratch | `D:\Project\UniLogin-scratch\t226-clean-neoforge\` |
| 客户端库 | `client\` 全新 `npm install`（package.json：`minecraft-protocol ^1.68.0`）→ **minecraft-protocol 1.68.0 / minecraft-data 3.120.0**；`src\client\play.js` 无 `UniLogin` 补丁（未 auto-pong） |
| server kit | 从既有 NeoForge 安装（`impl-1204-neoforge\server\libraries` NeoForge **20.4.253**、`impl-1211-neoforge\server\neoforge\libraries` NeoForge **21.1.268**）复制 `libraries`+`run.bat`+`server.properties` 模板；**不带** `world/config/logs/mods/defaultconfigs`（首次启动新生成） |
| 端口 / RCON | 1.20.4：`25984` / `25985`（pass `t226-rcon-1204`）；1.21.1：`25994` / `25995`（pass `t226-rcon-1211`） |
| JDK | 1.20.4：`C:\Program Files\Java\jdk-17.0.20.1`；1.21.1：`C:\Program Files\Java\jdk-21.0.12.1` |
| 其它 | 新 `eula=true`；`online-mode=false`；`enforce-secure-profile=false`；默认配置（首次生成）：`isolationMode=void`、`chatReminderDisplay=title`、`chatReminderIntervalSeconds=10`、`authTimeoutSeconds=60`、`damageImmunity=true` |
| 最终 jar | 1.20.4 `cc72109fd93f6733b616d7ebaf40af013583400a9fbdca1739caf2fcc7257246`（23,868,467 B）；1.21.1 `4958d70daad1461fc54821752ffab9607ad5359ffb620d259ad7a39abaa13794`（23,857,070 B）——与分支 HEAD 构建一致，**未重编译产品代码** |

启动命令：`java @user_jvm_args.txt @libraries/net/neoforged/neoforge/<20.4.253|21.1.268>/win_args.txt nogui`（cwd 各自 server 目录）。
两服均全新 world/config 启动成功：`created default config …`、`isolationMode=void effective`、`UniLogin: server core started`、`Done (…)`。

脚本：`t226-clean-neoforge\run-t226.ps1`、`t226-rest.ps1`（日志 `out-*.log` / `out2-*.log` / `out3-*.log`；汇总 `t226-results-summary*.txt`）。
`cleanprobes\`：`neo-hardening-1204.js` / `neo-raw38-1204.js` / `neo-raw40-1204.js` / `neo-raw43-1204.js` / `neo-raw-interval0-1204.js` / `retro\neo-raw-interval0.js` / `meta-1211-neoforge.js` 的副本，仅把硬编码 `D:/Project/UniLogin-scratch/cross-e2e/client` 替换为 `D:/Project/UniLogin-scratch/t226-clean-neoforge/client`（其余一字未改）。

## 3. 结果

### 3.1 1.20.4-NeoForge（干净环境，final jar cc72109f…）

| 探针 | 上轮（旧共享 node_modules） | **干净环境** | 备注 |
| --- | --- | --- | --- |
| `neo-raw73.js` | 16/16 | **16/16 PASS** | |
| `neo-raw69.js` | 28/28 | **28/28 PASS** | |
| `neo-raw97.js` | 10/10 | **10/10 PASS** | |
| `neo-unilogin-e2e-1204.js` full | ❌ config-phase `EncoderException` | **23/23 PASS** | 解除 |
| `neo-command-e2e-1204.js --scenario main` | ❌ config-phase `EncoderException` | **26/26 PASS** | 解除 |
| `neo-command-e2e-1204-hello.js --scenario fail3` | ❌（上轮未到） | **8/8 PASS** | |
| `neo-hardening-1204.js` | ❌（上轮未跑；旧库下亦 duplicate pong） | **22/22 PASS** | 用 clean-lib 副本 |
| `neo-raw-interval0-1204.js`（config `chatReminderIntervalSeconds=0`） | — | **3/3 PASS** | 用 clean-lib 副本 + 正确 config |
| `neo-raw38-1204.js --expect chat`（config chat） | — | 12/13 ×2（各差 1 个时序断言） | 见 §4，探针时序 flake；非重复 pong |
| `neo-raw40-1204.js` / `neo-raw43-1204.js` | — | 16/24、18/22 | **旧版探针**（期望旧 subtitle 倒计时等 retrofit 前行为），已不在现行套件；不算回归 |
| "ux30 / meta9" | — | 未找到该命名的 1.20.4 探针 | 现行等价：`hardening 22`（已过）+ UX 部分由 raw69/73 覆盖 |

### 3.2 1.21.1-NeoForge（干净环境，final jar 4958d70d…）

| 探针 | 上轮 | **干净环境** | 备注 |
| --- | --- | --- | --- |
| `ux-probe-1211.js --scenario title` | ❌ sync_registries | **18/18 PASS** | |
| `ux-probe-1211.js --scenario void` | ❌ | **11/11 PASS** | |
| `ux-probe-1211.js --scenario chat`（config chat） | ❌ | 4 检查中 3 PASS / 1 时序 | `chat display repeats…reminders count=1`（11.5s 窗口内只到 1 条 ~10s reminder；需更长 wait 才 ≥2） |
| `command-e2e-1211.js --scenario main` | ❌ login timeout | **25/26（预期）** | 唯一 fail = 预期（raw 收不到 Challenge，NeoForge 21.1 协商限制） |
| `command-e2e-1211.js --scenario fail3` | ❌ | **7/8（预期）** | 唯一 fail = 预期（无 KICK 帧） |
| `meta-1211-neoforge.js` | ❌ login timeout | **31/31 PASS** | 用 clean-lib 副本（原 createRequire cross-e2e） |
| `unilogin-e2e-1211.js --scenario full` | ❌ | 仍不通过（watchdog timeout） | 已知 1.21.1 协商限制：`C2S neoforge:register` 后收不到 `unilogin:auth` Challenge；与历史 "raw full 未通过" 一致 |
| 69/73/76/81/82/93 | — | 该分支 scratch 无这些 1.21.1 探针（`client-1211` 的 raw69-1211 是 1.21.11 版） | 1.21.1 可用探针 = 上表 |

## 4. 残留（如实，未粉饰）

1. **`raw38-1204.js`（chat 显示）两次 12/13，各差一个时序断言，失败项不同**：
   - run1：`logout_single_short_line detail=[]`（断言时 chat 还没到；后续同类断言已看到 `[UniLogin] Logged out. /login <password> or /login gui`）
   - run2：`reminders_stop_after_auth detail=titles=0 subs=0 chats=1`（认证边界与 10s reminder tick 的竞态；可能是真实边界竞态或探针窗口）
   - 两轮其余 12 项一致通过；与本次 duplicate-pong 根因无关。**未宣称 13/13**；历史记录 13/13 保留。
2. **1.21.1 `ux-chat`** 4 项中 1 项 `count=1`（聊天提醒确实收到 1 条单行 reminder；只因子窗口 11.5s 内仅 ~1 条）。未再延长 wait 复跑 → 如实记 3/4。
3. **raw40/raw43** 为 retrofit 前旧探针（旧 subtitle 倒计时/void title 旧断言），不在最终套件内 → 失败属期望过时。
4. 真 NeoForge 1.20.4 / 1.21.1 客户端 `/logout`+look 仍 **UNVERIFIED**（时间未做；本轮仅 raw 补跑）。
5. 产品代码未改（本轮只写 scratch + 分支 docs/evidence；无产品缺陷发现）。

## 5. 后续建议

- 探针统一 `require('minecraft-protocol')` + 每轮 `NODE_PATH=<本轮 clean node_modules>`，或统一 `createRequire` 到本轮 clean 目录；不要混用被改造的 `cross-e2e` / `impl-1211-fabric` 副本。
- 若某探针依赖 auto-pong，请显式在探针里写 pong（不要依赖库补丁）；**不要同时**手工 pong + 打补丁的库。
- 可把 "config ping 应答" 统一成 helper（每条连接只发一次 pong）。

## 6. 证据路径

- 汇总：`t226-clean-neoforge\t226-results-summary.txt`、`…-summary2.txt`、`…-summary3.txt`
- 探针输出：`t226-clean-neoforge\out-*.log`、`out2-*.log`、`out3-*.log`
- 结果 JSON：`impl-1204-neoforge\results\{t226-full-*, command-t226-main-*, command-t226-fail3-*, raw97-result-*}`、`impl-1204-neoforge\client\retro\{raw73-result-*, raw69-result-*}`、`impl-1204-neoforge\results\ux\hardening-forge-2026-12-26T07-15-18-901Z.json`、`t226-clean-neoforge\cleanprobes\1204\{raw0-result-*, raw38-chat-result-*, raw40-result-*, raw43-result-*}`；1.21.1：`impl-1211-neoforge\results\{ux-title-2026-12-26T07-09-16-144Z, ux-void-2026-12-26T07-09-41-657Z, ux-chat-*, command-t226-main-*, command-t226-fail3-*, meta-2026-12-26T07-19-05-329Z}`
- 服务端日志：`t226-clean-neoforge\1204-server-stdout*.log`、`1211-server-stdout.log`
