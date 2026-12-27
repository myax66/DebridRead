package io.github.debridread.reader

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.core.content.FileProvider
import io.github.debridread.MainActivity
import io.github.debridread.domain.EbookFormat
import io.github.debridread.domain.FormatUtils
import java.io.File

/** Shares a local ebook file with any external reader installed on Android (KOReader, ReadEra, etc.). */
object ExternalReaderLauncher {
    fun openWithExternalReader(context: Context, filePath: String, format: EbookFormat): Boolean {
        val file = File(filePath)
        if (!file.exists()) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, FormatUtils.mimeTypeFor(format))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            @Suppress("DEPRECATION")
            val matches = context.packageManager.queryIntentActivities(viewIntent, PackageManager.MATCH_DEFAULT_ONLY)
            val externalMatches = matches.filter { it.activityInfo.packageName != context.packageName }
            if (externalMatches.isEmpty()) {
                Toast.makeText(
                    context,
                    "Aucune autre application de lecture externe installée.",
                    Toast.LENGTH_SHORT,
                ).show()
                return false
            }
            val chooser = Intent.createChooser(viewIntent, "Ouvrir le livre avec…").apply {
                putExtra(
                    Intent.EXTRA_EXCLUDE_COMPONENTS,
                    arrayOf(ComponentName(context, MainActivity::class.java)),
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
}
