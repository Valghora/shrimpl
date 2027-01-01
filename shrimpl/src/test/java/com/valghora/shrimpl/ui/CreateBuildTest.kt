package com.valghora.shrimpl.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.BuildSheets
import com.valghora.shrimpl.ui.interrupted.InterruptedViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * R3.4: a new app that couldn't be built leaves its page open with what was entered, to change something and create it
 * again. There is no Android Keystore here, so every build fails at signing. The clock is paused, as in [CreateFocusTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class CreateBuildTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private fun button(text: Int) = compose.onNode(hasClickAction() and hasText(string(text)))

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!shown(text)) {
            assertTrue("timed out waiting for $text", System.nanoTime() < end)
            settle()
        }
        repeat(10) { settle() }
    }

    private fun settle() {
        ShadowLooper.idleMainLooper(FRAME_MS, TimeUnit.MILLISECONDS)
        compose.mainClock.advanceTimeBy(FRAME_MS)
    }

    @Test
    @Category(NeedsBuilder::class)
    fun aBuildThatFailsKeepsWhatWasEntered() {
        ActivityScenario.launch(ShrimplActivity::class.java).use { scenario ->
            compose.mainClock.autoAdvance = false
            await(string(R.string.action_new_web_app))
            button(R.string.action_new_web_app).performClick()
            await(string(R.string.create_url_intro))
            compose.onNode(hasSetTextAction()).performTextReplacement("127.0.0.1:1/recipes")
            compose.onNode(hasSetTextAction()).performImeAction()
            await(string(R.string.search_failed))
            button(R.string.action_continue).performClick()
            await(string(R.string.action_create))
            // R16.7: the site is on this device, so only an installed app can open it.
            await(string(R.string.open_as_web_local))
            compose.onNode(hasText(string(R.string.open_as_web))).assertIsNotEnabled()
            compose.onNode(hasText(requireNotNull(TestApps.app.container.backends.builder?.card).name(TestApps.app.resources))).assertIsSelected()
            button(R.string.action_create).performClick()
            await(string(R.string.build_title_failed))
            // R11.13: an earlier build's end waits for this sheet.
            lateinit var sheets: BuildSheets
            scenario.onActivity { sheets = ViewModelProvider(it)[InterruptedViewModel::class.java].sheets }
            val closed = CoroutineScope(Dispatchers.Default).async { sheets.awaitNone() }
            Thread.sleep(700)
            assertTrue("the window doesn't know of the sheet", !closed.isCompleted)
            button(R.string.action_close).performClick()
            repeat(20) { settle() }
            assertTrue("the sheet is gone", !shown(string(R.string.build_title_failed)))
            runBlocking { withTimeout(10_000) { closed.await() } }
            assertTrue("the page is gone", shown(string(R.string.action_create)))
            assertTrue("the address is gone", compose.onAllNodes(hasText("127.0.0.1:1/recipes", substring = true)).fetchSemanticsNodes().isNotEmpty())
        }
    }

    private companion object {
        const val FRAME_MS = 100L
    }
}
