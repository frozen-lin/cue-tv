# 电视语音代理

本项目在 Android TV 上把用户的自然语言意图转化为对第三方 App 的操作。以下是本项目特有的术语。

## 产品

**Cue**：
本项目的产品名，完整写法为 `Cue · 电视语音代理（TV Voice Agent）`；仓库与项目名为 `cue-tv`。
_Avoid_: ohMyTV, oh-my-tv-agent（指产品名时）

## 交互

**语音代理（Agent）**：
把用户意图拆成动作并在电视上执行的循环。
_Avoid_: 助手, 机器人

**执行器（TV executor）**：
TV 端 App，负责控制通道、观测和 Agent 循环。
_Avoid_: TV 客户端, 服务端

**动作原语（Action primitive）**：
Agent 可调用的最小操作，例如 `press_key`、`set_text`。
_Avoid_: 操作, 指令

**观测（Observation）**：
Agent 用来判断当前画面的 UI 节点树或截图。
_Avoid_: 屏幕状态

## 执行

**控制通道（Control channel）**：
执行动作的底层能力来源，目前有 Shizuku 和无障碍两种。
_Avoid_: 驱动, 接口

**降级模式（Degraded mode）**：
Shizuku 不可用时仅使用无障碍能力运行的状态。
_Avoid_: 离线模式

**危险操作（Dangerous action）**：
需要用户在电视上确认的操作，包括安装/卸载、支付/会员、登录/注销、删除内容。
_Avoid_: 敏感操作

**自动换源（Source fallback）**：
首个来源黑屏或命中付费墙时自动切换到其他来源的机制。当前暂时停用（黑屏判定真机可靠性不足），首个来源失败时直接返回结构化失败并提示在影视仓手动切换来源；代码与测试保留，可恢复。
_Avoid_: 切换来源（口语可用，正式文档用自动换源）

**保活策略（Keep-alive strategy）**：
让代理进程在后台或画中画状态下不被系统回收的方式。当前默认画中画（PiP），前台服务仅预留枚举、尚未实现。
_Avoid_: 进程保活

**无障碍启用（Accessibility enabling）**：
让本应用无障碍服务进入系统已启用列表的过程。运行时按直接写安全设置（canWrite）、Shizuku、手动指引三段回退。
_Avoid_: 开启无障碍

## 规划

**快路径（Fast path）**：
直接回放已缓存动作脚本的执行方式。
_Avoid_: 缓存模式

**慢路径（Slow path）**：
由 LLM 逐步观察和规划的开放式 Agent 循环。
_Avoid_: AI 模式

**成功路径缓存（Task cache）**：
把成功完成的任务动作序列保存为可复用脚本的机制。
_Avoid_: 脚本, 宏

## 模型配置

**配置档案（Profile）**：
一组名称、可选厂商预设、端点、API Key 和模型的命名配置。可以保存多份，但同一时间只有一份生效。
_Avoid_: 配置, 账号

**厂商预设（Provider preset）**：
内置的 OpenAI 兼容厂商模板，包含名称、端点、推荐模型和申请 Key 的入口。
_Avoid_: Provider, 供应商

**生效档案（Active profile）**：
Agent 当前使用的配置档案。
_Avoid_: 当前配置

**端点（Endpoint）**：
OpenAI 兼容接口的根地址，即配置档案中的 `endpoint`。
_Avoid_: 地址, 接口

**模型目录（Model catalog）**：
从厂商端点 `GET /models` 拉取的可用模型列表；拉取失败时保留缓存并允许手动输入模型名。
_Avoid_: 模型列表（口语可用，正式文档用模型目录）

**本地端点（Local endpoint）**：
局域网内允许不填 API Key 的 OpenAI 兼容服务，例如 Ollama、LM Studio。
_Avoid_: 本地模型（那指的是模型本身）

## 配对

**配对令牌（Pairing token）**：
二维码中携带的一次性凭证，用于把一部手机登记为已配对设备。有效期 10 分钟，电视端自动轮换。
_Avoid_: 密码, 密钥

**已配对设备（Paired device）**：
电视记住的一部手机，有自己的设备名和长期有效的控制会话，不需要再次扫码。电视最多记住 10 台，超出时移除最久未建立连接的一台。
_Avoid_: 手机客户端, 用户

**控制会话（Control session）**：
一台已配对设备与电视之间的长期关系，同一台设备可有多条控制连接。
_Avoid_: 连接, 登录

**控制连接（Control connection）**：
一条经过认证的 WebSocket 连接，承载当前这部手机与电视的实时通信。
_Avoid_: 会话, 通道

## 目标应用与默认应用
**默认应用**：
用户未在任务中指定应用时，Agent 播放内容所用的目标应用。可在网页设置页选择，首次默认为电视端按注册顺序检测到的第一个已安装应用。
_Avoid_: 主插件, 首选应用

**目标应用**：
Agent 本次任务要操作的目标 App；由用户显式指定，或由默认应用决定。
_Avoid_: 默认应用（两者不是同义词）
**影视仓**：
本项目的首个目标应用，TVBox 的魔改分支。
_Avoid_: TVBox（指代本项目的目标应用时）
