package com.valghora.shrimpl.core.apk

import java.util.zip.ZipFile

/**
 * Where things are in a web app's APK (docs/SHRIMPL_SPEC.md R7.4, R8.2) and which package name it has: what the
 * builder writes, and what Shrimpl's records and recovery (R11.6) read without a builder.
 */
object WebAppApk {
    const val PACKAGE_PREFIX = "com.valghora.shrimpl.app"

    /** The installed package name for [appId] (R8.2). */
    fun packageNameFor(appId: String) = "$PACKAGE_PREFIX.$appId"

    /** The app ID in a web app's [packageName], or null when it isn't a web app's. */
    fun appIdOf(packageName: String): String? = packageName.substringAfter("$PACKAGE_PREFIX.", "").takeIf { it.isNotEmpty() && packageNameFor(it) == packageName }

    /** The folder with what only web apps have: the profile and the entries a builder adds beside it. */
    const val DIRECTORY = "assets/shrimpl/"

    /** Fixed paths inside the template APK (R7.4); resource files have none, see [Icons]. */
    object Paths {
        const val MANIFEST = "AndroidManifest.xml"
        const val PROFILE = "${DIRECTORY}profile.json"
        const val RESOURCES = "resources.arsc"
        val REQUIRED = listOf(MANIFEST, PROFILE, RESOURCES)
    }

    /**
     * The template's icon drawables, by resource name (R7.4): the adaptive icon's layers and the
     * notification icon, PNG placeholders the builder replaces. The release build shortens their file
     * paths, so [iconFiles] finds them through the resource table.
     */
    object Icons {
        const val BACKGROUND = "ic_launcher_background"
        const val FOREGROUND = "ic_launcher_foreground"
        const val MONOCHROME = "ic_launcher_monochrome"
        const val NOTIFICATION = "ic_stat_notify"
        val ALL = setOf(BACKGROUND, FOREGROUND, MONOCHROME, NOTIFICATION)
    }

    /**
     * The files of [apk]'s [Icons], by resource name, as its resource table names them (R7.4): a
     * template's, a built web app's (it keeps the template's table) or an installed one's. Throws
     * [ResourceTableException] when the APK has no readable table.
     */
    fun iconFiles(apk: ZipFile): Map<String, List<String>> {
        val entry = apk.getEntry(Paths.RESOURCES) ?: throw ResourceTableException("the APK has none")
        return ResourceTable.files(apk.getInputStream(entry).use { it.readBytes() }, "drawable", Icons.ALL)
    }
}
