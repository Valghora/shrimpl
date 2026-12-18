package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.R as MaterialR

/**
 * The App options hint (docs/TEMPLATE_SPEC.md T5.8): a rounded Material card floating over the top of
 * the page, in the device's theme only, never the site's or the header's colors. "Hint" is a title in
 * the theme's primary color, the hint sits below it, and Okay ends the row. [onOkay] runs when Okay is
 * selected.
 */
class OptionsHintBanner(
    private val context: Context,
    private val root: FrameLayout,
    private val onOkay: () -> Unit,
) {
    // At most MAX_WIDTH_DP wide and centred, as Shrimpl's settings column is; measured each time, since
    // the window resizes without recreating the activity.
    private val view: LinearLayout = object : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(dp(MAX_WIDTH_DP))
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.getMode(widthMeasureSpec)), heightMeasureSpec)
        }
    }.apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(START_DP), dp(VERTICAL_DP), dp(END_DP), dp(VERTICAL_DP))
        elevation = dp(ELEVATION_DP).toFloat()
        background = MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(CORNER_DP).toFloat()).build()).apply {
            fillColor = ColorStateList.valueOf(MaterialColors.getColor(root, MaterialR.attr.colorSurfaceContainerHigh))
        }
        isClickable = true
        addView(words(), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(
            MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(R.string.options_hint_okay)
                setOnClickListener { onOkay() }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(GAP_DP)
            },
        )
    }

    /** Whether the banner is in the window. */
    val isShowing: Boolean get() = view.parent != null

    /**
     * Floats the banner [MARGIN_DP] in from the top and sides of the area below the system bars, centred
     * once the window is wider than [MAX_WIDTH_DP].
     */
    fun show() {
        if (isShowing) return
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        )
            .apply { setMargins(dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP), 0) }
        root.addView(view, params)
    }

    fun dismiss() {
        if (isShowing) root.removeView(view)
    }

    /** The "Hint" title over the hint itself. */
    private fun words() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // Screen readers hear the title and the hint once, as they appear.
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(
            TextView(context).apply {
                setTextAppearance(MaterialR.style.TextAppearance_Material3_TitleSmall)
                setTextColor(MaterialColors.getColor(root, androidx.appcompat.R.attr.colorPrimary))
                setText(R.string.options_hint_title)
                isAccessibilityHeading = true
            },
        )
        addView(
            TextView(context).apply {
                setTextAppearance(MaterialR.style.TextAppearance_Material3_BodyMedium)
                setTextColor(MaterialColors.getColor(root, MaterialR.attr.colorOnSurface))
                setText(R.string.options_hint)
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(TITLE_GAP_DP)
            },
        )
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val MARGIN_DP = 8
        const val MAX_WIDTH_DP = 720
        const val CORNER_DP = 16
        const val ELEVATION_DP = 3
        const val START_DP = 16
        const val END_DP = 8
        const val VERTICAL_DP = 12
        const val GAP_DP = 12
        const val TITLE_GAP_DP = 2
    }
}
