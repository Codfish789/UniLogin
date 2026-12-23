# UniLogin 项目契约（CONTRACT）

> 契约状态：**已定稿（Normative）** — Spec Version `1.0`
> 适用范围：UniLogin 全部 `<游戏版本>-<加载器>` 产品分支及 `main` 治理分支
> 关联文档：[PROTOCOL.md](PROTOCOL.md)、[protocol-vectors.json](protocol-vectors.json)、[SCHEMA.md](SCHEMA.md)、[API.md](API.md)、[RUNTIME.md](RUNTIME.md)、[I18N_KEYS.md](I18N_KEYS.md)、[../acceptance/FIRST_BATCH.md](../acceptance/FIRST_BATCH.md)、[../../unilogin_project_charter.md](../../unilogin_project_charter.md)

本文件定义 UniLogin 的项目级统一契约：版本四元组、坐标与产物命名、Universal Jar 形态、孤立分支与 Git 规则、首批范围与全矩阵扩展策略、每个分支根目录的合规声明。协议线格式、数据库表结构、对外 API、运行时配置与多语言键分别由对应专项契约定义，本文件只做权威索引与不可违背的公共决定。

规范词：**MUST / MUST NOT（必须 / 严禁）** 为强制要求；**SHOULD（应当）** 为除非有记录在案的理由否则必须遵循；**MAY（可以）** 为可选。所有分支、提交、产物与验收证据均以本文及专项契约为准。任何实现与契约冲突时，不得自行"以代码为准"，必须按 §9 报告 lead 冻结修订。

---

## 1. 身份与版本四元组

### 1.1 权威常量（全分支统一，不得各分支私改）

