package com.valghora.shrimpl.ui.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.ui.common.ITEM_GAP
import com.valghora.shrimpl.ui.common.NavigationItem
import com.valghora.shrimpl.ui.common.WideDialog
import com.valghora.shrimpl.ui.common.groupShape

/**
 * The edit page's Hidden elements item (docs/SHRIMPL_SPEC.md R3.3): what the app hides (T5.10), shown
 * as a count, and a dialog that lists it, each with an X that shows it again, and Show all again. Elements are
 * hidden in the app only; here they can only be shown again, and like every change on the page, that waits for
 * Save (a live setting, R11.10). [onShowAll] shows them all, on the page, where its Undo is.
 * [inMenu]: whether the app's context menu has Hide element (T5.13), which the text for an empty list says how to use, or to put back.
 */
@Composable
internal fun HiddenElementsItem(hiddenElements: List<HiddenElement>, inMenu: Boolean, onShowAll: () -> Unit, onChange: (List<HiddenElement>) -> Unit) {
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
    if (open) {
        HiddenElementsDialog(
            hiddenElements,
            inMenu,
            onChange,
            onShowAll = {
                open = false
                onShowAll()
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun HiddenElementsDialog(
    hiddenElements: List<HiddenElement>,
    inMenu: Boolean,
    onChange: (List<HiddenElement>) -> Unit,
    onShowAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    WideDialog(
        stringResource(R.string.field_hidden_elements),
        onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } },
        dismissButton = {
            if (hiddenElements.isNotEmpty()) TextButton(onClick = onShowAll) { Text(stringResource(R.string.hidden_elements_show_all)) }
        },
        list = true,
    ) {
        if (hiddenElements.isEmpty()) {
            // Heard when the last element is shown again and this takes the list's place.
            Text(
                stringResource(if (inMenu) R.string.hidden_elements_empty else R.string.hidden_elements_empty_not_in_menu),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
            hiddenElements.forEachIndexed { index, element ->
                key(element.selector) {
                    RemovableRow(
                        element.label,
                        stringResource(R.string.hidden_elements_show_again_named, element.label),
                        groupShape(index, hiddenElements.size),
                        last = index == hiddenElements.lastIndex,
                        tooltip = stringResource(R.string.hidden_elements_show_again),
                        maxLines = 2,
                    ) { onChange(hiddenElements.filterNot { it.selector == element.selector }) }
                }
            }
        }
    }
}
