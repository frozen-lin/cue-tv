package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.SwipeDirection
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome

/** 测试用搜索结果卡片描述，只包含稳定字段。 */
internal data class CardFixture(
    val title: String,
    val source: String? = null,
    val note: String? = null,
)

internal fun fixtureNode(
    nodeId: String,
    text: String? = null,
    contentDescription: String? = null,
    resourceId: String? = null,
    className: String? = "android.widget.TextView",
    bounds: Bounds = Bounds(0, 0, 100, 50),
    clickable: Boolean = false,
    focused: Boolean = false,
): UiNode = UiNode(
    nodeId = nodeId,
    text = text,
    contentDescription = contentDescription,
    resourceId = resourceId,
    className = className,
    bounds = bounds,
    clickable = clickable,
    focused = focused,
)

/** 真实影视仓搜索结果页：mSearchTitle + mGridView + 卡片。 */
internal fun realSearchObservation(
    cards: List<CardFixture> = listOf(
        CardFixture("庆余年", "玩偶哥哥┃4K弹幕", "全36集"),
        CardFixture("庆余年 第二季", "热播┃多线", "全36集"),
        CardFixture("庆余年 特辑", "玩偶哥哥┃4K弹幕", "纪录片"),
    ),
): Observation {
    val nodes = mutableListOf<UiNode>()
    // 普通搜索结果页左侧也有搜索词侧栏，不能当作快速搜索页标记。
    nodes += fixtureNode(
        nodeId = "0.0.0",
        text = "庆余年",
        resourceId = "com.huawei.himovceie:id/mGridViewWord",
        bounds = Bounds(0, 0, 200, 40),
    )
    nodes += fixtureNode(
        nodeId = "0.0",
        text = "搜索(${cards.size}/32)",
        resourceId = "com.huawei.himovceie:id/mSearchTitle",
        bounds = Bounds(0, 0, 400, 40),
    )
    nodes += fixtureNode(
        nodeId = "0.2",
        resourceId = "com.huawei.himovceie:id/mGridView",
        className = "android.widget.GridView",
        bounds = Bounds(0, 80, 1920, 1080),
    )
    cards.forEachIndexed { index, card ->
        val cardPath = "0.2.$index"
        nodes += fixtureNode(
            nodeId = cardPath,
            bounds = Bounds(75 + index * 300, 120, 350 + index * 300, 420),
            clickable = true,
        )
        nodes += fixtureNode(
            nodeId = "$cardPath.0",
            text = card.source,
            resourceId = "com.huawei.himovceie:id/tvYear",
            bounds = Bounds(75 + index * 300, 130, 350 + index * 300, 160),
        )
        nodes += fixtureNode(
            nodeId = "$cardPath.1",
            text = card.note,
            resourceId = "com.huawei.himovceie:id/tvNote",
            bounds = Bounds(75 + index * 300, 165, 350 + index * 300, 195),
        )
        nodes += fixtureNode(
            nodeId = "$cardPath.2.1",
            text = card.title,
            resourceId = "com.huawei.himovceie:id/tvName",
            bounds = Bounds(75 + index * 300, 200, 350 + index * 300, 240),
        )
    }
    return Observation(packageName = "com.huawei.himovceie", nodes = nodes)
}

