package com.valghora.shrimpl.icons

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Log
import androidx.core.graphics.scale
import com.valghora.shrimpl.core.icons.IconException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** Picked and downloaded icon images, normalized before they are stored (docs/SHRIMPL_SPEC.md R10.1). */
object IconImages {
    /** The largest side stored; icon layers are drawn at 432 px, so more only costs space and time. */
    const val MAX_PX = 512

    /** An image up to this size goes into a backup as it is. */
    private const val SMALL_IN_BACKUP = 48 * 1024

    /** Of 100: no difference shows at the size of an icon. */
    private const val BACKUP_QUALITY = 90

    /** The most pixels an image may have once it is made smaller, which take 64 MB. A very long one stays large. */
    private const val MOST_PIXELS = 16L * 1024 * 1024

    /**
     * The most pixels in a file that is whole in memory before it is made smaller ([isReadInParts]): those of a camera's
     * photo of 50 megapixels, which take up to 192 MB. A website's icon of a few bytes can ask for gigabytes.
     */
    private const val MOST_WHOLE_PIXELS = 3 * MOST_PIXELS

    /**
     * An icon image of [bytes], as a [squarePng] is, for a backup (docs/SHRIMPL_SPEC.md R11.12), where a photo as a PNG takes up
     * much of the file: a large one is compressed further. Null when it can't be read.
     */
    fun forBackup(bytes: ByteArray): ByteArray? = if (bytes.size <= SMALL_IN_BACKUP) bytes else try {
        val image = decode(bytes)
        ByteArrayOutputStream().use {
            image.compress(Bitmap.CompressFormat.WEBP_LOSSY, BACKUP_QUALITY, it)
            it.toByteArray()
        }
    } catch (e: IconException) {
        Log.w("Shrimpl", "An icon is left out of a backup: ${e.message}")
        null
    }

    /** [bytes], in any format ImageDecoder reads, as a centered square PNG of at most [MAX_PX]. */
    fun squarePng(bytes: ByteArray): ByteArray = squarePng(decode(bytes))

    /**
     * [bytes], in any format ImageDecoder reads. A large image is made smaller as it is read, so that a camera's photo
     * doesn't take hundreds of megabytes, but to no less than twice [MAX_PX] on its shorter side unless it is very long:
     * Android makes a PNG smaller by leaving pixels out, and [squarePng] blends them in the last step.
     */
    fun decode(bytes: ByteArray): Bitmap = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val shorter = minOf(info.size.width, info.size.height)
            val pixels = info.size.width.toLong() * info.size.height
            var smaller = maxOf(1, shorter / (2 * MAX_PX))
            while (pixels / smaller / smaller > MOST_PIXELS && smaller < shorter / MAX_PX) smaller++
            if (pixels / smaller / smaller > MOST_PIXELS || pixels > MOST_WHOLE_PIXELS && !isReadInParts(info.mimeType, bytes)) {
                throw IconException("This image is too large")
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(smaller)
        }
    } catch (e: IOException) {
        throw IconException("This image can't be read", e)
    }

    /**
     * Whether only the smaller image is in memory while Android reads [bytes]. Any format not known to be read that way,
     * such as a GIF or a HEIF photo, counts as whole in memory.
     */
    private fun isReadInParts(mimeType: String, bytes: ByteArray): Boolean = when (mimeType) {
        // The last byte of the header is 1 when it is interlaced.
        "image/png" -> bytes.getOrNull(28) == 0.toByte()
        "image/jpeg" -> isSequentialJpeg(bytes)
        // Lossy and nothing else. Lossless and transparent ones are whole in memory.
        "image/webp" -> bytes.size > 16 && String(bytes, 12, 4, Charsets.ISO_8859_1) == "VP8 "
        else -> false
    }

    /** Whether a JPEG is stored from top to bottom, not progressively. Its first segment about the picture says so. */
    private fun isSequentialJpeg(bytes: ByteArray): Boolean {
        fun byte(at: Int) = bytes[at].toInt() and 0xFF
        var at = 2
        while (at + 3 < bytes.size && byte(at) == 0xFF) {
            when (byte(at + 1)) {
                0xC0, 0xC1 -> return true
                0xC2, 0xDA -> return false
                // Any number of these can come before a segment.
                0xFF -> at++
                else -> at += 2 + (byte(at + 2) shl 8) + byte(at + 3)
            }
        }
        return false
    }

    /** [bitmap] center-cropped to a square PNG of at most [MAX_PX]; smaller images are not enlarged. */
    fun squarePng(bitmap: Bitmap): ByteArray {
        val side = minOf(bitmap.width, bitmap.height)
        val square = if (bitmap.width == bitmap.height) bitmap else Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
        val sized = if (side > MAX_PX) square.scale(MAX_PX, MAX_PX) else square
        return ByteArrayOutputStream().use { out ->
            sized.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }
}
