package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.Profile
import kotlinx.serialization.Serializable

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

    /**
     * The Context menu setting, which is gone: the app's menu is always on (T5.5). Apps built while it
     * existed read no answer without this key, so Shrimpl still sends it, always true.
     */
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

    /** The Header color choice (T3.3), and [LiveSettings.headerMode], as the [HeaderMode] name. */
    const val KEY_HEADER_MODE = "header_mode"

    /** [LiveSettings.headerColor]; the app shows it, and Shrimpl's color dialog or a restored backup sets it. */
    const val KEY_HEADER_COLOR = "header_color"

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

    /**
     * The Pause when the screen is off switch (T8.3), and [LiveSettings.pauseWhenScreenOff]; an older Shrimpl doesn't
     * send it.
     */
    const val KEY_PAUSE_SCREEN_OFF = "pause_screen_off"

    /** The Pause in battery saver switch (T8.3), and [LiveSettings.pauseOnPowerSave]. */
    const val KEY_PAUSE_POWER_SAVE = "pause_power_save"

    /**
     * The provider call that asks for Shrimpl's rebuild page (docs/SHRIMPL_SPEC.md R11.11), with the
     * changes waiting for a rebuild in [KEY_CHANGES]; the answer has the page in [KEY_SCREEN].
     */
    const val METHOD_REBUILD = "rebuild"

    /**
     * The changes waiting for a rebuild, as [RebuildChanges.encode] writes them. The app also sends them
     * with [METHOD] and [METHOD_SETTINGS], so a backup made in Shrimpl has them (R11.12).
     */
    const val KEY_CHANGES = "changes"

    /**
     * Which restore in Shrimpl [KEY_CHANGES] is of (R11.12). The answer to [METHOD_SETTINGS] has both until
     * the app has sent the same number back with [METHOD].
     */
    const val KEY_RESTORED = "restored"

    /**
     * The provider call that asks for Shrimpl's list of apps to back up, or with [KEY_RESTORE] true to
     * restore (R11.12); the answer has the page in [KEY_SCREEN]. With [KEY_SHRIMPL] true it is for Shrimpl's own
     * settings instead.
     */
    const val METHOD_BACKUP = "backup"
    const val KEY_RESTORE = "restore"
    const val KEY_SHRIMPL = "shrimpl"

    /**
     * The provider call that asks for the app's edit page in Shrimpl (R11.11), for what only Shrimpl can
     * edit: the icon, and with [KEY_HEADER_COLOR] true the custom header color, whose dialog then opens.
     */
    const val METHOD_EDIT = "edit"

    /** The answer's key: the `PendingIntent` that opens the page asked for. */
    const val KEY_SCREEN = "screen"
}

/**
 * What App options changed of the live settings (docs/TEMPLATE_SPEC.md T5.8); a null is unchanged. The
 * app keeps them until Shrimpl answers, and sends them to it.
 */
