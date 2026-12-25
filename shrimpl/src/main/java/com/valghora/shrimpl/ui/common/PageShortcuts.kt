package com.valghora.shrimpl.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What Ctrl+F and Ctrl+S do on the page that is open (docs/SHRIMPL_SPEC.md R1.1). The activity gets the keys wherever the
 * focus is, but not under a dialog, popup, sheet or menu, whose own window has them.
 */
class PageShortcuts {
    private var open: PageKeys? = null

    /** Whether the open page has a search to go to. */
    fun search(): Boolean = open.run { this != null && search() }

    /** Whether the open page can be saved. */
    fun save(): Boolean = open.run { this != null && save() }

    internal fun take(page: PageKeys) {
        open = page
    }

    /** Leaves the keys to a page that has taken them since [page] did, as while one slides in over the other. */
    internal fun leave(page: PageKeys) {
        if (open === page) open = null
    }
}

/** What the keys do on one page; each says whether it has a use for its key. */
internal class PageKeys(val search: () -> Boolean, val save: () -> Boolean)

val LocalPageShortcuts = staticCompositionLocalOf { PageShortcuts() }

/** Gives the page this is on its keys, for as long as it shows: [onSearch] goes to its search and [onSave] saves, unless it says there is nothing to save. */
@Composable
fun PageShortcutKeys(onSearch: () -> Unit, onSave: () -> Boolean) {
    val shortcuts = LocalPageShortcuts.current
    val search by rememberUpdatedState(onSearch)
    val save by rememberUpdatedState(onSave)
    DisposableEffect(shortcuts) {
        val keys = PageKeys({ search(); true }, { save() })
        shortcuts.take(keys)
        onDispose { shortcuts.leave(keys) }
    }
}
