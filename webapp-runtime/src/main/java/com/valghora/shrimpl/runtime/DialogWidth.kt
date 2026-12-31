package com.valghora.shrimpl.runtime

import android.app.Dialog
import android.content.res.Configuration
import android.view.ViewGroup
import com.valghora.shrimpl.runtime.OptionRows.dp

/** How large the dialogs of a web app are (docs/TEMPLATE_SPEC.md T5.8, T5.13, T6.5): left alone, Android makes one a share of its window. */
internal object DialogWidth {
    /** Material's widest dialog, and the least space around it in a smaller window. */
    const val DIALOG_WIDTH_DP = 560
    const val DIALOG_MARGIN_DP = 24

    /** What holds a list or settings in a large window, as Shrimpl's popups: its width, the most of its height, and the least space around it. */
    const val POPUP_WIDTH_DP = 720
    const val POPUP_MAX_HEIGHT_DP = 800
    const val POPUP_MARGIN_DP = 56

    /** Gives [dialog] its width, [widest] at most, in a window of [window]'s size. It is as tall as its contents. */
    fun fit(dialog: Dialog, window: Configuration, widest: Int = DIALOG_WIDTH_DP) {
        // Material draws the dialog a margin in from each side of its window.
        dialog.window?.setLayout(dp(dialog.context, minOf(widest + 2 * DIALOG_MARGIN_DP, window.screenWidthDp)), ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
