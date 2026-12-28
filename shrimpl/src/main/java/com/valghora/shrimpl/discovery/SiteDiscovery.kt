package com.valghora.shrimpl.discovery

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import android.webkit.WebSettings
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.PublicAddress
import com.valghora.shrimpl.core.discovery.Discovery
import com.valghora.shrimpl.core.discovery.DiscoveryException
import com.valghora.shrimpl.core.discovery.Draft
import com.valghora.shrimpl.core.discovery.Evidence
import com.valghora.shrimpl.core.discovery.HtmlHead
import com.valghora.shrimpl.core.discovery.IconChoice
import com.valghora.shrimpl.core.discovery.IconSources
import com.valghora.shrimpl.core.discovery.PublicSuffixList
import com.valghora.shrimpl.core.discovery.Request
import com.valghora.shrimpl.core.discovery.ScriptSignals
import com.valghora.shrimpl.core.discovery.SimpleIcon
import com.valghora.shrimpl.core.discovery.SimpleIcons
import com.valghora.shrimpl.core.discovery.SlimVisit
import com.valghora.shrimpl.core.discovery.Visit
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.core.testing.TestSearch
import com.valghora.shrimpl.icons.IconImages
import com.valghora.shrimpl.testing.TestMode
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Turns a URL into a [Draft] on the device (docs/SHRIMPL_SPEC.md R9): a static fetch of the page and
 * its web manifest, a hidden-WebView pass for what only exists once rendered, then the core discovery
 * rules. Cancel the calling coroutine to stop it.
 */
/** Search stopped at [stage], with [message] to show under it (R3.2). [outOfReach]: this build of Shrimpl can do nothing with the site (R12.8). */
class SearchFailure(val stage: SiteDiscovery.Stage, message: String, val outOfReach: Boolean = false) : Exception(message)

/** Discovery's draft, with the site's own icon for the Website option (a PNG of at most 512 px) and the glyph for the Brand one, if it has them. */
class Discovered(val draft: Draft, val websiteIcon: IconChoice.Raster?, val brandIcon: IconRecord?)

/**
 * Discovery on the device (R9): reads the site, renders it in a hidden
 * WebView, and turns what it found into a draft. [brands] finds Brand icons (R10.1), and [localNetwork] says whether
 * it searches sites on the local network (R9.4); a store's build can have neither (R12.8).
 */
class SiteDiscovery(private val context: Context, private val brands: SimpleIcons?, private val localNetwork: Boolean) {
    /** Stages shown while discovery runs (R3.2). */
    enum class Stage { FETCHING_PAGE, READING_MANIFEST, CHECKING_PAGE, FINDING_ICON }

    private val data by lazy { DiscoveryData.get(context) }

