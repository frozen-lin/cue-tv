# 预研：TvAgentRuntime 装配拆分与纯逻辑下沉边界（工单 09）

> 状态：预研笔记，只调研、不解决、不关闭工单、不改 Status。
> 范围：`app/src/main/kotlin/com/ohmytv/agent/TvAgentRuntime.kt`、`confirmation/ConfirmationStateMachine.kt`、`PipFullscreenPolicy.kt`、`NetworkAddress.kt`、`QrCode.kt`、`settings/AndroidAppPackageProvider.kt`，以及 core 的对应接口。

## 1. initialize 的 163 行装配做了什么

`TvAgentRuntime.initialize` 定义在 `TvAgentRuntime.kt:124-286`，共 163 行。按代码顺序分节：

### 1.1 幂等守卫（124-129）

- 125：取 `applicationContext`。
- 126-129：`synchronized(lock)`，`controllerRef != null` 时直接返回，保证 Activity/Service 多次调用安全。

### 1.2 存储层（130-143）

- 131-139：`EncryptedProfileRepository` + `SharedPreferencesProfileStore`（`PREFS_NAME`、`MODE_PRIVATE`）+ `AndroidKeystoreSettingsCipher`。
- 140：赋 `profileRepositoryRef`。
- 142-143：`ProfileBackedSettingsRepository(profiles)`，赋 `settingsRepositoryRef`。

### 1.3 插件检测 + 目标包解析（144-159）

- 146：`AppPluginRegistry(listOf(TvBoxPlugin()))`。
- 147-149：`detectActive(AndroidAppPackageProvider(pm))`，失败返回 null（退化为纯通用 Agent）。
- 150-154：`TargetAppDetector.detect(AndroidAppPackageProvider(pm))`，失败返回 null。
- 155-159：目标包优先级 `activePlugin?.packageName` > `detection.packageName` > `DEFAULT_TARGET_PACKAGE`（`TargetAppDetector.DEFAULT_CANDIDATES.first()`，`:68`）。

### 1.4 运行时配置构造（160-170）—— DEBUG 白名单重复点之一

- 161-169：构造 `TvAgentConfig`，其中 `extraAllowedLaunchPackages = if (BuildConfig.DEBUG) setOf(MOCK_APP_PACKAGE) else emptySet()`（162-166），`targetPackageName`、`protectedPackageName` 来自检测结果与本应用包名。
- 170：赋 `configRef`。

### 1.5 设备通道（172-207）

- 172-173：`ShizukuStatusMonitor` + `start()`。
- 174-176：`AndroidVolumeReader`、`BitmapBlackScreenDetector`、`ShizukuShellRunner`。
- 177-185：`ShizukuDeviceGateway`（注入 state/shell/screenSize/targetPackage/protectedPackage/volumeReader/blackScreenDetector）。
- 186-191：`AccessibilityDeviceGateway`。
- 192-201：`SettingsAccessibilityEnabler`。
- 202-207：`CompositeDeviceGateway`（组合 Shizuku + 无障碍 + 受保护包校验）。

### 1.6 搜索与播放编排（208-222）

- 208-216：`RemoteThenUiSearchGateway`（`HttpUrlConnectionSearchTransport` + `DefaultSearchBaseUrlProvider` + `SearchUiFallback`）。
- 217-222：`PlaybackOrchestrator`。

### 1.7 状态 / 审计 / 确认门（223-238）

- 223-231：`AndroidRuntimeStatusProvider`（Android Context 次级构造），赋 `statusProviderRef`。
- 232-234：`FileAuditLogger`。
- 235-238：`TvConfirmationGate`（`AndroidTvConfirmationUi` + `config.agentConfirmationTimeoutMillis`）。

### 1.8 任务缓存（239-247）

- 239-247：`config.cacheEnabled` 为真时构造 `DefaultTaskCache`（`FileTaskCacheStore` + `TaskCacheMatcher` + `RealClock`），否则 null。

### 1.9 控制器装配（248-268）—— 版本查询重复点

