package com.valghora.shrimpl.webapp

import android.content.Context
import android.net.Uri
import android.util.Log
import com.valghora.shrimpl.core.adblock.FilterList
import com.valghora.shrimpl.core.records.AppOptionsSync
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The app's own copies of Shrimpl's block lists (docs/SHRIMPL_SPEC.md R15.3), in [folder]. */
class CopiedLists(private val context: Context) {
    val folder = File(context.noBackupFilesDir, "adblock")

    /** Copies those of [lists] that [versions] says Shrimpl at [authority] has newer. */
    fun copyNewer(lists: List<FilterList>, authority: String, versions: Map<FilterList, Long>) {
        val now = System.currentTimeMillis()
        lists.forEach { list ->
            val offered = versions[list] ?: 0L
            if (takesListVersion(offered, ownVersion(list), now)) copy(authority, list, offered)
        }
    }

    private fun copy(authority: String, list: FilterList, version: Long) {
        try {
            val uri = Uri.Builder().scheme("content").authority(authority).appendPath(AppOptionsSync.LIST_PATH).appendPath(list.id).build()
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("no stream")
            folder.mkdirs()
            val part = File(folder, "${list.id}.part")
            input.use { stream -> part.outputStream().use { copyCapped(stream, it) } }
            if (!part.renameTo(file(list))) throw IOException("could not store ${list.id}")
            File(folder, "${list.id}.version").writeText(version.toString())
        } catch (e: IOException) {
            Log.w(WebApp.profile.appId, "Couldn't copy ${list.id} from Shrimpl: ${e.message}")
        } catch (e: SecurityException) {
            Log.w(WebApp.profile.appId, "Shrimpl refused ${list.id}: ${e.message}")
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
        File(folder, "${list.id}.version").takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: 0L

    private fun file(list: FilterList) = File(folder, "${list.id}.txt")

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