/** 真实影视仓详情页，可控制是否已经进入播放页。 */
internal fun realDetailObservation(
    episodeCount: Int = 3,
    playerVisible: Boolean = false,
    fullscreen: Boolean = false,
    previewFullscreen: Boolean = false,
    source: String = "来源：玩偶哥哥┃4K弹幕",
    quickSearch: Boolean = false,
    blockedButton: String? = null,
    blockedButtonFocused: Boolean = false,
): Observation {
    val nodes = mutableListOf<UiNode>()
    nodes += fixtureNode(
        nodeId = "0.0",
        text = "庆余年",
        resourceId = "com.huawei.himovceie:id/tvName",
        bounds = Bounds(825, 15, 1845, 61),
    )
    nodes += fixtureNode(
        nodeId = "0.1",
        text = source,
        resourceId = "com.huawei.himovceie:id/tvSite",
        bounds = Bounds(825, 69, 1200, 103),
    )
    if (playerVisible) {
        val playerBounds = if (fullscreen) Bounds(0, 0, 1920, 1080) else Bounds(75, 15, 795, 495)
        nodes += fixtureNode(
            nodeId = "0.1.0",
            resourceId = "com.huawei.himovceie:id/previewPlayer",
            className = "android.widget.FrameLayout",
            bounds = playerBounds,
        )
        nodes += fixtureNode(
            nodeId = "0.1.0.0",
            resourceId = "com.huawei.himovceie:id/mVideoView",
            className = "android.widget.FrameLayout",
            bounds = playerBounds,
        )
    } else {
        val previewBounds = if (previewFullscreen) {
            Bounds(0, 0, 1920, 1080)
        } else {
            Bounds(75, 15, 795, 495)
        }
        nodes += fixtureNode(
            nodeId = "0.1.0",
            resourceId = "com.huawei.himovceie:id/previewPlayerPlace",
            className = "android.view.View",
            bounds = previewBounds,
        )
    }
    repeat(episodeCount) { index ->
        nodes += fixtureNode(
            nodeId = "0.4.$index",
            text = "${index + 1}",
            resourceId = "com.huawei.himovceie:id/tvSeries",
            bounds = Bounds(
                left = 75 + (index % 6) * 297,
                top = 674 + (index / 6) * 89,
                right = 358 + (index % 6) * 297,
                bottom = 749 + (index / 6) * 89,
            ),
            focused = index == 0,
        )
    }
    // 播放地址节点只用于验证脱敏，文本不允许进入任何结果。
    nodes += fixtureNode(
        nodeId = "0.9",
        text = "https://example.test/secret/index.m3u8?token=hidden",
        resourceId = "com.huawei.himovceie:id/tvPlayUrl",
        bounds = Bounds(0, 0, 1, 1),
    )
    if (quickSearch) {
        nodes += fixtureNode(
            nodeId = "0.10",
            text = "快速搜索",
            resourceId = "com.huawei.himovceie:id/tvQuickSearch",
            className = "android.widget.Button",
            bounds = Bounds(1600, 1000, 1880, 1060),
            clickable = true,
        )
    }
    if (blockedButton != null) {
        nodes += fixtureNode(
            nodeId = "0.11",
            text = blockedButton,
            resourceId = "com.huawei.himovceie:id/vipButton",
            className = "android.widget.Button",
            bounds = Bounds(1400, 1000, 1700, 1060),
            clickable = true,
            focused = blockedButtonFocused,
        )
    }
    return Observation(packageName = "com.huawei.himovceie", nodes = nodes)
}

/** 假影视仓详情页：剧集按钮与显式播放按钮。 */
internal fun mockDetailObservation(
    episodeCount: Int = 3,
    source: String = "玩偶哥哥 | 4K弹幕",
    quickSearch: Boolean = false,
    blockedButton: String? = null,
): Observation {
    val nodes = mutableListOf<UiNode>()
    nodes += fixtureNode(
        nodeId = "0.0",
        text = "庆余年 第一季",
        resourceId = "com.ohmytv.mockapp:id/mock_detail_title",
        bounds = Bounds(40, 40, 1800, 100),
    )
    nodes += fixtureNode(
        nodeId = "0.1",
        text = source,
        resourceId = "com.ohmytv.mockapp:id/mock_source_name",
        bounds = Bounds(40, 110, 600, 150),
    )
    nodes += fixtureNode(
        nodeId = "0.2",
        resourceId = "com.ohmytv.mockapp:id/mock_episode_list",
        className = "android.widget.LinearLayout",
        bounds = Bounds(40, 300, 1880, 380),
    )
    repeat(episodeCount) { index ->
        nodes += fixtureNode(
            nodeId = "0.2.$index",
            text = "第 ${index + 1} 集",
            resourceId = "com.ohmytv.mockapp:id/mock_episode_$index",
            className = "android.widget.Button",
            bounds = Bounds(40 + index * 160, 300, 180 + index * 160, 380),
            clickable = true,
            focused = index == 0,
        )
    }
    nodes += fixtureNode(
        nodeId = "0.3",
        text = "播放",
        resourceId = "com.ohmytv.mockapp:id/mock_play_button",
        className = "android.widget.Button",
        bounds = Bounds(40, 700, 300, 780),
        clickable = true,
    )
    if (quickSearch) {
        nodes += fixtureNode(
            nodeId = "0.4",
            text = "快速搜索",
            resourceId = "com.ohmytv.mockapp:id/mock_quick_search",
            className = "android.widget.Button",
            bounds = Bounds(40, 800, 300, 860),
            clickable = true,
        )
    }
    if (blockedButton != null) {
        nodes += fixtureNode(
            nodeId = "0.5",
            text = blockedButton,
            resourceId = "com.ohmytv.mockapp:id/mock_buy_button",
            className = "android.widget.Button",
            bounds = Bounds(40, 880, 300, 940),
            clickable = true,
        )
    }
    return Observation(packageName = "com.ohmytv.mockapp", nodes = nodes)
}