| 项目 | 值 | 说明 |
| --- | --- | --- |
| 产品名 | `UniLogin` | 显示名；Mod 显示名同为 `UniLogin` |
| Mod ID | `unilogin` | 全小写，无连字符；Forge/NeoForge/Fabric 元数据一致 |
| groupId | `io.github.codfish789` | Maven 坐标组 |
| 基础包 | `io.github.codfish789.unilogin` | 全部分支根包；子包/类名自由 |
| 公共 API 包 | `io.github.codfish789.unilogin.api` | 稳定对外包，见 [API.md](API.md) |
| Spec Version | `1.0` | 所遵循的任务书/项目契约版本 |
| Protocol Version | `1` | 线缆 `u16` 字段值；**所有首批分支均为 1** |
| Schema Version | `1` | 数据库 `unilogin_meta.schema_version` 值 |
| API Version | `1.0.0` | 对外 Java API 的 SemVer |
| Mod Version | `1.0.0` | 初始产品版本（SemVer），与发布标签一致 |
| 许可证 | `MITNC-1.0`（SPDX：`LicenseRef-MITNC-1.0`，源：[the-shop/mitnc](https://github.com/the-shop/mitnc)） | 各分支根目录必须含完整原文 `LICENSE`，不得删改 |
| 项目作者/提交者 | `Codfish789 <codfish@codfish.top>` | 全部提交与标签的作者/提交者身份 |
| 仓库远端 | `origin` = `https://github.com/Codfish789/UniLogin.git`（私有） | 见根目录 `AGENTS.md` |
| 协议通道 | `unilogin`（仅 `1.6.4`）；`unilogin:auth`（`1.7.10` 及以上全部版本） | 13 字节，兼容 1.7.10 的 20 字节通道上限与 1.13+ 命名空间 |
| 协议线缆魔数 | ASCII `ULGN` = `55 4C 47 4E` | 公共消息头前 4 字节 |
| 加密 AAD 标签 | ASCII `unilogin:auth:v1`（16 字节） | 所有版本 Protocol 1 通用 |
| 默认消息包上限 | `1.20.1`：1 MiB（vanilla 上限）；`1.7.10`/`1.6.4`：32767 字节 | 详见 [PROTOCOL.md](PROTOCOL.md) §3 |
| 默认数据库 | SQLite（相对路径 `config/unilogin/unilogin.db`） | 详见 [RUNTIME.md](RUNTIME.md) 与 [SCHEMA.md](SCHEMA.md) |
| 审计日志 | `logs/unilogin-audit.log`（JSONL） | 详见 [RUNTIME.md](RUNTIME.md) |

> `Protocol Version`、`Schema Version`、`API Version`、`Mod Version` 四个值合称**版本四元组之外的发布版本集**；任何发布产物、分支根 `CONTRACT.md`、`README.md`、标签与验收报告都必须写明 Spec `1.0` + Protocol `1` + Schema `1` + API `1.0.0` + Mod `1.0.0`。

### 1.2 版本演进规则

| 版本 | 何时递增 | 规则 |
| --- | --- | --- |
| Spec Version | 项目任务书/治理范围发生变更 | 由 lead 在 `main` 更新；所有分支根声明跟随基线 |
| Protocol Version（整数，线缆 `u16`） | 任何**不向后兼容**的线缆/加密/消息语义变更 | 旧版本必须拒绝新版本并自动降级聊天模式；禁止在同值下静默改变字段/字节布局。同 MC 版本所有加载器必须同值 |
| Schema Version（整数） | DDL 或持久化语义不兼容变更 | 必须同时提交幂等迁移（`schemaVersion N → N+1`）；共享数据库跨分支/跨版本升级只能前进、不得回退 |
| API Version（SemVer） | 公共 API 变更 | 兼容新增 → MINOR；不兼容 → MAJOR；不改变既有签名/语义 → PATCH；见 [API.md](API.md) |
| Mod Version（SemVer） | 某个产品分支发布新版本 | 修复 → PATCH；向后兼容功能 → MINOR；不兼容功能/重大变更 → MAJOR（并视情况同步递增协议/Schema/API 版本） |

- 发布时 `Mod Version` 必须与根 `CONTRACT.md` 声明、JAR 文件名、`Implementation-Version` 与标签一致（§2、§6）。
- 同 MC 版本不同加载器分支的 `Protocol Version` 与 `Schema Version` 必须一致；`API Version` 的公共签名与语义必须一致。
- 跨 MC 版本**不要求**线缆互通；Schema Version 相同表示逻辑表结构一致、可共享/迁移数据库（见 [SCHEMA.md](SCHEMA.md)）。
- 未发布过的内部迭代不得占用正式发布标签；`v1.0.0+<版本>-<加载器>` 只由 lead 在验收后打（§6.4）。

---

## 2. 产物形态与命名（Universal Jar）

### 2.1 强制命名

每个产品分支的构建交付物是且仅是 **一个 Universal Jar**，文件名严格为：

```text
UniLogin-<MOD版本>-<游戏版本>-<加载器>.jar
```

| 占位 | 取值 | 示例 |
| --- | --- | --- |
| `<MOD版本>` | SemVer 三段式（当前 `1.0.0`） | `1.0.0` |
| `<游戏版本>` | Minecraft 正式版本号，与分支名前缀逐字符一致（如 `1.7.10`、`1.20.1`；年度版本如 `26.4.1`） | `1.20.1` |
| `<加载器>` | 严格枚举 `Forge` / `NeoForge` / `Fabric`（大小写敏感） | `NeoForge` |

首批实际文件名：

- `UniLogin-1.0.0-1.7.10-Forge.jar`
- `UniLogin-1.0.0-1.20.1-Forge.jar`
- `UniLogin-1.0.0-1.20.1-Fabric.jar`
- `UniLogin-1.0.0-1.20.1-NeoForge.jar`

规则：

1. 产物位置为分支工作目录 `build/libs/UniLogin-<MOD版本>-<游戏版本>-<加载器>.jar`；Gradle 构建必须把 archive 名称固定为该值（禁止 `-dev`、`-sources`、`-shaded`、`-all`、`-universal` 等 classifier 作为交付名）。
2. `Mod Version`、`游戏版本`、`加载器` 必须以构建参数/属性注入，不得靠手工改名；发布产物由 `./gradlew clean build` 可复现生成。
3. **Universal Jar 的准确含义**：同一个 `.jar` 同时安装到该分支的专用服务端和可选客户端；**仅对该分支的 `<游戏版本>-<加载器>` 双端通用**，不是跨游戏版本、跨加载器或跨 Java 大版本的通用包。
4. 同 MC 版本的不同加载器各自产出自己的 Universal Jar（例如 `1.20.1-Forge` 与 `1.20.1-Fabric` 的 jar 不可互换安装），但它们共享同一协议字节、Schema、API 语义，可互相连接/共享数据库（§4.3）。
5. Dedicated Server 必须能在**不加载任何客户端专属类**的情况下运行完整服务端功能；客户端 GUI/渲染/输入代码必须通过该加载器与版本的物理隔离手段（独立 source set / 仅客户端入口 / 运行时侧别判断 + 隔离类加载）避免类加载错误。服务端安装同一 jar 时不得触发 `NoClassDefFoundError`、`ClassNotFoundException` 或加载 LWJGL/OpenGL 类。
6. 第三方库的 shade/relocation、依赖声明方式（Forge/NeoForge `JarJar`/shadow、Fabric 嵌套 jar 或运行环境提供 Fabric API）由各分支按加载器约束决定，但不得把其他分支/其他加载器代码或 Mojang 资产打进 jar；`LICENSE` 必须随 jar 分发（根目录或 `META-INF`）。Fabric API 属于运行环境依赖，不要求打包。
7. 发布前必须验证 JAR 字节码版本与分支要求一致：
   - `1.7.10-Forge`：Java 8 字节码（class major version `52`），Gradle 工具链/JDK 8 编译；产物可在 Java 8 与 GTNH 现代栈（Java 17/21/25）下加载运行。
   - `1.20.1-Forge` / `1.20.1-Fabric` / `1.20.1-NeoForge`：Java 17 字节码（class major version `61`）。
   - 具体 JDK/Gradle/插件版本由分支验证报告记录并锁定（wrapper + 版本目录/属性），不得依赖本机全局 Gradle。
8. 交付产物不得包含构建环境路径、凭据、测试数据库、`run/` 目录、本地配置或日志。

### 2.2 元数据与清单

- Forge/NeoForge 1.20.1：`META-INF/mods.toml`（NeoForge 1.20.1 47.x 与 Forge 47.x 均使用 `mods.toml`；若加载器要求其他文件名，按该加载器官方规范）；Fabric：`fabric.mod.json`。`modId` 必须为 `unilogin`，版本为 `1.0.0`，显示名为 `UniLogin`，许可证为 `MITNC-1.0`（按加载器字段填写），依赖声明正确（如 Fabric 依赖 `fabricloader`、`fabric-api`/所需模块、`minecraft ~1.20.1`、`java >=17`；Forge/NeoForge 声明 `forge`/`neoforge` 与 `minecraft` 版本范围）。
- 根包/API 包、Mod ID、groupId 必须与 §1.1 一致；不得使用 `cn.alini.*` 等第三方包作为本 Mod 包名。
- 建议（非验收阻断项）在 `MANIFEST.MF` 写入：`Implementation-Title: UniLogin`、`Implementation-Version: 1.0.0`、以及 `UniLogin-Spec-Version: 1.0`、`UniLogin-Protocol-Version: 1`、`UniLogin-Schema-Version: 1`、`UniLogin-API-Version: 1.0.0`。若某加载器打包流程无法保留自定义属性，必须在 `docs/VERIFICATION.md` 说明，并以根 `CONTRACT.md` 声明为权威。
- 1.7.10-Forge 的 `mcmod.info`/`@Mod` 元数据必须声明 `modid = "unilogin"`、`name = "UniLogin"`、`version = "1.0.0"`、作者 `Codfish789`；`1.6.4` 扩展时同理。

---

## 3. 分支模型

### 3.1 分支清单与命名

- 分支命名严格为 `<游戏版本>-<加载器>`：`^[0-9]+\.[0-9]+(\.[0-9]+)?-(Forge|NeoForge|Fabric)$`，加载器枚举大小写敏感（`Forge`、`NeoForge`、`Fabric`），禁止 `forge`、`neoforge`、`fabric`、`1.20.1-forge`、`mc1.20.1-Forge` 等变体（Windows 大小写不敏感会导致引用冲突）。
- `main` 分支：**只保存任务书、契约、兼容矩阵、验收与治理文档**，不包含产品实现代码、构建产物或测试密钥/数据库。
- 每个 `<游戏版本>-<加载器>` 产品分支是**完全独立的 orphan 分支**：必须用 `git checkout --orphan <分支名>` 创建（无父提交、与其他分支无共同历史）。禁止从 `main` 或任何其他分支直接 `checkout -b`/普通分支派生；禁止 `merge`、`rebase`、`cherry-pick` 其他分支（包括 `main`）到产品分支；禁止把产品分支合并进 `main` 或其他分支。
- 契约/治理文档从 `main` 同步到产品分支只允许**文件级复制**：可用 `git checkout main -- <path>`（仅复制文件到工作树与索引，不建立祖先/历史关系）或 `git show main:<path> > <path>` 后在本分支提交为新提交；禁止 `merge`/`rebase`/`cherry-pick`，禁止从 `main` 或任何分支 `checkout -b` 派生。
- 并行开发推荐 `git worktree`：工作树集中置于 `D:/Project/UniLogin-worktrees/<分支名>`（如 `D:/Project/UniLogin-worktrees/1.20.1-Fabric`）；`main` 工作树为 `D:/Project/UniLogin`。禁止在共享工作树中切换分支或污染他人工作树。
- 产品分支不共享 Git 历史，但**必须共享外部契约**；实现语言/结构/内部类名可完全不同，不得擅改协议、Schema、API、默认值。

### 3.2 首批分支范围（必须全部交付）

| # | 分支名 | 版本/加载器基线 | Java 字节码目标 | 通道 | 首批定位 |
| --- | --- | --- | --- | --- | --- |
| 1 | `1.7.10-Forge` | MC `1.7.10` + Forge（RFG 工具链，锁定具体 Forge 版本） | Java 8（major 52） | `unilogin:auth` | GTNH 重点专项；旗舰全栈与聊天/可选 GUI；兼容 Java 8/17/21/25 |
| 2 | `1.20.1-Forge` | MC `1.20.1` + Forge `47.x` | Java 17（major 61） | `unilogin:auth` | 现代三加载器互通基线 |
| 3 | `1.20.1-Fabric` | MC `1.20.1` + Fabric Loader + Fabric API + Loom（锁定版本） | Java 17（major 61） | `unilogin:auth` | 现代三加载器互通基线 |
| 4 | `1.20.1-NeoForge` | MC `1.20.1` + NeoForge `47.1.x` | Java 17（major 61） | `unilogin:auth` | 现代三加载器互通基线 |

首批不在范围（但契约已为其预留规则，不得虚报交付）：

- `1.6.4-Forge` 及 `1.6.4` 的 Legacy Fabric：协议保留通道 `unilogin`、无 UUID/仅规范化用户名主键（见 [PROTOCOL.md](PROTOCOL.md)、[SCHEMA.md](SCHEMA.md)），首轮不实现、不验收。
- 其他 MC 版本（`1.7.2`–`1.7.9`、`1.8`–`1.12.2`、`1.13`–`1.19.4`、`1.20.2`–`1.21.11`、`26.1`–`26.4.1` 及后续）的 Forge/Fabric/NeoForge 分支：后续批次按 §4 扩展；未建分支/未验收前一律视为未支持。
- 1.7.10 上游 TrueUUID 当前无可用构建时：必须提供可插拔强可信 SPI、默认拒绝未知非离线 UUID，并如实记录"未与上游 TrueUUID 实机联调"；不得声称已验证真实 TrueUUID 共生，也不得因此绕过安全默认值（见 [RUNTIME.md](RUNTIME.md)、[API.md](API.md)）。
- 代理端（Velocity/BungeeCord）插件形态：首版为可选/不做硬依赖；安全默认值按 [RUNTIME.md](RUNTIME.md)。

首批验收标准以 [../acceptance/FIRST_BATCH.md](../acceptance/FIRST_BATCH.md) 为准；任何分支未提供证据的检查项均按"未通过"处理。

### 3.3 全矩阵扩展策略

1. **存在性准则**：只为某 MC 版本**客观存在官方/公开可用构建**的加载器建立分支；不为不存在的组合造分支。每个新分支在创建前必须在 `docs/VERIFICATION.md` 记录所选加载器版本与可获取仓库的证据。
2. **新分支创建**：`git checkout --orphan <游戏版本>-<加载器>`，清理索引与工作树残留（`build/`、`.gradle/`、`run/`、`eclipse/` 等），从空树提交分支初始骨架（LICENSE、README、CONTRACT、文档基线、构建脚本）。
3. **同 MC 版本扩展新加载器**：必须复用该 MC 版本既有的 `Protocol Version` 线缆字节、加密、Schema（相同 `schemaVersion`）、API 语义与默认行为；必须通过与同版本已有加载器的脚手架字节向量、数据库共享/迁移与 API 契约测试。若已有同版本分支的协议/Schema 不可实现或存在缺陷，按 §9 走契约修订与版本递增，不得新分支私自变体。
4. **新 MC 版本扩展**：默认从 `Protocol Version 1`、`Schema Version 1`、`API 1.x` 起实现，除非因该版本平台限制需要变更，变更须经 lead 批准并递增相应版本号。新分支必须兼容 `schemaVersion=1` 的既有数据库（迁移）与 `API 1.x` 语义；其协议只承诺在该 MC 版本内与同版本其他加载器互通，不承诺跨 MC 版本互通。
5. **能力断代必须显式**：`1.6.4`（无 UUID、Legacy 网络、无现代事件）、`1.13+` Brigadier `greedyString`、`1.19+` 聊天签名、`1.20.2+` Configuration 阶段与 NeoForge 新网络 API、`1.20.5+` 数据组件等差异只能影响适配层；不得改变外部契约或降低安全要求。
6. **批次门禁**：一个批次只有在该批次全部分支通过 [../acceptance/FIRST_BATCH.md](../acceptance/FIRST_BATCH.md) 同名检查项（含同版本多加载器互通证据）后才算交付；首批未完成前不以"后续版本可编译"替代首批验收。兼容矩阵台账由 lead 维护，任何"已支持"声明必须有对应分支、产物与验收记录。
7. **不回溯修改已发布版本契约**：已发布 tag 的协议/Schema/API 语义不可变更；修复通过新 Mod 版本（及必要的版本号递增）发布。

### 3.4 跨加载器互通矩阵（同 MC 版本）

| MC 版本 | 加载器组合 | 线缆载荷 | 数据库 | API | 必须测试的证据 |
| --- | --- | --- | --- | --- | --- |
| `1.20.1` | Forge ↔ NeoForge、Forge ↔ Fabric、NeoForge ↔ Fabric（双端任意组合，含专用服务端 + 另一种加载器客户端） | 完全相同的 `unilogin:auth` 自定义载荷字节（含 `[discriminator][body]`，见 [PROTOCOL.md](PROTOCOL.md)） | 同一 `schemaVersion=1`，可共库/迁移 | 相同类名/签名/语义 | 客户端/服务端跨加载器握手+登录成功；共享 SQLite/MySQL 账号库读写；向量字节一致；见 `FIRST_BATCH.md` §B |
| `1.7.10` | Forge 单加载器（Legacy Fabric 若后续存在则同版本互通） | `unilogin:auth` 原始 payload（含 discriminator） | `schemaVersion=1` | 相同 API | 1.7.10 内部协议测试与跨 JDK 向量 |
| 其他 | 按 §3.3 扩展 | 同版本内一致；跨版本不承诺 | 相同 schemaVersion 可迁移/共享 | 遵循 SemVer | 各自验收报告 |

> 说明：跨加载器连接在不安装其他加载器 API 的原版/异构环境下的实际可达性由各实现验证并记录（例如 Forge 网络层不得因通道版本/注册握手拒绝合法对端，见 [PROTOCOL.md](PROTOCOL.md) §2.4、§9）。若某组合无法实机验证，必须在 `docs/VERIFICATION.md` 明确写"未验证/限制"，不得宣称已互通。

---

## 4. 专项契约索引（权威与不可偏离项）

以下文档与本文同属 `docs/contracts/`；实现分支必须逐份遵循并在 `docs/VERIFICATION.md` 给出逐项证据。

| 文档 | 权威范围 | 关键公共决定（摘要，细节以该文档为准） |
| --- | --- | --- |
| [PROTOCOL.md](PROTOCOL.md) + [protocol-vectors.json](protocol-vectors.json) | 双端线缆、加密、状态机、错误/结果码、向量 | Play 阶段；统一封套 `[discriminator u8 = messageType][magic "ULGN" + protocolVersion u16 + messageType u8 + fields]`；`unilogin:auth`（1.6.4 为 `unilogin`）；RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM；AAD = `unilogin:auth:v1` ‖ requestId；nonce 一次性原子消费；无客户端经 tick 宽限降级聊天；GUI↔聊天双向切换；未知/不兼容自动降级且不崩溃 |
| [SCHEMA.md](SCHEMA.md) | 数据库 DDL、迁移、持久化语义、Fail-Closed | 默认 SQLite；逻辑四表 `unilogin_meta`、`unilogin_accounts`、`unilogin_ip_bans`、`unilogin_pending_restore`（表前缀 `unilogin_` 可配）；`schemaVersion=1`；时间统一 epoch millis UTC；账号身份规则与软删除/清理由该文定义；SQLite WAL、`synchronous`、`busy_timeout`、写串行队列、停服排空与 checkpoint |
| [API.md](API.md) | 公共 Java API `io.github.codfish789.unilogin.api` | SemVer `1.0.0`；`UniLoginAPI` 只读查询；事件 `UniLoginPreAuthEvent`（可取消）、`UniLoginAuthSuccessEvent`、`UniLoginRegisterEvent`、`UniLoginLogoutEvent`、`UniLoginAuthFailureEvent`；认证方式枚举 `PASSWORD` / `PREMIUM_AUTO` / `IP_SESSION` / `FORCE_LOGIN`；严禁暴露密码、哈希、盐、密钥、会话令牌 |
| [RUNTIME.md](RUNTIME.md) | 配置键/默认值、命令与权限、审计、线程/安全/风控/数据库行为 | 默认值以该文为准：账号临时封禁默认开启、IP 维度默认关闭（防 NAT 误伤）；IP 免密默认关闭；BCrypt cost 默认 12；密码 6–64（上限可配至 128）；认证超时 60s（1.7.10-Forge 构建默认 120s）；`protocol.*` 默认值见 PROTOCOL.md §7.4；`online-mode=true` 默认休眠；LAN 默认关闭认证；审计 `logs/unilogin-audit.log` 绝不记录明文密码/哈希/盐/密钥 |
| [I18N_KEYS.md](I18N_KEYS.md) | 10 语种、键命名空间、占位符与回退 | 内置 `en_us`、`zh_cn`、`zh_tw`、`ja_jp`、`ko_kr`、`ru_ru`、`de_de`、`fr_fr`、`es_es`、`pt_br`；键前缀 `unilogin.chat.*` / `unilogin.gui.*` / `unilogin.kick.*` / `unilogin.cmd.*` / `unilogin.error.*`；禁止硬编码用户可见文案；缺失回退 `玩家语言 → 服务端默认语言 → en_us` |

冲突处理：任务书 > 专项契约 > 本文件摘要；项目级坐标/版本/分支/命名以本文件为准。

---

## 5. 每个产品分支的必备文件与合规声明

### 5.1 根目录必备（MUST）

```text
<分支根>/
├── LICENSE                 # MITNC-1.0 完整原文，逐字节等同 main 的 LICENSE
├── README.md               # 项目/分支简介、版本四元组、构建、使用、契约链接
├── CONTRACT.md             # 分支契约声明（模板见 §5.2），含四版本与基线
├── .gitignore              # 至少排除 build/ .gradle/ run/ eclipse/ *.db *.sqlite *.sqlite3 config/unilogin/ logs/ 及本地密钥/凭据
├── gradlew / gradlew.bat / gradle/wrapper/   # 可复现构建 wrapper
├── build 配置（build.gradle[.kts]、settings.gradle[.kts]、gradle.properties 等）
├── src/（或等价源码布局，结构自由）
├── docs/contracts/         # 基线契约副本（见 §5.3）
└── docs/VERIFICATION.md    # 真实验证记录（命令、结果、证据路径、未验证项）
```

- `.gitignore` 严禁忽略 `LICENSE`、`README.md`、`CONTRACT.md`、`docs/`、构建脚本或 `gradle/wrapper/`；`gradle-wrapper.jar` 必须入库以保证 wrapper 可用。
- 构建产物（`build/`）、`.gradle/`、`run/`、`eclipse/`、本地数据库（`*.db`/`*.sqlite`/`*.sqlite3`）、`config/unilogin/`、`logs/`、测试/生产凭据、密钥库、本地配置不得入库。
- 不得把其他分支的代码、产物或历史带入当前分支；`git log` 应显示本分支自根初始提交起的独立历史。
- 每个分支的 `README.md` 至少说明：分支名、MC 版本与加载器、四个版本值、Universal Jar 名、`./gradlew build` 命令、服务端与客户端安装方法、与契约文档的链接、许可证声明。

### 5.2 分支根 `CONTRACT.md` 必备声明（模板，按实际值替换尖括号；不得保留 TBD）

```markdown
# UniLogin 分支契约声明 — <游戏版本>-<加载器>

- 分支：`<游戏版本>-<加载器>`（orphan 独立分支，无共同历史）
- 契约基线：`main@<40 位提交 SHA>`，`docs/contracts/`（Spec 1.0）
- Spec Version：1.0
- Protocol Version：1
- Schema Version：1
- API Version：1.0.0
- Mod Version：1.0.0
- Mod ID：unilogin
- groupId：io.github.codfish789
- 基础包：io.github.codfish789.unilogin
- API 包：io.github.codfish789.unilogin.api
- 协议通道：`unilogin:auth`（`1.6.4` 为 `unilogin`）
- 线缆魔数：`ULGN`（`55 4C 47 4E`）；AAD 标签：`unilogin:auth:v1`
- 字节码目标：Java <8|17>（class major <52|61>）
- 构建：`./gradlew clean build` → `build/libs/UniLogin-1.0.0-<游戏版本>-<加载器>.jar`（唯一 Universal Jar）
- 许可证：MITNC-1.0（SPDX：LicenseRef-MITNC-1.0），根目录 `LICENSE` 原文
- 作者/提交者：Codfish789 <codfish@codfish.top>
- 契约偏离：无（如有，必须逐条列出 lead 批准的修订编号与影响；未批准偏离禁止合入）
- 验证入口：`docs/VERIFICATION.md`（含未验证项与限制）
```

- 分支 `CONTRACT.md` 必须与实际构建产物、代码常量、`README.md` 一致；每次发布递增版本时同步更新。
- 不得在分支根 `CONTRACT.md` 中重新定义/修改项目级常量或默认值；偏离只能来自 `main` 上 lead 冻结的契约修订。

### 5.3 契约基线副本

- 分支创建时必须把 `main` 基线（`CONTRACT.md`、`PROTOCOL.md`、`protocol-vectors.json`、`SCHEMA.md`、`API.md`、`RUNTIME.md`、`I18N_KEYS.md`）复制到 `docs/contracts/` 并作为该分支初始提交的一部分；文件内容不得在分支内私自改写，仅由 lead 在契约修订后同步并记录新基线 SHA。
- 若首批分支已先于文档定稿创建，分支须在首个实现提交前补齐该副本；`CONTRACT.md` 记录基线 SHA。
- 契约测试（尤其 `protocol-vectors.json`）作为构建/测试资源读取，不得篡改向量以适配实现。若确证向量有误，按 §9 报 lead 修订并递增/勘误，不得静默改测试。

---

## 6. Git 工作流、提交、标签与发布

### 6.1 身份与提交

- 作者与提交者：`Codfish789 <codfish@codfish.top>`；不要求 GPG/SSH 签名，但作者与提交者身份必须正确。
- 提交信息格式：`<type>(<scope>): <简明描述>`。
  - `<type>` 仅允许：`feat`、`fix`、`refactor`、`security`、`compat`、`i18n`、`api`、`build`、`docs`、`test`。
  - `<scope>` 为小写模块/领域：如 `contracts`、`protocol`、`crypto`、`network`、`auth`、`db`、`runtime`、`gui`、`commands`、`audit`、`i18n`、`trueuuid`、`build`、`ci`、`tests`。
  - 描述使用祈使/陈述短句（中文或英文均可，同一分支保持一致），不超过 72 字符；正文说明动机、影响与验证证据（尤其安全/契约/兼容提交）。
  - 示例：`docs(contracts): freeze Spec 1.0 protocol and schema contracts`、`feat(protocol): implement v1 challenge and AES-GCM submit`、`security(auth): enforce atomic nonce consumption and fail-closed`。
- 每次有效且可验证的修改完成后必须 `git add` + `git commit` 到本地仓库；禁止积压大量未提交改动；不得把构建产物/敏感文件提交。禁止 `git commit --amend` 已推送的共享提交；禁止对 `main` 或已有提交的共享分支 `git push --force`/`--force-with-lease`。
- `main` 的提交由 lead/architect 合入，`docs(contracts): ...` 等；产品分支提交只包含该分支范围。不得在提交信息、作者信息中写入任何密码、密钥、token 或真实玩家凭据。

### 6.2 分支隔离与集成

- 产品分支之间禁止 merge/rebase/cherry-pick/共享历史；`main` 与产品分支之间同样不建立合并关系（`main` 不 merge 产品分支；产品分支不 merge `main`）。
- 每个产品分支完成后推送同名远端分支：`git push -u origin <游戏版本>-<加载器>`；`main` 由 lead 推送 `git push origin main`。
- 子代理/实现者不得直接改动 `main` 或他人的 worktree/分支；发现契约矛盾按 §9 报告。
- 需要将产品分支修复同步到另一分支时，只能人工移植到对方分支并作为对方分支自己的独立提交；禁止用 merge/cherry-pick 建立历史链接。

### 6.3 提交范围卫生

- 单个提交只做一件事并保持可构建（至少不破坏编译/测试）；重构与行为变更分开提交；安全修复单独标注 `security(...)`。
- 提交前 `git status` 必须干净（除明确忽略项）；不得提交 `build/`、`.gradle/`、`run/`、`eclipse/`、`*.db`、`*.sqlite`、`*.sqlite3`、`config/unilogin/`、`logs/`、jars、测试密钥/证书/真实凭据或本地绝对路径。
- 不得改写/删除任务书 `unilogin_project_charter.md` 原文；`LICENSE` 不得删改（各分支必须完整保留原文）。

### 6.4 发布标签

- 标签格式：`v<Mod Version>+<游戏版本>-<加载器>`，例如 `v1.0.0+1.7.10-Forge`、`v1.0.0+1.20.1-NeoForge`。
- 标签类型：annotated tag（`git tag -a <tag> -m "UniLogin <Mod Version> for <游戏版本> <加载器>"`）；指向通过验收并已推送的产品分支发布提交（干净工作树构建的提交）。
- 仅 lead 在对应分支验收通过后创建并推送标签（`git push origin <tag>`）；实现子代理不得自行打发布标签。标签损坏/指向错误需 lead 批准后重打并记录；禁止移动已推送标签。
- 标签必须与产物、分支根 `CONTRACT.md` 的 Mod Version、JAR 名一致；同一标签不得指向不同提交。`main` 不使用产品发布标签。

### 6.5 发布检查（最小门禁）

1. 分支为 orphan、命名正确、历史独立、无跨分支 merge/rebase；根文件齐全，`LICENSE` 完整，`CONTRACT.md`/`README.md` 四版本一致；工作区干净且无禁止文件入库。
2. `./gradlew clean build` 通过，产出的唯一 Universal Jar 文件名精确、字节码版本正确；Dedicated Server 启动日志证明加载成功（无客户端类异常）；客户端/服务端双端功能测试通过。
3. `docs/VERIFICATION.md` 记录实际执行的命令、结果、证据路径与未验证项；向量、跨加载器互通、安全、数据库、i18n 等按 `FIRST_BATCH.md` 留证；守门测试不得删除/跳过核心断言。
4. 发布标签、推送完成后由 lead 更新矩阵/交付说明；未打标签前不得对外宣称正式发布版本（可称候选/测试构建，但仍禁止伪造验收）。

---

## 7. 许可与合规红线

- 全仓库及各分支统一采用 `MITNC-1.0`（SPDX：`LicenseRef-MITNC-1.0`，源 [https://github.com/the-shop/mitnc](https://github.com/the-shop/mitnc)）；根 `LICENSE` 为完整原文，不得改写、不得删除版权与许可声明。每个产品分支根目录均须包含完整 `LICENSE`；构建出的 jar 应随附许可证文本。
- 参考其他登录 Mod/插件（AuthMe、ForgeAuth、nLogin、LibreLogin 等）时只借鉴公开的行为/架构思想，不逐字复制受限制代码，不搬运其受版权保护的源码/资源；不得把其他项目的代码、名称、商标冒充为本项目；调研结论与来源由 `mod-researcher` 报告记录。发现许可证冲突立即报告 lead。
- 不得将任何真实玩家密码、哈希、盐、密钥、会话令牌、生产数据库或第三方私密代码提交入库或写入日志/文档/测试向量（测试向量仅使用公开固定的测试密钥并明确标注 test-only）。
- 不得规避正版验证；TrueUUID 等集成只能增强可信识别，默认不得把未知非离线 UUID 当作正版（见 [RUNTIME.md](RUNTIME.md)）。

---

## 8. 安全与行为的跨文档强约束（摘要）

以下条目是项目级红线，任何分支、加载器或版本适配均不得降低；实现细节与完整清单分别见 [PROTOCOL.md](PROTOCOL.md)、[RUNTIME.md](RUNTIME.md)、[SCHEMA.md](SCHEMA.md)、[API.md](API.md)、[I18N_KEYS.md](I18N_KEYS.md)。

1. **仅服务端持有敏感数据**：密码、密码哈希、随机盐、服务端临时私钥、nonce、会话状态只存于服务端内存/数据库；客户端不得持久化密码/哈希/盐/密钥/会话令牌；客户端本地配置只允许保存 `uiMode`（GUI/CHAT）与可选按键绑定（默认 `NONE`，`config/unilogin/client.json`）。日志、审计、聊天、API、命令反馈、事件对象不得泄露密码、哈希、盐或私钥（`UniLoginAuthFailureEvent` 不携带密码/哈希）。
2. **密码白名单与长度**：基础硬安全集共 **75 个字符**（52 字母 + 10 数字 + 13 符号：`A-Z a-z 0-9 _ . - ! @ # % ^ & * + = ?`），默认白名单正则 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$` 等价于全部 75 字符；`security.password.whitelistRegex` 仅可进一步收紧（**生效 = 硬安全集 ∩ 正则**），不得放开高危字符。默认长度 6–64，可配上限至 128，任何配置下最小不得低于 6；禁止静默 `trim()`/归一化。**所有新密码设置入口**（注册、首次设密、玩家改密、管理员代注册/改密）一致套用该策略；**LOGIN 不做当前密码策略校验，仅按存储哈希比对**（详见 RUNTIME.md §2.4 与 PROTOCOL.md §8.1）。1.13+ 命令使用 `greedyString()` 完整接收，不得让安全符号触发 Brigadier 解析错误。
3. **慢哈希**：默认 `BCrypt-SHA256`，存储格式 `$unilogin$bcrypt-sha256$12$<salt22><hash31>`，预哈希 `Base64(SHA-256(UTF-8(password)))` 44 字节 ASCII，独立随机盐，cost 默认 12（10–14 可配）；自动升级迁移；禁用明文/MD5/无盐 SHA 等弱存储。实际存储与升级细节见 [RUNTIME.md](RUNTIME.md)、[SCHEMA.md](SCHEMA.md)。
4. **传输防护**：按 [PROTOCOL.md](PROTOCOL.md) v1 的混合加密（RSA-2048 OAEP-SHA-256 + MGF1-SHA-256、AES-128-GCM、统一 AAD、一次性 nonce 原子消费、防重放、请求锁/冷却/超时）；明文、重放、格式错误、版本不兼容均需被拒绝/降级且不崩溃；加密与哈希在异步有界线程池执行，禁止阻塞主 tick、禁止 `Thread.sleep`。
5. **全维度未登录保护**：按任务书 §3.2 与 [RUNTIME.md](RUNTIME.md) 实现；1.19+ 聊天签名不得破坏，1.7.10 GTNH `FakePlayer` 等非玩家实体/FakePlayer 豁免，防顶号/大小写冒充，崩溃安全恢复表 `pending_restore`，防内存泄漏。此处只强调：这些是每个分支的验收硬条件，不得以"首版简化"跳过。
6. **Fail-Closed**：存储断开/损坏/查询异常、内部错误、加密/配置异常时一律禁止放行未认证玩家；保持锁定、拒绝或断开并输出 `ERROR` 告警并按契约退避；不得因异常回退到离线免密或默认放行。在线模式/单人/LAN 豁免只按 [RUNTIME.md](RUNTIME.md) 的显式条件生效。
7. **默认安全值不可静默放宽**：账号临时封禁默认开启、IP 维度默认关闭（防 NAT 误伤）；IP 免密默认关闭（TTL 30min 可配）；代理回环/未转发真实 IP 时默认拒绝免密并告警；`trustNonOfflineUuidAsPremium=false`；`online-mode=true` 默认休眠（可配置强制开启）；LAN 默认关闭认证；具体键与默认值以 [RUNTIME.md](RUNTIME.md) 为唯一权威。
8. **i18n**：所有用户可见文本（聊天、GUI、踢出/断开、命令反馈、错误、审计可读消息等）必须走键表，无硬编码、无裸露键；10 内置语种；locale 归一化与三级回退、`ClientSettings` 迟到刷新按 [RUNTIME.md](RUNTIME.md) 与 [I18N_KEYS.md](I18N_KEYS.md)。
9. **命令/权限/审计**：管理员命令按 OP4 与权限节点 `unilogin.admin.*`；`purge` 需二次确认；敏感命令参数在控制台/日志/聊天中脱敏；审计 JSONL 写入 `logs/unilogin-audit.log` 且不含明文密码/哈希/盐；详见 [RUNTIME.md](RUNTIME.md)。
10. **兼容与降级**：无客户端 Mod / 协议不兼容时自动降级为聊天命令模式，不得踢出普通玩家、不得崩溃或锁死界面；双端安装默认 GUI，支持 GUI↔聊天双向切换（按钮 + `/login gui` 类命令与可点击按钮）；握手宽限与超时使用 tick 调度而非阻塞睡眠。

---

## 9. 契约变更治理

1. **唯一权威**：`main` 的 `docs/contracts/` 是契约唯一权威；产品分支的 `docs/contracts/` 只是基线副本。lead 负责冻结与合入契约修订；契约作者/子代理不得在产品分支内私改契约语义。
2. **变更流程**：
   - 发现冲突、不可实现或缺口：立即 `send_message` 通知 lead 与对应契约作者，说明文档、章节、具体冲突、最小修订建议与影响范围；
   - lead 评估是否属于勘误（不改变线缆/存储/语义，仅澄清；记录 `Errata` 并更新文档与基线 SHA）或规范修订（递增相应版本：Protocol/Schema/API/Mod，必要时 Spec）；
   - 修订先在 `main` 定稿并更新 `protocol-vectors.json`/验收清单，再同步到受影响分支；实现者按新基线更新代码与测试并记录；
   - 已发布标签的版本不回溯改变语义；不兼容修复只能发新版本。
3. **勘误登记**：`main` 的 `docs/contracts/` 文档头部或 `CHANGELOG`（如有）注明勘误；无正式记录的口头/私聊约定无效。
4. **禁止**：实现与契约不一致却修改契约来迁就实现；删除或放宽守门测试；把测试向量改成"实现碰巧产生的字节"；在分支里保留 `TBD`/`TODO` 作为契约未决项（实现 TODO 必须不影响契约验收）。

---

## 10. 交付与验收对齐

- 每个分支的交付定义（DoD）以 `docs/acceptance/FIRST_BATCH.md` 为最低基线，并按本文件 §5、§6、§7、§8 补充项目级检查；验收证据由 `docs/VERIFICATION.md` 承载，必须真实、可复现、注明未验证项与限制；严禁虚构实机结果。
- 首批总体验收顺序：`1.7.10-Forge` 全栈打通 → `1.20.1-*` 三加载器分别构建/运行 → 三加载器协议字节/数据库/API 互通 → 全矩阵扩展。
- 发布与标签由 lead 在验收后执行；子代理/实现者的完成汇报必须包含：改动文件清单、构建/测试命令与结果、证据路径、未验证风险、契约偏离（如有）。

---

## 11. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| Spec 1.0 / 契约定稿 | 2026-12-23 | 初版：版本四元组、Universal Jar、孤立分支、首批范围与全矩阵策略、根文件模板、Git/标签/许可/治理规则；协议与专项细节见对应文档 |
| Spec 1.0 / 勘误 1 | 2026-12-23 | 仅澄清性勘误（不改变行为或线缆）：AuthSubmit 明文长度公式为 `28 + L_user + L_pw`；`AR` 允许集为 `{0..8,10..24,27..29,33,36,37}`；详见 `PROTOCOL.md §14.3`。基线 SHA 更新为本次勘误提交。 |
| Spec 1.0 / 勘误 2 | 2026-12-23 | 仅澄清：`protocol.chatReminderIntervalSeconds=0` 只禁用重复提醒，首次聊天指引与 GUI→CHAT 切换后的 `guide.chatMode` 始终立即发送；同步 RUNTIME.md §2.2/§10.3、PROTOCOL.md §9/§14.3、I18N_KEYS.md §4。无线缆/向量/DDL/API 变更；详见 §12（E-003）。基线 SHA 更新为本次勘误提交。 |

---

## 12. Errata（勘误记录）

以下勘误均由 verifier 独立复核或文档交叉核对发现，**不改变任何线缆字节、数据库 DDL 或公共 API 签名**。`main` 基线自 `4d2cc5d` 起经两次勘误提交（`95845ea`、本次）更新；各产品分支应文件级复制最新 `docs/contracts/`（不 merge main），并把新基线 SHA 写入分支根 `CONTRACT.md` 与 `docs/VERIFICATION.md`。

| 编号 | 登记于 | 日期 | 影响文档 | 内容 | 字节/行为影响 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| E-001 | 勘误 1（`95845ea`） | 2026-12-23 | PROTOCOL.md §4、protocol-vectors.json `resultCodeUsage.authResultAllowed` | `S2C_AUTH_RESULT` 允许集合更正为 `{0..8, 10..24, 27..29, 33, 36, 37}`（30 个码）：`25 ERR_TOO_MANY_ATTEMPTS`、`26 ERR_IDLE_TIMEOUT` 仅作为 `S2C_KICK.reason`，不在 AuthResult；`21` 仅 AuthResult；`30/31/32/34/35` 不在 AuthResult。原摘要误写 `10..29`；与 §4 表、§3.4、JSON `notes` 一致。 | 无线缆字节变更；JSON 仅元数据字符串更正 |
| E-002 | 勘误 1（`95845ea`） | 2026-12-23 | PROTOCOL.md §1.5、§5.3 | 明文长度公式更正为 `L_plain = 28 + L_user + L_pw`（原写 `29 +`，差 1）：28 = nonce 16 + requestId 8 + action 1 + userLen 1 + pwLen 2。范围 `29..204`、§3.9 偏移表与全部向量（28+8+15=51）原本即正确。 | 无线缆字节变更；仅公式文字勘误 |
| E-003 | 勘误 2（本次） | 2026-12-23 | RUNTIME.md §2.2/§10.3、PROTOCOL.md §9/§14.3、I18N_KEYS.md §4、CONTRACT.md §12 | `protocol.chatReminderIntervalSeconds=0` 统一为“**仅禁用重复提醒**；首次聊天指引（无客户端宽限到期后 / 协议不兼容降级时）以及 GUI→CHAT 切换后的 `guide.chatMode` **始终立即发送**”。原 RUNTIME `0=禁用` 有歧义；默认 10s 的重复提醒不变。 | 行为澄清，无字节变更；与 I18N_KEYS §4 第 5 条一致 |
