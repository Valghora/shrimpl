package com.valghora.shrimpl.core.profile

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.Modifier
import com.valghora.shrimpl.core.ShortcutSpec
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.adblock.HiddenElements
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Profile validation, derived values and the JSON codec. */
class ProfileTest {
    private val exampleJson = javaClass.getResource("/profiles/example.json")!!.readText()
    private val example = ProfileCodec.decodeStrict(exampleJson)

    private val minimal = Profile(
        name = "Example",
        appId = "example",
        startUrl = "https://example.com/",
        internalDomains = listOf("example.com"),
        iconBackground = "#5865F2",
        headerMode = HeaderMode.CUSTOM,
        headerColor = "#1E1F22",
    )

    private fun fields(profile: Profile) = ProfileValidator.validate(profile).map { it.field }

    private fun messages(profile: Profile) = ProfileValidator.validate(profile).joinToString("\n") { "${it.field}: ${it.message}" }

    // ----- Codec -----

    @Test
    fun decodesExampleFixture() {
        assertEquals("Example", example.name)
        assertEquals("example", example.appId)
        assertEquals(5, example.internalDomains.size)
        assertEquals(UaMode.AUTO, example.userAgentMode)
        assertTrue(example.allowMicrophone && example.allowCamera)
        assertEquals(ShortcutSpec("Toggle Mute", "KEYCODE_M", setOf(Modifier.CTRL, Modifier.SHIFT)), example.appShortcuts[1])
        assertEquals("#1E1F22", example.headerColor)
        assertEquals(HeaderMode.CUSTOM, example.headerMode) // upgraded: a color without a mode was always used
    }

    @Test
    fun roundTrips() {
        assertEquals(example, ProfileCodec.decode(ProfileCodec.encode(example)))
        val full = minimal.copy(headerColor = "#121212", newWindowShortcut = KeyCombo("KEYCODE_N", setOf(Modifier.CTRL, Modifier.SHIFT)))
        assertEquals(full, ProfileCodec.decode(ProfileCodec.encode(full)))
    }

    @Test
    fun encodesDefaultsAndOmitsNulls() {
        val json = ProfileCodec.encode(minimal.copy(headerMode = HeaderMode.DYNAMIC))
        assertTrue(json.contains("\"allowNotifications\": true"))
        assertTrue(json.contains("\"userAgentMode\": \"auto\""))
        assertTrue(json.contains("\"headerMode\": \"dynamic\""))
        assertFalse(json.contains("newWindowShortcut"))
    }

    @Test
    fun fillsDefaultsForMissingOptionalKeys() {
        val profile = ProfileCodec.decode(
            """{"name":"Example","appId":"example","startUrl":"https://example.com/","internalDomains":["example.com"],
               "iconBackground":"#5865F2","headerColor":"#1E1F22"}""",
        )
        assertEquals(minimal, profile)
        assertEquals(Profile.DEFAULT_OAUTH_DOMAINS, profile.oauthDomains)
    }

    /**
     * R3.3: a new app starts with Standard ad blocking, Dark mode off, Hide app banners on and Pause in
     * battery saver on; a stored profile keeps its own.
     */
    @Test
    fun aNewAppBlocksAdsAndBannersAndPausesInBatterySaver() {
        val new = minimal.forNewApp()
        assertEquals(AdBlocking.ADS, new.adBlocking)
        assertEquals(DarkMode.LIGHT, new.darkMode)
        assertTrue(new.hideAppBanners)
        assertTrue(new.pauseOnPowerSave)
        assertEquals(minimal.copy(adBlocking = new.adBlocking, darkMode = new.darkMode, hideAppBanners = true, pauseOnPowerSave = true), new)
        assertEquals(AdBlocking.OFF, minimal.adBlocking)
        assertEquals(DarkMode.LIGHT, minimal.darkMode)
        assertFalse(minimal.hideAppBanners)
        assertFalse(minimal.pauseOnPowerSave)
    }

    /**
     * T5.12: without a choice, pull to refresh is off while a mouse or trackpad is connected and on with
     * touch alone; a choice wins either way.
     */
    @Test
    fun pullToRefreshFollowsTheInputUntilChosen() {
        assertNull(minimal.pullToRefresh)
        assertNull("a new app has no choice either", minimal.forNewApp().pullToRefresh)
        assertFalse(minimal.pullToRefreshOn(finePointer = true))
        assertTrue(minimal.pullToRefreshOn(finePointer = false))
        assertTrue(minimal.copy(pullToRefresh = true).pullToRefreshOn(finePointer = true))
        assertFalse(minimal.copy(pullToRefresh = false).pullToRefreshOn(finePointer = false))
        val chosen = minimal.copy(pullToRefresh = false)
        assertEquals(chosen, ProfileCodec.decode(ProfileCodec.encode(chosen)))
    }

