package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.ui.theme.AppShapes

/**
 * Shrimpl's text field (docs/SHRIMPL_SPEC.md R3.1): filled, a pill unless [shape] says otherwise, and no outline,
 * like the settings items. Typing in it draws a primary edge, an error a red one; [supportingText] sits below, in red
 * when [isError]. In a dialog ([inDialog]) the fill is one step lighter so it stands out, and the text keeps its size
 * rather than taking the smaller one of the dialog's text.
 */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    inDialog: Boolean = false,
    shape: Shape = AppShapes.Search,
    isError: Boolean = false,
    supportingText: String? = null,
    placeholder: String? = null,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier) {
        TextField(
            value = value,
            textStyle = MaterialTheme.typography.bodyLarge,
            onValueChange = onValueChange,
            modifier = Modifier.fieldEdge(interaction, shape, isError, supportingText).heightIn(min = steadyHeight(label)),
            enabled = enabled,
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            isError = isError,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = true,
            shape = shape,
            interactionSource = interaction,
            colors = fieldColors(inDialog),
        )
        SupportingText(supportingText, isError)
    }
}

/**
 * [AppTextField] for a password: Material's secure field, which keeps the text hidden, follows the system's "show
 * passwords" setting and offers the password keyboard, whose action key is [imeAction] and does [onImeAction]. Its text
 * lives in [state], which the caller holds, so a password can survive a configuration change without reaching saved state.
 */
@Composable
fun AppSecureTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    inDialog: Boolean = false,
    shape: Shape = AppShapes.Search,
    isError: Boolean = false,
    supportingText: String? = null,
    imeAction: ImeAction = ImeAction.Default,
    onImeAction: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(if (onImeAction == null) modifier else modifier.onEnter(onImeAction)) {
        SecureTextField(
            state = state,
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fieldEdge(interaction, shape, isError, supportingText).heightIn(min = steadyHeight(label)),
            label = { Text(label) },
            isError = isError,
            keyboardOptions = PASSWORD_KEYBOARD.copy(imeAction = imeAction),
            onKeyboardAction = onImeAction?.let { act -> KeyboardActionHandler { act() } },
            shape = shape,
            colors = fieldColors(inDialog),
            interactionSource = interaction,
        )
        SupportingText(supportingText, isError)
    }
}

/** Material's own for a secure field. */
private val PASSWORD_KEYBOARD = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password)

/**
 * Enter in the field or fields of a dialog (docs/SHRIMPL_SPEC.md R3.3): [action] runs as an Enter pressed here is released.
 * At the press the dialog would close under a key still held, which then goes on to the page.
 */
@Composable
fun Modifier.onEnter(action: () -> Unit): Modifier {
    val latest by rememberUpdatedState(action)
    val pressed = remember { booleanArrayOf(false) }
    return onPreviewKeyEvent { event ->
        val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
        if (enter && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) pressed[0] = true
        if (enter && event.type == KeyEventType.KeyUp && pressed[0]) {
            pressed[0] = false
            latest()
        }
        enter
    }
}

/**
 * The full-width field with its edge: primary while focused, red with an error. The message below is
 * the field's error for accessibility services, read with the field.
 */
@Composable
private fun Modifier.fieldEdge(interaction: MutableInteractionSource, shape: Shape, isError: Boolean, supportingText: String?): Modifier {
    val focused by interaction.collectIsFocusedAsState()
    val edge = when {
        isError -> Tone.ERROR.text
        focused -> MaterialTheme.colorScheme.primary
        else -> Color.Transparent
    }
    return fillMaxWidth().border(2.dp, edge, shape)
        .semantics { if (isError && supportingText != null) error(supportingText) }
}

/**
 * The taller of the field's two heights, so it keeps one: Material sizes a filled field from its
 * label, measured large while it rests in the field and small once it moves up on focus or input,
 * and with some fonts the two don't add up to the same height, so a dialog jumped when its field was
 * focused. Measured the way Material lays the field out: 8 dp above and below, the small label (or
 * the room Material keeps for it, a body-small line) over the larger of the text and the resting label.
 */
@Composable
private fun steadyHeight(label: String): Dp {
    val measurer = rememberTextMeasurer()
    val typography = MaterialTheme.typography
    val density = LocalDensity.current
    return remember(label, typography, density) {
        fun height(text: String, style: TextStyle) = measurer.measure(text, style, maxLines = 1).size.height
        val text = height("Mg", typography.bodyLarge)
        val small = height(label, typography.bodySmall)
        val resting = height(label, typography.bodyLarge)
        val reserved = with(density) { typography.bodySmall.lineHeight.roundToPx() }
        val focused = small + text
        val unfocused = reserved + maxOf(text, resting)
        with(density) { (maxOf(focused, unfocused)).toDp() + FIELD_VERTICAL_PADDING * 2 }
    }
}

/** Material's padding above and below a filled field's label and text. */
private val FIELD_VERTICAL_PADDING = 8.dp

/** The fill (one step lighter in a dialog) with no indicator line, and the error color for the label and cursor. */
@Composable
private fun fieldColors(inDialog: Boolean): TextFieldColors {
    val colors = MaterialTheme.colorScheme
    val fill = if (inDialog) colors.surfaceContainerHighest else colors.surfaceContainer
    val errorColor = Tone.ERROR.text
    return TextFieldDefaults.colors(
        focusedContainerColor = fill,
        unfocusedContainerColor = fill,
        disabledContainerColor = fill,
        errorContainerColor = fill,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
        errorLabelColor = errorColor,
        errorCursorColor = errorColor,
    )
}

@Composable
private fun SupportingText(text: String?, isError: Boolean) {
    text ?: return
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (isError) Tone.ERROR.text else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp),
    )
}

/** An [AppTextField]'s height at the default text size, which the round button beside one matches. */
internal val FIELD_HEIGHT = 56.dp
