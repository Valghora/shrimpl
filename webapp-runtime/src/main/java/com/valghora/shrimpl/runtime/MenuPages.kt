package com.valghora.shrimpl.runtime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Switch
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.MenuPress
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.profile.PressMenu
import com.valghora.shrimpl.core.profile.WidgetColors
import com.valghora.shrimpl.runtime.OptionRows.color
import com.valghora.shrimpl.runtime.OptionRows.dp
import com.valghora.shrimpl.runtime.OptionRows.text

/** What the pages that arrange the menus call the kind of press. */
@get:StringRes
val MenuPress.label: Int
    get() = when (this) {
        MenuPress.LINK -> R.string.site_menu_press_link
        MenuPress.IMAGE -> R.string.site_menu_press_image
        MenuPress.EMPTY -> R.string.site_menu_press_empty
    }

/** The setting's value as users read it. */
@get:StringRes
val WidgetColors.label: Int
    get() = when (this) {
        WidgetColors.THEME -> R.string.site_menu_widget_colors_theme
        WidgetColors.TONAL -> R.string.site_menu_widget_colors_tonal
    }

/**
 * What the pages of App options that arrange the context menus show (docs/TEMPLATE_SPEC.md T5.13): the menu of a kind of press, a submenu in it, what
 * can be added to either, and what counts for all menus. Each reads the layout anew when it is refreshed.
 */
internal class MenuPages(private val context: Context, private val read: () -> MenuLayout, private val arrange: (MenuLayout) -> Unit) {
    private fun change(press: MenuPress, menu: PressMenu) = arrange(read().with(press, menu))

