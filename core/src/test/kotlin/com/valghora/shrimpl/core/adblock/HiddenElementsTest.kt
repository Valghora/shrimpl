package com.valghora.shrimpl.core.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Hide element keeps (docs/TEMPLATE_SPEC.md T5.10) and the stylesheet that hides it (T6.20). */
class HiddenElementsTest {
    private val banner = HiddenElement("#banner", "Banner")
    private val promo = HiddenElement("div.promo > a:nth-of-type(2)", "Promo")

    @Test
    fun takesPlainSelectorsTheListsCouldHide() {
        assertTrue(HiddenElements.isValid("#banner"))
        assertTrue(HiddenElements.isValid("body > div.main > aside:nth-of-type(2)"))
        assertTrue(HiddenElements.isValid("a[href=\"##\"]"))
        assertTrue(HiddenElements.isValid("x".repeat(HiddenElements.MAX_SELECTOR_LENGTH)))
    }

    @Test
    fun refusesSelectorsThatCouldBreakTheStylesheet() {
        listOf(
            "",
            " #banner",
            "#banner ",
            "div{display:block}",
            "div}body{color:red",
            "div /* note */",
            "a[href=\"x\"",
            "div:has-text(Ads)",
            "div:-abp-has(span)",
            "div\nspan",
            "<script>",
            "x".repeat(HiddenElements.MAX_SELECTOR_LENGTH + 1),
        ).forEach { assertFalse("'$it' must be refused", HiddenElements.isValid(it)) }
    }

    @Test
    fun addsLastAndMovesASelectorHiddenAgainToTheEnd() {
        val list = HiddenElements.add(HiddenElements.add(emptyList(), banner), promo)
        assertEquals(listOf(banner, promo), list)
        val again = HiddenElements.add(list, HiddenElement("#banner", "Top banner"))
        assertEquals(listOf(promo, HiddenElement("#banner", "Top banner")), again)
    }

    @Test
    fun anInvalidSelectorLeavesTheListAsItIs() {
        val list = listOf(banner)
        assertSame(list, HiddenElements.add(list, HiddenElement("div{}", "Bad")))
    }

    @Test
    fun keepsAtMostTheLimitDroppingTheOldest() {
        val full = (1..HiddenElements.MAX_COUNT).map { HiddenElement("#e$it", "E$it") }
        val added = HiddenElements.add(full, HiddenElement("#new", "New"))
        assertEquals(HiddenElements.MAX_COUNT, added.size)
        assertEquals("#e2", added.first().selector)
        assertEquals("#new", added.last().selector)
    }

    @Test
    fun removesBySelector() {
        assertEquals(listOf(promo), HiddenElements.remove(listOf(banner, promo), "#banner"))
        assertEquals(listOf(banner), HiddenElements.remove(listOf(banner), "#other"))
    }

    @Test
    fun labelsAreOneTrimmedLineCutWithAnEllipsis() {
        assertEquals("Sign up now", HiddenElements.label("  Sign up\n\t now  "))
        val long = HiddenElements.label("word ".repeat(40))
        assertEquals(HiddenElements.MAX_LABEL_LENGTH, long.length)
        assertTrue(long.endsWith("…"))
        assertEquals("", HiddenElements.label("   "))
    }

    @Test
    fun theStylesheetHidesEachSelectorInGroups() {
        assertEquals("", HiddenElements.css(emptyList()))
        assertEquals(":is(#banner,div.promo > a:nth-of-type(2)){display:none!important}", HiddenElements.css(listOf(banner, promo)))
        val many = (1..201).map { HiddenElement("#e$it", "E$it") }
        assertEquals(2, Regex(":is\\(").findAll(HiddenElements.css(many)).count())
    }

    @Test
    fun theStylesheetLeavesOutWhatIsNotValid() {
        assertEquals(":is(#banner){display:none!important}", HiddenElements.css(listOf(banner, HiddenElement("a{}", "Bad"), banner)))
    }

    @Test
    fun roundTripsThroughJson() {
        val list = listOf(banner, promo)
        assertEquals(list, HiddenElements.decode(HiddenElements.encode(list)))
    }

    @Test
    fun decodingDropsWhatAddWouldNotTake() {
        val text = """[{"selector":"#banner","label":"Banner"},{"selector":"a{}","label":"Bad"},{"selector":"#banner","label":"Again"}]"""
        assertEquals(listOf(HiddenElement("#banner", "Again")), HiddenElements.decode(text))
    }

    @Test
    fun aDamagedStoreDecodesAsNothingHidden() {
        assertEquals(emptyList<HiddenElement>(), HiddenElements.decode("not json"))
        assertEquals(emptyList<HiddenElement>(), HiddenElements.decode("""{"selector":"#a"}"""))
        assertEquals(emptyList<HiddenElement>(), HiddenElements.decode("""[{"label":"No selector"}]"""))
    }
}
