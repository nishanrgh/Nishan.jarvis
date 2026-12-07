package com.example.data.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.OrbGestureAction
import com.example.data.model.OrbGesturePreferences
import com.example.data.model.VoiceLanguageMode
import com.example.service.JarvisRuntimeBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

private const val TAG = "JarvisVoice"
private val Context.jarvisDataStore by preferencesDataStore(name = "jarvis_voice_prefs")
private val KEY_LANGUAGE_MODE_SHARED = stringPreferencesKey("voice_language_mode")

suspend fun persistVoiceLanguagePreference(context: Context, mode: VoiceLanguageMode) {
    context.applicationContext.jarvisDataStore.edit { prefs ->
        prefs[KEY_LANGUAGE_MODE_SHARED] = mode.name
    }
}

data class VoiceSettings(
    val pitch: Float = 0.96f,
    val speechRate: Float = 1.15f,
    val autoSpeakReplies: Boolean = true,
    val continuousListening: Boolean = true,
    val wakeWordEnabled: Boolean = true,
    val isMuted: Boolean = false,
    val languageMode: VoiceLanguageMode = VoiceLanguageMode.AUTO,
    val orbGestures: OrbGesturePreferences = OrbGesturePreferences()
)

class JarvisVoiceEngine(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val directRecorder = DirectAudioRecorder(appContext)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitializing = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var listenStartJob: Job? = null

    private var currentPitch = 0.96f
    private var currentRate = 1.15f
    private var currentLanguageMode = VoiceLanguageMode.AUTO
    private var activeTtsLangTag: String = ""
    private var preferDirectMicFallback = false
    private var isRecordingDirectAudio = false

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _micAmplitude = MutableStateFlow(0f)
    val micAmplitude: StateFlow<Float> = _micAmplitude.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    private var currentIsMuted = false

    val voiceSettingsFlow: Flow<VoiceSettings> = appContext.jarvisDataStore.data.map { prefs ->
        VoiceSettings(
            pitch = prefs[KEY_PITCH] ?: 0.96f,
            speechRate = prefs[KEY_RATE] ?: 1.15f,
            autoSpeakReplies = prefs[KEY_AUTO_SPEAK] ?: true,
            continuousListening = prefs[KEY_CONTINUOUS] ?: true,
            wakeWordEnabled = prefs[KEY_WAKE_WORD] ?: true,
            isMuted = prefs[KEY_MUTED] ?: false,
            languageMode = VoiceLanguageMode.fromRaw(prefs[KEY_LANGUAGE_MODE]),
            orbGestures = OrbGesturePreferences(
                tapAction = OrbGestureAction.fromRaw(prefs[KEY_ORB_TAP], OrbGestureAction.OPEN_ASSISTANT),
                doubleTapAction = OrbGestureAction.fromRaw(prefs[KEY_ORB_DOUBLE_TAP], OrbGestureAction.WAKE_VOICE),
                swipeAction = OrbGestureAction.fromRaw(prefs[KEY_ORB_SWIPE], OrbGestureAction.WATCH_SCREEN)
            )
        )
    }

    private var onFinalTranscriptCallback: ((String) -> Unit)? = null
    private var onRawAudioCallback: ((ByteArray) -> Unit)? = null
    private var onSpeechFinishedCallback: (() -> Unit)? = null
    private var pendingSpeechAfterInit: Pair<String, (() -> Unit)?>? = null
    private var activeUtteranceIds = linkedSetOf<String>()
    private var finalUtteranceId: String? = null
    private var hasQueuedStreamChunk = false
    private var lastMicReleaseMs: Long = 0L
    private var pendingSpeakDelayJob: Job? = null

    init {
        initTts()
        scope.launch {
            voiceSettingsFlow.collect { settings ->
                currentPitch = settings.pitch
                currentRate = settings.speechRate
                currentLanguageMode = settings.languageMode
                currentIsMuted = settings.isMuted
                JarvisRuntimeBus.setVoiceLanguageMode(settings.languageMode)
                JarvisRuntimeBus.setWakeWordEnabled(settings.wakeWordEnabled)
                JarvisRuntimeBus.setMuted(settings.isMuted)
                JarvisRuntimeBus.setOrbGesturePrefs(settings.orbGestures)
                if (settings.isMuted) {
                    stopSpeaking()
                }
                tts?.setPitch(currentPitch)
                tts?.setSpeechRate(currentRate)
            }
        }
    }

    private fun initTts() {
        if (ttsInitializing) return
        ttsInitializing = true
        try {
            tts = TextToSpeech(appContext) { status ->
                ttsInitializing = false
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    val engine = tts ?: return@TextToSpeech
                    engine.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    applyDefaultEnglishOrFallbackLocale(engine)
                    engine.setPitch(currentPitch)
                    engine.setSpeechRate(currentRate)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            scope.launch {
                                utteranceId?.let { activeUtteranceIds.remove(it) }
                                if (utteranceId != null && utteranceId == finalUtteranceId) {
                                    finalUtteranceId = null
                                    _isSpeaking.value = false
                                    val cb = onSpeechFinishedCallback
                                    onSpeechFinishedCallback = null
                                    cb?.invoke()
                                } else if (activeUtteranceIds.isEmpty()) {
                                    _isSpeaking.value = false
                                }
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            handleUtteranceError(utteranceId)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            Log.w(TAG, "TTS utterance error code=$errorCode id=$utteranceId")
                            handleUtteranceError(utteranceId)
                        }
                    })
                    val queued = pendingSpeechAfterInit
                    pendingSpeechAfterInit = null
                    if (queued != null) {
                        scope.launch { speak(queued.first, queued.second) }
                    }
                } else {
                    ttsReady = false
                    Log.w(TAG, "TextToSpeech init failed with status $status")
                    val queued = pendingSpeechAfterInit
                    pendingSpeechAfterInit = null
                    queued?.second?.invoke()
                }
            }
        } catch (e: Exception) {
            ttsInitializing = false
            ttsReady = false
            Log.e(TAG, "TextToSpeech initialization error", e)
        }
    }

    private fun handleUtteranceError(utteranceId: String?) {
        scope.launch {
            utteranceId?.let { activeUtteranceIds.remove(it) }
            if (utteranceId != null && utteranceId == finalUtteranceId) {
                finalUtteranceId = null
                _isSpeaking.value = false
                val cb = onSpeechFinishedCallback
                onSpeechFinishedCallback = null
                cb?.invoke()
            } else if (activeUtteranceIds.isEmpty()) {
                _isSpeaking.value = false
            }
        }
    }

    private fun applyDefaultEnglishOrFallbackLocale(engine: TextToSpeech) {
        val usRes = engine.setLanguage(Locale.US)
        if (usRes != TextToSpeech.LANG_MISSING_DATA && usRes != TextToSpeech.LANG_NOT_SUPPORTED) {
            activeTtsLangTag = "en-US"
            return
        }
        val ukRes = engine.setLanguage(Locale.UK)
        if (ukRes != TextToSpeech.LANG_MISSING_DATA && ukRes != TextToSpeech.LANG_NOT_SUPPORTED) {
            activeTtsLangTag = "en-GB"
            return
        }
        engine.setLanguage(Locale.getDefault())
        activeTtsLangTag = Locale.getDefault().toLanguageTag()
    }

    private fun applyTtsLocaleForText(text: String) {
        val engine = tts ?: return
        val hasHindiScript = text.any { it in '\u0900'..'\u097F' }
        val wantHindi = currentLanguageMode == VoiceLanguageMode.HINDI ||
            (currentLanguageMode == VoiceLanguageMode.AUTO && hasHindiScript)
        val desiredTag = if (wantHindi) "hi-IN" else "en"
        if ((wantHindi && activeTtsLangTag.startsWith("hi")) || (!wantHindi && activeTtsLangTag.startsWith("en"))) {
            return
        }

        if (wantHindi) {
            val hiRes = engine.setLanguage(Locale.forLanguageTag("hi-IN"))
            if (hiRes != TextToSpeech.LANG_MISSING_DATA && hiRes != TextToSpeech.LANG_NOT_SUPPORTED) {
                activeTtsLangTag = "hi-IN"
                return
            }
            val hiOnlyRes = engine.setLanguage(Locale.forLanguageTag("hi"))
            if (hiOnlyRes != TextToSpeech.LANG_MISSING_DATA && hiOnlyRes != TextToSpeech.LANG_NOT_SUPPORTED) {
                activeTtsLangTag = "hi"
                return
            }
        }
        applyDefaultEnglishOrFallbackLocale(engine)
    }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        val clean = sanitizeForSpeech(text)
        if (clean.isEmpty() || currentIsMuted || JarvisRuntimeBus.isMuted.value) {
            onDone?.invoke()
            return
        }
        pendingSpeakDelayJob?.cancel()
        val elapsedSinceMic = System.currentTimeMillis() - lastMicReleaseMs
        if (elapsedSinceMic in 0L..120L) {
            pendingSpeakDelayJob = scope.launch {
                delay(130L - elapsedSinceMic)
                speakInternalNow(clean, onDone)
            }
            return
        }
        speakInternalNow(clean, onDone)
    }

    private fun speakInternalNow(clean: String, onDone: (() -> Unit)?) {
        onSpeechFinishedCallback = onDone
        if (tts == null) {
            pendingSpeechAfterInit = clean to onDone
            initTts()
            return
        }
        if (!ttsReady) {
            pendingSpeechAfterInit = clean to onDone
            return
        }
        pendingSpeechAfterInit = null
        hasQueuedStreamChunk = false
        activeUtteranceIds.clear()
        applyTtsLocaleForText(clean)
        tts?.setPitch(currentPitch)
        tts?.setSpeechRate(currentRate)
        val utteranceId = UUID.randomUUID().toString()
        finalUtteranceId = utteranceId
        activeUtteranceIds.add(utteranceId)
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        val result = tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId) ?: TextToSpeech.ERROR
        if (result == TextToSpeech.ERROR) {
            activeUtteranceIds.remove(utteranceId)
            finalUtteranceId = null
            _isSpeaking.value = false
            val cb = onSpeechFinishedCallback
            onSpeechFinishedCallback = null
            cb?.invoke()
        }
    }

    fun startStreamingSpeech() {
        hasQueuedStreamChunk = false
        activeUtteranceIds.clear()
        finalUtteranceId = null
        onSpeechFinishedCallback = null
        pendingSpeechAfterInit = null
        tts?.stop()
    }

    fun enqueueStreamingSentence(sentence: String) {
        val clean = sanitizeForSpeech(sentence)
        if (clean.isEmpty() || currentIsMuted || JarvisRuntimeBus.isMuted.value) return
        if (tts == null) initTts()
        if (!ttsReady || tts == null) {
            val prev = pendingSpeechAfterInit?.first.orEmpty()
            pendingSpeechAfterInit = listOf(prev, clean).filter { it.isNotBlank() }.joinToString(" ") to onSpeechFinishedCallback
            return
        }
        applyTtsLocaleForText(clean)
        tts?.setPitch(currentPitch)
        tts?.setSpeechRate(currentRate)
        val utteranceId = UUID.randomUUID().toString()
        activeUtteranceIds.add(utteranceId)
        val queueMode = if (!hasQueuedStreamChunk) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        hasQueuedStreamChunk = true
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        val result = tts?.speak(clean, queueMode, params, utteranceId) ?: TextToSpeech.ERROR
        if (result == TextToSpeech.ERROR) {
            activeUtteranceIds.remove(utteranceId)
        }
    }

    fun finishStreamingSpeech(remainingTail: String, onDone: (() -> Unit)? = null) {
        if (currentIsMuted || JarvisRuntimeBus.isMuted.value) {
            onDone?.invoke()
            return
        }
        val cleanTail = sanitizeForSpeech(remainingTail)
        if (tts == null) initTts()
        if (!ttsReady || tts == null) {
            if (cleanTail.isNotEmpty() || pendingSpeechAfterInit != null) {
                val prev = pendingSpeechAfterInit?.first.orEmpty()
                val combined = listOf(prev, cleanTail).filter { it.isNotBlank() }.joinToString(" ")
                pendingSpeechAfterInit = combined to onDone
            } else {
                onDone?.invoke()
            }
            return
        }
        onSpeechFinishedCallback = onDone
        if (cleanTail.isNotEmpty()) {
            applyTtsLocaleForText(cleanTail)
            tts?.setPitch(currentPitch)
            tts?.setSpeechRate(currentRate)
            val utteranceId = UUID.randomUUID().toString()
            val queueMode = if (!hasQueuedStreamChunk) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            hasQueuedStreamChunk = true
            finalUtteranceId = utteranceId
            activeUtteranceIds.add(utteranceId)
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            val result = tts?.speak(cleanTail, queueMode, params, utteranceId) ?: TextToSpeech.ERROR
            if (result == TextToSpeech.ERROR) {
                activeUtteranceIds.remove(utteranceId)
                finalUtteranceId = null
                onSpeechFinishedCallback = null
                _isSpeaking.value = false
                onDone?.invoke()
            }
        } else if (activeUtteranceIds.isNotEmpty()) {
            finalUtteranceId = activeUtteranceIds.last()
        } else {
            finalUtteranceId = null
            onSpeechFinishedCallback = null
            onDone?.invoke()
        }
    }

    private fun sanitizeForSpeech(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val isHindi = trimmed.any { it in '\u0900'..'\u097F' } ||
            currentLanguageMode == VoiceLanguageMode.HINDI
        val codeReplacement = if (isHindi) " स्क्रीन पर कोड तैयार है। " else " I have written the code on your screen. "
        return trimmed
            .replace(Regex("```[\\s\\S]*?```"), codeReplacement)
            .replace(Regex("\\*\\*|__|`|#+\\s*"), "")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun speakReaction(
        laughLine: String,
        reaction: String,
        topSuggestion: String? = null,
        onDone: (() -> Unit)? = null
    ) {
        if (currentIsMuted || JarvisRuntimeBus.isMuted.value) {
            onDone?.invoke()
            return
        }
        val cleanLaugh = laughLine.trim()
        val mainBody = buildString {
            if (reaction.isNotBlank()) append(reaction.trim())
            if (!topSuggestion.isNullOrBlank()) {
                if (isNotEmpty()) append(" ")
                val isHindi = currentLanguageMode == VoiceLanguageMode.HINDI ||
                    (currentLanguageMode == VoiceLanguageMode.AUTO && reaction.any { it in '\u0900'..'\u097F' })
                append(if (isHindi) "सुझाव: " else "Suggestion: ")
                append(topSuggestion.trim())
            }
        }.trim()

        if (cleanLaugh.isEmpty()) {
            speak(mainBody, onDone)
            return
        }
        if (tts == null) initTts()
        if (!ttsReady || tts == null) {
            val combined = listOf(cleanLaugh, mainBody).filter { it.isNotBlank() }.joinToString(". ")
            pendingSpeechAfterInit = combined to onDone
            return
        }

        // Speak the laugh first with lively upbeat pitch & cadence, then switch to normal Jarvis voice
        applyTtsLocaleForText(cleanLaugh)
        tts?.setPitch((currentPitch * 1.24f).coerceIn(0.95f, 1.38f))
        tts?.setSpeechRate((currentRate * 1.08f).coerceIn(0.95f, 1.32f))
        val laughId = UUID.randomUUID().toString()
        val laughParams = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, laughId)
        }
        onSpeechFinishedCallback = {
            if (mainBody.isNotEmpty()) {
                speak(mainBody, onDone)
            } else {
                onDone?.invoke()
            }
        }
        activeUtteranceIds.clear()
        finalUtteranceId = laughId
        activeUtteranceIds.add(laughId)
        val res = tts?.speak(cleanLaugh, TextToSpeech.QUEUE_FLUSH, laughParams, laughId) ?: TextToSpeech.ERROR
        if (res == TextToSpeech.ERROR) {
            activeUtteranceIds.remove(laughId)
            finalUtteranceId = null
            val cb = onSpeechFinishedCallback
            onSpeechFinishedCallback = null
            cb?.invoke()
        }
    }

    fun stopSpeaking() {
        pendingSpeakDelayJob?.cancel()
        activeUtteranceIds.clear()
        finalUtteranceId = null
        onSpeechFinishedCallback = null
        pendingSpeechAfterInit = null
        hasQueuedStreamChunk = false
        tts?.stop()
        _isSpeaking.value = false
    }

    private fun releaseRecognizerQuietly() {
        try {
            speechRecognizer?.cancel()
        } catch (_: Exception) {
        }
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
        lastMicReleaseMs = System.currentTimeMillis()
    }

    fun startListening(
        onResult: (String) -> Unit,
        onRawAudioCaptured: ((ByteArray) -> Unit)? = null
    ) {
        _voiceError.value = null
        _partialTranscript.value = ""
        onFinalTranscriptCallback = onResult
        onRawAudioCallback = onRawAudioCaptured

        stopSpeaking()
        listenStartJob?.cancel()

        if (preferDirectMicFallback && onRawAudioCaptured != null) {
            startDirectAudioCapture(onRawAudioCaptured)
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            if (onRawAudioCaptured != null) {
                preferDirectMicFallback = true
                startDirectAudioCapture(onRawAudioCaptured)
            } else {
                _voiceError.value = "Speech recognition service is unavailable on this device. Type below instead."
            }
            return
        }

        listenStartJob = scope.launch {
            delay(90L)
            startAndroidSpeechRecognizer(forceDefaultLocale = false)
        }
    }

    private fun startAndroidSpeechRecognizer(forceDefaultLocale: Boolean) {
        try {
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
            try {
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            }
            val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
            speechRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                    _partialTranscript.value = ""
                }

                override fun onBeginningOfSpeech() {
                    _isListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _micAmplitude.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _isListening.value = false
                    _micAmplitude.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _micAmplitude.value = 0f

                    val rescued = _partialTranscript.value.trim()
                    _partialTranscript.value = ""
                    if (rescued.isNotEmpty() && (
                            error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                                error == SpeechRecognizer.ERROR_CLIENT
                            )
                    ) {
                        releaseRecognizerQuietly()
                        onFinalTranscriptCallback?.invoke(rescued)
                        return
                    }

                    if (!forceDefaultLocale && (
                            error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                            )
                    ) {
                        startAndroidSpeechRecognizer(forceDefaultLocale = true)
                        return
                    }

                    releaseRecognizerQuietly()

                    val canUseDirectAudio = onRawAudioCallback != null && error in setOf(
                        SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_AUDIO,
                        SpeechRecognizer.ERROR_SERVER,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                        SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT
                    )
                    if (canUseDirectAudio) {
                        if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                            error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                        ) {
                            preferDirectMicFallback = true
                        }
                        onRawAudioCallback?.let { startDirectAudioCapture(it) }
                        return
                    }

                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH ->
                            "I didn't catch that. Tap Talk or say 'Hey Jarvis'."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "Listening timed out. Tap Talk and speak right away."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Microphone permission is required for voice control."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Speech recognition needs network or offline voice pack."
                        SpeechRecognizer.ERROR_AUDIO ->
                            "Microphone audio stream error. Tap Talk to retry."
                        SpeechRecognizer.ERROR_SERVER ->
                            "Speech service error. Tap Talk to retry."
                        SpeechRecognizer.ERROR_CLIENT ->
                            "Voice engine could not start on this device. Tap Talk or type below."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                            "Voice recognizer is busy. Wait a moment and tap Talk."
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                            "Selected voice language pack isn't installed. Switch to Auto or English."
                        else -> "Voice recognition failed (code $error). Tap Talk or type below."
                    }
                    _voiceError.value = msg
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _micAmplitude.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches?.firstOrNull()?.trim().orEmpty()
                        .ifBlank { _partialTranscript.value.trim() }
                    _partialTranscript.value = ""
                    releaseRecognizerQuietly()
                    if (spoken.isNotEmpty()) {
                        onFinalTranscriptCallback?.invoke(spoken)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val langTag = if (forceDefaultLocale) "" else currentLanguageMode.recognizerLocaleTag
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                if (langTag.isNotBlank()) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag)
                }
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 350L)
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed starting SpeechRecognizer", e)
            _isListening.value = false
            val rawCb = onRawAudioCallback
            if (rawCb != null) {
                preferDirectMicFallback = true
                startDirectAudioCapture(rawCb)
            } else {
                _voiceError.value = e.localizedMessage ?: "Unable to start microphone."
            }
        }
    }

    private fun startDirectAudioCapture(onRawAudioCaptured: (ByteArray) -> Unit) {
        isRecordingDirectAudio = true
        _isListening.value = true
        _partialTranscript.value = "Listening via Jarvis Direct Mic..."
        directRecorder.startCapture(
            scope = scope,
            onAmplitude = { amp -> _micAmplitude.value = amp },
            onFinished = { wavBytes, hadSpeech, err ->
                isRecordingDirectAudio = false
                _isListening.value = false
                _micAmplitude.value = 0f
                _partialTranscript.value = ""
                if (err != null) {
                    _voiceError.value = err
                } else if (!hadSpeech || wavBytes == null) {
                    _voiceError.value = "No voice audio detected. Speak closer to the mic or type below."
                } else {
                    onRawAudioCaptured(wavBytes)
                }
            }
        )
    }

    fun startDirectVoiceRecord(onRawAudioCaptured: (ByteArray) -> Unit) {
        _voiceError.value = null
        _partialTranscript.value = ""
        stopSpeaking()
        listenStartJob?.cancel()
        onRawAudioCallback = onRawAudioCaptured
        startDirectAudioCapture(onRawAudioCaptured)
    }

    fun stopListening() {
        listenStartJob?.cancel()
        if (isRecordingDirectAudio) {
            directRecorder.stopCapture()
        }
        releaseRecognizerQuietly()
        _isListening.value = false
        _micAmplitude.value = 0f
    }

    fun clearVoiceError() {
        _voiceError.value = null
    }

    fun setLanguageModeImmediate(mode: VoiceLanguageMode) {
        currentLanguageMode = mode
        activeTtsLangTag = ""
        JarvisRuntimeBus.setVoiceLanguageMode(mode)
        scope.launch {
            updateVoiceSettings(languageMode = mode)
        }
    }

    suspend fun updateVoiceSettings(
        pitch: Float? = null,
        speechRate: Float? = null,
        autoSpeakReplies: Boolean? = null,
        continuousListening: Boolean? = null,
        wakeWordEnabled: Boolean? = null,
        isMuted: Boolean? = null,
        languageMode: VoiceLanguageMode? = null,
        orbGestures: OrbGesturePreferences? = null
    ) {
        appContext.jarvisDataStore.edit { prefs ->
            pitch?.let { prefs[KEY_PITCH] = it.coerceIn(0.6f, 1.5f) }
            speechRate?.let { prefs[KEY_RATE] = it.coerceIn(0.6f, 1.6f) }
            autoSpeakReplies?.let { prefs[KEY_AUTO_SPEAK] = it }
            continuousListening?.let { prefs[KEY_CONTINUOUS] = it }
            wakeWordEnabled?.let { prefs[KEY_WAKE_WORD] = it }
            isMuted?.let { prefs[KEY_MUTED] = it }
            languageMode?.let { prefs[KEY_LANGUAGE_MODE] = it.name }
            orbGestures?.let { g ->
                prefs[KEY_ORB_TAP] = g.tapAction.name
                prefs[KEY_ORB_DOUBLE_TAP] = g.doubleTapAction.name
                prefs[KEY_ORB_SWIPE] = g.swipeAction.name
            }
        }
    }

    fun release() {
        listenStartJob?.cancel()
        directRecorder.cancel()
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
    }

    private companion object {
        val KEY_PITCH = floatPreferencesKey("voice_pitch")
        val KEY_RATE = floatPreferencesKey("voice_rate")
        val KEY_AUTO_SPEAK = booleanPreferencesKey("auto_speak_replies")
        val KEY_CONTINUOUS = booleanPreferencesKey("continuous_listening")
        val KEY_WAKE_WORD = booleanPreferencesKey("wake_word_enabled")
        val KEY_MUTED = booleanPreferencesKey("jarvis_is_muted")
        val KEY_LANGUAGE_MODE = stringPreferencesKey("voice_language_mode")
        val KEY_ORB_TAP = stringPreferencesKey("orb_gesture_tap")
        val KEY_ORB_DOUBLE_TAP = stringPreferencesKey("orb_gesture_double_tap")
        val KEY_ORB_SWIPE = stringPreferencesKey("orb_gesture_swipe")
    }
}
