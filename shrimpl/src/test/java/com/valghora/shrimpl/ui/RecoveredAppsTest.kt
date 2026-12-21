package com.valghora.shrimpl.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * R11.6: a recovered app Shrimpl can't tell a Shrimpl made is rebuilt only once the user confirms.
 * With [TestApps], Squoosh is that app: recovered, not installed, signed with a key Shrimpl doesn't have.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class RecoveredAppsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ShrimplActivity>

    @Before
    fun setUp() {
        TestApps.save()
        runBlocking { TestApps.app.container.store.save(TestApps.squoosh.copy(unverified = true), emptyMap()) }
        scenario = ActivityScenario.launch(ShrimplActivity::class.java)
        compose.awaitHome()
    }

    @After
    fun tearDown() = scenario.close()

    private fun exists(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun reinstall() {
        compose.onNodeWithContentDescription(string(R.string.action_reinstall_app, "Squoosh")).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { exists(string(R.string.recovered_title, "Squoosh")) }
    }

    @Test
    fun cancelBuildsNothing() {
        reinstall()
        compose.onNode(hasClickAction() and hasText(string(R.string.action_cancel))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { !exists(string(R.string.recovered_title, "Squoosh")) }
        compose.waitForIdle()
        assertFalse("a build started", exists(string(R.string.build_title_reinstalling_one, "Squoosh")))
    }

    @Test
    fun rebuildGoesAhead() {
        reinstall()
        compose.onNode(hasClickAction() and hasText(string(R.string.action_rebuild))).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) { !exists(string(R.string.recovered_title, "Squoosh")) }
        // The build sheet opens; under Robolectric the build itself then fails, which doesn't matter here.
        compose.waitUntil(LOAD_TIMEOUT_MS) {
            exists(string(R.string.build_title_reinstalling_one, "Squoosh")) || exists(string(R.string.build_title_failed))
        }
    }

    @Test
    fun anAppShrimplBuiltIsNotAskedAbout() {
        compose.onNodeWithContentDescription(string(R.string.action_reinstall_app, "Squoosh")).assertExists()
        runBlocking { TestApps.app.container.store.save(TestApps.squoosh, emptyMap()) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(string(R.string.action_reinstall_app, "Squoosh")).performClick()
        compose.waitUntil(LOAD_TIMEOUT_MS) {
            exists(string(R.string.build_title_reinstalling_one, "Squoosh")) || exists(string(R.string.build_title_failed))
        }
        assertFalse(exists(string(R.string.recovered_title, "Squoosh")))
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 5_000L
    }
}
