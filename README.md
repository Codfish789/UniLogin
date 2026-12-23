# UniLogin — 1.21.1 Forge

UniLogin 是面向 Minecraft 的服务端权威登录保护 Mod：为未认证玩家提供全维度锁定保护，
提供加密的 GUI 登录协议（RSA-2048 OAEP-SHA-256 + AES-128-GCM）、BCrypt-SHA256 密码存储、
账号/IP 维度临时封禁、IP 会话、审计日志、10 语种 i18n、管理员命令、公共只读 API，以及
可选的客户端 GUI。**服务端始终必需；客户端 Mod 完全可选** —— 纯原版玩家通过聊天命令
`/register`、`/login` 即可完成认证。

本仓库分支：`1.21.1-Forge`（orphan 独立分支，无共同历史）。同 MC 版本 `1.21.1` 的
Forge / Fabric / NeoForge 三个加载器共享同一套 Protocol 1 线上字节、`schemaVersion=1`
数据库与 API 语义，可互连/共库（需实机/自动测试证据，见 `docs/VERIFICATION.md`）。

## 版本四元组

| 项 | 值 |
| --- | --- |
| Spec Version | 1.0 |
| Protocol Version | 1 |
| Schema Version | 1 |
| API Version | 1.0.0 |
| Mod Version | 1.0.0 |
| Mod ID | `unilogin` |
| 基础包 | `io.github.codfish789.unilogin` |
| API 包 | `io.github.codfish789.unilogin.api` |
| Minecraft / 加载器 | 1.21.1 / Forge 52.1.22（Java 21，class major 65） |
| 构建工具链 | Gradle 9.3.1 wrapper + ForgeGradle 7（`[7.0.3,8)`）+ official 1.21.1 mappings |
| 协议通道 | `unilogin:auth` |
| Universal Jar | `UniLogin-1.0.0-1.21.1-Forge.jar` |

## 构建

需要 JDK 21（ForgeGradle 7 通过 Gradle 9.3.1 wrapper 运行；`java.toolchain.languageVersion = 21`）。
首次构建会下载 Minecraft 1.21.1 / Forge 52.1.22 依赖、反编译并编译，耗时数分钟；之后可增量构建。
如果机器上配置了不可用的 HTTP 代理，可用 `-Dhttp.nonProxyHosts=* -Dhttps.nonProxyHosts=*`
或清除 `~/.gradle/gradle.properties` 中的代理设置后直连官方公开仓库。

```bash
./gradlew clean build          # -> build/libs/UniLogin-1.0.0-1.21.1-Forge.jar（唯一 Universal Jar）
./gradlew test                 # 自动化测试（协议向量、BCrypt KAT、配置、存储、i18n……）
./gradlew runServer            # 开发环境专用服务端（可选）
./gradlew runClient            # 开发环境客户端（可选）
```

`build/libs/` 中只应存在 `UniLogin-1.0.0-1.21.1-Forge.jar` 一个产物；构建把第三方 JDBC /
BCrypt 依赖 relocated shade 进该 Universal Jar（sqlite-jdbc 不 relocate 以保留 JNI 原生加载）。
服务端与客户端安装的是同一个 jar；Dedicated Server 不加载客户端类（`DistExecutor` 门控）。
jar 不包含 `net/minecraft/**` 或 Forge 类。

## 安装

- **Dedicated Server**：把 `UniLogin-1.0.0-1.21.1-Forge.jar` 放入服务端 `mods/`，启动一次生成
  `config/unilogin/config.json`（默认值见契约 `RUNTIME.md` §1.4）与 SQLite 数据库
  `config/unilogin/unilogin.db`。默认 `online-mode=false` 时所有玩家进入后即被锁定，按聊天指引
  `/register <密码> <确认密码>`、`/login <密码>` 完成认证。`online-mode=true` 默认自动休眠
  （不启用认证）；可用 `auth.enableInOnlineMode` 强制启用。
- **Client（可选）**：同一 jar 放入客户端 `mods/`。安装后默认进入 GUI 登录/注册界面；
  可点击"切换为聊天框命令登录"或输入 `/login gui` 在 GUI 与聊天模式间切换。
  GUI 不保存任何凭据；`config/unilogin/client.json` 只保存 `lastUiMode` 与可选 `keybind`（默认 `NONE`）。
- **纯原版客户端**：不需要安装任何东西；宽限到期后服务端发送本地化聊天指引与可点击按钮。

## 文档

- [CONTRACT.md](CONTRACT.md) — 分支契约声明与契约基线
- [docs/contracts/CONTRACT.md](docs/contracts/CONTRACT.md) — 项目级契约（版本、分支、产物）
- [docs/contracts/PROTOCOL.md](docs/contracts/PROTOCOL.md) + [protocol-vectors.json](docs/contracts/protocol-vectors.json) — 线缆协议与测试向量
- [docs/contracts/RUNTIME.md](docs/contracts/RUNTIME.md) — 配置默认值、命令/权限、保护、审计、i18n
- [docs/contracts/SCHEMA.md](docs/contracts/SCHEMA.md) — 数据库 DDL、事务与恢复语义
- [docs/contracts/API.md](docs/contracts/API.md) — 公共 Java API 与事件
- [docs/contracts/I18N_KEYS.md](docs/contracts/I18N_KEYS.md) — 10 语种键表与渲染规则
- [docs/acceptance/FIRST_BATCH.md](docs/acceptance/FIRST_BATCH.md) — 首批验收基线
- [docs/VERIFICATION.md](docs/VERIFICATION.md) — 本分支真实验证记录、命令、证据与未验证项

## 安全边界

- 协议信封保护 GUI 提交的凭据不被被动窃听/重放/篡改；**不防御主动 MITM**（v1 不认证服务端
  公钥，需要外层 TLS/可信网络）。
- 聊天命令路径（`/login <密码>`）是原版明文命令，依赖服务端日志脱敏与传输层（如有）保护；
  不得宣称其防窃听。推荐使用 GUI 路径。
- 服务器存储故障时 **Fail-Closed**：未认证玩家保持锁定或被拒绝，绝不放行。
- 本项目仅借鉴其他登录方案的公开行为与架构，不复制受限源码，详见 `docs/contracts/RUNTIME.md` §13。

## 许可证

[MITNC-1.0](LICENSE)（SPDX：`LicenseRef-MITNC-1.0`）。完整原文见根目录 [LICENSE](LICENSE)。
作者：Codfish789 &lt;codfish@codfish.top&gt;。