    /**
     * Discovers the site at [input] (https assumed), reporting each [Stage]. Throws
     * [DiscoveryException] for an address that isn't one, and [SearchFailure] with
     * the failed stage and a message for the user when the site can't be read. A site on the local
     * network needs Android's permission first (R9.4): [askForLocalNetwork] asks, and says whether it was given.
     */
    suspend fun discover(
        input: String,
        askForLocalNetwork: suspend () -> Boolean,
        onStage: suspend (Stage) -> Unit,
    ): Discovered = coroutineScope {
        val url = normalizeUrl(input) ?: throw DiscoveryException("Enter a valid web address")
        TestMode.search(url)?.let { playBack(it, onStage) }
        // The first call can load the WebView provider: not on the caller's (main) thread.
        val desktopAgent = withContext(Dispatchers.IO) { RenderedPass.desktopUserAgent(WebSettings.getDefaultUserAgent(context)) }
        val network = Network(desktopAgent, mayReach = { localNetwork || !isOnLocalNetwork(it) })

        // ----- Static pass -----
        onStage(Stage.FETCHING_PAGE)
        if (localNetwork && needsLocalNetwork(url) && !askForLocalNetwork() && !onVpn()) {
            throw SearchFailure(Stage.FETCHING_PAGE, context.getString(R.string.search_local_network))
        }
        val document = withContext(Dispatchers.IO) {
            runInterruptible {
                try {
                    network.get(url)
                } catch (e: IOException) {
                    throw SearchFailure(Stage.FETCHING_PAGE, context.getString(loadFailure(e)), outOfReach = e is OutOfReach)
                }
            }
        }
        // R3.2: sites behind bot protection often answer 403 to a plain request but let a browser in,
        // so a 403 only fails the search if the hidden browser is refused too (below).
        val refused = document.status == HTTP_FORBIDDEN
        httpFailure(document.status)?.let { throw SearchFailure(Stage.FETCHING_PAGE, context.getString(it)) }
        val staticPage = HtmlHead.parse(document.body.decodeToString(), document.finalUrl)

        onStage(Stage.READING_MANIFEST)
        val staticManifestUrl = HtmlHead.manifestUrl(staticPage)
        // The manifest loads while the hidden browser visits; nothing in between needs it.
        val staticManifest = async { staticManifestUrl?.let { fetchManifest(network, it) } }

        // ----- Rendered pass (R9.3) -----
        // At most 20 seconds over three visits; if they fail, the static result stands.
        onStage(Stage.CHECKING_PAGE)
        val rendered = RenderedPass(context, localNetwork)
        // The three visits share cookies, so a bot challenge passed once lets the others in; none outlive the search.
        val (desktop, dark, webview) = try {
            val desktop = rendered.visit(url, RenderedPass.Mode.DESKTOP_LIGHT, DESKTOP_TIMEOUT_MS)
            if (refused && (desktop == null || (desktop.errorStatus ?: 0) >= HTTP_ERROR)) {
                throw SearchFailure(Stage.CHECKING_PAGE, context.getString(R.string.search_denied))
            }
            // The dark and phone visits don't depend on each other, so they run side by side.
            val dark = async { desktop?.let { rendered.visit(it.finalUrl ?: url, RenderedPass.Mode.DESKTOP_DARK, SECONDARY_TIMEOUT_MS) } }
            val webview = async { rendered.visit(url, RenderedPass.Mode.WEBVIEW, SECONDARY_TIMEOUT_MS) }
            Triple(desktop, dark.await(), webview.await())
        } finally {
            withContext(NonCancellable) { rendered.forget() }
        }
        val page = desktop?.page ?: staticPage
        var manifestUrl = staticManifestUrl
        var manifest = staticManifest.await()
        if (manifestUrl == null) {
            // Some single-page apps add the manifest link from script.
            manifestUrl = HtmlHead.manifestUrl(page)
            manifest = manifestUrl?.let { fetchManifest(network, it) }
        }
        val signals = scanScripts(network, desktop)

        val evidence = Evidence(
            desktop = Visit(
                requestedUrl = url,
                finalUrl = desktop?.finalUrl ?: document.finalUrl,
                status = document.status,
                headers = document.headers,
                redirectChain = document.redirectChain,
                requests = listOf(Request(document.finalUrl, "document")) + desktop?.requests.orEmpty(),
                signals = signals,
                page = page,
                manifestUrl = manifestUrl,
                manifest = manifest,
            ),
            dark = SlimVisit(topColor = dark?.page?.topColor),
            webview = SlimVisit(
                status = webview?.errorStatus,
                finalUrl = webview?.finalUrl,
                title = webview?.page?.title,
                text = webview?.text,
                navigations = webview?.navigations.orEmpty(),
            ),
        )

        onStage(Stage.FINDING_ICON)
        val sources = object : IconSources {
            override fun fetch(url: String) = network.bodyOrNull(url)
        }
        withContext(Dispatchers.IO) {
            runInterruptible {
                val draft = Discovery.draft(evidence, url, data.psl, sources, brands = brands)
                draft.notes.mapNotNull { it.seen }.forEach { Log.i(TAG, it) }
                // R10.1: the Website option, also when the best icon was a brand glyph. Stored small.
                val website = Discovery.websiteIcon(draft, sources)?.let { icon ->
                    runCatching { IconImages.squarePng(icon.bytes) }.getOrNull()
                        ?.let { png -> icon.copy(bytes = png, format = "png", size = minOf(icon.size, IconImages.MAX_PX)) }
                }
                Discovered(draft, website, brandIcon = brands?.let { WebAppDraft.brandOf(draft.icon) })
            }
        }
    }

