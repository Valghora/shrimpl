package com.valghora.shrimpl.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.update.UpdateFrequency
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.BadgeColors
import com.valghora.shrimpl.ui.common.DropdownItem
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.StatusButton
import com.valghora.shrimpl.ui.common.SwitchItem
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.leftUnfinished
import com.valghora.shrimpl.ui.common.rememberAskForNotifications
import com.valghora.shrimpl.update.UpdateResult
import com.valghora.shrimpl.update.UpdateStatus
import com.valghora.shrimpl.update.UpdateWork
import kotlinx.coroutines.flow.StateFlow

/**
 * The items of About in a build that updates itself (docs/SHRIMPL_SPEC.md R14.3): Shrimpl's version, with the latest
 * update check and Check or Update, then whether checks count pre-release builds (R14.8) and Update check frequency: how
 * often the background check runs or Disabled. Choosing an interval or checking by hand asks for the notification
 * permission the update notification needs, once updates are allowed (R14.9). Where F-Droid updates Shrimpl there is the
 * version alone (R14.10), and where the user refused updates, Update channel under it, which brings them back and says so in
 * [messages]. [onChangelog] opens the Changelog (R14.7).
 */
@Composable
fun UpdateItems(messages: MessageState, onChangelog: () -> Unit) {
    val context = LocalContext.current
    val model = viewModel { UpdateSettingsViewModel(context.container) }
    val status by model.updateStatus.collectAsStateWithLifecycle()
    if (!model.selfUpdates || status.refused) {
        VersionOnly(onChangelog)
        if (status.refused) {
            UpdateChannelItem(onRestore = {
                model.restoreUpdates()
                messages.show(AppMessage(Tone.SUCCESS) { it.getString(R.string.update_allowed) })
            })
        }
        return
    }
    val frequency by model.updateFrequency.collectAsStateWithLifecycle()
    val preReleases by model.preReleases.collectAsStateWithLifecycle()
    val askForNotifications = rememberAskForNotifications()
    VersionItem(
        status,
        onCheck = {
            if (status.allowed) askForNotifications()
            model.checkNow()
        },
        onUpdate = model::installUpdate,
        onChangelog = onChangelog,
    )
    SwitchItem(
        stringResource(R.string.pre_releases),
        preReleases,
        model::setPreReleases,
        summary = stringResource(if (preReleases) R.string.pre_releases_on else R.string.pre_releases_off),
    )
    DropdownItem(
        stringResource(R.string.update_check),
        frequency,
        UpdateFrequency.entries.map { it to stringResource(it.label()) },
        { chosen ->
            model.setUpdateFrequency(chosen)
            if (chosen != UpdateFrequency.DISABLED && status.allowed) askForNotifications()
        },
        summary = stringResource(frequency.detail()),
    )
}

/** Says that updates are refused, with Restore to allow them again (R14.9). */
@Composable
private fun UpdateChannelItem(onRestore: () -> Unit) {
    val restore = stringResource(R.string.action_restore_updates)
    SettingsItem(
        stringResource(R.string.update_channel_title),
        summary = stringResource(R.string.update_channel_refused),
        button = {
            StatusButton(
                label = restore,
                labels = listOf(restore),
                busy = false,
                busyDescription = restore,
                container = MaterialTheme.colorScheme.secondaryContainer,
                content = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = onRestore,
            )
        },
    )
}

/**
 * Shrimpl's version as the title, the latest check's state on one line in its tone and "Select for
 * changelog" under it, and one button (R14.3): Check, Update once a release was found, Retry after a
 * failure, a spinner while something runs. The button keeps one size, so it doesn't move between
 * states. Selecting the item elsewhere opens the Changelog ([onChangelog], R14.7).
 */
