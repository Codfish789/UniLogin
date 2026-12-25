# UniLogin 国际化键表（I18N_KEYS.md）

| 项 | 值 |
| :--- | :--- |
| Spec / Protocol / Schema / API / Mod | 1.0 / 1 / 1 / 1.0.0 / 1.0.0 |
| 内置语种 | 10：`en_us`、`zh_cn`、`zh_tw`、`ja_jp`、`ko_kr`、`ru_ru`、`de_de`、`fr_fr`、`es_es`、`pt_br` |
| 键命名空间 | `unilogin.chat.*`、`unilogin.gui.*`、`unilogin.kick.*`、`unilogin.cmd.*`、`unilogin.error.*`（只允许这五个顶级命名空间；自定义键可追加在本命名空间内） |
| 状态 | 冻结；键名/占位符集合/颜色与按钮语法不可在 1.x 内破坏性变更（新增键为次版本） |

相关契约：`RUNTIME.md` §9（机制/回退/渲染）、§10（GUI/模式）、§7（日志脱敏）；`SCHEMA.md` 身份文案；`API.md`；`PROTOCOL.md` 的 `ResultCode` 0–37 与 `title`/`welcome`。

**硬性规则：源码中不得出现任何用户可见硬编码字符串**（聊天、提示、踢出、命令反馈、用法、GUI 标签/按钮/占位符/错误、倒计时、公告标题等全部经键渲染；日志/异常等非用户可见信息可用英文固定文本）。所有 10 语种必须覆盖下表**全部**键；缺键/占位符不一致在构建期即失败。`en_us` 是唯一语义基准，`zh_cn` 为等价参照；其余 8 语种的值由各分支语言资源提供，但必须与 `en_us` 同键、同占位符集合、同颜色/命令语义。

---

## 1. 10 个内置语种与资源文件映射

语言归一化：`locale.toLowerCase(Locale.ROOT).replace('-', '_')`（`zh-CN`/`zh_CN` → `zh_cn`）；统一以内部小写下划线码作为键/文件名。

| 内部 locale | 语言（自称） | 1.6.4–1.10.2 `.lang`（大写地区码） | 1.11–1.12.2 `.lang`（小写） | 1.13+ `.json` |
| :--- | :--- | :--- | :--- | :--- |
| `en_us` | English (US) | `en_US.lang` | `en_us.lang` | `en_us.json` |
| `zh_cn` | 简体中文 | `zh_CN.lang` | `zh_cn.lang` | `zh_cn.json` |
| `zh_tw` | 繁體中文 | `zh_TW.lang` | `zh_tw.lang` | `zh_tw.json` |
| `ja_jp` | 日本語 | `ja_JP.lang` | `ja_jp.lang` | `ja_jp.json` |
| `ko_kr` | 한국어 | `ko_KR.lang` | `ko_kr.lang` | `ko_kr.json` |
| `ru_ru` | Русский | `ru_RU.lang` | `ru_ru.lang` | `ru_ru.json` |
| `de_de` | Deutsch | `de_DE.lang` | `de_de.lang` | `de_de.json` |
| `fr_fr` | Français | `fr_FR.lang` | `fr_fr.lang` | `fr_fr.json` |
| `es_es` | Español | `es_ES.lang` | `es_es.lang` | `es_es.json` |
| `pt_br` | Português (Brasil) | `pt_BR.lang` | `pt_br.lang` | `pt_br.json` |

- **客户端资源**（`assets/unilogin/lang/…`）：只承载 `unilogin.gui.*` 与 `unilogin.error.*`（GUI 本地校验/结果展示需要）；按上表版本规则命名与格式：1.6.4–1.10.2 / 1.11–1.12.2 为 UTF-8 `key=value` `.lang`（`key` 即完整键，如 `unilogin.gui.button.login=登录`；本 Mod 以 UTF-8 读取，**不得依赖平台默认编码**）；1.13+ 为扁平 JSON `{"unilogin.gui.button.login":"登录"}`。文件语言码映射见上表。
- **服务端内嵌字典**（`assets/unilogin/i18n/<locale>.json` 或等效只读资源，由分支决定）：必须覆盖下表的**全部**键（chat/kick/cmd/error/gui 标题等；服务端也提供所有键以便自定义/扩展与 `title`/`welcome`）。服务端按玩家语言渲染聊天/踢出/命令反馈；纯原版客户端无需任何客户端资源即可正确显示。
- 服主覆写：`config/unilogin/lang/<locale>.json`（扁平 JSON；键名同表；`en_us.json` 等）。与内置**按 key 合并**（自定义优先，不整体替换）；可新增 locale（文件名归一化匹配即可）。非法 JSON/非字符串值 → 忽略该文件/该键 + WARN；未知键保留给服主但代码不引用；热重载 `/unilogin reload` 生效。
- 回退：`玩家语言（归一化）→ language.defaultLocale → en_us`；`en_us` 的每个键必须存在；运行期仍缺 → 记 ERROR，显示通用安全占位文本（`unilogin.error.generic`，绝不可显示裸键或 `unilogin.*` 字样）。`language.useClientLocale=false` 时跳过玩家语言。`ClientSettings` 迟到（1–5 ticks）→ 主线程刷新该玩家语言，后续消息即时用新语言。
- 服务端渲染语言：聊天/系统消息、踢出原因、命令反馈；控制台用 `defaultLocale`（`&` 颜色码去除或转纯文本）。客户端 GUI 控件由客户端资源 + 游戏语言渲染；服务端结果码在 GUI 内联展示时使用客户端资源中 `unilogin.error.*` 同一键（键名一致）。**命令字面量与参数（如 `/login <密码>`、`/unilogin purge <days> confirm`）不翻译**；语言中的占位符承载它们。

---

## 2. 模板语法、占位符、颜色与点击按钮

### 2.1 模板与占位符

- 值类型为字符串；`{name}` 为占位符（仅 ASCII 字母数字下划线）。占位符由服务端/客户端按事件上下文替换；**未知占位符保留字面**并仅调试 WARN；缺失值用 `unilogin.cmd.value.none`（"无"）或空串，按各键备注。占位符值替换后**不再进行占位符递归替换**；用户输入（用户名等）按纯文本插入并转义颜色/格式码（用户名中的 `&`/`§` 不生效；`SCHEMA` 用户名限制控制字符，`&`/`§` 按字面安全显示）。
- 占位符全集与格式：

