package com.valghora.shrimpl.ui.create

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.ui.TestApps
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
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

    @Test
    fun aNewAppTakesNoInstalledAppsId() {
        TestApps.save()
        listOf("recipes", "soup").forEach { installed(WebAppApk.packageNameFor(it)) }
        installed("org.example.salad")
        val model = CreateViewModel(AppContainer(app))
        model.setUrl("recipes.invalid")
        model.continueWithoutDiscovery()
        val deadline = System.currentTimeMillis() + 30_000
        while (model.draft.value == null) {
            assertTrue("waited for the form", System.currentTimeMillis() < deadline)
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
        val draft = requireNotNull(model.draft.value)
        assertEquals("Recipes", draft.form.name)
        assertEquals("recipes2", draft.form.appId)
        fun idOf(name: String): String {
            model.update(draft.copy(form = draft.form.copy(name = name)))
            return requireNotNull(model.draft.value?.let(WebAppDraft::form)).appId
        }
        assertEquals("installed", "soup2", idOf("Soup"))
        assertEquals("in the list", "example2", idOf("Example"))
        assertEquals("another app's", "salad", idOf("Salad"))
    }
}
