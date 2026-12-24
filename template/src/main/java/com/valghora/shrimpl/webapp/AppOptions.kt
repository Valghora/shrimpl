package com.valghora.shrimpl.webapp

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.graphics.toColorInt
import androidx.core.os.bundleOf
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.AppOptionGroup
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElements
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileValidator
import com.valghora.shrimpl.core.profile.WindowSize
import com.valghora.shrimpl.core.records.AppOptionsSync
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.RebuildChanges

/**
 * The settings App options shows (docs/TEMPLATE_SPEC.md T5.8), from the profile as it is and the changes
 * waiting for a rebuild ([SessionPrefs.waiting], T5.13). A live setting goes to the app ([App.change]) at
 * once; the others join the queue, which Rebuild hands to Shrimpl.
 */
class AppOptions(private val context: Context, private val prefs: SessionPrefs, private val app: App) : OptionsSource {
    /** What App options reads from the window it is in and does to it. */
    interface App {
        /** The settings this app shows, in order: its profile may leave some out. */
        val options: List<AppOption>

        /** The layout the site is asked for now. */
        val siteLayout: UaMode

        /** The page zoom in percent. */
        val zoom: Int

        /** Whether the page reloads when it is pulled down. */
        val pullsToRefresh: Boolean

        /** Whether the Shrimpl that built this app is installed. */
        val shrimplInstalled: Boolean

        /** Zooms out (-1), resets (0) or zooms in (1). */
        fun zoomBy(direction: Int)

        /** Applies [changes] to the page showing, and keeps them. */
        fun change(changes: LiveChanges)

        /** Asks Shrimpl for the page [method] opens (docs/SHRIMPL_SPEC.md R11.11), with [extras], and opens it. */
        fun openShrimpl(method: String, extras: Bundle)

        /** Says [message] for a moment. */
        fun say(@StringRes message: Int)
    }

    private val profile: Profile get() = WebApp.profile

    /** The profile once the waiting changes are in it. */
    private val wanted: Profile get() = prefs.waiting.applyTo(profile)

    override val waiting: Int get() = if (app.shrimplInstalled) prefs.waiting.options.size else 0

    override fun discard() {
        prefs.waiting = RebuildChanges()
    }

    override fun rebuild() {
        if (errors().isNotEmpty()) return app.say(R.string.rebuild_fix_settings)
        app.openShrimpl(AppOptionsSync.METHOD_REBUILD, bundleOf(AppOptionsSync.KEY_CHANGES to prefs.waiting.encode()))
    }

    /** Makes [change] to the settings waiting for a rebuild; one set back to what the build has waits no more. */
    private fun queue(change: (Profile) -> Profile) {
        prefs.waiting = RebuildChanges.between(profile, change(wanted))
    }

    /** What is wrong with the settings as they would be rebuilt, by field, as Shrimpl's edit page says it. */
    private fun errors(): Map<String, String> = ProfileValidator.validate(wanted).associate { it.field to it.message }

    override fun categories(): List<OptionCategory> {
        val errors = errors()
        val changed = prefs.waiting.options
        val available = app.options.groupBy { it.group }
        return AppOptionGroup.entries.map { group ->
            val (title, icon, summary) = group.words()
            val options = available[group].orEmpty()
            OptionCategory(
                context.getString(title),
                icon,
                context.getString(summary),
                options.map { option(it, errors) },
                waiting = options.any { it in changed },
                needsShrimpl = !app.shrimplInstalled && options.any { it.rebuild || (it == AppOption.CUSTOM_HEADER_COLOR && profile.headerMode == HeaderMode.CUSTOM) },
            )
        }
    }

    private fun AppOptionGroup.words(): Triple<Int, Int, Int> = when (this) {
        AppOptionGroup.GENERAL -> Triple(R.string.option_section_general, R.drawable.ic_section_identity, R.string.option_section_general_summary)
        AppOptionGroup.PAGE -> Triple(R.string.option_section_page, R.drawable.ic_section_page, R.string.option_section_page_summary)
        AppOptionGroup.BLOCKING -> Triple(R.string.option_section_blocking, R.drawable.ic_section_blocking, R.string.option_section_blocking_summary)
        AppOptionGroup.MENU -> Triple(R.string.option_section_menu, R.drawable.ic_section_menu, R.string.option_section_menu_summary)
        AppOptionGroup.PERMISSIONS ->
            Triple(R.string.option_section_permissions, R.drawable.ic_section_permissions, R.string.option_section_permissions_summary)
        AppOptionGroup.POWER -> Triple(R.string.option_section_power, R.drawable.ic_section_power, R.string.option_section_power_summary)
        AppOptionGroup.WINDOW -> Triple(R.string.option_section_window, R.drawable.ic_section_window, R.string.option_section_window_summary)
    }

