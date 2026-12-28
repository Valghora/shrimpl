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

/** Windows that closed without the user closing them, as Shrimpl offers to reopen them (R16.9). */
@Serializable
data class ClosedWindows(val why: Why, val windows: List<OpenWindow>) {
    enum class Why {
        UNEXPECTED,

        /** Soon after they were reopened, so one of them is likely the cause, and they aren't offered together again. */
        AGAIN,
        UPDATE,
    }

    companion object {
        /** How soon after reopening windows an end counts as the same trouble. */
        const val AGAIN_MS = 2 * 60_000L

        /** What to tell of [windows], whose process came to its [end] at [at]; null when there is nothing to tell. [reopenedAt] is when windows were last reopened. */
        fun of(end: WindowsEnd, windows: List<OpenWindow>, at: Long, reopenedAt: Long): ClosedWindows? = when {
            windows.isEmpty() || end == WindowsEnd.USER -> null
            end == WindowsEnd.UPDATE -> ClosedWindows(Why.UPDATE, windows)
            at - reopenedAt in 0..AGAIN_MS -> ClosedWindows(Why.AGAIN, windows)
            else -> ClosedWindows(Why.UNEXPECTED, windows)
        }

        fun encode(closed: ClosedWindows): String = json.encodeToString(serializer(), closed)

        fun decode(text: String): ClosedWindows? = decoded { json.decodeFromString(serializer(), text) }
    }
}

private val json = Json { ignoreUnknownKeys = true }

private fun <T> decoded(read: () -> T): T? = try {
    read()
} catch (_: IllegalArgumentException) {
    // SerializationException is one.
    null
}
