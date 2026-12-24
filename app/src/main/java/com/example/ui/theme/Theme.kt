package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

private val SecurityDarkColorScheme = darkColorScheme(
    primary = TacticalCyan,
    onPrimary = OnCyan,
    primaryContainer = TacticalCyanContainer,
    onPrimaryContainer = TacticalCyan,
    secondary = RadarEmerald,
    onSecondary = Color(0xFF022117),
    secondaryContainer = RadarEmeraldContainer,
    onSecondaryContainer = RadarEmerald,
    tertiary = SovereignAmber,
    onTertiary = OnAmber,
    tertiaryContainer = SovereignAmberContainer,
    onTertiaryContainer = SovereignAmberBright,
    error = TacticalCrimson,
    onError = Color.White,
    errorContainer = TacticalCrimsonContainer,
    onErrorContainer = Color(0xFFFCA5A5),
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateElevated,
    surfaceContainerHigh = SlateHigh,
    surfaceContainerHighest = Color(0xFF23354F),
    outline = SlateBorder,
    outlineVariant = Color(0xFF1A283D),
)

@Composable
fun LocalMonitorTheme(
    content: @Composable () -> Unit,
) {
    // Enforce Arabic RTL direction globally across the entire app
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = SecurityDarkColorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
