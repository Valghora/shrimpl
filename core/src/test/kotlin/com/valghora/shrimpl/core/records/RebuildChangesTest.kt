package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.WindowSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The settings a restore leaves waiting until the app's next build (R11.12). */
class RebuildChangesTest {
    private val built = Profile(
        name = "Example",
        appId = "example",
        startUrl = "https://example.com/",
        internalDomains = listOf("example.com"),
        iconBackground = "#3367D6",
    )

    /** [built] with every setting that waits for a rebuild changed. */
    private val wanted = built.copy(
        name = "Example 2",
        startUrl = "https://example.org/",
        internalDomains = listOf("example.org"),
        allowMicrophone = !built.allowMicrophone,
        allowCamera = !built.allowCamera,
        allowNotifications = !built.allowNotifications,
        allowLocation = !built.allowLocation,
        stayConnected = !built.stayConnected,
        enableMultiWindow = !built.enableMultiWindow,
        defaultWindowDp = WindowSize(1000, 700),
        minWindowDp = WindowSize(300, 300),
    )

    @Test
    fun theChangesTakeTheBuiltProfileToTheWantedOne() {
        val changes = RebuildChanges.between(built, wanted)
        assertEquals(wanted, changes.applyTo(built))
        assertTrue(LiveSettings.needsRebuild(built, wanted))
    }

    @Test
    fun aSettingSetBackIsNoChange() {
        assertEquals(RebuildChanges(), RebuildChanges.between(built, built))
        val back = RebuildChanges.between(built, wanted.copy(name = built.name))
        assertNull(back.name)
        assertEquals(wanted.allowCamera, back.allowCamera)
    }

    @Test
    fun aBuildThatHasSomeOfTheChangesLeavesTheRestWaiting() {
        val changes = RebuildChanges.between(built, wanted)
        assertEquals("the rebuild that made them", RebuildChanges(), changes.against(wanted))
        assertEquals(RebuildChanges(name = wanted.name), changes.against(wanted.copy(name = built.name)))
    }
}
