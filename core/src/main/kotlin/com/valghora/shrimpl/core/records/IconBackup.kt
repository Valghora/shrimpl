package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.icons.IconException
import com.valghora.shrimpl.core.icons.SvgGlyph
import com.valghora.shrimpl.core.profile.Profile
import java.util.Base64
import kotlinx.serialization.Serializable

/**
 * An app's icon in a [SettingsBackup] (docs/SHRIMPL_SPEC.md R11.12), for a restore that adds the app: its [icons] and
 * colors, and by their file names the [pictures] they use, as Base64.
 */
@Serializable
data class IconBackup(
    val icons: IconOptions,
    val background: String,
    val foreground: String = Profile.DEFAULT_ICON_FOREGROUND,
    val pictures: Map<String, String> = emptyMap(),
) {
    /** The icon options of a new app and the images to save next to its record. */
    data class Restored(val icons: IconOptions, val images: Map<String, ByteArray>)

    /**
     * The icon for a new app called [name]. The file comes from anywhere: a picture counts only once [picture] made an
     * image Shrimpl can draw of it (null when it can't), and a brand icon only where the build has them ([brands],
     * R12.8). The website's icon stands in for what is left out, and a letter for that.
     */
    fun restored(name: String, brands: Boolean, picture: (ByteArray) -> ByteArray?): Restored {
        val images = mutableMapOf<String, ByteArray>()
        fun usable(icon: IconRecord?, file: String): IconRecord? = when (icon?.kind) {
            null -> null
            IconRecord.Kind.GLYPH -> icon.takeIf { isGlyph(it.svg) }
            IconRecord.Kind.LETTER -> icon.takeIf { !it.letter.isNullOrEmpty() }
            IconRecord.Kind.IMAGE -> pictures[icon.image]?.let(::decoded)?.let(picture)?.let {
                images[file] = it
                icon.copy(image = file)
            }
        }
        val website = usable(icons.website, IconOptions.WEBSITE_IMAGE) ?: IconRecord.letter(IconOptions.letterFor(name))
        val brand = icons.brand?.takeIf { brands && it.kind == IconRecord.Kind.GLYPH && isGlyph(it.svg) }
        val custom = usable(icons.custom, IconOptions.CUSTOM_IMAGE)
        val selected = when (icons.selected) {
            IconOptions.Option.BRAND -> icons.selected.takeIf { brand != null }
            IconOptions.Option.CUSTOM -> icons.selected.takeIf { custom != null }
            IconOptions.Option.WEBSITE -> icons.selected
        }
        return Restored(IconOptions(selected ?: IconOptions.Option.WEBSITE, brand, website, custom), images)
    }

    /** This icon without the picture [file]. */
    internal fun without(file: String) = copy(pictures = pictures - file)

    private fun isGlyph(svg: String?): Boolean = try {
        svg != null && SvgGlyph.parse(svg.toByteArray()).pathData.isNotEmpty()
    } catch (_: IconException) {
        false
    }

    private fun decoded(text: String): ByteArray? = try {
        Base64.getDecoder().decode(text)
    } catch (_: IllegalArgumentException) {
        null
    }

    companion object {
        /** The icon of [record], whose image files [picture] reads as they go into the file; null leaves one out. */
        fun of(record: WebAppRecord, picture: (file: String) -> ByteArray?): IconBackup = with(record.iconOptions) {
            val pictures = imageFiles.mapNotNull { file -> picture(file)?.let { file to Base64.getEncoder().encodeToString(it) } }
            IconBackup(this, record.profile.iconBackground, record.profile.iconForeground, pictures.toMap())
        }
    }
}
