package com.valghora.shrimpl.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection

/**
 * How pages move (docs/SHRIMPL_SPEC.md R1.1), Material's forward and backward motion: an opened page
 * slides in from the end edge over the page it leaves, which drifts a quarter of its width toward the
 * start, and Back runs it in reverse. The predictive back gesture scrubs the same motion with the
 * finger. Navigation 3 runs these one pane at a time; Material's list-detail scene takes over with two
 * panes, where only the detail pane's page changes ([swap]). Both directions are mirrored in
 * right-to-left languages, and with the system's Remove animations the pages switch at once, as
 * Compose's animations follow it.
 */
internal class PageMotion(private val toEnd: Int, private val spec: FiniteAnimationSpec<IntOffset>) {
    /** Opening a page, one pane at a time: it slides in from the end over the page it leaves. */
    val forward: ContentTransform =
        slideInHorizontally(spec) { toEnd * it } togetherWith slideOutHorizontally(spec) { -toEnd * it / DRIFT }

    /**
     * Back, one pane at a time, and the predictive back gesture, which scrubs it: the page slides out
     * to the end, on top of the page it returns to.
     */
    val back: ContentTransform =
        (slideInHorizontally(spec) { -toEnd * it / DRIFT } togetherWith slideOutHorizontally(spec) { toEnd * it })
            .apply { targetContentZIndex = -1f }

    /**
     * Beside the list, a detail pane stays on screen as its page changes, so no page transition runs:
     * the new page slides in from the end of the pane.
     */
    val swap: EnterTransition = slideInHorizontally(spec) { toEnd * it }

    companion object {
        /** The page underneath moves a quarter as far as the one on top. */
        private const val DRIFT = 4
    }
}

/** [PageMotion] for the current layout direction, on Material's default spatial spring. */
@Composable
internal fun rememberPageMotion(): PageMotion {
    val toEnd = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    return remember(toEnd, spec) { PageMotion(toEnd, spec) }
}

/**
 * [content], which slides in with [enter] the first time it is shown, as a page that replaces another
 * in a detail pane beside the list; not again when the window is recreated or resized, since it was
 * already on screen. With [animate] false (one pane at a time, where the pane itself moves) it just
 * shows.
 */
@Composable
internal fun SlideInOnce(animate: Boolean, enter: EnterTransition, content: @Composable () -> Unit) {
    var shown by rememberSaveable { mutableStateOf(!animate) }
    val visible = remember { MutableTransitionState(shown) }
    visible.targetState = true
    LaunchedEffect(Unit) { shown = true }
    AnimatedVisibility(visible, enter = enter, exit = ExitTransition.None) { content() }
}
