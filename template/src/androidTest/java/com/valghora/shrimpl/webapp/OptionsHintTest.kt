package com.valghora.shrimpl.webapp

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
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
 * The App options hint (docs/TEMPLATE_SPEC.md T5.8): a banner shows across the top after the first page
 * loads, above the page rather than over it, and once dealt with it doesn't show again. It doesn't use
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
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                assertTrue("the hint didn't show after the page loaded", device.wait(Until.hasObject(hint), 30_000))
                val hintBottom = requireNotNull(device.findObject(hint)) { "no hint" }.visibleBounds.bottom
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val page = IntArray(2).also { findWebView(activity.window.decorView)!!.getLocationOnScreen(it) }
                    assertTrue("the banner covers the page", page[1] >= hintBottom)
                }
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
    fun openingAppOptionsDismissesTheBanner() {
        SessionPrefs(context).optionsHintSeen = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                answerPermissionPrompt("^allow$", 5_000)
                assertTrue("the hint didn't show", device.wait(Until.hasObject(hint), 30_000))
                val now = SystemClock.uptimeMillis()
                val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
                instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_COMMA, 0, meta))
                instrumentation.sendKeySync(KeyEvent(now, now + 50, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_COMMA, 0, meta))
                assertTrue("Ctrl+, didn't open App options", awaitText(context.getString(R.string.app_options)))
                assertTrue("the hint stayed", device.wait(Until.gone(hint), 10_000))
                assertTrue("opening App options didn't count", SessionPrefs(context).optionsHintSeen)
                tapText(context.getString(R.string.action_done))
            }
        } finally {
            SessionPrefs(context).optionsHintSeen = true
        }
    }

    private fun findWebView(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findWebView(view.getChildAt(i))?.let { return it }
        return null
    }
}
