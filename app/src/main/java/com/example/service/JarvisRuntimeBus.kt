package com.example.service

import android.graphics.Bitmap
import com.example.data.model.IncomingCallState
import com.example.data.model.MessageDraft
import com.example.data.model.OrbGestureAction
import com.example.data.model.OrbGesturePreferences
import com.example.data.model.OrbVisualMode
import com.example.data.model.ScreenContextSnapshot
import com.example.data.model.ScreenReactionResult
import com.example.data.model.VoiceLanguageMode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface OverlayGestureEvent {
    data object WakeVoice : OverlayGestureEvent
    data object StartChatGptVoice : OverlayGestureEvent
    data object FunnySuggestions : OverlayGestureEvent
    data object ScanCurrentScreen : OverlayGestureEvent
    data object OpenMainHud : OverlayGestureEvent
    data object OpenMessaging : OverlayGestureEvent
    data object ToggleMute : OverlayGestureEvent
    data class ExecuteSuggestion(val suggestion: String) : OverlayGestureEvent
}

object JarvisRuntimeBus {
    private val _screenContext = MutableStateFlow(ScreenContextSnapshot())
    val screenContext: StateFlow<ScreenContextSnapshot> = _screenContext.asStateFlow()

    private val _isBackgroundServiceRunning = MutableStateFlow(false)
    val isBackgroundServiceRunning: StateFlow<Boolean> = _isBackgroundServiceRunning.asStateFlow()

    private val _isOverlayVisible = MutableStateFlow(false)
    val isOverlayVisible: StateFlow<Boolean> = _isOverlayVisible.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(true)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _sideGestureOtherAppsOnly = MutableStateFlow(true)
    val sideGestureOtherAppsOnly: StateFlow<Boolean> = _sideGestureOtherAppsOnly.asStateFlow()

    private val _latestReaction = MutableStateFlow<ScreenReactionResult?>(null)
    val latestReaction: StateFlow<ScreenReactionResult?> = _latestReaction.asStateFlow()

    private val _voiceLanguageMode = MutableStateFlow(VoiceLanguageMode.AUTO)
    val voiceLanguageMode: StateFlow<VoiceLanguageMode> = _voiceLanguageMode.asStateFlow()

    private val _screenOffVoiceEnabled = MutableStateFlow(true)
    val screenOffVoiceEnabled: StateFlow<Boolean> = _screenOffVoiceEnabled.asStateFlow()

    private val _wakeWordEnabled = MutableStateFlow(true)
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _orbVisualMode = MutableStateFlow(OrbVisualMode.IDLE)
    val orbVisualMode: StateFlow<OrbVisualMode> = _orbVisualMode.asStateFlow()

    private val _orbGesturePrefs = MutableStateFlow(OrbGesturePreferences())
    val orbGesturePrefs: StateFlow<OrbGesturePreferences> = _orbGesturePrefs.asStateFlow()

    private val _userPausedBackground = MutableStateFlow(true)
    val userPausedBackground: StateFlow<Boolean> = _userPausedBackground.asStateFlow()

    private val _isBackgroundListening = MutableStateFlow(false)
    val isBackgroundListening: StateFlow<Boolean> = _isBackgroundListening.asStateFlow()

    private val _isMediaProjectionActive = MutableStateFlow(false)
    val isMediaProjectionActive: StateFlow<Boolean> = _isMediaProjectionActive.asStateFlow()

    private val _isAccessibilityConnected = MutableStateFlow(false)
    val isAccessibilityConnected: StateFlow<Boolean> = _isAccessibilityConnected.asStateFlow()

    private val _incomingCall = MutableStateFlow(IncomingCallState())
    val incomingCall: StateFlow<IncomingCallState> = _incomingCall.asStateFlow()

    private val _announceIncomingCallsEnabled = MutableStateFlow(true)
    val announceIncomingCallsEnabled: StateFlow<Boolean> = _announceIncomingCallsEnabled.asStateFlow()

    private val _askVoicePickupOnCallEnabled = MutableStateFlow(true)
    val askVoicePickupOnCallEnabled: StateFlow<Boolean> = _askVoicePickupOnCallEnabled.asStateFlow()

    private val _chatGptVoiceModeActive = MutableStateFlow(false)
    val chatGptVoiceModeActive: StateFlow<Boolean> = _chatGptVoiceModeActive.asStateFlow()

