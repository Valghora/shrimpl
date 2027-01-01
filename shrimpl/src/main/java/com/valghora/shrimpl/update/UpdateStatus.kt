package com.valghora.shrimpl.update

import androidx.annotation.StringRes
import com.valghora.shrimpl.core.update.Release
import com.valghora.shrimpl.core.update.UpdateFrequency
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the latest check found (R14.1). */
sealed interface UpdateResult {
    data object UpToDate : UpdateResult

    data class Available(val release: Release) : UpdateResult

    /** [reason] is shown under "Couldn't check for updates" or as the update's failure. */
    data class Failed(val reason: String) : UpdateResult
}

/** What Shrimpl is doing about updates right now. */
enum class UpdateWork { CHECKING, DOWNLOADING, INSTALLING }

/** What the user asked of Shrimpl's updates before they had allowed any, done once they do (R14.9). */
sealed interface UpdateRequest {
    /** Check, by hand. */
    data object Check : UpdateRequest

    data class Install(val release: Release) : UpdateRequest

    /** A check by itself, as often as [frequency] says. */
    data class CheckEvery(val frequency: UpdateFrequency) : UpdateRequest
}

/**
 * The update status (R14.3): the latest check's [result] and when it ran ([lastChecked], epoch ms), a
 * check or update in progress ([work]), why the last update didn't install ([installError]), the
 * version whose Home notice was dismissed, whether Android asks the user about the update's install ([asking]), which Update
 * brings back (R14.6), whether the user [allowed] updates from GitHub or [refused] them, neither before
 * they answered, and the request that waits for the answer ([question], R14.9).
 */
data class UpdateStatus(
    val lastChecked: Long? = null,
    val result: UpdateResult? = null,
    val work: UpdateWork? = null,
    val installError: String? = null,
    val dismissedCode: Int = 0,
    val asking: Boolean = false,
    val allowed: Boolean = false,
    val refused: Boolean = false,
    val question: UpdateRequest? = null,
) {
    /** The release the Home notice offers: one found and not dismissed (R14.4). */
    val notice: Release? get() = (result as? UpdateResult.Available)?.release?.takeIf { it.code > dismissedCode }

    companion object {
        /** The status of a build without its own updates (R12.8): never checked, nothing found. */
        val NONE: StateFlow<UpdateStatus> = MutableStateFlow(UpdateStatus()).asStateFlow()
    }
}

/**
 * Shrimpl updating itself from GitHub (docs/SHRIMPL_SPEC.md R14), in the standard builds only. A build
 * for a store that updates its apps has none (R12.8), and neither has an install by F-Droid (R14.10), so callers hold
 * it as nullable. [checkNow], [checkEvery] and [install] do nothing but ask until the user has allowed updates, and
 * nothing at all while they refuse them, except that [checkEvery] keeps the frequency for later (R14.9).
 */
interface SelfUpdates {
    val status: StateFlow<UpdateStatus>

    /** The text of the Home notice (R14.4), which takes the release's version. */
    @get:StringRes
    val notice: Int

    /** Check (R14.3): a check by hand. */
    fun checkNow()

    /** Update check frequency (R14.3): saves it and schedules the background check, or cancels it. */
    fun checkEvery(frequency: UpdateFrequency)

    /** Checks for a user who has automatic checks on, without a question. */
    fun checkAgain()

    /** Allow on the question, or Restore in Settings (R14.9): does what waited for the answer. It is never asked again. */
    fun allow()

    /** Disallow on the question (R14.9): no update is looked for, offered or installed until [allow]. */
    fun refuse()

    /** Cancel on the question (R14.9): what waited for it is dropped, and the next request asks again. */
    fun decline()

    /** Forgets what the last check found, as a change of Pre-release builds may undo it (R14.8). */
    fun forget()

    /** Dismiss on the Home notice: hidden until a newer release (R14.4). */
    fun dismiss(release: Release)

    /** Update (R14.6): downloads, checks and installs [release], or brings back Android's question about it. */
    fun install(release: Release)

    /** Schedules the background check for [frequency] (R14.2), or cancels it, as it does while updates are refused. */
    fun schedule(frequency: UpdateFrequency)
}
