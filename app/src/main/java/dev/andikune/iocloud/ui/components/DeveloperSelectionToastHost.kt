package dev.andikune.iocloud.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * App-owned toast popup with an isolated, bounded text-selection region.
 * Prefer this host over platform Toast when a developer-selectable message is needed.
 */
@Composable
fun DeveloperSelectionToastHost(
    enabled: Boolean,
    message: String?,
    onDismiss: () -> Unit
) {
    if (message == null) return

    LaunchedEffect(message) {
        delay(3_000)
        onDismiss()
    }

    // Keep the selectable message inside the app's existing Compose hierarchy.
    // A separate Popup window can make SelectionContainer compare coordinates
    // from unrelated layout roots when the user opens the text-selection toolbar.
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .padding(16.dp)
                .widthIn(max = 360.dp)
                .clipToBounds()
        ) {
            DeveloperSelectableText(
                text = message,
                enabled = enabled,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium
            )
            /*
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 6.dp
                ) {
                    Text(
                        text = message,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
