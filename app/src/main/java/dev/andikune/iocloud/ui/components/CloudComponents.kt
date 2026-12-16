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
    shape: Shape = RoundedCornerShape(30.dp),
    elevation: Dp = 15.dp
): Modifier {
    val darkMode = isSystemInDarkTheme()
    val fill = if (darkMode) lerp(baseColor, Color(0xFF302B3B), 0.62f) else baseColor
    val lower = if (darkMode) Color(0xFF171321) else lerp(fill, Color.Black, 0.20f)
    val upper = if (darkMode) lerp(fill, Color.White, 0.18f) else lerp(fill, Color.White, 0.22f)
    val shadowInk = if (darkMode) Color.Black.copy(alpha = 0.62f) else lerp(fill, Color.Black, 0.34f).copy(alpha = 0.52f)
    val innerHi = Color.White.copy(alpha = if (darkMode) 0.34f else 0.98f)
    val innerLo = (if (darkMode) Color.Black else shadowInk).copy(alpha = if (darkMode) 0.54f else 0.46f)
    val shapeKey = remember(shape) { shape }

    return this
        .shadow(elevation * 1.35f, shapeKey, clip = false)
        .drawWithCache {
            val w = size.width
            val h = size.height
            val r = 30.dp.toPx().coerceAtMost(min(w, h) / 2f)
            val dp = density
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fill.toArgb()
                setShadowLayer(
                    elevation.toPx() * 1.65f,
                    elevation.toPx() * 0.62f,
                    elevation.toPx() * 0.88f,
                    shadowInk.toArgb()
                )
            }
            val k = 2f * w * h / (w * w + h * h).coerceAtLeast(1f)
            val lightEnd = Offset(h * k, w * k)
            val edges = Brush.linearGradient(
                0f to innerHi,
                0.42f to innerHi.copy(alpha = 0f),
                0.58f to innerLo.copy(alpha = 0f),
                1f to innerLo,
                start = Offset.Zero,
                end = lightEnd
            )
            val face = Brush.linearGradient(
                0f to Color.White.copy(alpha = if (darkMode) 0.10f else 0.18f),
                0.34f to Color.White.copy(alpha = if (darkMode) 0.03f else 0.05f),
                0.58f to Color.Transparent,
                1f to Color.Black.copy(alpha = if (darkMode) 0.10f else 0.07f),
                start = Offset.Zero,
                end = Offset(w * 0.72f, h * 0.92f)
            )
            val innerWidths = floatArrayOf(2.5f, 1.0f, 5f, 0.62f, 10f, 0.34f, 17f, 0.18f, 24f, 0.10f)
            onDrawBehind {
                // Soft coloured cast shadow underneath the whole clay object.
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRoundRect(0f, 0f, w, h, r, r, shadowPaint)
                }

                // Darker rounded clay body peeks out below the face, creating real side thickness.
                val depth = (elevation.toPx() * 0.42f).coerceIn(5.dp.toPx(), 11.dp.toPx())
                val bodyTop = depth * 0.34f
                val bodyHeight = (h - bodyTop).coerceAtLeast(0f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(upper, fill, lower, lower),
                        startY = 0f,
                        endY = h
                    ),
                    topLeft = Offset(0f, bodyTop),
                    size = Size(w, bodyHeight),
                    cornerRadius = CornerRadius(r)
                )

                // Raised face: bright top, saturated middle and shaded lower bevel.
                val faceHeight = (h - depth).coerceAtLeast(0f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            upper,
                            fill,
                            lerp(fill, lower, 0.22f),
                            lower.copy(alpha = 0.88f)
                        ),
                        startY = 0f,
                        endY = faceHeight.coerceAtLeast(1f)
                    ),
                    topLeft = Offset(0f, 0f),
                    size = Size(w, faceHeight),
                    cornerRadius = CornerRadius(r)
                )
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (darkMode) 0.08f else 0.18f),
                            Color.White.copy(alpha = if (darkMode) 0.02f else 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.22f, h * 0.08f),
                        radius = maxOf(w, h) * 0.88f
                    ),
                    topLeft = Offset.Zero,
                    size = Size(w, faceHeight),
                    cornerRadius = CornerRadius(r)
                )
                drawRoundRect(face, topLeft = Offset.Zero, size = Size(w, faceHeight), cornerRadius = CornerRadius(r))

                // A broad top-left highlight and a distinct lower inner bevel make the volume readable.
                drawRoundRect(
                    color = Color.White.copy(alpha = if (darkMode) 0.12f else 0.28f),
                    topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                    size = Size(w - 4.dp.toPx(), (faceHeight - 4.dp.toPx()).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius((r - 2.dp.toPx()).coerceAtLeast(0f)),
                    style = Stroke(width = 1.6.dp.toPx())
                )
                drawRoundRect(
                    color = lower.copy(alpha = if (darkMode) 0.42f else 0.38f),
                    topLeft = Offset(4.dp.toPx(), 4.dp.toPx()),
                    size = Size(w - 8.dp.toPx(), (faceHeight - 8.dp.toPx()).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius((r - 4.dp.toPx()).coerceAtLeast(0f)),
                    style = Stroke(width = 3.2.dp.toPx())
                )

                var i = 0
                while (i < innerWidths.size) {
                    val stroke = (innerWidths[i] * dp).coerceAtMost(min(w, faceHeight) / 3f)
                    val half = stroke / 2f
                    drawRoundRect(
                        brush = edges,
                        topLeft = Offset(half, half),
                        size = Size(w - stroke, faceHeight - stroke),
                        cornerRadius = CornerRadius((r - half).coerceAtLeast(0f)),
                        alpha = innerWidths[i + 1],
                        style = Stroke(stroke)
                    )
                    i += 2
                }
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
    val top = if (dark) Color(0xFF292634) else androidx.compose.ui.graphics.lerp(tint, Color.White, 0.24f)
    val bottom = if (dark) Color(0xFF211F2B) else androidx.compose.ui.graphics.lerp(tint, Color.White, 0.42f)
    val bubbleColor = if (dark) tint.copy(alpha = 0.26f) else tint.copy(alpha = 0.92f)
    return this.background(Brush.verticalGradient(listOf(top, bubbleColor, bottom))).drawBehind {
        if (size.width > 0f && size.height > 0f) {
            val radius = size.minDimension * 0.17f
            val bubbles = listOf(
                Offset(size.width * 0.94f, size.height * 0.13f) to radius,
                Offset(size.width * 0.04f, size.height * 0.70f) to radius * 0.76f,
                Offset(size.width * 0.91f, size.height * 0.90f) to radius * 0.48f
            )
            val candyColors = listOf(
                Color(0xFFF18DBB), Color(0xFFF5D477), Color(0xFF83D7B4),
                Color(0xFF83C9F1), Color(0xFFA77AF2)
            )
            bubbles.forEachIndexed { index, (center, r) ->
                val candy = candyColors[index % candyColors.size]
                val sphereTint = if (dark) tint else candy
                val shadow = if (dark) Color.Black.copy(alpha = 0.24f) else androidx.compose.ui.graphics.lerp(candy, Color.Black, 0.28f).copy(alpha = 0.34f)
                drawCircle(shadow, r * 1.04f, center + Offset(r * 0.05f, r * 0.16f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = if (dark) listOf(Color(0xFF6A607D), Color(0xFF40394E), Color(0xFF302B3B))
                        else listOf(androidx.compose.ui.graphics.lerp(sphereTint, Color.White, 0.16f), sphereTint, androidx.compose.ui.graphics.lerp(sphereTint, Color.Black, 0.16f)),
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