    /** The menu of [press], under the buttons that pick another ([onPress]). */
    fun menu(press: () -> MenuPress, onPress: (MenuPress) -> Unit, onOpen: (Int) -> Unit): OptionRows.Group {
        val rows = MenuRows(context).apply {
            onArrange = { change(press(), it) }
            this.onOpen = onOpen
        }
        val buttons = MenuPress.entries.map { kind -> optionButton(context.getString(kind.label)) { onPress(kind) } }
        val refresh = {
            buttons.forEachIndexed { index, button -> button.select(MenuPress.entries[index] == press()) }
            rows.show(read()[press()], read().icons)
        }
        refresh()
        val options = LinearLayout(context).apply {
            updatePadding(bottom = dp(context, OPTIONS_TO_LINES_DP))
            buttons.forEachIndexed { index, button ->
                addView(button, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (index > 0) marginStart = dp(context, OPTION_GAP_DP) })
            }
        }
        return OptionRows.Group(column(options, rows), refresh)
    }

    /** What the submenu at [submenu] of the menu of [press] has. */
    fun submenu(press: MenuPress, submenu: Int): OptionRows.Group {
        fun items() = read()[press].entries.getOrNull(submenu)?.items.orEmpty()
        val rows = MenuRows(context).apply { onArrange = { change(press, read()[press].withItems(submenu, it.entries)) } }
        val empty = text(context, context.getString(R.string.site_menu_submenu_empty), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true).apply {
            updatePadding(left = dp(context, 8), right = dp(context, 8), top = dp(context, 8), bottom = dp(context, 8))
            // Heard when the last row goes and it shows.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val refresh = {
            rows.show(PressMenu(items()), read().icons)
            empty.isVisible = items().isEmpty()
        }
        refresh()
        return OptionRows.Group(column(empty, rows), refresh)
    }

    /**
     * What can be added to the menu of [press], or to its submenu at [submenu]. Selecting an item puts it there, from wherever else it is, or takes it out
     * again; [onSubmenu] gets where the submenu is afterwards. [onNewSubmenu] asks for a name, and [onSeparator] runs once one was added.
     */
    fun add(press: MenuPress, submenu: () -> Int?, onSubmenu: (Int?) -> Unit, onNewSubmenu: () -> Unit, onSeparator: () -> Unit): OptionRows.Group {
        val items = MenuLayout.itemsFor(press) - MenuAction.APP_OPTIONS
        val rows = items.associateWith { action ->
            AddRow(action.icon, context.getString(action.label), action.detail?.let(context::getString)) {
                val placed = read()[press].toggled(action, submenu())
                onSubmenu(placed.submenu)
                change(press, placed.menu)
            }
        }
        val refresh = {
            val menu = read()[press]
            rows.forEach { (action, row) ->
                when (val place = menu.placeOf(action)) {
                    PressMenu.Place.None -> row.show(added = false, null)
                    PressMenu.Place.Menu -> row.show(added = submenu() == null, context.getString(R.string.site_menu_added).takeIf { submenu() != null })
                    is PressMenu.Place.Submenu ->
                        row.show(added = place.at == submenu(), context.getString(R.string.site_menu_in_submenu, menu.entries[place.at].name).takeIf { place.at != submenu() })
                }
            }
        }
        refresh()
        val newSubmenu = MenuPageRow(context, R.drawable.site_ic_menu_submenu, context.getString(R.string.site_menu_submenu)).apply {
            addImage(R.drawable.site_ic_chevron_right, com.google.android.material.R.attr.colorOnSurface, END_DP)
            selects(onNewSubmenu)
        }
        val separator = AddRow(R.drawable.site_ic_menu_separator, context.getString(R.string.site_menu_separator), null) {
            val menu = read()[press]
            val at = submenu()
            change(press, if (at == null) menu.with(MenuEntry.separator) else menu.withItems(at, menu.entries[at].items + MenuEntry.separator))
            onSeparator()
        }
        val (widgets, single) = items.partition { it.widget }
        return OptionRows.Group(
            column(
                groupTitle(context, R.string.site_menu_organization).apply { updatePadding(top = 0) },
                group(listOfNotNull(newSubmenu.takeIf { submenu() == null }, separator)),
                groupTitle(context, R.string.site_menu_widgets),
                group(widgets.map(rows::getValue)),
                groupTitle(context, R.string.site_menu_actions),
                group(single.map(rows::getValue)),
            ),
            refresh,
        )
    }

    /** How all menus look: whether their items have icons, and the colors of their widgets. */
    fun settings(): OptionRows.Group {
        val switch = MaterialSwitch(context).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val icons = MenuPageRow(context, null, context.getString(R.string.site_menu_icons), context.getString(R.string.site_menu_icons_detail)).apply {
            tall()
            addView(switch, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(context, 12) })
            selects { arrange(read().copy(icons = !read().icons)) }
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Switch::class.java.name
                    info.isCheckable = true
                    info.setChecked(if (switch.isChecked) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE)
                }
            })
        }
        val value = text(context, "", com.google.android.material.R.attr.textAppearanceBodyLarge, secondary = true)
        val colors = MenuPageRow(context, null, context.getString(R.string.site_menu_widget_colors)).apply {
            tall()
            addView(value, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(context, 8) })
            addImage(R.drawable.site_ic_menu_arrow_down, com.google.android.material.R.attr.colorOnSurfaceVariant, END_DP)
            selects {
                val lines = WidgetColors.entries.map { ContextMenuPopup.Item(null, context.getString(it.label), checked = it == read().widgets) { arrange(read().copy(widgets = it)) } }
                ContextMenuPopup.show(value, 0f, value.height.toFloat(), lines, R.string.site_menu_widget_colors, com.google.android.material.R.attr.colorSurfaceContainerHighest)
            }
        }
        val refresh = {
            switch.isChecked = read().icons
            value.text = context.getString(read().widgets.label)
        }
        refresh()
        return OptionRows.Group(group(listOf(icons, colors)), refresh)
    }

    /** The [dialog] that asks a name in [box]. */
    class NameQuestion(val dialog: AlertDialog, private val box: TextView) {
        val typed: String get() = box.text.toString()
    }

    /** Asks for a submenu's name, now [name], and hands on the new one. */
    fun askName(@StringRes title: Int, name: String, onName: (String) -> Unit): NameQuestion {
        val box = dialogField(context, context.getString(title), name, MenuEntry.MAX_NAME)
        val field = checkNotNull(box.editText)
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(FrameLayout(context).apply {
                setPadding(dp(context, 24), dp(context, 16), dp(context, 24), 0)
                addView(box)
            })
            .setNegativeButton(R.string.site_action_cancel, null)
            .setPositiveButton(R.string.site_action_okay) { _, _ -> onName(typed(field)) }
            .create()
        dialog.show()
        DialogWidth.fit(dialog, context.resources.configuration)
        val okay = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val check = { okay.isEnabled = PressMenu.isName(typed(field)) }
        check()
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = check()
        })
        field.setOnEditorActionListener { _, _, _ ->
            okay.performClick()
            true
        }
        return NameQuestion(dialog, field)
    }

    private fun typed(field: TextView) = field.text.filterNot(Char::isISOControl).trim().toString()

    // ----- Parts -----

    /** An item of the Add page, with a plus, or a check where it is already. */
    private inner class AddRow(icon: Int, name: String, private val detail: String?, onSelect: () -> Unit) : MenuPageRow(context, icon, name, detail ?: "") {
        private val says = descendantTexts().last()
        private val mark = addImage(R.drawable.site_ic_zoom_in, com.google.android.material.R.attr.colorOnSurface, END_DP)

        init {
            says.isVisible = detail != null
            selects(onSelect)
        }

        private fun descendantTexts() = children.filterIsInstance<LinearLayout>().first().children.filterIsInstance<TextView>().toList()

        /** Shows whether it is here, and [elsewhere] where it is instead. */
        fun show(added: Boolean, elsewhere: String?) {
            mark.setImageResource(if (added) R.drawable.site_ic_check else R.drawable.site_ic_zoom_in)
            mark.imageTintList = ColorStateList.valueOf(color(context, if (added) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurface))
            says.text = elsewhere ?: detail.orEmpty()
            says.isVisible = says.text.isNotEmpty()
            ViewCompat.setStateDescription(this, if (added) context.getString(R.string.site_menu_added) else null)
        }
    }

    private fun MenuPageRow.tall() {
        minimumHeight = dp(context, SETTING_HEIGHT_DP)
    }

    /** One of a few options beside each other: a pill, filled and bold where it is the one. */
    private fun optionButton(label: String, onSelect: () -> Unit) = MaterialButton(context).apply {
        text = label
        minHeight = dp(context, OPTION_HEIGHT_DP)
        minWidth = 0
        minimumWidth = 0
        insetTop = 0
        insetBottom = 0
        cornerRadius = dp(context, OPTION_HEIGHT_DP / 2)
        maxLines = 1
        updatePadding(left = dp(context, 8), right = dp(context, 8))
        setOnClickListener { onSelect() }
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = RadioButton::class.java.name
                info.isCheckable = true
                info.setChecked(if (host.isSelected) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE)
            }
        })
    }

    private fun MaterialButton.select(on: Boolean) {
        isSelected = on
        backgroundTintList = ColorStateList.valueOf(color(context, if (on) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorSurfaceContainerHigh))
        setTextColor(color(context, if (on) com.google.android.material.R.attr.colorOnPrimary else com.google.android.material.R.attr.colorOnSurfaceVariant))
        typeface = Typeface.create(typeface, if (on) 700 else 500, false)
    }

    private fun group(items: List<View>) = column(*items.toTypedArray()).also { OptionRows.shapeItems(items) }

    private fun column(vararg views: View) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        views.forEach { addView(it, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
    }

    private companion object {
        /** Option buttons and the space between them. */
        const val OPTION_HEIGHT_DP = 48
        const val OPTION_GAP_DP = 8
        const val OPTIONS_TO_LINES_DP = 16

        const val SETTING_HEIGHT_DP = 72

        /** After an icon at a row's end, so that it stands over those in buttons. */
        const val END_DP = 12
    }
}
