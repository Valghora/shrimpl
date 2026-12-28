package com.valghora.shrimpl.runtime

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
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import com.valghora.shrimpl.core.OptionsLayout
import com.valghora.shrimpl.runtime.OptionRows.dp

/**
 * App options (docs/TEMPLATE_SPEC.md T5.8) over the page, and the hidden elements (T5.11) in its place once their tile is
 * selected: a bottom sheet, or a dialog in a wide window ([OptionsLayout]), with the title above what scrolls. Only the
 * dialog has Done: the sheet has a handle to drag it taller ([TallSheet]) or swipe it down by. [onDismiss] runs once it closed, not as one takes the
 * other's place.
 */
class AppOptionsPanel(private val activity: Context, private val options: AppOptions, private val onDismiss: (AppOptionsPanel) -> Unit) {
    private enum class Page(@StringRes val title: Int) { OPTIONS(R.string.site_app_options), HIDDEN_ELEMENTS(R.string.site_hidden_elements) }

    /** What the views were built for; anything else needs new ones. */
    private data class Form(val layout: OptionsLayout, val short: Boolean, val night: Int, val density: Int, val fontScale: Float)

    /** The dialog showing [page] in [form]. */
    private class Shown(val page: Page, val form: Form, val dialog: Dialog, val content: Content, val scroll: FadingScroll, val body: OptionRows.Group, val allSettings: AllSettings?)

    private var shown: Shown? = null

    /** Whether the sheet was dragged to its full height. Hidden elements take it over, and so does the sheet in another theme. */
    private var tall = false

    fun show() = open(Page.OPTIONS)

    fun dismiss() {
        shown?.dialog?.dismiss()
    }

    /** Shows the settings as they are now. */
    fun refresh() {
        shown?.body?.refresh()
        shown?.allSettings?.show(options.shrimplInstalled)
    }

    /** Fits the window's new size, or takes the form or the theme it needs now, keeping its place. */
    fun onConfigurationChanged() {
        val now = shown ?: return
        if (now.form == form()) fit(now) else open(now.page, now.scroll.scrollY)
    }

    private fun form() = activity.resources.configuration.run {
        Form(OptionsLayout.of(screenWidthDp, screenHeightDp), screenHeightDp < OptionsLayout.DIALOG_MIN_HEIGHT_DP, uiMode and Configuration.UI_MODE_NIGHT_MASK, densityDpi, fontScale)
    }

    /** Shows [page], scrolled down by [scrolled], in place of the one showing. */
    private fun open(page: Page, scrolled: Int = 0) {
        val before = shown
        val form = form()
        val context = themed()
        val body = when (page) {
            Page.OPTIONS -> tiles(context)
            Page.HIDDEN_ELEMENTS -> OptionRows.hiddenElements(context, options::hiddenElements, options::showAgain)
        }
        val sheet = form.layout == OptionsLayout.SHEET
        val scroll = FadingScroll(context).apply { addView(body.view) }
        val allSettings = if (page == Page.OPTIONS) AllSettings(context, ::leaveForShrimpl) else null
        val content = content(context, page.title, scroll, sheet, allSettings)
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
        shown = Shown(page, form, dialog, content, scroll, body, allSettings)
        dialog.show()
        fit(checkNotNull(shown))
        scroll.post { scroll.scrollTo(0, scrolled) }
    }

    private fun leaveForShrimpl() {
        dismiss()
        options.openShrimpl()
    }

    /**
     * Gives the hidden elements the height App options have, so nothing moves as one takes the other's place, and the
     * dialog its width: left alone Android makes it a share of the window. App options are as tall as their tiles, so they
     * scroll only where the window itself is too short.
     */
    private fun fit(shown: Shown) {
        val window = activity.resources.configuration
        val sheet = shown.form.layout == OptionsLayout.SHEET
        shown.content.maxHeight = dp(activity, window.screenHeightDp)
        if (shown.page == Page.HIDDEN_ELEMENTS) {
            val widest = if (sheet) SHEET_WIDTH_DP else DIALOG_WIDTH_DP
            val room = if (sheet) window.screenWidthDp else window.screenWidthDp - 2 * DIALOG_MARGIN_DP
            shown.content.fixedHeight = optionsHeight(sheet, dp(activity, minOf(widest, room)))
        }
        if (sheet) return
        // Material draws the dialog a margin in from each side of its window.
        shown.dialog.window?.setLayout(dp(activity, minOf(DIALOG_WIDTH_DP + 2 * DIALOG_MARGIN_DP, window.screenWidthDp)), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** How tall App options are, [width] pixels wide, where nothing limits them. */
    private fun optionsHeight(sheet: Boolean, width: Int): Int {
        val context = themed()
        val content = content(context, Page.OPTIONS.title, FadingScroll(context).apply { addView(tiles(context).view) }, sheet, AllSettings(context) {})
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        return content.measuredHeight
    }

    private fun themed(): Context = ContextThemeWrapper(activity, R.style.SiteThemeOverlay_Options)

    private fun tiles(context: Context) = OptionTiles.group(context, { options.all(onHiddenElements = { open(Page.HIDDEN_ELEMENTS) }) }, ::refresh)

    /** All settings at the end of the title, and the text under the title that says why it is off. */
    private inner class AllSettings(context: Context, onSelect: () -> Unit) {
        private val name = context.getString(R.string.site_option_all_settings)
        private val needs = context.getString(R.string.site_option_all_settings_needs)
        val button = textButton(context, name, onSelect)
        val reason = OptionRows.text(context, needs, com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true)

        init {
            show(options.shrimplInstalled)
        }

        fun show(shrimplInstalled: Boolean) {
            button.isEnabled = shrimplInstalled
            button.contentDescription = if (shrimplInstalled) name else "$name, $needs"
            reason.isVisible = !shrimplInstalled
        }
    }

    /**
     * The title, what scrolls and any Done, at most [maxHeight] pixels tall together, and exactly [fixedHeight] where that
     * fits: only the middle one gives way. A sheet dragged taller says exactly how tall they are ([TallSheet]).
     */
    private class Content(context: Context) : LinearLayout(context) {
        var maxHeight = Int.MAX_VALUE
            set(value) {
                if (field == value) return
                field = value
                requestLayout()
            }

        var fixedHeight: Int? = null
            set(value) {
                if (field == value) return
                field = value
                requestLayout()
            }

        init {
            orientation = VERTICAL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val room = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) maxHeight else minOf(maxHeight, MeasureSpec.getSize(heightMeasureSpec))
            val fixed = fixedHeight
            super.onMeasure(widthMeasureSpec, if (fixed == null) MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST) else MeasureSpec.makeMeasureSpec(minOf(fixed, room), MeasureSpec.EXACTLY))
        }
    }

