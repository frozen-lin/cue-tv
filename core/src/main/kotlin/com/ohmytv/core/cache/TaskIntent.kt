package com.ohmytv.core.cache

import kotlin.math.roundToInt

/**
 * 归一化后的任务意图。
 *
 * [skeleton] 去掉了片名、剧集和来源等变量，只保留命令骨架；
 * [tokens] 是骨架的确定性 token 集合，用于 Jaccard 相似度。
 */
data class TaskIntent(
    val raw: String,
    val normalized: String,
    val skeleton: String,
    val tokens: Set<String>,
    val variables: Map<String, String>,
    val commandKeywords: Set<String>,
)

/**
 * 纯确定性的意图解析器：不调用 LLM，只做文本归一化和变量提取。
 */
object TaskIntentExtractor {
    private val BRACKET_TITLE = Regex("《([^》]+)》")
    private val EPISODE_PATTERN = Regex("第?\\s*([0-9一二三四五六七八九十百零两]+)\\s*集")
    private val SOURCE_PATTERN = Regex("(?:来源|源)\\s*[:：]?\\s*([^\\s，,。;；、]+)")
    private val PUNCTUATION = Regex("[\\p{P}\\p{S}\\s]+")

    private val COMMAND_KEYWORDS = listOf(
        "打开", "启动", "搜索", "查找", "播放", "暂停", "继续",
        "音量", "快进", "换源", "换一个源", "返回", "主页", "全屏", "播放控制",
    )

    private val STOP_WORDS = setOf(
        "打开", "启动", "搜索", "查找", "播放", "并", "请", "帮我",
        "我要", "我想", "影视仓", "换一个源", "换源", "暂停", "继续",
        "音量加", "音量减", "快进", "返回", "主页", "全屏",
    )

    fun extract(raw: String): TaskIntent {
        val normalized = normalize(raw)
        val variables = extractVariables(raw, normalized)
        val skeleton = buildSkeleton(normalized, variables)
        val tokens = tokenize(skeleton)
        val keywords = COMMAND_KEYWORDS.filter { it in normalized }.toSet()
        return TaskIntent(
            raw = raw,
            normalized = normalized,
            skeleton = skeleton,
            tokens = tokens,
            variables = variables,
            commandKeywords = keywords,
        )
    }

    /** 去空白、标点并转小写，保留中文、字母和数字。 */
    fun normalize(text: String): String =
        PUNCTUATION.replace(text.trim().lowercase(), "")

    private fun extractVariables(raw: String, normalized: String): Map<String, String> {
        val variables = linkedMapOf<String, String>()
        BRACKET_TITLE.find(raw)?.groupValues?.getOrNull(1)?.let {
            variables["title"] = normalize(it)
        }
        EPISODE_PATTERN.find(normalized)?.groupValues?.getOrNull(1)?.let { value ->
            parseNumber(value)?.let { variables["episode"] = it.toString() }
        }
        SOURCE_PATTERN.find(raw)?.groupValues?.getOrNull(1)?.let { value ->
            normalize(value).takeIf { it.isNotEmpty() }?.let { variables["source"] = it }
        }
        if (!variables.containsKey("title")) {
            extractTitle(normalized)?.let { variables["title"] = it }
        }
        return variables
    }

    private fun extractTitle(normalized: String): String? {
        var remaining = normalized
        EPISODE_PATTERN.findAll(remaining).forEach { match ->
            remaining = remaining.replace(match.value, "")
        }
        // 去掉命令词和常见停用词，剩余部分视为片名。
        STOP_WORDS.sortedByDescending { it.length }.forEach { word ->
            remaining = remaining.replace(word, "")
        }
        remaining = remaining
            .replace("第一季", "")
            .replace("一个", "")
            .replace("一下", "")
        return remaining.takeIf { it.isNotEmpty() && it !in STOP_WORDS }
    }

