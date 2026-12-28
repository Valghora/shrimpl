package com.valghora.shrimpl.core

/**
 * When the pages' timers stop (docs/TEMPLATE_SPEC.md T8.3): while every open window [W] sleeps. WebView can only stop
 * the timers of a whole process, so a window that sleeps next to one that doesn't keeps its own, slowed down like those
 * of any page out of sight. [stop] and [resume] get one of the windows, as WebView wants the call on any one of them.
 */
class PageTimers<W : Any>(private val stop: (W) -> Unit, private val resume: (W) -> Unit) {
    /** The open windows, and whether each is awake. */
    private val windows = mutableMapOf<W, Boolean>()
    private var stopped = false

    /** [window] is open, and awake or not. A new one says so before its first page, as timers may be stopped by then. */
    fun set(window: W, awake: Boolean) {
        windows[window] = awake
        update(window)
    }

    /** [window] is about to close, but still there for WebView's call. */
    fun closing(window: W) {
        windows -= window
        if (windows.isNotEmpty()) update(window)
    }

    private fun update(window: W) {
        val asleep = windows.values.none { it }
        if (asleep == stopped) return
        stopped = asleep
        if (asleep) stop(window) else resume(window)
    }
}
