package com.valghora.shrimpl.ui.interrupted

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.SavedWork
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.RecoveredAppsConfirmation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The new images of each app of a saved run, by app ID and file name. */
typealias SavedImages = Map<String, Map<String, ByteArray>>

/**
 * The builds that ended with Shrimpl's last process (docs/SHRIMPL_SPEC.md R11.13), shown one after another. One whose
 * apps are all installed has nothing to say: they are in the list. [goesOn]: the page a build was started from shows it
 * itself, as the rebuild page does (R11.11), which returns true.
 */
class InterruptedViewModel(container: AppContainer, goesOn: (SavedWork, SavedImages) -> Boolean) : ViewModel() {
    val build = BuildController(container, viewModelScope)

    init {
        viewModelScope.launch {
            for (work in container.work.interrupted()) {
                val images = work.apps.associate { it.appId to container.work.imagesOf(work.id, it.appId) }
                if (goesOn(work, images)) continue
                val nothingToSay = work.apps.all { it.progress == SavedApp.Progress.DONE }
                if (nothingToSay || !build.restore(work, images)) {
                    container.work.finish(work.id, job = null)
                    continue
                }
                // The state on screen follows the controller's own a moment later.
                build.state.first { it != null }
                build.state.first { it == null }
            }
        }
    }
}

/** The end of the builds in [model], over whatever screen Shrimpl shows. */
@Composable
fun InterruptedBuilds(model: InterruptedViewModel) {
    val context = LocalContext.current
    val state by model.build.state.collectAsStateWithLifecycle()
    RecoveredAppsConfirmation(model.build)
    state?.let { BuildSheet(it, model.build, onOpen = { app -> InstalledApps.open(context, app) }) }
}
