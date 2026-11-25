# 品牌/型号兼容矩阵

记录真机或可靠来源确认的系统差异。未经真机确认的条目标「未验证」。维护方式：只加条目，不改代码分支；矩阵只记录事实，不驱动代码分支，代码按能力接口与运行时探测工作。

| 品牌/型号 | Android 版本 | 保活 | 无障碍入口 | Shizuku | 备注 |
| --- | --- | --- | --- | --- | --- |
| 小米 MiTV-MTEQ0 | 10 (API 29) | 前台服务被拒；默认画中画保活，oom_score_adj 100 | 系统设置无入口，需 WRITE_SECURE_SETTINGS 或 Shizuku | 可用（实测 13.6.0；项目固定依赖 13.1.0） | 唯一真机验证型号 |

## 启用回退顺序

- 保活：默认 `PIP`（`PipKeepAliveStrategy`）；前台服务仅预留枚举，未实现。
- 无障碍：`canWrite` 时直接写安全设置（`DirectSecureSettingsEnabler`）；未授权但 Shizuku 就绪时经 Shizuku 写入（`ShizukuAccessibilityEnabler`）；两者都不可用时返回手动授权指引（`ManualGuidanceEnabler`）。

## 新增条目模板

- 品牌/型号：
- Android 版本 / API：
- 保活：前台服务是否可用；画中画是否有效
- 无障碍入口：系统设置是否有；一键启用方式
- Shizuku：是否可激活
- 来源：真机 / 用户反馈 / 文档
