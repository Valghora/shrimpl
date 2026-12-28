package com.valghora.shrimpl.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.data.BadgeTheme
import com.valghora.shrimpl.data.ClickAction
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.ui.common.BACKUP_ICON_HALF_WIDTH
import com.valghora.shrimpl.ui.common.BackupButton
import com.valghora.shrimpl.ui.common.DropdownItem
import com.valghora.shrimpl.ui.common.FormColumnLayout
import com.valghora.shrimpl.ui.common.PageScaffold
import com.valghora.shrimpl.ui.common.PageTopBar
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.SettingsSection
import com.valghora.shrimpl.ui.common.SwitchItem
import com.valghora.shrimpl.ui.common.withoutBottom

/**
 * Shrimpl's settings page (docs/SHRIMPL_SPEC.md R2.5), with [onBack] and [onClose] as in [PageTopBar]. [onBackup]
 * opens the page that backs up or restores settings (R11.12).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: (() -> Unit)?, onClose: () -> Unit, onBackup: () -> Unit) {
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
    val scroll = rememberScrollState()
    PageScaffold(
        model.messages,
        topBar = { paneWidth ->
            PageTopBar(
                title = stringResource(R.string.settings_title),
                paneWidth = paneWidth,
                scroll = scroll,
                onBack = onBack,
                onClose = onClose,
                lastIconHalfWidth = BACKUP_ICON_HALF_WIDTH,
                actions = { BackupButton(onBackup) },
            )
        },
    ) { padding ->
        FormColumnLayout(Modifier.padding(padding.withoutBottom()), scroll, fades = false) {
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

            Store.InstallSettings(model.messages)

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

            Store.SigningSettings(model.messages)

            AboutSection()
        }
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
