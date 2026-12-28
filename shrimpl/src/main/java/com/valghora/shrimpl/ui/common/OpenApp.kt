package com.valghora.shrimpl.ui.common

import android.content.Context
import android.util.Log
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Backend
import com.valghora.shrimpl.backend.DirectBackend
import com.valghora.shrimpl.core.records.WebAppRecord
import java.io.IOException
import java.net.URI

/** Opens [record]'s app from the screen [from] (R4.6); one of [messages] says when this device can't (R16.4). */
suspend fun AppContainer.openApp(from: Context, record: WebAppRecord, messages: MessageState) {
    messages.clearError()
    val its = backends.of(record)
    if (canHaveApp(its, messages)) its.open(from, record)
}

/**
 * Takes [record] off the list: an installed app stays on the device, any other goes with its data (R4.6). [onLater] gets its name when
 * some of the data goes later (R16.6). False when it is still there, as with full storage, which one of [messages] says.
 */
suspend fun AppContainer.removeApp(record: WebAppRecord, messages: MessageState, onLater: (String) -> Unit): Boolean {
    try {
        val backend = backends.of(record) as? DirectBackend
        if (backend == null) store.delete(record.appId) else if (!directApps.remove(backend, record)) onLater(record.profile.name)
        return true
    } catch (e: IOException) {
        Log.w("Shrimpl", "Can't remove ${record.appId}: ${e.message}")
        messages.show(AppMessage(Tone.ERROR) { it.getString(R.string.web_app_not_removed, record.profile.name) })
        return false
    }
}

/** Says that the data of the web app [name] is deleted later (R16.6). */
fun dataLater(name: String) = AppMessage(Tone.INFO) { it.getString(R.string.removed_data_later, name) }

/**
 * Whether this device can have apps of [backend], and one for the site at [address], when it is given; one of [messages] says when
 * it can't: the backend says so ([Backend.problem]), or doesn't open sites on the local network (R16.7).
 */
suspend fun AppContainer.canHaveApp(backend: Backend, messages: MessageState, address: String? = null): Boolean {
    val problem = backend.problem() ?: when {
        address == null || backend.opensLocalNetwork || !discovery.isAtHome(address) -> return true
        else -> { it -> it.getString(R.string.open_as_web_local) }
    }
    messages.show(AppMessage(Tone.ERROR, text = problem))
    return false
}

/** The site at [address] as the user knows it: without its path, and with a port only when it isn't the usual one. */
fun siteOf(address: String): String = URI(address.trim()).let { if (it.port == -1) it.host else "${it.host}:${it.port}" }
