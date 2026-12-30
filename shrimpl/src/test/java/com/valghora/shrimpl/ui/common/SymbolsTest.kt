package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.get
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Shrimpl's icons (docs/SHRIMPL_SPEC.md R1.3). Each path is read only once its icon shows, so a wrong one would go unseen. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
// Tall enough for every icon twice, one under the other.
@Config(qualifiers = "w411dp-h891dp")
class SymbolsTest {
    @get:Rule
    val compose = createComposeRule()

    private val all = with(Symbols) {
        listOf(
            Add, ArrowBack, ArrowForward, Build, Check, CheckCircle, Close, ContentCopy, Info, KeyboardArrowDown,
            KeyboardArrowRight, KeyboardArrowUp, MoreVert, Refresh, Search, Settings,
        ) + CautionIcon + ErrorIcon
    }

    /** Which pixels of [tag]'s icon are drawn, a row at a time. */
    private fun drawn(tag: String): List<List<Boolean>> {
        val image = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val corner = image[0, 0]
        return List(image.height) { y -> List(image.width) { x -> image[x, y] != corner } }
    }

    private fun show(icons: List<ImageVector>) = compose.setContent {
        Column {
            LayoutDirection.entries.forEach { direction ->
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    icons.forEach { Icon(it, contentDescription = null, modifier = Modifier.testTag("${it.name} $direction")) }
                }
            }
        }
    }

    @Test
    fun everyIconIsDrawnAndOnlyArrowsToASideAreMirrored() {
        show(all)
        val sideways = setOf("ArrowBack", "ArrowForward", "KeyboardArrowRight")
        all.forEach { icon ->
            val left = drawn("${icon.name} ${LayoutDirection.Ltr}")
            val right = drawn("${icon.name} ${LayoutDirection.Rtl}")
            assertTrue("${icon.name} is blank", left.flatten().any { it } && right.flatten().any { it })
            assertEquals("${icon.name} in right-to-left", if (icon.name in sideways) left.map { it.reversed() } else left, right)
        }
    }
}
