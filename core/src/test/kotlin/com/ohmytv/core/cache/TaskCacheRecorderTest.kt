package com.ohmytv.core.cache

import com.ohmytv.core.agent.arguments
import com.ohmytv.core.agent.intArg
import com.ohmytv.core.agent.node
import com.ohmytv.core.agent.observation
import com.ohmytv.core.agent.stringArg
import com.ohmytv.core.agent.toolCall
import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.SensitiveFieldRegistry
import com.ohmytv.core.device.SensitiveTextRedactor
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TaskCacheRecorderTest {

    @BeforeTest
    fun installPluginSensitiveFields() {
        SensitiveTextRedactor.installFieldRegistry(
            SensitiveFieldRegistry.of(TvBoxPlugin().sensitiveFields),
        )
    }

    @AfterTest
    fun resetSensitiveFields() {
        SensitiveTextRedactor.installFieldRegistry(SensitiveFieldRegistry.EMPTY)
    }

    private val screen = ScreenSize(1920, 1080)
    private val idle = MediaState(playbackState = PlaybackState.IDLE)
    /** 模拟插件按能力标签计算出的起播/换源工具名。 */
    private val PLAYBACK_TOOLS = setOf("play", "switch_source")
    private val sensitiveExtension = listOf("m", "3", "u", "8").joinToString("")
    private val playUrlField = listOf("tv", "Play", "Url").joinToString("")
    private val fakeSensitiveUrl = "http" + "://" + "example.com" + "/video." + sensitiveExtension

    @Test
    fun `tap 步骤保存选择器并移除旧 nodeId`() {
        val page = observation(
            node("0.1", text = "搜索", resourceId = "id/search", clickable = true, focused = true),
        )
        val call = toolCall("tap", arguments("nodeId" to stringArg("0.1")))

        val step = TaskCacheRecorder.buildStep(call, page, idle, screen, emptyMap())

        assertNotNull(step)
        assertEquals("tap", step.toolName)
        assertEquals("id/search", step.selector?.resourceId)
        assertNull(step.arguments["nodeId"])
        assertEquals("搜索", step.anchor?.text)
        assertEquals(true, step.anchor?.focused)
        assertEquals("idle", step.anchor?.mediaState)
    }

    @Test
    fun `search 关键词替换为片名变量`() {
        val page = observation(node("0.0", text = "搜索页", resourceId = "id/search"))
        val call = toolCall("search", arguments("keyword" to stringArg("庆余年")))

        val step = TaskCacheRecorder.buildStep(
            call,
            page,
            idle,
            screen,
            mapOf("title" to "庆余年"),
        )

        assertNotNull(step)
        assertEquals("{{title}}", step.arguments["keyword"]?.toString()?.trim('"'))
    }

    @Test
    fun `play 剧集替换为剧集变量`() {
        val page = observation(node("0.0", text = "详情页", resourceId = "id/detail"))
        val call = toolCall(
            "play",
            arguments("keyword" to stringArg("庆余年"), "episode" to intArg(3)),
        )

        val step = TaskCacheRecorder.buildStep(
            call,
            page,
            idle,
            screen,
            mapOf("title" to "庆余年", "episode" to "3"),
            playbackTools = PLAYBACK_TOOLS,
        )

        assertNotNull(step)
        assertEquals("{{title}}", step.arguments["keyword"]?.toString()?.trim('"'))
        assertEquals("{{episode}}", step.arguments["episode"]?.toString()?.trim('"'))
    }

    @Test
    fun `起播步骤缺少剧集参数时补占位符`() {
        val page = observation(node("0.0", text = "详情页", resourceId = "id/detail"))
        val call = toolCall("play", arguments("keyword" to stringArg("庆余年")))

        val step = TaskCacheRecorder.buildStep(
            call,
            page,
            idle,
            screen,
            mapOf("title" to "庆余年"),
            playbackTools = PLAYBACK_TOOLS,
        )

        assertNotNull(step)
        assertEquals("{{episode}}", step.arguments["episode"]?.toString()?.trim('"'))
    }

    @Test
    fun `按能力集合声明的起播工具才补剧集占位`() {
        val page = observation(node("0.0", text = "详情页", resourceId = "id/detail"))
        val call = toolCall("my_play", arguments("keyword" to stringArg("庆余年")))

        val step = TaskCacheRecorder.buildStep(
            call,
            page,
            idle,
            screen,
            mapOf("title" to "庆余年"),
            playbackTools = setOf("my_play"),
        )

        assertNotNull(step)
        assertEquals("{{episode}}", step.arguments["episode"]?.toString()?.trim('"'))
    }

    @Test
    fun `未声明能力的工具不补剧集占位`() {
        val page = observation(node("0.0", text = "详情页", resourceId = "id/detail"))
        val call = toolCall("play", arguments("keyword" to stringArg("庆余年")))

        val step = TaskCacheRecorder.buildStep(
            call,
            page,
            idle,
            screen,
            mapOf("title" to "庆余年"),
        )

        assertNotNull(step)
        assertNull(step.arguments["episode"])
    }

    @Test
    fun `含播放地址的文本步骤不进入缓存`() {
        val page = observation(node("0.1", text = "输入框", resourceId = "id/input"))
        val call = toolCall(
            "set_text",
            arguments(
                "nodeId" to stringArg("0.1"),
                "text" to stringArg(fakeSensitiveUrl),
            ),
        )

        assertNull(TaskCacheRecorder.buildStep(call, page, idle, screen, emptyMap()))
    }

    @Test
    fun `播放地址资源不作为选择器或锚点`() {
        val page = observation(
            node(
                "0.1",
                text = "播放地址",
                resourceId = "com.huawei.himovceie:id/" + playUrlField,
                focused = true,
            ),
        )
        val call = toolCall("tap", arguments("nodeId" to stringArg("0.1")))

        val step = TaskCacheRecorder.buildStep(call, page, idle, screen, emptyMap())

        assertNotNull(step)
        assertNull(step.selector?.resourceId)
        assertNull(step.anchor?.resourceId)
        assertNull(step.anchor?.text)
        assertEquals(true, step.anchor?.focused)
    }

    @Test
    fun `超过二十步的轨迹不生成缓存条目`() {
        val steps = List(TaskCacheRecorder.MAX_STEPS + 1) {
            CachedStep(
                toolName = "wait",
                arguments = buildJsonObject { put("ms", 1) },
            )
        }

        assertNull(
            TaskCacheRecorder.buildEntry(
                taskIntent = TaskIntentExtractor.extract("打开影视仓搜索庆余年并播放"),
                environment = environment(),
                steps = steps,
                finalAnchor = null,
                result = TaskCacheResult(),
                now = 1L,
            ),
        )
    }

    @Test
    fun `空轨迹不生成缓存条目`() {
        assertNull(
            TaskCacheRecorder.buildEntry(
                taskIntent = TaskIntentExtractor.extract("打开影视仓搜索庆余年并播放"),
                environment = environment(),
                steps = emptyList(),
                finalAnchor = null,
                result = TaskCacheResult(),
                now = 1L,
            ),
        )
    }

    @Test
    fun `二十步轨迹可以生成缓存条目`() {
        val steps = List(TaskCacheRecorder.MAX_STEPS) {
            CachedStep(
                toolName = "wait",
                arguments = buildJsonObject { put("ms", 1) },
            )
        }

        val entry = TaskCacheRecorder.buildEntry(
            taskIntent = TaskIntentExtractor.extract("打开影视仓搜索庆余年并播放"),
            environment = environment(),
            steps = steps,
            finalAnchor = null,
            result = TaskCacheResult(),
            now = 1L,
        )

        assertNotNull(entry)
        assertEquals(TaskCacheRecorder.MAX_STEPS, entry.steps.size)
    }

    @Test
    fun `结果摘要模板化片名和剧集`() {
        val result = TaskCacheRecorder.buildResult(
            summary = "已开始播放《庆余年》第 1 集",
            title = "庆余年",
            source = "玩偶哥哥",
            episode = 1,
            playbackState = "playing",
            variables = mapOf("title" to "庆余年", "episode" to "1", "source" to "玩偶哥哥"),
        )

        assertEquals("已开始播放《{{title}}》第 {{episode}} 集", result.summary)
        assertEquals("{{title}}", result.title)
        assertEquals("{{source}}", result.source)
        assertEquals(1, result.episode)
    }

    @Test
    fun `含播放地址的意图不生成缓存条目`() {
        val intent = TaskIntentExtractor.extract("播放" + fakeSensitiveUrl)
        val steps = listOf(
            CachedStep(
                toolName = "wait",
                arguments = buildJsonObject { put("ms", 1) },
            ),
        )

        assertNull(
            TaskCacheRecorder.buildEntry(
                taskIntent = intent,
                environment = environment(),
                steps = steps,
                finalAnchor = null,
                result = TaskCacheResult(),
                now = 1L,
            ),
        )
    }

    @Test
    fun `play 卡片步骤移除 cardNodeId 并改用片名关键词`() {
        val page = observation(node("0.0", text = "搜索页", resourceId = "id/search"))
        val call = toolCall("play", arguments("cardNodeId" to stringArg("0.3")))

        val step = TaskCacheRecorder.buildStep(
            call,
            page,
            idle,
            screen,
            mapOf("title" to "庆余年"),
            playbackTools = PLAYBACK_TOOLS,
        )

        assertNotNull(step)
        assertNull(step.arguments["cardNodeId"])
        assertEquals("{{title}}", step.arguments["keyword"]?.toString()?.trim('"'))
        assertEquals("{{episode}}", step.arguments["episode"]?.toString()?.trim('"'))
    }

    @Test
    fun `锚点文本包含片名时不写入锚点文本`() {
        val page = observation(
            node("0.0", text = "庆余年", resourceId = "id/card", focused = true),
        )

        val anchor = TaskCacheRecorder.buildAnchor(
            page,
            idle,
            mapOf("title" to "庆余年"),
        )

        assertNotNull(anchor)
        assertNull(anchor.text)
        assertEquals("id/card", anchor.resourceId)
    }

    @Test
    fun `选择器文本包含片名时不写入文本选择器`() {
        val card = node("0.1", text = "庆余年", resourceId = "id/card")

        val selector = CachedSelector.fromNode(card, screen, mapOf("title" to "庆余年"))

        assertNull(selector.text)
        assertEquals("id/card", selector.resourceId)
    }

    private fun environment(): TaskCacheEnvironment = TaskCacheEnvironment(
        targetPackageName = "com.huawei.himovceie",
        targetAppVersion = "5.0.46",
        uiFingerprint = "fingerprint-a",
        screenWidth = 1920,
        screenHeight = 1080,
    )
}
