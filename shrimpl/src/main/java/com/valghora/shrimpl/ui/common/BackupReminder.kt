package com.valghora.shrimpl.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.data.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Asks, after the first web app, to back up the signing key (docs/SHRIMPL_SPEC.md R5.3): one per window, over
 * [AppSettings.backupDue], which stays until the user has answered.
 */
class BackupReminder(private val settings: AppSettings) {
    private val _showing = MutableStateFlow(false)
    val showing: StateFlow<Boolean> = _showing.asStateFlow()

    /** Whether it still waits for an answer, from this window or another. */
    val due: StateFlow<Boolean> get() = settings.backupDue

    /** A web app was installed, or a window has opened: asks if the first one still waits for it. */
    fun created() {
        if (due.value) _showing.value = true
    }

    /** The user answered it, or closed it. */
    fun answered() {
        // First, or the dialog would take this answer for another window's.
        _showing.value = false
        settings.setBackupAnswered()
    }
}

/**
 * The question of [reminder]: [onBackUp] opens the page where the key is backed up. [onNotNow]: it was turned down, or
 * answered in another window.
 */
@Composable
fun BackupReminderDialog(reminder: BackupReminder, onBackUp: () -> Unit, onNotNow: () -> Unit) {
    HoldsBackEarlierBuilds()
    val keptBy = LocalContext.current.container.backends.toBackUp?.key?.keptBy?.invoke(LocalResources.current) ?: stringResource(R.string.app_name)
    val due by reminder.due.collectAsStateWithLifecycle()
    val notNow = {
        reminder.answered()
        onNotNow()
    }
    LaunchedEffect(due) { if (!due && reminder.showing.value) notNow() }
    AlertDialog(
        onDismissRequest = notNow,
        title = { Text(stringResource(R.string.backup_prompt_title)) },
        text = { DialogBody { Text(stringResource(R.string.backup_prompt_text, keptBy)) } },
        confirmButton = {
            TextButton(
                onClick = {
                    reminder.answered()
                    onBackUp()
                },
            ) { Text(stringResource(R.string.action_back_up_now)) }
        },
        dismissButton = { TextButton(onClick = notNow) { Text(stringResource(R.string.action_not_now)) } },
    )
}
