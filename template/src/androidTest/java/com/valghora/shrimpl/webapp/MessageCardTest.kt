package com.valghora.shrimpl.webapp

import android.Manifest
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.descendants
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.MaterialShapeDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Messages (docs/TEMPLATE_SPEC.md T3.5): how long each kind stays, what takes it away, which one shows, and what its card is like. */
@RunWith(AndroidJUnit4::class)
class MessageCardTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val dismiss get() = context.getString(R.string.action_dismiss)

    /** Allowed before a window opens: Android's question (T7.5) would take the keys. */
    @Before
    fun allowNotifications() = instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)

    /** A host of its own over the app's window, whose messages the test alone decides. */
    private fun withHost(block: (ActivityScenario<MainActivity>, MessageHost) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        PageDriver(scenario).loadTestPage()
        lateinit var host: MessageHost
        scenario.onActivity { activity ->
            host = MessageHost(activity, MessageHost.MAX_WIDTH_DP)
            activity.addContentView(host.view, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        }
        block(scenario, host)
    }

    @Test
    fun anErrorStaysAndSaysItIsOneUntilTriedAgain() = withHost { scenario, host ->
        awaitSaid(context.getString(R.string.message_error_spoken, "It failed")) {
            scenario.onActivity { host.show(AppMessage("It failed", MessageTone.ERROR)) }
        }
        Thread.sleep(12_000)
        assertTrue("it went by itself", device.hasObject(By.text("It failed")))
        assertTrue("no Dismiss", device.hasObject(By.text(dismiss)))
        scenario.onActivity { host.clearError() }
        assertTrue("it stayed when tried again", device.wait(Until.gone(By.text("It failed")), 5_000))
        scenario.onActivity { host.show(AppMessage.fixFirst(it)) }
        val fix = By.text(context.getString(R.string.rebuild_fix_settings))
        assertTrue("no second error", device.wait(Until.hasObject(fix), 5_000))
        assertTrue("an error the settings show too stayed", device.wait(Until.gone(fix), 15_000))
    }

    @Test
    fun whatStandsComesBackAfterAMessageUntilItsOwnDismiss() = withHost { scenario, host ->
        var ended = 0
        val standing = AppMessage("It stands", MessageTone.INFO, stays = true) { ended++ }
        scenario.onActivity { host.stand(standing) }
        assertTrue("it doesn't show", awaitText("It stands"))
        scenario.onActivity { host.show(AppMessage("It passes", MessageTone.INFO)) }
        assertTrue("no message over it", awaitText("It passes"))
        assertFalse("both show", device.hasObject(By.text("It stands")))
        assertTrue("it didn't come back", device.wait(Until.hasObject(By.text("It stands")), 15_000))
        assertEquals("another message ended it", 0, ended)
        tapText(dismiss)
        assertTrue("Dismiss didn't end it", device.wait(Until.gone(By.text("It stands")), 5_000))
        assertEquals(1, ended)
        scenario.onActivity { host.show(AppMessage("It stays", MessageTone.INFO, stays = true)) }
        tapText(dismiss)
        assertTrue("a message stayed", device.wait(Until.gone(By.text("It stays")), 5_000))
        assertFalse("it came back after its Dismiss", device.hasObject(By.text("It stands")))
    }

    @Test
    fun anErrorThatCanBeTriedAgainHasDismissBeforeIt() = withHost { scenario, host ->
        var tried = 0
        val error = AppMessage("It failed", MessageTone.ERROR, R.string.action_try_again) { tried++ }
        scenario.onActivity { host.show(error) }
        assertTrue("it doesn't show", awaitText("It failed"))
        val words = device.findObject(By.text("It failed")).visibleBounds
        val first = device.findObject(By.text(dismiss)).visibleBounds
        val last = device.findObject(By.text(context.getString(R.string.action_try_again))).visibleBounds
        assertEquals("the buttons aren't in one row", first.centerY(), last.centerY())
        assertEquals("the gap between them", 16f, (last.left - first.right) / context.resources.displayMetrics.density, 1f)
        assertTrue("they aren't under the text", first.centerY() > words.bottom)
        tapText(dismiss)
        assertTrue("Dismiss didn't end it", device.wait(Until.gone(By.text("It failed")), 5_000))
        assertEquals("Dismiss tried again", 0, tried)
        scenario.onActivity { host.show(error) }
        tapText(context.getString(R.string.action_try_again))
        assertTrue("it stayed when tried again", device.wait(Until.gone(By.text("It failed")), 5_000))
        assertEquals(1, tried)
    }

    /** Drags what says [text] by [dp] to the right, or to the left if that is negative, in [steps] of 5 ms. */
    private fun drag(text: String, dp: Int, steps: Int) {
        val at = requireNotNull(device.wait(Until.findObject(By.text(text)), 5_000)) { "\"$text\" doesn't show" }.visibleCenter
        val to = at.x + (dp * context.resources.displayMetrics.density).toInt()
        device.swipe(at.x, at.y, to.coerceIn(1, device.displayWidth - 1), at.y, steps)
    }

    @Test
    fun aSwipeTakesAMessageAwayWithoutItsButton() = withHost { scenario, host ->
        var undone = 0
        val undo = AppMessage("It can be undone", MessageTone.SUCCESS, R.string.action_undo) { undone++ }
        for ((message, dp) in listOf(undo to 150, undo to -150, AppMessage("It failed", MessageTone.ERROR) to 150)) {
            scenario.onActivity { host.show(message) }
            drag(message.text, dp, steps = 20)
            // Sooner than it would go by itself.
            assertTrue("\"${message.text}\" stayed after a swipe of $dp dp", device.wait(Until.gone(By.text(message.text)), 3_000))
        }
        assertEquals("the swipe selected Undo", 0, undone)
    }

    @Test
    fun aShortDragLeavesAMessageInPlaceAndItsButtonWorking() = withHost { scenario, host ->
        scenario.onActivity { host.show(AppMessage("It failed", MessageTone.ERROR)) }
        assertTrue("it doesn't show", awaitText("It failed"))
        val place = device.findObject(By.text("It failed")).visibleBounds
        // Half a second for 30 dp, too slow to throw it off.
        drag("It failed", 30, steps = 100)
        awaitUntil("it to go back to its place", 5_000) { device.findObject(By.text("It failed"))?.visibleBounds == place }
        tapText(dismiss)
        assertTrue("Dismiss stopped working", device.wait(Until.gone(By.text("It failed")), 5_000))
    }

    /** A swipe is a Dismiss, so what stands doesn't come back, but one of a message over it leaves it alone. */
    @Test
    fun swipingWhatStandsEndsIt() = withHost { scenario, host ->
        var ended = 0
        scenario.onActivity {
            host.stand(AppMessage("It stands", MessageTone.INFO, stays = true) { ended++ })
            host.show(AppMessage("It failed", MessageTone.ERROR))
        }
        drag("It failed", 150, steps = 20)
        assertTrue("it didn't come back", awaitText("It stands"))
        assertEquals("another message ended it", 0, ended)
        drag("It stands", 150, steps = 20)
        assertTrue("it stayed", device.wait(Until.gone(By.text("It stands")), 5_000))
        assertEquals(1, ended)
    }

    /** One without Dismiss goes by itself, but screen readers and Switch Access can dismiss it sooner. */
    @Test
    fun accessibilityServicesCanDismissAnyMessage() = withHost { scenario, host ->
        scenario.onActivity { host.show(AppMessage("It can be undone", MessageTone.SUCCESS, R.string.action_undo)) }
        assertTrue("it doesn't show", awaitText("It can be undone"))
        val text = instrumentation.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("It can be undone").single()
        assertTrue("it offers no Dismiss", text.performAction(AccessibilityNodeInfo.ACTION_DISMISS))
        assertTrue("it stayed", device.wait(Until.gone(By.text("It can be undone")), 3_000))
    }

    /**
     * With the button that had it gone, the keyboard focus goes back to what had it before, not to the window's first
     * control, also when a message from the message's own button takes its place.
     */
    @Test
    fun theKeyboardFocusGoesBackWhereItWas() {
        instrumentation.setInTouchMode(false)
        try {
            withHost { scenario, host ->
                lateinit var last: View
                scenario.onActivity { activity ->
                    (host.view.parent as ViewGroup).removeView(host.view)
                    val column = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.BOTTOM
                        for (name in listOf("First", "Last")) addView(MaterialButton(activity).apply { text = name }.also { last = it })
                        addView(host.view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                    }
                    activity.addContentView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                }
                awaitUntil("the window to leave touch mode", 10_000) { !last.isInTouchMode }
                val another = AppMessage("It came after", MessageTone.INFO)
                for (message in listOf(AppMessage("It failed", MessageTone.ERROR), AppMessage("It goes on", MessageTone.INFO, R.string.action_open) { host.show(another) })) {
                    scenario.onActivity { host.show(message) }
                    assertTrue("it doesn't show", awaitText(message.text))
                    instrumentation.runOnMainSync {
                        assertTrue(last.requestFocus())
                        assertTrue(host.view.descendants.first { it is MaterialButton && it.isShown }.requestFocus())
                    }
                    device.pressEnter()
                    assertTrue("it stayed", device.wait(Until.gone(By.text(message.text)), 5_000))
                    scenario.onActivity { assertTrue("the focus is on ${it.currentFocus}", last.isFocused) }
                }
            }
        } finally {
            instrumentation.resetInTouchMode()
        }
    }

    /** By itself WebView gives the focus to its first link, and scrolls up to it. */
    @Test
    fun aWebPageStaysWhereItWasAsAMessageGoesByKeyboard() {
        instrumentation.setInTouchMode(false)
        try {
            withHost { scenario, host ->
                val page = PageDriver(scenario).also { it.loadTestPage("<a href=\"#first\">First</a><div style=\"height:6000px\"></div><a href=\"#last\">Last</a>") }
                lateinit var web: WebView
                scenario.onActivity { web = it.window.decorView.let { decor -> (decor as ViewGroup).descendants.filterIsInstance<WebView>().first() } }
                awaitUntil("the window to leave touch mode", 10_000) { !web.isInTouchMode }
                page.js("scrollTo(0, 3000); 0")
                page.awaitJs("Math.round(scrollY) === 3000", "the page to scroll")
                scenario.onActivity { host.show(AppMessage("It failed", MessageTone.ERROR)) }
                assertTrue("it doesn't show", awaitText("It failed"))
                instrumentation.runOnMainSync {
                    assertTrue(web.isFocused)
                    assertTrue(host.view.descendants.first { it is MaterialButton && it.isShown }.requestFocus())
                }
                device.pressEnter()
                assertTrue("it stayed", device.wait(Until.gone(By.text("It failed")), 5_000))
                scenario.onActivity { assertTrue("the focus is on ${it.currentFocus}", web.isFocused) }
                Thread.sleep(1_000)
                assertEquals("3000", page.js("Math.round(scrollY)"))
            }
        } finally {
            instrumentation.resetInTouchMode()
        }
    }

    /** What there is to say while the window is hidden waits, however long that is: over other apps nothing of it shows. */
    @Test
    fun aMessageForAHiddenWindowShowsOnceItIsBack() = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        PageDriver(scenario).loadTestPage()
        scenario.moveToState(Lifecycle.State.CREATED)
        lateinit var activity: MainActivity
        scenario.onActivity { activity = it }
        instrumentation.runOnMainSync { activity.tell(AppMessage("It was saved", MessageTone.SUCCESS)) }
        Thread.sleep(5_000)
        scenario.moveToState(Lifecycle.State.RESUMED)
        assertTrue("it went unseen", awaitText("It was saved"))
        assertTrue("it stayed", device.wait(Until.gone(By.text("It was saved")), 15_000))
    }

    /** An error App options show stays over the page once they close, and goes back with them. */
    @Test
    fun anErrorOutlivesAppOptions() = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        PageDriver(scenario).loadTestPage()
        openAppOptions(scenario)
        scenario.onActivity { it.tell(AppMessage("It failed", MessageTone.ERROR)) }
        assertTrue("App options don't show it", awaitText("It failed"))
        fun overThePage(): Boolean {
            var there = false
            scenario.onActivity { activity -> there = activity.window.decorView.let { it as ViewGroup }.descendants.any { it is TextView && it.isShown && it.text.toString() == "It failed" } }
            return there
        }
        closeAppOptions(scenario)
        awaitUntil("it over the page", 5_000, ::overThePage)
        openAppOptions(scenario)
        awaitUntil("it to leave the page", 5_000) { !overThePage() }
        assertTrue("App options don't show it again", awaitText("It failed"))
        tapText(dismiss)
        assertTrue("Dismiss didn't take it away", device.wait(Until.gone(By.text("It failed")), 5_000))
        closeAppOptions(scenario)
        assertFalse("it came back", awaitText("It failed", timeoutMs = 1_000))
    }

    /** What is over a message slides down into its place rather than jumping. */
    @Test
    fun whatIsOverAMessageSlidesIntoItsPlace() = withHost { scenario, host ->
        lateinit var over: View
        scenario.onActivity { activity ->
            (host.view.parent as ViewGroup).removeView(host.view)
            over = View(activity)
            val column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM
                clipChildren = false
                addView(over, LinearLayout.LayoutParams(MATCH_PARENT, 10))
                addView(host.view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            activity.addContentView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        instrumentation.waitForIdleSync()
        withAnimatorScale(10) {
            fun height(): Int = host.view.run { if (visibility == View.VISIBLE) height else 0 }
            val rest = over.bottom
            scenario.onActivity { host.show(AppMessage("It failed", MessageTone.ERROR)) }
            val full = OptionRows.dp(context, 56)
            awaitUntil("it to be on its way in", 3_000) { height() in 1 until full }
            awaitUntil("it to have come", 10_000) { height() == full && over.bottom == rest - full }
            scenario.onActivity { host.clearError() }
            awaitUntil("what is over it to be on its way down", 3_000) { over.bottom in rest - full + 1 until rest }
            awaitUntil("what is over it to have its place", 10_000) { over.bottom == rest && height() == 0 }
        }
    }

    @Test
    fun everyButtonsLabelEndsAsFarFromTheCardsEnd() = withHost { scenario, host ->
        for (action in listOf(R.string.action_undo, R.string.action_open, R.string.action_dismiss, R.string.action_settings)) {
            val label = context.getString(action)
            scenario.onActivity { host.show(AppMessage("Any message", MessageTone.INFO, action, stays = true)) }
            instrumentation.waitForIdleSync()
            awaitUntil("$label laid out", 5_000) {
                var measured = false
                scenario.onActivity { measured = host.view.width > 0 && host.view.descendants.any { it is MaterialButton && it.text == label && it.width > 0 } }
                measured
            }
            scenario.onActivity { activity ->
                val button = host.view.descendants.first { it is MaterialButton && it.text == label } as MaterialButton
                val end = host.view.left() + host.view.width - (button.left() + button.width - button.paddingEnd - spareSide(button))
                assertEquals("$label's end, in dp", 28f, end / activity.resources.displayMetrics.density, 1f)
                assertTrue("$label is too narrow to touch", button.width >= OptionRows.dp(activity, 48))
            }
        }
    }

    /** Beside a text of one or two lines, both centered; under a longer one, its label 12 dp from the text. */
    @Test
    fun aLongerTextHasItsButtonUnderIt() = withHost { scenario, host ->
        for (words in listOf("Any message", "Any message ".repeat(60).trim())) {
            scenario.onActivity { host.show(AppMessage(words, MessageTone.INFO, stays = true)) }
            assertTrue("it doesn't show", awaitText(words))
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val button = host.view.descendants.first { it is MaterialButton } as MaterialButton
                val text = host.view.descendants.first { it is TextView && it.text.toString() == words } as TextView
                val card = text.parent as View
                val density = activity.resources.displayMetrics.density
                if (text.lineCount <= 2) {
                    assertTrue("not beside it", button.left >= text.right)
                    assertEquals("not centered", (text.top + text.bottom) / 2f, (button.top + button.bottom) / 2f, density)
                    assertEquals("one line's height, in dp", 56f, card.height / density, 1f)
                } else {
                    val label = (button.top + button.bottom - text.lineHeight) / 2f
                    assertEquals("the label's space over it, in dp", 12f, (label - text.bottom) / density, 3f)
                    assertEquals("and under it", 12f, (card.height - label - text.lineHeight) / density, 1f)
                }
            }
        }
        assertTrue("no text long enough", host.view.descendants.any { it is TextView && it.lineCount > 2 })
    }

    /** The theme's own card, light or dark, with 7:1 contrast for its text and icon, and 4.5:1 for its button. */
    @Test
    fun successAndErrorSuitTheDevicesTheme() {
        for (dark in listOf(false, true)) {
            withDeviceTheme(dark) {
                withHost { scenario, host ->
                    awaitDeviceTheme(scenario, dark)
                    for (tone in listOf(MessageTone.SUCCESS, MessageTone.ERROR)) scenario.onActivity {
                        host.show(AppMessage("Any message", tone, stays = true))
                        val text = host.view.descendants.first { it is TextView && it.text.toString() == "Any message" } as TextView
                        val card = checkNotNull(((text.parent as View).background as MaterialShapeDrawable).fillColor).defaultColor
                        assertEquals("$tone is the other theme's, dark: $dark", dark, ColorUtils.calculateLuminance(card) < 0.5)
                        val icon = checkNotNull((host.view.descendants.first { it is ImageView } as ImageView).imageTintList).defaultColor
                        val button = (host.view.descendants.first { it is MaterialButton } as MaterialButton).currentTextColor
                        for ((what, color, least) in listOf(Triple("text", text.currentTextColor, 7.0), Triple("icon", icon, 7.0), Triple("button", button, 4.5))) {
                            val contrast = ColorUtils.calculateContrast(color, card)
                            assertTrue("$tone's $what has $contrast:1, dark: $dark", contrast >= least)
                        }
                    }
                }
            }
        }
    }

    private fun View.left(): Int = IntArray(2).also(::getLocationInWindow)[0]

    /** The room at each side of a centered label narrower than its button. */
    private fun spareSide(button: TextView): Int {
        val room = button.width - button.paddingStart - button.paddingEnd
        return ((room - button.layout.getLineWidth(0)) / 2).toInt()
    }
}