/** 假影视仓播放页：整页就是一个全屏播放器。 */
internal fun mockPlayerObservation(playing: Boolean = true): Observation = Observation(
    packageName = "com.ohmytv.mockapp",
    nodes = listOf(
        fixtureNode(
            nodeId = "0.0",
            contentDescription = "视频画面",
            resourceId = "com.ohmytv.mockapp:id/mock_player_canvas",
            className = "android.view.View",
            bounds = Bounds(0, 0, 1920, 1080),
        ),
        fixtureNode(
            nodeId = "0.1",
            text = if (playing) "播放中" else "已暂停",
            resourceId = "com.ohmytv.mockapp:id/mock_player_state",
            bounds = Bounds(40, 60, 400, 110),
        ),
        fixtureNode(
            nodeId = "0.2",
            text = if (playing) "暂停" else "继续",
            resourceId = "com.ohmytv.mockapp:id/mock_player_toggle",
            className = "android.widget.Button",
            bounds = Bounds(40, 120, 200, 180),
            clickable = true,
        ),
    ),
)

/** 快速搜索页中的一个来源。 */
internal data class QuickSourceFixture(
    val source: String,
    val title: String = "庆余年 第一季",
    val note: String = "完结",
)

/** 真实影视仓快速搜索页：mGridView + 每行 tvName 文本。 */
internal fun realQuickSearchObservation(
    sources: List<QuickSourceFixture> = listOf(
        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
        QuickSourceFixture("热播┃多线"),
    ),
): Observation {
    val nodes = mutableListOf<UiNode>()
    nodes += fixtureNode(
        nodeId = "0.1",
        text = "庆余年",
        resourceId = "com.huawei.himovceie:id/tvSearchWord",
        bounds = Bounds(30, 105, 270, 169),
        clickable = true,
    )
    nodes += fixtureNode(
        nodeId = "0.2",
        resourceId = "com.huawei.himovceie:id/mGridView",
        className = "android.widget.GridView",
        bounds = Bounds(270, 105, 1920, 1080),
    )
    sources.forEachIndexed { index, item ->
        val cardPath = "0.2.$index"
        nodes += fixtureNode(
            nodeId = cardPath,
            bounds = Bounds(294, 300 + index * 70, 1880, 370 + index * 70),
            clickable = true,
        )
        nodes += fixtureNode(
            nodeId = "$cardPath.0",
            text = "${item.source}  ${item.title}  ${item.note}",
            resourceId = "com.huawei.himovceie:id/tvName",
            bounds = Bounds(294, 300 + index * 70, 1880, 370 + index * 70),
        )
    }
    return Observation(packageName = "com.huawei.himovceie", nodes = nodes)
}

/** 快速搜索空状态。 */
internal fun realQuickSearchEmptyObservation(): Observation = Observation(
    packageName = "com.huawei.himovceie",
    nodes = listOf(
        fixtureNode(
            nodeId = "0.0",
            text = "其他数据源中的相关资源, 没有找到可以尝试选词重搜",
            bounds = Bounds(443, 166, 1477, 208),
        ),
        fixtureNode(
            nodeId = "0.2",
            resourceId = "com.huawei.himovceie:id/mGridView",
            className = "android.widget.GridView",
            bounds = Bounds(443, 313, 1477, 913),
        ),
    ),
)

/** 假影视仓的来源选择面板。 */
internal fun mockSourcePanelObservation(
    sources: List<String> = listOf(
        "玩偶哥哥 | 4K弹幕 · 可用",
        "热播 | 多线 · 黑屏源",
        "VIP专享 | 会员 · VIP",
    ),
): Observation = Observation(
    packageName = "com.ohmytv.mockapp",
    nodes = sources.mapIndexed { index, label ->
        fixtureNode(
            nodeId = "0.1.$index",
            text = label,
            resourceId = "com.ohmytv.mockapp:id/mock_source_item_$index",
            className = "android.widget.Button",
            bounds = Bounds(40, 300 + index * 70, 1880, 360 + index * 70),
            clickable = true,
        )
    },
)


internal fun playbackStatus(
    mediaState: Boolean = true,
    screenshot: Boolean = true,
): DeviceStatus = DeviceStatus(
    channel = DeviceChannel.ACCESSIBILITY,
    available = true,
    capabilities = DeviceCapabilities(
        observe = true,
        tap = true,
        setText = true,
        pressKey = true,
        launchApp = true,
        mediaState = mediaState,
        screenshot = screenshot,
        dumpUi = true,
        swipe = true,
    ),
)

/** 便于测试构造能力矩阵。 */
internal fun capabilities(
    mediaState: Boolean = true,
    screenshot: Boolean = true,
): DeviceCapabilities = playbackStatus(mediaState, screenshot).capabilities

