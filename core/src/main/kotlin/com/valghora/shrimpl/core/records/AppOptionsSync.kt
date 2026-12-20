package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.profile.Profile

/**
 * What a web app's App options panel (docs/TEMPLATE_SPEC.md T5.8) tells the Shrimpl that built it, so
 * the app's edit page shows the same settings (docs/SHRIMPL_SPEC.md R11.9). Both sides use these names.
 */
object AppOptionsSync {
    /** The intent action Shrimpl's App options provider answers to, so a web app can find it. */
    const val ACTION = "com.valghora.shrimpl.action.APP_OPTIONS"

    /** The provider call that carries a change. */
    const val METHOD = "app_options"

    /** The Desktop site switch (T6.11): on is the Desktop user agent, off is Mobile. */
    const val KEY_DESKTOP_SITE = "desktop_site"

    /** The Context menu switch (T5.5). */
    const val KEY_LINK_MENU = "link_menu"

    /** The Ad blocking choice (T6.19), and [LiveSettings.adBlocking], as the [AdBlocking] name. */
    const val KEY_AD_BLOCKING = "ad_blocking"

    /** The live-settings answer's key for a list's version (R15.3), followed by the list's id. */
    const val KEY_LIST_VERSION = "list_version_"

    /** The Dark mode switch (T6.21), and [LiveSettings.darkMode], as the [DarkMode] name. */
    const val KEY_DARK_MODE = "dark_mode"

    /** The Hide app banners switch (T6.22), and [LiveSettings.hideAppBanners]. */
    const val KEY_APP_BANNERS = "app_banners"

    /**
     * The Pull to refresh switch (T5.12), and [LiveSettings.pullToRefresh]. Shrimpl leaves it out of
     * its answer while the profile has no choice, so the app follows the input connected.
     */
    const val KEY_PULL_TO_REFRESH = "pull_to_refresh"

    /**
     * What Hide element left hidden (T5.10), and [LiveSettings.hiddenElements]: the whole list, as
     * [com.valghora.shrimpl.core.adblock.HiddenElements.encode] writes it.
     */
    const val KEY_HIDDEN_ELEMENTS = "hidden_elements"

    /** The path, under the provider's authority, of a list's file (R15.3), followed by the list's id. */
    const val LIST_PATH = "adblock"

    /** The answer's key: whether this Shrimpl built the caller and saved the change. */
    const val KEY_SAVED = "saved"

    /** The provider call a web app makes for its live settings ([LiveSettings]); the answer holds them. */
    const val METHOD_SETTINGS = "live_settings"

    /** [LiveSettings.userAgentMode], as the [UaMode] name. */
    const val KEY_USER_AGENT_MODE = "user_agent_mode"

    /**
     * Run in background, which Stay connected replaced (T8.5). Apps built before it read no answer
     * without this key, so Shrimpl still sends it, always false: they pause when hidden.
     */
    const val KEY_KEEP_ALIVE = "keep_alive"

    /** [LiveSettings.pauseWhenScreenOff]; an older Shrimpl doesn't send it. */
    const val KEY_PAUSE_SCREEN_OFF = "pause_screen_off"

    /** [LiveSettings.pauseOnPowerSave]. */
    const val KEY_PAUSE_POWER_SAVE = "pause_power_save"

    /**
     * [profile] with the panel's switches and the hidden elements applied; a null leaves its setting as
     * it is.
     */
    fun apply(
        profile: Profile,
        desktopSite: Boolean?,
        linkMenu: Boolean?,
        adBlocking: AdBlocking? = null,
        darkMode: DarkMode? = null,
        appBanners: Boolean? = null,
        hiddenElements: List<HiddenElement>? = null,
        pullToRefresh: Boolean? = null,
    ): Profile = profile.copy(
        userAgentMode = when (desktopSite) {
            true -> UaMode.DESKTOP
            false -> UaMode.MOBILE
            null -> profile.userAgentMode
        },
        nativeContextMenu = linkMenu ?: profile.nativeContextMenu,
        adBlocking = adBlocking ?: profile.adBlocking,
        darkMode = darkMode ?: profile.darkMode,
        hideAppBanners = appBanners ?: profile.hideAppBanners,
        hiddenElements = hiddenElements ?: profile.hiddenElements,
        pullToRefresh = pullToRefresh ?: profile.pullToRefresh,
    )
}

/**
 * The settings Shrimpl can change in an installed web app without a rebuild (docs/SHRIMPL_SPEC.md
 * R11.10): the edit page's Behavior section. The app reads them from the profile while it runs, so it
 * takes new ones when it comes back to the front (docs/TEMPLATE_SPEC.md T5.9). Everything else lives in
 * the APK (its manifest, resources or the profile read once at start) and needs a rebuild.
 */
data class LiveSettings(
    val userAgentMode: UaMode,
    val nativeContextMenu: Boolean,
    val pauseWhenScreenOff: Boolean,
    val pauseOnPowerSave: Boolean,
    val adBlocking: AdBlocking = AdBlocking.OFF,
    val darkMode: DarkMode = DarkMode.LIGHT,
    val hideAppBanners: Boolean = false,
    val hiddenElements: List<HiddenElement> = emptyList(),
    /** Null: no choice yet, so the app follows the input connected (T5.12). */
    val pullToRefresh: Boolean? = null,
) {
    /** [profile] with these settings. */
    fun applyTo(profile: Profile): Profile = profile.copy(
        userAgentMode = userAgentMode,
        nativeContextMenu = nativeContextMenu,
        pauseWhenScreenOff = pauseWhenScreenOff,
        pauseOnPowerSave = pauseOnPowerSave,
        adBlocking = adBlocking,
        darkMode = darkMode,
        hideAppBanners = hideAppBanners,
        hiddenElements = hiddenElements,
        pullToRefresh = pullToRefresh,
    )

    companion object {
        /** [profile]'s live settings. */
        fun of(profile: Profile) = LiveSettings(
            profile.userAgentMode,
            profile.nativeContextMenu,
            profile.pauseWhenScreenOff,
            profile.pauseOnPowerSave,
            profile.adBlocking,
            profile.darkMode,
            profile.hideAppBanners,
            profile.hiddenElements,
            profile.pullToRefresh,
        )

        /**
         * Whether going from the [built] profile to the [edited] one needs a rebuild: true when anything
         * but the live settings changed (R11.10).
         */
        fun needsRebuild(built: Profile, edited: Profile): Boolean = of(edited).applyTo(built) != edited
    }
}
