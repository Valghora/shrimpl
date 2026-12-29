package com.valghora.shrimpl.plugin

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The certificates in an APK's signature (docs/SHRIMPL_SPEC.md R17.3), for [MadeApp]. They are read from the file, by the format in Android's documentation of
 * APK Signature Scheme v2 and v3: Robolectric, where the tests of a plugin run, can't ask Android for them. Whether the signature is right isn't checked.
 */
internal object ApkSigners {
    private const val END = 0x06054b50
    private const val END_SIZE = 22
    private const val MAX_COMMENT = 0xFFFF
    private const val MAGIC = "APK Sig Block 42"

    /** The size of the block and [MAGIC], which end it. */
    private const val FOOTER = 24
    private val SCHEMES = setOf(0x7109871a, 0xf05368c0.toInt(), 0x1b93ad61)

    /** Each signer's certificate, as [MakerInfo.signer] names it; none for an APK without a signature of these schemes. */
    fun of(apk: File): Set<String> = RandomAccessFile(apk, "r").use { file ->
        val block = file.block() ?: return emptySet()
        val signers = mutableSetOf<String>()
        while (block.hasRemaining()) {
            val pair = block.part(block.long.toInt())
            if (pair.int !in SCHEMES) continue
            val each = pair.part()
            while (each.hasRemaining()) {
                val signed = each.part().part()
                signed.part() // The digests of what is signed.
                val certificate = signed.part().part()
                signers += PluginManifest.sha256(ByteArray(certificate.remaining()).also(certificate::get))
            }
        }
        signers
    }

    /** The pairs of the signing block, which stands right before the ZIP's list of files; null when there is none. */
    private fun RandomAccessFile.block(): ByteBuffer? {
        val tail = read(maxOf(0, length() - END_SIZE - MAX_COMMENT), length())
        val end = (tail.limit() - END_SIZE downTo 0).firstOrNull { tail.getInt(it) == END } ?: return null
        val files = tail.getInt(end + 16).toUInt().toLong()
        if (files < FOOTER) return null
        val footer = read(files - FOOTER, files)
        val size = footer.long
        val magic = ByteArray(MAGIC.length).also(footer::get).decodeToString()
        return if (magic == MAGIC) read(files - size, files - FOOTER) else null
    }

    private fun RandomAccessFile.read(from: Long, to: Long): ByteBuffer {
        val bytes = ByteArray((to - from).toInt())
        seek(from)
        readFully(bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }

    /** The next [size] bytes, by default as many as the number before them says. */
    private fun ByteBuffer.part(size: Int = int): ByteBuffer {
        val part = slice(position(), size).order(ByteOrder.LITTLE_ENDIAN)
        position(position() + size)
        return part
    }
}
