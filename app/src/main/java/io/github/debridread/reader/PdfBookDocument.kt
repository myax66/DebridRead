package io.github.debridread.reader

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.Closeable
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Thread-safe Android PdfRenderer wrapper with LRU bitmap cache and cover extraction. */
class PdfBookDocument(val file: File) : Closeable {
    private val mutex = Mutex()
    private val descriptor: ParcelFileDescriptor =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = PdfRenderer(descriptor)

    val pageCount: Int get() = renderer.pageCount

    private val cache = object : LruCache<Int, Bitmap>(32 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    suspend fun renderPage(index: Int, targetWidthPx: Int = 1080): Bitmap? = withContext(Dispatchers.IO) {
        if (index !in 0 until pageCount) return@withContext null
        cache.get(index)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        mutex.withLock {
            cache.get(index)?.takeIf { !it.isRecycled }?.let { return@withLock it }
            renderer.openPage(index).use { page ->
                val scale = (targetWidthPx.toFloat() / max(1, page.width)).coerceIn(0.5f, 3.0f)
                val w = ceil(page.width * scale).toInt().coerceIn(1, 2400)
                val h = ceil(page.height * scale).toInt().coerceIn(1, 3600)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put(index, bitmap)
                bitmap
            }
        }
    }

    override fun close() {
        runCatching { cache.evictAll() }
        runCatching { renderer.close() }
        runCatching { descriptor.close() }
    }

    companion object {
        fun extractCoverBitmap(file: File, maxWidthPx: Int = 520): Bitmap? {
            return runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { r ->
                        if (r.pageCount <= 0) return null
                        r.openPage(0).use { page ->
                            val scale = (maxWidthPx.toFloat() / max(1, page.width)).coerceIn(0.3f, 2.0f)
                            val w = ceil(page.width * scale).toInt().coerceAtLeast(1)
                            val h = ceil(page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        }
                    }
                }
            }.getOrNull()
        }
    }
}
