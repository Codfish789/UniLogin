# UniLogin 公共 API 契约（API.md）

| 项 | 值 |
| :--- | :--- |
| API Version | **1.0.0**（SemVer；本文件定义 1.x 稳定面） |
| Spec / Protocol / Schema / Mod | 1.0 / 1 / 1 / 1.0.0 |
| 根包 | `io.github.codfish789.unilogin.api` |
| 事件包 | `io.github.codfish789.unilogin.api.event` |
| SPI 包 | `io.github.codfish789.unilogin.api.spi` |
| 兼容范围 | 全部 `<游戏版本>-<加载器>` 分支；公共签名**不含任何** Minecraft/Forge/NeoForge/Fabric 类型，三加载器 1.20.1 与 1.7.10/1.6.4 同一 API 语义 |
| 状态 | 冻结 |

本文件是公共 Java API 的唯一规范。内部包（`io.github.codfish789.unilogin.*` 下除 `api` 外的任意包）**不是**公共 API，可随分支自由重构。API 不提供写操作/认证提交入口：第三方集成只能只读查询、监听事件、通过 PreAuth 取消、通过 SPI 提供正版验证信号；任何认证决策仍由服务端 UniLogin 核心完成。参考行为来源与许可证见 `RUNTIME.md` §13（仅借鉴行为，不复制代码）。

---

## 1. 包与类型总览

```text
io.github.codfish789.unilogin.api
├── UniLoginAPI                 (final class; 全部静态方法)
├── UniLoginApiException        (unchecked RuntimeException)
├── AuthSource                  (enum: OFFLINE, PREMIUM_VERIFIED, UNKNOWN)
├── AuthState                   (enum: UNAUTHENTICATED, AUTHENTICATING, AUTHENTICATED, EXEMPT)
├── AuthMethod                  (enum: PASSWORD, PREMIUM_AUTO, IP_SESSION, FORCE_LOGIN)
├── AuthFailureReason           (enum; §3.4)
├── LogoutReason                (enum; §3.5)
├── RegistrationTrigger         (enum: SELF_REGISTER, ADMIN_REGISTER, PREMIUM_AUTO_PROVISION)
├── event
│   ├── UniLoginEvent           (abstract; getTimestamp())
│   ├── UniLoginPreAuthEvent    (可取消)
│   ├── UniLoginAuthSuccessEvent
│   ├── UniLoginAuthFailureEvent
│   ├── UniLoginRegisterEvent
│   ├── UniLoginLogoutEvent
│   └── UniLoginEventListener   (单方法接口)
└── spi
    ├── PremiumStatus           (enum: PREMIUM_VERIFIED, ONLINE_MODE, OFFLINE_FALLBACK, UNKNOWN; isPremium()/isOffline())
    └── PremiumVerifier         (接口; id()/getStatus(UUID, String))
```

- 所有公共类型为 `public`；事件、枚举、`UniLoginAPI`、`UniLoginApiException` 为 `final`（枚举天然 final）。第三方**不得**继承/实例化事件对象；事件对象的构造器是实现细节，不属稳定 API。
- API 类必须能在专用服务端（零客户端类加载）与客户端加载；不得在公共签名中出现客户端/平台类，不得初始化客户端类。

---

## 2. 枚举（精确语义）

### 2.1 `AuthSource`

| 常量 | 语义 | 存储 `auth_source` | 可否免密 |
| :--- | :--- | :--- | :--- |
| `OFFLINE` | 密码建立的离线身份（离线到达注册/登录；1.6.4 全部账号） | `OFFLINE` | 否（仅可选 IP 会话，且仅 OFFLINE+PASSWORD 签发） |
| `PREMIUM_VERIFIED` | 强可信正版（TrueUUID 强信号 / online-mode 会话 / SPI / 管理员绑定） | `PREMIUM_VERIFIED` | 按 `premium.policy`（`PREMIUM_AUTO` / 密码） |
| `UNKNOWN` | 非离线 UUID 到达但无强可信证据，或仅旧密码迁移绑定；始终需密码 | `UNKNOWN` | **永不**（无密码不签发、不自动放行、不适用 IP 会话） |

- `UNKNOWN` 也是 `getAuthSource(UUID)` 对“无账号/未在线/不可解析”的返回值（见 §4.4）；调用方需结合 `isRegistered`/`getAuthState` 区分。

### 2.2 `AuthState`

| 常量 | 语义 |
| :--- | :--- |
| `UNAUTHENTICATED` | 在线但尚未认证：包括等待 Challenge/ClientHello、未提交、失败后重试、等待注册/首次设密、恢复未完成。玩家仍处于锁定态。未知/不在线 UUID 的查询也返回此值（不代表在线）。 |
| `AUTHENTICATING` | 一次认证/注册提交已被接受并正在异步处理（解密后校验/PreAuth/BCrypt/数据库判定中）。不保证成功；监听器不得据此放行。 |
| `AUTHENTICATED` | 已完成认证并解除锁定（密码/免密/IP 会话/强制放行/注册自动登录）。 |
| `EXEMPT` | 该在线玩家无需认证：online-mode 休眠、单人世界、LAN `authEnabled=false`、LAN 房主 `hostBypass`、FakePlayer/非玩家实体（若被查询到）。不派发认证事件，不写 `pending_restore`。 |

### 2.3 `AuthMethod`（与协议 `authMethod u8` 对齐）

| 常量 | 协议值 | 触发 |
| :--- | :--- | :--- |
| `PASSWORD` | 1 | 密码验证成功：`/login`、GUI 登录、`REQUIRE_MIGRATION` 旧密码迁移、自注册自动登录、`PREMIUM_OPTIONAL` 已绑密/`REQUIRE_ALL`（含首次设密） |
| `PREMIUM_AUTO` | 2 | 强可信（或启发式可信）+ policy 免密 |
| `IP_SESSION` | 3 | 有效服务端 IP 会话（仅 `OFFLINE` + 先前 `PASSWORD` 成功签发；默认关闭） |
| `FORCE_LOGIN` | 4 | 管理员 `/unilogin forcelogin` |

