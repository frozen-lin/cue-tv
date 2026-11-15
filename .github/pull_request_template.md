## 改动说明

## 测试

## 检查清单

- [ ] 提交信息为约定式提交（`feat:` / `fix:` / `refactor:` / `docs:` / `test:` / `chore:` / `perf:` / `ci:`），中文描述
- [ ] 相关 JVM 测试通过：`./gradlew :core:test :server:test :app:testDebugUnitTest`
- [ ] 涉及前端时，`npm --prefix web test` 与 `npm --prefix web run build` 通过
- [ ] 未把密钥、令牌、播放地址等敏感信息写入代码、日志或文档
- [ ] 涉及的协议、配置字段或设备动作已同步到文档与测试
