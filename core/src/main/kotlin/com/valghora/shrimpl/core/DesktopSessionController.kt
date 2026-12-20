package com.valghora.shrimpl.core

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import kotlin.math.abs

/**
 * Platform-independent session logic: URL routing, zoom, key bindings, context menus,
 * the wake state machine, user-agent selection and shortcut validation (docs/TEMPLATE_SPEC.md T2); colors are [HexColor]'s.
 *
 * Threading: everything runs on the main thread except [classify], which WebView's network thread also
 * calls (T6.19). [classify] reads only the volatile [config], so a change made on the main thread
 * reaches it; anything else it comes to read must be safe to read from that thread too.
 */
class DesktopSessionController(
    private val zoomStore: ZoomStore,
    val uaStore: UaStore,
    @Volatile private var config: SessionConfig,
    fontScalePercent: Int = ZOOM_DEFAULT,
    /** Where App options keeps its switches (T5.8); callers that never show the panel keep the default. */
    private val optionStore: OptionStore = UnsavedOptions(),
) {

    // ----- URL classification -----

    /**
     * Classifies [url] for routing (T2a): passthrough schemes, other non-http schemes, the internal domains,
     * then the sign-in domains; anything else is external, and a URL without a scheme or host is blocked.
     */
    fun classify(url: String): UrlClass {
        val trimmed = url.trim()
        val scheme = schemeOf(trimmed) ?: return UrlClass.BLOCKED
        return classifyParsed(scheme) { hostOf(trimmed) }
    }

    /**
     * [classify] for a URL already split into [scheme] and [host], as WebView hands each request over
     * (T6.19), so the network thread doesn't parse it again.
     */
    fun classify(scheme: String?, host: String?): UrlClass {
        val lowerScheme = scheme?.lowercase() ?: return UrlClass.BLOCKED
        return classifyParsed(lowerScheme) { host?.let(::normalHost) }
    }

    private inline fun classifyParsed(scheme: String, host: () -> String?): UrlClass {
        if (scheme in PASSTHROUGH_SCHEMES) return UrlClass.PASSTHROUGH
        if (scheme != "http" && scheme != "https") return UrlClass.SPECIAL_SCHEME
        val name = host() ?: return UrlClass.BLOCKED
        val domains = config.domains
        return when {
            domains.internal.matches(name) -> UrlClass.INTERNAL
            domains.oauth.matches(name) -> UrlClass.OAUTH
            else -> UrlClass.EXTERNAL
        }
    }

    // ----- Zoom -----

    /** The system font size as a text zoom (T5.7), to the nearest 10 %: page text always follows it. */
    private var fontScaleZoom = snapFontScale(fontScalePercent)

    /** The page zoom the user picked (T5.7), one of [ZOOM_LEVELS]; 100 until they zoom. */
    var zoom: Int = snapZoom(zoomStore.load())
        private set

    /** Whether [zoomIn] and [zoomOut] would change [zoom]; at a limit, they don't. */
    val canZoomIn: Boolean get() = zoom < ZOOM_LEVELS.last()
    val canZoomOut: Boolean get() = zoom > ZOOM_LEVELS.first()

    /**
     * The text zoom for a page laid out in a window-width viewport, or in a wide overview ([overview],
     * desktop on a small screen, T6.1): the window-width page zooms whole, by its scale (T5.7), so its
     * text follows only the font size; the overview can't, so its text takes the zoom as well.
     */
    fun textZoom(overview: Boolean): Int = if (overview) (fontScaleZoom * zoom + 50) / 100 else fontScaleZoom

    /** Zooms in to the next level and saves it; returns the new zoom in percent. */
    fun zoomIn(): Int = setZoom(ZOOM_LEVELS.firstOrNull { it > zoom } ?: zoom)

    /** Zooms out to the level before and saves it; returns the new zoom in percent. */
    fun zoomOut(): Int = setZoom(ZOOM_LEVELS.lastOrNull { it < zoom } ?: zoom)

    /** Back to 100 %, which is then not saved, so a later default holds. */
    fun resetZoom(): Int {
        zoomStore.clear()
        zoom = ZOOM_DEFAULT
        return zoom
    }

    /** The system font size changed to [percent], which page text follows (T5.7). */
    fun fontScaleChanged(percent: Int) {
        fontScaleZoom = snapFontScale(percent)
    }

    /**
     * Ctrl + wheel or trackpad scroll by [delta] (AXIS_VSCROLL, positive zooms in): one level per whole
     * notch, summed across events, since trackpads send many fractional ones. Returns the new zoom when
     * it changed, else null; a change of direction starts the sum again.
     */
    fun scrollZoom(delta: Float): Int? {
        if (delta == 0f) return null
        if (scrollSum != 0f && (scrollSum > 0f) != (delta > 0f)) scrollSum = 0f
        scrollSum += delta
        val notches = scrollSum.toInt()
        if (notches == 0) return null
        scrollSum -= notches
        val before = zoom
        val index = (ZOOM_LEVELS.indexOf(zoom) + notches).coerceIn(0, ZOOM_LEVELS.lastIndex)
        val after = setZoom(ZOOM_LEVELS[index])
        return after.takeIf { it != before }
    }

    /** Scroll toward the next zoom notch not applied yet (see [scrollZoom]). */
    private var scrollSum = 0f

    /** Sets and saves [value], a level; the current zoom again saves nothing. */
    private fun setZoom(value: Int): Int {
        if (value == zoom) return zoom
        zoom = value
        zoomStore.save(zoom)
        return zoom
    }

    // ----- Key resolution -----

    /**
     * The built-in action for a key press (T5.3), or NONE to pass it to the
     * page. Reload, New window and Print act once per press, not on key repeat.
     */
    fun resolveKey(keyName: String, modifiers: Set<Modifier>, repeatCount: Int): KeyAction {
        val action = builtInAction(keyName, modifiers, includeNewWindow = true)
        val oncePerPress = action != KeyAction.ZOOM_IN && action != KeyAction.ZOOM_OUT && action != KeyAction.ZOOM_RESET
        return if (oncePerPress && repeatCount != 0) KeyAction.NONE else action
    }

    private fun builtInAction(keyName: String, modifiers: Set<Modifier>, includeNewWindow: Boolean): KeyAction {
        val ctrl = modifiers == CTRL_ONLY
        return when {
            keyName == "KEYCODE_F5" && modifiers.isEmpty() -> KeyAction.RELOAD
            ctrl && keyName == "KEYCODE_R" -> KeyAction.RELOAD
            ctrl && keyName in ZOOM_IN_KEYS -> KeyAction.ZOOM_IN
            ctrl && keyName in ZOOM_OUT_KEYS -> KeyAction.ZOOM_OUT
            ctrl && keyName in ZOOM_RESET_KEYS -> KeyAction.ZOOM_RESET
            ctrl && keyName == "KEYCODE_P" -> KeyAction.PRINT
            ctrl && keyName == "KEYCODE_COMMA" -> KeyAction.APP_OPTIONS
            includeNewWindow && isNewWindowShortcut(keyName, modifiers) -> KeyAction.NEW_WINDOW
            else -> KeyAction.NONE
        }
    }

    private fun isNewWindowShortcut(keyName: String, modifiers: Set<Modifier>): Boolean {
        val shortcut = config.newWindowShortcut ?: return false
        return config.enableMultiWindow && shortcut.keyName == keyName && shortcut.modifiers == modifiers
    }

    // ----- Context menu -----

    /**
     * The context menu items for what was pressed (T5.5): App options first, then link actions on links
     * and Save image on images, then Hide element (T5.10). Elsewhere there are none, App options
     * included, so the press reaches the page: text selection and the site's own menu.
     */
    fun contextMenuActions(hit: HitType): List<MenuAction> {
        val actions = when (hit) {
            HitType.ANCHOR -> listOf(MenuAction.COPY_LINK, MenuAction.OPEN_LINK)
            HitType.IMAGE_ANCHOR -> listOf(MenuAction.COPY_LINK, MenuAction.OPEN_LINK, MenuAction.SAVE_IMAGE)
            HitType.IMAGE -> listOf(MenuAction.SAVE_IMAGE)
            HitType.OTHER -> emptyList()
        }
        return if (actions.isEmpty()) actions else listOf(MenuAction.APP_OPTIONS) + actions + MenuAction.HIDE_ELEMENT
    }

    /** The menu on empty space (T5.5), when the page found nothing under the press: App options and Hide element (T5.10). */
    fun emptySpaceMenuActions(): List<MenuAction> = listOf(MenuAction.APP_OPTIONS, MenuAction.HIDE_ELEMENT)

    // ----- App options (T5.8) -----

    /**
     * The options the App options panel shows, in its order: in Page, Site layout when the profile
     * allows the desktop/mobile toggle ([uaToggle], T6.11), Zoom (T5.7), Dark mode (T6.21) and Pull to
     * refresh (T5.12); in
     * Blocking, Ad blocking (T6.19), Hide app banners (T6.22) and the row that opens the Hidden elements
     * page (T5.11).
     * The context menu (T5.5) is set on Shrimpl's edit page only.
     */
    fun appOptions(uaToggle: Boolean): List<AppOption> =
        listOfNotNull(
            AppOption.SITE_LAYOUT.takeIf { uaToggle },
            AppOption.ZOOM,
            AppOption.DARK_MODE,
            AppOption.PULL_TO_REFRESH,
            AppOption.AD_BLOCKING,
            AppOption.APP_BANNERS,
            AppOption.HIDDEN_ELEMENTS,
        )

    /** Pause in battery saver, changed while the app runs (T5.9); the next wake event uses it. */
    fun pauseOnPowerSave(on: Boolean) {
        config = config.copy(pauseOnPowerSave = on)
    }

    /** Pause when the screen is off, changed while the app runs (T5.9), as [SessionConfig.runWithScreenOff]. */
    fun runWithScreenOff(on: Boolean) {
        config = config.copy(runWithScreenOff = on)
    }

    /**
     * Starts [build] of the app (T5.8): choices made in another build are forgotten. Shrimpl saved them
     * to the app's edit page (docs/SHRIMPL_SPEC.md R11.9), so a rebuild already carries them, or carries
     * what the user changed there since.
     */
    fun startBuild(build: Long) {
        if (optionStore.optionsBuild == build) return
        uaStore.userChoice = null
        optionStore.adBlockingChoice = null
        optionStore.darkModeChoice = null
        optionStore.appBannersChoice = null
        optionStore.pullToRefreshChoice = null
        optionStore.hiddenElementsChoice = null
        optionStore.optionsBuild = build
    }

    // ----- Wake state machine -----

    var isAwake: Boolean = true
        private set

    /**
     * Whether the page should run (T8.3): the device is interactive with any display on, such as an
     * external monitor with the lid closed, or the profile runs with the screen off; and not in battery
     * saver when the profile pauses for it.
     */
    fun computeAwake(interactive: Boolean, anyDisplayOn: Boolean, powerSaveMode: Boolean): Boolean =
        (config.runWithScreenOff || (interactive && anyDisplayOn)) && !(config.pauseOnPowerSave && powerSaveMode)

    /**
     * Feeds the device state into the wake state machine; returns
     * SLEEP or WAKE when the state changes, else NONE (T8.3).
     */
    fun onWakeInput(interactive: Boolean, anyDisplayOn: Boolean, powerSaveMode: Boolean): WakeEvent {
        val awake = computeAwake(interactive, anyDisplayOn, powerSaveMode)
        if (awake == isAwake) return WakeEvent.NONE
        isAwake = awake
        return if (awake) WakeEvent.WAKE else WakeEvent.SLEEP
    }

    // ----- User agent -----

    /**
     * The user agent mode and its reason (T6.12): the user's toggle, then a learned
     * desktop preference, then the profile's mode, then desktop on large screens and
     * PCs, else mobile. An [override] keeps the mode but is logged as the reason.
     */
    fun resolveUa(
        configMode: UaMode,
        isLargeOrPc: Boolean,
        userChoice: UaMode?,
        learnedDesktop: Boolean,
        override: String,
    ): UaResolution {
        val choice = userChoice?.takeIf { it != UaMode.AUTO }
        val resolution = when {
            choice != null -> UaResolution(choice, UaReason.USER)
            learnedDesktop -> UaResolution(UaMode.DESKTOP, UaReason.LEARNED)
            configMode != UaMode.AUTO -> UaResolution(configMode, UaReason.CONFIG)
            isLargeOrPc -> UaResolution(UaMode.DESKTOP, UaReason.AUTO_LARGE)
            else -> UaResolution(UaMode.MOBILE, UaReason.AUTO_COMPACT)
        }
        return if (override.isNotEmpty()) resolution.copy(reason = UaReason.OVERRIDE) else resolution
    }

    /** The mode of [resolveUa] without an override. */
    fun resolveUaMode(configMode: UaMode, isLargeOrPc: Boolean, userChoice: UaMode?, learnedDesktop: Boolean): UaMode =
        resolveUa(configMode, isLargeOrPc, userChoice, learnedDesktop, override = "").mode

    /**
     * The user agent string for [mode]: [override] if set; else the WebView's own without its
     * WebView markers, or for desktop a Linux Chrome string with the same Chrome version.
     */
    fun buildUserAgent(defaultUa: String, mode: UaMode, override: String): String {
        if (override.isNotEmpty()) return override
        val mobile = defaultUa.replace("; wv", "").replace(VERSION_TOKEN, "")
        if (mode != UaMode.DESKTOP) return mobile
        val chrome = CHROME_VERSION.find(defaultUa)?.groupValues?.get(1) ?: return mobile
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
    }

    /**
     * Whether [url] sends the user to the Play Store: `market:`, an `intent:` naming a
     * package or falling back to a Play Store page, or a Play Store apps page (T6.10).
     */
    fun isStoreRedirect(url: String): Boolean {
        val trimmed = url.trim()
        return when (schemeOf(trimmed)) {
            "market" -> true
            "intent" -> trimmed.contains("package=") || intentFallbackUrl(trimmed)?.let(::isPlayStoreAppsUrl) == true
            "http", "https" -> isPlayStoreAppsUrl(trimmed)
            else -> false
        }
    }

    /** The mode the desktop/mobile toggle switches to from [current] (T6.11). */
    fun toggleTarget(current: UaMode): UaMode =
        if (current == UaMode.DESKTOP) UaMode.MOBILE else UaMode.DESKTOP

    // ----- Shortcut validation -----

    /** Errors for invalid key names, empty labels, and collisions with built-in bindings. */
    fun validateShortcuts(): List<String> {
        val errors = mutableListOf<String>()
        fun check(source: String, spec: ShortcutSpec, includeNewWindow: Boolean) {
            if (!KEY_NAME.matches(spec.keyName)) errors += "$source '${spec.label}': invalid key name '${spec.keyName}'"
            if (spec.label.isBlank()) errors += "$source ${spec.keyName}: empty label"
            val clash = builtInAction(spec.keyName, spec.modifiers, includeNewWindow)
            if (clash != KeyAction.NONE) errors += "$source '${spec.label}' collides with built-in $clash"
        }
        config.appShortcuts.forEach { check("APP_SHORTCUTS", it, includeNewWindow = true) }
        config.newWindowShortcut?.let { check("NEW_WINDOW_SHORTCUT", it, includeNewWindow = false) }
        return errors
    }

    companion object {
        const val ZOOM_DEFAULT = 100

        /** The page zoom levels (T5.7), a desktop browser's from 50 to 300 %. */
        val ZOOM_LEVELS = listOf(50, 67, 75, 80, 90, 100, 110, 125, 150, 175, 200, 250, 300)

        private val PASSTHROUGH_SCHEMES = setOf("about", "blob", "data", "javascript")
        private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):")
        private val CTRL_ONLY = setOf(Modifier.CTRL)
        private val ZOOM_IN_KEYS = setOf("KEYCODE_EQUALS", "KEYCODE_PLUS", "KEYCODE_NUMPAD_ADD")
        private val ZOOM_OUT_KEYS = setOf("KEYCODE_MINUS", "KEYCODE_NUMPAD_SUBTRACT")
        private val ZOOM_RESET_KEYS = setOf("KEYCODE_0", "KEYCODE_NUMPAD_0")
        private val KEY_NAME = Regex("^KEYCODE_[A-Z0-9_]+$")
        private val VERSION_TOKEN = Regex(" Version/\\d+(\\.\\d+)*")
        private val CHROME_VERSION = Regex("Chrome/(\\d[\\d.]*)")
        private val FALLBACK_URL = Regex("S\\.browser_fallback_url=([^;]*)")

        /** The zoom level nearest [value], the lower on a tie; null, nothing stored, is 100 %. */
        fun snapZoom(value: Int?): Int {
            if (value == null) return ZOOM_DEFAULT
            return ZOOM_LEVELS.minBy { abs(it - value) }
        }

        /** A font scale in percent to the nearest 10 %, from 50 to 300. */
        private fun snapFontScale(percent: Int): Int = ((percent.coerceIn(50, 300) + 5) / 10) * 10

        private fun schemeOf(url: String): String? = SCHEME.find(url)?.groupValues?.get(1)?.lowercase()

        private fun hostOf(url: String): String? {
            val host = try {
                URI(url).host
            } catch (_: URISyntaxException) {
                null
            }
            return host?.let(::normalHost)
        }

        private fun normalHost(host: String): String? = host.lowercase().trimEnd('.').takeIf { it.isNotEmpty() }

        private fun intentFallbackUrl(intentUri: String): String? {
            val encoded = FALLBACK_URL.find(intentUri)?.groupValues?.get(1) ?: return null
            return try {
                URLDecoder.decode(encoded, "UTF-8")
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        private fun isPlayStoreAppsUrl(url: String): Boolean {
            val uri = try {
                URI(url.trim())
            } catch (_: URISyntaxException) {
                return false
            }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return false
            if (uri.host?.lowercase() != "play.google.com") return false
            val path = uri.path ?: return false
            return path == "/store/apps" || path.startsWith("/store/apps/")
        }
    }
}
