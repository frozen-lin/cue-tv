# 07: 多源换源、黑屏检测与 VIP 跳过

**What to build:** 详情页通过“快速搜索”列出其他来源；系统按顺序尝试来源，遇到黑屏、无播放状态、VIP/会员/登录/购买提示时跳过，最终报告可用源；换源过程在网页可见。

**Blocked by:** 06（搜索结果选择、详情页、起播与播放控制）

**Status:** ready-for-agent

- [ ] 首个源黑屏时，系统自动选择下一个可用源并起播。
- [ ] 识别到“VIP/会员/登录/购买”文本的源被跳过，不进入付费流程。
- [ ] 换源过程在网页显示已尝试的源、跳过原因和最终源。
- [ ] 所有源都失败时，网页显示明确失败原因，不无限重试。
- [ ] 黑屏判定结合截图、UI 树和媒体状态，不只看单一信号。

## Comments

### 2026-11-08 实现与离线验证

- 新增快速搜索来源枚举：真实影视仓 `mGridView` + `tvName` + `tvSearchWord`，以及 mockapp `mock_source_item_*` 来源面板；空状态识别“没有找到可以尝试选词重搜”。
- 新增 VIP/登录/购买保守分类：动作短语、可点击短标签、来源名称命中才阻断；普通“会员介绍”“会员可享受高清画质”不误判。
- 新增多信号黑屏判定：截图、UI 树有效内容、媒体状态三类信号中至少两个成立才判定失败；媒体 PLAYING/PAUSED/BUFFERING 时不因截图黑屏误判。
- `PlaybackOrchestrator` 集成有界换源：默认最多 6 个来源、单源 20 秒、换源总超时 120 秒；黑屏/无播放/VIP/登录/购买时跳过，控制权丢失立即取消。
- 新增结构化错误码 `SOURCE_BLOCKED`、`NO_USABLE_SOURCE`、`ALL_SOURCES_FAILED`；不无限重试。
- 协议 `PlaybackStateDto` 新增 `attemptedSources`、`finalSource`；网页展示已尝试来源、跳过原因和最终来源，全部使用 `textContent`。
- 复用 `SensitiveTextRedactor` 脱敏来源名、说明和最终来源；测试快照与 WebSocket 载荷不含播放地址、m3u8、token。
- 离线验证：`./gradlew test` 通过（core 225、server 96、app 34、testkit 6，共 361 条）；`./gradlew :app:assembleDebug` 成功；core 行覆盖率 85.2%，server 行覆盖率 86.7%，合计约 85.6%。
- 因电视关闭，真机项未执行：快速搜索入口真实点击、真实来源切换与 tvSite 变化确认、Surface 渲染黑屏与真黑屏区分、真实 VIP/登录/购买页面跳过、真实媒体状态读取、网页在电视环境下的展示。

#### 电视恢复后真机验证清单

1. 在影视仓详情页确认 `tvQuickSearch` 可点击，点击后快速搜索页出现 `mGridView` + `tvName` 来源列表。
2. 起播首个来源，确认黑屏时 Agent 自动返回详情页、打开快速搜索并选择下一个来源。
3. 确认选择来源后 `tvSite` 文本变化，且没有使用过期 nodeId 点击。
4. 使用 Surface 渲染源验证：截图黑屏但媒体状态为 PLAYING 时不误判、不换源。
5. 使用真实黑屏源验证：截图黑屏且媒体状态非播放时跳过并换源。
6. 使用 VIP/登录/购买源验证：只记录跳过原因，绝不点击支付、登录、购买按钮。
7. 确认换源进度在网页显示已尝试来源、跳过原因和最终来源。
8. 所有来源失败时网页显示 `NO_USABLE_SOURCE` 或 `ALL_SOURCES_FAILED`，且不无限重试。
9. 检查日志、网页和审计记录，确认不含播放地址、m3u8、token、tvPlayUrl 原文。

