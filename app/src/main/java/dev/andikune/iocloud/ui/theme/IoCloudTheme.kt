package dev.andikune.iocloud.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val CloudDarkColors = darkColorScheme(
    primary = Color(0xFF9BC7FF),
    onPrimary = Color(0xFF00315F),
    secondary = Color(0xFFB9C8DC),
    background = Color(0xFF101318),
    surface = Color(0xFF171C22),
    surfaceVariant = Color(0xFF252C35),
    onBackground = Color(0xFFE2E7EF),
    onSurface = Color(0xFFE2E7EF),
    onSurfaceVariant = Color(0xFFB7C1CE),
    outline = Color(0xFF46515E)
)

private val CloudLightColors = lightColorScheme(
    primary = Color(0xFF245D9C),
    onPrimary = Color.White,
    secondary = Color(0xFF52677F),
    background = Color(0xFFF6F8FB),
    surface = Color.White,
    surfaceVariant = Color(0xFFEAF0F6),
    onBackground = Color(0xFF17212B),
    onSurface = Color(0xFF17212B),
    onSurfaceVariant = Color(0xFF526170),
    outline = Color(0xFFCCD5DF)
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
