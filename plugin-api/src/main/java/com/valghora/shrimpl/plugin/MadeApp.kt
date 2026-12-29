package com.valghora.shrimpl.plugin

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.content.res.XmlResourceParser
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipFile

/**
 * An app that a plugin made, as its APK says (docs/SHRIMPL_SPEC.md R17.3), for [PluginTester.checkApp]. Android tells nothing of the intent filters of
 * an app that isn't installed, so they are read from its manifest.
 */
internal class MadeApp private constructor(private val packageName: String, private val version: Long, private val signers: Set<String>, private val filters: List<Filter>) {
    /** An intent filter of an activity, which other apps can see when it is [exported]. */
    private class Filter(val exported: Boolean, val actions: MutableSet<String> = mutableSetOf(), val categories: MutableSet<String> = mutableSetOf())

    /** Throws when Shrimpl couldn't use the app for [site]; [signer] is the certificate that the plugin names ([MakerInfo.signer]). */
    fun check(site: Site, apk: File, signer: String?) {
        check(packageName == site.app.packageName) { "Its package is $packageName and has to be ${site.app.packageName}, or Shrimpl doesn't find it." }
        check(version == site.app.version.toLong()) { "Its version code is $version and has to be ${site.app.version}, or Shrimpl takes it for another build." }
        check(filters.any { it.exported && Intent.ACTION_MAIN in it.actions && Intent.CATEGORY_LAUNCHER in it.categories }) {
            "It has no exported activity with ${Intent.ACTION_MAIN} and ${Intent.CATEGORY_LAUNCHER}, so Shrimpl can't open it."
        }
        check(filters.any { it.exported && PluginApi.WEB_APP in it.actions }) {
            "It has no exported activity with an intent filter for ${PluginApi.WEB_APP}, so the Shrimpl from Google Play can't see it."
        }
        checkNotNull(signer) { "The plugin made an app and names no signer, so Shrimpl can't tell whose it is." }
        check(signers == setOf(signer)) { "It has the certificates $signers and has to have $signer, the signer the plugin names, or its build ends with an error." }
        val missing = ZipFile(apk).use { zip -> site.files.keys.filter { zip.getEntry("assets/shrimpl/$it") == null } }
        check(missing.isEmpty()) { "It has no $missing in assets/shrimpl/, where Shrimpl looks for them." }
    }

    companion object {
        private const val MANIFEST = "AndroidManifest.xml"
        private const val ANDROID = "http://schemas.android.com/apk/res/android"

        fun read(context: Context, apk: File): MadeApp {
            val packages = context.packageManager
            val info = checkNotNull(packages.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(0))) { "Android can't read $apk." }
            val app = checkNotNull(info.applicationInfo).apply {
                sourceDir = apk.path
                publicSourceDir = apk.path
            }
            val filters = packages.getResourcesForApplication(app).assets.manifest(info.packageName).use(::filters)
            return MadeApp(info.packageName, info.longVersionCode, ApkSigners.of(apk), filters)
        }

        /** The manifest of [packageName]. Android's own files have one too, and come first. */
        private fun AssetManager.manifest(packageName: String): XmlResourceParser {
            for (cookie in 1..MAX_COOKIE) {
                val parser = try {
                    openXmlResourceParser(cookie, MANIFEST)
                } catch (_: FileNotFoundException) {
                    continue
                }
                while (parser.next() != XmlPullParser.START_TAG) Unit
                if (parser.getAttributeValue(null, "package") == packageName) return parser
                parser.close()
            }
            error("The app has no $MANIFEST.")
        }

        private fun filters(manifest: XmlResourceParser): List<Filter> {
            val filters = mutableListOf<Filter>()
            var exported = false
            while (manifest.next() != XmlPullParser.END_DOCUMENT) {
                if (manifest.eventType != XmlPullParser.START_TAG) continue
                when (manifest.name) {
                    "activity", "activity-alias" -> exported = manifest.getAttributeBooleanValue(ANDROID, "exported", false)
                    "service", "receiver", "provider" -> exported = false
                    "intent-filter" -> filters += Filter(exported)
                    "action" -> manifest.getAttributeValue(ANDROID, "name")?.let { filters.lastOrNull()?.actions?.add(it) }
                    "category" -> manifest.getAttributeValue(ANDROID, "name")?.let { filters.lastOrNull()?.categories?.add(it) }
                }
            }
            return filters
        }

        /** More files than the resources of an app come from. */
        private const val MAX_COOKIE = 64
    }
}
