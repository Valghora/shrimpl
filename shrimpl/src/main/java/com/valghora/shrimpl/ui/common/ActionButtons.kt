package com.valghora.shrimpl.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlin.math.roundToInt

/**
 * The buttons that float over a form (docs/SHRIMPL_SPEC.md R1.3), for as long as there is something to do with them: those of
 * [showing], or none when it is null. They fade in and out where they stand, and the shade under them with them. It goes in
 * the buttons of a [PageScaffold], which a message over them follows.
 */
@Composable
fun <T : Any> ActionButtons(showing: T?, modifier: Modifier = Modifier, buttons: @Composable RowScope.(T) -> Unit) {
    val shade = LocalButtonShade.current
    val transition = updateTransition(showing, label = "action buttons")
    val strength = transition.animateFloat({ BUTTON_FADING }, label = "strength") { if (it == null) 0f else 1f }
    if (shade != null) SideEffect { shade.follows = strength }
    transition.AnimatedContent(
        // Their place takes as much height as they are there, so a message over them comes down as they go, and doesn't jump.
        modifier.layout { measurable, constraints ->
            val shadow = SHADOW_ROOM.roundToPx()
            val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0).offset(2 * shadow, 2 * shadow))
            val height = (placeable.height - 2 * shadow).coerceAtLeast(0)
            if (height > 0) shade?.height = height
            val taken = if (height == 0) 0 else (height * strength.value).roundToInt().coerceIn(1, height)
            layout((placeable.width - 2 * shadow).coerceAtLeast(0), taken) { placeable.place(-shadow, taken - height - shadow) }
        },
        transitionSpec = { fadeIn(BUTTON_FADING) togetherWith fadeOut(BUTTON_FADING) using null },
        contentAlignment = Alignment.BottomEnd,
    ) { shown ->
        if (shown != null) {
            // In more than one row where large text needs it.
            FlowRow(
                // What fades is cut off at its edges, and the buttons cast a shadow outside theirs.
                (if (shown == transition.targetState) Modifier else LEAVING).padding(SHADOW_ROOM),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) { buttons(shown) }
        }
    }
}

/**
 * One of the [ActionButtons]: the one that carries on, filled, with an [icon]. A page has one at a time; one that adds to what is saved is
 * [tonal], as the filled one is Save.
 */
@Composable
fun ActionButton(text: String, icon: ImageVector, tonal: Boolean = false, onClick: () -> Unit) = Button(
    onClick = onClick,
    modifier = Modifier.keepsFocus(text),
    shape = AppShapes.Control,
    colors = if (tonal) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp),
) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(text)
}

/** One of the [ActionButtons]: a text button before the [ActionButton], or where one would be, that goes back on something: Discard, Cancel. */
@Composable
fun SideActionButton(text: String, onClick: () -> Unit) = TextButton(onClick, Modifier.keepsFocus(text), shape = AppShapes.Control) { Text(text) }

/** What the [ActionButtons] of a page tell its [PageScaffold]. */
class ButtonShade {
    internal var follows by mutableStateOf<State<Float>?>(null)

    /** How much of the buttons shows, from 0 to 1. Always 1 for buttons that aren't [ActionButtons]. It changes with every frame of a fade, so read it in layout or as something is drawn. */
    val strength: Float get() = follows?.value ?: 1f

    /** How many pixels tall the last buttons were; 0 before there were any. */
    var height by mutableIntStateOf(0)
        internal set
}

/** The shade under the buttons of the page that is open; none outside a [PageScaffold]. */
val LocalButtonShade = compositionLocalOf<ButtonShade?> { null }

/** The buttons' fade: Material's for effects, at a third of its speed. */
private val BUTTON_FADING = spring<Float>(stiffness = 1600f / 9)

/** Around the buttons, for their shadow. */
private val SHADOW_ROOM = 8.dp

/** On buttons that are fading out: nothing selects them any more, as what they did is done. */
private val LEAVING = Modifier
    .clearAndSetSemantics {}
    .focusProperties { canFocus = false }
    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
