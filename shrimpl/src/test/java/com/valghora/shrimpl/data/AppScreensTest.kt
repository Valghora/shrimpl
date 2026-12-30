package com.valghora.shrimpl.data

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.core.records.RebuildChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The pages a web app opens in Shrimpl (docs/SHRIMPL_SPEC.md R11.11): each opens once, and only with the token
 * Shrimpl made for it.
 */
@RunWith(RobolectricTestRunner::class)
class AppScreensTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val screens = AppScreens()
    private val rebuild = AppScreen.Rebuild("example", RebuildChanges(name = "Another"))

    @Test
    fun aTokenOpensItsPageOnce() {
        val token = screens.add(rebuild)
        assertEquals(rebuild, screens.take(token))
        assertNull(screens.take(token))
    }

    @Test
    fun aGuessOpensNothing() {
        screens.add(rebuild)
        assertNull(screens.take("example"))
    }

    @Test
    fun anAppsNewerPageTakesThePlaceOfItsOlderOneAlone() {
        val older = screens.add(rebuild)
        val other = screens.add(AppScreen.Edit("other", headerColor = true))
        val newer = screens.add(AppScreen.Edit("example", headerColor = false))
        assertNull(screens.take(older))
        assertEquals(AppScreen.Edit("example", headerColor = false), screens.take(newer))
        assertEquals(AppScreen.Edit("other", headerColor = true), screens.take(other))
    }

    @Test
    fun whatTheAppLaunchesCantBeChangedAndOpensShrimpl() {
        val first = screens.pendingIntent(context, rebuild)
        val shadow = shadowOf(first)
        assertTrue(first.isImmutable)
        assertTrue(first.isActivity)
        val intent: Intent = shadow.savedIntent
        assertEquals(ShrimplActivity::class.java.name, intent.component?.className)
        assertEquals(rebuild, screens.take(requireNotNull(intent.getStringExtra(ShrimplActivity.EXTRA_SCREEN))))
        assertNotEquals("two pages share a PendingIntent", first, screens.pendingIntent(context, rebuild))
    }
}
