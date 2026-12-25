package com.valghora.shrimpl.ui

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.data.AppScreen
import com.valghora.shrimpl.ui.TestApps.openCategory
import com.valghora.shrimpl.ui.TestApps.string
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * docs/SHRIMPL_SPEC.md R11.11: the pages a web app opens in Shrimpl. The rebuild page asks first, keeps its
 * place through recreation, closes on Cancel with the app unchanged, says so when the build fails, and
 * opens the app when it is done; a made-up intent opens nothing. Builds play back, as the apps' names
 * carry test tags (R13).
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class RebuildPageTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<ShrimplActivity>? = null
    private val app get() = TestApps.app

    @Before
    fun setUp() = TestApps.save()

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun open(intent: Intent) {
        scenario = ActivityScenario.launch(intent)
        compose.waitForIdle()
    }

    private fun intentFor(screen: AppScreen): Intent = shadowOf(app.container.appScreens.pendingIntent(app, screen)).savedIntent

    /** Saves Example under [name], whose test tags say how its build plays back. */
    private fun rename(name: String) = runBlocking { app.container.store.save(TestApps.example.copy(profile = TestApps.example.profile.copy(name = name)), emptyMap()) }

    private fun openRebuild(changes: RebuildChanges = RebuildChanges(allowCamera = true)) = open(intentFor(AppScreen.Rebuild(TestApps.example.appId, changes)))

    private fun exists(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = compose.waitUntil(TIMEOUT_MS) { exists(text) }

    private fun click(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction()).performClick()

    @Test
    fun itAsksFirstAndCancelLeavesTheAppAsItWas() {
        openRebuild()
        val title = string(R.string.rebuild_title, "Example")
        await(title)
        compose.onNodeWithText(string(R.string.rebuild_page_text, "Example")).assertExists()
        compose.onNodeWithText(string(R.string.stage_confirmation)).assertExists()

        scenario?.recreate()
        await(title)

        click(R.string.action_cancel)
        compose.waitUntil(TIMEOUT_MS) { !exists(title) }
        assertEquals(TestApps.example.profile, app.container.store.get(TestApps.example.appId)?.profile)
        scenario?.recreate()
        compose.waitForIdle()
        assertFalse("it came back", exists(title))
    }

    /** The app's settings changed while the page was open, so its changes fit them no more. */
    @Test
    fun changesThatNoLongerFitTheAppSaySo() {
        openRebuild(RebuildChanges(startUrl = "https://example.example/start"))
        await(string(R.string.rebuild_title, "Example"))
        val profile = TestApps.example.profile.copy(startUrl = "https://example.org/", internalDomains = listOf("example.org"))
        runBlocking { app.container.store.save(TestApps.example.copy(profile = profile), emptyMap()) }
        click(R.string.action_rebuild)
        await(string(R.string.rebuild_page_outdated, "Example"))
        assertFalse("the page stayed", exists(string(R.string.rebuild_title, "Example")))
        assertEquals(profile, app.container.store.get(TestApps.example.appId)?.profile)
    }

    @Test
    fun anAppRemovedFromTheListMeanwhileSaysSo() {
        openRebuild()
        await(string(R.string.rebuild_title, "Example"))
        runBlocking { app.container.store.delete(TestApps.example.appId) }
        click(R.string.action_rebuild)
        await(string(R.string.edit_missing))
    }

    @Test
    fun aFailedRebuildSaysTheAppKeepsItsVersionAndItsChanges() {
        rename("fail Example")
        openRebuild()
        await(string(R.string.rebuild_title, "fail Example"))
        click(R.string.action_rebuild)
        await(string(R.string.build_title_failed))
        compose.onNodeWithText(string(R.string.rebuild_page_failed, "fail Example")).assertExists()
        compose.onNode(hasText(string(R.string.action_try_again)) and hasClickAction()).assertExists()
        click(R.string.action_close)
        compose.waitUntil(TIMEOUT_MS) { !exists(string(R.string.build_title_failed)) }
    }

    @Test
    fun aFinishedRebuildClosesThePageAndOpensTheApp() {
        rename("update Example")
        val launcher = ComponentName(TestApps.example.packageName, "Main")
        shadowOf(app.packageManager).addActivityIfNotPresent(launcher)
        shadowOf(app.packageManager).addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        openRebuild()
        await(string(R.string.rebuild_title, "update Example"))
        click(R.string.action_rebuild)
        await(string(R.string.build_title_updating_one, "update Example"))
        compose.waitUntil(TIMEOUT_MS) { !exists(string(R.string.build_title_updating_one, "update Example")) }
        assertFalse("a result to dismiss is left", exists(string(R.string.build_title_done, "update Example")))
        assertEquals(TestApps.example.packageName, shadowOf(app).nextStartedActivity?.component?.packageName)
    }

    @Test
    fun aMadeUpIntentOpensNothing() {
        val token = app.container.appScreens.add(AppScreen.Rebuild(TestApps.example.appId, RebuildChanges(startUrl = "https://evil.example/")))
        open(
            Intent(app, ShrimplActivity::class.java).setAction(ShrimplActivity.ACTION_OPEN_SCREEN)
                .putExtra(ShrimplActivity.EXTRA_SCREEN, "guess").putExtra("app", TestApps.example.appId),
        )
        compose.waitForIdle()
        assertFalse(exists(string(R.string.rebuild_title, "Example")))
        assertEquals("the page Shrimpl made is gone", TestApps.example.appId, app.container.appScreens.take(token)?.appId)
        assertNull(app.container.appScreens.take(token))
    }

    /** R11.11: the icon is in General, which the app's request opens, also over another category; Back goes to the categories. */
    @Test
    fun aRequestForTheIconOpensGeneral() {
        open(intentFor(AppScreen.Edit(TestApps.example.appId, headerColor = false)))
        await(string(R.string.section_icon))
        await(string(R.string.field_name))
        compose.onNode(hasContentDescription(string(R.string.action_back))).performClick()
        compose.openCategory(R.string.section_power)
        await(string(R.string.field_stay_connected))
        val again = intentFor(AppScreen.Edit(TestApps.example.appId, headerColor = false))
        scenario?.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, again) }
        await(string(R.string.field_name))
        assertFalse(exists(string(R.string.field_stay_connected)))
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
