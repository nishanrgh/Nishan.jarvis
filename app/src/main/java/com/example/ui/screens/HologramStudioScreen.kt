package com.example.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.HologramBuild
import com.example.data.model.ProductVariationItem
import com.example.data.model.UiState
import com.example.ui.components.Hologram3DCanvas
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HologramAmber
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.ObsidianDeep
import com.example.ui.viewmodel.HdRenderState
import com.example.ui.viewmodel.JarvisViewModel

@Composable
fun HologramStudioScreen(
    viewModel: JarvisViewModel,
    modifier: Modifier = Modifier
) {
    val activeHologram by viewModel.activeHologram.collectAsStateWithLifecycle()
    val selectedPartId by viewModel.selectedPartId.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGeneratingHologram.collectAsStateWithLifecycle()
    val isReplacing by viewModel.isReplacingPart.collectAsStateWithLifecycle()
    val hdState by viewModel.hdRenderState.collectAsStateWithLifecycle()
    val hologramsState by viewModel.hologramsState.collectAsStateWithLifecycle()
    val errorMsg by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isListening by viewModel.voiceEngine.isListening.collectAsStateWithLifecycle()
    val productSearchResult by viewModel.productSearchResult.collectAsStateWithLifecycle()
    val isSearchingProducts by viewModel.isSearchingProducts.collectAsStateWithLifecycle()
    val selectedVariation by viewModel.selectedVariation.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current

    var productQuery by remember { mutableStateOf("") }
    var customPartInput by remember { mutableStateOf("") }
    var explodeFactor by remember { mutableFloatStateOf(0.18f) }
    var autoRotate by remember { mutableStateOf(true) }
    var showHdView by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Product Input Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = productQuery,
                    onValueChange = { productQuery = it },
                    placeholder = { Text("Search product (e.g. iPhone 16, DJI Mini 4)") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ArcCyan,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (productQuery.isNotBlank()) {
                            viewModel.searchProductVariations(productQuery)
                            showHdView = false
                        }
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hologram_product_input")
                )

                Surface(
                    shape = CircleShape,
                    color = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("hologram_voice_button")
                ) {
                    IconButton(
                        onClick = {
                            if (isListening) {
                                viewModel.stopVoiceListening()
                            } else {
                                viewModel.startVoiceCaptureForField { spoken ->
                                    productQuery = spoken
                                    viewModel.searchProductVariations(spoken)
                                    showHdView = false
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (isListening) "Stop voice input" else "Speak product name to search",
                            tint = if (isListening) MaterialTheme.colorScheme.onError else ArcCyan
                        )
                    }
                }

                Button(
                    onClick = {
                        if (productQuery.isNotBlank()) {
                            viewModel.searchProductVariations(productQuery)
                            showHdView = false
                        }
                    },
                    enabled = productQuery.isNotBlank() && !isSearchingProducts && !isGenerating,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("build_hologram_button")
                ) {
                    if (isSearchingProducts || isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Search")
                    }
                }
            }

            // Preset Verified Product Search Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "iPhone 16",
                    "DJI Mini 4",
                    "Sony WH-1000XM5",
                    "PlayStation 5",
                    "Samsung Galaxy S25"
                ).forEach { sample ->
                    AssistChip(
                        onClick = {
                            productQuery = sample
                            viewModel.searchProductVariations(sample)
                            showHdView = false
                        },
                        label = { Text(sample, style = MaterialTheme.typography.bodySmall) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    )
                }
            }

            if (isSearchingProducts) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ArcCyan.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Public, contentDescription = null, tint = ArcCyan, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Searching verified product variations & official specs...",
                                style = MaterialTheme.typography.bodySmall,
                                color = ArcCyan
                            )
                        }
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape),
                            color = ArcCyan
                        )
                    }
                }
            }

            errorMsg?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Grounded Product Variations Strip & Verified Specifications Card
            productSearchResult?.let { searchRes ->
                if (searchRes.summary.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, ArcCyan.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Public, contentDescription = null, tint = ArcCyan, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "Grounded Product Results • ${searchRes.query}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ArcCyan
                                )
                            }
                            Text(
                                text = searchRes.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (searchRes.sources.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    searchRes.sources.forEach { src ->
                                        AssistChip(
                                            onClick = {
                                                try {
                                                    uriHandler.openUri(src.uri)
                                                } catch (_: Exception) {
                                                }
                                            },
                                            label = {
                                                Text(
                                                    src.domain.ifBlank { src.title },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (searchRes.variations.isNotEmpty()) {
                    Text(
                        text = "Verified Variations (Displayed Separately — Tap to Project 3D)",
                        style = MaterialTheme.typography.labelMedium,
                        color = ArcCyan
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        items(searchRes.variations, key = { it.id }) { variation ->
                            ProductVariationCard(
                                variation = variation,
                                isSelected = variation.id == selectedVariation?.id,
                                isBusy = isGenerating,
                                onSelectOnly = { viewModel.selectProductVariation(variation, projectImmediately = false) },
                                onProject3D = {
                                    showHdView = false
                                    viewModel.selectProductVariation(variation, projectImmediately = true)
                                },
                                onSpeakSpecs = {
                                    val specLine = variation.specs.take(4).joinToString(", ") { "${it.label}: ${it.value}" }
                                    viewModel.speakReplyNow("${variation.brand} ${variation.modelName}. ${variation.summary}. $specLine")
                                }
                            )
                        }
                    }
                }

                selectedVariation?.let { activeVar ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, JarvisEmerald.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${activeVar.brand} • ${activeVar.variantTag}".trim(' ', '•'),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JarvisEmerald
                                    )
                                    Text(
                                        text = activeVar.modelName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Button(
                                    onClick = {
                                        showHdView = false
                                        viewModel.selectProductVariation(activeVar, projectImmediately = true)
                                    },
                                    enabled = !isGenerating,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ArcCyan,
                                        contentColor = ObsidianDeep
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("project_selected_variation_button")
                                ) {
                                    Icon(Icons.Rounded.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Project 3D")
                                }
                            }
                            if (activeVar.summary.isNotBlank()) {
                                Text(
                                    text = activeVar.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (activeVar.specs.isNotEmpty()) {
                                activeVar.specs.forEach { spec ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainer)
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = spec.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArcCyan,
                                            modifier = Modifier.weight(0.42f)
                                        )
                                        Text(
                                            text = spec.value,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(0.58f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Interactive 3D Viewport Card
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF070C17)),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .border(1.dp, ArcCyan.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    val build = activeHologram
                    when {
                        isGenerating -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = ArcCyan)
                                Text(
                                    "Synthesizing 3D Hologram Schematic...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ArcCyan
                                )
                            }
                        }
                        build == null -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ViewInAr,
                                    contentDescription = null,
                                    tint = ArcCyan,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    "3D Hologram Projector Standby",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Name any product above or tap a preset. Drag to rotate in 3D, pinch to zoom, and tap any component to replace it.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        showHdView -> {
                            when (val hd = hdState) {
                                is HdRenderState.Loading -> {
                                    Column(
                                        modifier = Modifier.align(Alignment.Center),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CircularProgressIndicator(color = HologramAmber)
                                        Text(
                                            "Rendering studio 3D hologram (30-60s)...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HologramAmber
                                        )
                                    }
                                }
                                is HdRenderState.Ready -> {
                                    Image(
                                        bitmap = hd.bitmap.asImageBitmap(),
                                        contentDescription = "HD 3D Hologram Render of ${build.productName}",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                is HdRenderState.Error -> {
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = hd.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        OutlinedButton(onClick = { viewModel.generateHdHologramRender() }) {
                                            Text("Retry HD Render")
                                        }
                                    }
                                }
                                HdRenderState.Idle -> Unit
                            }
                        }
                        else -> {
                            Hologram3DCanvas(
                                parts = build.parts,
                                selectedPartId = selectedPartId,
                                explodeFactor = explodeFactor,
                                autoRotate = autoRotate,
                                onPartTapped = { partId -> viewModel.selectPart(partId) }
                            )
                        }
                    }

                    // Overlay Top-Left Title Badge + Top-Right Mode Switch
                    if (build != null && !isGenerating) {
                        Surface(
                            color = ObsidianDeep.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                                .border(1.dp, ArcCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(
                                    text = build.productName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ArcCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${build.parts.size} modules • ${build.modificationCount} swaps",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                color = if (!showHdView) ArcCyan else ObsidianDeep.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showHdView = false }
                            ) {
                                Text(
                                    "3D Mesh",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (!showHdView) ObsidianDeep else ArcCyan,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            Surface(
                                color = if (showHdView) HologramAmber else ObsidianDeep.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showHdView = true
                                        if (hdState is HdRenderState.Idle) {
                                            viewModel.generateHdHologramRender()
                                        }
                                    }
                            ) {
                                Text(
                                    "AI HD 3D",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (showHdView) ObsidianDeep else HologramAmber,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 3D Manipulation Controls + Part Replacement Studio
            activeHologram?.let { build ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilterChip(
                        selected = autoRotate,
                        onClick = { autoRotate = !autoRotate },
                        label = { Text("Auto-Spin", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = ArcCyan
                        )
                    )
                    Text("Explode", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(
                        value = explodeFactor,
                        onValueChange = { explodeFactor = it },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = ArcCyan,
                            activeTrackColor = ArcCyan
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }

                // Selectable Parts Strip
                Text(
                    text = "Modular Components (Tap 3D part or chip to replace)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(build.parts, key = { it.id }) { part ->
                        val selected = part.id == selectedPartId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            modifier = Modifier
                                .border(
                                    1.dp,
                                    if (selected) HologramAmber else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(14.dp)
                                )
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { viewModel.selectPart(part.id) }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(
                                    text = part.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) HologramAmber else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${part.shape.name} • ${part.material.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Active Part Inspector & Replacement Engine
                val selectedPart = build.parts.firstOrNull { it.id == selectedPartId } ?: build.parts.firstOrNull()
                selectedPart?.let { part ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, HologramAmber.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = part.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = HologramAmber
                                    )
                                    Text(
                                        text = part.role,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    part.replacedFrom?.let { prev ->
                                        Text(
                                            text = "Swapped from: $prev",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArcCyan
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        viewModel.speakReplyNow("${part.name}. ${part.role}")
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("hologram_speak_part_button")
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = "Speak component details",
                                        tint = HologramAmber
                                    )
                                }
                                Icon(Icons.Rounded.Build, contentDescription = null, tint = HologramAmber)
                            }

                            if (part.replacementOptions.isNotEmpty()) {
                                Text(
                                    "1-Tap Upgrade / Swap Options:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    part.replacementOptions.forEach { option ->
                                        AssistChip(
                                            onClick = {
                                                if (!isReplacing) viewModel.replacePart(part, option)
                                            },
                                            label = { Text(option, style = MaterialTheme.typography.bodySmall) },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.SwapHoriz,
                                                    contentDescription = null,
                                                    tint = HologramAmber,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                                            )
                                        )
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = customPartInput,
                                    onValueChange = { customPartInput = it },
                                    placeholder = { Text("Replace with any custom part...") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("replace_part_input")
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("replace_part_voice_button")
                                ) {
                                    IconButton(
                                        onClick = {
                                            if (isListening) {
                                                viewModel.stopVoiceListening()
                                            } else {
                                                viewModel.startVoiceCaptureForField { spoken ->
                                                    viewModel.replacePart(part, spoken)
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                            contentDescription = if (isListening) "Stop voice input" else "Speak replacement part",
                                            tint = if (isListening) MaterialTheme.colorScheme.onError else HologramAmber
                                        )
                                    }
                                }
                                Button(
                                    onClick = {
                                        if (customPartInput.isNotBlank()) {
                                            viewModel.replacePart(part, customPartInput)
                                            customPartInput = ""
                                        }
                                    },
                                    enabled = customPartInput.isNotBlank() && !isReplacing,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = HologramAmber,
                                        contentColor = ObsidianDeep
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .height(52.dp)
                                        .testTag("replace_part_button")
                                ) {
                                    if (isReplacing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = ObsidianDeep,
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Swap")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Saved Hologram Library
            val savedBuilds = (hologramsState as? UiState.Success)?.data ?: emptyList()
            if (savedBuilds.isNotEmpty()) {
                Text(
                    "Saved 3D Hologram Builds",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(savedBuilds, key = { it.id }) { item ->
                        SavedHologramCard(
                            build = item,
                            isActive = item.id == activeHologram?.id,
                            onSelect = {
                                viewModel.selectHologramBuild(item)
                                showHdView = false
                            },
                            onDelete = { viewModel.deleteHologram(item.id) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SavedHologramCard(
    build: HologramBuild,
    isActive: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .width(210.dp)
            .border(
                1.dp,
                if (isActive) ArcCyan else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(14.dp)
            )
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onSelect)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = build.productName,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${build.parts.size} parts • ${build.modificationCount} swaps",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete ${build.productName}",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ProductVariationCard(
    variation: ProductVariationItem,
    isSelected: Boolean,
    isBusy: Boolean,
    onSelectOnly: () -> Unit,
    onProject3D: () -> Unit,
    onSpeakSpecs: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .width(248.dp)
            .border(
                1.2.dp,
                if (isSelected) ArcCyan else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(16.dp)
            )
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onSelectOnly)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${variation.brand} • ${variation.variantTag}".trim(' ', '•'),
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisEmerald,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onSpeakSpecs,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Speak ${variation.modelName} specs",
                        tint = ArcCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = variation.modelName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = variation.summary.ifBlank { "${variation.specs.size} verified specs available" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            OutlinedButton(
                onClick = onProject3D,
                enabled = !isBusy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Project 3D", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
