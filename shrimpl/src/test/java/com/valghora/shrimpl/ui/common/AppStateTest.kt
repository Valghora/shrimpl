package com.valghora.shrimpl.ui.common

import com.valghora.shrimpl.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** One state for Home and the edit page (R2.2, R2.3, R2.6, R11.7): its precedence, button and menu. */
class AppStateTest {
    private val calls = mutableListOf<String>()
    private val home = actions(edit = true)
    private val editPage = actions(edit = false)

    private fun actions(edit: Boolean) = AppActions(
        open = { calls += "open" },
        edit = if (edit) ({ calls += "edit" }) else null,
        rebuild = { calls += "rebuild" },
        uninstall = { calls += "uninstall" },
        fix = { calls += "fix" },
        remove = { calls += "remove" },
        migrate = if (edit) ({ calls += "migrate" }) else null,
    )

    private fun labels(state: AppState, installed: Boolean?, actions: AppActions) = appMenu(state, installed, actions).map { it.first }

    @Test
    fun precedenceIsMigrateThenPluginThenFixThenReinstallThenUpdateThenRebuild() {
        assertSame(AppState.MIGRATE, AppState.of(locked = true, installed = true, updateAvailable = true, waiting = true, elsewhere = true, away = true))
        assertSame(AppState.PLUGIN, AppState.of(locked = true, installed = false, updateAvailable = true, waiting = true, away = true))
        for (installed in listOf(true, false)) {
            for (update in listOf(true, false)) {
                assertSame(AppState.FIX, AppState.of(locked = true, installed = installed, updateAvailable = update, waiting = update))
            }
            assertSame(AppState.REINSTALL, AppState.of(locked = false, installed = false, updateAvailable = true, waiting = true))
        }
        assertSame(AppState.UPDATE, AppState.of(locked = false, installed = true, updateAvailable = true, waiting = true))
        assertSame(AppState.REBUILD, AppState.of(locked = false, installed = true, updateAvailable = false, waiting = true))
        assertSame(AppState.NONE, AppState.of(locked = false, installed = true, updateAvailable = false, waiting = false))
    }

    @Test
    fun eachStateHasItsStatusBadgeAndButton() {
        assertEquals(R.string.status_fix_required, AppState.FIX.status)
        assertEquals(Tone.ERROR, AppState.FIX.tone)
        assertEquals(R.string.action_fix_app, AppState.FIX.buttonLabel)
        assertEquals(R.string.home_not_installed, AppState.REINSTALL.status)
        assertSame(ReplayIcon, AppState.REINSTALL.icon)
        assertEquals(Tone.CAUTION, AppState.REINSTALL.tone)
        assertEquals(R.string.status_update_ready, AppState.UPDATE.status)
        assertSame(UpdateIcon, AppState.UPDATE.icon)
        assertEquals(Tone.SUCCESS, AppState.UPDATE.tone)
        assertEquals(R.string.status_rebuild_ready, AppState.REBUILD.status)
        assertSame(RebuildIcon, AppState.REBUILD.icon)
        assertEquals(Tone.SUCCESS, AppState.REBUILD.tone)
        with(AppState.NONE) { listOf(status, icon, tone, buttonLabel, menuLabel).forEach(::assertNull) }
    }

    @Test
    fun pendingFixesOrRebuilds() {
        home.pending(AppState.MIGRATE)?.invoke()
        home.pending(AppState.FIX)?.invoke()
        home.pending(AppState.REINSTALL)?.invoke()
        home.pending(AppState.UPDATE)?.invoke()
        home.pending(AppState.REBUILD)?.invoke()
        assertEquals(listOf("migrate", "fix", "rebuild", "rebuild", "rebuild"), calls)
        assertNull(home.pending(AppState.NONE))
    }

    @Test
    fun homeMenus() {
        // R11.14: what is saved here doesn't reach an app of another Shrimpl's, so it has no Edit.
        assertEquals(listOf(R.string.action_migrate, R.string.action_open, R.string.action_uninstall), labels(AppState.MIGRATE, true, home))
        assertEquals(listOf(R.string.action_fix, R.string.action_edit, R.string.action_remove), labels(AppState.FIX, true, home))
        assertEquals(listOf(R.string.action_reinstall, R.string.action_edit, R.string.action_remove), labels(AppState.REINSTALL, false, home))
        assertEquals(
            listOf(R.string.action_update, R.string.action_open, R.string.action_edit, R.string.action_uninstall),
            labels(AppState.UPDATE, true, home),
        )
        assertEquals(
            listOf(R.string.action_rebuild, R.string.action_open, R.string.action_edit, R.string.action_uninstall),
            labels(AppState.REBUILD, true, home),
        )
        assertEquals(
            listOf(R.string.action_open, R.string.action_edit, R.string.action_rebuild, R.string.action_uninstall),
            labels(AppState.NONE, true, home),
        )
    }

    @Test
    fun editPageMenusLeaveOutEdit() {
        assertEquals(listOf(R.string.action_fix, R.string.action_remove), labels(AppState.FIX, true, editPage))
        assertEquals(listOf(R.string.action_reinstall, R.string.action_remove), labels(AppState.REINSTALL, false, editPage))
        assertEquals(listOf(R.string.action_open, R.string.action_rebuild, R.string.action_uninstall), labels(AppState.NONE, true, editPage))
        // Not checked yet: nothing that needs to know whether it is installed.
        assertEquals(listOf(R.string.action_rebuild, R.string.action_remove), labels(AppState.NONE, null, editPage))
    }

    @Test
    fun menuItemsRunTheirActions() {
        appMenu(AppState.NONE, true, home).forEach { it.second() }
        assertEquals(listOf("open", "edit", "rebuild", "uninstall"), calls)
        calls.clear()
        appMenu(AppState.FIX, true, home).forEach { it.second() }
        assertEquals(listOf("fix", "edit", "remove"), calls)
    }
}