（协议 0 预留，不对应 API 常量。）

### 2.4 `AuthFailureReason`（与协议 `ResultCode` 映射）

| 常量 | 语义 / 触发 | 对应线缆 code |
| :--- | :--- | :--- |
| `INVALID_PASSWORD` | 密码校验失败（计入账号/IP 失败计数） | 1 |
| `NOT_REGISTERED` | `/login` 用户名未注册（IP 维度启用时计 IP 失败） | 2 |
| `ALREADY_REGISTERED` | 注册时账号已存在 | 3 |
| `PASSWORD_POLICY` | 密码策略失败（过短/过长/字符/等于用户名/弱口令） | 4–8 |
| `PASSWORD_MISMATCH` | 注册两次不一致（服务端 v1 仅命令路径；GUI 本地） | 9（预留；客户端本地） |
| `USERNAME_MISMATCH` | 提交用户名/命令用户名与连接身份不符 | 10 |
| `RATE_LIMITED` | 冷却中（`minSubmitIntervalMs`） | 11 |
| `IN_FLIGHT` | 同玩家在途锁占用 | 12 |
| `SERVER_BUSY` | 认证/加密线程池有界队列饱和 | 13 |
| `ALREADY_AUTHENTICATED` | 已认证玩家再提交 | 20 |
| `REGISTER_DISABLED` | `registration.allowRegistration=false` | 21 |
| `REGISTER_IP_LIMIT` | 单 IP 注册上限 | 22 |
| `ACCOUNT_TEMP_BANNED` | 账号临时封禁（`banRemainingMs` 有效） | 23 |
| `IP_TEMP_BANNED` | IP 临时封禁（`banRemainingMs` 有效） | 24 |
| `TOO_MANY_ATTEMPTS` | 单连接失败达到 `auth.maxFailuresPerConnection`（默认 3） | 25 |
| `TIMEOUT` | 认证超时被踢（`authTimeoutSeconds`） | 26 |
| `IDENTITY_CONFLICT` | 正版/离线/未知同名冲突（含改名/UUID 冲突、`DENY_CONFLICT`） | 27 |
| `PREMIUM_BOUND_OFFLINE` | 已绑定正版/UNKNOWN 账号被离线/未验证同名到达撞击，直接拒绝 | 27（同一结果码，原因区分） |
| `STORAGE_UNAVAILABLE` | 存储不可用/写失败（Fail-Closed） | 28 |
| `SHUTTING_DOWN` | 停服排空拒绝 | 29 |
| `PREAUTH_DENIED` | 第三方以 `UniLoginPreAuthEvent` 取消 | 36 |
| `RESTORE_FAILED` | `pending_restore` 持久化/校验/恢复/强存失败（Fail-Closed） | 37 |
| `INTERNAL_ERROR` | 未预期内部错误（不含敏感信息） | 33 |
| `OTHER` | 保留：无法映射到上述类别的失败（协议版本/格式/解密/nonce/unsupported 等协议级问题默认**不**触发 Failure 事件；若未来触发则归 `OTHER`） | 14–19、30–32、34–35 等 |

> 规范线缆枚举见 `PROTOCOL.md`（0–37；`36 ERR_PREAUTH_DENIED`、`37 ERR_RESTORE_FAILED` 为 API 取消/恢复失败保留）。若线缆枚举未来增补，API 新增对应 `AuthFailureReason` 仅属次版本新增，调用方必须容忍未知枚举值。

### 2.5 `LogoutReason`

| 常量 | 触发 |
| :--- | :--- |
| `COMMAND_LOGOUT` | 玩家 `/logout` |
| `SELF_UNREGISTER` | 玩家 `/unregister <password>` 成功（本人注销） |
| `ADMIN_RESET` | 管理员 `/unilogin unregister` 正在登出的目标（或其认证状态被管理员重置） |
| `ADMIN_PASSWORD_CHANGE` | 管理员强制改密并踢出在线的已认证目标 |

（普通断线/客户端退出不触发 Logout 事件；认证超时/踢出不触发 Logout 事件而按失败处理。）

### 2.6 `RegistrationTrigger`

| 常量 | 触发 |
| :--- | :--- |
| `SELF_REGISTER` | 玩家 `/register` 或 GUI 注册成功创建新账号（`OFFLINE` 或 `UNKNOWN`） |
| `ADMIN_REGISTER` | `/unilogin register <player> <password>` 成功创建账号（`OFFLINE`） |
| `PREMIUM_AUTO_PROVISION` | 强可信/启发式正版首次进服自动创建 `PREMIUM_VERIFIED` 账号（`password_hash=NULL`） |

（对已存在的 `PREMIUM_VERIFIED`/NULL-hash 账号首次设密：不新建账号，**不**触发 `UniLoginRegisterEvent`；仅触发 `UniLoginAuthSuccessEvent(PASSWORD)`。）

---

## 3. `UniLoginAPI` — 全部公共方法

