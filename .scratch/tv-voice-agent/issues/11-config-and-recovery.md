# 11: 配置、状态自检与重启恢复

**What to build:** TV 设置页和手机网页可以配置 LLM 的 base_url、api_key、model；查看 Shizuku、无障碍、影视仓包名和网络状态；电视重启后 App 恢复并提示重新激活 Shizuku；电视 IP 变化时更新二维码。

**Blocked by:** 04（Shizuku 通道、按键与截图）、08（LLM Agent 慢路径）

**Status:** ready-for-agent

- [ ] 手机网页可以代填 LLM 配置；API Key 只写不读，界面显示掩码；配置错误时返回明确错误。
- [ ] 设置页显示 Shizuku 状态、无障碍状态、影视仓包名/版本和当前 TV IP。
- [ ] TV 重启后 App 恢复运行，并显示 Shizuku 重新激活引导；网络 IP 变化时二维码自动更新。
- [ ] 首次使用时能看到影视仓包名检测结果和连接自检，不需要手动改代码。
- [ ] 前台服务在切换到影视仓后保持连接，网页可以重连并继续查看任务状态。
