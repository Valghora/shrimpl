package com.example.app.ui.design

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * The corners of the design standard, one per role (the skill's references/size-shape-type.md, "Shape").
 *
 * Invariant: a screen picks a role here, never a number, so a role changes in one place.
 */
object DesignShapes {
    /** Text fields, buttons with a container and a list row's highlight: fully round. */
    val Pill: Shape = CircleShape

    /** The outside corners of settings and tiles. */
    val itemRadius = 20.dp

    /** Where the items of a group meet. */
    val itemInnerRadius = 4.dp

    /** A tile, or an item on its own. */
    val Item: Shape = RoundedCornerShape(itemRadius)

    /** A notice or message of more than one line; one of a single line is a [Pill]. */
    val Card: Shape = RoundedCornerShape(28.dp)

    /** A menu, and the highlight of an item in it. */
    val Menu: Shape = RoundedCornerShape(16.dp)
    val MenuItem: Shape = RoundedCornerShape(12.dp)

    /** The two panes, and an area the user picks a value from by pointing, such as a color field. */
    val Pane: Shape = RoundedCornerShape(16.dp)
    val Picker: Shape = RoundedCornerShape(16.dp)

    /** Bottom sheets, popups and dialogs. */
    val Surface = RoundedCornerShape(28.dp)

    /** The shape of item [index] of [count] in a group: round outside, tight where items meet. */
    fun inGroup(index: Int, count: Int): Shape {
        val top = if (index == 0) itemRadius else itemInnerRadius
        val bottom = if (index == count - 1) itemRadius else itemInnerRadius
        return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    }
}

/** Material's shape scale, for the components that take their shape from the theme. */
val DesignMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = DesignShapes.Surface,
)
