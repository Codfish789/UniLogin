# task-210：1.20.1-Forge `void isolation unavailable … falling back to lockdown` WARN 根因分析（2026-12-26）

**结论：pre-existing 的良性（P3、仅日志）竞态，不是 task-199 线程 defer 或 task-202 reauth 引入，不影响隔离/安全/状态；无需产品代码改动。** 本轮只提交 docs；`AuthManager`/`ForgeEvents`/`PlayerListMixin`/`ForgeBridge`/`ForgeIsolationGuard` 运行代码保持 `2e4cf55` 原样；jar 保持 `20BDF767…`。

## 1. 现象与证据

- client-e2e task-189 最终复测（新 jar `20BDF767…` / 代码 `2e4cf55`）：**111/111 PASS**（main 70/70、relock 21/21、zh 15/15、lock 5/5）；但服务端日志出现 2 次 WARN：
  - `p20-server-stdout.log` L58 `[10:48:56] … UniLogin void isolation unavailable for Forge2Main; falling back to lockdown`（紧邻 `PlayerList: logged in with entity id 1` / `joined the game` 之前）；
  - L110 `[10:53:40] … for Forge2MainB; falling back to lockdown`（同 tick 紧邻 logged in/joined）。
- 两次客户端实际均为 `unilogin:void` / SPECTATOR / `nonAir17=0`，所有断言 PASS；无 `UniLogin teleport to … did not complete`、无 `UniLogin teleport failed`、无 `UniLogin enter void isolation failed`、无 `could not capture inventory backup` 日志。
- 旧 jar `86b40ce4`（9768f2b）在 client-e2e p19 run 中碰巧 0 次；**但不代表旧 jar 无此代码路径**：旧 jar 在 `impl-forge3\server-1201-oldjar`（fresh world/config，port 25697）复现了完全相同的 WARN 2 次（`11:14:15 OldJar210C`、`11:14:19 OldJar210C`；`server-oldjar3.log`、`task210-oldjar-full3.txt` 23/23 PASS）。
- 旧/新 jar 类字节码 SHA-256 前缀：`PlayerListMixin` `b4119960aa776f37` 相同、`ForgeEvents` `891b0ddb0be44c74` 相同、`AuthManager` `f4e3eecde7ae3145` 相同、`ForgeBridge` `c38dd8187ee07ca0` 相同；仅 `ServerGamePacketListenerImplMixin` 因 task-199 不同（`ff5dd6c1…` → `a19b2dc6…`）。`PlayerListMixin.java` 在 `9768f2b..2e4cf55` 的 diff 为 0 行。

## 2. 直接根因（临时诊断栈；未入库）

为定位，临时在 `AuthManager.beginLockIsolation` / `enterVoidIsolation` 加 WARN 调试（构建 debug jar，fresh world 跑 raw full；随后 `git checkout -- AuthManager.java` 还原，`build/libs` 恢复 20BDF jar，`git status` 干净）。`server-1201-task199\server-debug210.log`：

```
[11:16:17] [Server thread/WARN] [UniLogin/]: UniLogin task210-debug enterVoid user=Debug210 thread=Server thread curDim=null pos=null inVoid=false
[11:16:17] [Server thread/WARN] [UniLogin/]: UniLogin void isolation unavailable for Debug210; falling back to lockdown
[11:16:17] [Server thread/WARN] [UniLogin/]: UniLogin task210-debug beginLockIsolation thread=Server thread loaded=true inVoid=false
java.lang.Throwable: task210-debug
  at AuthManager.beginLockIsolation(AuthManager.java:1756)
  at AuthManager.finishJoin(AuthManager.java:911)
  at AuthManager.lambda$onPlayerJoin$1(AuthManager.java:789)
  at ForgeBridge.runOnMain(ForgeBridge.java:80)
  at AuthManager.lambda$onPlayerJoin$2(AuthManager.java:776)
  at CompletableFuture.uniWhenComplete / whenComplete
  at AuthManager.onPlayerJoin(AuthManager.java:776)
  at ForgeEvents.joinSession(ForgeEvents.java:144)
  at ForgeEvents.prepareEarlyJoin(ForgeEvents.java:124)
  at PlayerList.handler$zzc000$unilogin$prepareEarlyJoin(PlayerList.java:960)
  at PlayerList.placeNewPlayer/m_11261_ ...
  at ServerLoginPacketListenerImpl ...
[11:16:17] [Server thread/INFO] [minecraft/PlayerList]: Debug210 … logged in with entity id 1 at (2.5,-60.0,0.5)
[11:16:17] [Server thread/INFO] [minecraft/MinecraftServer]: Debug210 joined the game
[11:16:17] [Server thread/WARN] [UniLogin/]: UniLogin task210-debug enterVoid user=Debug210 thread=Server thread curDim=minecraft:overworld pos=[2.5,-60.0,0.5,0.0,0.0] inVoid=false
```

