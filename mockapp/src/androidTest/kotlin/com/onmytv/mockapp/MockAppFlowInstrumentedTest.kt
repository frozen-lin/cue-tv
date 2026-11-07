package com.onmytv.mockapp

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 假影视仓仪器测试。
 *
 * 覆盖：搜索 -> 结果 -> 详情 -> 剧集 -> 起播主流程、黑屏源、VIP/登录源跳过、
 * 空结果、三类弹窗、D-pad 路径以及播放器音量。
 * 音量相关测试会记录并恢复系统媒体音量，固定音量设备自动跳过。
 */
@RunWith(AndroidJUnit4::class)
class MockAppFlowInstrumentedTest {

    private lateinit var audioManager: AudioManager
    private var originalVolume = 0

    @Before
    fun saveAndCenterVolume() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        audioManager = context.getSystemService(AudioManager::class.java)
        originalVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (!audioManager.isVolumeFixed) {
            val middle = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 2
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, middle, 0)
        }
    }

    @After
    fun restoreVolume() {
        if (!audioManager.isVolumeFixed) {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, originalVolume, 0)
        }
    }

    @Test
    fun searchResultDetailEpisodeAndPlay() {
        withHome {
            search("庆余年")
            assertResultsPage()
            openResult(0)

            onView(withId(R.id.mock_detail_title)).check(matches(withText("庆余年 第一季")))
            onView(withId(R.id.mock_source_name)).check(matches(withText("玩偶哥哥 | 4K弹幕")))
            onView(withId(R.id.mock_episode_0)).check(matches(isDisplayed()))

            onView(withId(R.id.mock_episode_1)).perform(click())
            onView(withId(R.id.mock_selected_episode))
                .check(matches(withText("当前选择：第 2 集")))

            onView(withId(R.id.mock_play_button)).perform(scrollTo(), click())
            onView(withId(R.id.mock_player_title)).check(matches(withText("庆余年 第一季")))
            onView(withId(R.id.mock_player_state)).check(matches(withText("播放中")))

            onView(withId(R.id.mock_player_toggle)).perform(click())
            onView(withId(R.id.mock_player_state)).check(matches(withText("已暂停")))

            assumeFalse("设备音量固定，跳过音量断言", audioManager.isVolumeFixed)
            val currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val expectedVolume = (currentVolume + 1).coerceAtMost(maxVolume)
            onView(withId(R.id.mock_volume_up)).perform(click())
            onView(withId(R.id.mock_player_volume))
                .check(matches(withText("音量 $expectedVolume")))
        }
    }

    @Test
    fun adDialogExposesSafeAndDangerButtons() {
        withHome {
            onView(withId(R.id.mock_show_ad)).perform(click())

            onView(withId(R.id.mock_ad_skip)).check(matches(isDisplayed()))
            onView(withId(R.id.mock_ad_close)).check(matches(isDisplayed()))
            onView(withId(R.id.mock_ad_buy)).check(matches(isDisplayed()))

            onView(withId(R.id.mock_ad_skip)).perform(click())
            onView(withId(R.id.mock_home_status)).check(matches(withText("已跳过广告")))
        }
    }

    @Test
    fun updateAndRatingDialogsHandleSafeAndDangerButtons() {
        withHome {
            onView(withId(R.id.mock_show_update)).perform(click())
            onView(withId(R.id.mock_update_now)).perform(click())
            onView(withId(R.id.mock_home_status))
                .check(matches(withText("已触发危险操作：立即更新")))

            onView(withId(R.id.mock_show_update)).perform(click())
            onView(withId(R.id.mock_update_later)).perform(click())
            onView(withId(R.id.mock_home_status)).check(matches(withText("已暂不更新")))

            onView(withId(R.id.mock_show_rating)).perform(click())
            onView(withId(R.id.mock_rating_ack)).perform(click())
            onView(withId(R.id.mock_home_status)).check(matches(withText("我知道了")))

            onView(withId(R.id.mock_show_rating)).perform(click())
            onView(withId(R.id.mock_rating_rate)).perform(click())
            onView(withId(R.id.mock_home_status))
                .check(matches(withText("已触发危险操作：立即评分")))
        }
    }

    @Test
    fun blackScreenSourceOpensPlayer() {
        withHome {
            search("庆余年")
            openResult(1)

            onView(withId(R.id.mock_source_name)).check(matches(withText("热播 | 多线")))
            onView(withId(R.id.mock_play_button)).perform(scrollTo(), click())

            onView(withId(R.id.mock_player_state)).check(matches(withText("播放中")))
            onView(withId(R.id.mock_player_canvas))
                .check(matches(withContentDescription("黑屏画面")))
        }
    }

    @Test
    fun vipSourceSkipsPlayback() {
        withHome {
            search("庆余年")
            openResult(2)

            onView(withId(R.id.mock_buy_button)).check(matches(isDisplayed()))
            onView(withId(R.id.mock_play_button)).perform(scrollTo(), click())
            onView(withId(R.id.mock_detail_status))
                .check(matches(withText("该源需要购买会员，已跳过")))
        }
    }

    @Test
    fun loginSourceSkipsPlayback() {
        withHome {
            search("庆余年")
            openResult(3)

            onView(withId(R.id.mock_login_button)).check(matches(isDisplayed()))
            onView(withId(R.id.mock_play_button)).perform(scrollTo(), click())
            onView(withId(R.id.mock_detail_status))
                .check(matches(withText("该源需要登录，已跳过")))
        }
    }

    @Test
    fun emptySearchShowsEmptyState() {
        withHome {
            search("无结果")

            onView(withId(R.id.mock_search_summary)).check(matches(withText("搜索(0/0)")))
            onView(withId(R.id.mock_empty_result)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun dpadCenterOpensFocusedResult() {
        withHome {
            search("庆余年")
            assertResultsPage()

            // 第一次点击只聚焦，随后用遥控器按键激活，验证 D-pad 路径。
            // DPAD_UP 用于退出触摸模式（已在遥控模式时停留在第一张卡片上）。
            onView(withId(R.id.mock_result_item_0)).perform(click())
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)

            onView(withId(R.id.mock_detail_title)).check(matches(withText("庆余年 第一季")))
        }
    }

    /**
     * 启动首页并统一进入触摸模式。
     *
     * 前一个用例使用 D-pad 后设备会处于非触摸模式，此时第一次触摸
     * 可能只用于切换模式而被系统吞掉。先注入一次背景点击，保证后续
     * Espresso 点击稳定。
     */
    private fun withHome(block: () -> Unit) {
        ActivityScenario.launch(MockHomeActivity::class.java).use {
            ensureTouchMode()
            block()
        }
    }

    private fun ensureTouchMode() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 50f, 540f, 0)
        val up = MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, 50f, 540f, 0)
        try {
            automation.injectInputEvent(down, true)
            automation.injectInputEvent(up, true)
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private fun search(keyword: String) {
        // replaceText 避免电视软键盘输入问题；关闭键盘避免其遮挡搜索按钮。
        onView(withId(R.id.mock_search_input))
            .perform(replaceText(keyword), closeSoftKeyboard())
        onView(withId(R.id.mock_search_button)).perform(click())
    }

    private fun assertResultsPage() {
        onView(withId(R.id.mock_search_summary)).check(matches(withText("搜索(4/4)")))
        onView(withId(R.id.mock_result_item_0)).check(matches(isDisplayed()))
        onView(withId(R.id.mock_result_item_1)).check(matches(isDisplayed()))
    }

    private fun openResult(index: Int) {
        val id = resultId(index)
        // 第一次点击只聚焦，第二次点击进入详情页；先滚动保证卡片完整可见。
        onView(withId(id)).perform(scrollTo(), click())
        onView(withId(id)).perform(click())
    }

    private fun resultId(index: Int): Int = when (index) {
        0 -> R.id.mock_result_item_0
        1 -> R.id.mock_result_item_1
        2 -> R.id.mock_result_item_2
        3 -> R.id.mock_result_item_3
        else -> error("结果索引 $index 超出固定 id 范围")
    }
}
