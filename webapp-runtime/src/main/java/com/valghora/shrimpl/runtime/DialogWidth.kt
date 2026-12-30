package com.valghora.shrimpl.runtime

import android.app.Dialog
import android.content.res.Configuration
import android.view.ViewGroup
import com.valghora.shrimpl.runtime.OptionRows.dp

/** How wide every dialog of a web app is (docs/TEMPLATE_SPEC.md T5.8, T5.13, T6.5): left alone, Android makes one a share of its window. */
internal object DialogWidth {
    /** Material's widest dialog, and the least space around it in a smaller window. */
    const val DIALOG_WIDTH_DP = 560
    const val DIALOG_MARGIN_DP = 24

    /** Gives [dialog] its width in a window of [window]'s size. It is as tall as its contents. */
    fun fit(dialog: Dialog, window: Configuration) {
        // Material draws the dialog a margin in from each side of its window.
        dialog.window?.setLayout(dp(dialog.context, minOf(DIALOG_WIDTH_DP + 2 * DIALOG_MARGIN_DP, window.screenWidthDp)), ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
