package com.valghora.shrimpl.webapp

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.webkit.WebView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.webkit.WebViewCompat
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.UrlClass
import com.valghora.shrimpl.core.download.PageDownloads
import com.valghora.shrimpl.core.download.PageFileSink
import com.valghora.shrimpl.core.download.TransferEvent
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * Saves the files a page makes itself, `blob:` and `data:` downloads (docs/TEMPLATE_SPEC.md T6.15): a
 * document-start script remembers the name each download link gives and, when WebView reports the
 * download, reads the file and posts it in chunks to a `WebMessageListener` limited to the internal
 * origins. The file goes to Downloads through MediaStore, which needs no storage permission. While the
 * window is [inSight], one of its messages (T3.5) says what came of it, which [tell] shows; else a notification does,
 * or without the permission for one, a message once the window is back, until when [tell] keeps it.
 */
class PageDownloadBridge(
    context: Context,
    private val controller: DesktopSessionController,
    private val inSight: () -> Boolean,
    private val tell: (AppMessage) -> Unit,
) {

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    /** Writes run here, in the order the page posts them, off the main thread. */
    private val io = Executors.newSingleThreadExecutor()

    private val downloads = PageDownloads(::openSink)

    private val listener = WebViewCompat.WebMessageListener { view, message, sourceOrigin, _, _ ->
        if (controller.classify(sourceOrigin.toString()) == UrlClass.INTERNAL) {
            message.data?.let { data -> io.execute { downloads.handle(data, view).forEach(::report) } }
        }
    }

    /**
     * Adds the listener and script to [webView] before its first load, if WebView supports both (T6.15);
     * without them, a page-made download only says it is unsupported.
     */
    fun install(webView: WebView) {
        installBridge(webView, BRIDGE, SCRIPT, listener)
    }

    /** The page [webView] showed is gone: what it was still sending couldn't be saved. */
    fun pageGone(webView: WebView) = io.execute { downloads.pageGone(webView).forEach(::report) }

    /**
     * Asks the page in [webView] to send the file at [url]; [onResult] gets false when the page can't
     * (the script isn't there: another origin, or a WebView without the features).
     */
    fun save(webView: WebView, url: String, onResult: (Boolean) -> Unit) {
        webView.evaluateJavascript("window.$SAVE ? window.$SAVE(${JSONObject.quote(url)}) : false") { result ->
            onResult(result == "true")
        }
    }

    /** A pending MediaStore entry in Downloads; it appears to other apps only once finished. */
    private inner class DownloadSink(val uri: Uri, private val stream: OutputStream) : PageFileSink {
        override fun write(bytes: ByteArray) = stream.write(bytes)

        override fun finish() {
            stream.close()
            try {
                appContext.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (e: RuntimeException) {
                // The media store's own failure is a failed save, not a crash of the app.
                throw IOException(e)
            }
        }

        override fun abandon() {
            try {
                stream.close()
            } catch (_: IOException) {
                // The entry is deleted next either way, so a failed close leaves nothing behind.
            }
            discard(uri)
        }
    }

    private fun discard(uri: Uri) {
        try {
            appContext.contentResolver.delete(uri, null, null)
        } catch (e: RuntimeException) {
            Log.w(WebApp.profile.appId, "An unfinished download stays: ${e.message}")
        }
    }

    /** Null when the media store can't take the file. */
    private fun openSink(name: String, mimeType: String): DownloadSink? {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = appContext.contentResolver
        var uri: Uri? = null
        try {
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.let { return DownloadSink(uri, it) }
        } catch (e: IOException) {
            Log.w(WebApp.profile.appId, "A download can't be written: ${e.message}")
        } catch (e: RuntimeException) {
            Log.w(WebApp.profile.appId, "The media store takes no download: ${e.message}")
        }
        uri?.let(::discard)
        return null
    }

    private fun report(event: TransferEvent<DownloadSink>) {
        when (event) {
            is TransferEvent.Started -> main.post { onStarted(event.id, event.name) }
            is TransferEvent.Saved -> main.post { onSaved(event.id, event.name, event.sink.uri) }
            is TransferEvent.Failed -> main.post { onFailed(event.id, event.name) }
        }
    }

    /** For each transfer, what says that its file is on its way once that takes [STARTED_AFTER_MS]. */
    private val starting = mutableMapOf<Int, Runnable>()

    private fun onStarted(id: Int, name: String) {
        arrived(id)
        val say = Runnable {
            starting.remove(id)
            if (inSight()) tell(AppMessage(appContext.getString(R.string.download_started, name), MessageTone.INFO))
        }
        starting[id] = say
        main.postDelayed(say, STARTED_AFTER_MS)
    }

    /** Nothing says any more that the file of transfer [id] is on its way. */
    private fun arrived(id: Int) {
        starting.remove(id)?.let(main::removeCallbacks)
    }

    private fun onSaved(id: Int, name: String, uri: Uri) {
        arrived(id)
        val open = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, appContext.contentResolver.getType(uri))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val saved = AppMessage(appContext.getString(R.string.download_saved, name), MessageTone.SUCCESS, R.string.action_open) { open(open) }
        if (inSight() || !post(id, name, R.string.notification_saved, android.R.drawable.stat_sys_download_done, open)) tell(saved)
    }

    private fun onFailed(id: Int, name: String) {
        arrived(id)
        val failed = AppMessage(appContext.getString(R.string.download_failed, name), MessageTone.ERROR)
        val app = Intent(appContext, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (inSight() || !post(id, name, R.string.notification_not_saved, android.R.drawable.stat_notify_error, app)) tell(failed)
    }

    /** Starts [file], which opens the file saved, in an app that can. */
    private fun open(file: Intent) = try {
        appContext.startActivity(file)
    } catch (e: ActivityNotFoundException) {
        Log.w(WebApp.profile.appId, "No app opens this file: ${e.message}")
        tell(AppMessage(appContext.getString(R.string.file_no_app), MessageTone.ERROR))
    }

    /**
     * Posts a notification titled [name], as the download manager's are, saying [text], which opens [open] when
     * selected. Each transfer, by its [id], has its own: a page can give two files the same name. False without the
     * permission.
     */
    private fun post(id: Int, name: String, @StringRes text: Int, @DrawableRes icon: Int, open: Intent): Boolean {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = appContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, appContext.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW),
        )
        val contentIntent = PendingIntent.getActivity(appContext, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(appContext, CHANNEL)
            .setSmallIcon(icon)
            .setColor(WebApp.profile.iconBackground.toColorInt())
            .setContentTitle(name)
            .setContentText(appContext.getString(text))
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        NotificationManagerCompat.from(appContext).notify(id, notification)
        return true
    }

    private companion object {
        const val BRIDGE = "AndroidDownload"
        const val SAVE = "__shrimplSaveDownload"
        const val CHANNEL = "downloads"

        /** Most files take less; a message that they are on their way would only flash by. */
        const val STARTED_AFTER_MS = 500L

        /**
         * Remembers each download link's name and, for a `blob:` link, takes hold of the file at once:
         * sites often revoke the link right after the click, before WebView reports the download.
         * Files go out in 512 KiB chunks so a large one never sits whole in one message.
         */
        const val SCRIPT = """
(function () {
  if (window.__shrimplSaveDownload) return;
  var pending = new Map();
  function remember(a) {
    try {
      if (!a || !a.href || !a.hasAttribute('download')) return;
      var href = a.href;
      var entry = { name: a.getAttribute('download') || '' };
      if (href.startsWith('blob:') || href.startsWith('data:')) {
        entry.file = fetch(href).then(function (r) { return r.blob(); });
        entry.file.catch(function () {});
      }
      pending.set(href, entry);
      setTimeout(function () { if (pending.get(href) === entry) pending.delete(href); }, 120000);
    } catch (e) {}
  }
  var click = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () { remember(this); return click.apply(this, arguments); };
  document.addEventListener('click', function (e) {
    var path = e.composedPath ? e.composedPath() : [];
    for (var i = 0; i < path.length; i++) {
      if (path[i] instanceof HTMLAnchorElement) { remember(path[i]); return; }
    }
  }, true);
  // Not from 0: the app tells the transfers of all pages apart by their numbers.
  var next = crypto.getRandomValues(new Uint32Array(1))[0] >>> 2;
  var CHUNK = 524288;
  function post(message) { AndroidDownload.postMessage(JSON.stringify(message)); }
""" + JS_ENCODE + """  window.__shrimplSaveDownload = function (href) {
    var id = ++next;
    var entry = pending.get(href) || { name: '' };
    pending.delete(href);
    var file = entry.file || fetch(href).then(function (r) { return r.blob(); });
    file.then(async function (blob) {
      post({ t: 'start', id: id, name: entry.name, type: blob.type || '' });
      for (var offset = 0; offset < blob.size; offset += CHUNK) {
        var bytes = new Uint8Array(await blob.slice(offset, offset + CHUNK).arrayBuffer());
        post({ t: 'chunk', id: id, data: encode(bytes) });
      }
      post({ t: 'end', id: id });
    }).catch(function () { post({ t: 'error', id: id, name: entry.name }); });
    return true;
  };
})();
"""
    }
}
