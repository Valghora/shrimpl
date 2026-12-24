package com.valghora.shrimpl.webapp

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.transition.platform.MaterialSharedAxis
import com.valghora.shrimpl.core.OptionsLayout
import com.valghora.shrimpl.webapp.OptionRows.dp
import kotlin.math.roundToInt

/**
 * A category of App options (T5.8): its [title], decorative [icon] and [summary], and its settings.
 * [waiting]: a change in it waits for a rebuild (T5.13). [needsShrimpl]: some of its settings can't be
 * changed, as Shrimpl isn't installed.
 */
class OptionCategory(
    val title: String,
    @DrawableRes val icon: Int,
    val summary: String,
    val options: List<PanelOption>,
    val waiting: Boolean = false,
    val needsShrimpl: Boolean = false,
) {
    /** Whether it has a setting that needs a rebuild, so its page says what the rings mean. */
    val marked: Boolean get() = options.any { it is LabeledOption && it.label.mark != RebuildMark.NONE }
}

/** The app's side of App options: the settings as they are, and the changes waiting for a rebuild (T5.13). */
interface OptionsSource {
    /** Read again after every change and for every page, so what shows is what is set. */
    fun categories(): List<OptionCategory>

    /** How many changes wait for a rebuild that can be asked for now. */
    val waiting: Int

    /** Forgets every waiting change. */
    fun discard()

    /** Opens Shrimpl's rebuild page with the waiting changes. */
    fun rebuild()
}

/**
 * App options (docs/TEMPLATE_SPEC.md T5.8): the app's own settings in two levels, the categories and the
 * settings of one, which apply at once or wait for a rebuild (T5.13). The window's size picks the layout
 * ([OptionsLayout]): filling a phone's window, a popup of one level at a time, or a larger popup with the
 * two side by side. Resizing the window changes the layout in place ([onConfigurationChanged]) and keeps
 * the category on screen. The sizes and their reasons are in docs/WINDOW_SIZES.md.
 *
 * It takes the device's light or dark theme, not the app's Dark mode (T6.21), which is the site's.
 * [onDismiss] runs once App options has closed, however it closed.
 */
