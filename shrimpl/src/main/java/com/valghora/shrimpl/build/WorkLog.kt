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
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The builds that run, written down (docs/SHRIMPL_SPEC.md R11.13): one folder per run in no-backup storage, with what
 * each app is built from and its new images. An app's entry stays until the device has confirmed how its build ended,
 * so when Shrimpl's process ends, during Android's question say, [recover] finds an app that was installed all the
 * same, and [interrupted] the ones that weren't.
 */
class WorkLog(
    private val context: Context,
    private val store: WebAppStore,
    private val backends: Backends,
    private val scope: CoroutineScope,
) {
    private val root = File(context.noBackupFilesDir, "work")

    /** The runs of this process, which their own screens follow. */
    private val running = mutableSetOf<String>()

    /** Held for each read and write, so that two runs' changes can't interleave. */
    private val turns = Mutex()

    private suspend fun <T> locked(work: suspend () -> T): T = withContext(Dispatchers.IO) { turns.withLock { work() } }

    /** Writes down [work], which begins now. */
    suspend fun begin(work: SavedWork) = locked {
        running += work.id
        write(work)
    }

    /**
     * Writes down that [appId]'s turn has come in the run [id], and what is built. An earlier run's entry for the app goes:
     * two builds of one app can have the same number, and only this one's settings are right.
     */
    suspend fun building(id: String, appId: String, build: SavedBuild, images: Map<String, ByteArray>) = locked {
        saved().filter { it.id != id && it.id !in running }.forEach { other -> keep(other.copy(apps = other.apps.filter { it.appId != appId })) }
        val dir = images(id, appId).apply { mkdirs() }
        images.forEach { (file, bytes) -> File(dir, file).writeBytes(bytes) }
        change(id, appId) { it.copy(name = build.profile.name, progress = Progress.BUILDING, build = build) }
    }

    /** Writes down whose certificate [build] has, without which an install of it isn't known again. */
    suspend fun signed(id: String, appId: String, build: SavedBuild) = locked { change(id, appId) { it.copy(build = build) } }

    /** Saves [build], which is installed, to the app's record (R11.3), and returns it. */
    suspend fun install(build: SavedBuild, images: Map<String, ByteArray>): WebAppRecord {
        val now = System.currentTimeMillis()
        return store.update(build.profile.appId, images) { build.installed(it, now) }
            ?: build.installed(null, now).also { store.save(it, images) }
    }

    /** Writes down how [appId] ended, as [change] says. Storage that fails here only makes a later start look again. */
    suspend fun ended(id: String, appId: String, change: (SavedApp) -> SavedApp) = locked {
        try {
            change(id, appId, change)
        } catch (e: IOException) {
            Log.w(TAG, "Can't write down a build's end: ${e.message}")
        }
    }

    /**
     * The end of the run [id] has been shown, or nobody waits for it any more; [job] can still be ending. A build
     * cancelled during its install can be installed all the same, so the device is asked, and once more at the next start.
     */
    fun finish(id: String, job: Job?) {
        scope.launch {
            job?.join()
            locked {
                val work = read(id)
                if (work != null) keep(checked(work.copy(over = true)))
                running -= id
            }
        }
    }

    /**
     * Brings the records in step with what an earlier process left installed. At every start of the process, also one
     * without a screen: the app can be open and ask for its settings (R11.9).
     */
    suspend fun recover() = locked { left().forEach { keep(checked(it)) } }

    /**
     * The runs that an earlier process left unfinished, oldest first, each app with what came of it; all are this
     * process's from now on, until [finish]. What still waits of an install ends first ([com.valghora.shrimpl.backend.Backend.giveUp]).
     */
    suspend fun interrupted(): List<SavedWork> = locked {
        left().mapNotNull { work ->
            val open = work.apps.filter { it.progress == Progress.BUILDING }
            open.forEach { app -> app.build?.let { backends.of(it.backend).giveUp(app.packageName) } }
            val now = checked(work)
            if (work.over) {
                delete(work.id)
                return@mapNotNull null
            }
            running += work.id
            now.copy(apps = now.apps.map { if (it.progress == Progress.BUILDING) stopped(it) else it }).also(::write)
        }
    }

    /** The new images of [appId] in the run [id], for building it again. */
    suspend fun imagesOf(id: String, appId: String): Map<String, ByteArray> = locked { readImages(id, appId) }

    /** An app whose build Shrimpl's end interrupted; one that Fix had uninstalled is gone (R11.7). */
    private fun stopped(app: SavedApp): SavedApp {
        val gone = app.removeFirst && !InstalledApps.isInstalled(context, app.packageName)
        return app.copy(progress = Progress.FAILED, removeFirst = app.removeFirst && !gone, uninstalled = gone || app.uninstalled)
    }

    /** [work] with the apps marked as done that turn out to be installed, whose records are saved. */
    private suspend fun checked(work: SavedWork): SavedWork = work.copy(
        apps = work.apps.map { app ->
            val build = app.build?.takeIf { app.progress != Progress.DONE } ?: return@map app
            val installed = InstalledApps.build(context, app.packageName)
            if (installed == null || !build.isInstalled(installed.versionCode, installed.signer)) return@map app
            try {
                if (build.isNews(store.get(app.appId))) install(build, readImages(work.id, app.appId))
                app.copy(progress = Progress.DONE, uninstalled = false, build = null)
            } catch (e: IOException) {
                Log.w(TAG, "Can't save an app that was installed: ${e.message}")
                app
            }
        },
    )

    /** Keeps of [work], once it is over, only what can still turn out to be installed; nothing left deletes it. */
    private fun keep(work: SavedWork) {
        val apps = if (work.over) work.apps.filter { it.build != null } else work.apps
        if (apps.isEmpty()) delete(work.id) else write(work.copy(apps = apps))
    }

    /** What earlier processes left, oldest first. */
    private fun left() = saved().filter { it.id !in running }

    private fun saved(): List<SavedWork> = root.list().orEmpty().mapNotNull(::read).sortedBy { it.startedAt }

    private fun change(id: String, appId: String, change: (SavedApp) -> SavedApp) {
        val work = read(id) ?: return
        write(work.with(appId, change))
    }

    private fun read(id: String): SavedWork? {
        val file = AtomicFile(File(File(root, id), WORK))
        return try {
            SavedWork.decode(file.readFully().decodeToString())
        } catch (e: IOException) {
            Log.w(TAG, "Skipping a saved build: ${e.message}")
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Skipping a saved build: ${e.message}")
            null
        }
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

    private fun delete(id: String) {
        File(root, id).deleteRecursively()
    }

    private fun images(id: String, appId: String) = File(File(root, id), appId)

    private fun readImages(id: String, appId: String): Map<String, ByteArray> =
        images(id, appId).listFiles().orEmpty().associate { it.name to it.readBytes() }

    private companion object {
        const val TAG = "WorkLog"
        const val WORK = "work.json"
    }
}
