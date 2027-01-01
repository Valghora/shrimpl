package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.discovery.IconChooser
import com.valghora.shrimpl.core.icons.IconSource
import com.valghora.shrimpl.core.icons.SvgGlyph
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileCodec
import com.valghora.shrimpl.core.profile.ProfileValidator
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * How a web app's icon is made (docs/SHRIMPL_SPEC.md R10.1, R11.1). Image bytes live next to the
 * record in [image]; glyphs are kept inline as SVG text.
 */
@Serializable
data class IconRecord(
    val kind: Kind,
    /** For [Kind.GLYPH]: the glyph SVG. */
    val svg: String? = null,
    /** For [Kind.IMAGE]: the image file's name in the record's directory. */
    val image: String? = null,
    /** For [Kind.IMAGE]: the image already fills the icon shape. */
    val maskable: Boolean = false,
    /** For [Kind.LETTER]: the letter or digit. */
    val letter: String? = null,
    /** Where the icon came from ("simple-icons 'github'", "web manifest icon", "Photo", ...). */
    val origin: String = "",
) {
    @Serializable
    enum class Kind {
        @SerialName("glyph") GLYPH,
        @SerialName("image") IMAGE,
        @SerialName("letter") LETTER,
    }

    /** The renderer's input; [loadImage] reads [image] from the record's directory. */
    fun toSource(loadImage: (String) -> ByteArray): IconSource = when (kind) {
        Kind.GLYPH -> IconSource.Glyph(SvgGlyph.parse(requireNotNull(svg) { "glyph icon without SVG" }.toByteArray()))
        Kind.IMAGE -> IconSource.Raster(loadImage(requireNotNull(image) { "image icon without a file" }), maskable)
        Kind.LETTER -> IconSource.Letter(requireNotNull(letter?.firstOrNull()) { "letter icon without a letter" })
    }

    companion object {
        fun letter(letter: Char, origin: String = "Letter") = IconRecord(Kind.LETTER, letter = letter.uppercaseChar().toString(), origin = origin)

        fun glyph(svg: ByteArray, origin: String) = IconRecord(Kind.GLYPH, svg = svg.decodeToString(), origin = origin)

        /** An image icon stored as [file] next to the record. */
        fun image(maskable: Boolean, origin: String, file: String) = IconRecord(Kind.IMAGE, image = file, maskable = maskable, origin = origin)
    }
}

/**
 * A web app's icon options (docs/SHRIMPL_SPEC.md R10.1): the brand glyph (when one was found), the
 * website's own icon (an image, or a letter when the site has none) and a custom image (once the user
 * picked one). [selected] says which one the app uses.
 */
@Serializable
data class IconOptions(
    val selected: Option,
    val brand: IconRecord? = null,
    val website: IconRecord,
    val custom: IconRecord? = null,
) {
    @Serializable
    enum class Option {
        @SerialName("brand") BRAND,
        @SerialName("website") WEBSITE,
        @SerialName("custom") CUSTOM,
    }

    /** The icon the app uses; an option without an icon falls back to the website's. */
    val icon: IconRecord
        get() = when (selected) {
            Option.BRAND -> brand ?: website
            Option.WEBSITE -> website
            Option.CUSTOM -> custom ?: website
        }

    /** The options shown, in display order: Brand only when there is a brand glyph. */
    val available: List<Option>
        get() = listOfNotNull(Option.BRAND.takeIf { brand != null }, Option.WEBSITE, Option.CUSTOM)

    /** The image files the options use; any other icon image next to the record is unused. */
    val imageFiles: Set<String>
        get() = listOfNotNull(brand, website, custom).mapNotNullTo(mutableSetOf()) { it.image }

    companion object {
        /** Image file names next to the record. */
        const val WEBSITE_IMAGE = "icon-website"
        const val CUSTOM_IMAGE = "icon-custom"

        /** The letter for letter icons, and the themed icon of image icons: the name's first ASCII letter or digit. */
        fun letterFor(name: String): Char = name.uppercase().firstOrNull { it.code < 128 && it.isLetterOrDigit() } ?: 'A'

        /** Brand when there is a brand glyph, else website. */
        fun of(brand: IconRecord?, website: IconRecord) =
            IconOptions(if (brand != null) Option.BRAND else Option.WEBSITE, brand = brand, website = website)

        /**
         * A record saved before icon options: its one icon becomes the matching option. An image is
         * the Website icon when it came from the site (its origin names one of the site's icons),
         * else Custom.
         */
        fun legacy(icon: IconRecord, name: String): IconOptions {
            val letter = IconRecord.letter(letterFor(name))
            return when (icon.kind) {
                IconRecord.Kind.GLYPH -> IconOptions(Option.BRAND, brand = icon, website = letter)
                IconRecord.Kind.IMAGE ->
                    if (IconChooser.isWebsiteSource(icon.origin)) {
                        IconOptions(Option.WEBSITE, website = icon)
                    } else {
                        IconOptions(Option.CUSTOM, website = letter, custom = icon)
                    }
                IconRecord.Kind.LETTER -> IconOptions(Option.WEBSITE, website = icon)
            }
        }
    }
}

