package com.valghora.shrimpl.plugin

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.util.Log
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
 *     <ability name="make-apps" version="1" needed="true" />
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
        /** What [service] says, which has the action [PluginApi.ACTION]; null when it isn't a plugin or can't be read, and the log says why. Off the main thread. */
        fun read(context: Context, service: ServiceInfo): PluginManifest? = try {
            describe(context.packageManager, service).also { if (it.certificates.isEmpty()) throw XmlPullParserException("Android names no certificate for it") }
        } catch (e: PackageManager.NameNotFoundException) {
            noPlugin(service, e)
        } catch (e: XmlPullParserException) {
            noPlugin(service, e)
        } catch (e: IOException) {
            noPlugin(service, e)
        } catch (e: Resources.NotFoundException) {
            noPlugin(service, e)
        }

        private fun noPlugin(service: ServiceInfo, why: Exception): PluginManifest? {
            Log.w(PluginApi.TAG, "${service.packageName}/${service.name} can't be used as a plugin: ${why.message}")
            return null
        }

        /** [read], which throws what is wrong. A test's app can have no certificates. */
        internal fun describe(packages: PackageManager, service: ServiceInfo): PluginManifest {
            val info = packages.getPackageInfo(service.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            val certificates = info.signingInfo?.apkContentsSigners.orEmpty().map { sha256(it.toByteArray()) }.toSet()
            if (!service.exported) throw XmlPullParserException("the service isn't exported, so Shrimpl can't connect to it")
            val xml = service.loadXmlMetaData(packages, PluginApi.META_DATA)
                ?: throw XmlPullParserException("the service has no <meta-data android:name=\"${PluginApi.META_DATA}\"> that names an XML resource")
            val (api, abilities) = xml.use(::parse)
            return PluginManifest(
                ComponentName(service.packageName, service.name), shownName(service.applicationInfo.loadLabel(packages).toString(), service.packageName), shown(info.versionName.orEmpty()),
                certificates, api, abilities, service.applicationInfo.uid, info.lastUpdateTime,
            )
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
            return (api ?: throw XmlPullParserException("its XML has no <shrimpl-plugin> with a number as api")) to abilities
        }

        internal fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    }
}
