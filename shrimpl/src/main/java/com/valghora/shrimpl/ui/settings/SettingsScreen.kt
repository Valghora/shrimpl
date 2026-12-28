package com.valghora.shrimpl.ui.settings

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.data.BadgeTheme
import com.valghora.shrimpl.data.ClickAction
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.ui.common.BACKUP_ICON_HALF_WIDTH
import com.valghora.shrimpl.ui.common.BackupButton
import com.valghora.shrimpl.ui.common.DropdownItem
import com.valghora.shrimpl.ui.common.FormPage
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.PageScaffold
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.SettingsSection
import com.valghora.shrimpl.ui.common.SwitchItem
import com.valghora.shrimpl.ui.plugins.IncludedPluginPage
import com.valghora.shrimpl.ui.plugins.PluginAppPage
import com.valghora.shrimpl.ui.plugins.PluginsButton
import com.valghora.shrimpl.ui.plugins.PluginsPage
import com.valghora.shrimpl.ui.plugins.PluginsViewModel
import com.valghora.shrimpl.ui.rememberPageMotion
import kotlinx.serialization.Serializable

// Invariant: these keys aren't private, as the saved back stack finds their serializers by reflection.

/** Shrimpl's settings themselves. */
@Serializable
internal data object SettingsListKey : NavKey

/** The Plugins page. */
@Serializable
internal data object PluginsKey : NavKey

/** The page of one plugin, by the ID of one that is part of Shrimpl or the package name of one that is an app. */
@Serializable
internal data class PluginKey(val id: String) : NavKey

/**
 * Shrimpl's settings (docs/SHRIMPL_SPEC.md R2.5), and over them the Plugins page and a plugin's own (R17.9), which slide as pages do (R1.1).
 * [onBack] and [onClose] are those of [com.valghora.shrimpl.ui.common.PageTopBar]. [onBackup] opens the page that backs up or restores settings
 * (R11.12). Each new [request] opens the page of [plugin].
 */
@Composable
fun SettingsScreen(onBack: (() -> Unit)?, onClose: () -> Unit, onBackup: () -> Unit, plugin: String? = null, request: String? = null) {
    val context = LocalContext.current
    val plugins = viewModel { PluginsViewModel(context.container.includedPlugins, context.container.plugins) }
    val messages = plugins.messages
    val installed by plugins.installed.collectAsStateWithLifecycle()
    val pages = rememberNavBackStack(*listOfNotNull(SettingsListKey, PluginsKey.takeIf { plugin != null }, plugin?.let(::PluginKey)).toTypedArray())
    // Saved, so a request is answered once, not again when the window is recreated.
    var answered by rememberSaveable { mutableStateOf(request) }
    LaunchedEffect(request) {
        if (request == answered) return@LaunchedEffect
        answered = request
        while (pages.size > 1) pages.removeAt(pages.lastIndex)
        if (plugin != null) pages.addAll(listOf(PluginsKey, PluginKey(plugin)))
    }
    // A plugin that is uninstalled takes its page with it.
    LaunchedEffect(installed) {
        plugins.ready()
        val there = plugins.included.map { it.id } + plugins.installed.value.map { it.packageName }
        pages.removeAll { it is PluginKey && it.id !in there }
    }
    PageScaffold(messages, topBar = {}) {
        val motion = rememberPageMotion()
        val back: () -> Unit = { if (pages.size > 1) pages.removeAt(pages.lastIndex) }
        // The pages keep the callbacks they were made with, so they get the current ones here.
        val currentOnBack by rememberUpdatedState(onBack)
        val currentOnClose by rememberUpdatedState(onClose)
        NavDisplay(
            backStack = pages,
            onBack = back,
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
            transitionSpec = { motion.forward },
            popTransitionSpec = { motion.back },
            predictivePopTransitionSpec = { motion.back },
            entryProvider = entryProvider {
                entry<SettingsListKey> {
                    SettingsList(messages, currentOnBack, currentOnClose) {
                        PluginsButton(installed.count { it.state.asks && !it.stopped }) { pages.add(PluginsKey) }
                        BackupButton(onBackup)
                    }
                }
                entry<PluginsKey> { PluginsPage(plugins, onOpen = { pages.add(PluginKey(it)) }, back, currentOnClose) }
                entry<PluginKey> { key ->
                    val included = plugins.included.firstOrNull { it.id == key.id }
                    val app = installed.firstOrNull { it.packageName == key.id }
                    if (included != null) IncludedPluginPage(included, messages, back, currentOnClose)
                    if (app != null) PluginAppPage(app, plugins, back, currentOnClose)
                }
            },
        )
    }
}

