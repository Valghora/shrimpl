package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.profile.Profile
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What App options sends to Shrimpl (R11.9, T5.8): the Desktop site (T6.11) and Context menu (T5.5)
 * switches, the hidden elements (T5.10), and the live settings (R11.10, T5.9) with ad blocking (T6.19)
 * and dark mode (T6.21), and Pull to refresh (T5.12).
 */
class AppOptionsSyncTest {
    private val profile = Profile(
        name = "Example",
        appId = "example",
        startUrl = "https://example.com/",
        internalDomains = listOf("example.com"),
        iconBackground = "#3367D6",
    )

    @Test
    fun desktopSiteOnIsDesktopAndOffIsMobile() {
        assertEquals(UaMode.DESKTOP, AppOptionsSync.apply(profile, desktopSite = true, linkMenu = null).userAgentMode)
        assertEquals(UaMode.MOBILE, AppOptionsSync.apply(profile, desktopSite = false, linkMenu = null).userAgentMode)
    }

    @Test
    fun theLinkMenuSwitchSetsTheMenu() {
        assertEquals(true, AppOptionsSync.apply(profile, desktopSite = null, linkMenu = true).nativeContextMenu)
        assertEquals(false, AppOptionsSync.apply(profile.copy(nativeContextMenu = true), null, linkMenu = false).nativeContextMenu)
    }

    @Test
    fun aSwitchNotSentLeavesItsSetting() {
        assertEquals(profile, AppOptionsSync.apply(profile, desktopSite = null, linkMenu = null))
    }

    @Test
    fun onlyChangesOutsideTheLiveSettingsNeedARebuild() {
        val live = profile.copy(userAgentMode = UaMode.DESKTOP, nativeContextMenu = true, pauseWhenScreenOff = false, pauseOnPowerSave = true)
        assertEquals(false, LiveSettings.needsRebuild(profile, live))
        assertEquals("Stay connected changes the manifest", true, LiveSettings.needsRebuild(profile, profile.copy(stayConnected = true)))
        assertEquals(false, LiveSettings.needsRebuild(profile, profile))
        assertEquals(true, LiveSettings.needsRebuild(profile, profile.copy(name = "Example 2")))
        assertEquals(true, LiveSettings.needsRebuild(profile, live.copy(headerColor = "#000000")))
    }

    @Test
    fun liveSettingsRoundTripThroughAProfile() {
        val settings = LiveSettings(UaMode.MOBILE, nativeContextMenu = true, pauseWhenScreenOff = false, pauseOnPowerSave = true)
        assertEquals(settings, LiveSettings.of(settings.applyTo(profile)))
    }

    @Test
    fun thePanelSetsTheAdBlockingLevelAndDarkModeLive() {
        assertEquals(AdBlocking.ADS, AppOptionsSync.apply(profile, null, null, AdBlocking.ADS).adBlocking)
        assertEquals(DarkMode.DARK, AppOptionsSync.apply(profile, null, null, darkMode = DarkMode.DARK).darkMode)
        assertEquals(DarkMode.LIGHT, AppOptionsSync.apply(profile, null, null).darkMode)
        assertEquals(false, LiveSettings.needsRebuild(profile, profile.copy(adBlocking = AdBlocking.ADS_AND_TRACKERS)))
        assertEquals(false, LiveSettings.needsRebuild(profile, profile.copy(darkMode = DarkMode.DARK)))
        assertEquals(true, AppOptionsSync.apply(profile, null, null, appBanners = true).hideAppBanners)
        assertEquals(false, AppOptionsSync.apply(profile, null, null).hideAppBanners)
        assertEquals(false, LiveSettings.needsRebuild(profile, profile.copy(hideAppBanners = true)))
        val dark = LiveSettings.of(profile).copy(darkMode = DarkMode.DARK, hideAppBanners = true)
        assertEquals(dark, LiveSettings.of(dark.applyTo(profile)))
    }

    @Test
    fun theSiteLayoutReplacesAutoWithThisDevicesLayout() {
        val auto = profile.copy(userAgentMode = UaMode.AUTO)
        assertEquals(UaMode.DESKTOP, com.valghora.shrimpl.core.profile.ProfileForm.from(auto, largeOrPc = true).userAgentMode)
        assertEquals(UaMode.MOBILE, com.valghora.shrimpl.core.profile.ProfileForm.from(auto, largeOrPc = false).userAgentMode)
        val chosen = profile.copy(userAgentMode = UaMode.MOBILE)
        assertEquals(UaMode.MOBILE, com.valghora.shrimpl.core.profile.ProfileForm.from(chosen, largeOrPc = true).userAgentMode)
    }

    @Test
    fun pullToRefreshIsALiveSettingThatStaysUnsetUntilChosen() {
        assertEquals(null, profile.pullToRefresh)
        assertEquals(false, AppOptionsSync.apply(profile, null, null, pullToRefresh = false).pullToRefresh)
        assertEquals(true, AppOptionsSync.apply(profile, null, null, pullToRefresh = true).pullToRefresh)
        assertEquals("a switch not sent leaves the record's", false, AppOptionsSync.apply(profile.copy(pullToRefresh = false), null, null).pullToRefresh)
        assertEquals(false, LiveSettings.needsRebuild(profile, profile.copy(pullToRefresh = true)))
        val off = LiveSettings.of(profile).copy(pullToRefresh = false)
        assertEquals(off, LiveSettings.of(off.applyTo(profile)))
        assertEquals(null, LiveSettings.of(profile).pullToRefresh)
    }

    @Test
    fun hiddenElementsReplaceTheListAndAreALiveSetting() {
        val list = listOf(HiddenElement("#banner", "Banner"), HiddenElement(".promo", "Promo"))
        val withList = profile.copy(hiddenElements = list)
        assertEquals(list, AppOptionsSync.apply(profile, null, null, hiddenElements = list).hiddenElements)
        assertEquals(emptyList<HiddenElement>(), AppOptionsSync.apply(withList, null, null, hiddenElements = emptyList()).hiddenElements)
        assertEquals("a list not sent leaves the record's", list, AppOptionsSync.apply(withList, null, null).hiddenElements)
        assertEquals(false, LiveSettings.needsRebuild(profile, withList))
        assertEquals(list, LiveSettings.of(withList).hiddenElements)
        assertEquals(withList, LiveSettings.of(withList).applyTo(profile))
    }
}
