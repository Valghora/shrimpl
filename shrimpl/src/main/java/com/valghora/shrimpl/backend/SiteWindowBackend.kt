package com.valghora.shrimpl.backend

import android.content.Context
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.sites.SiteWindows

/**
 * Web apps in Shrimpl's own window (docs/SHRIMPL_SPEC.md R16), which every build has: nothing is built, installed or signed. [permissions] is
 * whether their sites can use the camera, microphone and location (R16.5).
 */
class SiteWindowBackend(private val windows: SiteWindows, private val permissions: Boolean) : Backend {
    override val ref = BackendRef.SITE_WINDOW
    override val card = BackendCard(R.string.open_as_web, R.string.open_as_web_detail, R.drawable.ic_section_window)

    override fun supports(option: AppOption): Boolean = when (option) {
        AppOption.MICROPHONE, AppOption.CAMERA, AppOption.LOCATION -> permissions
        // Both are in the manifest, where all windows share them.
        AppOption.STAY_CONNECTED, AppOption.MIN_WINDOW -> false
        else -> true
    }

    override fun hasUpdate(record: WebAppRecord) = false

    override val key: BackendKey? = null

    override fun open(context: Context, record: WebAppRecord): Boolean = windows.open(context, record)
}
