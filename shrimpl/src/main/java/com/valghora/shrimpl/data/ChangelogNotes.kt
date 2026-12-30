package com.valghora.shrimpl.data

import android.content.Context
import com.valghora.shrimpl.core.update.Changelog
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The bundled change log (docs/SHRIMPL_SPEC.md R14.7). After an update the Changelog shows by itself
 * while there are releases newer than the last version whose notes were shown, until Done. A first
 * install shows nothing and starts from its own version; an update from a version before this feature
 * counts the newest release as new.
 */
class ChangelogNotes(private val context: Context, private val settings: AppSettings, private val versionCode: Int) {
    private val _pending = MutableStateFlow(hasUnseen())

    /** Whether the Changelog shows by itself now, after an update. */
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    /** Done: the notes of this version are seen, and show by themselves again only after the next update. */
    fun dismiss() {
        settings.setNotesSeen(versionCode)
        _pending.value = false
    }

    private fun hasUnseen(): Boolean {
        val seen = settings.notesSeen
        if (seen == null && freshInstall()) {
            settings.setNotesSeen(versionCode)
            return false
        }
        return Changelog.since(all(context), seen, versionCode).isNotEmpty()
    }

    /** Android records an install's first and last update times alike until the app is updated. */
    private fun freshInstall(): Boolean {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return info.firstInstallTime == info.lastUpdateTime
    }

    companion object {
        private const val ASSET = "CHANGELOG.md"

        /** How many releases the Changelog lists. */
        const val SHOWN = 3

        /** The newest [SHOWN] releases in the bundled change log, newest first; none if it can't be read. */
        fun releases(context: Context): List<Changelog.Release> = all(context).take(SHOWN)

        private fun all(context: Context): List<Changelog.Release> = try {
            Changelog.parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })
        } catch (_: IOException) {
            emptyList()
        }
    }
}
