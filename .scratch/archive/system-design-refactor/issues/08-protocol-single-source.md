# 08: 协议单一真源路线研究

**Type:** research
**Status:** resolved

## Question

协议目前三份手写镜像，新增一个 type 要改 4+ 处：

- `Protocol.kt`（`protocol/.../Protocol.kt`，416 行单文件）：`ClientMessage`/`ServerMessage` sealed interface + 全部 DTO；
- `web/src/api/protocol.ts`（手写 union + DTO，`parseServerMessage` 不校验未知 type、静默丢弃）；
- `web/e2e/fake-server.ts`（第三份 HTTP 契约镜像，与 Kotlin 路由及 `profiles.ts` 三方同步）；
- 另有 `server/.../ws/WebSocketConnectionHandler.kt:271-327` 的 when 分支与 `web/src/lib/protocol.ts` 的 describe switch。

需研究并给出选型建议的决策点：

1. 单一 schema 代码生成（JSON Schema 或其它 → Kotlin serialization + TS）的成本、收益、对现有 416 行协议与 E2E 夹具的迁移影响。
2. 契约测试 + 前端未知 type 校验（低成本收敛）能覆盖多少漂移风险，剩余风险在哪。
3. 两条路线的长期维护性对比，以及在「protocol ← core ← server ← app」依赖方向下的落点。

## 背景

这是 C 组协议演进的根因工单。研究结论会决定协议拆分、DTO 映射收敛（`server/commands` 内 `toDto` 散落）等后续工作的路线，故先做研究再拍板。

## Answer

### 选型结论

推荐**路线二：契约测试 + 前端未知 type 校验**，暂缓路线一（单一 schema 代码生成）。

核心理由：本项目协议不是「纯 DTO 集合」，而是 `kotlinx.serialization` 的 `sealed interface` + `type` 判别多态。主流 JSON Schema → Kotlin 代码生成工具（jsonschema2dataclass、quicktype Kotlin、OpenAPI Generator）都不把 `oneOf` 生成 Kotlin `sealed class`，会破坏 `when` 穷尽性、`@SerialName` 判别与现有 416 行协议结构。而代码生成只能消掉「类型定义」这一处重复，`handleClientMessage`、`handleServerMessage`、`describeServerMessageForLog` 等行为分支仍需手工同步。路线二用共享 golden fixture + 编译期穷尽性检查覆盖最高风险的漂移（线上字段形状、未知 type、漏处理），成本约为路线一的 1/3–1/5。

### 路线一：单一 schema 代码生成

| 子路线 | 工具链 | 主要成本 | 对 416 行协议的影响 | 对 E2E 夹具的影响 | 收益 | 结论 |
| --- | --- | --- | --- | --- | --- | --- |
| 1a Kotlin 优先 | SchemaKenerator（Kotlin→JSON Schema，v1.4.0+ 支持 kotlinx.serialization sealed 与 `automaticDiscriminator()`）→ quicktype 或 json-schema-to-typescript（JSON Schema→TS） | 新增 Gradle 依赖与生成任务；生成物跨项目写入 `web/src/api/`；需调和生成 TS 与现有手写 TS 的差异 | Kotlin 协议文件可保持不变，但 `encodeDefaults`/`ignoreUnknownKeys` 语义无法用 JSON Schema 表达 | `fake-server.ts` 是 HTTP 契约，不受影响；若它 import 生成类型需重新生成 | 消掉 WS 类型定义重复 | 可行但成本偏高、收益有限 |
| 1b JSON Schema 优先 | 手写 JSON Schema → quicktype/jsonschema2dataclass（Kotlin）+ json-schema-to-typescript（TS） | 需要第三份手写 schema；Kotlin 端无 sealed class 生成，需自定义模板或后处理 | 需重写或大幅改造 `Protocol.kt`，破坏 sealed 架构 | 同 1a | 理论上单一真源 | 不推荐：架构不兼容 |
| 1c Protobuf | `protoc` + `protobuf-kotlin` + `ts-proto`/`protobuf-es` | 更换线上帧格式（JSON→二进制），服务端、客户端、E2E、调试链路全部迁移 | 协议模块重写 | E2E 全部重写 | 双语言一致的 `oneof` 判别联合 | 不推荐：破坏性过大 |
| 1d KMP + Kotlin/JS | 共享 KMP 模块 + `kotlinx-serialization` 的 `ts-gen`（Alpha、unsupported、仅 `.d.ts`，搜索结果显示需要 Kotlin/JS target） | 给 `protocol` 加 JS target；引入 Kotlin/JS 工具链；Alpha 工具随时可能破坏 | Kotlin 协议文件可保持不变 | 同 1a | 消掉类型重复 | 不推荐：工具不成熟且与纯 JVM + Vue/TS 形态不匹配 |

