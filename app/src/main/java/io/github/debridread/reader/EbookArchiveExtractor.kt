package io.github.debridread.reader

import io.github.debridread.domain.FormatUtils
import java.io.File
import java.util.zip.ZipFile

/** Extracts supported ebook files from ZIP archives with Zip-Slip protection and expansion cap. */
object EbookArchiveExtractor {
    private const val MAX_EXPANDED_BYTES = 250L * 1024 * 1024
    private const val MAX_ENTRIES = 100

    fun extractEbooks(zipFile: File, destinationDir: File): List<File> {
        destinationDir.mkdirs()
        val canonicalDest = destinationDir.canonicalPath + File.separator
        val extracted = mutableListOf<File>()
        var totalExpanded = 0L

        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            var count = 0
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val entryName = entry.name
                // Strict Zip-Slip prevention on raw entry path before flattening
                val rawCheck = File(destinationDir, entryName)
                if (!rawCheck.canonicalPath.startsWith(canonicalDest)) {
                    throw SecurityException("Chemin d'archive non sécurisé : $entryName")
                }
                val baseName = File(entryName).name
                if (!FormatUtils.isSupportedEbook(baseName)) continue
                count++
                check(count <= MAX_ENTRIES) { "Trop de fichiers dans l'archive." }

                val safeName = FormatUtils.safeFilename(baseName, FormatUtils.extensionOf(baseName))
                var target = File(destinationDir, safeName)
                var suffix = 1
                while (target.exists()) {
                    val stem = safeName.substringBeforeLast('.')
                    val ext = safeName.substringAfterLast('.')
                    target = File(destinationDir, "${stem}_$suffix.$ext")
                    suffix++
                }
                check(target.canonicalPath.startsWith(canonicalDest)) { "Chemin de destination invalide." }

                try {
                    zip.getInputStream(entry).use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                totalExpanded += read
                                check(totalExpanded <= MAX_EXPANDED_BYTES) {
                                    "L'archive décompressée dépasse la limite de 250 Mo."
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    extracted += target
                } catch (e: Exception) {
                    target.delete()
                    throw e
                }
            }
        }
        return extracted.sortedWith { a, b -> FormatUtils.naturalCompare(a.name, b.name) }
    }
}
