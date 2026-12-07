package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HologramAmber
import com.example.ui.theme.NeuralCobalt
import com.example.ui.theme.ObsidianDeep
import kotlin.math.sin

@Composable
fun JarvisHudBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianDeep)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_jarvis_hud_bg_1796546870707),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.22f,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ObsidianDeep.copy(alpha = 0.72f),
                            ObsidianDeep.copy(alpha = 0.45f),
                            ObsidianDeep.copy(alpha = 0.92f)
                        )
                    )
                )
        )
        content()
    }
}

@Composable
fun JarvisArcOrb(
    isListening: Boolean,
    isSpeaking: Boolean,
    isThinking: Boolean,
    micAmplitude: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isMuted: Boolean = false,
    size: Dp = 176.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orb_transition")
    val slowRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 11000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rot_slow"
    )
    val fastRotation by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isThinking) 2400 else 6500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rot_fast"
    )
    val breath by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.28318f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_breath"
    )

    val animatedAmp by animateFloatAsState(
        targetValue = when {
            isListening -> 0.25f + micAmplitude * 0.75f
            isSpeaking -> 0.45f + 0.35f * ((sin(breath * 2.5f) + 1f) * 0.5f)
            isThinking -> 0.35f
            else -> 0.08f
        },
        animationSpec = spring(stiffness = 400f),
        label = "amp_spring"
    )

    val primaryGlow = when {
        isListening -> ArcCyan
        isThinking -> HologramAmber
        isSpeaking -> NeuralCobalt
        isMuted -> Color(0xFF64748B)
        else -> ArcCyan
    }

    val cdText = when {
        isListening -> "Stop listening to voice command"
        isSpeaking -> "Jarvis is speaking, tap to interrupt and listen"
        isThinking -> "Jarvis is processing"
        isMuted -> "Jarvis voice muted, tap to talk"
        else -> "Activate Jarvis voice assistant"
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .testTag("jarvis_voice_orb")
            .semantics { contentDescription = cdText }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true, color = ArcCyan),
                role = Role.Button,
                onClick = onClick
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val baseR = this.size.minDimension * 0.44f

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = 0.26f + animatedAmp * 0.22f),
                        primaryGlow.copy(alpha = 0.05f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = baseR * (1.12f + animatedAmp * 0.14f)
                ),
                radius = baseR * (1.12f + animatedAmp * 0.14f),
                center = Offset(cx, cy)
            )

            // Outer segmented telemetry ring
            rotate(degrees = slowRotation, pivot = Offset(cx, cy)) {
                val ringR = baseR * (0.86f + animatedAmp * 0.08f)
                val arcRectSize = Size(ringR * 2f, ringR * 2f)
                val topLeft = Offset(cx - ringR, cy - ringR)
                for (i in 0 until 4) {
                    drawArc(
                        color = primaryGlow.copy(alpha = 0.72f),
                        startAngle = i * 90f + 10f,
                        sweepAngle = 56f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcRectSize,
                        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            // Inner counter-rotating ring
            rotate(degrees = fastRotation, pivot = Offset(cx, cy)) {
                val innerR = baseR * (0.68f + animatedAmp * 0.05f)
                val arcRectSize = Size(innerR * 2f, innerR * 2f)
                val topLeft = Offset(cx - innerR, cy - innerR)
                for (i in 0 until 3) {
                    drawArc(
                        color = NeuralCobalt.copy(alpha = 0.85f),
                        startAngle = i * 120f + 16f,
                        sweepAngle = 78f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcRectSize,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            // Core glass sphere
            val coreR = baseR * (0.48f + animatedAmp * 0.06f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = 0.45f),
                        Color(0xFF0A1931),
                        Color(0xFF060B16)
                    ),
                    center = Offset(cx, cy),
                    radius = coreR
                ),
                radius = coreR,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = primaryGlow.copy(alpha = 0.9f),
                radius = coreR,
                center = Offset(cx, cy),
                style = Stroke(width = 1.8.dp.toPx())
            )
        }

        Icon(
            imageVector = when {
                isSpeaking || isListening -> Icons.Rounded.GraphicEq
                isThinking -> Icons.Rounded.Memory
                isMuted -> Icons.AutoMirrored.Rounded.VolumeOff
                else -> Icons.Rounded.Mic
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(34.dp)
        )
    }
}
