package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.WindowSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The changes App options holds until the app is rebuilt (T5.13, R11.11). */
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
        assertEquals("every setting that waits for a rebuild but the icon, which Shrimpl edits", AppOption.entries.filter { it.rebuild } - AppOption.ICON, changes.options.toList())
    }

    @Test
    fun aSettingSetBackIsNoChange() {
        assertEquals(RebuildChanges(), RebuildChanges.between(built, built))
        assertEquals(emptySet<AppOption>(), RebuildChanges().options)
        val back = RebuildChanges.between(built, wanted.copy(name = built.name))
        assertNull(back.name)
        assertTrue(AppOption.NAME !in back.options)
    }

    @Test
    fun aBuildThatHasSomeOfTheChangesLeavesTheRestWaiting() {
        val changes = RebuildChanges.between(built, wanted)
        assertEquals("the rebuild that made them", RebuildChanges(), changes.against(wanted))
        assertEquals(setOf(AppOption.NAME), changes.against(wanted.copy(name = built.name)).options)
    }

    @Test
    fun undoBringsBackWhatWasReplacedButKeepsAChangeMadeSince() {
        val waited = RebuildChanges(name = "Waited", allowCamera = wanted.allowCamera)
        val restored = RebuildChanges(name = "Restored", stayConnected = wanted.stayConnected)
        assertEquals("nothing changed since", waited, waited.undoing(restored, now = restored, built = built))
        assertEquals("after Discard", waited, waited.undoing(RebuildChanges(), now = RebuildChanges(), built = built))
        assertEquals(
            waited.copy(allowLocation = wanted.allowLocation),
            waited.undoing(restored, now = restored.copy(allowLocation = wanted.allowLocation), built = built),
        )
        assertEquals("the newer name", waited.copy(name = "Newer"), waited.undoing(restored, now = restored.copy(name = "Newer"), built = built))
    }

    @Test
    fun changesAreReadBackAsWritten() {
        val changes = RebuildChanges.between(built, wanted)
        assertEquals(changes, RebuildChanges.decode(changes.encode()))
        assertEquals(RebuildChanges(), RebuildChanges.decode(RebuildChanges().encode()))
        assertNull(RebuildChanges.decode(null))
        assertNull(RebuildChanges.decode("not JSON"))
        assertEquals("a field a newer build added is skipped", RebuildChanges(name = "A"), RebuildChanges.decode("""{"name":"A","later":1}"""))
    }
}
