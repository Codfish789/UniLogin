# UniLogin 运行时契约（RUNTIME.md）

| 项 | 值 |
| :--- | :--- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod 版本 | 1.0.0 |
| 状态 | 冻结（配置键名、默认值、命令、线程与安全语义均不得在 1.x 内偏离；新增键只能是最小版本新增且默认值保持本文件行为） |

本文档约束：配置文件结构/默认值/热重载边界、认证与封禁运行时策略、未登录保护、命令与权限、审计日志、i18n 机制、GUI/模式切换、线程模型、数据库运行方式与平台兼容。DDL/数据语义见 `SCHEMA.md`；线上字节/消息状态机/加解密参数见 `PROTOCOL.md`；公共 Java API 见 `API.md`；键表见 `I18N_KEYS.md`；版本与分支见 `CONTRACT.md`。

---

## 1. 配置文件、加载与热重载

### 1.1 文件位置与格式

| 文件 | 位置（相对服务端/客户端游戏目录） | 说明 |
| :--- | :--- | :--- |
| 服务端配置 | `config/unilogin/config.json` | UTF-8 JSON；首次启动若不存在则由内置默认值生成（含注释不允许：纯 JSON；可用 `_comment` 键被忽略）。 |
| 语言覆写 | `config/unilogin/lang/<locale>.json` | 见 §9；`en_us.json` 等；与内置字典**按 key 合并**（覆写同名键，不删其他键）。 |
| 审计日志 | `logs/unilogin-audit.log` | 独立 JSONL，见 §8。 |
| SQLite 数据库 | `config/unilogin/unilogin.db`（可配） | `-wal`/`-shm` 由 SQLite 管理，禁止手工删除。 |
| 客户端本地配置 | `config/unilogin/client.json` | 只在客户端读写；仅 `uiMode`/`keybind`，零凭据（§1.5）。 |

- 服务端 `config.json` 是唯一服务端配置源；不支持环境变量/系统属性覆盖（避免隐蔽降级）。以程序启动时的工作目录（dedicated server 根目录）解析相对路径；路径可写且目录不存在时自动创建（`config/unilogin/`、`logs/`）。
- JSON 解析：严格标准 JSON（UTF-8，无 BOM 可容忍）；重复键取最后一个并 WARN；未知键 WARN 并忽略（不自动删改用户文件）；`_comment`/`_` 开头的键忽略。
- 配置缺失/非法时的总原则：**认证始终开启（Fail-Closed 默认）**；任何非法值不得把保护关掉或放宽到硬安全集之外。启动：缺失键→默认；值非法/越界→该键取**内置默认**并 WARN；整个文件 JSON 语法错误或 `configVersion` 不是 `1` → 使用**全部内置默认值**、记 ERROR（不覆盖原文件），并继续以默认值保护运行（或实现可选择拒绝启动，但不得放行未认证玩家）。
- `/unilogin reload`：先完整读取并校验新文件；若 JSON 语法错误/`configVersion` 非法/无法读取 → **保留上一份生效配置**、返回失败并 WARN/ERROR，不做部分应用；若语法合法 → 逐键应用：合法键应用新值；非法/越界的键**保留旧生效值**并 WARN；`storage.*`（重启项）即使文件改变也不生效，保留旧值并在响应/日志中列出 `restartRequired` 的键名（**只列键名，绝不列值**）。一次 reload 是原子的：校验/合并完成后以一个不可变配置快照替换内存引用（进行中的认证任务可用旧快照完成，之后的任务用新快照）。
- `configVersion`：`1`；缺少时按 1 处理并 WARN；其他值 → 按上述“全部默认”处理（reload 时保留旧配置）。

### 1.2 热重载边界（权威）

| 键组 | 生效方式 | 备注 |
| :--- | :--- | :--- |
| `language.*` | 热重载 | 重新加载语言字典；新消息/新挑战即时用新字典；消息发送时可即时取当前字典 |
| `protocol.*`（除固定常量） | 热重载 | 新挑战/新提交按新值；已存在的 challenge TTL/已算出的 authTimeout 不追溯 |
| `threads.*` | 重启生效（实现可支持重建线程池，但必须排空旧池后切换；默认按重启生效并在 reload 响应中提示） | 本文档默认标记为**重启生效**，避免运行时换池风险；列在 `restartRequired`（实现若安全重建可选热生效，但不得违反有界性） |
| `logging.debug` | 热重载 | 仅影响非敏感调试输出 |
| `security.password.*`、`security.hash.*` | 热重载 | 新密码/新校验用新规则；已有哈希仍按自身 cost/格式校验；白名单只能收紧的校验在加载时执行 |
| `auth.*`、`lan.*`、`premium.*`、`registration.*`、`bans.*`、`session.*`、`proxy.*`、`protection.*`、`ui.*`、`commands.*`、`audit.*` | 热重载 | 新连接/新提交/新命令即时生效；已在线会话的保护状态不因关闭开关而解除（见 §5.1） |
| `storage.*`（全部，含 `type`、`jdbc.*`、`sqlite.*`、`h2.*`、`pool.*`、`writeQueue.*`、`tablePrefix`、`shutdownDrainTimeoutMs`、`maintenanceIntervalHours`、`reconnect.*`） | **必须重启** | reload 不生效、保留旧值、输出 `restartRequired` 键名（不得输出值）；不中断在线服务 |

- `threads.*` 与 `storage.*` 是仅有的重启项。协议传输加密模式/线格式由 `protocolVersion=1` 固定，**不存在**可运行时切换的“密钥模式”配置；未来版本若引入，必为重启项。`/unilogin reload` 绝不更换协议版本或密钥算法。
- 安全收紧即时生效：例如把 `whitelistRegex` 收紧、降低 `maxLength`、关闭 `allowRegistration`、缩短超时后，**新输入/新会话**按新规则；已存在账号的哈希不因规则变化失效（仍可按密码验证）；`/unilogin reload` 不撤销已认证玩家。

### 1.3 键校验总则

- 类型严格：整数必须 JSON number 且为整数；布尔必须 true/false；枚举必须精确大写值；字符串类型必须 string。类型不符 → 视为非法 → 默认/旧值 + WARN。
- 数值范围见 §3 各表；越界同上。**最小值/最大值的成对约束**（如 `minLength ≤ maxLength`）不满足时该对键均回退默认（6/64）。
- 白名单正则加载校验（`security.password.whitelistRegex`）：必须编译成功、长度 ≤256；必须以 `matcher.matches()` 全串匹配方式**拒绝**所有不在硬安全集内的 ASCII 0x00–0x7F 字符，以及抽样非 ASCII：U+00A0、U+00A7、U+200B、U+3000、U+4E2D、U+1F600；**不要求**接受全部硬安全字符——配置**可以**拒绝其中一部分（即进一步收紧，如仅允许字母数字）。若任一硬安全集外字符会被匹配放行 → 拒绝该值（启动用内置默认；reload 保留旧值）并 ERROR/WARN。**生效规则 = 硬安全集 ∩ 正则**：密码每个字符必须属于硬安全集 `A-Z a-z 0-9 _ . - ! @ # % ^ & * + = ?`（52 字母 + 10 数字 + 13 符号 = **75**），且整串必须匹配 `whitelistRegex`；默认正则 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$` 等价于全部 75 字符。**永远不允许放宽硬安全集**：实现必须同时施加硬安全集与正则（不得只信配置，也不得只信正则）；放行硬安全集之外字符的配置被拒绝，密码输入中任何硬安全集外字符一律 `ERR_PASSWORD_CHARSET(6)`（仅新密码策略；LOGIN 见 §2.4 第 8 条）。
- `username` 长度：入站 `GameProfile.name` 为空、UTF-16 长度 >16、`toLowerCase(Locale.ROOT)` 后 >32、或含 ASCII 控制字符 → 直接拒绝连接（本地化错误键；Fail-Closed），不查库不建号、不截断；与 `SCHEMA.md` §1.2 一致。

### 1.4 默认配置文件（`config/unilogin/config.json`，与内置默认完全一致）

> 1.7.10-Forge 分支首次生成的同一文件仅 `protocol.authTimeoutSeconds` 为 **120**（其余完全相同）；所有分支均接受显式配置覆盖。下面为通用默认（60）。

```json
{
  "configVersion": 1,
  "language": {
    "defaultLocale": "en_us",
    "useClientLocale": true,
    "customLangDirectory": "config/unilogin/lang",
    "serverAnnouncement": ""
  },
  "protocol": {
    "challengeTtlMs": 30000,
    "noClientGraceTicks": 40,
    "authTimeoutSeconds": 60,
    "minSubmitIntervalMs": 750,
    "maxInFlightPerPlayer": 1,
    "maxInboundMessageBytes": 4096,
    "maxUsernameBytes": 48,
    "guiReopenCooldownMs": 1000,
    "chatReminderIntervalSeconds": 10
  },
  "threads": {
    "authPoolSize": 0,
    "authQueueCapacity": 256,
    "cryptoPoolSize": 0,
    "cryptoQueueCapacity": 128
  },
  "logging": {
    "debug": false
  },
  "security": {
    "password": {
      "minLength": 6,
      "maxLength": 64,
      "whitelistRegex": "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$",
      "forbidUsername": true,
      "weakPasswordBlacklist": [
        "123456", "1234567", "12345678", "123456789", "1234567890",
        "000000", "111111", "666666", "888888", "654321",
        "password", "password1", "password123", "passw0rd", "qwerty",
        "qwerty123", "abc123", "letmein", "welcome", "admin", "admin123",
        "iloveyou", "changeme", "asdfgh", "zxcvbnm", "1q2w3e4r"
      ]
    },
    "hash": {
      "algorithm": "bcrypt-sha256",
      "prehash": "sha256",
      "bcryptCost": 12,
      "autoUpgrade": true
    }
  },
  "auth": {
    "enableInOnlineMode": false,
    "maxFailuresPerConnection": 3
  },
  "lan": {
    "authEnabled": false,
    "hostBypass": true
  },
  "premium": {
    "policy": "PREMIUM_AUTO_PASS",
    "conflictPolicy": "DENY_CONFLICT",
    "trustNonOfflineUuidAsPremium": false,
    "requireSignedTextures": false,
    "trueuuid": {
      "enabled": true
    },
    "migration": {
      "pendingTtlMinutes": 30
    }
  },
  "registration": {
    "allowRegistration": true,
    "autoLoginOnRegister": true,
    "maxAccountsPerIp": 3,
    "ipWhitelist": []
  },
  "bans": {
    "account": {
      "enabled": true,
      "threshold": 5,
      "windowSeconds": 600,
      "banSeconds": 900
    },
    "ip": {
      "enabled": false,
      "threshold": 10,
      "windowSeconds": 600,
      "banSeconds": 900
    }
  },
  "session": {
    "ipSession": {
      "enabled": false,
      "ttlSeconds": 1800
    }
  },
  "proxy": {
    "mode": "NONE",
    "trustedProxies": [],
    "velocitySecret": "",
    "allowIpSession": false,
    "allowIpBan": false,
    "allowIpRegistrationLimit": false
  },
  "protection": {
    "damageImmunity": true,
    "hungerLock": true,
    "oxygenLock": true,
    "mobTargetImmunity": true,
    "blindness": {
      "enabled": false
    },
    "inventoryBackup": {
      "enabled": false
    },
    "safeSpawn": {
      "enabled": false
    }
  },
  "ui": {
    "defaultUiMode": "GUI"
  },
  "commands": {
    "aliases": {
      "login": "l",
      "register": "reg",
      "changepassword": "cp",
      "logout": "",
      "unregister": "",
      "unilogin": "ul"
    },
    "unregister": {
      "enabled": false
    },
    "changepassword": {
      "enabled": true
    },
    "logout": {
      "enabled": true
    },
    "adminOpLevel": 4,
    "preAuthWhitelist": [],
    "confirmTimeoutSeconds": 60,
    "purge": {
      "minDays": 1
    }
  },
  "audit": {
    "enabled": true,
    "path": "logs/unilogin-audit.log",
    "rotation": "DAILY",
    "maxFileSizeMb": 20,
    "maxBackupFiles": 30
  },
  "storage": {
    "type": "SQLITE",
    "tablePrefix": "unilogin_",
    "sqlite": {
      "file": "config/unilogin/unilogin.db",
      "busyTimeoutMs": 5000,
      "synchronous": "NORMAL",
      "walAutocheckpointPages": 1000
    },
    "h2": {
      "file": "config/unilogin/unilogin-h2"
    },
    "jdbc": {
      "url": "",
      "username": "",
      "password": ""
    },
    "pool": {
      "maximumPoolSize": 8,
      "minimumIdle": 2,
      "connectionTimeoutMs": 5000,
      "idleTimeoutMs": 600000,
      "maxLifetimeMs": 1800000,
      "keepaliveMs": 300000
    },
    "writeQueue": {
      "capacity": 1024,
      "offerTimeoutMs": 2000
    },
    "shutdownDrainTimeoutMs": 10000,
    "maintenanceIntervalHours": 24,
    "reconnect": {
      "initialDelayMs": 1000,
      "maxDelayMs": 60000
    }
  }
}
```

### 1.5 客户端本地配置（`config/unilogin/client.json`）

仅在客户端安装时存在；服务端永远不读；**只允许**以下键：

```json
{
  "configVersion": 1,
  "lastUiMode": "GUI",
  "keybind": "NONE"
}
```

- `lastUiMode`：可选；`"GUI"` 或 `"CHAT"`；**仅**记录玩家上一次显式选择的 UI 模式（无密码、无用户名、无令牌、无服务器信息）。缺省/非法 → 视为未记忆，使用服务端 Challenge 携带的默认 UI 模式（`ui.defaultUiMode`）。首次启动建议省略该键（跟随服务端默认）。
- `keybind`：可选；默认 `"NONE"`（不绑定任何按键）。值必须是当前平台按键注册表中的合法键名或 `"NONE"`；非法 → `NONE` + 客户端 WARN。按下该键仅在未认证时请求切回 GUI（等价 `/login gui` 的服务端流程），不绕过服务端状态；默认不占用任何键位，避免与 GTNH 等整合包冲突。
- 文件损坏/非法 → 使用默认（未记忆模式、`NONE`），不崩溃、不阻断进服。除上述键外不写任何东西；严禁密码/哈希/会话凭据落盘（包括"记住密码"类选项——不提供）。
- 客户端语言资源与 GUI 文案见 `I18N_KEYS.md`；客户端界面不参与认证决策，一切以服务端 `AuthResult`/`ModeState` 为准。

---

## 2. 配置键逐项语义

### 2.1 `language.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `defaultLocale` | `"en_us"` | 已有内置或自定义语言代码，归一化小写 `xx_yy`；非法→`en_us` | 是 | 服务端默认语言；纯原版玩家/ClientSettings 未到达时的首选；玩家语言 → 此值 → `en_us` 三级回退 |
| `useClientLocale` | `true` | bool | 是 | true：尽量用玩家 ClientSettings 语言；false：一律用 `defaultLocale`（仍回退 `en_us`） |
| `customLangDirectory` | `"config/unilogin/lang"` | 相对路径（禁止 `..` 越界与绝对路径？允许绝对路径须规范化校验）；非法→默认 | 是 | 自定义语言目录；`.json` 文件按文件名归一键（§9） |
| `serverAnnouncement` | `""` | 字符串 ≤256 字符；允许 `&` 颜色码与 `{player}`；禁止换行/控制字符；非法→`""` | 是 | 服主自定义欢迎公告/标题；**聊天指引**中按 `&` 颜色渲染并替换 `{player}`；**Challenge `welcome`** 下发其纯文本投影（去除 `&` 颜色码、替换 `{player}`、仅保留 `\n` 换行、UTF-8 ≤512 字节；配置为空或投影为空时 `welcomeLen=0`）；Challenge `title` = 本地化 `unilogin.gui.title`（纯文本 ≤128 字节）；客户端 GUI 欢迎区按纯文本显示 `welcome`（不解析 `§`/`&`）；不替代内置文案；超长按 UTF-8 码点边界截断到 512 字节 |

### 2.2 `protocol.*`（线格式/加密固定参数见 `PROTOCOL.md`，此处只列运行时参数）

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `challengeTtlMs` | `30000` | 5000–120000 整数 | 是（新挑战） | 每个 Challenge 的 nonce/公钥有效期（协议 `challengeTtlSeconds` 由此换算）；到期前服务端在无在途任务时主动轮换，避免 30s TTL 短于 60s 登录超时导致卡死输入（细节以 `PROTOCOL.md` 为准） |
| `noClientGraceTicks` | `40` | 10–200 整数（20 ticks=1s） | 是（新连接） | 发出 Challenge 后等待兼容 `C2S_ClientHello` 的 tick 宽限；超时仍未见兼容 hello → 走无客户端路径发聊天指引。**用服务端 tick 调度，严禁 `Thread.sleep`** |
| `authTimeoutSeconds` | `60`（1.7.10-Forge 默认 `120`） | 10–600 整数 | 是（新会话） | 从进入 Play/开始未认证锁定时起算的认证总时限；到期踢出（`ERR_IDLE_TIMEOUT` 26，本地化超时文案）并清内存；已开始的计时不因 reload 追溯 |
| `minSubmitIntervalMs` | `750` | 0–10000 整数 | 是（下一次提交） | 同一玩家两次**认证提交**（GUI AuthSubmit 或聊天 `/login`/`/register` 命令）的最小间隔；间隔内返回 `ERR_RATE_LIMITED` 11（本地化提示可重试毫秒）；首次提交不受限（以进入未认证时刻为基准，开局立即提交允许）。**lead 最终决策：默认 750ms** |
| `maxInFlightPerPlayer` | `1` | v1 仅接受 `1`；其它值→WARN + 回退 `1` | 固定 | 同一玩家同一时刻最多 1 个在途异步校验任务；并发重复提交返回 `ERR_REQUEST_IN_FLIGHT` 12；锁在完成/异常/断线时释放 |
| `maxInboundMessageBytes` | `4096` | 512–4096 整数（协议硬上限 4096；实际限制 = `min(4096, 配置值)`；其它值→WARN+回退 4096） | 是（新入站帧） | 入站协议帧长度上限（`PROTOCOL.md` 为准）；超限丢弃/拒绝（`ERR_BAD_REQUEST` 18/`ERR_PROTOCOL_VIOLATION` 31），不得按字段继续读取；出站帧由实现保证不超协议上限 |
| `maxUsernameBytes` | `48` | 16–48 整数（协议硬上限 48；建议仅收紧；其它值→WARN+回退 48） | 是 | 密文内/协议校验用户名 UTF-8 字节上限；MC 玩家名实际 ≤16 字符（32 字节上限内）；与 `SCHEMA.md` 用户名规则共同生效 |
| `guiReopenCooldownMs` | `1000` | 0–10000 整数 | 是 | `/login gui`、`/unilogin gui`、C2S ModeSwitch(GUI) 的服务端节流；间隔内重复请求只回应本地化冷却提示（或忽略），不发 OpenGui |
| `chatReminderIntervalSeconds` | `10` | 0–300 整数；**0 = 仅禁用“重复提醒”**（首次聊天指引以及 GUI→CHAT 切换后的 `guide.chatMode` **始终立即发送**；勘误 E-003 / CONTRACT §12） | 是 | 聊天模式（含无客户端/降级）下每隔 N 秒**重发**一次聊天指引；首次指引始终发送；仅对未认证玩家、在聊天模式时发送；不刷屏无客户端玩家（超时前最多每 N 秒一次）；每玩家一个调度器任务，断线取消 |

