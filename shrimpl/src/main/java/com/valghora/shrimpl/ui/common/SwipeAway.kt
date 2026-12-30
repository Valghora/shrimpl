package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import kotlin.math.abs

/**
 * Lets the card of a notice (docs/SHRIMPL_SPEC.md R3.3) or a message (R1.7) be swiped off its place to the left or
 * right. It fades on the way, as one narrower than its page is still over the page at the end, and then [onAway] runs.
 *
 * The swipe belongs to [what] the card shows. It isn't saved, or what later takes the same place would come back
 * swiped off.
 */
@Composable
internal fun SwipeAway(what: Any, onAway: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    val swipe = remember(what) { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, threshold) }
    SwipeToDismissBox(state = swipe, backgroundContent = {}, modifier = modifier, onDismiss = { onAway() }) {
        // Invariant: the swipe's offset is read only once the card is placed. It throws before that, and a
        // graphicsLayer modifier would read it as soon as it is composed.
        val fade = Modifier.layout { measurable, constraints ->
            val card = measurable.measure(constraints)
            layout(card.width, card.height) {
                card.placeWithLayer(0, 0) { alpha = 1f - (abs(swipe.requireOffset()) / size.width).coerceIn(0f, 1f) }
            }
        }
        Box(fade) { content() }
    }
}
