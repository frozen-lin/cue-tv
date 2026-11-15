package com.ohmytv.phone

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.ohmytv.core.asr.RecordingPhase
import com.ohmytv.core.asr.RecordingState
import com.ohmytv.core.asr.RecordingStateMachine
import com.ohmytv.core.pairing.stripPairToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 手机遥控端。
 *
 * 用 WebView 加载电视端的现有网页，额外提供一个原生语音按钮：
 * 按住录音、松手后原生 POST 到 TV 端 `/api/asr`，把识别文字通过
 * window.cueSetInput 注入网页输入框，由网页按原有逻辑发送。
 *
 * 未配置 ASR key 时提示改用输入法语音键；未安装本 App 时，网页输入框可直接使用输入法语音输入。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var pairingPanel: LinearLayout
    private lateinit var pairingStatus: TextView
    private lateinit var voiceButton: ImageButton
    private lateinit var urlInput: EditText

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, MODE_PRIVATE) }
    private val recorder = PcmAudioRecorder()
    private val asrUploader = AsrUploader()
    private val stateMachine = RecordingStateMachine()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val connectivityManager: ConnectivityManager? by lazy {
        getSystemService(ConnectivityManager::class.java)
    }

    private var pageLoaded = false
    private var pendingText: String? = null
    private var recordingState = RecordingState()
    private var lastTickAt = 0L
    private var tickJob: Job? = null

    /** 主框架最近一次加载失败；网络恢复或回前台时据此自动重试。 */
    private var loadFailed = false
    /** 当前页面地址，用于校验网页侧的桥调用确实来自已配对页面。 */
    private var currentPageUrl: String? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val webViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            currentPageUrl = url
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            currentPageUrl = url
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            pageLoaded = true
            pendingText?.let { text ->
                pendingText = null
                injectText(text)
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?,
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true) {
                handleLoadFailure()
            }
        }

        override fun onReceivedHttpError(
            view: WebView?,
            request: WebResourceRequest?,
            errorResponse: WebResourceResponse?,
        ) {
            super.onReceivedHttpError(view, request, errorResponse)
            // 子资源（图片、接口）错误不代表页面不可用，只有主框架才触发恢复。
            val status = errorResponse?.statusCode ?: 0
            if (request?.isForMainFrame == true && status >= 400) {
                handleLoadFailure()
            }
        }
    }

    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        val url = result.contents
        if (!url.isNullOrBlank()) {
            saveAndLoad(url.trim())
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startRecording()
        } else {
            Toast.makeText(this, R.string.voice_permission_denied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        webView = findViewById(R.id.web_view)
        pairingPanel = findViewById(R.id.pairing_panel)
        pairingStatus = findViewById(R.id.pairing_status)
        voiceButton = findViewById(R.id.voice_button)
        urlInput = findViewById(R.id.url_input)

        setupWebView()
        findViewById<Button>(R.id.scan_button).setOnClickListener { startScan() }
        findViewById<Button>(R.id.connect_button).setOnClickListener { connectManually() }
        voiceButton.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    beginVoice()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    endVoice()
                    true
                }
                else -> false
            }
        }

        val savedUrl = prefs.getString(KEY_URL, null)
        if (savedUrl.isNullOrBlank()) {
            showPairing()
        } else {
            showContent()
            webView.loadUrl(savedUrl)
        }
    }

    override fun onStart() {
        super.onStart()
        registerNetworkCallback()
    }

    override fun onResume() {
        super.onResume()
        // 上次加载失败时回前台再试一次：网络可能已恢复或已切换。
        if (loadFailed) {
            retrySavedUrl()
        }
    }

    override fun onBackPressed() {
        if (webView.visibility == View.VISIBLE && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onStop() {
        unregisterNetworkCallback()
        super.onStop()
    }

    override fun onDestroy() {
        tickJob?.cancel()
        scope.cancel()
        recorder.stop()
        super.onDestroy()
    }

    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        webView.webViewClient = webViewClient
        webView.addJavascriptInterface(
            ShellBridge {
                runOnUiThread {
                    if (isTrustedPage()) {
                        showPairing(getString(R.string.session_expired_hint))
                    }
                }
            },
            SHELL_BRIDGE_NAME,
        )
    }

    /**
     * 供已配对页面在会话失效时请求回到配对面板。
     *
     * 只响应与保存地址同源的页面，避免任意来源调用原生界面。
     */
    private fun isTrustedPage(): Boolean {
        val currentHost = runCatching { Uri.parse(currentPageUrl).host }.getOrNull()
        val savedHost = runCatching { Uri.parse(prefs.getString(KEY_URL, null)).host }.getOrNull()
        return !currentHost.isNullOrBlank() && currentHost == savedHost
    }

    private class ShellBridge(private val onShowPairing: () -> Unit) {
        @JavascriptInterface
        fun showPairing() {
            onShowPairing()
        }
    }

    private fun startScan() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("扫描电视屏幕上的配对二维码")
            setBeepEnabled(false)
            // 子类在清单中固定竖屏；这里再锁定，避免手持旋转时取景方向跳动。
            setOrientationLocked(true)
            setCaptureActivity(PortraitCaptureActivity::class.java)
        }
        scanLauncher.launch(options)
    }

    private fun connectManually() {
        val url = urlInput.text.toString().trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            Toast.makeText(this, R.string.url_invalid, Toast.LENGTH_SHORT).show()
            return
        }
        saveAndLoad(url)
    }

    private fun saveAndLoad(url: String) {
        // 配对令牌一次性，不能存进下次启动；只持久化去掉 pair 的干净地址，
        // 否则重启后带着失效令牌请求首页会被服务端拒绝而退回扫码面板。
        prefs.edit().putString(KEY_URL, stripPairToken(url)).apply()
        loadFailed = false
        showContent()
        webView.loadUrl(url)
        Toast.makeText(this, R.string.url_saved, Toast.LENGTH_SHORT).show()
    }

    /** 主框架加载失败：标记失败并回到配对面板，用户可重试或重新扫码。 */
    /** 主框架加载失败：标记失败并回到配对面板，用户可重试或重新扫码。 */
    private fun handleLoadFailure() {
        loadFailed = true
        showPairing(getString(R.string.load_failed_hint))
    }

    /** 重载已保存地址；地址不变但网络可能已恢复。 */
    private fun retrySavedUrl() {
        val saved = prefs.getString(KEY_URL, null)
        if (saved.isNullOrBlank()) {
            showPairing()
            return
        }
        loadFailed = false
        showContent()
        webView.loadUrl(saved)
    }

    private fun showPairing(status: String? = null) {
        pairingStatus.text = status.orEmpty()
        pairingStatus.visibility = if (status.isNullOrBlank()) View.GONE else View.VISIBLE
        val saved = prefs.getString(KEY_URL, null)
        if (!saved.isNullOrBlank() && urlInput.text.isNullOrBlank()) {
            urlInput.setText(saved)
        }
        pairingPanel.visibility = View.VISIBLE
        webView.visibility = View.GONE
        voiceButton.visibility = View.GONE
    }

    private fun showContent() {
        pairingPanel.visibility = View.GONE
        webView.visibility = View.VISIBLE
        voiceButton.visibility = View.VISIBLE
    }

    private fun registerNetworkCallback() {
        val manager = connectivityManager ?: return
        if (networkCallback != null) {
            return
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (loadFailed) {
                    runOnUiThread { retrySavedUrl() }
                }
            }
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
            .onSuccess { networkCallback = callback }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
    }

    private fun beginVoice() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
            return
        }
        startRecording()
    }

    private fun startRecording() {
        val next = stateMachine.start(recordingState)
        if (next.phase != RecordingPhase.RECORDING) {
            return
        }
        recordingState = next
        lastTickAt = SystemClock.elapsedRealtime()
        try {
            recorder.start()
        } catch (error: Exception) {
            recordingState = RecordingState()
            updateVoiceUi()
            Toast.makeText(this, R.string.voice_record_failed, Toast.LENGTH_SHORT).show()
            return
        }
        updateVoiceUi()
        tickJob = scope.launch {
            while (recordingState.phase == RecordingPhase.RECORDING) {
                delay(TICK_INTERVAL_MS)
                if (recordingState.phase != RecordingPhase.RECORDING) {
                    break
                }
                val now = SystemClock.elapsedRealtime()
                val ticked = stateMachine.tick(recordingState, now - lastTickAt)
                lastTickAt = now
                recordingState = ticked
                if (ticked.phase != RecordingPhase.RECORDING) {
                    finishRecording()
                    break
                }
                updateVoiceUi()
            }
        }
    }

    private fun endVoice() {
        if (recordingState.phase != RecordingPhase.RECORDING) {
            return
        }
        finishRecording()
    }

    private fun finishRecording() {
        if (recordingState.phase != RecordingPhase.RECORDING) {
            return
        }
        val next = stateMachine.stop(recordingState)
        recordingState = next
        val audio = recorder.stop()
        updateVoiceUi()
        when (next.phase) {
            RecordingPhase.TOO_SHORT ->
                Toast.makeText(this, R.string.voice_too_short, Toast.LENGTH_SHORT).show()
            RecordingPhase.RECOGNIZING -> uploadRecording(audio)
            else -> Unit
        }
    }

    private fun uploadRecording(audio: ByteArray) {
        val baseUrl = apiBaseUrl()
        if (baseUrl.isBlank()) {
            showRecognizeFailure(null)
            return
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { asrUploader.upload(baseUrl, audio) }
                    .getOrElse { AsrUploadResult.Failure(code = null, message = it.message ?: "") }
            }
            val successText = (result as? AsrUploadResult.Success)?.text?.takeIf { it.isNotBlank() }
            if (successText != null) {
                recordingState = stateMachine.recognizeDone(recordingState, ok = true)
                updateVoiceUi()
                injectText(successText)
            } else {
                recordingState = stateMachine.recognizeDone(recordingState, ok = false)
                updateVoiceUi()
                showRecognizeFailure(result as? AsrUploadResult.Failure)
            }
        }
    }

    private fun showRecognizeFailure(result: AsrUploadResult.Failure?) {
        if (result?.code == CODE_ASR_NOT_CONFIGURED) {
            // 未配置时重试没有意义，仍用提示引导用户去网页端配置。
            Toast.makeText(this, R.string.voice_asr_not_configured, Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setMessage(R.string.voice_failed)
            .setPositiveButton(R.string.voice_retry) { dialog, _ ->
                dialog.dismiss()
                startRecording()
            }
            .setNegativeButton(R.string.voice_cancel) { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun updateVoiceUi() {
        val textRes = when (recordingState.phase) {
            RecordingPhase.IDLE -> R.string.voice_button_desc
            RecordingPhase.RECORDING -> R.string.voice_recording
            RecordingPhase.RECOGNIZING -> R.string.voice_recognizing
            RecordingPhase.SUCCESS -> R.string.voice_success
            RecordingPhase.FAILED -> R.string.voice_failed
            RecordingPhase.TOO_SHORT -> R.string.voice_too_short
        }
        voiceButton.contentDescription = getString(textRes)
        val background = if (recordingState.phase == RecordingPhase.RECORDING) {
            R.drawable.bg_voice_button_recording
        } else {
            R.drawable.bg_voice_button
        }
        voiceButton.setBackgroundResource(background)
    }

    /** 从已保存的配对地址推导 API 基址，去掉路径与查询参数。 */
    private fun apiBaseUrl(): String {
        val saved = prefs.getString(KEY_URL, null) ?: return ""
        val schemeEnd = saved.indexOf("://")
        if (schemeEnd < 0) {
            return saved.trimEnd('/')
        }
        val authorityStart = schemeEnd + 3
        val pathStart = saved.indexOf('/', authorityStart)
        val end = if (pathStart < 0) saved.length else pathStart
        return saved.substring(0, end)
    }

    private fun injectText(text: String) {
        if (!pageLoaded) {
            pendingText = text
            return
        }
        val js = "window.cueSetInput && window.cueSetInput(${JSONObject.quote(text)})"
        webView.evaluateJavascript(js, null)
    }

    private companion object {
        // 应用改名后使用 cue_phone；这是未发布应用的私有 prefs，无需迁移。
        const val PREFS_NAME = "cue_phone"
        const val KEY_URL = "tv_url"
        const val TICK_INTERVAL_MS = 100L
        const val CODE_ASR_NOT_CONFIGURED = "ASR_NOT_CONFIGURED"

        /** 原生壳暴露给已配对页面的 JS 桥名。 */
        const val SHELL_BRIDGE_NAME = "CuePhone"
    }
}