- 协议消息类型、判别字节、公共头、字段布局、nonce 生命周期、AAD、超时/未知帧处理全部以 `PROTOCOL.md` 为准；本文件不重复定义。`maxInFlightPerPlayer` 固定为 1（配置其他值 WARN 并回退 1）；`maxInboundMessageBytes` 与 `maxUsernameBytes` 不得高于协议硬上限（4096/48），超出即回退默认，确保线缆兼容。

### 2.3 `threads.*` 与 `logging.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `authPoolSize` | `0`（自动） | 0 或 1–32；0 → `max(2, min(8, availableProcessors / 2))` | 重启 | 认证工作线程池（BCrypt 慢哈希、数据库读、信封解密后的校验逻辑等）；daemon 线程，名 `UniLogin-Auth-<n>` |
| `authQueueCapacity` | `256` | 16–4096 | 重启 | 有界 `ArrayBlockingQueue`；满 → 立即拒绝为 `ERR_SERVER_BUSY` 13（记 WARN 限频），**绝不 CallerRuns、绝不无界队列** |
| `cryptoPoolSize` | `0`（自动） | 0 或 1–16；0 → `max(2, min(4, availableProcessors / 4))` | 重启 | RSA 密钥生成/交换、AES 加解密等纯 CPU 密码学工作；daemon `UniLogin-Crypto-<n>` |
| `cryptoQueueCapacity` | `128` | 8–2048 | 重启 | crypto 有界队列；满 → 本次 Challenge/AuthSubmit 以 `ERR_SERVER_BUSY` 13 失败（Fail-Closed；不得放行） |

- 详细线程模型见 §11。`logging.debug=false`：默认只记 INFO 级别关键运维事件。true 时允许记录消息类型/长度/结果码/耗时等**非敏感元数据**；任何情况下都不得记录明文密码、预哈希、哈希串、盐、nonce、RSA 私钥、AES 密钥/IV、密文原文、完整挑战载荷、会话凭据、数据库连接密码。

### 2.4 `security.password.*` 与 `security.hash.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `minLength` | `6` | 6–64 整数；且 ≤ `maxLength`；非法成对回退 6/64 | 是 | 密码最小长度（按 Java `String.length()`；白名单使字符均为 ASCII，长度=字节数）。**不得低于 6** |
| `maxLength` | `64` | 6–128 整数；且 ≥ `minLength` | 是 | 密码最大长度（可配到 128；预哈希保证无 72 字节截断） |
| `whitelistRegex` | `"^[A-Za-z0-9_.\\-!@#%^&*+=?]+$"` | §1.3 校验；**生效 = 硬安全集 ∩ 正则**（仅可收紧；正则可拒绝部分硬安全字符，但不得放行任何硬安全集外字符） | 是 | 允许字符白名单；禁止静默 trim/归一化/替换；配置只可收紧。硬禁用：引号 `` " ' ` ``、`\`、`/`、空白与控制字符 0x00–0x1F/0x7F、`§`、`()[]{}<>|;:,$~`、非 ASCII/全角/Emoji/零宽。默认字符集：`A-Z a-z 0-9 _ . - ! @ # % ^ & * + = ?`（共 75 字符：52 字母 + 10 数字 + 13 符号；默认正则等价全部 75 字符） |
| `forbidUsername` | `true` | bool | 是 | 新密码 `equalsIgnoreCase(username)`（canonical 用户名）→ `ERR_PASSWORD_EQUALS_USERNAME` 7；适用注册/改密/管理员设密；不适用于登录（登录只比对哈希） |
| `weakPasswordBlacklist` | 上节 26 项 | 字符串数组；每项按小写、必须全部字符属于当前白名单（否则该条忽略+WARN）；≤256 项；每项 ≤128 字符 | 是 | 新密码小写后精确匹配 → `ERR_PASSWORD_WEAK` 8；空数组=禁用黑名单 |
| `hash.algorithm` | `"bcrypt-sha256"` | v1 仅接受该值；其它→WARN+回退 | 是 | 新哈希算法；验证严格按存储串自身前缀，不做算法猜测；预留 SPI 不等于可配置 |
| `hash.prehash` | `"sha256"` | v1 仅接受该值 | 是 | 预哈希固定 `Base64(SHA-256(UTF-8(password)))`（44 字节 ASCII） |
| `hash.bcryptCost` | `12` | 10–14 整数 | 是 | 新哈希/自动升级目标 cost；验证始终读取存储串自身 cost；cost 过大（>14）拒绝 |
| `hash.autoUpgrade` | `true` | bool | 是 | 登录成功且存储 cost < 当前 `bcryptCost` 时同事务重哈希升级（不降级、不改算法）；改密/设密也按当前 cost |

**密码策略执行（新密码，注册/改密/管理员 register/changepassword/首次设密共用）：**

1. 不 trim、不折叠、不归一化；输入原样（`char[]`/UTF-8 字节）进入校验；来自协议时密码长度上限 128 字节且必须非空（协议字段长度 0 也按过短处理）。
2. 长度：`length < minLength` → `ERR_PASSWORD_TOO_SHORT` 4；`length > maxLength` → `ERR_PASSWORD_TOO_LONG` 5。
3. 字符：白名单 `matcher.matches()` 不通过 → `ERR_PASSWORD_CHARSET` 6（含非 ASCII、空白、禁用符号）。
4. 用户名相同（注册时用玩家名；管理员代注册用目标名；改密用账号 canonical 名）→ `ERR_PASSWORD_EQUALS_USERNAME` 7。
5. 黑名单（小写精确）→ `ERR_PASSWORD_WEAK` 8。
6. 注册还需两次输入一致 → `ERR_CONFIRM_MISMATCH` 9（服务端 v1 协议不发送该码，见 `PROTOCOL.md`；聊天 `/register` 由服务端直接返回；GUI 本地校验）。
7. 全部失败均不计数入封禁；不落任何日志原文；按 `PROTOCOL.md` 的校验顺序/消息映射执行（若顺序与本表有出入以 PROTOCOL 为准，但集合与错误码必须一致）。
8. **Lead 最终裁定（与 PROTOCOL 同步）**：**LOGIN 完全不做当前密码策略校验**（不校验 min/max 长度、不校验白名单、不校验等于用户名/弱口令黑名单），只按存储哈希验证——既有密码不因 `minLength`/`maxLength`/`whitelistRegex`/黑名单收紧而失效；策略校验只用于 REGISTER、首次设密、玩家改密、管理员 register/changepassword。登录路径的空密码（`passwordLen=0`）按哈希校验失败处理为 `ERR_INVALID_PASSWORD(1)` 并计失败（不返回策略码 4）；`passwordLen>128`、UTF-8 非法或帧长度不自洽由明文结构校验拒绝为 `ERR_BAD_REQUEST(18)`（不进入策略/哈希判定）；均不得 trim。

**BCrypt-SHA256 规范与 KAT（实测，跨实现一致）：**

- prehash：`Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(password.getBytes(UTF_8)))` → 44 字符 ASCII（含 `=` 填充）；作为 BCrypt 的“口令字节”（不追加/不删除字节；实现交给 jBCrypt 等库时按库约定传入该 44 字节）。
- 盐：每账号 16 字节 `SecureRandom`；BCrypt 标准 base64 编码 22 字符（bcrypt 字母表 `./A-Za-z0-9`）。
- 输出：标准 BCrypt 23 字节 → 31 字符（cost 12；cost 10–14 由存储串自身携带）。
- 存储串（80 字符）：`$unilogin$bcrypt-sha256$<2位cost>$<22字符盐><31字符hash>`。示例 KAT：password=`TestPass_123!@#`；prehash=`k9ELbt+gKAoi12aKP3q+xKB2EKStajFhkSepP29T1I4=`；salt16 raw hex=`556e694c6f67696e53616c7430313621`；bcrypt salt22=`TU3nRE7lYU3RWUvyKBC0GO`；cost=`12`；**规范存储串**：
  `$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.`
  （已由 jBCrypt 0.4 / Spring Security Crypto 5.8.12 / at.favre bcrypt 0.10.2 交叉验证；验证实现必须能验证该串，且用相同 prehash/salt/cost 重算的 31 字符 hash 逐字符一致。）
- 验证：校验前缀与总长 80、cost 为两位 10–14、body 53 字符均属 bcrypt 字母表；取 `$2a$<cost>$` + body 交给 2a 兼容 BCrypt 实现校验（jBCrypt/Spring 等对 2a 的 NUL 约定由库处理；跨库测试以本 KAT 为准）。**不得**把存储串直接交给只接受 `$2a$` 前缀的库；**不得**接受未知前缀/损坏串后放行；损坏→验证失败并按 Fail-Closed（不崩溃；ERROR 限频；该账号不能登录，管理员可重置）。
- 自动升级：验证成功后若 `autoUpgrade && storedCost < bcryptCost` → 用当前规则重算（新随机盐）并在成功事务内更新 `password_hash`、`password_updated_at`；若并发改密导致行哈希变化 → 事务内复核失败，不放行并回退（见 SCHEMA §5.3）。
- 1.6.4/Java 8–25：纯 Java BCrypt（无 JNI）；`MessageDigest`、`SecureRandom` 均由 JDK 提供；旧 Java 8 无无限强度策略也不受影响（仅 AES-128/SHA-256/RSA-2048；见 PROTOCOL）。

### 2.5 `auth.*` 与 `lan.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `auth.enableInOnlineMode` | `false` | bool | 是 | `online-mode=true` 时默认整体休眠（不拦截、不挑战、所有在线玩家 API 状态 `EXEMPT`）。true → 强制启用认证；此时能进入 Play 的玩家均已通过 Mojang 验证 → 视为强可信正版（`PREMIUM_VERIFIED`；`strongPremium=true`）。**不要**在 online-mode 下用离线 UUID 逻辑（不存在离线到达） |
| `auth.maxFailuresPerConnection` | `3` | 1–20 整数 | 是（新 episode 生效；当前剩余不回溯补满） | 每连接 episode 初始 `remainingAttempts`；每次 `ERR_INVALID_PASSWORD` 递减。减到 0 且未触发封禁 → 先发 `AuthResult(ERR_INVALID_PASSWORD=1, remainingAttempts=0)` 再发 `KICK(ERR_TOO_MANY_ATTEMPTS=25, banRemainingMs=0)` 并断开（`ERR_TOO_MANY_ATTEMPTS` 25 只作 Kick reason，不作 AuthResult code）；若同时触发账号/IP 封禁 → `AuthResult(23/24, banRemainingMs)` 后 `KICK(同码)` 优先。`ERR_RATE_LIMITED`/`ERR_REQUEST_IN_FLIGHT`/策略类错误不扣减 `remainingAttempts`。该计数在连接内存、断线重置；账号/IP 累计计数照常入库 |
| `lan.authEnabled` | `false` | bool | 是 | **单人世界永远跳过**（不启用认证、不锁、API 返回 `EXEMPT`）。集成服务器（LAN/对局域网开放）默认**整体关闭认证**（true 才启用）。注意：集成服务器上 `online-mode` 通常 false 且无真实身份；开启认证后按离线密码流程（1.7.10+ 可用离线 UUID；房主按 `hostBypass`） |
| `lan.hostBypass` | `true` | bool | 是 | 仅 `lan.authEnabled=true` 时生效：true → 房主（集成服务器的本地玩家档案/主机玩家）免认证并置 `EXEMPT`；false → 房主也需按离线流程认证。非房主玩家仍按常规密码/注册/IP 会话流程 |

- online-mode 休眠与单机跳过是“整体不启用”：不做防顶号拦截、不做未登录锁定、不写 `pending_restore`、不派发认证事件；`UniLoginAPI.isAuthenticated*` 对在线玩家返回 true（状态 `EXEMPT`）、`getAuthState` 返回 `EXEMPT`、`getAuthSource` 返回账号来源或 `UNKNOWN`。
- LAN `authEnabled=true` 且 `hostBypass=true` 时房主为 `EXEMPT`（非 `AUTHENTICATED`）；其余玩家正常受保护；LAN 模式下无客户端同样走聊天指引。

### 2.6 `premium.*`（TrueUUID 软集成 / 三类策略 / 冲突 / 迁移）

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `premium.policy` | `"PREMIUM_AUTO_PASS"` | `PREMIUM_AUTO_PASS` / `PREMIUM_OPTIONAL` / `REQUIRE_ALL` | 是（新认证决策） | 仅对**本次强可信**（或启发式可信）的 `PREMIUM_VERIFIED` 到达生效。语义见下表 |
| `premium.conflictPolicy` | `"DENY_CONFLICT"` | `DENY_CONFLICT` / `REQUIRE_MIGRATION` | 是 | 离线先注册（`OFFLINE`，`uuid IS NULL`）→ 非离线 UUID 正版后续进服时的策略，见 SCHEMA §3.4 |
| `premium.trustNonOfflineUuidAsPremium` | `false` | bool | 是 | 默认 false：**非离线 UUID 本身绝不等于正版可信**。true 时必须同时满足：UUID 非空、非离线派生、`version()==4`、且（`requireSignedTextures` 时）Mojang 签名 `textures` 校验通过 → 才可作启发式 `PREMIUM_VERIFIED`；否则仍为 `UNKNOWN`（必须密码） |
| `premium.requireSignedTextures` | `false` | bool | 是 | 仅 `trustNonOfflineUuidAsPremium=true` 时有意义：要求 `GameProfile` 含 `textures` 属性且使用 Mojang Yggdrasil 公钥验证其签名（value base64 JSON + signature）；分支无法验证 → 按不通过（Fail-Closed，不启发式放行） |
| `premium.trueuuid.enabled` | `true` | bool | 是 | 允许反射软集成 TrueUUID（1.7.10+ 检测到类才生效；1.6.4 始终不适用；1.7.10 上游无 TrueUUID 构建 → 由 SPI 适配器替代，不虚构依赖） |
| `premium.migration.pendingTtlMinutes` | `30` | 1–1440 整数 | 是 | 内存 pending 迁移（冲突时记录的正版 UUID）有效期；最多 1024 条（淘汰最旧）；不落库，重启丢失，可用 `binduuid` 显式完成 |

**`premium.policy` 决策表（仅用于 `strong==true` 的已绑定/自动建号 `PREMIUM_VERIFIED` 到达；`UNKNOWN`/`OFFLINE` 永远走密码）：**

| Policy | `password_hash IS NULL` | `password_hash IS NOT NULL` | 说明 |
| :--- | :--- | :--- | :--- |
| `PREMIUM_AUTO_PASS`（默认） | 免密 `PREMIUM_AUTO` | **免密 `PREMIUM_AUTO`** | 强可信即免密；密码仍作为非强可信到达（如 `REQUIRE_ALL` 切换后或离线路由）时的回退凭据保存 |
| `PREMIUM_OPTIONAL` | 免密 `PREMIUM_AUTO` | **必须密码 `PASSWORD`** | “正版默认免密、可选主动绑密”：正版玩家可主动设密——密码为空时可在**已认证状态**执行 `/register <新密码> <确认>` 可选绑密（见 §6.1；不新建账号、不变更当前认证状态）；已绑密后亦可用 `/changepassword <旧> <新>`；设密后强可信到达也须密码 |
| `REQUIRE_ALL` | 进入**首次设密**流程（`/register` 设密）后才可 `AUTHENTICATED` | 必须密码 `PASSWORD` | 全员密码；保留正版 UUID/皮肤与来源 `PREMIUM_VERIFIED` |

- `PREMIUM_AUTO_PASS` 下 `password_hash IS NOT NULL` 的 `PREMIUM_VERIFIED` 若当前到达**非强可信**：不得免密；允许 `/login <password>` 校验已存密码（成功后保持 `PREMIUM_VERIFIED`；若 `auth_source='UNKNOWN'` 且本次强可信则升级为 `PREMIUM_VERIFIED`）。有无密码的强可信账号若当前非强可信：无可用凭据 → 拒绝 `ERR_IDENTITY_CONFLICT` 27（文案提示用正版客户端/联系管理员）。强可信 `UNKNOWN` 账号（非离线 UUID 曾被登记但未验证）→ 本次强可信则按上表（`password_hash` 必非 NULL，所以 `PREMIUM_AUTO_PASS` 可免密；`PREMIUM_OPTIONAL`/`REQUIRE_ALL` 需密码），成功时升级 `PREMIUM_VERIFIED`。
- 正版自动建号（`strong==true` 且无任何既有账号）：见 SCHEMA §3.3.2；`register_ip` 记生效 IP；`password_hash=NULL`；触发 `UniLoginRegisterEvent(PREMIUM_AUTO_PROVISION)`；若策略立即放行则随后 `UniLoginAuthSuccessEvent(PREMIUM_AUTO)`。
- 正版已绑定 + 离线/未验证同名到达（大小写变体）：连接/认证直接拒绝（`ERR_IDENTITY_CONFLICT` 27，文案 `unilogin.kick.premiumBoundOffline`），**不进密码校验、不计失败、不覆盖 UUID、不踢在线合法玩家**；审计 `IDENTITY_CONFLICT`。
- 正版改名（强可信、uuid 命中、名字不同）：新名未被占用则改 `username_canonical/username_lower/offline_uuid`、清 IP 会话、`session_epoch+1`、审计 `PREMIUM_RENAME`；新名被任意其他账号占用 → 拒绝 `ERR_IDENTITY_CONFLICT`；非强可信的“改名” → 拒绝。
- 操作人（OP）指引：`/unilogin binduuid <player> <uuid>`（显式绑定 → `PREMIUM_VERIFIED`，保留密码、吊销会话）、`/unilogin migrate <player>`（消费 pending 迁移；见 §6）。

**TrueUUID 软集成（事实与边界）：**

- 上游：<https://github.com/YuWan-030/TrueUUID>（LGPL-3.0）；已发布 1.20.1 Forge/Fabric/NeoForge 适配（1.3.0；Forge 47.4.10）；**legacy 分支只到 1.12.2，无 1.7.10 构建**——不得声称或依赖 1.7.10 的 TrueUUID jar。1.7.10（及无 TrueUUID 的版本）通过 `API.md` §8 的 `PremiumVerifier` SPI 由兼容 Mod 提供强可信信号。
- 反射软集成（无编译依赖、无硬依赖；`premium.trueuuid.enabled=true` 且 1.7.10+）：尝试加载 `cn.alini.trueuuid.api.TrueuuidApi`，调用 `getStatus(player)`（优先，`ServerPlayer`）或 `getStatus(UUID)`（用户名已解析的离线/在线 UUID）；返回枚举 `AccountStatus{PREMIUM_VERIFIED, ONLINE_MODE, OFFLINE_FALLBACK, UNKNOWN}`，调用 `isPremium()`：`PREMIUM_VERIFIED`/`ONLINE_MODE` → 强可信；`OFFLINE_FALLBACK` → 非强可信（按离线/未验证到达处理，不得当正版）；`UNKNOWN`/反射异常/类不存在 → 无信号（DEBUG 一次，不阻断）。任何反射调用必须在认证工作线程或主线程的安全点进行，**不得**在 `Login` 阶段干预/覆盖 TrueUUID 的握手或其最终 `GameProfile`；始终读取 Play 阶段最终生效的 `GameProfile.getId()` 与 `getProperties()`，认证全程不重建/清空 `properties`（保留皮肤）。
- 1.6.4 无 UUID/无 TrueUUID；`premium.policy`、`trustNonOfflineUuidAsPremium`、`binduuid`/`migrate` 均不适用。

