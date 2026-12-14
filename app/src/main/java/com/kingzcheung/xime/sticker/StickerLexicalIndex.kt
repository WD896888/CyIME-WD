package com.kingzcheung.xime.sticker

/**
 * 轻量词法检索：别名/标签精确命中、前缀、子串和字符二元组兜底。
 *
 * 内置包只有几十张图、每张 20~40 个别名，直接线性打分比倒排索引更省事，单次检索通常 < 1 ms。
 * 这里刻意不依赖 Android，方便在 JVM 单元测试里覆盖排序和归一化。
 */
internal class StickerLexicalIndex {

    fun rank(
        stickers: List<StickerItem>,
        query: String,
        blocked: Set<String> = emptySet(),
        limit: Int = 6,
        minScore: Float = 0f,
    ): List<StickerItem> {
        val variants = StickerTextNormalizer.queryVariants(query)
        if (variants.isEmpty()) return emptyList()
        return stickers.asSequence()
            .filter { it.id !in blocked }
            .map { it to evaluate(it, variants) }
            .filter { it.second.score >= minScore && it.second.score > 0f }
            .sortedWith(
                // 严格按用户给「命中的那个触发词」设的等级排（越大越靠前）；没设等级的统一排到最后，
                // 再按相关度、热度、正文、id 兜底，保证同一输入每次顺序完全固定。
                compareByDescending<Pair<StickerItem, Matched>> { it.second.rank ?: Int.MIN_VALUE }
                    .thenByDescending { it.second.score }
                    .thenByDescending { it.first.popularity }
                    .thenBy { it.first.text }
                    .thenBy { it.first.id }
            )
            .take(limit)
            .map { it.first }
            .toList()
    }

    /** 相关度分数 + 命中的那个触发词的排序等级（该词没设等级时为 null）。 */
    private data class Matched(val score: Float, val rank: Int?)

    private fun evaluate(sticker: StickerItem, queries: List<String>): Matched {
        var best = 0f
        var bestTerm: String? = null
        fun consider(phrase: String, weight: Float) {
            if (phrase.isEmpty()) return
            val normalized = StickerTextNormalizer.normalize(phrase)
            if (normalized.isEmpty()) return
            for (query in queries) {
                val match = matchScore(normalized, query)
                if (match > 0f && match * weight > best) {
                    best = match * weight
                    bestTerm = phrase
                }
            }
        }
        // aliases 是召回主力；正文和标签权重最高，emotion/intent 次之，caption/ocr 只做弱补充。
        consider(sticker.text, 1.0f)
        sticker.aliases.forEach { consider(it, 1.0f) }
        sticker.tags.forEach { consider(it, 0.95f) }
        consider(sticker.emotion, 0.8f)
        consider(sticker.intent, 0.8f)
        consider(sticker.caption, 0.55f)
        consider(sticker.ocr, 0.55f)
        val score = if (best > 0f) best + sticker.popularity.coerceIn(0f, 1f) * 0.04f else 0f
        return Matched(score, bestTerm?.let { sticker.termRanks[it] })
    }

    private fun matchScore(phrase: String, query: String): Float {
        if (phrase == query) return 1f
        val shorter = minOf(phrase.length, query.length)
        val longer = maxOf(phrase.length, query.length)
        val ratio = shorter.toFloat() / longer
        if (phrase.startsWith(query) || query.startsWith(phrase)) {
            return 0.70f + 0.20f * ratio
        }
        if (phrase.contains(query) || query.contains(phrase)) {
            return 0.48f + 0.35f * ratio
        }
        val similarity = bigramSimilarity(phrase, query)
        return if (similarity >= 0.62f) 0.45f * similarity else 0f
    }

    private fun bigramSimilarity(a: String, b: String): Float {
        if (a.length < 2 || b.length < 2) return 0f
        val left = a.windowed(2).toSet()
        val right = b.windowed(2).toSet()
        if (left.isEmpty() || right.isEmpty()) return 0f
        val intersection = left.count { it in right }
        return 2f * intersection / (left.size + right.size)
    }
}

internal object StickerTextNormalizer {
    /**
     * 口语里很常见、但对“找哪张图”没有信息量的词。只影响 lean 变体，原串始终保留做精确匹配，
     * 因此去掉以后丢了含义（比如「好家伙」）也不会失去命中。
     */
    private val FILLERS = listOf(
        "真的", "真是", "感觉", "有点", "一下", "简直", "实在", "特别", "非常", "超级",
        "怎么", "这么", "那么", "这个", "那个", "什么", "好像", "可能", "应该",
        "我", "你", "他", "她", "它", "好", "太", "很", "真", "的", "了", "啊", "呀",
        "吧", "呢", "吗", "嘛", "哦", "噢", "喔", "额", "呃", "嗯", "就", "都", "也",
        "还", "又", "是", "得", "着", "过", "个", "们",
    )

    fun normalize(text: String): String = buildString(text.length) {
        for (raw in text) {
            val ch = when {
                raw == '\u3000' -> ' '
                raw in '\uFF01'..'\uFF5E' -> (raw.code - 0xFEE0).toChar()
                else -> raw
            }
            if (ch.isLetterOrDigit()) append(ch.lowercaseChar())
        }
    }

    fun lean(text: String): String {
        var value = normalize(text)
        if (value.length <= 2) return value
        for (filler in FILLERS) value = value.replace(filler, "")
        return value
    }

    fun queryVariants(text: String): List<String> {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return emptyList()
        val lean = lean(normalized)
        return if (lean.isEmpty() || lean == normalized) listOf(normalized) else listOf(normalized, lean)
    }
}
