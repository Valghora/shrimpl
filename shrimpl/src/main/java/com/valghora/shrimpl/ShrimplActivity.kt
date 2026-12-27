package com.valghora.shrimpl

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.NavKey
import com.valghora.shrimpl.data.AppScreen
import com.valghora.shrimpl.data.ChangelogNotes
import com.valghora.shrimpl.ui.CreateKey
import com.valghora.shrimpl.ui.EditKey
import com.valghora.shrimpl.ui.edit.EditRequest
import com.valghora.shrimpl.ui.SettingsKey
import com.valghora.shrimpl.ui.ShrimplNavigation
import com.valghora.shrimpl.ui.common.ChangelogSheet
import com.valghora.shrimpl.ui.common.LocalSharingScreen
import com.valghora.shrimpl.ui.backup.BackupPage
import com.valghora.shrimpl.ui.backup.BackupViewModel
import com.valghora.shrimpl.ui.common.LocalBuildSheets
import com.valghora.shrimpl.ui.common.LocalMessages
import com.valghora.shrimpl.ui.common.LocalPageShortcuts
import com.valghora.shrimpl.ui.common.PageShortcuts
import com.valghora.shrimpl.ui.interrupted.InterruptedBuilds
import com.valghora.shrimpl.ui.interrupted.InterruptedViewModel
import com.valghora.shrimpl.ui.rebuild.RebuildPage
import com.valghora.shrimpl.ui.rebuild.RebuildViewModel
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import com.valghora.shrimpl.ui.theme.isDark
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Shrimpl's single activity. It never opts out of recreation (no android:configChanges): state is
 * kept in saved state and ViewModels instead (R1.1).
 */
class ShrimplActivity : ComponentActivity() {
    /**
     * The pages keyboard shortcuts, notifications and web apps open. A channel holds one sent before the
     * screen collects it (a notification opening Shrimpl), and hands each to it once.
     */
    private val pages = Channel<NavKey>(capacity = Channel.BUFFERED)

    /** The rebuild page a web app opened (R11.11), over whatever screen shows. */
    private val rebuild: RebuildViewModel by viewModels {
        viewModelFactory { initializer { RebuildViewModel(container, createSavedStateHandle()) } }
    }

    /** Backing up and restoring apps (R11.12), over whatever screen shows. */
    private val backup: BackupViewModel by viewModels {
        viewModelFactory { initializer { BackupViewModel(container, application.contentResolver, createSavedStateHandle()) } }
    }

    /** The builds whose end hasn't been seen (R11.13), over whatever screen shows. */
    private val interrupted: InterruptedViewModel by viewModels {
        val page = rebuild
        viewModelFactory { initializer { InterruptedViewModel(container, page) } }
    }

    /** What Ctrl+F and Ctrl+S do on the page that is open (R1.1). */
    private val shortcuts = PageShortcuts()

    /** Whether the window shares the screen (snapped, split screen, a desktop window), which sets when two panes show (R1.1). */
    private val sharingScreen = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        sharingScreen.value = isInMultiWindowMode
        if (savedInstanceState == null) handlePageIntent(intent)
        setContent {
            val theme by container.settings.theme.collectAsStateWithLifecycle()
            val dark = theme.isDark()
            // Transparent system bars with icons for the app's own theme (which can differ from the
            // device's): the screens' body color shows through, and Android adds no contrast scrim
            // behind the 3-button navigation bar, as it does for the automatic style.
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            ShrimplTheme(theme) {
                CompositionLocalProvider(
                    LocalSharingScreen provides sharingScreen.value,
                    LocalMessages provides backup.messages,
                    LocalPageShortcuts provides shortcuts,
                    LocalBuildSheets provides interrupted.sheets,
                ) {
                    ShrimplNavigation(pages.receiveAsFlow(), onBackup = backup::start)
                    RebuildPage(rebuild, onLeave = { moveTaskToBack(true) })
                    BackupPage(backup, onLeave = { moveTaskToBack(true) })
                    InterruptedBuilds(interrupted, onBackUpKey = { pages.trySend(SettingsKey) })
                    // R14.7: the Changelog after an update, once, over whatever screen opened first.
                    val unseen by container.changelogNotes.pending.collectAsStateWithLifecycle()
                    if (unseen) {
                        val releases = remember { ChangelogNotes.releases(this) }
                        ChangelogSheet(releases, BuildConfig.VERSION_NAME, container.changelogNotes::dismiss)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePageIntent(intent)
    }

    /**
     * Opens the page an intent asks for: Settings from the update notification (docs/SHRIMPL_SPEC.md
     * R14.5), whose Update action goes through UpdateActionActivity instead, or a page a web app was let
     * open (R11.11, R11.12). Any app can send this activity an intent through the launcher entries, so none may
     * start an update, and a web app's page opens only for the token of an [AppScreen] Shrimpl made.
     */
    private fun handlePageIntent(intent: Intent) {
        when (intent.action) {
            ACTION_SHOW_UPDATES -> pages.trySend(SettingsKey)
            ACTION_OPEN_SCREEN -> {
                val token = intent.getStringExtra(EXTRA_SCREEN) ?: return
                when (val screen = container.appScreens.take(token)) {
                    is AppScreen.Rebuild -> rebuild.open(screen.appId, screen.changes)
                    is AppScreen.Edit -> pages.trySend(EditKey(screen.appId, EditRequest(token, screen.headerColor)))
                    is AppScreen.Backup -> backup.open(screen.restore, screen.shrimpl)
                    null -> Unit
                }
            }
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        sharingScreen.value = isInMultiWindowMode
    }

    /** Ctrl+N: new web app. Ctrl+,: settings. Ctrl+F and Ctrl+S: what the open page does with them. They work wherever focus is. */
    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed && event.repeatCount == 0) {
            val done = when (keyCode) {
                KeyEvent.KEYCODE_N -> pages.trySend(CreateKey).isSuccess
                KeyEvent.KEYCODE_COMMA -> pages.trySend(SettingsKey).isSuccess
                KeyEvent.KEYCODE_F -> shortcuts.search()
                KeyEvent.KEYCODE_S -> shortcuts.save()
                else -> false
            }
            if (done) return true
        }
        return super.onKeyShortcut(keyCode, event)
    }

    /** Lists the shortcuts in the system's keyboard shortcuts helper (Meta+/). */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data += KeyboardShortcutGroup(
            getString(R.string.app_name),
            listOf(
                KeyboardShortcutInfo(getString(R.string.action_new_web_app), KeyEvent.KEYCODE_N, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.settings_title), KeyEvent.KEYCODE_COMMA, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.action_search), KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.action_save), KeyEvent.KEYCODE_S, KeyEvent.META_CTRL_ON),
                // The Menu key does the same, but not every keyboard has one.
                KeyboardShortcutInfo(getString(R.string.action_show_options), KeyEvent.KEYCODE_F10, KeyEvent.META_SHIFT_ON),
            ),
        )
    }

    companion object {
        /** The update notification opens Settings (R14.5). */
        const val ACTION_SHOW_UPDATES = "com.valghora.shrimpl.action.SHOW_UPDATES"

        /** A web app opens the page that [EXTRA_SCREEN]'s token stands for (R11.11). */
        const val ACTION_OPEN_SCREEN = "com.valghora.shrimpl.action.OPEN_SCREEN"
        const val EXTRA_SCREEN = "screen"
    }
}