### 2.7 `registration.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `allowRegistration` | `true` | bool | 是 | false → 禁止一切**玩家侧新密码创建**：`/register`（自注册、首次设密、可选绑密）与 GUI 注册/首次设密请求返回 `ERR_REGISTER_DISABLED` 21；管理员代设密通道 `/unilogin register`、`/unilogin changepassword` 不受此开关限制（仍按密码策略）。进入阶段：无账号且不可注册 → vanilla disconnect（`unilogin.kick.registerDisabled`）；已存在 `PREMIUM_VERIFIED`+`password_hash NULL` 且 `REQUIRE_ALL`（需首次设密）→ 同样在进入阶段 vanilla disconnect（`unilogin.kick.registerDisabled`，管理员用 `/unilogin changepassword <player> <新密码>` 设密后即可登录）；`PREMIUM_VERIFIED` 自动建号不属于玩家注册，`PREMIUM_AUTO_PASS`/`PREMIUM_OPTIONAL` 下仍自动建号并免密。默认 true |
| `autoLoginOnRegister` | `true` | bool | 是 | 自注册成功即认证（`PASSWORD`，注册事件后 AuthSuccess）；false → 仍需 `/login`。管理员代注册/正版自动建号不受此键影响（管理员代注册不自动登录） |
| `maxAccountsPerIp` | `3` | 0–1000 整数；0=不限 | 是（下一次注册） | 单 IP 自注册账号上限。统计：`register_ip=生效 IP AND auth_source IN ('OFFLINE','UNKNOWN')`（不含正版自动建号、不含管理员代注册 `"ADMIN"`）。仅当生效 IP 可确认真实（§3.7）时执行；未确认真实/回环 → 不限制（WARN 一次）。并发由 SCHEMA §7.1 注册门闩/写队列串行保证；达到上限 → `ERR_REGISTER_IP_LIMIT` 22 |
| `ipWhitelist` | `[]` | IP 或 CIDR 字符串数组（IPv4/IPv6；`10.0.0.0/8` 等）；非法项忽略+WARN；≤1024 项 | 是 | 生效 IP 命中任一项 → **绕过** `maxAccountsPerIp`（不影响其他规则/封禁）。CIDR 主机位按掩码匹配；仅解析数字 IP，不做 DNS。未确认真实 IP 时无意义（本就跳过限额） |

### 2.8 `bans.*`、`session.*`、`proxy.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `bans.account.enabled` | `true` | bool | 是 | 账号维度临时封禁（按窗口/阈值/时长）；关闭后账号失败计数不再累计/封禁，账号临时封禁检查跳过（**推荐保持开启**） |
| `bans.account.threshold` | `5` | 1–100 整数 | 是（新失败按新阈值） | 窗口内累计密码失败达到即封禁（`ban_until=now+banSeconds`） |
| `bans.account.windowSeconds` | `600` | 60–86400 整数 | 是 | 滑动窗口起点 `first_fail_time`；`now - first_fail_time > window` 时下一次失败从 1 重新开始 |
| `bans.account.banSeconds` | `900` | 1–604800 整数 | 是 | 封禁时长；到期后自动解除（惰性）；封禁期间连接接入阶段直接拒绝并展示剩余时间 |
| `bans.ip.enabled` | `false` | bool | 是 | IP 维度失败封禁；**默认关闭防 NAT 误伤**；仅当生效 IP 可确认真实且（若经代理）`proxy.allowIpBan=true` 时生效；回环/未确认真实 IP 永不生效 |
| `bans.ip.threshold` | `10` | 1–1000 整数 | 是 | 同上；计数来源：`ERR_INVALID_PASSWORD` 与 `ERR_NOT_REGISTERED`（未知用户名） |
| `bans.ip.windowSeconds` | `600` | 60–86400 整数 | 是 | 同上 |
| `bans.ip.banSeconds` | `900` | 1–604800 整数 | 是 | 同上；触发当次返回 `ERR_IP_TEMP_BANNED` 24 + 剩余毫秒并踢出 |
| `session.ipSession.enabled` | `false` | bool | 是 | 服务端托管 IP 会话（同 IP 断线重连免密）；**默认关闭**；开启后才可能签发（规则见 §4.5） |
| `session.ipSession.ttlSeconds` | `1800` | 60–86400 整数 | 是（新签发） | 会话有效期 30 分钟；签发时写入 `session_expire_time=now+ttl*1000`；已签发的不因 reload 延长/缩短 |
| `proxy.mode` | `"NONE"` | `NONE` / `BUNGEE` / `VELOCITY` | 是（新连接） | 真实 IP 来源；`NONE`=只用 socket 对端地址，绝不读取 `X-Forwarded-For` 或任何客户端自报 IP 字段。`BUNGEE`/`VELOCITY` 为可选实现能力（首版可选）：未实现该模式的分支遇到非 `NONE` 值必须启动/重载时 ERROR 并**实际按 NONE 运行**（Fail-Closed，不启用任何 IP 功能） |
| `proxy.trustedProxies` | `[]` | IP/CIDR 字符串数组（同 `ipWhitelist` 规则）；仅当 socket 对端命中才可信任其转发信息 | 是（新连接） | 非空且合法才可作为可信代理；`mode!=NONE` 但列表为空 → 视为未配置 → 回退 NONE + ERROR。回环连接也必须在列表内才可能被当作代理（但默认 `allowIp*` 仍关） |
| `proxy.velocitySecret` | `""` | 字符串；`mode=VELOCITY` 必须非空且 ≥16 字符；不得入日志/审计 | 是（新连接） | Velocity modern forwarding 的 HMAC 密钥；空/太短 → VELOCITY 不可用 → 回退 NONE + ERROR |
| `proxy.allowIpSession` | `false` | bool | 是（新连接） | 显式允许“经可信代理确认真实 IP”的连接使用 IP 会话；默认 false（代理后一律不签发/不校验 IP 会话） |
| `proxy.allowIpBan` | `false` | bool | 是 | 显式允许经可信代理确认真实 IP 的连接参与 IP 封禁（计数+拒绝）；默认 false |
| `proxy.allowIpRegistrationLimit` | `false` | bool | 是 | 显式允许经可信代理确认真实 IP 的连接执行单 IP 注册限额；默认 false（不限制） |

- **生效 IP 判定（所有 IP 维度功能统一入口，§3.7）**；`registration.ipWhitelist`、`trustedProxies` 的 CIDR 解析用数值前缀比较（IPv4 与 IPv6 分别处理；IPv4-mapped 归一为 IPv4；拒绝带 zone id 的地址；非法即不匹配）。
- `bans.ip.*` 与 `session.*` 与 `registration.maxAccountsPerIp` 均**不适用**于 `register_ip="ADMIN"` 的管理员操作；回环/未确认连接上 IP 维度封禁、IP 注册限额、IP 会话全部禁用（不是仅警告后仍执行）。
- 全部 IP 维度键默认值取“防 NAT 误伤”：账号临时封禁开、IP 封禁关、IP 会话关、单 IP 注册 3（仅在可确认真实 IP 的直连下）。
- `/unilogin unban <player|ip>`：参数先按数字 IP 字面量解析（合法 IPv4/IPv6 → IP 解封，删除 `ip_bans` 行）；否则按 `username_lower` 解析账号（清 `failed_attempts/first_fail_time/ban_until`）。用户名不可能含 `.`/`:`，无歧义。

### 2.9 `protection.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `damageImmunity` | `true` | bool | 是 | 未认证期间免疫全部伤害（含环境/持续伤害、已点燃火焰清除）；实现下限见 §5.2 |
| `hungerLock` | `true` | bool | 是 | 锁定饥饿/饱食度（不消耗、不回血由伤害免疫兜底） |
| `oxygenLock` | `true` | bool | 是 | 锁定氧气/溺水计时 |
| `mobTargetImmunity` | `true` | bool | 是 | 未认证玩家不被怪物/敌对实体选为目标（清除既有 target） |
| `blindness.enabled` | `false` | bool | 是 | 可选的失明效果；仅由本 Mod 施加的效果在登录后移除，**不覆盖/不清除玩家原有药水效果**（必须记录施加前状态/只清自己加的） |
| `inventoryBackup.enabled` | `false` | bool | 是（新进入未认证的玩家；已存在 `pending_restore` 行始终按恢复流程处理） | “未登录暂存背包”——开启时：先把背包快照以 FULL 持久化写入 `pending_restore`，再清空在线背包；认证成功后替换恢复+强存+删行。**全分支（含 1.7.10-Forge/GTNH）默认 false**；1.7.10 GTNH 必须保持默认关闭，改用服务端容器与发包强拦截防丢档（任务书 §3.2/§6.1）。若实现无法无损序列化平台/模组扩展背包，保持关闭；开启后任何恢复/持久化失败按 Fail-Closed 处理并保留行（SCHEMA §9） |
| `safeSpawn.enabled` | `false` | bool | 是（新进入未认证的玩家） | 临时安全出生点：未认证期间将玩家移到安全点并锚定；原位置/朝向写入 `pending_restore`（可无背包快照）；认证成功传送回原位置。默认 false；开启时先持久化行再传送 |

- 配置键只控制“额外/可选项”；核心未登录锁定（移动/交互/聊天/命令/容器/伤害免疫等）**没有关闭开关**，始终生效（仅 `online-mode` 休眠、单人跳过、LAN `authEnabled=false` 时整体不启用）。
- 以上布尔键关闭只表示不施加对应加密/额外措施，不解除核心锁定。

### 2.10 `ui.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `defaultUiMode` | `"GUI"` | `"GUI"` / `"CHAT"` | 是（新 Challenge） | 服务端建议的默认 UI 模式，随 `S2C Challenge` 下发。客户端若本地 `lastUiMode` 已记忆则按客户端记忆（协议允许）；否则用此默认。客户端未安装/协议不兼容 → 始终聊天 |

- UI 行为固定、不可配（见 §10）：GUI 模态/Esc 规则/防弹窗/切换按钮/无客户端降级；模式记忆只存 `uiMode`；`keybind` 默认 `NONE`；`/login gui` 与 `/unilogin gui` 永远可用（1.7.10+ 可点击按钮）；协议不兼容自动降级，不锁死客户端界面。

### 2.11 `commands.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `aliases.login` | `"l"` | 空串=禁用；否则 `^[a-z0-9_]{1,16}$` | 是（重新注册/移除命令；1.13+ 可重建调度器） | 短别名；`/l` |
| `aliases.register` | `"reg"` | 同上 | 是 | `/reg` |
| `aliases.changepassword` | `"cp"` | 同上 | 是 | `/cp` |
| `aliases.logout` | `""` | 同上 | 是 | 默认无别名 |
| `aliases.unregister` | `""` | 同上 | 是 | 默认无别名 |
| `aliases.unilogin` | `"ul"` | 同上 | 是 | `/ul` |
| `unregister.enabled` | `false` | bool | 是 | 开启 `/unregister <password>`（需已认证；验证密码后硬删除本人账号） |
| `changepassword.enabled` | `true` | bool | 是 | 玩家自助 `/changepassword <old> <new>` |
| `logout.enabled` | `true` | bool | 是 | 玩家 `/logout` |
| `adminOpLevel` | `4` | 0–4 整数 | 是 | 管理员命令的 OP 等级门槛（默认 4）；控制台/RCON 不受限；`/unilogin gui` 与玩家自助命令不走此门槛 |
| `preAuthWhitelist` | `[]` | 字符串数组；每项 `^[a-z0-9_.:-]{1,32}$`（小写根命令名，不带 `/`）；非法项忽略+WARN；≤128 项 | 是 | 未认证玩家额外放行的命令**根名**（精确匹配根，不含子命令语义；整条命令放行）。默认只放行 §6.1 内置白名单；非必要不要加（如 `/helpop`）。被放行命令本身的行为/权限由对应 Mod 负责 |
| `confirmTimeoutSeconds` | `60` | 10–600 整数 | 是（已挂起确认的到期按新值？不：按创建时存下的到期时刻） | `/unilogin purge` 二次确认的有效窗口 |
| `purge.minDays` | `1` | 1–36500 整数 | 是 | `/unilogin purge <days>` 最小天数；`days < minDays` → 本地错误 |

- 别名冲突/保留字规则（确定性）：根命令名固定 `login`、`register`、`logout`、`changepassword`、`unregister`、`unilogin`，不可被别名占用；`login` 的别名不得为 `"gui"`（保留子命令）；`unilogin` 的别名不得为 `"gui"`（`/unilogin gui` 例外入口；`/ul gui` 同样按别名展开为 `/unilogin gui`）。校验顺序：格式非法 → 该别名禁用 + WARN；与根名/保留字冲突 → 禁用 + WARN；同一个值被多个命令使用或与另一命令默认别名重复 → **所有使用该值的别名全部禁用** + WARN（不采用“先到先得”，避免配置顺序歧义）；空串 = 显式禁用，不算冲突。重载时旧别名命令注销、新别名注册（1.13+ 重建根节点内对应 literal；玩家输入已不存在的别名 → 原版未知命令）。
- 命令全表、参数、权限、校验顺序见 §6。

### 2.12 `audit.*`

| 键 | 默认 | 校验/取值 | reload | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| `enabled` | `true` | bool | 是（关闭后不再写入新记录；已有文件不动） | 生产必须保持 true；关闭仅用于明确豁免的测试环境（验收默认不得关闭） |
| `path` | `"logs/unilogin-audit.log"` | 相对服务端根目录的路径；禁止 `..` 越界；非法→默认 | 是（重开文件） | 独立审计文件；不与 `latest.log` 混写 |
| `rotation` | `"DAILY"` | `DAILY` / `SIZE` / `NONE` | 是 | 轮转模式：DAILY=UTC 日期变化时；SIZE=写入前检查超过上限；NONE=不轮转 |
| `maxFileSizeMb` | `20` | 1–1024 整数 | 是 | 仅 SIZE 模式：当前文件 ≥ 该值时先轮转再写 |
| `maxBackupFiles` | `30` | 0–1000 整数 | 是 | 保留的轮转历史文件数上限（0=不保留历史，仍轮转覆盖）；超出删最旧（按文件名时间戳/修改时间） |

### 2.13 `storage.*`（全部重启生效）

| 键 | 默认 | 校验/取值 | 说明 |
| :--- | :--- | :--- | :--- |
| `type` | `"SQLITE"` | `SQLITE` / `MYSQL` / `MARIADB` / `POSTGRESQL` / `H2` | 默认 SQLite；其它后端见 SCHEMA §4 |
| `tablePrefix` | `"unilogin_"` | `^[a-z][a-z0-9_]{0,15}$`；非法→默认 | 表/索引名前缀；写入 SQL 前仅接受该白名单；长度保证总名 ≤64 |
| `sqlite.file` | `"config/unilogin/unilogin.db"` | 非空路径；自动建目录 | SQLite 文件；主目录须本地磁盘（不支持网络盘/多进程）；WAL 等见 SCHEMA §8 |
| `sqlite.busyTimeoutMs` | `5000` | 1000–30000 整数 | `PRAGMA busy_timeout`（每连接） |
| `sqlite.synchronous` | `"NORMAL"` | `NORMAL` / `FULL` | 默认 NORMAL；`pending_restore` 写入始终临时 FULL；允许运维改为全局 FULL（更保守）但不推荐作为默认 |
| `sqlite.walAutocheckpointPages` | `1000` | 100–100000 整数 | `PRAGMA wal_autocheckpoint` |
| `h2.file` | `"config/unilogin/unilogin-h2"` | 非空路径 | H2 嵌入文件基名（URL `jdbc:h2:file:<abs path>`；**H2 2.1.214 锁定**，全部首批分支含 Java 8 的 1.7.10-Forge 统一；已在 Oracle JDK 8u503 实测 DDL/约束） |
| `jdbc.url` | `""` | 远程后端（MYSQL/MARIADB/POSTGRESQL）必填；空→存储不可用 Fail-Closed + ERROR | 完整 JDBC URL，例：`jdbc:mysql://127.0.0.1:3306/unilogin?useSSL=true&serverTimezone=UTC&characterEncoding=utf8`、`jdbc:mariadb://127.0.0.1:3306/unilogin?useSSL=true`、`jdbc:postgresql://127.0.0.1:5432/unilogin?sslmode=prefer`；日志/审计只记 `storage.type`，**绝不记 URL/用户名/密码** |
| `jdbc.username` | `""` | 远程后端必填非空 | 数据库用户 |
| `jdbc.password` | `""` | 字符串；禁止出现在任何日志/审计/异常消息/命令输出 | 数据库口令；生产建议环境隔离文件权限；不加密存储（由文件系统权限保护） |
| `pool.maximumPoolSize` | `8` | 2–32 整数 | 连接池最大连接数（SQLite：只读连接；写连接另计 1；H2 嵌入同） |
| `pool.minimumIdle` | `2` | 0–`maximumPoolSize` 整数 | 最小空闲 |
| `pool.connectionTimeoutMs` | `5000` | 1000–60000 整数 | 获取连接超时；超时→本次操作 Fail-Closed；不得无限等待 |
| `pool.idleTimeoutMs` | `600000` | 0 或 10000–3600000 | 空闲回收（0=不回收） |
| `pool.maxLifetimeMs` | `1800000` | ≥30000 且 ≥ idleTimeoutMs | 连接最大寿命（30min） |
| `pool.keepaliveMs` | `300000` | 0 或 30000–3600000 整数 | 连接池保活间隔（5min）；0=关闭保活（不推荐远程库） |
| `writeQueue.capacity` | `1024` | 64–65536 整数 | 单写队列容量（有界）；满/入队超时→`ERR_STORAGE_UNAVAILABLE` 28（认证写）或本地错误；不得阻塞主线程 |
| `writeQueue.offerTimeoutMs` | `2000` | 100–30000 整数 | 入队等待上限（由写线程外的调用者等待，不在主线程？写提交在认证工作线程/命令异步路径执行；主线程禁止调用写队列阻塞入队——管理员命令可同步等待≤该值？不：主线程只派发异步任务，结果回主线程） |
| `shutdownDrainTimeoutMs` | `10000` | 1000–60000 整数 | 停服排空等待上限（SCHEMA §8.2） |
| `maintenanceIntervalHours` | `24` | 1–168 整数 | 过期 `ip_bans` 清理等后台维护间隔 |
| `reconnect.initialDelayMs` | `1000` | 100–60000 整数 | 存储断连后重连退避初始值 |
| `reconnect.maxDelayMs` | `60000` | ≥initialDelayMs 且 ≤3600000 | 退避上限（指数 ×2） |

- 依赖基线（已核实/经批准）：**SQLite JDBC `org.xerial:sqlite-jdbc:3.46.1.3`**（JDBC class major 52/Java 8 可用；现代分支可用同版本或更新但须记录并实测；shade/relocate 防冲突）；**H2 `com.h2database:h2:2.1.214`（全部首批分支锁定，Java 8 兼容）**。其余远程驱动（参考，非契约版本锁定）：MySQL Connector/J 8.x（`com.mysql.cj.jdbc.Driver`）；MariaDB JDBC（`org.mariadb.jdbc.Driver`）；PostgreSQL JDBC（`org.postgresql.Driver`）；连接池语义按 HikariCP 配置映射（`maximumPoolSize/minimumIdle/connectionTimeout/idleTimeout/maxLifetime/keepaliveTime`）。版本最终以真实构建验证为准（见各分支 VERIFICATION）。
- 数据库后端切换/连接参数/表前缀更改必须重启（`/unilogin reload` 不改）；重启后如 schema 不兼容按 SCHEMA §4.6/§10 Fail-Closed。**不长期缓存密码哈希**：每次登录验证都回库读取当前行；仅可缓存在线玩家的非敏感会话状态（state/source/方法）。
- 远程共享库多服：所有写经行锁/gate 串行；IP 会话（若启用）与失败计数在库中共享（下一服务器可见）；在线会话内存不跨服共享；每台服务器独立 `pending_restore` 行以 `player_key` 唯一（同一玩家不应同时连两台服；防顶号仅在单服内存内生效，跨服需外部代理/网络约束——文档明示此限制）。

