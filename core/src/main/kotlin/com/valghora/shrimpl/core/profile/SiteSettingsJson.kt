package com.valghora.shrimpl.core.profile

import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.DarkMode
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * A site's settings as plugins get them (docs/SHRIMPL_SPEC.md R17.3): by names of their own, so that [Profile] can change without every
 * plugin having to. `SiteSetting` in `:plugin-api` says what each is.
 */
object SiteSettingsJson {
    /** The field of [Profile] behind each name. */
    private val FIELDS = mapOf(
        "domains" to "internalDomains",
        "sign-in-domains" to "oauthDomains",
        "layout" to "userAgentMode",
        "user-agent" to "userAgentOverride",
        "desktop-instead-of-store" to "uaStoreRedirectFallback",
        "layout-switch" to "uaUserToggle",
        "icon-background" to "iconBackground",
        "icon-foreground" to "iconForeground",
        "title-bar" to "headerMode",
        "title-bar-color" to "headerColor",
        "microphone" to "allowMicrophone",
        "camera" to "allowCamera",
        "notifications" to "allowNotifications",
        "location" to "allowLocation",
        "protected-media" to "allowProtectedMedia",
        "windows" to "enableMultiWindow",
        "stay-connected" to "stayConnected",
        "pause-with-screen-off" to "pauseWhenScreenOff",
        "pause-in-battery-saver" to "pauseOnPowerSave",
        "ad-blocking" to "adBlocking",
        "dark-mode" to "darkMode",
        "hide-app-banners" to "hideAppBanners",
        "pull-to-refresh" to "pullToRefresh",
        "hidden-elements" to "hiddenElements",
        "menu" to "menu",
        "window-size" to "defaultWindowDp",
        "smallest-window" to "minWindowDp",
        "shortcuts" to "appShortcuts",
        "new-window-shortcut" to "newWindowShortcut",
    )

    /** The fields that aren't settings: a plugin gets them apart, or not at all. */
    private val APART = setOf("schemaVersion", "name", "appId", "startUrl")

    val names: Set<String> get() = FIELDS.keys

    /** The names behind [option] on the edit page; none for what every plugin gets apart. */
    fun names(option: AppOption): Set<String> = when (option) {
        AppOption.NAME, AppOption.ADDRESS, AppOption.ICON -> emptySet()
        AppOption.DOMAINS -> setOf("domains")
        AppOption.SITE_LAYOUT -> setOf("layout")
        AppOption.HEADER_COLOR -> setOf("title-bar")
        AppOption.CUSTOM_HEADER_COLOR -> setOf("title-bar-color")
        AppOption.DARK_MODE -> setOf("dark-mode")
        AppOption.PULL_TO_REFRESH -> setOf("pull-to-refresh")
        AppOption.AD_BLOCKING -> setOf("ad-blocking")
        AppOption.APP_BANNERS -> setOf("hide-app-banners")
        AppOption.HIDDEN_ELEMENTS -> setOf("hidden-elements")
        AppOption.CONTEXT_MENU -> setOf("menu")
        AppOption.MICROPHONE -> setOf("microphone")
        AppOption.CAMERA -> setOf("camera")
        AppOption.NOTIFICATIONS -> setOf("notifications")
        AppOption.LOCATION -> setOf("location")
        AppOption.STAY_CONNECTED -> setOf("stay-connected")
        AppOption.PAUSE_SCREEN_OFF -> setOf("pause-with-screen-off")
        AppOption.PAUSE_POWER_SAVE -> setOf("pause-in-battery-saver")
        AppOption.MULTI_WINDOW -> setOf("windows")
        AppOption.DEFAULT_WINDOW -> setOf("window-size")
        AppOption.MIN_WINDOW -> setOf("smallest-window")
    }

    fun encode(profile: Profile): String {
        // The one way to say that dark mode is off; a stored profile can have an older one.
        val fields = Json.parseToJsonElement(ProfileCodec.encode(profile.copy(darkMode = DarkMode.of(profile.darkMode.isOn())))).jsonObject
        val left = fields.keys - APART - FIELDS.values.toSet()
        check(left.isEmpty()) { "Settings without a name for plugins: $left" }
        return JsonObject(FIELDS.mapNotNull { (name, field) -> fields[field]?.let { name to it } }.toMap()).toString()
    }

    /**
     * The profile of the site [name] at [startUrl] with the settings [text], for a plugin that builds [Profile]'s apps. What it gets came from
     * another app, so it is checked like a file a person wrote; throws [ProfileException].
     */
    fun decode(text: String, name: String, appId: String, startUrl: String): Profile {
        val settings = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: SerializationException) {
            throw ProfileException("invalid settings: ${e.message}")
        } ?: throw ProfileException("invalid settings: not an object")
        val apart = mapOf("name" to JsonPrimitive(name), "appId" to JsonPrimitive(appId), "startUrl" to JsonPrimitive(startUrl))
        // A setting that this version doesn't know changes nothing, as R17.3 says; a value it doesn't know is an error.
        return ProfileCodec.decodeStrict(JsonObject(FIELDS.mapNotNull { (known, field) -> settings[known]?.let { field to it } }.toMap() + apart).toString())
    }
}
