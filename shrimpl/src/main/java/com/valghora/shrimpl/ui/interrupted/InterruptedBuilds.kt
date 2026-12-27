package com.valghora.shrimpl.ui.interrupted

import androidx.compose.runtime.Composable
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
import com.valghora.shrimpl.ui.common.RecoveredAppsConfirmation
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** The page a build is asked for on, which shows its end itself instead of [InterruptedBuilds], as the rebuild page does (R11.11). */
interface AskingPage {
    /** Whether this page outlived the process that did [work] for it. */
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
 * shows its own first, and the others wait until it is closed.
 */
class InterruptedViewModel(container: AppContainer, page: AskingPage?) : ViewModel() {
    val backupReminder = BackupReminder(container.settings)
    val build = BuildController(container, viewModelScope).apply { onInstalled = { backupReminder.created() } }

    /** Runs until each of the builds has been shown and closed. */
    val showing: Job = viewModelScope.launch {
        val screen = viewModelScope.coroutineContext.job
        val work = container.work
        if (page != null) {
            work.interrupted(screen, page::asked)?.let { if (!page.goesOn(it, work.imagesOf(it))) work.finish(it.id, job = null) }
            page.looked()
        }
        while (true) {
            page?.closed()
            val next = work.interrupted(screen) ?: break
            // Android installed it without Shrimpl, which hasn't said so to anyone.
            if (next.apps.any { !it.listed && it.progress == SavedApp.Progress.DONE }) backupReminder.created()
            if (next.apps.all { it.progress == SavedApp.Progress.DONE } || !build.restore(next, work.imagesOf(next))) {
                work.finish(next.id, job = null)
                continue
            }
            // The state on screen follows the controller's own a moment later.
            build.state.first { it != null }
            build.state.first { it == null }
        }
    }
}

/** The end of the builds in [model], over whatever screen Shrimpl shows. [onBackUpKey] opens the signing key's settings. */
@Composable
fun InterruptedBuilds(model: InterruptedViewModel, onBackUpKey: () -> Unit) {
    val context = LocalContext.current
    val state by model.build.state.collectAsStateWithLifecycle()
    val backupReminder by model.backupReminder.showing.collectAsStateWithLifecycle()
    RecoveredAppsConfirmation(model.build)
    state?.let { BuildSheet(it, model.build, onOpen = { app -> InstalledApps.open(context, app) }) }
    if (backupReminder && state == null) {
        BackupReminderDialog(
            onBackUp = {
                model.backupReminder.answered()
                onBackUpKey()
            },
            onNotNow = model.backupReminder::answered,
        )
    }
}
