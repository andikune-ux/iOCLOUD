package dev.andikune.iocloud.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Text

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


/** Selectable text for dialogs and transient surfaces in separate Android windows. */
@Composable
fun DeveloperSelectableText(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    maxLines: Int = Int.MAX_VALUE
) {
    if (enabled) {
        BasicTextField(
            value = text,
            onValueChange = {},
            modifier = modifier,
            readOnly = true,
            textStyle = style,
            cursorBrush = SolidColor(Color.Transparent),
            maxLines = maxLines
        )
    } else {
        Text(text = text, modifier = modifier, style = style, maxLines = maxLines)
    }
}
