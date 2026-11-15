package com.ohmytv.agent

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.ohmytv.agent.ui.PairedDeviceRow
import com.ohmytv.agent.ui.TvControls
import com.ohmytv.agent.ui.TvDesignTokens
import com.ohmytv.agent.ui.buildPairedDeviceList
import com.ohmytv.core.device.ShizukuGuidance
import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.net.PairingAddress
import com.ohmytv.core.pairing.PairedDevice
import com.ohmytv.server.AutoEvictionNotice
import com.ohmytv.server.DeviceTaskOwner
import com.ohmytv.server.TvConnectionState
import com.ohmytv.server.buildLocalCancelEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * TV 主页：展示二维码、访问地址、连接状态、最近收到的文字和已配对设备列表。
 */
class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var qrView: ImageView
    private lateinit var addressView: TextView
    private lateinit var stateView: TextView
    private lateinit var lastTextView: TextView
    private lateinit var shizukuView: TextView
    private lateinit var shizukuHintView: TextView
    private lateinit var shizukuButton: Button
    private lateinit var settingsButton: Button
    private lateinit var pairedDevicesContainer: LinearLayout
    /** 电视本地取消入口：只在有设备级任务在跑时出现。 */
    private lateinit var localCancelButton: Button

    private var networkMonitor: NetworkAddressMonitor? = null
    private var currentIp: String? = null
    private var currentToken: String? = null
    private var currentState: TvConnectionState = TvConnectionState.AWAITING_PAIRING
    private var serverError: String? = null
    private var qrJob: Job? = null
    private var renderedPairingUrl: String? = null
    private var currentShizukuState: ShizukuState? = null
    private var currentPairedDevices: List<PairedDevice> = emptyList()
    private var currentAutoEvictionNotice: AutoEvictionNotice? = null
    private var currentTaskOwner: DeviceTaskOwner? = null
    /** 设备列表的渲染签名；相同就不重建，否则重建会抢走遥控器焦点。 */
    private var renderedPairedDevices: String? = null
    /** 当前列表里的移除按钮，按行序；重建后用它把焦点放回原来的位置。 */
    private val pairedDeviceRemoveButtons = mutableListOf<Button>()
    private var contentRoot: View? = null

    /** 进入画中画的时刻；0 表示当前不在画中画。 */
    private var pipEnteredAt = 0L
    /** 下一次离开前台是应用主动发起的，不应进入画中画。 */
    private var skipPipOnNextLeave = false
    /** 正在通过重启 Activity 退出画中画，避免重复触发。 */
    private var restartingForFullscreen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        TvAgentRuntime.initialize(applicationContext)
        ContextCompat.startForegroundService(this, Intent(this, TvAgentService::class.java))
        setContentView(buildContent())
        observeController()
        observeShizuku()
        startNetworkMonitor()
    }

    override fun onResume() {
        super.onResume()
        skipPipOnNextLeave = false
        val now = SystemClock.elapsedRealtime()
        // 用户在画中画状态下重新打开应用时，系统可能只把画中画窗口带到前台。
        // 此时必须退出画中画并重启页面，否则二维码一直是隐藏且不可点击的。
        if (
            PipFullscreenPolicy.shouldRestartForFullscreen(
                isInPip = isInPictureInPictureMode,
                enteredPipAt = pipEnteredAt,
                lastRestartAt = lastFullscreenRestartAt,
                now = now,
                restarting = restartingForFullscreen,
            )
        ) {
            restartForFullscreen(now)
            return
        }
        networkMonitor?.refreshNow()
        applyPipAppearance(isInPictureInPictureMode)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (isInPictureInPictureMode) {
            // 用户主动重新打开应用时不受进入宽限期限制。
            restartForFullscreen(SystemClock.elapsedRealtime(), ignoreGrace = true)
        }
    }

    /**
     * 离开前台时进入画中画，让进程保持可见，降低被 lowmemorykiller 回收的概率。
     * 画中画窗口不可聚焦，不会抢走影视仓的按键焦点。
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val skip = skipPipOnNextLeave
        skipPipOnNextLeave = false
        if (
            !PipFullscreenPolicy.shouldEnterPip(
                isInPip = isInPictureInPictureMode,
                isFinishing = isFinishing,
                skipNextLeave = skip,
            )
        ) {
            return
        }
        enterKeepAlivePip()
    }

    private fun enterKeepAlivePip() {
        if (isInPictureInPictureMode) {
            return
        }
        // 先隐藏二维码页并让窗口透明，避免进入动画把小窗内容（白色二维码边框）
        // 截进画中画，看起来像画中画自带的边框。
        applyPipAppearance(true)
        pipEnteredAt = SystemClock.elapsedRealtime()
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(1, 1))
            .build()
        // 透明背景与窗口 flag 要等一帧才在 Surface 上生效；同一帧进入画中画，
        // MiUI 的进入动画仍会截到二维码页，形成灰色圆角边框残影。
        window.decorView.post {
            val entered = runCatching { enterPictureInPictureMode(params) }
                .getOrElse {
                    Log.w(TAG, "进入画中画失败", it)
                    false
                }
            if (!entered) {
                pipEnteredAt = 0L
                applyPipAppearance(false)
            }
        }
    }

    /**
     * 退出画中画并重新打开全屏页面。
     *
     * 系统没有提供主动退出画中画的接口，只能结束当前任务后重新启动一个实例。
     * 服务和配对状态都在进程级运行时里，重启 Activity 不会中断手机连接。
     */
    private fun restartForFullscreen(now: Long, ignoreGrace: Boolean = false) {
        if (
            !PipFullscreenPolicy.shouldRestartForFullscreen(
                isInPip = isInPictureInPictureMode,
                enteredPipAt = if (ignoreGrace) 0L else pipEnteredAt,
                lastRestartAt = lastFullscreenRestartAt,
                now = now,
                restarting = restartingForFullscreen,
            )
        ) {
            return
        }
        restartingForFullscreen = true
        lastFullscreenRestartAt = now
        val restart = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        finishAndRemoveTask()
        runCatching { startActivity(restart) }
            .onFailure {
                restartingForFullscreen = false
                Log.w(TAG, "退出画中画后重启页面失败", it)
            }
    }

    /** 画中画里不显示二维码和状态，避免小窗口暴露配对信息、也减少遮挡。 */
    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipEnteredAt = if (isInPictureInPictureMode) {
            SystemClock.elapsedRealtime()
        } else {
            0L
        }
        applyPipAppearance(isInPictureInPictureMode)
    }

    private fun applyPipAppearance(inPip: Boolean) {
        contentRoot?.visibility = if (inPip) View.INVISIBLE else View.VISIBLE
        contentRoot?.setBackgroundColor(if (inPip) Color.TRANSPARENT else TvDesignTokens.ground)
        window.decorView.setBackgroundColor(if (inPip) Color.TRANSPARENT else TvDesignTokens.ground)
        // 透明窗口仍然会吃掉它覆盖区域的点击，尝试让点击穿透到后面的影视仓；
        // 同时不接收焦点，避免系统给画中画窗口绘制焦点边框。
        if (inPip) {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            )
        } else {
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            )
        }
        window.setBackgroundDrawable(
            if (inPip) {
                ColorDrawable(Color.TRANSPARENT)
            } else {
                ColorDrawable(TvDesignTokens.ground)
            },
        )
    }

    override fun onDestroy() {
        networkMonitor?.stop()
        networkMonitor = null
        scope.cancel()
        super.onDestroy()
    }

    private fun startNetworkMonitor() {
        val monitor = NetworkAddressMonitor(
            context = this,
            lanIpProvider = TvAgentRuntime.lanIpProvider,
        ) { ip ->
            currentIp = ip
            renderPairing()
            renderConnection(currentState)
            renderShizuku()
        }
        networkMonitor = monitor
        monitor.start()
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
        scope.launch {
            controller.pairedDevices.collect { devices ->
                currentPairedDevices = devices
                renderPairedDevices()
            }
        }
        scope.launch {
            controller.autoEvictionNotice.collect { notice ->
                currentAutoEvictionNotice = notice
                renderPairedDevices()
            }
        }
        scope.launch {
            controller.activeDeviceTask.collect { owner ->
                currentTaskOwner = owner
                renderLocalCancel()
            }
        }
    }

    private fun observeShizuku() {
        val stateFlow = TvAgentRuntime.shizukuState ?: return
        scope.launch {
            stateFlow.collect { state ->
                currentShizukuState = state
                renderShizuku()
            }
        }
    }

    private fun renderShizuku() {
        val state = currentShizukuState ?: return
        shizukuView.text = getString(R.string.shizuku_status_format, ShizukuGuidance.label(state))
        shizukuView.setTextColor(if (state.isReady()) TvDesignTokens.positive else TvDesignTokens.warning)
        shizukuButton.text = if (state == ShizukuState.UNAUTHORIZED) {
            getString(R.string.shizuku_authorize)
        } else {
            getString(R.string.shizuku_recheck)
        }
        if (state.isReady()) {
            shizukuHintView.visibility = View.GONE
            shizukuHintView.text = ""
        } else {
            shizukuHintView.text = getString(shizukuHintRes(state))
            shizukuHintView.visibility = View.VISIBLE
        }
    }

    /** 未就绪状态的简洁引导文案；TV 界面不展示 adb 命令。 */
    private fun shizukuHintRes(state: ShizukuState): Int = when (state) {
        ShizukuState.NOT_INSTALLED -> R.string.shizuku_hint_not_installed
        ShizukuState.UNAUTHORIZED -> R.string.shizuku_hint_unauthorized
        ShizukuState.DETECTING -> R.string.shizuku_hint_detecting
        else -> R.string.shizuku_hint_not_ready
    }

    private fun buildContent(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(TvDesignTokens.ground)
            // 过扫描安全区：传统电视约 5% 过扫描，四边留足边距保住关键内容。
            val padH = TvControls.dp(this@MainActivity, TvDesignTokens.overscanHorizontal)
            val padV = TvControls.dp(this@MainActivity, TvDesignTokens.overscanVertical)
            setPadding(padH, padV, padH, padV)
        }
        root.addView(buildQrFrame())
        root.addView(buildInfoPanel())
        contentRoot = root
        return root
    }

    private fun buildQrFrame(): LinearLayout {
        val qrFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val pad = TvControls.dp(this@MainActivity, TvDesignTokens.spaceMd)
            setPadding(pad, pad, pad, pad)
            background = TvControls.roundedRect(
                this@MainActivity,
                Color.WHITE,
                TvDesignTokens.radiusLg,
            )
            layoutParams = LinearLayout.LayoutParams(
                TvControls.dp(this@MainActivity, QR_FRAME_SIZE_DP),
                TvControls.dp(this@MainActivity, QR_FRAME_SIZE_DP),
            ).apply {
                marginEnd = TvControls.dp(this@MainActivity, TvDesignTokens.spaceXxl)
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
        val panel = TvControls.surfacePanel(this).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        panel.addView(
            TvControls.label(
                this@MainActivity,
                getString(R.string.app_name),
                TvDesignTokens.displaySp,
                TvDesignTokens.ink,
                bold = true,
                spacingTopDp = 0,
            ),
        )
        panel.addView(
            TvControls.label(
                this@MainActivity,
                getString(R.string.pair_scan_hint),
                TvDesignTokens.bodySp,
                TvDesignTokens.muted,
                spacingTopDp = TvDesignTokens.spaceXs,
            ),
        )
        addressView = TvControls.label(this@MainActivity, "", TvDesignTokens.titleSp, TvDesignTokens.accent)
        panel.addView(addressView)
        stateView = TvControls.label(this@MainActivity, "", TvDesignTokens.titleLargeSp, TvDesignTokens.warning)
        panel.addView(stateView)
        shizukuView = TvControls.label(this@MainActivity, "", TvDesignTokens.titleSp, TvDesignTokens.warning)
        panel.addView(shizukuView)
        shizukuHintView = TvControls.label(
            this@MainActivity,
            "",
            TvDesignTokens.bodySp,
            TvDesignTokens.muted,
            spacingTopDp = TvDesignTokens.spaceXs,
        ).apply {
            visibility = View.GONE
        }
        panel.addView(shizukuHintView)
        shizukuButton = TvControls.button(this, getString(R.string.shizuku_recheck)) {
            val wantsPermission = currentShizukuState == ShizukuState.UNAUTHORIZED
            if (wantsPermission) {
                // Shizuku 授权页会让应用短暂离开前台，不应因此进入画中画。
                skipPipOnNextLeave = true
            }
            val requested = wantsPermission && TvAgentRuntime.requestShizukuPermission()
            if (!requested) {
                skipPipOnNextLeave = false
                TvAgentRuntime.refreshShizuku()
                if (currentShizukuState == ShizukuState.UNAUTHORIZED) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.shizuku_permission_failed),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        panel.addView(shizukuButton)
        settingsButton = TvControls.button(this, getString(R.string.settings_open)) {
            // 应用内页面跳转不应被视为用户离开，否则会误进画中画。
            startActivity(
                Intent(this@MainActivity, SettingsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            )
        }
        panel.addView(settingsButton)
        // 电视本地取消入口：手机锁屏或走开时，遥控器也能停下正在跑的任务。
        localCancelButton = TvControls.button(this, getString(R.string.task_cancel_local)) {
            val kind = TvAgentRuntime.controller.cancelActiveDeviceTask(canceller = null)
            val message = if (kind == null) R.string.task_cancel_local_none else R.string.task_cancel_local_done
            Toast.makeText(this@MainActivity, getString(message), Toast.LENGTH_SHORT).show()
        }.apply {
            visibility = View.GONE
        }
        panel.addView(localCancelButton)
        lastTextView = TvControls.label(
            this@MainActivity,
            getString(R.string.last_text_none),
            TvDesignTokens.bodySp,
            TvDesignTokens.ink,
        )
        panel.addView(lastTextView)
        // 已配对设备区域：内容由 renderPairedDevices() 按状态流重建。
        pairedDevicesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        panel.addView(pairedDevicesContainer)
        return panel
    }

    /**
     * 渲染电视本地取消入口。
     *
     * 入口消失时把焦点交给「设置与自检」，避免任务结束后遥控器焦点留在不可见按钮上。
     */
    private fun renderLocalCancel() {
        val entry = buildLocalCancelEntry(currentTaskOwner)
        localCancelButton.text = entry.label
        if (entry.visible) {
            localCancelButton.visibility = View.VISIBLE
        } else {
            if (localCancelButton.hasFocus()) {
                settingsButton.requestFocus()
            }
            localCancelButton.visibility = View.GONE
        }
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

        val port = TvAgentRuntime.config.port
        addressView.text = getString(R.string.address_format, PairingAddress.displayUrl(ip, port))
        if (token == null) {
            clearQr()
            return
        }

        val pairingUrl = PairingAddress.build(ip, port, token)
        if (pairingUrl == renderedPairingUrl) {
            return
        }
        renderedPairingUrl = pairingUrl
        qrJob?.cancel()
        // 二维码矩阵与位图生成放到后台线程，避免大尺寸逐像素操作阻塞主线程。
        qrJob = scope.launch {
            val bitmap = runCatching {
                withContext(Dispatchers.Default) {
                    QrCodeBitmap.generate(pairingUrl, QR_BITMAP_SIZE)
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
            stateView.setTextColor(TvDesignTokens.negative)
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
            TvConnectionState.CONNECTED -> TvDesignTokens.positive
            TvConnectionState.PAIRED -> TvDesignTokens.accent
            else -> TvDesignTokens.warning
        }
        stateView.text = getString(textRes)
        stateView.setTextColor(color)
    }

    /**
     * 重建「已配对设备」区域。
     *
     * 内容没变就不重建：每次重建都会换掉按钮实例，遥控器焦点会丢失。
     * 内容变了则按原来的行序把焦点放回去，D-pad 用户不需要重新找。
     */
    private fun renderPairedDevices() {
        val state = buildPairedDeviceList(currentPairedDevices, currentAutoEvictionNotice)
        val signature = state.rows.joinToString("|") {
            "${it.deviceId}/${it.displayName}/${it.pairedAtText}"
        } + "#" + state.autoEvictionDeviceName.orEmpty()
        if (signature == renderedPairedDevices) {
            return
        }
        renderedPairedDevices = signature
        val focusedIndex = pairedDeviceRemoveButtons.indexOfFirst { it.hasFocus() }

        pairedDevicesContainer.removeAllViews()
        pairedDeviceRemoveButtons.clear()
        pairedDevicesContainer.addView(
            TvControls.label(
                this,
                getString(R.string.paired_devices_title),
                TvDesignTokens.titleSp,
                TvDesignTokens.ink,
                bold = true,
                spacingTopDp = TvDesignTokens.spaceMd,
            ),
        )
        if (state.isEmpty) {
            pairedDevicesContainer.addView(
                TvControls.label(
                    this,
                    getString(R.string.paired_devices_empty),
                    TvDesignTokens.bodySp,
                    TvDesignTokens.muted,
                    spacingTopDp = TvDesignTokens.spaceXs,
                ),
            )
        }
        state.rows.forEach { row ->
            val removeButton = TvControls.button(
                this,
                getString(R.string.paired_devices_remove),
                TvControls.ButtonStyle.Deny,
            ) {
                removePairedDevice(row.deviceId)
            }
            pairedDeviceRemoveButtons += removeButton
            pairedDevicesContainer.addView(buildPairedDeviceRow(row, removeButton))
        }
        // 自动淘汰只留一条展示记录，不弹窗、不需交互。
        state.autoEvictionDeviceName?.let { name ->
            pairedDevicesContainer.addView(
                TvControls.label(
                    this,
                    getString(R.string.paired_devices_evicted_format, name),
                    TvDesignTokens.captionSp,
                    TvDesignTokens.warning,
                    spacingTopDp = TvDesignTokens.spaceXs,
                ),
            )
        }

        if (focusedIndex >= 0) {
            // 移除后同一位置通常就是下一台设备；列表清空时把焦点交给设置按钮，不留死角。
            (pairedDeviceRemoveButtons.getOrNull(focusedIndex) ?: settingsButton).requestFocus()
        }
    }

    private fun buildPairedDeviceRow(row: PairedDeviceRow, removeButton: Button): LinearLayout {
        val rowView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        rowView.addView(
            TvControls.statusRow(
                this,
                getString(R.string.paired_devices_row_format, row.displayName, row.pairedAtText),
                TvDesignTokens.muted,
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = TvControls.dp(this@MainActivity, TvDesignTokens.spaceMd)
                    bottomMargin = TvControls.dp(this@MainActivity, TvDesignTokens.spaceSm)
                }
            },
        )
        rowView.addView(removeButton)
        return rowView
    }

    /** 移除设备要读写 Keystore 加密文件，放到 IO 线程；之后它的下一次请求会被 4401 拒绝。 */
    private fun removePairedDevice(deviceId: String) {
        scope.launch {
            withContext(Dispatchers.IO) { TvAgentRuntime.controller.revokeDevice(deviceId) }
        }
    }


    private companion object {
        const val TAG = "MainActivity"
        const val QR_BITMAP_SIZE = 720
        const val QR_FRAME_SIZE_DP = 380

        /** 进程级重启时间，跨 Activity 实例去抖，避免重启循环。 */
        @Volatile
        private var lastFullscreenRestartAt = 0L
    }
}
