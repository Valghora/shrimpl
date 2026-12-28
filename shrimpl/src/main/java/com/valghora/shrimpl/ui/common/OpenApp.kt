package com.valghora.shrimpl.ui.common

import android.content.Context
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord

/** Opens [record]'s app from the screen [from] (R4.6); one of [messages] says when this device can't (R16.4). */
suspend fun AppContainer.openApp(from: Context, record: WebAppRecord, messages: MessageState) {
    messages.clearError()
    if (canHaveApp(record.backend, messages)) backends.of(record).open(from, record)
}

/**
 * Removes the web app [record], in a window of Shrimpl's, with its data (R16.6). [onLater] gets its name when WebView holds on
 * to the data until the other windows are closed.
 */
suspend fun AppContainer.removeWindowApp(record: WebAppRecord, onLater: (String) -> Unit) {
    if (!windowApps.remove(record)) onLater(record.profile.name)
}

/** Says that the data of the web app [name] is deleted later (R16.6). */
fun dataLater(name: String) = AppMessage(Tone.INFO) { it.getString(R.string.removed_data_later, name) }

/** Whether this device can have apps of [backend]; one of [messages] says when it can't: its WebView is too old for windows (R16.4). */
suspend fun AppContainer.canHaveApp(backend: BackendRef, messages: MessageState): Boolean {
    if (backends.installs(backend) || windowApps.supported()) return true
    messages.show(AppMessage(Tone.ERROR) { it.getString(R.string.web_apps_unsupported) })
    return false
}
