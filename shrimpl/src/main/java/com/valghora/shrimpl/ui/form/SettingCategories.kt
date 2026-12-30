package com.valghora.shrimpl.ui.form

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.AppOptionGroup
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.OptionSearch
import com.valghora.shrimpl.core.profile.ProfileForm
import com.valghora.shrimpl.runtime.R.string as MenuText
import com.valghora.shrimpl.runtime.label

// The categories of a web app's settings in Shrimpl (docs/SHRIMPL_SPEC.md R3.3): those of the app's own
// Settings (docs/TEMPLATE_SPEC.md T5.8), with the same names and icons.

/** The category's title. */
internal val AppOptionGroup.title: Int
    @StringRes get() = when (this) {
        AppOptionGroup.GENERAL -> R.string.section_general
        AppOptionGroup.PAGE -> R.string.section_page
        AppOptionGroup.BLOCKING -> R.string.section_blocking
        AppOptionGroup.MENU -> R.string.section_menu
        AppOptionGroup.PERMISSIONS -> R.string.section_permissions
        AppOptionGroup.POWER -> R.string.section_power
        AppOptionGroup.WINDOW -> R.string.section_window
    }

/** The title of the category's items where other sections of it stand beside them, as in General; null where they are all of it. */
internal val AppOptionGroup.itemsTitle: Int? get() = if (this == AppOptionGroup.GENERAL) R.string.section_identity else null

/** The category's icon, decorative beside its title. */
internal val AppOptionGroup.icon: Int
    @DrawableRes get() = when (this) {
        AppOptionGroup.GENERAL -> R.drawable.ic_section_identity
        AppOptionGroup.PAGE -> R.drawable.ic_section_page
        AppOptionGroup.BLOCKING -> R.drawable.ic_section_blocking
        AppOptionGroup.MENU -> R.drawable.ic_section_menu
        AppOptionGroup.PERMISSIONS -> R.drawable.ic_section_permissions
        AppOptionGroup.POWER -> R.drawable.ic_section_power
        AppOptionGroup.WINDOW -> R.drawable.ic_section_window
    }

/** The category's settings, in order. */
internal val AppOptionGroup.settings: List<AppOption> get() = AppOption.entries.filter { it.group == this }

/**
 * The settings [query] finds (R2.3), by category: in their
 * titles, descriptions, menu values and category's title. Every description a setting can have counts, so
 * changing one that was found keeps it found. Only what [shows] counts.
 */
internal fun findSettings(context: Context, query: String, shows: (AppOption) -> Boolean = { true }): Map<AppOptionGroup, List<AppOption>> = AppOptionGroup.entries
    .associateWith { group ->
        val title = context.getString(group.title)
        group.settings.filter { option -> shows(option) && OptionSearch.matches(query, option.words().map(context::getString) + title) }
    }
    .filterValues { it.isNotEmpty() }

/** What the pages call the setting. */
internal val AppOption.title: Int get() = words().first()

/** What a search finds it by, its [title] first. */
private fun AppOption.words(): List<Int> = when (this) {
    AppOption.NAME -> listOf(R.string.field_name)
    AppOption.ADDRESS -> listOf(R.string.field_start_url)
    AppOption.DOMAINS -> listOf(R.string.field_domains, R.string.field_domains_detail)
    AppOption.ICON -> listOf(
        R.string.section_icon, R.string.field_icon_foreground, R.string.field_icon_background, R.string.field_fill_canvas,
        R.string.field_fill_canvas_detail,
    )
    AppOption.SITE_LAYOUT -> listOf(
        R.string.field_user_agent, R.string.ua_desktop, R.string.ua_mobile, R.string.ua_desktop_detail, R.string.ua_mobile_detail,
    )
    AppOption.HEADER_COLOR -> listOf(
        R.string.field_header_color, R.string.header_system, R.string.header_dynamic, R.string.header_custom,
        R.string.header_system_detail, R.string.header_dynamic_detail, R.string.header_custom_detail,
    )
    AppOption.CUSTOM_HEADER_COLOR -> listOf(R.string.field_custom_header, R.string.field_custom_header_needs)
    AppOption.DARK_MODE -> listOf(R.string.field_dark_mode, R.string.field_dark_mode_detail)
    AppOption.PULL_TO_REFRESH -> listOf(R.string.field_pull_to_refresh, R.string.field_pull_to_refresh_detail)
    AppOption.AD_BLOCKING -> listOf(
        R.string.field_ad_blocking, R.string.ad_blocking_off, R.string.ad_blocking_standard, R.string.ad_blocking_strict,
        R.string.ad_blocking_off_detail, R.string.ad_blocking_standard_detail, R.string.ad_blocking_strict_detail,
    )
    AppOption.APP_BANNERS -> listOf(R.string.field_app_banners, R.string.field_app_banners_detail)
    AppOption.HIDDEN_ELEMENTS -> listOf(R.string.field_hidden_elements)
    AppOption.CONTEXT_MENU -> listOf(R.string.field_context_menu, MenuText.site_menu_icons, MenuText.site_menu_widget_colors, MenuText.site_menu_submenu, MenuText.site_menu_separator) + MenuAction.entries.map { it.label }
    AppOption.MICROPHONE -> listOf(R.string.field_microphone, R.string.field_microphone_detail)
    AppOption.CAMERA -> listOf(R.string.field_camera, R.string.field_camera_detail)
    AppOption.NOTIFICATIONS -> listOf(R.string.field_notifications, R.string.field_notifications_detail)
    AppOption.LOCATION -> listOf(R.string.field_location, R.string.field_location_detail)
    AppOption.STAY_CONNECTED -> listOf(R.string.field_stay_connected, R.string.field_stay_connected_detail)
    AppOption.PAUSE_SCREEN_OFF -> listOf(
        R.string.field_pause_screen_off, R.string.field_pause_screen_off_detail, R.string.field_pause_screen_off_needs,
    )
    AppOption.PAUSE_POWER_SAVE -> listOf(R.string.field_pause_power_save, R.string.field_pause_power_save_detail)
    AppOption.MULTI_WINDOW -> listOf(R.string.field_multi_window, R.string.field_multi_window_detail)
    AppOption.DEFAULT_WINDOW -> listOf(R.string.field_window_default)
    AppOption.MIN_WINDOW -> listOf(R.string.field_window_min)
}

/** The categories of the settings that keep [form] from being saved, in order (R2.3). */
internal fun categoriesWithErrors(form: ProfileForm): List<AppOptionGroup> = form.result().errors.map { it.field.category() }.distinct().sorted()

/** Where the setting behind a form [ProfileForm.Result]'s field is; every field not named here is in General. */
private fun String.category() = when (this) {
    "headerColor" -> AppOptionGroup.PAGE
    "defaultWindowDp", "minWindowDp" -> AppOptionGroup.WINDOW
    else -> AppOptionGroup.GENERAL
}
