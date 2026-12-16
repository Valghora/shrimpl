package com.valghora.shrimpl.discovery

import android.util.Base64
import android.webkit.CookieManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The hidden WebView of discovery (docs/SHRIMPL_SPEC.md R9.3, R9.4) on a real WebView: a page that
 * keeps its renderer busy ends the visit instead of hanging the search, and a search leaves no cookies.
 */
@RunWith(AndroidJUnit4::class)
class RenderedPassTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun page(html: String) = "data:text/html;base64," + Base64.encodeToString(html.toByteArray(), Base64.NO_WRAP)

    @Test
    fun aBusyPageEndsTheVisit() = runBlocking {
        val busy = page("<title>Busy</title><script>setTimeout(function () { for (;;) {} }, 200)</script>")
        val started = System.currentTimeMillis()
        val visit = RenderedPass(context).visit(busy, RenderedPass.Mode.WEBVIEW, timeoutMs = 10_000)
        assertNull(visit)
        // Load and settle, then the evaluation's own bound: well short of a hang.
        assertTrue(System.currentTimeMillis() - started < 15_000)
    }

    @Test
    fun forgettingClearsCookies() = runBlocking {
        val cookies = CookieManager.getInstance()
        withContext(Dispatchers.Main) { cookies.setCookie("https://example.com/", "seen=1") }
        RenderedPass(context).forget()
        assertNull(withContext(Dispatchers.Main) { cookies.getCookie("https://example.com/") })
    }
}
