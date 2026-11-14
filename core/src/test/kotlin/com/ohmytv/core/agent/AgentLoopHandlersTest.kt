package com.ohmytv.core.agent

import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.InMemoryAuditLogger
import com.ohmytv.core.audit.NoopAuditLogger
import com.ohmytv.core.cache.NoOpTaskCache
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * AgentLoop 各 handler 的独立单测。
 *
 * 通过 [AgentExecutionContext] 注入假设备、假时钟和内存审计，
 * 只验证本段职责，不启动完整 AgentLoop。
 */
class AgentLoopHandlersTest {

    private val home = observation(node("0.0", text = "首页"))
    private val errorPage = observation(node("0.0", text = "加载失败，请重试"))

    @Test
    fun `LoopGuard 在上限内返回 null`() = runTest {
        val result = LoopGuard(context()).check()

        assertNull(result)
    }

    @Test
    fun `LoopGuard 超时返回总超时`() = runTest {
        val clock = TestClock(currentMillis = 0L, incrementOnRead = 200L)
        val context = context(clock = clock, limits = agentConfig(totalTimeoutMs = 50L))

        val result = LoopGuard(context).check()

        assertEquals(AgentErrorCode.TOTAL_TIMEOUT, result?.errorCode)
    }

    @Test
    fun `LoopGuard 步数达到上限返回 STEP_LIMIT`() = runTest {
        val context = context(
            limits = agentConfig(maxSteps = 2),
            state = AgentState(step = 2),
        )

        val result = LoopGuard(context).check()

        assertEquals(AgentErrorCode.STEP_LIMIT, result?.errorCode)
    }

    @Test
    fun `LoopGuard 连续无变化达到上限返回 NO_PROGRESS`() = runTest {
        val context = context(
            limits = agentConfig(maxConsecutiveNoChange = 3),
            state = AgentState(consecutiveNoChange = 3),
        )

        val result = LoopGuard(context).check()

        assertEquals(AgentErrorCode.NO_PROGRESS, result?.errorCode)
    }

    @Test
    fun `LoopGuard 已取消时返回 CANCELLED`() = runTest {
        val context = context(isCancelled = { true })

        val result = LoopGuard(context).check()

        assertEquals(AgentErrorCode.CANCELLED, result?.errorCode)
    }

    @Test
    fun `PopupCloseStep 关闭弹窗并推进观测`() = runTest {
        val popup = observation(
            node("0.0", text = "广告"),
            node("0.9", text = "关闭", clickable = true),
        )
        val device = StubDevice(observation = home)
        val audit = InMemoryAuditLogger()
        val context = context(device = device, observation = popup, auditLogger = audit)

        val handled = PopupCloseStep(context, PopupCloser(device)).closeIfPending()

        assertTrue(handled)
        assertEquals(1, context.popupCloseCount)
        assertEquals(home, context.observation)
        assertTrue(context.steps.any { it.toolName == "popup_close" })
        assertTrue(audit.events().any { it.type == AuditEventType.POPUP_CLOSED })
    }

    @Test
    fun `PopupCloseStep 没有弹窗时返回 false`() = runTest {
        val device = StubDevice(observation = home)
        val context = context(device = device, observation = home)

        val handled = PopupCloseStep(context, PopupCloser(device)).closeIfPending()

        assertFalse(handled)
        assertEquals(0, context.popupCloseCount)
    }

    @Test
    fun `DangerGate 非危险动作直接放行`() = runTest {
        val device = StubDevice(observation = home)
        val context = context(device = device, observation = home)
        val gate = DangerGate(context, tools(device = device), DenyAllConfirmationGate)

        val denied = gate.confirmIfDangerous(toolCall("observe"))

        assertFalse(denied)
        assertTrue(context.steps.isEmpty())
    }

    @Test
    fun `DangerGate 危险动作被拒绝时记录签名并跳过执行`() = runTest {
        val payment = observation(node("0.1", text = "立即购买", clickable = true))
        val device = StubDevice(observation = payment)
        val context = context(device = device, observation = payment)
        context.cacheable = true
        val gate = DangerGate(context, tools(device = device), DenyAllConfirmationGate)

        val denied = gate.confirmIfDangerous(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
        )

        assertTrue(denied)
        assertFalse(context.cacheable)
        assertTrue(context.dangerousEncountered)
        assertTrue(context.state.deniedActionSignatures.isNotEmpty())
        assertTrue(context.steps.any { it.outcome == AgentOutcome.C })
    }

    @Test
    fun `TrajectoryRecorder 记录可缓存步骤`() {
        val context = context(observation = home)
        context.cacheable = true

        TrajectoryRecorder(context, emptySet()).record(
            toolCall("press_key", arguments("key" to stringArg("BACK"))),
        )

        assertEquals(1, context.trajectory.size)
        assertTrue(context.cacheable)
    }

    @Test
    fun `TrajectoryRecorder 缺少观测时放弃整条轨迹`() {
        val context = context(observation = null)
        context.cacheable = true

        TrajectoryRecorder(context, emptySet()).record(
            toolCall("press_key", arguments("key" to stringArg("BACK"))),
        )

        assertFalse(context.cacheable)
        assertTrue(context.trajectory.isEmpty())
    }

