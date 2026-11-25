# 04: 模型目录客户端与服务端接口

**What to build:** 增加从 OpenAI 兼容端点拉取模型目录的能力：core 客户端、服务端 `POST /api/models`、10 分钟缓存、错误映射和安全边界。

**Blocked by:** 03（已保存档案的 Key）；临时 Key 路径可以先开始

**Status:** resolved

- [ ] `GET {endpoint}/models` 客户端：Bearer、超时、不跟随重定向、响应大小上限、错误映射。
- [ ] 解析 `data[].id`，只返回模型 id；空列表和异常响应有明确错误。
- [ ] 服务端接口接受临时 Key 或档案 id；已保存档案使用加密 Key。
- [ ] 按档案缓存 10 分钟；手动刷新绕过缓存。
- [ ] 复用会话、同源、局域网和限流校验；不记录 Key。
- [ ] 本地端点允许无 Key。
- [ ] DeepSeek 使用 `https://api.deepseek.com`（无 `/v1`）和 `GET /models`。
- [ ] 硅基流动拉取时传 `sub_type=chat`，降低非对话模型噪声。
- [ ] DashScope 兼容 `/models` 失败时回退原生 `https://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/api/v1/models` 并传 `capabilities=TG`，或手输；智谱直接走手输回退。
- [ ] MiniMax 使用 `https://api.minimax.cn/v1`（中国）或 `https://api.minimax.io/v1`（国际）。
- [ ] 本地端点无认证时不发送 Authorization 头。
- [ ] core/server 测试覆盖成功、401、超时、非法 JSON、超大响应和缓存。

## Comments

- 暂无。

## 备注（官方文档细化）

- DashScope：列表接口按地区不同，美国为 `https://dashscope-us.aliyuncs.com/api/v1/models`（不带 WorkspaceId）；没有 `type` / `modality` 查询参数，筛对话用 `capabilities=TG`；分页用 `page_no` / `page_size`，返回 `output.total`。兼容模式只有 `/compatible-mode/v1/chat/completions`，没有 `/models`。
- BigModel：没有模型列表接口；baseUrl 官方示例带或不带尾斜杠都可；`temperature` 区间为 (0,1)。
- vLLM：`--api-key` / `VLLM_API_KEY` 只保护 `/v1`、`/v2`、`/inference`、`/cohere` 前缀；`GET /v1/models` 官方只说明列出模型，没有分页和类型过滤细节。

### 2026-11-08 集成收尾

- 分支 `ticket/04-model-catalog`（`8562116`）已合入集成分支，合并提交 `5e20074`。
- 验证：`./gradlew test`、`./gradlew :app:assembleDebug`、`npm run build` 全部通过；core 行覆盖率 89.72%，server 88.39%。
- 上游拉取失败统一返回 HTTP 200，前端按 `manualInput/code/message` 处理；未做真机验证（电视正在使用）。
