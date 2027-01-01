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
    /** When the user closed its end: since then it is kept only for an install that can still turn out to have finished. */
    val closedAt: Long? = null,
) {
    /** The work with [app] in the place of the entry it has for the same app, or as a new one. */
    fun with(app: SavedApp) = copy(apps = if (apps.any { it.appId == app.appId }) apps.map { if (it.appId == app.appId) app else it } else apps + app)

    fun without(appId: String) = copy(apps = apps.filter { it.appId != appId })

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

        /** Whether [text], which [decode] can't read, is whole all the same, so that another version of Shrimpl may be able to. */
        fun isWhole(text: String): Boolean = try {
            json.parseToJsonElement(text) is JsonObject
        } catch (_: SerializationException) {
            false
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
    /** Fix still has to uninstall it (R11.7). */
    val removeFirst: Boolean = false,
    /** Fix has uninstalled it, and it isn't back. */
    val uninstalled: Boolean = false,
    val progress: Progress = Progress.WAITING,
    /** For [Progress.FAILED]: why, as [AppResult.Failed] says. */
    val why: String? = null,
    val otherKey: Boolean = false,
    val methodUnavailable: Boolean = false,
    /**
     * What is built, until it is installed: also after a failure or a cancel, as trying again needs it, and Android can
     * have installed the app all the same. An app of a list has none before its turn, as its record can change until then.
     */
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
    /** Android's install session that has it, once there is one: Android can have another one for the same app. */
    val session: Int? = null,
) {
    /** Whether it can be installed: nothing is before the key is there. */
    val canBeInstalled: Boolean get() = signerFingerprint.isNotEmpty()

    /**
     * Whether the installed copy, with version code [version] and signed by [signer], is this build. The name and
     * the certificate aren't enough: before an update they match already.
     */
    fun isInstalled(version: Long, signer: String) = canBeInstalled && version == buildNumber.toLong() && signer == signerFingerprint

    /** Whether [listed], the app's record now, is from before this build, so it still has to be told of it. */
    fun isNews(listed: WebAppRecord?) = listed == null || listed.buildNumber < buildNumber

    /** The app's record with this build installed at [now], over [listed], its record by then, if it has one. */
    fun installed(listed: WebAppRecord?, now: Long): WebAppRecord {
        val known = before ?: return WebAppRecord.create(profile, icons, templateVersion, signerFingerprint, now, siteColors, buildNumber, backend)
        // Removed from the list during the build, it is installed all the same, so it is listed again.
        return (listed ?: known).installed(profile, icons, buildNumber, templateVersion, signerFingerprint, now, known)
            // R2.3: it can have been a window of Shrimpl's until now.
            .copy(backend = backend, windowKey = null)
    }
}
