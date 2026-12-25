package com.valghora.shrimpl.ui.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.AppOptionGroup
import com.valghora.shrimpl.ui.common.AppTextField
import com.valghora.shrimpl.ui.common.BUTTON_FADE
import com.valghora.shrimpl.ui.common.BUTTON_MARGIN
import com.valghora.shrimpl.ui.common.FIELD_HEIGHT
import com.valghora.shrimpl.ui.common.FormColumnLayout
import com.valghora.shrimpl.ui.common.LocalInPane
import com.valghora.shrimpl.ui.common.NavigationItem
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Notice
import com.valghora.shrimpl.ui.common.PageTopBar
import com.valghora.shrimpl.ui.common.SECTION_LABEL_INSET
import com.valghora.shrimpl.ui.common.SettingsGroup
import com.valghora.shrimpl.ui.common.WithTooltip
import com.valghora.shrimpl.ui.common.withoutBottom
import com.valghora.shrimpl.ui.form.AppSettings
import com.valghora.shrimpl.ui.form.CategorySettings
import com.valghora.shrimpl.ui.form.Notes
import com.valghora.shrimpl.ui.form.findSettings
import com.valghora.shrimpl.ui.form.icon
import com.valghora.shrimpl.ui.form.settings
import com.valghora.shrimpl.ui.form.title
import com.valghora.shrimpl.ui.theme.AppShapes

// The two levels of the edit page (docs/SHRIMPL_SPEC.md R2.3), the same as those of a web app's own Settings
// (docs/TEMPLATE_SPEC.md T5.8).

/**
 * The categories of the settings, under a search that shows what it finds in their place. [notes] come first;
 * [messages] are the page's.
 * [onBack] and [onClose] are those of [PageTopBar]; with one pane the back arrow, and Back everywhere, end a
 * search first. Esc clears one too (R1.1). However a search ends, the search field takes the keyboard focus from
 * the rest of this page: what has it goes away or, as Clear, is turned off, and the window's first control would get
 * it, in the other pane.
 */
@Composable
internal fun CategoriesPage(
    title: String,
    settings: AppSettings,
    notes: List<Notice>,
    messages: MessageState,
    onOpen: (AppOptionGroup) -> Unit,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    bottomInset: Dp,
    buttonHeight: Dp,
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
        // In touch mode only the field can have focus, and taking it would open the on-screen keyboard.
        if (hasFocus && inputMode.inputMode == InputMode.Keyboard) field.requestFocus()
    }
    val endSearch = {
        clear()
        if (inputMode.inputMode == InputMode.Touch) focus.clearFocus()
    }
    BackHandler(enabled = searching, onBack = endSearch)
    val escEndsSearch = Modifier.onPreviewKeyEvent { event ->
        val clears = event.key == Key.Escape && event.type == KeyEventType.KeyDown && query.isNotEmpty()
        if (clears) clear()
        clears
    }
    val page = Modifier.imePadding().onFocusChanged { hasFocus = it.hasFocus }.then(escEndsSearch)
    EditPage(title, if (searching && !LocalInPane.current) endSearch else onBack, onClose, bottomInset, buttonHeight, actions, page) {
        Notes(notes, messages)
        SearchField(query, field, onChange = { query = it }, onClear = clear)
        if (searching) {
            val context = LocalContext.current
            val found = remember(query) { findSettings(context, query) }
            found.forEach { (group, options) -> key(group) { CategorySettings(group, settings, titled = true, options) } }
            if (found.isEmpty()) Line(R.string.settings_search_empty, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        } else {
            SettingsGroup(Modifier.padding(top = 16.dp)) {
                AppOptionGroup.entries.forEach { group -> NavigationItem(stringResource(group.title), { onOpen(group) }, icon = group.icon) }
            }
        }
    }
}

/** One category's settings, under its title. */
@Composable
internal fun CategoryPage(
    group: AppOptionGroup,
    settings: AppSettings,
    onBack: () -> Unit,
    onClose: () -> Unit,
    bottomInset: Dp,
    buttonHeight: Dp,
) {
    EditPage(stringResource(group.title), onBack, onClose, bottomInset, buttonHeight, actions = {}) {
        CategorySettings(group, settings, titled = false)
        if (group.settings.isEmpty()) Line(R.string.section_empty)
    }
}

/**
 * A page of the settings column under its [title]. It fades out under the floating Save button, [buttonHeight]
 * tall (0 while there is none), and ends above the fade (R1.3); beside the list only while Save shows.
 * [bottomInset] (the navigation bar) is added inside the scroll, so the page scrolls behind the bar and ends above it.
 */
@Composable
private fun EditPage(
    title: String,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    bottomInset: Dp,
    buttonHeight: Dp,
    actions: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val paneWidth = maxWidth
    val scroll = rememberScrollState()
    Scaffold(topBar = { PageTopBar(title, paneWidth, onBack, onClose, scroll = scroll, actions = actions) }) { padding ->
        val fade = if (LocalInPane.current && buttonHeight == 0.dp) 0.dp else BUTTON_FADE + buttonHeight + BUTTON_MARGIN + bottomInset
        FormColumnLayout(Modifier.padding(padding.withoutBottom()).then(modifier), scroll, bottom = maxOf(fade, 32.dp + bottomInset), fade = fade, content = content)
    }
}

/** The search of the settings: a pill, and a round button of its height that clears it, as on Create (R3.1). */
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
        val clear = stringResource(R.string.action_clear)
        WithTooltip(clear) {
            FilledTonalIconButton(onClick = onClear, enabled = query.isNotEmpty(), shape = AppShapes.Control, modifier = Modifier.size(FIELD_HEIGHT)) {
                Icon(Icons.Filled.Close, contentDescription = clear)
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
