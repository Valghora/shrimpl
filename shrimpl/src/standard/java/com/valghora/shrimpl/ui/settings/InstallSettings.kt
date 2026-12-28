package com.valghora.shrimpl.ui.settings

import androidx.compose.material3.MaterialTheme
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
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.BadgeColors
import com.valghora.shrimpl.ui.common.DropdownItem
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.SettingsSection
import com.valghora.shrimpl.ui.common.StatusButton
import com.valghora.shrimpl.ui.common.Tone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The Installation section of Settings (docs/SHRIMPL_SPEC.md R6.2): how web apps are installed, the access a method needs, and Find installed apps (R11.6). */
@Composable
fun InstallSection(messages: MessageState) {
    val context = LocalContext.current
    val model = viewModel { InstallSettingsViewModel(context.container) }
    val method by model.installMethod.collectAsStateWithLifecycle()
    SettingsSection(stringResource(R.string.settings_install), R.drawable.ic_section_install) {
        DropdownItem(
            stringResource(R.string.install_method),
            method,
            model.installMethods.map { it to stringResource(methodLabel(it)) },
            model::selectMethod,
            summary = stringResource(methodDetail(method)),
        )
        when (method) {
            InstallMethod.SESSION -> Unit
            InstallMethod.SHEVERY -> AccessItem(R.string.request_shevery, R.string.request_shevery_detail, R.string.request_shevery_failed, model.access(method)) {
                model.requestAccess(InstallMethod.SHEVERY)
            }
            InstallMethod.ROOT -> AccessItem(R.string.request_root, null, R.string.request_root_failed, model.access(method)) {
                model.requestAccess(InstallMethod.ROOT)
            }
        }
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
}

/**
 * "Request Root" or "Request Shizuku" (R6.2): a Request button that turns into Success (success tone), or
 * Retry (error tone) with the failure described below the title. [detail], when set, describes the
 * Request before it succeeds. The button keeps one size in every
 * state, so it doesn't move.
 */
@Composable
private fun AccessItem(title: Int, detail: Int?, failed: Int, state: StateFlow<InstallSettingsViewModel.Access>, onRequest: () -> Unit) {
    val access by state.collectAsStateWithLifecycle()
    val (background, content) = when (access) {
        InstallSettingsViewModel.Access.GRANTED -> Tone.SUCCESS.badge
        InstallSettingsViewModel.Access.FAILED -> Tone.ERROR.badge
        else -> BadgeColors(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
    }
    val request = stringResource(R.string.action_request_access)
    val success = stringResource(R.string.access_success)
    val retry = stringResource(R.string.action_retry)
    SettingsItem(
        stringResource(title),
        summary = when (access) {
            InstallSettingsViewModel.Access.NOT_REQUESTED, InstallSettingsViewModel.Access.REQUESTING -> detail?.let { stringResource(it) }
            InstallSettingsViewModel.Access.FAILED -> stringResource(failed)
            InstallSettingsViewModel.Access.GRANTED -> null
        },
        summaryColor = if (access == InstallSettingsViewModel.Access.FAILED) Tone.ERROR.text else null,
        trailing = {
            StatusButton(
                label = when (access) {
                    InstallSettingsViewModel.Access.GRANTED -> success
                    InstallSettingsViewModel.Access.FAILED -> retry
                    else -> request
                },
                labels = listOf(request, success, retry),
                busy = access == InstallSettingsViewModel.Access.REQUESTING,
                busyDescription = stringResource(title),
                container = background,
                content = content,
                onClick = onRequest,
            )
        },
    )
}

private fun methodLabel(method: InstallMethod) = when (method) {
    InstallMethod.SESSION -> R.string.install_session
    InstallMethod.SHEVERY -> R.string.install_shevery
    InstallMethod.ROOT -> R.string.install_root
}

private fun methodDetail(method: InstallMethod) = when (method) {
    InstallMethod.SESSION -> R.string.install_session_detail
    InstallMethod.SHEVERY -> R.string.install_shevery_detail
    InstallMethod.ROOT -> R.string.install_root_detail
}

/** The install method and its access (docs/SHRIMPL_SPEC.md R6.2). */
class InstallSettingsViewModel(private val container: AppContainer) : ViewModel() {
    val installMethod: StateFlow<InstallMethod> = container.settings.installMethod

    /** The install methods this build offers (R6.2, R12.8). */
    val installMethods: List<InstallMethod> = container.installMethods.methods

    /** Where a root or Shevery access request stands (the Request Access button's states). */
    enum class Access { NOT_REQUESTED, REQUESTING, GRANTED, FAILED }

    // Shevery can be checked without a prompt, so a permission granted earlier shows as Success.
    private val access = installMethods.associateWith { method ->
        MutableStateFlow(if (container.installMethods.isGranted(method)) Access.GRANTED else Access.NOT_REQUESTED)
    }

    /** Where [method]'s access request stands; only for a method in [installMethods]. */
    fun access(method: InstallMethod): StateFlow<Access> = access.getValue(method)

    /** Picks how web apps are installed; root and Shevery access are requested with [requestAccess]. */
    fun selectMethod(method: InstallMethod) = container.settings.setInstallMethod(method)

    private val _finding = MutableStateFlow(false)

    /** Whether [findApps] is looking. */
    val finding: StateFlow<Boolean> = _finding.asStateFlow()

    /** Adds the installed web apps that are missing from My Apps (R11.6), and says how many in [messages]. */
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

    /** Asks for root (the root manager's prompt) or Shevery (its permission dialog). */
    fun requestAccess(method: InstallMethod) {
        val state = access[method] ?: return
        if (method == InstallMethod.SESSION) return
        viewModelScope.launch {
            state.value = Access.REQUESTING
            state.value = if (container.installMethods.requestAccess(method)) Access.GRANTED else Access.FAILED
        }
    }
}
