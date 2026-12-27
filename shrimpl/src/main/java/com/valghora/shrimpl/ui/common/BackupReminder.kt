package com.valghora.shrimpl.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Asks once, after the first web app, to back up the signing key (docs/SHRIMPL_SPEC.md R5.3). */
class BackupReminder(private val settings: AppSettings) {
    private val _showing = MutableStateFlow(false)
    val showing: StateFlow<Boolean> = _showing.asStateFlow()

    /** A new web app is installed. */
    fun created() {
        if (settings.keyBackedUp.value || settings.backupPromptShown) return
        settings.backupPromptShown = true
        _showing.value = true
    }

    /** The user answered it, or closed it. */
    fun answered() {
        _showing.value = false
    }
}

/** The question of [BackupReminder]: [onBackUp] opens Settings, where the key is backed up. */
@Composable
fun BackupReminderDialog(onBackUp: () -> Unit, onNotNow: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNotNow,
        title = { Text(stringResource(R.string.backup_prompt_title)) },
        text = { DialogBody { Text(stringResource(R.string.backup_prompt_text)) } },
        confirmButton = { TextButton(onClick = onBackUp) { Text(stringResource(R.string.action_back_up_now)) } },
        dismissButton = { TextButton(onClick = onNotNow) { Text(stringResource(R.string.action_not_now)) } },
    )
}
