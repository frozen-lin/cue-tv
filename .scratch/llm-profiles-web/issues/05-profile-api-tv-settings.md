# 05: 配置档案服务端接口与 TV 设置页适配

**What to build:** 增加配置档案的 CRUD 与激活接口，并让 TV 设置页编辑当前生效档案；没有档案时允许创建默认档案。

**Blocked by:** 03（配置档案领域模型）

**Status:** resolved

- [ ] `GET/POST /api/profiles`、`PUT/DELETE /api/profiles/{id}`、`POST /api/profiles/{id}/activate`。
- [ ] 请求体上限、Content-Type、同源、局域网、会话和限流校验。
- [ ] 返回摘要不含明文 Key；错误信息明确。
- [ ] 保存后立即对 Agent 生效；删除生效档案自动切换。
- [ ] TV 设置页编辑当前生效档案；没有档案时可以创建默认档案。
- [ ] server 集成测试覆盖 CRUD、激活、删除、401/403/429 和非法请求。

## Comments

- 暂无。

### 2026-11-08 集成收尾

- 分支 `ticket/05-profile-api-tv`（`9ae249b`）已合入集成分支，合并提交 `38628f1`。
- 与工单 04 的重叠文件已语义合并：鉴权统一到 `RouteAuthorization.kt`，`TvAgentController` 只保留一份 `profileRepository`，模型与档案路由均注册。
- 验证：`./gradlew test`、`./gradlew :app:assembleDebug`、`npm run build` 全部通过；`ProfileRoutesTest` 26 条、`ModelCatalogCommandTest` 18 条通过。
- 已知风险：删除档案后模型目录缓存未主动失效，最多保留 10 分钟 TTL，缓存键不串用其他档案。
