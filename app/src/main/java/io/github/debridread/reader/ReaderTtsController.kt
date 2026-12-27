package io.github.debridread.reader

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Pure Kotlin sentence splitter used by native Text-to-Speech. */
object TtsTextSplitter {
    private val whitespaceRegex = Regex("\\s+")
    private val boundaryRegex = Regex("(?<=[.!?;…])\\s+")

    fun splitSentences(rawText: String, maxChunkChars: Int = 360): List<String> {
        val cleaned = rawText.replace("\r\n", "\n").replace("\r", "\n").trim()
        if (cleaned.isBlank()) return emptyList()
        val rawParts = cleaned
            .split('\n')
            .flatMap { para ->
                val trimmed = para.trim()
                if (trimmed.isEmpty()) emptyList()
                else boundaryRegex.split(trimmed).map { it.replace(whitespaceRegex, " ").trim() }
            }
            .filter { it.isNotBlank() }

        val result = mutableListOf<String>()
        for (part in rawParts) {
            if (part.length > maxChunkChars) {
                var start = 0
                while (start < part.length) {
                    val tentativeEnd = (start + maxChunkChars).coerceAtMost(part.length)
                    val end = if (tentativeEnd < part.length) {
                        val sp = part.lastIndexOf(' ', tentativeEnd)
                        if (sp > start + 80) sp else tentativeEnd
                    } else tentativeEnd
                    val slice = part.substring(start, end).trim()
                    if (slice.isNotEmpty()) result += slice
                    start = end
                }
            } else {
                result += part
            }
        }
        return result
    }

    fun estimateMinutes(wordCount: Int, wpm: Int = 230): Int {
        if (wordCount <= 0) return 0
        return ((wordCount + wpm - 1) / wpm).coerceAtLeast(1)
    }

    fun countWords(text: String): Int =
        if (text.isBlank()) 0 else text.trim().split(whitespaceRegex).count { it.isNotBlank() }
}

data class TtsState(
    val active: Boolean = false,
    val playing: Boolean = false,
    val sentenceIndex: Int = 0,
    val totalSentences: Int = 0,
    val currentText: String = "",
    val speed: Float = 1.0f,
    val error: String? = null,
)

/** Native offline Android Text-to-Speech controller (inspired by Koodo Reader TTS). */
class ReaderTtsController(
    context: Context,
    private val onChapterComplete: () -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready = false
    private var sentences: List<String> = emptyList()
    private var pendingStart = false
    private var currentLanguageTag = "fr"

    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()

    private fun ensureEngine(onReady: () -> Unit) {
        if (tts != null && ready) {
            onReady()
            return
        }
        if (tts != null) {
            pendingStart = true
            return
        }
        pendingStart = true
        tts = TextToSpeech(appContext) { status ->
            mainHandler.post {
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            mainHandler.post { handleUtteranceDone() }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post {
                                _state.update { it.copy(playing = false, error = "Erreur de synthèse vocale.") }
                            }
                        }
                    })
                    if (pendingStart) {
                        pendingStart = false
                        onReady()
                    }
                } else {
                    ready = false
                    _state.update {
                        it.copy(active = false, playing = false, error = "Synthèse vocale indisponible sur cet appareil.")
                    }
                }
            }
        }
    }

    fun start(
        chapterSentences: List<String>,
        startIndex: Int = 0,
        languageTag: String = "fr",
        speed: Float = _state.value.speed,
    ) {
        if (chapterSentences.isEmpty()) {
            _state.update { it.copy(active = false, playing = false, error = "Aucun texte à lire dans ce chapitre.") }
            return
        }
        sentences = chapterSentences
        currentLanguageTag = languageTag
        val idx = startIndex.coerceIn(0, chapterSentences.lastIndex)
        _state.update {
            it.copy(
                active = true,
                playing = true,
                sentenceIndex = idx,
                totalSentences = chapterSentences.size,
                currentText = chapterSentences[idx],
                speed = speed.coerceIn(0.6f, 2.2f),
                error = null,
            )
        }
        ensureEngine {
            applyLanguage(currentLanguageTag)
            tts?.setSpeechRate(_state.value.speed)
            speakCurrent()
        }
    }

    fun togglePlayPause() {
        val current = _state.value
        if (!current.active) return
        if (current.playing) {
            tts?.stop()
            _state.update { it.copy(playing = false) }
        } else {
            _state.update { it.copy(playing = true, error = null) }
            speakCurrent()
        }
    }

    fun nextSentence() {
        val s = _state.value
        if (!s.active || sentences.isEmpty()) return
        if (s.sentenceIndex < sentences.lastIndex) {
            val next = s.sentenceIndex + 1
            _state.update { it.copy(sentenceIndex = next, currentText = sentences[next]) }
            if (s.playing) speakCurrent()
        } else {
            onChapterComplete()
        }
    }

    fun prevSentence() {
        val s = _state.value
        if (!s.active || sentences.isEmpty()) return
        val prev = (s.sentenceIndex - 1).coerceAtLeast(0)
        _state.update { it.copy(sentenceIndex = prev, currentText = sentences[prev]) }
        if (s.playing) speakCurrent()
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.6f, 2.2f)
        _state.update { it.copy(speed = clamped) }
        tts?.setSpeechRate(clamped)
        if (_state.value.playing) speakCurrent()
    }

    fun stop() {
        pendingStart = false
        tts?.stop()
        sentences = emptyList()
        _state.update { TtsState(speed = it.speed) }
    }

    fun release() {
        pendingStart = false
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }

    private fun applyLanguage(tag: String) {
        val locale = when (tag.lowercase(Locale.ROOT).take(2)) {
            "en" -> Locale.ENGLISH
            "de" -> Locale.GERMAN
            "es" -> Locale("es", "ES")
            "it" -> Locale.ITALIAN
            else -> Locale.FRENCH
        }
        val res = tts?.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale.getDefault())
        }
    }

    private fun speakCurrent() {
        val s = _state.value
        val engine = tts ?: return
        if (!ready || !s.active || !s.playing || s.sentenceIndex !in sentences.indices) return
        val text = sentences[s.sentenceIndex]
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dr-tts-${s.sentenceIndex}")
    }

    private fun handleUtteranceDone() {
        val s = _state.value
        if (!s.active || !s.playing) return
        if (s.sentenceIndex < sentences.lastIndex) {
            val next = s.sentenceIndex + 1
            _state.update { it.copy(sentenceIndex = next, currentText = sentences[next]) }
            speakCurrent()
        } else {
            onChapterComplete()
        }
    }
}
