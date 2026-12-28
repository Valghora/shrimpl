package com.valghora.shrimpl.ui.backup

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.DirectBackend
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.SettingsBackup
import com.valghora.shrimpl.core.records.ShrimplBackup
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.data.restoreShrimpl
import com.valghora.shrimpl.data.shrimplBackup
import com.valghora.shrimpl.icons.IconImages
import com.valghora.shrimpl.icons.RecordIcon
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.home.signedWithOtherKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate

/** What the backup page shows (docs/SHRIMPL_SPEC.md R11.12), a step at a time. */
sealed interface BackupStep {
    /** Whether to back up or to restore. */
    data object Start : BackupStep

    /**
     * What to back up, or with [restore] to restore. [fromApp]: it was opened from an app's edit page, so that app is a
     * choice.
     */
    data class Which(val restore: Boolean, val fromApp: Boolean) : BackupStep

    /** The installed apps to back up, or with [restore] those the file has settings for, and which are [selected]. */
    data class Apps(val restore: Boolean, val apps: List<App>, val selected: Set<String>) : BackupStep

    /** What to do with the settings of the [count] apps selected, or of [app]: import them, or rebuild the apps too. */
    data class Restore(val count: Int, val app: String? = null) : BackupStep

    /**
     * Whether to rebuild the [count] apps whose settings need it, each of which Android asks about when [asks].
     * [needFix] more need it too, but are signed with another key, so only Fix can (R11.7).
     */
    data class Rebuild(val count: Int, val needFix: Int, val asks: Boolean) : BackupStep

    /** There is no app to select: none is installed, or with [restore] none of those in the file. */
    data class Nothing(val restore: Boolean) : BackupStep

    /** An installed app in the list. */
    data class App(val appId: String, val name: String, val icon: Bitmap)
}

/** Whose settings to back up or restore: the app's whose page it was opened from, several apps', or Shrimpl's own. */
enum class BackupOf { THIS_APP, APPS, SHRIMPL }

/**
 * Backing up and restoring settings: of several apps at once, of one, or Shrimpl's own (docs/SHRIMPL_SPEC.md R11.12),
 * from Settings or an app's edit page. Shrimpl's own apply at once (R2.5). An app's go to its record: it takes the live
 * settings the next time it comes to the front, and the rest with its next build. The step and what is selected are in [saved], with the file picked, so they outlive Shrimpl's process; [files] reads and writes the
 * files.
 */
class BackupViewModel(private val container: AppContainer, private val files: ContentResolver, private val saved: SavedStateHandle) : ViewModel() {
    /** The rebuilds after a restore. */
    val build = BuildController(container, viewModelScope)

    /** What came of a backup or a restore, for the screen under this page. */
    val messages = MessageState()

    private enum class At { START, WHICH, APPS, RESTORE, REBUILD }

    /** The apps to choose from; null until they are read. */
    private val apps = MutableStateFlow<List<BackupStep.App>?>(null)

    /** The file restored from; null until it is read. */
    private var backup: SettingsBackup.Result.Read? = null

    /** Those of [apps] signed with another key, which can't be updated (R11.7). */
    private var needFix = emptySet<String>()

    /** What reads the file or the apps; leaving the step that waits for it ends it, so it can't move the page on later. */
    private var reading: Job? = null

    /** Whether a file picker is open, which a quick second tap would open again. */
    private var picking = false

    /** Whether it restores; null while the page is closed. */
    private val restoring = saved.getStateFlow<Boolean?>(KEY_RESTORE, null)
    private val at = saved.getStateFlow(KEY_AT, At.APPS.name)
    private val selected = saved.getStateFlow(KEY_SELECTED, arrayListOf<String>())

    /** The app whose page this one was opened from, if any. */
    private val fromPage get() = saved.get<String>(KEY_APP)

    /** Whose settings it is about. */
    private val of get() = saved.get<String>(KEY_OF)?.let(BackupOf::valueOf) ?: BackupOf.APPS

