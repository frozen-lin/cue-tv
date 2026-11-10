package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.search.SearchCard

/**
 * 只给关键词时选择起播卡片。
 *
 * 优先选择标题与关键词完全一致的卡片，避免“庆余年”总是命中排在第一位的
 * “庆余年 第二季”；没有精确匹配时保持原有行为，回退到第一条。
 */
internal object SearchCardSelector {

    fun select(cards: List<SearchCard>, keyword: String?): SearchCard? {
        if (cards.isEmpty()) {
            return null
        }
        if (keyword != null) {
            val expected = normalizeTitle(keyword)
            if (expected.isNotEmpty()) {
                cards.firstOrNull { normalizeTitle(it.title) == expected }?.let { return it }
            }
        }
        return cards.first()
    }

    /** 去掉书名号、空白并统一大小写，只用于标题比较，不影响展示。 */
    private fun normalizeTitle(value: String): String = value
        .trim()
        .removePrefix("《")
        .removeSuffix("》")
        .replace(" ", "")
        .replace("　", "")
        .lowercase()
}
