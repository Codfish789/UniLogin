# UniLogin 网络协议规范（PROTOCOL）

> 契约状态：**已定稿（Normative）** — Protocol Version `1`
> 适用版本：Spec Version `1.0`、Protocol Version `1`、Schema Version `1`、API Version `1.0.0`、Mod Version `1.0.0`
> 适用分支：`1.7.10-Forge`、`1.20.1-Forge`、`1.20.1-Fabric`、`1.20.1-NeoForge`（首批）；`1.6.4` 及其他后续版本分支按同一协议框架扩展。同 MC 版本的 Forge / NeoForge / Fabric **必须产生完全相同的线缆字节**；跨 MC 版本不承诺线缆互通。
> 关联文档：[CONTRACT.md](CONTRACT.md)、[protocol-vectors.json](protocol-vectors.json)、[SCHEMA.md](SCHEMA.md)、[API.md](API.md)、[RUNTIME.md](RUNTIME.md)、[I18N_KEYS.md](I18N_KEYS.md)、[../acceptance/FIRST_BATCH.md](../acceptance/FIRST_BATCH.md)

本文件是 UniLogin 可选客户端 Mod 与 UniLogin 服务端 Mod 在 Minecraft Play 阶段进行**双向模式协商、挑战下发、加密凭据提交、认证结果/踢出通知与 GUI↔聊天切换**的唯一权威二进制协议。所有实现（各版本、各加载器）必须逐字节遵循；任何线缆不兼容变更必须递增 `protocolVersion`（见 CONTRACT.md §1.2）。

规范词：**MUST / MUST NOT / 必须 / 严禁** 为强制要求；**SHOULD / 应当** 为默认必须遵循、偏离须在 `docs/VERIFICATION.md` 说明理由；**MAY / 可以** 为可选。除特别说明外，本文所有偏移量均以 **appFrame 起始（magic 第一个字节）为 0** 计；**线缆（wire）字节 = 1 字节 transport discriminator + appFrame**，因此 `wire 偏移 = appFrame 偏移 + 1`。每条消息的长度同时给出 `appFrameLen` 与 `wireLen = 1 + appFrameLen`（见 §1.5、§3）。

---

## 0. 范围、阶段与证据级别

### 0.1 适用范围

- **仅 Play 阶段**：协议帧只在玩家进入 Play 阶段（服务端已创建玩家连接、客户端已进入世界）后发送。不使用 Login、Configuration 阶段的任何自定义载荷；不修改 vanilla 握手、不要求客户端安装 Mod；不干预 TrueUUID 等第三方在 Login 阶段的工作。
- **服务端必备、客户端可选**：服务端始终运行协议栈并向所有未认证连接发送 Challenge（原版/未装 Mod 客户端会忽略未知自定义载荷）；只有安装了 UniLogin 兼容客户端并回复 ClientHello 后，才会进入 GUI 模式或受管聊天模式。无客户端/不兼容时自动降级为纯服务端聊天命令登录（§6.4、§6.12）。
- **所有判定以服务端为准**：客户端本地校验只用于交互体验；服务端必须独立重新校验格式、身份、nonce、冷却、在途、封禁与业务规则。客户端本地持久化只允许保存非敏感 UI 偏好（`lastUiMode`）与可选按键绑定（默认 `NONE`），严禁落盘密码/哈希/盐/密钥/会话令牌。
- **同 MC 版本跨加载器**：`1.20.1` 的 Forge、Fabric、NeoForge 分支必须生成与本文件及 `protocol-vectors.json` 完全一致的 appFrame/wire 字节，方可声明可互通；跨 MC 版本不承诺互通，但共用同一协议版本号与 AAD 标签。

### 0.2 证据与验证级别（截至 2026-12-23）

| 结论 | 依据 | 验证级别 |
| --- | --- | --- |
| Forge 1.20.1 `SimpleChannel.registerMessage(id, …)`：`IndexedMessageCodec.tryEncode` 先写 `target.writeByte(codec.index & 0xff)`，再调用业务 encoder；接收端 `IndexedMessageCodec.consume` 先读 1 字节 index 再调用业务 decoder | architect 对 Forge 1.20.1 源码的核实（`SimpleChannel` → `IndexedMessageCodec`）；NeoForge 47.x 同为 `net.minecraftforge.network` 包、同一 `IndexedMessageCodec` 实现（architect 核实其源码树） | **源码级已验证**；线缆抓包待首批三加载器实现测试复核 |
| Forge 1.20.1 `SimpleChannel.toVanillaPacket` 将载荷包成 vanilla `ServerboundCustomPayloadPacket`/`ClientboundCustomPayloadPacket(channel, data)`；`NetworkHooks.onCustomPayload` 对任意到达的 CustomPayload 按 channel 名路由给 `NetworkRegistry`→`NetworkInstance`（即 `IndexedMessageCodec.consume`） | 同上（architect 源码核实） | **源码级已验证**；跨加载器实机待验证 |
| 未注册的 index 在进入业务 decoder 前被 `IndexedMessageCodec.consume` 丢弃（仅 ERROR 日志）；Forge/NeoForge **无法**对未注册 discriminator 回 `S2C_ERROR(34)` | architect 源码核实 | **源码级已验证** |
| Forge/NeoForge 若以固定 direction 注册，`validatePacketDirection` 会直接 `disconnect("Illegal packet received")`，绕过应用层违规计数 | architect 源码核实 | **源码级已验证**（因此 §2.3.1 强制无方向注册） |
| Fabric 1.20.1 的 `ServerPlayNetworking`/`ClientPlayNetworking` 基于 vanilla `CustomPayload`（`Identifier` 通道 + 原始 `PacketByteBuf` 数据），不隐式添加 discriminator | Fabric API 公开网络模型；本协议要求 Fabric 适配层显式写入/读取 discriminator | **设计约束**；Fabric 向量实测待 `1.20.1-Fabric` 实现验证（scout-modern 工具链报告另列版本） |
| 1.7.10 Forge 使用 `NetworkRegistry.INSTANCE.newEventDrivenChannel("unilogin:auth")`/`FMLProxyPacket`（或等价 `SimpleNetworkWrapper` 单字节 id）时，原始载荷无额外前缀（或由 `SimpleNetworkWrapper` 写 1 字节 id） | Forge 1.7.10 公开实现语义；`scout-legacy` 报告另列工具链细节 | **待实机/源码复核**：1.7.10 分支必须通过 `protocol-vectors.json` 字节测试确认线上载荷 = `discriminator || appFrame` |
| 1.6.4 `Packet250CustomPayload`/`IPacketHandler` 原始 data 无前缀；通道 `unilogin` | 任务书 §2.3；后续批次实现 | **后续批次验证**（不属首批） |
| RSA-2048 OAEP-SHA-256（MGF1-SHA-256，显式 `OAEPParameterSpec`）+ AES-128-GCM KAT | architect 在 JDK 8u503 / 11 / 17 / 21 / 25 / 26 上实跑：RSA 密文可被测试私钥解出 AES key，AES-GCM 加解密一致；默认 `OAEPWithSHA-256AndMGF1Padding`（MGF1-SHA1）解同一密文抛 `BadPaddingException`；改 AAD/篡改密文抛 `AEADBadTagException` | **跨 6 个 JDK 实测验证** |
| 本题向量中的 AuthSubmit 完整 wire hex | architect 按其字段顺序与 KAT 构造；本文件作者用独立 JCA 程序复核（见 §12、`protocol-vectors.json`） | **已复核**（见 §12.3） |

> 验证级别说明：任何"源码级/设计约束"结论在首批对应分支的实机/单测通过前不得被宣称为"实机已验证"；各分支 `docs/VERIFICATION.md` 必须记录实际执行的字节级与实机测试及未验证项。

### 0.3 参考实现边界

