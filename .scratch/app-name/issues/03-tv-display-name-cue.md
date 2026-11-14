# 03: TV 端显示名与无障碍标签改为 Cue

**What to build:** 电视端用户在三个位置看到的名字——桌面图标、常驻通知、系统无障碍服务列表——均显示 `Cue`；引导用户开启无障碍服务的提示文案中的服务名同步更新。

**Blocked by:** None (can start immediately)

**Status:** resolved

- [x] 上述字符串全部替换，无旧名残留
- [x] 应用模块单测与 debug APK 构建通过
- [ ] 真机安装后桌面名、通知栏、无障碍列表均显示 `Cue`（待人工验收）

## Comments

### 2026-11-14

- TV 端用户可见名统一为 `Cue`：`app/src/main/res/values/strings.xml` 的 `app_name`、`notification_title` 改为 `Cue`，`notification_channel_name` 改为 `Cue 服务`，`accessibility_service_label` 改为 `Cue 无障碍控制`。
- `AccessibilityDeviceGateway.ACCESSIBILITY_ACTIVATION_HINT` 中的服务名同步改为「Cue 无障碍控制」，对应单测断言收紧为完整服务名。
- `docs/DELIVERY.md` 中启动指引、无障碍验证命令与 UI 路径三处服务名同步更新。
- 检索 app 模块源码与资源，除 `com.ohmytv.*` 包名外无旧名残留。
- 验证：`./gradlew :app:testDebugUnitTest :app:assembleDebug -PskipWebBuild=true` BUILD SUCCESSFUL；`aapt2 dump badging` 显示 `application-label:'Cue'`，资源表中四项文案均为新值。
- 真机安装后的桌面名、通知栏与无障碍服务列表核对留待人工执行。
