package com.valghora.shrimpl.core.profile

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.HexColor
import com.valghora.shrimpl.core.Modifier
import com.valghora.shrimpl.core.ShortcutSpec
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement

/** One keyboard shortcut as typed in the form: a label, a key ("K", "F2", "KEYCODE_SLASH") and modifiers. */
data class ShortcutRow(val label: String = "", val key: String = "", val modifiers: Set<Modifier> = setOf(Modifier.CTRL))

/**
 * The configuration form's state (docs/SHRIMPL_SPEC.md R3.3): text fields stay text while the user
 * types, so half-typed values are allowed; [result] turns them into a profile plus field errors, using
 * the same keys as [FieldError.field] so each error shows next to its input.
 */
data class ProfileForm(
    val name: String,
    val appId: String,
    val startUrl: String,
    val internalDomains: List<String>,
    val headerMode: HeaderMode,
    /** The custom header color; empty means the default. */
    val headerColor: String,
    val iconBackground: String,
    val iconForeground: String,
    val allowMicrophone: Boolean,
    val allowCamera: Boolean,
    val allowNotifications: Boolean,
    val allowLocation: Boolean,
    val userAgentMode: UaMode,
    val stayConnected: Boolean,
    val pauseWhenScreenOff: Boolean,
    val pauseOnPowerSave: Boolean,
    val enableMultiWindow: Boolean,
    val adBlocking: AdBlocking,
    val darkMode: DarkMode,
    val hideAppBanners: Boolean,
    /** Pull to refresh (T5.12); null follows the input connected ([Profile.pullToRefreshOn]) until the user sets it. */
    val pullToRefresh: Boolean?,
    /** What the app hides (T5.10): the edit page can show elements again, never add one. */
    val hiddenElements: List<HiddenElement>,
    /** The context menu's arrangement (T5.13). */
    val menu: MenuLayout,
    val defaultWidth: String,
    val defaultHeight: String,
    val minWidth: String,
    val minHeight: String,
    val shortcuts: List<ShortcutRow>,
    /** Settings the form doesn't show, carried over from the profile it was made from. */
    val base: Profile,
) {
    /**
     * This form with what changed [from] one saved form to another, [to], over its own values
     * (R11.9): the settings a web app can change itself. The rest of the edits stay.
     */
    fun withChanges(from: ProfileForm, to: ProfileForm): ProfileForm {
        fun <T> pick(value: (ProfileForm) -> T): T = value(if (value(from) == value(to)) this else to)
        return copy(
            name = pick { it.name },
            startUrl = pick { it.startUrl },
            internalDomains = pick { it.internalDomains },
            userAgentMode = pick { it.userAgentMode },
            headerMode = pick { it.headerMode },
            headerColor = pick { it.headerColor },
            darkMode = pick { it.darkMode },
            pullToRefresh = pick { it.pullToRefresh },
            adBlocking = pick { it.adBlocking },
            hideAppBanners = pick { it.hideAppBanners },
            hiddenElements = pick { it.hiddenElements },
            menu = menu.withChanges(from.menu, to.menu),
            allowMicrophone = pick { it.allowMicrophone },
            allowCamera = pick { it.allowCamera },
            allowNotifications = pick { it.allowNotifications },
            allowLocation = pick { it.allowLocation },
            stayConnected = pick { it.stayConnected },
            pauseWhenScreenOff = pick { it.pauseWhenScreenOff },
            pauseOnPowerSave = pick { it.pauseOnPowerSave },
            enableMultiWindow = pick { it.enableMultiWindow },
            defaultWidth = pick { it.defaultWidth },
            defaultHeight = pick { it.defaultHeight },
            minWidth = pick { it.minWidth },
            minHeight = pick { it.minHeight },
        )
    }

    data class Result(val profile: Profile?, val errors: List<FieldError>) {
        fun errorFor(field: String): String? = errors.firstOrNull { it.field == field }?.message
    }

    /**
     * The form as a profile, or its errors by field (R3.3): numbers that don't
     * parse are reported as such, and every other field is still validated.
     */
    fun result(): Result {
        // Values that don't parse get a placeholder so every other field is still validated; the
        // parse errors are reported instead of the placeholder's.
        val parseErrors = mutableListOf<FieldError>()
        fun dimension(field: String, value: String, fallback: Int): Int = value.trim().toIntOrNull() ?: fallback.also {
            if (parseErrors.none { e -> e.field == field }) parseErrors += FieldError(field, "must be a whole number")
        }
        val shortcutSpecs = shortcuts.mapIndexed { i, row ->
            val key = keyName(row.key)
            if (key == null) parseErrors += FieldError("appShortcuts", "shortcut ${i + 1}: enter a key like K, F2 or SLASH")
            ShortcutSpec(row.label.trim(), key ?: UNPARSED_KEY, row.modifiers)
        }
        val profile = base.copy(
            name = name.trim(),
            appId = appId,
            startUrl = startUrl.trim(),
            internalDomains = internalDomains.map { it.trim().lowercase() }.filter(String::isNotEmpty).distinct(),
            headerMode = headerMode,
            headerColor = color(headerColor).ifEmpty { Profile.DEFAULT_HEADER_COLOR },
            iconBackground = color(iconBackground),
            iconForeground = color(iconForeground).ifEmpty { Profile.AUTO },
            allowMicrophone = allowMicrophone,
            allowCamera = allowCamera,
            allowNotifications = allowNotifications,
            allowLocation = allowLocation,
            userAgentMode = userAgentMode,
            stayConnected = stayConnected,
            pauseWhenScreenOff = pauseWhenScreenOff,
            pauseOnPowerSave = pauseOnPowerSave,
            enableMultiWindow = enableMultiWindow,
            adBlocking = adBlocking,
            darkMode = darkMode,
            hideAppBanners = hideAppBanners,
            pullToRefresh = pullToRefresh,
            hiddenElements = hiddenElements,
            menu = menu,
            defaultWindowDp = WindowSize(
                dimension("defaultWindowDp", defaultWidth, base.defaultWindowDp.width),
                dimension("defaultWindowDp", defaultHeight, base.defaultWindowDp.height),
            ),
            minWindowDp = WindowSize(
                dimension("minWindowDp", minWidth, base.minWindowDp.width),
                dimension("minWindowDp", minHeight, base.minWindowDp.height),
            ),
            appShortcuts = shortcutSpecs,
        )
        val parsedFields = parseErrors.map { it.field }.toSet()
        val errors = parseErrors + ProfileValidator.validate(profile).filter { it.field !in parsedFields }
        return Result(profile.takeIf { errors.isEmpty() }, errors)
    }

    companion object {
        private val SIMPLE_KEY = Regex("[A-Z0-9]|F([1-9]|1[0-2])|[A-Z_]{2,}")
        private const val UNPARSED_KEY = "KEYCODE_UNKNOWN"

        /**
         * The layout Shrimpl offers in place of Auto (docs/SHRIMPL_SPEC.md R3.3): Desktop on a PC or a
         * screen at least 600 dp across, Mobile otherwise, as the template's Auto picks (T6.12). Apps
         * stored with Auto keep it until their edit page is saved.
         */
        fun siteLayoutFor(largeOrPc: Boolean): UaMode = if (largeOrPc) UaMode.DESKTOP else UaMode.MOBILE

        /** The form for [profile], with this device's layout ([largeOrPc]) where the profile says Auto. */
        fun from(profile: Profile, largeOrPc: Boolean): ProfileForm = from(profile).let {
            if (it.userAgentMode == UaMode.AUTO) it.copy(userAgentMode = siteLayoutFor(largeOrPc)) else it
        }

        fun from(profile: Profile) = ProfileForm(
            name = profile.name,
            appId = profile.appId,
            startUrl = profile.startUrl,
            internalDomains = profile.internalDomains,
            headerMode = profile.headerMode,
            headerColor = profile.headerColor,
            iconBackground = profile.iconBackground,
            iconForeground = if (profile.iconForeground == Profile.AUTO) "" else profile.iconForeground,
            allowMicrophone = profile.allowMicrophone,
            allowCamera = profile.allowCamera,
            allowNotifications = profile.allowNotifications,
            allowLocation = profile.allowLocation,
            userAgentMode = profile.userAgentMode,
            stayConnected = profile.stayConnected,
            pauseWhenScreenOff = profile.pauseWhenScreenOff,
            pauseOnPowerSave = profile.pauseOnPowerSave,
            enableMultiWindow = profile.enableMultiWindow,
            adBlocking = profile.adBlocking,
            darkMode = profile.darkMode,
            hideAppBanners = profile.hideAppBanners,
            pullToRefresh = profile.pullToRefresh,
            hiddenElements = profile.hiddenElements,
            menu = profile.menu,
            defaultWidth = profile.defaultWindowDp.width.toString(),
            defaultHeight = profile.defaultWindowDp.height.toString(),
            minWidth = profile.minWindowDp.width.toString(),
            minHeight = profile.minWindowDp.height.toString(),
            shortcuts = profile.appShortcuts.map { ShortcutRow(it.label, it.keyName.removePrefix("KEYCODE_"), it.modifiers) },
            base = profile,
        )

        /** "#abc", "abc123" or "#ABC123" -> "#ABC123"; anything else is kept for the validator to reject. */
        fun color(text: String): String = if (text.isBlank()) "" else HexColor.normalize(text) ?: text.trim()

        /** "k" -> "KEYCODE_K", "f2" -> "KEYCODE_F2", "keycode_slash" -> "KEYCODE_SLASH"; null if it can't be a key. */
        fun keyName(text: String): String? {
            val t = text.trim().uppercase().removePrefix("KEYCODE_")
            return if (SIMPLE_KEY.matches(t)) "KEYCODE_$t" else null
        }
    }
}
