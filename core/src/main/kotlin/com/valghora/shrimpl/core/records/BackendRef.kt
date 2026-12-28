package com.valghora.shrimpl.core.records

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Which backend a web app belongs to (docs/SHRIMPL_SPEC.md R4.6): the one that made it is the one that can build it again. */
@Serializable
data class BackendRef(val kind: Kind, val id: String) {
    @Serializable
    enum class Kind {
        /** One whose code is part of Shrimpl. */
        @SerialName("included") INCLUDED,
    }

    companion object {
        /** The APK builder in Shrimpl, which made every app whose record names no backend. */
        val APK_BUILDER = BackendRef(Kind.INCLUDED, "apk-builder")

        /** Shrimpl itself, which opens a site in a window of its own with nothing installed (R16.1). */
        val SITE_WINDOW = BackendRef(Kind.INCLUDED, "site-window")
    }
}
