package dev.andikune.iocloud.ui.components

import android.graphics.Paint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

@Composable
fun SectionTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Clay material adapted from native Jetpack Compose clay implementations:
 * Skia's rounded-rect shadow gives the card a coloured floating cast shadow;
 * stacked translucent edge strokes create the soft inner light and lower shade.
 */
@Composable
fun Modifier.claySurface(
    baseColor: Color,
    shape: Shape = RoundedCornerShape(28.dp),
    elevation: Dp = 15.dp
): Modifier {
    val darkMode = isSystemInDarkTheme()
    val fill = if (darkMode) lerp(baseColor, Color(0xFF302B3B), 0.62f) else baseColor
    val upper = if (darkMode) lerp(fill, Color.White, 0.16f) else lerp(fill, Color.White, 0.24f)
    val lower = if (darkMode) Color(0xFF171321) else lerp(fill, Color(0xFF463078), 0.18f)
    val castShadow = if (darkMode) Color.Black.copy(alpha = 0.58f)
        else Color(0xFF6446C8).copy(alpha = 0.24f)
    val shapeKey = remember(shape) { shape }

    return this
        .shadow(elevation * 1.35f, shapeKey, clip = false)
        .drawWithCache {
            val w = size.width
            val h = size.height
            val radius = 28.dp.toPx().coerceAtMost(min(w, h) / 2f)
            val edge = 6.dp.toPx()
            val depth = (elevation.toPx() * 0.34f).coerceIn(4.dp.toPx(), 9.dp.toPx())
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fill.toArgb()
                setShadowLayer(
                    elevation.toPx() * 1.75f,
                    elevation.toPx() * 0.55f,
                    elevation.toPx() * 0.90f,
                    castShadow.toArgb()
                )
            }
            val topHighlight = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (darkMode) 0.16f else 0.88f),
                    Color.White.copy(alpha = if (darkMode) 0.04f else 0.18f),
                    Color.Transparent
                ),
                start = Offset(0f, 0f),
                end = Offset(w * 0.72f, h * 0.62f)
            )
            val bodyGradient = Brush.verticalGradient(
                colors = listOf(upper, fill, lerp(fill, lower, 0.18f), lower),
                startY = 0f,
                endY = h
            )
            onDrawBehind {
                // Coloured cast shadow: the card visibly floats above the lavender canvas.
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRoundRect(0f, depth * 0.30f, w, h, radius, radius, shadowPaint)
                }
                // Darker clay body remains visible as a soft lower side wall.
                drawRoundRect(
                    brush = bodyGradient,
                    topLeft = Offset(0f, depth * 0.30f),
                    size = Size(w, (h - depth * 0.30f).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(radius)
                )
                // Raised face, with the same dual inset-light / inset-shade construction as the HTML reference.
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(upper, fill, lerp(fill, lower, 0.22f)),
                        startY = 0f,
                        endY = (h - depth).coerceAtLeast(1f)
                    ),
                    topLeft = Offset.Zero,
                    size = Size(w, (h - depth).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(radius)
                )
                drawRoundRect(
                    brush = topHighlight,
                    topLeft = Offset.Zero,
                    size = Size(w, (h - depth).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(radius)
                )
                // Broad white upper bevel and a darker lower bevel make the clay volume legible.
                drawRoundRect(
                    color = Color.White.copy(alpha = if (darkMode) 0.12f else 0.78f),
                    topLeft = Offset(edge * 0.45f, edge * 0.45f),
                    size = Size((w - edge * 0.9f).coerceAtLeast(0f), (h - depth - edge * 0.9f).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius((radius - edge * 0.45f).coerceAtLeast(0f)),
                    style = Stroke(width = 1.7.dp.toPx())
                )
                drawRoundRect(
                    color = lower.copy(alpha = if (darkMode) 0.44f else 0.22f),
                    topLeft = Offset(edge, edge),
                    size = Size((w - edge * 2f).coerceAtLeast(0f), (h - depth - edge * 2f).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius((radius - edge).coerceAtLeast(0f)),
                    style = Stroke(width = 3.dp.toPx())
                )
            }
        }
}

/**
 * Springy tactile press feedback for interactive clay surfaces.
 */
@Composable
fun Modifier.clayPress(onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = spring(stiffness = 850f),
        label = "clayPress"
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick
        )
}

@Composable
fun Modifier.clayBackdrop(tint: Color): Modifier {
    val dark = isSystemInDarkTheme()
    val top = if (dark) Color(0xFF292634) else Color(0xFFF8F4FF)
    val bottom = if (dark) Color(0xFF211F2B) else Color(0xFFEFE9FF)
    val candyColors = listOf(
        Color(0xFFFF7EB6),
        Color(0xFF4CC3FF),
        Color(0xFF6FD94C),
        Color(0xFFFFBF3D),
        Color(0xFF8F7BFF)
    )
    return this.background(Brush.verticalGradient(listOf(top, bottom))).drawBehind {
        if (size.width > 0f && size.height > 0f) {
            val radius = size.minDimension * 0.14f
            val bubbles = listOf(
                Offset(size.width * 0.94f, size.height * 0.13f) to radius,
                Offset(size.width * 0.04f, size.height * 0.70f) to radius * 0.76f,
                Offset(size.width * 0.91f, size.height * 0.90f) to radius * 0.48f
            )
            bubbles.forEachIndexed { index, (center, r) ->
                val candy = if (dark) tint.copy(alpha = 0.20f) else lerp(candyColors[index], tint, 0.10f)
                val shadow = if (dark) Color.Black.copy(alpha = 0.24f) else lerp(candy, Color.Black, 0.28f).copy(alpha = 0.30f)
                drawCircle(shadow, r * 1.04f, center + Offset(r * 0.05f, r * 0.16f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = if (dark) listOf(Color(0xFF6A607D), Color(0xFF40394E), Color(0xFF302B3B))
                        else listOf(lerp(candy, Color.White, 0.16f), candy, lerp(candy, Color.Black, 0.16f)),
                        center = center - Offset(r * 0.32f, r * 0.38f),
                        radius = r * 1.42f
                    ),
                    radius = r,
                    center = center
                )
                drawCircle(
                    color = Color.White.copy(alpha = if (dark) 0.16f else 0.30f),
                    radius = r * 0.94f,
                    center = center,
                    style = Stroke(width = 1.25.dp.toPx())
                )
                drawOval(
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = if (dark) 0.14f else 0.34f), Color.White.copy(alpha = 0.01f)),
                        start = center - Offset(r * 0.58f, r * 0.62f),
                        end = center + Offset(r * 0.10f, r * 0.08f)
                    ),
                    topLeft = center - Offset(r * 0.53f, r * 0.63f),
                    size = Size(r * 0.66f, r * 0.27f)
                )
            }
        }
    }
}
