package com.valghora.shrimpl.ui.plugins

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.plugin.Offered
import com.valghora.shrimpl.plugin.Password
import com.valghora.shrimpl.plugin.MakerInfo
import com.valghora.shrimpl.plugin.PluginClient
import com.valghora.shrimpl.plugin.PluginError
import com.valghora.shrimpl.plugin.PluginException
import com.valghora.shrimpl.plugin.PluginManifest
import com.valghora.shrimpl.plugin.PluginService
import com.valghora.shrimpl.plugin.PluginSetting
import com.valghora.shrimpl.plugin.PluginSettings
import com.valghora.shrimpl.plugin.Question
import com.valghora.shrimpl.plugin.Section
import com.valghora.shrimpl.plugin.SettingKind
import com.valghora.shrimpl.plugin.SettingResult
import com.valghora.shrimpl.plugin.SiteJob
import com.valghora.shrimpl.plugin.AppMaker
import com.valghora.shrimpl.plugins.IncludedPlugin
import com.valghora.shrimpl.plugins.Plugins
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.PageScaffold
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Plugins page and the pages of plugins (docs/SHRIMPL_SPEC.md R17.6, R17.7, R17.9). */
@Config(qualifiers = "w411dp-h1400dp")
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class PluginPagesTest {
    @get:Rule
    val compose = createComposeRule()

    /** Settings of every kind that a test can use without another app. */
    open class TestSettings : PluginSettings {
        val calls = mutableListOf<String>()
        private var on = false
        var fails = false

        override suspend fun list(): List<PluginSetting> {
            val section = Section("Things")
            return listOf(
                PluginSetting("card", "Clean up soon", SettingKind.Card("Clean", selects = "clean")),
                PluginSetting("on", "Shiny", SettingKind.Switch(on), detail = if (on) "Shines" else "Dull", section = section),
                PluginSetting("size", "Size", SettingKind.Choice("s", listOf("s" to "Small", "l" to "Large")), section = section, enabled = false),
                PluginSetting("clean", "Old things", SettingKind.Button("Clean up", Question("Clean up?", "They go.", "Yes, clean")), section = section),
            )
        }

        override suspend fun set(key: String, value: String): SettingResult {
            on = value.toBoolean()
            return SettingResult.Done()
        }

        override suspend fun press(key: String): SettingResult {
            calls += key
            return if (fails) SettingResult.Failed("Too old") else SettingResult.Nothing("Nothing is old")
        }
    }

    class TestPlugin : PluginService() {
        override val settings = object : TestSettings() {
            override suspend fun list() = super.list() + listOf("org.example", "org.other").map { PluginSetting(it, "Page of $it", SettingKind.Page(page(it))) } + listOf(
                PluginSetting("lure", "Something is wrong", SettingKind.Card("Look", selects = "org.other")),
                PluginSetting("copy", "Keep a copy", SettingKind.SaveFile("copy", password = Password("Protect it", "Type one."))),
            )
        }
        override val maker = object : AppMaker {
            override suspend fun info() = MakerInfo(emptySet(), version = 1, signer = "aa".repeat(32), keyCopied = true, localNetwork = true, asks = true)
            override suspend fun work(job: SiteJob) = Unit
        }
    }

    private companion object {
        /** An activity that the app [creator] named. */
        fun page(creator: String): PendingIntent =
            PendingIntent.getActivity(TestApps.app, 0, Intent(creator), PendingIntent.FLAG_IMMUTABLE).also { shadowOf(it).setCreatorPackage(creator) }
    }

    private val service = Robolectric.setupService(TestPlugin::class.java)
    private val plugin = PluginManifest(
        ComponentName("org.example", "Service"), "Example", "1.2", setOf("7c419e02b65d18f3" + "00".repeat(22) + "a920"), api = 1,
        abilities = listOf(Offered("make-apps", 1, needed = true)), uid = 1,
    )
    private var device = listOf(plugin)
    private var answers = true
    private val plugins = Plugins(
        TestApps.app, AppContainer(TestApps.app).backends, CoroutineScope(Dispatchers.Default), {}, { emptySet() },
        { _, _ -> if (answers) PluginClient(service.connection()) else throw PluginException(PluginError.NO_ANSWER) },
        { device }, { _, its, certificate -> certificate in its.certificates },
    )
    private val messages = MessageState()

    private fun await(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun show(page: @androidx.compose.runtime.Composable () -> Unit) = compose.setContent { MaterialTheme { PageScaffold(messages, topBar = {}) { page() } } }

    /** R17.6: Shrimpl draws the rows, asks their questions, and says what came of them. */
    @Test
    fun aPluginsRowsAreShrimplsOwn() {
        val settings = TestSettings()
        show { IncludedPluginPage(IncludedPlugin("example", { "Example" }, settings), messages, onBack = {}, onClose = {}) }
        await("Dull")
        compose.onNodeWithText("Things").assertExists()
        compose.onNodeWithText("Size").assertIsNotEnabled()
        button("Shiny").performClick()
        await("Shines")
        // The card does what the row it names does, with that row's question.
        button("Clean").performClick()
        assertEquals(emptyList<String>(), settings.calls)
        button("Yes, clean").performClick()
        await("Nothing is old")
        assertEquals(listOf("clean"), settings.calls)
        // R1.7: what stays is under the heading of the section it is about, over its rows, as the card is.
        fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
        settings.fails = true
        button("Clean").performClick()
        button("Yes, clean").performClick()
        await("Too old")
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(listOf("Things", "Too old", "Clean up soon", "Shiny"), listOf("Shiny", "Clean up soon", "Too old", "Things").sortedBy(::top))
    }

    /** R17.6: the page comes as a whole, and only settings that take long show that they load, with the rest under that. */
    @Test
    fun thePageWaitsForTheSettings() {
        val told = CompletableDeferred<Unit>()
        val settings = object : TestSettings() {
            override suspend fun list() = super.list().also { told.await() }
        }
        compose.mainClock.autoAdvance = false
        show { IncludedPluginPage(IncludedPlugin("example", { "Example" }, settings), messages, onBack = {}, onClose = {}) }
        val about = compose.onNodeWithText(string(R.string.settings_about))
        val loading = compose.onNodeWithContentDescription(string(R.string.loading))
        compose.mainClock.advanceTimeBy(300)
        about.assertDoesNotExist()
        loading.assertDoesNotExist()
        compose.mainClock.advanceTimeBy(400)
        about.assertExists()
        loading.assertExists()
        told.complete(Unit)
        compose.mainClock.autoAdvance = true
        await("Dull")
        loading.assertDoesNotExist()
        about.assertExists()
    }

    /** R17.7: nothing works before the user has read what it can do and who made it, and all of it ends when they stop it. */
    @Test
    fun allowedOnThePageAndStoppedOnItsOwn() {
        runBlocking { plugins.refresh() }
        val list = PluginsViewModel(emptyList(), plugins)
        val open = mutableStateOf(false)
        show {
            if (open.value) {
                PluginAppPage(remember { plugins.installed }.value.single(), list, onBack = {}, onClose = {})
            } else {
                PluginsPage(list, onOpen = { open.value = true }, onBack = {}, onClose = {})
            }
        }
        compose.onNodeWithText(string(R.string.plugin_new)).assertExists()
        button(string(R.string.action_allow)).performClick()
        compose.onNodeWithText(string(R.string.plugin_allow_title, "Example")).assertExists()
        compose.onNodeWithText("7C:41:9E:02:B6:5D:18:F3 … A9:20").performScrollTo().assertExists()
        compose.onNode(hasText(string(R.string.action_allow)) and hasAnyAncestor(isDialog())).performClick()
        await(string(R.string.plugin_allowed))
        compose.onNodeWithText("Example").performClick()
        await("Dull")
        // R17.6: only a page that the plugin itself named opens.
        compose.onNodeWithText("Page of org.other").performScrollTo().assertIsNotEnabled()
        button("Look").performScrollTo().performClick()
        assertNull("also from a card", shadowOf(TestApps.app).nextStartedActivity)
        compose.onNodeWithText("Page of org.example").performScrollTo().performClick()
        assertEquals("org.example", shadowOf(TestApps.app).nextStartedActivity?.action)
        // Whatever it calls itself in its questions, they say whose they are.
        button("Clean up").performScrollTo().performClick()
        compose.onNodeWithText("${string(R.string.plugin_from, "Example", "org.example")}\n\nThey go.").assertExists()
        button(string(R.string.action_cancel)).performClick()
        compose.onNodeWithText("Keep a copy").performScrollTo().performClick()
        compose.onNodeWithText("${string(R.string.plugin_from, "Example", "org.example")}\n\nType one.").assertExists()
        button(string(R.string.action_cancel)).performClick()
        compose.onNodeWithText(string(R.string.plugin_makes_apps)).performScrollTo().performClick()
        button(string(R.string.action_stop)).performClick()
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            plugins.installed.value.single().stopped
        }
    }

    /** R17.9: two plugins of one name are told apart by their packages. */
    @Test
    fun aNameThatTwoHaveShowsThePackages() {
        device = listOf(plugin, plugin.copy(service = ComponentName("org.other", "Service"), name = "example"), plugin.copy(service = ComponentName("org.third", "Service"), name = "Third"))
        runBlocking { plugins.refresh() }
        show { PluginsPage(PluginsViewModel(emptyList(), plugins), onOpen = {}, onBack = {}, onClose = {}) }
        listOf("org.example", "org.other").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("org.third").assertDoesNotExist()
    }

    /** R17.7: each state says what the user can do, in words. */
    @Test
    fun whatStandsInTheWayIsSaid() {
        runBlocking { plugins.allow(plugin) }
        answers = false
        show { PluginsPage(PluginsViewModel(emptyList(), plugins), onOpen = {}, onBack = {}, onClose = {}) }
        await(string(R.string.plugin_silent))
        answers = true
        button(string(R.string.action_try_again)).performClick()
        await(string(R.string.plugin_allowed))
        device = listOf(plugin.copy(certificates = setOf("bb".repeat(32))))
        runBlocking { plugins.refresh() }
        await(string(R.string.plugin_other_key))
        button(string(R.string.action_review)).performClick()
        compose.onNodeWithText(string(R.string.plugin_other_key_text)).assertExists()
        button(string(R.string.action_cancel)).performClick()
        device = listOf(plugin.copy(api = 2))
        runBlocking { plugins.refresh() }
        await(string(R.string.plugin_too_new))
        device = emptyList()
        runBlocking { plugins.refresh() }
        await(string(R.string.plugins_none))
    }

    /** R17.9: the dot is told in words. */
    @Test
    fun theIconSaysHowManyWait() {
        val waiting = mutableStateOf(0)
        compose.setContent { MaterialTheme { PluginsButton(waiting.value) {} } }
        compose.onNodeWithContentDescription(string(R.string.plugins_title)).assertExists()
        waiting.value = 2
        compose.onNodeWithContentDescription("Plugins, 2 need your permission").assertExists()
    }
}
