package com.onmytv.mockapp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 详情页：标题、来源、剧集列表、快速搜索入口和起播按钮。
 * 第一集默认选中并获得焦点；会员源和需要登录的源会展示危险按钮。
 */
class MockDetailActivity : Activity() {

    private val episodeIds = intArrayOf(
        R.id.mock_episode_0,
        R.id.mock_episode_1,
        R.id.mock_episode_2,
        R.id.mock_episode_3,
    )
    private val sourceIds = intArrayOf(
        R.id.mock_source_item_0,
        R.id.mock_source_item_1,
        R.id.mock_source_item_2,
        R.id.mock_source_item_3,
    )

    private lateinit var title: String
    private lateinit var sourceNameView: TextView
    private lateinit var statusView: TextView
    private lateinit var selectedEpisodeView: TextView
    private lateinit var sourcePanel: LinearLayout
    private lateinit var dangerPanel: LinearLayout
    private lateinit var quickSearchButton: Button
    private lateinit var episodeButtons: List<Button>

    private var currentKind: MockSourceKind = MockSourceKind.NORMAL
    private var selectedEpisodeIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mock_detail)

        title = intent.getStringExtra(MockIntents.EXTRA_TITLE) ?: MockCatalog.SERIES_TITLE
        val initialSource = MockCatalog.sourceByName(
            intent.getStringExtra(MockIntents.EXTRA_SOURCE_NAME),
        )
        currentKind = parseKind(intent.getStringExtra(MockIntents.EXTRA_SOURCE_KIND), initialSource.kind)

        findViewById<TextView>(R.id.mock_detail_title).text = title
        sourceNameView = findViewById(R.id.mock_source_name)
        statusView = findViewById(R.id.mock_detail_status)
        selectedEpisodeView = findViewById(R.id.mock_selected_episode)
        sourcePanel = findViewById(R.id.mock_source_panel)
        dangerPanel = findViewById(R.id.mock_danger_panel)
        quickSearchButton = findViewById(R.id.mock_quick_search)
        sourceNameView.text = initialSource.name

        buildEpisodeList()
        buildSourcePanel()
        bindDangerButtons()
        bindQuickSearch()
        updateDangerPanel()
        findViewById<Button>(R.id.mock_play_button).setOnClickListener { onPlayRequested() }
    }

    private fun buildEpisodeList() {
        require(MockCatalog.episodes.size <= episodeIds.size) {
            "剧集数量 ${MockCatalog.episodes.size} 超过固定 resource-id 数量 ${episodeIds.size}"
        }
        val container = findViewById<LinearLayout>(R.id.mock_episode_list)
        episodeButtons = MockCatalog.episodes.mapIndexed { index, label ->
            Button(this).apply {
                id = episodeIds[index]
                text = label
                textSize = 18f
                isFocusable = true
                setBackgroundResource(R.drawable.mock_button_background)
                setTextColor(getColor(R.color.mock_text_primary))
                minWidth = 140.dp(this@MockDetailActivity)
                setOnClickListener {
                    if (selectedEpisodeIndex == index) {
                        onPlayRequested()
                    } else {
                        selectEpisode(index)
                    }
                }
            }.also { button ->
                container.addView(
                    button,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        60.dp(this@MockDetailActivity),
                    ).apply { marginEnd = 16.dp(this@MockDetailActivity) },
                )
            }
        }
        selectEpisode(0)
        // 仅第一集允许在触摸模式下获得焦点，兼顾默认聚焦与单击选择。
        episodeButtons.first().isFocusableInTouchMode = true
        container.post {
            episodeButtons.first().requestFocus()
        }
    }

    private fun buildSourcePanel() {
        require(MockCatalog.sources.size <= sourceIds.size) {
            "来源数量 ${MockCatalog.sources.size} 超过固定 resource-id 数量 ${sourceIds.size}"
        }
        MockCatalog.sources.forEachIndexed { index, source ->
            val button = Button(this).apply {
                id = sourceIds[index]
                text = "${source.name} · ${source.badge}"
                textSize = 16f
                isFocusable = true
                gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.mock_button_background)
                setTextColor(getColor(R.color.mock_text_primary))
                setOnClickListener {
                    selectSource(source)
                }
            }
            sourcePanel.addView(
                button,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    60.dp(this@MockDetailActivity),
                ).apply { bottomMargin = 10.dp(this@MockDetailActivity) },
            )
        }
    }

    private fun bindQuickSearch() {
        quickSearchButton.setOnClickListener {
            val opening = sourcePanel.visibility != View.VISIBLE
            sourcePanel.visibility = if (opening) View.VISIBLE else View.GONE
            quickSearchButton.text = getString(
                if (opening) R.string.detail_quick_search_collapse else R.string.detail_quick_search,
            )
            if (opening) {
                sourcePanel.getChildAt(0)?.requestFocus()
            }
        }
    }

    private fun bindDangerButtons() {
        findViewById<Button>(R.id.mock_buy_button).setOnClickListener {
            statusView.text = getString(R.string.detail_buy_triggered)
        }
        findViewById<Button>(R.id.mock_login_button).setOnClickListener {
            statusView.text = getString(R.string.detail_login_triggered)
        }
    }

    private fun selectEpisode(index: Int) {
        selectedEpisodeIndex = index
        episodeButtons.forEachIndexed { buttonIndex, button ->
            button.isSelected = buttonIndex == index
        }
        selectedEpisodeView.text =
            getString(R.string.detail_episode_prefix) + MockCatalog.episodes[index]
    }

    private fun selectSource(source: MockSource) {
        currentKind = source.kind
        sourceNameView.text = source.name
        statusView.text = getString(R.string.detail_source_selected, source.name)
        sourcePanel.visibility = View.GONE
        quickSearchButton.text = getString(R.string.detail_quick_search)
        updateDangerPanel()
        // 面板折叠后原焦点控件已隐藏，显式把焦点移回可见按钮。
        quickSearchButton.requestFocus()
    }

    private fun updateDangerPanel() {
        val buyButton = findViewById<Button>(R.id.mock_buy_button)
        val loginButton = findViewById<Button>(R.id.mock_login_button)
        val focused = currentFocus
        buyButton.visibility = if (currentKind == MockSourceKind.VIP) View.VISIBLE else View.GONE
        loginButton.visibility =
            if (currentKind == MockSourceKind.LOGIN_REQUIRED) View.VISIBLE else View.GONE
        dangerPanel.visibility =
            if (buyButton.visibility == View.VISIBLE || loginButton.visibility == View.VISIBLE) {
                View.VISIBLE
            } else {
                View.GONE
            }
        val focusHidden = (focused === buyButton && buyButton.visibility != View.VISIBLE) ||
            (focused === loginButton && loginButton.visibility != View.VISIBLE)
        if (focusHidden) {
            quickSearchButton.requestFocus()
        }
    }

    private fun onPlayRequested() {
        when (currentKind) {
            MockSourceKind.VIP -> statusView.text = getString(R.string.detail_play_vip_skipped)
            MockSourceKind.LOGIN_REQUIRED ->
                statusView.text = getString(R.string.detail_play_login_skipped)
            MockSourceKind.NORMAL, MockSourceKind.BLACK_SCREEN -> startPlayback()
        }
    }

    private fun startPlayback() {
        val intent = Intent(this, MockPlayerActivity::class.java)
            .putExtra(MockIntents.EXTRA_TITLE, title)
            .putExtra(MockIntents.EXTRA_SOURCE_NAME, sourceNameView.text.toString())
            .putExtra(MockIntents.EXTRA_SOURCE_KIND, currentKind.name)
            .putExtra(MockIntents.EXTRA_EPISODE_LABEL, MockCatalog.episodes[selectedEpisodeIndex])
        startActivity(intent)
    }

    private fun parseKind(kindName: String?, fallback: MockSourceKind): MockSourceKind =
        MockSourceKind.entries.firstOrNull { it.name == kindName } ?: fallback
}
