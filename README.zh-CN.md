# UniLogin — Minecraft 1.21.11 Fabric

[English](README.md) · **简体中文** · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 用途

UniLogin 是一款适用于 Minecraft Java 版 1.21.11（Fabric 0.20.1）的服务器权威型登录与注册模组。它会让所有未认证或未注册的玩家保持锁定，直到其完成注册或登录，从而保护离线模式与混合认证服务器免受未经授权的游玩。

在服务端安装 Universal Jar 后，玩家无需在客户端安装 UniLogin 即可使用聊天命令完成认证。

- 通过聊天命令或可选的游戏内 GUI 完成注册与登录。
- 服务端保存密码的 `bcrypt-sha256` 加盐哈希值。
- 可配置的玩家隔离、尝试次数上限、认证超时、账户/IP 临时封禁、IP 会话、审计日志、本地化以及管理命令。
- 版本：Minecraft 1.21.11 · Fabric 0.20.1 · Java 21 · 模组版本 1.0.0。
- [下载](https://github.com/Codfish789/UniLogin/releases/tag/1.21.11-Fabric) · [`UniLogin-1.0.0-1.21.11-Fabric.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.21.11-Fabric/UniLogin-1.0.0-1.21.11-Fabric.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.21.11-Fabric/SHA256SUMS.txt)

安装前，请核对 JAR 文件的 SHA-256 与附件 `SHA256SUMS.txt` 中的值是否一致。升级前请先停服，同时备份世界存档、配置和数据库。

专用服务器启用 `online-mode=true` 时，UniLogin 默认跳过自身登录验证。请保留 `server.properties` 中的这一设置。如需额外验证密码，首次启动后在 `config/unilogin/config.json` 中将 `auth.enableInOnlineMode` 设为 `true`。同时将 `premium.policy` 从默认的 `"PREMIUM_AUTO_PASS"` 改为 `"REQUIRE_ALL"`。

## 使用方法

### 安装

1. 安装 Minecraft 1.21.11 与 Fabric 0.20.1。安装 UniLogin 的服务端或客户端还需安装匹配的 Fabric API。
2. 将 `UniLogin-1.0.0-1.21.11-Fabric.jar` 放入服务端的 `mods/` 目录。
3. 如需使用可选的登录 GUI，请将同一个 jar 也放入客户端的 `mods/` 目录。
4. 启动服务器。首次启动时，UniLogin 会在 `config/unilogin/` 下创建其配置与数据库。

安装客户端附加组件后，服务器请求时会显示登录界面；未安装客户端附加组件时，聊天命令仍完全可用。

> 启用 **记住密码** 后，客户端会将密码以可逆混淆的形式保存在 `config/unilogin/client.json` 中。能读取此文件的人就能还原密码。请勿在共用电脑上启用此选项。

### 首次连接

默认隔离模式为 `void`：玩家会被移动到 `unilogin:void` 数据包维度，并处于 SPECTATOR 模式，在完成认证前无法移动或交互。`lockdown` 可作为显式替代模式使用。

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
| `/unregister <password>` | 在服务器允许自助注销时删除自己的账户。 |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | 管理员命令（默认权限等级为 4）。 |

- 密码长度为 6–64 个字符，可包含字母、数字以及 `_ . - ! @ # % ^ & * + = ?`。密码不得与用户名相同，也不得出现在内置的常见密码列表中。
- 配置：`config/unilogin/config.json`。其中涵盖认证超时与尝试次数、隔离模式、提醒的显示与间隔、存储、封禁、会话、本地化及相关选项。重启服务器或运行 `/unilogin reload` 以应用受支持的更改。
- 存储：默认在 `config/unilogin/` 下使用 SQLite；也支持通过配置使用 H2、MySQL/MariaDB 与 PostgreSQL。
- 直连时将 `proxy.mode` 设为 `NONE`。UniLogin 尚未实现 `BUNGEE` 和 `VELOCITY` 的 IP 转发。在这两种模式下，服务器不会将代理地址视为玩家的真实 IP，IP 会话、IP 封禁和按 IP 限制注册数量的功能均会停用。
- 本分支内置 **H2 2.2.224**。升级或更换加载器前，请停服并备份数据库。请核对 H2 引擎版本、文件格式和 JAR 中的类名是否兼容。即使 H2 版本相同，类名也可能不同。若不兼容，请用原版本和原 JAR 从数据库副本导出 SQL，再导入目标版本的新数据库。切勿覆盖原文件。

## 工作原理

- **服务器权威。** 账户状态、挑战、截止时间、尝试计数器与封禁均保存在服务端。客户端 GUI 仅用于显示；服务器从不信任客户端提供的“已认证”标记。
- 兼容 Protocol 1 的客户端使用 RSA-2048 OAEP-SHA-256 和 AES-128-GCM 保护通过 `unilogin:auth` 发送的认证请求。聊天命令不使用这层加密。
- **隔离。** 未认证玩家会在正常游戏开始前被锁定。在 `void` 模式下，模组使用纯数据包维度（`unilogin:void`；不进行 Java 维度注册），将玩家以 SPECTATOR 模式置于私有锚点，并冻结其移动与交互。在 `lockdown` 模式下，玩家留在原来的位置与游戏模式，所有移动、交互与容器访问均被阻止。允许转动鼠标视角；任何位置偏离都会被立即拉回。
- **锁定状态下的隐私与恢复。** UniLogin 会丢弃锁定期间发给该玩家的公聊和私聊消息。认证后，玩家只会收到新消息。锁定期间，玩家看不到其他玩家的 Tab 列表条目、计分板、队伍和 Boss 血条信息，屏幕上会持续显示标题、副标题和动作栏提醒。认证完成后，原位置、游戏模式与元数据会被恢复；`/logout` 会再次将其隐藏。重连恢复会将滞留在 void 中的玩家送回安全位置。
- **聊天与 GUI。** 服务器通过聊天命令与本地化的原版标题/动作栏消息驱动同一流程。如果安装了客户端附加组件，`/login gui` 会打开登录界面；否则聊天流程仍然完全可用。
- 同一 Minecraft 版本的各加载器分支共用 Protocol 1、Schema 1 和 API 1.0.0。复用已有数据前，请核对数据库类型、表结构和文件格式。如需安装客户端组件，请选择与服务端一致的 Minecraft 版本和加载器。

## 构建

- 请用 **JDK 25** 运行项目自带的 Gradle Wrapper（Gradle 9.9.4）。首次构建需要联网下载依赖。
- 编译时使用 **JDK 21**。
- 构建 Universal Jar：

```bash
./gradlew clean build
```

在 Windows 上使用 `gradlew.bat clean build`。

- 请只安装 `build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar`。带有 `dev` 或 `dev-shadow` 标记的文件供开发使用。
- 使用 `./gradlew test` 运行测试。

## 许可证

MITNC-1.0 —— 参见 [LICENSE](LICENSE)。

jar 中捆绑的第三方组件及其许可证列于 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
