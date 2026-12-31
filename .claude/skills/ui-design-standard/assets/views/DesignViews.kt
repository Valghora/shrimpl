package com.example.app.ui.design

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.InputType
import android.view.ViewGroup
import androidx.annotation.AttrRes
import androidx.annotation.DimenRes
import androidx.core.view.children
import androidx.core.widget.NestedScrollView
import com.example.app.R
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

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

/** The text field of a dialog: a filled pill with its [label] inside, no line under it, and an edge while typing. Its `editText` has the text. */
fun dialogField(context: Context, label: String): TextInputLayout =
    TextInputLayout(context, null, com.google.android.material.R.attr.textInputFilledStyle).apply {
        val pill = ShapeAppearanceModel.builder().setAllCornerSizes(context.px(R.dimen.design_field) / 2f).build()
        boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
        boxBackgroundColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHighest)
        boxStrokeWidth = 0
        boxStrokeWidthFocused = 0
        hint = label
        val input = TextInputEditText(this.context).apply { inputType = InputType.TYPE_CLASS_TEXT }
        addView(input)
        // After the input is in, since the box takes Material's corners with it.
        setShapeAppearanceModel(pill)
        input.setOnFocusChangeListener { _, focused ->
            foreground = if (!focused) null else MaterialShapeDrawable(pill).apply {
                fillColor = ColorStateList.valueOf(Color.TRANSPARENT)
                setStroke(context.px(R.dimen.design_field_edge).toFloat(), MaterialColors.getColor(input, androidx.appcompat.R.attr.colorPrimary))
            }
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
