package com.valghora.shrimpl.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The web apps Shrimpl built (docs/SHRIMPL_SPEC.md R11.1): one directory per app under
 * `files/webapps/<appId>/` with `record.json` (written atomically) and the images of image icons.
 * Saves come from the UI and from web apps' binder calls at once (R11.9), so writes take turns. Another [folder] holds
 * records that aren't in the list, such as [com.valghora.shrimpl.backend.DirectApps] has.
 */
class WebAppStore(context: Context, folder: String = FOLDER) {
    private val root = File(context.filesDir, folder)
    private val _records = MutableStateFlow(load())

    /** Held for each write, so two saves of one app's files can't interleave. */
    private val writes = Mutex()

    /** Every record, sorted by name. */
    val records: StateFlow<List<WebAppRecord>> = _records.asStateFlow()

    /** The saved record of [appId], or null. */
    fun get(appId: String): WebAppRecord? = _records.value.firstOrNull { it.appId == appId }

    /** The IDs of every saved record, so a new app's ID can be made unique. */
    fun takenIds(): Set<String> = _records.value.mapTo(mutableSetOf()) { it.appId }

    /** An image icon's stored image, by its file name (`IconRecord.image`). */
    fun image(appId: String, file: String): ByteArray {
        require(IMAGE_NAME.matches(file)) { "invalid image name $file" }
        return File(directory(appId), file).readBytes()
    }

    /** Whether [image] has the stored image [file]. */
    fun hasImage(appId: String, file: String): Boolean = IMAGE_NAME.matches(file) && File(directory(appId), file).exists()

    /**
     * Saves [record], and [images] (file name to bytes) next to it. Icon images no option uses any more
     * (a replaced older image, say) are deleted.
     */
    suspend fun save(record: WebAppRecord, images: Map<String, ByteArray>) = withContext(Dispatchers.IO) {
        writes.withLock { saveLocked(record, images) }
    }

    /**
     * Saves what [change] makes of [appId]'s record as it is by then, with [images] as [save] does, and returns it;
     * null when there is no such record. A record read earlier may have changed since, by an app's own call or a build
     * that ended, so whoever changes a part of one does it here, where nothing comes between reading and saving.
     */
    suspend fun update(appId: String, images: Map<String, ByteArray> = emptyMap(), change: (WebAppRecord) -> WebAppRecord): WebAppRecord? =
        withContext(Dispatchers.IO) {
            writes.withLock {
                val record = get(appId) ?: return@withLock null
                change(record).also { if (it != record || images.isNotEmpty()) saveLocked(it, images) }
            }
        }

    private fun saveLocked(record: WebAppRecord, images: Map<String, ByteArray>) {
        val dir = directory(record.appId).apply { mkdirs() }
        images.forEach { (file, bytes) ->
            require(IMAGE_NAME.matches(file)) { "invalid image name $file" }
            write(File(dir, file), bytes)
        }
        // Invariant: before anything is deleted, as a record that can't be written leaves the one that names the old images (WebAppStoreTest).
        write(File(dir, RECORD), WebAppRecord.encode(record).toByteArray())
        val used = record.iconOptions.imageFiles
        dir.listFiles { file -> IMAGE_NAME.matches(file.name) && file.name !in used }?.forEach(File::delete)
        _records.update { records -> (records.filter { it.appId != record.appId } + record).sortedBy { it.profile.name.lowercase() } }
    }

    /** Deletes [appId]'s record and its stored images; the installed app, if any, stays. */
    suspend fun delete(appId: String) = withContext(Dispatchers.IO) {
        writes.withLock {
            directory(appId).deleteRecursively()
            _records.update { records -> records.filter { it.appId != appId } }
        }
    }

    private fun directory(appId: String): File {
        require(APP_ID.matches(appId)) { "invalid app id $appId" }
        return File(root, appId)
    }

    private fun write(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file)
        val out = atomic.startWrite()
        try {
            out.write(bytes)
            atomic.finishWrite(out)
        } catch (e: IOException) {
            atomic.failWrite(out)
            throw e
        }
    }

    private fun load(): List<WebAppRecord> = root.listFiles().orEmpty()
        .filter { it.isDirectory && APP_ID.matches(it.name) }
        .mapNotNull { dir ->
            try {
                WebAppRecord.decode(AtomicFile(File(dir, RECORD)).readFully().decodeToString())
            } catch (e: IOException) {
                Log.w(TAG, "Skipping ${dir.name}: ${e.message}")
                null
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Skipping ${dir.name}: ${e.message}")
                null
            }
        }
        .sortedBy { it.profile.name.lowercase() }

    companion object {
        private const val TAG = "Shrimpl"
        private const val RECORD = "record.json"
        private val APP_ID = Regex("[a-z][a-z0-9]*")
        private val IMAGE_NAME = Regex("icon-[a-z]+")

        /**
         * The record of [appId] as it is saved now, or null, for the process of the site windows (R16.3), which only reads:
         * the store belongs to Shrimpl's main process.
         */
        // Invariant: not through AtomicFile, which throws away what another process is writing as it opens the file (R16.3).
        fun read(context: Context, appId: String): WebAppRecord? {
            val file = file(context, appId, RECORD) ?: return null
            return try {
                WebAppRecord.decode(file.readText())
            } catch (_: IOException) {
                null
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Can't read $appId: ${e.message}")
                null
            }
        }

        /** The keys of all apps in windows of Shrimpl's (R16.2), for the same process, or null when a record can't be read, which may have one. */
        fun windowKeys(context: Context): Set<String>? {
            val apps = File(context.filesDir, FOLDER).listFiles().orEmpty().filter { File(it, RECORD).exists() }.map { read(context, it.name) }
            return if (null in apps) null else apps.mapNotNullTo(mutableSetOf()) { it?.windowKey }
        }

        /** An image icon's stored image, as [image] gives it, for the same process. */
        fun readImage(context: Context, appId: String, name: String): ByteArray =
            requireNotNull(file(context, appId, name.takeIf(IMAGE_NAME::matches).orEmpty())).readBytes()

        private fun file(context: Context, appId: String, name: String): File? =
            if (APP_ID.matches(appId)) File(File(File(context.filesDir, FOLDER), appId), name) else null

        private const val FOLDER = "webapps"
    }
}
