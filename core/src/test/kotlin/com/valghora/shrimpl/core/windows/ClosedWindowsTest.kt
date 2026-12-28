package com.valghora.shrimpl.core.windows

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What Shrimpl offers after the process of its web apps' windows ended (docs/SHRIMPL_SPEC.md R16.9). */
class ClosedWindowsTest {
    private val figma = OpenWindow("figma", "key1", "https://figma.com/file?id=1#place")
    private val notion = OpenWindow("notion", "key2")
    private val telegram = OpenWindow("telegram", "key3")
    private val windows = listOf(figma, notion)

    private fun told(end: WindowsEnd, windows: List<OpenWindow> = this.windows, at: Long = NOW, last: LastCrash? = null, offered: ClosedWindows? = null) =
        ClosedWindows.of(end, windows, at, last, offered)

    private fun List<OpenWindow>?.apps() = this?.map { it.appId }

    @Test
    fun onlyWhatTheUserDidNotCloseIsOffered() {
        val crash = told(WindowsEnd.UNEXPECTED)
        assertEquals(ClosedWindows.Why.UNEXPECTED, crash?.why)
        assertEquals("the place in the page isn't kept", listOf("https://figma.com/file?id=1", null), crash?.windows?.map { it.address })
        assertEquals(ClosedWindows.Why.UPDATE, told(WindowsEnd.UPDATE)?.why)
        assertNull(told(WindowsEnd.USER))
        assertNull(told(WindowsEnd.UNEXPECTED, windows = emptyList()))
    }

    /** Only the sites that were open both times are left out. */
    @Test
    fun aSiteOpenInTwoCrashesSoonAfterEachOtherClosedAgain() {
        val last = LastCrash.of(WindowsEnd.UNEXPECTED, windows, at = 100, last = null)
        val second = listOf(notion, telegram)
        fun told(at: Long, end: WindowsEnd = WindowsEnd.UNEXPECTED) = told(end, second, at, last)
        assertEquals(listOf("notion") to listOf("telegram"), told(100 + ClosedWindows.AGAIN_MS)?.let { it.again.apps() to it.windows.apps() })
        assertEquals("much later", second.apps(), told(101 + ClosedWindows.AGAIN_MS)?.windows.apps())
        assertEquals("an update is no trouble", second.apps(), told(101, WindowsEnd.UPDATE)?.windows.apps())
        assertEquals("it wasn't a crash", last, LastCrash.of(WindowsEnd.UPDATE, second, at = 101, last))
    }

    @Test
    fun whatIsStillOfferedStays() {
        val offered = told(WindowsEnd.UPDATE, at = NOW - 1)
        assertEquals("the user's own end changes nothing", offered, told(WindowsEnd.USER, offered = offered))
        val both = told(WindowsEnd.UNEXPECTED, listOf(notion.copy(address = "https://notion.com/"), telegram), offered = offered)
        assertEquals(ClosedWindows.Why.UNEXPECTED, both?.why)
        assertEquals(listOf("figma", "notion", "telegram"), both?.windows.apps())
        assertEquals("where it was last", "https://notion.com/", both?.windows?.get(1)?.address)
        val again = told(WindowsEnd.UNEXPECTED, listOf(notion), last = LastCrash(setOf("key2"), NOW), offered = both)
        assertEquals(listOf("figma", "telegram") to listOf("notion"), again?.let { it.windows.apps() to it.again.apps() })
    }

    @Test
    fun aRemovedAppIsForgottenAndAnOldOfferToo() {
        val offered = requireNotNull(told(WindowsEnd.UNEXPECTED))
        assertEquals(listOf("notion"), offered.without(setOf("key2"), NOW)?.windows.apps())
        assertNull(offered.without(emptySet(), NOW))
        assertEquals(offered, offered.without(setOf("key1", "key2"), NOW + ClosedWindows.OFFERED_MS))
        assertNull(offered.without(setOf("key1", "key2"), NOW + ClosedWindows.OFFERED_MS + 1))
    }

    @Test
    fun itReadsWhatItWroteAndNothingElse() {
        val open = OpenWindows(boot = 3, since = 5, windows)
        assertEquals(open, OpenWindows.decode(OpenWindows.encode(open)))
        assertNull(OpenWindows.decode(OpenWindows.encode(open).dropLast(5)))
        val closed = ClosedWindows(ClosedWindows.Why.UPDATE, windows, listOf(telegram), at = 7)
        assertEquals(closed, ClosedWindows.decode(ClosedWindows.encode(closed)))
        assertNull(ClosedWindows.decode("{}"))
        val last = LastCrash(setOf("key1"), since = 7)
        assertEquals(last, LastCrash.decode(LastCrash.encode(last)))
    }

    private companion object {
        const val NOW = 1_000_000_000L
    }
}
