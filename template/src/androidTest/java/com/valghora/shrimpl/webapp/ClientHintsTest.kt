package com.valghora.shrimpl.webapp

import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.runtime.SessionPrefs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The user agent and the client hints a page sees say the same (docs/TEMPLATE_SPEC.md T6.1), as only WebView itself can tell. */
@RunWith(AndroidJUnit4::class)
class ClientHintsTest {
    /** A Site layout another test chose would override the profile's. */
    @Before
    fun startWithTheProfilesLayout() {
        SessionPrefs(InstrumentationRegistry.getInstrumentation().targetContext).apply {
            clear()
            userChoice = null
        }
    }

    /** What a page is told in [mode]. */
    private fun told(mode: UaMode): JSONObject {
        var told = ""
        withProfile(WebApp.profile.copy(userAgentMode = mode)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val page = PageDriver(scenario).also { it.loadTestPage() }
                told = page.runAsync(
                    "const more = await navigator.userAgentData.getHighEntropyValues(['platformVersion', 'architecture', 'bitness', 'model', 'fullVersionList']); " +
                        "window.__r = JSON.stringify({ agent: navigator.userAgent, ...more });",
                )
            }
        }
        assertFalse("the page can't read its hints: $told", told.startsWith("error:"))
        return JSONObject(told)
    }

    private fun assertIsChrome(told: JSONObject) {
        val agent = told.getString("agent")
        val major = requireNotNull(Regex("Chrome/(\\d+)\\.0\\.0\\.0 ").find(agent)) { "no reduced version: $agent" }.groupValues[1]
        for (list in listOf("brands", "fullVersionList")) {
            val brands = told.getJSONArray(list).let { all -> List(all.length()) { all.getJSONObject(it) } }.associate { it.getString("brand") to it.getString("version") }
            assertFalse("$list names WebView: $brands", "Android WebView" in brands)
            assertEquals("$list has another version than the user agent: $brands", major, brands["Google Chrome"]?.substringBefore('.'))
        }
    }

    @Test
    fun desktopIsChromeOnWindows() {
        val told = told(UaMode.DESKTOP)
        assertIsChrome(told)
        assertTrue(told.getString("agent"), "(Windows NT 10.0; Win64; x64)" in told.getString("agent"))
        assertEquals(listOf("Windows", "10.0.0", "x86", "64", ""), listOf("platform", "platformVersion", "architecture", "bitness", "model").map(told::getString))
        assertFalse(told.getBoolean("mobile"))
    }

    @Test
    fun mobileIsChromeOnThisDevice() {
        val told = told(UaMode.MOBILE)
        assertIsChrome(told)
        val agent = told.getString("agent")
        assertTrue(agent, "(Linux; Android 10; K)" in agent)
        assertEquals("Android", told.getString("platform"))
        assertEquals(agent, " Mobile " in agent, told.getBoolean("mobile"))
        // What a site may ask for stays the device's own.
        assertEquals(Build.MODEL, told.getString("model"))
        assertEquals(Build.VERSION.RELEASE, told.getString("platformVersion").substringBefore('.'))
    }
}
