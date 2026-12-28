package com.valghora.shrimpl.runtime

import android.content.Context
import android.net.Uri
import android.util.Log
import com.valghora.shrimpl.core.adblock.FilterEngine
import com.valghora.shrimpl.core.adblock.FilterList
import com.valghora.shrimpl.core.adblock.ParsedFilters
import com.valghora.shrimpl.core.records.AppOptionsSync
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * The app's own copies of the block lists (docs/SHRIMPL_SPEC.md R15.3), and the filters made from them, for all of its
 * sites: those that block with the same lists share one filter, the largest thing a site keeps in memory. Everything
 * here runs on [io], since reading and parsing takes a second or more.
 */
class BlockLists(private val context: Context) {
    private val io = Executors.newSingleThreadExecutor()

    /** A set of lists as the files are now, so that a newer copy of one makes it another set. */
    data class Edition(val files: List<Copy>)

    /** One list's file, as it was when it was looked at. */
    data class Copy(val list: FilterList, val changed: Long, val size: Long)

    private val shared = mutableMapOf<Edition, WeakReference<FilterEngine>>()

    /** Runs [work] off the main thread, after what was given before. */
    fun run(work: () -> Unit) = io.execute(work)

    /** The copies of [lists] the app has, which may be fewer. */
    fun edition(lists: List<FilterList>): Edition = Edition(
        lists.mapNotNull { list -> file(list).takeIf(File::exists)?.let { Copy(list, it.lastModified(), it.length()) } },
    )

    /** The rules of [edition]; its filter is the one other sites use already, if one does. */
    fun read(edition: Edition): Filters {
        val parsed = ParsedFilters.parse(*edition.files.map { file(it.list).readText() }.toTypedArray())
        shared.values.removeIf { it.get() == null }
        val engine = shared[edition]?.get() ?: parsed.network.also { shared[edition] = WeakReference(it) }
        return Filters(engine, parsed.hiding)
    }

    /** Copies those of [lists] that [versions] says Shrimpl at [authority] has newer. [tag] names the site in the log. */
    fun copyNewer(lists: List<FilterList>, authority: String, versions: Map<FilterList, Long>, tag: String) {
        val now = System.currentTimeMillis()
        lists.forEach { list ->
            val offered = versions[list] ?: 0L
            if (takesListVersion(offered, ownVersion(list), now)) copy(authority, list, offered, tag)
        }
    }

    private fun copy(authority: String, list: FilterList, version: Long, tag: String) {
        try {
            val uri = Uri.Builder().scheme("content").authority(authority).appendPath(AppOptionsSync.LIST_PATH).appendPath(list.id).build()
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("no stream")
            val part = File(dir(), "${list.id}.part")
            input.use { stream -> part.outputStream().use { copyCapped(stream, it) } }
            if (!part.renameTo(file(list))) throw IOException("could not store ${list.id}")
            File(dir(), "${list.id}.version").writeText(version.toString())
        } catch (e: IOException) {
            Log.w(tag, "Couldn't copy ${list.id} from Shrimpl: ${e.message}")
        } catch (e: SecurityException) {
            Log.w(tag, "Shrimpl refused ${list.id}: ${e.message}")
        }
    }

    /** Copies [input] to [output], failing past [MAX_LIST_BYTES], the most Shrimpl itself stores (R15.2). */
    private fun copyCapped(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return
            total += n
            if (total > MAX_LIST_BYTES) throw IOException("list larger than ${MAX_LIST_BYTES / 1024 / 1024} MB")
            output.write(buffer, 0, n)
        }
    }

    private fun ownVersion(list: FilterList): Long =
        File(dir(), "${list.id}.version").takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: 0L

    private fun file(list: FilterList) = File(dir(), "${list.id}.txt")

    private fun dir() = File(context.noBackupFilesDir, "adblock").apply { mkdirs() }

    private companion object {
        /** The largest list copied from Shrimpl, the most Shrimpl stores itself (R15.2). */
        const val MAX_LIST_BYTES = 20L * 1024 * 1024
    }
}

/** How far ahead of this device's clock an offered list version may be; the version is Shrimpl's save time. */
private const val MAX_CLOCK_SKEW_MS = 24 * 60 * 60 * 1000L

/**
 * Whether a list Shrimpl [offered] replaces the app's copy at version [own], at time [now] (T5.9, R15.3).
 * Versions are Shrimpl's save times: one more than [MAX_CLOCK_SKEW_MS] ahead is refused, and an own copy
 * that far ahead counts as none, so a copy taken from an untrusted provider before the builder check
 * can't block Shrimpl's lists for good.
 */
internal fun takesListVersion(offered: Long, own: Long, now: Long): Boolean {
    val latest = now + MAX_CLOCK_SKEW_MS
    val current = if (own > latest) 0L else own
    return offered in (current + 1)..latest
}
