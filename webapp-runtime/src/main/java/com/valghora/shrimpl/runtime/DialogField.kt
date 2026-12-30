package com.valghora.shrimpl.runtime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.InputFilter
import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.valghora.shrimpl.runtime.OptionRows.color
import com.valghora.shrimpl.runtime.OptionRows.dp

/**
 * The text field of a web app's dialogs (docs/TEMPLATE_SPEC.md T5.13), and the only one there is: Shrimpl's own in Views, a filled pill with
 * its [label] inside, no line under it, and an edge while typing. It starts with [value] and takes [maxLength] characters; its `editText` has the text.
 */
internal fun dialogField(context: Context, label: String, value: String, maxLength: Int) =
    TextInputLayout(context, null, com.google.android.material.R.attr.textInputFilledStyle).apply {
        val pill = ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, CORNER_DP).toFloat()).build()
        boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
        boxBackgroundColor = color(context, com.google.android.material.R.attr.colorSurfaceContainerHighest)
        boxStrokeWidth = 0
        boxStrokeWidthFocused = 0
        hint = label
        val input = TextInputEditText(this.context).apply {
            setText(value)
            setSelection(value.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(maxLength))
        }
        addView(input)
        // Invariant: after the input is in, since the box takes Material's corners with it (AppOptionsLookTest).
        setShapeAppearanceModel(pill)
        input.setOnFocusChangeListener { _, focused ->
            foreground = if (!focused) null else MaterialShapeDrawable(pill).apply {
                fillColor = ColorStateList.valueOf(Color.TRANSPARENT)
                setStroke(dp(context, EDGE_DP).toFloat(), color(context, androidx.appcompat.R.attr.colorPrimary))
            }
        }
    }

/** Half its height, which makes it a pill. */
private const val CORNER_DP = 28
private const val EDGE_DP = 2