| 占位符 | 类型/格式 | 说明 |
| :--- | :--- | :--- |
| `{prefix}` | 字符串 | 恒取 `unilogin.chat.prefix` 的值（含颜色码）；服务端替换；客户端 GUI 不使用 `{prefix}` |
| `{player}` | 字符串（纯文本） | 玩家 canonical 名或目标玩家名；`serverAnnouncement`/`welcome` 中为当前玩家名 |
| `{min}` / `{max}` | 整数 | 密码最小/最大长度（当前生效配置） |
| `{attempts}` | 整数 | 本连接剩余尝试次数（`remainingAttempts`） |
| `{seconds}` | 整数 | 剩余秒数（向上取整，≥0）；超时/倒计时/公告 |
| `{minutes}` | 整数 | 剩余分钟数（`ceil(ms/60000)`，最小 1） |
| `{millis}` | 整数 | 冷却剩余毫秒（`retryAfterMs`，1..5000） |
| `{limit}` | 整数 | 单 IP 注册上限（`maxAccountsPerIp`） |
| `{days}` | 整数 | purge 天数 |
| `{accounts}` / `{restores}` | 整数 | purge 删除的账号数 / 恢复快照行数 |
| `{count}` | 整数 | 被忽略或被列出项的数量 |
| `{keys}` | 字符串（纯文本、逗号分隔） | 配置键名列表（只含键名，绝不含值）；如 `storage.type,storage.jdbc.url` |
| `{value}` | 字符串 | 命令展示值（如 是/否/无/剩余分钟） |
| `{time}` | 字符串 | 人类可读 UTC 时间 `yyyy-MM-dd HH:mm:ss UTC`（来自 epoch ms；0 → `unilogin.cmd.value.never`） |
| `{ip}` | 字符串 | 生效 IP（纯文本；null → `unilogin.cmd.value.none`） |
| `{uuid}` | 字符串 | 规范 UUID 串（纯文本） |
| `{command}` | 字符串 | 可点击按钮 hover 中显示的命令（如 `/login gui`） |
| `{reason}` | 字符串（纯文本） | 已本地化的原因文本（仅需要组合的键；不用于 `unilogin.error.*` 自身） |
| `{usage}` | 字符串 | 已本地化的用法（`unilogin.cmd.usage.*` 的值；纯文本） |
| `{minDays}` | 整数 | purge 允许的最小天数 |
| `{clientVersion}` / `{serverVersion}` | 整数 | 协议版本号（通常为 1；不兼容时客户端显示本地值+服务端值） |
| `{guiButton}` | 渲染片段（特殊） | **仅服务端聊天模板使用**：客户端兼容（已收到兼容 ClientHello）且当前未认证时替换为 `unilogin.chat.button.gui` 的渲染结果；不兼容/未安装/1.6.4 无客户端时替换为空串（模板措辞须容忍空串；`guide.chatMode`/`guide.login` 已按句末可选片段设计）。不得递归二次渲染其他占位符。 |

- 占位符集合一致性：同一键在所有语种中的 `{...}` 集合必须与 `en_us` 完全一致（构建期脚本检查；`{guiButton}` 也不例外）。颜色/格式码必须逐字保留位置语义。
- 所有 `unilogin.error.*` 的 `{millis}`/`{minutes}`/`{min}`/`{max}`/`{limit}` 由收到 `ResultCode` 的上下文提供；`ERR_PASSWORD_TOO_SHORT` 必须带 `{min}`；`ERR_PASSWORD_TOO_LONG` 必须带 `{max}`；`RATE_LIMITED` 带 `{millis}`；`ERR_ACCOUNT_TEMP_BANNED`/`ERR_IP_TEMP_BANNED` 带 `{minutes}`；`ERR_REGISTER_IP_LIMIT` 带 `{limit}`（若上下文无值则用当前配置）。

### 2.2 颜色/格式码（`&`）

- 语言值使用 `&` + Minecraft 格式码：`0-9`、`a-f`（颜色）、`k`（随机）、`l`（粗体）、`m`（删除线）、`n`（下划线）、`o`（斜体）、`r`（重置）。
- 服务端渲染：1.6.4–1.12.2 → 转为 `§` 旧式格式串；1.13+ → 转 `Component`（保留颜色/样式）；Kick 文案按版本转对应聊天组件（1.7.10 `IChatComponent`、1.13+ Component）；控制台输出去除格式码或保留纯文本。`&` 后非格式码 → 按字面 `&` 输出；不存在 `&x` 十六进制扩展（v1 不支持）。
- 客户端 GUI 资源：值中允许 `&` 格式码（客户端自绘文本渲染器统一把 `&` → `§`/对应组件；`&` 不依赖原版 `.lang` 的格式解析）。**不要**在 GUI 键值里写 `§`（统一用 `&`）。
- 不提供 MiniMessage 等额外语法；`path`/`<...>` 等 `<` 符号不是标签，按字面输出（若某语言需要尖括号文本可用全角或转义；本表键值不用尖括号）。

### 2.3 可点击按钮语法 `[[label|/command]]`

- 仅用于聊天/系统消息键（`unilogin.chat.*`，非 GUI 键）；格式：`[[显示文本|/命令]]`。`|` 后必须是安全命令白名单之一：`/login gui`、`/<login 根命令> gui`、`/unilogin gui`、`/<unilogin 根命令> gui`（含配置别名；解析器按实际启用根/别名匹配，拒绝其他命令、换行、控制字符与嵌套 `[[`/`]]`）。`|` 前后不裁剪语义：`label` 可含 `&` 格式码与占位符；command 以单个 `/` 开头、无前导/尾随空白。
- 渲染：
  - 1.7.10–1.20.1（含 1.6.4 之外全部）且客户端为支持聊天点击的版本：渲染为可点击文本（`run_command`），hover 文案为 `unilogin.chat.clickHint`（`{command}` = 该命令）或等价组件；点击在客户端执行该命令（`/login gui` → 服务端重新下发 OpenGui）。纯原版 1.7.10+ 客户端也可用（聊天组件由服务端下发的 JSON/`IChatComponent` 携带 click 事件）。
  - 1.6.4：不支持点击 → 解析器将 `[[label|/command]]` 展开为纯文本 `label (/command)`（先移除 label 内颜色码或保留原样；命令必须可见），并保留整串颜色渲染；例如 `&b[[点此切回窗口登录|/login gui]]&r` → `&b点此切回窗口登录 (/login gui)&r`。
  - GUI/踢出屏幕不使用此语法；若出现在 GUI 键值中按字面显示（构建检查禁止）。
- 客户端自身发送的 `C2S_ClientHello`/`ModeSwitch` 与聊天按钮点击不改变客户端本地认证状态：一切以服务端结果/`ModeState` 为准。

