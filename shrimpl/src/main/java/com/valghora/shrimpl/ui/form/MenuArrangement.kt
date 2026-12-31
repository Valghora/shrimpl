package com.valghora.shrimpl.ui.form

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.MenuPress
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.profile.PressMenu
import com.valghora.shrimpl.core.profile.WidgetColors
import com.valghora.shrimpl.runtime.R
import com.valghora.shrimpl.runtime.detail
import com.valghora.shrimpl.runtime.icon
import com.valghora.shrimpl.runtime.label
import com.valghora.shrimpl.ui.common.DialogField
import com.valghora.shrimpl.ui.common.DropdownItem
import com.valghora.shrimpl.ui.common.ITEM_GAP
import com.valghora.shrimpl.ui.common.SettingDialog
import com.valghora.shrimpl.ui.common.SettingsGroup
import com.valghora.shrimpl.ui.common.SwitchItem
import com.valghora.shrimpl.ui.common.Symbols
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.asHeading
import com.valghora.shrimpl.ui.common.groupShape

/** Which of an app's menus its pages show: the one of [press], and in it the open submenu. */
@Stable
internal class MenuArranging(press: MenuPress = MenuPress.LINK, submenu: Int = NONE, submenuName: String = "") {
    var press by mutableStateOf(press)

    /** The submenu's place in its menu. */
    var submenu by mutableIntStateOf(submenu)
        private set

    /** Its name, as the app can put another one in its place meanwhile. */
    var submenuName by mutableStateOf(submenuName)

    fun open(at: Int, name: String) {
        submenu = at
        submenuName = name
    }

    /** Where the open submenu went as its menu changed. */
    fun follow(at: Int?) {
        submenu = at ?: NONE
    }

    /** The open submenu in [layout]; null where it isn't there any more. */
    fun openIn(layout: MenuLayout): MenuEntry? = layout[press].entries.getOrNull(submenu)?.takeIf { it.isSubmenu && it.name == submenuName }

    companion object {
        private const val NONE = -1

        val Saver = listSaver<MenuArranging, Any>(
            { listOf(it.press, it.submenu, it.submenuName) },
            { (press, submenu, name) -> MenuArranging(press as MenuPress, submenu as Int, name as String) },
        )
    }
}

/** What the pages of an app's menus open. */
internal class MenuPages(val arranging: MenuArranging, val onSettings: () -> Unit, val onSubmenu: () -> Unit, val onAdd: () -> Unit)

/**
 * The context menus of a web app, to arrange (docs/SHRIMPL_SPEC.md R3.3, docs/TEMPLATE_SPEC.md T5.13): one for each kind of press, with the buttons
 * that pick it over its lines. [onChange] gets each new layout. Reset and Add are the page's own; with [withButtons], as among what a search found,
 * they are under the lines.
 */
@Composable
internal fun MenuArrangement(layout: MenuLayout, onChange: (MenuLayout) -> Unit, pages: MenuPages, withButtons: Boolean) {
    val arranging = pages.arranging
    val press = arranging.press
    val menu = layout[press]
    Column(Modifier.fillMaxWidth()) {
        OptionButtons(MenuPress.entries, press, { stringResource(it.label) }, Modifier.padding(top = 8.dp, bottom = 16.dp)) { arranging.press = it }
        MenuLines(menu, layout.icons, MaterialTheme.colorScheme.surfaceContainer, { onChange(layout.with(press, it)) }, onOpen = {
            arranging.open(it, menu.entries[it].name)
            pages.onSubmenu()
        })
        if (withButtons) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ onChange(layout.with(press, null)) }, enabled = !layout.isAsItComes(press)) { Text(stringResource(R.string.site_action_reset)) }
                FilledTonalButton(pages.onAdd, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    Icon(Symbols.Add, contentDescription = null, Modifier.padding(end = ButtonDefaults.IconSpacing).size(ButtonDefaults.IconSize))
                    Text(stringResource(R.string.site_menu_add))
                }
            }
        }
    }
}

