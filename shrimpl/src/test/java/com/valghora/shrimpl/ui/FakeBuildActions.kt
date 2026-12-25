package com.valghora.shrimpl.ui

import com.valghora.shrimpl.ui.common.BuildActions

/** The build sheet's buttons in tests of the sheet alone: [pressed] is what they asked for, in order. */
internal class FakeBuildActions(private val onDismiss: () -> Unit = {}) : BuildActions {
    val pressed = mutableListOf<String>()

    override fun cancel() {
        pressed += CANCEL
    }

    override fun showInstaller() {
        pressed += SHOW_INSTALLER
    }

    override fun retry(withSystemInstaller: Boolean) {
        pressed += if (withSystemInstaller) RETRY_WITH_SYSTEM else RETRY
    }

    override fun fixFailed() {
        pressed += FIX
    }

    override fun dismiss() {
        pressed += DISMISS
        onDismiss()
    }

    companion object {
        const val CANCEL = "cancel"
        const val SHOW_INSTALLER = "show installer"
        const val RETRY = "retry"
        const val RETRY_WITH_SYSTEM = "retry with the system installer"
        const val FIX = "fix"
        const val DISMISS = "dismiss"
    }
}
