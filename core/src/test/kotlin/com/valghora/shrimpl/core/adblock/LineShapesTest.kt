package com.valghora.shrimpl.core.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The forms of a list's lines that are read without a regular expression (docs/TEMPLATE_SPEC.md T6.19, T6.20). */
class LineShapesTest {
    @Test
    fun aHidingMarkIsFoundWhereverItIs() {
        assertEquals(0..1, hidingMark("##.ad"))
        assertEquals(5..7, hidingMark("a.com#@#.ad"))
        assertEquals(5..7, hidingMark("a.com#$#body { color: red }"))
        assertEquals("the first of several", 1..2, hidingMark("a##b#@#c"))
        assertEquals("after a # that isn't one", 2..3, hidingMark("#a###b"))
        for (none in listOf("", "#", "a#", "a#@", "a#@b", "||a.com/#top", "#x#")) assertNull(none, hidingMark(none))
    }

    @Test
    fun onlyAWholeHostIsAnAnchoredHost() {
        assertEquals("ads.example.com", anchoredHost("||Ads.Example.com^"))
        assertEquals("a1", anchoredHost("||a1^"))
        for (none in listOf("", "||", "||^", "||a^", "|a.com^", "||a.com", "||a.com^^", "||.a.com^", "||a.com-^", "||a_b.com^", "||a.com/x^", "||a.*^")) {
            assertNull(none, anchoredHost(none))
        }
        assertEquals("inside a longer line", "a.com", anchoredHost("@@||a.com^\$ghide", start = 2, end = 10))
    }
}
