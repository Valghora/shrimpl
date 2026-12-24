package com.valghora.shrimpl.core

/** What App options' search (docs/TEMPLATE_SPEC.md T5.8) finds. */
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
