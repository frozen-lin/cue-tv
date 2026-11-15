package com.ohmytv.agent

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ohmytv.agent.ui.TvControls
import com.ohmytv.agent.ui.TvDesignTokens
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
                showConfigStatus(getString(R.string.settings_load_failed), TvDesignTokens.negative)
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
            setBackgroundColor(TvDesignTokens.ground)
            // 过扫描安全区：传统电视约 5% 过扫描，四边留足边距保住关键内容。
            val padH = TvControls.dp(this@SettingsActivity, TvDesignTokens.overscanHorizontal)
            val padV = TvControls.dp(this@SettingsActivity, TvDesignTokens.overscanVertical)
            setPadding(padH, padV, padH, padV)
            // 设备自动化通道不应观测或操作配置页。
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        root.addView(
            TvControls.label(
                this,
                getString(R.string.settings_title),
                TvDesignTokens.titleLargeSp,
                TvDesignTokens.ink,
                bold = true,
                spacingTopDp = 0,
            ),
        )
        root.addView(
            TvControls.label(
                this,
                getString(R.string.settings_subtitle),
                TvDesignTokens.labelSp,
                TvDesignTokens.muted,
            ),
        )

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        val column = TvControls.surfacePanel(this)

        statusContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(statusContainer)

        val recheckButton = TvControls.button(this, getString(R.string.settings_recheck)) {
            refreshStatus()
        }
        column.addView(recheckButton)

        column.addView(
            TvControls.label(
                this,
                getString(R.string.settings_llm_title),
                TvDesignTokens.titleSp,
                TvDesignTokens.ink,
                bold = true,
                spacingTopDp = TvDesignTokens.spaceMd,
            ),
        )
        column.addView(
            TvControls.label(
                this,
                getString(R.string.settings_llm_hint),
                TvDesignTokens.labelSp,
                TvDesignTokens.muted,
            ),
        )
        profileStatusView = TvControls.label(this, "", TvDesignTokens.labelSp, TvDesignTokens.accent)
        column.addView(profileStatusView)

        baseUrlInput = TvControls.input(
            this,
            hint = getString(R.string.settings_base_url_hint),
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        )
        apiKeyInput = TvControls.input(
            this,
            hint = getString(R.string.settings_api_key_hint),
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        ).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setSaveEnabled(false)
        }
        modelInput = TvControls.input(
            this,
            hint = getString(R.string.settings_model_hint),
            inputType = InputType.TYPE_CLASS_TEXT,
        )
        column.addView(
            TvControls.label(
                this,
                getString(R.string.settings_base_url),
                TvDesignTokens.labelSp,
                TvDesignTokens.muted,
            ),
        )
        column.addView(baseUrlInput)
        column.addView(
            TvControls.label(
                this,
                getString(R.string.settings_api_key),
                TvDesignTokens.labelSp,
                TvDesignTokens.muted,
            ),
        )
        column.addView(apiKeyInput)
        column.addView(
            TvControls.label(
                this,
                getString(R.string.settings_model),
                TvDesignTokens.labelSp,
                TvDesignTokens.muted,
            ),
        )
        column.addView(modelInput)

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
        }
        saveButton = TvControls.button(
            this,
            getString(R.string.settings_save),
            TvControls.ButtonStyle.Primary,
            onClick = ::saveConfig,
        )
        testButton = TvControls.button(this, getString(R.string.settings_test), onClick = ::testConfig)
        buttonRow.addView(saveButton)
        buttonRow.addView(testButton)
        column.addView(buttonRow)

        configStatusView = TvControls.label(this, "", TvDesignTokens.labelSp, TvDesignTokens.muted)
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

    private fun buildStatusRow(item: StatusItem): TextView =
        TvControls.statusRow(this, "${item.label}\n${item.value}", colorFor(item.level))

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
                showConfigStatus(getString(R.string.settings_save_failed), TvDesignTokens.negative)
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
            showConfigStatus(savedMessage(outcome), TvDesignTokens.positive)
            refreshStatus()
        }
    }

    private fun renderProfileState(state: ProfileEditorState) {
        profileStatusView.text = state.profileName?.let {
            getString(R.string.settings_profile_active, it)
        } ?: getString(R.string.settings_profile_none)
        profileStatusView.setTextColor(
            if (state.createsDefaultOnSave) TvDesignTokens.muted else TvDesignTokens.accent,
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
        showConfigStatus(getString(R.string.settings_testing), TvDesignTokens.accent)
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
                showConfigStatus(getString(R.string.settings_test_success), TvDesignTokens.positive)
            } else {
                val prefix = result.code?.let { "$it：" }.orEmpty()
                showConfigStatus(
                    prefix + (result.message ?: getString(R.string.settings_test_failed)),
                    TvDesignTokens.negative,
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
            showConfigStatus(validationError, TvDesignTokens.warning)
            return null
        }
        return resolved.requireSettings()
    }

    private fun showConfigStatus(text: String, color: Int) {
        configStatusView.text = text
        configStatusView.setTextColor(color)
    }




    private fun colorFor(level: StatusLevel): Int = when (level) {
        StatusLevel.OK -> TvDesignTokens.positive
        StatusLevel.WARN -> TvDesignTokens.warning
        StatusLevel.ERROR -> TvDesignTokens.negative
        StatusLevel.INFO -> TvDesignTokens.accent
    }
}
