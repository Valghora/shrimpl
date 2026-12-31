package com.valghora.shrimpl.ui.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.runtime.R.string as MenuText
import com.valghora.shrimpl.core.AppOptionGroup
import com.valghora.shrimpl.ui.common.AppTextField
import com.valghora.shrimpl.ui.common.FIELD_HEIGHT
import com.valghora.shrimpl.ui.common.FormPage
import com.valghora.shrimpl.ui.common.LocalInPane
import com.valghora.shrimpl.ui.common.NavigationItem
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Notice
import com.valghora.shrimpl.ui.common.PageFocus
import com.valghora.shrimpl.ui.common.SECTION_LABEL_INSET
import com.valghora.shrimpl.ui.common.SettingsGroup
import com.valghora.shrimpl.ui.common.Symbols
import com.valghora.shrimpl.ui.common.WithTooltip
import com.valghora.shrimpl.ui.form.AppSettings
import com.valghora.shrimpl.ui.form.CategorySettings
import com.valghora.shrimpl.ui.form.MenuAdditions
import com.valghora.shrimpl.ui.form.MenuArranging
import com.valghora.shrimpl.ui.form.MenuPages
import com.valghora.shrimpl.ui.form.MenuRenameButton
import com.valghora.shrimpl.ui.form.MenuResetButton
import com.valghora.shrimpl.ui.form.MenuSettings
import com.valghora.shrimpl.ui.form.MenuSettingsButton
import com.valghora.shrimpl.ui.form.Notes
import com.valghora.shrimpl.ui.form.SubmenuLines
import com.valghora.shrimpl.ui.form.findSettings
import com.valghora.shrimpl.ui.form.icon
import com.valghora.shrimpl.ui.form.itemsTitle
import com.valghora.shrimpl.ui.form.title
import com.valghora.shrimpl.ui.theme.AppShapes

// The two levels of the edit page (docs/SHRIMPL_SPEC.md R2.3), the same as those of a web app's own Settings
// (docs/TEMPLATE_SPEC.md T5.8).

/**
 * The categories of the settings, under a search that shows what it finds in their place. [notes] come first;
 * [messages] are the page's.
 * [onBack] and [onClose] are those of [PageTopBar]; with one pane the back arrow, and Back everywhere, end a
 * search first. Esc clears one too (R1.1). Ctrl+F puts the focus in the search field ([toSearch], then [onAtSearch]).
 * However a search ends, the search field takes the keyboard focus from
 * the rest of this page: what has it goes away or, as Clear, is turned off, and the window's first control would get
 * it, in the other pane.
 */