/** Puts the menu of [press] back as it comes. Off when it is; [beforeOff] runs before it turns itself off with the keyboard focus. */
@Composable
internal fun MenuResetButton(layout: MenuLayout, press: MenuPress, beforeOff: () -> Unit, onChange: (MenuLayout) -> Unit) {
    val label = stringResource(R.string.site_action_reset)
    var focused by remember { mutableStateOf(false) }
    TooltipIconButton(label, {
        if (focused) beforeOff()
        onChange(layout.with(press, null))
    }, Modifier.onFocusChanged { focused = it.hasFocus }, enabled = !layout.isAsItComes(press)) { Icon(Symbols.RestartAlt, label) }
}

/** Opens the page of what counts for all menus ([MenuSettings]). */
@Composable
internal fun MenuSettingsButton(onOpen: () -> Unit) {
    val label = stringResource(R.string.site_menu_page_settings)
    TooltipIconButton(label, onOpen) { Icon(Symbols.Settings, label) }
}

/** What counts for all menus (T5.13): whether their items have icons, and the colors of their widgets. */
@Composable
internal fun MenuSettings(layout: MenuLayout, onChange: (MenuLayout) -> Unit) = SettingsGroup(Modifier.padding(top = 8.dp)) {
    SwitchItem(stringResource(R.string.site_menu_icons), layout.icons, { onChange(layout.copy(icons = it)) }, summary = stringResource(R.string.site_menu_icons_detail))
    DropdownItem(
        stringResource(R.string.site_menu_widget_colors), layout.widgets, WidgetColors.entries.map { it to stringResource(it.label) },
        { onChange(layout.copy(widgets = it)) },
    )
}

/** The pencil that asks for the open submenu's new name. */
@Composable
internal fun MenuRenameButton(layout: MenuLayout, arranging: MenuArranging, onChange: (MenuLayout) -> Unit) {
    var asks by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.site_menu_rename_submenu)
    TooltipIconButton(label, { asks = true }) { Icon(painterResource(R.drawable.site_ic_edit), label) }
    val open = arranging.openIn(layout)
    if (!asks || open == null) return
    NameDialog(R.string.site_menu_rename_submenu, open.name, { name ->
        asks = false
        arranging.submenuName = name
        onChange(layout.with(arranging.press, layout[arranging.press].renamed(arranging.submenu, name)))
    }, { asks = false })
}

/** The lines of the open submenu. What it had last stays in sight while its page slides away. */
@Composable
internal fun SubmenuLines(layout: MenuLayout, arranging: MenuArranging, onChange: (MenuLayout) -> Unit) {
    val open = arranging.openIn(layout)
    var last by remember { mutableStateOf(open) }
    if (open != null) SideEffect { last = open }
    val submenu = open ?: last ?: return
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (submenu.items.isEmpty()) {
            // Heard when the last line goes and this takes its place.
            Text(
                stringResource(R.string.site_menu_submenu_empty), Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
            )
        }
        MenuLines(PressMenu(submenu.items), layout.icons, MaterialTheme.colorScheme.surfaceContainer, { now ->
            if (open != null) onChange(layout.with(arranging.press, layout[arranging.press].withItems(arranging.submenu, now.entries)))
        })
    }
}

/**
 * What a menu can have, or with [inSubmenu] its open submenu: a plus adds it, from wherever else it is, and a check says that it is here. A separator
 * goes back to the lines ([onBack]), and a new submenu opens once it has a name ([onSubmenu]).
 */