```java
package io.github.codfish789.unilogin.api;

public final class UniLoginAPI {
    private UniLoginAPI() {}

    /** 当前 API 语义化版本，恒为 "1.0.0"（本规范）；任何时刻可调用。 */
    public static String getApiVersion();

    /** 玩家当前是否可用（AUTHENTICATED 或 EXEMPT）。线程安全、非阻塞、仅内存读。 */
    public static boolean isAuthenticated(UUID playerId);

    /** 按用户名（Locale.ROOT 小写归一）查询当前在线玩家是否可用；线程安全、非阻塞、仅内存读。 */
    public static boolean isAuthenticatedByName(String username);

    /**
     * 查询账号是否已注册（是否存在 accounts 行，任何 auth_source）。阻塞式数据库读。
     * 不得在服务端主线程/渲染线程调用：检测到服务端线程时抛 IllegalStateException。
     * 数据库故障抛 UniLoginApiException（FAIL-CLOSED，不静默返回 false）。
     */
    public static boolean isRegistered(String username);

    /** isRegistered 的异步版本：立即返回；查询在认证工作线程执行；不会阻塞调用线程。 */
    public static CompletableFuture<Boolean> isRegisteredAsync(String username);

    /** 账号身份来源（在线玩家的已解析账号；无账号/未在线/不可解析 → UNKNOWN）。非阻塞。 */
    public static AuthSource getAuthSource(UUID playerId);

    /** 在线玩家认证状态；不在线/未知 UUID → UNAUTHENTICATED。非阻塞、线程安全。 */
    public static AuthState getAuthState(UUID playerId);

    /**
     * 该用户名在 UniLogin 视角下的稳定 UUID：在线 → 最终 GameProfile UUID（1.7.10+）或
     * 1.6.4 虚拟派生 UUID；不在线 → 1.7.10+ 离线派生 UUID（按给定字符串）或 1.6.4 虚拟派生。
     * 非阻塞、不访问数据库。空/非法用户名返回 null。
     */
    public static UUID getPlayerUuid(String username);

    /** 注册全局事件监听器；幂等（同一 listener 实例重复添加只保留一次）；线程安全；null → NPE。 */
    public static void addEventListener(UniLoginEventListener listener);

    /** 注销监听器；不存在则 no-op；线程安全；null → NPE。 */
    public static void removeEventListener(UniLoginEventListener listener);

    /** 注册强可信正版 SPI 验证器（1.7.10+；1.6.4 忽略）；id 冲突时替换旧值并 WARN；线程安全。 */
    public static void registerPremiumVerifier(PremiumVerifier verifier);

    /** 按 provider id 注销 SPI 验证器；不存在 no-op。 */
    public static void unregisterPremiumVerifier(String providerId);
}
```

### 3.1 通用约定

- 除 `getApiVersion()` 外，所有方法**仅在 UniLogin 服务端初始化完成后**可用；之前调用抛 `UniLoginApiException`（`isRegisteredAsync` 返回已完成异常 future）。客户端不运行 UniLogin 服务端时同样视为未初始化。
- `null` 参数：一律抛 `NullPointerException`（`isRegisteredAsync(null)` 返回异常完成的 future 或抛 NPE——定稿：立即抛 NPE，与其他方法一致）。
- 用户名归一化：`username.toLowerCase(Locale.ROOT)`，不做 trim；空串或归一化后长度 >32 或含 ASCII 控制字符 → 视为非法：`isAuthenticatedByName`/`isRegistered` 返回 `false`；`getPlayerUuid` 返回 `null`；`getAuthSource` 仅接受 UUID 参数无此问题。**不得**对用户名做 trim 或别的折叠（与 `SCHEMA.md` §1.2 一致）。
- 所有查询是**只读**、线程安全；不修改认证状态、不派发事件、不触发写库（`isRegistered*` 例外：只读 DB）。从任意线程（主线程、Netty、工作线程、其他 Mod 线程）调用非阻塞方法均安全；`isRegistered` 是唯一阻塞方法。
- 不提供“放行/强制认证/设置密码/读取哈希/读取会话令牌”等写/敏感操作；这些只能由游戏内命令/GUI/协议驱动并由核心执行。
- 失败语义：查询方法不因存储故障抛异常（除 `isRegistered*`）；Fail-Closed 仍由认证核心保证；`getAuthSource`/`getAuthState` 在未知/未就绪时不抛（返回 UNKNOWN/UNAUTHENTICATED），但初始化前抛 `UniLoginApiException`。

### 3.2 各方法精确定义

| 方法 | 返回/行为 | 线程/阻塞 | 边界 |
| :--- | :--- | :--- | :--- |
| `getApiVersion()` | `"1.0.0"` | 任意线程、非阻塞 | 常量；不依赖初始化 |
| `isAuthenticated(UUID)` | `state == AUTHENTICATED || state == EXEMPT`；未知/离线/不在线 → `false` | 任意线程、非阻塞（内存读） | 仅当前在线且被 UniLogin 跟踪的玩家；不对离线账号查库 |
| `isAuthenticatedByName(String)` | 归一化后在当前在线玩家中查找；`AUTHENTICATED` 或 `EXEMPT` → `true`；否则 `false` | 任意线程、非阻塞 | 大小写不敏感；未知 → false |
| `isRegistered(String)` | 存在任一 `accounts` 行 → true（与 auth_source/在线无关） | **阻塞**；**禁止服务端主线程/客户端渲染线程**；检测到服务端线程抛 `IllegalStateException`；DB 故障抛 `UniLoginApiException`；仅从 UniLogin 初始化后调用 | 主线程判定由实现提供平台钩子；线程检查失败/无法识别线程时宁可在调用线程阻塞，但必须 Javadoc 标注 |
| `isRegisteredAsync(String)` | `CompletableFuture<Boolean>`：成功完成 true/false；非法用户名 → 立即完成 false（或异常？定稿：false）；DB 故障 → 异常完成 `UniLoginApiException`；取消 `future.cancel(true)` 仅取消回调、不保证中断查询；不阻塞、不切主线程 | 任意线程、非阻塞 | 回调在执行线程（认证池），**不得**在回调里直接操作世界/玩家；主线程仅可 `thenAcceptAsync(server::execute)` |
| `getAuthSource(UUID)` | 在线且已解析账号 → 其 `auth_source`（`OFFLINE`/`PREMIUM_VERIFIED`/`UNKNOWN`）；在线但无账号（未注册）→ `UNKNOWN`；不在线/未知 → `UNKNOWN` | 任意线程、非阻塞（内存读） | **不查库**；不保证对离线账号返回其真实来源（用 `isRegistered`/管理命令/事件获取） |
| `getAuthState(UUID)` | `UNAUTHENTICATED` / `AUTHENTICATING` / `AUTHENTICATED` / `EXEMPT`；不在线/未知 → `UNAUTHENTICATED` | 任意线程、非阻塞 | `AUTHENTICATING` 为瞬时态，供 UI/监控；不得据此放行 |
| `getPlayerUuid(String)` | 见 §4（1.6.4 虚拟 UUID 策略）；非法/空 → `null` | 任意线程、非阻塞、不查库 | 1.7.10+ 非在线时按**入参原字符串**派生离线 UUID（与 `accounts.offline_uuid` 的 canonical 派生可能在大小写不一致时不同）；需要绑定 UUID 请用在线查询或事件 |
| `addEventListener` / `removeEventListener` | 见 §5.3 | 任意线程、非阻塞 | 快照派发；重复 add 幂等；事件期间增删只影响后续事件 |
| `registerPremiumVerifier` / `unregisterPremiumVerifier` | 见 §8 | 任意线程、非阻塞；1.6.4 为 no-op；null → NPE；`id` 为 `null`/空/含控制字符 → `IllegalArgumentException` | 注册后对后续认证决策生效；已在进行中的决策按快照（旧列表）完成 |

