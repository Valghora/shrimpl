package com.valghora.shrimpl.runtime

import android.util.Log
import com.valghora.shrimpl.core.adblock.FilterList
import com.valghora.shrimpl.core.adblock.ParsedFilters
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * The block lists in [folder], each `<id>.txt` (docs/SHRIMPL_SPEC.md R15.3), and the filters made from them, for all of the
 * app's sites: those that block with the same lists share them, the largest thing a site keeps in memory. Everything
 * here runs on [io], since reading and parsing takes a second or more: sites that open together wait for it once, not in turn.
 */
class BlockLists(private val folder: File) {
    private val io = Executors.newSingleThreadExecutor()

    /** A set of lists as the files are now, so that a newer copy of one makes it another set. */
    data class Edition(val files: List<Copy>)

    /** One list's file, as it was when it was looked at. */
    data class Copy(val list: FilterList, val changed: Long, val size: Long)

    private val shared = mutableMapOf<Edition, WeakReference<Filters>>()

    /** Runs [work] off the main thread, after what was given before. */
    fun run(work: () -> Unit) = io.execute(work)

    /** The copies of [lists] the app has, which may be fewer. */
    fun edition(lists: List<FilterList>): Edition = Edition(
        lists.mapNotNull { list -> file(list).takeIf(File::exists)?.let { Copy(list, it.lastModified(), it.length()) } },
    )

    /** The rules of [edition], which another site has already if its [Filters] are still in use. Null when a file can't be read, as while a newer copy replaces it. */
    fun read(edition: Edition): Filters? {
        shared.values.removeIf { it.get() == null }
        shared[edition]?.get()?.let { return it }
        val texts = try {
            edition.files.map { file(it.list).readText() }
        } catch (e: IOException) {
            Log.w("BlockLists", "Can't read the block lists: ${e.message}")
            return null
        }
        val parsed = ParsedFilters.parse(*texts.toTypedArray())
        return Filters(parsed.network, parsed.hiding).also { shared[edition] = WeakReference(it) }
    }

    private fun file(list: FilterList) = File(folder, "${list.id}.txt")
}
