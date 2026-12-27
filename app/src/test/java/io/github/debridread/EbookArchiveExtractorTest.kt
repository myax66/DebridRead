package io.github.debridread

import io.github.debridread.reader.EbookArchiveExtractor
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EbookArchiveExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extractsOnlySupportedEbooks() {
        val zipFile = tempFolder.newFile("books.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("folder/roman1.epub")); zip.write("epubdata".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("readme.nfo")); zip.write("ignore".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("guide.pdf")); zip.write("pdfdata".toByteArray()); zip.closeEntry()
        }
        val dest = tempFolder.newFolder("out")
        val extracted = EbookArchiveExtractor.extractEbooks(zipFile, dest)
        assertEquals(2, extracted.size)
        assertTrue(extracted.any { it.name == "guide.pdf" })
        assertTrue(extracted.any { it.name == "roman1.epub" })
    }

    @Test
    fun rejectsZipSlipEntry() {
        val zipFile = tempFolder.newFile("evil.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.epub"))
            zip.write("boom".toByteArray())
            zip.closeEntry()
        }
        val dest = tempFolder.newFolder("out_evil")
        try {
            EbookArchiveExtractor.extractEbooks(zipFile, dest)
            fail("Expected SecurityException for Zip-Slip path")
        } catch (_: SecurityException) {
            // Expected
        }
    }
}
