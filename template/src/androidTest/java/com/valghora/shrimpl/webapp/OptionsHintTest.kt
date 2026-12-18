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
import java.util.regex.Pattern

/**
 * The App options hint (docs/TEMPLATE_SPEC.md T5.8): it shows after the first page loads, Open opens the
 * panel, and once dealt with it doesn't show again. It doesn't use [PageDriver], which deals with the hint.
 */
@RunWith(AndroidJUnit4::class)
class OptionsHintTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    /** Either wording: which one shows depends on whether the emulator has a keyboard. */
    private val hint = By.text(
        Pattern.compile(Pattern.quote(context.getString(R.string.options_hint_touch)) + "|" + Pattern.quote(context.getString(R.string.options_hint_keyboard))),
    )

    @Test
    fun theHintShowsOnceAndOpensAppOptions() {
        SessionPrefs(context).optionsHintSeen = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                answerPermissionPrompt("^allow$", 5_000)
                assertTrue("the hint didn't show after the page loaded", device.wait(Until.hasObject(hint), 30_000))
                tapText(context.getString(R.string.options_hint_open))
                assertTrue("Open didn't open App options", awaitText(context.getString(R.string.app_options)))
                assertTrue("the hint stayed", device.wait(Until.gone(hint), 10_000))
                tapText(context.getString(R.string.action_done))
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                assertFalse("the hint showed again", device.wait(Until.hasObject(hint), 15_000))
            }
        } finally {
            SessionPrefs(context).optionsHintSeen = true
        }
    }

    @Test
    fun theCloseButtonDismissesTheHintForGood() {
        SessionPrefs(context).optionsHintSeen = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                answerPermissionPrompt("^allow$", 5_000)
                assertTrue("the hint didn't show", device.wait(Until.hasObject(hint), 30_000))
                requireNotNull(device.findObject(By.desc(context.getString(R.string.options_hint_close)))) { "no close button" }.click()
                assertTrue("the hint stayed", device.wait(Until.gone(hint), 10_000))
                assertTrue("closing didn't count", SessionPrefs(context).optionsHintSeen)
            }
        } finally {
            SessionPrefs(context).optionsHintSeen = true
        }
    }
}
