package com.valghora.shrimpl.webapp

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.util.Log
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewCompat
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.UrlClass
import com.valghora.shrimpl.core.profile.notificationChannelId
import org.json.JSONException
import org.json.JSONObject

/**
 * Web Notification API bridge (docs/TEMPLATE_SPEC.md T7): a document-start polyfill (T7.3) posts to a
 * `WebMessageListener` limited to the internal origins (T7.2), which shows a system notification (T7.4).
 */
class NotificationBridge(private val session: SiteSession, private val controller: DesktopSessionController) {

    private val channel: String by lazy {
        session.channel(session.profile.notificationChannelId, session.profile.name, NotificationManager.IMPORTANCE_HIGH)
    }

    private val listener = WebViewCompat.WebMessageListener { _, message, sourceOrigin, _, _ ->
        if (controller.classify(sourceOrigin.toString()) == UrlClass.INTERNAL) {
            message.data?.let(::onMessage)
        }
    }

    /** Installs the listener and polyfill before the first load, if the WebView supports both (T7.1); else logs once. */
    fun install(webView: WebView) {
        if (installBridge(session, webView, "AndroidNotify", POLYFILL, listener)) {
            channel // made before the first notification, so that its settings are there from the start
            return
        }
        if (!unsupportedLogged) {
            unsupportedLogged = true
            Log.w(session.profile.appId, "Notification bridge disabled: WebView lacks WEB_MESSAGE_LISTENER or DOCUMENT_START_SCRIPT")
        }
    }

    private fun onMessage(data: String) {
        val json = try {
            JSONObject(data)
        } catch (_: JSONException) {
            return
        }
        post(json.optString("title").take(200), json.optString("body").take(1000), json.optString("tag"))
    }

    /** Posts on the channel named after the site; the ID comes from [tag], else a counter (T7.4). */
    private fun post(title: String, body: String, tag: String) {
        if (ContextCompat.checkSelfPermission(session.context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ||
            !session.host.mayUse(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            return
        }
        val open = PendingIntent.getActivity(
            session.context,
            0,
            session.host.windowIntent(another = false),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = session.notification(channel)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
        session.post(if (tag.isNotEmpty()) tag.hashCode() else session.nextNotificationId(), notification)
    }

    private companion object {
        var unsupportedLogged = false

        /** Idempotent Notification API polyfill injected at document start on ALLOWED_ORIGIN_RULES. */
        const val POLYFILL = """
(function () {
  if (window.__androidNotifyInstalled) return;
  window.__androidNotifyInstalled = true;

  function post(title, options) {
    AndroidNotify.postMessage(JSON.stringify({
      title: String(title || ""),
      body: String(options?.body || ""),
      tag: String(options?.tag || "")
    }));
  }

  class AndroidNotification extends EventTarget {
    static permission = "granted";

    static requestPermission(cb) {
      if (typeof cb === "function") cb("granted");
      return Promise.resolve("granted");
    }

    constructor(title, options) {
      super();
      this.title = String(title || "");
      this.body = String(options?.body || "");
      this.tag = String(options?.tag || "");
      post(title, options);
    }

    close() {}
  }

  window.Notification = AndroidNotification;

  if (window.ServiceWorkerRegistration && "showNotification" in ServiceWorkerRegistration.prototype) {
    ServiceWorkerRegistration.prototype.showNotification = function (title, options) {
      post(title, options);
      return Promise.resolve();
    };
  }

  if (navigator.permissions && navigator.permissions.query) {
    const originalQuery = navigator.permissions.query.bind(navigator.permissions);
    navigator.permissions.query = function (descriptor) {
      if (descriptor && descriptor.name === "notifications") {
        return Promise.resolve({ state: "granted" });
      }
      return originalQuery(descriptor);
    };
  }
})();
"""
    }
}
