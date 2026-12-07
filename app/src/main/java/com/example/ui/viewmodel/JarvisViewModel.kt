package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.device.CallControlResult
import com.example.data.device.DeviceControlManager
import com.example.data.model.BuiltProject
import com.example.data.model.DeviceContact
import com.example.data.model.FactCategory
import com.example.data.model.HologramBuild
import com.example.data.model.HologramPart
import com.example.data.model.IncomingCallState
import com.example.data.model.JarvisActionType
import com.example.data.model.MemoryFact
import com.example.data.model.MemorySpeaker
import com.example.data.model.MemoryTurn
import com.example.data.model.MessageDraft
import com.example.data.model.OrbGestureAction
import com.example.data.model.OrbGesturePreferences
import com.example.data.model.OrbVisualMode
import com.example.data.model.PermissionStatusState
import com.example.data.model.ProductSearchResult
import com.example.data.model.ProductVariationItem
import com.example.data.model.ScreenContextSnapshot
import com.example.data.model.ScreenReactionResult
import com.example.data.model.UiState
import com.example.data.model.VoiceLanguageMode
import com.example.data.model.WebSourceCitation
import com.example.data.repository.JarvisAiRepository
import com.example.data.repository.MemoryRepository
import com.example.data.repository.ProjectForgeStore
import com.example.data.voice.JarvisFeatureKind
import com.example.data.voice.JarvisFeatureNav
import com.example.data.voice.JarvisVoiceEngine
import com.example.data.voice.SavedVoiceCommand
import com.example.data.voice.SavedVoiceCommandStore
import com.example.data.voice.VoiceSettings
import com.example.data.voice.VoiceShortcutMatch
import com.example.service.JarvisAccessibilityService
import com.example.service.JarvisBackgroundService
import com.example.service.JarvisRuntimeBus
import com.example.service.OverlayGestureEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

private const val TAG = "JarvisVM"

enum class JarvisTab {
    CORE,
    HOLOGRAM,
    SCREEN,
    MEMORY,
    CONTROL
}

sealed interface HdRenderState {
    data object Idle : HdRenderState
    data object Loading : HdRenderState
    data class Ready(val bitmap: Bitmap) : HdRenderState
    data class Error(val message: String) : HdRenderState
}

