package com.valghora.shrimpl.core.profile

/** What dragging a line of a menu does (docs/TEMPLATE_SPEC.md T5.13), the same in the app and in Shrimpl. */
object MenuDrag {
    /** A line's [top] and [bottom] on the page, and whether the dragged one can go into it: a submenu's middle half takes it. */
    data class Line(val top: Float, val bottom: Float, val takesIt: Boolean) {
        private val quarter get() = (bottom - top) / 4
        fun holds(edge: Float) = takesIt && edge > top + quarter && edge < bottom - quarter

        /** What the dragged line's edge has to pass for it to take this one's place, coming from below it or [fromAbove]. */
        fun turn(fromAbove: Boolean) = if (!takesIt) (top + bottom) / 2 else if (fromAbove) bottom - quarter else top + quarter
    }

    sealed interface Step {
        data object Stay : Step

        /** The dragged line takes the place at an index. */
        data class Move(val to: Int) : Step

        /** Let go now, it goes into the submenu at an index. */
        data class Into(val submenu: Int) : Step
    }

    /**
     * What the line at [at] of [lines] does while it is held from [top] to [bottom]. One place at a time: ask again until it stays.
     *
     * Invariant: its edges decide, not its middle, or a tall line held at the page's end would never pass a lower one there (MenuLayoutTest).
     */
    fun step(lines: List<Line>, at: Int, top: Float, bottom: Float): Step {
        val above = lines.getOrNull(at - 1)
        val below = lines.getOrNull(at + 1)
        return when {
            above != null && top < above.turn(fromAbove = false) -> Step.Move(at - 1)
            below != null && bottom > below.turn(fromAbove = true) -> Step.Move(at + 1)
            above?.holds(top) == true -> Step.Into(at - 1)
            below?.holds(bottom) == true -> Step.Into(at + 1)
            else -> Step.Stay
        }
    }
}

/**
 * A line on a page that arranges a menu. Two separators are equal, so what a line is called there is its slot, by identity: a view stays the same
 * as its line moves.
 */
class MenuSlot(val entry: MenuEntry) {
    companion object {
        /** The slots for [entries]: those of [before] that have them, and new ones for the rest. */
        fun of(entries: List<MenuEntry>, before: List<MenuSlot> = emptyList()): List<MenuSlot> {
            val free = before.toMutableList()
            return entries.map { entry -> free.firstOrNull { it.entry == entry }?.also(free::remove) ?: MenuSlot(entry) }
        }
    }
}
