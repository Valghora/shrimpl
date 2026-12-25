package com.valghora.shrimpl.webapp

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The App options hint (docs/TEMPLATE_SPEC.md T5.8): a card with a lightbulb shows after the first page loads, at the
 * bottom of a small window and the top of a larger one, and once dealt with it doesn't show again. It doesn't use
 * [PageDriver], which deals with the hint.
 */
@RunWith(AndroidJUnit4::class)
class OptionsHintTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    private val hint = By.textContains(context.getString(R.string.options_hint))

    @Test
    fun okayDismissesTheBannerForGood() {
        SessionPrefs(context).optionsHintSeen = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                answerPermissionPrompt("^allow$", 5_000)
                assertTrue("the hint didn't show after the page loaded", device.wait(Until.hasObject(hint), 30_000))
                tapText(context.getString(R.string.options_hint_okay))
                assertTrue("the hint stayed", device.wait(Until.gone(hint), 10_000))
                assertTrue("Okay didn't count", SessionPrefs(context).optionsHintSeen)
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertFalse("the hint showed again", device.wait(Until.hasObject(hint), 15_000))
            }
        } finally {
            SessionPrefs(context).optionsHintSeen = true
        }
    }

    @Test
    fun screenReadersSayTheHint() {
        SessionPrefs(context).optionsHintSeen = false
        try {
            lateinit var scenario: ActivityScenario<MainActivity>
            awaitSaid(context.getString(R.string.options_hint)) {
                scenario = ActivityScenario.launch(MainActivity::class.java)
                answerPermissionPrompt("^allow$", 5_000)
            }
            scenario.close()
        } finally {
            SessionPrefs(context).optionsHintSeen = true
        }
    }

    @Test
    fun theHintIsAtTheBottomOfASmallWindowAndTheTopOfALargerOne() {
        SessionPrefs(context).optionsHintSeen = false
        try {
            // Before the app starts: the hint's own sizes are in the density it was made in.
            device.executeShellCommand("wm density 160")
            device.executeShellCommand("wm size 411x891")
            ActivityScenario.launch(MainActivity::class.java).use {
                answerPermissionPrompt("^allow$", 5_000)
                assertTrue("the hint didn't show", device.wait(Until.hasObject(hint), 30_000))
                fun center() = device.findObject(hint)?.visibleCenter?.y
                awaitUntil("the hint at the bottom", 10_000) { center()?.let { it > 891 / 2 && it < 891 } == true }
                // The window resizes without a new activity, and the hint moves in place.
                device.executeShellCommand("wm size 881x1015")
                awaitUntil("the hint at the top", 10_000) { center()?.let { it < 1015 / 2 } == true }
            }
        } finally {
            device.executeShellCommand("wm size reset")
            device.executeShellCommand("wm density reset")
            SessionPrefs(context).optionsHintSeen = true
        }
    }

    @Test
    fun openingAppOptionsDismissesTheBanner() {
        SessionPrefs(context).optionsHintSeen = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                assertTrue("the hint didn't show", device.wait(Until.hasObject(hint), 30_000))
                openAppOptions(scenario)
                assertTrue("the hint stayed", device.wait(Until.gone(hint), 10_000))
                assertTrue("opening App options didn't count", SessionPrefs(context).optionsHintSeen)
                closeAppOptions(scenario)
            }
        } finally {
            SessionPrefs(context).optionsHintSeen = true
        }
    }
}