class JarvisViewModel(
    private val currentUserId: String,
    private val memoryRepository: MemoryRepository,
    private val aiRepository: JarvisAiRepository,
    private val deviceManager: DeviceControlManager,
    val voiceEngine: JarvisVoiceEngine,
    private val appContext: android.content.Context
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(JarvisTab.CORE)
    val selectedTab: StateFlow<JarvisTab> = _selectedTab.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _contacts = MutableStateFlow<List<DeviceContact>>(emptyList())
    val contacts: StateFlow<List<DeviceContact>> = _contacts.asStateFlow()

    private val _pendingContactMatches = MutableStateFlow<List<DeviceContact>>(emptyList())
    val pendingContactMatches: StateFlow<List<DeviceContact>> = _pendingContactMatches.asStateFlow()

    private val _permissions = MutableStateFlow(deviceManager.checkPermissions())
    val permissions: StateFlow<PermissionStatusState> = _permissions.asStateFlow()

    private val _activeHologram = MutableStateFlow<HologramBuild?>(null)
    val activeHologram: StateFlow<HologramBuild?> = _activeHologram.asStateFlow()

    private val _selectedPartId = MutableStateFlow<String?>(null)
    val selectedPartId: StateFlow<String?> = _selectedPartId.asStateFlow()

    private val _isGeneratingHologram = MutableStateFlow(false)
    val isGeneratingHologram: StateFlow<Boolean> = _isGeneratingHologram.asStateFlow()

    private val _isReplacingPart = MutableStateFlow(false)
    val isReplacingPart: StateFlow<Boolean> = _isReplacingPart.asStateFlow()

    private val _hdRenderState = MutableStateFlow<HdRenderState>(HdRenderState.Idle)
    val hdRenderState: StateFlow<HdRenderState> = _hdRenderState.asStateFlow()

    private val _screenAnalysisResult = MutableStateFlow<String?>(null)
    val screenAnalysisResult: StateFlow<String?> = _screenAnalysisResult.asStateFlow()

    private val _isAnalyzingScreen = MutableStateFlow(false)
    val isAnalyzingScreen: StateFlow<Boolean> = _isAnalyzingScreen.asStateFlow()

    private val _requestMicPermissionSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestMicPermissionSignal = _requestMicPermissionSignal.asSharedFlow()

    private val _requestOverlayPromptSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestOverlayPromptSignal = _requestOverlayPromptSignal.asSharedFlow()

    private val _requestContactCallPermissionSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestContactCallPermissionSignal = _requestContactCallPermissionSignal.asSharedFlow()

    private val _requestCallAnswerPermissionSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestCallAnswerPermissionSignal = _requestCallAnswerPermissionSignal.asSharedFlow()

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _latestWebSources = MutableStateFlow<List<WebSourceCitation>>(emptyList())
    val latestWebSources: StateFlow<List<WebSourceCitation>> = _latestWebSources.asStateFlow()

    private val _latestSearchQueries = MutableStateFlow<List<String>>(emptyList())
    val latestSearchQueries: StateFlow<List<String>> = _latestSearchQueries.asStateFlow()

    private val forgeStore by lazy { ProjectForgeStore(appContext, currentUserId) }
    private val voiceCommandStore by lazy { SavedVoiceCommandStore(appContext) }

    private val _savedVoiceCommands = MutableStateFlow<List<SavedVoiceCommand>>(voiceCommandStore.builtInCommands)
    val savedVoiceCommands: StateFlow<List<SavedVoiceCommand>> = _savedVoiceCommands.asStateFlow()

    private var pendingCallContactQuery: String? = null
    private var awaitingCallContactName: Boolean = false
    private var pendingAnswerIncomingCall: Boolean = false
    private var pendingDirectVoiceCallback: ((String) -> Unit)? = null
    private var lastCommandFromVoice: Boolean = false
    private var suppressAutoReloopOnce: Boolean = false

    private val _builtProjects = MutableStateFlow<List<BuiltProject>>(emptyList())
    val builtProjects: StateFlow<List<BuiltProject>> = _builtProjects.asStateFlow()

    private val _activeProject = MutableStateFlow<BuiltProject?>(null)
    val activeProject: StateFlow<BuiltProject?> = _activeProject.asStateFlow()

    private val _isBuildingProject = MutableStateFlow(false)
    val isBuildingProject: StateFlow<Boolean> = _isBuildingProject.asStateFlow()

    private val _showForgeStudio = MutableStateFlow(false)
    val showForgeStudio: StateFlow<Boolean> = _showForgeStudio.asStateFlow()

    val pendingMessageDraft: StateFlow<MessageDraft?> = JarvisRuntimeBus.pendingMessageDraft

    private val _pendingMessageContacts = MutableStateFlow<List<DeviceContact>>(emptyList())
    val pendingMessageContacts: StateFlow<List<DeviceContact>> = _pendingMessageContacts.asStateFlow()

    private val _productSearchResult = MutableStateFlow<ProductSearchResult?>(null)
    val productSearchResult: StateFlow<ProductSearchResult?> = _productSearchResult.asStateFlow()

    private val _isSearchingProducts = MutableStateFlow(false)
    val isSearchingProducts: StateFlow<Boolean> = _isSearchingProducts.asStateFlow()

    private val _selectedVariation = MutableStateFlow<ProductVariationItem?>(null)
    val selectedVariation: StateFlow<ProductVariationItem?> = _selectedVariation.asStateFlow()

    private val _funnySuggestions = MutableStateFlow<List<String>>(emptyList())
    val funnySuggestions: StateFlow<List<String>> = _funnySuggestions.asStateFlow()

    val chatGptVoiceMode: StateFlow<Boolean> = JarvisRuntimeBus.chatGptVoiceModeActive
    val screenContext: StateFlow<ScreenContextSnapshot> = JarvisRuntimeBus.screenContext
    val latestReaction: StateFlow<ScreenReactionResult?> = JarvisRuntimeBus.latestReaction
    val sideGestureOtherAppsOnly: StateFlow<Boolean> = JarvisRuntimeBus.sideGestureOtherAppsOnly
    val screenOffVoiceEnabled: StateFlow<Boolean> = JarvisRuntimeBus.screenOffVoiceEnabled
    val isBackgroundActive: StateFlow<Boolean> = JarvisRuntimeBus.isBackgroundServiceRunning
    val isBackgroundListening: StateFlow<Boolean> = JarvisRuntimeBus.isBackgroundListening
    val isOverlayVisible: StateFlow<Boolean> = JarvisRuntimeBus.isOverlayVisible
    val isMediaProjectionActive: StateFlow<Boolean> = JarvisRuntimeBus.isMediaProjectionActive
    val incomingCall: StateFlow<IncomingCallState> = JarvisRuntimeBus.incomingCall
    val announceIncomingCallsEnabled: StateFlow<Boolean> = JarvisRuntimeBus.announceIncomingCallsEnabled
    val askVoicePickupOnCallEnabled: StateFlow<Boolean> = JarvisRuntimeBus.askVoicePickupOnCallEnabled

    val voiceSettings: StateFlow<VoiceSettings> = voiceEngine.voiceSettingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), VoiceSettings())

    val memoriesState: StateFlow<UiState<List<MemoryTurn>>> =
        memoryRepository.observeMemories(currentUserId)
            .map<List<MemoryTurn>, UiState<List<MemoryTurn>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing memories", error)
                emit(UiState.Error(error.localizedMessage ?: "Failed to load memories"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val factsState: StateFlow<UiState<List<MemoryFact>>> =
        memoryRepository.observeFacts(currentUserId)
            .map<List<MemoryFact>, UiState<List<MemoryFact>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing facts", error)
                emit(UiState.Error(error.localizedMessage ?: "Failed to load facts"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val hologramsState: StateFlow<UiState<List<HologramBuild>>> =
        memoryRepository.observeHolograms(currentUserId)
            .map<List<HologramBuild>, UiState<List<HologramBuild>>> { builds ->
                if (_activeHologram.value == null && builds.isNotEmpty()) {
                    _activeHologram.value = builds.first()
                    _selectedPartId.value = builds.first().parts.firstOrNull()?.id
                }
                UiState.Success(builds)
            }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing holograms", error)
                emit(UiState.Error(error.localizedMessage ?: "Failed to load holograms"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    init {
        refreshPermissionsAndContacts()
        viewModelScope.launch {
            _savedVoiceCommands.value = voiceCommandStore.loadAllCommands()
        }
        viewModelScope.launch {
            val loaded = forgeStore.loadProjects()
            _builtProjects.value = loaded
            if (_activeProject.value == null && loaded.isNotEmpty()) {
                _activeProject.value = loaded.first()
            }
        }
        viewModelScope.launch {
            combine(
                voiceEngine.isListening,
                _isThinking,
                voiceEngine.isSpeaking,
                voiceSettings
            ) { listening, thinking, speaking, settings ->
                when {
                    listening -> OrbVisualMode.LISTENING
                    thinking -> OrbVisualMode.THINKING
                    speaking -> OrbVisualMode.SPEAKING
                    settings.isMuted -> OrbVisualMode.MUTED
                    else -> OrbVisualMode.IDLE
                }
            }.collect { mode ->
                JarvisRuntimeBus.setOrbVisualMode(mode)
            }
        }
        viewModelScope.launch {
            JarvisRuntimeBus.gestureEvents.collect { event ->
                when (event) {
                    OverlayGestureEvent.WakeVoice -> {
                        _selectedTab.value = JarvisTab.CORE
                        startVoiceInteraction()
                    }
                    OverlayGestureEvent.StartChatGptVoice -> {
                        _selectedTab.value = JarvisTab.CORE
                        startChatGptVoiceMode(fromVoice = true)
                    }
                    OverlayGestureEvent.FunnySuggestions -> {
                        _selectedTab.value = JarvisTab.CORE
                        triggerFunnySuggestions(fromVoice = true)
                    }
                    OverlayGestureEvent.ScanCurrentScreen -> {
                        _selectedTab.value = JarvisTab.SCREEN
                        analyzeCurrentScreen(null)
                    }
                    OverlayGestureEvent.OpenMainHud -> {
                        _selectedTab.value = JarvisTab.CORE
                    }
                    OverlayGestureEvent.OpenMessaging -> {
                        _selectedTab.value = JarvisTab.CORE
                        if (pendingMessageDraft.value == null) {
                            openBlankMessageComposer()
                        }
                    }
                    OverlayGestureEvent.ToggleMute -> {
                        val busMuted = JarvisRuntimeBus.isMuted.value
                        if (voiceSettings.value.isMuted != busMuted) {
                            voiceEngine.updateVoiceSettings(isMuted = busMuted)
                        }
                    }
                    is OverlayGestureEvent.ExecuteSuggestion -> {
                        _selectedTab.value = JarvisTab.CORE
                        submitCommand(event.suggestion)
                    }
                }
            }
        }
    }

    fun selectTab(tab: JarvisTab) {
        _selectedTab.value = tab
    }

    fun refreshPermissionsAndContacts() {
        _permissions.value = deviceManager.checkPermissions()
        viewModelScope.launch {
            _contacts.value = allSearchableContacts()
        }
    }

    private suspend fun allSearchableContacts(): List<DeviceContact> {
        val voiceSaved = voiceCommandStore.loadVoiceSavedContacts()
        val deviceContacts = deviceManager.loadContacts()
        val seen = mutableSetOf<String>()
        return buildList {
            (voiceSaved + deviceContacts).forEach { contact ->
                val key = "${contact.name.lowercase()}_${contact.phoneNumber.filter { it.isDigit() }}"
                if (seen.add(key)) add(contact)
            }
        }
    }

    fun requestIncomingCallPermissions() {
        _requestCallAnswerPermissionSignal.tryEmit(Unit)
    }

    fun toggleAnnounceIncomingCalls(enabled: Boolean) {
        JarvisRuntimeBus.setAnnounceIncomingCallsEnabled(enabled)
        if (enabled) {
            val perms = deviceManager.checkPermissions()
            if (!perms.phoneStateGranted || !perms.answerCallsGranted) {
                _requestCallAnswerPermissionSignal.tryEmit(Unit)
            }
        }
    }

    fun toggleAskVoicePickupOnCall(enabled: Boolean) {
        JarvisRuntimeBus.setAskVoicePickupOnCallEnabled(enabled)
        if (enabled) {
            val perms = deviceManager.checkPermissions()
            if (!perms.answerCallsGranted || !perms.phoneStateGranted) {
                _requestCallAnswerPermissionSignal.tryEmit(Unit)
            }
        }
    }

    fun onIncomingCallPermissionResult(granted: Boolean) {
        _permissions.value = deviceManager.checkPermissions()
        refreshPermissionsAndContacts()
        val shouldAnswerNow = pendingAnswerIncomingCall
        pendingAnswerIncomingCall = false
        if (shouldAnswerNow && granted && JarvisRuntimeBus.incomingCall.value.isRinging) {
            answerIncomingCallNow()
        } else if (granted) {
            _statusBanner.value = "Caller ID & call-answer permissions ready when Jarvis is active."
        }
    }

    fun answerIncomingCallNow(): String {
        voiceEngine.stopSpeaking()
        voiceEngine.stopListening()
        val callerLabel = incomingCall.value.let { call ->
            call.callerName.ifBlank { call.phoneNumber.ifBlank { "incoming caller" } }
        }
        val msg = when (deviceManager.answerIncomingCall()) {
            CallControlResult.SUCCESS -> {
                JarvisRuntimeBus.updateIncomingCall(IncomingCallState())
                "Answered incoming call from $callerLabel."
            }
            CallControlResult.PERMISSION_REQUIRED -> {
                pendingAnswerIncomingCall = true
                _requestCallAnswerPermissionSignal.tryEmit(Unit)
                "Please grant Answer Phone Calls permission so I can pick up your call."
            }
            CallControlResult.UNSUPPORTED_ANDROID_VERSION -> {
                "Call pickup requires Android 8.0 or newer."
            }
            CallControlResult.FAILED -> {
                "No ringing call could be answered right now."
            }
        }
        _statusBanner.value = msg
        return msg
    }

    fun declineIncomingCallNow(): String {
        voiceEngine.stopSpeaking()
        voiceEngine.stopListening()
        val msg = when (deviceManager.declineIncomingCall()) {
            CallControlResult.SUCCESS -> {
                JarvisRuntimeBus.updateIncomingCall(IncomingCallState())
                "Declined incoming call."
            }
            CallControlResult.PERMISSION_REQUIRED -> {
                _requestCallAnswerPermissionSignal.tryEmit(Unit)
                "Please grant Answer Phone Calls permission to decline calls."
            }
            CallControlResult.UNSUPPORTED_ANDROID_VERSION -> {
                "Call decline requires Android 9.0 or newer."
            }
            CallControlResult.FAILED -> {
                "Could not decline incoming call right now."
            }
        }
        _statusBanner.value = msg
        return msg
    }

    fun onContactsCallPermissionResult(granted: Boolean) {
        val pendingQuery = pendingCallContactQuery
        pendingCallContactQuery = null
        viewModelScope.launch {
            _permissions.value = deviceManager.checkPermissions()
            val merged = allSearchableContacts()
            _contacts.value = merged
            if (pendingQuery != null) {
                if (granted || deviceManager.checkPermissions().contactsGranted) {
                    val reply = executeVoiceCallContact(pendingQuery, merged)
                    _statusBanner.value = reply
                    memoryRepository.logMemoryTurn(
                        currentUserId,
                        MemorySpeaker.JARVIS,
                        reply,
                        contextApp = "Phone",
                        actionType = JarvisActionType.CALL_CONTACT
                    )
                    speakIfEnabled(reply)
                } else {
                    val msg = "Contacts permission was denied. You can say 'Jarvis save contact $pendingQuery' with a number, or allow Contacts in Control Hub."
                    _statusBanner.value = msg
                    speakIfEnabled(msg)
                }
            }
        }
    }

    fun addCustomVoiceCommand(triggerPhrase: String, mappedInstruction: String) {
        val cleanTrig = triggerPhrase.trim()
        val cleanInst = mappedInstruction.trim()
        if (cleanTrig.isEmpty() || cleanInst.isEmpty()) return
        viewModelScope.launch {
            _savedVoiceCommands.value = voiceCommandStore.saveCustomCommand(cleanTrig, cleanInst)
            val msg = "Saved voice command: \"$cleanTrig\"."
            _statusBanner.value = msg
            speakIfEnabled(msg)
        }
    }

    fun deleteCustomVoiceCommand(id: String) {
        viewModelScope.launch {
            _savedVoiceCommands.value = voiceCommandStore.deleteCustomCommand(id)
            speakReplyNow("Voice command removed.")
        }
    }

    fun saveVoiceContact(name: String, phoneNumber: String) {
        val cleanName = name.trim()
        val cleanNumber = phoneNumber.trim()
        if (cleanName.isEmpty() || cleanNumber.isEmpty()) return
        viewModelScope.launch {
            voiceCommandStore.saveVoiceContact(cleanName, cleanNumber)
            _contacts.value = allSearchableContacts()
            memoryRepository.saveFact(
                userId = currentUserId,
                fact = "Saved contact: $cleanName ($cleanNumber)",
                category = FactCategory.CONTACT,
                sourceText = "Voice Contact Save"
            )
            val msg = "Saved contact $cleanName. Say 'Jarvis call $cleanName' anytime."
            _statusBanner.value = msg
            speakIfEnabled(msg)
        }
    }

    fun notifyActivationRequired() {
        val msg = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
            "पहले ऊपर 'Activate Jarvis' बटन दबाएं—तभी आप मैसेज, वॉइस कमांड और साइड जेस्चर चला सकते हैं।"
        } else {
            "Jarvis is inactive. Tap 'Activate Jarvis' first to message, use voice commands, or show the side gesture."
        }
        _statusBanner.value = msg
    }

    fun startVoiceInteraction() {
        if (!isBackgroundActive.value) {
            notifyActivationRequired()
            return
        }
        pendingDirectVoiceCallback = null
        val currentPerms = deviceManager.checkPermissions()
        _permissions.value = currentPerms
        if (!currentPerms.micGranted) {
            _requestMicPermissionSignal.tryEmit(Unit)
            return
        }
        suppressAutoReloopOnce = false
        voiceEngine.stopSpeaking()
        voiceEngine.startListening(
            onResult = { spokenText ->
                submitCommand(spokenText, fromVoice = true)
            },
            onRawAudioCaptured = { wavBytes ->
                handleCapturedVoiceAudio(wavBytes, fieldCallback = null)
            }
        )
    }

    fun startDirectMicVoice() {
        if (!isBackgroundActive.value) {
            notifyActivationRequired()
            return
        }
        val currentPerms = deviceManager.checkPermissions()
        _permissions.value = currentPerms
        if (!currentPerms.micGranted) {
            _requestMicPermissionSignal.tryEmit(Unit)
            return
        }
        suppressAutoReloopOnce = false
        voiceEngine.startDirectVoiceRecord { wavBytes ->
            handleCapturedVoiceAudio(wavBytes, fieldCallback = null)
        }
    }

    fun startVoiceCaptureForField(onTranscript: (String) -> Unit) {
        val currentPerms = deviceManager.checkPermissions()
        _permissions.value = currentPerms
        if (!currentPerms.micGranted) {
            pendingDirectVoiceCallback = onTranscript
            _requestMicPermissionSignal.tryEmit(Unit)
            return
        }
        pendingDirectVoiceCallback = null
        suppressAutoReloopOnce = true
        voiceEngine.stopSpeaking()
        voiceEngine.startListening(
            onResult = { spokenText ->
                onTranscript(spokenText)
            },
            onRawAudioCaptured = { wavBytes ->
                handleCapturedVoiceAudio(wavBytes, fieldCallback = onTranscript)
            }
        )
    }

    private fun handleCapturedVoiceAudio(
        wavBytes: ByteArray,
        fieldCallback: ((String) -> Unit)?
    ) {
        viewModelScope.launch {
            _isThinking.value = true
            _errorMessage.value = null
            try {
                val transcript = aiRepository.transcribeSpokenAudio(
                    wavBytes = wavBytes,
                    voiceLanguageMode = voiceSettings.value.languageMode
                )
                _isThinking.value = false
                if (transcript.isNotBlank()) {
                    if (fieldCallback != null) {
                        fieldCallback(transcript)
                    } else {
                        submitCommand(transcript, fromVoice = true)
                    }
                } else {
                    val msg = "I heard the mic, but couldn't catch any words. Try speaking closer or type below."
                    _errorMessage.value = msg
                    speakIfEnabled(msg)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _isThinking.value = false
                Log.e(TAG, "Direct audio transcription failed", e)
                val msg = e.localizedMessage ?: "Couldn't transcribe your voice right now."
                _errorMessage.value = msg
                speakIfEnabled(msg)
            }
        }
    }

    fun onMicPermissionGranted() {
        val callback = pendingDirectVoiceCallback
        pendingDirectVoiceCallback = null
        if (callback != null) {
            startVoiceCaptureForField(callback)
        } else {
            startVoiceInteraction()
        }
    }

    fun onMicPermissionDenied() {
        pendingDirectVoiceCallback = null
        val msg = "Microphone permission is required so Jarvis can hear your voice."
        _errorMessage.value = msg
        speakReplyNow(msg)
    }

    fun stopVoiceListening() {
        lastCommandFromVoice = false
        suppressAutoReloopOnce = true
        voiceEngine.stopListening()
    }

    fun speakReplyNow(text: String) {
        if (text.isBlank()) return
        suppressAutoReloopOnce = true
        voiceEngine.speak(text)
    }

    fun dismissMessages() {
        _errorMessage.value = null
        _statusBanner.value = null
        voiceEngine.clearVoiceError()
    }

    fun dismissContactPicker() {
        _pendingContactMatches.value = emptyList()
    }

    fun callContactDirectly(contact: DeviceContact) {
        _pendingContactMatches.value = emptyList()
        val ok = deviceManager.placePhoneCall(contact.phoneNumber)
        val msg = if (ok) {
            "Calling ${contact.name} at ${contact.phoneNumber}."
        } else {
            "I could not open the phone dialer on this device."
        }
        _statusBanner.value = msg
        speakIfEnabled(msg)
        viewModelScope.launch {
            memoryRepository.logMemoryTurn(
                currentUserId,
                MemorySpeaker.JARVIS,
                msg,
                contextApp = "Phone",
                actionType = JarvisActionType.CALL_CONTACT
            )
        }
    }

    fun submitCommand(rawInput: String, fromVoice: Boolean = false) {
        val userText = rawInput.trim()
        if (userText.isEmpty() || _isThinking.value) return
        if (!isBackgroundActive.value) {
            notifyActivationRequired()
            return
        }
        lastCommandFromVoice = fromVoice
        suppressAutoReloopOnce = false

        val lowerCmd = userText.lowercase()
        if (lowerCmd in listOf(
                "stop listening", "pause voice", "quiet jarvis",
                "shut up", "chup ho jao", "सुनना बंद करो", "चुप हो जाओ"
            )
        ) {
            JarvisRuntimeBus.setChatGptVoiceModeActive(false)
            lastCommandFromVoice = false
            suppressAutoReloopOnce = true
            voiceEngine.stopListening()
            val standby = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
                "ठीक है, मैं स्टैंडबाय पर हूँ।"
            } else {
                "Okay, standing by."
            }
            _statusBanner.value = standby
            speakIfEnabled(standby)
            return
        }
        if (lowerCmd in listOf(
                "activate jarvis", "start jarvis", "turn on jarvis",
                "jarvis on", "jarvis start", "jarvis chalu karo"
            )
        ) {
            activateJarvisMaster()
            return
        }
        if (lowerCmd in listOf(
                "deactivate jarvis", "pause jarvis", "stop jarvis",
                "turn off jarvis", "jarvis off", "jarvis band karo"
            )
        ) {
            toggleBackgroundJarvis(false)
            return
        }

        val quickLangSwitch = voiceCommandStore.matchVoiceShortcut(userText) as? VoiceShortcutMatch.SwitchLanguage
        if (quickLangSwitch != null) {
            viewModelScope.launch {
                memoryRepository.logMemoryTurn(
                    userId = currentUserId,
                    speaker = MemorySpeaker.USER,
                    text = userText,
                    contextApp = screenContext.value.appLabel,
                    actionType = JarvisActionType.NONE
                )
            }
            switchVoiceLanguage(quickLangSwitch.mode, fromVoice = fromVoice)
            return
        }

        if (tryHandleInstantFastPath(userText, lowerCmd)) {
            return
        }

        viewModelScope.launch {
            _isThinking.value = true
            _errorMessage.value = null
            _pendingContactMatches.value = emptyList()
            _streamingReply.value = null
            _latestWebSources.value = emptyList()
            _latestSearchQueries.value = emptyList()

            val activeApp = screenContext.value.appLabel
            memoryRepository.logMemoryTurn(
                userId = currentUserId,
                speaker = MemorySpeaker.USER,
                text = userText,
                contextApp = activeApp,
                actionType = JarvisActionType.NONE
            )

            try {
                val isCallRinging = JarvisRuntimeBus.incomingCall.value.isRinging
                val currentDraft = JarvisRuntimeBus.pendingMessageDraft.value
                val hasDraft = currentDraft != null
                when (val shortcut = voiceCommandStore.matchVoiceShortcut(userText, isCallRinging, hasDraft)) {
                    VoiceShortcutMatch.WakeWordOnly -> {
                        val awakeReply = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
                            "जी बोलिए बॉस! मैं सुन रहा हूँ।"
                        } else {
                            "Yes boss, right here! What's up?"
                        }
                        _statusBanner.value = awakeReply
                        memoryRepository.logMemoryTurn(
                            userId = currentUserId,
                            speaker = MemorySpeaker.JARVIS,
                            text = awakeReply,
                            contextApp = "Wake Word",
                            actionType = JarvisActionType.NONE
                        )
                        lastCommandFromVoice = true
                        suppressAutoReloopOnce = false
                        speakIfEnabled(awakeReply)
                        _isThinking.value = false
                        return@launch
                    }

                    is VoiceShortcutMatch.SwitchLanguage -> {
                        switchVoiceLanguage(shortcut.mode, fromVoice = fromVoice)
                        _isThinking.value = false
                        return@launch
                    }

                    is VoiceShortcutMatch.FeatureToggle -> {
                        handleFeatureToggleCommand(shortcut.feature, shortcut.enable, fromVoice = fromVoice)
                        _isThinking.value = false
                        return@launch
                    }

                    is VoiceShortcutMatch.OpenHubFeature -> {
                        handleOpenHubFeature(shortcut.nav)
                        _isThinking.value = false
                        return@launch
                    }

                    VoiceShortcutMatch.FunnySuggestionsRequest -> {
                        _isThinking.value = false
                        triggerFunnySuggestions(fromVoice = fromVoice || lastCommandFromVoice)
                        return@launch
                    }

                    is VoiceShortcutMatch.SendMessage -> {
                        val mergedContacts = allSearchableContacts().also { _contacts.value = it }
                        prepareMessageDraft(
                            recipientQuery = shortcut.recipientQuery,
                            body = shortcut.body,
                            contactsList = mergedContacts,
                            listenForConfirm = fromVoice || lastCommandFromVoice || chatGptVoiceMode.value
                        )
                        _isThinking.value = false
                        return@launch
                    }

                    is VoiceShortcutMatch.SendLastReplyTo -> {
                        val mergedContacts = allSearchableContacts().also { _contacts.value = it }
                        val lastJarvisReply = resolveLastShareableJarvisText()
                        prepareMessageDraft(
                            recipientQuery = shortcut.recipientQuery,
                            body = lastJarvisReply,
                            contactsList = mergedContacts,
                            listenForConfirm = fromVoice || lastCommandFromVoice || chatGptVoiceMode.value
                        )
                        _isThinking.value = false
                        return@launch
                    }

                    VoiceShortcutMatch.ConfirmPendingMessage -> {
                        confirmAndSendMessageDraft()
                        _isThinking.value = false
                        return@launch
                    }

                    VoiceShortcutMatch.CancelPendingMessage -> {
                        cancelPendingMessageDraft(fromVoice = fromVoice || lastCommandFromVoice)
                        _isThinking.value = false
                        return@launch
                    }

                    VoiceShortcutMatch.ReadMessages -> {
                        readVisibleMessagesAloud()
                        _isThinking.value = false
                        return@launch
                    }

                    VoiceShortcutMatch.WatchMyScreen -> {
                        _selectedTab.value = JarvisTab.SCREEN
                        if (isBackgroundActive.value &&
                            (isMediaProjectionActive.value || JarvisAccessibilityService.getInstance() != null)
                        ) {
                            JarvisBackgroundService.triggerSideReaction(appContext)
                            val msg = "Watching your screen now."
                            _statusBanner.value = msg
                            memoryRepository.logMemoryTurn(
                                userId = currentUserId,
                                speaker = MemorySpeaker.JARVIS,
                                text = msg,
                                contextApp = screenContext.value.appLabel,
                                actionType = JarvisActionType.SCREEN_VISION
                            )
                        } else {
                            watchAndReactToScreen()
                        }
                        _isThinking.value = false
                        return@launch
                    }

                    VoiceShortcutMatch.AnswerIncomingCall -> {
                        val answerMsg = answerIncomingCallNow()
                        memoryRepository.logMemoryTurn(
                            userId = currentUserId,
                            speaker = MemorySpeaker.JARVIS,
                            text = answerMsg,
                            contextApp = "Incoming Call",
                            actionType = JarvisActionType.CALL_CONTACT
                        )
                        if (answerMsg.startsWith("Please grant") || answerMsg.startsWith("No ringing")) {
                            speakIfEnabled(answerMsg)
                        }
                        _isThinking.value = false
                        return@launch
                    }

                    VoiceShortcutMatch.DeclineIncomingCall -> {
                        val declineMsg = declineIncomingCallNow()
                        memoryRepository.logMemoryTurn(
                            userId = currentUserId,
                            speaker = MemorySpeaker.JARVIS,
                            text = declineMsg,
                            contextApp = "Incoming Call",
                            actionType = JarvisActionType.CALL_CONTACT
                        )
                        speakIfEnabled(declineMsg)
                        _isThinking.value = false
                        return@launch
                    }

                    VoiceShortcutMatch.WhoIsCalling -> {
                        val call = incomingCall.value
                        val callerMsg = if (call.isRinging) {
                            val name = call.callerName.ifBlank {
                                deviceManager.resolveCallerName(
                                    call.phoneNumber,
                                    voiceCommandStore.loadVoiceSavedContacts()
                                ) ?: call.phoneNumber.ifBlank { "an unknown caller" }
                            }
                            if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
                                "$name का कॉल आ रहा है। क्या मैं कॉल उठा लूँ?"
                            } else {
                                "$name is calling you right now. Say 'Jarvis pick my call' to answer."
                            }
                        } else if (!deviceManager.checkPermissions().phoneStateGranted) {
                            _requestCallAnswerPermissionSignal.tryEmit(Unit)
                            "Please allow Phone permission so I can detect who is calling you."
                        } else {
                            if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
                                "अभी कोई इनकमिंग कॉल नहीं आ रहा है।"
                            } else {
                                "No incoming call is ringing right now."
                            }
                        }
                        _statusBanner.value = callerMsg
                        memoryRepository.logMemoryTurn(
                            userId = currentUserId,
                            speaker = MemorySpeaker.JARVIS,
                            text = callerMsg,
                            contextApp = "Caller ID",
                            actionType = JarvisActionType.CALL_CONTACT
                        )
                        speakIfEnabled(callerMsg)
                        _isThinking.value = false
                        return@launch
                    }

                    VoiceShortcutMatch.AskWhoToCall -> {
                        awaitingCallContactName = true
                        val askMsg = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
                            "किसे कॉल करना है? बस कॉन्टैक्ट का नाम बताएं।"
                        } else {
                            "Who would you like to call? Just tell me the contact name."
                        }
                        _statusBanner.value = askMsg
                        memoryRepository.logMemoryTurn(
                            userId = currentUserId,
                            speaker = MemorySpeaker.JARVIS,
                            text = askMsg,
                            contextApp = "Phone",
                            actionType = JarvisActionType.CALL_CONTACT
                        )
                        lastCommandFromVoice = fromVoice || lastCommandFromVoice
                        suppressAutoReloopOnce = false
                        speakIfEnabled(askMsg)
                        _isThinking.value = false
                        return@launch
                    }

                    is VoiceShortcutMatch.CallContact -> {
                        awaitingCallContactName = false
                        val mergedContacts = allSearchableContacts().also { _contacts.value = it }
                        val callReply = executeVoiceCallContact(shortcut.contactQuery, mergedContacts)
                        _statusBanner.value = callReply
                        memoryRepository.logMemoryTurn(
                            userId = currentUserId,
                            speaker = MemorySpeaker.JARVIS,
                            text = callReply,
                            contextApp = "Phone",
                            actionType = JarvisActionType.CALL_CONTACT
                        )
                        speakIfEnabled(callReply)
                        _isThinking.value = false
                        return@launch
                    }

                    is VoiceShortcutMatch.SaveContact -> {
                        voiceCommandStore.saveVoiceContact(shortcut.name, shortcut.phoneNumber)
                        _contacts.value = allSearchableContacts()
                        memoryRepository.saveFact(
                            userId = currentUserId,
                            fact = "Contact ${shortcut.name}: ${shortcut.phoneNumber}",
                            category = FactCategory.CONTACT,
                            sourceText = userText
                        )
                        val savedReply = "Saved contact ${shortcut.name}. Just say 'Jarvis call ${shortcut.name}' anytime."
                        _statusBanner.value = savedReply
                        memoryRepository.logMemoryTurn(
                            userId = currentUserId,
                            speaker = MemorySpeaker.JARVIS,
                            text = savedReply,
                            contextApp = "Voice Commands",
                            actionType = JarvisActionType.MEMORY_PIN
                        )
                        speakIfEnabled(savedReply)
                        _isThinking.value = false
                        return@launch
                    }

                    is VoiceShortcutMatch.SaveCustomCommand -> {
                        _savedVoiceCommands.value = voiceCommandStore.saveCustomCommand(
                            shortcut.triggerPhrase,
                            shortcut.mappedInstruction
                        )
                        memoryRepository.saveFact(
                            userId = currentUserId,
                            fact = "Voice command '${shortcut.triggerPhrase}' -> ${shortcut.mappedInstruction}",
                            category = FactCategory.INSTRUCTION,
                            sourceText = userText
                        )
                        val savedCmdReply = "Saved your voice command '${shortcut.triggerPhrase}'."
                        _statusBanner.value = savedCmdReply
                        memoryRepository.logMemoryTurn(
                            userId = currentUserId,
                            speaker = MemorySpeaker.JARVIS,
                            text = savedCmdReply,
                            contextApp = "Voice Commands",
                            actionType = JarvisActionType.MEMORY_PIN
                        )
                        speakIfEnabled(savedCmdReply)
                        _isThinking.value = false
                        return@launch
                    }

                    is VoiceShortcutMatch.CustomCommand -> {
                        _isThinking.value = false
                        submitCommand(shortcut.mappedInstruction)
                        return@launch
                    }

                    null -> Unit
                }

                val contactsList = allSearchableContacts().also { _contacts.value = it }

                if (currentDraft != null &&
                    currentDraft.recipientName.isNotBlank() &&
                    currentDraft.phoneNumber.isNotBlank() &&
                    currentDraft.body.isBlank()
                ) {
                    prepareMessageDraft(
                        recipientQuery = currentDraft.recipientName,
                        body = userText,
                        contactsList = contactsList,
                        listenForConfirm = fromVoice || lastCommandFromVoice || chatGptVoiceMode.value
                    )
                    _isThinking.value = false
                    return@launch
                }

                if (awaitingCallContactName) {
                    awaitingCallContactName = false
                    val spokenQuery = deviceManager.extractSpokenContactQuery(userText).ifBlank { userText.trim() }
                    if (spokenQuery.lowercase() in setOf("cancel", "nevermind", "never mind", "no", "nope", "chhodo", "नहीं", "छोड़ो")) {
                        val cancelMsg = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
                            "ठीक है, कॉल रद्द कर दी।"
                        } else {
                            "Okay, cancelled the call."
                        }
                        _statusBanner.value = cancelMsg
                        speakIfEnabled(cancelMsg)
                        _isThinking.value = false
                        return@launch
                    }
                    val callReply = executeVoiceCallContact(spokenQuery, contactsList)
                    _statusBanner.value = callReply
                    memoryRepository.logMemoryTurn(
                        userId = currentUserId,
                        speaker = MemorySpeaker.JARVIS,
                        text = callReply,
                        contextApp = "Phone",
                        actionType = JarvisActionType.CALL_CONTACT
                    )
                    speakIfEnabled(callReply)
                    _isThinking.value = false
                    return@launch
                }

                val directContactMatches = deviceManager.findDirectContactNameMatch(userText, contactsList)
                if (directContactMatches.isNotEmpty()) {
                    val spokenQuery = deviceManager.extractSpokenContactQuery(userText).ifBlank { userText.trim() }
                    val callReply = executeVoiceCallContact(spokenQuery, contactsList)
                    _statusBanner.value = callReply
                    memoryRepository.logMemoryTurn(
                        userId = currentUserId,
                        speaker = MemorySpeaker.JARVIS,
                        text = callReply,
                        contextApp = "Phone",
                        actionType = JarvisActionType.CALL_CONTACT
                    )
                    speakIfEnabled(callReply)
                    _isThinking.value = false
                    return@launch
                }

                val recentTurns = (memoriesState.value as? UiState.Success)?.data ?: emptyList()
                val pinnedFacts = (factsState.value as? UiState.Success)?.data ?: emptyList()
                val langMode = voiceSettings.value.languageMode

                // FAST-PATH: Skip double LLM round-trip whenever user asks a question, joke, chat, or coding prompt!
                if (looksLikeDirectFastBrainQuery(userText)) {
                    runDirectStreamingAnswer(
                        userText = userText,
                        recentTurns = recentTurns,
                        pinnedFacts = pinnedFacts,
                        langMode = langMode
                    )
                    return@launch
                }

                val directive = aiRepository.thinkAndRespond(
                    userMessage = userText,
                    recentMemories = recentTurns,
                    pinnedFacts = pinnedFacts,
                    contacts = contactsList,
                    screenContext = screenContext.value,
                    currentHologramName = _activeHologram.value?.productName,
                    voiceLanguageMode = langMode
                )

                if (!directive.rememberedFact.isNullOrBlank()) {
                    memoryRepository.saveFact(
                        userId = currentUserId,
                        fact = directive.rememberedFact,
                        category = directive.factCategory,
                        sourceText = userText
                    )
                }

                var spokenReply = directive.reply

                when (directive.action) {
                    JarvisActionType.CALL_CONTACT -> {
                        suppressAutoReloopOnce = true
                        val query = directive.target.ifBlank { userText }
                        spokenReply = executeVoiceCallContact(query, contactsList)
                    }

                    JarvisActionType.SEND_MESSAGE -> {
                        suppressAutoReloopOnce = false
                        val bodyToSend = directive.secondaryTarget.ifBlank { "" }
                        prepareMessageDraft(
                            recipientQuery = directive.target,
                            body = bodyToSend,
                            contactsList = contactsList,
                            listenForConfirm = fromVoice || lastCommandFromVoice || chatGptVoiceMode.value
                        )
                        _isThinking.value = false
                        return@launch
                    }

                    JarvisActionType.READ_MESSAGES -> {
                        readVisibleMessagesAloud()
                        _isThinking.value = false
                        return@launch
                    }

                    JarvisActionType.OPEN_APP -> {
                        val appName = directive.target
                        if (appName.isNotBlank()) {
                            val launched = deviceManager.launchAppByName(appName)
                            if (!launched) {
                                spokenReply = "Oops, I hunted through your phone and couldn't find $appName installed!"
                            } else {
                                suppressAutoReloopOnce = true
                                val wantsWatchAfter = directive.followUpWatchScreen ||
                                    looksLikeWatchScreenIntent(userText)
                                if (wantsWatchAfter) {
                                    JarvisRuntimeBus.setUserPausedBackground(false)
                                    JarvisBackgroundService.scheduleWatchAfterAppLaunch(appContext)
                                    spokenReply = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
                                        "$appName खोल रहा हूँ, चलो साथ में देखते हैं!"
                                    } else {
                                        "Popping open $appName—let's see what's cooking on your screen!"
                                    }
                                }
                            }
                        }
                    }

                    JarvisActionType.SCREEN_VISION -> {
                        _selectedTab.value = JarvisTab.SCREEN
                        analyzeCurrentScreen(userText)
                        _isThinking.value = false
                        return@launch
                    }

                    JarvisActionType.HOLOGRAM -> {
                        _selectedTab.value = JarvisTab.HOLOGRAM
                        val activeBuild = _activeHologram.value
                        if (directive.secondaryTarget.isNotBlank() && activeBuild != null) {
                            val chosenPart = activeBuild.parts.firstOrNull { it.id == _selectedPartId.value }
                                ?: activeBuild.parts.firstOrNull()
                            if (chosenPart != null) {
                                replacePart(chosenPart, directive.secondaryTarget)
                            }
                        } else if (directive.target.isNotBlank()) {
                            searchProductVariations(directive.target)
                        }
                    }

                    JarvisActionType.DEVICE_CONTROL -> {
                        val cmd = directive.deviceCommand
                        if (cmd.isNotBlank()) {
                            val executed = deviceManager.executeDeviceCommand(cmd)
                            if (!executed && cmd != "SETTINGS") {
                                spokenReply = "Flip on Jarvis Screen Vision in Accessibility Settings so I can tap $cmd for you."
                            }
                        }
                    }

                    JarvisActionType.BUILD_PROJECT -> {
                        val projectReq = directive.target.ifBlank { userText }
                        _selectedTab.value = JarvisTab.CORE
                        _showForgeStudio.value = true
                        buildOrUpgradeProject(projectReq, modifyExisting = false)
                        _isThinking.value = false
                        return@launch
                    }

                    JarvisActionType.WEB_ANSWER -> Unit
                    JarvisActionType.MEMORY_PIN, JarvisActionType.NONE -> Unit
                }

                val shouldUseWebEngine = directive.action == JarvisActionType.WEB_ANSWER ||
                    (directive.action == JarvisActionType.NONE && looksLikeOpenQuestion(userText))

                if (shouldUseWebEngine) {
                    runDirectStreamingAnswer(
                        userText = userText,
                        recentTurns = recentTurns,
                        pinnedFacts = pinnedFacts,
                        langMode = langMode
                    )
                } else {
                    _statusBanner.value = spokenReply
                    memoryRepository.logMemoryTurn(
                        userId = currentUserId,
                        speaker = MemorySpeaker.JARVIS,
                        text = spokenReply.take(3950),
                        contextApp = activeApp,
                        actionType = directive.action
                    )
                    speakIfEnabled(spokenReply)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Jarvis brain timed out", e)
                val err = "Neural core timed out. Please try again."
                _errorMessage.value = err
                speakIfEnabled(err)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Jarvis brain error", e)
                val err = e.localizedMessage ?: "Neural core error."
                _errorMessage.value = err
                speakIfEnabled(err)
            } finally {
                _streamingReply.value = null
                _isThinking.value = false
            }
        }
    }

    private fun executeVoiceCallContact(
        rawQuery: String,
        contactsList: List<DeviceContact>
    ): String {
        val cleanQuery = rawQuery.trim()
        val isHindi = voiceSettings.value.languageMode == VoiceLanguageMode.HINDI
        val matches = deviceManager.findMatchingContacts(cleanQuery, contactsList)
        return when {
            matches.size == 1 -> {
                awaitingCallContactName = false
                suppressAutoReloopOnce = true
                val target = matches.first()
                val called = deviceManager.placePhoneCall(target.phoneNumber)
                if (called) {
                    if (isHindi) "${target.name} को कॉल कर रहा हूँ।" else "Calling ${target.name} now."
                } else {
                    if (isHindi) "${target.name} मिल गए, लेकिन फोन ऐप शुरू नहीं हो सका।" else "Found ${target.name}, but could not start the phone app."
                }
            }
            matches.size > 1 -> {
                _pendingContactMatches.value = matches.take(5)
                awaitingCallContactName = true
                suppressAutoReloopOnce = false
                val namesList = matches.take(3).joinToString(", ") { it.name }
                if (isHindi) {
                    "$cleanQuery नाम के ${matches.size} कॉन्टैक्ट मिले: $namesList। पूरा नाम बोलें किसे कॉल करना है।"
                } else {
                    "I found ${matches.size} contacts matching $cleanQuery: $namesList. Tell me the full name to call."
                }
            }
            !deviceManager.checkPermissions().contactsGranted -> {
                pendingCallContactQuery = cleanQuery
                _requestContactCallPermissionSignal.tryEmit(Unit)
                if (isHindi) {
                    "$cleanQuery को कॉल करने के लिए कृपया कॉन्टैक्ट्स और फोन की अनुमति दें।"
                } else {
                    "Please allow Contacts and Phone permission so I can call $cleanQuery."
                }
            }
            else -> {
                if (isHindi) {
                    "कॉन्टैक्ट्स में $cleanQuery नहीं मिला। आप 'जार्विस सेव कॉन्टैक्ट $cleanQuery' और नंबर बोलकर सेव कर सकते हैं।"
                } else {
                    "I checked your contacts, but couldn't find anyone named $cleanQuery. You can say 'Jarvis save contact $cleanQuery' with their number."
                }
            }
        }
    }

    private suspend fun runDirectStreamingAnswer(
        userText: String,
        recentTurns: List<MemoryTurn>,
        pinnedFacts: List<MemoryFact>,
        langMode: VoiceLanguageMode
    ) {
        val autoSpeak = voiceSettings.value.autoSpeakReplies || chatGptVoiceMode.value
        val shouldReloop = (lastCommandFromVoice || chatGptVoiceMode.value) &&
            !suppressAutoReloopOnce &&
            (voiceSettings.value.continuousListening || chatGptVoiceMode.value) &&
            _selectedTab.value == JarvisTab.CORE
        suppressAutoReloopOnce = false

        var spokenCursor = 0
        var anySentenceSpoken = false
        if (autoSpeak) {
            voiceEngine.startStreamingSpeech()
        }

        val webResult = aiRepository.answerWithLiveWebKnowledge(
            userQuestion = userText,
            recentMemories = recentTurns,
            pinnedFacts = pinnedFacts,
            screenContext = screenContext.value,
            voiceLanguageMode = langMode,
            onStreamingText = { partial ->
                _streamingReply.value = partial
                if (autoSpeak) {
                    val boundary = nextSpeakableBoundary(partial, spokenCursor, firstPhrase = !anySentenceSpoken)
                    if (boundary > spokenCursor) {
                        val segment = partial.substring(spokenCursor, boundary)
                        spokenCursor = boundary
                        if (segment.isNotBlank()) {
                            voiceEngine.enqueueStreamingSentence(segment)
                            anySentenceSpoken = true
                        }
                    }
                }
            }
        )

        _streamingReply.value = null
        _latestWebSources.value = webResult.sources
        _latestSearchQueries.value = webResult.searchQueries
        _funnySuggestions.value = webResult.funnySuggestions
        _statusBanner.value = webResult.text

        val logContext = if (webResult.sources.isNotEmpty() || webResult.searchQueries.isNotEmpty()) {
            "Live Web Search"
        } else {
            "ChatGPT Voice Brain"
        }
        memoryRepository.logMemoryTurn(
            userId = currentUserId,
            speaker = MemorySpeaker.JARVIS,
            text = webResult.text.take(3950),
            contextApp = logContext,
            actionType = JarvisActionType.NONE
        )

        if (autoSpeak) {
            val tail = if (spokenCursor < webResult.text.length) {
                webResult.text.substring(spokenCursor)
            } else {
                ""
            }
            val tailFormatted = if (!anySentenceSpoken) {
                formatAnswerForSpeech(webResult.text)
            } else {
                tail
            }
            voiceEngine.finishStreamingSpeech(tailFormatted) {
                if (shouldReloop &&
                    deviceManager.checkPermissions().micGranted &&
                    !JarvisRuntimeBus.incomingCall.value.isRinging
                ) {
                    startVoiceInteraction()
                }
            }
        } else if (shouldReloop && deviceManager.checkPermissions().micGranted) {
            startVoiceInteraction()
        }
    }

    private fun nextSpeakableBoundary(fullText: String, fromIndex: Int, firstPhrase: Boolean = false): Int {
        if (fromIndex >= fullText.length) return fromIndex
        val prefix = fullText.substring(0, fromIndex)
        val openFencesBefore = Regex("```").findAll(prefix).count()
        var inCodeFence = (openFencesBefore % 2 == 1)

        val minLen = if (firstPhrase) 12 else 18
        var idx = fromIndex
        while (idx < fullText.length) {
            if (idx + 2 < fullText.length && fullText.startsWith("```", idx)) {
                inCodeFence = !inCodeFence
                idx += 3
                continue
            }
            if (!inCodeFence) {
                val ch = fullText[idx]
                if ((ch == '.' || ch == '!' || ch == '?' || ch == '।' || ch == '\n') &&
                    (idx - fromIndex) >= minLen
                ) {
                    val nextChar = fullText.getOrNull(idx + 1)
                    if (nextChar == null || nextChar.isWhitespace() || ch == '\n') {
                        return idx + 1
                    }
                }
            }
            idx++
        }
        return fromIndex
    }

    private fun tryHandleInstantFastPath(userText: String, lowerCmd: String): Boolean {
        val clean = lowerCmd.replace(Regex("[!?.,]+$"), "").trim()
        val lang = voiceSettings.value.languageMode
        val looksHindi = when (lang) {
            VoiceLanguageMode.HINDI -> true
            VoiceLanguageMode.ENGLISH -> false
            VoiceLanguageMode.AUTO -> clean.any { it in '\u0900'..'\u097F' } ||
                clean in listOf("namaste", "kaise ho", "kya haal hai", "kya haal", "aur batao", "hello jarvis kaise ho")
        }

        // 1. Instant Zero-Latency Friendly & Funny Greetings (including "Hey Jarvis")
        val greetingSet = setOf(
            "hi", "hello", "hey", "hi jarvis", "hello jarvis", "hey jarvis",
            "ok jarvis", "okay jarvis", "hey there jarvis", "jarvis",
            "yo", "yo jarvis", "how are you", "how are you jarvis", "whats up",
            "what's up", "namaste", "kaise ho", "kya haal hai", "kya haal", "aur batao",
            "हे जार्विस", "जार्विस", "सुनो जार्विस", "अरे जार्विस"
        )
        if (clean in greetingSet) {
            val instantReply = if (looksHindi) {
                listOf(
                    "हाँ बोलिए बॉस, मैं सुन रहा हूँ! बताओ क्या काम करना है—कोड लिखना है, न्यूज़ जाननी है या किसी को कॉल लगाना है?",
                    "अरे बॉस, बिलकुल झकास! बताओ आज कौन-सा कमाल करना है?",
                    "हाज़िर हूँ भाई! प्रोसेसर गरम है और दिमाग तेज़—बोलो क्या हुक्म है?"
                ).random()
            } else {
                listOf(
                    "Yes boss, I hear you loud and clear! What are we tackling first?",
                    "Hey friend! Wide awake, zero coffee needed, and ready for action—what's next?",
                    "Right here, boss! Ask me anything, crack a joke, or tell me what to open."
                ).random()
            }
            _statusBanner.value = instantReply
            viewModelScope.launch {
                memoryRepository.logMemoryTurn(currentUserId, MemorySpeaker.USER, userText, "Voice")
                memoryRepository.logMemoryTurn(currentUserId, MemorySpeaker.JARVIS, instantReply, "Jarvis Fast Brain")
            }
            speakIfEnabled(instantReply)
            return true
        }

        // 2. Instant Zero-Latency App Launch ("hey jarvis open youtube", "open instagram and watch screen", etc.)
        val watchRequested = looksLikeWatchScreenIntent(clean)
        val openPrefix = Regex("^(?:(?:hey|hi|ok|okay|yo|hello)\\s+)?(?:jarvis\\s+)?(?:open|launch|start)\\s+(.+)$")
            .find(clean)?.groupValues?.getOrNull(1)
        val hindiOpen = Regex("^(?:(?:hey|hi|ok|okay|yo|hello|हे|सुनो)\\s+)?(?:jarvis\\s+)?(.+?)\\s+(?:kholo|chalu karo|open karo).*$")
            .find(clean)?.groupValues?.getOrNull(1)
        val rawAppTarget = (openPrefix ?: hindiOpen)
            ?.replace(Regex("\\s+(?:and|aur)\\s+.*$"), "")
            ?.trim()
        val knownQuickApps = setOf(
            "youtube", "instagram", "whatsapp", "chrome", "camera", "settings",
            "gmail", "maps", "spotify", "clock", "calculator", "calendar", "gallery", "photos"
        )
        if (!rawAppTarget.isNullOrBlank() && rawAppTarget in knownQuickApps) {
            val launched = deviceManager.launchAppByName(rawAppTarget)
            if (launched) {
                suppressAutoReloopOnce = true
                if (watchRequested) {
                    JarvisRuntimeBus.setUserPausedBackground(false)
                    JarvisBackgroundService.scheduleWatchAfterAppLaunch(appContext)
                }
                val niceApp = rawAppTarget.replaceFirstChar { it.uppercase() }
                val reply = when {
                    watchRequested && looksHindi ->
                        "$niceApp खोल रहा हूँ, साथ में स्क्रीन देखकर मज़े भी लेंगे!"
                    watchRequested ->
                        "Popping open $niceApp! Keep an eye out—I'll watch and crack jokes on your screen."
                    looksHindi ->
                        "लो भाई, $niceApp खोल दिया!"
                    else ->
                        "Boom, $niceApp is open! Don't get lost in the scroll hole."
                }
                _statusBanner.value = reply
                viewModelScope.launch {
                    memoryRepository.logMemoryTurn(currentUserId, MemorySpeaker.USER, userText, "App Launcher")
                    memoryRepository.logMemoryTurn(currentUserId, MemorySpeaker.JARVIS, reply, niceApp, JarvisActionType.OPEN_APP)
                }
                speakIfEnabled(reply)
                return true
            }
        }
        return false
    }

    private fun looksLikeDirectFastBrainQuery(text: String): Boolean {
        val lower = text.trim().lowercase()
        val actionKeywords = listOf(
            "call ", "phone ", "dial ", "ring ",
            "message ", "sms ", "text ", "send message", "read message", "read my message",
            "open ", "launch ", "kholo",
            "hologram", "3d ", "replace part", "swap ",
            "build a ", "create a game", "create a app", "create an app",
            "make a game", "make an app", "game banao", "app banao",
            "remember ", "yaad rakhna", "save ",
            "my screen", "watch screen", "screen dekho",
            "go back", "go home", "notifications", "recents", "settings"
        )
        if (actionKeywords.any { it in lower }) return false
        return looksLikeOpenQuestion(text) ||
            lower.contains("joke") ||
            lower.contains("funny") ||
            lower.contains("roast") ||
            lower.contains("story") ||
            lower.contains("code") ||
            lower.contains("python") ||
            lower.contains("kotlin") ||
            lower.contains("java") ||
            lower.contains("chutkula")
    }

    private fun looksLikeWatchScreenIntent(text: String): Boolean {
        val lower = text.lowercase()
        val triggers = listOf("watch", "see screen", "see my screen", "react", "screen dekho", "dekho", "laugh", "suggest")
        return triggers.any { it in lower }
    }

    private fun looksLikeOpenQuestion(text: String): Boolean {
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

    private fun formatAnswerForSpeech(raw: String): String {
        val isHindi = raw.any { it in '\u0900'..'\u097F' } ||
            voiceSettings.value.languageMode == VoiceLanguageMode.HINDI
        val codeReplacement = if (isHindi) {
            " मैंने स्क्रीन पर पूरा कोड लिख दिया है। "
        } else {
            " I have written the code on your screen. "
        }
        val stripped = raw
            .replace(Regex("```[\\s\\S]*?```"), codeReplacement)
            .replace(Regex("\\*\\*|__|`|#+\\s*"), "")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (stripped.length <= 650) return stripped
        val cutIndex = maxOf(stripped.lastIndexOf('.', 650), stripped.lastIndexOf('।', 650))
        return if (cutIndex > 200) stripped.substring(0, cutIndex + 1) else stripped.take(650)
    }

    fun analyzeCurrentScreen(userQuestion: String?) {
        viewModelScope.launch {
            _isAnalyzingScreen.value = true
            _errorMessage.value = null
            try {
                val snap = screenContext.value
                val acc = JarvisAccessibilityService.getInstance()
                val bitmap = snap.capturedBitmap

                if (bitmap != null) {
                    val result = aiRepository.analyzeScreenBitmap(
                        bitmap = bitmap,
                        appLabel = snap.appLabel,
                        visibleTextLines = snap.visibleTexts,
                        userQuestion = userQuestion,
                        voiceLanguageMode = voiceSettings.value.languageMode
                    )
                    _screenAnalysisResult.value = result
                    memoryRepository.logMemoryTurn(
                        currentUserId,
                        MemorySpeaker.JARVIS,
                        result,
                        contextApp = snap.appLabel,
                        actionType = JarvisActionType.SCREEN_VISION
                    )
                    memoryRepository.saveFact(
                        currentUserId,
                        fact = "[${snap.appLabel}] ${result.take(450)}",
                        category = FactCategory.SCREEN_INSIGHT,
                        sourceText = userQuestion ?: "Screen Scan"
                    )
                    speakIfEnabled(result)
                } else if (acc != null && snap.visibleTexts.isNotEmpty()) {
                    val summaryPrompt = "Based on the active ${snap.appLabel} screen text (${snap.visibleTexts.take(15).joinToString(" | ")}), summarize what I am looking at. ${userQuestion.orEmpty()}"
                    val directive = aiRepository.thinkAndRespond(
                        userMessage = summaryPrompt,
                        recentMemories = emptyList(),
                        pinnedFacts = emptyList(),
                        contacts = emptyList(),
                        screenContext = snap,
                        currentHologramName = null,
                        voiceLanguageMode = voiceSettings.value.languageMode
                    )
                    _screenAnalysisResult.value = directive.reply
                    memoryRepository.logMemoryTurn(
                        currentUserId,
                        MemorySpeaker.JARVIS,
                        directive.reply,
                        contextApp = snap.appLabel,
                        actionType = JarvisActionType.SCREEN_VISION
                    )
                    speakIfEnabled(directive.reply)
                } else {
                    val msg = "No live screen frame captured yet. Grant Screen Capture / Accessibility permission in Control Hub, or pick a screenshot below."
                    _screenAnalysisResult.value = msg
                    speakIfEnabled(msg)
                }
            } catch (e: TimeoutCancellationException) {
                val err = "Screen vision timed out. Please retry."
                _errorMessage.value = err
                speakIfEnabled(err)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Screen analysis failed", e)
                val err = e.localizedMessage ?: "Screen analysis failed."
                _errorMessage.value = err
                speakIfEnabled(err)
            } finally {
                _isAnalyzingScreen.value = false
            }
        }
    }

    fun watchAndReactToScreen() {
        viewModelScope.launch {
            _isAnalyzingScreen.value = true
            _errorMessage.value = null
            try {
                val snap = screenContext.value
                val acc = JarvisAccessibilityService.getInstance()
                if (snap.capturedBitmap == null && (acc == null || snap.visibleTexts.isEmpty())) {
                    val msg = "No live screen frame captured yet. Grant Screen Cast / App Reader or pick a screenshot below."
                    _screenAnalysisResult.value = msg
                    speakIfEnabled(msg)
                    return@launch
                }

                val reaction = aiRepository.reactToScreen(
                    bitmap = snap.capturedBitmap,
                    appLabel = snap.appLabel,
                    visibleTextLines = snap.visibleTexts,
                    voiceLanguageMode = voiceSettings.value.languageMode
                )
                JarvisRuntimeBus.updateLatestReaction(reaction)

                val summary = buildString {
                    if (reaction.laughLine.isNotBlank()) append("${reaction.laughLine}\n")
                    append(reaction.reaction)
                }
                _screenAnalysisResult.value = summary

                memoryRepository.logMemoryTurn(
                    currentUserId,
                    MemorySpeaker.JARVIS,
                    summary,
                    contextApp = snap.appLabel,
                    actionType = JarvisActionType.SCREEN_VISION
                )
                if (voiceSettings.value.autoSpeakReplies) {
                    voiceEngine.speakReaction(
                        laughLine = reaction.laughLine,
                        reaction = reaction.reaction,
                        topSuggestion = reaction.suggestions.firstOrNull()
                    )
                }
            } catch (e: TimeoutCancellationException) {
                val err = "Screen reaction timed out. Please retry."
                _errorMessage.value = err
                speakIfEnabled(err)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Watch & react failed", e)
                val err = e.localizedMessage ?: "Screen reaction failed."
                _errorMessage.value = err
                speakIfEnabled(err)
            } finally {
                _isAnalyzingScreen.value = false
            }
        }
    }

    fun onScreenshotPicked(bitmap: Bitmap, label: String = "Picked Screen") {
        JarvisRuntimeBus.updateCapturedBitmap(bitmap, appLabel = label, source = "Screen Import")
        watchAndReactToScreen()
    }

    fun searchProductVariations(productQuery: String) {
        val cleanQuery = productQuery.trim()
        if (cleanQuery.isEmpty() || _isSearchingProducts.value) return

        viewModelScope.launch {
            _isSearchingProducts.value = true
            _errorMessage.value = null
            _selectedVariation.value = null
            try {
                val searchRes = aiRepository.searchRealProductVariations(
                    productQuery = cleanQuery,
                    voiceLanguageMode = voiceSettings.value.languageMode
                )
                _productSearchResult.value = searchRes
                val first = searchRes.variations.firstOrNull()
                if (first != null) {
                    _selectedVariation.value = first
                    val announcement = "Found ${searchRes.variations.size} verified variations for $cleanQuery. Tap any variation to inspect its specs or project its 3D hologram."
                    _statusBanner.value = announcement
                    speakIfEnabled(announcement)
                } else {
                    val emptyMsg = "No verified product variations returned for $cleanQuery. Try a specific brand or model name."
                    _statusBanner.value = emptyMsg
                    speakIfEnabled(emptyMsg)
                }
            } catch (e: TimeoutCancellationException) {
                val err = "Product search timed out. Please retry."
                _errorMessage.value = err
                speakIfEnabled(err)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Grounded product search failed", e)
                val err = e.localizedMessage ?: "Failed to search verified product variations."
                _errorMessage.value = err
                speakIfEnabled(err)
            } finally {
                _isSearchingProducts.value = false
            }
        }
    }

    fun selectProductVariation(variation: ProductVariationItem, projectImmediately: Boolean = true) {
        _selectedVariation.value = variation
        if (projectImmediately) {
            val specsHint = variation.specs.joinToString("; ") { "${it.label}: ${it.value}" }
            val fullModel = if (variation.brand.isNotBlank() && !variation.modelName.contains(variation.brand, ignoreCase = true)) {
                "${variation.brand} ${variation.modelName}"
            } else {
                variation.modelName
            }
            generateHologram(fullModel, specsHint)
        }
    }

    fun generateHologram(productName: String, verifiedSpecsHint: String = "") {
        val cleanName = productName.trim()
        if (cleanName.isEmpty()) return

        viewModelScope.launch {
            _isGeneratingHologram.value = true
            _hdRenderState.value = HdRenderState.Idle
            _errorMessage.value = null
            try {
                val blueprint = aiRepository.generateHologramBlueprint(cleanName, verifiedSpecsHint)
                val saveRes = memoryRepository.saveHologram(currentUserId, blueprint)
                val savedId = saveRes.getOrNull().orEmpty()
                val finalized = blueprint.copy(id = savedId)
                _activeHologram.value = finalized
                _selectedPartId.value = finalized.parts.firstOrNull()?.id

                val announcement = "3D hologram for ${finalized.productName} projected. Drag to rotate or pinch to zoom."
                _statusBanner.value = announcement
                memoryRepository.logMemoryTurn(
                    currentUserId,
                    MemorySpeaker.JARVIS,
                    announcement,
                    contextApp = "Hologram Studio",
                    actionType = JarvisActionType.HOLOGRAM
                )
                speakIfEnabled(announcement)
            } catch (e: TimeoutCancellationException) {
                val err = "3D Hologram synthesis timed out. Please retry."
                _errorMessage.value = err
                speakIfEnabled(err)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Hologram generation failed", e)
                val err = e.localizedMessage ?: "Failed to generate 3D hologram."
                _errorMessage.value = err
                speakIfEnabled(err)
            } finally {
                _isGeneratingHologram.value = false
            }
        }
    }

    fun selectHologramBuild(build: HologramBuild) {
        _activeHologram.value = build
        _selectedPartId.value = build.parts.firstOrNull()?.id
        _hdRenderState.value = HdRenderState.Idle
    }

    fun selectPart(partId: String) {
        _selectedPartId.value = partId
    }

    fun replacePart(part: HologramPart, replacementRequest: String) {
        val build = _activeHologram.value ?: return
        val cleanReq = replacementRequest.trim()
        if (cleanReq.isEmpty()) return

        viewModelScope.launch {
            _isReplacingPart.value = true
            _errorMessage.value = null
            try {
                val updatedPart = aiRepository.replaceHologramPart(build, part, cleanReq)
                val updatedParts = build.parts.map { if (it.id == part.id) updatedPart else it }
                val updatedBuild = build.copy(
                    parts = updatedParts,
                    modificationCount = build.modificationCount + 1L
                )
                memoryRepository.saveHologram(currentUserId, updatedBuild)
                _activeHologram.value = updatedBuild
                _selectedPartId.value = updatedPart.id

                val msg = "Replaced ${part.name} with ${updatedPart.name}."
                _statusBanner.value = msg
                memoryRepository.logMemoryTurn(
                    currentUserId,
                    MemorySpeaker.JARVIS,
                    msg,
                    contextApp = "Hologram Studio",
                    actionType = JarvisActionType.HOLOGRAM
                )
                speakIfEnabled(msg)

                val currentHd = (_hdRenderState.value as? HdRenderState.Ready)?.bitmap
                if (currentHd != null) {
                    _hdRenderState.value = HdRenderState.Loading
                    try {
                        val editedBmp = aiRepository.editHologramHdRender(
                            currentHd,
                            updatedBuild.productName,
                            part.name,
                            updatedPart.name
                        )
                        _hdRenderState.value = HdRenderState.Ready(editedBmp)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _hdRenderState.value = HdRenderState.Error(
                            e.localizedMessage ?: "HD hologram update failed."
                        )
                    }
                }
            } catch (e: TimeoutCancellationException) {
                val err = "Part replacement timed out. Please retry."
                _errorMessage.value = err
                speakIfEnabled(err)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Part replacement failed", e)
                val err = e.localizedMessage ?: "Failed to replace hologram part."
                _errorMessage.value = err
                speakIfEnabled(err)
            } finally {
                _isReplacingPart.value = false
            }
        }
    }

    fun generateHdHologramRender() {
        val build = _activeHologram.value ?: return
        viewModelScope.launch {
            _hdRenderState.value = HdRenderState.Loading
            try {
                val bmp = aiRepository.generateHologramHdRender(build)
                _hdRenderState.value = HdRenderState.Ready(bmp)
                speakIfEnabled("HD 3D render for ${build.productName} is ready.")
            } catch (e: TimeoutCancellationException) {
                val err = "HD 3D render timed out after 60 seconds."
                _hdRenderState.value = HdRenderState.Error(err)
                speakIfEnabled(err)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "HD hologram render failed", e)
                val err = e.localizedMessage ?: "HD 3D render failed."
                _hdRenderState.value = HdRenderState.Error(err)
                speakIfEnabled(err)
            }
        }
    }

    fun pinManualFact(factText: String, category: FactCategory = FactCategory.GENERAL) {
        val clean = factText.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val res = memoryRepository.saveFact(currentUserId, clean, category, "Pinned manually")
            if (res.isFailure) {
                val err = res.exceptionOrNull()?.localizedMessage ?: "Failed to save memory."
                _errorMessage.value = err
                speakIfEnabled(err)
            } else {
                val msg = "Saved to permanent memory."
                _statusBanner.value = msg
                speakIfEnabled(msg)
            }
        }
    }

    fun deleteMemoryTurn(memoryId: String) {
        viewModelScope.launch {
            memoryRepository.deleteMemory(currentUserId, memoryId)
        }
    }

    fun deleteFact(factId: String) {
        viewModelScope.launch {
            memoryRepository.deleteFact(currentUserId, factId)
        }
    }

    fun deleteHologram(hologramId: String) {
        viewModelScope.launch {
            memoryRepository.deleteHologram(currentUserId, hologramId)
            if (_activeHologram.value?.id == hologramId) {
                _activeHologram.value = null
                _selectedPartId.value = null
            }
        }
    }

    fun openForgeStudio() {
        _selectedTab.value = JarvisTab.CORE
        _showForgeStudio.value = true
    }

    fun closeForgeStudio() {
        _showForgeStudio.value = false
    }

    fun selectBuiltProject(project: BuiltProject) {
        _activeProject.value = project
    }

    fun deleteBuiltProject(projectId: String) {
        viewModelScope.launch {
            val updated = forgeStore.deleteProject(projectId)
            _builtProjects.value = updated
            if (_activeProject.value?.id == projectId) {
                _activeProject.value = updated.firstOrNull()
            }
        }
    }

    fun buildOrUpgradeProject(request: String, modifyExisting: Boolean = false) {
        val cleanReq = request.trim()
        if (cleanReq.isEmpty() || _isBuildingProject.value) return

        viewModelScope.launch {
            _isBuildingProject.value = true
            _errorMessage.value = null
            _showForgeStudio.value = true
            try {
                val baseProject = if (modifyExisting) _activeProject.value else null
                val built = aiRepository.generatePlayableProject(
                    request = cleanReq,
                    existingProject = baseProject,
                    voiceLanguageMode = voiceSettings.value.languageMode
                )
                val updatedList = forgeStore.saveProject(built)
                _builtProjects.value = updatedList
                _activeProject.value = built

                val msg = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
                    "${built.title} तैयार है! आप इसे यहीं खेल या चला सकते हैं।"
                } else {
                    "${built.title} is built and ready to play right here!"
                }
                _statusBanner.value = msg
                memoryRepository.logMemoryTurn(
                    userId = currentUserId,
                    speaker = MemorySpeaker.JARVIS,
                    text = "$msg\n${built.description}",
                    contextApp = "Game & App Forge",
                    actionType = JarvisActionType.NONE
                )
                speakIfEnabled(msg)
            } catch (e: TimeoutCancellationException) {
                val err = "Game/App Forge timed out. Please try again."
                _errorMessage.value = err
                speakIfEnabled(err)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Project forge failed", e)
                val err = e.localizedMessage ?: "Failed to build game or app."
                _errorMessage.value = err
                speakIfEnabled(err)
            } finally {
                _isBuildingProject.value = false
            }
        }
    }

    fun toggleSideGestureOtherAppsOnly(otherAppsOnly: Boolean) {
        JarvisRuntimeBus.setSideGestureOtherAppsOnly(otherAppsOnly)
        if (isBackgroundActive.value) {
            JarvisBackgroundService.syncVisibility(appContext)
        }
        speakReplyNow(
            if (otherAppsOnly) "Side gesture set to appear only in background & other apps."
            else "Side gesture always visible when Jarvis is active."
        )
    }

    fun toggleScreenOffVoice(enabled: Boolean) {
        JarvisRuntimeBus.setScreenOffVoiceEnabled(enabled)
        if (isBackgroundActive.value) {
            JarvisBackgroundService.syncVisibility(appContext)
        }
        speakReplyNow(
            if (enabled) "Off-screen voice listening enabled."
            else "Off-screen voice listening turned off."
        )
    }

    fun activateJarvisMaster() {
        val perms = deviceManager.checkPermissions()
        _permissions.value = perms
        JarvisRuntimeBus.setUserPausedBackground(false)
        JarvisRuntimeBus.setBackgroundRunning(
            running = true,
            overlayVisible = JarvisRuntimeBus.isOverlayVisible.value
        )
        JarvisBackgroundService.start(appContext)

        if (!perms.overlayGranted) {
            _requestOverlayPromptSignal.tryEmit(Unit)
        }

        val greeting = when (voiceSettings.value.languageMode) {
            VoiceLanguageMode.HINDI ->
                "जार्विस सक्रिय है। अब आप मैसेज, वॉइस कमांड और बैकग्राउंड साइड जेस्चर चला सकते हैं।"
            VoiceLanguageMode.AUTO, VoiceLanguageMode.ENGLISH ->
                if (!perms.overlayGranted) {
                    "Jarvis activated! Allow Display Over Other Apps to keep the side gesture visible in background."
                } else {
                    "Jarvis activated! You can now message, voice command, and use the side gesture in background."
                }
        }
        _statusBanner.value = greeting
        if (voiceSettings.value.autoSpeakReplies && !voiceSettings.value.isMuted) {
            voiceEngine.speak(greeting) {
                if (isBackgroundActive.value &&
                    deviceManager.checkPermissions().micGranted &&
                    _selectedTab.value == JarvisTab.CORE
                ) {
                    startVoiceInteraction()
                }
            }
        } else if (perms.micGranted) {
            startVoiceInteraction()
        }
        refreshPermissionsAndContacts()
    }

    fun toggleBackgroundJarvis(enable: Boolean) {
        JarvisRuntimeBus.setUserPausedBackground(!enable)
        if (enable) {
            JarvisRuntimeBus.setBackgroundRunning(
                running = true,
                overlayVisible = JarvisRuntimeBus.isOverlayVisible.value
            )
            JarvisBackgroundService.start(appContext)
            val overlayOk = deviceManager.checkPermissions().overlayGranted
            if (!overlayOk) {
                _requestOverlayPromptSignal.tryEmit(Unit)
            }
            val msg = if (overlayOk) {
                "Jarvis active! Messaging, voice commands, and background side gesture are ready."
            } else {
                "Jarvis active! Allow Display Over Other Apps to show the side gesture in background."
            }
            _statusBanner.value = msg
            speakIfEnabled(msg)
        } else {
            JarvisRuntimeBus.setChatGptVoiceModeActive(false)
            JarvisRuntimeBus.setBackgroundRunning(running = false, overlayVisible = false)
            lastCommandFromVoice = false
            suppressAutoReloopOnce = true
            voiceEngine.stopListening()
            JarvisBackgroundService.stop(appContext)
            val pausedMsg = "Jarvis deactivated. Side gesture hidden and voice/message commands paused."
            _statusBanner.value = pausedMsg
            speakReplyNow(pausedMsg)
        }
        refreshPermissionsAndContacts()
    }

    fun updateVoiceSettings(
        pitch: Float? = null,
        speechRate: Float? = null,
        autoSpeak: Boolean? = null,
        continuous: Boolean? = null,
        wakeWordEnabled: Boolean? = null,
        isMuted: Boolean? = null,
        languageMode: VoiceLanguageMode? = null,
        orbGestures: OrbGesturePreferences? = null
    ) {
        viewModelScope.launch {
            voiceEngine.updateVoiceSettings(
                pitch = pitch,
                speechRate = speechRate,
                autoSpeakReplies = autoSpeak,
                continuousListening = continuous,
                wakeWordEnabled = wakeWordEnabled,
                isMuted = isMuted,
                languageMode = languageMode,
                orbGestures = orbGestures
            )
        }
    }

    fun toggleMute() {
        val nextMuted = !voiceSettings.value.isMuted
        JarvisRuntimeBus.setMuted(nextMuted)
        if (nextMuted) {
            voiceEngine.stopSpeaking()
        }
        updateVoiceSettings(isMuted = nextMuted)
        val msg = if (nextMuted) "Jarvis voice muted." else "Jarvis voice unmuted."
        _statusBanner.value = msg
        if (!nextMuted) {
            speakReplyNow(msg)
        }
    }

    fun toggleWakeWord(enabled: Boolean) {
        JarvisRuntimeBus.setWakeWordEnabled(enabled)
        updateVoiceSettings(wakeWordEnabled = enabled)
        speakReplyNow(
            if (enabled) "Wake word 'Jarvis' enabled."
            else "Wake word 'Jarvis' paused."
        )
    }

    fun updateOrbGestureAction(
        tap: OrbGestureAction? = null,
        doubleTap: OrbGestureAction? = null,
        swipe: OrbGestureAction? = null
    ) {
        val cur = voiceSettings.value.orbGestures
        val updated = cur.copy(
            tapAction = tap ?: cur.tapAction,
            doubleTapAction = doubleTap ?: cur.doubleTapAction,
            swipeAction = swipe ?: cur.swipeAction
        )
        JarvisRuntimeBus.setOrbGesturePrefs(updated)
        updateVoiceSettings(orbGestures = updated)
        val msg = "Floating orb gestures updated."
        _statusBanner.value = msg
        speakReplyNow(msg)
    }

    fun stopBackgroundListeningNow() {
        JarvisBackgroundService.stopListening(appContext)
        voiceEngine.stopListening()
        val msg = "Stopped background microphone listening."
        _statusBanner.value = msg
        speakReplyNow(msg)
    }

    fun openBlankMessageComposer() {
        _pendingMessageContacts.value = emptyList()
        JarvisRuntimeBus.setPendingMessageDraft(
            MessageDraft(
                id = UUID.randomUUID().toString(),
                recipientName = "",
                phoneNumber = "",
                body = ""
            )
        )
    }

    private fun resolveLastShareableJarvisText(): String {
        val fromStream = _streamingReply.value?.trim().orEmpty()
        if (fromStream.isNotBlank()) return fromStream
        val recentTurns = (memoriesState.value as? UiState.Success)?.data.orEmpty()
        val latestJarvis = recentTurns.firstOrNull {
            it.speaker == MemorySpeaker.JARVIS.name &&
                it.actionType == JarvisActionType.NONE.name &&
                it.text.isNotBlank()
        }?.text?.trim().orEmpty()
        if (latestJarvis.isNotBlank()) return latestJarvis
        return _statusBanner.value?.trim().orEmpty()
    }

    private fun speakWithPermissionFollowUp(text: String, listenAfter: Boolean) {
        val settings = voiceSettings.value
        val shouldListen = listenAfter &&
            _selectedTab.value == JarvisTab.CORE &&
            deviceManager.checkPermissions().micGranted &&
            !JarvisRuntimeBus.incomingCall.value.isRinging
        suppressAutoReloopOnce = false
        if (settings.autoSpeakReplies && !settings.isMuted) {
            voiceEngine.speak(text) {
                if (shouldListen) {
                    startVoiceInteraction()
                }
            }
        } else if (shouldListen) {
            startVoiceInteraction()
        }
    }

    private fun prepareMessageDraft(
        recipientQuery: String,
        body: String,
        contactsList: List<DeviceContact>,
        listenForConfirm: Boolean = lastCommandFromVoice || chatGptVoiceMode.value
    ) {
        val cleanRecipient = recipientQuery.trim()
        val cleanBody = body.trim()
        val isHindi = voiceSettings.value.languageMode == VoiceLanguageMode.HINDI
        val matches = if (cleanRecipient.isNotEmpty()) {
            deviceManager.findMatchingContacts(cleanRecipient, contactsList)
        } else {
            emptyList()
        }

        when {
            matches.size == 1 -> {
                val target = matches.first()
                _pendingMessageContacts.value = emptyList()
                JarvisRuntimeBus.setPendingMessageDraft(
                    MessageDraft(
                        id = UUID.randomUUID().toString(),
                        recipientName = target.name,
                        phoneNumber = target.phoneNumber,
                        body = cleanBody
                    )
                )
                val preview = cleanBody.take(120)
                val msg = when {
                    cleanBody.isBlank() && isHindi ->
                        "सर, ${target.name} को क्या मैसेज भेजना है? बस बोलें।"
                    cleanBody.isBlank() ->
                        "Sir, what message should I send to ${target.name}?"
                    isHindi ->
                        "सर, क्या मैं ${target.name} को यह मैसेज भेज दूँ: \"$preview\"? हाँ बोलेंगे तो अभी भेज दूँगा।"
                    else ->
                        "Sir, shall I send this to ${target.name}: \"$preview\"? Say yes to send or no to cancel."
                }
                _statusBanner.value = msg
                viewModelScope.launch {
                    memoryRepository.logMemoryTurn(
                        userId = currentUserId,
                        speaker = MemorySpeaker.JARVIS,
                        text = msg,
                        contextApp = "Messaging",
                        actionType = JarvisActionType.SEND_MESSAGE
                    )
                }
                speakWithPermissionFollowUp(msg, listenAfter = listenForConfirm)
            }
            matches.size > 1 -> {
                _pendingMessageContacts.value = matches.take(5)
                JarvisRuntimeBus.setPendingMessageDraft(
                    MessageDraft(
                        id = UUID.randomUUID().toString(),
                        recipientName = cleanRecipient,
                        phoneNumber = "",
                        body = cleanBody,
                        awaitingContactMatch = true
                    )
                )
                val msg = if (isHindi) {
                    "$cleanRecipient नाम के ${matches.size} कॉन्टैक्ट मिले। चुनें किसे भेजना है।"
                } else {
                    "I found ${matches.size} contacts matching $cleanRecipient. Pick who should receive this message."
                }
                _statusBanner.value = msg
                speakIfEnabled(msg)
            }
            else -> {
                _pendingMessageContacts.value = emptyList()
                JarvisRuntimeBus.setPendingMessageDraft(
                    MessageDraft(
                        id = UUID.randomUUID().toString(),
                        recipientName = cleanRecipient,
                        phoneNumber = "",
                        body = cleanBody
                    )
                )
                val msg = if (!deviceManager.checkPermissions().contactsGranted && cleanRecipient.isNotEmpty()) {
                    _requestContactCallPermissionSignal.tryEmit(Unit)
                    "Draft opened for $cleanRecipient. Allow Contacts permission or type the phone number to confirm sending."
                } else if (cleanRecipient.isNotEmpty()) {
                    "Sir, I couldn't find $cleanRecipient in your contacts. Enter their number below and tap Confirm & Send."
                } else {
                    "Draft opened. Enter recipient number and tap Confirm & Send."
                }
                _statusBanner.value = msg
                speakIfEnabled(msg)
            }
        }
    }

    fun selectMessageContact(contact: DeviceContact) {
        val current = JarvisRuntimeBus.pendingMessageDraft.value ?: MessageDraft(id = UUID.randomUUID().toString())
        _pendingMessageContacts.value = emptyList()
        JarvisRuntimeBus.setPendingMessageDraft(
            current.copy(
                recipientName = contact.name,
                phoneNumber = contact.phoneNumber,
                awaitingContactMatch = false
            )
        )
        val prompt = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
            "सर, क्या मैं ${contact.name} को यह मैसेज भेज दूँ? हाँ या ना बोलें।"
        } else {
            "Sir, shall I send this to ${contact.name}? Say yes to send."
        }
        speakWithPermissionFollowUp(prompt, listenAfter = lastCommandFromVoice || chatGptVoiceMode.value)
    }

    fun updateMessageDraft(
        recipientName: String? = null,
        phoneNumber: String? = null,
        body: String? = null
    ) {
        val cur = JarvisRuntimeBus.pendingMessageDraft.value ?: return
        JarvisRuntimeBus.setPendingMessageDraft(
            cur.copy(
                recipientName = recipientName ?: cur.recipientName,
                phoneNumber = phoneNumber ?: cur.phoneNumber,
                body = body ?: cur.body
            )
        )
    }

    fun confirmAndSendMessageDraft() {
        val draft = JarvisRuntimeBus.pendingMessageDraft.value ?: return
        val isHindi = voiceSettings.value.languageMode == VoiceLanguageMode.HINDI
        if (draft.body.isBlank()) {
            val ask = if (isHindi) "सर, पहले मैसेज बताएं कि क्या लिखना है।" else "Your message is empty, Sir. What would you like to say?"
            _errorMessage.value = ask
            speakWithPermissionFollowUp(ask, listenAfter = lastCommandFromVoice || chatGptVoiceMode.value)
            return
        }
        val opened = deviceManager.openSmsComposer(draft.phoneNumber, draft.body)
        if (opened) {
            val recipientLabel = draft.recipientName.ifBlank { draft.phoneNumber.ifBlank { "recipient" } }
            val msg = if (isHindi) {
                "जी सर! $recipientLabel को यह मैसेज भेज रहा हूँ।"
            } else {
                "Yes Sir! Sending this to $recipientLabel now."
            }
            JarvisRuntimeBus.setPendingMessageDraft(null)
            _pendingMessageContacts.value = emptyList()
            _statusBanner.value = msg
            viewModelScope.launch {
                memoryRepository.logMemoryTurn(
                    userId = currentUserId,
                    speaker = MemorySpeaker.JARVIS,
                    text = "Confirmed & dispatched SMS to $recipientLabel: \"${draft.body}\"",
                    contextApp = "Messaging",
                    actionType = JarvisActionType.SEND_MESSAGE
                )
            }
            suppressAutoReloopOnce = true
            speakIfEnabled(msg)
        } else {
            val err = "No SMS app available on this device to send messages."
            _errorMessage.value = err
            speakIfEnabled(err)
        }
    }

    private fun cancelPendingMessageDraft(fromVoice: Boolean) {
        JarvisRuntimeBus.setPendingMessageDraft(null)
        _pendingMessageContacts.value = emptyList()
        val msg = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
            "ठीक है सर, मैंने मैसेज भेजना रद्द कर दिया।"
        } else {
            "Okay Sir, I cancelled sending that message."
        }
        _statusBanner.value = msg
        viewModelScope.launch {
            memoryRepository.logMemoryTurn(
                userId = currentUserId,
                speaker = MemorySpeaker.JARVIS,
                text = msg,
                contextApp = "Messaging",
                actionType = JarvisActionType.NONE
            )
        }
        speakWithPermissionFollowUp(msg, listenAfter = chatGptVoiceMode.value && fromVoice)
    }

    fun dismissMessageDraft() {
        JarvisRuntimeBus.setPendingMessageDraft(null)
        _pendingMessageContacts.value = emptyList()
    }

    fun readVisibleMessagesAloud() {
        val draft = JarvisRuntimeBus.pendingMessageDraft.value
        val snap = screenContext.value
        val msg = when {
            snap.visibleTexts.isNotEmpty() && snap.packageName.lowercase().let { pkg ->
                pkg.contains("messaging") || pkg.contains("sms") || pkg.contains("mms") ||
                    pkg.contains("whatsapp") || pkg.contains("telegram") || pkg.contains("messages")
            } -> {
                "Messages visible in ${snap.appLabel}: " + snap.visibleTexts.take(8).joinToString(". ")
            }
            draft != null && draft.body.isNotBlank() -> {
                val target = draft.recipientName.ifBlank { draft.phoneNumber.ifBlank { "your contact" } }
                "Draft message to $target reads: ${draft.body}"
            }
            !deviceManager.checkPermissions().accessibilityEnabled -> {
                "Android restricts background inbox reading (READ_SMS) for non-default SMS apps. Turn on Jarvis Screen Vision (Accessibility) in Control Hub and open your chat app to hear messages aloud."
            }
            else -> {
                "Open Messages or WhatsApp on screen and tap Watch / Read Messages so I can read visible chats aloud."
            }
        }
        _statusBanner.value = msg
        speakIfEnabled(msg)
    }

    fun switchVoiceLanguage(mode: VoiceLanguageMode, fromVoice: Boolean = lastCommandFromVoice) {
        lastCommandFromVoice = fromVoice
        suppressAutoReloopOnce = false
        voiceEngine.setLanguageModeImmediate(mode)
        val confirm = when (mode) {
            VoiceLanguageMode.HINDI ->
                "ठीक है बॉस! अब से मैं आपसे केवल हिंदी में बात करूँगा। बताओ क्या मदद करूँ?"
            VoiceLanguageMode.ENGLISH ->
                "Got it boss! I will talk strictly in English from now on. What can I help with?"
            VoiceLanguageMode.AUTO ->
                "Bilingual Auto mode active—Hindi and English are both ready."
        }
        _statusBanner.value = confirm
        viewModelScope.launch {
            memoryRepository.logMemoryTurn(
                userId = currentUserId,
                speaker = MemorySpeaker.JARVIS,
                text = confirm,
                contextApp = "Voice Language",
                actionType = JarvisActionType.NONE
            )
        }
        val shouldReloop = fromVoice &&
            voiceSettings.value.continuousListening &&
            _selectedTab.value == JarvisTab.CORE
        if (voiceSettings.value.autoSpeakReplies && !voiceSettings.value.isMuted) {
            voiceEngine.speak(confirm) {
                if (shouldReloop &&
                    deviceManager.checkPermissions().micGranted &&
                    !JarvisRuntimeBus.incomingCall.value.isRinging
                ) {
                    startVoiceInteraction()
                }
            }
        } else if (shouldReloop && deviceManager.checkPermissions().micGranted) {
            startVoiceInteraction()
        }
    }

    fun cycleVoiceLanguage() {
        val modes = VoiceLanguageMode.entries
        val next = modes[(modes.indexOf(voiceSettings.value.languageMode) + 1) % modes.size]
        voiceEngine.setLanguageModeImmediate(next)
        val confirm = when (next) {
            VoiceLanguageMode.AUTO -> "Bilingual Auto mode: Hindi and English ready."
            VoiceLanguageMode.ENGLISH -> "English voice mode active."
            VoiceLanguageMode.HINDI -> "हिंदी वॉइस मोड सक्रिय है।"
        }
        _statusBanner.value = confirm
        speakIfEnabled(confirm)
    }

    fun startChatGptVoiceMode(fromVoice: Boolean = false) {
        if (!isBackgroundActive.value) {
            notifyActivationRequired()
            return
        }
        JarvisRuntimeBus.setChatGptVoiceModeActive(true)
        lastCommandFromVoice = true
        suppressAutoReloopOnce = false
        if (voiceSettings.value.isMuted) {
            JarvisRuntimeBus.setMuted(false)
            updateVoiceSettings(isMuted = false, autoSpeak = true, continuous = true)
        } else {
            updateVoiceSettings(autoSpeak = true, continuous = true)
        }

        val welcome = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
            "चैटजीपीटी स्टाइल लाइव वॉइस मोड चालू है बॉस! कोई भी सवाल पूछो—मैं सुन रहा हूँ और मज़ेदार जवाब दूँगा।"
        } else {
            "ChatGPT-style live voice mode is ON, boss! Ask me anything—I'm listening nonstop with witty answers and funny ideas!"
        }
        _statusBanner.value = welcome
        _funnySuggestions.value = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
            listOf("आज की मज़ेदार खबर सुनाओ", "मेरा मज़ेदार रोस्ट करो", "कोडिंग में कुछ कमाल बताओ")
        } else {
            listOf("Roast my day with a joke", "Explain black holes like I'm five", "Give me a wild trivia fact")
        }
        viewModelScope.launch {
            memoryRepository.logMemoryTurn(
                userId = currentUserId,
                speaker = MemorySpeaker.JARVIS,
                text = welcome,
                contextApp = "ChatGPT Voice Mode",
                actionType = JarvisActionType.NONE
            )
        }
        voiceEngine.speak(welcome) {
            if (isBackgroundActive.value &&
                deviceManager.checkPermissions().micGranted &&
                _selectedTab.value == JarvisTab.CORE &&
                !JarvisRuntimeBus.incomingCall.value.isRinging
            ) {
                startVoiceInteraction()
            } else if (!deviceManager.checkPermissions().micGranted && !fromVoice) {
                _requestMicPermissionSignal.tryEmit(Unit)
            }
        }
    }

    fun stopChatGptVoiceMode() {
        JarvisRuntimeBus.setChatGptVoiceModeActive(false)
        lastCommandFromVoice = false
        suppressAutoReloopOnce = true
        voiceEngine.stopListening()
        val bye = if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) {
            "लाइव वॉइस मोड बंद कर दिया है। जब चाहें फिर से बोलें 'वॉइस मोड चालू करो'।"
        } else {
            "Live voice mode paused. Say 'Start voice mode' anytime to jump back in!"
        }
        _statusBanner.value = bye
        speakReplyNow(bye)
    }

    fun triggerFunnySuggestions(fromVoice: Boolean = false) {
        if (!isBackgroundActive.value) {
            notifyActivationRequired()
            return
        }
        viewModelScope.launch {
            _isThinking.value = true
            try {
                val snap = screenContext.value
                val bundle = aiRepository.generateFunnySuggestions(
                    appLabel = snap.appLabel,
                    visibleTextLines = snap.visibleTexts,
                    voiceLanguageMode = voiceSettings.value.languageMode
                )
                _funnySuggestions.value = bundle.suggestions
                JarvisRuntimeBus.setOverlayFunnySuggestions(bundle.suggestions)
                val fullText = buildString {
                    append(bundle.laughOpener)
                    if (bundle.suggestions.isNotEmpty()) {
                        append("\n")
                        append(bundle.suggestions.joinToString(" • "))
                    }
                }
                _statusBanner.value = fullText
                memoryRepository.logMemoryTurn(
                    userId = currentUserId,
                    speaker = MemorySpeaker.JARVIS,
                    text = fullText,
                    contextApp = "Funny Suggestions",
                    actionType = JarvisActionType.NONE
                )
                lastCommandFromVoice = fromVoice || chatGptVoiceMode.value
                val spoken = buildString {
                    append(bundle.laughOpener)
                    bundle.suggestions.firstOrNull()?.let { first ->
                        append(if (voiceSettings.value.languageMode == VoiceLanguageMode.HINDI) " सुझाव: $first" else " Try asking: $first")
                    }
                }
                speakIfEnabled(spoken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorMessage.value = e.localizedMessage ?: "Couldn't load funny suggestions right now."
            } finally {
                _isThinking.value = false
            }
        }
    }

    private suspend fun handleFeatureToggleCommand(
        feature: JarvisFeatureKind,
        enable: Boolean,
        fromVoice: Boolean
    ) {
        val isHindi = voiceSettings.value.languageMode == VoiceLanguageMode.HINDI
        val reply = when (feature) {
            JarvisFeatureKind.VOICE_ANSWER_MODE -> {
                if (enable) {
                    startChatGptVoiceMode(fromVoice = fromVoice)
                    return
                } else {
                    stopChatGptVoiceMode()
                    return
                }
            }
            JarvisFeatureKind.FLOATING_ORB_BG -> {
                if (enable) {
                    activateJarvisMaster()
                    return
                } else {
                    toggleBackgroundJarvis(false)
                    return
                }
            }
            JarvisFeatureKind.SCREEN_OFF_VOICE -> {
                JarvisRuntimeBus.setScreenOffVoiceEnabled(enable)
                JarvisBackgroundService.syncVisibility(appContext)
                if (isHindi) {
                    if (enable) "स्क्रीन बंद वॉइस लिसनिंग चालू कर दी है।" else "स्क्रीन बंद वॉइस लिसनिंग बंद कर दी है।"
                } else {
                    if (enable) "Screen-off voice listening turned ON." else "Screen-off voice listening turned OFF."
                }
            }
            JarvisFeatureKind.WAKE_WORD -> {
                JarvisRuntimeBus.setWakeWordEnabled(enable)
                updateVoiceSettings(wakeWordEnabled = enable)
                if (isHindi) {
                    if (enable) "'जार्विस' वेक वर्ड चालू हो गया है।" else "'जार्विस' वेक वर्ड बंद कर दिया है।"
                } else {
                    if (enable) "Wake word 'Jarvis' turned ON." else "Wake word 'Jarvis' turned OFF."
                }
            }
            JarvisFeatureKind.VOICE_MUTE -> {
                JarvisRuntimeBus.setMuted(enable)
                updateVoiceSettings(isMuted = enable)
                if (enable) {
                    voiceEngine.stopSpeaking()
                    suppressAutoReloopOnce = true
                    if (isHindi) "जार्विस की आवाज म्यूट कर दी है।" else "Jarvis voice muted."
                } else {
                    if (isHindi) "आवाज वापस चालू है बॉस!" else "Voice is back ON, boss!"
                }
            }
            JarvisFeatureKind.CALL_ANNOUNCER -> {
                toggleAnnounceIncomingCalls(enable)
                if (isHindi) {
                    if (enable) "इनकमिंग कॉलर अनाउंसर चालू कर दिया है।" else "इनकमिंग कॉलर अनाउंसर बंद कर दिया है।"
                } else {
                    if (enable) "Incoming call caller-name announcer turned ON." else "Incoming call announcer turned OFF."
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
                    updateVoiceSettings(
                        autoSpeak = true,
                        continuous = true,
                        wakeWordEnabled = true,
                        isMuted = false
                    )
                    JarvisBackgroundService.start(appContext)
                    val perms = deviceManager.checkPermissions()
                    if (!perms.overlayGranted) {
                        _requestOverlayPromptSignal.tryEmit(Unit)
                    }
                    if (!perms.phoneStateGranted || !perms.answerCallsGranted) {
                        _requestCallAnswerPermissionSignal.tryEmit(Unit)
                    }
                    if (isHindi) {
                        "बूम! सारे फीचर चालू हो गए—लाइव वॉइस मोड, फ्लोटिंग ऑर्ब, वेक वर्ड, कॉलर अनाउंसर और स्क्रीन-ऑफ वॉइस!"
                    } else {
                        "All Jarvis features activated! Live ChatGPT voice mode, floating orb gestures, wake word, caller announcer, and screen-off listening are all ON."
                    }
                } else {
                    JarvisRuntimeBus.setChatGptVoiceModeActive(false)
                    toggleBackgroundJarvis(false)
                    return
                }
            }
        }

        _statusBanner.value = reply
        memoryRepository.logMemoryTurn(
            userId = currentUserId,
            speaker = MemorySpeaker.JARVIS,
            text = reply,
            contextApp = "Feature Control",
            actionType = JarvisActionType.NONE
        )
        speakIfEnabled(reply)
    }

    private suspend fun handleOpenHubFeature(nav: JarvisFeatureNav) {
        val isHindi = voiceSettings.value.languageMode == VoiceLanguageMode.HINDI
        val reply = when (nav) {
            JarvisFeatureNav.HOLOGRAM_STUDIO -> {
                _selectedTab.value = JarvisTab.HOLOGRAM
                if (isHindi) "3D होलोग्राम स्टूडियो खोल दिया है। किसी भी प्रोडक्ट का नाम बोलें!" else "3D Hologram Studio is open! Say any product name to project it."
            }
            JarvisFeatureNav.FORGE_STUDIO -> {
                _selectedTab.value = JarvisTab.CORE
                _showForgeStudio.value = true
                if (isHindi) "गेम और ऐप फोर्ज खोल दिया है!" else "Game & App Forge is open! Tell me what to build."
            }
            JarvisFeatureNav.SCREEN_VISION -> {
                _selectedTab.value = JarvisTab.SCREEN
                if (isHindi) "स्क्रीन विज़न खोल दिया है।" else "Screen Vision is open."
            }
            JarvisFeatureNav.MEMORY_VAULT -> {
                _selectedTab.value = JarvisTab.MEMORY
                if (isHindi) "मेमोरी वॉल्ट खोल दिया है।" else "Memory Vault is open."
            }
            JarvisFeatureNav.CONTROL_HUB -> {
                _selectedTab.value = JarvisTab.CONTROL
                if (isHindi) "कंट्रोल और परमिशन हब खोल दिया है।" else "Control Hub is open."
            }
            JarvisFeatureNav.MESSAGING -> {
                _selectedTab.value = JarvisTab.CORE
                openBlankMessageComposer()
                if (isHindi) "मैसेज कंपोज़र खोल दिया है। किसको भेजना है और क्या लिखना है बताएं।" else "Message composer opened! Tell me who to text and what to say."
            }
            JarvisFeatureNav.CORE_CHAT -> {
                _showForgeStudio.value = false
                _selectedTab.value = JarvisTab.CORE
                if (isHindi) "जार्विस होम पर वापस आ गए।" else "Back in Jarvis Core."
            }
        }
        _statusBanner.value = reply
        memoryRepository.logMemoryTurn(
            userId = currentUserId,
            speaker = MemorySpeaker.JARVIS,
            text = reply,
            contextApp = "Navigation",
            actionType = JarvisActionType.NONE
        )
        speakIfEnabled(reply)
    }

    fun speakIfEnabled(text: String) {
        val settings = voiceSettings.value
        val shouldReloop = (lastCommandFromVoice || chatGptVoiceMode.value) &&
            !suppressAutoReloopOnce &&
            (settings.continuousListening || chatGptVoiceMode.value) &&
            _selectedTab.value == JarvisTab.CORE
        suppressAutoReloopOnce = false
        if (settings.autoSpeakReplies && !settings.isMuted) {
            voiceEngine.speak(text) {
                if (shouldReloop &&
                    deviceManager.checkPermissions().micGranted &&
                    !JarvisRuntimeBus.incomingCall.value.isRinging
                ) {
                    startVoiceInteraction()
                }
            }
        } else if (shouldReloop && deviceManager.checkPermissions().micGranted) {
            startVoiceInteraction()
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceEngine.release()
    }
}
