package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileForm
import com.valghora.shrimpl.core.profile.WindowSize
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Every setting a web app or a restore can change (R11.9 to R11.12) goes through several lists of
 * settings, field by field. A field missing in one of them would silently lose that setting, so each
 * is changed here by itself and followed through all of them.
 */
class EverySettingTest {
    private val profile = Profile(
        name = "Example",
        appId = "example",
        startUrl = "https://example.com/",
        internalDomains = listOf("example.com"),
        iconBackground = "#3367D6",
    )

    /** The settings that apply at once (R11.10), each changed by itself. */
    private val live: Map<String, (Profile) -> Profile> = mapOf(
        "userAgentMode" to { it.copy(userAgentMode = UaMode.DESKTOP) },
        "headerMode" to { it.copy(headerMode = HeaderMode.CUSTOM) },
        "headerColor" to { it.copy(headerColor = "#112233") },
        "darkMode" to { it.copy(darkMode = DarkMode.DARK) },
        "pullToRefresh" to { it.copy(pullToRefresh = false) },
        "adBlocking" to { it.copy(adBlocking = AdBlocking.ADS) },
        "hideAppBanners" to { it.copy(hideAppBanners = true) },
        "pauseWhenScreenOff" to { it.copy(pauseWhenScreenOff = false) },
        "pauseOnPowerSave" to { it.copy(pauseOnPowerSave = true) },
        "hiddenElements" to { it.copy(hiddenElements = listOf(HiddenElement("#banner", "Banner"))) },
        "menu" to { it.copy(menu = MenuLayout().without(MenuAction.SAVE_IMAGE)) },
    )

    /** The settings in the APK, which need a rebuild, each changed by itself. */
    private val rebuild: Map<String, (Profile) -> Profile> = mapOf(
        "name" to { it.copy(name = "Example 2") },
        "startUrl" to { it.copy(startUrl = "https://example.com/start") },
        "internalDomains" to { it.copy(internalDomains = listOf("example.com", "example.org")) },
        "allowMicrophone" to { it.copy(allowMicrophone = true) },
        "allowCamera" to { it.copy(allowCamera = true) },
        "allowNotifications" to { it.copy(allowNotifications = false) },
        "allowLocation" to { it.copy(allowLocation = true) },
        "stayConnected" to { it.copy(stayConnected = true) },
        "enableMultiWindow" to { it.copy(enableMultiWindow = true) },
        "defaultWindowDp" to { it.copy(defaultWindowDp = WindowSize(1000, 700)) },
        "minWindowDp" to { it.copy(minWindowDp = WindowSize(300, 300)) },
    )

    /** What only Shrimpl changes: a web app has no setting for it, and a backup doesn't hold it. */
    private val neither = setOf(
        "schemaVersion", "appId", "oauthDomains", "userAgentOverride", "uaStoreRedirectFallback", "uaUserToggle",
        "iconBackground", "iconForeground", "allowProtectedMedia", "appShortcuts", "newWindowShortcut",
    )

    private fun fieldsOf(type: Class<*>) = type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()

    @Test
    fun everyFieldIsInOneOfTheLists() {
        assertEquals("a new setting goes in one of the lists above", fieldsOf(Profile::class.java), live.keys + rebuild.keys + neither)
        assertEquals(live.keys, fieldsOf(LiveChanges::class.java))
        assertEquals(live.keys, fieldsOf(LiveSettings::class.java))
        assertEquals(rebuild.keys, fieldsOf(RebuildChanges::class.java))
    }

    @Test
    fun everyLiveSettingComesThrough() = live.forEach { (name, change) ->
        val changed = change(profile)
        assertNotEquals(name, profile, changed)
        val changes = LiveChanges.between(profile, changed)
        assertEquals(name, changed, changes.applyTo(profile))
        assertEquals("$name over older changes", changed, (LiveChanges() + changes).applyTo(profile))
        assertEquals("$name under newer ones", changed, (changes + LiveChanges()).applyTo(profile))
        assertEquals("$name in a backup", changed, LiveChanges.of(changed).applyTo(profile))
        assertEquals("$name in Shrimpl's answer", changed, LiveSettings.of(changed).applyTo(profile))
        assertEquals("$name needs no rebuild", RebuildChanges(), RebuildChanges.between(profile, changed))
    }

    @Test
    fun everySettingThatNeedsARebuildComesThrough() = rebuild.forEach { (name, change) ->
        val changed = change(profile)
        assertNotEquals(name, profile, changed)
        val changes = RebuildChanges.between(profile, changed)
        assertEquals(name, changed, changes.applyTo(profile))
        assertEquals("$name in a backup", changed, RebuildChanges.of(changed).applyTo(profile))
        assertEquals("$name doesn't apply at once", LiveChanges(), LiveChanges.between(profile, changed))
    }

    /** What the app or a restore changes joins an edit page open with edits of its own (R11.9, R11.12). */
    @Test
    fun everySettingJoinsAnOpenForm() {
        val saved = ProfileForm.from(profile)
        val editing = saved.copy(iconBackground = "#000000")
        (live + rebuild).forEach { (name, change) ->
            val changed = ProfileForm.from(change(profile))
            assertEquals(name, changed.copy(iconBackground = "#000000", base = profile), editing.withChanges(saved, changed))
        }
    }
}
