package com.valghora.shrimpl.webapp

import android.app.Dialog
import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.valghora.shrimpl.core.adblock.HiddenElement

/**
 * The Hidden elements page (docs/TEMPLATE_SPEC.md T5.11), opened from App options: what Hide element
 * (T5.10) hid, oldest first, each with Show again, and Show all again after a confirmation, with a
 * mark on each element the page showing doesn't have, whose selector may no longer match the site.
 * Changes apply at once. A bottom sheet in a compact window, a dialog in a wider one, in the device's theme, as
 * the panel it opens from (T5.8).
 */
object HiddenElementsPage {
    /** Below this width the page is a bottom sheet, Material's compact window class. */
    private const val SHEET_BELOW_DP = 600

    /** What the page does: show one element again, or all of them. */
    class Actions(val showAgain: (HiddenElement) -> Unit, val showAll: () -> Unit)

    /**
     * Shows the page for [list] over [activity], marking the selectors in [missing]. Returns it, to
     * dismiss later.
     */
    fun show(activity: Context, list: List<HiddenElement>, missing: Set<String>, actions: Actions): Dialog {
        val context = AppOptionsPanel.deviceThemed(activity)
        val compact = context.resources.configuration.screenWidthDp < SHEET_BELOW_DP
        val body = body(context, list, missing, actions)
        return if (compact) sheet(context, body) else dialog(context, body)
    }

    private fun dialog(context: Context, body: View): Dialog =
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.hidden_elements)
            .setView(NestedScrollView(context).apply { addView(body) })
            .setPositiveButton(R.string.action_done, null)
            .show()

    private fun sheet(context: Context, body: View): Dialog {
        val sheet = BottomSheetDialog(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = dp(context, 8), bottom = dp(context, 16))
            addView(text(context, context.getString(R.string.hidden_elements), com.google.android.material.R.attr.textAppearanceHeadlineSmall).apply {
                updatePadding(left = dp(context, 24), right = dp(context, 24), bottom = dp(context, 8))
                ViewCompat.setAccessibilityHeading(this, true)
            })
            addView(NestedScrollView(context).apply { addView(body) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                updatePadding(left = dp(context, 12), right = dp(context, 12), top = dp(context, 8))
                addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
                addView(button(context, R.string.action_done, androidx.appcompat.R.attr.borderlessButtonStyle) { sheet.dismiss() })
            })
        }
        sheet.setContentView(content)
        sheet.show()
        return sheet
    }

    /**
     * The rows, the empty state, and Show all again. A row goes as soon as its element shows again; the
     * last one leaves the empty state, which says how to hide something.
     */
    private fun body(context: Context, list: List<HiddenElement>, missing: Set<String>, actions: Actions): View {
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val empty = text(context, context.getString(R.string.hidden_empty), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true).apply {
            updatePadding(left = dp(context, 24), right = dp(context, 24), top = dp(context, 8), bottom = dp(context, 8))
            isVisible = list.isEmpty()
            // Heard when the last row goes and it shows.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val showAll = button(context, R.string.hidden_show_all, com.google.android.material.R.attr.materialButtonOutlinedStyle) {}.apply {
            isVisible = list.isNotEmpty()
        }
        fun emptied() {
            if (rows.isNotEmpty()) return
            empty.isVisible = true
            showAll.isVisible = false
        }
        list.forEach { element ->
            rows.addView(row(context, element, element.selector in missing) { row ->
                rows.removeView(row)
                actions.showAgain(element)
                emptied()
            })
        }
        showAll.setOnClickListener {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.hidden_show_all_title)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.hidden_show_all_confirm) { _, _ ->
                    rows.removeAllViews()
                    actions.showAll()
                    emptied()
                }
                .show()
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(empty)
            addView(rows)
            addView(showAll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(context, 24)
                topMargin = dp(context, 8)
            })
        }
    }

    /**
     * One hidden element: its label, under it "Not found on the last page shown" when [missing], and Show
     * again, which names the element for a screen reader.
     */
    private fun row(context: Context, element: HiddenElement, missing: Boolean, onShowAgain: (View) -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 56)
            updatePadding(left = dp(context, 24), right = dp(context, 12), top = dp(context, 4), bottom = dp(context, 4))
        }
        val label = text(context, element.label, com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            if (missing) {
                addView(text(context, context.getString(R.string.hidden_not_found), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true))
            }
        }
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 16) })
        row.addView(button(context, R.string.hidden_show_again, androidx.appcompat.R.attr.borderlessButtonStyle) { onShowAgain(row) }.apply {
            contentDescription = context.getString(R.string.hidden_show_again_named, element.label)
        })
        return row
    }

    private fun text(context: Context, value: String, appearance: Int, secondary: Boolean = false) = TextView(context).apply {
        text = value
        setTextAppearance(TypedValue().also { context.theme.resolveAttribute(appearance, it, true) }.resourceId)
        if (secondary) setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
    }

    private fun button(context: Context, label: Int, style: Int, onClick: () -> Unit) =
        MaterialButton(context, null, style).apply {
            setText(label)
            minHeight = dp(context, 48)
            setOnClickListener { onClick() }
        }

    private fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
