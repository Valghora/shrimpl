package com.valghora.shrimpl.build

import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.WebAppRecord

/**
 * One app of a build run. What to build is made from the app's record [from] the store when its turn comes, and again
 * for each Try again (docs/SHRIMPL_SPEC.md R2.4): a run can wait on screen while the app is rebuilt from its own
 * Settings (R11.11), and building the settings it had as the run started would put those back over the newer ones.
 */
class BuildOrder private constructor(
    val name: String,
    /** The app's record as the run starts; null for a new app. */
    val listed: WebAppRecord?,
    private val request: (WebAppRecord?) -> BuildRequest,
) {
    /** What to build, given the app's [record] now; null for a new app. */
    fun from(record: WebAppRecord?): BuildRequest = request(record)

    companion object {
        /** Makes a new app. */
        fun create(request: BuildRequest) = BuildOrder(request.profile.name, null) { request }

        /** Builds [record]'s app again, as [change] makes of its record, or with its saved settings. */
        fun again(record: WebAppRecord, change: (WebAppRecord) -> BuildRequest = { it.request() }) =
            BuildOrder(record.profile.name, record) { change(requireNotNull(it) { "an app to build again has a record" }) }
    }
}

/** This app built again with [profile] and its saved icon. */
fun WebAppRecord.request(profile: Profile = this.profile) = BuildRequest(profile, iconOptions, newImages = emptyMap(), existing = this)
