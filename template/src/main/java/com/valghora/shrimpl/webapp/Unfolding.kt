package com.valghora.shrimpl.webapp

import android.animation.ValueAnimator
import android.content.Context
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AnimationUtils
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.animation.doOnEnd
import androidx.core.view.ancestors
import androidx.core.view.children
import androidx.core.view.isVisible
import kotlin.math.roundToInt

/** Takes the keyboard focus it had before something over it did. A web page would otherwise scroll to its first link. */
internal fun View.takeFocusBack() {
    val settings = (this as? WebView)?.settings
    settings?.setNeedInitialFocus(false)
    requestFocus()
    settings?.setNeedInitialFocus(true)
}

/**
 * Holds what comes and goes over a page: a message (docs/TEMPLATE_SPEC.md T3.5), or Discard and Rebuild (T5.13). It
 * fades, and its height grows to that of what it holds or shrinks to nothing, so what is around it slides rather than
 * jumps. It does so at once in a window that isn't laid out yet and with the system's Remove animations, which
 * animators follow.
 *
 * What it holds rests on its bottom and reaches out of it while it is lower, so its parent mustn't clip it. On its way
 * out it takes no touches or keys, and screen readers skip it. The keyboard focus goes back to where it was on the page:
 * Android would give it to the window's first control.
 */
open class Unfolding(context: Context) : FrameLayout(context) {
    /** What it holds, at its full height. It fades rather than this view, as Android cuts a fading view off at its edges. */
    val held = FrameLayout(context).apply { clipChildren = false }

    /** How much of it is there, from 0 to 1. */
    var presence = 0f
        private set

    private var open = false
    private var animator: ValueAnimator? = null

    /** The height it had as it last began to change, and how much of that change is done. */
    private var heightBefore = 0
    private var changed = 1f

    /** What had the keyboard focus on the page before something here took it. */
    private var cameFrom: View? = null

    private val focusFollower = ViewTreeObserver.OnGlobalFocusChangeListener { old, new ->
        if (old != null && new != null && around(new) === this) {
            val other = around(old)
            // From the message to the buttons under it, or back, it is still the same place on the page.
            if (other !== this) cameFrom = if (other == null) old else other.cameFrom
        }
    }

    init {
        isVisible = false
        clipChildren = false
        addView(held, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(focusFollower)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusFollower)
        cameFrom = null
        super.onDetachedFromWindow()
    }

    private fun around(view: View): Unfolding? = view.ancestors.filterIsInstance<Unfolding>().firstOrNull()

    private fun giveFocusBack() {
        if (hasFocus()) cameFrom?.takeIf { it.isShown }?.takeFocusBack()
    }

    /** Comes, with what it holds. */
    fun unfold() {
        if (!open) change(opens = true)
    }

    /** Goes, and still holds what it did. */
    fun fold() {
        if (!open) return
        giveFocusBack()
        change(opens = false)
    }

    /** Comes with [view], or fades over to it from what it held if [fades]. */
    fun show(view: View, fades: Boolean) {
        giveFocusBack()
        if (fades && open && moves()) {
            // A swipe that let it go leaves a listener that would set its transparency too.
            for (old in held.children) old.animate().setUpdateListener(null).alpha(0f).setDuration(CHANGE_MS).withEndAction { held.removeView(old) }
            view.alpha = 0f
            view.animate().alpha(1f).setDuration(CHANGE_MS)
        } else {
            held.removeAllViews()
        }
        held.addView(view, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        change(opens = true)
    }

    private fun moves() = ValueAnimator.areAnimatorsEnabled() && (parent as? View)?.isLaidOut == true

    private fun change(opens: Boolean) {
        val before = presence
        heightBefore = if (isVisible) height else 0
        open = opens
        isVisible = true
        importantForAccessibility = if (opens) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Its end would otherwise hide what comes back meanwhile.
        animator?.removeAllListeners()
        animator?.cancel()
        animator = null
        fun place(done: Float) {
            changed = done
            presence = before + ((if (opens) 1f else 0f) - before) * done
            // Accessibility services skip what is fully transparent, and it is already there as it begins to come.
            held.alpha = presence.coerceAtLeast(LEAST_ALPHA)
            requestLayout()
        }
        fun end() {
            place(1f)
            isVisible = opens
        }
        if (!moves()) return end()
        place(0f)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = CHANGE_MS
            interpolator = AnimationUtils.loadInterpolator(context, android.R.interpolator.fast_out_slow_in)
            addUpdateListener { place(it.animatedValue as Float) }
            doOnEnd { end() }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        // The last is the one that stays.
        val full = if (open) held.children.lastOrNull()?.measuredHeight ?: 0 else 0
        setMeasuredDimension(measuredWidth, (heightBefore + (full - heightBefore) * changed).roundToInt())
    }

    override fun dispatchTouchEvent(event: MotionEvent) = !open || super.dispatchTouchEvent(event)

    override fun dispatchKeyEvent(event: KeyEvent) = !open || super.dispatchKeyEvent(event)

    private companion object {
        const val CHANGE_MS = 200L
        const val LEAST_ALPHA = 0.01f
    }
}
