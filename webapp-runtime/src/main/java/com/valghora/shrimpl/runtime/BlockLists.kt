package com.valghora.shrimpl.runtime

import android.util.Log
import com.valghora.shrimpl.core.adblock.FilterEngine
import com.valghora.shrimpl.core.adblock.FilterList
import com.valghora.shrimpl.core.adblock.ParsedFilters
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * The block lists in [folder], each `<id>.txt` (docs/SHRIMPL_SPEC.md R15.3), and the filters made from them, for all of the
 * app's sites: those that block with the same lists share one filter, the largest thing a site keeps in memory. Everything
 * here runs on [io], since reading and parsing takes a second or more.
 */
class BlockLists(private val folder: File) {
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

    /** The rules of [edition]; its filter is the one other sites use already, if one does. Null when a file can't be read, as while a newer copy replaces it. */
    fun read(edition: Edition): Filters? {
        val texts = try {
            edition.files.map { file(it.list).readText() }
        } catch (e: IOException) {
            Log.w("BlockLists", "Can't read the block lists: ${e.message}")
            return null
        }
        val parsed = ParsedFilters.parse(*texts.toTypedArray())
        shared.values.removeIf { it.get() == null }
        val engine = shared[edition]?.get() ?: parsed.network.also { shared[edition] = WeakReference(it) }
        return Filters(engine, parsed.hiding)
    }

    private fun file(list: FilterList) = File(folder, "${list.id}.txt")
}