- 参考 [AuthMeReloaded](https://github.com/AuthMe/AuthMeReloaded)（GPL-3.0）的**行为模式**（未登录聊天命令流程、超时/失败踢出、临时封禁、聊天/命令白名单）与 [ForgeAuth](https://github.com/ForgeAuth/ForgeAuth)（Apache-2.0）的**双端 GUI 形态**；只借鉴公开行为与架构思想，**不复制任何源码/资源**。详见 §13。
- 本协议所有字节布局、字段、枚举与向量均为本项目独立定义。

---

## 1. 数据类型、常量与长度口径

### 1.1 基本类型

| 类型 | 长度 | 编码 |
| --- | --- | --- |
| `u8` | 1 B | 无符号整数 0..255 |
| `u16` | 2 B | 无符号整数，**大端**（网络字节序） |
| `u32` | 4 B | 无符号整数，大端 |
| `u64` | 8 B | 无符号整数，大端（Java 以 `long` 承载，按无符号位模式比较/拼接） |
| `bool` | 1 B | `0x00` = false，`0x01` = true；其他值非法 |
| `bytes[n]` | n B | 定长原始字节 |
| `utf8` | 变长 | 严格合法 UTF-8 字节序列（不接受过长编码、代理项、截断序列）；**无 NUL 终止符** |
| `ascii` | 变长 | 仅 `0x20–0x7E` 中允许字符集的 ASCII 字节 |

**全部多字节整数为大端**。协议不使用 NBT、JSON、VarInt、Java 序列化或平台默认字节序；不使用隐式填充/对齐；不使用长度前缀包裹整帧（长度由传输层载荷边界给出，字段内部各自带长度上限）。未知枚举值、越界长度、尾随多余字节、截断字段一律按 §2.6 处理（除特别注明"忽略"的信息性字段外）。

### 1.2 协议常量

| 常量 | 值 |
| --- | --- |
| `PROTOCOL_VERSION` | `1`（`u16` = `0x0001`） |
| `MAGIC` | 4 字节 `55 4C 47 4E`（ASCII `ULGN`） |
| `AAD_LABEL` | 16 字节 ASCII `unilogin:auth:v1` = `75 6E 69 6C 6F 67 69 6E 3A 61 75 74 68 3A 76 31` |
| 通道名（`1.7.10+`） | `unilogin:auth`（13 字节；Forge `ResourceLocation("unilogin","auth")`、Fabric `Identifier("unilogin","auth")`） |
| 通道名（`1.6.4`） | `unilogin`（8 字节） |
| 加密套件 | RSA-2048-OAEP-SHA-256(MGF1-SHA-256) 包裹 16 字节 AES-128 密钥 + AES-128-GCM（12 B IV，128-bit tag） |
| 最大入站帧字节（默认配置） | `protocol.maxInboundMessageBytes = 4096`；协议硬上限 4096 |
| 每条连接最大应用层协议违规次数 | `8`（固定常量，不配置） |
| 最大在途校验数 | 每玩家/连接固定 `1`（`protocol.maxInFlightPerPlayer` v1 恒为 1，非法配置回退 1） |

### 1.3 消息类型与 transport discriminator 一览

`transport discriminator` 仅 1 字节，取值等于 `messageType`；appFrame 的公共头再次携带同一 `messageType`。**本协议 v1 中可达的 discriminator 集合为下列 9 个值，其余全部未注册**。

| discriminator / messageType | 名称 | 方向 | appFrameLen（含 7 B 头） | wireLen（=1+appFrameLen） |
| --- | --- | --- | --- | --- |
| `0x01` | `S2C_AUTH_CHALLENGE` | 服务端 → 客户端 | 变长：`39 + L_pub + L_regex + L_title + L_welcome` | `appFrameLen + 1`（默认/典型示例见 §3.1） |
| `0x02` | `S2C_MODE_STATE` | 服务端 → 客户端 | `12` | `13` |
| `0x03` | `S2C_OPEN_GUI` | 服务端 → 客户端 | `11` | `12` |
| `0x04` | `S2C_AUTH_RESULT` | 服务端 → 客户端 | `32` | `33` |
| `0x05` | `S2C_KICK` | 服务端 → 客户端 | `17` | `18` |
| `0x06` | `S2C_ERROR` | 服务端 → 客户端 | `15` | `16` |
| `0x11` | `C2S_CLIENT_HELLO` | 客户端 → 服务端 | `10 + L_locale + L_ver`（13..74） | `11 + L_locale + L_ver`（14..75） |
| `0x12` | `C2S_MODE_SWITCH` | 客户端 → 服务端 | `8` | `9` |
| `0x13` | `C2S_AUTH_SUBMIT` | 客户端 → 服务端 | `287 + L_ct`（`332..507`，因 `L_ct ∈ [45,220]`） | `333..508` |

保留/未注册的 discriminator：`0x00`、`0x07–0x10`、`0x14–0xFF`。v1 **不得**为它们注册消息；收到时按 §2.6 处理（传输层静默丢弃，不进入应用层、不计应用层违规）。新增消息类型必须递增 `protocolVersion`，不得在 v1 上私自扩展。

### 1.4 长度口径（appFrameLen vs wireLen）

- `appFrame` = 公共头（7 B）+ 字段。`appFrameLen` 指 **appFrame 的字节数（含 7 B 公共头）**。
- `wire`（频道 data / 线上载荷）= `1 B transport discriminator || appFrame`。`wireLen = appFrameLen + 1`。
- `S2C_AUTH_RESULT` 的"固定 32 B"、`S2C_KICK` 的"固定 17 B"、`S2C_ERROR` 的"固定 15 B"均指 **appFrameLen**；其 `wireLen` 分别为 33、18、16。
- Forge/NeoForge 的 `SimpleChannel` 自动写入/剥离 discriminator 字节：encoder 只写 `appFrame`（`appFrameLen` 字节）；decoder 只读 `appFrame`。Fabric/1.7.10/1.6.4 适配层自行写入/验证/剥离首字节 discriminator，业务层同样只处理 `appFrame`。
- `protocol-vectors.json` 中每个向量同时给出 `appFrameLen`、`appFrameHex`、`wireLen`、`wireHex`；测试必须两者都比对（Forge/NeoForge 注册层输入输出为 appFrame，频道抓包为 wire）。

### 1.5 字段上限常量

| 字段/对象 | 约束 |
| --- | --- |
| `rsaPublicKeyDer` | 长度 `u16`，`256..512` 字节；必须是合法 X.509 SubjectPublicKeyInfo DER、`RSA` 公钥、模数位长恰为 `2048`；测试密钥为 294 字节（生成实现应输出 294 B 的 2048-bit e=65537 SPKI） |
| `whitelistRegex` | UTF-8/ASCII 1..256 字节；必须为合法 Java 正则；必须只匹配基础白名单子集（见 §8.1） |
| `title` | UTF-8 0..128 字节；不允许控制字符（`0x00–0x1F` 除 `\n` 外、`0x7F`）；客户端按纯文本渲染，不解析 `§` 或任何格式码 |
| `welcome` | UTF-8 0..512 字节；同上（允许 `\n`） |
| `locale` | ASCII 2..32 字节，仅 `[A-Za-z0-9_-]` |
| `clientModVersion` | ASCII 1..32 字节，仅 `[A-Za-z0-9._+-]`（如 `1.0.0`） |
| `username`（AuthSubmit 明文） | 有效 UTF-8，1..48 字节；须与连接玩家名（`GameProfile.name`）按 ASCII 大小写不敏感相等；MC 玩家名实际 ≤16 字符 |
| `password`（AuthSubmit 明文） | 原始 UTF-8 字节 0..128 字节，**不 trim、不归一化、不截断**；合法密码必须全部落在白名单 ASCII 集内，故有效密码字符数 = 字节数 |
| AuthSubmit 明文总长 | `28 + L_user + L_pw`（nonce 16 + requestId 8 + action 1 + usernameLen 1 + passwordLen 2 = 28），范围 `29..204` 字节（`L_user ∈ [1,48]`、`L_pw ∈ [0,128]`；最小 28+1+0=29，最大 28+48+128=204） |
| AuthSubmit GCM 密文（含 tag） | `L_ct = L_plain + 16`，范围 `45..220` 字节 |
| AuthSubmit 整帧 | `appFrameLen = 287 + L_ct ∈ [332,507]`；`wireLen ∈ [333,508]`；入站还须 ≤ `min(4096, protocol.maxInboundMessageBytes)` |
| 其他定长/有界消息 | 见 §3；`S2C_ERROR.retryAfterMs` 0..5000；`S2C_AUTH_RESULT.retryAfterMs` 0..5000；`banRemainingMs` 0..2^63-1（毫秒） |

---

## 2. 传输层、通道与统一封套

### 2.1 统一线上布局（所有加载器、所有版本）

```text
channel data (wire, 即传输层载荷):
  offset 0      : transportDiscriminator  u8   = messageType（0x01..0x06 S2C；0x11..0x13 C2S）
  offset 1..    : appFrame（appFrameLen 字节）
                    appFrame[0..3]   = MAGIC "ULGN" (55 4C 47 4E)
                    appFrame[4..5]   = protocolVersion u16be (= 0x0001)
                    appFrame[6]      = messageType u8（必须 == transportDiscriminator）
                    appFrame[7..]    = 消息字段（见 §3）
```

- 接收方先取得 `discriminator`（Forge/NeoForge 由传输层剥离后把 appFrame 交给 decoder；Fabric/1.7.10/1.6.4 由适配层读取首字节后剥离，再交业务层），然后解析 `appFrame` 的 7 B 公共头。
- **一致性校验**：`discriminator` 必须是已注册值；`appFrame[6]` 必须等于 `discriminator`；`appFrame[0..4]` 必须等于 `ULGN`；`appFrame[4..5]` 必须等于 `0x0001`（不兼容版本按 §6.12 处理，不按普通违规）。任一不一致（已注册 discriminator 前提下）→ 应用层协议违规（§2.6）。
- 方向校验：S2C 号段（0x01–0x06）只允许服务端→客户端；C2S 号段（0x11–0x13）只允许客户端→服务端。已注册但方向错误 → 应用层协议违规。
- 空帧/短于 7 字节/超过上限/尾随多余字节（未在字段表列出的剩余字节）→ 应用层协议违规（或按 §2.6 的截断/超长规则）。
- **未注册 discriminator**（`0x00`、`0x07–0x10`、`0x14–0xFF`）：传输层丢弃，见 §2.6。

### 2.2 通道与版本

| MC 版本 | 通道名 | 说明 |
| --- | --- | --- |
| `1.6.4` | `unilogin` | `Packet250CustomPayload` / `IPacketHandler`；无 UUID；后续批次实现（通道名 8 字节） |
| `1.7.10` 及以上全部版本 | `unilogin:auth` | 1.7.10 起 Netty/FML 通道（13 字节 ≤ 20 字节上限，且符合 1.13+ `namespace:path` 规范） |

- 自 `1.7.10` 起**所有版本统一**使用 `unilogin:auth`；不得按版本改名、不得加 `v1` 后缀。Forge `ResourceLocation("unilogin","auth")` 与 Fabric `Identifier("unilogin","auth")` 字符串化均为 `unilogin:auth`。
- 未知/第三方通道：本 Mod **MUST 忽略**，不得注册通配监听、不得修改其他通道载荷。

### 2.3 各加载器适配要求（逐条 MUST）

#### 2.3.1 Forge 1.20.1（`1.20.1-Forge`）与 NeoForge 1.20.1（`1.20.1-NeoForge`）

依据：architect 对 Forge 1.20.1 源码的核实；NeoForge 47.x 仍为 `net.minecraftforge.network` 的同一 `SimpleChannel`/`IndexedMessageCodec` 实现。

1. 通道：`new ResourceLocation("unilogin", "auth")`，在 `NetworkRegistry.newSimpleChannel(channel, () -> "1", clientAcceptedVersions, serverAcceptedVersions)` 中创建**唯一一个** `SimpleChannel` 实例。
2. 版本协商：两个谓词必须接受一切版本字符串（`v -> true`；等价于 `NetworkRegistry.acceptMissingOr("1")` 的语义且更宽，包含 Forge 的 `NetworkRegistry.ABSENT` 与 `ACCEPT_VANILLA` 特殊值），即 `"1"` 仅作声明，不在传输层拒绝任何对端。**严禁**使用只接受 `"1"` 的谓词（如 `"1"::equals`）：Forge/NeoForge 的 `NetworkRegistry.acceptsVanillaClientConnections()` 会用 `ACCEPT_VANILLA` 特殊串测试 server 谓词，若不接受，服务端会直接以 "This server has mods that require Forge to be installed on the client." 拒绝所有 Fabric/原版客户端（scout-modern 对 Forge 47.4.32/NeoForge 47.1.106 源码核实）。原因：协议不兼容必须走应用层自动降级聊天（§6.12），不得在 Forge 通道握手阶段直接断开 Forge/Fabric 对端。客户端/服务端的应用层 `protocolVersion` 判断在 Challenge/ClientHello 中完成。
3. 注册：在**同一个 SimpleChannel** 上用**无固定方向**的 `registerMessage(index, clazz, encoder, decoder, consumer)`（或等价的 messageBuilder 且**不调用/不固定 `NetworkDirection`**）为下表 9 个 index 各注册 1 条消息；`index` 即 `messageType`（`0x01–0x06`、`0x11–0x13`），**全局唯一、S2C 与 C2S 号段不冲突**。客户端与服务端都在 common 初始化阶段注册相同的 9 条（这样服务端也能收到并识别越权 S2C 型消息，用于方向违规计数）。
   - **严禁**固定 direction：Forge 的 `validatePacketDirection` 会在进入业务 handler 前直接 `disconnect("Illegal packet received")`，导致无法实现"方向错→应用层违规计数→8 次 Kick(31) 并先发 Kick 再断开"。方向合法性由业务 handler 在应用层判定。
   - **严禁**额外注册其他 index（包括 0x00），否则会改变未注册 discriminator 的线上语义。
4. `encoder(message, FriendlyByteBuf out)`：**只写 appFrame**（从 `MAGIC` 到字段末尾，长度 = `appFrameLen`）；必须确保 `out.writableBytes()`/上限校验并拒绝生成超过 4096 的帧。`SimpleChannel`/`IndexedMessageCodec.tryEncode` 会在此前写入 1 字节 `index & 0xff`（即 discriminator）。
5. `decoder(FriendlyByteBuf in)`：读取该消息的完整 `appFrame`（`in.readableBytes()` 必须等于该 index 对应消息的合法长度）；**先校验**长度 ≤ `min(4096, protocol.maxInboundMessageBytes)`，不合法时抛受控异常或返回携带错误的包装对象；**禁止**依赖未校验长度的大数组分配。`decoder` 拿到的字节不含 discriminator。
6. `consumer`：首先校验 `appFrame` 的 magic、protocolVersion、`appFrame.type == index`、方向与业务状态；全部通过后才按 §6 处理。异常必须捕获，不得让异常逃逸导致服务端进程崩溃；违规计数/断开在服务端主线程或线程安全状态下执行。
7. 发送：
   - 服务端→客户端：`INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), message)`（或等价发送入口）；客户端→服务端：`INSTANCE.sendToServer(message)`（若所用 Forge/NeoForge 47.x 补丁无该便捷方法，使用等价的 `PacketDistributor.SERVER`/server-bound 发送入口；线上字节不变）。
   - 任何发送入口在线上都必须产生 `wire = [messageType u8][appFrame]`（由 `IndexedMessageCodec` 写入 index 字节）。
   - **跨加载器投递**：Forge/NeoForge 服务端向**未参与 Forge 通道握手的兼容客户端**（如 Fabric 客户端安装 UniLogin）发送时，若 `SimpleChannel.send` 因对端未在 Forge 通道注册表中而拒绝/丢弃，适配层 **MUST** 回退为直接发送 vanilla `ClientboundCustomPayloadPacket(channel, data)`（`data` = `wire` 字节）；客户端→Forge/NeoForge 服务端同理可回退为 `ServerboundCustomPayloadPacket`。依据：`NetworkHooks.onCustomPayload` 对任意到达的 CustomPayload 按通道名路由到 `NetworkRegistry`（architect 源码核实），因此两种发送路径接收端等价。跨加载器是否可用的实机结论必须写入 `docs/VERIFICATION.md`。
8. 未注册 index：`IndexedMessageCodec.consume` 在进入 decoder 前丢弃并打 ERROR 日志；**不得**期望 Forge/NeoForge 回 `S2C_ERROR(34)`（见 §2.6）。
9. 通道资源/线程：`SimpleChannel` handler 可能运行在网络线程；ASCII 解析/校验可同步执行，业务状态变更、计时器、回包必须切回服务端主线程（`server.execute(...)` 或在 `ServerTickEvent` 驱动的队列中处理），严禁阻塞网络线程或在其中访问非线程安全的服务端状态。

#### 2.3.2 Fabric 1.20.1（`1.20.1-Fabric`）

1. 通道：`new Identifier("unilogin", "auth")`（字符串 `unilogin:auth`）；使用 Fabric API `net.fabricmc.fabric.api.networking.v1` 的 `ServerPlayNetworking` / `ClientPlayNetworking`（具体方法名以 scout-modern 锁定的 Fabric API 版本为准；1.20.1 为 `Identifier` + `PacketByteBuf` 形式）。
2. 发送：服务端 `ServerPlayNetworking.send(player, channel, buf)`，`buf` 写入完整 `wire = discriminator || appFrame`；客户端 `ClientPlayNetworking.send(channel, buf)` 同理。**必须显式写 discriminator**（Fabric 不会自动写）。
3. 接收：`ServerPlayNetworking.registerGlobalReceiver(channel, (server, player, handler, buf, responseSender) -> ...)` / `ClientPlayNetworking.registerGlobalReceiver(channel, (client, handler, buf, responseSender) -> ...)`；复制 `buf.readBytes(...)` 后读取首字节 discriminator，校验属于合法集合且 `== appFrame.type` 后再解析；业务处理切回服务端/客户端主线程。
4. payload 大小：1.20.1 vanilla `CustomPayload` 的 **C2S 上限为 32767 字节**（`ServerboundCustomPayloadPacket`：`Payload may not be larger than 32767 bytes`）、**S2C 上限为 1048576 字节**（`ClientboundCustomPayloadPacket`），均作用于整个 data（即含首字节 discriminator 的 wire）。Fabric 的 `ServerPlayNetworking`/`ClientPlayNetworking` 与 Forge 的 raw 回退使用同一 vanilla 上限（scout-modern 实测客户端 jar 常量）。本协议帧（最大 1448 B wire）远小于该值，但仍必须先校验 `<= min(4096, protocol.maxInboundMessageBytes)`。
5. Fabric API 不参与 Forge 通道握手，不会因通道版本断开；对端 Forge/NeoForge 服务端可能以原始 `ClientboundCustomPayloadPacket` 发送（见 §2.3.1 第 7 条），Fabric 的 receiver 照常收到。

#### 2.3.3 1.7.10-Forge（`1.7.10-Forge`）

1. 通道：`"unilogin:auth"`（13 字节；1.7.10 通道名上限 20 字节）。推荐用 `NetworkRegistry.INSTANCE.newEventDrivenChannel("unilogin:auth")` 得到 `FMLEventChannel`，监听 `FMLNetworkEvent.ServerCustomPacketEvent` / `ClientCustomPacketEvent`；发送 `FMLProxyPacket(new S3FPacketCustomPayload("unilogin:auth", wire), "unilogin:auth")`（`wire = discriminator || appFrame`）。或使用 `SimpleNetworkWrapper` 按 discriminator 注册消息（id=messageType），并验证线上字节与向量一致。
2. 业务层只处理 `appFrame`（读取并校验首字节 discriminator == appFrame.type）。1.7.10 的 `FMLProxyPacket`/`S3FPacketCustomPayload` 不再添加额外 discriminator；若采用 `SimpleNetworkWrapper`，其 1 字节 discriminator 即 `messageType`，业务 encoder 仍只写 appFrame。
3. payload 上限：1.7.10 `S3FPacketCustomPayload` 的 `short` 长度上限为 **32767 字节**；本协议最大帧 1448 字节（Challenge）/508 字节（AuthSubmit），远低于上限，无需分片。
4. 必须在网络线程复制 `ByteBuf` 数据（`payload().readBytes(...)`）并在服务端主线程处理；释放/不持有 `FMLProxyPacket`；不得阻塞网络线程。
5. 1.7.10 的 `SimpleNetworkWrapper`/事件通道与 `FMLProxyPacket` 的精确行为以 `scout-legacy` 报告与分支实测为准；**验收硬条件**：抓包/单测证明线上载荷与 `protocol-vectors.json` 的 `wireHex` 完全一致。

#### 2.3.4 1.6.4（后续批次，`1.6.4-Forge` 等）

- 通道 `unilogin`（8 字节）；`Packet250CustomPayload` + 实现 `IPacketHandler`；`data` = `wire = discriminator || appFrame`；无 UUID（连接身份为规范化小写用户名）；无现代 Netty/事件 API。协议公共头/AAD 标签/消息格式与 v1 完全一致，便于后续共享协议测试向量。1.6.4 不属首批交付，任何未实机验证的 1.6.4 支持声明无效。

#### 2.3.5 后续版本/加载器

- 自 1.7.10 起一律使用 `unilogin:auth` 通道名。若新版本加载器使用不同的自定义载荷 API（如 NeoForge 20.2+ `RegisterPayloadHandlersEvent`/`PayloadRegistrar`、Fabric 1.20.5+ codec、1.20.2+ Configuration 阶段等），适配层仍必须生成/解析本文件规定的 `wire = discriminator || appFrame`；不得改变字节布局、不得依赖传输层隐式前缀（除非该 API 的隐式前缀恰好为 1 字节且等于 messageType，并经向量验证）。协议发送仍在 Play 阶段。

### 2.4 通道版本握手与自动降级

- Forge/NeoForge 的 `SimpleChannel` 通道版本谓词接受一切（§2.3.1 第 2 条），因此 Forge/NeoForge/Fabric 同版本连接的传输层不会因协议版本差异断开。
- 应用层兼容性由 `appFrame.protocolVersion` 决定：服务端在 Challenge 中声明 `1`；客户端仅在 `protocolVersion == 1` 时发送 ClientHello/AuthSubmit；不兼容时双方按 §6.12 自动降级为聊天命令模式，不崩溃、不锁死界面、不强制踢出普通玩家。
- 未知通道/未安装 Mod 的客户端：其传输栈忽略 `unilogin:auth` 载荷；服务端照常发 Challenge，收不到 ClientHello，宽限后发聊天指引（§6.4）。

### 2.5 各版本协议帧上限

| 版本/加载器 | 传输层载荷上限 | 本协议强制上限 |
| --- | --- | --- |
| 1.20.1 Forge / NeoForge | vanilla `CustomPayload`：C2S 32767 B、S2C 1 MiB（1048576 B），均作用于整个 wire（含 discriminator） | 入站帧 ≤ `min(4096, protocol.maxInboundMessageBytes)`（协议硬上限 4096，远小于传输层上限）；最大合法帧 1448 B（Challenge）/ 508 B（AuthSubmit wire） |
| 1.20.1 Fabric | 同 vanilla：C2S 32767 B、S2C 1 MiB（均作用于整个 wire，含显式 discriminator） | 同上 |
| 1.7.10 Forge | `S3FPacketCustomPayload` short 长度 32767 B | 同上（入站 ≤ 4096，最大合法帧同上） |
| 1.6.4 | `Packet250CustomPayload` ≤ 32767 B | 同上 |

- 服务端在解析任何入站 `C2S` 帧前必须检查长度上限（不依赖传输层）；超过 `min(4096, protocol.maxInboundMessageBytes)` 的帧直接丢弃/拒绝，不得按字段继续读取（防止内存放大/截断攻击）。出站帧由实现保证不超过字段上限。
- 客户端对入站 `S2C` 帧同样先检查 ≤ 4096（协议硬上限；默认配置 4096），超长丢弃并记本地日志，不分配无界内存。

### 2.6 未知、畸形与违规处理（统一规则）

| 情形 | Forge/NeoForge 行为（源码级） | Fabric / 1.7.10 / 1.6.4 适配层 MUST | 应用层违规计数 |
| --- | --- | --- | --- |
| **未注册 discriminator**（`0x00`、`0x07–0x10`、`0x14–0xFF`） | `IndexedMessageCodec.consume` 在进入 decoder 前丢弃并记 ERROR 日志；无法回 `S2C_ERROR(34)` | **静默丢弃**，不崩溃、不断开合规连接；MAY 回一次 `S2C_ERROR(34)`（同一连接建议限一次）；**不得**计应用层违规 | **不计** |
| 已注册 discriminator，但 `appFrame` 的 `type != discriminator`、magic 错、协议版本不符、截断、长度/枚举越界、尾随多余字节、方向错 | decoder 可能已按 index 分派到错误消息类；业务 handler/decoder 必须自查并拒绝 | 丢弃该帧；服务端计 1 次违规；客户端忽略（可提示一次）并保持连接 | **计**（服务端） |
| 协议版本不符（`appFrame.protocolVersion != 1` 但 magic/长度/类型可识别） | handler 识别后按 §6.12 处理 | 服务端回 `S2C_ERROR(30 ERR_PROTOCOL_VERSION)` 并降级聊天；客户端不解析字段、不提交、本地提示版本不兼容并降级；不计违规 | 不计（按降级流程） |
| 已注册 C2S 消息但载荷字段非法（版本 1 下） | 按各消息的拒绝规则回 `S2C_ERROR(18)` 或 `S2C_AUTH_RESULT(18)`；计 1 次违规 | 同左 | **计**（服务端） |
| 客户端收到无法识别的 S2C 消息体/未知 type | — | 忽略该帧、记一次本地日志；不崩溃、不改变认证状态；仅已注册 type 的字段越界按违规（客户端本地丢弃） | 不适用 |

**服务端违规阈值**：每连接应用层违规计数达到 **8** 时，服务端 MUST 在断开前尽可能发送 `S2C_KICK(reason = 31 ERR_PROTOCOL_VIOLATION, banRemainingMs = 0)`（若对端为兼容客户端），随后以 vanilla disconnect（本地化协议错误消息）断开连接，并清理会话。计数在连接/认证 episode 内累计，成功认证后重置为 0（或随连接关闭清除）。单次畸形不得直接导致服务端进程异常；所有解析异常必须捕获。

---

## 3. 消息定义

> 公共头（每条 appFrame 的前 7 字节，下文字段表均**从 appFrame 偏移 7 开始**）：
>
> | appFrame 偏移 | 大小 | 字段 | 值/校验 |
> | --- | --- | --- | --- |
> | 0 | 4 | `magic` | `55 4C 47 4E`（`ULGN`） |
> | 4 | 2 | `protocolVersion` | `u16` = `0x0001` |
> | 6 | 1 | `messageType` | 必须等于 `transportDiscriminator` |
>
> wire 偏移 = appFrame 偏移 + 1（wire[0] 为 discriminator）。字段表中 `appFrame offset` 已包含这 7 字节头。所有消息在末尾字段之后**不得**有多余字节（除注明可选字段的 0 长度情形）。

### 3.1 `S2C_AUTH_CHALLENGE`（0x01）— 认证挑战

服务端在每个认证 episode 开始及每次 Challenge 轮换时主动下发；携带当前挑战 nonce、临时 RSA 公钥、密码策略、超时与默认 UI 模式。对原版客户端无害（被忽略）。

| appFrame 偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0 | 4 | `magic` | bytes[4] | `ULGN` |
| 4 | 2 | `protocolVersion` | u16 | `1` |
| 6 | 1 | `messageType` | u8 | `0x01` |
| 7 | 16 | `nonce` | bytes[16] | 当前 Challenge 一次性随机 nonce（CSPRNG）；不得为全 0 之外另加固定值要求；同连接所有已发 nonce 不重复（推荐全服不可预测） |
| 23 | 2 | `rsaPublicKeyLen` | u16 | `256..512`；等于后续 DER 字节数 |
| 25 | `L_pub` | `rsaPublicKeyDer` | bytes | X.509 SPKI DER；RSA 公钥；模数位长 = 2048；测试密钥 294 B |
| 25+`L_pub` | 1 | `defaultUiMode` | u8 | `1` = GUI，`2` = CHAT；来自服务端 `ui.defaultUiMode`；**不得为 0** |
| 26+`L_pub` | 2 | `challengeTtlSeconds` | u16 | 当前 Challenge 有效秒数 = `clamp(ceil(protocol.challengeTtlMs/1000), 1, 3600)` |
| 28+`L_pub` | 2 | `authTimeoutSeconds` | u16 | 距离本连接认证截止的剩余秒数 = `clamp(ceil((authDeadline-now)/1000), 1, 3600)`；客户端倒计时显示用；服务端权威 |
| 30+`L_pub` | 1 | `remainingAttempts` | u8 | 当前连接剩余密码尝试次数（`auth.maxFailuresPerConnection`，默认 3；1..255） |
| 31+`L_pub` | 1 | `minPasswordLength` | u8 | 生效最小长度（默认 6；6..128） |
| 32+`L_pub` | 1 | `maxPasswordLength` | u8 | 生效最大长度（默认 64；6..128；≥ min） |
| 33+`L_pub` | 2 | `whitelistLen` | u16 | 1..256 |
| 35+`L_pub` | `L_regex` | `whitelistRegex` | utf8 | 生效密码白名单正则（默认 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）；须为合法正则且是基础白名单的子集 |
| 35+`L_pub`+`L_regex` | 2 | `titleLen` | u16 | 0..128 |
| 37+`L_pub`+`L_regex` | `L_title` | `title` | utf8 | 服务端自定义标题（已按服务端当前最佳语言渲染）；可空；纯文本 |
| 37+`L_pub`+`L_regex`+`L_title` | 2 | `welcomeLen` | u16 | 0..512 |
| 39+`L_pub`+`L_regex`+`L_title` | `L_welcome` | `welcome` | utf8 | 服务端自定义欢迎/公告文本；可空；纯文本（允许 `\n`） |

- `appFrameLen = 39 + L_pub + L_regex + L_title + L_welcome`；`wireLen = appFrameLen + 1`。最大合法值 `39+512+256+128+512 = 1447`（wire 1448）；默认配置典型值（`L_pub=294`、默认正则 `L_regex=28`、`L_title=0`、`L_welcome=0`）为 **361（wire 362）**；`protocol-vectors.json` 的 `s2c_auth_challenge`（title=`UniLogin` 8B、welcome=`Welcome to UniLogin!` 20B）为 389（wire 390）。
- 客户端校验：magic/version/type/discriminator；`protocolVersion != 1` → §6.12 降级；`rsaPublicKeyDer` 解析为 RSA 公钥且模数 2048；`defaultUiMode ∈ {1,2}`；`minPasswordLength ≥ 6`、`maxPasswordLength ≤ 128`、`min ≤ max`；`whitelistRegex` 可编译且长度为 1..256；`challengeTtlSeconds ≥ 1`、`authTimeoutSeconds ≥ 1`；`remainingAttempts` 任意 u8；`title/welcome` 合法 UTF-8 且无非法控制字符；末尾无多余字节。任一失败 → 丢弃该 Challenge、不发送 ClientHello/AuthSubmit（若尚未发送）；可重试等待下一次 Challenge；不崩溃。
- 服务端在发送 Challenge 前必须完成：进入 `UNAUTHENTICATED` episode、生成/复用本 episode 临时 RSA 密钥对（§5.1）、生成新 nonce、登记 nonce ledger、计算 `expiresAt = min(now + challengeTtlMs, authDeadline)`、启动/确保宽限计时器。Challenge 可异步生成（RSA keygen 不阻塞主线程）。

### 3.2 `S2C_MODE_STATE`（0x02）— 权威 UI 模式同步

服务端在确定/改变某连接的 UI 模式或 GUI 可见性时发送。`appFrameLen = 12`，`wireLen = 13`。

| appFrame 偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0..6 | 7 | 公共头 | — | type `0x02` |
| 7 | 1 | `mode` | u8 | `1` = GUI，`2` = CHAT；其他非法 |
| 8 | 1 | `guiOpen` | u8 | `0` 或 `1`；`mode == CHAT` 时必须为 `0`；`mode == GUI` 时 `1` 表示客户端应显示认证 GUI（配合 `OPEN_GUI` 或已打开），`0` 表示不显示 |
| 9 | 1 | `reason` | u8 | `0` UNSPECIFIED、`1` CLIENT_HELLO、`2` CLIENT_MODE_SWITCH、`3` COMMAND、`4` SERVER_DEFAULT、`5` REAUTH；信息性，客户端遇未知值按 UNSPECIFIED 处理 |
| 10 | 2 | `remainingAuthTimeoutSeconds` | u16 | 0..3600；已认证/豁免时为 0；未认证时为本连接剩余认证秒数（向上取整，至少 1） |

- 客户端处理：校验 `mode ∈ {1,2}`、`guiOpen ∈ {0,1}`、`mode==CHAT ⇒ guiOpen==0`、长度恰为 12；更新本地权威模式。`guiOpen == 0` → 立即在主线程关闭认证 GUI（并清除内存中的密码输入）；`mode == CHAT` → 不再允许本地快捷键直接弹 GUI（须经命令/请求由服务端重新打开）。`guiOpen == 1` 时等待/允许 `S2C_OPEN_GUI`（模式为 GUI 且已有 Challenge 时收到 `OPEN_GUI` 即打开）；若 `guiOpen == 1` 而 GUI 已打开则幂等保持。
- `mode == GUI, guiOpen == 0` 仅作过渡（例如刚切回 GUI 但 OpenGui 受冷却抑制），客户端不得自行打开。

### 3.3 `S2C_OPEN_GUI`（0x03）— 打开认证 GUI

`appFrameLen = 11`，`wireLen = 12`。

| appFrame 偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0..6 | 7 | 公共头 | — | type `0x03` |
| 7 | 1 | `form` | u8 | `1` = LOGIN（登录表单），`2` = REGISTER（注册表单）；服务端按连接身份对应账号是否存在/可注册决定 |
| 8 | 2 | `remainingAuthTimeoutSeconds` | u16 | 1..3600（未认证会话剩余认证秒数） |
| 10 | 1 | `reason` | u8 | `0` INITIAL（ClientHello 后首次）、`1` COMMAND_LOGIN_GUI（`/login gui` 等命令）、`2` CLIENT_REQUEST（ModeSwitch(GUI)/快捷键）、`3` REAUTH（退出登录/管理员重锁后）；信息性，未知值按 0 处理 |

- 仅当：对端为兼容客户端（已接受 ClientHello）、连接处于 `UNAUTHENTICATED`、`mode == GUI`、存在有效当前 Challenge、距上次发送 `OPEN_GUI`/进入 GUI 的 `guiReopenCooldownMs` 冷却已过（初始打开不受冷却限制）时才可发送；冷却期内命令/请求不得重复弹窗（服务端可通过聊天反馈提示稍候，但不发送 `OPEN_GUI`）。
- 客户端收到后：校验长度/`form ∈ {1,2}`/`remainingAuthTimeoutSeconds ≥ 1`；若未认证、已有有效 Challenge、且 `mode == GUI` → 在**主线程**打开对应表单的模态认证 GUI（若已打开则切换到该 form 并保留/清空策略：form 变化时清空密码框）；若尚未收到 Challenge 或已认证 → 忽略。重复 `OPEN_GUI` 幂等（已打开时不重复创建窗口；若 form 不同则切换表单并清空密码框）。
- GUI 行为（详规见 RUNTIME.md 与 I18N_KEYS.md；本协议只要求）：未认证 GUI 为模态，Esc 不得关闭；仅"切换为聊天框命令登录"按钮、断开连接按钮、认证成功/已认证、`MODE_STATE(guiOpen=0)`、KICK/断线可关闭；表单含用户名（只读/展示连接身份）、密码、注册确认密码、规则/剩余次数/倒计时提示、内联错误、明文/掩码切换、复制粘贴/Tab/Enter、切换按钮与断开按钮。关闭时清空密码内存与待提交请求。

### 3.4 `S2C_AUTH_RESULT`（0x04）— 认证结果

`appFrameLen = 32`，`wireLen = 33`。

| appFrame 偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0..6 | 7 | 公共头 | — | type `0x04` |
| 7 | 1 | `action` | u8 | 回显 `1` LOGIN / `2` REGISTER；若为 `0` 表示无法得知/不适用（解密前失败、或服务端主动通知） |
| 8 | 8 | `requestId` | u64 | 回显 AuthSubmit 明文外 clear `requestId`；`0` 仅保留给服务端主动 OK 通知（§6.8）；其他结果不得回 0（除非客户端确实发送 0，客户端实现不应发送 0：发送端应使用非零随机 u64，见 §7.4） |
| 16 | 2 | `code` | u16 | `ResultCode`（§4）；失败结果按表 |
| 18 | 1 | `remainingAttempts` | u8 | 本次结果之后本连接剩余密码尝试次数（0..255）；`OK` 与 `ERR_ALREADY_AUTHENTICATED` 固定为 `0xFF`；其余为当前剩余（禁/踢类为 0）；`ERR_RATE_LIMITED`/`ERR_REQUEST_IN_FLIGHT` 为当前未扣减值 |
| 19 | 4 | `retryAfterMs` | u32 | 0..5000；客户端在本次结果后至少等待该毫秒数（且若服务端轮换 Challenge，还须等新 Challenge 到达）才能发送下一次 AuthSubmit；0 = 无额外等待 |
| 23 | 8 | `banRemainingMs` | u64 | `code ∈ {ERR_ACCOUNT_TEMP_BANNED, ERR_IP_TEMP_BANNED}` 时必须 > 0，表示剩余封禁毫秒；其他 code 必须为 0（踢出 `S2C_KICK` 同码时同样给出） |
| 31 | 1 | `authMethod` | u8 | `0` NONE（非成功结果；或 REGISTER 仅建档未登录的 OK，见 §6.8）；`1` PASSWORD；`2` PREMIUM_AUTO；`3` IP_SESSION；`4` FORCE_LOGIN。`code == OK` 且 `authMethod ∈ {1..4}` ⇒ 已认证；`code == OK` 且 `authMethod == 0` 仅允许 `action == 2`（注册成功但未自动登录）；其他 code 必须为 `0` |

- 客户端匹配规则：只处理 `requestId == 当前 pending requestId` 的 AuthResult；服务端主动 OK 通知使用 `requestId == 0, action == 0, code == 0, authMethod ∈ {1..4}`，任何未认证状态下收到都接受。其他不匹配的 AuthResult（除主动 OK 外）一律忽略（可能为旧请求的迟到结果）。`code == OK && authMethod == 0` 时 `action` 必为 2，视为"已注册未认证"（§7.5）。
- `action` 在 `ERR_RATE_LIMITED`/`ERR_REQUEST_IN_FLIGHT` 时为 0（服务端在解密前拒绝）；`ERR_DECRYPT_FAILED`/`ERR_BAD_REQUEST`/`ERR_NONCE_*` 等无可靠明文时亦为 0；其余为解密所得 action 回显。

### 3.5 `S2C_KICK`（0x05）— 断开前通知

`appFrameLen = 17`，`wireLen = 18`。

| appFrame 偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0..6 | 7 | 公共头 | — | type `0x05` |
| 7 | 2 | `reason` | u16 | `ResultCode`，仅允许 Kick 子集：`23,24,25,26,27,28,29,31,32,33,36,37` |
| 9 | 8 | `banRemainingMs` | u64 | `reason ∈ {23,24}` 时必须 > 0；其他 reason 必须为 0 |

- 语义：服务端即将（同 tick/紧随其后）以 vanilla disconnect 断开该连接；`S2C_KICK` 是给兼容客户端的提前通知，使其关闭 GUI、清空密码/待提交请求、禁止继续提交。**实际断开与可见踢出文本由 vanilla disconnect 包承载**（服务端按接收方语言渲染本地化消息）；`S2C_KICK` 只是辅助，不能替代 vanilla disconnect，也不保证必达。客户端收到后立即在主线程关闭认证 GUI、清空输入与 pending、置本地状态为 `KICK_PENDING`，忽略之后所有 S2C 帧直到断线；不得再发送任何 C2S 帧。
- **禁止**用 `S2C_KICK(21)` 表示注册关闭：`ERR_REGISTER_DISABLED(21)` 不是 Kick 子集；注册关闭的未注册玩家（以及 `allowRegistration=false` 下需首次设密的 `PREMIUM_VERIFIED`+NULL hash 账号，见 §6.2）在进入阶段由服务端 vanilla disconnect（本地化 `unilogin.kick.registerDisabled`，按 RUNTIME/i18n），在 Play 阶段提交时回 `S2C_AUTH_RESULT(21)` 并保持锁定/由超时兜底。防顶号（已在线同名）与登录阶段封禁/注册关闭等 **Pre-Play** 拒绝一律使用 vanilla disconnect + 对应本地化文本，不发送 `S2C_KICK`（Pre-Play 无可靠协议通道）；Play 阶段才使用 `S2C_KICK`。`ERR_ALREADY_ONLINE` 类防顶号不是 ResultCode，不在协议中另设码。

### 3.6 `S2C_ERROR`（0x06）— 协议/无请求上下文错误

`appFrameLen = 15`，`wireLen = 16`。

| appFrame 偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0..6 | 7 | 公共头 | — | type `0x06` |
| 7 | 2 | `code` | u16 | `ResultCode`，仅允许 Error 子集：`13,18,20,28,29,30,33,34,35` |
| 9 | 2 | `serverProtocolVersion` | u16 | 服务端支持的协议版本，v1 恒为 `1` |
| 11 | 4 | `retryAfterMs` | u32 | 0..5000；信息性建议等待；0 默认（`ERR_SERVER_BUSY` 可给 250..5000） |

- 使用场景：`ERR_PROTOCOL_VERSION(30)`（版本不兼容且可读到公共头；随后降级聊天）、`ERR_BAD_REQUEST(18)`（畸形/截断帧但无可靠 requestId）、`ERR_UNSUPPORTED_MESSAGE(34)`（仅 Fabric/legacy 适配层对未注册 discriminator 的可选响应）、`ERR_INVALID_STATE(35)`（如未完成 ClientHello 就发 AuthSubmit/ModeSwitch，或在已认证后发送 ModeSwitch；不消耗 nonce，不改状态）、`ERR_ALREADY_AUTHENTICATED(20)`（已认证后收到非 AuthSubmit 的消息；AuthSubmit 则回 AuthResult(20)）、`ERR_SERVER_BUSY(13)`（非 AuthSubmit 的过载通知）、`ERR_STORAGE_UNAVAILABLE(28)` / `ERR_SHUTTING_DOWN(29)` / `ERR_INTERNAL(33)`（无请求上下文时）。
- 客户端对 `S2C_ERROR`：不得崩溃、不得仅因 Error 关闭 GUI 或清空密码（除 `ERR_ALREADY_AUTHENTICATED(20)` → 视为已登录，关闭 GUI、清空密码、标记已认证；`ERR_PROTOCOL_VERSION(30)` → 标记协议不兼容并进入聊天降级；`ERR_BAD_REQUEST(18)` 若存在 pending → 清除 pending，等待 1000ms 后可重新提交（当前 Challenge 未被消费仍有效；恢复按钮）；其他仅本地提示/记录并保持状态）。
- **Forge/NeoForge 无法对未注册 discriminator 回 `ERR_UNSUPPORTED_MESSAGE(34)`**（§2.6）；Fabric/legacy 适配层 MAY 回复一次，不是强制。

### 3.7 `C2S_CLIENT_HELLO`（0x11）— 客户端能力声明

`appFrameLen = 10 + L_locale + L_ver`（13..74）；`wireLen = appFrameLen + 1`（14..75）。

| appFrame 偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0..6 | 7 | 公共头 | — | type `0x11`；`protocolVersion` 即客户端所实现的协议版本 |
| 7 | 1 | `localeLen` | u8 | 2..32 |
| 8 | `L_locale` | `locale` | ascii | 客户端游戏语言（建议已归一化为小写下划线，如 `zh_cn`）；服务端会再做 `toLowerCase(Locale.ROOT)` 与 `-`→`_` 归一化 |
| 8+`L_locale` | 1 | `preferredUiMode` | u8 | `0` AUTO（无本地偏好，跟随 Challenge.defaultUiMode）、`1` GUI、`2` CHAT |
| 9+`L_locale` | 1 | `clientModVersionLen` | u8 | 1..32 |
| 10+`L_locale` | `L_ver` | `clientModVersion` | ascii | 客户端 Mod 版本（如 `1.0.0`）；仅用于显示/日志/审计，不用于兼容判定 |

- 客户端在收到**兼容的** Challenge 后发送一次 ClientHello（重发策略：若服务端未响应，客户端不自动重发；新的 Challenge 不要求重复 Hello；重连后重新发送）。`preferredUiMode` 来自客户端本地 `config/unilogin/client.json` 的 `lastUiMode`：缺省/未设置 → `0` AUTO；`"GUI"` → `1`；`"CHAT"` → `2`。
- 服务端校验：长度范围、UTF-8/ASCII 合法、`protocolVersion == 1`、`preferredUiMode ∈ {0,1,2}`、末尾无多余字节。`protocolVersion != 1` → `S2C_ERROR(30)` 并立即降级（§6.12）。其余畸形 → 丢弃该帧、计违规、不视为有效 Hello（宽限继续，最终聊天降级）。
- 有效 Hello 只接受一次：同一连接收到重复 ClientHello 时忽略（可幂等重发当前 `MODE_STATE`，不重复打开 GUI）；已认证后收到 Hello 忽略。

### 3.8 `C2S_MODE_SWITCH`（0x12）— 客户端请求切换 UI 模式

`appFrameLen = 8`，`wireLen = 9`。

| appFrame 偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0..6 | 7 | 公共头 | — | type `0x12` |
| 7 | 1 | `requestedMode` | u8 | `1` = GUI，`2` = CHAT；其他非法 |

- 仅在已接受兼容 ClientHello 且连接 `UNAUTHENTICATED` 时有效；否则服务端回 `S2C_ERROR(35 ERR_INVALID_STATE)`（已认证则回 `S2C_ERROR(20)`），忽略该帧。
- `requestedMode == 2 (CHAT)`：服务端立即置 `mode = CHAT`、`guiOpen = 0`，发送 `S2C_MODE_STATE(mode=2, guiOpen=0, reason=2, remainingAuthTimeoutSeconds)`，并立即下发聊天指引（§6.7）；当前 Challenge/nonce 保持有效、不轮换、在途校验不受影响。GUIs 存在期间玩家点击"切换为聊天框命令登录"即触发此消息（客户端同时立即本地关闭 GUI；以服务端 `MODE_STATE` 为最终权威）。
- `requestedMode == 1 (GUI)`：服务端置 `mode = GUI`，发送 `S2C_MODE_STATE(mode=1, guiOpen=1, reason=2, …)`；若 `guiReopenCooldownMs` 冷却已过且存在有效 Challenge，再发送 `S2C_OPEN_GUI(form, remaining, reason=2)`；若仍在冷却期则只发 `MODE_STATE`（`guiOpen=0` 可由服务端选择，见 §6.7）。客户端可把该动作视为"用户切回 GUI"并持久化 `lastUiMode="GUI"`（建议）。

### 3.9 `C2S_AUTH_SUBMIT`（0x13）— 加密凭据提交

`appFrameLen = 287 + L_ct`（`332..507`）；`wireLen = appFrameLen + 1`（`333..508`）。

| appFrame 偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0..6 | 7 | 公共头 | — | type `0x13`，protocolVersion=1 |
| 7 | 8 | `requestId` | u64 | 客户端随机非零、每请求唯一（推荐 CSPRNG）；同时被绑定进 AAD 与密文内明文（两处必须相等） |
| 15 | 2 | `rsaCiphertextLen` | u16 | **必须等于 `256`**（RSA-2048） |
| 17 | 256 | `rsaCiphertext` | bytes[256] | RSA-OAEP-SHA-256(MGF1-SHA-256) 加密的 16 B AES 会话密钥（§5.2） |
| 273 | 12 | `iv` | bytes[12] | AES-GCM nonce/IV（§5.3） |
| 285 | 2 | `ciphertextLen` | u16 | `45..220`；必须等于 `L_plain + 16`（tag 16 B） |
| 287 | `L_ct` | `ciphertext` | bytes | AES-128-GCM 输出 = 密文（`L_plain` 字节）‖ 16 B tag（§5.3） |

- 末尾不得有多余字节。整帧 wire 长度 `333..508`，入站还须 ≤ `min(4096, protocol.maxInboundMessageBytes)`；超长/截断/长度不自洽 → 应用层违规（能读到 clear requestId 且其它字段合法时回 `S2C_AUTH_RESULT(18)`；否则 `S2C_ERROR(18)`）。
- 明文（加密前，`L_plain` = 29..204 字节）：

| 明文偏移 | 大小 | 字段 | 类型 | 校验/说明 |
| --- | --- | --- | --- | --- |
| 0 | 16 | `nonce` | bytes[16] | 必须等于本连接 Challenge 下发且仍有效的 nonce |
| 16 | 8 | `requestId` | u64 | 必须等于外层 clear `requestId`，且 AAD 中请求 ID 相同 |
| 24 | 1 | `action` | u8 | `1` = LOGIN，`2` = REGISTER；其他值回 `ERR_UNSUPPORTED_ACTION(19)`（v1 不支持其他动作） |
| 25 | 1 | `usernameLen` | u8 | 1..48 |
| 26 | `L_user` | `username` | utf8 | 必须与连接玩家名（`GameProfile.name`）**仅 ASCII 字母**大小写不敏感相等（`A-Z` 对 `a-z` 视为相等；非 ASCII 按字节精确比较；不要用会做 Unicode 折叠的 `equalsIgnoreCase`/`regionMatches(true)`）；用于防 envelope 身份替换/错配；服务端始终以连接身份（UUID/规范化用户名）选账号，不以该字段选账号 |
| 26+`L_user` | 2 | `passwordLen` | u16 | 0..128 |
| 28+`L_user` | `L_pw` | `password` | utf8 bytes | 原始字节；不 trim、不归一化、不截断；服务端按 §8.1 处理（结构上限/UTF-8；仅 REGISTER/首次设密等新密码套策略，LOGIN 仅哈希比对） |

- **AAD 精确字节**（24 B）：`AAD = AAD_LABEL(16B ASCII "unilogin:auth:v1") || requestId(u64be)`。示例（`requestId=0x1122334455667788`）：`75 6E 69 6C 6F 67 69 6E 3A 61 75 74 68 3A 76 31 11 22 33 44 55 66 77 88`。
- 客户端发送前必须：本地做 UX 预校验（REGISTER：按 §8.1 策略 + 两次确认；LOGIN：仅非空且 ≤128 字节，**不套当前策略**，见 §7.4）；构造明文；每次提交**新生成** AES-128 密钥（`SecureRandom` 16 B）、IV（`SecureRandom` 12 B）、非零 requestId（`SecureRandom` 8 B）；加密并发送。发送后立即清零本地明文字节/密码字符数组；同一 `(AES key, IV)` 严禁复用；上一次提交未完成（pending）时不得生成/发送第二次提交（在 UI 层禁用提交按钮；即使并发发出，服务端也会以 `ERR_REQUEST_IN_FLIGHT` 拒绝）。
- 服务端完整处理顺序见 §6.5。

---

## 4. ResultCode 枚举（u16，单一枚举，0–37）

`S2C_AUTH_RESULT.code`、`S2C_KICK.reason`、`S2C_ERROR.code` 共用下表数值与符号。未列出的数值为保留（v1 不发送；接收方忽略该帧，不做状态变更）。`ERR_CONFIRM_MISMATCH(9)` 仅客户端本地使用，**服务端禁止发送**。

"出现消息"列：`AR` = `S2C_AUTH_RESULT`；`KICK` = `S2C_KICK.reason`；`ERR` = `S2C_ERROR`。
"失败计数"列：`是` = 密码校验失败计数 +1（连接/账号/IP 维度累计与封禁阈值实现见 RUNTIME.md）；`否` = 不计入密码失败计数；`IP*` = 不增加账号失败计数，但按 RUNTIME 在启用 IP 维度时对不存在账号的 `ERR_NOT_REGISTERED` 计一次 IP 侧计数。
"后续"列缩写：`DONE` = 认证完成/已被认证，不再下发 Challenge 或 OpenGui；`ROT` = 服务端随后使当前 nonce 失效并下发带新 nonce 的 `S2C_AUTH_CHALLENGE`（同一 RSA 密钥对）；`KEEP` = 不轮换、不消费当前 nonce；`KICK` = 随后发 `S2C_KICK`（兼容客户端）+ vanilla disconnect，不再发新 Challenge；`—` = 不适用。

| 码 | 符号 | 含义 | 出现 | 失败计数 | 服务端后续 / 说明 |
| --- | --- | --- | --- | --- | --- |
| 0 | `OK` | 成功 | AR | 否 | `authMethod 1..4` → DONE（已认证；GUI 关闭）；`action=2, authMethod=0` → 仅注册未认证 → ROT + 发新 Challenge；GUI 模式随后 `OPEN_GUI(LOGIN)`（见 §6.8） |
| 1 | `ERR_INVALID_PASSWORD` | 密码错误（LOGIN 校验失败） | AR | **是** | `remainingAttempts>0` 且未触发封禁 → ROT；`remainingAttempts==0` 且未触发封禁 → 随后 KICK(`25 ERR_TOO_MANY_ATTEMPTS`)；若本次失败触发账号/IP 临时封禁 → 改用 `23/24` 并 KICK 同码（不发送 1） |
| 2 | `ERR_NOT_REGISTERED` | 对未注册账号执行 LOGIN | AR | IP* | ROT；GUI 模式表单切为 `REGISTER`（随后 `OPEN_GUI(2)`）；客户端切换注册表单 |
| 3 | `ERR_ALREADY_REGISTERED` | 对已注册账号执行 REGISTER | AR | 否 | ROT；GUI 模式表单切为 `LOGIN`（随后 `OPEN_GUI(1)`）；客户端切换登录表单 |
| 4 | `ERR_PASSWORD_TOO_SHORT` | **仅新密码**（REGISTER/首次设密/改密/管理员设密）：密码字节长度 < `minPasswordLength`；LOGIN 不返回此码（空密码→1） | AR | 否 | ROT；表单不变；客户端内联提示并清空密码 |
| 5 | `ERR_PASSWORD_TOO_LONG` | **仅新密码**：密码字节长度 > `maxPasswordLength` | AR | 否 | ROT；同上 |
| 6 | `ERR_PASSWORD_CHARSET` | **仅新密码**：含白名单外字符（含非 ASCII、控制符、`§`、空白、引号、斜杠等） | AR | 否 | ROT；同上 |
| 7 | `ERR_PASSWORD_EQUALS_USERNAME` | **仅新密码**：密码与用户名大小写不敏感相等（`security.password.forbidUsername=true`） | AR | 否 | ROT；同上 |
| 8 | `ERR_PASSWORD_WEAK` | **仅新密码**：命中弱密码黑名单（`security.password.weakPasswordBlacklist`） | AR | 否 | ROT；同上 |
| 9 | `ERR_CONFIRM_MISMATCH` | 注册两次密码不一致 | **禁止上线**（仅客户端本地） | — | 客户端本地内联提示，不发送 AuthSubmit；服务端 MUST NOT 发送该码 |
| 10 | `ERR_USERNAME_MISMATCH` | 明文中 `username` 与连接玩家名不一致 | AR | 否 | ROT；可计入审计/安全事件；客户端应显示通用错误并清空 |
| 11 | `ERR_RATE_LIMITED` | 未到最小提交间隔（冷却中）；服务端**未消费** nonce、未开始校验 | AR | 否 | KEEP；`retryAfterMs` = 剩余冷却毫秒（1..5000，取实际剩余，若配置间隔 >5000 则截到 5000 且客户端至少等待该值；RUNTIME 范围 0..10000）；`action=0`；客户端等待 `retryAfterMs` 后用同一 Challenge 重试 |
| 12 | `ERR_REQUEST_IN_FLIGHT` | 同一玩家/连接已有 1 个在途异步校验（单槽锁占满）；**未消费**当前 nonce | AR | 否 | KEEP；`retryAfterMs=250`；`action=0`；客户端应等待在途请求的结果/新的 Challenge，勿立即重发 |
| 13 | `ERR_SERVER_BUSY` | 异步校验/哈希线程池有界队列饱和，任务被拒绝；已释放在途锁（若已消费 nonce 则轮换） | AR / ERR | 否 | AR：若尚未消费 nonce → KEEP（不轮换，当前 Challenge 保持有效）；若已消费 → ROT；`retryAfterMs=1000`（可 250..5000）；ERR：无上下文过载提示，不改变状态；客户端等待 `retryAfterMs` 后使用**最新有效 Challenge** 重试（期间若收到轮换的新 Challenge 则用新值） |
| 14 | `ERR_NONCE_INVALID` | nonce 未在本连接签发（未知/来自其他连接/格式误用）；当前 active nonce 亦被作废并轮换 | AR | 否 | ROT；`action=0`；`retryAfterMs=0` |
| 15 | `ERR_NONCE_EXPIRED` | 已知 nonce 已过期（`now ≥ expiresAt`：Challenge TTL 到期或认证截止） | AR | 否 | 若认证截止未到 → ROT；若认证截止已到 → 随后 KICK(`26 ERR_IDLE_TIMEOUT`)；`action=0`；`retryAfterMs=0` |
| 16 | `ERR_NONCE_REPLAYED` | 已知 nonce 已被成功消费（同一密文/同 nonce 重放） | AR | 否 | KEEP（**不轮换、不影响当前有效 Challenge**，避免重放造成拒绝服务）；`action=0`；`retryAfterMs=0` |
| 17 | `ERR_DECRYPT_FAILED` | RSA-OAEP 解包失败、解出密钥非 16 B、AES-GCM tag 校验失败（含 AAD/IV/密文篡改）、明文无法解密 | AR | 否 | ROT；`action=0`；不记录任何明文信息；客户端清空密码并等待新 Challenge |
| 18 | `ERR_BAD_REQUEST` | 明文/字段结构非法（requestId 内外不一致、长度越界、尾随字节、非法 UTF-8、非法 action 编码等）；或帧级畸形（ERR 变体） | AR / ERR | 否 | AR：ROT，`action=0`；ERR：计违规，不轮换（帧未进入认证状态机）；客户端清空 pending，等待/使用当前 Challenge 重试（§3.6） |
| 19 | `ERR_UNSUPPORTED_ACTION` | 明文 action 非 `1/2`（v1 仅支持 LOGIN/REGISTER） | AR | 否 | ROT；回显 action；`retryAfterMs` = 剩余冷却（通常 0） |
| 20 | `ERR_ALREADY_AUTHENTICATED` | 已认证/豁免连接再次提交或请求 | AR / ERR | 否 | AR：DONE 等价的幂等提示（`remainingAttempts=0xFF`, `action=0`, `authMethod=0`），客户端关闭 GUI/清空并标记已认证；ERR：非 AuthSubmit 的越权消息，忽略；均不再下发 Challenge |
| 21 | `ERR_REGISTER_DISABLED` | 注册被禁用（`registration.allowRegistration=false`）或当前身份不允许注册 | AR | 否 | ROT（仅当连接仍锁定）；GUI 显示提示（保留当前表单/清空密码）；**不得**作为 KICK reason；进入阶段可由服务端直接 vanilla disconnect（§3.5） |
| 22 | `ERR_REGISTER_IP_LIMIT` | 达到单 IP 注册上限（`registration.maxAccountsPerIp`，0=不限；白名单/CIDR 见 RUNTIME） | AR | 否 | ROT；GUI 显示提示；可审计 |
| 23 | `ERR_ACCOUNT_TEMP_BANNED` | 账号维度临时封禁生效/由本次失败触发 | AR / KICK | 否（已计入的失败不重复） | AR：`remainingAttempts=0`, `banRemainingMs>0`, `retryAfterMs=0`，随后 KICK(`23`, 同 `banRemainingMs`) + disconnect；KICK 单独出现（进入 Play 后检测到封禁时）同理；`banRemainingMs` 必须 >0 |
| 24 | `ERR_IP_TEMP_BANNED` | IP 维度临时封禁生效/由本次失败触发 | AR / KICK | 否 | 同 23，reason=24 |
| 25 | `ERR_TOO_MANY_ATTEMPTS` | 本连接密码失败达到 `auth.maxFailuresPerConnection`（默认 3） | KICK（AR 不使用） | 否 | 在最后一次 `ERR_INVALID_PASSWORD`（`remainingAttempts=0`）之后发送 KICK(`25`, `banRemainingMs=0`) + disconnect；若同时触发封禁则用 23/24 替代 |
| 26 | `ERR_IDLE_TIMEOUT` | 认证超时（`authTimeoutSeconds` 到） | KICK（AR 不使用） | 否 | 取消认证、销毁临时私钥与未用 nonce；KICK(`26`, 0) + vanilla disconnect（本地化超时文本）；解出但未回写主线程的迟到异步结果必须丢弃 |
| 27 | `ERR_IDENTITY_CONFLICT` | 正版/离线同名身份冲突（`premium.conflictPolicy` 场景：已绑定正版被离线连接撞车等） | AR / KICK | 否 | 终止性：AR(`27`) 后 KICK(`27`, 0) + disconnect；进入阶段可由 vanilla disconnect（本地化冲突/联系 OP 文本）；不得认证；迁移流程见 RUNTIME |
| 28 | `ERR_STORAGE_UNAVAILABLE` | 存储不可用/查询/写入失败（Fail-Closed） | AR / KICK / ERR | 否 | AR：ROT + 保持锁定（`retryAfterMs=1000`），不得放行；不可恢复/停机时 KICK(`28`) 或直接 disconnect；ERR：无上下文失败提示；Fail-Closed 语义见 RUNTIME/SCHEMA |
| 29 | `ERR_SHUTTING_DOWN` | 服务端正在停止/排空 | AR / KICK / ERR | 否 | KICK(`29`, 0) 或直接 vanilla disconnect；停止接收新认证；存储排空按 SCHEMA/RUNTIME |
| 30 | `ERR_PROTOCOL_VERSION` | 协议版本不兼容 | ERR | 否 | 仅发 `S2C_ERROR(code=30, serverProtocolVersion=1)` 一次；标记对端不兼容并立即进入聊天降级/指引；不 Kick（普通玩家不应因版本差被踢）；不轮换 Challenge |
| 31 | `ERR_PROTOCOL_VIOLATION` | 应用层协议违规累计达 8 次 | KICK | 否 | KICK(`31`, 0) + vanilla disconnect（本地化协议错误） |
| 32 | `ERR_ADMIN_DISCONNECT` | 管理员强制断开/会话吊销（如强制改密踢出或重锁按 RUNTIME） | KICK | 否 | KICK(`32`, 0) + disconnect；若 RUNTIME 选择"重锁不踢出"，则不发 32，改为新 episode + Challenge（§6.8） |
| 33 | `ERR_INTERNAL` | 未预期内部错误（Fail-Closed） | AR / KICK / ERR | 否 | AR：ROT 并保持锁定（不得放行）；不可恢复 → KICK(`33`, 0)；ERR：记录 ERROR 日志；客户端按通用错误处理 |
| 34 | `ERR_UNSUPPORTED_MESSAGE` | 未注册/不支持的消息类型（仅 Fabric/legacy 适配层可选；Forge/NeoForge 传输层不产生） | ERR | 否 | 仅提示一次，忽略该帧，不改变状态；不计应用层违规（或可选仅计提示） |
| 35 | `ERR_INVALID_STATE` | 当前连接状态不接受该消息（如未完成兼容 ClientHello 即发 AuthSubmit/ModeSwitch；已认证后发 ModeSwitch） | ERR | 否 | 忽略该消息，不消耗 nonce、不改变认证/模式状态（已认证后 ModeSwitch 可用 20） |
| 36 | `ERR_PREAUTH_DENIED` | `UniLoginPreAuthEvent` 被第三方扩展取消 | AR / KICK | 否 | 拒绝/踢出且不放行；Play 阶段：AR(`36`) 可选后 KICK(`36`, 0) + disconnect；进入阶段：vanilla disconnect（本地化拒绝文本）；不轮换用于认证的 Challenge |
| 37 | `ERR_RESTORE_FAILED` | `pending_restore` 恢复/强存玩家状态失败（Fail-Closed） | AR / KICK | 否 | 拒绝完成认证/踢出，不放行；AR(`37`) 后 KICK(`37`, 0) + disconnect（或直接 KICK）；详见 RUNTIME/SCHEMA |

说明：

- **KICK 子集** = `{23,24,25,26,27,28,29,31,32,33,36,37}`；**ERR 子集** = `{13,18,20,28,29,30,33,34,35}`；`AR` 允许 = `{0..8, 10..24, 27..29, 33, 36, 37}`（9 禁止上线；25/26 仅 KICK，30/31/32/34/35 不出现在 AR；与 §4 表逐行一致：25/26 为 KICK-only）。接收方遇到子集之外的码按未知帧处理（不改变状态）。
- 连接可能因非 ResultCode 原因断开（防顶号、登录阶段封禁、注册关闭、管理员踢出、服务端关闭、原版原因）：这些走 vanilla disconnect + RUNTIME/i18n 本地化文本，不使用 `S2C_KICK`。`S2C_KICK` 仅用于 Play 阶段、认证状态机产生的踢出。
- 验证码、封禁剩余秒数、重试秒数等展示文案由 RUNTIME/i18n 以接收方语言渲染（服务端在 vanilla disconnect 文本中渲染；客户端 GUI 内联按 `ResultCode` 映射到本地 i18n 键）；协议不额外携带验证码/文本字段。

---

## 5. 密码学规范

> 安全性边界：本协议防御**被动抓包窃听**与**重放/篡改/离线爆破**；不认证服务端身份，因此不防御主动 MITM（中间人可替换 Challenge 公钥）。需要防 MITM 时由服主部署外层 TLS/可信代理隧道或另行验证服务端公钥指纹（v1 不在线缆中提供指纹/证书）。详见 §5.8。

### 5.1 临时 RSA 密钥对与 SPKI DER

- 算法：RSA，模数 **2048 bit**，公钥指数 `65537`（`0x10001`）；服务端生成密钥对使用 `KeyPairGenerator.getInstance("RSA")` + `initialize(2048)`（或等价 JCA 安全实现）；测试向量为固定 2048-bit 测试密钥。
- 生命周期：**每个认证 episode**（进入 `UNAUTHENTICATED` 起，到 `AUTHENTICATED/EXEMPT/CLOSED` 或重新锁定产生新 episode）使用一对**新生成**的临时 RSA 密钥对。同一 episode 内跨多次 Challenge 轮换复用该密钥对（保证重放可被解密后按 nonce ledger 精确分类为 `ERR_NONCE_REPLAYED`/`ERR_NONCE_EXPIRED`，而不是随机表现为 OAEP 失败）。密钥对**严禁**跨连接或跨 episode 复用；成功认证、超时踢出、断开、重锁时立即释放私钥引用并清零其编码字节。RSA 密钥生成须在异步有界线程池执行（或预生成池），不得阻塞服务端主 tick。
- 公钥编码：X.509 `SubjectPublicKeyInfo` DER（JCA `PublicKey.getEncoded()` / `RSAPublicKey.getEncoded()` 的标准编码）。2048-bit、e=65537 的 SPKI DER 长度为 **294 字节**（测试密钥即 294 B）。`S2C_AUTH_CHALLENGE` 用 `u16 rsaPublicKeyLen` 前缀发送，允许 256..512 字节以兼容不同的合法编码长度。
- 客户端解析：`KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der))`；必须验证 `key instanceof RSAPublicKey` 且 `getModulus().bitLength() == 2048`；解析失败/位长不符 → Challenge 非法（§3.1）。客户端**不得**接受非 RSA、非 2048-bit 或指数异常的密钥；不校验证书链（无证书，原始公钥）。

### 5.2 RSA-OAEP-SHA-256（MGF1-SHA-256）封装 AES 密钥

- 被加密内容：**恰好 16 字节**的随机 AES-128 密钥 `K`（客户端每次提交新生成）。
- 算法参数（**必须显式指定**，否则 SunJCE 的 `OAEPWithSHA-256AndMGF1Padding` 默认使用 MGF1-SHA-1，会与其它实现/向量不一致）：

```java
Cipher rsa = Cipher.getInstance("RSA/ECB/OAEPPadding");
OAEPParameterSpec oaep = new OAEPParameterSpec(
    "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);
rsa.init(Cipher.ENCRYPT_MODE, rsaPublicKey, oaep); // 加密（客户端）
byte[] rsaCiphertext = rsa.doFinal(aesKey16);       // 必须恰好 256 字节
// 服务端：
Cipher rsa = Cipher.getInstance("RSA/ECB/OAEPPadding");
rsa.init(Cipher.DECRYPT_MODE, rsaPrivateKey, oaep);
byte[] aesKey = rsa.doFinal(rsaCiphertext);         // 必须恰好 16 字节
```

- 等价写法：`Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")` **并且** `init` 时传入上面的显式 `OAEPParameterSpec`；禁止仅用 transformation 默认参数。OAEP label = 空（`PSource.PSpecified.DEFAULT`）。`MGF1ParameterSpec.SHA256` 自 Java 8 起可用。
- 密文长度恒为 `256` 字节；`rsaCiphertextLen != 256` → `ERR_BAD_REQUEST(18)`；解密/解码后明文长度 ≠ 16 → `ERR_DECRYPT_FAILED(17)`（不泄露具体原因）。任何 padding 异常（`BadPaddingException` 等）→ `ERR_DECRYPT_FAILED(17)`，不得记录密钥/明文；实现应对异常做等价处理以防 oracle（统一错误码、统一耗时尽量接近）。
- KAT 证明：默认 `OAEPWithSHA-256AndMGF1Padding`（MGF1-SHA1）解测试密文抛 `BadPaddingException`，必须显式 MGF1-SHA256。

### 5.3 AES-128-GCM 与 IV / tag

- 算法：`AES/GCM/NoPadding`；密钥 16 字节（128 bit）；IV **12 字节**（96 bit，`GCMParameterSpec(128, iv)`，tag 128 bit = 16 字节，附加在密文末尾）。
- 客户端每次提交**新生成**随机 AES-128 密钥 `K`（`SecureRandom`，16 B）与随机 IV（`SecureRandom`，12 B）；同一密钥/IV 组合绝不重用（由于 `K` 每次新生成，天然满足）；`requestId` 亦每次新生成非零随机 u64。禁止使用可预测/固定/递增 IV 与固定密钥。
- 加密：`cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(K,"AES"), new GCMParameterSpec(128, iv)); cipher.updateAAD(aad24); byte[] out = cipher.doFinal(plaintext);` → `out` 长度 = `L_plain + 16`（密文 + tag）。**注意 `out` 包含 tag，`ciphertextLen` 填的是含 tag 的总长度**。
- 解密：`cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv)); cipher.updateAAD(aad24); byte[] pt = cipher.doFinal(ciphertextWithTag);` → 返回纯明文；`AEADBadTagException`（或其包装）→ `ERR_DECRYPT_FAILED(17)`。解密失败时不得使用任何部分解密输出。
- 不得使用 ECB/CBC/无认证模式、不得复用 nonce；不得用 AES-256（规避旧 Java 8 无 unlimited JCE policy 的 `InvalidKeyException`）；不得依赖 `X25519`/`ChaCha20` 等 Java 11+ 才有的算法。
- 长度：`ciphertextLen` 必须满足 `45 ≤ ciphertextLen ≤ 220` 且 `ciphertextLen == L_plain + 16`；`L_plain = 28 + usernameLen + passwordLen`（由明文布局决定：16+8+1+1+2 = 28；min 28+1+0=29，max 28+48+128=204）。不满足 → 按 §6.5 归为 `ERR_BAD_REQUEST(18)`（或解密前即可判定的帧级畸形走 `ERR_BAD_REQUEST`）。

### 5.4 AAD 精确字节

```text
AAD = AAD_LABEL || requestId_u64be
    = ASCII("unilogin:auth:v1")   // 16 字节：75 6E 69 6C 6F 67 69 6E 3A 61 75 74 68 3A 76 31
      || requestId (8 字节大端)   // 外层 clear requestId，同时必须等于明文内 requestId
```

- 长度恒为 **24 字节**；`AAD` 不含 IV、不含 nonce、不含通道名（标签已绑定通道与协议版本；1.6.4 的通道 `unilogin` 仍使用同一 AAD 标签 `unilogin:auth:v1`，因为它是协议域分隔符而非通道名）。
- 服务端在解密前不得信任外层 `requestId`；AAD 使用外层 `requestId`；解密成功后校验明文 `requestId == 外层 requestId`，不一致 → `ERR_BAD_REQUEST(18)`（注意：此时 GCM 已通过，因为 AAD 只绑定了外层值；明文内不一致说明客户端构造错误/恶意，按明文结构非法处理并作废 Challenge，不计失败次数）。若篡改外层 `requestId` → AAD 不匹配 → GCM tag 失败 → `ERR_DECRYPT_FAILED(17)`。
- 不得在 AAD 中加入额外字段（如 nonce、用户名、时间戳）或省略 `requestId`；任何改变 AAD 的实现与向量不兼容。

### 5.5 明文布局与字段语义

见 §3.9 明文表。要点：

- `nonce`：16 B，取自当前 Challenge；服务端在成功解密后按 §5.7 校验/消费。
- `requestId`：8 B 大端，必须等于外层 clear 字段与 AAD 中的值；建议非零随机。服务端只用于回显与关联；不要求全局唯一（同一连接每次提交应不同）。
- `action`：`1` = LOGIN（验证现有密码，成功后认证）；`2` = REGISTER（创建账号，按 `registration.autoLoginOnRegister` 决定是否同时认证，见 §6.8）。v1 不支持通过 AuthSubmit 改密/注销/管理员操作（这些走命令与 API，见 RUNTIME/API）；其他 action → `ERR_UNSUPPORTED_ACTION(19)`（在 nonce 校验通过并消费后判定，见 §6.5 顺序）。
- `username`：必须与连接玩家名一致（ASCII 大小写不敏感）；不允许用 envelope 选择另一账号；实际选号始终用连接身份（`1.7.10+`：最终 `GameProfile` 的 UUID 与用户名；`1.6.4`：规范化小写用户名）。大小写不一致但忽略大小写相等时接受（用于兼容客户端大小写展示差异）；字节级不同不算 `ERR_USERNAME_MISMATCH`。
- `password`：**原始字节**；客户端与服务端均不得 `trim()`、不得 Unicode 归一化、不得转小写、不得截断；按严格 UTF-8 解码后按 §8.1 处理；密码字符须全为 ASCII 白名单字符，因此有效密码的字节数 = 字符数。`passwordLen` 以**字节**计，允许 0..128（不允许字节长度 >128 或 UTF-8 非法，此时 `ERR_BAD_REQUEST(18)` 或解密前长度不自洽）。**仅新密码（REGISTER/首次设密/改密/管理员设密）**套用长度/白名单/等用户名/弱密码策略：长度策略错误（<min 或 >max）回 `ERR_PASSWORD_TOO_SHORT(4)`/`ERR_PASSWORD_TOO_LONG(5)`，非法字符回 `ERR_PASSWORD_CHARSET(6)`，等用户名/弱密码回 7/8；不静默修改。**LOGIN 不套用当前密码策略**：只按存储哈希验证（空密码→`ERR_INVALID_PASSWORD(1)` 并计失败；非 ASCII 合法 UTF-8 正常哈希比对，通常即 1）；见 §8.1。

### 5.6 AuthSubmit 封装（回顾）

```text
wire = [0x13] || appFrame
appFrame = MAGIC(4) || 0x0001(u16) || 0x13(u8) || requestId(u64)
           || 0x0100(u16 rsaCiphertextLen=256) || rsaCiphertext[256]
           || iv[12] || ciphertextLen(u16) || ciphertext[ciphertextLen]
```

`appFrameLen = 287 + ciphertextLen`；`wireLen = 288 + ciphertextLen`。默认/测试向量 `ciphertextLen=0x0043=67` → `appFrameLen=354`、`wireLen=355`。完整向量见 §12 与 `protocol-vectors.json`。

### 5.7 nonce 生命周期、一次性原子消费与重放

服务端为每个认证 episode 维护：

- `nonceLedger`：`nonce(16B) → {issuedAt, expiresAt, consumed: bool}`；仅保存本连接本 episode 签发过的 nonce（数量 ≤ 轮换次数 + 尝试次数，通常 < 20；连接关闭/重新进入新 episode 时清空）。
- `currentNonce`：当前 active Challenge 的 nonce（或空）。
- `inFlight`：单槽锁（最多 1 个异步校验任务）+ `attemptToken`（单调递增，异步结果回写时校验）；`state ∈ {UNAUTHENTICATED, VERIFYING, AUTHENTICATED, EXEMPT, CLOSED}`。
- `authDeadline`（episode 开始 + `authTimeoutSeconds`）；`challengeExpiresAt = min(issueAt + challengeTtlMs, authDeadline)`。
- `lastAcceptedAt`（最近一次通过前置检查并进入解密的时间，用于最小提交间隔）；`remainingAttempts`（初值 `auth.maxFailuresPerConnection`）。

规则：

1. **签发**：每个 Challenge 生成新随机 nonce（CSPRNG，16 B；同一连接/episode 不得重复；全服范围亦应不可预测），登记 `nonceLedger[nonce] = {now, expiresAt, consumed=false}`，`currentNonce = nonce`。旧 `currentNonce`（若有）被取代：它不是被消费，而是过期（此后对旧 nonce 的有效密文校验按 `now >= expiresAt` → `ERR_NONCE_EXPIRED`；签发时可将旧项 `expiresAt` 设为 `now` 以确保即时过期）。
2. **校验顺序**（在通过 RSA/AES 解密并完成明文结构校验后，见 §6.5）：查 `nonceLedger`：
   - 不存在 → `ERR_NONCE_INVALID(14)`；不消费任何现有 nonce；服务端轮换 Challenge（旧 active 作废，签发新 nonce）。
   - `consumed == true` → `ERR_NONCE_REPLAYED(16)`；**不轮换**当前 active Challenge、不消费；直接返回。
   - `now >= expiresAt`（或 `now >= authDeadline`）→ `ERR_NONCE_EXPIRED(15)`；若认证截止未到，轮换 Challenge；若已到，按超时踢出（`ERR_IDLE_TIMEOUT(26)`）。
   - 否则该 nonce 有效（且必须是 `currentNonce`；已签发但被取代的 nonce 已被置过期，故不会通过）：**在服务端连接锁内原子地** `consumed = true`（与 in-flight 槽位状态同一临界区；由于同一时刻最多 1 个在途提交，不存在两个提交同时通过同一 nonce 的竞态；若实现允许并发解密，也必须在消费点用 CAS/锁保证恰好一个成功，其他一律 `ERR_NONCE_REPLAYED`）。消费发生在任何慢哈希/数据库写之前。
3. **失败后的 nonce**：认证校验失败（`ERR_INVALID_PASSWORD` 等）时该 nonce 已被消费（`consumed=true`）；服务端轮换 Challenge（新 nonce）供重试；旧密文再次提交 → 解密（同一 episode 密钥对）→ nonce 已消费 → `ERR_NONCE_REPLAYED(16)`，且不轮换当前新 Challenge、不计失败次数。若解密失败/明文结构非法而未消费当前 nonce：轮换时旧 active 置过期（新 Challenge 签发）；之后重放旧密文 → 旧 nonce `expiresAt ≤ now` → `ERR_NONCE_EXPIRED(15)`（若 ledger 保留）或按规则 1 被置过期。无论哪种情况，**任何已消费/已过期的 nonce 都不能再次用于认证提交**。
4. **前置拒绝不消费**：`ERR_RATE_LIMITED`、`ERR_REQUEST_IN_FLIGHT`、未通过 ClientHello 的 `ERR_INVALID_STATE`、帧级畸形（`S2C_ERROR(18)`）、版本不兼容等均在 nonce 消费前拒绝；当前 Challenge 保持有效（除非进入轮换/降级）。其中 `ERR_SERVER_BUSY`：若在消费前检测到队列饱和，保持 KEEP（不轮换、不消费）并回 `retryAfterMs`；若在消费后（含解密后）才因执行器拒绝而失败，则按已消费处理并 ROT；两种实现均允许，但同一实现失败后必须返回新的可重试状态，不得让客户端无 Challenge 可用。推荐在进入解密前检查有界队列容量（`ThreadPoolExecutor` 有界队列的剩余容量/信号量），尽量在消费前拒绝（`ERR_SERVER_BUSY` 不轮换）。
5. **TTL 轮换**：服务端认证计时器在 `now >= challengeExpiresAt`（且 `state == UNAUTHENTICATED` 且当前 Challenge 未被消费且无在途任务、`now < authDeadline`）时：使旧 nonce 过期（`currentNonce` 置空/过期），生成新 nonce、登记 ledger、发送新 `S2C_AUTH_CHALLENGE`（`challengeTtlSeconds`、`authTimeoutSeconds` 重新计算，`remainingAttempts` 为当前值）。若此时存在在途校验（`VERIFYING`）则不轮换；其结果返回后按该结果流程处理（失败则 ROT；成功则 DONE）。`protocol.challengeTtlMs` 可在运行期热重载，对之后新签发/轮换的 Challenge 生效；已有 Challenge 的 `expiresAt` 不变（或按 RUNTIME 说明；本协议：签发时确定）。
6. **超时**：`now >= authDeadline` 且仍为 `UNAUTHENTICATED/VERIFYING` → 取消认证（`authEpoch/attemptToken` 失效、销毁私钥、清空 ledger/currentNonce/inFlight），尽可能发 `S2C_KICK(26, 0)`，然后 vanilla disconnect（本地化超时文本）；迟到异步结果丢弃。若客户端在截止前已提交并正在校验（`VERIFYING`），截止时刻按超时处理（不可因迟到成功而放行；`authDeadline` 是硬上限）。
7. **清理**：`AUTHENTICATED/EXEMPT`、断开、踢出、重新锁定时销毁密钥对、所有 nonce/密文/明文/密码字节（尽最大努力清零 `byte[]`/`char[]`），终止计时器；`attemptToken` 失效保证旧回调不生效。
8. **禁止**：在日志/审计/聊天/异常消息中记录明文密码、AES 密钥、RSA 私钥、解密后的明文；nonce/requestId 可记录（非秘密，用于排障，建议截断/hex）。

### 5.8 安全边界声明

- 本协议提供：机密性（AES-128-GCM 会话密钥由 RSA-2048-OAEP 封装；密码只出现在加密明文中，不经聊天/命令通道传输——GUI 路径）、完整性/认证（GCM tag + AAD 绑定 requestId）、防重放（一次性 nonce + ledger + 同 episode 密钥对）、抗离线字典（服务端 BCrypt-SHA256 慢哈希，见 RUNTIME）、Fail-Closed、客户端不落盘。
- 本协议**不提供**服务端身份认证：主动 MITM 可替换 Challenge 中公钥并解密/转发凭据（或直接注入）；需要时由服主使用 TLS/可信代理隧道、VPN、或未来协议版本的服务端公钥指纹/证书（v1 不实现）。不得宣称本协议防御主动 MITM。
- 原版聊天命令路径（`/login <密码>` 在聊天框输入）受 Minecraft 原版传输/TLS（若有）保护；服务端必须脱敏控制台/日志中的认证命令参数（RUNTIME），未登录玩家漏打 `/` 的密码不得广播/入聊天日志（RUNTIME/保护模块）。GUI 路径的密码只经本协议加密提交。
- 密码哈希/盐/私钥永不进入线缆；`S2C_AUTH_RESULT`/`KICK`/`ERROR` 不携带任何哈希、盐、密钥、会话令牌。
- 客户端本地校验可被绕过；服务端不得信任客户端的任何校验结果。

---

## 6. 状态机与端到端流程

### 6.1 服务端每连接状态

逻辑状态（单连接；所有状态转换在服务端主线程或受同一连接锁保护）：

```text
JOINING ──(豁免: online-mode 休眠/单人/LAN/API 强制等，按 RUNTIME)──▶ EXEMPT（不锁定，不发 Challenge）
JOINING ──(非豁免且通过前置检查)──▶ UNAUTHENTICATED(episode 开始)
UNAUTHENTICATED ──(AuthSubmit 前置通过并占锁)──▶ VERIFYING
VERIFYING ──(成功)──▶ AUTHENTICATED（解锁、发 OK、清理）
VERIFYING ──(失败/错误，可重试)──▶ UNAUTHENTICATED（轮换 Challenge，remainingAttempts 按结果）
VERIFYING ──(失败终止: 超次/封禁/身份冲突等)──▶ CLOSED（KICK + disconnect）
UNAUTHENTICATED ──(authDeadline)──▶ CLOSED（KICK(26) + disconnect）
AUTHENTICATED ──(/logout、管理员改密/注销/重锁按 RUNTIME)──▶ UNAUTHENTICATED(新 episode) 或 CLOSED
任意状态 ──(断开/踢出)──▶ CLOSED（幂等清理）
```

- `JOINING` 阶段的前置检查（防顶号、登录阶段账号/IP 临时封禁、注册关闭、正版冲突、Fail-Closed 存储检查、API PreAuth 等）由 RUNTIME/API 定义；**Pre-Play 阶段拒绝使用 vanilla disconnect + 本地化文本，不发 `S2C_KICK`**（无可靠协议通道，客户端 Mod 尚未进入 Play）。进入 Play 后发现的拒绝（如认证期间触发封禁、超时、违规）才用 `S2C_KICK`。
- `EXEMPT`：在线模式自动休眠（`auth.enableInOnlineMode=false` 且 `online-mode=true`）、单人世界、LAN（按 RUNTIME 默认关闭认证）等免认证状态；API `AuthState.EXEMPT`。对兼容客户端无需发 Challenge；若客户端意外发来 AuthSubmit/ClientHello，服务端回 `S2C_ERROR(20)`/忽略（不锁定）。
- 每连接（以 `PlayerKey` 为键：1.7.10+ 为最终 `GameProfile` UUID，1.6.4 为规范化小写用户名；**不持有 `EntityPlayer` 强引用跨 tick**，按 RUNTIME 内存管理）保存：auth episode 字段（§5.7）、`remainingAttempts`、`lastAcceptedAt`、`mode ∈ {UNKNOWN, GUI, CHAT}`、`hello`（是否已接受兼容 ClientHello）、`clientCompatible`（用于降级标记）、`graceDeadline`、`reminderNextAt`、`lastGuiOpenAt`/`lastGuiModeAt`、`form`、`violations`、`pendingRequest`（`attemptToken`, `requestId`, `action`）、计时器句柄与 `authEpoch`。所有计时由服务端 tick 调度（例如 `ServerTickEvent`/`ServerTickEvents.END_SERVER_TICK`/`PlayerTickEvent` 驱动的单调时钟任务队列），**严禁 `Thread.sleep`、禁止阻塞主 tick**；超时/宽限/提醒/轮换均按 tick 检查到期的 deadline。

### 6.2 进入 Play（episode 初始化）

1. 以 `PlayerKey` 清理任何残留旧会话状态（同键重连/异常断线后）；建立新连接记录。
2. 依次执行 RUNTIME 规定的准入/防顶号/封禁/PreAuth/Fail-Closed 存储检查；任何拒绝按 RUNTIME 以 vanilla disconnect + 本地化消息结束（必要时在 Play 阶段补发 `S2C_KICK` 的场景由 RUNTIME 列明，如 PreAuth 在 Play 阶段取消 → `ERR_PREAUTH_DENIED(36)`）。
3. 若满足豁免（§6.1）：标记 `EXEMPT`/`AUTHENTICATED`，取消锁定/计时器，按 RUNTIME/API 派发事件；若已有兼容客户端且之前发过 Challenge，则按 §6.8 发主动 OK；返回。
4. 否则进入 `UNAUTHENTICATED`：`authDeadline = now + authTimeoutSeconds*1000`；`remainingAttempts = auth.maxFailuresPerConnection`；`violations = 0`；`hello = false`；`mode = UNKNOWN`；`lastAcceptedAt = 0`；计算 `form` 意图（**规则唯一定义**）：`REGISTER` 当且仅当（a）无账号且 `registration.allowRegistration=true`；或（b）账号为 `PREMIUM_VERIFIED` 且 `password_hash IS NULL` 且 `premium.policy=REQUIRE_ALL` 的首次设密且 `registration.allowRegistration=true`；其余一切需密码情形（已有密码的 `OFFLINE`/`UNKNOWN`/`PREMIUM_VERIFIED`、`REQUIRE_MIGRATION` 旧密码迁移、`PREMIUM_OPTIONAL` 已绑密、`PREMIUM_AUTO_PASS` 非强可信到达的密码回退等）为 `LOGIN`。若需要设密（无账号或首次设密）但 `registration.allowRegistration=false` → 注册表单不可打开：按 RUNTIME 在进入阶段以 vanilla disconnect（`unilogin.kick.registerDisabled`）或聊天提示处理，**绝不**发送不可用的 `OPEN_GUI(REGISTER)` 造成必然 21 的循环；存储失败按 Fail-Closed 处理：不发 OpenGui，保持锁定，记录 ERROR，必要时 Kick(28/33) 或等待超时；初始化临时 RSA 密钥对（异步生成；生成完成前不发送 Challenge；生成期间仍受 `authDeadline` 约束）。**每连接认证 episode 的 RSA 密钥对只生成一次并跨 Challenge 复用，不得跨连接复用。**
5. 生成并发送首个 `S2C_AUTH_CHALLENGE`（§3.1）；构造时 `remainingAttempts` 为初值；`authTimeoutSeconds = ceil((authDeadline-now)/1000)`；`challengeTtlSeconds = ceil(min(challengeTtlMs, authDeadline-now)/1000)`；登记 nonce；`currentNonce` 设置；`graceDeadline = now + noClientGraceTicks * 50ms`（按服务端 tick 计数到 `noClientGraceTicks` 个 tick；默认 40 ticks ≈ 2s）。发送动作可在主线程完成；RSA 生成/策略计算可异步。
6. 启动认证计时器（检查到期/轮换/超时/提醒）。无论对端是原版还是 Mod 客户端，都执行第 5 步（对原版客户端只是被忽略的载荷）。

### 6.3 `C2S_CLIENT_HELLO` 处理

收到已注册 0x11 且公共头合法时（若 `protocolVersion != 1` → §6.12）：

1. `state` 必须为 `UNAUTHENTICATED`（`AUTHENTICATED/EXEMPT` → 忽略；`VERIFYING` 仍可按未认证处理但只接受一次；`CLOSED` 忽略）。
2. 校验字段（§3.7）；畸形 → 违规计数、丢弃、按无客户端继续（宽限不变）。
3. 若 `hello` 已为 true → 忽略重复帧（可幂等重发当前 `MODE_STATE`，不得重复发 `OPEN_GUI`，不得重置表单/在途状态）。
4. 接受：`hello = true`；`clientCompatible = true`；使用 `locale` 归一化（`toLowerCase(Locale.ROOT).replace('-','_')`）更新该连接/玩家语言；记录 `clientModVersion`（仅日志/审计/API 可用）；取消待发的宽限降级/提醒（若宽限指引尚未发送则取消；若已发送则保留旧消息，不回滚）。
5. 计算有效模式：`effectiveMode = preferredUiMode == 0 ? (ui.defaultUiMode == "CHAT" ? CHAT : GUI) : (preferredUiMode == 1 ? GUI : CHAT)`；`reason`：若 `preferredUiMode==0` 用 `SERVER_DEFAULT(4)`（或 `CLIENT_HELLO(1)`；两者信息性，客户端不据此分支），否则用 `CLIENT_HELLO(1)`。`form` 按 §6.2 规则重新计算（与 Challenge 发送时一致；若存储查询失败保持占用/按 Fail-Closed，不打开 GUI；若按 §6.2 该玩家注册/设密被 `allowRegistration=false` 禁止或存储失败导致表单不可打开，则本次不进入 GUI：强制 `effectiveMode=CHAT`，按聊天指引或进入阶段拒绝处理，**绝不**发不可用的 `OPEN_GUI(REGISTER)`）。
6. 发送顺序（同一 tick 内、依次）：
   - `S2C_MODE_STATE(mode=effectiveMode, guiOpen=(effectiveMode==GUI && form可打开 ? 1 : 0), reason, remainingAuthTimeoutSeconds)`；
   - 若 `effectiveMode == GUI`：紧接着 `S2C_OPEN_GUI(form, remainingAuthTimeoutSeconds, reason = preferredUiMode==0 ? INITIAL(0) : INITIAL(0))`（reopen 冷却从此时起算；首次打开不受冷却限制）；不发聊天指引/提醒（GUI 模式不刷聊天指引）。
   - 若 `effectiveMode == CHAT`：不发 `OPEN_GUI`；立即发送聊天指引（§6.7；服务端按该玩家最新语言渲染；包含 `/login`、`/register`、`/login gui` 命令与可点击按钮）；启动/保持聊天提醒计时（间隔 `protocol.chatReminderIntervalSeconds`）。
7. 晚到的 Hello：若宽限已过且已发送聊天指引/处于无客户端降级态，收到有效 Hello 后同样接受并按上法发送 `MODE_STATE` + `OPEN_GUI`（或聊天指引），进入 GUI 模式；已有提醒继续按 CHAT 模式规则停止（GUI 模式取消提醒）。宽限降级**不是永久排斥**。

### 6.4 无客户端 / 协议不兼容 / 晚到 Hello 的宽限降级

- 发送首个 Challenge 后启动宽限计时（`noClientGraceTicks`，默认 40 ticks ≈ 2s；纯 tick 调度，严禁 `Thread.sleep`）。宽限内未收到有效兼容 ClientHello：
  1. 标记 `clientCompatible=false`、`mode = CHAT`（对无 Mod 客户端只是服务端内部标记）；
  2. 按玩家当前语言（若 `ClientSettings` 尚未到达，先按已知/默认语言；到达后刷新，后续消息用新语言）发送 AuthMe 风格聊天指引；启动周期性提醒（间隔 `chatReminderIntervalSeconds`，默认 10s；仅在 `UNAUTHENTICATED` 且非兼容 GUI 模式时发送；成功认证/踢出/断开时停止；不要刷屏，服务端宜在每次提醒中轮换提示或保持精简）。
  3. 玩家仍可用白名单命令 `/register`、`/login` 等完成认证；不因无客户端而踢出（超时/失败规则照常）。
- 若在宽限期内收到有效兼容 ClientHello → 取消宽限降级（按 §6.3 处理）。
- 若宽限已过并已降级，之后收到有效兼容 ClientHello → 仍按 §6.3 接受（GUI 或 CHAT 由 preferred/default 决定）；若进入 GUI，停止聊天提醒并发 `MODE_STATE`+`OPEN_GUI`；若进入 CHAT，继续/重启指引与提醒。
- 协议不兼容：服务端收到 `protocolVersion != 1` 的已注册 C2S 帧（能读到公共头/方向）→ 发一次 `S2C_ERROR(30, serverProtocolVersion=1, retryAfterMs=0)`；标记 `clientCompatible=false`、`mode=CHAT`；**立即**发送聊天指引并进入提醒节奏（无需等满宽限）；忽略该对端后续所有应用帧（不再计违规、不踢出、不轮换 Challenge、不再发 Challenge 之外的自定义 S2C 帧）；玩家可用聊天命令正常登录。服务端绝不因版本不兼容而阻止普通玩家进入/踢出。
- 客户端侧不兼容（收到 Challenge 的 `protocolVersion != 1` 或无法解析）→ 不回复 ClientHello、不发送 AuthSubmit；本地显示一次不兼容提示（本地 i18n），允许玩家继续以聊天命令登录；不崩溃、不锁死界面。若客户端版本高于服务端（未来 v2 客户端连 v1 服务端）：按 §7.2 客户端遇 `protocolVersion != 1` 的 Challenge 即本地降级，**不发送** ClientHello/AuthSubmit；服务端收不到 Hello，按无客户端路径在宽限后发聊天指引。未来 v2 服务端同样必须容忍 v1 客户端不发 Hello 并按聊天降级（前向兼容义务）；若 v2 服务端收到 v1 C2S 帧，回 `S2C_ERROR(30, serverProtocolVersion=2)` 后降级、不踢人。v1 客户端对未知 S2C 帧/未知字段按 §2.6 忽略。
- 握手宽限/提醒/超时全部以服务端 tick 调度实现；任何 `Thread.sleep`/`LockSupport.parkNanos` 等在服务端主线程或网络线程阻塞等待的实现视为违约。

### 6.5 `C2S_AUTH_SUBMIT` 服务端处理（严格顺序）

收到已注册 0x13 帧后，按以下顺序执行；任一步拒绝即停止并进入对应"后续"动作（§4）。**所有耗时操作（RSA 解密、AES-GCM、密码慢哈希、数据库 I/O）必须在有界异步线程池执行；不得阻塞主 tick。** 加解密可与慢哈希在同一/不同有界池，但总并发/队列必须有界；队列饱和按 `ERR_SERVER_BUSY` 处理。

**阶段 A：帧与前置（网络/主线程，轻量；握手/状态检查不涉及慢操作）**

1. **帧结构校验**（§3.9、§2.6）：帧长 ≤ `min(4096, protocol.maxInboundMessageBytes)`；`magic/version/type/discriminator` 校验；`rsaCiphertextLen == 256`；`ciphertextLen ∈ [45,220]`；`appFrameLen == 287 + ciphertextLen` 且无尾随字节；若 magic 合法但 version != 1 → 按 §6.12（`ERR_PROTOCOL_VERSION` + 降级）而非违规。失败：能读到合法 clear `requestId` 时回 `S2C_AUTH_RESULT(action=0, requestId=clear, code=18, remainingAttempts=当前, retryAfterMs=0, banRemainingMs=0, authMethod=0)`，否则 `S2C_ERROR(18, 1, 0)`；应用层违规 +1（截断/超长/字段越界）；不消费 nonce（尚未到消费点），但 **ROT**：作废当前 Challenge 并下发带新 nonce 的 `S2C_AUTH_CHALLENGE`（与 §4 row 18 的 AR→ROT 一致）。客户端清 pending、等待新 Challenge（`S2C_ERROR(18)` 无可靠 requestId 时不轮换，当前 Challenge 仍有效，可按 §3.6 处理）。
2. **状态检查**：
   - 若 `state == AUTHENTICATED/EXEMPT`：回 `S2C_AUTH_RESULT(action=0, requestId=clear, code=20 ERR_ALREADY_AUTHENTICATED, remainingAttempts=0xFF, retryAfterMs=0, banRemainingMs=0, authMethod=0)`；不消费 nonce、不轮换。客户端关闭 GUI/清空并视为已认证。
   - 若 `state == VERIFYING`（在途锁占满）：回 `S2C_AUTH_RESULT(action=0, requestId=clear, code=12 ERR_REQUEST_IN_FLIGHT, remainingAttempts=当前, retryAfterMs=250, banRemainingMs=0, authMethod=0)`；**不消费** nonce、不轮换、不改变 pending 状态。
   - 若 `state == CLOSED`：忽略。
   - 若 `!hello`（未接受兼容 ClientHello）：回 `S2C_ERROR(35 INVALID_STATE, 1, 0)`；忽略载荷，不消费 nonce。**注意**：这要求玩家客户端必须先完成 ClientHello；无 Mod 客户端从不发 AuthSubmit。
3. **最小提交间隔**：若 `minSubmitIntervalMs > 0` 且 `now < lastAcceptedAt + minSubmitIntervalMs`：回 `S2C_AUTH_RESULT(action=0, requestId=clear, code=11 ERR_RATE_LIMITED, remainingAttempts=当前, retryAfterMs=clamp(lastAcceptedAt+minSubmitIntervalMs-now, 1, 5000), banRemainingMs=0, authMethod=0)`；不消费 nonce、不轮换、不更新 `lastAcceptedAt`。
4. **占锁并推进**（同一连接锁内原子）：`inFlight=true`；`state=VERIFYING`；`attemptToken++`；`lastAcceptedAt=now`；记录 `pendingRequest = {token, requestId=clear, action=未知待解密}`；把该提交交给异步解密/校验流水线（阶段 B），主线程立即返回。**从这里开始不再接收第二个并发校验**（后来的提交会在第 2 步得到 12 或被冷却 11）。

**阶段 B：异步解密与明文解析（有界工作线程；完成后回主线程继续）**

5. **RSA 解密**：用本 episode 临时私钥 + 显式 OAEP 参数解 `rsaCiphertext`；必须得 16 B `K`；失败/长度不符 → 记 `ERR_DECRYPT_FAILED(17)`（失败路径见阶段 C）。
6. **AES-GCM 解密**：`AAD = AAD_LABEL || clearRequestId`；用 `K`、`iv` 解 `ciphertext`（含 tag）；失败 → `ERR_DECRYPT_FAILED(17)`。成功得到 `plaintext`。
7. **明文结构校验**：`L_plain` 必须满足 29..204；按 §3.9 解析 `nonce(16)`、`requestId(8)`、`action(1)`、`usernameLen(1)`、`username`、`passwordLen(2)`、`password`；`requestId == clearRequestId`；`usernameLen ∈ [1,48]`、`passwordLen ∈ [0,128]`；`username`/`password` 为合法 UTF-8（密码仅做严格 UTF-8/字段边界校验；密码策略只对 REGISTER/首次设密在 11d 执行，LOGIN 不套策略）；末尾恰尽。任一失败 → `ERR_BAD_REQUEST(18)`（action=0）。
8. **nonce 校验与原子消费**（§5.7）：按 ledger 顺序判定：不存在 → `14 ERR_NONCE_INVALID`；已消费 → `16 ERR_NONCE_REPLAYED`；`now >= expiresAt` 或 `now >= authDeadline` → `15 ERR_NONCE_EXPIRED`；否则有效 → `consumed = true`（原子）。
9. **action 支持性**：`action ∈ {1,2}`；否则 `19 ERR_UNSUPPORTED_ACTION`（回显 action；不进入账号逻辑）。
10. **用户名校验**：明文 `username` 与连接身份名 ASCII 大小写不敏感相等；否则 `10 ERR_USERNAME_MISMATCH`（回显 action）。
11. **业务前置检查**（顺序固定；实现须遵循 RUNTIME 的账号/封禁/冲突规则，协议层按下列顺序给出结果码）：
    - a) **封禁/锁状态**（账号、IP）：若账号或 IP 处于临时封禁期 → `23 ERR_ACCOUNT_TEMP_BANNED` 或 `24 ERR_IP_TEMP_BANNED`（`banRemainingMs` = 剩余毫秒；优先账号）；不进行密码校验/不计失败；随后 KICK 同码。
    - b) **注册开关/IP 上限**（仅 REGISTER）：`registration.allowRegistration == false` → `21 ERR_REGISTER_DISABLED`；达到 `registration.maxAccountsPerIp`（且不在白名单/0=不限）→ `22 ERR_REGISTER_IP_LIMIT`。
    - c) **账号存在性/身份冲突**：
       - LOGIN 且账号不存在 → `2 ERR_NOT_REGISTERED`（不计密码失败；IP 维度计数按 RUNTIME；ROT + 表单切 REGISTER）。
       - REGISTER 且账号已有密码（或非首次设密情形）→ `3 ERR_ALREADY_REGISTERED`（ROT + 表单切 LOGIN）。**首次设密分支**：账号为 `PREMIUM_VERIFIED` 且 `password_hash IS NULL` 且 `premium.policy=REQUIRE_ALL`（`PREMIUM_OPTIONAL` 的已认证可选绑密不走协议，见 RUNTIME §6.1）→ 不新建行，按 REGISTER 成功执行 `UPDATE password_hash/password_updated_at`（不触发 `UniLoginRegisterEvent`，触发 `UniLoginAuthSuccessEvent(PASSWORD)`）；若 `registration.allowRegistration=false` 则该分支先由 21 拒绝（进入阶段则 vanilla disconnect，§6.2）。
       - 正版/离线身份冲突按 `premium.conflictPolicy` 与 RUNTIME 检测 → `27 ERR_IDENTITY_CONFLICT`（终止性；不放行）；迁移/绑定流程见 RUNTIME。
    - d) **密码策略（仅 REGISTER/首次设密）**：LOGIN **不执行**任何当前密码策略（不校验长度/白名单/等于用户名/弱密码，只按存储哈希验证，见 §8.1），直接跳到 e)。REGISTER（含首次设密）按顺序执行：`4 ERR_PASSWORD_TOO_SHORT` → `5 ERR_PASSWORD_TOO_LONG` → `6 ERR_PASSWORD_CHARSET` → `7 ERR_PASSWORD_EQUALS_USERNAME` → `8 ERR_PASSWORD_WEAK`（7 受 `forbidUsername` 控制，8 受 `weakPasswordBlacklist` 控制；顺序见 §8.1）。这些失败**不计入**密码失败次数（不触发临时封禁），但均消费当前 nonce 并 ROT 供重试。
    - e) 以上通过后进入阶段 C 的慢哈希/落库。
