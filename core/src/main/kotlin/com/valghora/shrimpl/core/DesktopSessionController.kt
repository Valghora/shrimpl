package com.valghora.shrimpl.core

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

/**
 * Platform-independent session logic: URL routing, text zoom, key bindings, context menus,
 * the wake state machine, user-agent selection, shortcut validation and color rules (docs/TEMPLATE_SPEC.md T2).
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
        if (scheme in PASSTHROUGH_SCHEMES) return UrlClass.PASSTHROUGH
        if (scheme != "http" && scheme != "https") return UrlClass.SPECIAL_SCHEME
        val host = hostOf(trimmed) ?: return UrlClass.BLOCKED
        return when {
            matchesAny(host, config.internalDomains) -> UrlClass.INTERNAL
            matchesAny(host, config.oauthDomains) -> UrlClass.OAUTH
            else -> UrlClass.EXTERNAL
        }
    }

    // ----- Text zoom -----

    /** The system font size as a text zoom: what page text follows until the user zooms (T5.7). */
    private var fontScaleZoom = fontScalePercent

    var textZoom: Int = snapZoom(zoomStore.load() ?: fontScaleZoom)
        private set

    /** Zooms page text in by one step and saves it; returns the new zoom in percent. */
    fun zoomIn(): Int = setZoom(textZoom + ZOOM_STEP)

    /** Zooms page text out by one step and saves it; returns the new zoom in percent. */
    fun zoomOut(): Int = setZoom(textZoom - ZOOM_STEP)

    /** Back to the system font size, which text then follows again. */
    fun resetZoom(): Int {
        zoomStore.clear()
        textZoom = snapZoom(fontScaleZoom)
        return textZoom
    }

    /** The system font size changed to [percent]; text follows it unless the user zoomed. */
    fun fontScaleChanged(percent: Int): Int {
        fontScaleZoom = percent
        if (zoomStore.load() == null) textZoom = snapZoom(percent)
        return textZoom
    }

    /**
     * Ctrl + wheel or trackpad scroll by [delta] (AXIS_VSCROLL, positive zooms in): one step per whole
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
        val before = textZoom
        val after = setZoom(textZoom + notches * ZOOM_STEP)
        return after.takeIf { it != before }
    }

    /** Scroll toward the next zoom notch not applied yet (see [scrollZoom]). */
    private var scrollSum = 0f

    /** Sets and saves the zoom; a value that snaps to the current one saves nothing. */
    private fun setZoom(value: Int): Int {
        val snapped = snapZoom(value)
        if (snapped == textZoom) return textZoom
        textZoom = snapped
        zoomStore.save(textZoom)
        return textZoom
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
     * and Save image on images. Elsewhere there are none, App options included, so the press reaches the
     * page: text selection and the site's own menu.
     */
    fun contextMenuActions(hit: HitType): List<MenuAction> {
        val actions = when (hit) {
            HitType.ANCHOR -> listOf(MenuAction.COPY_LINK, MenuAction.OPEN_LINK)
            HitType.IMAGE_ANCHOR -> listOf(MenuAction.COPY_LINK, MenuAction.OPEN_LINK, MenuAction.SAVE_IMAGE)
            HitType.IMAGE -> listOf(MenuAction.SAVE_IMAGE)
            HitType.OTHER -> emptyList()
        }
        return if (actions.isEmpty()) actions else listOf(MenuAction.APP_OPTIONS) + actions
    }

    // ----- App options (T5.8) -----

    /**
     * The options the App options panel shows, in its order: Ad blocking (T6.19), Hide app banners
     * (T6.22), Desktop site when the
     * profile allows the desktop/mobile toggle ([uaToggle], T6.11), Dark mode (T6.21) and the Context
     * menu (T5.5).
     */
    fun appOptions(uaToggle: Boolean): List<AppOption> =
        listOfNotNull(
            AppOption.AD_BLOCKING,
            AppOption.APP_BANNERS,
            AppOption.DESKTOP_SITE.takeIf { uaToggle },
            AppOption.DARK_MODE,
            AppOption.LINK_MENU,
        )

    /** Whether the template's context menu is on (T5.5): the panel's choice, else [profileDefault]. */
    fun linkMenuOn(profileDefault: Boolean): Boolean = optionStore.linkMenuChoice ?: profileDefault

    /** Pause in battery saver, changed while the app runs (T5.9); the next wake event uses it. */
    fun pauseOnPowerSave(on: Boolean) {
        config = config.copy(pauseOnPowerSave = on)
    }

    /** The Context menu switch (T5.8). */
    fun chooseLinkMenu(on: Boolean) {
        optionStore.linkMenuChoice = on
    }

    /**
     * Starts [build] of the app (T5.8): choices made in another build are forgotten. Shrimpl saved them
     * to the app's edit page (docs/SHRIMPL_SPEC.md R11.9), so a rebuild already carries them, or carries
     * what the user changed there since.
     */
    fun startBuild(build: Long) {
        if (optionStore.optionsBuild == build) return
        uaStore.userChoice = null
        optionStore.linkMenuChoice = null
        optionStore.adBlockingChoice = null
        optionStore.darkModeChoice = null
        optionStore.appBannersChoice = null
        optionStore.optionsBuild = build
    }

    // ----- Wake state machine -----

    var isAwake: Boolean = true
        private set

    /**
     * Whether the page should run: the device is interactive with a display
     * on, and not in battery saver when the profile pauses for it (T8.3).
     */
    fun computeAwake(interactive: Boolean, anyDisplayOn: Boolean, powerSaveMode: Boolean): Boolean =
        interactive && anyDisplayOn && !(config.pauseOnPowerSave && powerSaveMode)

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
        const val ZOOM_MIN = 50
        const val ZOOM_MAX = 300
        const val ZOOM_STEP = 10
        const val ZOOM_DEFAULT = 100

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
        private val HEX_COLOR = Regex("^#[0-9A-Fa-f]{6}$")

        /** Clamps to 50–300 and snaps to the nearest 10; null means "nothing stored". */
        fun snapZoom(value: Int?): Int {
            if (value == null) return ZOOM_DEFAULT
            val clamped = value.coerceIn(ZOOM_MIN, ZOOM_MAX)
            return (clamped - ZOOM_MIN + ZOOM_STEP / 2) / ZOOM_STEP * ZOOM_STEP + ZOOM_MIN
        }

        // ----- Colors -----

        /** Returns 0xRRGGBB for a valid "#RRGGBB" string, otherwise null. */
        fun parseHex(hex: String): Int? = if (HEX_COLOR.matches(hex)) hex.substring(1).toInt(16) else null

        /** True when the WCAG contrast ratio against white is at least the ratio against black. */
        fun isDarkColor(hex: String): Boolean {
            val rgb = requireNotNull(parseHex(hex)) { "Invalid color: $hex" }
            val luminance = relativeLuminance(rgb)
            val vsWhite = 1.05 / (luminance + 0.05)
            val vsBlack = (luminance + 0.05) / 0.05
            return vsWhite >= vsBlack
        }

        private fun relativeLuminance(rgb: Int): Double {
            fun channel(shift: Int): Double {
                val c = ((rgb shr shift) and 0xFF) / 255.0
                return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
        }

        private fun schemeOf(url: String): String? = SCHEME.find(url)?.groupValues?.get(1)?.lowercase()

        private fun hostOf(url: String): String? {
            val host = try {
                URI(url).host
            } catch (_: URISyntaxException) {
                null
            }
            return host?.lowercase()?.trimEnd('.')?.takeIf { it.isNotEmpty() }
        }

        private fun matchesAny(host: String, domains: List<String>): Boolean =
            domains.any { host == it || host.endsWith(".$it") }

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
