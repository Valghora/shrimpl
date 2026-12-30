package com.example.app.ui.design

import android.content.Context
import android.content.res.ColorStateList
import android.view.ViewGroup
import androidx.annotation.AttrRes
import androidx.annotation.DimenRes
import androidx.core.view.children
import androidx.core.widget.NestedScrollView
import com.example.app.R
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel

/**
 * Shapes the children of [group], a vertical LinearLayout, as one group of settings: round outside, tight where they
 * meet, a small gap apart. [itemColor] is one tone over what the group sits on, such as colorSurfaceContainer on a page.
 */
fun shapeGroup(group: ViewGroup, @AttrRes itemColor: Int) {
    val context = group.context
    val outer = context.px(R.dimen.design_corner_item).toFloat()
    val inner = context.px(R.dimen.design_corner_item_inner).toFloat()
    val items = group.children.toList()
    items.forEachIndexed { index, item ->
        val top = if (index == 0) outer else inner
        val bottom = if (index == items.lastIndex) outer else inner
        val shape = ShapeAppearanceModel.builder()
            .setTopLeftCornerSize(top).setTopRightCornerSize(top)
            .setBottomLeftCornerSize(bottom).setBottomRightCornerSize(bottom)
            .build()
        item.background = MaterialShapeDrawable(shape).apply { fillColor = ColorStateList.valueOf(MaterialColors.getColor(item, itemColor)) }
        // The item's ripple stays inside its rounded shape.
        item.clipToOutline = true
        (item.layoutParams as ViewGroup.MarginLayoutParams).topMargin = if (index > 0) context.px(R.dimen.design_item_gap) else 0
    }
}

/** What scrolls over the buttons of a sheet or dialog: it fades out over them for as long as there is more to scroll to. */
class FadingScroll(context: Context) : NestedScrollView(context) {
    init {
        isVerticalFadingEdgeEnabled = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Less of a short one, so a field being typed in over the keyboard stays readable.
        setFadingEdgeLength(minOf(context.px(R.dimen.design_main_button_fade), h / 4))
    }

    /** Only the end is over buttons. */
    override fun getTopFadingEdgeStrength(): Float = 0f
}

private fun Context.px(@DimenRes size: Int) = resources.getDimensionPixelSize(size)
