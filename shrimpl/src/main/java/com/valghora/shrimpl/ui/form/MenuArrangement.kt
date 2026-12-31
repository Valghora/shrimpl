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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.valghora.shrimpl.R as AppText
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
import com.valghora.shrimpl.ui.common.WideDialog
import com.valghora.shrimpl.ui.common.asHeading
import com.valghora.shrimpl.ui.common.groupShape

/** What is open over the arrangement of a menu. A name is asked over the page or submenu it is for. */
private enum class Over { NOTHING, SUBMENU, ADD, NEW_SUBMENU, RENAME }

/**
 * The context menus of a web app, to arrange (docs/SHRIMPL_SPEC.md R3.3, docs/TEMPLATE_SPEC.md T5.13): one for each kind of press, with the buttons
 * that pick it over its lines, and Reset and Add under them. A submenu and what can be added open in dialogs, which stand for the pages the app itself
 * has. [onChange] gets each new layout.
 */
@Composable
internal fun MenuArrangement(layout: MenuLayout, onChange: (MenuLayout) -> Unit, modifier: Modifier = Modifier) {
    var press by rememberSaveable { mutableStateOf(MenuPress.LINK) }
    var over by rememberSaveable { mutableStateOf(Over.NOTHING) }
    var submenu by rememberSaveable { mutableIntStateOf(NONE) }
    // The app can put another submenu in its place meanwhile.
    var submenuName by rememberSaveable { mutableStateOf("") }
    val menu = layout[press]
    val change = { now: PressMenu -> layout.with(press, now).let { if (it.isValid) onChange(it) } }
    val close = {
        over = Over.NOTHING
        submenu = NONE
    }
    Column(modifier.fillMaxWidth()) {
        OptionButtons(MenuPress.entries, press, { stringResource(it.label) }, Modifier.padding(top = 8.dp)) { press = it }
        GroupTitle(R.string.site_menu_layout)
        MenuLines(menu, layout.icons, MaterialTheme.colorScheme.surfaceContainer, change, onOpen = {
            submenu = it
            submenuName = menu.entries[it].name
            over = Over.SUBMENU
        })
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ onChange(layout.with(press, null)) }, enabled = !layout.isAsItComes(press)) { Text(stringResource(R.string.site_action_reset)) }
            AddButton { over = Over.ADD }
        }
    }
    val open = menu.entries.getOrNull(submenu)?.takeIf { it.isSubmenu && it.name == submenuName }
    val gone = submenu != NONE && open == null
    LaunchedEffect(gone) {
        // A change made here can take a frame to come back in [layout].
        repeat(2) { withFrameNanos {} }
        if (gone) close()
    }
    when (over) {
        Over.NOTHING -> Unit
        Over.SUBMENU -> if (open != null) SubmenuDialog(open, layout.icons, { change(menu.withItems(submenu, it)) }, { over = Over.ADD }, { over = Over.RENAME }, close)
        Over.ADD -> AddDialog(
            press, menu, submenu.takeIf { it != NONE },
            onToggle = onToggle@{ action ->
                if (gone) return@onToggle
                val placed = menu.toggled(action, submenu.takeIf { open != null })
                submenu = placed.submenu ?: NONE
                change(placed.menu)
            },
            onNewSubmenu = { over = Over.NEW_SUBMENU },
            onSeparator = {
                change(if (open == null) menu.with(MenuEntry.separator) else menu.withItems(submenu, open.items + MenuEntry.separator))
                over = if (open == null) Over.NOTHING else Over.SUBMENU
            },
            onDismiss = { over = if (open == null) Over.NOTHING else Over.SUBMENU },
        )
        Over.NEW_SUBMENU -> NameDialog(R.string.site_menu_new_submenu, "", { name ->
            val new = MenuEntry.submenu(name)
            val now = menu.with(new)
            // Right above Settings, so the last one of that name.
            submenu = now.entries.lastIndexOf(new)
            submenuName = name
            change(now)
            over = Over.SUBMENU
        }, { over = Over.ADD })
        Over.RENAME -> if (open != null) {
            NameDialog(R.string.site_menu_rename_submenu, open.name, { name ->
                submenuName = name
                change(menu.renamed(submenu, name))
                over = Over.SUBMENU
            }, { over = Over.SUBMENU })
        }
    }
}

private const val NONE = -1

