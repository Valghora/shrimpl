package com.valghora.shrimpl.ui

import android.os.Looper
import com.valghora.shrimpl.apkbuilder.Availability
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.Installer
import com.valghora.shrimpl.build.backendWith
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.ui.edit.EditViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * docs/SHRIMPL_SPEC.md R2.3: the edit page's uninstall. An installer that throws shows a message instead
 * of crashing Shrimpl, and an app the user keeps is shown as not installed and not signed with another key;
 * an app that leaves the list from anywhere closes its page.
 */
@RunWith(RobolectricTestRunner::class)
class EditUninstallTest {
    private class FakeInstaller(private val uninstall: () -> InstallResult) : Installer {
        override suspend fun availability() = Availability.AVAILABLE
        override suspend fun install(apk: File, work: String?, onSession: suspend (Int) -> Unit) = InstallResult.Success
        override suspend fun uninstall(packageName: String, work: String?): InstallResult = uninstall()
    }

    private fun settle(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun anInstallerThatThrowsBecomesAMessage() {
        TestApps.save()
        val model = EditViewModel(TestApps.app.container, TestApps.example.appId)
        var removed = false
        model.uninstall(keep = false, onRemoved = { removed = true }, backend = backendWith(FakeInstaller { error("installer gone") }))
        settle { model.messages.current != null }
        assertEquals("installer gone", model.messages.current?.text?.invoke(TestApps.app.resources))
        assertFalse(removed)
        assertNotNull(TestApps.app.container.store.get(TestApps.example.appId))
    }

    /** An app the user keeps installed stays one: it doesn't become a window (R2.3). */
    @Test
    fun aRefusedUninstallChangesNothing() {
        TestApps.save()
        TestApps.app.container.siteWindowBackend.keepsSitesApart = { true }
        val model = EditViewModel(TestApps.app.container, TestApps.example.appId)
        model.update(requireNotNull(model.draft.value).copy(backend = BackendRef.SITE_WINDOW))
        var asked = false
        model.changeToWindow(backendWith(FakeInstaller { InstallResult.Cancelled.also { asked = true } }))
        settle { asked && model.draft.value?.backend == BackendRef.APK_BUILDER }
        assertTrue(asked)
        assertEquals("the page goes back to a native app", BackendRef.APK_BUILDER, model.draft.value?.backend)
        assertEquals(TestApps.example, TestApps.app.container.store.get(TestApps.example.appId))
    }

    @Test
    fun aKeptAppIsShownAsNotInstalled() {
        TestApps.save()
        val model = EditViewModel(TestApps.app.container, TestApps.example.appId)
        var removed = false
        model.uninstall(keep = true, onRemoved = { removed = true }, backend = backendWith(FakeInstaller { InstallResult.Success }))
        settle { model.installed.value == false }
        assertEquals(false, model.installed.value)
        assertFalse(model.otherKey.value)
        assertFalse(removed)
        assertNotNull(TestApps.app.container.store.get(TestApps.example.appId))
    }

    @Test
    fun anAppThatLeavesTheListClosesItsPage() {
        TestApps.save()
        val model = EditViewModel(TestApps.app.container, TestApps.example.appId)
        assertFalse(model.removed.value)
        runBlocking { TestApps.app.container.store.delete(TestApps.example.appId) }
        settle { model.removed.value }
        assertTrue("the page didn't close", model.removed.value)
    }
}
