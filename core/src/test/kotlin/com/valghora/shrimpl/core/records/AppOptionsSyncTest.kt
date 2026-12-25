package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What App options changes at once and sends to Shrimpl ([LiveChanges], R11.9, T5.8), and the live
 * settings Shrimpl answers with ([LiveSettings], R11.10, T5.9).
 */
class AppOptionsSyncTest {
    private val profile = Profile(
        name = "Example",
        appId = "example",
        startUrl = "https://example.com/",
        internalDomains = listOf("example.com"),
        iconBackground = "#3367D6",
    )

    /** Every live setting App options or a restore can change, each away from [profile]'s. */
    private val everyChange = LiveChanges(
        userAgentMode = UaMode.DESKTOP,
        headerMode = HeaderMode.SYSTEM,
        headerColor = "#112233",
        darkMode = DarkMode.DARK,
        pullToRefresh = false,
        adBlocking = AdBlocking.ADS,
        hideAppBanners = true,
        pauseWhenScreenOff = false,
        pauseOnPowerSave = true,
        hiddenElements = listOf(HiddenElement("#banner", "Banner")),
    )

    @Test
    fun everyChangeReachesTheProfileAndNoneNeedsARebuild() {
        val changed = everyChange.applyTo(profile)
        assertEquals(UaMode.DESKTOP, changed.userAgentMode)
        assertEquals(HeaderMode.SYSTEM, changed.headerMode)
        assertEquals("#112233", changed.headerColor)
        assertEquals(DarkMode.DARK, changed.darkMode)
        assertEquals(false, changed.pullToRefresh)
        assertEquals(AdBlocking.ADS, changed.adBlocking)
        assertTrue(changed.hideAppBanners)
        assertFalse(changed.pauseWhenScreenOff)
        assertTrue(changed.pauseOnPowerSave)
        assertEquals(everyChange.hiddenElements, changed.hiddenElements)
        assertFalse(LiveSettings.needsRebuild(profile, changed))
    }

    @Test
    fun aSettingThatDidntChangeStaysAsItIs() {
        assertEquals(profile, LiveChanges().applyTo(profile))
        val changed = everyChange.applyTo(profile)
        assertEquals(changed, LiveChanges().applyTo(changed))
    }

    @Test
    fun newerChangesGoOverOlderOnesAndLeaveTheRest() {
        val newer = LiveChanges(darkMode = DarkMode.LIGHT, hiddenElements = emptyList())
        assertEquals(everyChange.copy(darkMode = DarkMode.LIGHT, hiddenElements = emptyList()), everyChange + newer)
        assertEquals(everyChange, LiveChanges() + everyChange)
        assertEquals(everyChange, everyChange + LiveChanges())
    }

    /** docs/TEMPLATE_SPEC.md T5.14: Undo after an import. */
    @Test
    fun anUndoBringsBackWhatWasThereAndKeepsWhatChangedSince() {
        val applied = LiveChanges(darkMode = DarkMode.LIGHT, headerMode = HeaderMode.CUSTOM, headerColor = "#445566").applyTo(profile)
        fun undone(now: Profile) = LiveChanges.undoing(profile, applied, now).applyTo(now)
        assertEquals("nothing changed since", profile, undone(applied))
        assertEquals("a setting of the import", profile.copy(headerMode = HeaderMode.SYSTEM), undone(applied.copy(headerMode = HeaderMode.SYSTEM)))
        assertEquals("another setting", profile.copy(hideAppBanners = true), undone(applied.copy(hideAppBanners = true)))
        assertEquals("all of them", everyChange.applyTo(profile), undone(everyChange.applyTo(applied)))
    }

    @Test
    fun changesAreReadBackAsWritten() {
        assertEquals(everyChange, LiveChanges.decode(everyChange.encode()))
        assertEquals(LiveChanges(), LiveChanges.decode(null))
        assertEquals("damaged text is no change", LiveChanges(), LiveChanges.decode("{"))
        assertEquals("a value this build doesn't know is no change", LiveChanges(), LiveChanges.decode("""{"darkMode":"purple"}"""))
    }

    @Test
    fun onlyChangesOutsideTheLiveSettingsNeedARebuild() {
        assertFalse(LiveSettings.needsRebuild(profile, profile))
        assertFalse(LiveSettings.needsRebuild(profile, profile.copy(headerMode = HeaderMode.CUSTOM, headerColor = "#000000")))
        assertTrue("Stay connected changes the manifest", LiveSettings.needsRebuild(profile, profile.copy(stayConnected = true)))
        assertTrue(LiveSettings.needsRebuild(profile, profile.copy(name = "Example 2")))
    }

    @Test
    fun liveSettingsRoundTripThroughAProfile() {
        val settings = LiveSettings.of(everyChange.applyTo(profile).copy(headerColor = "#336699"))
        assertEquals(settings, LiveSettings.of(settings.applyTo(profile)))
        assertEquals("#336699", settings.applyTo(profile).headerColor)
    }

    @Test
    fun pullToRefreshStaysUnsetUntilChosen() {
        assertEquals(null, profile.pullToRefresh)
        assertEquals(null, LiveSettings.of(profile).pullToRefresh)
        assertEquals(null, LiveChanges(darkMode = DarkMode.DARK).applyTo(profile).pullToRefresh)
    }

    @Test
    fun theSiteLayoutReplacesAutoWithThisDevicesLayout() {
        val auto = profile.copy(userAgentMode = UaMode.AUTO)
        assertEquals(UaMode.DESKTOP, ProfileForm.from(auto, largeOrPc = true).userAgentMode)
        assertEquals(UaMode.MOBILE, ProfileForm.from(auto, largeOrPc = false).userAgentMode)
        assertEquals(UaMode.MOBILE, ProfileForm.from(profile.copy(userAgentMode = UaMode.MOBILE), largeOrPc = true).userAgentMode)
    }
}
