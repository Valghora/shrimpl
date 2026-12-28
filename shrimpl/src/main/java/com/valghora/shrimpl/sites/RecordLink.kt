package com.valghora.shrimpl.sites

import android.app.PendingIntent
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.LiveSettings
import com.valghora.shrimpl.data.WebAppStore
import com.valghora.shrimpl.runtime.SettingsLink
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * A site window's link to its record (docs/SHRIMPL_SPEC.md R16.3): it reads the record itself, and has [RecordsProvider], in
 * Shrimpl's main process, write what the user changed.
 */
class RecordLink(private val context: Context, private val address: SiteAddress, private val host: WindowHost) : SettingsLink {
    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    override fun send(changes: LiveChanges) = io.execute {
        call(context, RecordsProvider.METHOD_CHANGE, address, Bundle().apply { putString(RecordsProvider.KEY_CHANGES, changes.encode()) })
    }

    override fun fetch(onAnswer: (SettingsLink.Answer) -> Unit) = io.execute {
        val record = WebAppStore.read(context, address.appId)?.takeIf { it.windowKey == address.key } ?: return@execute
        main.post {
            host.take(record)
            onAnswer(SettingsLink.Answer(LiveSettings.of(host.profile), site = host.profile))
        }
    }

    override fun editScreen(onScreen: (PendingIntent?) -> Unit) = io.execute {
        val screen = call(context, RecordsProvider.METHOD_EDIT, address)?.getParcelable(RecordsProvider.KEY_SCREEN, PendingIntent::class.java)
        main.post { onScreen(screen) }
    }

    override fun findShrimpl(onAnswer: (Boolean) -> Unit) = onAnswer(true)

    override fun shutdown() = io.shutdown()

    companion object {
        /** Has the settings of [permissions] turned off for the site at [address] (R16.5), after what was asked before. */
        fun refuse(context: Context, address: SiteAddress, permissions: List<String>) = answers.execute {
            call(context, RecordsProvider.METHOD_REFUSE, address, Bundle().apply { putStringArray(RecordsProvider.KEY_PERMISSIONS, permissions.toTypedArray()) })
        }

        /** Tells Shrimpl's main process that this one, for which [token] stands, has windows on the screen (R16.9). */
        fun showing(context: Context, token: IBinder) {
            call(context, RecordsProvider.METHOD_SHOWING, null, Bundle().apply { putBinder(RecordsProvider.KEY_PROCESS, token) })
        }

        private val answers = Executors.newSingleThreadExecutor()

        // Invariant: an unstable client, as Android ends this process and all of its windows with Shrimpl's main one while it
        // holds a stable one there (R16.3).
        private fun call(context: Context, method: String, address: SiteAddress?, extras: Bundle? = null): Bundle? = try {
            context.contentResolver.acquireUnstableContentProviderClient(RecordsProvider.authority(context))?.use { it.call(method, address?.key, extras) }
        } catch (e: RemoteException) {
            Log.w("Shrimpl", "Shrimpl ended during $method: ${e.message}")
            null
        }
    }
}
