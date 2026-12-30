package com.valghora.shrimpl.webapp

import android.app.Dialog
import android.content.Context
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.valghora.shrimpl.core.profile.WindowSize
import com.valghora.shrimpl.webapp.OptionRows.dp

/**
 * The dialogs App options edits a setting in (docs/TEMPLATE_SPEC.md T5.8): the ones of Shrimpl's edit page
 * (docs/SHRIMPL_SPEC.md R3.3), a title over its fields, with Cancel and Okay as text buttons. Each is
 * shown as it is made; Okay hands the value on as typed, and the row then shows what is wrong with it.
 */
internal object OptionDialogs {
    /** One text field, labelled as the dialog is. Enter in it is Okay. */
    fun text(context: Context, title: String, value: String, uri: Boolean, onDone: (String) -> Unit): AlertDialog {
        val field = OptionField(context, title, value, InputType.TYPE_CLASS_TEXT or if (uri) InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        return dialog(context, title, listOf(field.view), last = field) { onDone(field.text.trim()) }
    }

    /**
     * A window size: its width and its height, side by side. A field that isn't a number is 0, which no window size may be.
     * Enter goes from the first to the second, and there it is Okay.
     */
    fun size(context: Context, title: String, size: WindowSize, onDone: (WindowSize) -> Unit): AlertDialog {
        val width = OptionField(context, context.getString(R.string.option_width_dp), size.width.toString(), InputType.TYPE_CLASS_NUMBER)
        val height = OptionField(context, context.getString(R.string.option_height_dp), size.height.toString(), InputType.TYPE_CLASS_NUMBER)
        width.onEnter(EditorInfo.IME_ACTION_NEXT) { height.edit.requestFocus() }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(width.view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(height.view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(context, 12) })
        }
        return dialog(context, title, listOf(row), last = height) { onDone(WindowSize(width.text.toIntOrNull() ?: 0, height.text.toIntOrNull() ?: 0)) }
    }

    /**
     * The app's domains: a field that adds one, over a row each with an X that removes it. A domain still in the
     * field is added by Okay.
     */
    fun domains(context: Context, title: String, initial: List<String>, onDone: (List<String>) -> Unit): AlertDialog {
        val field = OptionField(context, context.getString(R.string.option_add_domain), "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        var domains = emptyList<String>()
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun shape() {
            OptionRows.shapeItems(rows, com.google.android.material.R.attr.colorSurfaceContainerHighest)
            rows.isVisible = domains.isNotEmpty()
        }
        fun remove(row: View, domain: String) {
            val index = rows.indexOfChild(row)
            val focused = row.hasFocus()
            domains = domains - domain
            rows.removeView(row)
            shape()
            // The X is gone, and would leave keyboard focus nowhere.
            if (focused) (rows.getChildAt(minOf(index, rows.childCount - 1)) ?: field.edit).requestFocus()
        }
        fun add(domain: String) {
            if (domain.isEmpty() || domain in domains) return
            domains = domains + domain
            rows.addView(OptionRows.removableRow(context, domain, context.getString(R.string.option_remove_domain, domain)) { remove(it, domain) })
            shape()
        }
        fun addTyped() = add(field.text.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/'))
        initial.forEach(::add)
        shape()
        fun takeTyped() {
            // The button is off once the field is empty, and would leave keyboard focus nowhere.
            field.edit.requestFocus()
            addTyped()
            field.text = ""
        }
        val button = OptionField.roundButton(context).apply {
            setIconResource(R.drawable.ic_zoom_in)
            contentDescription = context.getString(R.string.action_add)
            tooltipText = contentDescription
            isEnabled = false
            setOnClickListener { takeTyped() }
        }
        field.onEnter(EditorInfo.IME_ACTION_DONE, ::takeTyped)
        field.edit.doAfterTextChanged { button.isEnabled = field.text.isNotBlank() }
        val explanation = OptionRows.text(
            context, context.getString(R.string.option_domains_detail), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true,
        )
        return dialog(context, title, listOf(explanation, field.beside(button), rows)) {
            addTyped()
            onDone(domains)
        }
    }

    /**
     * Gives [dialog] the width of Shrimpl's (docs/WINDOW_SIZES.md), whatever it holds: [widthDp], or
     * the window's less a margin. Once it shows, and again as the window resizes.
     */
    fun fit(dialog: Dialog, widthDp: Int = WIDTH_DP) {
        val context = dialog.context
        // Material draws the dialog a margin in from each side of its window.
        val width = minOf(widthDp + 2 * MARGIN_DP, context.resources.configuration.screenWidthDp)
        dialog.window?.setLayout(dp(context, width), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** A dialog of [parts] under [title], with Cancel and Okay; [onOkay] runs when Okay is selected, also by Enter in the [last] field. */
    private fun dialog(context: Context, title: String, parts: List<View>, last: OptionField? = null, onOkay: () -> Unit): AlertDialog {
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(body(context, parts))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_okay) { _, _ -> onOkay() }
            .show()
        fit(dialog)
        last?.onEnter(EditorInfo.IME_ACTION_DONE) { dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
        return dialog
    }

    /** What a dialog holds under its title: [parts], 16 dp apart, which scroll where the window is too short for them. */
    fun body(context: Context, parts: List<View>): View = FadingScroll(context).apply {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val side = dp(context, 24)
            setPadding(side, dp(context, 16), side, 0)
            parts.forEachIndexed { index, part ->
                addView(part, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (index > 0) topMargin = dp(context, 16)
                })
            }
        })
    }

    /** Material's widest dialog, and the space at its sides in a narrower window. */
    private const val WIDTH_DP = 560
    private const val MARGIN_DP = 24
}
