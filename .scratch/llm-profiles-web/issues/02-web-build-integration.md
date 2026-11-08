# 02: 前端构建接入 Android 与静态资源

**What to build:** 把 `web/` 的 Vite 产物接入 Android 构建，由 Ktor 直接托管新的静态资源，替换旧的手写 `app.js`、`app.css` 和 `index.html`。

**Blocked by:** 01（静态原型确认）

**Status:** resolved

- [ ] `web/package.json` 提供 `build`；Gradle 的 `processResources` 依赖 `npm ci && npm run build`。
- [ ] Vite 产物写入 `server/src/main/resources/web`，并加入 `.gitignore`。
- [ ] Ktor 服务 `/` 和 `/assets/*`；旧的 `/app.js`、`/app.css` 路由删除。
- [ ] CSP 增加 `font-src 'self'`；`script-src 'self'` 和 `style-src 'self'` 仍然有效。
- [ ] `./gradlew :app:assembleDebug` 成功；网页从 APK 资源加载。
- [ ] 构建机缺少 Node 时给出明确错误，或提供跳过参数。

## Comments

- 暂无。

### 2026-11-08 集成收尾

- 分支 `ticket/02-web-build-integration`（`7a8d127`）已合入集成分支，合并提交 `67ddf4f`。
- 验证：`web/npm run build` 通过；`./gradlew :server:test` 通过（含新增 `WebAssetsRouteTest`）；`./gradlew :app:assembleDebug` 通过，APK 内含 `web/index.html` 与 `web/assets/*`。
- 缺 Node 时报中文错误；`-PskipWebBuild=true` 可跳过前端构建。
- 未做真机验证（电视正在使用）。
