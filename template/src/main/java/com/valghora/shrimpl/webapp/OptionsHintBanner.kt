package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.OptionsLayout
import com.google.android.material.R as MaterialR

/**
 * The App options hint (docs/TEMPLATE_SPEC.md T5.8): a rounded Material card floating over the page, at its bottom in
 * a window that App options would fill and at its top in a larger one, in the device's theme only, never the site's
 * or the header's colors. A lightbulb in the theme's primary color starts the row, the hint follows, and Okay ends
 * it. [onOkay] runs when Okay is selected.
 */
class OptionsHintBanner(
    private val context: Context,
    private val root: FrameLayout,
    private val onOkay: () -> Unit,
) {
    private val words = TextView(context)

    // At most MAX_WIDTH_DP wide and centred, as messages are (T3.5); measured each time, since
    // the window resizes without recreating the activity.
    private val view: LinearLayout = object : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(dp(MAX_WIDTH_DP))
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.getMode(widthMeasureSpec)), heightMeasureSpec)
        }
    }.apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(START_DP), dp(VERTICAL_DP), dp(END_DP), dp(VERTICAL_DP))
        elevation = dp(ELEVATION_DP).toFloat()
        background = MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(CORNER_DP).toFloat()).build()).apply {
            fillColor = ColorStateList.valueOf(MaterialColors.getColor(root, MaterialR.attr.colorSurfaceContainerHigh))
        }
        isClickable = true
        addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_lightbulb)
                imageTintList = ColorStateList.valueOf(MaterialColors.getColor(root, androidx.appcompat.R.attr.colorPrimary))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP)).apply { marginEnd = dp(GAP_DP) },
        )
        addView(
            words.apply {
                setTextAppearance(MaterialR.style.TextAppearance_Material3_BodyMedium)
                setTextColor(MaterialColors.getColor(root, MaterialR.attr.colorOnSurface))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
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
     * Floats the banner [MARGIN_DP] in from the edges of the area between the system bars, centred once
     * the window is wider than [MAX_WIDTH_DP].
     */
    fun show() {
        if (isShowing) return
        val params = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        params.setMargins(dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP), dp(MARGIN_DP))
        root.addView(view, params)
        place()
        // A screen reader hears a change in a live region, not what one comes with, so the text comes last.
        words.setText(R.string.options_hint)
    }

    /** Moves the banner to the bottom or the top, as the window's size now calls for. */
    fun place() {
        if (!isShowing) return
        val window = context.resources.configuration
        val atBottom = OptionsLayout.of(window.screenWidthDp, window.screenHeightDp) == OptionsLayout.FULL_WINDOW
        val params = view.layoutParams as FrameLayout.LayoutParams
        params.gravity = (if (atBottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
        view.layoutParams = params
    }

    fun dismiss() {
        if (isShowing) root.removeView(view)
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val MARGIN_DP = 8
        const val MAX_WIDTH_DP = 600
        const val CORNER_DP = 16
        const val ELEVATION_DP = 3
        const val START_DP = 16
        const val END_DP = 8
        const val VERTICAL_DP = 12
        const val GAP_DP = 12
        const val ICON_DP = 24
    }
}
