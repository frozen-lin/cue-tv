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
import android.widget.Button
import android.widget.TextView

/**
 * 假播放器。
 *
 * 普通源会显示有色画面占位；黑屏源在播放状态下画面保持纯黑，
 * 用于验证“音频在播但截图黑屏”的换源场景。
 *
 * 播放/暂停支持 DPAD_CENTER、KEYCODE_MEDIA_PLAY_PAUSE 和界面按钮。
 * 音量显示的是真实媒体音量：系统音量键由系统在应用之前处理，
 * 因此通过 ContentObserver 监听系统音量变化并同步界面；
 * 界面音量按钮则直接调用 AudioManager 调整媒体音量。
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
        findViewById<TextView>(R.id.mock_player_episode).text = "$sourceName · $episodeLabel"

        canvas.contentDescription = if (isBlackSource) "黑屏画面" else "视频画面"
        toggleButton.setOnClickListener { togglePlayback() }
        findViewById<Button>(R.id.mock_volume_up).setOnClickListener { changeVolume(1) }
        findViewById<Button>(R.id.mock_volume_down).setOnClickListener { changeVolume(-1) }

        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
        updateUi()
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(volumeObserver)
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val handled = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN

        if (handled) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> togglePlayback()

                    KeyEvent.KEYCODE_VOLUME_UP -> changeVolume(1)
                    KeyEvent.KEYCODE_VOLUME_DOWN -> changeVolume(-1)
                }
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
        volumeView.text = "音量 ${audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)}"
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
        canvasLabel.text = getString(R.string.player_canvas_normal) + " · $episodeLabel"
    }
}
