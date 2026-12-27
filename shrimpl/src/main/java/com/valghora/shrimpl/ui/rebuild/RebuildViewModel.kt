package com.valghora.shrimpl.ui.rebuild

import android.content.res.Resources
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.core.backend.SavedWork
import com.valghora.shrimpl.build.SavedImages
import com.valghora.shrimpl.ui.interrupted.AskingPage
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.request
import com.valghora.shrimpl.core.profile.ProfileValidator
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.BuildActions
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.common.Tone
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The rebuild page a web app opens from its Settings (docs/SHRIMPL_SPEC.md R11.11): asks, then rebuilds
 * the app with the changes that waited there. They reach the app's record only once the rebuild is
 * installed, so turned down or failed, the app still holds them. The page asked for is in [saved], so it
 * outlives Shrimpl's process, and then shows how the build ended ([goesOn]), or asks again when there was none.
 * Until that is known ([looked]) it shows nothing: a rebuild chosen meanwhile would show in two places.
 */
class RebuildViewModel(private val container: AppContainer, private val saved: SavedStateHandle) : ViewModel(), AskingPage {
    val build = BuildController(container, viewModelScope)

    private val asked = saved.getStateFlow<String?>(KEY_APP, null)

    /** The page outlived Shrimpl's process, and what became of its build isn't known yet. */
    private val looking = MutableStateFlow(asked.value != null)

    /** What the page shows; null while it is closed. */
    val state: StateFlow<BuildState?> = combine(asked, build.state, looking) { appId, building, looking ->
        building ?: if (looking) null else question(appId)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun question(appId: String?) = appId?.let(container.store::get)?.let { BuildState.Confirming(it.profile.name) }

    private val _left = Channel<Unit>(Channel.CONFLATED)

    /** The page closed without a rebuild: the app it was opened from comes back. */
    val left: Flow<Unit> = _left.receiveAsFlow()

    private val _refused = Channel<AppMessage>(Channel.CONFLATED)

    /** Rebuild was selected, but the changes no longer fit the app: why, for the screen under the page, which closed. */
    val refused: Flow<AppMessage> = _refused.receiveAsFlow()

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
        // The app asks anew: what became of an earlier build shows once the page is closed.
        looking.value = false
        saved[KEY_CHANGES] = changes.encode()
        saved[KEY_APP] = appId
    }

    override fun asked(work: SavedWork) = looking.value && work.alone && work.apps.single().appId == asked.value

    override fun goesOn(work: SavedWork, images: SavedImages): Boolean = build.restore(work, images)

    override fun looked() {
        looking.value = false
    }

    override suspend fun closed() {
        combine(asked, build.state) { appId, building -> building ?: question(appId) }.first { it == null }
    }

    /** Rebuild was selected: builds the app with the changes. */
    fun confirm() {
        val appId = asked.value ?: return
        val record = container.store.get(appId) ?: return refuse { it.getString(R.string.edit_missing) }
        val changes = RebuildChanges.decode(saved[KEY_CHANGES])
        fun changed(record: WebAppRecord) = changes?.applyTo(record.profile)?.takeIf { ProfileValidator.validate(it).isEmpty() }
        // The provider checked them (R11.11); the record can have changed since.
        val profile = changed(record) ?: return refuse { it.getString(R.string.rebuild_page_outdated, record.profile.name) }
        build.start(BuildOrder.again(record) { now -> now.request(changed(now) ?: profile) })
    }

    /** What the page's buttons do: the build's, except that the page closes with it. */
    val actions: BuildActions = object : BuildActions by build {
        /** While the page asks, it closes; during the build, that is stopped first (R6.5). */
        override fun cancel() = if (build.state.value == null) leave() else build.cancel()

        override fun dismiss() = if (build.state.value is BuildState.Done) finished() else build.dismiss()
    }

    /** The rebuilt app is open again: the page is done. */
    fun finished() {
        saved[KEY_APP] = null
        build.dismiss()
    }

    private fun leave() {
        // finished() already closed it: the app is open.
        if (asked.value == null) return
        saved[KEY_APP] = null
        _left.trySend(Unit)
    }

    private fun refuse(why: (Resources) -> String) {
        saved[KEY_APP] = null
        _refused.trySend(AppMessage(Tone.ERROR, text = why))
    }

    private companion object {
        const val KEY_APP = "rebuild_app"
        const val KEY_CHANGES = "rebuild_changes"
    }
}
