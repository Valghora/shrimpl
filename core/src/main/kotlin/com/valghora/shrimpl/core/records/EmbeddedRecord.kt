package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.Versions
import com.valghora.shrimpl.core.apk.ResourceTableException
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.profile.ProfileCodec
import com.valghora.shrimpl.core.profile.ProfileException
import java.util.zip.ZipFile
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * What a built web app carries so a reinstalled Shrimpl can list it again (docs/SHRIMPL_SPEC.md R11.6):
 * besides its profile, the icon options as `assets/shrimpl/icons.json` and the options' images next to
 * it. [recover] turns an installed APK back into a record.
 */
object EmbeddedRecord {
    const val ICONS = "${WebAppApk.DIRECTORY}icons.json"

    /** The largest entry [recover] reads; the APK is another app's, so its sizes aren't trusted. */
    const val MAX_ENTRY_BYTES = 4 * 1024 * 1024

    /** More than a package name and a fingerprint take. */
    private const val MAX_BUILDER_BYTES = 4096

    /** Marks the icon of an app recovered from its drawn layers (one built before icons.json). */
    const val DRAWN_ORIGIN = "Installed app"

    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = true
    }

    /** The APK entries for [icons]; [image] reads an option's image by its file name. */
    fun entries(icons: IconOptions, image: (String) -> ByteArray): Map<String, ByteArray> =
        mapOf(ICONS to json.encodeToString(IconOptions.serializer(), icons).toByteArray()) +
            icons.imageFiles.associate { WebAppApk.DIRECTORY + it to image(it) }

    /** The Shrimpl that built [apk] last; null for an app from before they named it (docs/TEMPLATE_SPEC.md T5.9), or one that names none. */
    fun builder(apk: ZipFile): BuilderIdentity? = apk.getEntry(BuilderIdentity.ASSET)?.let { entry ->
        apk.getInputStream(entry).use { it.readNBytes(MAX_BUILDER_BYTES) }.decodeToString().let(BuilderIdentity::decode)
    }

    /** What Android says about the installed package. */
    data class Installed(
        val packageName: String,
        val versionCode: Long,
        val versionName: String,
        val signerFingerprint: String,
        val firstInstalled: Long,
        val lastUpdated: Long,
    )

    /** A recovered record and the images to store next to it. */
    data class Recovered(val record: WebAppRecord, val images: Map<String, ByteArray>)

    class RecoveryException(message: String, cause: Throwable? = null) : Exception(message, cause)

    /**
     * The record of the web app [installed] whose APK is [apk]. Apps built before icons.json come back
     * with their drawn icon as a custom image: [drawnIcon] combines the launcher icon's background and
     * foreground layers into one square PNG (null when it can't, leaving the letter icon).
     */
    fun recover(apk: ZipFile, installed: Installed, drawnIcon: (background: ByteArray, foreground: ByteArray) -> ByteArray?): Recovered {
        fun read(path: String): ByteArray? = apk.getEntry(path)?.let { entry ->
            apk.getInputStream(entry).use { it.readNBytes(MAX_ENTRY_BYTES + 1) }
                .takeIf { it.size <= MAX_ENTRY_BYTES } ?: throw RecoveryException("$path is larger than ${MAX_ENTRY_BYTES / 1024} KB")
        }

        val profile = try {
            ProfileCodec.decode(read(WebAppApk.Paths.PROFILE)?.decodeToString() ?: throw RecoveryException("no profile"))
        } catch (e: ProfileException) {
            throw RecoveryException("invalid profile: ${e.message}", e)
        }
        if (WebAppApk.packageNameFor(profile.appId) != installed.packageName) {
            throw RecoveryException("the profile is for ${profile.appId}, not ${installed.packageName}")
        }
        val templateVersion = Versions.templateCodeOf(installed.versionName)
            ?: throw RecoveryException("unexpected version ${installed.versionName}")
        val buildNumber = installed.versionCode.toInt().takeIf { it >= WebAppRecord.FIRST_BUILD }
            ?: throw RecoveryException("unexpected build number ${installed.versionCode}")

        val letter = IconRecord.letter(IconOptions.letterFor(profile.name))
        val (icons, images) = read(ICONS)?.let { embedded ->
            val icons = try {
                json.decodeFromString(IconOptions.serializer(), embedded.decodeToString())
            } catch (e: SerializationException) {
                throw RecoveryException("invalid icons.json: ${e.message}", e)
            } catch (e: IllegalArgumentException) {
                throw RecoveryException("invalid icons.json: ${e.message}", e)
            }
            icons to icons.imageFiles.associateWith { read(WebAppApk.DIRECTORY + it) ?: throw RecoveryException("missing icon image $it") }
        } ?: run {
            // The layers' files, wherever the template's release build put them (R7.4); without a
            // readable resource table there's nothing to draw, so the letter icon stays.
            val files = try {
                WebAppApk.iconFiles(apk)
            } catch (_: ResourceTableException) {
                emptyMap()
            }
            val background = files[WebAppApk.Icons.BACKGROUND]?.firstNotNullOfOrNull(::read)
            val foreground = files[WebAppApk.Icons.FOREGROUND]?.firstNotNullOfOrNull(::read)
            val drawn = if (background != null && foreground != null) drawnIcon(background, foreground) else null
            if (drawn == null) {
                IconOptions(IconOptions.Option.WEBSITE, website = letter) to emptyMap()
            } else {
                val custom = IconRecord.image(maskable = true, origin = DRAWN_ORIGIN, file = IconOptions.CUSTOM_IMAGE)
                IconOptions(IconOptions.Option.CUSTOM, website = letter, custom = custom) to mapOf(IconOptions.CUSTOM_IMAGE to drawn)
            }
        }

        val record = WebAppRecord(
            profile = profile,
            icon = icons.icon,
            icons = icons,
            buildNumber = buildNumber,
            templateVersion = templateVersion,
            signerFingerprint = installed.signerFingerprint,
            createdAt = installed.firstInstalled,
            updatedAt = installed.lastUpdated,
        )
        return Recovered(record, images)
    }
}
