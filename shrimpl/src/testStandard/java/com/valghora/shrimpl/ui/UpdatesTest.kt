package com.valghora.shrimpl.ui

import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.R
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.InstallStatusReceiver
import com.valghora.shrimpl.backend.Installers
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.records.ShrimplBackup
import com.valghora.shrimpl.core.update.Release
import com.valghora.shrimpl.core.update.UpdateFrequency
import com.valghora.shrimpl.data.restoreShrimpl
import com.valghora.shrimpl.data.shrimplBackup
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.ui.TestApps.awaitHome
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.AnswerButtons
import com.valghora.shrimpl.ui.common.LocalMessages
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.UpdateQuestion
import com.valghora.shrimpl.ui.home.HomeScreen
import com.valghora.shrimpl.ui.settings.SettingsScreen
import com.valghora.shrimpl.update.UpdateRequest
import com.valghora.shrimpl.update.UpdateResult
import com.valghora.shrimpl.update.UpdateSchedule
import com.valghora.shrimpl.update.UpdateStatus
import com.valghora.shrimpl.update.UpdateWork
import com.valghora.shrimpl.update.Updates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        updates.schedule(UpdateFrequency.DISABLED)
    }

    private val messages = MessageState()

    private fun settings() = compose.setContent {
        MaterialTheme {
            CompositionLocalProvider(LocalMessages provides messages) {
                SettingsScreen(onBack = null, onClose = {}, onBackup = {})
                UpdateQuestion(updates)
            }
        }
    }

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

    /** R14.2, R14.9: an interval is saved once updates are allowed, and its description follows. */
    @Test
    fun choosingAnIntervalSavesIt() {
        settings()
        compose.onNode(hasText(string(R.string.update_check)) and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.update_frequency_week)).performClick()
        assertEquals("before the answer", UpdateFrequency.DISABLED, container.settings.updateFrequency.value)
        compose.onNodeWithText(string(R.string.action_allow)).performClick()
        assertEquals(UpdateFrequency.WEEK, container.settings.updateFrequency.value)
        shows(string(R.string.update_frequency_week_detail))
    }

    /** R14.9: Check asks first. Cancel leaves everything as it was, and the next request asks again; Allow does it, and nothing asks after that. */
    @Test
    fun whetherToAllowUpdatesIsAskedUntilTheyAre() {
        settings()
        val check = compose.onNode(hasText(string(R.string.action_check)) and hasClickAction()).performScrollTo()
        check.performClick()
        compose.onNodeWithText(string(R.string.update_allow_title)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.action_cancel)).performClick()
        compose.onNodeWithText(string(R.string.update_allow_title)).assertDoesNotExist()
        assertEquals(UpdateStatus(), updates.status.value)
        // An update rather than a check, which would reach for GitHub: a debug build's ends by saying it can't.
        updates.record(UpdateResult.Available(release), System.currentTimeMillis())
        compose.onNode(hasText(string(R.string.action_update)) and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.action_allow)).performClick()
        compose.waitUntil(5_000) { updates.status.value.installError != null }
        compose.onNode(hasText(string(R.string.action_retry)) and hasClickAction()).performClick()
        compose.onNodeWithText(string(R.string.update_allow_title)).assertDoesNotExist()
        assertEquals(null, updates.status.value.question)
    }

    /**
     * R14.9: Disallow takes away what was found, the checks and their settings, also in the next run of Shrimpl, and
     * leaves Update channel, whose Restore brings them back as they were. A message says so each time.
     */
    @Test
    fun disallowedUpdatesAreGoneUntilRestored() {
        container.settings.setUpdateFrequency(UpdateFrequency.DAY)
        updates.schedule(UpdateFrequency.DAY)
        updates.record(UpdateResult.Available(release), System.currentTimeMillis())
        settings()
        compose.onNode(hasText(string(R.string.action_update)) and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.action_disallow)).performClick()
        assertEquals(string(R.string.update_disallowed), messages.current?.text(TestApps.app.resources))
        shows(string(R.string.update_channel_refused))
        listOf(R.string.action_check, R.string.action_update, R.string.pre_releases, R.string.update_check).forEach {
            compose.onNode(hasText(string(it)) and hasClickAction()).assertDoesNotExist()
        }
        assertEquals("the notice stays", null, updates.status.value.notice)
        assertEquals("the check stays", false, scheduled())

        // The next start of Shrimpl, and a backup, which may change the frequency but starts nothing.
        assertEquals(true, Store.selfUpdates(TestApps.app, Installers(TestApps.app, container.settings), container.settings)?.status?.value?.refused)
        container.scheduleUpdateChecks()
        container.restoreShrimpl(ShrimplBackup(updateFrequency = UpdateFrequency.WEEK.name, preReleases = true))
        assertEquals(UpdateStatus(refused = true, lastChecked = updates.status.value.lastChecked), updates.status.value)
        assertEquals("a check came back", false, scheduled())

        // The message is over the end of the page until it goes by itself.
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithText(string(R.string.update_disallowed)).assertDoesNotExist()
        compose.onNode(hasText(string(R.string.action_restore_updates)) and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.update_allowed)).assertExists()
        shows(string(R.string.update_frequency_week_detail))
        compose.onNode(hasText(string(R.string.action_check)) and hasClickAction()).assertExists()
        assertEquals("no check again", true, scheduled())
    }

    private fun scheduled() = WorkManager.getInstance(TestApps.app).getWorkInfosForUniqueWork(UpdateSchedule.WORK).get().any { !it.state.isFinished }

    /** R14.9: Cancel is at the start, its word in line with the text, and the answers at the end, Allow last; without the room they are under each other. */
    @Test
    fun cancelIsApartFromTheAnswers() {
        var width by mutableStateOf(320.dp)
        compose.setContent {
            MaterialTheme { Box(Modifier.width(width)) { AnswerButtons("Cancel" to {}, "No" to {}, "Yes" to {}) } }
        }
        fun bounds() = listOf("Cancel", "No", "Yes").map { compose.onNodeWithText(it).getUnclippedBoundsInRoot() }
        val (cancel, no, yes) = bounds()
        assertEquals("Cancel's word isn't at the start", -12f, cancel.left.value, 1f)
        assertTrue("the answers aren't apart", no.left - cancel.right > 24.dp && yes.left > no.right)
        assertEquals("Yes isn't at the end", 320f, yes.right.value, 1f)
        assertEquals("not beside each other", cancel.top.value, yes.top.value, 1f)
        width = 120.dp
        val (under, middle, top) = bounds()
        assertTrue("not under each other", top.bottom <= middle.top && middle.bottom <= under.top)
        assertEquals("not at the end", 120f, under.right.value, 1f)
    }

    /** R14.9, R11.12: a backup can't turn on the checks by itself. */
    @Test
    fun aRestoredFrequencyWaitsForTheAnswer() {
        val backup = ShrimplBackup(updateFrequency = UpdateFrequency.DAY.name)
        assertEquals("it asks for notifications too early", false, container.restoreShrimpl(backup))
        assertEquals(UpdateFrequency.DISABLED, container.settings.updateFrequency.value)
        assertEquals(UpdateRequest.CheckEvery(UpdateFrequency.DAY), updates.status.value.question)
        updates.allow()
        assertEquals(UpdateFrequency.DAY, container.settings.updateFrequency.value)
        assertEquals(true, container.restoreShrimpl(backup))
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
        updates.allow()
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
