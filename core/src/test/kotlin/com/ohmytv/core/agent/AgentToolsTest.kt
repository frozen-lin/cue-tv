package com.ohmytv.core.agent

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.search.SearchCard
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.vision.VisionClient
import com.ohmytv.core.vision.VisionDescription
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AgentToolsTest {

    private val page = observation(
        node("0.1", text = "搜索", clickable = true),
        node("0.2", text = "输入框"),
    )

    private fun tools(
        device: StubDevice = StubDevice(),
        search: StubSearch = StubSearch(),
        runner: RecordingPlaybackRunner = RecordingPlaybackRunner(),
        vision: VisionClient? = null,
        questionGate: AgentQuestionGate = UnavailableQuestionGate,
        lastPlayback: () -> PlaybackResult? = { null },
    ): AgentTools = AgentTools(
        device = device,
        search = search,
        playback = runner,
        config = agentConfig(),
        deniedLaunchPackages = emptySet(),
        vision = vision,
        questionGate = questionGate,
        activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
        lastPlayback = lastPlayback,
    )

    @Test
    fun `observe 返回观测并生成摘要`() = runTest {
        val device = StubDevice(observation = page)
        val result = tools(device = device).execute(toolCall("observe"), page)

        assertTrue(result.success)
        assertEquals(page, result.observation)
        assertTrue(result.summary.contains("节点数=2"))
    }

    @Test
    fun `tap 使用节点时携带期望值`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertTrue(result.success)
        assertEquals(listOf("tap:0.1"), device.actions)
    }

    @Test
    fun `tap 节点过期时拒绝且不操作设备`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall("tap", arguments("nodeId" to stringArg("0.9"))),
            page,
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("节点已过期"))
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `tap 坐标超出屏幕时拒绝`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall("tap", arguments("x" to intArg(5000), "y" to intArg(100))),
            page,
        )

        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `tap 坐标在屏幕内且命中节点时执行`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall("tap", arguments("x" to intArg(100), "y" to intArg(50))),
            page,
        )

        assertTrue(result.success)
        assertEquals(listOf("tap:100,50"), device.actions)
    }

    @Test
    fun `tap 坐标没有命中节点时拒绝`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall("tap", arguments("x" to intArg(500), "y" to intArg(500))),
            page,
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("无法定位坐标对应节点"))
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `set_text 超过二百字时拒绝`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall(
                "set_text",
                arguments("nodeId" to stringArg("0.2"), "text" to stringArg("字".repeat(201))),
            ),
            page,
        )

        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `set_text 合法时写入设备`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall(
                "set_text",
                arguments(
                    "nodeId" to stringArg("0.2"),
                    "text" to stringArg("庆余年"),
                    "submit" to boolArg(true),
                ),
            ),
            page,
        )

        assertTrue(result.success)
        assertEquals(listOf("set_text:0.2:庆余年"), device.actions)
    }

    @Test
    fun `press_key 只接受固定按键与合法次数`() = runTest {
        val device = StubDevice()
        val invalid = tools(device = device).execute(
            toolCall("press_key", arguments("key" to stringArg("SHELL"))),
            page,
        )
        assertFalse(invalid.success)

        val result = tools(device = device).execute(
            toolCall("press_key", arguments("key" to stringArg("DPAD_CENTER"), "count" to intArg(2))),
            page,
        )
        assertTrue(result.success)
        assertEquals(listOf("key:DPAD_CENTER:2"), device.actions)
    }

    @Test
    fun `swipe 时长超出范围时拒绝`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall(
                "swipe",
                arguments("direction" to stringArg("UP"), "durationMs" to intArg(5000)),
            ),
            page,
        )

        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `launch_app 拒绝黑名单包名`() = runTest {
        val device = StubDevice()
        val denied = AgentTools(
            device = device,
            deniedLaunchPackages = setOf("com.evil.app"),
        ).execute(
            toolCall("launch_app", arguments("packageName" to stringArg("com.evil.app"))),
            page,
        )
        assertFalse(denied.success)
        assertTrue(device.actions.isEmpty())

        val allowed = tools(device = device).execute(
            toolCall("launch_app", arguments("packageName" to stringArg("com.huawei.himovceie"))),
            page,
        )
        assertTrue(allowed.success)
        assertEquals(
            listOf("launch:com.huawei.himovceie"),
            device.actions.filterNot { it.startsWith("wait:") },
        )
    }

    @Test
    fun `wait 上限为一万毫秒`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall("wait", arguments("ms" to intArg(20_000))),
            page,
        )

        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `截图黑屏时给出提示且不返回图片`() = runTest {
        val device = StubDevice(
            screenshotResult = Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true),
        )
        val result = tools(device = device).execute(
            toolCall("screenshot", arguments("reason" to stringArg("检查画面"))),
            page,
        )

        assertTrue(result.success)
        assertTrue(result.summary.contains("黑屏"))
        assertFalse(result.summary.contains("1, 2, 3"))
    }

    @Test
    fun `media_state 返回播放状态`() = runTest {
        val device = StubDevice(
            mediaState = MediaState(playbackState = PlaybackState.PLAYING, positionMs = 1000),
        )
        val result = tools(device = device).execute(toolCall("media_state"), page)

        assertTrue(result.success)
        assertEquals(PlaybackState.PLAYING, result.mediaState?.playbackState)
    }

    @Test
    fun `search 调用搜索网关并隐藏敏感文本`() = runTest {
        val search = StubSearch(
            SearchOutcome(
                success = true,
                resultCount = 1,
                totalSources = 1,
                cards = listOf(
                    SearchCard("https://example.test/secret", "来源", "全 1 集", "0.1"),
                ),
            ),
        )
        val result = tools(search = search).execute(
            toolCall("search", arguments("keyword" to stringArg("庆余年"))),
            page,
        )

        assertTrue(result.success)
        assertEquals(listOf("庆余年"), search.keywords)
        assertFalse(result.summary.contains("example.test"))
    }

    @Test
    fun `search 失败时返回结构化失败摘要`() = runTest {
        val search = StubSearch(SearchOutcome(success = false, message = "远程搜索不可用"))
        val result = tools(search = search).execute(
            toolCall("search", arguments("keyword" to stringArg("庆余年"))),
            page,
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("远程搜索不可用"))
    }

    @Test
    fun `play 把剧集与全屏参数传给确定性编排`() = runTest {
        val runner = RecordingPlaybackRunner(
            PlaybackResult(
                success = true,
                step = PlaybackStep.DONE,
                title = "庆余年",
                source = "玩偶哥哥",
                episode = 3,
                mediaState = MediaState(playbackState = PlaybackState.PLAYING),
            ),
        )
        val result = tools(runner = runner).execute(
            toolCall(
                "play",
                arguments(
                    "keyword" to stringArg("庆余年"),
                    "episode" to intArg(3),
                    "fullscreen" to boolArg(true),
                ),
            ),
            page,
        )

        assertTrue(result.success)
        assertEquals(1, runner.requests.size)
        assertEquals("庆余年", runner.requests.first().keyword)
        assertEquals(3, runner.requests.first().episode)
        assertTrue(runner.requests.first().fullscreen)
        assertTrue(result.summary.contains("第 3 集"))
    }

    @Test
    fun `play 失败时返回失败摘要`() = runTest {
        val runner = RecordingPlaybackRunner(
            PlaybackResult(success = false, step = PlaybackStep.STARTING, error = "没有可用来源"),
        )
        val result = tools(runner = runner).execute(
            toolCall("play", arguments("keyword" to stringArg("庆余年"))),
            page,
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("没有可用来源"))
    }

    @Test
    fun `finish 会补全最近一次起播的片名与剧集`() = runTest {
        val runner = RecordingPlaybackRunner(
            PlaybackResult(
                success = true,
                step = PlaybackStep.DONE,
                title = "庆余年",
                source = "玩偶哥哥",
                episode = 2,
            ),
        )
        var lastPlayback: PlaybackResult? = null
        val toolset = tools(runner = runner, lastPlayback = { lastPlayback })
        val playResult = toolset.execute(
            toolCall("play", arguments("keyword" to stringArg("庆余年"), "episode" to intArg(2))),
            page,
        )
        lastPlayback = playResult.playback

        val result = toolset.execute(toolCall("finish"), page)
        val terminal = assertIs<AgentTerminal.Finish>(result.terminal)
        assertEquals("庆余年", terminal.title)
        assertEquals("玩偶哥哥", terminal.source)
        assertEquals(2, terminal.episode)
    }

    @Test
    fun `fail 返回失败终止结果`() = runTest {
        val result = tools().execute(
            toolCall("fail", arguments("reason" to stringArg("找不到结果"))),
            page,
        )

        val terminal = assertIs<AgentTerminal.Fail>(result.terminal)
        assertEquals(AgentErrorCode.TOOL_FAILED, terminal.errorCode)
        assertTrue(terminal.reason.contains("找不到结果"))
    }

    @Test
    fun `ask_user 以需要补充信息结束`() = runTest {
        val result = tools().execute(
            toolCall("ask_user", arguments("question" to stringArg("要看第几集？"))),
            page,
        )

        val terminal = assertIs<AgentTerminal.Fail>(result.terminal)
        assertEquals(AgentErrorCode.INVALID_REQUEST, terminal.errorCode)
    }

    @Test
    fun `未知工具返回失败`() = runTest {
        val result = tools().execute(toolCall("shell", arguments("cmd" to stringArg("rm -rf /"))), page)

        assertFalse(result.success)
        assertTrue(result.summary.contains("不支持的工具"))
    }

    @Test
    fun `参数摘要会隐藏 URL 和凭证`() = runTest {
        val toolset = tools()
        val summary = toolset.argumentsSummary(
            toolCall(
                "set_text",
                arguments(
                    "nodeId" to stringArg("0.2"),
                    "text" to stringArg("https://example.test/a.m3u8?fake-token-value"),
                ),
            ),
        )

        assertFalse(summary.contains("example.test"))
        assertFalse(summary.contains("fake-token-value"))
    }

    @Test
    fun `playback_action 映射固定按键并返回媒体状态`() = runTest {
        val device = StubDevice(
            mediaState = MediaState(playbackState = PlaybackState.PLAYING),
        )
        val result = tools(device = device).execute(
            toolCall("playback_action", arguments("action" to stringArg("play_pause"))),
            page,
        )

        assertTrue(result.success)
        assertEquals(listOf("key:MEDIA_PLAY_PAUSE:1", "media_state"), device.actions)
        assertEquals(PlaybackState.PLAYING, result.mediaState?.playbackState)
    }

    @Test
    fun `switch_source 重新调用起播编排`() = runTest {
        val runner = RecordingPlaybackRunner(
            PlaybackResult(
                success = true,
                step = PlaybackStep.DONE,
                title = "庆余年",
                episode = 2,
            ),
        )
        val result = tools(runner = runner).execute(
            toolCall(
                "switch_source",
                arguments("keyword" to stringArg("庆余年"), "episode" to intArg(2)),
            ),
            page,
        )

        assertTrue(result.success)
        assertEquals(1, runner.requests.size)
        assertTrue(result.summary.contains("换源"))
    }

    @Test
    fun `swipe 合法时执行`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall(
                "swipe",
                arguments("direction" to stringArg("UP"), "durationMs" to intArg(300)),
            ),
            page,
        )

        assertTrue(result.success)
        assertEquals(listOf("swipe:UP:300"), device.actions)
    }

    @Test
    fun `wait 合法时执行`() = runTest {
        val device = StubDevice()
        val result = tools(device = device).execute(
            toolCall("wait", arguments("ms" to intArg(500))),
            page,
        )

        assertTrue(result.success)
        assertEquals(listOf("wait:500"), device.actions)
    }

    @Test
    fun `截图正常时给出完成摘要`() = runTest {
        val device = StubDevice(
            screenshotResult = Screenshot(bytes = byteArrayOf(1), isBlack = false),
        )
        val result = tools(device = device).execute(
            toolCall("screenshot", arguments("reason" to stringArg("检查"))),
            page,
        )

        assertTrue(result.success)
        assertTrue(result.summary.contains("截图完成"))
    }

    @Test
    fun `finish 失败时返回失败终止`() = runTest {
        val result = tools().execute(
            toolCall("finish", arguments("success" to boolArg(false), "summary" to stringArg("未完成"))),
            page,
        )

        val terminal = assertIs<AgentTerminal.Finish>(result.terminal)
        assertFalse(terminal.success)
        assertEquals("未完成", terminal.summary)
    }

    @Test
    fun `search 缺少网关时失败`() = runTest {
        val result = AgentTools(
            device = StubDevice(),
            activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
        ).execute(
            toolCall("search", arguments("keyword" to stringArg("庆余年"))),
            page,
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("搜索服务未初始化"))
    }

    @Test
    fun `play 缺少编排器时失败`() = runTest {
        val result = AgentTools(
            device = StubDevice(),
            activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
        ).execute(
            toolCall("play", arguments("keyword" to stringArg("庆余年"))),
            page,
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("播放服务未初始化"))
    }

    @Test
    fun `play 失败时把起播建议一并写入摘要`() = runTest {
        val runner = com.ohmytv.core.playback.PlaybackRunner { _, _ ->
            com.ohmytv.core.playback.PlaybackResult(
                success = false,
                step = com.ohmytv.core.playback.PlaybackStep.SEARCHING,
                error = "当前来源需要开通会员",
                suggestion = "请指定其他应用。",
            )
        }
        val result = AgentTools(
            device = StubDevice(),
            playback = runner,
            activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
        ).execute(
            toolCall("play", arguments("keyword" to stringArg("庆余年"))),
            page,
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("当前来源需要开通会员"))
        assertTrue(result.summary.contains("请指定其他应用"))
    }

    @Test
    fun `play 剧集非法时失败`() = runTest {
        val result = tools().execute(
            toolCall("play", arguments("keyword" to stringArg("庆余年"), "episode" to intArg(0))),
            page,
        )

        assertFalse(result.success)
    }

    @Test
    fun `launch_app 黑名单为空时允许任意包名`() = runTest {
        val device = StubDevice()
        val result = AgentTools(
            device = device,
            deniedLaunchPackages = emptySet(),
        ).execute(
            toolCall("launch_app", arguments("packageName" to stringArg("com.example.app"))),
            page,
        )

        assertTrue(result.success)
        assertEquals(
            listOf("launch:com.example.app"),
            device.actions.filterNot { it.startsWith("wait:") },
        )
    }

    @Test
    fun `截图配置视觉客户端时返回界面描述`() = runTest {
        val device = StubDevice(
            screenshotResult = Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = false),
        )
        val vision = FakeVisionClient()

        val result = tools(device = device, vision = vision)
            .execute(toolCall("screenshot", arguments("reason" to stringArg("验证"))), page)

        assertTrue(result.success)
        assertTrue(result.summary.contains("界面上有搜索框"))
        assertEquals(listOf("验证"), vision.reasons)
    }

    @Test
    fun `未配置视觉客户端时截图返回结构化说明且不失败`() = runTest {
        val device = StubDevice(
            screenshotResult = Screenshot(bytes = byteArrayOf(1), isBlack = false),
        )

        val result = tools(device = device).execute(toolCall("screenshot"), page)

        assertTrue(result.success)
        assertTrue(result.summary.contains("视觉模型未配置"))
    }

    @Test
    fun `观测文本不足时附带视觉描述`() = runTest {
        val sparse = observation(node("0.0", text = "首页"))
        val device = StubDevice(
            observation = sparse,
            screenshotResult = Screenshot(bytes = byteArrayOf(1), isBlack = false),
        )
        val vision = FakeVisionClient()

        val result = tools(device = device, vision = vision).execute(toolCall("observe"), sparse)

        assertTrue(result.success)
        assertTrue(result.summary.contains("视觉描述"))
        assertEquals(listOf("UI 树有效文本节点不足"), vision.reasons)
    }

    @Test
    fun `观测文本充足时不调用视觉模型`() = runTest {
        val rich = observation(
            node("0.0", text = "首页"),
            node("0.1", text = "搜索"),
            node("0.2", text = "设置"),
        )
        val vision = FakeVisionClient()

        val result = tools(device = StubDevice(observation = rich), vision = vision)
            .execute(toolCall("observe"), rich)

        assertTrue(result.success)
        assertTrue(vision.reasons.isEmpty())
    }

    @Test
    fun `ask_user 暂停后返回用户回答并继续任务`() = runTest {
        val gate = object : AgentQuestionGate {
            override suspend fun ask(request: AgentQuestionRequest): AgentAnswer =
                AgentAnswer.Answered("第三集")
        }

        val result = tools(questionGate = gate)
            .execute(toolCall("ask_user", arguments("question" to stringArg("看第几集？"))), page)

        assertTrue(result.success)
        assertTrue(result.summary.contains("第三集"))
        assertEquals(null, result.terminal)
    }

    @Test
    fun `ask_user 超时返回结构化错误`() = runTest {
        val gate = object : AgentQuestionGate {
            override suspend fun ask(request: AgentQuestionRequest): AgentAnswer =
                AgentAnswer.Timeout
        }

        val result = tools(questionGate = gate)
            .execute(toolCall("ask_user", arguments("question" to stringArg("看第几集？"))), page)

        assertFalse(result.success)
        val terminal = assertIs<AgentTerminal.Fail>(result.terminal)
        assertEquals(AgentErrorCode.USER_INPUT_TIMEOUT, terminal.errorCode)
    }

    @Test
    fun `ask_user 没有可用通道时返回结构化错误`() = runTest {
        val result = tools()
            .execute(toolCall("ask_user", arguments("question" to stringArg("看第几集？"))), page)

        assertFalse(result.success)
        assertIs<AgentTerminal.Fail>(result.terminal)
    }

    private class FakeVisionClient : VisionClient {
        val reasons = mutableListOf<String>()

        override suspend fun describe(screenshot: Screenshot, reason: String): VisionDescription {
            reasons += reason
            return VisionDescription(
                available = true,
                description = "界面上有搜索框和结果列表",
                suggestions = listOf("点击第一个结果"),
            )
        }
    }
}
