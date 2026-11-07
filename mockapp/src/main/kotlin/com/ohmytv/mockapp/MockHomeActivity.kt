package com.ohmytv.mockapp

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView

/**
 * 假影视仓首页：搜索入口与三类弹窗触发按钮。
 */
class MockHomeActivity : Activity() {

    private lateinit var searchInput: EditText
    private lateinit var statusView: TextView
    private val openDialogs = mutableListOf<Dialog>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mock_home)

        searchInput = findViewById(R.id.mock_search_input)
        statusView = findViewById(R.id.mock_home_status)

        findViewById<Button>(R.id.mock_search_button).setOnClickListener { submitSearch() }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                submitSearch()
                true
            } else {
                false
            }
        }

        findViewById<Button>(R.id.mock_show_ad).setOnClickListener {
            track(MockDialogs.showAd(this, ::showStatus, ::showStatus))
        }
        findViewById<Button>(R.id.mock_show_update).setOnClickListener {
            track(MockDialogs.showUpdate(this, ::showStatus, ::showStatus))
        }
        findViewById<Button>(R.id.mock_show_rating).setOnClickListener {
            track(MockDialogs.showRating(this, ::showStatus, ::showStatus))
        }
    }

    override fun onDestroy() {
        openDialogs.toList().forEach { it.dismiss() }
        openDialogs.clear()
        super.onDestroy()
    }

    private fun submitSearch() {
        val keyword = searchInput.text?.toString()?.trim().orEmpty()
            .ifEmpty { MockCatalog.DEFAULT_KEYWORD }
        val intent = Intent(this, MockSearchResultActivity::class.java)
            .putExtra(MockIntents.EXTRA_KEYWORD, keyword)
        startActivity(intent)
    }

    private fun track(dialog: Dialog) {
        openDialogs += dialog
        dialog.setOnDismissListener { openDialogs.remove(dialog) }
    }

    private fun showStatus(message: String) {
        statusView.text = message
    }
}
