package com.valghora.shrimpl.core.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One pass over a list builds the same filters as the separate parsers (docs/TEMPLATE_SPEC.md T6.19,
 * T6.20; docs/SHRIMPL_SPEC.md R15.2), and pattern rules aren't compiled until a request meets them.
 */
class ParsedFiltersTest {
    private val list = """
        [Adblock Plus 2.0]
        ! A mix of what EasyList, EasyPrivacy and the app banners list hold.
        ||ads.example^
        ||cdn.example^${'$'}third-party
        /banner/*/ad.
        @@||ads.example/allowed^
        /tracker\.(js|gif)/
        ||popup.example^${'$'}popup
        ##.ad-slot
        shop.example##.promo
        shop.example#@#.ad-slot
        shop.example#${'$'}#.sheet { display: none !important; }
        @@||news.example^${'$'}generichide
        example.com#%#//scriptlet('x')
        /bad[regex/
    """.trimIndent()

    private val urls = listOf(
        "https://ads.example/x.js" to "news.example",
        "https://ads.example/allowed/x" to "news.example",
        "https://cdn.example/lib.js" to "news.example",
        "https://site.example/banner/top/ad.png" to "site.example",
        "https://t.example/tracker.js" to "site.example",
        "https://ok.example/page" to "site.example",
    )

    @Test
    fun onePassMatchesTheSeparateParsers() {
        val parsed = ParsedFilters.parse(list)
        val network = FilterEngine.parse(list)
        val hiding = CosmeticFilter.parse(list)
        assertEquals(network.ruleCount, parsed.network.ruleCount)
        assertEquals(hiding.ruleCount, parsed.hiding.ruleCount)
        assertEquals(network.ruleCount + hiding.ruleCount, parsed.ruleCount)
        assertEquals(parsed.ruleCount, FilterList.countRules(list))
        urls.forEach { (url, page) ->
            assertEquals(url, network.shouldBlock(url, page, thirdParty = true), parsed.network.shouldBlock(url, page, thirdParty = true))
            assertEquals(url, network.shouldBlockPopup(url, page, true), parsed.network.shouldBlockPopup(url, page, true))
        }
        assertEquals(hiding.generic, parsed.hiding.generic)
        assertEquals(hiding.genericStyles, parsed.hiding.genericStyles)
        val sites = listOf("shop.example", "news.example")
        assertEquals(hiding.site(sites), parsed.hiding.site(sites))
    }

    @Test
    fun theListBlocksWhatItSays() {
        val network = ParsedFilters.parse(list).network
        assertTrue(network.shouldBlock("https://ads.example/x.js", "news.example", thirdParty = true))
        assertFalse(network.shouldBlock("https://ads.example/allowed/x", "news.example", thirdParty = true))
        assertTrue(network.shouldBlock("https://t.example/tracker.gif", "site.example", thirdParty = true))
        assertFalse(network.shouldBlock("https://ok.example/page", "site.example", thirdParty = true))
        assertTrue(ParsedFilters.parse(list).hiding.site(listOf("news.example")).getValue("news.example").genericHide)
    }

    @Test
    fun patternRulesCompileOnFirstUse() {
        val pattern = FilterRule.parse("/banner/*/ad.") as FilterRule.Pattern
        assertFalse("compiled while parsing", pattern.isCompiled)
        val request = "https://site.example/banner/top/ad.png".let {
            FilterEngine.Request(it, it, "site.example", "site.example", false, FilterEngine.tokensOf(it))
        }
        assertTrue(pattern.matches(request))
        assertTrue(pattern.isCompiled)
    }

    @Test
    fun regexRulesCompileOnceWhileParsing() {
        val pattern = FilterRule.parse("/tracker\\.(js|gif)/") as FilterRule.Pattern
        assertTrue(pattern.isCompiled)
        assertNull("an invalid expression is left out", FilterRule.parse("/bad[regex/"))
    }
}
