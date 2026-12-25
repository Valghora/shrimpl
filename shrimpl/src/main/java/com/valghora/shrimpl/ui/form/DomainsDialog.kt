package com.valghora.shrimpl.ui.form

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.common.AppTextField
import com.valghora.shrimpl.ui.common.FIELD_HEIGHT
import com.valghora.shrimpl.ui.common.SettingDialog
import com.valghora.shrimpl.ui.common.StringListSaver
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.WithTooltip
import com.valghora.shrimpl.ui.common.groupShape
import com.valghora.shrimpl.ui.theme.AppShapes

/** The dialog that edits an app's domains (docs/SHRIMPL_SPEC.md R3.3). A domain still in the field is added by Okay. */
@Composable
internal fun DomainsDialog(initial: List<String>, onDone: (List<String>) -> Unit, onDismiss: () -> Unit) {
    var domains by rememberSaveable(stateSaver = StringListSaver) { mutableStateOf(initial) }
    var typed by rememberSaveable { mutableStateOf("") }
    SettingDialog(stringResource(R.string.field_domains), onOkay = { onDone(withDomain(domains, typed)) }, onDismiss = onDismiss) {
        DomainsEditor(domains, typed, onDomains = { domains = it }, onType = { typed = it })
    }
}

/** [domains] with the one in [typed], an address or a domain, unless it is blank or there already. */
private fun withDomain(domains: List<String>, typed: String): List<String> {
    val domain = typed.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/')
    return if (domain.isEmpty() || domain in domains) domains else domains + domain
}

/**
 * The domains dialog's body (R3.3): a field that adds a domain, with the round button of Create's website
 * search (R3.1), over the domains as a group of items, each with an X that removes it. Apart from the
 * dialog so it can be tested where a text field can take focus.
 */
@Composable
internal fun DomainsEditor(domains: List<String>, typed: String, onDomains: (List<String>) -> Unit, onType: (String) -> Unit) {
    val field = remember { FocusRequester() }
    fun add() {
        // The button is off once the field is empty, and would leave keyboard focus nowhere.
        field.requestFocus()
        onDomains(withDomain(domains, typed))
        onType("")
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.field_domains_detail), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(
                value = typed,
                onValueChange = onType,
                label = stringResource(R.string.field_add_domain),
                inDialog = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f).focusRequester(field),
            )
            val label = stringResource(R.string.action_add)
            WithTooltip(label) {
                FilledTonalIconButton(onClick = ::add, enabled = typed.isNotBlank(), shape = AppShapes.Control, modifier = Modifier.size(FIELD_HEIGHT)) {
                    Icon(Icons.Filled.Add, contentDescription = label)
                }
            }
        }
        if (domains.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                domains.forEachIndexed { index, domain ->
                    key(domain) {
                        RemovableRow(
                            domain,
                            stringResource(R.string.action_remove_domain, domain),
                            groupShape(index, domains.size),
                            last = index == domains.lastIndex,
                        ) { onDomains(domains - domain) }
                    }
                }
            }
        }
    }
}

/**
 * One of the things a dialog lists, [text], and an X that takes it off the list (docs/SHRIMPL_SPEC.md R3.3), named
 * [removeLabel] for screen readers and [tooltip] for everyone else. An X with keyboard focus hands it to the next row's
 * as it goes, or from the [last] to what is before it.
 */
@Composable
internal fun RemovableRow(
    text: String,
    removeLabel: String,
    shape: Shape,
    last: Boolean,
    tooltip: String = removeLabel,
    maxLines: Int = Int.MAX_VALUE,
    onRemove: () -> Unit,
) {
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .heightIn(min = FIELD_HEIGHT).padding(start = 20.dp, top = 4.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TooltipIconButton(
            removeLabel,
            onClick = {
                if (focused) focus.moveFocus(if (last) FocusDirection.Previous else FocusDirection.Next)
                onRemove()
            },
            modifier = Modifier.onFocusChanged { focused = it.hasFocus },
            tooltip = tooltip,
        ) { Icon(Icons.Filled.Close, contentDescription = removeLabel, tint = MaterialTheme.colorScheme.onSurface) }
    }
}
