package io.github.debridread

import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.ReleaseName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseNameTest {

    @Test
    fun parsesFrenchAuthorTitleEpub() {
        val parsed = ReleaseName.parse("Victor Hugo - Les Misérables [EPUB] [FR] (1862)")
        assertEquals("Les Misérables", parsed.title)
        assertEquals("Victor Hugo", parsed.author)
        assertEquals(EbookFormat.EPUB, parsed.format)
        assertEquals("fr", parsed.language)
    }

    @Test
    fun parsesDottedSceneRelease() {
        val parsed = ReleaseName.parse("Frank.Herbert.-.Dune.French.RETAIL.EPUB.epub")
        assertEquals("Dune", parsed.title)
        assertEquals("Frank Herbert", parsed.author)
        assertEquals(EbookFormat.EPUB, parsed.format)
        assertEquals("fr", parsed.language)
    }

    @Test
    fun parsesEnglishPdfAndTome() {
        val parsed = ReleaseName.parse("The Lord of the Rings Tome 2 (English) [PDF] 15.2MB")
        assertEquals(EbookFormat.PDF, parsed.format)
        assertEquals("en", parsed.language)
        assertEquals("2", parsed.seriesIndex)
    }

    @Test
    fun respectsDeclaredLanguageAndFormat() {
        val parsed = ReleaseName.parse("Fondation", declaredFormat = "txt", declaredLanguage = "fr")
        assertEquals("Fondation", parsed.title)
        assertNull(parsed.author)
        assertEquals(EbookFormat.TXT, parsed.format)
        assertEquals("fr", parsed.language)
    }

    @Test
    fun parsesTitleByAuthorPattern() {
        val parsed = ReleaseName.parse("Le Petit Prince par Antoine de Saint-Exupéry [EPUB]")
        assertEquals("Le Petit Prince", parsed.title)
        assertEquals("Antoine de Saint-Exupéry", parsed.author)
        assertEquals(EbookFormat.EPUB, parsed.format)
    }
}
