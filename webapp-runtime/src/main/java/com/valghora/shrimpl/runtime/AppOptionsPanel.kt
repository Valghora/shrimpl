package com.valghora.shrimpl.runtime

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.StringRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.view.updatePaddingRelative
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.MenuPress
import com.valghora.shrimpl.core.OptionsLayout
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.runtime.DialogWidth.DIALOG_MARGIN_DP
import com.valghora.shrimpl.runtime.DialogWidth.DIALOG_WIDTH_DP
import com.valghora.shrimpl.runtime.DialogWidth.POPUP_MARGIN_DP
import com.valghora.shrimpl.runtime.DialogWidth.POPUP_MAX_HEIGHT_DP
import com.valghora.shrimpl.runtime.DialogWidth.POPUP_WIDTH_DP
import com.valghora.shrimpl.runtime.OptionRows.dp
import kotlin.math.roundToInt

/**
 * App options (docs/TEMPLATE_SPEC.md T5.8) over the page, and the hidden elements (T5.11) or the menu's pages (T5.13) in its place once their tile is
 * selected: a bottom sheet, or a dialog in a wide window ([OptionsLayout]), with the title above what scrolls. The
 * dialog has Done where the page has no way back and no buttons of its own: the sheet has a handle to drag it taller ([TallSheet]) or swipe it
 * down by. [onDismiss] runs once it closed, not as one page takes the other's place.
 */
class AppOptionsPanel(private val activity: Context, private val options: AppOptions, private val onDismiss: (AppOptionsPanel) -> Unit) {
    private enum class Page(@StringRes val title: Int) {
        OPTIONS(R.string.site_app_options),
        HIDDEN_ELEMENTS(R.string.site_hidden_elements),
        MENU(R.string.site_menu),
        MENU_SETTINGS(R.string.site_menu_page_settings),

        /** Has the submenu's name as its title. */
        SUBMENU(R.string.site_menu_submenu),
        ADD(R.string.site_menu_add),
    }

    /** What the views were built for; anything else needs new ones. */
    private data class Form(val layout: OptionsLayout, val short: Boolean, val night: Int, val density: Int, val fontScale: Float)

    /** The [dialog] showing [page] in [form], whose [content] is in [holder]. */
    private class Shown(
        val page: Page,
        val form: Form,
        val dialog: Dialog,
        val holder: ViewGroup,
        val content: Content,
        val scroll: FadingScroll,
        val body: OptionRows.Group,
        val end: TitleEnd?,
        val foot: Foot?,
    )

    private var shown: Shown? = null

    /** Whether the sheet was dragged to its full height. The pages it opens take it over, and so does the sheet in another theme. */
    private var tall = false

    // ----- The menu's pages (T5.13) -----

    /** The menu they are about, and where its open submenu is and what it is called: Shrimpl can put another one in its place. */
    private var press = MenuPress.EMPTY
    private var submenu: Int? = null
    private var submenuName = ""
    private val openSubmenu: MenuEntry? get() = submenu?.let { options.menu[press].entries.getOrNull(it) }?.takeIf { it.isSubmenu && it.name == submenuName }

    /** Asks a submenu's name, and can ask [again], over new pages, with what was typed so far. */
    private class Naming(val question: MenuPages.NameQuestion, val again: (String) -> Unit)

    /** The last one shown. */
    private var naming: Naming? = null

    /** How far a page was scrolled down as one that it leads to took its place. */
    private val scrolledTo = mutableMapOf<Page, Int>()

    /** Where the back arrow leads. */
    private val Page.parent: Page?
        get() = when (this) {
            Page.OPTIONS -> null
            Page.HIDDEN_ELEMENTS, Page.MENU -> Page.OPTIONS
            Page.MENU_SETTINGS, Page.SUBMENU -> Page.MENU
            Page.ADD -> if (submenu == null) Page.MENU else Page.SUBMENU
        }

    private val goBack = OnBackInvokedCallback { leave() }

    fun show() = open(Page.OPTIONS)

    fun dismiss() {
        shown?.dialog?.dismiss()
    }

    /** Shows the settings as they are now. */
    fun refresh() {
        // The submenu went as Shrimpl arranged the menu.
        if (submenu != null && openSubmenu == null) {
            naming?.question?.dialog?.dismiss()
            return open(Page.MENU)
        }
        shown?.body?.refresh()
        shown?.end?.refresh()
        shown?.foot?.refresh()
    }