    @Test
    fun rejectsUnknownKeys() {
        val e = assertThrows(ProfileException::class.java) {
            ProfileCodec.decodeStrict(exampleJson.replace("\"allowCamera\"", "\"allowCamra\""))
        }
        assertTrue(e.message!!, e.message!!.contains("allowCamra"))
    }

    /** R4.6: a later version, another Shrimpl or a plugin can have written it. */
    @Test
    fun readsWhatAnotherVersionWrote() {
        val later = exampleJson.replaceFirst("{", "{\"pictureInPicture\": true,").replace("\"userAgentMode\": \"auto\"", "\"userAgentMode\": \"tablet\"")
        assertEquals(example, ProfileCodec.decode(later))
    }

    @Test
    fun rejectsMissingRequiredKeys() {
        val e = assertThrows(ProfileException::class.java) { ProfileCodec.decode("""{"name":"Example"}""") }
        assertTrue(e.message!!, e.message!!.contains("startUrl"))
    }

    @Test
    fun rejectsBadEnumValueAndMalformedJson() {
        assertThrows(ProfileException::class.java) {
            ProfileCodec.decodeStrict(exampleJson.replace("\"userAgentMode\": \"auto\"", "\"userAgentMode\": \"tablet\""))
        }
        assertThrows(ProfileException::class.java) { ProfileCodec.decode("{not json") }
    }

    @Test
    fun decodeReportsEveryValidationError() {
        val e = assertThrows(ProfileException::class.java) {
            ProfileCodec.decode(ProfileCodec.encode(minimal.copy(name = " ", iconBackground = "blue")))
        }
        assertEquals(setOf("name", "iconBackground"), e.errors.map { it.field }.toSet())
        assertTrue(e.message!!.contains("iconBackground: must be #RRGGBB"))
    }

    // ----- Validation -----

    @Test
    fun validProfilesHaveNoErrors() {
        assertEquals(emptyList<FieldError>(), ProfileValidator.validate(minimal))
        assertEquals(emptyList<FieldError>(), ProfileValidator.validate(example))
    }

    @Test
    fun schemaVersionMustBeCurrent() {
        assertEquals(listOf("schemaVersion"), fields(minimal.copy(schemaVersion = 99)))
    }

    @Test
    fun nameRules() {
        assertEquals(listOf("name"), fields(minimal.copy(name = "  ")))
        assertEquals(listOf("name"), fields(minimal.copy(name = "x".repeat(51))))
    }

    @Test
    fun appIdRules() {
        assertEquals(listOf("appId"), fields(minimal.copy(appId = "3dprint")))
        assertEquals(listOf("appId"), fields(minimal.copy(appId = "My-App")))
    }

    @Test
    fun startUrlMustBeHttps() {
        assertEquals(listOf("startUrl"), fields(minimal.copy(startUrl = "http://example.com/")))
        assertEquals(listOf("startUrl"), fields(minimal.copy(startUrl = "https://user@example.com/")))
        assertEquals(listOf("startUrl"), fields(minimal.copy(startUrl = "not a url")))
        assertEquals(listOf("startUrl"), fields(minimal.copy(startUrl = "https:///path")))
    }

    @Test
    fun startUrlMustBeInternal() {
        assertTrue(messages(minimal.copy(startUrl = "https://other.org/")).contains("not covered by Domains"))
        assertEquals(emptyList<String>(), fields(minimal.copy(startUrl = "https://app.example.com./path")))
    }

    @Test
    fun domainsMustBeBareLowercaseHostnames() {
        val errors = messages(minimal.copy(internalDomains = listOf("example.com", "https://example.com", "Example.com")))
        assertTrue(errors, errors.contains("'https://example.com' must be a bare lowercase hostname"))
        assertTrue(errors, errors.contains("'Example.com' must be a bare lowercase hostname"))
        assertEquals(listOf("oauthDomains"), fields(minimal.copy(oauthDomains = listOf("localhost"))))
        assertTrue(fields(minimal.copy(internalDomains = emptyList())).contains("internalDomains"))
    }

    @Test
    fun userAgentOverrideIsOneLine() {
        assertEquals(listOf("userAgentOverride"), fields(minimal.copy(userAgentOverride = "a\nb")))
    }

