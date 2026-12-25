package com.valghora.shrimpl.ui.rebuild

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.core.profile.ProfileValidator
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The rebuild page a web app opens from its Settings (docs/SHRIMPL_SPEC.md R11.11): asks, then rebuilds
 * the app with the changes that waited there. They reach the app's record only once the rebuild is
 * installed, so turned down or failed, the app still holds them. The page asked for is in [saved], so it
 * outlives Shrimpl's process; a build doesn't, and the page then asks again.
 */
class RebuildViewModel(private val container: AppContainer, private val saved: SavedStateHandle) : ViewModel() {
    val build = BuildController(container, viewModelScope)

    private val asked = saved.getStateFlow<String?>(KEY_APP, null)

    /** What the page shows; null while it is closed. */
    val state: StateFlow<BuildState?> = combine(asked, build.state) { appId, building ->
        building ?: appId?.let(container.store::get)?.let { BuildState.Confirming(it.profile.name) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _left = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The page closed without a rebuild: the app it was opened from comes back. */
    val left: SharedFlow<Unit> = _left.asSharedFlow()

    init {
        // A build that ends with nothing to show was cancelled, here or on the installer's screen, or its failure was
        // closed.
        viewModelScope.launch {
            var building = false
            build.state.collect { state ->
                if (state == null && building) leave()
                building = state != null
            }
        }
    }

    /** Opens the page for [appId] with [changes]; one that is rebuilding an app stays. */
    fun open(appId: String, changes: RebuildChanges) {
        if (build.state.value is BuildState.Running) return
        build.dismiss()
        saved[KEY_CHANGES] = changes.encode()
        saved[KEY_APP] = appId
    }

    /** Rebuild was selected: builds the app with the changes. */
    fun confirm() {
        val record = asked.value?.let(container.store::get) ?: return leave()
        val profile = RebuildChanges.decode(saved[KEY_CHANGES])?.applyTo(record.profile)
        // The provider checked them (R11.11); the record can have changed since.
        if (profile == null || ProfileValidator.validate(profile).isNotEmpty()) return leave()
        build.start(BuildRequest(profile, record.iconOptions, newImages = emptyMap(), existing = record))
    }

    /** Cancel: while the page asks, it closes; during the build, that is stopped first (R6.5). */
    fun cancel() = if (build.state.value == null) leave() else build.cancel()

    /** The rebuilt app is open again: the page is done. */
    fun finished() {
        saved[KEY_APP] = null
        build.dismiss()
    }

    private fun leave() {
        // finished() already closed it: the app is open.
        if (asked.value == null) return
        saved[KEY_APP] = null
        _left.tryEmit(Unit)
    }

    private companion object {
        const val KEY_APP = "rebuild_app"
        const val KEY_CHANGES = "rebuild_changes"
    }
}
