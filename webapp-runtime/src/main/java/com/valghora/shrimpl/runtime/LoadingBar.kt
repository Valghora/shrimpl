package com.valghora.shrimpl.runtime

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.valghora.shrimpl.core.HexColor

/**
 * The loading bar (docs/TEMPLATE_SPEC.md T6.23): a 4 dp Material 3 determinate bar along the top of the
 * page, with rounded ends and a gap before its track, over the page, so the page never moves. It shows as soon as a page or link starts loading, fills with the
 * WebView's progress and fades out once the page has loaded. Screen readers hear "Loading" once, when it
 * shows.
 */
class LoadingBar(context: Context) {
    val view = LinearProgressIndicator(context).apply {
        isIndeterminate = false
        max = 100
        trackThickness = dp(context, THICKNESS_DP)
        trackCornerRadius = dp(context, THICKNESS_DP) / 2
        indicatorTrackGapSize = dp(context, GAP_DP)
        trackStopIndicatorSize = 0
        isVisible = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(context, THICKNESS_DP), Gravity.TOP).apply {
            // Inset, so the rounded ends show; the page still never moves.
            setMargins(dp(context, INSET_DP), dp(context, TOP_DP), dp(context, INSET_DP), 0)
        }
    }

    private val loading = context.getString(R.string.site_page_loading)

    /** Whether a load is showing, which Esc can stop. */
    val isShowing: Boolean get() = view.isVisible && view.alpha == 1f

    /** A page or link started loading: the bar shows at once, with a sliver filled. */
    fun started() {
        view.animate().cancel()
        view.alpha = 1f
        if (!view.isVisible) {
            view.setProgressCompat(START_PERCENT, false)
            view.isVisible = true
            // The live region speaks when the description appears, once per load.
            view.contentDescription = loading
        }
    }

    /** The WebView's progress, 0 to 100; it never moves back within a load. */
    fun progress(percent: Int) {
        if (!view.isVisible || percent <= view.progress) return
        view.setProgressCompat(percent, true)
    }

    /** The load ended, finished or stopped: the bar fills, then fades out. */
    fun finished() {
        if (!view.isVisible) return
        view.setProgressCompat(view.max, true)
        view.animate().alpha(0f).setStartDelay(FADE_DELAY_MS).setDuration(FADE_MS).withEndAction {
            view.isVisible = false
            view.contentDescription = null
            view.alpha = 1f
        }.start()
    }

    /**
     * Colors the bar for a page whose top is [under] (T6.23): [preferred], the app's header color, where
     * it stands out, else white or black ([HexColor.loadingBar]); the track is the same color, lighter.
     */
    fun tint(preferred: Int, under: Int) {
        val color = 0xFF000000.toInt() or HexColor.loadingBar(preferred and 0xFFFFFF, under and 0xFFFFFF)
        view.setIndicatorColor(color)
        view.trackColor = ColorUtils.setAlphaComponent(color, TRACK_ALPHA)
    }

    private companion object {
        const val START_PERCENT = 5
        const val FADE_DELAY_MS = 150L
        const val FADE_MS = 250L
        const val TRACK_ALPHA = 0x66
        const val THICKNESS_DP = 4
        const val GAP_DP = 4
        const val INSET_DP = 4
        const val TOP_DP = 2

        fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()
    }
}
