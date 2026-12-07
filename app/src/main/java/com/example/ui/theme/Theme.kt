package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JarvisColorScheme = darkColorScheme(
    primary = ArcCyan,
    onPrimary = OnArcCyan,
    primaryContainer = ArcCyanContainer,
    onPrimaryContainer = ArcCyan,
    secondary = NeuralCobalt,
    onSecondary = HudTextPrimary,
    secondaryContainer = NeuralCobaltContainer,
    onSecondaryContainer = HudTextPrimary,
    tertiary = HologramAmber,
    onTertiary = ObsidianDeep,
    tertiaryContainer = HologramAmberContainer,
    onTertiaryContainer = HologramAmber,
    background = ObsidianDeep,
    onBackground = HudTextPrimary,
    surface = ObsidianSurface,
    onSurface = HudTextPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = HudTextSecondary,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianElevated,
    surfaceContainerHigh = ObsidianHighest,
    outline = HudOutline,
    outlineVariant = HudOutlineSubtle,
    error = JarvisCrimson,
    onError = HudTextPrimary,
    errorContainer = JarvisCrimsonContainer,
    onErrorContainer = JarvisCrimson
)

val JarvisShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun JarvisTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = JarvisColorScheme,
        typography = JarvisTypography,
        shapes = JarvisShapes,
        content = content
    )
}