12. **派发异步校验**：将 `action`、`K` 以外的必要数据（连接身份、`username`、`password` 的 `char[]`/`byte[]`、`requestId`、`attemptToken`、`remainingAttempts`、challenge 引用等）交给有界池执行 `BCrypt-SHA256` 校验（LOGIN）或生成哈希并插入账号（REGISTER）。**若线程池/队列已饱和无法接收任务**：释放 in-flight 锁；若尚未消费 nonce → KEEP（可重试）；若已消费 → ROT；返回 `13 ERR_SERVER_BUSY`（`retryAfterMs=1000`，`remainingAttempts` 当前值，`action` 回显，`requestId` 回显）。不得在主线程执行哈希/DB 写。
13. **阶段 C：回主线程应用结果**（校验 `attemptToken` 与 `state==VERIFYING`；若连接已关闭/超时/换代则丢弃结果并清理中间字节）：
    - **LOGIN 成功**：`state=AUTHENTICATED`；`inFlight=false`；取消计时器；`remainingAttempts=0xFF`（结果中）；销毁 episode 密钥/nonce/明文/密码；解锁保护；按 API 派发 `UniLoginAuthSuccessEvent(method=PASSWORD)`；发送 `S2C_AUTH_RESULT(action=1, requestId, code=0, remainingAttempts=0xFF, retryAfterMs=0, banRemainingMs=0, authMethod=1)`；不再发 Challenge/OpenGui（客户端收 OK 关闭 GUI 并显示成功）。
    - **REGISTER 成功**：创建账号（`SCHEMA.md` 事务/唯一约束）；按 `registration.autoLoginOnRegister`：
       * `true`（默认）：同 LOGIN 成功路径，但 `action=2`、`authMethod=1`；**新建账号**时派发 `UniLoginRegisterEvent` 与 `UniLoginAuthSuccessEvent(PASSWORD)`；**首次设密**（已有 `PREMIUM_VERIFIED`+NULL hash 账号，只 UPDATE 密码、不新建行）**不派发** `UniLoginRegisterEvent`，只派发 `UniLoginAuthSuccessEvent(PASSWORD)`；
       * `false`：保持 `UNAUTHENTICATED`，`inFlight=false`，重置 `remainingAttempts = auth.maxFailuresPerConnection`；发送 `S2C_AUTH_RESULT(action=2, requestId, code=0, remainingAttempts=0xFF, retryAfterMs=0, banRemainingMs=0, authMethod=0)`（仅注册未认证）；随后 ROT：生成新 nonce 的 `S2C_AUTH_CHALLENGE`；若 `mode==GUI` 发 `S2C_OPEN_GUI(form=LOGIN, remaining, reason=INITIAL? 0)`（建议 reason=0）——客户端切换到 LOGIN 表单并提示"注册成功，请登录"；若 `mode==CHAT` 则发一条本地化注册成功/请登录指引。派发 `UniLoginRegisterEvent`（不派发 Success）。
    - **LOGIN 密码错误**：更新失败计数（按 RUNTIME：连接/账号/IP 窗口累计；仅此处 +1）；`remainingAttempts--`；按 RUNTIME 计算是否触发账号/ IP 临时封禁：
       * 若账号临时封禁被触发/已存在 → 结果 `23 ERR_ACCOUNT_TEMP_BANNED`（`remainingAttempts=0`, `banRemainingMs` = 封禁剩余毫秒）；发送 AuthResult 后发送 `S2C_KICK(23, banRemainingMs)` 并断开（`CLOSED`）；不发新 Challenge。
       * 否则若 IP 临时封禁被触发/已存在 → 结果 `24 ERR_IP_TEMP_BANNED`，同上 KICK(24)。
       * 否则若 `remainingAttempts == 0` → 结果 `1 ERR_INVALID_PASSWORD`（`remainingAttempts=0`, `banRemainingMs=0`），并在同一处理中发送 `S2C_KICK(25, 0)` 后断开（`CLOSED`）；不发新 Challenge。
       * 否则 → 结果 `1 ERR_INVALID_PASSWORD`（`remainingAttempts` 新值，`retryAfterMs = clamp(remainingCooldown(now), 0, 5000)`）；释放 in-flight、`state=UNAUTHENTICATED`；ROT（新 nonce，同密钥对）发新 Challenge；若 `mode==GUI` 可幂等重发 `S2C_OPEN_GUI(同一 form, remaining, INITIAL)`（客户端已打开 GUI 时应保持；不发也可）；若 `mode==CHAT` 可发简短本地化失败提示（不必须，客户端已内联）。
       * 无论哪种：密码校验失败绝不放行；失败计数/审计按 RUNTIME；不泄露"账号不存在"与"密码错误"的区别给 LOGIN 的未注册场景（`ERR_NOT_REGISTERED` 本身按 RUNTIME 提示引导注册，但不得返回哈希/盐信息）。
    - **REGISTER 并发冲突/失败**：唯一约束冲突（账号刚被创建）→ `3 ERR_ALREADY_REGISTERED`；IP 上限竞态 → `22 ERR_REGISTER_IP_LIMIT`；存储异常 → `28 ERR_STORAGE_UNAVAILABLE`（Fail-Closed，不创建半成品；回滚见 SCHEMA）；均 ROT 后按 §4 流程（若 `state` 仍锁定）。
    - **内部/存储异常**：按 `28`/`33` Fail-Closed；不得放行；必要时 KICK；释放锁并 ROT；记录 ERROR 日志（脱敏）。
