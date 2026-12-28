package com.valghora.shrimpl.runtime

import android.webkit.CookieManager
import android.webkit.ServiceWorkerController
import android.webkit.WebView
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** Where a site keeps its cookies, storage, databases, service workers and caches (docs/TEMPLATE_SPEC.md T1.4). */
interface SiteStorage {
    val cookies: CookieManager

    val serviceWorkers: ServiceWorkerController

    /** Has [webView] keep its data here. Invariant: right after it is made, as WebView refuses once it was used (T1.4). */
    fun claim(webView: WebView)
}

/**
 * A WebView profile of the site's own, called [name], for an app that shows several (T1.4). A WebView that can't
 * keep them apart opens none: every use throws then, so the app checks [supported] first.
 */
class ProfileStorage(private val name: String) : SiteStorage {
    private val profile: Profile by lazy {
        // Invariant: one nested isFeatureSupported check per androidx.webkit call (T1.3).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) ProfileStore.getInstance().getOrCreateProfile(name) else unsupported()
    }

    override val cookies: CookieManager
        get() = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) profile.cookieManager else unsupported()

    override val serviceWorkers: ServiceWorkerController
        get() = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) profile.serviceWorkerController else unsupported()

    // By the profile's own name, so that it is there by then: WebView takes only one that is.
    override fun claim(webView: WebView) =
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) WebViewCompat.setProfile(webView, profile.name) else unsupported()

    private fun unsupported(): Nothing = error("This WebView can't keep the data of sites apart")

    companion object {
        /** Whether this device's WebView can keep the data of sites apart. */
        val supported: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

        /** The names of the profiles there are, but the one every WebView starts with. On the main thread, as WebView asks. */
        fun names(): List<String> =
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) ProfileStore.getInstance().allProfileNames - Profile.DEFAULT_PROFILE_NAME else emptyList()

        /** Deletes the profile [name] with everything in it; false while this process has it open, true also when there is none. */
        fun remove(name: String): Boolean {
            // A WebView without profiles never made one.
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return true
            return try {
                ProfileStore.getInstance().deleteProfile(name)
                true
            } catch (_: IllegalStateException) {
                false
            }
        }
    }
}
