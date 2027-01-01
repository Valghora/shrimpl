package com.valghora.shrimpl.ui.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.valghora.shrimpl.R
import com.valghora.shrimpl.plugins.InstalledPlugin
import com.valghora.shrimpl.plugins.PluginState
import com.valghora.shrimpl.ui.common.BarredPage
import com.valghora.shrimpl.ui.common.CenteredEmptyState
import com.valghora.shrimpl.ui.common.EmptyStateText
import com.valghora.shrimpl.ui.common.FormPage
import com.valghora.shrimpl.ui.common.NavigationItem
import com.valghora.shrimpl.ui.common.SECTION_LABEL_INSET
import com.valghora.shrimpl.ui.common.SettingsGroup
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.StatusButton
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.TooltipIconButton

/** The top bar button of Settings that opens the Plugins page (docs/SHRIMPL_SPEC.md R17.9), with a dot while [waiting] plugins need the user's permission. */
@Composable
internal fun PluginsButton(waiting: Int, onClick: () -> Unit) {
    val label = if (waiting > 0) pluralStringResource(R.plurals.plugins_waiting, waiting, waiting) else stringResource(R.string.plugins_title)
    val dot = MaterialTheme.colorScheme.primary
    // The ring is cut out of the icon, as the bar behind it changes its color when the page scrolls.
    val dotted = Modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        val radius = DOT.toPx() / 2
        val fromEnd = DOT_INSET.toPx() + radius
        val center = Offset(if (layoutDirection == LayoutDirection.Ltr) size.width - fromEnd else fromEnd, fromEnd)
        drawCircle(Color.Black, radius + DOT_RING.toPx(), center, blendMode = BlendMode.Clear)
        drawCircle(dot, radius, center)
    }
    TooltipIconButton(label, onClick) {
        // Larger than the icon, as the dot reaches over its corner.
        Box(Modifier.size(DOTTED).then(if (waiting > 0) dotted else Modifier), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_plugins), contentDescription = label)
        }
    }
}

/**
 * The Plugins page (docs/SHRIMPL_SPEC.md R17.9): those that are part of Shrimpl, then those on the device, each with its state and what the user
 * can do about it. [onOpen] opens the page of one, by its ID or package name.
 */
@Composable
internal fun PluginsPage(model: PluginsViewModel, onOpen: (id: String) -> Unit, onBack: () -> Unit, onClose: () -> Unit) {
    val installed by model.installed.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(model) { model.check() }
    val title = stringResource(R.string.plugins_title)
    if (model.included.isEmpty() && installed.isEmpty()) {
        BarredPage(title, onBack, onClose) { padding, _ ->
            CenteredEmptyState(Modifier.padding(padding)) {
                Column(verticalArrangement = Arrangement.spacedBy(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyStateText(stringResource(R.string.plugins_none), title = true)
                    EmptyStateText(stringResource(R.string.plugins_none_text))
                }
            }
        }
    } else {
        val resources = LocalResources.current
        FormPage(title, onBack, onClose, acts = false, about = { about -> about == null || installed.any { it.packageName == about } }) {
            SettingsGroup(Modifier.padding(top = 8.dp)) {
                model.included.forEach { plugin -> NavigationItem(plugin.name(resources), { onOpen(plugin.id) }, summary = stringResource(R.string.plugin_included)) }
                val names = (model.included.map { it.name(resources) } + installed.map { it.manifest.name }).groupingBy { it.lowercase() }.eachCount()
                installed.forEach { plugin ->
                    PluginItem(
                        plugin, showsPackage = names.getValue(plugin.manifest.name.lowercase()) > 1, busy = plugin.packageName in busy, onOpen = { onOpen(plugin.packageName) },
                        onAnswer = { if (plugin.silent) model.tryAgain(plugin) else asking = plugin.packageName },
                    )
                }
            }
            Text(
                stringResource(if (model.included.isEmpty()) R.string.plugins_text else R.string.plugins_text_included),
                Modifier.padding(horizontal = SECTION_LABEL_INSET, vertical = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    installed.firstOrNull { it.packageName == asking }?.let { plugin ->
        AllowDialog(
            plugin,
            onAllow = {
                asking = null
                model.allow(plugin)
            },
            onDismiss = { asking = null },
        )
    }
}

/**
 * One plugin on the device: [onAnswer] is for one that waits for the user or doesn't answer; any other opens its page. One whose name another has
 * too [showsPackage].
 */
@Composable
private fun PluginItem(plugin: InstalledPlugin, showsPackage: Boolean, busy: Boolean, onOpen: () -> Unit, onAnswer: () -> Unit) {
    val state = stringResource(stateText(plugin))
    val verb = when (plugin.state) {
        PluginState.NEW -> R.string.action_allow
        PluginState.ASKS_FOR_MORE, PluginState.OTHER_KEY -> R.string.action_review
        PluginState.ALLOWED -> R.string.action_try_again.takeIf { plugin.silent }
        PluginState.TOO_NEW, PluginState.INCLUDED -> null
    }?.let { stringResource(it) }
    val (summary, detail) = if (showsPackage) plugin.packageName to state else state to null
    if (verb == null) {
        NavigationItem(plugin.manifest.name, onOpen, summary = summary, detail = detail)
    } else {
        SettingsItem(
            plugin.manifest.name,
            summary = summary,
            detail = detail,
            button = { StatusButton(verb, listOf(verb), busy, state, Tone.INFO.badge.container, Tone.INFO.badge.content, onAnswer) },
        )
    }
}

/** The dot on the Plugins icon and the space around it (docs/DESIGN.md). */
private val DOT = 8.dp
private val DOT_RING = 2.dp

/** What the icon is drawn in with its dot, and how far in its corner the dot sits: 1 dp over the icon's. */
private val DOTTED = 32.dp
private val DOT_INSET = 3.dp
