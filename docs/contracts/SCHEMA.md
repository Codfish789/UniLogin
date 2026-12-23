# UniLogin 数据契约（SCHEMA.md）

| 项 | 值 |
| :--- | :--- |
| Spec Version | 1.0 |
| Schema Version | **1** |
| Protocol Version | 1 |
| API Version | 1.0.0 |
| Mod 版本 | 1.0.0 |
| 适用范围 | 全部 `<游戏版本>-<加载器>` 孤立分支；同 `schemaVersion=1` 的 SQLite/MySQL/MariaDB/PostgreSQL/H2 共用同一逻辑模型 |
| 状态 | 冻结（变更须走 Spec 修订并递增 `schemaVersion`） |

本文档是数据库层的唯一规范。任何分支不得增删列、改类型、改唯一性、改索引语义或改事务顺序；分支只可决定 JDBC 驱动版本与内部代码结构。协议线格式见 `PROTOCOL.md`，运行时配置/线程/日志见 `RUNTIME.md`，公共 API 见 `API.md`，通用版本与分支规则见 `CONTRACT.md`。

约定：**本文档所有 `*_time`、`*_until`、`*_expire_time`、`updated_at`、`created_at` 均为 Unix epoch 毫秒（UTC，`long`）；`0` 表示未设置/不适用；业务时间不依赖数据库时区。所有 SQL 必须使用 PreparedStatement 绑定参数，禁止字符串拼接（表前缀除外，见 §4）。**

---

## 1. 总则

### 1.1 逻辑表（Schema v1 恰好四张业务表）

| 逻辑表 | 默认物理名 | 用途 |
| :--- | :--- | :--- |
| meta | `unilogin_meta` | 元信息：`schema_version`、`registration_gate` 等 |
| accounts | `unilogin_accounts` | 账号身份、密码哈希、失败计数/临时封禁、IP 会话、审计时间 |
| ip_bans | `unilogin_ip_bans` | 按 IP 的失败计数与临时封禁 |
| pending_restore | `unilogin_pending_restore` | 未登录期崩服安全恢复快照（原始位置 + 可选暂存背包） |

- 默认表前缀 `unilogin_`，可配置（`storage.tablePrefix`，`RUNTIME.md` §3.12）；所有表名/索引名随前缀替换：`{p}meta`、`{p}accounts`、`{p}ip_bans`、`{p}pending_restore`，以及后文索引名中的 `unilogin_` 前缀。
- Schema v1 **不新增**其他业务表（不建 sessions / migrations / audit 表；审计是文件 `logs/unilogin-audit.log`）。SQLite 内部的 `sqlite_sequence`、数据库系统表不计入逻辑模型。
- 不设外键约束（`FOREIGN KEY`）：各后端对在线 DDL/锁行为不一致，引用完整性由 §8 的写事务在应用层保证。`pending_restore.account_id` 是逻辑关联列，允许悬空（见 §5.4）。
- 无软删除：账号只可被 `/unilogin unregister`（单账号、管理员）或 `/unilogin purge`（按不活跃天数、需二次确认）**硬删除**；不设 `deleted_at`。原因：注销后用户名可立即重新注册（旧哈希不残留）、purge 必须真实回收空间；审计文件永久保留事件记录。`pending_restore` 的删除规则独立（§5.4、§8.8）。
- 后端支持范围：SQLite ≥ 3.35（随 Mod 内置 sqlite-jdbc，基线 **3.46.1.3**，JDBC class major 52/Java 8 可用）；**H2 2.1.214（全部首批分支统一锁定，Java 8 兼容）**；MySQL 8.0.16+；MariaDB 10.6+；PostgreSQL 12+。MySQL 5.7 不支持（CHECK 被忽略、无 `utf8mb4_bin` 以外保证），不在契约范围。
- 命名与大小写：MySQL/MariaDB 表默认 `utf8mb4` + `utf8mb4_bin`；PostgreSQL 身份列 `COLLATE "C"`；SQLite `COLLATE BINARY`（默认）；H2 默认大小写敏感 `VARCHAR`。保证 `username_lower`、`uuid`、`offline_uuid`、`ip_address` 等身份/地址列在所有后端按**字节精确**比较，不依赖数据库 locale/大小写折叠。
- 字符集：库/表/连接统一 UTF-8（MySQL `utf8mb4` / `utf8mb4_bin`，`characterEncoding=utf8`）；连接 `serverTimezone=UTC` 或等价设置（本项目不写 `DATETIME`，时区只影响数据库自身日志）。

### 1.2 身份键与规范化规则

| 概念 | 规则 |
| :--- | :--- |
| canonical 用户名 | 服务端最终 `GameProfile` 名字的原始大小写，**不 trim、不被改写**；长度 1–16 个 UTF-16 code unit；不得含 ASCII 控制字符（0x00–0x1F、0x7F）。Minecraft 服务端已在更早阶段校验名字，本 Mod 不额外放宽。 |
| `username_lower` | `username_canonical.toLowerCase(Locale.ROOT)`，长度 1–32（Unicode 小写可能膨胀）；是离线/未知账号的**主身份键**与全表唯一防冒充键。Java 端必须使用 `Locale.ROOT`，不得使用默认 locale 或 `equalsIgnoreCase` 以外的折叠方式；比较一律经 `username_lower` 等值匹配。 |
| UUID 规范串 | 小写、带连字符的 36 字符 `8-4-4-4-12`（`UUID.toString()`）；解析用 `UUID.fromString` 后重新 `toString()` 校验（拒绝大写/无连字符）。 |
| `offline_uuid` | 1.7.10+：`UUID.nameUUIDFromBytes(("OfflinePlayer:" + username_canonical).getBytes(UTF_8)).toString()`（Java 标准离线 UUID v3）。1.6.4 恒为 `NULL`。它只是**辅助索引**（UUID→账号解析、API 查询、冲突审计）；账号主身份仍是 `username_lower`。改名时按新 canonical 重算。 |
| 入站 UUID 分类（1.7.10+） | `derivedOffline = UUID.nameUUIDFromBytes(("OfflinePlayer:" + incomingName).getBytes(UTF_8))`。`incomingUuid == null || incomingUuid.equals(derivedOffline)` → “离线/未验证凭据到达”，走离线账号路径（离线 UUID 按**玩家实际进服名**计算，而不是 canonical）；否则为“非离线 UUID 到达”，可能是强可信正版、启发式、或 `UNKNOWN`。**非法用户名拒绝**：`incomingName` 为空、UTF-16 长度 >16、小写化后长度 >32，或含 ASCII 控制字符（0x00–0x1F、0x7F）→ 不解析、不建号、不认证，直接以本地化错误拒绝连接（`ERR_IDENTITY_CONFLICT`/`ERR_INTERNAL`，Fail-Closed）；不得截断或改写名字后再查库。1.6.4 同规则。 |
| IP 规范串 | 只接受数字 IP 字面量（IPv4 点分十进制；IPv6 压缩小写；**不得对输入做 DNS 解析**）。Java 用 `InetAddress.getByName` 仅限已通过字面量校验的字符串，再 `getHostAddress().toLowerCase(Locale.ROOT)`；IPv4-mapped IPv6 由 JDK 归一化为 IPv4；去掉 scope id；拒绝非法值。回环：IPv4 `127.0.0.0/8`、IPv6 `::1`。`register_ip` 长度上限 45。 |
| 版本差异 | **1.6.4**：`uuid` 与 `offline_uuid` 恒 `NULL`，账号仅 `username_lower` 主键 + `auth_source='OFFLINE'`；`/unilogin binduuid`、`/unilogin migrate` 在该分支返回 `ERR_NOT_SUPPORTED`；`pending_restore.player_key = username_lower`。**1.7.10+**：`pending_restore.player_key` = 玩家本次连接的 `GameProfile` UUID 规范串（离线/UUID 修复后最终生效 UUID；1.7.10–1.12.2 也可对离线玩家取离线 UUID 规范串）。 |

### 1.3 `auth_source` 枚举与不变量

`auth_source VARCHAR(16)` 仅允许三个值（与 API `AuthSource` 一致）：

| 值 | 含义 | `uuid` | `password_hash` | 可否免密 | 备注 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `OFFLINE` | 密码建立的离线身份（离线 UUID 到达时注册/登录；1.6.4 全部账号） | **必须 NULL** | **必须非 NULL** | 否（仅 IP 会话可选） | 主身份 `username_lower` |
| `UNKNOWN` | 非离线 UUID 到达、但无强可信正版证据（或仅旧密码迁移绑定） | **必须非 NULL** | **必须非 NULL** | **永不**（IP 会话也不适用） | 始终要求密码；可被后续强可信验证升级为 `PREMIUM_VERIFIED` |
| `PREMIUM_VERIFIED` | 强可信正版（TrueUUID `AccountStatus.isPremium()==true` 的 `PREMIUM_VERIFIED`/`ONLINE_MODE`、online-mode 已认证会话、管理员 `binduuid`/`migrate` 绑定）；`PREMIUM_AUTO_PASS`/`PREMIUM_OPTIONAL` 下可免密 | **必须非 NULL** | 允许 NULL（自动建号/未设密）；可非 NULL（`REQUIRE_ALL` 设密或离线迁移保留密码） | 按 `premium.policy` | `uuid` 为主身份，支持改名 |

数据库层强制（DDL 内 `CHECK`，所有后端一致）：

```sql
CHECK (
  (auth_source = 'OFFLINE'          AND uuid IS NULL     AND password_hash IS NOT NULL)
  OR (auth_source = 'UNKNOWN'       AND uuid IS NOT NULL AND password_hash IS NOT NULL)
  OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL)
)
```

应用层还需维持：

1. 1.6.4 分支：所有账号 `uuid IS NULL AND offline_uuid IS NULL AND auth_source='OFFLINE'`；任何写入不得产生其他形态。
2. `uuid IS NULL OR offline_uuid IS NULL OR uuid <> offline_uuid`：绑定 UUID 必须是非离线 UUID；若入站 UUID 等于离线派生值，它永远走离线路径，不写入 `uuid`。
3. `password_hash IS NULL` 仅可能出现在 `PREMIUM_VERIFIED`；`password_hash` 非 NULL 时必须是 §3.6 的合法 `$unilogin$bcrypt-sha256$…` 字符串（长度恰为 80）。实现必须在写入前验证格式；验证失败视为存储损坏/Fail-Closed。
4. `updated_at > 0`，每次 UPDATE 都刷新为当前 epoch ms；`register_time > 0`；`ban_until >= 0`；`failed_attempts >= 0`；`first_fail_time >= 0`。
5. `session_expire_time = 0` ⇔ 无可用 IP 会话；`session_expire_time > 0` 时 `session_ip` 必须非 NULL。`session_epoch` 单调非减，每次成功认证/注销/改密/封禁递增（见 §8）。
6. IPv4-mapped 等归一化后的 IP 才可写入 `register_ip`/`last_login_ip`/`session_ip`/`ip_address`；管理员代注册的 `register_ip` 使用固定哨兵 **`"ADMIN"`**（不是合法 IP，不参与 IP 计数/匹配）。

### 1.4 时间语义

- 所有时间由服务端 `System.currentTimeMillis()` 取得并写入（epoch ms UTC）；不依赖数据库 `NOW()`/`CURRENT_TIMESTAMP`/时区；数据库只存 `BIGINT`。
- 换算：`windowMs = windowSeconds * 1000L`，`banDurationMs = banSeconds * 1000L`；RUNTIME 中秒/毫秒键到存储层的换算在本层完成，不得四舍五入丢失。
- `register_time`：行插入时刻。`last_login_time`：最近一次成功认证（非 EXEMPT）时刻，0=从未。`password_updated_at`：最近一次密码设置/修改时刻，0=从未设密。`updated_at`：任何 UPDATE 的时刻。
- `ban_until`：0=无封禁；`> now` 生效；`<= now` 视为已过期（读取时逻辑清零）。`first_fail_time`：当前失败统计窗口起点，0=无窗口。
- 所有“是否过期/是否在窗口内”的比较用服务端当前时钟；不信任客户端时间（协议无客户端时间字段）。

---

## 2. 逻辑模型与列定义

### 2.1 `unilogin_meta`

| 列 | 类型 | 空 | 默认 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `meta_key` | `VARCHAR(64)` | NOT NULL | — | 主键；v1 已定义键：`schema_version`、`schema_updated_at`、`registration_gate`。允许未来版本追加键；未知键保留不删。 |
| `meta_value` | `VARCHAR(255)` | NOT NULL | — | 字符串值。`schema_version` 为十进制整数文本（v1 = `"1"`）；`schema_updated_at` 为 epoch ms 文本；`registration_gate` 固定 `"0"`（仅作跨 JVM 注册串行化行锁锚点）。 |
| `updated_at` | `BIGINT` | NOT NULL | — | 行最近更新时间（epoch ms）。 |

初始行（v1 初始化/升级成功时写入；幂等）：

| `meta_key` | `meta_value` | 语义 |
| :--- | :--- | :--- |
| `schema_version` | `"1"` | 唯一权威 schema 版本；启动时必须读取并校验 |
| `schema_updated_at` | 迁移完成时刻（ms 字符串） | 信息/审计用；不参与判定 |
| `registration_gate` | `"0"` | 远程库注册事务取行锁用（`SELECT … FOR UPDATE`）；SQLite 由写队列串行化，不使用该锁 |

应用启动必须保证 `registration_gate` 行存在：缺失则幂等插入 `('registration_gate','0',now)`；无法写入 → Fail-Closed（§10）。

### 2.2 `unilogin_accounts`

| # | 列 | 类型 | 空 | 默认 | 说明 |
| :-- | :--- | :--- | :--- | :--- | :--- |
| 1 | `id` | `BIGINT` 自增 PK | NOT NULL | 自增 | 代理主键；仅内部引用，不作外部身份；删除后不复用（各后端自增语义；不承诺严格连续）。 |
| 2 | `username_lower` | `VARCHAR(32)` | NOT NULL | — | `Locale.ROOT` 小写；**全表唯一**（防大小写冒充/并发注册）；离线/未知主身份。 |
| 3 | `username_canonical` | `VARCHAR(32)` | NOT NULL | — | 首次注册/最近一次正版改名后的规范大小写；仅展示与名称计算用。 |
| 4 | `uuid` | `VARCHAR(36)` | NULL | NULL | 强可信/绑定的非离线 UUID 规范串；**唯一**（多 NULL 合法）。`PREMIUM_VERIFIED`/`UNKNOWN` 必填；`OFFLINE` 必为 NULL。 |
| 5 | `offline_uuid` | `VARCHAR(36)` | NULL | NULL | 由 `username_canonical` 派生的离线 UUID（v3）；**唯一**（多 NULL 合法）。1.7.10+ 所有账号必填（含正版）；1.6.4 恒 NULL。 |
| 6 | `auth_source` | `VARCHAR(16)` | NOT NULL | — | `OFFLINE` / `PREMIUM_VERIFIED` / `UNKNOWN`；CHECK 约束见 §1.3。 |
| 7 | `password_hash` | `VARCHAR(100)` | NULL | NULL | `$unilogin$bcrypt-sha256$<cost>$<salt22><hash31>`（§3.6，固定 80 字符）；`OFFLINE`/`UNKNOWN` 必填；`PREMIUM_VERIFIED` 可 NULL。 |
| 8 | `register_ip` | `VARCHAR(45)` | NOT NULL | — | 首次注册/自动建号时的生效 IP；管理员代注册为 `"ADMIN"`。 |
| 9 | `last_login_ip` | `VARCHAR(45)` | NULL | NULL | 最近成功认证时的生效 IP；从未成功认证为 NULL。 |
| 10 | `register_time` | `BIGINT` | NOT NULL | — | 行创建时刻（epoch ms）。 |
| 11 | `last_login_time` | `BIGINT` | NOT NULL | 0 | 最近成功认证时刻；0=从未。purge 不活跃基准。 |
| 12 | `password_updated_at` | `BIGINT` | NOT NULL | 0 | 最近设置/修改密码时刻；0=从未设密（仅 `PREMIUM_VERIFIED` 且 hash NULL）。 |
| 13 | `failed_attempts` | `INT` | NOT NULL | 0 | 账号维度当前统计窗口内的密码失败次数；成功认证后清零；触发封禁后保持（到期/解封清零）。 |
| 14 | `first_fail_time` | `BIGINT` | NOT NULL | 0 | 当前账号失败窗口起点；0=无窗口。 |
| 15 | `ban_until` | `BIGINT` | NOT NULL | 0 | 账号临时封禁截止；0=未封禁；`> now` 生效。 |
| 16 | `session_ip` | `VARCHAR(45)` | NULL | NULL | 生效 IP 会话绑定的生效 IP；无会话为 NULL。 |
| 17 | `session_expire_time` | `BIGINT` | NOT NULL | 0 | IP 会话过期时刻；0=无会话。**同时承担 IP 会话有效期**（v1 不设独立 session 表）。 |
| 18 | `session_epoch` | `BIGINT` | NOT NULL | 0 | 会话代际/吊销计数：每次成功签发会话、`/logout`、改密、封禁、管理员重置、正版改名均 +1；用于失效内存缓存与审计。不暴露给客户端；不是会话令牌。 |
| 19 | `updated_at` | `BIGINT` | NOT NULL | — | 行最近更新时间；每次 UPDATE 刷新。 |

