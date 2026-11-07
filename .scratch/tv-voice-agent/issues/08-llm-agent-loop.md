# 08: LLM Agent 慢路径

**What to build:** 用户在网页输入自然语言任务，TV 端 Agent 通过 OpenAI 兼容 LLM 进行工具调用循环，观察 UI、执行动作、处理多轮上下文，直到完成或失败；支持取消、步数上限、总超时和明确错误。

**Blocked by:** 06（搜索结果选择、详情页、起播与播放控制）、07（多源换源、黑屏检测与 VIP 跳过）

**Status:** resolved

- [ ] 输入“打开影视仓搜索庆余年并播放”后，Agent 自主完成搜索、选源和起播，并返回完成摘要。
- [ ] Agent 每一步动作后重新观测 UI；连续 3 次无变化或连续 3 次同类失败时停止。
- [ ] 支持“换一个源”“播放第三集”“暂停”这类追加指令，能引用上一轮上下文。
- [ ] 用户可以取消任务；取消后不再执行新动作，并返回取消状态。
- [ ] LLM 返回 401、超时或不支持工具调用时，网页显示明确错误；不支持工具调用时回退到 JSON 输出解析。

## Comments

### 2026-11-08 实现与离线验证

- 已实现 `core/agent` 慢路径：Manager 规划、Executor 工具决策（native tool calling + JSON 回退）、确定性 A/B/C 反思、可选 Notetaker、不可变状态池、8 条观测与 6 轮对话裁剪、30 步/5 分钟/连续 3 次无变化或失败上限、取消与危险动作确认门。
- 已实现 `OpenAiCompatibleLlmClient`：`/chat/completions`、`tools`、`tool_choice=auto`、`temperature=0`、`HttpURLConnection`、错误映射与脱敏日志；测试断言日志不含 API Key。
- 已接入 WebSocket：文本任务启动 Agent、`agent_step` 进度、`confirm_request`/`confirm`、`cancel` 真正取消、`task_done` 与结构化 `error`；Agent 与播放任务互斥；会话保留最近 6 轮上下文；网页新增 Agent 步骤、取消按钮和确认弹层。
- 离线验证：`./gradlew test --console=plain` 通过（core 361、server 109、testkit 6、app 34，共 510 个唯一测试；Gradle 因 app debug/release 重复执行共 544 次）。
- 覆盖率：core 行 88.6%、指令 87.7%、分支 68.0%；server 行 86.2%、指令 79.6%、分支 68.0%。
- `./gradlew :app:assembleDebug --console=plain` 成功。
- 因电视关闭，真机项未执行：未做 adb、install、connectedAndroidTest、Espresso 或任何设备操作；上述验收项保持未勾选，不声称真机通过。
- 风险：不同 LLM 供应商的工具调用格式可能存在差异；确认门 15 秒超时和电视端确认层的实际交互需真机验证；影视仓真实 UI 变化可能影响提示词与工具选择。

### 2026-11-08 复审修复与复验

- 修复坐标点击绕过危险分类：坐标必须命中当前观测节点，危险分类同时检查命中节点、祖先与后代文案；`set_text(submit=true)` 检查焦点控件。
- 修复控制权与并发：Agent 取消条件包含控制权归属；Agent 与播放任务共用设备任务登记；Agent 运行期间手动设备指令返回失败，网页设备与播放按钮禁用。
- 修复超时与取消边界：工具执行受总超时约束；Notetaker 超时保留旧笔记。
- 加固 LLM 响应解析：非对象 `choices`/`message`/`tool_calls` 安全降级；拒绝跟随 3xx 重定向，避免认证头泄露到其他主机。
- 明确 `switch_source` 限制：07 未暴露排除来源接口，当前来源仍可用时可能重新选择同一来源。
- 复验：`./gradlew test --console=plain` 通过，557 次测试执行（core 373、server 110、testkit 6、app 68），0 失败、0 错误、0 跳过。
- 复验覆盖率：core 行 88.7%、指令 87.8%、分支 68.6%；server 行 86.4%、指令 79.8%、分支 68.1%；总体行覆盖率约 88.2%。
- `./gradlew :app:assembleDebug --console=plain` 成功。
- 因电视关闭，真机项未执行：未做 adb、install、connectedAndroidTest、Espresso 或任何设备操作；验收项保持未勾选，不声称真机通过。

### 2026-11-08 审查问题统一修复

- 视觉回退：新增 `VisionClient` 与未配置实现，观察节点过少时补充视觉描述，截图工具返回视觉摘要。
- 提问暂停：新增 `question_request`/`answer` 协议消息与 `AgentQuestionGate`，支持回答、超时与不可用三种终态，超时返回 `USER_INPUT_TIMEOUT`。
- 快路径审计：任务开始/结束/错误与缓存回放步骤统一记录 `AuditPath.FAST`/`SLOW`，使用注入时钟。
- 失败检测：非变更工具按实际变化判定 `noChange`，连续失败按同一失败签名计数。
- 提示注入：回合、历史、笔记与错误文本统一净化并包裹为不可信数据。
- 复验：`./gradlew test :app:assembleDebug --console=plain` 通过，core 543、server 157、app 87（debug/release 去重），共 787 个测试，0 失败、0 错误、0 跳过。

### 2026-11-08 最终收尾

- 本工单实现与审查修复已合入集成分支 `spec/tv-voice-agent`；最终修复合并于 `a3135cd`。
- 最终离线验证：`./gradlew test` 794 个唯一测试全部通过（core 543、server 157、app 87、testkit 7）；core 行覆盖率 89.0%、server 88.3%、core+server 合计 88.8%；`:app:assembleDebug` 成功。
- 真实 LLM 供应商、工具调用兼容性、电视确认层交互与影视仓真实 UI 变化仍未在真机上验证，验收项保持未勾选。
- 状态：实现与离线验证完成，待真机验收。

