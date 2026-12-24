# UniLogin — 1.20.4-Forge 验证记录（VERIFICATION）

> 本文件记录**实际执行过**的命令、结果与证据路径；未执行/未确认项在“未验证项与限制”中明确列出。
> 本分支正在做最终验证；完整内容随最后一次 docs(verification) 提交补齐。

## 已确认（2026-12-24）

- 分支：`1.20.4-Forge`（orphan）；工作树：`D:\Project\UniLogin-worktrees\1.20.4-Forge`。
- 工具链：JDK 17.0.20.1、Gradle 8.8 wrapper、ForgeGradle 6.0.54、Forge 49.2.13、official 1.20.4 mappings。
- 构建：`./gradlew clean build` → **BUILD SUCCESSFUL**；33 个 JUnit 测试全部通过（9 个测试类）。
- 产物：`build/libs/UniLogin-1.0.0-1.20.4-Forge.jar`（`build/libs/` 唯一文件），21,623,162 B，
  SHA-256 `65056ffc82a50440aaafef7f2cb6e382cbe727d5532338e73597a37d8a54079f`；
  `UniLoginMod.class` major **61**；jar 不含 `net/minecraft/**`、`net/minecraftforge/**`。
- 工具链问题记录：Gradle 8.1.1 首次 setup 在 1.20.4 MCP `ExecuteFunction`
  （`DefaultJavaToolchainService.launcherFor`）处报 `DefaultToolchainSpec` / `ProjectScopeServices has been closed`；
  切换 Gradle 8.8 后同一 ForgeGradle 6.0.54 正常完成，无需修改源码/构建逻辑。
