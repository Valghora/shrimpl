package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.ServiceWorkerController
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.valghora.shrimpl.core.PageTimers
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.runtime.AddressPermissions
import com.valghora.shrimpl.runtime.AskedPermissions
import com.valghora.shrimpl.runtime.BlockLists
import com.valghora.shrimpl.runtime.SharedBySites
import com.valghora.shrimpl.runtime.SiteSession
import com.valghora.shrimpl.runtime.sitePrefs
import com.valghora.shrimpl.runtime.SiteHost
import com.valghora.shrimpl.runtime.SiteStorage
import java.io.File

/**
 * This app as the host of its one site (docs/TEMPLATE_SPEC.md T1.4): the app's storage, permissions, notifications and
 * settings page are the site's, under the names every earlier version of the app gave them.
 */
class InstalledApp(private val context: Context, appId: String, private val builder: BuilderIdentity?) : SiteHost {
    override val key: String? = null

    /** Read once, as an update ends the process: [mayUse] needs it at once. */
    override val build: Long by lazy { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }

    override val storage: SiteStorage = AppStorage

    private val lists = CopiedLists(context)

    override val shared = SharedBySites(BlockLists(lists.folder), pageTimers, AskedPermissions(context.sitePrefs(appId)))

    private val permissions = AddressPermissions(context.sitePrefs(appId)) { build }

    /** The process starts, with the site at [host]. One that the app didn't have before is asked for again (T6.5). */
    fun startsAt(host: String) = permissions.startsAt(host) { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    override fun settingsLink(session: SiteSession) = AppOptionsSender(session, builder, lists)

    override fun windowIntent(another: Boolean): Intent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // T4.5: another window in its own task; the manifest's launch mode allows several.
        return if (another) intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK) else intent.setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    }

    override fun permissionSettings() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    override fun mayUse(permission: String): Boolean = !isRefused(permission)

    override fun asksFirst(permission: String): Boolean = permissions.asks(permission)

    override fun allow(permissions: List<String>) = this.permissions.allow(permissions)

    override fun isRefused(permission: String): Boolean = permissions.isRefused(permission)

    override fun refuse(permissions: List<String>) = this.permissions.refuse(permissions)

    override val opensLocalNetwork = true

    override fun share(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}$FILE_PROVIDER_SUFFIX", file)

    override fun sign(notification: NotificationCompat.Builder) {
        notification.setSmallIcon(R.drawable.ic_stat_notify)
    }

    /** The storage WebView gives an app that asks for no other. */
    private object AppStorage : SiteStorage {
        override val cookies: CookieManager get() = CookieManager.getInstance()
        override val serviceWorkers: ServiceWorkerController get() = ServiceWorkerController.getInstance()
        override fun claim(webView: WebView) = Unit
    }

    private companion object {
        /** One for the process, whose timers they are. */
        val pageTimers = PageTimers(WebView::pauseTimers, WebView::resumeTimers)

        /**
         * The FileProvider's authority after the package name. Invariant: it matches the manifest's
         * `applicationId` + ".files", which Shrimpl's patcher renames with the package (R8.2).
         */
        const val FILE_PROVIDER_SUFFIX = ".files"
    }
}
