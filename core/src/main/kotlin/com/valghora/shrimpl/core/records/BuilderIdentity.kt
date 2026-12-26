package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.apk.WebAppApk
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The Shrimpl that built a web app, as the app carries it in [ASSET] (docs/TEMPLATE_SPEC.md T5.9): its
 * package name and the SHA-256 digest of its signing certificate, as colon-separated hex. The app takes
 * live settings and filter lists (docs/SHRIMPL_SPEC.md R11.10, R15.3) only from a provider in that
 * package still signed with that certificate, so another app declaring the same action is ignored.
 */
@Serializable
data class BuilderIdentity(val packageName: String, val signerSha256: String) {
    /** The digest as bytes, for PackageManager.hasSigningCertificate; null when it isn't 32 hex bytes. */
    fun digest(): ByteArray? {
        val parts = signerSha256.split(':')
        if (parts.size != DIGEST_BYTES || parts.any { !HEX_BYTE.matches(it) }) return null
        return ByteArray(DIGEST_BYTES) { parts[it].toInt(16).toByte() }
    }

    companion object {
        /** Where the builder puts it in the APK; the template reads it as `shrimpl/builder.json` from its assets. */
        const val ASSET = "${WebAppApk.DIRECTORY}builder.json"

        private const val DIGEST_BYTES = 32
        private val HEX_BYTE = Regex("[0-9A-Fa-f]{2}")
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(identity: BuilderIdentity): ByteArray = json.encodeToString(serializer(), identity).toByteArray()

        /** The identity in [text], or null when it is missing a field or isn't JSON. */
        fun decode(text: String): BuilderIdentity? = try {
            json.decodeFromString(serializer(), text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