    /** [option] as it is set, or as it will be once rebuilt, with what a change does. */
    private fun option(option: AppOption, errors: Map<String, String>): PanelOption {
        val wanted = wanted
        return when (option) {
            AppOption.NAME -> text(option, R.string.option_name, wanted.name, errors["name"]) { profile, value -> profile.copy(name = value) }
            AppOption.ADDRESS -> text(option, R.string.option_address, wanted.startUrl, errors["startUrl"], uri = true) { profile, value -> profile.copy(startUrl = value) }
            AppOption.DOMAINS -> {
                val title = context.getString(R.string.option_domains)
                dialog(label(option, title, wanted.internalDomains.joinToString(", "), errors["internalDomains"])) { context, done ->
                    OptionDialogs.domains(context, title, wanted.internalDomains) { domains ->
                        queue { it.copy(internalDomains = domains) }
                        done()
                    }
                }
            }
            AppOption.ICON -> OptionOpener(
                label(option, context.getString(R.string.option_icon), context.getString(R.string.option_icon_detail)),
                OptionOpener.End.Icon(R.drawable.ic_menu_open_link),
            ) { _, _ -> openEditPage(headerColor = false) }

            AppOption.SITE_LAYOUT -> menu(
                option, R.string.option_site_layout, SITE_LAYOUTS, app.siteLayout,
                listOf(R.string.option_site_layout_desktop, R.string.option_site_layout_mobile),
                listOf(R.string.option_site_layout_desktop_detail, R.string.option_site_layout_mobile_detail),
            ) { LiveChanges(userAgentMode = it) }
            AppOption.ZOOM -> OptionZoom(label(option, R.string.option_zoom, R.string.option_zoom_detail), app.zoom, app::zoomBy)
            AppOption.HEADER_COLOR -> menu(
                option, R.string.option_header_color, HeaderMode.entries, profile.headerMode,
                listOf(R.string.option_header_system, R.string.option_header_dynamic, R.string.option_header_custom),
                listOf(R.string.option_header_system_detail, R.string.option_header_dynamic_detail, R.string.option_header_custom_detail),
            ) { LiveChanges(headerMode = it) }
            AppOption.CUSTOM_HEADER_COLOR -> {
                val custom = profile.headerMode == HeaderMode.CUSTOM
                val label = OptionLabel(
                    context.getString(R.string.option_custom_header),
                    if (custom) profile.headerColor else context.getString(R.string.option_custom_header_needs),
                    enabled = custom && app.shrimplInstalled,
                )
                OptionOpener(label, OptionOpener.End.Swatch(profile.headerColor.toColorInt())) { _, _ -> openEditPage(headerColor = true) }
            }
            AppOption.DARK_MODE -> switch(option, R.string.option_dark_mode, R.string.option_dark_mode_detail, profile.darkMode.isOn()) { live(LiveChanges(darkMode = DarkMode.of(it))) }
            AppOption.PULL_TO_REFRESH ->
                switch(option, R.string.option_pull_to_refresh, R.string.option_pull_to_refresh_detail, app.pullsToRefresh) { live(LiveChanges(pullToRefresh = it)) }

            AppOption.AD_BLOCKING -> menu(
                option, R.string.option_ad_blocking, AD_BLOCKING_LEVELS, profile.adBlocking,
                listOf(R.string.option_ad_blocking_off, R.string.option_ad_blocking_standard, R.string.option_ad_blocking_strict),
                listOf(R.string.option_ad_blocking_off_detail, R.string.option_ad_blocking_standard_detail, R.string.option_ad_blocking_strict_detail),
            ) { LiveChanges(adBlocking = it) }
            AppOption.APP_BANNERS ->
                switch(option, R.string.option_app_banners, R.string.option_app_banners_detail, profile.hideAppBanners) { live(LiveChanges(hideAppBanners = it)) }
            AppOption.HIDDEN_ELEMENTS -> OptionHiddenElements(profile.hiddenElements) { element ->
                live(LiveChanges(hiddenElements = HiddenElements.remove(profile.hiddenElements, element.selector)))
            }

            AppOption.MICROPHONE -> switch(option, R.string.option_microphone, R.string.option_microphone_detail, wanted.allowMicrophone) { on -> queue { it.copy(allowMicrophone = on) } }
            AppOption.CAMERA -> switch(option, R.string.option_camera, R.string.option_camera_detail, wanted.allowCamera) { on -> queue { it.copy(allowCamera = on) } }
            AppOption.NOTIFICATIONS ->
                switch(option, R.string.option_notifications, R.string.option_notifications_detail, wanted.allowNotifications) { on -> queue { it.copy(allowNotifications = on) } }
            AppOption.LOCATION -> switch(option, R.string.option_location, R.string.option_location_detail, wanted.allowLocation) { on -> queue { it.copy(allowLocation = on) } }

            AppOption.STAY_CONNECTED ->
                switch(option, R.string.option_stay_connected, R.string.option_stay_connected_detail, wanted.stayConnected) { on -> queue { it.copy(stayConnected = on) } }
            // Without Stay connected a hidden app is paused anyway, so this waits, greyed, for it, as on the edit page (R1.6).
            AppOption.PAUSE_SCREEN_OFF -> switch(
                option,
                R.string.option_pause_screen_off,
                if (wanted.stayConnected) R.string.option_pause_screen_off_detail else R.string.option_pause_screen_off_needs,
                profile.pauseWhenScreenOff,
                enabled = wanted.stayConnected,
            ) { live(LiveChanges(pauseWhenScreenOff = it)) }
            AppOption.PAUSE_POWER_SAVE ->
                switch(option, R.string.option_pause_power_save, R.string.option_pause_power_save_detail, profile.pauseOnPowerSave) { live(LiveChanges(pauseOnPowerSave = it)) }

            AppOption.MULTI_WINDOW ->
                switch(option, R.string.option_multi_window, R.string.option_multi_window_detail, wanted.enableMultiWindow) { on -> queue { it.copy(enableMultiWindow = on) } }
            AppOption.DEFAULT_WINDOW -> size(option, R.string.option_window_default, wanted.defaultWindowDp, errors["defaultWindowDp"]) { profile, size -> profile.copy(defaultWindowDp = size) }
            AppOption.MIN_WINDOW -> size(option, R.string.option_window_min, wanted.minWindowDp, errors["minWindowDp"]) { profile, size -> profile.copy(minWindowDp = size) }
        }
    }