---

## 3. 键表（en_us 基准 + zh_cn 参照）

> 说明：`\|` 是 Markdown 表格转义，**实际值中的字符是 `|`**。值两端的反引号仅为排版；实际字符串不含反引号。{...} 为占位符。`prefix` 键独立，所有 `{prefix}` 均引用它。

### 3.1 聊天与系统指引（`unilogin.chat.*`，服务端渲染）

| 键 | en_us | zh_cn | 占位符/说明 |
| :--- | :--- | :--- | :--- |
| `unilogin.chat.prefix` | `&8[&bUniLogin&8]&r ` | `&8[&bUniLogin&8]&r ` | 聊天前缀；末尾保留空格 |
| `unilogin.chat.guide.login` | `{prefix}&eLogin protection is enabled. Please enter &a/login <password>&e to log in. {guiButton}` | `{prefix}&e服务器已开启登录保护。请输入 &a/login <密码>&e 登录。{guiButton}` | `{guiButton}` 可为空；无客户端/降级后首次指引 |
| `unilogin.chat.guide.register` | `{prefix}&eThis account is not registered yet. Please enter &a/register <password> <confirm>&e (both entries must match).` | `{prefix}&e该账号尚未注册。请输入 &a/register <密码> <确认密码>&e 注册（两次密码需一致）。` | 未注册首次指引 |
| `unilogin.chat.guide.chatMode` | `{prefix}&eSwitched to chat-command login. Please enter &a/login <password>&e to log in. {guiButton}` | `{prefix}&e已切换为聊天框命令登录。请输入 &a/login <密码>&e 登录。{guiButton}` | GUI→CHAT 切换后/用户 `/login gui` 不适用时；`{guiButton}` 可为空 |
| `unilogin.chat.guide.reminder` | `{prefix}&eYou are not logged in yet ({seconds}s left). Please enter &a/login <password>&e.` | `{prefix}&e你仍未登录（剩余 {seconds} 秒），请输入 &a/login <密码>&e。` | 已注册、聊天模式定时提醒 |
| `unilogin.chat.guide.reminderRegister` | `{prefix}&eYou are not registered yet ({seconds}s left). Please enter &a/register <password> <confirm>&e.` | `{prefix}&e你仍未注册（剩余 {seconds} 秒），请输入 &a/register <密码> <确认密码>&e。` | 未注册、聊天模式定时提醒 |
| `unilogin.chat.button.gui` | `&b[[Click to switch back to window login\|/login gui]]&r` | `&b[[点此切回窗口登录\|/login gui]]&r` | 仅服务端；作为 `{guiButton}` 值；1.6.4 展开为 `点此切回窗口登录 (/login gui)` |
| `unilogin.chat.clickHint` | `Click to run {command}` | `点击执行 {command}` | 按钮 hover 文案 |
| `unilogin.chat.missingSlash` | `{prefix}&cYou cannot chat before logging in. To log in, please enter &a/login <password>&c (do not forget the leading /).` | `{prefix}&c未登录时无法聊天。如需登录，请输入 &a/login <密码>&c（不要忘记开头的 /）。` | 漏打 `/` 的未认证聊天；**不回显玩家输入** |
| `unilogin.chat.protocolMismatch` | `{prefix}&eYour client protocol ({clientVersion}) is not compatible with the server ({serverVersion}). Switched to chat-command login.` | `{prefix}&e客户端协议版本（{clientVersion}）与服务端（{serverVersion}）不兼容，已切换为聊天框命令登录。` | 客户端/服务端各显示一次（客户端用本地资源键）；不崩溃不锁界面 |
| `unilogin.chat.wait` | `{prefix}&7Verifying, please wait...` | `{prefix}&7正在验证，请稍候…` | 可选：提交后（在途）提示；去抖限频 |
| `unilogin.chat.register.success` | `{prefix}&aRegistration successful. You are now logged in.` | `{prefix}&a注册成功，已自动登录。` | `autoLoginOnRegister=true` 且已认证 |
| `unilogin.chat.register.successLoginRequired` | `{prefix}&aRegistration successful. Please enter &a/login <password>&e to log in.` | `{prefix}&a注册成功，请使用 &a/login <密码>&e 登录。` | `autoLoginOnRegister=false`（仅建档；无 AuthSuccess） |
| `unilogin.chat.login.success` | `{prefix}&aLogin successful. Welcome back!` | `{prefix}&a登录成功，欢迎回来！` | 聊天命令登录成功（GUI 成功由客户端关闭界面，可不发） |
| `unilogin.chat.logout.success` | `{prefix}&aYou have logged out. Please log in again.` | `{prefix}&a已登出，请重新登录。` | `/logout` 后锁定提示 |
| `unilogin.chat.changepassword.success` | `{prefix}&aPassword changed. All previous sessions have been revoked.` | `{prefix}&a密码修改成功，其他会话已失效。` | 玩家自助改密 |
| `unilogin.chat.bindpassword.success` | `{prefix}&aPassword bound. You will need to enter it on future logins.` | `{prefix}&a密码绑定成功，下次登录需要输入密码。` | 已认证 `PREMIUM_VERIFIED` 且 `password_hash IS NULL` 时 `/register` 可选绑密（`PREMIUM_OPTIONAL` 语义） |
| `unilogin.chat.unregister.success` | `{prefix}&aYour account has been deleted. You may register again to continue.` | `{prefix}&a账号已注销，如需继续游戏请重新注册。` | 自助 `/unregister` 成功后（已切回未认证） |

### 3.2 踢出原因（`unilogin.kick.*`，服务端渲染；不放点击按钮）

