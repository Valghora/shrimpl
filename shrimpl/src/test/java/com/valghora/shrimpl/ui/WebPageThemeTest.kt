package com.valghora.shrimpl.ui

import android.util.TypedValue
import androidx.activity.ComponentActivity
import com.google.android.material.color.DynamicColors
import com.valghora.shrimpl.runtime.DarkTheme
import com.valghora.shrimpl.runtime.OptionRows
import com.valghora.shrimpl.runtime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** docs/TEMPLATE_SPEC.md T3.1, T6.21: Dark mode changes only what the page hears, not the colors of what opens over it. */
@RunWith(RobolectricTestRunner::class)
class WebPageThemeTest {
    @Test
    fun theWebViewKeepsTheWallpapersColors() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).apply { get().setTheme(R.style.SiteTheme) }.setup().get()
        val primary = androidx.appcompat.R.attr.colorPrimary
        val materials = OptionRows.color(activity, primary)
        DynamicColors.applyToActivityIfAvailable(activity)
        val wallpapers = OptionRows.color(activity, primary)
        assertNotEquals("no colors of the wallpaper here", materials, wallpapers)
        listOf(true, false).forEach { dark ->
            val page = DarkTheme.siteContext(activity, dark)
            assertEquals(wallpapers, OptionRows.color(page, primary))
            val light = TypedValue().also { page.theme.resolveAttribute(android.R.attr.isLightTheme, it, true) }
            assertEquals(!dark, light.data != 0)
        }
    }
}
