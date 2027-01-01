package com.valghora.shrimpl.core.apk

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A string pool chunk of Android's binary resource formats, as aapt2 writes it in compiled XML
 * (the builder's manifest patcher, docs/SHRIMPL_SPEC.md R8.2) and in `resources.arsc` ([ResourceTable]): UTF-8 or UTF-16 strings, and any
 * styles kept as they are. Re-encoding rewrites the strings and keeps the pool unsorted.
 */
class StringPool(
    val strings: MutableList<String>,
    val flags: Int,
    val styleOffsets: IntArray,
    val styleData: ByteArray,
) {
    val utf8 get() = flags and UTF8_FLAG != 0

    /** The pool as a chunk, its strings as they are now. */
    fun encode(): ByteArray {
        val data = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        strings.forEachIndexed { i, s ->
            offsets[i] = data.size()
            if (utf8) {
                val bytes = s.toByteArray(Charsets.UTF_8)
                writeUtf8Length(data, s.length)
                writeUtf8Length(data, bytes.size)
                data.write(bytes)
                data.write(0)
            } else {
                writeUtf16Length(data, s.length)
                for (c in s) {
                    data.write(c.code and 0xFF)
                    data.write(c.code ushr 8)
                }
                data.write(0)
                data.write(0)
            }
        }
        while (data.size() % 4 != 0) data.write(0)

        val stringsStart = HEADER_SIZE + 4 * (strings.size + styleOffsets.size)
        val stylesStart = if (styleOffsets.isEmpty()) 0 else stringsStart + data.size()
        val size = stringsStart + data.size() + styleData.size
        val out = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(TYPE.toShort())
        out.putShort(HEADER_SIZE.toShort())
        out.putInt(size)
        out.putInt(strings.size)
        out.putInt(styleOffsets.size)
        out.putInt(flags and SORTED_FLAG.inv())
        out.putInt(stringsStart)
        out.putInt(stylesStart)
        offsets.forEach(out::putInt)
        styleOffsets.forEach(out::putInt)
        out.put(data.toByteArray())
        out.put(styleData)
        return out.array()
    }

    companion object {
        /** The chunk type of a string pool. */
        const val TYPE = 0x0001
        private const val HEADER_SIZE = 28
        private const val SORTED_FLAG = 0x1
        private const val UTF8_FLAG = 0x100

        /** The pool whose chunk begins at [start] in [buf]. */
        fun parse(buf: ByteBuffer, start: Int): StringPool {
            val size = buf.getInt(start + 4)
            val count = buf.getInt(start + 8)
            val styleCount = buf.getInt(start + 12)
            val flags = buf.getInt(start + 16)
            val stringsStart = start + buf.getInt(start + 20)
            val stylesStart = buf.getInt(start + 24)
            val offsetsAt = start + (buf.getShort(start + 2).toInt() and 0xFFFF)
            val strings = MutableList(count) { i ->
                val at = stringsStart + buf.getInt(offsetsAt + 4 * i)
                if (flags and UTF8_FLAG != 0) readUtf8(buf, at) else readUtf16(buf, at)
            }
            val styleOffsets = IntArray(styleCount) { buf.getInt(offsetsAt + 4 * (count + it)) }
            val styleData = if (styleCount == 0) ByteArray(0) else {
                ByteArray(size - stylesStart).also { buf.get(start + stylesStart, it) }
            }
            return StringPool(strings, flags, styleOffsets, styleData)
        }

        private fun readUtf8(buf: ByteBuffer, at: Int): String {
            var p = at
            p += if (buf.get(p).toInt() and 0x80 != 0) 2 else 1 // length in UTF-16 units
            var byteLength = buf.get(p).toInt() and 0xFF
            if (byteLength and 0x80 != 0) {
                byteLength = ((byteLength and 0x7F) shl 8) or (buf.get(p + 1).toInt() and 0xFF)
                p += 2
            } else {
                p += 1
            }
            return ByteArray(byteLength).also { buf.get(p, it) }.toString(Charsets.UTF_8)
        }

        private fun readUtf16(buf: ByteBuffer, at: Int): String {
            var p = at
            var length = buf.getShort(p).toInt() and 0xFFFF
            p += 2
            if (length and 0x8000 != 0) {
                length = ((length and 0x7FFF) shl 16) or (buf.getShort(p).toInt() and 0xFFFF)
                p += 2
            }
            return String(CharArray(length) { buf.getChar(p + 2 * it) })
        }

        private fun writeUtf8Length(out: ByteArrayOutputStream, length: Int) {
            require(length <= 0x7FFF) { "string too long" }
            if (length > 0x7F) out.write(0x80 or (length ushr 8))
            out.write(length and 0xFF)
        }

        private fun writeUtf16Length(out: ByteArrayOutputStream, length: Int) {
            require(length <= 0x7FFF) { "string too long" }
            out.write(length and 0xFF)
            out.write(length ushr 8)
        }
    }
}

/** One attribute of a start element, edited in place in [Document.tree]. */