/** The settings themselves, with [actions] in their top bar. */
@Composable
private fun SettingsList(messages: MessageState, onBack: (() -> Unit)?, onClose: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val context = LocalContext.current
    val model = viewModel { SettingsViewModel(context.container) }
    val theme by model.theme.collectAsStateWithLifecycle()
    val clickAction by model.clickAction.collectAsStateWithLifecycle()
    val resolveOnTap by model.resolveOnTap.collectAsStateWithLifecycle()
    val hapticFeedback by model.hapticFeedback.collectAsStateWithLifecycle()
    val badgeTheme by model.badgeTheme.collectAsStateWithLifecycle()
    val appIcon by model.appIcon.collectAsStateWithLifecycle()
    var pickingIcon by rememberSaveable { mutableStateOf(false) }

    // The same column, title and top bar layout as an app's settings page (R2.5, R3.5).
    FormPage(stringResource(R.string.settings_title), onBack, onClose, lastIconHalfWidth = BACKUP_ICON_HALF_WIDTH, fades = false, actions = actions) {
        SettingsSection(stringResource(R.string.settings_appearance), R.drawable.ic_section_appearance) {
            DropdownItem(
                stringResource(R.string.theme_mode),
                theme,
                listOf(
                    ThemeSetting.SYSTEM to stringResource(R.string.theme_system),
                    ThemeSetting.LIGHT to stringResource(R.string.theme_light),
                    ThemeSetting.DARK to stringResource(R.string.theme_dark),
                ),
                model::setTheme,
                summary = stringResource(
                    when (theme) {
                        ThemeSetting.SYSTEM -> R.string.theme_system_detail
                        ThemeSetting.DARK -> R.string.theme_dark_detail
                        ThemeSetting.LIGHT -> R.string.theme_light_detail
                    },
                ),
            )
            DropdownItem(
                stringResource(R.string.badge_theme),
                badgeTheme,
                listOf(
                    BadgeTheme.SHRIMPL to stringResource(R.string.badge_theme_shrimpl),
                    BadgeTheme.HARMONY to stringResource(R.string.badge_theme_harmony),
                    BadgeTheme.MONO to stringResource(R.string.badge_theme_mono),
                ),
                model::setBadgeTheme,
                summary = stringResource(
                    when (badgeTheme) {
                        BadgeTheme.SHRIMPL -> R.string.badge_theme_shrimpl_detail
                        BadgeTheme.HARMONY -> R.string.badge_theme_harmony_detail
                        BadgeTheme.MONO -> R.string.badge_theme_mono_detail
                    },
                ),
            )
            SettingsItem(
                stringResource(R.string.app_icon),
                summary = stringResource(appIcon.label),
                onClick = { pickingIcon = true },
                trailing = { AppIconImage(appIcon, APP_ICON_PREVIEW) },
            )
        }

        Store.InstallSettings(messages)

        SettingsSection(stringResource(R.string.section_browser), R.drawable.ic_section_behavior) {
            DropdownItem(
                stringResource(R.string.click_action),
                clickAction,
                listOf(
                    ClickAction.OPEN to stringResource(R.string.action_open),
                    ClickAction.EDIT to stringResource(R.string.action_edit),
                ),
                model::setClickAction,
                summary = stringResource(
                    when (clickAction) {
                        ClickAction.OPEN -> R.string.click_action_open_detail
                        ClickAction.EDIT -> R.string.click_action_edit_detail
                    },
                ),
            )
            SwitchItem(
                stringResource(R.string.resolve_on_tap),
                resolveOnTap,
                model::setResolveOnTap,
                summary = stringResource(R.string.resolve_on_tap_detail),
            )
            SwitchItem(
                stringResource(R.string.haptic_feedback),
                hapticFeedback,
                model::setHapticFeedback,
                summary = stringResource(R.string.haptic_feedback_detail),
            )
        }

        AboutSection()
    }

    if (pickingIcon) {
        AppIconPicker(
            current = appIcon,
            onApply = { icon ->
                pickingIcon = false
                model.setAppIcon(icon)
            },
            onDismiss = { pickingIcon = false },
        )
    }
}

/** The App icon item's preview of the current icon (R2.7). */
private val APP_ICON_PREVIEW = 40.dp
