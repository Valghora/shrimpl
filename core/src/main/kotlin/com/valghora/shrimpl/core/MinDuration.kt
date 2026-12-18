package com.valghora.shrimpl.core

/**
 * Keeps each step of a progress list on screen for at least [minMs] (docs/SHRIMPL_SPEC.md R3.2 for
 * the search, R3.4 for the build), so fast work reads as a sequence of steps instead of flashing
 * through them; slower steps aren't held back. [now] is a monotonic clock in milliseconds. Not
 * thread-safe: one caller shows the steps in order.
 */
class MinDuration(private val minMs: Long, private val now: () -> Long) {
    private var shownAt: Long? = null

    /** How long to wait before the next step may show: 0 before the first, or once [minMs] has passed. */
    fun remaining(): Long = shownAt?.let { (it + minMs - now()).coerceAtLeast(0L) } ?: 0L

    /** Records that a step showed now. */
    fun shown() {
        shownAt = now()
    }
}
