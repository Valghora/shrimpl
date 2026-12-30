package com.valghora.shrimpl.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.ChangelogNotes
import com.valghora.shrimpl.ui.common.ChangelogSheet
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.SettingsSection

/**
 * The About section of Settings (docs/SHRIMPL_SPEC.md R14.3): Shrimpl's version, which opens the Changelog when selected
 * (R14.7), and in a build that updates itself, what its store's build adds (R12.8). The page shows [messages].
 */
@Composable
fun AboutSection(messages: MessageState) {
    var changelog by rememberSaveable { mutableStateOf(false) }
    if (changelog) {
        val context = LocalContext.current
        val releases = remember { ChangelogNotes.releases(context) }
        ChangelogSheet(releases, BuildConfig.VERSION_NAME) { changelog = false }
    }
    SettingsSection(stringResource(R.string.settings_about), R.drawable.ic_section_about) {
        StoreSettings.About(messages, onChangelog = { changelog = true })
    }
}

/** Shrimpl's version alone, for a Shrimpl that a store updates (docs/SHRIMPL_SPEC.md R12.8, R14.10); selecting it is [onChangelog] (R14.7). */
@Composable
fun VersionOnly(onChangelog: () -> Unit) {
    SettingsItem(
        stringResource(R.string.update_current, BuildConfig.VERSION_NAME),
        summary = stringResource(R.string.about_select_for_changelog),
        role = Role.Button,
        onClick = onChangelog,
    )
}
