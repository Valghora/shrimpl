package com.valghora.shrimpl.webapp

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior

/**
 * The contents of a bottom sheet that opens as tall as [content] and can be dragged taller, up to [gap] pixels below the
 * status bar or a desktop window's title bar (docs/TEMPLATE_SPEC.md T5.8, docs/WINDOW_SIZES.md).
 *
 * Material moves a sheet without resizing it. So the sheet always has its greatest height, partly under the window's end,
 * and [content] is as tall as the part in sight.
 *
 * Invariant: [content] never reaches past the window's end, or its last rows couldn't be scrolled to.
 */
class TallSheet(context: Context, private val content: View, private val gap: Int) : FrameLayout(context) {
    private var behavior: BottomSheetBehavior<*>? = null
    private var topInset = 0

    /** How much of the sheet is in sight. */
    private var inSight = 0
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    init {
        addView(content)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            topInset = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()).top
            requestLayout()
            insets
        }
    }

    /** Lets [behavior] move the sheet between its two heights, starting at the greatest if [tall], and tells [onTall] which it rests at. */
    fun attach(behavior: BottomSheetBehavior<*>, tall: Boolean, onTall: (Boolean) -> Unit) {
        this.behavior = behavior
        behavior.state = if (tall) BottomSheetBehavior.STATE_EXPANDED else BottomSheetBehavior.STATE_COLLAPSED
        inSight = if (tall) Int.MAX_VALUE else 0
        behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                when (newState) {
                    BottomSheetBehavior.STATE_EXPANDED -> {
                        inSight = Int.MAX_VALUE
                        onTall(true)
                    }
                    BottomSheetBehavior.STATE_COLLAPSED -> {
                        inSight = 0
                        onTall(false)
                    }
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                inSight = (bottomSheet.parent as View).height - bottomSheet.top - bottomSheet.paddingBottom
            }
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val greatest = (MeasureSpec.getSize(heightMeasureSpec) - topInset - gap).coerceAtLeast(0)
        content.measure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val least = minOf(content.measuredHeight, greatest)
        behavior?.peekHeight = least
        content.measure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(inSight.coerceIn(least, greatest), MeasureSpec.EXACTLY))
        setMeasuredDimension(content.measuredWidth, greatest)
    }
}
