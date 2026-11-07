package com.onmytv.testkit

import com.onmytv.core.device.ActionResult
import com.onmytv.core.device.Bounds
import com.onmytv.core.device.Key
import com.onmytv.core.device.MediaState
import com.onmytv.core.device.Observation
import com.onmytv.core.device.PlaybackState
import com.onmytv.core.device.Screenshot
import com.onmytv.core.device.SwipeDirection
import com.onmytv.core.device.UiNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScriptedDeviceGatewayTest {

    private fun observation(label: String): Observation = Observation(
        packageName = "com.onmytv.mockapp",
        nodes = listOf(
            UiNode(nodeId = label, bounds = Bounds(0, 0, 100, 100)),
        ),
        timestampMs = label.length.toLong(),
    )

    @Test
    fun emptyScriptReturnsDefaults() = runBlocking {
        val gateway = ScriptedDeviceGateway()

        assertEquals(Observation(), gateway.observe())
        val screenshot = gateway.screenshot("empty")
        assertNull(screenshot.bytes)
        assertTrue(screenshot.isBlack)
        assertEquals(PlaybackState.UNKNOWN, gateway.mediaState().playbackState)
        assertTrue(gateway.tap(nodeId = "node").success)
        gateway.waitFor(10)

        assertEquals(
            listOf(
                DeviceAction.Observe,
                DeviceAction.ScreenshotAction("empty"),
                DeviceAction.ReadMediaState,
                DeviceAction.Tap("node", null, null),
                DeviceAction.Wait(10),
            ),
            gateway.actions,
        )
    }

    @Test
    fun fourCursorCategoriesAdvanceIndependently() = runBlocking {
        val firstObservation = observation("首页")
        val secondObservation = observation("结果页")
        val screenshot = Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = false)
        val playing = MediaState(playbackState = PlaybackState.PLAYING)
        val paused = MediaState(playbackState = PlaybackState.PAUSED)
        val failure = ActionResult(success = false, error = "注入失败")
        val gateway = ScriptedDeviceGateway(
            DeviceScript(
                observations = listOf(firstObservation, secondObservation),
                screenshots = listOf(screenshot),
                mediaStates = listOf(playing, paused),
                actionResults = listOf(failure),
            ),
        )

        assertEquals(firstObservation, gateway.observe())
        assertEquals(screenshot, gateway.screenshot("first"))
        assertEquals(playing, gateway.mediaState())
        assertFalse(gateway.tap(nodeId = "a").success)
        assertEquals(secondObservation, gateway.observe())
        assertEquals(screenshot, gateway.screenshot("second"))
        assertEquals(paused, gateway.mediaState())
    }

    @Test
    fun exhaustedScriptRepeatsLastItem() = runBlocking {
        val firstObservation = observation("一")
        val lastObservation = observation("二")
        val lastMediaState = MediaState(playbackState = PlaybackState.PLAYING)
        val lastScreenshot = Screenshot(bytes = null, isBlack = true)
        val gateway = ScriptedDeviceGateway(
            DeviceScript(
                observations = listOf(firstObservation, lastObservation),
                screenshots = listOf(lastScreenshot),
                mediaStates = listOf(lastMediaState),
                actionResults = listOf(ActionResult(success = true)),
            ),
        )

        assertEquals(firstObservation, gateway.observe())
        assertEquals(lastObservation, gateway.observe())
        assertEquals(lastObservation, gateway.observe())
        assertEquals(lastObservation, gateway.observe())

        assertEquals(lastScreenshot, gateway.screenshot("one"))
        assertEquals(lastScreenshot, gateway.screenshot("two"))
        assertEquals(lastMediaState, gateway.mediaState())
        assertEquals(lastMediaState, gateway.mediaState())
        assertTrue(gateway.tap(nodeId = "one").success)
        assertTrue(gateway.tap(nodeId = "two").success)
    }

    @Test
    fun actionsAreRecordedInCallOrder() = runBlocking {
        val gateway = ScriptedDeviceGateway()

        gateway.launchApp("com.onmytv.mockapp")
        gateway.tap(nodeId = "node", x = null, y = null)
        gateway.setText(nodeId = "node", text = "庆余年", submit = true)
        gateway.pressKey(Key.DPAD_CENTER, count = 2)
        gateway.swipe(SwipeDirection.DOWN, durationMs = 300)
        gateway.screenshot("reason")
        gateway.observe()
        gateway.mediaState()
        gateway.waitFor(50)

        assertEquals(
            listOf(
                DeviceAction.LaunchApp("com.onmytv.mockapp"),
                DeviceAction.Tap("node", null, null),
                DeviceAction.SetText("node", "庆余年", true),
                DeviceAction.PressKey(Key.DPAD_CENTER, 2),
                DeviceAction.Swipe(SwipeDirection.DOWN, 300),
                DeviceAction.ScreenshotAction("reason"),
                DeviceAction.Observe,
                DeviceAction.ReadMediaState,
                DeviceAction.Wait(50),
            ),
            gateway.actions,
        )
    }

    @Test
    fun failedActionResultDoesNotAffectOtherCursors() = runBlocking {
        val failure = ActionResult(success = false, error = "第一次失败")
        val gateway = ScriptedDeviceGateway(
            DeviceScript(
                observations = listOf(observation("详情页")),
                actionResults = listOf(failure, ActionResult(success = true)),
            ),
        )

        assertFalse(gateway.tap(nodeId = "first").success)
        assertTrue(gateway.pressKey(Key.DPAD_CENTER).success)
        assertTrue(gateway.tap(nodeId = "third").success)
        assertEquals(observation("详情页"), gateway.observe())
    }

    @Test
    fun actionsSnapshotIsThreadSafe() = runBlocking {
        val gateway = ScriptedDeviceGateway()
        val jobs = (1..50).map { index ->
            launch(Dispatchers.Default) {
                gateway.tap(nodeId = "node-$index")
            }
        }
        jobs.forEach { it.join() }

        val snapshot = gateway.actions
        assertEquals(50, snapshot.size)

        gateway.tap(nodeId = "after-snapshot")
        assertEquals(50, snapshot.size)
        assertEquals(51, gateway.actions.size)
    }
}