/** The button that opens what counts for all menus (T5.13): whether their items have icons, and the colors of their widgets. */
@Composable
internal fun MenuSettingsButton(layout: MenuLayout, onChange: (MenuLayout) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.site_menu_page_settings)
    TooltipIconButton(label, { open = true }) { Icon(Symbols.Settings, label) }
    if (!open) return
    WideDialog(label, { open = false }, confirmButton = { DoneButton { open = false } }, dismissButton = {}, list = true) {
        SettingsGroup(container = MaterialTheme.colorScheme.surfaceContainerHighest) {
            SwitchItem(stringResource(R.string.site_menu_icons), layout.icons, { onChange(layout.copy(icons = it)) }, summary = stringResource(R.string.site_menu_icons_detail))
            DropdownItem(
                stringResource(R.string.site_menu_widget_colors), layout.widgets, WidgetColors.entries.map { it to stringResource(it.label) },
                { onChange(layout.copy(widgets = it)) },
            )
        }
    }
}

@Composable
private fun SubmenuDialog(submenu: MenuEntry, icons: Boolean, onChange: (List<MenuEntry>) -> Unit, onAdd: () -> Unit, onRename: () -> Unit, onDismiss: () -> Unit) = WideDialog(
    submenu.name,
    onDismiss,
    confirmButton = { DoneButton(onDismiss) },
    dismissButton = { TextButton(onRename) { Text(stringResource(R.string.site_menu_rename_submenu)) } },
    list = true,
) {
    Column {
        if (submenu.items.isEmpty()) {
            // Heard when the last line goes and this takes its place.
            Text(
                stringResource(R.string.site_menu_submenu_empty), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
            )
        }
        MenuLines(PressMenu(submenu.items), icons, MaterialTheme.colorScheme.surfaceContainerHighest, { onChange(it.entries) })
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) { AddButton(onAdd) }
    }
}

/** What the menu of [press] can have, or its [submenu]: a plus adds it, from wherever else it is, and a check says that it is here. */
@Composable
private fun AddDialog(press: MenuPress, menu: PressMenu, submenu: Int?, onToggle: (MenuAction) -> Unit, onNewSubmenu: () -> Unit, onSeparator: () -> Unit, onDismiss: () -> Unit) =
    WideDialog(stringResource(R.string.site_menu_add), onDismiss, confirmButton = { DoneButton(onDismiss) }, dismissButton = {}, list = true) {
        @Composable
        fun Items(items: List<MenuAction>) = items.forEachIndexed { index, item ->
            val place = menu.placeOf(item)
            val here = place == if (submenu == null) PressMenu.Place.Menu else PressMenu.Place.Submenu(submenu)
            val says = when {
                here || place == PressMenu.Place.None -> item.detail?.let { stringResource(it) }
                place is PressMenu.Place.Submenu -> stringResource(R.string.site_menu_in_submenu, menu.entries[place.at].name)
                else -> stringResource(R.string.site_menu_added)
            }
            AddRow(item.icon, stringResource(item.label), says, here, groupShape(index, items.size)) { onToggle(item) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
            GroupTitle(R.string.site_menu_organization)
            if (submenu == null) {
                AddRow(R.drawable.site_ic_menu_submenu, stringResource(R.string.site_menu_submenu), null, null, groupShape(0, 2), onNewSubmenu)
            }
            AddRow(
                R.drawable.site_ic_menu_separator, stringResource(R.string.site_menu_separator), null, here = false,
                if (submenu == null) groupShape(1, 2) else groupShape(0, 1), onSeparator,
            )
            val (widgets, items) = (MenuLayout.itemsFor(press) - MenuAction.APP_OPTIONS).partition { it.widget }
            GroupTitle(R.string.site_menu_widgets)
            Items(widgets)
            GroupTitle(R.string.site_menu_items)
            Items(items)
        }
    }

/** One line of the [AddDialog]: with a check where it is [here], a plus where it isn't, and a chevron where it asks for more first. */
@Composable
private fun AddRow(@DrawableRes icon: Int, name: String, says: String?, here: Boolean?, shape: Shape, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val added = stringResource(R.string.site_menu_added)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainerHighest).clickable(role = Role.Button, onClick = onSelect)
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

/** Tonal, as the filled button of the page is its Save. */
@Composable
private fun AddButton(onClick: () -> Unit) = FilledTonalButton(onClick, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
    Icon(Symbols.Add, contentDescription = null, Modifier.padding(end = ButtonDefaults.IconSpacing).size(ButtonDefaults.IconSize))
    Text(stringResource(R.string.site_menu_add))
}

@Composable
private fun DoneButton(onClick: () -> Unit) = TextButton(onClick) { Text(stringResource(AppText.string.action_done)) }

/** The title of a group of lines, a heading. */
@Composable
private fun GroupTitle(@StringRes name: Int) = Text(
    stringResource(name), Modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp).asHeading(),
    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
)