补充查证事实：

- `kotlinx.serialization` 官方不计划支持 JSON Schema 生成，issue #1663 已 closed as not planned；社区方案是 SchemaKenerator / kotlinx-json-schema。
- `ts-gen` 只生成 `.d.ts`、Alpha、unsupported；另有搜索结果显示它要求项目具备 Kotlin/JS target，纯 JVM 项目无法直接套用。
- `json-schema-to-typescript` 只支持 draft-04..07，对 `oneOf` 处理不稳定（quicktype 的对比 issue 记录了生成失败案例）；quicktype 对大 schema 更稳，但输出冗长、非手写风格。
- `web/src/api/protocol.ts` 不是 `Protocol.kt` 的纯镜像：它额外包含 `RuntimeStatusDto`、`AccessibilityEnableDto` 两个 HTTP DTO，并刻意省略 `auth`、重命名接口。生成物无法直接替换，必须合并或分层，迁移成本高于表面。

### 路线二：契约测试 + 前端未知 type 校验

可覆盖的漂移风险：

1. **线上字段形状**（字段名、类型、可空性、默认值）：Kotlin 侧用 `ProtocolJson` 编码每个消息变体，与提交的 golden JSON fixture 比对；TS 侧读同一 fixture，断言 `parseServerMessage` 能解析、映射函数能处理。
2. **未知 type**：`parseServerMessage` 当前只检查 `type` 是字符串就 `as ServerMessage`（`web/src/api/protocol.ts:339-353`），未知 type 会流到 `handleServerMessage` 的 `default: break`（`web/src/stores/connection/messages.ts:155-157`）被静默丢弃。加已知 type 集合校验后，未知 type 会被显式拒绝并记录。
3. **前端漏处理新 type**：`handleServerMessage` 与 `describeServerMessageForLog` 的 `switch` 加编译期穷尽性断言（`default` 分支用 `never` 校验），新增 union 成员未处理时 `vue-tsc` 报错。
4. **服务端漏处理新 client type**：`handleClientMessage` 的 `when (message)` 是语句形式（`WebSocketConnectionHandler.kt:271-329`），Kotlin 不强制穷尽；用子类型枚举测试或改为表达式 `when` 强制穷尽。
5. **`@SerialName` 漂移**：Kotlin 测试断言每个 sealed 子类的 `@SerialName` 与 TS union 的 `type` 字面量一一对应。
6. **默认值/编码语义漂移**：`encodeDefaults = true` 意味着 fixture 会包含所有默认字段（含 `null`），能捕获默认值改动。

剩余风险：

- **TS 类型定义的静默漂移**：Kotlin 新增一个带默认值的字段而 TS 未声明，运行时不会报错（TS 只是不读它），golden fixture 也不会失败。缓解：在 TS 测试里加编译期赋值断言（`satisfies ServerMessage` 或 `expectTypeOf`），让 fixture 对象必须能赋给对应 TS 类型。
- **行为分支语义漂移**：测试能强制「有新 type 必须处理」，但不能保证处理逻辑正确；这需要业务测试，不属于契约测试范畴。
- **HTTP 契约第三镜像**：`web/e2e/fake-server.ts` 与 `web/src/api/profiles.ts`、`status.ts` 镜像的是 `ProfileRoutes.kt`/`ModelRoutes.kt` 的 HTTP DTO，与 WS 协议是两套。同一 golden fixture 方法可复用，但需要单独做一轮。
- **测试替身自身漂移**：`fake-server.ts` 的掩码、端点校验逻辑是测试代码，漂移风险低但依然存在。
- **无 CI**：仓库当前没有 GitHub Actions 等 CI 配置，契约测试需要在本地或发布流程中手动执行；若引入 codegen，还会额外需要「生成物是否最新」的检查。