/** 记录调用次数的假搜索网关。 */
internal class PlaybackSearchGateway(
    private val outcome: SearchOutcome,
    private val throwOnSearch: Boolean = false,
) : SearchGateway {
    var calls: Int = 0
        private set

    override suspend fun search(keyword: String): SearchOutcome {
        calls += 1
        if (throwOnSearch) {
            throw IllegalStateException("搜索异常")
        }
        return outcome
    }
}

/** 测试记录下来的动作原语。 */
internal sealed interface PlaybackDeviceAction {
    data class LaunchApp(val packageName: String) : PlaybackDeviceAction

    data class Tap(val nodeId: String?, val expectedText: String?) : PlaybackDeviceAction

    data class PressKey(val key: Key) : PlaybackDeviceAction

    data object Observe : PlaybackDeviceAction

    data object ReadMediaState : PlaybackDeviceAction

    data class ScreenshotAction(val reason: String) : PlaybackDeviceAction
}

/**
 * core 模块内的脚本化设备网关。
 *
 * 与 testkit 的 ScriptedDeviceGateway 行为一致：每一类结果独立按顺序消费，
 * 耗尽后重复最后一个元素；动作结果默认成功。
 */
internal class PlaybackScriptedGateway(
    observations: List<Observation> = emptyList(),
    screenshotResults: List<Screenshot> = emptyList(),
    mediaStates: List<MediaState> = emptyList(),
    private val status: DeviceStatus = playbackStatus(),
    /** 指定 nodeId 的点击失败，用于验证选择剧集失败的分支。 */
    private val failTapNodeIds: Set<String> = emptySet(),
    /** 第 N 次按键（从 0 开始）失败；null 表示按键都成功。 */
    private val failPressKeyAtCall: Int? = null,
    /** 启动应用失败。 */
    private val launchFailure: ActionResult? = null,
) : DeviceGateway {
    private val observationCursor = Cursor(observations, Observation())
    private val screenshotCursor = Cursor(screenshotResults, Screenshot(bytes = null, isBlack = true))
    private val mediaStateCursor = Cursor(
        mediaStates,
        MediaState(playbackState = PlaybackState.UNKNOWN),
    )
    private val recorded = mutableListOf<PlaybackDeviceAction>()
    private var pressKeyCalls = 0

    val actions: List<PlaybackDeviceAction>
        get() = synchronized(recorded) { recorded.toList() }

    override fun status(): DeviceStatus = status

    override suspend fun launchApp(packageName: String): ActionResult {
        synchronized(recorded) { recorded += PlaybackDeviceAction.LaunchApp(packageName) }
        return launchFailure ?: ActionResult(success = true)
    }

    override suspend fun observe(): Observation = recordObservation()

    override suspend fun dumpUi(reason: String?): Observation = recordObservation()

    override suspend fun tap(
        nodeId: String?,
        x: Int?,
        y: Int?,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
        expectedObservation: Observation?,
    ): ActionResult {
        synchronized(recorded) {
            recorded += PlaybackDeviceAction.Tap(nodeId, expectedText)
        }
        if (nodeId in failTapNodeIds) {
            return ActionResult(success = false, error = "点击剧集失败")
        }
        return ActionResult(success = true)
    }

    override suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult = ActionResult(success = true)

    override suspend fun pressKey(key: Key, count: Int): ActionResult {
        val call = synchronized(recorded) {
            recorded += PlaybackDeviceAction.PressKey(key)
            pressKeyCalls++
        }
        if (failPressKeyAtCall == call - 1) {
            return ActionResult(success = false, error = "按键失败")
        }
        return ActionResult(success = true)
    }

    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult =
        ActionResult(success = true)

    override suspend fun screenshot(reason: String): Screenshot {
        synchronized(recorded) { recorded += PlaybackDeviceAction.ScreenshotAction(reason) }
        return screenshotCursor.next()
    }

    override suspend fun mediaState(): MediaState {
        synchronized(recorded) { recorded += PlaybackDeviceAction.ReadMediaState }
        return mediaStateCursor.next()
    }

    override suspend fun waitFor(ms: Long) = Unit

    private fun recordObservation(): Observation {
        synchronized(recorded) { recorded += PlaybackDeviceAction.Observe }
        return observationCursor.next()
    }

    private class Cursor<T>(private val items: List<T>, private val fallback: T) {
        private var index = 0

        fun next(): T {
            if (items.isEmpty()) {
                return fallback
            }
            val value = items[index]
            if (index < items.lastIndex) {
                index += 1
            }
            return value
        }
    }
}
