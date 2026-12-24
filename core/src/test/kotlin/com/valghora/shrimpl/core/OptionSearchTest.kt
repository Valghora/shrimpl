package com.valghora.shrimpl.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What App options' search finds (docs/TEMPLATE_SPEC.md T5.8). */
class OptionSearchTest {
    private val texts = listOf("Power", "Pause in battery saver", "Saves battery, but notifications don't arrive")

    @Test
    fun partsOfWordsMatchInAnyCaseAndAnyText() {
        listOf("battery", "NOTIF", "pow", " saver ").forEach { assertTrue(it, OptionSearch.matches(it, texts)) }
    }

    @Test
    fun everyWordHasToMatchInAnyOrder() {
        assertTrue(OptionSearch.matches("saver  pause", texts))
        assertTrue("words from different texts", OptionSearch.matches("power arrive", texts))
        assertFalse(OptionSearch.matches("battery camera", texts))
    }

    @Test
    fun aBlankQueryFindsNothing() {
        listOf("", "   ").forEach { assertFalse("\"$it\"", OptionSearch.matches(it, texts)) }
    }
}
