# REPORT — 1.20.4-NeoForge 真客户端 metapre/meta 验证（task-232 补完）

时间：2026-12-26 17:51–18:2x CST · 只写 scratch（未改产品/main）
分支：`1.20.4-NeoForge` HEAD `8a75c3e` / jar `8185559892bddfad7892905364306284908e5648a1780f245006eca2858e1099`（23,868,958 B，120 tests，task-232 pre-clear 已含）
**结论：真客户端 metapre 20/20 PASS、meta 20/20 PASS（0 FAIL）→ 1.20.4-NeoForge task-232 metadata pre-clear 真客户端闭合；无 join-time leak；无 already exists / Requested creation / Network Protocol / Invalid move。**

## 1. 方法（把 1.20.6 harness 移植到 1.20.4 NeoForge 20.4.253）

1. 复制产品 worktree `1.20.4-NeoForge` → `D:\Project\UniLogin-scratch\t204-realclient\wt`（scratch；产品未动）。
2. 用 client-e2e `tools\NeoAutoClient-preview14e-1206.java` 作为 `src/main/java/io/github/codfish789/unilogin/e2e/NeoAutoClient.java`，仅 3 处 1.20.4 API 适配：
   - `net.neoforged.neoforge.client.event.ClientTickEvent` → `net.neoforged.neoforge.event.TickEvent`；监听 `(TickEvent.ClientTickEvent e) -> { if (e.phase == TickEvent.Phase.END) tick(); }`（20.4 仍是 `TickEvent.Phase` 风格）；
   - `ConnectScreen.startConnecting(parent, mc, addr, data, false, null)` → 1.20.4 无 `ServerLinks` 形参，去掉末尾 `null`（5 参）；
   - 端口 25964/25974 → **25984**（quickPlay 127.0.0.1:25984）。
