package com.ohmytv.core.cache

import com.ohmytv.core.agent.AgentToolCall
import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.DangerousActionCategory
import com.ohmytv.core.agent.DangerousActionSemantics
import com.ohmytv.core.agent.node
import com.ohmytv.core.agent.observation
import com.ohmytv.core.agent.stringArg
import com.ohmytv.core.agent.arguments
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditLogger
import com.ohmytv.core.audit.AuditPath
import com.ohmytv.core.audit.InMemoryAuditLogger
import com.ohmytv.core.audit.NoopAuditLogger
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.UiNode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TaskCacheReplayerTest {

    private val screen = ScreenSize(1920, 1080)
    private val idle = MediaState(playbackState = PlaybackState.IDLE)

    @Test
    fun `选择器优先使用 resource-id`() = runTest {
        val page = observation(
            node("0.1", text = "旧文本", resourceId = "id/name"),
            node("0.2", text = "旧文本"),
        )
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "tap",
            arguments = JsonObject(emptyMap()),
            selector = CachedSelector(resourceId = "id/name", text = "旧文本"),
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Success>(result)
        assertEquals("0.1", executor.calls.first().first.arguments["nodeId"]?.toString()?.trim('"'))
    }

    @Test
    fun `resource-id 未命中时回退到文本选择器`() = runTest {
        val page = observation(node("0.3", text = "目标文本"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "tap",
            arguments = JsonObject(emptyMap()),
            selector = CachedSelector(resourceId = "id/missing", text = "目标文本"),
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Success>(result)
        assertEquals("0.3", executor.calls.first().first.arguments["nodeId"]?.toString()?.trim('"'))
    }

    @Test
    fun `相对位置选择器在当前界面重新定位节点`() = runTest {
        val page = observation(node("0.4", text = "目标"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "tap",
            arguments = JsonObject(emptyMap()),
            selector = CachedSelector(
                relativeBounds = RelativeBounds(
                    left = 0.0,
                    top = 0.0,
                    right = 200.0 / screen.width,
                    bottom = 100.0 / screen.height,
                ),
            ),
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Success>(result)
        assertEquals("0.4", executor.calls.first().first.arguments["nodeId"]?.toString()?.trim('"'))
    }

    @Test
    fun `选择器无法解析时立即回退`() = runTest {
        val page = observation(node("0.1", text = "其他"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "tap",
            arguments = JsonObject(emptyMap()),
            selector = CachedSelector(resourceId = "id/missing"),
        )

        val result = replay(entry(listOf(step)), page, executor)

        val fallback = assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(fallback.reason.contains("选择器无法解析"))
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `期望锚点不匹配时立即回退`() = runTest {
        val page = observation(node("0.1", text = "首页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "press_key",
            arguments = buildJsonObject { put("key", JsonPrimitive("DPAD_CENTER")) },
            anchor = ExpectedAnchor(text = "搜索页"),
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `媒体状态锚点不匹配时立即回退`() = runTest {
        val page = observation(node("0.1", text = "播放页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "press_key",
            arguments = buildJsonObject { put("key", JsonPrimitive("MEDIA_PLAY_PAUSE")) },
            anchor = ExpectedAnchor(mediaState = "playing"),
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Fallback>(result)
    }

    @Test
    fun `工具执行失败时立即回退`() = runTest {
        val page = observation(node("0.1", text = "首页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, false, "点击失败", observation = page)
        }
        val step = CachedStep(
            toolName = "press_key",
            arguments = buildJsonObject { put("key", JsonPrimitive("DPAD_CENTER")) },
        )

        val result = replay(entry(listOf(step)), page, executor)

        val fallback = assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(fallback.reason.contains("工具执行失败"))
    }

    @Test
    fun `回放时替换片名变量`() = runTest {
        val page = observation(node("0.1", text = "搜索页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已搜索", observation = page)
        }
        val step = CachedStep(
            toolName = "search",
            arguments = buildJsonObject { put("keyword", JsonPrimitive("{{title}}")) },
        )

        val result = replay(
            entry(listOf(step)),
            page,
            executor,
            variables = mapOf("title" to "繁花"),
        )

        assertIs<TaskCacheReplayResult.Success>(result)
        assertEquals("繁花", executor.calls.first().first.arguments["keyword"]?.toString()?.trim('"'))
    }

    @Test
    fun `未填充变量时立即回退`() = runTest {
        val page = observation(node("0.1", text = "搜索页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已搜索", observation = page)
        }
        val step = CachedStep(
            toolName = "search",
            arguments = buildJsonObject { put("keyword", JsonPrimitive("{{title}}")) },
        )

        val result = replay(entry(listOf(step)), page, executor, variables = emptyMap())

        assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `最终期望锚点不匹配时回退`() = runTest {
        val page = observation(node("0.1", text = "搜索页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已搜索", observation = page)
        }
        val step = CachedStep(
            toolName = "search",
            arguments = buildJsonObject { put("keyword", JsonPrimitive("庆余年")) },
        )

        val result = replay(
            entry(listOf(step), finalAnchor = ExpectedAnchor(text = "播放页")),
            page,
            executor,
        )

        assertIs<TaskCacheReplayResult.Fallback>(result)
    }

    @Test
    fun `回放结果替换摘要片名和剧集`() = runTest {
        val page = observation(node("0.1", text = "播放页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已播放", observation = page)
        }
        val step = CachedStep(
            toolName = "play",
            arguments = buildJsonObject { put("keyword", JsonPrimitive("{{title}}")) },
        )
        val cachedResult = TaskCacheResult(
            summary = "已开始播放《{{title}}》第 {{episode}} 集",
            title = "{{title}}",
            episode = 1,
        )

        val result = replay(
            entry(listOf(step), result = cachedResult),
            page,
            executor,
            variables = mapOf("title" to "繁花", "episode" to "3"),
        )

        val success = assertIs<TaskCacheReplayResult.Success>(result)
        assertEquals("已开始播放《繁花》第 3 集", success.result.summary)
        assertEquals("繁花", success.result.title)
        assertEquals(3, success.result.episode)
    }

    @Test
    fun `节点工具缺少选择器时回退`() = runTest {
        val page = observation(node("0.1", text = "首页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "tap",
            arguments = buildJsonObject { put("nodeId", JsonPrimitive("0.1")) },
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `动作后界面读取失败时回退`() = runTest {
        val page = observation(node("0.1", text = "首页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(
                call.name,
                true,
                "已点击",
                observation = Observation(error = "读取失败"),
            )
        }
        val step = CachedStep(
            toolName = "press_key",
            arguments = buildJsonObject { put("key", JsonPrimitive("DPAD_CENTER")) },
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Fallback>(result)
    }

    @Test
    fun `取消后立即回退且不执行动作`() = runTest {
        val page = observation(node("0.1", text = "首页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "press_key",
            arguments = buildJsonObject { put("key", JsonPrimitive("DPAD_CENTER")) },
        )

        val result = replay(entry(listOf(step)), page, executor, isActive = { false })

        assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `回放步骤命中危险动作时回退`() = runTest {
        val page = observation(
            node("0.1", text = "立即安装", clickable = true, focused = true),
        )
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已确认", observation = page)
        }
        val step = CachedStep(
            toolName = "press_key",
            arguments = buildJsonObject { put("key", JsonPrimitive("DPAD_CENTER")) },
        )

        val result = replay(entry(listOf(step)), page, executor)

        val fallback = assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(fallback.reason.contains("危险动作"))
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `回放使用插件语义命中危险动作时回退`() = runTest {
        val page = observation(node("0.1", text = "扫码开通专属权益", focused = true))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "press_key",
            arguments = buildJsonObject { put("key", JsonPrimitive("DPAD_CENTER")) },
        )
        val semantics = listOf(
            DangerousActionSemantics(
                category = DangerousActionCategory.PAYMENT_MEMBERSHIP,
                strongPhrases = listOf("扫码开通专属权益"),
            ),
        )

        val result = replay(entry(listOf(step)), page, executor, dangerousSemantics = semantics)

        val fallback = assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(fallback.reason.contains("危险动作"))
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `未注入插件语义时不命中插件领域词`() = runTest {
        val page = observation(node("0.1", text = "扫码开通专属权益", focused = true))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "press_key",
            arguments = buildJsonObject { put("key", JsonPrimitive("DPAD_CENTER")) },
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Success>(result)
    }

    @Test
    fun `当前前台应用不是目标应用时回退`() = runTest {
        val page = Observation(
            packageName = "com.other.app",
            nodes = listOf(node("0.1", text = "搜索页")),
        )
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已搜索", observation = page)
        }
        val step = CachedStep(
            toolName = "search",
            arguments = buildJsonObject { put("keyword", JsonPrimitive("庆余年")) },
        )

        val result = replay(entry(listOf(step)), page, executor)

        val fallback = assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(fallback.reason.contains("前台应用"))
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `超过剩余时间时回退`() = runTest {
        val page = observation(node("0.1", text = "搜索页"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已搜索", observation = page)
        }
        val step = CachedStep(
            toolName = "search",
            arguments = buildJsonObject { put("keyword", JsonPrimitive("庆余年")) },
        )

        val result = replay(
            entry(listOf(step)),
            page,
            executor,
            remainingMs = { 0L },
        )

        val fallback = assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(fallback.reason.contains("超时"))
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `resource-id 多命中且无法消歧时回退`() = runTest {
        val page = observation(
            node("0.1", text = "第一项", resourceId = "id/item"),
            node("0.2", text = "第二项", resourceId = "id/item"),
        )
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "tap",
            arguments = JsonObject(emptyMap()),
            selector = CachedSelector(resourceId = "id/item"),
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Fallback>(result)
        assertTrue(executor.calls.isEmpty())
    }

    @Test
    fun `resource-id 多命中时用文本消歧`() = runTest {
        val page = observation(
            node("0.1", text = "第一项", resourceId = "id/item"),
            node("0.2", text = "第二项", resourceId = "id/item"),
        )
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "tap",
            arguments = JsonObject(emptyMap()),
            selector = CachedSelector(resourceId = "id/item", text = "第二项"),
        )

        val result = replay(entry(listOf(step)), page, executor)

        assertIs<TaskCacheReplayResult.Success>(result)
        assertEquals("0.2", executor.calls.first().first.arguments["nodeId"]?.toString()?.trim('"'))
    }

    @Test
    fun `快路径每一步写入 FAST 审计`() = runTest {
        val page = observation(node("0.1", text = "目标", resourceId = "id/name"))
        val executor = RecordingExecutor { call ->
            AgentToolResult(call.name, true, "已点击", observation = page)
        }
        val step = CachedStep(
            toolName = "tap",
            arguments = JsonObject(emptyMap()),
            selector = CachedSelector(resourceId = "id/name"),
        )
        val audit = InMemoryAuditLogger()

        val result = replay(entry(listOf(step, step)), page, executor, auditLogger = audit)

        assertIs<TaskCacheReplayResult.Success>(result)
        val actions = audit.events().filter { it.type == AuditEventType.ACTION }
        assertEquals(2, actions.size)
        assertTrue(actions.all { it.path == AuditPath.FAST })
        assertEquals(listOf("tap", "tap"), actions.map { it.tool })
    }

    private suspend fun replay(
        entry: TaskCacheEntry,
        page: Observation,
        executor: RecordingExecutor,
        variables: Map<String, String> = emptyMap(),
        isActive: () -> Boolean = { true },
        remainingMs: () -> Long = { Long.MAX_VALUE },
        auditLogger: AuditLogger = NoopAuditLogger,
        dangerousSemantics: List<DangerousActionSemantics> = emptyList(),
    ): TaskCacheReplayResult {
        val device = com.ohmytv.core.agent.StubDevice(observation = page, mediaState = idle)
        val replayer = TaskCacheReplayer(
            device = device,
            execute = executor::execute,
            auditLogger = auditLogger,
            clock = { 1_000L },
            dangerousSemantics = dangerousSemantics,
        )
        return replayer.replay(entry, variables, page, isActive, remainingMs)
    }

    private fun entry(
        steps: List<CachedStep>,
        finalAnchor: ExpectedAnchor? = null,
        result: TaskCacheResult = TaskCacheResult(),
    ): TaskCacheEntry = TaskCacheEntry(
        intent = "打开影视仓搜索庆余年并播放",
        normalizedIntent = "打开影视仓搜索并播放",
        targetPackageName = "com.huawei.himovceie",
        steps = steps,
        finalAnchor = finalAnchor,
        result = result,
    )

    private class RecordingExecutor(
        private val resultFactory: (AgentToolCall) -> AgentToolResult,
    ) {
        val calls = mutableListOf<Pair<AgentToolCall, Observation>>()

        suspend fun execute(call: AgentToolCall, observation: Observation): AgentToolResult {
            calls += call to observation
            return resultFactory(call)
        }
    }
}