- 248-268：`TvAgentController`，注入上述全部组件。
- 256：`targetAppVersion = detection?.versionName ?: targetAppVersion(appContext)`。

### 1.10 异步收尾（269-284）

- 269：赋 `monitorRef`。
- 271-276：`runtimeScope.launch` 构建 LLM 客户端（`buildLlmClient`，`:317-330`），成功则 `updateLlmClient`。
- 278-284：监听 Shizuku 就绪后刷新屏幕尺寸。

结论：initialize 是纯 wiring，唯一的“逻辑”是目标包解析（155-159）与两处重复（DEBUG 白名单、版本回退）。它不持有算法，因此拆分收益是可读性与可定位性，不是可测性——工厂只要还接收 `Context`，就无法在纯 JVM 单测里直接跑。

## 2. 重复逻辑核实

### 2.1 DEBUG 白名单

- `TvAgentRuntime.kt:100-107`（`config` getter 的 `TvAgentConfig` 兜底构造）与 `TvAgentRuntime.kt:162-166`（initialize 的真实配置）逐字重复同一段 `if (BuildConfig.DEBUG) setOf(MOCK_APP_PACKAGE) else emptySet()`。
- `MOCK_APP_PACKAGE` 只在 `:66` 定义，被上述两处引用（全仓 grep 确认无第三处）。
- 语义差异：getter 是 `configRef == null` 时（未初始化）的兜底，initialize 是真实配置。两者必须同步修改，否则调试构建在初始化前后行为不一致。

### 2.2 目标应用版本查询

重复点共三层，且工单遗漏了第四处：

1. `TvAgentRuntime.kt:387-389`：`targetAppVersion(context)` 用 deprecated `getPackageInfo(config.targetPackageName, 0).versionName`，带 `@Suppress("DEPRECATION")`。
2. `AndroidAppPackageProvider.kt:13-27`：已有 `installedApp(packageName)`，含 `versionName` 与 P 以上 `longVersionCode` 分支，同样是 `getPackageInfo` 但封装在 core 接口实现里。
3. `TargetAppDetector.kt:56`：`detect` 的返回值已带 `versionName`；`TvAgentRuntime.kt:150-154` 已调用它。
4. `AppPluginRegistry.kt:27`：`detectActive` 的返回值 `ActiveAppPlugin.versionName` 已带版本；`TvAgentRuntime.kt:147-149` 已调用它。

调用链：`:256` 的 `detection?.versionName ?: targetAppVersion(appContext)` 在 detection 成功时短路，仅在 detection 失败（或 `versionName` 为 null）时走 deprecated 回退。

额外发现（工单未提）：

- `AndroidRuntimeStatusProvider.kt:51` 每次 `snapshot()` 都重新 `TargetAppDetector.detect(packageProvider)`，而该 provider 在 `:41` 自己 new 了一个 `AndroidAppPackageProvider`。状态页轮询会反复查询 PackageManager，且与 initialize 的检测结果可能不一致（用户后装应用时）。
- `TvBoxPlugin.kt:24` 的 `packageCandidates` 直接等于 `TargetAppDetector.DEFAULT_CANDIDATES`，因此 `detectActive`（147-149）与 `detect`（150-154）遍历同一份候选列表，最坏情况下产生 6 次 `installedApp` 调用。
- `TaskCacheModels.kt:238-241` 明确「缓存记录时没有版本信息则不做版本约束」，`DefaultTaskCache.kt:142` 的过期判定也只在版本非 null 时比较，所以版本为 null 是合法语义。

### 2.3 纯逻辑留在 app 的核实

| 类 | import | 是否纯 JVM | 备注 |
| --- | --- | --- | --- |
| `ConfirmationStateMachine` | 仅 core（`AgentConfirmationRequest`/`AgentConfirmationDecision`，`:3-4`） | 是 | 依赖 core 的确认门模型，语义上属于通用确认层 |
| `PipFullscreenPolicy` | 无 | 是 | 但语义是 Android Activity/画中画策略，非通用领域 |
| `NetworkAddress` | 仅 `java.net`（`:3-4`） | 是 | 是 `LanIpProvider` 的天然实现，core 已有该接口（`PairingAddress.kt:20`） |
| `QrCode` | `android.graphics.Bitmap` + zxing（`:3-6`） | 混合 | `qrPixelMatrix`（`:30-51`）本身不用 Bitmap，但文件级有 android import |