    private fun buildSkeleton(normalized: String, variables: Map<String, String>): String {
        var skeleton = normalized
        variables["title"]?.let { skeleton = skeleton.replace(it, "") }
        variables["source"]?.let { skeleton = skeleton.replace(it, "") }
        variables["episode"]?.let { episode ->
            EPISODE_PATTERN.findAll(skeleton).forEach { match ->
                skeleton = skeleton.replace(match.value, "")
            }
            // 数字形式的“3集”也要去掉。
            skeleton = skeleton.replace("${episode}集", "")
        }
        return skeleton
    }

    private fun tokenize(skeleton: String): Set<String> {
        if (skeleton.isEmpty()) {
            return emptySet()
        }
        val tokens = linkedSetOf<String>()
        var index = 0
        while (index < skeleton.length) {
            val char = skeleton[index]
            when {
                char.isCjk() -> {
                    if (index + 1 < skeleton.length && skeleton[index + 1].isCjk()) {
                        tokens += skeleton.substring(index, index + 2)
                    } else {
                        tokens += char.toString()
                    }
                }

                char.isLetterOrDigit() -> {
                    var end = index + 1
                    while (end < skeleton.length && skeleton[end].isLetterOrDigit() &&
                        !skeleton[end].isCjk()
                    ) {
                        end++
                    }
                    tokens += skeleton.substring(index, end)
                    index = end
                    continue
                }
            }
            index++
        }
        if (tokens.isEmpty()) {
            tokens += skeleton
        }
        return tokens
    }

    private fun Char.isCjk(): Boolean =
        this in '一'..'鿿' || this in '㐀'..'䶿'

    private fun parseNumber(text: String): Int? {
        text.toIntOrNull()?.let { return it }
        val digits = mapOf(
            '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3,
            '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
        )
        var result = 0
        var current = 0
        for (char in text) {
            when (char) {
                '十' -> {
                    result += (if (current == 0) 1 else current) * 10
                    current = 0
                }

                '百' -> {
                    result += (if (current == 0) 1 else current) * 100
                    current = 0
                }

                else -> current = digits[char] ?: return null
            }
        }
        return result + current
    }
}

/**
 * 确定性意图匹配器：token Jaccard 相似度 + 命令关键词命中。
 * 相似度达到阈值且命令类型一致时才返回匹配。
 */
class TaskCacheMatcher(
    val threshold: Double = DEFAULT_THRESHOLD,
) {
    fun similarity(a: TaskIntent, b: TaskIntent): Double {
        if (a.tokens.isEmpty() || b.tokens.isEmpty()) {
            return 0.0
        }
        val intersection = a.tokens.count { it in b.tokens }
        val union = a.tokens.size + b.tokens.size - intersection
        return if (union == 0) 0.0 else intersection.toDouble() / union
    }

    fun match(
        intent: String,
        entries: List<TaskCacheEntry>,
        environment: TaskCacheEnvironment,
    ): TaskCacheMatch? {
        val current = TaskIntentExtractor.extract(intent)
        if (current.tokens.isEmpty()) {
            return null
        }
        var best: TaskCacheMatch? = null
        entries.forEach { entry ->
            if (!entry.environment().matches(environment)) {
                return@forEach
            }
            val cachedIntent = TaskIntentExtractor.extract(entry.intent)
            val score = similarity(current, cachedIntent)
            if (score < threshold) {
                return@forEach
            }
            // 命令类型必须一致，避免“打开设置”命中“搜索并播放”。
            if (current.commandKeywords.intersect(entry.keywords.toSet()).isEmpty()) {
                return@forEach
            }
            // 缓存中的片名变量必须能从当前意图得到，否则可能用错片名。
            if (entry.variables.containsKey("title") && current.variables["title"] == null) {
                return@forEach
            }
            val variables = entry.variables + current.variables
            val candidate = TaskCacheMatch(entry = entry, score = score, variables = variables)
            if (best == null || candidate.score > best!!.score) {
                best = candidate
            }
        }
        return best
    }

    companion object {
        const val DEFAULT_THRESHOLD: Double = 0.6
    }
}

/** 把数字变量安全地格式化为整数，供回放参数使用。 */
internal fun String.toEpisodeOrNull(): Int? =
    trim().toIntOrNull() ?: trim().toDoubleOrNull()?.roundToInt()