@Composable
internal fun CategoriesPage(
    title: String,
    settings: AppSettings,
    notes: List<Notice>,
    noteAction: Pair<String, () -> Unit>?,
    messages: MessageState,
    toSearch: Boolean,
    onAtSearch: () -> Unit,
    onOpen: (AppOptionGroup) -> Unit,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()
    val focus = LocalFocusManager.current
    val inputMode = LocalInputModeManager.current
    val field = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    val clear = {
        query = ""
        // Without the focus on this page it stays where it is: by touch the field's would open the on-screen keyboard.
        if (hasFocus) field.requestFocus()
    }
    val endSearch = {
        clear()
        if (inputMode.inputMode == InputMode.Touch) focus.clearFocus()
    }
    BackHandler(enabled = searching, onBack = endSearch)
    LaunchedEffect(toSearch) {
        if (!toSearch) return@LaunchedEffect
        field.requestFocus()
        onAtSearch()
    }
    val escEndsSearch = Modifier.onPreviewKeyEvent { event ->
        val clears = event.key == Key.Escape && event.type == KeyEventType.KeyDown && query.isNotEmpty()
        if (clears) clear()
        clears
    }
    val page = Modifier.onFocusChanged { hasFocus = it.hasFocus }.then(escEndsSearch)
    FormPage(title, if (searching && !LocalInPane.current) endSearch else onBack, onClose, page, actions = actions) {
        // With the 8 dp the search brings itself, 12 dp under a note.
        Notes(notes, messages, under = 4.dp, noteAction)
        SearchField(query, field, onChange = { query = it }, onClear = clear)
        if (searching) {
            val context = LocalContext.current
            val found = findSettings(context, query, settings.opensAs::shows)
            found.forEach { (group, options) ->
                key(group) {
                    // The menus are arranged on their own page only, whose bar and buttons are theirs.
                    if (group == AppOptionGroup.MENU && settings.arrangesMenus) {
                        SettingsGroup(Modifier.padding(top = 16.dp)) { NavigationItem(stringResource(group.title), { onOpen(group) }, icon = group.icon) }
                    } else {
                        CategorySettings(group, settings, group.title, options)
                    }
                }
            }
            if (found.isEmpty()) Line(R.string.settings_search_empty, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        } else {
            SettingsGroup(Modifier.padding(top = 16.dp)) {
                AppOptionGroup.entries.forEach { group -> NavigationItem(stringResource(group.title), { onOpen(group) }, icon = group.icon) }
            }
        }
    }
}

/** One category's settings, under its title; General has [notes] about how the app opens over them. [messages] are the page's. */
@Composable
internal fun CategoryPage(
    group: AppOptionGroup,
    settings: AppSettings,
    notes: List<Notice>,
    noteAction: Pair<String, () -> Unit>?,
    messages: MessageState,
    menuPages: MenuPages,
    focus: PageFocus,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val actions: @Composable RowScope.() -> Unit = {
        if (group == AppOptionGroup.MENU && settings.arrangesMenus) {
            MenuResetButton(settings.draft.form.menu, menuPages.arranging.press, focus::hold, settings.updateMenus)
            MenuSettingsButton(menuPages.onSettings)
        }
    }
    FormPage(stringResource(group.title), onBack, onClose, actions = actions) {
        if (group == AppOptionGroup.GENERAL) {
            Notes(notes, messages, under = 4.dp, noteAction)
            settings.OpensAsCards()
        }
        CategorySettings(group, settings, group.itemsTitle, menuPages = menuPages)
    }
}

/** The page of the open submenu of one of the app's menus (T5.13), with its name as the title. */
@Composable
internal fun SubmenuPage(settings: AppSettings, arranging: MenuArranging, onBack: () -> Unit, onClose: () -> Unit) {
    val menus = settings.draft.form.menu
    FormPage(arranging.submenuName, onBack, onClose, actions = { MenuRenameButton(menus, arranging, settings.updateMenus) }) {
        SubmenuLines(menus, arranging, settings.updateMenus)
    }
}

/** The page of what the menu, or with [inSubmenu] its open submenu, can have (T5.13). [onSubmenu] opens a new submenu. */
@Composable
internal fun MenuAddPage(settings: AppSettings, arranging: MenuArranging, inSubmenu: Boolean, onSubmenu: () -> Unit, onBack: () -> Unit, onClose: () -> Unit) =
    FormPage(stringResource(MenuText.site_menu_add), onBack, onClose) {
        MenuAdditions(settings.draft.form.menu, arranging, inSubmenu, settings.updateMenus, onSubmenu, onBack)
    }

/** The page of what counts for all of the app's menus (T5.13). */
@Composable
internal fun MenuSettingsPage(settings: AppSettings, onBack: () -> Unit, onClose: () -> Unit) =
    FormPage(stringResource(MenuText.site_menu_page_settings), onBack, onClose) { MenuSettings(settings.draft.form.menu, settings.updateMenus) }

/** The search of the settings: a pill, and a round button of its height, a magnifier until there is something to clear, as on Create (R3.1). */
@Composable
private fun SearchField(query: String, focus: FocusRequester, onChange: (String) -> Unit, onClear: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppTextField(
            value = query,
            onValueChange = onChange,
            label = stringResource(R.string.action_search),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            // The settings are found as the text changes, so the key only clears the way to them.
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        val empty = query.isEmpty()
        val label = stringResource(if (empty) R.string.action_search else R.string.action_clear)
        WithTooltip(label) {
            FilledTonalIconButton(onClick = onClear, enabled = !empty, shape = AppShapes.Control, modifier = Modifier.size(FIELD_HEIGHT)) {
                Icon(if (empty) Symbols.Search else Symbols.Close, contentDescription = label)
            }
        }
    }
}

/** A line in place of settings. */
@Composable
private fun Line(text: Int, modifier: Modifier = Modifier) = Text(
    stringResource(text),
    modifier.padding(horizontal = SECTION_LABEL_INSET, vertical = 24.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyLarge,
)
