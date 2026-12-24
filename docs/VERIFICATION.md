# UniLogin 1.19.4-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过项在最终版如实标注。当前为骨架阶段记录，
> 真实服务端/raw/真客户端验证完成后补充。

## 1. 构建环境与工具链

| 项 | 值 |
| --- | --- |
| 分支 | `1.19.4-Fabric`（独立 orphan；契约基线 `main@406c08b`；统一 UX 标准 `docs/UX_STANDARD.md` 副本） |
| 工作树 | `D:\Project\UniLogin-worktrees\1.19.4-Fabric` |
| 构建 JVM | `C:\Program Files\Java\jdk-17.0.20.1`（`JAVA_HOME` 显式指向） |
| Gradle | Wrapper `gradle-8.8-bin`（wrapper jar 入库） |
| 插件 | Fabric Loom 1.7.4 |
| Minecraft / 映射 | `1.19.4` / Yarn `1.19.4+build.2`（v2） |
| Loader / Fabric API | Fabric Loader `0.16.14` / Fabric API `0.87.2+1.19.4`（运行环境依赖，不内嵌） |
| 编译目标 | Java 17（`options.release = 17`，class major 61） |
| 内嵌运行库（扁平进主 jar 根） | sqlite-jdbc 3.46.1.3、mysql-connector-j 8.0.33、mariadb-java-client 3.3.3、postgresql 42.7.3、h2 2.2.224、HikariCP 5.1.0、bcrypt 0.10.2、bytes 1.5.0 |

### 1.19.4 源码级适配要点（相对 `1.20.1-Fabric` 参考实现）

- **网络**：1.19.4 无 1.20.2+ Configuration 阶段/typed payload；保留 `Identifier` 通道 API
  （`ServerPlayNetworking.registerGlobalReceiver(CHANNEL, ...)` / `ServerPlayNetworking.send` /
  `ClientPlayNetworking`），线缆仍为 `[discriminator u8 = messageType] || appFrame`。
- **聊天签名**：1.19.1+ 使用 `ServerMessageEvents.ALLOW_CHAT_MESSAGE` 取消，不改写已签名消息。
- **GUI 渲染**：1.19.4 无 `DrawContext`；`LoginScreen`/`EyeButton` 改用 `MatrixStack` +
  `DrawableHelper.fill` + `FontRenderer.drawWithShadow(MatrixStack, Text, float, float, int)`；
  `ClickableWidget.renderButton` 在 1.19.4 为 `public`。
- **命令反馈**：1.19.4 `CommandSource.sendFeedback(Text, boolean)`（无 `Supplier<Text>` 重载）。
- **服务端世界**：1.19.4 `ServerPlayerEntity.getWorld()` 直接返回 `ServerWorld`（无 `getServerWorld()`）。
- **空维度**：1.19.3+ 数据驱动维度 JSON（`data/unilogin/{dimension,dimension_type}/void.json`）随 jar 加载。

## 2. 实际执行的命令与结果（待最终补充）

| 命令 | 结果 |
| --- | --- |
| `gradlew.bat -p <wt> --console=plain clean build`（JDK 17.0.20.1） | **BUILD SUCCESSFUL**（2026-12-25 01:20 CST 左右，日志 `D:\Project\UniLogin-scratch\impl-1194-fabric\build1.log`）；`compileJava`/`processResources`/`jar`/`remapJar`/`test` 全部通过 |
| 单元/集成测试 | `74 tests / 12 suites / 0 failures / 0 errors / 0 skipped`（`build/test-results/test/TEST-*.xml`） |
| 产物 | `build/libs/UniLogin-1.0.0-1.19.4-Fabric.jar`，21,778,892 bytes，sha256 `2564e0d754d20fb74c3157e48a2bd4d312878b6c109de6ed376cbcb135f578fb` |
| 字节码 | `javap -verbose`：`UniLoginFabric` / `LoginScreen` minor 0 / major **61** |
| JAR 形状 | 3720 entries；`net/minecraft/*`、`net/fabricmc/*`、`com/mojang/*`、`org/spongepowered/*` 条目 **0**；`org/sqlite/*` 187 entries、`at/favre/*` 87 entries（扁平内嵌）；含 `fabric.mod.json`、mixin 配置、refmap、`data/unilogin/{dimension,dimension_type}/void.json`、10 语种 i18n |

> 真实 Dedicated Server 启动 / raw 协议客户端 / 真客户端 / 隔离模式 / 聊天签名 / 跨加载器验证：
> 待本节后续补充（不将未执行项计为通过）。
