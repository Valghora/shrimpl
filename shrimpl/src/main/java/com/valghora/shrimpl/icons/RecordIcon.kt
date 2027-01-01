package com.valghora.shrimpl.icons

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import com.valghora.shrimpl.core.icons.IconException
import com.valghora.shrimpl.core.profile.resolvedIconForeground
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.WebAppRecord
import java.io.IOException

/**
 * The icon of [record]'s app as bitmaps, for what Android shows of an app in Shrimpl's own window: its title bar, Recents,
 * shortcut and notifications (docs/SHRIMPL_SPEC.md R16.5). [loadImage] reads an image icon by file name. Drawn as asked, off the
 * main thread. What can't be drawn, as an image that can't be read, leaves a plain icon: no build checked it first, and the app
 * works without.
 */
class RecordIcon(private val record: WebAppRecord, loadImage: (String) -> ByteArray) {
    private val source by lazy { record.iconOptions.icon.toSource(loadImage) }
    private val background = record.profile.iconBackground.toColorInt()
    private val foreground = record.profile.resolvedIconForeground.toColorInt()

    /** Whether [other]'s app looks the same. */
    fun isOf(other: WebAppRecord) = record.iconOptions == other.iconOptions && record.updatedAt == other.updatedAt

    /** Both layers of the adaptive icon in a square of [size] pixels, of which a launcher shows the middle two thirds. */
    fun adaptive(size: Int): Bitmap {
        val icon = createBitmap(size, size)
        icon.eraseColor(background)
        drawn { IconRenderer.foreground(source, foreground, size) }?.let { layer ->
            Canvas(icon).drawBitmap(layer, 0f, 0f, null)
            layer.recycle()
        }
        return icon
    }

    /** The icon as a circle of [size] pixels. */
    fun round(size: Int): Bitmap {
        // The visible part of an adaptive icon is 72 of its 108 dp.
        val whole = adaptive(size * 3 / 2)
        val shown = createBitmap(size, size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(whole, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setTranslate(-size / 4f, -size / 4f) })
        }
        Canvas(shown).drawCircle(size / 2f, size / 2f, size / 2f, paint)
        whole.recycle()
        return shown
    }

    /** The white icon of its notifications. */
    fun notification(): Bitmap = drawn { IconRenderer.notification(source, IconOptions.letterFor(record.profile.name)) }
        ?: createBitmap(PLAIN_SIZE, PLAIN_SIZE).also {
            Canvas(it).drawCircle(PLAIN_SIZE / 2f, PLAIN_SIZE / 2f, PLAIN_SIZE / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        }

    private fun drawn(draw: () -> Bitmap): Bitmap? = try {
        draw()
    } catch (e: IconException) {
        Log.w("Shrimpl", "The icon of ${record.appId} can't be drawn: ${e.message}")
        null
    } catch (e: IOException) {
        Log.w("Shrimpl", "The icon of ${record.appId} can't be read: ${e.message}")
        null
    }

    private companion object {
        const val PLAIN_SIZE = 96
    }
}
