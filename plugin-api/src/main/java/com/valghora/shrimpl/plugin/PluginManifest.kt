package com.valghora.shrimpl.plugin

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Resources
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.security.MessageDigest

/** One thing a plugin says it can do: [key] and [version] of an [Ability]. Shrimpl uses the plugin without it unless it is [needed]. */
data class Offered(val key: String, val version: Int, val needed: Boolean)

/**
 * What an installed plugin says about itself without any of its code running (docs/SHRIMPL_SPEC.md R17.2): Shrimpl can list it, refuse it and
 * ask the right question first. It comes from an XML resource of the plugin's:
 *
 * ```xml
 * <shrimpl-plugin api="1">
 *     <ability name="open-sites" version="1" needed="true" />
 * </shrimpl-plugin>
 * ```
 */
data class PluginManifest(
    val service: ComponentName,
    /** The app's name, as the user knows it from Android. */
    val name: String,
    val versionName: String,
    /** The SHA-256 of each of its current certificates, in lower-case hexadecimal digits. */
    val certificates: Set<String>,
    val api: Int,
    val abilities: List<Offered>,
    val uid: Int,
    /** When it was installed or last updated, in milliseconds since 1970. */
    val updatedAt: Long = 0,
) {
    val packageName: String get() = service.packageName

    /** Whether this Shrimpl can use it. */
    val isTooNew: Boolean get() = api > PluginApi.VERSION || abilities.any { offered -> offered.needed && !offered.isKnown() }

    /** Whether it has [ability] in a version this Shrimpl knows. */
    fun has(ability: Ability) = abilities.any { it.key == ability.key && it.isKnown() }

    private fun Offered.isKnown() = Ability.entries.any { it.key == key && version <= it.version }

    companion object {
        /** What [service] says, which has the action [PluginApi.ACTION]; null when it isn't a plugin or can't be read. Off the main thread. */
        fun read(context: Context, service: ServiceInfo): PluginManifest? = read(context.packageManager, service)

        private fun read(packages: PackageManager, service: ServiceInfo): PluginManifest? = try {
            val info = packages.getPackageInfo(service.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            val certificates = info.signingInfo?.apkContentsSigners.orEmpty().map { sha256(it.toByteArray()) }.toSet()
            // Another app's service that isn't exported can't be bound, so it is no plugin.
            val xml = if (service.exported) service.loadXmlMetaData(packages, PluginApi.META_DATA) else null
            xml?.use { parser ->
                val (api, abilities) = parse(parser)
                PluginManifest(
                    ComponentName(service.packageName, service.name), shown(service.applicationInfo.loadLabel(packages).toString()), info.versionName.orEmpty(),
                    certificates, api, abilities, service.applicationInfo.uid, info.lastUpdateTime,
                )
            }?.takeIf { it.certificates.isNotEmpty() }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: XmlPullParserException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: Resources.NotFoundException) {
            null
        }

        private fun parse(parser: XmlPullParser): Pair<Int, List<Offered>> {
            var api: Int? = null
            val abilities = mutableListOf<Offered>()
            fun number(name: String) = parser.getAttributeValue(null, name)?.toIntOrNull()
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (parser.name) {
                    "shrimpl-plugin" -> api = number("api")
                    "ability" -> parser.getAttributeValue(null, "name")?.let {
                        abilities += Offered(it, number("version") ?: 1, needed = parser.getAttributeValue(null, "needed") != "false")
                    }
                }
            }
            return (api ?: throw XmlPullParserException("No <shrimpl-plugin api>")) to abilities
        }

        internal fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    }
}
