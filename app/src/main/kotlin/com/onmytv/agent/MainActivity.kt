package com.onmytv.agent

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.onmytv.server.TvConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * TV 主页：展示二维码、访问地址、连接状态和最近收到的文字。
 */
class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var qrView: ImageView
    private lateinit var addressView: TextView
    private lateinit var stateView: TextView
    private lateinit var lastTextView: TextView

    private var currentIp: String? = null
    private var currentToken: String? = null
    private var currentState: TvConnectionState = TvConnectionState.AWAITING_PAIRING
    private var serverError: String? = null
    private var qrJob: Job? = null
    private var renderedPairingUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ContextCompat.startForegroundService(this, Intent(this, TvAgentService::class.java))
        setContentView(buildContent())
        observeController()
    }

    override fun onResume() {
        super.onResume()
        scope.launch {
            val ip = withContext(Dispatchers.IO) { NetworkAddress.findLanIpv4() }
            if (ip != currentIp) {
                currentIp = ip
                renderPairing()
                renderConnection(currentState)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun observeController() {
        val controller = TvAgentRuntime.controller
        scope.launch {
            controller.pairingToken.collect { token ->
                currentToken = token
                renderPairing()
                renderConnection(currentState)
            }
        }
        scope.launch {
            controller.connection.collect { state ->
                renderConnection(state)
            }
        }
        scope.launch {
            controller.serverError.collect { error ->
                serverError = error
                renderPairing()
                renderConnection(currentState)
            }
        }
        scope.launch {
            controller.lastText.collect { text ->
                lastTextView.text = if (text.isNullOrBlank()) {
                    getString(R.string.last_text_none)
                } else {
                    getString(R.string.last_text_format, text)
                }
            }
        }
    }

    private fun buildContent(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(COLOR_BACKGROUND)
            setPadding(dp(48), dp(36), dp(48), dp(36))
        }
        root.addView(buildQrFrame())
        root.addView(buildInfoPanel())
        return root
    }

    private fun buildQrFrame(): LinearLayout {
        val qrFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.WHITE)
            }
            layoutParams = LinearLayout.LayoutParams(dp(380), dp(380)).apply {
                marginEnd = dp(48)
            }
        }
        qrView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        qrFrame.addView(qrView)
        return qrFrame
    }

    private fun buildInfoPanel(): ScrollView {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        scroll.addView(buildInfoColumn())
        return scroll
    }

    private fun buildInfoColumn(): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        column.addView(makeLabel(getString(R.string.app_name), 42f, Color.WHITE))
        column.addView(makeLabel(getString(R.string.pair_scan_hint), 24f, COLOR_MUTED))
        addressView = makeLabel("", 27f, COLOR_INFO)
        column.addView(addressView)
        stateView = makeLabel("", 30f, COLOR_WARN)
        column.addView(stateView)
        lastTextView = makeLabel(getString(R.string.last_text_none), 27f, Color.WHITE)
        column.addView(lastTextView)
        return column
    }

    private fun makeLabel(text: String, sizeSp: Float, color: Int): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        setLineSpacing(dp(4).toFloat(), 1.1f)
        setPadding(0, dp(10), 0, 0)
    }

    private fun renderPairing() {
        val ip = currentIp
        val token = currentToken

        if (serverError != null) {
            clearQr()
            addressView.text = getString(R.string.address_unavailable)
            return
        }

        if (ip == null) {
            clearQr()
            addressView.text = getString(R.string.address_unknown)
            return
        }

        addressView.text = getString(R.string.address_format, ip, TvAgentRuntime.config.port)
        if (token == null) {
            clearQr()
            return
        }

        val pairingUrl = "http://$ip:${TvAgentRuntime.config.port}/?pair=$token"
        if (pairingUrl == renderedPairingUrl) {
            return
        }
        renderedPairingUrl = pairingUrl
        qrJob?.cancel()
        // 二维码矩阵与位图生成放到后台线程，避免大尺寸逐像素操作阻塞主线程。
        qrJob = scope.launch {
            val bitmap = runCatching {
                withContext(Dispatchers.Default) {
                    QrCode.generate(pairingUrl, QR_BITMAP_SIZE)
                }
            }.getOrNull()
            if (bitmap == null) {
                renderedPairingUrl = null
            } else {
                qrView.setImageBitmap(bitmap)
            }
        }
    }

    private fun clearQr() {
        qrJob?.cancel()
        qrJob = null
        renderedPairingUrl = null
        qrView.setImageBitmap(null)
    }

    private fun renderConnection(state: TvConnectionState) {
        currentState = state
        val error = serverError
        if (error != null) {
            stateView.text = error
            stateView.setTextColor(COLOR_ERROR)
            return
        }
        val textRes = when (state) {
            TvConnectionState.AWAITING_PAIRING -> {
                if (currentToken == null) R.string.pairing_starting else R.string.pairing_waiting
            }

            TvConnectionState.PAIRED -> R.string.pairing_paired
            TvConnectionState.CONNECTED -> R.string.pairing_connected
            TvConnectionState.DISCONNECTED -> R.string.pairing_disconnected
        }
        val color = when (state) {
            TvConnectionState.CONNECTED -> COLOR_OK
            TvConnectionState.PAIRED -> COLOR_INFO
            else -> COLOR_WARN
        }
        stateView.text = getString(textRes)
        stateView.setTextColor(color)
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    private companion object {
        const val QR_BITMAP_SIZE = 720

        val COLOR_BACKGROUND: Int = Color.parseColor("#0D1117")
        val COLOR_MUTED: Int = Color.parseColor("#8B949E")
        val COLOR_INFO: Int = Color.parseColor("#58A6FF")
        val COLOR_OK: Int = Color.parseColor("#3FB950")
        val COLOR_WARN: Int = Color.parseColor("#D29922")
        val COLOR_ERROR: Int = Color.parseColor("#F85149")
    }
}