---

## 3. 运行时 IP、代理与生效 IP

**核心原则：绝不信任 `X-Forwarded-For`、玩家上报 IP、客户端字段或任何未经验证的转发头。** 只有以下两种来源可作为“生效 IP”：

1. **直连**：`proxy.mode=NONE`，取 socket 对端地址（规范化）；不读任何转发信息。
2. **可信代理转发**：`proxy.mode` 为 `BUNGEE` 或 `VELOCITY`，socket 对端 IP 属于 `proxy.trustedProxies`，且转发数据完整校验通过：
   - `BUNGEE`：仅在服务端支持并启用时，从 BungeeCord 旧式 `ip_forward` 握手数据中解析真实 IP/UUID/properties（握手 host 字段中的 NUL 分隔段，第 2 段为 IP）；校验其为合法数字 IP；任一步缺失/畸形/长度异常 → 放弃转发信息，生效 IP 回退 socket 对端并标记**未确认**（WARN 限频）。不得信任未经 NUL 结构的普通 host。
   - `VELOCITY`：仅支持并启用时，从 Velocity modern forwarding 的签名数据（`velocity:player_info`，含版本、地址、UUID、properties）读取真实 IP，并用 `velocitySecret` 做 HMAC-SHA256 校验；版本/签名/结构任一失败 → 回退 socket 对端 + 未确认（WARN）；`velocitySecret` 为空/过短或对端不在 `trustedProxies` → 不可用。
   - `BUNGEE`/`VELOCITY` 属首版可选能力：若分支未实现，启动/重载遇到该模式时记 ERROR，并**实际以 `NONE` 运行**（不读取转发信息、不启用任何 IP 功能），Fail-Closed。

**生效 IP 的“可确认真实”条件 `ipConfirmed`：**

- 直连：socket 对端**不是**回环（127.0.0.0/8、::1）且**不是** `trustedProxies` 中任一地址 → `ipConfirmed=true`。注意：若 socket 对端属于 `trustedProxies` 但当前 mode=NONE（或转发校验失败）→ `ipConfirmed=false`（不能把代理地址当玩家真实 IP）。
- 经可信代理且转发校验通过 → 生效 IP = 转发 IP；`ipConfirmed=true`，但**经由代理的 IP 功能默认关闭**，需按功能显式开启：`proxy.allowIpSession` / `proxy.allowIpBan` / `proxy.allowIpRegistrationLimit`（默认均 false）。
- 回环 socket（无论是否在 trustedProxies、无论是否直连）→ 永久 `ipConfirmed=false`，**不存在**允许回环 IP 功能的开关；WARN 一次（每个情形）。
- `ipConfirmed=false` 时：**禁用** IP 会话（不签发/不校验/视为无效）；**禁用** IP 临时封禁（不计数、不拒绝）；**跳过**单 IP 注册限额（视为不限；不计 `maxAccountsPerIp`）；仍记录生效 IP（原始 socket 地址，如 `127.0.0.1`）到 `register_ip`/`last_login_ip` 供审计/info；账号维度所有功能不变。启动/首次遇到时 WARN 一次（明确说明“检测到回环/未确认代理地址，IP 维度功能已禁用”）。
- IP 封禁/解封/注册限额/会话的“生效 IP”一律指上述最终值（转发成功时为转发 IP；否则 socket 对端）；`ip_bans.ip_address`/`session_ip` 只存生效 IP；管理员 `/unilogin unban <ip>` 按此值删除。

---

## 4. 认证运行时流程（与 SCHEMA §3、PROTOCOL 对应）

### 4.1 进入 Play 的前置检查（按序，Fail-Closed）

1. 若 `online-mode=true && !auth.enableInOnlineMode` → 休眠：不启用任何认证（玩家 `EXEMPT`），结束。
2. 若单人世界 /（集成服务器且 `lan.authEnabled=false`）→ 不启用（`EXEMPT`）。（LAN `authEnabled=true` 且 `hostBypass=true` 的房主 `EXEMPT`。）
3. 读取最终 `GameProfile`（`name`、`id`、`properties`；1.6.4 仅 name）。校验用户名合法性（§1.3 长度/控制字符）与 UUID 规范；非法 → 拒绝连接（本地化通用错误，Fail-Closed）。
4. **防顶号**：若同一 `username_lower`（大小写不敏感）或同一非离线 UUID 已有在线连接（任何认证状态）→ **拒绝新连接**（在底层接入/Play 前尽早，本地化 `unilogin.kick.alreadyOnline`；协议允许时用 `ERR_IDENTITY_CONFLICT`/`ERR_ALREADY_AUTHENTICATED` 类踢出）；**绝不踢出/覆盖已在线的合法玩家**。拒绝发生在任何账号写入/挑战之前。新连接若已在 Play 阶段被拒，由平台 disconnect 完成；不得先踢旧再放新。
5. 解析生效 IP（§3）与审计所需信息。
6. 读取账号（SCHEMA §3.3，含 `A_by_uuid`/`A_by_name`）与封禁状态：
   - 数据库不可用/异常 → 踢出 `ERR_STORAGE_UNAVAILABLE` 28（Fail-Closed；按 SCHEMA §10 进入重连退避）。
   - 账号 `ban_until > now` → 踢出 `ERR_ACCOUNT_TEMP_BANNED` 23，带 `banRemainingMs`；若 IP 启用且生效 IP 被封 → `ERR_IP_TEMP_BANNED` 24（账号优先）。封禁检查在 Challenge 之前完成，直接拒绝，不发挑战。
   - 解析结果：`EXEMPT`（online-mode 休眠/单人/LAN 关闭/房主豁免/非玩家）→ 不锁定；`ALLOW`（免密或 IP 会话满足）→ 进入成功提交；否则进入未认证锁定（下步）。
7. **未认证锁定**：按 §5 启动全维度保护，记录内存锚点（以 player key：1.7.10+ = 最终 GameProfile UUID；1.6.4 = `username_lower`；**不使用 `accounts.uuid`（离线账号恒 NULL）作 key**）；若启用 `inventoryBackup`/`safeSpawn` → 按 SCHEMA §9 先写 `pending_restore`（`player_key` = 上述 key；`account_id` = 已解析账号的 id，未注册则 NULL）。随后下发 Challenge（经 crypto 池；禁止阻塞主线程；失败 → `ERR_SERVER_BUSY`/`ERR_INTERNAL` 踢出）。
8. 启动计时：`authTimeoutSeconds` 计时、`noClientGraceTicks` 等待 ClientHello、聊天提醒任务；均用 tick/调度器，不 `Thread.sleep`。

### 4.2 解密/校验/提交与在线程间交接（摘要；线格式以 PROTOCOL 为准）

- IO/Netty 线程只做帧读取与限额校验，立即转交 `crypto` 池（RSA/AES）；解密成功后将明文身份、nonce、requestId、action、用户名（复核与连接名一致）交认证流程；nonce 消费/一次性/过期与重放由 PROTOCOL 定义的每连接状态原子判定。
- 主线程阶段：派发 `UniLoginPreAuthEvent`（见 API.md；失败可取消 → `ERR_PREAUTH_DENIED` 36，不计数）；读取/判定账号与策略；决定密码校验/注册/免密/IP 会话/冲突。
- `auth` 池：BCrypt 验证/生成、数据库读、待写入事务准备；写经单写队列。结果（成功/失败/封禁/账户不存在/冲突）回主线程执行状态切换与事件派发、发送 `AuthResult`。
- 任何一步失败/超时/任务被拒绝：未认证玩家保持锁定或直接踢出；**绝不**在未确认成功提交前放行；队列/线程池饱和 → `ERR_SERVER_BUSY` 13（或 `ERR_STORAGE_UNAVAILABLE` 28 对应写队列）；客户端的重复提交按 `ERR_REQUEST_IN_FLIGHT` 12 / `ERR_RATE_LIMITED` 11。
- 认证提交统一节流：同一玩家 key 的 `minSubmitIntervalMs=750` 冷却 + 在途 1 + `auth.maxFailuresPerConnection=3`；聊天命令与 GUI 提交共用同一在途锁/冷却（命令在主线程解析后异步执行，不得在命令回调里做慢哈希）。若当前无在途且距上次提交不足 750ms → `ERR_RATE_LIMITED` 11（本地化回复/结果带可重试毫秒，重试毫秒可取剩余冷却）；冷却首个提交免费（以玩家进入未认证并收到 Challenge 为起点；进入后 750ms 内立即提交允许——实现取 `lastSubmitAt=0` 初始）。
- 单次提交处理期间收到新提交 → `ERR_REQUEST_IN_FLIGHT` 12（不排队、不叠加）；在途锁必须 `finally` 释放，断线/踢出时取消/忽略结果，所有 per-player 内存（nonce、在途、锚点、计时、提醒）清理。

### 4.3 密码路径（含注册与首次设密）

- 解密成功且非冲突：读取账号；若 `/login` 对应不存在 → `ERR_NOT_REGISTERED` 2（IP 维度启用且 ipConfirmed 时计 IP 失败；账号维度不计数）；若账号存在且需密码：校验 `auth_source`/`strong` 规则（§2.6）→ 预哈希+BCrypt（auth 池）→ 失败：`ERR_INVALID_PASSWORD`（码 1）；按 SCHEMA §5.4 事务累计账号+IP 失败；若触发封禁 → `AuthResult(ERR_ACCOUNT_TEMP_BANNED 23 / ERR_IP_TEMP_BANNED 24, banRemainingMs)` 后 KICK 同码并踢出；否则若本连接 `remainingAttempts` 减到 0 → 先 `AuthResult(ERR_INVALID_PASSWORD 1, remainingAttempts=0)` 再 `KICK(ERR_TOO_MANY_ATTEMPTS 25)` 并踢出（不再发新 Challenge）；否则返回 1 并**轮换新 Challenge**（按 PROTOCOL 状态机：失败后发新 challenge 以便重试）。
- 成功：按 SCHEMA §5.3 写事务（含自动升级/迁移/改名/来源升级）；提交后主线程置 `AUTHENTICATED`、派发 `UniLoginAuthSuccessEvent`（method=`PASSWORD`，source 实际）、若含注册则先 `Register`；发 `AuthResult(OK, authMethod=PASSWORD)`（或按协议）；解除锁定、恢复状态。
- 注册（`/register` 或 GUI `action=REGISTER`）：校验策略（§2.4；仅新密码）→ 两次一致（仅聊天命令 `/register <pw> <confirm>` 由服务端校验；GUI 客户端本地校验两次一致；协议 `action=REGISTER` 明文只携带一个 password，服务端不保存也不校验确认字段）→ 冲突/已注册/用户名占用/注册禁用/IP 限额 → 事务插入（`OFFLINE` 或 `UNKNOWN`；1.6.4 无 UUID）→ `Register(SELF_REGISTER)` →（`autoLoginOnRegister`）`AuthSuccess(PASSWORD)`；随后成功结果。失败回滚，不建半成品账号；失败码：`ERR_ALREADY_REGISTERED` 3、`ERR_REGISTER_DISABLED` 21、`ERR_REGISTER_IP_LIMIT` 22、策略码、`ERR_IDENTITY_CONFLICT` 27（同名冲突）、`ERR_STORAGE_UNAVAILABLE` 28、`ERR_INTERNAL` 33。
- `PREMIUM_VERIFIED` 且 `password_hash IS NULL` 在 `REQUIRE_ALL` 下：进入首次设密；客户端/服务端应发注册界面（`/register` 或 GUI 注册）；成功后 `UPDATE password_hash`（不新建行）、`AuthSuccess(PASSWORD)`；不触发 `Register`。
- 任何密码错误都不得改变「已认证」状态（未认证）；已认证玩家的命令不再走登录校验。

### 4.4 免密路径 / 强制放行

- `PREMIUM_AUTO`：强可信且 policy 允许（§2.6）；成功事务更新 `last_login_*`、清账号失败计数、`session_epoch+1`、**清空 IP 会话**（仅 PASSWORD+OFFLINE 才签发）；置 `AUTHENTICATED`、`AuthSuccess(PREMIUM_AUTO)`。
- `IP_SESSION`：仅当 `session.ipSession.enabled=true`、账号 `auth_source='OFFLINE'`、本次到达为离线/未验证且按 §3.3-1 命中 `OFFLINE` 账号（不是已绑定正版账号的离线撞车）、生效 IP `ipConfirmed=true` 且（若经代理）`proxy.allowIpSession=true`、`session_expire_time > now`、`session_ip` 等于本次生效 IP、账号未在封禁期、且之前成功认证后未发生 `/logout`/改密/封禁/管理员重置/正版改名（这些均已清空 session 或 epoch+1；校验以 DB 当前字段为准）→ **无需密码**，方法 `IP_SESSION`：按 SCHEMA §5.3 成功字段更新（`last_login_*`、清账号失败计数、`session_expire_time=now+ttl`（续期，若允许：每次 IP 会话成功可续期到 now+ttl；`session_ip` 保持生效 IP；`session_epoch+1`））；**不适用于 UNKNOWN / PREMIUM_VERIFIED**。若 IP 不同/过期/字段不匹配 → 当作无会话，按正常密码流程（不报错）。
- `FORCE_LOGIN`：仅管理员 `/unilogin forcelogin <player>`，目标在线且未认证/认证中、未封禁；先 PreAuth（可取消）；成功：成功字段更新（清账号失败计数、`last_login_*`、session_epoch+1、**不签发 IP 会话**（非 PASSWORD）→ 清空）；`AuthSuccess(FORCE_LOGIN)`；审计。不得绕过封禁/身份冲突/存储失败。
- 免密/会话/强制放行的成功都只能发生在：账号解析无冲突、未封禁、存储可写并已提交；否则 Fail-Closed。

### 4.5 IP 会话规则（定稿，与 SCHEMA §5.3 一致）

- **默认关闭**（`session.ipSession.enabled=false`）。开启后：TTL 默认 1800s；**仅对 `auth_source='OFFLINE'` 且本次成功方式为 `PASSWORD`（含自注册自动登录、`REQUIRE_MIGRATION` 旧密码迁移成功）签发**；`PREMIUM_VERIFIED` 的任何成功方式（含 PASSWORD）**不签发**；`UNKNOWN` 永不签发；`PREMIUM_AUTO`/`IP_SESSION`/`FORCE_LOGIN` 不签发；签发时还要求 `ipConfirmed=true`（且经代理时 `proxy.allowIpSession=true`）。
- 使用条件（全部满足）：`session.ipSession.enabled=true`；账号 `OFFLINE`；本次为离线到达并命中该账号；`session_ip == 生效 IP` 且 `ipConfirmed=true`（代理时 `allowIpSession=true`）；`session_expire_time > now`；账号 `ban_until <= now`；无 `/logout`/改密/封禁/管理员重置/改名发生（其已清空会话或使校验失败）。
- 成功续期：`session_expire_time = now + ttl*1000`；`last_login_*` 更新；账号失败计数清零；`session_epoch+1`；**不**延长超过 TTL，不改变 `session_ip`。不同 IP/过期/未开启/UNKNOWN/已绑定正版账号 → 不使用会话，回退密码流程。
- 撤销（立即生效）：`/logout`；本人/管理员改密；触发账号封禁（累计失败达阈值时清空会话）；管理员重置/注销/踢出（unregister、admin changepw kick）；正版改名；管理员 `binduuid`/`migrate`；`/unilogin forcelogin`（非 PASSWORD 成功也会清空）。实现方式：清空 `session_ip/session_expire_time` + `session_epoch+1` 并（如在线）更新内存会话；撤销后旧会话不可再使用。
- 客户端零凭证：会话状态仅服务端库中；不向客户端发送任何会话 token；客户端不持久化任何东西（`client.json` 只有 uiMode/keybind）。
- 回环/未确认代理：永不签发/校验；WARN 一次。IP 变化：`session_ip` 等值比较失败 → 失效（无需额外操作）。

---

## 5. 未登录状态全维度保护（核心，无关闭开关）

**总则：所有未认证玩家（无论是否已注册）一进入 Play（或注册后仍未满足放行）即处于受限态；FakePlayer 与所有非玩家实体无条件豁免。** 以下为行为下限；平台实现可用事件、网络包拦截、tick 校验或 Mixin 组合，但必须达到同样效果并在 `VERIFICATION.md` 给出证据/边界。

### 5.1 状态与生命周期

- 状态机：`UNAUTHENTICATED`（锁定，含等待 Challenge/提交/注册/恢复）→（提交进入异步校验）`AUTHENTICATING` → 成功 `AUTHENTICATED`（解除所有锁定并恢复）或失败回 `UNAUTHENTICATED`；`EXEMPT` 跳过。断线/踢出：取消计时/提醒、清 nonce/在途锁/锚点/缓存；不持 `EntityPlayer` 引用。
- 已认证后再 `/logout` → 立即重新进入 `UNAUTHENTICATED`（重新锁定；保留原位置锚点=当前位置；若启用恢复机制，按新进入未认证处理：**注意**若不希望 `/logout` 触发背包暂存/传送，`/logout` 时是否建立 pending_restore/safeSpawn？定稿：`/logout` 立即原地重新锁定，**不**执行 `inventoryBackup`/`safeSpawn` 的暂存/传送（避免背包反复清空与物品风险）；锚点=当前位置；`inventoryBackup` 仅对“进服初始未认证”流程生效。RUNTIME 以此为准）。`/logout` 后需重新 `/login`（可用 IP 会话已撤销）。
- 关闭 `protection.*` 任何可选项不解除核心锁定；`online-mode` 休眠/单人/LAN 关闭时整体不启用。

### 5.2 保护维度清单（必须实现；括号内为备注/平台边界）

