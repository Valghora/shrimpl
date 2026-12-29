package com.valghora.shrimpl.ui.backup

import android.content.ContentResolver
import android.content.res.Resources
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Wording
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.SettingsBackup
import com.valghora.shrimpl.core.records.ShrimplBackup
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.restoreShrimpl
import com.valghora.shrimpl.data.shrimplBackup
import com.valghora.shrimpl.icons.IconImages
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.build.BuildController
import com.valghora.shrimpl.build.BuildState
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Tone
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

    /**
     * The apps on this device to back up, or with [restore] those of the file, and which are [selected]. A restore asks what to do with
     * them next, unless this Shrimpl [builds] none (R12.8).
     */
    data class Apps(val restore: Boolean, val apps: List<App>, val selected: Set<String>, val builds: Boolean) : BackupStep

    /**
     * What to do with the settings of the [count] apps selected, or of [app]: import them, or rebuild the apps too. Where Shrimpl
     * [builds] nothing, whether to restore those of an app that would open another site.
     */
    data class Restore(val count: Int, val app: App? = null, val builds: Boolean = true) : BackupStep

    /**
     * Whether to rebuild the [count] apps whose settings need it and to install the [installs] that aren't on the device, each of which
     * Android asks about when [asks]. [needFix] more need a rebuild too, but are signed with another key, so only Fix can (R11.7), and
     * [needMigrate] more are another Shrimpl's until Migrate builds them here (R11.14).
     */
    data class Rebuild(val count: Int, val installs: Int, val needFix: Int, val asks: Boolean, val needMigrate: Int = 0) : BackupStep

    /** There is no app to select: none is installed, or with [restore] none of those in the file. */
    data class Nothing(val restore: Boolean) : BackupStep

    /**
     * An app in the list, which a restore can [move]: one on this device, or one that [isNew] on it, with the [site] it opens. A new one can wait
     * for the plugin that it [needs], and one that was an app of the device's can be one that [opensInWindow] here.
     */
    data class App(
        val appId: String,
        val name: String,
        val icon: Bitmap,
        val isNew: Boolean = false,
        val move: Move? = null,
        val site: String? = null,
        val needs: Needs? = null,
        val opensInWindow: Boolean = false,
    )

    /** The plugin [ref], called [name], that an app needs and that can't be used now: it isn't on the device, isn't allowed, or is [tooNew]. */
    data class Needs(val ref: BackendRef, val name: String, val isInstalled: Boolean, val tooNew: Boolean)

    /** An app opens the site [to] once it is restored, and not [from]. */
    data class Move(val from: String, val to: String)
}

/** Whose settings to back up or restore: the app's whose page it was opened from, several apps', or Shrimpl's own. */
enum class BackupOf { THIS_APP, APPS, SHRIMPL }

