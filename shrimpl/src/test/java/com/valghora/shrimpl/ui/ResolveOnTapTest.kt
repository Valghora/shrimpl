package com.valghora.shrimpl.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.data.HomeLayout
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.home.HomeScreen
import com.valghora.shrimpl.ui.settings.SettingsScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Resolve on tap (docs/SHRIMPL_SPEC.md R2.2, R2.5): on, tapping an app with a pending action does it,
 * Reinstall included; off, an app that isn't installed does nothing on a tap.
 * With [TestApps], Example needs a fix and Squoosh to be installed again.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class ResolveOnTapTest {
    @get:Rule
    val compose = createComposeRule()

    private val settings get() = TestApps.app.container.settings

    private fun home(layout: HomeLayout, resolveOnTap: Boolean = true) {
        TestApps.save()
        settings.setResolveOnTap(resolveOnTap)
        settings.setHomeLayout(layout)
        compose.setContent {
            MaterialTheme { HomeScreen(selected = null, showCreateButton = true, onCreate = {}, onSettings = {}, onPlugin = {}, onEdit = {}) }
        }
    }

    /** The tap label of [name]'s row or tile. */
    private fun tapLabel(name: String): String? = compose.onAllNodes(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
        .fetchSemanticsNodes().single().config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label

    @Test
    @Category(NeedsBuilder::class)
    fun rowsOfferTheirPendingActionOnATap() {
        home(HomeLayout.LIST)
        compose.awaitHome()
        assertEquals(string(R.string.action_fix_app, "Example"), tapLabel("Example"))
    }

    @Test
    fun anAppThatIsNotInstalledIsReinstalledOnATap() {
        home(HomeLayout.LIST)
        compose.awaitHome()
        assertEquals(string(R.string.action_reinstall_app, "Squoosh"), tapLabel("Squoosh"))
    }

    /** R11.12: a restore left changes for the app's next build, which My Apps offers as it does an update. */
    @Test
    @Category(NeedsBuilder::class)
    fun anAppWithRestoredChangesIsRebuiltOnATap() {
        TestApps.save()
        TestApps.sign(TestApps.example)
        val store = TestApps.app.container.store
        runBlocking { store.update("example") { it.copy(templateVersion = Int.MAX_VALUE, waiting = RebuildChanges(allowCamera = true)) } }
        settings.setResolveOnTap(true)
        settings.setHomeLayout(HomeLayout.LIST)
        compose.setContent {
            MaterialTheme { HomeScreen(selected = null, showCreateButton = true, onCreate = {}, onSettings = {}, onPlugin = {}, onEdit = {}) }
        }
        val button = hasContentDescription(string(R.string.action_rebuild_app, "Example"))
        compose.waitUntil(LOAD_TIMEOUT_MS) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(string(R.string.action_rebuild_app, "Example"), tapLabel("Example"))
        compose.onNode(hasText("Example") and hasStateDescription(string(R.string.status_rebuild_ready))).assertExists()
        runBlocking { store.update("example") { it.copy(waiting = null) } }
        compose.waitUntil(LOAD_TIMEOUT_MS) { compose.onAllNodes(button).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun withTheSwitchOffAnAppThatIsNotInstalledOffersNoTap() {
        home(HomeLayout.LIST, resolveOnTap = false)
        compose.awaitHome()
        assertEquals(null, tapLabel("Squoosh"))
        assertTrue("no tap is offered", compose.onAllNodes(hasText("Squoosh") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Category(NeedsBuilder::class)
    fun tilesOfferTheirPendingActionOnATap() {
        home(HomeLayout.TILES)
        compose.waitUntil(LOAD_TIMEOUT_MS) { compose.onAllNodes(hasStateDescription(string(R.string.status_fix_required))).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(string(R.string.action_fix_app, "Example"), tapLabel("Example"))
    }

    @Test
    fun theSwitchIsOffByDefaultAndSaysWhatItDoes() {
        compose.setContent { MaterialTheme { SettingsScreen(onBack = null, onClose = {}, onBackup = {}) } }
        val switch = compose.onNode(hasText(string(R.string.resolve_on_tap)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))
        switch.performScrollTo().assertIsOff()
        compose.onNodeWithText(string(R.string.resolve_on_tap_detail)).assertExists()
        switch.performClick()
        switch.assertIsOn()
        // A switch's description says what it does when on and stays the same; the switch shows the state.
        compose.onNodeWithText(string(R.string.resolve_on_tap_detail)).assertExists()
        assertTrue("the choice is saved", settings.resolveOnTap.value)
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 5_000L
    }
}
