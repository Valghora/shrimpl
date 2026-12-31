package com.valghora.shrimpl.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ui.TestApps.string
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** My Apps with a web app in a window of Shrimpl's (R2.2, R16.6): it is always there, nothing is built for it, and Remove asks first. */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class WebAppMenuTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun shown(text: Int, vararg args: Any) = compose.onAllNodes(hasText(string(text, *args))).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aWebAppHasItsOwnMenuAndGoesWithItsRecordOnceRemoved() {
        val app = TestApps.window(TestApps.squoosh)
        runBlocking { TestApps.app.container.store.save(app, emptyMap()) }
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            val options = hasContentDescription(string(R.string.action_app_options, "Squoosh"))
            compose.waitUntil(LOAD_TIMEOUT_MS) { compose.onAllNodes(options).fetchSemanticsNodes().isNotEmpty() }
            assertTrue("it counts as not installed", !shown(R.string.home_not_installed))
            compose.onNodeWithContentDescription(string(R.string.action_app_options, "Squoosh")).performClick()
            val menu = listOf(R.string.action_open, R.string.action_edit, R.string.action_rebuild, R.string.action_uninstall, R.string.action_remove)
            assertEquals(listOf(R.string.action_open, R.string.action_edit, R.string.action_remove), menu.filter { shown(it) })

            compose.onNodeWithText(string(R.string.action_remove)).performClick()
            assertTrue(shown(R.string.remove_title, "Squoosh"))
            assertEquals(app, TestApps.app.container.store.get(app.appId))
            compose.onNodeWithText(string(R.string.action_remove)).performClick()
            compose.waitUntil(LOAD_TIMEOUT_MS) { TestApps.app.container.store.get(app.appId) == null }
            assertNull(TestApps.app.container.store.get(app.appId))
        }
    }

    /** R2.2: a right-click is no tap as well, which would open the app under its menu. */
    @Test
    fun aRightClickOnlyOpensTheMenu() {
        runBlocking { TestApps.app.container.store.save(TestApps.window(TestApps.squoosh), emptyMap()) }
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            compose.waitUntil(LOAD_TIMEOUT_MS) { shown(TestApps.squoosh.profile.name) }
            val started = shadowOf(TestApps.app)
            while (started.nextStartedActivity != null) Unit
            compose.onNodeWithText("Squoosh").performMouseInput { rightClick() }
            compose.waitForIdle()
            assertTrue("no menu", shown(R.string.action_edit))
            assertNull("it opened the app", started.nextStartedActivity)
        }
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 10_000L
    }
}