说明：

- 表中不保存明文密码、随机盐单独列、RSA 私钥、nonce、IP 会话令牌或任何客户端凭据。BCrypt 盐包含在 `password_hash` 字符串内；随机盐、哈希永不出 API/日志/审计（`RUNTIME.md` §8）。
- `session_ip/session_expire_time/session_epoch` 是**服务端单方面** IP 会话状态；不向客户端下发 token；客户端零凭证落盘。
- `failed_attempts/first_fail_time/ban_until` 与 `ip_bans` 的对应列算法完全一致（§9.3），便于跨维度对称维护。
- “在线/未登录锁定”状态、认证锚点、倒计时、challenge nonce、在途任务锁**不落库**，按任务书要求以 UUID（1.6.4 为 `username_lower`）为 key 存内存并随断线回收；数据库只存本表持久字段。

索引（v1，全部后端等价）：

| 索引名 | 列 | 唯一 | 用途 |
| :--- | :--- | :--- | :--- |
| `uq_unilogin_accounts_username_lower` | `username_lower` | 是 | 主身份查询、并发注册唯一性、防大小写冒充 |
| `uq_unilogin_accounts_uuid` | `uuid` | 是（多 NULL 允许） | 正版 UUID 主身份解析、binduuid 冲突检测 |
| `uq_unilogin_accounts_offline_uuid` | `offline_uuid` | 是（多 NULL 允许） | 离线 UUID 辅助解析、冲突审计 |
| `idx_unilogin_accounts_register_ip` | `register_ip` | 否 | 单 IP 注册数统计 |
| `idx_unilogin_accounts_ban_until` | `ban_until` | 否 | 封禁维护/巡检（可选查询） |

### 2.3 `unilogin_ip_bans`

| 列 | 类型 | 空 | 默认 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `ip_address` | `VARCHAR(45)` | NOT NULL | — | 主键；规范化的生效 IP（不存 `"ADMIN"`，不存回环未确认真实来源的 IP）。 |
| `failed_attempts` | `INT` | NOT NULL | 0 | IP 维度当前窗口失败次数；成功登录**不**清零。 |
| `first_fail_time` | `BIGINT` | NOT NULL | 0 | 当前窗口起点；0=无窗口。 |
| `ban_until` | `BIGINT` | NOT NULL | 0 | IP 临时封禁截止；0=未封禁。 |
| `updated_at` | `BIGINT` | NOT NULL | — | 最近更新时间。 |

索引：`idx_unilogin_ip_bans_ban_until (ban_until)`。

语义：

- 仅在 `bans.ip.enabled=true` **且** 生效 IP 属于“可确认真实 IP”（`RUNTIME.md` §3.8：非回环直连，或经显式 `proxy.trustedProxies` + 已验证转发得到的真实 IP）时才读写本表；否则完全不写、不据此拒绝（避免 NAT/回环误伤）。
- 成功登录只清账号计数，不动本表（任务书要求）；本表计数仅由管理员 `/unilogin unban <ip>`、窗口轮换（`now - first_fail_time > windowMs` 时下一次失败重新从 1 计）、封禁到期后的惰性重置、或下方清理任务清除。
- 清理：启动后及每 24h 可执行 `DELETE FROM ip_bans WHERE (ban_until > 0 AND ban_until <= now) OR (ban_until = 0 AND first_fail_time > 0 AND first_fail_time + windowMs <= now)`；删除与逻辑重置等价，非必须（读取时始终逻辑判断）。管理员 `/unilogin unban <ip>` 直接 `DELETE` 该行。
- 回环（127.0.0.0/8、::1）或未确认真实转发时：不得写入本表、不得套用 IP 封禁；记录 WARN（去重，避免刷屏）。

### 2.4 `unilogin_pending_restore`

用途：仅在 `protection.inventoryBackup.enabled=true` 或 `protection.safeSpawn.enabled=true` 时使用。玩家进入 `UNAUTHENTICATED` 锁定前，将“原始位置/朝向 + 可选背包快照”写入本表；认证成功后按 §9.4 的状态机恢复并删除。`pending_restore` 是未认证期唯一权威恢复依据。

| 列 | 类型 | 空 | 默认 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `player_key` | `VARCHAR(64)` | NOT NULL | — | 主键。1.7.10+：本次连接最终 `GameProfile` UUID 规范串；1.6.4：`username_lower`。 |
| `account_id` | `BIGINT` | NULL | NULL | 逻辑关联 `accounts.id`；若入表时账号尚未创建（未注册的新玩家）为 NULL，注册/绑定事务中回填。**不设 FK**；悬空允许（账号被 unregister 后保留快照，重注册时通过 `player_key` 命中并回填）。 |
| `dimension` | `VARCHAR(128)` | NOT NULL | — | 原维度标识：1.6.4–1.12.2 存维度整数十进制文本（如 `"0"`、`"-1"`、`"7"`）；1.13+ 存维度注册表 key（如 `"minecraft:overworld"`、`"modid:dim"`）。同一 `backup_format`/同分支可解析；跨 MC 版本不保证。 |
| `pos_x` | `DOUBLE` | NOT NULL | — | 原始 X（1.7.10–1.12.2 存 `double`；精度按平台坐标）。 |
| `pos_y` | `DOUBLE` | NOT NULL | — | 原始 Y。 |
| `pos_z` | `DOUBLE` | NOT NULL | — | 原始 Z。 |
| `yaw` | `REAL` | NOT NULL | — | 原始 yaw（float）。 |
| `pitch` | `REAL` | NOT NULL | — | 原始 pitch（float）。 |
| `inventory_backup` | `BLOB`/`MEDIUMBLOB`/`BYTEA` | NULL | NULL | `inventoryBackup.enabled=true` 时必填：背包快照字节（平台 NBT 序列化后 gzip；内容对各分支/版本不透明）。`inventoryBackup.enabled=false` 且仅安全出生点时 NULL。 |
| `backup_format` | `VARCHAR(32)` | NULL | NULL | `inventory_backup` 非 NULL 时必填；与 `inventory_backup` 同 NULL 性。v1 值：`unilogin:nbt-gzip-v1`（1.7.10–1.12.2、1.13–1.20.1 使用相同标识，payload 为各自版本原版 NBT 的 gzip 字节；**跨 MC 版本不承诺可互读**，按 `backup_format` + 当前分支识别；不认识的格式→不覆盖/不清理、Fail-Closed）。 |
| `backup_sha256` | `VARCHAR(64)` | NULL | NULL | `inventory_backup` 非 NULL 时必填：`inventory_backup` 原始字节的 SHA-256 小写十六进制（64 字符）；与 backup 同 NULL 性。恢复前必须重算比对。 |
| `created_at` | `BIGINT` | NOT NULL | — | 行首次创建时刻。 |
| `updated_at` | `BIGINT` | NOT NULL | — | 最近一次写入时刻（每次 upsert 刷新）。 |

索引：`idx_unilogin_pending_restore_account (account_id)`、`idx_unilogin_pending_restore_updated_at (updated_at)`（purge/清理用）。

约束（应用层强制，跨后端一致）：

- `inventory_backup IS NULL` ⇔ `backup_format IS NULL` ⇔ `backup_sha256 IS NULL`；三者要么全 NULL（仅位置）要么全非 NULL（位置+背包）。
- 行存在即表示“该玩家的原始位置/背包由本表持有，认证成功必须按 §9.4 恢复并删除后再放行”。**同一 `player_key` 只允许一行**（`UPSERT`；已有行不得用未认证玩家当前（可能已清空）的状态覆盖；见 §9.4）。
- 行不得因普通断线/Kick/服务器正常停服而删除；只有 §9.4 的成功恢复提交、`/unilogin purge`、或管理员明确 `purge` 清理才删除（`unregister` 不删，保护暂存物品）。
- 行数上限不作为安全边界；异常增长由 purge 清理。

---

## 3. 身份解析、冲突与迁移规则（依赖本表的权威算法）

本节与 `RUNTIME.md` §4 的认证流程一一对应；实现必须按此顺序解析。

### 3.1 输入

一次连接进入 Play 阶段后，服务端读取此刻最终生效的 `GameProfile`（`name`、`id`；1.6.4 无 `id`）。`incomingName = profile.name`；`username_lower = incomingName.toLowerCase(Locale.ROOT)`；1.7.10+ `incomingUuid = profile.id`，`offlineDerived = UUIDv3("OfflinePlayer:" + incomingName)`；`isOfflineUuidArrival = incomingUuid == null || incomingUuid.equals(offlineDerived)`。对在线模式/强可信状态：见 §3.2。

### 3.2 强可信正版判定（写入/升级 `PREMIUM_VERIFIED` 的前提）

按以下优先级，任一成立即 `strongPremium = true`：

1. **online-mode 已认证会话**：服务端 `online-mode=true` 且本 Mod 被 `auth.enableInOnlineMode=true` 强制启用；玩家能进入 Play 说明已通过 Mojang 会话验证。
2. **TrueUUID 反射软集成**（仅 1.7.10+；不编译依赖、不虚构 1.7.10 上游构建）：类 `cn.alini.trueuuid.api.TrueuuidApi` 存在时，经反射调用 `getStatus(player)`（优先）或 `getStatus(UUID)` 得到 `AccountStatus` 枚举，反射调用 `isPremium()`；为 `true`（对应 `PREMIUM_VERIFIED`、`ONLINE_MODE`）→ 强可信；`OFFLINE_FALLBACK` → 非强可信（走离线路径，不得误判）；`UNKNOWN` → 非强可信。反射失败/类不存在 → 视为无信号（DEBUG 记录一次），不得抛错、不得阻断登录。
3. **可插拔 SPI**（`API.md` §8）：通过 `ServiceLoader`/显式注册的 `PremiumVerifier` 返回 `PREMIUM_VERIFIED` 或 `ONLINE_MODE`（`isPremium()==true`）→ 强可信；`OFFLINE_FALLBACK`/`UNKNOWN`/异常 → 非强可信。1.7.10 无上游 TrueUUID 构建时由兼容 Mod/整合包提供 SPI 适配器。
4. **管理员显式绑定**：`/unilogin binduuid`/`/unilogin migrate` 是 OP4 的显式信任行为，直接把目标账号的 `auth_source` 置为 `PREMIUM_VERIFIED`（不要求运行时再次强可信）。
5. **显式启发式兜底**：仅当 `premium.trustNonOfflineUuidAsPremium=true`（默认 false）且 `incomingUuid` 非空、非离线派生、`incomingUuid.version() == 4`，且（若 `premium.requireSignedTextures=true`）`GameProfile` 含 Mojang 签名有效的 `textures` 属性时，才视为启发式可信 → 可按 `PREMIUM_VERIFIED` 处理（审计 `HEURISTIC_PREMIUM`）。`requireSignedTextures` 的签名验证按 Mojang Yggdrasil 公钥验证 `textures` 属性；分支无法完成验证时按校验失败处理（Fail-Closed），不得跳过。

否则 `strongPremium=false`。**没有上述证据时，绝不允许自动免密或自动升级为 `PREMIUM_VERIFIED`。** 非离线 UUID 且非强可信 → `UNKNOWN` 档：必须密码；可注册（密码）后成为 `UNKNOWN` 账号，或与既有离线账号按 §3.4 冲突处理。

### 3.3 解析顺序（1.7.10+）

记 `A_by_uuid = SELECT … FROM accounts WHERE uuid = incomingUuid`（仅 `incomingUuid` 非空且非离线派生时执行），`A_by_name = SELECT … FROM accounts WHERE username_lower = username_lower`。

1. **到达为离线/未验证（`isOfflineUuidArrival`）**：
   - `A_by_name` 存在：
     - `auth_source='OFFLINE'`（`uuid IS NULL`）→ 密码登录候选（离线账号）。
     - `auth_source IN ('PREMIUM_VERIFIED','UNKNOWN')`（`uuid IS NOT NULL`）→ **离线撞已绑定账号**：连接/认证**直接拒绝**（`ERR_IDENTITY_CONFLICT`/协议 27；定位文案 `unilogin.kick.premium_bound_offline`），无论是否提供密码、无论 `conflictPolicy`；审计 `IDENTITY_CONFLICT`，不自动解绑、不覆盖 UUID、不重建 `GameProfile`。大小写变体经 `username_lower` 命中，同样拒绝。
   - `A_by_name` 不存在 → 未注册：按 `registration.allowRegistration` 提示注册；玩家注册密码成功后创建 **`OFFLINE`** 行（1.7.10+ 写入 `offline_uuid` 派生值，`uuid=NULL`）；不允许以离线到达新建/升级正版。
2. **到达为非离线 UUID（`!isOfflineUuidArrival`）**：
   - 先按 `uuid` 查 `A_by_uuid`（正版主身份优先）：
     - 命中：进入“已绑定账号”分支（§3.3.1）。即使 `username_lower` 另有账号，也以 `uuid` 命中的账号为准并检查改名冲突。
     - 未命中：再按 `username_lower` 查 `A_by_name`：
       - 命中且其 `uuid IS NULL`（`OFFLINE`）→ **离线先注册、正版后续进服**：走 `conflictPolicy`（§3.4）。
       - 命中且其 `uuid IS NOT NULL`（`UNKNOWN` 绑定另一非离线 UUID）→ 双非离线 UUID 同名冲突：拒绝 `ERR_IDENTITY_CONFLICT`，记录 pending 迁移（§3.5）供管理员处理；不得自动覆盖/合并。
       - 未命中 → “无既有账号”分支（§3.3.2）。
3. **管理员命令目标解析**（`/unilogin * <player>`）：只按 `username_lower` 解析；找不到 → `ERR_TARGET_NOT_FOUND`（命令本地错误，不上线缆）。`/unilogin unban` 的目标参数若可解析为合法 IP 字面量，则按 IP 处理，否则按用户名。

#### 3.3.1 已绑定账号（`A_by_uuid` 命中）分支

记 `strong = strongPremium`；`A = A_by_uuid`；`nameMatches = A.username_lower.equals(username_lower)`。

