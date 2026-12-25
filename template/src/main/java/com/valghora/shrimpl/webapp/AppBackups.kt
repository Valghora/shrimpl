package com.valghora.shrimpl.webapp

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.core.os.bundleOf
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileValidator
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.AppOptionsSync
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.SettingsBackup
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

/**
 * Backing up and restoring this app's settings (docs/TEMPLATE_SPEC.md T5.14): the live settings (T5.9) and
 * the changes waiting for a rebuild (T5.13) as they are here, in a file the user picks. Several apps at
 * once and Shrimpl itself are Shrimpl's to do (docs/SHRIMPL_SPEC.md R11.12).
 */
class AppBackups(private val context: Context, private val prefs: SessionPrefs, private val app: App) : BackupActions {
    /** What backups need of the window they are in. */
    interface App {
        val shrimplInstalled: Boolean

        /** Whether the page reloads when it is pulled down. */
        val pullsToRefresh: Boolean

        /** Asks where to save a file called [name], which gets what [save] writes. */
        fun pickNewFile(name: String)

        /** Asks for a file, which [open] reads. */
        fun pickFile()

        /** Applies [changes] to the page showing, and keeps them. */
        fun change(changes: LiveChanges)

        /** Asks Shrimpl for the page [method] opens, with [extras], and opens it. */
        fun openShrimpl(method: String, extras: Bundle)

        /** Shows [message] in App options, opened if it isn't. */
        fun tell(message: AppMessage)

        /** Shows Back up or restore at [step] over App options, opened if it isn't. */
        fun ask(step: BackupStep)

        /** Shows the settings as they are now. */
        fun refresh()
    }

    override val appName: String get() = WebApp.profile.name
    override val shrimplInstalled: Boolean get() = app.shrimplInstalled

    /** The settings as they are, and as they will be once rebuilt. */
    private val wanted: Profile get() = prefs.waiting.applyTo(WebApp.profile)

    override fun saveThisApp() {
        if (ProfileValidator.validate(wanted).isNotEmpty()) return fail(R.string.rebuild_fix_settings)
        app.pickNewFile(SettingsBackup.fileName(appName, LocalDate.now()))
    }

    override fun openForThisApp() = app.pickFile()

    override fun openInShrimpl(restore: Boolean, itsOwn: Boolean) = app.openShrimpl(
        AppOptionsSync.METHOD_BACKUP,
        Bundle().apply {
            putBoolean(AppOptionsSync.KEY_RESTORE, restore)
            putBoolean(AppOptionsSync.KEY_SHRIMPL, itsOwn)
        },
    )

    /**
     * The settings to write to the file the user picked, taken when it is, or none when [file] is null.
     * [Saving.write] is for a background thread, and [saved] gets its result on the main thread.
     */
    fun saving(): Saving = Saving(SettingsBackup.write(listOf(AppBackup.of(wanted))))

    class Saving(private val text: String) {
        /** Writes the settings to what [open] opens; false when they couldn't be. */
        fun write(open: () -> OutputStream?): Boolean = reading("save") {
            open()?.use { it.write(text.encodeToByteArray()) }
        } != null
    }

    /** The backup was [written] or not. */
    fun saved(written: Boolean) =
        if (written) app.tell(AppMessage(context.getString(R.string.backup_saved), MessageTone.SUCCESS, R.string.action_okay, stays = true)) else fail(R.string.backup_not_saved)

    /** Shows what can be done with the file that held [result], null when it couldn't be read, or what is wrong with it. */
    fun opened(result: SettingsBackup.Result?) {
        val backup = (result as? SettingsBackup.Result.Read)?.of(WebApp.profile.appId)
        val error = when {
            result == null -> context.getString(R.string.backup_unreadable)
            result == SettingsBackup.Result.TooNew -> context.getString(R.string.backup_too_new)
            result == SettingsBackup.Result.NotABackup -> context.getString(R.string.backup_not_a_backup)
            backup == null -> context.getString(R.string.backup_other_app)
            backup.planFor(WebApp.profile) == null -> context.getString(R.string.backup_not_a_backup)
            else -> null
        }
        app.ask(if (error == null && backup != null) BackupStep.Choose(backup) else BackupStep.Restore(error))
    }

    override fun restore(backup: AppBackup, rebuild: Boolean) {
        val before = WebApp.profile
        val waited = prefs.waiting
        val pulled = app.pullsToRefresh
        val plan = backup.planFor(before) ?: return fail(R.string.backup_not_a_backup)
        val changes = LiveChanges.between(before, plan.applied)
        app.change(changes)
        prefs.waiting = plan.waiting
        app.refresh()
        if (rebuild && plan.waiting != RebuildChanges()) {
            app.openShrimpl(AppOptionsSync.METHOD_REBUILD, bundleOf(AppOptionsSync.KEY_CHANGES to plan.waiting.encode()))
            return
        }
        app.tell(AppMessage(context.getString(R.string.backup_restored), MessageTone.SUCCESS, R.string.action_undo) {
            // A choice never made before can't be unmade, so Undo makes it as the page behaved.
            val behaved = before.copy(pullToRefresh = before.pullToRefresh ?: pulled.takeIf { changes.pullToRefresh != null })
            app.change(LiveChanges.undoing(behaved, plan.applied, now = WebApp.profile))
            prefs.waiting = waited.undoing(replaced = plan.waiting, now = prefs.waiting, built = before)
            app.refresh()
        })
    }

    private fun fail(message: Int) = app.tell(AppMessage(context.getString(message), MessageTone.ERROR))

    companion object {
        /** What the file [open] opens holds, or null when it can't be read. For a background thread. */
        fun read(open: () -> InputStream?): SettingsBackup.Result? = reading("read") { open()?.use(SettingsBackup::read) }

        /** [work] with a file another app provides, or null when that app or its storage fails. */
        private fun <T> reading(what: String, work: () -> T?): T? = try {
            work()
        } catch (e: IOException) {
            Log.w(WebApp.profile.appId, "Can't $what the backup: ${e.message}")
            null
        } catch (e: SecurityException) {
            Log.w(WebApp.profile.appId, "Not allowed to $what the backup: ${e.message}")
            null
        }
    }
}
