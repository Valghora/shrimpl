package com.valghora.shrimpl.plugins

import com.valghora.shrimpl.plugin.PluginClient
import com.valghora.shrimpl.plugin.PluginError
import com.valghora.shrimpl.plugin.PluginException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Shrimpl's connection to one plugin (docs/SHRIMPL_SPEC.md R17.4), open while something [use]s it. Android can end the plugin's process at any
 * time, so a call that finds it gone is made once more on a new connection: the plugin wrote down what it had done.
 */
internal class PluginLink(private val connect: suspend () -> PluginClient) {
    private val lock = Mutex()
    private var client: PluginClient? = null
    private var users = 0

    /** Keeps the connection open for [work], which makes its calls with [call]. */
    suspend fun <T> use(work: suspend PluginLink.() -> T): T {
        lock.withLock { users++ }
        try {
            return work()
        } finally {
            withContext(NonCancellable) { lock.withLock { if (--users == 0) close() } }
        }
    }

    /** One call; throws [PluginException]. */
    suspend fun <T> call(work: suspend (PluginClient) -> T): T = use {
        val first = connected()
        try {
            work(first)
        } catch (e: PluginException) {
            if (e.error != PluginError.STOPPED) throw e
            lock.withLock { if (client === first) close() }
            work(connected())
        }
    }

    /** Keeps the plugin's process while [until] waits, for what it only keeps in memory; without the plugin it just waits. */
    suspend fun hold(until: suspend () -> Unit) = use {
        try {
            connected()
        } catch (_: PluginException) {
            // The next call says so.
        }
        until()
    }

    /** One call that is never made twice; throws [PluginException]. */
    suspend fun <T> once(work: suspend (PluginClient) -> T): T = use { work(connected()) }

    private suspend fun connected() = lock.withLock { client ?: connect().also { client = it } }

    private fun close() {
        client?.close()
        client = null
    }
}
