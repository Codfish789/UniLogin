# UniLogin 1.16.5-Fabric — E2E / 审计脚本

本目录是 `docs/VERIFICATION.md` 的辅助工具，不参与 Gradle 构建，也不打入 jar。脚本来自实际执行过的 scratch 文件（`D:\Project\UniLogin-scratch\1165fabric-e2e`），路径为当时本机绝对路径，复现时按需修改。

## 文件

| 文件 | 用途 |
| --- | --- |
| `fabric-1165-e2e.js` | Node（minecraft-protocol 1.68，`version:'1.16.5'`，协议 754）raw 客户端。无 UniLogin 客户端 Mod；通过原始 `custom_payload`/`chat`/`title` 包验证协议、聊天命令、title/chat 提醒、void 隔离（RCON 真值）与错密次数/踢出。 |
| `retrofit-1165-e2e.js` + `retrofit-1165-lib.js` + `retrofit-1165-phases-a.js` + `retrofit-1165-phases-b.js` | **task-107 retrofit 主套件**（14 阶段 / 142 步）：actionbar/i18n（en/zh/迟到 locale/nohello）、chat、zero、fail3（hello + nohello）、默认 void 冻结/look/立即回锚/tick 拉回/join 零泄漏、已注册重连、spectate、dup、alias、timeout、有状态 meta 隐藏/认证恢复/logout 主动清除、显式 lockdown（含 ghost 保护）。 |
| `rcon.py` | 极简 RCON 客户端（`python rcon.py <port> "<command>" ...`）；仅本地测试用，密码为一次性 scratch 值。 |
| `audit_server_links.py` | 对 Fabric Loader 运行时生成的 `server-intermediary.jar` 审计最终 jar 的 `net.minecraft` 方法/字段引用（排除仅客户端的 `fabric.client` 类）。 |
| `audit_bytecode_links.py` | 对合并 client+server intermediary 审计全部引用（含客户端类）。 |

## 运行前提

- 服务端：Minecraft 1.16.5 + Fabric Loader 0.16.14 + Fabric API 0.42.0+1.16（**核心壳 `fabric-api-0.42.0+1.16.jar` + 45 个模块 jar**，见 `docs/VERIFICATION.md` §3）+ `UniLogin-1.0.0-1.16.5-Fabric.jar`；`online-mode=false`（仅测试）；RCON 开启（默认脚本用端口 `25581`、密码 `unilogin-e2e-rcon`；`server-port=25580`）。
- Node：`minecraft-protocol@1.68`（脚本顶部 require 指向 `D:\Project\UniLogin-scratch\cross-e2e\client\node_modules\minecraft-protocol`，按本机调整）。
- 配置：retrofit 主套件自己写入/回滚 `--cfg`（默认 `D:\Project\UniLogin-scratch\1165fabric-server\config\unilogin\config.json`）并执行 `unilogin reload`；每阶段都会恢复默认（`void`/`title`/10/60）或显式设置所需值（`lockdown`、`chat`、`interval=0`、`timeout=10`）。
- 老脚本 `fabric-1165-e2e.js` 是 retrofit 前的历史阶段（lockdown/chat/void/negative，旧 subtitle 带秒数），已被新 UX 取代，仅作历史留档；最新证据以 `retrofit-1165-e2e.js` 为准。

## 命令

```powershell
# 例：最终一次 52/52 的四个阶段（每阶段使用新的一次性用户名；retrofit 前历史脚本）
node fabric-1165-e2e.js --phase=lockdown --user=FinalLock3141 --port=25580 --out=lockdown.json
# （将 config 切到 chat 并 unilogin reload）
node fabric-1165-e2e.js --phase=chat     --user=FinalChat7050 --port=25580 --out=chat.json
# （将 config 切到 void + title 并 unilogin reload）
node fabric-1165-e2e.js --phase=void     --user=FinalVoid7062 --port=25580 --out=void.json
# （恢复 lockdown/title 并 unilogin reload）
node fabric-1165-e2e.js --phase=negative --user=FinalNeg8531  --port=25580 --out=negative.json

python rcon.py 25581 "unilogin reload" "list"
python audit_server_links.py
python audit_bytecode_links.py

# ---- task-107 retrofit 主套件（14 阶段 / 142 步；每个阶段用新的一次性用户后缀）
foreach ($ph in 'actionbar','nohello','fail3','fail3nohello','defaultvoid','rejoin','spectate','dup','alias','meta','lockdown','chat','zero','timeout') {
  node retrofit-1165-e2e.js --phase=$ph --user="h$ph$(Get-Random -Minimum 100 -Maximum 999)" --out="final2-$ph.json"
}
```

## 说明 / 限制

- 这是 **raw 协议客户端**，不是真实 Minecraft 客户端；不验证 GUI 视觉、眼睛按钮、客户端本地预测封锁、真实渲染。真实客户端验收项见 `docs/VERIFICATION.md` §7（本轮 UNVERIFIED）。
- 脚本不打印密码；结果 JSON 记载步骤断言与包级日志（`password not logged`）。
- `lockdown` 结果 JSON 中历史步骤名 `Non-OP /unilogin help denied by permission check` 为早期断言命名：实际行为是 `/unilogin help` 对普通玩家**公开可用**（管理子命令仍需 OP4），仓库内脚本已改名为 `/unilogin help public help shown ...`；断言内容未变。
- 审计脚本的 `OUR_JAR` / `RUNTIME` 常量指向当时 scratch 路径，复现时改成本机实际路径。
- retrofit 套件 raw 客户端会自动回复 1.16.5 的 `teleport_confirm`（真实客户端行为）；不回复会使服务端保持 teleport 状态而忽略移动/视角包。首次运行 `fail3nohello`/`defaultvoid` 曾出现两个非产品缺陷：nohello 踢出时恢复包先于 Disconnect 导致 raw 客户端 ECONNRESET（已改 `disconnect()` 顺序修复）；移动验证用 +1.5 格在目标恰撞地形时触发 vanilla “moved wrongly” 回拉（改为当前方块内 +0.25 格小步）。详见 `docs/VERIFICATION.md` §0。