    /** A test search address goes through the steps up to its failing one, offline, and fails there (R13.3). */
    private suspend fun playBack(test: TestSearch, onStage: suspend (Stage) -> Unit): Nothing {
        Stage.entries.take(test.stage + 1).forEach { onStage(it) }
        val message = when (test) {
            TestSearch.NOT_FOUND, TestSearch.NO_SUCH_HOST -> R.string.search_not_found
            TestSearch.DENIED -> R.string.search_denied
            TestSearch.UNAVAILABLE -> R.string.search_unavailable
            TestSearch.ERROR -> R.string.search_error
            TestSearch.OFFLINE -> R.string.search_offline
            TestSearch.TIMEOUT -> R.string.search_timeout
            TestSearch.CERTIFICATE -> R.string.search_certificate
            TestSearch.PRIVATE_CERTIFICATE -> R.string.search_certificate_private
            TestSearch.NOT_LOADED -> R.string.search_not_loaded
        }
        throw SearchFailure(Stage.entries[test.stage], context.getString(message))
    }

    /** What a failed page load says (R3.2), by what went wrong. */
    private fun loadFailure(e: IOException): Int = when {
        e is OutOfReach -> R.string.search_local_network
        offline() -> R.string.search_offline
        e is UnknownHostException -> R.string.search_not_found
        e is SocketTimeoutException -> R.string.search_timeout
        e is UnconfirmedCertificate -> unconfirmedAt(e.host)
        e is SSLException -> R.string.search_certificate
        else -> R.string.search_not_loaded
    }

    /** What an error status says (R3.2); null when the page loaded (or for 403, decided later). */
    private fun httpFailure(status: Int): Int? = when {
        status < HTTP_ERROR || status == HTTP_FORBIDDEN -> null
        status == HTTP_NOT_FOUND -> R.string.search_not_found
        status >= HTTP_SERVER_ERROR -> R.string.search_unavailable
        else -> R.string.search_error
    }

    private fun offline(): Boolean = activeNetwork()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true

    /** A VPN may lead to a private address without the local network, so a search there goes on without the permission. */
    private fun onVpn(): Boolean = activeNetwork()?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