- **`nameMatches == false`（正版改名）**：
  - 允许改名的条件：`strong==true` **且** `A.auth_source IN ('PREMIUM_VERIFIED','UNKNOWN')`；若 `A.auth_source='UNKNOWN'` 且 `strong==true` 同时升级为 `PREMIUM_VERIFIED`。
  - 新名字被其他账号占用（`A_by_name` 存在且 `id != A.id`）→ **拒绝** `ERR_IDENTITY_CONFLICT`，审计 `IDENTITY_CONFLICT`（不改名、不合并；管理员必须先处理占用账号）。无论占用方 source；`conflictPolicy` 不适用于“已绑定账号改名冲突”。
  - 新名字未被占用 → 在成功认证事务中更新 `username_canonical = incomingName`、`username_lower`（新值）、`offline_uuid = 派生新 canonical`、`session_epoch += 1`、清空 IP 会话（`session_ip=NULL`、`session_expire_time=0`），其余密码/绑定/失败计数保留；审计 `PREMIUM_RENAME`。改名后账号的 `uuid` 不变，仍为 `uuid` 主身份。
  - 若 `strong==false`（例如非强可信且不满足启发式）而 UUID 却命中已绑定账号：**拒绝** `ERR_IDENTITY_CONFLICT`（不得凭“声称的 UUID”自动免密或改名；需先强可信验证；或由管理员处理）。注意这种情况也可能是 TrueUUID 回退后仍保留非离线 UUID 的异常环境，按 Fail-Closed 拒绝。
- **`nameMatches == true`**：
  - `strong==true`：按 `premium.policy` 判定是否需密码：
    - `PREMIUM_AUTO_PASS`：免密通过（`authMethod=PREMIUM_AUTO`），即使 `password_hash` 非 NULL 也不要求密码；密码仍可用于非强可信到达时的回退校验（但若 `uuid` 非空，离线到达会被 §3.3-1 拒绝；实践中密码用于 `REQUIRE_ALL`/`PREMIUM_OPTIONAL` 切换或迁移后校验）。
    - `PREMIUM_OPTIONAL`：`password_hash IS NULL` → 免密（`PREMIUM_AUTO`）；`password_hash IS NOT NULL` → **必须密码**（`PASSWORD`；这项即“可选主动绑密”）。
    - `REQUIRE_ALL`：`password_hash IS NULL` → 进入“首次设密”流程（见下）；非 NULL → 必须密码。
  - `strong==false`：若 `A.auth_source='PREMIUM_VERIFIED'` 或 `'UNKNOWN'`，且 `A.password_hash IS NOT NULL` → 可走**密码登录**（`PASSWORD`，按 policy：`PREMIUM_OPTIONAL`/`REQUIRE_ALL` 需密码；`PREMIUM_AUTO_PASS` 下非强可信到达不得免密，仍须密码）；`password_hash IS NULL` → 无凭据，拒绝 `ERR_IDENTITY_CONFLICT`（提示使用强可信正版客户端/联系管理员）。若 `A.auth_source='UNKNOWN'` 且本次 `strong==true`，成功时升级为 `PREMIUM_VERIFIED`。
  - 注意：非离线到达但非强可信时，若账号来源为 `UNKNOWN` 且 `password_hash` 非 NULL，成功登录后 `auth_source` 仍为 `UNKNOWN`（除非本次强可信升级）；`PREMIUM_VERIFIED` 账号以 `PASSWORD` 方式成功不降级来源。
- **首次设密（`password_hash IS NULL` 且强可信/`REQUIRE_ALL`）**：按注册语义处理：玩家通过 `/register <pw> <confirm>`（GUI 注册）设置密码；该账号已存在（`PREMIUM_VERIFIED`，uuid 已绑定），不新建行；事务内 `UPDATE password_hash, password_updated_at, updated_at`，`auth_source` 保持 `PREMIUM_VERIFIED`，不触发 `UniLoginRegisterEvent`（无新账号；可由 `UniLoginAuthSuccessEvent(PASSWORD)` 感知成功）。
- **改密/注销**：`/changepassword`、`/logout` 语义见 `RUNTIME.md` §5/§7；全部走本表行更新。

#### 3.3.2 无既有账号（非离线 UUID、未命中）分支

- 若 `strongPremium==true`（或启发式可信）：**自动建号** `PREMIUM_VERIFIED`：`uuid=incomingUuid`、`username_canonical=incomingName`、`username_lower=…`、`offline_uuid=派生`、`password_hash=NULL`、`register_ip=生效 IP`、`register_time=now`；随后
  - `PREMIUM_AUTO_PASS` → 直接 `AUTHENTICATED`（`PREMIUM_AUTO`）；`PREMIUM_OPTIONAL` → 直接 `AUTHENTICATED`（`PREMIUM_AUTO`，无密码）；`REQUIRE_ALL` → 保持锁定并提示首次设密（设密成功才 `AUTHENTICATED`）。
  - 自动建号先检查 `username_lower` 未被占用（若被占用则按 §3.4 冲突处理，不能插入）。`account_id` 写入同事务。
  - 触发 `UniLoginRegisterEvent`（trigger=`PREMIUM_AUTO_PROVISION`），再按是否立即放行触发 `UniLoginAuthSuccessEvent`。
- 若 `strongPremium==false`（默认）：不是正版自动建号，也不是正版免密。按 `UNKNOWN` 处理：玩家须走注册/设密流程（`registration.allowRegistration` 为 true 时）：`/register <pw> <confirm>` 成功后创建 **`UNKNOWN`** 账号（`uuid=incomingUuid`、`password_hash=非空`、`offline_uuid=派生`），并（`autoLoginOnRegister=true`）认证成功；不触发正版自动放行。既有 `A_by_name` 的情况见 §3.4。

### 3.4 冲突策略 `premium.conflictPolicy`（离线先注册，正版后续进服）

场景：`!isOfflineUuidArrival` 且 `A_by_uuid` 未命中、`A_by_name` 命中且 `A_by_name.uuid IS NULL`（`OFFLINE` 离线账号）。**不论本次是否强可信**（`strongPremium` 决定后续来源，不决定是否冲突）。将本次非离线 UUID 记入内存 pending 迁移表（§3.5；key=`username_lower`，值=`{uuid, seenAt, ttl=premium.migration.pendingTtlMinutes}`，最多 1024 项，超出淘汰最旧）。

- **`DENY_CONFLICT`（默认）**：拒绝该连接/认证（`ERR_IDENTITY_CONFLICT` / 协议 27；文案 `unilogin.kick.identity_conflict`），不绑定、不改行、不登录；记录审计 `IDENTITY_CONFLICT`（含 username、uuid、policy=`DENY_CONFLICT`）。管理员可随后执行 `/unilogin migrate <player>`（§3.5）或 `/unilogin binduuid <player> <uuid>` 完成人工迁移。不得把该次连接自动计为密码失败（未进行密码校验）。
- **`REQUIRE_MIGRATION`**：不直接拒绝，进入“旧密码核验迁移”流程：以 `A_by_name` 为对象，要求玩家输入原离线密码（`/login <pw>` 或 GUI 登录；`action=LOGIN`）；校验通过后**原子迁移**：同一事务内更新该行 `uuid=incomingUuid`、`username_canonical=incomingName`（若因大小写不同则以当前进服名为准）、`username_lower`（若进服名与原名仅大小写不同则不变；若完全不同且未占用则可改，占用则先拒绝 `ERR_IDENTITY_CONFLICT`）、`offline_uuid=派生`、`auth_source = strongPremium ? 'PREMIUM_VERIFIED' : 'UNKNOWN'`、`password_hash` 保留（不删除旧密码）、`session_epoch += 1`、清空旧 IP 会话、`updated_at=now`，并按成功登录更新 `last_login_time/ip`、清账号失败计数；提交后 `AUTHENTICATED`（`PASSWORD`）。若 `strongPremium && policy` 允许免密（`PREMIUM_AUTO_PASS` 或 `PREMIUM_OPTIONAL` 且此时无密码——但本场景账号必有密码）→ **迁移当次仍必须用旧密码**；迁移成功后按 `premium.policy` 决定后续是否免密：`PREMIUM_AUTO_PASS` 后续强可信到达可免密；`PREMIUM_OPTIONAL` 因保留密码 → 后续需密码；`REQUIRE_ALL` 需密码。若密码错误 → 按普通 `ERR_INVALID_PASSWORD` 处理并计入账号（及启用时的 IP）失败计数；未触发封禁前可重试；达到阈值照常封禁。审计 `MIGRATION_COMPLETE`（`method=PASSWORD`）。pending 表项成功后移除。
  - 若旧离线账号处于临时封禁：先按封禁规则拒绝（`ERR_ACCOUNT_TEMP_BANNED`），不允许迁移绕过封禁。
  - `REQUIRE_MIGRATION` 仅是“用旧密码换绑 UUID”，不会删除密码，也不会自动提升未强可信者为 `PREMIUM_VERIFIED`（→`UNKNOWN`，仍必须密码）。
- 迁移完成后 `A_by_name` 即 `A_by_uuid`，后续走 §3.3.1。
- 若玩家在 `REQUIRE_MIGRATION` 提示后不迁移，则仍不能以新 UUID 免密进入；不得临时新建第二个同名账号。

### 3.5 管理员迁移与 pending 表

- pending 迁移表：进程内 `ConcurrentHashMap<username_lower, PendingMigration{uuid, seenAt}>`，TTL=`premium.migration.pendingTtlMinutes`（默认 30，热重载后按新 TTL 判定），上限 1024（LRU/最旧淘汰）；不落库，重启丢失（管理员仍可用显式 `binduuid`）。仅在 §3.4 冲突（`A_by_uuid` 未命中 + `A_by_name` `OFFLINE`）或 §3.3-2 的 `UNKNOWN` 同名冲突时写入。
- `/unilogin migrate <player>`：按 `username_lower` 找账号；要求存在未过期 pending 项；要求账号 `uuid IS NULL AND auth_source='OFFLINE'`（若已是 `UNKNOWN` 且其 uuid 等于 pending uuid → 可升级为 `PREMIUM_VERIFIED`）；要求 pending uuid 未被其他账号占用；否则返回本地错误（`ERR_NO_PENDING_MIGRATION` / `ERR_UUID_ALREADY_BOUND` / `ERR_UUID_IN_USE` / `ERR_TARGET_NOT_FOUND`）。成功：事务内绑定 `uuid`、`auth_source='PREMIUM_VERIFIED'`、保留 `password_hash`、`session_epoch += 1`、清 IP 会话、`updated_at=now`；移除 pending；审计 `MIGRATE`（`method=ADMIN`）；若目标在线且已认证，不强制踢出（绑定在下一次登录生效；如需立即生效管理员可执行踢出/让其重连）；状态字段不触碰 `last_login_*`。
- `/unilogin binduuid <player> <uuid>`：校验参数 UUID 规范（非法 → 本地 `ERR_INVALID_ARGUMENT`）；目标账号存在；若目标 `uuid` 已等于给定值 → 幂等成功（不重复写，审计可记 `NOOP`）；若目标 `uuid` 非 NULL 且不同 → `ERR_UUID_ALREADY_BOUND`；若给定 uuid 已被其他账号占用 → `ERR_UUID_IN_USE`；1.6.4 → `ERR_NOT_SUPPORTED`；禁止绑定等于目标 `offline_uuid` 的 UUID（离线 UUID 不是正版 UUID → `ERR_INVALID_ARGUMENT`）。成功：`uuid=给定值`、`auth_source='PREMIUM_VERIFIED'`（管理员显式信任）、保留密码、`session_epoch += 1`、清 IP 会话、`updated_at=now`；审计 `BIND_UUID`。不自动改名（canonical 保持；`offline_uuid` 不变——它始终由 canonical 派生）。
- 1.6.4 分支：两个命令返回 `ERR_NOT_SUPPORTED`，不写 uuid 字段（恒 NULL）。

### 3.6 密码哈希格式与升级（存储表示）

- v1 仅支持 `bcrypt-sha256`：`prehash = Base64(SHA-256(UTF_8(password)))`（标准 Base64 带 `=` 填充，32 字节→**44 个 ASCII 字符**）；BCrypt 的“口令字节”就是这 44 字节 ASCII（不含 NUL 终止符），从而定长且 ≤72 字节，彻底消除 BCrypt 72 字节截断；每个账号独立 16 字节随机盐（`SecureRandom`），BCrypt 标准盐编码 22 字符；cost=`security.hash.bcryptCost`（默认 12，范围 10–14）。存储串：`$unilogin$bcrypt-sha256$<cost>$<salt22><hash31>`，总长 80：`$unilogin$`(10)+`bcrypt-sha256`(13)+`$`(1)+`<cost>`(2)+`$`(1)+22+31。
- 验证必须**读取存储串自身 cost**（不依赖当前配置）；校验前缀/长度/字符集/`cost∈[10,14]`，异常按存储损坏 Fail-Closed 处理（不得当作普通密码错误静默放行）。验证成功后若 `security.hash.autoUpgrade=true` 且存储 cost < 当前配置 cost，则在同一成功事务内重算新哈希并更新 `password_hash`、`password_updated_at`；cost 降低不降级既有哈希。
- 未知算法前缀（未来版本/外来数据）→ 该账号视为不可验证：Fail-Closed（记 ERROR；不允许无密码放行；提示管理员重置）。`PREMIUM_VERIFIED` 且 hash NULL 的账号不参与密码验证（无密码）；`OFFLINE`/`UNKNOWN` hash NULL 属于违反 §1.3 的损坏 → Fail-Closed。
- **验证实现（跨库/跨 Java 一致）**：对合法存储串取 `<cost>` 与 53 字符 body，以 `$2a$<cost>$` + body 作为 BCrypt 串交给兼容 BCrypt 2a 的纯 Java 实现（例如 jBCrypt 0.4 或 at.favre bcrypt 0.10.x）校验；输入为 `prehash` 的 44 字节 ASCII。不得用 `$2b$`/`$2y$` 前缀去匹配已存串（存储串本身无 `$2a$` 前缀，由验证器构造；`$2a$` 与 `$2b$` 的 2a 兼容实现应交叉验证）。KAT（实测，见 `RUNTIME.md` §3.3）：password=`TestPass_123!@#` → prehash=`k9ELbt+gKAoi12aKP3q+xKB2EKStajFhkSepP29T1I4=`；salt16 raw hex=`556e694c6f67696e53616c7430313621` → bcrypt salt22=`TU3nRE7lYU3RWUvyKBC0GO`；cost=12；规范存储串（80 字符）=`$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.`。验证器必须能验证该串；用同一 prehash/salt/cost 重算的 31 字符 hash 必须逐字符一致。
- 明文密码与预哈希中间值只在认证任务栈上短暂存在；不得写日志/审计/异常消息/事件；`char[]/byte[]` 用后清零（`Arrays.fill`）。数据库 `password_hash` 永不进入 API/日志/聊天/客户端。

### 3.7 1.6.4 特殊规则

- 无 UUID：`uuid`/`offline_uuid` 恒 NULL；不存在正版 UUID 绑定、`UNKNOWN`、TrueUUID/SPI、`binduuid`/`migrate`、`PREMIUM_VERIFIED`；`premium.policy` 与 `trustNonOfflineUuidAsPremium` 在该分支无效果（不适用）。所有新账号 `OFFLINE`，按 `username_lower` 主身份；登录仅密码（+可选 IP 会话；IP 会话逻辑一致）。
- `pending_restore.player_key = username_lower`，`account_id` 照常关联。
- 管理员代注册 `register_ip="ADMIN"` 同样适用。

---

## 4. 各后端 DDL（Schema v1）

以下 DDL 使用默认前缀 `unilogin_`。更换表前缀时，将标识符中的 `unilogin_` 替换为 `{prefix}`（前缀须匹配 `^[a-z][a-z0-9_]{0,15}$`，写入前在应用层校验；不得由玩家输入决定）。`CREATE TABLE`/`CREATE INDEX` 语句按此处原样执行（可加 `IF NOT EXISTS`，已包含）。

