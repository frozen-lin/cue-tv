# 采用 Shizuku + 无障碍混合控制通道

Status: accepted

电视上的第三方 App 无法通过公开 API 注入按键或读取其他应用界面。我们决定以 Shizuku 提供的 shell 权限作为主控制通道（按键、启动应用、截图、UI dump），以无障碍服务作为辅助通道（读取节点、`ACTION_SET_TEXT` 输入中文）；Shizuku 不可用时降级为纯无障碍模式。这个组合覆盖了中文输入和全局按键两个关键能力，代价是用户需要安装并定期重新激活 Shizuku。

## Considered Options

- 只用无障碍：无法全局注入任意按键，也无法稳定截图，影视仓这类应用很难控住。
- 只用 Shizuku：中文输入依赖 ADBKeyboard，节点读取不如无障碍直接。
- 混合：能力覆盖最全，但实现和降级逻辑更复杂。
