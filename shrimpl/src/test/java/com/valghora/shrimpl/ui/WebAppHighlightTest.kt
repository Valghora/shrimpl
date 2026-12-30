package com.valghora.shrimpl.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.core.graphics.ColorUtils
import com.valghora.shrimpl.runtime.OptionRows
import com.valghora.shrimpl.runtime.R
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/** docs/TEMPLATE_SPEC.md T5.5, T5.8: what the pointer, a press and the keyboard are on shows as strongly as the design standard says. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebAppHighlightTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val context = ContextThemeWrapper(activity, R.style.SiteTheme)
    private val view = View(context).apply {
        background = OptionRows.selectableBackground(context)
        activity.setContentView(this)
    }

    /** How much of what is on the surface shows over white in the view's state once it has faded in, in percent. */
    private fun strength(): Float {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        view.draw(Canvas(bitmap))
        val on = OptionRows.color(context, com.google.android.material.R.attr.colorOnSurface)
        val full = 255 - Color.green(ColorUtils.compositeColors(on, Color.WHITE))
        return 100f * (255 - Color.green(bitmap.getPixel(4, 4))) / full
    }

    @Test
    fun aHighlightIsAsStrongAsTheStandardSays() {
        assertEquals("at rest", 0f, strength(), 0f)
        view.isHovered = true
        assertEquals("under the pointer", 8f, strength(), 1f)
        view.isPressed = true
        assertEquals("selected with the pointer", 10f, strength(), 1f)
        view.isPressed = false
        view.isHovered = false
        view.isFocusableInTouchMode = true
        view.requestFocus()
        assertEquals("with the focus", 10f, strength(), 1f)
    }
}