1. `PlayerListMixin` 在 `PlayerList.placeNewPlayer` **HEAD** 调 `ForgeEvents.prepareEarlyJoin(player)`（task-78 为防初始 overworld chunk/entity 泄漏而设计）。此时 vanilla 尚未执行 `playersByUUID.put`（在 `placeNewPlayer` 后段；`logged in` 日志甚至在 put 之前）。`bridge.player(uuid)` = `PlayerList.getPlayer(uuid)` 返回 null → `bridge.dimension`/`position` 均 null。
2. `onPlayerJoin` 的 `findByName`/`findByUuid` 是异步 DB future；但**若 DB 很快完成、在 `whenComplete` 挂上之前已经完成**（fresh/空库/热缓存时可能），`whenComplete` 会在当前调用线程（Server thread）**同步**执行 `lambda$onPlayerJoin$2` → `ForgeBridge.runOnMain` 因为 `server.isSameThread()` 直接 `task.run()` → `finishJoin` → `beginLockIsolation` 在 `prepareEarlyJoin` 内部同步执行。栈上完全没有 auth 线程/`server.execute` 边界即证明。
3. 此时 `enterVoidIsolation` 第一行 `curDim = bridge.dimension(s.key)` 返回 null → **直接 `return false`（在 `s.inVoid=true`、`setGameMode(3)`、`bridge.teleport(...)` 之前）**。因此**这一 WARN 路径下 `ForgeBridge.teleport` 根本没有被调用，不是 teleport 返回 false**；告警文案 “void isolation unavailable … falling back to lockdown” 是笼统措辞。
4. `beginLockIsolation` 随后 `setupAnchorAndRestore(s, account, now)`：`pos=null`，默认配置 `protection.safeSpawn.enabled=false`、`protection.inventoryBackup.enabled=false` → `want=false`，除 `LOG.warn` 外无其它副作用（未创建 pending_restore、未抓背包、未切 gamemode）。
5. `finishJoin` 接着 `startEpisode`：只把 RSA keygen 提交 crypto pool；Challenge 只在 keygen 完成后的 `bridge.runOnMain` 中发送，届时 `placeNewPlayer` 已结束、玩家已注册 → 不会丢 Challenge/GUI；`maybeAutoLogin` 同。
6. `AuthManager.tick`：`wantVoid != s.inVoid`（true vs false）→ 再次 `enterVoidIsolation(s)`；此时 debug 显示 `curDim=minecraft:overworld, pos=[…]`，成功 `setGameMode(3)` + teleport 到 void 并设 void anchor。客户端最终 `unilogin:void`/SPECTATOR/nonAir17=0，全部 PASS。
7. DB 慢一点时 future 在 auth 线程完成 → `server.execute` 排队，回调发生在 `placeNewPlayer` 之后 → 直接成功，无 WARN。这解释为何只有部分 join 出现、旧 p19 恰巧 0 次、换 fresh 库后旧 jar 也出现。

## 3. 安全 / 状态影响评估

- 该 WARN 路径（`curDim==null`）**没有**置 `s.voidIsolationFailed=true`（该字段仅在 `teleport` 返回 false 的分支才置 true）；`s.inVoid` 仍 false、gamemode 未动、anchor 未写入（pos null），`startEpisode` 正常、attempts/deadline 正常。
- `shouldFilterPreVoidOutbound` 仍为 **true**（`!voidFailed && !inVoid && locked && playerInVoidDimension=false` → 过滤保持生效），locked info 过滤同样保持生效 → 不存在“先 lockdown 暴露 overworld 内容”的窗口。真正的 teleport 失败路径才按设计走 plain lockdown（`voidIsolationFailed=true` 关 pre-void 过滤，避免把 lockdown 玩家数据过滤掉），与本 WARN 无关。
- 下 tick 重试成功；客户端只在 void 中收到 Challenge/GUI；无额外踢线/attempts 变化/状态残留；p20 111/111 + 原始 raw full 23/23 均通过。
- 结论：**良性 P3，仅日志误导 + 一次无副作用的首 tick 重试**；不涉及泄密、放行、移动/attack 提前、状态残留。

## 4. 可选清理建议（本轮不改代码，保持 `2e4cf55`/20BDF jar 不变）

1. `AuthManager.beginLockIsolation`：先 `if (bridge.dimension(s.key) == null) return;`（player 尚未注册的 early-join）——不 WARN、不 `setupAnchorAndRestore`；让既有 `AuthManager.tick` 的 `wantVoid != s.inVoid` 在玩家注册后重试（与现在成功路径一致）。
2. 或细分 `enterVoidIsolation` 失败原因：`curDim == null` 为可重试（debug 日志）；仅 `teleport` 失败才 WARN “falling back to lockdown”；可附带 `s.voidIsolationFailed` 判定日志。
3. 如未来加单测：可给 `IsolationPolicy` 加纯策略（early join `dim==null` → defer/retry; teleport false → lockdown），但需触碰 AuthManager 才能有真实覆盖；本轮仅分析，不扩 scope。

## 5. 证据索引

- client-e2e：`scratch\client-e2e\logs\p20-evidence-20bdf767\`（`p20-server-stdout.log` L58/L110；`p20-p20-main-harness.log`；report `REPORT-1.20.1-Forge-client.md` 111/111）。
- 旧 jar 复现：`scratch\impl-forge3\server-1201-oldjar\server-oldjar3.log`；`scratch\impl-forge3\task210-oldjar-full3.txt`（23/23 PASS）。
- 临时 debug：`scratch\impl-forge3\server-1201-task199\server-debug210.log`（已还原源码/构建产物；debug jar 未入库，`build/libs` 已恢复 20BDF767…）。
- 本轮 docs-only 提交后：代码内容仍等同 `2e4cf55`，jar SHA `20BDF76783460CFC18A619B2EDFB3FA7243D5DB942DD207C4EE7F2D10DE662D5` 不变。
