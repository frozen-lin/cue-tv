package com.onmytv.mockapp

import android.app.Activity
import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView

/**
 * 假播放器。
 *
 * 普通源会显示有色画面占位；黑屏源在播放状态下画面保持纯黑，
 * 用于验证“音频在播但截图黑屏”的换源场景。
 *
 * 本假播放器不实现真实音频，也不产生真实媒体状态；
 * 媒体状态由 testkit 的 ScriptedDeviceGateway 按脚本注入，供 Agent 测试使用。
 *
 * 播放/暂停：
 * - 默认焦点在播放/暂停按钮上，DPAD_CENTER/ENTER 由焦点视图处理。
 * - KEYCODE_MEDIA_PLAY_PAUSE 在 Activity 层全局切换。
 *
 * 音量：
 * - 音量键由系统在应用之前处理（本机实测每次步进 1），应用只监听系统音量变化并同步显示。
 * - 界面音量按钮直接调用 AudioManager 调整媒体音量，不维护第二套模拟音量。
 */
class MockPlayerActivity : Activity() {

    private lateinit var canvas: View
    private lateinit var canvasLabel: TextView
    private lateinit var stateView: TextView
    private lateinit var volumeView: TextView
    private lateinit var toggleButton: Button
    private lateinit var audioManager: AudioManager

    private var playing = true
    private var isBlackSource = false
    private var episodeLabel = MockCatalog.episodes.first()

    private val volumeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshVolume()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mock_player)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val title = intent.getStringExtra(MockIntents.EXTRA_TITLE) ?: MockCatalog.SERIES_TITLE
        val sourceName = intent.getStringExtra(MockIntents.EXTRA_SOURCE_NAME)
            ?: MockCatalog.normalSource.name
        val kindName = intent.getStringExtra(MockIntents.EXTRA_SOURCE_KIND)
        episodeLabel = intent.getStringExtra(MockIntents.EXTRA_EPISODE_LABEL)
            ?: MockCatalog.episodes.first()
        isBlackSource = kindName == MockSourceKind.BLACK_SCREEN.name

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        volumeControlStream = AudioManager.STREAM_MUSIC

        canvas = findViewById(R.id.mock_player_canvas)
        canvasLabel = findViewById(R.id.mock_player_canvas_label)
        stateView = findViewById(R.id.mock_player_state)
        volumeView = findViewById(R.id.mock_player_volume)
        toggleButton = findViewById(R.id.mock_player_toggle)

        findViewById<TextView>(R.id.mock_player_title).text = title
        findViewById<TextView>(R.id.mock_player_episode).text =
            getString(R.string.player_episode_format, sourceName, episodeLabel)

        canvas.contentDescription = getString(
            if (isBlackSource) {
                R.string.player_canvas_desc_black
            } else {
                R.string.player_canvas_desc_video
            },
        )
        toggleButton.setOnClickListener { togglePlayback() }
        // 触摸模式下也能获得默认焦点，保证 DPAD_CENTER/ENTER 有明确落点。
        toggleButton.isFocusableInTouchMode = true
        findViewById<Button>(R.id.mock_volume_up).setOnClickListener { changeVolume(1) }
        findViewById<Button>(R.id.mock_volume_down).setOnClickListener { changeVolume(-1) }

        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
        updateUi()
        toggleButton.requestFocus()
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(volumeObserver)
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                togglePlayback()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun togglePlayback() {
        playing = !playing
        updateUi()
    }

    private fun changeVolume(delta: Int) {
        val direction = if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        refreshVolume()
    }

    private fun refreshVolume() {
        volumeView.text = getString(
            R.string.player_volume_format,
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC),
        )
    }

    private fun updateUi() {
        stateView.text = getString(
            if (playing) R.string.player_playing else R.string.player_paused,
        )
        refreshVolume()
        toggleButton.text = getString(
            if (playing) R.string.player_toggle_pause else R.string.player_toggle_play,
        )
        canvas.setBackgroundColor(
            getColor(if (isBlackSource) R.color.mock_black else R.color.mock_player_normal),
        )
        canvasLabel.visibility =
            if (!isBlackSource && playing) View.VISIBLE else View.GONE
        canvasLabel.text = getString(R.string.player_canvas_normal_format, episodeLabel)
    }
}
