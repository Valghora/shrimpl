package com.valghora.shrimpl.core

/**
 * What the search of an app's settings finds, in App options (docs/TEMPLATE_SPEC.md T5.8) and on Shrimpl's edit page
 * (docs/SHRIMPL_SPEC.md R2.3).
 */
object OptionSearch {
    private val SPACES = Regex("\\s+")

    /**
     * Whether a setting that says [texts] is one [query] looks for: each word of the query is part of one
     * of them, in any case and order. A blank query finds nothing.
     */
    fun matches(query: String, texts: List<String>): Boolean {
        val words = query.trim().split(SPACES).filter { it.isNotEmpty() }
        return words.isNotEmpty() && words.all { word -> texts.any { it.contains(word, ignoreCase = true) } }
    }
}
