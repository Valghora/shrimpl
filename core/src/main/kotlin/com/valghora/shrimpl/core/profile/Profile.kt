package com.valghora.shrimpl.core.profile

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.Modifier
import com.valghora.shrimpl.core.ShortcutSpec
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One site's settings, stored by Shrimpl and read by the web app at launch from
 * `assets/shrimpl/profile.json` (docs/SHRIMPL_SPEC.md R7.1, R11.1). Check a profile with [ProfileValidator] before using it.
 */
@Serializable
data class Profile(
    val schemaVersion: Int = SCHEMA_VERSION,
    /** Launcher label and task name. */
    val name: String,
    /** Lowercase letters and digits, starting with a letter; fixed when the web app is created. */
    val appId: String,
    val startUrl: String,
    /** Hosts that load inside the app; each also matches its subdomains. */
    val internalDomains: List<String>,
    /** Sign-in hosts that also load inside the app. */
    val oauthDomains: List<String> = DEFAULT_OAUTH_DOMAINS,
    val userAgentMode: UaMode = UaMode.AUTO,
    /** Used verbatim when non-empty; turns off the store-redirect fallback and the UA toggle. */
    val userAgentOverride: String = "",
    val uaStoreRedirectFallback: Boolean = true,
    val uaUserToggle: Boolean = true,
    /** Adaptive icon background; also the notification accent color. */
    val iconBackground: String,
    /** The glyph color: `#RRGGBB`, or [AUTO] for white or black, whichever contrasts better with [iconBackground]. */
    val iconForeground: String = DEFAULT_ICON_FOREGROUND,
    /** Where the window, caption bar and system bar colors come from; a live setting (R11.10). */
    val headerMode: HeaderMode = HeaderMode.DYNAMIC,
    /** The header color for [HeaderMode.CUSTOM], `#RRGGBB`; kept when another mode is chosen; a live setting (R11.10). */
    val headerColor: String = DEFAULT_HEADER_COLOR,
    val allowMicrophone: Boolean = false,
    val allowCamera: Boolean = false,
    val allowNotifications: Boolean = true,
    /** The page may ask for the device's location (precise or approximate, as the user allows). */
    val allowLocation: Boolean = false,
    val allowProtectedMedia: Boolean = false,
    val enableMultiWindow: Boolean = false,
    /**
     * Stay connected (T8.5): a foreground service keeps the app running while it is open, so a hidden
     * window keeps its connections; the builder keeps its permissions only when on (R7.3).
     */
    val stayConnected: Boolean = false,
    /** With [stayConnected], the page still pauses when every display is off (T8.3); a live setting (R11.10). */
    val pauseWhenScreenOff: Boolean = true,
    val pauseOnPowerSave: Boolean = false,
    /** Network ad blocking (T6.19); a live setting (R11.10). */
    val adBlocking: AdBlocking = AdBlocking.OFF,
    /** Dark mode (T6.21); a live setting (R11.10). */
    val darkMode: DarkMode = DarkMode.LIGHT,
    /** Hide app banners (T6.22); a live setting (R11.10). */
    val hideAppBanners: Boolean = false,
    /**
     * Pull to refresh (T5.12); a live setting (R11.10). Null until the user sets it: the app then follows
     * the input connected ([pullToRefreshOn]), so an existing app and a new one both start from it.
     */
    val pullToRefresh: Boolean? = null,
    /**
     * What the user hid with Hide element (T5.10), on every site of the app, oldest first; a live
     * setting (R11.10).
     */
    val hiddenElements: List<HiddenElement> = emptyList(),
    /** The context menu as the user arranged it (T5.13); a live setting (R11.10). */
    val menu: MenuLayout = MenuLayout(),
    val defaultWindowDp: WindowSize = WindowSize(1280, 800),
    val minWindowDp: WindowSize = DEFAULT_MIN_WINDOW,
    /** The site's own shortcuts, listed in the Keyboard Shortcuts Helper; the keys still reach the page. */
    val appShortcuts: List<ShortcutSpec> = emptyList(),
    /** Opens a new window (needs [enableMultiWindow]). */
    val newWindowShortcut: KeyCombo? = null,
) {
    /**
     * This profile as a new app starts (docs/SHRIMPL_SPEC.md R3.3): Standard ad blocking, Dark mode
     * off, Hide app banners on and Pause in battery saver on. Kept apart from the field defaults, which stored profiles written before those fields
     * existed decode with, so an existing app never changes on its own.
     */
    fun forNewApp(): Profile =
        copy(adBlocking = AdBlocking.ADS, darkMode = DarkMode.LIGHT, hideAppBanners = true, pauseOnPowerSave = true)

    /**
     * Whether pull to refresh is on (T5.12): the user's choice, else on unless a mouse or trackpad is
     * connected ([finePointer]).
     */
    fun pullToRefreshOn(finePointer: Boolean): Boolean = pullToRefresh ?: pullToRefreshFor(finePointer)

    companion object {
        const val SCHEMA_VERSION = 1
        const val AUTO = "auto"
        /** The `headerColor` value that meant [HeaderMode.SYSTEM] before header modes existed. */
        const val SYSTEM = "system"
        const val DEFAULT_HEADER_COLOR = "#202124"
        const val DEFAULT_ICON_FOREGROUND = "#FFFFFF"
        val DEFAULT_MIN_WINDOW = WindowSize(400, 500)

        /**
         * Pull to refresh where the user hasn't chosen (T5.12), from the input, as the adaptive guidance
         * decides (pointer precision, never the device type): off while a mouse or trackpad is connected
         * ([finePointer]), as on a Googlebook, and on with touch alone, as on a phone or tablet.
         */
        fun pullToRefreshFor(finePointer: Boolean): Boolean = !finePointer
        val DEFAULT_OAUTH_DOMAINS = listOf(
            "accounts.google.com",
            "appleid.apple.com",
            "github.com",
            "login.microsoftonline.com",
            "login.live.com",
        )
    }
}

/** How the web app colors its header (window background, caption bar and system bars). */
@Serializable
enum class HeaderMode {
    /** The system's surface color for the current light or dark theme. */
    @SerialName("system") SYSTEM,

    /**
     * The site's own colors: on phones and other windows without a caption bar, the status bar takes
     * the color at the top of the page and the navigation bar the color at the bottom. Desktop
     * windows (with a caption bar) use the system color.
     */
    @SerialName("dynamic") DYNAMIC,

    /** [Profile.headerColor]. */
    @SerialName("custom") CUSTOM,
}

/** A window size in dp. */
@Serializable
data class WindowSize(val width: Int, val height: Int)

/** A key and its modifiers; [key] is an Android `KEYCODE_` name. */
@Serializable
data class KeyCombo(val key: String, val modifiers: Set<Modifier> = emptySet())
