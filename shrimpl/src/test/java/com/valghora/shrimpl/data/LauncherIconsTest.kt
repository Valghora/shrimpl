package com.valghora.shrimpl.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** docs/SHRIMPL_SPEC.md R2.7: Shrimpl's launcher icon is one enabled activity alias of 24. */
@RunWith(RobolectricTestRunner::class)
class LauncherIconsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val packageManager = context.packageManager

    private fun component(icon: AppIcon) = ComponentName(context, "com.valghora.shrimpl.${icon.alias}")

    /** The aliases that answer the launcher's query: what a home screen would list. */
    private fun launcherEntries(): List<String> = AppIcon.entries.filter { icon ->
        when (packageManager.getComponentEnabledSetting(component(icon))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ->
                packageManager.getActivityInfo(component(icon), PackageManager.MATCH_DISABLED_COMPONENTS).enabled
            else -> false
        }
    }.map { it.alias }

    @Test
    fun everyIconHasItsAliasInTheManifestAndOnlyOriginalStartsEnabled() {
        AppIcon.entries.forEach { icon ->
            val info = packageManager.getActivityInfo(component(icon), PackageManager.MATCH_DISABLED_COMPONENTS)
            assertEquals("${icon.alias} opens Shrimpl's activity", "com.valghora.shrimpl.ShrimplActivity", info.targetActivity)
        }
        assertEquals(listOf("MainActivity"), launcherEntries())
        assertEquals(AppIcon.ORIGINAL, LauncherIcons(context).current.value)
    }

    @Test
    fun choosingAnIconLeavesItTheOnlyLauncherEntryAndIsReadBack() {
        val icons = LauncherIcons(context)
        icons.set(AppIcon.LEMON)
        assertEquals(AppIcon.LEMON, icons.current.value)
        assertEquals(listOf("IconLemon"), launcherEntries())
        assertEquals("a new start reads the choice back", AppIcon.LEMON, LauncherIcons(context).current.value)

        icons.set(AppIcon.ORIGINAL)
        assertEquals(listOf("MainActivity"), launcherEntries())
        assertEquals(AppIcon.ORIGINAL, LauncherIcons(context).current.value)
    }
}
