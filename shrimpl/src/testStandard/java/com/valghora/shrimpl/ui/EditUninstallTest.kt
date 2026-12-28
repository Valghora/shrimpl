package com.valghora.shrimpl.ui

import android.os.Looper
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.apkbuilder.Availability
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.Installer
import com.valghora.shrimpl.build.backendWith
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.ui.edit.EditViewModel
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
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
    private class FakeInstaller(private val uninstall: suspend () -> InstallResult) : Installer {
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

    /** The page of Example, changed to a web app that is called Changed and has an icon of the user's. */
    private fun changedToAWebApp(): EditViewModel {
        TestApps.save()
        TestApps.app.container.siteWindowBackend.keepsSitesApart = { true }
        return EditViewModel(TestApps.app.container, TestApps.example.appId).apply {
            val draft = requireNotNull(draft.value)
            val icons = draft.icons.copy(selected = IconOptions.Option.CUSTOM, custom = IconRecord.image(maskable = false, origin = "Photo", file = IconOptions.CUSTOM_IMAGE))
            update(draft.copy(form = draft.form.copy(name = "Changed"), icons = icons, newImages = mapOf(IconOptions.CUSTOM_IMAGE to byteArrayOf(1)), backend = BackendRef.SITE_WINDOW))
        }
    }

    /** What a Shrimpl that starts now has in its list. */
    private fun afterAStart() = AppContainer(TestApps.app).also { runBlocking { it.directApps.finishReplacing() } }.store

    /** R2.3: Android's question can outlive Shrimpl, so what the app becomes is saved before it. Until the app is gone, it stays what it is. */
    @Test
    fun anAppUninstalledAfterShrimplEndedBecomesAWebAppAllTheSame() {
        val model = changedToAWebApp()
        var asked = false
        model.changeToWindow(backendWith(FakeInstaller { asked = true; awaitCancellation() }))
        settle { asked }
        assertEquals("while Android asks", TestApps.example, afterAStart().get("example"))
        shadowOf(TestApps.app.packageManager).deletePackage(TestApps.example.packageName)
        val store = afterAStart()
        val record = requireNotNull(store.get("example"))
        assertEquals(BackendRef.SITE_WINDOW to "Changed", record.backend to record.profile.name)
        assertNotNull("no key for its data", record.windowKey)
        assertArrayEquals(byteArrayOf(1), store.image("example", IconOptions.CUSTOM_IMAGE))
    }

    /** The app of [changedToAWebApp] once Android was asked and Shrimpl's process ended, before the user answered. */
    private fun askedAndEnded(): AppContainer {
        val model = changedToAWebApp()
        var asked = false
        model.changeToWindow(backendWith(FakeInstaller { asked = true; awaitCancellation() }))
        settle { asked }
        return AppContainer(TestApps.app).also { it.siteWindowBackend.keepsSitesApart = { true } }
    }

    /** What the user does with the app in Shrimpl after that counts, and an uninstall is only an uninstall then. */
    @Test
    fun whatTheUserDoesLaterCounts() {
        val next = askedAndEnded()
        val model = EditViewModel(next, "example")
        model.uninstall(keep = true, onRemoved = {}, backend = backendWith(FakeInstaller { shadowOf(TestApps.app.packageManager).deletePackage(TestApps.example.packageName); InstallResult.Success }))
        settle { model.installed.value == false }
        assertEquals(TestApps.example, afterAStart().get("example"))
    }

    /** An app that is still there an hour later was kept, so uninstalling it another day is only that. */
    @Test
    fun aQuestionThatWasTurnedDownIsForgotten() {
        askedAndEnded()
        val note = File(TestApps.app.filesDir, "becoming/example/record.json")
        val anHour = 60 * 60_000L
        note.writeText(note.readText().replace(Regex("\"updatedAt\": ?\\d+"), "\"updatedAt\": ${System.currentTimeMillis() - anHour - 1}"))
        assertEquals("still there", TestApps.example, afterAStart().get("example"))
        shadowOf(TestApps.app.packageManager).deletePackage(TestApps.example.packageName)
        assertEquals(TestApps.example, afterAStart().get("example"))
    }

    /** With full storage, the app isn't uninstalled only to be lost. */
    @Test
    fun nothingIsUninstalledWhenTheChangeCantBeWrittenDown() {
        val model = changedToAWebApp()
        check(File(TestApps.app.filesDir, "becoming").createNewFile())
        var asked = false
        model.changeToWindow(backendWith(FakeInstaller { InstallResult.Success.also { asked = true } }))
        settle { model.messages.current != null }
        assertEquals(TestApps.string(R.string.edit_not_saved), model.messages.current?.text?.invoke(TestApps.app.resources))
        assertFalse("Android asked to uninstall it", asked)
        assertEquals(TestApps.example, TestApps.app.container.store.get("example"))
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
