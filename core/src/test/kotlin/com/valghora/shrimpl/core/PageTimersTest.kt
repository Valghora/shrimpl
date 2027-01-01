package com.valghora.shrimpl.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** One window's sleep never stops another's timers, and a new window always has its own (docs/TEMPLATE_SPEC.md T8.3). */
class PageTimersTest {
    private val calls = mutableListOf<String>()
    private val timers = PageTimers<String>({ calls += "stop $it" }, { calls += "resume $it" })

    @Test
    fun theyStopOnlyWhileEveryWindowSleeps() {
        timers.set("mail", awake = true)
        timers.set("chat", awake = true)
        timers.set("mail", awake = false)
        assertEquals("chat is awake", emptyList<String>(), calls)
        timers.set("chat", awake = false)
        timers.set("mail", awake = true)
        assertEquals(listOf("stop chat", "resume mail"), calls)
    }

    @Test
    fun theLastWindowAwakeStopsThemAsItCloses() {
        timers.set("mail", awake = false)
        timers.set("chat", awake = true)
        timers.closing("chat")
        assertEquals(listOf("stop mail", "resume chat", "stop chat"), calls)
    }

    @Test
    fun aWindowOpenedAfterOneClosedAsleepGetsItsTimers() {
        timers.set("mail", awake = false)
        timers.closing("mail")
        timers.set("mail again", awake = true)
        assertEquals(listOf("stop mail", "resume mail again"), calls)
    }
}
