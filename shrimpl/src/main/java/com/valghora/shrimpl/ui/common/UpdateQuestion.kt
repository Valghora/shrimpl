package com.valghora.shrimpl.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.valghora.shrimpl.R
import com.valghora.shrimpl.update.SelfUpdates
import com.valghora.shrimpl.update.UpdateRequest

/**
 * "Allow updates from GitHub?" (docs/SHRIMPL_SPEC.md R14.9), over whatever screen shows, while a request waits in
 * [updates]. Allow then asks for the notification permission as well where the request would have (R14.3). A message says
 * which answer was given; Cancel, or closing the question, gives none.
 */
@Composable
fun UpdateQuestion(updates: SelfUpdates) {
    val status by updates.status.collectAsStateWithLifecycle()
    val askForNotifications = rememberAskForNotifications()
    val messages = LocalMessages.current
    val request = status.question ?: return
    AlertDialog(
        onDismissRequest = updates::decline,
        title = { Text(stringResource(R.string.update_allow_title)) },
        text = { DialogBody { Text(stringResource(R.string.update_allow_text)) } },
        confirmButton = {
            AnswerButtons(
                cancel = stringResource(R.string.action_cancel) to updates::decline,
                no = stringResource(R.string.action_disallow) to {
                    updates.refuse()
                    messages.show(AppMessage(Tone.SUCCESS) { it.getString(R.string.update_disallowed) })
                },
                yes = stringResource(R.string.action_allow) to {
                    updates.allow()
                    messages.show(AppMessage(Tone.SUCCESS) { it.getString(R.string.update_allowed) })
                    if (request !is UpdateRequest.Install) askForNotifications()
                },
            )
        },
    )
}