    private fun live(changes: LiveChanges) = app.change(changes)

    private fun openEditPage(headerColor: Boolean): Nothing? {
        app.openShrimpl(AppOptionsSync.METHOD_EDIT, bundleOf(AppOptionsSync.KEY_HEADER_COLOR to headerColor))
        return null
    }

    // ----- Kinds of settings -----

    /** [option]'s words. One that needs a rebuild has its mark, and can't be changed without Shrimpl to rebuild it. */
    private fun label(option: AppOption, title: String, description: String, error: String? = null, enabled: Boolean = true): OptionLabel {
        val mark = when {
            !option.rebuild -> RebuildMark.NONE
            option in prefs.waiting.options -> RebuildMark.WAITING
            else -> RebuildMark.REQUIRED
        }
        return OptionLabel(title, description, mark, enabled && (!option.rebuild || app.shrimplInstalled), error)
    }

    private fun label(option: AppOption, @StringRes title: Int, @StringRes description: Int, enabled: Boolean = true) =
        label(option, context.getString(title), context.getString(description), enabled = enabled)

    private fun switch(option: AppOption, @StringRes title: Int, @StringRes description: Int, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
        OptionSwitch(label(option, title, description, enabled), on, onChange)

    /** A live choice of [values], now [value], each with its label and what it does. */
    private fun <T> menu(option: AppOption, @StringRes title: Int, values: List<T>, value: T, labels: List<Int>, details: List<Int>, change: (T) -> LiveChanges): OptionMenu {
        // A profile may hold a value the menu doesn't offer, such as a layout of Auto.
        val selected = values.indexOf(value).coerceAtLeast(0)
        return OptionMenu(label(option, title, details[selected]), labels.map(context::getString), selected) { live(change(values[it])) }
    }

    private fun dialog(label: OptionLabel, @DrawableRes end: Int? = R.drawable.ic_chevron_right, show: (Context, () -> Unit) -> Dialog) =
        OptionOpener(label, end?.let(OptionOpener.End::Icon) ?: OptionOpener.End.None, show)

    private fun text(option: AppOption, @StringRes title: Int, value: String, error: String?, uri: Boolean = false, change: (Profile, String) -> Profile): OptionOpener {
        val name = context.getString(title)
        return dialog(label(option, name, value, error), end = null) { context, done ->
            OptionDialogs.text(context, name, value, uri) { typed ->
                queue { change(it, typed) }
                done()
            }
        }
    }

    private fun size(
        option: AppOption,
        @StringRes title: Int,
        size: WindowSize,
        error: String?,
        change: (Profile, WindowSize) -> Profile,
    ): OptionOpener {
        val name = context.getString(title)
        return dialog(label(option, name, context.getString(R.string.option_window_size, size.width, size.height), error)) { context, done ->
            OptionDialogs.size(context, name, size) { typed ->
                queue { change(it, typed) }
                done()
            }
        }
    }

    private companion object {
        /** The Ad blocking menu's values, in order: Off, Standard, Strict. */
        val AD_BLOCKING_LEVELS = listOf(AdBlocking.OFF, AdBlocking.ADS, AdBlocking.ADS_AND_TRACKERS)

        /** Site layout's values, in the order Shrimpl's edit page lists them. */
        val SITE_LAYOUTS = listOf(UaMode.DESKTOP, UaMode.MOBILE)
    }
}