@Composable
internal fun MenuAdditions(layout: MenuLayout, arranging: MenuArranging, inSubmenu: Boolean, onChange: (MenuLayout) -> Unit, onSubmenu: () -> Unit, onBack: () -> Unit) {
    val press = arranging.press
    val menu = layout[press]
    val open = if (inSubmenu) arranging.openIn(layout) else null
    val submenu = arranging.submenu.takeIf { open != null }
    // The submenu went, and its pages go next.
    val gone = inSubmenu && open == null
    val change = { now: PressMenu -> onChange(layout.with(press, now)) }
    var names by rememberSaveable { mutableStateOf(false) }
    // The page is on its way out, where a double click would add another.
    var done by remember { mutableStateOf(false) }

    @Composable
    fun Items(items: List<MenuAction>) = items.forEachIndexed { index, item ->
        val place = menu.placeOf(item)
        val here = place == if (submenu == null) PressMenu.Place.Menu else PressMenu.Place.Submenu(submenu)
        val says = when {
            here || place == PressMenu.Place.None -> item.detail?.let { stringResource(it) }
            place is PressMenu.Place.Submenu -> stringResource(R.string.site_menu_in_submenu, menu.entries[place.at].name)
            else -> stringResource(R.string.site_menu_added)
        }
        AddRow(item.icon, stringResource(item.label), says, here, groupShape(index, items.size)) {
            if (gone) return@AddRow
            val placed = menu.toggled(item, submenu)
            if (inSubmenu) arranging.follow(placed.submenu)
            change(placed.menu)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
        GroupTitle(R.string.site_menu_organization)
        if (!inSubmenu) AddRow(R.drawable.site_ic_menu_submenu, stringResource(R.string.site_menu_submenu), null, null, groupShape(0, 2)) { names = true }
        AddRow(
            R.drawable.site_ic_menu_separator, stringResource(R.string.site_menu_separator), null, here = false,
            if (inSubmenu) groupShape(0, 1) else groupShape(1, 2),
        ) {
            if (gone || done) return@AddRow
            done = true
            change(if (open == null) menu.with(MenuEntry.separator) else menu.withItems(arranging.submenu, open.items + MenuEntry.separator))
            onBack()
        }
        val (widgets, items) = (MenuLayout.itemsFor(press) - MenuAction.APP_OPTIONS).partition { it.widget }
        GroupTitle(R.string.site_menu_widgets)
        Items(widgets)
        GroupTitle(R.string.site_menu_items)
        Items(items)
    }
    if (names) {
        NameDialog(R.string.site_menu_new_submenu, "", { name ->
            names = false
            val new = MenuEntry.submenu(name)
            val now = menu.with(new)
            // Right above Settings, so the last one of that name.
            arranging.open(now.entries.lastIndexOf(new), name)
            change(now)
            onSubmenu()
        }, { names = false })
    }
}

/** One line of the [MenuAdditions]: with a check where it is [here], a plus where it isn't, and a chevron where it asks for more first. */
@Composable
private fun AddRow(@DrawableRes icon: Int, name: String, says: String?, here: Boolean?, shape: Shape, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val added = stringResource(R.string.site_menu_added)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer).clickable(role = Role.Button, onClick = onSelect)
            .semantics { if (here == true) stateDescription = added }
            .heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(24.dp), tint = colors.onSurface)
        NameAndMore(name, says, Modifier.weight(1f))
        val mark = if (here == null) Symbols.KeyboardArrowRight else if (here) Symbols.Check else Symbols.Add
        Icon(mark, contentDescription = null, tint = if (here == true) colors.primary else colors.onSurface)
    }
}

/** The name of a line, in [color], over what it [says] about itself. */
@Composable
internal fun NameAndMore(name: String, says: String?, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) = Column(modifier) {
    Text(name, style = MaterialTheme.typography.titleMedium, color = color)
    if (says != null) Text(says, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NameDialog(@StringRes title: Int, name: String, onName: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    val typed = text.filterNot(Char::isISOControl).trim()
    val okay = { if (PressMenu.isName(typed)) onName(typed) }
    SettingDialog(stringResource(title), okay, onDismiss, canOkay = PressMenu.isName(typed)) {
        DialogField(stringResource(title), text, { text = it.take(MenuEntry.MAX_NAME) }, KeyboardType.Text, onOkay = okay)
    }
}

/** The title of a group of lines, a heading. */
@Composable
private fun GroupTitle(@StringRes name: Int) = Text(
    stringResource(name), Modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp).asHeading(),
    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
)
