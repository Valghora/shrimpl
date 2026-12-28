package com.valghora.shrimpl.ui.create

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.SavedWork
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.ui.TestApps
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * R11.2: a new app's ID is neither one in the list nor one of an installed web app that isn't, as another Shrimpl's or
 * one taken off the list: Android would take the new app for an update of that one.
 */
@RunWith(RobolectricTestRunner::class)
class CreateIdTest {
    private val app = TestApps.app

    private fun installed(packageName: String) {
        val activity = ComponentName(packageName, "Main")
        shadowOf(app.packageManager).addActivityIfNotPresent(activity)
        shadowOf(app.packageManager).addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    private fun await(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!done()) {
            assertTrue("waited for $what", System.currentTimeMillis() < deadline)
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    /** The form of a new app, which is called Recipes. */
    private fun form(container: AppContainer) = CreateViewModel(container).also { model ->
        model.setUrl("recipes.invalid")
        model.continueWithoutDiscovery()
        await("the form") { model.draft.value != null }
    }

    private fun appId(model: CreateViewModel) = requireNotNull(model.draft.value?.let(WebAppDraft::form)).appId

    @Test
    fun aNewAppTakesNoInstalledAppsId() {
        TestApps.save()
        listOf("recipes", "soup").forEach { installed(WebAppApk.packageNameFor(it)) }
        installed("org.example.salad")
        val model = form(AppContainer(app))
        val draft = requireNotNull(model.draft.value)
        assertEquals("Recipes", draft.form.name)
        assertEquals("recipes2", draft.form.appId)
        fun idOf(name: String): String {
            model.update(draft.copy(form = draft.form.copy(name = name)))
            return appId(model)
        }
        assertEquals("installed", "soup2", idOf("Soup"))
        assertEquals("in the list", "example2", idOf("Example"))
        assertEquals("another app's", "salad", idOf("Salad"))
    }

    /** Try again can still install a new app whose build failed, so another one doesn't take its ID; a closed one's is free. */
    @Test
    @Category(NeedsBuilder::class)
    fun aNewAppTakesNoIdOfABuildThatIsntClosed() {
        val container = AppContainer(app)
        val recipes = SavedApp("recipes", "Recipes", WebAppApk.packageNameFor("recipes"), listed = false, progress = SavedApp.Progress.FAILED)
        val opened = form(container)
        assertEquals("recipes", appId(opened))
        runBlocking { container.work.begin(SavedWork("run", startedAt = 1, alone = true, fixing = false, apps = listOf(recipes)), emptyMap()) }
        assertEquals("recipes2", appId(form(container)))
        assertEquals("in the next process, too", "recipes2", appId(form(AppContainer(app))))

        // The form was open before that build began.
        assertTrue(opened.create())
        await("the new app's build") { runBlocking { container.work.newIds() } == setOf("recipes", "recipes2") }

        container.work.finish("run", Job())
        assertEquals("closed, though it is still ending", setOf("recipes2"), runBlocking { container.work.newIds() })
    }
}
