package com.valghora.shrimpl.core.profile

import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.MenuAction.APP_OPTIONS
import com.valghora.shrimpl.core.MenuAction.COPY_LINK
import com.valghora.shrimpl.core.MenuAction.HIDE_ELEMENT
import com.valghora.shrimpl.core.MenuAction.OPEN_LINK
import com.valghora.shrimpl.core.MenuAction.SAVE_IMAGE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The context menu as the user arranged it (docs/TEMPLATE_SPEC.md T5.13). */
class MenuLayoutTest {
    private val asItComes = MenuLayout()

    @Test
    fun itemsMoveLeaveAndComeBack() {
        assertEquals(MenuAction.entries, asItComes.items)
        val moved = asItComes.moved(HIDE_ELEMENT, -1)
        assertEquals(listOf(COPY_LINK, OPEN_LINK, HIDE_ELEMENT, SAVE_IMAGE, APP_OPTIONS), moved.items)
        assertEquals("already first", asItComes, asItComes.moved(COPY_LINK, -1))
        val out = moved.without(COPY_LINK).without(SAVE_IMAGE)
        assertEquals(listOf(OPEN_LINK, HIDE_ELEMENT, APP_OPTIONS) to listOf(COPY_LINK, SAVE_IMAGE), out.items to out.others)
        assertEquals(listOf(SAVE_IMAGE, COPY_LINK), out.moved(COPY_LINK, 1).others)
        assertEquals("right above Settings", listOf(OPEN_LINK, HIDE_ELEMENT, COPY_LINK, APP_OPTIONS), out.with(COPY_LINK).items)
        // Put back by hand it is the menu as it comes, so it takes new items as that does.
        assertEquals(asItComes, moved.moved(HIDE_ELEMENT, 1))
        assertEquals(asItComes, asItComes.without(HIDE_ELEMENT).with(HIDE_ELEMENT))
    }

    /** Settings is the way back, whatever a stored layout says. */
    @Test
    fun settingsNeverLeaves() {
        val without = MenuLayout(listOf("copy-link"), listOf("settings"))
        assertTrue(APP_OPTIONS in without.items && APP_OPTIONS !in without.others)
    }

    /** A layout from before an item existed gets it right above Settings, and one from a later version keeps what is unknown here. */
    @Test
    fun itemsOfOtherVersionsAreKept() {
        val earlier = MenuLayout(listOf("save-image", "settings", "copy-link"), listOf("open-link"))
        assertEquals(listOf(SAVE_IMAGE, HIDE_ELEMENT, APP_OPTIONS, COPY_LINK), earlier.items)
        val later = MenuLayout(listOf("com.example.qr/show", "copy-link", "settings"), listOf("translate"))
        assertEquals(listOf(COPY_LINK, OPEN_LINK, SAVE_IMAGE, HIDE_ELEMENT, APP_OPTIONS), later.items)
        val changed = later.without(COPY_LINK)
        assertTrue("com.example.qr/show" in changed.shown && "translate" in changed.out)
    }

    @Test
    fun onlyALayoutIsRead() {
        val layout = asItComes.without(SAVE_IMAGE)
        assertEquals(layout, MenuLayout.decode(layout.encode()))
        val wrong = listOf("", "[]", """{"shown":3}""", """{"shown":["a","a"]}""", """{"shown":["a"],"out":["a"]}""", """{"shown":["<b>"]}""", """{"shown":${List(MenuLayout.MAX_ITEMS + 1) { "\"i$it\"" }}}""")
        wrong.forEach { assertNull(it, MenuLayout.decode(it)) }
        assertEquals(listOf("menu"), errorFields(MenuLayout(listOf("a b"))))
    }

    private fun errorFields(menu: MenuLayout): List<String> {
        val profile = Profile(name = "Mail", appId = "mail", startUrl = "https://mail.example/", internalDomains = listOf("mail.example"), iconBackground = "#112233", menu = menu)
        return ProfileValidator.validate(profile).map { it.field }
    }
}
