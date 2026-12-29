package com.valghora.shrimpl.ui

import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.home.HomeScreen
import com.valghora.shrimpl.ui.home.HomeViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Home opens at its top, and stays there while what it shows arrives (docs/SHRIMPL_SPEC.md R2.2). */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class HomeOpeningTest {
    @get:Rule
    val compose = createComposeRule()

    private val none = emptyList<WebAppRecord>() to emptyList<WebAppRecord>()

    @Before
    fun setUp() {
        TestApps.save()
        TestApps.saveMany(20)
    }

    private fun open() {
        compose.setContent {
            MaterialTheme { HomeScreen(selected = null, showCreateButton = true, onCreate = {}, onSettings = {}, onPlugin = {}, onEdit = {}) }
        }
        compose.awaitHome()
        compose.waitForIdle()
    }

    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    /** What is behind the title bar counts as displayed, so the tests compare places. */
    private fun barBottom() = compose.onNode(hasContentDescription(string(R.string.settings_title))).fetchSemanticsNode().boundsInRoot.bottom

    /** Saves an app named [name], installed, which comes first in the list. */
    private fun add(name: String) {
        val app = TestApps.example.copy(profile = TestApps.example.profile.copy(name = name, appId = name.lowercase()))
        TestApps.install(app)
        runBlocking { TestApps.app.container.store.save(app, emptyMap()) }
        compose.waitForIdle()
    }

    /** No app is listed as "Not installed" because nobody looked yet. */
    @Test
    fun whichAppsAreInstalledIsNotKnownBeforeTheFirstLook() {
        val model = HomeViewModel(TestApps.app.container)
        assertEquals(22, model.apps.value.records.size)
        assertEquals(none, model.apps.value.byInstalled)
    }

    /** R11.6: after a reinstall the first look finds an empty list, and the apps come after it. */
    @Test
    fun anAppThatComesAfterTheLookShowsOnceItWasLookedFor() {
        val store = TestApps.app.container.store
        val others = store.records.value.filter { it.appId != TestApps.example.appId }
        runBlocking { others.forEach { store.delete(it.appId) } }
        val model = HomeViewModel(TestApps.app.container)
        fun look(done: () -> Boolean) {
            model.refresh()
            compose.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idle(); done() }
        }
        look { model.apps.value.byInstalled.first.size == 1 }

        val recovered = others.first { it.profile.name.startsWith("Filler") }
        runBlocking { store.save(recovered, emptyMap()) }
        compose.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idle(); model.apps.value.records.size == 2 }
        assertEquals("it shows as not installed", emptyList<WebAppRecord>(), model.apps.value.byInstalled.second)
        look { model.apps.value.byInstalled.second == listOf(recovered) }
    }

    @Test
    @Category(NeedsBuilder::class)
    fun theNoticeAndTheInstalledAppsShowFirst() {
        open()
        assertTrue("the notice is under the title bar", top(string(R.string.action_open_settings)) > barBottom())
        assertTrue("Example isn't under the notice", top("Example") > top(string(R.string.action_open_settings)))
    }

    @Test
    fun whatComesInAtTheTopShowsUnlessTheListWasScrolled() {
        open()
        TestApps.app.container.settings.dismissKeyNotice(setOf("example", "aardvark", "aaa"))
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(string(R.string.action_open_settings))).fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        val first = top("Example")
        add("Aardvark")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Aardvark")).fetchSemanticsNodes().isNotEmpty() && top("Example") != first }
        assertEquals("the new app isn't where the first one was", first, top("Aardvark"), 0.5f)

        compose.onNode(hasScrollAction()).performScrollToIndex(12)
        compose.waitForIdle()
        val before = compose.onAllNodes(hasText("Filler", substring = true)).fetchSemanticsNodes().first().boundsInRoot
        add("Aaa")
        assertEquals("the list moved", before, compose.onAllNodes(hasText("Filler", substring = true)).fetchSemanticsNodes().first().boundsInRoot)
        assertTrue("the list went back to its top", compose.onAllNodes(hasText("Aaa")).fetchSemanticsNodes().isEmpty())
    }
}