### 3.3 1.6.4 UUID 重载策略（定稿，可实施）

1.6.4 没有 `GameProfile` UUID，数据库 `uuid`/`offline_uuid` 恒 NULL；内部所有状态以 `username_lower` 为 key。为保持 UUID 重载 API 可实施，**API 层提供稳定的虚拟 UUID**（不落库、不补发 UUID、不参与认证/冲突判定）：

```text
virtualUuid(username) = UUID.nameUUIDFromBytes(
    ("OfflinePlayer:" + username.toLowerCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8))
```

- `getPlayerUuid(username)`：1.6.4 返回上述 `virtualUuid(username)`（无论是否在线/注册；空/非法 → null）。任意大小写同用户名得到同一 UUID（稳定）。
- `isAuthenticated(UUID)` / `getAuthState(UUID)` / `getAuthSource(UUID)`：1.6.4 在“当前在线玩家”的虚拟 UUID 集合中反查用户名（对照在线玩家名计算 `virtualUuid`，不反解 UUID），命中则按该玩家返回；未命中 → false / `UNAUTHENTICATED` / `UNKNOWN`。因此调用方必须先通过 `getPlayerUuid(name)` 或 `isAuthenticatedByName` 取得键；**不得**把 1.7.10+ 的离线/正版 UUID 或账号库中任何 UUID 用于 1.6.4 API 查询。
- `isRegistered` 与 `isAuthenticatedByName` 是 1.6.4 的一等接口；`AuthSource` 在 1.6.4 只有 `OFFLINE`/`UNKNOWN`（`UNKNOWN`=无账号/未知）。
- 1.7.10+：`getPlayerUuid(username)`：当前在线玩家 → 其最终 `GameProfile.getId()`（含 TrueUUID/离线派生，以服务端实际为准）；不在线 → `UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(UTF_8))`（**按入参字符串**，不查库）。`isAuthenticated(UUID)`/`getAuthState(UUID)`/`getAuthSource(UUID)` 仅按当前在线玩家的最终 UUID 匹配（离线账号在线时其最终 UUID 即离线派生 UUID；正版账号为绑定 UUID）；已绑定正版但未在线时查不到 → 安全缺省。**内部不把 `accounts.uuid` 用于离线账号 key**；1.7.10+ 离线账号的 `pending_restore.player_key` 是本次连接的离线派生 UUID，与 `accounts.uuid`（NULL）无关。

### 3.4 线程与一致性（API 查询）

- 上述非阻塞查询可在任意线程调用；内部读取 `volatile`/并发安全快照。同一玩家在一次事件/一次调用内看到一致状态；跨调用不保证原子快照（状态可能并发变化）。
- 事件派发保持与查询的一致性：事件在服务端主线程同步派发；派发 `AuthSuccess` 前状态已是 `AUTHENTICATED` 且 DB 已提交；`Logout` 前状态已切回 `UNAUTHENTICATED` 且 DB 已吊销；`AuthFailure` 发生在失败写入已提交后、`AuthResult` 发送前（若该失败导致踢出，则先发事件再踢）；`Register` 发生在账号已提交、`AuthSuccess` 之前。
- 不在 API 中暴露 `CompletableFuture` 以外的异步回调；`isRegisteredAsync` future 的 `cancel` 不保证取消已开始的 DB 查询（只影响下游完成动作）。
- 实现不得在 API 查询中抛受检异常；可抛：`NullPointerException`、`IllegalArgumentException`（SPI id 等）、`IllegalStateException`（主线程调用 `isRegistered`）、`UniLoginApiException`（未初始化/存储故障）。

---

## 4. 事件模型

### 4.1 公共基类与监听器

```java
package io.github.codfish789.unilogin.api.event;

public abstract class UniLoginEvent {
    public long getTimestamp();   // epoch millis UTC; 事件产生时刻
    // 不含任何敏感字段；toString() 不得包含密码/哈希/盐/密钥/nonce/会话凭据
}

@FunctionalInterface
public interface UniLoginEventListener {
    void onUniLoginEvent(UniLoginEvent event);   // 主线程同步调用；检查 instanceof；必须快速返回
}
```

- 事件字段均为只读、不可变（`UniLoginPreAuthEvent` 的取消标志除外）；getter 命名 `getXxx()`；无 setter（除 `setCancelled`）；`playerId` 在 1.6.4 为 `null`；其他 PlayerId 一律为玩家最终 `GameProfile` UUID（1.7.10+）。
- `username` 为玩家 canonical 显示名（1.6.4/离线/正版按当前连接名），不是归一化小写。
- 事件对象只含下表字段；**严禁**任何密码、预哈希、密码哈希、盐、nonce、RSA/AES 密钥/IV/密文、IP 会话 token、数据库行对象、原始网络载荷、`AuthResult` 密文等。IP 地址不作为公共事件字段（审计/管理命令另行处理）。
- 未来 1.x 次版本可新增事件类（继承 `UniLoginEvent`）或新增 getter/字段；监听器必须 `instanceof` 精确判断并忽略未知事件类型。

