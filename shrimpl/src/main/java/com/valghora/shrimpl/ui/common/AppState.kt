package com.valghora.shrimpl.ui.common

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.valghora.shrimpl.R

/**
 * What a web app needs, as Home's rows, tiles and menus and the edit page's menu show it
 * (docs/SHRIMPL_SPEC.md R2.2, R2.3, R2.6, R11.7). One state picks the status accessibility services
 * hear, the tile's badge, the row's button and the first menu item, so they can't disagree.
 */
enum class AppState(
    /** What accessibility services hear as the row's or tile's state; null: nothing to say. */
    @StringRes val status: Int?,
    /** The tile's badge and the row button's symbol. */
    val icon: ImageVector?,
    val tone: Tone?,
    /** The row button's tooltip and tap label, taking the app's name. */
    @StringRes val buttonLabel: Int?,
    /** The pending action's menu item, listed first. */
    @StringRes val menuLabel: Int?,
) {
    /** Built by another Shrimpl on this device, which alone can change it until Migrate builds it here (R11.14). */
    MIGRATE(R.string.status_migrate, MigrateIcon, Tone.INFO, R.string.action_migrate_app, R.string.action_migrate),

    /** Made by a plugin that can't be used now, so it can be opened, edited and removed, but not built (R17.10). */
    PLUGIN(R.string.status_plugin, PluginIcon, Tone.CAUTION, R.string.action_plugin_app, null),

    /** Installed but signed with another key: it can only be fixed (uninstalled, then rebuilt) or removed. */
    FIX(R.string.status_fix_required, Symbols.Build, Tone.ERROR, R.string.action_fix_app, R.string.action_fix),

    /** Not installed: Reinstall builds it again from its record. */
    REINSTALL(R.string.home_not_installed, ReplayIcon, Tone.CAUTION, R.string.action_reinstall_app, R.string.action_reinstall),

    /** Installed and built with an older template than the bundled one (R11.4): Update rebuilds it. */
    UPDATE(R.string.status_update_ready, UpdateIcon, Tone.SUCCESS, R.string.action_update_app, R.string.action_update),

    /** Installed, with changes a restore left for its next build (R11.12), which Rebuild makes. */
    REBUILD(R.string.status_rebuild_ready, RebuildIcon, Tone.SUCCESS, R.string.action_rebuild_app, R.string.action_rebuild),

    /** Installed and up to date. */
    NONE(null, null, null, null, null),
    ;

    companion object {
        /**
         * The state of an app [installed] or not, [elsewhere] (another Shrimpl's, so installed), [away] (a plugin's that can't be used), [locked] (signed with another key, so
         * installed), with an [updateAvailable] and with changes that are [waiting]. Precedence: Migrate, then the plugin, then Fix, then Reinstall, then
         * Update, then Rebuild, as each of them builds the changes too.
         */
        fun of(locked: Boolean, installed: Boolean, updateAvailable: Boolean, waiting: Boolean, elsewhere: Boolean = false, away: Boolean = false): AppState = when {
            elsewhere -> MIGRATE
            away -> PLUGIN
            locked -> FIX
            !installed -> REINSTALL
            updateAvailable -> UPDATE
            waiting -> REBUILD
            else -> NONE
        }
    }
}

/** What an app's menu items and its row button do. [edit], [migrate] and [plugin] are null on the edit page, whose menu has none of them. */
class AppActions(
    val open: () -> Unit,
    val edit: (() -> Unit)?,
    val rebuild: () -> Unit,
    val uninstall: () -> Unit,
    val fix: () -> Unit,
    val remove: () -> Unit,
    val migrate: (() -> Unit)? = null,
    val plugin: (() -> Unit)? = null,
) {
    /** What [state]'s pending action does: Migrate migrates; Fix fixes; Reinstall, Update and Rebuild build again; [plugin] tells of the plugin. Null for [AppState.NONE]. */
    fun pending(state: AppState): (() -> Unit)? = when (state) {
        AppState.MIGRATE -> migrate
        AppState.PLUGIN -> plugin
        AppState.FIX -> fix
        AppState.REINSTALL, AppState.UPDATE, AppState.REBUILD -> rebuild
        AppState.NONE -> null
    }
}

/**
 * The menu of an app in a window of Shrimpl's (R2.2), where there is nothing to build: Open, Edit, Add shortcut while the
 * launcher takes one ([addShortcut] isn't null), and Remove.
 */
fun windowMenu(actions: AppActions, addShortcut: (() -> Unit)?): List<Pair<Int, () -> Unit>> = buildList {
    add(R.string.action_open to actions.open)
    actions.edit?.let { add(R.string.action_edit to it) }
    addShortcut?.let { add(R.string.action_add_shortcut to it) }
    add(R.string.action_remove to actions.remove)
}

/**
 * An app's menu (R2.2, R2.3, R11.7): its pending action first (Migrate, Fix, Reinstall, Update or Rebuild), then Open,
 * Edit, Rebuild and Uninstall or Remove, as they apply. An app signed with another key offers only Fix,
 * Edit and Remove, and another Shrimpl's no Edit, as what is saved here wouldn't reach it. [installed] null (not checked yet, on the edit page) offers Rebuild and Remove.
 */
fun appMenu(state: AppState, installed: Boolean?, actions: AppActions): List<Pair<Int, () -> Unit>> = buildList {
    val pending = actions.pending(state)
    if (state.menuLabel != null && pending != null) add(state.menuLabel to pending)
    if (installed == true && state != AppState.FIX) add(R.string.action_open to actions.open)
    if (state != AppState.MIGRATE) actions.edit?.let { add(R.string.action_edit to it) }
    if (state == AppState.NONE) add(R.string.action_rebuild to actions.rebuild)
    if (installed == true && state != AppState.FIX) {
        add(R.string.action_uninstall to actions.uninstall)
    } else {
        add(R.string.action_remove to actions.remove)
    }
}
