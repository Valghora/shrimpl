package com.valghora.shrimpl.runtime

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.UrlClass
import com.valghora.shrimpl.core.adblock.CosmeticFilter
import com.valghora.shrimpl.core.adblock.FilterEngine
import com.valghora.shrimpl.core.adblock.FilterList
import java.util.concurrent.CopyOnWriteArraySet
import org.json.JSONArray
import org.json.JSONObject

/** What a set of block lists says: which requests to block, and what to hide on pages. */
class Filters(val engine: FilterEngine, val hiding: CosmeticFilter)

/**
 * Ad blocking and Hide app banners for one site (docs/TEMPLATE_SPEC.md T6.19, T6.22): the filter of the lists its
 * settings use ([FilterList.forSettings]), from the app's own copies ([BlockLists]), which come from the Shrimpl that
 * built it. Every window of the site shares it; the filter is built off the main thread, and until it exists nothing is
 * blocked.
 */
class AdBlocker(private val session: SiteSession) {
    private val lists get() = session.host.shared.lists

    @Volatile
    private var engine: FilterEngine? = null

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
    fun start() = lists.run(::rebuildIfNeeded)

    /**
     * Copies the lists [versions] says Shrimpl at [authority] has newer than the app's own, then rebuilds
     * the filter if anything changed. From the live-settings answer, after the profile took its settings.
     */
    fun update(authority: String, versions: Map<FilterList, Long>) = lists.run {
        lists.copyNewer(used(), authority, versions, session.profile.appId)
        rebuildIfNeeded()
    }

    /**
     * Whether a page's request for [url] is an ad. Nothing on a sign-in domain (T2a) is, so logins and payments keep
     * working; a request to the site's own domains is first-party.
     */
    fun blocks(url: Uri, controller: DesktopSessionController, pageHost: String): Boolean {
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
            publish(null)
            return
        }
        val edition = lists.edition(used)
        if (edition.files.isEmpty() || (engine != null && builtFrom == edition)) return
        val filters = lists.read(edition)
        engine = filters.engine
        builtFrom = edition
        publish(hidingScript(filters.hiding))
        Log.i(session.profile.appId, "Ad blocking: ${filters.engine.ruleCount} rules from ${used.joinToString { it.id }}")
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