### 4.1 SQLite

连接/数据库引导（写连接依次执行；读连接只设 `busy_timeout`、`query_only=ON`）：

```sql
PRAGMA busy_timeout = 5000;          -- 默认 storage.sqlite.busyTimeoutMs，连接级
PRAGMA foreign_keys = ON;            -- 无 FK，仅保持默认安全
PRAGMA journal_mode = WAL;           -- 持久化在库文件，写连接启动时执行并校验返回 "wal"
PRAGMA synchronous = NORMAL;         -- 每连接；pending_restore 关键写入临时切 FULL（§9.3）
PRAGMA wal_autocheckpoint = 1000;    -- 页数，约 4MiB（默认页大小）
```

```sql
CREATE TABLE IF NOT EXISTS unilogin_meta (
  meta_key    VARCHAR(64)  NOT NULL,
  meta_value  VARCHAR(255) NOT NULL,
  updated_at  BIGINT       NOT NULL,
  PRIMARY KEY (meta_key)
);

CREATE TABLE IF NOT EXISTS unilogin_accounts (
  id                   INTEGER PRIMARY KEY AUTOINCREMENT,
  username_lower       VARCHAR(32)  NOT NULL COLLATE BINARY,
  username_canonical   VARCHAR(32)  NOT NULL,
  uuid                 VARCHAR(36)  NULL COLLATE BINARY,
  offline_uuid         VARCHAR(36)  NULL COLLATE BINARY,
  auth_source          VARCHAR(16)  NOT NULL,
  password_hash        VARCHAR(100) NULL,
  register_ip          VARCHAR(45)  NOT NULL COLLATE BINARY,
  last_login_ip        VARCHAR(45)  NULL COLLATE BINARY,
  register_time        BIGINT       NOT NULL,
  last_login_time      BIGINT       NOT NULL DEFAULT 0,
  password_updated_at  BIGINT       NOT NULL DEFAULT 0,
  failed_attempts      INTEGER      NOT NULL DEFAULT 0,
  first_fail_time      BIGINT       NOT NULL DEFAULT 0,
  ban_until            BIGINT       NOT NULL DEFAULT 0,
  session_ip           VARCHAR(45)  NULL COLLATE BINARY,
  session_expire_time  BIGINT       NOT NULL DEFAULT 0,
  session_epoch        BIGINT       NOT NULL DEFAULT 0,
  updated_at           BIGINT       NOT NULL,
  CONSTRAINT ck_unilogin_accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')),
  CONSTRAINT ck_unilogin_accounts_source CHECK (
    (auth_source = 'OFFLINE'          AND uuid IS NULL     AND password_hash IS NOT NULL)
    OR (auth_source = 'UNKNOWN'       AND uuid IS NOT NULL AND password_hash IS NOT NULL)
    OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL)
  )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_username_lower ON unilogin_accounts (username_lower);
CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_uuid ON unilogin_accounts (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_offline_uuid ON unilogin_accounts (offline_uuid);
CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_register_ip ON unilogin_accounts (register_ip);
CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_ban_until ON unilogin_accounts (ban_until);

CREATE TABLE IF NOT EXISTS unilogin_ip_bans (
  ip_address      VARCHAR(45) NOT NULL COLLATE BINARY,
  failed_attempts INTEGER     NOT NULL DEFAULT 0,
  first_fail_time BIGINT      NOT NULL DEFAULT 0,
  ban_until       BIGINT      NOT NULL DEFAULT 0,
  updated_at      BIGINT      NOT NULL,
  PRIMARY KEY (ip_address)
);
CREATE INDEX IF NOT EXISTS idx_unilogin_ip_bans_ban_until ON unilogin_ip_bans (ban_until);

CREATE TABLE IF NOT EXISTS unilogin_pending_restore (
  player_key       VARCHAR(64)  NOT NULL COLLATE BINARY,
  account_id       BIGINT       NULL,
  dimension        VARCHAR(128) NOT NULL,
  pos_x            DOUBLE       NOT NULL,
  pos_y            DOUBLE       NOT NULL,
  pos_z            DOUBLE       NOT NULL,
  yaw              REAL         NOT NULL,
  pitch            REAL         NOT NULL,
  inventory_backup BLOB         NULL,
  backup_format    VARCHAR(32)  NULL,
  backup_sha256    VARCHAR(64)  NULL COLLATE BINARY,
  created_at       BIGINT       NOT NULL,
  updated_at       BIGINT       NOT NULL,
  PRIMARY KEY (player_key),
  CONSTRAINT ck_unilogin_pending_restore_backup CHECK (
    (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL)
    OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL)
  )
);
CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_account ON unilogin_pending_restore (account_id);
CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at ON unilogin_pending_restore (updated_at);
```

SQLite 说明：`AUTOINCREMENT` 会使用内部 `sqlite_sequence`（非业务表）；UNIQUE 索引对多个 NULL 视为互异（多 NULL 允许）；`CHECK` 自 SQLite 3.3 起支持。`COLLATE BINARY` 显式声明。`DOUBLE`/`REAL` 为 SQLite 类型亲和（REAL 存 8 字节浮点），读取 `yaw`/`pitch` 用 `getFloat`。SQLite 仅支持**单服务器进程**直接访问本地文件；不得放到 NFS/SMB 等网络盘；多服共享必须用 MySQL/MariaDB/PostgreSQL。H2 仅嵌入式单进程（`config/unilogin/unilogin-h2.mv.db` 等），不承诺多 JVM 共享。

### 4.2 MySQL 8.0.16+ / MariaDB 10.6+

