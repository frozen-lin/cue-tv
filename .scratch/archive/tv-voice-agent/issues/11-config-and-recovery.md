# 11: 配置、状态自检与重启恢复

**What to build:** TV 设置页和手机网页可以配置 LLM 的 base_url、api_key、model；查看 Shizuku、无障碍、影视仓包名和网络状态；电视重启后 App 恢复并提示重新激活 Shizuku；电视 IP 变化时更新二维码。

**Blocked by:** 04（Shizuku 通道、按键与截图）、08（LLM Agent 慢路径）

**Status:** resolved

- [ ] 手机网页可以代填 LLM 配置；API Key 只写不读，界面显示掩码；配置错误时返回明确错误。
- [ ] 设置页显示 Shizuku 状态、无障碍状态、影视仓包名/版本和当前 TV IP。
- [ ] TV 重启后 App 恢复运行，并显示 Shizuku 重新激活引导；网络 IP 变化时二维码自动更新。
- [ ] 首次使用时能看到影视仓包名检测结果和连接自检，不需要手动改代码。
- [ ] 前台服务在切换到影视仓后保持连接，网页可以重连并继续查看任务状态。

## Comments

### 2026-11-08 实现与离线验证

- 已实现：core 配置模型与仓库接口、Keystore AES-256-GCM 配置存储与旧明文迁移、影视仓包名检测、运行时状态模型；server 配置/状态接口（会话 Cookie、局域网限制、限流、掩码、400/401/429/503）、LLM 运行时更新、配置测试、任务状态重连推送；app 设置页、网页配置与自检面板、BOOT_COMPLETED 前台服务恢复、ConnectivityManager IP 变化监听与二维码刷新。
- 离线验证：`./gradlew test --console=plain` 通过，core 406、server 131、testkit 6、app 106，共 649 个测试，0 失败；`./gradlew :app:assembleDebug --console=plain` 成功；core 行覆盖率 89.1%，server 行覆盖率 87.7%，core+server 合计 88.7%。
- 合并 `spec/tv-voice-agent`（含工单 10）后重新验证：`./gradlew test :app:assembleDebug --console=plain` 通过，core 451、server 139、testkit 6、app 67（debug 与 release 各跑一遍，去重后 67），共 663 个测试，0 失败；core 行覆盖率 89.5%，server 行覆盖率 87.7%，core+server 合计 89.0%。
- 审查修复：API Key 留空只在同一 scheme/host/port 下复用，防止被带到新主机；`LlmSettings` 与配置请求 `toString` 掩码；任务状态更新增加控制权守卫；Keystore/包查询/网卡枚举移出主线程；无障碍密码字段脱敏；设备通道拒绝观测/操作本应用设置页；配置接口增加 Origin、Content-Type、请求体上限与响应大小限制；公网 HTTP 地址要求改用 HTTPS；加密仓库改为可注入 Store/Cipher 并补齐迁移与失败路径测试。
- 因电视关闭，真机项未执行：BOOT_COMPLETED 重启恢复、Shizuku 重新激活引导、IP 切换后二维码刷新、前台服务切换到影视仓后保持、手机网页实机配置与状态展示、Keystore 加密落盘与旧明文迁移、PackageManager 影视仓检测。
- 待人工验证：在真实电视上安装 Debug APK，重启电视确认前台服务与激活提示；配置 LLM 后确认 Agent 可用；切换 Wi-Fi IP 后确认二维码地址变化；切换影视仓后确认网页重连与任务状态。

### 2026-11-08 审查问题统一修复

- 设置页与配置接口共用 `LlmSettingsResolver`，同一主机复用已保存 API Key，主机或端口变化时必须重新填写。
- 运行时目标包检测失败时回退到默认包名并在状态中标注当前回退目标；版本号注入运行时状态。
- 限流表增加过期清理，避免长期运行后无界增长。
- 网页 CSS/JS 拆分为同源静态资源，CSP 收紧为 `style-src 'self'; script-src 'self'`。
- 覆盖率：core 行 89.0%、server 行 88.3%、合计 88.8%；app 排除 Activity/Service/Receiver/UI 胶水层后行 51.0%，包含胶水层时原始行 44.6%。详细说明见 `docs/COVERAGE.md`。
- 真机项仍未执行：Keystore 落盘与迁移、PackageManager 检测、IP 切换刷新、服务恢复。

### 2026-11-08 最终收尾

- 本工单实现与审查修复已合入集成分支 `spec/tv-voice-agent`；最终修复合并于 `a3135cd`。
- 最终离线验证：`./gradlew test` 794 个唯一测试全部通过（core 543、server 157、app 87、testkit 7）；core 行覆盖率 89.0%、server 88.3%；`:app:assembleDebug` 成功。
- 重启恢复、Shizuku 重新激活引导、IP 切换二维码刷新、前台服务保持与 Keystore 落盘仍未在真机上验证，验收项保持未勾选。
- 状态：实现与离线验证完成，待真机验收。
