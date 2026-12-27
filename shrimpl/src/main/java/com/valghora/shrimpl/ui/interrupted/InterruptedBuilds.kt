package com.valghora.shrimpl.ui.interrupted

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.build.SavedImages
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.SavedWork
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.ui.common.BackupReminder
import com.valghora.shrimpl.ui.common.BackupReminderDialog
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.BuildSheets
import com.valghora.shrimpl.ui.common.LocalBuildSheets
import com.valghora.shrimpl.ui.common.RecoveredAppsConfirmation
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** The page a build is asked for on, which shows its end itself instead of [InterruptedBuilds], as the rebuild page does (R11.11). */
interface AskingPage {
    /** Whether this page outlived the process that did [work] for it, and still waits to hear what became of it. */
    fun asked(work: SavedWork): Boolean

    /** Shows how [work], which it [asked] for, ended; false when there is nothing to show. */
    fun goesOn(work: SavedWork, images: SavedImages): Boolean

    /** What it [asked] for has been looked for, so it can go on. */
    fun looked()

    /** Returns once the page is closed. */
    suspend fun closed()
}

/**
 * The builds whose end the user hasn't closed (docs/SHRIMPL_SPEC.md R11.13), as Shrimpl's process ended or its window was
 * closed, shown one after another. One whose apps are all installed has nothing to say: they are in the list. [page]
 * shows its own first, and the others wait until it and the window's other [sheets] are closed.
 */
class InterruptedViewModel(private val container: AppContainer, private val page: AskingPage?) : ViewModel() {
    val sheets = BuildSheets()
    val backupReminder = BackupReminder(container.settings)
    val build = BuildController(container, viewModelScope).apply { onInstalled = { backupReminder.created() } }

    /** Runs until each of the builds has been shown and closed. */
    val showing: Job = viewModelScope.launch {
        val screen = viewModelScope.coroutineContext.job
        val work = container.work
        var next = page?.let { ofPage(it, screen) }
        while (true) {
            nothingShows()
            val found = next ?: work.interrupted(screen) ?: break
            next = null
            // Finding out took a moment, in which the user can have started something, also a build of the same app.
            nothingShows()
            val images = work.imagesOf(found)
            val now = work.current(found.id) ?: continue
            if (now.apps.all { it.progress == SavedApp.Progress.DONE } || !build.restore(now, images)) {
                work.finish(now.id, job = null)
                continue
            }
            // The state on screen follows the controller's own a moment later.
            build.state.first { it != null }
            build.state.first { it == null }
        }
        // The first app can be one that Android installed without Shrimpl, or the question about it is still unanswered.
        backupReminder.created()
    }

    /** Has [page] show what became of the build it waits for. Returns that build if the page has been opened anew since, which asks instead. */
    private suspend fun ofPage(page: AskingPage, screen: Job): SavedWork? {
        val work = container.work
        val found = work.interrupted(screen, page::asked)
        var other = found
        if (found != null) {
            val images = work.imagesOf(found)
            // Last, as nothing suspends from here on: the run and the page are what they were asked for.
            val now = work.current(found.id)
            if (now != null && now.apps.isNotEmpty() && page.asked(now)) {
                if (!page.goesOn(now, images)) work.finish(now.id, job = null)
                other = null
            }
        }
        page.looked()
        return other
    }

    private suspend fun nothingShows() {
        page?.closed()
        sheets.awaitNone()
        // It can have been opened over the sheet.
        page?.closed()
    }
}

/** The end of the builds in [model], over whatever screen Shrimpl shows. [onBackUpKey] opens the signing key's settings. */
@Composable
fun InterruptedBuilds(model: InterruptedViewModel, onBackUpKey: () -> Unit) {
    val context = LocalContext.current
    val state by model.build.state.collectAsStateWithLifecycle()
    val backupReminder by model.backupReminder.showing.collectAsStateWithLifecycle()
    RecoveredAppsConfirmation(model.build)
    CompositionLocalProvider(LocalBuildSheets provides null) {
        state?.let { BuildSheet(it, model.build, onOpen = { app -> InstalledApps.open(context, app) }) }
        if (backupReminder && state == null) BackupReminderDialog(model.backupReminder, onBackUp = onBackUpKey, onNotNow = {})
    }
}
