package com.valghora.shrimpl.runtime

import android.content.Context
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.ContextThemeWrapper
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.PublicAddress
import com.valghora.shrimpl.core.UrlClass
import com.valghora.shrimpl.core.profile.allowedOriginRules
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.Executors
import org.json.JSONException
import org.json.JSONObject

/**
 * Dark mode (docs/TEMPLATE_SPEC.md T6.21), for the site alone: the app's own screens keep the device's
 * light or dark theme. WebView reports its context's theme as the page's `prefers-color-scheme`, so the
 * WebView gets a context of its own ([siteContext]) whose theme says light or dark as Dark mode does,
 * and a site with a dark design of its own shows it. A site that stays light is darkened by Dark Reader (MIT, `assets/darkreader/`), which rewrites the
 * page's colors rather than inverting it, so images and video keep theirs.
 *
 * Dark Reader runs in the page and reads the site's style sheets to rewrite them; those on other
 * domains it can't read there, so it asks the app ([listener]), which fetches them without cookies.
 */
class DarkTheme(private val context: Context, private val session: SiteSession, private val controller: DesktopSessionController) {
    private var webView: WebView? = null
    private var script: ScriptHandler? = null
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private val library: String by lazy {
        context.assets.open(LIBRARY_ASSET).bufferedReader().use { it.readText() }
    }

    private val listener = WebViewCompat.WebMessageListener { _, message, sourceOrigin, _, reply ->
        if (controller.classify(sourceOrigin.toString()) != UrlClass.INTERNAL) return@WebMessageListener
        val request = try {
            JSONObject(message.data ?: return@WebMessageListener)
        } catch (_: JSONException) {
            return@WebMessageListener
        }
        val id = request.optInt("id")
        val url = request.optString("url")
        io.execute {
            val answer = fetch(url)?.let { (type, body) ->
                JSONObject().put("id", id).put("ok", true).put("type", type).put("body", Base64.encodeToString(body, Base64.NO_WRAP))
            } ?: JSONObject().put("id", id).put("ok", false)
            main.post { post(reply, answer.toString()) }
        }
    }

