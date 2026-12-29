package com.valghora.shrimpl.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.valghora.shrimpl.R
import com.valghora.shrimpl.update.SelfUpdates
import com.valghora.shrimpl.update.UpdateRequest

/**
 * "Allow updates from GitHub?" (docs/SHRIMPL_SPEC.md R14.9), over whatever screen shows, while a request waits in
 * [updates]. Allow then asks for the notification permission as well where the request would have (R14.3).
 */
@Composable
fun UpdateQuestion(updates: SelfUpdates) {
    val status by updates.status.collectAsStateWithLifecycle()
    val askForNotifications = rememberAskForNotifications()
    val request = status.question ?: return
    AlertDialog(
        onDismissRequest = updates::decline,
        title = { Text(stringResource(R.string.update_allow_title)) },
        text = { DialogBody { Text(stringResource(R.string.update_allow_text)) } },
        confirmButton = {
            TextButton(
                onClick = {
                    updates.allow()
                    if (request !is UpdateRequest.Install) askForNotifications()
                },
            ) { Text(stringResource(R.string.action_allow)) }
        },
        dismissButton = { TextButton(onClick = updates::decline) { Text(stringResource(R.string.action_cancel)) } },
    )
}
