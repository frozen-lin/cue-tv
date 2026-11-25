# 多 LLM 配置档案与手机网页重做

Status: ready-for-agent

## 问题陈述

手机扫码后的网页是一根竖直长页，状态、配置、发送、搜索、播放、Agent、设备控制和日志 8 个面板依次堆叠。LLM 配置只有 `base_url`、`API Key`、`模型` 三个手输框，模型名要靠记忆输入；只能保存一份配置，换厂商就要重填全部字段。

用户希望参考常见 LLM 客户端的配置体验：内置厂商预设、多份可切换的配置档案、填完 Key 自动拉取模型并用 chip 选择。

## 解决方案

手机网页整页重做，按任务分成四个底部 Tab：控制、设备、配置、日志。视觉改为真黑底、明度分层、白色反色主按钮的深色风格。

配置领域从单份 `LlmSettings` 改成多份「配置档案」：

- 内置厂商预设提供名称、端点、推荐模型和申请 Key 的入口。
- 每份档案独立保存端点、加密 API Key 和模型，同一时间只有一份生效。
- 模型由服务端代拉 `GET {endpoint}/models`，按档案缓存 10 分钟；失败时保留缓存并允许手输。
- 本地端点允许空 API Key；云端端点必须填写。
- 修改端点主机或端口后必须重新填写 API Key。

TV 设置页只编辑当前生效档案；没有任何档案时允许创建「默认配置」。

不做旧配置迁移。

## 用户故事

1. 作为手机用户，我希望扫码后看到按任务分组的四个 Tab，而不是一页堆 8 个面板。
2. 作为手机用户，我希望在控制页输入任务、搜索影视仓，并看到当前任务与 Agent 步骤。
3. 作为手机用户，我希望空的结果面板自动收起，页面不再越用越长。
4. 作为手机用户，我希望在设备页查看 Shizuku、无障碍、影视仓和 IP 状态，并用遥控按钮控制电视。
5. 作为手机用户，我希望在配置页一眼看到当前生效的档案，以及所有其他档案。
6. 作为手机用户，我希望从内置厂商预设创建档案，不用手输 base_url。
7. 作为手机用户，我希望同一厂商可以保存多份档案，例如公司 Key 和家里 Key。
8. 作为手机用户，我希望填完 Key 后自动拉取模型，并用 chip 网格单选。
9. 作为手机用户，我希望模型列表默认只显示对话模型，并能切换显示全部。
10. 作为手机用户，我希望拉取失败时保留缓存并允许手输模型名。
11. 作为手机用户，我希望点档案卡片立即切换生效，编辑入口独立。
12. 作为手机用户，我希望删除生效档案时先确认，确认后自动切换到下一份。
13. 作为手机用户，我希望有未保存改动时离开编辑页会提示。
14. 作为手机用户，我希望本地端点可以不填 API Key。
15. 作为手机用户，我希望修改端点主机后必须重新填写 Key，避免旧 Key 被发到新主机。
16. 作为手机用户，我希望切换档案后 Agent 立即使用新模型。
17. 作为电视用户，我希望 TV 设置页能编辑当前档案；没有档案时能创建默认档案。
18. 作为维护者，我希望每份档案的 Key 独立加密，接口和日志不出现明文。
19. 作为维护者，我希望模型目录接口复用现有会话、同源、局域网和限流校验。
20. 作为开发者，我希望前端有构建步骤、单元测试和 Playwright 覆盖配置流程。
21. 作为开发者，我希望 core 和 server 的核心逻辑有单测，覆盖率不低于 80%。

## 实现决策

### 领域模型

- `LlmProfile(id, name, providerId?, endpoint, apiKey, model)`，另有 `activeProfileId`。
- 厂商预设是代码内置目录，分三组：国内主流、本地推理、自定义端点。
- 模型目录来自 `GET {endpoint}/models`，只信任返回的模型 id。
- 术语以 `GLOSSARY.md` 为准：配置档案、厂商预设、生效档案、端点、模型目录、本地端点。

### 存储

- 档案列表存 SharedPreferences；每份 API Key 用 Android Keystore 的 AES-256-GCM 加密。
- 不做旧配置迁移；首次启动清理旧的单份配置键。
- 删除生效档案后自动切换到列表第一份；删完则回到未配置。
- 本地端点允许空 Key；云端端点必须非空。
- 端点主机或端口变化时，不允许复用旧 Key。

### 服务端接口