    /** Fits the window's new size, or takes the form or the theme it needs now, keeping its place. */
    fun onConfigurationChanged() {
        val now = shown ?: return
        val asked = naming?.takeIf { it.question.dialog.isShowing }
        if (now.form == form()) {
            fit(now)
            asked?.let { DialogWidth.fit(it.question.dialog, activity.resources.configuration) }
            return
        }
        // The new sheet or dialog would cover it.
        asked?.question?.dialog?.dismiss()
        open(now.page, now.scroll.scrollY)
        if (shown?.page == now.page) asked?.run { again(question.typed) }
    }

    /** Goes back to the page this one was opened from. */
    private fun leave() {
        val to = shown?.page?.parent ?: return
        open(to, scrolledTo[to] ?: 0)
    }

    private fun form() = activity.resources.configuration.run {
        Form(OptionsLayout.of(screenWidthDp, screenHeightDp, shares = (activity as? Activity)?.isInMultiWindowMode == true), screenHeightDp < OptionsLayout.DIALOG_MIN_HEIGHT_DP, uiMode and Configuration.UI_MODE_NIGHT_MASK, densityDpi, fontScale)
    }

    private fun menuPages(context: Context = themed()) = MenuPages(context, options::menu, ::arrange)

    /** Shows [page], scrolled down by [scrolled], in place of the one showing. */
    private fun open(page: Page, scrolled: Int = 0) {
        if (page == Page.SUBMENU && openSubmenu == null) return open(Page.MENU)
        val before = shown
        if (before != null && page != before.page) scrolledTo[before.page] = before.scroll.scrollY
        if (page == Page.MENU) submenu = null
        val form = form()
        // The same sheet or dialog goes on with the new page in it, unless the window needs another form.
        val going = before?.takeIf { it.form == form }
        val context = themed()
        val menus = menuPages(context)
        val body = when (page) {
            Page.OPTIONS -> tiles(context)
            Page.HIDDEN_ELEMENTS -> OptionRows.hiddenElements(context, options::hiddenElements, { options.menu.has(MenuAction.HIDE_ELEMENT) }, options::showAgain)
            Page.MENU -> menus.menu(
                { press },
                onPress = {
                    growing {
                        press = it
                        refresh()
                    }
                },
                onOpen = {
                    submenu = it
                    submenuName = options.menu[press].entries[it].name
                    open(Page.SUBMENU)
                },
            )
            Page.MENU_SETTINGS -> menus.settings()
            Page.SUBMENU -> menus.submenu(press, checkNotNull(submenu))
            Page.ADD -> menus.add(press, { submenu }, { submenu = it }, onNewSubmenu = { nameNewSubmenu() }, onSeparator = ::leave)
        }
        val sheet = form.layout == OptionsLayout.SHEET
        val scroll = FadingScroll(context).apply { addView(body.view) }
        val end = when (page) {
            Page.OPTIONS -> AllSettings(context, ::leaveForShrimpl)
            Page.MENU -> IconEnd(context, R.drawable.site_ic_settings, R.string.site_menu_page_settings) { open(Page.MENU_SETTINGS) }
            Page.SUBMENU -> IconEnd(context, R.drawable.site_ic_edit, R.string.site_menu_rename_submenu) { renameSubmenu(submenuName) }
            Page.HIDDEN_ELEMENTS, Page.MENU_SETTINGS, Page.ADD -> null
        }
        val foot = if (page == Page.MENU || page == Page.SUBMENU) Foot(context, resets = page == Page.MENU) { open(Page.ADD) } else null
        val title = if (page == Page.SUBMENU) submenuName else context.getString(page.title)
        val content = content(context, title, scroll, sheet, end, foot, onBack = if (page.parent == null) null else ::leave)
        val holder = going?.holder ?: if (sheet) TallSheet(context) else FrameLayout(context)
        holder.removeAllViews()
        holder.addView(content)
        val dialog = going?.dialog ?: if (sheet) sheet(context, holder as TallSheet) else dialog(context, holder)
        if (going == null) {
            dialog.setOnDismissListener {
                shown = null
                naming?.question?.dialog?.dismiss()
                onDismiss(this)
            }
            // The same page in another form is already there.
            if (before != null) listOf(before.dialog, dialog).forEach { it.window?.setWindowAnimations(0) }
            before?.dialog?.run {
                setOnDismissListener(null)
                dismiss()
            }
        }
        shown = Shown(page, form, dialog, holder, content, scroll, body, end, foot)
        if (going == null) dialog.show() else if (going.page != page) slideIn(content, back = going.page.parent == page)
        // What a page is swapped with never makes the sheet or popup shorter.
        fit(checkNotNull(shown), atLeast = if (going == null || page == Page.OPTIONS) 0 else going.content.tallest)
        if (going != null && going.page != page && sheet) {
            if (page == Page.OPTIONS) content.shrinkFrom(going.content.height) else content.growFrom(going.content.height)
        }
        dialog.onBackInvokedDispatcher.run {
            unregisterOnBackInvokedCallback(goBack)
            // Before the dialog's own, which closes it.
            if (page.parent != null) registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, goBack)
        }
        if (going != null && going.page != page && !content.isInTouchMode) content.requestFocus()
        scroll.post { scroll.scrollTo(0, scrolled) }
        // A drag ends as its page goes, and what comes of it is newer than this one.
        if (before != null) body.refresh()
    }

    /** Runs [change], and has a sheet grow into the height it needs for that. */
    private fun growing(change: () -> Unit) {
        val content = shown?.takeIf { it.form.layout == OptionsLayout.SHEET }?.content
        val before = content?.height ?: 0
        change()
        content?.growFrom(before)
    }

    /** The new page comes from the side it lies on. */
    private fun slideIn(content: View, back: Boolean) {
        val from = dp(activity, SLIDE_DP).toFloat() * if (back == (content.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)) 1 else -1
        content.translationX = from
        content.alpha = 0f
        content.animate().translationX(0f).alpha(1f).setDuration(SLIDE_MS).start()
    }

    private fun nameNewSubmenu(typed: String = "") {
        val question = menuPages().askName(R.string.site_menu_new_submenu, typed) { name ->
            val new = MenuEntry.submenu(name)
            val menu = options.menu[press].with(new)
            arrange(options.menu.with(press, menu))
            // Right above Settings, so the last one of that name.
            submenu = menu.entries.lastIndexOf(new)
            submenuName = name
            open(Page.SUBMENU)
        }
        naming = Naming(question, ::nameNewSubmenu)
    }

    private fun renameSubmenu(typed: String) {
        val at = submenu ?: return
        val question = menuPages().askName(R.string.site_menu_rename_submenu, typed) { name ->
            if (openSubmenu == null) return@askName
            submenuName = name
            arrange(options.menu.with(press, options.menu[press].renamed(at, name)))
            open(Page.SUBMENU, shown?.scroll?.scrollY ?: 0)
        }
        naming = Naming(question, ::renameSubmenu)
    }

    private fun leaveForShrimpl() {
        dismiss()
        options.openShrimpl()
    }

    /**
     * Gives the pages that App options open their height, so little moves as one takes the other's place: in a dialog exactly
     * that, in a sheet or a popup at least that, as those are as tall as what they hold, up to the window's top or a popup's greatest height. Also gives
     * the dialog its width: left alone Android makes it a share of the window. App options are as tall as their tiles, so they
     * scroll only where the window itself is too short.
     */
    private fun fit(shown: Shown, atLeast: Int = 0) {
        val window = activity.resources.configuration
        val sheet = shown.form.layout == OptionsLayout.SHEET
        val popup = shown.form.layout == OptionsLayout.POPUP
        shown.content.maxHeight = if (popup) popupHeight() else dp(activity, window.screenHeightDp)
        val widest = if (sheet) SHEET_WIDTH_DP else if (popup) POPUP_WIDTH_DP else DIALOG_WIDTH_DP
        if (shown.page != Page.OPTIONS) {
            val room = if (sheet) window.screenWidthDp else window.screenWidthDp - 2 * DIALOG_MARGIN_DP
            val height = optionsHeight(sheet, dp(activity, minOf(widest, room)))
            if (sheet || popup) shown.content.keepFrom(maxOf(height, atLeast)) else shown.content.fixedHeight = height
        }
        if (sheet) return
        DialogWidth.fit(shown.dialog, window, widest)
    }

    /** The most a popup's height can be in the window, whose size has its bars in it. */
    private fun popupHeight(): Int {
        val window = activity.getSystemService(WindowManager::class.java).currentWindowMetrics
        val bars = window.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        return minOf(dp(activity, POPUP_MAX_HEIGHT_DP), window.bounds.height() - bars.top - bars.bottom - 2 * dp(activity, POPUP_MARGIN_DP))
    }

    /** How tall App options are, [width] pixels wide, where nothing limits them. */
    private fun optionsHeight(sheet: Boolean, width: Int): Int {
        val context = themed()
        val content = content(context, context.getString(Page.OPTIONS.title), FadingScroll(context).apply { addView(tiles(context).view) }, sheet, AllSettings(context) {})
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        return content.measuredHeight
    }

    private fun themed(): Context = ContextThemeWrapper(activity, R.style.SiteThemeOverlay_Options)

    private fun tiles(context: Context) = OptionTiles.group(context, { options.all(onHiddenElements = { open(Page.HIDDEN_ELEMENTS) }, onMenu = { open(Page.MENU) }) }, ::refresh)

    /** Keeps [layout], unless it has more than a layout can, and shows it. */
    private fun arrange(layout: MenuLayout) {
        if (layout.isValid) options.arrange(layout)
        refresh()
    }

    /** The [button] at the end of a page's title, and a text under the title; [refresh] shows them as they are now. */
    private interface TitleEnd {
        val button: View
        val reason: View? get() = null
        fun refresh()
    }

    /** An icon at the end of the title that opens something about the page. */
    private class IconEnd(context: Context, icon: Int, @StringRes label: Int, onSelect: () -> Unit) : TitleEnd {
        override val button = iconButton(context, icon, label, onSelect)
        override fun refresh() = Unit
    }

    /** What stays under a page of the menu: Add, after a Reset that arranges this menu as it comes (T5.13) where it [resets], off while it is. */
    private inner class Foot(context: Context, resets: Boolean, onAdd: () -> Unit) : LinearLayout(context) {
        private val reset = if (!resets) null else textButton(context, context.getString(R.string.site_action_reset)) { growing { arrange(options.menu.with(press, null)) } }

        init {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            reset?.let { addView(it, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(context, 8) }) }
            addView(
                MaterialButton(context).apply {
                    text = context.getString(R.string.site_menu_add)
                    setIconResource(R.drawable.site_ic_zoom_in)
                    iconPadding = dp(context, 8)
                    updatePaddingRelative(start = dp(context, 16), end = dp(context, 24))
                    setOnClickListener { onAdd() }
                },
            )
            refresh()
        }

        fun refresh() {
            reset?.isEnabled = !options.menu.isAsItComes(press)
        }
    }

    /** All settings at the end of the title, and the text under the title that says why it is off. */
    private inner class AllSettings(context: Context, onSelect: () -> Unit) : TitleEnd {
        private val name = context.getString(R.string.site_option_all_settings)
        private val needs = context.getString(R.string.site_option_all_settings_needs)
        override val button = textButton(context, name, onSelect)
        override val reason = OptionRows.text(context, needs, com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true)

        init {
            refresh()
        }

        override fun refresh() {
            val shrimplInstalled = options.shrimplInstalled
            button.isEnabled = shrimplInstalled
            button.contentDescription = if (shrimplInstalled) name else "$name, $needs"
            reason.isVisible = !shrimplInstalled
        }
    }

    /**
     * The title, what scrolls and any Done, at most [maxHeight] pixels tall together, and exactly [fixedHeight] where that
     * fits, or at least [keepFrom]'s: only the middle one gives way. A sheet dragged taller says exactly how tall they are ([TallSheet]).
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

        /** The least height, and the most it has been since: what goes from a page moves nothing else. */
        private var least = 0
        val tallest: Int get() = least

        /** Never less tall than [height] pixels from now on, nor than it gets. */
        fun keepFrom(height: Int) {
            least = height
            requestLayout()
        }

        /** Comes down from [height] pixels to its own height, where it is less tall. */
        fun shrinkFrom(height: Int) {
            if (!ValueAnimator.areAnimatorsEnabled()) return
            keepFrom(height)
            ValueAnimator.ofInt(height, 0).setDuration(SLIDE_MS).apply {
                addUpdateListener { keepFrom(it.animatedValue as Int) }
                start()
            }
        }

        /** The height it grows from, and how much of the way is done. */
        private var growsFrom = 0
        private var grown = 1f
        private var growth: ValueAnimator? = null

        /** Grows from [height] pixels to its own height, where it is taller. */
        fun growFrom(height: Int) {
            if (!ValueAnimator.areAnimatorsEnabled()) return
            growth?.cancel()
            growsFrom = height
            grown = 0f
            requestLayout()
            growth = ValueAnimator.ofFloat(0f, 1f).setDuration(SLIDE_MS).apply {
                addUpdateListener {
                    grown = it.animatedValue as Float
                    requestLayout()
                }
                start()
            }
        }

        init {
            orientation = VERTICAL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val room = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) maxHeight else minOf(maxHeight, MeasureSpec.getSize(heightMeasureSpec))
            val fixed = fixedHeight
            super.onMeasure(widthMeasureSpec, if (fixed == null) MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST) else MeasureSpec.makeMeasureSpec(minOf(fixed, room), MeasureSpec.EXACTLY))
            if (least == 0) return
            least = maxOf(least, measuredHeight)
            val whole = maxOf(measuredHeight, minOf(least, room))
            val now = if (whole > growsFrom) growsFrom + ((whole - growsFrom) * grown).roundToInt() else whole
            if (measuredHeight != now) super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(now, MeasureSpec.EXACTLY))
        }
    }

    private fun content(context: Context, title: String, scroll: FadingScroll, sheet: Boolean, end: TitleEnd?, foot: Foot? = null, onBack: (() -> Unit)? = null) = Content(context).apply {
        ViewCompat.setAccessibilityPaneTitle(this, title)
        if (sheet) {
            addView(BottomSheetDragHandleView(context).apply { updatePadding(top = dp(context, HANDLE_ROOM_DP), bottom = dp(context, HANDLE_ROOM_DP)) }, wide())
        } else {
            updatePadding(top = dp(context, DIALOG_TOP_DP))
        }
        addView(titleRow(context, title, sheet, end, onBack), wide().apply { bottomMargin = dp(context, TITLE_BOTTOM_DP) })
        scroll.setPadding(dp(context, SIDE_DP), 0, dp(context, SIDE_DP), 0)
        scroll.getChildAt(0).updatePadding(bottom = dp(context, SHEET_BOTTOM_DP))
        addView(scroll, wide(weight = 1f))
        val done = if (sheet || foot != null || onBack != null) null else textButton(context, context.getString(R.string.site_action_done), ::dismiss)
        (foot ?: done)?.let { button ->
            addView(
                button,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.END
                    marginEnd = dp(context, SIDE_DP)
                    bottomMargin = dp(context, if (sheet) SHEET_BOTTOM_DP else DIALOG_BOTTOM_DP)
                },
            )
        }
    }

    private fun titleRow(context: Context, title: String, sheet: Boolean, end: TitleEnd?, onBack: (() -> Unit)?) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        // As tall as with a button at its end, so the title stays where it is from one page to the other.
        minimumHeight = dp(context, TITLE_HEIGHT_DP)
        // The arrow stands where the title does without one.
        setPaddingRelative(dp(context, if (onBack == null) TITLE_SIDE_DP else TITLE_SIDE_DP - ICON_INSET_DP), 0, dp(context, SIDE_DP), 0)
        onBack?.let { addView(iconButton(context, R.drawable.site_ic_back, R.string.site_menu_back, it)) }
        val appearance = if (sheet) com.google.android.material.R.attr.textAppearanceTitleLarge else com.google.android.material.R.attr.textAppearanceHeadlineSmall
        addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(OptionRows.text(context, title, appearance).apply { ViewCompat.setAccessibilityHeading(this, true) })
                end?.reason?.let(::addView)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (onBack != null) marginStart = dp(context, BACK_GAP_DP) },
        )
        end?.let { addView(it.button) }
    }

    private fun textButton(context: Context, label: String, onSelect: () -> Unit) = MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
        text = label
        // Material's least width would hold so short a word away from the edge.
        minWidth = 0
        minimumWidth = 0
        setOnClickListener { onSelect() }
    }

    private fun wide(weight: Float = 0f) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, weight)

    private fun sheet(context: Context, sheet: TallSheet): Dialog = BottomSheetDialog(context).apply {
        sheet.gap = if (form().short) 0 else dp(context, SHEET_TOP_GAP_DP)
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

        /** How far an icon button reaches past its icon, and from the back arrow's to the title. */
        const val ICON_INSET_DP = 12
        const val BACK_GAP_DP = 4

        /** How far a page comes in from the side, and for how long. */
        const val SLIDE_DP = 48
        const val SLIDE_MS = 200L

        fun iconButton(context: Context, icon: Int, @StringRes label: Int, onSelect: () -> Unit) = MenuPageRow.iconButton(context, icon, label).apply {
            contentDescription = context.getString(label)
            setOnClickListener { onSelect() }
        }
    }
}
