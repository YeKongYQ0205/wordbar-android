package io.github.wordbar.ui

import io.github.wordbar.model.TransItem
import io.github.wordbar.model.WordEntry
import io.github.wordbar.ui.components.WordListRow
import io.github.wordbar.ui.components.WordListRowMapper
import io.github.wordbar.ui.components.WordListSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordListIndexMapperTest {

    private fun sampleWord(
        id: Long,
        word: String,
        meaning: String = "释义 $word",
        wordLower: String = word.trim().lowercase(),
    ): WordEntry = WordEntry(
        id = id,
        dictKey = "cet4",
        word = word,
        wordLower = wordLower,
        usPhonetic = "test",
        ukPhonetic = "test",
        trans = listOf(TransItem(pos = "n", tran = meaning)),
        sentences = emptyList(),
        exams = emptyList(),
    )

    @Test
    fun flatAlphabeticalListMapsExactZeroBasedIndicesAndCount() {
        val sections = listOf(
            WordListSection(
                headerTitle = null,
                words = listOf(
                    sampleWord(1L, "abandon"),
                    sampleWord(2L, "ability"),
                    sampleWord(3L, "able"),
                ),
            ),
        )

        val mapped = WordListRowMapper.flatten(sections)

        assertEquals(3, mapped.totalWordCount)
        assertEquals(3, mapped.rows.size)
        assertTrue(mapped.rows.all { it is WordListRow.Word })
        assertEquals(
            mapOf(
                "abandon" to 0,
                "ability" to 1,
                "able" to 2,
            ),
            mapped.firstRowIndexByWordLower,
        )
        assertEquals(3, mapped.rows.map { it.stableKey }.distinct().size)
    }

    @Test
    fun groupedDateListInsertsHeadersAndMapsExactLazyColumnIndices() {
        val sections = listOf(
            WordListSection(
                headerTitle = "今天  1词",
                words = listOf(sampleWord(10L, "limitation")),
            ),
            WordListSection(
                headerTitle = "12月8日  2词",
                words = listOf(
                    sampleWord(11L, "dilemma"),
                    sampleWord(12L, "legacy"),
                ),
            ),
            WordListSection(
                headerTitle = "12月2日  1词",
                words = listOf(sampleWord(13L, "liability")),
            ),
        )

        val mapped = WordListRowMapper.flatten(sections)

        assertEquals(4, mapped.totalWordCount)
        assertEquals(7, mapped.rows.size)

        val header0 = mapped.rows[0] as WordListRow.Header
        val header2 = mapped.rows[2] as WordListRow.Header
        val header5 = mapped.rows[5] as WordListRow.Header
        assertEquals("今天  1词", header0.title)
        assertEquals("12月8日  2词", header2.title)
        assertEquals("12月2日  1词", header5.title)

        assertEquals(
            mapOf(
                "limitation" to 1,
                "dilemma" to 3,
                "legacy" to 4,
                "liability" to 6,
            ),
            mapped.firstRowIndexByWordLower,
        )
        assertEquals(7, mapped.rows.map { it.stableKey }.distinct().size)
    }

    @Test
    fun emptySectionsProduceNoOrphanHeadersAndDuplicateWordsKeepUniqueKeysAndFirstIndex() {
        val repeated = sampleWord(99L, "repeat")
        val sections = listOf(
            WordListSection(headerTitle = "空分组1", words = emptyList()),
            WordListSection(headerTitle = "   ", words = listOf(repeated)),
            WordListSection(headerTitle = "空分组2", words = emptyList()),
            WordListSection(headerTitle = "第二组", words = listOf(repeated, sampleWord(100L, "fresh"))),
        )

        val mapped = WordListRowMapper.flatten(sections)

        assertEquals(3, mapped.totalWordCount)
        assertEquals(4, mapped.rows.size)
        assertEquals(
            listOf(
                WordListRow.Word::class.java,
                WordListRow.Header::class.java,
                WordListRow.Word::class.java,
                WordListRow.Word::class.java,
            ),
            mapped.rows.map { it::class.java },
        )
        assertEquals("第二组", (mapped.rows[1] as WordListRow.Header).title)
        assertEquals(
            mapOf(
                "repeat" to 0,
                "fresh" to 3,
            ),
            mapped.firstRowIndexByWordLower,
        )
        assertEquals(4, mapped.rows.map { it.stableKey }.distinct().size)
    }

    @Test
    fun filterSuggestionsRanksExactPrefixSubstringMeaningDeduplicatesAndRespectsLimit() {
        val sections = listOf(
            WordListSection(
                headerTitle = "组1",
                words = listOf(
                    sampleWord(1L, "painting", meaning = "art 作品，油画"),
                    sampleWord(2L, "cart", meaning = "手推车"),
                    sampleWord(3L, "artist", meaning = "艺术家"),
                    sampleWord(4L, "art", meaning = "艺术"),
                    sampleWord(5L, "smart", meaning = "聪明的"),
                ),
            ),
            WordListSection(
                headerTitle = "组2",
                words = listOf(
                    sampleWord(4L, "art", meaning = "艺术"),
                    sampleWord(6L, "article", meaning = "文章"),
                ),
            ),
        )

        val ranked = WordListRowMapper.filterSuggestions(sections, query = "  ArT ")
        assertEquals(
            listOf("art", "artist", "article", "cart", "smart", "painting"),
            ranked.map { it.wordLower },
        )

        val limited = WordListRowMapper.filterSuggestions(sections, query = "art", limit = 2)
        assertEquals(listOf("art", "artist"), limited.map { it.wordLower })

        val chineseHits = WordListRowMapper.filterSuggestions(sections, query = "推车")
        assertEquals(listOf("cart"), chineseHits.map { it.wordLower })

        assertTrue(WordListRowMapper.filterSuggestions(sections, query = "   ").isEmpty())
        assertTrue(WordListRowMapper.filterSuggestions(sections, query = "art", limit = 0).isEmpty())
    }
}
