package com.valghora.shrimpl.ui.icons

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * Icon previews on Home and the icon tiles (docs/SHRIMPL_SPEC.md R2.6, R10.1): drawn at the size they
 * show, and drawn once, so a row scrolled back into view has its icon at once.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class IconPreviewTest {
    @get:Rule
    val compose = createComposeRule()

    private val icon = IconRecord.letter('p')

    @Test
    fun aPreviewIsDrawnAtItsSizeAndOnce() {
        var layers: IconLayers? = null
        var density: Density? = null
        compose.setContent {
            density = LocalDensity.current
            val drawn by rememberIconLayers(icon, "#3367D6", "", 48.dp, version = 1L) { error("a letter reads no file") }
            layers = drawn
        }
        compose.waitUntil(5_000) { layers != null }
        val first = checkNotNull(layers)
        // The layer is 108 dp for an icon whose visible part is 72 dp, so 1.5 times the icon's size.
        assertEquals(with(checkNotNull(density)) { 72.dp.roundToPx() }, first.foreground.width)
        val key = IconLayersCache.Key(icon, "#3367D6", "", 1L, first.foreground.width)
        assertSame(first, IconLayersCache.get(key))
    }

    /** Saved images share file names across apps and saves; the tiles' previews are told apart by [storedVersion]. */
    @Test
    fun aStoredImageIsDrawnAgainForAnotherAppOrSave() {
        val png = ByteArrayOutputStream().also { out ->
            Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, out)
        }.toByteArray()
        val website = IconRecord.image(maskable = false, origin = "Website", file = "icon.png")
        var version: Any? by mutableStateOf("first.app" to 1L)
        var reads = 0
        var density: Density? = null
        compose.setContent {
            density = LocalDensity.current
            IconTiles(
                icons = IconOptions(selected = IconOptions.Option.WEBSITE, website = website),
                background = "#FFFFFF",
                foreground = "",
                newImages = emptyMap(),
                storedVersion = version,
                loadImage = { reads++; png },
                onSelect = {},
                onCustom = {},
            )
        }
        val pixels = with(checkNotNull(density)) { 84.dp.roundToPx() } // 1.5 times the tile's 56 dp icon
        fun cached(v: Any?) = IconLayersCache.get(IconLayersCache.Key(website, "#FFFFFF", "", v, pixels))
        compose.waitUntil(5_000) { cached("first.app" to 1L) != null }

        version = "second.app" to 1L
        compose.waitForIdle()
        compose.waitUntil(5_000) { cached("second.app" to 1L) != null }
        version = "second.app" to 2L
        compose.waitForIdle()
        compose.waitUntil(5_000) { cached("second.app" to 2L) != null }

        assertEquals(3, reads)
        assertNotNull(cached("first.app" to 1L))
    }
}
