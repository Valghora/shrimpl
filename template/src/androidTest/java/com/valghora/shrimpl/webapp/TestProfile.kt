package com.valghora.shrimpl.webapp

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.runtime.R
import com.valghora.shrimpl.runtime.SessionPrefs
import java.util.regex.Pattern
import org.junit.Assert.assertTrue

/**
 * Runs [block] with the template using [profile] instead of the neutral one it ships with, then puts the
 * neutral one back. The template reads its profile once, at application start (R7.1), into
 * [WebApp.session], and every window takes it from there, so swapping it before an activity starts
 * gives that activity, its bridges and its permission checks the test's profile, with a filter of its own. Production
 * code is left as it is: the swap goes through reflection on the property's backing field.
 */
fun <T> withProfile(profile: Profile, block: () -> T): T {
    val field = WebApp::class.java.getDeclaredField("session").apply { isAccessible = true }
    val shipped = WebApp.session
    field.set(null, WebApp.sessionOf(shipped.appContext, profile, shipped.builder))
    try {
        return block()
    } finally {
        field.set(null, shipped)
    }
}

/** The app's own settings of its site (T6.1), as the next window reads them. */
fun SessionPrefs(context: Context) = SessionPrefs(context, WebApp.session.name)

/** The neutral profile with every capability a page can ask for allowed (T6.5, T7). */
fun profileAllowingEverything(): Profile = WebApp.profile.copy(
    allowMicrophone = true,
    allowCamera = true,
    allowLocation = true,
    allowNotifications = true,
    allowProtectedMedia = true,
)

/**
 * Android's own permission prompt, answered by tapping the button whose text matches [button], such as
 * "Allow" or "Don't allow". Returns false when no prompt shows within [timeoutMs].
 */
fun answerPermissionPrompt(button: String, timeoutMs: Long = 10_000): Boolean {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    val selector = By.pkg(Pattern.compile(".*permissioncontroller.*")).text(Pattern.compile(button, Pattern.CASE_INSENSITIVE)).clickable(true)
    val target = device.wait(Until.findObject(selector), timeoutMs) ?: return false
    target.click()
    device.wait(Until.gone(selector), timeoutMs)
    return true
}

/** Waits for [text] anywhere on screen, such as the template's own dialogs and messages. */
fun awaitText(text: String, timeoutMs: Long = 10_000): Boolean =
    UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).wait(Until.hasObject(By.text(text)), timeoutMs) == true

/** Taps the on-screen text [text], such as a button of the template's own dialog. */
fun tapText(text: String, timeoutMs: Long = 10_000) {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    requireNotNull(device.wait(Until.findObject(By.text(text)), timeoutMs)) { "\"$text\" isn't on screen" }.click()
}

/** Opens App options (T5.8) with Ctrl+, once the app's window has focus: just after a dialog closes, the key is lost. */
fun openAppOptions(scenario: ActivityScenario<MainActivity>) {
    awaitAppFocus(scenario)
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val now = SystemClock.uptimeMillis()
    val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
    instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_COMMA, 0, meta))
    instrumentation.sendKeySync(KeyEvent(now, now + 50, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_COMMA, 0, meta))
    assertTrue("Ctrl+, didn't open App options", UiDevice.getInstance(instrumentation).wait(Until.hasObject(optionRow(instrumentation.targetContext.getString(R.string.site_option_dark_mode))), 10_000) == true)
}

/**
 * A row of App options titled [name]: screen readers hear the title, then, after a comma, whatever else it says. The
 * zoom's isn't one, as its buttons are heard on their own.
 */
fun optionRow(name: String): BySelector = By.desc(Pattern.compile("${Pattern.quote(name)}(, .+)?", Pattern.DOTALL))

/** The row of App options titled [title], scrolled to if it is further down. */
fun findOptionRow(@StringRes title: Int): UiObject2 {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val device = UiDevice.getInstance(instrumentation)
    val row = optionRow(instrumentation.targetContext.getString(title))
    device.waitForIdle()
    val found = device.findObject(row) ?: device.findObject(By.scrollable(true))?.scrollUntil(Direction.DOWN, Until.findObject(row))
    device.waitForIdle()
    return requireNotNull(found) { "${instrumentation.targetContext.getString(title)} isn't on screen" }
}

/** Closes App options with Esc, as any page of theirs (T5.8). */
fun closeAppOptions(scenario: ActivityScenario<MainActivity>) {
    UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressKeyCode(KeyEvent.KEYCODE_ESCAPE)
    awaitAppFocus(scenario)
}

private fun awaitAppFocus(scenario: ActivityScenario<MainActivity>) = awaitUntil("the app's window to have focus", 10_000) {
    var focused = false
    scenario.onActivity { focused = it.hasWindowFocus() }
    focused
}

/**
 * Forgets what the app keeps of its session (zoom, learned desktop mode, live settings). Not by deleting its file: a write
 * still on its way would bring that back for the tests that follow (docs/BUILD_NOTES.md, "A deleted preferences file comes back").
 */
fun forgetSession() = InstrumentationRegistry.getInstrumentation().targetContext
    .getSharedPreferences("${WebApp.profile.appId}_session", Context.MODE_PRIVATE).edit(commit = true) { clear() }
