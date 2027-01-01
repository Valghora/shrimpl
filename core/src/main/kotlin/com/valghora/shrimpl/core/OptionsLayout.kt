package com.valghora.shrimpl.core

/**
 * What App options (docs/TEMPLATE_SPEC.md T5.8) and its list of hidden elements (T5.11) show in, in a window of a given
 * size. The thresholds and their reasons are in docs/WINDOW_SIZES.md.
 */
enum class OptionsLayout {
    /** A bottom sheet: a phone, or a window too short for a dialog. */
    SHEET,

    /** A dialog in the middle of the window. */
    DIALOG,

    /** A larger dialog, which grows with what it holds: a window that has two panes in Shrimpl. */
    POPUP,
    ;

    companion object {
        /** Material's Medium width class: the narrowest window with a dialog. */
        const val DIALOG_MIN_WIDTH_DP = 600

        /** Material's Medium height class; a phone on its side is shorter. */
        const val DIALOG_MIN_HEIGHT_DP = 480

        /** Material's Expanded width class, for a window that fills the screen, and its Large one for a window that shares it. */
        const val POPUP_MIN_WIDTH_DP = 840
        const val SHARED_POPUP_MIN_WIDTH_DP = 1200

        /** What it shows in, in a window [widthDp] by [heightDp], which [shares] the screen or fills it. */
        fun of(widthDp: Int, heightDp: Int, shares: Boolean): OptionsLayout = when {
            widthDp < DIALOG_MIN_WIDTH_DP || heightDp < DIALOG_MIN_HEIGHT_DP -> SHEET
            widthDp < (if (shares) SHARED_POPUP_MIN_WIDTH_DP else POPUP_MIN_WIDTH_DP) -> DIALOG
            else -> POPUP
        }
    }
}
