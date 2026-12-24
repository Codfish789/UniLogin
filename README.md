# UniLogin — Minecraft 1.6.4 / Forge

UniLogin 是面向离线模式服务器的登录/注册认证 Mod。本分支为 **Minecraft 1.6.4 + Forge 9.11.1.1345** 的独立 orphan 实现，产出单一 Universal Jar：

```
build/libs/UniLogin-1.0.0-1.6.4-Forge.jar
```

> 状态：构建工具链、纯 Java 安全核心已打通；Serve 端运行时、命令、协议、SQLite、审计、i18n、保护正在接入。实际完成度与未验证项以 [`docs/VERIFICATION.md`](docs/VERIFICATION.md) 为准，未完成的项不会写入“已通过”。

## 1.6.4 适配要点

| 项目 | 1.6.4-Forge 实现 |
| --- | --- |
| 通道 | `unilogin`（仅 1.6.4；不是 `unilogin:auth`） |
| 网络 | `IPacketHandler` + `Packet250CustomPayload`；`data = wire = [u8 messageType] \|\| appFrame` |
| 身份 | 无 UUID：`username_lower` 为主键；`uuid` 恒 NULL；API 用稳定虚拟 UUID（API.md §3.3） |
| 字节码 | `-source 8 -target 8`（JDK 8）编译，class major 统一为 **51** 以兼容 FML 6.4 的 ASM 4.1；Java 8+ 运行 |
| 正版校验 | 不支持 TrueUUID/premium；`AuthSource` 仅 `OFFLINE`/`UNKNOWN` |
| 客户端 GUI | 1.6.4 分支未提供客户端 GUI（纯服务端 + 纯原版聊天命令路径）；见 `docs/VERIFICATION.md` |
| 提醒 | 无 Title/Actionbar API：`protocol.chatReminderDisplay=title` 降级为等价的聊天单行短提醒（仍每 10s，可配） |
| 隔离 | 默认 `lockdown`（位置锚点 + 事件取消 + 回拉）；`isolationMode=void` 在 1.6.4 不实现，配置被接受但运行时明确 WARN 并退回 lockdown |

## 构建

要求：**JDK 8**（用于编译/测试；通过 `-Pjdk8Home=...`、`JAVA8_HOME` 或常见安装路径自动发现）。运行 Gradle 的 JVM 可以是 JDK 17–26（wrapper 为 Gradle 9.5.0）。首次构建会从 Mojang / Forge Maven / Maven Central 下载固定版本的输入（约 25 MB）到 `build/toolchain/`。

```powershell
# 本机 JDK 8 不在默认路径时：
#   .\gradlew.bat clean build -Pjdk8Home="C:\Program Files\Java\jdk1.8.0_503"
# 需要 HTTP 代理时（不会写入仓库）：
#   .\gradlew.bat clean build -Pproxy=http://127.0.0.1:7897
.\gradlew.bat clean build
```

Linux/macOS 用 `./gradlew clean build`。产物**唯一**：`build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`。

### 为什么不用 ForgeGradle / RFG？

- `ForgeGradle 1.2-SNAPSHOT` 与 `1.1-SNAPSHOT` 都是 **userdev** 插件，需要 `net.minecraftforge:forge:1.6.4-9.11.1.1345:userdev`；Forge 从未发布 1.6.4 userdev/-mdk，`-src.zip` 只有 2013 年的 Python 2/MCP 9 安装脚本。
- `RetroFuturaGradle` 支持 1.7.10 / 1.12.2，不支持 1.6.4。
- 因此本构建用官方公开输入自行完成同样的三步（见 `build.gradle` 顶部注释）：
  1. 下载官方 `forge-1.6.4-9.11.1.1345-universal.jar`、Mojang 1.6.4 `server.jar`、`mcp-1.6.4-srg.zip` 与 Forge `-src.zip`（提供 MCP CSV 表）；
  2. `tools/SrgTool.java` 生成 `notch-mcp.srg` / `mcp-notch.srg`（1572 类 / 6012 字段 / 11209 方法）；SpecialSource 反混淆得到编译 classpath；JDK 8 `javac` 以 MCP 名编译；
  3. SpecialSource 用反向映射只重混淆 UniLogin 自己的类，再与依赖合并为 Universal Jar；**不 shade 任何 MC/Forge 类**。
- Forge 1.6.4-9.11.1.1345 是最后带 “Fix for java8 u20” 的 1.6.4 构建，能在 Java 8 上启动（早先 9.11.1.965 在 Java 8 因 FML tweak 排序 CME 无法启动）。

## 运行

1. 服务器目录放 `minecraft_server.1.6.4.jar`、`forge-1.6.4-9.11.1.1345-universal.jar` 及其 `libraries/`（launchwrapper 1.8、asm-all 4.1、lzma 0.0.1、jopt-simple 4.5、scala 2.10.2）并 `eula=true`；用 Java 8：`java -jar forge-1.6.4-9.11.1.1345-universal.jar nogui`。
2. 把 `UniLogin-1.0.0-1.6.4-Forge.jar` 放进 `mods/`。
3. 首次启动生成 `config/unilogin/config.json`、SQLite `config/unilogin/unilogin.db`（WAL）、审计 `logs/unilogin-audit.log`。
4. 玩家入服后在聊天栏使用 `/register <password> <confirm>`、`/login <password>`、`/changepassword <old> <new>`、`/logout`、`/unregister <password>` 等（无客户端 Mod 也可用）。

## 文档

- [`CONTRACT.md`](CONTRACT.md) — 分支契约声明（基线 `main@406c08b`，Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0）
- [`docs/contracts/`](docs/contracts/) — 冻结契约副本（含 `protocol-vectors.json`）
- [`docs/UX_STANDARD.md`](docs/UX_STANDARD.md) — 统一体验标准（1.6.4 适配说明见 VERIFICATION）
- [`docs/VERIFICATION.md`](docs/VERIFICATION.md) — 真实构建/测试/服务端/协议证据、已知偏差与未验证项
- [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) — 打包的第三方库与许可

## 许可

UniLogin 采用 MITNC-1.0，完整原文见 [`LICENSE`](LICENSE)。作者：Codfish789 <codfish@codfish.top>。
