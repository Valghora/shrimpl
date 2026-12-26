package com.valghora.shrimpl.core.backend

import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileCodec
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppRecord
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * A [BackendWork] as Shrimpl writes it down (docs/SHRIMPL_SPEC.md R11.13), so that nothing is lost when its process
 * ends during a build: a new app has no record until it is installed (R11.3), and Android can finish an install
 * without Shrimpl. [alone] and [fixing] are how its end shows (R2.4, R11.7).
 */
@Serializable
data class SavedWork(
    val id: String,
    val startedAt: Long,
    val alone: Boolean,
    val fixing: Boolean,
    val apps: List<SavedApp>,
    /** Its end was shown, and it is kept only for an install that was cancelled and can still finish. */
    val over: Boolean = false,
) {
    /** The work with [change] made to [appId]'s app. */
    fun with(appId: String, change: (SavedApp) -> SavedApp) = copy(apps = apps.map { if (it.appId == appId) change(it) else it })

    companion object {
        private val json = Json {
            encodeDefaults = true
            explicitNulls = false
            ignoreUnknownKeys = true
        }

        fun encode(work: SavedWork): String = json.encodeToString(serializer(), work)

        /** Reads [text], also as an earlier version wrote it, whose profiles are upgraded as a record's are. */
        fun decode(text: String): SavedWork = try {
            json.decodeFromJsonElement(serializer(), upgraded(json.parseToJsonElement(text)))
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Invalid saved work: ${e.message}", e)
        }

        private fun upgraded(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> JsonObject(element.mapValues { (key, value) -> if (key == "profile") ProfileCodec.upgrade(value) else upgraded(value) })
            is JsonArray -> JsonArray(element.map(::upgraded))
            else -> element
        }
    }
}

/** An app of a [SavedWork] and what is known of it. */
@Serializable
data class SavedApp(
    val appId: String,
    val name: String,
    val packageName: String,
    /** It was in Shrimpl's list as the work began; false for a new app. */
    val listed: Boolean,
    /** It is built with the changes that wait in it (R11.12). */
    val withWaiting: Boolean = false,
    /** Fix still has to uninstall it (R11.7). */
    val removeFirst: Boolean = false,
    /** Fix has uninstalled it, and it isn't back. */
    val uninstalled: Boolean = false,
    val progress: Progress = Progress.WAITING,
    /** For [Progress.FAILED]: why, as [AppResult.Failed] says. */
    val why: String? = null,
    val otherKey: Boolean = false,
    /** What is built, from its turn until the device confirmed how it ended. */
    val build: SavedBuild? = null,
) {
    @Serializable
    enum class Progress { WAITING, BUILDING, DONE, CANCELLED, FAILED }
}

/** The build of a [SavedApp]: all its record needs once it is installed. The new images are files beside it. */
@Serializable
data class SavedBuild(
    val backend: BackendRef,
    val profile: Profile,
    val icons: IconOptions,
    val siteColors: SiteColors? = null,
    /** The app's record as the build began; null for a new app. */
    val before: WebAppRecord? = null,
    val buildNumber: Int,
    val templateVersion: Int,
    /** Empty until the key is there: making it can take seconds, and nothing is installed before. */
    val signerFingerprint: String = "",
) {
    /**
     * Whether the installed copy, with version code [version] and signed by [signer], is this build. The name and
     * the certificate aren't enough: before an update they match already.
     */
    fun isInstalled(version: Long, signer: String) = signer.isNotEmpty() && version == buildNumber.toLong() && signer == signerFingerprint

    /** Whether [listed], the app's record now, is from before this build, so it still has to be told of it. */
    fun isNews(listed: WebAppRecord?) = listed == null || listed.buildNumber < buildNumber

    /** The app's record with this build installed at [now], over [listed], its record by then, if it has one. */
    fun installed(listed: WebAppRecord?, now: Long): WebAppRecord {
        val known = before ?: return WebAppRecord.create(profile, icons, templateVersion, signerFingerprint, now, siteColors, buildNumber, backend)
        // Removed from the list during the build, it is installed all the same, so it is listed again.
        return (listed ?: known).installed(profile, icons, buildNumber, templateVersion, signerFingerprint, now, known.profile)
    }
}
