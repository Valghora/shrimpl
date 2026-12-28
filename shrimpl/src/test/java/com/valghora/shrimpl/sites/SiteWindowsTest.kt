package com.valghora.shrimpl.sites

import android.graphics.Rect
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.profile.WindowSize
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.ui.TestApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
        assertEquals(Rect(600, 300, 1400, 700), SiteWindows.centered(WindowSize(400, 200), 2f, screen))
        assertEquals(screen, SiteWindows.centered(WindowSize(1280, 800), 2f, screen))
    }

    /** The settings a window can't have are off in it, and the record keeps them. */
    @Test
    fun aWindowHasOnlyTheSettingsItsBackendSupports() {
        val backend = TestApps.app.container.backends.of(BackendRef.SITE_WINDOW)
        val all = TestApps.example.profile.copy(stayConnected = true, allowCamera = true, allowMicrophone = true, allowLocation = true)
        val shown = all.inWindow(Store.sitePermissions)
        assertEquals(backend.supports(AppOption.CAMERA), shown.allowCamera)
        assertEquals(backend.supports(AppOption.MICROPHONE), shown.allowMicrophone)
        assertEquals(backend.supports(AppOption.LOCATION), shown.allowLocation)
        assertEquals(backend.supports(AppOption.STAY_CONNECTED), shown.stayConnected)
        assertNotEquals(all, shown)
        // R12.8: only the build that installs apps can leave these to them.
        assertEquals(TestApps.app.container.backends.builder == null, Store.sitePermissions)
    }
}
