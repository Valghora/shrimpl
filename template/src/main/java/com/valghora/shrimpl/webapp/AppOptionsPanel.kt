package com.valghora.shrimpl.webapp

import android.animation.ValueAnimator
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
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.BackEventCompat
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.OptionSearch
import com.valghora.shrimpl.core.OptionsLayout
import com.valghora.shrimpl.webapp.OptionRows.dp
import kotlin.math.roundToInt

/**
 * A category of App options (T5.8): its [title], decorative [icon] and settings.
 * [waiting]: a change in it waits for a rebuild (T5.13). [needsShrimpl]: some of its settings can't be
 * changed, as Shrimpl isn't installed.
 */
class OptionCategory(
    val title: String,
    @DrawableRes val icon: Int,
    val options: List<PanelOption>,
    val waiting: Boolean = false,
    val needsShrimpl: Boolean = false,
)

/** The app's side of App options: the settings as they are, and the changes waiting for a rebuild (T5.13). */
interface OptionsSource {
    /** The app's name as it is built; a new one waits for a rebuild like any other change. */
    val appName: String

    /** Read again after every change and for every page, so what shows is what is set. */
    fun categories(): List<OptionCategory>

    /** How many changes wait for a rebuild that can be asked for now. */
    val waiting: Int

    /** Forgets every waiting change, and gives what takes that back. */
    fun discard(): () -> Unit

    /** Opens Shrimpl's rebuild page with the waiting changes. */
    fun rebuild()

    /** What Back up or restore does (T5.14). */
    val backups: BackupActions
}

/**
 * App options (docs/TEMPLATE_SPEC.md T5.8): the app's own settings in two levels, the categories and the
 * settings of one, which apply at once or wait for a rebuild (T5.13). The window's size picks the layout
 * ([OptionsLayout]): filling a phone's window, a popup of one level at a time, or a larger popup with the
 * two side by side. Resizing the window changes the layout in place ([onConfigurationChanged]) and keeps
 * the category on screen. The sizes and their reasons are in docs/WINDOW_SIZES.md. A search over the
 * categories shows the settings it finds, of any category, in their place or beside them.
 *
 * It takes the device's light or dark theme, not the app's Dark mode (T6.21), which is the site's.
 * [onDismiss] runs once App options has closed, however it closed.
 */
