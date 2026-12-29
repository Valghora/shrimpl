package com.valghora.shrimpl.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Material's icons for the home statuses beside Fix required (R2.2, R2.6). They are
// drawn with 2 dp lines, light beside the solid wrench of Fix required; a 2-unit outline in the icon's own
// color (it takes the same tint) brings them to the wrench's weight without changing their shapes.

/** Material's "arrow_upward": an update is ready. */
val UpdateIcon: ImageVector = weightedIcon("Update", "M4,12l1.41,1.41L11,7.83V20h2V7.83l5.58,5.59L20,12l-8,-8 -8,8z")

/**
 * Material's older "replay": the app isn't installed and can be built again. With the added outline the arrow of the one in
 * Material Symbols is hard to make out.
 */
val ReplayIcon: ImageVector = weightedIcon(
    "Replay",
    "M12,5V1L7,6l5,5V7c3.31,0 6,2.69 6,6s-2.69,6 -6,6 -6,-2.69 -6,-6H4c0,4.42 3.58,8 8,8s8,-3.58 8,-8 -3.58,-8 -8,-8z",
)

/**
 * Material's older "refresh", as heavy as the other two: restored changes wait for a rebuild. The wrench that Rebuild has
 * elsewhere is Fix's here, and color alone must not tell the two apart.
 */
val RebuildIcon: ImageVector = weightedIcon(
    "Rebuild",
    "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08" +
        "c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z",
)

/** Material's "swap_horiz", as heavy as the others: the app changes over to this Shrimpl (R11.14). */
val MigrateIcon: ImageVector = weightedIcon("Migrate", "M6.99,11L3,15l3.99,4v-3H14v-2H6.99v-3zM21,9l-3.99,-4v3H10v2h7.01v3L21,9z")

/** Material's "extension", which stands for Plugins: the plugin that made the app can't be used (R17.10). Solid as the wrench is, it needs no outline. */
val PluginIcon: ImageVector = ImageVector.Builder("Plugin", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        PathParser().parsePathString(
            "M20.5,11H19V7c0,-1.1 -0.9,-2 -2,-2h-4V3.5C13,2.12 11.88,1 10.5,1S8,2.12 8,3.5V5H4c-1.1,0 -1.99,0.9 -1.99,2v3.8H3.5c1.49,0 2.7,1.21 2.7,2.7s-1.21,2.7 -2.7,2.7" +
                "H2V20c0,1.1 0.9,2 2,2h3.8v-1.5c0,-1.49 1.21,-2.7 2.7,-2.7 1.49,0 2.7,1.21 2.7,2.7V22H17c1.1,0 2,-0.9 2,-2v-4h1.5c1.38,0 2.5,-1.12 2.5,-2.5S21.88,11 20.5,11z",
        ).toNodes(),
        fill = SolidColor(Color.Black),
    )
    .build()

private fun weightedIcon(name: String, path: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(
        PathParser().parsePathString(path).toNodes(),
        fill = SolidColor(Color.Black),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = OUTLINE,
        strokeLineJoin = StrokeJoin.Round,
    )
    .build()

/** The added outline, in the icons' 24-unit grid. */
private const val OUTLINE = 2f
