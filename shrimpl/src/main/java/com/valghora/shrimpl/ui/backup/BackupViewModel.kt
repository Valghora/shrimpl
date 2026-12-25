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
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.core.build.SigningKeyException
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.SettingsBackup
import com.valghora.shrimpl.core.records.ShrimplBackup
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.data.restoreShrimpl
import com.valghora.shrimpl.data.shrimplBackup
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
     * What to back up, or with [restore] to restore. [fromApp]: the page was opened from an app's own, so that app is
     * a choice.
     */
    data class Which(val restore: Boolean, val fromApp: Boolean) : BackupStep

    /**
     * The installed apps to back up, or with [restore] those the file has settings for, and which are [selected].
     * [hasBack]: a step came before.
     */
    data class Apps(val restore: Boolean, val apps: List<App>, val selected: Set<String>, val hasBack: Boolean) : BackupStep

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
 * from Settings, an app's edit page or a web app's own Settings (docs/TEMPLATE_SPEC.md T5.14). Shrimpl's own apply at
 * once (R2.5). An app's go to its record, and the app takes them the next time it opens. The step and what is
 * selected are in [saved], with the file picked, so they outlive Shrimpl's process; [files] reads and writes the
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
     * Whether the page asked what to do ([start]), so the steps after go back to that; false when a web app opened it
     * ([open]).
     */
    private val asked get() = saved.get<Boolean>(KEY_ASKED) == true

    /**
     * The step the page shows, last, after those [back] returns to; empty while it is closed, or a file is being
     * picked or read.
     */
    val steps: StateFlow<List<BackupStep>> = combine(restoring, at, selected, apps) { restore, at, selected, apps ->
        val now = At.valueOf(at)
        val questions = if (restore != null && asked) listOf(BackupStep.Start, BackupStep.Which(restore, fromApp = fromPage != null)) else emptyList()
        when {
            now == At.START -> listOf(BackupStep.Start)
            now == At.WHICH -> questions
            restore == null || apps == null -> emptyList()
            apps.isEmpty() -> questions + BackupStep.Nothing(restore)
            else -> buildList {
                addAll(questions)
                val one = of == BackupOf.THIS_APP
                if (!one) add(BackupStep.Apps(restore, apps, selected.toSet(), hasBack = asked))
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

    private val _left = Channel<Unit>(Channel.CONFLATED)

    /** The page a web app opened closed with nothing done: the app comes back. */
    val left: Flow<Unit> = _left.receiveAsFlow()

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

    /**
     * Opens the page to back up, or to [restore], apps or with [shrimpl] Shrimpl, for a web app that asked. One that
     * is rebuilding apps stays.
     */
    fun open(restore: Boolean, shrimpl: Boolean) {
        if (build.state.value is BuildState.Running) return
        build.dismiss()
        messages.clearError()
        close()
        saved[KEY_RESTORE] = restore
        saved[KEY_OF] = (if (shrimpl) BackupOf.SHRIMPL else BackupOf.APPS).name
        carryOn()
    }

    /**
     * Opens the page from Shrimpl to ask whether to back up or to restore; [appId]'s when it is that app's edit page
     * that does.
     */
    fun start(appId: String?) {
        if (build.state.value is BuildState.Running) return
        build.dismiss()
        messages.clearError()
        close()
        saved[KEY_APP] = appId
        saved[KEY_ASKED] = true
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

    /** Back to whose settings, with nothing picked; false when the page didn't ask. */
    private fun chooseAgain(): Boolean {
        if (!asked) return false
        reading?.cancel()
        saved[KEY_AT] = At.WHICH.name
        listOf(KEY_FILE, KEY_SELECTED_SET).forEach { saved.remove<Any>(it) }
        apps.value = null
        backup = null
        return true
    }

    /** The user picked [file] to restore from, or none. */
    fun picked(file: Uri?) {
        picking = false
        if (restoring.value != true) return
        if (file == null) {
            if (!chooseAgain()) cancel()
            return
        }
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
            val (found, otherKey) = withContext(Dispatchers.IO) {
                val records = container.store.records.value
                    .filter { record -> !onlyOne || record.appId == fromPage }
                    .filter { record -> from == null || from.of(record.appId)?.planFor(record.profile) != null }
                val apps = records.mapNotNull { record -> container.installedApp(record.packageName)?.let { BackupStep.App(record.appId, record.profile.name, it.icon) } }
                apps to if (from == null) emptySet() else signedWithOtherKey(records)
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

    /** Those of [records] signed with another key; none while the key can't be read (R5.2). Off the main thread. */
    private fun signedWithOtherKey(records: List<WebAppRecord>): Set<String> {
        val key = try {
            container.keys.current()?.fingerprint
        } catch (_: SigningKeyException) {
            return emptySet()
        }
        return records.filter { signedWithOtherKey(it, key) }.mapTo(mutableSetOf()) { it.appId }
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
            At.APPS -> return chooseAgain()
            At.RESTORE -> if (of == BackupOf.THIS_APP) return chooseAgain() else At.APPS
            At.REBUILD -> At.RESTORE
        }
        reading?.cancel()
        saved[KEY_AT] = before.name
        return true
    }

    /** Closes the page with nothing done, and brings back the web app that opened it, if one did. */
    fun cancel() {
        val fromApp = !asked && restoring.value != null
        close()
        if (fromApp) _left.trySend(Unit)
    }

    private fun close() {
        reading?.cancel()
        picking = false
        listOf(KEY_FILE, KEY_SELECTED_SET).forEach { saved.remove<Any>(it) }
        saved[KEY_RESTORE] = null
        listOf(KEY_APP, KEY_OF, KEY_ASKED).forEach { saved.remove<Any>(it) }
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
            if (of != BackupOf.APPS && !chooseAgain()) cancel()
            return
        }
        val shrimpl = if (of == BackupOf.SHRIMPL) container.shrimplBackup() else null
        val records = selected.value.mapNotNull(container.store::get)
        close()
        viewModelScope.launch {
            val written = withContext(Dispatchers.IO) {
                val text = shrimpl?.let(SettingsBackup::write) ?: SettingsBackup.write(records.map(WebAppRecord::backup))
                withFile("write") { files.openOutputStream(file, "wt")?.use { it.write(text.encodeToByteArray()) } } != null
            }
            if (!written) return@launch fail(R.string.backup_not_saved)
            messages.show(AppMessage(Tone.SUCCESS) {
                if (shrimpl != null) it.getString(R.string.backup_shrimpl_saved) else it.getQuantityString(R.plurals.backup_saved, records.size, records.size)
            })
        }
    }

    /** The file's settings for the selected apps. */
    private fun chosen(): List<AppBackup> = selected.value.mapNotNull { backup?.of(it) }

    /**
     * How many of the selected apps have settings that need a rebuild: those that need Fix first, and those that can
     * have one.
     */
    private fun waiting(): Pair<Int, Int> {
        val waiting = chosen().filter { container.store.get(it.appId)?.restored(it, id = 0)?.waiting != null }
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
        val now = System.currentTimeMillis()
        val chosen = chosen()
        val otherKey = needFix
        close()
        viewModelScope.launch {
            val records = mutableListOf<WebAppRecord>()
            try {
                chosen.forEach { settings ->
                    val record = container.store.update(settings.appId) { it.restored(settings, id = now)?.copy(updatedAt = now) ?: it }
                    if (record?.restored == now) records += record
                }
            } catch (e: IOException) {
                Log.w(TAG, "Can't save a restored app: ${e.message}")
                messages.show(AppMessage(Tone.ERROR) { it.getString(R.string.backup_restore_stopped, records.size, chosen.size) })
                return@launch
            }
            val (fix, ready) = records.filter { it.waiting != null }.partition { it.appId in otherKey }
            if (rebuild && ready.isNotEmpty()) {
                build.startAll(ready.map { BuildRequest(requireNotNull(it.waiting).applyTo(it.profile), it.iconOptions, newImages = emptyMap(), existing = it) })
                return@launch
            }
            // Fix is for the user to do, so the message that says so stays.
            val needsFix = rebuild && fix.isNotEmpty()
            messages.show(
                AppMessage(Tone.SUCCESS, stays = needsFix) {
                    val restored = it.getQuantityString(R.plurals.backup_restored, records.size, records.size)
                    if (needsFix) "$restored. ${it.getQuantityString(R.plurals.backup_restored_fix, fix.size, fix.size)}" else restored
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
        const val KEY_RESTORE = "backup_restore"
        const val KEY_APP = "backup_app"
        const val KEY_OF = "backup_of"

        /** Set when the page opened with [start]. */
        const val KEY_ASKED = "backup_asked"
        const val KEY_FILE = "backup_file"
        const val KEY_AT = "backup_at"
        const val KEY_SELECTED = "backup_selected"

        /** Set once [KEY_SELECTED] is the user's choice, or all apps, rather than nothing yet. */
        const val KEY_SELECTED_SET = "backup_selected_set"
    }
}
