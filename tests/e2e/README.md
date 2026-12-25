# 1.10.2-Forge 原始协议 E2E（raw，真实 Forge 1.10.2 服务端）

脚本用 `minecraft-protocol@1.68.0`（`version:'1.10.2'`, `auth:'offline'`，**协议 210**）以纯原版风格
（无 FML 标记；1.10.2 Forge 自动回退 vanilla 握手）连接真实 dedicated server，不依赖客户端 Mod。
最终 jar 实测 **96/96 PASS**（详见 `docs/VERIFICATION.md`）。

## 前置

1. Minecraft 1.10.2 + Forge **12.18.0.2008** dedicated server（官方 installer `--installServer`；把
   `UniLogin-1.0.0-1.10.2-Forge.jar` 放入 `mods/`），`eula=true`；建议 `server.properties`：
   `online-mode=false`, `server-port=25793`, `enable-rcon=true`, `rcon.port=25794`,
   `rcon.password=unilogin-smoke-1102`, `difficulty=1`（默认 Easy）, `spawn-monsters=true`,
   `spawn-protection=0`, `view-distance=4`, `network-compression-threshold=256`, `level-name=world1102`。
2. Node 18+（实测 Node 24）并安装 `minecraft-protocol@1.68.0`，设置 `NODE_PATH` 指向其 `node_modules`。
3. 脚本使用 RCON：`/setworldspawn -300 90 -300`（anchor/protect 用负坐标与自建 5×5 石台）、
   `/scoreboard objectives add uxobj dummy UXSidebar`、`/scoreboard teams add uxred`、`/summon Zombie`、
   `/tp`、`/gamemode creative`、`/kill @e[type=Zombie]` 等；请用**干净世界**（`-Clean`）运行。
   `ux` 脚本会临时改 `config/unilogin/config.json`（display=chat、interval=0、authTimeout=12s）并
   `unilogin reload`，结束恢复 `title/10/60`；异常中断请手动恢复。`meta` 新增 `uxobj` 侧栏与 `uxred` 队伍。

## 运行

```powershell
$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
node raw-e2e-189.js            --port=25793 --label=full1102
node raw-e2e-1102-ux.js        --port=25793 --label=ux1102    --rconPort=25794 --rconPassword=unilogin-smoke-1102
node raw-e2e-1102-meta.js      --port=25793 --label=meta1102  --rconPort=25794 --rconPassword=unilogin-smoke-1102
node raw-e2e-1102-anchor.js    --port=25793 --label=anchor1102 --rconPort=25794 --rconPassword=unilogin-smoke-1102
python rcon.py 127.0.0.1 25794 unilogin-smoke-1102 'kill @e[type=Zombie]'
node raw-e2e-1102-protect.js   --port=25793 --label=prot1102  --rconPort=25794 --rconPassword=unilogin-smoke-1102
```

每个脚本打印完整日志并写 `results/<label>-<runId>.json`（`steps[]` name/pass/detail）。任一 step 失败
则非 0 退出。`--outDir --logDir` 可改输出目录。

## 套件

| 脚本 | 检查 | 说明 |
| --- | --- | --- |
| `raw-e2e-189.js` | 20 | 协议 210 基线：Challenge/ClientHello/AuthSubmit 注册登录错密重放/ModeState/Kick（脚本源自 1.8.9，仅 version 改 1.10.2；协议帧字节一致） |
| `raw-e2e-1102-ux.js` | 33 | `SPacketTitle`（TITLE=0/SUB=1/TIMES=2/CLEAR=3）+ `SPacketChat(type=2)` GAME_INFO actionbar：每秒 `Time left: Ns · Attempts left: 3`、TITLE `[ Register ]` 多色粗体、纯命令 SUBTITLE、CLEAR+空 actionbar 后静默、错密 3→2→1 即时、第 3 次 CLEAR+空 bar 再踢、`/logout` 单行+Login 三件套、nohello/ClientHello、迟到 settings en→zh 刷新、display=chat、interval=0、12s timeout、`/reg /ul /cp /l` 别名；**D2**：被踢后重连 + `ClientHello(GUI)` → ModeState UI_GUI+OpenGui+AuthSubmit 成功（重连 hello/GUI 路径） |
| `raw-e2e-1102-meta.js` | 22 | 状态模型：锁定 Tab 仅自己/0 meta/空 display；聊天/RCON/join-leave/death 隐藏；auth 恢复 PlayerList+Team+Scoreboard+display；`/logout` 主动清零；再登录恢复；同名（大小写不敏感）重复登录认证态/锁定态均拒且旧会话存活；旧会话离开后正常重连 |
| `raw-e2e-1102-anchor.js` | 7 | P1 锚点：`tp` 半空 y+3 → 立即 `/logout` → 锚点回地面顶而非半空；两轮各 13.5s 无 kick 在线；再 `/login` 成功 |
| `raw-e2e-1102-protect.js` | 14 | 负坐标：C07/C08 丢弃+`SPacketBlockChange` 重同步、spectate 丢、移动拉回；**difficulty=1** 僵尸近身锁定 3.5s 满血不崩、auth 后正常受伤、`/logout` 清目标有日志；**P0 并发** C03 移动风暴+僵尸攻击+`/logout` 无死锁（RCON 正常）；auth 后真实破方块 `testforblock air`；走位后新锚点 |

`rcon.py`：`python rcon.py <host> <port> <password> <command>`。

## 注意

- 1.10.2 无 `SPacketTitle.ACTIONBAR`：actionbar 是 `SPacketChat(type=2)` GAME_INFO（1.8.9/1.9.4 同通道），
  title action 序号 TITLE=0/SUBTITLE=1/TIMES=2/CLEAR=3（无 1.11+ 的 ACTIONBAR=2；脚本已按此适配）。
- 1.10.2 原版无法构造 BossBar / Tab header footer；仅单测覆盖（`OutboundInfoFilterTest`）。
- 无真实图形客户端：协议级 raw 验证；GUI/按键/防弹窗与同 JVM 客户端重连实机见 VERIFICATION §6。
- 服务器首连若 RSA/磁盘极慢（`Can't keep up!` >2s），nohello grace 与迟到 ClientHello 可能各发一次三件套；
  正常时延不触发；重跑（热服）即可。
