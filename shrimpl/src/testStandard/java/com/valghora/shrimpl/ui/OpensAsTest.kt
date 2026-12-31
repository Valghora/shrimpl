package com.valghora.shrimpl.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.core.backend.SavedBuild
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.sites.RemovedSites
import com.valghora.shrimpl.ui.TestApps.openCategory
import com.valghora.shrimpl.ui.TestApps.string
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** R2.3, R3.3: the cards that pick how an app opens, what they rule out, and what Save asks and does after another was picked. */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class OpensAsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestApps.app.container
    private val native get() = compose.onNode(hasText(string(R.string.open_as_native)))
    private val web get() = compose.onNode(hasText(string(R.string.open_as_web)))

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun select(text: Int) = compose.onNode(hasClickAction() and hasText(string(text))).performClick()

    /** Opens the General page of [record], the only app. */
    private fun edit(record: WebAppRecord, test: () -> Unit) {
        runBlocking { container.store.save(record, emptyMap()) }
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            val options = string(R.string.action_app_options, record.profile.name)
            compose.waitUntil(LOAD_TIMEOUT_MS) { compose.onAllNodes(hasContentDescription(options)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(options).performClick()
            compose.onNodeWithText(string(R.string.action_edit)).performClick()
            compose.waitUntil(LOAD_TIMEOUT_MS) { shown(string(R.string.section_general)) }
            compose.openCategory(R.string.section_general)
            test()
        }
    }

    @Test
    fun anAppThatIsNotInstalledBecomesAWebAppOnceSaveIsConfirmed() {
        container.siteWindowBackend.keepsSitesApart = { true }
        edit(TestApps.squoosh) {
            native.assertIsSelected()
            web.performClick()
            web.assertIsSelected()
            select(R.string.action_save)
            assertTrue(shown(string(R.string.convert_to_web_title, "Squoosh")))
            assertEquals(BackendRef.APK_BUILDER, container.store.get("squoosh")?.backend)
            select(R.string.action_convert)
            compose.waitUntil(LOAD_TIMEOUT_MS) {
                // The model goes on on the main thread, which only looking at the page lets run.
                compose.waitForIdle()
                container.store.get("squoosh")?.backend == BackendRef.SITE_WINDOW
            }
            assertNotNull(container.store.get("squoosh")?.windowKey)
            compose.waitUntil(LOAD_TIMEOUT_MS) { !shown(string(R.string.action_save)) }
        }
    }

    /** R2.3: the question names the settings in use that a window can't have, and only those. */
    @Test
    fun theQuestionNamesTheSettingsThatStopWorking() {
        val record = TestApps.squoosh.copy(profile = TestApps.squoosh.profile.copy(allowCamera = true, allowMicrophone = false, stayConnected = true, minWindowDp = Profile.DEFAULT_MIN_WINDOW))
        edit(record) {
            web.performClick()
            select(R.string.action_save)
            val text = compose.onNode(hasText("Camera", substring = true) and hasAnyAncestor(isDialog())).fetchSemanticsNode().config[SemanticsProperties.Text].single().text
            assertTrue(text, "a web app: Camera and Stay connected." in text)
        }
    }

    /** R16.4: with a WebView that can't keep sites apart, nothing is uninstalled or changed, and the page says why. */
    @Test
    fun nothingChangesWhereWebViewIsTooOld() {
        container.siteWindowBackend.keepsSitesApart = { false }
        edit(TestApps.squoosh) {
            web.performClick()
            select(R.string.action_save)
            select(R.string.action_convert)
            compose.waitUntil(LOAD_TIMEOUT_MS) { shown(string(R.string.web_apps_unsupported)) }
            assertEquals(TestApps.squoosh, container.store.get("squoosh"))
        }
    }

    /** What only an installed app can have is greyed out, and can be used as soon as Native app is selected. */
    @Test
    fun aWebAppCantHaveTheCamera() = edit(TestApps.window(TestApps.squoosh)) {
        web.assertIsSelected()
        native.performClick()
        openPermissions()
        compose.onNodeWithText(string(R.string.field_camera)).performScrollTo().assertIsEnabled()
        backToGeneral()
        web.performClick()
        openPermissions()
        compose.onNodeWithText(string(R.string.field_camera)).performScrollTo().assertIsNotEnabled()
        assertTrue(shown(string(R.string.setting_needs, string(R.string.open_as_native))))
        assertTrue("it can notify", compose.onAllNodes(hasText(string(R.string.field_notifications))).fetchSemanticsNodes().isNotEmpty())
    }

    /** The window's data goes once the installed app has taken its place, never before (R2.3). */
    @Test
    fun aWindowGoesOnceItsAppIsInstalled() {
        val window = TestApps.window(TestApps.squoosh)
        val build = SavedBuild(BackendRef.APK_BUILDER, window.profile, window.iconOptions, before = window, buildNumber = 2, templateVersion = 1, signerFingerprint = "AA")
        runBlocking { container.store.save(window, emptyMap()) }
        assertEquals(emptyList<String>(), RemovedSites(TestApps.app).keys())
        val record = runBlocking { container.work.install(build, emptyMap()) }
        assertEquals(BackendRef.APK_BUILDER to null, record.backend to record.windowKey)
        compose.waitUntil(LOAD_TIMEOUT_MS) { RemovedSites(TestApps.app).keys() == listOf(window.windowKey) }
    }

    /** Full storage: a window whose data couldn't be deleted later stays the app's. */
    @Test
    fun aWindowStaysWhenItsKeyCantBeWrittenDown() {
        val window = TestApps.window(TestApps.squoosh)
        val build = SavedBuild(BackendRef.APK_BUILDER, window.profile, window.iconOptions, before = window, buildNumber = 2, templateVersion = 1, signerFingerprint = "AA")
        runBlocking { container.store.save(window, emptyMap()) }
        TestApps.failRemovals()
        assertThrows(IOException::class.java) { runBlocking { container.work.install(build, emptyMap()) } }
        assertEquals(window, container.store.get("squoosh"))
    }

    private fun back() {
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.waitForIdle()
    }

    private fun openPermissions() {
        back()
        compose.openCategory(R.string.section_permissions)
    }

    private fun backToGeneral() {
        back()
        compose.openCategory(R.string.section_general)
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 10_000L
    }
}