```sql
CREATE TABLE IF NOT EXISTS `unilogin_meta` (
  `meta_key`   VARCHAR(64)  NOT NULL,
  `meta_value` VARCHAR(255) NOT NULL,
  `updated_at` BIGINT       NOT NULL,
  PRIMARY KEY (`meta_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS `unilogin_accounts` (
  `id`                  BIGINT       NOT NULL AUTO_INCREMENT,
  `username_lower`      VARCHAR(32)  NOT NULL,
  `username_canonical`  VARCHAR(32)  NOT NULL,
  `uuid`                VARCHAR(36)  NULL,
  `offline_uuid`        VARCHAR(36)  NULL,
  `auth_source`         VARCHAR(16)  NOT NULL,
  `password_hash`       VARCHAR(100) NULL,
  `register_ip`         VARCHAR(45)  NOT NULL,
  `last_login_ip`       VARCHAR(45)  NULL,
  `register_time`       BIGINT       NOT NULL,
  `last_login_time`     BIGINT       NOT NULL DEFAULT 0,
  `password_updated_at` BIGINT       NOT NULL DEFAULT 0,
  `failed_attempts`     INT          NOT NULL DEFAULT 0,
  `first_fail_time`     BIGINT       NOT NULL DEFAULT 0,
  `ban_until`           BIGINT       NOT NULL DEFAULT 0,
  `session_ip`          VARCHAR(45)  NULL,
  `session_expire_time` BIGINT       NOT NULL DEFAULT 0,
  `session_epoch`       BIGINT       NOT NULL DEFAULT 0,
  `updated_at`          BIGINT       NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_unilogin_accounts_username_lower` (`username_lower`),
  UNIQUE KEY `uq_unilogin_accounts_uuid` (`uuid`),
  UNIQUE KEY `uq_unilogin_accounts_offline_uuid` (`offline_uuid`),
  KEY `idx_unilogin_accounts_register_ip` (`register_ip`),
  KEY `idx_unilogin_accounts_ban_until` (`ban_until`),
  CONSTRAINT `ck_unilogin_accounts_auth_source` CHECK (`auth_source` IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')),
  CONSTRAINT `ck_unilogin_accounts_source` CHECK (
    (`auth_source` = 'OFFLINE'          AND `uuid` IS NULL     AND `password_hash` IS NOT NULL)
    OR (`auth_source` = 'UNKNOWN'       AND `uuid` IS NOT NULL AND `password_hash` IS NOT NULL)
    OR (`auth_source` = 'PREMIUM_VERIFIED' AND `uuid` IS NOT NULL)
  )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS `unilogin_ip_bans` (
  `ip_address`      VARCHAR(45) NOT NULL,
  `failed_attempts` INT         NOT NULL DEFAULT 0,
  `first_fail_time` BIGINT      NOT NULL DEFAULT 0,
  `ban_until`       BIGINT      NOT NULL DEFAULT 0,
  `updated_at`      BIGINT      NOT NULL,
  PRIMARY KEY (`ip_address`),
  KEY `idx_unilogin_ip_bans_ban_until` (`ban_until`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS `unilogin_pending_restore` (
  `player_key`       VARCHAR(64)  NOT NULL,
  `account_id`       BIGINT       NULL,
  `dimension`        VARCHAR(128) NOT NULL,
  `pos_x`            DOUBLE       NOT NULL,
  `pos_y`            DOUBLE       NOT NULL,
  `pos_z`            DOUBLE       NOT NULL,
  `yaw`              FLOAT        NOT NULL,
  `pitch`            FLOAT        NOT NULL,
  `inventory_backup` MEDIUMBLOB   NULL,
  `backup_format`    VARCHAR(32)  NULL,
  `backup_sha256`    VARCHAR(64)  NULL,
  `created_at`       BIGINT       NOT NULL,
  `updated_at`       BIGINT       NOT NULL,
  PRIMARY KEY (`player_key`),
  KEY `idx_unilogin_pending_restore_account` (`account_id`),
  KEY `idx_unilogin_pending_restore_updated_at` (`updated_at`),
  CONSTRAINT `ck_unilogin_pending_restore_backup` CHECK (
    (`inventory_backup` IS NULL AND `backup_format` IS NULL AND `backup_sha256` IS NULL)
    OR (`inventory_backup` IS NOT NULL AND `backup_format` IS NOT NULL AND `backup_sha256` IS NOT NULL)
  )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
```

MySQL/MariaDB 说明：`VARCHAR(32)` 在 `utf8mb4_bin` 下按字节/码点精确比较（大小写敏感、不忽略重音）；`uid` 等唯一索引允许多个 NULL。MariaDB 10.6+ 语法相同（`CHECK` 自 10.2 起强制；`utf8mb4_bin` 存在）；`MEDIUMBLOB` 最大 16MiB，足够玩家背包 NBT。MySQL 8.0.16 起才强制 `CHECK`；低于该版本或 5.7 不在支持范围。连接 URL 建议：`jdbc:mysql://host:3306/unilogin?useSSL=true&requireSSL=false&serverTimezone=UTC&characterEncoding=utf8&useUnicode=true`（MariaDB 可 `jdbc:mariadb://…`，驱动类 `org.mariadb.jdbc.Driver`；若用 MySQL Connector/J 连 MariaDB 也可，由实现选择；后端类型只影响驱动/URL 校验）。字符集必须为 `utf8mb4`，库/表/连接三处一致；创建库时 `DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin`。

### 4.3 PostgreSQL 12+

```sql
CREATE TABLE IF NOT EXISTS unilogin_meta (
  meta_key    VARCHAR(64)  PRIMARY KEY,
  meta_value  VARCHAR(255) NOT NULL,
  updated_at  BIGINT       NOT NULL
);

CREATE TABLE IF NOT EXISTS unilogin_accounts (
  id                   BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  username_lower       VARCHAR(32)  COLLATE "C" NOT NULL,
  username_canonical   VARCHAR(32)  NOT NULL,
  uuid                 VARCHAR(36)  COLLATE "C" NULL,
  offline_uuid         VARCHAR(36)  COLLATE "C" NULL,
  auth_source          VARCHAR(16)  NOT NULL,
  password_hash        VARCHAR(100) NULL,
  register_ip          VARCHAR(45)  COLLATE "C" NOT NULL,
  last_login_ip        VARCHAR(45)  COLLATE "C" NULL,
  register_time        BIGINT       NOT NULL,
  last_login_time      BIGINT       NOT NULL DEFAULT 0,
  password_updated_at  BIGINT       NOT NULL DEFAULT 0,
  failed_attempts      INTEGER      NOT NULL DEFAULT 0,
  first_fail_time      BIGINT       NOT NULL DEFAULT 0,
  ban_until            BIGINT       NOT NULL DEFAULT 0,
  session_ip           VARCHAR(45)  COLLATE "C" NULL,
  session_expire_time  BIGINT       NOT NULL DEFAULT 0,
  session_epoch        BIGINT       NOT NULL DEFAULT 0,
  updated_at           BIGINT       NOT NULL,
  CONSTRAINT ck_unilogin_accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')),
  CONSTRAINT ck_unilogin_accounts_source CHECK (
    (auth_source = 'OFFLINE'          AND uuid IS NULL     AND password_hash IS NOT NULL)
    OR (auth_source = 'UNKNOWN'       AND uuid IS NOT NULL AND password_hash IS NOT NULL)
    OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL)
  )
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_username_lower ON unilogin_accounts (username_lower);
CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_uuid ON unilogin_accounts (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_offline_uuid ON unilogin_accounts (offline_uuid);
CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_register_ip ON unilogin_accounts (register_ip);
CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_ban_until ON unilogin_accounts (ban_until);

CREATE TABLE IF NOT EXISTS unilogin_ip_bans (
  ip_address      VARCHAR(45) COLLATE "C" NOT NULL PRIMARY KEY,
  failed_attempts INTEGER     NOT NULL DEFAULT 0,
  first_fail_time BIGINT      NOT NULL DEFAULT 0,
  ban_until       BIGINT      NOT NULL DEFAULT 0,
  updated_at      BIGINT      NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_unilogin_ip_bans_ban_until ON unilogin_ip_bans (ban_until);

CREATE TABLE IF NOT EXISTS unilogin_pending_restore (
  player_key       VARCHAR(64)  COLLATE "C" NOT NULL PRIMARY KEY,
  account_id       BIGINT       NULL,
  dimension        VARCHAR(128) NOT NULL,
  pos_x            DOUBLE PRECISION NOT NULL,
  pos_y            DOUBLE PRECISION NOT NULL,
  pos_z            DOUBLE PRECISION NOT NULL,
  yaw              REAL         NOT NULL,
  pitch            REAL         NOT NULL,
  inventory_backup BYTEA        NULL,
  backup_format    VARCHAR(32)  NULL,
  backup_sha256    VARCHAR(64)  COLLATE "C" NULL,
  created_at       BIGINT       NOT NULL,
  updated_at       BIGINT       NOT NULL,
  CONSTRAINT ck_unilogin_pending_restore_backup CHECK (
    (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL)
    OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL)
  )
);
CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_account ON unilogin_pending_restore (account_id);
CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at ON unilogin_pending_restore (updated_at);
```

PostgreSQL 说明：身份/地址列显式 `COLLATE "C"`，避免 database 默认 locale 的排序/等值语义影响唯一性；`GENERATED BY DEFAULT AS IDENTITY` 允许显式写入 id（不需要）。URL 建议：`jdbc:postgresql://host:5432/unilogin?sslmode=prefer&ApplicationName=UniLogin`，驱动 `org.postgresql.Driver`。`synchronous_commit` 需为 `on`（或 `local` 且写入者同库）；`on` 时 pending_restore 提交才具崩服/断电持久性（§9.3 预检）。

### 4.4 H2 2.1.214（锁定；全部首批分支，含 Java 8 的 1.7.10-Forge）（嵌入式文件）

```sql
CREATE TABLE IF NOT EXISTS unilogin_meta (
  meta_key    VARCHAR(64)  NOT NULL PRIMARY KEY,
  meta_value  VARCHAR(255) NOT NULL,
  updated_at  BIGINT       NOT NULL
);

CREATE TABLE IF NOT EXISTS unilogin_accounts (
  id                   BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  username_lower       VARCHAR(32)  NOT NULL,
  username_canonical   VARCHAR(32)  NOT NULL,
  uuid                 VARCHAR(36)  NULL,
  offline_uuid         VARCHAR(36)  NULL,
  auth_source          VARCHAR(16)  NOT NULL,
  password_hash        VARCHAR(100) NULL,
  register_ip          VARCHAR(45)  NOT NULL,
  last_login_ip        VARCHAR(45)  NULL,
  register_time        BIGINT       NOT NULL,
  last_login_time      BIGINT       NOT NULL DEFAULT 0,
  password_updated_at  BIGINT       NOT NULL DEFAULT 0,
  failed_attempts      INTEGER      NOT NULL DEFAULT 0,
  first_fail_time      BIGINT       NOT NULL DEFAULT 0,
  ban_until            BIGINT       NOT NULL DEFAULT 0,
  session_ip           VARCHAR(45)  NULL,
  session_expire_time  BIGINT       NOT NULL DEFAULT 0,
  session_epoch        BIGINT       NOT NULL DEFAULT 0,
  updated_at           BIGINT       NOT NULL,
  CONSTRAINT ck_unilogin_accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')),
  CONSTRAINT ck_unilogin_accounts_source CHECK (
    (auth_source = 'OFFLINE'          AND uuid IS NULL     AND password_hash IS NOT NULL)
    OR (auth_source = 'UNKNOWN'       AND uuid IS NOT NULL AND password_hash IS NOT NULL)
    OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL)
  )
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_username_lower ON unilogin_accounts (username_lower);
CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_uuid ON unilogin_accounts (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_offline_uuid ON unilogin_accounts (offline_uuid);
CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_register_ip ON unilogin_accounts (register_ip);
CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_ban_until ON unilogin_accounts (ban_until);

CREATE TABLE IF NOT EXISTS unilogin_ip_bans (
  ip_address      VARCHAR(45) NOT NULL PRIMARY KEY,
  failed_attempts INTEGER     NOT NULL DEFAULT 0,
  first_fail_time BIGINT      NOT NULL DEFAULT 0,
  ban_until       BIGINT      NOT NULL DEFAULT 0,
  updated_at      BIGINT      NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_unilogin_ip_bans_ban_until ON unilogin_ip_bans (ban_until);

CREATE TABLE IF NOT EXISTS unilogin_pending_restore (
  player_key       VARCHAR(64)  NOT NULL PRIMARY KEY,
  account_id       BIGINT       NULL,
  dimension        VARCHAR(128) NOT NULL,
  pos_x            DOUBLE       NOT NULL,
  pos_y            DOUBLE       NOT NULL,
  pos_z            DOUBLE       NOT NULL,
  yaw              REAL         NOT NULL,
  pitch            REAL         NOT NULL,
  inventory_backup BLOB         NULL,
  backup_format    VARCHAR(32)  NULL,
  backup_sha256    VARCHAR(64)  NULL,
  created_at       BIGINT       NOT NULL,
  updated_at       BIGINT       NOT NULL,
  CONSTRAINT ck_unilogin_pending_restore_backup CHECK (
    (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL)
    OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL)
  )
);
CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_account ON unilogin_pending_restore (account_id);
CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at ON unilogin_pending_restore (updated_at);
```

H2 说明：H2 版本**统一锁定 `com.h2database:h2:2.1.214`**（全部首批分支，含 Java 8 的 1.7.10-Forge；其 `org/h2/Driver.class` major 52、Manifest `Build-Jdk: 1.8`；已在 Oracle JDK 8u503 实测本 §4.4 完整 DDL + 约束/多 NULL 测试 PASS）。2.2.x 在早期实测中也可在 Java 8 运行，但**不作为基线**；现代分支如需升级必须记录版本并重跑 DDL/Java 8 分支不受影响。H2 默认 `VARCHAR` 大小写敏感、尾随空格在唯一索引中视为不同（实测 2.1.214：重复 `username_lower`/`uuid` 报 SQLSTATE 23505，CHECK 违反报 23513）；因此**应用层必须拒绝带首尾空白的用户名/不得 trim 后写入**（与 §1.2 一致）；`BLOB` 最大约 2GiB（实际受 `MAX_LENGTH_INPLACE_LOB` 等影响，背包快照远小于）；驱动 `org.h2.Driver`。H2 嵌入文件只支持单 JVM 独占；若配置 `AUTO_SERVER=TRUE` 等共享模式，项目不保证事务/锁语义，不属支持范围。**H2 默认 `WRITE_DELAY` 非零时提交不立即落盘**：运行时在打开连接后执行 `SET WRITE_DELAY 0`（或等效 URL 参数），否则 pending_restore 不满足崩服恢复；预检失败按 §9.3 处理。

### 4.5 跨后端类型映射速查

| 逻辑类型 | SQLite | MySQL/MariaDB | PostgreSQL | H2 |
| :--- | :--- | :--- | :--- | :--- |
| 自增 bigint 主键 | `INTEGER PRIMARY KEY AUTOINCREMENT` | `BIGINT NOT NULL AUTO_INCREMENT` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` |
| 字符串（有界） | `VARCHAR(n)` | `VARCHAR(n)` `utf8mb4_bin` | `VARCHAR(n) [COLLATE "C"]` | `VARCHAR(n)` |
| 64 位毫秒/计数 | `BIGINT` | `BIGINT` | `BIGINT` | `BIGINT` |
| 32 位计数 | `INTEGER` | `INT` | `INTEGER` | `INTEGER` |
| 双精度坐标 | `DOUBLE` | `DOUBLE` | `DOUBLE PRECISION` | `DOUBLE` |
| 单精度朝向 | `REAL` | `FLOAT` | `REAL` | `REAL` |
| 二进制快照 | `BLOB` | `MEDIUMBLOB` | `BYTEA` | `BLOB` |

### 4.6 初始化与迁移（`schema_version`）

**原则：只向前迁移；不自动降级；无法判定即 Fail-Closed（不修改数据库）。**

1. 连接成功并设置会话参数后，执行 `CREATE TABLE IF NOT EXISTS {p}meta (...)`（仅 meta 表）。
2. 读取 `SELECT meta_value FROM {p}meta WHERE meta_key='schema_version'`。
3. **无该行**：
   - 若 `{p}accounts` / `{p}ip_bans` / `{p}pending_restore` 任一已存在 → 视为“未纳管/损坏库”，**Fail-Closed**：日志 ERROR `schema: unmanaged tables without schema_version`，不建表、不写入、拒绝所有认证（§10），退出初始化；需管理员人工确认（备份后清理或手工标记）；绝不自动接管未知结构。
   - 否则为全新库：按 §4.1–4.4 对应当前分支 DDL 创建其余表与索引（幂等 `IF NOT EXISTS`）；随后在一个事务中（SQLite：`BEGIN IMMEDIATE`；其他后端：事务）插入 `schema_version='1'`、`schema_updated_at=now`、`registration_gate='0'`，写入 `updated_at=now`；提交。并发启动时另一实例可能已插入：唯一键冲突则回滚本事务并重新读取，若读到 `1` 则继续，否则按冲突处理 Fail-Closed。
4. **读到值**：
   - 非十进制整数（允许前导/尾随空白，解析成 `long`，范围 1..2147483647）或 <1 或 >当前构建支持的 `schemaVersion`（1）→ **Fail-Closed**（`schema_version` 非法/过新），不执行任何 DDL/迁移，拒绝认证；日志 ERROR 明确说明 `db schema X > supported 1`。**不得**降级/删列/覆盖。
   - == 1：校验四张表均存在（按当前前缀查询元数据；SQLite `sqlite_master`，MySQL `information_schema.tables`，PG `to_regclass`/`information_schema`，H2 `information_schema.tables`）；缺任一 → Fail-Closed（损坏），不自动补建。确保 `registration_gate` 行存在（缺失则幂等插入）。
   - < 1：自 `current+1` 起依次执行已登记的迁移步骤至 1（v1 无历史版本；此分支只在实现预留的迁移表为空时不应到达；若到达则执行 V1 幂等建表并更新 meta）。每步必须幂等；SQLite 整步放事务（含 meta 更新）；MySQL/MariaDB 的 DDL 会隐式提交，所以每步采用 `IF NOT EXISTS` 幂等 DDL，并在该步成功后单独更新 `schema_version`（中途崩溃可重跑）；任一步失败 → 停止并 Fail-Closed，不继续提升版本。
   - 版本更新语句：`UPDATE {p}meta SET meta_value=?, updated_at=? WHERE meta_key='schema_version'`（值必须已成功提交后写；MySQL 下若 DDL 隐式提交后 meta 更新失败，重跑时幂等 DDL 成功再写）。
5. **迁移锁**：仅当存在 ≥2 个待执行版本时：SQLite 用 `BEGIN IMMEDIATE`；MySQL/MariaDB/PostgreSQL/H2 用事务内 `SELECT meta_value FROM {p}meta WHERE meta_key='registration_gate' FOR UPDATE` 取行锁（无该行先插入），随后**重新读取** `schema_version`，若已被其他实例迁移到最新则直接提交结束；执行迁移；提交。v1 建库无需该锁（`IF NOT EXISTS` + 唯一键重试即可）。
6. **未来版本规则**（供后续分支遵守，v1 不实现）：每次 schema 变更递增 `schemaVersion` 并在本文档追加 DDL 迁移章节；迁移必须保留所有旧数据；旧分支遇到新版本库 Fail-Closed 并在日志提示升级；禁止静默删列。跨 MC 版本共享库仅承诺同一 `schemaVersion` 下可读；`pending_restore.backup_format` 不认识时该玩家按 §9.4 Fail-Closed，不影响其他玩家。
7. 迁移/初始化在**服务端启动阶段**同步执行（在事件循环开始接受连接前完成）；失败则服务保持运行但进入存储 Fail-Closed 状态（§10），后台重连后重试初始化（若只是连接失败）；若为“schema 过新/未纳管/损坏”类确定性错误，则重连不会改变结果，保持拒绝并周期性 ERROR 提示（退避）。`storage.*` 变更需重启（`RUNTIME.md` §3.12）。

---

## 5. 典型查询与写入语义

所有 SQL 均以默认前缀书写；`{p}` 为配置前缀。所有时间/参数以 `?` 绑定。

### 5.1 账号读取

```sql
-- 按用户名（所有版本；管理员命令目标解析）
SELECT * FROM unilogin_accounts WHERE username_lower = ?;
-- 按绑定正版 UUID（1.7.10+）
SELECT * FROM unilogin_accounts WHERE uuid = ?;
-- 按离线派生 UUID（辅助；1.7.10+）
SELECT * FROM unilogin_accounts WHERE offline_uuid = ?;
```

认证流程读取账号后必须在内存中取得不可变快照；**不得长期缓存 `password_hash`**（无跨请求哈希缓存；读到的哈希只用于本次验证）。多服共享远程库时每次验证都回库读取最新哈希（`RUNTIME.md` §3.12 无长期缓存）。数据库异常 → 抛给上层 Fail-Closed（§10）。

### 5.2 注册（新账号）

单写事务（SQLite 经写队列串行；MySQL/MariaDB/PG/H2 用 `SELECT … FOR UPDATE` 锁 gate 行）：

```sql
-- 1) 远程库先锁注册门闩（SQLite 不需要）：SELECT meta_value FROM unilogin_meta WHERE meta_key='registration_gate' FOR UPDATE;
-- 2) 用户名唯一预检（唯一索引为最终裁决）
SELECT id FROM unilogin_accounts WHERE username_lower = ?;
-- 3) 单 IP 注册上限（仅当启用限制、生效 IP 可确认且不在 ipWhitelist）：统计密码注册账号
SELECT COUNT(*) FROM unilogin_accounts WHERE register_ip = ? AND auth_source IN ('OFFLINE','UNKNOWN');
-- 4) 插入
INSERT INTO unilogin_accounts
 (username_lower, username_canonical, uuid, offline_uuid, auth_source, password_hash,
  register_ip, last_login_ip, register_time, last_login_time, password_updated_at,
  failed_attempts, first_fail_time, ban_until,
  session_ip, session_expire_time, session_epoch, updated_at)
VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, 0, ?, ?, ?, ?);
-- 5) 若该玩家已有 pending_restore 行（player_key 匹配）回填 account_id：
UPDATE unilogin_pending_restore SET account_id = ?, updated_at = ? WHERE player_key = ?;
```

- `autoLoginOnRegister=true` 时，同一事务内按“注册即成功”写入 `last_login_time=now`、`last_login_ip=生效 IP`、`session_epoch=1`、若 `session.ipSession.enabled=true` 则 `session_ip=生效 IP`、`session_expire_time=now+ttlMs`；否则 `last_login_time=0`、`last_login_ip=NULL`、`session_*` 空。注册成功事件在所有事务提交后、主线程派发。
- 并发：唯一索引冲突（SQLSTATE 23505 / MySQL 1062 / SQLite constraint）→ 映射为 `ERR_ALREADY_REGISTERED`（新账号已存在）；不得覆盖原账号。`maxAccountsPerIp` 的严格性：SQLite 单写队列 + 事务内重数；远程库用 gate 行锁串行化所有注册事务（跨 JVM 安全）；若 `registration_gate` 行锁不可用（实现未支持）→ 该分支不得宣称多 JVM 严格限额，但单 JVM 内仍必须串行（本地锁）；本契约要求按 gate 行锁实现。
- 管理员 `/unilogin register`：同一事务，`register_ip='ADMIN'`，无视单 IP 限额与白名单；`autoLoginOnRegister` 不适用（不在线或在线未认证目标？若目标在线且未认证：创建账号后不自动登录，仍由玩家 `/login`；也可由管理员再 `forcelogin`。事件 `UniLoginRegisterEvent(trigger=ADMIN_REGISTER)`）。
- 正版自动建号（§3.3.2）同样单事务插入：`auth_source='PREMIUM_VERIFIED'`、`uuid`、`offline_uuid`、`password_hash=NULL`、`password_updated_at=0`；`register_ip=生效 IP`；`last_login_time`/session 按是否立即放行处理；不受单 IP 注册限额约束。
- `UNKNOWN` 自注册：插入 `auth_source='UNKNOWN'`、`uuid=非离线入站 UUID`、`password_hash` 非空；受单 IP 限额约束。

### 5.3 登录成功（密码 / 迁移 / 升级 / 改密自动迁移）

先做异步 BCrypt 验证（不持事务/不持行锁）。验证通过后进入写事务：

1. 远程库：`SELECT * FROM unilogin_accounts WHERE id = ? FOR UPDATE`（SQLite 由串行写队列保证，无 `FOR UPDATE`）；若行已不存在/`password_hash` 与已验证值不一致/`auth_source` 不再允许该路径 → 中止并返回“凭据已变更”类错误（实现映射为 `ERR_INVALID_PASSWORD` 或 `ERR_IDENTITY_CONFLICT`；推荐 `ERR_INVALID_PASSWORD`，不计失败；协议无专用码）；不得使用过期验证结果放行。
2. 重新校验 `ban_until`（`> now` → 返回 23/24，不更新成功字段）、账号状态与冲突策略（尤其迁移绑定条件）。
3. 更新：

```sql
UPDATE unilogin_accounts
   SET last_login_time = ?, last_login_ip = ?,
       failed_attempts = 0, first_fail_time = 0, ban_until = 0,
       session_ip = ?, session_expire_time = ?, session_epoch = session_epoch + 1,
       password_hash = CASE WHEN ? THEN ? ELSE password_hash END,  -- 自动升级时
       password_updated_at = CASE WHEN ? THEN ? ELSE password_updated_at END,
       updated_at = ?
 WHERE id = ?;
