package com.valghora.shrimpl.core.build

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/SHRIMPL_SPEC.md R7.4: the files a resource table names, from the real template (whose release
 * build shortens its resource paths) and from tables written here in each encoding aapt2 can use.
 */
class ResourceTableTest {
    @Test
    fun findsTheTemplatesIconFilesThroughItsTable() {
        ZipFile(TemplateFixture.apk).use { zip ->
            val arsc = zip.getInputStream(zip.getEntry(WebAppBuilder.Paths.RESOURCES)).use { it.readBytes() }
            val files = ResourceTable.files(arsc, "drawable", WebAppBuilder.Icons.ALL)
            assertEquals(WebAppBuilder.Icons.ALL, files.keys)
            files.values.forEach { paths ->
                val path = paths.single()
                assertTrue("$path isn't in the template", zip.getEntry(path) != null)
            }
        }
    }

    @Test
    fun readsEveryOffsetEncodingAndEntryForm() {
        for (offsets in Offsets.entries) {
            for (compact in listOf(false, true)) {
                for (utf8 in listOf(true, false)) {
                    val table = Table(offsets, compact, utf8).bytes()
                    val case = "$offsets, compact=$compact, utf8=$utf8"
                    assertEquals(case, mapOf("icon" to listOf("res/Ab.png")), ResourceTable.files(table, "drawable", setOf("icon", "absent")))
                    assertEquals(case, mapOf("icon" to listOf("res/c1.xml")), ResourceTable.files(table, "color", setOf("icon")))
                    assertEquals(case, emptyMap<String, List<String>>(), ResourceTable.files(table, "drawable", setOf("tint", "style")))
                }
            }
        }
    }