class AppOptionsPanel(
    private val activity: Activity,
    private val source: OptionsSource,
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

    /** The settings showing, if any. */
    private var settings: OptionRows.Group? = null

    /** Says that Shrimpl isn't installed, at the bottom of the settings showing. */
    private var notice: View? = null

    /** The legend over the settings showing, if they need one. */
    private var legend: Legend? = null

    /** Discard and Rebuild on the pages showing, or along the bottom of the window. */
    private var queueButtons = emptyList<QueueButtons>()

    /** Filling the window: [notice], over the bottom of the page with the queue's buttons. */
    private var floatingNotice: View? = null

    /** Filling the window: the window's color, with the top bar's behind the status bar and the bar. */
    private val fullBackground = BarsBackground()

    /** Filling the window: the page's top bar, padded for the bars above it, [topInset]. */
    private var topBar: View? = null
    private var topInset = 0

    /** The dialog editing a setting, which stays through a resize and goes with App options. */
    private var editor: Dialog? = null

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
            // Filling the window, the top bar's color runs up behind the status bar, so the bar takes that padding.
            topInset = if (layout == OptionsLayout.FULL_WINDOW) bars.top else 0
            view.setPadding(bars.left + margin, bars.top - topInset + margin, bars.right + margin, bars.bottom + margin)
            topBar?.updatePadding(top = topInset)
            WindowInsetsCompat.CONSUMED
        }
        dialog.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.window?.let {
            it.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            WindowCompat.enableEdgeToEdge(it)
        }
        dialog.onBackPressedDispatcher.addCallback(dialog, backToCategories)
        dialog.setOnDismissListener {
            editor?.dismiss()
            onDismiss(this)
        }
        render()
        dialog.show()
    }

    /** Closes App options. */
    fun dismiss() = dialog.dismiss()

    /** Shows the settings as they are now, after a change here, in Shrimpl, or of Shrimpl itself. The rows stay, so focus and the scroll do. */
    fun refresh() {
        val categories = source.categories()
        rows.zip(categories).forEach { (row, category) -> row.show(category) }
        settings?.refresh?.invoke()
        legend?.show(waiting = source.waiting > 0)
        queueButtons.forEach { it.show(source.waiting) }
        notice?.isVisible = open?.let { categories[it].needsShrimpl } == true
    }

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
        fullBackground.bottom = OptionRows.color(context, SURFACE)
        fullBackground.top = fullBackground.bottom
        root.background = if (full) fullBackground else null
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
        topBar = null
        fullContent = null
        floatingNotice = null
        queueButtons = emptyList()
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
        val settings = pane(context)
        val panes = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val border = dp(context, PANE_BORDER_DP)
            setPadding(border, border, border, border)
            val list = pane(context).apply {
                addView(page(context, context.getString(R.string.app_options), categoryGroup(context, chevron = false, CONTAINER) { selectBeside(context, it) }, PANE_PAGE))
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
        open = index
        backToCategories.isEnabled = false
        rows.forEachIndexed { at, row -> row.select(at == index) }
        pane.removeAllViews()
        pane.addView(settingsPage(context, index, CONTAINER, PANE_PAGE, onBack = null, onClose = ::dismiss))
    }

    /**
     * The categories, or the open one's settings, as the only page. Filling the window, every page fades
     * out at its bottom, where the notice and Discard and Rebuild float once there is reason to (T5.13).
     */
    private fun addOnePage(context: Context) {
        if (layout != OptionsLayout.FULL_WINDOW) {
            pageHolder = addCard(context, ONE_PAGE_WIDTH_DP, ONE_PAGE_HEIGHT_DP, onePage(context))
            return
        }
        val shrimplNotice = shrimplNotice(context).also { it.isVisible = false }
        floatingNotice = shrimplNotice
        val holder = FrameLayout(context).apply { addView(onePage(context)) }
        val buttons = QueueButtons(context, floating = true)
        val floating = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val side = dp(context, FULL_PAGE.side)
            setPadding(side, dp(context, FADE_DP), side, side)
            background = Fade(OptionRows.color(context, SURFACE), dp(context, FADE_DP) + side)
            // The gap between the notice and the buttons, should both show.
            dividerDrawable = GradientDrawable().apply { setSize(0, dp(context, 12)) }
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            addView(shrimplNotice, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(buttons.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val frame = FadingPage(context, floating)
        frame.addView(holder)
        frame.addView(floating, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        queueButtons = listOf(buttons)
        root.addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        pageHolder = holder
    }

    private fun onePage(context: Context): View {
        val index = open
        backToCategories.isEnabled = index != null
        val full = layout == OptionsLayout.FULL_WINDOW
        val style = if (full) FULL_PAGE else POPUP_PAGE
        val items = if (full) CONTAINER else CONTAINER_HIGH
        // Filling the window, the back arrow also closes, as on Shrimpl's settings pages, so there is no X.
        val close = if (full) null else ::dismiss
        if (index != null) return settingsPage(context, index, items, style, onBack = ::showCategories, onClose = close)
        settings = null
        legend = null
        notice = null
        floatingNotice?.isVisible = false
        val list = categoryGroup(context, chevron = true, items) { turnPage(forward = true) { open = it } }
        return page(context, context.getString(R.string.app_options), list, style, onBack = if (full) ::dismiss else null, onClose = close)
    }

    /**
     * The page of the category at [index]: what its rings mean when it has any (T5.13), its settings, and
     * along its bottom, or floating over it when it fills the window, while Shrimpl isn't installed, that
     * some of them need it.
     */
    private fun settingsPage(context: Context, index: Int, @AttrRes items: Int, style: PageStyle, onBack: (() -> Unit)?, onClose: (() -> Unit)?): View {
        val category = source.categories()[index]
        val group = OptionRows.group(context, { source.categories()[index].options }, items, ::refresh) { editor = it }
        settings = group
        legend = if (category.marked) Legend(context).also { it.show(waiting = source.waiting > 0) } else null
        val content = legend?.let { legend ->
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(legend)
                addView(group.view)
            }
        } ?: group.view
        val shown = (floatingNotice ?: shrimplNotice(context)).also { it.isVisible = category.needsShrimpl }
        notice = shown
        return page(context, category.title, content, style, onBack, onClose, bottom = shown.takeIf { floatingNotice == null }, contentTop = if (category.marked) 0 else style.contentTop)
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
    private fun categoryGroup(context: Context, chevron: Boolean, @AttrRes itemColor: Int, onOpen: (Int) -> Unit): View {
        rows = source.categories().mapIndexed { index, category -> OptionRows.categoryRow(context, category, chevron, itemColor) { onOpen(index) } }
        return OptionRows.ItemGroup(context).apply {
            rows.forEach { addView(it.view) }
            OptionRows.shapeItems(this, itemColor)
            rows.forEach { it.select(false) }
        }
    }

    /**
     * A page: [title] as a heading, after a back arrow and before Discard, Rebuild and an X where it has
     * them, over [content], which scrolls, and [bottom] under it. Filling the window, the title shrinks as
     * the page scrolls ([CollapsingTitle]).
     */
    private fun page(
        context: Context,
        title: String,
        content: View,
        style: PageStyle,
        onBack: (() -> Unit)? = null,
        onClose: (() -> Unit)? = null,
        bottom: View? = null,
        contentTop: Int = style.contentTop,
    ): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // Heard as the page opens.
        ViewCompat.setAccessibilityPaneTitle(this, title)
        val full = style === FULL_PAGE
        val words = OptionRows.text(context, title, style.titleAppearance).apply {
            ViewCompat.setAccessibilityHeading(this, true)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, style.barHeight)
            updatePadding(left = dp(context, style.buttonEdge), right = dp(context, style.buttonEdge), top = dp(context, style.barTop))
            onBack?.let { back ->
                addView(OptionRows.iconButton(context, R.drawable.ic_arrow_back, R.string.action_back).apply { setOnClickListener { back() } })
            }
            addView(
                words,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(context, if (onBack == null) style.titleStart - style.buttonEdge else style.titleGap)
                },
            )
            onClose?.let { close ->
                val buttons = QueueButtons(context, floating = false)
                queueButtons = listOf(buttons)
                addView(buttons.view)
                addView(OptionRows.iconButton(context, R.drawable.ic_close, R.string.action_close).apply { setOnClickListener { close() } })
            }
        }
        // The bar's padding for the status bar comes on top of its own height.
        val barFrame = FrameLayout(context).apply { addView(bar) }
        addView(barFrame)
        val holder = FrameLayout(context).apply {
            val side = dp(context, style.side)
            setPadding(side, dp(context, contentTop), side, side)
            addView(content)
        }
        val scroll = PageScroll(context, clear = { if (full) holder.paddingBottom else 0 }).apply {
            isFillViewport = true
            addView(holder)
        }
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        bottom?.let {
            addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                val side = dp(context, style.side)
                setMargins(side, dp(context, 12), side, side)
            })
        }
        if (full) {
            topBar = barFrame
            fullContent = holder
            barFrame.updatePadding(top = topInset)
            barFrame.addOnLayoutChangeListener { _, _, top, _, bottomEdge, _, _, _, _ ->
                fullBackground.topHeight = bottomEdge - top
                fullBackground.invalidateSelf()
            }
            val collapsing = CollapsingTitle(context, words)
            scroll.setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, y, _, _ -> collapsing.scrolledTo(y) })
        }
    }

    /** Filling the window: what scrolls, which [FadingPage] pads to clear the fade and what floats in it. */
    private var fullContent: View? = null

    /**
     * Filling the window: shrinks [title] from the large size to the usual bar size as the page scrolls,
     * while the bar goes from the page's color to the container color, as Shrimpl's title bar
     * (docs/SHRIMPL_SPEC.md R3.5). The bar keeps its height, so the back arrow stays where it is.
     */
    private inner class CollapsingTitle(private val context: Context, private val title: TextView) {
        private val large = OptionRows.text(context, "", HEADLINE_LARGE)
        private val small = OptionRows.text(context, "", TITLE_LARGE)
        private val surface = OptionRows.color(context, SURFACE)
        private val container = OptionRows.color(context, CONTAINER)
        private var collapsed = -1f

        init {
            scrolledTo(0)
        }

        /** The page is scrolled [y] pixels down; past [COLLAPSE_DISTANCE_DP] nothing changes any more. */
        fun scrolledTo(y: Int) {
            val amount = (y / dp(context, COLLAPSE_DISTANCE_DP).toFloat()).coerceIn(0f, 1f)
            if (amount == collapsed) return
            collapsed = amount
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, between(large.textSize, small.textSize))
            title.setLineHeight(between(large.lineHeight.toFloat(), small.lineHeight.toFloat()).roundToInt())
            fullBackground.top = ColorUtils.blendARGB(surface, container, amount)
            fullBackground.invalidateSelf()
        }

        private fun between(from: Float, to: Float) = from + (to - from) * collapsed
    }

    // ----- The changes waiting for a rebuild (T5.13) -----

    /** What the ring after a setting's title means, and the dot while any change waits, one under the other when they don't fit on a line. */
    private class Legend(context: Context) : LinearLayout(context) {
        private val waiting = entry(context, RebuildMark.WAITING, R.string.rebuild_waiting)

        init {
            setPadding(dp(context, 20), 0, dp(context, 20), dp(context, 12))
            addView(entry(context, RebuildMark.REQUIRED, R.string.rebuild_required))
            addView(waiting)
        }

        fun show(waiting: Boolean) {
            this.waiting.isVisible = waiting
        }

        private fun entry(context: Context, mark: RebuildMark, @StringRes words: Int) = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply { setImageDrawable(OptionRows.mark(context, mark)) }, LayoutParams(dp(context, 10), dp(context, 10)).apply { marginEnd = dp(context, 8) })
            addView(OptionRows.text(context, context.getString(words), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true))
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val entries = children.filter { it.isVisible }.toList()
            entries.forEach { it.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED) }
            val gap = dp(context, 20)
            val room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            val fits = entries.sumOf { it.measuredWidth } + gap * (entries.size - 1) <= room
            orientation = if (fits) HORIZONTAL else VERTICAL
            (waiting.layoutParams as LayoutParams).apply {
                marginStart = if (fits) gap else 0
                resolveLayoutDirection(layoutDirection)
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    /**
     * Discard, a text button, and Rebuild with the number of waiting changes, a filled one, shown while
     * any wait: in a page's bar before its X, or [floating] over the bottom of the window.
     */
    private inner class QueueButtons(context: Context, private val floating: Boolean) {
        private val rebuild = MaterialButton(context).apply { setOnClickListener { source.rebuild() } }

        val view = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            addView(MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(R.string.action_discard)
                setOnClickListener {
                    source.discard()
                    refresh()
                }
            })
            addView(rebuild, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(context, 8)
                marginEnd = if (floating) 0 else dp(context, 4)
            })
        }

        init {
            show(source.waiting)
        }

        fun show(waiting: Int) {
            view.isVisible = waiting > 0
            rebuild.text = view.context.getString(R.string.action_rebuild_count, waiting)
        }
    }

    /** [color] from clear at the top to solid [height] pixels down, and solid below. */
    private class Fade(private val color: Int, private val height: Int) : Drawable() {
        private val paint = Paint()

        override fun onBoundsChange(bounds: Rect) {
            val clear = ColorUtils.setAlphaComponent(color, 0)
            val top = bounds.top.toFloat()
            paint.shader = LinearGradient(0f, top, 0f, top + height, intArrayOf(clear, ColorUtils.setAlphaComponent(color, 240), color), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        }

        override fun draw(canvas: Canvas) = canvas.drawRect(bounds, paint)

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Drawable")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Shrimpl's info notice (docs/SHRIMPL_SPEC.md R3.3), without a button: the settings above it need Shrimpl. */
    private fun shrimplNotice(context: Context): View = LinearLayout(context).apply {
        val content = OptionRows.color(context, com.google.android.material.R.attr.colorOnSecondaryContainer)
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
        background = rounded(context, CARD_RADIUS_DP, com.google.android.material.R.attr.colorSecondaryContainer)
        addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_info)
                imageTintList = ColorStateList.valueOf(content)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)).apply {
                topMargin = dp(context, 2)
                marginEnd = dp(context, 12)
            },
        )
        addView(
            OptionRows.text(context, context.getString(R.string.rebuild_needs_shrimpl), com.google.android.material.R.attr.textAppearanceBodyMedium).apply { setTextColor(content) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { topMargin = dp(context, 3) },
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

    /**
     * The page filling the window, with [floating] over its bottom. What scrolls gets as much room at its
     * end as [floating] is tall at this width and text size, so its last setting scrolls clear of the fade.
     */
    private inner class FadingPage(context: Context, private val floating: View) :
        CappedLayout(context, dp(context, PAGE_MAX_WIDTH_DP + 2 * FULL_PAGE.side), Int.MAX_VALUE) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = capped(widthMeasureSpec, maxWidth)
            floating.measure(width, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            fullContent?.updatePadding(bottom = floating.measuredHeight)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    /** Scrolls what gets keyboard focus clear of the last [clear] pixels, where the fade and what floats in it are over the page. */
    private class PageScroll(context: Context, private val clear: () -> Int) : NestedScrollView(context) {
        override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int =
            super.computeScrollDeltaToGetChildRectOnScreen(Rect(rect).apply { bottom += clear() })
    }

    /** As large as its parent allows, up to [maxWidth] by [maxHeight] pixels. */
    private open class CappedLayout(context: Context, protected val maxWidth: Int, private val maxHeight: Int) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
            super.onMeasure(capped(widthMeasureSpec, maxWidth), capped(heightMeasureSpec, maxHeight))

        protected fun capped(spec: Int, max: Int) = MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(spec), max), MeasureSpec.EXACTLY)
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

        /** How far a page scrolls before its title is fully collapsed, as Shrimpl's. */
        const val COLLAPSE_DISTANCE_DP = 56

        /** The fade over the bottom of a page that fills the window, above what floats there. */
        const val FADE_DP = 56

        const val CARD_RADIUS_DP = 28
        const val PANE_RADIUS_DP = 16

        val SURFACE = com.google.android.material.R.attr.colorSurface
        val CONTAINER = com.google.android.material.R.attr.colorSurfaceContainer
        val CONTAINER_HIGH = com.google.android.material.R.attr.colorSurfaceContainerHigh

        val HEADLINE_SMALL = com.google.android.material.R.attr.textAppearanceHeadlineSmall
        val TITLE_LARGE = com.google.android.material.R.attr.textAppearanceTitleLarge
        val HEADLINE_LARGE = com.google.android.material.R.attr.textAppearanceHeadlineLarge

        val FULL_PAGE = PageStyle(HEADLINE_LARGE, barHeight = 64, barTop = 0, buttonEdge = 4, titleStart = 16, titleGap = 8, side = 16, contentTop = 12)
        val POPUP_PAGE = PageStyle(HEADLINE_SMALL, barHeight = 80, barTop = 8, buttonEdge = 16, titleStart = 28, titleGap = 4, side = 24, contentTop = 8)
        val PANE_PAGE = PageStyle(HEADLINE_SMALL, barHeight = 72, barTop = 4, buttonEdge = 8, titleStart = 20, titleGap = 4, side = 16, contentTop = 0)

        /** The configuration changes that restyle App options; a new size alone only moves it. */
        const val RESTYLES = ActivityInfo.CONFIG_UI_MODE or ActivityInfo.CONFIG_DENSITY or ActivityInfo.CONFIG_FONT_SCALE or
            ActivityInfo.CONFIG_LAYOUT_DIRECTION or ActivityInfo.CONFIG_LOCALE
    }
}
