# 01: 手机网页全面显示 Cue

**What to build:** 手机浏览器打开配对页时，用户在三处看到的品牌文字（标签页标题、页面顶部品牌行、语音安装提示）全部为 `Cue`；server 侧读取构建产物首页的现有断言补一条标题检查，锁住这个可见结果不回归。

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] 三处文案均为 `Cue`，无旧名残留
- [ ] 前端单测与生产构建通过
- [ ] server 侧构建产物首页断言包含 `<title>Cue</title>`
- [ ] 浏览器实测标签页标题显示 `Cue`