1. **移动/位置/防浮空**：禁止移动、跳跃、骑乘、主动传送（含末影珍珠、紫颂果、传送门、命令/模组主动传送、载具）；取消所有玩家发起的传送，仅允许服务端内部拉回/恢复（内部标记放行）；偏离锚点立即拉回（每 tick 校验位置/速度并清零 motion；1.7.10 无 `PlayerMoveEvent` → 用 `PlayerTickEvent`/`LivingUpdateEvent` + 位置校验/网络包拦截；1.20.1 可用 `PlayerTickEvent` + 移动包拦截/位置校验；不得只依赖单一事件）；持续清零/抑制 `fallingTickCount`/`fallDistance` 等浮空累积，防 `allow-flight=false` 误踢；保存原飞行权限/状态/速度并在登录后无损恢复；重生/换维/登录后重新施加锁定；**禁止使用被移除的内部 API**（以映射/公开 API 为准；1.7.10 需按版本适配）。
2. **跨维度/传送门**：拦截传送门方块触发、倒计时、跨维度切换、末地传送/重生锚；禁止主动切维；`/logout` 后/重生后重新锁定；1.7.10 无 `PlayerPortalEvent` → 在 tick/传送门方块/传送逻辑层校验并拉回。
3. **世界交互（下限清单）**：破坏/放置方块；左右键交互方块/实体（含 `PlayerInteractEvent`/`PlayerInteractEntityEvent`/`PlayerInteractAtEntityEvent`）；攻击实体、造成/受到伤害、实体选目标；使用物品/消耗/进食/回血/空气变化；投掷物/弓箭/钓鱼/拴绳/剪刀/编辑书/告示牌/床/船/矿车/展示框/缰绳/物品栏切换（`PlayerItemHeldEvent`）；丢弃/拾取/交换副手；使用桶/倒流体/触发压力板/绊线；附魔台/铁砧/信标/命令方块等界面；所有未认证玩家触发的世界状态变更取消。
4. **容器/背包防绕过**：取消 `InventoryOpen`/`InventoryClick`/`InventoryDrag` 等事件（按平台可用事件）；每 tick 强制关闭非默认容器（1.7.10 `openContainer` 必须为玩家自身默认容器；1.13+ 容器菜单必须为玩家自身 inventory）；**纯背包界面（客户端本地打开）+ 点击并不能仅靠服务端 GUI 状态覆盖**：必须在网络层/容器同步层拦截/校验（如 `WINDOW_CLICK`/容器包丢弃、强制关闭/清空同步、拒绝任何非默认容器事务；必要时 Mixin/包拦截），并把能力边界如实写入 `VERIFICATION.md`；不得以“客户端 GUI 已锁”作为保护；扩展容器（Baubles/AE2 无线终端/Adventure Backpack/Tinkers 等 GTNH 生态）与模组 GUI 同样要关闭/拦截；包裹/背包暂存默认关（§2.9），靠容器与发包强拦截防丢档；**未认证玩家不得被任何方式授予/同步非默认容器**。
5. **生存/环境**：伤害免疫（全部来源：摔落/溺水/岩浆/火焰/窒息/饥饿/中毒/凋零/污染/辐射/模组持续伤害；清除已点燃状态；`setDamage(0)`/取消+安全兜底；1.7.10 用 `LivingHurtEvent`/`LivingAttackEvent`/`LivingUpdateEvent` 等，1.20.1 用 `LivingAttackEvent`/`LivingHurtEvent`/`LivingDamageEvent` 等；以平台可用为准）；锁定饥饿/氧气；禁止怪物仇恨（清除 target 并取消 `EntityTargetEvent`/`LivingSetAttackTargetEvent` 等）；可选失明（只清自己加的，不覆盖原有药水）；登录后恢复原始飞行/能力与状态。
6. **聊天/签名（§7 详述）**：未登录 `allowChat=false` 固定；拦截全部公屏、私聊（`/msg`、`/tell`、`/w`、`/me`、`/say`、`/teammsg`）、队伍/模组聊天；拦截“漏打 `/` 的密码”不进聊天、不进日志、不广播（给本地化提示）；1.13+ 限制 Tab 补全（未登录不给任何补全/至少不暴露命令与在线玩家名；无公开事件时用包拦截/Mixin 并如实标注）；1.19+ 必须用各加载器官方取消方式处理，**绝不修改/伪造已签名消息**：Forge/NeoForge 1.20.1 取消 `ServerChatEvent`（在 decorator 之前返回，取消即可，不改消息）；Fabric 1.20.1 `ServerMessageEvents.ALLOW_CHAT_MESSAGE` 返回 false；1.7.10 取消 `ServerChatEvent`；若某平台无法安全取消/存在签名链风险，不得强行篡改，须以兼容方式阻止发送并在 VERIFICATION 记录。
7. **命令白名单**：未认证仅允许：`/login`（含启用别名与 `/login gui`）、`/register`（含启用别名）、`/unilogin gui`（含 `ul gui` 别名）、以及 `commands.preAuthWhitelist` 根命令（默认无）。其他全部拦截（含 `/logout`、`/changepassword`、`/unregister`、`/msg`、`/tell`、`/w`、`/me`、`/say`、`/teammsg`、`/home`、`/tpa`、`/back`、`/spawn`、`/tp`、`/gamemode`、模组命令、带命名空间/变体大小写/前导空格的绕过形式）；根名按小写精确匹配，禁止前缀放行/别名混淆；未认证的 `/unilogin` 其他子命令也拦截（除 `gui`）；控制台不受此限（控制台管理员命令不被未认证玩家状态影响）。
8. **防顶号/大小写冒充**：§4.1-4；`username_lower` 唯一；同名在线拒绝新连接，绝不踢在线；大小写变体同名拒绝；离线/正版同名冲突按 §2.6/SCHEMA §3.4。
9. **内存零泄漏**：所有 per-player 状态（锚点、计时、nonce/challenge、在途、冷却、提醒、待恢复、原始能力）以 player key（1.7.10+ 最终 UUID；1.6.4 `username_lower`）为 key；不持 `EntityPlayer`；断线/踢出/认证/`/logout` 时必须清理/取消；定时任务/线程任务在玩家离线后视为过期并丢弃；单玩家条目有界；不得在静态集合累积历史玩家。

### 5.3 平台能力边界（诚实声明）

| 版本 | 可用/推荐 | 缺口与必须的替代 |
| :--- | :--- | :--- |
| 1.7.10 Forge | FML 事件总线 + Forge 事件：`PlayerLoggedInEvent`/`PlayerTickEvent`/`PlayerInteractEvent`/`LivingHurtEvent`/`LivingAttackEvent`/`ServerChatEvent`/`CommandEvent`（1.7.10 有）/`PlayerRespawnEvent` 等；网络 `FMLEventChannel`/`SimpleNetworkWrapper`（FML 均可用；**线上必须按 PROTOCOL 的 `u8 discriminator=messageType || appFrame` 布局**）；可用 `PlayerTick` 拉回+位置/状态校验、`EnderTeleportEvent` 等 | **无 `PlayerMoveEvent`/`PlayerPortalEvent`/`InventoryOpenEvent`**（Bukkit 才有）；移动/传送门/容器/背包须 `PlayerTick`+事件+位置/状态校验，必要时网络包拦截/CoreMod/Mixin；命令补全无公开事件 → 包拦截/Mixin（能力边界如实写 VERIFICATION）；Mod 弹窗/NEI 快捷键需客户端 Mixin/事件兼容（Angelica/lwjgl3ify/UniMixins；不得 shade Mixin 运行时）；GTNH 扩展容器需逐项验证 |
| 1.20.1 Forge / NeoForge 47.x | Forge/NeoForge 事件（`PlayerTickEvent`、`PlayerInteractEvent`、`LivingAttackEvent`、`ServerChatEvent`、`CommandEvent`、`PlayerEvent.PlayerLoggedInEvent`、`ServerStoppingEvent` 等，具体类名以分支编译通过为准）；`SimpleChannel` 每消息类型独立 id；`ServerChatEvent` 取消即可 | 无 Bukkit 式移动/容器事件；容器/背包/补全用网络层/包拦截/Mixin 兜底；服务端 `ServerChatEvent` 不修改消息内容（保护签名链）；NeoForge 1.20.1 包名仍多为 `net.minecraftforge.*`（以实测为准） |
| 1.20.1 Fabric | Fabric API 事件：`ServerPlayConnectionEvents.JOIN`、`ServerTickEvents`、`UseBlockCallback`/`UseItemCallback`/`AttackBlockCallback`/`AttackEntityCallback`/`UseEntityCallback`、`PlayerBlockBreakEvents`、`ServerMessageEvents.ALLOW_CHAT_MESSAGE`、`ServerLifecycleEvents.SERVER_STOPPING` 等（以 1.20.1 Fabric API 实测为准）；`ServerMessageEvents.ALLOW_CHAT_MESSAGE` 返回 false | 无统一移动/容器/补全事件 → Mixin/包拦截 + tick 校验；禁止依赖服务端渲染/客户端类；Fabric API 为运行环境依赖（不 shade）；`PlayerList` 防顶号在登录/PlayerManager 层拦截（必要时 Mixin） |
| 1.6.4 Forge | 无 UUID、无 Netty：`Packet250CustomPayload`/`IPacketHandler`（通道 `unilogin`）；旧 Forge 事件/`ICommand`/`ServerChatEvent` 等 | 无 `GameProfile` UUID；全部以 `username_lower` 为 key；网络载荷按 PROTOCOL 旧版本约束；无 TrueUUID/SPI/`binduuid`；客户端 GUI 旧式 `GuiScreen` 兼容需单独适配 |

> 以上事件/方法名为调研结论指引，最终以各分支实际依赖源码编译与实机验证为准；`VERIFICATION.md` 必须诚实列出“已验证/未验证/替代实现（含 Mixin/包拦截）”三态，不得把“事件不可用”写成“已覆盖”。

### 5.4 GTNH 专项（1.7.10-Forge 重点）

- 默认 `protocol.authTimeoutSeconds=120`（加载慢容忍）；`noClientGraceTicks=40` 可调；聊天提醒/挑战 TTL 轮换按 PROTOCOL；日志/内存/渲染兼容 lwjgl3ify（Java 17/21/25）、UniMixins、Angelica、NEI、ModularUI。
- FakePlayer 绝对豁免：以“无真实网络连接/不在在线玩家连接列表/平台 FakePlayer 标记”判定（如 `EntityPlayerMP` 无真实 `NetHandlerPlayServer`/非真实连接、现代 `ServerPlayer` 无 `ServerGamePacketListenerImpl` 或平台 FakePlayer 类）；**不得仅凭玩家名判断**（防绕过）。自动化假人（GregTech/Thaumcraft/OpenComputers/EnderIO 等）不进入认证流程、不锁、不写 `pending_restore`、不派发事件；API 对假人/未知 UUID 返回非已认证（调用方无需询问假人）。
- 扩展容器（Baubles/Baubles Expanded、AE2 无线终端、Adventure Backpack、Tinkers' Construct）与 ServerUtilities（`/home` `/tpa` `/back`、领地/垃圾桶快捷键）、BetterQuesting（任务书/领奖）必须被白名单/容器关闭/包拦截覆盖；默认不启用背包暂存（`inventoryBackup.enabled=false`），以防复杂 NBT 丢档；以服务端容器与发包强拦截为主。
- 登录 GUI 期间屏蔽 NEI 快捷键与其他模组弹窗（客户端）；避免破坏 OpenGL 状态机；`ServerUtilities`/AFK 踢出：未认证超时与外部 AFK 踢出冲突时以认证超时为准（登录成功后不因 AFK 被误踢；按平台事件协调，未认证不改 AFK 计时或使其失效）。
- 环境伤害免疫覆盖污染/辐射/饥饿大修（Hunger Overhaul）与各类持续扣血（`LivingHurtEvent`/`LivingAttackEvent`/`PlayerTick` 兜底）。
- 不 shade Mixin 运行时；不调用 Java 9+ 移除/强封装的内部 API；字节码 Java 8（major 52）；可在 Java 8/17/21/25 运行（RFG 构建；GTNH 现代栈实机验证）。

---

## 6. 命令、权限与参数校验

### 6.1 命令总表

| 命令（根） | 默认别名 | 参数 | 认证要求 | 权限 | 说明 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `/login` | `l` | `<password>` 或 `gui` | 未认证 | 玩家 | 密码登录：**仅按存储哈希验证，不执行任何当前密码策略**（不校验长度/白名单/等用户名/弱密码；既有密码不因策略收紧失效）；密码按单一空格切分取 1 个 token（空密码/多 token → 用法/失败；不做 trim；含禁用字符的旧密码因注册时已被拒不会存在）；成功=认证，失败计入连接/账号/IP 失败计数；`/login gui`=请求切回 GUI（受 `guiReopenCooldownMs`；已认证 → 本地提示已登录；无兼容客户端 → 聊天提示） |
| `/register` | `reg` | `<password> <confirmPassword>` | 未认证；或 已认证且 `PREMIUM_VERIFIED`+`password_hash IS NULL`（可选绑密） | 玩家 | 1) 未认证：自注册（`allowRegistration`；新账号）或 `REQUIRE_ALL` 下 `PREMIUM_VERIFIED`+NULL hash 首次设密（不新建账号）；必须 2 个参数且两次一致、按新密码策略（§2.4）；成功后按 `autoLoginOnRegister`：true→自动认证，`PASSWORD`；false→仅完成注册/设密，提示 `/login`；2) **已认证 + `PREMIUM_VERIFIED` + `password_hash IS NULL`（`PREMIUM_OPTIONAL` 主动绑密）**：必须 2 参数且一致、按新密码策略；写 `password_hash`/`password_updated_at=now`、清 IP 会话、`session_epoch+1`、`updated_at=now`；**不新建账号、不触发 Register/AuthSuccess、不改变当前 `AUTHENTICATED` 状态、不踢出**；成功后提示 `unilogin.chat.bindpassword.success`；此后强可信到达按 `PREMIUM_OPTIONAL` 必须密码。审计 `BIND_PASSWORD`（无哈希）。已认证且已有密码 → 提示已注册（用 `/changepassword`）；`allowRegistration=false` 时玩家侧 `/register` 一律 21 |
| `/logout` | —（默认空） | 无 | 已认证 | 玩家 | 撤销 IP 会话、置未认证并重新锁定（原地）、触发 Logout 事件；`logout.enabled` 关闭时提示不可用 |
| `/changepassword` | `cp` | `<oldPassword> <newPassword>` | 已认证 | 玩家 | 旧密码验证 + 新密码策略 + 事务改密；成功后本人保持已认证、旧 IP 会话吊销；`changepassword.enabled` 关闭时提示 |
| `/unregister` | —（默认空） | `<password>` | 已认证 | 玩家 | 仅 `unregister.enabled=true`；验证密码（当前哈希）后硬删除本人账号（保留 `pending_restore` 语义：玩家已认证通常无行）；置未认证并提示可重新注册；触发 `UniLoginLogoutEvent(SELF_UNREGISTER)`；`pending_restore` 不删 |
| `/unilogin` / `ul` | `ul` | 见下 | 见下 | 见下 | `/unilogin gui` 未认证玩家可用；其余子命令仅管理员 |
| `/unilogin gui`（`/ul gui`） | — | 无 | 未认证（已认证则提示） | 玩家 | 重发 `OpenGui`（受 `guiReopenCooldownMs`）；无兼容客户端 → 聊天提示；协议不兼容 → 提示并保持聊天模式 |
| `/unilogin register` | — | `<player> <password>` | 管理员 | OP≥`adminOpLevel` 或节点 `unilogin.admin.register` / `unilogin.admin.*` | 代注册（同密码策略；`register_ip="ADMIN"`；`OFFLINE`；不自动登录；触发 `Register(ADMIN_REGISTER)`） |
| `/unilogin unregister` | — | `<player>` | 管理员 | `unilogin.admin.unregister` | 硬删除目标账号（保留 `pending_restore`）；在线目标踢出（`ERR_ADMIN_DISCONNECT` 32，`unilogin.kick.unregistered`）；若此前已认证触发 Logout(ADMIN_RESET) |
| `/unilogin changepassword` | — | `<player> <newPassword>` | 管理员 | `unilogin.admin.changepassword` | 强制改密（新密码同策略）；保留来源/uuid；清零账号失败计数与封禁；吊销会话；在线目标非本人 → 踢出（`unilogin.kick.passwordChanged`，32）；本人按自助（不踢） |
| `/unilogin forcelogin` | — | `<player>` | 管理员 | `unilogin.admin.forcelogin` | 强制放行在线未认证玩家（需 PreAuth 未取消、未封禁、未处于身份冲突）；`AuthSuccess(FORCE_LOGIN)`；审计 |
| `/unilogin unban` | — | `<player|ip>` | 管理员 | `unilogin.admin.unban` | 数字 IP 字面量→删 `ip_bans` 行；否则按用户名清账号 `failed_attempts/first_fail_time/ban_until`；幂等 |
| `/unilogin info` | — | `<player>` | 管理员 | `unilogin.admin.info` | 展示：注册状态、UUID（正版/离线派生/1.6.4 无）、auth_source、注册与最近登录时间/IP、失败次数、临时封禁截止/剩余、会话状态；**绝不输出 hash/盐** |
| `/unilogin binduuid` | — | `<player> <uuid>` | 管理员 | `unilogin.admin.binduuid` | 1.7.10+ only（1.6.4 → `ERR_NOT_SUPPORTED`）；绑定/升级为 `PREMIUM_VERIFIED`（管理员显式信任；保留密码；吊销会话）；规则/错误见 SCHEMA §3.5 |
| `/unilogin migrate` | — | `<player>` | 管理员 | `unilogin.admin.migrate` | 1.7.10+ only；消费 pending 迁移（TTL 30min，内存）；绑定 UUID→`PREMIUM_VERIFIED`；无 pending → `ERR_NO_PENDING_MIGRATION` |
| `/unilogin reload` | — | 无 | 管理员 | `unilogin.admin.reload` | 原子热重载（§1）；响应列出已应用/忽略非法键/`restartRequired` 键名；不输出值；审计 |
| `/unilogin purge` | — | `<days>`（提示） / `<days> confirm` | 管理员 | `unilogin.admin.purge` | 二次确认：首次 `/unilogin purge <days>` 仅记录待确认并提示；`confirmTimeoutSeconds`（60s）内同一执行者发送相同 `<days> confirm` 才执行；见 §6.4 |
| `/unilogin help`（或 `/unilogin` 无参） | — | 无 | 已认证玩家 / 控制台 | 无（展示用） | 列出可用命令用法；未认证玩家不可用（除 gui）；只显示调用者有权使用的子命令（可选，按实现） |

- 所有根命令大小写不敏感匹配（按小写根名）；1.13+ 必须用 greedy string / 自定义参数类型接收密码与用户名（允许 `! @ # % ^ & * + = ? _ . -` 等字符且不被 Brigadier 选择器/引号解析拒绝）；实现应按“整行（去掉前导 `/` 与根命令）按单一空格切分”的规则解析：`/login` 1 个 token（或 `gui`）；`/register` 2 个 token；`/changepassword` 2 个；`/unilogin register`：`<player>` 1 个 token + 剩余全部作为密码（密码不含空格）；`/unilogin changepassword` 同理；`/unilogin purge <days> [confirm]`；其他按空白切分。多余/缺失参数 → 本地 usage 错误；**不 echo 参数**。1.6.4–1.12.2 旧命令参数在到达 Mod 前已被空格分割：若无法获得原样密码（包含连续空格等），因白名单禁止空格，不产生合法密码；直接按 token 规则校验并拒绝非法字符即可。
- 命令执行结果一律本地化（§9 / I18N_KEYS.md），聊天/控制台可见；**不得回显密码**（任何错误消息不得包含参数原文）；`/unilogin info` 输出到命令发送者（私密，不广播）。
- 控制台/RCON：视为 `CONSOLE`（`actorIp` 为空/`"CONSOLE"`），拥有全部管理员子命令；**仍受密码策略校验**；控制台输入的命令由服务端终端/RCON 自身记录不在 Mod 控制范围，但 Mod 的审计/日志绝不包含密码参数（管理员代注册/改密在审计中只记目标与结果）。命令方块/其他非玩家非控制台来源：拒绝所有 UniLogin 命令（避免密码进命令方块 NBT/日志）。

### 6.2 权限语义（OP4 与权限节点）

