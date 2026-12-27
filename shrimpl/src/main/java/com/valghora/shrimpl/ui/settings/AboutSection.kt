package com.valghora.shrimpl.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.update.UpdateFrequency
import com.valghora.shrimpl.data.ChangelogNotes
import com.valghora.shrimpl.ui.common.BadgeColors
import com.valghora.shrimpl.ui.common.ChangelogSheet
import com.valghora.shrimpl.ui.common.DropdownItem
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.SettingsSection
import com.valghora.shrimpl.ui.common.StatusButton
import com.valghora.shrimpl.ui.common.SwitchItem
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.leftUnfinished
import com.valghora.shrimpl.ui.common.rememberAskForNotifications
import com.valghora.shrimpl.update.UpdateResult
import com.valghora.shrimpl.update.UpdateStatus
import com.valghora.shrimpl.update.UpdateWork

/**
 * The About section of Settings (docs/SHRIMPL_SPEC.md R14.3): Shrimpl's version, with the latest update check and
 * Check or Update, which opens the Changelog when selected (R14.7), then whether checks count pre-release builds
 * (R14.8) and Update check frequency: how often the background check runs or Disabled. Choosing an interval or
 * checking by hand asks for the notification permission the update notification needs. A build that a store updates
 * shows the version alone, which opens the Changelog the same way (R12.8).
 */
@Composable
fun AboutSection(model: SettingsViewModel) {
    var changelog by rememberSaveable { mutableStateOf(false) }
    if (changelog) {
        val context = LocalContext.current
        val releases = remember { ChangelogNotes.releases(context) }
        ChangelogSheet(releases, BuildConfig.VERSION_NAME) { changelog = false }
    }
    if (!model.selfUpdates) {
        SettingsSection(stringResource(R.string.settings_about), R.drawable.ic_section_about) {
            SettingsItem(
                stringResource(R.string.update_current, BuildConfig.VERSION_NAME),
                summary = stringResource(R.string.about_select_for_changelog),
                role = Role.Button,
                onClick = { changelog = true },
            )
        }
        return
    }
    val frequency by model.updateFrequency.collectAsStateWithLifecycle()
    val preReleases by model.preReleases.collectAsStateWithLifecycle()
    val status by model.updateStatus.collectAsStateWithLifecycle()
    val askForNotifications = rememberAskForNotifications()
    SettingsSection(stringResource(R.string.settings_about), R.drawable.ic_section_about) {
        VersionItem(
            status,
            onCheck = {
                askForNotifications()
                model.checkNow()
            },
            onUpdate = model::installUpdate,
            onChangelog = { changelog = true },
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
                if (chosen != UpdateFrequency.DISABLED) askForNotifications()
            },
            summary = stringResource(frequency.detail()),
        )
    }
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
        trailing = {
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