    @Test
    fun aMalformedTableIsAnError() {
        val good = Table(Offsets.DENSE, compact = false, utf8 = true).bytes()
        val cases = mapOf(
            "not a table" to byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12),
            "too short" to byteArrayOf(2, 0),
            "cut short" to good.copyOf(good.size - 40),
            "a chunk too large" to good.copyOf().also { put32(it, 12 + 4, good.size) },
            "a package before the value strings" to Table(Offsets.DENSE, compact = false, utf8 = true, valuesFirst = false).bytes(),
            "a key the table lacks" to Table(Offsets.DENSE, compact = false, utf8 = true, badKey = true).bytes(),
            "a string the table lacks" to Table(Offsets.DENSE, compact = false, utf8 = true, badString = true).bytes(),
        )
        cases.forEach { (case, bytes) ->
            assertThrows(case, ResourceTableException::class.java) { ResourceTable.files(bytes, "drawable", setOf("icon")) }
        }
    }

    private enum class Offsets { DENSE, OFFSET16, SPARSE }

    /**
     * A one-package table: drawable `icon` (a file), `tint` (a color, not a file) and `style` (a map),
     * with a gap between them, and color `icon` (a file), so a name in another type is told apart.
     */
    private class Table(
        val offsets: Offsets,
        val compact: Boolean,
        val utf8: Boolean,
        val valuesFirst: Boolean = true,
        val badKey: Boolean = false,
        val badString: Boolean = false,
    ) {
        private val values = listOf("res/Ab.png", "res/c1.xml")
        private val keys = listOf("icon", "tint", "style")

        fun bytes(): ByteArray {
            val valuePool = pool(values)
            val pkg = packageChunk()
            val body = if (valuesFirst) valuePool + pkg else pkg + valuePool
            return header(TABLE, 12, 12 + body.size) { putInt(1) } + body
        }

        private fun pool(strings: List<String>) = StringPool(strings.toMutableList(), if (utf8) 0x100 else 0, IntArray(0), ByteArray(0)).encode()

        private fun packageChunk(): ByteArray {
            val types = pool(listOf("color", "drawable"))
            val keyPool = pool(keys)
            val drawables = typeChunk(
                id = 2,
                entries = listOf(
                    0 to Entry.File(key = if (badKey) 9 else 0, string = if (badString) 9 else 0),
                    2 to Entry.Color(key = 1),
                    3 to Entry.Map(key = 2),
                ),
                count = 4,
            )
            val colors = typeChunk(id = 1, entries = listOf(0 to Entry.File(key = 0, string = 1)), count = 1)
            val body = types + keyPool + colors + drawables
            return header(PACKAGE, PACKAGE_HEADER, PACKAGE_HEADER + body.size) {
                putInt(0x7F)
                put(ByteArray(256))
                putInt(PACKAGE_HEADER) // type strings
                putInt(0)
                putInt(PACKAGE_HEADER + types.size) // key strings
                putInt(0)
                putInt(0) // type id offset
            } + body
        }

        private sealed class Entry(val key: Int) {
            class File(key: Int, val string: Int) : Entry(key)
            class Color(key: Int) : Entry(key)
            class Map(key: Int) : Entry(key)
        }

        /** A type chunk with [entries] at their indices among [count]. */
        private fun typeChunk(id: Int, entries: List<Pair<Int, Entry>>, count: Int): ByteArray {
            val data = ByteArrayOutputStream()
            val offsetOf = entries.associate { (index, entry) ->
                index to data.size().also { data.write(entry(entry)) }
            }
            val offsetTable = ByteArrayOutputStream()
            val entryCount = when (offsets) {
                Offsets.DENSE -> count.also { repeat(count) { offsetTable.write(int32(offsetOf[it] ?: -1)) } }
                Offsets.OFFSET16 -> count.also { repeat(count) { offsetTable.write(int16(offsetOf[it]?.div(4) ?: 0xFFFF)) } }
                Offsets.SPARSE -> entries.size.also { entries.forEach { (index, _) -> offsetTable.write(int16(index) + int16(offsetOf.getValue(index) / 4)) } }
            }
            while (offsetTable.size() % 4 != 0) offsetTable.write(0)
            val headerSize = 20 + CONFIG_SIZE
            val flags = when (offsets) {
                Offsets.DENSE -> 0
                Offsets.OFFSET16 -> 0x02
                Offsets.SPARSE -> 0x01
            }
            val entriesStart = headerSize + offsetTable.size()
            return header(TYPE, headerSize, entriesStart + data.size()) {
                put(id.toByte())
                put(flags.toByte())
                putShort(0)
                putInt(entryCount)
                putInt(entriesStart)
                putInt(CONFIG_SIZE)
                put(ByteArray(CONFIG_SIZE - 4))
            } + offsetTable.toByteArray() + data.toByteArray()
        }

        private fun entry(entry: Entry): ByteArray = when (entry) {
            is Entry.Map -> int16(16) + int16(0x0001) + int32(entry.key) + int32(0) + int32(0)
            is Entry.File -> value(entry.key, STRING, entry.string)
            is Entry.Color -> value(entry.key, COLOR, 0xFF00FF00.toInt())
        }

        private fun value(key: Int, type: Int, data: Int): ByteArray =
            if (compact) {
                int16(key) + int16(0x0008 or (type shl 8)) + int32(data)
            } else {
                int16(8) + int16(0) + int32(key) + int16(8) + byteArrayOf(0, type.toByte()) + int32(data)
            }
    }

    private companion object {
        const val TABLE = 0x0002
        const val PACKAGE = 0x0200
        const val TYPE = 0x0201
        const val PACKAGE_HEADER = 288
        const val CONFIG_SIZE = 64
        const val STRING = 0x03
        const val COLOR = 0x1D

        fun header(type: Int, headerSize: Int, size: Int, rest: ByteBuffer.() -> Unit): ByteArray =
            ByteBuffer.allocate(headerSize).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(type.toShort())
                putShort(headerSize.toShort())
                putInt(size)
                rest()
            }.array()

        fun int16(value: Int): ByteArray = byteArrayOf(value.toByte(), (value ushr 8).toByte())

        fun int32(value: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

        fun put32(bytes: ByteArray, at: Int, value: Int) {
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(at, value)
        }
    }
}
