package com.valghora.shrimpl.runtime

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.UrlClass
import com.valghora.shrimpl.core.adblock.CosmeticFilter
import com.valghora.shrimpl.core.adblock.FilterEngine
import com.valghora.shrimpl.core.adblock.FilterList
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/** What a set of block lists says: which requests to block, and what to hide on pages. */
class Filters(val engine: FilterEngine, val hiding: CosmeticFilter)

/**
 * Ad blocking and Hide app banners for one site (docs/TEMPLATE_SPEC.md T6.19, T6.22): the filter of the lists its
 * settings use ([FilterList.forSettings]), from the app's [BlockLists]. Every window of the site shares it; the filter is
 * built off the main thread, and what the first page asks for waits for it, up to [MOST_WAIT_MS].
 */
class AdBlocker(private val session: SiteSession) {
    private val lists get() = session.host.shared.lists

    @Volatile
    private var engine: FilterEngine? = null

    /**
     * What [engine] is of, kept for the app's next site with the same lists (T1.4), which finds it only while someone has it. An app
     * that is one site keeps no more than it uses.
     */
    private var forOthers: Filters? = null

    /** The first filter while it is being built; null before that and once it is done. */
    @Volatile
    private var firstBuild: FirstBuild? = null

    /** [done] opens when the filter exists or can't be built; nobody waits after [until], by the clock that counts from the device's start. */
    private class FirstBuild(val done: CountDownLatch, val until: Long)

    /** The element-hiding script for the site (T6.20), or null when nothing is hidden. */
    @Volatile
    var hidingScript: String? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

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

    /** The lists [engine] was built from; it is rebuilt when the settings use others, or the app has a newer copy of one. */
    private var builtFrom: BlockLists.Edition? = null

    /** The lists the site's ad blocking level and Hide app banners use now. */
    private fun used(): List<FilterList> = FilterList.forSettings(session.profile.adBlocking, session.profile.hideAppBanners)

    /**
     * Whether the site uses any list now: [engine] may still be the one built for the settings
     * before. Builds no list, since every request asks.
     */
    private fun blocking(): Boolean = session.profile.let { FilterList.anyForSettings(it.adBlocking, it.hideAppBanners) }

    /** Builds the filter for the site's settings, when it isn't built yet. */
    fun start() {
        if (engine != null || firstBuild != null || !blocking()) return lists.run(::rebuildIfNeeded)
        val first = FirstBuild(CountDownLatch(1), SystemClock.elapsedRealtime() + MOST_WAIT_MS)
        firstBuild = first
        lists.run {
            try {
                rebuildIfNeeded()
            } finally {
                firstBuild = null
                first.done.countDown()
            }
        }
    }

    /**
     * Holds a request back while the first filter is built, so that the page of a cold start has no ads either. WebView
     * asks off the main thread, so the page shows meanwhile but gets its scripts and images later.
     */
    private fun awaitFirstBuild() {
        val first = firstBuild ?: return
        first.done.await(first.until - SystemClock.elapsedRealtime(), TimeUnit.MILLISECONDS)
    }

    /**
     * Has [copy] bring the lists the site uses up to date, then rebuilds the filter if anything changed. After the
     * profile took the settings that came with them.
     */
    fun update(copy: (List<FilterList>) -> Unit) = lists.run {
        copy(used())
        rebuildIfNeeded()
    }

    /**
     * Whether a page's request for [url] is an ad. Nothing on a sign-in domain (T2a) is, so logins and payments keep
     * working; a request to the site's own domains is first-party. Waits for the first filter, so never on the main thread.
     */
    fun blocks(url: Uri, controller: DesktopSessionController, pageHost: String): Boolean {
        awaitFirstBuild()
        val filter = engine?.takeIf { blocking() } ?: return false
        // WebView has parsed the URL already: its parts go on as they are.
        val kind = controller.classify(url.scheme, url.host)
        if (kind == UrlClass.OAUTH) return false
        val host = url.host ?: return false
        return filter.shouldBlock(url.toString(), host, pageHost, thirdParty = kind != UrlClass.INTERNAL)
    }

    private fun rebuildIfNeeded() {
        val used = used()
        if (used.isEmpty()) {
            engine = null
            forOthers = null
            publish(null)
            return
        }
        val started = SystemClock.elapsedRealtime()
        val edition = lists.edition(used)
        if (edition.files.isEmpty() || (engine != null && builtFrom == edition)) return
        val filters = lists.read(edition) ?: return
        engine = filters.engine
        forOthers = filters.takeIf { session.host.key != null }
        builtFrom = edition
        publish(hidingScript(filters.hiding))
        Log.i(session.profile.appId, "Ad blocking: ${filters.engine.ruleCount} rules from ${used.joinToString { it.id }} in ${SystemClock.elapsedRealtime() - started} ms")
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
        val sites = filter.site(session.profile.internalDomains)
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

    private companion object {
        /** Longer than the filter usually takes, and short enough that a page never seems stuck. */
        const val MOST_WAIT_MS = 5_000L

        const val HIDING_SCRIPT = """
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
    }
}
