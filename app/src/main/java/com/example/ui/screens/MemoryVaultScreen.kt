package com.example.ui.screens

import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.FactCategory
import com.example.data.model.MemoryFact
import com.example.data.model.MemorySpeaker
import com.example.data.model.MemoryTurn
import com.example.data.model.UiState
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HologramAmber
import com.example.ui.theme.NeuralCobalt
import com.example.ui.viewmodel.JarvisViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class MemoryFilter {
    ALL,
    USER_WORDS,
    PINNED_FACTS
}

@Composable
fun MemoryVaultScreen(
    viewModel: JarvisViewModel,
    modifier: Modifier = Modifier
) {
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val factsState by viewModel.factsState.collectAsStateWithLifecycle()
    val isListening by viewModel.voiceEngine.isListening.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(MemoryFilter.ALL) }
    var showPinDialog by remember { mutableStateOf(false) }
    var newFactText by remember { mutableStateOf("") }

    val formatter = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 700.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Neural Memory Vault",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Every spoken word & distilled fact saved privately on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("memory_voice_button")
                    ) {
                        IconButton(
                            onClick = {
                                if (isListening) {
                                    viewModel.stopVoiceListening()
                                } else {
                                    viewModel.startVoiceCaptureForField { spoken ->
                                        viewModel.submitCommand(spoken, fromVoice = true)
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = if (isListening) "Stop voice input" else "Ask or tell Jarvis to remember",
                                tint = if (isListening) MaterialTheme.colorScheme.onError else ArcCyan
                            )
                        }
                    }
                    Button(
                        onClick = { showPinDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("pin_fact_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pin")
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search every word you've ever said...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("memory_search_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = filter == MemoryFilter.ALL,
                    onClick = { filter = MemoryFilter.ALL },
                    label = { Text("All Transcripts") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = ArcCyan
                    )
                )
                FilterChip(
                    selected = filter == MemoryFilter.USER_WORDS,
                    onClick = { filter = MemoryFilter.USER_WORDS },
                    label = { Text("Your Words") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = ArcCyan
                    )
                )
                FilterChip(
                    selected = filter == MemoryFilter.PINNED_FACTS,
                    onClick = { filter = MemoryFilter.PINNED_FACTS },
                    label = { Text("Pinned Facts") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        selectedLabelColor = HologramAmber
                    )
                )
            }

            val facts = (factsState as? UiState.Success)?.data ?: emptyList()
            val memories = (memoriesState as? UiState.Success)?.data ?: emptyList()

            val filteredFacts = facts.filter {
                searchQuery.isBlank() || it.fact.contains(searchQuery, ignoreCase = true)
            }
            val filteredMemories = memories.filter { turn ->
                val matchesSearch = searchQuery.isBlank() ||
                    turn.text.contains(searchQuery, ignoreCase = true) ||
                    (turn.contextApp?.contains(searchQuery, ignoreCase = true) == true)
                val matchesFilter = when (filter) {
                    MemoryFilter.ALL -> true
                    MemoryFilter.USER_WORDS -> turn.speaker == MemorySpeaker.USER.name
                    MemoryFilter.PINNED_FACTS -> false
                }
                matchesSearch && matchesFilter
            }

            if (memoriesState is UiState.Error) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp)) {
                    Text(
                        text = (memoriesState as UiState.Error).message,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (filter == MemoryFilter.PINNED_FACTS || (filter == MemoryFilter.ALL && filteredFacts.isNotEmpty())) {
                    item {
                        Text(
                            text = "Pinned Core Memories (${filteredFacts.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = HologramAmber
                        )
                    }
                    items(filteredFacts, key = { "fact_${it.id}" }) { fact ->
                        FactItemCard(
                            fact = fact,
                            onSpeak = { viewModel.speakReplyNow(fact.fact) },
                            onDelete = { viewModel.deleteFact(fact.id) }
                        )
                    }
                }

                if (filter != MemoryFilter.PINNED_FACTS) {
                    item {
                        Text(
                            text = "Verbatim Word Log (${filteredMemories.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = ArcCyan,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    if (filteredMemories.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No matching memory entries yet.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(filteredMemories, key = { "mem_${it.id}" }) { turn ->
                            MemoryLogCard(
                                turn = turn,
                                formatter = formatter,
                                onSpeak = { viewModel.speakReplyNow(turn.text) },
                                onDelete = { viewModel.deleteMemoryTurn(turn.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Pin Permanent Memory") },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = newFactText,
                        onValueChange = { newFactText = it },
                        placeholder = { Text("Speak or type something to remember...") },
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            viewModel.startVoiceCaptureForField { spoken ->
                                newFactText = spoken
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = "Dictate fact", tint = ArcCyan)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newFactText.isNotBlank()) {
                            viewModel.pinManualFact(newFactText, FactCategory.GENERAL)
                            newFactText = ""
                            showPinDialog = false
                        }
                    }
                ) {
                    Text("Save Memory")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun FactItemCard(
    fact: MemoryFact,
    onSpeak: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, HologramAmber.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = HologramAmber, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(fact.category, style = MaterialTheme.typography.labelSmall, color = HologramAmber)
                Text(fact.fact, style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = onSpeak, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Speak fact aloud", tint = ArcCyan, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete fact", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun MemoryLogCard(
    turn: MemoryTurn,
    formatter: SimpleDateFormat,
    onSpeak: () -> Unit,
    onDelete: () -> Unit
) {
    val isUser = turn.speaker == MemorySpeaker.USER.name
    val dateLabel = formatter.format(Date(turn.createdAtMs))

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isUser) "YOU" else "JARVIS",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) NeuralCobalt else ArcCyan
                    )
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!turn.contextApp.isNullOrBlank()) {
                        Text(
                            text = turn.contextApp,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(turn.text, style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = onSpeak, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Speak memory aloud",
                    modifier = Modifier.size(18.dp),
                    tint = ArcCyan
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete memory turn",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
