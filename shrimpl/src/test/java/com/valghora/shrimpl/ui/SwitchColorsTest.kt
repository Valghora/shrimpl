package com.valghora.shrimpl.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.valghora.shrimpl.ui.common.settingsSwitchColors
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** R1.6: a switch's check shows on its thumb, whatever the wallpaper theme. */
@RunWith(RobolectricTestRunner::class)
class SwitchColorsTest {
    @get:Rule
    val compose = createComposeRule()

    /**
     * Material's defaults for a wallpaper color, and the monochrome theme, whose dark scheme puts a black
     * onPrimaryContainer under a near-black onPrimary: the case seen on a device.
     */
    private val schemes = mapOf(
        "blue light" to lightColorScheme(primary = Color(0xFF3F5F90), onPrimary = Color.White, onPrimaryContainer = Color(0xFF254777)),
        "blue dark" to darkColorScheme(primary = Color(0xFFA9C7FF), onPrimary = Color(0xFF0B305F), onPrimaryContainer = Color(0xFFD6E3FF)),
        "monochrome light" to lightColorScheme(primary = Color.Black, onPrimary = Color(0xFFE2E2E2), onPrimaryContainer = Color.White),
        "monochrome dark" to darkColorScheme(primary = Color.White, onPrimary = Color(0xFF1B1B1B), onPrimaryContainer = Color.Black),
    )

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test
    fun theCheckContrastsWithTheThumbUnderEveryScheme() {
        val seen = mutableMapOf<String, SwitchColors>()
        compose.setContent {
            schemes.forEach { (name, scheme) -> MaterialTheme(colorScheme = scheme) { seen[name] = settingsSwitchColors() } }
        }
        compose.waitForIdle()
        seen.forEach { (name, colors) ->
            val ratio = contrast(colors.checkedIconColor, colors.checkedThumbColor)
            assertTrue("$name: the check is $ratio:1 against the thumb", ratio >= 3f)
        }
    }
}
