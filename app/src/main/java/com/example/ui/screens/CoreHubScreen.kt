package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Message
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.DeviceContact
import com.example.data.model.MemorySpeaker
import com.example.data.model.MemoryTurn
import com.example.data.model.MessageDraft
import com.example.data.model.UiState
import com.example.data.model.VoiceLanguageMode
import com.example.data.model.WebSourceCitation
import com.example.ui.components.JarvisArcOrb
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HologramAmber
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeuralCobalt
import com.example.ui.theme.ObsidianDeep
import com.example.ui.viewmodel.JarvisTab
import com.example.ui.viewmodel.JarvisViewModel

@Composable
fun CoreHubScreen(
    viewModel: JarvisViewModel,
    modifier: Modifier = Modifier
) {
    val isListening by viewModel.voiceEngine.isListening.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.voiceEngine.isSpeaking.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.voiceEngine.partialTranscript.collectAsStateWithLifecycle()
    val micAmplitude by viewModel.voiceEngine.micAmplitude.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceEngine.voiceError.collectAsStateWithLifecycle()

    val isThinking by viewModel.isThinking.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val latestWebSources by viewModel.latestWebSources.collectAsStateWithLifecycle()
    val latestSearchQueries by viewModel.latestSearchQueries.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val screenContext by viewModel.screenContext.collectAsStateWithLifecycle()
    val isBgActive by viewModel.isBackgroundActive.collectAsStateWithLifecycle()
    val isBgListening by viewModel.isBackgroundListening.collectAsStateWithLifecycle()
    val pendingContacts by viewModel.pendingContactMatches.collectAsStateWithLifecycle()
    val pendingMessageDraft by viewModel.pendingMessageDraft.collectAsStateWithLifecycle()
    val pendingMessageContacts by viewModel.pendingMessageContacts.collectAsStateWithLifecycle()
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val voiceSettings by viewModel.voiceSettings.collectAsStateWithLifecycle()
    val showForgeStudio by viewModel.showForgeStudio.collectAsStateWithLifecycle()
    val incomingCall by viewModel.incomingCall.collectAsStateWithLifecycle()
    val chatGptVoiceMode by viewModel.chatGptVoiceMode.collectAsStateWithLifecycle()
    val funnySuggestions by viewModel.funnySuggestions.collectAsStateWithLifecycle()

    val uriHandler = LocalUriHandler.current
    var commandInput by remember { mutableStateOf("") }

    if (showForgeStudio) {
        ForgeStudioScreen(
            viewModel = viewModel,
            modifier = modifier
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 680.dp)
                .fillMaxWidth()
        ) {
            // Top Bar: Status Indicator + Activate / Active Jarvis Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    !isBgActive -> MaterialTheme.colorScheme.outline
                                    isListening -> ArcCyan
                                    isThinking -> HologramAmber
                                    isSpeaking -> NeuralCobalt
                                    chatGptVoiceMode -> JarvisEmerald
                                    else -> JarvisEmerald
                                }
                            )
                    )
                    Text(
                        text = when {
                            !isBgActive -> "JARVIS INACTIVE"
                            isListening -> "LISTENING"
                            isThinking -> "NEURAL THINKING"
                            isSpeaking -> "JARVIS SPEAKING"
                            chatGptVoiceMode -> "CHATGPT VOICE LIVE"
                            else -> "JARVIS ACTIVE"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (!isBgActive) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else if (chatGptVoiceMode) {
                            JarvisEmerald
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isBgActive && chatGptVoiceMode) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                            modifier = Modifier
                                .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { viewModel.stopChatGptVoiceMode() }
                                .testTag("end_chatgpt_voice_pill")
                        ) {
                            Text(
                                text = "END VOICE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isBgActive) {
                            JarvisEmerald.copy(alpha = 0.18f)
                        } else {
                            ArcCyan
                        },
                        modifier = Modifier
                            .border(
                                width = 1.dp,
                                color = if (isBgActive) JarvisEmerald else ArcCyan,
                                shape = RoundedCornerShape(20.dp)
                            )
                            .clip(RoundedCornerShape(20.dp))
                            .clickable {
                                if (isBgActive) {
                                    viewModel.toggleBackgroundJarvis(false)
                                } else {
                                    viewModel.activateJarvisMaster()
                                }
                            }
                            .testTag("activate_jarvis_button")
                    ) {
                        Text(
                            text = if (isBgActive) "Active ✓" else "Activate Jarvis",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isBgActive) JarvisEmerald else ObsidianDeep,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            // Orb Hero + Live Transcript (tap orb to talk or interrupt when Active)
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                JarvisArcOrb(
                    isListening = isListening && isBgActive,
                    isSpeaking = isSpeaking,
                    isThinking = isThinking,
                    isMuted = voiceSettings.isMuted || !isBgActive,
                    micAmplitude = micAmplitude,
                    onClick = {
                        if (!isBgActive) {
                            viewModel.notifyActivationRequired()
                        } else {
                            when {
                                isListening -> viewModel.stopVoiceListening()
                                isSpeaking -> {
                                    viewModel.voiceEngine.stopSpeaking()
                                    viewModel.startVoiceInteraction()
                                }
                                else -> viewModel.startVoiceInteraction()
                            }
                        }
                    },
                    size = 148.dp
                )

                Text(
                    text = when {
                        !isBgActive ->
                            "Tap 'Activate Jarvis' above to unlock messaging, voice commands, and side gesture."
                        partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                        isListening && voiceSettings.languageMode == VoiceLanguageMode.HINDI ->
                            "हिंदी में बोलें — कोई भी सवाल, फीचर या नाम बताएं..."
                        isListening ->
                            "Listening... ask anything or say a feature to start"
                        isThinking ->
                            "Thinking & crafting a witty reply..."
                        chatGptVoiceMode ->
                            "Live voice active (${voiceSettings.languageMode.displayLabel}) • Tap orb to speak"
                        else ->
                            "Active & side gesture armed • Tap orb or message anytime"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        !isBgActive -> HologramAmber
                        partialTranscript.isNotBlank() -> ArcCyan
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)
                )

                if (isThinking) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(3.dp)
                            .padding(bottom = 6.dp)
                            .clip(CircleShape),
                        color = ArcCyan,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }
            }

            // Funny Suggestions Strip (visible when Jarvis is active)
            AnimatedVisibility(visible = isBgActive && funnySuggestions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    funnySuggestions.forEach { idea ->
                        AssistChip(
                            onClick = { viewModel.submitCommand(idea, fromVoice = chatGptVoiceMode) },
                            label = { Text(idea, style = MaterialTheme.typography.bodySmall) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = HologramAmber,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            border = AssistChipDefaults.assistChipBorder(
                                enabled = true,
                                borderColor = HologramAmber.copy(alpha = 0.45f)
                            )
                        )
                    }
                }
            }

            // Live Incoming Call Banner (visible when ringing)
            AnimatedVisibility(visible = incomingCall.isRinging) {
                val callerDisplay = incomingCall.callerName.ifBlank {
                    incomingCall.phoneNumber.ifBlank { "Unknown Caller" }
                }
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .border(1.5.dp, JarvisEmerald, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhoneInTalk,
                                contentDescription = "Incoming call",
                                tint = JarvisEmerald,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "INCOMING CALL • $callerDisplay",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = JarvisEmerald
                                )
                                if (incomingCall.phoneNumber.isNotBlank() && incomingCall.phoneNumber != callerDisplay) {
                                    Text(
                                        text = incomingCall.phoneNumber,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { viewModel.answerIncomingCallNow() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = JarvisEmerald,
                                    contentColor = ObsidianDeep
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("pick_incoming_call_button")
                            ) {
                                Text("Pick Call", style = MaterialTheme.typography.labelLarge)
                            }
                            OutlinedButton(
                                onClick = { viewModel.declineIncomingCallNow() },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("decline_incoming_call_button")
                            ) {
                                Text("Decline", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            // Live Status Banner (ensures every spoken/system action also shows visually)
            AnimatedVisibility(visible = !statusBanner.isNullOrBlank()) {
                statusBanner?.let { banner ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .border(1.dp, ArcCyan.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = banner,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.speakReplyNow(banner) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = "Speak status aloud",
                                    tint = ArcCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { viewModel.dismissMessages() },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss status",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Error / Voice / Contact Disambiguation Banners
            val activeError = errorMessage ?: voiceError
            AnimatedVisibility(visible = activeError != null) {
                activeError?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            if (voiceError != null) {
                                TextButton(
                                    onClick = { viewModel.startDirectMicVoice() },
                                    modifier = Modifier.testTag("direct_mic_fallback_button")
                                ) {
                                    Text("Direct Mic", color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                            IconButton(
                                onClick = { viewModel.dismissMessages() },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Dismiss error",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = pendingContacts.isNotEmpty()) {
                ContactMatchPickerCard(
                    matches = pendingContacts,
                    onCallContact = { viewModel.callContactDirectly(it) },
                    onDismiss = { viewModel.dismissContactPicker() }
                )
            }

            AnimatedVisibility(visible = pendingMessageDraft != null) {
                pendingMessageDraft?.let { draft ->
                    MessageDraftConfirmationCard(
                        draft = draft,
                        contactChoices = pendingMessageContacts,
                        isListening = isListening,
                        onSelectContact = { viewModel.selectMessageContact(it) },
                        onRecipientChange = { viewModel.updateMessageDraft(recipientName = it) },
                        onPhoneChange = { viewModel.updateMessageDraft(phoneNumber = it) },
                        onBodyChange = { viewModel.updateMessageDraft(body = it) },
                        onDictateBody = {
                            if (isListening) {
                                viewModel.stopVoiceListening()
                            } else {
                                viewModel.startVoiceCaptureForField { spoken ->
                                    viewModel.updateMessageDraft(body = spoken)
                                }
                            }
                        },
                        onSpeakDraft = {
                            val who = draft.recipientName.ifBlank { draft.phoneNumber.ifBlank { "recipient" } }
                            viewModel.speakReplyNow("Message to $who: ${draft.body}")
                        },
                        onConfirmSend = { viewModel.confirmAndSendMessageDraft() },
                        onDismiss = { viewModel.dismissMessageDraft() }
                    )
                }
            }

            // Recent Verbatim Conversation Stream
            when (val state = memoriesState) {
                is UiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Syncing Jarvis Neural Memory...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                is UiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                is UiState.Success -> {
                    val turns = state.data
                    if (turns.isEmpty() && streamingReply.isNullOrBlank()) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f)
                            ),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineSubtle(), RoundedCornerShape(18.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Voice & Message Ready",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ArcCyan
                                )
                                Text(
                                    text = "All features start by voice or message! Try: \"Start voice mode\", \"Start all features\", \"Give me funny suggestions\", \"Start hologram\", \"Jarvis my screen\", \"Talk in Hindi\", or tell me any contact name to call.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            reverseLayout = true,
                            contentPadding = PaddingValues(vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val liveText = streamingReply
                            if (!liveText.isNullOrBlank()) {
                                item(key = "streaming_reply_bubble") {
                                    ConversationBubble(
                                        turn = MemoryTurn(
                                            id = "streaming_reply_bubble",
                                            speaker = MemorySpeaker.JARVIS.name,
                                            text = liveText,
                                            contextApp = "Live Web Brain"
                                        )
                                    )
                                }
                            }
                            items(turns.take(30), key = { it.id.ifBlank { it.hashCode() } }) { turn ->
                                ConversationBubble(
                                    turn = turn,
                                    onSpeak = { text -> viewModel.speakReplyNow(text) }
                                )
                            }
                        }
                    }
                }
            }

            if (latestWebSources.isNotEmpty() || latestSearchQueries.isNotEmpty()) {
                WebGroundingBar(
                    queries = latestSearchQueries,
                    sources = latestWebSources,
                    onOpenSource = { uri ->
                        try {
                            uriHandler.openUri(uri)
                        } catch (_: Exception) {
                        }
                    }
                )
            }

            // Bottom Command Input Bar (active only when Jarvis is activated)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { if (isBgActive) commandInput = it },
                    enabled = isBgActive,
                    placeholder = {
                        Text(
                            if (isBgActive) {
                                "Ask any question, live news, or command..."
                            } else {
                                "Activate Jarvis above to message or voice command..."
                            }
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ArcCyan,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (isBgActive && commandInput.isNotBlank()) {
                            viewModel.submitCommand(commandInput)
                            commandInput = ""
                        } else if (!isBgActive) {
                            viewModel.notifyActivationRequired()
                        }
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("command_text_input")
                )

                Surface(
                    shape = CircleShape,
                    color = when {
                        !isBgActive -> MaterialTheme.colorScheme.surfaceContainerLow
                        isListening -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mic_button")
                ) {
                    IconButton(onClick = {
                        if (!isBgActive) {
                            viewModel.notifyActivationRequired()
                        } else if (isListening) {
                            viewModel.stopVoiceListening()
                        } else {
                            viewModel.startVoiceInteraction()
                        }
                    }) {
                        Icon(
                            imageVector = if (isListening && isBgActive) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (isListening && isBgActive) "Stop listening" else "Start voice command",
                            tint = when {
                                !isBgActive -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                isListening -> MaterialTheme.colorScheme.onError
                                else -> ArcCyan
                            }
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = if (isBgActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("send_command_button")
                ) {
                    IconButton(
                        onClick = {
                            if (!isBgActive) {
                                viewModel.notifyActivationRequired()
                            } else if (commandInput.isNotBlank()) {
                                viewModel.submitCommand(commandInput)
                                commandInput = ""
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send command",
                            tint = if (isBgActive) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactMatchPickerCard(
    matches: List<DeviceContact>,
    onCallContact: (DeviceContact) -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .border(1.dp, ArcCyan.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Contacts, contentDescription = null, tint = ArcCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Multiple contacts matched — say full name", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss contact matches", modifier = Modifier.size(16.dp))
                }
            }
            matches.forEach { contact ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onCallContact(contact) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(contact.name, style = MaterialTheme.typography.bodyMedium)
                            Text("${contact.label} • ${contact.phoneNumber}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            text = "SAY NAME",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisEmerald
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageDraftConfirmationCard(
    draft: MessageDraft,
    contactChoices: List<DeviceContact>,
    isListening: Boolean,
    onSelectContact: (DeviceContact) -> Unit,
    onRecipientChange: (String) -> Unit,
    onPhoneChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onDictateBody: () -> Unit,
    onSpeakDraft: () -> Unit,
    onConfirmSend: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .border(1.2.dp, ArcCyan.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Message, contentDescription = null, tint = ArcCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Confirm Message Draft",
                    style = MaterialTheme.typography.titleSmall,
                    color = ArcCyan,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onSpeakDraft,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Read draft aloud",
                        tint = ArcCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("dismiss_message_draft_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Cancel message draft", modifier = Modifier.size(18.dp))
                }
            }

            if (contactChoices.isNotEmpty()) {
                Text(
                    text = "Matching contacts — tap to select:",
                    style = MaterialTheme.typography.labelSmall,
                    color = HologramAmber
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    contactChoices.forEach { contact ->
                        AssistChip(
                            onClick = { onSelectContact(contact) },
                            label = { Text("${contact.name} (${contact.phoneNumber})", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draft.recipientName,
                    onValueChange = onRecipientChange,
                    label = { Text("Recipient") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("message_recipient_input")
                )
                OutlinedTextField(
                    value = draft.phoneNumber,
                    onValueChange = onPhoneChange,
                    label = { Text("Phone") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("message_phone_input")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draft.body,
                    onValueChange = onBodyChange,
                    label = { Text("Message to send") },
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("message_body_input")
                )
                Surface(
                    shape = CircleShape,
                    color = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("message_dictate_button")
                ) {
                    IconButton(onClick = onDictateBody) {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (isListening) "Stop dictation" else "Dictate message body",
                            tint = if (isListening) MaterialTheme.colorScheme.onError else ArcCyan
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onConfirmSend,
                    enabled = draft.body.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisEmerald,
                        contentColor = ObsidianDeep
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("confirm_send_message_button")
                ) {
                    Text("Confirm & Open SMS", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("cancel_message_draft_button")
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

private sealed interface MessageSegment {
    data class Prose(val text: String) : MessageSegment
    data class CodeBlock(val language: String, val code: String) : MessageSegment
}

private fun parseMessageSegments(raw: String): List<MessageSegment> {
    val regex = Regex("```([a-zA-Z0-9_+#.-]*)\\s*\\n?([\\s\\S]*?)```")
    val segments = mutableListOf<MessageSegment>()
    var cursor = 0
    for (match in regex.findAll(raw)) {
        if (match.range.first > cursor) {
            val prose = raw.substring(cursor, match.range.first).trim()
            if (prose.isNotEmpty()) segments.add(MessageSegment.Prose(prose))
        }
        val lang = match.groupValues[1].trim().ifBlank { "code" }
        val code = match.groupValues[2].trimEnd()
        if (code.isNotEmpty()) segments.add(MessageSegment.CodeBlock(lang, code))
        cursor = match.range.last + 1
    }
    if (cursor < raw.length) {
        val tail = raw.substring(cursor).trim()
        if (tail.isNotEmpty()) segments.add(MessageSegment.Prose(tail))
    }
    return segments.ifEmpty { listOf(MessageSegment.Prose(raw)) }
}

@Composable
private fun ConversationBubble(
    turn: MemoryTurn,
    onSpeak: ((String) -> Unit)? = null
) {
    val isUser = turn.speaker == MemorySpeaker.USER.name
    val clipboard = LocalClipboardManager.current
    val segments = remember(turn.text, isUser) {
        if (isUser) listOf(MessageSegment.Prose(turn.text)) else parseMessageSegments(turn.text)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isUser) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f)
            },
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            modifier = Modifier
                .widthIn(max = 336.dp)
                .border(
                    1.dp,
                    if (isUser) NeuralCobalt.copy(alpha = 0.4f) else ArcCyan.copy(alpha = 0.35f),
                    RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = if (isUser) 16.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 16.dp
                    )
                )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isUser) "YOU" else "JARVIS",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) NeuralCobalt else ArcCyan
                    )
                    if (!turn.contextApp.isNullOrBlank()) {
                        Text(
                            text = "• ${turn.contextApp}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (!isUser && onSpeak != null) {
                        Spacer(Modifier.weight(1f))
                        IconButton(
                            onClick = { onSpeak(turn.text) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Speak reply in Jarvis voice",
                                tint = ArcCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                segments.forEach { segment ->
                    when (segment) {
                        is MessageSegment.Prose -> {
                            Text(
                                text = segment.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        is MessageSegment.CodeBlock -> {
                            var copied by remember(segment.code) { mutableStateOf(false) }
                            Surface(
                                color = ObsidianDeep,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, ArcCyan.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = segment.language.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArcCyan
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable {
                                                    clipboard.setText(AnnotatedString(segment.code))
                                                    copied = true
                                                }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = "Copy code",
                                                tint = if (copied) JarvisEmerald else ArcCyan,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = if (copied) "Copied" else "Copy",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (copied) JarvisEmerald else ArcCyan
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = segment.code,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.horizontalScroll(rememberScrollState())
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebGroundingBar(
    queries: List<String>,
    sources: List<WebSourceCitation>,
    onOpenSource: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .border(1.dp, ArcCyan.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = ArcCyan,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (queries.isNotEmpty()) {
                        "Google Search • ${queries.first()}"
                    } else {
                        "Verified Live Web Sources"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = ArcCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (sources.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sources.forEach { source ->
                        AssistChip(
                            onClick = { onOpenSource(source.uri) },
                            label = {
                                Text(
                                    text = source.domain.ifBlank { source.title },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            border = AssistChipDefaults.assistChipBorder(
                                enabled = true,
                                borderColor = ArcCyan.copy(alpha = 0.45f)
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.material3.ColorScheme.outlineSubtle() = outlineVariant
