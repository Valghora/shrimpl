package com.valghora.shrimpl.backend

import android.content.Context
import android.os.Looper
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.WebAppStore
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.backup.BackupApps
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.canHaveApp
import com.valghora.shrimpl.ui.common.openApp
import com.valghora.shrimpl.ui.create.CreateViewModel
import com.valghora.shrimpl.ui.edit.EditViewModel
import com.valghora.shrimpl.ui.home.HomeViewModel
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** R4.6: Shrimpl's pages work with a backend they know nothing of, and with one that isn't there any more. */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class BackendsTest {
    private val container = AppContainer(TestApps.app).also { it.siteWindowBackend.keepsSitesApart = { false } }

    /** Opens sites in a window of its own, as a plugin could, and installs nothing. */
    private class Other : DirectBackend {
        val heard = mutableListOf<String>()
        override val ref = BackendRef("plugin", "org.example.windows", packageName = "org.example.windows", certificate = "AA")
        override val installsApps = false
        override val card = BackendCard({ "Example window" }, { "Opens in Example" }, R.drawable.ic_section_window)

        override fun open(context: Context, record: WebAppRecord) = heard.add("open ${record.profile.name}")

        override suspend fun saved(record: WebAppRecord, how: SavedAs) {
            heard += "${how.name.lowercase()} ${record.profile.name}"
        }

        override suspend fun remove(record: WebAppRecord, forget: suspend () -> Unit): Boolean {
            heard += "remove ${record.profile.name}"
            forget()
            return true
        }
    }

    private val other = Other().also { container.backends.plugins = listOf(it) }
    private val messages = MessageState()

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!done()) {
            assertTrue("waited for $what", System.currentTimeMillis() < deadline)
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    private fun <T> withMain(work: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.Default).async { work() }
        await("the work") { result.isCompleted }
        return runBlocking { result.await() }
    }

    private fun saved(ref: BackendRef) = TestApps.example.unbuilt(TestApps.example.profile, TestApps.example.iconOptions, ref, now = 0L).also { record ->
        runBlocking { container.store.save(record, emptyMap()) }
    }

    private fun record() = container.store.get("example")

    private fun edit() = EditViewModel(container, "example").also { model -> await("the page") { model.draft.value != null } }

    @Test
    fun aNewAppIsTheChosenBackends() {
        val model = CreateViewModel(container)
        model.setUrl("example.invalid")
        model.continueWithoutDiscovery()
        await("the form") { model.draft.value != null }
        model.update(requireNotNull(model.draft.value).copy(backend = other.ref))
        assertTrue(model.create())
        await("the app") { model.created.value != null }
        assertEquals(other.ref, record()?.backend)
        assertNull("the key of Shrimpl's own windows", record()?.windowKey)
        assertEquals(listOf("new Example"), other.heard)
    }

    /** Whether Shrimpl's own windows work here, and what they can open, doesn't matter to it. */
    @Test
    fun itOpensWhatShrimplsWindowsCant() {
        val record = saved(other.ref)
        withMain { container.openApp(TestApps.app, record, messages) }
        assertEquals(listOf("open Example"), other.heard)
        assertTrue(withMain { container.canHaveApp(other, messages, "https://192.168.1.1/") })
        assertNull(messages.current)
        assertFalse("Shrimpl's own can't here", withMain { container.canHaveApp(container.siteWindowBackend, messages) })
    }

    @Test
    fun aChangeIsSavedAndStaysItsOwn() {
        saved(other.ref)
        val model = edit()
        val draft = requireNotNull(model.draft.value)
        model.update(draft.copy(form = draft.form.copy(name = "Changed")))
        assertEquals(EditViewModel.SaveKind.LIVE, model.saveKind())
        model.saveLive()
        await("the change") { other.heard.isNotEmpty() }
        assertEquals(listOf("changed Changed"), other.heard)
        assertEquals(other.ref to "Changed", record()?.let { it.backend to it.profile.name })
    }

    /** R16.6: what the window kept goes, as its key is written down and the record has none any more. */
    @Test
    fun anAppMovesFromOneToTheOther() {
        runBlocking { container.store.save(TestApps.window(TestApps.example), emptyMap()) }
        val model = edit()
        model.update(requireNotNull(model.draft.value).copy(backend = other.ref))
        assertEquals(EditViewModel.SaveKind.TO_WINDOW, model.saveKind())
        model.changeToWindow()
        await("the move") { other.heard.isNotEmpty() }
        assertEquals(listOf("new Example"), other.heard)
        assertEquals(other.ref to null, record()?.let { it.backend to it.windowKey })
    }

    /** R11.12: a backup names it, and after a restore nothing waits for a build that never comes. */
    @Test
    fun aBackupNamesItAndARestoreCountsAtOnce() {
        val record = saved(other.ref)
        val file = record.copy(profile = record.profile.copy(name = "Restored")).backup { null }
        assertEquals(other.ref, file.backend)
        val restored = record.restored(file, builds = container.backends.of(record) !is DirectBackend)
        assertEquals("Restored" to null, restored?.let { it.profile.name to it.waiting })
    }

    @Test
    fun removingItRemovesIt() {
        val record = saved(other.ref)
        HomeViewModel(container).remove(record)
        await("the end") { record() == null }
        assertEquals(listOf("remove Example"), other.heard)
    }

    /** R4.6: a builder that comes back finds its apps as it left them: with their key, so they need no Fix, and with what waits for a build. */
    @Test
    fun aBuiltAppKeepsItsKeyWhileItsBuilderIsGone() {
        val gone = BackendRef("a builder", "org.example.gone", packageName = "org.example.gone", certificate = "BB")
        val built = TestApps.example.copy(backend = gone, unverified = true)
        runBlocking { container.store.save(built, emptyMap()) }
        TestApps.install(built)
        val home = HomeViewModel(container).also { it.refresh() }
        await("the list") { home.apps.value.ready }
        assertEquals("installed", listOf(built), home.apps.value.byInstalled.first)
        val model = edit().also { it.refresh() }
        await("whether it is installed") { model.installed.value != null }
        val draft = requireNotNull(model.draft.value)
        model.update(draft.copy(form = draft.form.copy(name = "Changed", darkMode = DarkMode.DARK)))
        assertEquals(EditViewModel.SaveKind.LIVE, model.saveKind())
        model.saveLive()
        await("the change") { record()?.profile?.darkMode == DarkMode.DARK }
        val saved = requireNotNull(record())
        assertEquals(listOf("AA:BB", true, "Example", "Changed"), listOf(saved.signerFingerprint, saved.unverified, saved.profile.name, saved.wanted.name))
        val file = AppBackup("example", rebuild = RebuildChanges(allowMicrophone = true))
        assertEquals("a restore", true to false, BackupApps(container).restored(saved, file)?.let { it.wanted.allowMicrophone to it.profile.allowMicrophone })
    }

    /** Its apps stay in the list as they are, to edit and to remove; opening one says why it can't. */
    @Test
    fun anAppOfABackendThatIsGoneStays() {
        val gone = BackendRef("a kind of a later version", "org.example.gone", packageName = "org.example.gone", certificate = "BB")
        val record = saved(gone)
        assertEquals("read back from storage", gone, WebAppStore.read(TestApps.app, "example")?.backend)
        val home = HomeViewModel(container).also { it.refresh() }
        await("the list") { home.apps.value.ready }
        assertTrue(home.apps.value.isThere(record))
        withMain { container.openApp(TestApps.app, record, messages) }
        assertEquals(TestApps.string(R.string.app_unknown), messages.current?.text?.invoke(TestApps.app.resources))
        val model = edit()
        val draft = requireNotNull(model.draft.value)
        model.update(draft.copy(form = draft.form.copy(name = "Changed")))
        model.saveLive()
        await("the change") { record()?.profile?.name == "Changed" }
        assertEquals(gone, record()?.backend)
        home.remove(record)
        await("the end") { record() == null }
    }
}
