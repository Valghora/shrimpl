package com.valghora.shrimpl.ui.create

import android.os.Looper
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.ui.TestApps
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** R3.4: a new web app is in the list at once, with nothing built. */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class CreateWebAppTest {
    private val container = AppContainer(TestApps.app)

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!done()) {
            assertTrue("waited for $what", System.currentTimeMillis() < deadline)
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    private fun form() = CreateViewModel(container).also { model ->
        model.setUrl("recipes.invalid")
        model.continueWithoutDiscovery()
        await("the form") { model.draft.value != null }
        val draft = requireNotNull(model.draft.value)
        assertEquals("the first way there is", container.backends.all.first().ref, draft.backend)
        model.update(draft.copy(backend = BackendRef.SITE_WINDOW))
    }

    @Test
    fun aWebAppIsSavedAndNotBuilt() {
        container.siteWindowBackend.keepsSitesApart = { true }
        val model = form()
        assertTrue(model.create())
        await("the web app") { model.created.value != null }
        val record = container.store.get("recipes")
        assertEquals(model.created.value, record)
        assertEquals(BackendRef.SITE_WINDOW, record?.backend)
        assertNotNull(record?.windowKey)
        assertNull(model.build.state.value)
    }

    /** R16.7, also when Create comes before the page has looked the address up. */
    @Test
    fun aSiteOnTheLocalNetworkGetsNoWindow() {
        container.siteWindowBackend.keepsSitesApart = { true }
        val model = form()
        val draft = requireNotNull(model.draft.value)
        model.update(draft.copy(form = draft.form.copy(startUrl = "https://192.168.1.1/", internalDomains = listOf("192.168.1.1"))))
        // False once the page has looked, which it does by itself: then the card says why.
        if (model.create()) {
            await("an answer") { model.messages.current != null || model.created.value != null }
            assertEquals(TestApps.string(R.string.open_as_web_local), model.messages.current?.text?.invoke(TestApps.app.resources))
        }
        assertNull(container.store.get("recipes"))
    }

    /** R16.4. */
    @Test
    fun withAnOldWebViewNothingIsSavedAndThePageSaysWhy() {
        container.siteWindowBackend.keepsSitesApart = { false }
        val model = form()
        model.create()
        await("a message") { model.messages.current != null }
        assertNull(container.store.get("recipes"))
        assertNull(model.created.value)
    }
}
