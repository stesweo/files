package com.techflyers.compose.file.explorer.theme

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

/** Monochrome on black, matching the other apps: grey text, layered greys, red only for danger. */
@Suppress("UNUSED_PARAMETER")
fun appColorScheme(context: Context, dark: Boolean): ColorScheme = MonoScheme

private val MonoScheme = darkColorScheme(
    primary = Color(0xFFC7C7CC),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF2C2C2E),
    onPrimaryContainer = Color(0xFFE5E5EA),
    inversePrimary = Color(0xFF3A3A3C),
    secondary = Color(0xFFC7C7CC),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF2C2C2E),
    onSecondaryContainer = Color(0xFFE5E5EA),
    tertiary = Color(0xFFAEAEB2),
    onTertiary = Color(0xFF000000),
    tertiaryContainer = Color(0xFF2C2C2E),
    onTertiaryContainer = Color(0xFFE5E5EA),
    background = Color(0xFF000000),
    onBackground = Color(0xFFC7C7CC),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFC7C7CC),
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF8E8E93),
    surfaceTint = Color(0xFF000000),
    inverseSurface = Color(0xFFC7C7CC),
    inverseOnSurface = Color(0xFF000000),
    error = Color(0xFFD9625B),
    onError = Color(0xFF000000),
    errorContainer = Color(0xFF3A1C1A),
    onErrorContainer = Color(0xFFE8A39E),
    outline = Color(0xFF636366),
    outlineVariant = Color(0xFF2C2C2E),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2C2C2E),
    surfaceContainer = Color(0xFF141416),
    surfaceContainerHigh = Color(0xFF1C1C1E),
    surfaceContainerHighest = Color(0xFF2C2C2E),
    surfaceContainerLow = Color(0xFF0E0E10),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceDim = Color(0xFF000000),
)
