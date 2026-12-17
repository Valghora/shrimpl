package com.valghora.shrimpl.ui.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.ui.common.NavigationItem

/**
 * The edit page's Hidden elements item (docs/SHRIMPL_SPEC.md R3.3): what the app hides (T5.10), shown
 * as a count, and a dialog that lists it with Show again and Show all again. Elements are hidden in the
 * app only; here they can only be shown again, and like every change on the page, that waits for Save
 * (a live setting, R11.10).
 */
@Composable
internal fun HiddenElementsItem(hiddenElements: List<HiddenElement>, onChange: (List<HiddenElement>) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    NavigationItem(
        stringResource(R.string.field_hidden_elements),
        { open = true },
        summary = if (hiddenElements.isEmpty()) {
            stringResource(R.string.hidden_elements_none)
        } else {
            pluralStringResource(R.plurals.hidden_elements_count, hiddenElements.size, hiddenElements.size)
        },
    )
    if (open) HiddenElementsDialog(hiddenElements, onChange, onDismiss = { open = false })
}

@Composable
private fun HiddenElementsDialog(hiddenElements: List<HiddenElement>, onChange: (List<HiddenElement>) -> Unit, onDismiss: () -> Unit) {
    var confirmingAll by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.field_hidden_elements)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (hiddenElements.isEmpty()) {
                    // Heard when the last element is shown again and this takes the list's place.
                    Text(
                        stringResource(R.string.hidden_elements_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                hiddenElements.forEach { element ->
                    HiddenRow(element) { onChange(hiddenElements.filterNot { it.selector == element.selector }) }
                }
                if (hiddenElements.isNotEmpty()) {
                    OutlinedButton(onClick = { confirmingAll = true }) { Text(stringResource(R.string.hidden_elements_show_all)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } },
    )
    if (confirmingAll) {
        AlertDialog(
            onDismissRequest = { confirmingAll = false },
            title = { Text(stringResource(R.string.hidden_elements_show_all_title)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingAll = false
                    onChange(emptyList())
                }) { Text(stringResource(R.string.hidden_elements_show_all_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirmingAll = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** One hidden element: its label, and Show again, which names the element for a screen reader. */
@Composable
private fun HiddenRow(element: HiddenElement, onShowAgain: () -> Unit) {
    val named = stringResource(R.string.hidden_elements_show_again_named, element.label)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(element.label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TextButton(onClick = onShowAgain, modifier = Modifier.semantics { contentDescription = named }) {
            Text(stringResource(R.string.hidden_elements_show_again))
        }
    }
}
