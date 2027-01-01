package com.valghora.shrimpl.core.records

/** Takes a JSON text apart without reading what is in the parts, for a file with one part that can't be read. */
internal object JsonParts {
    /**
     * The texts of the elements of the array that the object [text] has under [key], or null when it is no whole object or has no
     * such array. What isn't JSON inside an element is for its reader to find.
     */
    fun of(text: String, key: String): List<String>? {
        val parts = mutableListOf<String>()
        // The brackets that are open now.
        val open = ArrayDeque<Char>()
        var last = ""
        var inside = false
        var found = false
        var start = 0
        var i = 0
        while (i < text.length) {
            when (val c = text[i]) {
                '"' -> {
                    val end = endOfString(text, i) ?: return null
                    if (open.size == 1) last = text.substring(i + 1, end)
                    i = end
                }
                '{', '[' -> {
                    if (open.isEmpty() && (c != '{' || i != text.indexOfFirst { !it.isWhitespace() })) return null
                    open.addLast(c)
                    if (open.size == 2 && c == '[' && last == key) {
                        inside = true
                        found = true
                        start = i + 1
                    }
                }
                '}', ']' -> {
                    if (open.removeLastOrNull() != (if (c == '}') '{' else '[')) return null
                    if (inside && open.size == 1) {
                        text.substring(start, i).takeIf { it.isNotBlank() }?.let(parts::add)
                        inside = false
                    }
                    if (open.isEmpty()) return parts.takeIf { found && text.substring(i + 1).isBlank() }
                }
                ',' -> if (inside && open.size == 2) {
                    parts += text.substring(start, i)
                    start = i + 1
                }
            }
            i++
        }
        return null
    }

    /** Where the string that begins at [start] in [text] ends. */
    private fun endOfString(text: String, start: Int): Int? {
        var i = start + 1
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 2
                '"' -> return i
                else -> i++
            }
        }
        return null
    }
}
