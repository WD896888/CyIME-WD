package com.kingzcheung.xime.sticker

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerLexicalIndexTest {

    private val index = StickerLexicalIndex()

    private fun sticker(
        id: String,
        text: String,
        aliases: List<String> = emptyList(),
        tags: List<String> = emptyList(),
        popularity: Float = 0.5f,
        termRanks: Map<String, Int> = emptyMap(),
    ) = StickerItem(
        id = id,
        file = File("$id.webp"),
        text = text,
        tags = tags,
        aliases = aliases,
        caption = "",
        ocr = "",
        emotion = "",
        intent = "",
        series = "",
        popularity = popularity,
        termRanks = termRanks,
    )

    @Test fun normalizeFoldsWidthCaseAndPunctuation() {
        assertEquals("hello", StickerTextNormalizer.normalize("Ｈｅｌｌｏ！"))
        assertEquals("笑死", StickerTextNormalizer.normalize(" 笑死，"))
        assertEquals("", StickerTextNormalizer.normalize("！？。，"))
    }

    @Test fun queryVariantsKeepsOriginalAndDropsFillerWords() {
        val variants = StickerTextNormalizer.queryVariants("真的笑死我了")
        assertTrue("真的笑死我了" in variants)
        assertTrue("笑死" in variants)
    }

    @Test fun queryVariantsNeverReturnsEmptyWhenOnlyFillerWords() {
        assertEquals(listOf("好的"), StickerTextNormalizer.queryVariants("好的！"))
    }

    @Test fun exactTextOutranksSubstring() {
        val exact = sticker("exact", "笑死")
        val longer = sticker("longer", "笑死我了")
        val ranked = index.rank(listOf(longer, exact), "笑死", limit = 2)
        assertEquals(listOf("exact", "longer"), ranked.map { it.id })
    }

    @Test fun blockedStickersAreNeverRecommended() {
        val first = sticker("a", "谢谢老板")
        val second = sticker("b", "谢谢")
        val ranked = index.rank(listOf(first, second), "谢谢", blocked = setOf("a"), limit = 2)
        assertEquals(listOf("b"), ranked.map { it.id })
    }

    @Test fun committedThresholdOnlyAcceptsExactMatches() {
        val exact = sticker("exact", "谢谢老板", popularity = 0.7f)
        val aliasExact = sticker("alias", "谢谢", aliases = listOf("谢谢老板"))
        val prefix = sticker("prefix", "谢谢老板啦")
        val ranked = index.rank(
            listOf(exact, aliasExact, prefix),
            query = "谢谢老板",
            limit = 6,
            minScore = 1.0f,
        )
        // 正文和别名都是精确命中，分数相同；这里只关心前缀/子串（prefix）有没有被阈值挡住。
        assertEquals(setOf("exact", "alias"), ranked.map { it.id }.toSet())
    }

    @Test fun popularityBreaksTiesBetweenExactMatches() {
        val cold = sticker("cold", "无语", popularity = 0.2f)
        val hot = sticker("hot", "无语", popularity = 0.9f)
        val ranked = index.rank(listOf(cold, hot), "无语", limit = 2)
        assertEquals(listOf("hot", "cold"), ranked.map { it.id })
    }

    @Test fun unrelatedQueryReturnsNothing() {
        val ranked = index.rank(listOf(sticker("a", "生日快乐")), "明天开会", limit = 4)
        assertTrue(ranked.isEmpty())
    }

    @Test fun fillerHeavyQueryStillFindsTheWord() {
        val ranked = index.rank(
            listOf(sticker("thanks", "谢谢老板")),
            query = "真的谢谢你啊",
            limit = 4,
            minScore = 0.5f,
        )
        assertEquals(listOf("thanks"), ranked.map { it.id })
    }

    @Test fun emptyQueryReturnsNothing() {
        assertTrue(index.rank(listOf(sticker("a", "笑死")), "，。").isEmpty())
        assertFalse(index.rank(listOf(sticker("a", "笑死")), "笑死").isEmpty())
    }

    @Test fun termRankStrictlyOrdersMatchesByNumber() {
        val a = sticker("a", "甲", aliases = listOf("哈哈"), popularity = 0.9f, termRanks = mapOf("哈哈" to 1))
        val b = sticker("b", "乙", aliases = listOf("哈哈"), popularity = 0.2f, termRanks = mapOf("哈哈" to 9))
        val c = sticker("c", "丙", aliases = listOf("哈哈"), popularity = 0.5f, termRanks = mapOf("哈哈" to 5))
        // 同一个词命中，顺序完全由等级决定（大→小），压过热度和入参顺序，且可复现。
        assertEquals(listOf("b", "c", "a"), index.rank(listOf(a, b, c), "哈哈", limit = 3).map { it.id })
        assertEquals(listOf("b", "c", "a"), index.rank(listOf(c, a, b), "哈哈", limit = 3).map { it.id })
    }

    @Test fun rankedStickersPrecedeUnrankedOnSameWord() {
        val plain = sticker("plain", "普通", aliases = listOf("哈哈"))
        val ranked = sticker("ranked", "有等级", aliases = listOf("哈哈"), termRanks = mapOf("哈哈" to 1))
        assertEquals(listOf("ranked", "plain"), index.rank(listOf(plain, ranked), "哈哈", limit = 2).map { it.id })
    }
}
