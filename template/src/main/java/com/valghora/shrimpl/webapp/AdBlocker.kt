package com.valghora.shrimpl.webapp

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.UrlClass
import com.valghora.shrimpl.core.adblock.CosmeticFilter
import com.valghora.shrimpl.core.adblock.FilterEngine
import com.valghora.shrimpl.core.adblock.FilterList
import com.valghora.shrimpl.core.adblock.ParsedFilters
import com.valghora.shrimpl.core.records.AppOptionsSync
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ad blocking and Hide app banners in the app (docs/TEMPLATE_SPEC.md T6.19, T6.22): the app's own copy of
 * each list its settings use ([FilterList.forSettings]), copied
 * from the Shrimpl that built it when Shrimpl has a newer one (docs/SHRIMPL_SPEC.md R15.3), and the
 * filter built from them. One per process, shared by every window; the filter is built off the main
 * thread, and what the first page asks for waits for it, up to [MOST_WAIT_MS].
 */
object AdBlocker {
    private val io = Executors.newSingleThreadExecutor()

    @Volatile
    private var engine: FilterEngine? = null

    /** The first filter while it is being built; null before that and once it is done. */
    @Volatile
    private var firstBuild: FirstBuild? = null

    /** [done] opens when the filter exists or can't be built; nobody waits after [until], by the clock that counts from the device's start. */
    private class FirstBuild(val done: CountDownLatch, val until: Long)

    /** The element-hiding script for the app's site (T6.20), or null when nothing is hidden. */
    @Volatile
    var hidingScript: String? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    /** Calls [listener] on the main thread whenever [hidingScript] changes; [forget] stops it. */
    fun observe(listener: () -> Unit) {
        listeners += listener
    }

    fun forget(listener: () -> Unit) {
        listeners -= listener
    }

    /**
     * Whether a window the page opens for [url] is an ad popup (T6.20). Sign-in windows (T2a) always
     * open, so logins and payments keep working.
     */
    fun blocksPopup(url: String, controller: DesktopSessionController, pageHost: String): Boolean {
        val filter = engine?.takeIf { blocking() } ?: return false
        val kind = controller.classify(url)
        if (kind == UrlClass.OAUTH) return false
        return filter.shouldBlockPopup(url, pageHost, thirdParty = kind != UrlClass.INTERNAL)
    }

    /** The lists [engine] was built from; it is rebuilt when the profile's settings use others. */
    @Volatile
    private var builtFor: List<FilterList> = emptyList()

    /** The lists the profile's ad blocking level and Hide app banners use now. */
    private fun lists(): List<FilterList> = FilterList.forSettings(WebApp.profile.adBlocking, WebApp.profile.hideAppBanners)

    /**
     * Whether the profile uses any list now: [engine] may still be the one built for the settings
     * before. Builds no list, since every request asks.
     */
    private fun blocking(): Boolean = WebApp.profile.let { FilterList.anyForSettings(it.adBlocking, it.hideAppBanners) }

    /** Builds the filter from the app's own copies for the profile's settings, when it isn't built yet. */
    fun start(context: Context) {
        val app = context.applicationContext
        if (engine != null || firstBuild != null || !blocking()) return io.execute { rebuildIfNeeded(app, force = false) }
        val first = FirstBuild(CountDownLatch(1), SystemClock.elapsedRealtime() + MOST_WAIT_MS)
        firstBuild = first
        io.execute {
            try {
                rebuildIfNeeded(app, force = false)
            } finally {
                firstBuild = null
                first.done.countDown()
            }
        }
    }

    /**
     * Holds a request back while the first filter is built, so that the page of a cold start has no ads either. WebView
     * asks one request at a time, on a thread of its own, so the page shows meanwhile but gets its scripts and images later.
     */
    private fun awaitFirstBuild() {
        val first = firstBuild ?: return
        first.done.await(first.until - SystemClock.elapsedRealtime(), TimeUnit.MILLISECONDS)
    }

