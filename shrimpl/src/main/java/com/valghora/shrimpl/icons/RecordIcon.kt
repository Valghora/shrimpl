package com.valghora.shrimpl.icons

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import com.valghora.shrimpl.core.profile.resolvedIconForeground
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.WebAppRecord

/**
 * The icon of [record]'s app as bitmaps, for what Android shows of an app in Shrimpl's own window: its title bar, Recents,
 * shortcut and notifications (docs/SHRIMPL_SPEC.md R16.5). [loadImage] reads an image icon by file name. Drawn as asked, off the
 * main thread.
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
        val layer = IconRenderer.foreground(source, foreground, size)
        Canvas(icon).drawBitmap(layer, 0f, 0f, null)
        layer.recycle()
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
    fun notification(): Bitmap = IconRenderer.notification(source, IconOptions.letterFor(record.profile.name))
}
