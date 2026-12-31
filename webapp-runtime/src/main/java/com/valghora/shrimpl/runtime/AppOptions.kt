package com.valghora.shrimpl.runtime

import android.content.Context
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.adblock.HiddenElements
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.LiveChanges

/**
 * The settings App options shows (docs/TEMPLATE_SPEC.md T5.8), read from the app as it is now. A change goes to the app
 * ([App.change]) at once; everything else about the app is set in Shrimpl, which All settings opens.
 */
class AppOptions(private val context: Context, private val app: App) {
    /** What App options reads from the window it is in and does to it. */
    interface App {
        /** The site and its settings as they are now. */
        val profile: Profile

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

    private val profile: Profile get() = app.profile

    /** What the user hid (T5.10), oldest first. */
    val hiddenElements: List<HiddenElement> get() = profile.hiddenElements

    /** Shows [element] again (T5.11). */
    fun showAgain(element: HiddenElement) = app.change(LiveChanges(hiddenElements = HiddenElements.remove(hiddenElements, element.selector)))

    /** The context menu as it is arranged (T5.13). */
    val menu: MenuLayout get() = profile.menu

    /** Arranges the context menu as [layout] (T5.13). */
    fun arrange(layout: MenuLayout) {
        if (layout != menu) app.change(LiveChanges(menu = layout))
    }

    /** The settings, whose last two leave for [onHiddenElements] and [onMenu]. */
    fun all(onHiddenElements: () -> Unit, onMenu: () -> Unit): List<PanelOption> = listOfNotNull(
        OptionZoom(context.getString(R.string.site_option_zoom), R.drawable.site_ic_option_zoom, app.zoom, app::zoomBy),
        if (app.offersSiteLayout) {
            val icon = if (app.siteLayout == UaMode.DESKTOP) R.drawable.site_ic_option_desktop else R.drawable.site_ic_option_mobile
            val labels = listOf(R.string.site_option_site_layout_desktop, R.string.site_option_site_layout_mobile).map(context::getString)
            OptionCycle(context.getString(R.string.site_option_site_layout), icon, labels, SITE_LAYOUTS.place(app.siteLayout)) { app.change(LiveChanges(userAgentMode = SITE_LAYOUTS[it])) }
        } else {
            null
        },
        OptionSwitch(context.getString(R.string.site_option_pull_to_refresh), R.drawable.site_ic_option_pull_to_refresh, app.pullsToRefresh) { app.change(LiveChanges(pullToRefresh = it)) },
        OptionSwitch(context.getString(R.string.site_option_dark_mode), R.drawable.site_ic_option_dark_mode, profile.darkMode.isOn()) { app.change(LiveChanges(darkMode = DarkMode.of(it))) },
        OptionCycle(
            context.getString(R.string.site_option_ad_blocking), R.drawable.site_ic_option_ad_blocking,
            listOf(R.string.site_option_off, R.string.site_option_ad_blocking_standard, R.string.site_option_ad_blocking_strict).map(context::getString),
            AD_BLOCKING_LEVELS.place(profile.adBlocking),
        ) { app.change(LiveChanges(adBlocking = AD_BLOCKING_LEVELS[it])) },
        OptionLink(context.getString(R.string.site_hidden_elements), R.drawable.site_ic_menu_hide_element, onHiddenElements),
        OptionLink(context.getString(R.string.site_menu), R.drawable.site_ic_option_menu, onMenu),
    )

    /** Whether All settings can open Shrimpl. */
    val shrimplInstalled: Boolean get() = app.shrimplInstalled

    /** Opens this app's settings in Shrimpl. */
    fun openShrimpl() = app.openShrimpl()

    /** Where [value] is; a profile may hold one that isn't offered, such as a layout of Auto, which shows as the first. */
    private fun <T> List<T>.place(value: T): Int = indexOf(value).coerceAtLeast(0)

    private companion object {
        /** Ad blocking's values, in the order its tile steps through: Off, Standard, Strict. */
        val AD_BLOCKING_LEVELS = listOf(AdBlocking.OFF, AdBlocking.ADS, AdBlocking.ADS_AND_TRACKERS)

        /** Site layout's values, in the order its tile steps through, which is that of Shrimpl's edit page. */
        val SITE_LAYOUTS = listOf(UaMode.DESKTOP, UaMode.MOBILE)
    }
}
