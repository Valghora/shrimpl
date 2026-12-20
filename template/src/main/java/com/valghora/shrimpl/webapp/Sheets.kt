package com.valghora.shrimpl.webapp

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView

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