/**
 * Backing up and restoring settings: of several apps at once, of one, or Shrimpl's own (docs/SHRIMPL_SPEC.md R11.12),
 * from Settings or an app's edit page. Shrimpl's own apply at once (R2.5). An app's go to its record: it takes the live
 * settings the next time it comes to the front, and the rest with its next build. An app that isn't on the device is added (R4.6).
 * The step and what is selected are in [saved], with the file picked, so they outlive Shrimpl's process; [files] reads and writes the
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

    private val known = BackupApps(container)

    /** [apps] of the file restored from. */
    private var restorable = emptyList<RestoredApp>()

    /** What of the file can't be restored, for the message at the end: apps that can't be read, and new ones this device can't have. */
    private var leftOut = emptyList<Wording>()

    /** Whether this Shrimpl builds apps, so that a restore has to ask when (R12.8). */
    private val builds get() = container.backends.builder != null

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
                if (!one) add(BackupStep.Apps(restore, apps, selected.toSet(), builds))
                if (now == At.RESTORE || now == At.REBUILD) add(BackupStep.Restore(selected.size, app = if (one) apps.singleOrNull() else null, builds))
                if (now == At.REBUILD) {
                    val (first, ready) = toBuild()
                    val migrate = first.count { it.first == RestoredApp.First.MIGRATE }
                    val installs = ready.count { it.isNew }
                    val asks = ready.any { container.backends.builder(it.record.backend).asksEachTime }
                    add(BackupStep.Rebuild(ready.size - installs, installs, needFix = first.size - migrate, asks = asks, needMigrate = migrate))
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
        restorable = emptyList()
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
     * Lists the apps on this device, or those that [from] can restore when it isn't null, all selected at first.
     * With one app there is no list: what to do with its settings comes next.
     */
    private fun load(from: SettingsBackup.Result.Read?) {
        reading?.cancel()
        reading = viewModelScope.launch {
            val onlyOne = of == BackupOf.THIS_APP
            // The saved state is for the main thread alone.
            val page = fromPage
            val only = if (onlyOne) page.orEmpty() else null
            val (file, found) = withContext(Dispatchers.IO) {
                val file = from?.let { known.of(it.apps, only) }
                file to (file?.apps?.map { BackupStep.App(it.record.appId, it.record.profile.name, it.icon, it.isNew, it.move, it.site, it.needs, it.opensInWindow) } ?: known.onDevice(only))
            }
            val left = file?.left.orEmpty()
            if (found.isEmpty() && left.isNotEmpty()) return@launch fail { left.inOne(it) }
            if (onlyOne && found.isEmpty()) return@launch fail(R.string.backup_other_app)
            restorable = file?.apps.orEmpty()
            val unread = from?.unread ?: 0
            val some: Wording = { it.getQuantityString(R.plurals.backup_unread, unread, unread) }
            leftOut = (if (unread > 0) listOf(some) else emptyList()) + left
            val ids = found.mapTo(mutableSetOf()) { it.appId }
            // What was selected before Shrimpl's process ended, as far as it is still there.
            select(if (saved.contains(KEY_SELECTED_SET)) ids.intersect(selected.value.toSet()) else ids)
            apps.value = found
            when {
                onlyOne -> if (at.value == At.APPS.name) next()
                at.value == At.START.name || at.value == At.WHICH.name -> saved[KEY_AT] = At.APPS.name
            }
        }
    }

    fun select(appIds: Set<String>) {
        saved[KEY_SELECTED_SET] = true
        saved[KEY_SELECTED] = ArrayList(appIds)
    }

    /**
     * The apps to restore are selected: asks what to do with them. With nothing to build there is no question, but for one app that
     * would open another site: no list has said so.
     */
    fun next() {
        val moves = of == BackupOf.THIS_APP && restorable.any { it.move != null }
        if (builds || moves) saved[KEY_AT] = At.RESTORE.name else apply(rebuild = false)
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
        restorable = emptyList()
        leftOut = emptyList()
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
    private fun backedUp(record: WebAppRecord): AppBackup = withIcon(record).copy(pluginName = pluginName(record.backend))

    /** The name of the plugin [ref], or null for what is part of Shrimpl. */
    private fun pluginName(ref: BackendRef): String? = ref.packageName?.let { name ->
        container.plugins.installed.value.firstOrNull { it.packageName == name }?.manifest?.name ?: container.backends.away[name]?.name
    }

    private fun withIcon(record: WebAppRecord): AppBackup = record.backup { image ->
        try {
            IconImages.forBackup(container.store.image(record.appId, image))
        } catch (e: IOException) {
            Log.w(TAG, "The icon of ${record.appId} is left out of the backup: ${e.message}")
            null
        }
    }

    /** The selected apps of the file. */
    private fun chosen() = restorable.filter { it.record.appId in selected.value }

    /** The selected apps that take what is restored only with a build: those that need Fix or Migrate first, and those that can have one. */
    private fun toBuild(): Pair<List<RestoredApp>, List<RestoredApp>> = chosen().filter { it.needsBuild || it.needsMigrate }.partition { it.first != null }

    /** Import, or with [rebuild] Rebuild, which asks first when there is an app to build. */
    fun restore(rebuild: Boolean) {
        if (rebuild && toBuild().second.isNotEmpty()) saved[KEY_AT] = At.REBUILD.name else apply(rebuild)
    }

    /** The user agreed to the rebuilds. */
    fun confirmRebuild() = apply(rebuild = true)

    /**
     * Restores the selected apps, and with [rebuild] builds those that need it. Apps that need Fix or Migrate first are left
     * out, as Update all leaves them out (R11.7, R11.14). Without a build, Migrate is all there is to say: the others have what they can take now.
     */
    private fun apply(rebuild: Boolean) {
        val chosen = chosen()
        val (first, ready) = if (rebuild) toBuild() else chosen.filter { it.needsMigrate } to emptyList()
        val left = leftOut
        close()
        viewModelScope.launch {
            val records = mutableMapOf<String, WebAppRecord>()
            try {
                chosen.forEach { app -> save(app)?.let { records[it.appId] = it } }
            } catch (e: IOException) {
                Log.w(TAG, "Can't save a restored app: ${e.message}")
                messages.show(AppMessage(Tone.ERROR) { it.getString(R.string.backup_restore_stopped, records.size, chosen.size) })
                return@launch
            }
            val restored: Wording = { it.getQuantityString(R.plurals.backup_restored, records.size, records.size) }
            val waiting = chosen.filter { it.record.appId in records }.mapNotNull { it.needs }.groupingBy { it }.eachCount().map { (plugin, count) ->
                val wording: Wording = { it.getQuantityString(R.plurals.backup_restored_plugin, count, count, plugin.name) }
                wording
            }
            val builds = ready.mapNotNull { records[it.record.appId] }
            if (builds.isNotEmpty()) {
                if (waiting.isNotEmpty()) {
                    messages.show(AppMessage(Tone.SUCCESS, stays = true) { (listOf(restored) + left + waiting).inOne(it) })
                } else if (left.isNotEmpty()) messages.show(AppMessage(Tone.INFO, stays = true) { left.inOne(it) })
                build.startAll(builds.map { BuildOrder.again(it) })
                return@launch
            }
            // These are for the user to do, so the message that says so stays.
            val needs = first.groupingBy { it.first }.eachCount().map { (what, count) ->
                val text = if (what == RestoredApp.First.FIX) R.plurals.backup_restored_fix else R.plurals.backup_restored_migrate
                val wording: Wording = { it.getQuantityString(text, count, count) }
                wording
            }
            val toDo = left + waiting + needs
            messages.show(AppMessage(Tone.SUCCESS, stays = toDo.isNotEmpty()) { (listOf(restored) + toDo).inOne(it) })
        }
    }

    /** These sentences in one message, of which some end with a period of their own. */
    private fun List<Wording>.inOne(resources: Resources) = map { it(resources) }.let { all -> (all.dropLast(1).map { it.removeSuffix(".") } + all.last()).joinToString(". ") }

    /** Saves [app] as the restore makes it, of its record as it is by now, and tells its backend; null when it left the list meanwhile. */
    private suspend fun save(app: RestoredApp): WebAppRecord? {
        container.directApps.forget(app.record.appId)
        if (app.needsMigrate) container.recovery.catchUp(app.record)
        app.needs?.let { container.plugins.needed(it.ref, it.name) }
        val at = System.currentTimeMillis()
        var changed = true
        val record = container.store.update(app.record.appId) { now -> known.restored(now, app.settings)?.copy(updatedAt = at) ?: now.also { changed = false } }
            ?: app.record.copy(updatedAt = at).also { container.store.save(it, app.images ?: return null) }
        if (!changed) return null
        container.directApps.restored(record, app.isNew)
        return record
    }

    private fun fail(text: Int) = fail { it.getString(text) }

    private fun fail(text: Wording) {
        close()
        messages.show(AppMessage(Tone.ERROR, text = text))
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
        const val KEY_FILE = "backup_file"
        const val KEY_AT = "backup_at"
        const val KEY_SELECTED = "backup_selected"

        /** Set once [KEY_SELECTED] is the user's choice, or all apps, rather than nothing yet. */
        const val KEY_SELECTED_SET = "backup_selected_set"
    }
}
