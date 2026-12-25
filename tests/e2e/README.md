# 1.11.2-Forge 原始协议 E2E（raw，真实 Forge 1.11.2 服务端）

这些脚本用 `minecraft-protocol@1.68.0`（`version:'1.11.2'`, `auth:'offline'`）以**纯原版风格**
（不带 FML 标记；1.11.2 Forge 自动回退 vanilla 握手）连接真实 dedicated server 的协议 316 端口，
不依赖客户端 Mod，也不依赖 Java raw 客户端。最终 jar 实测 **94/94 PASS**（详见 `docs/VERIFICATION.md`）。

## 前置

1. Minecraft 1.11.2 + Forge **13.20.0.2228** dedicated server（e.g. 官方 installer 安装；把
   `UniLogin-1.0.0-1.11.2-Forge.jar` 放入 `mods/`），EULA 接受；`server.properties` 建议：
   `online-mode=false`, `server-port=25797`, `enable-rcon=true`, `rcon.port=25798`,
   `rcon.password=unilogin-smoke-1112`, `difficulty=2`（或 1 也行；protect 用 `/difficulty 2` 设置）,
   `spawn-monsters=true`, `network-compression-threshold=256`。
2. Node 18+（实测 Node 24）并安装 `minecraft-protocol@1.68.0`，将 `NODE_PATH` 指向其 `node_modules`。
3. 脚本会遇到 `world` 里的 `/setworldspawn -300 90 -300`（anchor 用基岩/实心地面列，protect 会自建 5×5
   石台）、`/scoreboard objectives add uxobj dummy UXSidebar`、`/scoreboard teams add uxred`、
   `/summon Zombie`、`/tp`、`/gamemode creative`、`/kill @e[type=Zombie]` 等 RCON 命令；建议用**干净世界**
   (`-Clean`) 运行。`ux` 脚本会临时改 `config/unilogin/config.json`（display=chat / interval=0 /
   authTimeout=12s）并用 RCON `unilogin reload` 重载，结束时恢复 `title/10/60`；如异常中断请手动恢复。
   `meta` 脚本会新增 `uxobj` 侧栏与 `uxred` 队伍（不清理，重复运行前建议 `-Clean` 或忽略已存在错误）。

## 运行

```powershell
$env:NODE_PATH='D:\Project\UniLogin-scratch\cross-e2e\client\node_modules'
# 全量（新启动 -Clean 的 1.11.2 服务端，端口 25797 / RCON 25798）
node raw-e2e-189.js            --port=25797 --label=full1112
node raw-e2e-1112-ux.js        --port=25797 --label=ux1112    --rconPort=25798 --rconPassword=unilogin-smoke-1112
node raw-e2e-1112-meta.js      --port=25797 --label=meta1112  --rconPort=25798 --rconPassword=unilogin-smoke-1112
node raw-e2e-1112-anchor.js    --port=25797 --label=anchor1112 --rconPort=25798 --rconPassword=unilogin-smoke-1112
python rcon.py 127.0.0.1 25798 unilogin-smoke-1112 'kill @e[type=Zombie]'   # 或等价 RCON
node raw-e2e-1112-protect.js   --port=25797 --label=prot1112  --rconPort=25798 --rconPassword=unilogin-smoke-1112
```

每个脚本把完整日志打印到 stdout，并写 `results/<label>-<runId>.json`（`steps[]` 含 name/pass/detail）。
`--outDir --logDir` 可改输出目录。任一 step 失败则以非 0 退出（`FAIL` + `=== RESULT … FAIL`）。

## 套件说明

| 脚本 | 检查 | 说明 |
| --- | --- | --- |
| `raw-e2e-189.js` | 20 | 协议 316 基线：Challenge/ClientHello/AuthSubmit 注册登录错密重放/ModeState/Kick 等（脚本源自 1.8.9，仅 `version` 改 `1.11.2`；协议帧字节与 1.8.9 一致） |
| `raw-e2e-1112-ux.js` | 31 | 1.11.2 原生 `SPacketTitle`：持久的 `TIMES(0,1000000,0)`+TITLE+SUBTITLE+`Type.ACTIONBAR`；每秒 actionbar；错密 attempts 3→2→1、CLEAR+空 bar 再踢；/logout 单行+Login 三件套；会话中 en→zh_cn `settings` 迟到刷新；`display=chat` / `interval=0`；12s timeout；别名 |
| `raw-e2e-1112-meta.js` | 22 | 状态模型：锁定态 Tab 仅自己 / 0 objectives / 0 teams / 0 scores / display 空 / header-footer 空；聊天、RCON say、加入离开、死亡消息隐藏；认证恢复；/logout 主动清零；再登录恢复；同名（大小写不敏感）重复登录被拒且旧会话存活（认证态与锁定态）；旧会话离开后正常重连 |
| `raw-e2e-1112-anchor.js` | 7 | P1 锚点：`tp` 到半空 y+3 → 立即 `/logout` → 新锚点必须落回地面顶(Y) 而非半空；两轮各等 13.5s 无 kick/仍在线；再 `/login` 成功；正常地面基线 |
| `raw-e2e-1112-protect.js` | 14 | 负坐标（worldspawn -300 一带）：锁定 C07/C08 丢弃 + `SPacketBlockChange` 重同步、spectate 丢弃、移动拉回；僵尸近身锁定 3.5s 满血不崩；认证后可挖真实方块（testforblock air）；**P0 并发**：C03 移动包风暴(≈80 包)+僵尸攻击+`/logout` 无死锁（RCON 正常）；`/logout` 清目标有日志；走位后新锚点 |

`rcon.py` 是小工具：`python rcon.py <host> <port> <password> <command>`。

## 注意 / 已知

- 1.11.2 原版无法产生 `SPacketUpdateBossInfo` / Tab header footer，相关隐私过滤仅单测（`OutboundInfoFilterTest`）。
- 无真实图形客户端：这些是协议级 raw 验证；GUI/按键/防弹窗等客户端 mod 行为见 `docs/VERIFICATION.md` §6。
- 服务器首连若 RSA 生成/磁盘极慢（日志 `Can't keep up!` >2s），nohello 2s grace 与 ClientHello 可能先后
  都触发标题/引导（脚本 A 的计数断言会失败）；正常时延下不发生。重跑（保持服务端已热）即可；已列入
  VERIFICATION 已知边角。
- `NODE_PATH` 下需要 `minecraft-protocol` 及其依赖（`minecraft-data`、`prismarine-*` 等）；离线模式只连
  `127.0.0.1` 测试服务端，无正版会话/网络账号。