### 长期维护性对比

- **路线一**：类型定义自动同步，理论上最省心；但需要长期维护工具链（Gradle 任务、生成物合并、Kotlin/serialization 升级兼容），生成 TS 与手写 TS 的风格差异会带来 review 负担。对只有 2 个语言、24 个消息类型 + 11 个 DTO 的规模，边际收益有限。
- **路线二**：一次性投入小，不改变架构；新增消息类型时，fixture + 穷尽性检查会强制同步。长期成本主要是维护 fixture（由 Kotlin 生成，成本可控）和 TS 类型（手写，但受测试约束）。剩余类型漂移风险可通过编译期断言逐步收敛。

### 依赖方向下的落点

- `protocol` 继续作为 Kotlin 侧唯一真源；契约 fixture 放在 `protocol` 模块内（如 `protocol/fixtures/` 或 `src/test/resources/protocol/`），由 `protocol` 测试生成/校验，`web` 测试读取同一份文件。`web` 不是 Gradle 模块（`settings.gradle.kts` 只含 protocol/core/server/testkit/app/mockapp/phoneapp），因此共享 fixture 用仓库内相对路径，避免新增跨项目构建依赖。
- 若将来采用路线一，生成任务应放在 `protocol` 的 Gradle 构建里，生成物写入 `web/src/api/`，会引入「protocol 构建依赖 web 目录」的横向耦合；更干净的做法是新增 CI 任务或独立 `protocol-schema` 产物，但不值得为当前规模付出这个复杂度。

### 推荐实施范围

1. 在 `protocol` 模块新增契约测试：枚举 `ClientMessage`/`ServerMessage` 子类，编码代表实例，产出/校验 golden JSON fixture。
2. 把 fixture 放在 `protocol` 模块的公共位置，供 `web` 测试读取。
3. `parseServerMessage` 增加已知 type 校验，未知 type 返回 `null` 或带标记的结果。
4. `handleServerMessage`、`describeServerMessageForLog` 增加编译期穷尽性断言。
5. `handleClientMessage` 增加子类型覆盖测试（或改为表达式 `when`）。
6. 同一方法后续复用到 HTTP DTO（`ProfileRoutes`/`ModelRoutes` ↔ `profiles.ts`/`status.ts`）。

### 来源

- kotlinx.serialization JSON Schema generation issue（closed as not planned）：https://github.com/Kotlin/kotlinx.serialization/issues/1663
- kotlinx.serialization ts-gen（Alpha、unsupported、仅 `.d.ts`）：https://github.com/Kotlin/kotlinx.serialization/tree/master/tools/ts-gen
- kotlinx.serialization 1.8.0 发布说明（实验性 TS 声明生成器）：https://blog.jetbrains.com/kotlin/release/kotlinx-serialization-1-8-0-released/
- SchemaKenerator（Kotlin → JSON Schema，支持 kotlinx.serialization sealed 与 automaticDiscriminator）：https://github.com/SMILEY4/SchemaKenerator
- json-schema-to-typescript（draft-04..07，CLI/Node API）：https://github.com/bcherny/json-schema-to-typescript
- quicktype（JSON Schema → Kotlin/TypeScript，Kotlin 联合非 sealed）：https://github.com/glideapps/quicktype
- quicktype issue #1055（json-schema-to-typescript 在 oneOf 上的生成问题对比）：https://github.com/quicktype/quicktype/issues/1055
- jsonschema2dataclass（oneOf 不生成 sealed class）：https://github.com/jsonschema2dataclass/org.jsonschema2dataclass
- Pact 与 WebSocket（消息载荷不在核心支持范围）：https://docs.pact.io/support/pact_and_websockets
- Pact JVM JUnit 5 provider 验证：https://docs.pact.io/implementation_guides/jvm/provider/junit5
- Zod discriminatedUnion / safeParse：https://zod.dev

注：WebFetch 在当前环境被网络策略拦截，以上来源来自 WebSearch 索引的一手页面；版本号与工具限制在实施前应再以链接页面复核。
