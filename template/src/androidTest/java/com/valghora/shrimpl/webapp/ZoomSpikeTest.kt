package com.valghora.shrimpl.webapp

import android.content.res.Configuration
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Spike, not for merging: how each way of zooming a WebView behaves in the template's layouts, for the
 * App options zoom. It measures and logs (tag ZoomSpike); it asserts nothing.
 */
@RunWith(AndroidJUnit4::class)
class ZoomSpikeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private enum class Layout { WINDOW_WIDTH, WIDE_OVERVIEW }
    private enum class Technique { NONE, TEXT_ZOOM, CSS_ZOOM, DENSITY, ZOOM_BY, INITIAL_SCALE }

    private val responsive = "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"></head>"
    private val desktop = "<!doctype html><html><head></head>"
    private val body = "<body style=\"margin:0;font:16px sans-serif\"><div class=\"vw\" style=\"width:100vw;height:4px;background:red\"></div>" +
        "<p id=\"t\">Probe text</p><div id=\"b\" style=\"width:100px;height:20px;background:blue\"></div>" +
        "<div id=\"wide\" style=\"width:WIDEpx;height:4px;background:green\"></div><p id=\"marker\">ready</p></body></html>"

    private val probe = "JSON.stringify({iw:innerWidth,vvw:Math.round(visualViewport.width),vvs:+visualViewport.scale.toFixed(3)," +
        "dpr:+devicePixelRatio.toFixed(3),sw:document.documentElement.scrollWidth," +
        "vw:Math.round(document.querySelector('.vw').getBoundingClientRect().width)," +
        "text:+document.getElementById('t').getBoundingClientRect().height.toFixed(1)," +
        "box:+document.getElementById('b').getBoundingClientRect().width.toFixed(1)," +
        "boxOnScreenPx:Math.round(document.getElementById('b').getBoundingClientRect().width*devicePixelRatio*visualViewport.scale)," +
        "narrow320:matchMedia('(max-width: 320px)').matches,fs:getComputedStyle(document.getElementById('t')).fontSize})"

    private fun js(view: WebView, script: String): String? {
        val latch = CountDownLatch(1)
        var raw: String? = null
        instrumentation.runOnMainSync { view.evaluateJavascript(script) { raw = it; latch.countDown() } }
        if (!latch.await(5, TimeUnit.SECONDS)) return null
        val value = JSONTokener(raw ?: "null").nextValue()
        return if (value == JSONObject.NULL) null else value.toString()
    }

    private fun measure(scenario: ActivityScenario<MainActivity>, layout: Layout, page: String, technique: Technique): String {
        var view: WebView? = null
        val density = instrumentation.targetContext.resources.displayMetrics.density
        scenario.onActivity { activity ->
            val context = if (technique == Technique.DENSITY) {
                val config = Configuration(activity.resources.configuration).apply { densityDpi = (densityDpi * 1.5f).toInt() }
                ContextThemeWrapper(activity, R.style.Theme_Wrapper).apply { applyOverrideConfiguration(config) }
            } else {
                activity
            }
            val web = WebView(context)
            web.settings.javaScriptEnabled = true
            web.settings.setSupportZoom(true)
            web.settings.builtInZoomControls = true
            web.settings.displayZoomControls = false
            web.settings.useWideViewPort = layout == Layout.WIDE_OVERVIEW
            web.settings.loadWithOverviewMode = layout == Layout.WIDE_OVERVIEW
            if (technique == Technique.TEXT_ZOOM) web.settings.textZoom = 150
            if (technique == Technique.INITIAL_SCALE) web.setInitialScale((density * 150).toInt())
            activity.findViewById<FrameLayout>(android.R.id.content)
                .addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            val html = page + body.replace("WIDE", if (page == desktop) "1000" else "10")
            web.loadDataWithBaseURL("https://example.com/", html, "text/html", "utf-8", "https://example.com/")
            view = web
        }
        val web = checkNotNull(view)
        val deadline = System.currentTimeMillis() + 15_000
        while (js(web, "document.getElementById('marker') !== null && document.readyState === 'complete'") != "true") {
            check(System.currentTimeMillis() < deadline) { "the probe page didn't load" }
            Thread.sleep(200)
        }
        Thread.sleep(800)
        when (technique) {
            Technique.CSS_ZOOM -> js(web, "document.documentElement.style.zoom = '1.5'; 0")
            Technique.ZOOM_BY -> instrumentation.runOnMainSync { web.zoomBy(1.5f) }
            else -> Unit
        }
        Thread.sleep(800)
        val result = js(web, probe) ?: "no answer"
        instrumentation.runOnMainSync {
            (web.parent as ViewGroup).removeView(web)
            web.destroy()
        }
        return result
    }

    @Test
    fun measureEveryTechniqueInEveryLayout() {
        withProfile(WebApp.profile) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                answerPermissionPrompt("^allow$", 5_000)
                val metrics = instrumentation.targetContext.resources.displayMetrics
                Log.i(TAG, "screen ${metrics.widthPixels}x${metrics.heightPixels} px, density ${metrics.density}")
                for (layout in Layout.entries) {
                    for ((pageName, page) in listOf("responsive" to responsive, "desktop-only" to desktop)) {
                        for (technique in Technique.entries) {
                            Log.i(TAG, "RESULT $layout $pageName $technique ${measure(scenario, layout, page, technique)}")
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val TAG = "ZoomSpike"
    }
}
