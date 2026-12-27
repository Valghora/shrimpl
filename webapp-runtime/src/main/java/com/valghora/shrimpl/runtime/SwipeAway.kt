package com.valghora.shrimpl.runtime

import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewPropertyAnimator
import android.view.animation.AnimationUtils
import kotlin.math.abs
import kotlin.math.sign

/**
 * Lets [card] be swiped off its place to the left or right (docs/TEMPLATE_SPEC.md T3.5), as Shrimpl's notices and
 * messages are: it fades on the way, as one narrower than its page is still over the page at the end, and then [onAway]
 * runs. Let go of near its place, it goes back there.
 *
 * The view that holds [card] asks [takes] about each touch, in its own coordinates, as the card moves.
 */
class SwipeAway(private val card: View, private val onAway: () -> Unit) {
    private val slop = ViewConfiguration.get(card.context).scaledTouchSlop
    private var dragging = false
    private var away = false

    /** Where a finger would hold the card in its place. */
    private var heldAt = 0f

    /** How fast the card was let go of, in pixels a second. */
    private var speed = 0f

    private val detector = GestureDetector(card.context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent) = true

        override fun onScroll(down: MotionEvent?, event: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (!dragging && down != null && abs(event.x - down.x) > slop) {
                dragging = true
                card.animate().cancel()
                heldAt = event.x - card.translationX
            }
            if (dragging) {
                card.translationX = event.x - heldAt
                fade()
            }
            return dragging
        }

        override fun onFling(down: MotionEvent?, event: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            speed = velocityX
            return dragging
        }
    }).apply { setIsLongpressEnabled(false) }

    /** Moves the card with [event]; whether it is one of a swipe, and so not for what is on the card. */
    fun takes(event: MotionEvent): Boolean {
        if (away) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            dragging = false
            speed = 0f
        }
        detector.onTouchEvent(event)
        if (dragging) when (event.actionMasked) {
            MotionEvent.ACTION_UP -> release()
            MotionEvent.ACTION_CANCEL -> moveTo(0f)
        }
        return dragging
    }

    private fun release() {
        val moved = card.translationX
        val goes = if (abs(speed) >= dp(FLING_DP)) sign(speed) == sign(moved) else abs(moved) >= dp(FAR_DP)
        if (!goes) {
            moveTo(0f)
            return
        }
        away = true
        moveTo(sign(moved) * card.width).withEndAction(onAway)
    }

    private fun moveTo(x: Float): ViewPropertyAnimator = card.animate()
        .translationX(x)
        .setDuration(MOVE_MS)
        .setInterpolator(AnimationUtils.loadInterpolator(card.context, android.R.interpolator.fast_out_slow_in))
        .setUpdateListener { fade() }

    private fun fade() {
        card.alpha = 1f - (abs(card.translationX) / card.width).coerceIn(0f, 1f)
    }

    private fun dp(value: Int) = OptionRows.dp(card.context, value)

    private companion object {
        const val MOVE_MS = 200L

        /** How far the card is let go of to leave, and how fast in a second, as Material's in Shrimpl. */
        const val FAR_DP = 56
        const val FLING_DP = 125
    }
}