14. **凭据/密钥内存清理**：阶段 B/C 完成后立即清零 `K`、明文 `byte[]`、密码 `char[]`/`byte[]`、临时 RSA 私钥（episode 结束时）、丢弃 `pendingRequest`。异常路径同样清理（`finally`）。

> 说明：阶段 A 第 2 步的"在途"优先于冷却；`remainingAttempts` 在失败结果中为扣减后的值；`ERR_RATE_LIMITED`/`ERR_REQUEST_IN_FLIGHT` 不改 `remainingAttempts`、不消费 nonce。`lastAcceptedAt` 仅在阶段 A 第 4 步更新；因 `ERR_SERVER_BUSY`（若在消费后）等失败而 ROT 后，下一次提交仍需满足 `minSubmitIntervalMs`（`retryAfterMs` 告知剩余冷却，可能为 0）。

### 6.6 Challenge TTL 轮换与认证超时（计时器）

每个 tick（或按到期时间的最小堆/tick 扫描）处理：

- **Challenge 轮换**：若 `state == UNAUTHENTICATED` 且存在 `currentNonce` 且 `now >= challengeExpiresAt` 且 `now < authDeadline` 且无在途任务：使旧 nonce 过期（旧密文后续按 `15 ERR_NONCE_EXPIRED` 或 `16` 视 ledger 状态；签发新 nonce 时把旧项 `expiresAt` 置为 `now`），签发新 nonce、发 `S2C_AUTH_CHALLENGE`（`remainingAttempts` 当前值；`challengeTtlSeconds`/`authTimeoutSeconds` 重新计算）；保持 `mode`/`form`/GUI 状态（GUI 保持打开，倒计时刷新；不重发 `OPEN_GUI`）。轮换后旧 nonce 不能再认证；客户端收到新 Challenge 后替换当前 nonce/公钥/策略并清空 pending（若旧提交仍在途，忽略其后续）；在途期间不轮换（到期由阶段 C 处理）。
- **认证超时**：若 `state ∈ {UNAUTHENTICATED, VERIFYING}` 且 `now >= authDeadline`：`CLOSED`（epoch/token 失效、清空密钥/nonce/密码/在途锁）、取消计时器；若对端兼容且未断开 → 先发 `S2C_KICK(26 ERR_IDLE_TIMEOUT, 0)`，再 vanilla disconnect（服务端按玩家语言渲染超时文本，键见 I18N_KEYS/RUNTIME）；不等待在途哈希（迟到结果丢弃）；若 `VERIFYING` 的数据库写已提交（如 REGISTER），结果按 RUNTIME/SCHEMA 处理但必须视为未认证并断开（注册落库与登录认证分离；Fail-Closed 优先）。
- **聊天提醒**：若 `UNAUTHENTICATED` 且（`mode == CHAT` 或 `!hello` 且宽限已过/已降级）：每 `chatReminderIntervalSeconds` 发一次指引（首次立即发，之后按间隔）；`AUTHENTICATED/EXEMPT/CLOSED` 或进入 GUI 模式时取消；间隔热重载对下一次提醒生效。
- **迟到异步结果**：阶段 C 回主线程时若 `attemptToken` 不匹配、`state != VERIFYING` 或已 `CLOSED`，一律丢弃（仅清理中间数据），不得发送任何认证成功/失败包，不得修改状态。
- 计时器实现必须幂等、可重入安全；连接断开时取消所有计时器，避免泄漏/幽灵发包（RUNTIME §内存泄漏）。

