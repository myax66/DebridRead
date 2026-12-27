package io.github.debridread

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.debridread.ui.DebridReadApp

class MainActivity : ComponentActivity() {
    private var incomingUri by mutableStateOf<String?>(null)

    /** Optional hook registered by ReaderScreen to turn pages with volume keys. */
    var volumeKeyHandler: ((isVolumeUp: Boolean) -> Boolean)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        incomingUri = extractEbookUri(intent)
        setContent {
            DebridReadApp(
                incomingUri = incomingUri,
                onIncomingUriConsumed = { incomingUri = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingUri = extractEbookUri(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val handler = volumeKeyHandler
        if (handler != null && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (handler(keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun extractEbookUri(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        if (uri.scheme.equals("content", ignoreCase = true) && uri.authority == "$packageName.fileprovider") {
            return null
        }
        return uri.toString()
    }
}