工单称这四个「均无 android import」需要修正：`QrCode.kt` 文件级有 `android.graphics.Bitmap`，纯的只是 `qrPixelMatrix` 函数与 `QrPixelMatrix` 数据类。

依赖事实：`core/build.gradle.kts:11-17` 没有 zxing；`app/build.gradle.kts:113` 有 `libs.zxing.core`。因此下沉 `QrCode` 纯部分需要给 core 加依赖，或把 zxing 视为可接受的 core 纯 JVM 依赖。

测试现状（下沉需同步迁移）：`QrCodeMatrixTest`（26 行）、`PipFullscreenPolicyTest`（143 行）、`NetworkAddressLogicTest`（64 行）、`ConfirmationStateMachineTest`（77 行）、`TvConfirmationGateTest`（148 行），全部位于 `app/src/test`，均为纯 JVM 测试。

## 3. 决策点选项

### 决策点 1：装配是否按「存储/检测/网关/编排」拆 buildXxx 工厂

#### 选项 1A：按层拆私有工厂方法

- 改法：抽 `buildProfileRepository(context)`、`buildTargetConfig(appContext, pm)`、`buildDeviceGateways(appContext, config, monitor)`、`buildSearchAndPlayback(config, composite)`、`buildController(...)` 等私有函数；initialize 只保留顺序调用与字段赋值。
- 影响：initialize 从 163 行降到约 40-60 行；每层边界清晰、便于定位；与 AGENTS.md「多小文件、200-400 行」偏好一致。工厂仍接收 Android `Context`/类，不能直接 JVM 单测，但可把纯判断（目标包解析、DEBUG 白名单）留在小函数里间接覆盖。
- 破坏性：**低**。纯结构重排，行为不变，可逐工厂提交。

#### 选项 1B：抽 `RuntimeAssembly` 类 + `RuntimeComponents` 数据类

- 改法：把装配从 `object TvAgentRuntime` 搬到可实例化的 `RuntimeAssembly(context)`，组件集合收进 data class；`initialize` 只调 `assemble()` 并把结果写回单例字段。
- 影响：可替换、可测（仍需 Robolectric 或假 Context）；`object` 单例的字段可见性与 generation 逻辑要重新设计。
- 破坏性：**中**。单例结构基本重写，`TvAgentRuntimeTest.kt` 的未初始化兜底断言（`:12-21`）需同步调整。

#### 选项 1C：不拆，只补分节注释

- 改法：保留 163 行，加 5 个分节注释；只做决策点 2 的收敛。
- 影响：改动最小；但 160 行单函数继续存在，未来新增通道仍会膨胀。
- 破坏性：**低**。

### 决策点 2：DEBUG 白名单与版本查询如何收敛到单一入口

#### 选项 2A：抽单一入口函数 + 复用已有检测结果

- 改法：
  - 白名单：抽 `private fun debugExtraLaunchPackages(): Set<String> = if (BuildConfig.DEBUG) setOf(MOCK_APP_PACKAGE) else emptySet()`，`config` getter 与 initialize 共用。
  - 版本：把 `:256` 改为 `targetAppVersion = activePlugin?.versionName ?: detection?.versionName`，删除 `targetAppVersion(context)`（`:387-389`）。
- 影响：消除两处白名单重复；版本查询从「deprecated API + 可能额外一次」变为「零额外查询」；`detection`/`activePlugin` 已覆盖成功路径，回退路径的 version 为 null 是缓存允许的语义（`TaskCacheModels.kt:238-241`）。
- 破坏性：**低**。删除一个私有函数，调用点语义不变。

#### 选项 2B：统一「包信息快照」

