package com.valghora.shrimpl.webapp

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.view.View
import androidx.core.animation.doOnEnd
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One turn between App options' pages (docs/TEMPLATE_SPEC.md T5.8) or a backup's steps (T5.14), moving as Shrimpl's
 * pages do (docs/SHRIMPL_SPEC.md R1.1): opening, [page] slides in from the end edge over [under], which drifts a
 * quarter of the width toward the start; [closing] runs it in reverse. The back gesture scrubs a closing turn
 * ([seek]) before it plays or is undone. Mirrored in right-to-left languages, and over at once with the system's
 * Remove animations, which animators follow.
 *
 * [onEnd] runs once the pages rest, with whether [page] is the one that shows.
 */
class PageSlide(private val page: View, private val under: View?, private val closing: Boolean, private val onEnd: (open: Boolean) -> Unit) {
    private var undone = false

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = SlideSpring.DURATION_MS
        interpolator = SlideSpring
        addUpdateListener { place(it.animatedValue as Float) }
        doOnEnd { rest() }
    }

    init {
        place(0f)
    }

    /** Puts the pages where the back gesture is, [progress] of the way from 0 to 1. */
    fun seek(progress: Float) = animator.setCurrentFraction(progress)

    /** Plays the turn from where it is. */
    fun play() = animator.start()

    /** Runs the turn back from where the gesture left it. */
    fun undo() {
        undone = true
        // Reversed from its start, an animator would play the whole way back from its end.
        if (animator.animatedFraction > 0f) animator.reverse() else rest()
    }

    /** Ends the turn at once if it is playing. */
    fun finish() {
        if (animator.isStarted) animator.end()
    }

    /** Stops the turn where it is, for pages about to be replaced; [onEnd] doesn't run. */
    fun drop() {
        animator.removeAllListeners()
        animator.cancel()
    }

    private fun rest() {
        page.translationX = 0f
        under?.translationX = 0f
        onEnd(closing == undone)
    }

    /** Places the pages with [turned] of the turn done. */
    private fun place(turned: Float) {
        // The page being opened may not be laid out yet; what holds it is.
        val holder = page.parent as? View ?: return
        val toEnd = if (holder.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
        val out = if (closing) turned else 1 - turned
        page.translationX = toEnd * holder.width * out
        under?.translationX = -toEnd * holder.width * (1 - out) / DRIFT
    }

    private companion object {
        /** The page underneath moves a quarter as far as the one on top. */
        const val DRIFT = 4
    }
}

/**
 * Material's default spatial spring (damping ratio 0.9, stiffness 700), which moves Shrimpl's pages, as an
 * interpolator over [DURATION_MS]: by then it is within two pixels of its end on a 1440 pixel wide page.
 */
internal object SlideSpring : TimeInterpolator {
    const val DURATION_MS = 300L
    private const val DAMPING = 0.9
    private const val STIFFNESS = 700.0

    private val decay = DAMPING * sqrt(STIFFNESS)
    private val swing = sqrt(STIFFNESS) * sqrt(1 - DAMPING * DAMPING)

    override fun getInterpolation(input: Float): Float {
        if (input >= 1f) return 1f
        val seconds = input * DURATION_MS / 1000.0
        val left = exp(-decay * seconds) * (cos(swing * seconds) + decay / swing * sin(swing * seconds))
        // The spring passes its end by a pixel or two, which would show as a gap beside the page.
        return (1 - left).toFloat().coerceIn(0f, 1f)
    }
}
