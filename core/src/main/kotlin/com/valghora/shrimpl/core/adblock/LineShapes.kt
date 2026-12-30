package com.valghora.shrimpl.core.adblock

/*
 * What nearly every line of a list is tested for (docs/TEMPLATE_SPEC.md T6.19), read character by character: a web app reads
 * some 140,000 lines at each start while its first page waits, and a regular expression per line is most of that time.
 */

/** Where the first hiding mark of [line] is (`##`, `#@#`, `#?#`, `#$#`, `#%#`), or null when it has none. */
internal fun hidingMark(line: String): IntRange? {
    var at = line.indexOf('#')
    while (at >= 0 && at + 1 < line.length) {
        val next = line[at + 1]
        if (next == '#') return at..at + 1
        if (next in "@?$%" && at + 2 < line.length && line[at + 2] == '#') return at..at + 2
        at = line.indexOf('#', at + 1)
    }
    return null
}

/** The lowercase host of [text] from [start] when it has the form `||host^` up to [end], or null. */
internal fun anchoredHost(text: String, start: Int = 0, end: Int = text.length): String? {
    val first = start + 2
    val last = end - 2
    if (last <= first || !text.startsWith("||", start) || text[end - 1] != '^') return null
    if (!isHostEnd(text[first]) || !isHostEnd(text[last])) return null
    for (i in first..last) if (!isHostEnd(text[i]) && text[i] != '.' && text[i] != '-') return null
    return text.substring(first, last + 1).lowercase()
}

private fun isHostEnd(c: Char) = c in 'a'..'z' || c in '0'..'9' || c in 'A'..'Z'
