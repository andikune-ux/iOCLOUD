package dev.andikune.iocloud.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun SectionTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Claymorphism material recipe:
 * 1) hue-tinted outer shadow makes the object float,
 * 2) a vertical light-to-dark body gradient gives it rounded volume,
 * 3) top specular highlight and lower inset shade sculpt the surface.
 *
 * The content is drawn between the base material and the subtle bevel overlays,
 * so text and thumbnails remain readable.
 */
fun Modifier.claySurface(
    baseColor: Color,
    shape: Shape = RoundedCornerShape(30.dp),
    elevation: Dp = 15.dp
): Modifier {
    val topColor = Color(
        red = (baseColor.red + (1f - baseColor.red) * 0.28f).coerceIn(0f, 1f),
        green = (baseColor.green + (1f - baseColor.green) * 0.28f).coerceIn(0f, 1f),
        blue = (baseColor.blue + (1f - baseColor.blue) * 0.28f).coerceIn(0f, 1f),
        alpha = baseColor.alpha
    )
    val bottomColor = Color(
        red = (baseColor.red * 0.88f).coerceIn(0f, 1f),
        green = (baseColor.green * 0.88f).coerceIn(0f, 1f),
        blue = (baseColor.blue * 0.88f).coerceIn(0f, 1f),
        alpha = baseColor.alpha
    )
    val shadowColor = Color(
        red = (baseColor.red * 0.58f).coerceIn(0f, 1f),
        green = (baseColor.green * 0.58f).coerceIn(0f, 1f),
        blue = (baseColor.blue * 0.58f).coerceIn(0f, 1f),
        alpha = 0.34f
    )
    return this
        .shadow(elevation, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
        .clip(shape)
        .background(Brush.verticalGradient(listOf(topColor, baseColor, bottomColor)))
        .drawWithContent {
            drawContent()
            val radius = CornerRadius(30.dp.toPx())
            // Bright upper bevel: the surface catches light from above.
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.055f), Color.Transparent),
                    startY = 0f,
                    endY = size.height * 0.38f
                ),
                cornerRadius = radius
            )
            // Dark lower bevel: this is the inset depth missing from a flat Material card.
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, shadowColor.copy(alpha = 0.025f), shadowColor.copy(alpha = 0.20f)),
                    startY = size.height * 0.56f,
                    endY = size.height
                ),
                cornerRadius = radius
            )
            // Thin molded rim makes the highlight visible without a hard border.
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.72f), bottomColor.copy(alpha = 0.52f))
                ),
                cornerRadius = radius,
                style = Stroke(width = 1.15.dp.toPx())
            )
        }
}

/** Soft pastel scene with softly lit, floating clay bubbles behind the content. */
@Composable
fun Modifier.clayBackdrop(tint: Color): Modifier {
    val dark = isSystemInDarkTheme()
    val top = if (dark) Color(0xFF292634) else Color(0xFFFDFBFF)
    val bottom = if (dark) Color(0xFF211F2B) else Color(0xFFF5F1FC)
    val bubbleColor = if (dark) tint.copy(alpha = 0.22f) else tint.copy(alpha = 0.68f)
    return this.background(Brush.verticalGradient(listOf(top, bubbleColor, bottom))).drawBehind {
        if (size.width > 0f && size.height > 0f) {
            val radius = size.minDimension * 0.17f
            val bubbles = listOf(
                Offset(size.width * 0.94f, size.height * 0.13f) to radius,
                Offset(size.width * 0.04f, size.height * 0.70f) to radius * 0.76f,
                Offset(size.width * 0.91f, size.height * 0.90f) to radius * 0.48f
            )
            bubbles.forEach { (center, r) ->
                val shadow = if (dark) Color.Black.copy(alpha = 0.24f) else Color(0xFF9582B7).copy(alpha = 0.15f)
                drawCircle(shadow, r * 1.04f, center + Offset(r * 0.05f, r * 0.16f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = if (dark) listOf(Color(0xFF6A607D), Color(0xFF40394E), Color(0xFF302B3B))
                        else listOf(Color.White, tint.copy(alpha = 0.94f), tint.copy(alpha = 0.62f)),
                        center = center - Offset(r * 0.32f, r * 0.38f),
                        radius = r * 1.42f
                    ),
                    radius = r,
                    center = center
                )
                drawCircle(
                    color = Color.White.copy(alpha = if (dark) 0.24f else 0.82f),
                    radius = r * 0.94f,
                    center = center,
                    style = Stroke(width = 1.25.dp.toPx())
                )
                drawOval(
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = if (dark) 0.24f else 0.96f), Color.White.copy(alpha = 0.02f)),
                        start = center - Offset(r * 0.58f, r * 0.62f),
                        end = center + Offset(r * 0.10f, r * 0.08f)
                    ),
                    topLeft = center - Offset(r * 0.53f, r * 0.63f),
                    size = androidx.compose.ui.geometry.Size(r * 0.66f, r * 0.27f)
                )
            }
        }
    }
}

@Composable
fun CloudStatusCard(title: String, description: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth().claySurface(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(30.dp)),
        shape = RoundedCornerShape(30.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