### 4.2 `UniLoginPreAuthEvent`（可取消）

```java
public final class UniLoginPreAuthEvent extends UniLoginEvent {
    public UUID getPlayerId();              // 1.6.4 为 null
    public String getUsername();            // canonical
    public AuthSource getAuthSource();      // 本次决策预期归属来源（见下）
    public AuthMethod getAuthMethod();      // 本次尝试的认证方式（PASSWORD/PREMIUM_AUTO/IP_SESSION/FORCE_LOGIN）
    public boolean isRegistrationAttempt(); // true: 本次会创建新账号或首次设密（SELF/ADMIN/PREMIUM_AUTO 建号、REQUIRE_ALL 首次设密）
    public boolean isCancelled();
    public void setCancelled(boolean cancelled);
}
```

- **触发时机**：每次认证/注册/首次设密/自动放行/强制放行的**授予决策**前，在服务端主线程同步派发一次（在身份与入站凭据已由连接/信封确认之后、在密码哈希验证或任何成功写入/账号创建之前；GUI 提交先经 crypto 池解密再回主线程派发；聊天命令与自动路径同样）。未认证玩家不会通过任何其他事件被放行。
- `authSource` 预期值：自注册 → `OFFLINE`（离线到达）或 `UNKNOWN`（非离线未强可信到达）；正版自动建号/强可信已绑定 → `PREMIUM_VERIFIED`；`REQUIRE_MIGRATION` 迁移 → `PREMIUM_VERIFIED`（强可信）或 `UNKNOWN`；`IP_SESSION` → `OFFLINE`；`FORCE_LOGIN` → 账号当前来源；普通登录 → 账号当前来源。
- `authMethod`：登录/注册/首次设密 → `PASSWORD`；免密正版 → `PREMIUM_AUTO`；IP 会话 → `IP_SESSION`；管理员强制放行 → `FORCE_LOGIN`。
- **取消语义**：任一监听器 `setCancelled(true)` → 立即停止调用后续监听器（按注册顺序），本次尝试中止：不校验/不创建/不认证、不计密码失败次数、不写账号/会话、不触发 `Register`/`AuthSuccess`，随后触发一次 `UniLoginAuthFailureEvent(reason=PREAUTH_DENIED)`（见 §4.4），以 `ERR_PREAUTH_DENIED`(36) 返回/踢出（已连接玩家收到结果或踢出，按 `PROTOCOL.md`；`FORCE_LOGIN`/无客户端路径为本地化拒绝提示/踢出）。取消不可被后续监听器撤销（一旦取消即中止）。
- 监听器抛异常：捕获并记 WARN（含监听器类名，不含敏感数据），继续后续监听器；异常不视为取消。`setCancelled(false)` 不能恢复被其他监听器取消的事件（定稿：`setCancelled(false)` 仅在尚未取消时有效；一旦 true 保持 true 到本次派发结束）。
- **排空/停机期间**不派发新事件；已在主线程队列中的事件按序派发或随玩家断线丢弃。

### 4.3 其余事件（均不可取消）

| 事件 | 字段 | 触发/顺序 |
| :--- | :--- | :--- |
| `UniLoginAuthSuccessEvent` | `playerId`, `username`, `authSource`, `authMethod` | 玩家（或连接）在本次连接首次进入 `AUTHENTICATED` 时触发一次；DB 成功事务已提交、内存状态已置 `AUTHENTICATED` 之后、成功结果下发之前；不用于 `EXEMPT`；同一连接不重复触发（`/logout` 后再登录可再次触发）。若同时创建新账号：先 `Register`，后 `AuthSuccess`。 |
| `UniLoginAuthFailureEvent` | `playerId`, `username`, `authMethod`（尝试/期望方式；不可判定时为 `PASSWORD`）, `reason`（`AuthFailureReason`）, `failedAttempts`（本次失败后账号失败计数；不适用为 0）, `banRemainingMs`（本次导致/处于临时封禁的剩余毫秒；无则 0） | 认证/注册尝试被拒绝且已完成相应状态/计数处理后触发；见 §4.4 触发范围。发生在失败 `AuthResult` 发出/踢出之前。**绝不含密码**。 |
| `UniLoginRegisterEvent` | `playerId`, `username`, `authSource`, `trigger`（`RegistrationTrigger`） | 新账号行创建并提交成功后触发：自注册（事务提交后，若自动登录则先 Register 后 Success）、管理员代注册、正版自动建号。`playerId`=在线玩家 UUID（1.6.4 null；管理员代注册目标不在线时 null）。首次设密不触发。 |
| `UniLoginLogoutEvent` | `playerId`, `username`, `reason`（`LogoutReason`） | 已认证玩家被登出/重置时触发：`/logout`（状态切回 `UNAUTHENTICATED` 且会话已吊销后）、`/unregister` 成功（本人）、管理员 `/unilogin unregister` 在线已认证目标（踢出前）、管理员改密踢出在线已认证目标（踢出前）。普通断线/超时/崩溃不触发。 |

### 4.4 `UniLoginAuthFailureEvent` 触发范围（定稿）