- 管理员判定（对玩家来源）：`isAuthenticated` 为真（未认证玩家即使 OP 也不能执行管理命令；`/unilogin gui` 例外），**且**（`opLevel >= commands.adminOpLevel`（默认 4） **或** 平台权限桥报告授予 `unilogin.admin.<subcommand>` 或 `unilogin.admin.*`）。控制台/RCON 直通。
- 权限桥可选：Forge/NeoForge/Fabric 无统一权限节点标准；若运行环境有受支持的权限 Mod/桥（由分支按实际集成，例如 LuckPerms Fabric、FTB Ranks 等），可按节点校验；否则仅 OP 等级。**无论是否有权限桥，控制台始终允许；未认证玩家始终不允许**。节点名固定：`unilogin.admin.register`、`unilogin.admin.unregister`、`unilogin.admin.changepassword`、`unilogin.admin.forcelogin`、`unilogin.admin.unban`、`unilogin.admin.info`、`unilogin.admin.binduuid`、`unilogin.admin.migrate`、`unilogin.admin.reload`、`unilogin.admin.purge`（`unilogin.admin.*` 通配；`unilogin.admin` 基础节点可选等价同 `*`）。`/unilogin gui` 不需要任何节点。
- 权限不足：本地化 `unilogin.error.no_permission`；记录审计 `ADMIN_CMD`（若可识别为管理员子命令且来自玩家）`result=DENIED`，**不执行任何副作用**；不要向无权限玩家透露目标账号是否存在（统一无权限文案；避免枚举）。
- 参数校验顺序（**定稿**）：
  - 玩家自助：① 来源类型（仅玩家）；② 当前认证状态/功能开关（如 `/logout` 需已认证；`/login` 需未认证；已认证再 `/login` → `ERR_ALREADY_AUTHENTICATED` 20；未认证 `/logout` 拦截）；③ 参数个数/形态；④ 冷却与在途（`/login`/`/register`）；⑤ 密码策略（仅注册/改密/设密）→ 两次一致；⑥ 账号/冲突/封禁/存储校验；⑦ 执行写事务；⑧ 结果反馈。
  - 管理员：① 来源（玩家需已认证；控制台直通；命令方块拒绝）；② 管理员权限（OP/节点）；③ 子命令识别与参数个数/形态（含 `<player>` 规范、`<uuid>` 规范、`days` 整数范围）；④ 业务前置（目标存在/在线/状态/冲突/确认）；⑤ 执行事务；⑥ 审计（成功/失败都记录；**失败/拒绝也须写 `ADMIN_CMD` 审计**，但权限不足时不要泄露目标存在性）；⑦ 反馈。`/unilogin reload` 在参数校验后直接执行无 DB 写（审计写文件）。
- `/unilogin info` 输出字段固定（i18n 文案逐项）：用户名（canonical）/注册状态/`auth_source`/UUID（1.7.10+：绑定 `uuid` 否则 `offline_uuid`；1.6.4：无 UUID）/注册时间与 IP/最近登录时间与 IP/失败次数/账号封禁截止（或“无”）/IP 会话状态（开/关、到期时间）/TrueUUID 绑定提示（若有）。**禁止输出**：`password_hash`、盐、preUC、任何密钥、会话 epoch 原值可省略、数据库内部连接信息。
- `/unilogin purge` 二次确认（定稿，与 SCHEMA 一致）：`/unilogin purge <days>`（不带 `confirm`）：校验权限/天数后，在内存 `pendingPurge` 记录（key=执行者：玩家 UUID 或 `CONSOLE`；`days`；`expireAt=now+confirmTimeoutSeconds*1000`），回复本地化提示“请在 N 秒内输入 `/unilogin purge <days> confirm` 确认”；**不执行删除**。`/unilogin purge <days> confirm`：若该执行者无 pending、已过期、或 days 不一致 → 返回本地化 `unilogin.error.confirm_required`/失败（不执行；不新建 pending）；匹配则清除 pending 并执行（执行时重新计算 cutoff）；成功后清除。再次发送不带 confirm 的同/不同 days → 覆盖旧 pending 并重新提示。执行者断线/过期自动清理（惰性判断即可）。审计：首次提示不写或写 `ADMIN_CMD(action=purge,result=PROMPT)`（可选）；执行写 `ADMIN_CMD(action=purge,result=SUCCESS/ERROR,detail={days,cutoff,accountsDeleted,restoreRowsDeleted})`；确认失败也写 `result=DENIED`（可选）。
- `/unilogin unban` 参数判定：先试 IP 字面量（IPv4 点分/合法 IPv6；不含用户名允许字符中的 `:`/`.` 组合歧义；用户名不得含 `.`/`:`）；合法 IP → IP 解封（即使 IP 维度当前关闭也允许删除/幂等成功）；否则按 `username_lower` 查账号 → 不存在 `ERR_TARGET_NOT_FOUND`；成功清零。审计 `ADMIN_CMD(action=unban, target=..., detail={targetType:ACCOUNT|IP}|...)`。

---

## 7. 聊天签名、命令日志脱敏与敏感数据

### 7.1 1.19+ 安全聊天签名（硬约束）

- **绝不在未登录保护中修改/重写/伪造聊天消息或签名包**。只做“取消/拦截”：
  - 1.20.1 Forge / NeoForge 47.x：使用 `ServerChatEvent`（在 chat decorator 阶段触发）并 `setCanceled(true)`；取消后消息不会广播、`addPendingMessage` 不会被调用，不会破坏 lastSeen 链，不会导致 `Chat message validation failure` 误踢（前提：不改写消息/不伪造签名字节；调研见 mod-researcher 报告）。仅在未认证玩家路径取消；已认证玩家不受影响。命令（以 `/` 开头）不走聊天事件：由命令白名单/命令事件拦截（玩家输入 `/login ...` 等不进入聊天广播/签名链）。
  - 1.20.1 Fabric：`ServerMessageEvents.ALLOW_CHAT_MESSAGE` 返回 `false`（取消广播；不修改签名内容）；命令路径用命令事件/包拦截。
  - 1.7.10：`ServerChatEvent.setCanceled(true)`；1.6.4 用对应旧事件/包拦截（按分支）。
  - 任何版本都**不要**为“提示玩家”而伪造带签名的系统聊天包；提示使用服务端系统消息/动作栏（各平台官方系统消息 API），或对 1.19+ 可将提示作为系统消息发送（不进入玩家签名链）。若某平台无法安全取消且存在被踢风险，须选“静默丢弃 + 系统消息提示”或严格验证后的官方取消；把实测结论写入 VERIFICATION。
- 未登录聊天（非命令）：全部取消（不广播、不进聊天日志、不写任何可能被其他 Mod 记录的聊天事件参数原文）；若内容不以 `/` 开头且未认证 → 发送本地化提示 `unilogin.chat.missingSlash`（**不包含玩家输入内容**），引导使用 `/login`/`/register`；绝不复述可能的密码。
- 已认证玩家的聊天不拦截（也不改签名）；已认证玩家的 UniLogin 密码命令仍须脱敏（§7.2）。

### 7.2 日志脱敏（强制，双保险）

**红线：明文密码、预哈希、`password_hash`、盐、nonce、RSA 私钥、AES 密钥/IV/密文、会话凭据、数据库连接密码，绝不进入任何日志文件**（`logs/latest.log`、`logs/debug.log`、`logs/unilogin-audit.log`、Kick/聊天/命令反馈、异常堆栈、调试输出、客户端日志、`.log` 轮转/压缩文件）。

实现要求（必须达到结果，方式按平台能力）：

1. **入口即脱敏**：UniLogin 自身日志/审计/异常处理器永不记录命令参数/载荷/密码字段；只记录动作、结果、用户名（非敏感）、IP（审计允许）、耗时、错误码/类别、消息类型/长度。异常信息不得拼接原始参数；不得把 `password`/`char[]`/prehash 传入 `toString`/字符串拼接/日志。
2. **拦截平台原生日志**：原版服务端会在玩家执行命令/聊天时输出日志（例如 `issued server command: /…`、`<player> …` 等，具体格式随版本）。UniLogin 必须在平台层阻止密码命令的原文进入原生日志：
   - 首选：在命令解析/执行入口接管（Forge 1.7.10 `CommandEvent`、1.20.1 `CommandEvent` 或等效；Fabric 命令注册/包拦截或 Mixin），对 `/login`、`/register`、`/changepassword`、`/unregister`、`/unilogin register`、`/unilogin changepassword` 及其全部已启用别名/大小写变体，**不把原始参数交给原版记录**；自己执行时只记脱敏形式（`/login ***`）。若原版日志在 Mod 捕获之前已产生，则必须在其上再挂日志过滤/重写（Log4j2 filter/rewrite，1.7.10 log4j 1.x 可用自定义过滤/重写或通过替换 logger appender 包装；Fabric 同样），匹配并抹除敏感命令参数（保留命令名或整行丢弃）。
   - 聊天路径：未认证聊天被取消/丢弃，不得进日志；若原版/其他 Mod 先记录了原始聊天，安装同样的过滤规则对未认证聊天行脱敏/丢弃（至少保证密码不出现在磁盘日志）；无法保证时必须在 VERIFICATION 明确标注并给出已实测的日志抓取证据（验收要求 grep 不到测试密码）。
   - 通用兜底：在 Mod 初始化时对根日志追加一条“敏感凭据擦除”过滤器/重写器（匹配认证命令前缀与密码参数模式，如 `(?i)(/(?:login|l|register|reg|changepassword|cp|unregister)\s+)\S+` 以及 `/unilogin\s+(?:register|changepassword)\s+\S+\s+\S+`、以及带命名空间/大小写的变体）；保留其他日志。过滤器不得误伤普通聊天到无法调试的程度——宁可丢弃整条敏感行，也不保留密码。调试模式同样受此约束。
3. **客户端**：不记录输入密码/预哈希；GUI 密码框共享 `char[]`/`String` 后尽量清零；不使用 println/debug 输出密码；聊天发送 `/login` 的客户端聊天记录（原版自带的发送历史）无法由服务端清除——在文档中如实说明；推荐使用 GUI（不进聊天历史）；客户端 Mod 若可拦截，则不把含密码的命令加入本地聊天历史/不写入客户端日志。
4. **控制台/RCON**：控制台管理员输入 `/unilogin register ...` 等，其终端自身回显/RCON 日志由运维环境决定；Mod 自身日志/审计只记脱敏；不把参数回显给其他玩家；控制台执行后的成功消息不含密码。
5. **测试要求**：在自动化测试中以唯一随机密码执行 `/login`、`/register`、`/changepassword`、`/unilogin register`、`/unilogin changepassword`（含错误密码、非法格式），随后读取 `logs/latest.log`、`logs/debug.log`、`logs/unilogin-audit.log` 与所有轮转文件，断言**搜索不到**该密码、其 prehash 与哈希串；同时断言审计记录存在且字段正确。

---

## 8. 审计日志（`logs/unilogin-audit.log`）

- 独立 JSONL（UTF-8，每行一个 JSON 对象，`\n` 结尾；不缩进；禁止多行 JSON）。独立于平台 `latest.log`/`debug.log`。路径、轮转见 §2.12 / §1.4。
- 写线程：独立小队列/单线程（或在认证工作线程/命令异步路径上同步 append 后由文件通道 flush；**绝不在主线程做磁盘 I/O**——审计写入必须异步，主线程只投递不可变记录）。每条记录写完 `flush`；`FileChannel.force(false)` 可选（崩溃时最多丢最后几条审计，不影响认证；若实现可承受，`force` 更佳）。审计写失败：记服务端 ERROR（含失败原因、不含敏感值），不阻断认证/命令；不得静默丢弃（重试一次后报 ERROR）。
- 轮转：`DAILY`（UTC 日期变化时，首次写入前）、`SIZE`（写前当前活跃文件 ≥ `maxFileSizeMb`）、`NONE`；轮转把活跃文件重命名为 `unilogin-audit-<yyyyMMdd-HHmmss>.log`（同秒冲突加 `-N`）再新建活跃文件；保留最多 `maxBackupFiles` 个历史（超出删最旧）。轮转/重命名失败 → 继续写活跃文件并 ERROR。`/unilogin reload` 修改 `audit.*` 时关闭旧 writer（flush）并重开。
- JSONL 字段（**每条记录都包含全部固定键**，未知/不适用为 `null`；`detail` 为对象或 `{}`；字段顺序固定不强制但须稳定）：

| 字段 | 类型 | 说明 |
| :--- | :--- | :--- |
| `ts` | number (long) | epoch ms UTC |
| `time` | string | ISO-8601 UTC，如 `2026-12-23T10:00:00.000Z` |
| `event` | string | 事件枚举，见下表 |
| `level` | string | `"INFO"` / `"WARN"` / `"ERROR"`（默认 INFO；DENIED 可 INFO/WARN；系统故障 ERROR） |
| `actor` | string | 执行者：玩家 canonical 名，`"CONSOLE"`，或 `"SYSTEM"`（自动事件） |
| `actorUuid` | string/null | 玩家执行者 UUID 规范串；`CONSOLE`/`SYSTEM`/1.6.4 为 null |
| `actorIp` | string/null | 执行者生效 IP（`CONSOLE`/`SYSTEM` 为 null） |
| `action` | string | 动作/子命令，如 `register`、`unregister`、`changepassword`、`forcelogin`、`unban`、`info`、`binduuid`、`migrate`、`reload`、`purge`、`account`、`ip`、`deny_conflict`、`premium_bound_offline`、`auto_password`、`admin_migrate`、`admin_binduuid`、`self`、`admin`、`premium_auto`、`prompt` 等 |
| `target` | string/null | 目标玩家 canonical 名 / 目标 IP / 目标账号名；无则 null |
| `targetUuid` | string/null | 目标绑定 UUID（若有，规范串） |
| `result` | string | `SUCCESS` / `DENIED` / `ERROR` / `NOOP` / `PROMPT` |
| `reason` | string/null | 本地错误键或 ResultCode 名（如 `ERR_ACCOUNT_TEMP_BANNED`）；成功可为 null |
| `detail` | object | 仅安全元数据；禁止密码/哈希/盐/密钥/nonce/密文/连接口令/完整配置值；建议含 `{...}` 如 `days`、`cutoff`、`accountsDeleted`、`restoreRowsDeleted`、`failedAttempts`、`threshold`、`windowSeconds`、`banSeconds`、`banUntil`、`dimension`、`policy`、`oldSource`、`newSource`、`changedKeys`、`restartRequired`、`online`、`targetType`、`reasonCategory` 等 |

- 事件枚举与最低记录要求：

| `event` | 触发 | 必含要点 |
| :--- | :--- | :--- |
| `ADMIN_CMD` | 任何 `/unilogin <admin subcommand>`（含 `info`、失败/被拒/无权限；`gui` 除外）以及控制台/RCON 的同类命令 | `action`=子命令；`result`；`reason`；`detail`（安全）；成功的管理员敏感操作（register/unregister/changepassword/forcelogin/unban/binduuid/migrate/reload/purge）**全部必须记录**（成功、失败、被拒） |
| `TEMP_BAN` | 自动触发账号或 IP 临时封禁（含阈值达到当次） | `action`=`account`/`ip`；`target`=用户名或 IP；`detail.failedAttempts/threshold/windowSeconds/banSeconds/banUntil`；`actor=SYSTEM` |
| `UNBAN` | 管理员解封成功（与 `ADMIN_CMD(action=unban)` 同时记录；便于审计检索） | `action`=`account`/`ip`；`target`；`detail.targetType` |
| `IDENTITY_CONFLICT` | 正版/离线/未知同名冲突拦截（`DENY_CONFLICT`、离线撞已绑定、改名冲突、UUID 冲突、`REQUIRE_MIGRATION` 失败前的拦截可按实现） | `action`=`deny_conflict`/`premium_bound_offline`/`rename_conflict`/`uuid_conflict`；`target`=用户名；`detail.policy`、相关 UUID（可 null）、结果 |
| `MIGRATION` | `REQUIRE_MIGRATION` 密码核验迁移成功 / `migrate` / `binduuid` 成功 | `action`=`auto_password`/`admin_migrate`/`admin_binduuid`；`target`；`detail.oldSource/newSource/boundUuid` |
| `PREMIUM_RENAME` | 强可信正版改名成功 | `target`=新名；`detail.oldUsername/newUsername` |
| `PASSWORD_CHANGE` | 玩家自助改密成功 | `target`=本人；`detail.actorSelf=true`；不记哈希 |
| `LOGOUT` | `/logout`（`COMMAND_LOGOUT`）或管理员重置/踢出导致登出（`ADMIN_RESET`/`ADMIN_PASSWORD_CHANGE`/`SELF_UNREGISTER`） | `action`=原因枚举；`target` |
| `REGISTER` | 新账号创建：自注册（`self`）、管理员代注册（`admin`，同时 `ADMIN_CMD`）、正版自动建号（`premium_auto`） | `action`；`target`；`detail.authSource`、`registerIp`（可 null 用占位） |
| `RESTORE_FAILURE` | `pending_restore` 持久化/恢复/校验失败（Fail-Closed） | `target`、`detail.reasonCategory`（如 `sha256_mismatch`、`unknown_format`、`save_failed`、`delete_failed`）；不含玩家 NBT |
| `SCHEMA_FAILURE` | 启动/重连时 schema 不可用/过新/未纳管等确定性 Fail-Closed | `actor=SYSTEM`；`detail.reasonCategory`、`schemaVersion`（若可读）；可选（必须同时有服务端 ERROR） |

- 审计脱敏：永不包含密码（明文/预哈希）、`password_hash`、盐、nonce、密钥、连接串密码、完整配置值、NBT/物品内容、聊天原文。`info` 命令本身记录 `ADMIN_CMD`（含查询结果摘要即可，如 `registered=true, source=OFFLINE, banned=false`；不含哈希）。
- 审计文件权限：仅服务端运行用户可读写；不要放进 Web 可访问目录；`pending_restore`/数据库文件同等级保护。审计保留：按轮转保留；`purge` 不删除审计。轮转/保留策略默认 DAILY/20MB/30 份，可用 `audit.*` 调整。
- 审计示例行（仅示意字段）：

```json
{"ts":1790000000000,"time":"2026-12-23T10:00:00.000Z","event":"ADMIN_CMD","level":"INFO","actor":"Steve","actorUuid":"00000000-0000-4000-8000-000000000001","actorIp":"203.0.113.10","action":"unban","target":"Alex","targetUuid":null,"result":"SUCCESS","reason":null,"detail":{"targetType":"ACCOUNT"}}
{"ts":1790000001000,"time":"2026-12-23T10:00:01.000Z","event":"TEMP_BAN","level":"INFO","actor":"SYSTEM","actorUuid":null,"actorIp":null,"action":"account","target":"Alex","targetUuid":null,"result":"SUCCESS","reason":"ERR_ACCOUNT_TEMP_BANNED","detail":{"failedAttempts":5,"threshold":5,"windowSeconds":600,"banSeconds":900,"banUntil":1790000901000}}
```

---

## 9. i18n 机制（键表见 `I18N_KEYS.md`）

### 9.1 语言归一化与选择

- 归一化：`locale.toLowerCase(Locale.ROOT).replace('-', '_')`（如 `zh-CN`→`zh_cn`、`zh_CN`→`zh_cn`、`en_US`→`en_us`）。不裁剪空白，不做 `Locale.forLanguageTag` 之外的隐式变换；`ClientSettings.language` 原样归一化。
- 内置 10 语种：`en_us`、`zh_cn`、`zh_tw`、`ja_jp`、`ko_kr`、`ru_ru`、`de_de`、`fr_fr`、`es_es`、`pt_br`（资源文件名映射见 I18N_KEYS.md）。
- 三级回退：`玩家语言（归一化后）→ language.defaultLocale → en_us`。玩家未提供/非法 → 直接从 `defaultLocale` 开始；`defaultLocale` 也不存在 → `en_us`。任何用户可见文本必须有 `en_us` 兜底，**绝不显示裸键**（缺失键在构建期与加载期校验；运行期最终回退到内置 `en_us` 对应键；若仍缺→记录 ERROR 并使用通用安全占位文本，不显示键名）。
- `language.useClientLocale=true` 时：玩家进服初始（ClientSettings 尚未到达）用 `defaultLocale`；收到 `ClientSettings`（1.6.4–1.20.1 可能晚于登录 1–5 ticks）后**在主线程**更新该玩家语言并刷新后续消息（当前进行中的提示不发；下一条提醒/结果即用新语言）；超时/踢出提示尽量使用已知语言。`useClientLocale=false` → 永远 `defaultLocale`（再回退 en_us）。`ClientSettings` 迟到刷新是强制行为；不得因缓存过期而永久用错语言。
- 已认证后的命令反馈同样按该玩家当前语言；控制台用 `defaultLocale`（回退 en_us）。

