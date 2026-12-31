package com.valghora.shrimpl.core.profile

import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.MenuPress
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonIgnoreUnknownKeys

/**
 * One line of a context menu as the user arranged it (docs/TEMPLATE_SPEC.md T5.13): an item by its [id], a [separator], or a [submenu] with
 * its [name] and [items], none of which is a submenu.
 */
@OptIn(ExperimentalSerializationApi::class)
@JsonIgnoreUnknownKeys
@Serializable
data class MenuEntry(
    val id: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val name: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val items: List<MenuEntry> = emptyList(),
) {
    constructor(action: MenuAction) : this(action.id)

    /** The item, or null for a separator, a submenu, and an item that only another version has. */
    val action: MenuAction? get() = MenuAction.of(id)
    val isSubmenu: Boolean get() = id == SUBMENU
    val isSeparator: Boolean get() = id == SEPARATOR

    /** Whether it is an item that this version doesn't have: a menu leaves it out, and what arranges the menu says so. */
    val isUnavailable: Boolean get() = !isSubmenu && !isSeparator && action == null

    /** Whether it can be in a submenu: Settings can't, so that it is always easy to find. */
    val fitsInSubmenu: Boolean get() = !isSubmenu && action != MenuAction.APP_OPTIONS

    companion object {
        private const val SUBMENU = "submenu"
        private const val SEPARATOR = "separator"

        /** The longest name of a submenu, which has to fit in a menu. */
        const val MAX_NAME = 40

        val separator = MenuEntry(SEPARATOR)

        fun submenu(name: String, items: List<MenuEntry> = emptyList()) = MenuEntry(SUBMENU, name, items)
    }
}

/** The colors of a menu's widgets (T5.13): Material's tonal buttons, or grays of the menu's own. */
@Serializable(with = WidgetColorsSerializer::class)
enum class WidgetColors(internal val id: String) {
    TONAL("tonal"),
    MENU("menu"),
}

/** Reads colors that only another version has as the ones a menu comes with. */
private object WidgetColorsSerializer : KSerializer<WidgetColors> {
    override val descriptor = PrimitiveSerialDescriptor("WidgetColors", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: WidgetColors) = encoder.encodeString(value.id)
    override fun deserialize(decoder: Decoder): WidgetColors = decoder.decodeString().let { id -> WidgetColors.entries.firstOrNull { it.id == id } ?: WidgetColors.TONAL }
}

/**
 * How the user arranged the app's context menus (docs/TEMPLATE_SPEC.md T5.13): one for each [MenuPress], null as it comes, and how
 * they all look: whether their items have [icons], and the colors of their [widgets], which always have icons. A menu that was arranged gets no new item by itself; the Add page has it.
 *
 * An id that this version has no item for stays, as another version may have it. What else it doesn't know in a stored layout is left out, and the app
 * is read all the same.
 *
 * Invariant: whatever reads a layout, from the app, Shrimpl, a profile or a backup, gets it [cleaned], as its serializer does that. An installed app keeps
 * reading as it does until it is updated, so one line of a later version must never cost the rest.
 */
