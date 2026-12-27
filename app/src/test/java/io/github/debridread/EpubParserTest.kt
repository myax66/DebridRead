package io.github.debridread

import io.github.debridread.reader.EpubParser
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpubParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsesEpub3WithNavCoverAndSearch() {
        val epubFile = createSampleEpub(epub3 = true)
        EpubParser(epubFile).use { parser ->
            assertEquals("Les Misérables", parser.metadata.title)
            assertEquals("Victor Hugo", parser.metadata.author)
            assertEquals("fr", parser.metadata.language)
            assertEquals(2, parser.getChapterCount())
            assertEquals(2, parser.toc.size)
            assertEquals("Chapitre I - Jean Valjean", parser.toc[0].title)
            assertNotNull(parser.getCoverBytes())
            val hits = parser.searchInBook("chandelier")
            assertEquals(1, hits.size)
            assertEquals(0, hits[0].chapterIndex)
        }
    }

    @Test
    fun parsesEpub2WithNcx() {
        val epubFile = createSampleEpub(epub3 = false)
        EpubParser(epubFile).use { parser ->
            assertEquals("Germinal", parser.metadata.title)
            assertEquals("Émile Zola", parser.metadata.author)
            assertEquals(2, parser.toc.size)
            assertEquals("Première partie", parser.toc[0].title)
        }
    }

    @Test
    fun rejectsZipSlipPaths() {
        assertNull(EpubParser.normalizePath("../../etc/passwd"))
        assertNull(EpubParser.resolvePath("OEBPS/", "../../secret.txt"))
        assertEquals("OEBPS/images/cover.png", EpubParser.resolvePath("OEBPS/text/", "../images/cover.png"))
    }

    private fun createSampleEpub(epub3: Boolean): File {
        val file = tempFolder.newFile(if (epub3) "sample3.epub" else "sample2.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            fun add(path: String, content: ByteArray) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content)
                zip.closeEntry()
            }
            add("mimetype", "application/epub+zip".toByteArray())
            add(
                "META-INF/container.xml",
                """
                <?xml version="1.0"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>
                """.trimIndent().toByteArray(),
            )
            if (epub3) {
                add(
                    "OEBPS/content.opf",
                    """
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Les Misérables</dc:title>
                        <dc:creator>Victor Hugo</dc:creator>
                        <dc:language>fr</dc:language>
                      </metadata>
                      <manifest>
                        <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                        <item id="cover-img" href="images/cover.jpg" media-type="image/jpeg" properties="cover-image"/>
                        <item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine>
                        <itemref idref="ch1"/>
                        <itemref idref="ch2"/>
                      </spine>
                    </package>
                    """.trimIndent().toByteArray(),
                )
                add(
                    "OEBPS/nav.xhtml",
                    """
                    <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                      <body>
                        <nav epub:type="toc"><ol>
                          <li><a href="text/ch1.xhtml">Chapitre I - Jean Valjean</a></li>
                          <li><a href="text/ch2.xhtml">Chapitre II - Cosette</a></li>
                        </ol></nav>
                      </body>
                    </html>
                    """.trimIndent().toByteArray(),
                )
            } else {
                add(
                    "OEBPS/content.opf",
                    """
                    <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>Germinal</dc:title>
                        <dc:creator>Émile Zola</dc:creator>
                        <dc:language>fr</dc:language>
                        <meta name="cover" content="cover-img"/>
                      </metadata>
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="cover-img" href="images/cover.jpg" media-type="image/jpeg"/>
                        <item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="ch1"/>
                        <itemref idref="ch2"/>
                      </spine>
                    </package>
                    """.trimIndent().toByteArray(),
                )
                add(
                    "OEBPS/toc.ncx",
                    """
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                      <navMap>
                        <navPoint id="n1" playOrder="1"><navLabel><text>Première partie</text></navLabel><content src="text/ch1.xhtml"/></navPoint>
                        <navPoint id="n2" playOrder="2"><navLabel><text>Deuxième partie</text></navLabel><content src="text/ch2.xhtml"/></navPoint>
                      </navMap>
                    </ncx>
                    """.trimIndent().toByteArray(),
                )
            }
            add("OEBPS/images/cover.jpg", byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
            add("OEBPS/text/ch1.xhtml", "<html><body><p>Monseigneur lui donna les chandeliers d'argent.</p></body></html>".toByteArray())
            add("OEBPS/text/ch2.xhtml", "<html><body><p>La nuit était froide et calme.</p></body></html>".toByteArray())
        }
        assertTrue(file.exists())
        return file
    }
}
