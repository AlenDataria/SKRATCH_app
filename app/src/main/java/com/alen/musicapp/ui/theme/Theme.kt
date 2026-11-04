package com.alen.musicapp.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Always dark, whatever the phone's setting; the orange is the only accent.
// Text and icons on the orange are black, which reads better on it than white.
private val ColorScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Ink,
    primaryContainer = Accent,
    onPrimaryContainer = Ink,
    secondary = Accent,
    onSecondary = Ink,
    secondaryContainer = Color(0xFF3D1A04), // selected songs: a dark orange
    onSecondaryContainer = Color.White,
    tertiary = Accent,
    background = Black,
    onBackground = Paper,
    surface = Black,
    onSurface = Paper,
    surfaceVariant = Color(0xFF1C1C1C),
    onSurfaceVariant = Color(0xFFA8A8A8),
    surfaceContainer = Color(0xFF151515),
    surfaceContainerHigh = Color(0xFF1C1C1C),
    surfaceContainerHighest = Color(0xFF242424),
    outline = Color(0xFF5A5A5A),
    outlineVariant = Color(0xFF2E2E2E),
    error = Color(0xFFE3142A), // a true red, e.g. the playlist's trash can
)

@Composable
fun Music_appTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ColorScheme, typography = Typography, content = content)
}
