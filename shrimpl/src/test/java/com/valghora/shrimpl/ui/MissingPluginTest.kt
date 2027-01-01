package com.valghora.shrimpl.ui

import android.content.Context
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Looper
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.backend.BackendCard
import com.valghora.shrimpl.backend.BackendKey
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.backend.CardIcon
import com.valghora.shrimpl.backend.DirectBackend
import com.valghora.shrimpl.backend.SavedAs
import com.valghora.shrimpl.backend.Wording
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.ui.TestApps.openCategory
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.edit.EditViewModel
import com.valghora.shrimpl.ui.home.HomeViewModel
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** R17.10: the apps of a plugin that was uninstalled, or that Shrimpl can't use, still open and wait for it. */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class MissingPluginTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val container get() = TestApps.app.container
    private val ref = BackendRef("plugin", "org.example", packageName = "org.example", certificate = "aa")

    private fun plugAway(why: Away.Why, keyCopied: Boolean = false) =
        container.backends.plug(emptyList(), mapOf("org.example" to Away("org.example", "Builder", why, keyCopied)))

    /** Two apps of the plugin, of which Example is installed. */
    private fun save() {
        runBlocking { listOf(TestApps.example, TestApps.squoosh).forEach { container.store.save(it.copy(backend = ref), emptyMap()) } }
        TestApps.install(TestApps.example)
    }

    private fun record() = requireNotNull(container.store.get("example"))

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!done()) {
            assertTrue("waited for $what", System.currentTimeMillis() < deadline)
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    /** What says how to go on where something else can build the apps: the standard build's own builder, but nothing in the Google Play one. */
    private val builds get() = container.backends.builder != null
    private val shrimpl = string(R.string.app_name)

    @Test
    fun myAppsAndThePageSayWhatIsMissing() {
        save()
        plugAway(Away.Why.GONE)
        ActivityScenario.launch(ShrimplActivity::class.java).use {
            // What to do depends on whether the user can bring the key back too.
            compose.waitUntil(10_000) { shown(TestApps.app.resources.getQuantityString(if (builds) R.plurals.plugin_gone_notice_instead else R.plurals.plugin_gone_notice_no_copy, 1, 1, "Builder")) }
            plugAway(Away.Why.GONE, keyCopied = true)
            val notice = TestApps.app.resources.getQuantityString(R.plurals.plugin_gone_notice, 1, 1, "Builder")
            compose.waitUntil(10_000) { shown(notice) }
            compose.onNode(hasText("Example") and hasStateDescription(string(R.string.status_plugin))).assertExists()
            compose.onNodeWithText(string(R.string.action_dismiss)).performClick()
            compose.waitUntil(5_000) { !shown(notice) }
            compose.onNodeWithContentDescription(string(R.string.action_plugin_app, "Example")).performClick()
            compose.waitUntil(5_000) { shown(string(R.string.plugin_gone_app, "Builder", "Example")) }
            compose.onNodeWithContentDescription(string(R.string.action_plugin_app, "Squoosh")).performClick()
            compose.waitUntil(5_000) { shown(string(if (builds) R.string.plugin_gone_install_instead else R.string.plugin_gone_install, "Builder", "Squoosh")) }

            // Nothing that would need the plugin is offered.
            compose.onNodeWithContentDescription(string(R.string.action_app_options, "Example")).performClick()
            listOf(R.string.action_reinstall, R.string.action_rebuild, R.string.action_update).forEach { compose.onNodeWithText(string(it)).assertDoesNotExist() }
            compose.onNodeWithText(string(R.string.action_uninstall)).assertExists()
            compose.onNodeWithText(string(R.string.action_edit)).performClick()
            compose.waitUntil(10_000) { shown(string(R.string.section_general)) }
            val text = if (builds) string(R.string.edit_plugin_gone_instead, "Builder", shrimpl) else string(R.string.edit_plugin_gone, "Builder")
            compose.waitUntil(5_000) { shown(text) }
            assertFalse("it is installed", shown(string(R.string.edit_not_installed)))
            compose.openCategory(R.string.section_general)
            compose.waitUntil(5_000) { shown(text) }
            val instead = string(R.string.action_build_with, shrimpl)
            assertEquals(builds, shown(instead))
            if (builds) {
                compose.onNodeWithText(instead).performClick()
                compose.waitUntil(5_000) { shown(string(R.string.change_builder_title, "Example", shrimpl)) }
                compose.onNodeWithText(string(R.string.change_builder_text, shrimpl)).assertExists()
                compose.onNodeWithText(string(R.string.action_cancel)).performClick()
                compose.waitUntil(5_000) { !shown(string(R.string.change_builder_title, "Example", shrimpl)) }
            }
            // The app keeps its own card, and can have it back after another was selected.
            val own = hasText(string(R.string.open_as_missing_detail, "Builder")) and hasClickAction()
            compose.onNode(own).assertIsSelected()
            compose.onNode(hasText(string(R.string.open_as_web_detail)) and hasClickAction()).performClick()
            compose.onNode(own).performClick()
            compose.onNode(own).assertIsSelected()
        }
    }

    /** One that is on the device can be allowed there; one that the user stopped is no news. */
    @Test
    fun theNoticeFitsTheReason() {
        save()
        val home = HomeViewModel(container)
        fun notices(why: Away.Why): List<String> {
            plugAway(why)
            home.refresh()
            await("$why") { home.apps.value.away["example"]?.why == why && home.apps.value.ready }
            return home.apps.value.awayNotices.map { "${it.away.why} ${it.apps}" }
        }
        assertEquals(listOf("NOT_ALLOWED 1"), notices(Away.Why.NOT_ALLOWED))
        assertEquals(emptyList<String>(), notices(Away.Why.STOPPED))
        home.dismissPluginNotice(Away("org.example", "Builder", Away.Why.GONE))
        assertEquals("kept over a restart, before the plugins are known", setOf("org.example"), HomeViewModel(container).pluginNoticeDismissed.value)
        container.backends.plug(listOf(Back(ref)))
        await("the plugin") { home.pluginNoticeDismissed.value.isEmpty() }
    }

    /** What needs a build is kept until the plugin is back, the icon too, and the last build's look stays with the app until then. */
    @Test
    fun whatNeedsABuildWaits() {
        save()
        plugAway(Away.Why.GONE)
        val model = EditViewModel(container, "example")
        await("the page") { model.draft.value != null }
        val draft = requireNotNull(model.draft.value)
        val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('Z'))
        model.update(draft.copy(form = draft.form.copy(name = "Changed"), icons = icons))
        assertEquals(EditViewModel.SaveKind.LIVE, model.saveKind())
        model.saveLive()
        await("the change") { record().iconWaits }
        assertEquals(listOf("Example", "Changed", icons), record().let { listOf(it.profile.name, it.wanted.name, it.iconOptions) })
        assertTrue(record().waits)
    }

    /** Another builder has another key, so an installed app goes first, whether the notice or a card on General picked it. */
    @Test
    fun anotherBuilderUninstallsTheAppFirst() {
        save()
        val other = Other(BackendRef("plugin", "org.other", packageName = "org.other", certificate = "bb"))
        container.backends.plug(listOf(other), mapOf("org.example" to Away("org.example", "Builder", Away.Why.GONE)))
        fun page(id: String) = EditViewModel(container, id).also { model ->
            model.refresh()
            await("the page") { model.draft.value != null && model.installed.value != null && model.instead.value != null }
        }
        fun asked(id: String, build: EditViewModel.() -> Unit): Boolean {
            other.asked = null
            page(id).build()
            await("the work for $id") { other.asked != null }
            return requireNotNull(other.asked).apps.single().removeFirst
        }
        assertEquals("installed", true, asked("example") { buildWith(other.ref) })
        assertEquals("not installed", false, asked("squoosh") { buildWith(other.ref) })
        assertEquals("from its card", true, asked("example") {
            update(requireNotNull(draft.value).copy(backend = other.ref))
            assertEquals(EditViewModel.SaveKind.TO_BUILDER, saveKind())
            assertTrue(save())
        })
        assertEquals("nothing came of it", ref, record().backend)

        // One that has the app's own key, as after an import, updates it, and the user stays signed in.
        TestApps.install(TestApps.example, signer = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(byteArrayOf(1)))) })
        other.signer = requireNotNull(container.installedBuild(TestApps.example.packageName)).signer
        fun EditViewModel.checked() = await("the key") { other.ref in updatedBy.value }
        assertEquals("the app's key", false, asked("example") {
            checked()
            buildWith(other.ref)
        })
        assertEquals("the app's key, from its card", false, asked("example") {
            checked()
            update(requireNotNull(draft.value).copy(backend = other.ref))
            assertTrue(save())
        })
    }

    /** What is offered instead can open the address and is asked for only once the plugin is gone, and the question names what it leaves out. */
    @Test
    fun whatIsOfferedInsteadFits() {
        save()
        val hasOwn = builds
        val other = Other(BackendRef("plugin", "org.other", packageName = "org.other", certificate = "bb"))
        fun plug(why: Away.Why) = container.backends.plug(listOf(other), mapOf("org.example" to Away("org.example", "Builder", why)))
        val profile = TestApps.example.profile.copy(allowCamera = true, allowLocation = true)
        runBlocking { container.store.save(record().copy(profile = profile), emptyMap()) }
        val model = EditViewModel(container, "example")
        plug(Away.Why.GONE)
        await("something else") { model.instead.value != null }
        // The one Shrimpl has itself comes first, and follows everything.
        assertEquals(if (hasOwn) BackendRef.APK_BUILDER else other.ref, model.instead.value?.ref)
        assertEquals(listOf(AppOption.CAMERA, AppOption.LOCATION), model.lostWith(other))
        model.update(requireNotNull(model.draft.value).copy(backend = other.ref))
        assertEquals("from its card", listOf(AppOption.CAMERA, AppOption.LOCATION), model.lost())
        listOf(Away.Why.NOT_ALLOWED, Away.Why.STOPPED, Away.Why.TOO_NEW).forEach { why ->
            plug(why)
            await("$why") { model.away.value?.why == why }
            shadowOf(Looper.getMainLooper()).idle()
            assertNull("the plugin can come back: $why", model.instead.value)
        }

        runBlocking { container.store.save(record().copy(profile = profile.copy(startUrl = "https://192.168.1.1/", internalDomains = listOf("192.168.1.1"))), emptyMap()) }
        plug(Away.Why.GONE)
        val router = EditViewModel(container, "example")
        await("the address") { router.atHome.value && router.away.value != null }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("it can't open the local network", hasOwn, router.instead.value != null)
    }

    private inner class Other(override val ref: BackendRef) : BuildingBackend by container.backends.builder(ref) {
        @Volatile
        var asked: BackendWork? = null
        var signer: String? = null
        override val away: Away? = null
        override val opensLocalNetwork = false
        override val key = object : BackendKey {
            override fun fingerprint() = signer
            override val isCopied = true
            override val keptBy: Wording = { "Other" }
        }

        override fun supports(option: AppOption) = option != AppOption.CAMERA && option != AppOption.LOCATION

        override suspend fun run(work: BackendWork, observer: WorkObserver) {
            asked = work
            work.apps.indices.forEach { observer.ended(it, AppResult.Cancelled) }
        }
    }

    /** An app goes on with the plugin that has taken the place of its own, and keeps the key it was signed with. */
    @Test
    fun aPluginThatIsBackTakesItsAppsOver() {
        save()
        container.backends.plug(emptyList())
        runBlocking { container.recovery.adopt() }
        assertEquals("nothing has taken its place", ref, record().backend)
        val back = ref.copy(certificate = "bb")
        container.backends.plug(listOf(Back(back)))
        runBlocking { container.recovery.adopt() }
        assertEquals(back to "AA:BB", record().let { it.backend to it.signerFingerprint })
        assertFalse(record().waits)
    }

    private class Back(override val ref: BackendRef) : DirectBackend {
        override val installsApps = true
        override val card = BackendCard({ "Native app" }, { "Installed by Builder" }, CardIcon.DEVICE)

        override fun open(context: Context, record: WebAppRecord) = true

        override suspend fun saved(record: WebAppRecord, how: SavedAs) = Unit

        override suspend fun remove(record: WebAppRecord, forget: suspend () -> Unit): Boolean {
            forget()
            return true
        }
    }
}
