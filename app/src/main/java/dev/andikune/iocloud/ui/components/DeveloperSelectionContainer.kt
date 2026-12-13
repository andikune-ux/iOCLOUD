package dev.andikune.iocloud.ui.components

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable

/**
 * Enables long-press text selection only for primary screen content.
 * Dialogs stay outside this wrapper because they render in a separate Compose window.
 */
@Composable
fun DeveloperSelectionContainer(
    enabled: Boolean,
    content: @Composable () -> Unit
) {
    if (enabled) SelectionContainer { content() } else content()
}
