package com.valghora.shrimpl.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.SettingsSection
import kotlinx.coroutines.flow.map

/** The Google Play build's, which installs no apps and which Play updates (docs/SHRIMPL_SPEC.md R12.8). */
object StoreSettings : StoreItems {
    /** Only while a plugin makes apps: without one, nothing could update what is found. */
    @Composable
    override fun Installation(messages: MessageState) {
        val backends = LocalContext.current.container.backends
        val makesApps by remember(backends) { backends.changes.map { backends.builder != null } }.collectAsStateWithLifecycle(backends.builder != null)
        if (makesApps) SettingsSection(stringResource(R.string.settings_install), R.drawable.ic_section_install) { FindAppsItem(messages) }
    }

    @Composable
    override fun About(messages: MessageState, onChangelog: () -> Unit) = VersionOnly(onChangelog)

    @Composable
    override fun Questions() = Unit
}
