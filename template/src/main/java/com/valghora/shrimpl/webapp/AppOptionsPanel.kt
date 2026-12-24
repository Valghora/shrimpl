package com.valghora.shrimpl.webapp

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.transition.platform.MaterialSharedAxis
import com.valghora.shrimpl.core.OptionsLayout
import com.valghora.shrimpl.webapp.OptionRows.dp

/** A category of App options (T5.8): its [title], decorative [icon] and [summary], and its settings. */
class OptionCategory(val title: String, @DrawableRes val icon: Int, val summary: String, val options: List<PanelOption>)

/**
 * App options (docs/TEMPLATE_SPEC.md T5.8): the app's own settings in two levels, the categories and the
 * settings of one, which apply at once. The window's size picks the layout ([OptionsLayout]): filling a
 * phone's window, a popup of one level at a time, or a larger popup with the two side by side. Resizing
 * the window changes the layout in place ([onConfigurationChanged]) and keeps the category on screen. The
 * sizes and their reasons are in docs/WINDOW_SIZES.md.
 *
 * It takes the device's light or dark theme, not the app's Dark mode (T6.21), which is the site's.
 * [categories] is read again for every page, so a page shows the options as they are; [onDismiss] runs
 * once App options has closed, however it closed.
 */
class AppOptionsPanel(
    private val activity: Activity,
    private val categories: () -> List<OptionCategory>,
    private val onDismiss: (AppOptionsPanel) -> Unit,
) {
    private val dialog = ComponentDialog(activity, R.style.ThemeOverlay_Wrapper_Options)

    /** Fills the dialog's window: the space around a popup, a tap on which closes it. */
    private val root = FrameLayout(activity)

    /** The space kept around the card, on top of the window's bars. */
    private var margin = 0

    private var layout = OptionsLayout.FULL_WINDOW
    private var configuration = Configuration()

    /** The category whose settings show; null while only the categories do. */
    private var open: Int? = null

    /** The categories' rows while they show, in order. */
    private var rows = emptyList<OptionRows.CategoryRow>()

    /** With two panes, holds the settings beside the categories. */
    private var settingsPane: ViewGroup? = null

    /** With one level at a time, holds the page showing. */
    private var pageHolder: ViewGroup? = null

    /** Back from a category's settings to the categories; with nothing to go back to, Back closes. */
    private val backToCategories = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showCategories()
    }

    /** Opens App options on its categories, with two panes beside the first one's settings. */
    fun show() {
        // The clicks on the space around the card are a shortcut for X, which screen readers and keyboards have.
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        root.isSoundEffectsEnabled = false
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.captionBar() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left + margin, bars.top + margin, bars.right + margin, bars.bottom + margin)
            WindowInsetsCompat.CONSUMED
        }
        dialog.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.window?.let {
            it.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            WindowCompat.enableEdgeToEdge(it)
        }
        dialog.onBackPressedDispatcher.addCallback(dialog, backToCategories)
        dialog.setOnDismissListener { onDismiss(this) }
        render()
        dialog.show()
    }

    /** Closes App options. */
    fun dismiss() = dialog.dismiss()

    /** Lays App options out again when the window's new size calls for another layout, or its theme changed. */
    fun onConfigurationChanged() {
        val now = activity.resources.configuration
        val restyled = configuration.diff(now) and RESTYLES != 0
        if (restyled || layoutFor(now) != layout) render()
    }

    private fun layoutFor(configuration: Configuration) = OptionsLayout.of(configuration.screenWidthDp, configuration.screenHeightDp)

    // ----- Layouts -----

    /** Builds the whole of App options for the window as it is now. */
    private fun render() {
        configuration = Configuration(activity.resources.configuration)
        layout = layoutFor(configuration)
        val context = themed()
        val full = layout == OptionsLayout.FULL_WINDOW
        margin = if (full) 0 else dp(context, POPUP_MARGIN_DP)
        root.setBackgroundColor(if (full) OptionRows.color(context, SURFACE) else 0)
        if (full) {
            root.setOnClickListener(null)
            root.isClickable = false
        } else {
            root.setOnClickListener { dismiss() }
            root.isFocusable = false
        }
        styleBars(context, full)
        root.removeAllViews()
        settingsPane = null
        pageHolder = null
        when (layout) {
            OptionsLayout.TWO_PANES -> addTwoPanes(context)
            OptionsLayout.ONE_PAGE, OptionsLayout.FULL_WINDOW -> addOnePage(context)
        }
        ViewCompat.requestApplyInsets(root)
    }

    /** The bars' icons: the page's own when it fills the window, else as the app has them behind the popup. */
    private fun styleBars(context: Context, full: Boolean) {
        val window = dialog.window ?: return
        val app = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val light = MaterialColors.isColorLight(OptionRows.color(context, SURFACE))
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = if (full) light else app.isAppearanceLightStatusBars
            isAppearanceLightNavigationBars = if (full) light else app.isAppearanceLightNavigationBars
        }
    }

    /** The categories in one darker card and the open one's settings in another, on the popup's lighter color. */
    private fun addTwoPanes(context: Context) {
        val categories = categories()
        val settings = pane(context)
        val panes = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val border = dp(context, PANE_BORDER_DP)
            setPadding(border, border, border, border)
            val list = pane(context).apply {
                addView(page(context, context.getString(R.string.app_options), categoryGroup(context, categories, chevron = false, CONTAINER) { selectBeside(context, it) }, PANE_PAGE))
            }
            addView(list, LinearLayout.LayoutParams(dp(context, CATEGORIES_WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(settings, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(context, PANE_GAP_DP) })
        }
        settingsPane = settings
        addCard(context, TWO_PANE_WIDTH_DP, TWO_PANE_HEIGHT_DP, panes)
        selectBeside(context, open ?: 0)
    }

    /** With two panes, shows the settings of the category at [index]. The categories' rows stay, so focus does too. */
    private fun selectBeside(context: Context, index: Int) {
        val pane = settingsPane ?: return
        val category = categories()[index]
        open = index
        backToCategories.isEnabled = false
        rows.forEachIndexed { at, row -> row.select(at == index) }
        pane.removeAllViews()
        pane.addView(page(context, category.title, settingsGroup(context, category, CONTAINER), PANE_PAGE, onClose = ::dismiss))
    }

    /** The categories, or the open one's settings, as the only page. */
    private fun addOnePage(context: Context) {
        val page = onePage(context)
        pageHolder = if (layout == OptionsLayout.FULL_WINDOW) {
            CappedLayout(context, dp(context, PAGE_MAX_WIDTH_DP + 2 * FULL_PAGE.side), Int.MAX_VALUE).also {
                it.addView(page)
                root.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
            }
        } else {
            addCard(context, ONE_PAGE_WIDTH_DP, ONE_PAGE_HEIGHT_DP, page)
        }
    }

    private fun onePage(context: Context): View {
        val categories = categories()
        val category = open?.let(categories::getOrNull)
        backToCategories.isEnabled = category != null
        val full = layout == OptionsLayout.FULL_WINDOW
        val style = if (full) FULL_PAGE else POPUP_PAGE
        val items = if (full) CONTAINER else CONTAINER_HIGH
        // Filling the window, the back arrow also closes, as on Shrimpl's settings pages, so there is no X.
        val close = if (full) null else ::dismiss
        return if (category == null) {
            val list = categoryGroup(context, categories, chevron = true, items) { turnPage(forward = true) { open = it } }
            page(context, context.getString(R.string.app_options), list, style, onBack = if (full) ::dismiss else null, onClose = close)
        } else {
            page(context, category.title, settingsGroup(context, category, items), style, onBack = ::showCategories, onClose = close)
        }
    }

    /** Returns from a category's settings to the categories, with keyboard focus on the one it came from. */
    private fun showCategories() {
        val from = open
        turnPage(forward = false) { open = null }
        if (from != null && !root.isInTouchMode) rows.getOrNull(from)?.view?.requestFocus()
    }

    /** Slides to the page [change] leads to, in Material's forward or backward motion, as Shrimpl's pages do. */
    private fun turnPage(forward: Boolean, change: () -> Unit) {
        val holder = pageHolder ?: return
        change()
        TransitionManager.beginDelayedTransition(holder, MaterialSharedAxis(MaterialSharedAxis.X, forward))
        holder.removeAllViews()
        holder.addView(onePage(themed()))
        // The control that had keyboard focus is gone; without this, focus would leave the page.
        if (!root.isInTouchMode) holder.requestFocus()
    }

    // ----- Parts -----

    /** Themed anew each time: a theme copied from the activity earlier keeps the light or dark colors it had. */
    private fun themed(): Context = ContextThemeWrapper(activity, R.style.ThemeOverlay_Wrapper_Options)

    /** Adds the popup's card, at most [widthDp] by [heightDp], in the middle of the window. */
    private fun addCard(context: Context, widthDp: Int, heightDp: Int, content: View): ViewGroup =
        CappedLayout(context, dp(context, widthDp), dp(context, heightDp)).also {
            it.background = rounded(context, CARD_RADIUS_DP, CONTAINER)
            it.clipToOutline = true
            // Takes the clicks its contents don't, which would otherwise reach the space around it and close it.
            it.isClickable = true
            it.isFocusable = false
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            it.addView(content)
            root.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        }

    /** One of the two panes: a darker card on the popup, as Shrimpl's panes are (docs/SHRIMPL_SPEC.md R1.1). */
    private fun pane(context: Context) = FrameLayout(context).apply {
        background = rounded(context, PANE_RADIUS_DP, SURFACE)
        clipToOutline = true
    }

    private fun rounded(context: Context, radiusDp: Int, @AttrRes color: Int) =
        MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, radiusDp).toFloat()).build()).apply {
            fillColor = ColorStateList.valueOf(OptionRows.color(context, color))
        }

    /** The categories as one group of rows; [onOpen] gets the index of the one selected. */
    private fun categoryGroup(
        context: Context,
        categories: List<OptionCategory>,
        chevron: Boolean,
        @AttrRes itemColor: Int,
        onOpen: (Int) -> Unit,
    ): View {
        rows = categories.mapIndexed { index, category -> OptionRows.categoryRow(context, category, chevron, itemColor) { onOpen(index) } }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            rows.forEach { addView(it.view) }
            OptionRows.shapeItems(this, itemColor)
            rows.forEach { it.select(false) }
        }
    }

    /** [category]'s settings as one group of rows. Its summary beside them follows a hidden element shown again. */
    private fun settingsGroup(context: Context, category: OptionCategory, @AttrRes itemColor: Int): View =
        OptionRows.group(context, category.options, itemColor) {
            val index = open
            if (index != null && settingsPane != null) rows.getOrNull(index)?.summarize(categories()[index].summary)
        }

    /** A page: [title] as a heading, after a back arrow and before an X where it has them, over [content], which scrolls. */
    private fun page(
        context: Context,
        title: String,
        content: View,
        style: PageStyle,
        onBack: (() -> Unit)? = null,
        onClose: (() -> Unit)? = null,
    ): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // Heard as the page opens.
        ViewCompat.setAccessibilityPaneTitle(this, title)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, style.barHeight)
            updatePadding(left = dp(context, style.buttonEdge), right = dp(context, style.buttonEdge), top = dp(context, style.barTop))
            onBack?.let { back ->
                addView(OptionRows.iconButton(context, R.drawable.ic_arrow_back, R.string.action_back).apply { setOnClickListener { back() } })
            }
            addView(
                OptionRows.text(context, title, style.titleAppearance).apply { ViewCompat.setAccessibilityHeading(this, true) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(context, if (onBack == null) style.titleStart - style.buttonEdge else style.titleGap)
                },
            )
            onClose?.let { close ->
                addView(OptionRows.iconButton(context, R.drawable.ic_close, R.string.action_close).apply { setOnClickListener { close() } })
            }
        })
        addView(
            NestedScrollView(context).apply {
                isFillViewport = true
                addView(FrameLayout(context).apply {
                    val side = dp(context, style.side)
                    setPadding(side, dp(context, style.contentTop), side, side)
                    addView(content)
                })
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
    }

    /** A page's measures in dp: its bar, where the title starts without a back arrow and [titleGap] after one, and its margins. */
    private class PageStyle(
        @AttrRes val titleAppearance: Int,
        val barHeight: Int,
        val barTop: Int,
        val buttonEdge: Int,
        val titleStart: Int,
        val titleGap: Int,
        val side: Int,
        val contentTop: Int,
    )

    /** As large as its parent allows, up to [maxWidth] by [maxHeight] pixels. */
    private class CappedLayout(context: Context, private val maxWidth: Int, private val maxHeight: Int) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
            super.onMeasure(cap(widthMeasureSpec, maxWidth), cap(heightMeasureSpec, maxHeight))

        private fun cap(spec: Int, max: Int) = MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(spec), max), MeasureSpec.EXACTLY)
    }

    private companion object {
        /** The least space between a popup and the window's edges and bars. */
        const val POPUP_MARGIN_DP = 56

        /** The popup of one page, the same on every page so it never jumps. */
        const val ONE_PAGE_WIDTH_DP = 720
        const val ONE_PAGE_HEIGHT_DP = 480

        /** The popup of two panes, its border and divider, and the categories' width in it. */
        const val TWO_PANE_WIDTH_DP = 1040
        const val TWO_PANE_HEIGHT_DP = 720
        const val PANE_BORDER_DP = 16
        const val PANE_GAP_DP = 24
        const val CATEGORIES_WIDTH_DP = 328

        /** The page's widest filling the window, as Shrimpl's settings with one pane (docs/SHRIMPL_SPEC.md R3.5). */
        const val PAGE_MAX_WIDTH_DP = 924

        const val CARD_RADIUS_DP = 28
        const val PANE_RADIUS_DP = 16

        val SURFACE = com.google.android.material.R.attr.colorSurface
        val CONTAINER = com.google.android.material.R.attr.colorSurfaceContainer
        val CONTAINER_HIGH = com.google.android.material.R.attr.colorSurfaceContainerHigh

        val HEADLINE_SMALL = com.google.android.material.R.attr.textAppearanceHeadlineSmall
        val HEADLINE_LARGE = com.google.android.material.R.attr.textAppearanceHeadlineLarge

        val FULL_PAGE = PageStyle(HEADLINE_LARGE, barHeight = 64, barTop = 0, buttonEdge = 4, titleStart = 16, titleGap = 8, side = 16, contentTop = 12)
        val POPUP_PAGE = PageStyle(HEADLINE_SMALL, barHeight = 80, barTop = 8, buttonEdge = 16, titleStart = 28, titleGap = 4, side = 24, contentTop = 8)
        val PANE_PAGE = PageStyle(HEADLINE_SMALL, barHeight = 72, barTop = 4, buttonEdge = 8, titleStart = 20, titleGap = 4, side = 16, contentTop = 0)

        /** The configuration changes that restyle App options; a new size alone only moves it. */
        const val RESTYLES = ActivityInfo.CONFIG_UI_MODE or ActivityInfo.CONFIG_DENSITY or ActivityInfo.CONFIG_FONT_SCALE or
            ActivityInfo.CONFIG_LAYOUT_DIRECTION or ActivityInfo.CONFIG_LOCALE
    }
}
