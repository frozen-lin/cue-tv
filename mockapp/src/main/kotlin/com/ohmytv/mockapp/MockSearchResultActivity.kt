package com.ohmytv.mockapp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 搜索结果页：固定四张卡片，分别覆盖普通、黑屏、VIP、需要登录四类来源。
 */
class MockSearchResultActivity : Activity() {

    private val resultIds = intArrayOf(
        R.id.mock_result_item_0,
        R.id.mock_result_item_1,
        R.id.mock_result_item_2,
        R.id.mock_result_item_3,
        R.id.mock_result_item_4,
    )
    private val cards = mutableListOf<MockResultCard>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mock_search_result)

        val keyword = intent.getStringExtra(MockIntents.EXTRA_KEYWORD)
            ?.takeIf { it.isNotBlank() }
            ?: MockCatalog.DEFAULT_KEYWORD
        findViewById<TextView>(R.id.mock_search_keyword).text =
            getString(R.string.search_keyword_prefix) + keyword

        val resultList = findViewById<LinearLayout>(R.id.mock_result_list)
        val emptyView = findViewById<TextView>(R.id.mock_empty_result)
        val summaryView = findViewById<TextView>(R.id.mock_search_summary)

        if (MockCatalog.isEmptyKeyword(keyword)) {
            summaryView.text = getString(R.string.search_summary_empty)
            emptyView.visibility = View.VISIBLE
            emptyView.isFocusable = true
            emptyView.isFocusableInTouchMode = true
            emptyView.post { emptyView.requestFocus() }
            return
        }

        val results = MockCatalog.results
        require(results.size <= resultIds.size) {
            "结果数量 ${results.size} 超过固定 resource-id 数量 ${resultIds.size}"
        }
        summaryView.text = getString(
            R.string.search_summary_format,
            results.size,
            MockCatalog.sources.size,
        )

        results.forEachIndexed { index, item ->
            val card = MockResultCard(this).apply {
                id = resultIds[index]
                bind(item) { openDetail(item) }
                onFocusChanged = { focused ->
                    if (focused) {
                        cards.forEach { other ->
                            if (other !== this@apply) {
                                other.isSelected = false
                            }
                        }
                    }
                }
            }
            cards += card
            resultList.addView(
                card,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = 16.dp(this@MockSearchResultActivity) },
            )
        }
    }

    private fun openDetail(item: MockCatalogItem) {
        val intent = Intent(this, MockDetailActivity::class.java)
            .putExtra(MockIntents.EXTRA_TITLE, item.title)
            .putExtra(MockIntents.EXTRA_SOURCE_NAME, item.source.name)
            .putExtra(MockIntents.EXTRA_SOURCE_KIND, item.source.kind.name)
        startActivity(intent)
    }
}

/** dp 转像素的小工具，避免引入额外依赖。 */
internal fun Int.dp(activity: Activity): Int =
    (this * activity.resources.displayMetrics.density).toInt()
