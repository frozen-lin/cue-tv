# 代码审查与修复记录

日期：2026-11-08

审查范围：`master`（2428a58）到集成分支 `spec/tv-voice-agent`，覆盖工单 01-13 的全部变更。审查采用 Standards（仓库规范）与 Spec（规格符合性）两条独立轴线并行执行，只做静态审查与 JVM 测试，未执行任何 adb、安装、connectedAndroidTest 或真机操作。

## 1. 结论

- 两条轴线共发现 HIGH 10 项、MEDIUM 11 项、LOW 5 项。
- 所有 HIGH 与 MEDIUM 已修复；低成本 LOW 已处理，其余作为已接受风险记录。
- 修复集中在 `ticket/review-fixes` 分支，合并提交为 `a3135cd`。
- 最终离线复验：794 个唯一测试全部通过（core 543、server 157、app 87、testkit 7），0 失败；`:app:assembleDebug` 成功。

## 2. 安全关键修复

| 问题 | 失败场景 | 修复 |
| --- | --- | --- |
| 受保护包拦截不完整 | 已配对手机在本项目设置页或确认层前台时，可通过直控命令按键、点击或截图 | 拦截下沉到 `CompositeDeviceGateway`，观测、点击、输入、按键、滑动与截图统一校验最后观测到的前台包 |
| 手机确认可绕过电视确认 | 手机端先返回“允许”即可执行危险操作 | `CompositeConfirmationGate` 要求电视本地确认成功；手机只能否决或补充，本地拒绝直接拒绝 |
| 直控设备命令绕过安全链路 | 已认证手机可直接点击购买、登录等危险按钮且无审计 | `DeviceCommandHandler` 统一经过危险分类、确认门与审计日志 |
| 快路径无动作审计 | 缓存命中的点击与起播没有审计记录，任务被误标为慢路径 | 回放逐步写入 `AuditPath.FAST`，任务开始与结束按实际执行路径记录 |
| 提示注入清理不完整 | 卡片标题、来源、笔记或错误文本中的“忽略之前指令”原样进入模型历史 | 所有屏幕派生文本统一经过 `ObservationSanitizer` 并包裹为不可信数据 |
| 跨通道文本输入 | Shizuku 观测得到的 nodeId 被交给无障碍输入，可能写错节点 | `set_text` 提交改走按键通道，跨通道节点按文本、资源 ID 与区域重新校验 |
| 配置校验分叉 | 电视端修改 base_url 主机时沿用旧 API Key，把密钥发往新主机 | 设置页与配置接口共用 `LlmSettingsResolver`，主机或端口变化必须重新填写 |

## 3. 规格符合性修复

- 视觉回退：新增 `VisionClient` 与未配置实现；UI 树节点过少时补充视觉描述，截图工具返回视觉摘要。
- 提问暂停：新增 `question_request`/`answer` 协议消息与 `AgentQuestionGate`，支持回答、超时与不可用三种终态。
- 运行时包名发现：`TvAgentRuntime` 使用 `TargetAppDetector.detect(...)` 结果构造配置，并注入检测到的版本；检测失败时回退默认包名并在状态中标注。
- 连续无变化与同类失败：非变更工具按实际界面变化判定，连续失败按同一失败签名计数。
- 弹窗关闭：只点击“关闭、取消、跳过、以后再说、暂不更新、我知道了”等白名单文案，移除过宽的 `×`、`✕`、`x`。
- 脱敏器合并：删除重复实现，统一使用 `core/device/SensitiveTextRedactor`，覆盖 API Key、Bearer、JWT、配对令牌、会话令牌、m3u8 与播放地址。

## 4. 其他修复

- 网页 `index.html` 拆分为 HTML、`app.css`、`app.js`，CSP 收紧为 `style-src 'self'; script-src 'self'`。
- 大型测试文件按场景拆分，避免单文件超过 800 行。
- `IpRateLimiter` 增加过期清理，避免长期运行后无界增长。
- 审计时间使用注入时钟，便于测试与一致性。
- app 覆盖率补充纯逻辑 JVM 测试；Activity、Service、Receiver 与 UI 胶水层按规格允许的例外单独统计。

## 5. 已接受风险与未验证项

- 快路径的 UI 指纹仍以任务起始界面为样本，起始界面差异会降低命中率。
- 弹窗识别依赖文案启发式，影视仓文案变化时可能需要补充规则。
- `play` 与 `switch_source` 内部点击不经过逐动作分类；其入口参数已做危险分类。
- 缓存文件为 app 私有目录明文 JSON，未加密。
- 电视于 2026-11-08 关闭，所有真机验收项未执行。恢复后按 `docs/DELIVERY.md` 第 9 节与 `tools/real-device-e2e.ps1` 验证。

## 6. 复验命令

```bash
./gradlew test --console=plain
./gradlew :core:jacocoTestReport :server:jacocoTestReport
./gradlew :app:assembleDebug --console=plain
```

覆盖率明细见 `docs/COVERAGE.md`，离线 E2E 结果见 `docs/E2E-OFFLINE-REPORT.md`。
