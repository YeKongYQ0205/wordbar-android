package io.github.wordbar.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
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

    private fun ensureInit() {
        if (tts != null) return
        synchronized(this) {
            if (tts != null) return
            runCatching {
                val holder = arrayOfNulls<TextToSpeech>(1)
                var syncInitStatus: Int? = null
                val created = TextToSpeech(appContext) { status ->
                    val engine = holder[0] ?: tts
                    if (engine != null) {
                        onTtsInitialized(engine, status)
                    } else {
                        syncInitStatus = status
                    }
                }
                holder[0] = created
                tts = created
                syncInitStatus?.let { status ->
                    onTtsInitialized(created, status)
                }
            }.onFailure {
                _availability.value = TtsAvailability.UNAVAILABLE
            }
        }
    }

    private fun onTtsInitialized(engine: TextToSpeech, status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            _availability.value = TtsAvailability.UNAVAILABLE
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

    private fun evaluateEnglishVoice(engine: TextToSpeech): Boolean {
        val usAvail = engine.isLanguageAvailable(Locale.US)
        val ukAvail = engine.isLanguageAvailable(Locale.UK)
        val hasEnglish = usAvail >= TextToSpeech.LANG_AVAILABLE || ukAvail >= TextToSpeech.LANG_AVAILABLE
        _availability.value = if (hasEnglish) {
            TtsAvailability.READY
        } else {
            TtsAvailability.MISSING_ENGLISH_VOICE
        }
        return hasEnglish
    }

    fun warmUp() {
        ensureInit()
    }

    fun recheckAvailability() {
        val engine = tts
        if (engine != null && initialized) {
            runCatching { evaluateEnglishVoice(engine) }
        } else {
            ensureInit()
        }
    }

    override fun speak(text: String, accent: Accent, duckAudio: Boolean, speechRate: Float) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        ensureInit()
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
            val targetLocale = if (accent == Accent.UK) Locale.UK else Locale.US
            val fallbackLocale = if (accent == Accent.UK) Locale.US else Locale.UK
            val locale = when {
                engine.isLanguageAvailable(targetLocale) >= TextToSpeech.LANG_AVAILABLE -> targetLocale
                engine.isLanguageAvailable(fallbackLocale) >= TextToSpeech.LANG_AVAILABLE -> fallbackLocale
                else -> Locale.ENGLISH
            }
            engine.language = locale
            engine.setSpeechRate(speechRate.coerceIn(0.60f, 1.40f))
            val utteranceId = "wb_${utteranceCounter.incrementAndGet()}"
            activeUtteranceId = utteranceId
            if (duckAudio) {
                requestDuckFocus()
            }
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                activeUtteranceId = null
                abandonFocus()
            }
        }.onFailure {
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

    override fun stop() {
        activeUtteranceId = null
        runCatching { tts?.stop() }
        abandonFocus()
    }

    override fun release() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        initialized = false
    }
}