- `GET /api/profiles`：返回档案摘要，不含明文 Key。
- `POST /api/profiles`：创建并激活。
- `PUT /api/profiles/{id}`：更新并激活。
- `POST /api/profiles/{id}/activate`：切换生效。
- `DELETE /api/profiles/{id}`：删除。
- `POST /api/models`：用临时 Key 或已保存 Key 拉取模型 id；按档案缓存 10 分钟。
- 所有接口复用现有会话 Cookie、局域网、同源和限流校验；限制请求体大小；不跟随重定向；不记录 Key。

### 厂商差异（2026-11-08 核查）

- DeepSeek：baseUrl `https://api.deepseek.com`（官方无 `/v1`），`GET /models` 可用。
- 阿里百炼：兼容模式 `/models` 官方未记载；回退到原生 `GET https://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/api/v1/models`（美国为 `https://dashscope-us.aliyuncs.com/api/v1/models`，不带 WorkspaceId），用 `capabilities=TG` 筛对话模型，分页 `page_no`/`page_size`，仍失败则手输。
- 硅基流动：`GET /v1/models`，支持 `sub_type=chat`。
- 智谱：官方未提供 `/models`，使用手输回退；baseUrl 为 `https://open.bigmodel.cn/api/paas/v4`，官方示例带或不带尾斜杠都可，`temperature` 区间为 (0,1)。
- Moonshot：`GET /v1/models` 可用。
- MiniMax：国际 `https://api.minimax.io/v1`，中国 `https://api.minimax.cn/v1`；`api.minimaxi.com` 和 `api.minimax.chat` 不是当前官方写法。`GET /v1/models` 返回 `MiniMax-M3.1-Flash`、`MiniMax-M3`。
- Ollama / LM Studio / vLLM：`GET /v1/models`，本地默认无认证；vLLM 可用 `--api-key` 或 `VLLM_API_KEY` 开启鉴权，只保护 `/v1`、`/v2`、`/inference`、`/cohere` 前缀。
- 模型过滤仍以名称为主；硅基流动可以额外传 `sub_type=chat` 降低噪声。

### 手机网页

- Vue 3 + TypeScript + Vite 8 + Tailwind CSS 4，包管理器用 npm。
- 不引入路由库和 Pinia，用组合式状态。
- 底部四个 Tab，默认停在控制。
- 控制页：顶部任务输入，下面按当前任务、搜索结果、播放、Agent 步骤排列，空面板收起。
- 设备页：运行时状态、遥控 D-pad、诊断按钮。
- 配置页：生效档案摘要、其他档案列表、全屏编辑页。
- 日志页：消息记录。
- 配置流程：新增 → 厂商宫格 → 编辑页（名称、端点、Key、模型、测试、保存并启用）。
- 模型 chip 单选，支持筛选和「显示全部」；推荐模型和本地模型带标签。
- 视觉采用 true-black-flat：真黑底、明度分层、白色反色主按钮；信号蓝只用于状态和数据，不用于按钮、Tab 和导航。
- 先用 mock 适配层跑通原型，再接真实接口。

### 构建

- `web/` 是独立前端工程；Gradle 的 `processResources` 依赖 `npm ci && npm run build`。
- 构建产物写入 `server/src/main/resources/web` 并加入 gitignore。
- Ktor 静态资源改为服务 Vite 产物；CSP 增加 `font-src 'self'`，保持 `script-src 'self'` 和 `style-src 'self'`。
- 旧 `app.js`、`app.css` 和手写 `index.html` 在前端接入后删除。

### 测试

- core 与 server 写单测和集成测试，覆盖率不低于 80%。
- Playwright 覆盖配置流程和关键 Tab 跳转；使用 mock 适配层，避免依赖真实电视。
- 真机验收清单：扫码、创建档案、拉取模型、切换生效、删除、Agent 使用新档案。

## 非目标

- 不接 Anthropic Messages 或 Gemini 原生协议。
- 不做多 provider 同时启用、主备降级或按任务路由。
- 不显示价格倍率、上下文长度等接口不提供的信息。
- 不做旧配置迁移。
- 不改变发送、搜索、播放、Agent 和设备控制的业务行为。

## 开放问题

- 厂商差异已核查，见上；DashScope 兼容模式 `/models` 和智谱 `/models` 仍缺少官方明确说明，统一按「失败则手输」处理。

## 验收标准

- 手机网页四个 Tab 可用，配置流程从新增到生效能完整走通。
- 多份档案可保存、切换、删除；同一时间只有一份生效。
- 模型从 `/models` 自动拉取并缓存；失败可手输。
- 本地端点可空 Key；云端端点强制 Key；修改主机强制重填 Key。
- API Key 只写不读，接口和日志无明文。
- TV 设置页可编辑当前档案；无档案可创建默认档案。
- core 和 server 覆盖率 80% 以上；Playwright 配置流程通过。
