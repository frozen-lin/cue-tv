# 09: 成功路径缓存（快路径）

**What to build:** 成功完成的任务路径保存为脚本；相似意图优先回放脚本，失败时回到 Agent 慢路径；应用版本或 UI 指纹变化时缓存失效；网页显示快路径命中、回退还是慢路径。

**Blocked by:** 08（LLM Agent 慢路径）

**Status:** resolved

- [ ] 一次成功任务后，相同或相似意图的第二次执行走快路径，耗时明显低于第一次。
- [ ] 快路径回放时每步重新解析节点，不盲目点击旧坐标；任何一步失败立即回退慢路径。
- [ ] 影视仓版本变化或 UI 指纹不匹配时，缓存自动失效，不执行错误动作。
- [ ] 包含危险动作或超过 20 步的轨迹不写入缓存。
- [ ] 网页状态区显示本次是快路径命中、回退还是慢路径。

## Comments

2026-11-08 实现与离线验证：

- 新增 `core/.../cache`：`TaskCacheEntry`、`CachedStep`、`CachedSelector`、`ExpectedAnchor`、`TaskCacheEnvironment`、`TaskCacheStore`（内存与原子写文件实现）、`TaskCacheMatcher`（token Jaccard + 命令关键词，不调用 LLM）、`TaskCacheReplayer`、`UiFingerprint`、`DefaultTaskCache`。
- `AgentLoop` 集成快路径：命中回放成功返回 `fast_path_hit`；回放任一步失败立即标记 `fast_path_fallback` 并回到慢路径；未命中为 `slow_path`。慢路径成功且步数不超过 20、每步成功、无危险动作时才保存；版本或 UI 指纹变化会清空缓存。
- 协议 `agent_step` 增加 `path`/`cacheStatus`（默认 null，向后兼容）；网页 Agent 状态区显示快路径命中、回退或慢路径；不展示缓存路径、播放地址或令牌。
- app 运行时注入 `FileTaskCacheStore`（files dir），目标应用版本来自 `PackageManager`。
- 离线验证：
  - `./gradlew test --console=plain`：core 442 项、server 114 项、testkit 6 项、app 34 项，共 596 项，全部通过。
  - `./gradlew :app:assembleDebug --console=plain`：成功。
  - 覆盖率：core 行 88.6%、分支 67.1%；cache 包行 86.2%；server 行 86.4%、分支 68.1%。
- 复审修复（2026-11-08）：快路径回放每步重新执行危险动作分类，命中即回退；缓存落盘前拒绝含凭证的意图/变量；选择器与锚点不再写入含片名的文本；移除 play 的旧 cardNodeId；回退后重新观测失败直接返回设备不可用；取消不计为缓存失败；回放受总超时约束；缓存写入失败不影响任务结果；网页状态只在发送新指令时清空。
- 剩余风险：UI 指纹仍以任务起始界面为样本，起始界面差异会降低命中率；SensitiveTextRedactor 无法覆盖所有裸凭证；play/switch_source 内部点击不经过逐动作分类；缓存文件为 app 私有目录明文 JSON，未加密。
- 因电视关闭，真机项未执行：快路径与慢路径的实际耗时对比、真实影视仓 UI 指纹稳定性、影视仓版本升级后的失效行为、真实界面上的选择器重定位、回放失败后的实际回退体验。

2026-11-08 合并 `spec/tv-voice-agent` 后复验：

- 解决 `AgentLoop`、`TvAgentRuntime`、`TvAgentController`、`AgentCommandHandler`、`TvAgentServerTest` 的冲突，保留工单 09 的缓存参数与工单 10/11 的审计、确认、设置、恢复逻辑。
- `./gradlew test --console=plain`：core 520 项、server 143 项、testkit 6 项、app 134 项，共 803 项，全部通过。
- `./gradlew :app:assembleDebug --console=plain`：成功。
- 覆盖率：core 行 89.2%、分支 67.5%；cache 包行 86.2%、分支 58.8%；server 行 87.7%、分支 67.2%。
- 真机项仍未执行，结论同上。

### 2026-11-08 最终收尾

- 本工单实现与复审修复已合入集成分支 `spec/tv-voice-agent`；代码审查修复合并于 `a3135cd`。
- 最终离线验证：`./gradlew test` 794 个唯一测试全部通过（core 543、server 157、app 87、testkit 7）；core 行覆盖率 89.0%、server 88.3%；`:app:assembleDebug` 成功。
- 快慢路径耗时对比、真实 UI 指纹稳定性、版本升级失效与回退体验仍未在真机上验证，验收项保持未勾选。
- 状态：实现与离线验证完成，待真机验收。