| 键 | en_us | zh_cn | 占位符/说明 |
| :--- | :--- | :--- | :--- |
| `unilogin.kick.timeout` | `Login timed out ({seconds}s). Please reconnect and log in.` | `登录超时（{seconds} 秒），连接已断开，请重新连接并登录。` | `ERR_IDLE_TIMEOUT` 26 |
| `unilogin.kick.tooManyAttempts` | `Too many failed password attempts. Connection closed.` | `密码错误次数过多，连接已断开，请重新连接后重试。` | `ERR_TOO_MANY_ATTEMPTS` 25（Kick） |
| `unilogin.kick.accountTempBanned` | `This account is temporarily banned due to too many failed logins. {minutes} minute(s) remaining.` | `该账号因多次登录失败已被临时封禁，剩余 {minutes} 分钟。` | 23；`{minutes}`=ceil |
| `unilogin.kick.ipTempBanned` | `Your IP is temporarily banned due to too many failed logins. {minutes} minute(s) remaining.` | `当前 IP 因多次登录失败已被临时封禁，剩余 {minutes} 分钟。` | 24 |
| `unilogin.kick.identityConflict` | `This username has a premium/offline identity conflict. Connection refused; please contact an administrator.` | `该用户名存在正版/离线身份冲突，本次连接被拒绝，请联系管理员处理。` | 27（含 `DENY_CONFLICT`/改名冲突/UUID 冲突等） |
| `unilogin.kick.premiumBoundOffline` | `This username is bound to a premium account and cannot be used in offline mode. Please join with a premium client.` | `该用户名已绑定正版账号，无法使用离线模式登录，请使用正版客户端进入。` | 27 的离线撞已绑定子情形（本地化原因区分） |
| `unilogin.kick.alreadyOnline` | `This account is already online on another connection. This connection was refused.` | `该账号已在其他连接登录，当前连接被拒绝。` | 防顶号：vanilla disconnect/接入阶段拒绝（按 PROTOCOL，不发 Kick 帧） |
| `unilogin.kick.storageUnavailable` | `Authentication service is temporarily unavailable. Please try again later.` | `认证服务暂时不可用，请稍后重试。` | 28 |
| `unilogin.kick.shuttingDown` | `The server is shutting down. Please try again later.` | `服务器正在关闭，请稍后重试。` | 29 |
| `unilogin.kick.restoreFailed` | `Could not safely restore your items or position. Login was blocked to protect your data; please contact an administrator.` | `无法安全恢复你的物品或位置数据，已阻止登录以保护数据，请联系管理员。` | 37；不含 NBT/内部细节 |
| `unilogin.kick.adminDisconnect` | `You were disconnected by an administrator.` | `你已被管理员断开连接。` | 32 通用 |
| `unilogin.kick.unregistered` | `Your account has been deleted by an administrator.` | `你的账号已被管理员注销。` | `/unilogin unregister` 在线目标（32 + 本键） |
| `unilogin.kick.passwordChanged` | `Your password was changed by an administrator. Please log in again with the new password.` | `你的密码已被管理员修改，请使用新密码重新登录。` | 管理员改密踢出（32 + 本键） |
| `unilogin.kick.registerDisabled` | `Registration is disabled and this account has no password yet. Please contact an administrator.` | `服务器已关闭注册，且你的账号尚未设置密码，请联系管理员。` | `allowRegistration=false` 且 `REQUIRE_ALL` 需首次设密的已存在正版账号：接入阶段 vanilla disconnect（无 Kick 帧） |
| `unilogin.kick.protocolMismatch` | `Your client protocol is incompatible with the server, so authentication cannot complete.` | `客户端与服务端协议版本不兼容，无法完成认证。` | 30/降级失败兜底（正常应降级聊天不踢） |
| `unilogin.kick.preauthDenied` | `Login was denied by a server extension. Please contact an administrator.` | `登录被服务器扩展拒绝，请联系管理员。` | 36（PreAuth 取消） |
| `unilogin.kick.internalError` | `An internal error occurred during authentication. Please try again later.` | `认证过程中发生内部错误，请稍后重试。` | 33/兜底 |
| `unilogin.kick.generic` | `Authentication failed. Connection closed.` | `认证失败，连接已断开。` | 未映射错误/通用兜底（禁止拼接异常原文/参数） |

### 3.3 命令用法与反馈（`unilogin.cmd.*`，服务端渲染）

