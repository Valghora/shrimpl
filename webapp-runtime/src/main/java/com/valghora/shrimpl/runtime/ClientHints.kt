package com.valghora.shrimpl.runtime

import android.webkit.WebSettings
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.valghora.shrimpl.core.DesktopSessionController

/**
 * What a WebView tells sites about itself beside its user agent (User-Agent Client Hints, docs/TEMPLATE_SPEC.md T6.1), so that both say the same
 * as [DesktopSessionController.chromeUserAgent] does: sites that compare them refuse a browser whose two answers differ.
 */
object ClientHints {
    /** What WebView says by itself, the same for each of the process. Read before the first is changed, as a changed one no longer tells. */
    private var own: UserAgentMetadata? = null

    /**
     * Makes the hints of [settings] those of Chrome on Windows for [desktop], else those of Chrome on this device, which without this would name
     * WebView and leave out all that a site has to ask for. False where WebView can't change them. On the main thread.
     */
    fun apply(settings: WebSettings, desktop: Boolean): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return false
        val own = own ?: WebSettingsCompat.getUserAgentMetadata(settings).also { own = it }
        val hints = UserAgentMetadata.Builder(own)
        // WebView refuses an empty list.
        if (own.brandVersionList.isNotEmpty()) hints.setBrandVersionList(own.brandVersionList.map(::asChrome))
        if (desktop) {
            hints.setPlatform("Windows").setPlatformVersion("10.0.0").setArchitecture("x86").setBitness(64).setWow64(false).setMobile(false).setModel("")
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA_FORM_FACTORS)) {
                hints.setFormFactors(listOf(UserAgentMetadata.FORM_FACTOR_DESKTOP))
            }
        }
        WebSettingsCompat.setUserAgentMetadata(settings, hints.build())
        return true
    }

    private fun asChrome(entry: UserAgentMetadata.BrandVersion) =
        if (entry.brand == "Android WebView") UserAgentMetadata.BrandVersion.Builder(entry).setBrand("Google Chrome").build() else entry
}
