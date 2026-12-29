package com.valghora.shrimpl.core.records

import kotlinx.serialization.Serializable

/**
 * Which backend a web app belongs to (docs/SHRIMPL_SPEC.md R4.6): the one that made it is the one that can build it again. Its
 * [kind] and [id] are kept as they are read, so that one that only another version knows stays what it was.
 */
@Serializable
data class BackendRef(
    val kind: String = INCLUDED,
    val id: String = "apk-builder",
    /** The package of the plugin it is, and the SHA-256 of its certificate; null for what is part of Shrimpl. */
    val packageName: String? = null,
    val certificate: String? = null,
) {
    /** Its package if it is a plugin (R17.1); null for any other kind, also one of a later version. */
    val plugin: String? get() = packageName.takeIf { kind == PLUGIN }

    /** Whether there can be such a backend, as a file from anywhere names one: a plugin's package has the form that Android gives every package. */
    val isPossible: Boolean get() = kind != PLUGIN || packageName != null && packageName.length <= MAX_PACKAGE && PACKAGE.matches(packageName)

    companion object {
        /** The longest package Android installs. */
        private const val MAX_PACKAGE = 255
        private val PACKAGE = Regex("""[A-Za-z]\w*(\.[A-Za-z]\w*)+""")

        /** The [kind] of one whose code is part of Shrimpl. */
        const val INCLUDED = "included"

        /** The [kind] of an app of its own that the user has allowed. */
        const val PLUGIN = "plugin"

        /** The APK builder in Shrimpl, which made every app whose record names no backend. */
        val APK_BUILDER = BackendRef(INCLUDED, "apk-builder")

        /** Shrimpl itself, which opens a site in a window of its own with nothing installed (R16.1). */
        val SITE_WINDOW = BackendRef(INCLUDED, "site-window")
    }
}
