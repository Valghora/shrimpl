package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.discovery.Discovery
import com.valghora.shrimpl.core.profile.Profile
import kotlinx.serialization.Serializable

/**
 * The colors Shrimpl found on the site when the app was created (docs/SHRIMPL_SPEC.md R3.3, R11.1),
 * each `#RRGGBB` or null when there was none, so the color dialog's reset button can return to them
 * after the user has chosen others.
 */
@Serializable
data class SiteColors(
    /** The brand color discovery chose for the icon background (R9.2). */
    val iconBackground: String? = null,
    /** The site's theme color, for the custom header color. */
    val header: String? = null,
) {
    /** What reset gives the icon background: the site's brand color, else Shrimpl's default. */
    val iconBackgroundOrDefault: String get() = iconBackground ?: Discovery.DEFAULT_BRAND

    /** What reset gives the custom header color: the site's theme color, else Shrimpl's default. */
    val headerOrDefault: String get() = header ?: Profile.DEFAULT_HEADER_COLOR
}
