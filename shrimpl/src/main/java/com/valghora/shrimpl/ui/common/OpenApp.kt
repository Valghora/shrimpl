package com.valghora.shrimpl.ui.common

import android.content.Context
import android.util.Log
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import java.io.IOException

/** Opens [record]'s app from the screen [from] (R4.6); one of [messages] says when this device can't (R16.4). */
suspend fun AppContainer.openApp(from: Context, record: WebAppRecord, messages: MessageState) {
    messages.clearError()
    if (canHaveApp(record.backend, messages)) backends.of(record).open(from, record)
}

/**
 * Removes the web app [record], in a window of Shrimpl's, with its data (R16.6). [onLater] gets its name when WebView holds on
 * to the data until the other windows are closed. False when it is still there, as with full storage, which one of [messages] says.
 */
suspend fun AppContainer.removeWindowApp(record: WebAppRecord, messages: MessageState, onLater: (String) -> Unit): Boolean {
    try {
        if (!windowApps.remove(record)) onLater(record.profile.name)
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
 * it can't: its WebView is too old for windows (R16.4), or the site is on the local network (R16.7).
 */
suspend fun AppContainer.canHaveApp(backend: BackendRef, messages: MessageState, address: String? = null): Boolean {
    val problem = when {
        backends.installs(backend) -> return true
        !windowApps.supported() -> R.string.web_apps_unsupported
        address != null && discovery.isAtHome(address) -> R.string.open_as_web_local
        else -> return true
    }
    messages.show(AppMessage(Tone.ERROR) { it.getString(problem) })
    return false
}
