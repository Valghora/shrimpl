package com.valghora.shrimpl.webapp

import android.content.Context
import androidx.annotation.StringRes
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.adblock.HiddenElements
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.LiveChanges

/**
 * The settings App options shows (docs/TEMPLATE_SPEC.md T5.8), read from the app as it is now. A change goes to the app
 * ([App.change]) at once; everything else about the app is set in Shrimpl, which All settings opens.
 */
class AppOptions(private val context: Context, private val app: App) {
    /** What App options reads from the window it is in and does to it. */
    interface App {
        /** Whether this app lets the user pick the site's layout (T6.11). */
        val offersSiteLayout: Boolean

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

        /** Opens this app's settings in Shrimpl (docs/SHRIMPL_SPEC.md R11.11). */
        fun openShrimpl()
    }

    private val profile: Profile get() = WebApp.profile

    /** What the user hid (T5.10), oldest first. */
    val hiddenElements: List<HiddenElement> get() = profile.hiddenElements

    /** Shows [element] again (T5.11). */
    fun showAgain(element: HiddenElement) = app.change(LiveChanges(hiddenElements = HiddenElements.remove(hiddenElements, element.selector)))

    /** The settings, whose last two rows leave for [onHiddenElements] and [onAllSettings]. */
    fun sections(onHiddenElements: () -> Unit, onAllSettings: () -> Unit): List<OptionSection> = listOf(
        OptionSection(
            OptionHeading(context.getString(R.string.option_section_page), R.drawable.ic_section_page),
            listOfNotNull(
                if (app.offersSiteLayout) {
                    menu(
                        R.string.option_site_layout, SITE_LAYOUTS, app.siteLayout,
                        listOf(R.string.option_site_layout_desktop, R.string.option_site_layout_mobile),
                    ) { LiveChanges(userAgentMode = it) }
                } else {
                    null
                },
                OptionZoom(label(R.string.option_zoom), app.zoom, app::zoomBy),
                OptionSwitch(label(R.string.option_dark_mode), profile.darkMode.isOn()) { app.change(LiveChanges(darkMode = DarkMode.of(it))) },
                OptionSwitch(label(R.string.option_pull_to_refresh), app.pullsToRefresh) { app.change(LiveChanges(pullToRefresh = it)) },
            ),
        ),
        OptionSection(
            OptionHeading(context.getString(R.string.option_section_blocking), R.drawable.ic_section_blocking),
            listOf(
                menu(
                    R.string.option_ad_blocking, AD_BLOCKING_LEVELS, profile.adBlocking,
                    listOf(R.string.option_ad_blocking_off, R.string.option_ad_blocking_standard, R.string.option_ad_blocking_strict),
                ) { LiveChanges(adBlocking = it) },
                OptionLink(label(R.string.hidden_elements), R.drawable.ic_chevron_right, onHiddenElements),
            ),
        ),
        OptionSection(heading = null, listOf(OptionLink(allSettings(), R.drawable.ic_menu_open_link, onAllSettings))),
    )

    /** Opens this app's settings in Shrimpl. */
    fun openShrimpl() = app.openShrimpl()

    private fun allSettings(): OptionLabel {
        val title = context.getString(R.string.option_all_settings)
        return if (app.shrimplInstalled) OptionLabel(title) else OptionLabel(title, context.getString(R.string.option_all_settings_needs), enabled = false)
    }

    private fun label(@StringRes title: Int) = OptionLabel(context.getString(title))

    /** A choice of [values], now [value], each with its label. */
    private fun <T> menu(@StringRes title: Int, values: List<T>, value: T, labels: List<Int>, change: (T) -> LiveChanges): OptionMenu {
        // A profile may hold a value the menu doesn't offer, such as a layout of Auto.
        val selected = values.indexOf(value).coerceAtLeast(0)
        return OptionMenu(label(title), labels.map(context::getString), selected) { app.change(change(values[it])) }
    }

    private companion object {
        /** The Ad blocking menu's values, in order: Off, Standard, Strict. */
        val AD_BLOCKING_LEVELS = listOf(AdBlocking.OFF, AdBlocking.ADS, AdBlocking.ADS_AND_TRACKERS)

        /** Site layout's values, in the order Shrimpl's edit page lists them. */
        val SITE_LAYOUTS = listOf(UaMode.DESKTOP, UaMode.MOBILE)
    }
}