class AppOptionsPanel(
    private val activity: Activity,
    private val source: OptionsSource,
    private val onDismiss: (AppOptionsPanel) -> Unit,
) {
    private val dialog = object : ComponentDialog(activity, R.style.ThemeOverlay_Wrapper_Options) {
        /** The shortcuts helper asks the window in front, which has the app's keys while it is open. */
        override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
            super.onProvideKeyboardShortcuts(data, menu, deviceId)
            val search = KeyboardShortcutInfo(activity.getString(R.string.action_search), KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON)
            data += KeyboardShortcutGroup(activity.getString(R.string.app_options), listOf(search))
        }
    }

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

    /** With one level at a time, holds the categories' page and, over it while it is open, a category's. */
    private var pageHolder: ViewGroup? = null

    /** The turn between two pages, while it plays or the back gesture holds it. */
    private var slide: PageSlide? = null

    /** Whether [slide] goes to the categories and is the back gesture's to move, not playing yet. */
    private var returning = false

    /** The settings showing, if any. */
    private var settings: OptionRows.Group? = null

    /** Which settings those are. */
    private var showing = emptyList<Settings>()

    /** What the search field over the categories holds, kept through a resize. */
    private var query = ""
    private val searching get() = query.isNotBlank()

    /** Esc is held down and has cleared the search. */
    private var escEndedSearch = false

    /** That field, while the categories show, and what it finds. */
    private var searchField: OptionSearchField? = null
    private var results: Results? = null

    /** Says that Shrimpl isn't installed, over the bottom of the settings showing, as long as one of them needs it. */
    private val notice = AppMessage(activity.getString(R.string.rebuild_needs_shrimpl), MessageTone.INFO, stays = true) { noticeRead = true }

    /** Dismiss was selected on [notice], which then stays away until App options opens again. */
    private var noticeRead = false

    /** The legend over the settings showing, if they need one. */
    private var legend: Legend? = null

    /** Discard and Rebuild, over the bottom of the settings. */
    private var queueButtons: QueueButtons? = null

    /** Messages (T3.5), over the bottom of the settings; [message] is the one there, for the next layout. */
    private var messages: MessageHost? = null
    private var message: AppMessage? = null

    /** The message there that stays until its button is selected, such as an error; one that goes by itself isn't. */
    val stayingMessage: AppMessage? get() = message?.takeIf { it.stays }

    /** The window's bars and the keyboard; the pages filling the window reach under them. */
    private var bars = Insets.NONE

    /** Whether the on-screen keyboard is open. */
    private var keyboard = false

    /** The settings' pages, with what floats over their bottom. */
    private var floatingPages: FloatingPages? = null

    /** The dialog editing a setting, which stays through a resize and goes with App options. */
    private var editor: Dialog? = null

    /** Back up or restore (T5.14), while it is open. */
    private var backup: BackupWindow? = null

    /** Back from a search or a category's settings to the categories; with nothing to go back to, Back closes. */
    private val backToCategories = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = if (searching) endSearch() else showCategories()

        // Between the pages, the gesture moves them with the finger; ending a search turns no page.
        override fun handleOnBackStarted(backEvent: BackEventCompat) {
            if (!searching && ValueAnimator.areAnimatorsEnabled()) startReturn()
        }

        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
            if (returning) slide?.seek(backEvent.progress)
        }

        override fun handleOnBackCancelled() {
            if (returning) slide?.undo()
            returning = false
        }
    }

    /** Opens App options on its categories, with two panes beside the first one's settings. */
    fun show() {
        // The clicks on the space around the card are a shortcut for X, which screen readers and keyboards have.
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        root.isSoundEffectsEnabled = false
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.captionBar() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            keyboard = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (layout == OptionsLayout.FULL_WINDOW) {
                // The pages pad themselves, so they slide in from the window's edge and color it up to that.
                view.setPadding(0, 0, 0, 0)
                floatingPages?.requestLayout()
            } else {
                view.setPadding(bars.left + margin, bars.top + margin, bars.right + margin, bars.bottom + margin)
            }
            WindowInsetsCompat.CONSUMED
        }
        dialog.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.window?.let {
            it.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            WindowCompat.enableEdgeToEdge(it)
        }
        dialog.onBackPressedDispatcher.addCallback(dialog, backToCategories)
        dialog.setOnKeyListener { _, _, event -> escEndsSearch(event) || goesToSearch(event) }
        dialog.setOnDismissListener {
            editor?.dismiss()
            backup?.dismiss()
            onDismiss(this)
        }
        render()
        dialog.show()
    }

    /** Closes App options. */
    fun dismiss() = dialog.dismiss()

    /** Shows [message] over the bottom of the settings (T3.5). */
    fun tell(message: AppMessage) {
        this.message = message
        messages?.show(message)
    }

    /** Takes [message] away if it still shows here. */
    fun withdraw(message: AppMessage) {
        messages?.withdraw(message)
    }

    /** Opens Back up or restore (T5.14) for the user, who tries again what an error there says failed. */
    private fun openBackup() {
        messages?.clearError()
        askBackup(BackupStep.Start)
    }

    /** Shows Back up or restore (T5.14) at [step], in place of the one that is open. */
    fun askBackup(step: BackupStep) {
        backup?.replace()
        backup = BackupWindow(themed(), source.backups, step) { backup = null }.also { it.open() }
    }

    /**
     * Shows the settings as they are now, after a change here, in Shrimpl, or of Shrimpl itself. The rows stay, so
     * focus and the scroll do.
     */
    fun refresh() {
        val categories = source.categories()
        rows.zip(categories).forEach { (row, category) -> row.show(category) }
        settings?.refresh?.invoke()
        legend?.show(waiting = source.waiting > 0)
        queueButtons?.show(source.waiting)
        showNotice(categories)
    }

    /** Lays App options out again when the window's new size calls for another layout, or its theme changed. */
    fun onConfigurationChanged() {
        val now = activity.resources.configuration
        val restyled = configuration.diff(now) and RESTYLES != 0
        if (restyled || layoutFor(now) != layout) {
            render()
            backup?.let { askBackup(it.current) }
        }
        editor?.let(OptionDialogs::fit)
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
        root.background = if (full) OptionRows.color(context, SURFACE).toDrawable() else null
        if (full) {
            root.setOnClickListener(null)
            root.isClickable = false
        } else {
            root.setOnClickListener { dismiss() }
            root.isFocusable = false
        }
        styleBars(context, full)
        val typing = searchField?.typing == true
        // One level at a time, what the search finds shows in place of a category's settings.
        if (searching && layout != OptionsLayout.TWO_PANES) open = null
        slide?.drop()
        slide = null
        returning = false
        root.removeAllViews()
        searchField = null
        results = null
        settingsPane = null
        pageHolder = null
        floatingPages = null
        when (layout) {
            OptionsLayout.TWO_PANES -> addTwoPanes(context)
            OptionsLayout.ONE_PAGE, OptionsLayout.FULL_WINDOW -> addOnePage(context)
        }
        if (typing) searchField?.resume()
        ViewCompat.requestApplyInsets(root)
    }

    /** The bars' icons: the page's own when it fills the window, else as the app has them behind the popup. */
    private fun styleBars(context: Context, full: Boolean) {
        val window = dialog.window ?: return
        val app = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val light = OptionRows.isLight(context)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = if (full) light else app.isAppearanceLightStatusBars
            isAppearanceLightNavigationBars = if (full) light else app.isAppearanceLightNavigationBars
        }
    }

    /** The categories in one darker card and the open one's settings in another, on the popup's lighter color. */
    private fun addTwoPanes(context: Context) {
        val pages = floatingPages(context, PANE_PAGE)
        val settings = pane(context).apply { addView(pages) }
        val panes = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val border = dp(context, PANE_BORDER_DP)
            setPadding(border, border, border, border)
            val categories = categoryGroup(context, chevron = false, CONTAINER) { index ->
                val turned = !searching && index != open
                open = index
                // Clearing the search shows the open category.
                if (searching) endSearch() else selectBeside(context, index, slides = turned)
            }
            val list = pane(context).apply {
                addView(page(context, source.appName, underSearch(context, CONTAINER, listOf(categories)), PANE_PAGE, onBackUp = ::openBackup, heard = context.getString(R.string.app_options)))
            }
            addView(list, LinearLayout.LayoutParams(dp(context, CATEGORIES_WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(settings, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(context, PANE_GAP_DP) })
        }
        settingsPane = pages.holder
        addCard(context, TWO_PANE_WIDTH_DP, TWO_PANE_HEIGHT_DP, panes)
        // With a keyboard, focus starts on the categories, not in the search field over them.
        rows[open ?: 0].view.isFocusedByDefault = true
        if (searching) showResultsBeside(context) else selectBeside(context, open ?: 0)
    }

    /**
     * With two panes, shows the settings of the category at [index], which slide in from the end of their
     * pane if [slides], as Shrimpl's detail pane's do. The categories' rows stay, so focus does too.
     */
    private fun selectBeside(context: Context, index: Int, slides: Boolean = false) {
        val pane = settingsPane ?: return
        open = index
        backToCategories.isEnabled = false
        rows.forEachIndexed { at, row -> row.select(at == index) }
        endSlide()
        pane.removeAllViews()
        val page = settingsPage(context, index, CONTAINER, PANE_PAGE, onBack = null, onClose = ::dismiss)
        pane.addView(page)
        if (slides) turn(PageSlide(page, under = null, closing = false) {})
    }

    /** With two panes, shows what the search finds, with no category selected. */
    private fun showResultsBeside(context: Context) {
        val pane = settingsPane ?: return
        backToCategories.isEnabled = true
        rows.forEach { it.select(false) }
        val found = Results(context, CONTAINER)
        results = found
        endSlide()
        pane.removeAllViews()
        pane.addView(page(context, context.getString(R.string.search_results), found.view, PANE_PAGE, onClose = ::dismiss))
        found.show()
    }

    /** The categories, or the open one's settings, as the only page, in a popup or filling the window. */
    private fun addOnePage(context: Context) {
        val full = layout == OptionsLayout.FULL_WINDOW
        val pages = floatingPages(context, if (full) FULL_PAGE else POPUP_PAGE)
        pages.holder.addView(categoriesPage(context))
        if (full) {
            root.addView(pages, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            addCard(context, ONE_PAGE_WIDTH_DP, ONE_PAGE_HEIGHT_DP, pages)
        }
        pageHolder = pages.holder
        addOpenCategory(context, pages.holder)
    }

    /**
     * An empty holder for the settings' pages in [style], and over its bottom, on a fade, a message (T3.5) or
     * the notice that settings need Shrimpl, and Discard and Rebuild (T5.13), each while there is reason to.
     */
    private fun floatingPages(context: Context, style: PageStyle): FloatingPages {
        val told = MessageHost(context) { message = it }
        val buttons = QueueButtons(context)
        val floating = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val side = dp(context, style.side)
            setPadding(side, dp(context, FADE_DP), side, dp(context, FLOATING_BOTTOM_DP))
            background = Fade(OptionRows.color(context, if (style === POPUP_PAGE) CONTAINER else SURFACE), dp(context, FADE_DP + FLOATING_BOTTOM_DP))
            clipChildren = false
            clipToPadding = false
            for (part in listOf(told.view, buttons.view)) {
                addView(part, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
            }
        }
        queueButtons = buttons
        messages = told
        val pages = FloatingPages(context, FrameLayout(context), floating, told.view, buttons.view, style)
        floatingPages = pages
        message?.let(told::show)
        return pages
    }

    /** With one level at a time, the page of the category that is open, if any, over the categories'. */
    private fun addOpenCategory(context: Context, holder: ViewGroup) {
        backToCategories.isEnabled = open != null || searching
        val index = open ?: return
        holder.getChildAt(0).isInvisible = true
        holder.addView(categoryPage(context, index))
    }

    /** The settings of the category at [index] as a page of their own. */
    private fun categoryPage(context: Context, index: Int): View {
        val full = layout == OptionsLayout.FULL_WINDOW
        return settingsPage(context, index, if (full) CONTAINER else CONTAINER_HIGH, if (full) FULL_PAGE else POPUP_PAGE, onBack = ::showCategories, onClose = ::dismiss.takeIf { !full })
    }

    /**
     * The categories, or what the search finds, as a page of their own. It stays under the category opened from it,
     * so it keeps its scroll.
     */
    private fun categoriesPage(context: Context): View {
        val full = layout == OptionsLayout.FULL_WINDOW
        val style = if (full) FULL_PAGE else POPUP_PAGE
        val items = if (full) CONTAINER else CONTAINER_HIGH
        val categories = categoryGroup(context, chevron = true, items, ::openCategory)
        val found = Results(context, items, inPlaceOf = categories)
        results = found
        found.show()
        val back = { if (searching) endSearch() else dismiss() }
        return page(
            context,
            source.appName,
            underSearch(context, items, listOf(categories, found.view)),
            style,
            onBack = back.takeIf { full },
            // Filling the window, the back arrow also closes, as on Shrimpl's settings pages, so there is no X.
            onClose = ::dismiss.takeIf { !full },
            onBackUp = ::openBackup,
            heard = context.getString(R.string.app_options),
        )
    }

    /**
     * The page of the category at [index]: what its rings mean when it has any (T5.13), and its settings.
     */
    private fun settingsPage(context: Context, index: Int, @AttrRes items: Int, style: PageStyle, onBack: (() -> Unit)?, onClose: (() -> Unit)?): View {
        val category = source.categories()[index]
        val group = OptionRows.group(context, { source.categories()[index].options }, items, ::refresh) { editor = it }
        settings = group
        showing = listOf(Settings(index, category.options.indices.toList()))
        legend = legendFor(context, category.options)
        val content = legend?.let { legend ->
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(legend)
                addView(group.view)
            }
        } ?: group.view
        showNotice(source.categories())
        return page(context, category.title, content, style, onBack, onClose, contentTop = if (legend != null) 0 else style.contentTop)
    }

    // ----- Turning pages, one level at a time -----

    /** Opens the category at [index] over the categories. */
    private fun openCategory(index: Int) {
        val holder = pageHolder ?: return
        if (open != null) return
        endSlide()
        open = index
        backToCategories.isEnabled = true
        val categories = holder.getChildAt(0)
        val page = categoryPage(themed(), index)
        holder.addView(page)
        turn(PageSlide(page, categories, closing = false) { categories.isInvisible = true })
        // The row that had keyboard focus is going; without this, focus would leave the page.
        if (!root.isInTouchMode) page.requestFocus()
    }

    /** Returns from a category's settings to the categories, with keyboard focus on the one it came from. */
    private fun showCategories() {
        val from = open ?: return
        val turn = slide?.takeIf { returning } ?: startReturn() ?: return
        returning = false
        open = null
        backToCategories.isEnabled = searching
        settings = null
        showing = emptyList()
        legend = null
        refresh()
        if (!root.isInTouchMode) rows.getOrNull(from)?.view?.requestFocus()
        turn.play()
    }

    /** Readies the turn from the open category to the categories, without playing it; null when none is open. */
    private fun startReturn(): PageSlide? {
        val holder = pageHolder ?: return null
        endSlide()
        if (open == null) return null
        val categories = holder.getChildAt(0)
        val page = holder.getChildAt(1)
        categories.isInvisible = false
        returning = true
        return PageSlide(page, categories, closing = true) { stays ->
            if (stays) categories.isInvisible = true else holder.removeView(page)
        }.also { slide = it }
    }

    private fun turn(to: PageSlide) {
        slide = to
        to.play()
    }

    /** Ends a turn still playing, so another can start from pages at rest. */
    private fun endSlide() {
        slide?.finish()
        slide = null
    }

    // ----- Search (T5.8) -----

    /** [parts], one under the other, under the search field in the color [items]. */
    private fun underSearch(context: Context, @AttrRes items: Int, parts: List<View>): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val field = OptionSearchField(context, items, query) { searchFor(context, it) }
        searchField = field
        addView(field.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(context, 16) })
        parts.forEach { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
    }

    /** Shows what [text], just typed, finds; the field stays as it is, so typing goes on. */
    private fun searchFor(context: Context, text: String) {
        val before = searching
        query = text
        when {
            !before && !searching -> return
            layout != OptionsLayout.TWO_PANES -> {
                backToCategories.isEnabled = searching
                results?.show()
            }
            !searching -> selectBeside(context, open ?: 0)
            before -> results?.show()
            else -> showResultsBeside(context)
        }
    }

    /** Esc clears a search first; its release is kept from the dialog too, which would close at it. */
    private fun escEndsSearch(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_ESCAPE) return false
        if (event.action == KeyEvent.ACTION_DOWN && query.isNotEmpty()) {
            escEndedSearch = true
            clearSearch()
        }
        return escEndedSearch.also { if (event.action == KeyEvent.ACTION_UP) escEndedSearch = false }
    }

    /** Ctrl+F goes to the search, from a category's settings back over the categories. A held key does once. */
    private fun goesToSearch(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_F || !event.hasModifiers(KeyEvent.META_CTRL_ON)) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (layout != OptionsLayout.TWO_PANES) showCategories()
            searchField?.resume()
        }
        return true
    }

    /** Ends the search and typing in its field. */
    private fun endSearch() {
        searchField?.leave()
        clearSearch()
    }

    /**
     * Clears the search, which brings back what was there before it. What it found goes away, and keyboard focus in
     * it would go to the window's first control, so the field takes it.
     */
    private fun clearSearch() {
        if ((settingsPane ?: results?.view)?.hasFocus() == true) searchField?.resume()
        searchField?.clear()
    }

    /** Settings of the category at [category], by their places in it, which never change while App options is open. */
    private class Settings(val category: Int, val places: List<Int>) {
        fun of(categories: List<OptionCategory>): List<PanelOption> = places.map(categories[category].options::get)
    }

    /**
     * The settings the search finds, as working rows under their categories' titles, or a line saying
     * there are none. They show instead of [inPlaceOf], if given, while there is a search.
     */
    private inner class Results(private val context: Context, @AttrRes private val items: Int, private val inPlaceOf: View? = null) {
        private val none = OptionRows.note(context, R.string.search_empty).apply {
            // Heard as the last setting found goes.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        private val found = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val view = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(none)
            addView(found, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        /** Searches again. A change to a setting found doesn't, so its row stays even if it says something else now. */
        fun show() {
            val categories = source.categories()
            showing = if (searching) find(categories) else emptyList()
            inPlaceOf?.isVisible = !searching
            view.isVisible = searching
            none.isVisible = searching && showing.isEmpty()
            found.removeAllViews()
            legend = legendFor(context, showing.flatMap { it.of(categories) })?.also(found::addView)
            val groups = showing.map { part ->
                val category = categories[part.category]
                found.addView(OptionRows.sectionTitle(context, category.title, category.icon).apply {
                    // The first is right under the search or the legend, which has a margin of its own.
                    if (part === showing.first()) updatePadding(top = if (legend == null) 0 else dp(context, 8))
                })
                OptionRows.group(context, { part.of(source.categories()) }, items, ::refresh) { editor = it }.also { found.addView(it.view) }
            }
            settings = OptionRows.Group(found) { groups.forEach { it.refresh() } }
            showNotice(categories)
        }

        private fun find(categories: List<OptionCategory>): List<Settings> = categories.mapIndexedNotNull { index, category ->
            val places = category.options.indices.filter { OptionSearch.matches(query, words(category.options[it]) + category.title) }
            Settings(index, places).takeIf { places.isNotEmpty() }
        }

        /** What a setting is found by, besides its category: its title, its description and a menu's values. */
        private fun words(option: PanelOption): List<String> = when (option) {
            is LabeledOption -> listOf(option.label.title, option.label.description) + (option as? OptionMenu)?.labels.orEmpty()
            is OptionHiddenElements -> listOf(context.getString(R.string.hidden_elements)) + option.list.map { it.label }
        }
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

    /**
     * The categories: with a [chevron] one group of rows that open a page, without one cards beside their settings, one of
     * them selected (T5.8). [onOpen] gets the index of the one selected.
     */
    private fun categoryGroup(context: Context, chevron: Boolean, @AttrRes itemColor: Int, onOpen: (Int) -> Unit): View {
        rows = source.categories().mapIndexed { index, category -> OptionRows.categoryRow(context, category, chevron, itemColor) { onOpen(index) } }
        return OptionRows.ItemGroup(context).apply {
            rows.forEach { addView(it.view) }
            OptionRows.shapeItems(this, itemColor, options = !chevron)
            rows.forEach { it.select(false) }
        }
    }

    /**
     * A page: [title] as a heading, after a back arrow and before Back up or restore ([onBackUp]) and an X
     * where it has them, over [content], which scrolls. Filling the window, the title shrinks as the page
     * scrolls ([CollapsingTitle]). Screen readers hear [heard] as the page opens.
     */
    private fun page(
        context: Context,
        title: String,
        content: View,
        style: PageStyle,
        onBack: (() -> Unit)? = null,
        onClose: (() -> Unit)? = null,
        onBackUp: (() -> Unit)? = null,
        contentTop: Int = style.contentTop,
        heard: String = title,
    ): View = PageView(context).apply {
        ViewCompat.setAccessibilityPaneTitle(this, heard)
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
                    // With no button after it, a long title ends where the content does.
                    marginEnd = if (onClose == null && onBackUp == null) dp(context, style.side - style.buttonEdge) else 0
                },
            )
            onBackUp?.let { backUp ->
                addView(OptionRows.iconButton(context, R.drawable.ic_backup, R.string.backup_title).apply { setOnClickListener { backUp() } })
            }
            onClose?.let { close ->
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
        val scroll = PageScroll(context, clear = holder::getPaddingBottom).apply {
            isFillViewport = true
            addView(holder)
        }
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        scrolling = holder
        if (full) {
            barHolder = barFrame
            val colors = BarsBackground()
            colors.bottom = OptionRows.color(context, SURFACE)
            colors.top = colors.bottom
            background = colors
            barFrame.addOnLayoutChangeListener { _, _, top, _, bottomEdge, _, _, _, _ ->
                colors.topHeight = bottomEdge - top
                colors.invalidateSelf()
            }
            val collapsing = CollapsingTitle(context, words, colors)
            scroll.setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, y, _, _ -> collapsing.scrolledTo(y) })
        } else {
            background = OptionRows.color(context, if (style === PANE_PAGE) SURFACE else CONTAINER).toDrawable()
        }
    }

    /** A page: its bar over what scrolls, on a color of its own, as pages slide over each other. */
    private class PageView(context: Context) : LinearLayout(context) {
        /** Filling the window: the bar, which [FloatingPages] pads for the status bar. */
        var barHolder: View? = null

        /** What scrolls, which [FloatingPages] pads to clear the fade and what floats in it. */
        var scrolling: View? = null

        init {
            orientation = VERTICAL
        }
    }

    /**
     * Filling the window: shrinks [title] from the large size to the usual bar size as the page scrolls,
     * while the bar in [colors] goes from the page's color to the container color, as Shrimpl's title bar
     * (docs/SHRIMPL_SPEC.md R3.5). The bar keeps its height, so the back arrow stays where it is.
     */
    private inner class CollapsingTitle(private val context: Context, private val title: TextView, private val colors: BarsBackground) {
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
            colors.top = ColorUtils.blendARGB(surface, container, amount)
            colors.invalidateSelf()
        }

        private fun between(from: Float, to: Float) = from + (to - from) * collapsed
    }

    // ----- The changes waiting for a rebuild (T5.13) -----

    /**
     * The legend for [options], if one needs a rebuild: under the settings' titles in a window it fills, else under
     * the page's.
     */
    private fun legendFor(context: Context, options: List<PanelOption>): Legend? {
        if (options.none { it is LabeledOption && it.label.mark != RebuildMark.NONE }) return null
        return Legend(context, startDp = if (layout == OptionsLayout.FULL_WINDOW) 20 else 4).also { it.show(waiting = source.waiting > 0) }
    }

    /**
     * What the ring after a setting's title means, and the dot while any change waits, one under the other when they
     * don't fit on a line.
     */
    private class Legend(context: Context, startDp: Int) : LinearLayout(context) {
        private val waiting = entry(context, RebuildMark.WAITING, R.string.rebuild_waiting)

        init {
            setPaddingRelative(dp(context, startDp), 0, dp(context, 20), dp(context, 12))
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
     * any wait.
     */
    private inner class QueueButtons(context: Context) {
        private val rebuild = MaterialButton(context).apply {
            setOnClickListener {
                messages?.clearError()
                source.rebuild()
            }
        }

        private val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            addView(MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(R.string.action_discard)
                setOnClickListener {
                    val undo = source.discard()
                    refresh()
                    tell(AppMessage(context.getString(R.string.rebuild_discarded), MessageTone.SUCCESS, R.string.action_undo) {
                        undo()
                        refresh()
                    })
                }
            })
            addView(rebuild, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(context, 8)
            })
        }

        val view = Unfolding(context)

        init {
            if (source.waiting > 0) show(source.waiting)
            view.held.addView(row)
        }

        fun show(waiting: Int) {
            if (waiting == 0) return view.fold()
            rebuild.text = view.context.getString(R.string.action_rebuild_count, waiting)
            view.unfold()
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

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Drawable")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Shows [notice] while a setting [showing] is off because Shrimpl isn't installed, unless it was dismissed. */
    private fun showNotice(categories: List<OptionCategory>) {
        val needed = !noticeRead && showing.any { part ->
            categories[part.category].needsShrimpl && part.of(categories).any { it is LabeledOption && !it.label.enabled }
        }
        messages?.stand(notice.takeIf { needed })
    }

    /**
     * A page's measures in dp: its bar, where the title starts without a back arrow and [titleGap] after one, and its
     * margins.
     */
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
     * The pages in [holder], with [floating] over their bottom, which holds [messages] over [buttons] on its fade. The
     * fade always shows filling the window, where every page fades out, and in a popup as much as something floats there.
     * What scrolls gets as much room at its end as [floating] is tall at this width and text size, so its last setting
     * scrolls clear of it.
     * With the on-screen keyboard open in a low window, such as a phone's on its side, the buttons and the fade go until
     * it closes: they would cover the search that is typed in.
     * Filling the window, each page is as wide as that and pads what it holds: clear of the bars, and in a
     * column of at most [PAGE_MAX_WIDTH_DP].
     */
    private inner class FloatingPages(
        context: Context,
        val holder: FrameLayout,
        private val floating: ViewGroup,
        private val messages: Unfolding,
        private val buttons: Unfolding,
        private val style: PageStyle,
    ) : FrameLayout(context) {
        private val full = style === FULL_PAGE
        private val column = if (full) dp(context, PAGE_MAX_WIDTH_DP + 2 * style.side) else Int.MAX_VALUE
        private val side = dp(context, style.side)

        init {
            clipChildren = false
            addView(holder)
            addView(floating, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val edges = if (full) bars else Insets.NONE
            val room = MeasureSpec.getSize(widthMeasureSpec) - edges.left - edges.right
            val width = minOf(room, column)
            val beside = (room - width) / 2
            // Read by the measuring below; setting the parameters anew would ask for another layout every time.
            (floating.layoutParams as LayoutParams).setMargins(edges.left + beside, 0, edges.right + beside, edges.bottom)
            (buttons.layoutParams as LinearLayout.LayoutParams).topMargin = (dp(context, FLOATING_GAP_DP) * messages.presence * buttons.presence).roundToInt()
            floating.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val typing = keyboard && MeasureSpec.getSize(heightMeasureSpec) - edges.top - edges.bottom < dp(context, FLOATS_FROM_DP)
            buttons.held.isInvisible = typing
            val floats = when {
                typing -> messages.presence
                full -> 1f
                // One that comes as the other goes keeps the fade as it is.
                else -> (messages.presence + buttons.presence).coerceAtMost(1f)
            }
            floating.background.alpha = if (typing) 0 else (floats * 255).roundToInt()
            val end = (side + (floating.measuredHeight - side) * floats).roundToInt()
            for (page in holder.children.filterIsInstance<PageView>()) {
                page.setPadding(edges.left + beside, 0, edges.right + beside, edges.bottom)
                page.barHolder?.updatePadding(top = edges.top)
                page.scrolling?.updatePadding(bottom = end)
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    /**
     * Scrolls what gets keyboard focus clear of the last [clear] pixels, where the fade and what floats in it are
     * over the page.
     */
    private class PageScroll(context: Context, private val clear: () -> Int) : NestedScrollView(context) {
        override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int =
            super.computeScrollDeltaToGetChildRectOnScreen(Rect(rect).apply { bottom += clear() })
    }

    /** As large as its parent allows, up to [maxWidth] by [maxHeight] pixels. */
    private class CappedLayout(context: Context, private val maxWidth: Int, private val maxHeight: Int) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
            super.onMeasure(capped(widthMeasureSpec, maxWidth), capped(heightMeasureSpec, maxHeight))

        private fun capped(spec: Int, max: Int) = MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(spec), max), MeasureSpec.EXACTLY)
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

        /** The fade over the bottom of the settings, above what floats there. */
        const val FADE_DP = 56

        /** The lowest page that keeps the fade and the buttons there while the on-screen keyboard is open, as Shrimpl's. */
        const val FLOATS_FROM_DP = 320

        /** The space between a message and Discard and Rebuild there. */
        const val FLOATING_GAP_DP = 12

        /** The space under what floats there. */
        const val FLOATING_BOTTOM_DP = 16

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