/** Shrimpl's record of one web app it built (docs/SHRIMPL_SPEC.md R11.1). */
@Serializable
data class WebAppRecord(
    val schemaVersion: Int = SCHEMA_VERSION,
    val profile: Profile,
    /** The icon the last build used, unless another [iconWaits]. */
    val icon: IconRecord,
    /** Every icon option; null in records saved before options existed (see [iconOptions]). */
    val icons: IconOptions? = null,
    /** The build installed last; the next build's is [nextBuildNumber]. */
    val buildNumber: Int,
    /** The template version that build used (R11.4). */
    val templateVersion: Int,
    /** SHA-256 of the signing certificate, so a key change can be detected. */
    val signerFingerprint: String,
    val createdAt: Long,
    val updatedAt: Long,
    /**
     * Listed again from an installed APK after Shrimpl was reinstalled (R11.6), signed with a key
     * Shrimpl doesn't have: any app can take that package name, so nothing shows a Shrimpl made it.
     * Cleared by the next build Shrimpl installs. See [trusted].
     */
    val unverified: Boolean = false,
    /** The colors found on the site when the app was created (R3.3); null in records saved before they were kept. */
    val siteColors: SiteColors? = null,
    /** What a restore changed that the app gets with its next build (R11.12); null when nothing waits. */
    val waiting: RebuildChanges? = null,
    /** The icon was changed while nothing could build the app (R17.10): it gets it with its next build. */
    val iconWaits: Boolean = false,
    /** What made the app and builds it again (R4.6); records from before there was a choice name none. */
    val backend: BackendRef = BackendRef.APK_BUILDER,
    /**
     * For an app in Shrimpl's own window (R16.2): the random name its data is kept under, never used for another app, so
     * that one made later with the same [appId] doesn't find it. Null for an installed app.
     */
    val windowKey: String? = null,
    /** What plugins keep about the app, each under its ID, as a backup had it (R11.12): Shrimpl passes it on and never reads it. */
    val plugins: Map<String, String> = emptyMap(),
) {
    val appId: String get() = profile.appId
    val packageName: String get() = WebAppApk.packageNameFor(profile.appId)

    /** The icon options, upgraded from [icon] for older records. */
    val iconOptions: IconOptions get() = icons ?: IconOptions.legacy(icon, profile.name)

    /**
     * A Shrimpl made this app (R11.6), as far as Shrimpl can tell: it built it, or the APK it was
     * recovered from is signed with [currentKey], Shrimpl's key's fingerprint (null: none yet), say
     * after the certificate backup was imported (R5.2).
     */
    fun trusted(currentKey: String?): Boolean = !unverified || signerFingerprint == currentKey

    /** Something waits for the app's next build. */
    val waits: Boolean get() = waiting != null || iconWaits

    /** The app's settings with the changes that wait (R11.12), which its next build has, unless they make no valid app. */
    val wanted: Profile get() = waiting?.applyTo(profile)?.takeIf { ProfileValidator.validate(it).isEmpty() } ?: profile

    /** The app's settings for a backup (R11.12), its icon with the pictures [picture] gives. */
    fun backup(picture: (file: String) -> ByteArray?): AppBackup =
        AppBackup.of(wanted).copy(icon = IconBackup.of(this, picture), backend = backend, plugins = plugins)

    /**
     * The record after a restore of [backup] (R11.12): the app takes its live settings the next time it comes to the
     * front, and the rest with its next build, or at once when nothing [builds] it (R4.6). Null when the backup makes no valid app.
     */
    fun restored(backup: AppBackup, builds: Boolean): WebAppRecord? = backup.planFor(profile)?.let {
        val kept = plugins + backup.plugins
        if (builds) copy(profile = it.applied, waiting = it.waiting.orNull(), plugins = kept) else copy(profile = it.waiting.applyTo(it.applied), plugins = kept)
    }

    /**
     * Whether saving [edited] on the edit page needs a build (R2.3): not when only live settings differ, from the app as
     * it is or from what it is [wanted] to be, as what waits goes on waiting.
     */
    fun needsBuild(edited: Profile): Boolean = LiveSettings.needsRebuild(profile, edited) && LiveSettings.needsRebuild(wanted, edited)

    /**
     * The record with [edited] saved without a build, when it doesn't [needsBuild]. It was made of the record as [shown];
     * what the app or a restore changed since stays.
     */
    fun saved(edited: Profile, shown: WebAppRecord = this) = copy(
        profile = LiveChanges.between(shown.profile, edited).applyTo(profile),
        waiting = if (waiting == shown.waiting) RebuildChanges.between(shown.profile, edited).orNull() else waiting,
    )

    /** The record with [icons], which the app gets with its next build. */
    fun withIcons(icons: IconOptions) = if (icons == iconOptions) this else copy(icon = icons.icon, icons = icons, iconWaits = true)

    /**
     * The record with [profile] and [icons] for an app of [by], which builds nothing, whether it was one before or not: nothing waits
     * for a build, and what it was signed with no longer counts.
     */
    fun unbuilt(profile: Profile, icons: IconOptions, by: BackendRef, now: Long) = copy(
        profile = profile, icon = icons.icon, icons = icons, signerFingerprint = "", unverified = false, waiting = null, iconWaits = false,
        updatedAt = now, backend = by, windowKey = windowKey.takeIf { backend == by },
    )

    /** [unbuilt] for a window of Shrimpl's that keeps its data under [key] (R16.2). */
    fun inWindow(profile: Profile, icons: IconOptions, key: String, now: Long) = unbuilt(profile, icons, BackendRef.SITE_WINDOW, now).copy(windowKey = key)

    /** True when [bundledTemplateVersion] is newer than the template this app was built with. */
    fun updateAvailable(bundledTemplateVersion: Int) = templateVersion < bundledTemplateVersion

    /**
     * The record of an app that another Shrimpl may have built since (R11.14), as the [installed] app says it is. One that was changed
     * here after that build, as by a restore, stays as it is.
     */
    fun caughtUp(installed: WebAppRecord): WebAppRecord =
        if (installed.updatedAt < updatedAt) this else installed.copy(createdAt = createdAt, siteColors = siteColors, plugins = plugins, backend = backend)

    /**
     * The record after a successful install of build [built] of [profile] (R11.3: failed installs never get here).
     * What changed since the build began, when the record was [before], stays: the app has the live settings already
     * (R11.9), and takes the record's word for them, and a restore waits for the next build. The build has what waited
     * [before], or what the user made of that on the edit page.
     */
    fun installed(
        profile: Profile,
        icons: IconOptions,
        built: Int,
        templateVersion: Int,
        signerFingerprint: String,
        now: Long,
        before: WebAppRecord = this,
    ) = copy(
        profile = LiveChanges.between(before.profile, this.profile).applyTo(profile), icon = icons.icon, icons = icons, buildNumber = built,
        templateVersion = templateVersion, signerFingerprint = signerFingerprint, updatedAt = now, unverified = false, iconWaits = false,
        waiting = waiting.takeIf { it != before.waiting }?.against(profile)?.orNull(),
    )

    companion object {
        const val SCHEMA_VERSION = 1
        const val FIRST_BUILD = 1

        private val json = Json {
            encodeDefaults = true
            explicitNulls = false
            prettyPrint = true
            // Records written by older versions may carry settings that were since removed.
            ignoreUnknownKeys = true
        }

        fun create(
            profile: Profile,
            icons: IconOptions,
            templateVersion: Int,
            signerFingerprint: String,
            now: Long,
            siteColors: SiteColors? = null,
            buildNumber: Int = FIRST_BUILD,
            backend: BackendRef,
        ) = WebAppRecord(
            profile = profile,
            icon = icons.icon,
            icons = icons,
            buildNumber = buildNumber,
            templateVersion = templateVersion,
            signerFingerprint = signerFingerprint,
            createdAt = now,
            updatedAt = now,
            siteColors = siteColors,
            backend = backend,
        )

        /**
         * The number of an app's next build (R11.3): one more than its [record]'s, if it has one, or than the
         * [installed] copy's version code, whichever is higher. Another Shrimpl can have built it since, and Android
         * refuses a lower one.
         */
        fun nextBuildNumber(record: WebAppRecord?, installed: Long?): Int =
            maxOf(record?.buildNumber?.toLong() ?: 0L, installed ?: 0L).coerceAtMost(Int.MAX_VALUE - 1L).toInt() + 1

        fun encode(record: WebAppRecord): String = json.encodeToString(serializer(), record)

        fun decode(text: String): WebAppRecord = try {
            val element = json.parseToJsonElement(text)
            val profile = (element as? JsonObject)?.get("profile")
            val upgraded = if (element is JsonObject && profile != null) JsonObject(element + ("profile" to ProfileCodec.upgrade(profile))) else element
            json.decodeFromJsonElement(serializer(), upgraded)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Invalid app record: ${e.message}", e)
        }
    }
}

/** These changes, or null when there are none. */
private fun RebuildChanges.orNull() = takeIf { it != RebuildChanges() }
