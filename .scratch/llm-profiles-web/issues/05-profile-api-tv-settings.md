# 05: 配置档案服务端接口与 TV 设置页适配

**What to build:** 增加配置档案的 CRUD 与激活接口，并让 TV 设置页编辑当前生效档案；没有档案时允许创建默认档案。

**Blocked by:** 03（配置档案领域模型）

**Status:** ready-for-agent

- [ ] `GET/POST /api/profiles`、`PUT/DELETE /api/profiles/{id}`、`POST /api/profiles/{id}/activate`。
- [ ] 请求体上限、Content-Type、同源、局域网、会话和限流校验。
- [ ] 返回摘要不含明文 Key；错误信息明确。
- [ ] 保存后立即对 Agent 生效；删除生效档案自动切换。
- [ ] TV 设置页编辑当前生效档案；没有档案时可以创建默认档案。
- [ ] server 集成测试覆盖 CRUD、激活、删除、401/403/429 和非法请求。

## Comments

- 暂无。
