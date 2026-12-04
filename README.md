# Cue · 电视语音代理（TV Voice Agent）

在 Android TV 上把自然语言意图转换为对第三方 App 的操作。电视端 App 内置 Ktor 服务并展示二维码；手机扫码后打开同一局域网内的网页，完成配对、任务输入、设备控制、模型配置和日志查看。定位与市场对照见[定位声明](docs/POSITIONING.md)，日常使用见[使用手册](USAGE.md)。

## 快速开始

1. **安装 TV APK**：构建并安装到电视（步骤见下方[构建与运行](#构建与运行)）。
2. **启用无障碍**：在电视上授予 `WRITE_SECURE_SETTINGS` 后，用手机网页「设备」Tab 的一键按钮启用；也可按[交付说明](docs/DELIVERY.md)第 3 节手动写入。
3. **激活 Shizuku**：用于方向键、截图与媒体状态，步骤见[交付说明](docs/DELIVERY.md)第 4 节。
4. **手机扫码**：手机与电视在同一局域网，扫描电视屏幕上的二维码即可配对使用，无需注册账号。

完整的安装、配置、配对与故障排查见[交付说明](docs/DELIVERY.md)。

## 截图

电视端配对页：

![电视端配对页](docs/screenshots/tv-pairing.png)

手机网页（控制 / 设备 / 配置 / 日志）：

| 控制 | 设备 |
| --- | --- |
| ![控制](docs/screenshots/web-control.png) | ![设备](docs/screenshots/web-device.png) |

| 配置 | 日志 |
| --- | --- |
| ![配置](docs/screenshots/web-config.png) | ![日志](docs/screenshots/web-log.png) |

## 手机 App（可选）

`phoneapp/` 是一个 WebView 壳，额外提供原生语音按钮：按住录音、松手后识别并直接发送，不必再点发送。构建与安装：

```bash
./gradlew :phoneapp:assembleDebug
adb install -r phoneapp/build/outputs/apk/debug/phoneapp-debug.apk
```

不安装手机 App 时，手机网页可直接使用输入法的语音键。

## 模块结构

| 目录 | 职责 |
| --- | --- |
| `protocol/` | 手机与电视之间的 WebSocket/JSON 协议模型 |
| `core/` | Agent 循环、LLM 客户端、设备控制、搜索与播放、缓存、审计等纯 JVM 逻辑 |
| `server/` | Ktor HTTP/WebSocket 服务，托管 `web/` 的构建产物 |
| `app/` | Android TV 应用及 Android 胶水层：Activity、Service、无障碍、Shizuku、Keystore |
| `phoneapp/` | 可选的手机 WebView 壳，提供原生语音按钮 |
| `testkit/` | JVM 测试替身与脚本化设备 |
| `web/` | 手机网页前端：Vue 3、TypeScript、Vite、Tailwind CSS |
| `tools/` | 真机验证与 Phase 0 检查脚本 |
| `docs/` | ADR、交付说明、覆盖率与审查记录 |

多 LLM 配置档案的领域模型与接口见 `GLOSSARY.md` 和 `server/src/main/kotlin/com/ohmytv/server/` 下的路由文件。

## 环境要求

- JDK 17。
- Android SDK：`compileSdk 34`，`minSdk 26`，`targetSdk 29`；`local.properties` 中的 `sdk.dir` 指向本机 SDK（该文件不提交）。
- Node.js 20 及以上与 npm。Gradle 构建前端时会调用 `npm`。
- Playwright E2E 使用本机 Chrome（配置为 `channel: 'chrome'`）。

## 构建与运行

构建 debug APK：

```bash
./gradlew :app:assembleDebug
```

Windows PowerShell 使用：

```powershell
.\gradlew.bat :app:assembleDebug
```

产物位于 `app/build/outputs/apk/debug/app-debug.apk`。安装并启动：

```bash
adb connect <TV_IP>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

App 启动后显示二维码和访问地址，例如 `http://<TV_IP>:8080/?pair=<一次性令牌>`。手机与电视需在同一局域网。

### Gradle 如何构建前端

`server/build.gradle.kts` 在 `processResources` 之前执行两个任务：

1. `webInstall`：在 `web/` 下执行 `npm ci`。
2. `webBuild`：在 `web/` 下执行 `npm run build`。

Vite 将产物直接写入 `server/src/main/resources/web`，随 APK 资源一起进入 classpath，由 Ktor 在 `/` 和 `/assets/*` 提供。该目录已加入 `.gitignore`，不要手工提交构建产物。

构建机没有 Node.js 时，Gradle 会给出明确错误。如果已有可用的前端构建产物，可以跳过前端构建：

```bash
./gradlew :app:assembleDebug -PskipWebBuild=true
```

`-PskipWebBuild=true` 只跳过 `npm ci` 和 `npm run build`，不会补建缺失的产物；没有产物时网页会在运行时因缺少资源而失败。

## 前端开发（`web/`）

首次安装依赖：

```bash
cd web
npm ci
```

常用命令：

| 命令 | 作用 |
| --- | --- |
| `npm run dev` | 启动 Vite 开发服务器，默认 `http://localhost:5173`，带热更新 |
| `npm run build` | 先运行 `vue-tsc --noEmit` 做类型检查，再执行 Vite 生产构建，输出到 `server/src/main/resources/web` |
| `npm run preview` | 预览生产构建，默认 `http://localhost:4173` |
| `npm test` | 运行 Vitest 单元测试 |
| `npm run test:watch` | 以监听模式运行 Vitest |
| `npm run e2e` | 运行 Playwright E2E；会启动 `npm run preview`，使用本机 Chrome |

运行 E2E 前需要先执行 `npm run build`，否则 `preview` 没有可用的构建产物。E2E 默认视口为 390x844，覆盖配置流程（厂商预设、自定义端点、模型拉取与失败回退）、四个底部 Tab 跳转、删除确认与自动切换、未保存提示。

配置页直接调用同源 `/api/profiles` 与 `/api/models`，设备状态来自 `/api/status`，控制与日志复用 WebSocket。Playwright E2E 通过 `page.route` 拦截这些接口，不依赖真实电视或真实 LLM 服务；接口字段变化时需同步 `web/src/api/profiles.ts` 与 `web/e2e/fake-server.ts`。

## 测试

JVM 测试：

```bash
# core 与 server 单元测试
./gradlew :core:test :server:test

# app 的 JVM 单元测试
./gradlew :app:testDebugUnitTest

# 全部 JVM 测试
./gradlew test
```

覆盖率报告：

```bash
./gradlew :core:jacocoTestReport :server:jacocoTestReport
./gradlew :app:jacocoTestReport
```

报告位置：

- core：`core/build/reports/jacoco/test/html/index.html`
- server：`server/build/reports/jacoco/test/html/index.html`
- app：`app/build/reports/jacoco/jacocoTestReport/html/index.html`

前端测试：

```bash
cd web
npm test
npm run e2e
```

测试数量与覆盖率基线见 `docs/COVERAGE.md`。真机验证记录见 `docs/REAL-DEVICE-VERIFICATION.md`。

## 文档

- 术语：`GLOSSARY.md`
- 定位声明：`docs/POSITIONING.md`
- 架构决策：`docs/adr/`
- 交付与故障排查：`docs/DELIVERY.md`
- 覆盖率：`docs/COVERAGE.md`
- 代码审查记录：`docs/CODE-REVIEW.md`
- 离线 E2E 报告：`docs/E2E-OFFLINE-REPORT.md`

开发流程与问题追踪约定见 `docs/agents/issue-tracker.md`。

## 许可证

本项目以 [MIT](LICENSE) 发布。

## 特别鸣谢

- [Mobile-Agent](https://github.com/X-PLUG/MobileAgent)（阿里通义实验室 mPLUG 团队）：多智能体 GUI 操作的设计范式——规划、进度管理、反思与记忆——深刻影响了本项目的 Agent 循环与 Reflector 设计。
- [肉包 Roubao](https://github.com/Turbo1123/roubao)（开源 AI 手机自动化助手）：用 Kotlin 重写 MobileAgent 框架、以 Shizuku 获取系统级权限，完整验证了「设备本地执行 Agent」这条技术路线；本项目的 TV 端形态由此而来。
- [Shizuku](https://github.com/RikkaApps/Shizuku)（RikkaApps）：让普通应用无需 Root 获得 ADB 级权限，本项目的方向键、截图与媒体状态等系统能力都建立在它之上；本项目固定使用 13.1.0 版本（之后的版本将 `newProcess` 改为私有）。
