package com.valghora.shrimpl.webapp

import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.core.AdBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The loading bar (docs/TEMPLATE_SPEC.md T6.23): it shows, heard as "Loading", while a page is still
 * loading, and Esc stops the load and takes it away. The page waits on an image from an address that
 * never answers, so it stays loading for as long as the test needs.
 */
@RunWith(AndroidJUnit4::class)
class LoadingBarTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    @Test
    fun theBarShowsWhileAPageLoadsAndEscStopsIt() {
        withProfile(WebApp.profile.copy(adBlocking = AdBlocking.OFF)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val driver = PageDriver(scenario)
                driver.loadTestPage("<img src=\"http://10.255.255.1/never.png\" alt=\"\">")
                val bar = By.desc(context.getString(R.string.page_loading))
                assertTrue("the bar didn't show while the image loads", device.wait(Until.hasObject(bar), 10_000))
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ESCAPE)
                assertTrue("Esc didn't stop the load", device.wait(Until.gone(bar), 10_000))
                driver.awaitJs("document.readyState === 'complete'", "the stopped page to settle")
            }
        }
    }
}