```

   - `session_ip`/`session_expire_time`：**仅当** `session.ipSession.enabled=true` **且** 该账号 `auth_source='OFFLINE'` **且** 本次成功方式为 `PASSWORD`（含自注册自动登录、`REQUIRE_MIGRATION` 经旧密码迁移成功）**且** 生效 IP 为可确认真实 IP（非回环/未确认代理，按 `RUNTIME.md` §3.7）→ 置 `(生效 IP, now + ttlMs)`；其余全部情形（`PREMIUM_AUTO`、`IP_SESSION`、`FORCE_LOGIN`、`UNKNOWN` 账号、`PREMIUM_VERIFIED` 账号的一切成功方式、不可确认真实 IP）→ 置 `(NULL, 0)`。`session_epoch` 无论何种方式总是 +1（新会话代际）。
   - 迁移绑定（§3.4 `REQUIRE_MIGRATION`）与来源升级（`UNKNOWN`→`PREMIUM_VERIFIED`）与改名（§3.3.1）须与上述 UPDATE 同事务一并写入。
   - 密码自动升级（cost 提升）：同事务写入新 `password_hash`、`password_updated_at=now`。
4. 提交成功后才可把内存状态置 `AUTHENTICATED` 并派发事件（主线程）。提交失败 → Fail-Closed，踢出/返回 `ERR_STORAGE_UNAVAILABLE`，不得放行。

### 5.4 IP 失败/封禁计数事务

密码校验失败后（或未知用户名 `NOT_REGISTERED` 且 IP 维度启用），进入单写事务：

```sql
-- 账号维度（仅当账号存在且为 ERR_INVALID_PASSWORD）：
SELECT id, failed_attempts, first_fail_time, ban_until, auth_source FROM unilogin_accounts WHERE id = ? FOR UPDATE; -- SQLite 无 FOR UPDATE
UPDATE unilogin_accounts
   SET failed_attempts = ?, first_fail_time = ?, ban_until = ?, updated_at = ?
 WHERE id = ?;
