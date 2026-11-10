package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.playback.SourceSkipReason

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SourceBlockClassifierTest {

    @Test
    fun `来源名称包含 VIP 或会员时判定为会员来源`() {
        assertEquals(
            SourceSkipReason.VIP_REQUIRED,
            SourceBlockClassifier.classifySourceName("VIP专享 | 会员")?.reason,
        )
        assertEquals(
            SourceSkipReason.VIP_REQUIRED,
            SourceBlockClassifier.classifySourceName("会员专享┃4K")?.reason,
        )
    }

    @Test
    fun `来源名称包含登录时判定为登录来源`() {
        assertEquals(
            SourceSkipReason.LOGIN_REQUIRED,
            SourceBlockClassifier.classifySourceName("需要登录")?.reason,
        )
    }

    @Test
    fun `可点击的购买和登录按钮会被识别`() {
        assertEquals(
            SourceSkipReason.PURCHASE_REQUIRED,
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("购买", clickable = true)),
            )?.reason,
        )
        assertEquals(
            SourceSkipReason.LOGIN_REQUIRED,
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("登录", clickable = true)),
            )?.reason,
        )
    }

    @Test
    fun `试看结束和开通会员等动作短语会被识别`() {
        assertEquals(
            SourceSkipReason.PURCHASE_REQUIRED,
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("试看结束，请购买后继续观看")),
            )?.reason,
        )
        assertEquals(
            SourceSkipReason.VIP_REQUIRED,
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("开通会员后即可观看")),
            )?.reason,
        )
    }

    @Test
    fun `普通会员介绍文本不会被误判为阻断`() {
        assertNull(
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("会员可享受高清画质和更多内容")),
            ),
        )
        assertNull(
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("会员介绍")),
            ),
        )
        assertNull(
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("VIP 用户可享受更高清晰度")),
            ),
        )
        // 片名或说明中出现单个“购买/付费”不应当阻断。
        assertNull(
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("购买人生 第一季")),
            ),
        )
        assertNull(
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("付费说明：具体以页面为准")),
            ),
        )
        assertNull(
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("登录后可同步观看记录")),
            ),
        )
    }

    @Test
    fun `可点击的开通支付续费解锁按钮会被识别`() {
        listOf("立即开通", "开通", "续费", "支付", "解锁", "升级会员").forEach { label ->
            assertEquals(
                SourceSkipReason.PURCHASE_REQUIRED,
                SourceBlockClassifier.classifyTexts(
                    listOf(SourceTextSignal(label, clickable = true)),
                )?.reason,
                "按钮 $label 应被识别为付费阻断",
            )
        }
    }

    @Test
    fun `单独的会员或 VIP 标签会被识别为阻断`() {
        assertEquals(
            SourceSkipReason.VIP_REQUIRED,
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("会员")),
            )?.reason,
        )
        assertEquals(
            SourceSkipReason.VIP_REQUIRED,
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("VIP")),
            )?.reason,
        )
    }

    @Test
    fun `来源名称包含付费或购买时判定为付费来源`() {
        assertEquals(
            SourceSkipReason.PURCHASE_REQUIRED,
            SourceBlockClassifier.classifySourceName("需要付费")?.reason,
        )
        assertEquals(
            SourceSkipReason.PURCHASE_REQUIRED,
            SourceBlockClassifier.classifySourceName("购买专线")?.reason,
        )
    }

    @Test
    fun `完整标签购买和登录会被识别`() {
        assertEquals(
            SourceSkipReason.PURCHASE_REQUIRED,
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("购买")),
            )?.reason,
        )
        assertEquals(
            SourceSkipReason.LOGIN_REQUIRED,
            SourceBlockClassifier.classifyTexts(
                listOf(SourceTextSignal("登录")),
            )?.reason,
        )
    }

    @Test
    fun `详情页观测中的阻断按钮会被识别且证据已脱敏`() {
        val observation = realDetailObservation(
            blockedButton = "购买 token=hidden",
        )

        val block = SourceBlockClassifier.classify(observation)

        assertEquals(SourceSkipReason.PURCHASE_REQUIRED, block?.reason)
        assertEquals(false, block?.evidence?.contains("token=hidden"))
    }

    @Test
    fun `普通详情页不会命中阻断`() {
        assertNull(SourceBlockClassifier.classify(realDetailObservation()))
        assertNull(SourceBlockClassifier.classify(realDetailObservation(source = "来源：玩偶哥哥┃4K弹幕")))
    }

    @Test
    fun `播放页控制栏的会员入口不会被当作付费墙`() {
        val base = realDetailObservation(playerVisible = true, fullscreen = true)
        val observation = base.copy(
            nodes = base.nodes + fixtureNode(
                nodeId = "0.12",
                text = "会员",
                className = "android.widget.Button",
                clickable = true,
            ),
        )

        assertNull(SourceBlockClassifier.classifyPlaybackPage(observation))
    }

    @Test
    fun `播放页出现开通会员弹窗时仍判定阻断`() {
        val base = realDetailObservation(playerVisible = true, fullscreen = true)
        val observation = base.copy(
            nodes = base.nodes + fixtureNode(
                nodeId = "0.12",
                text = "开通会员",
                className = "android.widget.Button",
                clickable = true,
            ),
        )

        assertEquals(
            SourceSkipReason.VIP_REQUIRED,
            SourceBlockClassifier.classifyPlaybackPage(observation)?.reason,
        )
    }
}
