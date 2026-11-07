package com.onmytv.mockapp

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 假影视仓主流程仪器测试：搜索 -> 结果 -> 详情 -> 剧集 -> 起播。
 * 另有一条弹窗白名单按钮可见性测试。
 */
@RunWith(AndroidJUnit4::class)
class MockAppFlowInstrumentedTest {

    @Test
    fun searchResultDetailEpisodeAndPlay() {
        ActivityScenario.launch(MockHomeActivity::class.java).use {
            onView(withId(R.id.mock_search_input)).perform(replaceText("庆余年"))
            onView(withId(R.id.mock_search_button)).perform(click())

            onView(withId(R.id.mock_search_summary)).check(matches(withText("搜索(4/4)")))
            onView(withId(R.id.mock_result_item_0)).check(matches(isDisplayed()))
            onView(withId(R.id.mock_result_item_1)).check(matches(isDisplayed()))

            // 第一次点击只聚焦，第二次点击进入详情页。
            onView(withId(R.id.mock_result_item_0)).perform(click())
            onView(withId(R.id.mock_result_item_0)).perform(click())

            onView(withId(R.id.mock_detail_title)).check(matches(withText("庆余年 第一季")))
            onView(withId(R.id.mock_source_name)).check(matches(withText("玩偶哥哥 | 4K弹幕")))
            onView(withId(R.id.mock_episode_0)).check(matches(isDisplayed()))

            onView(withId(R.id.mock_episode_1)).perform(click())
            onView(withId(R.id.mock_selected_episode))
                .check(matches(withText("当前选择：第 2 集")))

            onView(withId(R.id.mock_play_button)).perform(click())
            onView(withId(R.id.mock_player_title)).check(matches(withText("庆余年 第一季")))
            onView(withId(R.id.mock_player_state)).check(matches(withText("播放中")))

            onView(withId(R.id.mock_player_toggle)).perform(click())
            onView(withId(R.id.mock_player_state)).check(matches(withText("已暂停")))

            val audioManager = ApplicationProvider.getApplicationContext<Context>()
                .getSystemService(AudioManager::class.java)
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
        ActivityScenario.launch(MockHomeActivity::class.java).use {
            onView(withId(R.id.mock_show_ad)).perform(click())

            onView(withId(R.id.mock_ad_skip)).check(matches(isDisplayed()))
            onView(withId(R.id.mock_ad_close)).check(matches(isDisplayed()))
            onView(withId(R.id.mock_ad_buy)).check(matches(isDisplayed()))

            onView(withId(R.id.mock_ad_skip)).perform(click())
            onView(withId(R.id.mock_home_status)).check(matches(withText("已关闭弹窗")))
        }
    }
}
