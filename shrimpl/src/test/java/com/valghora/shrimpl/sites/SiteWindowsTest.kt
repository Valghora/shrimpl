package com.valghora.shrimpl.sites

import android.graphics.Rect
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.core.profile.WindowSize
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.ui.TestApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** How Shrimpl's main process sees the web apps in its own windows (docs/SHRIMPL_SPEC.md R16.4, R16.5). */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class SiteWindowsTest {
    /** Android finds a window by its address, so each site has one, and another window of a site has the same. */
    @Test
    fun aWindowsIntentNamesItsSite() {
        val address = SiteAddress("example", "key1")
        assertEquals(address, SiteAddress.of(address.intent(TestApps.app)))
        assertTrue(address.intent(TestApps.app).filterEquals(address.intent(TestApps.app, another = true)))
        assertFalse(address.intent(TestApps.app).filterEquals(SiteAddress("example", "key2").intent(TestApps.app)))
        assertNull(SiteAddress.of(TestApps.app.packageManager.getLaunchIntentForPackage(TestApps.app.packageName)))
    }

    @Test
    fun aWindowIsAsLargeAsTheScreenLetsIt() {
        val screen = Rect(0, 0, 2000, 1000)
        assertEquals(Rect(600, 300, 1400, 700), SiteWindows.bounds(WindowSize(400, 200), 2f, screen, place = 0, bar = 80))
        assertEquals(screen, SiteWindows.bounds(WindowSize(1280, 800), 2f, screen, place = 1, bar = 80))
    }

    /** No window opens right over the one before, and all of them stay on the screen. */
    @Test
    fun eachWindowLeavesTheTitleBarUnderItInSight() {
        val screen = Rect(0, 0, 2000, 1000)
        val places = List(20) { SiteWindows.bounds(WindowSize(400, 200), 2f, screen, place = it, bar = 80) }
        assertEquals(listOf(Rect(600, 300, 1400, 700), Rect(680, 380, 1480, 780)), places.take(2))
        assertTrue("$places", places.all(screen::contains))
        assertTrue("$places", places.zipWithNext().none { (one, next) -> one == next })
    }

    /** The settings a window can't have are off in it, and the record keeps them. */
    @Test
    fun aWindowHasOnlyTheSettingsItCanHave() {
        val all = TestApps.example.profile.copy(stayConnected = true, allowCamera = true, allowMicrophone = true, allowLocation = true)
        // R12.8: only the build that installs apps can leave these to them.
        val asks = BuildConfig.FLAVOR == "play"
        assertEquals(TestApps.example.profile.copy(stayConnected = false, allowCamera = asks, allowMicrophone = asks, allowLocation = asks), all.inWindow(Store.sitePermissions))
    }
}
