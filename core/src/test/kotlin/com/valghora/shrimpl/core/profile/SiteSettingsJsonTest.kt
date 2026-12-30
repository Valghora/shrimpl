package com.valghora.shrimpl.core.profile

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.Modifier
import com.valghora.shrimpl.core.ShortcutSpec
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What plugins get of a site's settings (docs/SHRIMPL_SPEC.md R17.3). */
class SiteSettingsJsonTest {
    /** Every setting differs from its default. */
    private val profile = Profile(
        name = "Mail", appId = "mail", startUrl = "https://mail.example/", internalDomains = listOf("mail.example"), oauthDomains = listOf("id.example"),
        userAgentMode = UaMode.DESKTOP, userAgentOverride = "Agent", uaStoreRedirectFallback = false, uaUserToggle = false, iconBackground = "#112233",
        iconForeground = "auto", headerMode = HeaderMode.CUSTOM, headerColor = "#445566", allowMicrophone = true, allowCamera = true, allowNotifications = false,
        allowLocation = true, allowProtectedMedia = true, enableMultiWindow = true, stayConnected = true, pauseWhenScreenOff = false, pauseOnPowerSave = true,
        adBlocking = AdBlocking.ADS_AND_TRACKERS, darkMode = DarkMode.DARK, hideAppBanners = true, pullToRefresh = false,
        hiddenElements = listOf(HiddenElement(".ad", "Ad")), menu = MenuLayout(link = listOf(MenuEntry("settings"), MenuEntry.submenu("Tools", listOf(MenuEntry("print")))), icons = false), defaultWindowDp = WindowSize(900, 700), minWindowDp = WindowSize(410, 510),
        appShortcuts = listOf(ShortcutSpec("Send", "KEYCODE_ENTER", setOf(Modifier.CTRL))), newWindowShortcut = KeyCombo("KEYCODE_N", setOf(Modifier.CTRL)),
    )

    /** Written out by hand, as plugins read it: a change of [Profile] that shows here would break them. */
    private val asPluginsReadIt = """
        {"domains":["mail.example"],"sign-in-domains":["id.example"],"layout":"desktop","user-agent":"Agent","desktop-instead-of-store":false,
        "layout-switch":false,"icon-background":"#112233","icon-foreground":"auto","title-bar":"custom","title-bar-color":"#445566","microphone":true,
        "camera":true,"notifications":false,"location":true,"protected-media":true,"windows":true,"stay-connected":true,"pause-with-screen-off":false,
        "pause-in-battery-saver":true,"ad-blocking":"ads_and_trackers","dark-mode":"dark","hide-app-banners":true,"pull-to-refresh":false,
        "hidden-elements":[{"selector":".ad","label":"Ad"}],"menu":{"link":[{"id":"settings"},{"id":"submenu","name":"Tools","items":[{"id":"print"}]}],"icons":false,"widgets":"tonal"},"window-size":{"width":900,"height":700},"smallest-window":{"width":410,"height":510},
        "shortcuts":[{"label":"Send","key":"KEYCODE_ENTER","modifiers":["CTRL"]}],"new-window-shortcut":{"key":"KEYCODE_N","modifiers":["CTRL"]}}
    """

    private fun decode(text: String) = SiteSettingsJson.decode(text, "Mail", "mail", "https://mail.example/")

    @Test
    fun whatPluginsReadStaysTheSame() {
        assertEquals(Json.parseToJsonElement(asPluginsReadIt), Json.parseToJsonElement(SiteSettingsJson.encode(profile)))
        assertEquals(profile, decode(asPluginsReadIt))
        assertTrue(SiteSettingsJson.names.containsAll(AppOption.entries.flatMap(SiteSettingsJson::names)))
        val unset = Profile(name = "Mail", appId = "mail", startUrl = "https://mail.example/", internalDomains = listOf("mail.example"), iconBackground = "#112233", darkMode = DarkMode.SYSTEM)
        assertEquals(unset.copy(darkMode = DarkMode.LIGHT), decode(SiteSettingsJson.encode(unset)))
    }

    @Test
    fun whatIsWrittenWrongIsRefused() {
        decode(asPluginsReadIt.replaceFirst("{", """{"new":1,"""))
        val wrong = listOf("[]", "{", asPluginsReadIt.replace("\"desktop\"", "\"tv\""), asPluginsReadIt.replace("#112233", "red"), asPluginsReadIt.replace("\"camera\":true", "\"camera\":3"))
        wrong.forEach { assertThrows(it, ProfileException::class.java) { decode(it) } }
    }
}
