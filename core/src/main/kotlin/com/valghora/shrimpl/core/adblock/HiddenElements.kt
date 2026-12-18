package com.valghora.shrimpl.core.adblock

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * A part of the site the user hid (docs/TEMPLATE_SPEC.md T5.10): the CSS [selector] the page built for
 * it, and the [label] the Hidden elements page (T5.11) lists it by.
 */
@Serializable
data class HiddenElement(val selector: String, val label: String)

/**
 * The user's own element hiding (docs/TEMPLATE_SPEC.md T5.10, T6.20): which selectors are taken, the
 * list's limits, and the stylesheet that hides them on every site of the app. Kept apart from the
 * lists' rules, so the lists' exceptions never show what the user hid, and it applies at every ad
 * blocking level, Off included.
 */
object HiddenElements {
    /** The most elements one app hides; a hide past it drops the oldest. */
    const val MAX_COUNT = 200

    /** The longest selector taken: the page builds short ones, so a longer one is not the page's. */
    const val MAX_SELECTOR_LENGTH = 1000

    /** The longest label kept; a longer one is cut, with an ellipsis. */
    const val MAX_LABEL_LENGTH = 80

    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(HiddenElement.serializer())

    /**
     * Whether [selector] can go into the stylesheet: plain CSS within [MAX_SELECTOR_LENGTH], with the
     * same checks as a list's `##` rule, so it can't close its rule or take the others with it.
     */
    fun isValid(selector: String): Boolean {
        val trimmed = selector.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_SELECTOR_LENGTH || trimmed != selector) return false
        if (trimmed.any { it.isISOControl() }) return false
        val rule = CosmeticFilter.parseRule("##$trimmed") ?: return false
        return !rule.exception && rule.domains.isEmpty() && rule.selector == trimmed
    }

    /**
     * [list] with [element] added last, or [list] itself when its selector isn't valid. A selector
     * already listed moves to the end with the new label; past [MAX_COUNT] the oldest goes.
     */
    fun add(list: List<HiddenElement>, element: HiddenElement): List<HiddenElement> {
        if (!isValid(element.selector)) return list
        val added = list.filterNot { it.selector == element.selector } + element.copy(label = label(element.label))
        return added.takeLast(MAX_COUNT)
    }

    /** [list] without [selector]. */
    fun remove(list: List<HiddenElement>, selector: String): List<HiddenElement> = list.filterNot { it.selector == selector }

    /** [text] as a label: one line, trimmed, at most [MAX_LABEL_LENGTH] characters. */
    fun label(text: String): String {
        val line = text.replace(WHITESPACE, " ").trim()
        return if (line.length <= MAX_LABEL_LENGTH) line else line.take(MAX_LABEL_LENGTH - 1).trimEnd() + "…"
    }

    /**
     * The stylesheet that hides [list]: groups of selectors inside `:is()`, whose selector list is
     * forgiving, so one that WebView can't parse drops alone, not with its group, as in T6.20's script.
     * Empty when nothing is hidden.
     */
    fun css(list: List<HiddenElement>): String {
        val selectors = list.map { it.selector }.filter(::isValid).distinct()
        return selectors.chunked(GROUP).joinToString("") { group -> ":is(${group.joinToString(",")}){display:none!important}" }
    }

    /** [list] as JSON, as the app stores it and Shrimpl's record carries it. */
    fun encode(list: List<HiddenElement>): String = json.encodeToString(serializer, list)

    /**
     * The list in [text], without the entries [add] wouldn't take; empty when [text] isn't such a list,
     * so a damaged store shows nothing hidden rather than failing.
     */
    fun decode(text: String): List<HiddenElement> {
        val list = try {
            json.decodeFromString(serializer, text)
        } catch (_: SerializationException) {
            return emptyList()
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
        return list.fold(emptyList(), ::add)
    }

    private const val GROUP = 200
    private val WHITESPACE = Regex("\\s+")
}
