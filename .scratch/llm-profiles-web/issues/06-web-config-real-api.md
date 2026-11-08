# 06: 手机网页配置流程接真实接口

**What to build:** 把 01 原型里的 mock 适配层替换成真实接口：档案列表、创建、更新、激活、删除、模型拉取、测试连接，并处理 401/403/429 与未保存改动。

**Blocked by:** 02（前端构建接入）、04（模型目录）、05（档案接口）

**Status:** resolved

- [ ] 配置页从 `/api/profiles` 读取；创建、更新、激活、删除走真实接口。
- [ ] 模型从 `/api/models` 拉取；缓存与手动刷新；失败回退手输。
- [ ] 401/403/429 有明确提示，不丢用户输入。
- [ ] 端点主机变化时要求重新填写 Key。
- [ ] 本地端点可空 Key；云端端点强制。
- [ ] 未保存离开提示；删除确认。
- [ ] Playwright 配置流程通过（真实接口或可控测试服务器）。

## Comments

- 暂无。

### 2026-11-08 集成收尾

- 分支 `ticket/06-web-config-real-api`（`f4f23d0`）已合入集成分支，合并提交 `9be05fa`。
- 验证：Vitest 124 条、Playwright 15 条、`npm run build`、`./gradlew test`、`./gradlew :app:assembleDebug` 全部通过。
- `web/src/api/mock.ts` 已删除且无运行时代码引用。
- 未做真机验证（电视正在使用）；E2E 使用路由拦截模拟后端契约。
