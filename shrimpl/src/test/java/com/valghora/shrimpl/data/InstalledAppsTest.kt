package com.valghora.shrimpl.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Home's view of an installed web app (docs/SHRIMPL_SPEC.md R2.2): the icon is drawn once per install,
 * and an unchanged package keeps its value, so a refresh neither redraws icons nor recomposes rows.
 */
@RunWith(RobolectricTestRunner::class)
class InstalledAppsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val packageName = "com.valghora.shrimpl.app.example"

    private fun install(versionCode: Long, lastUpdated: Long) {
        val info = PackageInfo().apply {
            this.packageName = this@InstalledAppsTest.packageName
            longVersionCode = versionCode
            lastUpdateTime = lastUpdated
            applicationInfo = ApplicationInfo().apply { this.packageName = this@InstalledAppsTest.packageName }
        }
        shadowOf(context.packageManager).installPackage(info)
        shadowOf(context.packageManager).setApplicationIcon(packageName, ColorDrawable(Color.BLUE))
    }

    @Test
    fun drawsTheIconAtTileSize() {
        install(versionCode = 1, lastUpdated = 10)
        val app = checkNotNull(InstalledApps.find(context, packageName))
        val px = (InstalledApps.ICON_DP * context.resources.displayMetrics.density).toInt()
        assertEquals(px, app.icon.width)
        assertEquals(px, app.icon.height)
    }

    @Test
    fun anUnchangedPackageKeepsItsValue() {
        install(versionCode = 1, lastUpdated = 10)
        val first = checkNotNull(InstalledApps.find(context, packageName))
        assertSame(first, InstalledApps.find(context, packageName, first))
    }

    @Test
    fun anUpdatedPackageIsReadAgain() {
        install(versionCode = 1, lastUpdated = 10)
        val first = checkNotNull(InstalledApps.find(context, packageName))
        install(versionCode = 2, lastUpdated = 20)
        val second = checkNotNull(InstalledApps.find(context, packageName, first))
        assertNotSame(first, second)
        assertEquals(2L, second.versionCode)
    }

    @Test
    fun anUninstalledPackageIsNull() {
        assertNull(InstalledApps.find(context, packageName))
    }
}
