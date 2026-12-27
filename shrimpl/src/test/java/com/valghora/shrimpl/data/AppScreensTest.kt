package com.valghora.shrimpl.data

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.valghora.shrimpl.ShrimplActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The edit pages web apps open in Shrimpl (docs/SHRIMPL_SPEC.md R11.11): each opens once, and only with the token
 * Shrimpl made for it.
 */
@RunWith(RobolectricTestRunner::class)
class AppScreensTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val screens = AppScreens()

    @Test
    fun aTokenOpensItsPageOnce() {
        val token = screens.add("example")
        assertEquals("example", screens.take(token))
        assertNull(screens.take(token))
    }

    @Test
    fun aGuessOpensNothing() {
        screens.add("example")
        assertNull(screens.take("example"))
    }

    @Test
    fun anAppsNewerPageTakesThePlaceOfItsOlderOneAlone() {
        val older = screens.add("example")
        val other = screens.add("other")
        val newer = screens.add("example")
        assertNull(screens.take(older))
        assertEquals("example", screens.take(newer))
        assertEquals("other", screens.take(other))
    }

    @Test
    fun whatTheAppLaunchesCantBeChangedAndOpensShrimpl() {
        val first = screens.pendingIntent(context, "example")
        val shadow = shadowOf(first)
        assertTrue(first.isImmutable)
        assertTrue(first.isActivity)
        val intent: Intent = shadow.savedIntent
        assertEquals(ShrimplActivity::class.java.name, intent.component?.className)
        assertEquals("example", screens.take(requireNotNull(intent.getStringExtra(ShrimplActivity.EXTRA_SCREEN))))
        assertNotEquals("two pages share a PendingIntent", first, screens.pendingIntent(context, "example"))
    }
}
