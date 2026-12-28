package com.valghora.shrimpl.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.StatusButton
import com.valghora.shrimpl.ui.common.Tone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Find installed apps (docs/SHRIMPL_SPEC.md R11.6), whose result shows in [messages]. */
@Composable
fun FindAppsItem(messages: MessageState) {
    val context = LocalContext.current
    val model = viewModel { FindAppsViewModel(context.container) }
    val finding by model.finding.collectAsStateWithLifecycle()
    val title = stringResource(R.string.find_apps)
    val find = stringResource(R.string.action_find)
    SettingsItem(
        title,
        summary = stringResource(R.string.find_apps_detail),
        trailing = {
            StatusButton(
                find, listOf(find), busy = finding, busyDescription = title, container = Tone.INFO.badge.container, content = Tone.INFO.badge.content,
                onClick = { model.findApps(messages) },
            )
        },
    )
}

/** Looks for installed web apps that My Apps doesn't have (docs/SHRIMPL_SPEC.md R11.6). */
class FindAppsViewModel(private val container: AppContainer) : ViewModel() {
    private val _finding = MutableStateFlow(false)

    /** Whether [findApps] is looking. */
    val finding: StateFlow<Boolean> = _finding.asStateFlow()

    /** Adds the installed web apps that are missing from My Apps, and says how many in [messages]. */
    fun findApps(messages: MessageState) {
        if (_finding.value) return
        _finding.value = true
        viewModelScope.launch {
            val found = try {
                container.recovery.findMissing()
            } finally {
                _finding.value = false
            }
            messages.show(
                if (found == 0) {
                    AppMessage(Tone.INFO) { it.getString(R.string.find_apps_none) }
                } else {
                    AppMessage(Tone.SUCCESS) { it.getQuantityString(R.plurals.find_apps_found, found, found) }
                },
            )
        }
    }
}