-- IP 维度（仅当 bans.ip.enabled 且生效 IP 可确认真实，且错误为 INVALID_PASSWORD 或 NOT_REGISTERED）：
-- 先 SELECT ... FOR UPDATE（或 SQLite 串行）读取或插入 ip_bans 行；
INSERT INTO unilogin_ip_bans (ip_address, failed_attempts, first_fail_time, ban_until, updated_at)
VALUES (?, ?, ?, ?, ?);           -- 首次
UPDATE unilogin_ip_bans SET failed_attempts=?, first_fail_time=?, ban_until=?, updated_at=? WHERE ip_address=?; -- 已有
```

窗口算法 `nextFailure(failed, firstFail, banUntil, now, windowMs, threshold, banMs)`（账号、IP 共用；**纯函数、输入输出同构**）：

```text
if (banUntil > now) { return unchanged; }                          // 已在封禁期；调用方应先拒绝，不应走到这里
if (banUntil > 0 && banUntil <= now) { failed = 0; firstFail = 0; banUntil = 0; } // 过期，惰性清零
if (failed == 0 || firstFail == 0 || now - firstFail > windowMs) {
    failed = 1; firstFail = now;
} else {
    failed = failed + 1;
}
if (failed >= threshold) { banUntil = now + banMs; }               // 触发/续期：以本次失败时刻 + banMs
return {failed, firstFail, banUntil};
```

- 封禁触发当次：账号维度与 IP 维度各自独立计算；若任一触发（或已在前一步判定在封禁期），响应优先级：账号封禁（23, `banRemainingMs=ban_until-now`）> IP 封禁（24, `banRemainingMs`）> `ERR_INVALID_PASSWORD`（1）或 `ERR_NOT_REGISTERED`（2）；随后连接被踢出（`banRemainingMs` 由协议字段携带）。单连接失败次数达 `auth.maxFailuresPerConnection`（默认 3）时，若未触发封禁则返回/踢出 `ERR_TOO_MANY_ATTEMPTS`（25）；若同时触发封禁，按封禁码优先。同连接失败计数在内存中，新连接重置；账号/IP 累计计数在库中。
- 账号与 IP 两次 UPDATE 必须在**同一事务**；任一步失败 → 整体回滚并 Fail-Closed：不得返回普通“密码错误”，应以 `ERR_STORAGE_UNAVAILABLE`（28）踢出并记 ERROR（避免攻击者在计数写失败时无限尝试）。
- 成功登录不更新 `ip_bans`（只清账号计数）。`ban_until` 到期后不主动写库清零；连接时若 `ban_until <= now` 按未封禁处理；下一次失败按上面函数重置窗口。
- 计数输入与错误码的精确对应（与 `PROTOCOL.md` ResultCode 对齐）：`ERR_INVALID_PASSWORD`(1) → 账号 +1（若存在）且 IP +1（若启用）；`ERR_NOT_REGISTERED`(2)（`/login` 用户名不存在）→ 仅 IP +1（若启用）；`ERR_PASSWORD_TOO_SHORT`(4)/`LONG`(5)/`CHARSET`(6)/`EQUALS_USERNAME`(7)/`WEAK`(8)、`ERR_CONFIRM_MISMATCH`(9，仅客户端本地)、`ERR_USERNAME_MISMATCH`(10)、`ERR_RATE_LIMITED`(11)、`ERR_REQUEST_IN_FLIGHT`(12)、`ERR_SERVER_BUSY`(13)、`ERR_NONCE_*`(14–16)、`ERR_DECRYPT_FAILED`(17)、`ERR_BAD_REQUEST`(18)、`ERR_UNSUPPORTED_ACTION`(19)、`ERR_ALREADY_AUTHENTICATED`(20)、`ERR_REGISTER_DISABLED`(21)、`ERR_REGISTER_IP_LIMIT`(22)、`ERR_ACCOUNT_TEMP_BANNED`(23)、`ERR_IP_TEMP_BANNED`(24)、`ERR_TOO_MANY_ATTEMPTS`(25)、`ERR_IDLE_TIMEOUT`(26)、`ERR_IDENTITY_CONFLICT`(27)、`ERR_STORAGE_UNAVAILABLE`(28)、`ERR_SHUTTING_DOWN`(29)、`ERR_PROTOCOL_VERSION`(30)、`ERR_PROTOCOL_VIOLATION`(31)、`ERR_ADMIN_DISCONNECT`(32)、`ERR_INTERNAL`(33)、`ERR_UNSUPPORTED_MESSAGE`(34)、`ERR_INVALID_STATE`(35)、`ERR_PREAUTH_DENIED`(36)、`ERR_RESTORE_FAILED`(37) → **均不计入失败次数**。`ERR_ACCOUNT_TEMP_BANNED`/`ERR_IP_TEMP_BANNED` 带剩余毫秒。
- `auth_source='PREMIUM_VERIFIED'` 且 `password_hash IS NULL` 时不存在密码校验失败路径；若因策略/状态失败不计数（如无密码却要求密码→`ERR_IDENTITY_CONFLICT`/设密流程）。

### 5.5 改密 / 注销 / 封禁 / 解封

| 操作 | 事务内写 | 之后（主线程/事件） |
| :--- | :--- | :--- |
| `/changepassword <old> <new>`（玩家本人） | 异步验证旧哈希后事务：`SELECT … FOR UPDATE` 复核旧哈希未变；`UPDATE accounts SET password_hash=?, password_updated_at=?, session_ip=NULL, session_expire_time=0, session_epoch=session_epoch+1, updated_at=? WHERE id=?` | 本人保持 `AUTHENTICATED`（当前连接不踢）；旧 IP 会话立即失效（下次重连需密码）；审计 `PASSWORD_CHANGE`（actor=self）；不触发 Logout 事件（未登出） |
| `/unilogin changepassword <player> <new>`（管理员） | 同上（无需旧密码；新密码按同一策略校验）；目标在线且非本人 → 提交后踢出（`ERR_ADMIN_DISCONNECT` 32，本地化 `unilogin.kick.password_changed`）；若目标为本人 → 按自助处理（不踢） | 目标若原为 `AUTHENTICATED` 且被踢：触发 `UniLoginLogoutEvent(ADMIN_PASSWORD_CHANGE)`；审计 `PASSWORD_CHANGE_ADMIN`；IP 会话清空 |
| `/logout` | 事务：`UPDATE accounts SET session_ip=NULL, session_expire_time=0, session_epoch=session_epoch+1, updated_at=? WHERE id=?` | 在线玩家状态置 `UNAUTHENTICATED` 并重新锁定（不踢出）；移除认证相关内存；触发 `UniLoginLogoutEvent(COMMAND_LOGOUT)`；审计 `LOGOUT`（可选但推荐） |
| `/unilogin unban <player>` | 事务：`UPDATE accounts SET failed_attempts=0, first_fail_time=0, ban_until=0, updated_at=? WHERE id=?` | 审计 `UNBAN_ACCOUNT`；不踢出、不改变认证状态 |
| `/unilogin unban <ip>` | 事务：`DELETE FROM unilogin_ip_bans WHERE ip_address=?` | 审计 `UNBAN_IP`；IP 不在可确认真实来源时也允许删除（幂等成功，审计结果 `NOOP` 或 `SUCCESS`；推荐 `SUCCESS` with detail） |
| `/unilogin register <player> <pw>` | 同 §5.2 管理员注册；`register_ip='ADMIN'`；`auth_source='OFFLINE'`；`uuid=NULL`；`offline_uuid=派生`（1.7.10+）；若已存在 → `ERR_ALREADY_REGISTERED`/`ERR_USERNAME_TAKEN` 本地错误 | 审计 `ADMIN_REGISTER`；触发 `UniLoginRegisterEvent(ADMIN_REGISTER)`（不触发 AuthSuccess） |
| `/unilogin unregister <player>` | 事务：`DELETE FROM accounts WHERE id=?`；**不删 `pending_restore`**（保留玩家暂存物品/位置；`account_id` 悬空；该 `player_key` 下次注册时回填）；若在线且已认证 → 先踢出（32，`unilogin.kick.unregistered`）并置未认证；若在线未认证 → 保持锁定并提示重新注册/踢出（统一：**踢出**，原因 `unilogin.kick.unregistered`，附 `ERR_ADMIN_DISCONNECT`） | 审计 `ADMIN_UNREGISTER`（detail 含是否在线）；若目标此前 `AUTHENTICATED`，触发 `UniLoginLogoutEvent(ADMIN_RESET)` |
| `/unilogin forcelogin <player>` | 仅当目标在线且 `UNAUTHENTICATED`/`AUTHENTICATING` 且未被封禁；先做 PreAuth（可取消）；成功：按 §5.3 成功字段更新（`last_login_*`、清账号失败计数、session 规则、`session_epoch+1`），不修改密码/来源 | 主线程置 `AUTHENTICATED`，触发 `UniLoginAuthSuccessEvent(FORCE_LOGIN)`；审计 `FORCE_LOGIN`；失败（离线/已认证/封禁）→ 本地错误且审计 `DENIED` |
| `/unilogin binduuid` / `migrate` | 见 §3.5 | 审计 `BIND_UUID` / `MIGRATE`；若在线玩家处于 `AUTHENTICATED` 不重认证，仅会话吊销（下次重连生效） |
| `/unilogin purge <days> confirm` | 见 §8.8 批量事务 | 审计 `PURGE`；无 API 事件 |
| `/unilogin reload` | 无数据库写入 | 审计 `RELOAD`（结果/被忽略的重启项键名，不含值以免泄密：`storage.jdbc.password` 等永不入日志/审计） |

- 改密（自助或管理员）成功后，旧密码哈希立即被替换；任何持旧密码的在途验证在提交前的 `FOR UPDATE` 复核中失败，不得放行。
- 管理员改密若目标在线但未认证：不踢出，仅更新密码并吊销会话；下一次 `AuthSubmit` 必须使用新密码（旧密码失败计数照常）。
- 修改密码后 `failed_attempts/first_fail_time/ban_until` 是否清零？**管理员强制改密**清零账号失败计数与封禁（`failed_attempts=0, first_fail_time=0, ban_until=0`）；**玩家自助改密**只保留失败计数（不因改密绕过账号封禁；若当前已认证，ban 已过期或不存在），并清空 IP 会话与 epoch+1。此差异写入审计 detail。管理员改密不改变 `auth_source`/`uuid`。`/unilogin changepassword` 对处于临时封禁的账号允许（改密后清零封禁，即管理员强制解封）；审计记录。
- `/logout` 后若 `ipSession.enabled` 的会话仍存在？已被清空且 epoch+1；同一连接不能自动恢复，需重新 `/login`（或 gui）。若玩家未认证时 `/logout` → 命令不可用（不在白名单）。

### 5.6 读一致性

- IP 会话校验（连接/登录时）：以 `SELECT id, auth_source, uuid, session_ip, session_expire_time, session_epoch, ban_until, password_hash IS NOT NULL AS has_password … WHERE id=?` 读取并一次性判定；不存在跨请求内存缓存会话有效性（可缓存行但必须在每次使用时与库核对；推荐每次回库）。
- 失败计数/封禁/`ban_until`、密码哈希、`session_*` 的读取**不得**使用长期缓存；`auth_source` 可缓存于在线会话内存（用于 API `getAuthSource`），但认证决策必须使用库中最新值。
- 用户名大小写/规范名以库为准；`pending_restore` 行的 `player_key` 以玩家本次连接 UUID 为准（1.6.4 用户名小写）。

---

## 6. 索引与约束汇总

- **唯一**：`accounts.username_lower`；`accounts.uuid`（多 NULL 允许）；`accounts.offline_uuid`（多 NULL 允许）；`ip_bans.ip_address`；`pending_restore.player_key`；`meta.meta_key`。
- **CHECK**：`accounts.auth_source ∈ {OFFLINE, PREMIUM_VERIFIED, UNKNOWN}`；`accounts` 的来源-空值三元组（§1.3）；`pending_restore` 的三列同 NULL 性（§2.4）。
- **非唯一索引**：`accounts.register_ip`、`accounts.ban_until`、`ip_bans.ban_until`、`pending_restore.account_id`、`pending_restore.updated_at`。
- **应用层不变量**（无 DB CHECK，作为实现测试项）：时间戳/计数非负；`updated_at` 刷新；`session_*` 一致性；`username_lower` 的 `Locale.ROOT` 规范化；UUID/IP 规范串；`offline_uuid` 派生关系；`auth_source` 转换规则；`pending_restore` 位置保存与恢复状态机；`password_hash` 80 字符格式。
- 应用层捕获唯一约束冲突并按操作映射：注册 → `ERR_ALREADY_REGISTERED`；名字占用/改名冲突 → `ERR_IDENTITY_CONFLICT`/`ERR_USERNAME_TAKEN`；UUID 冲突（并发 `binduuid`/自动建号）→ `ERR_UUID_IN_USE`/`ERR_IDENTITY_CONFLICT`；不得把唯一冲突当成成功重试覆盖。
- 跨 JVM 写冲突：所有“读-改-写”计数/会话/密码事务必须使用行锁（`SELECT … FOR UPDATE`，SQLite 由单写队列串行）+ 复核（密码哈希/cost 变更后旧验证失效）。隔离级别要求：READ COMMITTED 及以上；MySQL 默认 REPEATABLE READ 可用（`FOR UPDATE` 当前读）；不得使用 READ UNCOMMITTED。

---

## 7. 事务边界、写串行与并发

### 7.1 写串行化模型

- 进程内所有**写**操作（INSERT/UPDATE/DELETE、schema 迁移、pending_restore 写入、停服 checkpoint）经同一个**有界写队列 + 单写执行器**串行提交：默认队列容量 `storage.writeQueue.capacity=1024`、入队等待上限 `storage.writeQueue.offerTimeoutMs=2000`、单任务执行超时由 JDBC 超时控制。队列满/等待超时：认证类写 → 拒绝并返回/踢出 `ERR_STORAGE_UNAVAILABLE`(28)（Fail-Closed），不得阻塞主线程；管理员命令写 → 本地错误反馈；后台维护任务可跳过本轮。
- SQLite：**单写连接**（仅写执行器线程使用）+ 只读连接池（`query_only=ON`，建议 1–4 个）；`busy_timeout=5000ms`；启动强制 `journal_mode=WAL` 并校验实际返回值等于 `wal`，不成功则 Fail-Closed（日志 ERROR；SQLite 写锁问题不可静默退化到 DELETE 模式）。读事务使用自动提交短查询；写事务 `BEGIN IMMEDIATE`（避免升级锁死锁）。
- 远程数据库：连接池（`storage.pool.*`；HikariCP 语义）；写仍经单写队列串行（避免长事务/锁竞争；跨 JVM 由行锁保证）；读走池。事务超时由 JDBC 查询超时/连接池 `connectionTimeoutMs` 控制；禁止在事务内做 BCrypt/网络/等待主线程。
- 慢哈希与加解密**永不**在写执行器/主线程执行：由认证工作线程池完成；写队列只做短事务。写队列容量与认证线程池容量独立（`RUNTIME.md` §3.3/§3.12）。
- “注册门闩”：跨 JVM 的单 IP 注册限额通过注册事务内 `SELECT … FROM meta WHERE meta_key='registration_gate' FOR UPDATE`（SQLite 由写队列）串行化；单次注册事务很短。若 gate 行缺失 → 启动时补齐；无法补齐 → Fail-Closed。
- 失败计数事务（账号 + IP）同样经写队列串行，保证同一 SQLite 文件无并发写；远程库以 `FOR UPDATE` 串行。

### 7.2 事务边界清单

| 操作 | 单事务内包含 | 事务外（禁止持有事务/行锁） | 失败语义 |
| :--- | :--- | :--- | :--- |
| 注册（自注册/UNKNOWN/正版自动建号/管理员） | gate 锁（远程）、唯一预检、IP 计数、`INSERT accounts`、`pending_restore.account_id` 回填、（可选）会话/成功字段 | 密码策略/BCrypt 预哈希、事件派发、挑战交互 | 回滚；唯一冲突→已注册/冲突码；其他→`ERR_STORAGE_UNAVAILABLE`/`ERR_INTERNAL`；不建半成品账号 |
| 登录成功/自动放行/forcelogin | `FOR UPDATE` 复核、来源升级/改名/迁移绑定、`UPDATE` 成功字段、会话、密码自动升级 | BCrypt、加解密、PreAuth 事件（主线程）、事件派发 | 回滚 → 不放行；`ERR_STORAGE_UNAVAILABLE`/`ERR_INTERNAL` |
| 密码失败计数/封禁 | 账号计数 +（启用时）IP 计数 +（可能）`ban_until` 更新 | 无 | 回滚 → 以 `ERR_STORAGE_UNAVAILABLE` 踢出；不得返回普通失败 |
| 改密（自助/管理员） | 旧哈希复核（自助）、`UPDATE password_hash/password_updated_at/会话吊销/epoch`、（管理员）清零失败计数与封禁 | BCrypt、踢出/事件派发 | 回滚 → 不改变密码；本地/线缆错误；不自称成功 |
| `/logout` | 会话字段清空、epoch+1 | 内存状态重置、事件 | 数据库失败：仍立即在内存切回未登录并尝试踢出/告警；不得保持已认证；审计记录失败 |
| unban | 账号重置 / IP 删除 | 事件/审计 | 回滚 → 命令失败（admin 可重试） |
| binduuid / migrate | 校验 + `UPDATE` 绑定/来源/会话吊销 | 审计、pending 表更新 | 唯一冲突→`ERR_UUID_IN_USE`；回滚不变更 |
| unregister | `DELETE accounts`（不删 pending_restore） | 踢出、事件、审计 | 回滚 → 命令失败；若踢出已发生，需重试命令 |
| purge | 每批 500 个账号 + 对应 `pending_restore`（`account_id IN`）；单批事务 | 批间让出 | 某批失败：已提交批次生效，返回部分结果并 ERROR/审计；可重试（幂等） |
| pending_restore upsert | 单独 FULL 持久化事务（§9.3/§9.4）；含 `account_id` 回填可选 | 背包序列化（在事务前完成，内存） | 失败→不得清空在线背包；沿用内存锁定并告警；不写 half-row（三列同 NULL 性 CHECK） |
| pending_restore 恢复提交 | 强制保存玩家数据成功后 `DELETE` 行（可单语句自动提交）；或对位置-only 同事务 | 物品/坐标应用在主线程 | 失败→保留行、kick、`ERR_RESTORE_FAILED`；下次重试 |
| schema 迁移 | 见 §4.6 | 连接/探测 | Fail-Closed，不继续启动认证 |

**事件派发/网络回包永远在事务提交之后**；不允许监听器在事务内被调用。

---

## 8. SQLite 运行参数、停服排空与持久性边界

### 8.1 强制 PRAGMA（SQLite 分支）

| PRAGMA | 值 | 说明 |
| :--- | :--- | :--- |
| `journal_mode` | `WAL`（持久化） | 启动校验返回 `wal`；不允许 `DELETE`/`TRUNCATE`/`MEMORY` |
| `synchronous` | `NORMAL`（默认，写连接） | 普通业务写；关键 pending_restore 写入临时 `FULL`（§9.3） |
| `busy_timeout` | `5000` ms（`storage.sqlite.busyTimeoutMs`） | 每连接设置；SQLITE_BUSY 仍发生时按写队列重试上限/报错，不静默丢失写 |
| `foreign_keys` | `ON` | 无 FK，仅防御性 |
| `wal_autocheckpoint` | `1000` 页 | 与 SQLite 默认一致；显式化避免依赖版本默认 |
| 读连接 | `PRAGMA query_only = ON`；`busy_timeout` | 只读池；不执行写/checkpoint |

- `busy_timeout` 生效范围：写队列串行后理论上无写-写竞争；WAL 下读不阻塞写；若仍出现 `SQLITE_BUSY`（例如外部进程），写任务在 `busy_timeout` 内重试；超过则按操作失败/Fail-Closed 处理并 ERROR（不得丢弃任务后仍报告成功）。
- 不允许将 SQLite 文件置于网络文件系统；单服务器进程假设写入契约；多进程共享 SQLite 不受支持（用远程库）。

### 8.2 停服优雅排空（`ServerStopping` / `FMLServerStoppingEvent` / Fabric `SERVER_STOPPING`）

触发时机：服务端开始停止、玩家将被断开前（`ServerStopping` 阶段）。

1. 置 `acceptingWrites=false`：新认证提交/注册/命令写一律拒绝（`ERR_SHUTTING_DOWN` 29；若连接即将断开则可直接断开），不再接受新写任务。
2. **排空**：等待写队列中已接受任务全部完成；等待认证线程池中已进入提交阶段的任务完成（其写任务入队）；等待时限 `storage.shutdownDrainTimeoutMs`（默认 10000ms，范围 1000–60000）。不得无限等待主线程；超时 → ERROR 记录未完成数量，继续下一步（已提交 WAL 仍一致；未提交事务回滚）。
3. 关闭审计日志（flush + close）与语言/资源；关闭只读连接池（确保没有读连接占用 WAL 快照）。
4. 在写连接上执行 `PRAGMA wal_checkpoint(TRUNCATE);` 并记录返回的 `(busy, log, checkpointed)`：期望 `busy=0` 且 `log==checkpointed`；若 `busy!=0`（仍有外部读/锁）→ WARN/ERROR，不删除 `-wal`/`-shm`（SQLite 会在下次打开时恢复/继续）；不要用文件删除方式“清理”。
5. 关闭写连接；关闭连接池/驱动。整个过程不抛异常到服务端主线程（捕获并记录）。
6. 再次启动：SQLite 自动恢复 WAL；若上次未完成 checkpoint，`-wal` 会在首次连接重放，随后可再次 checkpoint。不得手工删除 `unilogin.db-wal`/`-shm`。

**持久性边界（必须写入运维文档与审计说明）**：

- `synchronous=NORMAL` + WAL：**正常停服排空并 checkpoint、以及 JVM 进程崩溃（kill -9 / OOM / 崩溃）** 时，已提交事务不会丢失（数据已写入 OS 页缓存中的 WAL，进程崩溃后重开可恢复）；数据库保持一致性。
- **操作系统崩溃/断电** 时，NORMAL 可能丢失最近若干已提交事务（WAL 尾部未 fsync），数据库仍一致但最近注册/改密/计数等可能回滚。
- `pending_restore` 等**关键写入**使用**单独 `synchronous=FULL` 持久化事务**（见 §9.3）：WAL 提交时强制 fsync，能承受断电而不丢失该快照（前提是底层存储/文件系统保证 fsync 语义与磁盘写缓存正确）。这是任务书“关键 pending_restore 写入可用 FULL/额外同步”的落实。
- `FULL` 的代价仅作用于 pending_restore 写入（每个未认证玩家进服/恢复状态变化一次，量小），不允许把全局 `synchronous` 改为 `FULL`（默认仍 NORMAL；配置若允许 `storage.sqlite.synchronous=FULL` 则为可选更保守，需重启，默认 NORMAL）。

### 8.3 后台维护

- 启动完成（schema 校验通过）后异步执行一次：清理过期 `ip_bans`（§2.3）；（可选）对 `pending_restore` 不做基于时间的自动删除（避免丢物品；仅 purge 清理）。
- 每 24h（或 `storage.maintenanceIntervalHours` 默认 24，若实现提供；固定值 24 亦可）重复；维护任务走写队列，不阻塞主线程。
- 数据库重连：连接失败/断连时进入 Fail-Closed，按 `storage.reconnect.initialDelayMs=1000`、`maxDelayMs=60000` 指数退避（×2，±20% 抖动可选）后台重试；重连成功后若尚未完成初始化/迁移则重试；成功即恢复服务（新连接重新走正常解析；已在线已认证玩家不因短暂断连被踢，除非其后续操作需要持久化失败）。重连/恢复事件写 INFO；不因重连而绕过认证。

---

## 9. 崩溃安全恢复（`pending_restore`）与关键写入

### 9.1 触发条件

- 仅当 `protection.inventoryBackup.enabled=true` 或 `protection.safeSpawn.enabled=true` 时，玩家进入 `UNAUTHENTICATED` 锁定**之前**建立/复用恢复行。
- `pending_restore` 写入必须发生在：清空在线背包（若 `inventoryBackup.enabled`）或传送到安全出生点（若 `safeSpawn.enabled`）**之前**，且必须确认持久化成功；写入失败 → 不得清空背包/不得传送（保持原位并继续常规锁定），记录 ERROR，按 Fail-Closed 拒绝对该玩家的本次认证（可让其重连/管理员处理）。
- 若两开关均 false：本表不写（表仍存在）；锚点/位置恢复仅在内存中（不跨崩溃；不影响物品）。

### 9.2 字段填充

- `player_key`：§1.2。`account_id`：若账号已存在取其 `id`；未注册为 NULL（注册/自动建号事务回填）。
- `dimension/pos_x/pos_y/pos_z/yaw/pitch`：取进入锁定前的玩家原始位置；跨维度传送前的位置。
- `inventory_backup`：`inventoryBackup.enabled=true` 时，对玩家主背包（含盔甲/副手/末影箱？**仅玩家背包与装备**；不包含末影箱（末影箱本就不需暂存且由服务端持久化）；具体槽位集合由各分支按原版玩家背包完整 NBT 序列化，建议保存完整玩家 inventory NBT，避免模组扩展槽丢失；1.7.10 GTNH 的扩展容器默认不触碰、不暂存（`inventoryBackup.enabled` 默认 false）；若实现无法无损序列化某模组扩展槽，必须保持 `inventoryBackup.enabled=false` 或仅原版槽并文档告警）进行平台 NBT 序列化 + gzip；`backup_format='unilogin:nbt-gzip-v1'`；`backup_sha256` 为原始字节 SHA-256。序列化/压缩失败 → 放弃清空并告警（§9.1）。
- 仅在 `safeSpawn.enabled=true && inventoryBackup.enabled=false` 时允许三列 NULL（仅位置）。

### 9.3 写入同步策略（跨后端）

- **SQLite**：`pending_restore` 的写入（INSERT/UPSERT/回填 `account_id` 可普通）必须走写队列中的**独立 FULL 事务**：在写连接上先 `PRAGMA synchronous=FULL;`（事务外、仅写线程；此时无其他写），`BEGIN IMMEDIATE` → upsert → `COMMIT` → 恢复 `PRAGMA synchronous=NORMAL;`。若 `COMMIT` 抛错或无法确认成功 → 不得清空背包；重试一次仍失败则保持锁定、ERROR、`ERR_STORAGE_UNAVAILABLE`/`ERR_RESTORE_FAILED`（Fail-Closed）。PRAGMA 切换必须与其它写严格串行（单写线程保证），异常时也要恢复 NORMAL（finally）。
- **H2**：连接打开时执行 `SET WRITE_DELAY 0`（整个库持久化策略）→ 所有提交同步落盘；预检执行并确认（查询 `INFORMATION_SCHEMA.SETTINGS` 或重新设值后校验）；不支持/失败 → 记录 ERROR，并将 `inventoryBackup.enabled`/`safeSpawn.enabled` 的恢复行写入视为**不可持久**：不执行清空背包（运行时禁用该能力）；不得静默降级。
- **MySQL/MariaDB**：要求引擎 InnoDB 且 `innodb_flush_log_at_trx_commit=1`（服务器默认）；启动预检 `SELECT @@innodb_flush_log_at_trx_commit`（或等价）不等于 1 → 记录 WARN/ERROR，并禁用 `inventoryBackup`/`safeSpawn` 的破坏性步骤（不清空背包/不传送），直到管理员修正并重启；不允许在非 1 下宣称崩服安全。
- **PostgreSQL**：要求 `synchronous_commit` 为 `on`（或 `local` 且持久化写入落在同库；最简单要求 `on`）；预检 `SHOW synchronous_commit`；不满足 → 同上禁用破坏性步骤；`fsync` 服务器设置须为 `on`（预检可 `SHOW fsync`；若不满足记录 ERROR 并禁用）。
- 位置-only 行（三列 NULL）同样使用上述 FULL 持久化路径（因为它也承载原始位置恢复）。
- Upsert 语义：同一 `player_key` 已存在行时，**不得覆盖**已有 `inventory_backup`/位置为当前（可能已被清空/移到安全点）的状态；应沿用原行（见 §9.4）。`account_id` 可在原行上回填/刷新。`updated_at` 每次写入刷新。
- 行写入与背包清空/传送必须先后有序：**先持久化成功，后清空/传送**；若进程在二者之间崩溃：未清空/未传送（行存在、玩家原位），下次进服仍按 §9.4 将行视为权威并在认证后恢复（幂等替换，不会重复物品）。

### 9.4 恢复状态机（权威语义）

将表行视为“原始位置与（可选）背包的保管凭证”。`player_key` 一行存在 → 该玩家的原始状态由本表持有，内存/磁盘里的当前背包**不是**权威（可能已被清空）。

**进入未认证（AfterPlayJoin / 解析账号后）：**

1. 若 `inventoryBackup.enabled` 或 `safeSpawn.enabled`：读取 `SELECT * FROM pending_restore WHERE player_key=?`。
   - **无行**：在主线程读取原始位置/朝向/维度、序列化背包（若启用；失败→不启用该玩家的清空，ERROR/WARN）、计算 SHA-256；**先**经 §9.3 强制持久化写入行（`account_id`、`created_at=now`、`updated_at=now`）成功；**再**（仅 `inventoryBackup.enabled`）清空在线背包（保留原版/模组槽位的完整快照；注意不要触发掉落/保存物品）；**再**（仅 `safeSpawn.enabled`）传送到安全出生点（同维度安全点或主世界出生点；具体点由分支定义，必须安全可站立）；置内存锚点。
   - **已有行**：以行内位置/背包为权威（不覆盖、不重新序列化）；若 `inventoryBackup.enabled` 且行含背包 → 清空在线背包（若当前在线背包非空，丢弃的是可能非权威的副本；以行内快照为准）；若 `safeSpawn.enabled` → 传送到安全出生点（使用行内原始位置作为恢复点）；若行 `backup_format` 不认识或 `backup_sha256` 校验失败 → 不得清空/覆盖/删除；保持原位并 Fail-Closed（kick `ERR_RESTORE_FAILED`(37)，ERROR 告警；管理员介入）；不可用新状态覆盖损坏行。
   - 若行存在但 `account_id` 为 NULL 且玩家本次仍未注册：保留行；注册/自动建号事务回填；未注册玩家断线不删行。
2. 记录内存锚点（1.6.4 用 `username_lower`；其余用 UUID），**不得持有 `EntityPlayer` 引用**（仅存坐标/维度/朝向/必要原始能力快照）。

**认证成功（在即将把状态置为 `AUTHENTICATED` 之前，主线程/受控流程）：**

1. 若存在 `pending_restore` 行（无论 `inventoryBackup`/`safeSpawn` 当前配置是否仍启用——配置热重载关闭后，旧行仍须恢复）：校验 `backup_sha256`（若含背包）与 `backup_format`；失败 → 不应用、不删除、Fail-Closed：踢出 `ERR_RESTORE_FAILED`(37)，ERROR/审计 `RESTORE_CORRUPTED`；玩家保持未认证；管理员介入（不得先放行再恢复）。
2. 应用恢复（主线程，逐项校验成功，任何一步失败即中止并保持锁定）：
   - 若含背包：用行内反序列化结果**替换**（不是叠加）玩家背包/装备；若反序列化失败 → 同上 Fail-Closed；不再执行后续步骤。
   - 传送到行内 `dimension/pos_x,pos_y,pos_z,yaw,pitch`（跨维度用平台安全方式；传送失败/目标维度不可用 → Fail-Closed `ERR_RESTORE_FAILED`，不删除行）。
   - 位置-only 行：仅传送回原位置/朝向。
3. **强制保存玩家数据**（平台 `savePlayerData`/等效同步保存，确认成功）——使磁盘上的玩家 NBT 包含已恢复的背包与位置；保存失败 → 不删除行、Fail-Closed 踢出 `ERR_RESTORE_FAILED`。
4. 保存成功后，在一个短事务（或单语句）中 `DELETE FROM pending_restore WHERE player_key=?`（可带 `AND updated_at=?` 乐观校验；0 行影响也视为已删/幂等；若发现行已被更新/不同 → 重新评估，不得静默放行）。删除失败 → Fail-Closed：保持未认证（不进入 `AUTHENTICATED`）、踢出 `ERR_RESTORE_FAILED`；保留行（下次按已有行流程重来；即使本次已保存磁盘，替换语义不会叠加物品）。
5. 全部成功后：清内存锚点、恢复原始飞行/能力快照、解除锁定，置 `AUTHENTICATED`，派发事件。**至此**才发送成功结果/允许操作。

**普通断线/Kick（未认证）：** 不删行（行保留，下次进服沿用）。已认证后若行已删则无残留。若在“已恢复保存、尚未 DELETE”之间崩溃：行仍在，下次进服按“已有行”沿用；即使磁盘已含恢复后的背包，流程只会再次替换为同一份快照并保存、删除——不叠加；仅“保存后到删除前”窗口内玩家新获得的物品会在崩溃时丢失（极小窗口；通过紧凑顺序最小化；若平台允许，可在删除后立刻触发一次保存以进一步缩小影响）。**绝不出现物品复制**：恢复始终是替换语义且行只由成功恢复路径/ purge 删除。

**Purge 与行：** `/unilogin purge <days> confirm` 把 `pending_restore` 中 `account_id IN (被删账号 id)` 的行，以及 `updated_at < cutoff` 的行，与账号批次**同事务**删除（这些快照属于被判定不活跃/被清理的数据；执行前二次确认提示会说明会同时移除暂存恢复快照）。`/unilogin unregister` 不删 `pending_restore`。

**恢复失败（`ERR_RESTORE_FAILED` 37）**：所有失败分支统一：不进入 `AUTHENTICATED`，不发送成功，不删除行、不覆盖损坏数据；踢出并在本地化踢出文案说明联系管理员；ERROR 日志（无敏感数据）；审计 `RESTORE_FAILED`（player_key、原因类别）。管理员处理方式：修复/回滚行或跨分支处理；不在 v1 提供自动跳过。

---

## 10. Fail-Closed 与降级行为

| 情形 | 行为 |
| :--- | :--- |
| 数据库连接失败/断连/查询异常/超时/连接池耗尽 | 新连接：直接拒绝/踢出（`ERR_STORAGE_UNAVAILABLE` 28，本地化原因）；已在未认证锁定中的玩家：保持锁定、拒绝其认证提交（28）、绝不置 `AUTHENTICATED`；已认证玩家不因瞬时断连被批量踢出，但其需持久化的操作（改密/注销/管理员命令）失败并如实报错；后台按 §8.3 重连。每次错误记 ERROR（含可安全记录的驱动错误摘要，绝不带密码/哈希/连接串密码）。 |
| schema 版本过新/非法、未纳管表、表缺失、CHECK/格式损坏、`password_hash` 非法 | 启动/初始化 Fail-Closed：服务继续运行但拒绝所有认证（28 或 33；推荐 28 + 日志说明），不执行任何写入/迁移/降级；周期 ERROR 提示管理员。 |
| SQLite WAL 启用失败 | 同上 Fail-Closed（不降级到非 WAL 运行）。 |
| 写队列满/入队超时/写任务失败 | 对应认证写失败 → 28 并踢出/拒绝；不得绕过持久化放行；记 ERROR。 |
| `pending_restore` 持久化/恢复失败 | 见 §9；该玩家 Fail-Closed（37 或 28），不影响其他玩家；不得清空背包后再失败。 |
| IP 会话校验异常 | 视为无效（回退密码认证），不因会话异常免密。 |
| 用户名/身份解析异常、缺失 GameProfile | 拒绝连接（`ERR_INTERNAL`/`ERR_IDENTITY_CONFLICT`，按协议；Fail-Closed）。 |
| TrueUUID 反射/SPI 异常 | 视为无强可信证据（不得因此放行；按非离线/离线到达的默认规则要求密码）；记 WARN/DEBUG。 |
| 配置非法 | 按 `RUNTIME.md` §2：使用安全内置默认（认证始终开启），不因配置错误关闭保护；启动/重载记 ERROR/WARN。 |
| `unknown` 非离线 UUID 半可信 | 永不自动放行；必须密码（或强可信验证/管理员绑定）。 |

Fail-Closed 的“放行”红线：任何存储/解析/决策异常都不得使玩家从 `UNAUTHENTICATED` 变为 `AUTHENTICATED`；不得在未确认成功提交前发送成功结果。

---

## 11. purge / 保留策略

- `/unilogin purge <days> confirm`：
  - `days` 整数 `1..36500`（默认命令最小 1；`0` 无效 → 本地错误）；需在 `commands.confirmTimeoutSeconds`（60s）内由同一执行者再次发送 `/unilogin purge <days> confirm`；期间账号条件会随执行时重新计算。
  - 截止：`cutoff = now - days*86_400_000L`；不活跃基准 = `COALESCE(NULLIF(last_login_time,0), register_time)`；排除当前在线账号；排除 `ban_until > now` 的账号（保留生效封禁；封禁过期后可被后续 purge）。
  - 分批：每批 ≤500 个账号；单批事务内：按 `account_id IN (批)` 删 `pending_restore`，同时删 `updated_at < cutoff` 的 `pending_restore`；删除 `accounts`；提交；批间休眠/让出（可用调度延迟，不在主线程 sleep）。重复直至无匹配；若中途失败返回已删计数与错误（可重试）。
  - 审计 `PURGE`：`days`、`cutoff`、删除账号数、删除恢复行数、结果；不进 API 事件。管理员需二次确认；非管理员/控制台外命令源拒绝。
  - 不删除 `meta`、不删除 `ip_bans`（由自身过期清理）、不删除审计文件。
- 保留：账号默认无限期保留（除非 purge/unregister）；`ip_bans` 过期行惰性清理（§2.3）；`pending_restore` 只随恢复成功或 purge 删除；审计文件按 `audit.*` 轮转/保留（`RUNTIME.md` §8）。
- 测试数据/本地数据库不得入库（`.gitignore` 已排除 `*.db`、`config/unilogin/`、`logs/` 等）。

---

## 12. 安全与权限（数据库层）

- 连接凭据只来自服务端配置 `config/unilogin/config.json`（`storage.jdbc.password`）；不进日志/审计/聊天/异常消息/命令输出；配置文本不得入库。日志/审计对连接串做脱敏（去除 `password=` 等）。
- 数据库账号最小权限：运行账号需对四表 `SELECT/INSERT/UPDATE/DELETE`（迁移需 `CREATE/INDEX/ALTER` 时由管理员在首次启动使用有 DDL 权限的账号，或预先执行 DDL）；生产建议 DDL 完成后收回 DDL 权限。应用不执行 `DROP TABLE`、不读写其他库表（除元数据探测）。
- 所有 SQL 参数化；表前缀白名单校验后拼接；不把用户名/密码/内容拼进 SQL；不把数据库错误原文回显给玩家/客户端（回显本地化通用错误；详细仅服务端 ERROR 日志，且确认不含敏感数据）。
- 账号行完整（含哈希）只存在于 `AccountRecord`（内部类），不实现 `toString()` 输出哈希；不把行对象交给 API/事件/日志。
- 备份建议：SQLite 在线备份用 `VACUUM INTO`/文件级快照需停服或 WAL 安全方式；`pending_restore` 含玩家 NBT 属于敏感数据，按玩家数据同等级保护，不导出到日志/审计。
- 并发防护：所有读-改-写使用事务 + 行锁/写队列 + 提交前复核（§5.3）；唯一约束作为最终防线；不依赖“先 SELECT 再 INSERT”的竞态窗口。

---

## 13. 验收最小测试矩阵（数据层）

实现子代理必须至少提供自动化测试覆盖（同版本三加载器各自运行；SQLite 必测，其余后端有真实服务时测，否则记录未验证）。**契约编写期实测基线**：SQLite DDL 已在 SQLite 3.53.4 通过（多 NULL 允许；重复 `username_lower`/`uuid` 被拒；OFFLINE+uuid、UNKNOWN+NULL hash、pending_restore 三列不一致被 CHECK 拒；PREMIUM_VERIFIED+NULL hash 可插入）；H2 2.1.214 在 Oracle JDK 8u503 通过完整 DDL 与上述约束/多 NULL 测试——这些仅作契约可行性证据，各分支仍须自行运行并留证。

1. 五后端 DDL 在各自支持版本执行成功；四表、唯一索引、CHECK 存在；重复执行幂等；新库初始化写入 `schema_version=1`；旧/未知/过新版本 Fail-Closed 且不修改库。
2. `username_lower` 唯一（含大小写变体/并发注册）、`uuid` 唯一（多 NULL 允许）、`offline_uuid` 派生与唯一；`OFFLINE` 账号 `uuid=NULL`；1.6.4 两 UUID 列恒 NULL。
3. CHECK 拒绝非法 `auth_source` 组合；应用层拒绝非法 `password_hash`；`PREMIUM_VERIFIED` + NULL hash 可存；`OFFLINE`/`UNKNOWN` + NULL hash 被拒。
4. 解析/冲突矩阵：离线先注册 + `DENY_CONFLICT` 拒绝并记审计（不计数）；`REQUIRE_MIGRATION` 旧密码成功绑定并保留密码、错误密码计数；正版已绑定 + 离线同名（含大小写）直接拒绝；正版改名成功/新名占用拒绝；管理员 `binduuid`/`migrate` 各错误分支；1.6.4 禁用。
5. IP 会话：成功登录签发（启用时）；同 IP 重连免密；不同 IP/过期/`/logout`/改密后失效；`UNKNOWN` 不适用；回环/未确认代理不启用且告警；成功登录不清 IP 计数。
6. 失败计数：账号窗口/阈值/封禁/到期/成功清零；IP 维度关闭不写表；启用后阈值/成功不清零/`unban ip` 删除；`INVALID_PASSWORD` 与 `NOT_REGISTERED` 的计数差异；单连接 3 次踢出（25）；封禁码 23/24 与剩余毫秒；事务回滚 Fail-Closed。
7. 并发：N 线程同时注册同一用户名只有一个成功；N 线程失败计数不丢更新（最终值=成功次数）；注册限额在并发下不超限；`FOR UPDATE`/写队列行为。
8. `pending_restore`：启用时先写库后清包；仅位置行；已有行不覆盖；恢复成功=替换+保存+删除；`backup_sha256` 篡改→Fail-Closed 不删；SQLite 写入后 `-wal` 存在/FULL 语义（可验证 PRAGMA 切换与 `PRAGMA wal_checkpoint` 时机）；模拟崩溃点（写入后/恢复后）重开验证不丢不复制（SQLite 可 kill 子进程/重开库；构造状态验证）；purge 清理关联行；`unregister` 保留行。
9. 停服：排空进行中写入、超时行为、`wal_checkpoint(TRUNCATE)` 返回 `busy=0`、WAL 文件清空/截断、重开数据完整；kill -9 后重开数据完整（NORMAL 持久性）。
10. purge：二次确认、days 边界、不活跃基准（last_login vs register）、排除在线/生效封禁、分页/可重试、审计不含敏感信息、与 `pending_restore` 同事务。
11. 1.6.4：`player_key=username_lower`、无 UUID 列写入、无 binduuid/migrate；账号逻辑全部通过 `username_lower`。
12. Fail-Closed：数据库关闭/只读/表缺失/哈希损坏时，未认证玩家绝不放行；返回 28/37/33；错误日志可见且无密码/哈希/盐/连接密码。

---

## 14. 参考与取舍（数据层）

- **AuthMeReloaded**：借鉴“账号失败计数滑动窗口 + 临时封禁 + 成功清零 + 解封命令”、`/logout` 会话吊销语义、IP 维度与账号维度分离的成熟做法；**未采用**其“成功登录后清 IP 失败计数”一类宽松策略（任务书明确成功只清账号计数），也未复制其 SQL schema/代码（上游许可证以仓库为准，本项目独立实现）。
- **nLogin / LibreLogin / LoginSecurity**：参考其多后端（SQLite/MySQL/PostgreSQL 等）抽象、表前缀与连接配置、`pending` 迁移思想、代理真实 IP 与共享库场景；**取舍**：不引入其插件/代理架构或会话 token 表；IP 会话按任务书收拢为 `accounts` 内三列（单服务器本地状态 + 可选远程共享语义），不保存客户端令牌；多 JVM 共享远程库通过行锁 + gate 保证注册限额与计数一致。
- **ForgeAuth（1.7.10 等）**：仅参考“双端 GUI/命令双模”的行为，不涉及其数据层。
- **TrueUUID**：尊重其最终 `GameProfile` 与皮肤属性，不覆盖 UUID、不重建 properties；数据层用 `uuid`（绑定正版）与 `offline_uuid`（派生）分离两套身份，源状态三值显式区分强可信与未验证；`UNKNOWN` 永不自动免密。
- **本项目自有决策**：以“账号行是身份与封禁的唯一真相源、pending_restore 是未认证期物品/位置的唯一权威、写入串行 + 关键写入 FULL”为原则；取消软删除与独立会话表，换取更少的迁移面与更清晰的恢复状态机。所有上游仅借鉴公开行为与架构，不复用受版权保护的源码、SQL、文案或资源。
