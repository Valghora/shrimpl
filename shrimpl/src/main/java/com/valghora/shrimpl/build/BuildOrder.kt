package com.valghora.shrimpl.build

import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppRecord

/**
 * What to build: settings, icon options, images that are new or changed (by file name), and the
 * existing record; for a new app, the [siteColors] discovery found (R3.3), which the record keeps.
 */
class BuildRequest(
    val profile: Profile,
    val icons: IconOptions,
    val newImages: Map<String, ByteArray>,
    val existing: WebAppRecord?,
    val siteColors: SiteColors? = null,
)

/**
 * One app of a build run. What to build is made from the app's record [from] the store when its turn comes, and again
 * for each Try again (docs/SHRIMPL_SPEC.md R2.4): a run can wait on screen while the app is rebuilt from its own
 * Settings (R11.11), and building the settings it had as the run started would put those back over the newer ones.
 */
class BuildOrder private constructor(
    val appId: String,
    val name: String,
    /** The app's record as the run starts; null for a new app. */
    val listed: WebAppRecord?,
    /** It builds the changes that wait in the app (R11.12), which a run written down (R11.13) has to know. */
    val withWaiting: Boolean = false,
    private val request: (WebAppRecord?) -> BuildRequest,
) {
    /** What to build, given the app's [record] now; null for a new app. */
    fun from(record: WebAppRecord?): BuildRequest = request(record)

    companion object {
        /** Makes a new app. */
        fun create(request: BuildRequest) = BuildOrder(request.profile.appId, request.profile.name, null) { request }

        /** Builds [record]'s app again, as [change] makes of its record, or with its saved settings. */
        fun again(record: WebAppRecord, change: (WebAppRecord) -> BuildRequest = { it.request() }) = again(record, withWaiting = false, change)

        /** Builds [record]'s app again with the changes that wait in it (R11.12). */
        fun withWaiting(record: WebAppRecord) = again(record, withWaiting = true) { it.request(it.wanted) }

        /**
         * Builds [app] of a run that Shrimpl's end interrupted (R11.13), whose new images are [images]: what was being
         * built then, with the live settings the app has changed since. Null when an app from the list has left it.
         */
        fun resume(app: SavedApp, images: Map<String, ByteArray>, listed: WebAppRecord?): BuildOrder? {
            if (!app.listed) return app.build?.let { create(BuildRequest(it.profile, it.icons, images, existing = null, siteColors = it.siteColors)) }
            if (listed == null) return null
            val build = app.build ?: return if (app.withWaiting) withWaiting(listed) else again(listed)
            return again(listed) { now ->
                val changed = build.before?.let { LiveChanges.between(it.profile, now.profile).applyTo(build.profile) }
                BuildRequest(changed ?: build.profile, build.icons, images, existing = now)
            }
        }

        private fun again(record: WebAppRecord, withWaiting: Boolean, change: (WebAppRecord) -> BuildRequest) =
            BuildOrder(record.appId, record.profile.name, record, withWaiting) { change(requireNotNull(it) { "an app to build again has a record" }) }
    }
}

/** This app built again with [profile] and its saved icon. */
fun WebAppRecord.request(profile: Profile = this.profile) = BuildRequest(profile, iconOptions, newImages = emptyMap(), existing = this)
