package dev.andikune.iocloud.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds

/**
 * A self-contained selection region. Each screen, dialog, or popup must own
 * its own instance so selection handles and selected text cannot escape its UI.
 */
@Composable
fun DeveloperSelectionContainer(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier.clipToBounds()) {
        if (enabled) SelectionContainer { content() } else content()
    }
}