    private val _overlayFunnySuggestions = MutableStateFlow<List<String>>(emptyList())
    val overlayFunnySuggestions: StateFlow<List<String>> = _overlayFunnySuggestions.asStateFlow()

    private val _pendingMessageDraft = MutableStateFlow<MessageDraft?>(null)
    val pendingMessageDraft: StateFlow<MessageDraft?> = _pendingMessageDraft.asStateFlow()

    private val _gestureEvents = MutableSharedFlow<OverlayGestureEvent>(extraBufferCapacity = 8)
    val gestureEvents: SharedFlow<OverlayGestureEvent> = _gestureEvents.asSharedFlow()

    fun updateForegroundAppContext(
        packageName: String,
        appLabel: String,
        visibleTexts: List<String>
    ) {
        val prev = _screenContext.value
        _screenContext.value = prev.copy(
            packageName = packageName,
            appLabel = appLabel,
            visibleTexts = visibleTexts,
            timestampMs = System.currentTimeMillis(),
            source = "Accessibility Live"
        )
    }

    fun updateCapturedBitmap(bitmap: Bitmap, appLabel: String? = null, source: String = "Screen Capture") {
        val prev = _screenContext.value
        _screenContext.value = prev.copy(
            appLabel = appLabel ?: prev.appLabel,
            capturedBitmap = bitmap,
            timestampMs = System.currentTimeMillis(),
            source = source
        )
    }

    fun setBackgroundRunning(running: Boolean, overlayVisible: Boolean) {
        _isBackgroundServiceRunning.value = running
        _isOverlayVisible.value = overlayVisible
    }

    fun setAppInForeground(inForeground: Boolean) {
        _isAppInForeground.value = inForeground
    }

    fun setSideGestureOtherAppsOnly(otherAppsOnly: Boolean) {
        _sideGestureOtherAppsOnly.value = otherAppsOnly
    }

    fun updateLatestReaction(reaction: ScreenReactionResult?) {
        _latestReaction.value = reaction
    }

    fun setVoiceLanguageMode(mode: VoiceLanguageMode) {
        _voiceLanguageMode.value = mode
    }

    fun setScreenOffVoiceEnabled(enabled: Boolean) {
        _screenOffVoiceEnabled.value = enabled
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        _wakeWordEnabled.value = enabled
    }

    fun setMuted(muted: Boolean) {
        _isMuted.value = muted
    }

    fun setOrbVisualMode(mode: OrbVisualMode) {
        _orbVisualMode.value = mode
    }

    fun setOrbGesturePrefs(prefs: OrbGesturePreferences) {
        _orbGesturePrefs.value = prefs
    }

    fun updateOrbGestureAction(
        tap: OrbGestureAction? = null,
        doubleTap: OrbGestureAction? = null,
        swipe: OrbGestureAction? = null
    ) {
        val cur = _orbGesturePrefs.value
        _orbGesturePrefs.value = cur.copy(
            tapAction = tap ?: cur.tapAction,
            doubleTapAction = doubleTap ?: cur.doubleTapAction,
            swipeAction = swipe ?: cur.swipeAction
        )
    }

    fun setUserPausedBackground(paused: Boolean) {
        _userPausedBackground.value = paused
    }

    fun setBackgroundListening(listening: Boolean) {
        _isBackgroundListening.value = listening
    }

    fun setMediaProjectionActive(active: Boolean) {
        _isMediaProjectionActive.value = active
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _isAccessibilityConnected.value = connected
    }

    fun updateIncomingCall(state: IncomingCallState) {
        _incomingCall.value = state
    }

    fun setAnnounceIncomingCallsEnabled(enabled: Boolean) {
        _announceIncomingCallsEnabled.value = enabled
    }

    fun setAskVoicePickupOnCallEnabled(enabled: Boolean) {
        _askVoicePickupOnCallEnabled.value = enabled
    }

    fun setChatGptVoiceModeActive(active: Boolean) {
        _chatGptVoiceModeActive.value = active
    }

    fun setOverlayFunnySuggestions(suggestions: List<String>) {
        _overlayFunnySuggestions.value = suggestions
    }

    fun setPendingMessageDraft(draft: MessageDraft?) {
        _pendingMessageDraft.value = draft
    }

    fun emitGestureEvent(event: OverlayGestureEvent) {
        _gestureEvents.tryEmit(event)
    }
}
