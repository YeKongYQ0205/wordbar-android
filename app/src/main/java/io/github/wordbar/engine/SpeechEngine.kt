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
    fun speak(text: String, accent: Accent, duckAudio: Boolean)
    fun stop()
    fun release()
}

class AndroidSpeechEngine(
    context: Context,
) : SpeechEngine {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val _availability = MutableStateFlow(TtsAvailability.INITIALIZING)
    override val availability: StateFlow<TtsAvailability> = _availability.asStateFlow()

    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var initialized = false
    @Volatile
    private var pendingSpeak: Triple<String, Accent, Boolean>? = null
    @Volatile
    private var currentFocusRequest: AudioFocusRequest? = null
    private val utteranceCounter = AtomicInteger(0)

    private fun ensureInit() {
        if (tts != null) return
        synchronized(this) {
            if (tts != null) return
            runCatching {
                tts = TextToSpeech(appContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        initialized = true
                        val engine = tts
                        engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) {
                                abandonFocus()
                            }
                            @Suppress("OVERRIDE_DEPRECATION")
                            override fun onError(utteranceId: String?) {
                                abandonFocus()
                            }
                            override fun onError(utteranceId: String?, errorCode: Int) {
                                abandonFocus()
                            }
                        })
                        val usAvail = engine?.isLanguageAvailable(Locale.US) ?: TextToSpeech.LANG_NOT_SUPPORTED
                        val ukAvail = engine?.isLanguageAvailable(Locale.UK) ?: TextToSpeech.LANG_NOT_SUPPORTED
                        val hasEnglish = usAvail >= TextToSpeech.LANG_AVAILABLE || ukAvail >= TextToSpeech.LANG_AVAILABLE
                        _availability.value = if (hasEnglish) {
                            TtsAvailability.READY
                        } else {
                            TtsAvailability.MISSING_ENGLISH_VOICE
                        }
                        val pending = pendingSpeak
                        pendingSpeak = null
                        if (pending != null && hasEnglish) {
                            speakInternal(pending.first, pending.second, pending.third)
                        }
                    } else {
                        _availability.value = TtsAvailability.UNAVAILABLE
                    }
                }
            }.onFailure {
                _availability.value = TtsAvailability.UNAVAILABLE
            }
        }
    }

    fun warmUp() {
        ensureInit()
    }

    override fun speak(text: String, accent: Accent, duckAudio: Boolean) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        ensureInit()
        if (!initialized) {
            pendingSpeak = Triple(cleaned, accent, duckAudio)
            return
        }
        if (_availability.value != TtsAvailability.READY) return
        speakInternal(cleaned, accent, duckAudio)
    }

    private fun speakInternal(text: String, accent: Accent, duckAudio: Boolean) {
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
            engine.setSpeechRate(0.92f)
            if (duckAudio) {
                requestDuckFocus()
            }
            val utteranceId = "wb_${utteranceCounter.incrementAndGet()}"
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }
    }

    private fun requestDuckFocus() {
        val am = audioManager ?: return
        abandonFocus()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .build()
        currentFocusRequest = req
        am.requestAudioFocus(req)
    }

    private fun abandonFocus() {
        val req = currentFocusRequest ?: return
        currentFocusRequest = null
        runCatching { audioManager?.abandonAudioFocusRequest(req) }
    }

    override fun stop() {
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