    /** Adds the fetch bridge and the script to [webView] before its first load, if WebView supports both. */
    fun install(webView: WebView) {
        this.webView = webView
        // Invariant: one nested isFeatureSupported check per androidx.webkit call (T1.3).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(webView, BRIDGE, session.profile.allowedOriginRules, listener)
        }
        apply(reload = false)
    }

    /**
     * Applies the profile's dark mode: the script for the pages to come and, on the page showing now,
     * at once. [reload] loads the page again, for a change the user made, so the page also hears the new
     * `prefers-color-scheme`.
     */
    fun apply(reload: Boolean) {
        val view = webView ?: return
        val on = session.profile.darkMode.isOn()
        siteTheme(view.context.theme, on)
        // WebView reads its context's theme for `prefers-color-scheme` on a configuration change, not on a
        // reload: the change the theme just had is passed on to it as one.
        view.dispatchConfigurationChanged(view.resources.configuration)
        script?.remove()
        script = null
        // Invariant: one nested isFeatureSupported check per androidx.webkit call (T1.3).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val source = "(function () {\nvar module = { exports: {} }, exports = module.exports;\n$library\n" +
                BOOTSTRAP.replace("\$ON", on.toString()) + "\n})();"
            script = WebViewCompat.addDocumentStartJavaScript(view, source, session.profile.allowedOriginRules)
        }
        if (reload) view.reload() else view.evaluateJavascript("window.__shrimplDark && window.__shrimplDark.set($on);", null)
    }

    /** Stops the fetch thread once the activity is gone. */
    fun release() {
        io.shutdownNow()
        webView = null
    }

    private fun post(reply: JavaScriptReplyProxy, message: String) {
        if (webView == null) return
        reply.postToPage(message)
    }

    /**
     * A style sheet or image Dark Reader asked for: its type and bytes, or null. This reads past CORS, so
     * it is kept to what Dark Reader needs: only the app's own pages ask, without cookies, only from
     * public addresses (redirects included), only style sheets and images come back, and at most
     * [MAX_BYTES].
     */
    private fun fetch(url: String): Pair<String, ByteArray>? {
        var location = url
        repeat(MAX_REDIRECTS + 1) {
            val connection = try {
                val target = URL(location)
                if (!public(target)) return null
                target.openConnection() as HttpURLConnection
            } catch (e: IOException) {
                Log.w(session.profile.appId, "Dark mode couldn't open $location: ${e.message}")
                return null
            }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.useCaches = true
                val code = connection.responseCode
                if (code in REDIRECTS) {
                    location = URL(connection.url, connection.getHeaderField("Location") ?: return null).toString()
                    return@repeat
                }
                if (code != HttpURLConnection.HTTP_OK) return null
                return read(connection)
            } catch (e: IOException) {
                Log.w(session.profile.appId, "Dark mode couldn't fetch $location: ${e.message}")
                return null
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    /** The body of a style sheet or image of at most [MAX_BYTES], or null. */
    private fun read(connection: HttpURLConnection): Pair<String, ByteArray>? {
        val type = connection.contentType.orEmpty()
        if (!type.startsWith("text/css") && !type.startsWith("image/")) return null
        if (connection.contentLengthLong > MAX_BYTES) return null
        val body = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                body.write(buffer, 0, read)
                if (body.size() > MAX_BYTES) return null
            }
        }
        return type to body.toByteArray()
    }

    /** Whether [url] is http or https on a host whose every address is public; resolving it blocks. */
    private fun public(url: URL): Boolean {
        if (url.protocol != "https" && url.protocol != "http") return false
        val addresses = try {
            InetAddress.getAllByName(url.host)
        } catch (_: UnknownHostException) {
            return false
        }
        return addresses.all(PublicAddress::isPublic)
    }

    companion object {
        private const val LIBRARY_ASSET = "darkreader/darkreader.js"
        private const val BRIDGE = "AndroidDarkFetch"
        private const val TIMEOUT_MS = 10_000
        private const val MAX_BYTES = 4L * 1024 * 1024
        private const val BUFFER = 16 * 1024
        private const val MAX_REDIRECTS = 5
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)

        /**
         * The context to build the WebView with: [activity], whose theme follows the device, under a
         * theme of the WebView's own that says light or [dark], as the site's Dark mode does (T6.21).
         * [apply] changes it with Dark mode.
         *
         * Invariant: it adds only that to the activity's theme. `SiteTheme` applied again would bring back Material's own colors in place of the wallpaper's
         * (`WebPageThemeTest`).
         */
        fun siteContext(activity: Context, dark: Boolean): Context =
            ContextThemeWrapper(activity, overlay(dark))

        /** Sets [theme]'s `isLightTheme`, which WebView reports to the page as `prefers-color-scheme`. */
        private fun siteTheme(theme: Resources.Theme, dark: Boolean) =
            theme.applyStyle(overlay(dark), true)

        private fun overlay(dark: Boolean) = if (dark) R.style.SiteThemeOverlay_Dark else R.style.SiteThemeOverlay_Light

        /**
         * Runs after the library, in the same function, so `DarkReader` stays out of the page's globals.
         * Top frame only. While the page loads, a dark background stands in for it so it doesn't flash
         * white; once the document is parsed the cover is set aside to read the site's own background.
         * A dark one (or a transparent one on a dark color scheme) is the site's dark design, left as it
         * is; anything else gets Dark Reader.
         */
        private const val BOOTSTRAP = """
var DR = module.exports;
if (window === window.top && !window.__shrimplDark) {
  var on = ${'$'}ON, cover = null, waiting = false, pending = {}, next = 0;
  DR.setFetchMethod(function (url) {
    return new Promise(function (resolve, reject) {
      if (!window.AndroidDarkFetch) { reject(new Error('No fetch bridge')); return; }
      var id = ++next;
      pending[id] = { resolve: resolve, reject: reject };
      AndroidDarkFetch.postMessage(JSON.stringify({ id: id, url: url }));
    });
  });
  if (window.AndroidDarkFetch) {
    AndroidDarkFetch.onmessage = function (event) {
      var m = JSON.parse(event.data), p = pending[m.id];
      if (!p) return;
      delete pending[m.id];
      if (!m.ok) { p.reject(new Error('Not fetched')); return; }
      var raw = atob(m.body), bytes = new Uint8Array(raw.length);
      for (var i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
      p.resolve(new Response(bytes, { headers: { 'Content-Type': m.type } }));
    };
  }
  var background = function (el) {
    var c = getComputedStyle(el).backgroundColor.match(/[\d.]+/g);
    if (!c || (c.length > 3 && +c[3] === 0)) return null;
    return c.slice(0, 3).map(Number);
  };
  var siteIsDark = function () {
    var root = document.documentElement;
    var bg = background(root) || (document.body && background(document.body));
    if (!bg) return /dark/.test(getComputedStyle(root).colorScheme);
    var max = Math.max(bg[0], bg[1], bg[2]), min = Math.min(bg[0], bg[1], bg[2]);
    return (max + min) / 2 / 255 < 0.5;
  };
  var removeCover = function () { if (cover) { cover.remove(); cover = null; } };
  var decide = function () {
    waiting = false;
    if (!on) { removeCover(); return; }
    if (cover) cover.disabled = true;
    var dark = siteIsDark();
    removeCover();
    if (!dark) DR.enable({ mode: 1, brightness: 100, contrast: 100, sepia: 0 });
  };
  var set = function (value) {
    on = value;
    if (!on) { removeCover(); if (DR.isEnabled()) DR.disable(); return; }
    if (DR.isEnabled() || waiting) return;
    if (document.readyState !== 'loading') { decide(); return; }
    waiting = true;
    cover = document.createElement('style');
    cover.textContent = 'html, body { background-color: #181a1b !important; }';
    (document.head || document.documentElement).appendChild(cover);
    document.addEventListener('DOMContentLoaded', decide, { once: true });
  };
  window.__shrimplDark = { set: set };
  set(on);
}
"""
    }
}
