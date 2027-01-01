package com.valghora.shrimpl.ui.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.plugin.Password
import com.valghora.shrimpl.ui.common.AppSecureTextField
import com.valghora.shrimpl.ui.common.DialogBody

/**
 * Asks for the [password] of a plugin's file (docs/SHRIMPL_SPEC.md R5.2, R17.6); one that [isNew], twice. The typed text lives in [model], so it
 * survives rotation and resizing without being written to saved state. The array is the caller's to clear. [from]: whose dialog it is, for a
 * plugin that is an app.
 */
@Composable
internal fun PasswordDialog(password: Password, isNew: Boolean, from: String?, model: PluginPageViewModel, onDone: (CharArray) -> Unit, onDismiss: () -> Unit) {
    DisposableEffect(Unit) { onDispose(model::clearPasswordDrafts) }
    val repeat = model.passwordRepeat.takeIf { isNew }
    val usable = isUsable(model.password.text, repeat?.text, password.atLeast)
    val done = { onDone(model.password.text.toString().toCharArray()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(password.title) },
        text = {
            DialogBody(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(listOfNotNull(from, password.text).joinToString("\n\n"))
                PasswordFields(model.password, repeat, password.atLeast, onDone = { if (usable) done() })
            }
        },
        confirmButton = { TextButton(onClick = done, enabled = usable) { Text(password.action ?: stringResource(R.string.action_continue)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * A password's field, and with [repeat] one to type it again, and what it needs: [atLeast] so many characters. Enter goes on from the first to
 * the second, and from the last is [onDone].
 */
@Composable
internal fun PasswordFields(password: TextFieldState, repeat: TextFieldState?, atLeast: Int, onDone: () -> Unit) {
    val focus = LocalFocusManager.current
    AppSecureTextField(
        state = password,
        label = stringResource(R.string.field_password),
        supportingText = if (repeat != null) pluralStringResource(R.plurals.password_min, atLeast, atLeast) else null,
        inDialog = true,
        imeAction = if (repeat != null) ImeAction.Next else ImeAction.Done,
        onImeAction = { if (repeat != null) focus.moveFocus(FocusDirection.Next) else onDone() },
    )
    if (repeat != null) {
        val mismatch = repeat.text.isNotEmpty() && !repeat.text.contentEquals(password.text)
        AppSecureTextField(
            state = repeat,
            label = stringResource(R.string.field_password_repeat),
            isError = mismatch,
            supportingText = if (mismatch) stringResource(R.string.password_mismatch) else null,
            inDialog = true,
            imeAction = ImeAction.Done,
            onImeAction = onDone,
        )
    }
}

/** Whether [password] can protect a file, [atLeast] so long and typed the same in [repeat], or, without one, may open a file there is. */
internal fun isUsable(password: CharSequence, repeat: CharSequence?, atLeast: Int): Boolean =
    if (repeat == null) password.isNotEmpty() else password.length >= atLeast && password.contentEquals(repeat)