### 9.2 字典、覆写与渲染

- 服务端内嵌 10 语种完整字典（资源打包只读，不落盘亦可；`I18N_KEYS.md` 为键清单与英文基准/占位符规范）。`config/unilogin/lang/<locale>.json` 为扁平 JSON 对象 `{"unilogin.chat.foo": "..."}`；同名 locale 与内置**按 key 合并**，自定义优先；新增 locale 文件可作为 `defaultLocale` 或玩家语言（`<locale>.json` 文件名归一化后匹配）；非法 JSON/非字符串值 → 忽略该文件并 WARN；某 key 值非法（非字符串/含控制字符/超长）→ 忽略该 key 用回退。
- 占位符：`{name}`，如 `{player}`、`{seconds}`、`{minutes}`、`{attempts}`、`{remaining}`、`{command}`、`{prefix}`、`{reason}` 等，规范键表定义；替换为纯文本；未知占位符原样保留（WARN 一次，仅调试）；缺失值替换为 `?`? 定稿：缺失/未知占位符保留原文（不抛错）；服务端只替换自己提供的占位符，**绝不把用户输入中的 `{...}` 当占位符再次递归替换**（防注入/递归）；替换后不再次解析格式码（只解析字典模板本身的格式码）。
- 颜色/格式：语言值可用 `&` + `0-9a-f k-or`（如 `&a`、`&l`、`&r`）；服务端渲染时：1.6.4–1.12.2 转 `§` 旧式格式字符串；1.13+ 转 `ChatComponent`/JSON（保留颜色/粗体/斜体/下划线/删除线/重置）；Kick 文案同样按版本转（1.7.10 `IChatComponent`；1.13+ Component）。`&` 后未知码按字面输出。
- 可点击按钮（仅聊天/系统消息，1.7.10+）：语法 `[[label|/command]]`（label 内可含 `&` 格式码与占位符；command 以 `/` 开头，仅允许安全命令字符串——仅 UniLogin 白名单命令如 `/login gui`；解析器须拒绝/转义换行、控制字符与 `]]`）。渲染：1.7.10–1.12.2 用 `ChatStyle`/clickEvent `run_command` + hover 文案（`unilogin.chat.clickHint`）；1.13+ 用 Component `clickEvent`（run_command）+ hover；**1.6.4 不支持点击** → 展开为 `label`（纯文本）+ 空格 + `(/command)`（I18N_KEYS.md 定义按钮键的纯文本退化规则）。点击只触发命令，不改变客户端认证状态（以服务端结果为准）。
- 命名空间：`unilogin.chat.*`（聊天/系统提示/按钮/踢出前提示）、`unilogin.gui.*`（客户端 GUI 控件与校验提示；客户端资源键与本命名空间一致）、`unilogin.kick.*`（断开连接原因）、`unilogin.cmd.*`（命令用法/成功反馈）、`unilogin.error.*`（错误/拒绝原因；命令反馈与 GUI 内联均可引用）；按钮常见可放 `unilogin.gui.button.*` / `unilogin.chat.button.*`（以 I18N_KEYS.md 为准）。**源码禁止硬编码任何用户可见字符串**（包括按钮、占位提示、错误、`/unilogin help` 用法、GUI 标题、踢出原因）；日志（非用户可见）可用英文固定文本。
- 命令反馈目标：玩家聊天（私密系统消息；不广播）；控制台打印纯文本（去颜色码或保留）；管理员 `info`/`reload`/`purge` 等仅发送给执行者。错误反馈可引用 `unilogin.error.*`（如 `ERR_*` → 错误键映射见 I18N_KEYS.md）；失败重试提示带可重试毫秒（`{millis}`）。
- 自定义欢迎公告：`language.serverAnnouncement`（§2.1）不替代内置文案；在**聊天指引/提醒**中按 `&` 颜色渲染并替换 `{player}`（公告为服主原文，不翻译；长度 256 上限）；在 **Challenge** 中以纯文本投影下发：`title` = 本地化 `unilogin.gui.title`（纯文本 ≤128B）；`welcome` = serverAnnouncement 去除 `&` 颜色码、替换 `{player}` 后的纯文本（保留 `\n` 换行，UTF-8 ≤512B；为空则 `welcomeLen=0`）；客户端 GUI 标题/欢迎区按纯文本显示（不解析 `§`/`&`）；超长在 UTF-8 码点边界截断。
- 热重载：`/unilogin reload` 重新读取 `customLangDirectory` 并重建字典快照；后续消息立即用新字典；无需重启；新字典校验失败保留旧字典并 WARN；`defaultLocale` 变更即时生效（已在线玩家在下次消息按 `defaultLocale`/已记录客户端语言回退）。客户端 GUI 资源语言随游戏语言（F3 切换/ClientSettings 刷新）由原版资源系统负责（客户端 `.lang`/`.json` 键值）。

### 9.3 客户端资源文件（各版本映射）

| 版本范围 | 格式 | 文件名示例 | 说明 |
| :--- | :--- | :--- | :--- |
| 1.6.4–1.10.2 | `.lang`（`key=value`），语言码**大写地区码** | `en_US.lang`、`zh_CN.lang`、`zh_TW.lang`、`ja_JP.lang`、`ko_KR.lang`、`ru_RU.lang`、`de_DE.lang`、`fr_FR.lang`、`es_ES.lang`、`pt_BR.lang` | 放 `assets/unilogin/lang/`（1.6.4 Forge 资源路径按分支适配）；内部键仍用 `unilogin.gui.*` 等 |
| 1.11–1.12.2 | `.lang`，语言码**小写** | `en_us.lang`、`zh_cn.lang`、`zh_tw.lang`… | 同上 |
| 1.13–26.x | `.json`（扁平 `{"key":"value"}`） | `en_us.json`、`zh_cn.json`… | `assets/unilogin/lang/`；与内置服务端字典键一致（GUI 用键） |

- 客户端语言资源只承载客户端可见 GUI 控件/提示（`unilogin.gui.*` 等）；聊天/踢出/命令反馈由服务端按玩家语言渲染（纯原版玩家也能正确显示）；客户端 GUI 内的校验提示尽量用客户端资源键（本地即时反馈）与服务端结果文案（`error.*` 键）各一份，二者键名一致、文案语义一致（I18N_KEYS.md 对齐）。各版本语言码映射：内部 `zh_cn` → 1.6.4–1.10.2 `zh_CN`；1.11+ `zh_cn`；以此类推（见 I18N_KEYS.md 的映射表）。缺失资源语言 → 原版回退 `en_us`；不得出现裸键。

---

## 10. 单 Jar、GUI 与双模切换

### 10.1 Universal Jar 与侧隔离

- 每个分支仅一个 Universal Jar（`UniLogin-<MOD版本>-<游戏版本>-<加载器>.jar`，如 `UniLogin-1.0.0-1.7.10-Forge.jar`）。Jar 同时可在服务端与客户端运行；专用服务端绝不得加载客户端渲染/GUI/输入类（物理隔离：平台入口按侧分派、客户端类只在客户端入口/反射/独立类加载路径引用；服务端启动/进服测试验证无 `NoClassDefFoundError`/客户端类加载）。网络/公共模型类双端共享；协议字节三加载器 1.20.1 一致。
- 客户端可选：无客户端 Mod 的纯原版/整合包玩家必须可直连并仅通过聊天+命令完成注册/登录；服务端不得依赖客户端 Mod 才可认证。
- 服务端必要：客户端 Mod 单独安装无法绕过服务端；客户端永不参与认证决策（仅提交凭据/收结果）。

### 10.2 GUI 模块清单（双端安装且 `uiMode=GUI`）

登录界面：标题（Challenge `title`，即本地化 `unilogin.gui.title`）/服务器欢迎公告（Challenge `welcome` 纯文本投影，`serverAnnouncement` 非空时）；密码输入框（掩码；明文/掩码切换按钮；可粘贴；支持 Tab 切焦点、Enter 提交）；提交按钮；断开连接按钮；**`[切换为聊天框命令登录]`** 按钮（醒目）；倒计时条（以 Challenge 的 `authTimeoutSeconds` 为基准，本地递减展示，仅展示不裁决）；内联错误红字（本地化，来自本地校验或 `AuthResult.code` 错误键；失败后清空密码框）；语言随游戏语言；已认证/成功 → 客户端主线程关闭 GUI。**LOGIN 不做密码策略本地拦截**（仅非空且 ≤128 字节；规则提示可展示但不禁用提交）。
注册界面：密码框 + 确认密码框（均掩码/可切换/可粘贴）；实时策略提示（`min/max`/字符白名单来自 Challenge，显示本地化规则提示；本地校验按“硬安全集 ∩ `whitelistRegex`”与服务端口径一致，但最终以服务端为准）；提交、断开连接、切换聊天按钮；内联错误（两次不一致→本地 `ERR_CONFIRM_MISMATCH` 提示，清空两个密码框；服务端返回错误 → 对应本地化文案并清空）；`REQUIRE_ALL` 首次设密/`PREMIUM_VERIFIED` NULL hash 时复用注册界面（标题/文案 `setPassword` 变体）；已认证的 `PREMIUM_OPTIONAL` 空密码正版账号可用 `/register` 可选绑密（提示 `unilogin.chat.bindpassword.success`）；`allowRegistration=false` 时禁用注册入口并提示。
其他：`ModeState` 同步（当前模式/切换）；`OpenGui` 触发；协议不兼容提示（一次性、不阻塞）；连接断开 → 关闭 GUI。倒计时归零只由服务端超时判断并踢出；客户端不自行放行。GUI 绝不显示/记录密码于日志、不上报给除 AuthSubmit 之外的通道、不保存到磁盘；提交后内存清零密码字段（`char[]` 覆盖）。

### 10.3 模式切换状态机（与 `PROTOCOL.md` 对齐）

- 初始模式：客户端收到 Challenge 后，若本地 `lastUiMode` 存在 → 用其选择（GUI/CHAT）；否则用 Challenge 的默认 UI 模式（`ui.defaultUiMode`）；不兼容版本 → 强制 CHAT（并提示一次版本差异，不崩溃、不锁界面）。
- GUI→CHAT：玩家点击切换按钮 → 客户端主线程立即关闭 GUI（解除本地模态锁）→ 发送 `C2S_ModeSwitch(CHAT)`；服务端记录该玩家 UI 模式、立即发 `S2C_ModeState(CHAT)`（如协议定义）并发聊天指引（含可点击“切回窗口”按钮，按版本）；此后玩家可用聊天命令，服务端不再主动重发 OpenGui；客户端 `lastUiMode=CHAT` 写入 `client.json`（仅此项）。
- CHAT→GUI：`/login gui`、`/unilogin gui`（或其启用别名）→ 服务端校验未认证 + `guiReopenCooldownMs` + 客户端兼容（曾发过兼容 ClientHello）→ 重发 `S2C_ModeState(GUI)` + `S2C_OpenGui`；1.7.10+ 聊天指引按钮一键执行 `/login gui`；客户端收到 OpenGui 主线程打开 GUI（仅未认证时）；`lastUiMode=GUI`；若客户端未安装/协议不兼容 → 服务端回复聊天提示（本地化），不产生未打开 GUI 的“假 GUI 模式”。客户端 keybind（默认 NONE；玩家自绑）在未认证时可发送等价 GUI 请求（C2S ModeSwitch(GUI) 或命令，按协议）；已认证后按键无效/提示。已认证玩家 `/login gui` → 提示已登录，不发 OpenGui。
- 无客户端/协议不兼容降级：发出 Challenge 后 `noClientGraceTicks`（40 ticks=2s）内未收到兼容 `C2S_ClientHello` → 经 tick 调度**立即发送**多语言聊天指引（禁止 `Thread.sleep`），之后每 `chatReminderIntervalSeconds`（默认 10s）**重发**（0 = 仅禁用重复提醒；**首次指引仍立即发送**，勘误 E-003）；聊天模式玩家随时可点击按钮/输入 `/login gui` 切回（若装了兼容客户端）；纯原版玩家看不到按钮（1.7.10+ 纯原版可点击 `run_command` 按钮也可用——按钮只是聊天组件，纯原版 1.7.10+ 同样可点击；1.6.4 不行，展开为文字命令提示）。协议不兼容：客户端不显示 GUI、不发 OpenGui 响应/不锁死，提示版本差异并走聊天；服务端不发送不兼容帧。
- 客户端在 `UNAUTHENTICATED` 且 GUI 模式期间：
  - `Esc` 不关闭登录 GUI、不打开暂停菜单（消耗/忽略；不做“关闭后仍能操作游戏”的假退出）；**仅**：点击“切换为聊天框命令登录” → 关闭 GUI 并切模式；点击“断开连接” → 主动断开；服务端 `AuthResult(OK)`/成功 → 关闭 GUI；连接断开/被踢 → 关闭 GUI 显示断开原因。
  - 防弹窗：拦截其他 Mod 的屏幕/弹窗（更新通知、任务书、NEI 设置、Mod 菜单等）覆盖未认证 GUI；仅放行断开连接界面与玩家主动切换聊天；若其他模组强制显示屏幕，客户端在 tick 中恢复登录 GUI（不抢真实断开/崩溃界面）；不得屏弊操作系统级窗口关闭。
  - 客户端语言/ClientSettings 变化 → GUI 文本即时刷新（原版资源系统 + 字典重载）。
  - 发送 `C2S_AuthSubmit` 前做本地策略预检（空/长度/白名单/两次一致），不合规则 GUI 内联提示且**不发**网络请求（减少无效负载）；服务端仍独立校验，绝不信任客户端预检。
- 模式记忆只存 `lastUiMode`（和可选 `keybind`）；没有任何密码/哈希/token/服务器地址/账号；`client.json` 不含认证凭据；如需清除记忆，删除该文件即可。`ui.defaultUiMode` 仅服务端默认建议；客户端记忆中 CHAT → 进服保持聊天（服务端按 ModeSwitch/ClientHello 记录偏好，见 PROTOCOL）。

---

## 11. 线程模型与平台约束

### 11.1 线程/角色

| 角色 | 做什么 | 禁止 |
| :--- | :--- | :--- |
| Netty/IO 线程 | 读帧、限长、简单头校验、投递任务/回包 | 阻塞等待 DB/BCrypt/RSA 生成；访问世界/玩家实体；`Thread.sleep` |
| crypto 池（有界） | RSA 密钥生成/解密、AES-GCM 解密、必要编码 | 访问世界/玩家实体；写 DB；持有玩家对象引用；无界队列/CallerRuns |
| auth 池（有界） | 预哈希/BCrypt、数据库读（连接池）、策略计算、准备写任务、调用 SPI/反射 TrueUUID（若线程安全） | 访问世界/玩家实体；在主线程回调里做慢操作；持有玩家引用跨断线 |
| 写队列单执行器 | 串行执行短写事务（注册/计数/成功/会话/改密/恢复行等）；SQLite 唯一写连接；FULL 写切换 | BCrypt/网络/等待主线程/长时间事务/`Thread.sleep` |
| 服务端主线程（tick） | 状态机推进、锁定/保护、锚点/计时/提醒调度、`pending_restore` 读快照/应用/传送、PreAuth/Register/AuthSuccess/AuthFailure/Logout 事件派发、发消息/踢出、GUI OpenGui 下发（网络发送异步） | 阻塞 DB/BCrypt/RSA 生成/文件 I/O；`Thread.sleep`；在事务未提交前置已认证 |
| 客户端主线程 | GUI 打开/关闭、输入、渲染、文本/语言、发送包 | 网络阻塞、密码写日志/落盘 |
| 审计写线程/队列 | JSONL 写/轮转/flush | 阻塞主线程/认证路径（投递异步） |

- 线程命名：`UniLogin-Auth-<n>`、`UniLogin-Crypto-<n>`、`UniLogin-Write`、`UniLogin-Audit`（daemon，随服务停止排空）；后台重连/维护用调度器（`UniLogin-Maintenance`）或服务端 tick 调度，不新建无界线程。
- 有界性：`auth`/`crypto` 队列容量见 §2.3，`writeQueue` 见 §2.13；`executor.execute` 使用 `AbortPolicy` 捕获 `RejectedExecutionException` → `ERR_SERVER_BUSY`/`ERR_STORAGE_UNAVAILABLE`；禁止 `newCachedThreadPool`、`LinkedBlockingQueue` 无界、CallerRuns。
- 跨线程结果：任务完成后投递回主线程（平台 `server.execute`/`schedule`/tick 队列）；主线程处理前必须校验玩家仍在线、连接会话未被替换、状态仍匹配（例如非 `AUTHENTICATED`）；不匹配则丢弃结果并清理；不在主线程等待异步结果（可用“提交→回主线程→再提交”两阶段，不 `Future.get`）。
- 停服：`ServerStopping` 排空（SCHEMA §8.2）：停止接受新任务 → 等待已入队写入与已进入提交的认证/审计完成（上限 `shutdownDrainTimeoutMs`）→ 关闭池/审计/DB/checkpoint。`ServerStopped` 后不允许任何回调访问世界。
- 事件线程：API 事件全部在主线程同步派发（API.md §5 详述）；监听器异常被捕获隔离，不得中断认证流程；PreAuth 取消按协议码返回。

### 11.2 1.7.10 / GTNH 与 Java 8–25 约束

- 1.7.10-Forge：Java 8 字节码（major 52）；RFG/GTNH 工具链；运行于 Java 8 与 GTNH 现代栈（lwjgl3ify + UniMixins + Java 17/21/25）。禁止 Java 9+ API、被移除/强封装的内部 API（`sun.misc.*` 等）、`java.net.http`、`var`、`List.of` 等；使用 `java.util.Base64`（Java 8+）替代 `sun.misc.BASE64Encoder`；JCA `AES/GCM/NoPadding`、`RSA/ECB/OAEPWithSHA-256AndMGF1Padding`（显式 `OAEPParameterSpec(SHA-256, MGF1, MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)`，避免 Java 8 默认 MGF1-SHA1 差异；以 PROTOCOL 为准）。纯 Java BCrypt（无 JNI）；SQLite JDBC 版本需实测 Java 8 与 17/21/25 兼容并 shade/relocate 防冲突（不 shade Mixin 运行时；按 RFG/UniMixins 规范）。
- 1.20.1：Java 17 目标（major 61）；Forge/NeoForge/Fabric 各自工具链；Fabric API 为运行环境依赖；三个加载器协议字节一致（由 PROTOCOL 测试向量验证）。
- 通用：Scala/Netty 等平台库不假设版本；不 shade 与平台冲突的库（ASM/Mixin/log4j/Gson/Guava 等需按加载器评估/relocate）；体积与 UI/资产可接受。
- 单机/集成服务器不运行专用服务端逻辑限制；客户端分离见 §10.1。
- 已知平台边界（调研，见 §5.3；以实测为准）：1.7.10 无 `PlayerMoveEvent`/`PlayerPortalEvent`/`InventoryOpenEvent`；1.20.1 Forge/NeoForge/Fabric 无 Bukkit 式全量事件 → 事件 + 网络层 + tick 校验 + 必要 Mixin；不得把未验证能力写成已覆盖。
- 不使用 `Thread.sleep`（任何线程，尤其主线程/事件回调/登录回调——ForgeAuth 反面教材）；延迟用 tick 调度/异步调度器。
- 内存与 GC：per-player map 条目小；不在热路径构造大对象；`pending_restore` 序列化大 NBT 在异步/受控进行（主线程只交换必要数据）；SNBT/NBT 序列化不在 tick 内做重活（1.7.10/1.20.1 需按平台 API 从主线程安全地获取/构造背包数据，必要时先复制必要数据再异步压缩/写入——保持 ERP 不持玩家引用）。