    private fun activeNetwork(): NetworkCapabilities? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return connectivity.getNetworkCapabilities(connectivity.activeNetwork)
    }

    /** Whether [url] is on the local network, and Android keeps that from Shrimpl until the user allows it (R9.4). */
    private suspend fun needsLocalNetwork(url: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return false
        if (context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED) return false
        val host = java.net.URI(url).host
        return withContext(Dispatchers.IO) { runInterruptible { isOnLocalNetwork(host) } }
    }

    /**
     * Whether the site at [address] is on the local network or this device, where no window of Shrimpl's can open it (R16.7);
     * false for what isn't an address.
     */
    suspend fun isAtHome(address: String): Boolean {
        val host = normalizeUrl(address)?.let { java.net.URI(it).host } ?: return false
        return withContext(Dispatchers.IO) { runInterruptible { PublicAddress.isPrivateHost(host) || isOnLocalNetwork(host) } }
    }

    /** Whether [host] is on the local network, for which its name is looked up. One that isn't found is for the search itself to report. */
    private fun isOnLocalNetwork(host: String) =
        PublicAddress.isLocalNetwork(host, runCatching { InetAddress.getAllByName(host).toList() }.getOrDefault(emptyList()))

    /** The simple-icons brand named [name] ("GitHub" -> `github`), or null; for "Continue without discovery" (R3.2). */
    suspend fun simpleIcon(name: String): SimpleIcon? = if (brands == null) null else withContext(Dispatchers.IO) {
        runInterruptible {
            val network = Network(WebSettings.getDefaultUserAgent(context))
            val sources = object : IconSources {
                override fun fetch(url: String) = network.bodyOrNull(url)
            }
            brands.find(listOf(name), sources)?.first
        }
    }

    /**
     * Signals from inline scripts and up to [SCRIPT_BUDGET_BYTES] of the page's script files, fetched
     * [PARALLEL_FETCHES] at a time. Each fetch reserves its most from the budget before it starts and
     * gives back what it didn't use, so the fetches together never pass it.
     */
    private suspend fun scanScripts(network: Network, visit: RenderedVisit?): Map<String, Boolean> = coroutineScope {
        if (visit == null) return@coroutineScope emptyMap()
        val found = Collections.synchronizedSet(ScriptSignals.scan(visit.inlineScripts).toMutableSet())
        val budget = AtomicInteger(SCRIPT_BUDGET_BYTES)
        val slots = Semaphore(PARALLEL_FETCHES)
        visit.scriptUrls.map { scriptUrl ->
            async(Dispatchers.IO) {
                slots.withPermit {
                    if (found.size == ScriptSignals.PATTERNS.size) return@withPermit
                    val reserved = reserve(budget, Network.MAX_BYTES)
                    if (reserved <= 0) return@withPermit
                    val body = runInterruptible { network.bodyOrNull(scriptUrl, maxBytes = reserved) }
                    budget.addAndGet(reserved - (body?.size ?: 0))
                    body?.let { found += ScriptSignals.scan(it.decodeToString()) }
                }
            }
        }.awaitAll()
        ScriptSignals.PATTERNS.keys.associateWith { it in found }
    }

    /** Takes up to [most] bytes from [budget]; returns how many it took. */
    private fun reserve(budget: AtomicInteger, most: Int): Int {
        while (true) {
            val left = budget.get()
            val take = minOf(left, most)
            if (take <= 0 || budget.compareAndSet(left, left - take)) return take
        }
    }

    private suspend fun fetchManifest(network: Network, manifestUrl: String): JsonObject? = withContext(Dispatchers.IO) {
        runInterruptible {
            network.bodyOrNull(manifestUrl, MANIFEST_MAX_BYTES)?.let { bytes ->
                runCatching { Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject }.getOrNull()
            }
        }
    }

    companion object {
        private const val TAG = "SiteDiscovery"

        /** What an unconfirmed certificate of [host] says: the app asks about a private host's (docs/TEMPLATE_SPEC.md T6.25). */
        internal fun unconfirmedAt(host: String): Int =
            if (PublicAddress.isPrivateHost(host)) R.string.search_certificate_private else R.string.search_certificate

        private const val DESKTOP_TIMEOUT_MS = 12_000L
        private const val SECONDARY_TIMEOUT_MS = 4_000L
        private const val HTTP_ERROR = 400
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_SERVER_ERROR = 500
        private const val MANIFEST_MAX_BYTES = 512 * 1024
        /** Scripts get their own 20 MB budget: large web apps keep their API calls in big bundles. */
        private const val SCRIPT_BUDGET_BYTES = 20 * 1024 * 1024

        /** Script files fetched at once: enough to overlap round trips without crowding a slow link. */
        private const val PARALLEL_FETCHES = 4

        /** "example.com" -> "https://example.com"; http is upgraded; null if it isn't a web address. */
        fun normalizeUrl(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return null
            val withScheme = when {
                trimmed.startsWith("https://", ignoreCase = true) -> "https://" + trimmed.substring(8)
                trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
                "://" in trimmed -> return null
                else -> "https://$trimmed"
            }
            val host = runCatching { java.net.URI(withScheme).host }.getOrNull() ?: return null
            return withScheme.takeIf { '.' in host }
        }
    }
}

/** Bundled discovery data, loaded once: the Public Suffix List. */
class DiscoveryData private constructor(val psl: PublicSuffixList) {
    companion object {
        @Volatile
        private var instance: DiscoveryData? = null

        fun get(context: Context): DiscoveryData = instance ?: synchronized(this) {
            instance ?: run {
                val assets = context.applicationContext.assets
                val psl = assets.open("discovery/public_suffix_list.dat").bufferedReader().use { PublicSuffixList(it.readText()) }
                DiscoveryData(psl).also { instance = it }
            }
        }
    }
}