    @Test
    fun colorRules() {
        assertEquals(listOf("iconBackground"), fields(minimal.copy(iconBackground = "#12345")))
        assertEquals(listOf("iconForeground"), fields(minimal.copy(iconForeground = "white")))
        assertEquals(listOf("headerColor"), fields(minimal.copy(headerColor = "123456")))
        assertEquals(listOf("headerColor"), fields(minimal.copy(headerColor = Profile.SYSTEM)))
        assertEquals(emptyList<String>(), fields(minimal.copy(iconForeground = "#ffffff", headerColor = "#000000")))
        assertEquals(emptyList<String>(), fields(minimal.copy(iconForeground = Profile.AUTO)))
    }

    @Test
    fun hiddenElementsRules() {
        assertEquals(emptyList<String>(), fields(minimal.copy(hiddenElements = listOf(HiddenElement("#banner", "Banner")))))
        assertEquals(listOf("hiddenElements"), fields(minimal.copy(hiddenElements = listOf(HiddenElement("a{}", "Bad")))))
        val tooMany = (0..HiddenElements.MAX_COUNT).map { HiddenElement("#e$it", "E") }
        assertEquals(listOf("hiddenElements"), fields(minimal.copy(hiddenElements = tooMany)))
        val stored = ProfileCodec.encode(minimal.copy(hiddenElements = listOf(HiddenElement("#banner", "Banner"))))
        assertEquals(listOf(HiddenElement("#banner", "Banner")), ProfileCodec.decode(stored).hiddenElements)
    }

    @Test
    fun windowSizeRules() {
        assertEquals(listOf("minWindowDp"), fields(minimal.copy(minWindowDp = WindowSize(1300, 500))))
        assertTrue(fields(minimal.copy(defaultWindowDp = WindowSize(100, 800))).contains("defaultWindowDp"))
        assertTrue(fields(minimal.copy(minWindowDp = WindowSize(400, 20000))).contains("minWindowDp"))
    }

    @Test
    fun shortcutFieldRules() {
        val bad = minimal.copy(appShortcuts = listOf(ShortcutSpec(" ", "k", emptySet())))
        val errors = messages(bad)
        assertTrue(errors, errors.contains("shortcut 1: label must not be empty"))
        assertTrue(errors, errors.contains("shortcut 1: key must look like KEYCODE_K"))
        assertEquals(listOf("newWindowShortcut"), fields(minimal.copy(newWindowShortcut = KeyCombo("n"))))
    }

    @Test
    fun shortcutsMustNotClashWithBuiltIns() {
        val reload = minimal.copy(appShortcuts = listOf(ShortcutSpec("Refresh", "KEYCODE_R", setOf(Modifier.CTRL))))
        assertEquals(listOf(FieldError("appShortcuts", "'Refresh' collides with built-in RELOAD")), ProfileValidator.validate(reload))
        val zoomWindow = minimal.copy(newWindowShortcut = KeyCombo("KEYCODE_0", setOf(Modifier.CTRL)))
        assertEquals(listOf("newWindowShortcut"), fields(zoomWindow))
        val sameAsNewWindow = minimal.copy(
            enableMultiWindow = true,
            appShortcuts = listOf(ShortcutSpec("Window", "KEYCODE_N", setOf(Modifier.CTRL))),
            newWindowShortcut = KeyCombo("KEYCODE_N", setOf(Modifier.CTRL)),
        )
        assertEquals(listOf("appShortcuts"), fields(sameAsNewWindow))
    }

    // ----- Derived values -----

    @Test
    fun derivedValuesForExample() {
        assertEquals("#FFFFFF", example.resolvedIconForeground)
        assertEquals("example_notifications", example.notificationChannelId)
        assertTrue(example.uaFeaturesActive)
        assertEquals(10, example.allowedOriginRules.size)
        assertTrue("https://*.exampleapp.net" in example.allowedOriginRules)
    }

    @Test
    fun autoForegroundFollowsContrast() {
        assertEquals("#FFFFFF", minimal.copy(iconBackground = "#5865F2", iconForeground = Profile.AUTO).resolvedIconForeground)
        assertEquals("#000000", minimal.copy(iconBackground = "#FFEB3B", iconForeground = Profile.AUTO).resolvedIconForeground)
        assertEquals("#123456", minimal.copy(iconForeground = "#123456").resolvedIconForeground)
        assertEquals("#FFFFFF", minimal.copy(iconBackground = "#FFEB3B", iconForeground = Profile.DEFAULT_ICON_FOREGROUND).resolvedIconForeground)
    }

