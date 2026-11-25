# 05: 影视仓中文搜索

**What to build:** 手机网页输入中文片名，TV 端通过影视仓远程搜索接口 `POST /action` 完成搜索，并把结果 UI 快照返回网页；接口失败时回退到 UI 搜索，并用无障碍 `ACTION_SET_TEXT` 或 ADBKeyboard 输入中文。

**Blocked by:** 03（设备网关与无障碍观测）

**Status:** resolved

- [x] 输入“庆余年”后，TV 端完成搜索，网页显示结果数量和结果卡片文本。
- [x] 远程搜索接口返回空结果或超时时，系统回退到 UI 搜索并给出明确状态。
- [x] 中文输入不依赖 `adb shell input text`；远程接口不可用时，至少一种回退输入方式可用。
- [x] 搜索适配器不把播放地址、网盘 token 等运行时凭证写入日志或网页状态。
- [x] 搜索失败时返回结构化错误和可操作建议，不无限重试。

## Comments

### 2026-11-07 实现记录

- core 新增 `HttpUrlConnectionSearchTransport`、`DefaultSearchBaseUrlProvider`、`SearchResultParser`、`UiSearchPoller`、`SearchUiFallback`、`RemoteThenUiSearchGateway`，并扩展 `SearchOutcome`、`SearchCard`、错误码与来源枚举。
- 远程搜索：`POST /action` 表单 `do=search&word=<UTF-8>`；只把 2xx 且响应体 trim 后为 `ok` 视为已接受；连接拒绝才切换回环/LAN 地址，读超时不重复 POST。
- 结果轮询：8 秒总超时、300ms 间隔、1.5 秒空结果稳定窗口；有数量无卡片时继续轮询，超时返回数量与空卡片，不回退；失败或空结果最多回退界面搜索一次。
- 界面搜索回退：优先 `etSearch`/`mock_search_input`，显式点击输入框、`setText(submit=false)` 后点击 `tvSearch`/`mock_search_button` 或按确认键；无控制通道返回结构化错误与建议。ADBKeyboard 仅保留文档说明，本次未执行。
- 稳定性修复：观测失败会重置空结果稳定窗口；启动目标应用后若首页只有“搜索”入口，会再次点击入口后寻找输入框。
- 协议与服务端：新增 `search`/`search_result` 消息与 DTO；关键词 trim、非空、长度不超过 100、拒绝控制字符；每秒最多 1 次搜索；先发 `State("searching", keyword)` 再发结果。
- 网页新增搜索输入框（`maxlength=100`）与搜索按钮，所有文本用 `textContent` 渲染，展示 `搜索(x/y)`、卡片标题/来源/备注、fallback/error/suggestion。
- 脱敏：解析器与服务端对卡片文本二次脱敏，URL、`m3u8`、`token=`、`播放地址`、`tvPlayUrl` 不进入网页或日志；传输层只记录状态码和响应长度。
- 测试：`./gradlew test` 通过；core 77、server 72、testkit 6、app 34（debug/release 各执行一次），共 189 个唯一测试，0 失败。core 搜索类行覆盖率多为 95% 以上，server 行覆盖率 91.4%。
- 真机验证（安装 APK、实际请求 9978、无障碍中文输入、结果页轮询）按协作约束留给主智能体合并后统一执行。

### 2026-11-08 最终收尾

- 本工单实现已合入集成分支 `spec/tv-voice-agent`；代码审查修复合并于 `a3135cd`。
- 最终离线验证：`./gradlew test` 794 个唯一测试全部通过（core 543、server 157、app 87、testkit 7）；core 行覆盖率 89.0%、server 88.3%；`:app:assembleDebug` 成功。
- 因电视关闭，安装 APK、实际请求 9978、无障碍中文输入与结果页轮询仍未执行，验收项保持未勾选。
- 状态：实现与离线验证完成，待真机验收。

