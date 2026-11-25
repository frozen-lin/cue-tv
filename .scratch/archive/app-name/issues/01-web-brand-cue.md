# 01: 手机网页全面显示 Cue

**What to build:** 手机浏览器打开配对页时，用户在三处看到的品牌文字（标签页标题、页面顶部品牌行、语音安装提示）全部为 `Cue`；server 侧读取构建产物首页的现有断言补一条标题检查，锁住这个可见结果不回归。

**Blocked by:** None (can start immediately)

**Status:** resolved

- [x] 三处文案均为 `Cue`，无旧名残留
- [x] 前端单测与生产构建通过
- [x] server 侧构建产物首页断言包含 `<title>Cue</title>`
- [ ] 浏览器实测标签页标题显示 `Cue`（留待人工真机/浏览器验收）

## Comments

### 2026-11-14

- 三处品牌文案改为 `Cue`：`web/index.html` 的 `<title>`、`web/src/components/AppShell.vue` 顶部品牌行、`web/src/views/ControlView.vue` 语音安装提示（「安装 Cue App」）。
- 在 `WebAssetsRouteTest` 读取构建产物首页的既有断言旁补 `<title>Cue</title>` 检查，先红后绿验证。
- 全仓检索：web 下剩余 `ohMyTV` 仅位于 `voiceBridge`（工单 02 的 JS 钩子名），未越界改动；phoneapp/app 的 `strings.xml` 属工单 03。
- 验证：`cd web && npm test`（167 通过）、`cd web && npm run build`（成功，产物标题为 `Cue`）、`./gradlew :server:test --tests "*WebAssets*" -PskipWebBuild=true`（通过）。
- 浏览器实测标签页标题留待人工验收。
