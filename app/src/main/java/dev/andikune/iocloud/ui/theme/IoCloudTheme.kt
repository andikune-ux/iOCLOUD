package dev.andikune.iocloud.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val CloudDarkColors = darkColorScheme(
    primary = Color(0xFF9BBEFF),
    onPrimary = Color(0xFF102F59),
    primaryContainer = Color(0xFF203D64),
    onPrimaryContainer = Color(0xFFE0ECFF),
    secondary = Color(0xFFB8C9E2),
    background = Color(0xFF10141B),
    surface = Color(0xFF191F28),
    surfaceVariant = Color(0xFF252E3A),
    onBackground = Color(0xFFE8EDF5),
    onSurface = Color(0xFFE8EDF5),
    onSurfaceVariant = Color(0xFFB2BECE),
    outline = Color(0xFF465365)
)

private val CloudLightColors = lightColorScheme(
    primary = Color(0xFF315F9D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE1ECFA),
    onPrimaryContainer = Color(0xFF18385F),
    secondary = Color(0xFF52677F),
    background = Color(0xFFF4F6F9),
    surface = Color.White,
    surfaceVariant = Color(0xFFE9EEF4),
    onBackground = Color(0xFF17212B),
    onSurface = Color(0xFF17212B),
    onSurfaceVariant = Color(0xFF596777),
    outline = Color(0xFFD1D9E2)
)

@Composable
fun IoCloudTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) CloudDarkColors else CloudLightColors,
        typography = androidx.compose.material3.Typography(),
        content = content
    )
}
