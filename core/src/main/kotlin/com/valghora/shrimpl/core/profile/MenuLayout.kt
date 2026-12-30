package com.valghora.shrimpl.core.profile

import com.valghora.shrimpl.core.MenuAction
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * How the user arranged the app's context menu (docs/TEMPLATE_SPEC.md T5.13), by the items' ids: [shown] in the menu, in order, and [out] of
 * it. An item that neither names is new: it is in the menu, right above Settings. Empty is the menu as it comes, so that every app gets
 * a new item in its usual place.
 *
 * An id that this version has no item for stays, as another version may have it.
 */
@Serializable
data class MenuLayout(val shown: List<String> = emptyList(), val out: List<String> = emptyList()) {
    /** The items in the menu, in order. Settings is always one of them: it is the way back to this layout. */
    val items: List<MenuAction>
        get() {
            val named = shown.mapNotNull(MenuAction::of).distinct().ifNotThere(MenuAction.APP_OPTIONS)
            val new = MenuAction.entries.filter { it !in named && it.id !in out }
            val settings = named.indexOf(MenuAction.APP_OPTIONS)
            return named.take(settings) + new + named.drop(settings)
        }

    /** The items the user took out of the menu, the last one last. */
    val others: List<MenuAction> get() = out.mapNotNull(MenuAction::of).distinct() - items.toSet()

    /** This layout with [items] in the menu and [others] out of it. */
    fun with(items: List<MenuAction>, others: List<MenuAction>): MenuLayout {
        val arranged = MenuLayout(items.map { it.id } + shown.filter { MenuAction.of(it) == null }, others.map { it.id } + out.filter { MenuAction.of(it) == null })
        return if (arranged.shown == MenuAction.entries.map { it.id } && arranged.out.isEmpty()) MenuLayout() else arranged
    }

    /** With [item] out of the menu, below what is there. */
    fun without(item: MenuAction): MenuLayout = with(items - item, others - item + item)

    /** With [item] back in the menu, right above Settings. */
    fun with(item: MenuAction): MenuLayout {
        val rest = items - item
        val settings = rest.indexOf(MenuAction.APP_OPTIONS)
        return with(rest.take(settings) + item + rest.drop(settings), others - item)
    }

    /** With [item] moved up ([by] -1) or down (1) in its group; the same when it is at that end already. */
    fun moved(item: MenuAction, by: Int): MenuLayout = if (item in items) with(items.moved(item, by), others) else with(items, others.moved(item, by))

    /** Whether every id is one an item can have, once at most. A layout can come from another app or a file. */
    val isValid: Boolean get() = (shown + out).let { ids -> ids.size <= MAX_ITEMS && ids.distinct().size == ids.size && ids.all(ID::matches) }

    /** This layout as the app and Shrimpl send it to each other; [decode] reads it back. */
    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        /** More than a menu has room for, and little enough to store. */
        const val MAX_ITEMS = 100
        private val ID = Regex("[A-Za-z0-9._:/-]{1,200}")
        private val JSON = Json { ignoreUnknownKeys = true }

        /** What [encode] wrote, or null when [text] isn't that or isn't [isValid]. */
        fun decode(text: String): MenuLayout? = try {
            JSON.decodeFromString(serializer(), text).takeIf { it.isValid }
        } catch (_: SerializationException) {
            null
        }

        private fun <T> List<T>.ifNotThere(item: T): List<T> = if (item in this) this else this + item

        private fun <T> List<T>.moved(item: T, by: Int): List<T> {
            val to = indexOf(item) + by
            return if (item !in this || to !in indices) this else (this - item).toMutableList().apply { add(to, item) }
        }
    }
}
