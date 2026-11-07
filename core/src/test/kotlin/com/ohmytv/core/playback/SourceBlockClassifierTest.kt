package com.ohmytv.core.playback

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
}
