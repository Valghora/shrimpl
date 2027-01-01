package com.valghora.shrimpl.ui.common

import com.valghora.shrimpl.build.BuildController
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.valghora.shrimpl.R

/**
 * Asks before [build] rebuilds recovered apps Shrimpl can't tell a Shrimpl made (R11.6,
 * [BuildController.unconfirmed]); shows nothing while no build waits on that.
 */
@Composable
fun RecoveredAppsConfirmation(build: BuildController) {
    val names by build.unconfirmed.collectAsStateWithLifecycle()
    if (names.isEmpty()) return
    AlertDialog(
        onDismissRequest = build::cancelRecovered,
        title = {
            Text(
                if (names.size == 1) stringResource(R.string.recovered_title, names.single())
                else pluralStringResource(R.plurals.recovered_title_many, names.size, names.size),
            )
        },
        text = {
            DialogBody {
                Text(
                    if (names.size == 1) stringResource(R.string.recovered_text, names.single())
                    else stringResource(R.string.recovered_text_many, names.joinToString(", ")),
                )
            }
        },
        confirmButton = { TextButton(onClick = build::confirmRecovered) { Text(stringResource(R.string.action_rebuild)) } },
        dismissButton = { TextButton(onClick = build::cancelRecovered) { Text(stringResource(R.string.action_cancel)) } },
    )
}
