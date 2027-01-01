package com.valghora.shrimpl.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Lets the card of a notice (docs/SHRIMPL_SPEC.md R3.3) or a message (R1.7) be swiped off its place to the left or
 * right, with a finger, a mouse or two fingers on a trackpad. It fades on the way, as one narrower than its page is still
 * over the page at the end, and then [onAway] runs.
 *
 * The swipe belongs to [what] the card shows. It isn't saved, or what later takes the same place would come back
 * swiped off.
 */
@Composable
internal fun SwipeAway(what: Any, onAway: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    val swipe = remember(what) { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, threshold) }
    val pan = remember(what) { Animatable(0f) }
    val away by rememberUpdatedState(onAway)
    SwipeToDismissBox(state = swipe, backgroundContent = {}, modifier = modifier, onDismiss = { onAway() }) {
        // Invariant: the swipe's offset is read only once the card is placed. It throws before that, and a
        // graphicsLayer modifier would read it as soon as it is composed.
        val fade = Modifier.layout { measurable, constraints ->
            val card = measurable.measure(constraints)
            layout(card.width, card.height) {
                card.placeWithLayer(0, 0) {
                    translationX = pan.value
                    alpha = 1f - (abs(swipe.requireOffset() + pan.value) / size.width).coerceIn(0f, 1f)
                }
            }
        }
        Box(Modifier.pointerInput(what) { trackpadSwipes(pan) { away() } }.then(fade)) { content() }
    }
}

/**
 * Moves [pan] with two fingers that go sideways on a trackpad, which Material's SwipeToDismissBox doesn't follow, and runs [onAway] once they
 * have swiped the card off. Those that go up or down are left to the page.
 */
private suspend fun PointerInputScope.trackpadSwipes(pan: Animatable<Float, AnimationVector1D>, onAway: () -> Unit) = coroutineScope {
    val threshold = SWIPED_AWAY.toPx()
    awaitPointerEventScope {
        var moved = Offset.Zero
        var sideways: Boolean? = null
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.first()
            when (event.type) {
                PointerEventType.PanStart -> {
                    moved = Offset.Zero
                    sideways = null
                }
                PointerEventType.PanMove -> {
                    moved += change.panOffset
                    if (sideways == null && moved.getDistance() > viewConfiguration.touchSlop) sideways = abs(moved.x) > abs(moved.y)
                    if (sideways == true) {
                        change.consume()
                        val to = moved.x
                        launch { pan.snapTo(to) }
                    }
                }
                PointerEventType.PanEnd -> if (sideways == true) {
                    change.consume()
                    val end = if (abs(moved.x) >= threshold) sign(moved.x) * size.width else 0f
                    launch {
                        pan.animateTo(end)
                        if (end != 0f) onAway()
                    }
                }
            }
        }
    }
}

/** How far two fingers move a card before it goes, as Material's box has it for one. */
private val SWIPED_AWAY = 56.dp
