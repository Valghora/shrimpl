package com.valghora.shrimpl.runtime

import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.valghora.shrimpl.core.profile.allowedOriginRules

/**
 * Adds a page bridge to [webView] before its first load: [listener] under the page global [name] and
 * [script] at document start, both only for the origins of [session]'s site. False when WebView lacks either
 * feature; then neither is added.
 */
internal fun installBridge(session: SiteSession, webView: WebView, name: String, script: String, listener: WebViewCompat.WebMessageListener): Boolean {
    // Invariant: one nested isFeatureSupported check per androidx.webkit call (T1.3).
    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addWebMessageListener(webView, name, session.profile.allowedOriginRules, listener)
            WebViewCompat.addDocumentStartJavaScript(webView, script, session.profile.allowedOriginRules)
            return true
        }
    }
    return false
}

/** Hands [text] to the page whose bridge message this replies to; main thread only, as WebView requires. */
internal fun JavaScriptReplyProxy.postToPage(text: String) {
    // Invariant: one nested isFeatureSupported check per androidx.webkit call (T1.3).
    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
        postMessage(text)
    }
}

/** A page script function, `encode(bytes)`: a Uint8Array as Base64, for scripts that send files to a bridge. */
internal const val JS_ENCODE = """
  function encode(bytes) {
    var s = '';
    for (var i = 0; i < bytes.length; i += 32768) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 32768));
    return btoa(s);
  }
"""
