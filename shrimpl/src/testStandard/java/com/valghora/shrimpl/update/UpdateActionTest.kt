package com.valghora.shrimpl.update

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.backend.Installers
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplApp
import com.valghora.shrimpl.core.update.Release
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

/**
 * docs/SHRIMPL_SPEC.md R14.5: only the update notification's own Update action starts an update; an
 * intent another app sends to Shrimpl's exported activity doesn't. Tests run as a debug build, so a
 * started update ends with the debug build's refusal (R14.6).
 */
@RunWith(RobolectricTestRunner::class)
class UpdateActionTest {
    private val app = ApplicationProvider.getApplicationContext<ShrimplApp>()
    private val updates get() = app.container.updates as Updates

    @Before
    fun found() {
        // Without touch the window's first button takes keyboard focus and opens its tooltip. Compose asks for frames as
        // long as a popup is open, and starting the activity waits for the last one.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val release = Release("9.9.9", 999, "https://example.com/a.apk", "https://example.com/a.apk.sha256", "https://example.com/")
        updates.record(UpdateResult.Available(release), System.currentTimeMillis())
        updates.allow()
    }

    @Test
    fun theNotificationsActionStartsTheUpdateAndOpensSettings() {
        val activity = Robolectric.buildActivity(UpdateActionActivity::class.java).create().get()
        ShadowLooper.idleMainLooper()
        assertEquals(app.getString(R.string.update_error_debug), updates.status.value.installError)
        val opened = shadowOf(activity).nextStartedActivity
        assertEquals(ShrimplActivity::class.java.name, opened.component?.className)
        assertEquals(ShrimplActivity.ACTION_SHOW_UPDATES, opened.action)
        assertTrue(activity.isFinishing)
    }

    /** R14.9: for a user who hasn't allowed updates yet, the action asks in Settings and downloads nothing. */
    @Test
    fun theNotificationsActionAsksFirst() {
        app.getSharedPreferences("shrimpl_updates", Context.MODE_PRIVATE).edit(commit = true) { remove("allowed") }
        val updates = Updates(app, Installers(app, app.container.settings), installedCode = 102, debug = true)
        val release = (updates.status.value.result as UpdateResult.Available).release
        updates.install(release)
        ShadowLooper.idleMainLooper()
        assertEquals(UpdateRequest.Install(release), updates.status.value.question)
        assertNull(updates.status.value.installError)
    }

    /** The notification goes once the update is dismissed on My Apps or started in Settings, and has Shrimpl's color. */
    @Test
    fun theNotificationGoesOnceTheUpdateIsDealtWith() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        val release = (updates.status.value.result as UpdateResult.Available).release
        assertTrue(UpdateNotification.show(app, release))
        assertEquals(app.getColor(R.color.notification_accent), shown.allNotifications.single().color)
        updates.dismiss(release)
        assertEquals("dismissed on My Apps", 0, shown.size())
        assertTrue(UpdateNotification.show(app, release))
        updates.install(release)
        ShadowLooper.idleMainLooper()
        assertEquals("started in Settings", 0, shown.size())
    }

    @Test
    fun anotherAppCannotStartAnUpdate() {
        val intent = Intent(app, ShrimplActivity::class.java).setAction("com.valghora.shrimpl.action.INSTALL_UPDATE")
        Robolectric.buildActivity(ShrimplActivity::class.java, intent).setup()
        ShadowLooper.idleMainLooper()
        assertNull(updates.status.value.work)
        assertNull(updates.status.value.installError)
    }
}
