# AGENTS.md

本文件为在本仓库工作的编码智能体提供操作指引。

## 项目概览

cue-tv（产品名 Cue，完整写法 Cue · 电视语音代理（TV Voice Agent））是运行在 Android TV 上的语音代理。TV 端 App 内嵌 Ktor 服务器并显示二维码；手机扫码后通过局域网网页完成配对、任务输入、设备控制、模型配置和日志查看。Agent 循环、LLM 调用、界面观测和设备操作全部在 TV 端完成，手机只负责输入与展示（ADR-0002）。

目标应用通过插件注册（ADR-0009）：当前注册影视仓（TVBox 魔改分支，首个目标应用）、云视听小电视、云视听极光、银河奇异果、芒果TV 五个插件，包名候选由插件自持、运行时按已安装包名检测。用户未指定应用时使用默认应用（ADR-0012），可在网页配置。术语区分见 `GLOSSARY.md` 的「目标应用与默认应用」。

## 常用命令

### 构建与安装

```bash
# 构建 debug APK（会先执行 npm ci 与 npm run build）
./gradlew :app:assembleDebug

# 已有前端产物时跳过前端构建
./gradlew :app:assembleDebug -PskipWebBuild=true

# 安装到电视
adb connect <TV_IP>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Windows PowerShell 使用 `.\gradlew.bat`。`local.properties` 中的 `sdk.dir` 指向本机 Android SDK，该文件不提交。前端构建需要 Node.js 20+ 与 npm；Playwright E2E 需要本机安装 Chrome。

### JVM 测试

```bash
./gradlew test                              # 全部 JVM 测试
./gradlew :core:test :server:test           # core 与 server
./gradlew :app:testDebugUnitTest            # app 单元测试

# 单个测试类
./gradlew :core:test --tests "com.ohmytv.core.agent.AgentLoopTest"