**触发**（身份已明确/有用户名或玩家）：
- 登录/注册/首次设密的每个拒绝结果：`INVALID_PASSWORD`、`NOT_REGISTERED`、`ALREADY_REGISTERED`、`PASSWORD_POLICY`（4/5/6/7/8）、`PASSWORD_MISMATCH`（仅命令路径可判定）、`USERNAME_MISMATCH`、`ALREADY_AUTHENTICATED`、`REGISTER_DISABLED`、`REGISTER_IP_LIMIT`、`RATE_LIMITED`、`IN_FLIGHT`、`SERVER_BUSY`、`ACCOUNT_TEMP_BANNED`、`IP_TEMP_BANNED`、`TOO_MANY_ATTEMPTS`、`IDENTITY_CONFLICT`、`PREMIUM_BOUND_OFFLINE`、`STORAGE_UNAVAILABLE`、`SHUTTING_DOWN`、`PREAUTH_DENIED`、`RESTORE_FAILED`、`INTERNAL_ERROR`。
- 接入阶段因临时封禁被拒（有目标用户名时）、因离线撞已绑定正版被拒（有用户名时）、认证超时被踢（`TIMEOUT`；已进入未认证且身份明确）。
- 一次拒绝只触发一次；同一失败的多条原因（如策略+封禁）以最终 ResultCode 对应 reason 为准。
- **不触发**：协议层在身份可信之前丢弃的帧/错误（`NONCE_INVALID/EXPIRED/REPLAYED`、`DECRYPT_FAILED`、`BAD_REQUEST`、`PROTOCOL_*`、`UNSUPPORTED_*`、`UNSUPPORTED_VERSION`、`PROTOCOL_VIOLATION`，无可靠用户名）；玩家正常关闭 GUI/断线；`/logout`；`EXEMPT`；成功；`UNKNOWN`/无用户名连接被拒（无法归属玩家）不强制触发。命令层的本地参数错误（无权限、目标不存在、用法错误、确认失败）走命令反馈，不触发 Failure 事件（它们不是认证尝试）；`FORCE_LOGIN` 被 PreAuth 取消 → 触发 Failure(PREAUTH_DENIED, FORCE_LOGIN)。
- `failedAttempts`：账号维度失败计数（本次提交后）；不适用（如未注册、策略错误、封禁拒绝、PreAuth 取消）填 0 或当前已知计数；不保证对 IP 维度公开。

### 4.5 派发顺序、监听器与异常隔离（强制）

1. 线程：**全部 API 事件在服务端主线程同步派发**（客户端不做决策、不派发认证事件）。派发期间不得持有数据库事务/行锁、不得持有写队列任务；不得在派发中阻塞。
2. 顺序：同一时刻事件按发生顺序；一次成功登录：`PreAuth` →（写事务提交/状态切换）→ `Register`（若有新账号）→ `AuthSuccess` → 发送成功结果；一次失败：`PreAuth`（若适用）→ 计数/状态处理后 → `AuthFailure` → 发送失败结果/踢出。`/logout`：状态切回、会话吊销 → `Logout`。管理员重置在线目标：`Logout`（若原已认证）→ 踢出。
3. 注册顺序：按 `addEventListener` 顺序；派发时对监听器列表取快照（`CopyOnWriteArrayList` 或等价）；事件期间的新增/移除只对后续事件生效。重复添加同一实例只调用一次。`removeEventListener` 不存在 no-op。
4. 异常隔离：每个监听器调用包裹 `try/catch (Throwable)`（至少 `Exception`；`LinkageError` 等亦应记录）；异常记 WARN/ERROR（含监听器类名、事件类型；不含秘密——事件本身无秘密）；**继续调用后续监听器**；不改变认证结果（除 PreAuth 的取消标志）；不得递归触发/重入新事件。监听器自身若调用 `add/removeEventListener` 安全。
5. 监听器约束（Javadoc 必须写明）：必须快速返回（建议 ≤50ms）、不得阻塞、不得在监听器内做数据库/网络/文件 I/O、不得调用会阻塞的主线程等待（如 `isRegistered` 会抛 `IllegalStateException`）、不得抛出未捕获异常（会被隔离）、不得修改世界/玩家实体（事件只为观察/风控；主线程世界操作不在本 API 承诺内）。耗时工作应转交自己的异步执行器。
6. PreAuth 取消后：后续监听器不再调用；`AuthFailure(PREAUTH_DENIED)` 仍派发（此时后续监听器重新按正常顺序收到该 Failure；实现须避免无限循环——Failure 不可取消）；若取消发生在 `FORCE_LOGIN`/自动路径，同样按协议返回/踢出，不进入 `AUTHENTICATED`。
7. 事件监听器注册表由 UniLogin 持有；`/unilogin reload` 不清空监听器；服务器停止/重载世界时保留（JVM 生命周期）；不跨进程。

---

## 5. 事件类签名汇总（精确）

```java
package io.github.codfish789.unilogin.api.event;

public abstract class UniLoginEvent {
    public long getTimestamp();
}

public final class UniLoginPreAuthEvent extends UniLoginEvent {
    public UUID getPlayerId(); public String getUsername();
    public AuthSource getAuthSource(); public AuthMethod getAuthMethod();
    public boolean isRegistrationAttempt();
    public boolean isCancelled(); public void setCancelled(boolean cancelled);
}

public final class UniLoginAuthSuccessEvent extends UniLoginEvent {
    public UUID getPlayerId(); public String getUsername();
    public AuthSource getAuthSource(); public AuthMethod getAuthMethod();
}

public final class UniLoginAuthFailureEvent extends UniLoginEvent {
    public UUID getPlayerId(); public String getUsername();
    public AuthMethod getAuthMethod(); public AuthFailureReason getReason();
    public int getFailedAttempts(); public long getBanRemainingMs();
}

public final class UniLoginRegisterEvent extends UniLoginEvent {
    public UUID getPlayerId(); public String getUsername();
    public AuthSource getAuthSource(); public RegistrationTrigger getTrigger();
}

public final class UniLoginLogoutEvent extends UniLoginEvent {
    public UUID getPlayerId(); public String getUsername(); public LogoutReason getReason();
}
```

（包 `io.github.codfish789.unilogin.api.event`；`@FunctionalInterface public interface UniLoginEventListener { void onUniLoginEvent(UniLoginEvent event); }`。）

---

## 6. 使用示例（Javadoc 级示例；不构成额外 API）

