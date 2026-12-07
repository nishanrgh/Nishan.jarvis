package com.example.service

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.TelephonyManager
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.device.CallControlResult
import com.example.data.device.DeviceControlManager
import com.example.data.model.DeviceContact
import com.example.data.model.FactCategory
import com.example.data.model.FunnySuggestionBundle
import com.example.data.model.IncomingCallState
import com.example.data.model.JarvisActionType
import com.example.data.model.MemoryFact
import com.example.data.model.MemorySpeaker
import com.example.data.model.MemoryTurn
import com.example.data.model.MessageDraft
import com.example.data.model.OrbGestureAction
import com.example.data.model.OrbVisualMode
import com.example.data.model.ScreenReactionResult
import com.example.data.model.VoiceLanguageMode
import com.example.data.repository.JarvisAiRepository
import com.example.data.repository.MemoryRepository
import com.example.data.voice.DirectAudioRecorder
import com.example.data.voice.JarvisFeatureKind
import com.example.data.voice.JarvisFeatureNav
import com.example.data.voice.SavedVoiceCommandStore
import com.example.data.voice.VoiceShortcutMatch
import com.example.data.voice.persistVoiceLanguagePreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

private const val TAG = "JarvisBgService"
private const val CHANNEL_ID = "jarvis_active_core_channel"
private const val NOTIFICATION_ID = 4201

class JarvisBackgroundService : Service() {

    private var windowManager: WindowManager? = null
    private var floatingRoot: LinearLayout? = null
    private var floatingOrbView: JarvisFloatingOrbView? = null
    private var reactionPanel: LinearLayout? = null
    private var panelHeaderBadge: TextView? = null
    private var panelBodyText: TextView? = null
    private var suggestionsContainer: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var dockedRight: Boolean = true
    private var panelExpanded: Boolean = false
    private var pendingSingleTapRunnable: Runnable? = null
    private var lastTapUpTimeMs: Long = 0L

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeReactionJob: Job? = null
    private var activeVoiceJob: Job? = null

    private val aiRepository by lazy { JarvisAiRepository() }
    private val deviceManager by lazy { DeviceControlManager(applicationContext) }
    private val voiceCommandStore by lazy { SavedVoiceCommandStore(applicationContext) }

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitializing = false
    private var activeServiceTtsLang: String = ""
    private var pendingQueuedSpeech: (() -> Unit)? = null
    private var pendingServiceSpeechAfterInit: Pair<String, (() -> Unit)?>? = null
    private val activeBgUtteranceIds = linkedSetOf<String>()
    private var finalBgUtteranceId: String? = null
    private var hasQueuedBgStreamChunk = false

