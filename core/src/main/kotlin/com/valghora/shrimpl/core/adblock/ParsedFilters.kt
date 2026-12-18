package com.valghora.shrimpl.core.adblock

/**
 * Both filters of a set of lists, from one pass over their text: the network rules ([FilterEngine],
 * docs/TEMPLATE_SPEC.md T6.19) and element hiding ([CosmeticFilter], T6.20). A web app builds them at
 * every start, and Shrimpl counts a download's rules with them (docs/SHRIMPL_SPEC.md R15.2), so each line
 * is read and trimmed once and goes to the filter that can use it.
 */
class ParsedFilters private constructor(val network: FilterEngine, val hiding: CosmeticFilter) {
    /** The rules both filters apply. */
    val ruleCount: Int get() = network.ruleCount + hiding.ruleCount

    companion object {
        fun parse(vararg lists: String): ParsedFilters {
            val network = FilterEngine.Builder()
            val hiding = CosmeticFilter.Builder()
            lists.forEach { list ->
                list.lineSequence().forEach { raw ->
                    val line = raw.trim()
                    if (line.isEmpty() || line[0] == '!' || line[0] == '[') return@forEach
                    when {
                        // A hiding mark (##, #@#, #$#, ...): never a network rule.
                        '#' in line && HIDING_MARK.containsMatchIn(line) -> hiding.add(line)
                        // `@@||site^$elemhide` and the like turn hiding off for a site; they look like
                        // network exceptions, which the network filter leaves out.
                        line.startsWith("@@") -> {
                            network.add(line)
                            hiding.add(line)
                        }
                        else -> network.add(line)
                    }
                }
            }
            return ParsedFilters(network.build(), hiding.build())
        }

        private val HIDING_MARK = Regex("#[@?$%]?#")
    }
}
