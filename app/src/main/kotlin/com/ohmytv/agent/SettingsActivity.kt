package com.ohmytv.agent

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.LlmTestResult
import com.ohmytv.core.status.SettingsStatusPresenter
import com.ohmytv.core.status.StatusItem
import com.ohmytv.core.status.StatusLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * TV 设置页：显示 Shizuku、无障碍、影视仓、IP、LLM 和 Agent 自检，
 * 并允许在电视端直接填写 LLM 配置。
 */
class SettingsActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var statusContainer: LinearLayout
    private lateinit var baseUrlInput: EditText
    private lateinit var apiKeyInput: EditText
    private lateinit var modelInput: EditText
    private lateinit var configStatusView: TextView
    private lateinit var saveButton: Button
    private lateinit var testButton: Button
    private var cachedSavedSettings: LlmSettings? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 设置页包含 base_url、模型和掩码；禁止截图与无障碍读取，降低凭证暴露面。
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        TvAgentRuntime.initialize(applicationContext)
        setContentView(buildContent())
        scope.launch {
            val saved = withContext(Dispatchers.IO) { TvAgentRuntime.currentLlmSettings() }
            cachedSavedSettings = saved
            prefillConfig(saved)
            refreshStatus()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun buildContent(): ViewGroup {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BACKGROUND)
            setPadding(dp(48), dp(28), dp(48), dp(28))
            // 设备自动化通道不应观测或操作配置页。
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        root.addView(makeLabel(getString(R.string.settings_title), 34f, Color.WHITE))
        root.addView(makeLabel(getString(R.string.settings_subtitle), 18f, COLOR_MUTED))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(12))
        }

        statusContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(statusContainer)

        val recheckButton = makeButton(getString(R.string.settings_recheck)) {
            refreshStatus()
        }
        column.addView(recheckButton)

        column.addView(makeLabel(getString(R.string.settings_llm_title), 24f, Color.WHITE))
        column.addView(makeLabel(getString(R.string.settings_llm_hint), 15f, COLOR_MUTED))

        baseUrlInput = makeInput(
            hint = getString(R.string.settings_base_url_hint),
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        )
        apiKeyInput = makeInput(
            hint = getString(R.string.settings_api_key_hint),
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        ).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setSaveEnabled(false)
        }
        modelInput = makeInput(
            hint = getString(R.string.settings_model_hint),
            inputType = InputType.TYPE_CLASS_TEXT,
        )
        column.addView(makeLabel(getString(R.string.settings_base_url), 17f, COLOR_MUTED))
        column.addView(baseUrlInput)
        column.addView(makeLabel(getString(R.string.settings_api_key), 17f, COLOR_MUTED))
        column.addView(apiKeyInput)
        column.addView(makeLabel(getString(R.string.settings_model), 17f, COLOR_MUTED))
        column.addView(modelInput)

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
        }
        saveButton = makeButton(getString(R.string.settings_save), ::saveConfig)
        testButton = makeButton(getString(R.string.settings_test), ::testConfig)
        buttonRow.addView(saveButton)
        buttonRow.addView(testButton)
        column.addView(buttonRow)

        configStatusView = makeLabel("", 16f, COLOR_MUTED)
        column.addView(configStatusView)

        scroll.addView(column)
        root.addView(scroll)
        return root
    }

    private fun refreshStatus() {
        scope.launch {
            // 包查询、Keystore 解密和网卡枚举都放到 IO，避免主线程 ANR。
            val status = withContext(Dispatchers.IO) { TvAgentRuntime.runtimeStatus() }
            renderStatusItems(SettingsStatusPresenter.present(status))
        }
    }

    private fun renderStatusItems(items: List<StatusItem>) {
        statusContainer.removeAllViews()
        items.forEach { item -> statusContainer.addView(buildStatusRow(item)) }
    }

    private fun buildStatusRow(item: StatusItem): TextView = makeLabel(
        text = "${item.label}\n${item.value}",
        sizeSp = 17f,
        color = colorFor(item.level),
    ).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), colorFor(item.level))
            setColor(COLOR_PANEL)
        }
        setPadding(dp(14), dp(10), dp(14), dp(10))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(8)
        }
    }

    private fun prefillConfig(saved: LlmSettings?) {
        baseUrlInput.setText(saved?.baseUrl.orEmpty())
        modelInput.setText(saved?.model.orEmpty())
        apiKeyInput.setText("")
        apiKeyInput.hint = saved?.maskedApiKey()?.let {
            getString(R.string.settings_api_key_saved, it)
        } ?: getString(R.string.settings_api_key_hint)
    }

    private fun saveConfig() {
        val settings = collectSettings() ?: return
        saveButton.isEnabled = false
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { TvAgentRuntime.saveLlmSettings(settings) }
            }
            saveButton.isEnabled = true
            if (saved.isFailure) {
                showConfigStatus(getString(R.string.settings_save_failed), COLOR_ERROR)
                return@launch
            }
            cachedSavedSettings = settings
            apiKeyInput.setText("")
            prefillConfig(settings)
            showConfigStatus(getString(R.string.settings_saved), COLOR_OK)
            refreshStatus()
        }
    }

    private fun testConfig() {
        val settings = collectSettings() ?: return
        saveButton.isEnabled = false
        testButton.isEnabled = false
        showConfigStatus(getString(R.string.settings_testing), COLOR_INFO)
        scope.launch {
            val result = try {
                TvAgentRuntime.testLlmSettings(settings)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                LlmTestResult(
                    success = false,
                    message = error.message ?: getString(R.string.settings_test_failed),
                )
            }
            if (result.success) {
                showConfigStatus(getString(R.string.settings_test_success), COLOR_OK)
            } else {
                val prefix = result.code?.let { "$it：" }.orEmpty()
                showConfigStatus(
                    prefix + (result.message ?: getString(R.string.settings_test_failed)),
                    COLOR_ERROR,
                )
            }
            saveButton.isEnabled = true
            testButton.isEnabled = true
        }
    }

    /** 收集表单；API Key 留空时沿用已保存的 Key。 */
    private fun collectSettings(): LlmSettings? {
        val baseUrl = baseUrlInput.text.toString().trim()
        val model = modelInput.text.toString().trim()
        val typedKey = apiKeyInput.text.toString().trim()
        val apiKey = typedKey.ifEmpty { cachedSavedSettings?.apiKey.orEmpty() }
        val validationError = com.ohmytv.core.settings.LlmSettingsValidator.validate(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
        )
        if (validationError != null) {
            showConfigStatus(validationError, COLOR_WARN)
            return null
        }
        return LlmSettings(baseUrl = baseUrl, apiKey = apiKey, model = model)
    }

    private fun showConfigStatus(text: String, color: Int) {
        configStatusView.text = text
        configStatusView.setTextColor(color)
    }

    private fun makeInput(hint: String, inputType: Int): EditText = EditText(this).apply {
        this.hint = hint
        this.inputType = inputType
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setTextColor(Color.WHITE)
        setHintTextColor(COLOR_MUTED)
        isFocusable = true
        isFocusableInTouchMode = true
        setSingleLine(true)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), COLOR_BORDER)
            setColor(COLOR_INPUT)
        }
        setPadding(dp(12), dp(8), dp(12), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(8)
        }
    }

    private fun makeButton(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTextColor(Color.WHITE)
        isFocusable = true
        isFocusableInTouchMode = true
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(COLOR_BUTTON)
        }
        setPadding(dp(18), dp(8), dp(18), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            marginEnd = dp(10)
            topMargin = dp(8)
        }
        setOnClickListener { onClick() }
    }

    private fun makeLabel(text: String, sizeSp: Float, color: Int): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        setLineSpacing(dp(3).toFloat(), 1.1f)
        setPadding(0, dp(6), 0, dp(2))
    }

    private fun colorFor(level: StatusLevel): Int = when (level) {
        StatusLevel.OK -> COLOR_OK
        StatusLevel.WARN -> COLOR_WARN
        StatusLevel.ERROR -> COLOR_ERROR
        StatusLevel.INFO -> COLOR_INFO
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    private companion object {
        val COLOR_BACKGROUND: Int = Color.parseColor("#0D1117")
        val COLOR_PANEL: Int = Color.parseColor("#161B22")
        val COLOR_INPUT: Int = Color.parseColor("#0B0F14")
        val COLOR_BORDER: Int = Color.parseColor("#30363D")
        val COLOR_MUTED: Int = Color.parseColor("#8B949E")
        val COLOR_INFO: Int = Color.parseColor("#58A6FF")
        val COLOR_OK: Int = Color.parseColor("#3FB950")
        val COLOR_WARN: Int = Color.parseColor("#D29922")
        val COLOR_ERROR: Int = Color.parseColor("#F85149")
        val COLOR_BUTTON: Int = Color.parseColor("#21262D")
    }
}
