package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.BuiltProject
import com.example.data.model.BuiltProjectKind
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HologramAmber
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianDeep
import com.example.ui.viewmodel.JarvisViewModel

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ForgeStudioScreen(
    viewModel: JarvisViewModel,
    modifier: Modifier = Modifier
) {
    val projects by viewModel.builtProjects.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val isBuilding by viewModel.isBuildingProject.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isListening by viewModel.voiceEngine.isListening.collectAsStateWithLifecycle()

    var showSourceCode by remember { mutableStateOf(false) }
    var promptText by remember { mutableStateOf("") }
    var copiedCode by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    BackHandler {
        viewModel.closeForgeStudio()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top Forge Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { viewModel.closeForgeStudio() },
                    modifier = Modifier.testTag("forge_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Jarvis Core",
                        tint = ArcCyan
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeProject?.title ?: "Jarvis Game & App Forge",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = activeProject?.instructions?.ifBlank { activeProject?.description }
                            ?: "Ask Jarvis to build any playable game or interactive mini-app.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (activeProject != null) {
                    val currentProj = activeProject!!
                    IconButton(
                        onClick = {
                            viewModel.speakReplyNow(
                                "${currentProj.title}. ${currentProj.instructions.ifBlank { currentProj.description }}"
                            )
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("forge_speak_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Speak app or game overview",
                            tint = ArcCyan
                        )
                    }
                    OutlinedButton(
                        onClick = { showSourceCode = !showSourceCode },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("toggle_forge_code_button")
                    ) {
                        Icon(
                            imageVector = if (showSourceCode) Icons.Rounded.PlayArrow else Icons.Rounded.Code,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (showSourceCode) "Play" else "Code")
                    }
                }
            }

            // Saved Games & Apps Carousel
            if (projects.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    projects.forEach { proj ->
                        val selected = activeProject?.id == proj.id
                        AssistChip(
                            onClick = { viewModel.selectBuiltProject(proj) },
                            label = {
                                Text(
                                    text = proj.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (proj.kind == BuiltProjectKind.GAME) {
                                        Icons.Rounded.SportsEsports
                                    } else {
                                        Icons.Rounded.Apps
                                    },
                                    contentDescription = null,
                                    tint = if (selected) ArcCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            trailingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete ${proj.title}",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clickable { viewModel.deleteBuiltProject(proj.id) }
                                    )
                                }
                            } else {
                                null
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                }
                            ),
                            border = AssistChipDefaults.assistChipBorder(
                                enabled = true,
                                borderColor = if (selected) ArcCyan else MaterialTheme.colorScheme.outlineVariant
                            )
                        )
                    }
                }
            }

            errorMessage?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Main Stage: Live Interactive WebView OR Source Code Viewer
            Surface(
                color = ObsidianDeep,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .border(1.dp, ArcCyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp))
            ) {
                val proj = activeProject
                when {
                    isBuilding -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                CircularProgressIndicator(color = ArcCyan)
                                Text(
                                    text = "Jarvis is coding your game / app...",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ArcCyan
                                )
                                Text(
                                    text = "Building responsive UI, logic, and touch controls.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    proj == null -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(20.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoFixHigh,
                                    contentDescription = null,
                                    tint = ArcCyan,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = "Create Playable Games & Apps",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ArcCyan
                                )
                                Text(
                                    text = "Tell Jarvis what game or app to code below and run it right here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { viewModel.buildOrUpgradeProject("Create a neon Space Shooter arcade game") },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = ArcCyan,
                                            contentColor = ObsidianDeep
                                        )
                                    ) {
                                        Text("Space Game")
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.buildOrUpgradeProject("Create an Expense & Budget Tracker mini app") }
                                    ) {
                                        Text("Expense App")
                                    }
                                }
                            }
                        }
                    }
                    showSourceCode -> {
                        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "HTML5 / CSS / JS SOURCE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArcCyan
                                )
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(proj.htmlCode))
                                        copiedCode = true
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy source code",
                                        tint = if (copiedCode) JarvisEmerald else ArcCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (copiedCode) "Copied" else "Copy Code")
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = proj.htmlCode,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                    else -> {
                        val htmlPayload = proj.htmlCode
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean = true
                                    }
                                }
                            },
                            update = { webView ->
                                val tag = webView.tag as? String
                                val signature = "${proj.id}_${proj.createdAtMs}"
                                if (tag != signature) {
                                    webView.tag = signature
                                    webView.loadDataWithBaseURL(
                                        "https://jarvis.local/",
                                        htmlPayload,
                                        "text/html",
                                        "UTF-8",
                                        null
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("forge_webview")
                        )
                    }
                }
            }

            // Create / Modify Prompt Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    placeholder = {
                        Text(
                            if (activeProject != null) {
                                "Upgrade ${activeProject?.title} or build a new game/app..."
                            } else {
                                "Ask Jarvis to create a game or app..."
                            }
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (promptText.isNotBlank() && !isBuilding) {
                            val req = promptText.trim()
                            promptText = ""
                            val modify = activeProject != null &&
                                (req.contains("add", true) ||
                                    req.contains("change", true) ||
                                    req.contains("upgrade", true) ||
                                    req.contains("fix", true) ||
                                    req.contains("make it", true) ||
                                    req.contains("color", true))
                            viewModel.buildOrUpgradeProject(req, modifyExisting = modify)
                        }
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("forge_prompt_input")
                )

                Surface(
                    shape = CircleShape,
                    color = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("forge_voice_button")
                ) {
                    IconButton(
                        onClick = {
                            if (isListening) {
                                viewModel.stopVoiceListening()
                            } else {
                                viewModel.startVoiceCaptureForField { spoken ->
                                    val modify = activeProject != null &&
                                        (spoken.contains("add", true) ||
                                            spoken.contains("change", true) ||
                                            spoken.contains("upgrade", true) ||
                                            spoken.contains("fix", true) ||
                                            spoken.contains("make it", true) ||
                                            spoken.contains("color", true))
                                    viewModel.buildOrUpgradeProject(spoken, modifyExisting = modify)
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (isListening) "Stop voice input" else "Speak game or app idea",
                            tint = if (isListening) MaterialTheme.colorScheme.onError else ArcCyan
                        )
                    }
                }

                Button(
                    onClick = {
                        if (promptText.isNotBlank() && !isBuilding) {
                            val req = promptText.trim()
                            promptText = ""
                            val modify = activeProject != null &&
                                (req.contains("add", true) ||
                                    req.contains("change", true) ||
                                    req.contains("upgrade", true) ||
                                    req.contains("fix", true) ||
                                    req.contains("make it", true) ||
                                    req.contains("color", true))
                            viewModel.buildOrUpgradeProject(req, modifyExisting = modify)
                        }
                    },
                    enabled = !isBuilding,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HologramAmber,
                        contentColor = ObsidianDeep
                    ),
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("forge_build_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Build or Upgrade")
                }
            }
        }
    }
}