```java
// 1) 欢迎/新手礼包：仅监听成功；在主线程事件内只做轻量动作，重活转交自己的调度器
UniLoginAPI.addEventListener(event -> {
    if (event instanceof UniLoginAuthSuccessEvent) {
        UniLoginAuthSuccessEvent e = (UniLoginAuthSuccessEvent) event;
        if (e.getAuthMethod() == AuthMethod.PASSWORD) { /* queue welcome task */ }
    }
});

// 2) 额外准入风控（可取消）：按外部黑名单/区域/维护窗口拒绝
UniLoginAPI.addEventListener(event -> {
    if (event instanceof UniLoginPreAuthEvent) {
        UniLoginPreAuthEvent e = (UniLoginPreAuthEvent) event;
        if (maintenanceMode && !isAdmin(e.getPlayerId())) e.setCancelled(true);
    }
});

// 3) 离线查询（禁止在主线程调用）
CompletableFuture<Boolean> f = UniLoginAPI.isRegisteredAsync("Steve");
f.thenAcceptAsync(registered -> { /* 在合适线程更新自己的状态 */ }, myExecutor);
```

---

## 7. 1.6.4 / 1.7.10 / 1.20.1 差异与注意事项

- **1.6.4**：所有 `playerId` 为 null；UUID 重载按 §3.3 的虚拟 UUID 工作；`AuthSource` 实际仅 `OFFLINE`/`UNKNOWN`；不提供 `binduuid`/`migrate`/`PREMIUM_VERIFIED`/SPI（`registerPremiumVerifier` no-op）；`PreAuthEvent.authMethod` 实际只有 `PASSWORD`/`IP_SESSION`/`FORCE_LOGIN`。`UniLoginRegisterEvent`/`AuthSuccess` 等 `getPlayerId()` 为 null，集成方应以 `getUsername()`（或 `getPlayerUuid`）识别。
- **1.7.10+**：`playerId` 为最终 GameProfile UUID（TrueUUID/离线修复后生效值）；离线账号在线时即离线派生 UUID；正版/Unknown 为绑定/非离线 UUID。第三方不得用 `accounts.uuid` 对离线玩家做键；请使用事件/`getPlayerUuid`。
- **1.20.1 三加载器**：API 语义/事件顺序/枚举完全相同；实现可分别基于 Forge/NeoForge/Fabric 事件总线，但**必须**对外暴露同一组 `UniLoginAPI`/事件类；不得要求集成方依赖加载器特定事件才能收到上述事件（加载器原生事件可额外发布，但不能替代本 API）。API 类不得引用加载器类型。
- 事件不因 `/unilogin reload` 丢失；不因世界重载丢失；`EXEMPT` 玩家不触发任何认证事件。

---

## 8. 强可信正版 SPI（`io.github.codfish789.unilogin.api.spi`）

```java
package io.github.codfish789.unilogin.api.spi;

public enum PremiumStatus {
    PREMIUM_VERIFIED, ONLINE_MODE, OFFLINE_FALLBACK, UNKNOWN;
    public boolean isPremium();   // true 仅 PREMIUM_VERIFIED / ONLINE_MODE
    public boolean isOffline();   // true 仅 OFFLINE_FALLBACK
}

public interface PremiumVerifier {
    /** 稳定、唯一、可读的 provider id（小写字母数字._-；≤64）；用于替换/注销与诊断（不参与信任判定）。 */
    String id();
    /**
     * 判断该玩家本次连接是否具有强可信正版凭据。
     * 仅在 1.7.10+ 的非离线 UUID 到达、且强可信尚未确定时由 UniLogin 调用；
     * 返回值按 PremiumStatus.isPremium() 判定；OFFLINE_FALLBACK/UNKNOWN/异常 → 非强可信。
     * 不得返回 PREMIUM 仅凭玩家名/客户端自报 UUID；应基于真实会话/签名/服务端验证。
     */
    PremiumStatus getStatus(UUID playerId, String username);
}
```

- 注册方式：① `ServiceLoader`（`META-INF/services/io.github.codfish789.unilogin.api.spi.PremiumVerifier`）在服务端加载时发现；② 对 1.7.10 等 ServiceLoader 不可靠的加载器，集成 Mod 在自身初始化时调用 `UniLoginAPI.registerPremiumVerifier(...)`（须在玩家进服前）。实现可两者都支持。内置 TrueUUID 反射软集成不属于 SPI（`RUNTIME.md` §2.6），与 SPI 并存：`strongPremium = online-mode || TrueUUID.isPremium || 任一 verifier.isPremium || 启发式(显式开启)`。
- 1.6.4：SPI 不适用（`registerPremiumVerifier` no-op；不调用）；`OFFLINE_FALLBACK` 等价离线到达（不得强可信）；`UNKNOWN` 永不当正版。
- 线程/性能：`getStatus` 在认证工作线程/主线程安全点调用；provider 必须线程安全、无阻塞、快速（建议 ≤50ms）、不得访问世界或做 I/O；异常被捕获记 DEBUG/WARN，视为非强可信（Fail-Closed，不阻断普通密码登录）。provider 被调用时不得看到密码/哈希（参数仅 `playerId`、`username`）；不得持久化玩家明文/密码。
- 安全：SPI 是**显式信任边界**（安装该 provider 等同于信任其判断）；UniLogin 不校验 provider id 语义，只按 `isPremium()` 采用“强可信”信号；`UNKNOWN`/`OFFLINE_FALLBACK`/null/异常均不产生强可信。第三方不得用 SPI 让“离线 UUID”变成正版：离线到达路径在调用 SPI 之前已判定，且实现必须忽略对离线派生 UUID 的 `isPremium()` 结果（防御性）。
- 参考实现：1.7.10 无上游 TrueUUID 构建；兼容 Mod 可通过此 SPI 桥接同类 UUID 修复/正版验证方案（如 TrueUUID 兼容层、外置登录验证器）；1.20.1 由内置 TrueUUID 反射优先，SPI 可作补充。

---

## 9. 线程安全、取消与失败语义（汇总）

