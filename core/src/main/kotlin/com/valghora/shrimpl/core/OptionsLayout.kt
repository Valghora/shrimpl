package com.valghora.shrimpl.core

/**
 * How App options (docs/TEMPLATE_SPEC.md T5.8) shows in a window of a given size. The thresholds and
 * their reasons are in docs/WINDOW_SIZES.md.
 */
enum class OptionsLayout {
    /** Fills the window, one level at a time: a phone, or a window too short for a popup. */
    FULL_WINDOW,

    /** A popup, one level at a time. */
    ONE_PAGE,

    /** A larger popup with the categories beside their settings. */
    TWO_PANES,
    ;

    companion object {
        /** Material's Medium width class: the narrowest window with a popup. */
        const val POPUP_MIN_WIDTH_DP = 600

        /** Material's Medium height class; a phone on its side is shorter. */
        const val POPUP_MIN_HEIGHT_DP = 480

        /** Material's Large width class, where Shrimpl shows two panes in a desktop window too. */
        const val TWO_PANE_MIN_WIDTH_DP = 1200

        /** The layout for a window [widthDp] by [heightDp]. */
        fun of(widthDp: Int, heightDp: Int): OptionsLayout = when {
            widthDp < POPUP_MIN_WIDTH_DP || heightDp < POPUP_MIN_HEIGHT_DP -> FULL_WINDOW
            widthDp < TWO_PANE_MIN_WIDTH_DP -> ONE_PAGE
            else -> TWO_PANES
        }
    }
}
