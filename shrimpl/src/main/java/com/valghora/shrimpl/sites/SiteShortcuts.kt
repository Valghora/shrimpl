package com.valghora.shrimpl.sites

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.util.Log
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.WebAppStore
import com.valghora.shrimpl.icons.RecordIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The shortcuts to web apps in Shrimpl's own window (docs/SHRIMPL_SPEC.md R16.8), each with its site's key as its ID. The
 * launcher shows them; Android asks the user before one is added, and Shrimpl never hears of a no. An app is as good without
 * one, so what Android refuses is only logged.
 */
class SiteShortcuts(context: Context) {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(ShortcutManager::class.java)

    /** Whether the launcher takes shortcuts. The user can change it, so this is asked each time. */
    val supported: Boolean get() = tried(false) { manager.isRequestPinShortcutSupported }

    /** Has Android ask the user to add [record]'s shortcut. Shrimpl has to be on the screen. */
    suspend fun request(record: WebAppRecord) {
        val shortcut = shortcut(record) ?: return
        if (supported) tried(Unit) { manager.requestPinShortcut(shortcut, null) }
    }

    /** Gives [record]'s shortcuts its name and icon as they are now. */
    suspend fun update(record: WebAppRecord) {
        if (pinned(record.windowKey)) shortcut(record)?.let { tried(Unit) { manager.updateShortcuts(listOf(it)) } }
    }

    /** Has the shortcuts of a removed app say [message] when selected: Shrimpl can't take them away. */
    fun disable(record: WebAppRecord, message: String) {
        if (pinned(record.windowKey)) tried(Unit) { manager.disableShortcuts(listOf(record.windowKey), message) }
    }

    private fun pinned(key: String?) = tried(false) { manager.getShortcuts(ShortcutManager.FLAG_MATCH_PINNED).any { it.id == key } }

    /** What [work] gives, or [otherwise] when Android refuses it, as it does while the device is locked or Shrimpl isn't on the screen any more. */
    private inline fun <T> tried(otherwise: T, work: () -> T): T = try {
        work()
    } catch (e: IllegalStateException) {
        Log.w(TAG, "No shortcut now: ${e.message}")
        otherwise
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Android doesn't take the shortcut: ${e.message}")
        otherwise
    }

    private suspend fun shortcut(record: WebAppRecord): ShortcutInfo? {
        val address = record.siteAddress ?: return null
        val icon = withContext(Dispatchers.Default) {
            // An adaptive icon is 108 dp, of which 72 show.
            RecordIcon(record) { WebAppStore.readImage(context, record.appId, it) }.adaptive((ICON_DP * context.resources.displayMetrics.density).toInt())
        }
        return ShortcutInfo.Builder(context, address.key)
            .setShortLabel(record.profile.name)
            .setIcon(Icon.createWithAdaptiveBitmap(icon))
            .setIntent(address.intent(context))
            .build()
    }

    private companion object {
        const val ICON_DP = 108
        const val TAG = "Shrimpl"
    }
}
