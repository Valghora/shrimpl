package com.valghora.shrimpl.webapp

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.ViewCompat
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import com.valghora.shrimpl.core.OptionsLayout
import com.valghora.shrimpl.webapp.OptionRows.dp

/**
 * App options (docs/TEMPLATE_SPEC.md T5.8) over the page, and the hidden elements (T5.11) in its place once their row is
 * selected: a bottom sheet, or a dialog in a wide window ([OptionsLayout]), with the title above and Done under what
 * scrolls. [onDismiss] runs once it closed, not as one takes the other's place.
 */
class AppOptionsPanel(private val activity: Context, private val options: AppOptions, private val onDismiss: (AppOptionsPanel) -> Unit) {
    private enum class Page(@StringRes val title: Int) { OPTIONS(R.string.app_options), HIDDEN_ELEMENTS(R.string.hidden_elements) }

    /** What the views were built for; anything else needs new ones. */
    private data class Form(val layout: OptionsLayout, val night: Int, val density: Int, val fontScale: Float)

    /** The dialog showing [page] in [form]. */
    private class Shown(val page: Page, val form: Form, val dialog: Dialog, val content: Content, val scroll: FadingScroll, val rows: OptionRows.Group)

    private var shown: Shown? = null

    fun show() = open(Page.OPTIONS)

    fun dismiss() {
        shown?.dialog?.dismiss()
    }

    /** Shows the settings as they are now. */
    fun refresh() {
        shown?.rows?.refresh()
    }

    /** Fits the window's new size, or takes the form or the theme it needs now, keeping its place. */
    fun onConfigurationChanged() {
        val now = shown ?: return
        if (now.form == form()) fit(now) else open(now.page, now.scroll.scrollY)
    }

    private fun form() = activity.resources.configuration.run {
        Form(OptionsLayout.of(screenWidthDp, screenHeightDp), uiMode and Configuration.UI_MODE_NIGHT_MASK, densityDpi, fontScale)
    }

    /** Shows [page], scrolled down by [scrolled], in place of the one showing. */
    private fun open(page: Page, scrolled: Int = 0) {
        val before = shown
        val form = form()
        val context = ContextThemeWrapper(activity, R.style.ThemeOverlay_Wrapper_Options)
        val rows = when (page) {
            Page.OPTIONS -> OptionRows.sections(context, ::sections, ::refresh)
            Page.HIDDEN_ELEMENTS -> OptionRows.hiddenElements(context, options::hiddenElements, options::showAgain)
        }
        val sheet = form.layout == OptionsLayout.SHEET
        val scroll = FadingScroll(context).apply { addView(rows.view) }
        rows.view.updatePadding(bottom = dp(context, 16))
        val content = content(context, page, scroll, sheet)
        val dialog = if (sheet) sheet(context, content) else dialog(context, content)
        dialog.setOnDismissListener {
            shown = null
            onDismiss(this)
        }
        // The same page in another form is already there: only a page that is new comes and goes.
        if (before?.page == page) listOf(before.dialog, dialog).forEach { it.window?.setWindowAnimations(0) }
        before?.dialog?.run {
            setOnDismissListener(null)
            dismiss()
        }
        shown = Shown(page, form, dialog, content, scroll, rows)
        dialog.show()
        fit(checkNotNull(shown))
        scroll.post { scroll.scrollTo(0, scrolled) }
    }

    private fun sections() = options.sections(onHiddenElements = { open(Page.HIDDEN_ELEMENTS) }, onAllSettings = {
        dismiss()
        options.openShrimpl()
    })

    /** Limits the height, and gives the dialog its width: left alone Android makes it a share of the window. */
    private fun fit(shown: Shown) {
        val window = activity.resources.configuration
        shown.content.maxHeight = dp(activity, OptionsLayout.maxHeightDp(window.screenHeightDp))
        if (shown.form.layout == OptionsLayout.SHEET) return
        // Material draws the dialog a margin in from each side of its window.
        shown.dialog.window?.setLayout(dp(activity, minOf(DIALOG_WIDTH_DP + 2 * DIALOG_MARGIN_DP, window.screenWidthDp)), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** The title, what [scroll]s and Done, at most [maxHeight] pixels tall together: only the middle one gives way. */
    private class Content(context: Context) : LinearLayout(context) {
        var maxHeight = Int.MAX_VALUE
            set(value) {
                if (field == value) return
                field = value
                requestLayout()
            }

        init {
            orientation = VERTICAL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val room = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) maxHeight else minOf(maxHeight, MeasureSpec.getSize(heightMeasureSpec))
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST))
        }
    }

    private fun content(context: Context, page: Page, scroll: FadingScroll, sheet: Boolean) = Content(context).apply {
        val title = context.getString(page.title)
        ViewCompat.setAccessibilityPaneTitle(this, title)
        if (sheet) {
            addView(BottomSheetDragHandleView(context).apply { updatePadding(top = dp(context, HANDLE_ROOM_DP), bottom = dp(context, HANDLE_ROOM_DP)) }, wide())
        } else {
            updatePadding(top = dp(context, DIALOG_TOP_DP))
        }
        val side = dp(context, SIDE_DP)
        addView(
            OptionRows.text(context, title, if (sheet) com.google.android.material.R.attr.textAppearanceTitleLarge else com.google.android.material.R.attr.textAppearanceHeadlineSmall).apply { ViewCompat.setAccessibilityHeading(this, true) },
            wide().apply { setMargins(dp(context, TITLE_SIDE_DP), 0, dp(context, TITLE_SIDE_DP), 0) },
        )
        scroll.setPadding(side, 0, side, 0)
        addView(scroll, wide(weight = 1f))
        addView(
            MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(R.string.action_done)
                // Material's least width would hold so short a word away from the edge.
                minWidth = 0
                minimumWidth = 0
                setOnClickListener { dismiss() }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
                marginEnd = dp(context, if (sheet) SIDE_DP else TITLE_SIDE_DP)
                bottomMargin = dp(context, if (sheet) SHEET_BOTTOM_DP else DIALOG_BOTTOM_DP)
            },
        )
    }

    private fun wide(weight: Float = 0f) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, weight)

    private fun sheet(context: Context, content: View): Dialog = BottomSheetDialog(context).apply {
        setContentView(content)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        // Material's sheets are a shade lower than Shrimpl's (docs/SHRIMPL_SPEC.md R1.3).
        findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.backgroundTintList = container(context)
    }

    private fun dialog(context: Context, content: View): Dialog = MaterialAlertDialogBuilder(context).setView(content).apply {
        // Material's dialogs have the color of the items, which wouldn't show on it.
        (background as? MaterialShapeDrawable)?.fillColor = container(context)
    }.create()

    private fun container(context: Context) = ColorStateList.valueOf(OptionRows.color(context, com.google.android.material.R.attr.colorSurfaceContainer))

    private companion object {
        /** Material's widest dialog, and the space at its sides in a narrower window. */
        const val DIALOG_WIDTH_DP = 560
        const val DIALOG_MARGIN_DP = 24

        /** Beside the items, and beside the title over them. */
        const val SIDE_DP = 16
        const val TITLE_SIDE_DP = 24

        /** Over and under the sheet's handle. */
        const val HANDLE_ROOM_DP = 22
        const val SHEET_BOTTOM_DP = 16
        const val DIALOG_TOP_DP = 24
        const val DIALOG_BOTTOM_DP = 24
    }
}