### 6.7 UI 模式切换、`/login gui` 与聊天指引

服务端权威模式 `mode`：初始 `UNKNOWN`；有效 ClientHello 后按 §6.3 设定；`MODE_SWITCH(CHAT)` 后为 `CHAT`；`MODE_SWITCH(GUI)` 或 `/login gui` 成功打开后为 `GUI`。客户端本地模式仅是对服务端 `MODE_STATE` 的镜像；任何差异以服务端为准。

1. **GUI → 聊天框（按钮）**：玩家在认证 GUI 点击 `[切换为聊天框命令登录]`：
   - 客户端立即（主线程）关闭 GUI、清空密码输入、清除 pending/丢弃未发送请求（若已有在途请求，其迟到 `AUTH_RESULT` 仍按 requestId 处理但 GUI 已关；建议仅在无 pending 时允许切换，或切换后忽略旧结果）、将本地 `lastUiMode` 置 `"CHAT"`（建议持久化到 `client.json`），发送一次 `C2S_MODE_SWITCH(requestedMode=2 CHAT)`；玩家随后在聊天框直接输入 `/login`、`/register` 等命令。
   - 服务端（已接受 Hello 且未认证）收到后：`mode=CHAT`；若在途校验继续（不受影响；结果仍发送）；发送 `S2C_MODE_STATE(mode=2, guiOpen=0, reason=2 CLIENT_MODE_SWITCH, remainingAuthTimeoutSeconds)`；**立即**发送聊天指引（不等待、不轮换 Challenge）；启动/重置聊天提醒计时；`guiReopenCooldownMs` 冷却对后续重新打开 GUI 生效（从本次关闭起算或从上次打开起算均可，实现须一致且不早于关闭时间）。若当前无有效 Challenge（罕见：TTL 刚过）则先按 §6.6 轮换发新 Challenge（在 MODE_STATE 与指引之前或之后均可；客户端在 CHAT 模式下无需解析 Challenge 字段以外的 UI）。
   - 若 `requestedMode=CHAT` 而连接已认证 → `S2C_ERROR(20)`/忽略（不切模式）；未 Hello → `S2C_ERROR(35)`。
