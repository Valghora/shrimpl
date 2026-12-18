package com.valghora.shrimpl.webapp

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.updateLayoutParams
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.R as MaterialR

/**
 * The App options hint (docs/TEMPLATE_SPEC.md T5.8): a Material banner across the top of the page, in the
 * device's theme, with a lightbulb, "Hint:" in the theme's primary color and bold, the hint, and Okay.
 * It pushes the page and the loading bar down rather than covering the page, so it never hides a site's
 * own controls. [onOkay] runs when Okay is selected.
 */
class OptionsHintBanner(
    private val context: Context,
    private val root: FrameLayout,
    private val below: List<View>,
    private val onOkay: () -> Unit,
) {
    private val primary = MaterialColors.getColor(root, androidx.appcompat.R.attr.colorPrimary)
    private val onSurface = MaterialColors.getColor(root, MaterialR.attr.colorOnSurface)

    /** Each view's top margin before the banner pushed it down, to restore once it goes. */
    private val margins = below.associateWith { (it.layoutParams as FrameLayout.LayoutParams).topMargin }

    private val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(MIN_HEIGHT_DP)
        setPaddingRelative(dp(START_DP), dp(VERTICAL_DP), dp(END_DP), dp(VERTICAL_DP))
        background = background()
        isClickable = true
        addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_lightbulb)
                imageTintList = android.content.res.ColorStateList.valueOf(primary)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP)).apply { marginEnd = dp(GAP_DP) },
        )
        addView(
            TextView(context).apply {
                setTextAppearance(MaterialR.style.TextAppearance_Material3_BodyMedium)
                setTextColor(onSurface)
                text = message()
                // Screen readers hear it once, as it appears.
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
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
        // Invariant: while it shows, every view in [below] starts where the banner ends.
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) pushDown(bottom - top)
        }
    }

    /** Whether the banner is in the window. */
    val isShowing: Boolean get() = view.parent != null

    fun show() {
        if (isShowing) return
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
    }

    /** Takes the banner away, and the page back up to the top. */
    fun dismiss() {
        if (!isShowing) return
        root.removeView(view)
        pushDown(0)
    }

    private fun pushDown(height: Int) {
        for ((child, margin) in margins) {
            child.updateLayoutParams<FrameLayout.LayoutParams> { topMargin = margin + height }
        }
    }

    /** "Hint:" bold in the icon's color, then the hint. */
    private fun message(): CharSequence {
        val label = context.getString(R.string.options_hint_label)
        return SpannableStringBuilder(label).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(primary), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(' ')
            append(context.getString(R.string.options_hint))
        }
    }

    /** The theme's surface, with a 1 dp outline-variant line along the bottom. */
    private fun background(): LayerDrawable {
        val line = GradientDrawable().apply { setColor(MaterialColors.getColor(root, MaterialR.attr.colorOutlineVariant)) }
        val surface = GradientDrawable().apply { setColor(MaterialColors.getColor(root, MaterialR.attr.colorSurface)) }
        return LayerDrawable(arrayOf(line, InsetDrawable(surface, 0, 0, 0, dp(DIVIDER_DP))))
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val MIN_HEIGHT_DP = 56
        const val START_DP = 16
        const val END_DP = 8
        const val VERTICAL_DP = 4
        const val ICON_DP = 24
        const val GAP_DP = 12
        const val DIVIDER_DP = 1
    }
}
