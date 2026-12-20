package com.valghora.shrimpl.webapp

import android.content.Context
import android.graphics.Rect
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.appcompat.app.AlertDialog

/** A bottom sheet on surfaceContainer (T5.8), for [showFull]. */
internal fun sheetDialog(context: Context): BottomSheetDialog = BottomSheetDialog(context, R.style.ThemeOverlay_Wrapper_Sheet)

/**
 * Shows [content] in the sheet at full height, with no half-open stop, under a drag handle that
 * stays put while [content] scrolls (T5.8, T5.11), as Shrimpl's sheets open (docs/SHRIMPL_SPEC.md R1.3).
 */
internal fun BottomSheetDialog.showFull(content: View) {
    setContentView(
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(BottomSheetDragHandleView(context), ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        },
    )
    behavior.skipCollapsed = true
    behavior.state = BottomSheetBehavior.STATE_EXPANDED
    show()
}

/** A panel's dialog width (T5.8, T5.11): Material's widest dialog, where Compose caps Shrimpl's. */
private const val DIALOG_WIDTH_DP = 560f

/**
 * Shows the dialog [DIALOG_WIDTH_DP] wide, or the window's width when that is narrower. Left alone the
 * platform sizes it to a share of the window, far wider than its rows need in a laptop's full-size window.
 */
internal fun MaterialAlertDialogBuilder.showCapped(): AlertDialog {
    val dialog = show()
    val window = dialog.window ?: return dialog
    // The window includes the background's transparent insets around the visible dialog.
    val insets = Rect().also { window.decorView.background?.getPadding(it) }
    val metrics = context.resources.displayMetrics
    val width = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, DIALOG_WIDTH_DP, metrics).toInt() + insets.left + insets.right
    window.setLayout(minOf(width, metrics.widthPixels), ViewGroup.LayoutParams.WRAP_CONTENT)
    return dialog
}
