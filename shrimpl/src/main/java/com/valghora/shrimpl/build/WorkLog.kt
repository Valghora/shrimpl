package com.valghora.shrimpl.build

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.valghora.shrimpl.backend.Backends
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
) {
    private val root = File(context.noBackupFilesDir, "work")

    /** The runs that a screen follows, as they are now, which is more than storage has when writing one failed. */
    private val followed = mutableMapOf<String, SavedWork>()

    /** Held for each read and write, so that two runs' changes can't interleave. */
    private val turns = Mutex()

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
        return store.update(build.profile.appId, images) { build.installed(it, now) }
            ?: build.installed(null, now).also { store.save(it, images) }
    }

    /** Writes down [change] of the run [id]. */
    suspend fun update(id: String, change: (SavedWork) -> SavedWork) = locked {
        val before = followed[id] ?: return@locked
        val now = change(before)
        if (now == before) return@locked
        followed[id] = now
        orLog("write down how a build goes") { write(now) }
    }

    /** [update] once [job] has ended, from a caller that can't wait: by then the run can have gone on, which [change] sees. */
    fun updateLater(id: String, job: Job?, change: (SavedWork) -> SavedWork) {
        scope.launch {
            job?.join()
            update(id, change)
        }
    }

    /**
     * The user has closed the end of the run [id]; [job] can still be ending. What of it can still turn out to be
     * installed is kept for [recover].
     */
    fun finish(id: String, job: Job?) = leave(id, job) { it.copy(over = true) }

    /** The screen of the run [id] is gone, by which the run has stopped, so [interrupted] can show it on the next one. */
    fun release(id: String, job: Job?) = leave(id, job) { it }

    private fun leave(id: String, job: Job?, change: (SavedWork) -> SavedWork) {
        scope.launch {
            job?.join()
            locked { followed.remove(id)?.let { keep(before = null, checked(change(it))) } }
        }
    }

    /**
     * Brings the records in step with what Android has installed of the runs no screen follows. At every start of the
     * process, also one without a screen, as the app can be open and ask for its settings (R11.9), and after every
     * install of a web app that Android reports: one can finish long after Shrimpl stopped waiting for it.
     */
    suspend fun recover() = locked { left().forEach { keep(it, checked(it)) } }

    /**
     * The oldest run of those that [which] takes, which ended before the user closed its end, with what came of each
     * app; null when there is none. It is followed from now on, until [finish], or until [screen] has ended without that. What
     * still waits of an install ends first ([com.valghora.shrimpl.backend.Backend.giveUp]), which can take a while.
     */
    suspend fun interrupted(screen: Job, which: (SavedWork) -> Boolean = { true }): SavedWork? {
        while (true) {
            // Followed before anything of it ends, so that another window doesn't take it too.
            val work = locked {
                left().firstOrNull { !it.over && which(it) }?.also { found ->
                    followed[found.id] = found
                    // Here, as the screen can end before it has heard of the run.
                    screen.invokeOnCompletion { release(found.id, job = null) }
                }
            } ?: return null
            // Unlocked: a build that starts meanwhile doesn't wait for it.
            coroutineScope { work.apps.filter { work.isStopped(it) }.forEach { launch { settle(it) } } }
            val shown = locked {
                val now = checked(followed.getValue(work.id)).let { all -> all.copy(apps = all.apps.map { if (all.isStopped(it)) stopped(it) else it }) }
                if (now.apps.isEmpty()) {
                    followed -= work.id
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

    /** The new images of each app of the run [work], for building it again; one that can't be read is left out. */
    suspend fun imagesOf(work: SavedWork): SavedImages = locked { work.apps.associate { it.appId to readImages(work.id, it.appId) } }

    /** Whether the end of this run's process or screen stopped [app]: a run of one app begins before its app does. */
    private fun SavedWork.isStopped(app: SavedApp) = app.progress == Progress.BUILDING || alone && app.progress == Progress.WAITING

    /** Waits until Android is done with what it was asked about [app], whose build was stopped. */
    private suspend fun settle(app: SavedApp): Unit = withContext(Dispatchers.IO) {
        app.build?.let { backends.of(it.backend).giveUp(app.packageName) }
        // R11.7: an uninstall the user has just agreed to takes a moment.
        if (app.removeFirst) withTimeoutOrNull(UNINSTALL_MS) { while (InstalledApps.isInstalled(context, app.packageName)) delay(CHECK_MS) }
    }

    /** An app whose build was stopped; one that Fix had uninstalled is gone (R11.7). */
    private fun stopped(app: SavedApp): SavedApp {
        val gone = app.removeFirst && !InstalledApps.isInstalled(context, app.packageName)
        return app.copy(progress = Progress.FAILED, why = null, removeFirst = app.removeFirst && !gone, uninstalled = gone || app.uninstalled)
    }

    private fun isInstalled(app: SavedApp): Boolean {
        val build = app.build?.takeIf { it.canBeInstalled } ?: return false
        return InstalledApps.build(context, app.packageName)?.let { build.isInstalled(it.versionCode, it.signer) } == true
    }

    /**
     * [work] with the apps marked as done that turn out to be installed, whose records are saved. One whose record can't
     * be saved stays as it is, so a later look finds it again.
     */
    private suspend fun checked(work: SavedWork): SavedWork = work.copy(
        apps = work.apps.map { app ->
            val build = app.build
            if (build == null || !isInstalled(app)) return@map app
            try {
                if (build.isNews(store.get(app.appId))) install(build, readImages(work.id, app.appId))
                app.copy(progress = Progress.DONE, uninstalled = false, build = null)
            } catch (e: IOException) {
                Log.w(TAG, "Can't save an app that was installed: ${e.message}")
                app
            }
        },
    )

    /**
     * Writes [work], which no screen follows, if it differs from [before]. Of one that is over only what can still turn
     * out to be installed is kept, for a day, and longer only what is installed and couldn't be saved; nothing left deletes it.
     */
    private fun keep(before: SavedWork?, work: SavedWork) {
        val old = System.currentTimeMillis() - work.startedAt > OVER_MS
        val apps = if (work.over) work.apps.filter { it.build?.canBeInstalled == true && (!old || isInstalled(it)) } else work.apps
        if (apps.isEmpty()) return delete(work.id)
        val now = work.copy(apps = apps)
        if (now != before) orLog("write down a build") { write(now) }
    }

    /** The runs no screen follows, oldest first. */
    private fun left(): List<SavedWork> = root.list().orEmpty().filter { it !in followed }.mapNotNull(::read).sortedBy { it.startedAt }

    /** The run [id] as it is written down. One that isn't readable, nor ever will be, is deleted: nothing can be built from it. */
    private fun read(id: String): SavedWork? {
        val file = AtomicFile(File(File(root, id), WORK))
        return try {
            SavedWork.decode(file.readFully().decodeToString())
        } catch (e: FileNotFoundException) {
            unreadable(id, e)
        } catch (e: IllegalArgumentException) {
            unreadable(id, e)
        } catch (e: IOException) {
            Log.w(TAG, "Skipping a saved build: ${e.message}")
            null
        }
    }

    private fun unreadable(id: String, why: Exception): SavedWork? {
        Log.w(TAG, "Deleting a saved build that can't be read: ${why.message}")
        delete(id)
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

        /** How long a run that is over waits for an install that Android, Shizuku or Root may still finish. */
        const val OVER_MS = 24 * 60 * 60 * 1000L

        /** How long an uninstall the user has agreed to may take to show. */
        const val UNINSTALL_MS = 2_000L
        const val CHECK_MS = 100L
    }
}