    private fun content(context: Context, @StringRes name: Int, scroll: FadingScroll, sheet: Boolean, allSettings: AllSettings?) = Content(context).apply {
        val title = context.getString(name)
        ViewCompat.setAccessibilityPaneTitle(this, title)
        if (sheet) {
            addView(BottomSheetDragHandleView(context).apply { updatePadding(top = dp(context, HANDLE_ROOM_DP), bottom = dp(context, HANDLE_ROOM_DP)) }, wide())
        } else {
            updatePadding(top = dp(context, DIALOG_TOP_DP))
        }
        addView(titleRow(context, title, sheet, allSettings), wide().apply { bottomMargin = dp(context, TITLE_BOTTOM_DP) })
        scroll.setPadding(dp(context, SIDE_DP), 0, dp(context, SIDE_DP), 0)
        scroll.getChildAt(0).updatePadding(bottom = dp(context, SHEET_BOTTOM_DP))
        addView(scroll, wide(weight = 1f))
        if (sheet) return@apply
        addView(
            textButton(context, context.getString(R.string.site_action_done), ::dismiss),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
                marginEnd = dp(context, SIDE_DP)
                bottomMargin = dp(context, DIALOG_BOTTOM_DP)
            },
        )
    }

    private fun titleRow(context: Context, title: String, sheet: Boolean, allSettings: AllSettings?) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        // As tall as with a button at its end, so the title stays where it is from one page to the other.
        minimumHeight = dp(context, TITLE_HEIGHT_DP)
        setPaddingRelative(dp(context, TITLE_SIDE_DP), 0, dp(context, SIDE_DP), 0)
        val appearance = if (sheet) com.google.android.material.R.attr.textAppearanceTitleLarge else com.google.android.material.R.attr.textAppearanceHeadlineSmall
        addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(OptionRows.text(context, title, appearance).apply { ViewCompat.setAccessibilityHeading(this, true) })
                allSettings?.let { addView(it.reason) }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        allSettings?.let { addView(it.button) }
    }

    private fun textButton(context: Context, label: String, onSelect: () -> Unit) = MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
        text = label
        // Material's least width would hold so short a word away from the edge.
        minWidth = 0
        minimumWidth = 0
        setOnClickListener { onSelect() }
    }

    private fun wide(weight: Float = 0f) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, weight)

    private fun sheet(context: Context, content: View): Dialog = BottomSheetDialog(context).apply {
        val sheet = TallSheet(context).apply {
            gap = if (form().short) 0 else dp(context, SHEET_TOP_GAP_DP)
            addView(content)
        }
        setContentView(sheet)
        sheet.attach(behavior, tall) { tall = it }
        // Material's sheets are a shade lower than Shrimpl's (docs/SHRIMPL_SPEC.md R1.3).
        findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.backgroundTintList = container(context)
    }

    private fun dialog(context: Context, content: View): Dialog = MaterialAlertDialogBuilder(context).setView(content).apply {
        // Material's dialogs have the color of the tiles, which wouldn't show on it.
        (background as? MaterialShapeDrawable)?.fillColor = container(context)
        // Material's own 80 would make the tiles scroll in a short window that has room for them.
        setBackgroundInsetTop(dp(context, DIALOG_MARGIN_DP))
        setBackgroundInsetBottom(dp(context, DIALOG_MARGIN_DP))
    }.create()

    private fun container(context: Context) = ColorStateList.valueOf(OptionRows.color(context, com.google.android.material.R.attr.colorSurfaceContainer))

    private companion object {
        /** Material's widest dialog, and the least space around it in a smaller window. */
        const val DIALOG_WIDTH_DP = 560
        const val DIALOG_MARGIN_DP = 24

        /** Material's widest sheet, which its behavior keeps to. */
        const val SHEET_WIDTH_DP = 640

        /** Above a sheet at its full height, below the status or title bar; none in a window too short for a dialog. */
        const val SHEET_TOP_GAP_DP = 24

        /** Beside the tiles, the rows and the buttons, and beside the title over them. */
        const val SIDE_DP = 16
        const val TITLE_SIDE_DP = 24
        const val TITLE_BOTTOM_DP = 12
        const val TITLE_HEIGHT_DP = 48

        /** Over and under the sheet's handle. */
        const val HANDLE_ROOM_DP = 22
        const val SHEET_BOTTOM_DP = 16
        const val DIALOG_TOP_DP = 24
        const val DIALOG_BOTTOM_DP = 24
    }
}
