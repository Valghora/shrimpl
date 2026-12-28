package com.valghora.shrimpl.ui

import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.R
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.InstallStatusReceiver
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.records.ShrimplBackup
import com.valghora.shrimpl.core.update.Release
import com.valghora.shrimpl.core.update.UpdateFrequency
import com.valghora.shrimpl.data.restoreShrimpl
import com.valghora.shrimpl.data.shrimplBackup
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.home.HomeScreen
import com.valghora.shrimpl.ui.settings.SettingsScreen
import com.valghora.shrimpl.update.UpdateResult
import com.valghora.shrimpl.update.UpdateStatus
import com.valghora.shrimpl.update.UpdateWork
import com.valghora.shrimpl.update.Updates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/**
 * Shrimpl updates (docs/SHRIMPL_SPEC.md R14): the About section of Settings, and the Home notice for
 * a release the check found.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class UpdatesTest {
    @get:Rule
    val compose = createComposeRule()

    private val container get() = TestApps.app.container
    private val updates get() = container.updates as Updates
    private val release = Release("1.9.9", 199, "https://example.com/a.apk", "https://example.com/a.apk.sha256", "https://example.com/r")

    @After
    fun reset() {
        container.settings.setUpdateFrequency(UpdateFrequency.DEFAULT)
        container.settings.setPreReleases(false)
    }

    private fun settings() = compose.setContent { MaterialTheme { SettingsScreen(onBack = null, onClose = {}, onBackup = {}) } }

    private fun home() = compose.setContent {
        MaterialTheme { HomeScreen(selected = null, showCreateButton = true, onCreate = {}, onSettings = {}, onPlugin = {}, onEdit = {}) }
    }

    private fun shows(text: String) = compose.onNodeWithText(text, substring = true).performScrollTo().assertExists()

    /** R14.2, R14.3: About's version row before any check, with Check, and no background check. */
    @Test
    fun aboutShowsTheVersionUncheckedAndDisabled() {
        settings()
        shows(string(R.string.update_current, BuildConfig.VERSION_NAME))
        shows(string(R.string.update_not_checked))
        shows(string(R.string.update_frequency_disabled_detail))
        compose.onNode(hasText(string(R.string.action_check)) and hasClickAction()).assertIsEnabled()
    }

    /** R14.2, R14.3: Disabled describes itself, and Check still works by hand. */
    @Test
    fun disabledLeavesCheckByHand() {
        container.settings.setUpdateFrequency(UpdateFrequency.DISABLED)
        settings()
        shows(string(R.string.update_frequency_disabled_detail))
        compose.onNode(hasText(string(R.string.action_check)) and hasClickAction()).assertIsEnabled()
    }

    /** R14.2: choosing an interval in Check for updates saves it, and its description follows. */
    @Test
    fun choosingAnIntervalSavesIt() {
        settings()
        compose.onNode(hasText(string(R.string.update_check)) and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.update_frequency_week)).performClick()
        assertEquals(UpdateFrequency.WEEK, container.settings.updateFrequency.value)
        shows(string(R.string.update_frequency_week_detail))
    }

    /** R14.8: off by default; turning it on says so and forgets what the last check found, and a backup has it (R11.12). */
    @Test
    fun preReleaseBuildsAreASwitchUnderTheVersion() {
        updates.record(UpdateResult.UpToDate, System.currentTimeMillis())
        settings()
        val item = compose.onNode(hasText(string(R.string.pre_releases)) and hasClickAction()).performScrollTo()
        item.assertIsOff()
        shows(string(R.string.pre_releases_off))
        item.performClick()
        item.assertIsOn()
        shows(string(R.string.pre_releases_on))
        shows(string(R.string.update_not_checked))
        assertEquals(true, container.shrimplBackup().preReleases)
        container.restoreShrimpl(ShrimplBackup(preReleases = false))
        item.assertIsOff()
    }

    /** R14.3: a found release is offered with Update. */
    @Test
    fun aFoundReleaseIsOffered() {
        updates.record(UpdateResult.Available(release), System.currentTimeMillis())
        settings()
        shows(string(R.string.update_available))
        compose.onNode(hasText(string(R.string.action_update)) and hasClickAction()).assertExists()
    }

    /** R14.3: up to date, the button checks again. */
    @Test
    fun upToDateOffersCheck() {
        updates.record(UpdateResult.UpToDate, System.currentTimeMillis())
        settings()
        shows(string(R.string.update_up_to_date))
        compose.onNode(hasText(string(R.string.action_check)) and hasClickAction()).assertIsEnabled()
    }

    /** R14.3: a failed check says so without a reason, and offers Retry. */
    @Test
    fun aFailedCheckOffersRetry() {
        updates.record(UpdateResult.Failed(string(R.string.update_error_unreachable)), System.currentTimeMillis())
        settings()
        shows(string(R.string.update_failed))
        compose.onNodeWithText(string(R.string.update_error_unreachable), substring = true).assertDoesNotExist()
        compose.onNode(hasText(string(R.string.action_retry)) and hasClickAction()).assertIsEnabled()
    }

    /** R14.3, R14.6: the user went away from Android's question about the update, which Update brings back. */
    @Test
    fun anUnansweredInstallWaitsForTheUser() {
        updates.record(UpdateResult.Available(release), System.currentTimeMillis())
        ReflectionHelpers.getField<MutableStateFlow<UpdateStatus>>(updates, "_status").update { it.copy(work = UpdateWork.INSTALLING) }
        InstallStatusReceiver.register("session 9", Updates.INSTALL)
        InstallStatusReceiver().onReceive(
            TestApps.app,
            Intent().putExtra(InstallStatusReceiver.EXTRA_ID, "session 9")
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, Intent("confirm")),
        )
        try {
            settings()
            val update = compose.onNode(hasText(string(R.string.action_update)) and hasClickAction())
            compose.waitUntil(20_000) { compose.onAllNodes(hasText(string(R.string.step_waiting_for_you), substring = true)).fetchSemanticsNodes().isNotEmpty() }
            while (shadowOf(TestApps.app).nextStartedActivity != null) Unit
            update.performScrollTo().performClick()
            assertEquals("confirm", shadowOf(TestApps.app).nextStartedActivity?.action)
        } finally {
            InstallStatusReceiver.finish("session 9", InstallResult.Cancelled)
        }
        compose.waitUntil(5_000) { !updates.status.value.asking }
        shows(string(R.string.update_installing))
        ReflectionHelpers.getField<MutableStateFlow<UpdateStatus>>(updates, "_status").update { it.copy(work = null) }
    }

    /** R14.4: Home shows the found release until it is dismissed, and not again for that version. */
    @Test
    fun theHomeNoticeShowsUntilDismissed() {
        updates.record(UpdateResult.Available(release), System.currentTimeMillis())
        home()
        val notice = string(R.string.update_notice, "1.9.9")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(notice)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(string(R.string.action_dismiss)).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(notice)).fetchSemanticsNodes().isEmpty() }
        assertEquals(199, updates.status.value.dismissedCode)
    }

    /** R14.4, R3.3: a swipe dismisses it too, and the notice of the next release shows in its place. */
    @Test
    fun aNewerReleaseShowsAfterTheHomeNoticeWasSwipedAway() {
        TestApps.save()
        updates.record(UpdateResult.Available(release), System.currentTimeMillis())
        home()
        compose.awaitHome()
        val notice = compose.onNodeWithText(string(R.string.update_notice, "1.9.9"))
        val place = notice.getUnclippedBoundsInRoot().left
        notice.performTouchInput { swipeRight() }
        compose.waitUntil(5_000) { updates.status.value.dismissedCode == 199 }
        compose.waitForIdle()
        notice.assertDoesNotExist()
        updates.record(UpdateResult.Available(release.copy(version = "2.0.0", code = 200)), System.currentTimeMillis())
        compose.waitForIdle()
        val next = compose.onNodeWithText(string(R.string.update_notice, "2.0.0")).assertIsDisplayed()
        assertEquals("it is off its place", place.value, next.getUnclippedBoundsInRoot().left.value, 0.5f)
    }

    /** R14.4: the notice also sits above a list of apps. */
    @Test
    fun theHomeNoticeSitsAboveTheApps() {
        TestApps.save()
        updates.record(UpdateResult.Available(release), System.currentTimeMillis())
        home()
        compose.awaitHome()
        compose.onNodeWithText(string(R.string.update_notice, "1.9.9")).assertExists()
    }

    /** R14.4: up to date, Home shows no notice. */
    @Test
    fun noNoticeWhenUpToDate() {
        updates.record(UpdateResult.UpToDate, System.currentTimeMillis())
        home()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.update_notice, "1.9.9")).assertDoesNotExist()
    }
}
