package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.adblock.HiddenElements
import com.valghora.shrimpl.core.discovery.Discovery
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileValidator
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.time.LocalDate

/**
 * One app's settings in a [SettingsBackup] (docs/SHRIMPL_SPEC.md R11.12): what App options shows
 * (docs/TEMPLATE_SPEC.md T5.8) except the page zoom, with the changes that waited for a
 * rebuild in them. A setting that is null, such as one whose value only a later version has, stays as it is.
 * [icon] and [backend] are for a restore that adds the app; one that is on the device keeps its own.
 */
@Serializable
data class AppBackup(
    val appId: String,
    /** The settings that apply without a rebuild (R11.10). */
    val live: LiveChanges = LiveChanges(),
    /** The settings in the APK, which need one. */
    val rebuild: RebuildChanges = RebuildChanges(),
    /** Null in a file from before backups had icons. */
    val icon: IconBackup? = null,
    /** What made the app (R4.6). A file names none for one that the APK Builder installed, as those from before there was a choice. */
    val backend: BackendRef = BackendRef.APK_BUILDER,
    /** The name of the plugin that [backend] is, also of one that is part of a Shrimpl, for a device that doesn't have it; anything can stand here. */
    val pluginName: String? = null,
    /** What plugins keep about the app ([WebAppRecord.plugins]). */
    val plugins: Map<String, String> = emptyMap(),
) {
    /** The profile of a new app with these settings, or null when they make no valid one (R4.2), such as with no address. */
    fun newApp(): Profile? {
        val empty = Profile(
            name = "", appId = appId, startUrl = "", internalDomains = emptyList(),
            iconBackground = icon?.background ?: Discovery.DEFAULT_BRAND,
            iconForeground = icon?.foreground ?: Profile.DEFAULT_ICON_FOREGROUND,
        ).forNewApp()
        val live = live.copy(hiddenElements = live.hiddenElements?.fold(emptyList<HiddenElement>(), HiddenElements::add))
        return rebuild.applyTo(live.applyTo(empty)).takeIf { ProfileValidator.validate(it).isEmpty() }
    }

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

    /**
     * The longest file read. Dozens of apps full of hidden elements stay below it, and the settings of a
     * crafted one of this size, some fifteen times larger in memory, still fit in an app's.
     */
    const val MAX_BYTES = 8 * 1024 * 1024

    /** What file systems don't take in a name. */
    private val NOT_IN_NAMES = Regex("""[\\/:*?"<>|\p{Cntrl}]""")

    private const val FORMAT = "shrimpl-settings"

    /** Raised when an older version couldn't read a file rightly; a new optional setting doesn't. */
    private const val VERSION = 1

    /** What some editors put before a file's text to say it is UTF-8. */
    private const val BYTE_ORDER_MARK = "\uFEFF"

    /** What says whether this version reads the rest, which may hold anything. */
    @Serializable
    private class Header(val format: String? = null, val version: Int? = null)

    @Serializable
    private class Content(val format: String, val version: Int, val apps: List<AppBackup>? = null, val shrimpl: ShrimplBackup? = null)

    /** An app whose icon this version can't read, such as one of a later kind; a new app gets a letter in its place. */
    @Serializable
    private class WithoutIcon(
        val appId: String,
        val live: LiveChanges = LiveChanges(),
        val rebuild: RebuildChanges = RebuildChanges(),
        val backend: BackendRef = BackendRef.APK_BUILDER,
        val pluginName: String? = null,
        val plugins: Map<String, String> = emptyMap(),
    ) {
        fun app() = AppBackup(appId, live, rebuild, backend = backend, pluginName = pluginName, plugins = plugins)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        // A choice this version doesn't know, such as a later version's, reads as one the file doesn't have.
        coerceInputValues = true
        prettyPrint = true
    }

    /** What a file turned out to hold. */
    sealed interface Result {
        /** [unread] more apps in it have settings that can't be read. */
        data class Read(val apps: List<AppBackup>, val shrimpl: ShrimplBackup? = null, val unread: Int = 0) : Result {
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

    /**
     * The file that holds [apps]. It is never longer than [read] takes: with too many pictures it leaves out those of the
     * websites, which an app can do without, and then those of the user.
     */
    fun write(apps: List<AppBackup>): String {
        fun text(apps: List<AppBackup>) = json.encodeToString(Content.serializer(), Content(FORMAT, VERSION, apps = apps))
        fun List<AppBackup>.without(file: String) = map { it.copy(icon = it.icon?.without(file)) }
        val whole = text(apps)
        if (whole.fits()) return whole
        val own = apps.without(IconOptions.WEBSITE_IMAGE)
        return text(own).takeIf { it.fits() } ?: text(own.without(IconOptions.CUSTOM_IMAGE))
    }

    private fun String.fits() = encodeToByteArray().size <= MAX_BYTES

    /** The file that holds Shrimpl's own settings. */
    fun write(shrimpl: ShrimplBackup): String = json.encodeToString(Content.serializer(), Content(FORMAT, VERSION, shrimpl = shrimpl))

    /** What the file [input] holds, which stays open. */
    fun read(input: InputStream): Result {
        val bytes = input.readNBytes(MAX_BYTES + 1)
        return if (bytes.size > MAX_BYTES) Result.NotABackup else read(bytes.decodeToString())
    }

    /**
     * What the file [text] holds. It is decoded straight into its classes, which skip what they don't have: a
     * tree of a crafted file's values would take many times its size in memory.
     */
    fun read(text: String): Result = try {
        val file = text.removePrefix(BYTE_ORDER_MARK)
        val header = json.decodeFromString(Header.serializer(), file)
        when {
            header.format != FORMAT || header.version == null -> Result.NotABackup
            header.version > VERSION -> Result.TooNew
            else -> try {
                val content = json.decodeFromString(Content.serializer(), file)
                if (content.apps == null && content.shrimpl == null) Result.NotABackup else read(content.apps.orEmpty(), content.shrimpl)
            } catch (_: SerializationException) {
                oneByOne(file)
            }
        }
    } catch (_: SerializationException) {
        Result.NotABackup
    }

    /** The apps in [file], one of which can't be read as it is: each by itself, so that the others come back all the same. */
    private fun oneByOne(file: String): Result {
        val texts = JsonParts.of(file, "apps") ?: return Result.NotABackup
        val apps = texts.map { decoded(AppBackup.serializer(), it) ?: decoded(WithoutIcon.serializer(), it)?.app() }
        return read(apps, shrimpl = null)
    }

    /** An app whose plugin can't be one, by its package, can't be read either: Shrimpl would name that to the user. */
    private fun read(apps: List<AppBackup?>, shrimpl: ShrimplBackup?): Result {
        val read = apps.filter { it?.backend?.isPossible == true }.filterNotNull()
        return Result.Read(read, shrimpl, unread = apps.size - read.size)
    }

    private fun <T> decoded(kind: DeserializationStrategy<T>, text: String): T? = try {
        json.decodeFromString(kind, text)
    } catch (_: SerializationException) {
        null
    }
}
