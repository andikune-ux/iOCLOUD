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
    primary = Color(0xFF7541C9), onPrimary = Color.White,
    primaryContainer = Color(0xFFC5A0F4), onPrimaryContainer = Color(0xFF38205E),
    secondary = Color(0xFF238B68), secondaryContainer = Color(0xFF9DDFC0),
    tertiary = Color(0xFFC94E83), background = Color(0xFFF5E2F0),
    surface = Color(0xFFF8EAF4), surfaceVariant = Color(0xFFDCC2F5),
    onBackground = Color(0xFF302B3A), onSurface = Color(0xFF302B3A),
    onSurfaceVariant = Color(0xFF746C80), outline = Color(0xFFDCD4E8)
)
// Rounded geometry keeps default controls soft and pill-like.
// Light pastel mode is the default visual direction for the redesign.
private val ClayShapes = Shapes(
    small = RoundedCornerShape(50.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(30.dp)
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
