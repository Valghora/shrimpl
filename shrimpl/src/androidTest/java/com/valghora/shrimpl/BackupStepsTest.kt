package com.valghora.shrimpl

import android.app.Activity
import android.app.ActivityOptions
import android.app.Instrumentation.ActivityMonitor
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.valghora.shrimpl.build.BuildOutcome
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.SettingsBackup
import com.valghora.shrimpl.data.AppScreen
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opens [screen] as the web app it is for does (docs/SHRIMPL_SPEC.md R11.11), from this window. */
internal fun ShrimplActivity.open(screen: AppScreen) {
    val page = (application as ShrimplApp).container.appScreens.pendingIntent(this, screen)
    val options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
    startIntentSender(page.intentSender, null, 0, 0, 0, options.toBundle())
}

/**
 * The backup page's steps for an app that is really installed (docs/SHRIMPL_SPEC.md R11.12), each under the
 * accessibility checks (R1.1), and what an Import leaves in the app's record. The test answers for Android's file picker.
 */
@RunWith(AndroidJUnit4::class)
class BackupStepsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ShrimplActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val container get() = (context.applicationContext as ShrimplApp).container
    private val robot = InstallRobot(device)

    private val profile = Profile(name = "CI Backup", appId = "cibackup", startUrl = "https://example.com/", internalDomains = listOf("example.com"), iconBackground = "#3367D6")
    private val file = File(context.cacheDir, "backup-steps.json")
    private val picker = ActivityMonitor(
        IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply { addDataType("*/*") },
        ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file))),
        true,
    )

    @Before
    fun installTheApp() {
        robot.allowInstalls(context.packageName)
        val confirmer = robot.acceptSystemDialogs()
        val request = BuildRequest(profile, IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('C')), emptyMap(), existing = null)
        val outcome = runBlocking { withTimeout(150_000) { container.factory.build(request, container.installers.preferred()) {} } }
        confirmer.stop()
        assertTrue("the build ended with $outcome", outcome is BuildOutcome.Installed)
        file.writeText(SettingsBackup.write(listOf(AppBackup(profile.appId, LiveChanges(darkMode = DarkMode.DARK), RebuildChanges(allowCamera = true)))))
        instrumentation.addMonitor(picker)
        compose.enableAccessibilityChecks()
    }

    @After
    fun cleanUp() {
        robot.stopAll()
        instrumentation.removeMonitor(picker)
        file.delete()
        runBlocking { container.store.get(profile.appId)?.let { device.executeShellCommand("pm uninstall ${it.packageName}") } }
        runBlocking { container.store.delete(profile.appId) }
    }

    /** Waits for the step that shows [text] and checks its window. */
    private fun check(text: String) {
        compose.waitUntil(20_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNode(isRoot() and hasAnyDescendant(hasText(text))).tryPerformAccessibilityChecks()
    }

    private fun click(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    @Test
    fun aRestoresStepsPassTheChecksAndImportReachesTheApp() {
        try {
            compose.activity.open(AppScreen.Backup(profile.appId, restore = true, shrimpl = false))
            check(profile.name)
            click(context.getString(R.string.backup_next, 1))
            check(context.getString(R.string.backup_import))
            click(context.getString(R.string.action_rebuild))
            check(context.resources.getQuantityString(R.plurals.backup_rebuild_count, 1, 1))
            compose.onNode(hasContentDescription(context.getString(R.string.action_back)) and hasClickAction()).performClick()
            click(context.getString(R.string.backup_import))
            check(context.resources.getQuantityString(R.plurals.backup_restored, 1, 1))
            val record = requireNotNull(container.store.get(profile.appId))
            assertEquals(DarkMode.DARK, record.profile.darkMode)
            assertEquals(RebuildChanges(allowCamera = true), record.waiting)
        } catch (e: Throwable) {
            Evidence.capture("backup-steps")
            throw e
        }
    }
}
