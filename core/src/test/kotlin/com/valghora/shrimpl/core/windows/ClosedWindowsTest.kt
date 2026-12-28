package com.valghora.shrimpl.core.windows

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What Shrimpl offers after the process of its web apps' windows ended (docs/SHRIMPL_SPEC.md R16.9). */
class ClosedWindowsTest {
    private val windows = listOf(OpenWindow("figma", "key1", "https://figma.com/file"), OpenWindow("notion", "key2"))

    private fun why(end: WindowsEnd, at: Long = 1_000_000, reopenedAt: Long = 0, windows: List<OpenWindow> = this.windows) =
        ClosedWindows.of(end, windows, at, reopenedAt)?.why

    @Test
    fun onlyWhatTheUserDidNotCloseIsOffered() {
        assertEquals(ClosedWindows.Why.UNEXPECTED, why(WindowsEnd.UNEXPECTED))
        assertEquals(ClosedWindows.Why.UPDATE, why(WindowsEnd.UPDATE))
        assertNull(why(WindowsEnd.USER))
        assertNull(why(WindowsEnd.UNEXPECTED, windows = emptyList()))
    }

    @Test
    fun theSameTroubleSoonAfterReopeningIsAgain() {
        assertEquals(ClosedWindows.Why.AGAIN, why(WindowsEnd.UNEXPECTED, reopenedAt = 1_000_000 - ClosedWindows.AGAIN_MS))
        assertEquals(ClosedWindows.Why.UNEXPECTED, why(WindowsEnd.UNEXPECTED, reopenedAt = 1_000_000 - ClosedWindows.AGAIN_MS - 1))
        assertEquals("before they were reopened", ClosedWindows.Why.UNEXPECTED, why(WindowsEnd.UNEXPECTED, reopenedAt = 1_000_001))
        assertEquals("an update is no trouble", ClosedWindows.Why.UPDATE, why(WindowsEnd.UPDATE, reopenedAt = 1_000_000))
    }

    @Test
    fun itReadsWhatItWroteAndNothingElse() {
        val open = OpenWindows(boot = 3, since = 5, windows)
        assertEquals(open, OpenWindows.decode(OpenWindows.encode(open)))
        assertNull(OpenWindows.decode(OpenWindows.encode(open).dropLast(5)))
        val closed = ClosedWindows(ClosedWindows.Why.AGAIN, windows)
        assertEquals(closed, ClosedWindows.decode(ClosedWindows.encode(closed)))
        assertNull(ClosedWindows.decode("{}"))
    }
}
