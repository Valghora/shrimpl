package com.valghora.shrimpl.ui.interrupted

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.SavedBuild
import com.valghora.shrimpl.core.backend.SavedWork
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.FakeKeystore
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.installBuild
import com.valghora.shrimpl.ui.sign
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** What Shrimpl shows as it opens after a build whose end nobody has seen (docs/SHRIMPL_SPEC.md R11.13). The clock is paused, as in CreateBuildTest. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class InterruptedBuildsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val profile = TestApps.example.profile.copy(name = "New", appId = "newapp")
    private val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('N'))

    /** An earlier process wrote down the build of a new app, which it had just handed to Android. */
    private fun interrupted() {
        TestApps.save()
        TestApps.sign(TestApps.example)
        val key = requireNotNull(TestApps.app.container.store.get("example")).signerFingerprint
        val build = SavedBuild(BackendRef.APK_BUILDER, profile, icons, buildNumber = 1, templateVersion = 1, signerFingerprint = key)
        val app = SavedApp("newapp", "New", "com.valghora.shrimpl.app.newapp", listed = false, progress = SavedApp.Progress.BUILDING, build = build)
        runBlocking { AppContainer(TestApps.app).work.begin(SavedWork("id", System.currentTimeMillis(), alone = true, fixing = false, listOf(app)), emptyMap()) }
    }

    private fun shown(text: Int) = compose.onAllNodes(hasText(string(text))).fetchSemanticsNodes().isNotEmpty()

    private fun await(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!done()) {
            assertTrue("timed out waiting for $what", System.nanoTime() < end)
            settle()
        }
        repeat(10) { settle() }
    }

    private fun settle() {
        ShadowLooper.idleMainLooper(FRAME_MS, TimeUnit.MILLISECONDS)
        compose.mainClock.advanceTimeBy(FRAME_MS)
        Thread.sleep(5)
    }

    private fun open(test: () -> Unit) = ActivityScenario.launch(ShrimplActivity::class.java).use {
        compose.mainClock.autoAdvance = false
        test()
    }

    private fun click(text: Int) = compose.onNode(hasClickAction() and hasText(string(text))).performClick()

    @Test
    fun itSaysThatTheBuildWasInterruptedUntilItIsClosed() = FakeKeystore.use {
        interrupted()
        open {
            await("the end of the build") { shown(R.string.build_interrupted) }
            click(R.string.action_close)
            await("the sheet to close") { !shown(R.string.build_interrupted) }
        }
        open {
            repeat(30) { settle() }
            assertTrue("it shows again after Close", !shown(R.string.build_interrupted))
        }
    }

    /** R5.3: Android installed the first app without Shrimpl, which still asks for a backup of its key. */
    @Test
    fun theBackupQuestionOpensTheKeysPage() = FakeKeystore.use {
        interrupted()
        TestApps.installBuild(WebAppRecord.create(profile, icons, templateVersion = 1, signerFingerprint = "", now = 0, backend = BackendRef.APK_BUILDER), 1)
        open {
            await("the question") { shown(R.string.backup_prompt_title) }
            assertTrue("nothing went wrong", !shown(R.string.build_title_failed))
            click(R.string.action_back_up_now)
            await("the APK Builder's page") { shown(R.string.plugin_included_about) && !shown(R.string.backup_prompt_title) }
        }
    }

    private companion object {
        const val FRAME_MS = 100L
    }
}
