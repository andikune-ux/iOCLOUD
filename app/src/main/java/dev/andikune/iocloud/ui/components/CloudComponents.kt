package dev.andikune.iocloud.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp

@Composable
fun SectionTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Pastel clay backdrop with soft volumetric bubbles, adapted to system theme. */
@Composable
fun Modifier.clayBackdrop(tint: Color): Modifier {
    val dark = isSystemInDarkTheme()
    val top = if (dark) Color(0xFF292634) else Color(0xFFFFFDFF)
    val bottom = if (dark) Color(0xFF211F2B) else Color(0xFFF8F5FF)
    val tintAlpha = if (dark) 0.16f else 0.42f
    return this.background(
        Brush.verticalGradient(listOf(top, tint.copy(alpha = tintAlpha), bottom))
    ).drawBehind {
        if (size.width > 0f && size.height > 0f) {
            val radius = size.minDimension * 0.19f
            val first = Offset(size.width * 0.94f, size.height * 0.12f)
            val second = Offset(size.width * 0.06f, size.height * 0.78f)
            listOf(first, second).forEachIndexed { index, center ->
                val r = if (index == 0) radius else radius * 0.72f
                drawCircle(
                    color = (if (dark) Color.Black else Color(0xFF8D7BAA)).copy(alpha = if (dark) 0.22f else 0.10f),
                    radius = r * 1.02f,
                    center = center + Offset(0f, r * 0.15f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(
                            if (dark) Color(0xFF514A62) else Color.White.copy(alpha = 0.96f),
                            tint.copy(alpha = if (dark) 0.24f else 0.62f),
                            tint.copy(alpha = 0.12f)
                        ),
                        center = center - Offset(r * 0.30f, r * 0.34f),
                        radius = r * 1.35f
                    ),
                    radius = r,
                    center = center
                )
                drawOval(
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = if (dark) 0.18f else 0.52f), Color.White.copy(alpha = 0.02f)),
                        start = center - Offset(r * 0.48f, r * 0.55f),
                        end = center + Offset(r * 0.10f, r * 0.12f)
                    ),
                    topLeft = center - Offset(r * 0.52f, r * 0.60f),
                    size = androidx.compose.ui.geometry.Size(r * 0.62f, r * 0.22f)
                )
            }
        }
    }
}

@Composable
fun CloudStatusCard(title: String, description: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp, pressedElevation = 3.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
