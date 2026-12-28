package com.valghora.shrimpl

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * docs/SHRIMPL_SPEC.md R12.3: the debug build (the variant these tests run) has its own app ID and
 * name, so it installs beside a release instead of failing to update it.
 */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class DebugIdentityTest {
    @Test
    fun theDebugBuildInstallsBesideARelease() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // R12.8: the Play build is an app of its own, never one that takes the standard build's place.
        val id = if (BuildConfig.FLAVOR == "play") "com.valghora.shrimpl.play.debug" else "com.valghora.shrimpl.debug"
        assertEquals(id, BuildConfig.APPLICATION_ID)
        assertEquals(id, context.packageName)
        assertEquals("Shrimpl Debug", context.getString(R.string.app_name))
    }
}
