package com.valghora.shrimpl.ui.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.backend.fingerprintOf
import com.valghora.shrimpl.core.backend.shortFingerprint
import com.valghora.shrimpl.plugin.Ability
import com.valghora.shrimpl.plugins.InstalledPlugin
import com.valghora.shrimpl.plugins.PluginState
import com.valghora.shrimpl.ui.common.ConfirmDialog
import com.valghora.shrimpl.ui.common.DialogBody

/**
 * Asks whether Shrimpl may use [plugin] (docs/SHRIMPL_SPEC.md R17.7): what that lets it do, what Shrimpl gives it, and who made it, as far as
 * Android knows. For one that was allowed before, what is new about it.
 */
@Composable
internal fun AllowDialog(plugin: InstalledPlugin, onAllow: () -> Unit, onDismiss: () -> Unit) {
    val name = plugin.manifest.name
    val asksForMore = plugin.state == PluginState.ASKS_FOR_MORE
    val title = when (plugin.state) {
        PluginState.ASKS_FOR_MORE -> R.string.plugin_more_title
        PluginState.OTHER_KEY -> R.string.plugin_other_key_title
        else -> R.string.plugin_allow_title
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title, name)) },
        text = {
            DialogBody(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (plugin.state == PluginState.OTHER_KEY) Text(stringResource(R.string.plugin_other_key_text))
                plugin.more.mapNotNull(::doing).forEach { text -> stringResource(text).split("\n\n").forEach { Text(it) } }
                Text(stringResource(if (asksForMore) R.string.plugin_until_allowed else R.string.plugin_unchecked))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Fact(stringResource(R.string.plugin_package), plugin.packageName)
                    Fact(stringResource(R.string.plugin_signed_with), shortFingerprint(fingerprintOf(plugin.manifest.certificates.first())))
                    Fact(stringResource(R.string.plugin_installed_from), plugin.installedFrom ?: stringResource(R.string.plugin_source_unknown))
                }
            }
        },
        confirmButton = { TextButton(onClick = onAllow) { Text(stringResource(R.string.action_allow)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** A [label] over its [value], heard as one thing. */
@Composable
private fun Fact(label: String, value: String) = Column(Modifier.semantics(mergeDescendants = true) {}) {
    Text(label)
    Text(value, color = MaterialTheme.colorScheme.onSurface)
}

/** Asks before Shrimpl stops using [plugin], which ends its work. */
@Composable
internal fun StopDialog(plugin: InstalledPlugin, onStop: () -> Unit, onDismiss: () -> Unit) = ConfirmDialog(
    stringResource(R.string.plugin_stop_title, plugin.manifest.name), stringResource(R.string.plugin_stop_sites), stringResource(R.string.action_stop), onStop, onDismiss,
)

/** What a plugin with the [ability] can do and gets, for the question whether to allow it. */
private fun doing(ability: String): Int? = when (ability) {
    Ability.OPEN_SITES.key -> R.string.plugin_allow_sites
    else -> null
}

/** The same in a few words, for the plugin's page. */
internal fun purpose(plugin: InstalledPlugin): Int? = R.string.plugin_makes_apps.takeIf { plugin.manifest.has(Ability.OPEN_SITES) }

/** What the state of [plugin] is called in a row. */
internal fun stateText(plugin: InstalledPlugin): Int = when (plugin.state) {
    PluginState.NEW -> R.string.plugin_new
    PluginState.ALLOWED -> if (plugin.silent) R.string.plugin_silent else R.string.plugin_allowed
    PluginState.ASKS_FOR_MORE -> R.string.plugin_asks_for_more
    PluginState.OTHER_KEY -> R.string.plugin_other_key
    PluginState.TOO_NEW -> R.string.plugin_too_new
    PluginState.INCLUDED -> R.string.plugin_not_needed
}
