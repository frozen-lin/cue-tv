package com.ohmytv.phone

import com.journeyapps.barcodescanner.CaptureActivity

/**
 * 竖屏扫码界面。
 *
 * zxing-android-embedded 自带的 [CaptureActivity] 在库清单里固定为 `sensorLandscape`，
 * 手机横握时取景框会跟着转。这里用子类覆盖为竖屏，保证扫二维码时始终竖屏。
 */
class PortraitCaptureActivity : CaptureActivity()
