package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.AttrRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.updatePaddingRelative
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.valghora.shrimpl.webapp.OptionRows.dp

/**
 * Shrimpl's text field (docs/SHRIMPL_SPEC.md R3.1) in App options (docs/TEMPLATE_SPEC.md T5.8): a pill
 * filled with [fill], no line under it, and a primary edge while it has focus.
 */
internal class OptionField(
    context: Context,
    label: String,
    value: String,
    type: Int,
    @AttrRes fill: Int = com.google.android.material.R.attr.colorSurfaceContainerHighest,
) {
    private val corner = dp(context, HEIGHT_DP / 2).toFloat()
    private val input = TextInputLayout(context, null, com.google.android.material.R.attr.textInputFilledStyle).apply {
        hint = label
        boxBackgroundColor = OptionRows.color(context, fill)
        setBoxCornerRadii(corner, corner, corner, corner)
        boxStrokeWidth = 0
        boxStrokeWidthFocused = 0
    }
    val edit = TextInputEditText(input.context).apply {
        inputType = type
        setText(value)
        // The label rests where the rows' text starts.
        updatePaddingRelative(start = dp(context, 20), end = dp(context, 20))
    }
    private val edge = MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(corner).build()).apply {
        fillColor = ColorStateList.valueOf(Color.TRANSPARENT)
        setStroke(dp(context, 2).toFloat(), OptionRows.color(context, androidx.appcompat.R.attr.colorPrimary))
    }

    var text: String
        get() = edit.text?.toString().orEmpty()
        set(value) = edit.setText(value)

    val view = FrameLayout(context).apply {
        input.addView(edit)
        addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        edit.setOnFocusChangeListener { _, focused -> foreground = if (focused) edge else null }
    }

    /**
     * [action] by the on-screen keyboard's action key, which is [imeAction], and by Enter, as it is released: a release
     * that came after [action] would act on what that leads to.
     */
    fun onEnter(imeAction: Int, action: () -> Unit) {
        edit.imeOptions = imeAction
        edit.setOnEditorActionListener { _, _, event ->
            if (event?.action != KeyEvent.ACTION_DOWN) action()
            true
        }
    }

    /** The field with [button] after it, a [roundButton]. */
    fun beside(button: MaterialButton): View = LinearLayout(view.context).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(button, LinearLayout.LayoutParams(dp(context, HEIGHT_DP), dp(context, HEIGHT_DP)).apply { marginStart = dp(context, 8) })
    }

    companion object {
        /** The field's height at the default text size, and its button's. */
        const val HEIGHT_DP = 56

        /** The round tonal button that goes [beside] a field; its icon and label are the caller's. */
        fun roundButton(context: Context) = MaterialButton(
            ContextThemeWrapper(context, R.style.ThemeOverlay_Wrapper_SearchButton), null, com.google.android.material.R.attr.materialIconButtonFilledTonalStyle,
        )
    }
}

/**
 * App options' search (docs/TEMPLATE_SPEC.md T5.8), as on Shrimpl's New app page (docs/SHRIMPL_SPEC.md
 * R3.1): a pill in the rows' color, [fill], and a round tonal button of its height. [onQuery] gets the
 * text with every change, so the button has nothing to start: with text in the field it clears it.
 */
internal class OptionSearchField(private val context: Context, @AttrRes fill: Int, query: String, onQuery: (String) -> Unit) {
    private val pill = OptionField(context, context.getString(R.string.action_search), query, InputType.TYPE_CLASS_TEXT, fill)
    private val button = OptionField.roundButton(context)

    /** Whether the field has focus. */
    val typing: Boolean get() = pill.edit.hasFocus()

    init {
        // In a short window the keyboard would otherwise cover the results with a field of its own.
        pill.edit.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_FULLSCREEN
        pill.edit.setOnEditorActionListener { _, _, _ ->
            hideKeyboard()
            true
        }
        pill.edit.doAfterTextChanged {
            showButton()
            onQuery(pill.text)
        }
        button.setOnClickListener {
            clear()
            // For the next search to be typed.
            pill.edit.requestFocus()
        }
        showButton()
    }

    val view = pill.beside(button)

    private fun showButton() {
        val empty = pill.text.isEmpty()
        val label = context.getString(if (empty) R.string.action_search else R.string.action_clear)
        button.setIconResource(if (empty) R.drawable.ic_search else R.drawable.ic_close)
        button.contentDescription = label
        button.tooltipText = label
        button.isEnabled = !empty
    }

    /** Empties the field. That turns the button off, whose keyboard focus would go to the window's first control. */
    fun clear() {
        if (button.isFocused) pill.edit.requestFocus()
        pill.text = ""
    }

    /** Takes focus with the cursor after the text, from what is about to go away or a field this one replaced. */
    fun resume() {
        pill.edit.requestFocus()
        pill.edit.setSelection(pill.text.length)
    }

    /** Ends typing: hides the keyboard, and gives up focus unless the window's first control would get it. */
    fun leave() {
        hideKeyboard()
        if (pill.edit.isInTouchMode) pill.edit.clearFocus()
    }

    private fun hideKeyboard() {
        pill.edit.windowInsetsController?.hide(WindowInsets.Type.ime())
    }
}
