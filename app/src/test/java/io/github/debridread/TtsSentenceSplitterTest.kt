package io.github.debridread

import io.github.debridread.reader.TtsTextSplitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsSentenceSplitterTest {

    @Test
    fun splitsFrenchAndEnglishSentencesCleanly() {
        val text = "Bonjour le monde ! Voici une deuxième phrase. Et voici la troisième ?\nNouveau paragraphe avec une suite."
        val sentences = TtsTextSplitter.splitSentences(text)
        assertTrue(sentences.size >= 3)
        assertTrue(sentences.first().contains("Bonjour"))
        assertTrue(sentences.last().contains("Nouveau paragraphe"))
    }

    @Test
    fun splitsVeryLongParagraphsUnderChunkLimit() {
        val longText = (1..80).joinToString(" ") { "mot$it" }
        val chunks = TtsTextSplitter.splitSentences(longText, maxChunkChars = 120)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 125 })
    }

    @Test
    fun estimatesReadingTimeAndCountsWords() {
        assertEquals(0, TtsTextSplitter.countWords("   "))
        assertEquals(5, TtsTextSplitter.countWords("Un deux trois quatre cinq."))
        assertEquals(0, TtsTextSplitter.estimateMinutes(0))
        assertEquals(1, TtsTextSplitter.estimateMinutes(120, wpm = 230))
        assertEquals(3, TtsTextSplitter.estimateMinutes(500, wpm = 230))
    }
}
