package com.valghora.shrimpl.webapp

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.google.android.material.shape.MaterialShapeDrawable
import com.valghora.shrimpl.runtime.R
import com.valghora.shrimpl.runtime.SessionPrefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The App options hint (docs/TEMPLATE_SPEC.md T5.8): a message shows after the first page loads, and
 * once dealt with it doesn't show again. It doesn't use [PageDriver], which deals with the hint.
 */
@RunWith(AndroidJUnit4::class)
class OptionsHintTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    private val hint = By.textContains(context.getString(R.string.site_options_hint))

    @Test
    fun dismissEndsTheHintForGood() {
        SessionPrefs(context).optionsHintSeen = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                answerPermissionPrompt("^allow$", 5_000)
                assertTrue("the hint didn't show after the page loaded", device.wait(Until.hasObject(hint), 30_000))
                tapText(context.getString(R.string.site_action_dismiss))
                assertTrue("the hint stayed", device.wait(Until.gone(hint), 10_000))
                assertTrue("Dismiss didn't count", SessionPrefs(context).optionsHintSeen)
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
            awaitSaid(context.getString(R.string.site_options_hint)) {
                scenario = ActivityScenario.launch(MainActivity::class.java)
                answerPermissionPrompt("^allow$", 5_000)
            }
            scenario.close()
        } finally {
            SessionPrefs(context).optionsHintSeen = true
        }
    }

    @Test
    fun theHintIsAtTheBottomInAnyWindow() {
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
                // The window resizes without a new activity.
                device.executeShellCommand("wm size 881x1015")
                awaitUntil("the hint at the bottom of the larger window", 10_000) { center()?.let { it > 891 && it < 1015 } == true }
            }
        } finally {
            device.executeShellCommand("wm size reset")
            device.executeShellCommand("wm density reset")
            SessionPrefs(context).optionsHintSeen = true
        }
    }

    /** T3.5: a message on screen while the device's theme changes gets the new theme's colors. */
    @Test
    fun theHintTakesANewThemesColors() {
        SessionPrefs(context).optionsHintSeen = false
        try {
            withDeviceTheme(dark = false) {
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    answerPermissionPrompt("^allow$", 5_000)
                    assertTrue("the hint didn't show", device.wait(Until.hasObject(hint), 30_000))
                    fun isDark(): Boolean? {
                        var card: Int? = null
                        scenario.onActivity { activity ->
                            val words = (activity.window.decorView as ViewGroup).descendants.firstOrNull { it is TextView && context.getString(R.string.site_options_hint) in it.text }
                            card = ((words?.parent as? View)?.background as? MaterialShapeDrawable)?.fillColor?.defaultColor
                        }
                        return card?.let { ColorUtils.calculateLuminance(it) < 0.5 }
                    }
                    awaitUntil("a light card", 10_000) { isDark() == false }
                    setDeviceTheme(dark = true)
                    awaitUntil("the dark theme's card", 10_000) { isDark() == true }
                }
            }
        } finally {
            SessionPrefs(context).optionsHintSeen = true
        }
    }

    @Test
    fun openingAppOptionsEndsTheHint() {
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
