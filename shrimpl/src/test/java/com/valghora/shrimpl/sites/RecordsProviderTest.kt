package com.valghora.shrimpl.sites

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.data.WebAppStore
import com.valghora.shrimpl.ui.TestApps
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowBinder

/** What a site window changes ends in its app's record (docs/SHRIMPL_SPEC.md R16.3), and nobody but Shrimpl can send it. */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class RecordsProviderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val provider = Robolectric.setupContentProvider(RecordsProvider::class.java)
    private val app = TestApps.example.copy(backend = BackendRef.SITE_WINDOW, windowKey = "key1")

    @Before
    fun save() = runBlocking { context.container.store.save(app, emptyMap()) }

    /** The record as the process of the windows reads it. */
    private fun saved() = requireNotNull(WebAppStore.read(context, app.appId)).profile

    private fun change(key: String) =
        provider.call(RecordsProvider.METHOD_CHANGE, key, Bundle().apply { putString(RecordsProvider.KEY_CHANGES, LiveChanges(darkMode = DarkMode.DARK).encode()) })

    @Test
    fun aChangeIsSavedForItsSiteAlone() {
        change("key of an app that was removed")
        assertEquals(DarkMode.LIGHT, saved().darkMode)
        change("key1")
        assertEquals(DarkMode.DARK, saved().darkMode)
    }

    /** R16.5 */
    @Test
    fun aRefusedPermissionTurnsItsSettingOff() {
        assertEquals(true, saved().allowNotifications)
        provider.call(
            RecordsProvider.METHOD_REFUSE, "key1",
            Bundle().apply { putStringArray(RecordsProvider.KEY_PERMISSIONS, arrayOf(Manifest.permission.POST_NOTIFICATIONS)) },
        )
        assertEquals(false, saved().allowNotifications)
    }

    @Test
    fun itOpensTheEditPageOfItsSite() {
        assertNotNull(provider.call(RecordsProvider.METHOD_EDIT, "key1", null)?.getParcelable(RecordsProvider.KEY_SCREEN, PendingIntent::class.java))
        assertNull(provider.call(RecordsProvider.METHOD_EDIT, null, null))
    }

    @Test
    fun anotherAppIsTurnedDown() {
        ShadowBinder.setCallingUid(12345)
        try {
            assertThrows(SecurityException::class.java) { change("key1") }
        } finally {
            ShadowBinder.reset()
        }
    }
}
