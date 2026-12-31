package com.valghora.shrimpl.core.profile

import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.MenuAction.APP_OPTIONS
import com.valghora.shrimpl.core.MenuAction.BACK
import com.valghora.shrimpl.core.MenuAction.COPY_LINK
import com.valghora.shrimpl.core.MenuAction.HIDE_ELEMENT
import com.valghora.shrimpl.core.MenuAction.NAVIGATION
import com.valghora.shrimpl.core.MenuAction.OPEN_LINK
import com.valghora.shrimpl.core.MenuAction.PRINT
import com.valghora.shrimpl.core.MenuAction.SAVE_IMAGE
import com.valghora.shrimpl.core.MenuAction.SHARE_PAGE
import com.valghora.shrimpl.core.MenuPress
import com.valghora.shrimpl.core.MenuPress.EMPTY
import com.valghora.shrimpl.core.MenuPress.IMAGE
import com.valghora.shrimpl.core.MenuPress.LINK
import com.valghora.shrimpl.core.profile.MenuDrag.Line
import com.valghora.shrimpl.core.profile.MenuDrag.Step
import com.valghora.shrimpl.core.profile.PressMenu.Place
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.LiveChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The context menus as the user arranged them (docs/TEMPLATE_SPEC.md T5.13). */
class MenuLayoutTest {
    private val asItComes = MenuLayout()
    private val separator = MenuEntry.separator

    private fun menu(vararg lines: Any) = PressMenu(lines.map { if (it is MenuAction) MenuEntry(it) else it as MenuEntry })
    private fun submenu(name: String, vararg items: MenuAction) = MenuEntry.submenu(name, items.map(::MenuEntry))

    @Test
    fun eachPressComesWithItsMenu() {
        assertEquals(menu(COPY_LINK, OPEN_LINK, separator, HIDE_ELEMENT, APP_OPTIONS), asItComes[LINK])
        assertEquals(menu(SAVE_IMAGE, COPY_LINK, OPEN_LINK, separator, HIDE_ELEMENT, APP_OPTIONS), asItComes[IMAGE])
        assertEquals(menu(NAVIGATION, SHARE_PAGE, HIDE_ELEMENT, APP_OPTIONS), asItComes[EMPTY])
        // What each can have is what the Add page lists.
        MenuPress.entries.forEach { press -> assertTrue(MenuLayout.itemsFor(press).containsAll(asItComes[press].entries.mapNotNull { it.action })) }
        assertFalse(COPY_LINK in MenuLayout.itemsFor(EMPTY) || SAVE_IMAGE in MenuLayout.itemsFor(LINK))
    }

    @Test
    fun oneMenuIsArrangedAndResetAlone() {
        val arranged = asItComes.with(LINK, menu(APP_OPTIONS, COPY_LINK)).with(EMPTY, menu(BACK, APP_OPTIONS))
        assertEquals(menu(APP_OPTIONS, COPY_LINK), arranged[LINK])
        assertTrue(arranged.isAsItComes(IMAGE) && !arranged.isAsItComes(LINK))
        assertEquals(asItComes.with(EMPTY, menu(BACK, APP_OPTIONS)), arranged.with(LINK, null))
        assertEquals("put back by hand it is the menu as it comes", asItComes, asItComes.with(IMAGE, asItComes[IMAGE].moved(0, 1).moved(1, 0)))
    }

    @Test
    fun linesMoveLeaveAndComeBack() {
        val start = menu(COPY_LINK, separator, HIDE_ELEMENT, APP_OPTIONS)
        assertEquals(menu(separator, HIDE_ELEMENT, COPY_LINK, APP_OPTIONS), start.moved(0, 2))
        assertEquals("no such place", start, start.moved(0, 4))
        assertEquals(menu(COPY_LINK, separator, APP_OPTIONS), start.without(2))
        assertEquals("right above Settings", menu(COPY_LINK, separator, HIDE_ELEMENT, PRINT, APP_OPTIONS), start.with(MenuEntry(PRINT)))
        assertEquals("Settings stays", start, start.without(3))
    }

