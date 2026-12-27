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
    ;

    companion object {
        /** Material's Medium width class: the narrowest window with a dialog. */
        const val DIALOG_MIN_WIDTH_DP = 600

        /** Material's Medium height class; a phone on its side is shorter. */
        const val DIALOG_MIN_HEIGHT_DP = 480

        /** What it shows in, in a window [widthDp] by [heightDp]. */
        fun of(widthDp: Int, heightDp: Int): OptionsLayout =
            if (widthDp < DIALOG_MIN_WIDTH_DP || heightDp < DIALOG_MIN_HEIGHT_DP) SHEET else DIALOG

        /**
         * The tallest the list of hidden elements gets in a window [heightDp] tall, as it can be any length and the page
         * stays in view: two thirds of it. A window too short for a dialog has no room to spare, so there it may fill it.
         */
        fun maxListHeightDp(heightDp: Int): Int = if (heightDp < DIALOG_MIN_HEIGHT_DP) heightDp else heightDp * 2 / 3
    }
}