| 场景 | 契约 |
| :--- | :--- |
| 查询方法并发 | 任意线程安全；无锁或并发结构；不阻塞（除 `isRegistered`）；不在查询中派发事件 |
| 监听器增删 | 任意线程安全；快照派发；先注册先调用；幂等 add；`remove` 对不存在者 no-op |
| 主线程事件 | 同步、顺序、非阻塞要求；异常隔离；PreAuth 取消即中止且只取消当次；监听器不得做重活 |
| 认证取消 | 仅 PreAuth 可取消；取消码 `ERR_PREAUTH_DENIED` 36；不记失败次数；`AuthFailure(PREAUTH_DENIED)` 仍派发；客户端/命令收到本地化拒绝 |
| 失败 | API 查询不因存储故障抛（除 `isRegistered*`）；`isRegistered` 存储异常抛 `UniLoginApiException`；`isRegisteredAsync` 异常完成；认证核心 Fail-Closed 与 API 查询解耦 |
| 取消 `isRegisteredAsync` future | 取消下游完成动作；不保证中断已在执行的 JDBC；不泄漏连接（查询仍会正常释放） |
| 超时 | `isRegistered` 无内置超时（由 JDBC/连接池超时）；`isRegisteredAsync` 失败时异常含 `UniLoginApiException`（原因可查 `getCause`，不得含凭据） |
| 返回值不可变 | 事件对象不可变；枚举不可变；UUID/String 不可变 |
| 关服 | 关服后查询返回缺省或抛 `UniLoginApiException`（实现按生命周期）；不再派发事件；监听器表可保留但无事件 |

---

## 10. 二进制兼容、Javadoc 与发布规则

1. **SemVer**：API 版本随 `API.md` 表；初始 `1.0.0`。MAJOR：可破坏；MINOR：只增不改（新增类/方法/事件/枚举常量/getter）；PATCH：仅修复不改变签名/语义。1.x 内禁止：删除/改名公共类型、方法、字段、枚举常量；修改方法签名/返回类型/可见性/static/abstract/final 修饰；把非 final 改 final 或反之；改变事件字段语义或线程/取消语义；改变既有方法默认行为到不兼容（安全修复例外须在 CONTRACT/修订记录声明）。
2. **允许的增量**：给 `UniLoginAPI` 增加静态方法；新增事件类；给事件增加 getter（不是新增抽象方法）；新增枚举常量（仅 MINOR；调用方必须容忍未知值，Javadoc 注明）；新增 SPI 方法须用 `default`（Java 8+）或新增接口，不向 `PremiumVerifier`/`UniLoginEventListener` 加抽象方法（监听器保持单方法）。
3. **包/类名冻结**：`io.github.codfish789.unilogin.api` 及子包下公共类型为稳定面；实现内部包（含 `api` 外的全部）不承诺。禁止在公共签名使用平台类型、内部类型、`sun.*`、`java.*` 实现类（`ArrayList` 等具体实现类型不得出现在返回/参数签名；用接口/不可变值）。
4. **Javadoc**：每个公共类型/常量/方法/构造器必须有 Javadoc；每个方法标 `@since 1.0.0`（新方法标其引入版本）、线程安全/是否阻塞/主线程限制/空值与边界/失败异常/单位（ms/epoch UTC）；枚举常量说明语义与对等协议值；事件说明触发时机、顺序、是否可取消、监听器约束；`@deprecated` 须说明替代并保留至少一个 MINOR。Javadoc 构建必须成功（`javadoc` 无 error）。
5. **测试要求**（每分支）：编译期验证所有公共签名与本文档一致（可用 API 签名测试/反射断言）；运行时测试查询/事件/取消/异常隔离/线程（`isRegistered` 主线程抛 `IllegalStateException`、非主线程阻塞正确）；1.6.4 虚拟 UUID/`null playerId` 路径；1.7.10+ 离线/正版 UUID 路径；SPI（自定义 provider 返回 PREMIUM/OFFLINE/异常）；事件顺序 `Register→AuthSuccess`、`PreAuth cancel → Failure(PREAUTH_DENIED)`；二进制兼容检查（上一 1.x 版本编译的集成 jar 在新 1.x 可运行）。
6. **不泄露**：公共 API 表面、事件对象、异常消息、`toString`、日志、Javadoc 示例不得包含或演示真实凭据；不得提供读取 `password_hash`/盐/nonce/密钥/会话 token 的方法；不暴露 `Storage`/`AccountRecord`/协议对象。任何新增公共 API 须经本文件修订（lead 冻结）。

---

## 11. 参考与取舍（API 层，行为参考）

- **AuthMeReloaded**（GPL-3.0，<https://github.com/AuthMe/AuthMeReloaded>）：其“登录成功后事件/注销事件/登录失败事件”的集成思想与第三方扩展常用钩子可参考；**未复制**其事件类/源码（Bukkit 专有且 GPL）；我们以加载器无关的 `UniLoginAPI` + 只读事件替代，且**不提供**可被第三方用来绕过密码校验的写 API。
- **ForgeAuth**（Apache-2.0，<https://github.com/ajussak/ForgeAuth>）：其“服务端权威状态机”思路作为反面/正面教材；未复用其代码；其“记住密码”等被明确禁止。
- **LibreLogin / OpeNLogin / LoginSecurity**（MPL-2.0 / MIT / Apache-2.0）：仅参考“第三方扩展监听登录事件”“只读查询玩家登录状态”的集成需求；未复制其 API/事件/源码。
- **TrueUUID**（LGPL-3.0，<https://github.com/YuWan-030/TrueUUID>）：`AccountStatus` 四态与 `isPremium()` 语义被映射到 `PremiumStatus`；通过反射软集成（无编译依赖），不复制实现；1.7.10 用 `PremiumVerifier` SPI 由兼容层提供信号。
- 取舍：API 保持**只读 + 事件 + 可取消 PreAuth + SPI** 四类能力；不提供写入/强制认证（由 OP4 命令与核心控制）；事件全部主线程同步以简化集成并保证顺序；`isRegistered` 明确阻塞（并提供异步重载）避免隐蔽阻塞；1.6.4 用稳定虚拟 UUID 保持重载可实施，同时明确它不落库、不参与内部身份。
