package com.valghora.shrimpl.build

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.valghora.shrimpl.backend.Backends
import com.valghora.shrimpl.backend.leaving
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.SavedApp.Progress
import com.valghora.shrimpl.core.backend.SavedBuild
import com.valghora.shrimpl.core.backend.SavedWork
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.data.WebAppStore
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The new images of each app of a run, by app ID and file name. */
typealias SavedImages = Map<String, Map<String, ByteArray>>

/**
 * The builds, written down (docs/SHRIMPL_SPEC.md R11.13): one folder per run in no-backup storage, with what each app is
 * built from and its new images. A run stays until the user has closed its end, so [interrupted] can show it again when
 * Shrimpl's process ended or its window was closed before that. An app that Android installed without Shrimpl knowing
 * is found by [recover].
 *
 * Invariant: storage that fails here, as when it is full, never throws past this class except to a build that is about
 * to begin ([begin], [building], [signed]): the rest runs at Shrimpl's start, where an exception would end it each time.
 */
class WorkLog(
    private val context: Context,
    private val store: WebAppStore,
    private val backends: Backends,
    private val scope: CoroutineScope,
    /** Called when a new web app is saved to the list, however Shrimpl learned that it is installed. */
    private val onNewApp: (WebAppRecord) -> Unit,
) {
    private val root = File(context.noBackupFilesDir, "work")

    /** The runs that a screen follows, as they are now, which is more than storage has when writing one failed. */
    private val followed = mutableMapOf<String, SavedWork>()

    /** The screen that follows each run it got from [interrupted]. */
    private val screens = mutableMapOf<String, Job>()

    /** Held for each read and write, so that two runs' changes can't interleave. */
    private val turns = Mutex()

    /** The last change of each run that nobody waits for ([later]). */
    private val changes = ConcurrentHashMap<String, Job>()

    /** The runs whose end the user has closed in this process, also when that can't be written down. */
    private val closed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** An app of the run [run] that failed or was cancelled, and turned out to be installed: its record. */
    data class Found(val run: String, val record: WebAppRecord)

    private val _found = MutableSharedFlow<Found>(extraBufferCapacity = 64)

    /** The apps found installed after their build had ended otherwise, for the screen that still shows that end. */
    val found: SharedFlow<Found> = _found.asSharedFlow()

    private suspend fun <T> locked(work: suspend () -> T): T = withContext(Dispatchers.IO) { turns.withLock { work() } }

    /** Writes down [work], which begins now, with the new [images] of the apps whose build is known. */
    suspend fun begin(work: SavedWork, images: SavedImages) = locked {
        followed[work.id] = work
        images.forEach { (appId, files) -> writeImages(work.id, appId, files) }
        write(work)
    }

    /**
     * Writes down that the turn of [app] has come in the run [id], and what is built. Every other run's entry for the app
     * goes: two builds of one app can have the same number, and only this one's settings are right.
     */
    suspend fun building(id: String, app: SavedApp, images: Map<String, ByteArray>) = locked {
        followed.keys.filter { it != id }.forEach { other ->
            val work = followed.getValue(other)
            val rest = work.without(app.appId)
            if (rest == work) return@forEach
            followed[other] = rest
            if (rest.apps.isEmpty()) delete(other) else write(rest)
        }
        left().forEach { keep(it, it.without(app.appId)) }
        writeImages(id, app.appId, images)
        followed[id]?.let { followed[id] = it.with(app).also(::write) }
    }

    /** Writes down whose certificate the build of [app] has, without which an install of it isn't known again. */
    suspend fun signed(id: String, app: SavedApp) = locked { followed[id]?.let { followed[id] = it.with(app).also(::write) } }

    /** Saves [build], which is installed, to the app's record (R11.3), and returns it. */
    suspend fun install(build: SavedBuild, images: Map<String, ByteArray>): WebAppRecord {
        val now = System.currentTimeMillis()
        var replaced = {}
        val saved = store.update(build.profile.appId, images) {
            if (it.backend != build.backend) replaced = backends.leaving(it)
            build.installed(it, now)
        }
        replaced()
        val record = saved ?: build.installed(null, now).also { store.save(it, images) }
        // One that was listed without ever being built, as a restore leaves it (R11.12), is as new as one just made.
        if (build.before?.signerFingerprint.isNullOrEmpty()) onNewApp(record)
        return record
    }

    /** Writes down [change] of the run [id]. */
    suspend fun update(id: String, change: (SavedWork) -> SavedWork): Unit = locked { followed[id]?.let { follow(it, change(it)) } ?: Unit }

    /**
     * Has the run [before], which a screen follows, go on as [now]. An app whose build ended without an install that
     * Shrimpl knows of can be installed all the same ([found]); of one that is still built, the build itself will say.
     */
    private suspend fun follow(before: SavedWork, now: SavedWork) {
        val installed = mutableListOf<WebAppRecord>()
        val work = checked(now, installed) { it.progress == Progress.FAILED || it.progress == Progress.CANCELLED }
        if (work == before) return
        followed[work.id] = work
        orLog("write down how a build goes") { write(work) }
        installed.forEach { _found.tryEmit(Found(work.id, it)) }
    }

    /** [update] once [job] has ended, from a caller that can't wait: by then the run can have gone on, which [change] sees. */
    fun updateLater(id: String, job: Job?, change: (SavedWork) -> SavedWork) = later(id, job) { update(id, change) }

    /**
     * Does [change] to the run [id] once [job] has ended, after the changes that were asked for this way before it: one
     * that comes after [finish] or [release] finds nothing to change.
     */
    private fun later(id: String, job: Job?, change: suspend () -> Unit) {
        changes.compute(id) { _, before ->
            scope.launch {
                before?.join()
                job?.join()
                change()
                changes.remove(id, currentCoroutineContext().job)
            }
        }
    }

    /**
     * The user has closed the end of the run [id]; [job] can still be ending. What of it can still turn out to be
     * installed is kept for [recover].
     */
    fun finish(id: String, job: Job?) {
        closed += id
        later(id, job) { locked { leave(id) { it.copy(closedAt = System.currentTimeMillis()) } } }
    }

    /**
     * The [screen] of the run [id] is gone, by which the run has stopped, so [interrupted] can show it on the next one. Nothing if
     * that has happened: a screen can say so twice, the second time once the next one follows the run.
     */
    fun release(id: String, job: Job?, screen: Job) = later(id, job) {
        locked { if (screens[id].let { it == null || it === screen }) leave(id) { it } }
    }

    private suspend fun leave(id: String, change: (SavedWork) -> SavedWork) {
        screens -= id
        followed.remove(id)?.let { keep(before = null, checked(change(it))) }
    }

    /** The app IDs of the new apps whose builds the user hasn't closed: each can still be installed under its ID (R11.2). */
    suspend fun newIds(): Set<String> = locked {
        (followed.values + left()).filter { it.closedAt == null && it.id !in closed }
            .flatMapTo(mutableSetOf()) { work -> work.apps.filterNot { it.listed }.map { it.appId } }
    }

    /**
     * Brings the records in step with what Android has installed of the runs whose apps aren't being built. At every start
     * of the process, also one without a screen, as the app can be open and ask for its settings (R11.9), and after every
     * install of a web app that Android reports: one can finish long after Shrimpl stopped waiting for it.
     */
    suspend fun recover() = locked {
        left().forEach { keep(it, checked(it)) }
        followed.values.toList().forEach { follow(it, it) }
    }

    /**
     * The oldest run which ended before the user closed its end, with what came of each
     * app; null when there is none. It is followed from now on, until [finish], or until [screen] has ended without that. An
     * install that waits for the user is given up first, which can take a moment, and an app whose install goes on
     * ([com.valghora.shrimpl.backend.BuildingBackend.giveUp]) is still being built.
     */
    suspend fun interrupted(screen: Job): SavedWork? {
        while (true) {
            // Followed before anything of it ends, so that another window doesn't take it too.
            val work = locked {
                left().firstOrNull { it.closedAt == null && it.id !in closed }?.also { found ->
                    followed[found.id] = found
                    screens[found.id] = screen
                    // Here, as the screen can end before it has heard of the run.
                    screen.invokeOnCompletion { release(found.id, job = null, screen) }
                }
            } ?: return null
            // Unlocked: a build that starts meanwhile doesn't wait for it.
            val goingOn = coroutineScope {
                work.apps.filter { work.isStopped(it) }.map { async { if (goesOn(it)) it.appId else null } }.awaitAll()
            }
            val shown = locked {
                val now = checked(followed.getValue(work.id)).let { all ->
                    all.copy(
                        apps = all.apps.map {
                            when {
                                !all.isStopped(it) -> it
                                it.appId in goingOn -> it.copy(progress = Progress.BUILDING)
                                else -> stopped(it)
                            }
                        },
                    )
                }
                if (now.apps.isEmpty()) {
                    followed -= work.id
                    screens -= work.id
                    delete(work.id)
                    return@locked null
                }
                followed[work.id] = now
                orLog("write down how a build ended") { if (now != work) write(now) }
                now
            }
            if (shown != null) return shown
        }
    }

    /** The run [id], which a screen follows, as it is now: its apps can have been installed or built again since. */
    suspend fun current(id: String): SavedWork? = locked { followed[id] }

    /** The new images of each app of the run [work], for building it again; one that can't be read is left out. */
    suspend fun imagesOf(work: SavedWork): SavedImages = locked { work.apps.associate { it.appId to readImages(work.id, it.appId) } }

    /** Whether the end of this run's process or screen stopped [app]: a run of one app begins before its app does. */
    private fun SavedWork.isStopped(app: SavedApp) = app.progress == Progress.BUILDING || alone && app.progress == Progress.WAITING

    /** Whether [app], whose build was stopped, is being installed all the same; what waits for the user is given up. */
    private suspend fun goesOn(app: SavedApp): Boolean = withContext(Dispatchers.IO) {
        val goesOn = app.build?.let { backends.builder(it.backend).giveUp(app) } == true
        // R11.7: an uninstall the user has just agreed to takes a moment.
        if (app.removeFirst) withTimeoutOrNull(UNINSTALL_MS) { while (InstalledApps.isInstalled(context, app.packageName)) delay(CHECK_MS) }
        goesOn
    }

    /** An app whose build was stopped; one that Fix had uninstalled is gone (R11.7). */
    private fun stopped(app: SavedApp): SavedApp {
        val gone = app.removeFirst && !InstalledApps.isInstalled(context, app.packageName)
        return app.copy(progress = Progress.FAILED, why = null, removeFirst = app.removeFirst && !gone, uninstalled = gone || app.uninstalled)
    }

    /** Whether the build of [app] is the installed one. Another Shrimpl's can have the same number and key (R11.14). */
    private fun isInstalled(app: SavedApp): Boolean {
        val build = app.build?.takeIf { it.canBeInstalled } ?: return false
        return InstalledApps.build(context, app.packageName)?.let { build.isInstalled(it.versionCode, it.signer) } == true &&
            !InstalledApps.isOtherShrimpls(context, app.packageName)
    }

    /**
     * [work] with those of the apps [which] takes marked as done that turn out to be installed, whose records are saved, and
     * added to [found]. One whose record can't be saved stays as it is, so a later look finds it again.
     */
    private suspend fun checked(
        work: SavedWork,
        found: MutableList<WebAppRecord> = mutableListOf(),
        which: (SavedApp) -> Boolean = { true },
    ): SavedWork = work.copy(
        apps = work.apps.map { app ->
            val build = app.build
            if (build == null || !which(app) || !isInstalled(app)) return@map app
            try {
                val listed = store.get(app.appId)
                found += if (listed == null || build.isNews(listed)) install(build, readImages(work.id, app.appId)) else listed
                app.copy(progress = Progress.DONE, uninstalled = false, build = null)
            } catch (e: IOException) {
                Log.w(TAG, "Can't save an app that was installed: ${e.message}")
                app
            }
        },
    )

    /**
     * Writes [work], which no screen follows, if it differs from [before]. Of one the user has closed only what can still turn
     * out to be installed is kept, for a day, and longer only what is installed and couldn't be saved; nothing left deletes
     * it, and so does a full storage, except for what is installed.
     */
    private fun keep(before: SavedWork?, work: SavedWork) {
        val apps = work.closedAt?.let { closedAt ->
            val old = System.currentTimeMillis() - closedAt > CLOSED_MS
            work.apps.filter { it.build?.canBeInstalled == true && (!old || isInstalled(it)) }
        } ?: work.apps
        if (apps.isEmpty()) return delete(work.id)
        val now = work.copy(apps = apps)
        if (now == before) return
        try {
            write(now)
        } catch (e: IOException) {
            Log.w(TAG, "Can't write down a build: ${e.message}")
            // What storage still has of it says that nobody has closed it, so it would show again.
            if (now.closedAt != null && apps.none(::isInstalled)) delete(work.id)
        }
    }

    /** The runs no screen follows, oldest first. */
    private fun left(): List<SavedWork> = root.list().orEmpty().filter { it !in followed }.mapNotNull(::read).sortedBy { it.startedAt }

    /**
     * The run [id] as it is written down, or null when it can't be read. One that is damaged is deleted, as nothing can be built from
     * it; one that is whole stays for a while, as it can be from another version of Shrimpl.
     */
    private fun read(id: String): SavedWork? {
        val file = AtomicFile(File(File(root, id), WORK))
        return try {
            val text = file.readFully().decodeToString()
            try {
                SavedWork.decode(text)
            } catch (e: IllegalArgumentException) {
                val old = System.currentTimeMillis() - file.baseFile.lastModified() > UNREADABLE_MS
                unreadable(id, e, lost = old || !SavedWork.isWhole(text))
            }
        } catch (e: IOException) {
            // A FileNotFoundException can also mean that too many files are open, and the build is there.
            if (e is FileNotFoundException && !file.baseFile.exists()) return unreadable(id, e, lost = true)
            Log.w(TAG, "Skipping a saved build: ${e.message}")
            null
        }
    }

    private fun unreadable(id: String, why: Exception, lost: Boolean): SavedWork? {
        Log.w(TAG, "${if (lost) "Deleting" else "Skipping"} a saved build that can't be read: ${why.message}")
        if (lost) delete(id)
        return null
    }

    private fun write(work: SavedWork) {
        val dir = File(root, work.id).apply { mkdirs() }
        val file = AtomicFile(File(dir, WORK))
        val out = file.startWrite()
        try {
            out.write(SavedWork.encode(work).toByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
    }

    private inline fun orLog(what: String, work: () -> Unit) = try {
        work()
    } catch (e: IOException) {
        Log.w(TAG, "Can't $what: ${e.message}")
        Unit
    }

    private fun delete(id: String) {
        File(root, id).deleteRecursively()
    }

    private fun images(id: String, appId: String) = File(File(root, id), appId)

    private fun writeImages(id: String, appId: String, images: Map<String, ByteArray>) {
        if (images.isEmpty()) return
        val dir = images(id, appId).apply { mkdirs() }
        images.forEach { (file, bytes) -> File(dir, file).writeBytes(bytes) }
    }

    private fun readImages(id: String, appId: String): Map<String, ByteArray> = buildMap {
        images(id, appId).listFiles().orEmpty().forEach { file -> orLog("read an image of a saved build") { put(file.name, file.readBytes()) } }
    }

    private companion object {
        const val TAG = "WorkLog"
        const val WORK = "work.json"

        /** How long a run the user has closed waits for an install that Android, Shizuku or Root may still finish. */
        const val CLOSED_MS = 24 * 60 * 60 * 1000L
        const val UNREADABLE_MS = 30 * 24 * 60 * 60_000L

        /** How long an uninstall the user has agreed to may take to show. */
        const val UNINSTALL_MS = 2_000L
        const val CHECK_MS = 100L
    }
}
