package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.device.DeviceControlManager
import com.example.data.repository.JarvisAiRepository
import com.example.data.repository.MemoryRepository
import com.example.data.voice.JarvisVoiceEngine
import com.example.service.JarvisBackgroundService
import com.example.service.JarvisRuntimeBus
import com.example.service.OverlayGestureEvent
import com.example.ui.components.JarvisHudBackground
import com.example.ui.screens.ControlHubScreen
import com.example.ui.screens.CoreHubScreen
import com.example.ui.screens.HologramStudioScreen
import com.example.ui.screens.MemoryVaultScreen
import com.example.ui.screens.ScreenVisionScreen
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.JarvisTheme
import com.example.ui.viewmodel.JarvisTab
import com.example.ui.viewmodel.JarvisViewModel
import com.example.util.configureAppCheck

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)
        handleIncomingGestureIntent(intent)

        enableEdgeToEdge()
        setContent {
            JarvisTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    JarvisRootApp()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingGestureIntent(intent)
    }

    private fun handleIncomingGestureIntent(intent: Intent?) {
        when (intent?.getStringExtra(JarvisBackgroundService.EXTRA_GESTURE_EVENT)) {
            OverlayGestureEvent.WakeVoice::class.simpleName ->
                JarvisRuntimeBus.emitGestureEvent(OverlayGestureEvent.WakeVoice)
            OverlayGestureEvent.StartChatGptVoice::class.simpleName ->
                JarvisRuntimeBus.emitGestureEvent(OverlayGestureEvent.StartChatGptVoice)
            OverlayGestureEvent.FunnySuggestions::class.simpleName ->
                JarvisRuntimeBus.emitGestureEvent(OverlayGestureEvent.FunnySuggestions)
            OverlayGestureEvent.ScanCurrentScreen::class.simpleName ->
                JarvisRuntimeBus.emitGestureEvent(OverlayGestureEvent.ScanCurrentScreen)
            OverlayGestureEvent.OpenMainHud::class.simpleName ->
                JarvisRuntimeBus.emitGestureEvent(OverlayGestureEvent.OpenMainHud)
            OverlayGestureEvent.OpenMessaging::class.simpleName ->
                JarvisRuntimeBus.emitGestureEvent(OverlayGestureEvent.OpenMessaging)
            OverlayGestureEvent.ToggleMute::class.simpleName ->
                JarvisRuntimeBus.emitGestureEvent(OverlayGestureEvent.ToggleMute)
            OverlayGestureEvent.ExecuteSuggestion::class.simpleName -> {
                val suggestion = intent?.getStringExtra(JarvisBackgroundService.EXTRA_SUGGESTION_TEXT)
                    ?.trim().orEmpty()
                if (suggestion.isNotEmpty()) {
                    JarvisRuntimeBus.emitGestureEvent(OverlayGestureEvent.ExecuteSuggestion(suggestion))
                }
            }
        }
    }
}

@Composable
private fun JarvisRootApp() {
    JarvisShell(currentUserId = "local")
}