    private val directBgRecorder by lazy { DirectAudioRecorder(applicationContext) }
    private var bgRecognizer: SpeechRecognizer? = null
    private var lastBgPartialTranscript: String = ""
    private var preferDirectBgAudioFallback: Boolean = false
    private var isScreenCurrentlyOff: Boolean = false
    private var offScreenLoopActive: Boolean = false
    private var bgSpeechRestartPending: Boolean = false
    private var consecutiveVoiceErrors: Int = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var pendingScheduledWatchRunnable: Runnable? = null
    private var pendingCallAnnounceRunnable: Runnable? = null
    private var showingIncomingCallPanel: Boolean = false
    private var bgAwaitingCallContactName: Boolean = false
    private var lastBgMicReleaseMs: Long = 0L
    private var pendingBgSpeakRunnable: Runnable? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenCurrentlyOff = true
                    if (JarvisRuntimeBus.screenOffVoiceEnabled.value && hasMicPermission()) {
                        acquireCpuWakeLockIfNeeded()
                        offScreenLoopActive = true
                        consecutiveVoiceErrors = 0
                        mainHandler.postDelayed({
                            if (isScreenCurrentlyOff && offScreenLoopActive) {
                                startBackgroundVoiceListening(continuousOffScreen = true)
                            }
                        }, 350L)
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenCurrentlyOff = false
                    offScreenLoopActive = false
                    stopBackgroundVoiceListening()
                }
            }
        }
    }

    private val phoneStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
            val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
            when (state) {
                TelephonyManager.EXTRA_STATE_RINGING -> {
                    @Suppress("DEPRECATION")
                    val rawNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                        ?.trim().orEmpty()
                    val prev = JarvisRuntimeBus.incomingCall.value
                    val bestNumber = rawNumber.ifBlank { if (prev.isRinging) prev.phoneNumber else "" }
                    val resolvedName = resolveBestCallerName(bestNumber).orEmpty()

                    if (prev.isRinging && prev.announced &&
                        (bestNumber.isBlank() || bestNumber == prev.phoneNumber) &&
                        (resolvedName.isBlank() || resolvedName == prev.callerName)
                    ) {
                        return
                    }

                    JarvisRuntimeBus.updateIncomingCall(
                        IncomingCallState(
                            isRinging = true,
                            phoneNumber = bestNumber,
                            callerName = resolvedName,
                            announced = prev.isRinging && prev.announced,
                            startedAtMs = if (prev.isRinging && prev.startedAtMs > 0L) prev.startedAtMs else System.currentTimeMillis()
                        )
                    )

                    if (!(prev.isRinging && prev.announced)) {
                        pendingCallAnnounceRunnable?.let { mainHandler.removeCallbacks(it) }
                        val runnable = Runnable {
                            pendingCallAnnounceRunnable = null
                            announceIncomingCallIfStillRinging()
                        }
                        pendingCallAnnounceRunnable = runnable
                        val delayMs = if (bestNumber.isNotBlank()) 120L else 350L
                        mainHandler.postDelayed(runnable, delayMs)
                    } else if (resolvedName.isNotBlank() && showingIncomingCallPanel) {
                        showIncomingCallInPanel(resolvedName, bestNumber)
                    }
                }

                TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                    pendingCallAnnounceRunnable?.let { mainHandler.removeCallbacks(it) }
                    pendingCallAnnounceRunnable = null
                    pendingQueuedSpeech = null
                    tts?.stop()
                    stopBackgroundVoiceListening()
                    JarvisRuntimeBus.updateIncomingCall(IncomingCallState())
                    if (showingIncomingCallPanel) {
                        showingIncomingCallPanel = false
                        collapsePanel()
                        syncOverlayVisibilityForAppState()
                    }
                }

                TelephonyManager.EXTRA_STATE_IDLE -> {
                    pendingCallAnnounceRunnable?.let { mainHandler.removeCallbacks(it) }
                    pendingCallAnnounceRunnable = null
                    JarvisRuntimeBus.updateIncomingCall(IncomingCallState())
                    if (showingIncomingCallPanel) {
                        showingIncomingCallPanel = false
                        collapsePanel()
                        syncOverlayVisibilityForAppState()
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        initServiceTts()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        isScreenCurrentlyOff = !pm.isInteractive
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(
            this,
            phoneStateReceiver,
            IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )

        serviceScope.launch {
            combine(
                JarvisRuntimeBus.orbVisualMode,
                JarvisRuntimeBus.isBackgroundListening,
                JarvisRuntimeBus.isMuted,
                JarvisRuntimeBus.incomingCall
            ) { hudMode, bgListening, muted, call ->
                when {
                    call.isRinging -> OrbVisualMode.INCOMING_CALL
                    bgListening -> OrbVisualMode.LISTENING
                    muted -> OrbVisualMode.MUTED
                    else -> hudMode
                }
            }.collect { resolvedMode ->
                floatingOrbView?.setMode(resolvedMode)
                if (JarvisRuntimeBus.isBackgroundServiceRunning.value) {
                    refreshForegroundNotification()
                }
            }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun acquireCpuWakeLockIfNeeded() {
        if (!JarvisRuntimeBus.screenOffVoiceEnabled.value) return
        if (wakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JarvisAI::OffScreenVoiceLock").apply {
                setReferenceCounted(false)
            }
            lock.acquire(60 * 60 * 1000L) // capped 1-hour safety timeout, refreshed as needed
            wakeLock = lock
        } catch (e: Exception) {
            Log.w(TAG, "Unable to acquire partial wake lock", e)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun initServiceTts() {
        if (ttsInitializing) return
        ttsInitializing = true
        try {
            tts = TextToSpeech(applicationContext) { status ->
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
                    val usResult = engine.setLanguage(Locale.US)
                    if (usResult != TextToSpeech.LANG_MISSING_DATA &&
                        usResult != TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        activeServiceTtsLang = "en-US"
                    } else {
                        val ukResult = engine.setLanguage(Locale.UK)
                        if (ukResult != TextToSpeech.LANG_MISSING_DATA &&
                            ukResult != TextToSpeech.LANG_NOT_SUPPORTED
                        ) {
                            activeServiceTtsLang = "en-GB"
                        }
                    }
                    engine.setPitch(0.96f)
                    engine.setSpeechRate(1.15f)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                utteranceId?.let { activeBgUtteranceIds.remove(it) }
                                val isFinal = utteranceId == null || utteranceId == finalBgUtteranceId || activeBgUtteranceIds.isEmpty()
                                if (!isFinal) return@post
                                finalBgUtteranceId = null
                                val next = pendingQueuedSpeech
                                pendingQueuedSpeech = null
                                if (next != null) {
                                    next.invoke()
                                } else if (isScreenCurrentlyOff && offScreenLoopActive && JarvisRuntimeBus.screenOffVoiceEnabled.value) {
                                    mainHandler.postDelayed({
                                        if (isScreenCurrentlyOff && offScreenLoopActive) {
                                            startBackgroundVoiceListening(continuousOffScreen = true)
                                        }
                                    }, 350L)
                                }
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            handleBgTtsError(utteranceId)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            handleBgTtsError(utteranceId)
                        }
                    })
                    val queued = pendingServiceSpeechAfterInit
                    pendingServiceSpeechAfterInit = null
                    if (queued != null) {
                        mainHandler.post { speakServiceText(queued.first, queued.second) }
                    }
                } else {
                    ttsReady = false
                    Log.w(TAG, "Service TTS init failed with status $status")
                }
            }
        } catch (e: Exception) {
            ttsInitializing = false
            ttsReady = false
            Log.e(TAG, "Service TTS init failed", e)
        }
    }

    private fun handleBgTtsError(utteranceId: String?) {
        mainHandler.post {
            utteranceId?.let { activeBgUtteranceIds.remove(it) }
            val isFinal = utteranceId == null || utteranceId == finalBgUtteranceId || activeBgUtteranceIds.isEmpty()
            if (isFinal) {
                finalBgUtteranceId = null
                val next = pendingQueuedSpeech
                pendingQueuedSpeech = null
                next?.invoke()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                offScreenLoopActive = false
                pendingScheduledWatchRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingScheduledWatchRunnable = null
                pendingCallAnnounceRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingCallAnnounceRunnable = null
                pendingBgSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingBgSpeakRunnable = null
                showingIncomingCallPanel = false
                bgAwaitingCallContactName = false
                JarvisRuntimeBus.setPendingMessageDraft(null)
                JarvisRuntimeBus.setChatGptVoiceModeActive(false)
                JarvisRuntimeBus.setOverlayFunnySuggestions(emptyList())
                JarvisRuntimeBus.updateIncomingCall(IncomingCallState())
                activeReactionJob?.cancel()
                activeVoiceJob?.cancel()
                stopBackgroundVoiceListening()
                releaseWakeLock()
                tts?.stop()
                stopProjection()
                removeOverlay()
                JarvisRuntimeBus.setBackgroundRunning(running = false, overlayVisible = false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_ANSWER_CALL -> {
                startForegroundWithType(includeMediaProjection = mediaProjection != null)
                performIncomingCallAnswerFromService()
                return START_STICKY
            }
            ACTION_DECLINE_CALL -> {
                startForegroundWithType(includeMediaProjection = mediaProjection != null)
                performIncomingCallDeclineFromService()
                return START_STICKY
            }
            ACTION_WAKE_VOICE -> {
                if (isScreenCurrentlyOff || !JarvisRuntimeBus.isAppInForeground.value) {
                    startForegroundWithType(includeMediaProjection = mediaProjection != null)
                    startBackgroundVoiceListening(continuousOffScreen = isScreenCurrentlyOff)
                } else {
                    launchMainWithEvent(OverlayGestureEvent.WakeVoice)
                }
                return START_STICKY
            }
            ACTION_ASK_VOICE_BG -> {
                startForegroundWithType(includeMediaProjection = mediaProjection != null)
                ensureOverlayIfPermitted()
                startBackgroundVoiceListening(continuousOffScreen = isScreenCurrentlyOff)
                return START_STICKY
            }
            ACTION_STOP_LISTENING -> {
                offScreenLoopActive = false
                stopBackgroundVoiceListening()
                if (panelExpanded) {
                    panelHeaderBadge?.text = "MIC STOPPED"
                    panelBodyText?.text = "Background microphone listening stopped."
                }
                refreshForegroundNotification()
                return START_STICKY
            }
            ACTION_TOGGLE_MUTE -> {
                val nowMuted = !JarvisRuntimeBus.isMuted.value
                JarvisRuntimeBus.setMuted(nowMuted)
                if (nowMuted) {
                    pendingQueuedSpeech = null
                    tts?.stop()
                }
                refreshForegroundNotification()
                return START_STICKY
            }
            ACTION_SCAN_SCREEN, ACTION_TRIGGER_REACTION -> {
                startForegroundWithType(includeMediaProjection = mediaProjection != null)
                ensureOverlayIfPermitted()
                syncOverlayVisibilityForAppState(forceShow = true)
                openPanelAndReact()
                return START_STICKY
            }
            ACTION_START -> {
                JarvisRuntimeBus.setUserPausedBackground(false)
                startForegroundWithType(includeMediaProjection = mediaProjection != null)
                if (JarvisRuntimeBus.screenOffVoiceEnabled.value && hasMicPermission()) {
                    acquireCpuWakeLockIfNeeded()
                }
                val ready = ensureOverlayIfPermitted()
                val visibleNow = if (ready) syncOverlayVisibilityForAppState() else false
                JarvisRuntimeBus.setBackgroundRunning(running = true, overlayVisible = visibleNow)
                return START_STICKY
            }
            ACTION_SHOW_ON_BACK -> {
                if (JarvisRuntimeBus.userPausedBackground.value) {
                    removeOverlay()
                    JarvisRuntimeBus.setBackgroundRunning(running = false, overlayVisible = false)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                JarvisRuntimeBus.setAppInForeground(false)
                startForegroundWithType(includeMediaProjection = mediaProjection != null)
                if (JarvisRuntimeBus.screenOffVoiceEnabled.value && hasMicPermission()) {
                    acquireCpuWakeLockIfNeeded()
                }
                val ready = ensureOverlayIfPermitted()
                val visibleNow = if (ready) syncOverlayVisibilityForAppState(forceShow = true) else false
                JarvisRuntimeBus.setBackgroundRunning(running = true, overlayVisible = visibleNow)
                return START_STICKY
            }
            ACTION_SCHEDULE_WATCH -> {
                if (JarvisRuntimeBus.userPausedBackground.value) {
                    removeOverlay()
                    JarvisRuntimeBus.setBackgroundRunning(running = false, overlayVisible = false)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                JarvisRuntimeBus.setAppInForeground(false)
                startForegroundWithType(includeMediaProjection = mediaProjection != null)
                if (JarvisRuntimeBus.screenOffVoiceEnabled.value && hasMicPermission()) {
                    acquireCpuWakeLockIfNeeded()
                }
                val ready = ensureOverlayIfPermitted()
                val visibleNow = if (ready) syncOverlayVisibilityForAppState(forceShow = true) else false
                JarvisRuntimeBus.setBackgroundRunning(running = true, overlayVisible = visibleNow)
                pendingScheduledWatchRunnable?.let { mainHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    pendingScheduledWatchRunnable = null
                    if (floatingRoot != null) {
                        openPanelAndReact()
                    } else {
                        val snapshot = JarvisRuntimeBus.screenContext.value
                        val acc = JarvisAccessibilityService.getInstance()
                        if (mediaProjection != null || (acc != null && snapshot.visibleTexts.isNotEmpty())) {
                            captureScreenBitmap { bmp -> runReactionAnalysis(bmp) }
                        }
                    }
                }
                pendingScheduledWatchRunnable = runnable
                mainHandler.postDelayed(runnable, 3200L)
                return START_STICKY
            }
            ACTION_SYNC_VISIBILITY -> {
                if (JarvisRuntimeBus.userPausedBackground.value) {
                    removeOverlay()
                    JarvisRuntimeBus.setBackgroundRunning(running = false, overlayVisible = false)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithType(includeMediaProjection = mediaProjection != null)
                if (JarvisRuntimeBus.screenOffVoiceEnabled.value && hasMicPermission()) {
                    acquireCpuWakeLockIfNeeded()
                } else {
                    releaseWakeLock()
                }
                val ready = ensureOverlayIfPermitted()
                val visibleNow = if (ready) syncOverlayVisibilityForAppState() else false
                JarvisRuntimeBus.setBackgroundRunning(running = true, overlayVisible = visibleNow)
                return START_STICKY
            }
            ACTION_ATTACH_PROJECTION -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                startForegroundWithType(includeMediaProjection = resultData != null)
                if (resultData != null && resultCode == Activity.RESULT_OK) {
                    setupMediaProjection(resultCode, resultData)
                }
                if (JarvisRuntimeBus.userPausedBackground.value) {
                    removeOverlay()
                    JarvisRuntimeBus.setBackgroundRunning(running = false, overlayVisible = false)
                    return START_STICKY
                }
                val ready = ensureOverlayIfPermitted()
                val visibleNow = if (ready) syncOverlayVisibilityForAppState() else false
                JarvisRuntimeBus.setBackgroundRunning(running = true, overlayVisible = visibleNow)
                return START_STICKY
            }
            else -> {
                if (JarvisRuntimeBus.userPausedBackground.value) {
                    removeOverlay()
                    JarvisRuntimeBus.setBackgroundRunning(running = false, overlayVisible = false)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithType(includeMediaProjection = mediaProjection != null)
                if (JarvisRuntimeBus.screenOffVoiceEnabled.value && hasMicPermission()) {
                    acquireCpuWakeLockIfNeeded()
                }
                val ready = ensureOverlayIfPermitted()
                val visibleNow = if (ready) syncOverlayVisibilityForAppState() else false
                JarvisRuntimeBus.setBackgroundRunning(running = true, overlayVisible = visibleNow)
                return START_STICKY
            }
        }
    }

    private fun startBackgroundVoiceListening(continuousOffScreen: Boolean) {
        if (!hasMicPermission()) {
            val msg = "Microphone permission needed for off-screen voice."
            if (panelExpanded) panelBodyText?.text = msg
            speakServiceText(msg)
            return
        }

        mainHandler.post {
            pendingQueuedSpeech = null
            tts?.stop()
            lastBgPartialTranscript = ""

            if (preferDirectBgAudioFallback || !SpeechRecognizer.isRecognitionAvailable(applicationContext)) {
                preferDirectBgAudioFallback = true
                startDirectBgAudioCapture(continuousOffScreen)
                return@post
            }

            mainHandler.postDelayed({
                startBackgroundSpeechRecognizer(continuousOffScreen, forceDefaultLocale = false)
            }, 90L)
        }
    }

    private fun releaseBgRecognizerQuietly() {
        try {
            bgRecognizer?.cancel()
        } catch (_: Exception) {
        }
        try {
            bgRecognizer?.destroy()
        } catch (_: Exception) {
        }
        bgRecognizer = null
        lastBgMicReleaseMs = System.currentTimeMillis()
    }

    private fun startBackgroundSpeechRecognizer(
        continuousOffScreen: Boolean,
        forceDefaultLocale: Boolean
    ) {
        try {
            releaseBgRecognizerQuietly()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext)
            bgRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    JarvisRuntimeBus.setBackgroundListening(true)
                    if (panelExpanded) {
                        panelHeaderBadge?.text = "LISTENING (BG VOICE)"
                        panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
                        panelBodyText?.text = "Listening to your voice..."
                    }
                }

                override fun onBeginningOfSpeech() {
                    JarvisRuntimeBus.setBackgroundListening(true)
                }

                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    JarvisRuntimeBus.setBackgroundListening(false)
                }

                override fun onError(error: Int) {
                    JarvisRuntimeBus.setBackgroundListening(false)
                    val rescued = lastBgPartialTranscript.trim()
                    lastBgPartialTranscript = ""
                    if (rescued.isNotEmpty() && (
                            error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                                error == SpeechRecognizer.ERROR_CLIENT
                            )
                    ) {
                        consecutiveVoiceErrors = 0
                        releaseBgRecognizerQuietly()
                        handleBackgroundSpokenQuery(rescued, continuousOffScreen)
                        return
                    }

                    if (!forceDefaultLocale && (
                            error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                            )
                    ) {
                        startBackgroundSpeechRecognizer(continuousOffScreen, forceDefaultLocale = true)
                        return
                    }

                    releaseBgRecognizerQuietly()

                    val canFallbackDirect = error in setOf(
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
                    if (canFallbackDirect && !continuousOffScreen) {
                        if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                            error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                        ) {
                            preferDirectBgAudioFallback = true
                        }
                        startDirectBgAudioCapture(continuousOffScreen = false)
                        return
                    }

                    if (continuousOffScreen && isScreenCurrentlyOff && offScreenLoopActive) {
                        val isFatal = error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                        consecutiveVoiceErrors++
                        if (!isFatal && consecutiveVoiceErrors < 12 && !bgSpeechRestartPending) {
                            bgSpeechRestartPending = true
                            val delay = if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            ) {
                                600L
                            } else {
                                1800L
                            }
                            mainHandler.postDelayed({
                                bgSpeechRestartPending = false
                                if (isScreenCurrentlyOff && offScreenLoopActive) {
                                    startBackgroundVoiceListening(continuousOffScreen = true)
                                }
                            }, delay)
                        }
                    } else if (panelExpanded) {
                        panelHeaderBadge?.text = "VOICE STANDBY"
                        panelBodyText?.text = "Didn't catch that. Tap Ask Voice to speak again."
                    }
                }

                override fun onResults(results: Bundle?) {
                    JarvisRuntimeBus.setBackgroundListening(false)
                    consecutiveVoiceErrors = 0
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                        .ifBlank { lastBgPartialTranscript.trim() }
                    lastBgPartialTranscript = ""
                    releaseBgRecognizerQuietly()
                    if (spoken.isNotEmpty()) {
                        handleBackgroundSpokenQuery(spoken, continuousOffScreen)
                    } else if (continuousOffScreen && isScreenCurrentlyOff && offScreenLoopActive) {
                        mainHandler.postDelayed({
                            if (isScreenCurrentlyOff && offScreenLoopActive) {
                                startBackgroundVoiceListening(continuousOffScreen = true)
                            }
                        }, 500L)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        lastBgPartialTranscript = partial
                        if (panelExpanded) {
                            panelBodyText?.text = "\"$partial\""
                        }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val langTag = if (forceDefaultLocale) "" else JarvisRuntimeBus.voiceLanguageMode.value.recognizerLocaleTag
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
            Log.e(TAG, "Background SpeechRecognizer failed", e)
            JarvisRuntimeBus.setBackgroundListening(false)
            if (!continuousOffScreen) {
                preferDirectBgAudioFallback = true
                startDirectBgAudioCapture(continuousOffScreen = false)
            }
        }
    }

    private fun startDirectBgAudioCapture(continuousOffScreen: Boolean) {
        JarvisRuntimeBus.setBackgroundListening(true)
        if (panelExpanded) {
            panelHeaderBadge?.text = "LISTENING (DIRECT MIC)"
            panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
            panelBodyText?.text = "Listening directly via Jarvis Mic..."
        }
        directBgRecorder.startCapture(
            scope = serviceScope,
            onAmplitude = {},
            onFinished = { wavBytes, hadSpeech, err ->
                JarvisRuntimeBus.setBackgroundListening(false)
                if (err != null) {
                    if (panelExpanded) panelBodyText?.text = err
                    return@startCapture
                }
                if (!hadSpeech || wavBytes == null) {
                    if (panelExpanded) {
                        panelHeaderBadge?.text = "VOICE STANDBY"
                        panelBodyText?.text = "No speech detected. Tap Ask Voice and speak clearly."
                    }
                    return@startCapture
                }
                serviceScope.launch {
                    try {
                        val transcript = aiRepository.transcribeSpokenAudio(
                            wavBytes = wavBytes,
                            voiceLanguageMode = JarvisRuntimeBus.voiceLanguageMode.value
                        )
                        if (transcript.isNotBlank()) {
                            handleBackgroundSpokenQuery(transcript, continuousOffScreen)
                        } else if (panelExpanded) {
                            panelHeaderBadge?.text = "VOICE STANDBY"
                            panelBodyText?.text = "Didn't catch clear words. Tap Ask Voice again."
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Direct BG audio transcription failed", e)
                        val msg = e.localizedMessage ?: "Voice transcription failed."
                        if (panelExpanded) panelBodyText?.text = msg
                        speakServiceText(msg)
                    }
                }
            }
        )
    }

    private fun stopBackgroundVoiceListening() {
        directBgRecorder.stopCapture()
        mainHandler.post {
            releaseBgRecognizerQuietly()
            JarvisRuntimeBus.setBackgroundListening(false)
        }
    }

    private fun handleBackgroundSpokenQuery(spokenText: String, fromOffScreen: Boolean) {
        val lower = spokenText.lowercase().replace(Regex("[!?.,]+$"), "").trim()
        if (lower in listOf("stop listening", "jarvis stop", "band karo", "chup ho jao", "रुको", "सुनना बंद करो")) {
            offScreenLoopActive = false
            stopBackgroundVoiceListening()
            val bye = if (JarvisRuntimeBus.voiceLanguageMode.value == VoiceLanguageMode.HINDI ||
                lower.any { it in '\u0900'..'\u097F' } || lower.contains("karo") || lower.contains("jao")
            ) {
                "ठीक है बॉस, मैं स्टैंडबाय पर हूँ!"
            } else {
                "Okay boss, resting my ears—call me anytime!"
            }
            if (panelExpanded) panelBodyText?.text = bye
            speakServiceText(bye)
            return
        }

        val langModeNow = JarvisRuntimeBus.voiceLanguageMode.value
        val looksHindiFast = when (langModeNow) {
            VoiceLanguageMode.HINDI -> true
            VoiceLanguageMode.ENGLISH -> false
            VoiceLanguageMode.AUTO -> lower.any { it in '\u0900'..'\u097F' } ||
                lower in listOf("namaste", "kaise ho", "kya haal hai", "kya haal")
        }
        val pureWakeGreetSet = setOf(
            "hi", "hello", "hey", "hi jarvis", "hello jarvis", "hey jarvis",
            "ok jarvis", "okay jarvis", "yo jarvis", "jarvis",
            "how are you", "namaste", "kaise ho", "kya haal hai", "kya haal",
            "हे जार्विस", "जार्विस", "सुनो जार्विस"
        )
        if (lower in pureWakeGreetSet) {
            val instant = if (looksHindiFast) {
                listOf(
                    "हाँ बोलिए बॉस! मैं सुन रहा हूँ—बताओ क्या मदद करूँ?",
                    "अरे बॉस, बिलकुल झकास! बताओ आज कौन-सा कमाल करें?",
                    "हाज़िर हूँ भाई! बोलो क्या हुक्म है?"
                ).random()
            } else {
                listOf(
                    "Yes boss, I hear you! What can I do for you?",
                    "Hey friend! Wide awake and listening—what's the command?",
                    "Right here, boss! Ask me anything or tell me what to open."
                ).random()
            }
            if (panelExpanded) {
                panelHeaderBadge?.text = "JARVIS VOICE"
                panelBodyText?.text = instant
            }
            speakServiceText(instant) {
                if (hasMicPermission() && !JarvisRuntimeBus.incomingCall.value.isRinging) {
                    startBackgroundVoiceListening(continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen))
                }
            }
            return
        }

        // Fast local app launch without waiting for LLM round-trip
        val openAppMatch = Regex("^(?:(?:hey|hi|ok|okay|yo|hello)\\s+)?(?:jarvis\\s+)?(?:open|launch|start)\\s+(.+)$")
            .find(lower)?.groupValues?.getOrNull(1)
            ?: Regex("^(?:(?:hey|hi|ok|okay|yo|hello|हे|सुनो)\\s+)?(?:jarvis\\s+)?(.+?)\\s+(?:kholo|chalu karo|open karo).*$")
                .find(lower)?.groupValues?.getOrNull(1)
        val rawQuickApp = openAppMatch?.replace(Regex("\\s+(?:and|aur)\\s+.*$"), "")?.trim()
        val quickApps = setOf("youtube", "instagram", "whatsapp", "chrome", "camera", "settings", "gmail", "maps", "spotify")
        if (!rawQuickApp.isNullOrBlank() && rawQuickApp in quickApps) {
            if (deviceManager.launchAppByName(rawQuickApp)) {
                val nice = rawQuickApp.replaceFirstChar { it.uppercase() }
                val msg = if (looksHindiFast) "लो भाई, $nice खोल दिया!" else "Boom, opening $nice!"
                if (panelExpanded) panelBodyText?.text = msg
                speakServiceText(msg)
                return
            }
        }

        if (panelExpanded) {
            panelHeaderBadge?.text = "THINKING..."
            panelHeaderBadge?.setTextColor(Color.parseColor("#00E5FF"))
            panelBodyText?.text = "You: \"$spokenText\"\n\nThinking..."
        }

        activeVoiceJob?.cancel()
        activeVoiceJob = serviceScope.launch {
            val memRepo = MemoryRepository(applicationContext)
            val langMode = JarvisRuntimeBus.voiceLanguageMode.value
            val snap = JarvisRuntimeBus.screenContext.value

            val recentMemories: List<MemoryTurn> = try {
                memRepo.observeMemories().firstOrNull() ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            val pinnedFacts: List<MemoryFact> = try {
                memRepo.observeFacts().firstOrNull() ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            val voiceSavedContacts = try {
                voiceCommandStore.loadVoiceSavedContacts()
            } catch (_: Exception) {
                emptyList()
            }
            val deviceContacts = try {
                if (deviceManager.checkPermissions().contactsGranted) deviceManager.loadContacts() else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            val contacts: List<DeviceContact> = buildList {
                val seen = mutableSetOf<String>()
                (voiceSavedContacts + deviceContacts).forEach { c ->
                    val key = "${c.name.lowercase()}_${c.phoneNumber.filter { it.isDigit() }}"
                    if (seen.add(key)) add(c)
                }
            }

            try {
                memRepo.logMemoryTurn(
                    speaker = MemorySpeaker.USER,
                    text = spokenText,
                    contextApp = if (fromOffScreen) "Off-Screen Voice" else snap.appLabel,
                    actionType = JarvisActionType.NONE
                )
            } catch (_: Exception) {
            }

            try {
                val isCallRinging = JarvisRuntimeBus.incomingCall.value.isRinging
                val currentDraft = JarvisRuntimeBus.pendingMessageDraft.value
                val hasDraft = currentDraft != null
                val initialShortcut = voiceCommandStore.matchVoiceShortcut(spokenText, isCallRinging, hasDraft)
                val effectiveText = if (initialShortcut is VoiceShortcutMatch.CustomCommand) {
                    initialShortcut.mappedInstruction
                } else {
                    spokenText
                }
                val shortcut = if (initialShortcut is VoiceShortcutMatch.CustomCommand) {
                    voiceCommandStore.matchVoiceShortcut(effectiveText, isCallRinging, hasDraft)
                } else {
                    initialShortcut
                }

                when (shortcut) {
                    VoiceShortcutMatch.WakeWordOnly -> {
                        val wakeMsg = if (langMode == VoiceLanguageMode.HINDI) {
                            "जी बोलिए बॉस, सुन रहा हूँ!"
                        } else {
                            "Yes boss, listening!"
                        }
                        if (panelExpanded) {
                            panelHeaderBadge?.text = "JARVIS AWAKE"
                            panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
                            panelBodyText?.text = wakeMsg
                        }
                        speakServiceText(wakeMsg) {
                            if (hasMicPermission() && !JarvisRuntimeBus.incomingCall.value.isRinging) {
                                startBackgroundVoiceListening(continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen))
                            }
                        }
                        return@launch
                    }

                    is VoiceShortcutMatch.SwitchLanguage -> {
                        val newMode = shortcut.mode
                        JarvisRuntimeBus.setVoiceLanguageMode(newMode)
                        try {
                            persistVoiceLanguagePreference(applicationContext, newMode)
                        } catch (_: Exception) {
                        }
                        val confirmMsg = when (newMode) {
                            VoiceLanguageMode.HINDI ->
                                "ठीक है बॉस! अब से मैं आपसे हिंदी में ही बात करूँगा। बताओ क्या मदद करूँ?"
                            VoiceLanguageMode.ENGLISH ->
                                "Got it boss! Switching strictly to English from now on. How can I help?"
                            VoiceLanguageMode.AUTO ->
                                "Bilingual Auto mode active—I'll match Hindi or English!"
                        }
                        if (panelExpanded) {
                            panelHeaderBadge?.text = when (newMode) {
                                VoiceLanguageMode.HINDI -> "HINDI VOICE"
                                VoiceLanguageMode.ENGLISH -> "ENGLISH VOICE"
                                VoiceLanguageMode.AUTO -> "AUTO VOICE"
                            }
                            panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
                            panelBodyText?.text = confirmMsg
                        }
                        try {
                            memRepo.logMemoryTurn(
                                speaker = MemorySpeaker.JARVIS,
                                text = confirmMsg,
                                contextApp = "Voice Language",
                                actionType = JarvisActionType.NONE
                            )
                        } catch (_: Exception) {
                        }
                        speakServiceText(confirmMsg) {
                            if (hasMicPermission() && !JarvisRuntimeBus.incomingCall.value.isRinging) {
                                startBackgroundVoiceListening(continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen))
                            }
                        }
                        return@launch
                    }

                    is VoiceShortcutMatch.SendMessage -> {
                        prepareBgMessageConfirmation(
                            recipientQuery = shortcut.recipientQuery,
                            body = shortcut.body,
                            contacts = contacts,
                            fromOffScreen = fromOffScreen,
                            memRepo = memRepo
                        )
                        return@launch
                    }

                    is VoiceShortcutMatch.SendLastReplyTo -> {
                        val lastJarvisReply = recentMemories.firstOrNull {
                            it.speaker == MemorySpeaker.JARVIS.name &&
                                it.actionType == JarvisActionType.NONE.name &&
                                it.text.isNotBlank()
                        }?.text?.trim().orEmpty()
                        prepareBgMessageConfirmation(
                            recipientQuery = shortcut.recipientQuery,
                            body = lastJarvisReply,
                            contacts = contacts,
                            fromOffScreen = fromOffScreen,
                            memRepo = memRepo
                        )
                        return@launch
                    }

                    VoiceShortcutMatch.ConfirmPendingMessage -> {
                        confirmAndDispatchBgMessageDraft(memRepo)
                        return@launch
                    }

                    VoiceShortcutMatch.CancelPendingMessage -> {
                        cancelBgMessageDraft(fromOffScreen, memRepo)
                        return@launch
                    }

                    VoiceShortcutMatch.ReadMessages -> {
                        val visible = JarvisRuntimeBus.screenContext.value.visibleTexts
                        val readMsg = if (visible.isNotEmpty()) {
                            "Messages visible on ${snap.appLabel}: " + visible.take(6).joinToString(". ")
                        } else {
                            "Open a chat app with Accessibility Vision enabled, or check Messages inside Jarvis."
                        }
                        if (panelExpanded) {
                            panelHeaderBadge?.text = "READ MESSAGES"
                            panelBodyText?.text = readMsg
                        }
                        speakServiceText(readMsg)
                        return@launch
                    }

                    VoiceShortcutMatch.WatchMyScreen -> {
                        ensureOverlayIfPermitted()
                        syncOverlayVisibilityForAppState(forceShow = true)
                        openPanelAndReact()
                        return@launch
                    }

                    VoiceShortcutMatch.AnswerIncomingCall -> {
                        val answerMsg = performIncomingCallAnswerFromService()
                        try {
                            memRepo.logMemoryTurn(
                                speaker = MemorySpeaker.JARVIS,
                                text = answerMsg,
                                contextApp = "Incoming Call",
                                actionType = JarvisActionType.CALL_CONTACT
                            )
                        } catch (_: Exception) {
                        }
                        return@launch
                    }

                    VoiceShortcutMatch.DeclineIncomingCall -> {
                        val declineMsg = performIncomingCallDeclineFromService()
                        try {
                            memRepo.logMemoryTurn(
                                speaker = MemorySpeaker.JARVIS,
                                text = declineMsg,
                                contextApp = "Incoming Call",
                                actionType = JarvisActionType.CALL_CONTACT
                            )
                        } catch (_: Exception) {
                        }
                        return@launch
                    }

                    VoiceShortcutMatch.WhoIsCalling -> {
                        val call = JarvisRuntimeBus.incomingCall.value
                        val callerMsg = if (call.isRinging) {
                            val caller = call.callerName.ifBlank {
                                resolveBestCallerName(call.phoneNumber)
                                    ?: call.phoneNumber.ifBlank { "an unknown caller" }
                            }
                            if (langMode == VoiceLanguageMode.HINDI) {
                                "$caller का कॉल आ रहा है। क्या मैं कॉल उठा लूँ?"
                            } else {
                                "$caller is calling you right now. Say 'Jarvis pick my call' to answer."
                            }
                        } else {
                            if (langMode == VoiceLanguageMode.HINDI) {
                                "अभी कोई इनकमिंग कॉल नहीं आ रहा है।"
                            } else {
                                "No incoming call is ringing right now."
                            }
                        }
                        if (panelExpanded) {
                            panelHeaderBadge?.text = "CALLER ID"
                            panelHeaderBadge?.setTextColor(Color.parseColor("#00E5FF"))
                            panelBodyText?.text = callerMsg
                        }
                        try {
                            memRepo.logMemoryTurn(
                                speaker = MemorySpeaker.JARVIS,
                                text = callerMsg,
                                contextApp = "Caller ID",
                                actionType = JarvisActionType.CALL_CONTACT
                            )
                        } catch (_: Exception) {
                        }
                        speakServiceText(callerMsg)
                        return@launch
                    }

                    VoiceShortcutMatch.AskWhoToCall -> {
                        bgAwaitingCallContactName = true
                        val askMsg = if (langMode == VoiceLanguageMode.HINDI) {
                            "किसे कॉल करना है? बस कॉन्टैक्ट का नाम बताएं।"
                        } else {
                            "Who would you like to call? Just tell me the contact name."
                        }
                        if (panelExpanded) {
                            panelHeaderBadge?.text = "VOICE CALL"
                            panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
                            panelBodyText?.text = askMsg
                        }
                        try {
                            memRepo.logMemoryTurn(
                                speaker = MemorySpeaker.JARVIS,
                                text = askMsg,
                                contextApp = "Phone",
                                actionType = JarvisActionType.CALL_CONTACT
                            )
                        } catch (_: Exception) {
                        }
                        speakServiceText(askMsg) {
                            if (hasMicPermission() && !JarvisRuntimeBus.incomingCall.value.isRinging) {
                                startBackgroundVoiceListening(continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen))
                            }
                        }
                        return@launch
                    }

                    is VoiceShortcutMatch.CallContact -> {
                        bgAwaitingCallContactName = false
                        val matches = deviceManager.findMatchingContacts(shortcut.contactQuery, contacts)
                        val askFollowUp: Boolean
                        val callReply = when {
                            matches.size == 1 -> {
                                askFollowUp = false
                                val chosen = matches.first()
                                val called = deviceManager.placePhoneCall(chosen.phoneNumber)
                                if (called) {
                                    if (langMode == VoiceLanguageMode.HINDI) {
                                        "${chosen.name} को कॉल कर रहा हूँ।"
                                    } else {
                                        "Calling ${chosen.name} now."
                                    }
                                } else {
                                    if (langMode == VoiceLanguageMode.HINDI) {
                                        "${chosen.name} मिल गए, लेकिन फोन कॉल शुरू नहीं हो सकी।"
                                    } else {
                                        "Found ${chosen.name}, but couldn't start the phone call."
                                    }
                                }
                            }
                            matches.size > 1 -> {
                                bgAwaitingCallContactName = true
                                askFollowUp = true
                                val names = matches.take(3).joinToString(", ") { it.name }
                                if (langMode == VoiceLanguageMode.HINDI) {
                                    "${shortcut.contactQuery} नाम के ${matches.size} कॉन्टैक्ट मिले: $names। पूरा नाम बोलें।"
                                } else {
                                    "Found ${matches.size} contacts matching ${shortcut.contactQuery}: $names. Tell me the full name."
                                }
                            }
                            !deviceManager.checkPermissions().contactsGranted -> {
                                askFollowUp = false
                                if (langMode == VoiceLanguageMode.HINDI) {
                                    "कृपया कॉन्टैक्ट्स की अनुमति दें, या 'जार्विस सेव कॉन्टैक्ट ${shortcut.contactQuery}' और नंबर बोलें।"
                                } else {
                                    "Please allow Contacts access in Jarvis Control Hub, or say 'Jarvis save contact ${shortcut.contactQuery}' with a number."
                                }
                            }
                            else -> {
                                askFollowUp = false
                                if (langMode == VoiceLanguageMode.HINDI) {
                                    "आपके कॉन्टैक्ट्स में ${shortcut.contactQuery} नहीं मिला।"
                                } else {
                                    "I couldn't find ${shortcut.contactQuery} in your contacts."
                                }
                            }
                        }
                        if (panelExpanded) {
                            panelHeaderBadge?.text = "VOICE CALL"
                            panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
                            panelBodyText?.text = callReply
                        }
                        try {
                            memRepo.logMemoryTurn(
                                speaker = MemorySpeaker.JARVIS,
                                text = callReply,
                                contextApp = "Phone",
                                actionType = JarvisActionType.CALL_CONTACT
                            )
                        } catch (_: Exception) {
                        }
                        speakServiceText(callReply) {
                            if (askFollowUp && hasMicPermission() && !JarvisRuntimeBus.incomingCall.value.isRinging) {
                                startBackgroundVoiceListening(continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen))
                            }
                        }
                        return@launch
                    }

                    is VoiceShortcutMatch.SaveContact -> {
                        voiceCommandStore.saveVoiceContact(shortcut.name, shortcut.phoneNumber)
                        try {
                            memRepo.saveFact(
                                fact = "Contact ${shortcut.name}: ${shortcut.phoneNumber}",
                                category = FactCategory.CONTACT,
                                sourceText = spokenText
                            )
                        } catch (_: Exception) {
                        }
                        val reply = "Saved ${shortcut.name}. Just say 'Jarvis call ${shortcut.name}' anytime."
                        if (panelExpanded) {
                            panelHeaderBadge?.text = "CONTACT SAVED"
                            panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
                            panelBodyText?.text = reply
                        }
                        try {
                            memRepo.logMemoryTurn(
                                speaker = MemorySpeaker.JARVIS,
                                text = reply,
                                contextApp = "Voice Commands",
                                actionType = JarvisActionType.MEMORY_PIN
                            )
                        } catch (_: Exception) {
                        }
                        speakServiceText(reply)
                        return@launch
                    }

                    is VoiceShortcutMatch.SaveCustomCommand -> {
                        voiceCommandStore.saveCustomCommand(shortcut.triggerPhrase, shortcut.mappedInstruction)
                        try {
                            memRepo.saveFact(
                                fact = "Voice command '${shortcut.triggerPhrase}' -> ${shortcut.mappedInstruction}",
                                category = FactCategory.INSTRUCTION,
                                sourceText = spokenText
                            )
                        } catch (_: Exception) {
                        }
                        val reply = "Saved voice command '${shortcut.triggerPhrase}'."
                        if (panelExpanded) {
                            panelHeaderBadge?.text = "COMMAND SAVED"
                            panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
                            panelBodyText?.text = reply
                        }
                        try {
                            memRepo.logMemoryTurn(
                                speaker = MemorySpeaker.JARVIS,
                                text = reply,
                                contextApp = "Voice Commands",
                                actionType = JarvisActionType.MEMORY_PIN
                            )
                        } catch (_: Exception) {
                        }
                        speakServiceText(reply)
                        return@launch
                    }

                    is VoiceShortcutMatch.FeatureToggle -> {
                        handleBgFeatureToggle(
                            feature = shortcut.feature,
                            enable = shortcut.enable,
                            fromOffScreen = fromOffScreen,
                            memRepo = memRepo
                        )
                        return@launch
                    }

                    is VoiceShortcutMatch.OpenHubFeature -> {
                        handleBgOpenHubFeature(shortcut.nav, langMode)
                        return@launch
                    }

                    VoiceShortcutMatch.FunnySuggestionsRequest -> {
                        runFunnySuggestionsInOverlay(
                            speakAloud = true,
                            autoListenAfter = JarvisRuntimeBus.chatGptVoiceModeActive.value ||
                                continuousOffScreenFlagFallback(fromOffScreen)
                        )
                        return@launch
                    }

                    is VoiceShortcutMatch.CustomCommand, null -> Unit
                }

                if (currentDraft != null &&
                    currentDraft.recipientName.isNotBlank() &&
                    currentDraft.body.isBlank()
                ) {
                    prepareBgMessageConfirmation(
                        recipientQuery = currentDraft.recipientName,
                        body = spokenText,
                        contacts = contacts,
                        fromOffScreen = fromOffScreen,
                        memRepo = memRepo
                    )
                    return@launch
                }

                // Direct contact name calling (when awaiting a name or when spoken phrase directly names a contact)
                if (bgAwaitingCallContactName || deviceManager.findDirectContactNameMatch(effectiveText, contacts).isNotEmpty()) {
                    val wasAwaiting = bgAwaitingCallContactName
                    bgAwaitingCallContactName = false
                    val spokenQuery = deviceManager.extractSpokenContactQuery(effectiveText).ifBlank { effectiveText.trim() }
                    if (wasAwaiting && spokenQuery.lowercase() in setOf("cancel", "nevermind", "never mind", "no", "nope", "chhodo", "नहीं", "छोड़ो")) {
                        val cancelMsg = if (langMode == VoiceLanguageMode.HINDI) "ठीक है, कॉल रद्द कर दी।" else "Okay, cancelled the call."
                        if (panelExpanded) panelBodyText?.text = cancelMsg
                        speakServiceText(cancelMsg)
                        return@launch
                    }
                    val directMatches = deviceManager.findMatchingContacts(spokenQuery, contacts)
                    var askAgain = false
                    val callReply = when {
                        directMatches.size == 1 -> {
                            val chosen = directMatches.first()
                            val ok = deviceManager.placePhoneCall(chosen.phoneNumber)
                            if (ok) {
                                if (langMode == VoiceLanguageMode.HINDI) "${chosen.name} को कॉल कर रहा हूँ।" else "Calling ${chosen.name} now."
                            } else {
                                if (langMode == VoiceLanguageMode.HINDI) "${chosen.name} को कॉल शुरू नहीं हो सकी।" else "Couldn't start the call to ${chosen.name}."
                            }
                        }
                        directMatches.size > 1 -> {
                            bgAwaitingCallContactName = true
                            askAgain = true
                            val names = directMatches.take(3).joinToString(", ") { it.name }
                            if (langMode == VoiceLanguageMode.HINDI) {
                                "$spokenQuery नाम के ${directMatches.size} कॉन्टैक्ट मिले: $names। पूरा नाम बोलें।"
                            } else {
                                "Found ${directMatches.size} contacts matching $spokenQuery: $names. Tell me the full name."
                            }
                        }
                        else -> {
                            if (langMode == VoiceLanguageMode.HINDI) {
                                "कॉन्टैक्ट्स में $spokenQuery नहीं मिला।"
                            } else {
                                "I couldn't find anyone named $spokenQuery in your contacts."
                            }
                        }
                    }
                    if (panelExpanded) {
                        panelHeaderBadge?.text = "VOICE CALL"
                        panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
                        panelBodyText?.text = callReply
                    }
                    try {
                        memRepo.logMemoryTurn(
                            speaker = MemorySpeaker.JARVIS,
                            text = callReply,
                            contextApp = "Phone",
                            actionType = JarvisActionType.CALL_CONTACT
                        )
                    } catch (_: Exception) {
                    }
                    speakServiceText(callReply) {
                        if (askAgain && hasMicPermission() && !JarvisRuntimeBus.incomingCall.value.isRinging) {
                            startBackgroundVoiceListening(continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen))
                        }
                    }
                    return@launch
                }

                // FAST-PATH: Skip thinkAndRespond double round-trip for direct questions, coding, or banter!
                if (looksLikeDirectFastBgQuery(effectiveText)) {
                    if (!panelExpanded && floatingRoot != null && !isScreenCurrentlyOff) {
                        expandVoiceQaPanel(initialPrompt = effectiveText)
                    }
                    var spokenCursor = 0
                    var anySpoken = false
                    startServiceStreamingSpeech()
                    val webRes = aiRepository.answerWithLiveWebKnowledge(
                        userQuestion = effectiveText,
                        recentMemories = recentMemories,
                        pinnedFacts = pinnedFacts,
                        screenContext = snap,
                        voiceLanguageMode = langMode,
                        onStreamingText = { partial ->
                            if (panelExpanded) {
                                panelBodyText?.text = partial.take(600)
                            }
                            val boundary = nextBgSpeakableBoundary(partial, spokenCursor)
                            if (boundary > spokenCursor) {
                                val seg = partial.substring(spokenCursor, boundary)
                                spokenCursor = boundary
                                val cleanSeg = cleanTextForSpeech(seg, langMode)
                                if (cleanSeg.isNotBlank()) {
                                    enqueueServiceStreamingSentence(cleanSeg)
                                    anySpoken = true
                                }
                            }
                        }
                    )
                    val finalReply = webRes.text
                    JarvisRuntimeBus.setOverlayFunnySuggestions(webRes.funnySuggestions)
                    if (panelExpanded) {
                        panelHeaderBadge?.text = when {
                            JarvisRuntimeBus.chatGptVoiceModeActive.value -> "CHATGPT VOICE • LIVE"
                            fromOffScreen -> "OFF-SCREEN ANSWER"
                            else -> "JARVIS VOICE"
                        }
                        panelHeaderBadge?.setTextColor(Color.parseColor("#00E5FF"))
                        panelBodyText?.text = finalReply.take(700)
                        renderOverlaySuggestions(webRes.funnySuggestions, isFunny = true)
                    }
                    try {
                        memRepo.logMemoryTurn(
                            speaker = MemorySpeaker.JARVIS,
                            text = finalReply.take(3950),
                            contextApp = if (fromOffScreen) "Off-Screen Answer" else snap.appLabel,
                            actionType = JarvisActionType.NONE
                        )
                    } catch (_: Exception) {
                    }
                    val tailText = if (!anySpoken) {
                        cleanTextForSpeech(finalReply, langMode)
                    } else if (spokenCursor < finalReply.length) {
                        cleanTextForSpeech(finalReply.substring(spokenCursor), langMode)
                    } else {
                        ""
                    }
                    finishServiceStreamingSpeech(tailText) {
                        val shouldReloop = JarvisRuntimeBus.chatGptVoiceModeActive.value ||
                            continuousOffScreenFlagFallback(fromOffScreen)
                        if (shouldReloop &&
                            hasMicPermission() &&
                            !JarvisRuntimeBus.incomingCall.value.isRinging &&
                            !JarvisRuntimeBus.isMuted.value
                        ) {
                            startBackgroundVoiceListening(
                                continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen)
                            )
                        }
                    }
                    return@launch
                }

                val directive = aiRepository.thinkAndRespond(
                    userMessage = effectiveText,
                    recentMemories = recentMemories,
                    pinnedFacts = pinnedFacts,
                    contacts = contacts,
                    screenContext = snap,
                    currentHologramName = null,
                    voiceLanguageMode = langMode
                )

                var finalReply = directive.reply
                when (directive.action) {
                    JarvisActionType.CALL_CONTACT -> {
                        val query = directive.target.ifBlank { effectiveText }
                        val matches = deviceManager.findMatchingContacts(query, contacts)
                        if (matches.isNotEmpty()) {
                            val chosen = matches.first()
                            deviceManager.placePhoneCall(chosen.phoneNumber)
                            finalReply = "Calling ${chosen.name} now."
                        } else if (!deviceManager.checkPermissions().contactsGranted) {
                            finalReply = "Please allow Contacts access in Jarvis Control Hub to call $query."
                        } else {
                            finalReply = "I couldn't find $query in your contacts."
                        }
                    }
                    JarvisActionType.SEND_MESSAGE -> {
                        prepareBgMessageConfirmation(
                            recipientQuery = directive.target,
                            body = directive.secondaryTarget,
                            contacts = contacts,
                            fromOffScreen = fromOffScreen,
                            memRepo = memRepo
                        )
                        return@launch
                    }
                    JarvisActionType.OPEN_APP -> {
                        if (directive.target.isNotBlank()) {
                            val ok = deviceManager.launchAppByName(directive.target)
                            if (!ok) finalReply = "I couldn't find ${directive.target} installed."
                        }
                    }
                    JarvisActionType.DEVICE_CONTROL -> {
                        if (directive.deviceCommand.isNotBlank()) {
                            deviceManager.executeDeviceCommand(directive.deviceCommand)
                        }
                    }
                    JarvisActionType.WEB_ANSWER -> Unit
                    JarvisActionType.BUILD_PROJECT -> {
                        finalReply = "Opening Forge to build your ${directive.target}."
                        launchMainWithEvent(OverlayGestureEvent.ExecuteSuggestion(effectiveText))
                    }
                    JarvisActionType.SCREEN_VISION -> {
                        openPanelAndReact()
                        return@launch
                    }
                    else -> Unit
                }

                val shouldUseWebEngine = directive.action == JarvisActionType.WEB_ANSWER ||
                    (directive.action == JarvisActionType.NONE && looksLikeOpenQuestionBg(effectiveText))
                if (shouldUseWebEngine) {
                    if (!panelExpanded && floatingRoot != null && !isScreenCurrentlyOff) {
                        expandVoiceQaPanel(initialPrompt = effectiveText)
                    }
                    var spokenCursor = 0
                    var anySpoken = false
                    startServiceStreamingSpeech()
                    val webRes = aiRepository.answerWithLiveWebKnowledge(
                        userQuestion = effectiveText,
                        recentMemories = recentMemories,
                        pinnedFacts = pinnedFacts,
                        screenContext = snap,
                        voiceLanguageMode = langMode,
                        onStreamingText = { partial ->
                            if (panelExpanded) {
                                panelBodyText?.text = partial.take(600)
                            }
                            val boundary = nextBgSpeakableBoundary(partial, spokenCursor)
                            if (boundary > spokenCursor) {
                                val seg = partial.substring(spokenCursor, boundary)
                                spokenCursor = boundary
                                val cleanSeg = cleanTextForSpeech(seg, langMode)
                                if (cleanSeg.isNotBlank()) {
                                    enqueueServiceStreamingSentence(cleanSeg)
                                    anySpoken = true
                                }
                            }
                        }
                    )
                    finalReply = webRes.text
                    JarvisRuntimeBus.setOverlayFunnySuggestions(webRes.funnySuggestions)
                    if (panelExpanded) {
                        panelHeaderBadge?.text = when {
                            JarvisRuntimeBus.chatGptVoiceModeActive.value -> "CHATGPT VOICE • LIVE"
                            fromOffScreen -> "OFF-SCREEN ANSWER"
                            else -> "JARVIS VOICE"
                        }
                        panelHeaderBadge?.setTextColor(Color.parseColor("#00E5FF"))
                        panelBodyText?.text = finalReply.take(700)
                        renderOverlaySuggestions(webRes.funnySuggestions, isFunny = true)
                    }
                    try {
                        memRepo.logMemoryTurn(
                            speaker = MemorySpeaker.JARVIS,
                            text = finalReply.take(3950),
                            contextApp = if (fromOffScreen) "Off-Screen Answer" else snap.appLabel,
                            actionType = JarvisActionType.NONE
                        )
                    } catch (_: Exception) {
                    }
                    val tailText = if (!anySpoken) {
                        cleanTextForSpeech(finalReply, langMode)
                    } else if (spokenCursor < finalReply.length) {
                        cleanTextForSpeech(finalReply.substring(spokenCursor), langMode)
                    } else {
                        ""
                    }
                    finishServiceStreamingSpeech(tailText) {
                        val shouldReloop = JarvisRuntimeBus.chatGptVoiceModeActive.value ||
                            continuousOffScreenFlagFallback(fromOffScreen)
                        if (shouldReloop &&
                            hasMicPermission() &&
                            !JarvisRuntimeBus.incomingCall.value.isRinging &&
                            !JarvisRuntimeBus.isMuted.value
                        ) {
                            startBackgroundVoiceListening(
                                continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen)
                            )
                        }
                    }
                    return@launch
                }

                if (panelExpanded) {
                    panelHeaderBadge?.text = when {
                        JarvisRuntimeBus.chatGptVoiceModeActive.value -> "CHATGPT VOICE"
                        fromOffScreen -> "OFF-SCREEN ANSWER"
                        else -> "JARVIS VOICE"
                    }
                    panelHeaderBadge?.setTextColor(Color.parseColor("#00E5FF"))
                    panelBodyText?.text = finalReply.take(700)
                }

                try {
                    memRepo.logMemoryTurn(
                        speaker = MemorySpeaker.JARVIS,
                        text = finalReply.take(3950),
                        contextApp = if (fromOffScreen) "Off-Screen Answer" else snap.appLabel,
                        actionType = JarvisActionType.NONE
                    )
                } catch (_: Exception) {
                }

                speakServiceText(cleanTextForSpeech(finalReply, langMode)) {
                    val shouldReloop = JarvisRuntimeBus.chatGptVoiceModeActive.value ||
                        continuousOffScreenFlagFallback(fromOffScreen)
                    if (shouldReloop &&
                        hasMicPermission() &&
                        !JarvisRuntimeBus.incomingCall.value.isRinging &&
                        !JarvisRuntimeBus.isMuted.value
                    ) {
                        startBackgroundVoiceListening(
                            continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen)
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Off-screen voice query failed", e)
                val errMsg = e.localizedMessage ?: "I couldn't process that right now."
                if (panelExpanded) panelBodyText?.text = errMsg
                speakServiceText(errMsg)
            }
        }
    }

    private suspend fun prepareBgMessageConfirmation(
        recipientQuery: String,
        body: String,
        contacts: List<DeviceContact>,
        fromOffScreen: Boolean,
        memRepo: MemoryRepository
    ) {
        val cleanRecipient = recipientQuery.trim()
        val cleanBody = body.trim()
        val langMode = JarvisRuntimeBus.voiceLanguageMode.value
        val isHindi = langMode == VoiceLanguageMode.HINDI
        val matches = if (cleanRecipient.isNotEmpty()) {
            deviceManager.findMatchingContacts(cleanRecipient, contacts)
        } else {
            emptyList()
        }
        val chosen = matches.firstOrNull()
        val displayRecipient = chosen?.name ?: cleanRecipient.ifBlank { "contact" }
        val draft = MessageDraft(
            id = UUID.randomUUID().toString(),
            recipientName = displayRecipient,
            phoneNumber = chosen?.phoneNumber.orEmpty(),
            body = cleanBody,
            awaitingContactMatch = chosen == null && matches.size > 1
        )
        JarvisRuntimeBus.setPendingMessageDraft(draft)

        val preview = cleanBody.take(120)
        val promptMsg = when {
            cleanBody.isBlank() && isHindi ->
                "सर, $displayRecipient को क्या मैसेज भेजना है? बस बोलें।"
            cleanBody.isBlank() ->
                "Sir, what message should I send to $displayRecipient?"
            isHindi ->
                "सर, क्या मैं $displayRecipient को यह मैसेज भेज दूँ: \"$preview\"? हाँ बोलेंगे तो भेज दूँगा।"
            else ->
                "Sir, shall I send this to $displayRecipient: \"$preview\"? Say yes to send or no to cancel."
        }

        if (floatingRoot != null && !isScreenCurrentlyOff) {
            expandBgMessageConfirmPanel(draft, promptMsg)
        } else if (panelExpanded) {
            panelHeaderBadge?.text = "CONFIRM SEND"
            panelBodyText?.text = promptMsg
        }

        try {
            memRepo.logMemoryTurn(
                speaker = MemorySpeaker.JARVIS,
                text = promptMsg,
                contextApp = "Messaging",
                actionType = JarvisActionType.SEND_MESSAGE
            )
        } catch (_: Exception) {
        }

        speakServiceText(promptMsg) {
            if (hasMicPermission() &&
                !JarvisRuntimeBus.incomingCall.value.isRinging &&
                !JarvisRuntimeBus.isMuted.value
            ) {
                startBackgroundVoiceListening(
                    continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen)
                )
            }
        }
    }

    private suspend fun confirmAndDispatchBgMessageDraft(memRepo: MemoryRepository) {
        val draft = JarvisRuntimeBus.pendingMessageDraft.value ?: return
        val isHindi = JarvisRuntimeBus.voiceLanguageMode.value == VoiceLanguageMode.HINDI
        if (draft.body.isBlank()) {
            val ask = if (isHindi) "सर, पहले मैसेज बोलें।" else "Your message is empty, Sir. What would you like me to write?"
            if (panelExpanded) panelBodyText?.text = ask
            speakServiceText(ask) {
                if (hasMicPermission() && !JarvisRuntimeBus.incomingCall.value.isRinging) {
                    startBackgroundVoiceListening(continuousOffScreen = false)
                }
            }
            return
        }
        val opened = deviceManager.openSmsComposer(draft.phoneNumber, draft.body)
        val recipientLabel = draft.recipientName.ifBlank { draft.phoneNumber.ifBlank { "recipient" } }
        val reply = if (opened) {
            JarvisRuntimeBus.setPendingMessageDraft(null)
            if (isHindi) "जी सर! $recipientLabel को यह मैसेज भेज रहा हूँ।" else "Yes Sir! Sending this to $recipientLabel now."
        } else {
            "No SMS app available on this device to send messages."
        }
        if (panelExpanded) {
            panelHeaderBadge?.text = "MESSAGE SENT"
            panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
            panelBodyText?.text = reply
            suggestionsContainer?.removeAllViews()
        }
        try {
            memRepo.logMemoryTurn(
                speaker = MemorySpeaker.JARVIS,
                text = "Confirmed & dispatched SMS to $recipientLabel: \"${draft.body}\"",
                contextApp = "Messaging",
                actionType = JarvisActionType.SEND_MESSAGE
            )
        } catch (_: Exception) {
        }
        speakServiceText(reply)
    }

    private suspend fun cancelBgMessageDraft(fromOffScreen: Boolean, memRepo: MemoryRepository) {
        JarvisRuntimeBus.setPendingMessageDraft(null)
        val isHindi = JarvisRuntimeBus.voiceLanguageMode.value == VoiceLanguageMode.HINDI
        val reply = if (isHindi) "ठीक है सर, मैंने मैसेज भेजना रद्द कर दिया।" else "Okay Sir, I cancelled sending that message."
        if (panelExpanded) {
            panelHeaderBadge?.text = "CANCELLED"
            panelHeaderBadge?.setTextColor(Color.parseColor("#9FB3CC"))
            panelBodyText?.text = reply
            suggestionsContainer?.removeAllViews()
        }
        try {
            memRepo.logMemoryTurn(
                speaker = MemorySpeaker.JARVIS,
                text = reply,
                contextApp = "Messaging",
                actionType = JarvisActionType.NONE
            )
        } catch (_: Exception) {
        }
        speakServiceText(reply) {
            if (JarvisRuntimeBus.chatGptVoiceModeActive.value &&
                hasMicPermission() &&
                !JarvisRuntimeBus.incomingCall.value.isRinging &&
                !JarvisRuntimeBus.isMuted.value
            ) {
                startBackgroundVoiceListening(
                    continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen)
                )
            }
        }
    }

    private fun expandBgMessageConfirmPanel(draft: MessageDraft, promptText: String) {
        val panel = reactionPanel ?: return
        val density = resources.displayMetrics.density
        panelExpanded = true
        panel.visibility = View.VISIBLE
        panel.background = buildPanelDrawable(density, isFunny = false)
        val who = draft.recipientName.ifBlank { draft.phoneNumber.ifBlank { "contact" } }
        panelHeaderBadge?.text = "SEND TO ${who.uppercase()}?"
        panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
        panelBodyText?.text = promptText

        val sugBox = suggestionsContainer ?: return
        sugBox.removeAllViews()

        if (draft.body.isNotBlank()) {
            val yesChip = createMiniActionChip("✓ Yes, Send to $who", "#06101D", "#2EE6A6", density) {
                serviceScope.launch {
                    confirmAndDispatchBgMessageDraft(MemoryRepository(applicationContext))
                }
            }
            sugBox.addView(
                yesChip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (5 * density).toInt() }
            )
        }
        val cancelChip = createMiniActionChip("✕ Cancel", "#FFB4AB", "#3A161A", density) {
            serviceScope.launch {
                cancelBgMessageDraft(false, MemoryRepository(applicationContext))
            }
        }
        sugBox.addView(
            cancelChip,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (5 * density).toInt() }
        )
        snapToScreenEdge()
    }

    private fun cleanTextForSpeech(raw: String, langMode: VoiceLanguageMode): String {
        val isHindi = raw.any { it in '\u0900'..'\u097F' } || langMode == VoiceLanguageMode.HINDI
        val codeReplacement = if (isHindi) " स्क्रीन पर कोड तैयार है। " else " Code is ready on screen. "
        val clean = raw
            .replace(Regex("```[\\s\\S]*?```"), codeReplacement)
            .replace(Regex("\\*\\*|__|`|#+\\s*"), "")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.length <= 600) return clean
        val cut = maxOf(clean.lastIndexOf('.', 600), clean.lastIndexOf('।', 600))
        return if (cut > 150) clean.substring(0, cut + 1) else clean.take(600)
    }

    private fun resolveBestCallerName(phoneNumber: String?): String? {
        val voiceSaved = try {
            voiceCommandStore.loadVoiceSavedContactsSync()
        } catch (_: Exception) {
            emptyList()
        }
        val direct = deviceManager.resolveCallerName(phoneNumber, voiceSaved)
        if (!direct.isNullOrBlank()) return direct

        val snap = JarvisRuntimeBus.screenContext.value
        val pkgLower = snap.packageName.lowercase()
        val isDialerScreen = pkgLower.contains("dialer") ||
            pkgLower.contains("telecom") ||
            pkgLower.contains("incallui") ||
            pkgLower.contains("phone") ||
            pkgLower.contains("truecaller")
        if (isDialerScreen) {
            val ignored = setOf(
                "incoming call", "answer", "decline", "reject", "swipe up to answer",
                "remind me", "message", "call", "ringing", "mobile", "hd"
            )
            return snap.visibleTexts.firstOrNull { line ->
                val clean = line.trim().lowercase()
                clean.length >= 2 && clean !in ignored && !clean.contains("swipe")
            }
        }
        return null
    }

    private fun announceIncomingCallIfStillRinging() {
        val state = JarvisRuntimeBus.incomingCall.value
        if (!state.isRinging || state.announced) return
        if (!JarvisRuntimeBus.isBackgroundServiceRunning.value) return

        val resolvedName = state.callerName.ifBlank { resolveBestCallerName(state.phoneNumber).orEmpty() }
        JarvisRuntimeBus.updateIncomingCall(state.copy(callerName = resolvedName, announced = true))

        val displayCaller = when {
            resolvedName.isNotBlank() -> resolvedName
            state.phoneNumber.isNotBlank() -> state.phoneNumber
            else -> "Unknown caller"
        }

        if (JarvisRuntimeBus.announceIncomingCallsEnabled.value) {
            ensureOverlayIfPermitted()
            syncOverlayVisibilityForAppState(forceShow = true)
            showIncomingCallInPanel(displayCaller, state.phoneNumber)

            val langMode = JarvisRuntimeBus.voiceLanguageMode.value
            val announcement = if (langMode == VoiceLanguageMode.HINDI) {
                "$displayCaller का कॉल आ रहा है। कॉल उठाने के लिए बोलें 'पिक माय कॉल'।"
            } else {
                "$displayCaller is calling you. Say 'Jarvis pick my call' to answer."
            }

            if (JarvisRuntimeBus.askVoicePickupOnCallEnabled.value && hasMicPermission()) {
                speakServiceText(announcement) {
                    if (JarvisRuntimeBus.incomingCall.value.isRinging && hasMicPermission()) {
                        startBackgroundVoiceListening(continuousOffScreen = false)
                    }
                }
            } else {
                speakServiceText(announcement)
            }

            serviceScope.launch {
                try {
                    MemoryRepository(applicationContext).logMemoryTurn(
                        speaker = MemorySpeaker.JARVIS,
                        text = "Incoming call from $displayCaller",
                        contextApp = "Caller ID",
                        actionType = JarvisActionType.CALL_CONTACT
                    )
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun showIncomingCallInPanel(callerLabel: String, phoneNumber: String) {
        val panel = reactionPanel ?: return
        val density = resources.displayMetrics.density
        showingIncomingCallPanel = true
        panelExpanded = true
        panel.visibility = View.VISIBLE
        panel.background = buildPanelDrawable(density, isFunny = false)

        panelHeaderBadge?.text = "INCOMING CALL"
        panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
        panelBodyText?.text = buildString {
            append("$callerLabel is calling you.")
            if (phoneNumber.isNotBlank() && phoneNumber != callerLabel) {
                append("\n$phoneNumber")
            }
            append("\n\nTap Pick Call or say \"Jarvis pick my call\".")
        }

        val sugBox = suggestionsContainer ?: return
        sugBox.removeAllViews()

        val pickChip = createMiniActionChip("✓ Pick Call (Answer)", "#06101D", "#2EE6A6", density) {
            performIncomingCallAnswerFromService()
        }
        val declineChip = createMiniActionChip("✕ Decline Call", "#FFB4AB", "#3A161A", density) {
            performIncomingCallDeclineFromService()
        }
        sugBox.addView(
            pickChip,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4 * density).toInt() }
        )
        sugBox.addView(
            declineChip,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6 * density).toInt() }
        )
        snapToScreenEdge()
    }

    private fun performIncomingCallAnswerFromService(): String {
        pendingQueuedSpeech = null
        tts?.stop()
        stopBackgroundVoiceListening()
        val callerLabel = JarvisRuntimeBus.incomingCall.value.let { call ->
            call.callerName.ifBlank { call.phoneNumber.ifBlank { "caller" } }
        }
        return when (deviceManager.answerIncomingCall()) {
            CallControlResult.SUCCESS -> {
                showingIncomingCallPanel = false
                JarvisRuntimeBus.updateIncomingCall(IncomingCallState())
                collapsePanel()
                syncOverlayVisibilityForAppState()
                "Answered incoming call from $callerLabel."
            }
            CallControlResult.PERMISSION_REQUIRED -> {
                val msg = "Please allow 'Answer Phone Calls' permission in Jarvis Control Hub so I can pick up your calls."
                if (panelExpanded) panelBodyText?.text = msg
                speakServiceText(msg)
                launchMainWithEvent(OverlayGestureEvent.OpenMainHud)
                msg
            }
            CallControlResult.UNSUPPORTED_ANDROID_VERSION -> {
                val msg = "Automatic call pickup requires Android 8.0 or newer."
                if (panelExpanded) panelBodyText?.text = msg
                speakServiceText(msg)
                msg
            }
            CallControlResult.FAILED -> {
                val msg = "Could not answer the call right now."
                if (panelExpanded) panelBodyText?.text = msg
                speakServiceText(msg)
                msg
            }
        }
    }

    private fun performIncomingCallDeclineFromService(): String {
        pendingQueuedSpeech = null
        tts?.stop()
        stopBackgroundVoiceListening()
        return when (deviceManager.declineIncomingCall()) {
            CallControlResult.SUCCESS -> {
                showingIncomingCallPanel = false
                JarvisRuntimeBus.updateIncomingCall(IncomingCallState())
                collapsePanel()
                syncOverlayVisibilityForAppState()
                val msg = "Declined incoming call."
                speakServiceText(msg)
                msg
            }
            CallControlResult.PERMISSION_REQUIRED -> {
                val msg = "Please allow 'Answer Phone Calls' permission in Jarvis Control Hub first."
                if (panelExpanded) panelBodyText?.text = msg
                speakServiceText(msg)
                msg
            }
            CallControlResult.UNSUPPORTED_ANDROID_VERSION -> {
                val msg = "Call decline requires Android 9.0 or newer."
                if (panelExpanded) panelBodyText?.text = msg
                speakServiceText(msg)
                msg
            }
            CallControlResult.FAILED -> {
                showingIncomingCallPanel = false
                collapsePanel()
                val msg = "Could not decline the call."
                speakServiceText(msg)
                msg
            }
        }
    }

    private fun looksLikeDirectFastBgQuery(text: String): Boolean {
        val lower = text.trim().lowercase()
        val actions = listOf(
            "call ", "phone ", "dial ", "ring ",
            "open ", "launch ", "kholo",
            "hologram", "3d ", "build a ", "create a game", "create an app",
            "remember ", "yaad rakhna", "my screen", "watch screen",
            "go back", "go home", "notifications", "recents", "settings"
        )
        if (actions.any { it in lower }) return false
        return looksLikeOpenQuestionBg(text) ||
            lower.contains("joke") || lower.contains("funny") ||
            lower.contains("roast") || lower.contains("code") ||
            lower.contains("python") || lower.contains("kotlin") ||
            lower.contains("chutkula")
    }

    private fun nextBgSpeakableBoundary(fullText: String, fromIndex: Int): Int {
        if (fromIndex >= fullText.length) return fromIndex
        val openFencesBefore = Regex("```").findAll(fullText.substring(0, fromIndex)).count()
        var inCodeFence = (openFencesBefore % 2 == 1)
        var idx = fromIndex
        while (idx < fullText.length) {
            if (idx + 2 < fullText.length && fullText.startsWith("```", idx)) {
                inCodeFence = !inCodeFence
                idx += 3
                continue
            }
            if (!inCodeFence) {
                val ch = fullText[idx]
                if ((ch == '.' || ch == '!' || ch == '?' || ch == '।' || ch == '\n') && (idx - fromIndex) >= 18) {
                    val next = fullText.getOrNull(idx + 1)
                    if (next == null || next.isWhitespace() || ch == '\n') return idx + 1
                }
            }
            idx++
        }
        return fromIndex
    }

    private fun startServiceStreamingSpeech() {
        mainHandler.post {
            hasQueuedBgStreamChunk = false
            activeBgUtteranceIds.clear()
            finalBgUtteranceId = null
            pendingQueuedSpeech = null
            pendingServiceSpeechAfterInit = null
            tts?.stop()
        }
    }

    private fun enqueueServiceStreamingSentence(cleanSentence: String) {
        if (cleanSentence.isEmpty() || JarvisRuntimeBus.isMuted.value) return
        mainHandler.post {
            val engine = tts
            if (!ttsReady || engine == null) {
                val prev = pendingServiceSpeechAfterInit?.first.orEmpty()
                pendingServiceSpeechAfterInit = listOf(prev, cleanSentence).filter { it.isNotBlank() }.joinToString(" ") to pendingQueuedSpeech
                return@post
            }
            applyServiceTtsLocaleForText(cleanSentence)
            engine.setPitch(0.96f)
            engine.setSpeechRate(1.15f)
            val id = UUID.randomUUID().toString()
            activeBgUtteranceIds.add(id)
            val mode = if (!hasQueuedBgStreamChunk) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            hasQueuedBgStreamChunk = true
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
            }
            engine.speak(cleanSentence, mode, params, id)
        }
    }

    private fun finishServiceStreamingSpeech(
        tailClean: String,
        onAllFinished: (() -> Unit)? = null
    ) {
        if (JarvisRuntimeBus.isMuted.value) return
        mainHandler.post {
            pendingQueuedSpeech = onAllFinished
            val engine = tts
            if (!ttsReady || engine == null) {
                if (tailClean.isNotEmpty() || pendingServiceSpeechAfterInit != null) {
                    val prev = pendingServiceSpeechAfterInit?.first.orEmpty()
                    val combined = listOf(prev, tailClean).filter { it.isNotBlank() }.joinToString(" ")
                    pendingServiceSpeechAfterInit = combined to pendingQueuedSpeech
                } else {
                    val next = pendingQueuedSpeech
                    pendingQueuedSpeech = null
                    next?.invoke()
                }
                return@post
            }
            if (tailClean.isNotEmpty()) {
                applyServiceTtsLocaleForText(tailClean)
                engine.setPitch(0.96f)
                engine.setSpeechRate(1.15f)
                val id = UUID.randomUUID().toString()
                val mode = if (!hasQueuedBgStreamChunk) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                hasQueuedBgStreamChunk = true
                finalBgUtteranceId = id
                activeBgUtteranceIds.add(id)
                val params = Bundle().apply {
                    putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
                }
                engine.speak(tailClean, mode, params, id)
            } else if (activeBgUtteranceIds.isNotEmpty()) {
                finalBgUtteranceId = activeBgUtteranceIds.last()
            } else {
                val next = pendingQueuedSpeech
                pendingQueuedSpeech = null
                if (next != null) {
                    next.invoke()
                } else if (isScreenCurrentlyOff && offScreenLoopActive && JarvisRuntimeBus.screenOffVoiceEnabled.value) {
                    mainHandler.postDelayed({
                        if (isScreenCurrentlyOff && offScreenLoopActive) {
                            startBackgroundVoiceListening(continuousOffScreen = true)
                        }
                    }, 350L)
                }
            }
        }
    }

    private fun continuousOffScreenFlagFallback(fromOffScreen: Boolean): Boolean =
        fromOffScreen && isScreenCurrentlyOff && offScreenLoopActive

    private fun looksLikeOpenQuestionBg(text: String): Boolean {
        val lower = text.trim().lowercase()
        if (lower.endsWith("?")) return true
        val starters = listOf(
            "what ", "who ", "when ", "where ", "why ", "how ",
            "which ", "explain ", "tell me", "news", "latest",
            "define ", "compare ", "write ", "summarize ", "is ", "are ", "can you",
            "kya ", "kaun ", "kab ", "kahan ", "kyon ", "kaise ", "batao", "samjhao"
        )
        return starters.any { lower.startsWith(it) || " $it" in lower }
    }

    private fun speakServiceText(text: String, onFinished: (() -> Unit)? = null) {
        val clean = text.trim()
        if (clean.isEmpty() || JarvisRuntimeBus.isMuted.value) {
            onFinished?.invoke()
            return
        }
        pendingBgSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingBgSpeakRunnable = null
        val elapsedSinceMic = System.currentTimeMillis() - lastBgMicReleaseMs
        if (elapsedSinceMic in 0L..120L) {
            val delayedTask = Runnable {
                pendingBgSpeakRunnable = null
                speakServiceInternalNow(clean, onFinished)
            }
            pendingBgSpeakRunnable = delayedTask
            mainHandler.postDelayed(delayedTask, 130L - elapsedSinceMic)
            return
        }
        speakServiceInternalNow(clean, onFinished)
    }

    private fun speakServiceInternalNow(clean: String, onFinished: (() -> Unit)? = null) {
        val engine = tts
        if (engine == null) initServiceTts()
        if (!ttsReady || engine == null) {
            pendingServiceSpeechAfterInit = clean to onFinished
            return
        }
        pendingServiceSpeechAfterInit = null
        hasQueuedBgStreamChunk = false
        activeBgUtteranceIds.clear()
        applyServiceTtsLocaleForText(clean)
        engine.setPitch(0.96f)
        engine.setSpeechRate(1.15f)
        pendingQueuedSpeech = onFinished
        val id = UUID.randomUUID().toString()
        finalBgUtteranceId = id
        activeBgUtteranceIds.add(id)
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
        }
        val res = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, id)
        if (res == TextToSpeech.ERROR) {
            activeBgUtteranceIds.remove(id)
            finalBgUtteranceId = null
            val next = pendingQueuedSpeech
            pendingQueuedSpeech = null
            next?.invoke()
        }
    }

    private fun startForegroundWithType(includeMediaProjection: Boolean) {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (hasMicPermission()) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (includeMediaProjection) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var type = 0
            if (hasMicPermission()) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (includeMediaProjection) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            if (type != 0) {
                startForeground(NOTIFICATION_ID, notification, type)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun refreshForegroundNotification() {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID, buildNotification())
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val reactIntent = Intent(this, JarvisBackgroundService::class.java).apply {
            action = ACTION_TRIGGER_REACTION
        }
        val reactPending = PendingIntent.getService(
            this,
            1,
            reactIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isListeningNow = JarvisRuntimeBus.isBackgroundListening.value
        val voiceActionIntent = Intent(this, JarvisBackgroundService::class.java).apply {
            action = if (isListeningNow) ACTION_STOP_LISTENING else ACTION_ASK_VOICE_BG
        }
        val askVoicePending = PendingIntent.getService(
            this,
            2,
            voiceActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, JarvisBackgroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            3,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusSummary = buildString {
            append(if (isListeningNow) "Mic Active" else "Floating Orb Ready")
            if (JarvisRuntimeBus.isMuted.value) append(" • Muted")
            if (JarvisRuntimeBus.screenOffVoiceEnabled.value) append(" • Screen-Off On")
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(statusSummary)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, "Watch Screen", reactPending)
            .addAction(0, if (isListeningNow) "Stop Mic" else "Ask Voice", askVoicePending)
            .addAction(0, "Stop BG", stopPending)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun syncOverlayVisibilityForAppState(forceShow: Boolean = false): Boolean {
        if (JarvisRuntimeBus.userPausedBackground.value) {
            removeOverlay()
            JarvisRuntimeBus.setBackgroundRunning(running = false, overlayVisible = false)
            return false
        }
        val root = floatingRoot ?: return false
        val hideInsideApp = JarvisRuntimeBus.sideGestureOtherAppsOnly.value &&
            JarvisRuntimeBus.isAppInForeground.value &&
            !forceShow

        if (hideInsideApp) {
            collapsePanel()
            root.visibility = View.GONE
            JarvisRuntimeBus.setBackgroundRunning(running = true, overlayVisible = false)
            return false
        } else {
            root.visibility = View.VISIBLE
            snapToScreenEdge()
            JarvisRuntimeBus.setBackgroundRunning(running = true, overlayVisible = true)
            return true
        }
    }

    private fun ensureOverlayIfPermitted(): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            removeOverlay()
            return false
        }
        if (floatingRoot != null) return true

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val density = resources.displayMetrics.density
        val screenWidth = resources.displayMetrics.widthPixels

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val orbSize = (58 * density).toInt()
        val orb = JarvisFloatingOrbView(this).apply {
            elevation = 10f * density
            setMode(JarvisRuntimeBus.orbVisualMode.value)
        }
        floatingOrbView = orb

        val panelWidth = minOf((280 * density).toInt(), (screenWidth * 0.72f).toInt())
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(
                (14 * density).toInt(),
                (12 * density).toInt(),
                (14 * density).toInt(),
                (12 * density).toInt()
            )
            elevation = 14f * density
            background = buildPanelDrawable(density, isFunny = false)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBadge = TextView(this).apply {
            text = "JARVIS FLOATING ORB"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00E5FF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(this).apply {
            text = "✕"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#9FB3CC"))
            setPadding((8 * density).toInt(), (2 * density).toInt(), (4 * density).toInt(), (2 * density).toInt())
            setOnClickListener { collapsePanel() }
        }
        headerRow.addView(titleBadge)
        headerRow.addView(closeBtn)
        panelHeaderBadge = titleBadge
        panel.addView(headerRow)

        val bodyText = TextView(this).apply {
            text = "Swipe orb inward/up for live Voice Q&A, swipe down for Funny Suggestions, or hold for quick panel."
            textSize = 12.5f
            maxLines = 9
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#ECF4FF"))
            setLineSpacing(2f * density, 1f)
            setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
        }
        panelBodyText = bodyText
        panel.addView(bodyText)

        val sugContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        suggestionsContainer = sugContainer
        panel.addView(sugContainer)

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * density).toInt(), 0, 0)
        }
        val btnWatchAgain = createMiniActionChip("Watch", "#00E5FF", "#162A45", density) {
            openPanelAndReact()
        }
        val btnAskBg = createMiniActionChip("Ask", "#2EE6A6", "#162A45", density) {
            JarvisRuntimeBus.setChatGptVoiceModeActive(true)
            expandVoiceQaPanel()
            startBackgroundVoiceListening(continuousOffScreen = false)
        }
        val btnFunny = createMiniActionChip("Funny", "#FFB020", "#2A1F0D", density) {
            runFunnySuggestionsInOverlay(speakAloud = true, autoListenAfter = false)
        }
        val btnHud = createMiniActionChip("HUD", "#ECF4FF", "#162A45", density) {
            collapsePanel()
            launchMainWithEvent(OverlayGestureEvent.OpenMainHud)
        }
        actionsRow.addView(
            btnWatchAgain,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (5 * density).toInt()
            }
        )
        actionsRow.addView(
            btnAskBg,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f).apply {
                marginEnd = (5 * density).toInt()
            }
        )
        actionsRow.addView(
            btnFunny,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (5 * density).toInt()
            }
        )
        actionsRow.addView(
            btnHud,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f)
        )
        panel.addView(actionsRow)
        reactionPanel = panel

        container.addView(
            panel,
            LinearLayout.LayoutParams(panelWidth, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (8 * density).toInt()
            }
        )
        container.addView(orb, LinearLayout.LayoutParams(orbSize, orbSize))

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth - orbSize - (4 * density).toInt()).coerceAtLeast(0)
            y = (260 * density).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var downTimeMs = 0L
        var dragMoved = false
        var swipeTriggered = false
        var longPressTriggered = false

        val longPressRunnable = Runnable {
            longPressTriggered = true
            pendingSingleTapRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingSingleTapRunnable = null
            if (panelExpanded) {
                collapsePanel()
            } else {
                expandQuickPanelWithoutScan()
            }
        }

        orb.setOnTouchListener { _, event ->
            val swipeThreshold = 34f * density
            val verticalFlickThreshold = 42f * density
            val dragMoveThreshold = 10f * density
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    downTimeMs = System.currentTimeMillis()
                    dragMoved = false
                    swipeTriggered = false
                    longPressTriggered = false
                    mainHandler.postDelayed(longPressRunnable, 480L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY

                    val isInwardSwipe = if (dockedRight) {
                        dx < -swipeThreshold && abs(dy) < 52f * density
                    } else {
                        dx > swipeThreshold && abs(dy) < 52f * density
                    }

                    if (!panelExpanded && isInwardSwipe && !swipeTriggered) {
                        swipeTriggered = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        pendingSingleTapRunnable?.let { mainHandler.removeCallbacks(it) }
                        pendingSingleTapRunnable = null
                        executeConfiguredOrbGesture(JarvisRuntimeBus.orbGesturePrefs.value.swipeAction)
                        return@setOnTouchListener true
                    }

                    if (!swipeTriggered && (abs(dx) > dragMoveThreshold || abs(dy) > dragMoveThreshold)) {
                        dragMoved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        val maxY = (resources.displayMetrics.heightPixels - (120 * density).toInt()).coerceAtLeast(100)
                        params.y = (initialY + dy.toInt()).coerceIn((48 * density).toInt(), maxY)
                        if (!panelExpanded) {
                            val maxX = (resources.displayMetrics.widthPixels - orbSize).coerceAtLeast(0)
                            params.x = (initialX + dx.toInt()).coerceIn(0, maxX)
                        }
                        try {
                            wm.updateViewLayout(container, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    val elapsedMs = System.currentTimeMillis() - downTimeMs

                    val isQuickVerticalFlick = !panelExpanded &&
                        !swipeTriggered &&
                        !longPressTriggered &&
                        event.action == MotionEvent.ACTION_UP &&
                        elapsedMs <= 280L &&
                        abs(dy) > verticalFlickThreshold &&
                        abs(dy) > abs(dx) * 1.35f

                    if (isQuickVerticalFlick) {
                        params.x = initialX
                        params.y = initialY
                        try {
                            wm.updateViewLayout(container, params)
                        } catch (_: Exception) {
                        }
                        if (dy < 0f) {
                            // Quick Swipe Up -> Start ChatGPT Voice Q&A inside active app
                            JarvisRuntimeBus.setChatGptVoiceModeActive(true)
                            expandVoiceQaPanel()
                            startBackgroundVoiceListening(continuousOffScreen = false)
                        } else {
                            // Quick Swipe Down -> Instant Funny Suggestions + Laugh in active app
                            runFunnySuggestionsInOverlay(speakAloud = true, autoListenAfter = false)
                        }
                        return@setOnTouchListener true
                    }

                    if (!swipeTriggered && !dragMoved && !longPressTriggered) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapUpTimeMs <= 240L) {
                            // Double-tap recognized
                            lastTapUpTimeMs = 0L
                            pendingSingleTapRunnable?.let { mainHandler.removeCallbacks(it) }
                            pendingSingleTapRunnable = null
                            executeConfiguredOrbGesture(JarvisRuntimeBus.orbGesturePrefs.value.doubleTapAction)
                        } else {
                            lastTapUpTimeMs = now
                            val singleTask = Runnable {
                                pendingSingleTapRunnable = null
                                if (panelExpanded) {
                                    collapsePanel()
                                } else {
                                    executeConfiguredOrbGesture(JarvisRuntimeBus.orbGesturePrefs.value.tapAction)
                                }
                            }
                            pendingSingleTapRunnable = singleTask
                            mainHandler.postDelayed(singleTask, 250L)
                        }
                    } else if (dragMoved && !panelExpanded) {
                        val centerOrbX = params.x + orbSize / 2
                        dockedRight = centerOrbX >= resources.displayMetrics.widthPixels / 2
                        applyDockSideLayout()
                        snapToScreenEdge()
                    }
                    true
                }
                else -> false
            }
        }

        return try {
            wm.addView(container, params)
            floatingRoot = container
            layoutParams = params
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed adding floating Jarvis orb", e)
            false
        }
    }

    private fun executeConfiguredOrbGesture(action: OrbGestureAction) {
        when (action) {
            OrbGestureAction.OPEN_ASSISTANT -> {
                collapsePanel()
                launchMainWithEvent(OverlayGestureEvent.OpenMainHud)
            }
            OrbGestureAction.WAKE_VOICE -> {
                JarvisRuntimeBus.setChatGptVoiceModeActive(true)
                expandVoiceQaPanel()
                startBackgroundVoiceListening(continuousOffScreen = false)
            }
            OrbGestureAction.WATCH_SCREEN -> {
                openPanelAndReact()
            }
            OrbGestureAction.FUNNY_SUGGESTIONS -> {
                runFunnySuggestionsInOverlay(speakAloud = true, autoListenAfter = false)
            }
            OrbGestureAction.OPEN_MESSAGING -> {
                collapsePanel()
                launchMainWithEvent(OverlayGestureEvent.OpenMessaging)
            }
            OrbGestureAction.TOGGLE_MUTE -> {
                val nowMuted = !JarvisRuntimeBus.isMuted.value
                JarvisRuntimeBus.setMuted(nowMuted)
                if (nowMuted) {
                    pendingQueuedSpeech = null
                    tts?.stop()
                } else {
                    speakServiceText("Voice unmuted.")
                }
                refreshForegroundNotification()
                JarvisRuntimeBus.emitGestureEvent(OverlayGestureEvent.ToggleMute)
            }
        }
    }

    private fun applyDockSideLayout() {
        val container = floatingRoot ?: return
        val orb = floatingOrbView ?: return
        val panel = reactionPanel ?: return
        val density = resources.displayMetrics.density
        val orbSize = (58 * density).toInt()
        val panelWidth = minOf((280 * density).toInt(), (resources.displayMetrics.widthPixels * 0.72f).toInt())

        container.removeAllViews()
        if (dockedRight) {
            container.addView(
                panel,
                LinearLayout.LayoutParams(panelWidth, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = (8 * density).toInt()
                }
            )
            container.addView(orb, LinearLayout.LayoutParams(orbSize, orbSize))
        } else {
            container.addView(orb, LinearLayout.LayoutParams(orbSize, orbSize))
            container.addView(
                panel,
                LinearLayout.LayoutParams(panelWidth, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = (8 * density).toInt()
                }
            )
        }
    }

    private fun snapToScreenEdge() {
        val wm = windowManager ?: return
        val root = floatingRoot ?: return
        val params = layoutParams ?: return
        val density = resources.displayMetrics.density
        val screenWidth = resources.displayMetrics.widthPixels
        val orbSize = (58 * density).toInt()
        val edgePad = (4 * density).toInt()
        val panelWidth = minOf((280 * density).toInt(), (screenWidth * 0.72f).toInt())
        val gap = (8 * density).toInt()

        params.x = if (dockedRight) {
            val totalWidth = if (panelExpanded) orbSize + gap + panelWidth + edgePad else orbSize + edgePad
            (screenWidth - totalWidth).coerceAtLeast(0)
        } else {
            edgePad
        }
        try {
            wm.updateViewLayout(root, params)
        } catch (_: Exception) {
        }
    }

    private fun expandVoiceQaPanel(initialPrompt: String? = null) {
        val panel = reactionPanel ?: return
        val density = resources.displayMetrics.density
        panelExpanded = true
        panel.visibility = View.VISIBLE
        panel.background = buildPanelDrawable(density, isFunny = false)
        val appLabel = JarvisRuntimeBus.screenContext.value.appLabel
            .takeIf { it.isNotBlank() && it != "Jarvis Core" } ?: "Any App"
        panelHeaderBadge?.text = "CHATGPT VOICE • ${appLabel.uppercase()}"
        panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
        panelBodyText?.text = if (!initialPrompt.isNullOrBlank()) {
            "You: \"$initialPrompt\"\n\nThinking..."
        } else {
            "Speak your question aloud—I'll answer right here and suggest funny follow-ups!"
        }
        val existing = JarvisRuntimeBus.overlayFunnySuggestions.value.ifEmpty {
            listOf(
                "Give me 3 funny suggestions",
                "Explain what's on my screen simply",
                "Roast this app humorously"
            )
        }
        renderOverlaySuggestions(existing, isFunny = true)
        snapToScreenEdge()
    }

    private fun expandQuickPanelWithoutScan() {
        val panel = reactionPanel ?: return
        panelExpanded = true
        panel.visibility = View.VISIBLE
        val cached = JarvisRuntimeBus.latestReaction.value
        if (cached != null) {
            renderReactionInPanel(cached)
        } else {
            panelHeaderBadge?.text = "JARVIS ANY-APP HUB"
            panelHeaderBadge?.setTextColor(Color.parseColor("#00E5FF"))
            panel.background = buildPanelDrawable(resources.displayMetrics.density, isFunny = false)
            panelBodyText?.text = "Tap Ask for live Voice Q&A, Funny for witty ideas, or Watch to scan your screen."
            val quickIdeas = JarvisRuntimeBus.overlayFunnySuggestions.value.ifEmpty {
                listOf(
                    "Give me 3 funny suggestions",
                    "Tell me a quick brain-teaser or joke",
                    "Start all Jarvis features"
                )
            }
            renderOverlaySuggestions(quickIdeas, isFunny = true)
        }
        snapToScreenEdge()
    }

    private fun collapsePanel() {
        panelExpanded = false
        reactionPanel?.visibility = View.GONE
        snapToScreenEdge()
    }

    private fun openPanelAndReact() {
        val panel = reactionPanel
        if (panel == null) {
            captureScreenBitmap { bitmap ->
                runReactionAnalysis(bitmap)
            }
            return
        }
        val density = resources.displayMetrics.density
        panelExpanded = true
        panel.visibility = View.VISIBLE
        panel.background = buildPanelDrawable(density, isFunny = false)

        val currentApp = JarvisRuntimeBus.screenContext.value.appLabel
            .takeIf { it.isNotBlank() && it != "Jarvis Core" } ?: "your screen"

        panelHeaderBadge?.text = "WATCHING ${currentApp.uppercase()}..."
        panelHeaderBadge?.setTextColor(Color.parseColor("#00E5FF"))
        panelBodyText?.text = "Scanning what you're watching right now..."
        suggestionsContainer?.removeAllViews()
        snapToScreenEdge()

        captureScreenBitmap { bitmap ->
            runReactionAnalysis(bitmap)
        }
    }

    private fun runReactionAnalysis(bitmap: Bitmap?) {
        activeReactionJob?.cancel()
        activeReactionJob = serviceScope.launch {
            val snapshot = JarvisRuntimeBus.screenContext.value
            val appLabel = snapshot.appLabel.takeIf { it.isNotBlank() } ?: "Active Screen"
            val langMode = JarvisRuntimeBus.voiceLanguageMode.value

            if (bitmap == null && snapshot.visibleTexts.isEmpty()) {
                val needPermMsg = "Allow Screen Cast or App Reader in Jarvis Vision once so I can watch your screen, laugh, and react!"
                panelHeaderBadge?.text = "VISION PERMISSION NEEDED"
                panelHeaderBadge?.setTextColor(Color.parseColor("#FFB020"))
                panelBodyText?.text = needPermMsg
                suggestionsContainer?.removeAllViews()
                val density = resources.displayMetrics.density
                val chip = createMiniActionChip("Enable Screen Vision →", "#06101D", "#00E5FF", density) {
                    collapsePanel()
                    launchMainWithEvent(OverlayGestureEvent.ScanCurrentScreen)
                }
                suggestionsContainer?.addView(chip)
                snapToScreenEdge()
                speakServiceText(needPermMsg)
                return@launch
            }

            try {
                val result = aiRepository.reactToScreen(
                    bitmap = bitmap,
                    appLabel = appLabel,
                    visibleTextLines = snapshot.visibleTexts,
                    voiceLanguageMode = langMode
                )
                JarvisRuntimeBus.updateLatestReaction(result)
                renderReactionInPanel(result)
                speakReactionInService(result)
                logReactionLocally(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Inline screen reaction failed", e)
                val errMsg = e.localizedMessage
                    ?: "Couldn't read screen right now. Check Screen Cast or App Reader permission in Jarvis."
                panelHeaderBadge?.text = "VISION NOTICE"
                panelHeaderBadge?.setTextColor(Color.parseColor("#FFB020"))
                panelBodyText?.text = errMsg
                speakServiceText(errMsg)
            }
        }
    }

    private fun renderReactionInPanel(result: ScreenReactionResult) {
        val panel = reactionPanel ?: return
        val density = resources.displayMetrics.density

        panel.background = buildPanelDrawable(density, isFunny = result.isFunny)

        if (result.isFunny) {
            panelHeaderBadge?.text = "FUNNY ${result.appLabel.uppercase()}"
            panelHeaderBadge?.setTextColor(Color.parseColor("#FFB020"))
        } else {
            panelHeaderBadge?.text = "${result.mood.name} • ${result.appLabel.uppercase()}"
            panelHeaderBadge?.setTextColor(Color.parseColor("#00E5FF"))
        }

        val combinedText = buildString {
            if (result.laughLine.isNotBlank()) {
                append(result.laughLine)
                if (result.reaction.isNotBlank()) append("\n\n")
            }
            append(result.reaction)
        }.trim()
        panelBodyText?.text = combinedText

        JarvisRuntimeBus.setOverlayFunnySuggestions(result.suggestions)
        renderOverlaySuggestions(result.suggestions, isFunny = result.isFunny)
    }

    private fun renderOverlaySuggestions(suggestions: List<String>, isFunny: Boolean) {
        val sugBox = suggestionsContainer ?: return
        val density = resources.displayMetrics.density
        sugBox.removeAllViews()
        suggestions.take(3).forEach { suggestion ->
            val chip = TextView(this).apply {
                text = "✦ $suggestion"
                textSize = 11.5f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.parseColor("#ECF4FF"))
                setPadding(
                    (10 * density).toInt(),
                    (7 * density).toInt(),
                    (10 * density).toInt(),
                    (7 * density).toInt()
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 12f * density
                    setColor(Color.parseColor("#182B47"))
                    setStroke(
                        (1f * density).toInt(),
                        if (isFunny) Color.parseColor("#66FFB020") else Color.parseColor("#5500E5FF")
                    )
                }
                setOnClickListener {
                    val lowerSug = suggestion.lowercase()
                    val opensInternalStudio = lowerSug.contains("hologram") ||
                        lowerSug.contains("forge") ||
                        lowerSug.contains("build a") ||
                        lowerSug.contains("control hub")
                    if (opensInternalStudio) {
                        collapsePanel()
                        launchMainWithEvent(OverlayGestureEvent.ExecuteSuggestion(suggestion))
                    } else {
                        // Execute & answer right inside the current app overlay without leaving!
                        handleBackgroundSpokenQuery(suggestion, fromOffScreen = false)
                    }
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (5 * density).toInt()
            }
            sugBox.addView(chip, lp)
        }
        snapToScreenEdge()
    }

    private fun runFunnySuggestionsInOverlay(
        speakAloud: Boolean = true,
        autoListenAfter: Boolean = false
    ) {
        val panel = reactionPanel
        val density = resources.displayMetrics.density
        if (panel != null) {
            panelExpanded = true
            panel.visibility = View.VISIBLE
            panel.background = buildPanelDrawable(density, isFunny = true)
            panelHeaderBadge?.text = "COOKING FUNNY IDEAS..."
            panelHeaderBadge?.setTextColor(Color.parseColor("#FFB020"))
            panelBodyText?.text = "Cooking up something witty for this moment..."
            suggestionsContainer?.removeAllViews()
            snapToScreenEdge()
        }

        activeReactionJob?.cancel()
        activeReactionJob = serviceScope.launch {
            val snap = JarvisRuntimeBus.screenContext.value
            val langMode = JarvisRuntimeBus.voiceLanguageMode.value
            val appLabel = snap.appLabel.takeIf { it.isNotBlank() && it != "Jarvis Core" } ?: "your screen"
            val bundle: FunnySuggestionBundle = aiRepository.generateFunnySuggestions(
                appLabel = appLabel,
                visibleTextLines = snap.visibleTexts,
                voiceLanguageMode = langMode
            )
            JarvisRuntimeBus.setOverlayFunnySuggestions(bundle.suggestions)
            if (reactionPanel != null) {
                panelExpanded = true
                reactionPanel?.visibility = View.VISIBLE
                reactionPanel?.background = buildPanelDrawable(density, isFunny = true)
                panelHeaderBadge?.text = "FUNNY IDEAS • ${appLabel.uppercase()}"
                panelHeaderBadge?.setTextColor(Color.parseColor("#FFB020"))
                panelBodyText?.text = buildString {
                    append(bundle.laughOpener)
                    if (bundle.suggestions.isNotEmpty()) {
                        append("\n\nTap any suggestion below:")
                    }
                }
                renderOverlaySuggestions(bundle.suggestions, isFunny = true)
            }
            if (speakAloud) {
                val topIdea = bundle.suggestions.firstOrNull().orEmpty()
                val speech = listOf(bundle.laughOpener, topIdea).filter { it.isNotBlank() }.joinToString(" ")
                speakServiceText(speech) {
                    if (autoListenAfter &&
                        hasMicPermission() &&
                        !JarvisRuntimeBus.incomingCall.value.isRinging &&
                        !JarvisRuntimeBus.isMuted.value
                    ) {
                        startBackgroundVoiceListening(continuousOffScreen = false)
                    }
                }
            }
        }
    }

    private suspend fun handleBgFeatureToggle(
        feature: JarvisFeatureKind,
        enable: Boolean,
        fromOffScreen: Boolean,
        memRepo: MemoryRepository
    ) {
        val langMode = JarvisRuntimeBus.voiceLanguageMode.value
        val isHindi = langMode == VoiceLanguageMode.HINDI
        var shouldListenAfter = JarvisRuntimeBus.chatGptVoiceModeActive.value ||
            continuousOffScreenFlagFallback(fromOffScreen)

        val reply = when (feature) {
            JarvisFeatureKind.VOICE_ANSWER_MODE -> {
                JarvisRuntimeBus.setChatGptVoiceModeActive(enable)
                shouldListenAfter = enable && !JarvisRuntimeBus.isMuted.value
                if (enable && floatingRoot != null && !isScreenCurrentlyOff) {
                    expandVoiceQaPanel()
                }
                if (isHindi) {
                    if (enable) "लाइव चैटजीपीटी वॉइस मोड चालू है बॉस! पूछो क्या जानना है?" else "लाइव वॉइस मोड बंद कर दिया।"
                } else {
                    if (enable) "Live ChatGPT Voice Mode is ON, boss! Ask me anything." else "Live Voice Mode stopped."
                }
            }
            JarvisFeatureKind.FLOATING_ORB_BG -> {
                if (enable) {
                    JarvisRuntimeBus.setUserPausedBackground(false)
                    ensureOverlayIfPermitted()
                    syncOverlayVisibilityForAppState(forceShow = true)
                    if (isHindi) "फ्लोटिंग ऑर्ब चालू कर दिया है!" else "Floating orb is ON!"
                } else {
                    if (isHindi) "बैकग्राउंड ऑर्ब बंद कर रहा हूँ।" else "Stopping background orb."
                }
            }
            JarvisFeatureKind.SCREEN_OFF_VOICE -> {
                JarvisRuntimeBus.setScreenOffVoiceEnabled(enable)
                if (isHindi) {
                    if (enable) "स्क्रीन बंद वॉइस लिसनिंग चालू है।" else "स्क्रीन बंद वॉइस लिसनिंग बंद कर दी।"
                } else {
                    if (enable) "Screen-off voice listening turned ON." else "Screen-off voice listening turned OFF."
                }
            }
            JarvisFeatureKind.WAKE_WORD -> {
                JarvisRuntimeBus.setWakeWordEnabled(enable)
                if (isHindi) {
                    if (enable) "'जार्विस' वेक वर्ड चालू है।" else "'जार्विस' वेक वर्ड बंद कर दिया।"
                } else {
                    if (enable) "Wake word 'Jarvis' turned ON." else "Wake word turned OFF."
                }
            }
            JarvisFeatureKind.VOICE_MUTE -> {
                JarvisRuntimeBus.setMuted(enable)
                refreshForegroundNotification()
                if (enable) {
                    pendingQueuedSpeech = null
                    tts?.stop()
                    shouldListenAfter = false
                    if (isHindi) "आवाज म्यूट कर दी।" else "Voice muted."
                } else {
                    if (isHindi) "आवाज वापस चालू है बॉस!" else "Voice is back ON!"
                }
            }
            JarvisFeatureKind.CALL_ANNOUNCER -> {
                JarvisRuntimeBus.setAnnounceIncomingCallsEnabled(enable)
                if (isHindi) {
                    if (enable) "कॉलर नेम अनाउंसर चालू कर दिया।" else "कॉलर अनाउंसर बंद कर दिया।"
                } else {
                    if (enable) "Incoming caller announcer turned ON." else "Incoming caller announcer turned OFF."
                }
            }
            JarvisFeatureKind.ALL_FEATURES -> {
                if (enable) {
                    JarvisRuntimeBus.setUserPausedBackground(false)
                    JarvisRuntimeBus.setWakeWordEnabled(true)
                    JarvisRuntimeBus.setScreenOffVoiceEnabled(true)
                    JarvisRuntimeBus.setAnnounceIncomingCallsEnabled(true)
                    JarvisRuntimeBus.setAskVoicePickupOnCallEnabled(true)
                    JarvisRuntimeBus.setMuted(false)
                    JarvisRuntimeBus.setChatGptVoiceModeActive(true)
                    ensureOverlayIfPermitted()
                    syncOverlayVisibilityForAppState(forceShow = true)
                    if (!isScreenCurrentlyOff && floatingRoot != null) {
                        expandVoiceQaPanel()
                    }
                    shouldListenAfter = true
                    if (isHindi) {
                        "बूम! सारे फीचर चालू हो गए—लाइव वॉइस, ऑर्ब जेस्चर, वेक वर्ड और कॉलर अनाउंसर!"
                    } else {
                        "Boom! All Jarvis features activated—live ChatGPT voice, floating orb gestures, wake word, and caller announcer!"
                    }
                } else {
                    JarvisRuntimeBus.setChatGptVoiceModeActive(false)
                    shouldListenAfter = false
                    if (isHindi) "सारे बैकग्राउंड फीचर बंद कर दिए।" else "Deactivating Jarvis background features."
                }
            }
        }

        if (panelExpanded) {
            panelHeaderBadge?.text = "FEATURE CONTROL"
            panelHeaderBadge?.setTextColor(Color.parseColor("#2EE6A6"))
            panelBodyText?.text = reply
        }
        try {
            memRepo.logMemoryTurn(
                speaker = MemorySpeaker.JARVIS,
                text = reply,
                contextApp = "Feature Control",
                actionType = JarvisActionType.NONE
            )
        } catch (_: Exception) {
        }

        if ((feature == JarvisFeatureKind.FLOATING_ORB_BG || feature == JarvisFeatureKind.ALL_FEATURES) && !enable) {
            JarvisRuntimeBus.setUserPausedBackground(true)
            speakServiceText(reply) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }

        speakServiceText(reply) {
            if (shouldListenAfter && hasMicPermission() && !JarvisRuntimeBus.incomingCall.value.isRinging) {
                startBackgroundVoiceListening(continuousOffScreen = continuousOffScreenFlagFallback(fromOffScreen))
            }
        }
    }

    private fun handleBgOpenHubFeature(nav: JarvisFeatureNav, langMode: VoiceLanguageMode) {
        val isHindi = langMode == VoiceLanguageMode.HINDI
        val reply = when (nav) {
            JarvisFeatureNav.HOLOGRAM_STUDIO -> if (isHindi) "3D होलोग्राम स्टूडियो खोल रहा हूँ!" else "Opening 3D Hologram Studio!"
            JarvisFeatureNav.FORGE_STUDIO -> if (isHindi) "गेम और ऐप फोर्ज खोल रहा हूँ!" else "Opening Game & App Forge!"
            JarvisFeatureNav.SCREEN_VISION -> if (isHindi) "स्क्रीन विज़न खोल रहा हूँ!" else "Opening Screen Vision!"
            JarvisFeatureNav.MEMORY_VAULT -> if (isHindi) "मेमोरी वॉल्ट खोल रहा हूँ!" else "Opening Memory Vault!"
            JarvisFeatureNav.CONTROL_HUB -> if (isHindi) "कंट्रोल हब खोल रहा हूँ!" else "Opening Control Hub!"
            JarvisFeatureNav.MESSAGING -> if (isHindi) "मैसेजिंग खोल रहा हूँ!" else "Opening Messaging!"
            JarvisFeatureNav.CORE_CHAT -> if (isHindi) "जार्विस होम खोल रहा हूँ!" else "Opening Jarvis HUD!"
        }
        val commandText = when (nav) {
            JarvisFeatureNav.HOLOGRAM_STUDIO -> "open hologram studio"
            JarvisFeatureNav.FORGE_STUDIO -> "open game forge"
            JarvisFeatureNav.SCREEN_VISION -> "open screen vision"
            JarvisFeatureNav.MEMORY_VAULT -> "open memory vault"
            JarvisFeatureNav.CONTROL_HUB -> "open control hub"
            JarvisFeatureNav.MESSAGING -> "open messaging"
            JarvisFeatureNav.CORE_CHAT -> "open home"
        }
        collapsePanel()
        speakServiceText(reply)
        launchMainWithEvent(OverlayGestureEvent.ExecuteSuggestion(commandText))
    }

    private fun applyServiceTtsLocaleForText(text: String) {
        val engine = tts ?: return
        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }
        val mode = JarvisRuntimeBus.voiceLanguageMode.value
        val wantHindi = mode == VoiceLanguageMode.HINDI ||
            (mode == VoiceLanguageMode.AUTO && hasDevanagari)
        if ((wantHindi && activeServiceTtsLang.startsWith("hi")) ||
            (!wantHindi && activeServiceTtsLang.startsWith("en"))
        ) {
            return
        }

        if (wantHindi) {
            val hiRes = engine.setLanguage(Locale.forLanguageTag("hi-IN"))
            if (hiRes != TextToSpeech.LANG_MISSING_DATA && hiRes != TextToSpeech.LANG_NOT_SUPPORTED) {
                activeServiceTtsLang = "hi-IN"
                return
            }
            val hiOnlyRes = engine.setLanguage(Locale.forLanguageTag("hi"))
            if (hiOnlyRes != TextToSpeech.LANG_MISSING_DATA && hiOnlyRes != TextToSpeech.LANG_NOT_SUPPORTED) {
                activeServiceTtsLang = "hi"
                return
            }
        }
        val usRes = engine.setLanguage(Locale.US)
        if (usRes != TextToSpeech.LANG_MISSING_DATA && usRes != TextToSpeech.LANG_NOT_SUPPORTED) {
            activeServiceTtsLang = "en-US"
            return
        }
        val ukRes = engine.setLanguage(Locale.UK)
        if (ukRes != TextToSpeech.LANG_MISSING_DATA && ukRes != TextToSpeech.LANG_NOT_SUPPORTED) {
            activeServiceTtsLang = "en-GB"
        } else {
            val defLocale = Locale.getDefault()
            engine.setLanguage(defLocale)
            activeServiceTtsLang = defLocale.toLanguageTag()
        }
    }

    private fun speakReactionInService(result: ScreenReactionResult) {
        val topSuggestion = result.suggestions.firstOrNull()
        val bodySpeech = buildString {
            if (result.reaction.isNotBlank()) append(result.reaction.trim())
            if (!topSuggestion.isNullOrBlank()) {
                if (isNotEmpty()) append(" ")
                val isHindi = result.reaction.any { it in '\u0900'..'\u097F' }
                append(if (isHindi) "सुझाव: " else "My suggestion: ")
                append(topSuggestion.trim())
            }
        }.trim()

        val laugh = result.laughLine.trim()
        val engine = tts
        if (engine == null) initServiceTts()
        if (!ttsReady || engine == null) {
            val combined = listOf(laugh, bodySpeech).filter { it.isNotBlank() }.joinToString(". ")
            if (combined.isNotEmpty()) {
                pendingServiceSpeechAfterInit = combined to null
            }
            return
        }

        if (laugh.isNotEmpty()) {
            applyServiceTtsLocaleForText(laugh)
            engine.setPitch(1.22f)
            engine.setSpeechRate(1.16f)
            val id = UUID.randomUUID().toString()
            activeBgUtteranceIds.clear()
            finalBgUtteranceId = id
            activeBgUtteranceIds.add(id)
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
            }
            val nextSpeech: (() -> Unit)? = if (bodySpeech.isNotEmpty()) {
                {
                    applyServiceTtsLocaleForText(bodySpeech)
                    engine.setPitch(0.96f)
                    engine.setSpeechRate(1.15f)
                    val bodyId = UUID.randomUUID().toString()
                    finalBgUtteranceId = bodyId
                    activeBgUtteranceIds.clear()
                    activeBgUtteranceIds.add(bodyId)
                    val bodyParams = Bundle().apply {
                        putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, bodyId)
                    }
                    engine.speak(bodySpeech, TextToSpeech.QUEUE_FLUSH, bodyParams, bodyId)
                }
            } else {
                null
            }
            pendingQueuedSpeech = nextSpeech
            val res = engine.speak(laugh, TextToSpeech.QUEUE_FLUSH, params, id)
            if (res == TextToSpeech.ERROR) {
                activeBgUtteranceIds.remove(id)
                finalBgUtteranceId = null
                val fallbackNext = pendingQueuedSpeech
                pendingQueuedSpeech = null
                fallbackNext?.invoke()
            }
        } else if (bodySpeech.isNotEmpty()) {
            speakServiceText(bodySpeech)
        }
    }

    private fun logReactionLocally(result: ScreenReactionResult) {
        serviceScope.launch {
            try {
                val repo = MemoryRepository(applicationContext)
                val summaryText = buildString {
                    if (result.laughLine.isNotBlank()) append("${result.laughLine} ")
                    append(result.reaction)
                    if (result.suggestions.isNotEmpty()) {
                        append(" | Suggestions: ${result.suggestions.joinToString("; ")}")
                    }
                }
                repo.logMemoryTurn(
                    speaker = MemorySpeaker.JARVIS,
                    text = summaryText.take(3950),
                    contextApp = result.appLabel,
                    actionType = JarvisActionType.SCREEN_VISION
                )
            } catch (e: Exception) {
                Log.w(TAG, "Background reaction memory save skipped", e)
            }
        }
    }

    private fun createMiniActionChip(
        label: String,
        textHex: String,
        bgHex: String,
        density: Float,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(textHex))
            setPadding(
                (6 * density).toInt(),
                (7 * density).toInt(),
                (6 * density).toInt(),
                (7 * density).toInt()
            )
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f * density
                setColor(Color.parseColor(bgHex))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun buildPanelDrawable(density: Float, isFunny: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 20f * density
            setColor(Color.parseColor("#F20B1526"))
            setStroke(
                (1.8f * density).toInt(),
                if (isFunny) Color.parseColor("#FFB020") else Color.parseColor("#00E5FF")
            )
        }
    }

    private fun removeOverlay() {
        pendingSingleTapRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSingleTapRunnable = null
        val view = floatingRoot ?: return
        try {
            windowManager?.removeView(view)
        } catch (_: Exception) {
        }
        floatingRoot = null
        floatingOrbView = null
        reactionPanel = null
        panelHeaderBadge = null
        panelBodyText = null
        suggestionsContainer = null
        layoutParams = null
        panelExpanded = false
    }

    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        stopProjection()
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = manager.getMediaProjection(resultCode, data) ?: return
        mediaProjection = projection

        val metrics: DisplayMetrics = resources.displayMetrics
        val width = (metrics.widthPixels / 2).coerceAtLeast(360)
        val height = (metrics.heightPixels / 2).coerceAtLeast(640)
        val dpi = metrics.densityDpi

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        virtualDisplay = projection.createVirtualDisplay(
            "JarvisScreenVision",
            width,
            height,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            mainHandler
        )
        JarvisRuntimeBus.setMediaProjectionActive(true)
    }

    private fun captureScreenBitmap(onReady: (Bitmap?) -> Unit) {
        val reader = imageReader
        if (reader != null) {
            val freshBmp = tryAcquireLatestBitmap(reader)
            if (freshBmp != null) {
                JarvisRuntimeBus.updateCapturedBitmap(freshBmp, source = "Live Side Projection")
                onReady(freshBmp)
                return
            }
            // Retry briefly in case a video frame is about to commit to the VirtualDisplay
            mainHandler.postDelayed({
                val retryBmp = imageReader?.let { tryAcquireLatestBitmap(it) }
                if (retryBmp != null) {
                    JarvisRuntimeBus.updateCapturedBitmap(retryBmp, source = "Live Side Projection")
                    onReady(retryBmp)
                } else {
                    captureViaAccessibilityOrCached(onReady)
                }
            }, 120L)
            return
        }

        captureViaAccessibilityOrCached(onReady)
    }

    private fun tryAcquireLatestBitmap(reader: ImageReader): Bitmap? {
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val rawBitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            rawBitmap.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height)
            if (cropped != rawBitmap) rawBitmap.recycle()
            scaleDownIfNeeded(cropped, maxDim = 960)
        } catch (e: Exception) {
            Log.w(TAG, "Failed extracting ImageReader frame", e)
            null
        } finally {
            image.close()
        }
    }

    private fun captureViaAccessibilityOrCached(onReady: (Bitmap?) -> Unit) {
        val acc = JarvisAccessibilityService.getInstance()
        if (acc != null) {
            acc.captureScreenIfSupported { bmp ->
                val finalBmp = bmp?.let { scaleDownIfNeeded(it, maxDim = 960) }
                if (finalBmp != null) {
                    JarvisRuntimeBus.updateCapturedBitmap(finalBmp, source = "Accessibility Side Vision")
                }
                onReady(finalBmp ?: JarvisRuntimeBus.screenContext.value.capturedBitmap)
            }
        } else {
            onReady(JarvisRuntimeBus.screenContext.value.capturedBitmap)
        }
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxDim: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= maxDim && h <= maxDim) return source
        val ratio = minOf(maxDim.toFloat() / w.toFloat(), maxDim.toFloat() / h.toFloat())
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
        if (scaled != source) source.recycle()
        return scaled
    }

    private fun launchMainWithEvent(event: OverlayGestureEvent) {
        JarvisRuntimeBus.emitGestureEvent(event)
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_GESTURE_EVENT, event::class.simpleName)
            if (event is OverlayGestureEvent.ExecuteSuggestion) {
                putExtra(EXTRA_SUGGESTION_TEXT, event.suggestion)
            }
        }
        startActivity(launchIntent)
    }

    private fun stopProjection() {
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null
        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null
        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null
        JarvisRuntimeBus.setMediaProjectionActive(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        offScreenLoopActive = false
        pendingScheduledWatchRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingScheduledWatchRunnable = null
        pendingCallAnnounceRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingCallAnnounceRunnable = null
        pendingBgSpeakRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingBgSpeakRunnable = null
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        try {
            unregisterReceiver(phoneStateReceiver)
        } catch (_: Exception) {
        }
        JarvisRuntimeBus.updateIncomingCall(IncomingCallState())
        stopBackgroundVoiceListening()
        releaseWakeLock()
        activeReactionJob?.cancel()
        activeVoiceJob?.cancel()
        serviceScope.cancel()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        stopProjection()
        removeOverlay()
        JarvisRuntimeBus.setBackgroundRunning(running = false, overlayVisible = false)
    }

    companion object {
        const val ACTION_START = "com.example.action.START_JARVIS"
        const val ACTION_STOP = "com.example.action.STOP_JARVIS"
        const val ACTION_WAKE_VOICE = "com.example.action.WAKE_VOICE"
        const val ACTION_ASK_VOICE_BG = "com.example.action.ASK_VOICE_BG"
        const val ACTION_STOP_LISTENING = "com.example.action.STOP_LISTENING"
        const val ACTION_TOGGLE_MUTE = "com.example.action.TOGGLE_MUTE"
        const val ACTION_SCAN_SCREEN = "com.example.action.SCAN_SCREEN"
        const val ACTION_TRIGGER_REACTION = "com.example.action.TRIGGER_REACTION"
        const val ACTION_SHOW_ON_BACK = "com.example.action.SHOW_ON_BACK"
        const val ACTION_SCHEDULE_WATCH = "com.example.action.SCHEDULE_WATCH"
        const val ACTION_SYNC_VISIBILITY = "com.example.action.SYNC_VISIBILITY"
        const val ACTION_ATTACH_PROJECTION = "com.example.action.ATTACH_PROJECTION"
        const val ACTION_ANSWER_CALL = "com.example.action.ANSWER_CALL"
        const val ACTION_DECLINE_CALL = "com.example.action.DECLINE_CALL"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_GESTURE_EVENT = "extra_gesture_event"
        const val EXTRA_SUGGESTION_TEXT = "extra_suggestion_text"

        fun stopListening(context: Context) {
            val intent = Intent(context, JarvisBackgroundService::class.java).apply {
                action = ACTION_STOP_LISTENING
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun start(context: Context) {
            val intent = Intent(context, JarvisBackgroundService::class.java).apply {
                action = ACTION_START
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start JarvisBackgroundService", e)
            }
        }

        fun showOnBack(context: Context) {
            val intent = Intent(context, JarvisBackgroundService::class.java).apply {
                action = ACTION_SHOW_ON_BACK
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to show side gesture on back", e)
            }
        }

        fun scheduleWatchAfterAppLaunch(context: Context) {
            val intent = Intent(context, JarvisBackgroundService::class.java).apply {
                action = ACTION_SCHEDULE_WATCH
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to schedule screen watch after app launch", e)
            }
        }

        fun syncVisibility(context: Context) {
            if (!JarvisRuntimeBus.isBackgroundServiceRunning.value) return
            val intent = Intent(context, JarvisBackgroundService::class.java).apply {
                action = ACTION_SYNC_VISIBILITY
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to sync side gesture visibility", e)
            }
        }

        fun triggerSideReaction(context: Context) {
            val intent = Intent(context, JarvisBackgroundService::class.java).apply {
                action = ACTION_TRIGGER_REACTION
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to trigger side reaction", e)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, JarvisBackgroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
