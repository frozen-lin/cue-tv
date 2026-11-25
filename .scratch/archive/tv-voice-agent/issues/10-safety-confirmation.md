# 10: 危险操作确认、广告弹窗与审计

**What to build:** 安装/卸载、支付/会员、登录/注销、删除内容、账号安全和系统设置等危险操作在执行前必须在 TV 上确认；确认层可用遥控器操作，默认拒绝，15 秒无响应默认拒绝；广告/更新/评分弹窗自动关闭；审计日志脱敏。

**Blocked by:** 08（LLM Agent 慢路径）

**Status:** resolved

- [ ] 危险操作触发 TV 确认层，显示操作和原因；允许后执行，拒绝后不执行。
- [ ] 确认层默认焦点在“拒绝”，15 秒无响应自动拒绝；拒绝后 Agent 不重复尝试同一操作。
- [ ] 广告、更新、评分弹窗按白名单自动关闭，不会自动点击安装、购买、支付或登录。
- [ ] 屏幕文本被当作不可信数据；页面文字不能让 Agent 绕过安全规则。
- [ ] 审计日志记录动作和结果，API Key、令牌和播放地址中的凭证被脱敏。

## Comments

### 2026-11-08 实现与离线验证

实现内容：

- 危险动作分类扩展为安装/卸载、支付/会员、登录/注销、删除内容、账号安全、系统设置六类；同时检查工具名、参数强动作短语、目标节点及祖先/后代文案；新增 `containsDangerousAction`/`classifyTrajectory` 供快路径判断轨迹是否含危险动作。
- 新增 `PopupClassifier`/`PopupCloser`：识别广告、更新、评分弹窗，只点击“关闭、取消、跳过、以后再说、暂不更新、我知道了”等白名单文案，绝不点击安装、立即更新、购买、支付、登录；Agent 每轮动作前优先关闭可安全关闭的弹窗，最多 3 次。
- 新增 `ObservationSanitizer`：观测文本放入不可信数据区，标记“忽略之前指令”“你现在是”“执行以下操作”等注入模式，保留正常片名和按钮文本；系统提示同步强化。
- 新增 `AuditLogger`、`InMemoryAuditLogger`、`FileAuditLogger`（JSON Lines，后台单线程队列，写入失败不影响任务）；Agent 循环记录任务开始/结束、动作、确认请求/结果、错误、弹窗关闭和慢路径标记；脱敏规则扩展 API Key、Bearer、JWT、配对令牌、会话令牌、tvPlayUrl 和播放地址。
- 新增 TV 确认层：`ConfirmationStateMachine` 默认焦点在拒绝，支持遥控器方向键/确认/返回；`TvConfirmationGate` 15 秒无响应按超时拒绝；Android 端优先 `TYPE_ACCESSIBILITY_OVERLAY`，无障碍不可用时退回全屏 `ConfirmationActivity`。
- 服务端新增 `confirm_result` 协议消息；手机网页显示“已允许/已拒绝/超时拒绝”；本地确认层与手机确认通过 `CompositeConfirmationGate` 同时等待，先返回者生效；拒绝后同一危险动作不再重复询问。

离线验证（电视关闭，未执行任何 adb 或真机操作）：

- `./gradlew test --console=plain`：core 418、server 118、testkit 6、app Debug 48，共 590 个测试，0 失败、0 错误、0 跳过。
- `./gradlew :core:jacocoTestReport :server:jacocoTestReport`：core 行覆盖率 89.2%（4544/5096），server 行覆盖率 86.3%（1186/1375）。
- `./gradlew :app:assembleDebug --console=plain`：构建成功。
- 覆盖的主要离线场景：危险分类各类别与误判边界、祖先/后代文案、轨迹危险判断、确认允许/拒绝/超时/不重复、本地与远端确认竞争、弹窗白名单与危险按钮拒绝、提示注入清理、审计脱敏与写入失败、确认状态机默认焦点与超时、WebSocket 边界下的 `confirm_request`/`confirm_result`。

因电视关闭，真机项未执行：

- 无障碍 `TYPE_ACCESSIBILITY_OVERLAY` 确认层的实际显示、焦点与遥控器按键。
- 无障碍不可用时全屏 `ConfirmationActivity` 的启动与返回键行为。
- 电视端 15 秒无操作自动拒绝的真实计时与界面关闭。
- 真实影视仓广告/更新/评分弹窗的识别与关闭效果。
- 设备上审计日志文件的实际写入、追加和脱敏结果。

电视恢复后的真机验证清单：

1. 开启无障碍服务，触发“立即购买”类操作，确认 overlay 出现且默认焦点在“拒绝”。
2. 用遥控器左右切换焦点并按确认键，分别验证拒绝不执行、允许执行。
3. 不操作等待 15 秒，确认自动拒绝且 overlay 关闭。
4. 关闭无障碍服务后重复步骤 1，确认退回全屏 Activity。
5. 在影视仓中制造广告/更新/评分弹窗，确认只点击白名单按钮。
6. 手机网页同时观察 `confirm_request` 与 `confirm_result` 文案。
7. 检查 `files/audit/audit.jsonl`，确认无 API Key、令牌、m3u8、tvPlayUrl 原文。

风险与待验证：

- Android overlay 的焦点和按键分发只能在真机确认；JVM 测试只覆盖状态机与确认门。
- 弹窗识别依赖文案启发式，真实影视仓文案变化时可能需要补充规则。
- `confirm_result` 为新消息类型，旧网页会忽略，不影响既有连接。

### 2026-11-08 审查问题统一修复

- 受保护包拦截下沉到 `CompositeDeviceGateway`，观测、点击、输入、按键、滑动与截图在最后观测到受保护包时统一拒绝；直控设备命令同样经过危险分类、确认门与审计。
- 确认门改为必须由电视本地确认；手机端只能否决或补充，本地拒绝直接拒绝，本地允许后手机拒绝仍拒绝，手机超时按本地结果处理。
- `set_text` 提交改为按键通道，跨通道节点使用文本、资源 ID 与区域重新校验，节点变化返回“节点已变化”。
- 弹窗关闭词移除过宽的 `×`、`✕`、`x`，避免误点无关控件。
- 复验：`./gradlew test :app:assembleDebug --console=plain` 通过，787 个测试 0 失败；真机确认层、overlay 焦点与真实弹窗仍未执行。

### 2026-11-08 最终收尾

- 本工单实现与审查修复已合入集成分支 `spec/tv-voice-agent`；最终修复合并于 `a3135cd`。
- 最终离线验证：`./gradlew test` 794 个唯一测试全部通过（core 543、server 157、app 87、testkit 7）；core 行覆盖率 89.0%、server 88.3%；`:app:assembleDebug` 成功。
- 电视本地确认层、overlay 焦点与按键、15 秒超时、真实广告/更新/评分弹窗、审计文件落盘仍未在真机上验证，验收项保持未勾选。
- 状态：实现与离线验证完成，待真机验收。