private data class NavDestination(
    val tab: JarvisTab,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

@Composable
private fun JarvisShell(currentUserId: String) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val deviceManager = remember(context) { DeviceControlManager(context.applicationContext) }

    val viewModel: JarvisViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                JarvisViewModel(
                    currentUserId = currentUserId,
                    memoryRepository = MemoryRepository(app),
                    aiRepository = JarvisAiRepository(),
                    deviceManager = DeviceControlManager(app),
                    voiceEngine = JarvisVoiceEngine(app),
                    appContext = app
                )
            }
        }
    )

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val showForgeStudio by viewModel.showForgeStudio.collectAsStateWithLifecycle()
    val isBackgroundActive by viewModel.isBackgroundActive.collectAsStateWithLifecycle()
    var showOverlayPromptDialog by remember { mutableStateOf(false) }

    // Sync foreground/background state ONLY when Jarvis is actively running; never auto-appear when inactive
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    JarvisRuntimeBus.setAppInForeground(true)
                    if (JarvisRuntimeBus.isBackgroundServiceRunning.value &&
                        !JarvisRuntimeBus.userPausedBackground.value
                    ) {
                        JarvisBackgroundService.syncVisibility(context)
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.refreshPermissionsAndContacts()
                    if (JarvisRuntimeBus.isBackgroundServiceRunning.value &&
                        !JarvisRuntimeBus.userPausedBackground.value
                    ) {
                        JarvisBackgroundService.syncVisibility(context)
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    JarvisRuntimeBus.setAppInForeground(false)
                    if (JarvisRuntimeBus.isBackgroundServiceRunning.value &&
                        !JarvisRuntimeBus.userPausedBackground.value
                    ) {
                        JarvisBackgroundService.syncVisibility(context)
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val runtimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissionsAndContacts()
    }

    val micOnlyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissionsAndContacts()
        if (granted) {
            viewModel.onMicPermissionGranted()
        } else {
            viewModel.onMicPermissionDenied()
        }
    }

    val contactsCallLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.READ_CONTACTS] == true ||
            results[Manifest.permission.CALL_PHONE] == true
        viewModel.onContactsCallPermissionResult(granted)
    }

    val incomingCallPermsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.values.any { it }
        viewModel.onIncomingCallPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        viewModel.requestMicPermissionSignal.collect {
            micOnlyLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.requestContactCallPermissionSignal.collect {
            contactsCallLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.CALL_PHONE
                )
            )
        }
    }

    LaunchedEffect(Unit) {
        viewModel.requestCallAnswerPermissionSignal.collect {
            val perms = buildList {
                add(Manifest.permission.READ_PHONE_STATE)
                add(Manifest.permission.READ_CALL_LOG)
                add(Manifest.permission.READ_CONTACTS)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    add(Manifest.permission.ANSWER_PHONE_CALLS)
                }
            }.toTypedArray()
            incomingCallPermsLauncher.launch(perms)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.requestOverlayPromptSignal.collect {
            showOverlayPromptDialog = true
        }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svcIntent = Intent(context, JarvisBackgroundService::class.java).apply {
                action = JarvisBackgroundService.ACTION_ATTACH_PROJECTION
                putExtra(JarvisBackgroundService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(JarvisBackgroundService.EXTRA_RESULT_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svcIntent)
            } else {
                context.startService(svcIntent)
            }
        }
        viewModel.refreshPermissionsAndContacts()
    }

    val requestCorePermissions: () -> Unit = {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.CALL_PHONE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        runtimePermissionsLauncher.launch(perms)
    }

    val requestScreenCapture: () -> Unit = {
        val mgr = context.getSystemService(MediaProjectionManager::class.java)
        mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    // Ensure hardware Back from secondary tabs returns to Core HUD cleanly
    BackHandler(enabled = selectedTab != JarvisTab.CORE) {
        viewModel.selectTab(JarvisTab.CORE)
    }

    // ONLY when Jarvis is activated, pressing Back pops out the Side Edge Gesture
    BackHandler(enabled = selectedTab == JarvisTab.CORE && !showForgeStudio && isBackgroundActive) {
        if (Settings.canDrawOverlays(context)) {
            JarvisBackgroundService.showOnBack(context)
            (context as? Activity)?.moveTaskToBack(true)
        } else {
            showOverlayPromptDialog = true
        }
    }

    val destinations = remember {
        listOf(
            NavDestination(JarvisTab.CORE, "Jarvis", Icons.Rounded.GraphicEq, "nav_core"),
            NavDestination(JarvisTab.HOLOGRAM, "3D Holo", Icons.Rounded.ViewInAr, "nav_hologram"),
            NavDestination(JarvisTab.SCREEN, "Vision", Icons.Rounded.RemoveRedEye, "nav_screen"),
            NavDestination(JarvisTab.MEMORY, "Memory", Icons.Rounded.Bookmark, "nav_memory"),
            NavDestination(JarvisTab.CONTROL, "Control", Icons.Rounded.Tune, "nav_control")
        )
    }

    JarvisHudBackground {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 660.dp

            Scaffold(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                        ) {
                            destinations.forEach { dest ->
                                NavigationBarItem(
                                    selected = selectedTab == dest.tab,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = ArcCyan,
                                        selectedTextColor = ArcCyan,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        ) {
                            destinations.forEach { dest ->
                                NavigationRailItem(
                                    selected = selectedTab == dest.tab,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }

                    when (selectedTab) {
                        JarvisTab.CORE -> CoreHubScreen(viewModel = viewModel)
                        JarvisTab.HOLOGRAM -> HologramStudioScreen(viewModel = viewModel)
                        JarvisTab.SCREEN -> ScreenVisionScreen(
                            viewModel = viewModel,
                            onRequestScreenCapture = requestScreenCapture,
                            onOpenAccessibilitySettings = { deviceManager.openAccessibilitySettings() }
                        )
                        JarvisTab.MEMORY -> MemoryVaultScreen(viewModel = viewModel)
                        JarvisTab.CONTROL -> ControlHubScreen(
                            viewModel = viewModel,
                            onRequestRuntimePermissions = requestCorePermissions,
                            onOpenOverlaySettings = { deviceManager.openOverlayPermissionSettings() },
                            onOpenAccessibilitySettings = { deviceManager.openAccessibilitySettings() }
                        )
                    }
                }
            }
        }
    }

    if (showOverlayPromptDialog) {
        AlertDialog(
            onDismissRequest = { showOverlayPromptDialog = false },
            title = { Text("Enable Side Gesture Overlay?") },
            text = {
                Text(
                    "Allow 'Display over other apps' so the Jarvis gesture appears on the side of your screen whenever Jarvis is active and you press Back or open YouTube."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showOverlayPromptDialog = false
                        deviceManager.openOverlayPermissionSettings()
                    }
                ) {
                    Text("Allow Side Gesture")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showOverlayPromptDialog = false
                    }
                ) {
                    Text("Not Now")
                }
            }
        )
    }
}
