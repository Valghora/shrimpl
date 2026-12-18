package com.valghora.shrimpl.ui.common

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A tooltip opens above its button, or below it where above would reach under the status bar or a
 * desktop window's caption bar (R1.1).
 */
class TooltipPositionTest {
    /** Material's own placement: centred above the anchor, 4 px apart. */
    private val above = object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
            IntOffset(anchorBounds.left, anchorBounds.top - popupContentSize.height - SPACING)
    }

    private fun place(anchorTop: Int, topInset: Int) = BelowTheTopBars(above, topInset, SPACING)
        .calculatePosition(IntRect(100, anchorTop, 148, anchorTop + 48), IntSize(1000, 800), LayoutDirection.Ltr, IntSize(120, 40))

    @Test
    fun aButtonBelowTheCaptionBarGetsItsTooltipBelow() {
        // Caption bar 48 px; a top bar button at 60: above would start at 16, under the caption.
        assertEquals(IntOffset(100, 60 + 48 + SPACING), place(anchorTop = 60, topInset = 48))
    }

    @Test
    fun aButtonWithRoomAboveKeepsItsTooltipAbove() {
        assertEquals(IntOffset(100, 400 - 40 - SPACING), place(anchorTop = 400, topInset = 48))
    }

    private companion object {
        const val SPACING = 4
    }
}