    /**
     * Copies the lists [versions] says Shrimpl at [authority] has newer than the app's own, then rebuilds
     * the filter if anything changed. From the live-settings answer, after the profile took its settings.
     */
    fun update(context: Context, authority: String, versions: Map<FilterList, Long>) {
        val app = context.applicationContext
        io.execute {
            var copied = false
            val now = System.currentTimeMillis()
            lists().forEach { list ->
                val offered = versions[list] ?: 0L
                if (takesListVersion(offered, ownVersion(app, list), now)) copied = copy(app, authority, list, offered) || copied
            }
            rebuildIfNeeded(app, force = copied)
        }
    }

    /**
     * The empty 403 that stands in for a blocked request, or null to let it through. The page itself is
     * never blocked, nor anything on a sign-in domain (T2a), so logins and payments keep working; a request
     * to the app's own site is first-party.
     */
    fun intercept(request: WebResourceRequest, controller: DesktopSessionController, pageHost: String): WebResourceResponse? {
        if (request.isForMainFrame) return null
        awaitFirstBuild()
        val filter = engine?.takeIf { blocking() } ?: return null
        // WebView has parsed the URL already: its parts go on as they are.
        val uri = request.url
        val kind = controller.classify(uri.scheme, uri.host)
        if (kind == UrlClass.OAUTH) return null
        val host = uri.host ?: return null
        if (!filter.shouldBlock(uri.toString(), host, pageHost, thirdParty = kind != UrlClass.INTERNAL)) return null
        return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    private fun rebuildIfNeeded(context: Context, force: Boolean) {
        val lists = lists()
        if (lists.isEmpty()) {
            engine = null
            builtFor = lists
            publish(null)
            return
        }
        if (!force && engine != null && builtFor == lists) return
        val started = SystemClock.elapsedRealtime()
        val texts = lists.mapNotNull { list -> listFile(context, list).takeIf { it.exists() }?.readText() }
        if (texts.isEmpty()) return
        val parsed = ParsedFilters.parse(*texts.toTypedArray())
        engine = parsed.network
        builtFor = lists
        publish(hidingScript(parsed.hiding))
        Log.i(WebApp.profile.appId, "Ad blocking: ${engine?.ruleCount} rules from ${lists.joinToString { it.id }} in ${SystemClock.elapsedRealtime() - started} ms")
    }

    private fun publish(script: String?) {
        hidingScript = script
        main.post { listeners.forEach { it() } }
    }

    /**
     * The document-start script that hides ad slots (T6.20). It carries the generic selectors and those
     * of the app's own domains, and on each page picks what applies to its host: a domain's own rules,
     * none of the generic ones where the list turns them off for the site, and none at all for
     * `$elemhide`. Selectors go in groups inside `:is()`, whose selector list is forgiving, so one that
     * WebView can't parse drops alone, not with its group. Style rules (T6.22) follow the same choice of
     * generic and site rules, each its own CSS rule, so a bad one drops alone too.
     */
    private fun hidingScript(filter: CosmeticFilter): String? {
        val sites = filter.site(WebApp.profile.internalDomains)
        if (filter.generic.isEmpty() && filter.genericStyles.isEmpty() && sites.isEmpty()) return null
        val siteJson = JSONObject()
        sites.forEach { (domain, rules) ->
            siteJson.put(
                domain,
                JSONObject()
                    .put("h", JSONArray(rules.hide))
                    .put("s", JSONArray(rules.styles))
                    .put("u", JSONArray(rules.unhide))
                    .put("g", rules.genericHide)
                    .put("e", rules.elemHide),
            )
        }
        return HIDING_SCRIPT.replace("\$GENERIC", JSONArray(filter.generic).toString())
            .replace("\$STYLES", JSONArray(filter.genericStyles).toString())
            .replace("\$SITES", siteJson.toString())
    }

    /** Longer than the filter usually takes, and short enough that a page never seems stuck. */
    private const val MOST_WAIT_MS = 5_000L

    /** The largest list copied from Shrimpl, the most Shrimpl stores itself (R15.2). */
    private const val MAX_LIST_BYTES = 20L * 1024 * 1024

    private const val HIDING_SCRIPT = """
(() => {
  if (window.__shrimplHiding) return;
  window.__shrimplHiding = true;
  const generic = ${'$'}GENERIC;
  const genericStyles = ${'$'}STYLES;
  const sites = ${'$'}SITES;
  const host = location.hostname;
  let hide = [], styles = [], useGeneric = true;
  const unhide = new Set();
  for (const domain in sites) {
    if (host !== domain && !host.endsWith('.' + domain)) continue;
    const site = sites[domain];
    if (site.e) return;
    if (site.g) useGeneric = false;
    hide = hide.concat(site.h);
    styles = styles.concat(site.s);
    site.u.forEach((s) => unhide.add(s));
  }
  const all = (useGeneric ? generic : []).concat(hide).filter((s) => !unhide.has(s));
  const rules = (useGeneric ? genericStyles : []).concat(styles);
  if (!all.length && !rules.length) return;
  let css = '';
  for (let i = 0; i < all.length; i += 200) css += ':is(' + all.slice(i, i + 200).join(',') + '){display:none!important}';
  css += rules.join('');
  const style = document.createElement('style');
  style.textContent = css;
  (document.head || document.documentElement).appendChild(style);
})();
"""

    private fun copy(context: Context, authority: String, list: FilterList, version: Long): Boolean = try {
        val uri = Uri.Builder().scheme("content").authority(authority).appendPath(AppOptionsSync.LIST_PATH).appendPath(list.id).build()
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("no stream")
        val part = File(dir(context), "${list.id}.part")
        input.use { stream -> part.outputStream().use { copyCapped(stream, it) } }
        if (!part.renameTo(listFile(context, list))) throw IOException("could not store ${list.id}")
        File(dir(context), "${list.id}.version").writeText(version.toString())
        true
    } catch (e: IOException) {
        Log.w(WebApp.profile.appId, "Couldn't copy ${list.id} from Shrimpl: ${e.message}")
        false
    } catch (e: SecurityException) {
        Log.w(WebApp.profile.appId, "Shrimpl refused ${list.id}: ${e.message}")
        false
    }

    /** Copies [input] to [output], failing past [MAX_LIST_BYTES], the most Shrimpl itself stores (R15.2). */
    private fun copyCapped(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return
            total += n
            if (total > MAX_LIST_BYTES) throw IOException("list larger than ${MAX_LIST_BYTES / 1024 / 1024} MB")
            output.write(buffer, 0, n)
        }
    }

    private fun ownVersion(context: Context, list: FilterList): Long =
        File(dir(context), "${list.id}.version").takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: 0L

    private fun listFile(context: Context, list: FilterList) = File(dir(context), "${list.id}.txt")

    private fun dir(context: Context) = File(context.noBackupFilesDir, "adblock").apply { mkdirs() }
}

/** How far ahead of this device's clock an offered list version may be; the version is Shrimpl's save time. */
private const val MAX_CLOCK_SKEW_MS = 24 * 60 * 60 * 1000L

/**
 * Whether a list Shrimpl [offered] replaces the app's copy at version [own], at time [now] (T5.9, R15.3).
 * Versions are Shrimpl's save times: one more than [MAX_CLOCK_SKEW_MS] ahead is refused, and an own copy
 * that far ahead counts as none, so a copy taken from an untrusted provider before the builder check
 * can't block Shrimpl's lists for good.
 */
internal fun takesListVersion(offered: Long, own: Long, now: Long): Boolean {
    val latest = now + MAX_CLOCK_SKEW_MS
    val current = if (own > latest) 0L else own
    return offered in (current + 1)..latest
}
