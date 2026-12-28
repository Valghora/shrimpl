package com.valghora.shrimpl.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.build.FakeInstaller
import com.valghora.shrimpl.build.backendWith
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.AppState
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.home.HomeViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** docs/SHRIMPL_SPEC.md R11.14: the apps that another Shrimpl on this device built, and taking them over. */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MigrateTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestApps.app.container
    private val example get() = requireNotNull(container.store.get(TestApps.example.appId))

    /** Lists [records], which another Shrimpl installed at the time 1000 as their build 7 with dark mode on, those in [sameKey] with Shrimpl's key. */
    private fun builtByAnother(records: List<WebAppRecord>, sameKey: List<WebAppRecord> = records) {
        runBlocking { records.forEach { container.store.save(it, emptyMap()) } }
        TestApps.sign(*records.toTypedArray())
        records.forEach {
            val signer = if (it in sameKey) TestApps.signedWithKey() else null
            TestApps.installApk(it.profile.copy(darkMode = DarkMode.DARK), number = 7, builder = OTHER, now = 1000L, signer = signer)
        }
    }

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "waited for $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    /** My Apps once it has read the apps and the key. */
    private fun home() = HomeViewModel(container).also { model ->
        model.refresh()
        await("the apps") { model.apps.value.ready && model.keys.value.isNotEmpty() }
    }

    /** Migrates every app of another Shrimpl's, and returns the names of the APKs installed and the packages uninstalled. */
    private fun HomeViewModel.migrateAll(): Pair<List<String>, List<String>> = TestApps.withKey {
        val installed = mutableListOf<String>()
        val installer = FakeInstaller { installed += it; InstallResult.Success }
        migrate(apps.value.otherShrimpls, backendWith(installer))
        await("the end") { build.state.value.let { it != null && it !is BuildState.Running } }
        assertFalse("${build.state.value}", build.state.value is BuildState.Failed)
        refresh()
        await("the apps to be this Shrimpl's") { apps.value.otherShrimpls.isEmpty() }
        installed to installer.uninstalled
    }

    /** The other Shrimpl can have changed the app since it was listed here, and its APK has those settings. */
    @Test
    fun anAppIsBuiltAsTheOtherShrimplLeftIt() {
        val colors = SiteColors(header = "#112233")
        builtByAnother(listOf(TestApps.example.copy(siteColors = colors, plugins = mapOf("script" to "1"))))
        val model = home()
        with(model.apps.value) {
            assertEquals(AppState.MIGRATE, states["example"])
            assertEquals("Update all and Fix all leave it out", emptyList<WebAppRecord>() to emptyList<WebAppRecord>(), outdated to toFix)
        }
        assertEquals(listOf("example-8.apk") to emptyList<String>(), model.migrateAll())
        assertEquals(DarkMode.DARK, example.profile.darkMode)
        assertEquals("what the APK doesn't have stays", colors to mapOf("script" to "1"), example.siteColors to example.plugins)
        assertEquals(AppState.NONE, model.apps.value.states["example"])
    }

    /** Settings restored here after its last build are the ones the user wants. With another key, the installed copy has to go first. */
    @Test
    fun aRestoredAppKeepsItsSettingsAndOneWithAnotherKeyIsUninstalledFirst() {
        val restored = TestApps.example.copy(profile = TestApps.example.profile.copy(allowCamera = true), updatedAt = 2000L, unverified = true)
        builtByAnother(listOf(restored, TestApps.squoosh), sameKey = listOf(TestApps.squoosh))
        val model = home()
        assertEquals(listOf(true to true, false to false), model.apps.value.otherShrimpls.map { it.otherKey to it.changed })
        val (installed, uninstalled) = model.migrateAll()
        assertEquals(setOf("example-8.apk", "squoosh-8.apk") to listOf(restored.packageName), installed.toSet() to uninstalled)
        assertEquals(true to DarkMode.LIGHT, example.profile.allowCamera to example.profile.darkMode)
    }

    private fun text(part: String) = compose.onNode(hasText(part, substring = true) and hasAnyAncestor(isDialog())).fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }

    private fun waitFor(text: String) = compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    /** The notice is about all of them and the button of a row about its app alone; each asks first, with what it means for that app's key. */
    @Test
    fun theNoticeAndTheRowAskFirst() {
        builtByAnother(listOf(TestApps.example, TestApps.squoosh), sameKey = listOf(TestApps.squoosh))
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            waitFor("${string(R.string.migrate_notice_many)} ${string(R.string.migrate_sign_in_some)}")
            compose.onNode(hasText(string(R.string.action_migrate)) and hasClickAction()).performClick()
            waitFor(string(R.string.migrate_title_all))
            assertEquals(
                listOf(
                    string(R.string.migrate_text_all_other_key), string(R.string.migrate_other_key_named, "Example"),
                    string(R.string.migrate_settings_all), string(R.string.migrate_asks_other_key),
                ).joinToString("\n\n"),
                text(string(R.string.migrate_text_all_other_key)),
            )
            compose.onNodeWithText(string(R.string.action_cancel)).performClick()

            compose.onNodeWithContentDescription(string(R.string.action_migrate_app, "Squoosh")).performClick()
            waitFor(string(R.string.migrate_title, "Squoosh"))
            assertEquals("${string(R.string.migrate_text)}\n\n${string(R.string.migrate_settings)}", text(string(R.string.migrate_text)))
            compose.onNodeWithText(string(R.string.action_cancel)).performClick()

            compose.onNodeWithText(string(R.string.action_dismiss)).performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText(string(R.string.migrate_notice_many), substring = true)).fetchSemanticsNodes().isEmpty() }
            assertTrue(compose.onAllNodes(hasContentDescription(string(R.string.action_migrate_app, "Example"))).fetchSemanticsNodes().isNotEmpty())
        }
    }

    private companion object {
        const val OTHER = "com.valghora.shrimpl.play"
    }
}
