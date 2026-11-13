package com.ohmytv.phone

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONObject

/**
 * 手机遥控端。
 *
 * 用 WebView 加载电视端的现有网页，额外提供一个原生语音按钮：
 * 调用系统语音识别（ACTION_RECOGNIZE_SPEECH），把识别文字通过
 * window.ohMyTVSetInput 注入网页输入框，由网页按原有逻辑发送。
 *
 * 未安装本 App 时，网页输入框可直接使用输入法语音输入。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var pairingPanel: LinearLayout
    private lateinit var voiceButton: ImageButton
    private lateinit var urlInput: EditText

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, MODE_PRIVATE) }
    private var pageLoaded = false
    private var pendingText: String? = null

    private val webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView?, url: String?) {
            pageLoaded = true
            pendingText?.let { text ->
                pendingText = null
                injectText(text)
            }
        }
    }

    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        val url = result.contents
        if (!url.isNullOrBlank()) {
            saveAndLoad(url.trim())
        }
    }

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            return@registerForActivityResult
        }
        val texts = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
        val text = texts?.firstOrNull { it.isNotBlank() }
        if (!text.isNullOrBlank()) {
            injectText(text)
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchVoiceIntent()
        } else {
            Toast.makeText(this, R.string.voice_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        webView = findViewById(R.id.web_view)
        pairingPanel = findViewById(R.id.pairing_panel)
        voiceButton = findViewById(R.id.voice_button)
        urlInput = findViewById(R.id.url_input)

        setupWebView()
        findViewById<Button>(R.id.scan_button).setOnClickListener { startScan() }
        findViewById<Button>(R.id.connect_button).setOnClickListener { connectManually() }
        voiceButton.setOnClickListener { startVoiceInput() }

        val savedUrl = prefs.getString(KEY_URL, null)
        if (savedUrl.isNullOrBlank()) {
            showPairing()
        } else {
            showContent()
            webView.loadUrl(savedUrl)
        }
    }

    override fun onBackPressed() {
        if (webView.visibility == View.VISIBLE && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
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
    }

    private fun startScan() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("扫描电视屏幕上的配对二维码")
            setBeepEnabled(false)
            setOrientationLocked(true)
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
        prefs.edit().putString(KEY_URL, url).apply()
        showContent()
        webView.loadUrl(url)
        Toast.makeText(this, R.string.url_saved, Toast.LENGTH_SHORT).show()
    }

    private fun showPairing() {
        pairingPanel.visibility = View.VISIBLE
        webView.visibility = View.GONE
        voiceButton.visibility = View.GONE
    }

    private fun showContent() {
        pairingPanel.visibility = View.GONE
        webView.visibility = View.VISIBLE
        voiceButton.visibility = View.VISIBLE
    }

    private fun startVoiceInput() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
            return
        }
        launchVoiceIntent()
    }

    private fun launchVoiceIntent() {
        val intent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "请说话")
        }
        if (intent.resolveActivity(packageManager) == null) {
            Toast.makeText(this, R.string.voice_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        voiceLauncher.launch(intent)
    }

    private fun injectText(text: String) {
        if (!pageLoaded) {
            pendingText = text
            return
        }
        val js = "window.ohMyTVSetInput && window.ohMyTVSetInput(${JSONObject.quote(text)})"
        webView.evaluateJavascript(js, null)
    }

    private companion object {
        const val PREFS_NAME = "ohmytv_phone"
        const val KEY_URL = "tv_url"
    }
}