3. `UniLoginMod` 客户端块加 `NeoAutoClient.init();`（`FMLEnvironment.dist == Dist.CLIENT` 内）；`build.gradle` 的 `runs.client` 加 `--username <e2eUser> --width 1280 --height 720 --quickPlayMultiplayer 127.0.0.1:25984 --nogui`。
4. 编译：`gradlew compileJava`（JDK17）成功（第一次 3 个编译错误即上述 API 差异，修后 BUILD SUCCESSFUL）。
5. 服务端：fresh `t226-clean-neoforge\1204-server`（NeoForge 20.4.253，删 world/config/logs/db 后新生成；默认 `isolationMode=void`/`chatReminderDisplay=title`/`chatReminderIntervalSeconds=10`/`authTimeoutSeconds=60`；端口 25984、RCON 25985 pass `t226-rcon-1204`；JDK17；jar= `81855598…`）。
6. RCON：`t204-realclient\rcon1204.py` + `rcon_watch1204.py`（由 1206 的 rcon 工具改端口/pass；监听 `run\e2e-rcon-query.txt`）。
7. 运行：`wt\run\e2e-scenario.txt` = `nv_metapre` / `nv_meta` / `nv_void_main`；`e2e-tag.txt` = `p204` / `p204meta` / `p204main2`；`options.txt` 含 `onboardAccessibility:false`（否则卡 AccessibilityOnboardingScreen）；`gradlew runClient -Pe2eUser=<user>`。
   脚本：`t204-realclient\run-p204-metapre2.ps1`（metapre）、`runp204.ps1 -Scenario ... -Tag ... -User ...`；日志 `t204-realclient\logs\`。

## 2. 结果

### 2.1 metapre（启动客户端前 RCON 预置；tag p204 / user NeoMP204）— **20/20 PASS, 0 FAIL**

预置（RCON，客户端启动前）：`team add t157team` + `team modify t157team color red`、`scoreboard objectives add t157obj dummy` + `scoreboard objectives setdisplay sidebar t157obj`、`bossbar add t157bar {"text":"Task157 Bar"}` + `color red` + `max 100` + `value 5`。

- join locked：screen = AuthScreen（`[ Register ]`）、actionbar `Time left: 59s · Attempts left: 3`，**`sidebar=- bossBars=0 team=null userTeam=-`** → 3/3 hidden PASS。
- 客户端 locked 后再 RCON：`team join t157team NeoMP204`、`scoreboard players set NeoMP204 t157obj 7`、`bossbar set t157bar players @a` → 仍 **`sidebar=- bossBars=0 team=null userTeam=-`**（4/4 PASS）→ **无 join-time leak**。
- chat `/register`：**不断线**（仍 overworld、`clientLogErrors=false`）→ `sidebar=t157obj bossBars=1 team=present userTeam=t157team` 恢复（20/20 全部 CHECK_PASS）。
- `/logout` → `sidebar=- bossBars=0 team=null userTeam=-` 全清；chat `/login` → 全恢复。
- 错误串扫描（`wt\run\logs\latest.log` 10,910 B + `server2-stdout.log` 16,272 B）：`already exists` / `Requested creation` / `Network Protocol` / `Invalid move player packet` / `Exception` / `duplicate` **全部 0 命中**。
- 原始日志：`t204-realclient\logs\p204-metapre-harness.log`（= `wt\run\e2e-harness.log`，`...\run\e2e-result-p204.txt`）、`logs\server2-stdout.log`、`logs\rcon-watch2.log`；截图 `wt\run\screenshots\p17-p204-metapre-0{1,2,3,4}-*.png`。

### 2.2 meta（join 后 RCON 创建；tag p204meta / user NeoMeta204）— **20/20 PASS, 0 FAIL**

fresh 世界、无预置 → join locked 初始 hidden；locked 状态下 harness 通过 rcon_watch 创建 `t157team`/`t157obj`+sidebar/`t157bar` 并 `team join`+score 7+`bossbar players @a` → 仍 hidden；`/register` 不断线 → 恢复 → `/logout` 清 → `/login` 复，20/20 PASS。
日志：`t204-realclient\logs\harness-p204meta.log`、`logs\run-p204meta.txt`、`logs\server-p204meta-stdout.log`。

### 2.3 main（`nv_void_main`）— 发现并修复 1.20.4-NeoForge 同源次生缺陷（`graceDelivered` / `nv_login_gui_clears_hud`）

- 第一次尝试（p204main）runClient 启动 25s 后 exit=-1，无 harness 日志（MixinExtras init 后即退出，疑似上一轮 client 残留/环境瞬时问题）→ 重试。
- **重试（p204main2，修复前 jar 81855598…）：49/50，唯一 fail `nv_login_gui_clears_hud`**：
  `/logout`→CHAT 后 `/login gui` 打开 AuthScreen 时 title `[ Login ]`+subtitle+actionbar 仍在（detail: title=[ [ Login ] ] subtitle=[/login <password>] ... overlayRemaining=51）。
  与 1.20.6 task-167 的次生缺陷完全同源：`AuthManager.issueChallenge` 的 `suppressNextGuide` 分支对兼容客户端也置 `graceDelivered=true`；
  `tickReminders.chatActive = graceDelivered || mode==MODE_CHAT` → `/login gui` 切 GUI+`clearTitle` 后 `!titleShown` 又触发 `sendPersistentTitleStart` 重发整组持久 title。
  **已修（1.20.4-NeoForge）**：同 1.20.6 task-167 —— 仅 `!s.clientCompatible`（no-hello/vanilla）时置 `graceDelivered=true`；`graceStartTick=-1` 已足够抑制延迟 guide。
- 修复后 clean build：**120 tests / 14 suites / 0 fail**；**新 jar 23,868,957 B / SHA-256 `3296732aaa8390d924b8312d617e148806114c616e3b92cb9c049f798caf3a5c`**。
- 修复后重跑（p204main3）：**`nv_login_gui_clears_hud` PASS**（`login_gui_open title=[] actionbar=[]` → 修复确认）；但该次被**桌面输入干扰**（look yaw/pitch 被外部鼠标改、PauseScreen 致 GUI 登录超时）→ 36/50。
- **无干扰重跑（p204main4）：`nv_void_main` 50/50 PASS，0 FAIL**（9 项冻结 maxDev=0.00、look 65/-22 保持、`/register` W moved、`/logout`→void Login HUD、错密、`/login gui` 打开+HUD 清、GUI 登录→overworld、GUI logout→AuthScreen、chat login、第 3 次错密 DisconnectedScreen）→ **1.20.4-NeoForge 真客户端 main 50/50 PASS**（证据 `docs/evidence/task232-realclient-1204-main-clean-50of50.txt`，原 `scratch\t204-realclient\logs\harness-p204main4.log`）。
- **同源代码检查**：1.20.2-NeoForge `AuthManager` 有同样 `suppressNextGuide → graceDelivered=true` 段落（未修，超出本轮授权）→ 疑同缺陷；1.20.1-NeoForge 无 `suppressNextGuide` 结构（`graceDelivered` 仅 nohello 分支置 true）→ 需单独确认。已报 lead。

## 3. 结论 / 遗留

- **1.20.4-NeoForge task-232 pre-clear 真客户端验证通过（metapre 20/20、meta 20/20）**：与 1.20.6-NeoForge task-243（90/90）对应；join-time 预置 meta 锁定不可见（无 leak）与 §14/§16 静态结论一致。
- 1.20.1/1.20.2-NeoForge 真客户端仍 **UNVERIFIED**（无 harness 适配；本轮未做）。
- 未复跑：zh/lockdown/双人 meta/blocks/逐像素（旧 raw 已过）。
- 产品代码未改（harness 为 scratch-only；`t204-realclient\wt` 是产品副本 + test harness，不入库）。
- 清理：run 结束已 RCON stop + 杀 server 进程；25984/25985 无监听。


## 4. follow-up E 补充（2026-12-26 18:2x–18:4x；1.20.2/1.20.1-NeoForge 同步 + 1.20.4 clean rerun）

- **1.20.4-NeoForge 无干扰 nv_void_main 重跑（p204main4，jar 3296732a…）→ 50/50 PASS, 0 FAIL**（9 项冻结 maxDev=0.00、look 65/-22、/register moved、/logout→void Login HUD、错密、/login gui 打开+HUD 清、GUI 登录→overworld、GUI logout→AuthScreen、chat login、第 3 次错密 DisconnectedScreen）。VERIFICATION §16.4 + evidence task232-realclient-1204-main-clean-50of50.txt；docs-only commit c39a306（父 76f60c5）。
- **1.20.2-NeoForge 同源缺陷确认并修复**：AuthManager issueChallenge suppressNextGuide 分支（L1826-1834）同样对兼容客户端置 graceDelivered=true → 按 1.20.4/1.20.6 修法仅 !clientCompatible 置 true；新增 LoginGuiHudClearTest（源码 pin）。clean build 124 tests/16 suites；新 jar 23,869,024 B SHA 20b99d24b3af85e7bda199cdd40f42c94bf6da62da03a116e3a41003d6fa632b；raw 69 28/97 10/full 23/cmd-main 26/raw73 16 全 PASS；新 HEAD cf2a902。真 1.20.2 客户端 UNVERIFIED（无 harness）。
- **1.20.1-NeoForge 静态核查**：无 suppressNextGuide；issueChallenge(!rotation) 置 graceDelivered=false 会复位 CHAT logout 所设的 graceDelivered=true → 正常 /login gui 路径不触发重发 → 未发现同缺陷；无代码改动（HEAD 505f8db / jar 6fb98fc6…）；无真客户端确认（UNVERIFIED）。
