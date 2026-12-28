package com.valghora.shrimpl.sites

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import com.valghora.shrimpl.backend.SiteWindowBackend
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.WebAppStore
import com.valghora.shrimpl.icons.RecordIcon
import com.valghora.shrimpl.runtime.ProfileStorage
import com.valghora.shrimpl.runtime.SettingsLink
import com.valghora.shrimpl.runtime.SharedBySites
import com.valghora.shrimpl.runtime.SiteHost
import com.valghora.shrimpl.runtime.SiteSession
import com.valghora.shrimpl.runtime.sitePrefs
import com.valghora.shrimpl.store.Store
import java.io.File

/**
 * Shrimpl as the host of the site at [address], one of several (docs/TEMPLATE_SPEC.md T1.4, docs/SHRIMPL_SPEC.md R16.5): a
 * WebView profile, files, notifications and permissions of its own, all under its key.
 */
class WindowHost(private val context: Context, private val address: SiteAddress, @Volatile private var record: WebAppRecord, override val shared: SharedBySites) : SiteHost {
    override val key: String get() = address.key

    /** Each save of the record is like a new build: what the user chose in a window before it is in the record, or was replaced. */
    override val build: Long get() = record.updatedAt

    override val storage = ProfileStorage(address.key)

    /**
     * What the user allowed this site, each with the host it was for: once the app has another address, that site is asked for
     * anew. Android's own answers count for all sites.
     */
    private val allowed: SharedPreferences = context.sitePrefs(address.key)

    /** The site's icon as last saved. */
    @Volatile
    var icon = iconOf(record)
        private set

    /** The site's settings as a window can have them. */
    val profile: Profile get() = record.profile.inWindow(Store.sitePermissions)

    /** Takes what is saved now. */
    fun take(newer: WebAppRecord) {
        if (!icon.isOf(newer)) icon = iconOf(newer)
        record = newer
    }

    private fun iconOf(record: WebAppRecord) = RecordIcon(record) { WebAppStore.readImage(context, record.appId, it) }

    override fun settingsLink(session: SiteSession): SettingsLink = RecordLink(context, address, this)

    override fun windowIntent(another: Boolean): Intent = address.intent(context, another)

    override fun permissionSettings() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    /** R16.7: Android would open the network to every site at once. */
    override val opensLocalNetwork = false

    override fun mayUse(permission: String): Boolean = when (permission) {
        Manifest.permission.POST_NOTIFICATIONS -> true
        // R12.8: Google Play's build declares these, as it can't install an app with permissions of its own.
        Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_COARSE_LOCATION -> Store.sitePermissions
        else -> false
    }

    private val startHost get() = record.profile.startUrl.toUri().host

    // R16.5
    override fun asksFirst(permission: String): Boolean = allowed.getString(ALLOWED + permission, null).let { it == null || it != startHost }

    override fun allow(permissions: List<String>) = allowed.edit { permissions.forEach { putString(ALLOWED + it, startHost) } }

    override fun refuse(permissions: List<String>) {
        allowed.edit { permissions.forEach { remove(ALLOWED + it) } }
        RecordLink.refuse(context, address, permissions)
    }

    override fun share(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}$FILE_PROVIDER_SUFFIX", file)

    override fun sign(notification: NotificationCompat.Builder) {
        val drawn = icon
        notification
            .setSmallIcon(IconCompat.createWithBitmap(drawn.notification()))
            // Android puts Shrimpl's own name and icon first, so these say which site it is.
            .setLargeIcon(drawn.round(context.resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_width)))
            .setSubText(record.profile.name)
    }

    private companion object {
        const val ALLOWED = "allowed_for_"

        /** Invariant: as in the manifest, after the application ID. */
        const val FILE_PROVIDER_SUFFIX = ".files"
    }
}

/**
 * This profile without what a site window can't have ([SiteWindowBackend.supports], docs/SHRIMPL_SPEC.md R16.5), with this Shrimpl's
 * [permissions]. The record keeps it all, for an app that is installed later.
 */
fun Profile.inWindow(permissions: Boolean): Profile {
    fun has(option: AppOption) = SiteWindowBackend.supports(option, permissions)
    return copy(
        stayConnected = stayConnected && has(AppOption.STAY_CONNECTED),
        allowCamera = allowCamera && has(AppOption.CAMERA),
        allowMicrophone = allowMicrophone && has(AppOption.MICROPHONE),
        allowLocation = allowLocation && has(AppOption.LOCATION),
    )
}
