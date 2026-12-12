package io.github.wordbar.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.wordbar.model.Accent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

enum class TtsAvailability {
    INITIALIZING,
    READY,
    MISSING_ENGLISH_VOICE,
    UNAVAILABLE,
}

interface SpeechEngine {
    val availability: StateFlow<TtsAvailability>
    fun speak(text: String, accent: Accent, duckAudio: Boolean, speechRate: Float = 0.92f)
    fun stop()
    fun release()
}

class AndroidSpeechEngine(
    context: Context,
) : SpeechEngine {

    private data class PendingSpeak(
        val text: String,
        val accent: Accent,
        val duckAudio: Boolean,
        val speechRate: Float,
    )

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val _availability = MutableStateFlow(TtsAvailability.INITIALIZING)
    override val availability: StateFlow<TtsAvailability> = _availability.asStateFlow()

    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var initialized = false
    @Volatile
    private var pendingSpeak: PendingSpeak? = null
    @Volatile
    private var currentFocusRequest: AudioFocusRequest? = null
    @Volatile
    private var activeUtteranceId: String? = null
    private val utteranceCounter = AtomicInteger(0)

    private fun buildAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val mainHandler = Handler(Looper.getMainLooper())

    @Synchronized
    private fun ensureInit() {
        if (tts != null) return
        _availability.value = TtsAvailability.INITIALIZING
        runCatching {
            // Some engines report failure inside the constructor. Defer until assignment
            // and ignore callbacks from an engine replaced by a retry.
            lateinit var created: TextToSpeech
            created = TextToSpeech(appContext) { status ->
                mainHandler.post {
                    synchronized(this) {
                        if (tts === created) onTtsInitialized(created, status)
                    }
                }
            }
            tts = created
        }.onFailure { failInit() }
    }

    private fun failInit() {
        initialized = false
        pendingSpeak = null
        val failed = tts
        tts = null
        runCatching { failed?.shutdown() }
        _availability.value = TtsAvailability.UNAVAILABLE
    }

    private fun onTtsInitialized(engine: TextToSpeech, status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            failInit()
            return
        }
        initialized = true
        runCatching { engine.setAudioAttributes(buildAudioAttributes()) }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                abandonFocusIfActive(utteranceId)
            }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                abandonFocusIfActive(utteranceId)
            }
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(utteranceId: String?) {
                abandonFocusIfActive(utteranceId)
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                abandonFocusIfActive(utteranceId)
            }
        })
        val hasEnglish = evaluateEnglishVoice(engine)
        val pending = pendingSpeak
        pendingSpeak = null
        if (pending != null && hasEnglish) {
            speakInternal(pending.text, pending.accent, pending.duckAudio, pending.speechRate)
        }
    }

    private fun englishLocale(engine: TextToSpeech, accent: Accent): Locale? {
        val locales = if (accent == Accent.UK) listOf(Locale.UK, Locale.US, Locale.ENGLISH)
            else listOf(Locale.US, Locale.UK, Locale.ENGLISH)
        return locales.firstOrNull { engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
    }

    private fun evaluateEnglishVoice(engine: TextToSpeech): Boolean {
        val hasEnglish = runCatching { englishLocale(engine, Accent.US) != null }.getOrElse {
            failInit()
            return false
        }
        _availability.value = if (hasEnglish) TtsAvailability.READY else TtsAvailability.MISSING_ENGLISH_VOICE
        return hasEnglish
    }

    @Synchronized
    fun recheckAvailability() {
        if (_availability.value == TtsAvailability.INITIALIZING && tts != null) return
        // The system may have installed voice data or switched the default engine.
        release()
        ensureInit()
    }

    @Synchronized
    override fun speak(text: String, accent: Accent, duckAudio: Boolean, speechRate: Float) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        ensureInit()
        if (tts == null) return
        if (!initialized) {
            pendingSpeak = PendingSpeak(cleaned, accent, duckAudio, speechRate)
            return
        }
        if (_availability.value != TtsAvailability.READY) return
        speakInternal(cleaned, accent, duckAudio, speechRate)
    }

    private fun speakInternal(text: String, accent: Accent, duckAudio: Boolean, speechRate: Float) {
        val engine = tts ?: return
        runCatching {
            val locale = englishLocale(engine, accent)
            if (locale == null || engine.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) {
                _availability.value = TtsAvailability.MISSING_ENGLISH_VOICE
                return
            }
            engine.setSpeechRate(speechRate.coerceIn(0.60f, 1.40f))
            val utteranceId = "wb_${utteranceCounter.incrementAndGet()}"
            activeUtteranceId = utteranceId
            if (duckAudio) {
                requestDuckFocus()
            }
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                _availability.value = TtsAvailability.UNAVAILABLE
                activeUtteranceId = null
                abandonFocus()
            }
        }.onFailure {
            _availability.value = TtsAvailability.UNAVAILABLE
            activeUtteranceId = null
            abandonFocus()
        }
    }

    private fun requestDuckFocus() {
        val am = audioManager ?: return
        synchronized(this) {
            currentFocusRequest?.let { runCatching { am.abandonAudioFocusRequest(it) } }
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(buildAudioAttributes())
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .build()
            currentFocusRequest = req
            am.requestAudioFocus(req)
        }
    }

    private fun abandonFocusIfActive(utteranceId: String?) {
        if (utteranceId != null && activeUtteranceId != utteranceId) return
        abandonFocus()
    }

    private fun abandonFocus() {
        synchronized(this) {
            val req = currentFocusRequest ?: return
            currentFocusRequest = null
            runCatching { audioManager?.abandonAudioFocusRequest(req) }
        }
    }

    @Synchronized
    override fun stop() {
        pendingSpeak = null
        activeUtteranceId = null
        runCatching { tts?.stop() }
        abandonFocus()
    }

    @Synchronized
    override fun release() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        initialized = false
    }
}