2. **聊天框 → GUI（`/login gui` 命令 / 可点击按钮 / 可选快捷键）**：
   - 服务端在未认证白名单命令中提供 `/login gui`（别名与扩展命令按 RUNTIME；建议同时支持 `/unilogin gui` 或 `/l gui` 作为等价入口，具体命令表以 RUNTIME 为准）。它**不执行认证**，只请求重新打开 GUI；对已认证玩家无意义（忽略/提示）。
   - 收到 `/login gui` 时：若发送者无兼容 ClientHello 或 `clientCompatible=false` → 仅发送本地化聊天反馈（说明未检测到客户端 Mod，请使用聊天命令登录），不发送 `OPEN_GUI`；若兼容且未认证：
       * 若 `now < lastGuiOpenAt + guiReopenCooldownMs`：不发送 `OPEN_GUI`（避免弹窗刷屏）；可发一条本地化"请稍候"聊天反馈；不改模式（或保持 CHAT）。
       * 否则：`mode=GUI`；`lastGuiOpenAt=now`；发送 `S2C_MODE_STATE(mode=1, guiOpen=1, reason=3 COMMAND, remainingAuthTimeoutSeconds)`；随后发送 `S2C_OPEN_GUI(form, remainingAuthTimeoutSeconds, reason=1 COMMAND_LOGIN_GUI)`；停止聊天提醒；客户端在**主线程**打开 GUI（若在途校验存在：GUI 可打开但提交按钮按 pending 禁用/显示进度；若 pending 已超时/无，则正常可提交；若在途结果失败，按正常流程更新表单/新 Challenge）。
       * 若当前无有效 Challenge（TTL 刚过而计时器尚未轮换）：先按 §6.6 轮换/签发新 Challenge，再发 `MODE_STATE`+`OPEN_GUI`（或等下一个 tick；不得发无 Challenge 的 `OPEN_GUI`）。
   - 聊天指引在支持点击事件的版本（`1.7.10+`）中附带可点击按钮 `[点此切回窗口登录]`，点击执行 `/login gui`（`ClickEvent.Action.RUN_COMMAND`；1.7.10 用 `ChatStyle`/`ClickEvent`，1.20.1 用对应 `Component`/`ClickEvent`；客户端无 Mod 也有效，因为是服务端下发的聊天组件命令）。`1.6.4` 及以下/不支持点击事件的场景为纯文本提示（命令仍可手输）。点击 → 服务端按上述打开 GUI。
   - 客户端可选快捷键（默认 `NONE` 不绑定，避免与整合包撞键）：按键触发时若未认证且已发送 Hello → 发送 `C2S_MODE_SWITCH(requestedMode=1 GUI)`（或直接本地执行 `/login gui` 等价逻辑；推荐发送 ModeSwitch 并持久化 `lastUiMode="GUI"`）；若已认证/不兼容则忽略。服务端按 §3.8 处理：检查冷却；发送 `MODE_STATE`，冷却允许时发 `OPEN_GUI(reason=2)`。若客户端本地状态已知处于 GUI，快捷键可无操作。
3. **`/login`（不带 gui）等命令**：服务端正常执行密码认证（聊天命令路径，参数脱敏/拦截规则见 RUNTIME）；成功后按 §6.8 发送主动 OK 通知（若兼容客户端在线且未认证），客户端关闭 GUI/清空；`/register` 命令同理（`registration.autoLoginOnRegister` 语义与 §6.8 一致；为 false 时聊天反馈提示登录，不发 OK 成功，GUI 客户端若处于 GUI 则保持/更新为 LOGIN 表单并显示提示——实现可按 RUNTIME）。
4. **聊天指引内容（服务端渲染，按接收方语言）**：至少包含：登录 `/login <密码>`、注册 `/register <密码> <确认密码>`（若允许注册）、切回 GUI `/login gui`（对兼容客户端/可点击按钮时为按钮；对无 Mod 玩家可只提示命令用法）、当前剩余认证时间/剩余次数（可选、每次提醒可刷新）、自定义 welcome/title（可与 Challenge 一并渲染；`/login gui` 后客户端 GUI 显示 Challenge 中的 title/welcome）。不得在聊天中输出任何密码/哈希/盐；不得把玩家输入的错误密码回显到聊天。指引渲染与键表见 I18N_KEYS.md / RUNTIME.md。
5. **模式与认证状态解耦**：`mode=GUI` 不阻止聊天命令；`mode=CHAT` 不阻止玩家通过命令登录；认证成功立即结束认证态（`MODE_STATE` 不再必须；客户端收 OK 关闭 GUI）。已认证后 `MODE_SWITCH` 忽略/`ERROR(20)`。

### 6.8 成功通知、登出与重新锁定

- **AuthSubmit 成功**：由 `S2C_AUTH_RESULT`（带回显 requestId/action）承载；客户端匹配 pending 并关闭 GUI。服务端不再发 `S2C_OPEN_GUI`/Challenge。
- **非 AuthSubmit 路径在已发送过 Challenge 的兼容客户端上成功**（`/login`、`/register`（autoLogin=true）、正版自动放行、IP 快捷会话、管理员 `/unilogin forcelogin`、强放行等，只要该连接此前已发过 Challenge 且当前未认证）：服务端 MUST 发送主动通知 `S2C_AUTH_RESULT(action=0, requestId=0, code=0, remainingAttempts=0xFF, retryAfterMs=0, banRemainingMs=0, authMethod=1|2|3|4)`（`1 PASSWORD` 用于聊天命令登录/注册自动登录；`2 PREMIUM_AUTO`；`3 IP_SESSION`；`4 FORCE_LOGIN`）；客户端收到 `requestId==0, code==0, authMethod∈{1..4}` 时关闭 GUI、清空密码/pending、标记已认证。若从未发过 Challenge（如加入即豁免/在线模式），无需通知。
- **REGISTER 仅建档（autoLoginOnRegister=false）**：`AuthResult(action=2, requestId, code=0, remainingAttempts=0xFF, retryAfterMs=0, banRemainingMs=0, authMethod=0)`；不是"已认证"；服务端随后发新 Challenge（新 nonce）并在 GUI 模式发送 `OPEN_GUI(form=LOGIN)`（或由客户端据 `authMethod==0` 切到 LOGIN 表单）；客户端收到后切到登录表单、清空密码、显示注册成功提示，等待新 Challenge；不关闭整个认证流程、不标记已认证。
- **`/logout`（RUNTIME 开关 `commands.logout.enabled`）**：成功后服务端清除会话/IP 快捷会话（若适用）、使旧认证状态失效、重新进入 `UNAUTHENTICATED` 新 episode（新 RSA 密钥对、新 nonce、`remainingAttempts` 重置、`authDeadline = now + authTimeoutSeconds`）；按 RUNTIME 派发 `UniLoginLogoutEvent`。对兼容客户端：发新 `S2C_AUTH_CHALLENGE`；若 `mode` 为 `GUI`（或未定且可用）按 `MODE_STATE(GUI,1,REAUTH,remaining)` + `OPEN_GUI(form, remaining, REAUTH)`；若 `mode=CHAT` 发聊天指引；若未知（无 Mod）仅聊天反馈/指引。旧的 pending 请求/迟到结果一律丢弃（epoch 失效）。客户端收到新 Challenge 必须替换旧 nonce；收到 `MODE_STATE`/`OPEN_GUI` 后按新状态重新打开 GUI（若 GUI 模式）；此前若已认证则清空旧 pending 状态。若在途校验进行中执行 `/logout`：见 RUNTIME；本协议要求旧 `attemptToken` 失效，迟到结果不得再认证/发 OK（若旧请求是 LOGIN 且校验成功，应按 RUNTIME 处理——建议先终止在途或在其结果后登出；实现须保证最终为未认证/已登出，Err on安全侧）。
- **管理员强制改密/注销/重锁**（`/unilogin changepassword`、`unregister`、`forcelogin` 等，RUNTIME）：按 RUNTIME 决定"踢出"（`S2C_KICK(32 ERR_ADMIN_DISCONNECT, 0)` + vanilla disconnect，或直接 disconnect）或"重锁不踢出"（新 episode + Challenge + 上述打开 GUI/指引）。强制改密/注销后旧会话/Pending 必须失效（`authEpoch`/`attemptToken` 递增），旧密码/旧密文不可再通过。
- **认证成功后的状态**：`state=AUTHENTICATED`；从 `UNAUTHENTICATED` 计时器/提醒全部取消；`hello` 记录保留至断线；`mode` 保留（下一次重锁/重连默认由服务端默认或客户端偏好决定）；若后续 `/logout` 则按上文。
- **`forcelogin` 等强制放行**：仅管理员/API 触发，仍受权限/审计；成功后对兼容客户端发主动 OK（`authMethod=4 FORCE_LOGIN`）；API 事件 `UniLoginAuthSuccessEvent(method=FORCE_LOGIN)`。

### 6.9 踢出、断开、清理与幂等

- **发送顺序**：适用时：`S2C_AUTH_RESULT`（可选，如失败/封禁）→ `S2C_KICK(reason, banRemainingMs)` → vanilla disconnect（本地化文本）→ 关闭连接；或直接 `S2C_KICK` → disconnect；或仅 vanilla disconnect（Pre-Play/无 Mod/不可达）。客户端不得依赖 Kick 必达；服务端不得依赖客户端收到 Kick 后才断开。
- **断开清理**（连接断开事件、踢出、超时、认证成功后的资源回收）：按 `PlayerKey` 移除状态；取消全部计时器；递增/失效 `attemptToken`/`authEpoch`；清空 nonce ledger、当前 Challenge、RSA 私钥、AES 密钥、明文/密码缓冲（尽力清零）、pending；取消提醒；释放 in-flight 槽（若工作线程仍在执行，其结果回写时因 token 不匹配被丢弃）；不得持有 `EntityPlayer` 强引用；幂等（重复断开/清理安全）。
- **客户端断开清理**：关闭 GUI、清空密码字段/字节数组/pending/Challenge 公钥缓存、取消本地倒计时/超时任务；不写盘任何秘密；保留 `lastUiMode` 与 keybind 仅此而已。重连后从零开始（重新收 Challenge/Hello）。
- **服务端停机**（`ERR_SHUTTING_DOWN(29)`）：停止接收新认证；可向未认证兼容客户端发 Kick(29)；已提交写任务按 SCHEMA/RUNTIME 排空（不得丢已确认写入）；断开连接；不将停机误报为密码失败。

### 6.10 防顶号、会话、TrueUUID 等边界（跨文档）

- 同名在线时的底层拒绝、大小写冒充、IP 快捷会话、在线模式/LAN 豁免、TrueUUID 信任与冲突检测、注册/IP 白名单、临时封禁计数与窗口、审计脱敏：由 RUNTIME.md、SCHEMA.md、API.md 定义；本协议只承载其结果（ResultCode、`banRemainingMs`、`authMethod`、`remainingAttempts`）。
- 协议层不做账号持久化；不计算哈希；不决定风控阈值；不读取 TrueUUID 包；不干预 Login 阶段。
- 协议对 GUI 文本/聊天文本的**内容**不编码（除 Challenge 的 title/welcome 纯文本外）；所有用户可见文案走 i18n（I18N_KEYS.md）。

### 6.11 并发、在途锁与限流（服务端约束汇总）

- 每玩家/连接同一时刻最多 **1** 个在途校验（`maxInFlightPerPlayer=1` 固定；连接与玩家一一对应，防顶号保证）。在途期间新的合法 AuthSubmit → `ERR_REQUEST_IN_FLIGHT(12)`，不消费 nonce、不重复占锁。
- 最小提交间隔 `minSubmitIntervalMs`（默认 750ms，热重载；0 = 关闭冷却）。从 `lastAcceptedAt`（上一次通过前置检查并占锁的时间）计时；冷却内 → `ERR_RATE_LIMITED(11)`，不消费 nonce。冷却与在途同时检查时，在途优先（12）。
- 有界异步池：解密/慢哈希/数据库写不得无界排队；饱和时按 `ERR_SERVER_BUSY(13)` 快速拒绝（不阻塞主线程、不丢已入队任务）；拒绝后客户端可用新 Challenge 重试。
- 客户端本地也应节流（禁用按钮/等待 retryAfterMs/等待新 Challenge）；但服务端不得依赖客户端节流。
- `remainingAttempts` 与失败计数更新只在主线程（阶段 C）原子进行；同一连接串行处理结果；不同连接并发由线程安全结构/主线程串行保证。
- 不把慢操作放在 `ServerTickEvent`/主线程同步执行；RSA 密钥生成、RSA/AES 加解密、BCrypt、JDBC 全部在工作线程；完成回调通过主线程调度器切回（Forge: `server.execute`；Fabric: `server.execute`；1.7.10: `MinecraftServer.getServer().func_152344_a`/`addScheduledTask` 对应 API 或自建主线程任务队列）。

### 6.12 协议不兼容自动降级（完整路径）

| 场景 | 客户端 | 服务端 | 结果 |
| --- | --- | --- | --- |
| 客户端无 Mod（原版/纯 Forge/Fabric 等） | 忽略 `unilogin:auth` 载荷 | 发 Challenge；无 ClientHello → 宽限后聊天指引 + 提醒；命令可用 | 聊天命令登录；不踢 |
| 客户端 Mod 协议版本 ≠ 服务端（服务端 v1，客户端 v2） | 收到 v1 Challenge 时发现版本不符 → 不发 Hello/AuthSubmit，本地提示一次，降级聊天（仍可 `/login` 等） | 若收到 v2 ClientHello/帧：发一次 `S2C_ERROR(30, serverProtocolVersion=1)`；立即标不兼容、发聊天指引并进入提醒；忽略后续应用帧；不踢 | 聊天命令登录；GUI 不弹出；无崩溃 |
| 客户端 v1 连未来 v2 服务端 | v1 客户端收到 v2 Challenge 发现版本不符 → 不发 Hello/AuthSubmit，本地提示一次并降级聊天 | v2 服务端不因无 Hello 踢人：宽限后发聊天指引（若收到 v1 C2S 帧可回 `S2C_ERROR(30, serverProtocolVersion=2)` 并忽略）；不降低安全要求 | 聊天命令登录；前向兼容由未来版本保证 |
| 同协议版本但消息畸形 | 丢弃/忽略、不崩；不发送非法提交 | 违规计数；8 次 Kick(31)+断开；畸形 AuthSubmit 回 18 并轮换 | 不崩溃；恶性对端被断开 |
| 同协议版本但 Forge 通道协商失败/未注册通道 | — | SimpleChannel 谓词接受一切；不因通道版本断开 | 应用层正常 |
| 客户端 Mod 存在但禁用/初始化失败 | 等同无 Mod | 无 Hello → 宽限聊天指引 | 聊天命令登录 |

降级后聊天指引/命令的行为与普通无 Mod 玩家完全一致（RUNTIME）；不得因降级而降低安全要求或放行未认证玩家。

---

## 7. 客户端状态机（可选客户端 Mod）

### 7.1 本地状态

`DISCONNECTED` →（进入 Play）`WAITING_CHALLENGE` →（收到兼容 Challenge）`CHALLENGE_READY`（已发送 ClientHello）→（收到 `MODE_STATE(GUI)` + `OPEN_GUI`）`GUI_OPEN`，或（`MODE_STATE(CHAT)`/冷却/指引）`CHAT_MODE`；`GUI_OPEN`/`CHAT_MODE` 均可经按钮/命令/服务端消息切换；提交时 `SUBMITTING`（pending requestId 非空；GUI 可保持打开但控件禁用/进度）；`AUTHENTICATED`（收到 OK authMethod 1..4 或认证后主动 OK）；`KICK_PENDING`（收到 KICK/准备断线）；`INCOMPATIBLE`（版本/协议不兼容，本地提示并降级聊天，保留普通游戏交互）。断线 → `DISCONNECTED` 并清理。

客户端维护：`challenge`（nonce、公钥、策略、defaultUiMode、下发时记录的 `challengeTtlDeadline`、`authDeadline` 本地估计）、`pendingRequestId`/`pendingAction`/`pendingSince`、`mode`、`helloSent`、`protocolCompatible`、`lastUiMode`（内存 + `client.json`）、未发送的 UI 输入（密码仅短暂存在于 GUI 控件/char[]，关闭/提交/成功后清零）。**不持久化任何密码/密钥/nonce 以外秘密**（nonce 也无需持久化；AES 密钥仅存在于一次提交调用栈并尽快清零）。

### 7.2 加入与 Challenge

1. 进入 Play（客户端连接完成/加入世界）：注册/确保已注册网络接收器；重置所有认证状态；`WAITING_CHALLENGE`。不发送任何 C2S 帧直到收到兼容 Challenge（避免对无 Mod 服务端/离线服产生无意义流量；若服务端未启用 UniLogin 则不会收到 Challenge，客户端保持静默，普通游戏不受影响）。
2. 收到 `wire`：校验首字节 discriminator ∈ S2C 集合（0x01–0x06）；剥离；校验 appFrame 公共头。`protocolVersion != 1` → `INCOMPATIBLE`（本地提示一次；不发送 Hello/AuthSubmit；不崩溃）；`magic/type/长度` 非法 → 忽略。
3. Challenge：
   - 已认证或 `KICK_PENDING` → 忽略（不重新进入未认证 GUI）。已发送 Hello 且未认证时收到新 Challenge（TTL 轮换/失败后轮换/重登）→ 更新 `challenge`；若存在 pending 请求：清除 pending 并恢复控件（旧请求的迟到结果按 requestId 不匹配忽略；但若旧结果先到则正常处理）；GUI 保持打开（若在 GUI 模式），刷新规则/倒计时；不重发 Hello。首次收到 Challenge → 保存并发送 ClientHello（一次）。
   - 校验 §3.1 全部字段；`defaultUiMode ∈ {1,2}`、`min ≤ max`、`min ≥ 6`、`max ≤ 128`、正则合法且不超过 256、RSA 公钥 2048 位、`challengeTtlSeconds ≥ 1`、`authTimeoutSeconds ≥ 1`、文本合法。失败 → 丢弃、保持 `WAITING_CHALLENGE`/`INCOMPATIBLE` 逻辑，不提交。
   - 发送 ClientHello：`locale` = 当前游戏语言归一化（`toLowerCase(Locale.ROOT).replace('-','_')`，可截断至 32 字节内合法 ASCII；如 `zh_cn`）；`preferredUiMode` = `lastUiMode` 缺省 → 0 AUTO，`"GUI"` → 1，`"CHAT"` → 2；`clientModVersion` = Mod 版本字符串（如 `1.0.0`）。`helloSent=true`。
4. 等待 `MODE_STATE`/`OPEN_GUI` 决定 UI；若服务端一直未响应，本地可在 `authTimeoutSeconds` 到达时禁用提交（并以断线为准）；不崩溃。

### 7.3 打开/关闭 GUI（客户端主线程）

- 仅在 `protocolCompatible && helloSent && 未认证 && challenge 有效 && mode == GUI` 时响应 `OPEN_GUI` 打开；使用服务端 `form`（LOGIN/REGISTER）与当前 Challenge 的策略/剩余次数/倒计时渲染。
- `MODE_STATE(guiOpen=0)` 或 `KICK` 或收到 `OK(authMethod 1..4)` 或断开 → 关闭 GUI、清空密码输入与 pending（OK 关闭后显示成功/交给服务端聊天反馈；GUI 也可短暂显示成功后关闭，但不得保留密码）。
- `Esc`、背包键或其它模组弹窗：未认证 GUI 为模态，Esc 不得关闭（按 RUNTIME 的 GUI 规则）；只允许用户点击"切换为聊天框命令登录"（→ §7.5）、"断开连接"（发送 vanilla 断开/关闭连接）、或服务端指令关闭。客户端应拦截会顶掉认证 GUI 的其他模组通知弹窗（范围按 RUNTIME/GUI 规范）。
- 客户端本地倒计时以 `authDeadline` 估计（收到 Challenge 时刻 + `authTimeoutSeconds`；收到新 Challenge/MODE_STATE/OPEN_GUI 时用新秒数校正）；归零时禁用提交并等待断线；不自行发送"超时"帧。
- 重新打开（聊天框 → GUI）：服务端 `MODE_STATE(GUI)` + `OPEN_GUI` 到达时在主线程打开（若已有 GUI 则切 form/保持）；客户端不自行凭本地状态弹 GUI（除非用户触发 ModeSwitch，由服务端回 OPEN_GUI）。

### 7.4 提交（客户端）

1. 用户点击登录/注册（或按 Enter）→ 从控件读取字符数组（不 trim；不转小写；不做 Unicode 归一化）。
2. 本地校验（仅 UX，不替代服务端）：
   - LOGIN：**不套用当前密码策略**（既有密码不因 `minLength`/`maxLength`/`whitelistRegex`/黑名单收紧而失效；服务端亦不做策略校验）；客户端仅要求密码非空且 UTF-8 字节数 ≤128（协议硬上限）；空/超长 → 内联本地提示并聚焦密码框，不发送网络请求；其余交由服务端哈希判定（失败展示 `ERR_INVALID_PASSWORD` 本地文案并清空密码框）。可展示规则提示但不得据此阻止登录提交。
   - REGISTER：上述 + 两次输入必须完全一致（否则本地 `ERR_CONFIRM_MISMATCH` 文案，不发送）；+ 可选的本地提示（等于用户名/弱口令提示，最终以服务端为准）。
   - 已存在 pending 或处于提交禁用期（`retryAfterMs` 未到 / 未收到新 Challenge）→ 不发送，按钮禁用并显示等待。