# 单个测试方法
./gradlew :core:test --tests "com.ohmytv.core.agent.AgentLoopTest.达到最大步数停止"
```

覆盖率报告：

```bash
./gradlew :core:jacocoTestReport :server:jacocoTestReport
./gradlew :app:jacocoTestReport
```

报告分别位于 `core/build/reports/jacoco/test/html/index.html`、`server/build/reports/jacoco/test/html/index.html`、`app/build/reports/jacoco/jacocoTestReport/html/index.html`。验收基线见 `docs/COVERAGE.md`：core 与 server 行覆盖目标 85%，app 排除 Android 胶水层后目标 50%。

### 前端（`web/`）

```bash
cd web
npm ci
npm run dev        # Vite 开发服务器，默认 5173
npm run build      # vue-tsc 类型检查 + Vite 生产构建
npm test           # Vitest 单元测试
npm test -- src/stores/profiles.test.ts   # 单个测试文件
npm run e2e        # Playwright，需先 npm run build
npx playwright test e2e/config-flow.spec.ts   # 单个 E2E 用例
```

E2E 使用本机 Chrome（`channel: 'chrome'`），通过 `page.route` 拦截 `/api/*` 与 WebSocket，不依赖真实电视或 LLM。视口固定 390x844。

### 真机工具

```bash
pwsh tools/dump-ui.ps1 -TvIp <TV_IP>                     # 抓取当前界面节点
bash tools/phase0-check.sh --ip <TV_IP>                  # Phase 0 只读检查
pwsh -NoProfile -File tools/real-device-e2e.ps1 -TvIp <TV_IP> -PairingToken <TOKEN> -Runs 20 -DryRun
```

真机 E2E 脚本只做配对 HTTP、WebSocket 文本和超时取消，危险确认一律发送拒绝，不会执行 adb 或破坏性操作。

## 目录架构与依赖方向

```
protocol  <- core <- server <- app
testkit   <- core/server/app 的测试
phoneapp  独立 Android 模块，不依赖上述模块
web       Vite 构建产物进入 server/src/main/resources/web
```

```
protocol/                  手机与 TV 共用的 WebSocket/JSON 协议模型，纯 Kotlin serialization
core/                      纯 JVM 逻辑，包根 com.ohmytv.core
  agent/                   AgentLoop、工具目录与执行、confirmation/ 确认门
    tools/device/ task/    通用设备工具与任务工具
  apps/                    TvAppPlugin、AppPluginRegistry、TargetAppResolver、DefaultAppStore
    tvbox/ mgtv/ qigua/ ktcp/ xiaodianshi/   各目标应用插件，内含 tools/ search/ playback/
    history/               观看历史导航工具
  asr/                     腾讯云 ASR 客户端、录音状态机、TC3 签名
  playback/ search/        播放与搜索的通用接口和模型（插件无关）
  vision/                  截图视觉判定客户端
  audit/ cache/ device/ llm/ net/ pairing/ session/ settings/ status/ time/
server/                    Ktor 路由与 WebSocket，包根 com.ohmytv.server
  routes/                  Asr、Config、Model、Plugin、Profile 五组路由
  commands/ ws/ support/   命令处理、连接生命周期、限流鉴权等支撑
app/                       Android TV 胶水层，包根 com.ohmytv.agent
  根目录                   TvAgentRuntime 装配、MainActivity/Service、画中画保活、开机恢复
  accessibility/ shizuku/  两条设备控制通道
  audio/ audit/ confirmation/ settings/ ui/
phoneapp/                  可选手机 WebView 壳（com.ohmytv.phone），只提供语音按钮
testkit/                   假 LLM、假设备、脚本化设备、假时钟等 JVM 测试替身
web/                       Vue 3 + TypeScript + Vite + Tailwind CSS 4 手机网页
  src/api/ lib/            服务端接口镜像与纯函数
  src/components/ views/   组件与页面
  src/stores/connection/   连接状态、消息分发、用户动作、运行时轮询
  e2e/                     Playwright 用例与 fake-server.ts
tools/                     真机验证与 Phase 0 检查脚本；make-icons.py 生成 TV 横幅与启动图标
docs/                      adr/ 架构决策、agents/ 智能体约定、交付与验收文档
```

依赖方向不要反转：`core` 不依赖 Android，`server` 不依赖 Android，Android 相关实现只放在 `app/`。新增平台能力时先抽接口到 `core`，再在 `app` 中实现。

应用插件（`core/.../apps/`）：`TvAppPlugin` 接口定义 id、显示名、包名候选、
按需知识文档与专属工具贡献；`AppPluginRegistry` 按已安装包名检测激活插件。
通用工具（`agent/tools/device/`、`agent/tools/task/`）对所有插件可用，
插件专属工具只在激活时进入 Schema 与执行注册表（见 ADR-0009）。
插件实现按子包组织：`apps/<id>/tools/` 放 AgentTool，`apps/<id>/search/` 与
`apps/<id>/playback/` 放领域编排实现；通用抽象（接口与模型）留在
`core/search/`、`core/playback/`。

## 架构要点

### 运行时装配

`app/.../TvAgentRuntime` 是进程内单例。`MainActivity` 与 `TvAgentService` 都必须先调用幂等的 `initialize(context)`，再访问 `controller`。装配顺序：

1. `EncryptedProfileRepository`（Android Keystore 加密 Key）与 `ProfileBackedSettingsRepository`（只读写生效档案）。
2. `AppPluginRegistry` 静态注册五个插件（TvBox、XiaoDianShi、Ktcp、Qigua、Mgtv），按包名候选检测已安装应用；`SharedPreferencesDefaultAppStore` 读取默认应用偏好，`TargetAppResolver` 解析任务的目标应用。
3. `ShizukuStatusMonitor`、`ShizukuDeviceGateway`、`AccessibilityDeviceGateway` 组合成 `CompositeDeviceGateway`。
4. `PluginRuntimeServices` 按插件 id 惰性提供搜索与播放编排（影视仓对应 `RemoteThenUiSearchGateway` 与 `PlaybackOrchestrator`）；未声明确定性起播的插件返回空服务。
5. `TvAgentController`（状态中心）与 `TvAgentServer`（Ktor CIO，默认端口 8080）。

保活策略：`core/.../status/` 定义 `KeepAliveMode`（`PIP` / `FOREGROUND_SERVICE` / `NONE`）与 `KeepAliveStrategy.mode()`，`ensure` 等 Android 动作不进 `core`；`TvAgentRuntime` 默认装配 `PipKeepAliveStrategy`，`AndroidRuntimeStatusProvider` 把 `RuntimeStatus.keepAliveMode` 填为 `"pip"`。画中画进入/退出判断仍由 `PipFullscreenPolicy` 承担。

`TvAgentRuntime` 用 generation 计数避免旧服务器的异步 stop 误停新实例。

### 协议与认证

协议定义在 `protocol/src/main/kotlin/com/ohmytv/protocol/Protocol.kt`，判别字段固定为 `type`（`ProtocolJson.classDiscriminator`）。客户端消息是 `ClientMessage`，服务端消息是 `ServerMessage`，两者都是 sealed interface。

认证链路：

1. TV 启动后签发一次性配对令牌，二维码地址形如 `http://<TV_IP>:8080/?pair=<token>`。
2. 手机 `GET /?pair=` 只校验令牌并渲染配对页；提交设备名后 `POST /api/pair` 兑换，服务端签发长期凭据并下发 10 年有效的 HttpOnly `tv_session` Cookie。
3. 手机连接 `/ws`；Cookie 有效则直接认证，否则等待首帧 `auth` 消息，5 秒超时。
4. 凭据落在 `PairedDeviceRegistry`（上限 10 台，按最近连接序号淘汰）里，`DeviceConnectionRegistry` 维护设备级连接表：不同设备可同时在线，同一设备的新连接顶替旧连接。
5. 仅允许私有网段/回环地址，校验 `Origin` 端口；配对、WebSocket、配置接口各有 IP 限流。

所有 HTTP 与 WebSocket 路由都通过 `installTvAgent` 安装，测试宿主与生产服务器共用同一实现。

### Agent 执行

`core/.../agent/AgentLoop` 是慢路径主循环；快路径回放与结果构造分别拆在 `AgentLoopCache.kt` 与 `AgentLoopResults.kt`：

1. 检查设备状态与 `observe` 能力。
2. 快路径：`TaskCache.lookup`（任务意图 + UI 指纹 + 目标应用版本）。命中则 `TaskCacheReplayer` 回放；回放失败后必须重新观测，再从当前真实界面进入慢路径。
3. 慢路径：关闭白名单弹窗 -> 可选规划 -> Executor 选择工具 -> 危险动作分类 -> 确认门 -> 执行 -> 重新观测 -> Reflector -> 更新记忆 -> 检查 finish/fail。
4. 只有每一步都成功、无危险动作、无敏感参数的轨迹才写入缓存。

危险动作由 `DangerousActionClassifier` 统一分类，必须经过 `AgentConfirmationGate`。TV 本地确认与手机网页确认同时等待，先返回者生效；拒绝后的同一签名不再询问。网页直控设备动作也走同一套分类与确认逻辑。

所有输出在进入协议或审计前经 `SensitiveTextRedactor` 脱敏，审计日志不得包含 API Key、令牌、播放地址或网盘 token。

### 设备控制通道

`CompositeDeviceGateway` 的路由规则（ADR-0001、ADR-0007、ADR-0008）：

- 观测优先无障碍快照；无障碍不可用、读取失败或显式 dump 被截断时才回退 Shizuku `uiautomator dump`。
- 点击必须路由到最近一次观测的来源通道；`nodeId` 过期或跨通道直接拒绝。
- 文本输入、返回/主页、启动应用、滑动和坐标点击优先无障碍通道；滑动和坐标点击通过 `dispatchGesture` 注入。
- 方向键、截图和媒体状态由 Shizuku 承担；Shizuku 不可用时返回结构化错误。
- 本应用自己的设置页是受保护界面，禁止观测和操作，避免远程修改 LLM 配置。

### 目标应用与默认应用

默认应用是 TV 全局一份的用户偏好，存电视本地偏好、不进 LLM 配置档案（ADR-0012）。`TargetAppResolver` 按「任务文本显式应用名或受控别名 > 默认应用 > 注册顺位第一个已安装插件」解析本次任务的目标应用。默认应用被卸载时保留用户选择值并标记未安装，运行时回退但不改写偏好；起播失败不静默切换其他应用。

插件状态接口在 `server/.../routes/PluginRoutes.kt`：`GET /api/plugin` 下发已安装插件、全量注册插件（`allPlugins`）与用户可见操作（`exposedFeatures`），`PUT /api/plugin/default-app` 保存默认应用，`POST /api/plugin/launch` 由电视端解析包名后启动。控制页以图标列表展示全部已注册目标应用，未安装项灰显（见 `docs/adr/0013-target-app-icon-list.md`）。

### 播放编排

播放编排由插件贡献：影视仓的 `PlaybackOrchestrator` 与 `RemoteThenUiSearchGateway` 在 `core/.../apps/tvbox/` 下，执行确定性的搜索 -> 选卡 -> 详情 -> 选集 -> 起播 -> 验证 -> 换源流程；搜索优先访问影视仓远程搜索端口 9978，失败回退 UI 搜索。通用接口与模型（`PlaybackOrchestratorPort`、`PlaybackRunner`、`SearchGateway`）留在 `core/playback/`、`core/search/`。

换源会跳过 VIP、会员、登录、购买等来源；黑屏判定结合截图、UI 树和媒体状态，避免 Surface 渲染黑屏被误判。快进能力尚未真机确认，配置中保持 `null` 并在网页标记“待验证”。

### 配置档案

领域模型在 `core/.../settings/`，接口契约在 `server/.../routes/ProfileRoutes.kt` 与 `ModelRoutes.kt`。多份 `LlmProfile` 中同一时间只有一份生效；每份 API Key 独立使用 Android Keystore 加密。模型目录通过厂商端点 `GET /models` 拉取并缓存 10 分钟，失败时保留缓存并允许手动输入。厂商预设是前端内置数据，定义在 `web/src/lib/providers.ts`。

### 语音识别

手机网页或 phoneapp 壳采集音频，经 `POST /api/asr` 上传，识别在 TV 端完成（ADR-0004）：`core/.../asr/` 的录音状态机与腾讯云 ASR 客户端（TC3 签名）负责调用，密钥经 `GET/PUT /api/asr` 配置并加密存储。

### 前端

网页通过同源接口访问 TV：`/api/profiles`、`/api/models`、`/api/config`、`/api/status`、`/api/plugin`、`/api/asr`，控制与日志复用 `/ws`。`web/src/api/protocol.ts` 镜像服务端协议，`web/src/api/ws.ts` 负责带 Cookie 的连接与指数退避重连（4401/1008 不重连）。连接状态、消息分发、用户动作和运行时轮询拆在 `web/src/stores/connection/` 下。

Vite 的 `outDir` 直接指向 `server/src/main/resources/web`，该目录已被 `.gitignore` 忽略，不要提交构建产物。

## 修改时必须同步的位置

- 协议字段或消息类型：`protocol/.../Protocol.kt`、服务端处理器、`web/src/api/protocol.ts`、`web/e2e/fake-server.ts`。
- 配置档案接口字段：`server/.../routes/ProfileRoutes.kt`、`web/src/api/profiles.ts`、`web/e2e/fake-server.ts`。
- 插件与默认应用接口字段：`server/.../routes/PluginRoutes.kt`、`web/src/api/plugin.ts`、`web/src/lib/plugin.ts`、`web/e2e/fake-server.ts`。
- 语音识别接口字段：`server/.../routes/AsrRoutes.kt`、`core/.../asr/`、`web/src/api/asr.ts`、`web/e2e/fake-server.ts`。
- 设备动作：`DeviceActionNames`、`server/.../commands/DeviceCommandHandler.kt`、`web/src/lib/actions.ts` 及相关测试。
- 通用 Agent 工具：在 `core/.../agent/tools/` 下实现 `AgentTool`，在 `AgentToolCatalog` 注册（通用定义放 `commonSpecs`），并按需更新 `AgentPrompts` 及相关测试。工具 Schema 由 `AgentToolCatalog.specsFor(context)` 按激活插件生成，没有静态全局注册表。
- 应用专属工具：在 `core/.../apps/<id>/` 下实现 `TvAppPlugin`，在 `AppPluginRegistry`（运行时装配处）注册；插件工具自动进入激活时的 Schema 与执行注册表，无需改通用层。
- 新增 Android 平台能力：先在 `core` 定义接口，再在 `app` 实现，最后在 `TvAgentRuntime` 装配。

## 关键约束

- Shizuku 固定为 13.1.0：13.1.2 起 `newProcess` 变为 private。
- `targetSdk 29`、`minSdk 26`、`compileSdk 34`，JDK 17。
- 不要绕过危险动作确认，也不要在脚本或测试中自动批准危险操作。
- 不要在日志、审计、协议消息中写入密钥、令牌、播放地址等敏感信息。
- 前端构建产物、`local.properties`、`docs/phase0-artifacts/`、`.scratch/tv-verify/` 不纳入版本控制。
- MIUI TV 拒绝第三方应用启动前台服务；当前通过透明、不可触摸的画中画窗口保活，相关限制见 `docs/DELIVERY.md`。
- 不提供 HTTPS、公网访问、多用户、多电视、TTS 或自动支付/登录。手机原生 App 仅作为可选的 WebView 壳（`phoneapp` 模块）提供语音按钮，不重写界面、不新增服务端接口。唯一例外：为语音识别新增 `/api/asr` 音频上传端点（见 ADR-0004）。

## 代码风格与提交

- 代码、注释、文档使用简体中文；禁用 Emoji。
- 注释解释“为什么”，不要复述代码。
- 优先拆成多个小文件：典型 200-400 行，单文件不超过 800 行。
- 使用约定式提交：`feat:`、`fix:`、`refactor:`、`docs:`、`test:`；提交信息使用中文，保持小而专注。

## 规格、文档与工作流

- 术语表：`GLOSSARY.md`。提及领域概念时使用其中的术语，不要漂移到 `_Avoid_` 列出的同义词。
- 架构决策：`docs/adr/`。与现有 ADR 冲突时明确指出，不要悄悄覆盖。
- 交付与故障排查：`docs/DELIVERY.md`；真机验收：`docs/REAL-DEVICE-VERIFICATION.md`；覆盖率：`docs/COVERAGE.md`。
- Issue 与规格以本地 Markdown 存放在 `.scratch/<feature>/`：
  - 规格：`.scratch/<feature>/spec.md`
  - 工单：`.scratch/<feature>/issues/NN-<slug>.md`，从 `01` 开始，一单一文件
  - 文件顶部用 `Status:` 记录 triage 状态，评论追加到 `## Comments`
- 已完成或仅作历史参考的 `.scratch/<feature>/` 移入 `.scratch/archive/<feature>/`，并在 `.scratch/archive/README.md` 记录归档原因；仍待处理的目录保留在顶层。
- `.scratch/` 及其归档目录不得写入真实电视 IP、设备序列号等环境标识，统一用 `<TV_IP>` 等占位符替代。
- Triage 状态词表见 `docs/agents/triage-labels.md`；领域文档消费方式见 `docs/agents/domain.md`，问题追踪约定见 `docs/agents/issue-tracker.md`。

## 测试策略

- 纯 JVM 逻辑优先用 `testkit` 的假实现（`FakeLlm`、`FakeDeviceGateway`、`ScriptedDeviceGateway`、`FakeClock`、`FakeSettings`、`FakeSearchGateway`），不要为单元测试启动 Android 或真实 LLM。
- server 测试使用 Ktor `testApplication` 与离线 E2E 夹具，覆盖配对、会话、协议、播放与确认流程。
- 前端单测使用 Vitest；E2E 用 Playwright 拦截接口，字段变化时同步更新 `web/e2e/fake-server.ts`。
- Android Activity、Service、Shizuku、Keystore 和确认 UI 属于胶水层，不计入 JVM 覆盖率；可测逻辑应尽量抽到纯函数或 `core`。
- 声称功能可用前，至少运行相关模块的 JVM 测试；涉及前端时运行 `npm test`，涉及构建产物时运行 `npm run build`。真机未验证的项目在文档中明确标注。