    @Test
    fun submenusTakeItemsAndGiveThemBack() {
        val start = menu(COPY_LINK, submenu("Tools", PRINT), HIDE_ELEMENT, APP_OPTIONS)
        val filled = start.intoSubmenu(0, 1)
        assertEquals(menu(submenu("Tools", PRINT, COPY_LINK), HIDE_ELEMENT, APP_OPTIONS), filled)
        assertEquals(listOf(Place.Submenu(0), Place.Menu, Place.None), listOf(PRINT, HIDE_ELEMENT, BACK).map(filled::placeOf))
        assertEquals("Settings can't go in one", filled, filled.intoSubmenu(2, 0))
        assertEquals("nor a submenu", menu(submenu("A"), submenu("B"), APP_OPTIONS), menu(submenu("A"), submenu("B"), APP_OPTIONS).intoSubmenu(0, 1))
        assertEquals("what it has takes its place", menu(PRINT, COPY_LINK, HIDE_ELEMENT, APP_OPTIONS), filled.without(0))
        assertEquals(menu(submenu("Tools", COPY_LINK), HIDE_ELEMENT, APP_OPTIONS), filled.without(PRINT))
        assertEquals(menu(submenu("Tools", PRINT, COPY_LINK), APP_OPTIONS), filled.without(HIDE_ELEMENT))
        assertEquals(filled, filled.without(BACK))
        assertTrue(MenuLayout().with(LINK, filled).has(PRINT) && !MenuLayout().has(PRINT))
        assertEquals("More", filled.renamed(0, "More").entries[0].name)
        assertEquals("last among a submenu's items", menu(PRINT, BACK), menu(PRINT).with(MenuEntry(BACK)))
    }

    @Test
    fun theAddPagePutsAnItemInOneMenuOrSubmenu() {
        val start = menu(COPY_LINK, submenu("Tools", PRINT), APP_OPTIONS)
        assertEquals("above Settings", menu(COPY_LINK, submenu("Tools", PRINT), BACK, APP_OPTIONS), start.toggled(BACK, null).menu)
        assertEquals("out of the submenu", menu(COPY_LINK, submenu("Tools"), PRINT, APP_OPTIONS), start.toggled(PRINT, null).menu)
        assertEquals("out of the menu", menu(submenu("Tools", PRINT), APP_OPTIONS), start.toggled(COPY_LINK, null).menu)
        // The submenu moves up as an item above it goes in.
        assertEquals(PressMenu.Placed(menu(submenu("Tools", PRINT, COPY_LINK), APP_OPTIONS), 0), start.toggled(COPY_LINK, 1))
        assertEquals(PressMenu.Placed(menu(COPY_LINK, submenu("Tools"), APP_OPTIONS), 1), start.toggled(PRINT, 1))
    }

    @Test
    fun aMenuShowsOnlyWhatHasSomethingToDo() {
        val arranged = menu(separator, COPY_LINK, separator, submenu("Link", OPEN_LINK), separator, MenuEntry("com.example.qr/show"), submenu("Page", PRINT, COPY_LINK), APP_OPTIONS, separator)
        assertEquals(menu(submenu("Page", PRINT), APP_OPTIONS).entries, arranged.shown(setOf(PRINT, APP_OPTIONS)))
        assertEquals(menu(COPY_LINK, separator, submenu("Page", COPY_LINK), APP_OPTIONS).entries, arranged.shown(setOf(COPY_LINK, APP_OPTIONS)))
    }

    /** Settings is the way back, whatever a stored layout says, and what only a later version has is kept. */
    @Test
    fun aStoredLayoutKeepsSettingsAndUnknownItems() {
        val stored = MenuLayout(link = listOf(MenuEntry("translate"), MenuEntry(COPY_LINK)))
        assertEquals(menu(MenuEntry("translate"), COPY_LINK, APP_OPTIONS), stored[LINK])
        assertTrue("translate" in stored.with(LINK, stored[LINK].without(1)).encode())
    }

    @Test
    fun onlyALayoutIsRead() {
        val layout = asItComes.copy(icons = false, widgets = WidgetColors.TONAL).with(EMPTY, menu(submenu("Tools", PRINT), separator, separator, APP_OPTIONS))
        assertEquals(layout, MenuLayout.decode(layout.encode()))
        listOf("", "[]", """{"link":3}""").forEach { assertNull(it, MenuLayout.decode(it)) }
        assertEquals(listOf("menu"), errorFields(MenuLayout(empty = listOf(MenuEntry("a b")))))
    }