3. 构造提交：`requestId = 非零 SecureRandom u64`（若随机为 0 重取）；`K = SecureRandom 16B`；`iv = SecureRandom 12B`；明文（§3.9）；`AAD = label || requestId`；AES-GCM 加密得 `ciphertext||tag`；用当前 Challenge RSA 公钥 + 显式 OAEP 参数加密 `K` 得 256B；组 appFrame；`wire = [0x13] || appFrame`；发送。**在发送后立即（finally）清零本地明文 byte[]、密码 char[]/byte[]（密码控件在内存允许时尽早清零；提交失败需重输）。**
4. 置 `pendingRequestId=requestId`、`pendingAction=action`、`pendingSince=now`；禁用重复提交；显示进度/取消可保持 GUI 打开。
5. 响应等待：`AUTH_RESULT` 匹配 pending → 处理并清 pending；新 `CHALLENGE`（轮换）→ 清 pending（旧结果忽略），刷新；`KICK`/断线 → 清 pending；本地等待超过合理时间（如 15s，客户端内部常量）仍无响应 → 清除 pending、恢复控件并内联"网络超时/请重试"本地提示（不自动重发，避免重复）；若服务端仍在处理，重试可能收到 12/11，按规则等待。提交后处于 `CHAT_MODE` 的客户端不会显示 GUI（切换前已关闭）；迟到结果若为 OK 仍按 §7.6 处理（关闭任何残留 GUI、清空、标记已认证）。

### 7.5 收到结果（客户端）

- **匹配**：`requestId == pendingRequestId` 的 `AUTH_RESULT`；或 `requestId == 0 && action == 0 && code == 0 && authMethod ∈ {1..4}` 的主动 OK（任意未认证状态接受）。
- **OK（authMethod 1..4）**：清零密码/密钥/pending；关闭 GUI（若开）；`AUTHENTICATED`；清除 challenge（不再需要提交）；交给服务端聊天/成功提示；不自动重连；之后忽略 Challenge/OPEN_GUI（直到重连或 `/logout` 后服务端新 Challenge 使状态回到未认证——收到新的 Challenge 时若本地已 `AUTHENTICATED` 且未断线：应视为服务端已重锁（如 /logout/管理员重锁），按 §7.2 第 3 步重置为未认证并处理，但此情形通常伴随 `MODE_STATE REAUTH`；实现须以服务端挑战为权威重新进入未认证流程）。
- **OK（authMethod 0, action 2）**：注册成功但未自动登录：清空密码/pending；切到 LOGIN 表单；显示本地化的"注册成功，请登录"提示；保持未认证；等待服务端新 Challenge（`OPEN_GUI(LOGIN)`/`MODE_STATE` 可刷新）；不标记已认证；不关闭整个流程（GUI 切到 LOGIN 并重新启用提交，使用新 Challenge）。
- **错误（code ≠ 0）**：
  * 清空密码框（安全要求；注册表单两框都清空）与 pending；保持 GUI 打开（除非后续 KICK/断线/MODE_STATE 关闭）。
  * 内联显示本地化错误（按 ResultCode；RUNTIME/I18N 映射；例如 1 密码错误、2 未注册并切 REGISTER 表单、3 已注册并切 LOGIN 表单、4/5/6/7/8 策略错误、11 冷却、12 在途、14/15/16/17/18 协议/会话错误提示重新输入、21/22 注册受限、28/33 存储/内部错误稍后重试）。
  * 表单切换：`2 ERR_NOT_REGISTERED` → 切 REGISTER；`3 ERR_ALREADY_REGISTERED` → 切 LOGIN；`21/22` 保持/提示；其余保持当前 form。
  * 等待：`retryAfterMs > 0` 时按毫秒倒计时禁用提交（服务端冷却还在继续；并等待新 Challenge，若服务端轮换，新 Challenge 到达后才能提交；两者取晚）。
  * 若 `remainingAttempts == 0` 或 code ∈ {23,24,27,28,29,36,37} 且预期 KICK：禁用全部提交、保留 GUI 显示错误直到 KICK/断线（或收到 MODE_STATE 关闭）；不重试。`28/33` 非终止时按 ROT 等新 Challenge 可重试（依 RUNTIME 建议退避）。
  * code 20 `ERR_ALREADY_AUTHENTICATED`：视为已认证（关闭 GUI、清空、`AUTHENTICATED`）。
  * code 11/12 的 `retryAfterMs`：11 按给定毫秒禁用后可用**当前** Challenge 重试（服务端未消费 nonce）；12 等待在途结果/新 Challenge（通常无需用户操作，旧结果会到达；若长时间无结果，按 15s 超时恢复）。
- **S2C_ERROR**：按 §3.6；尤其 30 → 不兼容降级；20 → 已认证；18 且有 pending → 清 pending、1000ms 后可重试当前 Challenge；35 → 说明客户端时序/状态错误，忽略并保持。
- **S2C_KICK**：立即关闭 GUI、清空密码/密钥/pending，`KICK_PENDING`，不再发送任何 C2S（含 ModeSwitch/AuthSubmit），直到断开。vanilla disconnect 将显示服务端本地化文本。
- **S2C_MODE_STATE**：按 §3.2 更新；`guiOpen=0` 关闭 GUI（若存在）并清密码/pending；`mode=CHAT` 进入聊天模式；`mode=GUI, guiOpen=1` 等待/响应 `OPEN_GUI`。
- **S2C_OPEN_GUI**：按 §7.3。

### 7.6 按钮/按键、持久化与安全

- **切换为聊天框按钮**：GUI 内固定可见按钮；点击 → 本地立即关闭 GUI、清空密码/pending、置 `lastUiMode="CHAT"`（写入 `config/unilogin/client.json`，只含 `configVersion`/`lastUiMode`/`keybind`，无任何秘密）、发送 `C2S_MODE_SWITCH(2)`；随后按服务端 `MODE_STATE`/聊天指引。若发送失败（断线）则本地已关闭 GUI、不崩溃。
- **`/login gui`**：由玩家在聊天框输入或点击服务端消息中的可点击按钮触发（服务端命令处理），客户端 Mod 不拦截该命令；收到 `MODE_STATE(GUI)`+`OPEN_GUI` 时在主线程打开 GUI。建议客户端在观察到 `OPEN_GUI(reason=COMMAND)` 时将 `lastUiMode="GUI"` 持久化。
- **快捷键（可选，默认 `NONE`）**：仅未认证且兼容时响应；发送 `C2S_MODE_SWITCH(1)`；持久化 `lastUiMode="GUI"`（建议）；已认证/不兼容时忽略；不与整合包默认键冲突（默认不绑定）。
- **持久化**：`client.json` 仅 `configVersion`、`lastUiMode`（可选 `"GUI"|"CHAT"`）、`keybind`（默认 `"NONE"`）；不得保存密码、哈希、盐、nonce、临时密钥、服务器地址以外的认证信息、或任何会话令牌。建议在切换/确认后原子写文件。
- **日志/聊天**：客户端不得打印密码、AES 密钥、明文、nonce 之外的敏感内容（nonce/requestId 可调试级）；不得把 GUI 密码输入发送到聊天；不得在崩溃报告中包含密码。
- **线程**：网络回调在 Netty/客户端网络线程 → 仅解析/校验，把结果通过客户端主线程调度器（`Minecraft.getInstance().execute(...)` 或等价）交给主线程更新状态与 GUI；加解密可在小型有界异步任务或网络线程同步完成（耗时短），慢操作（无）不进主线程；不得在主线程做阻塞网络/睡眠。

---

## 8. 密码与身份校验（协议层规则，默认值权威见 RUNTIME.md）

### 8.1 密码策略

