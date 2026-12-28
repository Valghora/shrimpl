package com.valghora.shrimpl.core.windows

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A web app's window that is on the screen (docs/SHRIMPL_SPEC.md R16.9): its app, the [key] of its data and the [address] its page is at. */
@Serializable
data class OpenWindow(val appId: String, val key: String, val address: String? = null)

/**
 * The windows on the screen as their process writes them down, so that what it had open is known after it ended (R16.9).
 * [boot] is which start of the device it is from.
 */
@Serializable
data class OpenWindows(val boot: Int, val since: Long, val windows: List<OpenWindow>) {
    companion object {
        fun encode(open: OpenWindows): String = json.encodeToString(serializer(), open)

        /** Null for what isn't one, as a file cut short. */
        fun decode(text: String): OpenWindows? = decoded { json.decodeFromString(serializer(), text) }
    }
}

/** How the process of the windows ended. */
enum class WindowsEnd {
    /** WebView or Shrimpl was updated. */
    UPDATE,

    /** The user did it, as with Force stop. */
    USER,

    /** Anything else: a crash, or Android taking the memory. */
    UNEXPECTED,
}

/**
 * Windows that closed without the user closing them, as Shrimpl tells of them (R16.9): it offers to reopen [windows], but not
 * those that closed [again]. The last of them closed at [at].
 */
@Serializable
data class ClosedWindows(val why: Why, val windows: List<OpenWindow>, val again: List<OpenWindow> = emptyList(), val at: Long) {
    enum class Why { UNEXPECTED, UPDATE }

    /** This without what isn't offered any more at [now]: the windows of apps that are gone, whose keys aren't among [keys], and all after a day. Null when nothing is left. */
    fun without(keys: Set<String>, now: Long): ClosedWindows? =
        copy(windows = windows.filter { it.key in keys }, again = again.filter { it.key in keys })
            .takeIf { now - at in 0..OFFERED_MS && (it.windows.isNotEmpty() || it.again.isNotEmpty()) }

    companion object {
        /** How soon after a crash, or after windows were reopened, the next one counts as the same trouble. */
        const val AGAIN_MS = 2 * 60_000L

        /** How long windows are offered, as the addresses of their pages are kept for that long. */
        const val OFFERED_MS = 24 * 60 * 60_000L

        /**
         * What to tell once the process of [windows] came to its [end] at [at]; null when there is nothing to tell. A site that
         * was open in the [last] crash too, a short time ago, closed again. What is still [offered] from before stays.
         */
        fun of(end: WindowsEnd, windows: List<OpenWindow>, at: Long, last: LastCrash?, offered: ClosedWindows?): ClosedWindows? {
            if (windows.isEmpty() || end == WindowsEnd.USER) return offered
            val soon = end == WindowsEnd.UNEXPECTED && last != null && at - last.since in 0..AGAIN_MS
            val (again, fresh) = windows.map { it.copy(address = it.address?.substringBefore('#')) }.partition { soon && it.key in last?.keys.orEmpty() }
            fun List<OpenWindow>?.others() = orEmpty().filter { old -> windows.none { it.key == old.key } }
            val why = if (end == WindowsEnd.UPDATE && offered?.why != Why.UNEXPECTED) Why.UPDATE else Why.UNEXPECTED
            return ClosedWindows(why, offered?.windows.others() + fresh, offered?.again.others() + again, at)
        }

        fun encode(closed: ClosedWindows): String = json.encodeToString(serializer(), closed)

        fun decode(text: String): ClosedWindows? = decoded { json.decodeFromString(serializer(), text) }
    }
}

/** The [keys] of the sites that were open in the last crash, and [since] when the next one is the same trouble: from then, or from when they were reopened. */
@Serializable
data class LastCrash(val keys: Set<String>, val since: Long) {
    companion object {
        /** What to remember once the process of [windows] came to its [end] at [at], when it was [last] until then. */
        fun of(end: WindowsEnd, windows: List<OpenWindow>, at: Long, last: LastCrash?): LastCrash? =
            if (end == WindowsEnd.UNEXPECTED && windows.isNotEmpty()) LastCrash(windows.mapTo(mutableSetOf()) { it.key }, at) else last

        fun encode(last: LastCrash): String = json.encodeToString(serializer(), last)

        fun decode(text: String): LastCrash? = decoded { json.decodeFromString(serializer(), text) }
    }
}

private val json = Json { ignoreUnknownKeys = true }

private fun <T> decoded(read: () -> T): T? = try {
    read()
} catch (_: IllegalArgumentException) {
    // SerializationException is one.
    null
}
