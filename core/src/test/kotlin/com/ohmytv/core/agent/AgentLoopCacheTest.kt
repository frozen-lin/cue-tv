package com.ohmytv.core.agent

import com.ohmytv.core.cache.DefaultTaskCache
import com.ohmytv.core.cache.InMemoryTaskCacheStore
import com.ohmytv.core.cache.TaskCache
import com.ohmytv.core.cache.TaskCacheMatcher
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditPath
import com.ohmytv.core.audit.InMemoryAuditLogger
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.search.SearchGateway
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AgentLoopCacheTest {

    private val home = observation(
        node("0.0", text = "桌面", resourceId = "id/home", focused = true),
    )
    private val searchPage = observation(
        node("0.0", text = "搜索页", resourceId = "id/search"),
    )
    private val detailPage = observation(
        node("0.0", text = "详情页", resourceId = "id/detail"),
    )

    @Test
    fun `慢路径成功保存缓存且第二次走快路径不调用 LLM`() = runTest {
        val (cache, _) = createCache()
        populate(cache)

        val secondDevice = StubDevice(observation = home)
        secondDevice.enqueueObservations(home, searchPage, detailPage)
        val secondLlm = QueueLlm()
        val secondSearch = StubSearch()
        val second = run(
            device = secondDevice,
            llm = secondLlm,
            cache = cache,
            instruction = "打开影视仓搜索繁花并播放",
            search = secondSearch,
        )

        assertTrue(second.success)
        assertEquals(AgentExecutionPath.FAST_PATH_HIT, second.path)
        assertTrue(secondLlm.requests.isEmpty())
        assertEquals(listOf("繁花"), secondSearch.keywords)
        assertTrue(second.summary.contains("繁花"))
        assertEquals(2, second.steps.size)
    }

    @Test
    fun `快路径回放失败后回退慢路径`() = runTest {
        val (cache, store) = createCache()
        populate(cache)

        val wrongPage = observation(node("0.0", text = "加载失败", resourceId = "id/error"))
        val secondDevice = StubDevice(observation = home)
        secondDevice.enqueueObservations(home, wrongPage)
        val secondLlm = QueueLlm(
            toolResponse("finish", """{"success":true,"summary":"慢路径完成"}"""),
        )
        val second = run(
            device = secondDevice,
            llm = secondLlm,
            cache = cache,
            instruction = "打开影视仓搜索庆余年并播放",
        )

        assertTrue(second.success)
        assertEquals(AgentExecutionPath.FAST_PATH_FALLBACK, second.path)
        assertEquals(1, secondLlm.requests.size)
        assertTrue(
            second.steps.any {
                it.toolName == "cache" &&
                    it.path == AgentExecutionPath.FAST_PATH_FALLBACK
            },
        )
        assertEquals(1, store.all().first().failureCount)
        // 回退后慢路径重新观测，避免继续使用回放前的旧界面。
        assertTrue(secondDevice.actions.count { it == "observe" } >= 3)
    }

    @Test
    fun `危险动作轨迹不写入缓存`() = runTest {
        val (cache, store) = createCache()
        val paymentPage = observation(
            node("0.1", text = "立即购买", clickable = true, focused = true),
        )
        val device = StubDevice(observation = paymentPage)
        device.enqueueObservations(paymentPage)
        val llm = QueueLlm(
            toolResponse("tap", """{"nodeId":"0.1"}"""),
            toolResponse("finish", """{"success":true,"summary":"已完成"}"""),
        )
        val loop = AgentLoop(
            device = device,
            llm = llm,
            clock = TestClock(),
            targetPackageName = "com.huawei.himovceie",
            confirmationGate = ApprovedGate,
            taskCache = cache,
            targetAppVersion = "5.0.46",
            activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
        )

        val result = loop.run(task(instruction = "打开影视仓搜索庆余年并播放"))

        assertTrue(result.success)
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `目标应用版本变化时缓存失效且不执行旧动作`() = runTest {
        val (cache, store) = createCache()
        populate(cache)

        val secondDevice = StubDevice(observation = home)
        val secondLlm = QueueLlm(
            toolResponse("finish", """{"success":true,"summary":"重新规划完成"}"""),
        )
        val second = run(
            device = secondDevice,
            llm = secondLlm,
            cache = cache,
            instruction = "打开影视仓搜索庆余年并播放",
            version = "5.0.47",
        )

        assertTrue(second.success)
        assertEquals(AgentExecutionPath.SLOW_PATH, second.path)
        assertTrue(secondDevice.actions.none { it.startsWith("launch:") })
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `界面指纹变化时缓存失效且不执行旧动作`() = runTest {
        val (cache, store) = createCache()
        populate(cache)

        val changedHome = observation(
            node("0.0", text = "桌面", resourceId = "id/home_v2", focused = true),
        )
        val secondDevice = StubDevice(observation = changedHome)
        val secondLlm = QueueLlm(
            toolResponse("finish", """{"success":true,"summary":"重新规划完成"}"""),
        )
        val second = run(
            device = secondDevice,
            llm = secondLlm,
            cache = cache,
            instruction = "打开影视仓搜索庆余年并播放",
        )

        assertTrue(second.success)
        assertEquals(AgentExecutionPath.SLOW_PATH, second.path)
        assertTrue(secondDevice.actions.none { it.startsWith("launch:") })
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `超过二十步的成功轨迹不写入缓存`() = runTest {
        val (cache, store) = createCache()
        val pages = (0..21).map { index ->
            observation(node("0.0", text = "第 $index 页", resourceId = "id/page_$index"))
        }
        val device = StubDevice(observation = pages.first())
        device.enqueueObservations(*pages.toTypedArray())
        val responses = buildList {
            repeat(21) {
                add(toolResponse("press_key", """{"key":"DPAD_RIGHT","count":1}"""))
            }
            add(toolResponse("finish", """{"success":true,"summary":"已完成"}"""))
        }
        val llm = QueueLlm(*responses.toTypedArray())
        val loop = AgentLoop(
            device = device,
            llm = llm,
            clock = TestClock(),
            targetPackageName = "com.huawei.himovceie",
            taskCache = cache,
            targetAppVersion = "5.0.46",
            activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
        )

        val result = loop.run(task(instruction = "打开影视仓搜索庆余年并播放"))

        assertTrue(result.success)
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `快路径回放替换剧集变量`() = runTest {
        val (cache, _) = createCache()
        val playingPage = observation(
            node("0.0", text = "播放页", resourceId = "id/playing"),
        )
        val firstRunner = RecordingPlaybackRunner(
            PlaybackResult(
                success = true,
                step = PlaybackStep.DONE,
                title = "庆余年",
                episode = 1,
                mediaState = MediaState(playbackState = PlaybackState.PLAYING),
            ),
        )
        val firstDevice = StubDevice(observation = home)
        firstDevice.enqueueObservations(home, playingPage)
        val firstLlm = QueueLlm(
            toolResponse("play", """{"keyword":"庆余年","episode":1}"""),
            toolResponse(
                "finish",
                """{"success":true,"summary":"已开始播放庆余年 第 1 集","title":"庆余年","episode":1}""",
            ),
        )
        val first = run(
            device = firstDevice,
            llm = firstLlm,
            cache = cache,
            instruction = "打开影视仓搜索庆余年并播放",
            playback = firstRunner,
        )
        assertTrue(first.success)

        val secondRunner = RecordingPlaybackRunner(
            PlaybackResult(
                success = true,
                step = PlaybackStep.DONE,
                title = "繁花",
                episode = 3,
                mediaState = MediaState(playbackState = PlaybackState.PLAYING),
            ),
        )
        val secondDevice = StubDevice(observation = home)
        secondDevice.enqueueObservations(home, playingPage)
        val secondLlm = QueueLlm()
        val second = run(
            device = secondDevice,
            llm = secondLlm,
            cache = cache,
            instruction = "打开影视仓搜索繁花并播放第三集",
            playback = secondRunner,
        )

        assertTrue(second.success)
        assertEquals(AgentExecutionPath.FAST_PATH_HIT, second.path)
        assertTrue(secondLlm.requests.isEmpty())
        assertEquals(3, secondRunner.requests.first().episode)
        assertTrue(second.summary.contains("繁花"))
        assertTrue(second.summary.contains("第 3 集"))
    }

    @Test
    fun `完整轨迹换片名仍走快路径`() = runTest {
        val (cache, _) = createCache()
        val firstSearchPage = observation(
            node("0.0", text = "庆余年", resourceId = "id/card", focused = true),
        )
        val firstRunner = RecordingPlaybackRunner(
            PlaybackResult(
                success = true,
                step = PlaybackStep.DONE,
                title = "庆余年",
                episode = 1,
                mediaState = MediaState(playbackState = PlaybackState.PLAYING),
            ),
        )
        val firstDevice = StubDevice(observation = home)
        firstDevice.enqueueObservations(home, firstSearchPage, detailPage)
        val firstLlm = QueueLlm(
            toolResponse("launch_app", """{"packageName":"com.huawei.himovceie"}"""),
            toolResponse("search", """{"keyword":"庆余年"}"""),
            toolResponse("play", """{"keyword":"庆余年","episode":1}"""),
            toolResponse(
                "finish",
                """{"success":true,"summary":"已开始播放庆余年 第 1 集","title":"庆余年","episode":1}""",
            ),
        )
        val first = run(
            device = firstDevice,
            llm = firstLlm,
            cache = cache,
            instruction = "打开影视仓搜索庆余年并播放",
            search = StubSearch(),
            playback = firstRunner,
        )
        assertTrue(first.success)

        val secondSearchPage = observation(
            node("0.0", text = "繁花", resourceId = "id/card", focused = true),
        )
        val secondRunner = RecordingPlaybackRunner(
            PlaybackResult(
                success = true,
                step = PlaybackStep.DONE,
                title = "繁花",
                episode = 1,
                mediaState = MediaState(playbackState = PlaybackState.PLAYING),
            ),
        )
        val secondDevice = StubDevice(observation = home)
        secondDevice.enqueueObservations(home, secondSearchPage, detailPage)
        val secondLlm = QueueLlm()
        val secondSearch = StubSearch()
        val second = run(
            device = secondDevice,
            llm = secondLlm,
            cache = cache,
            instruction = "打开影视仓搜索繁花并播放",
            search = secondSearch,
            playback = secondRunner,
        )

        assertTrue(second.success)
        assertEquals(AgentExecutionPath.FAST_PATH_HIT, second.path)
        assertTrue(secondLlm.requests.isEmpty())
        assertEquals(listOf("繁花"), secondSearch.keywords)
        assertEquals("繁花", secondRunner.requests.first().keyword)
        assertTrue(second.summary.contains("繁花"))
    }

    @Test
    fun `快路径命中时任务开始和结束审计标记为 FAST`() = runTest {
        val (cache, _) = createCache()
        populate(cache)
        val audit = InMemoryAuditLogger()
        val device = StubDevice(observation = home)
        device.enqueueObservations(home, searchPage, detailPage)
        val loop = AgentLoop(
            device = device,
            llm = QueueLlm(),
            clock = TestClock(),
            search = StubSearch(),
            targetPackageName = "com.huawei.himovceie",
            taskCache = cache,
            targetAppVersion = "5.0.46",
            activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
            auditLogger = audit,
        )

        val result = loop.run(task(instruction = "打开影视仓搜索庆余年并播放"))

        assertTrue(result.success)
        val start = audit.events().first { it.type == AuditEventType.TASK_START }
        val end = audit.events().first { it.type == AuditEventType.TASK_END }
        assertEquals(AuditPath.FAST, start.path)
        assertEquals(AuditPath.FAST, end.path)
        assertTrue(audit.events().any { it.type == AuditEventType.ACTION && it.path == AuditPath.FAST })
    }

    @Test
    fun `慢路径任务审计标记为 SLOW`() = runTest {
        val audit = InMemoryAuditLogger()
        val device = StubDevice(observation = home)
        device.enqueueObservations(home, searchPage)
        val loop = AgentLoop(
            device = device,
            llm = QueueLlm(toolResponse("finish", """{"success":true,"summary":"完成"}""")),
            clock = TestClock(),
            targetPackageName = "com.huawei.himovceie",
            auditLogger = audit,
            activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
        )

        val result = loop.run(task(instruction = "打开影视仓搜索庆余年并播放"))

        assertTrue(result.success)
        assertTrue(audit.events().filter { it.type == AuditEventType.TASK_START }.all { it.path == AuditPath.SLOW })
        assertTrue(audit.events().filter { it.type == AuditEventType.TASK_END }.all { it.path == AuditPath.SLOW })
    }

    private suspend fun populate(cache: TaskCache) {
        val device = StubDevice(observation = home)
        device.enqueueObservations(home, searchPage, detailPage)
        val llm = QueueLlm(
            toolResponse("launch_app", """{"packageName":"com.huawei.himovceie"}"""),
            toolResponse("search", """{"keyword":"庆余年"}"""),
            toolResponse(
                "finish",
                """{"success":true,"summary":"已开始播放庆余年","title":"庆余年","episode":1}""",
            ),
        )
        val result = run(
            device = device,
            llm = llm,
            cache = cache,
            instruction = "打开影视仓搜索庆余年并播放",
            search = StubSearch(),
        )
        assertTrue(result.success)
        assertEquals(AgentExecutionPath.SLOW_PATH, result.path)
    }

    @Test
    fun `快路径缓存环境携带任务解析出的插件标识`() = runTest {
        val (cache, store) = createCache()
        val device = StubDevice(
            observation = home.copy(packageName = "com.hunantv.license"),
        )
        device.enqueueObservations(home, searchPage)
        val loop = AgentLoop(
            device = device,
            llm = QueueLlm(
                toolResponse(
                    "launch_app",
                    """{"packageName":"com.hunantv.license"}""",
                ),
                toolResponse("finish", """{"success":true,"summary":"已完成"}"""),
            ),
            clock = TestClock(),
            targetPackageName = "com.huawei.himovceie",
            taskCache = cache,
            targetAppVersion = null,
            activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
            defaultAppId = "mgtv",
            installedAppPlugins = listOf(
                com.ohmytv.core.apps.ActiveAppPlugin(
                    com.ohmytv.core.apps.mgtv.MgtvPlugin(),
                    "com.hunantv.license",
                    "9.0",
                ),
            ),
        )

        val result = loop.run(task(instruction = "播放庆余年"))

        assertTrue(result.success)
        val entry = store.all().single()
        assertEquals("mgtv", entry.pluginId)
        assertEquals("com.hunantv.license", entry.targetPackageName)
    }

    private suspend fun run(
        device: StubDevice,
        llm: LlmClient,
        cache: TaskCache,
        instruction: String,
        version: String? = "5.0.46",
        search: SearchGateway? = null,
        playback: PlaybackRunner? = null,
    ): AgentResult {
        val loop = AgentLoop(
            device = device,
            llm = llm,
            clock = TestClock(),
            search = search,
            playback = playback,
            targetPackageName = "com.huawei.himovceie",
            deniedLaunchPackages = emptySet(),
            taskCache = cache,
            targetAppVersion = version,
            activePlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
        )
        return loop.run(task(instruction = instruction, config = agentConfig()))
    }

    private fun createCache(): Pair<TaskCache, InMemoryTaskCacheStore> {
        val store = InMemoryTaskCacheStore()
        return DefaultTaskCache(store, TaskCacheMatcher(), TestClock()) to store
    }

    private object ApprovedGate : AgentConfirmationGate {
        override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean = true
    }
}