@OptIn(ExperimentalSerializationApi::class)
@JsonIgnoreUnknownKeys
@KeepGeneratedSerializer
@Serializable(with = MenuLayoutSerializer::class)
data class MenuLayout(
    @EncodeDefault(EncodeDefault.Mode.NEVER) val link: List<MenuEntry>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val image: List<MenuEntry>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val empty: List<MenuEntry>? = null,
    val icons: Boolean = true,
    val widgets: WidgetColors = WidgetColors.TONAL,
) {
    /** The menu of [press], as arranged or as it comes. Settings is always in it: it is the way back to this layout. */
    operator fun get(press: MenuPress): PressMenu {
        val stored = stored(press) ?: return PressMenu(AS_IT_COMES.getValue(press))
        return PressMenu(if (stored.any { it.action == MenuAction.APP_OPTIONS }) stored else stored + MenuEntry(MenuAction.APP_OPTIONS))
    }

    /** Whether [press] has the menu it comes with. */
    fun isAsItComes(press: MenuPress): Boolean = stored(press) == null

    /** Whether [action] is in any of the menus. */
    fun has(action: MenuAction): Boolean = MenuPress.entries.any { this[it].placeOf(action) != PressMenu.Place.None }

    /** This layout with [menu] for [press], or with the one it comes with for null. */
    fun with(press: MenuPress, menu: PressMenu?): MenuLayout {
        val entries = menu?.entries?.takeIf { it != AS_IT_COMES.getValue(press) }
        return when (press) {
            MenuPress.LINK -> copy(link = entries)
            MenuPress.IMAGE -> copy(image = entries)
            MenuPress.EMPTY -> copy(empty = entries)
        }
    }

    private fun stored(press: MenuPress) = when (press) {
        MenuPress.LINK -> link
        MenuPress.IMAGE -> image
        MenuPress.EMPTY -> empty
    }

    /** Whether each menu has every item once at most, by an id one can have, and only named submenus. A layout can come from another app or a file. */
    val isValid: Boolean get() = this == cleaned()

    /** This layout with only the lines a menu can have; see [PressMenu.cleaned]. */
    fun cleaned(): MenuLayout {
        fun clean(entries: List<MenuEntry>?) = entries?.let { PressMenu(it).cleaned().entries }
        return copy(link = clean(link), image = clean(image), empty = clean(empty))
    }

    /**
     * This layout with what changed [from] one [to] another over its own (docs/SHRIMPL_SPEC.md R11.9): each menu, the icons and the widgets' colors
     * by itself. The same menu changed on both sides is [to]'s.
     */
    fun withChanges(from: MenuLayout, to: MenuLayout): MenuLayout {
        fun <T> pick(value: (MenuLayout) -> T): T = value(if (value(from) == value(to)) this else to)
        return MenuLayout(pick { it.link }, pick { it.image }, pick { it.empty }, pick { it.icons }, pick { it.widgets })
    }

    /** This layout as the app and Shrimpl send it to each other; [decode] reads it back. */
    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        /** What [encode] wrote, [cleaned], or null when [text] isn't that. */
        fun decode(text: String): MenuLayout? = try {
            Json.decodeFromString(serializer(), text)
        } catch (_: SerializationException) {
            null
        }

        private val OF_THE_APP = listOf(MenuEntry(MenuAction.HIDE_ELEMENT), MenuEntry(MenuAction.APP_OPTIONS))
        private val OF_A_LINK = listOf(MenuEntry(MenuAction.COPY_LINK), MenuEntry(MenuAction.OPEN_LINK))
        private val AS_IT_COMES = mapOf(
            MenuPress.LINK to OF_A_LINK + MenuEntry.separator + OF_THE_APP,
            MenuPress.IMAGE to listOf(MenuEntry(MenuAction.SAVE_IMAGE)) + OF_A_LINK + MenuEntry.separator + OF_THE_APP,
            MenuPress.EMPTY to listOf(MenuEntry(MenuAction.NAVIGATION), MenuEntry(MenuAction.SHARE_PAGE)) + OF_THE_APP,
        )

        /** What the menu of [press] can have (T5.13): the items of a link and of an image only where there can be one. */
        fun itemsFor(press: MenuPress): List<MenuAction> = MenuAction.entries - when (press) {
            MenuPress.LINK -> setOf(MenuAction.SAVE_IMAGE)
            MenuPress.IMAGE -> emptySet()
            MenuPress.EMPTY -> setOf(MenuAction.COPY_LINK, MenuAction.OPEN_LINK, MenuAction.SAVE_IMAGE)
        }
    }
}

/** The generated one, which hands on only lines that a menu can have. */
@OptIn(ExperimentalSerializationApi::class)
private object MenuLayoutSerializer : KSerializer<MenuLayout> {
    private val generated = MenuLayout.generatedSerializer()
    override val descriptor = generated.descriptor
    override fun serialize(encoder: Encoder, value: MenuLayout) = generated.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): MenuLayout = generated.deserialize(decoder).cleaned()
}

/** One menu's [entries], in order, and what the pages that arrange it do with them (docs/TEMPLATE_SPEC.md T5.13). */
data class PressMenu(val entries: List<MenuEntry>) {
    /** Where an item is: in the menu itself, in the submenu at an index, or nowhere. */
    sealed interface Place {
        data object None : Place
        data object Menu : Place
        data class Submenu(val at: Int) : Place
    }

    fun placeOf(action: MenuAction): Place {
        if (entries.any { it.action == action }) return Place.Menu
        val submenu = entries.indexOfFirst { entry -> entry.items.any { it.action == action } }
        return if (submenu >= 0) Place.Submenu(submenu) else Place.None
    }

    /** With [entry] right above Settings, or last where that isn't here, as in a submenu's items. */
    fun with(entry: MenuEntry): PressMenu {
        val settings = entries.indexOfFirst { it.action == MenuAction.APP_OPTIONS }
        return PressMenu(if (settings < 0) entries + entry else entries.take(settings) + entry + entries.drop(settings))
    }

    /** Without the entry at [index]; what a submenu has takes its place. Settings stays. */
    fun without(index: Int): PressMenu {
        val entry = entries[index]
        return if (entry.action == MenuAction.APP_OPTIONS) this else PressMenu(entries.take(index) + entry.items + entries.drop(index + 1))
    }

