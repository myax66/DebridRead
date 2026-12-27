package io.github.debridread.network

import android.content.Context
import io.github.debridread.domain.EbookFilePart
import io.github.debridread.domain.FormatUtils
import io.github.debridread.domain.OpeningProgress
import io.github.debridread.domain.OpeningStage
import io.github.debridread.reader.EbookArchiveExtractor
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Streams ebook downloads (direct or AllDebrid-unlocked) and extracts ZIP archives if needed. */
class DownloadManager(private val context: Context) {

    private val downloadRoot: File get() = File(context.cacheDir, "downloads").apply { mkdirs() }

    suspend fun downloadAndExtract(
        part: EbookFilePart,
        onProgress: (OpeningProgress) -> Unit = {},
    ): List<File> = withContext(Dispatchers.IO) {
        val tempDir = File(downloadRoot, UUID.randomUUID().toString()).apply { mkdirs() }
        val targetName = FormatUtils.safeFilename(part.filename, part.format.extension)
        val tempFile = File(tempDir, targetName)
        onProgress(OpeningProgress(OpeningStage.Downloading, bytesDownloaded = 0L, bytesTotal = part.sizeBytes))
        try {
            DirectHttp.downloadToFile(
                url = part.downloadUrl,
                target = tempFile,
                onProgress = { got, total ->
                    onProgress(OpeningProgress(OpeningStage.Downloading, bytesDownloaded = got, bytesTotal = total))
                },
            )
            if (part.isArchive || FormatUtils.isSupportedArchive(tempFile.name)) {
                onProgress(OpeningProgress(OpeningStage.Extracting))
                val outDir = File(tempDir, "extracted")
                val extracted = EbookArchiveExtractor.extractEbooks(tempFile, outDir)
                tempFile.delete()
                if (extracted.isEmpty()) {
                    throw DirectFailure("Archive", "INVALID_RESPONSE")
                }
                extracted
            } else {
                listOf(tempFile)
            }
        } catch (e: Exception) {
            tempDir.deleteRecursively()
            throw e
        }
    }
}
