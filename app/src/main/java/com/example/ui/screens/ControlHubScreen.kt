package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.OrbGestureAction
import com.example.data.model.VoiceLanguageMode
import com.example.service.JarvisBackgroundService
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HologramAmber
import com.example.ui.theme.JarvisEmerald
import com.example.ui.viewmodel.JarvisViewModel

@Composable
fun ControlHubScreen(
    viewModel: JarvisViewModel,
    onRequestRuntimePermissions: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val isBgActive by viewModel.isBackgroundActive.collectAsStateWithLifecycle()
    val isBgListening by viewModel.isBackgroundListening.collectAsStateWithLifecycle()
    val isOverlayVisible by viewModel.isOverlayVisible.collectAsStateWithLifecycle()
    val sideGestureOtherAppsOnly by viewModel.sideGestureOtherAppsOnly.collectAsStateWithLifecycle()
    val screenOffVoiceEnabled by viewModel.screenOffVoiceEnabled.collectAsStateWithLifecycle()
    val voiceSettings by viewModel.voiceSettings.collectAsStateWithLifecycle()
    val savedVoiceCommands by viewModel.savedVoiceCommands.collectAsStateWithLifecycle()
    val announceIncomingCalls by viewModel.announceIncomingCallsEnabled.collectAsStateWithLifecycle()
    val askVoicePickupOnCall by viewModel.askVoicePickupOnCallEnabled.collectAsStateWithLifecycle()
    val isListening by viewModel.voiceEngine.isListening.collectAsStateWithLifecycle()

    var showAddVoiceCmd by remember { mutableStateOf(false) }
    var newCmdTrigger by remember { mutableStateOf("") }
    var newCmdAction by remember { mutableStateOf("") }

    var showAddVoiceContact by remember { mutableStateOf(false) }
    var newContactName by remember { mutableStateOf("") }
    var newContactPhone by remember { mutableStateOf("") }

    var contactSearch by remember { mutableStateOf("") }
    val filteredContacts = remember(contacts, contactSearch) {
        if (contactSearch.isBlank()) contacts.take(6)
        else contacts.filter {
            it.name.contains(contactSearch, ignoreCase = true) ||
                it.phoneNumber.contains(contactSearch)
        }.take(8)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 700.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Device Control & Permissions", style = MaterialTheme.typography.headlineSmall)

            // Floating Animated Jarvis Orb & Background Service Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (isBgActive) ArcCyan else MaterialTheme.colorScheme.outline,
                        RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Layers, contentDescription = null, tint = ArcCyan)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Floating Animated JARVIS Orb", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = when {
                                    isBgActive && sideGestureOtherAppsOnly ->
                                        "Armed: animated floating orb appears over other apps (YouTube, Instagram, Messages). Tap, double-tap, swipe, or drag anywhere."
                                    isOverlayVisible ->
                                        "Floating orb visible now. Animates during listening, thinking, speaking, mute, and incoming calls."
                                    else ->
                                        "Run Jarvis foreground service to keep the animated floating orb and wake word available."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isBgActive,
                            onCheckedChange = { viewModel.toggleBackgroundJarvis(it) },
                            modifier = Modifier.testTag("background_jarvis_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Appear Only in Other Apps", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Hides floating orb inside Jarvis; shows automatically in other apps.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = sideGestureOtherAppsOnly,
                            onCheckedChange = { viewModel.toggleSideGestureOtherAppsOnly(it) },
                            modifier = Modifier.testTag("side_gesture_other_apps_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Wake Word \"Jarvis\"", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Respond to \"Jarvis\" hands-free when listening in-app or background.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = voiceSettings.wakeWordEnabled,
                            onCheckedChange = { viewModel.toggleWakeWord(it) },
                            modifier = Modifier.testTag("wake_word_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Mute Jarvis Spoken Voice", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Silences text-to-speech replies while keeping text & actions active.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = voiceSettings.isMuted,
                            onCheckedChange = { if (it != voiceSettings.isMuted) viewModel.toggleMute() },
                            modifier = Modifier.testTag("mute_voice_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Screen-Off Foreground Voice Listening", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Keeps foreground mic recognizer active with screen off where Android & OEM power policies permit.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = screenOffVoiceEnabled,
                            onCheckedChange = { viewModel.toggleScreenOffVoice(it) },
                            modifier = Modifier.testTag("off_screen_voice_switch")
                        )
                    }

                    if (isBgActive || isBgListening) {
                        OutlinedButton(
                            onClick = { viewModel.stopBackgroundListeningNow() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("stop_background_listening_button")
                        ) {
                            Icon(Icons.Rounded.MicOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Stop Background Mic Listening Now")
                        }
                    }

                    if (!permissions.overlayGranted) {
                        OutlinedButton(
                            onClick = onOpenOverlaySettings,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Allow Display Over Other Apps (Floating Orb)")
                        }
                    } else if (isBgActive) {
                        OutlinedButton(
                            onClick = { JarvisBackgroundService.triggerSideReaction(context) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Test Orb Screen Reaction Drawer")
                        }
                    }
                }
            }

            // Floating Orb Customizable Gesture Controls Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (permissions.overlayGranted) ArcCyan.copy(alpha = 0.45f) else HologramAmber.copy(alpha = 0.45f),
                        RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.TouchApp, contentDescription = null, tint = ArcCyan)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Floating Orb Gesture Controls", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (permissions.overlayGranted) {
                                    "Customize Tap, Double-Tap, and Swipe gestures on the floating orb."
                                } else {
                                    "Overlay permission required before orb gestures can trigger over other apps."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (permissions.overlayGranted) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    HologramAmber
                                }
                            )
                        }
                    }

                    GestureActionSelectorRow(
                        gestureTitle = "Single Tap",
                        selected = voiceSettings.orbGestures.tapAction,
                        enabled = permissions.overlayGranted,
                        onSelect = { viewModel.updateOrbGestureAction(tap = it) }
                    )
                    GestureActionSelectorRow(
                        gestureTitle = "Double Tap",
                        selected = voiceSettings.orbGestures.doubleTapAction,
                        enabled = permissions.overlayGranted,
                        onSelect = { viewModel.updateOrbGestureAction(doubleTap = it) }
                    )
                    GestureActionSelectorRow(
                        gestureTitle = "Swipe Inward",
                        selected = voiceSettings.orbGestures.swipeAction,
                        enabled = permissions.overlayGranted,
                        onSelect = { viewModel.updateOrbGestureAction(swipe = it) }
                    )
                }
            }

            // Saved Voice Commands Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ArcCyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Mic, contentDescription = null, tint = ArcCyan)
                            Spacer(Modifier.width(8.dp))
                            Text("Saved Voice Commands", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    if (isListening) {
                                        viewModel.stopVoiceListening()
                                    } else {
                                        viewModel.startVoiceCaptureForField { spoken ->
                                            viewModel.submitCommand(spoken, fromVoice = true)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("voice_commands_mic_button")
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                    contentDescription = if (isListening) "Stop voice input" else "Speak a voice command",
                                    tint = if (isListening) MaterialTheme.colorScheme.error else ArcCyan
                                )
                            }
                            TextButton(
                                onClick = { showAddVoiceCmd = !showAddVoiceCmd },
                                modifier = Modifier.testTag("toggle_add_voice_command")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Add voice command", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (showAddVoiceCmd) "Close" else "Save New")
                            }
                        }
                    }

                    Text(
                        text = "Speak any command hands-free. Say \"Save command <phrase> means <action>\" to teach Jarvis by voice.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (showAddVoiceCmd) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newCmdTrigger,
                                onValueChange = { newCmdTrigger = it },
                                label = { Text("When I say...") },
                                placeholder = { Text("e.g. Jarvis play music") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = newCmdAction,
                                onValueChange = { newCmdAction = it },
                                label = { Text("Jarvis will do...") },
                                placeholder = { Text("e.g. Open YouTube and watch screen") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    viewModel.addCustomVoiceCommand(newCmdTrigger, newCmdAction)
                                    newCmdTrigger = ""
                                    newCmdAction = ""
                                    showAddVoiceCmd = false
                                },
                                enabled = newCmdTrigger.isNotBlank() && newCmdAction.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Save Voice Command")
                            }
                        }
                    }

                    savedVoiceCommands.forEachIndexed { index, cmd ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${index + 1}. \"${cmd.triggerPhrase}\"",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = ArcCyan
                                    )
                                    Text(
                                        text = cmd.actionDescription,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (cmd.isBuiltIn) {
                                    Text(
                                        text = "ACTIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JarvisEmerald
                                    )
                                } else {
                                    IconButton(
                                        onClick = { viewModel.deleteCustomVoiceCommand(cmd.id) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete voice command",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Incoming Call Announcer & Permission-Gated Call Pickup Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (permissions.answerCallsGranted && permissions.phoneStateGranted) {
                            JarvisEmerald.copy(alpha = 0.65f)
                        } else {
                            ArcCyan.copy(alpha = 0.45f)
                        },
                        RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Call, contentDescription = null, tint = JarvisEmerald)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Incoming Call Assistant (When Active)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "When Jarvis is active, announces who is calling and picks up the call only with your permission.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Announce Who Is Calling", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Speaks caller name or number aloud while ringing.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = announceIncomingCalls,
                            onCheckedChange = { viewModel.toggleAnnounceIncomingCalls(it) },
                            modifier = Modifier.testTag("announce_incoming_calls_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ask Voice Permission to Pick Up", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Listens briefly after announcing so you can say \"Jarvis pick my call\" or \"Yes\".",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = askVoicePickupOnCall,
                            onCheckedChange = { viewModel.toggleAskVoicePickupOnCall(it) },
                            modifier = Modifier.testTag("ask_voice_pickup_switch")
                        )
                    }

                    val allCallPermsGranted = permissions.phoneStateGranted &&
                        permissions.callLogGranted &&
                        permissions.answerCallsGranted
                    OutlinedButton(
                        onClick = { viewModel.requestIncomingCallPermissions() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("grant_call_answer_permissions_button")
                    ) {
                        Text(
                            if (allCallPermsGranted) {
                                "Caller ID & Call Pickup Permissions Ready ✓"
                            } else {
                                "Allow Caller ID & Call Pickup Permissions"
                            }
                        )
                    }
                }
            }

            // Permissions Matrix
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Mobile Access Permissions", style = MaterialTheme.typography.titleMedium)
                        Button(
                            onClick = onRequestRuntimePermissions,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("grant_permissions_button")
                        ) {
                            Text("Grant Core")
                        }
                    }
                    PermissionRow(Icons.Rounded.Mic, "Microphone (Voice Control)", permissions.micGranted, onRequestRuntimePermissions)
                    PermissionRow(Icons.Rounded.Contacts, "Contacts (${contacts.size} synced)", permissions.contactsGranted, onRequestRuntimePermissions)
                    PermissionRow(Icons.Rounded.Call, "Direct Phone Calling", permissions.callPhoneGranted, onRequestRuntimePermissions)
                    PermissionRow(
                        Icons.Rounded.Call,
                        "Incoming Caller Detection & Number",
                        permissions.phoneStateGranted && permissions.callLogGranted,
                        { viewModel.requestIncomingCallPermissions() }
                    )
                    PermissionRow(
                        Icons.Rounded.Call,
                        "Answer Incoming Calls by Permission",
                        permissions.answerCallsGranted,
                        { viewModel.requestIncomingCallPermissions() }
                    )
                    PermissionRow(Icons.Rounded.Notifications, "Background Status Notification", permissions.notificationsGranted, onRequestRuntimePermissions)
                    PermissionRow(Icons.Rounded.Layers, "Floating Gesture Overlay", permissions.overlayGranted, onOpenOverlaySettings)
                    PermissionRow(Icons.Rounded.RemoveRedEye, "Screen Vision Accessibility", permissions.accessibilityEnabled, onOpenAccessibilitySettings)
                }
            }

            // Voice Contacts Directory (Hands-Free Calling by Name)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Voice Contacts (Hands-Free)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(
                            onClick = {
                                if (isListening) {
                                    viewModel.stopVoiceListening()
                                } else {
                                    viewModel.startVoiceCaptureForField { spoken ->
                                        viewModel.submitCommand(spoken, fromVoice = true)
                                    }
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("dialer_voice_button")
                        ) {
                            Icon(
                                imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = if (isListening) "Stop voice input" else "Speak a contact name to call",
                                tint = if (isListening) MaterialTheme.colorScheme.error else JarvisEmerald
                            )
                        }
                        TextButton(
                            onClick = { showAddVoiceContact = !showAddVoiceContact },
                            modifier = Modifier.testTag("toggle_save_voice_contact")
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = "Save contact for voice call", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (showAddVoiceContact) "Close" else "Save Contact")
                        }
                    }
                    Text(
                        text = "Just tell Jarvis a contact name (or say \"Jarvis call <name>\") to dial automatically — no call button needed.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (showAddVoiceContact) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newContactName,
                                onValueChange = { newContactName = it },
                                label = { Text("Contact Name") },
                                placeholder = { Text("e.g. Mom or Rahul") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = newContactPhone,
                                onValueChange = { newContactPhone = it },
                                label = { Text("Phone Number") },
                                placeholder = { Text("e.g. 9876543210") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    viewModel.saveVoiceContact(newContactName, newContactPhone)
                                    newContactName = ""
                                    newContactPhone = ""
                                    showAddVoiceContact = false
                                },
                                enabled = newContactName.isNotBlank() && newContactPhone.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Save for Voice Calling")
                            }
                        }
                    }
                    OutlinedTextField(
                        value = contactSearch,
                        onValueChange = { contactSearch = it },
                        placeholder = { Text("Check synced or voice-saved contacts...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!permissions.contactsGranted && contacts.isEmpty()) {
                        Text(
                            "Grant Contacts permission above or save a quick contact here so Jarvis can call anyone you name.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HologramAmber
                        )
                    } else if (filteredContacts.isEmpty()) {
                        Text(
                            "No matching contacts found on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        filteredContacts.forEach { contact ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(contact.name, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            "${contact.label} • ${contact.phoneNumber}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "VOICE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JarvisEmerald
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Jarvis Voice Profile Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = ArcCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Jarvis Voice Synthesis", style = MaterialTheme.typography.titleMedium)
                    }

                    Text("Voice Pitch (${String.format("%.2f", voiceSettings.pitch)}x)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = voiceSettings.pitch,
                        onValueChange = { viewModel.updateVoiceSettings(pitch = it) },
                        valueRange = 0.65f..1.35f,
                        colors = SliderDefaults.colors(thumbColor = ArcCyan, activeTrackColor = ArcCyan)
                    )

                    Text("Speech Cadence (${String.format("%.2f", voiceSettings.speechRate)}x)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = voiceSettings.speechRate,
                        onValueChange = { viewModel.updateVoiceSettings(speechRate = it) },
                        valueRange = 0.70f..1.45f,
                        colors = SliderDefaults.colors(thumbColor = ArcCyan, activeTrackColor = ArcCyan)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Speak Replies in Jarvis Voice", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = voiceSettings.autoSpeakReplies,
                            onCheckedChange = { viewModel.updateVoiceSettings(autoSpeak = it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Hands-Free Follow-Up Listening", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = voiceSettings.continuousListening,
                            onCheckedChange = { viewModel.updateVoiceSettings(continuous = it) }
                        )
                    }

                    Text("Voice Language (Hindi & English)", style = MaterialTheme.typography.labelSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VoiceLanguageMode.entries.forEach { mode ->
                            val selected = voiceSettings.languageMode == mode
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.updateVoiceSettings(languageMode = mode) },
                                label = { Text(mode.shortLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = ArcCyan
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("voice_lang_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.voiceEngine.speak("All systems nominal. I am listening and ready to assist.")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Test English")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.voiceEngine.speak("नमस्ते! मैं जार्विस हूँ, आपकी हिंदी और इंग्लिश दोनों में मदद के लिए तैयार हूँ।")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Test हिंदी")
                        }
                    }
                }
            }

            // Android Platform Capabilities, Security & Limitations Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ArcCyan.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = ArcCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Android Capabilities & Security Notes",
                            style = MaterialTheme.typography.titleSmall,
                            color = ArcCyan
                        )
                    }
                    Text(
                        text = "• AI Backend Security: Powered by server-managed Firebase AI Logic + Firebase App Check (zero API keys in APK). Connecting OpenAI directly requires deploying a secure proxy backend.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• Messaging & Reading Chats: Dictated messages require confirmation and dispatch via your SMS app (ACTION_SENDTO) per Play policy. Reading visible chats aloud requires enabling Jarvis Screen Vision (Accessibility); Android blocks silent READ_SMS/SEND_SMS for non-default SMS apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• Screen-Off & Calls: Background mic listening runs via Android Foreground Service (hardware low-power DSP always-on wake word requires system-level assistant integration). Call pickup uses Android 8+ ANSWER_PHONE_CALLS and explicit confirmation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GestureActionSelectorRow(
    gestureTitle: String,
    selected: OrbGestureAction,
    enabled: Boolean,
    onSelect: (OrbGestureAction) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "$gestureTitle: ${selected.label}",
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) ArcCyan else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OrbGestureAction.entries.forEach { action ->
                FilterChip(
                    selected = action == selected,
                    enabled = enabled,
                    onClick = { onSelect(action) },
                    label = { Text(action.label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = ArcCyan
                    )
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    label: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onAction)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = ArcCyan, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = if (granted) "Granted" else "Needs permission",
                tint = if (granted) JarvisEmerald else HologramAmber,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