- 改法：initialize 开头用 `AndroidAppPackageProvider` 查一次候选列表，构造 `Map<String, InstalledApp>`；给 `AppPluginRegistry`/`TargetAppDetector` 加基于 map 的重载（或加 `StaticAppPackageProvider`）；`AndroidRuntimeStatusProvider` 注入同一快照。
- 影响：消除最多 6 次重复查询与状态轮询的重复检测；但改 core 接口，且必须回答「快照何时失效」（用户后装应用、`TargetAppDetector` 注释明确「重新检测即可」）。状态页若用永久缓存会与现有「重新检测」语义冲突。
- 破坏性：**中**。

#### 选项 2C：只删 deprecated 回退，接受 detection 失败时 version=null

- 改法：`:256` 改为 `targetAppVersion = detection?.versionName`，删除 `:387-389`；白名单不动。
- 影响：最小改动，但白名单重复仍在；`AndroidRuntimeStatusProvider` 的独立检测仍在。
- 破坏性：**低**。

### 决策点 3：「什么算纯逻辑、何时下沉 core」是否用 ADR 固化边界

#### 选项 3A：只写 ADR-0010 固化判据，不下沉

- 改法：ADR 定义纯逻辑判据（无 android import、无 Android 框架类型、可 JVM 单测、不依赖 Context/设备/网络回调），列正例（core 的 `PairingAddress`/`IpChangeTracker`/`TargetAppDetector`/`AppPackageProvider`）与反例（app 的 `TvAgentRuntime`/`ShizukuStatusMonitor`/`Android*`），规定新增纯逻辑默认落 core。
- 影响：边界有据可依，未来评审有标准；但不清理当前 4 个类的漂移。
- 破坏性：**低**（只加文档）。

#### 选项 3B：ADR-0010 + 下沉当前纯逻辑类

- 改法：
  - `ConfirmationStateMachine` → `core/agent/confirmation/`；app 的 `TvConfirmationUi`（`TvConfirmationUi.kt:15`）改为 import core。
  - `NetworkAddress` → `core/net/`，作为 `LanIpProvider` 的默认实现（`PairingAddress.kt:20`）。
  - `QrCode` 拆成 `QrCodeMatrix`（core，zxing，纯矩阵生成）+ `QrCodeBitmap`（app，`Bitmap` 包装，`:22-27`）；core 加 `libs.zxing.core`。
  - `PipFullscreenPolicy` → 保留 app（语义是 Android Activity/画中画策略，判据上属「Android UI 策略」，虽无 android import 也不是通用领域逻辑）。
  - 对应测试从 `app/src/test` 迁到 `core/src/test`。
- 影响：边界清晰，core 覆盖率提升（app 胶水层占比下降）；`QrCode` 拆分需处理 zxing 依赖与 `QrPixelMatrix` 可见性（当前 `internal`）。
- 破坏性：**中**。移动文件、迁移测试、改 build.gradle；但每步独立可提交，`:core:test` 与 `:app:testDebugUnitTest` 全程可跑。

#### 选项 3C：不写 ADR，用架构测试/Gradle 检查强制

- 改法：加检查「core 不得出现 `android.` import」（kotlin.jvm 插件已天然隔离，实际是冗余），以及 app 中「无 android import 的类」白名单。
- 影响：强制力最强；但白名单需人工维护，且 `QrCode` 这类混合文件、`AndroidRuntimeStatusProvider` 主构造器（纯逻辑但类有 android import）会误报。
- 破坏性：**低-中**（引入检查成本）。

## 4. 推荐

**决策点 1 选 1A；决策点 2 选 2A；决策点 3 选 3B（ADR-0010 + 下沉 ConfirmationStateMachine/NetworkAddress/QrCode 纯部分，PipFullscreenPolicy 留 app）。**

理由：

