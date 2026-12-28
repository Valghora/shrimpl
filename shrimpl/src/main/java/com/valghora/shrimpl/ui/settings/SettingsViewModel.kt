package com.valghora.shrimpl.ui.settings

import androidx.lifecycle.ViewModel
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.data.AppIcon
import com.valghora.shrimpl.data.BadgeTheme
import com.valghora.shrimpl.data.ClickAction
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.common.MessageState
import kotlinx.coroutines.flow.StateFlow

/** Shrimpl's settings (docs/SHRIMPL_SPEC.md R2.5, R2.7), without those only one store's build has (`Store`). */
class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    val theme: StateFlow<ThemeSetting> = container.settings.theme
    val clickAction: StateFlow<ClickAction> = container.settings.clickAction
    val resolveOnTap: StateFlow<Boolean> = container.settings.resolveOnTap
    val hapticFeedback: StateFlow<Boolean> = container.settings.hapticFeedback
    val badgeTheme: StateFlow<BadgeTheme> = container.settings.badgeTheme
    val appIcon: StateFlow<AppIcon> = container.launcherIcons.current

    /** What went wrong on the page (R1.7). */
    val messages = MessageState()

    /** Shows [icon] in the launcher (R2.7). */
    fun setAppIcon(icon: AppIcon) = container.launcherIcons.set(icon)

    /** Saves the theme (R2.5). */
    fun setTheme(theme: ThemeSetting) = container.settings.setTheme(theme)

    /** Saves the default click action (R2.5). */
    fun setClickAction(action: ClickAction) = container.settings.setClickAction(action)

    /** Saves the Resolve on tap switch (R2.5). */
    fun setResolveOnTap(resolve: Boolean) = container.settings.setResolveOnTap(resolve)

    /** Saves the Badge theme setting (R2.5). */
    fun setBadgeTheme(theme: BadgeTheme) = container.settings.setBadgeTheme(theme)

    /** Saves the Haptic feedback switch (R2.5). */
    fun setHapticFeedback(enabled: Boolean) = container.settings.setHapticFeedback(enabled)
}