    @Test
    fun `TrajectoryRecorder 忽略观测类与终止类工具`() {
        val context = context(observation = home)
        context.cacheable = true

        TrajectoryRecorder(context, emptySet()).record(toolCall("observe"))
        TrajectoryRecorder(context, emptySet()).record(toolCall("finish"))

        assertTrue(context.trajectory.isEmpty())
        assertTrue(context.cacheable)
    }

    @Test
    fun `TerminalBuilder 无终止语义时返回 null`() = runTest {
        val context = context()

        val result = TerminalBuilder(context, emptySet()).build(
            toolCall("tap"),
            AgentToolResult(toolName = "tap", success = true, summary = "已点击"),
        )

        assertNull(result)
    }

    @Test
    fun `TerminalBuilder 构造 finish 结果并记录进度`() = runTest {
        val context = context()

        val result = TerminalBuilder(context, emptySet()).build(
            toolCall("finish"),
            AgentToolResult(
                toolName = "finish",
                success = true,
                summary = "任务完成",
                terminal = AgentTerminal.Finish(
                    success = true,
                    summary = "任务完成",
                    title = "庆余年",
                ),
            ),
        )

        assertTrue(result?.success == true)
        assertEquals("庆余年", result?.title)
        assertEquals(AgentExecutionPath.SLOW_PATH, result?.path)
        assertTrue(context.steps.any { it.toolName == "finish" })
    }

    @Test
    fun `TerminalBuilder 构造 fail 结果`() = runTest {
        val context = context()

        val result = TerminalBuilder(context, emptySet()).build(
            toolCall("fail"),
            AgentToolResult(
                toolName = "fail",
                success = false,
                summary = "失败",
                terminal = AgentTerminal.Fail(reason = "没有找到结果"),
            ),
        )

        assertFalse(result?.success ?: true)
        assertEquals(AgentErrorCode.TOOL_FAILED, result?.errorCode)
    }

    @Test
    fun `StepPostProcessor 成功后更新观测与状态`() = runTest {
        val device = StubDevice(observation = errorPage)
        val context = context(device = device, observation = home)
        val processor = stepProcessor(context, device)

        processor.process(
            toolCall("tap", arguments("nodeId" to stringArg("0.0"))),
            AgentToolResult(
                toolName = "tap",
                success = true,
                summary = "已点击",
                observation = errorPage,
                mediaState = MediaState(playbackState = PlaybackState.IDLE),
            ),
        )

        assertEquals(errorPage, context.observation)
        assertEquals(1, context.state.step)
        assertTrue(context.steps.any { it.toolName == "tap" })
    }

    @Test
    fun `StepPostProcessor 反思为 B 时安排返回恢复`() = runTest {
        val device = StubDevice(observation = errorPage)
        val context = context(device = device, observation = home)
        val processor = stepProcessor(context, device)

        processor.process(
            toolCall("tap", arguments("nodeId" to stringArg("0.0"))),
            AgentToolResult(
                toolName = "tap",
                success = true,
                summary = "已点击",
                observation = errorPage,
            ),
        )

        assertEquals("press_key", context.pendingRecovery?.name)
    }

    @Test
    fun `StepPostProcessor 只打开应用时保持无观测`() = runTest {
        val device = StubDevice(observation = home)
        val context = context(device = device, observation = null)
        val processor = stepProcessor(context, device)

        processor.process(
            toolCall("launch_app", arguments("packageName" to stringArg("com.example"))),
            AgentToolResult(
                toolName = "launch_app",
                success = true,
                summary = "已启动",
                observation = null,
            ),
        )

        assertNull(context.observation)
        assertEquals(AgentOutcome.A, context.steps.last().outcome)
    }

    private fun stepProcessor(
        context: AgentExecutionContext,
        device: StubDevice,
    ): StepPostProcessor = StepPostProcessor(
        context = context,
        reflector = AgentReflector(null, context.limits, llmEnabled = false),
        notetaker = AgentNotetaker(null, context.limits, enabled = false),
        tools = tools(device = device),
    )

    private fun tools(device: StubDevice): AgentTools = AgentTools(
        device = device,
        config = agentConfig(),
        targetPackageName = "com.huawei.himovceie",
        isActive = { true },
    )

    private fun context(
        device: StubDevice = StubDevice(),
        clock: TestClock = TestClock(),
        limits: AgentConfig = agentConfig(),
        state: AgentState = AgentState(),
        observation: Observation? = null,
        mediaState: MediaState? = null,
        isCancelled: () -> Boolean = { false },
        auditLogger: com.ohmytv.core.audit.AuditLogger = NoopAuditLogger,
    ): AgentExecutionContext {
        val deadline = clock.nowMillis() + limits.totalTimeoutMs
        return AgentExecutionContext(
            task = task(config = limits),
            limits = limits,
            memory = AgentMemory(limits),
            device = device,
            clock = clock,
            deadline = deadline,
            status = StubDevice.DEFAULT_STATUS,
            taskCache = NoOpTaskCache,
            cacheEnabled = false,
            taskIntent = null,
            auditLogger = auditLogger,
            isCancelled = isCancelled,
            onProgress = {},
        ).apply {
            this.state = state
            this.observation = observation
            this.mediaState = mediaState
        }
    }
}
