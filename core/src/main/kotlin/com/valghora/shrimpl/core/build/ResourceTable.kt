package com.valghora.shrimpl.core.build

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A `resources.arsc` that can't be read. */
class ResourceTableException(message: String) : RuntimeException(message)

/**
 * The files an APK's resource table (`resources.arsc`) names, by resource type and name
 * (docs/SHRIMPL_SPEC.md R7.4). AGP's release build gives resource files short, unpredictable paths
 * (`res/K8.png`), but the table still names each resource, so the builder finds the template's icons
 * here instead of at fixed paths.
 *
 * Reads every package, type chunks in each encoding aapt2 writes (32-bit offsets, 16-bit offsets,
 * sparse) and entries in both forms (full and compact). An entry that is a map (a style, an array) or
 * whose value isn't a string (a color, a reference) is not a file, so it's skipped.
 */
object ResourceTable {
    private const val TABLE_TYPE = 0x0002
    private const val PACKAGE_TYPE = 0x0200
    private const val TYPE_TYPE = 0x0201

    // ResTable_package: chunk header, id, a 128-character name, then the two pools' offsets.
    private const val PACKAGE_TYPE_STRINGS = 268
    private const val PACKAGE_KEY_STRINGS = 276
    private const val PACKAGE_TYPE_ID_OFFSET = 284
    private const val PACKAGE_HEADER_WITH_TYPE_ID_OFFSET = 288

    private const val FLAG_SPARSE = 0x01
    private const val FLAG_OFFSET16 = 0x02
    private const val NO_ENTRY = -1
    private const val NO_ENTRY16 = 0xFFFF

    private const val ENTRY_FLAG_COMPLEX = 0x0001
    private const val ENTRY_FLAG_COMPACT = 0x0008
    private const val TYPE_STRING = 0x03

    /**
     * The file paths of the resources of [type] named in [names], each with one path per
     * configuration (an icon in `nodpi` has one). A name the table lacks has no key in the result.
     * Throws [ResourceTableException] when [arsc] isn't a resource table or is cut short.
     */
    fun files(arsc: ByteArray, type: String, names: Set<String>): Map<String, List<String>> {
        val buf = ByteBuffer.wrap(arsc).order(ByteOrder.LITTLE_ENDIAN)
        val found = LinkedHashMap<String, MutableList<String>>()
        try {
            if (arsc.size < 8 || u16(buf, 0) != TABLE_TYPE) throw ResourceTableException("not a resource table")
            var values: StringPool? = null
            forEachChunk(buf, u16(buf, 2), minOf(buf.getInt(4), arsc.size)) { at, chunkType, size ->
                when (chunkType) {
                    StringPool.TYPE -> values = StringPool.parse(buf, at)
                    PACKAGE_TYPE -> {
                        val pool = values ?: throw ResourceTableException("a package comes before the value strings")
                        readPackage(buf, at, size, pool, type, names, found)
                    }
                }
            }
        } catch (e: IndexOutOfBoundsException) {
            throw ResourceTableException("the table is cut short: ${e.message}")
        } catch (e: NegativeArraySizeException) {
            throw ResourceTableException("a string has a negative length: ${e.message}")
        } catch (e: IllegalArgumentException) {
            throw ResourceTableException("the table is malformed: ${e.message}")
        }
        return found
    }

    private fun readPackage(
        buf: ByteBuffer,
        at: Int,
        size: Int,
        values: StringPool,
        type: String,
        names: Set<String>,
        found: MutableMap<String, MutableList<String>>,
    ) {
        val headerSize = u16(buf, at + 2)
        val typeNames = StringPool.parse(buf, at + buf.getInt(at + PACKAGE_TYPE_STRINGS)).strings
        val keys = StringPool.parse(buf, at + buf.getInt(at + PACKAGE_KEY_STRINGS)).strings
        // Type ids are 1-based, after any offset a shared library's package declares.
        val typeIdOffset = if (headerSize >= PACKAGE_HEADER_WITH_TYPE_ID_OFFSET) buf.getInt(at + PACKAGE_TYPE_ID_OFFSET) else 0
        forEachChunk(buf, at + headerSize, at + size) { chunk, chunkType, _ ->
            if (chunkType != TYPE_TYPE) return@forEachChunk
            val typeIndex = (buf.get(chunk + 8).toInt() and 0xFF) - 1 - typeIdOffset
            if (typeNames.getOrNull(typeIndex) != type) return@forEachChunk
            forEachEntry(buf, chunk) { entry ->
                val file = fileAt(buf, entry, keys, names) ?: return@forEachEntry
                found.getOrPut(file.first) { mutableListOf() } += values.strings.getOrNull(file.second)
                    ?: throw ResourceTableException("a file names string ${file.second}, which the table lacks")
            }
        }
    }

    /** Calls [visit] with the position of each entry a type chunk at [chunk] has. */
    private inline fun forEachEntry(buf: ByteBuffer, chunk: Int, visit: (entry: Int) -> Unit) {
        val headerSize = u16(buf, chunk + 2)
        val flags = buf.get(chunk + 9).toInt() and 0xFF
        val count = buf.getInt(chunk + 12)
        val entries = chunk + buf.getInt(chunk + 16)
        val offsets = chunk + headerSize
        for (i in 0 until count) {
            val offset = when {
                // Sparse: (index, offset / 4) pairs, one per entry present.
                flags and FLAG_SPARSE != 0 -> u16(buf, offsets + 4 * i + 2) * 4
                flags and FLAG_OFFSET16 != 0 -> u16(buf, offsets + 2 * i).let { if (it == NO_ENTRY16) NO_ENTRY else it * 4 }
                else -> buf.getInt(offsets + 4 * i)
            }
            if (offset != NO_ENTRY) visit(entries + offset)
        }
    }

    /** The entry at [entry] as (its name, its string index) when it is one of [names] and names a file. */
    private fun fileAt(buf: ByteBuffer, entry: Int, keys: List<String>, names: Set<String>): Pair<String, Int>? {
        val first = u16(buf, entry)
        val flags = u16(buf, entry + 2)
        val key: Int
        val dataType: Int
        val data: Int
        if (flags and ENTRY_FLAG_COMPACT != 0) {
            // Compact: the key in place of the size, the value's type in the flags' high byte.
            key = first
            dataType = flags ushr 8
            data = buf.getInt(entry + 4)
        } else {
            if (flags and ENTRY_FLAG_COMPLEX != 0) return null
            key = buf.getInt(entry + 4)
            dataType = buf.get(entry + first + 3).toInt() and 0xFF
            data = buf.getInt(entry + first + 4)
        }
        val name = keys.getOrNull(key) ?: throw ResourceTableException("an entry names key $key, which the table lacks")
        return if (name in names && dataType == TYPE_STRING) name to data else null
    }

    /** Calls [visit] with the start, type and size of each chunk from [start] to [end]. */
    private inline fun forEachChunk(buf: ByteBuffer, start: Int, end: Int, visit: (at: Int, type: Int, size: Int) -> Unit) {
        var at = start
        while (at + 8 <= end) {
            val size = buf.getInt(at + 4)
            if (size < 8 || at + size > end) throw ResourceTableException("a chunk at $at has size $size")
            visit(at, u16(buf, at), size)
            at += size
        }
    }

    private fun u16(buf: ByteBuffer, at: Int): Int = buf.getShort(at).toInt() and 0xFFFF
}
