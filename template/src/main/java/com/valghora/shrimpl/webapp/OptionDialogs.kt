package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipDrawable
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.valghora.shrimpl.core.profile.WindowSize
import com.valghora.shrimpl.webapp.OptionRows.dp

/**
 * The dialogs App options edits a setting in (docs/TEMPLATE_SPEC.md T5.8): the ones of Shrimpl's edit page
 * (docs/SHRIMPL_SPEC.md R3.3), a title over its fields, with Cancel and Okay as text buttons. Each is
 * shown as it is made; Okay hands the value on as typed, and the row then shows what is wrong with it.
 */
internal object OptionDialogs {
    /** One text field, labelled as the dialog is. */
    fun text(context: Context, title: String, value: String, uri: Boolean, onDone: (String) -> Unit): AlertDialog {
        val field = field(context, title, value, InputType.TYPE_CLASS_TEXT or if (uri) InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        return dialog(context, title, listOf(field)) { onDone(field.text.trim()) }
    }

    /** A window size: its width and its height, side by side. A field that isn't a number is 0, which no window size may be. */
    fun size(context: Context, title: String, size: WindowSize, onDone: (WindowSize) -> Unit): AlertDialog {
        val width = field(context, context.getString(R.string.option_width_dp), size.width.toString(), InputType.TYPE_CLASS_NUMBER)
        val height = field(context, context.getString(R.string.option_height_dp), size.height.toString(), InputType.TYPE_CLASS_NUMBER)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(width, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(height, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(context, 12) })
        }
        return dialog(context, title, listOf(row)) { onDone(WindowSize(width.text.toIntOrNull() ?: 0, height.text.toIntOrNull() ?: 0)) }
    }

    /** The app's domains: a chip each, whose selection removes it, and a field that adds one. A domain still in the field is added by Okay. */
    fun domains(context: Context, title: String, initial: List<String>, onDone: (List<String>) -> Unit): AlertDialog {
        var domains = initial
        val chips = ChipGroup(context).apply { chipSpacingHorizontal = dp(context, 8) }
        fun show() {
            chips.removeAllViews()
            domains.forEach { domain ->
                chips.addView(chip(context, domain) {
                    domains = domains - domain
                    show()
                })
            }
            chips.isVisible = domains.isNotEmpty()
        }
        show()
        val field = field(context, context.getString(R.string.option_add_domain), "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        fun add() {
            val domain = field.text.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/')
            if (domain.isNotEmpty() && domain !in domains) domains = domains + domain
            field.text = ""
            show()
        }
        field.edit.imeOptions = EditorInfo.IME_ACTION_DONE
        field.edit.setOnEditorActionListener { _, _, _ ->
            add()
            true
        }
        field.input.apply {
            endIconMode = TextInputLayout.END_ICON_CUSTOM
            setEndIconDrawable(R.drawable.ic_zoom_in)
            setEndIconContentDescription(R.string.action_add)
            setEndIconOnClickListener { add() }
        }
        val explanation = OptionRows.text(
            context, context.getString(R.string.option_domains_detail), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true,
        )
        return dialog(context, title, listOf(explanation, chips, field)) {
            add()
            onDone(domains)
        }
    }

    /** A dialog of [parts], 12 dp apart, under [title]; [onOkay] runs when Okay is selected. */
    private fun dialog(context: Context, title: String, parts: List<View>, onOkay: () -> Unit): AlertDialog {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val side = dp(context, 24)
            setPadding(side, dp(context, 16), side, 0)
            parts.forEachIndexed { index, part ->
                addView(part, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (index > 0) topMargin = dp(context, 12)
                })
            }
        }
        return MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(column)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_okay) { _, _ -> onOkay() }
            .show()
    }

    /**
     * Shrimpl's text field (docs/SHRIMPL_SPEC.md R3.1) in a dialog: filled with surface container highest,
     * 12 dp corners, no line under it, and a primary edge while it has focus.
     */
    private class Field(context: Context, label: String, value: String, type: Int) : LinearLayout(context) {
        val input = TextInputLayout(context, null, com.google.android.material.R.attr.textInputFilledStyle).apply {
            hint = label
            boxBackgroundColor = OptionRows.color(context, com.google.android.material.R.attr.colorSurfaceContainerHighest)
            val corner = dp(context, CORNER_DP).toFloat()
            setBoxCornerRadii(corner, corner, corner, corner)
            boxStrokeWidth = 0
            boxStrokeWidthFocused = 0
        }
        val edit = TextInputEditText(input.context).apply {
            inputType = type
            setText(value)
        }
        private val edge = MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, CORNER_DP).toFloat()).build()).apply {
            fillColor = ColorStateList.valueOf(Color.TRANSPARENT)
            setStroke(dp(context, 2).toFloat(), OptionRows.color(context, androidx.appcompat.R.attr.colorPrimary))
        }

        var text: String
            get() = edit.text?.toString().orEmpty()
            set(value) = edit.setText(value)

        init {
            input.addView(edit)
            addView(input, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            edit.setOnFocusChangeListener { _, focused -> foreground = if (focused) edge else null }
        }
    }

    private fun field(context: Context, label: String, value: String, type: Int) = Field(context, label, value, type)

    /** A domain's chip: an outlined input chip with a decorative X, the whole of it the button that removes the domain. */
    private fun chip(context: Context, domain: String, onRemove: () -> Unit) = Chip(context).apply {
        setChipDrawable(ChipDrawable.createFromAttributes(context, null, 0, com.google.android.material.R.style.Widget_Material3_Chip_Input))
        text = domain
        isCheckable = false
        isCloseIconVisible = true
        contentDescription = context.getString(R.string.option_remove_domain, domain)
        setOnClickListener { onRemove() }
        setOnCloseIconClickListener { onRemove() }
    }

    private const val CORNER_DP = 12
}