    /** Without [action], wherever it is. */
    fun without(action: MenuAction): PressMenu = when (val place = placeOf(action)) {
        Place.None -> this
        Place.Menu -> without(entries.indexOfFirst { it.action == action })
        is Place.Submenu -> withItems(place.at, entries[place.at].items.filter { it.action != action })
    }

    /** [menu], and where the submenu it was changed for is in it. */
    data class Placed(val menu: PressMenu, val submenu: Int?)

    /**
     * What selecting [action] on the Add page does: it goes last into the menu, or into the submenu at [submenu], from wherever else it is; where it
     * is there already, it leaves.
     */
    fun toggled(action: MenuAction, submenu: Int?): Placed {
        val place = placeOf(action)
        val rest = without(action)
        val now = if (submenu != null && place == Place.Menu && entries.indexOfFirst { it.action == action } < submenu) submenu - 1 else submenu
        return when {
            place == (if (submenu == null) Place.Menu else Place.Submenu(submenu)) -> Placed(rest, now)
            now == null -> Placed(rest.with(MenuEntry(action)), null)
            else -> Placed(rest.withItems(now, rest.entries[now].items + MenuEntry(action)), now)
        }
    }

    /** With the entry at [from] moved to [to], which is where it is afterwards. */
    fun moved(from: Int, to: Int): PressMenu =
        if (from !in entries.indices || to !in entries.indices) this else PressMenu(entries.toMutableList().apply { add(to, removeAt(from)) })

    /** With the entry at [index] last in the submenu at [submenu]; the same where it can't be in one. */
    fun intoSubmenu(index: Int, submenu: Int): PressMenu {
        val entry = entries[index]
        if (!entry.fitsInSubmenu || !entries[submenu].isSubmenu) return this
        return PressMenu(entries.mapIndexedNotNull { at, other -> if (at == index) null else if (at == submenu) other.copy(items = other.items + entry) else other })
    }

    /** With [items] in the submenu at [index]. */
    fun withItems(index: Int, items: List<MenuEntry>): PressMenu = replaced(index) { it.copy(items = items) }

    /** With the submenu at [index] called [name]. */
    fun renamed(index: Int, name: String): PressMenu = replaced(index) { it.copy(name = name) }

    private fun replaced(index: Int, change: (MenuEntry) -> MenuEntry) = PressMenu(entries.mapIndexed { at, entry -> if (at == index) change(entry) else entry })

    /**
     * What the menu shows where only the items of [can] have something to act on (T5.5): without the others, without submenus that have nothing
     * then, and with separators only between items.
     */
    fun shown(can: Set<MenuAction>): List<MenuEntry> = shown(entries, can)

    private fun shown(entries: List<MenuEntry>, can: Set<MenuAction>): List<MenuEntry> = entries
        .mapNotNull { entry ->
            when {
                entry.isSubmenu -> entry.copy(items = shown(entry.items, can)).takeIf { it.items.isNotEmpty() }
                entry.isSeparator -> entry
                else -> entry.takeIf { it.action in can }
            }
        }
        .fold(emptyList<MenuEntry>()) { above, entry -> if (entry.isSeparator && above.lastOrNull()?.isSeparator != false) above else above + entry }
        .dropLastWhile { it.isSeparator }

    /**
     * Without the lines a menu can't have: one whose id is none, an item that is here already, and what is over [MAX_ENTRIES]. A submenu's name is cut to
     * its length, one without a name or inside another leaves its items in its place, and other lines have neither a name nor items.
     */
    internal fun cleaned(): PressMenu {
        val seen = mutableSetOf<String>()
        var count = 0
        fun clean(entries: List<MenuEntry>, inSubmenu: Boolean): List<MenuEntry> = entries.flatMap { entry ->
            val name = entry.name.filterNot(Char::isISOControl).take(MenuEntry.MAX_NAME)
            when {
                entry.isSubmenu && (inSubmenu || name.isBlank()) -> clean(entry.items, inSubmenu)
                count == MAX_ENTRIES || !ID.matches(entry.id) || inSubmenu && !entry.fitsInSubmenu -> emptyList()
                !entry.isSubmenu && !entry.isSeparator && !seen.add(entry.id) -> emptyList()
                else -> {
                    count++
                    listOf(if (entry.isSubmenu) entry.copy(name = name, items = clean(entry.items, inSubmenu = true)) else MenuEntry(entry.id))
                }
            }
        }
        return PressMenu(clean(entries, inSubmenu = false))
    }

    companion object {
        /** More than a menu has room for, and little enough to store. */
        const val MAX_ENTRIES = 100
        private val ID = Regex("[A-Za-z0-9._:/-]{1,200}")

        /** Whether a submenu can be called [name]. */
        fun isName(name: String): Boolean = name.isNotBlank() && name.length <= MenuEntry.MAX_NAME && name.none(Char::isISOControl)
    }
}
