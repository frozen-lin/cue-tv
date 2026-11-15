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
import com.ohmytv.agent.settings.ProfileEditorState
import com.ohmytv.agent.settings.ProfileEditorStateResolver
import com.ohmytv.agent.settings.ProfileSaveOutcome
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.LlmSettingsResolver
import com.ohmytv.core.settings.LlmTestResult
import com.ohmytv.core.settings.ProfileBackedSettingsRepository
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
    private lateinit var profileStatusView: TextView
    private lateinit var saveButton: Button
    private lateinit var testButton: Button
    private var cachedSavedSettings: LlmSettings? = null
    private var cachedProfileState: ProfileEditorState =
        ProfileEditorStateResolver.resolve(null)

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
            // 设置页只编辑当前生效档案；没有档案时保存会创建「默认配置」。
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    TvAgentRuntime.currentLlmSettings() to
                        TvAgentRuntime.currentActiveProfileSummary()
                }
            }
            val (saved, activeProfile) = loaded.getOrElse {
                showConfigStatus(getString(R.string.settings_load_failed), COLOR_ERROR)
                refreshStatus()
                return@launch
            }
            cachedSavedSettings = saved
            cachedProfileState = ProfileEditorStateResolver.resolve(activeProfile)
            renderProfileState(cachedProfileState)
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
        profileStatusView = makeLabel("", 16f, COLOR_INFO)
        column.addView(profileStatusView)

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
            // 摘要读取失败只影响名称展示，不把已成功的保存误报为失败。
            val activeProfile = withContext(Dispatchers.IO) {
                runCatching { TvAgentRuntime.currentActiveProfileSummary() }.getOrNull()
            }
            val outcome = ProfileEditorStateResolver.saveOutcome(cachedProfileState)
            cachedProfileState = ProfileEditorStateResolver.resolve(activeProfile)
            renderProfileState(cachedProfileState)
            cachedSavedSettings = settings
            apiKeyInput.setText("")
            prefillConfig(settings)
            showConfigStatus(savedMessage(outcome), COLOR_OK)
            refreshStatus()
        }
    }

    private fun renderProfileState(state: ProfileEditorState) {
        profileStatusView.text = state.profileName?.let {
            getString(R.string.settings_profile_active, it)
        } ?: getString(R.string.settings_profile_none)
        profileStatusView.setTextColor(
            if (state.createsDefaultOnSave) COLOR_MUTED else COLOR_INFO,
        )
    }

    private fun savedMessage(outcome: ProfileSaveOutcome): String = when (outcome) {
        ProfileSaveOutcome.CREATED_DEFAULT -> getString(R.string.settings_saved_default)
        ProfileSaveOutcome.UPDATED_ACTIVE -> getString(
            R.string.settings_saved_active,
            cachedProfileState.profileName
                ?: ProfileBackedSettingsRepository.DEFAULT_PROFILE_NAME,
        )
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

    /** 收集表单；API Key 留空时沿用同主机已保存的 Key。 */
    private fun collectSettings(): LlmSettings? {
        val resolved = LlmSettingsResolver.resolve(
            baseUrl = baseUrlInput.text.toString(),
            apiKey = apiKeyInput.text.toString(),
            model = modelInput.text.toString(),
            existing = cachedSavedSettings,
        )
        val validationError = resolved.validationError()
        if (validationError != null) {
            showConfigStatus(validationError, COLOR_WARN)
            return null
        }
        return resolved.requireSettings()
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
        // 配色与手机网页（web/src/style.css）的 true-black-flat token 保持一致。
        val COLOR_BACKGROUND: Int = Color.parseColor("#000000")
        val COLOR_PANEL: Int = Color.parseColor("#111111")
        val COLOR_INPUT: Int = Color.parseColor("#000000")
        val COLOR_BORDER: Int = Color.parseColor("#444444")
        val COLOR_MUTED: Int = Color.parseColor("#B4B4B4")
        val COLOR_INFO: Int = Color.parseColor("#4CB3F0")
        val COLOR_OK: Int = Color.parseColor("#3FC07A")
        val COLOR_WARN: Int = Color.parseColor("#E5A93B")
        val COLOR_ERROR: Int = Color.parseColor("#E5484D")
        val COLOR_BUTTON: Int = Color.parseColor("#2A2A2A")
    }
}
