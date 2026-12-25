package com.valghora.shrimpl.core.records

/**
 * Changes an app's edit page discarded (docs/SHRIMPL_SPEC.md R2.3), for Undo: the [draft] with them, and what was
 * [saved] then.
 */
class DiscardedChanges(val draft: WebAppDraft, val saved: WebAppDraft) {
    /** The app they are for. */
    val appId: String get() = saved.form.appId

    /**
     * What the page shows after Undo, given what it shows [now]: the discarded changes, except where something
     * newer was edited or saved since. The icon is one change, whatever part of it was edited.
     */
    fun over(now: WebAppDraft): WebAppDraft {
        fun <T> pick(value: (WebAppDraft) -> T): T = value(if (value(saved) == value(now)) draft else now)
        val sameIcon = now.copy(form = saved.form, siteColors = saved.siteColors) == saved
        val icon = if (sameIcon) draft else now
        return WebAppDraft(
            form = draft.form.withChanges(saved.form, now.form).copy(
                iconBackground = pick { it.form.iconBackground },
                iconForeground = pick { it.form.iconForeground },
                shortcuts = pick { it.form.shortcuts },
                base = now.form.base,
            ),
            icons = icon.icons,
            newImages = icon.newImages,
            siteColors = now.siteColors,
        )
    }
}