| 键 | en_us | zh_cn | 占位符/说明 |
| :--- | :--- | :--- | :--- |
| `unilogin.cmd.usage.login` | `/login <password> or /login gui` | `/login <密码> 或 /login gui` | 用法（`{usage}` 值） |
| `unilogin.cmd.usage.register` | `/register <password> <confirm>` | `/register <密码> <确认密码>` | 用法 |
| `unilogin.cmd.usage.changepassword` | `/changepassword <oldPassword> <newPassword>` | `/changepassword <旧密码> <新密码>` | 用法 |
| `unilogin.cmd.usage.unregister` | `/unregister <password>` | `/unregister <密码>` | 用法 |
| `unilogin.cmd.usage.admin` | `/unilogin <register\|unregister\|changepassword\|forcelogin\|unban\|info\|binduuid\|migrate\|reload\|purge\|gui> ...` | `/unilogin <register\|unregister\|changepassword\|forcelogin\|unban\|info\|binduuid\|migrate\|reload\|purge\|gui> ...` | 用法（`\|` 为字面竖线） |
| `unilogin.cmd.usage.purge` | `/unilogin purge <days> [confirm]` | `/unilogin purge <days> [confirm]` | 用法 |
| `unilogin.cmd.help` | `&bUniLogin commands: &7/login <password>&f, &7/register <password> <confirm>&f, &7/logout&f, &7/changepassword <old> <new>&f, &7/unilogin gui&f; admins: &7/unilogin register\|unregister\|changepassword\|forcelogin\|unban\|info\|binduuid\|migrate\|reload\|purge` | `&bUniLogin 命令：&7/login <密码>&f、&7/register <密码> <确认密码>&f、&7/logout&f、&7/changepassword <旧密码> <新密码>&f、&7/unilogin gui&f；管理：&7/unilogin register\|unregister\|changepassword\|forcelogin\|unban\|info\|binduuid\|migrate\|reload\|purge` | `/unilogin` 无参/help |
| `unilogin.cmd.register.success` | `Account created for {player}.` | `已为玩家 {player} 创建账号。` | 管理员 register |
| `unilogin.cmd.unregister.success` | `Account of {player} has been deleted.` | `已注销玩家 {player} 的账号。` | 管理员 unregister |
| `unilogin.cmd.changepassword.success` | `Password of {player} changed; old password and all IP sessions are now invalid.` | `已修改玩家 {player} 的密码，旧密码与所有 IP 会话已失效。` | 管理员 changepassword |
| `unilogin.cmd.forcelogin.success` | `Player {player} has been force-logged in.` | `已强制放行玩家 {player}。` | 管理员 forcelogin |
| `unilogin.cmd.unban.account.success` | `Temporary ban and failure counters cleared for {player}.` | `已解除玩家 {player} 的临时封禁并清零失败计数。` | 管理员 unban 玩家 |
| `unilogin.cmd.unban.ip.success` | `Temporary ban cleared for IP {ip}.` | `已解除 IP {ip} 的临时封禁。` | 管理员 unban IP |
| `unilogin.cmd.unban.noop` | `&7Nothing to do: no active temporary ban for the target.` | `&7目标当前没有生效的临时封禁，无需处理。` | 幂等 no-op |
| `unilogin.cmd.binduuid.success` | `Player {player} is now bound to UUID {uuid} and marked as premium.` | `已将玩家 {player} 绑定到 UUID {uuid}，并标记为正版身份。` | 管理员 binduuid |
| `unilogin.cmd.migrate.success` | `Player {player} has been migrated and bound to UUID {uuid}.` | `已将玩家 {player} 迁移并绑定到 UUID {uuid}。` | 管理员 migrate |
| `unilogin.cmd.reload.success` | `&aConfiguration and language files reloaded.` | `&a配置与语言已重新加载。` | 管理员 reload 成功 |
| `unilogin.cmd.reload.ignored` | `&e{count} invalid configuration key(s) ignored: {keys}` | `&e已忽略 {count} 个非法配置键：{keys}` | 仅键名、不含值 |
| `unilogin.cmd.reload.restartRequired` | `&eThese settings take effect after restart: {keys}` | `&e以下配置需重启后生效：{keys}` | 仅键名 |
| `unilogin.cmd.purge.prompt` | `&eThis will delete accounts inactive for {days} day(s) and their pending restore snapshots. To confirm, enter &a/unilogin purge {days} confirm&e within {seconds} seconds.` | `&e即将清理 {days} 天前不活跃的账号（同时移除其暂存恢复快照）。请在 {seconds} 秒内输入 &a/unilogin purge {days} confirm&e 确认。` | 首次 purge 提示；不删除 |
| `unilogin.cmd.purge.success` | `&aPurge complete: {accounts} account(s) deleted, {restores} restore snapshot(s) removed.` | `&a清理完成：删除账号 {accounts} 个，清理恢复快照 {restores} 条。` | 成功 |
| `unilogin.cmd.purge.none` | `&7No accounts matched the purge criteria.` | `&7没有符合条件的账号需要清理。` | 无匹配 |
| `unilogin.cmd.purge.partial` | `&ePurge partially completed: {accounts} account(s) and {restores} snapshot(s) removed; an error occurred, you may retry.` | `&e清理部分完成：已删除账号 {accounts} 个、恢复快照 {restores} 条；发生错误，可重试。` | 中途失败；已提交批次生效 |
| `unilogin.cmd.gui.unavailable` | `{prefix}&eWindow login is unavailable (no UniLogin client or incompatible protocol). Please use &a/login <password>&e.` | `{prefix}&e当前客户端未安装 UniLogin 或协议不兼容，无法打开窗口登录，请使用 &a/login <密码>&e。` | `/login gui`、`/unilogin gui` 回复 |
| `unilogin.cmd.gui.alreadyAuthenticated` | `{prefix}&aYou are already logged in.` | `{prefix}&a你已登录，无需再次打开登录窗口。` | `/login gui` 已认证时 |
| `unilogin.cmd.info.header` | `&bUniLogin account info: &f{player}` | `&bUniLogin 账号信息：&f{player}` | 管理员 info |
| `unilogin.cmd.info.registered` | `Registered: {value}` | `注册状态：{value}` | value = `value.yes/no` |
| `unilogin.cmd.info.source` | `Auth source: {value}` | `身份来源：{value}` | `OFFLINE`/`PREMIUM_VERIFIED`/`UNKNOWN` 原样值（协议枚举，不翻译） |
| `unilogin.cmd.info.uuid` | `UUID: {value}` | `UUID：{value}` | 1.7.10+ 绑定 `uuid`，否则 `offline_uuid`；1.6.4 = `value.none` |
| `unilogin.cmd.info.register` | `Registered at/IP: {time} / {ip}` | `注册时间/IP：{time} / {ip}` | 管理员代注册 IP 显示 `-` |
| `unilogin.cmd.info.lastLogin` | `Last login: {time} / {ip}` | `最近登录：{time} / {ip}` | 从未 → `value.never` / `value.none` |
| `unilogin.cmd.info.failures` | `Failed attempts: {count}` | `失败次数：{count}` | 当前账号失败计数 |
| `unilogin.cmd.info.ban` | `Temporary ban: {value}` | `临时封禁：{value}` | `value.none` 或 `value.banRemaining` |
| `unilogin.cmd.info.session` | `IP session: {value}` | `IP 会话：{value}` | `value.sessionNone` 或 `value.sessionActive` |
| `unilogin.cmd.value.yes` | `yes` | `是` | info 值 |
| `unilogin.cmd.value.no` | `no` | `否` | info 值 |
| `unilogin.cmd.value.none` | `none` | `无` | 通用空值 |
| `unilogin.cmd.value.never` | `never` | `从未` | 时间 0 |
| `unilogin.cmd.value.banRemaining` | `{minutes} minute(s) remaining` | `剩余 {minutes} 分钟` | info ban 值 |
| `unilogin.cmd.value.sessionNone` | `none` | `无` | info session 值 |
| `unilogin.cmd.value.sessionActive` | `active until {time}` | `有效，到期时间 {time}` | info session 值 |

### 3.4 客户端 GUI 文案（`unilogin.gui.*`；客户端资源 + 服务端 `title` 使用）