    /** What a later version may add costs nothing else: an app reads this way until it is updated. */
    @Test
    fun whatALaterVersionAddsCostsNothingElse() {
        val print = """{"id":"print"}"""
        fun read(link: String) = MenuLayout.decode("""{"link":[$link],"icons":false}""")?.also { assertFalse(it.icons) }?.link
        val expected = listOf(MenuEntry(PRINT))
        listOf(
            "a field" to """{"id":"print","icon":"x"}""", "a name" to """{"id":"print","name":"A"}""", "items" to """{"id":"print","items":[{"id":"reload"}]}""",
            "a copy" to "$print,$print", "an id that is none" to """{"id":"<b>"},$print""", "a submenu without a name" to """{"id":"submenu","items":[$print]}""",
        ).forEach { (what, line) -> assertEquals(what, expected, read(line)) }
        assertEquals("a longer name", listOf(submenu("n".repeat(MenuEntry.MAX_NAME))), read("""{"id":"submenu","name":"${"n".repeat(MenuEntry.MAX_NAME + 1)}"}"""))
        assertEquals("a submenu and Settings in one", listOf(submenu("A", PRINT)), read("""{"id":"submenu","name":"A","items":[{"id":"submenu","name":"B","items":[$print]},{"id":"settings"}]}"""))
        assertEquals("too many", PressMenu.MAX_ENTRIES, read(List(PressMenu.MAX_ENTRIES + 1) { """{"id":"separator"}""" }.joinToString())?.size)
        assertEquals("a setting and colors", MenuLayout(icons = false), MenuLayout.decode("""{"shown":["copy-link"],"icons":false,"widgets":"glass"}"""))
    }

    /** A profile and a backup are read the same way, and still make an app. */
    @Test
    fun aProfileAndABackupAreReadAsForgivingly() {
        val laterMenu = """{"link":[{"id":"print","name":"A"},{"id":"print"}],"widgets":"glass"}"""
        val expected = MenuLayout(link = listOf(MenuEntry(PRINT)))
        val text = ProfileCodec.encode(profile(MenuLayout(icons = false))).replace(Regex("\"menu\"\\s*:\\s*\\{[^}]*\\}"), "\"menu\":$laterMenu")
        assertEquals(expected, ProfileCodec.decode(text).menu)
        val changes = LiveChanges.decode("""{"menu":$laterMenu}""")
        assertEquals(expected, AppBackup("app", changes).planFor(profile())?.applied?.menu)
    }

    @Test
    fun aChangeElsewhereLeavesTheOtherMenus() {
        val before = asItComes
        val mine = before.with(EMPTY, menu(BACK, APP_OPTIONS))
        assertEquals(mine.copy(icons = false), mine.withChanges(before, before.copy(icons = false)))
        val theirs = before.with(EMPTY, menu(PRINT, APP_OPTIONS)).copy(widgets = WidgetColors.TONAL)
        assertEquals("the same menu is the newer one's", theirs, mine.withChanges(before, theirs))
        assertEquals(mine, mine.withChanges(theirs, theirs))
    }

    /** Lines of 40 with nothing between them, of which the second is a submenu. */
    @Test
    fun aDraggedLineTakesAPlaceOrGoesIntoASubmenu() {
        fun lines(takes: Boolean) = List(3) { Line(it * 40f, it * 40f + 40, takesIt = takes && it == 1) }
        fun down(by: Float, takes: Boolean = true) = MenuDrag.step(lines(takes), 0, by, by + 40)
        fun up(by: Float) = MenuDrag.step(lines(true), 2, 80 - by, 120 - by)
        assertEquals(listOf(Step.Stay, Step.Into(1), Step.Move(1)), listOf(5f, 20f, 35f).map { down(it) })
        assertEquals("half of a line that is no submenu", listOf(Step.Stay, Step.Move(1)), listOf(19f, 21f).map { down(it, takes = false) })
        assertEquals(listOf(Step.Stay, Step.Into(1), Step.Move(1)), listOf(5f, 20f, 35f).map(::up))
        val low = listOf(Line(0f, 10f, takesIt = false), Line(10f, 50f, takesIt = false))
        assertEquals("a tall line at the top", Step.Move(0), MenuDrag.step(low, 1, 0f, 40f))
    }

    @Test
    fun aLineKeepsItsSlotAsItMoves() {
        val before = MenuSlot.of(menu(separator, COPY_LINK, separator).entries)
        val after = MenuSlot.of(menu(COPY_LINK, separator, PRINT, separator).entries, before)
        assertSame(before[1], after[0])
        assertEquals("one each", listOf(before[0], before[2]), listOf(after[1], after[3]))
    }

    private fun profile(menu: MenuLayout = MenuLayout()) =
        Profile(name = "Mail", appId = "mail", startUrl = "https://mail.example/", internalDomains = listOf("mail.example"), iconBackground = "#112233", menu = menu)

    private fun errorFields(menu: MenuLayout) = ProfileValidator.validate(profile(menu)).map { it.field }
}
