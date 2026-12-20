package com.valghora.shrimpl.ui.icons

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.toColorInt
import com.valghora.shrimpl.core.profile.ProfileForm
import com.valghora.shrimpl.core.profile.autoIconForeground
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.icons.IconRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An icon as previews show it: the background color under the adaptive foreground layer. */
class IconLayers(val background: Color, val foreground: ImageBitmap)

/**
 * Preview layers for [icon] with the brand colors [background] and [foreground] (empty: automatic),
 * drawn for an icon shown [size] across, or null while drawing or when it can't be drawn. [loadImage]
 * reads an image icon's bytes by file name. [version] changes when the image behind [icon] changes
 * while [icon] itself (file name, origin) stays the same, such as a newly picked image's bytes or a
 * record's save time; it redraws. Drawn layers are kept in [IconLayersCache], so a row scrolled back
 * into view shows its icon at once.
 */
@Composable
fun rememberIconLayers(
    icon: IconRecord,
    background: String,
    foreground: String,
    size: Dp,
    version: Any? = null,
    loadImage: (String) -> ByteArray,
): State<IconLayers?> {
    // The foreground layer is 108 dp of an icon whose visible part is 72 dp (AdaptiveIcon).
    val pixels = with(LocalDensity.current) { (size * 1.5f).roundToPx() }
    val key = IconLayersCache.Key(icon, background, foreground, version, pixels)
    return produceState(IconLayersCache.get(key), key) {
        // produceState keeps its value when the key changes: the earlier icon shows until this one is drawn.
        IconLayersCache.get(key)?.let {
            value = it
            return@produceState
        }
        value = runCatching {
            val source = withContext(Dispatchers.IO) { icon.toSource(loadImage) }
            withContext(Dispatchers.Default) {
                val back = ProfileForm.color(background)
                val fore = ProfileForm.color(foreground).ifEmpty { autoIconForeground(back) }
                IconLayers(Color(back.toColorInt()), IconRenderer.foreground(source, fore.toColorInt(), pixels).asImageBitmap())
            }
        }.getOrNull()?.also { IconLayersCache.put(key, it) }
    }
}

/**
 * Drawn preview layers, for the whole process: the list, the edit page and the icon tiles show the same
 * few icons again and again. Bounded by the bytes of the bitmaps it holds.
 */
object IconLayersCache {
    /** What a drawing depends on; [version] is compared as given (an app and its save time, or an image's bytes by identity). */
    data class Key(val icon: IconRecord, val background: String, val foreground: String, val version: Any?, val pixels: Int)

    private const val MAX_BYTES = 8 * 1024 * 1024

    private val cache = object : LruCache<Key, IconLayers>(MAX_BYTES) {
        override fun sizeOf(key: Key, value: IconLayers) = value.foreground.width * value.foreground.height * 4
    }

    fun get(key: Key): IconLayers? = cache[key]

    fun put(key: Key, layers: IconLayers) {
        cache.put(key, layers)
    }
}

/** One adaptive icon: the 72dp visible part of the 108dp layers, clipped to [shape]. */
@Composable
fun AdaptiveIcon(layers: IconLayers, shape: Shape, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(shape).background(layers.background), contentAlignment = Alignment.Center) {
        Image(layers.foreground, contentDescription = null, modifier = Modifier.requiredSize(size * 1.5f)) // 108 / 72
    }
}
