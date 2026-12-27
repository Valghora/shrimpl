package com.valghora.shrimpl.ui

import android.content.Intent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.ui.TestApps.openCategory
import com.valghora.shrimpl.ui.TestApps.string
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** docs/SHRIMPL_SPEC.md R11.11: All settings in a web app opens its edit page, and a made-up intent opens nothing. */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class EditRequestTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<ShrimplActivity>? = null
    private val app get() = TestApps.app

    @Before
    fun setUp() = TestApps.save()

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun open(intent: Intent) {
        scenario = ActivityScenario.launch(intent)
        compose.waitForIdle()
    }

    private fun request(): Intent = shadowOf(app.container.appScreens.pendingIntent(app, TestApps.example.appId)).savedIntent

    private fun exists(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun await(text: String) = compose.waitUntil(TIMEOUT_MS) { exists(text) }

    @Test
    fun aMadeUpIntentOpensNothing() {
        val token = app.container.appScreens.add(TestApps.example.appId)
        open(
            Intent(app, ShrimplActivity::class.java).setAction(ShrimplActivity.ACTION_OPEN_SCREEN)
                .putExtra(ShrimplActivity.EXTRA_SCREEN, "guess").putExtra("app", TestApps.example.appId),
        )
        compose.waitForIdle()
        assertFalse(exists(string(R.string.section_general)))
        assertEquals("the page Shrimpl made is gone", TestApps.example.appId, app.container.appScreens.take(token))
    }

    /** Selected again while the page shows one of its categories, it goes back to them, once. */
    @Test
    fun aRequestOpensTheCategories() {
        open(request())
        await(string(R.string.section_general))
        compose.openCategory(R.string.section_power)
        await(string(R.string.field_stay_connected))
        val again = request()
        scenario?.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, again) }
        await(string(R.string.section_general))
        assertFalse(exists(string(R.string.field_stay_connected)))

        compose.openCategory(R.string.section_power)
        await(string(R.string.field_stay_connected))
        scenario?.recreate()
        await(string(R.string.field_stay_connected))
        assertFalse("the request was answered again", exists(string(R.string.section_general)))
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
