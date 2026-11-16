# 06: 手机端设备名、清除本机配对与文案

**To build:** 手机扫码后在配对页输入设备名（默认「手机」+ 序号）再确认；设置区提供「清除本机配对」，点击后本机 Cookie 被清除并回到配对页；被电视移除的设备再次连接时看到「本机已被电视移除，请重新扫码」。

**Blocked by:** 02

**Status:** resolved

- [x] `web` 配对页新增设备名输入与提交，走 `POST` 兑换接口
- [x] 设置区新增「清除本机配对」，本地清除 Cookie 并断开连接，不请求电视端设备列表
- [x] 被移除设备的 4401 关闭展示「本机已被电视移除，请重新扫码」，不进入无限重连
- [x] `web/e2e/fake-server.ts` 同步新增的配对接口与设备名字段
- [x] 单测覆盖：设备名提交、清除配对后的状态、4401 文案分支
- [x] `npm test`、`npm run build`、`npm run e2e` 通过
- [ ] 真机核对：扫码进入配对页、改设备名提交、设备页清除配对回到配对页（待真机验证）

## Comments

### 2026-11-16

- 配对页：`GET /?pair=<token>` 返回的仍是 SPA 外壳（02 已定），因此配对页由前端识别 `?pair=` 决定：`web/src/stores/pairing.ts` 的 `openFromUrl()` 取令牌并生成默认设备名，`App.vue` 在有令牌时渲染 `PairingView`、不建立 WebSocket；配对成功后才 `start()` 连接。成功时用 `history.replaceState` 去掉地址里的令牌，避免刷新又回到配对页。
- 默认设备名「手机 N」：`web/src/lib/pairing.ts` 的 `nextDeviceName()` 读 localStorage 计数 `cue.pairing.sequence` 后自增，损坏或缺失时从 1 开始；上限 24 字符与服务端 `MAX_DEVICE_NAME_LENGTH` 对齐，输入框 `maxlength` 同值。
- 错误文案：配对接口的 403 只表示二维码令牌失效，与配置接口的「仅允许局域网」语义不同，所以给 `requestJson` 加了可选 `errorMapper`，配对走 `classifyPairingError`（优先用服务端 `{error}` 文案，400/403/429 有兜底中文）。
- 清除本机配对：新增 `POST /api/pair/clear`（局域网 + Origin 校验），只下发同名空值 Cookie，**不吊销电视端设备**，也不请求设备列表接口。用 `Expires=GMTDate.START` 而不是 `Max-Age=0`，因为 Ktor 2.3 只在 `maxAge > 0` 时才输出 Max-Age 属性。前端随后 `stop()` 断开连接、清掉本地「曾配对」标记并回到配对页。
- 入口位置：网页没有「设置」Tab，设备相关配置都在「设备」Tab，因此在 `DeviceView` 的「手机 App」区块之后新增「本机配对」区块，与工单里「设置区」对应。
- 4401 文案：本地只记「曾配对成功」标记（`cue.pairing.paired`）。有标记说明是电视端移除了本机，`authExpiredMessage(true)` 给「本机已被电视移除，请重新扫码」；无标记保留原「会话已失效，请重新扫描电视上的二维码」。4401 仍然不重连，逻辑未改。
- 测试：新增 `web/src/lib/pairing.test.ts`（令牌解析、序号、标记、4401 文案、错误文案）、`web/src/stores/pairing.test.ts`（进入配对页、提交成功/空名/令牌失效、清除成功/失败）、`messages.test.ts` 补 4401 两个分支；`server/.../TvAgentServerTest` 补「清除本机配对只清 Cookie 不吊销电视端设备」与「清除配对缺少 Origin 时被拒绝」；新增 `web/e2e/pairing-flow.spec.ts` 三条（扫码配对、令牌失效、清除配对）。
- 验证：`cd web && npm test`（208 例）、`npm run build`、`npm run e2e`（28 例）全绿；`./gradlew :server:test -PskipWebBuild=true`（252 例）全绿。
- 待真机验证（本机无法执行）：手机扫真实二维码后是否先看到配对页而不是主界面；设备页清除配对后回到配对页且电视主页设备列表仍在。
- 未做：手机端远程设备管理（spec 明确排除）；清除配对后自动重新扫码（需要电视端重新出示令牌）。

### 2026-11-16（真机补验）

- 两部实体手机扫电视二维码后都进入配对页，设备名默认「手机 1」「手机 2」，提交后进入四个 Tab；电视主页两行、审计两条 `device_paired`。
- 被电视移除后手机刷新页面显示「本机已被电视移除，请重新扫码」，不无限重连。
- 清除本机配对在开发机 Chrome（390x844）完成：配对 → 设备 Tab 清除 → 回到配对页显示「本机配对已清除」，电视端列表仍保留该设备；实体手机未重复点按该入口。
