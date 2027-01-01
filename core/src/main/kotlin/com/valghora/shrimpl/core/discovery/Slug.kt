package com.valghora.shrimpl.core.discovery

import java.text.Normalizer

/**
 * Turns a title into the letters and digits an address would have ("C++" -> `cplusplus`), by the rules of simple-icons'
 * titleToSlug. It isn't part of [SimpleIcons], since the Play build has page titles to clean but no brands (R12.8).
 */
object Slug {
    private val REPLACEMENTS = mapOf(
        '+' to "plus", '.' to "dot", '&' to "and", 'đ' to "d", 'ħ' to "h", 'ı' to "i", 'ĸ' to "k",
        'ŀ' to "l", 'ł' to "l", 'ß' to "ss", 'ŧ' to "t", 'ø' to "o",
    )
    private val NOT_SLUG = Regex("[^a-z0-9]")

    /** The slug of [title], empty when nothing of it is left. */
    fun of(title: String): String {
        val replaced = title.lowercase().map { REPLACEMENTS[it] ?: it.toString() }.joinToString("")
        return NOT_SLUG.replace(Normalizer.normalize(replaced, Normalizer.Form.NFD), "")
    }
}