    @Test
    fun headerAndGlyphDefaults() {
        val plain = Profile(name = "A", appId = "a", startUrl = "https://a.com/", internalDomains = listOf("a.com"), iconBackground = "#123456")
        assertEquals(HeaderMode.DYNAMIC, plain.headerMode)
        assertEquals(Profile.DEFAULT_HEADER_COLOR, plain.headerColor)
        assertFalse(plain.enableMultiWindow)
        assertEquals("#FFFFFF", plain.iconForeground)
    }

    @Test
    fun upgradesProfilesWithoutHeaderMode() {
        val base = """"name":"A","appId":"a","startUrl":"https://a.com/","internalDomains":["a.com"],"iconBackground":"#123456""""
        val system = ProfileCodec.decode("{$base,\"headerColor\":\"system\"}")
        assertEquals(HeaderMode.SYSTEM, system.headerMode)
        assertEquals(Profile.DEFAULT_HEADER_COLOR, system.headerColor)
        assertEquals(HeaderMode.CUSTOM, ProfileCodec.decode("{$base,\"headerColor\":\"#336699\"}").headerMode)
        assertEquals(HeaderMode.DYNAMIC, ProfileCodec.decode("{$base,\"headerMode\":\"dynamic\",\"headerColor\":\"#336699\"}").headerMode)
        assertEquals("a profile naming no header gets the default", HeaderMode.DYNAMIC, ProfileCodec.decode("{$base}").headerMode)
        assertEquals(kotlinx.serialization.json.JsonPrimitive(1), ProfileCodec.upgrade(kotlinx.serialization.json.JsonPrimitive(1)))
    }

    @Test
    fun profilesFromBeforeStayConnectedDropRunInBackground() {
        val base = """"name":"A","appId":"a","startUrl":"https://a.com/","internalDomains":["a.com"],"iconBackground":"#123456","headerMode":"dynamic""""
        val old = ProfileCodec.decode("{$base,\"keepAliveWhenHidden\":true}")
        assertFalse("an app that ran in the background pauses when hidden", old.stayConnected)
        assertTrue(old.pauseWhenScreenOff)
        assertFalse(old.sessionConfig().runWithScreenOff)
        val connected = old.copy(stayConnected = true, pauseWhenScreenOff = false)
        assertTrue(connected.sessionConfig().runWithScreenOff)
        assertFalse(connected.copy(pauseWhenScreenOff = true).sessionConfig().runWithScreenOff)
    }

    @Test
    fun profilesFromBeforeTheMenuWasAlwaysOnDropTheirContextMenuSetting() {
        val base = """"name":"A","appId":"a","startUrl":"https://a.com/","internalDomains":["a.com"],"iconBackground":"#123456""""
        assertEquals(ProfileCodec.decode("{$base}"), ProfileCodec.decode("{$base,\"nativeContextMenu\":false}"))
    }

    @Test
    fun overrideDisablesUaFeatures() {
        assertFalse(minimal.copy(userAgentOverride = "Custom/1.0").uaFeaturesActive)
    }

    @Test
    fun sessionConfigCarriesProfileValues() {
        val profile = example.copy(pauseOnPowerSave = true, newWindowShortcut = KeyCombo("KEYCODE_N", setOf(Modifier.CTRL)))
        val config = profile.sessionConfig()
        assertEquals(profile.internalDomains, config.internalDomains)
        assertEquals(profile.oauthDomains, config.oauthDomains)
        assertTrue(config.pauseOnPowerSave)
        assertTrue(config.enableMultiWindow)
        assertEquals(profile.appShortcuts, config.appShortcuts)
        assertEquals(ShortcutSpec(NEW_WINDOW_LABEL, "KEYCODE_N", setOf(Modifier.CTRL)), config.newWindowShortcut)
        assertNull(minimal.newWindowShortcutSpec)
    }

    // ----- App ids -----

    @Test
    fun appIdFromName() {
        assertEquals("example", AppIds.fromName("Example"))
        assertEquals("googlemaps", AppIds.fromName("Google Maps!"))
        assertEquals("app3dprint", AppIds.fromName("3D Print"))
        assertEquals("app", AppIds.fromName("日本"))
    }

    @Test
    fun uniqueAppIdAddsSuffix() {
        assertEquals("example", AppIds.unique("Example", emptySet()))
        assertEquals("example2", AppIds.unique("Example", setOf("example")))
        assertEquals("example3", AppIds.unique("Example", setOf("example", "example2")))
    }
}