@Composable
private fun VersionItem(status: UpdateStatus, onCheck: () -> Unit, onUpdate: () -> Unit, onChangelog: () -> Unit) {
    val result = status.result
    val available = (result as? UpdateResult.Available)?.release
    val neutral = BadgeColors(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
    // The install waits for an answer the user went away from, and Update brings the question back.
    val waiting = status.work == UpdateWork.INSTALLING && status.asking && leftUnfinished()
    val (state, tone) = when {
        waiting -> stringResource(R.string.step_waiting_for_you) to Tone.UPDATE
        status.work == UpdateWork.CHECKING -> stringResource(R.string.update_checking) to null
        status.work == UpdateWork.DOWNLOADING -> stringResource(R.string.update_downloading) to Tone.UPDATE
        status.work == UpdateWork.INSTALLING -> stringResource(R.string.update_installing) to Tone.UPDATE
        status.installError != null -> stringResource(R.string.update_install_failed) to Tone.ERROR
        result is UpdateResult.Available -> stringResource(R.string.update_available) to Tone.UPDATE
        result == UpdateResult.UpToDate -> stringResource(R.string.update_up_to_date) to Tone.SUCCESS
        result is UpdateResult.Failed -> stringResource(R.string.update_failed) to Tone.ERROR
        else -> stringResource(R.string.update_not_checked) to null
    }
    val check = stringResource(R.string.action_check)
    val update = stringResource(R.string.action_update)
    val retry = stringResource(R.string.action_retry)
    val (container, content) = tone?.badge ?: neutral
    SettingsItem(
        stringResource(R.string.update_current, BuildConfig.VERSION_NAME),
        summary = state,
        summaryColor = tone?.text,
        detail = stringResource(R.string.about_select_for_changelog),
        role = Role.Button,
        onClick = onChangelog,
        button = {
            StatusButton(
                label = when {
                    tone == Tone.ERROR -> retry
                    available != null -> update
                    else -> check
                },
                labels = listOf(check, update, retry),
                busy = status.work != null && !waiting,
                busyDescription = state,
                container = container,
                content = content,
                // Retry after a failed update tries the update again; after a failed check, the check.
                onClick = if (available != null) onUpdate else onCheck,
            )
        },
    )
}

private fun UpdateFrequency.label() = when (this) {
    UpdateFrequency.DISABLED -> R.string.update_frequency_disabled
    UpdateFrequency.HOUR -> R.string.update_frequency_hour
    UpdateFrequency.SIX_HOURS -> R.string.update_frequency_six_hours
    UpdateFrequency.TWELVE_HOURS -> R.string.update_frequency_twelve_hours
    UpdateFrequency.DAY -> R.string.update_frequency_day
    UpdateFrequency.WEEK -> R.string.update_frequency_week
}

private fun UpdateFrequency.detail() = when (this) {
    UpdateFrequency.DISABLED -> R.string.update_frequency_disabled_detail
    UpdateFrequency.HOUR -> R.string.update_frequency_hour_detail
    UpdateFrequency.SIX_HOURS -> R.string.update_frequency_six_hours_detail
    UpdateFrequency.TWELVE_HOURS -> R.string.update_frequency_twelve_hours_detail
    UpdateFrequency.DAY -> R.string.update_frequency_day_detail
    UpdateFrequency.WEEK -> R.string.update_frequency_week_detail
}

/** Shrimpl's own updates, as Settings shows them (docs/SHRIMPL_SPEC.md R14.2, R14.3, R14.8). */
class UpdateSettingsViewModel(private val container: AppContainer) : ViewModel() {
    val updateFrequency: StateFlow<UpdateFrequency> = container.settings.updateFrequency
    val preReleases: StateFlow<Boolean> = container.settings.preReleases
    val updateStatus: StateFlow<UpdateStatus> = container.updates?.status ?: UpdateStatus.NONE

    /** Whether this Shrimpl updates itself, and not F-Droid (R14.10). */
    val selfUpdates: Boolean = container.updates != null

    /** Saves Check for updates and reschedules the background check, or stops it for Disabled (R14.2). */
    fun setUpdateFrequency(frequency: UpdateFrequency) {
        container.updates?.checkEvery(frequency)
    }

    /** Saves Pre-release builds (R14.8). */
    fun setPreReleases(enabled: Boolean) = container.setPreReleases(enabled)

    /** Check (R14.3). This, [setUpdateFrequency] and [installUpdate] ask first, once (R14.9). */
    fun checkNow() {
        container.updates?.checkNow()
    }

    /** Restore under Update channel (R14.9): updates are back, with the settings they had. */
    fun restoreUpdates() {
        container.updates?.allow()
        container.scheduleUpdateChecks()
    }

    /** Update (R14.6): installs the release the latest check found. */
    fun installUpdate() {
        (updateStatus.value.result as? UpdateResult.Available)?.let { container.updates?.install(it.release) }
    }
}
