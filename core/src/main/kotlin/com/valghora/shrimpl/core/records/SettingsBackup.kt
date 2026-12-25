package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.adblock.HiddenElements
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileValidator
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.InputStream
import java.time.LocalDate

/**
 * One app's settings in a [SettingsBackup] (docs/SHRIMPL_SPEC.md R11.12): what App options shows
 * (docs/TEMPLATE_SPEC.md T5.8) except the icon and the page zoom, with the changes that waited for a
 * rebuild in them. A setting that is null, such as one a later version added, stays as it is.
 */
@Serializable
data class AppBackup(
    val appId: String,
    /** The settings that apply without a rebuild (R11.10). */
    val live: LiveChanges = LiveChanges(),
    /** The settings in the APK, which need one. */
    val rebuild: RebuildChanges = RebuildChanges(),
) {
    /** What restoring this does to an app built with [current], or null when it would make no valid app (R4.2). */
    fun planFor(current: Profile): RestorePlan? {
        val applied = live.copy(hiddenElements = live.hiddenElements?.fold(emptyList<HiddenElement>(), HiddenElements::add)).applyTo(current)
        val restored = rebuild.applyTo(applied)
        if (ProfileValidator.validate(restored).isNotEmpty()) return null
        return RestorePlan(applied, RebuildChanges.between(applied, restored))
    }

    companion object {
        /**
         * The settings of [profile], the changes waiting for a rebuild already in it. A Site layout of Auto, which
         * App options doesn't offer, is left out.
         */
        fun of(profile: Profile): AppBackup {
            val live = LiveChanges.of(profile)
            return AppBackup(profile.appId, live.copy(userAgentMode = live.userAgentMode?.takeIf { it != UaMode.AUTO }), RebuildChanges.of(profile))
        }
    }
}

/** What restoring a backup does to an app: [applied] is its profile at once, and [waiting] replaces what waits for a rebuild. */
data class RestorePlan(val applied: Profile, val waiting: RebuildChanges)

/**
 * Shrimpl's own settings in a [SettingsBackup] (docs/SHRIMPL_SPEC.md R2.5, R11.12), its choices by their names in
 * Shrimpl. A setting that is null, or named as this version doesn't know, stays as it is.
 */
@Serializable
data class ShrimplBackup(
    val theme: String? = null,
    val badgeTheme: String? = null,
    val appIcon: String? = null,
    val installMethod: String? = null,
    val clickAction: String? = null,
    val resolveOnTap: Boolean? = null,
    val hapticFeedback: Boolean? = null,
    val homeLayout: String? = null,
    val updateFrequency: String? = null,
    val preReleases: Boolean? = null,
)

/**
 * A backup file (docs/SHRIMPL_SPEC.md R11.12): the settings of web apps or of Shrimpl, as JSON. The file
 * comes from anywhere, so [read] takes nothing else and [AppBackup.planFor] checks the values.
 */
object SettingsBackup {
    const val MIME_TYPE = "application/json"

    /** The longest file read; every app full of hidden elements stays far below it. */
    const val MAX_BYTES = 16 * 1024 * 1024

    /** What file systems don't take in a name. */
    private val NOT_IN_NAMES = Regex("""[\\/:*?"<>|\p{Cntrl}]""")

    private const val FORMAT = "shrimpl-settings"

    /** Raised when an older version couldn't read a file rightly; a new optional setting doesn't. */
    private const val VERSION = 1

    @Serializable
    private class Content(val format: String, val version: Int, val apps: List<AppBackup>? = null, val shrimpl: ShrimplBackup? = null)

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    /** What a file turned out to hold. */
    sealed interface Result {
        data class Read(val apps: List<AppBackup>, val shrimpl: ShrimplBackup? = null) : Result {
            /** The settings of the app [appId], or null when the file has none. */
            fun of(appId: String): AppBackup? = apps.lastOrNull { it.appId == appId }
        }

        /** Another kind of file, or a damaged one. */
        data object NotABackup : Result

        /** A backup of a later version than this one reads. */
        data object TooNew : Result
    }

    /** What the file of the settings of [what], made on [date], is called, such as "Example settings 2026-01-31.json". */
    fun fileName(what: String, date: LocalDate): String = "${what.replace(NOT_IN_NAMES, " ").trim()} settings $date.json"

    /** The file that holds [apps]. */
    fun write(apps: List<AppBackup>): String = json.encodeToString(Content.serializer(), Content(FORMAT, VERSION, apps = apps))

    /** The file that holds Shrimpl's own settings. */
    fun write(shrimpl: ShrimplBackup): String = json.encodeToString(Content.serializer(), Content(FORMAT, VERSION, shrimpl = shrimpl))

    /** What the file [input] holds, which stays open. */
    fun read(input: InputStream): Result {
        val bytes = input.readNBytes(MAX_BYTES + 1)
        return if (bytes.size > MAX_BYTES) Result.NotABackup else read(bytes.decodeToString())
    }

    /** What the file [text] holds. */
    fun read(text: String): Result = try {
        val file = json.parseToJsonElement(text) as? JsonObject
        val version = (file?.get("version") as? JsonPrimitive)?.intOrNull
        when {
            file == null || version == null || (file["format"] as? JsonPrimitive)?.content != FORMAT -> Result.NotABackup
            version > VERSION -> Result.TooNew
            else -> {
                val content = json.decodeFromJsonElement(Content.serializer(), file)
                if (content.apps == null && content.shrimpl == null) Result.NotABackup else Result.Read(content.apps.orEmpty(), content.shrimpl)
            }
        }
    } catch (_: SerializationException) {
        Result.NotABackup
    } catch (_: IllegalArgumentException) {
        Result.NotABackup
    }
}
