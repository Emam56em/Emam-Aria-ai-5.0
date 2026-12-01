package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val AriaDarkColorScheme = darkColorScheme(
    primary = AuroraCyan,
    onPrimary = TextOnAccent,
    primaryContainer = AuroraCyanContainer,
    onPrimaryContainer = TextPrimary,
    secondary = AuroraIndigo,
    onSecondary = TextOnAccent,
    secondaryContainer = AuroraIndigoContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = AuroraEmerald,
    onTertiary = TextOnAccent,
    tertiaryContainer = AuroraEmeraldContainer,
    onTertiaryContainer = TextPrimary,
    error = AuroraCoral,
    onError = Color.White,
    errorContainer = AuroraCoralContainer,
    onErrorContainer = TextPrimary,
    background = ObsidianVoid,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianElevated,
    surfaceContainerHigh = ObsidianCardHigh,
    outline = ObsidianBorder,
    outlineVariant = ObsidianBorder.copy(alpha = 0.55f)
)

private val AriaLightColorScheme = lightColorScheme(
    primary = DeepCyan,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = InkPrimary,
    secondary = DeepIndigo,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = InkPrimary,
    tertiary = DeepEmerald,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1FAE5),
    onTertiaryContainer = InkPrimary,
    error = DeepCoral,
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = InkPrimary,
    background = MistBackground,
    onBackground = InkPrimary,
    surface = MistSurface,
    onSurface = InkPrimary,
    surfaceVariant = MistElevated,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLow = MistSurface,
    surfaceContainer = MistElevated,
    surfaceContainerHigh = Color(0xFFDDE6F2),
    outline = MistBorder,
    outlineVariant = MistBorder.copy(alpha = 0.6f)
)

val AriaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun AriaAITheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AriaDarkColorScheme else AriaLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AriaTypography,
        shapes = AriaShapes,
        content = content
    )
}
