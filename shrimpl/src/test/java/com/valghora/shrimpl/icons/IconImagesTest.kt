package com.valghora.shrimpl.icons

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import com.valghora.shrimpl.core.icons.IconException
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Images for icons (docs/SHRIMPL_SPEC.md R10.1), which can be any size a camera or a website makes them. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class IconImagesTest {
    /** A PNG of [width] by [height]: red at both ends, with a blue square in the middle. */
    private fun image(width: Int, height: Int): ByteArray {
        val side = minOf(width, height)
        return file(width, height, Bitmap.CompressFormat.PNG) {
            drawColor(Color.RED)
            clipRect((width - side) / 2, (height - side) / 2, (width + side) / 2, (height + side) / 2)
            drawColor(Color.BLUE)
        }
    }

    private fun file(width: Int, height: Int, format: Bitmap.CompressFormat, draw: Canvas.() -> Unit): ByteArray {
        val bitmap = createBitmap(width, height)
        Canvas(bitmap).draw()
        return ByteArrayOutputStream().also { bitmap.compress(format, 100, it) }.toByteArray()
    }

    /** A PNG of a few bytes that says it is [width] by [height]. */
    private fun claimed(width: Int, height: Int, interlaced: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        fun chunk(type: String, body: ByteArray) {
            val named = type.toByteArray() + body
            data.writeInt(body.size)
            data.write(named)
            data.writeInt(CRC32().apply { update(named) }.value.toInt())
        }
        data.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
        val header = ByteArrayOutputStream()
        DataOutputStream(header).run {
            writeInt(width)
            writeInt(height)
            // 8 bits a channel, with color and transparency.
            write(byteArrayOf(8, 6, 0, 0, if (interlaced) 1 else 0))
        }
        chunk("IHDR", header.toByteArray())
        chunk("IDAT", ByteArray(0))
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    @Test
    fun aLargePhotoIsNeverWholeInMemory() {
        val read = IconImages.decode(image(5000, 3000))
        assertTrue("read at ${read.width} x ${read.height}", read.height in 2 * IconImages.MAX_PX until 4 * IconImages.MAX_PX)
        assertEquals("the photo's shape", 5000f / 3000, read.width.toFloat() / read.height, 0.01f)
    }

    @Test
    fun aLargePhotosMiddleIsTheIcon() {
        val png = IconImages.squarePng(image(5000, 3000))
        val icon = BitmapFactory.decodeByteArray(png, 0, png.size)
        assertEquals(IconImages.MAX_PX to IconImages.MAX_PX, icon.width to icon.height)
        // A pixel in from the edges, which are blended with what is beside them.
        for (at in listOf(1, IconImages.MAX_PX / 2, IconImages.MAX_PX - 2)) assertEquals("at $at", Color.BLUE, icon[at, at])
    }

    /** Black and white lines one pixel wide are gray at half the size. With every other pixel left out they are all one of the two. */
    @Test
    fun aLargePngIsBlendedAsItGetsSmaller() {
        val size = 2 * IconImages.MAX_PX
        val lines = file(size, size, Bitmap.CompressFormat.PNG) {
            drawColor(Color.WHITE)
            for (x in 0 until size step 2) drawRect(x.toFloat(), 0f, x + 1f, size.toFloat(), Paint())
        }
        val png = IconImages.squarePng(lines)
        val middle = BitmapFactory.decodeByteArray(png, 0, png.size)[IconImages.MAX_PX / 2, IconImages.MAX_PX / 2]
        assertTrue("the middle is ${Integer.toHexString(middle)}", Color.red(middle) in 0x60..0xA0)
    }

    @Test
    fun aSmallImageKeepsItsSize() {
        val png = IconImages.squarePng(image(300, 200))
        val icon = BitmapFactory.decodeByteArray(png, 0, png.size)
        assertEquals(200 to 200, icon.width to icon.height)
    }

    /** A website's icon of a few bytes can ask for gigabytes. */
    @Test
    fun anImageTooLargeToReadIsRefused() {
        val e = assertThrows(IconException::class.java) { IconImages.decode(claimed(1_000_000, 1_000)) }
        assertEquals("This image is too large", e.message)
    }

    /**
     * Android makes these smaller only once all of it is in memory. The others of the same size are read, or would be if
     * their few bytes had a picture.
     */
    @Test
    fun aFileThatIsWholeInMemoryFirstHasALowerLimit() {
        val width = 8192
        val height = 6145
        val white: Canvas.() -> Unit = { drawColor(Color.WHITE) }
        val jpeg = file(16, 16, Bitmap.CompressFormat.JPEG, white).also { it.putShorts(it.frame() + 5, height, width) }
        val progressive = jpeg.copyOf().also { it[it.frame() + 1] = 0xC2.toByte() }
        val lossy = webp(Bitmap.CompressFormat.WEBP_LOSSY, "VP8 ").also { it.putShorts(26, width.reversedBytes(), height.reversedBytes()) }
        val lossless = webp(Bitmap.CompressFormat.WEBP_LOSSLESS, "VP8L").also {
            // 14 bits each, from the lowest: one less than the width, then than the height.
            val sizes = (width - 1) or ((height - 1) shl 14)
            it.putShorts(21, (sizes and 0xFFFF).reversedBytes(), (sizes ushr 16).reversedBytes())
        }
        val gif = "GIF89a".toByteArray() + ByteArray(7).also { it.putShorts(0, width.reversedBytes(), height.reversedBytes()) } +
            byteArrayOf(0x2C, 0, 0, 0, 0, 0, 0, 0, 0, 0).also { it.putShorts(5, width.reversedBytes(), height.reversedBytes()) } + byteArrayOf(2, 0, 0x3B)
        val messages = mapOf(
            "PNG" to claimed(width, height), "interlaced PNG" to claimed(width, height, interlaced = true),
            "JPEG" to jpeg, "progressive JPEG" to progressive, "lossy WebP" to lossy, "lossless WebP" to lossless, "GIF" to gif,
        ).mapValues { (_, bytes) -> runCatching { IconImages.decode(bytes) }.exceptionOrNull()?.message }
        assertEquals(setOf("interlaced PNG", "progressive JPEG", "lossless WebP", "GIF"), messages.filterValues { it == "This image is too large" }.keys)
    }

    /** A white WebP with only its picture, the part named [chunk]. Android's own have a color profile before it. */
    private fun webp(format: Bitmap.CompressFormat, chunk: String): ByteArray {
        val whole = file(16, 16, format) { drawColor(Color.WHITE) }
        val picture = whole.copyOfRange(String(whole, Charsets.ISO_8859_1).indexOf(chunk), whole.size)
        return "RIFF".toByteArray() + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(4 + picture.size).array() + "WEBP".toByteArray() + picture
    }

    /** Where a JPEG's frame starts, whose marker says how it is stored. */
    private fun ByteArray.frame() = (0 until size - 1).first { this[it] == 0xFF.toByte() && this[it + 1] == 0xC0.toByte() }

    private fun ByteArray.putShorts(at: Int, vararg values: Int) = values.forEachIndexed { i, value ->
        this[at + 2 * i] = (value shr 8).toByte()
        this[at + 2 * i + 1] = value.toByte()
    }

    private fun Int.reversedBytes() = ((this and 0xFF) shl 8) or (this shr 8)
}
