package com.lukaop.walldroid.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val WalldroidDarkColorScheme = darkColorScheme(
    primary = Color(0xFF9CC2FF),
    onPrimary = Color(0xFF0A1D38),
    primaryContainer = Color(0xFF1F385C),
    onPrimaryContainer = Color(0xFFDCE9FF),
    secondary = Color(0xFFC4CAD6),
    onSecondary = Color(0xFF1D222B),
    secondaryContainer = Color(0xFF292E39),
    onSecondaryContainer = Color(0xFFE4E8F2),
    tertiary = Color(0xFFA7D3C5),
    onTertiary = Color(0xFF102A23),
    tertiaryContainer = Color(0xFF204238),
    onTertiaryContainer = Color(0xFFD2F0E6),
    background = Color(0xFF0B0D12),
    onBackground = Color(0xFFF3F4F6),
    surface = Color(0xFF101114),
    onSurface = Color(0xFFF3F4F6),
    surfaceVariant = Color(0xFF22262F),
    onSurfaceVariant = Color(0xFFB4B9C4),
    surfaceDim = Color(0xFF0B0C0F),
    surfaceBright = Color(0xFF2B303B),
    surfaceContainerLowest = Color(0xFF0A0B0E),
    surfaceContainerLow = Color(0xFF14161B),
    surfaceContainer = Color(0xFF1A1D24),
    surfaceContainerHigh = Color(0xFF22262F),
    surfaceContainerHighest = Color(0xFF2B303B),
    outline = Color(0xFF454B59),
    outlineVariant = Color(0xFF2B303B),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE8EAF0),
    inverseOnSurface = Color(0xFF181A1F),
    inversePrimary = Color(0xFF2B5EA7),
    scrim = Color(0xFF000000),
)

private val WalldroidTypography = Typography()

@Composable
fun WalldroidTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WalldroidDarkColorScheme,
        typography = WalldroidTypography,
        content = content,
    )
}