| 键 | en_us | zh_cn | 占位符/说明 |
| :--- | :--- | :--- | :--- |
| `unilogin.gui.title` | `UniLogin` | `UniLogin` | **Challenge.title 来源**：本地化纯文本（去 `&` 颜色码后 ≤128 UTF-8 字节）；客户端窗口标题基准 |
| `unilogin.gui.title.login` | `Login - UniLogin` | `登录 - UniLogin` | 登录界面标题 |
| `unilogin.gui.title.register` | `Register - UniLogin` | `注册 - UniLogin` | 注册界面标题 |
| `unilogin.gui.title.setPassword` | `Set Password - UniLogin` | `设置密码 - UniLogin` | `REQUIRE_ALL` 首次设密/可选绑密界面标题 |
| `unilogin.gui.subtitle.login` | `Enter your password to continue` | `请输入密码以继续游戏` | 登录副标题 |
| `unilogin.gui.subtitle.register` | `First time here? Create your login password` | `首次进入服务器，请设置你的登录密码` | 注册副标题 |
| `unilogin.gui.subtitle.setPassword` | `Set a login password for your premium account` | `请为你的正版账号设置登录密码` | 首次设密副标题 |
| `unilogin.gui.field.password` | `Password` | `密码` | 输入框标签 |
| `unilogin.gui.field.confirmPassword` | `Confirm Password` | `确认密码` | 输入框标签 |
| `unilogin.gui.placeholder.password` | `Enter password` | `输入密码` | 占位提示 |
| `unilogin.gui.placeholder.confirmPassword` | `Enter password again` | `再次输入密码` | 占位提示 |
| `unilogin.gui.button.login` | `Login` | `登录` | 提交按钮 |
| `unilogin.gui.button.register` | `Register` | `注册` | 提交按钮 |
| `unilogin.gui.button.setPassword` | `Set Password` | `设置密码` | 提交按钮 |
| `unilogin.gui.button.disconnect` | `Disconnect` | `断开连接` | 断开按钮（始终可用） |
| `unilogin.gui.button.switchToChat` | `Switch to chat-command login` | `切换为聊天框命令登录` | 显式切换按钮（GUI→CHAT） |
| `unilogin.gui.button.showPassword` | `Show password` | `显示密码` | 明文/掩码切换（显示态） |
| `unilogin.gui.button.hidePassword` | `Hide password` | `隐藏密码` | 明文/掩码切换（隐藏态） |
| `unilogin.gui.label.passwordRules` | `Length {min}-{max}; allowed: letters, digits and _ . - ! @ # % ^ & * + = ?` | `长度 {min}–{max} 位；仅允许字母、数字及 _ . - ! @ # % ^ & * + = ?` | 实时策略提示；两占位符 |
| `unilogin.gui.label.remainingAttempts` | `Attempts left: {attempts}` | `剩余尝试次数：{attempts}` | 来自 Challenge/结果 |
| `unilogin.gui.label.countdown` | `Time left: {seconds}s` | `剩余时间：{seconds} 秒` | 倒计时条文本 |
| `unilogin.gui.label.welcome` | `Welcome, {player}!` | `欢迎，{player}！` | 欢迎区（`welcome` 公告显示在下方/上方；纯文本） |
| `unilogin.gui.tooltip.showPassword` | `Toggle password visibility` | `切换密码显示/隐藏` | hover |
| `unilogin.gui.tooltip.disconnect` | `Disconnect from the server` | `断开与服务器的连接` | hover |
| `unilogin.gui.tooltip.switchToChat` | `Close this window and log in with chat commands` | `关闭窗口并改用聊天命令登录` | hover |
| `unilogin.gui.error.emptyPassword` | `Please enter a password.` | `请输入密码。` | 本地校验 |
| `unilogin.gui.error.emptyConfirm` | `Please enter the password again.` | `请再次输入密码。` | 本地校验 |
| `unilogin.gui.error.confirmMismatch` | `The two passwords do not match.` | `两次输入的密码不一致。` | 本地校验（`ERR_CONFIRM_MISMATCH` 本地对应键） |
| `unilogin.gui.error.policy` | `Password must be {min}-{max} characters and use only allowed characters.` | `密码需为 {min}–{max} 位，且只能包含允许的字符。` | 本地预检失败（服务端仍独立校验） |
| `unilogin.gui.error.username` | `Password must not equal your username.` | `密码不能与用户名相同。` | 本地预检 |
| `unilogin.gui.error.submitting` | `Submitting, please wait...` | `正在提交，请稍候…` | 在途态 |
| `unilogin.gui.notice.waiting` | `Waiting for server response...` | `正在等待服务器响应…` | 等待 Challenge/结果 |
| `unilogin.gui.notice.protocolMismatch` | `Client and server protocols are incompatible. Switched to chat-command login.` | `客户端与服务端协议版本不兼容，已切换为聊天框命令登录。` | 客户端一次性提示 |

### 3.5 错误键（`unilogin.error.*`；服务端 + 客户端资源均需完整；ResultCode 0–37 映射）

