# UniLogin 1.6.4-Forge 验证记录（进行中，最终版随实现更新）

> 本文档只记录**实际执行过**的命令与结果。尚未执行的项明确标为 UNVERIFIED / 未实现。
> 最后更新：2026-12-24（skeleton 阶段）。

## 1. 构建工具链（已实测）

| 项目 | 值 |
| --- | --- |
| 分支 | `1.6.4-Forge`（orphan，无共同历史） |
| 契约基线 | `main@406c08b` + `docs/UX_STANDARD.md` (`d44da74`) |
| Gradle wrapper | 9.5.0（`gradlew.bat --version` 在 JDK 26.0.2.1 上运行成功；仅作构建启动器） |
| 编译/测试 JDK | JDK 8（`C:\Program Files\Java\jdk1.8.0_503`，`javac -source 8 -target 8`） |
| Forge | `1.6.4-9.11.1.1345` universal（官方 maven，2,014,260 B；含 “Fix for java8 u20”） |
| Minecraft | 1.6.4 vanilla server（Mojang `050f93c1…/server.jar`，6,146,738 B） |
| 映射 | `mcp-1.6.4-srg.zip` 的 `joined.srg`（notch → `net/minecraft/...`）+ Forge `-src.zip` 的 `methods.csv`/`fields.csv`；`tools/SrgTool.java` 生成两者（1572 类 / 6012 字段 / 11209 方法） |
| 反混淆/重混淆 | SpecialSource 1.11.0-shaded（`net.md-5:SpecialSource:1.11.0:shaded`） |
| 字节码 | 主类 major **51**（JDK8 `-source 8 -target 8` 编译后由 `downgradeClasses` 归一化）；原因：FML 6.4 的 ASM 4.1 拒绝 major 52，实测报 `Unable to read a class file correctly` |

### 已执行的命令与结果

```text
D:\Project\UniLogin-worktrees\1.6.4-Forge> gradlew.bat build --console=plain
> Task :compileTools
> Task :downloadToolchain
> Task :extractMappingSources
> Task :generateMappings          SrgTool: classes=1572 fields=6012 methods=11209
> Task :deobfForge
> Task :deobfMcServer
> Task :compileMod
> Task :downgradeClasses          Normalised 153 class files to major 51 (Java 7 class file, Java 8 runtime).
> Task :processResources
> Task :jarDev
> Task :reobfJar
> Task :bundleJar
> Task :compileTest
> Task :test                       OK (52 tests)   [JDK 8 运行]
> Task :build                     BUILD SUCCESSFUL
```

- 产物：`build/libs/UniLogin-1.0.0-1.6.4-Forge.jar`，当前 27,288,009 B（唯一 `build/libs/*.jar`）。
- 清单含 `UniLogin-Spec-Version: 1.0` / `Protocol 1` / `Schema 1` / `API 1.0.0` / `Minecraft 1.6.4` / `Forge 1.6.4-9.11.1.1345`。
- `jar tf` 检查：`net/minecraft/`、`cpw/mods/`、`net/minecraftforge/` 开头条目 **0**（未 shade MC/Forge）。
- `javap -verbose`：`UniLoginMod`、`BCryptSha256` 均为 `major version: 51`。
- 现有测试 52 项（纯 Java：BCrypt-SHA256/PBKDF、密码策略、Storage SQLite/H2、I18n/Config、协议向量、API）全部通过；`authTimeoutSeconds` 默认按契约改为 60。
- 注意：为让 1.6.4 的 FML 能扫描，类文件 major 为 51 而非 52；运行时实测见 §2。

## 2. Forge 1.6.4 服务端加载（已实测，探针 + 骨架）

环境：`D:\Project\UniLogin-scratch\impl-164-forge\server164`（scratch）
- 运行：`java -jar forge-1.6.4-9.11.1.1345-universal.jar nogui`，JDK 8，`online-mode=false`，独立端口（25795，未占用）。
- 先导探针 `@Mod`（major 51）在 Forge 1.6.4-1345 上被识别：`Forge Mod Loader has identified 4 mods to load`、`Activating mod unilogin`、`Forge Mod Loader has successfully loaded 4 mods`。
- 失败尝试记录：Forge 9.11.1.965 在 Java 8 下 FML tweak 排序触发 `ConcurrentModificationException`（`Launch.launch`），不可用；故锁定 9.11.1.1345。
- **UNVERIFIED / 待完成**：完整 UniLogin 运行时（当前工作树仍是 skeleton）的启动、命令、SQLite、协议 E2E。

## 3. 契约 / 安全核心测试

当前 52 项测试来自 1.7.10 分支的纯 Java 测试集（文件级复制后仅把 `authTimeoutSeconds` 期望从 120 调整为 1.6.4 的 60），覆盖：BCrypt-SHA256 KAT/存储、密码白名单 75 字符与长度、Storage SQLite WAL/H2/迁移/Fail-Closed、I18n 10 语种与配置校验、Protocol 1 全部向量、API 事件/线程规则。1.6.4 适配新增测试（虚拟 UUID、无 UUID 账号、channel `unilogin`、服务端状态机等）**待补**。

## 4. 已知偏差与限制（最终版将扩充）

- **客户端 GUI**：本分支未实现客户端 GUI（纯服务端 + 原生聊天命令路径）。UX_STANDARD §2 的眼睛图标/标题/次数/倒计时 GUI 项在 1.6.4 标 UNVERIFIED/未实现。
- **Title 提醒**：1.6.4 无 Title/Actionbar 包；`chatReminderDisplay=title` 降级为每 10s 的聊天单行短提醒（仍可用 `chat`/`0` 配置）。
- **点击聊天**：1.6.4 无 ClickEvent；`[Window login]` 可点击按钮降级为纯文本 `/login` 提示。
- **isolationMode=void**：1.6.4 未实现自定义空维度；配置值被接受但运行时 WARN 并退回 `lockdown`（锚点锁定）。
- **TrueUUID / premium / binduuid / migrate**：1.6.4 不适用（契约：无 UUID、无强可信）。
- **pending_restore / safeSpawn / inventoryBackup / blindness**：1.6.4 未实现，配置校验拒绝非默认值并 WARN（沿用 1.7.10 的配置校验逻辑）。
- **字节码 major 51**：见 §1。
- **UNVERIFIED**：真实 1.6.4 客户端入服、GTNH 等（1.6.4 无 GTNH）、跨加载器（1.6.4 仅 Forge 由本分支覆盖）。
