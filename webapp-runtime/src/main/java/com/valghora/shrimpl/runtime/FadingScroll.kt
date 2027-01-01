package com.valghora.shrimpl.runtime

import android.content.Context
import androidx.core.widget.NestedScrollView
import com.valghora.shrimpl.runtime.OptionRows.dp

/**
 * What scrolls over the buttons of a sheet, popup or dialog that is as tall as its contents, as Shrimpl's `FadingColumn`
 * (docs/TEMPLATE_SPEC.md T5.8, docs/SHRIMPL_SPEC.md R1.3): it fades out right over the buttons for as long as there is
 * more to scroll to. Android's own fading edge does that, and scrolls what gets keyboard focus clear of it.
 */
class FadingScroll(context: Context) : NestedScrollView(context) {
    init {
        isVerticalFadingEdgeEnabled = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Less of a short one, so a field being typed in over the keyboard stays readable.
        setFadingEdgeLength(minOf(dp(context, FADE_DP), h / FADE_SHARE))
    }

    /** Only the end is over buttons. */
    override fun getTopFadingEdgeStrength(): Float = 0f

    private companion object {
        const val FADE_DP = 56
        const val FADE_SHARE = 4
    }
}
