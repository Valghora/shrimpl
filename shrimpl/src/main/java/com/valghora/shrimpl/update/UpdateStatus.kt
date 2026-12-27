package com.valghora.shrimpl.update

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

/**
 * The update status (R14.3): the latest check's [result] and when it ran ([lastChecked], epoch ms), a
 * check or update in progress ([work]), why the last update didn't install ([installError]), and the
 * version whose Home notice was dismissed. [asking]: Android asks the user about the update's install, which Update
 * brings back (R14.6).
 */
data class UpdateStatus(
    val lastChecked: Long? = null,
    val result: UpdateResult? = null,
    val work: UpdateWork? = null,
    val installError: String? = null,
    val dismissedCode: Int = 0,
    val asking: Boolean = false,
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
 * for a store that updates its apps has none (R12.8), so callers hold it as nullable.
 */
interface SelfUpdates {
    val status: StateFlow<UpdateStatus>

    /** Check (R14.3): a check by hand. */
    fun checkNow()

    /** Forgets what the last check found, as a change of Pre-release builds may undo it (R14.8). */
    fun forget()

    /** Dismiss on the Home notice: hidden until a newer release (R14.4). */
    fun dismiss(release: Release)

    /** Update (R14.6): downloads, checks and installs [release], or brings back Android's question about it. */
    fun install(release: Release)

    /** Schedules, or cancels, the background check for [frequency] (R14.2). */
    fun schedule(frequency: UpdateFrequency)

    companion object {
        /** The background check's unique work name, also cancelled by a build without self-updates. */
        const val WORK = "update-check"
    }
}
