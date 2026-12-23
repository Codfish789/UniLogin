# UniLogin 1.21.1-Fabric — 验证记录（VERIFICATION）

> 本文件只记录**实际执行**的命令、结果与证据；未执行/未通过的项如实标注（见 §5、§6）。
> 分支：`1.21.1-Fabric`（orphan 独立历史，无共同父提交）
> 契约基线：`main@406c08b129661d6e4a100897a3e172309221819c`
> 作者/提交者：`Codfish789 <codfish@codfish.top>`
> 产物：`build/libs/UniLogin-1.0.0-1.21.1-Fabric.jar`（Universal Jar，Java 21 / class major 65）

> 状态：**进行中**（骨架构建通过；服务端/raw E2E 与跨加载器验证待补，见文末 TODO 更新）。

---

## 1. 构建环境与工具链

| 项 | 值 |
| --- | --- |
| OS | Windows（`D:\Project\UniLogin-worktrees\1.21.1-Fabric`） |
| 构建 JVM | `C:\Program Files\Java\jdk-21.0.12.1`（JDK 21.0.12.1；`JAVA_HOME` 显式指向） |
| Gradle | Wrapper `gradle-8.14.9-bin`（wrapper jar 入库） |
| 插件 | Fabric Loom `1.9.2` |
| Minecraft | `1.21.1`；Yarn `1.21.1+build.3`（v2） |
| Loader / API | Fabric Loader `0.16.14`；Fabric API `0.116.19+1.21.1`（运行环境依赖，不内嵌） |
| 编译目标 | `options.release = 21`，toolchain 21 |
| 内嵌库（全部 flat 进主 jar 根） | sqlite-jdbc `3.46.1.3`、mysql-connector-j `8.0.33`、mariadb-java-client `3.3.3`、postgresql `42.7.3`、h2 `2.2.224`、HikariCP `5.1.0`、bcrypt `0.10.2`、bytes `1.5.0`。Fabric API/Minecraft/Loader 由运行环境提供，不内嵌 |

**1.21.1 迁移要点（相对 1.20.1-Fabric 参考实现）**

- 网络：Fabric 1.21.1 Networking API 改为 `CustomPayload` + `PayloadCodec`。新增 `UniLoginPayload`
  （`CustomPayload.Id` = `unilogin:auth`，`PacketCodec<RegistryByteBuf, UniLoginPayload>` 直接
  `writeBytes(wire)`/`readBytes`），payload body 即 wire 字节（首字节 messageType + `ULGN` appFrame），
  与 Forge/NeoForge 1.21.1 约定一致；`PayloadTypeRegistry.playC2S()/playS2C()` 注册双向类型；
  `ServerPlayNetworking.send(player, payload)` / `ClientPlayNetworking.send(payload)`。
- 命令：1.21.1 原版客户端斜杠命令走 `ChatCommandSignedC2SPacket`（`onChatCommandSigned`），新增
  Mixin 拦截与 `onCommandExecution` 同一白名单；`onClientSettings` → `onClientOptions` +
  `packet.options().language()`；`ClientSettingsC2SPacket` 类型已被 `ClientOptionsC2SPacket` 取代。
- `Identifier` 构造改为 `Identifier.of(ns, path)`；`MinecraftServer.getRunDirectory()` 直接返回 `Path`。
- 其余核心（协议/加密/DB/配置/i18n/审计/API）为纯 Java，沿用并全部通过原测试向量。

## 2. 实际执行的命令与结果

| 命令 | 结果 |
| --- | --- |
| `.\gradlew.bat compileJava`（JDK21，首次） | 迁移 1.21.1 后 **BUILD SUCCESSFUL** |
| `.\gradlew.bat test`（JDK21） | **BUILD SUCCESSFUL**；8 suites，**53 tests / 0 failures / 0 errors / 0 skipped** |
| `.\gradlew.bat clean build`（JDK21） | **BUILD SUCCESSFUL**；`compileJava`、`processResources`、`jar`、`remapJar`、`test` 全通过；产出唯一 `build/libs/UniLogin-1.0.0-1.21.1-Fabric.jar` |
| 字节码抽查 | `UniLoginFabric.class`：major **65**（Java 21） |
| JAR 形状 | 无 `net/minecraft/*`、无 `net/fabricmc/*`、无 Fabric API 类（运行环境提供）；内嵌库 flat 在主 jar 根；含 `fabric.mod.json`、2 个 mixin 配置与 refmap、10 语种资源 |

## 3. 自动化测试覆盖

（沿用 1.20.1-Fabric 测试套件，53 tests；详见各测试类。待补本轮迁移新增测试/证据。）

## 4. 服务端 / raw 协议 E2E / 跨加载器

待执行（见 §6 状态）。

## 5. 未验证与限制

待补。

## 6. 后续验证计划

- Fabric 1.21.1 dedicated server 启动 smoke（Fabric Loader 0.16.14 + Fabric API 0.116.19+1.21.1）。
- raw 1.21.1（协议 767）客户端：Challenge → ClientHello → AuthSubmit → AuthResult；无客户端聊天命令路径。
- 与 1.21.1-Forge / 1.21.1-NeoForge 的字节级互通（相同 wire/vectors）。