1. **1A 是风险最低的结构改进**。initialize 的 163 行里 90% 是赋值与构造，按层拆工厂是纯重排；1B 的 `RuntimeAssembly` 抽象在「进程级 object 单例」前提下收益不足，反而要重写 generation 与字段可见性。1C 不解决工单提出的「可测试与复用」诉求。
2. **2A 用最小改动消除两处重复，且不引入新语义**。`activePlugin.versionName` 与 `detection.versionName` 已经拿到，直接复用即可；删除 deprecated 回退后版本为 null 是缓存明确允许的（`TaskCacheModels.kt:238-241`）。2B 的「快照缓存」看似优雅，但会引入「何时失效」的新问题，与 `TargetAppDetector` 现有「重新检测即可」的语义冲突；状态轮询的重复检测（`AndroidRuntimeStatusProvider.kt:51`）应单独处理（例如注入 initialize 的检测结果，或接受其独立性），不应与本次收敛捆绑。
3. **3B 既固化边界又清理现有漂移**。ADR 提供判据，下沉提供执行；只写 ADR（3A）会留下已知的 4 个漂移点，只下沉不写 ADR（3C 的反面）则无法防止未来再漂移。`PipFullscreenPolicy` 留 app 是判据上的合理例外——它没有 android import，但语义是 Android Activity 生命周期策略，不是通用领域逻辑，下沉反而会把 Android UI 概念拉进 core。
4. **`QrCode` 必须拆分而非整体下沉**。`QrCode.kt:3` 的 `android.graphics.Bitmap` 使整个对象无法进 core；工单「均无 android import」的表述需要修正。拆成 `QrCodeMatrix`（core）+ `QrCodeBitmap`（app）既满足边界判据，又保留 `QrCodeMatrixTest` 的 JVM 可测性。

落地顺序建议（供后续工单参考，不在本预研执行）：

1. 抽 `debugExtraLaunchPackages()`，改 `:256` 版本来源，删 `:387-389`（决策点 2A）。
2. 按层拆 `buildXxx` 工厂（决策点 1A）。
3. 写 ADR-0010，然后下沉 `ConfirmationStateMachine`、`NetworkAddress`、`QrCodeMatrix`（决策点 3B），同步迁移测试。
4. 每步跑 `:app:testDebugUnitTest` 与 `:core:test` 验证；下沉后补 core 侧覆盖率。

## 5. 关键 file:line 证据索引

- initialize 整体：`TvAgentRuntime.kt:124-286`
- DEBUG 白名单重复：`TvAgentRuntime.kt:100-107`、`TvAgentRuntime.kt:162-166`
- `MOCK_APP_PACKAGE` 定义：`TvAgentRuntime.kt:66`
- 插件检测：`TvAgentRuntime.kt:146-149`、`AppPluginRegistry.kt:22-32`
- 目标包检测：`TvAgentRuntime.kt:150-159`、`TargetAppDetector.kt:38-61`
- 版本查询调用点：`TvAgentRuntime.kt:256`
- deprecated 版本回退：`TvAgentRuntime.kt:386-389`
- 包信息提供者：`AndroidAppPackageProvider.kt:13-27`
- 状态页重复检测：`AndroidRuntimeStatusProvider.kt:41`、`AndroidRuntimeStatusProvider.kt:51`
- 候选列表同源：`TvBoxPlugin.kt:24`、`TargetAppDetector.kt:32-36`
- 缓存版本可空：`TaskCacheModels.kt:238-241`、`DefaultTaskCache.kt:142`
- 纯逻辑候选：`ConfirmationStateMachine.kt:3-4`、`PipFullscreenPolicy.kt:1-48`、`NetworkAddress.kt:3-4`、`QrCode.kt:3-6`、`QrCode.kt:30-51`
- core 无 zxing：`core/build.gradle.kts:11-17`；app 有 zxing：`app/build.gradle.kts:113`
- `LanIpProvider` 接口：`PairingAddress.kt:19-22`
- 纯逻辑测试：`QrCodeMatrixTest.kt`、`PipFullscreenPolicyTest.kt`、`NetworkAddressLogicTest.kt`、`ConfirmationStateMachineTest.kt`、`TvConfirmationGateTest.kt`