- **基础白名单**（不可放开，仅可收紧）：ASCII 字母 `A-Za-z`、数字 `0-9` 与符号 `_ . - ! @ # % ^ & * + = ?`，**共 75 个字符（52 字母 + 10 数字 + 13 符号）**；默认正则 `^[A-Za-z0-9_.\-!@#%^&*+=?]+$`（等价于全部 75 字符）。明确禁用：空白（空格、Tab、换行）、全部控制字符（`0x00–0x1F`、`0x7F`）、引号 `" ' \``、反斜杠 `\`、斜杠 `/`、`§`、括号/分隔符 `( ) [ ] { } < > | ; : , $ ~`、非 ASCII（中文/全角/Emoji/零宽/不可见 Unicode）等一切危险字符。`security.password.whitelistRegex` 仅允许进一步收紧：**生效规则 = 硬安全集 ∩ 正则**（正则可拒绝部分硬安全字符，但必须拒绝所有硬安全集外字符；75 个硬安全字符可选保留/剔除）；服务于 Challenge 的 `whitelistRegex` 必须是该生效正则；**不得**允许放宽到基础白名单之外（实现必须同时施加硬安全集与正则，不能只信配置）。
- **长度**：生效 `minPasswordLength`（默认 6，硬下限 6）、`maxPasswordLength`（默认 64，硬上限 128）；均按**字节数**计（合法密码为 ASCII，故等于字符数）；`min > max` 的配置非法（回退默认/启动报错，按 RUNTIME）。
- **不静默修改**：客户端与服务端均不得 `trim()`、不得去除/替换非法字符、不得归一化；非法直接拒绝并提示规则。
- **顺序（仅新密码：REGISTER、首次设密、改密/管理员设密）**（服务端阶段 B 第 11d 步；客户端本地对 REGISTER 同序提示）：长度（`< min` → 4；`> max` → 5）→ 字符集（不匹配生效白名单正则或含基础白名单外字符 → 6）→ 与用户名大小写不敏感相等且 `forbidUsername=true` → 7 → 弱密码黑名单命中 → 8。**LOGIN 完全不执行上述策略**：不校验长度、不校验白名单、不校验等用户名/弱密码，只按存储哈希验证密码；既有密码不因规则收紧而失效（策略校验失败码 4–8 只可能出现在 REGISTER/首次设密，或命令层改密/管理员设密；命令层错误以本地化反馈呈现）。
- **空密码**：`passwordLen=0` 对 LOGIN → 直接按哈希校验失败处理为 `ERR_INVALID_PASSWORD(1)`（计失败次数；不做策略码）；对 REGISTER → `ERR_PASSWORD_TOO_SHORT(4)`（不计失败）。不视为帧畸形（除非 UTF-8/长度字段非法）。
- **非 ASCII 密码**：仅 REGISTER/首次设密/改密：UTF-8 合法但字符不在白名单 → `ERR_PASSWORD_CHARSET(6)`（不是 `BAD_REQUEST`）；LOGIN 对合法 UTF-8 的非 ASCII 输入不做白名单校验，正常哈希比对（既有密码均为 ASCII，故通常即 `ERR_INVALID_PASSWORD(1)`）。若 UTF-8 非法 → `ERR_BAD_REQUEST(18)`。字节长度 >128 → 解密前 `ciphertextLen` 不自洽或明文长度超界 → `ERR_BAD_REQUEST(18)`。
- 密码校验失败计数、临时封禁、弱密码黑名单内容、BCrypt 参数与迁移见 RUNTIME.md/SCHEMA.md；协议只在结果中反映（§4）。

### 8.2 用户名与身份

- 连接身份：`1.7.10+` 使用服务端在该玩家进入 Play 时最终生效的 `GameProfile`（UUID + name；尊重 TrueUUID 等对 Login 阶段的改写）；`1.6.4` 使用规范化小写用户名。**不得**用 AuthSubmit 中的 username 字段选择账号，**不得**自行离线派生 UUID 覆盖连接身份。
- AuthSubmit 明文 `username`：仅用于一致性校验——与连接 `GameProfile.name` 按 ASCII 大小写不敏感相等（即 `a`–`z` 对 `A`–`Z` 视为相等；非 ASCII 字符逐字节比较；长度不同/字符不同 → `ERR_USERNAME_MISMATCH(10)`）。允许客户端以不同大小写回显连接名（如连接名 `Steve`、客户端存 `steve`）。
- 大小写冒充/规范化账号键、防顶号、正版/离线冲突判定、TrueUUID/启发式规则、API 身份查询：见 RUNTIME.md/SCHEMA.md/API.md。协议层不改变连接的生效身份。

---

## 9. 配置映射（协议相关键；完整默认值与范围权威见 RUNTIME.md）

| 键（`config/unilogin/config.json`） | 默认 | 协议用途 | 热重载 |
| --- | --- | --- | --- |
| `ui.defaultUiMode` | `"GUI"` | Challenge.`defaultUiMode`（`"GUI"`→1，`"CHAT"`→2）；`preferredUiMode=0 AUTO` 时采用 | 是（对新 Challenge/Hello 生效） |
| `protocol.challengeTtlMs` | `30000` | Challenge 有效 TTL；`challengeTtlSeconds=clamp(ceil(ms/1000),1,3600)`；`expiresAt=min(issueAt+ttl, authDeadline)`；到期轮换（§6.6） | 是（对新签发/轮换 Challenge 生效；已有 Challenge 的 `expiresAt` 不变） |
| `protocol.authTimeoutSeconds` | `60`（`1.7.10-Forge` 构建默认 `120`） | episode `authDeadline = start + s*1000`；Challenge.`authTimeoutSeconds` 为剩余秒数；到期 Kick(26) | 是（新 episode/新锁定时生效；已开始的 episode 保持原 deadline） |
| `protocol.noClientGraceTicks` | `40` | 发送首个 Challenge 后等待兼容 ClientHello 的 tick 宽限（默认 40 ticks ≈ 2s；按服务端 tick 计数）；到期降级聊天指引；纯 tick 调度禁止 sleep | 是（对下一次启动的宽限生效） |
| `protocol.minSubmitIntervalMs` | `750`（范围 0..10000） | 最小提交间隔；冷却中回 `ERR_RATE_LIMITED(11)` 与 `retryAfterMs`；0=关闭 | 是（按当前值判定；已发结果中的 retryAfterMs 不受影响） |
| `protocol.maxInboundMessageBytes` | `4096` | 服务端入站帧长度上限（与协议硬上限 4096 取较小值）；超限拒绝 | 是 |
| `protocol.maxUsernameBytes` | `48` | 协议明文 username 字段/校验的 UTF-8 字节上限（§3.9）；MC 玩家名实际 ≤16 字符 | 是（但入库 max 不高于 48；建议仅在该值内收紧） |
| `protocol.guiReopenCooldownMs` | `1000` | 两次 `OPEN_GUI`（及 `/login gui`/ModeSwitch(GUI) 重开）之间的最小间隔；冷却内不弹窗 | 是 |
| `protocol.chatReminderIntervalSeconds` | `10` | 聊天模式下指引提醒间隔（首次立即）；**0 = 仅禁用重复提醒**（首次聊天指引与 GUI→CHAT 切换后的 `guide.chatMode` 始终立即发送；勘误 E-003，见 CONTRACT §12 / RUNTIME §2.2） | 是（下一次提醒起） |
| `auth.maxFailuresPerConnection` | `3` | episode 初始 `remainingAttempts`；每次 `ERR_INVALID_PASSWORD` 递减；到 0 后 Kick(25)（或封禁码） | 是（新 episode 生效；当前剩余不回溯补满） |
| `protocol.maxInFlightPerPlayer` | 固定 `1`（不是可配项；若配置出现非法值回退 1） | 单槽在途锁；不超过 1 | — |
| `security.password.minLength` / `maxLength` | `6` / `64`（max 可配到 128；min 不得 <6） | Challenge.`minPasswordLength`/`maxPasswordLength`；仅新密码（REGISTER/首次设密/改密/管理员设密）按 §8.1 校验；LOGIN 不套策略（只做哈希比对）；策略变化对新密码/新提交生效 | 是 |
| `security.password.whitelistRegex` | `^[A-Za-z0-9_.\-!@#%^&*+=?]+$` | Challenge.`whitelistRegex`；仅可收紧 | 是 |
| `security.password.forbidUsername` / `weakPasswordBlacklist` | `true` / 内置黑名单 | REGISTER 的 7/8 判定；不在 Challenge 中单独传，客户端仅提示/以服务端为准 | 是 |
| `registration.allowRegistration` / `maxAccountsPerIp` / `ipWhitelist` | `true` / `3`（0 不限）/ `[]` | 21/22 判定与 `OPEN_GUI.form`；IP 上限/白名单按 RUNTIME | 是 |
| `registration.autoLoginOnRegister` | `true` | REGISTER 成功的 OK `authMethod=1`（true）或 `0`（false，随后 ROT+OPEN_GUI(LOGIN)） | 是（对后续注册生效） |
| `bans.account.enabled/threshold/windowSeconds/banSeconds`、`bans.ip.*` | 账号开/5/600/900；IP 关/10/600/900 | 触发 23/24 与 `banRemainingMs`；计数规则按 RUNTIME | 是（RUNTIME 定义生效边界） |
| `premium.policy`、`conflictPolicy` 等 | 见 RUNTIME | 影响是否进入认证 episode、`authMethod`（PREMIUM_AUTO=2）与 27 ERR_IDENTITY_CONFLICT | 是（RUNTIME） |

- 线格式、字段、枚举、默认密码学参数（RSA 位长/OAEP/AES-GCM/AAD/nonce 长度/tag）**不可配置**，由 `protocolVersion=1` 固定；任何配置项都不得改变其字节布局。上表之外的 `security.hash.*`（BCrypt cost 等）、审计、命令别名、GUI 主题等不改变协议线缆（仅影响结果码/文本/界面）。

---

## 10. 版本兼容、演进与跨版本注意

1. **protocolVersion=1 冻结**：线缆布局、消息类型号、字段顺序/宽度、ResultCode 数值、AAD 构造、加密参数、nonce 规则。任何不兼容改动 → `protocolVersion=2`（新分支/新契约修订），不得在 v1 上静默修改。
2. **前向规则**：接收方必须容忍并忽略未知 S2C 消息体、未知 ResultCode（不改变状态）、未注册 discriminator（传输层丢弃，§2.6）；不得因未知信息崩溃或断开合规连接（除应用层违规达到阈值）。新增可选字段/新消息类型只能出现在新协议版本。
3. **跨 MC 版本**：同 MC 版本的三个加载器必须字节一致、可互通；跨 MC 版本不承诺线缆互通（不同 MC 客户端/服务端本身也不能互连）。Schema 与 API 版本跨版本沿用规则见 CONTRACT/SCHEMA/API。
4. **1.6.4 差异**：通道 `unilogin`；无 UUID（身份为规范化小写用户名；`AuthResult`/事件无 UUID 字段；API 以离线派生/用户名查询，见 API.md）；无现代事件/Netty；协议 appFrame 与 AAD 标签保持一致，便于复用测试向量。1.7.10+ 不得使用 `unilogin` 旧通道。
5. **1.13+**：Brigadier 命令解析使用 `greedyString()` 接收密码（避免安全符号被解析器拒绝）；不影响线缆。`1.19+` 聊天签名/安全聊天处理只影响命令与保护模块（RUNTIME），协议层不碰 vanilla 聊天包。
6. **1.20.2+ 未来版本**：NeoForge 新网络 API、Configuration 阶段、1.20.5+ 数据组件/新 CustomPayload codec 等只影响适配层；必须输出同一 `wire` 字节；协议发送仍限 Play 阶段；若必须改变封装 → 递增 `protocolVersion` 并在 CONTRACT 记录。

---

## 11. 平台与实现注意事项

1. **Java 8–26 JCA**：只用标准 JCA（`RSA/ECB/OAEPPadding` + 显式 `OAEPParameterSpec`；`AES/GCM/NoPadding`；`SecureRandom`；`MessageDigest`）；`MGF1ParameterSpec.SHA256` 与 `GCMParameterSpec` 自 Java 8 可用；不依赖 `sun.misc.*`、不依赖无限强度策略（AES-128）、不使用 Java 11+ 算法（X25519/ChaCha20）。RSA 密钥生成/加解密在 JDK 8 上较慢，必须异步并限制并发（有界池），避免 join 洪峰阻塞主线程；可缓存/预生成或按需生成，但不得跨连接复用。
2. **1.20.1 Forge/NeoForge**：`SimpleChannel` 约定见 §2.3.1（无固定 direction；9 条注册；谓词接受一切含 ABSENT；encoder 只写 appFrame；decoder 只读 appFrame；未注册 index 由 Forge 丢弃）。发送时如遇跨加载器对端未在 Forge 通道注册表，回退 raw vanilla CustomPayload（字节相同）。`NetworkRegistry.newSimpleChannel` 的通道版本字符串 `"1"`；不要用 Forge 通道版本不匹配机制做协议降级。
3. **1.20.1 Fabric**：显式 discriminator；1 MiB 上限；`Identifier` 通道名；客户端/服务端 receiver 在初始化阶段注册；`ServerPlayNetworking.send` 可在服务端主线程调用；解析/回包遵循 Fabric 线程规则（网络线程 → `server.execute`/client `execute`）。Fabric API 版本与依赖见 scout-modern 报告与分支 `docs/VERIFICATION.md`。
4. **1.7.10-Forge**：通道 `unilogin:auth`（13 B ≤ 20 B）；`FMLProxyPacket`/`FMLEventChannel` 或 `SimpleNetworkWrapper`；载荷上限 32767 B（本协议远小于）；Java 8 字节码目标但允许运行在 Java 17/21/25（GTNH 现代栈）：不得调用高版本 JDK 移除/封装的内部 API，不依赖 `sun.misc.Unsafe`（或仅经允许的兼容封装；优先零依赖）；`ByteBuf` 读取要复制并释放；`FMLProxyPacket` 不跨线程持有；所有计时用 tick 调度（`ServerTickEvent`/`PlayerTickEvent` 等），禁止 `Thread.sleep`；GTNH 加载慢：客户端 GUI/握手宽限与超时默认已放宽（见 RUNTIME），服务端在玩家尚未就绪时不得误踢；`FakePlayer`/非玩家豁免由保护模块处理（不影响协议）。
5. **1.6.4**：通道 `unilogin`；`Packet250CustomPayload`/`IPacketHandler`；`Packet250CustomPayload.data` 长度受 short 限制（≤32767）；无 UUID；仅后续批次。APIs 不混用 `unilogin:auth`。
6. **通用**：所有收发都在对应主线程/网络线程规则内；不得在 Netty IO 线程做 JDBC/BCrypt；异常捕获不得泄露秘密；不要用 `String` 长时间保存密码（用 `char[]`/`byte[]`，用后清零）；UTF-8 编解码显式 `StandardCharsets.UTF_8`（1.6.4/1.7.10 可用）；大端读写用 `ByteBuffer`（`BIG_ENDIAN` 默认）或位移手写；`ByteBuf` 字节序默认大端；无符号 u64 比较用 `Long.compareUnsigned`（Java 8+）或手写。

---

## 12. 测试向量与一致性测试

### 12.1 向量文件

- 权威文件：[`docs/contracts/protocol-vectors.json`](protocol-vectors.json)（机器可读、UTF-8、无注释；字段含 `appFrameLen` 与 `wireLen` 两个长度口径、`appFrameHex` 与 `wireHex`、`decoded` 字段、加密 KAT 与负向用例）。
- 所有分支（1.7.10-Forge、1.20.1-Forge/Fabric/NeoForge 及后续版本）必须把该文件（或其分支基线副本）用于自动化测试：
  1. **编码测试**：按 `decoded` 构造 appFrame → 断言 `appFrameHex` 与 `wireHex` 逐字节一致（Forge/NeoForge 在注册层/编码器层验证 appFrame；Fabric/1.7.10/1.6.4 验证 wire 首字节 discriminator）。解码测试反之，并断言 `appFrameLen`/`wireLen`。
  2. **加密 KAT**（用测试密钥，仅测试）：`RSA-OAEP` 用 `rsa.oaepCiphertextHex` + 测试私钥 + 显式 `OAEPParameterSpec` 解出 `aesKeyHex`；只换默认 MGF1-SHA1 参数必须失败；AES-GCM 用 `crypto.aesGcm.kat` 的 key/IV/AAD/明文加密，断言 `ciphertextAndTagHex` 逐字节相等；解密回明文；篡改 AAD（如改 requestId）、密文、tag 或 IV 必须失败（`AEADBadTagException`）；错误密码/长度等负向用例按说明断言错误码。
  3. **AuthSubmit 全帧**：`vectors[auth_submit_login]` 的 `wireHex` 必须与 KAT 完全一致（本文件与 architect 独立结果一致，见 §12.3）；解密该帧（测试私钥 → AES key → GCM）得明文 `plaintextHex`，字段解析为 `TestUser` / `TestPass_123!@#`。
  4. **跨加载器**：`1.20.1-Forge`、`1.20.1-NeoForge` 的 `SimpleChannel` 注册层编解码结果与 `1.20.1-Fabric` 的 CustomPayload 数据逐字节一致（`wireHex`）；三端可互相解析。1.7.10 至少通过同套向量（wire 字节）。
- 测试向量为**协议固定数据**；不得为了让实现通过而篡改向量。若认为向量有误，按 CONTRACT §9 报 lead；修正须同步所有分支与版本说明。
- 测试密钥（RSA 私钥）仅用于向量验证，**绝不可**用于生产/真实服务器；生产每次运行生成新密钥。向量文件不包含任何真实玩家凭据；示例密码/用户名均为公开测试值。

### 12.2 向量清单（名称与内容）

| 名称 | 方向/类型 | 说明 |
| --- | --- | --- |
| `s2c_auth_challenge` | S2C 0x01 | nonce=`00112233445566778899aabbccddeeff`；测试 RSA 公钥（294 B）；defaultUiMode=1；challengeTtlSeconds=30；authTimeoutSeconds=60；remainingAttempts=3；min=6；max=64；默认白名单正则；title=`UniLogin`；welcome=`Welcome to UniLogin!` |
| `s2c_mode_state` | S2C 0x02 | mode=GUI(1), guiOpen=1, reason=CLIENT_HELLO(1), remainingAuthTimeoutSeconds=59 |
| `s2c_open_gui` | S2C 0x03 | form=LOGIN(1), remainingAuthTimeoutSeconds=59, reason=INITIAL(0) |
| `s2c_auth_result_ok` | S2C 0x04 | action=LOGIN(1), requestId=`1122334455667788`, code=0, remainingAttempts=0xFF, retryAfterMs=0, banRemainingMs=0, authMethod=PASSWORD(1) |
| `s2c_auth_result_invalid_password` | S2C 0x04 | action=1, same requestId, code=1, remainingAttempts=2, retryAfterMs=250, banRemainingMs=0, authMethod=0 |
| `s2c_auth_result_rate_limited` | S2C 0x04 | action=0, requestId=`1122334455667788`, code=11, remainingAttempts=3, retryAfterMs=500, banRemainingMs=0, authMethod=0 |
| `s2c_auth_result_account_banned` | S2C 0x04 | action=1, same requestId, code=23, remainingAttempts=0, retryAfterMs=0, banRemainingMs=900000, authMethod=0 |
| `s2c_auth_result_register_ok_login_required` | S2C 0x04 | action=REGISTER(2), requestId=`1122334455667788`, code=0, remainingAttempts=0xFF, retryAfterMs=0, banRemainingMs=0, authMethod=0（仅建档，autoLoginOnRegister=false） |
| `s2c_kick_too_many_attempts` | S2C 0x05 | reason=25, banRemainingMs=0 |
| `s2c_kick_account_banned` | S2C 0x05 | reason=23, banRemainingMs=900000 |
| `s2c_error_protocol_version` | S2C 0x06 | code=30, serverProtocolVersion=1, retryAfterMs=0 |
| `s2c_error_unsupported_message` | S2C 0x06 | code=34, serverProtocolVersion=1, retryAfterMs=0（Fabric/legacy 可选响应示例） |
| `s2c_error_invalid_state` | S2C 0x06 | code=35 ERR_INVALID_STATE, serverProtocolVersion=1, retryAfterMs=0（示例：未完成 ClientHello 即发 AuthSubmit/ModeSwitch、已认证后发越权消息） |
| `c2s_client_hello` | C2S 0x11 | locale=`zh_cn`, preferredUiMode=0(AUTO), clientModVersion=`1.0.0` |
| `c2s_mode_switch_chat` | C2S 0x12 | requestedMode=CHAT(2) |
| `c2s_auth_submit_login` | C2S 0x13 | KAT 全帧：requestId=`1122334455667788`, RSA-OAEP 密文 256 B, IV=`a0a1…aaab`, ciphertextLen=67, 密文||tag=`aa971a…a2c5`；wire 355 B |

负向/性质向量（JSON `negativeVectors` 与 `crypto.*.notes`）：AAD 不匹配（改 requestId）、密文/tag/IV 篡改必须 `AEADBadTagException`；默认 MGF1-SHA1 解 RSA 向量必须失败；RSA 密文改 1 字节必须失败；`ciphertextLen` 与明文长度不匹配 → `ERR_BAD_REQUEST`；`rsaCiphertextLen != 256` → `ERR_BAD_REQUEST`；`nonce` 已消费重放 → `ERR_NONCE_REPLAYED`；过期 nonce → `ERR_NONCE_EXPIRED`；未知 nonce → `ERR_NONCE_INVALID`（状态机行为类测试由各分支单测覆盖，向量文件给出分类示例）。

### 12.3 主向量 KAT（AuthSubmit LOGIN）

来源：architect 生成并在 JDK 8u503 / 11 / 17 / 21 / 25 / 26 上实跑验证；本文件作者（contract-protocol）使用独立 JDK JCA 程序复核并据此生成 `protocol-vectors.json`（详见文件内 `verification` 字段）。

- 测试 RSA-2048 公钥 SPKI base64（294 B）：

```text
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA0s/fxLHDvB9FT5vMqJkdlVEEzDXQTe9NX5Vkl0yodJG1RvZQtI2KvLuzCaBPoaMpGpTP0KpT3OIAVulsqjdFz3fl0jxJENX4lhMMl6lA94zFyAeklLn/nyyyEWVWZIHgRgAgxNUPfBSCVn64/7JrYqSvLLvvF4XPQnRy+4CUHPJZUlecHvfIAS6pYWgyJV3mvr3j4ufAbEFoJjOeuc7e9ZeGQrlgPeTaV3Xf0oDOWOhqm7lYFzBfj70RhGZEdZd62wHfA4DL/nvD5c3xkvQyClPcAoIztWyoxhFRg7JO0OqhSTAEgmlHKQCPFTGsbnT3Y7Aos/oUxFVvm3lXdJa0MQIDAQAB
```

  （测试私钥 PKCS#8 在 `protocol-vectors.json` 的 `crypto.rsa.testOnlyPrivateKeyPkcs8Base64`，仅测试用。）
- `nonce` = `00112233445566778899aabbccddeeff`
- `requestId` = `1122334455667788`（u64be；非零）
- `action` = `01`（LOGIN）；`username` = `TestUser`（`08` + `5465737455736572`）；`password` = `TestPass_123!@#`（`000f` + `54657374506173735f313233214023`）
- 明文（51 B）= `00112233445566778899aabbccddeeff112233445566778801085465737455736572000f54657374506173735f313233214023`
- AAD（24 B）= `756e696c6f67696e3a617574683a76311122334455667788`
- AES-128 key（16 B）= `000102030405060708090a0b0c0d0e0f`；IV（12 B）= `a0a1a2a3a4a5a6a7a8a9aaab`
- AES-128-GCM 密文‖tag（67 B）= `aa971a883adc557d02e11fbb8acf5e9f42cc104cd6714a27241825fe31f9dadbffd1453e5b8f9f192fbf91b7f0ea3be39d146ff5d3dc7f2f67890a08678160ead4a2c5`
- RSA-OAEP 密文（256 B，对 AES key 加密，显式 MGF1-SHA-256）=

```text
a400197e99fda9e5c83feec135bf5fa0801ae2306b14c32e62435626d2615a496134464a7395d0e52d4c7a75460da0deebfea4d167fbf73906396761620e4762b672fe957d64a17633103b378831530e97524030a278a3333a3d69ad842a8f6670e59040396b2e3fd80865f55c476cee69f8fb2b95254a24fb5d9cdeee492bb8f37fce92a46b1818836e46d2e486974cf2e19c5051de53cc1e69975aef42bc924f11f46f847b0da3e80d2b6c9d276a2a6d0160ebb3d37335db1ca65e43cfadeb217807fdc5a921ecb4045364ca8db0ff1cf46d6d11c307a544a5e8c972f13a10719344ed1d494191b8e6e6bd0e6cbf9e2712a135a490bc88ab8da052a94c6b4a
```

- 完整 AuthSubmit wire（355 B，`0x13 || appFrame`）——同时即 `c2s_auth_submit_login` 向量：

```text
13554c474e00011311223344556677880100a400197e99fda9e5c83feec135bf5fa0801ae2306b14c32e62435626d2615a496134464a7395d0e52d4c7a75460da0deebfea4d167fbf73906396761620e4762b672fe957d64a17633103b378831530e97524030a278a3333a3d69ad842a8f6670e59040396b2e3fd80865f55c476cee69f8fb2b95254a24fb5d9cdeee492bb8f37fce92a46b1818836e46d2e486974cf2e19c5051de53cc1e69975aef42bc924f11f46f847b0da3e80d2b6c9d276a2a6d0160ebb3d37335db1ca65e43cfadeb217807fdc5a921ecb4045364ca8db0ff1cf46d6d11c307a544a5e8c972f13a10719344ed1d494191b8e6e6bd0e6cbf9e2712a135a490bc88ab8da052a94c6b4aa0a1a2a3a4a5a6a7a8a9aaab0043aa971a883adc557d02e11fbb8acf5e9f42cc104cd6714a27241825fe31f9dadbffd1453e5b8f9f192fbf91b7f0ea3be39d146ff5d3dc7f2f67890a08678160ead4a2c5
```

  - 字段复核：`13`(discriminator/type) `554c474e`(magic) `0001`(ver) `13`(type) `1122334455667788`(requestId) `0100`(rsaCiphertextLen=256) `a400…c6b4a`(256 B RSA ct) `a0a1a2a3a4a5a6a7a8a9aaab`(IV) `0043`(ciphertextLen=67) `aa97…a2c5`(67 B ct‖tag)。`appFrameLen = 354`，`wireLen = 355`。
- 兼容性实测（architect）：上述 RSA 密文在 JDK 8u503/11/17/21/25/26 上用测试私钥 + 显式 OAEP 解出 key；AES-GCM 在 6 个 JDK 上加解密结果一致；默认 MGF1-SHA1 失败；改 AAD/密文抛 `AEADBadTagException`。
- BCrypt-SHA256 哈希 KAT（`TestPass_123!@#` → `$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.`，前缀/预哈希格式）由 architect 在 jBCrypt/Spring Security/at.favre 三库交叉验证，归属 RUNTIME.md / SCHEMA.md 的密码存储章节；本协议只传输原始密码（在加密明文内），不在线缆中传哈希。

### 12.4 必测一致性用例（各分支 `docs/VERIFICATION.md` 留证）

1. 所有 `wireHex` 编解码往返一致；Forge/NeoForge 注册层 `appFrame` 与 Fabric/1.7.10 `wire` 对应一致；`appFrameLen`/`wireLen` 双口径断言。
2. KAT 解密重加密、负向（AAD/密文/tag/IV/默认 MGF1/错误 RSA 位长/超长/截断/尾随字节）。
3. 状态机：在途锁（并发/重放）、冷却（750ms）、nonce 重放/过期/未知、失败轮换、AuthResult 各分支、TTL 主动轮换、认证超时 Kick(26)、无客户端宽限降级、协议版本不兼容降级、`/login gui` 重开与冷却、按钮切聊天、登录成功主动 OK、REGISTER autoLogin 两态、`/logout` 重锁。
4. 三加载器互连：Forge/NeoForge/Fabric 两两组合（服务端+客户端）完成握手、GUI 打开、AuthSubmit 登录成功、共享 SQLite 账号；字节抓包/日志证据。
5. 安全：日志/控制台/审计无密码/密钥明文；客户端 `client.json` 无秘密；异步不阻塞主 tick；内存清理（可测部分）。

---

## 13. 设计取舍、参考与未决风险

### 13.1 关键取舍

| 决策 | 选择 | 理由与放弃的替代 |
| --- | --- | --- |
| 线上封套 | `wire = 1 B discriminator(=messageType) || appFrame`；Forge/NeoForge 每消息类型独立 `registerMessage(id=messageType)`；Fabric 等显式写同一字节 | Forge/NeoForge 1.20.1 `IndexedMessageCodec` 自动写 1 字节 index，Fabric 无隐式前缀；让三端线上字节完全一致、无需转码。放弃"固定 0x00 单 id"（可少注册几条，但所有消息共用 index，类型只能在 appFrame 判定，且要求所有加载器都用自定义封装；每类型独立 id 更符合任务书"每方向 discriminator ID→消息映射"且 Forge 原生即可表达多消息）；放弃 VarInt/长度前缀/NBT/JSON（跨版本、解析攻击面与确定性差） |
| 消息头 | 固定 7 B：`magic(4) + protocolVersion u16 + messageType u8` | 魔数防误路由/扫描；版本在包头使不兼容可在不解析字段时降级；type 与 discriminator 双重校验防注册错位 |
| 通道版本 | Forge 通道版本谓词接受一切（含 ABSENT），应用层判断 `protocolVersion` | 协议不兼容要"自动降级聊天"，不能由 Forge 通道握手直接断开；同时兼容无 Mod/异构对端 |
| 加密 | RSA-2048 OAEP-SHA-256(MGF1-SHA-256) 包裹随机 AES-128 key + AES-128-GCM；显式 OAEPParameterSpec；AES-128 而非 AES-256 | 仅用 Java 8–26 稳定 JCA；避开默认 `OAEPWithSHA-256AndMGF1Padding` 的 MGF1-SHA1 陷阱；AES-128 避开旧 Java 8 无限强度策略问题；避免 X25519（Java 11+）与自研密码学。AES-GCM 同时提供机密性/完整性；AAD 绑定 requestId 防置换 |
| 挑战/密钥生命周期 | 每连接 episode 一对临时 RSA-2048 密钥；每 Challenge 新 16 B nonce；ledger 记录 consumed/expiresAt；主动 TTL 轮换 | 每次提交都重新 RSA keygen 成本高（尤其 1.7.10/GTNH 多玩家/慢机）；同 episode 复用密钥 + 每挑战新 nonce 仍防重放/重放分类确定；nonce 一次性原子消费 + in-flight 单槽确保不会双花。放弃"每次 Challenge 换密钥对"：会让旧密文重放只能表现为 DECRYPT_FAILED，且增加密钥生成压力 |
| nonce 校验顺序 | 已消费→`REPLAYED`；已过期→`EXPIRED`；未知→`INVALID`；重放不轮换当前 Challenge | 明确可测；防止攻击者重放旧密文使正常玩家的当前 Challenge 被作废（DoS） |
| 明文结构 | 定宽字段 + u8/u16 长度；`nonce+requestId+action+username+password`；requestId 同时在 clear/明文/AAD | 满足任务书；将外层 requestId 认证绑定；避免 NBT 炸弹；无 padding 歧义 |
| 在途/限流 | 每玩家单槽；最小间隔默认 750ms；冷却/在途在解密前拒绝且不消费 nonce；饱和返回 `ERR_SERVER_BUSY` | 防并发重入与慢哈希 DoS；不因正常退避/重试而烧掉 nonce；异步有界队列拒绝避免主线程阻塞 |
| AuthResult | 单枚举 0–37；统一 `code/remainingAttempts/retryAfterMs/banRemainingMs/authMethod`；主动 OK 用 requestId=0 | 客户端可内联呈现/倒计时/禁用提交；服务端主动成功（聊天命令/正版/IP 会话/强放行）可关闭 GUI；不泄露哈希/盐/账号存在细节之外的必要结果 |
| 成功/重锁 | AuthSubmit OK 或主动 OK 关闭 GUI；REGISTER 未自动登录用 `OK+authMethod=0`；`/logout` 新 episode + 新 Challenge + 重新打开/指引 | 覆盖 `registration.autoLoginOnRegister` 与 `/logout` 语义且客户端可区分状态 |
| 无客户端降级 | 始终先发 Challenge；宽限（tick）后聊天指引 + 周期提醒；晚到 Hello 仍接受；版本不兼容发 ERROR(30) 后聊天降级，不踢 | 原版/整合包零门槛；慢加载（GTNH）不误伤；不把传输层失败变成断开 |
| 聊天命令 vs GUI | 命令路径服务端渲染本地化聊天文本（含可点击 `/login gui` 按钮，1.7.10+）；GUI 路径客户端按 i18n 键渲染并可切回聊天 | 参考 AuthMe 的纯服务端体验 + ForgeAuth 的双端 GUI；新增显式"切换为聊天框"按钮与 `/login gui` 合法状态；细节见 RUNTIME/I18N_KEYS |

### 13.2 参考来源与许可证（仅借鉴行为/架构，不复制代码）

- **AuthMeReloaded**（GPL-3.0）：未登录聊天命令流程（`/login`、`/register`、`/changepassword`、`/logout`、`/unregister`）、认证超时/失败上限踢出、按账号/IP 的临时封禁与解封、命令白名单/聊天拦截思路、1.19+ 安全聊天注意。GPL 代码**不得**复制进 MITNC-1.0 项目；仅参考公开行为并独立实现。
- **ForgeAuth**（Apache-2.0）：双端安装时弹出登录/注册 GUI、无客户端时回退聊天提示的形态；本项目 GUI 采用自研实现（模态、切换按钮、内联错误、倒计时等）。即使 Apache-2.0 兼容，也不逐字复制源码/资源。
- **nLogin**（开源）与 **LibreLogin**（MPL-2.0）：多加载器/代理场景的会话免密、Fail-Closed、数据库/线程池思路；MPL 文件级 copyleft 需注意，不复制代码。
- **LoginSecurity**（Apache-2.0）：会话与超时/命令交互参考。
- **TrueUUID**（LGPL-3.0）：仅通过公开 API/行为兼容其正版验证结果与最终 `GameProfile`，不修改/不复制其代码、不干预其 Login 阶段握手；1.7.10 上游若无构建则仅提供 SPI 默认拒绝与文档说明。
- 详细来源/结论以 `mod-researcher` 报告与各分支 `docs/VERIFICATION.md` 为准。

### 13.3 未决风险与验证缺口（须在首批实现中关闭）

1. **Forge/NeoForge ↔ Fabric 跨加载器发送路径**：`SimpleChannel.send` 是否会在对端未参与 Forge 通道握手时静默丢弃/拒绝，尚未实机验证；§2.3.1 已要求回退 raw vanilla `CustomPayload`（同一 wire 字节）。首批 `1.20.1-*` 必须给出两两互连的实际日志/抓包证据；若发现 Forge 客户端无法接收 Fabric 服务端的原始 CustomPayload，需回报 lead 并按契约修订（不改本协议字节，只改适配层发送/接收路径）。
2. **1.7.10 线上载荷复核**：`FMLEventChannel`/`SimpleNetworkWrapper` 是否严格产生 `wire = discriminator || appFrame`（无额外前缀）；以 `scout-legacy` 报告与 1.7.10 实测为准；若 `SimpleNetworkWrapper` 与预期不同，使用 `FMLEventChannel`/`FMLProxyPacket` 原始载荷路径。
3. **Fabric API 1.20.1 具体方法签名/版本**：以 `scout-modern` 锁定版本与分支编译结果为准；协议字节不变。
4. **1.7.10 Java 17/21/25 + GTNH 现代栈**：JCA 可用性已由 KAT 跨 JDK 验证，但 Forge 网络/线程/事件在 lwjgl3ify/UniMixins 下的行为需实机验证（由 `scout-legacy`/1.7.10 分支负责）。
5. **1.6.4 与后续版本**：协议框架预留，未实机验证；后续分支实现时复用本向量文件并补充自身证据。
6. **主动 MITM**：不在 v1 防护范围（§5.8），文档/README 不得夸大；需要时用外层 TLS/可信网络。
7. **测试密钥**：`protocol-vectors.json` 的 RSA 私钥为公开测试材料，任何生产构建/运行不得加载或默认使用；建议测试代码与生产代码物理分离。

---

## 14. 附录：速查

### 14.1 常见帧长度（appFrameLen / wireLen）

| 消息 | appFrameLen | wireLen |
| --- | --- | --- |
| `S2C_AUTH_CHALLENGE` | `39 + L_pub + L_regex + L_title + L_welcome`（最大 1447） | `+1`（最大 1448） |
| `S2C_MODE_STATE` | 12 | 13 |
| `S2C_OPEN_GUI` | 11 | 12 |
| `S2C_AUTH_RESULT` | 32 | 33 |
| `S2C_KICK` | 17 | 18 |
| `S2C_ERROR` | 15 | 16 |
| `C2S_CLIENT_HELLO` | `10 + L_locale + L_ver`（13..74） | 14..75 |
| `C2S_MODE_SWITCH` | 8 | 9 |
| `C2S_AUTH_SUBMIT` | `287 + L_ct`（332..507） | 333..508 |

### 14.2 关键十六进制速查

- Magic：`55 4C 47 4E`
- 通道 `unilogin:auth` ASCII hex：`75 6E 69 6C 6F 67 69 6E 3A 61 75 74 68`（13 B）；`unilogin`：`75 6E 69 6C 6F 67 69 6E`（8 B）
- AAD 标签 `unilogin:auth:v1`：`75 6E 69 6C 6F 67 69 6E 3A 61 75 74 68 3A 76 31`
- 默认白名单正则 ASCII：`5E 5B 41 2D 5A 61 2D 7A 30 2D 39 5F 2E 5C 2D 21 40 23 25 5E 26 2A 2B 3D 3F 5D 2B 24`（`^[A-Za-z0-9_.\-!@#%^&*+=?]+$`）
- 常用 ResultCode：`0` OK、`1` ERR_INVALID_PASSWORD、`11` ERR_RATE_LIMITED、`12` ERR_REQUEST_IN_FLIGHT、`14/15/16` NONCE_INVALID/EXPIRED/REPLAYED、`17` DECRYPT_FAILED、`18` BAD_REQUEST、`20` ALREADY_AUTHENTICATED、`23/24` ACCOUNT/IP_TEMP_BANNED、`25` TOO_MANY_ATTEMPTS、`26` IDLE_TIMEOUT、`30` PROTOCOL_VERSION、`31` PROTOCOL_VIOLATION（完整表见 §4）。

### 14.3 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| Protocol 1 / 初版定稿 | 2026-12-23 | 统一封套 `wire = discriminator(messageType) || appFrame(7B 头+字段)`；9 条消息；ResultCode 0–37；RSA-2048 OAEP-SHA-256(MGF1-SHA-256) + AES-128-GCM；AAD=`unilogin:auth:v1`‖requestId；nonce 一次性原子消费/ledger/主动 TTL 轮换/超时；服务端/客户端状态机与降级；`protocol-vectors.json` KAT（architect 跨 6 JDK 实测 + 作者独立复核） |
| Protocol 1 / 勘误 1 | 2026-12-23 | 仅文档勘误、线缆字节与向量数据不变：AuthSubmit 明文长度公式改为 `28 + L_user + L_pw`；`AR` 允许集改为 `{0..8,10..24,27..29,33,36,37}`（25/26 仅 KICK）。依据 verifier 独立 JCA 审计（516 PASS，2 个文档矛盾）；`protocol-vectors.json` 元数据同步。 |
| Protocol 1 / 勘误 2 | 2026-12-23 | 仅澄清：`protocol.chatReminderIntervalSeconds=0` 仅禁用**重复**提醒，首次聊天指引与 GUI→CHAT 后的 `guide.chatMode` 始终立即发送；同步 RUNTIME §2.2/§10.3、I18N_KEYS §4、CONTRACT.md §12（E-003）。无线缆/向量字节变更。 |
