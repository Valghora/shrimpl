package com.valghora.shrimpl

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowApplication

/** Shrimpl's start: what the application does, and when. */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class ShrimplAppTest {
    private val running = ApplicationProvider.getApplicationContext<ShrimplApp>()

    /** A new application, as Android has it before installing providers: [ShrimplApp.onCreate] isn't called yet. */
    private fun starting() = ShrimplApp().also {
        ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java).apply { isAccessible = true }.invoke(it, running)
    }

    /**
     * The container is usable before [ShrimplApp.onCreate]: Android starts the App options provider (R11.9) first,
     * and a web app's call can reach it in between.
     */
    @Test
    fun containerIsReadyBeforeOnCreate() {
        val app = starting()
        val container = app.container
        assertSame(container, app.container)
    }

    /** R4.7: another process of the app leaves Shrimpl's work alone, such as following installs (R11.13) and plugins (R17.7); the main one does it. */
    @Test
    fun onlyTheMainProcessDoesShrimplsWork() {
        fun followers() = shadowOf(running).registeredReceivers.count { it.intentFilter.hasAction(Intent.ACTION_PACKAGE_ADDED) }
        val before = followers()
        ShadowApplication.setProcessName("${running.packageName}:sites")
        starting().onCreate()
        assertEquals("another process follows installs", before, followers())
        ShadowApplication.setProcessName(running.packageName)
        starting().onCreate()
        assertEquals("the main process doesn't", before + 2, followers())
    }
}