@Serializable
data class LiveChanges(
    val userAgentMode: UaMode? = null,
    val headerMode: HeaderMode? = null,
    /** Only a restored backup changes it here (R11.12); App options opens Shrimpl's color dialog for it. */
    val headerColor: String? = null,
    val darkMode: DarkMode? = null,
    val pullToRefresh: Boolean? = null,
    val adBlocking: AdBlocking? = null,
    val hideAppBanners: Boolean? = null,
    val pauseWhenScreenOff: Boolean? = null,
    val pauseOnPowerSave: Boolean? = null,
    /** What is hidden (T5.10, T5.11): the whole list. */
    val hiddenElements: List<HiddenElement>? = null,
) {
    /** [profile] with these changes. */
    fun applyTo(profile: Profile): Profile = profile.copy(
        userAgentMode = userAgentMode ?: profile.userAgentMode,
        headerMode = headerMode ?: profile.headerMode,
        headerColor = headerColor ?: profile.headerColor,
        darkMode = darkMode ?: profile.darkMode,
        pullToRefresh = pullToRefresh ?: profile.pullToRefresh,
        adBlocking = adBlocking ?: profile.adBlocking,
        hideAppBanners = hideAppBanners ?: profile.hideAppBanners,
        pauseWhenScreenOff = pauseWhenScreenOff ?: profile.pauseWhenScreenOff,
        pauseOnPowerSave = pauseOnPowerSave ?: profile.pauseOnPowerSave,
        hiddenElements = hiddenElements ?: profile.hiddenElements,
    )

    /** These changes with [newer] ones over them. */
    operator fun plus(newer: LiveChanges) = LiveChanges(
        userAgentMode = newer.userAgentMode ?: userAgentMode,
        headerMode = newer.headerMode ?: headerMode,
        headerColor = newer.headerColor ?: headerColor,
        darkMode = newer.darkMode ?: darkMode,
        pullToRefresh = newer.pullToRefresh ?: pullToRefresh,
        adBlocking = newer.adBlocking ?: adBlocking,
        hideAppBanners = newer.hideAppBanners ?: hideAppBanners,
        pauseWhenScreenOff = newer.pauseWhenScreenOff ?: pauseWhenScreenOff,
        pauseOnPowerSave = newer.pauseOnPowerSave ?: pauseOnPowerSave,
        hiddenElements = newer.hiddenElements ?: hiddenElements,
    )

    /** These changes as the app stores them; [decode] reads them back. */
    fun encode(): String = CHANGES_JSON.encodeToString(serializer(), this)

    companion object {
        /** Every live setting as [profile] has it. */
        fun of(profile: Profile) = LiveChanges(
            userAgentMode = profile.userAgentMode,
            headerMode = profile.headerMode,
            headerColor = profile.headerColor,
            darkMode = profile.darkMode,
            pullToRefresh = profile.pullToRefresh,
            adBlocking = profile.adBlocking,
            hideAppBanners = profile.hideAppBanners,
            pauseWhenScreenOff = profile.pauseWhenScreenOff,
            pauseOnPowerSave = profile.pauseOnPowerSave,
            hiddenElements = profile.hiddenElements,
        )

        /** The live settings that [after] has and [before] doesn't. */
        fun between(before: Profile, after: Profile): LiveChanges {
            val old = of(before)
            return of(after).run {
                LiveChanges(
                    userAgentMode = userAgentMode.takeIf { it != old.userAgentMode },
                    headerMode = headerMode.takeIf { it != old.headerMode },
                    headerColor = headerColor.takeIf { it != old.headerColor },
                    darkMode = darkMode.takeIf { it != old.darkMode },
                    pullToRefresh = pullToRefresh.takeIf { it != old.pullToRefresh },
                    adBlocking = adBlocking.takeIf { it != old.adBlocking },
                    hideAppBanners = hideAppBanners.takeIf { it != old.hideAppBanners },
                    pauseWhenScreenOff = pauseWhenScreenOff.takeIf { it != old.pauseWhenScreenOff },
                    pauseOnPowerSave = pauseOnPowerSave.takeIf { it != old.pauseOnPowerSave },
                    hiddenElements = hiddenElements.takeIf { it != old.hiddenElements },
                )
            }
        }

        /**
         * What an Undo has to change in an app that has [now], to bring back [before] once [applied] took its place:
         * a setting changed since keeps its newer value.
         */
        fun undoing(before: Profile, applied: Profile, now: Profile): LiveChanges = between(now, between(applied, now).applyTo(before))

        /** What [encode] wrote, or no changes when [text] is null or isn't that. */
        fun decode(text: String?): LiveChanges = decodeChanges(text, serializer()) ?: LiveChanges()
    }
}

/**
 * The settings Shrimpl can change in an installed web app without a rebuild (docs/SHRIMPL_SPEC.md R11.10): the edit
 * page's Page, Blocking and Power sections without Stay connected. The app reads them from the profile while it runs,
 * so it takes new ones when it comes back to the front (docs/TEMPLATE_SPEC.md T5.9). Everything else lives in the APK
 * (its manifest, resources or the profile read once at start) and needs a rebuild.
 */
data class LiveSettings(
    val userAgentMode: UaMode,
    val pauseWhenScreenOff: Boolean,
    val pauseOnPowerSave: Boolean,
    val adBlocking: AdBlocking = AdBlocking.OFF,
    val darkMode: DarkMode = DarkMode.LIGHT,
    val hideAppBanners: Boolean = false,
    val hiddenElements: List<HiddenElement> = emptyList(),
    /** Null: no choice yet, so the app follows the input connected (T5.12). */
    val pullToRefresh: Boolean? = null,
    val headerMode: HeaderMode = HeaderMode.DYNAMIC,
    val headerColor: String = Profile.DEFAULT_HEADER_COLOR,
) {
    /** [profile] with these settings. */
    fun applyTo(profile: Profile): Profile = profile.copy(
        userAgentMode = userAgentMode,
        pauseWhenScreenOff = pauseWhenScreenOff,
        pauseOnPowerSave = pauseOnPowerSave,
        adBlocking = adBlocking,
        darkMode = darkMode,
        hideAppBanners = hideAppBanners,
        hiddenElements = hiddenElements,
        pullToRefresh = pullToRefresh,
        headerMode = headerMode,
        headerColor = headerColor,
    )

    companion object {
        /** [profile]'s live settings. */
        fun of(profile: Profile) = LiveSettings(
            profile.userAgentMode,
            profile.pauseWhenScreenOff,
            profile.pauseOnPowerSave,
            profile.adBlocking,
            profile.darkMode,
            profile.hideAppBanners,
            profile.hiddenElements,
            profile.pullToRefresh,
            profile.headerMode,
            profile.headerColor,
        )

        /**
         * Whether going from the [built] profile to the [edited] one needs a rebuild: true when anything
         * but the live settings changed (R11.10).
         */
        fun needsRebuild(built: Profile, edited: Profile): Boolean = of(edited).applyTo(built) != edited
    }
}
