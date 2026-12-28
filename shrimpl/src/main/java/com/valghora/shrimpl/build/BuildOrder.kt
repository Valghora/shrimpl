package com.valghora.shrimpl.build

import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BackendRef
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
 * for each Try again (docs/SHRIMPL_SPEC.md R2.4): a run can wait on screen while a setting changes in the app
 * (R11.9), and building the settings it had as the run started would put those back over the newer ones.
 */
class BuildOrder private constructor(
    val appId: String,
    val name: String,
    /** The app's record as the run starts; null for a new app. */
    val listed: WebAppRecord?,
    /** What builds it, which for a change to an installed app isn't its record's (R2.3). */
    val backend: BackendRef,
    private val request: (WebAppRecord?) -> BuildRequest,
) {
    /** What to build, given the app's [record] now; null for a new app. */
    fun from(record: WebAppRecord?): BuildRequest = request(record)

    companion object {
        /** Makes a new app with [backend]. */
        fun create(request: BuildRequest, backend: BackendRef = BackendRef.APK_BUILDER) = BuildOrder(request.profile.appId, request.profile.name, null, backend) { request }

        /** Builds [record]'s app again with [backend], as [change] makes of its record, or with its saved settings. */
        fun again(record: WebAppRecord, backend: BackendRef = record.backend, change: (WebAppRecord) -> BuildRequest = { it.request() }) =
            BuildOrder(record.appId, record.profile.name, record, backend) { change(requireNotNull(it) { "an app to build again has a record" }) }

        /**
         * Builds [app] of a run that Shrimpl's end interrupted (R11.13), whose new images are [images]: what was being
         * built then, with the live settings the app has changed since. Null when an app from the list has left it.
         */
        fun resume(app: SavedApp, images: Map<String, ByteArray>, listed: WebAppRecord?): BuildOrder? {
            if (!app.listed) return app.build?.let { create(BuildRequest(it.profile, it.icons, images, existing = null, siteColors = it.siteColors), it.backend) }
            if (listed == null) return null
            val build = app.build ?: return again(listed)
            return again(listed, build.backend) { now ->
                val changed = build.before?.let { LiveChanges.between(it.profile, now.profile).applyTo(build.profile) }
                BuildRequest(changed ?: build.profile, build.icons, images, existing = now)
            }
        }
    }
}

/** This app built again with its saved settings and icon, and what a restore left for its next build (R11.12). */
fun WebAppRecord.request() = BuildRequest(wanted, iconOptions, newImages = emptyMap(), existing = this)
