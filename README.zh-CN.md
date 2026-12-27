# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · **简体中文** · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 用途

UniLogin 是一款适用于 Minecraft Java 版 1.6.4（Forge 9.11.1.1345）的服务器权威型登录与注册模组。它会让所有未认证或未注册的玩家保持锁定，直到其完成注册或登录，从而保护离线模式与混合认证服务器免受未经授权的游玩。

同一个 Universal Jar 安装在服务端，并可选择安装到客户端。客户端附加组件是可选的：原版客户端完全可以通过聊天命令完成认证。

- 通过聊天命令或可选的游戏内 GUI 完成注册与登录。
- 加密的认证协议；密码仅以加盐哈希形式存储。
- 可配置的玩家隔离、尝试次数上限、认证超时、账户/IP 临时封禁、IP 会话、审计日志、本地化以及管理命令。
- 版本：Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · 模组版本 1.0.0。
- 产物：`UniLogin-1.0.0-1.6.4-Forge.jar`。

## 使用方法

### 安装

1. 安装 Minecraft 1.6.4 与 Forge 9.11.1.1345。
2. 将 `UniLogin-1.0.0-1.6.4-Forge.jar` 放入服务端的 `mods/` 目录。这单个文件即同时是服务端与客户端构建。
3. 如需使用可选的登录 GUI，请将同一个 jar 也放入客户端的 `mods/` 目录。
4. 启动服务器。首次启动时，UniLogin 会在 `config/unilogin/` 下创建其配置与数据库。

此分支仅包含服务端：没有客户端 GUI。请使用聊天命令进行注册与登录；此版本中服务器会发送基于聊天的提醒。

### 首次连接

默认隔离模式为 `lockdown`：玩家会留在原来的位置与游戏模式，在完成认证前无法移动或交互。此 Minecraft 版本不提供 `void`（不支持数据包自定义维度）；即使显式设置为 `void`，也会回退到 `lockdown`。

- 在聊天中注册：`/register <password> <confirm>`。
- 在聊天中登录：`/login <password>`（别名：`/l <password>`）。
- 安装客户端附加组件后，`/login gui`（或提示）会打开登录界面。该界面可切换到聊天命令，或断开连接。
- 认证成功后，玩家会回到原来的位置与游戏模式，并可正常移动与交互。
- `/logout` 会使玩家回到锁定状态。
- 默认认证超时为 60 秒，默认尝试次数上限为 3。

### 命令

| 命令 | 说明 |
|---|---|
| `/register <password> <confirm>` | 创建账户并登录。 |
| `/login <password>`, `/l <password>` | 使用密码登录。 |
| `/login gui`, `/unilogin gui` | 打开登录界面（需要客户端附加组件）。 |
| `/logout` | 登出并回到锁定状态。 |
| `/changepassword <old> <new>` | 修改账户密码。 |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | 管理员命令（默认权限等级为 4）。 |

- 密码长度为 6–64 个字符，可包含字母、数字以及 `_ . - ! @ # % ^ & * + = ?`。密码不得与用户名相同，也不得出现在内置的常见密码列表中。
- 配置：`config/unilogin/config.json`。其中涵盖认证超时与尝试次数、隔离模式、提醒的显示与间隔、存储、封禁、会话、本地化及相关选项。重启服务器或运行 `/unilogin reload` 以应用受支持的更改。
- 存储：默认在 `config/unilogin/` 下使用 SQLite；也支持通过配置使用 H2、MySQL/MariaDB 与 PostgreSQL。

## 工作原理

- **服务器权威。** 账户状态、挑战、截止时间、尝试计数器与封禁均保存在服务端。客户端 GUI 仅用于显示；服务器从不信任客户端提供的“已认证”标记。
- **加密交换。** 原版加入流程完成后，服务器通过 `unilogin:auth` 自定义负载发送加密挑战。客户端以受 RSA-2048 OAEP-SHA-256 与 AES-128-GCM 保护的请求进行响应；请求 ID、关联数据与一次性随机数可防止重放。密码以 `bcrypt-sha256` 哈希存储。
- **隔离。** 未认证玩家会在正常游戏开始前被锁定。在 `void` 模式下，模组使用纯数据包维度（`unilogin:void`；不进行 Java 维度注册），将玩家以 SPECTATOR 模式置于私有锚点，并冻结其移动与交互。在 `lockdown` 模式下，玩家留在原来的位置与游戏模式，所有移动、交互与容器访问均被阻止。允许转动鼠标视角；任何位置偏离都会被立即拉回。
- **锁定状态下的隐私与恢复。** 锁定期间，其他玩家的 Tab 列表、计分板、队伍与 Boss 血条元数据以及聊天都会被隐藏，屏幕上会持续显示标题/副标题/动作栏提醒。认证完成后，原位置、游戏模式与元数据会被恢复；`/logout` 会再次将其隐藏。重连恢复会将滞留在 void 中的玩家送回安全位置。
- **聊天与 GUI。** 服务器通过聊天命令与本地化的原版标题/动作栏消息驱动同一流程。如果安装了客户端附加组件，`/login gui` 会打开登录界面；否则聊天流程仍然完全可用。
- **兼容性。** 对于同一 Minecraft 版本，Forge、Fabric 与 NeoForge 构建（若提供）共享 Protocol 1、Schema 1 与 API 1.0.0，因此同一套账户与数据库可跨加载器使用。不同 Minecraft 版本之间无法在协议层互通。客户端附加组件必须与服务端的 Minecraft 版本和加载器一致。

## 构建

- 要求：**JDK 8 (Gradle 9.5.0 needs a modern launcher JDK)**、仓库中包含的 Gradle wrapper（Gradle 9.5.0），以及首次构建时下载 Minecraft/加载器依赖所需的网络访问。
- 构建 Universal Jar：

```bash
./gradlew clean build
```

在 Windows 上使用 `gradlew.bat clean build`。

- 结果：`build/libs/UniLogin-1.0.0-1.6.4-Forge.jar` —— 唯一的产物，即同时用于服务端与客户端的 Universal Jar。
- 使用 `./gradlew test` 运行测试。

## 许可证

MITNC-1.0 —— 参见 [LICENSE](LICENSE)。

jar 中捆绑的第三方组件及其许可证列于 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
