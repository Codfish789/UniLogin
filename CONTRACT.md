# UniLogin 分支契约声明 — 1.20.6-Fabric

- 分支：`1.20.6-Fabric`（orphan 独立分支，无共同历史）
- 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`；`docs/contracts/` 基线副本为该提交的逐文件复制（Spec 1.0，含 406c08b 勘误）
- 体验增补规范：`docs/UX_STANDARD.md`（分支内副本，逐字节复制自 `main@0dc4501`，2026-12-25 最新标准：actionbar 最小号标题、默认 `void` + 完全锁移动、纯 datapack 维度、安全加固；不改变 Spec/Protocol/Schema/API 版本，新增配置/界面/提醒/保护/隔离行为以其为准）
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`（`1.6.4` 为 `unilogin`）
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 统一传输封套：`wire = [discriminator u8 = messageType] || appFrame`，`appFrame = "ULGN" + protocolVersion u16be + messageType u8 + fields`；Fabric 1.20.6 使用 Networking API v1 的 `CustomPayload`（id `unilogin:auth`），payload body 直接为 wire 字节（显式写入/校验首字节 discriminator，无长度前缀、无额外 wrapper；见 `docs/contracts/PROTOCOL.md` §2）
- 字节码目标：Java 21（class major 65）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-1.20.6-Fabric.jar`（唯一 Universal Jar）
- 工具链：Gradle 8.14.9 wrapper、Fabric Loom 1.9.2、Minecraft 1.20.6、Yarn `1.20.6+build.3`（v2）、Fabric Loader 0.16.14、Fabric API 0.100.8+1.20.6
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离/增补（2026-12-25 最新标准，task-84）：主契约（Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0）与 wire 字节、Schema 表结构、API 签名不变；按 `docs/UX_STANDARD.md` 增补：
  1. `config.json → protocol`：`isolationMode` 默认 **`void`**（缺失/非法→`void`+WARN；显式 `lockdown` 仍有效）、`chatReminderIntervalSeconds` 默认 10、`chatReminderDisplay` 默认 `title`；
  2. 数据资源不变：`data/unilogin/dimension/void.json` + `data/unilogin/dimension_type/void.json`（纯 datapack `unilogin:void`，**无 Java 维度注册**）；
  3. 提醒：subtitle 只留命令（10 语种去秒数），新增 `unilogin.reminder.actionbar` ×10 语种（每语种 **167 键**），actionbar 每秒显示 `Time left: Ns · Attempts left: N`（真实剩余次数，错密即时刷新；迟到 `ClientSettings` 整组刷新 title/subtitle/actionbar）；
  4. 未认证安全：C2S 白名单 8 项 / deny 41 项（含 1.20.6 `SpectatorTeleportC2SPacket`；Pong/ResourcePackStatus 于 `ServerCommonNetworkHandler` 拦截；1.20.6 实际包清单经反射校验）、join→void 前 0 overworld chunk/spawn/position、同名/大小写重复登录在 login hello/config 阶段拒绝新连接（旧会话保留）、锁定隐藏他人 player_info/Team/Scoreboard/BossBar/join-leave/他人聊天并在认证/登出切换、启动后补注册别名；
  5. 默认 void 下 SPECTATOR + 位置完全冻结（服务端任意位置包即时回锚、每 tick 拉回、保留 look；客户端本地移动输入锁 `ClientPlayerEntityMixin` 在 `Input.tick` 之后清零）。
  6. task-97（同步 1.20.1-Fabric task-91）：`/logout` 重锁时主动向该玩家发送客户端元数据清除包（Team remove / score reset / objective remove / 19 display 槽置空 / 其可见 CommandBossBar remove；不改服务端状态，认证 resync 恢复；锁定期间新元数据仍被过滤），`isolationListSyncBypass` 放行本次清除。
  偏差/未验证项以 `docs/VERIFICATION.md` 为准
   7. task-139（1.20.6 新增）：重锁锚点落地（floor(Y) 向下 ≤24 格找最高完整固体非液体 + 上方 2 格可通行 → groundY+1，无安全列回退当前 Y；void 固定点不变、返回锚点同样落地）；怪物目标保护（MobEntityMixin.setTarget 对锁定玩家取消 + lock/relock/每 8 tick 清理 target/attacker/Brain ATTACK_TARGET/ANGRY_AT 记忆，protection.mobTargetImmunity 默认 true）；重连 hello reset（客户端 INIT/DISCONNECT 全量重置 ClientAuthState，JOIN 防御性 ClientResetPolicy）。
    偏差/未验证项以 docs/VERIFICATION.md 为准
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）
