package com.valghora.shrimpl.core

import com.valghora.shrimpl.core.adblock.HiddenElement
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Which site a web app asks for (T6.12): Auto picks desktop on large screens and PCs, mobile elsewhere. */
@Serializable
enum class UaMode {
    @SerialName("auto") AUTO,
    @SerialName("desktop") DESKTOP,
    @SerialName("mobile") MOBILE,
}

/**
 * Which lists a web app blocks with (docs/TEMPLATE_SPEC.md T6.19): EasyList for ads, and EasyPrivacy too
 * for trackers. The edit page calls ADS Standard and ADS_AND_TRACKERS Strict; the stored names stay, so
 * saved apps keep their level.
 */
@Serializable
enum class AdBlocking {
    @SerialName("off") OFF,
    @SerialName("ads") ADS,
    @SerialName("ads_and_trackers") ADS_AND_TRACKERS,
}

/**
 * Dark mode for a web app's site (docs/TEMPLATE_SPEC.md T6.21), apart from the device's theme, which
 * the app's own screens follow: DARK shows the site dark and LIGHT shows it light, whatever the device
 * does. SYSTEM, which older builds stored to follow the device, now counts as off. People see one
 * switch: [isOn] is what it shows, and [of] is what flipping it stores.
 */
@Serializable
enum class DarkMode {
    @SerialName("system") SYSTEM,
    @SerialName("dark") DARK,
    @SerialName("light") LIGHT,
    ;

    /** Whether the site shows dark. */
    fun isOn(): Boolean = this == DARK

    companion object {
        /** The mode the switch stores when set to [on]. */
        fun of(on: Boolean): DarkMode = if (on) DARK else LIGHT
    }
}

/** A modifier key in a shortcut. */
@Serializable
enum class Modifier { CTRL, SHIFT, ALT, META }

/**
 * A site keyboard shortcut listed in the Keyboard Shortcuts Helper
 * (T5.4); [keyName] is an Android `KEYCODE_` name.
 */
@Serializable
data class ShortcutSpec(
    val label: String,
    @SerialName("key") val keyName: String,
    val modifiers: Set<Modifier> = emptySet(),
)

/**
 * How the web app treats a URL (T2a): load it in place (internal, sign-in,
 * passthrough schemes), open the browser, hand it to another app, or block it.
 */
enum class UrlClass { INTERNAL, OAUTH, EXTERNAL, PASSTHROUGH, SPECIAL_SCHEME, BLOCKED }

/** The web app's own keyboard shortcuts (T5.3); NONE passes the key to the page. */
enum class KeyAction { RELOAD, ZOOM_IN, ZOOM_OUT, ZOOM_RESET, NEW_WINDOW, PRINT, APP_OPTIONS, NONE }

/** What a long press or right-click landed on, for the native context menu (T5.5). */
enum class HitType { ANCHOR, IMAGE_ANCHOR, IMAGE, OTHER }

/** An item of the native context menu (T5.5); HIDE_ELEMENT starts Hide element (T5.10). */
enum class MenuAction { APP_OPTIONS, COPY_LINK, OPEN_LINK, SAVE_IMAGE, HIDE_ELEMENT }

/**
 * One of App options' settings (T5.8), in the order they show, with its category; HIDDEN_ELEMENTS stands
 * for the list of what the user hid (T5.11).
 */
enum class AppOption(val group: AppOptionGroup) {
    SITE_LAYOUT(AppOptionGroup.PAGE),
    ZOOM(AppOptionGroup.PAGE),
    DARK_MODE(AppOptionGroup.PAGE),
    PULL_TO_REFRESH(AppOptionGroup.PAGE),
    AD_BLOCKING(AppOptionGroup.BLOCKING),
    APP_BANNERS(AppOptionGroup.BLOCKING),
    HIDDEN_ELEMENTS(AppOptionGroup.HIDDEN_ELEMENTS),
}

/**
 * App options' categories, in order (T5.8): how the page shows, what it blocks, the context menu, which has
 * no settings, and what the user hid (T5.11).
 */
enum class AppOptionGroup { PAGE, BLOCKING, MENU, HIDDEN_ELEMENTS }

/** A change of the workspace's wake state (T8.3); NONE when nothing changed. */
enum class WakeEvent { SLEEP, WAKE, NONE }

/** Why a UA mode was chosen; [label] is the value logged at startup (docs/TEMPLATE_SPEC.md T6.12). */
enum class UaReason(val label: String) {
    OVERRIDE("override"),
    USER("user"),
    LEARNED("learned"),
    CONFIG("config"),
    AUTO_LARGE("auto-large"),
    AUTO_COMPACT("auto-compact"),
}

/** The user agent mode in effect and why it was chosen. */
data class UaResolution(val mode: UaMode, val reason: UaReason)

/** Where the page zoom the user picked (T5.7) is kept between launches; null from [load] means none. */
interface ZoomStore {
    /** The saved zoom in percent, or null if the user never zoomed. */
    fun load(): Int?
    /** Saves the zoom in percent. */
    fun save(value: Int)

    /** Forgets the saved zoom, back to 100 %. */
    fun clear() {}
}

/**
 * The user agent choices kept between launches: the user's toggle, and
 * desktop mode learned from a store redirect (T6.10).
 */
interface UaStore {
    var userChoice: UaMode?
    var learnedDesktop: Boolean
}

/** What the App options panel's other switches changed (T5.8); null is the profile's setting. */
interface OptionStore {
    /** The Ad blocking choice (T6.19): the level it set. */
    var adBlockingChoice: AdBlocking?

    /** The Dark mode switch (T6.21): the mode it set. */
    var darkModeChoice: DarkMode?

    /** The Hide app banners switch (T6.22). */
    var appBannersChoice: Boolean?

    /** The Pull to refresh switch (T5.12). */
    var pullToRefreshChoice: Boolean?

    /** What Hide element (T5.10) and App options (T5.11) left hidden: the whole list. */
    var hiddenElementsChoice: List<HiddenElement>?

    /** The build the panel's choices were made in; a new build brings the settings Shrimpl has now. */
    var optionsBuild: Long?
}

/** An [OptionStore] that keeps nothing, for sessions without the panel. */
class UnsavedOptions(
    override var optionsBuild: Long? = null,
    override var adBlockingChoice: AdBlocking? = null,
    override var darkModeChoice: DarkMode? = null,
    override var appBannersChoice: Boolean? = null,
    override var pullToRefreshChoice: Boolean? = null,
    override var hiddenElementsChoice: List<HiddenElement>? = null,
) : OptionStore

/** The config values the controller depends on, injectable so tests can cover every branch. */
data class SessionConfig(
    val internalDomains: List<String>,
    val oauthDomains: List<String>,
    val pauseOnPowerSave: Boolean,
    /** Stay connected without Pause when the screen is off (T8.3): the page runs with every display off. */
    val runWithScreenOff: Boolean = false,
    val enableMultiWindow: Boolean,
    val appShortcuts: List<ShortcutSpec>,
    val newWindowShortcut: ShortcutSpec?,
) {
    /** The domain lists, ready for the per-request checks; built once per config, not per request. */
    internal val domains = SessionDomains(DomainSet(internalDomains), DomainSet(oauthDomains))
}

internal class SessionDomains(val internal: DomainSet, val oauth: DomainSet)

/** Domains a host belongs to when it is one of them or a subdomain of one. */
internal class DomainSet(domains: List<String>) {
    private val names = domains.toTypedArray()
    private val suffixes = Array(names.size) { ".${names[it]}" }

    fun matches(host: String): Boolean = names.indices.any { host == names[it] || host.endsWith(suffixes[it]) }
}
