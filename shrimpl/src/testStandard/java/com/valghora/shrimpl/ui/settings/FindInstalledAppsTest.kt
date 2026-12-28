package com.valghora.shrimpl.ui.settings

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.MessageState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** docs/SHRIMPL_SPEC.md R11.6: Find installed apps lists what is installed and missing from My Apps, and says how many that is. */
@RunWith(RobolectricTestRunner::class)
class FindInstalledAppsTest {
    private val app = TestApps.app
    private val messages = MessageState()

    private fun find(): String {
        val model = InstallSettingsViewModel(app.container)
        messages.current?.let(messages::dismiss)
        model.findApps(messages)
        val deadline = System.currentTimeMillis() + 5_000
        while (messages.current == null) {
            check(System.currentTimeMillis() < deadline) { "no message" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        return requireNotNull(messages.current).text(app.resources)
    }

    @Test
    fun anAppThatIsMissingIsAdded() {
        TestApps.save()
        val chat = TestApps.example.copy(profile = TestApps.example.profile.copy(name = "Chat", appId = "chat"))
        TestApps.installApk(chat.profile, number = 7)
        // Shrimpl finds web apps by their launcher entries.
        listOf(TestApps.example, chat).forEach {
            val activity = ComponentName(it.packageName, "Main")
            shadowOf(app.packageManager).addActivityIfNotPresent(activity)
            shadowOf(app.packageManager).addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        }
        assertEquals(app.resources.getQuantityString(R.plurals.find_apps_found, 1, 1), find())
        assertEquals(7, app.container.store.get("chat")?.buildNumber)
        assertEquals("the one in the list stays as it is", TestApps.example, app.container.store.get("example"))
        assertEquals(app.getString(R.string.find_apps_none), find())
    }
}