| 键 | en_us | zh_cn | 占位符/映射 |
| :--- | :--- | :--- | :--- |
| `unilogin.error.generic` | `Something went wrong. Please try again.` | `操作失败，请稍后重试。` | 兜底（未知错误/仍缺键） |
| `unilogin.error.invalid_password` | `Incorrect password.` | `密码错误。` | code 1；空密码登录亦按 1 |
| `unilogin.error.not_registered` | `This account is not registered yet. Use /register <password> <confirm> first.` | `该账号尚未注册，请先使用 /register <密码> <确认密码> 注册。` | 2 |
| `unilogin.error.already_registered` | `This account is already registered. Please log in.` | `该账号已注册，请直接登录。` | 3 |
| `unilogin.error.password_too_short` | `Password is too short: at least {min} characters required.` | `密码过短：至少需要 {min} 位。` | 4；`{min}` |
| `unilogin.error.password_too_long` | `Password is too long: at most {max} characters allowed.` | `密码过长：最多允许 {max} 位。` | 5；`{max}` |
| `unilogin.error.password_charset` | `Password contains forbidden characters. Allowed: letters, digits and _ . - ! @ # % ^ & * + = ?` | `密码包含不允许的字符，仅可使用字母、数字及 _ . - ! @ # % ^ & * + = ?。` | 6 |
| `unilogin.error.password_equals_username` | `Password must not equal your username.` | `密码不能与用户名相同。` | 7 |
| `unilogin.error.password_weak` | `This password is too common. Please choose a stronger one.` | `密码过于常见，请更换更强的密码。` | 8 |
| `unilogin.error.confirm_mismatch` | `The two passwords do not match.` | `两次输入的密码不一致。` | 9（v1 线缆预留；GUI 本地/命令） |
| `unilogin.error.username_mismatch` | `The submitted username does not match this connection.` | `提交的用户名与当前连接不一致。` | 10 |
| `unilogin.error.rate_limited` | `Too many attempts. Please wait {millis} ms and try again.` | `操作过于频繁，请在 {millis} 毫秒后重试。` | 11；`{millis}` |
| `unilogin.error.in_flight` | `A verification is already in progress. Please wait.` | `上一次验证仍在进行，请稍候。` | 12 |
| `unilogin.error.server_busy` | `The server is busy. Please try again shortly.` | `服务器正忙，请稍后重试。` | 13 |
| `unilogin.error.nonce_invalid` | `This authentication request is invalid. Please submit again.` | `认证请求已失效，请重新提交。` | 14 |
| `unilogin.error.nonce_expired` | `This authentication request has expired. Please submit again.` | `认证请求已超时，请重新提交。` | 15 |
| `unilogin.error.nonce_replayed` | `This authentication request was already used. Please submit again.` | `认证请求已被使用，请重新提交。` | 16 |
| `unilogin.error.decrypt_failed` | `Could not verify the authentication data. Please submit again.` | `认证数据校验失败，请重新提交。` | 17 |
| `unilogin.error.bad_request` | `Malformed authentication request.` | `认证请求格式错误。` | 18 |
| `unilogin.error.unsupported_action` | `Unsupported authentication action.` | `不支持的认证操作。` | 19 |
| `unilogin.error.already_authenticated` | `You are already logged in.` | `你已登录，无需重复操作。` | 20 |
| `unilogin.error.register_disabled` | `Registration is currently disabled on this server.` | `服务器已关闭注册。` | 21 |
| `unilogin.error.register_ip_limit` | `Too many accounts have been registered from this IP (limit: {limit}).` | `当前 IP 注册账号数已达上限（{limit} 个）。` | 22；`{limit}` |
| `unilogin.error.account_temp_banned` | `This account is temporarily banned due to too many failed logins. {minutes} minute(s) remaining.` | `该账号因多次登录失败已被临时封禁，剩余 {minutes} 分钟。` | 23；`{minutes}` |
| `unilogin.error.ip_temp_banned` | `This IP is temporarily banned due to too many failed logins. {minutes} minute(s) remaining.` | `当前 IP 因多次登录失败已被临时封禁，剩余 {minutes} 分钟。` | 24；`{minutes}` |
| `unilogin.error.too_many_attempts` | `Too many failed attempts. Please reconnect and try again.` | `密码错误次数过多，请重新连接后再试。` | 25 |
| `unilogin.error.idle_timeout` | `Login timed out. Please reconnect.` | `登录超时，请重新连接。` | 26 |
| `unilogin.error.identity_conflict` | `This username has a premium/offline identity conflict. Please contact an administrator.` | `该用户名存在身份冲突（正版/离线），请联系管理员处理。` | 27（含 `premium_bound_offline` 的文字可复用 `unilogin.kick.premiumBoundOffline`；GUI/聊天用本键或更具体踢出键） |
| `unilogin.error.storage_unavailable` | `Authentication service is temporarily unavailable. Please try again later.` | `认证服务暂时不可用，请稍后重试。` | 28 |
| `unilogin.error.shutting_down` | `The server is shutting down.` | `服务器正在关闭。` | 29 |
| `unilogin.error.protocol_version` | `Client and server protocols are incompatible.` | `客户端与服务端协议版本不兼容。` | 30 |
| `unilogin.error.protocol_violation` | `The protocol request was invalid. Connection closed.` | `协议请求不合规，连接已断开。` | 31 |
| `unilogin.error.admin_disconnect` | `You were disconnected by an administrator.` | `你已被管理员断开连接。` | 32 |
| `unilogin.error.internal_error` | `An internal error occurred during authentication. Please try again later.` | `认证过程中发生内部错误，请稍后重试。` | 33 |
| `unilogin.error.unsupported_message` | `Unsupported protocol message.` | `不支持的协议消息。` | 34 |
| `unilogin.error.invalid_state` | `This action is not allowed in the current state.` | `当前状态不允许此操作。` | 35 |
| `unilogin.error.preauth_denied` | `Login was denied by a server extension. Please contact an administrator.` | `登录被服务器扩展拒绝，请联系管理员。` | 36 |
| `unilogin.error.restore_failed` | `Could not safely restore your items or position. Login was blocked to protect your data; please contact an administrator.` | `无法安全恢复你的物品或位置数据，已阻止登录以保护数据，请联系管理员。` | 37 |
| `unilogin.error.not_authenticated` | `Please log in before using this command.` | `请先登录后再使用该命令。` | 本地命令（不上线缆） |
| `unilogin.error.no_permission` | `You do not have permission to use this command.` | `你没有权限执行该命令。` | 本地 |
| `unilogin.error.player_only` | `This command can only be used by a player.` | `该命令只能由玩家执行。` | 本地 |
| `unilogin.error.command_not_allowed` | `You cannot use this command before logging in.` | `未登录时不允许使用该命令。` | 未认证命令白名单拦截（可选提示；`/msg` 等静默或提示） |
| `unilogin.error.invalid_argument` | `Invalid argument.` | `参数不合法。` | 本地 |
| `unilogin.error.target_not_found` | `Target player or account not found.` | `找不到目标玩家或账号。` | 本地 |
| `unilogin.error.target_not_online` | `The target player is not online.` | `目标玩家不在线。` | 本地 |
| `unilogin.error.uuid_in_use` | `That UUID is already bound to another account.` | `该 UUID 已被其他账号绑定。` | 本地 |
| `unilogin.error.uuid_already_bound` | `The target account is already bound to another UUID.` | `目标账号已绑定其他 UUID。` | 本地 |
| `unilogin.error.no_pending_migration` | `No pending migration exists for this player, or it has expired.` | `该玩家没有待处理的迁移请求，或请求已过期。` | 本地 |
| `unilogin.error.confirm_required` | `Confirmation required. Start the action again and confirm within the time limit.` | `需要二次确认：请重新发起操作并在时限内确认。` | 本地（purge 确认失败/过期/不一致） |
| `unilogin.error.not_supported` | `This operation is not supported on this version.` | `当前版本不支持该操作。` | 本地（如 1.6.4 的 binduuid/migrate） |
| `unilogin.error.usage` | `Invalid arguments. Usage: {usage}` | `参数数量或格式错误。用法：{usage}` | 本地；`{usage}` = `unilogin.cmd.usage.*` 的值 |
| `unilogin.error.purge_min_days` | `Days must be at least {minDays}.` | `清理天数不能小于 {minDays}。` | 本地 |

> 错误键选择：线缆 `ResultCode` 直接按上表映射；`ERR_IDENTITY_CONFLICT` 的 `premium_bound_offline` 子情形优先用 `unilogin.kick.premiumBoundOffline`（聊天/踢出/GUI 内联）；`ERR_CONFIRM_MISMATCH`(9) 仅客户端本地使用 `unilogin.gui.error.confirmMismatch`/`unilogin.error.confirm_mismatch`；`ERR_TOO_MANY_ATTEMPTS`(25)、`ERR_IDLE_TIMEOUT`(26)、`ERR_ADMIN_DISCONNECT`(32) 等作为 Kick reason 时用 `unilogin.kick.*` 对应键。GUI 展示服务端错误时：客户端优先用本地资源同键 `unilogin.error.*`；若客户端资源缺该键 → 回退服务端下发的已本地化文本（若协议提供）/`unilogin.error.generic`，绝不显示裸键。

---

## 4. 渲染与版本规则（与 RUNTIME §9/§10 一致）

