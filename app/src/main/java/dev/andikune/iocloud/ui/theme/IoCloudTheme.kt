package dev.andikune.iocloud.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val CloudDarkColors = darkColorScheme(
    primary = Color(0xFFD4C4FF), onPrimary = Color(0xFF342653),
    primaryContainer = Color(0xFF51416F), onPrimaryContainer = Color(0xFFF0E9FF),
    secondary = Color(0xFFBDEAD8), background = Color(0xFF211F2B),
    surface = Color(0xFF2B2837), surfaceVariant = Color(0xFF393447),
    onBackground = Color(0xFFF5F0FC), onSurface = Color(0xFFF5F0FC),
    onSurfaceVariant = Color(0xFFD0C8DD), outline = Color(0xFF625A70)
)
private val CloudLightColors = lightColorScheme(
    primary = Color(0xFFFF7A6B), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB8A6FF), onPrimaryContainer = Color(0xFF2E2A3F),
    secondary = Color(0xFF7DD4A8), secondaryContainer = Color(0xFF7DD4A8),
    tertiary = Color(0xFFF5B8D0), background = Color(0xFFF7F5FB),
    surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFE8DEFF),
    onBackground = Color(0xFF2E2A3F), onSurface = Color(0xFF2E2A3F),
    onSurfaceVariant = Color(0xFF6B6580), outline = Color(0xFFD4C8F0)
)
// Rounded geometry keeps default controls soft and pill-like.
// Light pastel mode is the default visual direction for the redesign.
private val ClayShapes = Shapes(
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(28.dp)
)
@Composable
fun IoCloudTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) CloudDarkColors else CloudLightColors,
        typography = androidx.compose.material3.Typography(),
        shapes = ClayShapes,
        content = content
    )
}