    /**
     * The step the page shows, last, after those [back] returns to; empty while it is closed, or a file is being
     * picked or read.
     */
    val steps: StateFlow<List<BackupStep>> = combine(restoring, at, selected, apps) { restore, at, selected, apps ->
        val now = At.valueOf(at)
        val questions = if (restore != null) listOf(BackupStep.Start, BackupStep.Which(restore, fromApp = fromPage != null)) else emptyList()
        when {
            now == At.START -> listOf(BackupStep.Start)
            now == At.WHICH -> questions
            restore == null || apps == null -> emptyList()
            apps.isEmpty() -> questions + BackupStep.Nothing(restore)
            else -> buildList {
                addAll(questions)
                val one = of == BackupOf.THIS_APP
                if (!one) add(BackupStep.Apps(restore, apps, selected.toSet()))
                if (now == At.RESTORE || now == At.REBUILD) add(BackupStep.Restore(selected.size, app = fromPage?.takeIf { one }?.let { container.store.get(it)?.profile?.name }))
                if (now == At.REBUILD) {
                    val (fix, ready) = waiting()
                    add(BackupStep.Rebuild(ready, needFix = fix, asks = container.settings.installMethod.value == InstallMethod.SESSION))
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _pickFile = Channel<Unit>(Channel.CONFLATED)

    /** The page needs the file to restore from. */
    val pickFile: Flow<Unit> = _pickFile.receiveAsFlow()

    private val _pickNewFile = Channel<Unit>(Channel.CONFLATED)

    /** The page needs a place for the backup. */
    val pickNewFile: Flow<Unit> = _pickNewFile.receiveAsFlow()

    private val _askForNotifications = Channel<Unit>(Channel.CONFLATED)

    /** A restore turned on the update checks, which tell of an update in a notification. */
    val askForNotifications: Flow<Unit> = _askForNotifications.receiveAsFlow()

    init {
        // Shrimpl's process ended with the page open. While the file is being picked there is none to read yet.
        val file = saved.get<String>(KEY_FILE)
        when {
            at.value == At.START.name || at.value == At.WHICH.name -> Unit
            restoring.value == false -> if (of == BackupOf.APPS) load(null)
            restoring.value == true && file != null -> read(file.toUri())
        }
    }

    /** Opens the page to ask whether to back up or to restore, for [appId] when its edit page does. One that is rebuilding apps stays. */
    fun start(appId: String?) {
        if (build.state.value is BuildState.Running) return
        build.dismiss()
        messages.clearError()
        close()
        saved[KEY_APP] = appId
        saved[KEY_AT] = At.START.name
    }

    /** The user chose to back up, or to [restore]. */
    fun choose(restore: Boolean) {
        saved[KEY_RESTORE] = restore
        saved[KEY_AT] = At.WHICH.name
    }

    /** The user chose whose settings. */
    fun chooseWhich(of: BackupOf) {
        saved[KEY_OF] = of.name
        carryOn()
    }

    /** On to the file, or to the list of apps, which takes the choice's place once it is read. */
    private fun carryOn() {
        val restore = restoring.value == true
        if (!restore && of == BackupOf.APPS) return load(null)
        if (!restore && of == BackupOf.THIS_APP) select(setOfNotNull(fromPage))
        saved[KEY_AT] = At.APPS.name
        ask(if (restore) _pickFile else _pickNewFile)
    }

    /** The apps to back up are selected: asks where to save the file. */
    fun backUp() = ask(_pickNewFile)

    private fun ask(picker: Channel<Unit>) {
        if (picking) return
        picking = true
        picker.trySend(Unit)
    }

    /** This device has no app that picks files. */
    fun noPicker() = fail(R.string.no_file_picker)

    /** Back to whose settings, with nothing picked. */
    private fun chooseAgain() {
        reading?.cancel()
        saved[KEY_AT] = At.WHICH.name
        listOf(KEY_FILE, KEY_SELECTED_SET).forEach { saved.remove<Any>(it) }
        apps.value = null
        backup = null
    }

    /** The user picked [file] to restore from, or none. */
    fun picked(file: Uri?) {
        picking = false
        if (restoring.value != true) return
        if (file == null) return chooseAgain()
        saved[KEY_FILE] = file.toString()
        read(file)
    }

    private fun read(file: Uri) {
        reading?.cancel()
        reading = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { withFile("read") { files.openInputStream(file)?.use(SettingsBackup::read) } }
            when (result) {
                is SettingsBackup.Result.Read -> when {
                    of == BackupOf.SHRIMPL -> restoreShrimpl(result.shrimpl)
                    result.apps.isEmpty() && result.unread > 0 -> fail(R.string.backup_unreadable)
                    of == BackupOf.APPS && result.apps.isEmpty() -> fail(R.string.backup_no_apps)
                    else -> load(result)
                }
                SettingsBackup.Result.TooNew -> fail(R.string.backup_too_new)
                SettingsBackup.Result.NotABackup -> fail(R.string.backup_not_a_backup)
                null -> fail(R.string.backup_unreadable)
            }
        }
    }

    /** Shrimpl takes the settings in [backup] at once: there is nothing to rebuild, so nothing more to ask. */
    private fun restoreShrimpl(backup: ShrimplBackup?) {
        if (backup == null) return fail(R.string.backup_no_shrimpl)
        close()
        if (container.restoreShrimpl(backup)) _askForNotifications.trySend(Unit)
        messages.show(AppMessage(Tone.SUCCESS) { it.getString(R.string.backup_shrimpl_restored) })
    }

    /**
     * Lists the installed apps, of those that [from] has settings for when it isn't null, all selected at first.
     * With one app there is no list: what to do with its settings comes next.
     */
    private fun load(from: SettingsBackup.Result.Read?) {
        reading?.cancel()
        reading = viewModelScope.launch {
            val onlyOne = of == BackupOf.THIS_APP
            // The saved state is for the main thread alone.
            val page = fromPage
            val (found, otherKey) = withContext(Dispatchers.IO) {
                val records = container.store.records.value
                    .filter { record -> !onlyOne || record.appId == page }
                    .filter { record -> from == null || from.of(record.appId)?.let { canTake(record, it) } == true }
                onDevice(records) to if (from == null) emptySet() else signedWithOtherKey(records)
            }
            if (onlyOne && found.isEmpty()) return@launch fail(R.string.backup_other_app)
            backup = from
            needFix = otherKey
            if (!saved.contains(KEY_SELECTED_SET)) select(found.mapTo(mutableSetOf()) { it.appId })
            apps.value = found
            when {
                onlyOne -> if (at.value == At.APPS.name) next()
                at.value == At.START.name || at.value == At.WHICH.name -> saved[KEY_AT] = At.APPS.name
            }
        }
    }

    /** Whether [backup] makes a valid app of [record]'s; one whose backend opens none can't be moved to a site on the local network (R16.7). */
    private suspend fun canTake(record: WebAppRecord, backup: AppBackup): Boolean {
        val address = restored(record, backup)?.wanted?.startUrl ?: return false
        return container.backends.of(record).opensLocalNetwork || address == record.profile.startUrl || !container.discovery.isAtHome(address)
    }

    private fun restored(record: WebAppRecord, backup: AppBackup) = record.restored(backup, builds = container.backends.of(record) !is DirectBackend)

    /** Those of [records] whose app is on the device, as the list shows them. */
    private fun onDevice(records: List<WebAppRecord>): List<BackupStep.App> =
        records.mapNotNull { record -> iconOnDevice(record)?.let { BackupStep.App(record.appId, record.profile.name, it) } }

    /** The icon of [record]'s app as the list shows it, or null when it is an app of the device's that isn't installed. */
    private fun iconOnDevice(record: WebAppRecord): Bitmap? =
        if (container.backends.of(record).installsApps) container.installedApp(record.packageName)?.icon else RecordIcon(record) { container.store.image(record.appId, it) }.round(LIST_ICON_PX)

    /** Those of [records] signed with another key; none while the key can't be read (R5.2). Off the main thread. */
    private fun signedWithOtherKey(records: List<WebAppRecord>): Set<String> {
        val keys = container.backends.keys()
        return records.filter { signedWithOtherKey(it, keys[it.backend]) }.mapTo(mutableSetOf()) { it.appId }
    }

    fun select(appIds: Set<String>) {
        saved[KEY_SELECTED_SET] = true
        saved[KEY_SELECTED] = ArrayList(appIds)
    }

    /** The apps to restore are selected: asks what to do with them. */
    fun next() {
        saved[KEY_AT] = At.RESTORE.name
    }

    /** One step back; false when there is none. */
    fun back(): Boolean {
        val before = when (At.valueOf(at.value)) {
            At.START -> return false
            At.WHICH -> At.START
            At.APPS -> At.WHICH
            At.RESTORE -> if (of == BackupOf.THIS_APP) At.WHICH else At.APPS
            At.REBUILD -> At.RESTORE
        }
        if (before == At.WHICH) {
            chooseAgain()
        } else {
            reading?.cancel()
            saved[KEY_AT] = before.name
        }
        return true
    }

    /** Closes the page with nothing done. */
    fun cancel() = close()

    private fun close() {
        reading?.cancel()
        picking = false
        listOf(KEY_FILE, KEY_SELECTED_SET).forEach { saved.remove<Any>(it) }
        saved[KEY_RESTORE] = null
        listOf(KEY_APP, KEY_OF).forEach { saved.remove<Any>(it) }
        saved[KEY_AT] = At.APPS.name
        saved[KEY_SELECTED] = arrayListOf<String>()
        apps.value = null
        backup = null
        needFix = emptySet()
    }

    /** The name of the file for a backup made today, the same as the app's own for one app. */
    fun fileName(): String {
        val what = when (of) {
            BackupOf.THIS_APP -> fromPage?.let(container.store::get)?.profile?.name
            BackupOf.APPS -> null
            BackupOf.SHRIMPL -> "Shrimpl"
        }
        return SettingsBackup.fileName(what ?: "App", LocalDate.now())
    }

    /** Writes the settings of the selected apps, or Shrimpl's, to [file]; without one the list stays, or the page asks again. */
    fun save(file: Uri?) {
        picking = false
        if (restoring.value != false) return
        if (file == null) {
            if (of != BackupOf.APPS) chooseAgain()
            return
        }
        val shrimpl = if (of == BackupOf.SHRIMPL) container.shrimplBackup() else null
        val records = selected.value.mapNotNull(container.store::get)
        close()
        viewModelScope.launch {
            val written = withContext(Dispatchers.IO) {
                val text = shrimpl?.let(SettingsBackup::write) ?: SettingsBackup.write(records.map(::backedUp))
                withFile("write") { files.openOutputStream(file, "wt")?.use { it.write(text.encodeToByteArray()) } } != null
            }
            if (!written) return@launch fail(R.string.backup_not_saved)
            messages.show(AppMessage(Tone.SUCCESS) {
                if (shrimpl != null) it.getString(R.string.backup_shrimpl_saved) else it.getQuantityString(R.plurals.backup_saved, records.size, records.size)
            })
        }
    }

    /** What the file says of [record]'s app, its icon included. */
    private fun backedUp(record: WebAppRecord): AppBackup = record.backup { image ->
        try {
            IconImages.forBackup(container.store.image(record.appId, image))
        } catch (e: IOException) {
            Log.w(TAG, "The icon of ${record.appId} is left out of the backup: ${e.message}")
            null
        }
    }

    /** The file's settings for the selected apps. */
    private fun chosen(): List<AppBackup> = selected.value.mapNotNull { backup?.of(it) }

    /**
     * How many of the selected apps have settings that need a rebuild: those that need Fix first, and those that can
     * have one.
     */
    private fun waiting(): Pair<Int, Int> {
        val waiting = chosen().filter { container.store.get(it.appId)?.let { record -> restored(record, it) }?.waiting != null }
        val fix = waiting.count { it.appId in needFix }
        return fix to waiting.size - fix
    }

    /** Import, or with [rebuild] Rebuild, which asks first when there is an app to rebuild. */
    fun restore(rebuild: Boolean) {
        if (rebuild && waiting().second > 0) saved[KEY_AT] = At.REBUILD.name else apply(rebuild)
    }

    /** The user agreed to the rebuilds. */
    fun confirmRebuild() = apply(rebuild = true)

    /**
     * Restores the selected apps, and with [rebuild] rebuilds those that need it. Apps that need Fix first are left
     * out, as Update all leaves them out (R11.7): their build could only fail.
     */
    private fun apply(rebuild: Boolean) {
        val at = System.currentTimeMillis()
        val chosen = chosen()
        val otherKey = needFix
        val unread = backup?.unread ?: 0
        close()
        viewModelScope.launch {
            val records = mutableListOf<WebAppRecord>()
            try {
                chosen.forEach { settings ->
                    var restored = false
                    val record = container.store.update(settings.appId) { now -> restored(now, settings)?.copy(updatedAt = at)?.also { restored = true } ?: now }
                    if (restored && record != null) records += record
                }
            } catch (e: IOException) {
                Log.w(TAG, "Can't save a restored app: ${e.message}")
                messages.show(AppMessage(Tone.ERROR) { it.getString(R.string.backup_restore_stopped, records.size, chosen.size) })
                return@launch
            }
            records.forEach(container.directApps::changed)
            val (fix, ready) = records.filter { it.waiting != null }.partition { it.appId in otherKey }
            if (rebuild && ready.isNotEmpty()) {
                if (unread > 0) messages.show(AppMessage(Tone.INFO, stays = true) { it.getQuantityString(R.plurals.backup_unread, unread, unread) })
                build.startAll(ready.map { BuildOrder.again(it) })
                return@launch
            }
            // Fix is for the user to do, so the message that says so stays.
            val needsFix = rebuild && fix.isNotEmpty()
            messages.show(
                AppMessage(Tone.SUCCESS, stays = needsFix || unread > 0) {
                    listOfNotNull(
                        it.getQuantityString(R.plurals.backup_restored, records.size, records.size),
                        if (unread > 0) it.getQuantityString(R.plurals.backup_unread, unread, unread) else null,
                        if (needsFix) it.getQuantityString(R.plurals.backup_restored_fix, fix.size, fix.size) else null,
                    ).joinToString(". ")
                },
            )
        }
    }

    private fun fail(text: Int) {
        close()
        messages.show(AppMessage(Tone.ERROR) { it.getString(text) })
    }

    /** [work] with a file another app provides, or null when that app or its storage fails. */
    private fun <T> withFile(what: String, work: () -> T?): T? = try {
        work()
    } catch (e: IOException) {
        Log.w(TAG, "Can't $what the backup: ${e.message}")
        null
    } catch (e: SecurityException) {
        Log.w(TAG, "Not allowed to $what the backup: ${e.message}")
        null
    }

    private companion object {
        const val TAG = "Shrimpl"

        /** 32 dp at the highest density there is. */
        const val LIST_ICON_PX = 128
        const val KEY_RESTORE = "backup_restore"
        const val KEY_APP = "backup_app"
        const val KEY_OF = "backup_of"

        /** Set when the page opened with [start]. */
        const val KEY_FILE = "backup_file"
        const val KEY_AT = "backup_at"
        const val KEY_SELECTED = "backup_selected"

        /** Set once [KEY_SELECTED] is the user's choice, or all apps, rather than nothing yet. */
        const val KEY_SELECTED_SET = "backup_selected_set"
    }
}