---

## 12. 数据库运行模式摘要

- 默认 SQLite 开箱即用（`storage.type=SQLITE`）；建库/迁移/PRAGMA/写队列/停服排空/checkpoint/pending_restore FULL 语义见 SCHEMA §4.6、§7、§8、§9。
- 远程库（MySQL/MariaDB/PostgreSQL）使用连接池保活（`pool.*`）；连接池泄漏/耗尽 → Fail-Closed；不长期缓存哈希；读写都走池 + 写队列（远程写也串行）；跨 JVM 注册限额/失败计数通过行锁 + gate（SCHEMA §7）。
- 启动顺序（硬性）：加载/校验配置 → 初始化日志/审计 → 初始化存储（连接、PRAGMA、schema 校验/迁移、启动预检 pending_restore 持久性）→ 初始化线程池/命令/网络/语言 → 启动完成。任一步的存储确定性失败（schema 过新/未纳管/损坏/预检不可满足）→ 记 ERROR、**停止接受认证**（Fail-Closed：拒绝/踢出新连接；所有未认证玩家保持锁定；不自动降级），后台重连对确定性错误不会改变结果；是否让 dedicated server 停服由分支按平台能力选择，但**不得放行未认证玩家**。纯连接失败 → 后台退避重连，期间 Fail-Closed。
- `/unilogin reload` 不触碰存储；`storage.*` 修改需重启；重启时重新走初始化/校验（schema 过新等继续 Fail-Closed）。备份/维护建议见 SCHEMA §12。
- 数据库故障行为与日志：ACK/错误摘要经脱敏（不输出连接串密码/URL 用户信息）；每个失败路径记录 ERROR（限频防刷屏）并在恢复后 INFO。

---

## 13. 参考与取舍（行为借鉴，不复制代码）

> 全部为行为/架构层面参考，**未复制**上游源码、注释、SQL、配置文本或语言文件。许可证与链接以各仓库为准；调研全文见 `D:\Project\UniLogin-scratch\mod-researcher\report.md`（过程材料，不属于契约）。

| 参考 | 许可证 / 链接 | 借鉴 | 明确不采用 / 我们更严的选择 |
| :--- | :--- | :--- | :--- |
| AuthMeReloaded | GPL-3.0 · <https://github.com/AuthMe/AuthMeReloaded> | 未登录保护完整维度（移动/传送/重生/14 类交互/容器/聊天/Tab/伤害/饥饿/氧气/实体目标）；失败滑动窗口 + 账号临时封禁 + 成功清零 + 解封语义；`/logout`/改密吊销会话；多语言与日志脱敏思路；BCrypt cost 12 | 不采用其“未注册且非强制模式放行”的历史行为（我们所有未认证玩家一律受限直到成功）；不采用其“成功清 IP 计数”（我们成功只清账号计数）；不采用其 loopback 免密豁免（回环默认禁 IP 功能）；不照搬“过期旧算法/明文/MD5/SHA1 兼容迁移”（v1 只有 bcrypt-sha256，未知哈希 Fail-Closed 不降级）；不采用其粗粒度登录限流（我们 750ms 冷却 + 在途 1 + 每连接 3 次 + 账号/IP 双维度计数/封禁 + 有界队列）；不复制其源码/配置/语言文本（GPL 强 copyleft） |
| ForgeAuth | Apache-2.0 · <https://github.com/ajussak/ForgeAuth> | 双端 GUI 状态机概念：服务端权威、客户端只输入/展示、S2C 通知→客户端 GUI→C2S 提交→服务端校验→结果；**反面教材**：明文/无盐 SHA-1、明文记住密码落盘、debug 打印密码、登录事件 `Thread.sleep(1000)`、无超时/防爆破、必装客户端、以 `EntityPlayer` 为 key；我们全部反其道而行 | 不照搬其任何代码/实现；不采用“本地记住密码”；不采用“必装客户端”；1.7.10 网络按 PROTOCOL 的 FML 通道封套（`SimpleNetworkWrapper`/`FMLEventChannel` 可用），不引用其 1.8 示例的 `SimpleNetworkWrapper`/`sendTo` 用法作为 1.7.10 依据 |
| LibreLogin | MPL-2.0 · <https://github.com/kyngs/LibreLogin> | 多后端数据库抽象、代理/会话/配置取舍、Fail-Closed 与“数据库不可用时不放行”意识 | 不采用其 `allow-proxy-connections` 回查 Mojang 的方案；不引入其代理/插件架构；不复制源码/配置/语言；我们自研加密信封与数据库 schema |
| OpeNLogin | MIT · <https://github.com/nickuc-com/OpeNLogin> | 登录超时/会话/保护清单/配置项命名思路（仅参考） | 不采用其默认 45s 超时与 5–15 密码长度（我们 60s（1.7.10 120s）/6–64、更严白名单）；不复制代码/资源 |
| LoginSecurity | Apache-2.0 · <https://github.com/lenis0012/LoginSecurity> | “背包在登录前必须网络层拦截/关闭”的问题意识；伤害/交互保护思路 | 不采用其 60s 会话/120s 超时等默认（我们 IP 会话默认关、TTL 30min；超时 60s/120s）；不复制代码 |
| nLogin（同作者开源方案） | 以仓库为准 · <https://github.com/nickuc/nLogin>（如可达） | 多版本登录/会话/代理 IP 的生态经验（仅行为参考） | 不复制其代码；不作为依赖 |
| TrueUUID | LGPL-3.0 · <https://github.com/YuWan-030/TrueUUID> | 尊重登录阶段手写/最终 `GameProfile`、保留皮肤 properties、`AccountStatus` 语义（`isPremium()`）；通过公开 API 反射软集成（仅 1.20.1+ 有上游构建） | 不修改/覆盖其 UUID 或 properties；不把非离线 UUID 一律当正版；不虚构 1.7.10 TrueUUID 构建（1.7.10 用自研 SPI/兼容适配）；不复制其实现 |
| MinecraftForge / FML / Fabric API | LGPL-2.1 / Apache-2.0 · <https://github.com/MinecraftForge/MinecraftForge>、<https://github.com/FabricMC/fabric> | 官方事件/网络 API 与 1.19+ 安全聊天取消方式（`ServerChatEvent`/`ServerMessageEvents.ALLOW_CHAT_MESSAGE`）；1.7.10 `FMLEventChannel`/`SimpleNetworkWrapper` 可用 | 不修改/伪造聊天签名包；不复制 patch 代码；测试按实机/源码为准 |

**默认值对照与理由（有意更安全且防 NAT 误伤）：**

| 项 | 参考默认（调研） | UniLogin 默认 | 理由 |
| :--- | :--- | :--- | :--- |
| 密码哈希 | AuthMe 默认 SHA256 / BCrypt log2=12；OpeNLogin 等弱默认 | **BCrypt-SHA256 cost 12**（10–14） | 独立盐、预哈希消除 72B 截断；纯 Java 跨 Java 8–25；与 AuthMe 的 12 一致且预哈希更稳 |
| 密码长度 / 字符 | AuthMe 5–30；OpeNLogin 5–15；LoginSecurity 等 | **6–64（上限可配 128）**；75 字符硬白名单（52 字母+10 数字+13 符号） | 比 5 更严；64 长度上限 + 预哈希消除截断；硬白名单杜绝引号/空格/控制符/非 ASCII 注入与解析 Bug |
| 账号临时封禁 | AuthMe 默认关（10 次/480min 窗口）；LibreLogin 默认关 | **开：5 次 / 10min 窗 / 15min** | 任务书要求；账号维度不误伤 NAT；成功只清账号计数 |
| IP 临时封禁 | AuthMe 以账号+IP 计数（IP 维度误伤 NAT） | **关（10 次/10min/15min 可开）**；仅可确认真实 IP 且回环/代理默认禁 | 防 NAT/网吧/校园网连坐；开启后仍需 ipConfirmed；成功不清 IP（与账号对称但独立） |
| 单连接失败踢出 | AuthMe 默认错一次即踢；LoginSecurity max 5 | **3 次** | 容忍偶发输错，同时限制单连接爆破 |
| 登录/注册超时 | AuthMe 30s；OpeNLogin 45s；LoginSecurity 120s | **60s；1.7.10-Forge 120s** | 现代服 60s 足够；GTNH 加载慢给 120s |
| 提交冷却 | AuthMe 粗粒度计数 | **750ms + 在途 1**（lead 最终决策） | 防刷包/并发重入、打不满慢哈希池；比 500ms 更稳；按玩家 key 不计 IP（防 NAT 误伤） |
| 单 IP 注册 | AuthMe maxRegPerIp=1；LibreLogin -1 | **3**，CIDR 白名单绕过 | 兼容家庭/宿舍 NAT 多人注册，又限制批量小号 |
| IP 会话 | AuthMe 默认关（10min）；LoginSecurity 60s；LibreLogin 0 | **关；TTL 30min；仅 OFFLINE+PASSWORD、IP+账号绑定、IP 变失效、回环/代理默认禁** | 默认安全；开启后 30min 平衡便利与风险；绝不落客户端、绝不清 `/logout` 语义 |
| 代理 IP | AuthMe/LibreLogin 有代理支持但风险各异 | **默认 NONE；绝不信任 X-Forwarded-For；仅显式 trustedProxies + 真实转发 + 显式 allowIp*；回环默认禁全部 IP 功能；IP 封禁默认关** | 防伪造 IP 绕过封禁/限速/免密；代理/回环不让 NAT 误伤；首版 Bungee/Velocity 可选且 Fail-Closed |
| online-mode / LAN | AuthMe 在 online-mode 自动禁用；LAN 各有处理 | **online-mode 默认休眠（可强制开）；单人跳过；LAN 默认不认证（authEnabled=false），开启时房主豁免（hostBypass=true）** | 不干扰正版服/单人；LAN 默认不锁朋友；管理员可开启 LAN 认证 |
| 弱密码/用户名 | AuthMe 有黑名单 | **默认禁密码=用户名（忽略大小写）+ 26 项弱口令黑名单** | 防最弱口令；可配置扩展（受白名单约束） |
| 数据库故障 | AuthMe `stopServerOnProblem` 默认 true（停服） | **Fail-Closed：拒绝/锁定未认证玩家 + 后台退避重连 + ERROR；启动 schema 确定性失败不自动降级；是否停服由实现选择，但绝不放行** | 不因 DB 故障导致“无人看守”；允许在不影响已认证玩家的前提下重连恢复；比“直接停服”更灵活但同样安全 |
| 聊天/签名 | AuthMe/Paper 有异步聊天取消方式 | **不修改签名消息；1.20.1 Forge/Neo 取消 `ServerChatEvent`、Fabric 返回 false、1.7.10 取消 `ServerChatEvent`；未登录聊天全拦 + 漏打 `/` 提示不入日志** | 防 1.19+ 聊天验证误踢；防密码进聊天日志；白名单命令而非黑名单 |
| 日志脱敏 | AuthMe 仅过滤 `issued server command:` 行 | **入口脱敏 + 平台日志过滤双保险 + 测试 grep 断言 + 审计独立 JSONL** | 覆盖控制台/最新日志/调试日志/审计/异常；密码/哈希/盐/密钥零输出 |
| 身份/TrueUUID | AuthMe 有 premium 处理；TrueUUID 只到 1.12.2 legacy、无 1.7.10 | **强可信优先（TrueUUID 反射/SPI/online-mode/管理员绑定）；默认不信非离线 UUID；UNKNOWN 永不自动免密；正版自动建号、离线→正版 DENY_CONFLICT（默认）/REQUIRE_MIGRATION；已绑定正版拒绝离线同名** | 防非离线 UUID 误信绕过、正版/离线双向冲突；皮肤/UUID 始终取最终 `GameProfile`，不覆盖 properties |
| 防顶号 | AuthMe ForceSingleSession 通过 kick 旧会话 | **拒绝新连接，绝不踢在线合法玩家**（同名/大小写变体/同 UUID） | 保护已登录玩家不被恶意顶号；1.7.10+ 需按平台尽早拦截（登录阶段/连接层，必要时 Mixin）并在 VERIFICATION 说明 |
| purge / 确认 | AuthMe 子命令语义 | **`/unilogin purge <days> confirm`，60s 内同一执行者二次确认**；排除在线与生效封禁；批量事务 | 防误删；确定性两步确认，无交互式读取 |
| 权限 | AuthMe AdminPermission 等 | **OP4 或 `unilogin.admin.*` 节点（可选权限桥）；控制台允许；命令方块拒绝；未认证即使 OP 也拒绝管理命令** | 与任务书一致；防未认证 OP 被利用 |

- 其他设计取舍：不引入 captcha/2FA/邮件（v1 范围外；预留 SPI/未来）；不迁移旧算法/外部数据库格式（v1 仅自有 schema；未知哈希 Fail-Closed）；不提供“记住密码”（客户端零凭据）；不依赖客户端渲染/写操作做安全判断（服务端权威）；GUI 只提升体验与传输加密（AuthSubmit），聊天命令明文路径如实声明（离线服务器无传输加密，协议只保护 GUI 提交信封；命令路径靠日志脱敏与安全边界说明）。
- 安全边界声明（与 PROTOCOL 一致）：RSA+AEAD 信封防被动窃听与重放（nonce 一次性）；不防主动 MITM（无 TLS 时），除非配合外层代理 TLS/隧道或未来公钥指纹；聊天命令明文路径不做加密（老式命令），不得宣称其防窃听；`/unilogin info` 等仅管理员可见。

---

## 14. 运行时验收测试清单（最低）

1. 配置：默认文件可生成并与 §1.4 一致；非法 JSON/越界/非法白名单/未知键行为；`/unilogin reload` 原子性、非法保留旧值、`storage.*` 不生效且仅列键名；客户端 `client.json` 仅两键、损坏回退。
2. 密码策略：6/64/128 边界；全部硬禁用字符（引号、`\`、`/`、空格、控制符、`§`、括号/分隔符、非 ASCII、Emoji、零宽）在注册/改密被拒且错误码正确；不 trim（`" abcdef "` 拒绝）；密码=用户名（大小写）拒绝；黑名单拒绝；登录不做策略校验；KAT 验证存储串/重算 hash（§2.4）；cost 10/12/14 生成与验证；cost 升级自动重哈希；损坏/未知前缀 Fail-Closed 不崩溃。
3. 临界：authTimeout 到期踢出（`ERR_IDLE_TIMEOUT`）；Challenge TTL 轮换（不卡输入）；`noClientGraceTicks` 后聊天指引；聊天提醒间隔与 0 禁用；`minSubmitIntervalMs=750` 冷却、在途 1（并发双提交 → 12）、队列饱和 → 13；`maxFailuresPerConnection=3` 踢出；失败后新 Challenge；`guiReopenCooldownMs`。
4. 封禁：账号 5 次/10min/15min；窗口过期重置；成功仅清账号计数（IP 计数保留）；IP 维度默认不写表；启用后 10 次/10min/15min、`/unilogin unban <ip>` 删除、`unban <player>` 清零；封禁期间接入即踢（23/24 + 剩余毫秒）；`ERR_NOT_REGISTERED` 仅 IP 计数；事务失败 Fail-Closed（28）。
5. 身份/策略：三 policy（含 NULL hash、OPTIONAL 绑密后需密、REQUIRE_ALL 首次设密/不触发 Register）；强可信自动建号（NULL hash）；启发式默认 false / true+UUIDv4；非离线 UUID 默认 `UNKNOWN` 必须密码；`DENY_CONFLICT`/`REQUIRE_MIGRATION` 旧密码迁移（保留密码）/错密码计数；正版改名成功/新名占用拒绝；正版已绑定+离线同名（大小写）拒绝且在线者不掉线；`binduuid`/`migrate` 错误分支；1.6.4 禁用。
6. IP 会话：默认不签发；启用后仅 OFFLINE+PASSWORD 签发；同 IP 重连免密（11?注意：IP_SESSION 成功是 `authMethod=IP_SESSION`，非错误码）；不同 IP/过期/`/logout`/改密/封禁/管理员改密/改名后失效；UNKNOWN/PREMIUM_VERIFIED 不签发；回环/未确认代理不签发且 WARN；`allowIpSession=true`+可信转发才可用。
7. 代理/IP：`X-Forwarded-For`/自报 IP 不被信任；`proxy.mode` 非 NONE 未实现/无 secret/无 trustedProxies → 回退 NONE + ERROR；回环连接 IP 功能全禁（即使 `bans.ip.enabled=true`、`maxAccountsPerIp=3`、`ipSession.enabled=true` 也不生效）；直连可确认真实 IP 才按开关生效。
8. 防顶号/大小写：在线已登录/未登录同名新连接被拒且旧会话不受影响；大小写变体拒绝；离线/正版同名冲突进审计；无内存泄漏（反复进服/超时/踢出后 map 大小稳定、无 EntityPlayer 引用；可用堆/字段检查或日志计数）。
9. 未登录保护：逐项见 §5.2（移动拉回/浮空清零/传送门/交互/容器/背包/伤害/饥饿/氧气/实体目标/聊天/私聊/命令白名单/漏打 `/` 提示/无客户端降级/1.19+ 不因聊天被踢）；容器与背包需网络层/包拦截证据（非仅客户端）；扩展容器/GTNH 项列出实测或边界；FakePlayer 全豁免且不误豁免真实玩家。
10. i18n：10 语种切换；大小写/连字符 locale 归一化；ClientSettings 迟到刷新；三级回退无裸键；自定义覆写/新增 locale；`/unilogin reload` 生效；颜色/点击按钮（1.7.10+）与 1.6.4 退化；GUI 资源版本映射（.lang 大小写/ `.json`）。
11. 日志/审计：执行全部密码命令后 grep `latest.log`/`debug.log`/audit/轮转文件无测试密码、prehash、哈希串；审计 JSONL 每行合法、字段齐全、包含 `ADMIN_CMD`/`TEMP_BAN`/`IDENTITY_CONFLICT` 等；轮转 DAILY/SIZE/备份保留；审计写入失败不阻断但 ERROR；`info` 不输出 hash/盐。
12. 命令/权限：全部子命令成功/失败/无权限/控制台/命令方块拒绝/参数校验顺序/别名冲突与 reload/`unilogin gui`/`/login gui`；purge 二次确认（错误 days/过期/不一致/成功/统计）；`unban` 判定。
13. 存储/停服：SQLite WAL/NORMAL/busy_timeout/写队列；停服排空 + `wal_checkpoint(TRUNCATE)`；kill -9 后数据在；pending_restore FULL 写入与恢复状态机（篡改/未知格式/保存失败 Fail-Closed）；远程库（可用时）注册门闩/计数并发；Fail-Closed 场景（DB 关/只读/表缺失/schema 过新）。
14. 平台：1.20.1 三加载器协议 KAT/互连（同 MC）；Universal Jar 服务端零客户端类加载；1.7.10 Java 8 与 17/21/25（GTNH 栈）、Java 8 下 H2 2.1.214 可加载、SQLite 驱动兼容；`ServerChatEvent` 取消不触发聊天签名误踢（实测）；ZERO `Thread.sleep`（源码/字节码检查）；VERIFICATION.md 记录已/未验证项与边界。