1. **服务端渲染**（聊天/系统消息/命令反馈/踢出）：从当前字典按“玩家语言→defaultLocale→en_us”取键 → 替换占位符（用户输入转义）→ 解析 `&` 格式码与 `[[...|...]]`（1.7.10+ 点击/1.6.4 展开）→ 按版本构造聊天组件（1.6.4–1.12.2 `IChatComponent`/`§`；1.13+ Component JSON）发送；踢出同理（不含可点击命令时用纯文本+样式；点击按钮键不得用于 kick 模板）。
2. **纯原版客户端**：服务端下发的聊天组件/JSON 原生可显示（1.7.10+ 可点击系统消息由服务端构造；1.6.4 展开为文字命令提示）；无需客户端资源。`/login gui` 对纯原版给 `unilogin.cmd.gui.unavailable`；聊天指引本身始终带 `&a/login <密码>` 命令文本，确保纯原版也能操作。
3. **客户端 GUI**：控件文案/占位符/按钮/提示/本地校验/服务端错误内联全部取自客户端资源（`unilogin.gui.*`、`unilogin.error.*`）；语言随游戏语言与 ClientSettings；缺失键回退 `en_us` 客户端资源；再缺 → 通用占位（不得裸键）。GUI 不识别的 `&` 之外语法按字面输出。
4. **`title` / `welcome` 与 Challenge 对齐**：`S2C Challenge.title` = 当前玩家语言（或 defaultLocale）的 `unilogin.gui.title` 的**纯文本投影**（去除 `&` 颜色/格式码、去换行、截断到 ≤128 UTF-8 字节）；`welcome` = `language.serverAnnouncement` 的纯文本投影（去 `&` 码、替换 `{player}`；≤512 UTF-8 字节；允许 `\n`；空公告 → 0 字节）；客户端 GUI 以纯文本显示，不解析 `§`/`&`；聊天指引中的 `serverAnnouncement` 可按 `&` 颜色渲染（RUNTIME §2.1）。`serverAnnouncement` 为服主原文（不翻译）。
5. **提醒规则（RUNTIME 勘误口径）**：`protocol.chatReminderIntervalSeconds=0` 仅禁用**重复提醒**；首次聊天指引（`guide.login`/`guide.register`，以及 GUI→CHAT 切换后的 `guide.chatMode`）始终发送；默认 10s 重复提醒使用 `guide.reminder`/`guide.reminderRegister` 并按当前剩余秒数刷新。超时踢出用 `unilogin.kick.timeout`（不是 reminder）。
6. **默认值相关文案**：密码规则提示的 `{min}/{max}` 必须取当前生效配置（Challenge 携带值或本地配置默认），不得写死 6/64；`{attempts}` 取 Challenge/结果中的 `remainingAttempts`；倒计时取 `authTimeoutSeconds`。
7. **命令反馈路由**：玩家 → 私密系统消息（不广播）；控制台 → 纯文本（可去色）；`/unilogin info` 输出仅发送给执行者且逐行使用 `info.*` 键；管理员命令被拒（无权限/目标不存在/参数错误）使用 `unilogin.error.*` 本地键，不回显密码参数；不回显任何哈希/盐/连接凭据。
8. **缺失/非法值**：内置字典加载时校验 10 语种键集合 = 本表键集合、占位符集合一致、无控制字符（`\n` 仅允许于 `welcome`，不在语言值内）、长度 ≤ 4096 字符/值（超过 → 构建失败）；自定义覆写允许任意键字符串（≤4096），非法类型忽略；未知/缺失占位符按 §2.1。`<`/`>`/`§` 不要求特殊转义（`&` 才是格式码）；但语言值不得包含 ASCII 控制字符（除 `\n` 仅用于公告配置，不在键表值中）。
9. **测试**：每个分支必须自动化验证：10 语种键集合完整、占位符集合一致（对比 en_us）、`&`/按钮语法解析（1.6.4 展开、1.7.10+ 点击、1.20.1 Component）、三级回退（未知 locale → defaultLocale → en_us，绝不裸键）、ClientSettings 迟到刷新、`/unilogin reload` 语言热更新、自定义覆写/新增 locale、kick/chat/cmd 全部走键（可篡改字典值验证生效）、`serverAnnouncement`→`welcome` 纯文本投影、`title` ≤128B、默认值文案随配置变化；以及 10 语种下资源文件命名映射符合 §1（1.6.4–1.10.2 大写 `.lang`、1.11–1.12.2 小写 `.lang`、1.13+ `.json`）。
10. **CI/构建检查**：`i18n-check` 脚本必须作为构建一部分（或测试）运行：① 10 个内置 locale 键集合完全一致且 = 本文件 catalog；② 占位符集合逐键一致；③ 颜色码合法（仅 `&`+`0-9a-fk-or`）；④ `[[...|...]]` 仅出现在 `unilogin.chat.*`，command 在白名单内；⑤ GUI 键不含 `[[`；⑥ `unilogin.error.*` 覆盖 ResultCode 0–37 映射（0 除外）与本地命令错误；⑦ 客户端 `.lang`/`.json` 资源键覆盖 `gui.*` + `error.*` 的全部键；⑧ `unilogin.gui.title` 纯文本投影 ≤128B。任一项失败 → 构建失败。

---

## 5. 语种覆盖检查清单（10/10 必须全灰）

| locale | `.lang` 大写版本 | `.lang` 小写版本 | `.json` 版本 | `gui.*` | `error.*` | `chat.*`/`kick.*`/`cmd.*` |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| en_us | 必须 | 必须 | 必须 | 10 | 10 | 10 |
| zh_cn | 必须 | 必须 | 必须 | 10 | 10 | 10 |
| zh_tw | 必须 | 必须 | 必须 | 10 | 10 | 10 |
| ja_jp | 必须 | 必须 | 必须 | 10 | 10 | 10 |
| ko_kr | 必须 | 必须 | 必须 | 10 | 10 | 10 |
| ru_ru | 必须 | 必须 | 必须 | 10 | 10 | 10 |
| de_de | 必须 | 必须 | 必须 | 10 | 10 | 10 |
| fr_fr | 必须 | 必须 | 必须 | 10 | 10 | 10 |
| es_es | 必须 | 必须 | 必须 | 10 | 10 | 10 |
| pt_br | 必须 | 必须 | 必须 | 10 | 10 | 10 |

（"10" = 覆盖该语种所需全部资源文件；服务端字典覆盖全部键，客户端资源至少覆盖 `gui.*` 与 `error.*`。`en_us`/`zh_cn` 的逐键值见 §3；其余 8 语种以 `en_us` 为语义基准翻译，不得缺键、不得改变占位符集合、命令字面量/协议枚举值保持原文。）
