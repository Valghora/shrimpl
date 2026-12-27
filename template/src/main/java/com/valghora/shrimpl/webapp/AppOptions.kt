package com.valghora.shrimpl.webapp

import android.content.Context
import androidx.annotation.DrawableRes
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

    /** The settings, whose last one leaves for [onHiddenElements]. */
    fun all(onHiddenElements: () -> Unit): List<PanelOption> = listOfNotNull(
        OptionZoom(context.getString(R.string.option_zoom), R.drawable.ic_option_zoom, app.zoom, app::zoomBy),
        OptionSwitch(context.getString(R.string.option_dark_mode), R.drawable.ic_option_dark_mode, profile.darkMode.isOn()) { app.change(LiveChanges(darkMode = DarkMode.of(it))) },
        OptionSwitch(context.getString(R.string.option_pull_to_refresh), R.drawable.ic_option_pull_to_refresh, app.pullsToRefresh) { app.change(LiveChanges(pullToRefresh = it)) },
        if (app.offersSiteLayout) {
            val icon = if (app.siteLayout == UaMode.DESKTOP) R.drawable.ic_option_desktop else R.drawable.ic_option_mobile
            menu(
                R.string.option_site_layout, icon, SITE_LAYOUTS, app.siteLayout,
                listOf(R.string.option_site_layout_desktop, R.string.option_site_layout_mobile),
            ) { LiveChanges(userAgentMode = it) }
        } else {
            null
        },
        menu(
            R.string.option_ad_blocking, R.drawable.ic_option_ad_blocking, AD_BLOCKING_LEVELS, profile.adBlocking,
            listOf(R.string.option_off, R.string.option_ad_blocking_standard, R.string.option_ad_blocking_strict),
        ) { LiveChanges(adBlocking = it) },
        OptionLink(context.getString(R.string.hidden_elements), R.drawable.ic_menu_hide_element, onHiddenElements),
    )

    /** Whether All settings can open Shrimpl. */
    val shrimplInstalled: Boolean get() = app.shrimplInstalled

    /** Opens this app's settings in Shrimpl. */
    fun openShrimpl() = app.openShrimpl()

    /** A choice of [values], now [value], each with its label. */
    private fun <T> menu(@StringRes title: Int, @DrawableRes icon: Int, values: List<T>, value: T, labels: List<Int>, change: (T) -> LiveChanges): OptionMenu {
        // A profile may hold a value the menu doesn't offer, such as a layout of Auto.
        val selected = values.indexOf(value).coerceAtLeast(0)
        return OptionMenu(context.getString(title), icon, labels.map(context::getString), selected) { app.change(change(values[it])) }
    }

    private companion object {
        /** The Ad blocking menu's values, in order: Off, Standard, Strict. */
        val AD_BLOCKING_LEVELS = listOf(AdBlocking.OFF, AdBlocking.ADS, AdBlocking.ADS_AND_TRACKERS)

        /** Site layout's values, in the order Shrimpl's edit page lists them. */
        val SITE_LAYOUTS = listOf(UaMode.DESKTOP, UaMode.MOBILE)
    }
}
